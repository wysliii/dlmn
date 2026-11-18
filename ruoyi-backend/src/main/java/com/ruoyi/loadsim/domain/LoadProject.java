package com.ruoyi.loadsim.domain;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.util.Date;

/**
 * 电力负荷模拟项目主表 load_project
 */
@TableName("load_project")
public class LoadProject implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "project_id", type = IdType.AUTO)
    private Long projectId;
    private String projectCode;
    private String projectName;
    private String regionName;
    private String voltageLevel;
    private Integer defaultYear;
    /** 场景类型: GENERAL / OFFICE / SCHOOL / HOSPITAL_24H / NORTH_HEATING */
    private String sceneType;
    private String remark;
    private String createBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /** 删除标志（0代表存在 2代表删除） */
    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    /** 逻辑删除唯一防冲突令牌（0=有效，>0=已删除主键ID） */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonIgnore
    private Long delToken = 0L;

    /** 扩展统计字段：该项目下已上传批次数量 */
    @TableField(exist = false)
    private Long batchCount;
    /** 扩展统计字段：该项目下已累加实测天数 */
    @TableField(exist = false)
    private Long aggregatedDayCount;
    /** 扩展统计字段：该项目下已生成模拟任务数量 */
    @TableField(exist = false)
    private Long simTaskCount;

    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public String getProjectCode() { return projectCode; }
    public void setProjectCode(String projectCode) { this.projectCode = projectCode; }
    public String getProjectName() { return projectName; }
    public void setProjectName(String projectName) { this.projectName = projectName; }
    public String getRegionName() { return regionName; }
    public void setRegionName(String regionName) { this.regionName = regionName; }
    public String getVoltageLevel() { return voltageLevel; }
    public void setVoltageLevel(String voltageLevel) { this.voltageLevel = voltageLevel; }
    public Integer getDefaultYear() { return defaultYear; }
    public void setDefaultYear(Integer defaultYear) { this.defaultYear = defaultYear; }
    public String getSceneType() { return sceneType; }
    public void setSceneType(String sceneType) { this.sceneType = sceneType; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public Long getDelToken() { return delToken; }
    public void setDelToken(Long delToken) { this.delToken = delToken; }
    public Long getBatchCount() { return batchCount; }
    public void setBatchCount(Long batchCount) { this.batchCount = batchCount; }
    public Long getAggregatedDayCount() { return aggregatedDayCount; }
    public void setAggregatedDayCount(Long aggregatedDayCount) { this.aggregatedDayCount = aggregatedDayCount; }
    public Long getSimTaskCount() { return simTaskCount; }
    public void setSimTaskCount(Long simTaskCount) { this.simTaskCount = simTaskCount; }
}
