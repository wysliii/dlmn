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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 手动输入的单日数据，包含 24 小时的负荷值（有功功率）
 */
@TableName("manual_day_data")
public class ManualDayData implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dataDate;

    /**
     * 24 小时负荷值，使用逗号分隔的字符串存储，例如 "0.1,0.2,..."
     */
    private String hourlyValues;

    private String remark;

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

    public Long getId() {
        return id;
    }
    public void setId(Long id) {
        this.id = id;
    }
    public Long getProjectId() {
        return projectId;
    }
    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }
    public LocalDate getDataDate() {
        return dataDate;
    }
    public void setDataDate(LocalDate dataDate) {
        this.dataDate = dataDate;
    }
    public String getHourlyValues() {
        return hourlyValues;
    }
    public void setHourlyValues(String hourlyValues) {
        this.hourlyValues = hourlyValues;
    }
    public String getRemark() {
        return remark;
    }
    public void setRemark(String remark) {
        this.remark = remark;
    }
    public Date getCreateTime() {
        return createTime;
    }
    public void setCreateTime(Date createTime) {
        this.createTime = createTime;
    }
    public String getDelFlag() {
        return delFlag;
    }
    public void setDelFlag(String delFlag) {
        this.delFlag = delFlag;
    }
    public Long getDelToken() {
        return delToken;
    }
    public void setDelToken(Long delToken) {
        this.delToken = delToken;
    }

    public List<Double> parseHourlyValuesList() {
        List<Double> list = new ArrayList<>(24);
        if (hourlyValues == null || hourlyValues.trim().isEmpty()) {
            for (int i = 0; i < 24; i++) {
                list.add(0.0);
            }
            return list;
        }
        String[] parts = hourlyValues.split(",");
        for (String p : parts) {
            try {
                double val = Double.parseDouble(p.trim());
                list.add(Double.isNaN(val) || Double.isInfinite(val) ? 0.0 : Math.max(0.0, val));
            } catch (NumberFormatException ignored) {
                list.add(0.0);
            }
        }
        // 保证严格输出 24 点
        if (list.size() < 24) {
            double last = list.isEmpty() ? 0.0 : list.get(list.size() - 1);
            while (list.size() < 24) {
                list.add(last);
            }
        } else if (list.size() > 24) {
            list = new ArrayList<>(list.subList(0, 24));
        }
        return list;
    }

    public void setHourlyValuesFromList(List<Double> list) {
        if (list == null || list.isEmpty()) {
            this.hourlyValues = "";
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(",");
            Double v = list.get(i);
            double val = (v == null || Double.isNaN(v) || Double.isInfinite(v)) ? 0.0 : Math.max(0.0, v);
            sb.append(String.format(Locale.US, "%.6f", val));
        }
        this.hourlyValues = sb.toString();
    }
}
