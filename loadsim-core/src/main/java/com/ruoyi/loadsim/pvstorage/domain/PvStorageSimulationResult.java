package com.ruoyi.loadsim.pvstorage.domain;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 光伏+储能+多源负荷 8760 仿真与 365 天收益外推汇总结果
 */
public class PvStorageSimulationResult implements Serializable {
    private static final long serialVersionUID = 1L;

    private int totalHours;
    private KpiSummary kpi;
    private List<MonthlyStat> monthlyStats;
    private List<TypicalHourPoint> typicalDay24h;
    private List<DailyStat> dailyHeatmap;
    private Extrapolation365Result extrapolation365;
    private HeatPump365Result heatPump365;

    /** 分页或全量明细 */
    private List<PvStorageHourlyRow> hourlyRows;
    private long totalHourlyCount;
    private int pageNum;
    private int pageSize;

    /** 实际生效的可配置参数回显 */
    private TouTariffConfig appliedTariffConfig;
    private HeatPumpStrategyConfig appliedHeatPumpConfig;
    private Map<String, String> appliedSourceModes;
    /** 计费口径、分账过程与实省电费总账核对详情 */
    private BillingBreakdown billingBreakdown;

    public static class KpiSummary implements Serializable {
        private static final long serialVersionUID = 1L;
        private double totalBaseLoadKwh;
        private double totalHeatPumpKwh;
        private double totalOtherLoadKwh;
        private double totalLoadKwh;
        private double totalPvGenKwh;
        private double pvEquivalentHours;          // 实际装机光伏年等效利用小时数 SUM(I)/P_installed (h)
        private double pvBaselineEquivalentHours;  // 基准光伏出力年等效利用小时数 SUM(AE)/P_baseRef (h)
        private double totalPvDirectKwh;
        private double pvSelfUseRate;           // %
        private double totalPvCurtailmentKwh;
        private double pvCurtailmentRate;       // %
        private double totalPvConsumedKwh;      // 年光伏实际消纳电量 SUM(I - N)
        private double totalPvRevenueYuan;      // 8760 逐时累加光伏分账收益
        private double pvAvgPriceByGen;         // 光伏收益单价（按总发电量）SUM(Y)/SUM(I) (元/kWh)
        private double pvAvgPriceByConsumed;    // 光伏收益单价（按实际消纳电量）SUM(Y)/SUM(I-N) (元/kWh)
        private double pvTheoreticalFullUseRevenueYuan; // 无弃电 100% 自发自用理论收益 SUM(I*C) (元)
        private double pvTheoreticalFullUseAvgPrice;    // 无弃电 100% 自发自用理论单价 SUM(I*C)/SUM(I) (元/kWh)
        private double totalHeatPumpCostYuan;   // 8760 逐时热泵电费 SUM(E*C)
        private double heatPumpAvgPrice;        // 元/kWh
        private double totalNormalGridCostYuan; // 8760 常规负荷网购电费 SUM((V-S)*C)
        private double totalEssRevenueYuan;     // 储能全年直接净收益 SUM(X)
        private double totalEssChargeKwh;
        private double totalPvToEssKwh;         // 光伏余电充储总电量 SUM(M)
        private double totalGridToEssKwh;       // 电网低谷充储总电量 SUM(S)
        private double totalEssDischargeKwh;
        private double totalGridSupplyKwh;
        private int overloadHours;
        private int shortageHours;
        private double maxOverloadPowerKw;
        private double maxShortagePowerKw;

        /** 分账口径与实省电费总账字段 */
        private String accountingMode;
        private double baselineGridCostYuan;          // 无光储基准电网电费 SUM(G*C)
        private double actualGridCostYuan;            // 有光储实付电网电费 SUM(V*C)
        private double gridEssChargeCostYuan;         // 储能电网低谷充电电费 SUM(S*C)
        private double actualTotalSavingsYuan;        // 实省电费总账 SUM((G-V)*C)
        private double billSavingsRate;               // 实省电费占基准电费比例 (%)
        private double pvDirectRevenueYuan;           // 光伏直供收益基数 SUM(K*C)
        private double pvTransferToEssValueYuan;      // 光伏余电充储电价折算 SUM(M*C)
        private double essDischargeValueYuan;         // 储能放电收益毛值 SUM((P+Q)*C)
        private double combinedAccountedRevenueYuan;  // 光伏收益 + 储能收益合计
        private double accountingOverlapDeltaYuan;    // 合计减实省总账差额 (MARGINAL/TRANSFER 下为 0)

