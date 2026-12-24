package com.ruoyi.loadsim.pvestimate.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.pvestimate.dto.MatchedWeatherGridDto;
import com.ruoyi.loadsim.pvestimate.dto.PvEstimateRequest;
import com.ruoyi.loadsim.pvestimate.dto.PvEstimateResponse;
import com.ruoyi.loadsim.pvestimate.exception.PvEstimateException;
import com.ruoyi.loadsim.pvestimate.service.PvEstimateLinkageService;
import com.ruoyi.loadsim.pvestimate.service.PvEstimateService;
import com.ruoyi.loadsim.pvestimate.service.WeatherGridMatcherService;
import com.ruoyi.security.PermissionService;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;

/**
 * 光伏发电量测算 REST 控制器
 */
@RestController
@RequestMapping("/api/pv")
public class PvEstimateController {

    private final PvEstimateService pvEstimateService;
    private final WeatherGridMatcherService weatherGridMatcherService;
    private final PermissionService permissionService;
    private final PvEstimateLinkageService linkageService;
    private final ProjectAccessService projectAccessService;

    public PvEstimateController(
            PvEstimateService pvEstimateService,
            WeatherGridMatcherService weatherGridMatcherService,
            PermissionService permissionService,
            PvEstimateLinkageService linkageService,
            ProjectAccessService projectAccessService) {
        this.pvEstimateService = pvEstimateService;
        this.weatherGridMatcherService = weatherGridMatcherService;
        this.permissionService = permissionService;
        this.linkageService = linkageService;
        this.projectAccessService = projectAccessService;
    }

    /**
     * 基于 WGS-84 坐标与电站参数执行 8760 小时光伏发电量测算
     */
    @PostMapping("/estimate")
    @PreAuthorize("@ss.hasPermi('loadsim:pvestimate:view') or @ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:rooftop:view')")
    @Log(title = "光伏发电量测算", businessType = BusinessType.EXECUTE)
    public AjaxResult estimate(@Valid @RequestBody PvEstimateRequest request) {
        if (request != null && request.getProjectId() != null) {
            projectAccessService.checkLeafProjectExecutable(request.getProjectId());
        }
        if (request != null && Boolean.TRUE.equals(request.getBypassCache())
                && !permissionService.hasPermi("loadsim:pvstorage:exec")
                && !permissionService.hasPermi("loadsim:rooftop:edit")) {
            throw new AccessDeniedException("当前账号仅拥有只读权限，禁止使用 bypassCache 强制绕过缓存重算外部气象任务！");
        }
        PvEstimateResponse response = pvEstimateService.estimate(request);
        return AjaxResult.success("光伏发电量测算完成", response);
    }

    /**
     * 读取指定项目已保存的光伏发电量测算参数与结果
     */
    @GetMapping("/estimate/saved")
    @PreAuthorize("@ss.hasPermi('loadsim:pvestimate:view') or @ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:rooftop:view')")
    public AjaxResult getSaved(@RequestParam(value = "projectId", required = false) Long projectId) {
        Long targetPid = projectAccessService.resolveTargetLeafProjectId(projectId);
        projectAccessService.checkProjectReadable(targetPid);
        return AjaxResult.success(linkageService.getSaved(targetPid));
    }

    /**
     * 保存指定项目的光伏发电量测算参数与结果（可选同步至光伏基准出力库与光储测算）
     */
    @PostMapping("/estimate/save")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:exec') or @ss.hasPermi('loadsim:pvdata:edit') or @ss.hasPermi('loadsim:rooftop:edit')")
    @Log(title = "光伏发电量测算方案保存", businessType = BusinessType.UPDATE)
    public AjaxResult save(@RequestBody Map<String, Object> body) {
        return handleSaveOrSync(body, false, "光伏发电量测算方案已保存");
    }

    /**
     * 保存测算方案并将 8760h 光伏出力曲线一键同步至当前项目光伏基准出力库（PV_BASELINE）及光储测算
     */
    @PostMapping("/estimate/sync-baseline")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:exec') or @ss.hasPermi('loadsim:pvdata:edit') or @ss.hasPermi('loadsim:rooftop:edit')")
    @Log(title = "光伏发电量测算同步至基准库", businessType = BusinessType.UPDATE)
    public AjaxResult syncBaseline(@RequestBody Map<String, Object> body) {
        return handleSaveOrSync(body, true, "已保存并同步 8760h 光伏出力曲线至当前项目光伏基准库");
    }

    @SuppressWarnings("unchecked")
    private AjaxResult handleSaveOrSync(Map<String, Object> body, boolean forceSyncBaseline, String successMsg) {
        Long rawPid = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        Long projectId = projectAccessService.resolveTargetLeafProjectId(rawPid);
        projectAccessService.checkLeafProjectExecutable(projectId);

        Map<String, Object> config = (body != null && body.get("config") instanceof Map)
                ? (Map<String, Object>) body.get("config")
                : null;
        Map<String, Object> result = (body != null && body.get("result") instanceof Map)
                ? (Map<String, Object>) body.get("result")
                : null;

        boolean syncToBaseline = forceSyncBaseline || (body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("syncToBaseline", "false"))));
        String datasetName = body != null && body.get("datasetName") != null ? String.valueOf(body.get("datasetName")) : null;
        boolean setAsDefault = body == null || body.get("setAsDefault") == null || Boolean.parseBoolean(String.valueOf(body.get("setAsDefault")));
        boolean syncToPvStorage = body == null || body.get("syncToPvStorage") == null || Boolean.parseBoolean(String.valueOf(body.get("syncToPvStorage")));
        boolean syncInstalledCap = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("syncInstalledCap", "false")));

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "admin";

        Map<String, Object> data = linkageService.saveEstimate(
                projectId,
                config,
                result,
                syncToBaseline,
                datasetName,
                setAsDefault,
                syncToPvStorage,
                syncInstalledCap,
                username);
        return AjaxResult.success(successMsg, data);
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
