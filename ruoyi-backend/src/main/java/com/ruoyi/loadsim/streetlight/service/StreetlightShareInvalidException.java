package com.ruoyi.loadsim.streetlight.service;

/**
 * 路灯扫码免登录外链访问异常（400/403/404/429）
 */
public class StreetlightShareInvalidException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final int code;

    public StreetlightShareInvalidException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
