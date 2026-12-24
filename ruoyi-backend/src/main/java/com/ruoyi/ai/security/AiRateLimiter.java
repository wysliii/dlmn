package com.ruoyi.ai.security;

import com.ruoyi.ai.api.AiException;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 单用户每分钟滑动窗口限流器（进程内实现，适用于当前单实例部署；多实例部署时可替换为 Redis Lua 滑动窗口）。
 */
@Component
public class AiRateLimiter {

    private static final long WINDOW_MS = 60_000L;
    private final ConcurrentHashMap<String, Deque<Long>> userBuckets = new ConcurrentHashMap<>();

    public void checkAndAcquire(String username, int limitPerMin) {
        if (limitPerMin <= 0) {
            return;
        }
        String key = (username == null || username.trim().isEmpty()) ? "anonymous" : username.trim();
        Deque<Long> bucket = userBuckets.computeIfAbsent(key, k -> new ArrayDeque<Long>());
        long now = System.currentTimeMillis();
        synchronized (bucket) {
            while (!bucket.isEmpty() && now - bucket.peekFirst() >= WINDOW_MS) {
                bucket.pollFirst();
            }
            if (bucket.size() >= limitPerMin) {
                throw AiException.rateLimited("AI 调用过于频繁，每分钟最多允许 " + limitPerMin + " 次请求，请稍后再试！");
            }
            bucket.addLast(now);
        }
    }

    public void clearAll() {
        userBuckets.clear();
    }
}
