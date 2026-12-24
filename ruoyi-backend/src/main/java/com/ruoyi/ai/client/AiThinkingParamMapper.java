package com.ruoyi.ai.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiChatRequest;
import com.ruoyi.ai.api.AiContentPart;
import com.ruoyi.ai.api.AiMessage;
import com.ruoyi.ai.api.AiToolCall;
import com.ruoyi.ai.domain.AiGatewayConfig;
import com.ruoyi.ai.domain.AiModel;
import com.ruoyi.ai.domain.AiScene;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 三层配置合并器（全局 -> 模型 -> 场景 -> 单次请求）+ 思考参数适配器 + OpenAI 请求体构造器。
 * 同时产出 parameterSources 映射，便于前端展示每一项生效参数的来源层级。
 */
@Component
public class AiThinkingParamMapper {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<Map<String, Object>>() {};
    private final ObjectMapper objectMapper;

    public AiThinkingParamMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public static class ResolvedParams {
        private String modelId;
        private String providerHint = "custom";
        private String endpointPath = "/chat/completions";
        private boolean thinkingEnabled;
        private String thinkingAdapter = "AUTO";
        private String reasoningEffort = "medium";
        private Integer thinkingBudgetTokens;
        private Double temperature = 0.3;
        private Double topP;
        private Double frequencyPenalty;
        private Double presencePenalty;
        private Integer maxOutputTokens = 4096;
        private boolean streamEnabled = true;
        private boolean jsonMode = false;
        private String responseSchemaJson = "";
        private Map<String, Object> extraBody = new LinkedHashMap<>();
        private Map<String, String> sources = new LinkedHashMap<>();

        public String getModelId() { return modelId; }
        public void setModelId(String modelId) { this.modelId = modelId; }
        public String getProviderHint() { return providerHint; }
        public void setProviderHint(String providerHint) { this.providerHint = providerHint; }
        public String getEndpointPath() { return endpointPath; }
        public void setEndpointPath(String endpointPath) { this.endpointPath = endpointPath; }
        public boolean isThinkingEnabled() { return thinkingEnabled; }
        public void setThinkingEnabled(boolean thinkingEnabled) { this.thinkingEnabled = thinkingEnabled; }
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
        public Double getFrequencyPenalty() { return frequencyPenalty; }
        public void setFrequencyPenalty(Double frequencyPenalty) { this.frequencyPenalty = frequencyPenalty; }
        public Double getPresencePenalty() { return presencePenalty; }
        public void setPresencePenalty(Double presencePenalty) { this.presencePenalty = presencePenalty; }
        public Integer getMaxOutputTokens() { return maxOutputTokens; }
        public void setMaxOutputTokens(Integer maxOutputTokens) { this.maxOutputTokens = maxOutputTokens; }
        public boolean isStreamEnabled() { return streamEnabled; }
        public void setStreamEnabled(boolean streamEnabled) { this.streamEnabled = streamEnabled; }
        public boolean isJsonMode() { return jsonMode; }
        public void setJsonMode(boolean jsonMode) { this.jsonMode = jsonMode; }
        public String getResponseSchemaJson() { return responseSchemaJson; }
        public void setResponseSchemaJson(String responseSchemaJson) { this.responseSchemaJson = responseSchemaJson; }
        public Map<String, Object> getExtraBody() { return extraBody; }
        public void setExtraBody(Map<String, Object> extraBody) { this.extraBody = extraBody; }
        public Map<String, String> getSources() { return sources; }
        public void setSources(Map<String, String> sources) { this.sources = sources; }
    }

