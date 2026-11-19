package com.ruoyi.security;

import com.ruoyi.system.domain.SysUser;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Spring Security 认证用户包装类
 */
public class LoginUser implements UserDetails {
    private static final long serialVersionUID = 1L;

    private final SysUser user;
    private final Set<String> permissions;
    private final String roleKey;
    private final boolean roleEnabled;

    public LoginUser(SysUser user, String roleKey, Set<String> permissions) {
        this(user, roleKey, permissions, true);
    }

    public LoginUser(SysUser user, String roleKey, Set<String> permissions, boolean roleEnabled) {
        this.user = user;
        this.roleKey = roleKey;
        this.permissions = permissions != null ? permissions : Collections.emptySet();
        this.roleEnabled = roleEnabled;
    }

    public SysUser getUser() { return user; }
    public Long getUserId() { return user.getUserId(); }
    public String getRoleKey() { return roleKey; }
    public Set<String> getPermissions() { return permissions; }
    public boolean isRoleEnabled() { return roleEnabled; }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        List<GrantedAuthority> authorities = permissions.stream()
                .map(SimpleGrantedAuthority::new)
                .collect(Collectors.toList());
        if (roleKey != null) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + roleKey.toUpperCase()));
        }
        return authorities;
    }

    @Override
    public String getPassword() { return user.getPassword(); }

    @Override
    public String getUsername() { return user.getUsername(); }

    @Override
    public boolean isAccountNonExpired() { return true; }

    @Override
    public boolean isAccountNonLocked() { return true; }

    @Override
    public boolean isCredentialsNonExpired() { return true; }

    @Override
    public boolean isEnabled() { return "0".equals(user.getStatus()); }
}
