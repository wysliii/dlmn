package com.ruoyi.system.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.system.service.SysMapConfigService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 运维管理 - 地图配置控制器
 */
@RestController
@RequestMapping("/api/ops/map")
public class SysMapConfigController {

    private final SysMapConfigService mapConfigService;

    public SysMapConfigController(SysMapConfigService mapConfigService) {
        this.mapConfigService = mapConfigService;
    }

    @GetMapping("/runtime-config")
    @PreAuthorize("isAuthenticated()")
    public AjaxResult getRuntimeConfig() {
        return AjaxResult.success(mapConfigService.getRuntimeConfig());
    }

    @GetMapping("/config")
    @PreAuthorize("@ss.hasPermi('ops:map:view')")
    public AjaxResult getAdminConfig() {
        return AjaxResult.success(mapConfigService.getAdminConfig());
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
