package com.ruoyi.loadsim.algorithm;

import com.ruoyi.loadsim.domain.EnergyCalibrationSummaryDto;
import com.ruoyi.loadsim.domain.EnergyCalibrationSummaryDto.MonthCalibrationReport;
import com.ruoyi.loadsim.domain.EnergyCalibrationSummaryDto.TypicalDayCalibrationReport;
import com.ruoyi.loadsim.domain.LoadSimulated8760;
import com.ruoyi.loadsim.domain.TypicalDayEnergyAnchor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * 8760 逐时负荷「分月电量 + 典型日单日总用电量 + 年度兜底」联合校准器（纯计算逻辑，零 Spring 依赖）。
 * <p>
 * 支持：
 * 1) 12 个月分月电量独立校准（及部分月份 + 年度余量兜底）；
 * 2) 若干具体日期的典型日单日总用电量锚点（支持同年精确锁日 + 同月同类型代表，以及跨年自动映射到目标年同月同日类型）；
 * 3) 由典型日反推项目真实日类型电量比例（非工作日/工作日、寒暑假/工作日），自动改善未填典型日月份的日类型结构；
 * 4) 分月总电量严格守恒（MONTHLY_STRICT）：有部分日类型典型日时由月度残差反推其余日类型（带物理防倒挂护栏），
 *    全类型过约束或触发护栏时保持典型日相对比例并按月度总电量守恒统筹协调，同时输出冲突与偏差预警；
 * 5) 保留基荷模式（BASELOAD_PRESERVING）：自动按夜间低谷/低分位估算基荷底盘 b0，仅缩放高于 b0 的温敏/占用增量部分；
 * 6) 数据来源优先级保护：MANUAL 手动日永不缩放，ORIGINAL 实测日在模拟日可独立吸收目标时保持原值不变。
 */
public class MonthlyEnergyCalibrator {

    private static final double SIM_ONLY_MIN_RATIO = 0.15;
    private static final double SIM_ONLY_MAX_RATIO = 5.0;
    private static final double VAR_ALPHA_MIN = 0.05;
    private static final double VAR_ALPHA_MAX = 6.0;
    private static final double EXACT_LOCK_REMAINDER_MIN_RATIO = 0.45;
    private static final double EXACT_LOCK_REMAINDER_MAX_RATIO = 2.20;
    private static final double TYPICAL_DEVIATION_WARN_PCT = 15.0;

    /**
     * 兼容既有 5 参签名的校准入口（纯分月/年度校准）。
     */
    public EnergyCalibrationSummaryDto calibrate(
            List<LoadSimulated8760> rows,
            Map<Integer, Double> monthlyTargetEnergies,
            Double targetAnnualEnergy,
            String calibrationMode,
            Double fixedBaseloadKw) {
        return calibrate(rows, monthlyTargetEnergies, null, targetAnnualEnergy, calibrationMode, fixedBaseloadKw, null, "MONTHLY_STRICT");
    }

