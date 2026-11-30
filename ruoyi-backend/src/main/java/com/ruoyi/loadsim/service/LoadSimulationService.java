package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.license.ExcelWatermarkHelper;
import com.ruoyi.loadsim.algorithm.TimeSeriesSimulationEngine;
import com.ruoyi.loadsim.domain.*;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.mapper.LoadSimTaskMapper;
import com.ruoyi.loadsim.mapper.LoadSimulated8760Mapper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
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

    private final TimeSeriesSimulationEngine simulationEngine;
    private final LoadAggregationService aggregationService;
    private final CalendarService calendarService;
    private final LoadProjectMapper projectMapper;
    private final LoadSimTaskMapper simTaskMapper;
    private final LoadSimulated8760Mapper simulated8760Mapper;
    private final ManualDayDataService manualDayDataService;
    private final JdbcTemplate jdbcTemplate;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CoreRuntime coreRuntime;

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
        Map<LocalDate, String> calendarMap = new HashMap<>(calendarService.ensureAndGetYearCalendarMap(projectId, year));
        // 合并实测数据所属年份的日历（如2025年实测数据用于2026年跨年同月参考）
        knownMap.keySet().stream()
                .map(LocalDate::getYear)
                .distinct()
                .filter(y -> y != year)
                .forEach(y -> calendarMap.putAll(calendarService.ensureAndGetYearCalendarMap(projectId, y)));

        LoadProject proj = projectMapper.selectById(projectId);
        if (request.getSceneType() == null || request.getSceneType().trim().isEmpty()) {
            request.setSceneType(proj != null && proj.getSceneType() != null ? proj.getSceneType() : "GENERAL");
        }
        String projPrefix = proj != null ? (proj.getProjectName() + " - ") : "";

        // 创建任务记录
        LoadSimTask task = new LoadSimTask();
        task.setProjectId(projectId);
        String defaultName = projPrefix + year + "年8760小时模拟 [" + alg + ", K=" + k + "]";
        task.setTaskName(request.getTaskName() != null && !request.getTaskName().trim().isEmpty()
                ? request.getTaskName().trim() : defaultName);
        task.setSimYear(year);
        task.setAlgorithmCode(alg);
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

        // 调用高级时序模拟引擎生成 8760 条记录
        // 默认 BY_DATE_DIRECT：按每日实际在运表计汇聚值模拟（适配一主一备切换或交替运行表计）；
        // 若选择 PER_METER_INDEPENDENT：每块表计独立补全 365 天后再叠加（适配多块同时并网但缺测的表计）
        Map<LocalDate, List<Double>> manualDayMap = manualDayDataService.getManualDayMap(projectId);
        String meterMode = request.getMultiMeterMode() != null ? request.getMultiMeterMode() : "BY_DATE_DIRECT";
        List<LoadSimulated8760> rows;
        if ("PER_METER_INDEPENDENT".equalsIgnoreCase(meterMode)) {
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

        // 若用户指定了供电局目标年总用电量校准值 (targetAnnualEnergy > 0)，对模拟数据进行总量约束校准
        if (request.getTargetAnnualEnergy() != null && request.getTargetAnnualEnergy() > 0) {
            calibrateToTargetAnnualEnergy(rows, request.getTargetAnnualEnergy());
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

        if (moduleConfigService != null) {
            moduleConfigService.markModulesStale(
                    projectId,
                    Arrays.asList("PV_STORAGE", "ROOFTOP_PV"),
                    "8760 全年负荷模拟任务(#" + task.getTaskId() + ")已重新生成，建议重算光储与屋面方案");
        }
        return task;
    }

    /**
     * 按供电局目标全年总电量校准：始终保持手动录入日(MANUAL)原值不变，优先缩放模拟补全日，
     * 若模拟部分无法单独承担校准，则对非手动录入日(模拟日+实测日)等比缩放
     */
    private void calibrateToTargetAnnualEnergy(List<LoadSimulated8760> rows, double targetAnnualEnergy) {
        double manualSum = 0.0;
        double origSum = 0.0;
        double simSum = 0.0;
        for (LoadSimulated8760 r : rows) {
            double p = r.getActivePower() != null ? r.getActivePower().doubleValue() : 0.0;
            if ("MANUAL".equals(r.getDataSourceType())) {
                manualSum += p;
            } else if ("ORIGINAL".equals(r.getDataSourceType())) {
                origSum += p;
            } else {
                simSum += p;
            }
        }
        double fixedSum = manualSum + origSum;
        double totalSum = fixedSum + simSum;
        if (totalSum <= 1e-9) {
            return;
        }
        // 若模拟部分可单独承担校准且缩放比在合理区间 [0.15, 5.0]，则保持 ORIGINAL/MANUAL 原值不变，仅缩放模拟日
        if (simSum > 1e-6 && targetAnnualEnergy > fixedSum) {
            double simScale = (targetAnnualEnergy - fixedSum) / simSum;
            if (simScale >= 0.15 && simScale <= 5.0) {
                BigDecimal factor = BigDecimal.valueOf(simScale);
                for (LoadSimulated8760 r : rows) {
                    if (!"ORIGINAL".equals(r.getDataSourceType()) && !"MANUAL".equals(r.getDataSourceType())) {
                        r.setActivePower(r.getActivePower().multiply(factor).setScale(6, RoundingMode.HALF_UP));
                        r.setReactivePower(r.getReactivePower().multiply(factor).setScale(6, RoundingMode.HALF_UP));
                    }
                }
                return;
            }
        }
        // 即使触发极端目标电量缩放，手动录入日(MANUAL)依然保持最高优先级原值豁免缩放，仅缩放非 MANUAL 日
        double nonManualSum = origSum + simSum;
        if (nonManualSum > 1e-6 && targetAnnualEnergy > manualSum) {
            BigDecimal nonManualFactor = BigDecimal.valueOf((targetAnnualEnergy - manualSum) / nonManualSum);
            for (LoadSimulated8760 r : rows) {
                if (!"MANUAL".equals(r.getDataSourceType())) {
                    r.setActivePower(r.getActivePower().multiply(nonManualFactor).setScale(6, RoundingMode.HALF_UP));
                    r.setReactivePower(r.getReactivePower().multiply(nonManualFactor).setScale(6, RoundingMode.HALF_UP));
                }
            }
        }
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
                    : ("MANUAL".equals(r.getDataSourceType()) ? "手动录入" : "时序模拟");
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
                        : ("MANUAL".equals(r.getDataSourceType()) ? "手动录入" : "时序模拟");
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
