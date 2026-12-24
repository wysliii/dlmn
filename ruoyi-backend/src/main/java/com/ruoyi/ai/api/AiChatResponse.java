package com.ruoyi.ai.api;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 统一 AI 调用响应
 */
public class AiChatResponse implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    private String traceId;
    private Long logId;
    private String modelId;
    private boolean fallbackUsed;
    private String content = "";
    private String reasoningContent = "";
    private String finishReason = "";
    private List<AiToolCall> toolCalls = new ArrayList<>();
    private AiUsage usage = new AiUsage();
    private Integer ttftMs;
    private Integer latencyMs;
    private Map<String, Object> rawRequestPreview;

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public Long getLogId() { return logId; }
    public void setLogId(Long logId) { this.logId = logId; }
    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }
    public boolean isFallbackUsed() { return fallbackUsed; }
    public void setFallbackUsed(boolean fallbackUsed) { this.fallbackUsed = fallbackUsed; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content != null ? content : ""; }
    public String getReasoningContent() { return reasoningContent; }
    public void setReasoningContent(String reasoningContent) { this.reasoningContent = reasoningContent != null ? reasoningContent : ""; }
    public String getFinishReason() { return finishReason; }
    public void setFinishReason(String finishReason) { this.finishReason = finishReason != null ? finishReason : ""; }
    public List<AiToolCall> getToolCalls() { return toolCalls; }
    public void setToolCalls(List<AiToolCall> toolCalls) { this.toolCalls = toolCalls != null ? toolCalls : new ArrayList<AiToolCall>(); }
    public AiUsage getUsage() { return usage; }
    public void setUsage(AiUsage usage) { this.usage = usage != null ? usage : new AiUsage(); }
    public Integer getTtftMs() { return ttftMs; }
    public void setTtftMs(Integer ttftMs) { this.ttftMs = ttftMs; }
    public Integer getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Integer latencyMs) { this.latencyMs = latencyMs; }
    public Map<String, Object> getRawRequestPreview() { return rawRequestPreview; }
    public void setRawRequestPreview(Map<String, Object> rawRequestPreview) { this.rawRequestPreview = rawRequestPreview; }
}
