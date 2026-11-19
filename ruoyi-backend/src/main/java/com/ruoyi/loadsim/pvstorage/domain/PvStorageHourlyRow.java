package com.ruoyi.loadsim.pvstorage.domain;

import java.io.Serializable;

/**
 * 8760 小时逐时仿真单行明细（完整对应原 Excel 25 列 A~Y + Z + AE + 光伏收益）
 */
public class PvStorageHourlyRow implements Serializable {
    private static final long serialVersionUID = 1L;

    private int hourOfYear;        // 0..8759
    private String timestamp;      // A: yyyy-MM-dd HH:mm:ss
    private String periodType;     // B: 尖峰/峰/平/谷/深谷
    private double tariff;         // C: 电价 (元/kWh)
    private double baseLoad;       // D: 日常基础负荷有功 (kW)
    private double heatPumpLoad;   // E: 热泵运行负荷 (kW)
    private double otherLoad;      // F: 其他负荷 (kW)
    private double totalLoad;      // G: 总负荷 (kW)
    private boolean overload;      // H: 是否超载
    private double pvPower;        // I/AD: 实际光伏发电功率 (kW)
    private double overloadPower;  // J: 超载功率 (kW)
    private double pvDirectToLoad; // K: 光伏直供负荷功率 (kW)
    private double pvSurplus;      // L: 光伏余电 (kW)
    private double pvToEssCharge;  // M: 光伏余电给储能充电 (kW)
    private double pvCurtailment;  // N: 光伏弃电功率 (kW)
    private double netLoadAfterPv; // O: 光伏直供后负荷还需功率 (kW)
    private double overloadEssDischarge;      // P: 超载削峰放电 (kW)
    private double peakArbitrageEssDischarge; // Q: 高电价套利放电 (kW)
    private double transformerMargin;         // R: 变压器富余容量 (kW)
    private double gridToEssCharge;           // S: 低谷电网给储能充电 (kW)
    private double totalEssCharge;            // T: 储能总充电功率 (kW)
    private double currentSocKwh;             // U: 当前小时初储能电量 (kWh)
    private double gridActualSupply;          // V: 电网实际供电功率 (kW)
    private double powerShortage;             // W: 缺电功率 (kW)
    private double essHourlyRevenue;          // X: 储能单小时直接收益 (元)
    private double evChargerAvailablePower;   // Y: 最后可供充电桩负荷 (kW)
    private int peakFlag;                     // Z: 时段标志 (2/1/0/-1/-2)
    private double pvRawBaseline;             // AE: 187kWp 原始基准出力 (kW)
    private double pvHourlyRevenue;           // 光伏单小时分账收益 (元)
    private double baselineGridCostYuan;      // 无光储基准电网电费 (元) = G * C
    private double actualGridCostYuan;        // 有光储实付电网电费 (元) = V * C
    private double actualBillSavedYuan;       // 实省电费总账 (元) = (G - V) * C

