package com.ruoyi.loadsim.pvestimate.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * 返回给前端的光伏发电量测算响应 DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PvEstimateResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    private Double annualAcKwh;

    private Double specificYieldKwhPerKwp;

    private Double performanceRatio;

    private Double capacityFactor;

    private List<Double> monthlyAcKwh;

    private List<Double> hourlyAcKw;

    private MatchedWeatherGridDto matchedGrid;

    private boolean cacheHit;

    private long elapsedMs;

    private String coordinateSystem;
}
