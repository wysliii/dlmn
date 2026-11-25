package com.ruoyi.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 轻量无外部依赖的认证会话管理、Token 主动吊销与双维度防暴力破解组件：
 * - LoginUser 有界短时缓存（避免每次请求多次查库，支持角色/用户变更立即驱逐）
 * - JWT 吊销黑名单（登出/改密/停用后旧 Token 立即失效）
 * - 账号 + IP 双维度有界防爆破计数（不存在账号绝不写入账号 Map，防止随机账号 OOM）
 */
@Component
public class AuthSessionManager {

    private static final int MAX_USER_CACHE_SIZE = 5000;
    private static final long USER_CACHE_TTL_MS = 30_000L;
    private static final int MAX_REVOKED_TOKENS = 20_000;
    private static final int MAX_ACCOUNT_RETRIES = 5000;
    private static final int MAX_IP_RETRIES = 10_000;
    private static final int IP_MAX_RETRY_COUNT = 30;
    private static final long IP_LOCK_MILLIS = 5 * 60_000L;

    @Value("${token.maxRetryCount:5}")
    private int maxRetryCount;

    @Value("${token.lockMinutes:10}")
    private long lockMinutes;

    private static class CachedUser {
        final LoginUser loginUser;
        final long expireAt;

        CachedUser(LoginUser loginUser, long expireAt) {
            this.loginUser = loginUser;
            this.expireAt = expireAt;
        }
    }

    private final Map<String, CachedUser> loginUserCache = new ConcurrentHashMap<>();
    private final Map<String, Long> revokedTokens = new ConcurrentHashMap<>();

    private final Map<String, Integer> accountRetryMap = new ConcurrentHashMap<>();
    private final Map<String, Long> accountLockUntilMap = new ConcurrentHashMap<>();
    private final Map<String, Integer> ipRetryMap = new ConcurrentHashMap<>();
    private final Map<String, Long> ipLockUntilMap = new ConcurrentHashMap<>();

    // ==================== LoginUser 缓存 ====================

    public LoginUser getOrLoadUser(String username, Supplier<LoginUser> loader) {
        if (username == null || username.trim().isEmpty()) {
            return null;
        }
        String key = username.trim();
        long now = System.currentTimeMillis();
        CachedUser cached = loginUserCache.get(key);
        if (cached != null && now < cached.expireAt) {
            return cached.loginUser;
        }
        LoginUser loaded = loader.get();
        if (loaded != null && loaded.isEnabled()) {
            if (loginUserCache.size() >= MAX_USER_CACHE_SIZE) {
                pruneExpiredUsers(now);
                if (loginUserCache.size() >= MAX_USER_CACHE_SIZE) {
                    loginUserCache.clear();
                }
            }
            loginUserCache.put(key, new CachedUser(loaded, now + USER_CACHE_TTL_MS));
        } else {
            loginUserCache.remove(key);
        }
        return loaded;
    }

    public void evictUser(String username) {
        if (username != null && !username.trim().isEmpty()) {
            loginUserCache.remove(username.trim());
        }
    }

    public void evictAllUsers() {
        loginUserCache.clear();
    }