    /**
     * 全功能「分月电量 + 典型日单日总用电量 + 年度兜底」联合校准入口。
     */
    public EnergyCalibrationSummaryDto calibrate(
            List<LoadSimulated8760> rows,
            Map<Integer, Double> monthlyTargetEnergies,
            List<TypicalDayEnergyAnchor> typicalDayAnchors,
            Double targetAnnualEnergy,
            String calibrationMode,
            Double fixedBaseloadKw,
            Map<LocalDate, String> calendarMap,
            String reconciliationStrategy) {

        EnergyCalibrationSummaryDto summary = new EnergyCalibrationSummaryDto();
        String normalizedMode = "PROPORTIONAL".equalsIgnoreCase(calibrationMode)
                ? "PROPORTIONAL" : "BASELOAD_PRESERVING";
        String normalizedStrategy = (reconciliationStrategy != null && !reconciliationStrategy.trim().isEmpty())
                ? reconciliationStrategy.trim().toUpperCase() : "MONTHLY_STRICT";
        summary.setCalibrationMode(normalizedMode);
        summary.setReconciliationStrategy(normalizedStrategy);
        Double cleanFixedBaseload = (fixedBaseloadKw != null && !Double.isNaN(fixedBaseloadKw) && fixedBaseloadKw >= 0.0)
                ? round4(fixedBaseloadKw) : null;
        summary.setFixedBaseloadKw(cleanFixedBaseload);

        if (rows == null || rows.isEmpty()) {
            summary.setCalibrationType("NONE");
            summary.setTotalBeforeEnergyKwh(0.0);
            summary.setTotalAfterEnergyKwh(0.0);
            return summary;
        }

        // 1. 清洗输入目标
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

        // 2. 按月、按日索引 8760 行并记录校准前快照
        Map<Integer, List<LoadSimulated8760>> byMonth = new TreeMap<>();
        for (int m = 1; m <= 12; m++) {
            byMonth.put(m, new ArrayList<LoadSimulated8760>());
        }
        Map<LocalDate, List<LoadSimulated8760>> byDate = new TreeMap<>();
        for (LoadSimulated8760 r : rows) {
            int m = (r.getMonthNum() != null && r.getMonthNum() >= 1 && r.getMonthNum() <= 12)
                    ? r.getMonthNum() : (r.getDataDate() != null ? r.getDataDate().getMonthValue() : 1);
            byMonth.get(m).add(r);
            if (r.getDataDate() != null) {
                byDate.computeIfAbsent(r.getDataDate(), k -> new ArrayList<>(24)).add(r);
            }
        }

        double[] beforeEnergyByMonth = new double[13];
        double[] beforePeakByMonth = new double[13];
        int[] daysInMonth = new int[13];
        double totalBefore = 0.0;
        for (int m = 1; m <= 12; m++) {
            double mSum = 0.0;
            double mPeak = 0.0;
            Set<LocalDate> mDates = new HashSet<>();
            for (LoadSimulated8760 r : byMonth.get(m)) {
                double p = activeOf(r);
                mSum += p;
                if (p > mPeak) mPeak = p;
                if (r.getDataDate() != null) mDates.add(r.getDataDate());
            }
            beforeEnergyByMonth[m] = mSum;
            beforePeakByMonth[m] = mPeak;
            daysInMonth[m] = mDates.size();
            totalBefore += mSum;
        }
        summary.setTotalBeforeEnergyKwh(round4(totalBefore));

        Map<LocalDate, Double> beforeEnergyByDate = new TreeMap<>();
        for (Map.Entry<LocalDate, List<LoadSimulated8760>> e : byDate.entrySet()) {
            beforeEnergyByDate.put(e.getKey(), sumRows(e.getValue()));
        }
        Map<Integer, Map<String, Double>> beforeAvgByMonthType = computeAvgEnergyByMonthAndDayType(byDate);

        // 3. 解析并标准化典型日单日总用电量锚点
        List<ResolvedAnchor> resolvedAnchors = resolveAnchors(typicalDayAnchors, byDate, calendarMap);
        boolean hasTypical = !resolvedAnchors.isEmpty();
        summary.setTypicalAnchorCount(resolvedAnchors.size());

        if (!hasMonthly && !hasAnnual && !hasTypical) {
            summary.setCalibrationType("NONE");
            summary.setTotalAfterEnergyKwh(round4(totalBefore));
            summary.setMonths(buildUnadjustedReports(byMonth, beforeEnergyByMonth, beforePeakByMonth, "未配置电量校准目标"));
            return summary;
        }

        // 按月归纳典型日锚点
        Map<Integer, List<ResolvedAnchor>> anchorsByMonth = new TreeMap<>();
        Map<Integer, Map<String, Double>> monthTypeTargets = new TreeMap<>();
        Map<LocalDate, ResolvedAnchor> exactAnchorByDate = new TreeMap<>();
        for (ResolvedAnchor a : resolvedAnchors) {
            anchorsByMonth.computeIfAbsent(a.month, k -> new ArrayList<>()).add(a);
            if (!a.crossYear) {
                exactAnchorByDate.put(a.date, a);
            }
        }
        for (Map.Entry<Integer, List<ResolvedAnchor>> me : anchorsByMonth.entrySet()) {
            Map<String, List<Double>> byType = new LinkedHashMap<>();
            for (ResolvedAnchor a : me.getValue()) {
                if (a.representMonthDayType) {
                    byType.computeIfAbsent(a.resolvedDayType, k -> new ArrayList<>()).add(a.targetEnergyKwh);
                }
            }
            Map<String, Double> avgMap = new LinkedHashMap<>();
            for (Map.Entry<String, List<Double>> te : byType.entrySet()) {
                double sum = 0.0;
                for (Double v : te.getValue()) sum += v;
                avgMap.put(te.getKey(), sum / te.getValue().size());
            }
            if (!avgMap.isEmpty()) {
                monthTypeTargets.put(me.getKey(), avgMap);
            }
        }

        // 4. 从典型日推导项目真实「非工作日/工作日」「寒暑假/工作日」日均电量比例
        LearnedDayTypeRatios learnedRatios = learnDayTypeRatios(
                monthTypeTargets, validMonthly, beforeEnergyByMonth, daysInMonth);
        summary.setLearnedNonWorkdayRatio(learnedRatios.nonWorkToWork != null ? round4(learnedRatios.nonWorkToWork) : null);
        summary.setLearnedVacationRatio(learnedRatios.vacationToWork != null ? round4(learnedRatios.vacationToWork) : null);

        // 5. 逐月联合校准 + 年度余量兜底
        Map<Integer, MonthCalibrationReport> reportMap = new TreeMap<>();
        List<String> warnings = new ArrayList<>();
        int calibratedMonthCount = 0;

        if (!hasTypical) {
            // 纯分月 / 纯年度模式（保持与既有口径 100% 一致）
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
                        reportMap.put(m, buildPassthroughReport(m, byMonth.get(m), beforeEnergyByMonth[m], beforePeakByMonth[m], "未填报该月电量目标，保持原始模拟值"));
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
        } else {
            // 含典型日单日用电量锚点的联合校准模式
            if (hasMonthly && hasAnnual) {
                summary.setCalibrationType("MONTHLY_TYPICAL_ANNUAL");
            } else if (hasMonthly) {
                summary.setCalibrationType("MONTHLY_AND_TYPICAL");
            } else if (hasAnnual) {
                summary.setCalibrationType("TYPICAL_WITH_ANNUAL");
            } else {
                summary.setCalibrationType("TYPICAL_ONLY");
            }

            double calibratedKnownMonthsAfterSum = 0.0;
            List<LoadSimulated8760> annualRemainderRows = new ArrayList<>();
            Set<Integer> annualRemainderMonths = new LinkedHashSet<>();

            for (int m = 1; m <= 12; m++) {
                List<LoadSimulated8760> mRows = byMonth.get(m);
                Double mTarget = validMonthly.get(m);
                List<ResolvedAnchor> mAnchors = anchorsByMonth.getOrDefault(m, Collections.<ResolvedAnchor>emptyList());
                Map<String, Double> mTypeTargets = monthTypeTargets.getOrDefault(m, Collections.<String, Double>emptyMap());

                if (mTarget != null && !mAnchors.isEmpty()) {
                    // Case A：既有分月账单目标，又有该月典型日锚点
                    MonthCalibrationReport rep = calibrateMonthJoint(
                            m, mRows, mTarget, mAnchors, mTypeTargets, learnedRatios,
                            beforeEnergyByMonth[m], beforePeakByMonth[m],
                            normalizedMode, cleanFixedBaseload, warnings);
                    reportMap.put(m, rep);
                    calibratedKnownMonthsAfterSum += rep.getAfterEnergyKwh();
                    if (!"SKIPPED".equals(rep.getAppliedMode())) {
                        calibratedMonthCount++;
                    }
                } else if (mTarget != null) {
                    // Case B：有分月账单目标、无该月典型日 —— 先按跨月学到的真实日类型比例修正结构，再执行月度校准
                    boolean ratioAligned = alignMonthDayTypeRatios(mRows, learnedRatios);
                    BucketResult br = calibrateBucket(mRows, mTarget, normalizedMode, cleanFixedBaseload, m + "月");
                    if (br.warning != null) {
                        warnings.add(br.warning);
                    }
                    MonthCalibrationReport rep = buildReportFromRows(m, mTarget, beforeEnergyByMonth[m], beforePeakByMonth[m], mRows, br);
                    if (ratioAligned) {
                        String baseNote = rep.getNote() != null ? rep.getNote() : "";
                        rep.setNote("已继承典型日类型比例 · " + baseNote);
                    }
                    reportMap.put(m, rep);
                    calibratedKnownMonthsAfterSum += rep.getAfterEnergyKwh();
                    if (!"SKIPPED".equals(br.appliedMode)) {
                        calibratedMonthCount++;
                    }
                } else if (!mAnchors.isEmpty()) {
                    // Case C：无分月账单目标、有该月典型日锚点
                    MonthCalibrationReport rep = calibrateMonthByTypicalOnly(
                            m, mRows, mAnchors, mTypeTargets, learnedRatios,
                            beforeEnergyByMonth[m], beforePeakByMonth[m],
                            normalizedMode, cleanFixedBaseload, warnings);
                    reportMap.put(m, rep);
                    calibratedKnownMonthsAfterSum += rep.getAfterEnergyKwh();
                    if (!"SKIPPED".equals(rep.getAppliedMode())) {
                        calibratedMonthCount++;
                    }
                } else {
                    // Case D：该月既无月度账单也无典型日锚点
                    boolean ratioAligned = alignMonthDayTypeRatios(mRows, learnedRatios);
                    if (hasAnnual) {
                        annualRemainderRows.addAll(mRows);
                        annualRemainderMonths.add(m);
                    } else {
                        String note = ratioAligned
                                ? "未填报该月电量目标，已按其他月份典型日比例优化日类型结构"
                                : "未填报该月电量目标，保持原始模拟值";
                        MonthCalibrationReport rep = buildPassthroughReport(m, mRows, beforeEnergyByMonth[m], beforePeakByMonth[m], note);
                        if (ratioAligned) {
                            rep.setAppliedMode("RATIO_ALIGNED");
                            calibratedMonthCount++;
                        }
                        reportMap.put(m, rep);
                    }
                }
            }

            // 年度兜底余额分配到既无月账单也无典型日锚点的月份
            if (hasAnnual && !annualRemainderRows.isEmpty()) {
                double remainderTarget = targetAnnualEnergy - calibratedKnownMonthsAfterSum;
                if (remainderTarget > 1e-6) {
                    BucketResult remBr = calibrateBucket(annualRemainderRows, remainderTarget, normalizedMode, cleanFixedBaseload, "其余未指定月份");
                    if (remBr.warning != null) {
                        warnings.add(remBr.warning);
                    }
                    for (Integer m : annualRemainderMonths) {
                        List<LoadSimulated8760> mRows = byMonth.get(m);
                        MonthCalibrationReport rep = buildReportFromRows(m, null, beforeEnergyByMonth[m], beforePeakByMonth[m], mRows, remBr);
                        if (rep.getNote() == null || rep.getNote().isEmpty()) {
                            rep.setNote("未单独填报月度/典型日目标，按年度剩余电量统筹校准");
                        }
                        reportMap.put(m, rep);
                        if (!"SKIPPED".equals(remBr.appliedMode)) {
                            calibratedMonthCount++;
                        }
                    }
                } else {
                    warnings.add(String.format("已锚定月份电量之和（%.2f kWh）已达到或超过年度目标（%.2f kWh），其余月份保持未缩放。",
                            calibratedKnownMonthsAfterSum, targetAnnualEnergy));
                    for (Integer m : annualRemainderMonths) {
                        reportMap.put(m, buildPassthroughReport(m, byMonth.get(m), beforeEnergyByMonth[m], beforePeakByMonth[m],
                                "已锚定月份之和已超过年度目标，保持未缩放"));
                    }
                }
            }
        }

        // 6. 汇总全年校准后指标与典型日达标审计明细
        double totalAfter = 0.0;
        for (LoadSimulated8760 r : rows) {
            totalAfter += activeOf(r);
        }

        double totalTarget;
        if (hasAnnual) {
            totalTarget = targetAnnualEnergy;
        } else if (hasMonthly) {
            double sumTarget = 0.0;
            for (int m = 1; m <= 12; m++) {
                if (validMonthly.containsKey(m)) {
                    sumTarget += validMonthly.get(m);
                } else {
                    MonthCalibrationReport rep = reportMap.get(m);
                    sumTarget += (rep != null && rep.getAfterEnergyKwh() != null)
                            ? rep.getAfterEnergyKwh() : beforeEnergyByMonth[m];
                }
            }
            totalTarget = sumTarget;
        } else {
            totalTarget = totalAfter;
        }

        Map<Integer, Map<String, Double>> afterAvgByMonthType = computeAvgEnergyByMonthAndDayType(byDate);
        List<TypicalDayCalibrationReport> typicalReports = buildTypicalDayReports(
                resolvedAnchors, byDate, beforeEnergyByDate, beforeAvgByMonthType, afterAvgByMonthType);

        summary.setCalibratedMonthCount(calibratedMonthCount);
        summary.setTotalTargetEnergyKwh(round4(totalTarget));
        summary.setTotalAfterEnergyKwh(round4(totalAfter));
        summary.setMonths(new ArrayList<>(reportMap.values()));
        summary.setTypicalDays(typicalReports);
        summary.setWarnings(warnings);
        return summary;
    }

