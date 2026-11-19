package com.ruoyi.common.enums;

/**
 * 业务操作类型枚举（用于操作审计日志分类）
 */
public enum BusinessType {
    OTHER(0, "其它"),
    INSERT(1, "新增"),
    UPDATE(2, "修改"),
    DELETE(3, "删除"),
    GRANT(4, "授权"),
    EXPORT(5, "导出"),
    IMPORT(6, "导入"),
    EXECUTE(7, "执行/计算"),
    CLEAN(8, "清空/重置");

    private final int code;
    private final String label;

    BusinessType(int code, String label) {
        this.code = code;
        this.label = label;
    }

    public int getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public static String labelOf(Integer code) {
        if (code == null) {
            return OTHER.label;
        }
        for (BusinessType type : values()) {
            if (type.code == code) {
                return type.label;
            }
        }
        return OTHER.label;
    }
}
