package com.ruoyi.loadsim.algorithm;

import com.ruoyi.loadsim.domain.EnergyCalibrationSummaryDto;
import com.ruoyi.loadsim.domain.TypicalDayEnergyAnchor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * 多年度历史单月电量合成与跨年日历结构折算器（纯计算逻辑，零 Spring 依赖）。
 * <p>
 * 支持：
 * 1) 按年份（如 2023 / 2024 / 2025 / 2026）管理多年度历史单月账单电量；
 * 2) 三种合成规则：
 *    - LATEST_AVAILABLE（默认）：每月优先取 <= simYear 的最新可用年度（无则取全部年份最新），支持跨年滚动12月或历史年份自动补齐；
 *    - SINGLE_YEAR：仅使用指定基准年份（如 2025 年）；
 *    - MULTI_YEAR_AVG：对多年度同月取算术平均（平滑异常气候/单年波动）；
 * 3) 两种跨年日历口径：
 *    - EXACT_HISTORY（默认）：直接沿用历史单月电量原值（便于与历史供电局账单逐月严格对账）；
 *    - CALENDAR_NORMALIZED：按目标年与历史来源年的实际天数（含闰年 2/29）及工作日/非工作日/寒暑假天数差异自动折算，
 *      消除 2024 闰年 2 月 29 天及 2025/2026 春节跨月错位造成的月内功率扭曲。
 */
public class HistoricalMonthlyTargetResolver {

    public static final String RULE_LATEST_AVAILABLE = "LATEST_AVAILABLE";
    public static final String RULE_SINGLE_YEAR = "SINGLE_YEAR";
    public static final String RULE_MULTI_YEAR_AVG = "MULTI_YEAR_AVG";

    public static final String ADJUST_EXACT_HISTORY = "EXACT_HISTORY";
    public static final String ADJUST_CALENDAR_NORMALIZED = "CALENDAR_NORMALIZED";

    private static final double MIN_CALENDAR_FACTOR = 0.70;
    private static final double MAX_CALENDAR_FACTOR = 1.35;

    public static class MonthResolutionMeta {
        private final int month;
        private final String sourceYearLabel;
        private final List<Integer> sourceYears;
        private final double rawHistoryEnergyKwh;
        private final double effectiveTargetEnergyKwh;
        private final double calendarAdjustFactor;

        public MonthResolutionMeta(
                int month,
                String sourceYearLabel,
                List<Integer> sourceYears,
                double rawHistoryEnergyKwh,
                double effectiveTargetEnergyKwh,
                double calendarAdjustFactor) {
            this.month = month;
            this.sourceYearLabel = sourceYearLabel;
            this.sourceYears = sourceYears;
            this.rawHistoryEnergyKwh = rawHistoryEnergyKwh;
            this.effectiveTargetEnergyKwh = effectiveTargetEnergyKwh;
            this.calendarAdjustFactor = calendarAdjustFactor;
        }

        public int getMonth() { return month; }
        public String getSourceYearLabel() { return sourceYearLabel; }
        public List<Integer> getSourceYears() { return sourceYears; }
        public double getRawHistoryEnergyKwh() { return rawHistoryEnergyKwh; }
        public double getEffectiveTargetEnergyKwh() { return effectiveTargetEnergyKwh; }
        public double getCalendarAdjustFactor() { return calendarAdjustFactor; }
    }

    public static class ResolutionResult {
        private final Map<Integer, Double> effectiveMonthlyTargets;
        private final Map<Integer, MonthResolutionMeta> monthMetas;
        private final String appliedRule;
        private final String appliedCalendarAdjust;
        private final boolean usedHistoricalMultiYear;
        private final List<String> notes;

        public ResolutionResult(
                Map<Integer, Double> effectiveMonthlyTargets,
                Map<Integer, MonthResolutionMeta> monthMetas,
                String appliedRule,
                String appliedCalendarAdjust,
                boolean usedHistoricalMultiYear,
                List<String> notes) {
            this.effectiveMonthlyTargets = effectiveMonthlyTargets;
            this.monthMetas = monthMetas;
            this.appliedRule = appliedRule;
            this.appliedCalendarAdjust = appliedCalendarAdjust;
            this.usedHistoricalMultiYear = usedHistoricalMultiYear;
            this.notes = notes;
        }

