package com.ruoyi.loadsim.survey.service;

/**
 * 收资表免登录分享链接校验异常（携带语义化状态码：404不存在 / 410已停用或过期 / 403只读或禁止操作）
 */
public class SurveyShareInvalidException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final int code;

    public SurveyShareInvalidException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
