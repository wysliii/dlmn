package com.ruoyi.core.api.dto;

import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest;

/**
 * 屋面光伏消纳负荷数据读取回调接口（由业务侧实现数据拉取，内核侧负责计算融合）。
 */
@FunctionalInterface
public interface RooftopLoadResolver {

    RooftopLoadOutcome resolve(RooftopPvEvalRequest req);
}
