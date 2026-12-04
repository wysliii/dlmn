package com.ruoyi.loadsim.rooftoppv.domain;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 混凝土屋面光伏容量简要评估响应 DTO（含容量结果、剩余边距、分步公式推导及 CAD 图纸坐标参数）
 */
public class RooftopPvEvalResponse implements Serializable {
    private static final long serialVersionUID = 1L;

    // ==================== 1. 实际生效的基础参数 ====================
    private Boolean polygonMode = false;
    private BigDecimal roofAreaM2;
    private BigDecimal roofPerimeterM;
    private BigDecimal roofLengthEwM;
    private BigDecimal roofWidthNsM;
    private BigDecimal parapetDistanceEwM;
    private BigDecimal parapetDistanceNsM;
    private BigDecimal moduleActualLengthM;
    private BigDecimal moduleProjLengthNsM;
    private BigDecimal effectiveTiltAngleDeg;
    private BigDecimal moduleWidthEwM;
    private BigDecimal moduleGapEwM;
    private BigDecimal rowSpacingNsM;
    private BigDecimal moduleRatedPowerW;

    // ==================== 2. 排布数量与物理装机结果 ====================
    /** 东西向单行组件块数 N_cols */
    private int colsPerRow;
    /** 南北向可布置组件行数 N_rows */
    private int rowCount;
    /** 屋面理论总块数 N_cols * N_rows */
    private int theoreticalModuleCount;
    /** 直接按块数核减的数量 */
    private int manualObstacleDeductionCount;
    /** 矩阵坐标点选去重后的有效避让块数 */
    private int disabledSlotCount;
    /** 障碍物扣减总块数 N_deduct */
    private int obstacleDeductionCount;
    /** 屋面物理可布置组件总数 N_physical */
    private int physicalModuleCount;
    /** 屋面物理最大装机容量 P_physical_kW (kW) */
    private BigDecimal physicalCapacityKw;

    // ==================== 3. 剩余边距核算 ====================
    /** 北侧剩余距女儿墙外沿实际距离 d_north_remain (m) */
    private BigDecimal northRemainDistanceM;
    /** 北侧超出最小女儿墙安全线后的净余量 (m) */
    private BigDecimal northSpareBeyondParapetM;
    /** 东西向东侧剩余距离 d_east_remain (m) */
    private BigDecimal eastWestRemainDistanceM;
    /** 东西向双侧扣女儿墙后剩余裕量 (m) */
    private BigDecimal eastWestSpareBeyondParapetM;

    // ==================== 4. 消纳约束与最终推荐方案 ====================
    private BuildingConsumptionType buildingConsumptionType;
    private String consumptionConstraintLabel;
    private String loadDataMode;
    /** 消纳约束上限负荷 P_limit_kW (kW)，NONE 模式下为 null */
    private BigDecimal consumptionLimitKw;
    /** 受消纳约束后最大允许装机容量 P_allowed_kW (kW) */
    private BigDecimal allowedCapacityKw;
    /** 按消纳负荷折算的最多允许组件块数（NONE 模式下为 null） */
    private Integer maxModulesByConsumption;
    /** 最终推荐安装组件块数 N_recommend */
    private int recommendedModuleCount;
    /** 最终推荐装机容量 P_recommend_kW (kW) */
    private BigDecimal recommendedCapacityKw;
    /** 瓶颈约束标识 */
    private LimitingFactor limitingFactor;
    private String limitingFactorLabel;

    /** 8760 负荷消纳统计摘要（模式 B 时提供，模式 A 时仅含基础口径信息） */
    private LoadConsumptionStats loadConsumptionStats;

    // ==================== 5. 分步公式推导与 CAD 渲染坐标 ====================
    /** 分步结构化计算说明 */
    private List<CalculationStep> calculationSteps = new ArrayList<>();
    /** 分步纯文本计算公式推导说明 */
    private List<String> calculationStepTexts = new ArrayList<>();
    /** CAD 图纸渲染坐标系与标注参数 (单位: mm) */
    private CadLayoutData cadLayout;

