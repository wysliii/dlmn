package com.ruoyi.loadsim.pvstorage.service.provider;

import com.ruoyi.loadsim.pvstorage.domain.HeatPumpStrategyConfig;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.pvstorage.domain.TouTariffConfig;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 8760 / 样本日仿真请求上下文
 */
public class SimulationRequestContext {
    private static final Pattern YMD_HMS_PATTERN = Pattern.compile(
            "^(\\d{4})[-/年](\\d{1,2})[-/月](\\d{1,2})(?:日\\s*|\\s+)(\\d{1,2})(?:[:时](\\d{1,2})(?:[:分](\\d{1,2})秒?)?)?$");
    private static final Pattern MDY_HMS_PATTERN = Pattern.compile(
            "^(\\d{1,2})[-/](\\d{1,2})[-/](\\d{2,4})\\s+(\\d{1,2})(?::(\\d{1,2})(?::(\\d{1,2}))?)?$");
    private static final Pattern MD_HMS_PATTERN = Pattern.compile(
            "^(\\d{1,2})[-/](\\d{1,2})\\s+(\\d{1,2})(?::(\\d{1,2})(?::(\\d{1,2}))?)?$");
    private static final Pattern MD_CN_HMS_PATTERN = Pattern.compile(
            "^(\\d{1,2})月(\\d{1,2})日\\s*(\\d{1,2})(?:[:时](?:(\\d{1,2})(?:[:分](\\d{1,2})秒?)?)?)?$");
    private static final Pattern HOUR_ONLY_PATTERN = Pattern.compile(
            "^(\\d{1,2})(?::(\\d{1,2})(?::(\\d{1,2}))?|时(?:(\\d{1,2})分?)?)$");
    private final PvStorageSimulationRequest request;
    private final Long projectId;
    private final int simYear;
    private final List<LocalDateTime> timeSlots;
    private final Map<LocalDate, String> calendarMap;
    private final TouTariffConfig tariffConfig;
    private final HeatPumpStrategyConfig heatPumpConfig;
    private Double resolvedPvBaseCapRef;

    public SimulationRequestContext(
            PvStorageSimulationRequest request,
            Long projectId,
            int simYear,
            List<LocalDateTime> timeSlots,
            Map<LocalDate, String> calendarMap,
            TouTariffConfig tariffConfig,
            HeatPumpStrategyConfig heatPumpConfig) {
        this.request = request;
        this.projectId = projectId;
        this.simYear = simYear;
        this.timeSlots = timeSlots;
        this.calendarMap = calendarMap;
        this.tariffConfig = tariffConfig;
        this.heatPumpConfig = heatPumpConfig;
    }

    public PvStorageSimulationRequest getRequest() { return request; }
    public Long getProjectId() { return projectId; }
    public int getSimYear() { return simYear; }
    public List<LocalDateTime> getTimeSlots() { return timeSlots; }
    public int getLength() { return timeSlots != null ? timeSlots.size() : 0; }
    public Map<LocalDate, String> getCalendarMap() { return calendarMap; }
    public TouTariffConfig getTariffConfig() { return tariffConfig; }
    public HeatPumpStrategyConfig getHeatPumpConfig() { return heatPumpConfig; }
    public Double getResolvedPvBaseCapRef() { return resolvedPvBaseCapRef; }
    public void setResolvedPvBaseCapRef(Double resolvedPvBaseCapRef) { this.resolvedPvBaseCapRef = resolvedPvBaseCapRef; }

    public boolean isWorkday(LocalDate date) {
        if (date == null) {
            return true;
        }
        String dayType = calendarMap != null ? calendarMap.get(date) : null;
        if (dayType != null) {
            return "WORKDAY".equalsIgnoreCase(dayType);
        }
        int dow = date.getDayOfWeek().getValue();
        return dow >= 1 && dow <= 5;
    }

