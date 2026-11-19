package com.ruoyi.common.enums;

/**
 * 操作人类别枚举
 */
public enum OperatorType {
    OTHER(0, "其它"),
    MANAGE(1, "后台用户"),
    MOBILE(2, "手机端用户");

    private final int code;
    private final String label;

    OperatorType(int code, String label) {
        this.code = code;
        this.label = label;
    }

    public int getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }
}