    private void pruneExpiredUsers(long now) {
        Iterator<Map.Entry<String, CachedUser>> it = loginUserCache.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, CachedUser> e = it.next();
            if (e.getValue() == null || now >= e.getValue().expireAt) {
                it.remove();
            }
        }
    }

    // ==================== Token 主动吊销 ====================

    public void revokeToken(String jti, String rawToken, long expireAtMs) {
        long now = System.currentTimeMillis();
        long effectiveExpire = Math.max(expireAtMs, now + 60_000L);
        if (revokedTokens.size() >= MAX_REVOKED_TOKENS) {
            pruneExpiredRevocations(now);
            if (revokedTokens.size() >= MAX_REVOKED_TOKENS) {
                revokedTokens.clear();
            }
        }
        if (jti != null && !jti.trim().isEmpty()) {
            revokedTokens.put("jti:" + jti.trim(), effectiveExpire);
        }
        if (rawToken != null && !rawToken.trim().isEmpty()) {
            revokedTokens.put("tok:" + sha256Hex(rawToken.trim()), effectiveExpire);
        }
    }

    public boolean isRevoked(String jti, String rawToken) {
        long now = System.currentTimeMillis();
        if (jti != null && !jti.trim().isEmpty()) {
            String jtiKey = "jti:" + jti.trim();
            Long exp = revokedTokens.get(jtiKey);
            if (exp != null) {
                if (now < exp) {
                    return true;
                }
                revokedTokens.remove(jtiKey);
            }
        }
        if (rawToken != null && !rawToken.trim().isEmpty()) {
            String tokKey = "tok:" + sha256Hex(rawToken.trim());
            Long exp = revokedTokens.get(tokKey);
            if (exp != null) {
                if (now < exp) {
                    return true;
                }
                revokedTokens.remove(tokKey);
            }
        }
        return false;
    }

    private void pruneExpiredRevocations(long now) {
        Iterator<Map.Entry<String, Long>> it = revokedTokens.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> e = it.next();
            if (e.getValue() == null || now >= e.getValue()) {
                it.remove();
            }
        }
    }

    // ==================== 双维度防暴力破解 ====================

    public void checkIpAllowed(String clientIp, boolean ipLockEnabled) {
        if (!ipLockEnabled || !isTrackableIp(clientIp)) {
            return;
        }
        long now = System.currentTimeMillis();
        Long ipLockUntil = ipLockUntilMap.get(clientIp);
        if (ipLockUntil != null) {
            if (now < ipLockUntil) {
                long remainSec = (ipLockUntil - now) / 1000 + 1;
                throw new IllegalArgumentException("当前来源 IP 连续失败次数过多，请 " + remainSec + " 秒后再试！");
            } else {
                ipLockUntilMap.remove(clientIp);
            }
        }
    }

    public void recordIpFailure(String clientIp, boolean ipLockEnabled, int ipMaxAttempts, long ipLockMinutes) {
        if (!ipLockEnabled || !isTrackableIp(clientIp)) {
            return;
        }
        if (ipRetryMap.size() >= MAX_IP_RETRIES && !ipRetryMap.containsKey(clientIp)) {
            ipRetryMap.clear();
        }
        int limit = Math.max(1, ipMaxAttempts);
        long lockMs = Math.max(1L, ipLockMinutes) * 60_000L;
        int count = ipRetryMap.getOrDefault(clientIp, 0) + 1;
        if (count >= limit) {
            if (ipLockUntilMap.size() >= MAX_IP_RETRIES) {
                pruneExpiredLocks(ipLockUntilMap, System.currentTimeMillis());
            }
            ipLockUntilMap.put(clientIp, System.currentTimeMillis() + lockMs);
            ipRetryMap.remove(clientIp);
        } else {
            ipRetryMap.put(clientIp, count);
        }
    }

    public void clearIpFailures(String clientIp) {
        if (isTrackableIp(clientIp)) {
            ipRetryMap.remove(clientIp);
            ipLockUntilMap.remove(clientIp);
        }
    }

    public void checkLoginAllowed(String username, String clientIp) {
        long now = System.currentTimeMillis();
        Long lockUntil = accountLockUntilMap.get(username);
        if (lockUntil != null) {
            if (now < lockUntil) {
                long remainSec = (lockUntil - now) / 1000 + 1;
                throw new IllegalArgumentException("密码连续输错次数过多，账号已暂时锁定，请 " + remainSec + " 秒后再试！");
            } else {
                accountLockUntilMap.remove(username);
            }
        }
        if (isTrackableIp(clientIp)) {
            Long ipLockUntil = ipLockUntilMap.get(clientIp);
            if (ipLockUntil != null) {
                if (now < ipLockUntil) {
                    long remainSec = (ipLockUntil - now) / 1000 + 1;
                    throw new IllegalArgumentException("当前来源 IP 连续失败次数过多，请 " + remainSec + " 秒后再试！");
                } else {
                    ipLockUntilMap.remove(clientIp);
                }
            }
        }
    }

    public void recordNonExistentUserFailure(String clientIp) {
        recordIpFailure(clientIp);
    }

    public int recordExistingUserFailure(String username, String clientIp) {
        recordIpFailure(clientIp);
        if (accountRetryMap.size() >= MAX_ACCOUNT_RETRIES && !accountRetryMap.containsKey(username)) {
            accountRetryMap.clear();
        }
        int limit = Math.max(1, maxRetryCount);
        int count = accountRetryMap.getOrDefault(username, 0) + 1;
        if (count >= limit) {
            if (accountLockUntilMap.size() >= MAX_ACCOUNT_RETRIES) {
                pruneExpiredLocks(accountLockUntilMap, System.currentTimeMillis());
            }
            accountLockUntilMap.put(username, System.currentTimeMillis() + lockMinutes * 60 * 1000L);
            accountRetryMap.remove(username);
            return 0;
        }
        accountRetryMap.put(username, count);
        return limit - count;
    }

    public void clearFailuresOnSuccess(String username, String clientIp) {
        if (username != null) {
            accountRetryMap.remove(username);
            accountLockUntilMap.remove(username);
        }
        if (isTrackableIp(clientIp)) {
            ipRetryMap.remove(clientIp);
            ipLockUntilMap.remove(clientIp);
        }
    }

    public Map<String, Long> getLockedUsersRemainingSeconds() {
        long now = System.currentTimeMillis();
        Map<String, Long> result = new LinkedHashMap<>();
        Iterator<Map.Entry<String, Long>> it = accountLockUntilMap.entrySet().iterator();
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

    public boolean unlockUser(String username) {
        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("待解锁账号不能为空！");
        }
        String uname = username.trim();
        accountRetryMap.remove(uname);
        return accountLockUntilMap.remove(uname) != null;
    }

    private void recordIpFailure(String clientIp) {
        if (!isTrackableIp(clientIp)) {
            return;
        }
        if (ipRetryMap.size() >= MAX_IP_RETRIES && !ipRetryMap.containsKey(clientIp)) {
            ipRetryMap.clear();
        }
        int count = ipRetryMap.getOrDefault(clientIp, 0) + 1;
        if (count >= IP_MAX_RETRY_COUNT) {
            if (ipLockUntilMap.size() >= MAX_IP_RETRIES) {
                pruneExpiredLocks(ipLockUntilMap, System.currentTimeMillis());
            }
            ipLockUntilMap.put(clientIp, System.currentTimeMillis() + IP_LOCK_MILLIS);
            ipRetryMap.remove(clientIp);
        } else {
            ipRetryMap.put(clientIp, count);
        }
    }

    private void pruneExpiredLocks(Map<String, Long> map, long now) {
        Iterator<Map.Entry<String, Long>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> e = it.next();
            if (e.getValue() == null || now >= e.getValue()) {
                it.remove();
            }
        }
        if (map.size() >= MAX_ACCOUNT_RETRIES) {
            map.clear();
        }
    }

    private boolean isTrackableIp(String ip) {
        if (ip == null) {
            return false;
        }
        String s = ip.trim();
        return !s.isEmpty() && !"local".equalsIgnoreCase(s) && !"unknown".equalsIgnoreCase(s);
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
