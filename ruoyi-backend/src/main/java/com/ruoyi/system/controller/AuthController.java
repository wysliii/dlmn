package com.ruoyi.system.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.utils.ClientInfoUtils;
import com.ruoyi.security.AuthSessionManager;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.service.SysAuditLogService;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysSecurityPolicyService;
import com.ruoyi.system.service.SysUserService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 认证登录、动态菜单路由与个人中心控制器
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final SysUserService userService;
    private final SysMenuService menuService;
    private final JwtTokenService tokenService;
    private final SysAuditLogService auditLogService;
    private final AuthSessionManager sessionManager;
    private final SysSecurityPolicyService securityPolicyService;

    public AuthController(
            SysUserService userService,
            SysMenuService menuService,
            JwtTokenService tokenService,
            SysAuditLogService auditLogService,
            AuthSessionManager sessionManager,
            SysSecurityPolicyService securityPolicyService) {
        this.userService = userService;
        this.menuService = menuService;
        this.tokenService = tokenService;
        this.auditLogService = auditLogService;
        this.sessionManager = sessionManager;
        this.securityPolicyService = securityPolicyService;
    }

    @PostMapping("/login")
    public AjaxResult login(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String username = body != null ? body.get("username") : null;
        String password = body != null ? body.get("password") : null;
        String clientIp = ClientInfoUtils.getClientIp(request);
        try {
            LoginUser loginUser = userService.authenticate(username, password, clientIp);
            String token = tokenService.createToken(loginUser);
            SysRole role = userService.getRoleByUserId(loginUser.getUserId());

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("token", token);
            res.put("user", loginUser.getUser());
            res.put("roleKey", loginUser.getRoleKey());
            res.put("permissions", loginUser.getPermissions());
            res.put("menus", menuService.getDynamicRoutersForRole(role));
            res.put("mustChangePwd", loginUser.getUser() != null && Integer.valueOf(1).equals(loginUser.getUser().getMustChangePwd()));
            res.put("passwordRuleHint", securityPolicyService.getPasswordRuleHint());

            auditLogService.recordLoginEvent(
                    loginUser.getUsername(),
                    loginUser.getUser() != null ? loginUser.getUser().getNickName() : "",
                    loginUser.getRoleKey(),
                    "LOGIN",
                    "0",
                    "登录成功",
                    request);
            return AjaxResult.success("登录成功！", res);
        } catch (Exception e) {
            auditLogService.recordLoginEvent(
                    username,
                    "",
                    "",
                    "LOGIN",
                    "1",
                    e.getMessage(),
                    request);
            throw e;
        }
    }

    @GetMapping("/getInfo")
    public AjaxResult getInfo() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        LoginUser loginUser = (LoginUser) auth.getPrincipal();
        SysRole role = userService.getRoleByUserId(loginUser.getUserId());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("user", loginUser.getUser());
        res.put("roleKey", loginUser.getRoleKey());
        res.put("permissions", loginUser.getPermissions());
        res.put("menus", menuService.getDynamicRoutersForRole(role));
        res.put("mustChangePwd", loginUser.getUser() != null && Integer.valueOf(1).equals(loginUser.getUser().getMustChangePwd()));
        res.put("passwordRuleHint", securityPolicyService.getPasswordRuleHint());
        return AjaxResult.success(res);
    }

    @PutMapping("/profile")
    @Log(title = "个人中心", businessType = BusinessType.UPDATE)
    public AjaxResult updateProfile(@RequestBody Map<String, String> body) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        LoginUser loginUser = (LoginUser) auth.getPrincipal();
        SysUser updated = userService.updateOwnProfile(
                loginUser.getUserId(),
                body != null ? body.get("nickName") : null,
                body != null ? body.get("department") : null,
                body != null ? body.get("postName") : null,
                body != null ? body.get("phone") : null,
                body != null ? body.get("email") : null);
        return AjaxResult.success("个人资料更新成功！", updated);
    }

    @PutMapping("/updatePwd")
    @Log(title = "个人中心", businessType = BusinessType.UPDATE)
    public AjaxResult updatePwd(@RequestBody Map<String, String> body, HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        LoginUser loginUser = (LoginUser) auth.getPrincipal();
        userService.updateOwnPassword(loginUser.getUserId(), body.get("oldPassword"), body.get("newPassword"));
        revokeRequestTokenIfPresent(request);
        return AjaxResult.success("密码修改成功，请妥善保管新密码！");
    }

    @PostMapping("/logout")
    public AjaxResult logout(HttpServletRequest request) {
        String userName = null;
        String nickName = "";
        String roleKey = "";
        String jti = null;
        long expMs = System.currentTimeMillis() + 8 * 3600_000L;
        String rawToken = tokenService.extractToken(request);
        boolean alreadyRevoked = false;

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser) {
            LoginUser lu = (LoginUser) auth.getPrincipal();
            userName = lu.getUsername();
            nickName = lu.getUser() != null ? lu.getUser().getNickName() : "";
            roleKey = lu.getRoleKey();
        }
        if (rawToken != null && !rawToken.isEmpty()) {
            try {
                Claims claims = tokenService.parseToken(rawToken);
                jti = claims.getId();
                if (claims.getExpiration() != null) {
                    expMs = claims.getExpiration().getTime();
                }
                alreadyRevoked = sessionManager.isRevoked(jti, rawToken);
                if (userName == null) {
                    userName = claims.getSubject();
                    Object rk = claims.get("roleKey");
                    roleKey = rk != null ? String.valueOf(rk) : "";
                }
            } catch (ExpiredJwtException ex) {
                Claims claims = ex.getClaims();
                if (claims != null) {
                    jti = claims.getId();
                    alreadyRevoked = sessionManager.isRevoked(jti, rawToken);
                    if (userName == null) {
                        userName = claims.getSubject();
                        Object rk = claims.get("roleKey");
                        roleKey = rk != null ? String.valueOf(rk) : "";
                    }
                }
            } catch (Exception ignored) {
                // 非法或伪造的 Token 不予记录垃圾日志
            }
        }

        if (userName != null && !userName.trim().isEmpty() && !alreadyRevoked) {
            if (rawToken != null && !rawToken.isEmpty()) {
                sessionManager.revokeToken(jti, rawToken, expMs);
            }
            sessionManager.evictUser(userName);
            auditLogService.recordLoginEvent(userName, nickName, roleKey, "LOGOUT", "0", "安全退出登录", request);
        }
        return AjaxResult.success("已安全退出登录");
    }

    private void revokeRequestTokenIfPresent(HttpServletRequest request) {
        String rawToken = tokenService.extractToken(request);
        if (rawToken != null && !rawToken.isEmpty()) {
            try {
                Claims claims = tokenService.parseToken(rawToken);
                long expMs = claims.getExpiration() != null ? claims.getExpiration().getTime() : System.currentTimeMillis() + 3600_000L;
                sessionManager.revokeToken(claims.getId(), rawToken, expMs);
            } catch (Exception ignored) {
            }
        }
    }
}
