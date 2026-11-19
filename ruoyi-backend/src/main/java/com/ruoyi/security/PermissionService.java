package com.ruoyi.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.Set;

/**
 * 若依标准 RBAC 权限校验服务 (@ss.hasPermi / @ss.hasRole)
 */
@Service("ss")
public class PermissionService {

    private static final String ALL_PERMISSION = "*:*:*";

    public boolean hasPermi(String permission) {
        if (permission == null || permission.trim().isEmpty()) {
            return false;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LoginUser)) {
            return false;
        }
        LoginUser loginUser = (LoginUser) auth.getPrincipal();
        Set<String> perms = loginUser.getPermissions();
        if (perms == null || perms.isEmpty()) {
            return false;
        }
        return perms.contains(ALL_PERMISSION) || perms.contains(permission.trim());
    }

    public boolean hasRole(String roleKey) {
        if (roleKey == null || roleKey.trim().isEmpty()) {
            return false;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LoginUser)) {
            return false;
        }
        LoginUser loginUser = (LoginUser) auth.getPrincipal();
        if (!loginUser.isRoleEnabled()) {
            return false;
        }
        return "admin".equalsIgnoreCase(loginUser.getRoleKey())
                || roleKey.trim().equalsIgnoreCase(loginUser.getRoleKey());
    }
}
