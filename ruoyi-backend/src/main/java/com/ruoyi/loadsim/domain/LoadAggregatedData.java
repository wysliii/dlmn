package com.ruoyi.loadsim.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Date;

/**
 * 同一时刻累加总用电负荷表 load_aggregated_data
 */
@TableName("load_aggregated_data")
public class LoadAggregatedData implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dataDate;
    private String sampleMode;
    private String timePoint;
    private Integer hourIndex;
    private BigDecimal totalActivePower;
    private BigDecimal totalReactivePower;
    private Integer sourceTableCount;
    private Integer isCompleteDay;
    private String qualityStatus;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public LocalDate getDataDate() { return dataDate; }
    public void setDataDate(LocalDate dataDate) { this.dataDate = dataDate; }
    public String getSampleMode() { return sampleMode; }
    public void setSampleMode(String sampleMode) { this.sampleMode = sampleMode; }
    public String getTimePoint() { return timePoint; }
    public void setTimePoint(String timePoint) { this.timePoint = timePoint; }
    public Integer getHourIndex() { return hourIndex; }
    public void setHourIndex(Integer hourIndex) { this.hourIndex = hourIndex; }
    public BigDecimal getTotalActivePower() { return totalActivePower; }
    public void setTotalActivePower(BigDecimal totalActivePower) { this.totalActivePower = totalActivePower; }
    public BigDecimal getTotalReactivePower() { return totalReactivePower; }
    public void setTotalReactivePower(BigDecimal totalReactivePower) { this.totalReactivePower = totalReactivePower; }
    public Integer getSourceTableCount() { return sourceTableCount; }
    public void setSourceTableCount(Integer sourceTableCount) { this.sourceTableCount = sourceTableCount; }
    public Integer getIsCompleteDay() { return isCompleteDay; }
    public void setIsCompleteDay(Integer isCompleteDay) { this.isCompleteDay = isCompleteDay; }
    public String getQualityStatus() { return qualityStatus; }
    public void setQualityStatus(String qualityStatus) { this.qualityStatus = qualityStatus; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
}
