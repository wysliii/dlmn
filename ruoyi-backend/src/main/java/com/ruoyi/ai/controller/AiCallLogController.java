package com.ruoyi.ai.controller;

import com.ruoyi.ai.service.AiCallLogService;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;

/**
 * AI 智能中心 - 调用日志与统计看板控制器
 */
@RestController
@RequestMapping("/api/ai/logs")
public class AiCallLogController {

    private final AiCallLogService callLogService;

    public AiCallLogController(AiCallLogService callLogService) {
        this.callLogService = callLogService;
    }

    @GetMapping
    @PreAuthorize("@ss.hasPermi('ai:log:view')")
    public AjaxResult pageLogs(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String sceneCode,
            @RequestParam(required = false) String modelId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String userName,
            @RequestParam(required = false) String traceId,
            @RequestParam(required = false) Integer days) {
        return AjaxResult.success(callLogService.queryPage(pageNum, pageSize, sceneCode, modelId, status, userName, traceId, days));
    }

    @GetMapping("/stats")
    @PreAuthorize("@ss.hasPermi('ai:log:view')")
    public AjaxResult getStats(@RequestParam(defaultValue = "7") int days) {
        return AjaxResult.success(callLogService.getStats(days));
    }

    @DeleteMapping
    @PreAuthorize("@ss.hasPermi('ai:log:clean')")
    @Log(title = "AI调用日志清理", businessType = BusinessType.CLEAN, isSaveResponseData = false)
    public AjaxResult cleanLogs(@RequestParam(defaultValue = "30") int retentionDays) {
        int deleted = callLogService.cleanLogsOlderThanDays(retentionDays);
        return AjaxResult.success("已清理 " + deleted + " 条历史 AI 调用日志！", Collections.singletonMap("deletedCount", deleted));
    }
}
