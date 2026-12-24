package com.ruoyi.ai.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * AI 模块自包含 Spring 配置：
 * 1. 独立扫描 com.ruoyi.ai.mapper，无需修改启动类；
 * 2. 独立声明 @EnableScheduling，不隐式依赖路灯等其他模块；
 * 3. 提供自动传递 Spring SecurityContext 的异步执行器，确保流式/工具/日志线程保留当前用户鉴权上下文。
 */
@Configuration
@EnableScheduling
@MapperScan("com.ruoyi.ai.mapper")
public class AiModuleConfig {

    @Bean(name = "aiStreamExecutor", destroyMethod = "shutdown")
    public ExecutorService aiStreamExecutor() {
        AtomicInteger idx = new AtomicInteger(1);
        ThreadPoolExecutor raw = new ThreadPoolExecutor(
                4,
                24,
                60L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(256),
                new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "ai-stream-" + idx.getAndIncrement());
                        t.setDaemon(true);
                        return t;
                    }
                },
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
        return new DelegatingSecurityContextExecutorService(raw);
    }

    @Bean(name = "aiLogExecutor", destroyMethod = "shutdown")
    public ExecutorService aiLogExecutor() {
        AtomicInteger idx = new AtomicInteger(1);
        ThreadPoolExecutor raw = new ThreadPoolExecutor(
                1,
                4,
                60L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(512),
                new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "ai-log-" + idx.getAndIncrement());
                        t.setDaemon(true);
                        return t;
                    }
                },
                new ThreadPoolExecutor.DiscardOldestPolicy()
        );
        return raw;
    }
}
