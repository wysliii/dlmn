package com.ruoyi.loadsim.pvstorage.service.provider;

import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.service.CategorizedDatasetService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * AE列（光伏 187kWp 基准出力曲线）提供者：
 * 支持 EXISTING_SERVICE（对接【光伏测算中心 -> 光伏出力数据管理】已保存的光伏曲线）、
 * FILE_UPLOAD（上传/粘贴实测光伏基准曲线并自动归档）、
 * BUILTIN_STRATEGY（内置 187kWp 全年太阳辐照典型曲线）、PENDING_ZERO。
 */
@Component
public class PvBaselineProvider implements HourlySeriesProvider {

    @Autowired(required = false)
    private CategorizedDatasetService datasetService;

    @Override
    public String getCategory() {
        return "PV_BASELINE";
    }

    @Override
    public String getSourceMode() {
        return "BUILTIN_STRATEGY";
    }

    @Override
    public String getDescription() {
        return "187kWp 光伏基准出力曲线 (支持光伏出力数据管理模块对接、实测导入与内置典型辐照曲线)";
    }

    @Override
    public double[] resolveHourlySeries(SimulationRequestContext context) {
        PvStorageSimulationRequest.SourceConfig cfg = context.getRequest().getPvBaselineSource();
        String mode = cfg != null && cfg.getSourceMode() != null ? cfg.getSourceMode() : "BUILTIN_STRATEGY";
        int len = context.getLength();
        double scale = (cfg != null && cfg.getScaleFactor() != null) ? cfg.getScaleFactor() : 1.0;

        if ("PENDING_ZERO".equalsIgnoreCase(mode)) {
            return new double[len];
        }
        if ("FILE_UPLOAD".equalsIgnoreCase(mode)) {
            if (cfg != null && cfg.getCustomSeries() != null && !cfg.getCustomSeries().isEmpty()) {
                return SimulationRequestContext.alignSeries(cfg.getCustomSeries(), len, scale);
            }
            double[] fromDs = loadFromCategorizedDataset(context, cfg != null ? cfg.getDatasetId() : null, len, scale);
            if (fromDs != null) {
                return fromDs;
            }
        }
        if ("EXISTING_SERVICE".equalsIgnoreCase(mode)) {
            double[] fromDs = loadFromCategorizedDataset(context, cfg != null ? cfg.getDatasetId() : null, len, scale);
            if (fromDs != null) {
                return fromDs;
            }
        }
        // BUILTIN_STRATEGY: 生成基于太阳高度角与季节因子的 187kWp 典型全年光伏发电曲线 (全年约 22.7 万 kWh)
        double baseCap = context.getRequest().getPvBaseCapRef() != null
                ? context.getRequest().getPvBaseCapRef() : 187.0;
        List<LocalDateTime> slots = context.getTimeSlots();
        double[] out = new double[len];
        for (int i = 0; i < len; i++) {
            LocalDateTime dt = slots.get(i);
            int doy = dt.getDayOfYear();
            int hour = dt.getHour();
            // 季节日照时长与峰值系数（夏至峰值较高，冬季略低）
            double seasonFactor = 0.78 + 0.17 * Math.sin(2.0 * Math.PI * (doy - 80) / 365.0);
            double sunrise = 6.5 - 1.0 * Math.sin(2.0 * Math.PI * (doy - 80) / 365.0);
            double sunset = 18.0 + 1.2 * Math.sin(2.0 * Math.PI * (doy - 80) / 365.0);
            if (hour + 0.5 <= sunrise || hour + 0.5 >= sunset) {
                out[i] = 0.0;
            } else {
                double phase = (hour + 0.5 - sunrise) / (sunset - sunrise);
                double bell = Math.pow(Math.sin(Math.PI * phase), 1.35);
                // 确定性微调模拟天气波动（均值约 0.85）
                double weather = 0.82 + 0.14 * Math.sin(doy * 1.7 + hour * 0.3);
                out[i] = Math.max(0.0, baseCap * 0.72 * seasonFactor * bell * weather) * scale;
            }
        }
        return out;
    }

    private double[] loadFromCategorizedDataset(SimulationRequestContext context, Long datasetId, int targetLen, double userScale) {
        if (datasetService == null) {
            return null;
        }
        Long projectId = context.getProjectId();
        LoadCategorizedDataset ds = (datasetId != null && datasetId > 0)
                ? datasetService.getDatasetDetail(datasetId)
                : datasetService.getActiveDataset(projectId, LoadCategorizedDataset.CAT_PV_BASELINE);
        if (ds == null || !Objects.equals(ds.getProjectId(), projectId)) {
            return null;
        }
        List<Double> kwSeries = datasetService.extractNormalizedKwSeries(ds);
        if (kwSeries.isEmpty()) {
            return null;
        }
        return SimulationRequestContext.alignSeries(kwSeries, targetLen, userScale);
    }
}