    /**
     * Case A：当月既有月度总电量目标，又有典型日单日总用电量锚点。
     * 优先策略（MONTHLY_STRICT）：
     * 1) 若仅锚定了部分日类型，尝试按「锁定锚定日类型 + 月度残差反推未锚定日类型」求解（带防倒挂物理护栏）；
     * 2) 若全类型均已锚定或残差触发护栏，保持典型日相对日类型比例，并在允许范围内锁定同年具体锚定日、由当月其余模拟日吸收月度偏差，严格守恒月度总电量。
     */
    private MonthCalibrationReport calibrateMonthJoint(
            int month,
            List<LoadSimulated8760> mRows,
            double monthlyTarget,
            List<ResolvedAnchor> mAnchors,
            Map<String, Double> mTypeTargets,
            LearnedDayTypeRatios learnedRatios,
            double beforeEnergy,
            double beforePeak,
            String mode,
            Double fixedBaseloadKw,
            List<String> warnings) {

        Map<LocalDate, List<LoadSimulated8760>> dayMap = groupRowsByDate(mRows);
        Map<LocalDate, ResolvedAnchor> exactAnchors = new LinkedHashMap<>();
        for (ResolvedAnchor a : mAnchors) {
            if (!a.crossYear && dayMap.containsKey(a.date)) {
                exactAnchors.put(a.date, a);
            }
        }

        // 区分受保护日（MANUAL / ORIGINAL）与可调模拟日
        Set<LocalDate> manualDates = new HashSet<>();
        Set<LocalDate> originalDates = new HashSet<>();
        Map<LocalDate, List<LoadSimulated8760>> simDayMap = new LinkedHashMap<>();
        double manualSum = 0.0;
        double originalSum = 0.0;

        for (Map.Entry<LocalDate, List<LoadSimulated8760>> e : dayMap.entrySet()) {
            LocalDate d = e.getKey();
            List<LoadSimulated8760> dRows = e.getValue();
            String daySrc = resolveDayPrimarySource(dRows);
            double dEnergy = sumRows(dRows);
            if ("MANUAL".equals(daySrc)) {
                manualDates.add(d);
                manualSum += dEnergy;
            } else if ("ORIGINAL".equals(daySrc)) {
                originalDates.add(d);
                originalSum += dEnergy;
            } else {
                simDayMap.put(d, dRows);
            }
        }

        // 检查落在 MANUAL / ORIGINAL 上的具体日期锚点
        Map<LocalDate, ResolvedAnchor> lockableExactAnchors = new LinkedHashMap<>();
        for (Map.Entry<LocalDate, ResolvedAnchor> e : exactAnchors.entrySet()) {
            LocalDate d = e.getKey();
            ResolvedAnchor a = e.getValue();
            if (manualDates.contains(d)) {
                a.appliedMode = "SKIPPED_MANUAL";
                a.note = "该日已存在手工24点负荷数据，保持手工原值不变";
                warnings.add(month + "月 " + d + " 已录入人工24点曲线，单日总电量锚点未覆盖手工数据。");
            } else if (originalDates.contains(d)) {
                double origE = sumRows(dayMap.get(d));
                a.appliedMode = "SKIPPED_ORIGINAL";
                a.note = String.format("该日已有实测24点表计曲线(%.2f kWh)，优先保留实测原值", origE);
                if (Math.abs(origE - a.targetEnergyKwh) / Math.max(1.0, a.targetEnergyKwh) > 0.05) {
                    warnings.add(String.format("%d月 %s 已有实测24点曲线(%.2f kWh)，与填报典型日电量(%.2f kWh)存在差异，已保留实测曲线。",
                            month, d, origE, a.targetEnergyKwh));
                }
            } else {
                lockableExactAnchors.put(d, a);
            }
        }

        // 计算「按典型日推算的月电量」与月度账单的偏差（用于审计与告警）
        Map<String, Double> expectedTypeDaily = computeExpectedDailyByType(dayMap, mTypeTargets, learnedRatios);
        double typicalEstimatedMonth = 0.0;
        for (Map.Entry<LocalDate, List<LoadSimulated8760>> e : dayMap.entrySet()) {
            LocalDate d = e.getKey();
            if (manualDates.contains(d) || originalDates.contains(d)) {
                typicalEstimatedMonth += sumRows(e.getValue());
            } else if (lockableExactAnchors.containsKey(d)) {
                typicalEstimatedMonth += lockableExactAnchors.get(d).targetEnergyKwh;
            } else {
                String dt = resolveDayTypeOfRows(e.getValue());
                typicalEstimatedMonth += expectedTypeDaily.getOrDefault(dt, sumRows(e.getValue()));
            }
        }
        double diffPct = monthlyTarget > 1e-6 ? ((typicalEstimatedMonth - monthlyTarget) / monthlyTarget) * 100.0 : 0.0;
        if (Math.abs(diffPct) > TYPICAL_DEVIATION_WARN_PCT) {
            warnings.add(String.format("%d月按典型日推算月电量(%.1f kWh)与月度目标(%.1f kWh)偏差 %+.1f%%，请核对抄表周期、工作日历/寒暑假或典型日代表性。",
                    month, typicalEstimatedMonth, monthlyTarget, diffPct));
        }

        double fixedSum = manualSum + originalSum;

        // 将可调模拟日分为「已由日类型锚定」与「未由日类型锚定」两组
        Map<String, List<LocalDate>> anchoredTypeSimDates = new LinkedHashMap<>();
        List<LocalDate> unanchoredSimDates = new ArrayList<>();
        for (Map.Entry<LocalDate, List<LoadSimulated8760>> e : simDayMap.entrySet()) {
            LocalDate d = e.getKey();
            String dt = resolveDayTypeOfRows(e.getValue());
            if (mTypeTargets.containsKey(dt)) {
                anchoredTypeSimDates.computeIfAbsent(dt, k -> new ArrayList<>()).add(d);
            } else if (!lockableExactAnchors.containsKey(d)) {
                unanchoredSimDates.add(d);
            }
        }

        // 尝试 Sub-case 1A：部分日类型已锚定 + 存在未锚定日类型 → 用月度残差反推未锚定日类型
        boolean canTryResidualSolve = !anchoredTypeSimDates.isEmpty() && !unanchoredSimDates.isEmpty();
        BucketResult summaryBr = new BucketResult();
        boolean residualSolved = false;

        if (canTryResidualSolve) {
            double anchoredPlannedSum = 0.0;
            for (Map.Entry<String, List<LocalDate>> te : anchoredTypeSimDates.entrySet()) {
                double typeAvgTarget = mTypeTargets.get(te.getKey());
                for (LocalDate d : te.getValue()) {
                    if (lockableExactAnchors.containsKey(d)) {
                        anchoredPlannedSum += lockableExactAnchors.get(d).targetEnergyKwh;
                    } else {
                        anchoredPlannedSum += typeAvgTarget;
                    }
                }
            }
            for (Map.Entry<LocalDate, ResolvedAnchor> ea : lockableExactAnchors.entrySet()) {
                String dt = resolveDayTypeOfRows(simDayMap.get(ea.getKey()));
                if (!mTypeTargets.containsKey(dt)) {
                    anchoredPlannedSum += ea.getValue().targetEnergyKwh;
                }
            }

            double unanchoredResidual = monthlyTarget - fixedSum - anchoredPlannedSum;
            if (isResidualPhysicallyReasonable(unanchoredResidual, unanchoredSimDates, simDayMap, mTypeTargets, learnedRatios)) {
                // 1) 锁定所有同年具体日期锚点
                for (Map.Entry<LocalDate, ResolvedAnchor> ea : lockableExactAnchors.entrySet()) {
                    List<LoadSimulated8760> dRows = simDayMap.get(ea.getKey());
                    BucketResult dBr = calibrateBucket(dRows, ea.getValue().targetEnergyKwh, mode, fixedBaseloadKw, month + "月" + ea.getKey());
                    ea.getValue().appliedMode = "EXACT_LOCKED";
                    ea.getValue().note = "精确锁定该典型日单日总电量";
                    annotateAnchorRefDates(dRows, ea.getValue().targetEnergyKwh);
                    mergeBucketSummary(summaryBr, dBr);
                }
                // 2) 对每个已锚定日类型的其余模拟日按典型日均值缩放
                for (Map.Entry<String, List<LocalDate>> te : anchoredTypeSimDates.entrySet()) {
                    String dt = te.getKey();
                    double typeTarget = mTypeTargets.get(dt);
                    List<LoadSimulated8760> groupRows = new ArrayList<>();
                    int groupDayCount = 0;
                    for (LocalDate d : te.getValue()) {
                        if (!lockableExactAnchors.containsKey(d)) {
                            groupRows.addAll(simDayMap.get(d));
                            groupDayCount++;
                        }
                    }
                    if (!groupRows.isEmpty()) {
                        BucketResult gBr = calibrateBucket(groupRows, typeTarget * groupDayCount, mode, fixedBaseloadKw, month + "月" + dayTypeCn(dt));
                        mergeBucketSummary(summaryBr, gBr);
                    }
                }
                // 3) 对未锚定日类型先按学到的相对比例整理内部结构，再整体吸收月度残差
                List<LoadSimulated8760> unanchoredRows = collectRows(simDayMap, unanchoredSimDates);
                alignUnanchoredRelativeRatios(unanchoredSimDates, simDayMap, learnedRatios);
                BucketResult uBr = calibrateBucket(unanchoredRows, unanchoredResidual, mode, fixedBaseloadKw, month + "月其余日类型(月度残差反推)");
                if (uBr.warning != null) {
                    warnings.add(uBr.warning);
                }
                mergeBucketSummary(summaryBr, uBr);
                markCrossYearAnchorsMode(mAnchors, "CROSS_YEAR_TYPE_ANCHOR", "跨年典型日锚定同月同日类型，其余日类型按月账单残差反推");
                summaryBr.note = String.format("典型日锚定 + 月账单残差反推其余日类型（月总量严格守恒 %.1f kWh）", monthlyTarget);
                residualSolved = true;
            } else {
                warnings.add(String.format("%d月典型日电量×天数与月度账单残差触发物理护栏（残差 %.1f kWh），已自动切换为按日类型比例统筹协调并严格守恒月度总电量。",
                        month, unanchoredResidual));
            }
        }

        if (!residualSolved) {
            // Sub-case 1B：全类型已锚定 / 残差触发护栏 / 仅含不代表同月同类型的具体日期锚点
            // 先把所有可调模拟日按典型日期望结构预对齐（保持工作日/非工作日/寒暑假相对比例）
            preAlignSimDaysToExpectedStructure(simDayMap, expectedTypeDaily, lockableExactAnchors.keySet());

            List<LoadSimulated8760> otherSimRows = new ArrayList<>();
            double exactLockSum = 0.0;
            for (Map.Entry<LocalDate, ResolvedAnchor> ea : lockableExactAnchors.entrySet()) {
                exactLockSum += ea.getValue().targetEnergyKwh;
            }
            for (Map.Entry<LocalDate, List<LoadSimulated8760>> e : simDayMap.entrySet()) {
                if (!lockableExactAnchors.containsKey(e.getKey())) {
                    otherSimRows.addAll(e.getValue());
                }
            }

            double otherSimBefore = sumRows(otherSimRows);
            double remainingForOtherSim = monthlyTarget - fixedSum - exactLockSum;
            double otherRatio = (otherSimBefore > 1e-6 && remainingForOtherSim > 0)
                    ? (remainingForOtherSim / otherSimBefore) : -1.0;

            boolean ratioOk;
            if (!mTypeTargets.isEmpty()) {
                ratioOk = otherRatio >= EXACT_LOCK_REMAINDER_MIN_RATIO && otherRatio <= EXACT_LOCK_REMAINDER_MAX_RATIO;
            } else {
                // 仅锁定具体日期(不代表同月同类型)时，允许更宽的整月基准缩放区间，只要其余模拟日仍承担正向合理电量
                int otherDayCount = Math.max(1, simDayMap.size() - lockableExactAnchors.size());
                double avgOtherDay = remainingForOtherSim / otherDayCount;
                double avgExactDay = exactLockSum / Math.max(1, lockableExactAnchors.size());
                double otherToExact = avgExactDay > 1e-6 ? (avgOtherDay / avgExactDay) : 1.0;
                ratioOk = otherRatio >= SIM_ONLY_MIN_RATIO && otherRatio <= SIM_ONLY_MAX_RATIO
                        && otherToExact >= 0.15 && otherToExact <= 6.0;
            }

            boolean canStrictLockExact = !lockableExactAnchors.isEmpty()
                    && !otherSimRows.isEmpty()
                    && remainingForOtherSim > 1e-3
                    && ratioOk;

            if (canStrictLockExact) {
                for (Map.Entry<LocalDate, ResolvedAnchor> ea : lockableExactAnchors.entrySet()) {
                    List<LoadSimulated8760> dRows = simDayMap.get(ea.getKey());
                    BucketResult dBr = calibrateBucket(dRows, ea.getValue().targetEnergyKwh, mode, fixedBaseloadKw, month + "月" + ea.getKey());
                    ea.getValue().appliedMode = "EXACT_LOCKED";
                    ea.getValue().note = "精确锁定该典型日单日总电量，月度差额由当月其余模拟日按结构比例吸收";
                    annotateAnchorRefDates(dRows, ea.getValue().targetEnergyKwh);
                    mergeBucketSummary(summaryBr, dBr);
                }
                BucketResult oBr = calibrateBucket(otherSimRows, remainingForOtherSim, mode, fixedBaseloadKw, month + "月其余模拟日");
                if (oBr.warning != null) {
                    warnings.add(oBr.warning);
                }
                mergeBucketSummary(summaryBr, oBr);
                markCrossYearAnchorsMode(mAnchors, "MONTH_TYPE_RECONCILED", "保持典型日类型相对比例并按月度总电量守恒统筹协调");
                summaryBr.note = String.format("锁定具体典型日 + 保持日类型比例统筹对齐月账单（偏差 %+.1f%% 已由其余模拟日吸收）", diffPct);
            } else {
                // 极端冲突或整月全锁：先按结构预对齐所有可调模拟日（含具体锚定日），再整月按月度目标严格守恒缩放
                for (Map.Entry<LocalDate, ResolvedAnchor> ea : lockableExactAnchors.entrySet()) {
                    List<LoadSimulated8760> dRows = simDayMap.get(ea.getKey());
                    double curE = sumRows(dRows);
                    if (curE > 1e-6) {
                        scaleRowsProportionally(dRows, ea.getValue().targetEnergyKwh / curE);
                    }
                }
                BucketResult allBr = calibrateBucket(mRows, monthlyTarget, mode, fixedBaseloadKw, month + "月(月度守恒统筹)");
                if (allBr.warning != null) {
                    warnings.add(allBr.warning);
                }
                summaryBr = allBr;
                for (ResolvedAnchor a : mAnchors) {
                    if (a.appliedMode == null) {
                        if (a.crossYear) {
                            a.appliedMode = "MONTH_TYPE_RECONCILED";
                            a.note = "跨年典型日作为月内日类型相对比例依据，按月度总电量守恒微调";
                        } else {
                            a.appliedMode = "RELAXED_FOR_MONTHLY";
                            a.note = "典型日与月度账单差异较大，已优先保证月度总电量守恒并保持日类型相对结构";
                        }
                    }
                }
                if (!lockableExactAnchors.isEmpty()) {
                    warnings.add(String.format("%d月具体典型日与月账单冲突较大，已放宽单日硬锁并优先保证月度总电量(%.1f kWh)严格守恒。", month, monthlyTarget));
                }
                summaryBr.note = String.format("保持典型日结构比例并按月度总电量严格守恒统筹缩放（推算偏差 %+.1f%%）", diffPct);
            }
        }

        MonthCalibrationReport rep = buildReportFromRows(month, monthlyTarget, beforeEnergy, beforePeak, mRows, summaryBr);
        rep.setTypicalAnchorCount(mAnchors.size());
        rep.setTypicalEstimatedMonthKwh(round4(typicalEstimatedMonth));
        rep.setTypicalVsMonthlyDiffPct(round2(diffPct));
        return rep;
    }