    // ==================== 6. 多栋楼分批计算与合并结果 ====================
    /** 是否启用了多栋楼分批评估合并模式 */
    private Boolean multiBuilding = false;
    /** 多栋楼消纳合并模式: UNIFIED_LOAD / INDEPENDENT_LOAD */
    private String multiMergeMode;
    /** 参与合并的有效楼栋数量 */
    private Integer buildingCount = 1;
    /** 当前展示 CAD 图纸对应的楼栋 ID */
    private String activeBuildingId;
    /** 当前展示 CAD 图纸对应的楼栋名称 */
    private String activeBuildingName;
    /** 各栋楼分批评估明细结果列表 */
    private List<BuildingEvalDetail> buildingResults = new ArrayList<>();

    public static class BuildingEvalDetail implements Serializable {
        private static final long serialVersionUID = 1L;
        private String buildingId;
        private String buildingName;
        private boolean enabled = true;
        private BigDecimal roofLengthEwM;
        private BigDecimal roofWidthNsM;
        private BigDecimal roofAreaM2;
        private BigDecimal roofPerimeterM;
        private Boolean polygonMode = false;
        private BigDecimal moduleRatedPowerW;
        private int colsPerRow;
        private int rowCount;
        private int theoreticalModuleCount;
        private int manualObstacleDeductionCount;
        private int disabledSlotCount;
        private int obstacleDeductionCount;
        private int physicalModuleCount;
        private BigDecimal physicalCapacityKw;
        private int recommendedModuleCount;
        private BigDecimal recommendedCapacityKw;
        private BuildingConsumptionType buildingConsumptionType;
        private String consumptionConstraintLabel;
        private BigDecimal consumptionLimitKw;
        private LimitingFactor limitingFactor;
        private String limitingFactorLabel;
        private BigDecimal northRemainDistanceM;
        private BigDecimal eastWestRemainDistanceM;
        private BigDecimal parapetDistanceEwM;
        private BigDecimal parapetDistanceNsM;
        private BigDecimal moduleProjLengthNsM;
        private List<CalculationStep> calculationSteps = new ArrayList<>();
        private CadLayoutData cadLayout;

