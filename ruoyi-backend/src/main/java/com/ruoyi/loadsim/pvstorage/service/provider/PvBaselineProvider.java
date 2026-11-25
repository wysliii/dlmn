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
                return SimulationRequestContext.alignSeriesByTimestamps(
                        cfg.getCustomSeries(), cfg.getCustomTimestamps(), context.getTimeSlots(), scale);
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
        // BUILTIN_STRATEGY: 生成基于太阳高度角与季节因子的 187kWp 典型全年光伏发电曲线（支持参数自定义）
        double baseCap = context.getRequest().getPvBaseCapRef() != null
                ? context.getRequest().getPvBaseCapRef() : 187.0;
        PvStorageSimulationRequest.BuiltinCurveParams bp = cfg != null ? cfg.getBuiltinParams() : null;
        double peakRatio = bp != null && bp.getPvPeakRatio() != null ? bp.getPvPeakRatio() : 0.72;
        double seasonBase = bp != null && bp.getPvSeasonBase() != null ? bp.getPvSeasonBase() : 0.78;
        double seasonAmp = bp != null && bp.getPvSeasonAmp() != null ? bp.getPvSeasonAmp() : 0.17;
        double weatherBase = bp != null && bp.getPvWeatherBase() != null ? bp.getPvWeatherBase() : 0.82;
        double weatherAmp = bp != null && bp.getPvWeatherAmp() != null ? bp.getPvWeatherAmp() : 0.14;
        double bellExp = bp != null && bp.getPvBellExp() != null ? bp.getPvBellExp() : 1.35;
        double sunriseBase = bp != null && bp.getPvSunriseBase() != null ? bp.getPvSunriseBase() : 6.5;
        double sunsetBase = bp != null && bp.getPvSunsetBase() != null ? bp.getPvSunsetBase() : 18.0;

        List<LocalDateTime> slots = context.getTimeSlots();
        double[] out = new double[len];
        for (int i = 0; i < len; i++) {
            LocalDateTime dt = slots.get(i);
            int doy = dt.getDayOfYear();
            int hour = dt.getHour();
            double seasonSin = Math.sin(2.0 * Math.PI * (doy - 80) / 365.0);
            double seasonFactor = seasonBase + seasonAmp * seasonSin;
            double sunrise = sunriseBase - 1.0 * seasonSin;
            double sunset = sunsetBase + 1.2 * seasonSin;
            if (hour + 0.5 <= sunrise || hour + 0.5 >= sunset) {
                out[i] = 0.0;
            } else {
                double phase = (hour + 0.5 - sunrise) / (sunset - sunrise);
                double bell = Math.pow(Math.sin(Math.PI * phase), bellExp);
                double weather = weatherBase + weatherAmp * Math.sin(doy * 1.7 + hour * 0.3);
                out[i] = Math.max(0.0, baseCap * peakRatio * seasonFactor * bell * weather) * scale;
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
        if (ds == null) {
            return null;
        }
        if (datasetId != null && datasetId > 0 && !Objects.equals(ds.getProjectId(), projectId)) {
            return null;
        }
        List<Double> kwSeries = datasetService.extractNormalizedKwSeries(ds);
        if (kwSeries.isEmpty()) {
            return null;
        }
        if (ds.getReferenceCapKw() != null && ds.getReferenceCapKw().doubleValue() > 1e-6) {
            context.setResolvedPvBaseCapRef(ds.getReferenceCapKw().doubleValue());
        }
        return SimulationRequestContext.alignSeriesByTimestamps(
                kwSeries, ds.getTimestamps(), context.getTimeSlots(), userScale);
    }
}
