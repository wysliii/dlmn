package com.ruoyi.ai.api;

import java.io.Serializable;

/**
 * OpenAI 兼容的工具调用项，为未来业务智能助手多步 Function Calling 预留标准结构。
 */
public class AiToolCall implements Serializable {
    private static final long serialVersionUID = 1L;

    private String id;
    private String type = "function";
    private String name;
    private String argumentsJson;

    public AiToolCall() {
    }

    public AiToolCall(String id, String name, String argumentsJson) {
        this.id = id;
        this.name = name;
        this.argumentsJson = argumentsJson;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getArgumentsJson() { return argumentsJson; }
    public void setArgumentsJson(String argumentsJson) { this.argumentsJson = argumentsJson; }
}
