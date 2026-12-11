package com.ruoyi.loadsim.domain;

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
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 电力负荷模拟项目主表 load_project（支持多级树形组织架构）
 */
@TableName("load_project")
public class LoadProject implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String NODE_TYPE_GROUP = "GROUP";
    public static final String NODE_TYPE_PROJECT = "PROJECT";

    @TableId(value = "project_id", type = IdType.AUTO)
    private Long projectId;

    /** 父节点项目ID（0代表顶级根节点） */
    private Long parentId;

    /** 祖级列表（如 0,1,5） */
    private String ancestors;

    /** 节点类型：GROUP-区域/分组目录，PROJECT-独立测算项目 */
    private String nodeType;

    /** 同级显示排序 */
    private Integer orderNum;

    private String projectCode;
    private String projectName;
    private String regionName;
    private String provinceName;
    private String cityName;
    private String districtName;
    private String locationAddress;
    private Double longitude;
    private Double latitude;
    private String voltageLevel;
    private Integer defaultYear;
    /** 场景类型: GENERAL / OFFICE / SCHOOL / HOSPITAL_24H / NORTH_HEATING */
    private String sceneType;
    private String remark;
    private String createBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /** 删除标志（0代表存在 2代表删除） */
    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    /** 逻辑删除唯一防冲突令牌（0=有效，>0=已删除主键ID） */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonIgnore
    private Long delToken = 0L;

    /** 扩展统计字段：该项目下已上传批次数量 */
    @TableField(exist = false)
    private Long batchCount;
    /** 扩展统计字段：该项目下已累加实测天数 */
    @TableField(exist = false)
    private Long aggregatedDayCount;
    /** 扩展统计字段：该项目下已生成模拟任务数量 */
    @TableField(exist = false)
    private Long simTaskCount;

    /** 树形扩展字段 */
    @TableField(exist = false)
    private String parentName;
    @TableField(exist = false)
    private Integer level;
    @TableField(exist = false)
    private String treePath;
    @TableField(exist = false)
    private Integer childCount;
    @TableField(exist = false)
    private Integer descendantProjectCount;
    @TableField(exist = false)
    private Boolean hasPvStorage;
    @TableField(exist = false)
    private Boolean hasRooftopPv;
    @TableField(exist = false)
    private Long rollupBatchCount;
    @TableField(exist = false)
    private Long rollupAggregatedDayCount;
    @TableField(exist = false)
    private Long rollupSimTaskCount;
    @TableField(exist = false)
    private Integer rollupPvStorageCount;
    @TableField(exist = false)
    private Integer rollupRooftopPvCount;
    @TableField(exist = false)
    private Boolean readOnlyNavGroup;
    @TableField(exist = false)
    private Boolean hasStaleModules;
    @TableField(exist = false)
    private Integer staleModuleCount;
    @TableField(exist = false)
    private String surveyTemplateType;
    @TableField(exist = false)
    private String surveyStatus;
    @TableField(exist = false)
    private Integer surveyCompletenessPct;
    @TableField(exist = false)
    private Boolean clearLocation;
    @TableField(exist = false)
    private List<LoadProject> children = new ArrayList<>();

    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getParentId() { return parentId; }
    public void setParentId(Long parentId) { this.parentId = parentId; }
    public String getAncestors() { return ancestors; }
    public void setAncestors(String ancestors) { this.ancestors = ancestors; }
    public String getNodeType() { return nodeType; }
    public void setNodeType(String nodeType) { this.nodeType = nodeType; }
    public Integer getOrderNum() { return orderNum; }
    public void setOrderNum(Integer orderNum) { this.orderNum = orderNum; }
    public String getProjectCode() { return projectCode; }
    public void setProjectCode(String projectCode) { this.projectCode = projectCode; }
    public String getProjectName() { return projectName; }
    public void setProjectName(String projectName) { this.projectName = projectName; }
    public String getRegionName() { return regionName; }
    public void setRegionName(String regionName) { this.regionName = regionName; }
    public String getProvinceName() { return provinceName; }
    public void setProvinceName(String provinceName) { this.provinceName = provinceName; }
    public String getCityName() { return cityName; }
    public void setCityName(String cityName) { this.cityName = cityName; }
    public String getDistrictName() { return districtName; }
    public void setDistrictName(String districtName) { this.districtName = districtName; }
    public String getLocationAddress() { return locationAddress; }
    public void setLocationAddress(String locationAddress) { this.locationAddress = locationAddress; }
    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }
    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }
    public String getVoltageLevel() { return voltageLevel; }
    public void setVoltageLevel(String voltageLevel) { this.voltageLevel = voltageLevel; }
    public Integer getDefaultYear() { return defaultYear; }
    public void setDefaultYear(Integer defaultYear) { this.defaultYear = defaultYear; }
    public String getSceneType() { return sceneType; }
    public void setSceneType(String sceneType) { this.sceneType = sceneType; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public Long getDelToken() { return delToken; }
    public void setDelToken(Long delToken) { this.delToken = delToken; }
    public Long getBatchCount() { return batchCount; }
    public void setBatchCount(Long batchCount) { this.batchCount = batchCount; }
    public Long getAggregatedDayCount() { return aggregatedDayCount; }
    public void setAggregatedDayCount(Long aggregatedDayCount) { this.aggregatedDayCount = aggregatedDayCount; }
    public Long getSimTaskCount() { return simTaskCount; }
    public void setSimTaskCount(Long simTaskCount) { this.simTaskCount = simTaskCount; }
    public String getParentName() { return parentName; }
    public void setParentName(String parentName) { this.parentName = parentName; }
    public Integer getLevel() { return level; }
    public void setLevel(Integer level) { this.level = level; }
    public String getTreePath() { return treePath; }
    public void setTreePath(String treePath) { this.treePath = treePath; }
    public Integer getChildCount() { return childCount; }
    public void setChildCount(Integer childCount) { this.childCount = childCount; }
    public Integer getDescendantProjectCount() { return descendantProjectCount; }
    public void setDescendantProjectCount(Integer descendantProjectCount) { this.descendantProjectCount = descendantProjectCount; }
    public Boolean getHasPvStorage() { return hasPvStorage; }
    public void setHasPvStorage(Boolean hasPvStorage) { this.hasPvStorage = hasPvStorage; }
    public Boolean getHasRooftopPv() { return hasRooftopPv; }
    public void setHasRooftopPv(Boolean hasRooftopPv) { this.hasRooftopPv = hasRooftopPv; }
    public Long getRollupBatchCount() { return rollupBatchCount; }
    public void setRollupBatchCount(Long rollupBatchCount) { this.rollupBatchCount = rollupBatchCount; }
    public Long getRollupAggregatedDayCount() { return rollupAggregatedDayCount; }
    public void setRollupAggregatedDayCount(Long rollupAggregatedDayCount) { this.rollupAggregatedDayCount = rollupAggregatedDayCount; }
    public Long getRollupSimTaskCount() { return rollupSimTaskCount; }
    public void setRollupSimTaskCount(Long rollupSimTaskCount) { this.rollupSimTaskCount = rollupSimTaskCount; }
    public Integer getRollupPvStorageCount() { return rollupPvStorageCount; }
    public void setRollupPvStorageCount(Integer rollupPvStorageCount) { this.rollupPvStorageCount = rollupPvStorageCount; }
    public Integer getRollupRooftopPvCount() { return rollupRooftopPvCount; }
    public void setRollupRooftopPvCount(Integer rollupRooftopPvCount) { this.rollupRooftopPvCount = rollupRooftopPvCount; }
    public Boolean getReadOnlyNavGroup() { return readOnlyNavGroup; }
    public void setReadOnlyNavGroup(Boolean readOnlyNavGroup) { this.readOnlyNavGroup = readOnlyNavGroup; }
    public Boolean getHasStaleModules() { return hasStaleModules; }
    public void setHasStaleModules(Boolean hasStaleModules) { this.hasStaleModules = hasStaleModules; }
    public Integer getStaleModuleCount() { return staleModuleCount; }
    public void setStaleModuleCount(Integer staleModuleCount) { this.staleModuleCount = staleModuleCount; }
    public String getSurveyTemplateType() { return surveyTemplateType; }
    public void setSurveyTemplateType(String surveyTemplateType) { this.surveyTemplateType = surveyTemplateType; }
    public String getSurveyStatus() { return surveyStatus; }
    public void setSurveyStatus(String surveyStatus) { this.surveyStatus = surveyStatus; }
    public Integer getSurveyCompletenessPct() { return surveyCompletenessPct; }
    public void setSurveyCompletenessPct(Integer surveyCompletenessPct) { this.surveyCompletenessPct = surveyCompletenessPct; }
    public Boolean getClearLocation() { return clearLocation; }
    public void setClearLocation(Boolean clearLocation) { this.clearLocation = clearLocation; }
    public List<LoadProject> getChildren() { return children; }
    public void setChildren(List<LoadProject> children) { this.children = children; }

    @JsonIgnore
    public boolean isGroupNode() {
        return NODE_TYPE_GROUP.equalsIgnoreCase(this.nodeType);
    }
}