        public Map<Integer, Double> getEffectiveMonthlyTargets() { return effectiveMonthlyTargets; }
        public Map<Integer, MonthResolutionMeta> getMonthMetas() { return monthMetas; }
        public String getAppliedRule() { return appliedRule; }
        public String getAppliedCalendarAdjust() { return appliedCalendarAdjust; }
        public boolean isUsedHistoricalMultiYear() { return usedHistoricalMultiYear; }
        public List<String> getNotes() { return notes; }
    }

    public static String normalizeRule(String raw) {
        if (raw == null) return RULE_LATEST_AVAILABLE;
        String u = raw.trim().toUpperCase();
        if (RULE_SINGLE_YEAR.equals(u)) return RULE_SINGLE_YEAR;
        if (RULE_MULTI_YEAR_AVG.equals(u)) return RULE_MULTI_YEAR_AVG;
        return RULE_LATEST_AVAILABLE;
    }

    public static String normalizeCalendarAdjust(String raw) {
        if (raw == null) return ADJUST_EXACT_HISTORY;
        String u = raw.trim().toUpperCase();
        if (ADJUST_CALENDAR_NORMALIZED.equals(u)) return ADJUST_CALENDAR_NORMALIZED;
        return ADJUST_EXACT_HISTORY;
    }

    /**
     * 清洗并归一化多年度单月数据台账。
     */
    public static Map<Integer, Map<Integer, Double>> cleanHistoricalMap(Map<Integer, Map<Integer, Double>> raw) {
        Map<Integer, Map<Integer, Double>> out = new TreeMap<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (Map.Entry<Integer, Map<Integer, Double>> ye : raw.entrySet()) {
            Integer y = ye.getKey();
            Map<Integer, Double> mMap = ye.getValue();
            if (y == null || y < 2000 || y > 2100 || mMap == null || mMap.isEmpty()) {
                continue;
            }
            Map<Integer, Double> cleanM = new TreeMap<>();
            for (Map.Entry<Integer, Double> me : mMap.entrySet()) {
                Integer m = me.getKey();
                Double v = me.getValue();
                if (m != null && m >= 1 && m <= 12 && v != null && !Double.isNaN(v) && !Double.isInfinite(v) && v > 1e-6) {
                    cleanM.put(m, round2(v));
                }
            }
            if (!cleanM.isEmpty()) {
                out.put(y, cleanM);
            }
        }
        return out;
    }

