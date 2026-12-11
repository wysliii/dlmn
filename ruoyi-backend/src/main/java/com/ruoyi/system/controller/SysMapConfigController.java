package com.ruoyi.system.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.security.PermissionService;
import com.ruoyi.system.service.SysMapConfigService;
import com.ruoyi.system.service.TiandituTileProxyService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 运维管理 - 地图配置控制器
 */
@RestController
@RequestMapping("/api/ops/map")
public class SysMapConfigController {

    private final SysMapConfigService mapConfigService;
    private final TiandituTileProxyService tileProxyService;
    private final PermissionService permissionService;

    public SysMapConfigController(
            SysMapConfigService mapConfigService,
            TiandituTileProxyService tileProxyService,
            PermissionService permissionService) {
        this.mapConfigService = mapConfigService;
        this.tileProxyService = tileProxyService;
        this.permissionService = permissionService;
    }

    @GetMapping("/runtime-config")
    @PreAuthorize("isAuthenticated()")
    public AjaxResult getRuntimeConfig() {
        boolean canUseMapSdk = permissionService.hasPermi("loadsim:home:view")
                || permissionService.hasPermi("loadsim:project:list")
                || permissionService.hasPermi("loadsim:rooftop:view")
                || permissionService.hasPermi("loadsim:pvestimate:view")
                || permissionService.hasPermi("loadsim:streetlight:view")
                || permissionService.hasPermi("ops:map:view")
                || permissionService.hasPermi("ops:map:edit");
        return AjaxResult.success(mapConfigService.getRuntimeConfig(canUseMapSdk));
    }

    @GetMapping("/config")
    @PreAuthorize("@ss.hasPermi('ops:map:view')")
    public AjaxResult getAdminConfig() {
        boolean includeSecrets = permissionService.hasPermi("ops:map:edit");
        return AjaxResult.success(mapConfigService.getAdminConfig(includeSecrets));
    }

    @PutMapping("/config")
    @PreAuthorize("@ss.hasPermi('ops:map:edit')")
    @Log(
            title = "地图管理",
            businessType = BusinessType.UPDATE,
            excludeParamNames = {"amapKey", "amapSecurityCode"},
            isSaveResponseData = false
    )
    public AjaxResult saveConfig(@RequestBody Map<String, Object> body) {
        String amapKey = body != null && body.get("amapKey") != null ? String.valueOf(body.get("amapKey")) : "";
        String amapSecurityCode = body != null && body.get("amapSecurityCode") != null
                ? String.valueOf(body.get("amapSecurityCode"))
                : "";
        Boolean enabled = parseEnabled(body != null ? body.get("enabled") : null);
        String remark = body != null && body.get("remark") != null ? String.valueOf(body.get("remark")) : "";

        Map<String, Object> data = mapConfigService.saveAmapConfig(
                amapKey,
                amapSecurityCode,
                enabled,
                remark,
                currentUsername()
        );
        boolean configured = Boolean.TRUE.equals(data.get("configured"));
        boolean hasKey = Boolean.TRUE.equals(data.get("hasKey"));
        String msg;
        if (configured) {
            msg = "高德地图配置保存成功，前端已启用高德在线地图！";
        } else if (hasKey) {
            msg = "高德地图配置已保存（当前处于停用状态，前端不显示高德地图）！";
        } else {
            msg = "未配置高德地图 Key，前端将隐藏高德地图模块！";
        }
        return AjaxResult.success(msg, data);
    }

    @DeleteMapping("/config")
    @PreAuthorize("@ss.hasPermi('ops:map:edit')")
    @Log(title = "地图管理", businessType = BusinessType.CLEAN, isSaveResponseData = false)
    public AjaxResult clearConfig() {
        Map<String, Object> data = mapConfigService.clearAmapConfig(currentUsername());
        return AjaxResult.success("已清空高德地图配置，前端将不再显示高德地图！", data);
    }

    @GetMapping("/tianditu")
    @PreAuthorize("@ss.hasPermi('ops:map:view')")
    public AjaxResult getTiandituConfig() {
        boolean includeSecrets = permissionService.hasPermi("ops:map:edit");
        return AjaxResult.success(mapConfigService.getTiandituAdminConfig(includeSecrets));
    }

    @PutMapping("/tianditu")
    @PreAuthorize("@ss.hasPermi('ops:map:edit')")
    @Log(
            title = "地图管理",
            businessType = BusinessType.UPDATE,
            excludeParamNames = {"tiandituTk", "tk"},
            isSaveResponseData = false
    )
    public AjaxResult saveTiandituConfig(@RequestBody Map<String, Object> body) {
        String rawTk = "";
        if (body != null) {
            if (body.get("tiandituTk") != null) {
                rawTk = String.valueOf(body.get("tiandituTk"));
            } else if (body.get("tk") != null) {
                rawTk = String.valueOf(body.get("tk"));
            }
        }
        Boolean enabled = parseEnabled(body != null ? body.get("enabled") : null);
        String remark = body != null && body.get("remark") != null ? String.valueOf(body.get("remark")) : "";

        Map<String, Object> data = mapConfigService.saveTiandituConfig(
                rawTk,
                enabled,
                remark,
                currentUsername()
        );
        boolean configured = Boolean.TRUE.equals(data.get("configured"));
        boolean hasKey = Boolean.TRUE.equals(data.get("hasKey"));
        String msg;
        if (configured) {
            msg = "天地图配置保存成功，GIS 首页将使用天地图在线瓦片！";
        } else if (hasKey) {
            msg = "天地图配置已保存（当前处于停用状态，GIS 首页将使用离线经纬底图）！";
        } else {
            msg = "未配置天地图密钥，GIS 首页将自动降级为离线经纬底图！";
        }
        return AjaxResult.success(msg, data);
    }

