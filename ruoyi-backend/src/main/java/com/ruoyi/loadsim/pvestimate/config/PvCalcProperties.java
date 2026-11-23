package com.ruoyi.loadsim.pvestimate.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 光伏发电量测算与 Python 微服务调用配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "pv.estimate")
public class PvCalcProperties {

    /**
     * Python 计算微服务基础地址
     */
    private String pythonServiceUrl = "http://127.0.0.1:8000";

    /**
     * 仿真计算接口路径
     */
    private String simulatePath = "/api/v1/pv/simulate";

    /**
     * TCP 连接超时（毫秒）
     */
    private int connectTimeoutMs = 5000;

    /**
     * HTTP 响应读取超时（毫秒）
     */
    private int readTimeoutMs = 30000;

    /**
     * 瞬时 5xx 或连接抖动最大重试次数
     */
    private int maxRetries = 1;

    /**
     * 是否启用 Redis 缓存
     */
    private boolean cacheEnabled = true;

    /**
     * Redis 缓存有效期（小时，默认 24 小时）
     */
    private long cacheTtlHours = 24L;

    /**
     * Redis 缓存 Key 前缀
     */
    private String cacheKeyPrefix = "pv:estimate:v1:";

    /**
     * 第一阶段空间索引外接矩形半径（度）
     */
    private double boundingBoxDeg = 2.0;

    /**
     * 最大允许气象站匹配距离（km，<= 0 表示不限制）
     */
    private double maxMatchDistanceKm = 1000.0;
}
