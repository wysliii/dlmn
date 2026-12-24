package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.dto.TimeSeriesValidationResult;
import com.ruoyi.license.ExcelWatermarkHelper;
import com.ruoyi.loadsim.algorithm.ColdStartLoadProfileBuilder;
import com.ruoyi.loadsim.algorithm.HistoricalMonthlyTargetResolver;
import com.ruoyi.loadsim.algorithm.MonthlyEnergyCalibrator;
import com.ruoyi.loadsim.algorithm.TimeSeriesSimulationEngine;
import com.ruoyi.loadsim.domain.*;
import com.ruoyi.loadsim.mapper.LoadImportBatchMapper;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.mapper.LoadSimTaskMapper;
import com.ruoyi.loadsim.mapper.LoadSimulated8760Mapper;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurvey;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyMapper;
import com.ruoyi.loadsim.survey.service.SurveyTemplateRegistry;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 8760 小时全年负荷模拟生成、查询、可视化统计与导出服务（支持按项目 projectId 区分）
 */
@Service
public class LoadSimulationService {

    private static final Logger log = LoggerFactory.getLogger(LoadSimulationService.class);
    private static final String MODULE_KEY_CALIBRATION = "SIM_CALIBRATION_CONFIG";

    private final TimeSeriesSimulationEngine simulationEngine;
    private final LoadAggregationService aggregationService;
    private final CalendarService calendarService;
    private final LoadProjectMapper projectMapper;
    private final LoadSimTaskMapper simTaskMapper;
    private final LoadSimulated8760Mapper simulated8760Mapper;
    private final ManualDayDataService manualDayDataService;
    private final JdbcTemplate jdbcTemplate;
    private final MonthlyEnergyCalibrator energyCalibrator = new MonthlyEnergyCalibrator();
    private final ColdStartLoadProfileBuilder coldStartBuilder = new ColdStartLoadProfileBuilder();
    private final HistoricalMonthlyTargetResolver historicalMonthlyResolver = new HistoricalMonthlyTargetResolver();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CoreRuntime coreRuntime;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LoadProjectSurveyMapper surveyMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LoadImportBatchMapper importBatchMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ObjectMapper objectMapper;

