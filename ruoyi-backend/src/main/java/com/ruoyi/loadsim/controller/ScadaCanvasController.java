package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 组态画布中心项目级持久化控制器
 */
@RestController
@RequestMapping("/api/loadsim/scada")
public class ScadaCanvasController {

    private static final String MODULE_KEY = "SCADA_CANVAS";

    private final LoadProjectModuleConfigService moduleConfigService;

    public ScadaCanvasController(LoadProjectModuleConfigService moduleConfigService) {
        this.moduleConfigService = moduleConfigService;
    }

    @GetMapping("/saved")
    @PreAuthorize("@ss.hasPermi('loadsim:scada:view')")
    public AjaxResult getSaved(@RequestParam(value = "projectId", defaultValue = "1") Long projectId) {
        return AjaxResult.success(moduleConfigService.getSavedPayload(projectId, MODULE_KEY));
    }

    @PostMapping("/save")
    @PreAuthorize("@ss.hasPermi('loadsim:scada:view')")
    @Log(title = "组态画布中心", businessType = BusinessType.UPDATE)
    public AjaxResult save(@RequestBody Map<String, Object> body) {
        Long projectId = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : 1L;
        Object config = body != null ? body.get("config") : null;
        Object result = body != null ? body.get("result") : null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "admin";
        moduleConfigService.savePayload(projectId, MODULE_KEY, config, result, username);
        return AjaxResult.success("组态画布方案已保存");
    }
}
