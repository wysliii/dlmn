package com.ruoyi.system.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.system.domain.SysWeatherParam;
import com.ruoyi.system.service.SysWeatherParamService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

/**
 * 运维管理 - GB 50736-2012 室外气象参数库控制器
 */
@RestController
@RequestMapping("/api/ops/weather-param")
public class SysWeatherParamController {

    private final SysWeatherParamService weatherParamService;

    public SysWeatherParamController(SysWeatherParamService weatherParamService) {
        this.weatherParamService = weatherParamService;
    }

    /**
     * 业务运行时读取启用中的全部城市气象参数（供热负荷计算器及后续供暖/空调模块调用）
     */
    @GetMapping("/active")
    @PreAuthorize("isAuthenticated()")
    public AjaxResult listActive() {
        return AjaxResult.success(weatherParamService.listActiveCityParams());
    }

    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermi('ops:weather:view')")
    public AjaxResult list(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "leagueCity", required = false) String leagueCity,
            @RequestParam(value = "status", required = false) String status) {
        return AjaxResult.success(weatherParamService.listAll(keyword, leagueCity, status));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@ss.hasPermi('ops:weather:view')")
    public AjaxResult getDetail(@PathVariable("id") Long id) {
        return AjaxResult.success(weatherParamService.getById(id));
    }

    @PostMapping
    @PreAuthorize("@ss.hasPermi('ops:weather:edit')")
    @Log(title = "气象参数管理", businessType = BusinessType.INSERT)
    public AjaxResult create(@RequestBody SysWeatherParam body) {
        return AjaxResult.success("城市气象参数新增成功", weatherParamService.create(body, currentUsername()));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@ss.hasPermi('ops:weather:edit')")
    @Log(title = "气象参数管理", businessType = BusinessType.UPDATE)
    public AjaxResult update(@PathVariable("id") Long id, @RequestBody SysWeatherParam body) {
        return AjaxResult.success("城市气象参数保存成功，计算器已实时生效", weatherParamService.update(id, body, currentUsername()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@ss.hasPermi('ops:weather:remove')")
    @Log(title = "气象参数管理", businessType = BusinessType.DELETE)
    public AjaxResult remove(@PathVariable("id") Long id) {
        weatherParamService.delete(id);
        return AjaxResult.success("气象参数条目已删除");
    }

    @PostMapping("/reset-defaults")
    @PreAuthorize("@ss.hasPermi('ops:weather:edit')")
    @Log(title = "恢复GB50736默认气象参数", businessType = BusinessType.UPDATE)
    public AjaxResult resetDefaults() {
        return AjaxResult.success("已恢复 GB 50736-2012 内蒙古 14 城规范标准参数",
                weatherParamService.resetBuiltinDefaults(currentUsername()));
    }

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getName() != null ? auth.getName() : "admin";
    }
}
