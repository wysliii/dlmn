package com.ruoyi.ai.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.io.Serializable;
import java.util.Date;

/**
 * AI 调用审计与计量日志实体 ai_call_log（采用定期硬清理，不混用为长期聊天会话表）
 */
@TableName("ai_call_log")
public class AiCallLog implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "log_id", type = IdType.AUTO)
    private Long logId;

    private String requestId = "";
    private String traceId = "";
    private String sessionId = "";
    private String parentCallId = "";
    private String batchId = "";
    private String callType = "CHAT";
    private String sceneCode = "PLAYGROUND";
    private String modelId = "";
    private Integer fallbackUsed = 0;

    private Long userId;
    private String userName = "";
    private Long projectId;
    private String projectName = "";

    private String status = "SUCCESS";
    private Integer streamMode = 0;
    private Integer ttftMs;
    private Integer latencyMs;
    private Integer promptTokens = 0;
    private Integer completionTokens = 0;
    private Integer reasoningTokens = 0;
    private Integer totalTokens = 0;
    private Integer usageUnknown = 0;
    private Integer toolCallsCount = 0;

    private Integer feedbackScore = 0;
    private String feedbackNote = "";
    private String errorCode = "";
    private String errorMsg = "";
    private String requestSnapshot;
    private String responseSnapshot;
    private Date createTime;

    public Long getLogId() { return logId; }
    public void setLogId(Long logId) { this.logId = logId; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }
    public String getParentCallId() { return parentCallId; }
    public void setParentCallId(String parentCallId) { this.parentCallId = parentCallId; }
    public String getBatchId() { return batchId; }
    public void setBatchId(String batchId) { this.batchId = batchId; }
    public String getCallType() { return callType; }
    public void setCallType(String callType) { this.callType = callType; }
    public String getSceneCode() { return sceneCode; }
    public void setSceneCode(String sceneCode) { this.sceneCode = sceneCode; }
    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }
    public Integer getFallbackUsed() { return fallbackUsed; }
    public void setFallbackUsed(Integer fallbackUsed) { this.fallbackUsed = fallbackUsed; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public String getProjectName() { return projectName; }
    public void setProjectName(String projectName) { this.projectName = projectName; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getStreamMode() { return streamMode; }
    public void setStreamMode(Integer streamMode) { this.streamMode = streamMode; }
    public Integer getTtftMs() { return ttftMs; }
    public void setTtftMs(Integer ttftMs) { this.ttftMs = ttftMs; }
    public Integer getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Integer latencyMs) { this.latencyMs = latencyMs; }
    public Integer getPromptTokens() { return promptTokens; }
    public void setPromptTokens(Integer promptTokens) { this.promptTokens = promptTokens; }
    public Integer getCompletionTokens() { return completionTokens; }
    public void setCompletionTokens(Integer completionTokens) { this.completionTokens = completionTokens; }
    public Integer getReasoningTokens() { return reasoningTokens; }
    public void setReasoningTokens(Integer reasoningTokens) { this.reasoningTokens = reasoningTokens; }
    public Integer getTotalTokens() { return totalTokens; }
    public void setTotalTokens(Integer totalTokens) { this.totalTokens = totalTokens; }
    public Integer getUsageUnknown() { return usageUnknown; }
    public void setUsageUnknown(Integer usageUnknown) { this.usageUnknown = usageUnknown; }
    public Integer getToolCallsCount() { return toolCallsCount; }
    public void setToolCallsCount(Integer toolCallsCount) { this.toolCallsCount = toolCallsCount; }
    public Integer getFeedbackScore() { return feedbackScore; }
    public void setFeedbackScore(Integer feedbackScore) { this.feedbackScore = feedbackScore; }
    public String getFeedbackNote() { return feedbackNote; }
    public void setFeedbackNote(String feedbackNote) { this.feedbackNote = feedbackNote; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getErrorMsg() { return errorMsg; }
    public void setErrorMsg(String errorMsg) { this.errorMsg = errorMsg; }
    public String getRequestSnapshot() { return requestSnapshot; }
    public void setRequestSnapshot(String requestSnapshot) { this.requestSnapshot = requestSnapshot; }
    public String getResponseSnapshot() { return responseSnapshot; }
    public void setResponseSnapshot(String responseSnapshot) { this.responseSnapshot = responseSnapshot; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
}
