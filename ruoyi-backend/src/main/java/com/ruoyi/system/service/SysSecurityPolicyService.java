package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.system.domain.SysSecurityPolicy;
import com.ruoyi.system.mapper.SysSecurityPolicyMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统登录安全与密码复杂度策略管理服务
 */
@Service
public class SysSecurityPolicyService {

    private final SysSecurityPolicyMapper policyMapper;

    @Value("${token.maxRetryCount:5}")
    private int defaultMaxRetryCount;

    @Value("${token.lockMinutes:10}")
    private int defaultLockMinutes;

    private volatile SysSecurityPolicy cachedPolicy;

    public SysSecurityPolicyService(SysSecurityPolicyMapper policyMapper) {
        this.policyMapper = policyMapper;
    }

    public SysSecurityPolicy getPolicy() {
        SysSecurityPolicy cached = this.cachedPolicy;
        if (cached != null) {
            return cached;
        }
        SysSecurityPolicy loaded = loadFromDbOrDefault();
        this.cachedPolicy = loaded;
        return loaded;
    }

    public Map<String, Object> getPolicyMap() {
        SysSecurityPolicy p = getPolicy();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("policyKey", p.getPolicyKey());
        res.put("loginLockEnabled", p.isLoginLockEnabledFlag());
        res.put("maxLoginAttempts", normalizeInt(p.getMaxLoginAttempts(), 1, 20, 5));
        res.put("lockMode", normalizeLockMode(p.getLockMode()));
        res.put("lockDurationMinutes", normalizeInt(p.getLockDurationMinutes(), 1, 10080, 10));
        res.put("ipLockEnabled", p.isIpLockEnabledFlag());
        res.put("ipMaxAttempts", normalizeInt(p.getIpMaxAttempts(), 5, 500, 30));
        res.put("ipLockMinutes", normalizeInt(p.getIpLockMinutes(), 1, 1440, 5));
        res.put("pwdMinLength", normalizeInt(p.getPwdMinLength(), 6, 32, 6));
        res.put("pwdRequireUppercase", p.isPwdRequireUppercaseFlag());
        res.put("pwdRequireLowercase", p.isPwdRequireLowercaseFlag());
        res.put("pwdRequireDigit", p.isPwdRequireDigitFlag());
        res.put("pwdRequireSpecial", p.isPwdRequireSpecialFlag());
        res.put("forcePwdChangeOnReset", p.isForcePwdChangeOnResetFlag());
        res.put("policySummary", buildPolicySummary(p));
        res.put("passwordRuleHint", getPasswordRuleHint(p));
        res.put("remark", p.getRemark() != null ? p.getRemark() : "");
        res.put("updateBy", p.getUpdateBy() != null ? p.getUpdateBy() : "admin");
        res.put("updateTime", p.getUpdateTime());
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> savePolicy(Map<String, Object> body, String operator) {
        if (body == null) {
            throw new IllegalArgumentException("安全策略配置参数不能为空！");
        }

        SysSecurityPolicy current = loadFromDbOrDefault();
        boolean loginLockEnabled = parseBoolean(body.get("loginLockEnabled"), current.isLoginLockEnabledFlag());
        int maxLoginAttempts = parseIntInRange(
                body.get("maxLoginAttempts"),
                normalizeInt(current.getMaxLoginAttempts(), 1, 20, 5),
                1,
                20,
                "最大连续登录失败次数必须在 1 ~ 20 次之间！");
        String lockMode = parseLockMode(body.get("lockMode"), normalizeLockMode(current.getLockMode()));
        int lockDurationMinutes = parseIntInRange(
                body.get("lockDurationMinutes"),
                normalizeInt(current.getLockDurationMinutes(), 1, 10080, 10),
                1,
                10080,
                "定时锁定时长必须在 1 ~ 10080 分钟（7天）之间！");
        boolean ipLockEnabled = parseBoolean(body.get("ipLockEnabled"), current.isIpLockEnabledFlag());
        int ipMaxAttempts = parseIntInRange(
                body.get("ipMaxAttempts"),
                normalizeInt(current.getIpMaxAttempts(), 5, 500, 30),
                5,
                500,
                "来源 IP 最大失败次数必须在 5 ~ 500 次之间！");
        int ipLockMinutes = parseIntInRange(
                body.get("ipLockMinutes"),
                normalizeInt(current.getIpLockMinutes(), 1, 1440, 5),
                1,
                1440,
                "来源 IP 锁定时长必须在 1 ~ 1440 分钟之间！");
        int pwdMinLength = parseIntInRange(
                body.get("pwdMinLength"),
                normalizeInt(current.getPwdMinLength(), 6, 32, 6),
                6,
                32,
                "密码最小长度必须在 6 ~ 32 位之间！");

        boolean pwdRequireUppercase = parseBoolean(body.get("pwdRequireUppercase"), current.isPwdRequireUppercaseFlag());
        boolean pwdRequireLowercase = parseBoolean(body.get("pwdRequireLowercase"), current.isPwdRequireLowercaseFlag());
        boolean pwdRequireDigit = parseBoolean(body.get("pwdRequireDigit"), current.isPwdRequireDigitFlag());
        boolean pwdRequireSpecial = parseBoolean(body.get("pwdRequireSpecial"), current.isPwdRequireSpecialFlag());
        boolean forcePwdChangeOnReset = parseBoolean(body.get("forcePwdChangeOnReset"), current.isForcePwdChangeOnResetFlag());

        String remark = body.containsKey("remark") && body.get("remark") != null
                ? body.get("remark").toString().trim()
                : (current.getRemark() != null ? current.getRemark() : "");
        if (remark.length() > 500) {
            throw new IllegalArgumentException("策略备注长度不能超过 500 个字符！");
        }

        SysSecurityPolicy existing = findDbPolicy();
        SysSecurityPolicy target = existing != null ? existing : new SysSecurityPolicy();
        target.setPolicyKey(SysSecurityPolicy.POLICY_KEY_DEFAULT);
        target.setLoginLockEnabled(loginLockEnabled ? 1 : 0);
        target.setMaxLoginAttempts(maxLoginAttempts);
        target.setLockMode(lockMode);
        target.setLockDurationMinutes(lockDurationMinutes);
        target.setIpLockEnabled(ipLockEnabled ? 1 : 0);
        target.setIpMaxAttempts(ipMaxAttempts);
        target.setIpLockMinutes(ipLockMinutes);
        target.setPwdMinLength(pwdMinLength);
        target.setPwdRequireUppercase(pwdRequireUppercase ? 1 : 0);
        target.setPwdRequireLowercase(pwdRequireLowercase ? 1 : 0);
        target.setPwdRequireDigit(pwdRequireDigit ? 1 : 0);
        target.setPwdRequireSpecial(pwdRequireSpecial ? 1 : 0);
        target.setForcePwdChangeOnReset(forcePwdChangeOnReset ? 1 : 0);
        target.setRemark(remark);
        target.setUpdateBy(operator != null && !operator.trim().isEmpty() ? operator.trim() : "admin");
        target.setUpdateTime(new Date());

        if (existing == null) {
            target.setDelFlag("0");
            target.setDelToken(0L);
            policyMapper.insert(target);
        } else {
            policyMapper.updateById(target);
        }

        this.cachedPolicy = target;
        return getPolicyMap();
    }

    public void validatePasswordStrength(String rawPassword) {
        SysSecurityPolicy p = getPolicy();
        int minLen = normalizeInt(p.getPwdMinLength(), 6, 32, 6);
        if (rawPassword == null || rawPassword.length() < minLen) {
            throw new IllegalArgumentException("密码长度不能少于 " + minLen + " 位！（当前要求：" + getPasswordRuleHint(p) + "）");
        }
        List<String> missing = new ArrayList<>();
        if (p.isPwdRequireUppercaseFlag() && !containsMatch(rawPassword, 'A', 'Z')) {
            missing.add("大写字母");
        }
        if (p.isPwdRequireLowercaseFlag() && !containsMatch(rawPassword, 'a', 'z')) {
            missing.add("小写字母");
        }
        if (p.isPwdRequireDigitFlag() && !containsMatch(rawPassword, '0', '9')) {
            missing.add("数字");
        }
        if (p.isPwdRequireSpecialFlag() && !containsSpecialChar(rawPassword)) {
            missing.add("特殊字符");
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException(
                    "密码强度不符合当前安全策略，还缺少：" + String.join("、", missing)
                            + "！（当前要求：" + getPasswordRuleHint(p) + "）");
        }
    }

    public String getPasswordRuleHint() {
        return getPasswordRuleHint(getPolicy());
    }

    public void evictCache() {
        this.cachedPolicy = null;
    }

    private SysSecurityPolicy loadFromDbOrDefault() {
        try {
            SysSecurityPolicy row = findDbPolicy();
            if (row != null) {
                return row;
            }
        } catch (Exception ignored) {
            // 启动初期或单元测试未建表前安全回退默认策略
        }
        return buildDefaultPolicy();
    }

    private SysSecurityPolicy findDbPolicy() {
        return policyMapper.selectOne(
                new LambdaQueryWrapper<SysSecurityPolicy>()
                        .eq(SysSecurityPolicy::getPolicyKey, SysSecurityPolicy.POLICY_KEY_DEFAULT)
                        .last("LIMIT 1"));
    }

    private SysSecurityPolicy buildDefaultPolicy() {
        SysSecurityPolicy p = new SysSecurityPolicy();
        p.setPolicyKey(SysSecurityPolicy.POLICY_KEY_DEFAULT);
        p.setLoginLockEnabled(1);
        p.setMaxLoginAttempts(Math.max(1, Math.min(20, defaultMaxRetryCount)));
        p.setLockMode(SysSecurityPolicy.LOCK_MODE_TIMED);
        p.setLockDurationMinutes(Math.max(1, Math.min(10080, defaultLockMinutes)));
        p.setIpLockEnabled(1);
        p.setIpMaxAttempts(30);
        p.setIpLockMinutes(5);
        p.setPwdMinLength(6);
        p.setPwdRequireUppercase(0);
        p.setPwdRequireLowercase(0);
        p.setPwdRequireDigit(0);
        p.setPwdRequireSpecial(0);
        p.setForcePwdChangeOnReset(0);
        p.setRemark("");
        p.setUpdateBy("system");
        return p;
    }

    private String buildPolicySummary(SysSecurityPolicy p) {
        if (!p.isLoginLockEnabledFlag()) {
            return "已关闭账号级登录失败锁定";
        }
        int maxAttempts = normalizeInt(p.getMaxLoginAttempts(), 1, 20, 5);
        if (p.isPermanentLockMode()) {
            return "连续失败 " + maxAttempts + " 次后永久锁定（需管理员手动解锁）";
        }
        int minutes = normalizeInt(p.getLockDurationMinutes(), 1, 10080, 10);
        return "连续失败 " + maxAttempts + " 次后定时锁定 " + minutes + " 分钟";
    }

    private String getPasswordRuleHint(SysSecurityPolicy p) {
        int minLen = normalizeInt(p.getPwdMinLength(), 6, 32, 6);
        List<String> reqs = new ArrayList<>();
        if (p.isPwdRequireUppercaseFlag()) {
            reqs.add("大写字母");
        }
        if (p.isPwdRequireLowercaseFlag()) {
            reqs.add("小写字母");
        }
        if (p.isPwdRequireDigitFlag()) {
            reqs.add("数字");
        }
        if (p.isPwdRequireSpecialFlag()) {
            reqs.add("特殊字符");
        }
        if (reqs.isEmpty()) {
            return "至少 " + minLen + " 位";
        }
        return "至少 " + minLen + " 位，且须包含" + String.join("、", reqs);
    }

    private boolean containsMatch(String s, char low, char high) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= low && c <= high) {
                return true;
            }
        }
        return false;
    }

    private boolean containsSpecialChar(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isLetterOrDigit(c) && !Character.isWhitespace(c)) {
                return true;
            }
        }
        return false;
    }

    private int normalizeInt(Integer val, int min, int max, int fallback) {
        if (val == null) {
            return fallback;
        }
        return Math.max(min, Math.min(max, val));
    }

    private String normalizeLockMode(String mode) {
        if (SysSecurityPolicy.LOCK_MODE_PERMANENT.equalsIgnoreCase(mode)) {
            return SysSecurityPolicy.LOCK_MODE_PERMANENT;
        }
        return SysSecurityPolicy.LOCK_MODE_TIMED;
    }

    private String parseLockMode(Object raw, String fallback) {
        if (raw == null) {
            return fallback;
        }
        String s = raw.toString().trim().toUpperCase();
        if (SysSecurityPolicy.LOCK_MODE_TIMED.equals(s) || SysSecurityPolicy.LOCK_MODE_PERMANENT.equals(s)) {
            return s;
        }
        throw new IllegalArgumentException("锁定方式仅支持 TIMED（定时自动解锁）或 PERMANENT（永久锁定）！");
    }

    private boolean parseBoolean(Object raw, boolean fallback) {
        if (raw == null) {
            return fallback;
        }
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        if (raw instanceof Number) {
            return ((Number) raw).intValue() != 0;
        }
        String s = raw.toString().trim();
        if ("true".equalsIgnoreCase(s) || "1".equals(s)) {
            return true;
        }
        if ("false".equalsIgnoreCase(s) || "0".equals(s)) {
            return false;
        }
        return fallback;
    }

    private int parseIntInRange(Object raw, int fallback, int min, int max, String errorMsg) {
        if (raw == null) {
            return fallback;
        }
        int v;
        if (raw instanceof Number) {
            v = ((Number) raw).intValue();
        } else {
            String s = raw.toString().trim();
            if (s.isEmpty()) {
                return fallback;
            }
            try {
                v = Integer.parseInt(s);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(errorMsg);
            }
        }
        if (v < min || v > max) {
            throw new IllegalArgumentException(errorMsg);
        }
        return v;
    }
}
