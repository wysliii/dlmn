package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.core.api.dto.TimeSeriesValidationResult;
import com.ruoyi.loadsim.domain.EnergyCalibrationSummaryDto;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadSimTask;
import com.ruoyi.loadsim.domain.SimulationRequestDto;
import com.ruoyi.loadsim.domain.SimulationValidationRequestDto;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadSimulationService;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import com.ruoyi.loadsim.domain.LoadSimulated8760;

import java.net.URLEncoder;

/**
 * 8760 小时全年负荷时序模拟控制器（按项目 projectId 区分）
 */
@RestController
@RequestMapping("/api/loadsim/simulate")
public class LoadSimulationController {

    private final LoadSimulationService simulationService;
    private final LoadProjectService projectService;
    private final ProjectAccessService projectAccessService;

    public LoadSimulationController(
            LoadSimulationService simulationService,
            LoadProjectService projectService,
            ProjectAccessService projectAccessService) {
        this.simulationService = simulationService;
        this.projectService = projectService;
        this.projectAccessService = projectAccessService;
    }

    @PostMapping("/generate8760")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:exec')")
    @Log(title = "8760时序模拟", businessType = BusinessType.EXECUTE)
    public AjaxResult generate8760(@RequestBody(required = false) SimulationRequestDto request) {
        if (request == null) {
            request = new SimulationRequestDto();
        }
        Long pid = projectAccessService.resolveTargetLeafProjectId(request.getProjectId());
        projectAccessService.checkLeafProjectExecutable(pid);
        request.setProjectId(pid);
        Map<String, Object> generated = simulationService.generate8760SimulationWithSummary(request);
        LoadSimTask task = (LoadSimTask) generated.get("task");
        AjaxResult res = AjaxResult.success("已为当前项目成功生成 " + task.getSimYear() + " 年 " + task.getTotalHours() + " 小时负荷数据！", task);
        Object summary = generated.get("calibrationSummary");
        if (summary != null) {
            res.put("calibrationSummary", summary);
        }
        return res;
    }

    /**
     * 获取当前项目的电量校准配置（分月 + 典型日）、最近一次校准摘要、收资表月度电量账单与工作日历预检信息
     */
    @GetMapping("/calibration-config")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:list') or @ss.hasPermi('loadsim:sim:exec')")
    public AjaxResult getCalibrationConfig(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Integer simYear) {
        Long pid = resolveSimulationReadProjectId(projectId, null);
        return AjaxResult.success(simulationService.getCalibrationConfig(pid, simYear));
    }

    /**
     * 保存当前项目的月度/基荷保留电量校准配置
     */
    @PostMapping("/calibration-config")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:exec')")
    @Log(title = "8760电量校准配置", businessType = BusinessType.UPDATE)
    public AjaxResult saveCalibrationConfig(@RequestBody(required = false) Map<String, Object> body) {
        Long rawPid = resolveLongParam(null, body, "projectId");
        Long pid = projectAccessService.resolveTargetLeafProjectId(rawPid);
        projectAccessService.checkLeafProjectExecutable(pid);
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "admin";
        return AjaxResult.success("校准配置保存成功", simulationService.saveCalibrationConfig(pid, body, username));
    }

    /**
     * 只读精度验证接口（ASHRAE 14 / IPMVP 留出交叉验证与算法横向对比，不写库、不建任务）
     */
    @PostMapping("/validate")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:list') or @ss.hasPermi('loadsim:sim:exec')")
    public AjaxResult validate(@RequestBody(required = false) SimulationValidationRequestDto request) {
        if (request == null) {
            request = new SimulationValidationRequestDto();
        }
        Long pid = resolveSimulationReadProjectId(request.getProjectId(), request.getTaskId());
        request.setProjectId(pid);
        TimeSeriesValidationResult result = simulationService.validate8760Simulation(request);
        return AjaxResult.success(result.getMessage() != null ? result.getMessage() : "精度验证完成", result);
    }

