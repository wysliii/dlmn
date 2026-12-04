package com.ruoyi.loadsim.algorithm;

import com.ruoyi.loadsim.domain.EnergyCalibrationSummaryDto;
import com.ruoyi.loadsim.domain.EnergyCalibrationSummaryDto.MonthCalibrationReport;
import com.ruoyi.loadsim.domain.LoadSimulated8760;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * 8760 逐时负荷月度/年度电量校准器（纯计算逻辑，零 Spring 依赖）。
 * <p>
 * 支持：
 * 1) 12 个月分月电量独立校准（及部分月份 + 年度余量兜底）；
 * 2) 保留基荷模式（BASELOAD_PRESERVING）：自动按夜间低谷/低分位估算基荷底盘 b0，
 *    仅缩放高于 b0 的温敏/占用增量部分，不扭曲夜间与闭馆基荷；
 * 3) 数据来源优先级保护：MANUAL 手动日永不缩放，ORIGINAL 实测日在模拟日可独立吸收目标时保持原值不变；
 * 4) 物理安全护栏：增量缩放比超出 [0.05, 6.0]、目标低于基荷或无峰谷增量时自动安全降级为等比缩放。
 */
public class MonthlyEnergyCalibrator {

    private static final double SIM_ONLY_MIN_RATIO = 0.15;
    private static final double SIM_ONLY_MAX_RATIO = 5.0;
    private static final double VAR_ALPHA_MIN = 0.05;
    private static final double VAR_ALPHA_MAX = 6.0;

