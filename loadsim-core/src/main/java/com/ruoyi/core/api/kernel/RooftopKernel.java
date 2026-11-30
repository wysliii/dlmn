package com.ruoyi.core.api.kernel;

import com.ruoyi.core.api.dto.RooftopLoadOutcome;
import com.ruoyi.core.api.dto.RooftopLoadResolver;
import com.ruoyi.loadsim.rooftoppv.domain.BuildingConsumptionType;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalResponse;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 混凝土屋面光伏容量 6 步排布与消纳校核算法内核契约。
 */
public interface RooftopKernel {

    RooftopPvEvalResponse evaluate(RooftopPvEvalRequest input, RooftopLoadResolver loadResolver);

    RooftopPvEvalResponse evaluateSingleBuilding(RooftopPvEvalRequest input, RooftopLoadResolver loadResolver);

    RooftopLoadOutcome calculateFromHourlySeries(
            BuildingConsumptionType type,
            double[] hourlyLoadKw,
            List<LocalDateTime> timeSlots,
            Map<LocalDate, String> calendarMap,
            List<String> dayTypes,
            int startHour,
            int endHour,
            String dataSourceUsed);
}
