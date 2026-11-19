package com.ruoyi.loadsim.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

/**
 * 分类保存的时序负荷/出力数据集实体
 * 支持分类：
 * - ELECTRIC_BASE : 电力日常基础负荷 (D列)
 * - ELECTRIC_EXT  : 电力其他扩展负荷 (F列)
 * - HEAT_PUMP_LOAD: 热泵运行负荷 (E列)
 * - PV_BASELINE   : 光伏基准出力/实测发电曲线 (AE列)
 */
@TableName("load_categorized_dataset")
public class LoadCategorizedDataset implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String CAT_ELECTRIC_BASE = "ELECTRIC_BASE";
    public static final String CAT_ELECTRIC_EXT = "ELECTRIC_EXT";
    public static final String CAT_HEAT_PUMP = "HEAT_PUMP_LOAD";
    public static final String CAT_PV_BASELINE = "PV_BASELINE";

    @TableId(type = IdType.AUTO)
    private Long datasetId;

    private Long projectId;

    private String category;

    private String datasetName;

    private String fileName;

    /** 功率单位: kW 或 W */
    private String unit;

    private BigDecimal scaleFactor;

    /** 光伏基准出力对应的参考装机容量 (kWp) */
    private BigDecimal referenceCapKw;

    private Integer pointCount;

    /** TYPICAL_24H / SAMPLE_DAYS / FULL_8760 */
    private String seriesMode;

    private BigDecimal totalEnergyKwh;

    private BigDecimal peakPowerKw;

    private String timestampsJson;

    private String seriesJson;

    /** 1=当前项目该分类默认激活数据集, 0=备选历史数据集 */
    private Integer isDefault;

    private String remark;

    private String createBy;

    private Date createTime;

    @TableLogic(value = "0", delval = "2")
    private String delFlag;

    @TableField(exist = false)
    private List<Double> series;

    @TableField(exist = false)
    private List<String> timestamps;

    @TableField(exist = false)
    private List<Double> preview24h;

    public Long getDatasetId() { return datasetId; }
    public void setDatasetId(Long datasetId) { this.datasetId = datasetId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getDatasetName() { return datasetName; }
    public void setDatasetName(String datasetName) { this.datasetName = datasetName; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public BigDecimal getScaleFactor() { return scaleFactor; }
    public void setScaleFactor(BigDecimal scaleFactor) { this.scaleFactor = scaleFactor; }
    public BigDecimal getReferenceCapKw() { return referenceCapKw; }
    public void setReferenceCapKw(BigDecimal referenceCapKw) { this.referenceCapKw = referenceCapKw; }
    public Integer getPointCount() { return pointCount; }
    public void setPointCount(Integer pointCount) { this.pointCount = pointCount; }
    public String getSeriesMode() { return seriesMode; }
    public void setSeriesMode(String seriesMode) { this.seriesMode = seriesMode; }
    public BigDecimal getTotalEnergyKwh() { return totalEnergyKwh; }
    public void setTotalEnergyKwh(BigDecimal totalEnergyKwh) { this.totalEnergyKwh = totalEnergyKwh; }
    public BigDecimal getPeakPowerKw() { return peakPowerKw; }
    public void setPeakPowerKw(BigDecimal peakPowerKw) { this.peakPowerKw = peakPowerKw; }
    public String getTimestampsJson() { return timestampsJson; }
    public void setTimestampsJson(String timestampsJson) { this.timestampsJson = timestampsJson; }
    public String getSeriesJson() { return seriesJson; }
    public void setSeriesJson(String seriesJson) { this.seriesJson = seriesJson; }
    public Integer getIsDefault() { return isDefault; }
    public void setIsDefault(Integer isDefault) { this.isDefault = isDefault; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public List<Double> getSeries() { return series; }
    public void setSeries(List<Double> series) { this.series = series; }
    public List<String> getTimestamps() { return timestamps; }
    public void setTimestamps(List<String> timestamps) { this.timestamps = timestamps; }
    public List<Double> getPreview24h() { return preview24h; }
    public void setPreview24h(List<Double> preview24h) { this.preview24h = preview24h; }
}
