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

    public static class KpiSummary implements Serializable {
        private static final long serialVersionUID = 1L;
        private double totalBaseLoadKwh;
        private double totalHeatPumpKwh;
        private double totalOtherLoadKwh;
        private double totalLoadKwh;
        private double totalPvGenKwh;
        private double totalPvDirectKwh;
        private double pvSelfUseRate;           // %
        private double totalPvCurtailmentKwh;
        private double pvCurtailmentRate;       // %
        private double totalPvRevenueYuan;      // 8760 逐时累加光伏收益 SUM((I-N)*C)
        private double totalHeatPumpCostYuan;   // 8760 逐时热泵电费 SUM(E*C)
        private double heatPumpAvgPrice;        // 元/kWh
        private double totalNormalGridCostYuan; // 8760 常规负荷电费 SUM((V-S)*C)
        private double totalEssRevenueYuan;     // 储能全年直接净收益 SUM(X)
        private double totalEssChargeKwh;
        private double totalEssDischargeKwh;
        private double totalGridSupplyKwh;
        private int overloadHours;
        private int shortageHours;
        private double maxOverloadPowerKw;
        private double maxShortagePowerKw;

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
        public double getTotalPvDirectKwh() { return totalPvDirectKwh; }
        public void setTotalPvDirectKwh(double totalPvDirectKwh) { this.totalPvDirectKwh = totalPvDirectKwh; }
        public double getPvSelfUseRate() { return pvSelfUseRate; }
        public void setPvSelfUseRate(double pvSelfUseRate) { this.pvSelfUseRate = pvSelfUseRate; }
        public double getTotalPvCurtailmentKwh() { return totalPvCurtailmentKwh; }
        public void setTotalPvCurtailmentKwh(double totalPvCurtailmentKwh) { this.totalPvCurtailmentKwh = totalPvCurtailmentKwh; }
        public double getPvCurtailmentRate() { return pvCurtailmentRate; }
        public void setPvCurtailmentRate(double pvCurtailmentRate) { this.pvCurtailmentRate = pvCurtailmentRate; }
        public double getTotalPvRevenueYuan() { return totalPvRevenueYuan; }
        public void setTotalPvRevenueYuan(double totalPvRevenueYuan) { this.totalPvRevenueYuan = totalPvRevenueYuan; }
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
        private double pvRevenueYuan;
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
        public double getPvRevenueYuan() { return pvRevenueYuan; }
        public void setPvRevenueYuan(double pvRevenueYuan) { this.pvRevenueYuan = pvRevenueYuan; }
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
        private List<MonthWorkdayAvg> monthlyMatrix;
        private List<DailyStat> daily365Rows;

        public int getSampleDayCount() { return sampleDayCount; }
        public void setSampleDayCount(int sampleDayCount) { this.sampleDayCount = sampleDayCount; }
        public double getAnnualExtrapolatedPvRev() { return annualExtrapolatedPvRev; }
        public void setAnnualExtrapolatedPvRev(double annualExtrapolatedPvRev) { this.annualExtrapolatedPvRev = annualExtrapolatedPvRev; }
        public double getAnnualExtrapolatedEssRev() { return annualExtrapolatedEssRev; }
        public void setAnnualExtrapolatedEssRev(double annualExtrapolatedEssRev) { this.annualExtrapolatedEssRev = annualExtrapolatedEssRev; }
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
}
