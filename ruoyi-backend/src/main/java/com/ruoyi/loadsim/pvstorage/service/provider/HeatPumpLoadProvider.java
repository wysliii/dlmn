package com.ruoyi.loadsim.pvstorage.service.provider;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.pvstorage.domain.HeatPumpStrategyConfig;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.service.CategorizedDatasetService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * E列（热泵运行负荷）提供者：
 * 支持 BUILTIN_STRATEGY（内置 12 时段分季节启停策略 54 + 50*N）、
 * EXISTING_SERVICE（对接【热泵管理中心】已上传的热泵负荷数据集或已保存的项目级热泵策略）、
 * FILE_UPLOAD（上传/粘贴序列并自动分类归档至热泵负荷数据管理）、PENDING_ZERO（无热泵/待开发置零）。
 */
@Component
public class HeatPumpLoadProvider implements HourlySeriesProvider {

    @Autowired(required = false)
    private CategorizedDatasetService datasetService;

    @Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    private static final ObjectMapper LENIENT_MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Override
    public String getCategory() {
        return "HEAT_PUMP_LOAD";
    }

    @Override
    public String getSourceMode() {
        return "BUILTIN_STRATEGY";
    }

    @Override
    public String getDescription() {
        return "热泵管理中心负荷数据与 12 时段分季节启停策略 (54 + 50 × 开启台数)";
    }

    @Override
    public double[] resolveHourlySeries(SimulationRequestContext context) {
        PvStorageSimulationRequest.SourceConfig cfg = context.getRequest().getHeatPumpSource();
        String mode = cfg != null && cfg.getSourceMode() != null ? cfg.getSourceMode() : "BUILTIN_STRATEGY";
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
            double[] fromDs = loadFromCategorizedDataset(context, cfg != null ? cfg.getDatasetId() : null, scale);
            if (fromDs != null) {
                return fromDs;
            }
            return new double[len];
        }
        if ("EXISTING_SERVICE".equalsIgnoreCase(mode)) {
            // 1. 优先读取【热泵管理中心 -> 热泵负荷数据管理】已激活或指定的实测上传数据集
            double[] fromDs = loadFromCategorizedDataset(context, cfg != null ? cfg.getDatasetId() : null, scale);
            if (fromDs != null) {
                return fromDs;
            }
            // 2. 其次读取【热泵管理中心 -> 热泵策略与电费测算】已保存的项目专属 12 时段策略
            HeatPumpStrategyConfig savedStrategy = loadSavedProjectHeatPumpStrategy(context.getProjectId());
            if (savedStrategy != null) {
                return computeFromStrategy(context, savedStrategy, scale);
            }
        }
        // BUILTIN_STRATEGY 或回退默认策略
        HeatPumpStrategyConfig hpConfig = context.getHeatPumpConfig();
        return computeFromStrategy(context, hpConfig, scale);
    }

    private double[] computeFromStrategy(SimulationRequestContext context, HeatPumpStrategyConfig hpConfig, double scale) {
        int len = context.getLength();
        List<LocalDateTime> slots = context.getTimeSlots();
        double[] out = new double[len];
        for (int i = 0; i < len; i++) {
            LocalDateTime dt = slots.get(i);
            boolean workday = context.isWorkday(dt.toLocalDate());
            out[i] = hpConfig.getHourlyPower(dt.toLocalDate(), workday, dt.getHour()) * scale;
        }
        return out;
    }

    private double[] loadFromCategorizedDataset(SimulationRequestContext context, Long datasetId, double userScale) {
        if (datasetService == null) {
            return null;
        }
        Long projectId = context.getProjectId();
        LoadCategorizedDataset ds = (datasetId != null && datasetId > 0)
                ? datasetService.getDatasetDetail(datasetId)
                : datasetService.getActiveDataset(projectId, LoadCategorizedDataset.CAT_HEAT_PUMP);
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

    private HeatPumpStrategyConfig loadSavedProjectHeatPumpStrategy(Long projectId) {
        if (moduleConfigService == null || projectId == null) {
            return null;
        }
        Map<String, Object> cfg = moduleConfigService.getSavedConfigMap(projectId, "HEAT_PUMP_CONFIG");
        Object rawHp = cfg.get("hpConfig");
        if (rawHp == null) {
            rawHp = cfg.get("heatPumpConfig");
        }
        if (rawHp != null) {
            try {
                HeatPumpStrategyConfig parsed = LENIENT_MAPPER.convertValue(rawHp, HeatPumpStrategyConfig.class);
                if (parsed != null && parsed.getPeriods() != null && !parsed.getPeriods().isEmpty()) {
                    return parsed;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }
}
