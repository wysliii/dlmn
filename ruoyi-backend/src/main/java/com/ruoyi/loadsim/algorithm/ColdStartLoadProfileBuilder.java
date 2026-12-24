package com.ruoyi.loadsim.algorithm;

import com.ruoyi.loadsim.domain.LoadSimulated8760;
import com.ruoyi.loadsim.domain.TypicalDayEnergyAnchor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * 8760 冷启动场景模板负荷骨架生成器（纯计算逻辑，零 Spring 依赖）。
 * <p>
 * 当项目尚未导入 24 小时表计实测曲线，但用户已提供「分月电量」和/或「若干典型日单日总用电量」时，
 * 按场景画像（OFFICE/SCHOOL/HOSPITAL_24H/NORTH_HEATING/MUNICIPAL_STREETLIGHT/GENERAL，亦可传入自定义 24h 轮廓）
 * 生成物理合理的 8760 初始逐时骨架，
 * 并预归一化到与用户目标电量同一数量级，随后交由 MonthlyEnergyCalibrator 执行分月+典型日联合校准。
 */
public class ColdStartLoadProfileBuilder {

    public static final String DATA_SOURCE_TEMPLATE = "TEMPLATE_CALIBRATED";
    public static final String ALGORITHM_TEMPLATE = "TEMPLATE_CALIBRATION";

    private static final double[] SEASONAL_GENERAL = {
            1.06, 0.95, 0.92, 0.90, 0.96, 1.10, 1.25, 1.24, 1.04, 0.91, 0.96, 1.08
    };
    private static final double[] SEASONAL_NORTH_HEATING = {
            1.32, 1.22, 1.08, 0.92, 0.88, 1.02, 1.18, 1.16, 0.94, 0.95, 1.15, 1.30
    };
    private static final double[] SEASONAL_HOSPITAL = {
            1.05, 1.00, 0.96, 0.95, 0.98, 1.06, 1.12, 1.11, 1.00, 0.96, 1.01, 1.06
    };
    private static final double[] SEASONAL_STREETLIGHT = {
            1.15, 1.07, 1.00, 0.93, 0.88, 0.85, 0.87, 0.92, 0.98, 1.05, 1.12, 1.18
    };

    // 通用综合（与 BaseLoadProvider 默认曲线形态保持一致）
    private static final double[] GENERAL_WD = {
            58, 55, 53, 52, 54, 58, 68, 82, 112, 128, 134, 130,
            118, 122, 132, 135, 128, 112, 92, 80, 74, 68, 63, 60
    };
    private static final double[] GENERAL_NWD = {
            55, 53, 52, 50, 50, 52, 56, 60, 66, 70, 72, 70,
            68, 68, 70, 70, 68, 65, 62, 60, 58, 57, 56, 55
    };
    private static final double[] GENERAL_VAC = {
            42, 40, 39, 38, 38, 39, 41, 43, 46, 48, 49, 48,
            47, 47, 48, 48, 47, 45, 44, 43, 42, 42, 41, 41
    };

    // 办公楼 / 政务机关：日间 08:00~17:00 明显隆起，午间微降，夜间与非工作日维持清晰基荷
    private static final double[] OFFICE_WD = {
            30, 29, 28, 28, 28, 30, 36, 52, 96, 124, 132, 128,
            106, 110, 128, 134, 126, 98, 60, 44, 38, 34, 32, 30
    };
    private static final double[] OFFICE_NWD = {
            28, 27, 27, 26, 26, 27, 29, 32, 38, 42, 44, 43,
            41, 41, 43, 44, 42, 38, 35, 33, 31, 30, 29, 28
    };
    private static final double[] OFFICE_VAC = {
            24, 23, 23, 22, 22, 23, 24, 25, 27, 29, 30, 29,
            28, 28, 29, 29, 28, 27, 26, 25, 25, 24, 24, 24
    };

    // 学校：上午/下午教学双峰 + 晚自习小峰；非工作日明显回落；寒暑假仅保底值班基荷
    private static final double[] SCHOOL_WD = {
            28, 26, 25, 25, 26, 30, 46, 78, 114, 128, 132, 124,
            96, 102, 124, 130, 122, 104, 92, 96, 88, 68, 44, 32
    };
    private static final double[] SCHOOL_NWD = {
            26, 25, 24, 24, 24, 26, 30, 36, 46, 52, 54, 52,
            48, 48, 52, 54, 52, 48, 46, 48, 44, 38, 32, 28
    };
    private static final double[] SCHOOL_VAC = {
            20, 19, 19, 18, 18, 19, 20, 22, 25, 27, 28, 27,
            26, 26, 27, 28, 27, 25, 24, 23, 22, 21, 20, 20
    };

