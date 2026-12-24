package com.ruoyi.security;

import com.ruoyi.system.service.SysUserService;
import io.jsonwebtoken.Claims;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * JWT 请求认证过滤器：校验所有受保护 API 请求的 Token 合法性、吊销状态、密码版本号与用户状态
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenService tokenService;
    private final SysUserService userService;
    private final AuthSessionManager sessionManager;

    public JwtAuthenticationFilter(
            JwtTokenService tokenService,
            SysUserService userService,
            AuthSessionManager sessionManager) {
        this.tokenService = tokenService;
        this.userService = userService;
        this.sessionManager = sessionManager;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String token = tokenService.extractToken(request);
        if (token != null && !token.isEmpty() && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                Claims claims = tokenService.parseToken(token);
                String jti = claims.getId();
                if (!sessionManager.isRevoked(jti, token)) {
                    String username = claims.getSubject();
                    if (username != null) {
                        LoginUser loginUser = sessionManager.getOrLoadUser(
                                username,
                                () -> userService.loadLoginUserByUsername(username));
                        if (loginUser != null && loginUser.isEnabled() && isPasswordVersionValid(claims, loginUser)) {
                            UsernamePasswordAuthenticationToken authToken =
                                    new UsernamePasswordAuthenticationToken(loginUser, null, loginUser.getAuthorities());
                            authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                            SecurityContextHolder.getContext().setAuthentication(authToken);
                        }
                    }
                }
            } catch (Exception ignored) {
                // Token 过期、签名篡改或格式非法时保持未认证状态，由 SecurityEntryPoint 返回 401
            }
        }
        filterChain.doFilter(request, response);
    }

    private boolean isPasswordVersionValid(Claims claims, LoginUser loginUser) {
        Object verObj = claims.get("pwdVer");
        long tokenVer = (verObj instanceof Number) ? ((Number) verObj).longValue() : 0L;
        long dbVer = (loginUser.getUser() != null && loginUser.getUser().getPwdVer() != null)
                ? loginUser.getUser().getPwdVer()
                : 0L;
        return tokenVer >= dbVer;
    }
}
