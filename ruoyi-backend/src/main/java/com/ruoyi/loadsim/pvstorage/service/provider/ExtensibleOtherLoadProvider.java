package com.ruoyi.loadsim.pvstorage.service.provider;

import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.service.CategorizedDatasetService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * F列（其他扩展负荷，如充电桩、空调冷站、二期设备等）组合提供者：
 * 1. 自动汇总请求中挂载的 0 个或多个 otherLoadSources（支持 FILE_UPLOAD / PENDING_ZERO 等）
 * 2. 若后续有 Spring Bean 实现 ExtensionLoadProvider SPI 接口并被请求启用，自动逐时叠加
 * 3. 未挂载任何扩展负荷时默认返回全 0 序列，绝不阻塞主流程
 */
@Component
public class ExtensibleOtherLoadProvider implements HourlySeriesProvider {

    private final List<ExtensionLoadProvider> extensionProviders;

    @Autowired(required = false)
    private CategorizedDatasetService datasetService;

    @Autowired
    public ExtensibleOtherLoadProvider(
            @Autowired(required = false) List<ExtensionLoadProvider> extensionProviders) {
        this.extensionProviders = extensionProviders != null ? extensionProviders : Collections.emptyList();
    }

    @Override
    public String getCategory() {
        return "OTHER_LOAD";
    }

    @Override
    public String getSourceMode() {
        return "PENDING_ZERO";
    }

    @Override
    public String getDescription() {
        return "可扩展其他负荷组合通道 (充电桩/冷站/二期设备，默认置零)";
    }

    public List<ExtensionLoadProvider> getRegisteredExtensions() {
        return extensionProviders;
    }

    @Override
    public double[] resolveHourlySeries(SimulationRequestContext context) {
        int len = context.getLength();
        double[] totalOther = new double[len];
        List<PvStorageSimulationRequest.ExtLoadSource> list = context.getRequest().getOtherLoadSources();
        if (list == null || list.isEmpty()) {
            return totalOther;
        }

        for (PvStorageSimulationRequest.ExtLoadSource ext : list) {
            if (ext == null || Boolean.FALSE.equals(ext.getEnabled())) {
                continue;
            }
            String mode = ext.getSourceMode() != null ? ext.getSourceMode() : "PENDING_ZERO";
            if ("PENDING_ZERO".equalsIgnoreCase(mode)) {
                continue;
            }
            double scale = ext.getScaleFactor() != null ? ext.getScaleFactor() : 1.0;
            if ("BUILTIN_STRATEGY".equalsIgnoreCase(mode)) {
                PvStorageSimulationRequest.BuiltinCurveParams bp = ext.getBuiltinParams();
                if (bp != null) {
                    double[] wd = bp.getWorkdayProfile24h();
                    double[] nwd = bp.getNonWorkdayProfile24h();
                    List<java.time.LocalDateTime> slots = context.getTimeSlots();
                    int n = Math.min(len, slots.size());
                    double[] part = new double[len];
                    double sum = 0.0;
                    for (int i = 0; i < n; i++) {
                        java.time.LocalDateTime dt = slots.get(i);
                        boolean isWd = context.isWorkday(dt.toLocalDate());
                        double[] prof = isWd ? wd : (nwd != null && nwd.length == 24 ? nwd : wd);
                        if (prof != null && prof.length == 24) {
                            double v = prof[dt.getHour()] * scale;
                            part[i] = v;
                            sum += v;
                        }
                    }
                    Double targetKwh = ext.getTargetAnnualEnergyKwh();
                    if (targetKwh != null && targetKwh > 0 && len >= 8700 && sum > 1e-9) {
                        double ratio = targetKwh / sum;
                        for (int i = 0; i < n; i++) {
                            part[i] *= ratio;
                        }
                    }
                    addInPlace(totalOther, part);
                }
            } else if ("FILE_UPLOAD".equalsIgnoreCase(mode)) {
                if (ext.getCustomSeries() != null && !ext.getCustomSeries().isEmpty()) {
                    double[] part = SimulationRequestContext.alignSeriesByTimestamps(
                            ext.getCustomSeries(), ext.getCustomTimestamps(), context.getTimeSlots(), scale);
                    addInPlace(totalOther, part);
                } else if (datasetService != null && ext.getDatasetId() != null) {
                    LoadCategorizedDataset ds = datasetService.getDatasetDetail(ext.getDatasetId());
                    if (ds != null && Objects.equals(ds.getProjectId(), context.getProjectId())) {
                        List<Double> kwSeries = datasetService.extractNormalizedKwSeries(ds);
                        double[] part = SimulationRequestContext.alignSeriesByTimestamps(
                                kwSeries, ds.getTimestamps(), context.getTimeSlots(), scale);
                        addInPlace(totalOther, part);
                    }
                }
            } else if ("EXISTING_SERVICE".equalsIgnoreCase(mode)) {
                if (datasetService != null && ext.getDatasetId() != null) {
                    LoadCategorizedDataset ds = datasetService.getDatasetDetail(ext.getDatasetId());
                    if (ds != null && Objects.equals(ds.getProjectId(), context.getProjectId())) {
                        List<Double> kwSeries = datasetService.extractNormalizedKwSeries(ds);
                        double[] part = SimulationRequestContext.alignSeriesByTimestamps(
                                kwSeries, ds.getTimestamps(), context.getTimeSlots(), scale);
                        addInPlace(totalOther, part);
                        continue;
                    }
                }
                if (ext.getProviderCode() != null) {
                    for (ExtensionLoadProvider spi : extensionProviders) {
                        if (ext.getProviderCode().equalsIgnoreCase(spi.getProviderCode())) {
                            double[] part = spi.resolveHourlySeries(context);
                            addInPlace(totalOther, part, scale);
                            break;
                        }
                    }
                }
            }
        }
        return totalOther;
    }

    private void addInPlace(double[] target, double[] addition) {
        addInPlace(target, addition, 1.0);
    }

    private void addInPlace(double[] target, double[] addition, double scale) {
        if (addition == null) {
            return;
        }
        int n = Math.min(target.length, addition.length);
        for (int i = 0; i < n; i++) {
            target[i] += addition[i] * scale;
        }
    }
}
