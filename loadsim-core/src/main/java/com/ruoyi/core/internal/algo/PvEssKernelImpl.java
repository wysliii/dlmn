package com.ruoyi.core.internal.algo;

import com.ruoyi.core.api.kernel.PvEssKernel;
import com.ruoyi.loadsim.pvstorage.domain.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 光伏+储能+多源负荷 8760 逐时能量平衡与 365 天外推内核实现。
 */
public final class PvEssKernelImpl implements PvEssKernel {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final Runnable gateCheck;

    public PvEssKernelImpl(Runnable gateCheck) {
        this.gateCheck = gateCheck;
    }

    private static class EngineRunContext {
        double initSocKwh;
        double finalSocKwh;
        int arbitrageBlockedHours;
    }

    @Override
    public PvStorageSimulationResult buildFullSimulationResult(
            PvStorageSimulationRequest req,
            List<LocalDateTime> timeSlots,
            TouTariffConfig tariffConfig,
            HeatPumpStrategyConfig hpConfig,
            Map<LocalDate, String> calendarMap,
            double[] baseLoad,
            double[] heatPumpLoad,
            double[] otherLoad,
            double[] pvRawBaseline,
            double pvBaseRef) {
        gateCheck.run();
        int simYear = req.getSimYear() != null ? req.getSimYear() : 2026;
        EngineRunContext runCtx = new EngineRunContext();
        List<PvStorageHourlyRow> allRows = runHourlyBalanceEngineInternal(
                req, timeSlots, tariffConfig, baseLoad, heatPumpLoad, otherLoad, pvRawBaseline, pvBaseRef, runCtx);

        PvStorageSimulationResult result = new PvStorageSimulationResult();
        result.setTotalHours(allRows.size());
        double pvCap = val(req.getPvInstalledCap(), 187.0);
        PvStorageSimulationResult.KpiSummary kpi = buildKpiSummary(
                allRows, req.resolveEffectiveAccountingMode(), pvCap, pvBaseRef);
        result.setKpi(kpi);
        result.setMonthlyStats(buildMonthlyStats(allRows));
        result.setTypicalDay24h(buildTypicalDay24h(allRows));
        result.setDailyHeatmap(buildDailyHeatmap(allRows, calendarMap));
        result.setExtrapolation365(extrapolate365Internal(allRows, simYear, calendarMap));
        result.setHeatPump365(computeHeatPump365Internal(simYear, calendarMap, tariffConfig, hpConfig));
        result.setAppliedTariffConfig(tariffConfig);
        result.setAppliedHeatPumpConfig(hpConfig);
        result.setAppliedSourceModes(extractSourceModes(req));
        result.setBillingBreakdown(buildBillingBreakdown(req, tariffConfig, allRows, kpi, runCtx));

        result.setTotalHourlyCount(allRows.size());
        if (Boolean.TRUE.equals(req.getReturnAllHourly())) {
            result.setHourlyRows(allRows);
            result.setPageNum(1);
            result.setPageSize(allRows.size());
        } else {
            int pageNum = req.getPageNum() != null && req.getPageNum() > 0 ? req.getPageNum() : 1;
            int pageSize = req.getPageSize() != null && req.getPageSize() > 0 ? req.getPageSize() : 100;
            int fromIdx = Math.min((pageNum - 1) * pageSize, allRows.size());
            int toIdx = Math.min(fromIdx + pageSize, allRows.size());
            result.setHourlyRows(new ArrayList<>(allRows.subList(fromIdx, toIdx)));
            result.setPageNum(pageNum);
            result.setPageSize(pageSize);
        }
        return result;
    }

    @Override
    public List<PvStorageHourlyRow> runHourlyBalanceEngine(
            PvStorageSimulationRequest req,
            List<LocalDateTime> timeSlots,
            TouTariffConfig tariffConfig,
            double[] baseLoad,
            double[] heatPumpLoad,
            double[] otherLoad,
            double[] pvRawBaseline,
            double pvBaseRef) {
        gateCheck.run();
        double effectiveRef = pvBaseRef > 1e-9 ? pvBaseRef : val(req != null ? req.getPvBaseCapRef() : null, 187.0);
        if (effectiveRef <= 1e-9) {
            effectiveRef = 187.0;
        }
        return runHourlyBalanceEngineInternal(
                req, timeSlots, tariffConfig, baseLoad, heatPumpLoad, otherLoad, pvRawBaseline, effectiveRef, new EngineRunContext());
    }