    /**
     * 优先按「月/日 时:00」精确匹配对齐时序序列；若无时间戳或不可解析，回退至位置对齐 {@link #alignSeries}。
     */
    public static double[] alignSeriesByTimestamps(
            List<Double> raw,
            List<String> rawTimestamps,
            List<LocalDateTime> targetSlots,
            double scale) {
        if (targetSlots == null || targetSlots.isEmpty()) {
            return new double[0];
        }
        int targetLen = targetSlots.size();
        if (raw == null || raw.isEmpty()) {
            return new double[targetLen];
        }
        if (rawTimestamps != null && rawTimestamps.size() == raw.size()) {
            int rawSize = raw.size();
            int[] keys = new int[rawSize];
            int validCount = 0;
            boolean hasHour0 = false;
            boolean hasHour24 = false;
            for (int i = 0; i < rawSize; i++) {
                Integer k = parseMonthDayHourKey(rawTimestamps.get(i));
                if (k != null) {
                    keys[i] = k;
                    validCount++;
                    int h = k % 100;
                    if (h == 0) {
                        hasHour0 = true;
                    } else if (h == 24) {
                        hasHour24 = true;
                    }
                } else {
                    keys[i] = -1;
                }
            }
            if (hasHour24 && !hasHour0) {
                for (int i = 0; i < rawSize; i++) {
                    if (keys[i] >= 0 && (keys[i] % 100) >= 1) {
                        keys[i] = keys[i] - 1;
                    }
                }
            }

            boolean matchByMonthDayHour = validCount >= 8700;
            if (!matchByMonthDayHour && validCount > 0 && targetLen < 8700) {
                Map<Integer, Boolean> keySet = new HashMap<>(validCount * 2);
                for (int i = 0; i < rawSize; i++) {
                    if (keys[i] >= 0) {
                        keySet.put(keys[i], Boolean.TRUE);
                    }
                }
                for (LocalDateTime dt : targetSlots) {
                    if (dt != null) {
                        int targetKey = dt.getMonthValue() * 10000 + dt.getDayOfMonth() * 100 + dt.getHour();
                        if (keySet.containsKey(targetKey)) {
                            matchByMonthDayHour = true;
                            break;
                        }
                    }
                }
            }

            if (matchByMonthDayHour) {
                Map<Integer, Double> valueMap = new HashMap<>(validCount * 2);
                for (int i = 0; i < rawSize; i++) {
                    if (keys[i] >= 0) {
                        Double v = raw.get(i);
                        double scaled = (v != null && Double.isFinite(v)) ? v * scale : 0.0;
                        valueMap.putIfAbsent(keys[i], scaled);
                    }
                }
                double[] out = new double[targetLen];
                for (int t = 0; t < targetLen; t++) {
                    LocalDateTime dt = targetSlots.get(t);
                    if (dt != null) {
                        int targetKey = dt.getMonthValue() * 10000 + dt.getDayOfMonth() * 100 + dt.getHour();
                        out[t] = valueMap.getOrDefault(targetKey, 0.0);
                    }
                }
                return out;
            }

            if (rawSize == 24 && targetLen == 8760) {
                int[] hours = new int[24];
                boolean hour0 = false;
                boolean hour24 = false;
                boolean allHoursValid = true;
                for (int i = 0; i < 24; i++) {
                    Integer h = keys[i] >= 0 ? Integer.valueOf(keys[i] % 100) : parseHourOnly(rawTimestamps.get(i));
                    if (h == null) {
                        allHoursValid = false;
                        break;
                    }
                    hours[i] = h;
                    if (h == 0) {
                        hour0 = true;
                    } else if (h == 24) {
                        hour24 = true;
                    }
                }
                if (allHoursValid) {
                    if (hour24 && !hour0) {
                        for (int i = 0; i < 24; i++) {
                            if (hours[i] >= 1) {
                                hours[i]--;
                            }
                        }
                    }
                    double[] byHour = new double[24];
                    boolean[] seen = new boolean[24];
                    int covered = 0;
                    for (int i = 0; i < 24; i++) {
                        int h = hours[i];
                        if (h >= 0 && h < 24 && !seen[h]) {
                            seen[h] = true;
                            covered++;
                            Double v = raw.get(i);
                            byHour[h] = (v != null && Double.isFinite(v)) ? v * scale : 0.0;
                        }
                    }
                    if (covered == 24) {
                        double[] out = new double[targetLen];
                        for (int t = 0; t < targetLen; t++) {
                            LocalDateTime dt = targetSlots.get(t);
                            int h = dt != null ? dt.getHour() : (t % 24);
                            out[t] = byHour[h];
                        }
                        return out;
                    }
                }
            }
        }
        return alignSeries(raw, targetLen, scale);
    }

