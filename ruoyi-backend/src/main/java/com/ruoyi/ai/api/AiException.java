package com.ruoyi.ai.api;

/**
 * AI 模块统一业务/网关异常
 */
public class AiException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final int statusCode;
    private final String errorCode;

    public AiException(String message) {
        this(500, "AI_ERROR", message, null);
    }

    public AiException(int statusCode, String errorCode, String message) {
        this(statusCode, errorCode, message, null);
    }

    public AiException(int statusCode, String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
        this.errorCode = errorCode != null ? errorCode : "AI_ERROR";
    }

    public int getStatusCode() {
        return statusCode;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public static AiException badRequest(String msg) {
        return new AiException(400, "AI_BAD_REQUEST", msg);
    }

    public static AiException disabled(String msg) {
        return new AiException(503, "AI_DISABLED", msg);
    }

    public static AiException rateLimited(String msg) {
        return new AiException(429, "AI_RATE_LIMITED", msg);
    }

    public static AiException upstreamError(String msg, Throwable cause) {
        return new AiException(502, "AI_UPSTREAM_ERROR", msg, cause);
    }

    public static AiException timeout(String msg, Throwable cause) {
        return new AiException(504, "AI_TIMEOUT", msg, cause);
    }

    public static AiException parseFailed(String msg, Throwable cause) {
        return new AiException(422, "AI_JSON_PARSE_FAILED", msg, cause);
    }
}
