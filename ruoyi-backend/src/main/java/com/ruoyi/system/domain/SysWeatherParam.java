package com.ruoyi.system.domain;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.util.Date;

/**
 * 运维管理 - GB 50736-2012 室外空气计算气象参数实体 (sys_weather_param)
 */
@TableName("sys_weather_param")
@JsonIgnoreProperties(ignoreUnknown = true)
public class SysWeatherParam implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String cityKey;
    private String provinceName = "内蒙古自治区";
    private String leagueCity = "";
    private String cityName;
    private String stationName = "";
    private String stationId = "";
    private Integer isEstimated = 0;
    private String sourceDesc = "";
    private String statisticsYears = "1971-2000";

    private String latitudeDms = "";
    private String longitudeDms = "";
    private Double latitude;
    private Double longitude;
    private Double elevationM;

    /** 供暖室外计算温度 (℃) — 热负荷计算核心字段 */
    private Double heatingOutdoorTempC;
    private Double winterVentilationTempC;
    private Double winterAcTempC;
    private Integer winterAcRhPct;
    private Double winterAvgWindSpeed;
    private String winterPrevailingDir = "";
    private Double winterPressureHpa;
    private Integer winterSunshinePct;
    private Integer maxFrostDepthCm;

    private Double annualMeanTempC;
    private Double summerAcDryBulbC;
    private Double summerAcWetBulbC;
    private Double summerAcDailyMeanC;
    private Double summerVentilationTempC;
    private Integer summerVentilationRhPct;
    private Double summerAvgWindSpeed;
    private Double summerPressureHpa;

    @TableField("days_le_5c")
    private Integer daysLe5c;
    @TableField("period_le_5c")
    private String periodLe5c = "";
    @TableField("avg_temp_le_5c")
    private Double avgTempLe5c;
    @TableField("days_le_8c")
    private Integer daysLe8c;
    @TableField("period_le_8c")
    private String periodLe8c = "";
    @TableField("avg_temp_le_8c")
    private Double avgTempLe8c;

    private Double extremeMaxTempC;
    private Double extremeMinTempC;

    /** 下辖旗县区匹配别名，逗号分隔 */
    private String aliases = "";
    private Integer sortOrder = 0;
    /** 0=启用 1=停用 */
    private String status = "0";
    private String remark = "";

    private String createBy;
    private Date createTime;
    private String updateBy;
    private Date updateTime;

    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonIgnore
    private Long delToken = 0L;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCityKey() { return cityKey; }
    public void setCityKey(String cityKey) { this.cityKey = cityKey; }
    public String getProvinceName() { return provinceName; }
    public void setProvinceName(String provinceName) { this.provinceName = provinceName; }
    public String getLeagueCity() { return leagueCity; }
    public void setLeagueCity(String leagueCity) { this.leagueCity = leagueCity; }
    public String getCityName() { return cityName; }
    public void setCityName(String cityName) { this.cityName = cityName; }
    public String getStationName() { return stationName; }
    public void setStationName(String stationName) { this.stationName = stationName; }
    public String getStationId() { return stationId; }
    public void setStationId(String stationId) { this.stationId = stationId; }
    public Integer getIsEstimated() { return isEstimated; }
    public void setIsEstimated(Integer isEstimated) { this.isEstimated = isEstimated; }
    public String getSourceDesc() { return sourceDesc; }
    public void setSourceDesc(String sourceDesc) { this.sourceDesc = sourceDesc; }
    public String getStatisticsYears() { return statisticsYears; }
    public void setStatisticsYears(String statisticsYears) { this.statisticsYears = statisticsYears; }
    public String getLatitudeDms() { return latitudeDms; }
    public void setLatitudeDms(String latitudeDms) { this.latitudeDms = latitudeDms; }
    public String getLongitudeDms() { return longitudeDms; }
    public void setLongitudeDms(String longitudeDms) { this.longitudeDms = longitudeDms; }
    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }
    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }
    public Double getElevationM() { return elevationM; }
    public void setElevationM(Double elevationM) { this.elevationM = elevationM; }
    public Double getHeatingOutdoorTempC() { return heatingOutdoorTempC; }
    public void setHeatingOutdoorTempC(Double heatingOutdoorTempC) { this.heatingOutdoorTempC = heatingOutdoorTempC; }
    public Double getWinterVentilationTempC() { return winterVentilationTempC; }
    public void setWinterVentilationTempC(Double winterVentilationTempC) { this.winterVentilationTempC = winterVentilationTempC; }
    public Double getWinterAcTempC() { return winterAcTempC; }
    public void setWinterAcTempC(Double winterAcTempC) { this.winterAcTempC = winterAcTempC; }
    public Integer getWinterAcRhPct() { return winterAcRhPct; }
    public void setWinterAcRhPct(Integer winterAcRhPct) { this.winterAcRhPct = winterAcRhPct; }
    public Double getWinterAvgWindSpeed() { return winterAvgWindSpeed; }
    public void setWinterAvgWindSpeed(Double winterAvgWindSpeed) { this.winterAvgWindSpeed = winterAvgWindSpeed; }
    public String getWinterPrevailingDir() { return winterPrevailingDir; }
    public void setWinterPrevailingDir(String winterPrevailingDir) { this.winterPrevailingDir = winterPrevailingDir; }
    public Double getWinterPressureHpa() { return winterPressureHpa; }
    public void setWinterPressureHpa(Double winterPressureHpa) { this.winterPressureHpa = winterPressureHpa; }
    public Integer getWinterSunshinePct() { return winterSunshinePct; }
    public void setWinterSunshinePct(Integer winterSunshinePct) { this.winterSunshinePct = winterSunshinePct; }
    public Integer getMaxFrostDepthCm() { return maxFrostDepthCm; }
    public void setMaxFrostDepthCm(Integer maxFrostDepthCm) { this.maxFrostDepthCm = maxFrostDepthCm; }
    public Double getAnnualMeanTempC() { return annualMeanTempC; }
    public void setAnnualMeanTempC(Double annualMeanTempC) { this.annualMeanTempC = annualMeanTempC; }
    public Double getSummerAcDryBulbC() { return summerAcDryBulbC; }
    public void setSummerAcDryBulbC(Double summerAcDryBulbC) { this.summerAcDryBulbC = summerAcDryBulbC; }
    public Double getSummerAcWetBulbC() { return summerAcWetBulbC; }
    public void setSummerAcWetBulbC(Double summerAcWetBulbC) { this.summerAcWetBulbC = summerAcWetBulbC; }
    public Double getSummerAcDailyMeanC() { return summerAcDailyMeanC; }
    public void setSummerAcDailyMeanC(Double summerAcDailyMeanC) { this.summerAcDailyMeanC = summerAcDailyMeanC; }
    public Double getSummerVentilationTempC() { return summerVentilationTempC; }
    public void setSummerVentilationTempC(Double summerVentilationTempC) { this.summerVentilationTempC = summerVentilationTempC; }
    public Integer getSummerVentilationRhPct() { return summerVentilationRhPct; }
    public void setSummerVentilationRhPct(Integer summerVentilationRhPct) { this.summerVentilationRhPct = summerVentilationRhPct; }
    public Double getSummerAvgWindSpeed() { return summerAvgWindSpeed; }
    public void setSummerAvgWindSpeed(Double summerAvgWindSpeed) { this.summerAvgWindSpeed = summerAvgWindSpeed; }
    public Double getSummerPressureHpa() { return summerPressureHpa; }
    public void setSummerPressureHpa(Double summerPressureHpa) { this.summerPressureHpa = summerPressureHpa; }
    public Integer getDaysLe5c() { return daysLe5c; }
    public void setDaysLe5c(Integer daysLe5c) { this.daysLe5c = daysLe5c; }
    public String getPeriodLe5c() { return periodLe5c; }
    public void setPeriodLe5c(String periodLe5c) { this.periodLe5c = periodLe5c; }
    public Double getAvgTempLe5c() { return avgTempLe5c; }
    public void setAvgTempLe5c(Double avgTempLe5c) { this.avgTempLe5c = avgTempLe5c; }
    public Integer getDaysLe8c() { return daysLe8c; }
    public void setDaysLe8c(Integer daysLe8c) { this.daysLe8c = daysLe8c; }
    public String getPeriodLe8c() { return periodLe8c; }
    public void setPeriodLe8c(String periodLe8c) { this.periodLe8c = periodLe8c; }
    public Double getAvgTempLe8c() { return avgTempLe8c; }
    public void setAvgTempLe8c(Double avgTempLe8c) { this.avgTempLe8c = avgTempLe8c; }
    public Double getExtremeMaxTempC() { return extremeMaxTempC; }
    public void setExtremeMaxTempC(Double extremeMaxTempC) { this.extremeMaxTempC = extremeMaxTempC; }
    public Double getExtremeMinTempC() { return extremeMinTempC; }
    public void setExtremeMinTempC(Double extremeMinTempC) { this.extremeMinTempC = extremeMinTempC; }
    public String getAliases() { return aliases; }
    public void setAliases(String aliases) { this.aliases = aliases; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public String getUpdateBy() { return updateBy; }
    public void setUpdateBy(String updateBy) { this.updateBy = updateBy; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public Long getDelToken() { return delToken; }
    public void setDelToken(Long delToken) { this.delToken = delToken; }
}
