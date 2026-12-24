package com.ruoyi.ai.api;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 统一对话消息模型：同时覆盖系统指令、多轮文本、视觉图片与 Function Calling 工具回传。
 */
public class AiMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private String role;
    private String content;
    private List<AiContentPart> parts;
    private List<AiToolCall> toolCalls;
    private String toolCallId;
    private String name;

    public static AiMessage system(String content) {
        AiMessage m = new AiMessage();
        m.setRole("system");
        m.setContent(content);
        return m;
    }

    public static AiMessage user(String content) {
        AiMessage m = new AiMessage();
        m.setRole("user");
        m.setContent(content);
        return m;
    }

    public static AiMessage userWithParts(String text, List<AiContentPart> extraParts) {
        AiMessage m = new AiMessage();
        m.setRole("user");
        List<AiContentPart> all = new ArrayList<>();
        if (text != null && !text.isEmpty()) {
            all.add(AiContentPart.text(text));
        }
        if (extraParts != null) {
            all.addAll(extraParts);
        }
        m.setParts(all);
        return m;
    }

    public static AiMessage assistant(String content) {
        AiMessage m = new AiMessage();
        m.setRole("assistant");
        m.setContent(content);
        return m;
    }

    public static AiMessage toolResult(String toolCallId, String toolName, String content) {
        AiMessage m = new AiMessage();
        m.setRole("tool");
        m.setToolCallId(toolCallId);
        m.setName(toolName);
        m.setContent(content);
        return m;
    }

    public boolean hasImagePart() {
        if (parts == null || parts.isEmpty()) {
            return false;
        }
        for (AiContentPart p : parts) {
            if (p != null && (AiContentPart.TYPE_IMAGE_BASE64.equalsIgnoreCase(p.getType())
                    || AiContentPart.TYPE_IMAGE_URL.equalsIgnoreCase(p.getType()))) {
                return true;
            }
        }
        return false;
    }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public List<AiContentPart> getParts() { return parts; }
    public void setParts(List<AiContentPart> parts) { this.parts = parts; }
    public List<AiToolCall> getToolCalls() { return toolCalls; }
    public void setToolCalls(List<AiToolCall> toolCalls) { this.toolCalls = toolCalls; }
    public String getToolCallId() { return toolCallId; }
    public void setToolCallId(String toolCallId) { this.toolCallId = toolCallId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
}
