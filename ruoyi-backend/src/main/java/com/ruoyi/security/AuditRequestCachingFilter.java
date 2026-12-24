package com.ruoyi.security;

import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;

/**
 * 审计请求体缓存过滤器：
 * 对体积 <= 64KB 的 /api/** JSON 请求启用可重读缓冲，确保外层安全拦截时也能审计真实请求参数与 projectId。
 */
@Component
public class AuditRequestCachingFilter extends OncePerRequestFilter {

    public static final int MAX_CACHE_BYTES = 65536;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        if (shouldCacheJsonBody(request) && !(request instanceof ContentCachingRequestWrapper)) {
            ContentCachingRequestWrapper wrapped = new ContentCachingRequestWrapper(request, MAX_CACHE_BYTES);
            filterChain.doFilter(wrapped, response);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean shouldCacheJsonBody(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        String uri = request.getRequestURI();
        if (uri == null || !uri.startsWith("/api/")) {
            return false;
        }
        String contentType = request.getContentType();
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).contains("application/json")) {
            return false;
        }
        long len = request.getContentLengthLong();
        return len <= MAX_CACHE_BYTES;
    }
}
