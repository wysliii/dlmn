package com.ruoyi.common.config;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.core.api.LicenseException;
import com.ruoyi.loadsim.pvestimate.exception.PvEstimateException;
import com.ruoyi.system.service.SysAuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import jakarta.servlet.http.HttpServletRequest;
import java.time.format.DateTimeParseException;
import java.util.stream.Collectors;

/**
 * 若依跨域配置与全局异常处理器（严格防止内部堆栈与敏感异常信息泄露）
 */
@Configuration
@RestControllerAdvice
public class CorsAndExceptionConfig {

    private static final Logger log = LoggerFactory.getLogger(CorsAndExceptionConfig.class);

    @Value("${cors.allowed-origin-patterns:http://localhost:*,http://127.0.0.1:*,http://192.168.*:*,http://10.*:*,http://172.*:*}")
    private String allowedOriginPatterns;

    private final SysAuditLogService auditLogService;

    public CorsAndExceptionConfig(SysAuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        if (allowedOriginPatterns != null && !allowedOriginPatterns.trim().isEmpty()) {
            for (String pattern : allowedOriginPatterns.split(",")) {
                String p = pattern.trim();
                if (!p.isEmpty()) {
                    config.addAllowedOriginPattern(p);
                }
            }
        }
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
        String userMsg = (e != null && e.getMessage() != null && !e.getMessage().trim().isEmpty()
                && !e.getMessage().contains("Access is denied"))
                ? e.getMessage()
                : "权限不足，无法执行该操作，请联系管理员授权！";
        return AjaxResult.error(403, userMsg);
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

    @ExceptionHandler(LicenseException.class)
    public ResponseEntity<AjaxResult> handleLicenseException(LicenseException e) {
        String code = e.getCode() != null ? e.getCode() : "L000";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(AjaxResult.error(403, "[授权受限 " + code + "] " + e.getMessage()));
    }

    @ExceptionHandler(PvEstimateException.class)
    public AjaxResult handlePvEstimateException(PvEstimateException e) {
        return AjaxResult.error(e.getStatusCode(), e.getMessage());
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class, DateTimeParseException.class})
    public AjaxResult handleBusinessException(RuntimeException e) {
        String msg = e.getMessage();
        return AjaxResult.error(500, (msg != null && !msg.trim().isEmpty()) ? msg : "请求参数或业务状态异常");
    }

    @ExceptionHandler(Exception.class)
    public AjaxResult handleException(Exception e) {
        log.error("系统运行异常: ", e);
        return AjaxResult.error(500, "服务器内部处理异常，请稍后重试或联系系统管理员！");
    }
}
