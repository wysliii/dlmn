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
 * AI 业务场景与两段式 Prompt 配置实体 ai_scene
 */
@TableName("ai_scene")
public class AiScene implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String sceneCode = "";
    private String sceneName = "";
    private String sceneGroup = "P0";
    private String sceneMode = "TEXT";
    private Integer implemented = 0;
    private String requiredCapability = "TEXT";
    private Integer enabled = 0;

    private String modelId = "";
    private String fallbackModelId = "";
    private String overrideParamsJson = "";

    private String promptInstruction = "";
    private String defaultPromptInstruction = "";
    private String outputSchemaPrompt = "";
    private String outputSchemaJson = "";
    private Integer promptVersion = 1;
    private String promptHistoryJson = "[]";

    private Integer desensitizeEnabled;
    private String description = "";
    private Integer sortOrder = 100;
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
    public String getSceneCode() { return sceneCode; }
    public void setSceneCode(String sceneCode) { this.sceneCode = sceneCode; }
    public String getSceneName() { return sceneName; }
    public void setSceneName(String sceneName) { this.sceneName = sceneName; }
    public String getSceneGroup() { return sceneGroup; }
    public void setSceneGroup(String sceneGroup) { this.sceneGroup = sceneGroup; }
    public String getSceneMode() { return sceneMode; }
    public void setSceneMode(String sceneMode) { this.sceneMode = sceneMode; }
    public Integer getImplemented() { return implemented; }
    public void setImplemented(Integer implemented) { this.implemented = implemented; }
    public String getRequiredCapability() { return requiredCapability; }
    public void setRequiredCapability(String requiredCapability) { this.requiredCapability = requiredCapability; }
    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }
    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }
    public String getFallbackModelId() { return fallbackModelId; }
    public void setFallbackModelId(String fallbackModelId) { this.fallbackModelId = fallbackModelId; }
    public String getOverrideParamsJson() { return overrideParamsJson; }
    public void setOverrideParamsJson(String overrideParamsJson) { this.overrideParamsJson = overrideParamsJson; }
    public String getPromptInstruction() { return promptInstruction; }
    public void setPromptInstruction(String promptInstruction) { this.promptInstruction = promptInstruction; }
    public String getDefaultPromptInstruction() { return defaultPromptInstruction; }
    public void setDefaultPromptInstruction(String defaultPromptInstruction) { this.defaultPromptInstruction = defaultPromptInstruction; }
    public String getOutputSchemaPrompt() { return outputSchemaPrompt; }
    public void setOutputSchemaPrompt(String outputSchemaPrompt) { this.outputSchemaPrompt = outputSchemaPrompt; }
    public String getOutputSchemaJson() { return outputSchemaJson; }
    public void setOutputSchemaJson(String outputSchemaJson) { this.outputSchemaJson = outputSchemaJson; }
    public Integer getPromptVersion() { return promptVersion; }
    public void setPromptVersion(Integer promptVersion) { this.promptVersion = promptVersion; }
    public String getPromptHistoryJson() { return promptHistoryJson; }
    public void setPromptHistoryJson(String promptHistoryJson) { this.promptHistoryJson = promptHistoryJson; }
    public Integer getDesensitizeEnabled() { return desensitizeEnabled; }
    public void setDesensitizeEnabled(Integer desensitizeEnabled) { this.desensitizeEnabled = desensitizeEnabled; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public String getUpdateBy() { return updateBy; }
    public void setUpdateBy(String updateBy) { this.updateBy = updateBy; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public Long getDelToken() { return delToken; }
    public void setDelToken(Long delToken) { this.delToken = delToken; }
}
