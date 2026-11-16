package com.ruoyi.loadsim.domain;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.List;

/**
 * 手动输入单日数据 DTO (date, hourlyValues)
 */
public class ManualDayDataDto implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long projectId;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate date;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dataDate;

    /**
     * 24 小时负荷值列表 (顺序对应 00:00 ~ 23:00)
     */
    private List<Double> hourlyValues;

    private String remark;

    public ManualDayDataDto() {
    }

    public ManualDayDataDto(LocalDate date, List<Double> hourlyValues) {
        this.date = date;
        this.dataDate = date;
        this.hourlyValues = hourlyValues;
    }

    public ManualDayDataDto(Long projectId, LocalDate date, List<Double> hourlyValues) {
        this.projectId = projectId;
        this.date = date;
        this.dataDate = date;
        this.hourlyValues = hourlyValues;
    }

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public LocalDate getDate() {
        return date != null ? date : dataDate;
    }

    public void setDate(LocalDate date) {
        this.date = date;
        if (this.dataDate == null) {
            this.dataDate = date;
        }
    }

    public LocalDate getDataDate() {
        return dataDate != null ? dataDate : date;
    }

    public void setDataDate(LocalDate dataDate) {
        this.dataDate = dataDate;
        if (this.date == null) {
            this.date = dataDate;
        }
    }

    public List<Double> getHourlyValues() {
        return hourlyValues;
    }

    public void setHourlyValues(List<Double> hourlyValues) {
        this.hourlyValues = hourlyValues;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }
}