    private List<PvStorageHourlyRow> runHourlyBalanceEngineInternal(
            PvStorageSimulationRequest req,
            List<LocalDateTime> timeSlots,
            TouTariffConfig tariffConfig,
            double[] baseLoad,
            double[] heatPumpLoad,
            double[] otherLoad,
            double[] pvRawBaseline,
            double pvBaseRefOverride,
            EngineRunContext runCtx) {

        double eMax = val(req.getEssMaxCapacity(), 0.0);
        double eMin = val(req.getEssMinReserve(), 0.0);
        double eInit = val(req.getEssInitSocKwh(), 20.0);
        double pChMax = val(req.getEssMaxChargePower(), 400.0);
        double pDisMax = val(req.getEssMaxDischargePower(), 400.0);
        double etaCh = val(req.getEssChargeEff(), 0.95);
        double etaDis = val(req.getEssDischargeEff(), 0.92);
        double pTr = val(req.getTransformerPower(), 1152.0);
        double pvCap = val(req.getPvInstalledCap(), 187.0);
        double pvBaseRef = pvBaseRefOverride > 1e-9 ? pvBaseRefOverride : val(req.getPvBaseCapRef(), 187.0);
        if (pvBaseRef <= 1e-9) {
            pvBaseRef = 187.0;
        }
        String accountingMode = req.resolveEffectiveAccountingMode();
        double roundTripEff = Math.max(0.01, etaCh * etaDis);
        double[] maxPeakTariffByMonth = computeMonthMaxPeakTariffs(tariffConfig);

        double initialBoundedSoc = eMax <= 1e-9 ? 0.0 : clamp(Math.min(eInit, eMax), 0.0, eMax);
        runCtx.initSocKwh = initialBoundedSoc;

        int n = timeSlots.size();
        List<PvStorageHourlyRow> rows = new ArrayList<>(n);

        LocalDateTime prevDt = null;
        double prevU = initialBoundedSoc;
        double prevT = 0.0;
        double prevP = 0.0;
        double prevQ = 0.0;

        for (int t = 0; t < n; t++) {
            LocalDateTime dt = timeSlots.get(t);
            int month = dt.getMonthValue();
            int hour = dt.getHour();

            int zFlag = tariffConfig.getPeakFlag(month, hour);
            String bPeriod = tariffConfig.getPeriodLabel(zFlag);
            double cTariff = tariffConfig.getTariff(month, zFlag);

            double dBase = Math.max(0.0, t < baseLoad.length ? baseLoad[t] : 0.0);
            double eHp = Math.max(0.0, t < heatPumpLoad.length ? heatPumpLoad[t] : 0.0);
            double fOther = Math.max(0.0, t < otherLoad.length ? otherLoad[t] : 0.0);
            double gTotal = dBase + eHp + fOther;
            boolean hOverload = gTotal > pTr;
            double jOverloadPow = Math.max(0.0, gTotal - pTr);

            double aeRaw = Math.max(0.0, t < pvRawBaseline.length ? pvRawBaseline[t] : 0.0);
            double iPv = aeRaw * (pvCap / pvBaseRef);
            double kDirect = Math.min(gTotal, iPv);
            double lSurplus = Math.max(0.0, iPv - kDirect);
            double oNetLoad = Math.max(0.0, gTotal - kDirect);

            double uSoc;
            boolean contiguousHour = prevDt != null && ChronoUnit.HOURS.between(prevDt, dt) == 1;
            if (eMax <= 1e-9) {
                uSoc = 0.0;
            } else if (!contiguousHour) {
                uSoc = initialBoundedSoc;
            } else {
                double nextSoc = prevU + prevT * etaCh - (prevP + prevQ) / etaDis;
                uSoc = clamp(nextSoc, 0.0, eMax);
            }

            double mPvToEss = eMax <= 1e-9
                    ? 0.0
                    : Math.max(0.0, Math.min(lSurplus, Math.min(pChMax, Math.max(0.0, (eMax - uSoc) / etaCh))));
            double nCurtail = Math.max(0.0, lSurplus - mPvToEss);
            double rMargin = Math.max(0.0, pTr - oNetLoad);

            double sGridToEss = 0.0;
            if (zFlag < 0 && eMax > 1e-9) {
                boolean spreadProfitable = maxPeakTariffByMonth[month] * roundTripEff > cTariff + 1e-9;
                double capRemain = Math.max(0.0, (eMax - uSoc) / etaCh - mPvToEss);
                double pRemain = Math.max(0.0, pChMax - mPvToEss);
                double candidateS = Math.min(pRemain, Math.min(capRemain, rMargin));
                if (spreadProfitable) {
                    sGridToEss = candidateS;
                } else if (candidateS > 1e-6) {
                    runCtx.arbitrageBlockedHours++;
                }
            }
            double tTotalCharge = mPvToEss + sGridToEss;

            double availDischargeKwh = eMax <= 1e-9 ? 0.0 : Math.max(0.0, (uSoc - eMin) * etaDis);
            double pOverloadDis = 0.0;
            if (eMax > 1e-9 && oNetLoad > pTr) {
                pOverloadDis = Math.min(oNetLoad - pTr, Math.min(pDisMax, availDischargeKwh));
            }

            double qArbitrageDis = 0.0;
            if (eMax > 1e-9 && zFlag > 0 && Math.abs(mPvToEss + sGridToEss) <= 1e-9) {
                double needAfterP = Math.max(0.0, oNetLoad - pOverloadDis);
                double pDisRemain = Math.max(0.0, pDisMax - pOverloadDis);
                double eDisRemain = Math.max(0.0, availDischargeKwh - pOverloadDis);
                qArbitrageDis = Math.min(needAfterP, Math.min(pDisRemain, eDisRemain));
            }

            double vGridSupply = Math.max(0.0, oNetLoad - pOverloadDis - qArbitrageDis) + sGridToEss;
            double wShortage = Math.max(0.0, vGridSupply - pTr);
            double baselineCost = gTotal * cTariff;
            double actualCost = vGridSupply * cTariff;
            double actualSaved = baselineCost - actualCost;

            double pvRev;
            double xEssRev;
            if ("EXCEL_TRANSFER".equals(accountingMode)) {
                pvRev = (iPv - nCurtail) * cTariff;
                xEssRev = ((pOverloadDis + qArbitrageDis) - (sGridToEss + mPvToEss)) * cTariff;
            } else if ("EXCEL_8760_GROSS".equals(accountingMode)) {
                pvRev = (iPv - nCurtail) * cTariff;
                xEssRev = ((pOverloadDis + qArbitrageDis) - sGridToEss) * cTariff;
            } else {
                pvRev = kDirect * cTariff;
                xEssRev = ((pOverloadDis + qArbitrageDis) - sGridToEss) * cTariff;
            }
            double yEvAvail = pTr - gTotal + iPv - tTotalCharge + pOverloadDis + qArbitrageDis;

            PvStorageHourlyRow row = new PvStorageHourlyRow();
            row.setHourOfYear(t);
            row.setTimestamp(dt.format(TS_FMT));
            row.setPeakFlag(zFlag);
            row.setPeriodType(bPeriod);
            row.setTariff(cTariff);
            row.setBaseLoad(dBase);
            row.setHeatPumpLoad(eHp);
            row.setOtherLoad(fOther);
            row.setTotalLoad(gTotal);
            row.setOverload(hOverload);
            row.setPvRawBaseline(aeRaw);
            row.setPvPower(iPv);
            row.setOverloadPower(jOverloadPow);
            row.setPvDirectToLoad(kDirect);
            row.setPvSurplus(lSurplus);
            row.setPvToEssCharge(mPvToEss);
            row.setPvCurtailment(nCurtail);
            row.setNetLoadAfterPv(oNetLoad);
            row.setOverloadEssDischarge(pOverloadDis);
            row.setPeakArbitrageEssDischarge(qArbitrageDis);
            row.setTransformerMargin(rMargin);
            row.setGridToEssCharge(sGridToEss);
            row.setTotalEssCharge(tTotalCharge);
            row.setCurrentSocKwh(uSoc);
            row.setGridActualSupply(vGridSupply);
            row.setPowerShortage(wShortage);
            row.setEssHourlyRevenue(xEssRev);
            row.setEvChargerAvailablePower(yEvAvail);
            row.setPvHourlyRevenue(pvRev);
            row.setBaselineGridCostYuan(baselineCost);
            row.setActualGridCostYuan(actualCost);
            row.setActualBillSavedYuan(actualSaved);
            rows.add(row);

            prevDt = dt;
            prevU = uSoc;
            prevT = tTotalCharge;
            prevP = pOverloadDis;
            prevQ = qArbitrageDis;
        }

        runCtx.finalSocKwh = (eMax > 1e-9 && n > 0)
                ? clamp(prevU + prevT * etaCh - (prevP + prevQ) / etaDis, 0.0, eMax)
                : initialBoundedSoc;
        return rows;
    }

