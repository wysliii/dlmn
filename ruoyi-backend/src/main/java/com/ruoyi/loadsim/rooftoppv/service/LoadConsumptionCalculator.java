package com.ruoyi.loadsim.rooftoppv.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadSimTask;
import com.ruoyi.loadsim.pvstorage.domain.HeatPumpStrategyConfig;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.pvstorage.domain.TouTariffConfig;
import com.ruoyi.loadsim.pvstorage.service.provider.BaseLoadProvider;
import com.ruoyi.loadsim.pvstorage.service.provider.HourlySeriesProvider;
import com.ruoyi.loadsim.pvstorage.service.provider.HourlySeriesProviderRegistry;
import com.ruoyi.loadsim.pvstorage.service.provider.SimulationRequestContext;
import com.ruoyi.loadsim.rooftoppv.domain.BuildingConsumptionType;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalResponse.LoadConsumptionStats;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 建筑消纳负荷计算器：
 * 对接系统 HourlySeriesProvider 8760 小时负荷序列与工作日历，
 * 自动按建筑消纳类型过滤 9:00~16:00（支持 [9, 15] 或 [9, 16] 口径）平均负荷上限。
 */
@Service
public class LoadConsumptionCalculator {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int AVG_SCALE = 4;
    private static final ObjectMapper FALLBACK_MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final HourlySeriesProviderRegistry providerRegistry;
    private final CalendarService calendarService;

    @Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired(required = false)
    private BaseLoadProvider baseLoadProvider;

    @Autowired(required = false)
    private ObjectMapper objectMapper;

    public LoadConsumptionCalculator() {
        this.providerRegistry = null;
        this.calendarService = null;
    }

    @Autowired
    public LoadConsumptionCalculator(
            HourlySeriesProviderRegistry providerRegistry,
            CalendarService calendarService) {
        this.providerRegistry = providerRegistry;
        this.calendarService = calendarService;
    }

    public static class LoadCalculationOutcome {
        private final BigDecimal limitKw;
        private final LoadConsumptionStats stats;

        public LoadCalculationOutcome(BigDecimal limitKw, LoadConsumptionStats stats) {
            this.limitKw = limitKw;
            this.stats = stats;
        }

        public BigDecimal getLimitKw() { return limitKw; }
        public LoadConsumptionStats getStats() { return stats; }
    }

