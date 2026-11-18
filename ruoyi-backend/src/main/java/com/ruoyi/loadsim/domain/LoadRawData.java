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
 * 原始24小时电力负荷采样明细表 load_raw_data
 * 对应表头: 数据日期,采样方式,时间,总有功功率(W),总无功功率(W)
 */
@TableName("load_raw_data")
public class LoadRawData implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private Long batchId;
    private String meterCode;
    private String sourceFile;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dataDate;
    private String sampleMode;
    private String timePoint;
    private Integer hourIndex;
    private BigDecimal activePower;
    private BigDecimal reactivePower;
    private Integer sampleCount;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /** 删除标志（0代表存在 2代表删除） */
    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public String getMeterCode() { return meterCode; }
    public void setMeterCode(String meterCode) { this.meterCode = meterCode; }
    public String getSourceFile() { return sourceFile; }
    public void setSourceFile(String sourceFile) { this.sourceFile = sourceFile; }
    public LocalDate getDataDate() { return dataDate; }
    public void setDataDate(LocalDate dataDate) { this.dataDate = dataDate; }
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
    public Integer getSampleCount() { return sampleCount; }
    public void setSampleCount(Integer sampleCount) { this.sampleCount = sampleCount; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
}
