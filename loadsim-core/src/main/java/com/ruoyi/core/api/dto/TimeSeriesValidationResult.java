package com.ruoyi.core.api.dto;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.List;

/**
 * 8760 小时负荷模拟精度验证（ASHRAE Guideline 14 / FEMP 5.0 / IPMVP Option D）结果对象。
 */
public class TimeSeriesValidationResult implements Serializable {

    private static final long serialVersionUID = 1L;

    public static class MetricSummary implements Serializable {
        private static final long serialVersionUID = 1L;

        private Integer dayCount;
        private Integer hourCount;
        private Double measuredMeanKw;
        private Double simulatedMeanKw;
        private Double nmbePct;
        private Double cvRmsePct;
        private Double r2;
        private Double maeKw;
        private Double rmseKw;
        private Double ldcTop10NmbePct;
        private Double ldcTop10CvRmsePct;
        private Double ldcTop20NmbePct;
        private Double ldcTop20CvRmsePct;
        private Double peakBiasPct;
        private Double actualPeakKw;
        private Double simulatedPeakKw;
        private Boolean ashrae14HourlyPass;
        private Boolean r2RecommendedPass;
        private Boolean ipmvpHourlyPass;

        public MetricSummary() {
        }

        public Integer getDayCount() { return dayCount; }
        public void setDayCount(Integer dayCount) { this.dayCount = dayCount; }
        public Integer getHourCount() { return hourCount; }
        public void setHourCount(Integer hourCount) { this.hourCount = hourCount; }
        public Double getMeasuredMeanKw() { return measuredMeanKw; }
        public void setMeasuredMeanKw(Double measuredMeanKw) { this.measuredMeanKw = measuredMeanKw; }
        public Double getSimulatedMeanKw() { return simulatedMeanKw; }
        public void setSimulatedMeanKw(Double simulatedMeanKw) { this.simulatedMeanKw = simulatedMeanKw; }
        public Double getNmbePct() { return nmbePct; }
        public void setNmbePct(Double nmbePct) { this.nmbePct = nmbePct; }
        public Double getCvRmsePct() { return cvRmsePct; }
        public void setCvRmsePct(Double cvRmsePct) { this.cvRmsePct = cvRmsePct; }
        public Double getR2() { return r2; }
        public void setR2(Double r2) { this.r2 = r2; }
        public Double getMaeKw() { return maeKw; }
        public void setMaeKw(Double maeKw) { this.maeKw = maeKw; }
        public Double getRmseKw() { return rmseKw; }
        public void setRmseKw(Double rmseKw) { this.rmseKw = rmseKw; }
        public Double getLdcTop10NmbePct() { return ldcTop10NmbePct; }
        public void setLdcTop10NmbePct(Double ldcTop10NmbePct) { this.ldcTop10NmbePct = ldcTop10NmbePct; }
        public Double getLdcTop10CvRmsePct() { return ldcTop10CvRmsePct; }
        public void setLdcTop10CvRmsePct(Double ldcTop10CvRmsePct) { this.ldcTop10CvRmsePct = ldcTop10CvRmsePct; }
        public Double getLdcTop20NmbePct() { return ldcTop20NmbePct; }
        public void setLdcTop20NmbePct(Double ldcTop20NmbePct) { this.ldcTop20NmbePct = ldcTop20NmbePct; }
        public Double getLdcTop20CvRmsePct() { return ldcTop20CvRmsePct; }
        public void setLdcTop20CvRmsePct(Double ldcTop20CvRmsePct) { this.ldcTop20CvRmsePct = ldcTop20CvRmsePct; }
        public Double getPeakBiasPct() { return peakBiasPct; }
        public void setPeakBiasPct(Double peakBiasPct) { this.peakBiasPct = peakBiasPct; }
        public Double getActualPeakKw() { return actualPeakKw; }
        public void setActualPeakKw(Double actualPeakKw) { this.actualPeakKw = actualPeakKw; }
        public Double getSimulatedPeakKw() { return simulatedPeakKw; }
        public void setSimulatedPeakKw(Double simulatedPeakKw) { this.simulatedPeakKw = simulatedPeakKw; }
        public Boolean getAshrae14HourlyPass() { return ashrae14HourlyPass; }
        public void setAshrae14HourlyPass(Boolean ashrae14HourlyPass) { this.ashrae14HourlyPass = ashrae14HourlyPass; }
        public Boolean getR2RecommendedPass() { return r2RecommendedPass; }
        public void setR2RecommendedPass(Boolean r2RecommendedPass) { this.r2RecommendedPass = r2RecommendedPass; }
        public Boolean getIpmvpHourlyPass() { return ipmvpHourlyPass; }
        public void setIpmvpHourlyPass(Boolean ipmvpHourlyPass) { this.ipmvpHourlyPass = ipmvpHourlyPass; }
    }

