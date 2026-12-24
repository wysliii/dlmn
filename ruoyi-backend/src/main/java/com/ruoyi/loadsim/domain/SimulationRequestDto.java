package com.ruoyi.loadsim.domain;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 8760小时负荷模拟请求参数 DTO (支持按项目维度 projectId 隔离)
 */
public class SimulationRequestDto implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 所属项目ID (必填，默认为1) */
    private Long projectId = 1L;
    /** 模拟任务名称 */
    private String taskName;
    /** 模拟年份，默认 2026 */
    private Integer simYear = 2026;
    /**
     * 模拟算法模型：
     * - STL_FOURIER_AR : STL时序分解 + 4阶傅里叶日内谐波 + 高斯距离衰减核 + AR(1)跨日平滑（推荐默认）
     * - IDW_WEIGHTED   : 相近K天距离反比加权模型
     * - NEAREST_COPY   : 同月同类型最近单日直接替代
     */
    private String algorithmCode = "STL_FOURIER_AR";
    /** 相近参考天数 K (默认 3) */
    private Integer neighborK = 3;
    /** 跨日零点 AR(1) 边界平滑系数 (0.0 ~ 0.85, 默认 0.55) */
    private Double arRho = 0.55;
    /** 随机微扰标准差比例 (0.0 表示确定性输出) */
    private Double noiseSigma = 0.0;
    /** 闰年是否严格截断为 8760 小时 (默认 true 保证固定 8760 小时) */
    private Boolean strict8760 = true;
    /** 多表计合并模式: BY_DATE_DIRECT (按日期已汇聚值直接模拟) / PER_METER_INDEPENDENT (分表独立补全365天后再累加) */
    private String multiMeterMode = "BY_DATE_DIRECT";
    /** 可选：目标年总用电量校准值(kWh)，若 > 0 则对【模拟补全天数】自动缩放以使全年总电量贴合目标值（实测日原值保持不变） */
    private Double targetAnnualEnergy;
    /** 可选：1-12月分月目标用电量校准值(kWh)，优先于 targetAnnualEnergy */
    private Map<Integer, Double> monthlyTargetEnergies;
    /** 可选：多年度历史单月用电量台账 (年份 -> (月份 1..12 -> 电量 kWh))，如 2023/2024/2025/2026 */
    private Map<Integer, Map<Integer, Double>> historicalMonthlyEnergies;
    /** 多年度单月合成规则：LATEST_AVAILABLE（默认，最新可用年度优先/跨年自动补齐）/ SINGLE_YEAR（指定基准年）/ MULTI_YEAR_AVG（多年度同月均值） */
    private String monthlyAggregationRule = "LATEST_AVAILABLE";
    /** 指定单一基准年份（当 monthlyAggregationRule=SINGLE_YEAR 时生效，如 2025） */
    private Integer monthlySourceYear;
    /** 跨年单月日历折算口径：EXACT_HISTORY（默认，直接沿用历史月电量原值）/ CALENDAR_NORMALIZED（按目标年与历史年工作日/闰年日历结构折算） */
    private String crossYearCalendarAdjust = "EXACT_HISTORY";
    /** 可选：典型日单日总用电量锚点列表（具体日期 + 单日总电量 kWh），与分月电量联合校准 */
    private List<TypicalDayEnergyAnchor> typicalDayEnergies;
    /** 典型日与分月电量冲突协调策略：MONTHLY_STRICT（默认，以分月总电量严格守恒为准，保留典型日相对结构比例） */
    private String reconciliationStrategy = "MONTHLY_STRICT";
    /** 是否启用按表号分表独立校准后逐时累加合表模式（默认 false 沿用单总表口径） */
    private Boolean multiMeterCalibrationEnabled = Boolean.FALSE;
    /** 多表计分表校准配置列表（按 meterCode 分别填报分月电量与典型日单日电量，逐表生成校准 8760 后逐时累加） */
    private List<MeterCalibrationConfig> meterCalibrations;
    /** 电量校准模式：BASELOAD_PRESERVING（默认，保留基荷仅缩放温敏/占用增量） / PROPORTIONAL（整体等比缩放） */
    private String calibrationMode = "BASELOAD_PRESERVING";
    /** 可选：手动指定固定基荷功率(kW)；为空或小于0时自动按夜间低谷/全月低分位估算 */
    private Double fixedBaseloadKw;
    /** 场景画像: GENERAL / OFFICE / SCHOOL / HOSPITAL_24H / NORTH_HEATING (为空时自动继承所属项目设置) */
    private String sceneType;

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
    public Double getArRho() { return arRho; }
    public void setArRho(Double arRho) { this.arRho = arRho; }
    public Double getNoiseSigma() { return noiseSigma; }
    public void setNoiseSigma(Double noiseSigma) { this.noiseSigma = noiseSigma; }
    public Boolean getStrict8760() { return strict8760; }
    public void setStrict8760(Boolean strict8760) { this.strict8760 = strict8760; }
    public String getMultiMeterMode() { return multiMeterMode; }
    public void setMultiMeterMode(String multiMeterMode) { this.multiMeterMode = multiMeterMode; }
    public Double getTargetAnnualEnergy() { return targetAnnualEnergy; }
    public void setTargetAnnualEnergy(Double targetAnnualEnergy) { this.targetAnnualEnergy = targetAnnualEnergy; }
    public Map<Integer, Double> getMonthlyTargetEnergies() { return monthlyTargetEnergies; }
    public void setMonthlyTargetEnergies(Map<Integer, Double> monthlyTargetEnergies) { this.monthlyTargetEnergies = monthlyTargetEnergies; }
    public Map<Integer, Map<Integer, Double>> getHistoricalMonthlyEnergies() { return historicalMonthlyEnergies; }
    public void setHistoricalMonthlyEnergies(Map<Integer, Map<Integer, Double>> historicalMonthlyEnergies) { this.historicalMonthlyEnergies = historicalMonthlyEnergies; }
    public String getMonthlyAggregationRule() { return monthlyAggregationRule; }
    public void setMonthlyAggregationRule(String monthlyAggregationRule) { this.monthlyAggregationRule = monthlyAggregationRule; }
    public Integer getMonthlySourceYear() { return monthlySourceYear; }
    public void setMonthlySourceYear(Integer monthlySourceYear) { this.monthlySourceYear = monthlySourceYear; }
    public String getCrossYearCalendarAdjust() { return crossYearCalendarAdjust; }
    public void setCrossYearCalendarAdjust(String crossYearCalendarAdjust) { this.crossYearCalendarAdjust = crossYearCalendarAdjust; }
    public List<TypicalDayEnergyAnchor> getTypicalDayEnergies() { return typicalDayEnergies; }
    public void setTypicalDayEnergies(List<TypicalDayEnergyAnchor> typicalDayEnergies) { this.typicalDayEnergies = typicalDayEnergies; }
    public String getReconciliationStrategy() { return reconciliationStrategy; }
    public void setReconciliationStrategy(String reconciliationStrategy) { this.reconciliationStrategy = reconciliationStrategy; }
    public Boolean getMultiMeterCalibrationEnabled() { return multiMeterCalibrationEnabled; }
    public void setMultiMeterCalibrationEnabled(Boolean multiMeterCalibrationEnabled) { this.multiMeterCalibrationEnabled = multiMeterCalibrationEnabled; }
    public List<MeterCalibrationConfig> getMeterCalibrations() { return meterCalibrations; }
    public void setMeterCalibrations(List<MeterCalibrationConfig> meterCalibrations) { this.meterCalibrations = meterCalibrations; }
    public String getCalibrationMode() { return calibrationMode; }
    public void setCalibrationMode(String calibrationMode) { this.calibrationMode = calibrationMode; }
    public Double getFixedBaseloadKw() { return fixedBaseloadKw; }
    public void setFixedBaseloadKw(Double fixedBaseloadKw) { this.fixedBaseloadKw = fixedBaseloadKw; }
    public String getSceneType() { return sceneType; }
    public void setSceneType(String sceneType) { this.sceneType = sceneType; }
}