        public String getBuildingId() { return buildingId; }
        public void setBuildingId(String buildingId) { this.buildingId = buildingId; }
        public String getBuildingName() { return buildingName; }
        public void setBuildingName(String buildingName) { this.buildingName = buildingName; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public BigDecimal getRoofLengthEwM() { return roofLengthEwM; }
        public void setRoofLengthEwM(BigDecimal roofLengthEwM) { this.roofLengthEwM = roofLengthEwM; }
        public BigDecimal getRoofWidthNsM() { return roofWidthNsM; }
        public void setRoofWidthNsM(BigDecimal roofWidthNsM) { this.roofWidthNsM = roofWidthNsM; }
        public BigDecimal getRoofAreaM2() { return roofAreaM2; }
        public void setRoofAreaM2(BigDecimal roofAreaM2) { this.roofAreaM2 = roofAreaM2; }
        public BigDecimal getModuleRatedPowerW() { return moduleRatedPowerW; }
        public void setModuleRatedPowerW(BigDecimal moduleRatedPowerW) { this.moduleRatedPowerW = moduleRatedPowerW; }
        public int getColsPerRow() { return colsPerRow; }
        public void setColsPerRow(int colsPerRow) { this.colsPerRow = colsPerRow; }
        public int getRowCount() { return rowCount; }
        public void setRowCount(int rowCount) { this.rowCount = rowCount; }
        public int getTheoreticalModuleCount() { return theoreticalModuleCount; }
        public void setTheoreticalModuleCount(int theoreticalModuleCount) { this.theoreticalModuleCount = theoreticalModuleCount; }
        public int getManualObstacleDeductionCount() { return manualObstacleDeductionCount; }
        public void setManualObstacleDeductionCount(int manualObstacleDeductionCount) { this.manualObstacleDeductionCount = manualObstacleDeductionCount; }
        public int getDisabledSlotCount() { return disabledSlotCount; }
        public void setDisabledSlotCount(int disabledSlotCount) { this.disabledSlotCount = disabledSlotCount; }
        public int getObstacleDeductionCount() { return obstacleDeductionCount; }
        public void setObstacleDeductionCount(int obstacleDeductionCount) { this.obstacleDeductionCount = obstacleDeductionCount; }
        public int getPhysicalModuleCount() { return physicalModuleCount; }
        public void setPhysicalModuleCount(int physicalModuleCount) { this.physicalModuleCount = physicalModuleCount; }
        public BigDecimal getPhysicalCapacityKw() { return physicalCapacityKw; }
        public void setPhysicalCapacityKw(BigDecimal physicalCapacityKw) { this.physicalCapacityKw = physicalCapacityKw; }
        public int getRecommendedModuleCount() { return recommendedModuleCount; }
        public void setRecommendedModuleCount(int recommendedModuleCount) { this.recommendedModuleCount = recommendedModuleCount; }
        public BigDecimal getRecommendedCapacityKw() { return recommendedCapacityKw; }
        public void setRecommendedCapacityKw(BigDecimal recommendedCapacityKw) { this.recommendedCapacityKw = recommendedCapacityKw; }
        public BuildingConsumptionType getBuildingConsumptionType() { return buildingConsumptionType; }
        public void setBuildingConsumptionType(BuildingConsumptionType buildingConsumptionType) { this.buildingConsumptionType = buildingConsumptionType; }
        public String getConsumptionConstraintLabel() { return consumptionConstraintLabel; }
        public void setConsumptionConstraintLabel(String consumptionConstraintLabel) { this.consumptionConstraintLabel = consumptionConstraintLabel; }
        public BigDecimal getConsumptionLimitKw() { return consumptionLimitKw; }
        public void setConsumptionLimitKw(BigDecimal consumptionLimitKw) { this.consumptionLimitKw = consumptionLimitKw; }
        public LimitingFactor getLimitingFactor() { return limitingFactor; }
        public void setLimitingFactor(LimitingFactor limitingFactor) { this.limitingFactor = limitingFactor; }
        public String getLimitingFactorLabel() { return limitingFactorLabel; }
        public void setLimitingFactorLabel(String limitingFactorLabel) { this.limitingFactorLabel = limitingFactorLabel; }
        public BigDecimal getNorthRemainDistanceM() { return northRemainDistanceM; }
        public void setNorthRemainDistanceM(BigDecimal northRemainDistanceM) { this.northRemainDistanceM = northRemainDistanceM; }
        public BigDecimal getEastWestRemainDistanceM() { return eastWestRemainDistanceM; }
        public void setEastWestRemainDistanceM(BigDecimal eastWestRemainDistanceM) { this.eastWestRemainDistanceM = eastWestRemainDistanceM; }
        public BigDecimal getParapetDistanceEwM() { return parapetDistanceEwM; }
        public void setParapetDistanceEwM(BigDecimal parapetDistanceEwM) { this.parapetDistanceEwM = parapetDistanceEwM; }
        public BigDecimal getParapetDistanceNsM() { return parapetDistanceNsM; }
        public void setParapetDistanceNsM(BigDecimal parapetDistanceNsM) { this.parapetDistanceNsM = parapetDistanceNsM; }
        public BigDecimal getModuleProjLengthNsM() { return moduleProjLengthNsM; }
        public void setModuleProjLengthNsM(BigDecimal moduleProjLengthNsM) { this.moduleProjLengthNsM = moduleProjLengthNsM; }
        public List<CalculationStep> getCalculationSteps() { return calculationSteps; }
        public void setCalculationSteps(List<CalculationStep> calculationSteps) { this.calculationSteps = calculationSteps; }
        public CadLayoutData getCadLayout() { return cadLayout; }
        public void setCadLayout(CadLayoutData cadLayout) { this.cadLayout = cadLayout; }
        public BigDecimal getRoofPerimeterM() { return roofPerimeterM; }
        public void setRoofPerimeterM(BigDecimal roofPerimeterM) { this.roofPerimeterM = roofPerimeterM; }
        public Boolean getPolygonMode() { return polygonMode; }
        public void setPolygonMode(Boolean polygonMode) { this.polygonMode = polygonMode; }
    }