    // 医院 24h：高连续基荷 + 白天门诊/医技隆起，周末略降
    private static final double[] HOSPITAL_WD = {
            76, 74, 72, 72, 73, 76, 84, 102, 126, 138, 142, 138,
            124, 128, 136, 138, 132, 118, 106, 98, 92, 86, 82, 78
    };
    private static final double[] HOSPITAL_NWD = {
            74, 72, 71, 70, 71, 74, 80, 92, 106, 114, 116, 114,
            106, 108, 112, 114, 110, 102, 96, 90, 86, 82, 78, 76
    };
    private static final double[] HOSPITAL_VAC = {
            72, 70, 69, 68, 69, 72, 76, 84, 96, 102, 104, 102,
            96, 98, 102, 104, 100, 94, 90, 86, 82, 78, 76, 74
    };

    // 北方电采暖：早晚及夜间采暖负荷偏高，白天叠加办公/教学运行
    private static final double[] HEATING_WD = {
            92, 90, 88, 90, 96, 108, 118, 126, 130, 124, 118, 114,
            108, 110, 116, 122, 128, 134, 132, 124, 116, 108, 102, 96
    };
    private static final double[] HEATING_NWD = {
            86, 84, 82, 84, 88, 94, 98, 100, 98, 94, 92, 90,
            88, 88, 90, 94, 98, 104, 106, 102, 98, 94, 90, 88
    };
    private static final double[] HEATING_VAC = {
            64, 62, 60, 62, 64, 68, 70, 70, 68, 66, 64, 64,
            62, 62, 64, 66, 68, 72, 72, 70, 68, 66, 65, 64
    };

    // 市政路灯照明：傍晚 18:00~次日 06:00 亮灯，白天近零
    private static final double[] STREETLIGHT_PROFILE = {
            95, 95, 90, 85, 85, 90, 45, 5, 2, 2, 2, 2,
            2, 2, 2, 2, 5, 35, 95, 100, 100, 100, 98, 95
    };

    public static class ColdStartResult {
        private final List<LoadSimulated8760> rows;
        private final String templateLabel;
        private final double preScaleFactor;

        public ColdStartResult(List<LoadSimulated8760> rows, String templateLabel, double preScaleFactor) {
            this.rows = rows;
            this.templateLabel = templateLabel;
            this.preScaleFactor = preScaleFactor;
        }

        public List<LoadSimulated8760> getRows() {
            return rows;
        }

        public String getTemplateLabel() {
            return templateLabel;
        }

        public double getPreScaleFactor() {
            return preScaleFactor;
        }
    }

    public ColdStartResult buildSkeleton(
            Long projectId,
            Long simTaskId,
            int year,
            boolean strict8760,
            String sceneType,
            Map<LocalDate, String> calendarMap,
            double[] customWorkday24h,
            double[] customNonWorkday24h,
            Map<Integer, Double> monthlyTargetEnergies,
            List<TypicalDayEnergyAnchor> typicalDayAnchors,
            Double targetAnnualEnergy) {

        String normScene = (sceneType != null && !sceneType.trim().isEmpty())
                ? sceneType.trim().toUpperCase() : "GENERAL";

        boolean useCustomBuiltin = isValidProfile24(customWorkday24h);
        double[] wdProfile;
        double[] nwdProfile;
        double[] vacProfile;
        String templateLabel;

        if (useCustomBuiltin) {
            wdProfile = Arrays.copyOf(customWorkday24h, 24);
            nwdProfile = isValidProfile24(customNonWorkday24h)
                    ? Arrays.copyOf(customNonWorkday24h, 24)
                    : deriveScaledProfile(wdProfile, 0.72);
            double vacScale = "SCHOOL".equals(normScene) ? 0.55 : ("HOSPITAL_24H".equals(normScene) ? 0.90 : 0.72);
            vacProfile = deriveScaledProfile(nwdProfile, vacScale);
            templateLabel = "项目通用基准曲线 + 场景季节轮廓(" + sceneLabelCn(normScene) + ")";
        } else {
            wdProfile = getSceneProfile(normScene, "WORKDAY");
            nwdProfile = getSceneProfile(normScene, "NON_WORKDAY");
            vacProfile = getSceneProfile(normScene, "VACATION");
            templateLabel = "场景标准模板(" + sceneLabelCn(normScene) + ")";
        }

        double[] seasonal = getSeasonalBaseline(normScene);

        List<LoadSimulated8760> rows = new ArrayList<>(8784);
        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        int hourOfYear = 1;
        double rawTotalEnergy = 0.0;

        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (strict8760 && d.isLeapYear() && d.getMonthValue() == 2 && d.getDayOfMonth() == 29) {
                continue;
            }
            int month = d.getMonthValue();
            String dayType = resolveDayType(d, calendarMap);
            double[] baseProfile = "WORKDAY".equals(dayType)
                    ? wdProfile
                    : ("VACATION".equals(dayType) ? vacProfile : nwdProfile);
            double seasonFactor = seasonal[month - 1];

            for (int h = 0; h < 24; h++) {
                double p = Math.max(0.0, baseProfile[h] * seasonFactor);
                rawTotalEnergy += p;

                LoadSimulated8760 row = new LoadSimulated8760();
                row.setProjectId(projectId);
                row.setSimTaskId(simTaskId);
                row.setSimYear(year);
                row.setHourOfYear(hourOfYear++);
                row.setDataDate(d);
                row.setMonthNum(month);
                row.setDayType(dayType);
                row.setSampleMode("模板合成");
                row.setTimePoint(String.format("%02d:00", h));
                row.setHourIndex(h);
                row.setActivePower(round6(p));
                row.setReactivePower(round6(p * 0.15));
                row.setDataSourceType(DATA_SOURCE_TEMPLATE);
                row.setRefDates(templateLabel + " · 待电量联合校准");
                row.setAlgorithmUsed(ALGORITHM_TEMPLATE);
                rows.add(row);
            }
        }

