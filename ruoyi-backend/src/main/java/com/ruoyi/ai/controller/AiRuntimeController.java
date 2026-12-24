package com.ruoyi.ai.controller;

import com.ruoyi.ai.service.AiCallLogService;
import com.ruoyi.ai.service.AiGatewayService;
import com.ruoyi.common.core.domain.AjaxResult;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * AI 模块面向全站业务页面的轻量运行时控制器（零密钥下发）。
 */
@RestController
@RequestMapping("/api/ai")
public class AiRuntimeController {

    private final AiGatewayService gatewayService;
    private final AiCallLogService callLogService;

    public AiRuntimeController(AiGatewayService gatewayService, AiCallLogService callLogService) {
        this.gatewayService = gatewayService;
        this.callLogService = callLogService;
    }

    @GetMapping("/runtime-config")
    @PreAuthorize("isAuthenticated()")
    public AjaxResult getRuntimeConfig() {
        return AjaxResult.success(gatewayService.getRuntimeConfig());
    }

    @PostMapping("/feedback")
    @PreAuthorize("isAuthenticated()")
    public AjaxResult submitFeedback(@RequestBody Map<String, Object> body) {
        Long logId = null;
        if (body != null && body.get("logId") instanceof Number) {
            logId = ((Number) body.get("logId")).longValue();
        }
        String requestId = body != null && body.get("requestId") != null ? String.valueOf(body.get("requestId")) : "";
        int score = body != null && body.get("score") instanceof Number ? ((Number) body.get("score")).intValue() : 0;
        String note = body != null && body.get("note") != null ? String.valueOf(body.get("note")) : "";
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String user = auth != null && auth.getName() != null ? auth.getName() : "";
        return AjaxResult.success("反馈已记录", callLogService.submitFeedback(logId, requestId, score, note, user));
    }
}
