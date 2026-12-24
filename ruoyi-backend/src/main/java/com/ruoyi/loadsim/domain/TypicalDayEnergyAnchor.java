package com.ruoyi.loadsim.domain;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 典型日单日总用电量校准锚点（具体日期 + 单日总用电量 kWh）。
 * <p>
 * 适用于从供电局/网上国网调取「分月总电量 + 若干具体日期的单日用电量」的场景：
 * - 系统自动根据 dataDate 所属年份的项目工作日历识别其月份与日类型（WORKDAY/NON_WORKDAY/VACATION）；
 * - 若 dataDate 落在模拟年份内，可精确锁定该日总电量；
 * - 若 representMonthDayType 为 true（默认），同时作为同月同日类型的典型代表，并参与推导项目真实日类型电量比例。
 */
public class TypicalDayEnergyAnchor implements Serializable {

    private static final long serialVersionUID = 1L;

    private static final DateTimeFormatter FLEX_DASH = DateTimeFormatter.ofPattern("yyyy-M-d");
    private static final DateTimeFormatter FLEX_SLASH = DateTimeFormatter.ofPattern("yyyy/M/d");

    /** 具体日期，标准格式 yyyy-MM-dd（如 2026-07-24 或 2025-07-24） */
    private String dataDate;

    /** 单日总用电量 (kWh)，必须 > 0 */
    private Double dailyEnergyKwh;

    /** 可选：手工覆写日类型（WORKDAY / NON_WORKDAY / VACATION）；为空时自动按所属年份项目日历识别 */
    private String dayType;

    /** 是否同时代表同月同日类型（默认 true）；为 false 时仅锁定该具体日期本身 */
    private Boolean representMonthDayType = Boolean.TRUE;

    /** 备注说明（如：夏季高温典型工作日 / 周末低谷 / 寒假值班） */
    private String remark;

    public TypicalDayEnergyAnchor() {
    }

    public TypicalDayEnergyAnchor(String dataDate, Double dailyEnergyKwh) {
        this.dataDate = dataDate;
        this.dailyEnergyKwh = dailyEnergyKwh;
    }

    public TypicalDayEnergyAnchor(String dataDate, Double dailyEnergyKwh, String dayType, Boolean representMonthDayType, String remark) {
        this.dataDate = dataDate;
        this.dailyEnergyKwh = dailyEnergyKwh;
        this.dayType = dayType;
        this.representMonthDayType = representMonthDayType != null ? representMonthDayType : Boolean.TRUE;
        this.remark = remark;
    }

    public static LocalDate parseDateString(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        s = s.replace('.', '-');
        if (s.length() >= 10 && s.charAt(4) == '-' && s.charAt(7) == '-') {
            try {
                return LocalDate.parse(s.substring(0, 10));
            } catch (DateTimeParseException ignored) {
            }
        }
        try {
            return LocalDate.parse(s, FLEX_DASH);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDate.parse(s, FLEX_SLASH);
        } catch (DateTimeParseException ignored) {
        }
        return null;
    }

    public static String normalizeDayType(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().toUpperCase();
        if (s.isEmpty() || "AUTO".equals(s)) {
            return null;
        }
        if ("WORKDAY".equals(s) || "工作日".equals(raw.trim())) {
            return "WORKDAY";
        }
        if ("NON_WORKDAY".equals(s) || "非工作日".equals(raw.trim()) || "周末".equals(raw.trim()) || "节假日".equals(raw.trim())) {
            return "NON_WORKDAY";
        }
        if ("VACATION".equals(s) || "寒暑假".equals(raw.trim()) || "假期".equals(raw.trim()) || "停产".equals(raw.trim())) {
            return "VACATION";
        }
        return null;
    }

    public LocalDate parseLocalDate() {
        return parseDateString(this.dataDate);
    }

    public String getDataDate() {
        return dataDate;
    }

    public void setDataDate(String dataDate) {
        this.dataDate = dataDate;
    }

    public Double getDailyEnergyKwh() {
        return dailyEnergyKwh;
    }

    public void setDailyEnergyKwh(Double dailyEnergyKwh) {
        this.dailyEnergyKwh = dailyEnergyKwh;
    }

    public String getDayType() {
        return dayType;
    }

    public void setDayType(String dayType) {
        this.dayType = dayType;
    }

    public Boolean getRepresentMonthDayType() {
        return representMonthDayType;
    }

    public void setRepresentMonthDayType(Boolean representMonthDayType) {
        this.representMonthDayType = representMonthDayType;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }
}