    @DeleteMapping("/tianditu")
    @PreAuthorize("@ss.hasPermi('ops:map:edit')")
    @Log(title = "地图管理", businessType = BusinessType.CLEAN, isSaveResponseData = false)
    public AjaxResult clearTiandituConfig() {
        Map<String, Object> data = mapConfigService.clearTiandituConfig(currentUsername());
        return AjaxResult.success("已清空天地图配置，GIS 首页将使用离线经纬底图！", data);
    }

    @GetMapping("/tiles/tdt/{layer}/{z}/{x}/{y}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<byte[]> proxyTiandituTile(
            @PathVariable String layer,
            @PathVariable int z,
            @PathVariable int x,
            @PathVariable int y) {
        TiandituTileProxyService.TileResult result;
        try {
            result = tileProxyService.fetchTile(layer, z, x, y);
        } catch (IllegalArgumentException ex) {
            byte[] errJson = ("{\"code\":400,\"msg\":\"" + escapeJson(ex.getMessage()) + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
            return ResponseEntity.badRequest()
                    .contentType(MediaType.APPLICATION_JSON_UTF8)
                    .body(errJson);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Tile-Cache", result.getCacheStatus());
        if (result.getStatus() == 200 && result.getBody() != null) {
            headers.setCacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePublic().getHeaderValue());
            MediaType mediaType;
            try {
                mediaType = MediaType.parseMediaType(result.getContentType());
            } catch (Exception ex) {
                mediaType = MediaType.IMAGE_JPEG;
            }
            return ResponseEntity.ok()
                    .headers(headers)
                    .contentType(mediaType)
                    .body(result.getBody());
        }

        int code = result.getStatus() > 0 ? result.getStatus() : 502;
        byte[] errJson = ("{\"code\":" + code + ",\"msg\":\"" + escapeJson(result.getErrorMessage()) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.status(code)
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON_UTF8)
                .body(errJson);
    }

    @PostMapping("/tianditu/test")
    @PreAuthorize("@ss.hasPermi('ops:map:view')")
    @Log(
            title = "地图管理",
            businessType = BusinessType.OTHER,
            excludeParamNames = {"tiandituTk", "tk"},
            isSaveResponseData = false
    )
    public AjaxResult testTiandituConnectivity(@RequestBody(required = false) Map<String, Object> body) {
        String rawTk = "";
        if (body != null) {
            if (body.get("tiandituTk") != null) {
                rawTk = String.valueOf(body.get("tiandituTk"));
            } else if (body.get("tk") != null) {
                rawTk = String.valueOf(body.get("tk"));
            }
        }
        return AjaxResult.success(tileProxyService.testConnectivity(rawTk));
    }

    @GetMapping("/tianditu/cache-stats")
    @PreAuthorize("@ss.hasPermi('ops:map:view')")
    public AjaxResult getTiandituCacheStats() {
        return AjaxResult.success(tileProxyService.getCacheStats());
    }

    @DeleteMapping("/tianditu/cache")
    @PreAuthorize("@ss.hasPermi('ops:map:edit')")
    @Log(title = "地图管理", businessType = BusinessType.CLEAN, isSaveResponseData = false)
    public AjaxResult clearTiandituCache() {
        return AjaxResult.success("已清空天地图代理缓存！", tileProxyService.clearCache());
    }

    @GetMapping("/gis-home")
    @PreAuthorize("@ss.hasPermi('ops:map:view')")
    public AjaxResult getGisHomeConfig() {
        return AjaxResult.success(mapConfigService.getGisHomeAdminConfig());
    }

    @PutMapping("/gis-home")
    @PreAuthorize("@ss.hasPermi('ops:map:edit')")
    @Log(title = "地图管理", businessType = BusinessType.UPDATE, isSaveResponseData = false)
    @SuppressWarnings("unchecked")
    public AjaxResult saveGisHomeConfig(@RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> configMap;
        String remark = "";
        if (body != null && body.get("config") instanceof Map) {
            configMap = (Map<String, Object>) body.get("config");
            remark = body.get("remark") != null ? String.valueOf(body.get("remark")) : "";
        } else {
            configMap = body != null ? new java.util.LinkedHashMap<>(body) : java.util.Collections.<String, Object>emptyMap();
            if (configMap.containsKey("remark") && configMap.get("remark") != null) {
                remark = String.valueOf(configMap.remove("remark"));
            }
        }
        Map<String, Object> data = mapConfigService.saveGisHomeConfig(configMap, remark, currentUsername());
        return AjaxResult.success("全域 GIS 大屏配置保存成功，已全局实时生效！", data);
    }

    @DeleteMapping("/gis-home")
    @PreAuthorize("@ss.hasPermi('ops:map:edit')")
    @Log(title = "地图管理", businessType = BusinessType.CLEAN, isSaveResponseData = false)
    public AjaxResult resetGisHomeConfig() {
        Map<String, Object> data = mapConfigService.resetGisHomeConfig(currentUsername());
        return AjaxResult.success("已恢复全域 GIS 大屏默认配置！", data);
    }

    private String escapeJson(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", " ")
                .replace("\n", " ");
    }

    private Boolean parseEnabled(Object raw) {
        if (raw == null) {
            return Boolean.TRUE;
        }
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        if (raw instanceof Number) {
            return ((Number) raw).intValue() != 0;
        }
        String s = String.valueOf(raw).trim();
        if ("false".equalsIgnoreCase(s) || "0".equals(s)) {
            return Boolean.FALSE;
        }
        return Boolean.TRUE;
    }

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getName() != null ? auth.getName() : "admin";
    }
}
