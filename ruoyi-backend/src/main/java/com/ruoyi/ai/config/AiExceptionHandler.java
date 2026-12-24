package com.ruoyi.ai.config;

import com.ruoyi.ai.api.AiException;
import com.ruoyi.common.core.domain.AjaxResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * AI 模块独立异常处理（全局捕获 AiException，不修改 CorsAndExceptionConfig）。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(AiExceptionHandler.class);

    @ExceptionHandler(AiException.class)
    public AjaxResult handleAiException(AiException ex) {
        if (ex.getStatusCode() >= 500) {
            log.warn("AI 异常 [{}]: {}", ex.getErrorCode(), ex.getMessage());
        }
        AjaxResult res = AjaxResult.error(ex.getStatusCode(), ex.getMessage());
        res.put("errorCode", ex.getErrorCode());
        return res;
    }
}
