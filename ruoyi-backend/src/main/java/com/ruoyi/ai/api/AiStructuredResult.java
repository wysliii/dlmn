package com.ruoyi.ai.api;

import java.io.Serializable;

/**
 * 强类型结构化 JSON 调用结果（用于账单/收资/路灯/校历等业务场景）。
 */
public class AiStructuredResult<T> implements Serializable {
    private static final long serialVersionUID = 1L;

    private T data;
    private String cleanedJson;
    private String rawContent;
    private String reasoningContent;
    private boolean repaired;
    private AiChatResponse response;

    public T getData() { return data; }
    public void setData(T data) { this.data = data; }
    public String getCleanedJson() { return cleanedJson; }
    public void setCleanedJson(String cleanedJson) { this.cleanedJson = cleanedJson; }
    public String getRawContent() { return rawContent; }
    public void setRawContent(String rawContent) { this.rawContent = rawContent; }
    public String getReasoningContent() { return reasoningContent; }
    public void setReasoningContent(String reasoningContent) { this.reasoningContent = reasoningContent; }
    public boolean isRepaired() { return repaired; }
    public void setRepaired(boolean repaired) { this.repaired = repaired; }
    public AiChatResponse getResponse() { return response; }
    public void setResponse(AiChatResponse response) { this.response = response; }
}
