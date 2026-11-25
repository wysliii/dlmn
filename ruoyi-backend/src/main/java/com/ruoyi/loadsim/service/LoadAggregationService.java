package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.LoadAggregatedData;
import com.ruoyi.loadsim.domain.LoadImportBatch;
import com.ruoyi.loadsim.domain.LoadQualityIssue;
import com.ruoyi.loadsim.domain.LoadRawData;
import com.ruoyi.loadsim.domain.ManualDayData;
import com.ruoyi.loadsim.mapper.LoadAggregatedDataMapper;
import com.ruoyi.loadsim.mapper.LoadImportBatchMapper;
import com.ruoyi.loadsim.mapper.LoadQualityIssueMapper;
import com.ruoyi.loadsim.mapper.LoadRawDataMapper;
import com.ruoyi.loadsim.mapper.ManualDayDataMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 同一时刻多表负荷数据累加汇总服务（按项目 projectId 独立隔离汇总）
 */
@Service
public class LoadAggregationService {

    private final LoadRawDataMapper rawDataMapper;
    private final LoadAggregatedDataMapper aggregatedDataMapper;
    private final LoadImportBatchMapper batchMapper;
    private final ManualDayDataMapper manualDayDataMapper;
    private final CalendarService calendarService;
    private final LoadQualityIssueMapper qualityIssueMapper;

    @Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired(required = false)
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @Autowired
    public LoadAggregationService(
            LoadRawDataMapper rawDataMapper,
            LoadAggregatedDataMapper aggregatedDataMapper,
            LoadImportBatchMapper batchMapper,
            ManualDayDataMapper manualDayDataMapper,
            CalendarService calendarService,
            LoadQualityIssueMapper qualityIssueMapper) {
        this.rawDataMapper = rawDataMapper;
        this.aggregatedDataMapper = aggregatedDataMapper;
        this.batchMapper = batchMapper;
        this.manualDayDataMapper = manualDayDataMapper;
        this.calendarService = calendarService;
        this.qualityIssueMapper = qualityIssueMapper;
    }