    public EnergyCalibrationSummaryDto calibrate(
            List<LoadSimulated8760> rows,
            Map<Integer, Double> monthlyTargetEnergies,
            Double targetAnnualEnergy,
            String calibrationMode,
            Double fixedBaseloadKw) {

        EnergyCalibrationSummaryDto summary = new EnergyCalibrationSummaryDto();
        String normalizedMode = "PROPORTIONAL".equalsIgnoreCase(calibrationMode)
                ? "PROPORTIONAL" : "BASELOAD_PRESERVING";
        summary.setCalibrationMode(normalizedMode);
        Double cleanFixedBaseload = (fixedBaseloadKw != null && !Double.isNaN(fixedBaseloadKw) && fixedBaseloadKw >= 0.0)
                ? round4(fixedBaseloadKw) : null;
        summary.setFixedBaseloadKw(cleanFixedBaseload);

        if (rows == null || rows.isEmpty()) {
            summary.setCalibrationType("NONE");
            summary.setTotalBeforeEnergyKwh(0.0);
            summary.setTotalAfterEnergyKwh(0.0);
            return summary;
        }

        Map<Integer, Double> validMonthly = new TreeMap<>();
        if (monthlyTargetEnergies != null) {
            for (Map.Entry<Integer, Double> e : monthlyTargetEnergies.entrySet()) {
                Integer m = e.getKey();
                Double v = e.getValue();
                if (m != null && m >= 1 && m <= 12 && v != null && !Double.isNaN(v) && !Double.isInfinite(v) && v > 1e-6) {
                    validMonthly.put(m, v);
                }
            }
        }
        boolean hasMonthly = !validMonthly.isEmpty();
        boolean hasAnnual = targetAnnualEnergy != null && !Double.isNaN(targetAnnualEnergy)
                && !Double.isInfinite(targetAnnualEnergy) && targetAnnualEnergy > 1e-6;

        Map<Integer, List<LoadSimulated8760>> byMonth = new TreeMap<>();
        for (int m = 1; m <= 12; m++) {
            byMonth.put(m, new ArrayList<LoadSimulated8760>());
        }
        for (LoadSimulated8760 r : rows) {
            int m = (r.getMonthNum() != null && r.getMonthNum() >= 1 && r.getMonthNum() <= 12)
                    ? r.getMonthNum() : (r.getDataDate() != null ? r.getDataDate().getMonthValue() : 1);
            byMonth.get(m).add(r);
        }

        double[] beforeEnergyByMonth = new double[13];
        double[] beforePeakByMonth = new double[13];
        double totalBefore = 0.0;
        for (int m = 1; m <= 12; m++) {
            double mSum = 0.0;
            double mPeak = 0.0;
            for (LoadSimulated8760 r : byMonth.get(m)) {
                double p = activeOf(r);
                mSum += p;
                if (p > mPeak) mPeak = p;
            }
            beforeEnergyByMonth[m] = mSum;
            beforePeakByMonth[m] = mPeak;
            totalBefore += mSum;
        }
        summary.setTotalBeforeEnergyKwh(round4(totalBefore));

        if (!hasMonthly && !hasAnnual) {
            summary.setCalibrationType("NONE");
            summary.setTotalAfterEnergyKwh(round4(totalBefore));
            summary.setMonths(buildUnadjustedReports(byMonth, beforeEnergyByMonth, beforePeakByMonth, "未配置电量校准目标"));
            return summary;
        }

        Map<Integer, MonthCalibrationReport> reportMap = new TreeMap<>();
        List<String> warnings = new ArrayList<>();
        int calibratedMonthCount = 0;

        if (hasMonthly) {
            summary.setCalibrationType(hasAnnual ? "MONTHLY_WITH_ANNUAL_REMAINDER" : "MONTHLY");
            double calibratedMonthlyAfterSum = 0.0;
            List<LoadSimulated8760> remainderRows = new ArrayList<>();

            for (int m = 1; m <= 12; m++) {
                List<LoadSimulated8760> mRows = byMonth.get(m);
                if (validMonthly.containsKey(m)) {
                    double target = validMonthly.get(m);
                    BucketResult br = calibrateBucket(mRows, target, normalizedMode, cleanFixedBaseload, m + "月");
                    if (br.warning != null) {
                        warnings.add(br.warning);
                    }
                    MonthCalibrationReport rep = buildReportFromRows(m, target, beforeEnergyByMonth[m], beforePeakByMonth[m], mRows, br);
                    reportMap.put(m, rep);
                    calibratedMonthlyAfterSum += rep.getAfterEnergyKwh();
                    if (!"SKIPPED".equals(br.appliedMode)) {
                        calibratedMonthCount++;
                    }
                } else {
                    remainderRows.addAll(mRows);
                }
            }

            if (hasAnnual && !remainderRows.isEmpty()) {
                double remainderTarget = targetAnnualEnergy - calibratedMonthlyAfterSum;
                if (remainderTarget > 1e-6) {
                    BucketResult remBr = calibrateBucket(remainderRows, remainderTarget, normalizedMode, cleanFixedBaseload, "其余未指定月份");
                    if (remBr.warning != null) {
                        warnings.add(remBr.warning);
                    }
                    for (int m = 1; m <= 12; m++) {
                        if (!validMonthly.containsKey(m)) {
                            List<LoadSimulated8760> mRows = byMonth.get(m);
                            MonthCalibrationReport rep = buildReportFromRows(m, null, beforeEnergyByMonth[m], beforePeakByMonth[m], mRows, remBr);
                            if (rep.getNote() == null || rep.getNote().isEmpty()) {
                                rep.setNote("未单独填报月度目标，按年度剩余电量统筹校准");
                            }
                            reportMap.put(m, rep);
                            if (!"SKIPPED".equals(remBr.appliedMode)) {
                                calibratedMonthCount++;
                            }
                        }
                    }
                } else {
                    warnings.add(String.format("已填报月份电量之和（%.2f kWh）已达到或超过年度目标（%.2f kWh），其余月份保持未缩放。",
                            calibratedMonthlyAfterSum, targetAnnualEnergy));
                }
            }

            for (int m = 1; m <= 12; m++) {
                if (!reportMap.containsKey(m)) {
                    reportMap.put(m, buildPassthroughReport(m, beforeEnergyByMonth[m], beforePeakByMonth[m], "未填报该月电量目标，保持原始模拟值"));
                }
            }
        } else {
            summary.setCalibrationType("ANNUAL");
            BucketResult allBr = calibrateBucket(rows, targetAnnualEnergy, normalizedMode, cleanFixedBaseload, "全年");
            if (allBr.warning != null) {
                warnings.add(allBr.warning);
            }
            for (int m = 1; m <= 12; m++) {
                List<LoadSimulated8760> mRows = byMonth.get(m);
                MonthCalibrationReport rep = buildReportFromRows(m, null, beforeEnergyByMonth[m], beforePeakByMonth[m], mRows, allBr);
                if (rep.getNote() == null || rep.getNote().isEmpty()) {
                    rep.setNote("按全年总电量统筹校准");
                }
                reportMap.put(m, rep);
                if (!"SKIPPED".equals(allBr.appliedMode) && !mRows.isEmpty()) {
                    calibratedMonthCount++;
                }
            }
        }

        double totalAfter = 0.0;
        for (LoadSimulated8760 r : rows) {
            totalAfter += activeOf(r);
        }

        double totalTarget;
        if (!hasMonthly) {
            totalTarget = targetAnnualEnergy;
        } else if (hasAnnual) {
            totalTarget = targetAnnualEnergy;
        } else {
            double sumTarget = 0.0;
            for (int m = 1; m <= 12; m++) {
                sumTarget += validMonthly.containsKey(m) ? validMonthly.get(m) : beforeEnergyByMonth[m];
            }
            totalTarget = sumTarget;
        }

        summary.setCalibratedMonthCount(calibratedMonthCount);
        summary.setTotalTargetEnergyKwh(round4(totalTarget));
        summary.setTotalAfterEnergyKwh(round4(totalAfter));
        summary.setMonths(new ArrayList<>(reportMap.values()));
        summary.setWarnings(warnings);
        return summary;
    }