    private double[] computeMonthMaxPeakTariffs(TouTariffConfig tariffConfig) {
        double[] maxByMonth = new double[13];
        if (tariffConfig == null || tariffConfig.isFixedMode()) {
            return maxByMonth;
        }
        for (int m = 1; m <= 12; m++) {
            double best = 0.0;
            for (int h = 0; h < 24; h++) {
                int flag = tariffConfig.getPeakFlag(m, h);
                if (flag > 0) {
                    best = Math.max(best, tariffConfig.getTariff(m, flag));
                }
            }
            maxByMonth[m] = best;
        }
        return maxByMonth;
    }

    @Override
    public PvStorageSimulationResult.Extrapolation365Result extrapolate365(
            List<PvStorageHourlyRow> hourlyRows,
            int year,
            Map<LocalDate, String> calendarMap) {
        gateCheck.run();
        return extrapolate365Internal(hourlyRows, year, calendarMap);
    }

    private PvStorageSimulationResult.Extrapolation365Result extrapolate365Internal(
            List<PvStorageHourlyRow> hourlyRows,
            int year,
            Map<LocalDate, String> calendarMap) {

        Map<LocalDate, double[]> dailyAgg = new TreeMap<>();
        for (PvStorageHourlyRow r : hourlyRows) {
            LocalDate d = LocalDate.parse(r.getTimestamp().substring(0, 10), DATE_FMT);
            double[] acc = dailyAgg.computeIfAbsent(d, k -> new double[3]);
            acc[0] += r.getPvHourlyRevenue();
            acc[1] += r.getEssHourlyRevenue();
            acc[2] += r.getActualBillSavedYuan();
        }

        double[][] pvSum = new double[13][2];
        double[][] essSum = new double[13][2];
        double[][] savedSum = new double[13][2];
        int[][] cnt = new int[13][2];

        for (Map.Entry<LocalDate, double[]> entry : dailyAgg.entrySet()) {
            LocalDate d = entry.getKey();
            int m = d.getMonthValue();
            int wIdx = isWorkday(d, calendarMap) ? 0 : 1;
            pvSum[m][wIdx] += entry.getValue()[0];
            essSum[m][wIdx] += entry.getValue()[1];
            savedSum[m][wIdx] += entry.getValue()[2];
            cnt[m][wIdx]++;
        }

        double[][] pvAvg = new double[13][2];
        double[][] essAvg = new double[13][2];
        double[][] savedAvg = new double[13][2];
        for (int m = 1; m <= 12; m++) {
            for (int w = 0; w < 2; w++) {
                if (cnt[m][w] > 0) {
                    pvAvg[m][w] = pvSum[m][w] / cnt[m][w];
                    essAvg[m][w] = essSum[m][w] / cnt[m][w];
                    savedAvg[m][w] = savedSum[m][w] / cnt[m][w];
                } else if (cnt[m][1 - w] > 0) {
                    pvAvg[m][w] = pvSum[m][1 - w] / cnt[m][1 - w];
                    essAvg[m][w] = essSum[m][1 - w] / cnt[m][1 - w];
                    savedAvg[m][w] = savedSum[m][1 - w] / cnt[m][1 - w];
                }
            }
        }

        List<PvStorageSimulationResult.DailyStat> daily365 = new ArrayList<>(365);
        int[] calWorkdays = new int[13];
        int[] calNonWorkdays = new int[13];
        double[] monthPvRev = new double[13];
        double[] monthEssRev = new double[13];
        double annualPvRev = 0.0;
        double annualEssRev = 0.0;
        double annualSavedRev = 0.0;

        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (d.getMonthValue() == 2 && d.getDayOfMonth() == 29) {
                continue;
            }
            int m = d.getMonthValue();
            boolean wd = isWorkday(d, calendarMap);
            int wIdx = wd ? 0 : 1;
            if (wd) {
                calWorkdays[m]++;
            } else {
                calNonWorkdays[m]++;
            }
            double pvR = pvAvg[m][wIdx];
            double essR = essAvg[m][wIdx];
            double savedR = savedAvg[m][wIdx];
            monthPvRev[m] += pvR;
            monthEssRev[m] += essR;
            annualPvRev += pvR;
            annualEssRev += essR;
            annualSavedRev += savedR;

            PvStorageSimulationResult.DailyStat ds = new PvStorageSimulationResult.DailyStat();
            ds.setDate(d.format(DATE_FMT));
            ds.setMonth(m);
            ds.setWorkdayType(wd ? "WORKDAY" : "NON_WORKDAY");
            ds.setPvRevenueYuan(pvR);
            ds.setEssRevenueYuan(essR);
            daily365.add(ds);
        }

        List<PvStorageSimulationResult.MonthWorkdayAvg> matrix = new ArrayList<>(12);
        for (int m = 1; m <= 12; m++) {
            PvStorageSimulationResult.MonthWorkdayAvg row = new PvStorageSimulationResult.MonthWorkdayAvg();
            row.setMonth(m);
            row.setWorkdaySampleCount(cnt[m][0]);
            row.setNonWorkdaySampleCount(cnt[m][1]);
            row.setCalendarWorkdayCount(calWorkdays[m]);
            row.setCalendarNonWorkdayCount(calNonWorkdays[m]);
            row.setWorkdayAvgPvRev(pvAvg[m][0]);
            row.setNonWorkdayAvgPvRev(pvAvg[m][1]);
            row.setWorkdayAvgEssRev(essAvg[m][0]);
            row.setNonWorkdayAvgEssRev(essAvg[m][1]);
            row.setMonthTotalPvRev(monthPvRev[m]);
            row.setMonthTotalEssRev(monthEssRev[m]);
            matrix.add(row);
        }