    /**
     * 根据评估请求计算消纳负荷上限 (kW)
     */
    public LoadCalculationOutcome calculateLimitFromRequest(RooftopPvEvalRequest req) {
        BuildingConsumptionType type = req.getBuildingConsumptionType() != null
                ? req.getBuildingConsumptionType()
                : BuildingConsumptionType.NONE;
        if (type == BuildingConsumptionType.NONE) {
            return new LoadCalculationOutcome(null, null);
        }

        RooftopPvEvalRequest.LoadDataMode mode = req.getLoadDataMode() != null
                ? req.getLoadDataMode()
                : RooftopPvEvalRequest.LoadDataMode.MANUAL;

        int startHour = resolveStartHour(req);
        int endHour = resolveEndHour(req);
        if (startHour > endHour) {
            throw new IllegalArgumentException("消纳计算时间窗口起始小时 (" + startHour + ") 不能大于结束小时 (" + endHour + ")");
        }

        // 若未显式指定 SERIES_8760 但传入了 8760 负荷数组且未传 manualAvgLoadKw，自动按 SERIES_8760 处理
        boolean hasCustomArray = req.getHourlyLoadsKw() != null && !req.getHourlyLoadsKw().isEmpty();
        if (mode == RooftopPvEvalRequest.LoadDataMode.MANUAL && !hasCustomArray) {
            if (req.getManualAvgLoadKw() == null) {
                throw new IllegalArgumentException(
                        "开启消纳约束校核（" + type.getDisplayName() + "）且选择手动模式时，请提供 9:00~16:00 平均负荷 manualAvgLoadKw");
            }
            BigDecimal manualLimit = req.getManualAvgLoadKw().setScale(AVG_SCALE, RoundingMode.HALF_UP);
            LoadConsumptionStats stats = new LoadConsumptionStats();
            stats.setDataSourceUsed("MANUAL_INPUT");
            stats.setTimeWindowLabel(formatWindowLabel(startHour, endHour));
            stats.setStartHour(startHour);
            stats.setEndHour(endHour);
            stats.setComputedAvgLoadKw(manualLimit);
            return new LoadCalculationOutcome(manualLimit, stats);
        }

        int simYear = req.getSimYear() != null ? req.getSimYear() : 2026;
        Long projectId = (req.getProjectId() != null && req.getProjectId() > 0) ? req.getProjectId() : 1L;
        double scale = req.getLoadScaleFactor() != null ? req.getLoadScaleFactor().doubleValue() : 1.0;

        Map<LocalDate, String> calendarMap = (calendarService != null)
                ? calendarService.ensureAndGetYearCalendarMap(projectId, simYear)
                : buildFallbackYearCalendar(simYear);

        if (hasCustomArray) {
            List<Double> rawList = req.getHourlyLoadsKw();
            double[] series = new double[rawList.size()];
            for (int i = 0; i < rawList.size(); i++) {
                Double v = rawList.get(i);
                series[i] = (v != null ? v : 0.0) * scale;
            }
            List<LocalDateTime> slots = buildTimeSlotsForSeries(simYear, series.length, req.getTimestamps());
            return calculateFromHourlySeries(
                    type, series, slots, calendarMap, req.getDayTypes(), startHour, endHour, "CUSTOM_8760_ARRAY");
        }

        if (providerRegistry == null) {
            throw new IllegalStateException("系统 HourlySeriesProviderRegistry 未装配，请直接传入 hourlyLoadsKw 或 manualAvgLoadKw");
        }

        List<LocalDateTime> slots = buildStandard8760Slots(simYear);
        PvStorageSimulationRequest simReq = new PvStorageSimulationRequest();
        simReq.setProjectId(projectId);
        simReq.setSimYear(simYear);

        String sourceMode = (req.getHourlySeriesSource() != null && !req.getHourlySeriesSource().trim().isEmpty())
                ? req.getHourlySeriesSource().trim()
                : "EXISTING_SERVICE";
        PvStorageSimulationRequest.SourceConfig baseCfg = new PvStorageSimulationRequest.SourceConfig(sourceMode);
        baseCfg.setSimTaskId(req.getSimTaskId());
        baseCfg.setScaleFactor(scale);

        Map<String, Object> pvStorageCfg = (moduleConfigService != null)
                ? moduleConfigService.getSavedConfigMap(projectId, "PV_STORAGE")
                : Collections.emptyMap();
        Map<String, Object> pvForm = extractMap(pvStorageCfg, "form");
        if ("EXISTING_SERVICE".equalsIgnoreCase(sourceMode) && baseLoadProvider != null) {
            boolean hasTaskOrDataset = baseLoadProvider.resolveTask(projectId, simYear, req.getSimTaskId()) != null
                    || baseLoadProvider.isReady(projectId);
            if (!hasTaskOrDataset) {
                PvStorageSimulationRequest.SourceConfig savedBase = resolveSavedSourceConfig(pvForm, pvStorageCfg, "baseLoadSource");
                if (savedBase != null && "FILE_UPLOAD".equalsIgnoreCase(savedBase.getSourceMode())
                        && savedBase.getCustomSeries() != null && !savedBase.getCustomSeries().isEmpty()) {
                    baseCfg = savedBase;
                    baseCfg.setScaleFactor(scale * (savedBase.getScaleFactor() != null ? savedBase.getScaleFactor() : 1.0));
                }
            }
        }
        simReq.setBaseLoadSource(baseCfg);
        HeatPumpStrategyConfig hpStrategy = resolveSavedHeatPumpConfig(pvStorageCfg, pvForm);

        boolean includeHp = Boolean.TRUE.equals(req.getIncludeHeatPumpLoad());
        boolean includeOther = Boolean.TRUE.equals(req.getIncludeOtherLoad());
        String hpTag = "";
        String otherTag = "";

        if (!includeHp) {
            simReq.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("PENDING_ZERO"));
        } else {
            PvStorageSimulationRequest.SourceConfig hpCfg = resolveSavedSourceConfig(pvForm, pvStorageCfg, "heatPumpSource");
            if (hpCfg == null) {
                hpCfg = new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY");
                hpCfg.setScaleFactor(scale);
            } else if (hpCfg.getSourceMode() == null || hpCfg.getSourceMode().trim().isEmpty()) {
                hpCfg.setSourceMode("BUILTIN_STRATEGY");
            }
            simReq.setHeatPumpSource(hpCfg);
            hpTag = "+HEAT_PUMP(" + hpCfg.getSourceMode() + ")";
        }

