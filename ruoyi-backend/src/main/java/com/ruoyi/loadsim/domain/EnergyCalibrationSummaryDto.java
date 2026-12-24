package com.ruoyi.loadsim.domain;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 8760 负荷模拟电量校准前后对比与审计摘要 DTO
 */
public class EnergyCalibrationSummaryDto implements Serializable {

    private static final long serialVersionUID = 1L;

    public static class MonthCalibrationReport implements Serializable {
        private static final long serialVersionUID = 1L;

        private Integer month;
        private Double targetEnergyKwh;
        private Double beforeEnergyKwh;
        private Double afterEnergyKwh;
        private Double estimatedBaseloadKw;
        private Double baseloadEnergyKwh;
        private Double variableScaleFactor;
        private Boolean baseloadPreserved;
        private String appliedMode;
        private String adjustableScope;
        private Double beforePeakKw;
        private Double afterPeakKw;
        private Double typicalEstimatedMonthKwh;
        private Double typicalVsMonthlyDiffPct;
        private Double workdayAvgKwh;
        private Double nonWorkdayAvgKwh;
        private Double vacationAvgKwh;
        private Integer typicalAnchorCount;
        private String sourceYearLabel;
        private Double rawHistoryEnergyKwh;
        private Double calendarAdjustFactor;
        private String note;

        public MonthCalibrationReport() {
        }

        public Integer getMonth() { return month; }
        public void setMonth(Integer month) { this.month = month; }
        public Double getTargetEnergyKwh() { return targetEnergyKwh; }
        public void setTargetEnergyKwh(Double targetEnergyKwh) { this.targetEnergyKwh = targetEnergyKwh; }
        public Double getBeforeEnergyKwh() { return beforeEnergyKwh; }
        public void setBeforeEnergyKwh(Double beforeEnergyKwh) { this.beforeEnergyKwh = beforeEnergyKwh; }
        public Double getAfterEnergyKwh() { return afterEnergyKwh; }
        public void setAfterEnergyKwh(Double afterEnergyKwh) { this.afterEnergyKwh = afterEnergyKwh; }
        public Double getEstimatedBaseloadKw() { return estimatedBaseloadKw; }
        public void setEstimatedBaseloadKw(Double estimatedBaseloadKw) { this.estimatedBaseloadKw = estimatedBaseloadKw; }
        public Double getBaseloadEnergyKwh() { return baseloadEnergyKwh; }
        public void setBaseloadEnergyKwh(Double baseloadEnergyKwh) { this.baseloadEnergyKwh = baseloadEnergyKwh; }
        public Double getVariableScaleFactor() { return variableScaleFactor; }
        public void setVariableScaleFactor(Double variableScaleFactor) { this.variableScaleFactor = variableScaleFactor; }
        public Boolean getBaseloadPreserved() { return baseloadPreserved; }
        public void setBaseloadPreserved(Boolean baseloadPreserved) { this.baseloadPreserved = baseloadPreserved; }
        public String getAppliedMode() { return appliedMode; }
        public void setAppliedMode(String appliedMode) { this.appliedMode = appliedMode; }
        public String getAdjustableScope() { return adjustableScope; }
        public void setAdjustableScope(String adjustableScope) { this.adjustableScope = adjustableScope; }
        public Double getBeforePeakKw() { return beforePeakKw; }
        public void setBeforePeakKw(Double beforePeakKw) { this.beforePeakKw = beforePeakKw; }
        public Double getAfterPeakKw() { return afterPeakKw; }
        public void setAfterPeakKw(Double afterPeakKw) { this.afterPeakKw = afterPeakKw; }
        public Double getTypicalEstimatedMonthKwh() { return typicalEstimatedMonthKwh; }
        public void setTypicalEstimatedMonthKwh(Double typicalEstimatedMonthKwh) { this.typicalEstimatedMonthKwh = typicalEstimatedMonthKwh; }
        public Double getTypicalVsMonthlyDiffPct() { return typicalVsMonthlyDiffPct; }
        public void setTypicalVsMonthlyDiffPct(Double typicalVsMonthlyDiffPct) { this.typicalVsMonthlyDiffPct = typicalVsMonthlyDiffPct; }
        public Double getWorkdayAvgKwh() { return workdayAvgKwh; }
        public void setWorkdayAvgKwh(Double workdayAvgKwh) { this.workdayAvgKwh = workdayAvgKwh; }
        public Double getNonWorkdayAvgKwh() { return nonWorkdayAvgKwh; }
        public void setNonWorkdayAvgKwh(Double nonWorkdayAvgKwh) { this.nonWorkdayAvgKwh = nonWorkdayAvgKwh; }
        public Double getVacationAvgKwh() { return vacationAvgKwh; }
        public void setVacationAvgKwh(Double vacationAvgKwh) { this.vacationAvgKwh = vacationAvgKwh; }
        public Integer getTypicalAnchorCount() { return typicalAnchorCount; }
        public void setTypicalAnchorCount(Integer typicalAnchorCount) { this.typicalAnchorCount = typicalAnchorCount; }
        public String getSourceYearLabel() { return sourceYearLabel; }
        public void setSourceYearLabel(String sourceYearLabel) { this.sourceYearLabel = sourceYearLabel; }
        public Double getRawHistoryEnergyKwh() { return rawHistoryEnergyKwh; }
        public void setRawHistoryEnergyKwh(Double rawHistoryEnergyKwh) { this.rawHistoryEnergyKwh = rawHistoryEnergyKwh; }
        public Double getCalendarAdjustFactor() { return calendarAdjustFactor; }
        public void setCalendarAdjustFactor(Double calendarAdjustFactor) { this.calendarAdjustFactor = calendarAdjustFactor; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
    }

