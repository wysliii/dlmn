package com.ruoyi.common.config;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.loadsim.pvestimate.exception.PvEstimateException;
import com.ruoyi.system.service.SysAuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import javax.servlet.http.HttpServletRequest;
import java.util.stream.Collectors;

/**
 * 若依跨域配置与全局异常处理器
 */
@Configuration
@RestControllerAdvice
public class CorsAndExceptionConfig {

    private static final Logger log = LoggerFactory.getLogger(CorsAndExceptionConfig.class);

    private final SysAuditLogService auditLogService;

    public CorsAndExceptionConfig(SysAuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        config.addAllowedOriginPattern("*");
        config.addAllowedHeader("*");
        config.addAllowedMethod("*");
        config.setMaxAge(1800L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsFilter(source);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public AjaxResult handleAccessDeniedException(AccessDeniedException e, HttpServletRequest request) {
        auditLogService.recordAccessDenied(request, e != null ? e.getMessage() : "权限不足");
        return AjaxResult.error(403, "权限不足，无法执行该操作，请联系管理员授权！");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public AjaxResult handleMethodArgumentNotValidException(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .distinct()
                .collect(Collectors.joining("；"));
        if (msg.isEmpty()) {
            msg = "请求参数校验失败";
        }
        return AjaxResult.error(400, msg);
    }

    @ExceptionHandler(PvEstimateException.class)
    public AjaxResult handlePvEstimateException(PvEstimateException e) {
        return AjaxResult.error(e.getStatusCode(), e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public AjaxResult handleException(Exception e) {
        log.error("系统运行异常: ", e);
        return AjaxResult.error(e.getMessage() != null ? e.getMessage() : "服务器内部错误");
    }
}