        public double getTotalBaseLoadKwh() { return totalBaseLoadKwh; }
        public void setTotalBaseLoadKwh(double totalBaseLoadKwh) { this.totalBaseLoadKwh = totalBaseLoadKwh; }
        public double getTotalHeatPumpKwh() { return totalHeatPumpKwh; }
        public void setTotalHeatPumpKwh(double totalHeatPumpKwh) { this.totalHeatPumpKwh = totalHeatPumpKwh; }
        public double getTotalOtherLoadKwh() { return totalOtherLoadKwh; }
        public void setTotalOtherLoadKwh(double totalOtherLoadKwh) { this.totalOtherLoadKwh = totalOtherLoadKwh; }
        public double getTotalLoadKwh() { return totalLoadKwh; }
        public void setTotalLoadKwh(double totalLoadKwh) { this.totalLoadKwh = totalLoadKwh; }
        public double getTotalPvGenKwh() { return totalPvGenKwh; }
        public void setTotalPvGenKwh(double totalPvGenKwh) { this.totalPvGenKwh = totalPvGenKwh; }
        public double getPvEquivalentHours() { return pvEquivalentHours; }
        public void setPvEquivalentHours(double pvEquivalentHours) { this.pvEquivalentHours = pvEquivalentHours; }
        public double getPvBaselineEquivalentHours() { return pvBaselineEquivalentHours; }
        public void setPvBaselineEquivalentHours(double pvBaselineEquivalentHours) { this.pvBaselineEquivalentHours = pvBaselineEquivalentHours; }
        public double getTotalPvDirectKwh() { return totalPvDirectKwh; }
        public void setTotalPvDirectKwh(double totalPvDirectKwh) { this.totalPvDirectKwh = totalPvDirectKwh; }
        public double getPvSelfUseRate() { return pvSelfUseRate; }
        public void setPvSelfUseRate(double pvSelfUseRate) { this.pvSelfUseRate = pvSelfUseRate; }
        public double getTotalPvCurtailmentKwh() { return totalPvCurtailmentKwh; }
        public void setTotalPvCurtailmentKwh(double totalPvCurtailmentKwh) { this.totalPvCurtailmentKwh = totalPvCurtailmentKwh; }
        public double getPvCurtailmentRate() { return pvCurtailmentRate; }
        public void setPvCurtailmentRate(double pvCurtailmentRate) { this.pvCurtailmentRate = pvCurtailmentRate; }
        public double getTotalPvConsumedKwh() { return totalPvConsumedKwh; }
        public void setTotalPvConsumedKwh(double totalPvConsumedKwh) { this.totalPvConsumedKwh = totalPvConsumedKwh; }
        public double getTotalPvRevenueYuan() { return totalPvRevenueYuan; }
        public void setTotalPvRevenueYuan(double totalPvRevenueYuan) { this.totalPvRevenueYuan = totalPvRevenueYuan; }
        public double getPvAvgPriceByGen() { return pvAvgPriceByGen; }
        public void setPvAvgPriceByGen(double pvAvgPriceByGen) { this.pvAvgPriceByGen = pvAvgPriceByGen; }
        public double getPvAvgPriceByConsumed() { return pvAvgPriceByConsumed; }
        public void setPvAvgPriceByConsumed(double pvAvgPriceByConsumed) { this.pvAvgPriceByConsumed = pvAvgPriceByConsumed; }
        public double getPvTheoreticalFullUseRevenueYuan() { return pvTheoreticalFullUseRevenueYuan; }
        public void setPvTheoreticalFullUseRevenueYuan(double pvTheoreticalFullUseRevenueYuan) { this.pvTheoreticalFullUseRevenueYuan = pvTheoreticalFullUseRevenueYuan; }
        public double getPvTheoreticalFullUseAvgPrice() { return pvTheoreticalFullUseAvgPrice; }
        public void setPvTheoreticalFullUseAvgPrice(double pvTheoreticalFullUseAvgPrice) { this.pvTheoreticalFullUseAvgPrice = pvTheoreticalFullUseAvgPrice; }
        public double getTotalHeatPumpCostYuan() { return totalHeatPumpCostYuan; }
        public void setTotalHeatPumpCostYuan(double totalHeatPumpCostYuan) { this.totalHeatPumpCostYuan = totalHeatPumpCostYuan; }
        public double getHeatPumpAvgPrice() { return heatPumpAvgPrice; }
        public void setHeatPumpAvgPrice(double heatPumpAvgPrice) { this.heatPumpAvgPrice = heatPumpAvgPrice; }
        public double getTotalNormalGridCostYuan() { return totalNormalGridCostYuan; }
        public void setTotalNormalGridCostYuan(double totalNormalGridCostYuan) { this.totalNormalGridCostYuan = totalNormalGridCostYuan; }
        public double getTotalEssRevenueYuan() { return totalEssRevenueYuan; }
        public void setTotalEssRevenueYuan(double totalEssRevenueYuan) { this.totalEssRevenueYuan = totalEssRevenueYuan; }
        public double getTotalEssChargeKwh() { return totalEssChargeKwh; }
        public void setTotalEssChargeKwh(double totalEssChargeKwh) { this.totalEssChargeKwh = totalEssChargeKwh; }
        public double getTotalEssDischargeKwh() { return totalEssDischargeKwh; }
        public void setTotalEssDischargeKwh(double totalEssDischargeKwh) { this.totalEssDischargeKwh = totalEssDischargeKwh; }
        public double getTotalGridSupplyKwh() { return totalGridSupplyKwh; }
        public void setTotalGridSupplyKwh(double totalGridSupplyKwh) { this.totalGridSupplyKwh = totalGridSupplyKwh; }
        public int getOverloadHours() { return overloadHours; }
        public void setOverloadHours(int overloadHours) { this.overloadHours = overloadHours; }
        public int getShortageHours() { return shortageHours; }
        public void setShortageHours(int shortageHours) { this.shortageHours = shortageHours; }
        public double getMaxOverloadPowerKw() { return maxOverloadPowerKw; }
        public void setMaxOverloadPowerKw(double maxOverloadPowerKw) { this.maxOverloadPowerKw = maxOverloadPowerKw; }
        public double getMaxShortagePowerKw() { return maxShortagePowerKw; }
        public void setMaxShortagePowerKw(double maxShortagePowerKw) { this.maxShortagePowerKw = maxShortagePowerKw; }
        public String getAccountingMode() { return accountingMode; }
        public void setAccountingMode(String accountingMode) { this.accountingMode = accountingMode; }
        public double getTotalPvToEssKwh() { return totalPvToEssKwh; }
        public void setTotalPvToEssKwh(double totalPvToEssKwh) { this.totalPvToEssKwh = totalPvToEssKwh; }
        public double getTotalGridToEssKwh() { return totalGridToEssKwh; }
        public void setTotalGridToEssKwh(double totalGridToEssKwh) { this.totalGridToEssKwh = totalGridToEssKwh; }
        public double getBaselineGridCostYuan() { return baselineGridCostYuan; }
        public void setBaselineGridCostYuan(double baselineGridCostYuan) { this.baselineGridCostYuan = baselineGridCostYuan; }
        public double getActualGridCostYuan() { return actualGridCostYuan; }
        public void setActualGridCostYuan(double actualGridCostYuan) { this.actualGridCostYuan = actualGridCostYuan; }
        public double getGridEssChargeCostYuan() { return gridEssChargeCostYuan; }
        public void setGridEssChargeCostYuan(double gridEssChargeCostYuan) { this.gridEssChargeCostYuan = gridEssChargeCostYuan; }
        public double getActualTotalSavingsYuan() { return actualTotalSavingsYuan; }
        public void setActualTotalSavingsYuan(double actualTotalSavingsYuan) { this.actualTotalSavingsYuan = actualTotalSavingsYuan; }
        public double getBillSavingsRate() { return billSavingsRate; }
        public void setBillSavingsRate(double billSavingsRate) { this.billSavingsRate = billSavingsRate; }
        public double getPvDirectRevenueYuan() { return pvDirectRevenueYuan; }
        public void setPvDirectRevenueYuan(double pvDirectRevenueYuan) { this.pvDirectRevenueYuan = pvDirectRevenueYuan; }
        public double getPvTransferToEssValueYuan() { return pvTransferToEssValueYuan; }
        public void setPvTransferToEssValueYuan(double pvTransferToEssValueYuan) { this.pvTransferToEssValueYuan = pvTransferToEssValueYuan; }
        public double getEssDischargeValueYuan() { return essDischargeValueYuan; }
        public void setEssDischargeValueYuan(double essDischargeValueYuan) { this.essDischargeValueYuan = essDischargeValueYuan; }
        public double getCombinedAccountedRevenueYuan() { return combinedAccountedRevenueYuan; }
        public void setCombinedAccountedRevenueYuan(double combinedAccountedRevenueYuan) { this.combinedAccountedRevenueYuan = combinedAccountedRevenueYuan; }
        public double getAccountingOverlapDeltaYuan() { return accountingOverlapDeltaYuan; }
        public void setAccountingOverlapDeltaYuan(double accountingOverlapDeltaYuan) { this.accountingOverlapDeltaYuan = accountingOverlapDeltaYuan; }
    }