    public LoadSimulationService(
            TimeSeriesSimulationEngine simulationEngine,
            LoadAggregationService aggregationService,
            CalendarService calendarService,
            LoadProjectMapper projectMapper,
            LoadSimTaskMapper simTaskMapper,
            LoadSimulated8760Mapper simulated8760Mapper,
            ManualDayDataService manualDayDataService,
            JdbcTemplate jdbcTemplate) {
        this.simulationEngine = simulationEngine;
        this.aggregationService = aggregationService;
        this.calendarService = calendarService;
        this.projectMapper = projectMapper;
        this.simTaskMapper = simTaskMapper;
        this.simulated8760Mapper = simulated8760Mapper;
        this.manualDayDataService = manualDayDataService;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 按项目与指定日期执行单日 24 小时负荷模拟，并返回该日期的 24 条模拟负荷记录
     */
    @Transactional(rollbackFor = Exception.class)
    public List<com.ruoyi.loadsim.domain.LoadSimulated8760> simulateDay(SimulationRequestDto request, java.time.LocalDate targetDate) {
        if (targetDate == null) {
            throw new IllegalArgumentException("模拟目标日期不能为空！");
        }
        if (targetDate.getYear() < 1970 || targetDate.getYear() > 2100) {
            throw new IllegalArgumentException("模拟年份超出有效范围 (1970~2100)：" + targetDate.getYear());
        }
        if (request == null) {
            request = new SimulationRequestDto();
        }
        if (request.getProjectId() != null && request.getProjectId() <= 0) {
            throw new IllegalArgumentException("项目ID必须大于0！");
        }
        Long projectId = request.getProjectId() != null ? request.getProjectId() : 1L;
        request.setProjectId(projectId);
        request.setSimYear(targetDate.getYear());
        if (targetDate.getMonthValue() == 2 && targetDate.getDayOfMonth() == 29) {
            request.setStrict8760(false);
        }
        if (request.getTaskName() == null || request.getTaskName().trim().isEmpty()) {
            LoadProject proj = projectMapper.selectById(projectId);
            String projPrefix = proj != null ? (proj.getProjectName() + " - ") : "";
            request.setTaskName(projPrefix + targetDate + " 按日负荷模拟");
        }
        com.ruoyi.loadsim.domain.LoadSimTask task = generate8760Simulation(request);
        com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.ruoyi.loadsim.domain.LoadSimulated8760> wrapper =
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<>();
        wrapper.eq(com.ruoyi.loadsim.domain.LoadSimulated8760::getSimTaskId, task.getTaskId())
               .eq(com.ruoyi.loadsim.domain.LoadSimulated8760::getDataDate, targetDate)
               .orderByAsc(com.ruoyi.loadsim.domain.LoadSimulated8760::getHourOfYear);
        return simulated8760Mapper.selectList(wrapper);
    }

    /**
     * 按项目与指定月份执行整月负荷模拟，并返回该月份的所有小时模拟负荷记录
     */
    @Transactional(rollbackFor = Exception.class)
    public List<com.ruoyi.loadsim.domain.LoadSimulated8760> simulateMonth(SimulationRequestDto request, java.time.YearMonth month) {
        if (month == null) {
            throw new IllegalArgumentException("模拟目标月份不能为空！");
        }
        if (month.getYear() < 1970 || month.getYear() > 2100) {
            throw new IllegalArgumentException("模拟年份超出有效范围 (1970~2100)：" + month.getYear());
        }
        if (request == null) {
            request = new SimulationRequestDto();
        }
        if (request.getProjectId() != null && request.getProjectId() <= 0) {
            throw new IllegalArgumentException("项目ID必须大于0！");
        }
        Long projectId = request.getProjectId() != null ? request.getProjectId() : 1L;
        request.setProjectId(projectId);
        request.setSimYear(month.getYear());
        if (month.isLeapYear() && month.getMonthValue() == 2) {
            request.setStrict8760(false);
        }
        if (request.getTaskName() == null || request.getTaskName().trim().isEmpty()) {
            LoadProject proj = projectMapper.selectById(projectId);
            String projPrefix = proj != null ? (proj.getProjectName() + " - ") : "";
            request.setTaskName(projPrefix + month + " 按月负荷模拟");
        }
        com.ruoyi.loadsim.domain.LoadSimTask task = generate8760Simulation(request);
        com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.ruoyi.loadsim.domain.LoadSimulated8760> wrapper =
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<>();
        wrapper.eq(com.ruoyi.loadsim.domain.LoadSimulated8760::getSimTaskId, task.getTaskId())
               .eq(com.ruoyi.loadsim.domain.LoadSimulated8760::getMonthNum, month.getMonthValue())
               .orderByAsc(com.ruoyi.loadsim.domain.LoadSimulated8760::getHourOfYear);
        return simulated8760Mapper.selectList(wrapper);
    }

    /**
     * 按项目执行全年 8760 小时负荷模拟并批量写入单表 load_simulated_8760
     */
    @Transactional(rollbackFor = Exception.class)
    public LoadSimTask generate8760Simulation(SimulationRequestDto request) {
        return (LoadSimTask) generate8760Internal(request).get("task");
    }

    /**
     * 按项目执行全年 8760 小时负荷模拟，并返回任务主记录与校准前后对比摘要
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> generate8760SimulationWithSummary(SimulationRequestDto request) {
        return generate8760Internal(request);
    }

    private Map<String, Object> generate8760Internal(SimulationRequestDto request) {
        // existing implementation unchanged

        Long projectId = request.getProjectId() != null ? request.getProjectId() : 1L;
        request.setProjectId(projectId);
        int year = request.getSimYear() != null ? request.getSimYear() : 2026;
        String alg = request.getAlgorithmCode() != null ? request.getAlgorithmCode() : "STL_FOURIER_AR";
        int k = request.getNeighborK() != null ? request.getNeighborK() : 3;
        double rho = request.getArRho() != null ? request.getArRho() : 0.55;
        double sigma = request.getNoiseSigma() != null ? request.getNoiseSigma() : 0.0;

        // 确保该项目先完成一次最新同一时刻累加
        aggregationService.aggregateProjectSameTimePoints(projectId);
        Map<LocalDate, Map<Integer, LoadAggregatedData>> knownMap = aggregationService.getKnownAggregatedMap(projectId);
        int cleanKnownDays = countCleanKnownDays(knownMap);
        boolean multiMeterCalActive = isMultiMeterCalibrationActive(request);
        boolean hasCalibration = multiMeterCalActive || hasAnyCalibrationTarget(request);
        boolean coldStartUsed = (!multiMeterCalActive && cleanKnownDays == 0);

        if (coldStartUsed && !hasCalibration) {
            throw new IllegalArgumentException(
                    "当前项目既无可用的24小时实测负荷数据，也未配置分月电量或典型日单日用电量。请先导入24小时负荷表，或在【分月/典型日电量校准】中填报后再生成8760！");
        }

        Map<LocalDate, String> calendarMap = new HashMap<>(calendarService.ensureAndGetYearCalendarMap(projectId, year));
        // 合并实测数据所属年份、多年度历史单月账单年份及典型日锚点所属年份的日历（支持2023/2024/2025年跨年参考2026年模拟）
        Set<Integer> extraCalYears = new HashSet<>();
        knownMap.keySet().stream().map(LocalDate::getYear).filter(y -> y != year).forEach(extraCalYears::add);
        if (request.getHistoricalMonthlyEnergies() != null) {
            request.getHistoricalMonthlyEnergies().keySet().stream()
                    .filter(y -> y != null && y >= 2000 && y <= 2100 && y != year)
                    .forEach(extraCalYears::add);
        }
        if (request.getTypicalDayEnergies() != null) {
            for (TypicalDayEnergyAnchor a : request.getTypicalDayEnergies()) {
                if (a != null) {
                    LocalDate ad = a.parseLocalDate();
                    if (ad != null && ad.getYear() != year) {
                        extraCalYears.add(ad.getYear());
                    }
                }
            }
        }
        if (request.getMeterCalibrations() != null) {
            for (MeterCalibrationConfig mc : request.getMeterCalibrations()) {
                if (mc != null) {
                    if (mc.getHistoricalMonthlyEnergies() != null) {
                        mc.getHistoricalMonthlyEnergies().keySet().stream()
                                .filter(y -> y != null && y >= 2000 && y <= 2100 && y != year)
                                .forEach(extraCalYears::add);
                    }
                    if (mc.getTypicalDayEnergies() != null) {
                        for (TypicalDayEnergyAnchor a : mc.getTypicalDayEnergies()) {
                            if (a != null) {
                                LocalDate ad = a.parseLocalDate();
                                if (ad != null && ad.getYear() != year) {
                                    extraCalYears.add(ad.getYear());
                                }
                            }
                        }
                    }
                }
            }
        }
        for (Integer ey : extraCalYears) {
            calendarMap.putAll(calendarService.ensureAndGetYearCalendarMap(projectId, ey));
        }

        LoadProject proj = projectMapper.selectById(projectId);
        if (request.getSceneType() == null || request.getSceneType().trim().isEmpty()) {
            request.setSceneType(proj != null && proj.getSceneType() != null ? proj.getSceneType() : "GENERAL");
        }
        String projPrefix = proj != null ? (proj.getProjectName() + " - ") : "";
        String effectiveAlg = multiMeterCalActive
                ? "MULTI_METER_CALIBRATION"
                : (coldStartUsed ? ColdStartLoadProfileBuilder.ALGORITHM_TEMPLATE : alg);

        // 创建任务记录
        LoadSimTask task = new LoadSimTask();
        task.setProjectId(projectId);
        String defaultName = multiMeterCalActive
                ? (projPrefix + year + "年8760小时模拟 [多表分表校准合算]")
                : (coldStartUsed
                    ? (projPrefix + year + "年8760小时模拟 [分月+典型日模板校准]")
                    : (projPrefix + year + "年8760小时模拟 [" + alg + ", K=" + k + "]"));
        task.setTaskName(request.getTaskName() != null && !request.getTaskName().trim().isEmpty()
                ? request.getTaskName().trim() : defaultName);
        task.setSimYear(year);
        task.setAlgorithmCode(effectiveAlg);
        task.setNeighborK(k);
        task.setArRho(BigDecimal.valueOf(rho));
        task.setNoiseSigma(BigDecimal.valueOf(sigma));
        task.setKnownDaysCount(0);
        task.setSimulatedDaysCount(0);
        task.setTotalHours(8760);
        task.setTotalActiveEnergy(BigDecimal.ZERO);
        task.setPeakActivePower(BigDecimal.ZERO);
        task.setCreateTime(new java.util.Date());
        task.setDelFlag("0");
        simTaskMapper.insert(task);

        Map<LocalDate, List<Double>> manualDayMap = manualDayDataService.getManualDayMap(projectId);
        List<LoadSimulated8760> rows;
        EnergyCalibrationSummaryDto calibrationSummary = null;

        if (multiMeterCalActive) {
            // 多表号独立生成并校准 8760 后按同一小时累加合成总 8760
            MultiMeterCalibratedOutcome outcome = simulateAndCalibrateMultiMetersAndMerge(
                    projectId, task.getTaskId(), request, calendarMap, manualDayMap);
            rows = outcome.mergedRows;
            calibrationSummary = outcome.mergedSummary;
            calibrationSummary.setTaskId(task.getTaskId());
        } else {
            // 单总表常规模式（先解析多年度历史单月账单并按口径合成生效月目标；无 24h 实测曲线时自动启用场景模板冷启动骨架）
            boolean strict8760 = request.getStrict8760() == null || request.getStrict8760();
            HistoricalMonthlyTargetResolver.ResolutionResult monthlyResolution = historicalMonthlyResolver.resolve(
                    year,
                    strict8760,
                    request.getSceneType(),
                    request.getHistoricalMonthlyEnergies(),
                    request.getMonthlyTargetEnergies(),
                    request.getMonthlyAggregationRule(),
                    request.getMonthlySourceYear(),
                    request.getCrossYearCalendarAdjust(),
                    request.getTypicalDayEnergies(),
                    calendarMap);
            Map<Integer, Double> effectiveMonthlyTargets = monthlyResolution.getEffectiveMonthlyTargets();

            String meterMode = request.getMultiMeterMode() != null ? request.getMultiMeterMode() : "BY_DATE_DIRECT";
            String coldStartTemplateLabel = null;
            if (coldStartUsed) {
                ColdStartLoadProfileBuilder.ColdStartResult cs = coldStartBuilder.buildSkeleton(
                        projectId,
                        task.getTaskId(),
                        year,
                        strict8760,
                        request.getSceneType(),
                        calendarMap,
                        null,
                        null,
                        effectiveMonthlyTargets,
                        request.getTypicalDayEnergies(),
                        request.getTargetAnnualEnergy());
                rows = cs.getRows();
                coldStartTemplateLabel = cs.getTemplateLabel();
            } else if ("PER_METER_INDEPENDENT".equalsIgnoreCase(meterMode)) {
                Map<String, Map<LocalDate, Map<Integer, LoadAggregatedData>>> perMeterMaps =
                        aggregationService.getPerMeterKnownMaps(projectId);
                if (perMeterMaps.size() > 1) {
                    rows = simulateMultiMetersAndMerge(task.getTaskId(), request, perMeterMaps, calendarMap);
                } else {
                    rows = simulationEngine.simulateYear8760(task.getTaskId(), request, knownMap, calendarMap);
                }
            } else {
                rows = simulationEngine.simulateYear8760(
                        task.getTaskId(), request, knownMap, calendarMap);
            }
            // 缺失日补全或同日冲突中，严格优先使用手动提供的完整日数据替代自动估算值或原始表计值
            if (!manualDayMap.isEmpty()) {
                applyManualDaysToRows(rows, manualDayMap);
            }

            // 若用户指定了分月目标用电量（含历史多年度单月）、典型日单日总用电量或年总用电量校准值，执行联合校准并生成前后对比摘要
            if (hasCalibration) {
                calibrationSummary = energyCalibrator.calibrate(
                        rows,
                        effectiveMonthlyTargets,
                        request.getTypicalDayEnergies(),
                        request.getTargetAnnualEnergy(),
                        request.getCalibrationMode(),
                        request.getFixedBaseloadKw(),
                        calendarMap,
                        request.getReconciliationStrategy());
                HistoricalMonthlyTargetResolver.enrichCalibrationSummary(calibrationSummary, monthlyResolution);
                calibrationSummary.setTaskId(task.getTaskId());
                calibrationSummary.setColdStartUsed(coldStartUsed);
                calibrationSummary.setColdStartTemplateLabel(coldStartTemplateLabel);
            }
        }

        // 使用 JDBC 批处理高速写入 8760 条记录
        batchInsert8760Rows(rows);

        // 统计全年指标并更新任务主表
        Set<LocalDate> originalDates = new HashSet<>();
        Set<LocalDate> simDates = new HashSet<>();
        BigDecimal totalEnergy = BigDecimal.ZERO;
        BigDecimal peakPower = BigDecimal.ZERO;

        for (LoadSimulated8760 r : rows) {
            if ("ORIGINAL".equals(r.getDataSourceType()) || "MANUAL".equals(r.getDataSourceType())) {
                originalDates.add(r.getDataDate());
            } else {
                simDates.add(r.getDataDate());
            }
            totalEnergy = totalEnergy.add(r.getActivePower());
            if (r.getActivePower().compareTo(peakPower) > 0) {
                peakPower = r.getActivePower();
            }
        }

        task.setKnownDaysCount(originalDates.size());
        task.setSimulatedDaysCount(simDates.size());
        task.setTotalHours(rows.size());
        task.setTotalActiveEnergy(totalEnergy.setScale(4, RoundingMode.HALF_UP));
        task.setPeakActivePower(peakPower.setScale(4, RoundingMode.HALF_UP));
        simTaskMapper.updateById(task);

        if (calibrationSummary != null && moduleConfigService != null) {
            Map<String, Object> cfgToSave = buildCalibrationConfigMap(
                    request.getMonthlyTargetEnergies(),
                    request.getHistoricalMonthlyEnergies(),
                    request.getMonthlyAggregationRule(),
                    request.getMonthlySourceYear(),
                    request.getCrossYearCalendarAdjust(),
                    request.getTypicalDayEnergies(),
                    request.getTargetAnnualEnergy(),
                    request.getCalibrationMode(),
                    request.getFixedBaseloadKw(),
                    request.getReconciliationStrategy(),
                    Boolean.TRUE.equals(request.getMultiMeterCalibrationEnabled()),
                    request.getMeterCalibrations());
            moduleConfigService.savePayload(projectId, MODULE_KEY_CALIBRATION, cfgToSave, calibrationSummary, currentUsername());
        }

        if (moduleConfigService != null) {
            syncDownstreamSimTaskReference(projectId, task);
            moduleConfigService.markModulesStale(
                    projectId,
                    Arrays.asList("PV_STORAGE", "ROOFTOP_PV"),
                    "8760 全年负荷模拟任务(#" + task.getTaskId() + ")已重新生成，建议重算光储与屋面方案");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("task", task);
        out.put("calibrationSummary", calibrationSummary);
        return out;
    }

    private boolean hasAnyCalibrationTarget(SimulationRequestDto request) {
        if (request == null) {
            return false;
        }
        if (request.getTargetAnnualEnergy() != null && request.getTargetAnnualEnergy() > 1e-6) {
            return true;
        }
        if (request.getMonthlyTargetEnergies() != null) {
            for (Double val : request.getMonthlyTargetEnergies().values()) {
                if (val != null && val > 1e-6) {
                    return true;
                }
            }
        }
        if (hasAnyHistoricalMonthlyTarget(request.getHistoricalMonthlyEnergies())) {
            return true;
        }
        if (request.getTypicalDayEnergies() != null) {
            for (TypicalDayEnergyAnchor a : request.getTypicalDayEnergies()) {
                if (a != null && a.parseLocalDate() != null && a.getDailyEnergyKwh() != null && a.getDailyEnergyKwh() > 1e-6) {
                    return true;
                }
            }
        }
        return false;
    }

    private int countCleanKnownDays(Map<LocalDate, Map<Integer, LoadAggregatedData>> knownMap) {
        if (knownMap == null || knownMap.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (Map<Integer, LoadAggregatedData> hourMap : knownMap.values()) {
            if (hourMap == null || hourMap.isEmpty()) {
                continue;
            }
            boolean excluded = hourMap.values().stream()
                    .anyMatch(c -> c != null && "ABNORMAL_EXCLUDED".equals(c.getQualityStatus()));
            if (!excluded) {
                boolean hasValidPower = hourMap.values().stream()
                        .anyMatch(c -> c != null && c.getTotalActivePower() != null);
                if (hasValidPower) {
                    count++;
                }
            }
        }
        return count;
    }

    @SuppressWarnings("unchecked")
    private void syncDownstreamSimTaskReference(Long projectId, LoadSimTask task) {
        if (moduleConfigService == null || projectId == null || task == null || task.getTaskId() == null) {
            return;
        }
        String operator = currentUsername();
        // 1. 若下游光储测算(PV_STORAGE)采用 EXISTING_SERVICE 且曾锁定旧的 simTaskId，同步指向最新生成的 8760 任务
        try {
            Map<String, Object> pvSaved = moduleConfigService.getSavedPayload(projectId, "PV_STORAGE");
            if (Boolean.TRUE.equals(pvSaved.get("exists")) && pvSaved.get("config") instanceof Map) {
                Map<String, Object> pvCfg = new LinkedHashMap<>((Map<String, Object>) pvSaved.get("config"));
                Map<String, Object> pvForm = pvCfg.get("form") instanceof Map
                        ? new LinkedHashMap<>((Map<String, Object>) pvCfg.get("form"))
                        : null;
                Map<String, Object> targetHolder = pvForm != null ? pvForm : pvCfg;
                Object baseObj = targetHolder.get("baseLoadSource");
                if (baseObj instanceof Map) {
                    Map<String, Object> baseSrc = new LinkedHashMap<>((Map<String, Object>) baseObj);
                    String srcMode = baseSrc.get("sourceMode") != null ? String.valueOf(baseSrc.get("sourceMode")) : "EXISTING_SERVICE";
                    Object pinnedTaskId = baseSrc.get("simTaskId");
                    Object formYear = targetHolder.get("simYear");
                    boolean yearMatches = (formYear == null || task.getSimYear() == null
                            || String.valueOf(task.getSimYear()).equals(String.valueOf(formYear)));
                    if ("EXISTING_SERVICE".equalsIgnoreCase(srcMode) && pinnedTaskId != null && yearMatches
                            && !String.valueOf(task.getTaskId()).equals(String.valueOf(pinnedTaskId))) {
                        baseSrc.put("simTaskId", task.getTaskId());
                        targetHolder.put("baseLoadSource", baseSrc);
                        if (pvForm != null) {
                            pvCfg.put("form", pvForm);
                            pvCfg.put("savedSimDigest", "");
                        }
                        moduleConfigService.savePayload(projectId, "PV_STORAGE", pvCfg, null, operator);
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("同步项目[{}]下游 PV_STORAGE 8760 任务引用时忽略异常: {}", projectId, ex.getMessage());
        }
        // 2. 若下游屋面光伏评估(ROOFTOP_PV)锁定了旧的 simTaskId，同步指向最新 8760 任务
        try {
            Map<String, Object> roofSaved = moduleConfigService.getSavedPayload(projectId, "ROOFTOP_PV");
            if (Boolean.TRUE.equals(roofSaved.get("exists")) && roofSaved.get("config") instanceof Map) {
                Map<String, Object> roofCfg = new LinkedHashMap<>((Map<String, Object>) roofSaved.get("config"));
                Map<String, Object> roofForm = roofCfg.get("form") instanceof Map
                        ? new LinkedHashMap<>((Map<String, Object>) roofCfg.get("form"))
                        : null;
                Map<String, Object> targetHolder = roofForm != null ? roofForm : roofCfg;
                Object pinnedTaskId = targetHolder.get("simTaskId");
                Object formYear = targetHolder.get("simYear");
                boolean yearMatches = (formYear == null || task.getSimYear() == null
                        || String.valueOf(task.getSimYear()).equals(String.valueOf(formYear)));
                if (pinnedTaskId != null && yearMatches
                        && !String.valueOf(task.getTaskId()).equals(String.valueOf(pinnedTaskId))) {
                    targetHolder.put("simTaskId", task.getTaskId());
                    if (roofForm != null) {
                        roofCfg.put("form", roofForm);
                    }
                    moduleConfigService.savePayload(projectId, "ROOFTOP_PV", roofCfg, null, operator);
                }
            }
        } catch (Exception ex) {
            log.debug("同步项目[{}]下游 ROOFTOP_PV 8760 任务引用时忽略异常: {}", projectId, ex.getMessage());
        }
    }

    /**
     * 获取当前项目的电量校准配置、最近一次校准摘要及收资表逐月电费电量（自动由万kWh换算为kWh）
     */
    public Map<String, Object> getCalibrationConfig(Long projectId) {
        return getCalibrationConfig(projectId, null);
    }

    /**
     * 获取当前项目的联合电量校准配置（分月 + 典型日）、最近一次校准摘要、收资表账单以及项目工作日历预检上下文
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> getCalibrationConfig(Long projectId, Integer simYear) {
        Long pid = projectId != null ? projectId : 1L;
        LoadProject proj = projectMapper.selectById(pid);
        int effectiveYear = (simYear != null && simYear >= 2000 && simYear <= 2100)
                ? simYear
                : (proj != null && proj.getDefaultYear() != null ? proj.getDefaultYear() : 2026);

        Map<String, Object> savedCfg = defaultCalibrationConfigMap();
        Object savedSummary = null;

        if (moduleConfigService != null) {
            Map<String, Object> payload = moduleConfigService.getSavedPayload(pid, MODULE_KEY_CALIBRATION);
            if (Boolean.TRUE.equals(payload.get("exists"))) {
                Object cfgObj = payload.get("config");
                if (cfgObj instanceof Map) {
                    Map<String, Object> rawCfg = (Map<String, Object>) cfgObj;
                    savedCfg = normalizeCalibrationConfigInput(rawCfg);
                }
                savedSummary = payload.get("result");
            }
        }

        List<Map<String, Object>> surveyMonthlyBills = extractSurveyMonthlyBills(pid);
        Map<LocalDate, Map<Integer, LoadAggregatedData>> rawKnownMap = aggregationService.getKnownAggregatedMap(pid);
        int cleanHourlyDayCount = countCleanKnownDays(rawKnownMap);
        List<Integer> rawDataYears = rawKnownMap.keySet().stream()
                .map(LocalDate::getYear)
                .distinct()
                .sorted()
                .collect(Collectors.toList());

        // 返回目标年份及前 3 年（如 2023~2026）以及所有已保存/已导入历史年份的项目工作日历映射与逐月日类型天数统计
        Set<Integer> calYearsToLoad = new TreeSet<>();
        for (int y = effectiveYear - 3; y <= effectiveYear; y++) {
            if (y >= 2000 && y <= 2100) {
                calYearsToLoad.add(y);
            }
        }
        calYearsToLoad.addAll(rawDataYears);
        collectAnchorYearsFromRawList(savedCfg.get("typicalDayEnergies"), -1, calYearsToLoad);
        collectHistoricalYearsFromRawMap(savedCfg.get("historicalMonthlyEnergies"), calYearsToLoad);
        Object savedMetersObj = savedCfg.get("meterCalibrations");
        if (savedMetersObj instanceof List) {
            for (Object mObj : (List<?>) savedMetersObj) {
                if (mObj instanceof Map) {
                    collectAnchorYearsFromRawList(((Map<?, ?>) mObj).get("typicalDayEnergies"), -1, calYearsToLoad);
                    collectHistoricalYearsFromRawMap(((Map<?, ?>) mObj).get("historicalMonthlyEnergies"), calYearsToLoad);
                }
            }
        }

        Map<String, String> calendarDayTypes = new LinkedHashMap<>();
        Map<Integer, List<Map<String, Object>>> calendarMonthDayCountsByYear = new TreeMap<>();
        List<Map<String, Object>> calendarMonthDayCounts = Collections.emptyList();
        for (Integer cy : calYearsToLoad) {
            Map<LocalDate, String> yCal = calendarService.ensureAndGetYearCalendarMap(pid, cy);
            for (Map.Entry<LocalDate, String> e : new TreeMap<>(yCal).entrySet()) {
                calendarDayTypes.put(e.getKey().toString(), e.getValue());
            }
            List<Map<String, Object>> counts = buildCalendarMonthDayCounts(cy, yCal, cy.equals(effectiveYear));
            calendarMonthDayCountsByYear.put(cy, counts);
            if (cy.equals(effectiveYear)) {
                calendarMonthDayCounts = counts;
            }
        }

        List<Map<String, Object>> knownMeters = discoverProjectMeters(pid);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("projectId", pid);
        out.put("simYear", effectiveYear);
        out.put("hasCleanHourlyData", cleanHourlyDayCount > 0);
        out.put("cleanHourlyDayCount", cleanHourlyDayCount);
        out.put("rawDataYears", rawDataYears);
        out.put("knownMeters", knownMeters);
        out.put("config", savedCfg);
        out.put("lastCalibrationSummary", savedSummary);
        out.put("surveyMonthlyBills", surveyMonthlyBills);
        out.put("calendarMonthDayCounts", calendarMonthDayCounts);
        out.put("calendarMonthDayCountsByYear", calendarMonthDayCountsByYear);
        out.put("calendarDayTypes", calendarDayTypes);
        return out;
    }

    private void collectHistoricalYearsFromRawMap(Object mapObj, Set<Integer> outYears) {
        if (!(mapObj instanceof Map)) {
            return;
        }
        for (Object key : ((Map<?, ?>) mapObj).keySet()) {
            if (key == null) continue;
            try {
                int y = Integer.parseInt(key.toString().trim());
                if (y >= 2000 && y <= 2100) {
                    outYears.add(y);
                }
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private boolean hasAnyHistoricalMonthlyTarget(Map<Integer, Map<Integer, Double>> hist) {
        if (hist == null || hist.isEmpty()) return false;
        for (Map<Integer, Double> mMap : hist.values()) {
            if (mMap == null) continue;
            for (Double v : mMap.values()) {
                if (v != null && !Double.isNaN(v) && v > 1e-6) return true;
            }
        }
        return false;
    }

    private void collectAnchorYearsFromRawList(Object listObj, int effectiveYear, Set<Integer> outYears) {
        if (!(listObj instanceof List)) {
            return;
        }
        for (Object item : (List<?>) listObj) {
            if (item instanceof Map && ((Map<?, ?>) item).get("dataDate") != null) {
                LocalDate d = TypicalDayEnergyAnchor.parseDateString(((Map<?, ?>) item).get("dataDate").toString());
                if (d != null && d.getYear() != effectiveYear && d.getYear() != effectiveYear - 1) {
                    outYears.add(d.getYear());
                }
            }
        }
    }

    /**
     * 发现当前项目已有的表计清单（来源：已导入的 24h 表计批次 + 收资表户号），供多表校准一键带入表号。
     */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> discoverProjectMeters(Long projectId) {
        Map<String, Map<String, Object>> byCode = new LinkedHashMap<>();
        Map<String, Map<LocalDate, Map<Integer, LoadAggregatedData>>> perMeterMaps =
                aggregationService.getPerMeterKnownMaps(projectId);

        Map<String, String> batchNameByCode = new HashMap<>();
        if (importBatchMapper != null) {
            List<LoadImportBatch> batches = importBatchMapper.selectList(
                    new LambdaQueryWrapper<LoadImportBatch>()
                            .eq(LoadImportBatch::getProjectId, projectId)
                            .orderByDesc(LoadImportBatch::getBatchId));
            for (LoadImportBatch b : batches) {
                if (b.getMeterCode() != null && !b.getMeterCode().trim().isEmpty()) {
                    String code = b.getMeterCode().trim();
                    if (!batchNameByCode.containsKey(code) && b.getMeterName() != null && !b.getMeterName().trim().isEmpty()) {
                        batchNameByCode.put(code, b.getMeterName().trim());
                    }
                }
            }
        }

        for (Map.Entry<String, Map<LocalDate, Map<Integer, LoadAggregatedData>>> e : perMeterMaps.entrySet()) {
            String code = e.getKey();
            int cleanDays = countCleanKnownDays(e.getValue());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("meterCode", code);
            item.put("meterName", batchNameByCode.getOrDefault(code, code));
            item.put("cleanHourlyDayCount", cleanDays);
            item.put("hasHourlyData", cleanDays > 0);
            item.put("source", "RAW_IMPORT");
            byCode.put(code, item);
        }

        // 补充收资表里填报的户号（若支持逗号/顿号/分号分隔多户号）
        if (surveyMapper != null && objectMapper != null) {
            try {
                LoadProjectSurvey survey = surveyMapper.selectOne(new LambdaQueryWrapper<LoadProjectSurvey>()
                        .eq(LoadProjectSurvey::getProjectId, projectId)
                        .last("LIMIT 1"));
                if (survey != null && survey.getSurveyJson() != null && !survey.getSurveyJson().trim().isEmpty()) {
                    Map<String, Object> root = objectMapper.readValue(survey.getSurveyJson(), new TypeReference<Map<String, Object>>() {});
                    Map<String, Object> elec = SurveyTemplateRegistry.asMap(root.get("electricity"));
                    Object accObj = elec.get("accountNo");
                    if (accObj != null && !accObj.toString().trim().isEmpty()) {
                        String[] parts = accObj.toString().split("[,，、;；\\r\\n]+");
                        int idx = 1;
                        for (String p : parts) {
                            String code = p.trim();
                            if (!code.isEmpty() && !byCode.containsKey(code)) {
                                Map<String, Object> item = new LinkedHashMap<>();
                                item.put("meterCode", code);
                                item.put("meterName", "收资户号" + (parts.length > 1 ? ("#" + idx) : ""));
                                item.put("cleanHourlyDayCount", 0);
                                item.put("hasHourlyData", false);
                                item.put("source", "SURVEY");
                                byCode.put(code, item);
                                idx++;
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }

        return new ArrayList<>(byCode.values());
    }

    private List<Map<String, Object>> buildCalendarMonthDayCounts(int year, Map<LocalDate, String> calMap, boolean skipLeapDay) {
        int[] wd = new int[13];
        int[] nwd = new int[13];
        int[] vac = new int[13];
        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (skipLeapDay && d.isLeapYear() && d.getMonthValue() == 2 && d.getDayOfMonth() == 29) {
                continue;
            }
            int m = d.getMonthValue();
            String dt = calMap.getOrDefault(d, (d.getDayOfWeek().getValue() >= 6) ? "NON_WORKDAY" : "WORKDAY");
            if ("WORKDAY".equals(dt)) wd[m]++;
            else if ("VACATION".equals(dt)) vac[m]++;
            else nwd[m]++;
        }
        List<Map<String, Object>> list = new ArrayList<>(12);
        for (int m = 1; m <= 12; m++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("month", m);
            row.put("totalDays", wd[m] + nwd[m] + vac[m]);
            row.put("workdayCount", wd[m]);
            row.put("nonWorkdayCount", nwd[m]);
            row.put("vacationCount", vac[m]);
            list.add(row);
        }
        return list;
    }

    /**
     * 保存项目的月度/典型日/基荷保留电量校准配置（保留既有最近校准摘要）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveCalibrationConfig(Long projectId, Map<String, Object> payload, String username) {
        Long pid = projectId != null ? projectId : 1L;
        Map<String, Object> normalizedCfg = normalizeCalibrationConfigInput(payload);
        Integer simYear = null;
        if (payload != null && payload.get("simYear") != null) {
            try {
                simYear = Integer.valueOf(payload.get("simYear").toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        if (moduleConfigService != null) {
            Map<String, Object> existing = moduleConfigService.getSavedPayload(pid, MODULE_KEY_CALIBRATION);
            Object existingResult = existing != null ? existing.get("result") : null;
            moduleConfigService.savePayload(pid, MODULE_KEY_CALIBRATION, normalizedCfg, existingResult, username);
        }
        return getCalibrationConfig(pid, simYear);
    }

    @SuppressWarnings("unchecked")
    public Object getLatestCalibrationSummary(Long projectId, Long taskId) {
        if (moduleConfigService == null || projectId == null || taskId == null) {
            return null;
        }
        Map<String, Object> payload = moduleConfigService.getSavedPayload(projectId, MODULE_KEY_CALIBRATION);
        Object res = payload != null ? payload.get("result") : null;
        if (res instanceof Map) {
            Object savedTaskId = ((Map<String, Object>) res).get("taskId");
            if (savedTaskId != null && String.valueOf(taskId).equals(String.valueOf(savedTaskId))) {
                return res;
            }
        }
        return null;
    }

    private Map<String, Object> defaultCalibrationConfigMap() {
        return buildCalibrationConfigMap(null, null, "LATEST_AVAILABLE", null, "EXACT_HISTORY", null, null, "BASELOAD_PRESERVING", null, "MONTHLY_STRICT", false, null);
    }

    private Map<String, Object> buildCalibrationConfigMap(
            Map<Integer, Double> monthlyTargets,
            Map<Integer, Map<Integer, Double>> historicalMonthlyTargets,
            String monthlyAggregationRule,
            Integer monthlySourceYear,
            String crossYearCalendarAdjust,
            List<TypicalDayEnergyAnchor> typicalDayAnchors,
            Double targetAnnualEnergy,
            String calibrationMode,
            Double fixedBaseloadKw,
            String reconciliationStrategy,
            boolean multiMeterCalibrationEnabled,
            List<MeterCalibrationConfig> meterCalibrations) {
        Map<Integer, Double> cleanMonthly = cleanMonthlyMap(monthlyTargets);
        Map<Integer, Map<Integer, Double>> cleanHistorical = HistoricalMonthlyTargetResolver.cleanHistoricalMap(historicalMonthlyTargets);
        List<Map<String, Object>> cleanTypical = serializeTypicalAnchors(typicalDayAnchors);
        List<Map<String, Object>> cleanMeters = serializeMeterCalibrations(meterCalibrations);

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("monthlyTargetEnergies", cleanMonthly);
        map.put("historicalMonthlyEnergies", cleanHistorical);
        map.put("monthlyAggregationRule", HistoricalMonthlyTargetResolver.normalizeRule(monthlyAggregationRule));
        map.put("monthlySourceYear", (monthlySourceYear != null && monthlySourceYear >= 2000 && monthlySourceYear <= 2100) ? monthlySourceYear : null);
        map.put("crossYearCalendarAdjust", HistoricalMonthlyTargetResolver.normalizeCalendarAdjust(crossYearCalendarAdjust));
        map.put("typicalDayEnergies", cleanTypical);
        map.put("targetAnnualEnergy", (targetAnnualEnergy != null && targetAnnualEnergy > 1e-6) ? targetAnnualEnergy : null);
        map.put("calibrationMode", "PROPORTIONAL".equalsIgnoreCase(calibrationMode) ? "PROPORTIONAL" : "BASELOAD_PRESERVING");
        map.put("fixedBaseloadKw", (fixedBaseloadKw != null && fixedBaseloadKw >= 0.0) ? fixedBaseloadKw : null);
        map.put("reconciliationStrategy", (reconciliationStrategy != null && !reconciliationStrategy.trim().isEmpty())
                ? reconciliationStrategy.trim().toUpperCase() : "MONTHLY_STRICT");
        map.put("multiMeterCalibrationEnabled", multiMeterCalibrationEnabled);
        map.put("meterCalibrations", cleanMeters);
        return map;
    }

    private Map<Integer, Double> cleanMonthlyMap(Map<Integer, Double> monthlyTargets) {
        Map<Integer, Double> cleanMonthly = new TreeMap<>();
        if (monthlyTargets != null) {
            for (Map.Entry<Integer, Double> e : monthlyTargets.entrySet()) {
                if (e.getKey() != null && e.getKey() >= 1 && e.getKey() <= 12
                        && e.getValue() != null && !Double.isNaN(e.getValue()) && e.getValue() > 1e-6) {
                    cleanMonthly.put(e.getKey(), BigDecimal.valueOf(e.getValue()).setScale(2, RoundingMode.HALF_UP).doubleValue());
                }
            }
        }
        return cleanMonthly;
    }

    private List<Map<String, Object>> serializeMeterCalibrations(List<MeterCalibrationConfig> meters) {
        if (meters == null || meters.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, MeterCalibrationConfig> dedup = new LinkedHashMap<>();
        for (MeterCalibrationConfig mc : meters) {
            if (mc == null || mc.getMeterCode() == null || mc.getMeterCode().trim().isEmpty()) {
                continue;
            }
            dedup.put(mc.getMeterCode().trim(), mc);
        }
        List<Map<String, Object>> list = new ArrayList<>(dedup.size());
        for (Map.Entry<String, MeterCalibrationConfig> e : dedup.entrySet()) {
            String code = e.getKey();
            MeterCalibrationConfig mc = e.getValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("meterCode", code);
            item.put("meterName", (mc.getMeterName() != null && !mc.getMeterName().trim().isEmpty()) ? mc.getMeterName().trim() : code);
            item.put("enabled", mc.getEnabled() == null || mc.getEnabled());
            String scene = (mc.getSceneType() != null && !mc.getSceneType().trim().isEmpty()) ? mc.getSceneType().trim().toUpperCase() : "";
            item.put("sceneType", scene);
            item.put("monthlyTargetEnergies", cleanMonthlyMap(mc.getMonthlyTargetEnergies()));
            item.put("historicalMonthlyEnergies", HistoricalMonthlyTargetResolver.cleanHistoricalMap(mc.getHistoricalMonthlyEnergies()));
            item.put("monthlyAggregationRule", (mc.getMonthlyAggregationRule() != null && !mc.getMonthlyAggregationRule().trim().isEmpty())
                    ? HistoricalMonthlyTargetResolver.normalizeRule(mc.getMonthlyAggregationRule()) : "");
            item.put("monthlySourceYear", (mc.getMonthlySourceYear() != null && mc.getMonthlySourceYear() >= 2000 && mc.getMonthlySourceYear() <= 2100)
                    ? mc.getMonthlySourceYear() : null);
            item.put("crossYearCalendarAdjust", (mc.getCrossYearCalendarAdjust() != null && !mc.getCrossYearCalendarAdjust().trim().isEmpty())
                    ? HistoricalMonthlyTargetResolver.normalizeCalendarAdjust(mc.getCrossYearCalendarAdjust()) : "");
            item.put("typicalDayEnergies", serializeTypicalAnchors(mc.getTypicalDayEnergies()));
            item.put("targetAnnualEnergy", (mc.getTargetAnnualEnergy() != null && mc.getTargetAnnualEnergy() > 1e-6) ? mc.getTargetAnnualEnergy() : null);
            item.put("fixedBaseloadKw", (mc.getFixedBaseloadKw() != null && mc.getFixedBaseloadKw() >= 0.0) ? mc.getFixedBaseloadKw() : null);
            item.put("remark", mc.getRemark() != null ? mc.getRemark().trim() : "");
            list.add(item);
        }
        return list;
    }

    private List<Map<String, Object>> serializeTypicalAnchors(List<TypicalDayEnergyAnchor> anchors) {
        if (anchors == null || anchors.isEmpty()) {
            return Collections.emptyList();
        }
        Map<LocalDate, TypicalDayEnergyAnchor> dedup = new TreeMap<>();
        for (TypicalDayEnergyAnchor a : anchors) {
            if (a == null || a.getDailyEnergyKwh() == null || Double.isNaN(a.getDailyEnergyKwh())
                    || Double.isInfinite(a.getDailyEnergyKwh()) || a.getDailyEnergyKwh() <= 1e-6) {
                continue;
            }
            LocalDate d = a.parseLocalDate();
            if (d != null) {
                dedup.put(d, a);
            }
        }
        List<Map<String, Object>> list = new ArrayList<>(dedup.size());
        for (Map.Entry<LocalDate, TypicalDayEnergyAnchor> e : dedup.entrySet()) {
            TypicalDayEnergyAnchor a = e.getValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("dataDate", e.getKey().toString());
            item.put("dailyEnergyKwh", BigDecimal.valueOf(a.getDailyEnergyKwh()).setScale(2, RoundingMode.HALF_UP).doubleValue());
            String dt = TypicalDayEnergyAnchor.normalizeDayType(a.getDayType());
            item.put("dayType", dt);
            item.put("representMonthDayType", a.getRepresentMonthDayType() == null || a.getRepresentMonthDayType());
            item.put("remark", a.getRemark() != null ? a.getRemark().trim() : "");
            list.add(item);
        }
        return list;
    }

    private Map<String, Object> normalizeCalibrationConfigInput(Map<String, Object> raw) {
        if (raw == null || raw.isEmpty()) {
            return defaultCalibrationConfigMap();
        }
        Map<Integer, Double> monthly = parseMonthlyTargetMap(raw.get("monthlyTargetEnergies"));
        Map<Integer, Map<Integer, Double>> histMonthly = parseHistoricalMonthlyTargetMap(raw.get("historicalMonthlyEnergies"));
        String aggRule = raw.get("monthlyAggregationRule") != null ? raw.get("monthlyAggregationRule").toString().trim() : "LATEST_AVAILABLE";
        Integer srcYear = parseYearInt(raw.get("monthlySourceYear"));
        String calAdjust = raw.get("crossYearCalendarAdjust") != null ? raw.get("crossYearCalendarAdjust").toString().trim() : "EXACT_HISTORY";
        List<TypicalDayEnergyAnchor> typicals = parseTypicalDayAnchorList(raw.get("typicalDayEnergies"));
        Double annual = parsePositiveDouble(raw.get("targetAnnualEnergy"));
        String mode = raw.get("calibrationMode") != null ? raw.get("calibrationMode").toString().trim() : "BASELOAD_PRESERVING";
        Double fixedBase = parseNonNegativeDouble(raw.get("fixedBaseloadKw"));
        String strategy = raw.get("reconciliationStrategy") != null ? raw.get("reconciliationStrategy").toString().trim() : "MONTHLY_STRICT";
        boolean multiEnabled = false;
        if (raw.get("multiMeterCalibrationEnabled") != null) {
            String s = raw.get("multiMeterCalibrationEnabled").toString().trim();
            multiEnabled = "true".equalsIgnoreCase(s) || "1".equals(s);
        }
        List<MeterCalibrationConfig> meters = parseMeterCalibrationList(raw.get("meterCalibrations"));
        return buildCalibrationConfigMap(monthly, histMonthly, aggRule, srcYear, calAdjust, typicals, annual, mode, fixedBase, strategy, multiEnabled, meters);
    }

    public Map<Integer, Map<Integer, Double>> parseHistoricalMonthlyTargetMap(Object rawObj) {
        Map<Integer, Map<Integer, Double>> out = new TreeMap<>();
        if (!(rawObj instanceof Map)) {
            return out;
        }
        Map<?, ?> rawMap = (Map<?, ?>) rawObj;
        for (Map.Entry<?, ?> ye : rawMap.entrySet()) {
            Integer y = parseYearInt(ye.getKey());
            if (y == null) continue;
            Map<Integer, Double> mMap = parseMonthlyTargetMap(ye.getValue());
            if (!mMap.isEmpty()) {
                out.put(y, mMap);
            }
        }
        return out;
    }

    private Integer parseYearInt(Object obj) {
        if (obj == null) return null;
        String s = obj.toString().trim();
        if (s.isEmpty()) return null;
        try {
            int y = Integer.parseInt(s);
            return (y >= 2000 && y <= 2100) ? y : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public List<MeterCalibrationConfig> parseMeterCalibrationList(Object rawObj) {
        if (!(rawObj instanceof List)) {
            return Collections.emptyList();
        }
        List<?> rawList = (List<?>) rawObj;
        Map<String, MeterCalibrationConfig> dedup = new LinkedHashMap<>();
        for (Object item : rawList) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<?, ?> m = (Map<?, ?>) item;
            Object codeObj = m.get("meterCode");
            if (codeObj == null || codeObj.toString().trim().isEmpty()) {
                continue;
            }
            String code = codeObj.toString().trim();
            MeterCalibrationConfig mc = new MeterCalibrationConfig();
            mc.setMeterCode(code);
            mc.setMeterName(m.get("meterName") != null && !m.get("meterName").toString().trim().isEmpty()
                    ? m.get("meterName").toString().trim() : code);
            boolean enabled = true;
            if (m.get("enabled") != null) {
                String es = m.get("enabled").toString().trim();
                if ("false".equalsIgnoreCase(es) || "0".equals(es)) {
                    enabled = false;
                }
            }
            mc.setEnabled(enabled);
            mc.setSceneType(m.get("sceneType") != null ? m.get("sceneType").toString().trim().toUpperCase() : "");
            mc.setMonthlyTargetEnergies(parseMonthlyTargetMap(m.get("monthlyTargetEnergies")));
            mc.setHistoricalMonthlyEnergies(parseHistoricalMonthlyTargetMap(m.get("historicalMonthlyEnergies")));
            mc.setMonthlyAggregationRule(m.get("monthlyAggregationRule") != null ? m.get("monthlyAggregationRule").toString().trim() : "");
            mc.setMonthlySourceYear(parseYearInt(m.get("monthlySourceYear")));
            mc.setCrossYearCalendarAdjust(m.get("crossYearCalendarAdjust") != null ? m.get("crossYearCalendarAdjust").toString().trim() : "");
            mc.setTypicalDayEnergies(parseTypicalDayAnchorList(m.get("typicalDayEnergies")));
            mc.setTargetAnnualEnergy(parsePositiveDouble(m.get("targetAnnualEnergy")));
            mc.setFixedBaseloadKw(parseNonNegativeDouble(m.get("fixedBaseloadKw")));
            mc.setRemark(m.get("remark") != null ? m.get("remark").toString().trim() : "");
            dedup.put(code, mc);
        }
        return new ArrayList<>(dedup.values());
    }

    private boolean isMultiMeterCalibrationActive(SimulationRequestDto request) {
        if (request == null || !Boolean.TRUE.equals(request.getMultiMeterCalibrationEnabled())) {
            return false;
        }
        return true;
    }

    private boolean hasMeterCalibrationTarget(MeterCalibrationConfig mc) {
        if (mc == null) return false;
        if (mc.getTargetAnnualEnergy() != null && mc.getTargetAnnualEnergy() > 1e-6) return true;
        if (mc.getMonthlyTargetEnergies() != null) {
            for (Double v : mc.getMonthlyTargetEnergies().values()) {
                if (v != null && v > 1e-6) return true;
            }
        }
        if (hasAnyHistoricalMonthlyTarget(mc.getHistoricalMonthlyEnergies())) return true;
        if (mc.getTypicalDayEnergies() != null) {
            for (TypicalDayEnergyAnchor a : mc.getTypicalDayEnergies()) {
                if (a != null && a.parseLocalDate() != null && a.getDailyEnergyKwh() != null && a.getDailyEnergyKwh() > 1e-6) {
                    return true;
                }
            }
        }
        return false;
    }

    private static class MultiMeterCalibratedOutcome {
        final List<LoadSimulated8760> mergedRows;
        final EnergyCalibrationSummaryDto mergedSummary;

        MultiMeterCalibratedOutcome(List<LoadSimulated8760> mergedRows, EnergyCalibrationSummaryDto mergedSummary) {
            this.mergedRows = mergedRows;
            this.mergedSummary = mergedSummary;
        }
    }

    /**
     * 多表计按表号独立生成并校准 8760 负荷曲线，最终按同一小时精确累加合成项目总 8760。
     */
    private MultiMeterCalibratedOutcome simulateAndCalibrateMultiMetersAndMerge(
            Long projectId,
            Long simTaskId,
            SimulationRequestDto request,
            Map<LocalDate, String> calendarMap,
            Map<LocalDate, List<Double>> manualDayMap) {

        Map<String, MeterCalibrationConfig> activeMap = new LinkedHashMap<>();
        if (request.getMeterCalibrations() != null) {
            for (MeterCalibrationConfig mc : request.getMeterCalibrations()) {
                if (mc == null || mc.getMeterCode() == null || mc.getMeterCode().trim().isEmpty()) {
                    continue;
                }
                if (Boolean.FALSE.equals(mc.getEnabled())) {
                    continue;
                }
                activeMap.put(mc.getMeterCode().trim(), mc);
            }
        }
        if (activeMap.isEmpty()) {
            throw new IllegalArgumentException("已开启多表号分表校准模式，请至少启用 1 块表计并填报电量目标！");
        }

        List<MeterCalibrationConfig> activeMeters = new ArrayList<>(activeMap.values());
        Map<String, Map<LocalDate, Map<Integer, LoadAggregatedData>>> perMeterMaps =
                aggregationService.getPerMeterKnownMaps(projectId);
        String projectScene = request.getSceneType() != null && !request.getSceneType().trim().isEmpty()
                ? request.getSceneType().trim().toUpperCase() : "GENERAL";
        int year = request.getSimYear() != null ? request.getSimYear() : 2026;
        boolean strict8760 = request.getStrict8760() == null || request.getStrict8760();
        String calMode = "PROPORTIONAL".equalsIgnoreCase(request.getCalibrationMode())
                ? "PROPORTIONAL" : "BASELOAD_PRESERVING";
        String recStrategy = (request.getReconciliationStrategy() != null && !request.getReconciliationStrategy().trim().isEmpty())
                ? request.getReconciliationStrategy().trim().toUpperCase() : "MONTHLY_STRICT";

        List<List<LoadSimulated8760>> perMeterRows = new ArrayList<>(activeMeters.size());
        List<EnergyCalibrationSummaryDto.MeterCalibrationSummary> meterSummaries = new ArrayList<>(activeMeters.size());
        List<String> mergedWarnings = new ArrayList<>();
        double[] coincidentBeforeHourly = null;
        int coldStartMeters = 0;
        int rawCurveMeters = 0;

        for (MeterCalibrationConfig mc : activeMeters) {
            String mCode = mc.getMeterCode().trim();
            String mName = (mc.getMeterName() != null && !mc.getMeterName().trim().isEmpty()) ? mc.getMeterName().trim() : mCode;
            String meterDisplay = mName.equals(mCode) ? mCode : (mCode + "·" + mName);
            String mScene = (mc.getSceneType() != null && !mc.getSceneType().trim().isEmpty())
                    ? mc.getSceneType().trim().toUpperCase() : projectScene;

            Map<LocalDate, Map<Integer, LoadAggregatedData>> mKnown = perMeterMaps.get(mCode);
            int mCleanDays = countCleanKnownDays(mKnown);
            boolean mHasTarget = hasMeterCalibrationTarget(mc);

            if (mCleanDays == 0 && !mHasTarget) {
                throw new IllegalArgumentException(
                        "表计 [" + meterDisplay + "] 既无该表号的 24h 实测曲线，也未填报分月/典型日/年电量目标，请补填电量目标或停用该表后再生成！");
            }

            String mAggRule = (mc.getMonthlyAggregationRule() != null && !mc.getMonthlyAggregationRule().trim().isEmpty())
                    ? mc.getMonthlyAggregationRule() : request.getMonthlyAggregationRule();
            Integer mSrcYear = mc.getMonthlySourceYear() != null ? mc.getMonthlySourceYear() : request.getMonthlySourceYear();
            String mCalAdjust = (mc.getCrossYearCalendarAdjust() != null && !mc.getCrossYearCalendarAdjust().trim().isEmpty())
                    ? mc.getCrossYearCalendarAdjust() : request.getCrossYearCalendarAdjust();

            HistoricalMonthlyTargetResolver.ResolutionResult mMonthlyRes = historicalMonthlyResolver.resolve(
                    year,
                    strict8760,
                    mScene,
                    mc.getHistoricalMonthlyEnergies(),
                    mc.getMonthlyTargetEnergies(),
                    mAggRule,
                    mSrcYear,
                    mCalAdjust,
                    mc.getTypicalDayEnergies(),
                    calendarMap);
            Map<Integer, Double> mEffectiveMonthly = mMonthlyRes.getEffectiveMonthlyTargets();

            List<LoadSimulated8760> mRows;
            boolean mColdStart;
            String mTemplateLabel = null;
            String mSourceMode;

            if (mCleanDays > 0) {
                SimulationRequestDto mReq = new SimulationRequestDto();
                mReq.setProjectId(projectId);
                mReq.setSimYear(year);
                mReq.setAlgorithmCode(request.getAlgorithmCode());
                mReq.setNeighborK(request.getNeighborK());
                mReq.setArRho(request.getArRho());
                mReq.setNoiseSigma(request.getNoiseSigma());
                mReq.setStrict8760(strict8760);
                mReq.setSceneType(mScene);
                mRows = simulationEngine.simulateYear8760(simTaskId, mReq, mKnown, calendarMap);
                mColdStart = false;
                mSourceMode = "RAW_METER_CURVE";
                rawCurveMeters++;
            } else {
                ColdStartLoadProfileBuilder.ColdStartResult cs = coldStartBuilder.buildSkeleton(
                        projectId,
                        simTaskId,
                        year,
                        strict8760,
                        mScene,
                        calendarMap,
                        null,
                        null,
                        mEffectiveMonthly,
                        mc.getTypicalDayEnergies(),
                        mc.getTargetAnnualEnergy());
                mRows = cs.getRows();
                mColdStart = true;
                mTemplateLabel = cs.getTemplateLabel();
                mSourceMode = "TEMPLATE_COLD_START";
                coldStartMeters++;
            }

            if (coincidentBeforeHourly == null) {
                coincidentBeforeHourly = new double[mRows.size()];
            }
            for (int i = 0; i < mRows.size() && i < coincidentBeforeHourly.length; i++) {
                BigDecimal ap = mRows.get(i).getActivePower();
                coincidentBeforeHourly[i] += ap != null ? ap.doubleValue() : 0.0;
            }

            Double mFixedBase = mc.getFixedBaseloadKw() != null ? mc.getFixedBaseloadKw() : request.getFixedBaseloadKw();
            EnergyCalibrationSummaryDto mCal = energyCalibrator.calibrate(
                    mRows,
                    mEffectiveMonthly,
                    mc.getTypicalDayEnergies(),
                    mc.getTargetAnnualEnergy(),
                    calMode,
                    mFixedBase,
                    calendarMap,
                    recStrategy);
            HistoricalMonthlyTargetResolver.enrichCalibrationSummary(mCal, mMonthlyRes);

            double mPeakAfter = 0.0;
            for (LoadSimulated8760 r : mRows) {
                double p = r.getActivePower() != null ? r.getActivePower().doubleValue() : 0.0;
                if (p > mPeakAfter) mPeakAfter = p;
            }

            EnergyCalibrationSummaryDto.MeterCalibrationSummary ms = new EnergyCalibrationSummaryDto.MeterCalibrationSummary();
            ms.setMeterCode(mCode);
            ms.setMeterName(mName);
            ms.setSceneType(mScene);
            ms.setDataSourceMode(mSourceMode);
            ms.setColdStartUsed(mColdStart);
            ms.setColdStartTemplateLabel(mTemplateLabel);
            ms.setCalibrationType(mCal.getCalibrationType());
            ms.setCalibratedMonthCount(mCal.getCalibratedMonthCount());
            ms.setTypicalAnchorCount(mCal.getTypicalAnchorCount());
            ms.setLearnedNonWorkdayRatio(mCal.getLearnedNonWorkdayRatio());
            ms.setLearnedVacationRatio(mCal.getLearnedVacationRatio());
            ms.setTotalTargetEnergyKwh(mCal.getTotalTargetEnergyKwh() != null ? mCal.getTotalTargetEnergyKwh() : mCal.getTotalAfterEnergyKwh());
            ms.setTotalBeforeEnergyKwh(mCal.getTotalBeforeEnergyKwh());
            ms.setTotalAfterEnergyKwh(mCal.getTotalAfterEnergyKwh());
            ms.setPeakAfterKw(BigDecimal.valueOf(mPeakAfter).setScale(4, RoundingMode.HALF_UP).doubleValue());
            ms.setMonths(mCal.getMonths());
            ms.setTypicalDays(mCal.getTypicalDays());
            ms.setWarnings(mCal.getWarnings());
            meterSummaries.add(ms);

            if (mCal.getWarnings() != null) {
                for (String w : mCal.getWarnings()) {
                    mergedWarnings.add("[" + meterDisplay + "] " + w);
                }
            }
            perMeterRows.add(mRows);
        }

        // 按同一小时精确累加各分表 8760 曲线
        int totalSize = perMeterRows.get(0).size();
        List<LoadSimulated8760> mergedRows = new ArrayList<>(totalSize);
        for (int i = 0; i < totalSize; i++) {
            LoadSimulated8760 base = perMeterRows.get(0).get(i);
            BigDecimal sumP = BigDecimal.ZERO;
            BigDecimal sumQ = BigDecimal.ZERO;
            boolean allOriginal = true;
            boolean allTemplate = true;
            boolean anyFallback = false;
            StringBuilder refBuilder = new StringBuilder("多表合算(").append(activeMeters.size()).append("表): ");

            for (int m = 0; m < perMeterRows.size(); m++) {
                LoadSimulated8760 mr = perMeterRows.get(m).get(i);
                sumP = sumP.add(mr.getActivePower());
                sumQ = sumQ.add(mr.getReactivePower());
                String src = mr.getDataSourceType();
                if (!"ORIGINAL".equals(src)) allOriginal = false;
                if (!ColdStartLoadProfileBuilder.DATA_SOURCE_TEMPLATE.equals(src)) allTemplate = false;
                if ("ADJACENT_MONTH_FALLBACK".equals(src)) anyFallback = true;

                if (m > 0) refBuilder.append(" + ");
                String srcCn = "ORIGINAL".equals(src) ? "实测"
                        : (ColdStartLoadProfileBuilder.DATA_SOURCE_TEMPLATE.equals(src) ? "模板校准" : "模拟校准");
                refBuilder.append(activeMeters.get(m).getMeterCode().trim()).append("[").append(srcCn).append("]");
            }

            LoadSimulated8760 out = new LoadSimulated8760();
            out.setProjectId(base.getProjectId());
            out.setSimTaskId(simTaskId);
            out.setSimYear(base.getSimYear());
            out.setHourOfYear(base.getHourOfYear());
            out.setDataDate(base.getDataDate());
            out.setMonthNum(base.getMonthNum());
            out.setDayType(base.getDayType());
            out.setSampleMode(allTemplate ? "模板合成" : "表计采样");
            out.setTimePoint(base.getTimePoint());
            out.setHourIndex(base.getHourIndex());
            out.setActivePower(sumP.setScale(6, RoundingMode.HALF_UP));
            out.setReactivePower(sumQ.setScale(6, RoundingMode.HALF_UP));
            out.setDataSourceType(allOriginal ? "ORIGINAL"
                    : (allTemplate ? ColdStartLoadProfileBuilder.DATA_SOURCE_TEMPLATE
                    : (anyFallback ? "ADJACENT_MONTH_FALLBACK" : "SAME_MONTH_SIM")));
            String refStr = refBuilder.toString();
            out.setRefDates(refStr.length() > 480 ? refStr.substring(0, 480) : refStr);
            out.setAlgorithmUsed("MULTI_METER_CALIBRATION");
            mergedRows.add(out);
        }

        if (manualDayMap != null && !manualDayMap.isEmpty()) {
            mergedWarnings.add("多表分表校准合算模式下按各表号独立校准后逐时累加，未用项目级手工单日数据覆写合表结果，以保证与各分表账单总和严格守恒。");
        }

        // 汇总全项目合表审计摘要（含逐月合并日类型均值、合表同时峰值、各表占比及缺表提示）
        EnergyCalibrationSummaryDto mergedSummary = buildMergedMultiMeterSummary(
                activeMeters, meterSummaries, mergedRows, coincidentBeforeHourly,
                calMode, recStrategy, coldStartMeters, rawCurveMeters, mergedWarnings);

        return new MultiMeterCalibratedOutcome(mergedRows, mergedSummary);
    }

    private EnergyCalibrationSummaryDto buildMergedMultiMeterSummary(
            List<MeterCalibrationConfig> activeMeters,
            List<EnergyCalibrationSummaryDto.MeterCalibrationSummary> meterSummaries,
            List<LoadSimulated8760> mergedRows,
            double[] coincidentBeforeHourly,
            String calMode,
            String recStrategy,
            int coldStartMeters,
            int rawCurveMeters,
            List<String> mergedWarnings) {

        EnergyCalibrationSummaryDto summary = new EnergyCalibrationSummaryDto();
        summary.setCalibrationType("MULTI_METER_MERGED");
        summary.setCalibrationMode(calMode);
        summary.setReconciliationStrategy(recStrategy);
        summary.setMultiMeterMerged(Boolean.TRUE);
        summary.setActiveMeterCount(activeMeters.size());
        summary.setColdStartUsed(coldStartMeters > 0);
        if (coldStartMeters == activeMeters.size()) {
            summary.setColdStartTemplateLabel("多表分表场景模板冷启动 (" + activeMeters.size() + "块表)");
        } else if (coldStartMeters > 0) {
            summary.setColdStartTemplateLabel("多表混合模式 (" + rawCurveMeters + "表实测曲线 + " + coldStartMeters + "表模板冷启动)");
        }

        double totalBefore = 0.0;
        double totalAfter = 0.0;
        double totalTarget = 0.0;
        int totalTypicalAnchors = 0;
        for (EnergyCalibrationSummaryDto.MeterCalibrationSummary ms : meterSummaries) {
            totalBefore += ms.getTotalBeforeEnergyKwh() != null ? ms.getTotalBeforeEnergyKwh() : 0.0;
            totalAfter += ms.getTotalAfterEnergyKwh() != null ? ms.getTotalAfterEnergyKwh() : 0.0;
            totalTarget += ms.getTotalTargetEnergyKwh() != null ? ms.getTotalTargetEnergyKwh() : 0.0;
            totalTypicalAnchors += ms.getTypicalAnchorCount() != null ? ms.getTypicalAnchorCount() : 0;
        }
        for (EnergyCalibrationSummaryDto.MeterCalibrationSummary ms : meterSummaries) {
            double share = totalAfter > 1e-6 && ms.getTotalAfterEnergyKwh() != null
                    ? (ms.getTotalAfterEnergyKwh() * 100.0 / totalAfter) : 0.0;
            ms.setSharePct(BigDecimal.valueOf(share).setScale(2, RoundingMode.HALF_UP).doubleValue());
        }

        // 按月汇总合表逐时数据、同时峰值及日类型均电量
        Map<Integer, List<LoadSimulated8760>> byMonth = new TreeMap<>();
        double[] beforePeakByMonth = new double[13];
        for (int m = 1; m <= 12; m++) {
            byMonth.put(m, new ArrayList<LoadSimulated8760>());
        }
        for (int i = 0; i < mergedRows.size(); i++) {
            LoadSimulated8760 r = mergedRows.get(i);
            int m = r.getMonthNum() != null ? r.getMonthNum() : r.getDataDate().getMonthValue();
            byMonth.get(m).add(r);
            if (coincidentBeforeHourly != null && i < coincidentBeforeHourly.length && coincidentBeforeHourly[i] > beforePeakByMonth[m]) {
                beforePeakByMonth[m] = coincidentBeforeHourly[i];
            }
        }

        List<EnergyCalibrationSummaryDto.MonthCalibrationReport> mergedMonths = new ArrayList<>(12);
        int calibratedMonthCount = 0;
        for (int m = 1; m <= 12; m++) {
            List<LoadSimulated8760> mRows = byMonth.get(m);
            double mBefore = 0.0;
            double mAfter = 0.0;
            double mAfterPeak = 0.0;
            double mTargetSum = 0.0;
            int targetMeterCount = 0;
            int mAnchors = 0;
            List<String> missingTargetMeters = new ArrayList<>();
            Set<String> monthSourceLabels = new LinkedHashSet<>();

            for (int k = 0; k < meterSummaries.size(); k++) {
                EnergyCalibrationSummaryDto.MeterCalibrationSummary ms = meterSummaries.get(k);
                EnergyCalibrationSummaryDto.MonthCalibrationReport mr =
                        (ms.getMonths() != null && ms.getMonths().size() >= m) ? ms.getMonths().get(m - 1) : null;
                if (mr != null) {
                    mBefore += mr.getBeforeEnergyKwh() != null ? mr.getBeforeEnergyKwh() : 0.0;
                    if (mr.getTargetEnergyKwh() != null && mr.getTargetEnergyKwh() > 1e-6) {
                        mTargetSum += mr.getTargetEnergyKwh();
                        targetMeterCount++;
                    } else {
                        missingTargetMeters.add(ms.getMeterName());
                    }
                    if (mr.getSourceYearLabel() != null && !mr.getSourceYearLabel().trim().isEmpty()) {
                        monthSourceLabels.add(mr.getSourceYearLabel().trim());
                    }
                    if (mr.getTypicalAnchorCount() != null) {
                        mAnchors += mr.getTypicalAnchorCount();
                    }
                }
            }

            Map<LocalDate, Double> dayEnergy = new TreeMap<>();
            Map<LocalDate, String> dayTypeMap = new HashMap<>();
            for (LoadSimulated8760 r : mRows) {
                double p = r.getActivePower() != null ? r.getActivePower().doubleValue() : 0.0;
                mAfter += p;
                if (p > mAfterPeak) mAfterPeak = p;
                dayEnergy.merge(r.getDataDate(), p, Double::sum);
                dayTypeMap.putIfAbsent(r.getDataDate(), r.getDayType());
            }

            double wdSum = 0.0, nwdSum = 0.0, vacSum = 0.0;
            int wdCnt = 0, nwdCnt = 0, vacCnt = 0;
            for (Map.Entry<LocalDate, Double> de : dayEnergy.entrySet()) {
                String dt = dayTypeMap.getOrDefault(de.getKey(), "WORKDAY");
                if ("WORKDAY".equals(dt)) { wdSum += de.getValue(); wdCnt++; }
                else if ("VACATION".equals(dt)) { vacSum += de.getValue(); vacCnt++; }
                else { nwdSum += de.getValue(); nwdCnt++; }
            }

            EnergyCalibrationSummaryDto.MonthCalibrationReport rep = new EnergyCalibrationSummaryDto.MonthCalibrationReport();
            rep.setMonth(m);
            rep.setBeforeEnergyKwh(round4(mBefore));
            rep.setAfterEnergyKwh(round4(mAfter));
            rep.setBeforePeakKw(round4(beforePeakByMonth[m]));
            rep.setAfterPeakKw(round4(mAfterPeak));
            rep.setWorkdayAvgKwh(wdCnt > 0 ? round2(wdSum / wdCnt) : null);
            rep.setNonWorkdayAvgKwh(nwdCnt > 0 ? round2(nwdSum / nwdCnt) : null);
            rep.setVacationAvgKwh(vacCnt > 0 ? round2(vacSum / vacCnt) : null);
            rep.setTypicalAnchorCount(mAnchors);
            if (!monthSourceLabels.isEmpty()) {
                rep.setSourceYearLabel(String.join(" / ", monthSourceLabels));
            }
            rep.setAppliedMode("MULTI_METER_MERGED");
            rep.setAdjustableScope("PER_METER");
            rep.setBaseloadPreserved("BASELOAD_PRESERVING".equals(calMode));

            if (targetMeterCount == meterSummaries.size()) {
                rep.setTargetEnergyKwh(round4(mTargetSum));
                rep.setNote(String.format("%d/%d 块表分月账单齐备，分表独立校准后逐时累加", targetMeterCount, meterSummaries.size()));
                calibratedMonthCount++;
            } else if (targetMeterCount > 0) {
                rep.setTargetEnergyKwh(null);
                String missNames = String.join("、", missingTargetMeters);
                rep.setNote(String.format("%d/%d 块表填报该月账单（缺：%s，已按各自基准/典型日估算后逐时叠加）",
                        targetMeterCount, meterSummaries.size(), missNames));
                mergedWarnings.add(String.format("%d月仅 %d/%d 块表填报了分月电量（缺：%s），未填表已按其自身基准/典型日估算后合表。",
                        m, targetMeterCount, meterSummaries.size(), missNames));
                calibratedMonthCount++;
            } else {
                rep.setNote(mAnchors > 0
                        ? "按各分表典型日/基准独立校准后逐时累加"
                        : "未单独填报该月分表账单，按各分表基准/年度兜底逐时累加");
                if (mAnchors > 0) calibratedMonthCount++;
            }
            mergedMonths.add(rep);
        }

        summary.setCalibratedMonthCount(calibratedMonthCount);
        summary.setTypicalAnchorCount(totalTypicalAnchors);
        summary.setTotalBeforeEnergyKwh(round4(totalBefore));
        summary.setTotalAfterEnergyKwh(round4(totalAfter));
        summary.setTotalTargetEnergyKwh(round4(totalTarget));
        summary.setMonths(mergedMonths);
        summary.setMeterSummaries(meterSummaries);
        summary.setWarnings(mergedWarnings);
        return summary;
    }

    private double round4(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) return 0.0;
        return BigDecimal.valueOf(val).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    private double round2(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) return 0.0;
        return BigDecimal.valueOf(val).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    public List<TypicalDayEnergyAnchor> parseTypicalDayAnchorList(Object rawObj) {
        if (!(rawObj instanceof List)) {
            return Collections.emptyList();
        }
        List<?> rawList = (List<?>) rawObj;
        Map<LocalDate, TypicalDayEnergyAnchor> dedup = new TreeMap<>();
        for (Object item : rawList) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<?, ?> m = (Map<?, ?>) item;
            Object dateObj = m.get("dataDate") != null ? m.get("dataDate") : m.get("date");
            if (dateObj == null) {
                continue;
            }
            LocalDate date = TypicalDayEnergyAnchor.parseDateString(dateObj.toString());
            Double energy = parsePositiveDouble(m.get("dailyEnergyKwh") != null ? m.get("dailyEnergyKwh") : m.get("energyKwh"));
            if (date == null || energy == null) {
                continue;
            }
            String dt = m.get("dayType") != null ? TypicalDayEnergyAnchor.normalizeDayType(m.get("dayType").toString()) : null;
            Boolean rep = Boolean.TRUE;
            if (m.get("representMonthDayType") != null) {
                String rs = m.get("representMonthDayType").toString().trim();
                if ("false".equalsIgnoreCase(rs) || "0".equals(rs)) {
                    rep = Boolean.FALSE;
                }
            }
            String remark = m.get("remark") != null ? m.get("remark").toString().trim() : "";
            dedup.put(date, new TypicalDayEnergyAnchor(date.toString(), energy, dt, rep, remark));
        }
        return new ArrayList<>(dedup.values());
    }

    private Map<Integer, Double> parseMonthlyTargetMap(Object rawObj) {
        Map<Integer, Double> out = new TreeMap<>();
        if (!(rawObj instanceof Map)) {
            return out;
        }
        Map<?, ?> rawMap = (Map<?, ?>) rawObj;
        for (Map.Entry<?, ?> e : rawMap.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) {
                continue;
            }
            try {
                int month = Integer.parseInt(e.getKey().toString().trim());
                double val = Double.parseDouble(e.getValue().toString().trim());
                if (month >= 1 && month <= 12 && !Double.isNaN(val) && !Double.isInfinite(val) && val > 1e-6) {
                    out.put(month, val);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    private Double parsePositiveDouble(Object obj) {
        Double v = parseNonNegativeDouble(obj);
        return (v != null && v > 1e-6) ? v : null;
    }

    private Double parseNonNegativeDouble(Object obj) {
        if (obj == null) {
            return null;
        }
        String s = obj.toString().trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            double v = Double.parseDouble(s);
            return (!Double.isNaN(v) && !Double.isInfinite(v) && v >= 0.0) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractSurveyMonthlyBills(Long projectId) {
        if (surveyMapper == null || objectMapper == null || projectId == null) {
            return Collections.emptyList();
        }
        LoadProjectSurvey survey = surveyMapper.selectOne(new LambdaQueryWrapper<LoadProjectSurvey>()
                .eq(LoadProjectSurvey::getProjectId, projectId)
                .last("LIMIT 1"));
        if (survey == null || survey.getSurveyJson() == null || survey.getSurveyJson().trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            Map<String, Object> root = objectMapper.readValue(survey.getSurveyJson(), new TypeReference<Map<String, Object>>() {});
            Map<String, Object> elec = SurveyTemplateRegistry.asMap(root.get("electricity"));
            Map<String, Object> monthlyKwhs = SurveyTemplateRegistry.asMap(elec.get("monthlyKwhs"));
            Map<String, Object> annualKwhs = SurveyTemplateRegistry.asMap(elec.get("annualKwhs"));

            Set<String> yearKeys = new TreeSet<>(Collections.reverseOrder());
            yearKeys.addAll(monthlyKwhs.keySet());
            yearKeys.addAll(annualKwhs.keySet());

            List<Map<String, Object>> bills = new ArrayList<>();
            for (String yKey : yearKeys) {
                Object mListObj = monthlyKwhs.get(yKey);
                Map<Integer, Double> convertedMonthly = new TreeMap<>();
                double monthlySumKwh = 0.0;
                if (mListObj instanceof List) {
                    List<?> rawList = (List<?>) mListObj;
                    for (int i = 0; i < 12 && i < rawList.size(); i++) {
                        Double wanKwh = parsePositiveDouble(rawList.get(i));
                        if (wanKwh != null) {
                            double kwh = BigDecimal.valueOf(wanKwh * 10000.0).setScale(2, RoundingMode.HALF_UP).doubleValue();
                            convertedMonthly.put(i + 1, kwh);
                            monthlySumKwh += kwh;
                        }
                    }
                }
                Double rawAnnualWanKwh = parsePositiveDouble(annualKwhs.get(yKey));
                Double annualKwh = null;
                if (rawAnnualWanKwh != null) {
                    annualKwh = BigDecimal.valueOf(rawAnnualWanKwh * 10000.0).setScale(2, RoundingMode.HALF_UP).doubleValue();
                } else if (!convertedMonthly.isEmpty()) {
                    annualKwh = BigDecimal.valueOf(monthlySumKwh).setScale(2, RoundingMode.HALF_UP).doubleValue();
                }

                if (!convertedMonthly.isEmpty() || annualKwh != null) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("year", yKey);
                    item.put("filledMonths", convertedMonthly.size());
                    item.put("annualKwh", annualKwh);
                    item.put("rawAnnualWanKwh", rawAnnualWanKwh);
                    item.put("monthlyKwhs", convertedMonthly);
                    bills.add(item);
                }
            }
            return bills;
        } catch (Exception ex) {
            log.warn("解析项目[{}]收资表月度电量失败: {}", projectId, ex.getMessage());
            return Collections.emptyList();
        }
    }

    private String currentUsername() {
        try {
            org.springframework.security.core.Authentication auth =
                    org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getName() != null && !auth.getName().trim().isEmpty()) {
                return auth.getName().trim();
            }
        } catch (Exception ignored) {
        }
        return "admin";
    }

    /**
     * 多表计项目：每块表计独立完成全年 8760 小时补全后按小时叠加，防止某日仅导出一块小表计导致总量偏低
     */
    private List<LoadSimulated8760> simulateMultiMetersAndMerge(
            Long simTaskId,
            SimulationRequestDto request,
            Map<String, Map<LocalDate, Map<Integer, LoadAggregatedData>>> perMeterMaps,
            Map<LocalDate, String> calendarMap) {

        List<String> meterNames = new ArrayList<>(perMeterMaps.keySet());
        List<List<LoadSimulated8760>> meterResults = new ArrayList<>(meterNames.size());
        for (String mCode : meterNames) {
            List<LoadSimulated8760> mRows = simulationEngine.simulateYear8760(
                    simTaskId, request, perMeterMaps.get(mCode), calendarMap);
            meterResults.add(mRows);
        }

        int totalSize = meterResults.get(0).size();
        List<LoadSimulated8760> merged = new ArrayList<>(totalSize);
        for (int i = 0; i < totalSize; i++) {
            LoadSimulated8760 base = meterResults.get(0).get(i);
            BigDecimal sumP = BigDecimal.ZERO;
            BigDecimal sumQ = BigDecimal.ZERO;
            boolean allKnown = true;
            boolean hasManual = false;
            boolean anyFallback = false;
            StringBuilder refBuilder = new StringBuilder();

            for (int m = 0; m < meterResults.size(); m++) {
                LoadSimulated8760 mr = meterResults.get(m).get(i);
                sumP = sumP.add(mr.getActivePower());
                sumQ = sumQ.add(mr.getReactivePower());
                if (!"ORIGINAL".equals(mr.getDataSourceType()) && !"MANUAL".equals(mr.getDataSourceType())) {
                    allKnown = false;
                }
                if ("MANUAL".equals(mr.getDataSourceType())) {
                    hasManual = true;
                }
                if ("ADJACENT_MONTH_FALLBACK".equals(mr.getDataSourceType())) {
                    anyFallback = true;
                }
                if (m > 0) {
                    refBuilder.append(" + ");
                }
                refBuilder.append(meterNames.get(m)).append("[")
                          .append("ORIGINAL".equals(mr.getDataSourceType()) ? "实测" : ("MANUAL".equals(mr.getDataSourceType()) ? "手动" : "模拟"))
                          .append("]");
            }

            LoadSimulated8760 out = new LoadSimulated8760();
            out.setProjectId(base.getProjectId());
            out.setSimTaskId(simTaskId);
            out.setSimYear(base.getSimYear());
            out.setHourOfYear(base.getHourOfYear());
            out.setDataDate(base.getDataDate());
            out.setMonthNum(base.getMonthNum());
            out.setDayType(base.getDayType());
            out.setSampleMode(allKnown && hasManual ? "手工录入" : base.getSampleMode());
            out.setTimePoint(base.getTimePoint());
            out.setHourIndex(base.getHourIndex());
            out.setActivePower(sumP.setScale(6, RoundingMode.HALF_UP));
            out.setReactivePower(sumQ.setScale(6, RoundingMode.HALF_UP));
            out.setDataSourceType(allKnown ? (hasManual ? "MANUAL" : "ORIGINAL") : (anyFallback ? "ADJACENT_MONTH_FALLBACK" : "SAME_MONTH_SIM"));
            String refStr = refBuilder.toString();
            out.setRefDates(refStr.length() > 480 ? refStr.substring(0, 480) : refStr);
            out.setAlgorithmUsed(allKnown ? (hasManual ? "MANUAL_DIRECT" : "ORIGINAL_EXACT") : (request.getAlgorithmCode() != null ? request.getAlgorithmCode() : "STL_FOURIER_AR"));
            merged.add(out);
        }
        return merged;
    }

    /**
     * 在多表计独立模拟汇总后，针对用户手动录入了真实单日负荷的日期，严格优先采用手动原值覆盖补全日的自动估算值
     */
    private void applyManualDaysToRows(List<LoadSimulated8760> rows, Map<LocalDate, List<Double>> manualDayMap) {
        if (rows == null || manualDayMap == null || manualDayMap.isEmpty()) {
            return;
        }
        for (LoadSimulated8760 r : rows) {
            List<Double> values = manualDayMap.get(r.getDataDate());
            if (values != null && !values.isEmpty()) {
                int h = r.getHourIndex();
                double p = (h >= 0 && h < values.size()) ? values.get(h) : 0.0;
                r.setActivePower(BigDecimal.valueOf(p).setScale(6, RoundingMode.HALF_UP));
                r.setReactivePower(BigDecimal.valueOf(p * 0.15).setScale(6, RoundingMode.HALF_UP));
                r.setSampleMode("手工录入");
                r.setDataSourceType("MANUAL");
                r.setAlgorithmUsed("MANUAL_DIRECT");
                r.setRefDates(r.getDataDate() + " (手动录入 100%)");
            }
        }
    }

    private void batchInsert8760Rows(final List<LoadSimulated8760> rows) {
        String sql = "INSERT INTO load_simulated_8760 (" +
                "project_id, sim_task_id, sim_year, hour_of_year, data_date, month_num, day_type, " +
                "sample_mode, time_point, hour_index, active_power, reactive_power, " +
                "data_source_type, ref_dates, algorithm_used, del_flag" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                LoadSimulated8760 r = rows.get(i);
                ps.setLong(1, r.getProjectId() != null ? r.getProjectId() : 1L);
                ps.setLong(2, r.getSimTaskId());
                ps.setInt(3, r.getSimYear());
                ps.setInt(4, r.getHourOfYear());
                ps.setDate(5, Date.valueOf(r.getDataDate()));
                ps.setInt(6, r.getMonthNum());
                ps.setString(7, r.getDayType());
                ps.setString(8, r.getSampleMode());
                ps.setString(9, r.getTimePoint());
                ps.setInt(10, r.getHourIndex());
                ps.setBigDecimal(11, r.getActivePower());
                ps.setBigDecimal(12, r.getReactivePower());
                ps.setString(13, r.getDataSourceType());
                ps.setString(14, r.getRefDates());
                ps.setString(15, r.getAlgorithmUsed());
                ps.setString(16, "0");
            }

            @Override
            public int getBatchSize() {
                return rows.size();
            }
        });
    }

    /**
     * 只读执行当前项目的 8760 模拟精度验证（留出交叉验证与 ASHRAE 14 / IPMVP 指标评估，不落库）
     */
    public TimeSeriesValidationResult validate8760Simulation(SimulationValidationRequestDto request) {
        SimulationValidationRequestDto req = request != null ? request : new SimulationValidationRequestDto();
        Long projectId = req.getProjectId() != null ? req.getProjectId() : 1L;
        req.setProjectId(projectId);

        if (req.getTaskId() != null) {
            LoadSimTask task = simTaskMapper.selectById(req.getTaskId());
            if (task != null) {
                if (!projectId.equals(task.getProjectId())) {
                    throw new IllegalArgumentException("模拟任务不属于指定的项目！");
                }
                if (req.getSimYear() == null) {
                    req.setSimYear(task.getSimYear());
                }
                if (req.getAlgorithmCode() == null || req.getAlgorithmCode().trim().isEmpty()) {
                    req.setAlgorithmCode(task.getAlgorithmCode());
                }
                if (req.getNeighborK() == null) {
                    req.setNeighborK(task.getNeighborK());
                }
                if (req.getArRho() == null && task.getArRho() != null) {
                    req.setArRho(task.getArRho().doubleValue());
                }
                if (req.getNoiseSigma() == null && task.getNoiseSigma() != null) {
                    req.setNoiseSigma(task.getNoiseSigma().doubleValue());
                }
            }
        }

        LoadProject proj = projectMapper.selectById(projectId);
        if (req.getSimYear() == null) {
            req.setSimYear(proj != null && proj.getDefaultYear() != null ? proj.getDefaultYear() : 2026);
        }
        if (req.getAlgorithmCode() == null || req.getAlgorithmCode().trim().isEmpty()) {
            req.setAlgorithmCode("STL_FOURIER_AR");
        }
        if (req.getNeighborK() == null) {
            req.setNeighborK(3);
        }
        if (req.getArRho() == null) {
            req.setArRho(0.55);
        }
        if (req.getNoiseSigma() == null) {
            req.setNoiseSigma(0.0);
        }
        if (req.getSceneType() == null || req.getSceneType().trim().isEmpty()) {
            req.setSceneType(proj != null && proj.getSceneType() != null ? proj.getSceneType() : "GENERAL");
        }

        Map<LocalDate, Map<Integer, LoadAggregatedData>> knownMap = aggregationService.getKnownAggregatedMap(projectId);
        Map<String, Map<LocalDate, Map<Integer, LoadAggregatedData>>> perMeterMaps = null;
        if ("PER_METER_INDEPENDENT".equalsIgnoreCase(req.getMultiMeterMode())) {
            perMeterMaps = aggregationService.getPerMeterKnownMaps(projectId);
        }

        int simYear = req.getSimYear();
        Map<LocalDate, String> calendarMap = new HashMap<>(calendarService.ensureAndGetYearCalendarMap(projectId, simYear));
        Set<Integer> years = new HashSet<>();
        years.add(simYear);
        knownMap.keySet().stream().map(LocalDate::getYear).forEach(years::add);
        if (perMeterMaps != null) {
            perMeterMaps.values().forEach(m -> m.keySet().stream().map(LocalDate::getYear).forEach(years::add));
        }
        for (Integer y : years) {
            if (y != simYear) {
                calendarMap.putAll(calendarService.ensureAndGetYearCalendarMap(projectId, y));
            }
        }

        return simulationEngine.validateSimulation(req, knownMap, perMeterMaps, calendarMap);
    }

    public Long getTaskProjectId(Long taskId) {
        if (taskId == null) {
            return null;
        }
        LoadSimTask task = simTaskMapper.selectById(taskId);
        return task != null ? task.getProjectId() : null;
    }

    public List<LoadSimTask> listTasks(Long projectId) {
        LambdaQueryWrapper<LoadSimTask> wrapper = new LambdaQueryWrapper<>();
        if (projectId != null) {
            wrapper.eq(LoadSimTask::getProjectId, projectId);
        }
        wrapper.orderByDesc(LoadSimTask::getTaskId);
        return simTaskMapper.selectList(wrapper);
    }

    public Long resolveTaskId(Long projectId, Long taskId) {
        if (taskId != null) {
            LoadSimTask t = simTaskMapper.selectById(taskId);
            if (t == null) {
                return null;
            }
            if (projectId != null && !projectId.equals(t.getProjectId())) {
                throw new IllegalArgumentException("模拟任务不属于指定的项目！");
            }
            return taskId;
        }
        List<LoadSimTask> tasks = listTasks(projectId);
        return tasks.isEmpty() ? null : tasks.get(0).getTaskId();
    }

    /**
     * 分页查询指定项目的 8760 小时模拟负荷结果表
     */
    public Map<String, Object> queryPage(
            Long projectId,
            Long taskId,
            Integer monthNum,
            String dataDate,
            String dayType,
            String dataSourceType,
            int pageNum,
            int pageSize) {

        Long resolvedId = resolveTaskId(projectId, taskId);
        if (resolvedId == null) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("total", 0);
            empty.put("rows", Collections.emptyList());
            return empty;
        }

        int safePage = Math.max(1, pageNum);
        int safeSize = Math.min(500, Math.max(1, pageSize));
        int offset = (safePage - 1) * safeSize;

        LambdaQueryWrapper<LoadSimulated8760> countWrapper = buildFilterWrapper(
                resolvedId, monthNum, dataDate, dayType, dataSourceType, false);
        Long totalObj = simulated8760Mapper.selectCount(countWrapper);
        long total = totalObj != null ? totalObj : 0L;

        LambdaQueryWrapper<LoadSimulated8760> pageWrapper = buildFilterWrapper(
                resolvedId, monthNum, dataDate, dayType, dataSourceType, true);
        pageWrapper.last("LIMIT " + safeSize + " OFFSET " + offset);
        List<LoadSimulated8760> pageRows = total > 0
                ? simulated8760Mapper.selectList(pageWrapper)
                : Collections.emptyList();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("projectId", projectId);
        res.put("taskId", resolvedId);
        res.put("total", total);
        res.put("pageNum", safePage);
        res.put("pageSize", safeSize);
        res.put("rows", pageRows);
        return res;
    }

    /**
     * 获取指定项目 8760 小时全景图表分析数据
     */
    public Map<String, Object> getChartAnalytics(Long projectId, Long taskId, Integer focusMonth, String focusDate) {
        Long resolvedId = resolveTaskId(projectId, taskId);
        if (resolvedId == null) {
            return Collections.emptyMap();
        }
        LoadSimTask task = simTaskMapper.selectById(resolvedId);
        List<LoadSimulated8760> all8760 = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, resolvedId)
                        .orderByAsc(LoadSimulated8760::getHourOfYear));

        Map<LocalDate, List<LoadSimulated8760>> byDate = all8760.stream()
                .collect(Collectors.groupingBy(LoadSimulated8760::getDataDate, TreeMap::new, Collectors.toList()));

        List<String> dateLabels = new ArrayList<>(366);
        List<BigDecimal> dailyActiveEnergy = new ArrayList<>(366);
        List<BigDecimal> dailyReactiveEnergy = new ArrayList<>(366);
        List<BigDecimal> dailyPeakPower = new ArrayList<>(366);
        List<Map<String, Object>> calendarHeatmap = new ArrayList<>(366);

        for (Map.Entry<LocalDate, List<LoadSimulated8760>> entry : byDate.entrySet()) {
            LocalDate d = entry.getKey();
            List<LoadSimulated8760> hours = entry.getValue();
            BigDecimal sumP = BigDecimal.ZERO;
            BigDecimal sumQ = BigDecimal.ZERO;
            BigDecimal peakP = BigDecimal.ZERO;
            for (LoadSimulated8760 h : hours) {
                sumP = sumP.add(h.getActivePower());
                sumQ = sumQ.add(h.getReactivePower());
                if (h.getActivePower().compareTo(peakP) > 0) {
                    peakP = h.getActivePower();
                }
            }
            LoadSimulated8760 first = hours.get(0);
            dateLabels.add(d.toString());
            dailyActiveEnergy.add(sumP.setScale(4, RoundingMode.HALF_UP));
            dailyReactiveEnergy.add(sumQ.setScale(4, RoundingMode.HALF_UP));
            dailyPeakPower.add(peakP.setScale(4, RoundingMode.HALF_UP));

            Map<String, Object> cell = new LinkedHashMap<>();
            cell.put("date", d.toString());
            cell.put("dayType", first.getDayType());
            cell.put("dataSourceType", first.getDataSourceType());
            cell.put("dailyEnergy", sumP.setScale(4, RoundingMode.HALF_UP));
            cell.put("refDates", first.getRefDates());
            calendarHeatmap.add(cell);
        }

        List<Map<String, Object>> monthlyStats = new ArrayList<>(12);
        Map<Integer, List<LoadSimulated8760>> byMonth = all8760.stream()
                .collect(Collectors.groupingBy(LoadSimulated8760::getMonthNum, TreeMap::new, Collectors.toList()));

        for (int m = 1; m <= 12; m++) {
            List<LoadSimulated8760> mRows = byMonth.getOrDefault(m, Collections.emptyList());
            BigDecimal mActive = BigDecimal.ZERO;
            BigDecimal mReactive = BigDecimal.ZERO;
            Set<LocalDate> origDays = new HashSet<>();
            Set<LocalDate> simDays = new HashSet<>();
            for (LoadSimulated8760 r : mRows) {
                mActive = mActive.add(r.getActivePower());
                mReactive = mReactive.add(r.getReactivePower());
                if ("ORIGINAL".equals(r.getDataSourceType()) || "MANUAL".equals(r.getDataSourceType())) {
                    origDays.add(r.getDataDate());
                } else {
                    simDays.add(r.getDataDate());
                }
            }
            Map<String, Object> mStat = new LinkedHashMap<>();
            mStat.put("month", m);
            mStat.put("monthLabel", m + "月");
            mStat.put("totalActiveEnergy", mActive.setScale(4, RoundingMode.HALF_UP));
            mStat.put("totalReactiveEnergy", mReactive.setScale(4, RoundingMode.HALF_UP));
            mStat.put("originalDays", origDays.size());
            mStat.put("simulatedDays", simDays.size());
            monthlyStats.add(mStat);
        }

        int targetMonth = (focusMonth != null && focusMonth >= 1 && focusMonth <= 12) ? focusMonth : 7;
        List<LoadSimulated8760> monthHourlyRows = byMonth.getOrDefault(targetMonth, Collections.emptyList());

        LocalDate targetDay = null;
        if (focusDate != null && !focusDate.trim().isEmpty()) {
            targetDay = LocalDate.parse(focusDate.trim());
        } else if (!byDate.isEmpty()) {
            LocalDate defaultJuly21 = LocalDate.of(task.getSimYear(), 7, 21);
            targetDay = byDate.containsKey(defaultJuly21) ? defaultJuly21 : byDate.keySet().iterator().next();
        }
        List<LoadSimulated8760> focusDayRows = targetDay != null
                ? byDate.getOrDefault(targetDay, Collections.emptyList())
                : Collections.emptyList();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("task", task);
        data.put("dateLabels", dateLabels);
        data.put("dailyActiveEnergy", dailyActiveEnergy);
        data.put("dailyReactiveEnergy", dailyReactiveEnergy);
        data.put("dailyPeakPower", dailyPeakPower);
        data.put("calendarHeatmap", calendarHeatmap);
        data.put("monthlyStats", monthlyStats);
        data.put("focusMonth", targetMonth);
        data.put("focusMonthHourly", monthHourlyRows);
        data.put("focusDate", targetDay != null ? targetDay.toString() : null);
        data.put("focusDayHourly", focusDayRows);
        data.put("calibrationSummary", getLatestCalibrationSummary(projectId, resolvedId));
        return data;
    }