    public static class LoadConsumptionStats implements Serializable {
        private static final long serialVersionUID = 1L;
        private String dataSourceUsed;
        private String timeWindowLabel;
        private int startHour;
        private int endHour;
        private int totalSeriesHours;
        private int matchedDayCount;
        private int matchedSampleHours;
        private int workdayDays;
        private int nonWorkdayDays;
        private int vacationDays;
        private BigDecimal computedAvgLoadKw;
        private BigDecimal workdayWindowAvgLoadKw;
        private BigDecimal allDaysWindowAvgLoadKw;
        private BigDecimal minWindowLoadKw;
        private BigDecimal maxWindowLoadKw;

        public String getDataSourceUsed() { return dataSourceUsed; }
        public void setDataSourceUsed(String dataSourceUsed) { this.dataSourceUsed = dataSourceUsed; }
        public String getTimeWindowLabel() { return timeWindowLabel; }
        public void setTimeWindowLabel(String timeWindowLabel) { this.timeWindowLabel = timeWindowLabel; }
        public int getStartHour() { return startHour; }
        public void setStartHour(int startHour) { this.startHour = startHour; }
        public int getEndHour() { return endHour; }
        public void setEndHour(int endHour) { this.endHour = endHour; }
        public int getTotalSeriesHours() { return totalSeriesHours; }
        public void setTotalSeriesHours(int totalSeriesHours) { this.totalSeriesHours = totalSeriesHours; }
        public int getMatchedDayCount() { return matchedDayCount; }
        public void setMatchedDayCount(int matchedDayCount) { this.matchedDayCount = matchedDayCount; }
        public int getMatchedSampleHours() { return matchedSampleHours; }
        public void setMatchedSampleHours(int matchedSampleHours) { this.matchedSampleHours = matchedSampleHours; }
        public int getWorkdayDays() { return workdayDays; }
        public void setWorkdayDays(int workdayDays) { this.workdayDays = workdayDays; }
        public int getNonWorkdayDays() { return nonWorkdayDays; }
        public void setNonWorkdayDays(int nonWorkdayDays) { this.nonWorkdayDays = nonWorkdayDays; }
        public int getVacationDays() { return vacationDays; }
        public void setVacationDays(int vacationDays) { this.vacationDays = vacationDays; }
        public BigDecimal getComputedAvgLoadKw() { return computedAvgLoadKw; }
        public void setComputedAvgLoadKw(BigDecimal computedAvgLoadKw) { this.computedAvgLoadKw = computedAvgLoadKw; }
        public BigDecimal getWorkdayWindowAvgLoadKw() { return workdayWindowAvgLoadKw; }
        public void setWorkdayWindowAvgLoadKw(BigDecimal workdayWindowAvgLoadKw) { this.workdayWindowAvgLoadKw = workdayWindowAvgLoadKw; }
        public BigDecimal getAllDaysWindowAvgLoadKw() { return allDaysWindowAvgLoadKw; }
        public void setAllDaysWindowAvgLoadKw(BigDecimal allDaysWindowAvgLoadKw) { this.allDaysWindowAvgLoadKw = allDaysWindowAvgLoadKw; }
        public BigDecimal getMinWindowLoadKw() { return minWindowLoadKw; }
        public void setMinWindowLoadKw(BigDecimal minWindowLoadKw) { this.minWindowLoadKw = minWindowLoadKw; }
        public BigDecimal getMaxWindowLoadKw() { return maxWindowLoadKw; }
        public void setMaxWindowLoadKw(BigDecimal maxWindowLoadKw) { this.maxWindowLoadKw = maxWindowLoadKw; }
    }

    public static class CalculationStep implements Serializable {
        private static final long serialVersionUID = 1L;
        private int stepNo;
        private String title;
        private String formula;
        private String substitution;
        private String resultText;
        private String summary;

        public CalculationStep() {}

        public CalculationStep(int stepNo, String title, String formula, String substitution, String resultText, String summary) {
            this.stepNo = stepNo;
            this.title = title;
            this.formula = formula;
            this.substitution = substitution;
            this.resultText = resultText;
            this.summary = summary;
        }

