package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.domain.SysUserRole;
import com.ruoyi.system.mapper.SysRoleMapper;
import com.ruoyi.system.mapper.SysUserMapper;
import com.ruoyi.system.mapper.SysUserRoleMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 系统用户、角色权限管理及防暴力破解登录认证服务
 */
@Service
public class SysUserService {

    @Value("${token.maxRetryCount:5}")
    private int maxRetryCount;

    @Value("${token.lockMinutes:10}")
    private long lockMinutes;

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysMenuService menuService;
    private final PasswordEncoder passwordEncoder;

    /** 登录失败计数与锁定时间戳缓存（防暴力破解） */
    private final Map<String, Integer> retryCountMap = new ConcurrentHashMap<>();
    private final Map<String, Long> lockUntilMap = new ConcurrentHashMap<>();

    public SysUserService(
            SysUserMapper userMapper,
            SysRoleMapper roleMapper,
            SysUserRoleMapper userRoleMapper,
            SysMenuService menuService,
            PasswordEncoder passwordEncoder) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.menuService = menuService;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * 校验账号密码登录（含防暴力破解锁定检查）
     */
    public LoginUser authenticate(String username, String rawPassword) {
        if (username == null || username.trim().isEmpty() || rawPassword == null || rawPassword.isEmpty()) {
            throw new IllegalArgumentException("用户名和密码不能为空！");
        }
        String uname = username.trim();

        Long lockUntil = lockUntilMap.get(uname);
        if (lockUntil != null && System.currentTimeMillis() < lockUntil) {
            long remainSec = (lockUntil - System.currentTimeMillis()) / 1000 + 1;
            throw new IllegalArgumentException("密码连续输错次数过多，账号已暂时锁定，请 " + remainSec + " 秒后再试！");
        }

        LoginUser loginUser = loadLoginUserByUsername(uname);
        if (loginUser == null) {
            recordLoginFailure(uname);
            throw new IllegalArgumentException("账号或密码错误！");
        }
        if (!loginUser.isEnabled()) {
            throw new IllegalArgumentException("该账号已被停用，请联系管理员！");
        }
        if (!passwordEncoder.matches(rawPassword, loginUser.getPassword())) {
            int left = recordLoginFailure(uname);
            throw new IllegalArgumentException(
                    left > 0 ? ("账号或密码错误！（还可尝试 " + left + " 次）")
                            : ("连续输错密码 " + maxRetryCount + " 次，账号已锁定 " + lockMinutes + " 分钟！"));
        }

        // 登录成功清除失败计数
        retryCountMap.remove(uname);
        lockUntilMap.remove(uname);
        return loginUser;
    }

    private int recordLoginFailure(String username) {
        int count = retryCountMap.getOrDefault(username, 0) + 1;
        if (count >= maxRetryCount) {
            lockUntilMap.put(username, System.currentTimeMillis() + lockMinutes * 60 * 1000L);
            retryCountMap.remove(username);
            return 0;
        }
        retryCountMap.put(username, count);
        return maxRetryCount - count;
    }

    /**
     * 获取当前处于防爆破临时锁定状态的账号及剩余解锁秒数
     */
    public Map<String, Long> getLockedUsersRemainingSeconds() {
        long now = System.currentTimeMillis();
        Map<String, Long> result = new LinkedHashMap<>();
        Iterator<Map.Entry<String, Long>> it = lockUntilMap.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> entry = it.next();
            if (entry.getValue() == null || entry.getValue() <= now) {
                it.remove();
            } else {
                result.put(entry.getKey(), (entry.getValue() - now) / 1000 + 1);
            }
        }
        return result;
    }

    /**
     * 管理员手动解除指定账号的登录失败临时锁定
     */
    public boolean unlockUser(String username) {
        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("待解锁账号不能为空！");
        }
        String uname = username.trim();
        retryCountMap.remove(uname);
        return lockUntilMap.remove(uname) != null;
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
        }
        return users;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysUser createUser(String username, String nickName, String rawPassword, String roleKey, String remark) {
        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("登录账号不能为空！");
        }
        String uname = username.trim();
        long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, uname));
        if (exists > 0) {
            throw new IllegalArgumentException("登录账号 [" + uname + "] 已存在！");
        }
        if (rawPassword == null || rawPassword.length() < 6) {
            throw new IllegalArgumentException("密码长度不能少于 6 位！");
        }

        SysUser user = new SysUser();
        user.setUsername(uname);
        user.setNickName((nickName != null && !nickName.trim().isEmpty()) ? nickName.trim() : uname);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setStatus("0");
        user.setRemark(remark);
        user.setCreateTime(new Date());
        user.setDelFlag("0");
        user.setDelToken(0L);
        userMapper.insert(user);

        assignRole(user.getUserId(), roleKey != null ? roleKey : "operator");
        return user;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateUser(Long userId, String nickName, String status, String roleKey, String remark) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在！");
        }
        if ("admin".equals(user.getUsername()) && "1".equals(status)) {
            throw new IllegalArgumentException("超级管理员账号不允许停用！");
        }
        if (nickName != null && !nickName.trim().isEmpty()) {
            user.setNickName(nickName.trim());
        }
        if (status != null) {
            user.setStatus(status);
        }
        if (remark != null) {
            user.setRemark(remark);
        }
        userMapper.updateById(user);

        if (roleKey != null && !"admin".equals(user.getUsername())) {
            userRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, userId));
            assignRole(userId, roleKey);
        }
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
        user.setPassword(passwordEncoder.encode(newPassword));
        userMapper.updateById(user);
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
        userMapper.updateById(user);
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
        if ("admin".equals(user.getUsername())) {
            throw new IllegalArgumentException("超级管理员 admin 不允许删除！");
        }
        userMapper.deleteById(userId);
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
}
