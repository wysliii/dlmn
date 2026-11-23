package com.ruoyi.loadsim.pvestimate.exception;

/**
 * 光伏发电量测算业务异常，携带建议返回前端的业务状态码
 */
public class PvEstimateException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int statusCode;

    public PvEstimateException(int statusCode, String message) {
        super(message);
        this.statusCode = statusCode;
    }

    public PvEstimateException(int statusCode, String message, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
    }

    public int getStatusCode() {
        return statusCode;
    }
}