        if (includeOther) {
            List<PvStorageSimulationRequest.ExtLoadSource> extSources = resolveSavedOtherSources(pvForm, pvStorageCfg);
            simReq.setOtherLoadSources(extSources);
            long activeCount = extSources.stream()
                    .filter(s -> s != null && !Boolean.FALSE.equals(s.getEnabled())
                            && !"PENDING_ZERO".equalsIgnoreCase(s.getSourceMode()))
                    .count();
            otherTag = activeCount > 0 ? "+OTHER(" + activeCount + "项)" : "+OTHER(未配置扩展负荷)";
        }

        SimulationRequestContext ctx = new SimulationRequestContext(
                simReq,
                projectId,
                simYear,
                slots,
                calendarMap,
                TouTariffConfig.createDefault(),
                hpStrategy
        );

        double[] totalLoad = providerRegistry.resolveBaseLoad(ctx);
        if (includeHp) {
            double[] hp = providerRegistry.resolveHeatPumpLoad(ctx);
            addSeriesInPlace(totalLoad, hp);
        }
        if (includeOther) {
            double[] other = providerRegistry.resolveOtherLoad(ctx);
            addSeriesInPlace(totalLoad, other);
        }

        String baseTag = resolveBaseSourceLabel(sourceMode, projectId, simYear, req.getSimTaskId());
        String usedSource = "PROVIDER(" + baseTag + hpTag + otherTag + ")";

