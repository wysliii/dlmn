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
 * 路灯路段模板与光学/施工基线实体 (sl_road)
 */
@TableName("sl_road")
public class SlRoad implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "road_id", type = IdType.AUTO)
    private Long roadId;
    private Long projectId;
    private String clientUuid;
    private String lifecycleStage = "SURVEY";
    private String roadCode;
    private String district = "";
    private String roadName;
    private String roadGrade = "SECONDARY";
    private String defaultCabinetUuid;
    private String surveyGranularity = "FULL";
    private Integer estPoleCount;
    private BigDecimal roadWidth;
    private BigDecimal poleSpacing;
    private String layoutType = "DOUBLE_SYM";
    private String typicalFixtureStyle = "STANDARD_ARM";
    private Integer armDiameterMm;
    private String mountType = "SIDE";
    private String ledDimmingCap = "UNKNOWN";
    private String ballastType = "UNKNOWN";
    private String liftTruckAccess = "EASY";
    private String plannedStrategy = "TBD";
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
    private Integer surveyedPoleCount;
    @TableField(exist = false)
    private String defaultCabinetCode;

    public Long getRoadId() { return roadId; }
    public void setRoadId(Long roadId) { this.roadId = roadId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public String getClientUuid() { return clientUuid; }
    public void setClientUuid(String clientUuid) { this.clientUuid = clientUuid; }
    public String getLifecycleStage() { return lifecycleStage; }
    public void setLifecycleStage(String lifecycleStage) { this.lifecycleStage = lifecycleStage; }
    public String getRoadCode() { return roadCode; }
    public void setRoadCode(String roadCode) { this.roadCode = roadCode; }
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
    public String getRoadName() { return roadName; }
    public void setRoadName(String roadName) { this.roadName = roadName; }
    public String getRoadGrade() { return roadGrade; }
    public void setRoadGrade(String roadGrade) { this.roadGrade = roadGrade; }
    public String getDefaultCabinetUuid() { return defaultCabinetUuid; }
    public void setDefaultCabinetUuid(String defaultCabinetUuid) { this.defaultCabinetUuid = defaultCabinetUuid; }
    public String getSurveyGranularity() { return surveyGranularity; }
    public void setSurveyGranularity(String surveyGranularity) { this.surveyGranularity = surveyGranularity; }
    public Integer getEstPoleCount() { return estPoleCount; }
    public void setEstPoleCount(Integer estPoleCount) { this.estPoleCount = estPoleCount; }
    public BigDecimal getRoadWidth() { return roadWidth; }
    public void setRoadWidth(BigDecimal roadWidth) { this.roadWidth = roadWidth; }
    public BigDecimal getPoleSpacing() { return poleSpacing; }
    public void setPoleSpacing(BigDecimal poleSpacing) { this.poleSpacing = poleSpacing; }
    public String getLayoutType() { return layoutType; }
    public void setLayoutType(String layoutType) { this.layoutType = layoutType; }
    public String getTypicalFixtureStyle() { return typicalFixtureStyle; }
    public void setTypicalFixtureStyle(String typicalFixtureStyle) { this.typicalFixtureStyle = typicalFixtureStyle; }
    public Integer getArmDiameterMm() { return armDiameterMm; }
    public void setArmDiameterMm(Integer armDiameterMm) { this.armDiameterMm = armDiameterMm; }
    public String getMountType() { return mountType; }
    public void setMountType(String mountType) { this.mountType = mountType; }
    public String getLedDimmingCap() { return ledDimmingCap; }
    public void setLedDimmingCap(String ledDimmingCap) { this.ledDimmingCap = ledDimmingCap; }
    public String getBallastType() { return ballastType; }
    public void setBallastType(String ballastType) { this.ballastType = ballastType; }
    public String getLiftTruckAccess() { return liftTruckAccess; }
    public void setLiftTruckAccess(String liftTruckAccess) { this.liftTruckAccess = liftTruckAccess; }
    public String getPlannedStrategy() { return plannedStrategy; }
    public void setPlannedStrategy(String plannedStrategy) { this.plannedStrategy = plannedStrategy; }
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
    public Integer getSurveyedPoleCount() { return surveyedPoleCount; }
    public void setSurveyedPoleCount(Integer surveyedPoleCount) { this.surveyedPoleCount = surveyedPoleCount; }
    public String getDefaultCabinetCode() { return defaultCabinetCode; }
    public void setDefaultCabinetCode(String defaultCabinetCode) { this.defaultCabinetCode = defaultCabinetCode; }
}
