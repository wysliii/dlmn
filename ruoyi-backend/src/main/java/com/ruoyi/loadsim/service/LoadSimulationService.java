package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
    private final JdbcTemplate jdbcTemplate;

    public LoadSimulationService(
            TimeSeriesSimulationEngine simulationEngine,
            LoadAggregationService aggregationService,
            CalendarService calendarService,
            LoadProjectMapper projectMapper,
            LoadSimTaskMapper simTaskMapper,
            LoadSimulated8760Mapper simulated8760Mapper,
            JdbcTemplate jdbcTemplate) {
        this.simulationEngine = simulationEngine;
        this.aggregationService = aggregationService;
        this.calendarService = calendarService;
        this.projectMapper = projectMapper;
        this.simTaskMapper = simTaskMapper;
        this.simulated8760Mapper = simulated8760Mapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 按项目执行全年 8760 小时负荷模拟并批量写入单表 load_simulated_8760
     */
    @Transactional(rollbackFor = Exception.class)
    public LoadSimTask generate8760Simulation(SimulationRequestDto request) {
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
        Map<LocalDate, String> calendarMap = calendarService.ensureAndGetYearCalendarMap(year);

        LoadProject proj = projectMapper.selectById(projectId);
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
        simTaskMapper.insert(task);

        // 调用高级时序模拟引擎生成 8760 条记录
        List<LoadSimulated8760> rows = simulationEngine.simulateYear8760(
                task.getTaskId(), request, knownMap, calendarMap);

        // 使用 JDBC 批处理高速写入 8760 条记录
        batchInsert8760Rows(rows);

        // 统计全年指标并更新任务主表
        Set<LocalDate> originalDates = new HashSet<>();
        Set<LocalDate> simDates = new HashSet<>();
        BigDecimal totalEnergy = BigDecimal.ZERO;
        BigDecimal peakPower = BigDecimal.ZERO;

        for (LoadSimulated8760 r : rows) {
            if ("ORIGINAL".equals(r.getDataSourceType())) {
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

        return task;
    }

    private void batchInsert8760Rows(final List<LoadSimulated8760> rows) {
        String sql = "INSERT INTO load_simulated_8760 (" +
                "project_id, sim_task_id, sim_year, hour_of_year, data_date, month_num, day_type, " +
                "sample_mode, time_point, hour_index, active_power, reactive_power, " +
                "data_source_type, ref_dates, algorithm_used" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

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
            }

            @Override
            public int getBatchSize() {
                return rows.size();
            }
        });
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
            if (t != null && (projectId == null || projectId.equals(t.getProjectId()))) {
                return taskId;
            }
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

        LambdaQueryWrapper<LoadSimulated8760> wrapper = buildFilterWrapper(
                resolvedId, monthNum, dataDate, dayType, dataSourceType);

        List<LoadSimulated8760> allMatched = simulated8760Mapper.selectList(wrapper);
        int total = allMatched.size();
        int fromIndex = Math.max(0, (pageNum - 1) * pageSize);
        int toIndex = Math.min(total, fromIndex + pageSize);
        List<LoadSimulated8760> pageRows = fromIndex < total
                ? allMatched.subList(fromIndex, toIndex)
                : Collections.emptyList();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("projectId", projectId);
        res.put("taskId", resolvedId);
        res.put("total", total);
        res.put("pageNum", pageNum);
        res.put("pageSize", pageSize);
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
                if ("ORIGINAL".equals(r.getDataSourceType())) {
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
            sb.append("数据日期,采样方式,时间,总有功功率(W),总无功功率(W),全年小时序数,日类型,填充方式,相近参考日期及权重\r\n");
        } else {
            sb.append("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\r\n");
        }

        for (LoadSimulated8760 r : rows) {
            String pStr = r.getActivePower().stripTrailingZeros().toPlainString();
            String qStr = r.getReactivePower().stripTrailingZeros().toPlainString();
            if (includeMeta) {
                sb.append(r.getDataDate()).append(',')
                  .append("表计采样").append(',')
                  .append(r.getTimePoint()).append(',')
                  .append(pStr).append(',')
                  .append(qStr).append(',')
                  .append(r.getHourOfYear()).append(',')
                  .append("WORKDAY".equals(r.getDayType()) ? "工作日" : "非工作日").append(',')
                  .append("ORIGINAL".equals(r.getDataSourceType()) ? "实测原值" : "时序模拟").append(',')
                  .append('"').append(r.getRefDates() != null ? r.getRefDates() : "").append('"')
                  .append("\r\n");
            } else {
                sb.append(r.getDataDate()).append(',')
                  .append("表计采样").append(',')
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
                    ? new String[]{"数据日期", "采样方式", "时间", "总有功功率(W)", "总无功功率(W)", "全年小时序数", "日类型", "填充方式", "参考相近日期"}
                    : new String[]{"数据日期", "采样方式", "时间", "总有功功率(W)", "总无功功率(W)"};

            Row headerRow = sheet.createRow(0);
            for (int c = 0; c < headers.length; c++) {
                Cell cell = headerRow.createCell(c);
                cell.setCellValue(headers[c]);
            }

            int rowIdx = 1;
            for (LoadSimulated8760 r : rows) {
                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(r.getDataDate().toString());
                row.createCell(1).setCellValue("表计采样");
                row.createCell(2).setCellValue(r.getTimePoint());
                row.createCell(3).setCellValue(r.getActivePower().doubleValue());
                row.createCell(4).setCellValue(r.getReactivePower().doubleValue());
                if (includeMeta) {
                    row.createCell(5).setCellValue(r.getHourOfYear());
                    row.createCell(6).setCellValue("WORKDAY".equals(r.getDayType()) ? "工作日" : "非工作日");
                    row.createCell(7).setCellValue("ORIGINAL".equals(r.getDataSourceType()) ? "实测原值" : "时序模拟");
                    row.createCell(8).setCellValue(r.getRefDates() != null ? r.getRefDates() : "");
                }
            }
            workbook.write(out);
            return out.toByteArray();
        }
    }

    private LambdaQueryWrapper<LoadSimulated8760> buildFilterWrapper(
            Long taskId, Integer monthNum, String dataDate, String dayType, String dataSourceType) {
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
        wrapper.orderByAsc(LoadSimulated8760::getHourOfYear);
        return wrapper;
    }
}
