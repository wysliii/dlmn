package com.ruoyi.core.api.dto;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Map;

/**
 * 8760 小时负荷模拟精度验证（留出交叉验证与算法横向对比）纯算法输入。
 */
public class TimeSeriesValidationInput implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long projectId = 1L;
    private Integer simYear = 2026;
    private String algorithmCode = "STL_FOURIER_AR";
    private String sceneType = "GENERAL";
    private Integer neighborK = 3;
    private Double arRho = 0.55;
    private Double noiseSigma = 0.0;
    private String splitStrategy = "FIVE_FOLD_BLOCK";
    private Double holdoutRatio = 0.20;
    private Long randomSeed = 20260876L;
    private Boolean compareAlgorithms = Boolean.TRUE;
    private String multiMeterMode = "BY_DATE_DIRECT";
    private Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> knownDayMap;
    private Map<String, Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>>> perMeterKnownDayMaps;
    private Map<LocalDate, String> calendarMap;

    public TimeSeriesValidationInput() {
    }

    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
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
    public String getSplitStrategy() { return splitStrategy; }
    public void setSplitStrategy(String splitStrategy) { this.splitStrategy = splitStrategy; }
    public Double getHoldoutRatio() { return holdoutRatio; }
    public void setHoldoutRatio(Double holdoutRatio) { this.holdoutRatio = holdoutRatio; }
    public Long getRandomSeed() { return randomSeed; }
    public void setRandomSeed(Long randomSeed) { this.randomSeed = randomSeed; }
    public Boolean getCompareAlgorithms() { return compareAlgorithms; }
    public void setCompareAlgorithms(Boolean compareAlgorithms) { this.compareAlgorithms = compareAlgorithms; }
    public String getMultiMeterMode() { return multiMeterMode; }
    public void setMultiMeterMode(String multiMeterMode) { this.multiMeterMode = multiMeterMode; }
    public Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> getKnownDayMap() { return knownDayMap; }
    public void setKnownDayMap(Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> knownDayMap) { this.knownDayMap = knownDayMap; }
    public Map<String, Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>>> getPerMeterKnownDayMaps() { return perMeterKnownDayMaps; }
    public void setPerMeterKnownDayMaps(Map<String, Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>>> perMeterKnownDayMaps) { this.perMeterKnownDayMaps = perMeterKnownDayMaps; }
    public Map<LocalDate, String> getCalendarMap() { return calendarMap; }
    public void setCalendarMap(Map<LocalDate, String> calendarMap) { this.calendarMap = calendarMap; }
}
