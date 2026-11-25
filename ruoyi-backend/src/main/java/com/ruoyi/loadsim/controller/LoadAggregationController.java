package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.service.LoadAggregationService;
import com.ruoyi.security.ProjectAccessService;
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
    private final ProjectAccessService projectAccessService;

    public LoadAggregationController(
            LoadAggregationService aggregationService,
            ProjectAccessService projectAccessService) {
        this.aggregationService = aggregationService;
        this.projectAccessService = projectAccessService;
    }

    @PostMapping("/execute")
    @PreAuthorize("@ss.hasPermi('loadsim:agg:exec')")
    @Log(title = "同一时刻负荷累加", businessType = BusinessType.EXECUTE)
    public AjaxResult executeAggregation(@RequestParam(required = false) Long projectId) {
        Long pid = projectAccessService.resolveTargetLeafProjectId(projectId);
        projectAccessService.checkLeafProjectExecutable(pid);
        Map<String, Object> res = aggregationService.aggregateProjectSameTimePoints(pid);
        return AjaxResult.success("当前项目同一时刻负荷累加完成！共生成 " + res.get("aggregatedDays") + " 天、" + res.get("aggregatedHours") + " 小时总用电量数据。", res);
    }

    @GetMapping("/overview")
    @PreAuthorize("@ss.hasPermi('loadsim:agg:list')")
    public AjaxResult getOverview(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String dataDate) {
        Long pid = projectAccessService.resolveTargetLeafProjectId(projectId);
        projectAccessService.checkProjectReadable(pid);
        return AjaxResult.success(aggregationService.getAggregationOverview(pid, dataDate));
    }
}
