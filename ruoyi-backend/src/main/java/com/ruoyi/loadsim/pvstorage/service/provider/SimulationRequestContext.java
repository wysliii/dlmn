package com.ruoyi.loadsim.pvstorage.service.provider;

import com.ruoyi.loadsim.pvstorage.domain.HeatPumpStrategyConfig;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.pvstorage.domain.TouTariffConfig;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 8760 / 样本日仿真请求上下文
 */
public class SimulationRequestContext {
    private final PvStorageSimulationRequest request;
    private final Long projectId;
    private final int simYear;
    private final List<LocalDateTime> timeSlots;
    private final Map<LocalDate, String> calendarMap;
    private final TouTariffConfig tariffConfig;
    private final HeatPumpStrategyConfig heatPumpConfig;

    public SimulationRequestContext(
            PvStorageSimulationRequest request,
            Long projectId,
            int simYear,
            List<LocalDateTime> timeSlots,
            Map<LocalDate, String> calendarMap,
            TouTariffConfig tariffConfig,
            HeatPumpStrategyConfig heatPumpConfig) {
        this.request = request;
        this.projectId = projectId;
        this.simYear = simYear;
        this.timeSlots = timeSlots;
        this.calendarMap = calendarMap;
        this.tariffConfig = tariffConfig;
        this.heatPumpConfig = heatPumpConfig;
    }

    public PvStorageSimulationRequest getRequest() { return request; }
    public Long getProjectId() { return projectId; }
    public int getSimYear() { return simYear; }
    public List<LocalDateTime> getTimeSlots() { return timeSlots; }
    public int getLength() { return timeSlots != null ? timeSlots.size() : 0; }
    public Map<LocalDate, String> getCalendarMap() { return calendarMap; }
    public TouTariffConfig getTariffConfig() { return tariffConfig; }
    public HeatPumpStrategyConfig getHeatPumpConfig() { return heatPumpConfig; }

    public boolean isWorkday(LocalDate date) {
        if (date == null) {
            return true;
        }
        String dayType = calendarMap != null ? calendarMap.get(date) : null;
        if (dayType != null) {
            return "WORKDAY".equalsIgnoreCase(dayType);
        }
        int dow = date.getDayOfWeek().getValue();
        return dow >= 1 && dow <= 5;
    }

    public static double[] alignSeries(List<Double> raw, int targetLen, double scale) {
        double[] out = new double[targetLen];
        if (raw == null || raw.isEmpty() || targetLen <= 0) {
            return out;
        }
        int rawSize = raw.size();
        if (rawSize >= targetLen) {
            for (int i = 0; i < targetLen; i++) {
                Double v = raw.get(i);
                out[i] = v != null ? v * scale : 0.0;
            }
            return out;
        }
        // 当目标为 8760 全年序列，而上传的是 24 点单日典型曲线（或 24 的整倍数样本日）时，自动按日循环平铺，避免后 364 天全被置 0
        if (targetLen == 8760 && rawSize > 0 && rawSize % 24 == 0) {
            for (int i = 0; i < targetLen; i++) {
                Double v = raw.get(i % rawSize);
                out[i] = v != null ? v * scale : 0.0;
            }
            return out;
        }
        int copyLen = Math.min(rawSize, targetLen);
        for (int i = 0; i < copyLen; i++) {
            Double v = raw.get(i);
            out[i] = v != null ? v * scale : 0.0;
        }
        return out;
    }
}
