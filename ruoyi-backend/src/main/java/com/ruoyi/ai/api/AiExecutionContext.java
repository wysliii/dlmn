package com.ruoyi.ai.api;

import java.io.Serializable;
import java.util.UUID;

/**
 * AI 执行上下文：用于透传用户身份、项目归属、调用链与并发优先级，
 * 支撑跨线程 SecurityContext 传递、多步 Agent 链路串联与批任务并发隔离。
 */
public class AiExecutionContext implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Priority {
        INTERACTIVE,
        BATCH
    }

    private Long userId;
    private String username;
    private Long projectId;
    private String projectName;
    private String sessionId;
    private String traceId;
    private String parentCallId;
    private String batchId;
    private String callType = "CHAT";
    private Priority priority = Priority.INTERACTIVE;

    public static AiExecutionContext interactive(Long userId, String username) {
        AiExecutionContext ctx = new AiExecutionContext();
        ctx.setUserId(userId);
        ctx.setUsername(username);
        ctx.setTraceId(newId());
        ctx.setPriority(Priority.INTERACTIVE);
        return ctx;
    }

    public static AiExecutionContext batch(Long userId, String username, String batchId) {
        AiExecutionContext ctx = interactive(userId, username);
        ctx.setBatchId(batchId);
        ctx.setCallType("BATCH");
        ctx.setPriority(Priority.BATCH);
        return ctx;
    }

    public static String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public String ensureTraceId() {
        if (traceId == null || traceId.trim().isEmpty()) {
            traceId = newId();
        }
        return traceId;
    }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public String getProjectName() { return projectName; }
    public void setProjectName(String projectName) { this.projectName = projectName; }
    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public String getParentCallId() { return parentCallId; }
    public void setParentCallId(String parentCallId) { this.parentCallId = parentCallId; }
    public String getBatchId() { return batchId; }
    public void setBatchId(String batchId) { this.batchId = batchId; }
    public String getCallType() { return callType; }
    public void setCallType(String callType) { this.callType = callType; }
    public Priority getPriority() { return priority; }
    public void setPriority(Priority priority) { this.priority = priority != null ? priority : Priority.INTERACTIVE; }
}
