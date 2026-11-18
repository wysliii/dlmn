package com.ruoyi.loadsim.domain;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Date;

/**
 * 负荷数据质量异常记录表 load_quality_issue
 */
@TableName("load_quality_issue")
public class LoadQualityIssue implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "issue_id", type = IdType.AUTO)
    private Long issueId;
    private Long projectId;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dataDate;
    private String ruleCode;
    private String severity;
    private String status;
    private String summary;
    private BigDecimal dayAvgPower;
    private BigDecimal nightAvgPower;
    private BigDecimal dailyEnergy;
    private String handleAction;
    private String handleBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date handleTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /** 删除标志（0代表存在 2代表删除） */
    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    public Long getIssueId() { return issueId; }
    public void setIssueId(Long issueId) { this.issueId = issueId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public LocalDate getDataDate() { return dataDate; }
    public void setDataDate(LocalDate dataDate) { this.dataDate = dataDate; }
    public String getRuleCode() { return ruleCode; }
    public void setRuleCode(String ruleCode) { this.ruleCode = ruleCode; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public BigDecimal getDayAvgPower() { return dayAvgPower; }
    public void setDayAvgPower(BigDecimal dayAvgPower) { this.dayAvgPower = dayAvgPower; }
    public BigDecimal getNightAvgPower() { return nightAvgPower; }
    public void setNightAvgPower(BigDecimal nightAvgPower) { this.nightAvgPower = nightAvgPower; }
    public BigDecimal getDailyEnergy() { return dailyEnergy; }
    public void setDailyEnergy(BigDecimal dailyEnergy) { this.dailyEnergy = dailyEnergy; }
    public String getHandleAction() { return handleAction; }
    public void setHandleAction(String handleAction) { this.handleAction = handleAction; }
    public String getHandleBy() { return handleBy; }
    public void setHandleBy(String handleBy) { this.handleBy = handleBy; }
    public Date getHandleTime() { return handleTime; }
    public void setHandleTime(Date handleTime) { this.handleTime = handleTime; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
}
