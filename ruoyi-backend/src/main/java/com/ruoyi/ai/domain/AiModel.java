package com.ruoyi.ai.domain;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;

/**
 * AI 模型目录与能力配置实体 ai_model
 */
@TableName("ai_model")
public class AiModel implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String modelId = "";
    private String displayName = "";
    private String providerHint = "custom";
    private String source = "SYNCED";
    private String syncStatus = "ACTIVE";
    private Integer enabled = 1;
    private Integer sortOrder = 100;

    private String modelType = "CHAT";
    private String capabilitiesJson = "[\"TEXT\"]";
    private Integer capabilityLocked = 0;
    private String protocolType = "INHERIT";
    private String customEndpointPath = "";

    private Integer contextWindow = 128000;
    private Integer maxOutputTokens = 4096;
    private Integer thinkingEnabled = 0;
    private String thinkingAdapter = "AUTO";
    private String reasoningEffort = "medium";
    private Integer thinkingBudgetTokens;
    private BigDecimal temperature = new BigDecimal("0.30");
    private BigDecimal topP;
    private BigDecimal frequencyPenalty;
    private BigDecimal presencePenalty;
    private Integer streamEnabled = 1;
    private String extraBodyJson = "";
    @JsonIgnore
    private String customHeadersEnc = "";

    private String lastTestStatus = "";
    private Integer lastTestTtftMs;
    private Integer lastTestLatencyMs;
    private Date lastTestTime;
    private String lastTestMessage = "";
    private String lastProbeJson = "";

    private String remark = "";
    private String updateBy = "";
    private Date updateTime;

    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonIgnore
    private Long delToken = 0L;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getProviderHint() { return providerHint; }
    public void setProviderHint(String providerHint) { this.providerHint = providerHint; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getSyncStatus() { return syncStatus; }
    public void setSyncStatus(String syncStatus) { this.syncStatus = syncStatus; }
    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public String getModelType() { return modelType; }
    public void setModelType(String modelType) { this.modelType = modelType; }
    public String getCapabilitiesJson() { return capabilitiesJson; }
    public void setCapabilitiesJson(String capabilitiesJson) { this.capabilitiesJson = capabilitiesJson; }
    public Integer getCapabilityLocked() { return capabilityLocked; }
    public void setCapabilityLocked(Integer capabilityLocked) { this.capabilityLocked = capabilityLocked; }
    public String getProtocolType() { return protocolType; }
    public void setProtocolType(String protocolType) { this.protocolType = protocolType; }
    public String getCustomEndpointPath() { return customEndpointPath; }
    public void setCustomEndpointPath(String customEndpointPath) { this.customEndpointPath = customEndpointPath; }
    public Integer getContextWindow() { return contextWindow; }
    public void setContextWindow(Integer contextWindow) { this.contextWindow = contextWindow; }
    public Integer getMaxOutputTokens() { return maxOutputTokens; }
    public void setMaxOutputTokens(Integer maxOutputTokens) { this.maxOutputTokens = maxOutputTokens; }
    public Integer getThinkingEnabled() { return thinkingEnabled; }
    public void setThinkingEnabled(Integer thinkingEnabled) { this.thinkingEnabled = thinkingEnabled; }
    public String getThinkingAdapter() { return thinkingAdapter; }
    public void setThinkingAdapter(String thinkingAdapter) { this.thinkingAdapter = thinkingAdapter; }
    public String getReasoningEffort() { return reasoningEffort; }
    public void setReasoningEffort(String reasoningEffort) { this.reasoningEffort = reasoningEffort; }
    public Integer getThinkingBudgetTokens() { return thinkingBudgetTokens; }
    public void setThinkingBudgetTokens(Integer thinkingBudgetTokens) { this.thinkingBudgetTokens = thinkingBudgetTokens; }
    public BigDecimal getTemperature() { return temperature; }
    public void setTemperature(BigDecimal temperature) { this.temperature = temperature; }
    public BigDecimal getTopP() { return topP; }
    public void setTopP(BigDecimal topP) { this.topP = topP; }
    public BigDecimal getFrequencyPenalty() { return frequencyPenalty; }
    public void setFrequencyPenalty(BigDecimal frequencyPenalty) { this.frequencyPenalty = frequencyPenalty; }
    public BigDecimal getPresencePenalty() { return presencePenalty; }
    public void setPresencePenalty(BigDecimal presencePenalty) { this.presencePenalty = presencePenalty; }
    public Integer getStreamEnabled() { return streamEnabled; }
    public void setStreamEnabled(Integer streamEnabled) { this.streamEnabled = streamEnabled; }
    public String getExtraBodyJson() { return extraBodyJson; }
    public void setExtraBodyJson(String extraBodyJson) { this.extraBodyJson = extraBodyJson; }
    public String getCustomHeadersEnc() { return customHeadersEnc; }
    public void setCustomHeadersEnc(String customHeadersEnc) { this.customHeadersEnc = customHeadersEnc; }
    public String getLastTestStatus() { return lastTestStatus; }
    public void setLastTestStatus(String lastTestStatus) { this.lastTestStatus = lastTestStatus; }
    public Integer getLastTestTtftMs() { return lastTestTtftMs; }
    public void setLastTestTtftMs(Integer lastTestTtftMs) { this.lastTestTtftMs = lastTestTtftMs; }
    public Integer getLastTestLatencyMs() { return lastTestLatencyMs; }
    public void setLastTestLatencyMs(Integer lastTestLatencyMs) { this.lastTestLatencyMs = lastTestLatencyMs; }
    public Date getLastTestTime() { return lastTestTime; }
    public void setLastTestTime(Date lastTestTime) { this.lastTestTime = lastTestTime; }
    public String getLastTestMessage() { return lastTestMessage; }
    public void setLastTestMessage(String lastTestMessage) { this.lastTestMessage = lastTestMessage; }
    public String getLastProbeJson() { return lastProbeJson; }
    public void setLastProbeJson(String lastProbeJson) { this.lastProbeJson = lastProbeJson; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public String getUpdateBy() { return updateBy; }
    public void setUpdateBy(String updateBy) { this.updateBy = updateBy; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public Long getDelToken() { return delToken; }
    public void setDelToken(Long delToken) { this.delToken = delToken; }
}