    /**
     * Case C：该月无分月账单目标，但有该月典型日单日总用电量锚点。
     */
    private MonthCalibrationReport calibrateMonthByTypicalOnly(
            int month,
            List<LoadSimulated8760> mRows,
            List<ResolvedAnchor> mAnchors,
            Map<String, Double> mTypeTargets,
            LearnedDayTypeRatios learnedRatios,
            double beforeEnergy,
            double beforePeak,
            String mode,
            Double fixedBaseloadKw,
            List<String> warnings) {

        Map<LocalDate, List<LoadSimulated8760>> dayMap = groupRowsByDate(mRows);
        Map<LocalDate, List<LoadSimulated8760>> simDayMap = new LinkedHashMap<>();
        Set<LocalDate> manualDates = new HashSet<>();
        Set<LocalDate> originalDates = new HashSet<>();

        for (Map.Entry<LocalDate, List<LoadSimulated8760>> e : dayMap.entrySet()) {
            String src = resolveDayPrimarySource(e.getValue());
            if ("MANUAL".equals(src)) manualDates.add(e.getKey());
            else if ("ORIGINAL".equals(src)) originalDates.add(e.getKey());
            else simDayMap.put(e.getKey(), e.getValue());
        }

        Map<LocalDate, ResolvedAnchor> lockableExactAnchors = new LinkedHashMap<>();
        for (ResolvedAnchor a : mAnchors) {
            if (!a.crossYear && dayMap.containsKey(a.date)) {
                if (manualDates.contains(a.date)) {
                    a.appliedMode = "SKIPPED_MANUAL";
                    a.note = "该日已存在手工24点负荷数据，保持手工原值不变";
                } else if (originalDates.contains(a.date)) {
                    a.appliedMode = "SKIPPED_ORIGINAL";
                    a.note = "该日已有实测24点表计曲线，优先保留实测原值";
                } else {
                    lockableExactAnchors.put(a.date, a);
                }
            }
        }

        Map<String, Double> expectedTypeDaily = computeExpectedDailyByType(dayMap, mTypeTargets, learnedRatios);
        BucketResult summaryBr = new BucketResult();

        // 1) 锁定同年具体日期锚点
        for (Map.Entry<LocalDate, ResolvedAnchor> ea : lockableExactAnchors.entrySet()) {
            List<LoadSimulated8760> dRows = simDayMap.get(ea.getKey());
            BucketResult dBr = calibrateBucket(dRows, ea.getValue().targetEnergyKwh, mode, fixedBaseloadKw, month + "月" + ea.getKey());
            ea.getValue().appliedMode = "EXACT_LOCKED";
            ea.getValue().note = "按典型日单日总电量精确锁定";
            annotateAnchorRefDates(dRows, ea.getValue().targetEnergyKwh);
            mergeBucketSummary(summaryBr, dBr);
        }

        // 2) 按日类型分别将当月其余模拟日缩放至期望单日电量（已锚定类型用锚定值，未锚定类型按日类型比例联动）
        Map<String, List<LocalDate>> remainByType = new LinkedHashMap<>();
        for (Map.Entry<LocalDate, List<LoadSimulated8760>> e : simDayMap.entrySet()) {
            if (!lockableExactAnchors.containsKey(e.getKey())) {
                String dt = resolveDayTypeOfRows(e.getValue());
                remainByType.computeIfAbsent(dt, k -> new ArrayList<>()).add(e.getKey());
            }
        }
        for (Map.Entry<String, List<LocalDate>> te : remainByType.entrySet()) {
            String dt = te.getKey();
            Double expDaily = expectedTypeDaily.get(dt);
            if (expDaily == null || expDaily <= 1e-6) {
                continue;
            }
            List<LoadSimulated8760> groupRows = collectRows(simDayMap, te.getValue());
            BucketResult gBr = calibrateBucket(groupRows, expDaily * te.getValue().size(), mode, fixedBaseloadKw, month + "月" + dayTypeCn(dt));
            if (gBr.warning != null) {
                warnings.add(gBr.warning);
            }
            mergeBucketSummary(summaryBr, gBr);
        }

        markCrossYearAnchorsMode(mAnchors, "CROSS_YEAR_TYPE_ANCHOR", "跨年典型日锚定同月同日类型单日电量");
        summaryBr.note = "未填报该月总电量，已按典型日单日总电量锚定并联动推导同月其余日类型";

        MonthCalibrationReport rep = buildReportFromRows(month, null, beforeEnergy, beforePeak, mRows, summaryBr);
        rep.setTypicalAnchorCount(mAnchors.size());
        rep.setTypicalEstimatedMonthKwh(rep.getAfterEnergyKwh());
        return rep;
    }

