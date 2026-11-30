package com.ruoyi.core.api.dto;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Map;

/**
 * 8760 小时电力负荷时序模拟纯算法输入（零 Spring/MyBatis 依赖）。
 */
public class TimeSeriesInput implements Serializable {

    private static final long serialVersionUID = 1L;

    public static class KnownHourSample implements Serializable {
        private static final long serialVersionUID = 1L;
        private Double activePower;
        private Double reactivePower;
        private String sampleMode;
        private String qualityStatus;

        public KnownHourSample() {
        }

        public KnownHourSample(Double activePower, Double reactivePower, String sampleMode, String qualityStatus) {
            this.activePower = activePower;
            this.reactivePower = reactivePower;
            this.sampleMode = sampleMode;
            this.qualityStatus = qualityStatus;
        }

        public Double getActivePower() { return activePower; }
        public void setActivePower(Double activePower) { this.activePower = activePower; }
        public Double getReactivePower() { return reactivePower; }
        public void setReactivePower(Double reactivePower) { this.reactivePower = reactivePower; }
        public String getSampleMode() { return sampleMode; }
        public void setSampleMode(String sampleMode) { this.sampleMode = sampleMode; }
        public String getQualityStatus() { return qualityStatus; }
        public void setQualityStatus(String qualityStatus) { this.qualityStatus = qualityStatus; }
    }

    private Long projectId = 1L;
    private Long simTaskId;
    private Integer simYear = 2026;
    private String algorithmCode = "STL_FOURIER_AR";
    private String sceneType = "GENERAL";
    private Integer neighborK = 3;
    private Double arRho = 0.55;
    private Double noiseSigma = 0.0;
    private Boolean strict8760 = Boolean.TRUE;
    private Map<LocalDate, Map<Integer, KnownHourSample>> knownDayMap;
    private Map<LocalDate, String> calendarMap;

    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getSimTaskId() { return simTaskId; }
    public void setSimTaskId(Long simTaskId) { this.simTaskId = simTaskId; }
    public Integer getSimYear() { return simYear; }
    public void setSimYear(Integer simYear) { this.simYear = simYear; }
    public String getAlgorithmCode() { return algorithmCode; }
    public void setAlgorithmCode(String algorithmCode) { this.algorithmCode = algorithmCode; }
    public String getSceneType() { return sceneType; }
    public void setSceneType(String sceneType) { this.sceneType = sceneType; }
    public Integer getNeighborK() { return neighborK; }
    public void setNeighborK(Integer neighborK) { this.neighborK = neighborK; }
    public Double getArRho() { return arRho; }
    public void setArRho(Double arRho) { this.arRho = arRho; }
    public Double getNoiseSigma() { return noiseSigma; }
    public void setNoiseSigma(Double noiseSigma) { this.noiseSigma = noiseSigma; }
    public Boolean getStrict8760() { return strict8760; }
    public void setStrict8760(Boolean strict8760) { this.strict8760 = strict8760; }
    public Map<LocalDate, Map<Integer, KnownHourSample>> getKnownDayMap() { return knownDayMap; }
    public void setKnownDayMap(Map<LocalDate, Map<Integer, KnownHourSample>> knownDayMap) { this.knownDayMap = knownDayMap; }
    public Map<LocalDate, String> getCalendarMap() { return calendarMap; }
    public void setCalendarMap(Map<LocalDate, String> calendarMap) { this.calendarMap = calendarMap; }
}