    /**
     * 解析时间戳中的 (月, 日, 时) 并编码为 month * 10000 + day * 100 + hour；无法解析返回 null。
     */
    public static Integer parseMonthDayHourKey(String ts) {
        if (ts == null) {
            return null;
        }
        String clean = ts.trim();
        if (clean.isEmpty()) {
            return null;
        }
        clean = clean.replace('T', ' ').replaceAll("\\s+", " ").replaceFirst("\\.\\d+$", "");

        Matcher m = YMD_HMS_PATTERN.matcher(clean);
        if (m.matches()) {
            return encodeMdh(parseIntSafe(m.group(2)), parseIntSafe(m.group(3)), parseIntSafe(m.group(4)));
        }
        m = MDY_HMS_PATTERN.matcher(clean);
        if (m.matches()) {
            int p1 = parseIntSafe(m.group(1));
            int p2 = parseIntSafe(m.group(2));
            int p3 = parseIntSafe(m.group(3));
            if (p1 <= 12 && (p3 >= 20 || p3 >= 1000)) {
                return encodeMdh(p1, p2, parseIntSafe(m.group(4)));
            }
        }
        m = MD_HMS_PATTERN.matcher(clean);
        if (m.matches()) {
            return encodeMdh(parseIntSafe(m.group(1)), parseIntSafe(m.group(2)), parseIntSafe(m.group(3)));
        }
        m = MD_CN_HMS_PATTERN.matcher(clean);
        if (m.matches()) {
            return encodeMdh(parseIntSafe(m.group(1)), parseIntSafe(m.group(2)), parseIntSafe(m.group(3)));
        }
        return null;
    }

    private static Integer parseHourOnly(String ts) {
        if (ts == null) {
            return null;
        }
        String clean = ts.trim();
        if (clean.isEmpty()) {
            return null;
        }
        Matcher m = HOUR_ONLY_PATTERN.matcher(clean);
        if (m.matches()) {
            int h = parseIntSafe(m.group(1));
            return (h >= 0 && h <= 24) ? h : null;
        }
        return null;
    }

    private static Integer encodeMdh(int month, int day, int hour) {
        if (month < 1 || month > 12 || day < 1 || day > 31 || hour < 0 || hour > 24) {
            return null;
        }
        return month * 10000 + day * 100 + hour;
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static double[] alignSeries(List<Double> raw, int targetLen, double scale) {
        double[] out = new double[targetLen];
        if (raw == null || raw.isEmpty() || targetLen <= 0) {
            return out;
        }
        int rawSize = raw.size();
        if (rawSize >= targetLen) {
            for (int i = 0; i < targetLen; i++) {
                Double v = raw.get(i);
                out[i] = v != null ? v * scale : 0.0;
            }
            return out;
        }
        // 当目标为 8760 全年序列，而上传的是 24 点单日典型曲线（或 24 的整倍数样本日）时，自动按日循环平铺，避免后 364 天全被置 0
        if (targetLen == 8760 && rawSize > 0 && rawSize % 24 == 0) {
            for (int i = 0; i < targetLen; i++) {
                Double v = raw.get(i % rawSize);
                out[i] = v != null ? v * scale : 0.0;
            }
            return out;
        }
        int copyLen = Math.min(rawSize, targetLen);
        for (int i = 0; i < copyLen; i++) {
            Double v = raw.get(i);
            out[i] = v != null ? v * scale : 0.0;
        }
        return out;
    }
}