    private boolean isResidualPhysicallyReasonable(
            double unanchoredResidual,
            List<LocalDate> unanchoredSimDates,
            Map<LocalDate, List<LoadSimulated8760>> simDayMap,
            Map<String, Double> mTypeTargets,
            LearnedDayTypeRatios learnedRatios) {
        if (unanchoredResidual <= 1e-3 || unanchoredSimDates.isEmpty()) {
            return false;
        }
        // 计算未锚定模拟日按相对比例分配后的各日类型隐含日均电量
        Map<String, Integer> countByType = new LinkedHashMap<>();
        Map<String, Double> weightByType = new LinkedHashMap<>();
        for (LocalDate d : unanchoredSimDates) {
            List<LoadSimulated8760> dRows = simDayMap.get(d);
            String dt = resolveDayTypeOfRows(dRows);
            countByType.merge(dt, 1, Integer::sum);
            weightByType.merge(dt, sumRows(dRows), Double::sum);
        }
        // 若存在多个未锚定日类型，按学到的比例校正权重
        if (countByType.size() > 1 && learnedRatios.nonWorkToWork != null && learnedRatios.vacationToWork != null
                && countByType.containsKey("NON_WORKDAY") && countByType.containsKey("VACATION")) {
            double vacToNwd = learnedRatios.vacationToWork / Math.max(0.05, learnedRatios.nonWorkToWork);
            double nwdUnit = 1.0;
            double vacUnit = Math.max(0.15, Math.min(1.15, vacToNwd));
            weightByType.put("NON_WORKDAY", countByType.get("NON_WORKDAY") * nwdUnit);
            weightByType.put("VACATION", countByType.get("VACATION") * vacUnit);
        }
        double totalWeight = 0.0;
        for (Double w : weightByType.values()) totalWeight += Math.max(0.0, w);
        if (totalWeight <= 1e-9) {
            return false;
        }

        Map<String, Double> impliedAvgByType = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : countByType.entrySet()) {
            String dt = e.getKey();
            double share = weightByType.getOrDefault(dt, 0.0) / totalWeight;
            impliedAvgByType.put(dt, (unanchoredResidual * share) / e.getValue());
        }

        Double wdTarget = mTypeTargets.get("WORKDAY");
        Double nwdTarget = mTypeTargets.get("NON_WORKDAY");
        Double vacTarget = mTypeTargets.get("VACATION");

