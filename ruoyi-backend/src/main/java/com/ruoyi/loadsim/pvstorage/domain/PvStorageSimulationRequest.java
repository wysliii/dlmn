package com.ruoyi.loadsim.pvstorage.domain;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 光伏+储能+多源负荷 8760 小时仿真与 365 天外推请求 DTO
 */
public class PvStorageSimulationRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long projectId = 1L;
    private Integer simYear = 2026;

    // ==================== 硬件与容量参数 ====================
    /** AB2: 储能额定容量 E_max (kWh)，无储能填 0 */
    private Double essMaxCapacity = 0.0;
    /** AB3: 储能最小预留电量 E_min (kWh) */
    private Double essMinReserve = 0.0;
    /** AB4: 储能初始电量 E_init (kWh) */
    private Double essInitSocKwh = 20.0;
    /** AB5: 最大充电功率 P_ch_max (kW) */
    private Double essMaxChargePower = 400.0;
    /** AB6: 最大放电功率 P_dis_max (kW) */
    private Double essMaxDischargePower = 400.0;
    /** AB7: 充电效率 η_ch */
    private Double essChargeEff = 0.95;
    /** AB8: 放电效率 η_dis */
    private Double essDischargeEff = 0.92;
    /** AB9: 变压器实际功率上限 P_tr (kW) */
    private Double transformerPower = 1152.0;
    /** AB10: 光伏装机容量 P_pv_cap (kWp) */
    private Double pvInstalledCap = 187.0;
    /** 原始基准曲线对应的装机容量 (kWp) */
    private Double pvBaseCapRef = 187.0;

    // ==================== 负荷源与光伏基准源配置 ====================
    /** D列（日常基础负荷）：默认 EXISTING_SERVICE */
    private SourceConfig baseLoadSource = new SourceConfig("EXISTING_SERVICE");
    /** E列（热泵运行负荷）：默认 BUILTIN_STRATEGY */
    private SourceConfig heatPumpSource = new SourceConfig("BUILTIN_STRATEGY");
    /** F列（其他扩展负荷列表）：支持挂载 0 个或多个扩展负荷源 */
    private List<ExtLoadSource> otherLoadSources = new ArrayList<>();
    /** AE列（光伏基准出力）：默认 BUILTIN_STRATEGY */
    private SourceConfig pvBaselineSource = new SourceConfig("BUILTIN_STRATEGY");

    // ==================== 收益计费模式 ====================
    /** X列公式开关：false=8760模式 ((P+Q)-S)*C；true=计算表模式 ((P+Q)-(S+M))*C */
    private Boolean essRevenueIncludePvCharge = false;
    /**
     * 光伏/储能分账计费口径：
     * MARGINAL（默认推荐：光伏记直供 K*C，储能记 ((P+Q)-S)*C，两者相加严格等于实省电费 (G-V)*C）
     * EXCEL_TRANSFER（计算表内部转结：光伏记 (K+M)*C，储能记 ((P+Q)-(S+M))*C，两者相加等于实省电费）
     * EXCEL_8760_GROSS（原8760表对照：光伏记 (K+M)*C，储能记 ((P+Q)-S)*C，合计数含 M*C 重复项）
     */
    private String accountingMode;

    // ==================== 样本日模式与可配置规则 ====================
    /** 样本日模式时间戳列表（如 ["2026-01-01 00:00:00", ...]），为空则按全年 8760 小时运行 */
    private List<String> timestamps;
    /** 可选：自定义分时电价配置（为空时使用默认 10kV 配置） */
    private TouTariffConfig tariffConfig;
    /** 可选：自定义热泵 12 时段策略配置（为空时使用默认 54+50*N 配置） */
    private HeatPumpStrategyConfig heatPumpConfig;
    /** 可选：节假日覆盖 Map<yyyy-MM-dd, WORKDAY|NON_WORKDAY> */
    private Map<String, String> holidayOverrides;

    // ==================== 查询分页控制 ====================
    private Integer pageNum = 1;
    private Integer pageSize = 100;
    private Boolean returnAllHourly = false;

    public static class SourceConfig implements Serializable {
        private static final long serialVersionUID = 1L;
        /** EXISTING_SERVICE / BUILTIN_STRATEGY / FILE_UPLOAD / PENDING_ZERO */
        private String sourceMode;
        /** 若关联现有模拟任务，可指定 taskId（为空则取项目最新任务） */
        private Long simTaskId;
        /** 若关联分类保存的时序数据集 (load_categorized_dataset)，可指定 datasetId */
        private Long datasetId;
        /** 单位缩放系数（如现有表计为 W 而测算为 kW 时可设 0.001，默认 1.0） */
        private Double scaleFactor = 1.0;
        /** FILE_UPLOAD 模式下上传或粘贴的逐时数值序列 */
        private List<Double> customSeries;
        /** FILE_UPLOAD 模式下对应的逐时时间戳序列（用于按 月/日 时:00 精确匹配） */
        private List<String> customTimestamps;
        /** BUILTIN_STRATEGY 模式下的内置曲线参数（支持 D列/F列 24h曲线 与 AE列 光伏辐照参数） */
        private BuiltinCurveParams builtinParams;
        /** 可选：目标年总电量等比例校准值 (kWh)，> 0 时对全年 8760 序列按目标总电量等比例缩放 */
        private Double targetAnnualEnergyKwh;

        public SourceConfig() {}
        public SourceConfig(String sourceMode) { this.sourceMode = sourceMode; }

        public String getSourceMode() { return sourceMode; }
        public void setSourceMode(String sourceMode) { this.sourceMode = sourceMode; }
        public Long getSimTaskId() { return simTaskId; }
        public void setSimTaskId(Long simTaskId) { this.simTaskId = simTaskId; }
        public Long getDatasetId() { return datasetId; }
        public void setDatasetId(Long datasetId) { this.datasetId = datasetId; }
        public Double getScaleFactor() { return scaleFactor; }
        public void setScaleFactor(Double scaleFactor) { this.scaleFactor = scaleFactor; }
        public List<Double> getCustomSeries() { return customSeries; }
        public void setCustomSeries(List<Double> customSeries) { this.customSeries = customSeries; }
        public List<String> getCustomTimestamps() { return customTimestamps; }
        public void setCustomTimestamps(List<String> customTimestamps) { this.customTimestamps = customTimestamps; }
        public BuiltinCurveParams getBuiltinParams() { return builtinParams; }
        public void setBuiltinParams(BuiltinCurveParams builtinParams) { this.builtinParams = builtinParams; }
        public Double getTargetAnnualEnergyKwh() { return targetAnnualEnergyKwh; }
        public void setTargetAnnualEnergyKwh(Double targetAnnualEnergyKwh) { this.targetAnnualEnergyKwh = targetAnnualEnergyKwh; }
    }

    /**
     * 内置曲线参数配置（用于 D列基础负荷 / F列扩展负荷 / AE列光伏基准曲线）
     */
    public static class BuiltinCurveParams implements Serializable {
        private static final long serialVersionUID = 1L;
        /** 工作日 24 小时典型负荷 (kW) */
        private double[] workdayProfile24h;
        /** 非工作日 24 小时典型负荷 (kW) */
        private double[] nonWorkdayProfile24h;

        /** AE列 光伏内置曲线参数 */
        private Double pvPeakRatio = 0.72;
        private Double pvSeasonBase = 0.78;
        private Double pvSeasonAmp = 0.17;
        private Double pvWeatherBase = 0.82;
        private Double pvWeatherAmp = 0.14;
        private Double pvBellExp = 1.35;
        private Double pvSunriseBase = 6.5;
        private Double pvSunsetBase = 18.0;

        public double[] getWorkdayProfile24h() { return workdayProfile24h; }
        public void setWorkdayProfile24h(double[] workdayProfile24h) { this.workdayProfile24h = workdayProfile24h; }
        public double[] getNonWorkdayProfile24h() { return nonWorkdayProfile24h; }
        public void setNonWorkdayProfile24h(double[] nonWorkdayProfile24h) { this.nonWorkdayProfile24h = nonWorkdayProfile24h; }
        public Double getPvPeakRatio() { return pvPeakRatio; }
        public void setPvPeakRatio(Double pvPeakRatio) { this.pvPeakRatio = pvPeakRatio; }
        public Double getPvSeasonBase() { return pvSeasonBase; }
        public void setPvSeasonBase(Double pvSeasonBase) { this.pvSeasonBase = pvSeasonBase; }
        public Double getPvSeasonAmp() { return pvSeasonAmp; }
        public void setPvSeasonAmp(Double pvSeasonAmp) { this.pvSeasonAmp = pvSeasonAmp; }
        public Double getPvWeatherBase() { return pvWeatherBase; }
        public void setPvWeatherBase(Double pvWeatherBase) { this.pvWeatherBase = pvWeatherBase; }
        public Double getPvWeatherAmp() { return pvWeatherAmp; }
        public void setPvWeatherAmp(Double pvWeatherAmp) { this.pvWeatherAmp = pvWeatherAmp; }
        public Double getPvBellExp() { return pvBellExp; }
        public void setPvBellExp(Double pvBellExp) { this.pvBellExp = pvBellExp; }
        public Double getPvSunriseBase() { return pvSunriseBase; }
        public void setPvSunriseBase(Double pvSunriseBase) { this.pvSunriseBase = pvSunriseBase; }
        public Double getPvSunsetBase() { return pvSunsetBase; }
        public void setPvSunsetBase(Double pvSunsetBase) { this.pvSunsetBase = pvSunsetBase; }
    }

    public static class ExtLoadSource extends SourceConfig {
        private static final long serialVersionUID = 1L;
        private String providerCode;
        private String name;
        private Boolean enabled = true;

        public String getProviderCode() { return providerCode; }
        public void setProviderCode(String providerCode) { this.providerCode = providerCode; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public Boolean getEnabled() { return enabled; }
        public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    }

    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Integer getSimYear() { return simYear; }
    public void setSimYear(Integer simYear) { this.simYear = simYear; }
    public Double getEssMaxCapacity() { return essMaxCapacity; }
    public void setEssMaxCapacity(Double essMaxCapacity) { this.essMaxCapacity = essMaxCapacity; }
    public Double getEssMinReserve() { return essMinReserve; }
    public void setEssMinReserve(Double essMinReserve) { this.essMinReserve = essMinReserve; }
    public Double getEssInitSocKwh() { return essInitSocKwh; }
    public void setEssInitSocKwh(Double essInitSocKwh) { this.essInitSocKwh = essInitSocKwh; }
    public Double getEssMaxChargePower() { return essMaxChargePower; }
    public void setEssMaxChargePower(Double essMaxChargePower) { this.essMaxChargePower = essMaxChargePower; }
    public Double getEssMaxDischargePower() { return essMaxDischargePower; }
    public void setEssMaxDischargePower(Double essMaxDischargePower) { this.essMaxDischargePower = essMaxDischargePower; }
    public Double getEssChargeEff() { return essChargeEff; }
    public void setEssChargeEff(Double essChargeEff) { this.essChargeEff = essChargeEff; }
    public Double getEssDischargeEff() { return essDischargeEff; }
    public void setEssDischargeEff(Double essDischargeEff) { this.essDischargeEff = essDischargeEff; }
    public Double getTransformerPower() { return transformerPower; }
    public void setTransformerPower(Double transformerPower) { this.transformerPower = transformerPower; }
    public Double getPvInstalledCap() { return pvInstalledCap; }
    public void setPvInstalledCap(Double pvInstalledCap) { this.pvInstalledCap = pvInstalledCap; }
    public Double getPvBaseCapRef() { return pvBaseCapRef; }
    public void setPvBaseCapRef(Double pvBaseCapRef) { this.pvBaseCapRef = pvBaseCapRef; }
    public SourceConfig getBaseLoadSource() { return baseLoadSource; }
    public void setBaseLoadSource(SourceConfig baseLoadSource) { this.baseLoadSource = baseLoadSource; }
    public SourceConfig getHeatPumpSource() { return heatPumpSource; }
    public void setHeatPumpSource(SourceConfig heatPumpSource) { this.heatPumpSource = heatPumpSource; }
    public List<ExtLoadSource> getOtherLoadSources() { return otherLoadSources; }
    public void setOtherLoadSources(List<ExtLoadSource> otherLoadSources) { this.otherLoadSources = otherLoadSources; }
    public SourceConfig getPvBaselineSource() { return pvBaselineSource; }
    public void setPvBaselineSource(SourceConfig pvBaselineSource) { this.pvBaselineSource = pvBaselineSource; }
    public Boolean getEssRevenueIncludePvCharge() { return essRevenueIncludePvCharge; }
    public void setEssRevenueIncludePvCharge(Boolean essRevenueIncludePvCharge) { this.essRevenueIncludePvCharge = essRevenueIncludePvCharge; }
    public String getAccountingMode() { return accountingMode; }
    public void setAccountingMode(String accountingMode) { this.accountingMode = accountingMode; }

    /**
     * 解析实际生效的分账口径（默认 MARGINAL；未显式传 accountingMode 时按 essRevenueIncludePvCharge 向后兼容映射）
     */
    public String resolveEffectiveAccountingMode() {
        if (accountingMode != null && !accountingMode.trim().isEmpty()) {
            String m = accountingMode.trim().toUpperCase();
            if ("MARGINAL".equals(m) || "EXCEL_TRANSFER".equals(m) || "EXCEL_8760_GROSS".equals(m)) {
                return m;
            }
        }
        if (Boolean.TRUE.equals(essRevenueIncludePvCharge)) {
            return "EXCEL_TRANSFER";
        }
        return "MARGINAL";
    }
    public List<String> getTimestamps() { return timestamps; }
    public void setTimestamps(List<String> timestamps) { this.timestamps = timestamps; }
    public TouTariffConfig getTariffConfig() { return tariffConfig; }
    public void setTariffConfig(TouTariffConfig tariffConfig) { this.tariffConfig = tariffConfig; }
    public HeatPumpStrategyConfig getHeatPumpConfig() { return heatPumpConfig; }
    public void setHeatPumpConfig(HeatPumpStrategyConfig heatPumpConfig) { this.heatPumpConfig = heatPumpConfig; }
    public Map<String, String> getHolidayOverrides() { return holidayOverrides; }
    public void setHolidayOverrides(Map<String, String> holidayOverrides) { this.holidayOverrides = holidayOverrides; }
    public Integer getPageNum() { return pageNum; }
    public void setPageNum(Integer pageNum) { this.pageNum = pageNum; }
    public Integer getPageSize() { return pageSize; }
    public void setPageSize(Integer pageSize) { this.pageSize = pageSize; }
    public Boolean getReturnAllHourly() { return returnAllHourly; }
    public void setReturnAllHourly(Boolean returnAllHourly) { this.returnAllHourly = returnAllHourly; }
}
