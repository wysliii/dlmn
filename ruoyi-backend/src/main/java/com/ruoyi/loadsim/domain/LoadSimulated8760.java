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

/**
 * 8760小时全年电力负荷总表 load_simulated_8760
 */
@TableName("load_simulated_8760")
public class LoadSimulated8760 implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private Long simTaskId;
    private Integer simYear;
    private Integer hourOfYear;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dataDate;
    private Integer monthNum;
    private String dayType;
    private String sampleMode;
    private String timePoint;
    private Integer hourIndex;
    private BigDecimal activePower;
    private BigDecimal reactivePower;
    private String dataSourceType;
    private String refDates;
    private String algorithmUsed;

    /** 删除标志（0代表存在 2代表删除） */
    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getSimTaskId() { return simTaskId; }
    public void setSimTaskId(Long simTaskId) { this.simTaskId = simTaskId; }
    public Integer getSimYear() { return simYear; }
    public void setSimYear(Integer simYear) { this.simYear = simYear; }
    public Integer getHourOfYear() { return hourOfYear; }
    public void setHourOfYear(Integer hourOfYear) { this.hourOfYear = hourOfYear; }
    public LocalDate getDataDate() { return dataDate; }
    public void setDataDate(LocalDate dataDate) { this.dataDate = dataDate; }
    public Integer getMonthNum() { return monthNum; }
    public void setMonthNum(Integer monthNum) { this.monthNum = monthNum; }
    public String getDayType() { return dayType; }
    public void setDayType(String dayType) { this.dayType = dayType; }
    public String getSampleMode() { return sampleMode; }
    public void setSampleMode(String sampleMode) { this.sampleMode = sampleMode; }
    public String getTimePoint() { return timePoint; }
    public void setTimePoint(String timePoint) { this.timePoint = timePoint; }
    public Integer getHourIndex() { return hourIndex; }
    public void setHourIndex(Integer hourIndex) { this.hourIndex = hourIndex; }
    public BigDecimal getActivePower() { return activePower; }
    public void setActivePower(BigDecimal activePower) { this.activePower = activePower; }
    public BigDecimal getReactivePower() { return reactivePower; }
    public void setReactivePower(BigDecimal reactivePower) { this.reactivePower = reactivePower; }
    public String getDataSourceType() { return dataSourceType; }
    public void setDataSourceType(String dataSourceType) { this.dataSourceType = dataSourceType; }
    public String getRefDates() { return refDates; }
    public void setRefDates(String refDates) { this.refDates = refDates; }
    public String getAlgorithmUsed() { return algorithmUsed; }
    public void setAlgorithmUsed(String algorithmUsed) { this.algorithmUsed = algorithmUsed; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
}
