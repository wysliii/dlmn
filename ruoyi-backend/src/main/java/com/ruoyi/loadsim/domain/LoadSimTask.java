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
import java.util.Date;

/**
 * 8760小时模拟任务主表 load_sim_task
 */
@TableName("load_sim_task")
public class LoadSimTask implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "task_id", type = IdType.AUTO)
    private Long taskId;
    private Long projectId;
    private String taskName;
    private Integer simYear;
    private String algorithmCode;
    private Integer neighborK;
    private BigDecimal arRho;
    private BigDecimal noiseSigma;
    private Integer knownDaysCount;
    private Integer simulatedDaysCount;
    private Integer totalHours;
    private BigDecimal totalActiveEnergy;
    private BigDecimal peakActivePower;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /** 删除标志（0代表存在 2代表删除） */
    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public String getTaskName() { return taskName; }
    public void setTaskName(String taskName) { this.taskName = taskName; }
    public Integer getSimYear() { return simYear; }
    public void setSimYear(Integer simYear) { this.simYear = simYear; }
    public String getAlgorithmCode() { return algorithmCode; }
    public void setAlgorithmCode(String algorithmCode) { this.algorithmCode = algorithmCode; }
    public Integer getNeighborK() { return neighborK; }
    public void setNeighborK(Integer neighborK) { this.neighborK = neighborK; }
    public BigDecimal getArRho() { return arRho; }
    public void setArRho(BigDecimal arRho) { this.arRho = arRho; }
    public BigDecimal getNoiseSigma() { return noiseSigma; }
    public void setNoiseSigma(BigDecimal noiseSigma) { this.noiseSigma = noiseSigma; }
    public Integer getKnownDaysCount() { return knownDaysCount; }
    public void setKnownDaysCount(Integer knownDaysCount) { this.knownDaysCount = knownDaysCount; }
    public Integer getSimulatedDaysCount() { return simulatedDaysCount; }
    public void setSimulatedDaysCount(Integer simulatedDaysCount) { this.simulatedDaysCount = simulatedDaysCount; }
    public Integer getTotalHours() { return totalHours; }
    public void setTotalHours(Integer totalHours) { this.totalHours = totalHours; }
    public BigDecimal getTotalActiveEnergy() { return totalActiveEnergy; }
    public void setTotalActiveEnergy(BigDecimal totalActiveEnergy) { this.totalActiveEnergy = totalActiveEnergy; }
    public BigDecimal getPeakActivePower() { return peakActivePower; }
    public void setPeakActivePower(BigDecimal peakActivePower) { this.peakActivePower = peakActivePower; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
}
