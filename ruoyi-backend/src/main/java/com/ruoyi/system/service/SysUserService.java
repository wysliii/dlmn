package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.security.AuthSessionManager;
import com.ruoyi.security.LoginUser;
import com.ruoyi.security.ProjectAccessService;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.domain.SysUserProject;
import com.ruoyi.system.domain.SysUserRole;
import com.ruoyi.system.mapper.SysRoleMapper;
import com.ruoyi.system.mapper.SysUserMapper;
import com.ruoyi.system.mapper.SysUserProjectMapper;
import com.ruoyi.system.mapper.SysUserRoleMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 系统用户、角色权限管理、细粒度子项目数据权限与防暴力破解登录认证服务
 */
@Service
public class SysUserService {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysUserProjectMapper userProjectMapper;
    private final SysMenuService menuService;
    private final PasswordEncoder passwordEncoder;
    private final AuthSessionManager sessionManager;
    private final ProjectAccessService projectAccessService;

    public SysUserService(
            SysUserMapper userMapper,
            SysRoleMapper roleMapper,
            SysUserRoleMapper userRoleMapper,
            SysUserProjectMapper userProjectMapper,
            SysMenuService menuService,
            PasswordEncoder passwordEncoder,
            AuthSessionManager sessionManager,
            ProjectAccessService projectAccessService) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.userProjectMapper = userProjectMapper;
        this.menuService = menuService;
        this.passwordEncoder = passwordEncoder;
        this.sessionManager = sessionManager;
        this.projectAccessService = projectAccessService;
    }

    public LoginUser authenticate(String username, String rawPassword) {
        return authenticate(username, rawPassword, null);
    }

    /**
     * 校验账号密码登录（含账号 + IP 双维度防暴力破解锁定检查）
     */
    public LoginUser authenticate(String username, String rawPassword, String clientIp) {
        if (username == null || username.trim().isEmpty() || rawPassword == null || rawPassword.isEmpty()) {
            throw new IllegalArgumentException("用户名和密码不能为空！");
        }
        String uname = username.trim();
        sessionManager.checkLoginAllowed(uname, clientIp);

        LoginUser loginUser = loadLoginUserByUsername(uname);
        if (loginUser == null) {
            sessionManager.recordNonExistentUserFailure(clientIp);
            throw new IllegalArgumentException("账号或密码错误！");
        }
        if (!loginUser.isEnabled()) {
            throw new IllegalArgumentException("该账号已被停用，请联系管理员！");
        }
        if (!passwordEncoder.matches(rawPassword, loginUser.getPassword())) {
            int left = sessionManager.recordExistingUserFailure(uname, clientIp);
            throw new IllegalArgumentException(
                    left > 0 ? ("账号或密码错误！（还可尝试 " + left + " 次）")
                            : ("连续输错密码次数过多，账号已暂时锁定！"));
        }

        sessionManager.clearFailuresOnSuccess(uname, clientIp);
        return loginUser;
    }

    public Map<String, Long> getLockedUsersRemainingSeconds() {
        return sessionManager.getLockedUsersRemainingSeconds();
    }

    public boolean unlockUser(String username) {
        return sessionManager.unlockUser(username);
    }

    public LoginUser loadLoginUserByUsername(String username) {
        SysUser user = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username));
        if (user == null) {
            return null;
        }
        SysRole role = getRoleByUserId(user.getUserId());
        boolean roleEnabled = role != null && "0".equals(role.getStatus());
        String roleKey = role != null ? role.getRoleKey() : "viewer";
        Set<String> perms = menuService.getPermissionsByRole(role);
        user.setRoleKey(roleKey);
        user.setRoleName(role != null ? role.getRoleName() : "普通访客");
        user.setPermissions(new ArrayList<>(perms));
        if (user.getDataScope() == null || user.getDataScope().trim().isEmpty()) {
            user.setDataScope("0");
        }
        user.setProjectIds(projectAccessService.getUserProjectIds(user.getUserId()));
        return new LoginUser(user, roleKey, perms, roleEnabled);
    }

    public SysRole getRoleByUserId(Long userId) {
        SysUserRole ur = userRoleMapper.selectOne(
                new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, userId));
        if (ur == null) {
            return null;
        }
        return roleMapper.selectById(ur.getRoleId());
    }

    public List<SysRole> listRoles() {
        return roleMapper.selectList(new LambdaQueryWrapper<SysRole>().orderByAsc(SysRole::getRoleId));
    }

    public List<SysUser> listUsers() {
        List<SysUser> users = userMapper.selectList(
                new LambdaQueryWrapper<SysUser>().orderByAsc(SysUser::getUserId));
        for (SysUser u : users) {
            SysRole role = getRoleByUserId(u.getUserId());
            if (role != null) {
                u.setRoleKey(role.getRoleKey());
                u.setRoleName(role.getRoleName());
            }
            if (u.getDataScope() == null || u.getDataScope().trim().isEmpty()) {
                u.setDataScope("0");
            }
            u.setProjectIds(projectAccessService.getUserProjectIds(u.getUserId()));
        }
        return users;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysUser createUser(String username, String nickName, String rawPassword, String roleKey, String remark) {
        return createUser(username, nickName, rawPassword, roleKey, "0", null, remark);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysUser createUser(
            String username,
            String nickName,
            String rawPassword,
            String roleKey,
            String dataScope,
            List<Long> projectIds,
            String remark) {
        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("登录账号不能为空！");
        }
        String uname = username.trim();
        String targetRoleKey = (roleKey != null && !roleKey.trim().isEmpty()) ? roleKey.trim() : "operator";
        if ("admin".equalsIgnoreCase(targetRoleKey) && !projectAccessService.isCurrentOperatorSuperAdmin()) {
            throw new AccessDeniedException("仅超级管理员允许创建超级管理员角色账号！");
        }
        long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, uname));
        if (exists > 0) {
            throw new IllegalArgumentException("登录账号 [" + uname + "] 已存在！");
        }
        if (rawPassword == null || rawPassword.length() < 6) {
            throw new IllegalArgumentException("密码长度不能少于 6 位！");
        }

        String normScope = normalizeUserDataScope(dataScope);
        validateUserDataScopeGrant(normScope, projectIds);

        SysUser user = new SysUser();
        user.setUsername(uname);
        user.setNickName((nickName != null && !nickName.trim().isEmpty()) ? nickName.trim() : uname);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setStatus("0");
        user.setDataScope(normScope);
        user.setPwdVer(0L);
        user.setRemark(remark);
        user.setCreateTime(new Date());
        user.setDelFlag("0");
        user.setDelToken(0L);
        userMapper.insert(user);

        assignRole(user.getUserId(), targetRoleKey);
        if ("2".equals(normScope) && projectIds != null) {
            saveUserProjects(user.getUserId(), projectIds);
        }
        sessionManager.evictUser(uname);
        return user;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateUser(Long userId, String nickName, String status, String roleKey, String remark) {
        updateUser(userId, nickName, status, roleKey, null, null, remark);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateUser(
            Long userId,
            String nickName,
            String status,
            String roleKey,
            String dataScope,
            List<Long> projectIds,
            String remark) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在！");
        }
        boolean isTargetSuperAdmin = "admin".equalsIgnoreCase(user.getUsername());
        if (isTargetSuperAdmin && !projectAccessService.isCurrentOperatorSuperAdmin()) {
            throw new AccessDeniedException("仅超级管理员允许修改 admin 账号信息！");
        }
        if (isTargetSuperAdmin && "1".equals(status)) {
            throw new IllegalArgumentException("超级管理员账号不允许停用！");
        }
        if (roleKey != null && "admin".equalsIgnoreCase(roleKey.trim())
                && !isTargetSuperAdmin
                && !projectAccessService.isCurrentOperatorSuperAdmin()) {
            throw new AccessDeniedException("仅超级管理员允许为用户分配 admin 超级管理员角色！");
        }

        if (nickName != null && !nickName.trim().isEmpty()) {
            user.setNickName(nickName.trim());
        }
        if (status != null) {
            user.setStatus(status);
            if ("1".equals(status)) {
                // 停用账号同步递增 pwdVer 并驱逐缓存，立即阻断在用会话
                user.setPwdVer((user.getPwdVer() != null ? user.getPwdVer() : 0L) + 1L);
            }
        }
        if (remark != null) {
            user.setRemark(remark);
        }
        if (dataScope != null && !isTargetSuperAdmin) {
            String normScope = normalizeUserDataScope(dataScope);
            validateUserDataScopeGrant(normScope, projectIds);
            user.setDataScope(normScope);
            if ("2".equals(normScope)) {
                if (projectIds != null) {
                    saveUserProjects(userId, projectIds);
                }
            } else {
                userProjectMapper.delete(new LambdaQueryWrapper<SysUserProject>().eq(SysUserProject::getUserId, userId));
            }
        } else if (projectIds != null && "2".equals(user.getDataScope()) && !isTargetSuperAdmin) {
            validateUserDataScopeGrant("2", projectIds);
            saveUserProjects(userId, projectIds);
        }

        userMapper.updateById(user);

        if (roleKey != null && !isTargetSuperAdmin) {
            userRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, userId));
            assignRole(userId, roleKey.trim());
        }
        sessionManager.evictUser(user.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public void resetPassword(Long userId, String newPassword) {
        if (newPassword == null || newPassword.length() < 6) {
            throw new IllegalArgumentException("新密码长度不能少于 6 位！");
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在！");
        }
        if ("admin".equalsIgnoreCase(user.getUsername()) && !projectAccessService.isCurrentOperatorSuperAdmin()) {
            throw new AccessDeniedException("仅超级管理员允许重置 admin 账号密码！");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setPwdVer((user.getPwdVer() != null ? user.getPwdVer() : 0L) + 1L);
        userMapper.updateById(user);
        sessionManager.evictUser(user.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateOwnPassword(Long userId, String oldPassword, String newPassword) {
        if (newPassword == null || newPassword.length() < 6) {
            throw new IllegalArgumentException("新密码长度不能少于 6 位！");
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null || !passwordEncoder.matches(oldPassword, user.getPassword())) {
            throw new IllegalArgumentException("原密码输入错误！");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setPwdVer((user.getPwdVer() != null ? user.getPwdVer() : 0L) + 1L);
        userMapper.updateById(user);
        sessionManager.evictUser(user.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteUser(Long userId) {
        if (userId == null) {
            return;
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            return;
        }
        if ("admin".equalsIgnoreCase(user.getUsername())) {
            throw new IllegalArgumentException("超级管理员 admin 不允许删除！");
        }
        userProjectMapper.delete(new LambdaQueryWrapper<SysUserProject>().eq(SysUserProject::getUserId, userId));
        userMapper.deleteById(userId);
        sessionManager.evictUser(user.getUsername());
    }

    private void assignRole(Long userId, String roleKey) {
        SysRole role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleKey, roleKey));
        if (role == null) {
            role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleKey, "viewer"));
        }
        if (role != null) {
            userRoleMapper.insert(new SysUserRole(userId, role.getRoleId()));
        }
    }

    private void saveUserProjects(Long userId, List<Long> projectIds) {
        userProjectMapper.delete(new LambdaQueryWrapper<SysUserProject>().eq(SysUserProject::getUserId, userId));
        if (projectIds == null || projectIds.isEmpty()) {
            return;
        }
        Set<Long> uniqueIds = new LinkedHashSet<>(projectIds);
        for (Long pid : uniqueIds) {
            if (pid != null && pid > 0L) {
                userProjectMapper.insert(new SysUserProject(userId, pid));
            }
        }
    }

    private void validateUserDataScopeGrant(String normScope, List<Long> projectIds) {
        if (projectAccessService.isCurrentOperatorSuperAdmin() || projectAccessService.isUnrestricted()) {
            return;
        }
        if ("1".equals(normScope)) {
            throw new AccessDeniedException("当前操作员不具备全量项目数据权限，禁止授予用户全部项目数据范围！");
        }
        if ("2".equals(normScope) && projectIds != null) {
            for (Long pid : projectIds) {
                if (pid != null && pid > 0L && !projectAccessService.canAccessProject(pid)) {
                    throw new AccessDeniedException("禁止授予超出您自身数据权限范围的项目 (ID=" + pid + ")！");
                }
            }
        }
    }

    private String normalizeUserDataScope(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "0";
        }
        String s = raw.trim();
        if ("0".equals(s) || "1".equals(s) || "2".equals(s) || "3".equals(s)) {
            return s;
        }
        return "0";
    }
}