    public int getHourOfYear() { return hourOfYear; }
    public void setHourOfYear(int hourOfYear) { this.hourOfYear = hourOfYear; }
    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }
    public String getPeriodType() { return periodType; }
    public void setPeriodType(String periodType) { this.periodType = periodType; }
    public double getTariff() { return tariff; }
    public void setTariff(double tariff) { this.tariff = tariff; }
    public double getBaseLoad() { return baseLoad; }
    public void setBaseLoad(double baseLoad) { this.baseLoad = baseLoad; }
    public double getHeatPumpLoad() { return heatPumpLoad; }
    public void setHeatPumpLoad(double heatPumpLoad) { this.heatPumpLoad = heatPumpLoad; }
    public double getOtherLoad() { return otherLoad; }
    public void setOtherLoad(double otherLoad) { this.otherLoad = otherLoad; }
    public double getTotalLoad() { return totalLoad; }
    public void setTotalLoad(double totalLoad) { this.totalLoad = totalLoad; }
    public boolean isOverload() { return overload; }
    public void setOverload(boolean overload) { this.overload = overload; }
    public double getPvPower() { return pvPower; }
    public void setPvPower(double pvPower) { this.pvPower = pvPower; }
    public double getOverloadPower() { return overloadPower; }
    public void setOverloadPower(double overloadPower) { this.overloadPower = overloadPower; }
    public double getPvDirectToLoad() { return pvDirectToLoad; }
    public void setPvDirectToLoad(double pvDirectToLoad) { this.pvDirectToLoad = pvDirectToLoad; }
    public double getPvSurplus() { return pvSurplus; }
    public void setPvSurplus(double pvSurplus) { this.pvSurplus = pvSurplus; }
    public double getPvToEssCharge() { return pvToEssCharge; }
    public void setPvToEssCharge(double pvToEssCharge) { this.pvToEssCharge = pvToEssCharge; }
    public double getPvCurtailment() { return pvCurtailment; }
    public void setPvCurtailment(double pvCurtailment) { this.pvCurtailment = pvCurtailment; }
    public double getNetLoadAfterPv() { return netLoadAfterPv; }
    public void setNetLoadAfterPv(double netLoadAfterPv) { this.netLoadAfterPv = netLoadAfterPv; }
    public double getOverloadEssDischarge() { return overloadEssDischarge; }
    public void setOverloadEssDischarge(double overloadEssDischarge) { this.overloadEssDischarge = overloadEssDischarge; }
    public double getPeakArbitrageEssDischarge() { return peakArbitrageEssDischarge; }
    public void setPeakArbitrageEssDischarge(double peakArbitrageEssDischarge) { this.peakArbitrageEssDischarge = peakArbitrageEssDischarge; }
    public double getTransformerMargin() { return transformerMargin; }
    public void setTransformerMargin(double transformerMargin) { this.transformerMargin = transformerMargin; }
    public double getGridToEssCharge() { return gridToEssCharge; }
    public void setGridToEssCharge(double gridToEssCharge) { this.gridToEssCharge = gridToEssCharge; }
    public double getTotalEssCharge() { return totalEssCharge; }
    public void setTotalEssCharge(double totalEssCharge) { this.totalEssCharge = totalEssCharge; }
    public double getCurrentSocKwh() { return currentSocKwh; }
    public void setCurrentSocKwh(double currentSocKwh) { this.currentSocKwh = currentSocKwh; }
    public double getGridActualSupply() { return gridActualSupply; }
    public void setGridActualSupply(double gridActualSupply) { this.gridActualSupply = gridActualSupply; }
    public double getPowerShortage() { return powerShortage; }
    public void setPowerShortage(double powerShortage) { this.powerShortage = powerShortage; }
    public double getEssHourlyRevenue() { return essHourlyRevenue; }
    public void setEssHourlyRevenue(double essHourlyRevenue) { this.essHourlyRevenue = essHourlyRevenue; }
    public double getEvChargerAvailablePower() { return evChargerAvailablePower; }
    public void setEvChargerAvailablePower(double evChargerAvailablePower) { this.evChargerAvailablePower = evChargerAvailablePower; }
    public int getPeakFlag() { return peakFlag; }
    public void setPeakFlag(int peakFlag) { this.peakFlag = peakFlag; }
    public double getPvRawBaseline() { return pvRawBaseline; }
    public void setPvRawBaseline(double pvRawBaseline) { this.pvRawBaseline = pvRawBaseline; }
    public double getPvHourlyRevenue() { return pvHourlyRevenue; }
    public void setPvHourlyRevenue(double pvHourlyRevenue) { this.pvHourlyRevenue = pvHourlyRevenue; }
    public double getBaselineGridCostYuan() { return baselineGridCostYuan; }
    public void setBaselineGridCostYuan(double baselineGridCostYuan) { this.baselineGridCostYuan = baselineGridCostYuan; }
    public double getActualGridCostYuan() { return actualGridCostYuan; }
    public void setActualGridCostYuan(double actualGridCostYuan) { this.actualGridCostYuan = actualGridCostYuan; }
    public double getActualBillSavedYuan() { return actualBillSavedYuan; }
    public void setActualBillSavedYuan(double actualBillSavedYuan) { this.actualBillSavedYuan = actualBillSavedYuan; }
}