    public static class MonthlyStat implements Serializable {
        private static final long serialVersionUID = 1L;
        private int month;
        private double baseLoadKwh;
        private double heatPumpKwh;
        private double otherLoadKwh;
        private double totalLoadKwh;
        private double pvGenKwh;
        private double pvDirectKwh;
        private double pvCurtailmentKwh;
        private double pvConsumedKwh;
        private double pvRevenueYuan;
        private double pvAvgPriceByGen;
        private double pvAvgPriceByConsumed;
        private double essRevenueYuan;
        private double heatPumpCostYuan;
        private double gridSupplyKwh;

        public int getMonth() { return month; }
        public void setMonth(int month) { this.month = month; }
        public double getBaseLoadKwh() { return baseLoadKwh; }
        public void setBaseLoadKwh(double baseLoadKwh) { this.baseLoadKwh = baseLoadKwh; }
        public double getHeatPumpKwh() { return heatPumpKwh; }
        public void setHeatPumpKwh(double heatPumpKwh) { this.heatPumpKwh = heatPumpKwh; }
        public double getOtherLoadKwh() { return otherLoadKwh; }
        public void setOtherLoadKwh(double otherLoadKwh) { this.otherLoadKwh = otherLoadKwh; }
        public double getTotalLoadKwh() { return totalLoadKwh; }
        public void setTotalLoadKwh(double totalLoadKwh) { this.totalLoadKwh = totalLoadKwh; }
        public double getPvGenKwh() { return pvGenKwh; }
        public void setPvGenKwh(double pvGenKwh) { this.pvGenKwh = pvGenKwh; }
        public double getPvDirectKwh() { return pvDirectKwh; }
        public void setPvDirectKwh(double pvDirectKwh) { this.pvDirectKwh = pvDirectKwh; }
        public double getPvCurtailmentKwh() { return pvCurtailmentKwh; }
        public void setPvCurtailmentKwh(double pvCurtailmentKwh) { this.pvCurtailmentKwh = pvCurtailmentKwh; }
        public double getPvConsumedKwh() { return pvConsumedKwh; }
        public void setPvConsumedKwh(double pvConsumedKwh) { this.pvConsumedKwh = pvConsumedKwh; }
        public double getPvRevenueYuan() { return pvRevenueYuan; }
        public void setPvRevenueYuan(double pvRevenueYuan) { this.pvRevenueYuan = pvRevenueYuan; }
        public double getPvAvgPriceByGen() { return pvAvgPriceByGen; }
        public void setPvAvgPriceByGen(double pvAvgPriceByGen) { this.pvAvgPriceByGen = pvAvgPriceByGen; }
        public double getPvAvgPriceByConsumed() { return pvAvgPriceByConsumed; }
        public void setPvAvgPriceByConsumed(double pvAvgPriceByConsumed) { this.pvAvgPriceByConsumed = pvAvgPriceByConsumed; }
        public double getEssRevenueYuan() { return essRevenueYuan; }
        public void setEssRevenueYuan(double essRevenueYuan) { this.essRevenueYuan = essRevenueYuan; }
        public double getHeatPumpCostYuan() { return heatPumpCostYuan; }
        public void setHeatPumpCostYuan(double heatPumpCostYuan) { this.heatPumpCostYuan = heatPumpCostYuan; }
        public double getGridSupplyKwh() { return gridSupplyKwh; }
        public void setGridSupplyKwh(double gridSupplyKwh) { this.gridSupplyKwh = gridSupplyKwh; }
    }