        if (wdTarget != null && wdTarget > 1e-6) {
            if (impliedAvgByType.containsKey("NON_WORKDAY")) {
                double r = impliedAvgByType.get("NON_WORKDAY") / wdTarget;
                if (r < 0.08 || r > 1.25) return false;
            }
            if (impliedAvgByType.containsKey("VACATION")) {
                double r = impliedAvgByType.get("VACATION") / wdTarget;
                if (r < 0.03 || r > 1.10) return false;
            }
        }
        if (nwdTarget != null && nwdTarget > 1e-6) {
            if (impliedAvgByType.containsKey("WORKDAY")) {
                double r = impliedAvgByType.get("WORKDAY") / nwdTarget;
                if (r < 0.80 || r > 12.0) return false;
            }
            if (impliedAvgByType.containsKey("VACATION")) {
                double r = impliedAvgByType.get("VACATION") / nwdTarget;
                if (r < 0.05 || r > 1.20) return false;
            }
        }
        if (vacTarget != null && vacTarget > 1e-6) {
            if (impliedAvgByType.containsKey("WORKDAY")) {
                double r = impliedAvgByType.get("WORKDAY") / vacTarget;
                if (r < 0.90 || r > 25.0) return false;
            }
        }
        return true;
    }

    private void alignUnanchoredRelativeRatios(
            List<LocalDate> unanchoredSimDates,
            Map<LocalDate, List<LoadSimulated8760>> simDayMap,
            LearnedDayTypeRatios learnedRatios) {
        if (learnedRatios.nonWorkToWork == null || learnedRatios.vacationToWork == null) {
            return;
        }
        List<LoadSimulated8760> nwdRows = new ArrayList<>();
        List<LoadSimulated8760> vacRows = new ArrayList<>();
        int nwdDays = 0;
        int vacDays = 0;
        for (LocalDate d : unanchoredSimDates) {
            List<LoadSimulated8760> dRows = simDayMap.get(d);
            String dt = resolveDayTypeOfRows(dRows);
            if ("NON_WORKDAY".equals(dt)) {
                nwdRows.addAll(dRows);
                nwdDays++;
            } else if ("VACATION".equals(dt)) {
                vacRows.addAll(dRows);
                vacDays++;
            }
        }
        if (nwdDays > 0 && vacDays > 0) {
            double nwdAvg = sumRows(nwdRows) / nwdDays;
            double vacAvg = sumRows(vacRows) / vacDays;
            double desiredVacToNwd = Math.max(0.15, Math.min(1.15,
                    learnedRatios.vacationToWork / Math.max(0.05, learnedRatios.nonWorkToWork)));
            if (nwdAvg > 1e-6 && vacAvg > 1e-6) {
                double desiredVacAvg = nwdAvg * desiredVacToNwd;
                scaleRowsProportionally(vacRows, desiredVacAvg / vacAvg);
            }
        }
    }

    private void preAlignSimDaysToExpectedStructure(
            Map<LocalDate, List<LoadSimulated8760>> simDayMap,
            Map<String, Double> expectedTypeDaily,
            Set<LocalDate> exactLockDates) {
        Map<String, List<LoadSimulated8760>> rowsByType = new LinkedHashMap<>();
        Map<String, Integer> daysByType = new LinkedHashMap<>();
        for (Map.Entry<LocalDate, List<LoadSimulated8760>> e : simDayMap.entrySet()) {
            if (exactLockDates != null && exactLockDates.contains(e.getKey())) {
                continue;
            }
            String dt = resolveDayTypeOfRows(e.getValue());
            rowsByType.computeIfAbsent(dt, k -> new ArrayList<>()).addAll(e.getValue());
            daysByType.merge(dt, 1, Integer::sum);
        }
        for (Map.Entry<String, List<LoadSimulated8760>> te : rowsByType.entrySet()) {
            String dt = te.getKey();
            Double expDaily = expectedTypeDaily.get(dt);
            int dCnt = daysByType.getOrDefault(dt, 0);
            if (expDaily != null && expDaily > 1e-6 && dCnt > 0) {
                double curAvg = sumRows(te.getValue()) / dCnt;
                if (curAvg > 1e-6) {
                    scaleRowsProportionally(te.getValue(), expDaily / curAvg);
                }
            }
        }
    }

    /**
     * 结合当月典型日锚点 + 项目学到的日类型比例 + 当月原始基线比例，估算当月各日类型的期望单日电量。
     */
    private Map<String, Double> computeExpectedDailyByType(
            Map<LocalDate, List<LoadSimulated8760>> dayMap,
            Map<String, Double> mTypeTargets,
            LearnedDayTypeRatios learnedRatios) {

        Map<String, Double> baseAvg = new LinkedHashMap<>();
        Map<String, Integer> baseCnt = new LinkedHashMap<>();
        for (List<LoadSimulated8760> dRows : dayMap.values()) {
            String dt = resolveDayTypeOfRows(dRows);
            baseAvg.merge(dt, sumRows(dRows), Double::sum);
            baseCnt.merge(dt, 1, Integer::sum);
        }
        for (String dt : new ArrayList<>(baseAvg.keySet())) {
            baseAvg.put(dt, baseAvg.get(dt) / Math.max(1, baseCnt.get(dt)));
        }

        Map<String, Double> result = new LinkedHashMap<>(mTypeTargets);

        // 先尝试以已锚定类型作为参考枢轴，推导同月其他日类型的期望日均电量
        String pivotType = null;
        if (mTypeTargets.containsKey("WORKDAY")) pivotType = "WORKDAY";
        else if (mTypeTargets.containsKey("NON_WORKDAY")) pivotType = "NON_WORKDAY";
        else if (mTypeTargets.containsKey("VACATION")) pivotType = "VACATION";

        for (String dt : baseAvg.keySet()) {
            if (result.containsKey(dt)) {
                continue;
            }
            if (pivotType != null) {
                double pivotVal = mTypeTargets.get(pivotType);
                double ratio = resolveRelativeDayTypeRatio(dt, pivotType, learnedRatios, baseAvg);
                result.put(dt, pivotVal * ratio);
            } else {
                result.put(dt, baseAvg.get(dt));
            }
        }
        return result;
    }

    private double resolveRelativeDayTypeRatio(
            String targetType,
            String pivotType,
            LearnedDayTypeRatios learned,
            Map<String, Double> baseAvg) {
        if (targetType.equals(pivotType)) {
            return 1.0;
        }
        double targetToWork = getRatioToWorkday(targetType, learned, baseAvg);
        double pivotToWork = getRatioToWorkday(pivotType, learned, baseAvg);
        if (pivotToWork > 1e-6) {
            return Math.max(0.05, Math.min(12.0, targetToWork / pivotToWork));
        }
        return 1.0;
    }

    private double getRatioToWorkday(String dayType, LearnedDayTypeRatios learned, Map<String, Double> baseAvg) {
        if ("WORKDAY".equals(dayType)) {
            return 1.0;
        }
        if ("NON_WORKDAY".equals(dayType)) {
            if (learned.nonWorkToWork != null) return learned.nonWorkToWork;
            double w = baseAvg.getOrDefault("WORKDAY", 0.0);
            double n = baseAvg.getOrDefault("NON_WORKDAY", 0.0);
            return (w > 1e-6 && n > 1e-6) ? Math.max(0.10, Math.min(1.30, n / w)) : 0.70;
        }
        if ("VACATION".equals(dayType)) {
            if (learned.vacationToWork != null) return learned.vacationToWork;
            double w = baseAvg.getOrDefault("WORKDAY", 0.0);
            double v = baseAvg.getOrDefault("VACATION", 0.0);
            return (w > 1e-6 && v > 1e-6) ? Math.max(0.05, Math.min(1.15, v / w)) : 0.45;
        }
        return 1.0;
    }

    /**
     * 对无本月份典型日锚点的月份，仅针对可调模拟日继承其他月份典型日推导出的真实日类型比例。
     */
    private boolean alignMonthDayTypeRatios(List<LoadSimulated8760> mRows, LearnedDayTypeRatios learnedRatios) {
        if (learnedRatios == null || (learnedRatios.nonWorkToWork == null && learnedRatios.vacationToWork == null)) {
            return false;
        }
        Map<LocalDate, List<LoadSimulated8760>> dayMap = groupRowsByDate(mRows);
        List<LoadSimulated8760> wdSim = new ArrayList<>();
        List<LoadSimulated8760> nwdSim = new ArrayList<>();
        List<LoadSimulated8760> vacSim = new ArrayList<>();
        int wdCnt = 0, nwdCnt = 0, vacCnt = 0;

        for (List<LoadSimulated8760> dRows : dayMap.values()) {
            String src = resolveDayPrimarySource(dRows);
            if ("MANUAL".equals(src) || "ORIGINAL".equals(src)) {
                continue;
            }
            String dt = resolveDayTypeOfRows(dRows);
            if ("WORKDAY".equals(dt)) {
                wdSim.addAll(dRows);
                wdCnt++;
            } else if ("NON_WORKDAY".equals(dt)) {
                nwdSim.addAll(dRows);
                nwdCnt++;
            } else if ("VACATION".equals(dt)) {
                vacSim.addAll(dRows);
                vacCnt++;
            }
        }
        if (wdCnt == 0) {
            return false;
        }
        double wdAvg = sumRows(wdSim) / wdCnt;
        if (wdAvg <= 1e-6) {
            return false;
        }

        boolean changed = false;
        if (learnedRatios.nonWorkToWork != null && nwdCnt > 0) {
            double curNwdAvg = sumRows(nwdSim) / nwdCnt;
            if (curNwdAvg > 1e-6) {
                double desired = wdAvg * learnedRatios.nonWorkToWork;
                if (Math.abs(desired - curNwdAvg) / curNwdAvg > 0.01) {
                    scaleRowsProportionally(nwdSim, desired / curNwdAvg);
                    changed = true;
                }
            }
        }
        if (learnedRatios.vacationToWork != null && vacCnt > 0) {
            double curVacAvg = sumRows(vacSim) / vacCnt;
            if (curVacAvg > 1e-6) {
                double desired = wdAvg * learnedRatios.vacationToWork;
                if (Math.abs(desired - curVacAvg) / curVacAvg > 0.01) {
                    scaleRowsProportionally(vacSim, desired / curVacAvg);
                    changed = true;
                }
            }
        }
        return changed;
    }

    /**
     * 从典型日锚点推导项目真实的 非工作日/工作日、寒暑假/工作日 日均电量比例。
     */
    private LearnedDayTypeRatios learnDayTypeRatios(
            Map<Integer, Map<String, Double>> monthTypeTargets,
            Map<Integer, Double> validMonthly,
            double[] beforeEnergyByMonth,
            int[] daysInMonth) {

        LearnedDayTypeRatios out = new LearnedDayTypeRatios();
        if (monthTypeTargets == null || monthTypeTargets.isEmpty()) {
            return out;
        }

        // 1. 同月成对样本优先（最无季节偏差）
        List<Double> sameMonthNwd = new ArrayList<>();
        List<Double> sameMonthVac = new ArrayList<>();
        List<Double> sameMonthVacToNwd = new ArrayList<>();

        for (Map<String, Double> mMap : monthTypeTargets.values()) {
            Double w = mMap.get("WORKDAY");
            Double n = mMap.get("NON_WORKDAY");
            Double v = mMap.get("VACATION");
            if (w != null && w > 1e-6 && n != null && n > 1e-6) {
                sameMonthNwd.add(n / w);
            }
            if (w != null && w > 1e-6 && v != null && v > 1e-6) {
                sameMonthVac.add(v / w);
            }
            if (n != null && n > 1e-6 && v != null && v > 1e-6) {
                sameMonthVacToNwd.add(v / n);
            }
        }

        if (!sameMonthNwd.isEmpty()) {
            out.nonWorkToWork = clamp(median(sameMonthNwd), 0.10, 1.30);
        }
        if (!sameMonthVac.isEmpty()) {
            out.vacationToWork = clamp(median(sameMonthVac), 0.05, 1.15);
        } else if (!sameMonthVacToNwd.isEmpty() && out.nonWorkToWork != null) {
            out.vacationToWork = clamp(median(sameMonthVacToNwd) * out.nonWorkToWork, 0.05, 1.15);
        }

        // 2. 若无同月成对样本，按月度日均强度归一化后进行跨月配对推导
        if (out.nonWorkToWork == null) {
            List<Double> crossNwd = computeCrossMonthNormalizedRatios(
                    monthTypeTargets, "NON_WORKDAY", "WORKDAY", validMonthly, beforeEnergyByMonth, daysInMonth);
            if (!crossNwd.isEmpty()) {
                out.nonWorkToWork = clamp(median(crossNwd), 0.10, 1.30);
            }
        }
        if (out.vacationToWork == null) {
            List<Double> crossVac = computeCrossMonthNormalizedRatios(
                    monthTypeTargets, "VACATION", "WORKDAY", validMonthly, beforeEnergyByMonth, daysInMonth);
            if (!crossVac.isEmpty()) {
                out.vacationToWork = clamp(median(crossVac), 0.05, 1.15);
            }
        }

        return out;
    }

    private List<Double> computeCrossMonthNormalizedRatios(
            Map<Integer, Map<String, Double>> monthTypeTargets,
            String numeratorType,
            String denomType,
            Map<Integer, Double> validMonthly,
            double[] beforeEnergyByMonth,
            int[] daysInMonth) {
        List<Double> ratios = new ArrayList<>();
        for (Map.Entry<Integer, Map<String, Double>> eNum : monthTypeTargets.entrySet()) {
            Double numVal = eNum.getValue().get(numeratorType);
            if (numVal == null || numVal <= 1e-6) continue;
            int mNum = eNum.getKey();
            double iNum = monthIntensity(mNum, validMonthly, beforeEnergyByMonth, daysInMonth);
            for (Map.Entry<Integer, Map<String, Double>> eDen : monthTypeTargets.entrySet()) {
                Double denVal = eDen.getValue().get(denomType);
                if (denVal == null || denVal <= 1e-6) continue;
                int mDen = eDen.getKey();
                double iDen = monthIntensity(mDen, validMonthly, beforeEnergyByMonth, daysInMonth);
                double seasonAdjust = (iNum > 1e-6 && iDen > 1e-6) ? (iDen / iNum) : 1.0;
                ratios.add((numVal / denVal) * seasonAdjust);
            }
        }
        return ratios;
    }

    private double monthIntensity(int m, Map<Integer, Double> validMonthly, double[] beforeEnergyByMonth, int[] daysInMonth) {
        int d = Math.max(1, daysInMonth[m]);
        if (validMonthly != null && validMonthly.containsKey(m)) {
            return validMonthly.get(m) / d;
        }
        return beforeEnergyByMonth[m] / d;
    }

    private List<ResolvedAnchor> resolveAnchors(
            List<TypicalDayEnergyAnchor> rawAnchors,
            Map<LocalDate, List<LoadSimulated8760>> byDate,
            Map<LocalDate, String> calendarMap) {
        if (rawAnchors == null || rawAnchors.isEmpty()) {
            return Collections.emptyList();
        }
        Map<LocalDate, ResolvedAnchor> dedup = new TreeMap<>();
        for (TypicalDayEnergyAnchor raw : rawAnchors) {
            if (raw == null || raw.getDailyEnergyKwh() == null
                    || Double.isNaN(raw.getDailyEnergyKwh()) || Double.isInfinite(raw.getDailyEnergyKwh())
                    || raw.getDailyEnergyKwh() <= 1e-6) {
                continue;
            }
            LocalDate date = raw.parseLocalDate();
            if (date == null) {
                continue;
            }
            String explicitType = TypicalDayEnergyAnchor.normalizeDayType(raw.getDayType());
            String resolvedType;
            if (explicitType != null) {
                resolvedType = explicitType;
            } else if (calendarMap != null && calendarMap.containsKey(date) && calendarMap.get(date) != null) {
                resolvedType = calendarMap.get(date).trim().toUpperCase();
            } else if (byDate.containsKey(date) && !byDate.get(date).isEmpty() && byDate.get(date).get(0).getDayType() != null) {
                resolvedType = byDate.get(date).get(0).getDayType().trim().toUpperCase();
            } else {
                int dow = date.getDayOfWeek().getValue();
                resolvedType = (dow == 6 || dow == 7) ? "NON_WORKDAY" : "WORKDAY";
            }

            ResolvedAnchor a = new ResolvedAnchor();
            a.date = date;
            a.month = date.getMonthValue();
            a.resolvedDayType = resolvedType;
            a.targetEnergyKwh = raw.getDailyEnergyKwh();
            a.representMonthDayType = raw.getRepresentMonthDayType() == null || raw.getRepresentMonthDayType();
            a.crossYear = !byDate.containsKey(date);
            a.remark = raw.getRemark();
            dedup.put(date, a);
        }
        return new ArrayList<>(dedup.values());
    }

    private List<TypicalDayCalibrationReport> buildTypicalDayReports(
            List<ResolvedAnchor> anchors,
            Map<LocalDate, List<LoadSimulated8760>> byDate,
            Map<LocalDate, Double> beforeEnergyByDate,
            Map<Integer, Map<String, Double>> beforeAvgByMonthType,
            Map<Integer, Map<String, Double>> afterAvgByMonthType) {
        if (anchors == null || anchors.isEmpty()) {
            return Collections.emptyList();
        }
        List<TypicalDayCalibrationReport> reports = new ArrayList<>(anchors.size());
        for (ResolvedAnchor a : anchors) {
            TypicalDayCalibrationReport r = new TypicalDayCalibrationReport();
            r.setDataDate(a.date.toString());
            r.setMonth(a.month);
            r.setResolvedDayType(a.resolvedDayType);
            r.setRepresentMonthDayType(a.representMonthDayType);
            r.setCrossYear(a.crossYear);
            r.setTargetDailyEnergyKwh(round4(a.targetEnergyKwh));
            r.setRemark(a.remark);

            double beforeVal;
            double afterVal;
            if (!a.crossYear && byDate.containsKey(a.date)) {
                beforeVal = beforeEnergyByDate.getOrDefault(a.date, 0.0);
                afterVal = sumRows(byDate.get(a.date));
            } else {
                beforeVal = beforeAvgByMonthType.getOrDefault(a.month, Collections.<String, Double>emptyMap())
                        .getOrDefault(a.resolvedDayType, 0.0);
                afterVal = afterAvgByMonthType.getOrDefault(a.month, Collections.<String, Double>emptyMap())
                        .getOrDefault(a.resolvedDayType, 0.0);
            }
            double devPct = a.targetEnergyKwh > 1e-6 ? ((afterVal - a.targetEnergyKwh) / a.targetEnergyKwh) * 100.0 : 0.0;
            r.setBeforeDailyEnergyKwh(round4(beforeVal));
            r.setAfterDailyEnergyKwh(round4(afterVal));
            r.setDeviationPct(round2(devPct));
            r.setAppliedMode(a.appliedMode != null ? a.appliedMode : (a.crossYear ? "CROSS_YEAR_TYPE_ANCHOR" : "EXACT_LOCKED"));
            r.setNote(a.note);
            reports.add(r);
        }
        return reports;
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

    private void scaleRowsProportionally(List<LoadSimulated8760> targetRows, double factor) {
        if (targetRows == null || targetRows.isEmpty() || factor <= 0.0 || Double.isNaN(factor) || Double.isInfinite(factor)) {
            return;
        }
        for (LoadSimulated8760 r : targetRows) {
            double oldP = activeOf(r);
            scaleRow(r, oldP * factor, oldP);
        }
    }

    private void annotateAnchorRefDates(List<LoadSimulated8760> dRows, double targetDailyKwh) {
        if (dRows == null) return;
        String suffix = String.format(" [典型日锁定 %.2f kWh]", targetDailyKwh);
        for (LoadSimulated8760 r : dRows) {
            String cur = r.getRefDates() != null ? r.getRefDates() : "";
            if (!cur.contains("典型日锁定")) {
                String updated = cur.isEmpty() ? ("典型日单日总电量锚定" + suffix) : (cur + suffix);
                r.setRefDates(updated.length() > 480 ? updated.substring(0, 480) : updated);
            }
        }
    }

    private void markCrossYearAnchorsMode(List<ResolvedAnchor> anchors, String mode, String note) {
        for (ResolvedAnchor a : anchors) {
            if (a.crossYear && a.appliedMode == null) {
                a.appliedMode = mode;
                a.note = note;
            }
        }
    }

    private void mergeBucketSummary(BucketResult acc, BucketResult part) {
        if (part == null || "SKIPPED".equals(part.appliedMode)) {
            return;
        }
        if ("UNADJUSTED".equals(acc.appliedMode)) {
            acc.appliedMode = part.appliedMode;
            acc.adjustableScope = part.adjustableScope;
            acc.baseloadPreserved = part.baseloadPreserved;
            acc.estimatedBaseloadKw = part.estimatedBaseloadKw;
            acc.baseloadEnergyKwh = part.baseloadEnergyKwh;
            acc.variableScaleFactor = part.variableScaleFactor;
            return;
        }
        if ("PROPORTIONAL_FALLBACK".equals(part.appliedMode) && "BASELOAD_PRESERVING".equals(acc.appliedMode)) {
            acc.appliedMode = "PROPORTIONAL_FALLBACK";
            acc.baseloadPreserved = Boolean.FALSE;
        } else if ("BASELOAD_PRESERVING".equals(part.appliedMode) && !"PROPORTIONAL_FALLBACK".equals(acc.appliedMode)) {
            acc.appliedMode = "BASELOAD_PRESERVING";
            acc.baseloadPreserved = Boolean.TRUE;
        }
        if ("NON_MANUAL".equals(part.adjustableScope)) {
            acc.adjustableScope = "NON_MANUAL";
        }
        if (part.estimatedBaseloadKw != null && (acc.estimatedBaseloadKw == null || part.estimatedBaseloadKw > 0)) {
            acc.estimatedBaseloadKw = part.estimatedBaseloadKw;
        }
        if (part.baseloadEnergyKwh != null) {
            acc.baseloadEnergyKwh = (acc.baseloadEnergyKwh != null ? acc.baseloadEnergyKwh : 0.0) + part.baseloadEnergyKwh;
        }
        if (part.variableScaleFactor != null) {
            acc.variableScaleFactor = part.variableScaleFactor;
        }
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

    private double median(List<Double> values) {
        return percentile(values, 0.50);
    }

    private double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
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

    private double sumRows(List<LoadSimulated8760> rows) {
        if (rows == null || rows.isEmpty()) return 0.0;
        double s = 0.0;
        for (LoadSimulated8760 r : rows) s += activeOf(r);
        return s;
    }

    private Map<LocalDate, List<LoadSimulated8760>> groupRowsByDate(List<LoadSimulated8760> rows) {
        Map<LocalDate, List<LoadSimulated8760>> map = new TreeMap<>();
        if (rows == null) return map;
        for (LoadSimulated8760 r : rows) {
            if (r.getDataDate() != null) {
                map.computeIfAbsent(r.getDataDate(), k -> new ArrayList<>(24)).add(r);
            }
        }
        return map;
    }

    private List<LoadSimulated8760> collectRows(Map<LocalDate, List<LoadSimulated8760>> map, Collection<LocalDate> dates) {
        List<LoadSimulated8760> out = new ArrayList<>();
        for (LocalDate d : dates) {
            List<LoadSimulated8760> list = map.get(d);
            if (list != null) out.addAll(list);
        }
        return out;
    }

    private String resolveDayPrimarySource(List<LoadSimulated8760> dRows) {
        if (dRows == null || dRows.isEmpty()) return "SAME_MONTH_SIM";
        boolean hasManual = false;
        boolean hasOrig = false;
        for (LoadSimulated8760 r : dRows) {
            if ("MANUAL".equals(r.getDataSourceType())) hasManual = true;
            else if ("ORIGINAL".equals(r.getDataSourceType())) hasOrig = true;
        }
        if (hasManual) return "MANUAL";
        if (hasOrig) return "ORIGINAL";
        return dRows.get(0).getDataSourceType() != null ? dRows.get(0).getDataSourceType() : "SAME_MONTH_SIM";
    }

    private String resolveDayTypeOfRows(List<LoadSimulated8760> dRows) {
        if (dRows != null && !dRows.isEmpty() && dRows.get(0).getDayType() != null) {
            return dRows.get(0).getDayType().trim().toUpperCase();
        }
        return "WORKDAY";
    }

    private Map<Integer, Map<String, Double>> computeAvgEnergyByMonthAndDayType(Map<LocalDate, List<LoadSimulated8760>> byDate) {
        Map<Integer, Map<String, Double>> sumMap = new TreeMap<>();
        Map<Integer, Map<String, Integer>> cntMap = new TreeMap<>();
        for (Map.Entry<LocalDate, List<LoadSimulated8760>> e : byDate.entrySet()) {
            int m = e.getKey().getMonthValue();
            String dt = resolveDayTypeOfRows(e.getValue());
            sumMap.computeIfAbsent(m, k -> new LinkedHashMap<>()).merge(dt, sumRows(e.getValue()), Double::sum);
            cntMap.computeIfAbsent(m, k -> new LinkedHashMap<>()).merge(dt, 1, Integer::sum);
        }
        Map<Integer, Map<String, Double>> avg = new TreeMap<>();
        for (Map.Entry<Integer, Map<String, Double>> me : sumMap.entrySet()) {
            Map<String, Double> inner = new LinkedHashMap<>();
            Map<String, Integer> cInner = cntMap.get(me.getKey());
            for (Map.Entry<String, Double> te : me.getValue().entrySet()) {
                int c = cInner.getOrDefault(te.getKey(), 1);
                inner.put(te.getKey(), te.getValue() / Math.max(1, c));
            }
            avg.put(me.getKey(), inner);
        }
        return avg;
    }

    private void populateDayTypeAverages(MonthCalibrationReport rep, List<LoadSimulated8760> mRows) {
        Map<LocalDate, List<LoadSimulated8760>> dayMap = groupRowsByDate(mRows);
        double wdSum = 0.0, nwdSum = 0.0, vacSum = 0.0;
        int wdCnt = 0, nwdCnt = 0, vacCnt = 0;
        for (List<LoadSimulated8760> dRows : dayMap.values()) {
            String dt = resolveDayTypeOfRows(dRows);
            double e = sumRows(dRows);
            if ("WORKDAY".equals(dt)) {
                wdSum += e;
                wdCnt++;
            } else if ("VACATION".equals(dt)) {
                vacSum += e;
                vacCnt++;
            } else {
                nwdSum += e;
                nwdCnt++;
            }
        }
        rep.setWorkdayAvgKwh(wdCnt > 0 ? round2(wdSum / wdCnt) : null);
        rep.setNonWorkdayAvgKwh(nwdCnt > 0 ? round2(nwdSum / nwdCnt) : null);
        rep.setVacationAvgKwh(vacCnt > 0 ? round2(vacSum / vacCnt) : null);
    }

    private List<MonthCalibrationReport> buildUnadjustedReports(
            Map<Integer, List<LoadSimulated8760>> byMonth,
            double[] beforeEnergyByMonth,
            double[] beforePeakByMonth,
            String note) {
        List<MonthCalibrationReport> list = new ArrayList<>(12);
        for (int m = 1; m <= 12; m++) {
            list.add(buildPassthroughReport(m, byMonth.get(m), beforeEnergyByMonth[m], beforePeakByMonth[m], note));
        }
        return list;
    }

    private MonthCalibrationReport buildPassthroughReport(int month, List<LoadSimulated8760> mRows, double energy, double peak, String note) {
        double afterEnergy = sumRows(mRows);
        double afterPeak = 0.0;
        if (mRows != null) {
            for (LoadSimulated8760 r : mRows) {
                double p = activeOf(r);
                if (p > afterPeak) afterPeak = p;
            }
        }
        MonthCalibrationReport rep = new MonthCalibrationReport();
        rep.setMonth(month);
        rep.setBeforeEnergyKwh(round4(energy));
        rep.setAfterEnergyKwh(round4(mRows != null && !mRows.isEmpty() ? afterEnergy : energy));
        rep.setBeforePeakKw(round4(peak));
        rep.setAfterPeakKw(round4(mRows != null && !mRows.isEmpty() ? afterPeak : peak));
        rep.setBaseloadPreserved(Boolean.TRUE);
        rep.setAppliedMode("UNADJUSTED");
        rep.setAdjustableScope("NONE");
        rep.setNote(note);
        populateDayTypeAverages(rep, mRows);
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
        rep.setEstimatedBaseloadKw(br.estimatedBaseloadKw != null ? round4(br.estimatedBaseloadKw) : null);
        rep.setBaseloadEnergyKwh(br.baseloadEnergyKwh != null ? round4(br.baseloadEnergyKwh) : null);
        rep.setVariableScaleFactor(br.variableScaleFactor != null ? round4(br.variableScaleFactor) : null);
        rep.setBaseloadPreserved(br.baseloadPreserved);
        rep.setAppliedMode(br.appliedMode);
        rep.setAdjustableScope(br.adjustableScope);
        rep.setBeforePeakKw(round4(beforePeak));
        rep.setAfterPeakKw(round4(afterPeak));
        rep.setNote(br.note);
        populateDayTypeAverages(rep, mRows);
        return rep;
    }

    private String dayTypeCn(String dt) {
        if ("WORKDAY".equals(dt)) return "工作日";
        if ("VACATION".equals(dt)) return "寒暑假";
        return "非工作日";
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

    private static class ResolvedAnchor {
        LocalDate date;
        int month;
        String resolvedDayType;
        double targetEnergyKwh;
        boolean representMonthDayType = true;
        boolean crossYear = false;
        String remark;
        String appliedMode;
        String note;
    }

    private static class LearnedDayTypeRatios {
        Double nonWorkToWork;
        Double vacationToWork;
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
