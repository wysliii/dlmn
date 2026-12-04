package com.ruoyi.loadsim.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.loadsim.service.HomeOverviewService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 全域 GIS 地图首页业务总览接口
 */
@RestController
@RequestMapping("/api/loadsim/home")
public class HomeOverviewController {

    private final HomeOverviewService homeOverviewService;

    public HomeOverviewController(HomeOverviewService homeOverviewService) {
        this.homeOverviewService = homeOverviewService;
    }

    @GetMapping("/overview")
    @PreAuthorize("@ss.hasPermi('loadsim:home:view') or @ss.hasPermi('loadsim:project:list')")
    public AjaxResult getHomeOverview() {
        return AjaxResult.success(homeOverviewService.getHomeOverview());
    }
}
