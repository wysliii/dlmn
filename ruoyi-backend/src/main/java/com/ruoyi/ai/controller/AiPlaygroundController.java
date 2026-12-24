package com.ruoyi.ai.controller;

import com.ruoyi.ai.api.AiChatRequest;
import com.ruoyi.ai.api.AiChatResponse;
import com.ruoyi.ai.api.AiExecutionContext;
import com.ruoyi.ai.service.AiGatewayService;
import com.ruoyi.ai.spi.AiToolRegistry;
import com.ruoyi.common.core.domain.AjaxResult;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 智能中心 - 在线调测台控制器（支持同步与 SSE 流式调测、查看已注册 SPI 业务工具）。
 */
@RestController
@RequestMapping("/api/ai/playground")
public class AiPlaygroundController {

    private final AiGatewayService gatewayService;
    private final AiToolRegistry toolRegistry;

    public AiPlaygroundController(AiGatewayService gatewayService, AiToolRegistry toolRegistry) {
        this.gatewayService = gatewayService;
        this.toolRegistry = toolRegistry;
    }

    @PostMapping("/chat")
    @PreAuthorize("@ss.hasPermi('ai:playground:use')")
    public AjaxResult chatSync(@RequestBody AiChatRequest request) {
        normalizePlaygroundRequest(request, false);
        AiChatResponse resp = gatewayService.invokeText(request);
        return AjaxResult.success(resp);
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("@ss.hasPermi('ai:playground:use')")
    public SseEmitter chatStream(@RequestBody AiChatRequest request, HttpServletResponse response) {
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache, no-transform");
        normalizePlaygroundRequest(request, true);
        return gatewayService.streamToEmitter(request);
    }

    @GetMapping("/tools")
    @PreAuthorize("@ss.hasPermi('ai:playground:use')")
    public AjaxResult listRegisteredTools() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("tools", toolRegistry.describeTools());
        data.put("contextProviderCount", toolRegistry.listContextProviders().size());
        return AjaxResult.success(data);
    }

    private void normalizePlaygroundRequest(AiChatRequest request, boolean stream) {
        request.setPlaygroundMode(Boolean.TRUE);
        request.setIncludeRawRequestPreview(Boolean.TRUE);
        request.setStream(stream);
        if (request.getContext() == null) {
            request.setContext(new AiExecutionContext());
        }
        request.getContext().setCallType("CHAT");
        if (request.getSceneCode() == null || request.getSceneCode().trim().isEmpty()) {
            request.setSceneCode("PLAYGROUND");
        }
    }
}
