package com.ruoyi.ai.api;

import java.io.Serializable;

/**
 * Token 计量信息
 */
public class AiUsage implements Serializable {
    private static final long serialVersionUID = 1L;

    private int promptTokens;
    private int completionTokens;
    private int reasoningTokens;
    private int totalTokens;
    private boolean usageUnknown = true;

    public int getPromptTokens() { return promptTokens; }
    public void setPromptTokens(int promptTokens) { this.promptTokens = Math.max(0, promptTokens); }
    public int getCompletionTokens() { return completionTokens; }
    public void setCompletionTokens(int completionTokens) { this.completionTokens = Math.max(0, completionTokens); }
    public int getReasoningTokens() { return reasoningTokens; }
    public void setReasoningTokens(int reasoningTokens) { this.reasoningTokens = Math.max(0, reasoningTokens); }
    public int getTotalTokens() { return totalTokens; }
    public void setTotalTokens(int totalTokens) { this.totalTokens = Math.max(0, totalTokens); }
    public boolean isUsageUnknown() { return usageUnknown; }
    public void setUsageUnknown(boolean usageUnknown) { this.usageUnknown = usageUnknown; }
}
