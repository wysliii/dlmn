package com.ruoyi.core.api.kernel;

import com.ruoyi.core.api.dto.TimeSeriesInput;
import com.ruoyi.core.api.dto.TimeSeriesRow;
import com.ruoyi.core.api.dto.TimeSeriesValidationInput;
import com.ruoyi.core.api.dto.TimeSeriesValidationResult;

import java.util.List;

/**
 * 8760 小时电力负荷时序模拟算法内核契约。
 */
public interface TimeSeriesKernel {

    List<TimeSeriesRow> simulateYear8760(TimeSeriesInput input);

    double[] computeFourierHarmonicCurve(double[] series24, int maxOrder);

    TimeSeriesValidationResult validateSimulation(TimeSeriesValidationInput input);
}
