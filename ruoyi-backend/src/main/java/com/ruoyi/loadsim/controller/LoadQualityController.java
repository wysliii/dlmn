package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.service.DataQualityService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 负荷数据质量检查与异常处理控制器
 */
@RestController
@RequestMapping("/api/loadsim/quality")
public class LoadQualityController {

    private final DataQualityService dataQualityService;

    public LoadQualityController(DataQualityService dataQualityService) {
        this.dataQualityService = dataQualityService;
    }

    @GetMapping("/overview")
    @PreAuthorize("@ss.hasPermi('loadsim:quality:list')")
    public AjaxResult getOverview(@RequestParam(defaultValue = "1") Long projectId) {
        return AjaxResult.success(dataQualityService.getProjectQualityOverview(projectId));
    }

    @PostMapping("/scan")
    @PreAuthorize("@ss.hasPermi('loadsim:quality:handle')")
    @Log(title = "数据质量检查", businessType = BusinessType.EXECUTE)
    public AjaxResult scanProject(
            @RequestParam(defaultValue = "1") Long projectId,
            @RequestParam(defaultValue = "true") boolean autoExcludeHighSeverity) {
        return AjaxResult.success("数据质量扫描完成！", dataQualityService.scanProjectQuality(projectId, autoExcludeHighSeverity));
    }

    @PostMapping("/handle")
    @PreAuthorize("@ss.hasPermi('loadsim:quality:handle')")
    @Log(title = "数据质量检查", businessType = BusinessType.UPDATE)
    public AjaxResult handleIssues(@RequestBody Map<String, Object> body) {
        Long projectId = body.get("projectId") != null ? Long.valueOf(body.get("projectId").toString()) : 1L;
        @SuppressWarnings("unchecked")
        List<Number> rawIds = (List<Number>) body.get("issueIds");
        List<Long> issueIds = new java.util.ArrayList<>();
        if (rawIds != null) {
            for (Number n : rawIds) {
                issueIds.add(n.longValue());
            }
        }
        String action = body.get("action") != null ? body.get("action").toString() : "EXCLUDE";
        String operator = currentUsername();
        return AjaxResult.success("异常处置已生效！", dataQualityService.handleIssues(projectId, issueIds, action, operator));
    }

    @PostMapping("/handle-date")
    @PreAuthorize("@ss.hasPermi('loadsim:quality:handle')")
    @Log(title = "数据质量检查", businessType = BusinessType.UPDATE)
    public AjaxResult handleDate(@RequestBody Map<String, Object> body) {
        Long projectId = body.get("projectId") != null ? Long.valueOf(body.get("projectId").toString()) : 1L;
        LocalDate date = LocalDate.parse(body.get("dataDate").toString());
        String action = body.get("action") != null ? body.get("action").toString() : "EXCLUDE";
        String operator = currentUsername();
        return AjaxResult.success("已完成该日期数据处置！", dataQualityService.handleDate(projectId, date, action, operator));
    }

    @GetMapping("/day-curve")
    @PreAuthorize("@ss.hasPermi('loadsim:quality:list')")
    public AjaxResult getDayCurve(
            @RequestParam(defaultValue = "1") Long projectId,
            @RequestParam String dataDate) {
        return AjaxResult.success(dataQualityService.getDayComparisonCurve(projectId, LocalDate.parse(dataDate)));
    }

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "admin";
    }
}
