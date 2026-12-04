package com.ruoyi.loadsim.domain;

import java.io.Serializable;

/**
 * 8760 小时负荷模拟精度验证请求参数 DTO（只读留出交叉验证与算法横向对比）。
 */
public class SimulationValidationRequestDto implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long projectId = 1L;
    private Long taskId;
    private Integer simYear;
    private String algorithmCode;
    private Integer neighborK;
    private Double arRho;
    private Double noiseSigma;
    private String sceneType;
    private String multiMeterMode = "BY_DATE_DIRECT";
    /** 留出验证划分策略：FIVE_FOLD_BLOCK（默认5折按周块） / WEEKLY_BLOCK（单次按周块留出） / STRATIFIED_RANDOM（按日类型分层随机） */
    private String splitStrategy = "FIVE_FOLD_BLOCK";
    /** 留出比例（仅单次留出策略生效，范围 0.10 ~ 0.30，默认 0.20） */
    private Double holdoutRatio = 0.20;
    /** 是否横向对比 STL_FOURIER_AR / IDW_WEIGHTED / NEAREST_COPY 三种算法（默认 true） */
    private Boolean compareAlgorithms = Boolean.TRUE;

    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public Integer getSimYear() { return simYear; }
    public void setSimYear(Integer simYear) { this.simYear = simYear; }
    public String getAlgorithmCode() { return algorithmCode; }
    public void setAlgorithmCode(String algorithmCode) { this.algorithmCode = algorithmCode; }
    public Integer getNeighborK() { return neighborK; }
    public void setNeighborK(Integer neighborK) { this.neighborK = neighborK; }
    public Double getArRho() { return arRho; }
    public void setArRho(Double arRho) { this.arRho = arRho; }
    public Double getNoiseSigma() { return noiseSigma; }
    public void setNoiseSigma(Double noiseSigma) { this.noiseSigma = noiseSigma; }
    public String getSceneType() { return sceneType; }
    public void setSceneType(String sceneType) { this.sceneType = sceneType; }
    public String getMultiMeterMode() { return multiMeterMode; }
    public void setMultiMeterMode(String multiMeterMode) { this.multiMeterMode = multiMeterMode; }
    public String getSplitStrategy() { return splitStrategy; }
    public void setSplitStrategy(String splitStrategy) { this.splitStrategy = splitStrategy; }
    public Double getHoldoutRatio() { return holdoutRatio; }
    public void setHoldoutRatio(Double holdoutRatio) { this.holdoutRatio = holdoutRatio; }
    public Boolean getCompareAlgorithms() { return compareAlgorithms; }
    public void setCompareAlgorithms(Boolean compareAlgorithms) { this.compareAlgorithms = compareAlgorithms; }
}
