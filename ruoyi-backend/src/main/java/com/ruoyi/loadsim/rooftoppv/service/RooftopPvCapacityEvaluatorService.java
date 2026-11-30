package com.ruoyi.loadsim.rooftoppv.service;

import com.ruoyi.core.api.LoadSimCore;
import com.ruoyi.core.api.dto.RooftopLoadOutcome;
import com.ruoyi.core.api.kernel.RooftopKernel;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 混凝土屋面光伏容量简要评估引擎（适配器，核心排布与消纳校核委托至 loadsim-core 内核执行）。
 */
@Service
public class RooftopPvCapacityEvaluatorService {

    private final LoadConsumptionCalculator loadConsumptionCalculator;

    @Autowired(required = false)
    private RooftopKernel rooftopKernel;

    public RooftopPvCapacityEvaluatorService() {
        this.loadConsumptionCalculator = new LoadConsumptionCalculator();
    }

    @Autowired
    public RooftopPvCapacityEvaluatorService(LoadConsumptionCalculator loadConsumptionCalculator) {
        this.loadConsumptionCalculator = loadConsumptionCalculator;
    }

    private RooftopKernel resolveKernel() {
        return rooftopKernel != null ? rooftopKernel : LoadSimCore.currentRuntime().rooftopKernel();
    }

    public RooftopPvEvalResponse evaluate(RooftopPvEvalRequest input) {
        return resolveKernel().evaluate(input, this::resolveConsumptionLimit);
    }

    public RooftopPvEvalResponse evaluateSingleBuilding(RooftopPvEvalRequest input) {
        return resolveKernel().evaluateSingleBuilding(input, this::resolveConsumptionLimit);
    }

    private RooftopLoadOutcome resolveConsumptionLimit(RooftopPvEvalRequest req) {
        LoadConsumptionCalculator.LoadCalculationOutcome out = loadConsumptionCalculator.calculateLimitFromRequest(req);
        return new RooftopLoadOutcome(out.getLimitKw(), out.getStats());
    }
}