    public ResolvedParams resolve(
            AiGatewayConfig gateway,
            AiModel model,
            AiScene scene,
            AiChatRequest request,
            String effectiveModelId) {

        ResolvedParams out = new ResolvedParams();
        out.setModelId(effectiveModelId);
        out.getSources().put("temperature", "DEFAULT");
        out.getSources().put("maxOutputTokens", "DEFAULT");
        out.getSources().put("thinkingEnabled", "DEFAULT");
        out.getSources().put("thinkingAdapter", "DEFAULT");
        out.getSources().put("reasoningEffort", "DEFAULT");
        out.getSources().put("streamEnabled", "DEFAULT");
        out.getSources().put("jsonMode", "DEFAULT");

        if (model != null) {
            if (model.getProviderHint() != null && !model.getProviderHint().trim().isEmpty()) {
                out.setProviderHint(model.getProviderHint().trim());
            }
            if (model.getCustomEndpointPath() != null && !model.getCustomEndpointPath().trim().isEmpty()) {
                out.setEndpointPath(model.getCustomEndpointPath().trim());
            }
            if (model.getThinkingEnabled() != null) {
                out.setThinkingEnabled(model.getThinkingEnabled() == 1);
                out.getSources().put("thinkingEnabled", "MODEL");
            }
            if (model.getThinkingAdapter() != null && !model.getThinkingAdapter().trim().isEmpty()) {
                out.setThinkingAdapter(model.getThinkingAdapter().trim());
                out.getSources().put("thinkingAdapter", "MODEL");
            }
            if (model.getReasoningEffort() != null && !model.getReasoningEffort().trim().isEmpty()) {
                out.setReasoningEffort(model.getReasoningEffort().trim());
                out.getSources().put("reasoningEffort", "MODEL");
            }
            if (model.getThinkingBudgetTokens() != null) {
                out.setThinkingBudgetTokens(model.getThinkingBudgetTokens());
                out.getSources().put("thinkingBudgetTokens", "MODEL");
            }
            if (model.getTemperature() != null) {
                out.setTemperature(model.getTemperature().doubleValue());
                out.getSources().put("temperature", "MODEL");
            }
            if (model.getTopP() != null) {
                out.setTopP(model.getTopP().doubleValue());
                out.getSources().put("topP", "MODEL");
            }
            if (model.getFrequencyPenalty() != null) {
                out.setFrequencyPenalty(model.getFrequencyPenalty().doubleValue());
            }
            if (model.getPresencePenalty() != null) {
                out.setPresencePenalty(model.getPresencePenalty().doubleValue());
            }
            if (model.getMaxOutputTokens() != null && model.getMaxOutputTokens() > 0) {
                out.setMaxOutputTokens(model.getMaxOutputTokens());
                out.getSources().put("maxOutputTokens", "MODEL");
            }
            if (model.getStreamEnabled() != null) {
                out.setStreamEnabled(model.getStreamEnabled() == 1);
                out.getSources().put("streamEnabled", "MODEL");
            }
            mergeMaps(out.getExtraBody(), parseJsonMap(model.getExtraBodyJson()));
        }

        if (scene != null) {
            if ("STRUCTURED_JSON".equalsIgnoreCase(scene.getSceneMode())
                    || "VISION_JSON".equalsIgnoreCase(scene.getSceneMode())) {
                out.setJsonMode(true);
                out.getSources().put("jsonMode", "SCENE");
            }
            if (scene.getOutputSchemaJson() != null && !scene.getOutputSchemaJson().trim().isEmpty()) {
                out.setResponseSchemaJson(scene.getOutputSchemaJson().trim());
            }
            Map<String, Object> ov = parseJsonMap(scene.getOverrideParamsJson());
            applyOverrideMap(out, ov, "SCENE");
        }

        if (request != null) {
            if (request.getThinkingEnabled() != null) {
                out.setThinkingEnabled(request.getThinkingEnabled());
                out.getSources().put("thinkingEnabled", "REQUEST");
            }
            if (request.getThinkingAdapter() != null && !request.getThinkingAdapter().trim().isEmpty()) {
                out.setThinkingAdapter(request.getThinkingAdapter().trim());
                out.getSources().put("thinkingAdapter", "REQUEST");
            }
            if (request.getReasoningEffort() != null && !request.getReasoningEffort().trim().isEmpty()) {
                out.setReasoningEffort(request.getReasoningEffort().trim());
                out.getSources().put("reasoningEffort", "REQUEST");
            }
            if (request.getThinkingBudgetTokens() != null) {
                out.setThinkingBudgetTokens(request.getThinkingBudgetTokens());
                out.getSources().put("thinkingBudgetTokens", "REQUEST");
            }
            if (request.getTemperature() != null) {
                out.setTemperature(request.getTemperature());
                out.getSources().put("temperature", "REQUEST");
            }
            if (request.getTopP() != null) {
                out.setTopP(request.getTopP());
                out.getSources().put("topP", "REQUEST");
            }
            if (request.getMaxOutputTokens() != null && request.getMaxOutputTokens() > 0) {
                out.setMaxOutputTokens(request.getMaxOutputTokens());
                out.getSources().put("maxOutputTokens", "REQUEST");
            }
            if (request.getStream() != null) {
                out.setStreamEnabled(request.getStream());
                out.getSources().put("streamEnabled", "REQUEST");
            }
            if (request.getJsonMode() != null) {
                out.setJsonMode(request.getJsonMode());
                out.getSources().put("jsonMode", "REQUEST");
            }
            if (request.getResponseSchemaJson() != null && !request.getResponseSchemaJson().trim().isEmpty()) {
                out.setResponseSchemaJson(request.getResponseSchemaJson().trim());
            }
            if (request.getExtraBody() != null && !request.getExtraBody().isEmpty()) {
                mergeMaps(out.getExtraBody(), request.getExtraBody());
            }
        }

        return out;
    }

