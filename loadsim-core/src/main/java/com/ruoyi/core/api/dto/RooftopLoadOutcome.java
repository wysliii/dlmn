package com.ruoyi.core.api.dto;

import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalResponse.LoadConsumptionStats;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 屋面光伏消纳负荷上限计算结果。
 */
public class RooftopLoadOutcome implements Serializable {

    private static final long serialVersionUID = 1L;

    private final BigDecimal limitKw;
    private final LoadConsumptionStats stats;

    public RooftopLoadOutcome(BigDecimal limitKw, LoadConsumptionStats stats) {
        this.limitKw = limitKw;
        this.stats = stats;
    }

    public BigDecimal getLimitKw() { return limitKw; }
    public LoadConsumptionStats getStats() { return stats; }
}
