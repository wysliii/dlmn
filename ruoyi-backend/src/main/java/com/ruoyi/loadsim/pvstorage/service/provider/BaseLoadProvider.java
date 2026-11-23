package com.ruoyi.loadsim.pvstorage.service.provider;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.domain.LoadSimTask;
import com.ruoyi.loadsim.domain.LoadSimulated8760;
import com.ruoyi.loadsim.mapper.LoadSimTaskMapper;
import com.ruoyi.loadsim.mapper.LoadSimulated8760Mapper;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.service.CategorizedDatasetService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * D列（建筑日常基础负荷有功）提供者：
 * 优先复用系统现有 LoadSimTask + LoadSimulated8760 8760小时负荷模拟模块，
 * 同时支持 FILE_UPLOAD（上传/粘贴序列）、BUILTIN_STRATEGY（典型建筑日负荷兜底）与 PENDING_ZERO。
 */
@Component
public class BaseLoadProvider implements HourlySeriesProvider {

    private final LoadSimTaskMapper simTaskMapper;
    private final LoadSimulated8760Mapper simulated8760Mapper;

    @Autowired(required = false)
    private CategorizedDatasetService datasetService;

    public BaseLoadProvider(LoadSimTaskMapper simTaskMapper, LoadSimulated8760Mapper simulated8760Mapper) {
        this.simTaskMapper = simTaskMapper;
        this.simulated8760Mapper = simulated8760Mapper;
    }

    @Override
    public String getCategory() {
        return "BASE_LOAD";
    }

    @Override
    public String getSourceMode() {
        return "EXISTING_SERVICE";
    }

    @Override
    public boolean isReady(Long projectId) {
        Long pid = projectId != null ? projectId : 1L;
        Long count = simTaskMapper.selectCount(
                new LambdaQueryWrapper<LoadSimTask>().eq(LoadSimTask::getProjectId, pid));
        if (count != null && count > 0) {
            return true;
        }
        return datasetService != null
                && datasetService.getActiveDataset(pid, LoadCategorizedDataset.CAT_ELECTRIC_BASE) != null;
    }

    @Override
    public String getDescription() {
        return "系统已有建筑8760负荷模拟模块 (load_simulated_8760) 与电力分类数据集";
    }

    @Override
    public double[] resolveHourlySeries(SimulationRequestContext context) {
        PvStorageSimulationRequest.SourceConfig cfg = context.getRequest().getBaseLoadSource();
        String mode = cfg != null && cfg.getSourceMode() != null ? cfg.getSourceMode() : "EXISTING_SERVICE";
        int len = context.getLength();
        double scale = (cfg != null && cfg.getScaleFactor() != null) ? cfg.getScaleFactor() : 1.0;

        if ("PENDING_ZERO".equalsIgnoreCase(mode)) {
            return new double[len];
        }
        if ("FILE_UPLOAD".equalsIgnoreCase(mode)) {
            if (cfg != null && cfg.getCustomSeries() != null && !cfg.getCustomSeries().isEmpty()) {
                return SimulationRequestContext.alignSeriesByTimestamps(
                        cfg.getCustomSeries(), cfg.getCustomTimestamps(), context.getTimeSlots(), scale);
            }
            double[] fromDataset = loadFromCategorizedDataset(context, cfg != null ? cfg.getDatasetId() : null, scale);
            if (fromDataset != null) {
                return fromDataset;
            }
            return new double[len];
        }
        if ("EXISTING_SERVICE".equalsIgnoreCase(mode)) {
            if (cfg != null && cfg.getDatasetId() != null) {
                double[] fromDataset = loadFromCategorizedDataset(context, cfg.getDatasetId(), scale);
                if (fromDataset != null) {
                    return fromDataset;
                }
            }
            double[] fromDb = loadFromExistingService(context, cfg, scale);
            if (fromDb != null) {
                return fromDb;
            }
            double[] fromDataset = loadFromCategorizedDataset(context, null, scale);
            if (fromDataset != null) {
                return fromDataset;
            }
        }
        // BUILTIN_STRATEGY 或现有项目尚无模拟任务时的典型办公楼日负荷曲线兜底 (kW)
        return generateBuiltinOfficeBaseLoad(context, scale);
    }

    private double[] loadFromCategorizedDataset(SimulationRequestContext context, Long datasetId, double userScale) {
        if (datasetService == null) {
            return null;
        }
        Long projectId = context.getProjectId();
        LoadCategorizedDataset ds = (datasetId != null && datasetId > 0)
                ? datasetService.getDatasetDetail(datasetId)
                : datasetService.getActiveDataset(projectId, LoadCategorizedDataset.CAT_ELECTRIC_BASE);
        if (ds == null || !Objects.equals(ds.getProjectId(), projectId)) {
            return null;
        }
        List<Double> kwSeries = datasetService.extractNormalizedKwSeries(ds);
        if (kwSeries.isEmpty()) {
            return null;
        }
        return SimulationRequestContext.alignSeriesByTimestamps(
                kwSeries, ds.getTimestamps(), context.getTimeSlots(), userScale);
    }

