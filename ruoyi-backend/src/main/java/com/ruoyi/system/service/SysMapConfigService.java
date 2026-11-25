package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.system.domain.SysMapConfig;
import com.ruoyi.system.mapper.SysMapConfigMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 运维管理 - 高德地图 Key 配置服务
 */
@Service
public class SysMapConfigService {

    public static final String PROVIDER_AMAP = "AMAP";
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile(".*\\s+.*");

    private final SysMapConfigMapper mapConfigMapper;

    public SysMapConfigService(SysMapConfigMapper mapConfigMapper) {
        this.mapConfigMapper = mapConfigMapper;
    }

    public Map<String, Object> getAdminConfig() {
        SysMapConfig row = findActiveAmapConfig();
        String key = row != null ? trimToEmpty(row.getAmapKey()) : "";
        String securityCode = row != null ? trimToEmpty(row.getAmapSecurityCode()) : "";
        boolean hasKey = !key.isEmpty();
        boolean rowEnabled = row != null && Integer.valueOf(1).equals(row.getEnabled());
        boolean enabled = hasKey && rowEnabled;

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("provider", PROVIDER_AMAP);
        res.put("configured", enabled);
        res.put("enabled", enabled);
        res.put("hasKey", hasKey);
        res.put("amapKey", key);
        res.put("amapKeyMasked", maskSecret(key));
        res.put("amapSecurityCode", securityCode);
        res.put("hasSecurityCode", !securityCode.isEmpty());
        res.put("remark", row != null ? trimToEmpty(row.getRemark()) : "");
        res.put("updateBy", row != null ? trimToEmpty(row.getUpdateBy()) : "");
        res.put("updateTime", row != null ? row.getUpdateTime() : null);
        return res;
    }

    public Map<String, Object> getRuntimeConfig() {
        SysMapConfig row = findActiveAmapConfig();
        String key = row != null ? trimToEmpty(row.getAmapKey()) : "";
        String securityCode = row != null ? trimToEmpty(row.getAmapSecurityCode()) : "";
        boolean configured = row != null && Integer.valueOf(1).equals(row.getEnabled()) && !key.isEmpty();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("provider", PROVIDER_AMAP);
        res.put("configured", configured);
        res.put("enabled", configured);
        res.put("amapKey", configured ? key : "");
        res.put("amapSecurityCode", configured ? securityCode : "");
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveAmapConfig(
            String amapKey,
            String amapSecurityCode,
            Boolean enabled,
            String remark,
            String operator) {
        String key = trimToEmpty(amapKey);
        String securityCode = trimToEmpty(amapSecurityCode);
        String cleanRemark = trimToEmpty(remark);
        String cleanOperator = trimToEmpty(operator);

        if (key.length() > 128) {
            throw new IllegalArgumentException("高德地图 Key 长度不能超过 128 个字符！");
        }
        if (WHITESPACE_PATTERN.matcher(key).matches()) {
            throw new IllegalArgumentException("高德地图 Key 不能包含空白字符！");
        }
        if (securityCode.length() > 128) {
            throw new IllegalArgumentException("高德地图安全密钥长度不能超过 128 个字符！");
        }
        if (WHITESPACE_PATTERN.matcher(securityCode).matches()) {
            throw new IllegalArgumentException("高德地图安全密钥不能包含空白字符！");
        }
        if (cleanRemark.length() > 500) {
            throw new IllegalArgumentException("备注说明长度不能超过 500 个字符！");
        }

        int effectiveEnabled = (!key.isEmpty() && !Boolean.FALSE.equals(enabled)) ? 1 : 0;
        Date now = new Date();

        SysMapConfig existing = findActiveAmapConfig();
        if (existing == null) {
            SysMapConfig entity = new SysMapConfig();
            entity.setProvider(PROVIDER_AMAP);
            entity.setEnabled(effectiveEnabled);
            entity.setAmapKey(key);
            entity.setAmapSecurityCode(securityCode);
            entity.setRemark(cleanRemark);
            entity.setUpdateBy(cleanOperator);
            entity.setUpdateTime(now);
            entity.setDelFlag("0");
            entity.setDelToken(0L);
            mapConfigMapper.insert(entity);
        } else {
            existing.setEnabled(effectiveEnabled);
            existing.setAmapKey(key);
            existing.setAmapSecurityCode(securityCode);
            existing.setRemark(cleanRemark);
            existing.setUpdateBy(cleanOperator);
            existing.setUpdateTime(now);
            mapConfigMapper.updateById(existing);
        }

        return getAdminConfig();
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> clearAmapConfig(String operator) {
        SysMapConfig existing = findActiveAmapConfig();
        if (existing != null && existing.getId() != null) {
            existing.setUpdateBy(trimToEmpty(operator));
            existing.setUpdateTime(new Date());
            mapConfigMapper.updateById(existing);
            mapConfigMapper.deleteById(existing.getId());
        }
        return getAdminConfig();
    }

    private SysMapConfig findActiveAmapConfig() {
        return mapConfigMapper.selectOne(
                new LambdaQueryWrapper<SysMapConfig>()
                        .eq(SysMapConfig::getProvider, PROVIDER_AMAP)
                        .last("LIMIT 1"));
    }

    private String trimToEmpty(String s) {
        return s == null ? "" : s.trim();
    }

    private String maskSecret(String secret) {
        String s = trimToEmpty(secret);
        if (s.isEmpty()) {
            return "";
        }
        if (s.length() <= 8) {
            return "****";
        }
        return s.substring(0, 4) + "****" + s.substring(s.length() - 4);
    }
}