    public static class TypicalHourPoint implements Serializable {
        private static final long serialVersionUID = 1L;
        private int hourIndex;
        private String timeLabel;
        private double baseLoadKw;
        private double heatPumpKw;
        private double totalLoadKw;
        private double pvPowerKw;
        private double pvDirectKw;
        private double essChargeKw;
        private double essDischargeKw;
        private double gridSupplyKw;
        private double socKwh;
        private double tariff;
        private double evAvailableKw;

        public int getHourIndex() { return hourIndex; }
        public void setHourIndex(int hourIndex) { this.hourIndex = hourIndex; }
        public String getTimeLabel() { return timeLabel; }
        public void setTimeLabel(String timeLabel) { this.timeLabel = timeLabel; }
        public double getBaseLoadKw() { return baseLoadKw; }
        public void setBaseLoadKw(double baseLoadKw) { this.baseLoadKw = baseLoadKw; }
        public double getHeatPumpKw() { return heatPumpKw; }
        public void setHeatPumpKw(double heatPumpKw) { this.heatPumpKw = heatPumpKw; }
        public double getTotalLoadKw() { return totalLoadKw; }
        public void setTotalLoadKw(double totalLoadKw) { this.totalLoadKw = totalLoadKw; }
        public double getPvPowerKw() { return pvPowerKw; }
        public void setPvPowerKw(double pvPowerKw) { this.pvPowerKw = pvPowerKw; }
        public double getPvDirectKw() { return pvDirectKw; }
        public void setPvDirectKw(double pvDirectKw) { this.pvDirectKw = pvDirectKw; }
        public double getEssChargeKw() { return essChargeKw; }
        public void setEssChargeKw(double essChargeKw) { this.essChargeKw = essChargeKw; }
        public double getEssDischargeKw() { return essDischargeKw; }
        public void setEssDischargeKw(double essDischargeKw) { this.essDischargeKw = essDischargeKw; }
        public double getGridSupplyKw() { return gridSupplyKw; }
        public void setGridSupplyKw(double gridSupplyKw) { this.gridSupplyKw = gridSupplyKw; }
        public double getSocKwh() { return socKwh; }
        public void setSocKwh(double socKwh) { this.socKwh = socKwh; }
        public double getTariff() { return tariff; }
        public void setTariff(double tariff) { this.tariff = tariff; }
        public double getEvAvailableKw() { return evAvailableKw; }
        public void setEvAvailableKw(double evAvailableKw) { this.evAvailableKw = evAvailableKw; }
    }

    public static class DailyStat implements Serializable {
        private static final long serialVersionUID = 1L;
        private String date;
        private int month;
        private String workdayType;
        private double pvRevenueYuan;
        private double essRevenueYuan;
        private double totalLoadKwh;
        private double pvGenKwh;

