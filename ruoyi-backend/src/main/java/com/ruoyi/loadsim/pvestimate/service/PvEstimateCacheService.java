package com.ruoyi.loadsim.pvestimate.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.WeatherGridIndex;
import com.ruoyi.loadsim.pvestimate.config.PvCalcProperties;
import com.ruoyi.loadsim.pvestimate.dto.PvEstimateResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * 光伏发电量测算 Redis 缓存服务（TTL 默认 24 小时，Fail-Open 降级容错）
 */
@Service
public class PvEstimateCacheService {

    private static final Logger log = LoggerFactory.getLogger(PvEstimateCacheService.class);

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final PvCalcProperties properties;

    public PvEstimateCacheService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            PvCalcProperties properties) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /**
     * 基于测算物理参数、气象文件路径与校验和构建确定性 SHA-256 缓存键
     */
    public String buildCacheKey(
            double lat,
            double lon,
            double altitude,
            double capacityKw,
            double tilt,
            double azimuthNorm,
            double lossesPct,
            double dcAcRatio,
            WeatherGridIndex grid) {
        return buildCacheKey(
                lat,
                lon,
                altitude,
                capacityKw,
                tilt,
                azimuthNorm,
                lossesPct,
                dcAcRatio,
                "open_rack_glass_polymer",
                null,
                null,
                30,
                grid);
    }

    public String buildCacheKey(
            double lat,
            double lon,
            double altitude,
            double capacityKw,
            double tilt,
            double azimuthNorm,
            double lossesPct,
            double dcAcRatio,
            String mountingType,
            Double dcLossesPct,
            Double acLossesPct,
            int irradianceTimeOffsetMinutes,
            WeatherGridIndex grid) {
        return buildCacheKey(
                lat,
                lon,
                altitude,
                capacityKw,
                tilt,
                azimuthNorm,
                lossesPct,
                dcAcRatio,
                mountingType,
                dcLossesPct,
                acLossesPct,
                irradianceTimeOffsetMinutes,
                null,
                null,
                grid);
    }

    public String buildCacheKey(
            double lat,
            double lon,
            double altitude,
            double capacityKw,
            double tilt,
            double azimuthNorm,
            double lossesPct,
            double dcAcRatio,
            String mountingType,
            Double dcLossesPct,
            Double acLossesPct,
            int irradianceTimeOffsetMinutes,
            Double gammaPdc,
            Double inverterStartupPct,
            WeatherGridIndex grid) {
        String mounting = (mountingType != null && !mountingType.trim().isEmpty())
                ? mountingType.trim()
                : "open_rack_glass_polymer";
        String dcLossStr = dcLossesPct != null ? String.format(Locale.ROOT, "%.2f", dcLossesPct) : "auto";
        String acLossStr = acLossesPct != null ? String.format(Locale.ROOT, "%.2f", acLossesPct) : "auto";
        String gammaStr = gammaPdc != null ? String.format(Locale.ROOT, "%.5f", gammaPdc) : "default";
        String startupStr = inverterStartupPct != null ? String.format(Locale.ROOT, "%.2f", inverterStartupPct) : "default";
        String raw = String.format(
                Locale.ROOT,
                "p0v4|lat=%.6f|lon=%.6f|alt=%.2f|cap=%.4f|tilt=%.2f|az=%.2f|loss=%.2f|ratio=%.3f|mnt=%s|dcl=%s|acl=%s|off=%d|gamma=%s|st=%s|reg=%s|file=%s|sha=%s",
                lat,
                lon,
                altitude,
                capacityKw,
                tilt,
                azimuthNorm,
                lossesPct,
                dcAcRatio,
                mounting,
                dcLossStr,
                acLossStr,
                irradianceTimeOffsetMinutes,
                gammaStr,
                startupStr,
                grid.getRegionCode() != null ? grid.getRegionCode() : "",
                grid.getFilePath() != null ? grid.getFilePath() : "",
                grid.getChecksumSha256() != null ? grid.getChecksumSha256() : "");
        return properties.getCacheKeyPrefix() + sha256Hex(raw);
    }

    public Optional<PvEstimateResponse> get(String cacheKey) {
        if (!properties.isCacheEnabled()) {
            return Optional.empty();
        }
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            return Optional.empty();
        }
        try {
            String json = redisTemplate.opsForValue().get(cacheKey);
            if (json == null || json.isEmpty()) {
                return Optional.empty();
            }
            PvEstimateResponse cached = objectMapper.readValue(json, PvEstimateResponse.class);
            return Optional.ofNullable(cached);
        } catch (Exception ex) {
            log.warn("读取光伏测算 Redis 缓存失败，已降级回源计算 (key={}): {}", cacheKey, ex.getMessage());
            return Optional.empty();
        }
    }

    public void put(String cacheKey, PvEstimateResponse response) {
        if (!properties.isCacheEnabled() || response == null) {
            return;
        }
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            return;
        }
        long ttlHours = Math.max(1L, properties.getCacheTtlHours());
        try {
            String json = objectMapper.writeValueAsString(response);
            redisTemplate.opsForValue().set(cacheKey, json, Duration.ofHours(ttlHours));
        } catch (Exception ex) {
            log.warn("写入光伏测算 Redis 缓存失败，已忽略继续返回结果 (key={}): {}", cacheKey, ex.getMessage());
        }
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JVM 缺少 SHA-256 摘要算法支持", ex);
        }
    }
}
