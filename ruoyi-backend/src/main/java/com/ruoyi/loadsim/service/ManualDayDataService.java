package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.ManualDayData;
import com.ruoyi.loadsim.domain.ManualDayDataDto;
import com.ruoyi.loadsim.mapper.ManualDayDataMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/**
 * 手动输入单日数据服务：保存到 manual_day_data 并联动 LoadAggregationService 完成聚合
 */
@Service
public class ManualDayDataService {

    private static final Logger log = LoggerFactory.getLogger(ManualDayDataService.class);

    private final ManualDayDataMapper manualDayDataMapper;
    private final LoadAggregationService aggregationService;

    public ManualDayDataService(
            ManualDayDataMapper manualDayDataMapper,
            LoadAggregationService aggregationService) {
        this.manualDayDataMapper = manualDayDataMapper;
        this.aggregationService = aggregationService;
    }

    /**
     * 保存或更新手动录入的单日24点负荷数据，并自动触发该项目同一时刻负荷汇聚
     */
    @Transactional(rollbackFor = Exception.class)
    public ManualDayData saveManualDay(ManualDayDataDto dto) {
        if (dto == null) {
            throw new IllegalArgumentException("请求体不能为空！");
        }
        Long projectId = dto.getProjectId() != null ? dto.getProjectId() : 1L;
        LocalDate date = dto.getDate();
        if (date == null) {
            throw new IllegalArgumentException("数据日期不能为空！");
        }
        List<Double> normValues = normalizeHourlyValues(dto.getHourlyValues());

        ManualDayData existing = manualDayDataMapper.selectOne(
                new LambdaQueryWrapper<ManualDayData>()
                        .eq(ManualDayData::getProjectId, projectId)
                        .eq(ManualDayData::getDataDate, date));

        ManualDayData record;
        if (existing != null) {
            existing.setHourlyValuesFromList(normValues);
            if (dto.getRemark() != null && !dto.getRemark().trim().isEmpty()) {
                existing.setRemark(dto.getRemark().trim());
            }
            existing.setCreateTime(new Date());
            manualDayDataMapper.updateById(existing);
            record = existing;
            log.info("已更新项目 [{}] 日期 [{}] 的手动24点负荷数据", projectId, date);
        } else {
            record = new ManualDayData();
            record.setProjectId(projectId);
            record.setDataDate(date);
            record.setHourlyValuesFromList(normValues);
            record.setRemark(dto.getRemark() != null && !dto.getRemark().trim().isEmpty()
                    ? dto.getRemark().trim() : "手动录入24点负荷数据");
            record.setCreateTime(new Date());
            record.setDelFlag("0");
            record.setDelToken(0L);
            manualDayDataMapper.insert(record);
            log.info("已新增项目 [{}] 日期 [{}] 的手动24点负荷数据", projectId, date);
        }

        // 保存后立即并入聚合数据集并重新汇聚
        aggregationService.aggregateProjectSameTimePoints(projectId);

        return record;
    }

    /**
     * 获取指定项目已录入的手动日数据列表
     */
    public List<ManualDayData> listManualDays(Long projectId) {
        Long pid = projectId != null ? projectId : 1L;
        return manualDayDataMapper.selectList(
                new LambdaQueryWrapper<ManualDayData>()
                        .eq(ManualDayData::getProjectId, pid)
                        .orderByAsc(ManualDayData::getDataDate));
    }

    public Long getManualDayProjectId(Long id) {
        if (id == null) {
            return null;
        }
        ManualDayData existing = manualDayDataMapper.selectById(id);
        return existing != null ? existing.getProjectId() : null;
    }