        public String getDate() { return date; }
        public void setDate(String date) { this.date = date; }
        public int getMonth() { return month; }
        public void setMonth(int month) { this.month = month; }
        public String getWorkdayType() { return workdayType; }
        public void setWorkdayType(String workdayType) { this.workdayType = workdayType; }
        public double getPvRevenueYuan() { return pvRevenueYuan; }
        public void setPvRevenueYuan(double pvRevenueYuan) { this.pvRevenueYuan = pvRevenueYuan; }
        public double getEssRevenueYuan() { return essRevenueYuan; }
        public void setEssRevenueYuan(double essRevenueYuan) { this.essRevenueYuan = essRevenueYuan; }
        public double getTotalLoadKwh() { return totalLoadKwh; }
        public void setTotalLoadKwh(double totalLoadKwh) { this.totalLoadKwh = totalLoadKwh; }
        public double getPvGenKwh() { return pvGenKwh; }
        public void setPvGenKwh(double pvGenKwh) { this.pvGenKwh = pvGenKwh; }
    }

    public static class Extrapolation365Result implements Serializable {
        private static final long serialVersionUID = 1L;
        private int sampleDayCount;
        private double annualExtrapolatedPvRev;
        private double annualExtrapolatedEssRev;
        private double annualExtrapolatedActualSaved;
        private List<MonthWorkdayAvg> monthlyMatrix;
        private List<DailyStat> daily365Rows;

        public int getSampleDayCount() { return sampleDayCount; }
        public void setSampleDayCount(int sampleDayCount) { this.sampleDayCount = sampleDayCount; }
        public double getAnnualExtrapolatedPvRev() { return annualExtrapolatedPvRev; }
        public void setAnnualExtrapolatedPvRev(double annualExtrapolatedPvRev) { this.annualExtrapolatedPvRev = annualExtrapolatedPvRev; }
        public double getAnnualExtrapolatedEssRev() { return annualExtrapolatedEssRev; }
        public void setAnnualExtrapolatedEssRev(double annualExtrapolatedEssRev) { this.annualExtrapolatedEssRev = annualExtrapolatedEssRev; }
        public double getAnnualExtrapolatedActualSaved() { return annualExtrapolatedActualSaved; }
        public void setAnnualExtrapolatedActualSaved(double annualExtrapolatedActualSaved) { this.annualExtrapolatedActualSaved = annualExtrapolatedActualSaved; }
        public List<MonthWorkdayAvg> getMonthlyMatrix() { return monthlyMatrix; }
        public void setMonthlyMatrix(List<MonthWorkdayAvg> monthlyMatrix) { this.monthlyMatrix = monthlyMatrix; }
        public List<DailyStat> getDaily365Rows() { return daily365Rows; }
        public void setDaily365Rows(List<DailyStat> daily365Rows) { this.daily365Rows = daily365Rows; }
    }

    public static class MonthWorkdayAvg implements Serializable {
        private static final long serialVersionUID = 1L;
        private int month;
        private int workdaySampleCount;
        private int nonWorkdaySampleCount;
        private int calendarWorkdayCount;
        private int calendarNonWorkdayCount;
        private double workdayAvgPvRev;
        private double nonWorkdayAvgPvRev;
        private double workdayAvgEssRev;
        private double nonWorkdayAvgEssRev;
        private double monthTotalPvRev;
        private double monthTotalEssRev;

        public int getMonth() { return month; }
        public void setMonth(int month) { this.month = month; }
        public int getWorkdaySampleCount() { return workdaySampleCount; }
        public void setWorkdaySampleCount(int workdaySampleCount) { this.workdaySampleCount = workdaySampleCount; }
        public int getNonWorkdaySampleCount() { return nonWorkdaySampleCount; }
        public void setNonWorkdaySampleCount(int nonWorkdaySampleCount) { this.nonWorkdaySampleCount = nonWorkdaySampleCount; }
        public int getCalendarWorkdayCount() { return calendarWorkdayCount; }
        public void setCalendarWorkdayCount(int calendarWorkdayCount) { this.calendarWorkdayCount = calendarWorkdayCount; }
        public int getCalendarNonWorkdayCount() { return calendarNonWorkdayCount; }
        public void setCalendarNonWorkdayCount(int calendarNonWorkdayCount) { this.calendarNonWorkdayCount = calendarNonWorkdayCount; }
        public double getWorkdayAvgPvRev() { return workdayAvgPvRev; }
        public void setWorkdayAvgPvRev(double workdayAvgPvRev) { this.workdayAvgPvRev = workdayAvgPvRev; }
        public double getNonWorkdayAvgPvRev() { return nonWorkdayAvgPvRev; }
        public void setNonWorkdayAvgPvRev(double nonWorkdayAvgPvRev) { this.nonWorkdayAvgPvRev = nonWorkdayAvgPvRev; }
        public double getWorkdayAvgEssRev() { return workdayAvgEssRev; }
        public void setWorkdayAvgEssRev(double workdayAvgEssRev) { this.workdayAvgEssRev = workdayAvgEssRev; }
        public double getNonWorkdayAvgEssRev() { return nonWorkdayAvgEssRev; }
        public void setNonWorkdayAvgEssRev(double nonWorkdayAvgEssRev) { this.nonWorkdayAvgEssRev = nonWorkdayAvgEssRev; }
        public double getMonthTotalPvRev() { return monthTotalPvRev; }
        public void setMonthTotalPvRev(double monthTotalPvRev) { this.monthTotalPvRev = monthTotalPvRev; }
        public double getMonthTotalEssRev() { return monthTotalEssRev; }
        public void setMonthTotalEssRev(double monthTotalEssRev) { this.monthTotalEssRev = monthTotalEssRev; }
    }

