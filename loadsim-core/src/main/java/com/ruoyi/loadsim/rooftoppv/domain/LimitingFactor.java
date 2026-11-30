package com.ruoyi.loadsim.rooftoppv.domain;

/**
 * 装机容量瓶颈约束标识
 */
public enum LimitingFactor {

    /**
     * 屋面可铺设面积受限（屋面物理上限 <= 消纳负荷上限，或未开启消纳约束）
     */
    ROOF_AREA_LIMITED("屋面面积受限"),

    /**
     * 消纳负荷受限（9:00~16:00 平均负荷上限 < 屋面物理装机容量，触发截断）
     */
    LOAD_CONSUMPTION_LIMITED("消纳负荷受限");

    private final String displayName;

    LimitingFactor(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