        public int getStepNo() { return stepNo; }
        public void setStepNo(int stepNo) { this.stepNo = stepNo; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getFormula() { return formula; }
        public void setFormula(String formula) { this.formula = formula; }
        public String getSubstitution() { return substitution; }
        public void setSubstitution(String substitution) { this.substitution = substitution; }
        public String getResultText() { return resultText; }
        public void setResultText(String resultText) { this.resultText = resultText; }
        public String getSummary() { return summary; }
        public void setSummary(String summary) { this.summary = summary; }
    }

    public static class CadPointMm implements Serializable {
        private static final long serialVersionUID = 1L;
        @JsonProperty("xMm")
        private double xMm;
        @JsonProperty("yMm")
        private double yMm;

        public CadPointMm() {}

        public CadPointMm(double xMm, double yMm) {
            this.xMm = xMm;
            this.yMm = yMm;
        }

        @JsonProperty("xMm")
        public double getXMm() { return xMm; }
        @JsonProperty("xMm")
        public void setXMm(double xMm) { this.xMm = xMm; }
        @JsonProperty("yMm")
        public double getYMm() { return yMm; }
        @JsonProperty("yMm")
        public void setYMm(double yMm) { this.yMm = yMm; }
    }

    public static class CadLayoutData implements Serializable {
        private static final long serialVersionUID = 1L;
        private Boolean polygonMode = false;
        private List<CadPointMm> roofPolygonMm = new ArrayList<>();
        private double roofLengthMm;
        private double roofWidthMm;
        private double parapetEwMm;
        private double parapetNsMm;
        private double moduleWidthMm;
        private double moduleProjLengthMm;
        private double moduleGapEwMm;
        private double rowSpacingNsMm;
        private double northRemainMm;
        private double eastRemainMm;
        private double arrayWidthMm;
        private double arrayHeightMm;
        private List<CadModulePlacement> modules = new ArrayList<>();

        public double getRoofLengthMm() { return roofLengthMm; }
        public void setRoofLengthMm(double roofLengthMm) { this.roofLengthMm = roofLengthMm; }
        public double getRoofWidthMm() { return roofWidthMm; }
        public void setRoofWidthMm(double roofWidthMm) { this.roofWidthMm = roofWidthMm; }
        public double getParapetEwMm() { return parapetEwMm; }
        public void setParapetEwMm(double parapetEwMm) { this.parapetEwMm = parapetEwMm; }
        public double getParapetNsMm() { return parapetNsMm; }
        public void setParapetNsMm(double parapetNsMm) { this.parapetNsMm = parapetNsMm; }
        public double getModuleWidthMm() { return moduleWidthMm; }
        public void setModuleWidthMm(double moduleWidthMm) { this.moduleWidthMm = moduleWidthMm; }
        public double getModuleProjLengthMm() { return moduleProjLengthMm; }
        public void setModuleProjLengthMm(double moduleProjLengthMm) { this.moduleProjLengthMm = moduleProjLengthMm; }
        public double getModuleGapEwMm() { return moduleGapEwMm; }
        public void setModuleGapEwMm(double moduleGapEwMm) { this.moduleGapEwMm = moduleGapEwMm; }
        public double getRowSpacingNsMm() { return rowSpacingNsMm; }
        public void setRowSpacingNsMm(double rowSpacingNsMm) { this.rowSpacingNsMm = rowSpacingNsMm; }
        public double getNorthRemainMm() { return northRemainMm; }
        public void setNorthRemainMm(double northRemainMm) { this.northRemainMm = northRemainMm; }
        public double getEastRemainMm() { return eastRemainMm; }
        public void setEastRemainMm(double eastRemainMm) { this.eastRemainMm = eastRemainMm; }
        public double getArrayWidthMm() { return arrayWidthMm; }
        public void setArrayWidthMm(double arrayWidthMm) { this.arrayWidthMm = arrayWidthMm; }
        public double getArrayHeightMm() { return arrayHeightMm; }
        public void setArrayHeightMm(double arrayHeightMm) { this.arrayHeightMm = arrayHeightMm; }
        public List<CadModulePlacement> getModules() { return modules; }
        public void setModules(List<CadModulePlacement> modules) { this.modules = modules; }
        public Boolean getPolygonMode() { return polygonMode; }
        public void setPolygonMode(Boolean polygonMode) { this.polygonMode = polygonMode; }
        public List<CadPointMm> getRoofPolygonMm() { return roofPolygonMm; }
        public void setRoofPolygonMm(List<CadPointMm> roofPolygonMm) { this.roofPolygonMm = roofPolygonMm; }
    }