    public static class HeatPump365Result implements Serializable {
        private static final long serialVersionUID = 1L;
        private double annualTotalKwh;
        private double annualTotalCostYuan;
        private double avgPriceYuanPerKwh;
        private List<HeatPumpPeriodRow> periodSummaries;
        private List<HeatPumpDailyRow> daily365Rows;

        public double getAnnualTotalKwh() { return annualTotalKwh; }
        public void setAnnualTotalKwh(double annualTotalKwh) { this.annualTotalKwh = annualTotalKwh; }
        public double getAnnualTotalCostYuan() { return annualTotalCostYuan; }
        public void setAnnualTotalCostYuan(double annualTotalCostYuan) { this.annualTotalCostYuan = annualTotalCostYuan; }
        public double getAvgPriceYuanPerKwh() { return avgPriceYuanPerKwh; }
        public void setAvgPriceYuanPerKwh(double avgPriceYuanPerKwh) { this.avgPriceYuanPerKwh = avgPriceYuanPerKwh; }
        public List<HeatPumpPeriodRow> getPeriodSummaries() { return periodSummaries; }
        public void setPeriodSummaries(List<HeatPumpPeriodRow> periodSummaries) { this.periodSummaries = periodSummaries; }
        public List<HeatPumpDailyRow> getDaily365Rows() { return daily365Rows; }
        public void setDaily365Rows(List<HeatPumpDailyRow> daily365Rows) { this.daily365Rows = daily365Rows; }
    }

    public static class HeatPumpPeriodRow implements Serializable {
        private static final long serialVersionUID = 1L;
        private int seq;
        private String dateRange;
        private String conditionName;
        private double workdayDailyKwh;
        private double nonWorkdayDailyKwh;
        private int daysCount;
        private double totalKwh;
        private double totalCostYuan;

        public int getSeq() { return seq; }
        public void setSeq(int seq) { this.seq = seq; }
        public String getDateRange() { return dateRange; }
        public void setDateRange(String dateRange) { this.dateRange = dateRange; }
        public String getConditionName() { return conditionName; }
        public void setConditionName(String conditionName) { this.conditionName = conditionName; }
        public double getWorkdayDailyKwh() { return workdayDailyKwh; }
        public void setWorkdayDailyKwh(double workdayDailyKwh) { this.workdayDailyKwh = workdayDailyKwh; }
        public double getNonWorkdayDailyKwh() { return nonWorkdayDailyKwh; }
        public void setNonWorkdayDailyKwh(double nonWorkdayDailyKwh) { this.nonWorkdayDailyKwh = nonWorkdayDailyKwh; }
        public int getDaysCount() { return daysCount; }
        public void setDaysCount(int daysCount) { this.daysCount = daysCount; }
        public double getTotalKwh() { return totalKwh; }
        public void setTotalKwh(double totalKwh) { this.totalKwh = totalKwh; }
        public double getTotalCostYuan() { return totalCostYuan; }
        public void setTotalCostYuan(double totalCostYuan) { this.totalCostYuan = totalCostYuan; }
    }

    public static class HeatPumpDailyRow implements Serializable {
        private static final long serialVersionUID = 1L;
        private String date;
        private int month;
        private String workdayType;
        private String conditionName;
        private double dailyKwh;
        private double dailyCostYuan;

        public String getDate() { return date; }
        public void setDate(String date) { this.date = date; }
        public int getMonth() { return month; }
        public void setMonth(int month) { this.month = month; }
        public String getWorkdayType() { return workdayType; }
        public void setWorkdayType(String workdayType) { this.workdayType = workdayType; }
        public String getConditionName() { return conditionName; }
        public void setConditionName(String conditionName) { this.conditionName = conditionName; }
        public double getDailyKwh() { return dailyKwh; }
        public void setDailyKwh(double dailyKwh) { this.dailyKwh = dailyKwh; }
        public double getDailyCostYuan() { return dailyCostYuan; }
        public void setDailyCostYuan(double dailyCostYuan) { this.dailyCostYuan = dailyCostYuan; }
    }

    public static class BillingBreakdown implements Serializable {
        private static final long serialVersionUID = 1L;
        private String accountingMode;
        private String accountingModeLabel;
        private String pricingMode;
        private String pricingModeLabel;
        private String pvRevenueFormula;
        private String essRevenueFormula;
        private String totalSavingsFormula;
        private double chargeEff;
        private double dischargeEff;
        private double roundTripEfficiency;
        private double minArbitragePriceRatio;
        private double initSocKwh;
        private double finalSocKwh;
        private double socDeltaKwh;
        private int arbitrageBlockedHours;
        private double overloadDischargeKwh;
        private double arbitrageDischargeKwh;
        private double overloadDischargeValueYuan;
        private double arbitrageDischargeValueYuan;
        private List<SampleHourCalculation> sampleSteps;
        private List<String> accountingNotes;

