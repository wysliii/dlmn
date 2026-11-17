package com.ruoyi.loadsim.pvstorage.service.provider;

import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 8760 时序数据源注册中心：自动发现所有 HourlySeriesProvider 与 ExtensionLoadProvider Bean
 */
@Component
public class HourlySeriesProviderRegistry {

    private final BaseLoadProvider baseLoadProvider;
    private final HeatPumpLoadProvider heatPumpLoadProvider;
    private final ExtensibleOtherLoadProvider otherLoadProvider;
    private final PvBaselineProvider pvBaselineProvider;
    private final List<HourlySeriesProvider> allProviders;

    public HourlySeriesProviderRegistry(
            BaseLoadProvider baseLoadProvider,
            HeatPumpLoadProvider heatPumpLoadProvider,
            ExtensibleOtherLoadProvider otherLoadProvider,
            PvBaselineProvider pvBaselineProvider,
            List<HourlySeriesProvider> allProviders) {
        this.baseLoadProvider = baseLoadProvider;
        this.heatPumpLoadProvider = heatPumpLoadProvider;
        this.otherLoadProvider = otherLoadProvider;
        this.pvBaselineProvider = pvBaselineProvider;
        this.allProviders = allProviders != null ? allProviders : Collections.emptyList();
    }

    public double[] resolveBaseLoad(SimulationRequestContext ctx) {
        return baseLoadProvider.resolveHourlySeries(ctx);
    }

    public double[] resolveHeatPumpLoad(SimulationRequestContext ctx) {
        return heatPumpLoadProvider.resolveHourlySeries(ctx);
    }

    public double[] resolveOtherLoad(SimulationRequestContext ctx) {
        return otherLoadProvider.resolveHourlySeries(ctx);
    }

    public double[] resolvePvBaseline(SimulationRequestContext ctx) {
        return pvBaselineProvider.resolveHourlySeries(ctx);
    }

    /**
     * 查询当前系统中可用的负荷数据源列表与就绪状态
     */
    public Map<String, Object> describeAvailableDataSources(Long projectId) {
        Map<String, Object> result = new LinkedHashMap<>();

        List<Map<String, Object>> categories = new ArrayList<>();
        for (HourlySeriesProvider p : Arrays.asList(baseLoadProvider, heatPumpLoadProvider, otherLoadProvider, pvBaselineProvider)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("category", p.getCategory());
            item.put("defaultSourceMode", p.getSourceMode());
            item.put("ready", p.isReady(projectId));
            item.put("description", p.getDescription());
            item.put("supportedModes", Arrays.asList("EXISTING_SERVICE", "BUILTIN_STRATEGY", "FILE_UPLOAD", "PENDING_ZERO"));
            categories.add(item);
        }
        result.put("categories", categories);

        List<Map<String, Object>> extensions = new ArrayList<>();
        for (ExtensionLoadProvider ext : otherLoadProvider.getRegisteredExtensions()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("providerCode", ext.getProviderCode());
            item.put("displayName", ext.getDisplayName());
            item.put("sourceMode", ext.getSourceMode());
            item.put("ready", ext.isReady(projectId));
            item.put("description", ext.getDescription());
            extensions.add(item);
        }
        result.put("registeredExtensions", extensions);
        result.put("totalRegisteredProviders", allProviders.size());
        return result;
    }
}
