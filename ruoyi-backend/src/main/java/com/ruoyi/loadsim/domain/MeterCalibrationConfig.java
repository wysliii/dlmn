package com.ruoyi.loadsim.domain;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 多表计场景下的单块表计（按表号/户号隔离）电量校准配置。
 * <p>
 * 适用于医院、高校、综合园区等多块电表分别导数的场景：
 * 每块表独立填报 1–12 月账单电量与若干具体日期的典型日单日总用电量，
 * 系统为每块启用表计独立生成并校准 8760 负荷曲线，最终按同一小时精确累加合成项目总 8760 负荷。
 */
public class MeterCalibrationConfig implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 表号 / 户号（唯一标识，如 M01 / 0100123456） */
    private String meterCode;

    /** 表计名称 / 所属区域（如：1#门诊楼总表 / 2#住院楼专变） */
    private String meterName;

    /** 是否启用并计入项目合表总负荷（默认 true） */
    private Boolean enabled = Boolean.TRUE;

    /** 可选：该分表场景画像（留空继承所属项目 sceneType，如 HOSPITAL_24H / OFFICE / SCHOOL / NORTH_HEATING / GENERAL） */
    private String sceneType;

    /** 可选：该表 1–12 月分月目标用电量 (kWh) */
    private Map<Integer, Double> monthlyTargetEnergies;

    /** 可选：该表多年度历史单月用电量台账 (年份 -> (月份 1..12 -> 电量 kWh)) */
    private Map<Integer, Map<Integer, Double>> historicalMonthlyEnergies;

    /** 可选：该表多年度合成规则（留空继承全局 monthlyAggregationRule） */
    private String monthlyAggregationRule;

    /** 可选：该表指定单一基准年份（当规则为 SINGLE_YEAR 时生效，留空继承全局 monthlySourceYear） */
    private Integer monthlySourceYear;

    /** 可选：该表跨年日历折算口径（留空继承全局 crossYearCalendarAdjust） */
    private String crossYearCalendarAdjust;

    /** 可选：该表典型日单日总用电量锚点列表（具体日期 + 单日总电量 kWh） */
    private List<TypicalDayEnergyAnchor> typicalDayEnergies;

    /** 可选：该表全年总电量兜底目标 (kWh) */
    private Double targetAnnualEnergy;

    /** 可选：该表固定基荷功率 (kW)；为空时自动按该表夜间低谷估算 */
    private Double fixedBaseloadKw;

    /** 备注说明 */
    private String remark;

    public MeterCalibrationConfig() {
    }

    public MeterCalibrationConfig(String meterCode, String meterName) {
        this.meterCode = meterCode;
        this.meterName = meterName;
    }

    public String getMeterCode() {
        return meterCode;
    }

    public void setMeterCode(String meterCode) {
        this.meterCode = meterCode;
    }

    public String getMeterName() {
        return meterName;
    }

    public void setMeterName(String meterName) {
        this.meterName = meterName;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public String getSceneType() {
        return sceneType;
    }

    public void setSceneType(String sceneType) {
        this.sceneType = sceneType;
    }

    public Map<Integer, Double> getMonthlyTargetEnergies() {
        return monthlyTargetEnergies;
    }

    public void setMonthlyTargetEnergies(Map<Integer, Double> monthlyTargetEnergies) {
        this.monthlyTargetEnergies = monthlyTargetEnergies;
    }

    public Map<Integer, Map<Integer, Double>> getHistoricalMonthlyEnergies() {
        return historicalMonthlyEnergies;
    }

    public void setHistoricalMonthlyEnergies(Map<Integer, Map<Integer, Double>> historicalMonthlyEnergies) {
        this.historicalMonthlyEnergies = historicalMonthlyEnergies;
    }

    public String getMonthlyAggregationRule() {
        return monthlyAggregationRule;
    }

    public void setMonthlyAggregationRule(String monthlyAggregationRule) {
        this.monthlyAggregationRule = monthlyAggregationRule;
    }

    public Integer getMonthlySourceYear() {
        return monthlySourceYear;
    }

    public void setMonthlySourceYear(Integer monthlySourceYear) {
        this.monthlySourceYear = monthlySourceYear;
    }

    public String getCrossYearCalendarAdjust() {
        return crossYearCalendarAdjust;
    }

    public void setCrossYearCalendarAdjust(String crossYearCalendarAdjust) {
        this.crossYearCalendarAdjust = crossYearCalendarAdjust;
    }

    public List<TypicalDayEnergyAnchor> getTypicalDayEnergies() {
        return typicalDayEnergies;
    }

    public void setTypicalDayEnergies(List<TypicalDayEnergyAnchor> typicalDayEnergies) {
        this.typicalDayEnergies = typicalDayEnergies;
    }

    public Double getTargetAnnualEnergy() {
        return targetAnnualEnergy;
    }

    public void setTargetAnnualEnergy(Double targetAnnualEnergy) {
        this.targetAnnualEnergy = targetAnnualEnergy;
    }

    public Double getFixedBaseloadKw() {
        return fixedBaseloadKw;
    }

    public void setFixedBaseloadKw(Double fixedBaseloadKw) {
        this.fixedBaseloadKw = fixedBaseloadKw;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }
}
