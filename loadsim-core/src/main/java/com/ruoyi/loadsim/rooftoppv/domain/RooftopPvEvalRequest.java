package com.ruoyi.loadsim.rooftoppv.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 混凝土屋面光伏容量简要评估请求 DTO
 */
public class RooftopPvEvalRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum LoadDataMode {
        /** 模式 A：直接传入 9:00~16:00 平均负荷 (kW) */
        MANUAL,
        /** 模式 B：基于全年 8760 小时负荷序列与日历标记自动过滤计算 */
        SERIES_8760
    }

    public enum TimeWindowMode {
        /** 整点小时段闭区间 [9, 15]，共 7 个小时 (09:00~10:00 至 15:00~16:00) */
        HOURLY_SLOTS_9_TO_15(9, 15, "[9, 15] 7个整点小时段"),
        /** 整点采样点闭区间 [9, 16]，共 8 个采样点 (09:00 至 16:00) */
        SAMPLE_POINTS_9_TO_16(9, 16, "[9, 16] 8个整点采样点");

        private final int defaultStartHour;
        private final int defaultEndHour;
        private final String description;

        TimeWindowMode(int defaultStartHour, int defaultEndHour, String description) {
            this.defaultStartHour = defaultStartHour;
            this.defaultEndHour = defaultEndHour;
            this.description = description;
        }

        public int getDefaultStartHour() { return defaultStartHour; }
        public int getDefaultEndHour() { return defaultEndHour; }
        public String getDescription() { return description; }
    }

    // ==================== 1. 屋面与组件基础几何/电气参数（含工程图纸默认值） ====================

    /** 屋顶东西向长度 L (m)，默认 25.0 m (25000 mm) */
    @NotNull(message = "屋顶东西向长度不能为空")
    @DecimalMin(value = "0.0", inclusive = false, message = "屋顶东西向长度必须大于 0 m")
    private BigDecimal roofLengthEw = new BigDecimal("25.0");

    /** 屋顶南北向宽度 W (m)，默认 10.0 m (10000 mm) */
    @NotNull(message = "屋顶南北向宽度不能为空")
    @DecimalMin(value = "0.0", inclusive = false, message = "屋顶南北向宽度必须大于 0 m")
    private BigDecimal roofWidthNs = new BigDecimal("10.0");

    /** 四边统一女儿墙最小安全边距 d_parapet (m)，默认 0.8 m (800 mm)，不得小于 0.8 m */
    @NotNull(message = "组件距女儿墙最小边距不能为空")
    @DecimalMin(value = "0.8", message = "组件距女儿墙最小边距不得小于 0.8 m (800 mm)")
    private BigDecimal parapetDistance = new BigDecimal("0.8");

    /** 可选：东西向独立女儿墙边距 (m)，为空时沿用 parapetDistance，非空时不得小于 0.8 m */
    @DecimalMin(value = "0.8", message = "东西向组件距女儿墙最小边距不得小于 0.8 m (800 mm)")
    private BigDecimal parapetDistanceEw;

    /** 可选：南北向独立女儿墙边距 (m)，为空时沿用 parapetDistance，非空时不得小于 0.8 m */
    @DecimalMin(value = "0.8", message = "南北向组件距女儿墙最小边距不得小于 0.8 m (800 mm)")
    private BigDecimal parapetDistanceNs;

    /** 组件实际长度 L_mod (m)，默认 2.382 m */
    @NotNull(message = "组件实际长度不能为空")
    @DecimalMin(value = "0.0", inclusive = false, message = "组件实际长度必须大于 0 m")
    private BigDecimal moduleActualLength = new BigDecimal("2.382");

    /** 组件南北向水平投影长度 L_proj (m)，默认 2.24 m (2240 mm) */
    @DecimalMin(value = "0.0", inclusive = false, message = "组件南北向水平投影长度必须大于 0 m")
    private BigDecimal moduleProjLengthNs = new BigDecimal("2.24");

    /** 跟踪调用方是否显式传入了投影长度 */
    @JsonIgnore
    private boolean moduleProjLengthExplicitlySet = false;

    /** 可选：组件倾角 θ (度)，若需按 L_proj = L_mod * cos(θ) 自动计算则传入该值 */
    @DecimalMin(value = "0.0", message = "组件倾角不能小于 0°")
    @DecimalMax(value = "89.9", message = "组件倾角必须小于 90°")
    private BigDecimal tiltAngleDeg;

    /** 是否强制使用倾角计算水平投影长度（为 true 时优先按 L_mod * cos(θ) 计算） */
    private Boolean calcProjByTilt = false;

    /** 单块组件东西向宽度 W_mod (m)，默认 1.134 m */
    @NotNull(message = "组件宽度不能为空")
    @DecimalMin(value = "0.0", inclusive = false, message = "组件宽度必须大于 0 m")
    private BigDecimal moduleWidthEw = new BigDecimal("1.134");

    /** 东西向组件间安装间距 s_ew (m)，默认 0.02 m (20 mm) */
    @NotNull(message = "东西向组件间安装间距不能为空")
    @DecimalMin(value = "0.0", message = "东西向组件间安装间距不能为负数")
    private BigDecimal moduleGapEw = new BigDecimal("0.02");

    /** 南北向前后排净行间距 d_row (m)，默认 2.46 m (2460 mm) */
    @NotNull(message = "南北向前后排净行间距不能为空")
    @DecimalMin(value = "0.0", message = "南北向前后排净行间距不能为负数")
    private BigDecimal rowSpacingNs = new BigDecimal("2.46");

    /** 单块组件额定功率 P_mod (W/块)，默认 650.0 W */
    @NotNull(message = "单块组件额定功率不能为空")
    @DecimalMin(value = "0.0", inclusive = false, message = "单块组件额定功率必须大于 0 W")
    private BigDecimal moduleRatedPowerW = new BigDecimal("650.0");

    // ==================== 2. 屋面障碍物避让扣减参数 ====================

    /** 方式 1：按块数直接核减的组件数量 N_deduct（默认 0） */
    @NotNull(message = "直接核减块数不能为空")
    @Min(value = 0, message = "障碍物核减块数不能小于 0")
    private Integer obstacleDeductionCount = 0;

    /** 方式 2：按矩阵坐标点选避让占用的组件坐标集合 (rowIndex, colIndex) */
    @Valid
    private List<ModuleSlot> disabledSlots = new ArrayList<>();

    // ==================== 3. 消纳角度约束参数 ====================

    /** 建筑消纳类型枚举，默认 NONE */
    @NotNull(message = "建筑消纳类型不能为空")
    private BuildingConsumptionType buildingConsumptionType = BuildingConsumptionType.NONE;

    /** 平均负荷获取模式：MANUAL（直接输入）或 SERIES_8760（对接 8760 小时序列） */
    private LoadDataMode loadDataMode = LoadDataMode.MANUAL;

    /** 模式 A：直接传入 9:00~16:00 平均负荷 (kW) */
    @DecimalMin(value = "0.0", message = "平均负荷不能为负数")
    private BigDecimal manualAvgLoadKw;

    /** 模式 B：所属项目 ID（对接系统 8760 负荷模块与项目级日历时使用） */
    private Long projectId = 1L;

    /** 模式 B：模拟/日历年份 */
    @Min(value = 1970, message = "年份不能早于 1970")
    @Max(value = 2100, message = "年份不能晚于 2100")
    private Integer simYear = 2026;

    /** 模式 B：系统 8760 数据源模式（CUSTOM_ARRAY / EXISTING_SERVICE / BUILTIN_STRATEGY） */
    private String hourlySeriesSource;

    /** 模式 B：关联的现有 8760 模拟任务 ID（可选，为空取项目最新任务） */
    private Long simTaskId;

    /** 模式 B：负荷单位缩放系数（例如表计按 W 存储需转 kW 时设 0.001，默认 1.0） */
    @DecimalMin(value = "0.0", inclusive = false, message = "负荷缩放系数必须大于 0")
    private BigDecimal loadScaleFactor = BigDecimal.ONE;

    /** 模式 B：是否叠加系统热泵负荷 (E列) */
    private Boolean includeHeatPumpLoad = false;

    /** 模式 B：是否叠加系统其他扩展负荷 (F列) */
    private Boolean includeOtherLoad = false;

    /** 模式 B：直接传入的全年 8760 小时负荷数组 (kW) */
    private List<Double> hourlyLoadsKw;

    /** 模式 B：对应的日历类型标记（支持 365/366 天按日或 8760 小时逐时：WORKDAY / NON_WORKDAY / VACATION） */
    private List<String> dayTypes;

    /** 模式 B：可选时间戳列表 */
    private List<String> timestamps;

    /** 模式 B：每日消纳时段口径模式，默认 [9, 15] 共 7 个整点小时段 */
    private TimeWindowMode timeWindowMode = TimeWindowMode.HOURLY_SLOTS_9_TO_15;

    /** 模式 B：自定义过滤起始小时（默认 9，优先于 timeWindowMode） */
    @Min(value = 0, message = "起始小时不能小于 0")
    @Max(value = 23, message = "起始小时不能大于 23")
    private Integer windowStartHour;

    /** 模式 B：自定义过滤结束小时（默认 15，可配置 15 或 16） */
    @Min(value = 0, message = "结束小时不能小于 0")
    @Max(value = 23, message = "结束小时不能大于 23")
    private Integer windowEndHour;

    // ==================== 4. 多栋楼屋面分批评估与合并参数 ====================

    /**
     * 多栋楼合并消纳校核模式：
     * UNIFIED_LOAD（默认：各栋楼分批算物理容量 -> 汇总总物理容量 -> 按项目总负荷统一校核消纳并分配）
     * INDEPENDENT_LOAD（各栋楼按各自消纳负荷上限独立校核 -> 推荐容量直接相加合并）
     */
    private String multiMergeMode = "UNIFIED_LOAD";

    /** 当前前端正在聚焦编辑/查看 CAD 图纸的楼栋 ID */
    private String activeBuildingId;

    /** 多栋楼屋面分批参数列表（为空时按单栋楼向后兼容评估；非空时执行多栋楼分批计算与合并） */
    @Valid
    private List<BuildingRoofItem> buildings;

    /** 可选：真实屋顶多边形轮廓顶点集合（局部平面坐标系，单位 m，原点为包络矩形西北角，x向东、y向南） */
    @Valid
    private List<PolygonVertex> roofPolygon;

    /**
     * 屋顶多边形局部平面顶点 (单位 m)
     */
    public static class PolygonVertex implements Serializable {
        private static final long serialVersionUID = 1L;

        @JsonProperty("xM")
        private Double xM;

        @JsonProperty("yM")
        private Double yM;

        public PolygonVertex() {}

        public PolygonVertex(Double xM, Double yM) {
            this.xM = xM;
            this.yM = yM;
        }

        @JsonProperty("xM")
        public Double getXM() { return xM; }

        @JsonProperty("xM")
        public void setXM(Double xM) { this.xM = xM; }

        @JsonProperty("yM")
        public Double getYM() { return yM; }

        @JsonProperty("yM")
        public void setYM(Double yM) { this.yM = yM; }
    }

    /**
     * 单栋建筑屋面评估配置项（用于一个项目包含多栋建筑屋面时分批计算后合并）
     */
    public static class BuildingRoofItem implements Serializable {
        private static final long serialVersionUID = 1L;

        private String buildingId;
        private String buildingName;
        private Boolean enabled = true;

        @DecimalMin(value = "0.0", inclusive = false, message = "屋顶东西向长度必须大于 0 m")
        private BigDecimal roofLengthEw = new BigDecimal("25.0");

        @DecimalMin(value = "0.0", inclusive = false, message = "屋顶南北向宽度必须大于 0 m")
        private BigDecimal roofWidthNs = new BigDecimal("10.0");

        @DecimalMin(value = "0.8", message = "组件距女儿墙最小边距不得小于 0.8 m (800 mm)")
        private BigDecimal parapetDistance = new BigDecimal("0.8");

        @DecimalMin(value = "0.8", message = "东西向组件距女儿墙最小边距不得小于 0.8 m (800 mm)")
        private BigDecimal parapetDistanceEw;

        @DecimalMin(value = "0.8", message = "南北向组件距女儿墙最小边距不得小于 0.8 m (800 mm)")
        private BigDecimal parapetDistanceNs;

        @DecimalMin(value = "0.0", inclusive = false, message = "组件实际长度必须大于 0 m")
        private BigDecimal moduleActualLength = new BigDecimal("2.382");

        @DecimalMin(value = "0.0", inclusive = false, message = "组件南北向水平投影长度必须大于 0 m")
        private BigDecimal moduleProjLengthNs = new BigDecimal("2.24");

        @DecimalMin(value = "0.0", message = "组件倾角不能小于 0°")
        @DecimalMax(value = "89.9", message = "组件倾角必须小于 90°")
        private BigDecimal tiltAngleDeg;

        private Boolean calcProjByTilt = false;

        @DecimalMin(value = "0.0", inclusive = false, message = "组件宽度必须大于 0 m")
        private BigDecimal moduleWidthEw = new BigDecimal("1.134");

        @DecimalMin(value = "0.0", message = "东西向组件间安装间距不能为负数")
        private BigDecimal moduleGapEw = new BigDecimal("0.02");

        @DecimalMin(value = "0.0", message = "南北向前后排净行间距不能为负数")
        private BigDecimal rowSpacingNs = new BigDecimal("2.46");

        @DecimalMin(value = "0.0", inclusive = false, message = "单块组件额定功率必须大于 0 W")
        private BigDecimal moduleRatedPowerW = new BigDecimal("650.0");

        @Min(value = 0, message = "障碍物核减块数不能小于 0")
        private Integer obstacleDeductionCount = 0;

        @Valid
        private List<ModuleSlot> disabledSlots = new ArrayList<>();

        /** INDEPENDENT_LOAD 模式下该栋楼独立消纳类型（可选） */
        private BuildingConsumptionType buildingConsumptionType;

        /** INDEPENDENT_LOAD 模式下该栋楼独立 9~16 点均荷 (kW) */
        @DecimalMin(value = "0.0", message = "平均负荷不能为负数")
        private BigDecimal manualAvgLoadKw;

        private String remark;

        @Valid
        private List<PolygonVertex> roofPolygon;

        public String getBuildingId() { return buildingId; }
        public void setBuildingId(String buildingId) { this.buildingId = buildingId; }
        public String getBuildingName() { return buildingName; }
        public void setBuildingName(String buildingName) { this.buildingName = buildingName; }
        public Boolean getEnabled() { return enabled; }
        public void setEnabled(Boolean enabled) { this.enabled = enabled; }
        public BigDecimal getRoofLengthEw() { return roofLengthEw; }
        public void setRoofLengthEw(BigDecimal roofLengthEw) { this.roofLengthEw = roofLengthEw; }
        public BigDecimal getRoofWidthNs() { return roofWidthNs; }
        public void setRoofWidthNs(BigDecimal roofWidthNs) { this.roofWidthNs = roofWidthNs; }
        public BigDecimal getParapetDistance() { return parapetDistance; }
        public void setParapetDistance(BigDecimal parapetDistance) { this.parapetDistance = parapetDistance; }
        public BigDecimal getParapetDistanceEw() { return parapetDistanceEw; }
        public void setParapetDistanceEw(BigDecimal parapetDistanceEw) { this.parapetDistanceEw = parapetDistanceEw; }
        public BigDecimal getParapetDistanceNs() { return parapetDistanceNs; }
        public void setParapetDistanceNs(BigDecimal parapetDistanceNs) { this.parapetDistanceNs = parapetDistanceNs; }
        public BigDecimal getModuleActualLength() { return moduleActualLength; }
        public void setModuleActualLength(BigDecimal moduleActualLength) { this.moduleActualLength = moduleActualLength; }
        public BigDecimal getModuleProjLengthNs() { return moduleProjLengthNs; }
        public void setModuleProjLengthNs(BigDecimal moduleProjLengthNs) { this.moduleProjLengthNs = moduleProjLengthNs; }
        public BigDecimal getTiltAngleDeg() { return tiltAngleDeg; }
        public void setTiltAngleDeg(BigDecimal tiltAngleDeg) { this.tiltAngleDeg = tiltAngleDeg; }
        public Boolean getCalcProjByTilt() { return calcProjByTilt; }
        public void setCalcProjByTilt(Boolean calcProjByTilt) { this.calcProjByTilt = calcProjByTilt; }
        public BigDecimal getModuleWidthEw() { return moduleWidthEw; }
        public void setModuleWidthEw(BigDecimal moduleWidthEw) { this.moduleWidthEw = moduleWidthEw; }
        public BigDecimal getModuleGapEw() { return moduleGapEw; }
        public void setModuleGapEw(BigDecimal moduleGapEw) { this.moduleGapEw = moduleGapEw; }
        public BigDecimal getRowSpacingNs() { return rowSpacingNs; }
        public void setRowSpacingNs(BigDecimal rowSpacingNs) { this.rowSpacingNs = rowSpacingNs; }
        public BigDecimal getModuleRatedPowerW() { return moduleRatedPowerW; }
        public void setModuleRatedPowerW(BigDecimal moduleRatedPowerW) { this.moduleRatedPowerW = moduleRatedPowerW; }
        public Integer getObstacleDeductionCount() { return obstacleDeductionCount; }
        public void setObstacleDeductionCount(Integer obstacleDeductionCount) { this.obstacleDeductionCount = obstacleDeductionCount; }
        public List<ModuleSlot> getDisabledSlots() { return disabledSlots; }
        public void setDisabledSlots(List<ModuleSlot> disabledSlots) { this.disabledSlots = disabledSlots; }
        public BuildingConsumptionType getBuildingConsumptionType() { return buildingConsumptionType; }
        public void setBuildingConsumptionType(BuildingConsumptionType buildingConsumptionType) { this.buildingConsumptionType = buildingConsumptionType; }
        public BigDecimal getManualAvgLoadKw() { return manualAvgLoadKw; }
        public void setManualAvgLoadKw(BigDecimal manualAvgLoadKw) { this.manualAvgLoadKw = manualAvgLoadKw; }
        public String getRemark() { return remark; }
        public void setRemark(String remark) { this.remark = remark; }
        public List<PolygonVertex> getRoofPolygon() { return roofPolygon; }
        public void setRoofPolygon(List<PolygonVertex> roofPolygon) { this.roofPolygon = roofPolygon; }
    }

    /**
     * 被障碍物占用的组件矩阵坐标 (0-based rowIndex, colIndex)
     */
    public static class ModuleSlot implements Serializable {
        private static final long serialVersionUID = 1L;

        @NotNull(message = "组件行索引不能为空")
        @Min(value = 0, message = "行索引不能小于 0")
        private Integer rowIndex;

        @NotNull(message = "组件列索引不能为空")
        @Min(value = 0, message = "列索引不能小于 0")
        private Integer colIndex;

        /** 障碍物类型说明：排风扇 / 空调外机 / 透气孔 / 障碍物 */
        private String obstacleType = "排风扇/空调";

        public ModuleSlot() {}

        public ModuleSlot(Integer rowIndex, Integer colIndex) {
            this.rowIndex = rowIndex;
            this.colIndex = colIndex;
        }

        public ModuleSlot(Integer rowIndex, Integer colIndex, String obstacleType) {
            this.rowIndex = rowIndex;
            this.colIndex = colIndex;
            if (obstacleType != null && !obstacleType.trim().isEmpty()) {
                this.obstacleType = obstacleType.trim();
            }
        }

        public Integer getRowIndex() { return rowIndex; }
        public void setRowIndex(Integer rowIndex) { this.rowIndex = rowIndex; }
        public Integer getColIndex() { return colIndex; }
        public void setColIndex(Integer colIndex) { this.colIndex = colIndex; }
        public String getObstacleType() { return obstacleType; }
        public void setObstacleType(String obstacleType) { this.obstacleType = obstacleType; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ModuleSlot)) return false;
            ModuleSlot that = (ModuleSlot) o;
            return Objects.equals(rowIndex, that.rowIndex) && Objects.equals(colIndex, that.colIndex);
        }

        @Override
        public int hashCode() {
            return Objects.hash(rowIndex, colIndex);
        }
    }

    public BigDecimal getRoofLengthEw() { return roofLengthEw; }
    public void setRoofLengthEw(BigDecimal roofLengthEw) { this.roofLengthEw = roofLengthEw; }

    public BigDecimal getRoofWidthNs() { return roofWidthNs; }
    public void setRoofWidthNs(BigDecimal roofWidthNs) { this.roofWidthNs = roofWidthNs; }

    public BigDecimal getParapetDistance() { return parapetDistance; }
    public void setParapetDistance(BigDecimal parapetDistance) { this.parapetDistance = parapetDistance; }

    public BigDecimal getParapetDistanceEw() { return parapetDistanceEw; }
    public void setParapetDistanceEw(BigDecimal parapetDistanceEw) { this.parapetDistanceEw = parapetDistanceEw; }

    public BigDecimal getParapetDistanceNs() { return parapetDistanceNs; }
    public void setParapetDistanceNs(BigDecimal parapetDistanceNs) { this.parapetDistanceNs = parapetDistanceNs; }

    public BigDecimal getModuleActualLength() { return moduleActualLength; }
    public void setModuleActualLength(BigDecimal moduleActualLength) { this.moduleActualLength = moduleActualLength; }

    public BigDecimal getModuleProjLengthNs() { return moduleProjLengthNs; }
    public void setModuleProjLengthNs(BigDecimal moduleProjLengthNs) {
        this.moduleProjLengthNs = moduleProjLengthNs;
        this.moduleProjLengthExplicitlySet = (moduleProjLengthNs != null);
    }

    public boolean isModuleProjLengthExplicitlySet() { return moduleProjLengthExplicitlySet; }

    public BigDecimal getTiltAngleDeg() { return tiltAngleDeg; }
    public void setTiltAngleDeg(BigDecimal tiltAngleDeg) { this.tiltAngleDeg = tiltAngleDeg; }

    public Boolean getCalcProjByTilt() { return calcProjByTilt; }
    public void setCalcProjByTilt(Boolean calcProjByTilt) { this.calcProjByTilt = calcProjByTilt; }

    public BigDecimal getModuleWidthEw() { return moduleWidthEw; }
    public void setModuleWidthEw(BigDecimal moduleWidthEw) { this.moduleWidthEw = moduleWidthEw; }

    public BigDecimal getModuleGapEw() { return moduleGapEw; }
    public void setModuleGapEw(BigDecimal moduleGapEw) { this.moduleGapEw = moduleGapEw; }

    public BigDecimal getRowSpacingNs() { return rowSpacingNs; }
    public void setRowSpacingNs(BigDecimal rowSpacingNs) { this.rowSpacingNs = rowSpacingNs; }

    public BigDecimal getModuleRatedPowerW() { return moduleRatedPowerW; }
    public void setModuleRatedPowerW(BigDecimal moduleRatedPowerW) { this.moduleRatedPowerW = moduleRatedPowerW; }

    public Integer getObstacleDeductionCount() { return obstacleDeductionCount; }
    public void setObstacleDeductionCount(Integer obstacleDeductionCount) { this.obstacleDeductionCount = obstacleDeductionCount; }

    public List<ModuleSlot> getDisabledSlots() { return disabledSlots; }
    public void setDisabledSlots(List<ModuleSlot> disabledSlots) { this.disabledSlots = disabledSlots; }

    public BuildingConsumptionType getBuildingConsumptionType() { return buildingConsumptionType; }
    public void setBuildingConsumptionType(BuildingConsumptionType buildingConsumptionType) { this.buildingConsumptionType = buildingConsumptionType; }

    public LoadDataMode getLoadDataMode() { return loadDataMode; }
    public void setLoadDataMode(LoadDataMode loadDataMode) { this.loadDataMode = loadDataMode; }

    public BigDecimal getManualAvgLoadKw() { return manualAvgLoadKw; }
    public void setManualAvgLoadKw(BigDecimal manualAvgLoadKw) { this.manualAvgLoadKw = manualAvgLoadKw; }

    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }

    public Integer getSimYear() { return simYear; }
    public void setSimYear(Integer simYear) { this.simYear = simYear; }

    public String getHourlySeriesSource() { return hourlySeriesSource; }
    public void setHourlySeriesSource(String hourlySeriesSource) { this.hourlySeriesSource = hourlySeriesSource; }

    public Long getSimTaskId() { return simTaskId; }
    public void setSimTaskId(Long simTaskId) { this.simTaskId = simTaskId; }

    public BigDecimal getLoadScaleFactor() { return loadScaleFactor; }
    public void setLoadScaleFactor(BigDecimal loadScaleFactor) { this.loadScaleFactor = loadScaleFactor; }

    public Boolean getIncludeHeatPumpLoad() { return includeHeatPumpLoad; }
    public void setIncludeHeatPumpLoad(Boolean includeHeatPumpLoad) { this.includeHeatPumpLoad = includeHeatPumpLoad; }

    public Boolean getIncludeOtherLoad() { return includeOtherLoad; }
    public void setIncludeOtherLoad(Boolean includeOtherLoad) { this.includeOtherLoad = includeOtherLoad; }

    public List<Double> getHourlyLoadsKw() { return hourlyLoadsKw; }
    public void setHourlyLoadsKw(List<Double> hourlyLoadsKw) { this.hourlyLoadsKw = hourlyLoadsKw; }

    public List<String> getDayTypes() { return dayTypes; }
    public void setDayTypes(List<String> dayTypes) { this.dayTypes = dayTypes; }

    public List<String> getTimestamps() { return timestamps; }
    public void setTimestamps(List<String> timestamps) { this.timestamps = timestamps; }

    public TimeWindowMode getTimeWindowMode() { return timeWindowMode; }
    public void setTimeWindowMode(TimeWindowMode timeWindowMode) { this.timeWindowMode = timeWindowMode; }

    public Integer getWindowStartHour() { return windowStartHour; }
    public void setWindowStartHour(Integer windowStartHour) { this.windowStartHour = windowStartHour; }

    public Integer getWindowEndHour() { return windowEndHour; }
    public void setWindowEndHour(Integer windowEndHour) { this.windowEndHour = windowEndHour; }

    public String getMultiMergeMode() { return multiMergeMode; }
    public void setMultiMergeMode(String multiMergeMode) { this.multiMergeMode = multiMergeMode; }

    public String getActiveBuildingId() { return activeBuildingId; }
    public void setActiveBuildingId(String activeBuildingId) { this.activeBuildingId = activeBuildingId; }

    public List<BuildingRoofItem> getBuildings() { return buildings; }
    public void setBuildings(List<BuildingRoofItem> buildings) { this.buildings = buildings; }

    public List<PolygonVertex> getRoofPolygon() { return roofPolygon; }
    public void setRoofPolygon(List<PolygonVertex> roofPolygon) { this.roofPolygon = roofPolygon; }
}
