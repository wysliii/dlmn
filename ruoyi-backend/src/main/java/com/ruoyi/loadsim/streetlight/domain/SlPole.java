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
 * 路灯灯杆与灯具普查及资产实体 (sl_pole)
 */
@TableName("sl_pole")
public class SlPole implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "pole_id", type = IdType.AUTO)
    private Long poleId;
    private Long projectId;
    private String clientUuid;
    private String lifecycleStage = "SURVEY";
    private String roadUuid;
    private String cabinetUuid;
    private String district = "";
    private String roadName;
    private String poleNo = "";
    private String existingCode = "";
    private String assetCode = "";
    private String pointRole = "SINGLE";
    private Integer repPoleCount = 1;
    private String fixtureStyle = "STANDARD_ARM";
    private String lampType = "HPS";
    private Integer mainHeadCount = 1;
    private Integer mainPowerW = 0;
    private Integer subHeadCount = 0;
    private Integer subPowerW = 0;
    private String ledDimmingCap = "UNKNOWN";
    private Integer retrofitPowerW;
    private String powerMode = "UNKNOWN";
    private String socketType = "NONE";
    private String poleMaterial = "STEEL";
    private String poleHeightBand = "10M";
    private String accessDoorStatus = "GOOD";
    private Integer hasPoleBreaker;
    private String treeOcclusion = "NONE";
    private String attachmentsJson = "[]";
    private String lampStatus = "UNKNOWN";
    private String poleIssuesJson = "[]";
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

    @TableField(exist = false)
    private Integer photoCount;
    @TableField(exist = false)
    private String cabinetTempCode;

    public Long getPoleId() { return poleId; }
    public void setPoleId(Long poleId) { this.poleId = poleId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public String getClientUuid() { return clientUuid; }
    public void setClientUuid(String clientUuid) { this.clientUuid = clientUuid; }
    public String getLifecycleStage() { return lifecycleStage; }
    public void setLifecycleStage(String lifecycleStage) { this.lifecycleStage = lifecycleStage; }
    public String getRoadUuid() { return roadUuid; }
    public void setRoadUuid(String roadUuid) { this.roadUuid = roadUuid; }
    public String getCabinetUuid() { return cabinetUuid; }
    public void setCabinetUuid(String cabinetUuid) { this.cabinetUuid = cabinetUuid; }
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
    public String getRoadName() { return roadName; }
    public void setRoadName(String roadName) { this.roadName = roadName; }
    public String getPoleNo() { return poleNo; }
    public void setPoleNo(String poleNo) { this.poleNo = poleNo; }
    public String getExistingCode() { return existingCode; }
    public void setExistingCode(String existingCode) { this.existingCode = existingCode; }
    public String getAssetCode() { return assetCode; }
    public void setAssetCode(String assetCode) { this.assetCode = assetCode; }
    public String getPointRole() { return pointRole; }
    public void setPointRole(String pointRole) { this.pointRole = pointRole; }
    public Integer getRepPoleCount() { return repPoleCount; }
    public void setRepPoleCount(Integer repPoleCount) { this.repPoleCount = repPoleCount; }
    public String getFixtureStyle() { return fixtureStyle; }
    public void setFixtureStyle(String fixtureStyle) { this.fixtureStyle = fixtureStyle; }
    public String getLampType() { return lampType; }
    public void setLampType(String lampType) { this.lampType = lampType; }
    public Integer getMainHeadCount() { return mainHeadCount; }
    public void setMainHeadCount(Integer mainHeadCount) { this.mainHeadCount = mainHeadCount; }
    public Integer getMainPowerW() { return mainPowerW; }
    public void setMainPowerW(Integer mainPowerW) { this.mainPowerW = mainPowerW; }
    public Integer getSubHeadCount() { return subHeadCount; }
    public void setSubHeadCount(Integer subHeadCount) { this.subHeadCount = subHeadCount; }
    public Integer getSubPowerW() { return subPowerW; }
    public void setSubPowerW(Integer subPowerW) { this.subPowerW = subPowerW; }
    public String getLedDimmingCap() { return ledDimmingCap; }
    public void setLedDimmingCap(String ledDimmingCap) { this.ledDimmingCap = ledDimmingCap; }
    public Integer getRetrofitPowerW() { return retrofitPowerW; }
    public void setRetrofitPowerW(Integer retrofitPowerW) { this.retrofitPowerW = retrofitPowerW; }
    public String getPowerMode() { return powerMode; }
    public void setPowerMode(String powerMode) { this.powerMode = powerMode; }
    public String getSocketType() { return socketType; }
    public void setSocketType(String socketType) { this.socketType = socketType; }
    public String getPoleMaterial() { return poleMaterial; }
    public void setPoleMaterial(String poleMaterial) { this.poleMaterial = poleMaterial; }
    public String getPoleHeightBand() { return poleHeightBand; }
    public void setPoleHeightBand(String poleHeightBand) { this.poleHeightBand = poleHeightBand; }
    public String getAccessDoorStatus() { return accessDoorStatus; }
    public void setAccessDoorStatus(String accessDoorStatus) { this.accessDoorStatus = accessDoorStatus; }
    public Integer getHasPoleBreaker() { return hasPoleBreaker; }
    public void setHasPoleBreaker(Integer hasPoleBreaker) { this.hasPoleBreaker = hasPoleBreaker; }
    public String getTreeOcclusion() { return treeOcclusion; }
    public void setTreeOcclusion(String treeOcclusion) { this.treeOcclusion = treeOcclusion; }
    public String getAttachmentsJson() { return attachmentsJson; }
    public void setAttachmentsJson(String attachmentsJson) { this.attachmentsJson = attachmentsJson; }
    public String getLampStatus() { return lampStatus; }
    public void setLampStatus(String lampStatus) { this.lampStatus = lampStatus; }
    public String getPoleIssuesJson() { return poleIssuesJson; }
    public void setPoleIssuesJson(String poleIssuesJson) { this.poleIssuesJson = poleIssuesJson; }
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
    public String getCabinetTempCode() { return cabinetTempCode; }
    public void setCabinetTempCode(String cabinetTempCode) { this.cabinetTempCode = cabinetTempCode; }
}