    /**
     * 按日模拟（支持直接 Java 调用）
     */
    @PreAuthorize("@ss.hasPermi('loadsim:sim:exec')")
    @Log(title = "8760时序模拟", businessType = BusinessType.EXECUTE)
    public AjaxResult simulateDay(Long projectId, String date) {
        return simulateDay(projectId, date, null, null, null, null, null, null);
    }

    /**
     * 按日模拟接口：POST /api/loadsim/simulate/day
     * 支持通过 Query/Form 参数或 JSON Body 传入 projectId、date (yyyy-MM-dd) 及可选算法参数
     */
    @PostMapping("/day")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:exec')")
    @Log(title = "8760时序模拟", businessType = BusinessType.EXECUTE)
    public AjaxResult simulateDay(
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam(value = "date", required = false) String date,
            @RequestParam(value = "algorithmCode", required = false) String algorithmCode,
            @RequestParam(value = "neighborK", required = false) Integer neighborK,
            @RequestParam(value = "arRho", required = false) Double arRho,
            @RequestParam(value = "multiMeterMode", required = false) String multiMeterMode,
            @RequestParam(value = "targetAnnualEnergy", required = false) Double targetAnnualEnergy,
            @RequestBody(required = false) java.util.Map<String, Object> body) {

        Long resolvedProjectId = resolveLongParam(projectId, body, "projectId");
        String resolvedDate = resolveStringParam(date, body, "date");

        if (resolvedProjectId == null || resolvedProjectId <= 0) {
            throw new IllegalArgumentException("项目ID(projectId)不能为空且必须大于0！");
        }
        if (resolvedDate == null || resolvedDate.trim().isEmpty()) {
            throw new IllegalArgumentException("模拟日期(date)不能为空，请使用 yyyy-MM-dd 格式（如 2026-07-21）！");
        }

        final java.time.LocalDate targetDate;
        try {
            targetDate = java.time.LocalDate.parse(resolvedDate.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("非法的日期格式: [" + resolvedDate + "]，请使用 yyyy-MM-dd 标准格式（如 2026-07-21）！", e);
        }

        projectAccessService.checkLeafProjectExecutable(resolvedProjectId);

        Double resolvedNoiseSigma = resolveDoubleParam(body, "noiseSigma");
        Boolean resolvedStrict8760 = resolveBooleanParam(body, "strict8760");
        SimulationRequestDto req = buildSimulationRequest(
                resolvedProjectId, targetDate.getYear(), algorithmCode, neighborK, arRho, resolvedNoiseSigma, resolvedStrict8760, multiMeterMode, targetAnnualEnergy, body);
        List<LoadSimulated8760> rows = simulationService.simulateDay(req, targetDate);
        AjaxResult res = AjaxResult.success("已成功生成 " + targetDate + " 单日 24 小时模拟负荷数据！", rows);
        if (rows != null && !rows.isEmpty()) {
            res.put("taskId", rows.get(0).getSimTaskId());
        }
        return res;
    }

    /**
     * 按月模拟（支持直接 Java 调用）
     */
    @PreAuthorize("@ss.hasPermi('loadsim:sim:exec')")
    @Log(title = "8760时序模拟", businessType = BusinessType.EXECUTE)
    public AjaxResult simulateMonth(Long projectId, String month) {
        return simulateMonth(projectId, month, null, null, null, null, null, null);
    }

    /**
     * 按月模拟接口：POST /api/loadsim/simulate/month
     * 支持通过 Query/Form 参数或 JSON Body 传入 projectId、month (yyyy-MM) 及可选算法参数
     */
    @PostMapping("/month")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:exec')")
    @Log(title = "8760时序模拟", businessType = BusinessType.EXECUTE)
    public AjaxResult simulateMonth(
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam(value = "month", required = false) String month,
            @RequestParam(value = "algorithmCode", required = false) String algorithmCode,
            @RequestParam(value = "neighborK", required = false) Integer neighborK,
            @RequestParam(value = "arRho", required = false) Double arRho,
            @RequestParam(value = "multiMeterMode", required = false) String multiMeterMode,
            @RequestParam(value = "targetAnnualEnergy", required = false) Double targetAnnualEnergy,
            @RequestBody(required = false) java.util.Map<String, Object> body) {

        Long resolvedProjectId = resolveLongParam(projectId, body, "projectId");
        String resolvedMonth = resolveStringParam(month, body, "month");

        if (resolvedProjectId == null || resolvedProjectId <= 0) {
            throw new IllegalArgumentException("项目ID(projectId)不能为空且必须大于0！");
        }
        if (resolvedMonth == null || resolvedMonth.trim().isEmpty()) {
            throw new IllegalArgumentException("模拟月份(month)不能为空，请使用 yyyy-MM 格式（如 2026-07）！");
        }

        final java.time.YearMonth ym;
        try {
            ym = java.time.YearMonth.parse(resolvedMonth.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("非法的月份格式: [" + resolvedMonth + "]，请使用 yyyy-MM 标准格式（如 2026-07）！", e);
        }

        projectAccessService.checkLeafProjectExecutable(resolvedProjectId);

        Double resolvedNoiseSigma = resolveDoubleParam(body, "noiseSigma");
        Boolean resolvedStrict8760 = resolveBooleanParam(body, "strict8760");
        SimulationRequestDto req = buildSimulationRequest(
                resolvedProjectId, ym.getYear(), algorithmCode, neighborK, arRho, resolvedNoiseSigma, resolvedStrict8760, multiMeterMode, targetAnnualEnergy, body);
        List<LoadSimulated8760> rows = simulationService.simulateMonth(req, ym);
        AjaxResult res = AjaxResult.success("已成功生成 " + ym + " 整月 (" + rows.size() + " 小时) 模拟负荷数据！", rows);
        if (rows != null && !rows.isEmpty()) {
            res.put("taskId", rows.get(0).getSimTaskId());
        }
        return res;
    }

    private SimulationRequestDto buildSimulationRequest(
            Long projectId,
            int simYear,
            String algorithmCode,
            Integer neighborK,
            Double arRho,
            Double noiseSigma,
            Boolean strict8760,
            String multiMeterMode,
            Double targetAnnualEnergy,
            java.util.Map<String, Object> body) {
        SimulationRequestDto req = new SimulationRequestDto();
        req.setProjectId(projectId);
        req.setSimYear(simYear);

        String alg = resolveStringParam(algorithmCode, body, "algorithmCode");
        if (alg != null && !alg.trim().isEmpty()) {
            req.setAlgorithmCode(alg.trim());
        }
        Integer k = neighborK != null ? neighborK : resolveIntParam(body, "neighborK");
        if (k != null && k > 0) {
            req.setNeighborK(k);
        }
        Double rho = arRho != null ? arRho : resolveDoubleParam(body, "arRho");
        if (rho != null) {
            req.setArRho(rho);
        }
        if (noiseSigma != null && noiseSigma >= 0) {
            req.setNoiseSigma(noiseSigma);
        }
        if (strict8760 != null) {
            req.setStrict8760(strict8760);
        }
        String mode = resolveStringParam(multiMeterMode, body, "multiMeterMode");
        if (mode != null && !mode.trim().isEmpty()) {
            req.setMultiMeterMode(mode.trim());
        }
        Double targetE = targetAnnualEnergy != null ? targetAnnualEnergy : resolveDoubleParam(body, "targetAnnualEnergy");
        if (targetE != null && targetE > 0) {
            req.setTargetAnnualEnergy(targetE);
        }
        String calMode = resolveStringParam(null, body, "calibrationMode");
        if (calMode != null && !calMode.trim().isEmpty()) {
            req.setCalibrationMode(calMode.trim());
        }
        Double fixedBase = resolveDoubleParam(body, "fixedBaseloadKw");
        if (fixedBase != null && fixedBase >= 0) {
            req.setFixedBaseloadKw(fixedBase);
        }
        if (body != null && body.get("monthlyTargetEnergies") instanceof Map) {
            Map<Integer, Double> monthlyMap = new java.util.TreeMap<>();
            Map<?, ?> rawMap = (Map<?, ?>) body.get("monthlyTargetEnergies");
            for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                try {
                    int m = Integer.parseInt(entry.getKey().toString().trim());
                    double v = Double.parseDouble(entry.getValue().toString().trim());
                    if (m >= 1 && m <= 12 && v > 0) {
                        monthlyMap.put(m, v);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            if (!monthlyMap.isEmpty()) {
                req.setMonthlyTargetEnergies(monthlyMap);
            }
        }
        if (body != null && body.get("historicalMonthlyEnergies") instanceof Map) {
            Map<Integer, Map<Integer, Double>> histMap =
                    simulationService.parseHistoricalMonthlyTargetMap(body.get("historicalMonthlyEnergies"));
            if (!histMap.isEmpty()) {
                req.setHistoricalMonthlyEnergies(histMap);
            }
        }
        String aggRule = resolveStringParam(null, body, "monthlyAggregationRule");
        if (aggRule != null && !aggRule.trim().isEmpty()) {
            req.setMonthlyAggregationRule(aggRule.trim().toUpperCase());
        }
        Integer srcYear = resolveIntParam(body, "monthlySourceYear");
        if (srcYear != null && srcYear >= 2000 && srcYear <= 2100) {
            req.setMonthlySourceYear(srcYear);
        }
        String calAdjust = resolveStringParam(null, body, "crossYearCalendarAdjust");
        if (calAdjust != null && !calAdjust.trim().isEmpty()) {
            req.setCrossYearCalendarAdjust(calAdjust.trim().toUpperCase());
        }
        if (body != null && body.get("typicalDayEnergies") instanceof List) {
            List<com.ruoyi.loadsim.domain.TypicalDayEnergyAnchor> typicals =
                    simulationService.parseTypicalDayAnchorList(body.get("typicalDayEnergies"));
            if (!typicals.isEmpty()) {
                req.setTypicalDayEnergies(typicals);
            }
        }
        String recStrategy = resolveStringParam(null, body, "reconciliationStrategy");
        if (recStrategy != null && !recStrategy.trim().isEmpty()) {
            req.setReconciliationStrategy(recStrategy.trim().toUpperCase());
        }
        Boolean multiCal = resolveBooleanParam(body, "multiMeterCalibrationEnabled");
        if (multiCal != null) {
            req.setMultiMeterCalibrationEnabled(multiCal);
        }
        if (body != null && body.get("meterCalibrations") instanceof List) {
            List<com.ruoyi.loadsim.domain.MeterCalibrationConfig> meters =
                    simulationService.parseMeterCalibrationList(body.get("meterCalibrations"));
            if (!meters.isEmpty()) {
                req.setMeterCalibrations(meters);
            }
        }
        return req;
    }

    private Boolean resolveBooleanParam(java.util.Map<String, Object> body, String key) {
        if (body != null && body.get(key) != null) {
            String s = body.get(key).toString().trim();
            if ("true".equalsIgnoreCase(s)) return true;
            if ("false".equalsIgnoreCase(s)) return false;
        }
        return null;
    }

    private Long resolveLongParam(Long directVal, java.util.Map<String, Object> body, String key) {
        if (directVal != null) {
            return directVal;
        }
        if (body != null && body.get(key) != null) {
            String s = body.get(key).toString().trim();
            if (!s.isEmpty()) {
                try {
                    return Long.valueOf(s);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("参数 [" + key + "] 格式非法，必须为整数: " + s);
                }
            }
        }
        return null;
    }

    private Integer resolveIntParam(java.util.Map<String, Object> body, String key) {
        if (body != null && body.get(key) != null) {
            String s = body.get(key).toString().trim();
            if (!s.isEmpty()) {
                try {
                    return Integer.valueOf(s);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("参数 [" + key + "] 格式非法，必须为整数: " + s);
                }
            }
        }
        return null;
    }

    private Double resolveDoubleParam(java.util.Map<String, Object> body, String key) {
        if (body != null && body.get(key) != null) {
            String s = body.get(key).toString().trim();
            if (!s.isEmpty()) {
                try {
                    return Double.valueOf(s);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("参数 [" + key + "] 格式非法，必须为数值: " + s);
                }
            }
        }
        return null;
    }

    private String resolveStringParam(String directVal, java.util.Map<String, Object> body, String key) {
        if (directVal != null) {
            return directVal;
        }
        if (body != null && body.get(key) != null) {
            return body.get(key).toString();
        }
        return null;
    }

    @GetMapping("/tasks")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:list')")
    public AjaxResult listTasks(@RequestParam(required = false) Long projectId) {
        Long pid = resolveSimulationReadProjectId(projectId, null);
        return AjaxResult.success(simulationService.listTasks(pid));
    }

    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:list')")
    public AjaxResult queryPage(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long taskId,
            @RequestParam(required = false) Integer monthNum,
            @RequestParam(required = false) String dataDate,
            @RequestParam(required = false) String dayType,
            @RequestParam(required = false) String dataSourceType,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "24") int pageSize) {
        Long pid = resolveSimulationReadProjectId(projectId, taskId);
        return AjaxResult.success(simulationService.queryPage(
                pid, taskId, monthNum, dataDate, dayType, dataSourceType, pageNum, pageSize));
    }

    @GetMapping("/analytics")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:list')")
    public AjaxResult getAnalytics(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long taskId,
            @RequestParam(required = false) Integer focusMonth,
            @RequestParam(required = false) String focusDate) {
        Long pid = resolveSimulationReadProjectId(projectId, taskId);
        return AjaxResult.success(simulationService.getChartAnalytics(pid, taskId, focusMonth, focusDate));
    }

    @GetMapping("/export/csv")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:export')")
    @Log(title = "8760时序模拟", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long taskId,
            @RequestParam(defaultValue = "false") boolean includeMeta) throws Exception {
        Long pid = resolveSimulationReadProjectId(projectId, taskId);
        byte[] bytes = simulationService.exportCsvBytes(pid, taskId, includeMeta);
        LoadProject proj = projectService.getProject(pid);
        String projName = proj != null ? proj.getProjectName() : "电力负荷项目";
        String filename = URLEncoder.encode(projName + "_8760小时负荷表.csv", "UTF-8");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(bytes);
    }

    @GetMapping("/export/excel")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:export')")
    @Log(title = "8760时序模拟", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportExcel(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long taskId,
            @RequestParam(defaultValue = "false") boolean includeMeta) throws Exception {
        Long pid = resolveSimulationReadProjectId(projectId, taskId);
        byte[] bytes = simulationService.exportExcelBytes(pid, taskId, includeMeta);
        LoadProject proj = projectService.getProject(pid);
        String projName = proj != null ? proj.getProjectName() : "电力负荷项目";
        String filename = URLEncoder.encode(projName + "_8760小时负荷表.xlsx", "UTF-8");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }

    private Long resolveSimulationReadProjectId(Long projectId, Long taskId) {
        if (taskId != null) {
            Long taskPid = simulationService.getTaskProjectId(taskId);
            if (taskPid != null) {
                if (projectId != null && !Objects.equals(projectId, taskPid)) {
                    throw new IllegalArgumentException("模拟任务不属于指定的项目！");
                }
                projectAccessService.checkProjectReadable(taskPid);
                return taskPid;
            }
        }
        Long pid = projectAccessService.resolveTargetLeafProjectId(projectId);
        projectAccessService.checkProjectReadable(pid);
        return pid;
    }
}
