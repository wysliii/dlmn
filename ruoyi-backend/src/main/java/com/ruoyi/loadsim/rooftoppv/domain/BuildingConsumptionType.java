package com.ruoyi.loadsim.rooftoppv.domain;

/**
 * 建筑消纳约束类型枚举
 */
public enum BuildingConsumptionType {

    /**
     * 机关、医院等常规公共机构：装机功率不大于工作日 9:00 至 16:00 间平均负荷
     */
    GOV_HOSPITAL("机关/医院等常规公共机构", "装机功率不大于工作日 9:00~16:00 平均负荷"),

    /**
     * 有寒暑假的学校：装机功率不大于含寒暑假期间 9:00 至 16:00 间平均负荷
     */
    SCHOOL_WITH_VACATION("有寒暑假的学校", "装机功率不大于含寒暑假全口径 9:00~16:00 平均负荷"),

    /**
     * 仅做屋面物理容量评估，不开启消纳截断
     */
    NONE("仅屋面物理容量评估（不限制消纳）", "不开启消纳负荷上限截断");

    private final String displayName;
    private final String ruleDescription;

    BuildingConsumptionType(String displayName, String ruleDescription) {
        this.displayName = displayName;
        this.ruleDescription = ruleDescription;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getRuleDescription() {
        return ruleDescription;
    }
}
