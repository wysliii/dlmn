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
import java.util.Date;

/**
 * AI 主网关与全局策略配置实体 ai_gateway_config
 */
@TableName("ai_gateway_config")
public class AiGatewayConfig implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String DEFAULT_CONFIG_KEY = "DEFAULT";

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String configKey = DEFAULT_CONFIG_KEY;
    private Integer enabled = 0;
    private String gatewayName = "Magpie Gateway";
    private String baseUrl = "";
    @JsonIgnore
    private String apiKeyEnc = "";
    private String protocolType = "OPENAI_CHAT";
    @JsonIgnore
    private String customHeadersEnc = "";
    private Integer timeoutSeconds = 60;
    private Integer maxConcurrency = 8;
    private Integer batchMaxConcurrency = 3;
    private Integer skipSslVerify = 0;

    private String defaultTextModel = "";
    private String defaultVisionModel = "";
    private String defaultReasoningModel = "";
    private String defaultFastModel = "";
    private String defaultEmbeddingModel = "";

    private Integer rateLimitPerMin = 20;
    private Integer desensitizeEnabled = 1;
    private String desensitizeRulesJson = "";
    private Integer debugLogSnapshot = 0;
    private Integer logRetentionDays = 30;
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
    public String getConfigKey() { return configKey; }
    public void setConfigKey(String configKey) { this.configKey = configKey; }
    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }
    public String getGatewayName() { return gatewayName; }
    public void setGatewayName(String gatewayName) { this.gatewayName = gatewayName; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getApiKeyEnc() { return apiKeyEnc; }
    public void setApiKeyEnc(String apiKeyEnc) { this.apiKeyEnc = apiKeyEnc; }
    public String getProtocolType() { return protocolType; }
    public void setProtocolType(String protocolType) { this.protocolType = protocolType; }
    public String getCustomHeadersEnc() { return customHeadersEnc; }
    public void setCustomHeadersEnc(String customHeadersEnc) { this.customHeadersEnc = customHeadersEnc; }
    public Integer getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(Integer timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
    public Integer getMaxConcurrency() { return maxConcurrency; }
    public void setMaxConcurrency(Integer maxConcurrency) { this.maxConcurrency = maxConcurrency; }
    public Integer getBatchMaxConcurrency() { return batchMaxConcurrency; }
    public void setBatchMaxConcurrency(Integer batchMaxConcurrency) { this.batchMaxConcurrency = batchMaxConcurrency; }
    public Integer getSkipSslVerify() { return skipSslVerify; }
    public void setSkipSslVerify(Integer skipSslVerify) { this.skipSslVerify = skipSslVerify; }
    public String getDefaultTextModel() { return defaultTextModel; }
    public void setDefaultTextModel(String defaultTextModel) { this.defaultTextModel = defaultTextModel; }
    public String getDefaultVisionModel() { return defaultVisionModel; }
    public void setDefaultVisionModel(String defaultVisionModel) { this.defaultVisionModel = defaultVisionModel; }
    public String getDefaultReasoningModel() { return defaultReasoningModel; }
    public void setDefaultReasoningModel(String defaultReasoningModel) { this.defaultReasoningModel = defaultReasoningModel; }
    public String getDefaultFastModel() { return defaultFastModel; }
    public void setDefaultFastModel(String defaultFastModel) { this.defaultFastModel = defaultFastModel; }
    public String getDefaultEmbeddingModel() { return defaultEmbeddingModel; }
    public void setDefaultEmbeddingModel(String defaultEmbeddingModel) { this.defaultEmbeddingModel = defaultEmbeddingModel; }
    public Integer getRateLimitPerMin() { return rateLimitPerMin; }
    public void setRateLimitPerMin(Integer rateLimitPerMin) { this.rateLimitPerMin = rateLimitPerMin; }
    public Integer getDesensitizeEnabled() { return desensitizeEnabled; }
    public void setDesensitizeEnabled(Integer desensitizeEnabled) { this.desensitizeEnabled = desensitizeEnabled; }
    public String getDesensitizeRulesJson() { return desensitizeRulesJson; }
    public void setDesensitizeRulesJson(String desensitizeRulesJson) { this.desensitizeRulesJson = desensitizeRulesJson; }
    public Integer getDebugLogSnapshot() { return debugLogSnapshot; }
    public void setDebugLogSnapshot(Integer debugLogSnapshot) { this.debugLogSnapshot = debugLogSnapshot; }
    public Integer getLogRetentionDays() { return logRetentionDays; }
    public void setLogRetentionDays(Integer logRetentionDays) { this.logRetentionDays = logRetentionDays; }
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
