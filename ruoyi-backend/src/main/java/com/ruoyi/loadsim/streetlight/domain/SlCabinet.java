package com.ruoyi.loadsim.streetlight.domain;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;

/**
 * 路灯配电控制柜普查与资产实体 (sl_cabinet)
 */
@TableName("sl_cabinet")
public class SlCabinet implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "cabinet_id", type = IdType.AUTO)
    private Long cabinetId;
    private Long projectId;
    private String clientUuid;
    private String lifecycleStage = "SURVEY";
    private String tempCode;
    private String existingCode = "";
    private String assetCode = "";
    private String district = "";
    private String roadName;
    private String cabinetOwnership = "UNKNOWN";
    private String phaseType = "UNKNOWN";
    private Integer mainBreakerAmp;
    private String ctRatio = "UNKNOWN";
    private Integer loopCount;
    private String contactorSpec = "";
    private String controlMode = "UNKNOWN";
    private String currentSchedule = "UNKNOWN";
    private String meterAccountNo = "";
    private String meterAssetNo = "";
    private BigDecimal meterReading;
    private Integer hasRcd;
    private String spaceStatus = "ENOUGH";
    private Integer signalLevel;
    private Integer hasMixedLoad;
    private String mixedLoadTypesJson = "[]";
    private Integer estLampCount;
    private BigDecimal longitude;
    private BigDecimal latitude;
    private BigDecimal gpsAccuracy;
    private Integer isCoordAdjusted = 0;
    private Integer needMapFix = 0;
    private String iotDeviceUid = "";
    private String commProtocol = "";
    private String auditStatus = "SUBMITTED";
    private String auditRemark = "";
    private String remark = "";
    private String surveyorName = "";
    private String createDeviceId = "";
    private Long shareId;
    private String createBy = "share";
    private String updateBy = "share";

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date updateTime;

    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonIgnore
    private Long delToken = 0L;

    /** 非持久化：前端展示关联照片数与带杆统计 */
    @TableField(exist = false)
    private Integer photoCount;
    @TableField(exist = false)
    private Integer linkedPoleCount;
    @TableField(exist = false)
    private Integer linkedHeadCount;

    public Long getCabinetId() { return cabinetId; }
    public void setCabinetId(Long cabinetId) { this.cabinetId = cabinetId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public String getClientUuid() { return clientUuid; }
    public void setClientUuid(String clientUuid) { this.clientUuid = clientUuid; }
    public String getLifecycleStage() { return lifecycleStage; }
    public void setLifecycleStage(String lifecycleStage) { this.lifecycleStage = lifecycleStage; }
    public String getTempCode() { return tempCode; }
    public void setTempCode(String tempCode) { this.tempCode = tempCode; }
    public String getExistingCode() { return existingCode; }
    public void setExistingCode(String existingCode) { this.existingCode = existingCode; }
    public String getAssetCode() { return assetCode; }
    public void setAssetCode(String assetCode) { this.assetCode = assetCode; }
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
    public String getRoadName() { return roadName; }
    public void setRoadName(String roadName) { this.roadName = roadName; }
    public String getCabinetOwnership() { return cabinetOwnership; }
    public void setCabinetOwnership(String cabinetOwnership) { this.cabinetOwnership = cabinetOwnership; }
    public String getPhaseType() { return phaseType; }
    public void setPhaseType(String phaseType) { this.phaseType = phaseType; }
    public Integer getMainBreakerAmp() { return mainBreakerAmp; }
    public void setMainBreakerAmp(Integer mainBreakerAmp) { this.mainBreakerAmp = mainBreakerAmp; }
    public String getCtRatio() { return ctRatio; }
    public void setCtRatio(String ctRatio) { this.ctRatio = ctRatio; }
    public Integer getLoopCount() { return loopCount; }
    public void setLoopCount(Integer loopCount) { this.loopCount = loopCount; }
    public String getContactorSpec() { return contactorSpec; }
    public void setContactorSpec(String contactorSpec) { this.contactorSpec = contactorSpec; }
    public String getControlMode() { return controlMode; }
    public void setControlMode(String controlMode) { this.controlMode = controlMode; }
    public String getCurrentSchedule() { return currentSchedule; }
    public void setCurrentSchedule(String currentSchedule) { this.currentSchedule = currentSchedule; }
    public String getMeterAccountNo() { return meterAccountNo; }
    public void setMeterAccountNo(String meterAccountNo) { this.meterAccountNo = meterAccountNo; }
    public String getMeterAssetNo() { return meterAssetNo; }
    public void setMeterAssetNo(String meterAssetNo) { this.meterAssetNo = meterAssetNo; }
    public BigDecimal getMeterReading() { return meterReading; }
    public void setMeterReading(BigDecimal meterReading) { this.meterReading = meterReading; }
    public Integer getHasRcd() { return hasRcd; }
    public void setHasRcd(Integer hasRcd) { this.hasRcd = hasRcd; }
    public String getSpaceStatus() { return spaceStatus; }
    public void setSpaceStatus(String spaceStatus) { this.spaceStatus = spaceStatus; }
    public Integer getSignalLevel() { return signalLevel; }
    public void setSignalLevel(Integer signalLevel) { this.signalLevel = signalLevel; }
    public Integer getHasMixedLoad() { return hasMixedLoad; }
    public void setHasMixedLoad(Integer hasMixedLoad) { this.hasMixedLoad = hasMixedLoad; }
    public String getMixedLoadTypesJson() { return mixedLoadTypesJson; }
    public void setMixedLoadTypesJson(String mixedLoadTypesJson) { this.mixedLoadTypesJson = mixedLoadTypesJson; }
    public Integer getEstLampCount() { return estLampCount; }
    public void setEstLampCount(Integer estLampCount) { this.estLampCount = estLampCount; }
    public BigDecimal getLongitude() { return longitude; }
    public void setLongitude(BigDecimal longitude) { this.longitude = longitude; }
    public BigDecimal getLatitude() { return latitude; }
    public void setLatitude(BigDecimal latitude) { this.latitude = latitude; }
    public BigDecimal getGpsAccuracy() { return gpsAccuracy; }
    public void setGpsAccuracy(BigDecimal gpsAccuracy) { this.gpsAccuracy = gpsAccuracy; }
    public Integer getIsCoordAdjusted() { return isCoordAdjusted; }
    public void setIsCoordAdjusted(Integer isCoordAdjusted) { this.isCoordAdjusted = isCoordAdjusted; }
    public Integer getNeedMapFix() { return needMapFix; }
    public void setNeedMapFix(Integer needMapFix) { this.needMapFix = needMapFix; }
    public String getIotDeviceUid() { return iotDeviceUid; }
    public void setIotDeviceUid(String iotDeviceUid) { this.iotDeviceUid = iotDeviceUid; }
    public String getCommProtocol() { return commProtocol; }
    public void setCommProtocol(String commProtocol) { this.commProtocol = commProtocol; }
    public String getAuditStatus() { return auditStatus; }
    public void setAuditStatus(String auditStatus) { this.auditStatus = auditStatus; }
    public String getAuditRemark() { return auditRemark; }
    public void setAuditRemark(String auditRemark) { this.auditRemark = auditRemark; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public String getSurveyorName() { return surveyorName; }
    public void setSurveyorName(String surveyorName) { this.surveyorName = surveyorName; }
    public String getCreateDeviceId() { return createDeviceId; }
    public void setCreateDeviceId(String createDeviceId) { this.createDeviceId = createDeviceId; }
    public Long getShareId() { return shareId; }
    public void setShareId(Long shareId) { this.shareId = shareId; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public String getUpdateBy() { return updateBy; }
    public void setUpdateBy(String updateBy) { this.updateBy = updateBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public Long getDelToken() { return delToken; }
    public void setDelToken(Long delToken) { this.delToken = delToken; }
    public Integer getPhotoCount() { return photoCount; }
    public void setPhotoCount(Integer photoCount) { this.photoCount = photoCount; }
    public Integer getLinkedPoleCount() { return linkedPoleCount; }
    public void setLinkedPoleCount(Integer linkedPoleCount) { this.linkedPoleCount = linkedPoleCount; }
    public Integer getLinkedHeadCount() { return linkedHeadCount; }
    public void setLinkedHeadCount(Integer linkedHeadCount) { this.linkedHeadCount = linkedHeadCount; }
}