    public Map<String, Object> buildOpenAiRequestBody(
            ResolvedParams params,
            List<AiMessage> messages,
            boolean stream,
            List<Map<String, Object>> tools,
            Object toolChoice) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", params.getModelId());
        body.put("messages", serializeMessages(messages));
        body.put("stream", stream);
        if (stream) {
            Map<String, Object> streamOpts = new LinkedHashMap<>();
            streamOpts.put("include_usage", true);
            body.put("stream_options", streamOpts);
        }

        if (params.getMaxOutputTokens() != null && params.getMaxOutputTokens() > 0) {
            body.put("max_tokens", params.getMaxOutputTokens());
        }
        if (params.getTemperature() != null) {
            body.put("temperature", params.getTemperature());
        }
        if (params.getTopP() != null) {
            body.put("top_p", params.getTopP());
        }
        if (params.getFrequencyPenalty() != null) {
            body.put("frequency_penalty", params.getFrequencyPenalty());
        }
        if (params.getPresencePenalty() != null) {
            body.put("presence_penalty", params.getPresencePenalty());
        }

        if (params.isJsonMode()) {
            Map<String, Object> rf = new LinkedHashMap<>();
            rf.put("type", "json_object");
            body.put("response_format", rf);
        }

        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            if (toolChoice != null) {
                body.put("tool_choice", toolChoice);
            }
        }

        applyThinkingFields(body, params);

        if (params.getExtraBody() != null && !params.getExtraBody().isEmpty()) {
            mergeMaps(body, params.getExtraBody());
        }
        return body;
    }

    /**
     * 生成脱敏后的请求体预览（截断长 Base64 图片字符串，不泄露敏感凭据）。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> buildSanitizedPreview(Map<String, Object> requestBody) {
        if (requestBody == null) {
            return Collections.emptyMap();
        }
        try {
            String raw = objectMapper.writeValueAsString(requestBody);
            Map<String, Object> copy = objectMapper.readValue(raw, MAP_TYPE);
            sanitizeRecursive(copy);
            return copy;
        } catch (Exception ex) {
            return Collections.<String, Object>singletonMap("error", "preview unavailable");
        }
    }

    @SuppressWarnings("unchecked")
    private void sanitizeRecursive(Object node) {
        if (node instanceof Map) {
            Map<String, Object> map = (Map<String, Object>) node;
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                Object v = entry.getValue();
                if (v instanceof String) {
                    String s = (String) v;
                    if (s.startsWith("data:image/") && s.length() > 120) {
                        int comma = s.indexOf(',');
                        String prefix = comma > 0 ? s.substring(0, comma + 1) : "data:image/...;base64,";
                        entry.setValue(prefix + "<BASE64_OMITTED len=" + s.length() + ">");
                    }
                } else {
                    sanitizeRecursive(v);
                }
            }
        } else if (node instanceof List) {
            for (Object item : (List<Object>) node) {
                sanitizeRecursive(item);
            }
        }
    }

    private void applyThinkingFields(Map<String, Object> body, ResolvedParams params) {
        String adapter = resolveEffectiveAdapter(params.getThinkingAdapter(), params.getProviderHint());
        if ("NONE".equals(adapter) || "EXTRA_BODY".equals(adapter)) {
            return;
        }
        if ("DEEPSEEK_QWEN".equals(adapter)) {
            body.put("enable_thinking", params.isThinkingEnabled());
            if (params.isThinkingEnabled()
                    && params.getThinkingBudgetTokens() != null
                    && params.getThinkingBudgetTokens() > 0) {
                body.put("thinking_budget", params.getThinkingBudgetTokens());
            }
            return;
        }
        // 默认 OPENAI_REASONING_EFFORT（Magpie OpenAI 兼容端点最通用格式）
        if (params.isThinkingEnabled()) {
            String effort = params.getReasoningEffort();
            if (effort == null || effort.trim().isEmpty() || "none".equalsIgnoreCase(effort.trim())) {
                effort = "medium";
            }
            body.put("reasoning_effort", effort.trim().toLowerCase(Locale.ROOT));
        } else if (params.getReasoningEffort() != null) {
            String effort = params.getReasoningEffort().trim().toLowerCase(Locale.ROOT);
            if ("none".equals(effort) || "low".equals(effort)) {
                body.put("reasoning_effort", effort);
            }
        }
    }

    public String resolveEffectiveAdapter(String adapter, String providerHint) {
        String a = adapter != null ? adapter.trim().toUpperCase(Locale.ROOT) : "AUTO";
        if (!"AUTO".equals(a) && !a.isEmpty()) {
            return a;
        }
        String p = providerHint != null ? providerHint.trim().toLowerCase(Locale.ROOT) : "custom";
        if ("qwen".equals(p) || "deepseek".equals(p) || "glm".equals(p)) {
            return "DEEPSEEK_QWEN";
        }
        return "OPENAI_REASONING_EFFORT";
    }

    private List<Map<String, Object>> serializeMessages(List<AiMessage> messages) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (messages == null) {
            return out;
        }
        for (AiMessage m : messages) {
            if (m == null) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("role", m.getRole() != null ? m.getRole() : "user");
            if (m.getParts() != null && !m.getParts().isEmpty()) {
                List<Map<String, Object>> partsList = new ArrayList<>();
                for (AiContentPart part : m.getParts()) {
                    if (part == null) {
                        continue;
                    }
                    if (AiContentPart.TYPE_TEXT.equalsIgnoreCase(part.getType())) {
                        Map<String, Object> tp = new LinkedHashMap<>();
                        tp.put("type", "text");
                        tp.put("text", part.getText() != null ? part.getText() : "");
                        partsList.add(tp);
                    } else if (AiContentPart.TYPE_IMAGE_BASE64.equalsIgnoreCase(part.getType())
                            || AiContentPart.TYPE_IMAGE_URL.equalsIgnoreCase(part.getType())) {
                        Map<String, Object> imgUrl = new LinkedHashMap<>();
                        imgUrl.put("url", part.toDataUrl());
                        if (part.getDetail() != null && !part.getDetail().trim().isEmpty()) {
                            imgUrl.put("detail", part.getDetail().trim());
                        }
                        Map<String, Object> ip = new LinkedHashMap<>();
                        ip.put("type", "image_url");
                        ip.put("image_url", imgUrl);
                        partsList.add(ip);
                    }
                }
                item.put("content", partsList);
            } else {
                item.put("content", m.getContent() != null ? m.getContent() : "");
            }
            if (m.getToolCallId() != null && !m.getToolCallId().isEmpty()) {
                item.put("tool_call_id", m.getToolCallId());
            }
            if (m.getName() != null && !m.getName().isEmpty()) {
                item.put("name", m.getName());
            }
            if (m.getToolCalls() != null && !m.getToolCalls().isEmpty()) {
                List<Map<String, Object>> tcList = new ArrayList<>();
                for (AiToolCall tc : m.getToolCalls()) {
                    Map<String, Object> tcMap = new LinkedHashMap<>();
                    tcMap.put("id", tc.getId());
                    tcMap.put("type", "function");
                    Map<String, Object> fn = new LinkedHashMap<>();
                    fn.put("name", tc.getName());
                    fn.put("arguments", tc.getArgumentsJson() != null ? tc.getArgumentsJson() : "{}");
                    tcMap.put("function", fn);
                    tcList.add(tcMap);
                }
                item.put("tool_calls", tcList);
            }
            out.add(item);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private void applyOverrideMap(ResolvedParams out, Map<String, Object> ov, String sourceTag) {
        if (ov == null || ov.isEmpty()) {
            return;
        }
        if (ov.get("thinkingEnabled") != null) {
            out.setThinkingEnabled(asBool(ov.get("thinkingEnabled")));
            out.getSources().put("thinkingEnabled", sourceTag);
        }
        if (ov.get("thinkingAdapter") != null && !String.valueOf(ov.get("thinkingAdapter")).trim().isEmpty()) {
            out.setThinkingAdapter(String.valueOf(ov.get("thinkingAdapter")).trim());
            out.getSources().put("thinkingAdapter", sourceTag);
        }
        if (ov.get("reasoningEffort") != null && !String.valueOf(ov.get("reasoningEffort")).trim().isEmpty()) {
            out.setReasoningEffort(String.valueOf(ov.get("reasoningEffort")).trim());
            out.getSources().put("reasoningEffort", sourceTag);
        }
        if (ov.get("thinkingBudgetTokens") != null) {
            Integer v = asInt(ov.get("thinkingBudgetTokens"));
            if (v != null) {
                out.setThinkingBudgetTokens(v);
                out.getSources().put("thinkingBudgetTokens", sourceTag);
            }
        }
        if (ov.get("temperature") != null) {
            Double v = asDouble(ov.get("temperature"));
            if (v != null) {
                out.setTemperature(v);
                out.getSources().put("temperature", sourceTag);
            }
        }
        if (ov.get("topP") != null) {
            Double v = asDouble(ov.get("topP"));
            if (v != null) {
                out.setTopP(v);
                out.getSources().put("topP", sourceTag);
            }
        }
        if (ov.get("maxOutputTokens") != null) {
            Integer v = asInt(ov.get("maxOutputTokens"));
            if (v != null && v > 0) {
                out.setMaxOutputTokens(v);
                out.getSources().put("maxOutputTokens", sourceTag);
            }
        }
        if (ov.get("streamEnabled") != null) {
            out.setStreamEnabled(asBool(ov.get("streamEnabled")));
            out.getSources().put("streamEnabled", sourceTag);
        }
        if (ov.get("jsonMode") != null) {
            out.setJsonMode(asBool(ov.get("jsonMode")));
            out.getSources().put("jsonMode", sourceTag);
        }
        if (ov.get("extraBody") instanceof Map) {
            mergeMaps(out.getExtraBody(), (Map<String, Object>) ov.get("extraBody"));
        }
    }

    public Map<String, Object> parseJsonMap(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> m = objectMapper.readValue(json, MAP_TYPE);
            return m != null ? new LinkedHashMap<>(m) : new LinkedHashMap<String, Object>();
        } catch (Exception ex) {
            return new LinkedHashMap<>();
        }
    }

    @SuppressWarnings("unchecked")
    private void mergeMaps(Map<String, Object> target, Map<String, Object> src) {
        if (src == null || src.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Object> e : src.entrySet()) {
            Object existing = target.get(e.getKey());
            if (existing instanceof Map && e.getValue() instanceof Map) {
                Map<String, Object> nested = new LinkedHashMap<>((Map<String, Object>) existing);
                mergeMaps(nested, (Map<String, Object>) e.getValue());
                target.put(e.getKey(), nested);
            } else {
                target.put(e.getKey(), e.getValue());
            }
        }
    }

    private boolean asBool(Object v) {
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).intValue() != 0;
        String s = String.valueOf(v).trim();
        return "true".equalsIgnoreCase(s) || "1".equals(s);
    }

    private Integer asInt(Object v) {
        if (v instanceof Number) return ((Number) v).intValue();
        try {
            String s = String.valueOf(v).trim();
            return s.isEmpty() ? null : Integer.parseInt(s);
        } catch (Exception ex) {
            return null;
        }
    }

    private Double asDouble(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try {
            String s = String.valueOf(v).trim();
            return s.isEmpty() ? null : Double.parseDouble(s);
        } catch (Exception ex) {
            return null;
        }
    }
}
