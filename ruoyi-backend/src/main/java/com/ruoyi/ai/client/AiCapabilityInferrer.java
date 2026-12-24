package com.ruoyi.ai.client;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 基于模型 ID 与 owned_by 的初始能力推断器（作为同步初值，后续探针实测可自动更新未锁定模型，手工编辑最高优先）。
 */
@Component
public class AiCapabilityInferrer {

    public static class InferenceResult {
        private String providerHint;
        private String modelType;
        private List<String> capabilities;
        private int contextWindow;
        private int maxOutputTokens;
        private boolean thinkingEnabled;
        private String thinkingAdapter;

        public String getProviderHint() { return providerHint; }
        public void setProviderHint(String providerHint) { this.providerHint = providerHint; }
        public String getModelType() { return modelType; }
        public void setModelType(String modelType) { this.modelType = modelType; }
        public List<String> getCapabilities() { return capabilities; }
        public void setCapabilities(List<String> capabilities) { this.capabilities = capabilities; }
        public int getContextWindow() { return contextWindow; }
        public void setContextWindow(int contextWindow) { this.contextWindow = contextWindow; }
        public int getMaxOutputTokens() { return maxOutputTokens; }
        public void setMaxOutputTokens(int maxOutputTokens) { this.maxOutputTokens = maxOutputTokens; }
        public boolean isThinkingEnabled() { return thinkingEnabled; }
        public void setThinkingEnabled(boolean thinkingEnabled) { this.thinkingEnabled = thinkingEnabled; }
        public String getThinkingAdapter() { return thinkingAdapter; }
        public void setThinkingAdapter(String thinkingAdapter) { this.thinkingAdapter = thinkingAdapter; }
    }

    public InferenceResult infer(String modelId, String ownedBy) {
        String id = modelId != null ? modelId.trim().toLowerCase(Locale.ROOT) : "";
        String owner = ownedBy != null ? ownedBy.trim().toLowerCase(Locale.ROOT) : "";
        String combined = id + " " + owner;

        InferenceResult r = new InferenceResult();
        String provider = detectProvider(combined);
        r.setProviderHint(provider);

        Set<String> caps = new LinkedHashSet<>();

        // 1. 重排模型
        if (containsAny(id, "rerank", "bge-reranker", "gte-rerank")) {
            caps.add("RERANK");
            r.setModelType("RERANK");
            r.setCapabilities(new ArrayList<String>(caps));
            r.setContextWindow(8192);
            r.setMaxOutputTokens(1024);
            r.setThinkingEnabled(false);
            r.setThinkingAdapter("NONE");
            return r;
        }

        // 2. 向量 Embedding 模型
        if (containsAny(id, "embed", "bge-", "m3e", "text-embedding", "e5-", "nomic-embed")) {
            caps.add("EMBEDDING");
            r.setModelType("EMBEDDING");
            r.setCapabilities(new ArrayList<String>(caps));
            r.setContextWindow(8192);
            r.setMaxOutputTokens(1024);
            r.setThinkingEnabled(false);
            r.setThinkingAdapter("NONE");
            return r;
        }

        // 3. 对话/多模态/深度思考模型
        caps.add("TEXT");
        caps.add("JSON_MODE");

        boolean supportsVision = containsAny(id,
                "gpt-4o", "gpt-4.1", "gpt-4.5", "gpt-5", "gpt-4-vision", "o3", "o4",
                "claude-3", "claude-4", "claude-sonnet", "claude-opus", "claude-haiku",
                "gemini", "qwen-vl", "qwen2-vl", "qwen2.5-vl", "qwen3-vl", "qvq",
                "glm-4v", "glm-4.5v", "glm-4.6v", "vision", "-vl", "vl-", "kimi-vl", "doubao-vision", "pixtral", "llava");
        if (supportsVision) {
            caps.add("VISION");
        }

        boolean supportsReasoning = containsAny(id,
                "deepseek-r1", "deepseek-reasoner", "qwq", "qvq", "qwen3", "thinking", "reasoner",
                "o1", "o3", "o4", "gpt-5", "claude-3-7", "claude-3.7", "claude-4", "claude-opus-4", "claude-sonnet-4",
                "gemini-2.5", "gemini-3", "glm-z1", "glm-4.5", "kimi-k2-thinking");
        if (supportsReasoning) {
            caps.add("REASONING");
        }

        boolean supportsTools = !containsAny(id, "deepseek-r1-distill")
                && containsAny(combined, "gpt", "o3", "o4", "claude", "gemini", "deepseek", "qwen", "glm", "kimi", "moonshot", "doubao", "mistral");
        if (supportsTools) {
            caps.add("TOOL_CALL");
        }

        if (supportsReasoning && !supportsVision) {
            r.setModelType("REASONING");
        } else if (supportsVision) {
            r.setModelType("VISION");
        } else {
            r.setModelType("CHAT");
        }

        r.setCapabilities(new ArrayList<String>(caps));
        r.setThinkingEnabled(containsAny(id, "deepseek-r1", "deepseek-reasoner", "qwq", "thinking", "reasoner", "o1", "o3", "o4"));
        r.setThinkingAdapter(detectThinkingAdapter(provider, supportsReasoning));
        r.setContextWindow(detectContextWindow(id, provider));
        r.setMaxOutputTokens(supportsReasoning ? 8192 : 4096);
        return r;
    }

    private String detectProvider(String combined) {
        if (containsAny(combined, "claude", "anthropic")) {
            return "anthropic";
        }
        if (containsAny(combined, "gemini", "google", "gemma")) {
            return "google";
        }
        if (containsAny(combined, "deepseek")) {
            return "deepseek";
        }
        if (containsAny(combined, "qwen", "qwq", "qvq", "dashscope", "alibaba")) {
            return "qwen";
        }
        if (containsAny(combined, "glm", "zhipu", "chatglm")) {
            return "glm";
        }
        if (containsAny(combined, "kimi", "moonshot")) {
            return "kimi";
        }
        if (containsAny(combined, "gpt", "openai", "o1-", "o3-", "o4-", "text-embedding")) {
            return "openai";
        }
        if (containsAny(combined, "ollama", "vllm", "local", "llama")) {
            return "local";
        }
        return "custom";
    }

    private String detectThinkingAdapter(String provider, boolean supportsReasoning) {
        if (!supportsReasoning) {
            return "AUTO";
        }
        if ("qwen".equals(provider) || "deepseek".equals(provider) || "glm".equals(provider)) {
            return "DEEPSEEK_QWEN";
        }
        return "OPENAI_REASONING_EFFORT";
    }

    private int detectContextWindow(String id, String provider) {
        if ("google".equals(provider) || id.contains("gemini")) {
            return 1000000;
        }
        if ("anthropic".equals(provider) || id.contains("claude")) {
            return 200000;
        }
        if (id.contains("gpt-5") || id.contains("gpt-4.1")) {
            return 400000;
        }
        if (id.contains("deepseek") || id.contains("qwen") || id.contains("glm") || id.contains("kimi") || id.contains("gpt-4o")) {
            return 128000;
        }
        return 64000;
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) {
                return true;
            }
        }
        return false;
    }
}