    /**
     * 按项目与模拟年份解析目标 8760 负荷任务，确保严格归属当前 projectId。
     */
    public LoadSimTask resolveTask(Long projectId, Integer simYear, Long requestedTaskId) {
        long pid = (projectId != null && projectId > 0) ? projectId : 1L;
        if (requestedTaskId != null) {
            return simTaskMapper.selectOne(
                    new LambdaQueryWrapper<LoadSimTask>()
                            .eq(LoadSimTask::getTaskId, requestedTaskId)
                            .eq(LoadSimTask::getProjectId, pid)
                            .last("LIMIT 1"));
        }
        if (simYear != null) {
            LoadSimTask yearTask = simTaskMapper.selectOne(
                    new LambdaQueryWrapper<LoadSimTask>()
                            .eq(LoadSimTask::getProjectId, pid)
                            .eq(LoadSimTask::getSimYear, simYear)
                            .orderByDesc(LoadSimTask::getTaskId)
                            .last("LIMIT 1"));
            if (yearTask != null) {
                return yearTask;
            }
        }
        return simTaskMapper.selectOne(
                new LambdaQueryWrapper<LoadSimTask>()
                        .eq(LoadSimTask::getProjectId, pid)
                        .orderByDesc(LoadSimTask::getTaskId)
                        .last("LIMIT 1"));
    }

    private double[] loadFromExistingService(
            SimulationRequestContext context,
            PvStorageSimulationRequest.SourceConfig cfg,
            double scale) {
        LoadSimTask resolvedTask = resolveTask(
                context.getProjectId(),
                context.getSimYear(),
                cfg != null ? cfg.getSimTaskId() : null);
        if (resolvedTask == null) {
            return null;
        }
        Long taskId = resolvedTask.getTaskId();
        List<LoadSimulated8760> rows = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, taskId)
                        .orderByAsc(LoadSimulated8760::getHourOfYear));
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        Map<LocalDateTime, Double> map = new HashMap<>(rows.size() * 2);
        for (LoadSimulated8760 row : rows) {
            if (row.getDataDate() != null && row.getHourIndex() != null) {
                LocalDateTime dt = row.getDataDate().atTime(Math.max(0, Math.min(23, row.getHourIndex())), 0);
                double p = row.getActivePower() != null ? row.getActivePower().doubleValue() : 0.0;
                map.put(dt, p * scale);
            }
        }
        int fallbackYear = rows.get(0).getSimYear() != null
                ? rows.get(0).getSimYear()
                : (resolvedTask.getSimYear() != null ? resolvedTask.getSimYear() : context.getSimYear());
        List<LocalDateTime> slots = context.getTimeSlots();
        double[] out = new double[slots.size()];
        for (int i = 0; i < slots.size(); i++) {
            LocalDateTime dt = slots.get(i);
            Double val = map.get(dt);
            if (val == null) {
                // 若年份不同，按同月同日同时刻回退查找（兼容闰年 2/29）
                int day = dt.getDayOfMonth();
                if (dt.getMonthValue() == 2 && day == 29 && !java.time.Year.isLeap(fallbackYear)) {
                    day = 28;
                }
                LocalDateTime fallbackDt = LocalDateTime.of(fallbackYear, dt.getMonthValue(), day, dt.getHour(), 0);
                val = map.getOrDefault(fallbackDt, 0.0);
            }
            out[i] = val;
        }
        return out;
    }

    public static final double[] DEFAULT_WORKDAY_PROFILE = {
            58, 55, 53, 52, 54, 58, 68, 82, 112, 128, 134, 130,
            118, 122, 132, 135, 128, 112, 92, 80, 74, 68, 63, 60
    };
    public static final double[] DEFAULT_NON_WORKDAY_PROFILE = {
            55, 53, 52, 50, 50, 52, 56, 60, 66, 70, 72, 70,
            68, 68, 70, 70, 68, 65, 62, 60, 58, 57, 56, 55
    };

    private double[] generateBuiltinOfficeBaseLoad(SimulationRequestContext context, double scale) {
        PvStorageSimulationRequest.SourceConfig cfg = context.getRequest().getBaseLoadSource();
        PvStorageSimulationRequest.BuiltinCurveParams bp = cfg != null ? cfg.getBuiltinParams() : null;
        double[] workdayProfile = (bp != null && bp.getWorkdayProfile24h() != null && bp.getWorkdayProfile24h().length == 24)
                ? bp.getWorkdayProfile24h() : DEFAULT_WORKDAY_PROFILE;
        double[] nonWorkdayProfile = (bp != null && bp.getNonWorkdayProfile24h() != null && bp.getNonWorkdayProfile24h().length == 24)
                ? bp.getNonWorkdayProfile24h() : DEFAULT_NON_WORKDAY_PROFILE;
        List<LocalDateTime> slots = context.getTimeSlots();
        double[] out = new double[slots.size()];
        for (int i = 0; i < slots.size(); i++) {
            LocalDateTime dt = slots.get(i);
            boolean workday = context.isWorkday(dt.toLocalDate());
            double base = workday ? workdayProfile[dt.getHour()] : nonWorkdayProfile[dt.getHour()];
            out[i] = base * scale;
        }
        return out;
    }
}
