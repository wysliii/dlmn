package com.ruoyi.loadsim.pvestimate.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.pvestimate.dto.MatchedWeatherGridDto;
import com.ruoyi.loadsim.pvestimate.dto.PvEstimateRequest;
import com.ruoyi.loadsim.pvestimate.dto.PvEstimateResponse;
import com.ruoyi.loadsim.pvestimate.exception.PvEstimateException;
import com.ruoyi.loadsim.pvestimate.service.PvEstimateService;
import com.ruoyi.loadsim.pvestimate.service.WeatherGridMatcherService;
import com.ruoyi.security.PermissionService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;
import java.util.List;

/**
 * 光伏发电量测算 REST 控制器
 */
@RestController
@RequestMapping("/api/pv")
public class PvEstimateController {

    private final PvEstimateService pvEstimateService;
    private final WeatherGridMatcherService weatherGridMatcherService;
    private final PermissionService permissionService;

    public PvEstimateController(
            PvEstimateService pvEstimateService,
            WeatherGridMatcherService weatherGridMatcherService,
            PermissionService permissionService) {
        this.pvEstimateService = pvEstimateService;
        this.weatherGridMatcherService = weatherGridMatcherService;
        this.permissionService = permissionService;
    }

    /**
     * 基于 WGS-84 坐标与电站参数执行 8760 小时光伏发电量测算
     */
    @PostMapping("/estimate")
    @PreAuthorize("@ss.hasPermi('loadsim:pvestimate:view') or @ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:rooftop:view')")
    @Log(title = "光伏发电量测算", businessType = BusinessType.EXECUTE)
    public AjaxResult estimate(@Valid @RequestBody PvEstimateRequest request) {
        if (request != null && Boolean.TRUE.equals(request.getBypassCache())
                && !permissionService.hasPermi("loadsim:pvstorage:exec")
                && !permissionService.hasPermi("loadsim:rooftop:edit")) {
            throw new AccessDeniedException("当前账号仅拥有只读权限，禁止使用 bypassCache 强制绕过缓存重算外部气象任务！");
        }
        PvEstimateResponse response = pvEstimateService.estimate(request);
        return AjaxResult.success("光伏发电量测算完成", response);
    }

    /**
     * 根据 WGS-84 经纬度预览匹配距离最近的本地气象网格
     */
    @GetMapping("/weather-grids/nearest")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:rooftop:view') or @ss.hasPermi('loadsim:pvestimate:view')")
    public AjaxResult nearestWeatherGrid(
            @RequestParam("lat") Double lat,
            @RequestParam("lon") Double lon) {
        if (lat == null || lat < -90.0 || lat > 90.0) {
            throw new PvEstimateException(400, "纬度 lat 必须在 [-90, 90] 范围内");
        }
        if (lon == null || lon < -180.0 || lon > 180.0) {
            throw new PvEstimateException(400, "经度 lon 必须在 [-180, 180] 范围内");
        }
        MatchedWeatherGridDto dto = weatherGridMatcherService.matchNearest(lat, lon).toDto();
        return AjaxResult.success("匹配最近气象网格成功", dto);
    }

    /**
     * 列出所有就绪的本地气象网格索引
     */
    @GetMapping("/weather-grids")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:rooftop:view') or @ss.hasPermi('loadsim:pvestimate:view')")
    public AjaxResult listReadyWeatherGrids() {
        List<MatchedWeatherGridDto> grids = weatherGridMatcherService.listReadyGrids();
        return AjaxResult.success(grids);
    }
}