    /**
     * 将指定项目下所有原始负荷表中【同一日期、同一时刻 (00:00~23:00)】的有功功率和无功功率相加，生成该项目总用电负荷
     * 并在聚合时把手动录入的单日数据(manual_day_data)并入对应日期的原始数据集合
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> aggregateProjectSameTimePoints(Long projectId) {
        Long pid = projectId != null ? projectId : 1L;
        List<LoadRawData> allRaw = rawDataMapper.selectList(
                new LambdaQueryWrapper<LoadRawData>()
                        .eq(LoadRawData::getProjectId, pid)
                        .orderByAsc(LoadRawData::getDataDate, LoadRawData::getHourIndex));

        List<ManualDayData> manualDays = manualDayDataMapper.selectList(
                new LambdaQueryWrapper<ManualDayData>()
                        .eq(ManualDayData::getProjectId, pid)
                        .orderByAsc(ManualDayData::getDataDate));

        // 保留既有日期的质量处置状态（例如已人工剔除或已修复），避免重算汇聚时丢失
        List<LoadAggregatedData> existingAgg = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid));
        Map<LocalDate, String> existingQualityByDate = new HashMap<>();
        Map<LocalDate, List<LoadAggregatedData>> fixedRowsByDate = new HashMap<>();
        for (LoadAggregatedData row : existingAgg) {
            if (row.getQualityStatus() != null && !"NORMAL".equals(row.getQualityStatus())) {
                existingQualityByDate.putIfAbsent(row.getDataDate(), row.getQualityStatus());
            }
            if ("FIXED".equals(row.getQualityStatus())) {
                fixedRowsByDate.computeIfAbsent(row.getDataDate(), k -> new ArrayList<>()).add(row);
            }
        }
        // 记录各日期原始上传数据的最新时间；若在典型日修复之后无新原始数据覆盖，则保留24小时修复曲线
        Map<LocalDate, Date> latestRawTimeByDate = new HashMap<>();
        for (LoadRawData raw : allRaw) {
            if (raw.getDataDate() != null && raw.getCreateTime() != null) {
                latestRawTimeByDate.merge(raw.getDataDate(), raw.getCreateTime(),
                        (a, b) -> b.after(a) ? b : a);
            }
        }

        // 仅清空当前项目下的旧汇总表并重新生成
        aggregatedDataMapper.delete(
                new LambdaQueryWrapper<LoadAggregatedData>().eq(LoadAggregatedData::getProjectId, pid));

        if (allRaw.isEmpty() && manualDays.isEmpty()) {
            if (qualityIssueMapper != null) {
                qualityIssueMapper.delete(new LambdaQueryWrapper<LoadQualityIssue>()
                        .eq(LoadQualityIssue::getProjectId, pid));
            }
            Map<String, Object> emptyRes = new LinkedHashMap<>();
            emptyRes.put("projectId", pid);
            emptyRes.put("aggregatedDays", 0);
            emptyRes.put("aggregatedHours", 0);
            emptyRes.put("totalActiveEnergyWh", BigDecimal.ZERO);
            return emptyRes;
        }

        // 把手动数据转换为 24 个点的 LoadRawData 记录并入对应日期的集合
        Date now = new Date();
        List<LoadRawData> combinedRaw = new ArrayList<>(allRaw);
        Set<LocalDate> manualDateSet = new HashSet<>();
        for (ManualDayData m : manualDays) {
            manualDateSet.add(m.getDataDate());
            List<Double> values = m.parseHourlyValuesList();
            for (int h = 0; h < 24 && h < values.size(); h++) {
                LoadRawData r = new LoadRawData();
                r.setProjectId(pid);
                r.setBatchId(-1L);
                r.setMeterCode("MANUAL_METER");
                r.setSourceFile("手动录入数据");
                r.setDataDate(m.getDataDate());
                r.setSampleMode("手工录入");
                r.setTimePoint(String.format("%02d:00", h));
                r.setHourIndex(h);
                r.setActivePower(BigDecimal.valueOf(values.get(h)));
                r.setReactivePower(BigDecimal.valueOf(values.get(h) * 0.15));
                r.setSampleCount(1);
                r.setCreateTime(m.getCreateTime() != null ? m.getCreateTime() : now);
                combinedRaw.add(r);
            }
        }

        // 按 dataDate -> hourIndex 分组累加
        Map<LocalDate, Map<Integer, List<LoadRawData>>> grouped = new TreeMap<>();
        for (LoadRawData row : combinedRaw) {
            // 若某天录入了手动数据，在缺失日补全/合并时优先采用手动提供的完整日数据替代
            if (manualDateSet.contains(row.getDataDate()) && !"MANUAL_METER".equals(row.getMeterCode())) {
                continue;
            }
            grouped.computeIfAbsent(row.getDataDate(), k -> new TreeMap<>())
                   .computeIfAbsent(row.getHourIndex(), k -> new ArrayList<>())
                   .add(row);
        }

        int totalHours = 0;
        BigDecimal totalActiveEnergy = BigDecimal.ZERO;
        List<LoadAggregatedData> toInsert = new ArrayList<>();

        for (Map.Entry<LocalDate, Map<Integer, List<LoadRawData>>> dayEntry : grouped.entrySet()) {
            LocalDate date = dayEntry.getKey();
            Map<Integer, List<LoadRawData>> hourMap = dayEntry.getValue();
            int completeFlag = hourMap.size() >= 24 ? 1 : 0;
            boolean isManualDay = manualDateSet.contains(date);
            String preservedStatus = isManualDay ? "NORMAL" : existingQualityByDate.getOrDefault(date, "NORMAL");

            List<LoadAggregatedData> fixedRows = fixedRowsByDate.get(date);
            if (!isManualDay && "FIXED".equals(preservedStatus) && fixedRows != null && fixedRows.size() >= 24) {
                Date fixedTime = fixedRows.get(0).getUpdateTime();
                Date newerRawTime = latestRawTimeByDate.get(date);
                boolean hasNewerRaw = fixedTime != null && newerRawTime != null && newerRawTime.after(fixedTime);
                if (!hasNewerRaw) {
                    fixedRows.sort(Comparator.comparingInt(LoadAggregatedData::getHourIndex));
                    for (LoadAggregatedData oldFixed : fixedRows) {
                        LoadAggregatedData copy = new LoadAggregatedData();
                        copy.setProjectId(pid);
                        copy.setDataDate(date);
                        copy.setSampleMode(oldFixed.getSampleMode() != null ? oldFixed.getSampleMode() : "典型日修复");
                        copy.setTimePoint(oldFixed.getTimePoint());
                        copy.setHourIndex(oldFixed.getHourIndex());
                        copy.setTotalActivePower(oldFixed.getTotalActivePower());
                        copy.setTotalReactivePower(oldFixed.getTotalReactivePower());
                        copy.setSourceTableCount(oldFixed.getSourceTableCount() != null ? oldFixed.getSourceTableCount() : 1);
                        copy.setIsCompleteDay(1);
                        copy.setQualityStatus("FIXED");
                        copy.setUpdateTime(fixedTime != null ? fixedTime : now);
                        copy.setDelFlag("0");
                        copy.setDelToken(0L);
                        toInsert.add(copy);
                        totalHours++;
                        if (copy.getTotalActivePower() != null) {
                            totalActiveEnergy = totalActiveEnergy.add(copy.getTotalActivePower());
                        }
                    }
                    continue;
                }
            }

            for (Map.Entry<Integer, List<LoadRawData>> hourEntry : hourMap.entrySet()) {
                int hourIdx = hourEntry.getKey();
                List<LoadRawData> cells = hourEntry.getValue();

                // 按表计编码(meterCode)去重：同表计同日同时刻优先保留采样点更多(更细粒度)或最新批次记录；不同表计相加
                Map<String, LoadRawData> bestByMeter = new LinkedHashMap<>();
                for (LoadRawData cell : cells) {
                    String mCode = (cell.getMeterCode() != null && !cell.getMeterCode().trim().isEmpty())
                            ? cell.getMeterCode().trim()
                            : "DEFAULT_METER";
                    LoadRawData prev = bestByMeter.get(mCode);
                    if (prev == null || isBetterSample(cell, prev)) {
                        bestByMeter.put(mCode, cell);
                    }
                }

                BigDecimal sumActive = BigDecimal.ZERO;
                BigDecimal sumReactive = BigDecimal.ZERO;
                for (LoadRawData cell : bestByMeter.values()) {
                    if (cell.getActivePower() != null) {
                        sumActive = sumActive.add(cell.getActivePower());
                    }
                    if (cell.getReactivePower() != null) {
                        sumReactive = sumReactive.add(cell.getReactivePower());
                    }
                }

                LoadAggregatedData agg = new LoadAggregatedData();
                agg.setProjectId(pid);
                agg.setDataDate(date);
                agg.setSampleMode(isManualDay ? "手工录入" : "表计采样");
                agg.setTimePoint(String.format("%02d:00", hourIdx));
                agg.setHourIndex(hourIdx);
                agg.setTotalActivePower(sumActive.setScale(6, RoundingMode.HALF_UP));
                agg.setTotalReactivePower(sumReactive.setScale(6, RoundingMode.HALF_UP));
                agg.setSourceTableCount(bestByMeter.size());
                agg.setIsCompleteDay(completeFlag);
                agg.setQualityStatus(preservedStatus);
                agg.setUpdateTime(now);
                agg.setDelFlag("0");
                agg.setDelToken(0L);

                toInsert.add(agg);
                totalHours++;
                totalActiveEnergy = totalActiveEnergy.add(sumActive);
            }
        }

        batchInsertAggregatedRows(toInsert);

        // 清理已不存在日期（如批次/手动日被删除）或已被手动数据覆盖的遗留质量告警记录
        cleanupObsoleteQualityIssues(pid, grouped.keySet(), manualDateSet);

        if (moduleConfigService != null) {
            moduleConfigService.markModulesStale(
                    pid,
                    Arrays.asList("PV_STORAGE", "ROOFTOP_PV"),
                    "原始电力负荷或手工单日负荷已重新汇聚，建议重算光储与屋面方案");
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("projectId", pid);
        summary.put("aggregatedDays", grouped.size());
        summary.put("aggregatedHours", totalHours);
        summary.put("totalActiveEnergyWh", totalActiveEnergy.setScale(4, RoundingMode.HALF_UP));
        summary.put("dates", grouped.keySet());
        return summary;
    }

    private void batchInsertAggregatedRows(final List<LoadAggregatedData> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        if (jdbcTemplate == null) {
            for (LoadAggregatedData row : rows) {
                aggregatedDataMapper.insert(row);
            }
            return;
        }
        String sql = "INSERT INTO load_aggregated_data (" +
                "project_id, data_date, sample_mode, time_point, hour_index, " +
                "total_active_power, total_reactive_power, source_table_count, is_complete_day, " +
                "quality_status, update_time, del_flag, del_token" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        jdbcTemplate.batchUpdate(sql, new org.springframework.jdbc.core.BatchPreparedStatementSetter() {
            @Override
            public void setValues(java.sql.PreparedStatement ps, int i) throws java.sql.SQLException {
                LoadAggregatedData r = rows.get(i);
                ps.setLong(1, r.getProjectId());
                ps.setDate(2, java.sql.Date.valueOf(r.getDataDate()));
                ps.setString(3, r.getSampleMode());
                ps.setString(4, r.getTimePoint());
                ps.setInt(5, r.getHourIndex());
                ps.setBigDecimal(6, r.getTotalActivePower());
                ps.setBigDecimal(7, r.getTotalReactivePower());
                ps.setInt(8, r.getSourceTableCount() != null ? r.getSourceTableCount() : 1);
                ps.setInt(9, r.getIsCompleteDay() != null ? r.getIsCompleteDay() : 1);
                ps.setString(10, r.getQualityStatus());
                ps.setTimestamp(11, r.getUpdateTime() != null ? new java.sql.Timestamp(r.getUpdateTime().getTime()) : new java.sql.Timestamp(System.currentTimeMillis()));
                ps.setString(12, "0");
                ps.setLong(13, 0L);
            }

            @Override
            public int getBatchSize() {
                return rows.size();
            }
        });
    }

    private void cleanupObsoleteQualityIssues(Long pid, Set<LocalDate> activeDates, Set<LocalDate> manualDates) {
        if (qualityIssueMapper == null) {
            return;
        }
        List<LoadQualityIssue> issues = qualityIssueMapper.selectList(
                new LambdaQueryWrapper<LoadQualityIssue>().eq(LoadQualityIssue::getProjectId, pid));
        for (LoadQualityIssue issue : issues) {
            LocalDate d = issue.getDataDate();
            if (d == null) {
                continue;
            }
            if (!activeDates.contains(d) || manualDates.contains(d)) {
                qualityIssueMapper.deleteById(issue.getIssueId());
            }
        }
    }

    /**
     * 获取指定项目已聚合日期的按日统计概览及明细
     */
    public Map<String, Object> getAggregationOverview(Long projectId, String filterDate) {
        Long pid = projectId != null ? projectId : 1L;
        List<LoadAggregatedData> allAgg = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid)
                        .orderByAsc(LoadAggregatedData::getDataDate, LoadAggregatedData::getHourIndex));

        Map<LocalDate, List<LoadAggregatedData>> byDate = allAgg.stream()
                .collect(Collectors.groupingBy(LoadAggregatedData::getDataDate, TreeMap::new, Collectors.toList()));

        List<Map<String, Object>> dailySummaries = new ArrayList<>();
        Map<Integer, Map<LocalDate, String>> yearCalCache = new HashMap<>();

        for (Map.Entry<LocalDate, List<LoadAggregatedData>> entry : byDate.entrySet()) {
            LocalDate d = entry.getKey();
            List<LoadAggregatedData> hours = entry.getValue();
            Map<LocalDate, String> calMap = yearCalCache.computeIfAbsent(
                    d.getYear(), y -> calendarService.ensureAndGetYearCalendarMap(pid, y));

            BigDecimal sumP = BigDecimal.ZERO;
            BigDecimal sumQ = BigDecimal.ZERO;
            BigDecimal maxP = BigDecimal.ZERO;
            int maxTableCount = 1;
            for (LoadAggregatedData h : hours) {
                sumP = sumP.add(h.getTotalActivePower());
                sumQ = sumQ.add(h.getTotalReactivePower());
                if (h.getTotalActivePower().compareTo(maxP) > 0) {
                    maxP = h.getTotalActivePower();
                }
                if (h.getSourceTableCount() != null && h.getSourceTableCount() > maxTableCount) {
                    maxTableCount = h.getSourceTableCount();
                }
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("dataDate", d.toString());
            item.put("month", d.getMonthValue());
            item.put("dayType", calMap.getOrDefault(d, "WORKDAY"));
            item.put("sampleMode", hours.get(0).getSampleMode() != null ? hours.get(0).getSampleMode() : "表计采样");
            item.put("hourCount", hours.size());
            item.put("sourceTableCount", maxTableCount);
            item.put("qualityStatus", hours.get(0).getQualityStatus() != null ? hours.get(0).getQualityStatus() : "NORMAL");
            item.put("dailyActiveEnergy", sumP.setScale(4, RoundingMode.HALF_UP));
            item.put("dailyReactiveEnergy", sumQ.setScale(4, RoundingMode.HALF_UP));
            item.put("peakActivePower", maxP.setScale(4, RoundingMode.HALF_UP));
            dailySummaries.add(item);
        }

        LocalDate targetDate = null;
        if (filterDate != null && !filterDate.trim().isEmpty()) {
            LocalDate requested = LocalDate.parse(filterDate.trim());
            if (byDate.containsKey(requested)) {
                targetDate = requested;
            }
        }
        if (targetDate == null && !byDate.isEmpty()) {
            targetDate = byDate.keySet().iterator().next();
        }

        List<LoadAggregatedData> selectedDateAgg = targetDate != null
                ? byDate.getOrDefault(targetDate, Collections.emptyList())
                : Collections.emptyList();

        List<Map<String, Object>> subTableSeries = new ArrayList<>();
        if (targetDate != null) {
            List<ManualDayData> manualDays = manualDayDataMapper.selectList(
                    new LambdaQueryWrapper<ManualDayData>()
                            .eq(ManualDayData::getProjectId, pid)
                            .eq(ManualDayData::getDataDate, targetDate));
            if (!manualDays.isEmpty()) {
                ManualDayData m = manualDays.get(0);
                Map<String, Object> series = new LinkedHashMap<>();
                series.put("batchId", -1L);
                series.put("name", "手动录入数据集" + (m.getRemark() != null ? " (" + m.getRemark() + ")" : ""));
                List<LoadRawData> mRows = new ArrayList<>();
                List<Double> vals = m.parseHourlyValuesList();
                for (int h = 0; h < 24 && h < vals.size(); h++) {
                    LoadRawData r = new LoadRawData();
                    r.setProjectId(pid);
                    r.setBatchId(-1L);
                    r.setMeterCode("MANUAL_METER");
                    r.setSourceFile("手动录入数据");
                    r.setDataDate(targetDate);
                    r.setSampleMode("手工录入");
                    r.setTimePoint(String.format("%02d:00", h));
                    r.setHourIndex(h);
                    r.setActivePower(BigDecimal.valueOf(vals.get(h)));
                    r.setReactivePower(BigDecimal.valueOf(vals.get(h) * 0.15));
                    mRows.add(r);
                }
                series.put("records", mRows);
                subTableSeries.add(series);
            } else {
                List<LoadRawData> rawOnDate = rawDataMapper.selectList(
                        new LambdaQueryWrapper<LoadRawData>()
                                .eq(LoadRawData::getProjectId, pid)
                                .eq(LoadRawData::getDataDate, targetDate)
                                .orderByAsc(LoadRawData::getBatchId, LoadRawData::getHourIndex));
                Map<Long, List<LoadRawData>> byBatch = rawOnDate.stream()
                        .collect(Collectors.groupingBy(LoadRawData::getBatchId, LinkedHashMap::new, Collectors.toList()));
                for (Map.Entry<Long, List<LoadRawData>> bEntry : byBatch.entrySet()) {
                    LoadImportBatch batch = batchMapper.selectById(bEntry.getKey());
                    Map<String, Object> series = new LinkedHashMap<>();
                    series.put("batchId", bEntry.getKey());
                    series.put("name", batch != null ? (batch.getMeterName() + " (" + batch.getFileName() + ")") : ("批次#" + bEntry.getKey()));
                    series.put("records", bEntry.getValue());
                    subTableSeries.add(series);
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("projectId", pid);
        result.put("dailySummaries", dailySummaries);
        result.put("selectedDate", targetDate != null ? targetDate.toString() : null);
        result.put("selectedDateAggregated", selectedDateAgg);
        result.put("selectedDateSubTables", subTableSeries);
        return result;
    }

    private boolean isBetterSample(LoadRawData candidate, LoadRawData current) {
        int candCount = candidate.getSampleCount() != null ? candidate.getSampleCount() : 1;
        int currCount = current.getSampleCount() != null ? current.getSampleCount() : 1;
        if (candCount != currCount) {
            return candCount > currCount;
        }
        long candBatch = candidate.getBatchId() != null ? candidate.getBatchId() : 0L;
        long currBatch = current.getBatchId() != null ? current.getBatchId() : 0L;
        return candBatch >= currBatch;
    }

    /**
     * 按表计编码分别获取干净/实测负荷映射，供多表计独立补全后再累加的 8760 模拟使用
     */
    public Map<String, Map<LocalDate, Map<Integer, LoadAggregatedData>>> getPerMeterKnownMaps(Long projectId) {
        Long pid = projectId != null ? projectId : 1L;
        List<LoadRawData> allRaw = rawDataMapper.selectList(
                new LambdaQueryWrapper<LoadRawData>()
                        .eq(LoadRawData::getProjectId, pid)
                        .orderByAsc(LoadRawData::getDataDate, LoadRawData::getHourIndex));

        if (allRaw.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<LocalDate, String> dateQuality = new HashMap<>();
        List<LoadAggregatedData> allAgg = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid));
        for (LoadAggregatedData agg : allAgg) {
            if (agg.getQualityStatus() != null) {
                dateQuality.putIfAbsent(agg.getDataDate(), agg.getQualityStatus());
            }
        }

        // 先按 meterCode -> dataDate -> hourIndex 去重保留最佳采样
        Map<String, Map<LocalDate, Map<Integer, LoadRawData>>> bestRaw = new LinkedHashMap<>();
        for (LoadRawData row : allRaw) {
            String mCode = (row.getMeterCode() != null && !row.getMeterCode().trim().isEmpty())
                    ? row.getMeterCode().trim()
                    : "DEFAULT_METER";
            Map<Integer, LoadRawData> hMap = bestRaw
                    .computeIfAbsent(mCode, k -> new TreeMap<>())
                    .computeIfAbsent(row.getDataDate(), k -> new TreeMap<>());
            LoadRawData prev = hMap.get(row.getHourIndex());
            if (prev == null || isBetterSample(row, prev)) {
                hMap.put(row.getHourIndex(), row);
            }
        }

        Map<String, Map<LocalDate, Map<Integer, LoadAggregatedData>>> result = new LinkedHashMap<>();
        for (Map.Entry<String, Map<LocalDate, Map<Integer, LoadRawData>>> mEntry : bestRaw.entrySet()) {
            Map<LocalDate, Map<Integer, LoadAggregatedData>> meterDays = new TreeMap<>();
            for (Map.Entry<LocalDate, Map<Integer, LoadRawData>> dEntry : mEntry.getValue().entrySet()) {
                LocalDate date = dEntry.getKey();
                String qStatus = dateQuality.getOrDefault(date, "NORMAL");
                Map<Integer, LoadAggregatedData> aggHours = new TreeMap<>();
                for (Map.Entry<Integer, LoadRawData> hEntry : dEntry.getValue().entrySet()) {
                    LoadRawData r = hEntry.getValue();
                    LoadAggregatedData agg = new LoadAggregatedData();
                    agg.setProjectId(pid);
                    agg.setDataDate(date);
                    agg.setSampleMode(r.getSampleMode());
                    agg.setTimePoint(r.getTimePoint());
                    agg.setHourIndex(r.getHourIndex());
                    agg.setTotalActivePower(r.getActivePower());
                    agg.setTotalReactivePower(r.getReactivePower());
                    agg.setSourceTableCount(1);
                    agg.setIsCompleteDay(dEntry.getValue().size() >= 24 ? 1 : 0);
                    agg.setQualityStatus(qStatus);
                    aggHours.put(hEntry.getKey(), agg);
                }
                meterDays.put(date, aggHours);
            }
            result.put(mEntry.getKey(), meterDays);
        }

        return result;
    }

    /**
     * 获取指定项目下按 日期 -> (小时 -> LoadAggregatedData) 的映射，供 8760 时序模拟引擎调用
     */
    public Map<LocalDate, Map<Integer, LoadAggregatedData>> getKnownAggregatedMap(Long projectId) {
        Long pid = projectId != null ? projectId : 1L;
        List<LoadAggregatedData> all = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid)
                        .orderByAsc(LoadAggregatedData::getDataDate, LoadAggregatedData::getHourIndex));
        Map<LocalDate, Map<Integer, LoadAggregatedData>> map = new TreeMap<>();
        for (LoadAggregatedData item : all) {
            map.computeIfAbsent(item.getDataDate(), k -> new TreeMap<>())
               .put(item.getHourIndex(), item);
        }
        return map;
    }
}