    /**
     * 单个组件块在屋面 CAD 坐标系下的位置（原点在屋面西北角，x 向东，y 向南，单位 mm）
     */
    public static class CadModulePlacement implements Serializable {
        private static final long serialVersionUID = 1L;
        private int rowIndex;
        private int colIndex;
        @JsonProperty("xMm")
        private double xMm;
        @JsonProperty("yMm")
        private double yMm;
        private double widthMm;
        private double heightMm;
        private boolean disabled;
        private String obstacleType;
        private boolean selectedForInstall;

        public int getRowIndex() { return rowIndex; }
        public void setRowIndex(int rowIndex) { this.rowIndex = rowIndex; }
        public int getColIndex() { return colIndex; }
        public void setColIndex(int colIndex) { this.colIndex = colIndex; }
        @JsonProperty("xMm")
        public double getXMm() { return xMm; }
        @JsonProperty("xMm")
        public void setXMm(double xMm) { this.xMm = xMm; }
        @JsonProperty("yMm")
        public double getYMm() { return yMm; }
        @JsonProperty("yMm")
        public void setYMm(double yMm) { this.yMm = yMm; }
        public double getWidthMm() { return widthMm; }
        public void setWidthMm(double widthMm) { this.widthMm = widthMm; }
        public double getHeightMm() { return heightMm; }
        public void setHeightMm(double heightMm) { this.heightMm = heightMm; }
        public boolean isDisabled() { return disabled; }
        public void setDisabled(boolean disabled) { this.disabled = disabled; }
        public String getObstacleType() { return obstacleType; }
        public void setObstacleType(String obstacleType) { this.obstacleType = obstacleType; }
        public boolean isSelectedForInstall() { return selectedForInstall; }
        public void setSelectedForInstall(boolean selectedForInstall) { this.selectedForInstall = selectedForInstall; }
    }

