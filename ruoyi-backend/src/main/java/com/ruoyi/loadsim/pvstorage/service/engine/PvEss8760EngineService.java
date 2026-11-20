package com.ruoyi.loadsim.pvstorage.service.engine;

import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.pvstorage.domain.*;
import com.ruoyi.loadsim.pvstorage.service.provider.HourlySeriesProviderRegistry;
import com.ruoyi.loadsim.pvstorage.service.provider.SimulationRequestContext;
import com.ruoyi.loadsim.service.CalendarService;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 引擎一（8760小时逐时能量平衡与光储充调度）与引擎二（样本日按月份×工作日类型外推全年365天）核心计算服务
 */
@Service
public class PvEss8760EngineService {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final CalendarService calendarService;
    private final HourlySeriesProviderRegistry providerRegistry;
    private final LoadProjectMapper projectMapper;

    public PvEss8760EngineService(
            CalendarService calendarService,
            HourlySeriesProviderRegistry providerRegistry,
            LoadProjectMapper projectMapper) {
        this.calendarService = calendarService;
        this.providerRegistry = providerRegistry;
        this.projectMapper = projectMapper;
    }

    /**
     * 执行 8760 全年（或样本日）逐时仿真 + 365 天外推计算
     */
    public PvStorageSimulationResult simulate(PvStorageSimulationRequest req) {
        if (req == null) {
            req = new PvStorageSimulationRequest();
        }
        Long projectId = req.getProjectId() != null && req.getProjectId() > 0 ? req.getProjectId() : 1L;
        int simYear = req.getSimYear() != null ? req.getSimYear() : 2026;

        TouTariffConfig tariffConfig = req.getTariffConfig() != null
                ? req.getTariffConfig() : buildProjectDefaultTariff(projectId);
        HeatPumpStrategyConfig hpConfig = req.getHeatPumpConfig() != null
                ? req.getHeatPumpConfig() : HeatPumpStrategyConfig.createDefault();

        Map<LocalDate, String> calendarMap = loadCalendarMap(projectId, simYear, req.getHolidayOverrides());
        List<LocalDateTime> timeSlots = buildTimeSlots(simYear, req.getTimestamps());

        SimulationRequestContext ctx = new SimulationRequestContext(
                req, projectId, simYear, timeSlots, calendarMap, tariffConfig, hpConfig);

        double[] baseLoad = providerRegistry.resolveBaseLoad(ctx);
        double[] heatPumpLoad = providerRegistry.resolveHeatPumpLoad(ctx);
        double[] otherLoad = providerRegistry.resolveOtherLoad(ctx);
        double[] pvRawBaseline = providerRegistry.resolvePvBaseline(ctx);

        EngineRunContext runCtx = new EngineRunContext();
        List<PvStorageHourlyRow> allRows = runHourlyBalanceEngineInternal(
                req, timeSlots, tariffConfig, baseLoad, heatPumpLoad, otherLoad, pvRawBaseline, runCtx);

        PvStorageSimulationResult result = new PvStorageSimulationResult();
        result.setTotalHours(allRows.size());
        PvStorageSimulationResult.KpiSummary kpi = buildKpiSummary(allRows, req.resolveEffectiveAccountingMode());
        result.setKpi(kpi);
        result.setMonthlyStats(buildMonthlyStats(allRows));
        result.setTypicalDay24h(buildTypicalDay24h(allRows));
        result.setDailyHeatmap(buildDailyHeatmap(allRows, calendarMap));
        result.setExtrapolation365(extrapolate365(allRows, simYear, calendarMap));
        result.setHeatPump365(computeHeatPump365(simYear, calendarMap, tariffConfig, hpConfig));
        result.setAppliedTariffConfig(tariffConfig);
        result.setAppliedHeatPumpConfig(hpConfig);
        result.setAppliedSourceModes(extractSourceModes(req));
        result.setBillingBreakdown(buildBillingBreakdown(req, tariffConfig, allRows, kpi, runCtx));

        // 分页或全量返回逐时明细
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

    /**
     * 引擎一：8760 小时逐时能量平衡与光储充调度（向后兼容公开签名）
     */
    public List<PvStorageHourlyRow> runHourlyBalanceEngine(
            PvStorageSimulationRequest req,
            List<LocalDateTime> timeSlots,
            TouTariffConfig tariffConfig,
            double[] baseLoad,
            double[] heatPumpLoad,
            double[] otherLoad,
            double[] pvRawBaseline) {
        return runHourlyBalanceEngineInternal(
                req, timeSlots, tariffConfig, baseLoad, heatPumpLoad, otherLoad, pvRawBaseline, new EngineRunContext());
    }

    private static class EngineRunContext {
        double initSocKwh;
        double finalSocKwh;
        int arbitrageBlockedHours;
    }

    private List<PvStorageHourlyRow> runHourlyBalanceEngineInternal(
            PvStorageSimulationRequest req,
            List<LocalDateTime> timeSlots,
            TouTariffConfig tariffConfig,
            double[] baseLoad,
            double[] heatPumpLoad,
            double[] otherLoad,
            double[] pvRawBaseline,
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
        double pvBaseRef = val(req.getPvBaseCapRef(), 187.0);
        if (pvBaseRef <= 1e-9) {
            pvBaseRef = 187.0;
        }
        String accountingMode = req.resolveEffectiveAccountingMode();
        double roundTripEff = Math.max(0.01, etaCh * etaDis);
        double[] maxPeakTariffByMonth = computeMonthMaxPeakTariffs(tariffConfig);

        double initialBoundedSoc = clamp(Math.min(eInit, eMax), 0.0, eMax);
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

            // 1. 基础时间与电价映射
            int zFlag = tariffConfig.getPeakFlag(month, hour);
            String bPeriod = tariffConfig.getPeriodLabel(zFlag);
            double cTariff = tariffConfig.getTariff(month, zFlag);

            // 2. 多源负荷汇总与变压器超载判定
            double dBase = t < baseLoad.length ? baseLoad[t] : 0.0;
            double eHp = t < heatPumpLoad.length ? heatPumpLoad[t] : 0.0;
            double fOther = t < otherLoad.length ? otherLoad[t] : 0.0;
            double gTotal = dBase + eHp + fOther;
            boolean hOverload = gTotal > pTr;
            double jOverloadPow = Math.max(0.0, gTotal - pTr);

            // 3. 光伏出力与自发自用消纳
            double aeRaw = t < pvRawBaseline.length ? pvRawBaseline[t] : 0.0;
            double iPv = aeRaw * (pvCap / pvBaseRef);
            double kDirect = Math.min(gTotal, iPv);
            double lSurplus = Math.max(0.0, iPv - gTotal);
            double oNetLoad = Math.max(0.0, gTotal - iPv);

            // 4. 当前小时初储能可用电量更新（非连续日期样本自动隔离，不跨月串联 SOC）
            double uSoc;
            boolean contiguousHour = prevDt != null && ChronoUnit.HOURS.between(prevDt, dt) == 1;
            if (!contiguousHour) {
                uSoc = initialBoundedSoc;
            } else {
                double nextSoc = prevU + prevT * etaCh - (prevP + prevQ) / etaDis;
                uSoc = clamp(nextSoc, 0.0, eMax);
            }

            // 5. 储能充放电与电网交互（谷段电网买电套利需校验当月高峰电价足以覆盖效率损耗）
            double mPvToEss = Math.min(lSurplus, Math.min(pChMax, Math.max(0.0, (eMax - uSoc) / etaCh)));
            double nCurtail = lSurplus - mPvToEss;
            double rMargin = Math.max(0.0, pTr - oNetLoad);

            double sGridToEss = 0.0;
            if (zFlag < 0 && eMax > 0) {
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

            double availDischargeKwh = Math.max(0.0, (uSoc - eMin) * etaDis);
            double pOverloadDis = 0.0;
            if (oNetLoad > pTr) {
                pOverloadDis = Math.min(oNetLoad - pTr, Math.min(pDisMax, availDischargeKwh));
            }

            double qArbitrageDis = 0.0;
            if (zFlag > 0 && Math.abs(mPvToEss + sGridToEss) <= 1e-9) {
                double needAfterP = Math.max(0.0, oNetLoad - pOverloadDis);
                double pDisRemain = Math.max(0.0, pDisMax - pOverloadDis);
                double eDisRemain = Math.max(0.0, availDischargeKwh - pOverloadDis);
                qArbitrageDis = Math.min(needAfterP, Math.min(pDisRemain, eDisRemain));
            }

            // 6. 电网实际供电、实省电费总账与光储分账核算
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
                // MARGINAL 默认推荐口径：光伏按直供省电 K*C，储能按 ((P+Q)-S)*C，合计数严格等于实省电费 (G-V)*C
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

        runCtx.finalSocKwh = n > 0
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

    /**
     * 引擎二：样本日按「月份 × 工作日/非工作日」映射全年 365 天收益外推引擎
     */
    public PvStorageSimulationResult.Extrapolation365Result extrapolate365(
            List<PvStorageHourlyRow> hourlyRows,
            int year,
            Map<LocalDate, String> calendarMap) {

        // Step 1: 按日期 yyyy-MM-dd 分组聚合样本日指标
        Map<LocalDate, double[]> dailyAgg = new TreeMap<>();
        for (PvStorageHourlyRow r : hourlyRows) {
            LocalDate d = LocalDate.parse(r.getTimestamp().substring(0, 10), DATE_FMT);
            double[] acc = dailyAgg.computeIfAbsent(d, k -> new double[3]);
            acc[0] += r.getPvHourlyRevenue();
            acc[1] += r.getEssHourlyRevenue();
            acc[2] += r.getActualBillSavedYuan();
        }

        // Step 2: 计算 12 个月 × 2 类日型的样本日均值 (AVERAGEIFS)
        double[][] pvSum = new double[13][2];
        double[][] essSum = new double[13][2];
        double[][] savedSum = new double[13][2];
        int[][] cnt = new int[13][2];

        for (Map.Entry<LocalDate, double[]> entry : dailyAgg.entrySet()) {
            LocalDate d = entry.getKey();
            int m = d.getMonthValue();
            int wIdx = isWorkday(d, calendarMap) ? 0 : 1; // 0=WORKDAY, 1=NON_WORKDAY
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
                    // 若某月缺少某日类型样本，回退至同月另一日类型均值
                    pvAvg[m][w] = pvSum[m][1 - w] / cnt[m][1 - w];
                    essAvg[m][w] = essSum[m][1 - w] / cnt[m][1 - w];
                    savedAvg[m][w] = savedSum[m][1 - w] / cnt[m][1 - w];
                }
            }
        }

        // Step 3: 映射至全年 365 天日历并汇总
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

    /**
     * 热泵全年 365 天策略电费表（热泵运行电费 Sheet）
     */
    public PvStorageSimulationResult.HeatPump365Result computeHeatPump365(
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

    /**
     * 解析上传的 Excel (.xls/.xlsx) 或 CSV/文本时序数据，提取数值序列与时间戳
     */
    public Map<String, Object> parseImportedSeries(MultipartFile file, String textContent) throws Exception {
        List<String> timestamps = new ArrayList<>();
        Map<String, List<Double>> columns = new LinkedHashMap<>();

        if (file != null && !file.isEmpty()) {
            String fname = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase() : "";
            if (fname.endsWith(".xlsx") || fname.endsWith(".xls")) {
                try (Workbook wb = WorkbookFactory.create(file.getInputStream())) {
                    Sheet sheet = wb.getSheetAt(0);
                    DataFormatter fmt = new DataFormatter();
                    FormulaEvaluator evaluator = wb.getCreationHelper().createFormulaEvaluator();
                    List<String> headers = new ArrayList<>();
                    boolean checkedHeader = false;
                    for (int r = 0; r <= sheet.getLastRowNum(); r++) {
                        Row row = sheet.getRow(r);
                        if (row == null || row.getLastCellNum() <= 0) continue;
                        int lastCol = row.getLastCellNum();
                        if (!checkedHeader) {
                            checkedHeader = true;
                            boolean firstRowIsHeader = false;
                            for (int c = 0; c < lastCol; c++) {
                                String cellVal = formatCell(row.getCell(c), fmt, evaluator);
                                headers.add(cellVal.isEmpty() ? ("列" + (c + 1)) : cellVal);
                                if (!cellVal.isEmpty() && parseNumber(cellVal) == null && !looksLikeDateOrTime(cellVal)) {
                                    firstRowIsHeader = true;
                                }
                            }
                            if (firstRowIsHeader) {
                                continue;
                            } else {
                                headers.clear();
                                for (int c = 0; c < lastCol; c++) {
                                    headers.add("列" + (c + 1));
                                }
                            }
                        }
                        for (int c = 0; c < lastCol; c++) {
                            String cellVal = formatCell(row.getCell(c), fmt, evaluator);
                            String colName = c < headers.size() ? headers.get(c) : ("列" + (c + 1));
                            Double num = parseNumber(cellVal);
                            if (c == 0 && num == null && looksLikeDateOrTime(cellVal)) {
                                timestamps.add(cellVal.replace("/", "-"));
                            } else if (num != null) {
                                columns.computeIfAbsent(colName, k -> new ArrayList<>()).add(num);
                            }
                        }
                    }
                }
            } else {
                byte[] bytes = file.getBytes();
                String rawText = decodeTextWithFallback(bytes);
                try (BufferedReader br = new BufferedReader(new java.io.StringReader(rawText))) {
                    parseTextLines(br, timestamps, columns);
                }
            }
        } else if (textContent != null && !textContent.trim().isEmpty()) {
            try (BufferedReader br = new BufferedReader(new java.io.StringReader(textContent))) {
                parseTextLines(br, timestamps, columns);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("timestamps", timestamps);
        result.put("columns", columns);
        List<Double> primarySeries = columns.isEmpty() ? Collections.emptyList() : columns.values().iterator().next();
        result.put("series", primarySeries);
        result.put("count", primarySeries.size());
        return result;
    }

    private void parseTextLines(BufferedReader br, List<String> timestamps, Map<String, List<Double>> columns) throws Exception {
        String line;
        List<String> headers = new ArrayList<>();
        boolean checkedHeader = false;
        while ((line = br.readLine()) != null) {
            line = line.replace("\uFEFF", "").trim();
            if (line.isEmpty()) continue;
            // 若包含逗号、制表符或分号，则按分隔符拆分，避免把 "2026-01-01 00:00:00" 中间的空格拆开
            String[] parts = (line.contains(",") || line.contains("\t") || line.contains(";"))
                    ? line.split("[,\\t;]+")
                    : line.split("\\s+");
            if (!checkedHeader) {
                checkedHeader = true;
                boolean hasTextHeader = false;
                for (String p : parts) {
                    String trimmed = p.trim();
                    if (!trimmed.isEmpty() && parseNumber(trimmed) == null && !looksLikeDateOrTime(trimmed)) {
                        hasTextHeader = true;
                        break;
                    }
                }
                if (hasTextHeader) {
                    for (int i = 0; i < parts.length; i++) {
                        String h = parts[i].trim();
                        headers.add(h.isEmpty() ? ("列" + (i + 1)) : h);
                    }
                    continue;
                } else {
                    for (int i = 0; i < parts.length; i++) {
                        headers.add("列" + (i + 1));
                    }
                }
            }
            for (int c = 0; c < parts.length; c++) {
                String p = parts[c].trim();
                String colName = c < headers.size() ? headers.get(c) : ("列" + (c + 1));
                Double num = parseNumber(p);
                if (c == 0 && num == null && looksLikeDateOrTime(p) && parts.length > 1) {
                    timestamps.add(p.replace("/", "-"));
                } else if (num != null) {
                    columns.computeIfAbsent(colName, k -> new ArrayList<>()).add(num);
                }
            }
        }
    }

    private String formatCell(Cell cell, DataFormatter fmt, FormulaEvaluator evaluator) {
        if (cell == null) return "";
        try {
            return fmt.formatCellValue(cell, evaluator).trim();
        } catch (Exception e) {
            return fmt.formatCellValue(cell).trim();
        }
    }

    private Double parseNumber(String s) {
        if (s == null || s.isEmpty()) return null;
        String clean = s.replace(",", "").trim();
        if (clean.isEmpty()) return null;
        try {
            double v = Double.parseDouble(clean);
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean looksLikeDateOrTime(String s) {
        if (s == null) return false;
        return s.contains("-") || s.contains("/") || s.contains(":");
    }

    private String decodeTextWithFallback(byte[] bytes) {
        String utf8 = new String(bytes, StandardCharsets.UTF_8);
        if (!utf8.contains("\uFFFD")) {
            return utf8;
        }
        return new String(bytes, java.nio.charset.Charset.forName("GBK"));
    }

    /**
     * 导出包含 25 列 (A~Y) 8760 明细表、365 天收益外推表与热泵电费表的完整 Excel
     */
    public byte[] exportExcel(PvStorageSimulationRequest req) throws Exception {
        PvStorageSimulationRequest exportReq = req != null ? req : new PvStorageSimulationRequest();
        exportReq.setReturnAllHourly(true);
        PvStorageSimulationResult res = simulate(exportReq);

        try (SXSSFWorkbook wb = new SXSSFWorkbook(500);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            // Sheet 1: 8760逐时仿真明细 (A~Y + Z + AE + 分账收益 + 实省电费总账)
            Sheet s1 = wb.createSheet("8760逐时仿真明细");
            String[] h1 = {
                    "A_时间戳", "B_时段名称", "C_分时电价(元/kWh)", "D_日常基础负荷(kW)", "E_热泵运行负荷(kW)",
                    "F_其他负荷(kW)", "G_总负荷(kW)", "H_是否超载", "I_光伏发电功率(kW)", "J_超载功率(kW)",
                    "K_光伏直供负荷(kW)", "L_光伏余电(kW)", "M_光伏余电充储能(kW)", "N_光伏弃电(kW)",
                    "O_光伏直供后净负荷(kW)", "P_超载削峰放电(kW)", "Q_高电价套利放电(kW)", "R_变压器富余容量(kW)",
                    "S_低谷电网充储能(kW)", "T_储能总充电(kW)", "U_小时初储能电量(kWh)", "V_电网实际供电(kW)",
                    "W_缺电功率(kW)", "X_储能单小时收益(元)", "Y_可供充电桩余量(kW)", "Z_时段标志",
                    "AE_187kWp基准出力(kW)", "光伏单小时收益(元)", "无光储基准电费(元)", "有光储实付电费(元)", "实省电费总账(元)"
            };
            Row r0 = s1.createRow(0);
            for (int c = 0; c < h1.length; c++) {
                r0.createCell(c).setCellValue(h1[c]);
            }
            List<PvStorageHourlyRow> rows = res.getHourlyRows();
            for (int i = 0; i < rows.size(); i++) {
                PvStorageHourlyRow d = rows.get(i);
                Row r = s1.createRow(i + 1);
                r.createCell(0).setCellValue(d.getTimestamp());
                r.createCell(1).setCellValue(d.getPeriodType());
                r.createCell(2).setCellValue(d.getTariff());
                r.createCell(3).setCellValue(d.getBaseLoad());
                r.createCell(4).setCellValue(d.getHeatPumpLoad());
                r.createCell(5).setCellValue(d.getOtherLoad());
                r.createCell(6).setCellValue(d.getTotalLoad());
                r.createCell(7).setCellValue(d.isOverload() ? "是" : "否");
                r.createCell(8).setCellValue(d.getPvPower());
                r.createCell(9).setCellValue(d.getOverloadPower());
                r.createCell(10).setCellValue(d.getPvDirectToLoad());
                r.createCell(11).setCellValue(d.getPvSurplus());
                r.createCell(12).setCellValue(d.getPvToEssCharge());
                r.createCell(13).setCellValue(d.getPvCurtailment());
                r.createCell(14).setCellValue(d.getNetLoadAfterPv());
                r.createCell(15).setCellValue(d.getOverloadEssDischarge());
                r.createCell(16).setCellValue(d.getPeakArbitrageEssDischarge());
                r.createCell(17).setCellValue(d.getTransformerMargin());
                r.createCell(18).setCellValue(d.getGridToEssCharge());
                r.createCell(19).setCellValue(d.getTotalEssCharge());
                r.createCell(20).setCellValue(d.getCurrentSocKwh());
                r.createCell(21).setCellValue(d.getGridActualSupply());
                r.createCell(22).setCellValue(d.getPowerShortage());
                r.createCell(23).setCellValue(d.getEssHourlyRevenue());
                r.createCell(24).setCellValue(d.getEvChargerAvailablePower());
                r.createCell(25).setCellValue(d.getPeakFlag());
                r.createCell(26).setCellValue(d.getPvRawBaseline());
                r.createCell(27).setCellValue(d.getPvHourlyRevenue());
                r.createCell(28).setCellValue(d.getBaselineGridCostYuan());
                r.createCell(29).setCellValue(d.getActualGridCostYuan());
                r.createCell(30).setCellValue(d.getActualBillSavedYuan());
            }

            // Sheet 2: 365天收益外推汇总
            Sheet s2 = wb.createSheet("365天收益外推汇总");
            Row s2h = s2.createRow(0);
            String[] h2 = {"月份", "样本工作日天数", "样本非工作日天数", "全年工作日天数", "全年非工作日天数",
                    "工作日日均光伏收益(元)", "非工作日日均光伏收益(元)", "月外推光伏总收益(元)",
                    "工作日日均储能收益(元)", "非工作日日均储能收益(元)", "月外推储能总收益(元)"};
            for (int c = 0; c < h2.length; c++) s2h.createCell(c).setCellValue(h2[c]);
            List<PvStorageSimulationResult.MonthWorkdayAvg> mat = res.getExtrapolation365().getMonthlyMatrix();
            for (int i = 0; i < mat.size(); i++) {
                PvStorageSimulationResult.MonthWorkdayAvg m = mat.get(i);
                Row r = s2.createRow(i + 1);
                r.createCell(0).setCellValue(m.getMonth() + "月");
                r.createCell(1).setCellValue(m.getWorkdaySampleCount());
                r.createCell(2).setCellValue(m.getNonWorkdaySampleCount());
                r.createCell(3).setCellValue(m.getCalendarWorkdayCount());
                r.createCell(4).setCellValue(m.getCalendarNonWorkdayCount());
                r.createCell(5).setCellValue(m.getWorkdayAvgPvRev());
                r.createCell(6).setCellValue(m.getNonWorkdayAvgPvRev());
                r.createCell(7).setCellValue(m.getMonthTotalPvRev());
                r.createCell(8).setCellValue(m.getWorkdayAvgEssRev());
                r.createCell(9).setCellValue(m.getNonWorkdayAvgEssRev());
                r.createCell(10).setCellValue(m.getMonthTotalEssRev());
            }

            // Sheet 3: 热泵全年电费
            Sheet s3 = wb.createSheet("热泵12时段全年电费");
            Row s3h = s3.createRow(0);
            String[] h3 = {"序号", "日期区间", "工况说明", "工作日日耗电(kWh)", "非工作日日耗电(kWh)", "全年天数", "区间总耗电(kWh)", "区间总电费(元)"};
            for (int c = 0; c < h3.length; c++) s3h.createCell(c).setCellValue(h3[c]);
            List<PvStorageSimulationResult.HeatPumpPeriodRow> hpList = res.getHeatPump365().getPeriodSummaries();
            for (int i = 0; i < hpList.size(); i++) {
                PvStorageSimulationResult.HeatPumpPeriodRow p = hpList.get(i);
                Row r = s3.createRow(i + 1);
                r.createCell(0).setCellValue(p.getSeq());
                r.createCell(1).setCellValue(p.getDateRange());
                r.createCell(2).setCellValue(p.getConditionName());
                r.createCell(3).setCellValue(p.getWorkdayDailyKwh());
                r.createCell(4).setCellValue(p.getNonWorkdayDailyKwh());
                r.createCell(5).setCellValue(p.getDaysCount());
                r.createCell(6).setCellValue(p.getTotalKwh());
                r.createCell(7).setCellValue(p.getTotalCostYuan());
            }

            // Sheet 4: 计费口径与实省电费总账核对
            writeBillingAccountingSheet(wb, res);

            wb.write(bos);
            wb.dispose();
            return bos.toByteArray();
        }
    }

    private void writeBillingAccountingSheet(SXSSFWorkbook wb, PvStorageSimulationResult res) {
        Sheet s4 = wb.createSheet("计费口径与实省电费总账");
        PvStorageSimulationResult.KpiSummary k = res.getKpi();
        PvStorageSimulationResult.BillingBreakdown b = res.getBillingBreakdown();
        String[][] rows = {
                {"项目", "数值 / 公式", "说明"},
                {"分账计费口径", b != null ? b.getAccountingModeLabel() : k.getAccountingMode(), "支持 MARGINAL / EXCEL_TRANSFER / EXCEL_8760_GROSS"},
                {"电价模式", b != null ? b.getPricingModeLabel() : "-", "分时电价 (TOU) 或固定电价 (FIXED)"},
                {"光伏单小时收益公式", b != null ? b.getPvRevenueFormula() : "-", "按所选口径归因到光伏侧的省电收益"},
                {"储能单小时收益公式", b != null ? b.getEssRevenueFormula() : "-", "按所选口径归因到储能侧的净收益"},
                {"无光储基准电网电费 (元)", String.format("%.2f", k.getBaselineGridCostYuan()), "SUM(总负荷G × 电价C)"},
                {"有光储实付电网电费 (元)", String.format("%.2f", k.getActualGridCostYuan()), "SUM(电网实际供电V × 电价C)，含低谷充储电费"},
                {"实省电费总账 (元)", String.format("%.2f", k.getActualTotalSavingsYuan()), "基准电费 - 实付电费 = SUM((G - V) × C)"},
                {"电费节省率 (%)", String.format("%.2f%%", k.getBillSavingsRate()), "实省电费总账 / 无光储基准电费"},
                {"光伏全年分账收益 (元)", String.format("%.2f", k.getTotalPvRevenueYuan()), "其中直供基准 SUM(K×C)=" + String.format("%.2f", k.getPvDirectRevenueYuan())},
                {"储能全年分账净收益 (元)", String.format("%.2f", k.getTotalEssRevenueYuan()), "放电总值 SUM((P+Q)×C)=" + String.format("%.2f", k.getEssDischargeValueYuan()) + "，低谷购电 SUM(S×C)=" + String.format("%.2f", k.getGridEssChargeCostYuan())},
                {"光伏 + 储能分账合计 (元)", String.format("%.2f", k.getCombinedAccountedRevenueYuan()), "与实省电费总账差额=" + String.format("%.2f", k.getAccountingOverlapDeltaYuan())},
                {"光伏余电充储总量 M (kWh)", String.format("%.2f", k.getTotalPvToEssKwh()), "真实由光伏余电充入储能的电量"},
                {"电网低谷充储总量 S (kWh)", String.format("%.2f", k.getTotalGridToEssKwh()), "低谷时段从电网购买充入储能的电量"},
                {"期初 / 期末储能电量 (kWh)", b != null ? String.format("%.2f / %.2f (Δ=%.2f)", b.getInitSocKwh(), b.getFinalSocKwh(), b.getSocDeltaKwh()) : "-", "跨年或期末剩余未放电量的物理存量变化"}
        };
        for (int i = 0; i < rows.length; i++) {
            Row r = s4.createRow(i);
            for (int c = 0; c < rows[i].length; c++) {
                r.createCell(c).setCellValue(rows[i][c]);
            }
        }
    }

    /**
     * 预览指定分类的 8760 内置曲线，并支持按目标年总电量 (kWh) 等比例校准
     */
    public Map<String, Object> previewBuiltinSeries(
            PvStorageSimulationRequest req,
            String category,
            Double targetAnnualEnergyKwh) {
        if (req == null) {
            req = new PvStorageSimulationRequest();
        }
        Long projectId = req.getProjectId() != null && req.getProjectId() > 0 ? req.getProjectId() : 1L;
        int simYear = req.getSimYear() != null ? req.getSimYear() : 2026;
        TouTariffConfig tariffConfig = req.getTariffConfig() != null
                ? req.getTariffConfig() : buildProjectDefaultTariff(projectId);
        HeatPumpStrategyConfig hpConfig = req.getHeatPumpConfig() != null
                ? req.getHeatPumpConfig() : HeatPumpStrategyConfig.createDefault();
        Map<LocalDate, String> calendarMap = loadCalendarMap(projectId, simYear, req.getHolidayOverrides());
        List<LocalDateTime> timeSlots = buildTimeSlots(simYear, req.getTimestamps());

        SimulationRequestContext ctx = new SimulationRequestContext(
                req, projectId, simYear, timeSlots, calendarMap, tariffConfig, hpConfig);

        String cat = category != null ? category.trim().toUpperCase() : "BASE_LOAD";
        double[] rawSeries;
        if ("HEAT_PUMP_LOAD".equals(cat)) {
            rawSeries = providerRegistry.resolveHeatPumpLoad(ctx);
        } else if ("PV_BASELINE".equals(cat)) {
            rawSeries = providerRegistry.resolvePvBaseline(ctx);
        } else if ("OTHER_LOAD".equals(cat)) {
            rawSeries = providerRegistry.resolveOtherLoad(ctx);
        } else {
            rawSeries = providerRegistry.resolveBaseLoad(ctx);
        }

        double rawAnnualKwh = 0.0;
        double rawPeakKw = 0.0;
        for (double v : rawSeries) {
            rawAnnualKwh += v;
            if (v > rawPeakKw) rawPeakKw = v;
        }

        double calibrationRatio = 1.0;
        if (targetAnnualEnergyKwh != null && targetAnnualEnergyKwh > 0 && rawAnnualKwh > 1e-9) {
            calibrationRatio = targetAnnualEnergyKwh / rawAnnualKwh;
        }

        double[] calibrated = new double[rawSeries.length];
        double calibratedAnnualKwh = 0.0;
        double calibratedPeakKw = 0.0;
        double[] monthlyKwh = new double[12];
        double[] typical24h = new double[24];
        int[] typicalCnt = new int[24];

        for (int i = 0; i < rawSeries.length; i++) {
            double val = rawSeries[i] * calibrationRatio;
            calibrated[i] = val;
            calibratedAnnualKwh += val;
            if (val > calibratedPeakKw) calibratedPeakKw = val;
            if (i < timeSlots.size()) {
                LocalDateTime dt = timeSlots.get(i);
                monthlyKwh[dt.getMonthValue() - 1] += val;
                int h = dt.getHour();
                typical24h[h] += val;
                typicalCnt[h]++;
            }
        }
        for (int h = 0; h < 24; h++) {
            if (typicalCnt[h] > 0) {
                typical24h[h] /= typicalCnt[h];
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("category", cat);
        out.put("totalHours", rawSeries.length);
        out.put("rawAnnualKwh", rawAnnualKwh);
        out.put("rawPeakKw", rawPeakKw);
        out.put("calibrationRatio", calibrationRatio);
        out.put("calibratedAnnualKwh", calibratedAnnualKwh);
        out.put("calibratedPeakKw", calibratedPeakKw);
        out.put("monthlyKwh", monthlyKwh);
        out.put("typical24h", typical24h);
        return out;
    }

    private TouTariffConfig buildProjectDefaultTariff(Long projectId) {
        TouTariffConfig cfg = TouTariffConfig.createDefault();
        if (projectMapper != null && projectId != null) {
            LoadProject proj = projectMapper.selectById(projectId);
            if (proj != null && "SCHOOL".equalsIgnoreCase(proj.getSceneType())) {
                cfg.setPricingMode("FIXED");
            }
        }
        return cfg;
    }

    private Map<LocalDate, String> loadCalendarMap(Long projectId, int year, Map<String, String> overrides) {
        Map<LocalDate, String> map = new HashMap<>(calendarService.ensureAndGetYearCalendarMap(projectId, year));
        if (overrides != null) {
            for (Map.Entry<String, String> e : overrides.entrySet()) {
                try {
                    LocalDate d = LocalDate.parse(e.getKey(), DATE_FMT);
                    map.put(d, e.getValue());
                } catch (Exception ignored) {
                }
            }
        }
        return map;
    }

    private boolean isWorkday(LocalDate d, Map<LocalDate, String> calendarMap) {
        String type = calendarMap.get(d);
        if (type != null) {
            return "WORKDAY".equalsIgnoreCase(type);
        }
        int dow = d.getDayOfWeek().getValue();
        return dow >= 1 && dow <= 5;
    }

    private List<LocalDateTime> buildTimeSlots(int year, List<String> rawTimestamps) {
        if (rawTimestamps != null && !rawTimestamps.isEmpty()) {
            List<LocalDateTime> list = new ArrayList<>(rawTimestamps.size());
            DateTimeFormatter shortFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
            for (String s : rawTimestamps) {
                String clean = s.trim().replace("T", " ");
                if (clean.length() == 16) {
                    list.add(LocalDateTime.parse(clean, shortFmt));
                } else {
                    list.add(LocalDateTime.parse(clean, TS_FMT));
                }
            }
            return list;
        }
        List<LocalDateTime> slots = new ArrayList<>(8760);
        LocalDate d = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        while (!d.isAfter(end)) {
            if (!(d.getMonthValue() == 2 && d.getDayOfMonth() == 29)) {
                for (int h = 0; h < 24; h++) {
                    slots.add(d.atTime(h, 0));
                }
            }
            d = d.plusDays(1);
        }
        return slots;
    }

    private PvStorageSimulationResult.KpiSummary buildKpiSummary(List<PvStorageHourlyRow> rows, String accountingMode) {
        PvStorageSimulationResult.KpiSummary k = new PvStorageSimulationResult.KpiSummary();
        double sumD = 0, sumE = 0, sumF = 0, sumG = 0, sumI = 0, sumK = 0, sumM = 0, sumS = 0, sumN = 0;
        double sumPvRev = 0, sumHpCost = 0, sumGridNormalCost = 0, sumEssRev = 0;
        double sumEssCh = 0, sumEssDis = 0, sumGridSupply = 0;
        double sumBaselineCost = 0, sumActualCost = 0, sumActualSaved = 0, sumGridEssCost = 0;
        double sumPvDirectRev = 0, sumPvTransferVal = 0, sumEssDisVal = 0;
        int overCnt = 0, shortCnt = 0;
        double maxOver = 0, maxShort = 0;

        for (PvStorageHourlyRow r : rows) {
            double c = r.getTariff();
            sumD += r.getBaseLoad();
            sumE += r.getHeatPumpLoad();
            sumF += r.getOtherLoad();
            sumG += r.getTotalLoad();
            sumI += r.getPvPower();
            sumK += r.getPvDirectToLoad();
            sumM += r.getPvToEssCharge();
            sumS += r.getGridToEssCharge();
            sumN += r.getPvCurtailment();
            sumPvRev += r.getPvHourlyRevenue();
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
        k.setAccountingMode(accountingMode);
        k.setTotalBaseLoadKwh(sumD);
        k.setTotalHeatPumpKwh(sumE);
        k.setTotalOtherLoadKwh(sumF);
        k.setTotalLoadKwh(sumG);
        k.setTotalPvGenKwh(sumI);
        k.setTotalPvDirectKwh(sumK);
        k.setPvSelfUseRate(sumI > 1e-9 ? ((sumK + sumM) / sumI) * 100.0 : 0.0);
        k.setTotalPvCurtailmentKwh(sumN);
        k.setPvCurtailmentRate(sumI > 1e-9 ? (sumN / sumI) * 100.0 : 0.0);
        k.setTotalPvRevenueYuan(sumPvRev);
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

    private static boolean isNumeric(String s) {
        if (s == null || s.isEmpty()) return false;
        try {
            Double.parseDouble(s);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
