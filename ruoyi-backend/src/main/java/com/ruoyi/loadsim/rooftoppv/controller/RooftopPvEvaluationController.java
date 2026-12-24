package com.ruoyi.loadsim.rooftoppv.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.rooftoppv.domain.BuildingConsumptionType;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalResponse;
import com.ruoyi.loadsim.rooftoppv.service.LoadConsumptionCalculator;
import com.ruoyi.loadsim.rooftoppv.service.RooftopPvCapacityEvaluatorService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 混凝土屋面光伏容量简要评估 REST 控制器
 */
@RestController
@RequestMapping("/api/pv/rooftop-capacity")
public class RooftopPvEvaluationController {

    private static final String MODULE_KEY = "ROOFTOP_PV";

    private final RooftopPvCapacityEvaluatorService evaluatorService;
    private final LoadConsumptionCalculator loadConsumptionCalculator;
    private final LoadProjectModuleConfigService moduleConfigService;
    private final ProjectAccessService projectAccessService;

    public RooftopPvEvaluationController(
            RooftopPvCapacityEvaluatorService evaluatorService,
            LoadConsumptionCalculator loadConsumptionCalculator,
            LoadProjectModuleConfigService moduleConfigService,
            ProjectAccessService projectAccessService) {
        this.evaluatorService = evaluatorService;
        this.loadConsumptionCalculator = loadConsumptionCalculator;
        this.moduleConfigService = moduleConfigService;
        this.projectAccessService = projectAccessService;
    }

    /**
     * 执行混凝土屋面 6 步光伏容量评估，返回装机结果、公式推导与 CAD 图纸坐标参数
     */
    @PostMapping("/evaluate")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:rooftop:view')")
    @Log(title = "屋面光伏评估", businessType = BusinessType.EXECUTE)
    public AjaxResult evaluate(@Valid @RequestBody(required = false) RooftopPvEvalRequest request) {
        if (request != null && request.getProjectId() != null) {
            projectAccessService.checkLeafProjectExecutable(request.getProjectId());
        }
        RooftopPvEvalResponse response = evaluatorService.evaluate(request);
        return AjaxResult.success("屋面光伏容量评估完成", response);
    }

    /**
     * 获取屋面光伏评估默认参数与建筑消纳类型枚举说明
     */
    @GetMapping("/defaults")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:rooftop:view')")
    public AjaxResult defaults() {
        RooftopPvEvalRequest def = new RooftopPvEvalRequest();
        RooftopPvEvalResponse baseline = evaluatorService.evaluate(def);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("defaultRequest", def);
        data.put("baselineResult", baseline);
        return AjaxResult.success(data);
    }

    /**
     * 预览指定项目 8760 负荷曲线在「机关/医院（工作日9~16点）」与「学校（含寒暑假9~16点）」两种口径下的平均负荷上限
     */
    @GetMapping("/load-preview")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:rooftop:view')")
    public AjaxResult loadPreview(
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam(value = "simYear", defaultValue = "2026") Integer simYear,
            @RequestParam(value = "simTaskId", required = false) Long simTaskId,
            @RequestParam(value = "hourlySeriesSource", defaultValue = "EXISTING_SERVICE") String hourlySeriesSource,
            @RequestParam(value = "loadScaleFactor", defaultValue = "1.0") Double loadScaleFactor,
            @RequestParam(value = "includeHeatPumpLoad", defaultValue = "false") Boolean includeHeatPumpLoad,
            @RequestParam(value = "includeOtherLoad", defaultValue = "false") Boolean includeOtherLoad,
            @RequestParam(value = "windowStartHour", defaultValue = "9") Integer windowStartHour,
            @RequestParam(value = "windowEndHour", defaultValue = "15") Integer windowEndHour) {

        Long targetPid = projectAccessService.resolveTargetLeafProjectId(projectId);
        projectAccessService.checkProjectReadable(targetPid);

        RooftopPvEvalRequest govReq = buildPreviewReq(targetPid, simYear, simTaskId, hourlySeriesSource, loadScaleFactor,
                includeHeatPumpLoad, includeOtherLoad, windowStartHour, windowEndHour, BuildingConsumptionType.GOV_HOSPITAL);
        RooftopPvEvalRequest schoolReq = buildPreviewReq(targetPid, simYear, simTaskId, hourlySeriesSource, loadScaleFactor,
                includeHeatPumpLoad, includeOtherLoad, windowStartHour, windowEndHour, BuildingConsumptionType.SCHOOL_WITH_VACATION);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("govHospital", loadConsumptionCalculator.calculateLimitFromRequest(govReq).getStats());
        data.put("schoolWithVacation", loadConsumptionCalculator.calculateLimitFromRequest(schoolReq).getStats());
        return AjaxResult.success(data);
    }

    /**
     * 读取指定项目已保存的混凝土屋面光伏评估配置与结果
     */
    @GetMapping("/saved")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:rooftop:view')")
    public AjaxResult getSaved(@RequestParam(value = "projectId", required = false) Long projectId) {
        Long targetPid = projectAccessService.resolveTargetLeafProjectId(projectId);
        projectAccessService.checkProjectReadable(targetPid);
        return AjaxResult.success(moduleConfigService.getSavedPayload(targetPid, MODULE_KEY));
    }

    /**
     * 保存指定项目的混凝土屋面光伏评估配置与最近评估结果
     */
    @PostMapping("/save")
    @PreAuthorize("@ss.hasPermi('loadsim:rooftop:edit') or @ss.hasPermi('loadsim:pvstorage:exec')")
    @Log(title = "屋面光伏评估", businessType = BusinessType.UPDATE)
    public AjaxResult save(@RequestBody Map<String, Object> body) {
        Long rawPid = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        Long projectId = projectAccessService.resolveTargetLeafProjectId(rawPid);
        projectAccessService.checkLeafProjectExecutable(projectId);
        Object config = body != null ? body.get("config") : null;
        Object result = body != null ? body.get("result") : null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "admin";
        moduleConfigService.savePayload(projectId, MODULE_KEY, config, result, username);
        moduleConfigService.markModulesStale(
                projectId,
                java.util.Collections.singletonList("PV_STORAGE"),
                "混凝土屋面光伏评估容量已更新，建议重新校核光储方案");
        return AjaxResult.success("混凝土屋面光伏评估方案已保存");
    }

    private RooftopPvEvalRequest buildPreviewReq(
            Long projectId, Integer simYear, Long simTaskId, String source, Double scale,
            Boolean includeHeatPumpLoad, Boolean includeOtherLoad,
            Integer startH, Integer endH, BuildingConsumptionType type) {
        RooftopPvEvalRequest r = new RooftopPvEvalRequest();
        r.setProjectId(projectId);
        r.setSimYear(simYear);
        r.setSimTaskId(simTaskId);
        r.setBuildingConsumptionType(type);
        r.setLoadDataMode(RooftopPvEvalRequest.LoadDataMode.SERIES_8760);
        r.setHourlySeriesSource(source);
        r.setLoadScaleFactor(java.math.BigDecimal.valueOf(scale != null ? scale : 1.0));
        r.setIncludeHeatPumpLoad(Boolean.TRUE.equals(includeHeatPumpLoad));
        r.setIncludeOtherLoad(Boolean.TRUE.equals(includeOtherLoad));
        r.setWindowStartHour(startH);
        r.setWindowEndHour(endH);
        return r;
    }
}