    /**
     * 导出 8760 小时负荷表为 CSV 字节流
     * 默认导出严格为您原本的 5 列标准格式：数据日期,采样方式,时间,总有功功率(W),总无功功率(W)
     */
    public byte[] exportCsvBytes(Long projectId, Long taskId, boolean includeMeta) {
        Long resolvedId = resolveTaskId(projectId, taskId);
        if (resolvedId == null) {
            throw new IllegalArgumentException("当前项目尚未生成 8760 小时模拟数据，请先点击【立即生成 8760 小时负荷总表】！");
        }
        List<LoadSimulated8760> rows = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, resolvedId)
                        .orderByAsc(LoadSimulated8760::getHourOfYear));

        StringBuilder sb = new StringBuilder(rows.size() * 64);
        sb.append('\uFEFF');
        if (includeMeta) {
            sb.append("数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW),全年小时序数,日类型,填充方式,相近参考日期及权重\r\n");
        } else {
            sb.append("数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)\r\n");
        }

        for (LoadSimulated8760 r : rows) {
            String pStr = r.getActivePower().stripTrailingZeros().toPlainString();
            String qStr = r.getReactivePower().stripTrailingZeros().toPlainString();
            String mode = r.getSampleMode() != null ? r.getSampleMode() : "表计采样";
            String fillMethod = "ORIGINAL".equals(r.getDataSourceType()) ? "实测原值"
                    : ("MANUAL".equals(r.getDataSourceType()) ? "手动录入"
                    : ("TEMPLATE_CALIBRATED".equals(r.getDataSourceType()) ? "模板校准合成" : "时序模拟"));
            if (includeMeta) {
                sb.append(r.getDataDate()).append(',')
                  .append(mode).append(',')
                  .append(r.getTimePoint()).append(',')
                  .append(pStr).append(',')
                  .append(qStr).append(',')
                  .append(r.getHourOfYear()).append(',')
                  .append(formatDayTypeCn(r.getDayType())).append(',')
                  .append(fillMethod).append(',')
                  .append('"').append(r.getRefDates() != null ? r.getRefDates() : "").append('"')
                  .append("\r\n");
            } else {
                sb.append(r.getDataDate()).append(',')
                  .append(mode).append(',')
                  .append(r.getTimePoint()).append(',')
                  .append(pStr).append(',')
                  .append(qStr)
                  .append("\r\n");
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * 导出 8760 小时负荷表为 Excel (.xlsx) 字节流（默认严格 5 列：数据日期,采样方式,时间,总有功功率(W),总无功功率(W)）
     */
    public byte[] exportExcelBytes(Long projectId, Long taskId, boolean includeMeta) throws IOException {
        Long resolvedId = resolveTaskId(projectId, taskId);
        if (resolvedId == null) {
            throw new IllegalArgumentException("当前项目尚未生成 8760 小时模拟数据，请先点击【立即生成 8760 小时负荷总表】！");
        }
        List<LoadSimulated8760> rows = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, resolvedId)
                        .orderByAsc(LoadSimulated8760::getHourOfYear));

        try (SXSSFWorkbook workbook = new SXSSFWorkbook(500);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("8760小时电力负荷表");

            String[] headers = includeMeta
                    ? new String[]{"数据日期", "采样方式", "时间", "总有功功率(kW)", "总无功功率(kW)", "全年小时序数", "日类型", "填充方式", "参考相近日期"}
                    : new String[]{"数据日期", "采样方式", "时间", "总有功功率(kW)", "总无功功率(kW)"};

            Row headerRow = sheet.createRow(0);
            for (int c = 0; c < headers.length; c++) {
                Cell cell = headerRow.createCell(c);
                cell.setCellValue(headers[c]);
            }

            int rowIdx = 1;
            for (LoadSimulated8760 r : rows) {
                Row row = sheet.createRow(rowIdx++);
                String mode = r.getSampleMode() != null ? r.getSampleMode() : "表计采样";
                String fillMethod = "ORIGINAL".equals(r.getDataSourceType()) ? "实测原值"
                        : ("MANUAL".equals(r.getDataSourceType()) ? "手动录入"
                        : ("TEMPLATE_CALIBRATED".equals(r.getDataSourceType()) ? "模板校准合成" : "时序模拟"));
                row.createCell(0).setCellValue(r.getDataDate().toString());
                row.createCell(1).setCellValue(mode);
                row.createCell(2).setCellValue(r.getTimePoint());
                row.createCell(3).setCellValue(r.getActivePower().doubleValue());
                row.createCell(4).setCellValue(r.getReactivePower().doubleValue());
                if (includeMeta) {
                    row.createCell(5).setCellValue(r.getHourOfYear());
                    row.createCell(6).setCellValue(formatDayTypeCn(r.getDayType()));
                    row.createCell(7).setCellValue(fillMethod);
                    row.createCell(8).setCellValue(r.getRefDates() != null ? r.getRefDates() : "");
                }
            }
            ExcelWatermarkHelper.apply(workbook, coreRuntime);
            workbook.write(out);
            return out.toByteArray();
        }
    }

    private LambdaQueryWrapper<LoadSimulated8760> buildFilterWrapper(
            Long taskId, Integer monthNum, String dataDate, String dayType, String dataSourceType) {
        return buildFilterWrapper(taskId, monthNum, dataDate, dayType, dataSourceType, true);
    }

    private LambdaQueryWrapper<LoadSimulated8760> buildFilterWrapper(
            Long taskId, Integer monthNum, String dataDate, String dayType, String dataSourceType, boolean ordered) {
        LambdaQueryWrapper<LoadSimulated8760> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(LoadSimulated8760::getSimTaskId, taskId);
        if (monthNum != null && monthNum >= 1 && monthNum <= 12) {
            wrapper.eq(LoadSimulated8760::getMonthNum, monthNum);
        }
        if (dataDate != null && !dataDate.trim().isEmpty()) {
            wrapper.eq(LoadSimulated8760::getDataDate, LocalDate.parse(dataDate.trim()));
        }
        if (dayType != null && !dayType.trim().isEmpty()) {
            wrapper.eq(LoadSimulated8760::getDayType, dayType.trim());
        }
        if (dataSourceType != null && !dataSourceType.trim().isEmpty()) {
            wrapper.eq(LoadSimulated8760::getDataSourceType, dataSourceType.trim());
        }
        if (ordered) {
            wrapper.orderByAsc(LoadSimulated8760::getHourOfYear);
        }
        return wrapper;
    }

    private String formatDayTypeCn(String dayType) {
        if ("WORKDAY".equals(dayType)) {
            return "工作日";
        }
        if ("VACATION".equals(dayType)) {
            return "寒暑假";
        }
        return "非工作日";
    }
}