    public ResolutionResult resolve(
            int simYear,
            boolean strict8760,
            String sceneType,
            Map<Integer, Map<Integer, Double>> rawHistoricalMonthly,
            Map<Integer, Double> fallbackMonthlyTargets,
            String aggregationRule,
            Integer sourceYear,
            String crossYearCalendarAdjust,
            List<TypicalDayEnergyAnchor> typicalDayAnchors,
            Map<LocalDate, String> calendarMap) {

        String normRule = normalizeRule(aggregationRule);
        String normAdjust = normalizeCalendarAdjust(crossYearCalendarAdjust);
        Map<Integer, Map<Integer, Double>> hist = cleanHistoricalMap(rawHistoricalMonthly);
        List<String> notes = new ArrayList<>();

        // 无多年度历史单月台账时，直接回退兼容原有的 1–12 月扁平目标
        if (hist.isEmpty()) {
            Map<Integer, Double> cleanFallback = new TreeMap<>();
            if (fallbackMonthlyTargets != null) {
                for (Map.Entry<Integer, Double> e : fallbackMonthlyTargets.entrySet()) {
                    if (e.getKey() != null && e.getKey() >= 1 && e.getKey() <= 12
                            && e.getValue() != null && !Double.isNaN(e.getValue()) && e.getValue() > 1e-6) {
                        cleanFallback.put(e.getKey(), round2(e.getValue()));
                    }
                }
            }
            return new ResolutionResult(
                    cleanFallback,
                    Collections.<Integer, MonthResolutionMeta>emptyMap(),
                    normRule,
                    normAdjust,
                    false,
                    notes);
        }

        // 估算日类型权重 (1, rNwd, rVac)，用于跨年日历折算
        double[] dayTypeWeights = resolveDayTypeWeights(sceneType, typicalDayAnchors, calendarMap);
        double rNwd = dayTypeWeights[0];
        double rVac = dayTypeWeights[1];

        // 若为 SINGLE_YEAR 但未传 sourceYear，自动选取 <= simYear 的最新年度（无则取最新可用年度）
        Integer resolvedSingleYear = sourceYear;
        if (RULE_SINGLE_YEAR.equals(normRule) && (resolvedSingleYear == null || !hist.containsKey(resolvedSingleYear))) {
            resolvedSingleYear = pickLatestYear(hist.keySet(), simYear);
        }

        Map<Integer, Double> effectiveTargets = new TreeMap<>();
        Map<Integer, MonthResolutionMeta> metas = new TreeMap<>();
        int adjustedCrossYearMonths = 0;

        for (int m = 1; m <= 12; m++) {
            List<Integer> pickedYears = new ArrayList<>();
            List<Double> pickedRawValues = new ArrayList<>();

            if (RULE_SINGLE_YEAR.equals(normRule)) {
                if (resolvedSingleYear != null && hist.containsKey(resolvedSingleYear)) {
                    Double v = hist.get(resolvedSingleYear).get(m);
                    if (v != null && v > 1e-6) {
                        pickedYears.add(resolvedSingleYear);
                        pickedRawValues.add(v);
                    }
                }
            } else if (RULE_MULTI_YEAR_AVG.equals(normRule)) {
                for (Map.Entry<Integer, Map<Integer, Double>> ye : hist.entrySet()) {
                    Double v = ye.getValue().get(m);
                    if (v != null && v > 1e-6) {
                        pickedYears.add(ye.getKey());
                        pickedRawValues.add(v);
                    }
                }
            } else {
                // LATEST_AVAILABLE: 优先取 <= simYear 的最新年度；若全部年份都 > simYear 则取最新年度
                Integer bestLeYear = null;
                Integer bestAnyYear = null;
                for (Map.Entry<Integer, Map<Integer, Double>> ye : hist.entrySet()) {
                    Double v = ye.getValue().get(m);
                    if (v != null && v > 1e-6) {
                        int y = ye.getKey();
                        if (y <= simYear && (bestLeYear == null || y > bestLeYear)) {
                            bestLeYear = y;
                        }
                        if (bestAnyYear == null || y > bestAnyYear) {
                            bestAnyYear = y;
                        }
                    }
                }
                Integer chosen = bestLeYear != null ? bestLeYear : bestAnyYear;
                if (chosen != null) {
                    pickedYears.add(chosen);
                    pickedRawValues.add(hist.get(chosen).get(m));
                }
            }

            if (pickedYears.isEmpty()) {
                continue;
            }

            double rawAvg = 0.0;
            for (Double v : pickedRawValues) rawAvg += v;
            rawAvg /= pickedRawValues.size();

            double effectiveVal;
            double effectiveFactor;

            if (ADJUST_CALENDAR_NORMALIZED.equals(normAdjust)) {
                double simEffDays = computeEffectiveMonthDays(simYear, m, strict8760, rNwd, rVac, calendarMap);
                double normSum = 0.0;
                for (int i = 0; i < pickedYears.size(); i++) {
                    int hy = pickedYears.get(i);
                    double rawVal = pickedRawValues.get(i);
                    if (hy == simYear) {
                        normSum += rawVal;
                    } else {
                        // 历史实际账单按真实日历天数（闰年2月为29天）计算有效天数
                        double histEffDays = computeEffectiveMonthDays(hy, m, false, rNwd, rVac, calendarMap);
                        double f = (histEffDays > 1e-6) ? clamp(simEffDays / histEffDays, MIN_CALENDAR_FACTOR, MAX_CALENDAR_FACTOR) : 1.0;
                        normSum += rawVal * f;
                    }
                }
                effectiveVal = normSum / pickedYears.size();
                effectiveFactor = rawAvg > 1e-6 ? (effectiveVal / rawAvg) : 1.0;
                if (Math.abs(effectiveFactor - 1.0) > 0.005) {
                    adjustedCrossYearMonths++;
                }
            } else {
                effectiveVal = rawAvg;
                effectiveFactor = 1.0;
            }

            String yearLabel = formatSourceYearLabel(pickedYears, normRule);
            effectiveTargets.put(m, round2(effectiveVal));
            metas.put(m, new MonthResolutionMeta(
                    m,
                    yearLabel,
                    pickedYears,
                    round2(rawAvg),
                    round2(effectiveVal),
                    round4(effectiveFactor)));
        }

        if (adjustedCrossYearMonths > 0) {
            notes.add(String.format("已启用跨年日历结构折算（%d 个月份按 %d 年与历史年份工作日/节假日及闰年天数比自动折算）。",
                    adjustedCrossYearMonths, simYear));
        }

        return new ResolutionResult(effectiveTargets, metas, normRule, normAdjust, true, notes);
    }

