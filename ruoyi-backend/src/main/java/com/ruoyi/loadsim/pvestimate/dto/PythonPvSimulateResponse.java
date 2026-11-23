package com.ruoyi.loadsim.pvestimate.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Python 微服务 POST /api/v1/pv/simulate 返回结果契约
 */
@Data
public class PythonPvSimulateResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    @JsonProperty("annual_ac_kwh")
    private Double annualAcKwh;

    @JsonProperty("specific_yield_kwh_per_kwp")
    private Double specificYieldKwhPerKwp;

    @JsonProperty("performance_ratio")
    private Double performanceRatio;

    @JsonProperty("capacity_factor")
    private Double capacityFactor;

    @JsonProperty("monthly_ac_kwh")
    private List<Double> monthlyAcKwh;

    @JsonProperty("hourly_ac_kw")
    private List<Double> hourlyAcKw;
}
