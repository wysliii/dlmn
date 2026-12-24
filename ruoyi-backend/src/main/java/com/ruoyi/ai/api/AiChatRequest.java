package com.ruoyi.ai.api;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 统一 AI 对话与结构化抽取请求契约。
 */
public class AiChatRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    private String sceneCode;
    private String modelId;
    private String systemPromptOverride;
    private List<AiMessage> messages = new ArrayList<>();

    private Boolean thinkingEnabled;
    private String thinkingAdapter;
    private String reasoningEffort;
    private Integer thinkingBudgetTokens;
    private Double temperature;
    private Double topP;
    private Integer maxOutputTokens;
    private Boolean stream;
    private Boolean jsonMode;
    private String responseSchemaJson;
    private Map<String, Object> extraBody;

    /** 可选 OpenAI tools 定义列表（调测探针与未来智能助手使用） */
    private List<Map<String, Object>> tools;
    private Object toolChoice;

    /** 仅测试台/探针可打开，返回脱敏后的实际请求体 JSON 预览 */
    private Boolean includeRawRequestPreview = Boolean.FALSE;

    /** 是否允许跳过场景启用状态（仅在线调测台与探针模式设为 true） */
    private Boolean playgroundMode = Boolean.FALSE;

    private AiExecutionContext context;

    public String getSceneCode() { return sceneCode; }
    public void setSceneCode(String sceneCode) { this.sceneCode = sceneCode; }
    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }
    public String getSystemPromptOverride() { return systemPromptOverride; }
    public void setSystemPromptOverride(String systemPromptOverride) { this.systemPromptOverride = systemPromptOverride; }
    public List<AiMessage> getMessages() { return messages; }
    public void setMessages(List<AiMessage> messages) { this.messages = messages != null ? messages : new ArrayList<AiMessage>(); }
    public Boolean getThinkingEnabled() { return thinkingEnabled; }
    public void setThinkingEnabled(Boolean thinkingEnabled) { this.thinkingEnabled = thinkingEnabled; }
    public String getThinkingAdapter() { return thinkingAdapter; }
    public void setThinkingAdapter(String thinkingAdapter) { this.thinkingAdapter = thinkingAdapter; }
    public String getReasoningEffort() { return reasoningEffort; }
    public void setReasoningEffort(String reasoningEffort) { this.reasoningEffort = reasoningEffort; }
    public Integer getThinkingBudgetTokens() { return thinkingBudgetTokens; }
    public void setThinkingBudgetTokens(Integer thinkingBudgetTokens) { this.thinkingBudgetTokens = thinkingBudgetTokens; }
    public Double getTemperature() { return temperature; }
    public void setTemperature(Double temperature) { this.temperature = temperature; }
    public Double getTopP() { return topP; }
    public void setTopP(Double topP) { this.topP = topP; }
    public Integer getMaxOutputTokens() { return maxOutputTokens; }
    public void setMaxOutputTokens(Integer maxOutputTokens) { this.maxOutputTokens = maxOutputTokens; }
    public Boolean getStream() { return stream; }
    public void setStream(Boolean stream) { this.stream = stream; }
    public Boolean getJsonMode() { return jsonMode; }
    public void setJsonMode(Boolean jsonMode) { this.jsonMode = jsonMode; }
    public String getResponseSchemaJson() { return responseSchemaJson; }
    public void setResponseSchemaJson(String responseSchemaJson) { this.responseSchemaJson = responseSchemaJson; }
    public Map<String, Object> getExtraBody() { return extraBody; }
    public void setExtraBody(Map<String, Object> extraBody) { this.extraBody = extraBody; }
    public List<Map<String, Object>> getTools() { return tools; }
    public void setTools(List<Map<String, Object>> tools) { this.tools = tools; }
    public Object getToolChoice() { return toolChoice; }
    public void setToolChoice(Object toolChoice) { this.toolChoice = toolChoice; }
    public Boolean getIncludeRawRequestPreview() { return includeRawRequestPreview; }
    public void setIncludeRawRequestPreview(Boolean includeRawRequestPreview) { this.includeRawRequestPreview = includeRawRequestPreview; }
    public Boolean getPlaygroundMode() { return playgroundMode; }
    public void setPlaygroundMode(Boolean playgroundMode) { this.playgroundMode = playgroundMode; }
    public AiExecutionContext getContext() { return context; }
    public void setContext(AiExecutionContext context) { this.context = context; }
}