        public String getAccountingMode() { return accountingMode; }
        public void setAccountingMode(String accountingMode) { this.accountingMode = accountingMode; }
        public String getAccountingModeLabel() { return accountingModeLabel; }
        public void setAccountingModeLabel(String accountingModeLabel) { this.accountingModeLabel = accountingModeLabel; }
        public String getPricingMode() { return pricingMode; }
        public void setPricingMode(String pricingMode) { this.pricingMode = pricingMode; }
        public String getPricingModeLabel() { return pricingModeLabel; }
        public void setPricingModeLabel(String pricingModeLabel) { this.pricingModeLabel = pricingModeLabel; }
        public String getPvRevenueFormula() { return pvRevenueFormula; }
        public void setPvRevenueFormula(String pvRevenueFormula) { this.pvRevenueFormula = pvRevenueFormula; }
        public String getEssRevenueFormula() { return essRevenueFormula; }
        public void setEssRevenueFormula(String essRevenueFormula) { this.essRevenueFormula = essRevenueFormula; }
        public String getTotalSavingsFormula() { return totalSavingsFormula; }
        public void setTotalSavingsFormula(String totalSavingsFormula) { this.totalSavingsFormula = totalSavingsFormula; }
        public double getChargeEff() { return chargeEff; }
        public void setChargeEff(double chargeEff) { this.chargeEff = chargeEff; }
        public double getDischargeEff() { return dischargeEff; }
        public void setDischargeEff(double dischargeEff) { this.dischargeEff = dischargeEff; }
        public double getRoundTripEfficiency() { return roundTripEfficiency; }
        public void setRoundTripEfficiency(double roundTripEfficiency) { this.roundTripEfficiency = roundTripEfficiency; }
        public double getMinArbitragePriceRatio() { return minArbitragePriceRatio; }
        public void setMinArbitragePriceRatio(double minArbitragePriceRatio) { this.minArbitragePriceRatio = minArbitragePriceRatio; }
        public double getInitSocKwh() { return initSocKwh; }
        public void setInitSocKwh(double initSocKwh) { this.initSocKwh = initSocKwh; }
        public double getFinalSocKwh() { return finalSocKwh; }
        public void setFinalSocKwh(double finalSocKwh) { this.finalSocKwh = finalSocKwh; }
        public double getSocDeltaKwh() { return socDeltaKwh; }
        public void setSocDeltaKwh(double socDeltaKwh) { this.socDeltaKwh = socDeltaKwh; }
        public int getArbitrageBlockedHours() { return arbitrageBlockedHours; }
        public void setArbitrageBlockedHours(int arbitrageBlockedHours) { this.arbitrageBlockedHours = arbitrageBlockedHours; }
        public double getOverloadDischargeKwh() { return overloadDischargeKwh; }
        public void setOverloadDischargeKwh(double overloadDischargeKwh) { this.overloadDischargeKwh = overloadDischargeKwh; }
        public double getArbitrageDischargeKwh() { return arbitrageDischargeKwh; }
        public void setArbitrageDischargeKwh(double arbitrageDischargeKwh) { this.arbitrageDischargeKwh = arbitrageDischargeKwh; }
        public double getOverloadDischargeValueYuan() { return overloadDischargeValueYuan; }
        public void setOverloadDischargeValueYuan(double overloadDischargeValueYuan) { this.overloadDischargeValueYuan = overloadDischargeValueYuan; }
        public double getArbitrageDischargeValueYuan() { return arbitrageDischargeValueYuan; }
        public void setArbitrageDischargeValueYuan(double arbitrageDischargeValueYuan) { this.arbitrageDischargeValueYuan = arbitrageDischargeValueYuan; }
        public List<SampleHourCalculation> getSampleSteps() { return sampleSteps; }
        public void setSampleSteps(List<SampleHourCalculation> sampleSteps) { this.sampleSteps = sampleSteps; }
        public List<String> getAccountingNotes() { return accountingNotes; }
        public void setAccountingNotes(List<String> accountingNotes) { this.accountingNotes = accountingNotes; }
    }

    public static class SampleHourCalculation implements Serializable {
        private static final long serialVersionUID = 1L;
        private String scenario;
        private String timestamp;
        private String periodType;
        private double tariff;
        private double totalLoad;
        private double pvPower;
        private double pvDirect;
        private double pvToEss;
        private double pvCurtailment;
        private double gridToEss;
        private double overloadDis;
        private double arbitrageDis;
        private double gridSupply;
        private double socKwh;
        private double pvRev;
        private double essRev;
        private double actualSaved;
        private String formulaTrace;