    public Boolean getPolygonMode() { return polygonMode; }
    public void setPolygonMode(Boolean polygonMode) { this.polygonMode = polygonMode; }
    public BigDecimal getRoofAreaM2() { return roofAreaM2; }
    public void setRoofAreaM2(BigDecimal roofAreaM2) { this.roofAreaM2 = roofAreaM2; }
    public BigDecimal getRoofPerimeterM() { return roofPerimeterM; }
    public void setRoofPerimeterM(BigDecimal roofPerimeterM) { this.roofPerimeterM = roofPerimeterM; }
    public BigDecimal getRoofLengthEwM() { return roofLengthEwM; }
    public void setRoofLengthEwM(BigDecimal roofLengthEwM) { this.roofLengthEwM = roofLengthEwM; }
    public BigDecimal getRoofWidthNsM() { return roofWidthNsM; }
    public void setRoofWidthNsM(BigDecimal roofWidthNsM) { this.roofWidthNsM = roofWidthNsM; }
    public BigDecimal getParapetDistanceEwM() { return parapetDistanceEwM; }
    public void setParapetDistanceEwM(BigDecimal parapetDistanceEwM) { this.parapetDistanceEwM = parapetDistanceEwM; }
    public BigDecimal getParapetDistanceNsM() { return parapetDistanceNsM; }
    public void setParapetDistanceNsM(BigDecimal parapetDistanceNsM) { this.parapetDistanceNsM = parapetDistanceNsM; }
    public BigDecimal getModuleActualLengthM() { return moduleActualLengthM; }
    public void setModuleActualLengthM(BigDecimal moduleActualLengthM) { this.moduleActualLengthM = moduleActualLengthM; }
    public BigDecimal getModuleProjLengthNsM() { return moduleProjLengthNsM; }
    public void setModuleProjLengthNsM(BigDecimal moduleProjLengthNsM) { this.moduleProjLengthNsM = moduleProjLengthNsM; }
    public BigDecimal getEffectiveTiltAngleDeg() { return effectiveTiltAngleDeg; }
    public void setEffectiveTiltAngleDeg(BigDecimal effectiveTiltAngleDeg) { this.effectiveTiltAngleDeg = effectiveTiltAngleDeg; }
    public BigDecimal getModuleWidthEwM() { return moduleWidthEwM; }
    public void setModuleWidthEwM(BigDecimal moduleWidthEwM) { this.moduleWidthEwM = moduleWidthEwM; }
    public BigDecimal getModuleGapEwM() { return moduleGapEwM; }
    public void setModuleGapEwM(BigDecimal moduleGapEwM) { this.moduleGapEwM = moduleGapEwM; }
    public BigDecimal getRowSpacingNsM() { return rowSpacingNsM; }
    public void setRowSpacingNsM(BigDecimal rowSpacingNsM) { this.rowSpacingNsM = rowSpacingNsM; }
    public BigDecimal getModuleRatedPowerW() { return moduleRatedPowerW; }
    public void setModuleRatedPowerW(BigDecimal moduleRatedPowerW) { this.moduleRatedPowerW = moduleRatedPowerW; }
    public int getColsPerRow() { return colsPerRow; }
    public void setColsPerRow(int colsPerRow) { this.colsPerRow = colsPerRow; }
    public int getRowCount() { return rowCount; }
    public void setRowCount(int rowCount) { this.rowCount = rowCount; }
    public int getTheoreticalModuleCount() { return theoreticalModuleCount; }
    public void setTheoreticalModuleCount(int theoreticalModuleCount) { this.theoreticalModuleCount = theoreticalModuleCount; }
    public int getManualObstacleDeductionCount() { return manualObstacleDeductionCount; }
    public void setManualObstacleDeductionCount(int manualObstacleDeductionCount) { this.manualObstacleDeductionCount = manualObstacleDeductionCount; }
    public int getDisabledSlotCount() { return disabledSlotCount; }
    public void setDisabledSlotCount(int disabledSlotCount) { this.disabledSlotCount = disabledSlotCount; }
    public int getObstacleDeductionCount() { return obstacleDeductionCount; }
    public void setObstacleDeductionCount(int obstacleDeductionCount) { this.obstacleDeductionCount = obstacleDeductionCount; }
    public int getPhysicalModuleCount() { return physicalModuleCount; }
    public void setPhysicalModuleCount(int physicalModuleCount) { this.physicalModuleCount = physicalModuleCount; }
    public BigDecimal getPhysicalCapacityKw() { return physicalCapacityKw; }
    public void setPhysicalCapacityKw(BigDecimal physicalCapacityKw) { this.physicalCapacityKw = physicalCapacityKw; }
    public BigDecimal getNorthRemainDistanceM() { return northRemainDistanceM; }
    public void setNorthRemainDistanceM(BigDecimal northRemainDistanceM) { this.northRemainDistanceM = northRemainDistanceM; }
    public BigDecimal getNorthSpareBeyondParapetM() { return northSpareBeyondParapetM; }
    public void setNorthSpareBeyondParapetM(BigDecimal northSpareBeyondParapetM) { this.northSpareBeyondParapetM = northSpareBeyondParapetM; }
    public BigDecimal getEastWestRemainDistanceM() { return eastWestRemainDistanceM; }
    public void setEastWestRemainDistanceM(BigDecimal eastWestRemainDistanceM) { this.eastWestRemainDistanceM = eastWestRemainDistanceM; }
    public BigDecimal getEastWestSpareBeyondParapetM() { return eastWestSpareBeyondParapetM; }
    public void setEastWestSpareBeyondParapetM(BigDecimal eastWestSpareBeyondParapetM) { this.eastWestSpareBeyondParapetM = eastWestSpareBeyondParapetM; }
    public BuildingConsumptionType getBuildingConsumptionType() { return buildingConsumptionType; }
    public void setBuildingConsumptionType(BuildingConsumptionType buildingConsumptionType) { this.buildingConsumptionType = buildingConsumptionType; }
    public String getConsumptionConstraintLabel() { return consumptionConstraintLabel; }
    public void setConsumptionConstraintLabel(String consumptionConstraintLabel) { this.consumptionConstraintLabel = consumptionConstraintLabel; }
    public String getLoadDataMode() { return loadDataMode; }
    public void setLoadDataMode(String loadDataMode) { this.loadDataMode = loadDataMode; }
    public BigDecimal getConsumptionLimitKw() { return consumptionLimitKw; }
    public void setConsumptionLimitKw(BigDecimal consumptionLimitKw) { this.consumptionLimitKw = consumptionLimitKw; }
    public BigDecimal getAllowedCapacityKw() { return allowedCapacityKw; }
    public void setAllowedCapacityKw(BigDecimal allowedCapacityKw) { this.allowedCapacityKw = allowedCapacityKw; }
    public Integer getMaxModulesByConsumption() { return maxModulesByConsumption; }
    public void setMaxModulesByConsumption(Integer maxModulesByConsumption) { this.maxModulesByConsumption = maxModulesByConsumption; }
    public int getRecommendedModuleCount() { return recommendedModuleCount; }
    public void setRecommendedModuleCount(int recommendedModuleCount) { this.recommendedModuleCount = recommendedModuleCount; }
    public BigDecimal getRecommendedCapacityKw() { return recommendedCapacityKw; }
    public void setRecommendedCapacityKw(BigDecimal recommendedCapacityKw) { this.recommendedCapacityKw = recommendedCapacityKw; }
    public LimitingFactor getLimitingFactor() { return limitingFactor; }
    public void setLimitingFactor(LimitingFactor limitingFactor) { this.limitingFactor = limitingFactor; }
    public String getLimitingFactorLabel() { return limitingFactorLabel; }
    public void setLimitingFactorLabel(String limitingFactorLabel) { this.limitingFactorLabel = limitingFactorLabel; }
    public LoadConsumptionStats getLoadConsumptionStats() { return loadConsumptionStats; }
    public void setLoadConsumptionStats(LoadConsumptionStats loadConsumptionStats) { this.loadConsumptionStats = loadConsumptionStats; }
    public List<CalculationStep> getCalculationSteps() { return calculationSteps; }
    public void setCalculationSteps(List<CalculationStep> calculationSteps) { this.calculationSteps = calculationSteps; }
    public List<String> getCalculationStepTexts() { return calculationStepTexts; }
    public void setCalculationStepTexts(List<String> calculationStepTexts) { this.calculationStepTexts = calculationStepTexts; }
    public CadLayoutData getCadLayout() { return cadLayout; }
    public void setCadLayout(CadLayoutData cadLayout) { this.cadLayout = cadLayout; }
    public Boolean getMultiBuilding() { return multiBuilding; }
    public void setMultiBuilding(Boolean multiBuilding) { this.multiBuilding = multiBuilding; }
    public String getMultiMergeMode() { return multiMergeMode; }
    public void setMultiMergeMode(String multiMergeMode) { this.multiMergeMode = multiMergeMode; }
    public Integer getBuildingCount() { return buildingCount; }
    public void setBuildingCount(Integer buildingCount) { this.buildingCount = buildingCount; }
    public String getActiveBuildingId() { return activeBuildingId; }
    public void setActiveBuildingId(String activeBuildingId) { this.activeBuildingId = activeBuildingId; }
    public String getActiveBuildingName() { return activeBuildingName; }
    public void setActiveBuildingName(String activeBuildingName) { this.activeBuildingName = activeBuildingName; }
    public List<BuildingEvalDetail> getBuildingResults() { return buildingResults; }
    public void setBuildingResults(List<BuildingEvalDetail> buildingResults) { this.buildingResults = buildingResults; }
}