    /**
     * 将历史来源年份与日历折算元数据回填到校准审计报告中。
     */
    public static void enrichCalibrationSummary(EnergyCalibrationSummaryDto summary, ResolutionResult resolution) {
        if (summary == null || resolution == null) {
            return;
        }
        summary.setMonthlyAggregationRule(resolution.getAppliedRule());
        summary.setCrossYearCalendarAdjust(resolution.getAppliedCalendarAdjust());
        if (!resolution.isUsedHistoricalMultiYear()) {
            return;
        }
        Map<Integer, MonthResolutionMeta> metas = resolution.getMonthMetas();
        if (summary.getMonths() != null) {
            for (EnergyCalibrationSummaryDto.MonthCalibrationReport rep : summary.getMonths()) {
                if (rep == null || rep.getMonth() == null) continue;
                MonthResolutionMeta meta = metas.get(rep.getMonth());
                if (meta != null) {
                    rep.setSourceYearLabel(meta.getSourceYearLabel());
                    rep.setRawHistoryEnergyKwh(meta.getRawHistoryEnergyKwh());
                    rep.setCalendarAdjustFactor(meta.getCalendarAdjustFactor());
                    String prefix = "[" + meta.getSourceYearLabel()
                            + (Math.abs(meta.getCalendarAdjustFactor() - 1.0) > 0.005
                                ? String.format("×%.3f日历折算", meta.getCalendarAdjustFactor())
                                : "")
                            + "] ";
                    String curNote = rep.getNote() != null ? rep.getNote() : "";
                    if (!curNote.startsWith("[")) {
                        rep.setNote(prefix + curNote);
                    }
                }
            }
        }
        if (resolution.getNotes() != null && !resolution.getNotes().isEmpty()) {
            List<String> w = summary.getWarnings() != null ? new ArrayList<>(summary.getWarnings()) : new ArrayList<>();
            w.addAll(resolution.getNotes());
            summary.setWarnings(w);
        }
    }