        public String getScenario() { return scenario; }
        public void setScenario(String scenario) { this.scenario = scenario; }
        public String getTimestamp() { return timestamp; }
        public void setTimestamp(String timestamp) { this.timestamp = timestamp; }
        public String getPeriodType() { return periodType; }
        public void setPeriodType(String periodType) { this.periodType = periodType; }
        public double getTariff() { return tariff; }
        public void setTariff(double tariff) { this.tariff = tariff; }
        public double getTotalLoad() { return totalLoad; }
        public void setTotalLoad(double totalLoad) { this.totalLoad = totalLoad; }
        public double getPvPower() { return pvPower; }
        public void setPvPower(double pvPower) { this.pvPower = pvPower; }
        public double getPvDirect() { return pvDirect; }
        public void setPvDirect(double pvDirect) { this.pvDirect = pvDirect; }
        public double getPvToEss() { return pvToEss; }
        public void setPvToEss(double pvToEss) { this.pvToEss = pvToEss; }
        public double getPvCurtailment() { return pvCurtailment; }
        public void setPvCurtailment(double pvCurtailment) { this.pvCurtailment = pvCurtailment; }
        public double getGridToEss() { return gridToEss; }
        public void setGridToEss(double gridToEss) { this.gridToEss = gridToEss; }
        public double getOverloadDis() { return overloadDis; }
        public void setOverloadDis(double overloadDis) { this.overloadDis = overloadDis; }
        public double getArbitrageDis() { return arbitrageDis; }
        public void setArbitrageDis(double arbitrageDis) { this.arbitrageDis = arbitrageDis; }
        public double getGridSupply() { return gridSupply; }
        public void setGridSupply(double gridSupply) { this.gridSupply = gridSupply; }
        public double getSocKwh() { return socKwh; }
        public void setSocKwh(double socKwh) { this.socKwh = socKwh; }
        public double getPvRev() { return pvRev; }
        public void setPvRev(double pvRev) { this.pvRev = pvRev; }
        public double getEssRev() { return essRev; }
        public void setEssRev(double essRev) { this.essRev = essRev; }
        public double getActualSaved() { return actualSaved; }
        public void setActualSaved(double actualSaved) { this.actualSaved = actualSaved; }
        public String getFormulaTrace() { return formulaTrace; }
        public void setFormulaTrace(String formulaTrace) { this.formulaTrace = formulaTrace; }
    }

    public int getTotalHours() { return totalHours; }
    public void setTotalHours(int totalHours) { this.totalHours = totalHours; }
    public KpiSummary getKpi() { return kpi; }
    public void setKpi(KpiSummary kpi) { this.kpi = kpi; }
    public List<MonthlyStat> getMonthlyStats() { return monthlyStats; }
    public void setMonthlyStats(List<MonthlyStat> monthlyStats) { this.monthlyStats = monthlyStats; }
    public List<TypicalHourPoint> getTypicalDay24h() { return typicalDay24h; }
    public void setTypicalDay24h(List<TypicalHourPoint> typicalDay24h) { this.typicalDay24h = typicalDay24h; }
    public List<DailyStat> getDailyHeatmap() { return dailyHeatmap; }
    public void setDailyHeatmap(List<DailyStat> dailyHeatmap) { this.dailyHeatmap = dailyHeatmap; }
    public Extrapolation365Result getExtrapolation365() { return extrapolation365; }
    public void setExtrapolation365(Extrapolation365Result extrapolation365) { this.extrapolation365 = extrapolation365; }
    public HeatPump365Result getHeatPump365() { return heatPump365; }
    public void setHeatPump365(HeatPump365Result heatPump365) { this.heatPump365 = heatPump365; }
    public List<PvStorageHourlyRow> getHourlyRows() { return hourlyRows; }
    public void setHourlyRows(List<PvStorageHourlyRow> hourlyRows) { this.hourlyRows = hourlyRows; }
    public long getTotalHourlyCount() { return totalHourlyCount; }
    public void setTotalHourlyCount(long totalHourlyCount) { this.totalHourlyCount = totalHourlyCount; }
    public int getPageNum() { return pageNum; }
    public void setPageNum(int pageNum) { this.pageNum = pageNum; }
    public int getPageSize() { return pageSize; }
    public void setPageSize(int pageSize) { this.pageSize = pageSize; }
    public TouTariffConfig getAppliedTariffConfig() { return appliedTariffConfig; }
    public void setAppliedTariffConfig(TouTariffConfig appliedTariffConfig) { this.appliedTariffConfig = appliedTariffConfig; }
    public HeatPumpStrategyConfig getAppliedHeatPumpConfig() { return appliedHeatPumpConfig; }
    public void setAppliedHeatPumpConfig(HeatPumpStrategyConfig appliedHeatPumpConfig) { this.appliedHeatPumpConfig = appliedHeatPumpConfig; }
    public Map<String, String> getAppliedSourceModes() { return appliedSourceModes; }
    public void setAppliedSourceModes(Map<String, String> appliedSourceModes) { this.appliedSourceModes = appliedSourceModes; }
    public BillingBreakdown getBillingBreakdown() { return billingBreakdown; }
    public void setBillingBreakdown(BillingBreakdown billingBreakdown) { this.billingBreakdown = billingBreakdown; }
}
