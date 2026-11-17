package com.ruoyi.loadsim.pvstorage.service.provider;

import com.ruoyi.loadsim.pvstorage.domain.HeatPumpStrategyConfig;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * E列（热泵运行负荷）提供者：
 * 支持 BUILTIN_STRATEGY（内置 12 时段分季节启停策略 54 + 50*N）、
 * EXISTING_SERVICE（预留对接外部热泵采集模块，未就绪时自动回退至内置策略或置零）、
 * FILE_UPLOAD（上传/粘贴序列）、PENDING_ZERO（无热泵/待开发置零）。
 */
@Component
public class HeatPumpLoadProvider implements HourlySeriesProvider {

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
        return "内置 12 时段分季节热泵启停策略 (54 + 50 × 开启台数)";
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
            return SimulationRequestContext.alignSeries(cfg != null ? cfg.getCustomSeries() : null, len, scale);
        }
        // EXISTING_SERVICE 若外部热泵模块暂未实现，可在此桥接或回退到 BUILTIN_STRATEGY
        HeatPumpStrategyConfig hpConfig = context.getHeatPumpConfig();
        List<LocalDateTime> slots = context.getTimeSlots();
        double[] out = new double[len];
        for (int i = 0; i < len; i++) {
            LocalDateTime dt = slots.get(i);
            boolean workday = context.isWorkday(dt.toLocalDate());
            out[i] = hpConfig.getHourlyPower(dt.toLocalDate(), workday, dt.getHour()) * scale;
        }
        return out;
    }
}