    public static class DayTypeValidationMetrics implements Serializable {
        private static final long serialVersionUID = 1L;

        private String dayType;
        private String dayTypeLabel;
        private MetricSummary metrics;

        public DayTypeValidationMetrics() {
        }

        public String getDayType() { return dayType; }
        public void setDayType(String dayType) { this.dayType = dayType; }
        public String getDayTypeLabel() { return dayTypeLabel; }
        public void setDayTypeLabel(String dayTypeLabel) { this.dayTypeLabel = dayTypeLabel; }
        public MetricSummary getMetrics() { return metrics; }
        public void setMetrics(MetricSummary metrics) { this.metrics = metrics; }
    }

    public static class AlgorithmComparisonRow implements Serializable {
        private static final long serialVersionUID = 1L;

        private String algorithmCode;
        private String algorithmLabel;
        private Boolean currentSelected;
        private Boolean recommended;
        private MetricSummary metrics;

        public AlgorithmComparisonRow() {
        }

        public String getAlgorithmCode() { return algorithmCode; }
        public void setAlgorithmCode(String algorithmCode) { this.algorithmCode = algorithmCode; }
        public String getAlgorithmLabel() { return algorithmLabel; }
        public void setAlgorithmLabel(String algorithmLabel) { this.algorithmLabel = algorithmLabel; }
        public Boolean getCurrentSelected() { return currentSelected; }
        public void setCurrentSelected(Boolean currentSelected) { this.currentSelected = currentSelected; }
        public Boolean getRecommended() { return recommended; }
        public void setRecommended(Boolean recommended) { this.recommended = recommended; }
        public MetricSummary getMetrics() { return metrics; }
        public void setMetrics(MetricSummary metrics) { this.metrics = metrics; }
    }

    public static class LdcCurvePoint implements Serializable {
        private static final long serialVersionUID = 1L;

        private Double percentilePct;
        private Double actualKw;
        private Double simulatedKw;
        private Boolean inTop10;
        private Boolean inTop20;

        public LdcCurvePoint() {
        }

        public Double getPercentilePct() { return percentilePct; }
        public void setPercentilePct(Double percentilePct) { this.percentilePct = percentilePct; }
        public Double getActualKw() { return actualKw; }
        public void setActualKw(Double actualKw) { this.actualKw = actualKw; }
        public Double getSimulatedKw() { return simulatedKw; }
        public void setSimulatedKw(Double simulatedKw) { this.simulatedKw = simulatedKw; }
        public Boolean getInTop10() { return inTop10; }
        public void setInTop10(Boolean inTop10) { this.inTop10 = inTop10; }
        public Boolean getInTop20() { return inTop20; }
        public void setInTop20(Boolean inTop20) { this.inTop20 = inTop20; }
    }

    public static class HoldoutDayDetail implements Serializable {
        private static final long serialVersionUID = 1L;

        private LocalDate dataDate;
        private String dayType;
        private String dataSourceType;
        private Integer foldIndex;
        private Double actualEnergyKwh;
        private Double simulatedEnergyKwh;
        private Double dailyBiasPct;
        private Double dailyCvRmsePct;
        private Double actualPeakKw;
        private Double simulatedPeakKw;
        private List<Double> actualHourlyKw;
        private List<Double> simulatedHourlyKw;