    public static class TypicalDayCalibrationReport implements Serializable {
        private static final long serialVersionUID = 1L;

        private String dataDate;
        private Integer month;
        private String resolvedDayType;
        private Boolean representMonthDayType;
        private Boolean crossYear;
        private Double targetDailyEnergyKwh;
        private Double beforeDailyEnergyKwh;
        private Double afterDailyEnergyKwh;
        private Double deviationPct;
        private String appliedMode;
        private String remark;
        private String note;

        public TypicalDayCalibrationReport() {
        }

        public String getDataDate() { return dataDate; }
        public void setDataDate(String dataDate) { this.dataDate = dataDate; }
        public Integer getMonth() { return month; }
        public void setMonth(Integer month) { this.month = month; }
        public String getResolvedDayType() { return resolvedDayType; }
        public void setResolvedDayType(String resolvedDayType) { this.resolvedDayType = resolvedDayType; }
        public Boolean getRepresentMonthDayType() { return representMonthDayType; }
        public void setRepresentMonthDayType(Boolean representMonthDayType) { this.representMonthDayType = representMonthDayType; }
        public Boolean getCrossYear() { return crossYear; }
        public void setCrossYear(Boolean crossYear) { this.crossYear = crossYear; }
        public Double getTargetDailyEnergyKwh() { return targetDailyEnergyKwh; }
        public void setTargetDailyEnergyKwh(Double targetDailyEnergyKwh) { this.targetDailyEnergyKwh = targetDailyEnergyKwh; }
        public Double getBeforeDailyEnergyKwh() { return beforeDailyEnergyKwh; }
        public void setBeforeDailyEnergyKwh(Double beforeDailyEnergyKwh) { this.beforeDailyEnergyKwh = beforeDailyEnergyKwh; }
        public Double getAfterDailyEnergyKwh() { return afterDailyEnergyKwh; }
        public void setAfterDailyEnergyKwh(Double afterDailyEnergyKwh) { this.afterDailyEnergyKwh = afterDailyEnergyKwh; }
        public Double getDeviationPct() { return deviationPct; }
        public void setDeviationPct(Double deviationPct) { this.deviationPct = deviationPct; }
        public String getAppliedMode() { return appliedMode; }
        public void setAppliedMode(String appliedMode) { this.appliedMode = appliedMode; }
        public String getRemark() { return remark; }
        public void setRemark(String remark) { this.remark = remark; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
    }

    public static class MeterCalibrationSummary implements Serializable {
        private static final long serialVersionUID = 1L;

        private String meterCode;
        private String meterName;
        private String sceneType;
        private String dataSourceMode;
        private Boolean coldStartUsed = Boolean.FALSE;
        private String coldStartTemplateLabel;
        private String calibrationType = "NONE";
        private Integer calibratedMonthCount = 0;
        private Integer typicalAnchorCount = 0;
        private Double learnedNonWorkdayRatio;
        private Double learnedVacationRatio;
        private Double totalTargetEnergyKwh;
        private Double totalBeforeEnergyKwh;
        private Double totalAfterEnergyKwh;
        private Double peakAfterKw;
        private Double sharePct;
        private List<MonthCalibrationReport> months = new ArrayList<>();
        private List<TypicalDayCalibrationReport> typicalDays = new ArrayList<>();
        private List<String> warnings = new ArrayList<>();

