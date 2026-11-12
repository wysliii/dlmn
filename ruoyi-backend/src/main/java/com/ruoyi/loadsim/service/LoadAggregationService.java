package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.LoadAggregatedData;
import com.ruoyi.loadsim.domain.LoadImportBatch;
import com.ruoyi.loadsim.domain.LoadRawData;
import com.ruoyi.loadsim.mapper.LoadAggregatedDataMapper;
import com.ruoyi.loadsim.mapper.LoadImportBatchMapper;
import com.ruoyi.loadsim.mapper.LoadRawDataMapper;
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
    private final CalendarService calendarService;

    public LoadAggregationService(
            LoadRawDataMapper rawDataMapper,
            LoadAggregatedDataMapper aggregatedDataMapper,
            LoadImportBatchMapper batchMapper,
            CalendarService calendarService) {
        this.rawDataMapper = rawDataMapper;
        this.aggregatedDataMapper = aggregatedDataMapper;
        this.batchMapper = batchMapper;
        this.calendarService = calendarService;
    }

    /**
     * 将指定项目下所有原始负荷表中【同一日期、同一时刻 (00:00~23:00)】的有功功率和无功功率相加，生成该项目总用电负荷
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> aggregateProjectSameTimePoints(Long projectId) {
        Long pid = projectId != null ? projectId : 1L;
        List<LoadRawData> allRaw = rawDataMapper.selectList(
                new LambdaQueryWrapper<LoadRawData>()
                        .eq(LoadRawData::getProjectId, pid)
                        .orderByAsc(LoadRawData::getDataDate, LoadRawData::getHourIndex));

        // 仅清空当前项目下的旧汇总表并重新生成
        aggregatedDataMapper.delete(
                new LambdaQueryWrapper<LoadAggregatedData>().eq(LoadAggregatedData::getProjectId, pid));

        if (allRaw.isEmpty()) {
            Map<String, Object> emptyRes = new LinkedHashMap<>();
            emptyRes.put("projectId", pid);
            emptyRes.put("aggregatedDays", 0);
            emptyRes.put("aggregatedHours", 0);
            emptyRes.put("totalActiveEnergyWh", BigDecimal.ZERO);
            return emptyRes;
        }

        // 按 dataDate -> hourIndex 分组累加
        Map<LocalDate, Map<Integer, List<LoadRawData>>> grouped = new TreeMap<>();
        for (LoadRawData row : allRaw) {
            grouped.computeIfAbsent(row.getDataDate(), k -> new TreeMap<>())
                   .computeIfAbsent(row.getHourIndex(), k -> new ArrayList<>())
                   .add(row);
        }

        int totalHours = 0;
        BigDecimal totalActiveEnergy = BigDecimal.ZERO;
        Date now = new Date();

        for (Map.Entry<LocalDate, Map<Integer, List<LoadRawData>>> dayEntry : grouped.entrySet()) {
            LocalDate date = dayEntry.getKey();
            Map<Integer, List<LoadRawData>> hourMap = dayEntry.getValue();
            int completeFlag = hourMap.size() >= 24 ? 1 : 0;

            for (Map.Entry<Integer, List<LoadRawData>> hourEntry : hourMap.entrySet()) {
                int hourIdx = hourEntry.getKey();
                List<LoadRawData> cells = hourEntry.getValue();

                BigDecimal sumActive = BigDecimal.ZERO;
                BigDecimal sumReactive = BigDecimal.ZERO;
                for (LoadRawData cell : cells) {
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
                agg.setSampleMode("表计采样");
                agg.setTimePoint(String.format("%02d:00", hourIdx));
                agg.setHourIndex(hourIdx);
                agg.setTotalActivePower(sumActive.setScale(6, RoundingMode.HALF_UP));
                agg.setTotalReactivePower(sumReactive.setScale(6, RoundingMode.HALF_UP));
                agg.setSourceTableCount(cells.size());
                agg.setIsCompleteDay(completeFlag);
                agg.setUpdateTime(now);

                aggregatedDataMapper.insert(agg);
                totalHours++;
                totalActiveEnergy = totalActiveEnergy.add(sumActive);
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("projectId", pid);
        summary.put("aggregatedDays", grouped.size());
        summary.put("aggregatedHours", totalHours);
        summary.put("totalActiveEnergyWh", totalActiveEnergy.setScale(4, RoundingMode.HALF_UP));
        summary.put("dates", grouped.keySet());
        return summary;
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
                    d.getYear(), calendarService::ensureAndGetYearCalendarMap);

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
            item.put("hourCount", hours.size());
            item.put("sourceTableCount", maxTableCount);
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

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("projectId", pid);
        result.put("dailySummaries", dailySummaries);
        result.put("selectedDate", targetDate != null ? targetDate.toString() : null);
        result.put("selectedDateAggregated", selectedDateAgg);
        result.put("selectedDateSubTables", subTableSeries);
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