        public HoldoutDayDetail() {
        }

        public LocalDate getDataDate() { return dataDate; }
        public void setDataDate(LocalDate dataDate) { this.dataDate = dataDate; }
        public String getDayType() { return dayType; }
        public void setDayType(String dayType) { this.dayType = dayType; }
        public String getDataSourceType() { return dataSourceType; }
        public void setDataSourceType(String dataSourceType) { this.dataSourceType = dataSourceType; }
        public Integer getFoldIndex() { return foldIndex; }
        public void setFoldIndex(Integer foldIndex) { this.foldIndex = foldIndex; }
        public Double getActualEnergyKwh() { return actualEnergyKwh; }
        public void setActualEnergyKwh(Double actualEnergyKwh) { this.actualEnergyKwh = actualEnergyKwh; }
        public Double getSimulatedEnergyKwh() { return simulatedEnergyKwh; }
        public void setSimulatedEnergyKwh(Double simulatedEnergyKwh) { this.simulatedEnergyKwh = simulatedEnergyKwh; }
        public Double getDailyBiasPct() { return dailyBiasPct; }
        public void setDailyBiasPct(Double dailyBiasPct) { this.dailyBiasPct = dailyBiasPct; }
        public Double getDailyCvRmsePct() { return dailyCvRmsePct; }
        public void setDailyCvRmsePct(Double dailyCvRmsePct) { this.dailyCvRmsePct = dailyCvRmsePct; }
        public Double getActualPeakKw() { return actualPeakKw; }
        public void setActualPeakKw(Double actualPeakKw) { this.actualPeakKw = actualPeakKw; }
        public Double getSimulatedPeakKw() { return simulatedPeakKw; }
        public void setSimulatedPeakKw(Double simulatedPeakKw) { this.simulatedPeakKw = simulatedPeakKw; }
        public List<Double> getActualHourlyKw() { return actualHourlyKw; }
        public void setActualHourlyKw(List<Double> actualHourlyKw) { this.actualHourlyKw = actualHourlyKw; }
        public List<Double> getSimulatedHourlyKw() { return simulatedHourlyKw; }
        public void setSimulatedHourlyKw(List<Double> simulatedHourlyKw) { this.simulatedHourlyKw = simulatedHourlyKw; }
    }

    private Boolean evaluable;
    private String message;
    private String algorithmCode;
    private String sceneType;
    private Integer neighborK;
    private Double arRho;
    private String splitStrategy;
    private String splitStrategyLabel;
    private String effectiveMultiMeterMode;
    private Double holdoutRatio;
    private Integer foldCount;
    private Integer totalCleanDays;
    private Integer excludedAbnormalDays;
    private Double excludedRatioPct;
    private Integer evaluatedDays;
    private Integer evaluatedHours;
    private String sampleSufficiency;
    private String complianceGrade;
    private String complianceLabel;
    private MetricSummary overallMetrics;
    private List<DayTypeValidationMetrics> dayTypeMetrics;
    private List<AlgorithmComparisonRow> algorithmComparisons;
    private String recommendedAlgorithm;
    private List<LdcCurvePoint> ldcCurve;
    private List<HoldoutDayDetail> dayDetails;
    private List<String> warnings;

    public TimeSeriesValidationResult() {
    }

