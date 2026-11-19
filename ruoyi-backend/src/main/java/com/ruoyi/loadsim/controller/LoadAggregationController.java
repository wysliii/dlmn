package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.service.LoadAggregationService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 同一时刻电力负荷累加控制器（按项目 projectId 区分）
 */
@RestController
@RequestMapping("/api/loadsim/aggregation")
public class LoadAggregationController {

    private final LoadAggregationService aggregationService;

    public LoadAggregationController(LoadAggregationService aggregationService) {
        this.aggregationService = aggregationService;
    }

    @PostMapping("/execute")
    @PreAuthorize("@ss.hasPermi('loadsim:agg:exec')")
    @Log(title = "同一时刻负荷累加", businessType = BusinessType.EXECUTE)
    public AjaxResult executeAggregation(@RequestParam(defaultValue = "1") Long projectId) {
        Map<String, Object> res = aggregationService.aggregateProjectSameTimePoints(projectId);
        return AjaxResult.success("当前项目同一时刻负荷累加完成！共生成 " + res.get("aggregatedDays") + " 天、" + res.get("aggregatedHours") + " 小时总用电量数据。", res);
    }

    @GetMapping("/overview")
    @PreAuthorize("@ss.hasPermi('loadsim:agg:list')")
    public AjaxResult getOverview(
            @RequestParam(defaultValue = "1") Long projectId,
            @RequestParam(required = false) String dataDate) {
        return AjaxResult.success(aggregationService.getAggregationOverview(projectId, dataDate));
    }
}
