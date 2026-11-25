package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ruoyi.security.AuthSessionManager;
import com.ruoyi.security.LoginUser;
import com.ruoyi.security.ProjectAccessService;
import com.ruoyi.system.domain.SysLogininfor;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysSecurityPolicy;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.domain.SysUserProject;
import com.ruoyi.system.domain.SysUserRole;
import com.ruoyi.system.mapper.SysLogininforMapper;
import com.ruoyi.system.mapper.SysRoleMapper;
import com.ruoyi.system.mapper.SysUserMapper;
import com.ruoyi.system.mapper.SysUserProjectMapper;
import com.ruoyi.system.mapper.SysUserRoleMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

/**
 * 系统用户、角色权限管理、细粒度子项目数据权限与持久化防暴力破解登录认证服务
 */
@Service
public class SysUserService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_.-]{2,64}$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[0-9+\\-\\s]{6,24}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysUserProjectMapper userProjectMapper;
    private final SysLogininforMapper logininforMapper;
    private final SysMenuService menuService;
    private final PasswordEncoder passwordEncoder;
    private final AuthSessionManager sessionManager;
    private final ProjectAccessService projectAccessService;
    private final SysSecurityPolicyService securityPolicyService;

    public SysUserService(
            SysUserMapper userMapper,
            SysRoleMapper roleMapper,
            SysUserRoleMapper userRoleMapper,
            SysUserProjectMapper userProjectMapper,
            SysLogininforMapper logininforMapper,
            SysMenuService menuService,
            PasswordEncoder passwordEncoder,
            AuthSessionManager sessionManager,
            ProjectAccessService projectAccessService,
            SysSecurityPolicyService securityPolicyService) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.userProjectMapper = userProjectMapper;
        this.logininforMapper = logininforMapper;
        this.menuService = menuService;
        this.passwordEncoder = passwordEncoder;
        this.sessionManager = sessionManager;
        this.projectAccessService = projectAccessService;
        this.securityPolicyService = securityPolicyService;
    }

    public LoginUser authenticate(String username, String rawPassword) {
        return authenticate(username, rawPassword, null);
    }

    /**
     * 校验账号密码登录（基于持久化安全策略与账号+IP双维度防暴力破解）
     */
    public LoginUser authenticate(String username, String rawPassword, String clientIp) {
        if (username == null || username.trim().isEmpty() || rawPassword == null || rawPassword.isEmpty()) {
            throw new IllegalArgumentException("用户名和密码不能为空！");
        }
        String uname = username.trim();
        SysSecurityPolicy policy = securityPolicyService.getPolicy();

        sessionManager.checkIpAllowed(clientIp, policy.isIpLockEnabledFlag());

        LoginUser loginUser = loadLoginUserByUsername(uname);
        if (loginUser == null) {
            sessionManager.recordIpFailure(
                    clientIp,
                    policy.isIpLockEnabledFlag(),
                    safeInt(policy.getIpMaxAttempts(), 30),
                    safeInt(policy.getIpLockMinutes(), 5));
            throw new IllegalArgumentException("账号或密码错误！");
        }

        SysUser dbUser = loginUser.getUser();
        if (!loginUser.isEnabled()) {
            throw new IllegalArgumentException("该账号已被停用，请联系管理员！");
        }

        Date now = new Date();
        if (dbUser.getAccountExpireTime() != null && dbUser.getAccountExpireTime().before(now)) {
            throw new IllegalArgumentException("该账号已过有效期，请联系管理员续期！");
        }

        int lockedFlag = dbUser.getLockedFlag() != null ? dbUser.getLockedFlag() : 0;
        if (lockedFlag == 2) {
            String reason = trimToEmpty(dbUser.getLockReason());
            throw new IllegalArgumentException(
                    reason.isEmpty()
                            ? "该账号已被锁定，无法登录，请联系管理员手动解锁！"
                            : ("该账号已被锁定（" + reason + "），无法登录，请联系管理员手动解锁！"));
        }
        if (lockedFlag == 1) {
            Date lockUntil = dbUser.getLockUntil();
            if (lockUntil != null && now.getTime() < lockUntil.getTime()) {
                long remainSec = (lockUntil.getTime() - now.getTime()) / 1000L + 1L;
                throw new IllegalArgumentException(
                        "密码连续输错次数过多，账号已暂时锁定，请 " + remainSec + " 秒后再试或联系管理员解锁！");
            }
            // 定时锁定已到期，自动解除并复位失败次数
            clearDbLockAndResetFailCount(dbUser.getUserId());
            dbUser.setLockedFlag(0);
            dbUser.setLockUntil(null);
            dbUser.setLockReason("");
            dbUser.setLoginFailCount(0);
        }

        if (!passwordEncoder.matches(rawPassword, loginUser.getPassword())) {
            sessionManager.recordIpFailure(
                    clientIp,
                    policy.isIpLockEnabledFlag(),
                    safeInt(policy.getIpMaxAttempts(), 30),
                    safeInt(policy.getIpLockMinutes(), 5));

            int currentFail = dbUser.getLoginFailCount() != null ? dbUser.getLoginFailCount() : 0;
            int nextFail = currentFail + 1;

            if (policy.isLoginLockEnabledFlag()) {
                int maxAttempts = Math.max(1, safeInt(policy.getMaxLoginAttempts(), 5));
                if (nextFail >= maxAttempts) {
                    if (policy.isPermanentLockMode()) {
                        String reason = "连续登录失败 " + nextFail + " 次触发永久锁定";
                        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                                .eq(SysUser::getUserId, dbUser.getUserId())
                                .set(SysUser::getLoginFailCount, nextFail)
                                .set(SysUser::getLockedFlag, 2)
                                .set(SysUser::getLockUntil, null)
                                .set(SysUser::getLockReason, reason));
                        sessionManager.evictUser(uname);
                        throw new IllegalArgumentException(
                                "连续输错密码已达 " + maxAttempts + " 次，账号已被永久锁定，无法登录，请联系管理员解锁！");
                    } else {
                        int lockMinutes = Math.max(1, safeInt(policy.getLockDurationMinutes(), 10));
                        Date until = new Date(System.currentTimeMillis() + lockMinutes * 60_000L);
                        String reason = "连续登录失败 " + nextFail + " 次触发定时锁定（" + lockMinutes + " 分钟）";
                        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                                .eq(SysUser::getUserId, dbUser.getUserId())
                                .set(SysUser::getLoginFailCount, nextFail)
                                .set(SysUser::getLockedFlag, 1)
                                .set(SysUser::getLockUntil, until)
                                .set(SysUser::getLockReason, reason));
                        sessionManager.evictUser(uname);
                        throw new IllegalArgumentException(
                                "连续输错密码已达 " + maxAttempts + " 次，账号已锁定 " + lockMinutes + " 分钟，请稍后再试或联系管理员解锁！");
                    }
                } else {
                    userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                            .eq(SysUser::getUserId, dbUser.getUserId())
                            .set(SysUser::getLoginFailCount, nextFail));
                    sessionManager.evictUser(uname);
                    int left = maxAttempts - nextFail;
                    throw new IllegalArgumentException(
                            "账号或密码错误！（已失败 " + nextFail + "/" + maxAttempts + " 次，还可尝试 " + left + " 次）");
                }
            } else {
                userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                        .eq(SysUser::getUserId, dbUser.getUserId())
                        .set(SysUser::getLoginFailCount, nextFail));
                sessionManager.evictUser(uname);
                throw new IllegalArgumentException("账号或密码错误！");
            }
        }

        // 登录成功：清零失败计数、解除残余锁定、记录最后登录时间与 IP
        String safeIp = clientIp != null ? clientIp.trim() : "";
        if (safeIp.length() > 128) {
            safeIp = safeIp.substring(0, 128);
        }
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getUserId, dbUser.getUserId())
                .set(SysUser::getLoginFailCount, 0)
                .set(SysUser::getLockedFlag, 0)
                .set(SysUser::getLockUntil, null)
                .set(SysUser::getLockReason, "")
                .set(SysUser::getLastLoginTime, now)
                .set(SysUser::getLastLoginIp, safeIp));

        dbUser.setLoginFailCount(0);
        dbUser.setLockedFlag(0);
        dbUser.setLockUntil(null);
        dbUser.setLockReason("");
        dbUser.setLastLoginTime(now);
        dbUser.setLastLoginIp(safeIp);
        enrichUserLockAndExpireFlags(dbUser, now.getTime());

        sessionManager.clearIpFailures(clientIp);
        sessionManager.clearFailuresOnSuccess(uname, clientIp);
        sessionManager.evictUser(uname);
        return loginUser;
    }

    public Map<String, Long> getLockedUsersRemainingSeconds() {
        long now = System.currentTimeMillis();
        Map<String, Long> result = new LinkedHashMap<>();
        List<SysUser> lockedUsers = userMapper.selectList(
                new LambdaQueryWrapper<SysUser>().in(SysUser::getLockedFlag, Arrays.asList(1, 2)));
        for (SysUser u : lockedUsers) {
            int flag = u.getLockedFlag() != null ? u.getLockedFlag() : 0;
            if (flag == 2) {
                result.put(u.getUsername(), -1L);
            } else if (flag == 1) {
                Date until = u.getLockUntil();
                if (until != null && until.getTime() > now) {
                    long remainSec = (until.getTime() - now) / 1000L + 1L;
                    result.put(u.getUsername(), remainSec);
                } else {
                    clearDbLockAndResetFailCount(u.getUserId());
                    sessionManager.evictUser(u.getUsername());
                }
            }
        }
        Map<String, Long> memLocked = sessionManager.getLockedUsersRemainingSeconds();
        for (Map.Entry<String, Long> e : memLocked.entrySet()) {
            result.putIfAbsent(e.getKey(), e.getValue());
        }
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean unlockUser(String username) {
        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("待解锁账号不能为空！");
        }
        String uname = username.trim();
        boolean hadMemLock = sessionManager.unlockUser(uname);
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, uname));
        boolean hadDbLock = false;
        if (user != null) {
            int flag = user.getLockedFlag() != null ? user.getLockedFlag() : 0;
            hadDbLock = flag == 2 || (flag == 1 && user.getLockUntil() != null && user.getLockUntil().getTime() > System.currentTimeMillis());
            clearDbLockAndResetFailCount(user.getUserId());
            sessionManager.evictUser(uname);
        }
        return hadMemLock || hadDbLock;
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean unlockUserById(Long userId) {
        SysUser user = requireUser(userId);
        return unlockUser(user.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public void lockUserManually(Long userId, String lockMode, Integer durationMinutes, String reason) {
        SysUser user = requireUser(userId);
        boolean isTargetSuperAdmin = "admin".equalsIgnoreCase(user.getUsername());
        if (isTargetSuperAdmin) {
            throw new IllegalArgumentException("超级管理员 admin 账号不允许手动锁定！");
        }
        if (isCurrentOperator(user)) {
            throw new IllegalArgumentException("不允许锁定当前正在登录的账号自身！");
        }
        String mode = SysSecurityPolicy.LOCK_MODE_TIMED.equalsIgnoreCase(lockMode)
                ? SysSecurityPolicy.LOCK_MODE_TIMED
                : SysSecurityPolicy.LOCK_MODE_PERMANENT;
        String cleanReason = trimToEmpty(reason);
        if (cleanReason.length() > 255) {
            cleanReason = cleanReason.substring(0, 255);
        }

        Date lockUntil = null;
        int flag;
        if (SysSecurityPolicy.LOCK_MODE_TIMED.equals(mode)) {
            int mins = durationMinutes != null ? durationMinutes : 30;
            if (mins < 1 || mins > 10080) {
                throw new IllegalArgumentException("手动定时锁定时长必须在 1 ~ 10080 分钟之间！");
            }
            flag = 1;
            lockUntil = new Date(System.currentTimeMillis() + mins * 60_000L);
            if (cleanReason.isEmpty()) {
                cleanReason = "管理员手动定时锁定（" + mins + " 分钟）";
            }
        } else {
            flag = 2;
            if (cleanReason.isEmpty()) {
                cleanReason = "管理员手动永久锁定";
            }
        }

        long nextVer = (user.getPwdVer() != null ? user.getPwdVer() : 0L) + 1L;
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getUserId, userId)
                .set(SysUser::getLockedFlag, flag)
                .set(SysUser::getLockUntil, lockUntil)
                .set(SysUser::getLockReason, cleanReason)
                .set(SysUser::getPwdVer, nextVer)
                .set(SysUser::getUpdateBy, currentOperatorName())
                .set(SysUser::getUpdateTime, new Date()));
        sessionManager.evictUser(user.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateUserStatus(Long userId, String status) {
        if (!"0".equals(status) && !"1".equals(status)) {
            throw new IllegalArgumentException("账号状态仅支持 0（正常）或 1（停用）！");
        }
        SysUser user = requireUser(userId);
        boolean isTargetSuperAdmin = "admin".equalsIgnoreCase(user.getUsername());
        if (isTargetSuperAdmin && !projectAccessService.isCurrentOperatorSuperAdmin()) {
            throw new AccessDeniedException("仅超级管理员允许操作 admin 账号！");
        }
        if (isTargetSuperAdmin && "1".equals(status)) {
            throw new IllegalArgumentException("超级管理员账号不允许停用！");
        }
        if ("1".equals(status) && isCurrentOperator(user)) {
            throw new IllegalArgumentException("不允许停用当前正在登录的账号自身！");
        }
        LambdaUpdateWrapper<SysUser> uw = new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getUserId, userId)
                .set(SysUser::getStatus, status)
                .set(SysUser::getUpdateBy, currentOperatorName())
                .set(SysUser::getUpdateTime, new Date());
        if ("1".equals(status)) {
            long nextVer = (user.getPwdVer() != null ? user.getPwdVer() : 0L) + 1L;
            uw.set(SysUser::getPwdVer, nextVer);
        }
        userMapper.update(null, uw);
        sessionManager.evictUser(user.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public void forceLogoutUser(Long userId) {
        SysUser user = requireUser(userId);
        if ("admin".equalsIgnoreCase(user.getUsername()) && !projectAccessService.isCurrentOperatorSuperAdmin()) {
            throw new AccessDeniedException("仅超级管理员允许对 admin 账号执行强制下线！");
        }
        if (isCurrentOperator(user)) {
            throw new IllegalArgumentException("不能对当前自身会话执行强制下线，请使用安全退出登录！");
        }
        long nextVer = (user.getPwdVer() != null ? user.getPwdVer() : 0L) + 1L;
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getUserId, userId)
                .set(SysUser::getPwdVer, nextVer));
        sessionManager.evictUser(user.getUsername());
    }

    public LoginUser loadLoginUserByUsername(String username) {
        SysUser user = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username));
        if (user == null) {
            return null;
        }
        enrichUserView(user);
        SysRole role = getRoleByUserId(user.getUserId());
        boolean roleEnabled = role != null && "0".equals(role.getStatus());
        String roleKey = role != null ? role.getRoleKey() : "viewer";
        Set<String> perms = menuService.getPermissionsByRole(role);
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
            enrichUserView(u);
        }
        return users;
    }

    public Map<String, Object> queryUsersPage(
            String keyword,
            String roleKey,
            String status,
            String lockStatus,
            String department,
            int pageNum,
            int pageSize) {
        List<SysUser> all = listUsers();
        long nowMs = System.currentTimeMillis();

        int totalUsers = all.size();
        int activeUsers = 0;
        int disabledUsers = 0;
        int lockedUsers = 0;
        int expiredUsers = 0;
        int failWarnUsers = 0;
        Set<String> deptSet = new TreeSet<>();

        for (SysUser u : all) {
            if ("0".equals(u.getStatus())) {
                activeUsers++;
            } else {
                disabledUsers++;
            }
            if (Boolean.TRUE.equals(u.getLocked())) {
                lockedUsers++;
            }
            if (Boolean.TRUE.equals(u.getExpired())) {
                expiredUsers++;
            }
            int failCnt = u.getLoginFailCount() != null ? u.getLoginFailCount() : 0;
            if (failCnt > 0 && !Boolean.TRUE.equals(u.getLocked())) {
                failWarnUsers++;
            }
            String dept = trimToEmpty(u.getDepartment());
            if (!dept.isEmpty()) {
                deptSet.add(dept);
            }
        }

        String kw = trimToEmpty(keyword).toLowerCase();
        String rkFilter = trimToEmpty(roleKey);
        String stFilter = trimToEmpty(status);
        String lkFilter = trimToEmpty(lockStatus).toUpperCase();
        String deptFilter = trimToEmpty(department);

        List<SysUser> filtered = new ArrayList<>();
        for (SysUser u : all) {
            if (!kw.isEmpty()) {
                boolean match = containsIgnoreCase(u.getUsername(), kw)
                        || containsIgnoreCase(u.getNickName(), kw)
                        || containsIgnoreCase(u.getDepartment(), kw)
                        || containsIgnoreCase(u.getPostName(), kw)
                        || containsIgnoreCase(u.getPhone(), kw)
                        || containsIgnoreCase(u.getEmail(), kw);
                if (!match) {
                    continue;
                }
            }
            if (!rkFilter.isEmpty() && !rkFilter.equalsIgnoreCase(trimToEmpty(u.getRoleKey()))) {
                continue;
            }
            if (!stFilter.isEmpty() && !stFilter.equals(u.getStatus())) {
                continue;
            }
            if (!deptFilter.isEmpty() && !deptFilter.equals(trimToEmpty(u.getDepartment()))) {
                continue;
            }
            if (!lkFilter.isEmpty()) {
                boolean isLocked = Boolean.TRUE.equals(u.getLocked());
                boolean isExpired = Boolean.TRUE.equals(u.getExpired());
                int fails = u.getLoginFailCount() != null ? u.getLoginFailCount() : 0;
                if ("LOCKED".equals(lkFilter) && !isLocked) {
                    continue;
                }
                if ("UNLOCKED".equals(lkFilter) && isLocked) {
                    continue;
                }
                if ("WARN".equals(lkFilter) && (isLocked || fails <= 0)) {
                    continue;
                }
                if ("EXPIRED".equals(lkFilter) && !isExpired) {
                    continue;
                }
            }
            enrichUserLockAndExpireFlags(u, nowMs);
            filtered.add(u);
        }

        int safePageSize = Math.max(1, Math.min(200, pageSize));
        int safePageNum = Math.max(1, pageNum);
        int total = filtered.size();
        int fromIdx = (safePageNum - 1) * safePageSize;
        List<SysUser> pageRows;
        if (fromIdx >= total) {
            pageRows = Collections.emptyList();
        } else {
            int toIdx = Math.min(total, fromIdx + safePageSize);
            pageRows = filtered.subList(fromIdx, toIdx);
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalUsers", totalUsers);
        stats.put("activeUsers", activeUsers);
        stats.put("disabledUsers", disabledUsers);
        stats.put("lockedUsers", lockedUsers);
        stats.put("expiredUsers", expiredUsers);
        stats.put("failWarnUsers", failWarnUsers);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("rows", pageRows);
        res.put("total", total);
        res.put("pageNum", safePageNum);
        res.put("pageSize", safePageSize);
        res.put("stats", stats);
        res.put("departments", new ArrayList<>(deptSet));
        res.put("policy", securityPolicyService.getPolicyMap());
        return res;
    }

    public Map<String, Object> getUserDetail(Long userId) {
        SysUser user = requireUser(userId);
        enrichUserView(user);
        List<SysLogininfor> recentLogs = logininforMapper.selectList(
                new LambdaQueryWrapper<SysLogininfor>()
                        .eq(SysLogininfor::getUserName, user.getUsername())
                        .orderByDesc(SysLogininfor::getLoginTime, SysLogininfor::getInfoId)
                        .last("LIMIT 15"));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("user", user);
        res.put("recentLoginLogs", recentLogs);
        return res;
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
        return createUser(
                username, nickName, rawPassword, roleKey, dataScope, projectIds,
                null, null, null, null, null, null, remark);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysUser createUser(
            String username,
            String nickName,
            String rawPassword,
            String roleKey,
            String dataScope,
            List<Long> projectIds,
            String department,
            String postName,
            String phone,
            String email,
            Date accountExpireTime,
            Boolean mustChangePwd,
            String remark) {
        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("登录账号不能为空！");
        }
        String uname = username.trim();
        if (!USERNAME_PATTERN.matcher(uname).matches()) {
            throw new IllegalArgumentException("登录账号需为 2~64 位字母、数字、下划线、点或短横线，且不能包含空白字符！");
        }

        String targetRoleKey = (roleKey != null && !roleKey.trim().isEmpty()) ? roleKey.trim() : "operator";
        if ("admin".equalsIgnoreCase(targetRoleKey) && !projectAccessService.isCurrentOperatorSuperAdmin()) {
            throw new AccessDeniedException("仅超级管理员允许创建超级管理员角色账号！");
        }
        long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, uname));
        if (exists > 0) {
            throw new IllegalArgumentException("登录账号 [" + uname + "] 已存在！");
        }

        securityPolicyService.validatePasswordStrength(rawPassword);
        String cleanDept = validateMaxLen(department, 128, "所属部门");
        String cleanPost = validateMaxLen(postName, 64, "岗位名称");
        String cleanPhone = validatePhone(phone);
        String cleanEmail = validateEmail(email);

        String normScope = normalizeUserDataScope(dataScope);
        validateUserDataScopeGrant(normScope, projectIds);

        SysSecurityPolicy policy = securityPolicyService.getPolicy();
        boolean forceChange = mustChangePwd != null ? mustChangePwd : policy.isForcePwdChangeOnResetFlag();
        Date now = new Date();

        SysUser user = new SysUser();
        user.setUsername(uname);
        user.setNickName((nickName != null && !nickName.trim().isEmpty()) ? nickName.trim() : uname);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setStatus("0");
        user.setDataScope(normScope);
        user.setPwdVer(0L);
        user.setDepartment(cleanDept);
        user.setPostName(cleanPost);
        user.setPhone(cleanPhone);
        user.setEmail(cleanEmail);
        user.setLoginFailCount(0);
        user.setLockedFlag(0);
        user.setLockUntil(null);
        user.setLockReason("");
        user.setPwdUpdateTime(now);
        user.setMustChangePwd(forceChange ? 1 : 0);
        user.setAccountExpireTime(accountExpireTime);
        user.setCreateBy(currentOperatorName());
        user.setUpdateBy(currentOperatorName());
        user.setUpdateTime(now);
        user.setRemark(remark);
        user.setCreateTime(now);
        user.setDelFlag("0");
        user.setDelToken(0L);
        userMapper.insert(user);

        assignRole(user.getUserId(), targetRoleKey);
        if ("2".equals(normScope) && projectIds != null) {
            saveUserProjects(user.getUserId(), projectIds);
        }
        sessionManager.evictUser(uname);
        enrichUserView(user);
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
        updateUser(
                userId, nickName, status, roleKey, dataScope, projectIds,
                null, null, null, null, null, false, null, remark);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateUser(
            Long userId,
            String nickName,
            String status,
            String roleKey,
            String dataScope,
            List<Long> projectIds,
            String department,
            String postName,
            String phone,
            String email,
            Date accountExpireTime,
            boolean clearAccountExpireTime,
            Boolean mustChangePwd,
            String remark) {
        SysUser user = requireUser(userId);
        boolean isTargetSuperAdmin = "admin".equalsIgnoreCase(user.getUsername());
        if (isTargetSuperAdmin && !projectAccessService.isCurrentOperatorSuperAdmin()) {
            throw new AccessDeniedException("仅超级管理员允许修改 admin 账号信息！");
        }
        if (isTargetSuperAdmin && "1".equals(status)) {
            throw new IllegalArgumentException("超级管理员账号不允许停用！");
        }
        if ("1".equals(status) && isCurrentOperator(user)) {
            throw new IllegalArgumentException("不允许停用当前正在登录的账号自身！");
        }
        if (roleKey != null && "admin".equalsIgnoreCase(roleKey.trim())
                && !isTargetSuperAdmin
                && !projectAccessService.isCurrentOperatorSuperAdmin()) {
            throw new AccessDeniedException("仅超级管理员允许为用户分配 admin 超级管理员角色！");
        }

        if (nickName != null && !nickName.trim().isEmpty()) {
            user.setNickName(nickName.trim());
        }
        if (status != null && ("0".equals(status) || "1".equals(status))) {
            user.setStatus(status);
            if ("1".equals(status)) {
                user.setPwdVer((user.getPwdVer() != null ? user.getPwdVer() : 0L) + 1L);
            }
        }
        if (department != null) {
            user.setDepartment(validateMaxLen(department, 128, "所属部门"));
        }
        if (postName != null) {
            user.setPostName(validateMaxLen(postName, 64, "岗位名称"));
        }
        if (phone != null) {
            user.setPhone(validatePhone(phone));
        }
        if (email != null) {
            user.setEmail(validateEmail(email));
        }
        if (mustChangePwd != null) {
            user.setMustChangePwd(mustChangePwd ? 1 : 0);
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

        user.setUpdateBy(currentOperatorName());
        user.setUpdateTime(new Date());
        userMapper.updateById(user);

        if (!isTargetSuperAdmin) {
            if (clearAccountExpireTime) {
                userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                        .eq(SysUser::getUserId, userId)
                        .set(SysUser::getAccountExpireTime, null));
            } else if (accountExpireTime != null) {
                userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                        .eq(SysUser::getUserId, userId)
                        .set(SysUser::getAccountExpireTime, accountExpireTime));
            }
        }

        if (roleKey != null && !isTargetSuperAdmin) {
            userRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, userId));
            assignRole(userId, roleKey.trim());
        }
        sessionManager.evictUser(user.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public void resetPassword(Long userId, String newPassword) {
        resetPassword(userId, newPassword, null, true);
    }

    @Transactional(rollbackFor = Exception.class)
    public void resetPassword(Long userId, String newPassword, Boolean mustChangePwd, Boolean autoUnlock) {
        securityPolicyService.validatePasswordStrength(newPassword);
        SysUser user = requireUser(userId);
        if ("admin".equalsIgnoreCase(user.getUsername()) && !projectAccessService.isCurrentOperatorSuperAdmin()) {
            throw new AccessDeniedException("仅超级管理员允许重置 admin 账号密码！");
        }

        SysSecurityPolicy policy = securityPolicyService.getPolicy();
        boolean forceChange = mustChangePwd != null ? mustChangePwd : policy.isForcePwdChangeOnResetFlag();
        boolean shouldUnlock = !Boolean.FALSE.equals(autoUnlock);
        Date now = new Date();
        long nextVer = (user.getPwdVer() != null ? user.getPwdVer() : 0L) + 1L;

        LambdaUpdateWrapper<SysUser> uw = new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getUserId, userId)
                .set(SysUser::getPassword, passwordEncoder.encode(newPassword))
                .set(SysUser::getPwdVer, nextVer)
                .set(SysUser::getPwdUpdateTime, now)
                .set(SysUser::getMustChangePwd, forceChange ? 1 : 0)
                .set(SysUser::getUpdateBy, currentOperatorName())
                .set(SysUser::getUpdateTime, now);
        if (shouldUnlock) {
            uw.set(SysUser::getLockedFlag, 0)
              .set(SysUser::getLockUntil, null)
              .set(SysUser::getLockReason, "")
              .set(SysUser::getLoginFailCount, 0);
            sessionManager.unlockUser(user.getUsername());
        }
        userMapper.update(null, uw);
        sessionManager.evictUser(user.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateOwnPassword(Long userId, String oldPassword, String newPassword) {
        SysUser user = requireUser(userId);
        if (oldPassword == null || !passwordEncoder.matches(oldPassword, user.getPassword())) {
            throw new IllegalArgumentException("原密码输入错误！");
        }
        if (newPassword != null && newPassword.equals(oldPassword)) {
            throw new IllegalArgumentException("新密码不能与原密码相同！");
        }
        securityPolicyService.validatePasswordStrength(newPassword);

        Date now = new Date();
        long nextVer = (user.getPwdVer() != null ? user.getPwdVer() : 0L) + 1L;
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getUserId, userId)
                .set(SysUser::getPassword, passwordEncoder.encode(newPassword))
                .set(SysUser::getPwdVer, nextVer)
                .set(SysUser::getPwdUpdateTime, now)
                .set(SysUser::getMustChangePwd, 0)
                .set(SysUser::getUpdateBy, user.getUsername())
                .set(SysUser::getUpdateTime, now));
        sessionManager.evictUser(user.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public SysUser updateOwnProfile(
            Long userId,
            String nickName,
            String department,
            String postName,
            String phone,
            String email) {
        SysUser user = requireUser(userId);
        if (nickName != null && !nickName.trim().isEmpty()) {
            user.setNickName(validateMaxLen(nickName, 64, "用户昵称"));
        }
        if (department != null) {
            user.setDepartment(validateMaxLen(department, 128, "所属部门"));
        }
        if (postName != null) {
            user.setPostName(validateMaxLen(postName, 64, "岗位名称"));
        }
        if (phone != null) {
            user.setPhone(validatePhone(phone));
        }
        if (email != null) {
            user.setEmail(validateEmail(email));
        }
        user.setUpdateBy(user.getUsername());
        user.setUpdateTime(new Date());
        userMapper.updateById(user);
        sessionManager.evictUser(user.getUsername());
        enrichUserView(user);
        return user;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> batchAction(List<Long> userIds, String action) {
        if (userIds == null || userIds.isEmpty()) {
            throw new IllegalArgumentException("请先选择至少一个用户！");
        }
        String act = trimToEmpty(action).toUpperCase();
        if (!Arrays.asList("ENABLE", "DISABLE", "UNLOCK", "FORCE_LOGOUT", "DELETE").contains(act)) {
            throw new IllegalArgumentException("不支持的批量操作类型：" + action);
        }

        int successCount = 0;
        List<String> skippedReasons = new ArrayList<>();
        Set<Long> uniqueIds = new LinkedHashSet<>(userIds);
        for (Long uid : uniqueIds) {
            if (uid == null || uid <= 0L) {
                continue;
            }
            SysUser u = userMapper.selectById(uid);
            if (u == null) {
                skippedReasons.add("ID=" + uid + " 不存在");
                continue;
            }
            try {
                if ("ENABLE".equals(act)) {
                    updateUserStatus(uid, "0");
                } else if ("DISABLE".equals(act)) {
                    updateUserStatus(uid, "1");
                } else if ("UNLOCK".equals(act)) {
                    unlockUser(u.getUsername());
                } else if ("FORCE_LOGOUT".equals(act)) {
                    forceLogoutUser(uid);
                } else if ("DELETE".equals(act)) {
                    deleteUser(uid);
                }
                successCount++;
            } catch (Exception ex) {
                skippedReasons.add(u.getUsername() + ": " + ex.getMessage());
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("action", act);
        res.put("successCount", successCount);
        res.put("skippedCount", skippedReasons.size());
        res.put("skippedReasons", skippedReasons);
        return res;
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
        if (isCurrentOperator(user)) {
            throw new IllegalArgumentException("不允许删除当前正在登录的账号自身！");
        }
        long nextVer = (user.getPwdVer() != null ? user.getPwdVer() : 0L) + 1L;
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getUserId, userId)
                .set(SysUser::getPwdVer, nextVer));
        userProjectMapper.delete(new LambdaQueryWrapper<SysUserProject>().eq(SysUserProject::getUserId, userId));
        userMapper.deleteById(userId);
        sessionManager.unlockUser(user.getUsername());
        sessionManager.evictUser(user.getUsername());
    }

    private void enrichUserView(SysUser u) {
        if (u == null) {
            return;
        }
        SysRole role = getRoleByUserId(u.getUserId());
        if (role != null) {
            u.setRoleKey(role.getRoleKey());
            u.setRoleName(role.getRoleName());
        } else {
            u.setRoleKey("viewer");
            u.setRoleName("普通访客");
        }
        if (u.getDataScope() == null || u.getDataScope().trim().isEmpty()) {
            u.setDataScope("0");
        }
        u.setProjectIds(projectAccessService.getUserProjectIds(u.getUserId()));
        enrichUserLockAndExpireFlags(u, System.currentTimeMillis());
    }

    private void enrichUserLockAndExpireFlags(SysUser u, long nowMs) {
        int flag = u.getLockedFlag() != null ? u.getLockedFlag() : 0;
        if (flag == 2) {
            u.setLocked(true);
            u.setPermanentLocked(true);
            u.setLockRemainSeconds(-1L);
        } else if (flag == 1 && u.getLockUntil() != null && u.getLockUntil().getTime() > nowMs) {
            u.setLocked(true);
            u.setPermanentLocked(false);
            u.setLockRemainSeconds((u.getLockUntil().getTime() - nowMs) / 1000L + 1L);
        } else {
            if (flag == 1) {
                u.setLockedFlag(0);
                u.setLockUntil(null);
                u.setLockReason("");
                u.setLoginFailCount(0);
            }
            u.setLocked(false);
            u.setPermanentLocked(false);
            u.setLockRemainSeconds(0L);
        }
        u.setExpired(u.getAccountExpireTime() != null && u.getAccountExpireTime().getTime() <= nowMs);
    }

    private void clearDbLockAndResetFailCount(Long userId) {
        if (userId == null) {
            return;
        }
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getUserId, userId)
                .set(SysUser::getLockedFlag, 0)
                .set(SysUser::getLockUntil, null)
                .set(SysUser::getLockReason, "")
                .set(SysUser::getLoginFailCount, 0));
    }

    private SysUser requireUser(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("用户 ID 不能为空！");
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在或已被删除！");
        }
        return user;
    }

    private boolean isCurrentOperator(SysUser targetUser) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LoginUser) || targetUser == null) {
            return false;
        }
        LoginUser lu = (LoginUser) auth.getPrincipal();
        return Objects.equals(lu.getUserId(), targetUser.getUserId())
                || (lu.getUsername() != null && lu.getUsername().equalsIgnoreCase(targetUser.getUsername()));
    }

    private String currentOperatorName() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser) {
            return ((LoginUser) auth.getPrincipal()).getUsername();
        }
        return "admin";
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

    private String validateMaxLen(String raw, int maxLen, String label) {
        String s = trimToEmpty(raw);
        if (s.length() > maxLen) {
            throw new IllegalArgumentException(label + "长度不能超过 " + maxLen + " 个字符！");
        }
        return s;
    }

    private String validatePhone(String raw) {
        String s = trimToEmpty(raw);
        if (s.isEmpty()) {
            return "";
        }
        if (!PHONE_PATTERN.matcher(s).matches()) {
            throw new IllegalArgumentException("联系电话格式不正确（支持 6~24 位数字、+、-）！");
        }
        return s;
    }

    private String validateEmail(String raw) {
        String s = trimToEmpty(raw);
        if (s.isEmpty()) {
            return "";
        }
        if (s.length() > 128 || !EMAIL_PATTERN.matcher(s).matches()) {
            throw new IllegalArgumentException("电子邮箱格式不正确！");
        }
        return s;
    }

    private int safeInt(Integer v, int fallback) {
        return v != null ? v : fallback;
    }

    private String trimToEmpty(String s) {
        return s == null ? "" : s.trim();
    }

    private boolean containsIgnoreCase(String value, String lowerKw) {
        return value != null && value.toLowerCase().contains(lowerKw);
    }
}