    public Boolean getEvaluable() { return evaluable; }
    public void setEvaluable(Boolean evaluable) { this.evaluable = evaluable; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public String getAlgorithmCode() { return algorithmCode; }
    public void setAlgorithmCode(String algorithmCode) { this.algorithmCode = algorithmCode; }
    public String getSceneType() { return sceneType; }
    public void setSceneType(String sceneType) { this.sceneType = sceneType; }
    public Integer getNeighborK() { return neighborK; }
    public void setNeighborK(Integer neighborK) { this.neighborK = neighborK; }
    public Double getArRho() { return arRho; }
    public void setArRho(Double arRho) { this.arRho = arRho; }
    public String getSplitStrategy() { return splitStrategy; }
    public void setSplitStrategy(String splitStrategy) { this.splitStrategy = splitStrategy; }
    public String getSplitStrategyLabel() { return splitStrategyLabel; }
    public void setSplitStrategyLabel(String splitStrategyLabel) { this.splitStrategyLabel = splitStrategyLabel; }
    public String getEffectiveMultiMeterMode() { return effectiveMultiMeterMode; }
    public void setEffectiveMultiMeterMode(String effectiveMultiMeterMode) { this.effectiveMultiMeterMode = effectiveMultiMeterMode; }
    public Double getHoldoutRatio() { return holdoutRatio; }
    public void setHoldoutRatio(Double holdoutRatio) { this.holdoutRatio = holdoutRatio; }
    public Integer getFoldCount() { return foldCount; }
    public void setFoldCount(Integer foldCount) { this.foldCount = foldCount; }
    public Integer getTotalCleanDays() { return totalCleanDays; }
    public void setTotalCleanDays(Integer totalCleanDays) { this.totalCleanDays = totalCleanDays; }
    public Integer getExcludedAbnormalDays() { return excludedAbnormalDays; }
    public void setExcludedAbnormalDays(Integer excludedAbnormalDays) { this.excludedAbnormalDays = excludedAbnormalDays; }
    public Double getExcludedRatioPct() { return excludedRatioPct; }
    public void setExcludedRatioPct(Double excludedRatioPct) { this.excludedRatioPct = excludedRatioPct; }
    public Integer getEvaluatedDays() { return evaluatedDays; }
    public void setEvaluatedDays(Integer evaluatedDays) { this.evaluatedDays = evaluatedDays; }
    public Integer getEvaluatedHours() { return evaluatedHours; }
    public void setEvaluatedHours(Integer evaluatedHours) { this.evaluatedHours = evaluatedHours; }
    public String getSampleSufficiency() { return sampleSufficiency; }
    public void setSampleSufficiency(String sampleSufficiency) { this.sampleSufficiency = sampleSufficiency; }
    public String getComplianceGrade() { return complianceGrade; }
    public void setComplianceGrade(String complianceGrade) { this.complianceGrade = complianceGrade; }
    public String getComplianceLabel() { return complianceLabel; }
    public void setComplianceLabel(String complianceLabel) { this.complianceLabel = complianceLabel; }
    public MetricSummary getOverallMetrics() { return overallMetrics; }
    public void setOverallMetrics(MetricSummary overallMetrics) { this.overallMetrics = overallMetrics; }
    public List<DayTypeValidationMetrics> getDayTypeMetrics() { return dayTypeMetrics; }
    public void setDayTypeMetrics(List<DayTypeValidationMetrics> dayTypeMetrics) { this.dayTypeMetrics = dayTypeMetrics; }
    public List<AlgorithmComparisonRow> getAlgorithmComparisons() { return algorithmComparisons; }
    public void setAlgorithmComparisons(List<AlgorithmComparisonRow> algorithmComparisons) { this.algorithmComparisons = algorithmComparisons; }
    public String getRecommendedAlgorithm() { return recommendedAlgorithm; }
    public void setRecommendedAlgorithm(String recommendedAlgorithm) { this.recommendedAlgorithm = recommendedAlgorithm; }
    public List<LdcCurvePoint> getLdcCurve() { return ldcCurve; }
    public void setLdcCurve(List<LdcCurvePoint> ldcCurve) { this.ldcCurve = ldcCurve; }
    public List<HoldoutDayDetail> getDayDetails() { return dayDetails; }
    public void setDayDetails(List<HoldoutDayDetail> dayDetails) { this.dayDetails = dayDetails; }
    public List<String> getWarnings() { return warnings; }
    public void setWarnings(List<String> warnings) { this.warnings = warnings; }
}