    /**
     * 按 ID 删除单条手动录入日数据并重新汇聚
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteManualDay(Long id, Long projectId) {
        if (id == null) {
            return false;
        }
        ManualDayData existing = manualDayDataMapper.selectById(id);
        if (existing == null) {
            return false;
        }
        if (projectId != null && !projectId.equals(existing.getProjectId())) {
            log.warn("拒绝跨项目删除手动负荷记录: 请求PID={}, 记录PID={}", projectId, existing.getProjectId());
            return false;
        }
        Long pid = existing.getProjectId();
        manualDayDataMapper.deleteById(id);
        aggregationService.aggregateProjectSameTimePoints(pid);
        log.info("已删除项目 [{}] 手动负荷记录 ID=[{}] 并重新汇聚", pid, id);
        return true;
    }

    /**
     * 按日期删除手动录入日数据并重新汇聚
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteManualDayByDate(Long projectId, LocalDate date) {
        Long pid = projectId != null ? projectId : 1L;
        if (date == null) {
            return false;
        }
        int rows = manualDayDataMapper.delete(
                new LambdaQueryWrapper<ManualDayData>()
                        .eq(ManualDayData::getProjectId, pid)
                        .eq(ManualDayData::getDataDate, date));
        if (rows > 0) {
            aggregationService.aggregateProjectSameTimePoints(pid);
            log.info("已删除项目 [{}] 日期 [{}] 的手动负荷数据并重新汇聚", pid, date);
            return true;
        }
        return false;
    }

    /**
     * 获取指定项目的手动录入日映射 (LocalDate -> List<Double> of 24 points)
     */
    public Map<LocalDate, List<Double>> getManualDayMap(Long projectId) {
        List<ManualDayData> list = listManualDays(projectId);
        Map<LocalDate, List<Double>> map = new TreeMap<>();
        for (ManualDayData item : list) {
            map.put(item.getDataDate(), item.parseHourlyValuesList());
        }
        return map;
    }

    /**
     * 将任意长度的负荷序列归一化/重采样为标准的 24 小时点列
     */
    public List<Double> normalizeHourlyValues(List<Double> input) {
        if (input == null || input.isEmpty()) {
            throw new IllegalArgumentException("24小时负荷数值列表不能为空！");
        }
        // 清洗数据：过滤 null/NaN/Infinity 并截断负值
        List<Double> clean = new ArrayList<>(input.size());
        for (Double v : input) {
            if (v == null || Double.isNaN(v) || Double.isInfinite(v)) {
                clean.add(0.0);
            } else {
                clean.add(Math.max(0.0, Math.round(v * 1000000.0) / 1000000.0));
            }
        }
        if (clean.size() == 24) {
            return clean;
        }
        List<Double> res = new ArrayList<>(24);
        if (clean.size() == 1) {
            for (int i = 0; i < 24; i++) {
                res.add(clean.get(0));
            }
            return res;
        }
        // 若大于 24（如 96 点 15 分钟采样），按组等权平均聚合为 24 点
        if (clean.size() > 24) {
            double step = (double) clean.size() / 24.0;
            for (int h = 0; h < 24; h++) {
                int start = (int) Math.round(h * step);
                int end = (int) Math.round((h + 1) * step);
                if (end <= start) end = start + 1;
                end = Math.min(end, clean.size());
                double sum = 0.0;
                int count = 0;
                for (int j = start; j < end; j++) {
                    sum += clean.get(j);
                    count++;
                }
                res.add(count > 0 ? (sum / count) : 0.0);
            }
            return res;
        }
        // 若小于 24，使用线性内插生成平滑 24 点
        int n = clean.size();
        for (int i = 0; i < 24; i++) {
            double origIdx = (double) i * (n - 1) / 23.0;
            int low = (int) Math.floor(origIdx);
            int high = (int) Math.ceil(origIdx);
            if (low == high || high >= n) {
                res.add(clean.get(Math.min(low, n - 1)));
            } else {
                double frac = origIdx - low;
                double val = clean.get(low) * (1.0 - frac) + clean.get(high) * frac;
                res.add(Math.max(0.0, val));
            }
        }
        return res;
    }
}
