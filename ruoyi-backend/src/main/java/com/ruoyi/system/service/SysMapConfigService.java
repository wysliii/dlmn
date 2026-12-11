package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.system.domain.SysMapConfig;
import com.ruoyi.system.mapper.SysMapConfigMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 运维管理 - 地图配置与全域 GIS 首页大屏配置服务
 */
@Service
public class SysMapConfigService {

    public static final String PROVIDER_AMAP = "AMAP";
    public static final String PROVIDER_TIANDITU = "TIANDITU";
    public static final String PROVIDER_GIS_HOME = "GIS_HOME";
    public static final String TIANDITU_TILE_PROXY_BASE = "/api/ops/map/tiles/tdt";
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile(".*\\s+.*");
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<Map<String, Object>>() {};

    private static final List<String> DEFAULT_KPI_CARDS = Collections.unmodifiableList(
            Arrays.asList("PROJECT_TOTAL", "PV_CAP", "ESS_AND_GEN", "SURVEY_AND_HEALTH")
    );
    private static final Set<String> ALLOWED_KPI_CARDS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "PROJECT_TOTAL", "PV_CAP", "ESS_AND_GEN", "ANNUAL_LOAD", "ANNUAL_SAVINGS", "SURVEY_AND_HEALTH"
            ))
    );
    private static final List<String> DEFAULT_METRIC_MODES = Collections.unmodifiableList(
            Arrays.asList("MARKER", "PV_CAP", "ESS_CAP", "ANNUAL_LOAD", "ANNUAL_SAVINGS")
    );
    private static final Set<String> ALLOWED_METRIC_MODES = Collections.unmodifiableSet(
            new LinkedHashSet<>(DEFAULT_METRIC_MODES)
    );
    private static final List<String> DEFAULT_QUICK_LINKS = Collections.unmodifiableList(
            Arrays.asList("SURVEY", "SIM_8760", "ROOFTOP_PV", "PV_STORAGE")
    );
    private static final Set<String> ALLOWED_QUICK_LINKS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "SURVEY", "SIM_8760", "ROOFTOP_PV", "PV_STORAGE", "TREE_SUMMARY", "DATA_QUALITY",
                    "SCADA_CANVAS", "STREETLIGHT_SURVEY", "STREETLIGHT_DASHBOARD"
            ))
    );
    private static final Set<String> ALLOWED_HEADER_DISPLAY_MODES = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList("ALWAYS", "BIG_SCREEN_ONLY", "NEVER"))
    );
    private static final Set<String> ALLOWED_BASEMAPS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "amap_darkblue", "amap_dark", "amap_normal", "amap_satellite",
                    "satellite", "vector", "darkvec", "offline"
            ))
    );

    private final SysMapConfigMapper mapConfigMapper;
    private final ObjectMapper objectMapper;
    private volatile String cachedTiandituTk = "";
    private volatile boolean tiandituTkCacheLoaded = false;

    public SysMapConfigService(SysMapConfigMapper mapConfigMapper, ObjectMapper objectMapper) {
        this.mapConfigMapper = mapConfigMapper;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> getAdminConfig() {
        return getAdminConfig(true);
    }

    public Map<String, Object> getAdminConfig(boolean includeSecrets) {
        SysMapConfig row = findActiveConfig(PROVIDER_AMAP);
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
        res.put("amapKey", includeSecrets ? key : "");
        res.put("amapKeyMasked", maskSecret(key));
        res.put("amapSecurityCode", includeSecrets ? securityCode : "");
        res.put("hasSecurityCode", !securityCode.isEmpty());
        res.put("remark", row != null ? trimToEmpty(row.getRemark()) : "");
        res.put("updateBy", row != null ? trimToEmpty(row.getUpdateBy()) : "");
        res.put("updateTime", row != null ? row.getUpdateTime() : null);
        return res;
    }

    public Map<String, Object> getRuntimeConfig() {
        return getRuntimeConfig(true);
    }

    public Map<String, Object> getRuntimeConfig(boolean includeAmapSecrets) {
        SysMapConfig row = findActiveConfig(PROVIDER_AMAP);
        String key = row != null ? trimToEmpty(row.getAmapKey()) : "";
        String securityCode = row != null ? trimToEmpty(row.getAmapSecurityCode()) : "";
        boolean configured = row != null && Integer.valueOf(1).equals(row.getEnabled()) && !key.isEmpty();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("provider", PROVIDER_AMAP);
        res.put("configured", configured);
        res.put("enabled", configured);
        res.put("amapKey", (configured && includeAmapSecrets) ? key : "");
        res.put("amapSecurityCode", (configured && includeAmapSecrets) ? securityCode : "");
        res.put("tianditu", getTiandituRuntimeConfig());
        res.put("gisHome", getGisHomeRuntimeConfig());
        return res;
    }

    public Map<String, Object> getTiandituAdminConfig() {
        return getTiandituAdminConfig(true);
    }

    public Map<String, Object> getTiandituAdminConfig(boolean includeSecrets) {
        SysMapConfig row = findActiveConfig(PROVIDER_TIANDITU);
        String tk = row != null ? trimToEmpty(row.getAmapKey()) : "";
        boolean hasKey = !tk.isEmpty();
        boolean rowEnabled = row != null && Integer.valueOf(1).equals(row.getEnabled());
        boolean enabled = hasKey && rowEnabled;

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("provider", PROVIDER_TIANDITU);
        res.put("configured", enabled);
        res.put("enabled", enabled);
        res.put("hasKey", hasKey);
        res.put("tiandituTk", includeSecrets ? tk : "");
        res.put("tiandituTkMasked", maskSecret(tk));
        res.put("remark", row != null ? trimToEmpty(row.getRemark()) : "");
        res.put("updateBy", row != null ? trimToEmpty(row.getUpdateBy()) : "");
        res.put("updateTime", row != null ? row.getUpdateTime() : null);
        return res;
    }

    public Map<String, Object> getTiandituRuntimeConfig() {
        SysMapConfig row = findActiveConfig(PROVIDER_TIANDITU);
        String tk = row != null ? trimToEmpty(row.getAmapKey()) : "";
        boolean configured = row != null && Integer.valueOf(1).equals(row.getEnabled()) && !tk.isEmpty();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("provider", PROVIDER_TIANDITU);
        res.put("configured", configured);
        res.put("enabled", configured);
        res.put("proxyEnabled", configured);
        res.put("tileProxyBase", configured ? TIANDITU_TILE_PROXY_BASE : "");
        res.put("tk", "");
        return res;
    }

    /**
     * 服务端内部获取当前已启用的天地图密钥（带内存缓存，不向普通前端下发）
     */
    public String getActiveTiandituTk() {
        if (tiandituTkCacheLoaded) {
            return cachedTiandituTk;
        }
        synchronized (this) {
            if (!tiandituTkCacheLoaded) {
                SysMapConfig row = findActiveConfig(PROVIDER_TIANDITU);
                String tk = row != null ? trimToEmpty(row.getAmapKey()) : "";
                boolean configured = row != null && Integer.valueOf(1).equals(row.getEnabled()) && !tk.isEmpty();
                cachedTiandituTk = configured ? tk : "";
                tiandituTkCacheLoaded = true;
            }
            return cachedTiandituTk;
        }
    }

    private void invalidateTiandituTkCache() {
        tiandituTkCacheLoaded = false;
        cachedTiandituTk = "";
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

        SysMapConfig existing = findActiveConfig(PROVIDER_AMAP);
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
        SysMapConfig existing = findActiveConfig(PROVIDER_AMAP);
        if (existing != null && existing.getId() != null) {
            existing.setUpdateBy(trimToEmpty(operator));
            existing.setUpdateTime(new Date());
            mapConfigMapper.updateById(existing);
            mapConfigMapper.deleteById(existing.getId());
        }
        return getAdminConfig();
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveTiandituConfig(
            String tiandituTk,
            Boolean enabled,
            String remark,
            String operator) {
        String tk = trimToEmpty(tiandituTk);
        String cleanRemark = trimToEmpty(remark);
        String cleanOperator = trimToEmpty(operator);

        if (tk.length() > 128) {
            throw new IllegalArgumentException("天地图密钥 (tk) 长度不能超过 128 个字符！");
        }
        if (WHITESPACE_PATTERN.matcher(tk).matches()) {
            throw new IllegalArgumentException("天地图密钥 (tk) 不能包含空白字符！");
        }
        if (cleanRemark.length() > 500) {
            throw new IllegalArgumentException("备注说明长度不能超过 500 个字符！");
        }

        int effectiveEnabled = (!tk.isEmpty() && !Boolean.FALSE.equals(enabled)) ? 1 : 0;
        Date now = new Date();

        SysMapConfig existing = findActiveConfig(PROVIDER_TIANDITU);
        if (existing == null) {
            SysMapConfig entity = new SysMapConfig();
            entity.setProvider(PROVIDER_TIANDITU);
            entity.setEnabled(effectiveEnabled);
            entity.setAmapKey(tk);
            entity.setAmapSecurityCode("");
            entity.setRemark(cleanRemark);
            entity.setUpdateBy(cleanOperator);
            entity.setUpdateTime(now);
            entity.setDelFlag("0");
            entity.setDelToken(0L);
            mapConfigMapper.insert(entity);
        } else {
            existing.setEnabled(effectiveEnabled);
            existing.setAmapKey(tk);
            existing.setAmapSecurityCode("");
            existing.setRemark(cleanRemark);
            existing.setUpdateBy(cleanOperator);
            existing.setUpdateTime(now);
            mapConfigMapper.updateById(existing);
        }

        invalidateTiandituTkCache();
        return getTiandituAdminConfig();
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> clearTiandituConfig(String operator) {
        SysMapConfig existing = findActiveConfig(PROVIDER_TIANDITU);
        if (existing != null && existing.getId() != null) {
            existing.setUpdateBy(trimToEmpty(operator));
            existing.setUpdateTime(new Date());
            mapConfigMapper.updateById(existing);
            mapConfigMapper.deleteById(existing.getId());
        }
        invalidateTiandituTkCache();
        return getTiandituAdminConfig();
    }

    public Map<String, Object> getGisHomeRuntimeConfig() {
        SysMapConfig row = findActiveConfig(PROVIDER_GIS_HOME);
        Map<String, Object> parsed = parseJsonMap(row != null ? row.getConfigJson() : null);
        return normalizeGisHomeConfig(parsed);
    }

    public Map<String, Object> getGisHomeAdminConfig() {
        SysMapConfig row = findActiveConfig(PROVIDER_GIS_HOME);
        Map<String, Object> parsed = parseJsonMap(row != null ? row.getConfigJson() : null);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", PROVIDER_GIS_HOME);
        out.put("customized", row != null);
        out.put("config", normalizeGisHomeConfig(parsed));
        out.put("remark", row != null ? trimToEmpty(row.getRemark()) : "");
        out.put("updateBy", row != null ? trimToEmpty(row.getUpdateBy()) : "");
        out.put("updateTime", row != null ? row.getUpdateTime() : null);
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveGisHomeConfig(
            Map<String, Object> configMap,
            String remark,
            String operator) {
        String cleanRemark = trimToEmpty(remark);
        String cleanOperator = trimToEmpty(operator);
        if (cleanRemark.length() > 500) {
            throw new IllegalArgumentException("备注说明长度不能超过 500 个字符！");
        }

        Map<String, Object> normalized = normalizeGisHomeConfig(configMap);
        String json;
        try {
            json = objectMapper.writeValueAsString(normalized);
        } catch (Exception ex) {
            throw new IllegalStateException("序列化 GIS 大屏配置失败", ex);
        }

        Date now = new Date();
        SysMapConfig existing = findActiveConfig(PROVIDER_GIS_HOME);
        if (existing == null) {
            SysMapConfig entity = new SysMapConfig();
            entity.setProvider(PROVIDER_GIS_HOME);
            entity.setEnabled(1);
            entity.setAmapKey("");
            entity.setAmapSecurityCode("");
            entity.setRemark(cleanRemark);
            entity.setConfigJson(json);
            entity.setUpdateBy(cleanOperator);
            entity.setUpdateTime(now);
            entity.setDelFlag("0");
            entity.setDelToken(0L);
            mapConfigMapper.insert(entity);
        } else {
            existing.setEnabled(1);
            existing.setAmapKey("");
            existing.setAmapSecurityCode("");
            existing.setRemark(cleanRemark);
            existing.setConfigJson(json);
            existing.setUpdateBy(cleanOperator);
            existing.setUpdateTime(now);
            mapConfigMapper.updateById(existing);
        }

        return getGisHomeAdminConfig();
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> resetGisHomeConfig(String operator) {
        SysMapConfig existing = findActiveConfig(PROVIDER_GIS_HOME);
        if (existing != null && existing.getId() != null) {
            existing.setUpdateBy(trimToEmpty(operator));
            existing.setUpdateTime(new Date());
            mapConfigMapper.updateById(existing);
            mapConfigMapper.deleteById(existing.getId());
        }
        return getGisHomeAdminConfig();
    }

    public Map<String, Object> normalizeGisHomeConfig(Map<String, Object> raw) {
        Map<String, Object> src = raw != null ? raw : Collections.<String, Object>emptyMap();

        String headerDisplayMode = normalizeEnum(
                src.get("headerDisplayMode"), ALLOWED_HEADER_DISPLAY_MODES, "BIG_SCREEN_ONLY");

        String screenTitle = trimToEmpty(src.get("screenTitle") != null ? String.valueOf(src.get("screenTitle")) : "");
        if (screenTitle.isEmpty()) {
            screenTitle = "全域综合能源数字孪生驾驶舱";
        } else if (screenTitle.length() > 64) {
            screenTitle = screenTitle.substring(0, 64);
        }

        String screenSubtitle;
        if (!src.containsKey("screenSubtitle") || src.get("screenSubtitle") == null) {
            screenSubtitle = "GIS · 8760 时序仿真 · 光储协同";
        } else {
            screenSubtitle = trimToEmpty(String.valueOf(src.get("screenSubtitle")));
            if (screenSubtitle.length() > 96) {
                screenSubtitle = screenSubtitle.substring(0, 96);
            }
        }

        boolean showLiveClock = parseBool(src.get("showLiveClock"), true);

        String defaultBasemap = normalizeEnum(
                src.get("defaultBasemap"), ALLOWED_BASEMAPS, "amap_darkblue");
        String defaultMetricMode = normalizeEnum(
                src.get("defaultMetricMode"), ALLOWED_METRIC_MODES, "MARKER");
        int defaultPitchDeg = clampInt(src.get("defaultPitchDeg"), 0, 75, 48);
        boolean autoFitProjects = parseBool(src.get("autoFitProjects"), true);
        double defaultCenterLng = clampDouble(src.get("defaultCenterLng"), -180.0, 180.0, 105.0);
        double defaultCenterLat = clampDouble(src.get("defaultCenterLat"), -85.0, 85.0, 36.2);
        double defaultDistanceKm = clampDouble(src.get("defaultDistanceKm"), 1.0, 10000.0, 4500.0);

        String defaultActiveProvince = src.get("defaultActiveProvince") != null
                ? trimToEmpty(String.valueOf(src.get("defaultActiveProvince")))
                : "";
        if (defaultActiveProvince.length() > 32) {
            defaultActiveProvince = defaultActiveProvince.substring(0, 32);
        }

        boolean defaultClusterEnabled = parseBool(src.get("defaultClusterEnabled"), true);
        boolean defaultLabelsVisible = parseBool(src.get("defaultLabelsVisible"), true);
        boolean defaultFlylinesVisible = parseBool(src.get("defaultFlylinesVisible"), true);
        boolean showProvinceBoundaries = parseBool(src.get("showProvinceBoundaries"), true);
        boolean showBuildings3D = parseBool(src.get("showBuildings3D"), true);
        boolean showTerrain3D = parseBool(src.get("showTerrain3D"), false);

        boolean showKpiBar = parseBool(src.get("showKpiBar"), true);
        List<String> enabledKpiCards = normalizeStringList(
                src.get("enabledKpiCards"), ALLOWED_KPI_CARDS, DEFAULT_KPI_CARDS, false);

        boolean showDimensionBar = parseBool(src.get("showDimensionBar"), true);
        List<String> enabledMetricModes = normalizeStringList(
                src.get("enabledMetricModes"), ALLOWED_METRIC_MODES, DEFAULT_METRIC_MODES, false);
        if (!enabledMetricModes.contains(defaultMetricMode)) {
            defaultMetricMode = enabledMetricModes.get(0);
        }

        boolean showProvincePanel = parseBool(src.get("showProvincePanel"), true);
        int provinceTopN = clampInt(src.get("provinceTopN"), 3, 10, 5);
        boolean showProjectDrawer = parseBool(src.get("showProjectDrawer"), true);
        boolean defaultDrawerCollapsed = parseBool(src.get("defaultDrawerCollapsed"), false);
        boolean showNavToolbar = parseBool(src.get("showNavToolbar"), true);
        boolean showCoordReadout = parseBool(src.get("showCoordReadout"), true);

        boolean popupShowStats = parseBool(src.get("popupShowStats"), true);
        boolean popupShowEnergy = parseBool(src.get("popupShowEnergy"), true);
        List<String> enabledQuickLinks = normalizeStringList(
                src.get("enabledQuickLinks"), ALLOWED_QUICK_LINKS, DEFAULT_QUICK_LINKS, true);

        int rawRefresh = clampInt(src.get("autoRefreshSeconds"), 0, 3600, 0);
        int autoRefreshSeconds = rawRefresh == 0 ? 0 : Math.max(15, rawRefresh);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("headerDisplayMode", headerDisplayMode);
        out.put("screenTitle", screenTitle);
        out.put("screenSubtitle", screenSubtitle);
        out.put("showLiveClock", showLiveClock);
        out.put("defaultBasemap", defaultBasemap);
        out.put("defaultMetricMode", defaultMetricMode);
        out.put("defaultPitchDeg", defaultPitchDeg);
        out.put("autoFitProjects", autoFitProjects);
        out.put("defaultCenterLng", round6(defaultCenterLng));
        out.put("defaultCenterLat", round6(defaultCenterLat));
        out.put("defaultDistanceKm", Math.round(defaultDistanceKm * 100.0) / 100.0);
        out.put("defaultActiveProvince", defaultActiveProvince);
        out.put("defaultClusterEnabled", defaultClusterEnabled);
        out.put("defaultLabelsVisible", defaultLabelsVisible);
        out.put("defaultFlylinesVisible", defaultFlylinesVisible);
        out.put("showProvinceBoundaries", showProvinceBoundaries);
        out.put("showBuildings3D", showBuildings3D);
        out.put("showTerrain3D", showTerrain3D);
        out.put("showKpiBar", showKpiBar);
        out.put("enabledKpiCards", enabledKpiCards);
        out.put("showDimensionBar", showDimensionBar);
        out.put("enabledMetricModes", enabledMetricModes);
        out.put("showProvincePanel", showProvincePanel);
        out.put("provinceTopN", provinceTopN);
        out.put("showProjectDrawer", showProjectDrawer);
        out.put("defaultDrawerCollapsed", defaultDrawerCollapsed);
        out.put("showNavToolbar", showNavToolbar);
        out.put("showCoordReadout", showCoordReadout);
        out.put("popupShowStats", popupShowStats);
        out.put("popupShowEnergy", popupShowEnergy);
        out.put("enabledQuickLinks", enabledQuickLinks);
        out.put("autoRefreshSeconds", autoRefreshSeconds);
        return out;
    }

    private Map<String, Object> parseJsonMap(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json, MAP_TYPE);
            return parsed != null ? parsed : Collections.<String, Object>emptyMap();
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }

    private String normalizeEnum(Object raw, Set<String> allowed, String fallback) {
        if (raw == null) {
            return fallback;
        }
        String s = String.valueOf(raw).trim();
        return allowed.contains(s) ? s : fallback;
    }

    private boolean parseBool(Object raw, boolean fallback) {
        if (raw == null) {
            return fallback;
        }
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        if (raw instanceof Number) {
            return ((Number) raw).intValue() != 0;
        }
        String s = String.valueOf(raw).trim();
        if ("false".equalsIgnoreCase(s) || "0".equals(s)) {
            return false;
        }
        if ("true".equalsIgnoreCase(s) || "1".equals(s)) {
            return true;
        }
        return fallback;
    }

    private int clampInt(Object raw, int min, int max, int fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            int val = (raw instanceof Number)
                    ? ((Number) raw).intValue()
                    : (int) Math.round(Double.parseDouble(String.valueOf(raw).trim()));
            return Math.max(min, Math.min(max, val));
        } catch (Exception ex) {
            return fallback;
        }
    }

    private double clampDouble(Object raw, double min, double max, double fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            double val = (raw instanceof Number)
                    ? ((Number) raw).doubleValue()
                    : Double.parseDouble(String.valueOf(raw).trim());
            if (!Double.isFinite(val)) {
                return fallback;
            }
            return Math.max(min, Math.min(max, val));
        } catch (Exception ex) {
            return fallback;
        }
    }

    private double round6(double v) {
        return Math.round(v * 1000000.0) / 1000000.0;
    }

    private List<String> normalizeStringList(
            Object raw,
            Set<String> allowed,
            List<String> defaults,
            boolean allowEmptyList) {
        if (!(raw instanceof List<?>)) {
            return new ArrayList<>(defaults);
        }
        List<?> list = (List<?>) raw;
        List<String> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Object item : list) {
            if (item == null) {
                continue;
            }
            String s = String.valueOf(item).trim();
            if (allowed.contains(s) && seen.add(s)) {
                out.add(s);
            }
        }
        if (out.isEmpty() && !allowEmptyList) {
            return new ArrayList<>(defaults);
        }
        return out;
    }

    private SysMapConfig findActiveConfig(String provider) {
        return mapConfigMapper.selectOne(
                new LambdaQueryWrapper<SysMapConfig>()
                        .eq(SysMapConfig::getProvider, provider)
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