    private double computeEffectiveMonthDays(
            int year,
            int month,
            boolean skipLeapDay,
            double rNwd,
            double rVac,
            Map<LocalDate, String> calendarMap) {
        LocalDate start = LocalDate.of(year, month, 1);
        LocalDate end = start.withDayOfMonth(start.lengthOfMonth());
        double eff = 0.0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (skipLeapDay && d.isLeapYear() && month == 2 && d.getDayOfMonth() == 29) {
                continue;
            }
            String dt = resolveDayType(d, calendarMap);
            if ("WORKDAY".equals(dt)) {
                eff += 1.0;
            } else if ("VACATION".equals(dt)) {
                eff += rVac;
            } else {
                eff += rNwd;
            }
        }
        return eff;
    }

    private double[] resolveDayTypeWeights(
            String sceneType,
            List<TypicalDayEnergyAnchor> anchors,
            Map<LocalDate, String> calendarMap) {
        String s = sceneType != null ? sceneType.trim().toUpperCase() : "GENERAL";
        double defaultNwd;
        double defaultVac;
        if ("HOSPITAL_24H".equals(s)) {
            defaultNwd = 0.90; defaultVac = 0.85;
        } else if ("OFFICE".equals(s)) {
            defaultNwd = 0.45; defaultVac = 0.35;
        } else if ("SCHOOL".equals(s)) {
            defaultNwd = 0.48; defaultVac = 0.28;
        } else if ("NORTH_HEATING".equals(s)) {
            defaultNwd = 0.85; defaultVac = 0.60;
        } else if ("MUNICIPAL_STREETLIGHT".equals(s)) {
            defaultNwd = 1.00; defaultVac = 1.00;
        } else {
            defaultNwd = 0.72; defaultVac = 0.50;
        }

        if (anchors == null || anchors.isEmpty()) {
            return new double[]{defaultNwd, defaultVac};
        }

        Map<Integer, Map<String, List<Double>>> byMonthType = new HashMap<>();
        for (TypicalDayEnergyAnchor a : anchors) {
            if (a == null || a.getDailyEnergyKwh() == null || a.getDailyEnergyKwh() <= 1e-6) continue;
            LocalDate d = a.parseLocalDate();
            if (d == null) continue;
            String explicit = TypicalDayEnergyAnchor.normalizeDayType(a.getDayType());
            String dt = explicit != null ? explicit : resolveDayType(d, calendarMap);
            byMonthType.computeIfAbsent(d.getMonthValue(), k -> new HashMap<>())
                    .computeIfAbsent(dt, k -> new ArrayList<>())
                    .add(a.getDailyEnergyKwh());
        }

        List<Double> nwdRatios = new ArrayList<>();
        List<Double> vacRatios = new ArrayList<>();
        for (Map<String, List<Double>> tMap : byMonthType.values()) {
            Double w = mean(tMap.get("WORKDAY"));
            Double n = mean(tMap.get("NON_WORKDAY"));
            Double v = mean(tMap.get("VACATION"));
            if (w != null && w > 1e-6 && n != null && n > 1e-6) {
                nwdRatios.add(n / w);
            }
            if (w != null && w > 1e-6 && v != null && v > 1e-6) {
                vacRatios.add(v / w);
            }
        }
        double rNwd = !nwdRatios.isEmpty() ? clamp(mean(nwdRatios), 0.10, 1.25) : defaultNwd;
        double rVac = !vacRatios.isEmpty() ? clamp(mean(vacRatios), 0.05, 1.15) : defaultVac;
        return new double[]{rNwd, rVac};
    }

    private String resolveDayType(LocalDate date, Map<LocalDate, String> calendarMap) {
        if (calendarMap != null && calendarMap.containsKey(date) && calendarMap.get(date) != null) {
            return calendarMap.get(date).trim().toUpperCase();
        }
        int dow = date.getDayOfWeek().getValue();
        return (dow == 6 || dow == 7) ? "NON_WORKDAY" : "WORKDAY";
    }

    private Integer pickLatestYear(Set<Integer> years, int simYear) {
        Integer bestLe = null;
        Integer bestAny = null;
        for (Integer y : years) {
            if (y == null) continue;
            if (y <= simYear && (bestLe == null || y > bestLe)) bestLe = y;
            if (bestAny == null || y > bestAny) bestAny = y;
        }
        return bestLe != null ? bestLe : bestAny;
    }

    private String formatSourceYearLabel(List<Integer> years, String rule) {
        if (years.size() == 1) {
            return years.get(0) + "年";
        }
        Collections.sort(years);
        if (RULE_MULTI_YEAR_AVG.equals(rule)) {
            return years.get(0) + "~" + years.get(years.size() - 1) + "年均值(" + years.size() + "年)";
        }
        return years.get(years.size() - 1) + "年";
    }

    private Double mean(List<Double> list) {
        if (list == null || list.isEmpty()) return null;
        double s = 0.0;
        for (Double v : list) s += v;
        return s / list.size();
    }

    private double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static double round2(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return 0.0;
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static double round4(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return 0.0;
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }
}