        public MeterCalibrationSummary() {
        }

        public String getMeterCode() { return meterCode; }
        public void setMeterCode(String meterCode) { this.meterCode = meterCode; }
        public String getMeterName() { return meterName; }
        public void setMeterName(String meterName) { this.meterName = meterName; }
        public String getSceneType() { return sceneType; }
        public void setSceneType(String sceneType) { this.sceneType = sceneType; }
        public String getDataSourceMode() { return dataSourceMode; }
        public void setDataSourceMode(String dataSourceMode) { this.dataSourceMode = dataSourceMode; }
        public Boolean getColdStartUsed() { return coldStartUsed; }
        public void setColdStartUsed(Boolean coldStartUsed) { this.coldStartUsed = coldStartUsed; }
        public String getColdStartTemplateLabel() { return coldStartTemplateLabel; }
        public void setColdStartTemplateLabel(String coldStartTemplateLabel) { this.coldStartTemplateLabel = coldStartTemplateLabel; }
        public String getCalibrationType() { return calibrationType; }
        public void setCalibrationType(String calibrationType) { this.calibrationType = calibrationType; }
        public Integer getCalibratedMonthCount() { return calibratedMonthCount; }
        public void setCalibratedMonthCount(Integer calibratedMonthCount) { this.calibratedMonthCount = calibratedMonthCount; }
        public Integer getTypicalAnchorCount() { return typicalAnchorCount; }
        public void setTypicalAnchorCount(Integer typicalAnchorCount) { this.typicalAnchorCount = typicalAnchorCount; }
        public Double getLearnedNonWorkdayRatio() { return learnedNonWorkdayRatio; }
        public void setLearnedNonWorkdayRatio(Double learnedNonWorkdayRatio) { this.learnedNonWorkdayRatio = learnedNonWorkdayRatio; }
        public Double getLearnedVacationRatio() { return learnedVacationRatio; }
        public void setLearnedVacationRatio(Double learnedVacationRatio) { this.learnedVacationRatio = learnedVacationRatio; }
        public Double getTotalTargetEnergyKwh() { return totalTargetEnergyKwh; }
        public void setTotalTargetEnergyKwh(Double totalTargetEnergyKwh) { this.totalTargetEnergyKwh = totalTargetEnergyKwh; }
        public Double getTotalBeforeEnergyKwh() { return totalBeforeEnergyKwh; }
        public void setTotalBeforeEnergyKwh(Double totalBeforeEnergyKwh) { this.totalBeforeEnergyKwh = totalBeforeEnergyKwh; }
        public Double getTotalAfterEnergyKwh() { return totalAfterEnergyKwh; }
        public void setTotalAfterEnergyKwh(Double totalAfterEnergyKwh) { this.totalAfterEnergyKwh = totalAfterEnergyKwh; }
        public Double getPeakAfterKw() { return peakAfterKw; }
        public void setPeakAfterKw(Double peakAfterKw) { this.peakAfterKw = peakAfterKw; }
        public Double getSharePct() { return sharePct; }
        public void setSharePct(Double sharePct) { this.sharePct = sharePct; }
        public List<MonthCalibrationReport> getMonths() { return months; }
        public void setMonths(List<MonthCalibrationReport> months) { this.months = months; }
        public List<TypicalDayCalibrationReport> getTypicalDays() { return typicalDays; }
        public void setTypicalDays(List<TypicalDayCalibrationReport> typicalDays) { this.typicalDays = typicalDays; }
        public List<String> getWarnings() { return warnings; }
        public void setWarnings(List<String> warnings) { this.warnings = warnings; }
    }

    private Long taskId;
    private String calibrationType = "NONE";
    private String calibrationMode = "BASELOAD_PRESERVING";
    private String reconciliationStrategy = "MONTHLY_STRICT";
    private String monthlyAggregationRule;
    private String crossYearCalendarAdjust;
    private Boolean coldStartUsed = Boolean.FALSE;
    private String coldStartTemplateLabel;
    private Boolean multiMeterMerged = Boolean.FALSE;
    private Integer activeMeterCount = 0;
    private Double fixedBaseloadKw;
    private Integer calibratedMonthCount = 0;
    private Integer typicalAnchorCount = 0;
    private Double learnedNonWorkdayRatio;
    private Double learnedVacationRatio;
    private Double totalTargetEnergyKwh;
    private Double totalBeforeEnergyKwh;
    private Double totalAfterEnergyKwh;
    private List<MonthCalibrationReport> months = new ArrayList<>();
    private List<TypicalDayCalibrationReport> typicalDays = new ArrayList<>();
    private List<MeterCalibrationSummary> meterSummaries = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();