        PvStorageSimulationResult.Extrapolation365Result res = new PvStorageSimulationResult.Extrapolation365Result();
        res.setSampleDayCount(dailyAgg.size());
        res.setAnnualExtrapolatedPvRev(annualPvRev);
        res.setAnnualExtrapolatedEssRev(annualEssRev);
        res.setAnnualExtrapolatedActualSaved(annualSavedRev);
        res.setMonthlyMatrix(matrix);
        res.setDaily365Rows(daily365);
        return res;
    }

    @Override
    public PvStorageSimulationResult.HeatPump365Result computeHeatPump365(
            int year,
            Map<LocalDate, String> calendarMap,
            TouTariffConfig tariffConfig,
            HeatPumpStrategyConfig hpConfig) {
        gateCheck.run();
        return computeHeatPump365Internal(year, calendarMap, tariffConfig, hpConfig);
    }

    private PvStorageSimulationResult.HeatPump365Result computeHeatPump365Internal(
            int year,
            Map<LocalDate, String> calendarMap,
            TouTariffConfig tariffConfig,
            HeatPumpStrategyConfig hpConfig) {

        List<HeatPumpStrategyConfig.SeasonPeriodRule> periods = hpConfig.getPeriods();
        Map<Integer, PvStorageSimulationResult.HeatPumpPeriodRow> periodMap = new LinkedHashMap<>();
        if (periods != null) {
            for (HeatPumpStrategyConfig.SeasonPeriodRule rule : periods) {
                PvStorageSimulationResult.HeatPumpPeriodRow pr = new PvStorageSimulationResult.HeatPumpPeriodRow();
                pr.setSeq(rule.getSeq());
                pr.setDateRange(rule.getStartMmDd() + " ~ " + rule.getEndMmDd());
                pr.setConditionName(rule.getConditionName());
                double wdSum = 0.0;
                double nwdSum = 0.0;
                for (int h = 0; h < 24; h++) {
                    if (rule.getWorkdayUnits() != null && h < rule.getWorkdayUnits().length) {
                        wdSum += hpConfig.calcPower(rule.getWorkdayUnits()[h]);
                    }
                    if (rule.getNonWorkdayUnits() != null && h < rule.getNonWorkdayUnits().length) {
                        nwdSum += hpConfig.calcPower(rule.getNonWorkdayUnits()[h]);
                    }
                }
                pr.setWorkdayDailyKwh(wdSum);
                pr.setNonWorkdayDailyKwh(nwdSum);
                periodMap.put(rule.getSeq(), pr);
            }
        }

        List<PvStorageSimulationResult.HeatPumpDailyRow> dailyRows = new ArrayList<>(365);
        double annualKwh = 0.0;
        double annualCost = 0.0;

        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (d.getMonthValue() == 2 && d.getDayOfMonth() == 29) {
                continue;
            }
            boolean wd = isWorkday(d, calendarMap);
            int m = d.getMonthValue();
            HeatPumpStrategyConfig.SeasonPeriodRule rule = hpConfig.matchPeriod(d);
            double dayKwh = 0.0;
            double dayCost = 0.0;
            for (int h = 0; h < 24; h++) {
                double p = hpConfig.getHourlyPower(d, wd, h);
                int flag = tariffConfig.getPeakFlag(m, h);
                double tariff = tariffConfig.getTariff(m, flag);
                dayKwh += p;
                dayCost += p * tariff;
            }
            annualKwh += dayKwh;
            annualCost += dayCost;

            if (rule != null && periodMap.containsKey(rule.getSeq())) {
                PvStorageSimulationResult.HeatPumpPeriodRow pr = periodMap.get(rule.getSeq());
                pr.setDaysCount(pr.getDaysCount() + 1);
                pr.setTotalKwh(pr.getTotalKwh() + dayKwh);
                pr.setTotalCostYuan(pr.getTotalCostYuan() + dayCost);
            }

            PvStorageSimulationResult.HeatPumpDailyRow dr = new PvStorageSimulationResult.HeatPumpDailyRow();
            dr.setDate(d.format(DATE_FMT));
            dr.setMonth(m);
            dr.setWorkdayType(wd ? "WORKDAY" : "NON_WORKDAY");
            dr.setConditionName(rule != null ? rule.getConditionName() : "-");
            dr.setDailyKwh(dayKwh);
            dr.setDailyCostYuan(dayCost);
            dailyRows.add(dr);
        }

        PvStorageSimulationResult.HeatPump365Result res = new PvStorageSimulationResult.HeatPump365Result();
        res.setAnnualTotalKwh(annualKwh);
        res.setAnnualTotalCostYuan(annualCost);
        res.setAvgPriceYuanPerKwh(annualKwh > 1e-9 ? annualCost / annualKwh : 0.0);
        res.setPeriodSummaries(new ArrayList<>(periodMap.values()));
        res.setDaily365Rows(dailyRows);
        return res;
    }

    private boolean isWorkday(LocalDate d, Map<LocalDate, String> calendarMap) {
        String type = calendarMap != null ? calendarMap.get(d) : null;
        if (type != null) {
            return "WORKDAY".equalsIgnoreCase(type);
        }
        int dow = d.getDayOfWeek().getValue();
        return dow >= 1 && dow <= 5;
    }

    private PvStorageSimulationResult.KpiSummary buildKpiSummary(
            List<PvStorageHourlyRow> rows, String accountingMode, double pvCap, double pvBaseRef) {
        PvStorageSimulationResult.KpiSummary k = new PvStorageSimulationResult.KpiSummary();
        double sumD = 0, sumE = 0, sumF = 0, sumG = 0, sumI = 0, sumK = 0, sumM = 0, sumS = 0, sumN = 0, sumPvRaw = 0;
        double sumPvRev = 0, sumHpCost = 0, sumGridNormalCost = 0, sumEssRev = 0;
        double sumEssCh = 0, sumEssDis = 0, sumGridSupply = 0;
        double sumBaselineCost = 0, sumActualCost = 0, sumActualSaved = 0, sumGridEssCost = 0;
        double sumPvDirectRev = 0, sumPvTransferVal = 0, sumEssDisVal = 0, sumPvFullUseRev = 0;
        int overCnt = 0, shortCnt = 0;
        double maxOver = 0, maxShort = 0;

        for (PvStorageHourlyRow r : rows) {
            double c = r.getTariff();
            sumD += r.getBaseLoad();
            sumE += r.getHeatPumpLoad();
            sumF += r.getOtherLoad();
            sumG += r.getTotalLoad();
            sumI += r.getPvPower();
            sumPvRaw += r.getPvRawBaseline();
            sumK += r.getPvDirectToLoad();
            sumM += r.getPvToEssCharge();
            sumS += r.getGridToEssCharge();
            sumN += r.getPvCurtailment();
            sumPvRev += r.getPvHourlyRevenue();
            sumPvFullUseRev += r.getPvPower() * c;
            sumHpCost += r.getHeatPumpLoad() * c;
            sumGridNormalCost += (r.getGridActualSupply() - r.getGridToEssCharge()) * c;
            sumGridEssCost += r.getGridToEssCharge() * c;
            sumEssRev += r.getEssHourlyRevenue();
            sumEssCh += r.getTotalEssCharge();
            double disHour = r.getOverloadEssDischarge() + r.getPeakArbitrageEssDischarge();
            sumEssDis += disHour;
            sumGridSupply += r.getGridActualSupply();

            sumBaselineCost += r.getBaselineGridCostYuan();
            sumActualCost += r.getActualGridCostYuan();
            sumActualSaved += r.getActualBillSavedYuan();
            sumPvDirectRev += r.getPvDirectToLoad() * c;
            sumPvTransferVal += r.getPvToEssCharge() * c;
            sumEssDisVal += disHour * c;

            if (r.isOverload()) {
                overCnt++;
                maxOver = Math.max(maxOver, r.getOverloadPower());
            }
            if (r.getPowerShortage() > 1e-6) {
                shortCnt++;
                maxShort = Math.max(maxShort, r.getPowerShortage());
            }
        }
        double sumPvConsumed = Math.max(0.0, sumI - sumN);
        k.setAccountingMode(accountingMode);
        k.setTotalBaseLoadKwh(sumD);
        k.setTotalHeatPumpKwh(sumE);
        k.setTotalOtherLoadKwh(sumF);
        k.setTotalLoadKwh(sumG);
        k.setTotalPvGenKwh(sumI);
        k.setPvEquivalentHours(pvCap > 1e-6 ? sumI / pvCap : 0.0);
        k.setPvBaselineEquivalentHours(pvBaseRef > 1e-6 ? sumPvRaw / pvBaseRef : 0.0);
        k.setTotalPvDirectKwh(sumK);
        k.setPvSelfUseRate(sumI > 1e-9 ? (sumPvConsumed / sumI) * 100.0 : 0.0);
        k.setTotalPvCurtailmentKwh(sumN);
        k.setPvCurtailmentRate(sumI > 1e-9 ? (sumN / sumI) * 100.0 : 0.0);
        k.setTotalPvConsumedKwh(sumPvConsumed);
        k.setTotalPvRevenueYuan(sumPvRev);
        k.setPvAvgPriceByGen(sumI > 1e-9 ? sumPvRev / sumI : 0.0);
        k.setPvAvgPriceByConsumed(sumPvConsumed > 1e-9 ? sumPvRev / sumPvConsumed : 0.0);
        k.setPvTheoreticalFullUseRevenueYuan(sumPvFullUseRev);
        k.setPvTheoreticalFullUseAvgPrice(sumI > 1e-9 ? sumPvFullUseRev / sumI : 0.0);
        k.setTotalHeatPumpCostYuan(sumHpCost);
        k.setHeatPumpAvgPrice(sumE > 1e-9 ? sumHpCost / sumE : 0.0);
        k.setTotalNormalGridCostYuan(sumGridNormalCost);
        k.setTotalEssRevenueYuan(sumEssRev);
        k.setTotalEssChargeKwh(sumEssCh);
        k.setTotalPvToEssKwh(sumM);
        k.setTotalGridToEssKwh(sumS);
        k.setTotalEssDischargeKwh(sumEssDis);
        k.setTotalGridSupplyKwh(sumGridSupply);
        k.setOverloadHours(overCnt);
        k.setShortageHours(shortCnt);
        k.setMaxOverloadPowerKw(maxOver);
        k.setMaxShortagePowerKw(maxShort);

        k.setBaselineGridCostYuan(sumBaselineCost);
        k.setActualGridCostYuan(sumActualCost);
        k.setGridEssChargeCostYuan(sumGridEssCost);
        k.setActualTotalSavingsYuan(sumActualSaved);
        k.setBillSavingsRate(sumBaselineCost > 1e-9 ? (sumActualSaved / sumBaselineCost) * 100.0 : 0.0);
        k.setPvDirectRevenueYuan(sumPvDirectRev);
        k.setPvTransferToEssValueYuan(sumPvTransferVal);
        k.setEssDischargeValueYuan(sumEssDisVal);
        double combined = sumPvRev + sumEssRev;
        k.setCombinedAccountedRevenueYuan(combined);
        k.setAccountingOverlapDeltaYuan(combined - sumActualSaved);
        return k;
    }

    private PvStorageSimulationResult.BillingBreakdown buildBillingBreakdown(
            PvStorageSimulationRequest req,
            TouTariffConfig tariffConfig,
            List<PvStorageHourlyRow> rows,
            PvStorageSimulationResult.KpiSummary kpi,
            EngineRunContext runCtx) {

        String mode = req.resolveEffectiveAccountingMode();
        double etaCh = val(req.getEssChargeEff(), 0.95);
        double etaDis = val(req.getEssDischargeEff(), 0.92);
        double roundTrip = Math.max(0.01, etaCh * etaDis);

        PvStorageSimulationResult.BillingBreakdown b = new PvStorageSimulationResult.BillingBreakdown();
        b.setAccountingMode(mode);
        if ("EXCEL_TRANSFER".equals(mode)) {
            b.setAccountingModeLabel("内部转结口径（计算表扣光伏充电）");
            b.setPvRevenueFormula("光伏收益 = (I - N) × C = (K_直供 + M_余电充储) × C");
            b.setEssRevenueFormula("储能净收益 = ((P_削峰放 + Q_套利放) - (S_低谷网充 + M_光伏充)) × C");
        } else if ("EXCEL_8760_GROSS".equals(mode)) {
            b.setAccountingModeLabel("原8760对照口径（含余电充储重复项）");
            b.setPvRevenueFormula("光伏收益 = (I - N) × C = (K_直供 + M_余电充储) × C");
            b.setEssRevenueFormula("储能净收益 = ((P_削峰放 + Q_套利放) - S_低谷网充) × C");
        } else {
            b.setAccountingModeLabel("标准边际归因口径（推荐：不重复计费）");
            b.setPvRevenueFormula("光伏收益 = K_直供 × C（仅计直接抵扣负荷的发电，未消纳余电不虚计）");
            b.setEssRevenueFormula("储能净收益 = ((P_削峰放 + Q_套利放) - S_低谷网充) × C（光伏弃光余电M边际成本按0计）");
        }
        b.setTotalSavingsFormula("实省电费总账 = 无光储基准电费(G×C) - 有光储实付电费(V×C) = (K + P + Q - S) × C");

        boolean isFixed = tariffConfig != null && tariffConfig.isFixedMode();
        b.setPricingMode(isFixed ? "FIXED" : "TOU");
        b.setPricingModeLabel(isFixed
                ? String.format("固定电价 (%.4f 元/kWh)", tariffConfig.getFixedPrice() != null ? tariffConfig.getFixedPrice() : 0.55)
                : "分时电价 (TOU：大风季/小风季尖峰平谷深谷)");
        b.setChargeEff(etaCh);
        b.setDischargeEff(etaDis);
        b.setRoundTripEfficiency(roundTrip);
        b.setMinArbitragePriceRatio(1.0 / roundTrip);
        b.setInitSocKwh(runCtx.initSocKwh);
        b.setFinalSocKwh(runCtx.finalSocKwh);
        b.setSocDeltaKwh(runCtx.finalSocKwh - runCtx.initSocKwh);
        b.setArbitrageBlockedHours(runCtx.arbitrageBlockedHours);

        double overloadKwh = 0, arbKwh = 0, overloadVal = 0, arbVal = 0;
        for (PvStorageHourlyRow r : rows) {
            overloadKwh += r.getOverloadEssDischarge();
            arbKwh += r.getPeakArbitrageEssDischarge();
            overloadVal += r.getOverloadEssDischarge() * r.getTariff();
            arbVal += r.getPeakArbitrageEssDischarge() * r.getTariff();
        }
        b.setOverloadDischargeKwh(overloadKwh);
        b.setArbitrageDischargeKwh(arbKwh);
        b.setOverloadDischargeValueYuan(overloadVal);
        b.setArbitrageDischargeValueYuan(arbVal);

        b.setSampleSteps(pickSampleHourCalculations(rows, mode));
        b.setAccountingNotes(buildAccountingNotes(mode, isFixed, kpi, b));
        return b;
    }

    private List<PvStorageSimulationResult.SampleHourCalculation> pickSampleHourCalculations(
            List<PvStorageHourlyRow> rows, String mode) {
        PvStorageHourlyRow pvSurplusRow = null;
        PvStorageHourlyRow gridChargeRow = null;
        PvStorageHourlyRow essDischargeRow = null;
        PvStorageHourlyRow fallbackDayRow = null;

        for (PvStorageHourlyRow r : rows) {
            if (r.getPvToEssCharge() > 1e-6 && (pvSurplusRow == null || r.getPvToEssCharge() > pvSurplusRow.getPvToEssCharge())) {
                pvSurplusRow = r;
            }
            if (r.getGridToEssCharge() > 1e-6 && (gridChargeRow == null || r.getGridToEssCharge() > gridChargeRow.getGridToEssCharge())) {
                gridChargeRow = r;
            }
            double dis = r.getOverloadEssDischarge() + r.getPeakArbitrageEssDischarge();
            if (dis > 1e-6 && (essDischargeRow == null
                    || dis > (essDischargeRow.getOverloadEssDischarge() + essDischargeRow.getPeakArbitrageEssDischarge()))) {
                essDischargeRow = r;
            }
            if (fallbackDayRow == null && r.getPvDirectToLoad() > 1e-6) {
                fallbackDayRow = r;
            }
        }

        List<PvStorageSimulationResult.SampleHourCalculation> list = new ArrayList<>();
        if (pvSurplusRow != null) {
            list.add(toSampleCalc("光伏余电充储能典型小时 (M>0)", pvSurplusRow, mode));
        }
        if (gridChargeRow != null) {
            list.add(toSampleCalc("低谷电网充储能典型小时 (S>0)", gridChargeRow, mode));
        }
        if (essDischargeRow != null) {
            list.add(toSampleCalc("峰段/超载储能放电典型小时 (P+Q>0)", essDischargeRow, mode));
        }
        if (list.isEmpty() && fallbackDayRow != null) {
            list.add(toSampleCalc("光伏直供负荷典型小时 (无储能/无充放)", fallbackDayRow, mode));
        }
        return list;
    }

    private PvStorageSimulationResult.SampleHourCalculation toSampleCalc(
            String scenario, PvStorageHourlyRow r, String mode) {
        PvStorageSimulationResult.SampleHourCalculation s = new PvStorageSimulationResult.SampleHourCalculation();
        s.setScenario(scenario);
        s.setTimestamp(r.getTimestamp());
        s.setPeriodType(r.getPeriodType());
        s.setTariff(r.getTariff());
        s.setTotalLoad(r.getTotalLoad());
        s.setPvPower(r.getPvPower());
        s.setPvDirect(r.getPvDirectToLoad());
        s.setPvToEss(r.getPvToEssCharge());
        s.setPvCurtailment(r.getPvCurtailment());
        s.setGridToEss(r.getGridToEssCharge());
        s.setOverloadDis(r.getOverloadEssDischarge());
        s.setArbitrageDis(r.getPeakArbitrageEssDischarge());
        s.setGridSupply(r.getGridActualSupply());
        s.setSocKwh(r.getCurrentSocKwh());
        s.setPvRev(r.getPvHourlyRevenue());
        s.setEssRev(r.getEssHourlyRevenue());
        s.setActualSaved(r.getActualBillSavedYuan());

        double pPlusQ = r.getOverloadEssDischarge() + r.getPeakArbitrageEssDischarge();
        String pvExpr;
        String essExpr;
        if ("EXCEL_TRANSFER".equals(mode)) {
            pvExpr = String.format("光伏 = (K %.2f + M %.2f) × %.4f = %.2f元",
                    r.getPvDirectToLoad(), r.getPvToEssCharge(), r.getTariff(), r.getPvHourlyRevenue());
            essExpr = String.format("储能 = ((P+Q) %.2f - (S %.2f + M %.2f)) × %.4f = %.2f元",
                    pPlusQ, r.getGridToEssCharge(), r.getPvToEssCharge(), r.getTariff(), r.getEssHourlyRevenue());
        } else if ("EXCEL_8760_GROSS".equals(mode)) {
            pvExpr = String.format("光伏 = (K %.2f + M %.2f) × %.4f = %.2f元",
                    r.getPvDirectToLoad(), r.getPvToEssCharge(), r.getTariff(), r.getPvHourlyRevenue());
            essExpr = String.format("储能 = ((P+Q) %.2f - S %.2f) × %.4f = %.2f元",
                    pPlusQ, r.getGridToEssCharge(), r.getTariff(), r.getEssHourlyRevenue());
        } else {
            pvExpr = String.format("光伏 = K %.2f × %.4f = %.2f元",
                    r.getPvDirectToLoad(), r.getTariff(), r.getPvHourlyRevenue());
            essExpr = String.format("储能 = ((P+Q) %.2f - S %.2f) × %.4f = %.2f元",
                    pPlusQ, r.getGridToEssCharge(), r.getTariff(), r.getEssHourlyRevenue());
        }
        String totalExpr = String.format("实省总账 = (G %.2f - V %.2f) × %.4f = %.2f元",
                r.getTotalLoad(), r.getGridActualSupply(), r.getTariff(), r.getActualBillSavedYuan());
        s.setFormulaTrace(pvExpr + " ｜ " + essExpr + " ｜ " + totalExpr);
        return s;
    }

    private List<String> buildAccountingNotes(
            String mode,
            boolean isFixed,
            PvStorageSimulationResult.KpiSummary kpi,
            PvStorageSimulationResult.BillingBreakdown b) {
        List<String> notes = new ArrayList<>();
        notes.add("1. 实省电费总账恒等式：无论内部如何拆账，项目实际减少向电网缴纳的电费严格等于 Σ(无光储总负荷 G - 有光储电网供电 V) × 电价 C，等价于 Σ(K_直供 + P_削峰放 + Q_套利放 - S_低谷网充) × C。");
        if ("MARGINAL".equals(mode)) {
            notes.add("2. 当前采用【标准边际归因口径（推荐）】：光伏只计直接替负荷省电的部分 K×C；原本要被弃掉的光伏余电 M 由储能免费接收（边际机会成本为0），待储能放电时归入储能收益，因此「光伏收益 + 储能净收益 = 实省电费总账」（差额 0.00 元），固定电价场景下消纳弃光也为正收益。");
        } else if ("EXCEL_TRANSFER".equals(mode)) {
            notes.add("2. 当前采用【内部转结口径（计算表扣光伏充电）】：光伏按已消纳电量 (K+M)×C 记账，相当于储能按当小时电价 C 向光伏内部购买余电 M 并在 X 列扣除 M×C；两项合计仍严格等于实省电费总账，但在固定电价或同价充放时段，受充放往返效率("
                    + String.format("%.1f%%", b.getRoundTripEfficiency() * 100.0) + ")损耗影响，储能侧分账可能显示为负值。");
        } else {
            notes.add("2. 当前采用【原8760对照口径（含重复计费）】：光伏按 (K+M)×C 计，储能按 ((P+Q)-S)×C 不扣 M；当存在光伏余电充储 M 时，同一度余电在充入时计了一次光伏收益、放出时又计了一次储能收益，导致两者相加比实省电费总账高出 Σ(M×C) = "
                    + String.format("%.2f", kpi.getAccountingOverlapDeltaYuan()) + " 元。");
        }
        notes.add(String.format(
                "3. 往返效率与套利门限校验：当前充放电往返效率 η_ch × η_dis = %.2f × %.2f = %.2f%%，低谷电网充电套利至少需要当月峰值电价 > %.4f × 谷段电价才能保本；%s",
                b.getChargeEff(), b.getDischargeEff(), b.getRoundTripEfficiency() * 100.0, b.getMinArbitragePriceRatio(),
                isFixed ? "当前为固定电价模式（无峰谷差），不触发电网买电套利，储能仅用于光伏余电消纳与超载削峰。"
                        : (b.getArbitrageBlockedHours() > 0
                                ? ("本次仿真已自动拦截 " + b.getArbitrageBlockedHours() + " 个价差不足以覆盖效率损耗的低谷充电小时，避免亏损套利。")
                                : "本次分时电价下全部低谷充电时段均满足正向套利盈利门限。")));
        notes.add(String.format(
                "4. 期初/期末 SOC 存量边界：期初设置并限幅后的初始电量为 %.2f kWh，仿真结束时储能剩余 %.2f kWh（净变化 %+.2f kWh）；若传入非连续日期的样本日，系统已按天界隔离重置期初 SOC，避免跨月串用电量。",
                b.getInitSocKwh(), b.getFinalSocKwh(), b.getSocDeltaKwh()));
        notes.add(String.format(
                "5. 光伏收益单价双口径与零上网弃电规则：余电不上网（弃电 N 收益按 0 元计），中午 11:00–16:00 严格映射为大风季谷段/小风季谷+深谷电价。按【总发电量】计单价 = ΣY/ΣI = %.6f 元/kWh；按【实际消纳电量】计单价 = ΣY/Σ(I-N) = %.6f 元/kWh；若无弃电(100%%自发自用)理论单价 = Σ(I×C)/ΣI = %.6f 元/kWh。",
                kpi.getPvAvgPriceByGen(), kpi.getPvAvgPriceByConsumed(), kpi.getPvTheoreticalFullUseAvgPrice()));
        return notes;
    }

    private List<PvStorageSimulationResult.MonthlyStat> buildMonthlyStats(List<PvStorageHourlyRow> rows) {
        PvStorageSimulationResult.MonthlyStat[] arr = new PvStorageSimulationResult.MonthlyStat[13];
        for (int m = 1; m <= 12; m++) {
            arr[m] = new PvStorageSimulationResult.MonthlyStat();
            arr[m].setMonth(m);
        }
        for (PvStorageHourlyRow r : rows) {
            int m = Integer.parseInt(r.getTimestamp().substring(5, 7));
            PvStorageSimulationResult.MonthlyStat ms = arr[m];
            ms.setBaseLoadKwh(ms.getBaseLoadKwh() + r.getBaseLoad());
            ms.setHeatPumpKwh(ms.getHeatPumpKwh() + r.getHeatPumpLoad());
            ms.setOtherLoadKwh(ms.getOtherLoadKwh() + r.getOtherLoad());
            ms.setTotalLoadKwh(ms.getTotalLoadKwh() + r.getTotalLoad());
            ms.setPvGenKwh(ms.getPvGenKwh() + r.getPvPower());
            ms.setPvDirectKwh(ms.getPvDirectKwh() + r.getPvDirectToLoad());
            ms.setPvCurtailmentKwh(ms.getPvCurtailmentKwh() + r.getPvCurtailment());
            ms.setPvRevenueYuan(ms.getPvRevenueYuan() + r.getPvHourlyRevenue());
            ms.setEssRevenueYuan(ms.getEssRevenueYuan() + r.getEssHourlyRevenue());
            ms.setHeatPumpCostYuan(ms.getHeatPumpCostYuan() + r.getHeatPumpLoad() * r.getTariff());
            ms.setGridSupplyKwh(ms.getGridSupplyKwh() + r.getGridActualSupply());
        }
        for (int m = 1; m <= 12; m++) {
            PvStorageSimulationResult.MonthlyStat ms = arr[m];
            double cons = Math.max(0.0, ms.getPvGenKwh() - ms.getPvCurtailmentKwh());
            ms.setPvConsumedKwh(cons);
            ms.setPvAvgPriceByGen(ms.getPvGenKwh() > 1e-9 ? ms.getPvRevenueYuan() / ms.getPvGenKwh() : 0.0);
            ms.setPvAvgPriceByConsumed(cons > 1e-9 ? ms.getPvRevenueYuan() / cons : 0.0);
        }
        return Arrays.asList(arr).subList(1, 13);
    }

    private List<PvStorageSimulationResult.TypicalHourPoint> buildTypicalDay24h(List<PvStorageHourlyRow> rows) {
        PvStorageSimulationResult.TypicalHourPoint[] pts = new PvStorageSimulationResult.TypicalHourPoint[24];
        int[] cnt = new int[24];
        for (int h = 0; h < 24; h++) {
            pts[h] = new PvStorageSimulationResult.TypicalHourPoint();
            pts[h].setHourIndex(h);
            pts[h].setTimeLabel(String.format("%02d:00", h));
        }
        for (PvStorageHourlyRow r : rows) {
            int h = Integer.parseInt(r.getTimestamp().substring(11, 13));
            PvStorageSimulationResult.TypicalHourPoint p = pts[h];
            p.setBaseLoadKw(p.getBaseLoadKw() + r.getBaseLoad());
            p.setHeatPumpKw(p.getHeatPumpKw() + r.getHeatPumpLoad());
            p.setTotalLoadKw(p.getTotalLoadKw() + r.getTotalLoad());
            p.setPvPowerKw(p.getPvPowerKw() + r.getPvPower());
            p.setPvDirectKw(p.getPvDirectKw() + r.getPvDirectToLoad());
            p.setEssChargeKw(p.getEssChargeKw() + r.getTotalEssCharge());
            p.setEssDischargeKw(p.getEssDischargeKw() + r.getOverloadEssDischarge() + r.getPeakArbitrageEssDischarge());
            p.setGridSupplyKw(p.getGridSupplyKw() + r.getGridActualSupply());
            p.setSocKwh(p.getSocKwh() + r.getCurrentSocKwh());
            p.setTariff(p.getTariff() + r.getTariff());
            p.setEvAvailableKw(p.getEvAvailableKw() + r.getEvChargerAvailablePower());
            cnt[h]++;
        }
        for (int h = 0; h < 24; h++) {
            if (cnt[h] > 0) {
                double c = cnt[h];
                PvStorageSimulationResult.TypicalHourPoint p = pts[h];
                p.setBaseLoadKw(p.getBaseLoadKw() / c);
                p.setHeatPumpKw(p.getHeatPumpKw() / c);
                p.setTotalLoadKw(p.getTotalLoadKw() / c);
                p.setPvPowerKw(p.getPvPowerKw() / c);
                p.setPvDirectKw(p.getPvDirectKw() / c);
                p.setEssChargeKw(p.getEssChargeKw() / c);
                p.setEssDischargeKw(p.getEssDischargeKw() / c);
                p.setGridSupplyKw(p.getGridSupplyKw() / c);
                p.setSocKwh(p.getSocKwh() / c);
                p.setTariff(p.getTariff() / c);
                p.setEvAvailableKw(p.getEvAvailableKw() / c);
            }
        }
        return Arrays.asList(pts);
    }

    private List<PvStorageSimulationResult.DailyStat> buildDailyHeatmap(
            List<PvStorageHourlyRow> rows, Map<LocalDate, String> calendarMap) {
        Map<String, PvStorageSimulationResult.DailyStat> map = new LinkedHashMap<>();
        for (PvStorageHourlyRow r : rows) {
            String dateStr = r.getTimestamp().substring(0, 10);
            PvStorageSimulationResult.DailyStat ds = map.computeIfAbsent(dateStr, k -> {
                LocalDate d = LocalDate.parse(k, DATE_FMT);
                PvStorageSimulationResult.DailyStat item = new PvStorageSimulationResult.DailyStat();
                item.setDate(k);
                item.setMonth(d.getMonthValue());
                item.setWorkdayType(isWorkday(d, calendarMap) ? "WORKDAY" : "NON_WORKDAY");
                return item;
            });
            ds.setPvRevenueYuan(ds.getPvRevenueYuan() + r.getPvHourlyRevenue());
            ds.setEssRevenueYuan(ds.getEssRevenueYuan() + r.getEssHourlyRevenue());
            ds.setTotalLoadKwh(ds.getTotalLoadKwh() + r.getTotalLoad());
            ds.setPvGenKwh(ds.getPvGenKwh() + r.getPvPower());
        }
        return new ArrayList<>(map.values());
    }

    private Map<String, String> extractSourceModes(PvStorageSimulationRequest req) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("baseLoad", req.getBaseLoadSource() != null ? req.getBaseLoadSource().getSourceMode() : "EXISTING_SERVICE");
        m.put("heatPump", req.getHeatPumpSource() != null ? req.getHeatPumpSource().getSourceMode() : "BUILTIN_STRATEGY");
        m.put("pvBaseline", req.getPvBaselineSource() != null ? req.getPvBaselineSource().getSourceMode() : "BUILTIN_STRATEGY");
        m.put("otherLoadCount", String.valueOf(req.getOtherLoadSources() != null ? req.getOtherLoadSources().size() : 0));
        return m;
    }

    private static double val(Double v, double def) {
        return v != null ? v : def;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