        // 将无量纲/固定基准量级的模板骨架预归一化到与用户目标电量同一量级，
        // 避免保留基荷模式(BASELOAD_PRESERVING)误将模板默认功率当作真实固定基荷
        double preScale = computePreNormalizationScale(
                rows, rawTotalEnergy, calendarMap, monthlyTargetEnergies, typicalDayAnchors, targetAnnualEnergy);
        if (Math.abs(preScale - 1.0) > 1e-6 && preScale > 0.0) {
            for (LoadSimulated8760 r : rows) {
                double p = r.getActivePower().doubleValue() * preScale;
                r.setActivePower(round6(p));
                r.setReactivePower(round6(p * 0.15));
            }
        }

        return new ColdStartResult(rows, templateLabel, preScale);
    }

    private double computePreNormalizationScale(
            List<LoadSimulated8760> rows,
            double rawTotalEnergy,
            Map<LocalDate, String> calendarMap,
            Map<Integer, Double> monthlyTargetEnergies,
            List<TypicalDayEnergyAnchor> typicalDayAnchors,
            Double targetAnnualEnergy) {

        if (rawTotalEnergy <= 1e-6) {
            return 1.0;
        }

        // 1. 若有分月目标，按已填月份目标之和 / 对应月份模板原始之和计算量级比
        if (monthlyTargetEnergies != null && !monthlyTargetEnergies.isEmpty()) {
            double[] rawByMonth = new double[13];
            for (LoadSimulated8760 r : rows) {
                rawByMonth[r.getMonthNum()] += r.getActivePower().doubleValue();
            }
            double targetSum = 0.0;
            double rawSum = 0.0;
            for (Map.Entry<Integer, Double> e : monthlyTargetEnergies.entrySet()) {
                Integer m = e.getKey();
                Double v = e.getValue();
                if (m != null && m >= 1 && m <= 12 && v != null && v > 1e-6 && rawByMonth[m] > 1e-6) {
                    targetSum += v;
                    rawSum += rawByMonth[m];
                }
            }
            if (targetSum > 1e-6 && rawSum > 1e-6) {
                return targetSum / rawSum;
            }
        }

        // 2. 若有全年总目标，直接按全年比归一化
        if (targetAnnualEnergy != null && targetAnnualEnergy > 1e-6) {
            return targetAnnualEnergy / rawTotalEnergy;
        }

        // 3. 若仅有典型日单日用电量，按典型日目标与同月同类型模板日均之比计算量级
        if (typicalDayAnchors != null && !typicalDayAnchors.isEmpty()) {
            Map<String, Double> sumByMonthType = new HashMap<>();
            Map<String, Integer> daysByMonthType = new HashMap<>();
            Map<LocalDate, Double> sumByDate = new HashMap<>();
            Map<LocalDate, String> typeByDate = new HashMap<>();
            for (LoadSimulated8760 r : rows) {
                sumByDate.merge(r.getDataDate(), r.getActivePower().doubleValue(), Double::sum);
                typeByDate.putIfAbsent(r.getDataDate(), r.getDayType());
            }
            for (Map.Entry<LocalDate, Double> e : sumByDate.entrySet()) {
                String key = e.getKey().getMonthValue() + "_" + typeByDate.get(e.getKey());
                sumByMonthType.merge(key, e.getValue(), Double::sum);
                daysByMonthType.merge(key, 1, Integer::sum);
            }
            double targetSum = 0.0;
            double baseSum = 0.0;
            double globalRawDailyAvg = rawTotalEnergy / Math.max(1, sumByDate.size());
            for (TypicalDayEnergyAnchor a : typicalDayAnchors) {
                if (a == null || a.getDailyEnergyKwh() == null || a.getDailyEnergyKwh() <= 1e-6) {
                    continue;
                }
                LocalDate d = a.parseLocalDate();
                if (d == null) {
                    continue;
                }
                String dt = TypicalDayEnergyAnchor.normalizeDayType(a.getDayType());
                if (dt == null) {
                    dt = resolveDayType(d, calendarMap);
                }
                String key = d.getMonthValue() + "_" + dt;
                double baseDaily = daysByMonthType.getOrDefault(key, 0) > 0
                        ? sumByMonthType.get(key) / daysByMonthType.get(key)
                        : globalRawDailyAvg;
                if (baseDaily > 1e-6) {
                    targetSum += a.getDailyEnergyKwh();
                    baseSum += baseDaily;
                }
            }
            if (targetSum > 1e-6 && baseSum > 1e-6) {
                return targetSum / baseSum;
            }
        }

        return 1.0;
    }

    private boolean isValidProfile24(double[] arr) {
        if (arr == null || arr.length != 24) {
            return false;
        }
        double sum = 0.0;
        for (double v : arr) {
            if (Double.isNaN(v) || Double.isInfinite(v) || v < 0.0) {
                return false;
            }
            sum += v;
        }
        return sum > 1e-6;
    }

    private double[] deriveScaledProfile(double[] src, double factor) {
        double[] out = new double[src.length];
        for (int i = 0; i < src.length; i++) {
            out[i] = Math.max(0.0, src[i] * factor);
        }
        return out;
    }

    private double[] getSceneProfile(String sceneType, String dayType) {
        if ("OFFICE".equals(sceneType)) {
            if ("WORKDAY".equals(dayType)) return OFFICE_WD;
            if ("VACATION".equals(dayType)) return OFFICE_VAC;
            return OFFICE_NWD;
        }
        if ("SCHOOL".equals(sceneType)) {
            if ("WORKDAY".equals(dayType)) return SCHOOL_WD;
            if ("VACATION".equals(dayType)) return SCHOOL_VAC;
            return SCHOOL_NWD;
        }
        if ("HOSPITAL_24H".equals(sceneType)) {
            if ("WORKDAY".equals(dayType)) return HOSPITAL_WD;
            if ("VACATION".equals(dayType)) return HOSPITAL_VAC;
            return HOSPITAL_NWD;
        }
        if ("NORTH_HEATING".equals(sceneType)) {
            if ("WORKDAY".equals(dayType)) return HEATING_WD;
            if ("VACATION".equals(dayType)) return HEATING_VAC;
            return HEATING_NWD;
        }
        if ("MUNICIPAL_STREETLIGHT".equals(sceneType)) {
            return STREETLIGHT_PROFILE;
        }
        if ("WORKDAY".equals(dayType)) return GENERAL_WD;
        if ("VACATION".equals(dayType)) return GENERAL_VAC;
        return GENERAL_NWD;
    }

    private double[] getSeasonalBaseline(String sceneType) {
        if ("NORTH_HEATING".equals(sceneType)) {
            return SEASONAL_NORTH_HEATING;
        }
        if ("HOSPITAL_24H".equals(sceneType)) {
            return SEASONAL_HOSPITAL;
        }
        if ("MUNICIPAL_STREETLIGHT".equals(sceneType)) {
            return SEASONAL_STREETLIGHT;
        }
        return SEASONAL_GENERAL;
    }

    private String resolveDayType(LocalDate date, Map<LocalDate, String> calendarMap) {
        if (calendarMap != null && calendarMap.containsKey(date)) {
            String t = calendarMap.get(date);
            if (t != null && !t.trim().isEmpty()) {
                return t.trim().toUpperCase();
            }
        }
        int dow = date.getDayOfWeek().getValue();
        return (dow == 6 || dow == 7) ? "NON_WORKDAY" : "WORKDAY";
    }

    private String sceneLabelCn(String sceneType) {
        if ("OFFICE".equals(sceneType)) return "办公楼/政务";
        if ("SCHOOL".equals(sceneType)) return "学校/寒暑假";
        if ("HOSPITAL_24H".equals(sceneType)) return "医院24小时";
        if ("NORTH_HEATING".equals(sceneType)) return "北方电采暖";
        if ("MUNICIPAL_STREETLIGHT".equals(sceneType)) return "市政路灯照明";
        return "通用综合";
    }

    private BigDecimal round6(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val) || val < 0.0) {
            return BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(val).setScale(6, RoundingMode.HALF_UP);
    }
}