        return calculateFromHourlySeries(
                type, totalLoad, slots, calendarMap, req.getDayTypes(), startHour, endHour, usedSource);
    }

    private String resolveBaseSourceLabel(String sourceMode, Long projectId, int simYear, Long requestedTaskId) {
        if ("EXISTING_SERVICE".equalsIgnoreCase(sourceMode)) {
            if (baseLoadProvider != null) {
                LoadSimTask resolvedTask = baseLoadProvider.resolveTask(projectId, simYear, requestedTaskId);
                if (resolvedTask != null) {
                    return "EXISTING_SERVICE#task" + resolvedTask.getTaskId()
                            + (resolvedTask.getSimYear() != null ? "(" + resolvedTask.getSimYear() + ")" : "");
                }
                if (baseLoadProvider.isReady(projectId)) {
                    return "CATEGORIZED_ELECTRIC_DATASET";
                }
                return "BUILTIN_FALLBACK";
            }
            return "EXISTING_SERVICE";
        }
        return sourceMode;
    }

    private HeatPumpStrategyConfig resolveSavedHeatPumpConfig(Map<String, Object> pvStorageCfg, Map<String, Object> pvForm) {
        Object raw = pvStorageCfg.get("hpConfig");
        if (raw == null) {
            raw = pvStorageCfg.get("heatPumpConfig");
        }
        if (raw == null) {
            raw = pvForm.get("heatPumpConfig");
        }
        if (raw != null) {
            HeatPumpStrategyConfig parsed = convertSafe(raw, HeatPumpStrategyConfig.class);
            if (parsed != null && parsed.getPeriods() != null && !parsed.getPeriods().isEmpty()) {
                return parsed;
            }
        }
        return HeatPumpStrategyConfig.createDefault();
    }

    private PvStorageSimulationRequest.SourceConfig resolveSavedSourceConfig(
            Map<String, Object> pvForm, Map<String, Object> pvStorageCfg, String key) {
        Object raw = pvForm.get(key);
        if (raw == null) {
            raw = pvStorageCfg.get(key);
        }
        return raw != null ? convertSafe(raw, PvStorageSimulationRequest.SourceConfig.class) : null;
    }

    private List<PvStorageSimulationRequest.ExtLoadSource> resolveSavedOtherSources(
            Map<String, Object> pvForm, Map<String, Object> pvStorageCfg) {
        Object raw = pvForm.get("otherLoadSources");
        if (raw == null) {
            raw = pvStorageCfg.get("otherLoadSources");
        }
        if (!(raw instanceof List)) {
            return Collections.emptyList();
        }
        List<?> rawList = (List<?>) raw;
        List<PvStorageSimulationRequest.ExtLoadSource> out = new ArrayList<>(rawList.size());
        for (Object item : rawList) {
            PvStorageSimulationRequest.ExtLoadSource ext = convertSafe(item, PvStorageSimulationRequest.ExtLoadSource.class);
            if (ext != null) {
                out.add(ext);
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractMap(Map<String, Object> source, String key) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyMap();
        }
        Object nested = source.get(key);
        return (nested instanceof Map) ? (Map<String, Object>) nested : Collections.emptyMap();
    }

    private <T> T convertSafe(Object raw, Class<T> targetClass) {
        if (raw == null) {
            return null;
        }
        try {
            ObjectMapper mapper = objectMapper != null ? objectMapper : FALLBACK_MAPPER;
            return mapper.convertValue(raw, targetClass);
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * 直接对接任意 HourlySeriesProvider 实现，计算指定建筑消纳类型的 9:00~16:00 平均负荷上限 (kW)
     */
    public LoadCalculationOutcome calculateFromProvider(
            HourlySeriesProvider provider,
            SimulationRequestContext context,
            BuildingConsumptionType type,
            int startHour,
            int endHour) {
        if (type == null || type == BuildingConsumptionType.NONE) {
            return new LoadCalculationOutcome(null, null);
        }
        if (provider == null || context == null) {
            throw new IllegalArgumentException("HourlySeriesProvider 与 SimulationRequestContext 不能为空");
        }
        double[] series = provider.resolveHourlySeries(context);
        return calculateFromHourlySeries(
                type,
                series,
                context.getTimeSlots(),
                context.getCalendarMap(),
                null,
                startHour,
                endHour,
                "PROVIDER:" + provider.getCategory() + "(" + provider.getSourceMode() + ")"
        );
    }

    /**
     * 基于 8760 小时负荷数组与日历标记自动过滤计算 9:00~16:00 平均负荷
     *
     * @param type           建筑消纳类型
     * @param hourlyLoadKw   逐时负荷数组 (kW)
     * @param timeSlots      与负荷数组一一对应的时间戳列表（可为空，按默认年份顺序生成）
     * @param calendarMap    日期 -> 日历类型映射 (WORKDAY / NON_WORKDAY / VACATION)
     * @param dayTypes       可选显式日历标记列表（支持 8760 逐时长度或 365/366 按日长度）
     * @param startHour      每日窗口起始小时（含，默认 9）
     * @param endHour        每日窗口结束小时（含，支持 15 或 16）
     * @param dataSourceUsed 数据源标识说明
     */
    public LoadCalculationOutcome calculateFromHourlySeries(
            BuildingConsumptionType type,
            double[] hourlyLoadKw,
            List<LocalDateTime> timeSlots,
            Map<LocalDate, String> calendarMap,
            List<String> dayTypes,
            int startHour,
            int endHour,
            String dataSourceUsed) {

        if (type == null || type == BuildingConsumptionType.NONE) {
            return new LoadCalculationOutcome(null, null);
        }
        if (hourlyLoadKw == null || hourlyLoadKw.length == 0) {
            throw new IllegalArgumentException("8760 负荷序列不能为空");
        }
        if (startHour < 0 || endHour > 23 || startHour > endHour) {
            throw new IllegalArgumentException("消纳时间窗口非法: [" + startHour + ", " + endHour + "]");
        }

        List<LocalDateTime> effectiveSlots = (timeSlots != null && timeSlots.size() == hourlyLoadKw.length)
                ? timeSlots
                : buildTimeSlotsForSeries(2026, hourlyLoadKw.length, null);

        BigDecimal targetSum = BigDecimal.ZERO;
        int targetCount = 0;

        BigDecimal workdaySum = BigDecimal.ZERO;
        int workdayCount = 0;

        BigDecimal allDaysSum = BigDecimal.ZERO;
        int allDaysCount = 0;

        Double minVal = null;
        Double maxVal = null;

        Set<LocalDate> matchedDays = new HashSet<>();
        Map<LocalDate, String> seenDatesType = new LinkedHashMap<>();

        for (int i = 0; i < hourlyLoadKw.length; i++) {
            double val = hourlyLoadKw[i];
            if (Double.isNaN(val) || Double.isInfinite(val)) {
                continue;
            }
            LocalDateTime dt = effectiveSlots.get(i);
            LocalDate date = dt.toLocalDate();
            int hour = dt.getHour();

            String dayType = resolveDayType(i, date, hourlyLoadKw.length, dayTypes, calendarMap);
            seenDatesType.putIfAbsent(date, dayType);

            if (hour < startHour || hour > endHour) {
                continue;
            }

            BigDecimal bdVal = BigDecimal.valueOf(val);
            allDaysSum = allDaysSum.add(bdVal);
            allDaysCount++;

            boolean isWorkday = "WORKDAY".equalsIgnoreCase(dayType);
            if (isWorkday) {
                workdaySum = workdaySum.add(bdVal);
                workdayCount++;
            }

            boolean includeForTarget;
            if (type == BuildingConsumptionType.GOV_HOSPITAL) {
                includeForTarget = isWorkday;
            } else {
                // SCHOOL_WITH_VACATION: 含寒暑假与非工作日在内的全口径日期
                includeForTarget = !"EXCLUDED".equalsIgnoreCase(dayType);
            }

            if (includeForTarget) {
                targetSum = targetSum.add(bdVal);
                targetCount++;
                matchedDays.add(date);
                minVal = (minVal == null) ? val : Math.min(minVal, val);
                maxVal = (maxVal == null) ? val : Math.max(maxVal, val);
            }
        }

        if (targetCount == 0) {
            throw new IllegalArgumentException(
                    "在消纳类型 [" + type.getDisplayName() + "] 与时间窗口 " + formatWindowLabel(startHour, endHour)
                            + " 下未匹配到有效负荷小时数据，请检查日历类型或负荷序列！");
        }

        int workdayDays = 0;
        int nonWorkdayDays = 0;
        int vacationDays = 0;
        for (String dt : seenDatesType.values()) {
            if ("WORKDAY".equalsIgnoreCase(dt)) {
                workdayDays++;
            } else if ("VACATION".equalsIgnoreCase(dt)) {
                vacationDays++;
            } else {
                nonWorkdayDays++;
            }
        }

        BigDecimal computedAvg = targetSum.divide(BigDecimal.valueOf(targetCount), AVG_SCALE, RoundingMode.HALF_UP);
        BigDecimal workdayAvg = workdayCount > 0
                ? workdaySum.divide(BigDecimal.valueOf(workdayCount), AVG_SCALE, RoundingMode.HALF_UP)
                : null;
        BigDecimal allDaysAvg = allDaysCount > 0
                ? allDaysSum.divide(BigDecimal.valueOf(allDaysCount), AVG_SCALE, RoundingMode.HALF_UP)
                : null;

        LoadConsumptionStats stats = new LoadConsumptionStats();
        stats.setDataSourceUsed(dataSourceUsed);
        stats.setTimeWindowLabel(formatWindowLabel(startHour, endHour));
        stats.setStartHour(startHour);
        stats.setEndHour(endHour);
        stats.setTotalSeriesHours(hourlyLoadKw.length);
        stats.setMatchedDayCount(matchedDays.size());
        stats.setMatchedSampleHours(targetCount);
        stats.setWorkdayDays(workdayDays);
        stats.setNonWorkdayDays(nonWorkdayDays);
        stats.setVacationDays(vacationDays);
        stats.setComputedAvgLoadKw(computedAvg);
        stats.setWorkdayWindowAvgLoadKw(workdayAvg);
        stats.setAllDaysWindowAvgLoadKw(allDaysAvg);
        stats.setMinWindowLoadKw(minVal != null ? BigDecimal.valueOf(minVal).setScale(AVG_SCALE, RoundingMode.HALF_UP) : null);
        stats.setMaxWindowLoadKw(maxVal != null ? BigDecimal.valueOf(maxVal).setScale(AVG_SCALE, RoundingMode.HALF_UP) : null);

        return new LoadCalculationOutcome(computedAvg, stats);
    }

    private int resolveStartHour(RooftopPvEvalRequest req) {
        if (req.getWindowStartHour() != null) {
            return req.getWindowStartHour();
        }
        return req.getTimeWindowMode() != null ? req.getTimeWindowMode().getDefaultStartHour() : 9;
    }

    private int resolveEndHour(RooftopPvEvalRequest req) {
        if (req.getWindowEndHour() != null) {
            return req.getWindowEndHour();
        }
        return req.getTimeWindowMode() != null ? req.getTimeWindowMode().getDefaultEndHour() : 15;
    }

    private String formatWindowLabel(int startHour, int endHour) {
        return String.format("%02d:00~%02d:00 [%d, %d] (%d点/日)",
                startHour, endHour == 15 ? 16 : endHour, startHour, endHour, endHour - startHour + 1);
    }

    private String resolveDayType(
            int hourIndex,
            LocalDate date,
            int totalHours,
            List<String> dayTypes,
            Map<LocalDate, String> calendarMap) {
        if (dayTypes != null && !dayTypes.isEmpty()) {
            if (dayTypes.size() == totalHours) {
                String val = dayTypes.get(hourIndex);
                if (val != null && !val.trim().isEmpty()) {
                    return val.trim().toUpperCase();
                }
            } else {
                int dayIdx = hourIndex / 24;
                if (dayIdx >= 0 && dayIdx < dayTypes.size()) {
                    String val = dayTypes.get(dayIdx);
                    if (val != null && !val.trim().isEmpty()) {
                        return val.trim().toUpperCase();
                    }
                }
            }
        }
        if (calendarMap != null && calendarMap.containsKey(date)) {
            return calendarMap.get(date);
        }
        int dow = date.getDayOfWeek().getValue();
        return (dow >= 1 && dow <= 5) ? "WORKDAY" : "NON_WORKDAY";
    }

    private List<LocalDateTime> buildStandard8760Slots(int simYear) {
        List<LocalDateTime> slots = new ArrayList<>(8760);
        LocalDate d = LocalDate.of(simYear, 1, 1);
        LocalDate end = LocalDate.of(simYear, 12, 31);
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

    private List<LocalDateTime> buildTimeSlotsForSeries(int simYear, int length, List<String> rawTimestamps) {
        if (rawTimestamps != null && rawTimestamps.size() == length) {
            List<LocalDateTime> parsed = new ArrayList<>(length);
            boolean allOk = true;
            for (String s : rawTimestamps) {
                LocalDateTime dt = tryParseDateTime(s);
                if (dt == null) {
                    allOk = false;
                    break;
                }
                parsed.add(dt);
            }
            if (allOk) {
                return parsed;
            }
        }
        if (length == 8760) {
            return buildStandard8760Slots(simYear);
        }
        List<LocalDateTime> slots = new ArrayList<>(length);
        LocalDateTime start = LocalDateTime.of(simYear, 1, 1, 0, 0);
        for (int i = 0; i < length; i++) {
            slots.add(start.plusHours(i));
        }
        return slots;
    }

    private LocalDateTime tryParseDateTime(String s) {
        if (s == null || s.trim().isEmpty()) {
            return null;
        }
        String t = s.trim();
        try {
            if (t.length() == 16) {
                t = t + ":00";
            }
            if (t.contains("T")) {
                return LocalDateTime.parse(t);
            }
            return LocalDateTime.parse(t, TS_FMT);
        } catch (Exception e) {
            return null;
        }
    }

    private Map<LocalDate, String> buildFallbackYearCalendar(int simYear) {
        Map<LocalDate, String> map = new HashMap<>(400);
        LocalDate d = LocalDate.of(simYear, 1, 1);
        LocalDate end = LocalDate.of(simYear, 12, 31);
        while (!d.isAfter(end)) {
            int dow = d.getDayOfWeek().getValue();
            map.put(d, (dow >= 1 && dow <= 5) ? "WORKDAY" : "NON_WORKDAY");
            d = d.plusDays(1);
        }
        return map;
    }

    private void addSeriesInPlace(double[] target, double[] addition) {
        if (addition == null) {
            return;
        }
        int len = Math.min(target.length, addition.length);
        for (int i = 0; i < len; i++) {
            target[i] += addition[i];
        }
    }
}
