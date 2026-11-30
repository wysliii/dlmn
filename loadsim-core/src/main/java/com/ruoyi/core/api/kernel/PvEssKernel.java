package com.ruoyi.core.api.kernel;

import com.ruoyi.loadsim.pvstorage.domain.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 光伏+储能+热泵 8760 逐时能量平衡与 365 天收益外推算法内核契约。
 */
public interface PvEssKernel {

    PvStorageSimulationResult buildFullSimulationResult(
            PvStorageSimulationRequest req,
            List<LocalDateTime> timeSlots,
            TouTariffConfig tariffConfig,
            HeatPumpStrategyConfig hpConfig,
            Map<LocalDate, String> calendarMap,
            double[] baseLoad,
            double[] heatPumpLoad,
            double[] otherLoad,
            double[] pvRawBaseline,
            double pvBaseRef);

    List<PvStorageHourlyRow> runHourlyBalanceEngine(
            PvStorageSimulationRequest req,
            List<LocalDateTime> timeSlots,
            TouTariffConfig tariffConfig,
            double[] baseLoad,
            double[] heatPumpLoad,
            double[] otherLoad,
            double[] pvRawBaseline,
            double pvBaseRef);

    PvStorageSimulationResult.Extrapolation365Result extrapolate365(
            List<PvStorageHourlyRow> hourlyRows,
            int year,
            Map<LocalDate, String> calendarMap);

    PvStorageSimulationResult.HeatPump365Result computeHeatPump365(
            int year,
            Map<LocalDate, String> calendarMap,
            TouTariffConfig tariffConfig,
            HeatPumpStrategyConfig hpConfig);
}