    private BucketResult calibrateBucket(
            List<LoadSimulated8760> bucketRows,
            double targetEnergy,
            String mode,
            Double fixedBaseloadKw,
            String scopeLabel) {

        BucketResult res = new BucketResult();
        if (bucketRows == null || bucketRows.isEmpty()) {
            res.appliedMode = "SKIPPED";
            res.adjustableScope = "NONE";
            res.note = scopeLabel + "无负荷记录";
            return res;
        }

        List<LoadSimulated8760> simRows = new ArrayList<>();
        List<LoadSimulated8760> nonManualRows = new ArrayList<>();
        double manualSum = 0.0;
        double origSum = 0.0;
        double simSum = 0.0;

        for (LoadSimulated8760 r : bucketRows) {
            double p = activeOf(r);
            String src = r.getDataSourceType();
            if ("MANUAL".equals(src)) {
                manualSum += p;
            } else if ("ORIGINAL".equals(src)) {
                origSum += p;
                nonManualRows.add(r);
            } else {
                simSum += p;
                simRows.add(r);
                nonManualRows.add(r);
            }
        }

        double fixedSum = manualSum + origSum;
        List<LoadSimulated8760> adjustable;
        double targetForPool;

        double simOnlyRatio = (simSum > 1e-6 && targetEnergy > fixedSum)
                ? (targetEnergy - fixedSum) / simSum : -1.0;
        if (simSum > 1e-6 && targetEnergy > fixedSum
                && simOnlyRatio >= SIM_ONLY_MIN_RATIO && simOnlyRatio <= SIM_ONLY_MAX_RATIO) {
            adjustable = simRows;
            targetForPool = targetEnergy - fixedSum;
            res.adjustableScope = "SIM_ONLY";
        } else if (!nonManualRows.isEmpty() && (origSum + simSum) > 1e-6 && targetEnergy > manualSum) {
            adjustable = nonManualRows;
            targetForPool = targetEnergy - manualSum;
            res.adjustableScope = "NON_MANUAL";
            if (!simRows.isEmpty() && origSum > 1e-6) {
                res.note = scopeLabel + "仅缩放模拟日会超出合理比例，已扩展至含实测日的非手工时段（手工日仍保留原值）";
            }
        } else {
            res.appliedMode = "SKIPPED";
            res.adjustableScope = "NONE";
            res.warning = scopeLabel + "目标电量（" + round2(targetEnergy) + " kWh）无法在不改动手工录入日的前提下完成校准，已跳过该时段缩放。";
            res.note = res.warning;
            return res;
        }

        double poolBeforeSum = 0.0;
        for (LoadSimulated8760 r : adjustable) {
            poolBeforeSum += activeOf(r);
        }
        if (poolBeforeSum <= 1e-9) {
            res.appliedMode = "SKIPPED";
            res.adjustableScope = "NONE";
            res.warning = scopeLabel + "可调时段原始电量为 0，无法缩放。";
            res.note = res.warning;
            return res;
        }

        if ("PROPORTIONAL".equals(mode)) {
            double factor = targetForPool / poolBeforeSum;
            for (LoadSimulated8760 r : adjustable) {
                double oldP = activeOf(r);
                scaleRow(r, oldP * factor, oldP);
            }
            res.appliedMode = "PROPORTIONAL";
            res.baseloadPreserved = Boolean.FALSE;
            res.variableScaleFactor = round4(factor);
            res.estimatedBaseloadKw = 0.0;
            res.baseloadEnergyKwh = 0.0;
            return res;
        }

        // 保留基荷模式（BASELOAD_PRESERVING）
        double b0 = fixedBaseloadKw != null ? fixedBaseloadKw : estimateBaseloadKw(adjustable);
        double eBase = 0.0;
        double eVar = 0.0;
        for (LoadSimulated8760 r : adjustable) {
            double p = activeOf(r);
            double b = Math.min(p, b0);
            double v = Math.max(0.0, p - b0);
            eBase += b;
            eVar += v;
        }

        res.estimatedBaseloadKw = round4(b0);
        res.baseloadEnergyKwh = round4(eBase);

        String fallbackReason = null;
        double alpha = -1.0;
        if (eVar <= 1e-6) {
            fallbackReason = "可调时段负荷接近恒定基荷（增量电量过小），自动降级为整体等比缩放";
        } else if (targetForPool <= eBase + 1e-6) {
            fallbackReason = String.format("目标电量(%.1f kWh)低于估算基荷电量(%.1f kWh)，自动降级为整体等比缩放",
                    targetForPool, eBase);
        } else {
            alpha = (targetForPool - eBase) / eVar;
            if (alpha < VAR_ALPHA_MIN || alpha > VAR_ALPHA_MAX) {
                fallbackReason = String.format("温敏/占用增量缩放系数(%.2f)超出安全区间[%.2f, %.2f]，自动降级为整体等比缩放",
                        alpha, VAR_ALPHA_MIN, VAR_ALPHA_MAX);
            }
        }

        if (fallbackReason == null) {
            for (LoadSimulated8760 r : adjustable) {
                double oldP = activeOf(r);
                double basePart = Math.min(oldP, b0);
                double varPart = Math.max(0.0, oldP - b0);
                double newP = basePart + alpha * varPart;
                scaleRow(r, newP, oldP);
            }
            res.appliedMode = "BASELOAD_PRESERVING";
            res.baseloadPreserved = Boolean.TRUE;
            res.variableScaleFactor = round4(alpha);
            if (res.note == null) {
                res.note = String.format("已保留基荷 %.2f kW（%.1f kWh），增量部分缩放 %.3f×", b0, eBase, alpha);
            }
        } else {
            double factor = targetForPool / poolBeforeSum;
            for (LoadSimulated8760 r : adjustable) {
                double oldP = activeOf(r);
                scaleRow(r, oldP * factor, oldP);
            }
            res.appliedMode = "PROPORTIONAL_FALLBACK";
            res.baseloadPreserved = Boolean.FALSE;
            res.variableScaleFactor = round4(factor);
            res.note = scopeLabel + "：" + fallbackReason;
            res.warning = res.note;
        }
        return res;
    }