    public EnergyCalibrationSummaryDto() {
    }

    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getCalibrationType() { return calibrationType; }
    public void setCalibrationType(String calibrationType) { this.calibrationType = calibrationType; }
    public String getCalibrationMode() { return calibrationMode; }
    public void setCalibrationMode(String calibrationMode) { this.calibrationMode = calibrationMode; }
    public String getReconciliationStrategy() { return reconciliationStrategy; }
    public void setReconciliationStrategy(String reconciliationStrategy) { this.reconciliationStrategy = reconciliationStrategy; }
    public String getMonthlyAggregationRule() { return monthlyAggregationRule; }
    public void setMonthlyAggregationRule(String monthlyAggregationRule) { this.monthlyAggregationRule = monthlyAggregationRule; }
    public String getCrossYearCalendarAdjust() { return crossYearCalendarAdjust; }
    public void setCrossYearCalendarAdjust(String crossYearCalendarAdjust) { this.crossYearCalendarAdjust = crossYearCalendarAdjust; }
    public Boolean getColdStartUsed() { return coldStartUsed; }
    public void setColdStartUsed(Boolean coldStartUsed) { this.coldStartUsed = coldStartUsed; }
    public String getColdStartTemplateLabel() { return coldStartTemplateLabel; }
    public void setColdStartTemplateLabel(String coldStartTemplateLabel) { this.coldStartTemplateLabel = coldStartTemplateLabel; }
    public Boolean getMultiMeterMerged() { return multiMeterMerged; }
    public void setMultiMeterMerged(Boolean multiMeterMerged) { this.multiMeterMerged = multiMeterMerged; }
    public Integer getActiveMeterCount() { return activeMeterCount; }
    public void setActiveMeterCount(Integer activeMeterCount) { this.activeMeterCount = activeMeterCount; }
    public Double getFixedBaseloadKw() { return fixedBaseloadKw; }
    public void setFixedBaseloadKw(Double fixedBaseloadKw) { this.fixedBaseloadKw = fixedBaseloadKw; }
    public Integer getCalibratedMonthCount() { return calibratedMonthCount; }
    public void setCalibratedMonthCount(Integer calibratedMonthCount) { this.calibratedMonthCount = calibratedMonthCount; }
    public Integer getTypicalAnchorCount() { return typicalAnchorCount; }
    public void setTypicalAnchorCount(Integer typicalAnchorCount) { this.typicalAnchorCount = typicalAnchorCount; }
    public Double getLearnedNonWorkdayRatio() { return learnedNonWorkdayRatio; }
    public void setLearnedNonWorkdayRatio(Double learnedNonWorkdayRatio) { this.learnedNonWorkdayRatio = learnedNonWorkdayRatio; }
    public Double getLearnedVacationRatio() { return learnedVacationRatio; }
    public void setLearnedVacationRatio(Double learnedVacationRatio) { this.learnedVacationRatio = learnedVacationRatio; }
    public Double getTotalTargetEnergyKwh() { return totalTargetEnergyKwh; }
    public void setTotalTargetEnergyKwh(Double totalTargetEnergyKwh) { this.totalTargetEnergyKwh = totalTargetEnergyKwh; }
    public Double getTotalBeforeEnergyKwh() { return totalBeforeEnergyKwh; }
    public void setTotalBeforeEnergyKwh(Double totalBeforeEnergyKwh) { this.totalBeforeEnergyKwh = totalBeforeEnergyKwh; }
    public Double getTotalAfterEnergyKwh() { return totalAfterEnergyKwh; }
    public void setTotalAfterEnergyKwh(Double totalAfterEnergyKwh) { this.totalAfterEnergyKwh = totalAfterEnergyKwh; }
    public List<MonthCalibrationReport> getMonths() { return months; }
    public void setMonths(List<MonthCalibrationReport> months) { this.months = months; }
    public List<TypicalDayCalibrationReport> getTypicalDays() { return typicalDays; }
    public void setTypicalDays(List<TypicalDayCalibrationReport> typicalDays) { this.typicalDays = typicalDays; }
    public List<MeterCalibrationSummary> getMeterSummaries() { return meterSummaries; }
    public void setMeterSummaries(List<MeterCalibrationSummary> meterSummaries) { this.meterSummaries = meterSummaries; }
    public List<String> getWarnings() { return warnings; }
    public void setWarnings(List<String> warnings) { this.warnings = warnings; }
}
