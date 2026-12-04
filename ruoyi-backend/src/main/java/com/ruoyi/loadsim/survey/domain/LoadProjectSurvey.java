package com.ruoyi.loadsim.survey.domain;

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
 * 项目前期能源费用托管调研收资表实体 (load_project_survey)
 */
@TableName("load_project_survey")
public class LoadProjectSurvey implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "survey_id", type = IdType.AUTO)
    private Long surveyId;

    private Long projectId;
    private String templateType;
    private String surveyStatus;
    private String unitName;
    private String contactName;
    private String contactPhone;
    private BigDecimal buildingAreaM2;
    private BigDecimal roofAreaM2;
    private BigDecimal heatingAreaM2;
    private BigDecimal transformerTotalKva;
    private BigDecimal annualElecFeeWan;
    private BigDecimal annualWaterFeeWan;
    private BigDecimal annualGasFeeWan;
    private BigDecimal annualHeatingFeeWan;
    private BigDecimal totalEnergyFeeWan;
    private Integer completenessPct;
    private Integer filledItemCount;
    private Integer totalItemCount;
    private String surveyJson;
    private String remark;
    private String surveyDate;
    private String surveyorName;
    private String updateBy;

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

    public Long getSurveyId() { return surveyId; }
    public void setSurveyId(Long surveyId) { this.surveyId = surveyId; }

    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }

    public String getTemplateType() { return templateType; }
    public void setTemplateType(String templateType) { this.templateType = templateType; }

    public String getSurveyStatus() { return surveyStatus; }
    public void setSurveyStatus(String surveyStatus) { this.surveyStatus = surveyStatus; }

    public String getUnitName() { return unitName; }
    public void setUnitName(String unitName) { this.unitName = unitName; }

    public String getContactName() { return contactName; }
    public void setContactName(String contactName) { this.contactName = contactName; }

    public String getContactPhone() { return contactPhone; }
    public void setContactPhone(String contactPhone) { this.contactPhone = contactPhone; }

    public BigDecimal getBuildingAreaM2() { return buildingAreaM2; }
    public void setBuildingAreaM2(BigDecimal buildingAreaM2) { this.buildingAreaM2 = buildingAreaM2; }

    public BigDecimal getRoofAreaM2() { return roofAreaM2; }
    public void setRoofAreaM2(BigDecimal roofAreaM2) { this.roofAreaM2 = roofAreaM2; }

    public BigDecimal getHeatingAreaM2() { return heatingAreaM2; }
    public void setHeatingAreaM2(BigDecimal heatingAreaM2) { this.heatingAreaM2 = heatingAreaM2; }

    public BigDecimal getTransformerTotalKva() { return transformerTotalKva; }
    public void setTransformerTotalKva(BigDecimal transformerTotalKva) { this.transformerTotalKva = transformerTotalKva; }

    public BigDecimal getAnnualElecFeeWan() { return annualElecFeeWan; }
    public void setAnnualElecFeeWan(BigDecimal annualElecFeeWan) { this.annualElecFeeWan = annualElecFeeWan; }

    public BigDecimal getAnnualWaterFeeWan() { return annualWaterFeeWan; }
    public void setAnnualWaterFeeWan(BigDecimal annualWaterFeeWan) { this.annualWaterFeeWan = annualWaterFeeWan; }

    public BigDecimal getAnnualGasFeeWan() { return annualGasFeeWan; }
    public void setAnnualGasFeeWan(BigDecimal annualGasFeeWan) { this.annualGasFeeWan = annualGasFeeWan; }

    public BigDecimal getAnnualHeatingFeeWan() { return annualHeatingFeeWan; }
    public void setAnnualHeatingFeeWan(BigDecimal annualHeatingFeeWan) { this.annualHeatingFeeWan = annualHeatingFeeWan; }

    public BigDecimal getTotalEnergyFeeWan() { return totalEnergyFeeWan; }
    public void setTotalEnergyFeeWan(BigDecimal totalEnergyFeeWan) { this.totalEnergyFeeWan = totalEnergyFeeWan; }

    public Integer getCompletenessPct() { return completenessPct; }
    public void setCompletenessPct(Integer completenessPct) { this.completenessPct = completenessPct; }

    public Integer getFilledItemCount() { return filledItemCount; }
    public void setFilledItemCount(Integer filledItemCount) { this.filledItemCount = filledItemCount; }

    public Integer getTotalItemCount() { return totalItemCount; }
    public void setTotalItemCount(Integer totalItemCount) { this.totalItemCount = totalItemCount; }

    public String getSurveyJson() { return surveyJson; }
    public void setSurveyJson(String surveyJson) { this.surveyJson = surveyJson; }

    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }

    public String getSurveyDate() { return surveyDate; }
    public void setSurveyDate(String surveyDate) { this.surveyDate = surveyDate; }

    public String getSurveyorName() { return surveyorName; }
    public void setSurveyorName(String surveyorName) { this.surveyorName = surveyorName; }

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
}
