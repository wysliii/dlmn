package com.ruoyi.loadsim.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Date;

/**
 * 工作日/非工作日历配置表 sys_load_calendar
 */
@TableName("sys_load_calendar")
public class SysLoadCalendar implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /** 所属项目ID: 0 表示全局法定节假日基线, >0 表示项目级日历覆盖(如学校寒暑假/工业调休) */
    private Long projectId = 0L;
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate calDate;
    private Integer calYear;
    private Integer calMonth;
    private Integer dayOfWeek;
    private String dayType;
    private String holidayName;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public LocalDate getCalDate() { return calDate; }
    public void setCalDate(LocalDate calDate) { this.calDate = calDate; }
    public Integer getCalYear() { return calYear; }
    public void setCalYear(Integer calYear) { this.calYear = calYear; }
    public Integer getCalMonth() { return calMonth; }
    public void setCalMonth(Integer calMonth) { this.calMonth = calMonth; }
    public Integer getDayOfWeek() { return dayOfWeek; }
    public void setDayOfWeek(Integer dayOfWeek) { this.dayOfWeek = dayOfWeek; }
    public String getDayType() { return dayType; }
    public void setDayType(String dayType) { this.dayType = dayType; }
    public String getHolidayName() { return holidayName; }
    public void setHolidayName(String holidayName) { this.holidayName = holidayName; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
}
