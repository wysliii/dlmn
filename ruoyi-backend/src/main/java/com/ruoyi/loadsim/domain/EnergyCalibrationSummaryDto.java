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
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
    }

    private Long taskId;
    private String calibrationType = "NONE";
    private String calibrationMode = "BASELOAD_PRESERVING";
    private Double fixedBaseloadKw;
    private Integer calibratedMonthCount = 0;
    private Double totalTargetEnergyKwh;
    private Double totalBeforeEnergyKwh;
    private Double totalAfterEnergyKwh;
    private List<MonthCalibrationReport> months = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();

    public EnergyCalibrationSummaryDto() {
    }

    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getCalibrationType() { return calibrationType; }
    public void setCalibrationType(String calibrationType) { this.calibrationType = calibrationType; }
    public String getCalibrationMode() { return calibrationMode; }
    public void setCalibrationMode(String calibrationMode) { this.calibrationMode = calibrationMode; }
    public Double getFixedBaseloadKw() { return fixedBaseloadKw; }
    public void setFixedBaseloadKw(Double fixedBaseloadKw) { this.fixedBaseloadKw = fixedBaseloadKw; }
    public Integer getCalibratedMonthCount() { return calibratedMonthCount; }
    public void setCalibratedMonthCount(Integer calibratedMonthCount) { this.calibratedMonthCount = calibratedMonthCount; }
    public Double getTotalTargetEnergyKwh() { return totalTargetEnergyKwh; }
    public void setTotalTargetEnergyKwh(Double totalTargetEnergyKwh) { this.totalTargetEnergyKwh = totalTargetEnergyKwh; }
    public Double getTotalBeforeEnergyKwh() { return totalBeforeEnergyKwh; }
    public void setTotalBeforeEnergyKwh(Double totalBeforeEnergyKwh) { this.totalBeforeEnergyKwh = totalBeforeEnergyKwh; }
    public Double getTotalAfterEnergyKwh() { return totalAfterEnergyKwh; }
    public void setTotalAfterEnergyKwh(Double totalAfterEnergyKwh) { this.totalAfterEnergyKwh = totalAfterEnergyKwh; }
    public List<MonthCalibrationReport> getMonths() { return months; }
    public void setMonths(List<MonthCalibrationReport> months) { this.months = months; }
    public List<String> getWarnings() { return warnings; }
    public void setWarnings(List<String> warnings) { this.warnings = warnings; }
}