    private double estimateBaseloadKw(List<LoadSimulated8760> adjustable) {
        List<Double> allP = new ArrayList<>(adjustable.size());
        List<Double> nightP = new ArrayList<>();
        for (LoadSimulated8760 r : adjustable) {
            double p = Math.max(0.0, activeOf(r));
            allP.add(p);
            int h = r.getHourIndex() != null ? r.getHourIndex() : -1;
            if (h >= 0 && h <= 5) {
                nightP.add(p);
            }
        }
        double p10All = percentile(allP, 0.10);
        if (nightP.size() >= 6) {
            double p20Night = percentile(nightP, 0.20);
            return Math.max(0.0, Math.min(p20Night, p10All));
        }
        return Math.max(0.0, p10All);
    }

    private double percentile(List<Double> values, double q) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        double[] arr = new double[values.size()];
        for (int i = 0; i < values.size(); i++) {
            arr[i] = values.get(i);
        }
        Arrays.sort(arr);
        if (arr.length == 1) {
            return arr[0];
        }
        double pos = q * (arr.length - 1);
        int lo = (int) Math.floor(pos);
        int hi = (int) Math.ceil(pos);
        double frac = pos - lo;
        return arr[lo] * (1.0 - frac) + arr[hi] * frac;
    }

    private void scaleRow(LoadSimulated8760 r, double newActive, double oldActive) {
        double safeNewP = Math.max(0.0, newActive);
        r.setActivePower(BigDecimal.valueOf(safeNewP).setScale(6, RoundingMode.HALF_UP));
        double oldQ = r.getReactivePower() != null ? r.getReactivePower().doubleValue() : 0.0;
        if (oldActive > 1e-9) {
            double newQ = oldQ * (safeNewP / oldActive);
            r.setReactivePower(BigDecimal.valueOf(newQ).setScale(6, RoundingMode.HALF_UP));
        }
    }

    private double activeOf(LoadSimulated8760 r) {
        return r.getActivePower() != null ? r.getActivePower().doubleValue() : 0.0;
    }

    private List<MonthCalibrationReport> buildUnadjustedReports(
            Map<Integer, List<LoadSimulated8760>> byMonth,
            double[] beforeEnergyByMonth,
            double[] beforePeakByMonth,
            String note) {
        List<MonthCalibrationReport> list = new ArrayList<>(12);
        for (int m = 1; m <= 12; m++) {
            list.add(buildPassthroughReport(m, beforeEnergyByMonth[m], beforePeakByMonth[m], note));
        }
        return list;
    }

    private MonthCalibrationReport buildPassthroughReport(int month, double energy, double peak, String note) {
        MonthCalibrationReport rep = new MonthCalibrationReport();
        rep.setMonth(month);
        rep.setBeforeEnergyKwh(round4(energy));
        rep.setAfterEnergyKwh(round4(energy));
        rep.setBeforePeakKw(round4(peak));
        rep.setAfterPeakKw(round4(peak));
        rep.setBaseloadPreserved(Boolean.TRUE);
        rep.setAppliedMode("UNADJUSTED");
        rep.setAdjustableScope("NONE");
        rep.setNote(note);
        return rep;
    }

    private MonthCalibrationReport buildReportFromRows(
            int month,
            Double targetEnergyKwh,
            double beforeEnergy,
            double beforePeak,
            List<LoadSimulated8760> mRows,
            BucketResult br) {
        double afterEnergy = 0.0;
        double afterPeak = 0.0;
        for (LoadSimulated8760 r : mRows) {
            double p = activeOf(r);
            afterEnergy += p;
            if (p > afterPeak) afterPeak = p;
        }
        MonthCalibrationReport rep = new MonthCalibrationReport();
        rep.setMonth(month);
        rep.setTargetEnergyKwh(targetEnergyKwh != null ? round4(targetEnergyKwh) : null);
        rep.setBeforeEnergyKwh(round4(beforeEnergy));
        rep.setAfterEnergyKwh(round4(afterEnergy));
        rep.setEstimatedBaseloadKw(br.estimatedBaseloadKw);
        rep.setBaseloadEnergyKwh(br.baseloadEnergyKwh);
        rep.setVariableScaleFactor(br.variableScaleFactor);
        rep.setBaseloadPreserved(br.baseloadPreserved);
        rep.setAppliedMode(br.appliedMode);
        rep.setAdjustableScope(br.adjustableScope);
        rep.setBeforePeakKw(round4(beforePeak));
        rep.setAfterPeakKw(round4(afterPeak));
        rep.setNote(br.note);
        return rep;
    }

    private double round4(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            return 0.0;
        }
        return BigDecimal.valueOf(val).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    private double round2(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            return 0.0;
        }
        return BigDecimal.valueOf(val).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static class BucketResult {
        String appliedMode = "UNADJUSTED";
        String adjustableScope = "NONE";
        Boolean baseloadPreserved = Boolean.FALSE;
        Double estimatedBaseloadKw;
        Double baseloadEnergyKwh;
        Double variableScaleFactor;
        String note;
        String warning;
    }
}
