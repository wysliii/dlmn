package com.ruoyi.loadsim.pvstorage.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.pvstorage.domain.HeatPumpStrategyConfig;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationResult;
import com.ruoyi.loadsim.pvstorage.domain.TouTariffConfig;
import com.ruoyi.loadsim.pvstorage.service.engine.PvEss8760EngineService;
import com.ruoyi.loadsim.pvstorage.service.provider.HourlySeriesProviderRegistry;
import com.ruoyi.loadsim.service.CategorizedDatasetService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.security.PermissionService;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 源网荷储联合测算（光储荷 8760 小时联合仿真与全年节假日收益外推）控制器
 */
@RestController
@RequestMapping("/api/pv-storage")
public class PvStorageSimulationController {

    private static final String MODULE_KEY = "PV_STORAGE";
    private static final String MODULE_KEY_BUILTIN = "PV_BUILTIN_CURVES";

    private final PvEss8760EngineService engineService;
    private final HourlySeriesProviderRegistry providerRegistry;
    private final LoadProjectModuleConfigService moduleConfigService;
    private final CategorizedDatasetService datasetService;
    private final ProjectAccessService projectAccessService;
    private final PermissionService permissionService;

    public PvStorageSimulationController(
            PvEss8760EngineService engineService,
            HourlySeriesProviderRegistry providerRegistry,
            LoadProjectModuleConfigService moduleConfigService,
            CategorizedDatasetService datasetService,
            ProjectAccessService projectAccessService,
            PermissionService permissionService) {
        this.engineService = engineService;
        this.providerRegistry = providerRegistry;
        this.moduleConfigService = moduleConfigService;
        this.datasetService = datasetService;
        this.projectAccessService = projectAccessService;
        this.permissionService = permissionService;
    }

    /**
     * 执行 8760 全年（或样本日）逐时仿真
     */
    @PostMapping("/simulate-8760")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:pvstorage:exec') or @ss.hasPermi('loadsim:project:summary')")
    @Log(title = "光储荷测算", businessType = BusinessType.EXECUTE)
    public AjaxResult simulate8760(@RequestBody(required = false) PvStorageSimulationRequest request) {
        Long pid = resolveExecutableLeafProjectId(request != null ? request.getProjectId() : null);
        if (request != null && request.getProjectId() == null) {
            request.setProjectId(pid);
        }
        PvStorageSimulationResult result = engineService.simulate(request);
        return AjaxResult.success("8760 光储荷仿真计算完成", result);
    }

    /**
     * 执行样本日到全年 365 天节假日映射外推计算
     */
    @PostMapping("/extrapolate-365")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:exec')")
    @Log(title = "光储荷测算", businessType = BusinessType.EXECUTE)
    public AjaxResult extrapolate365(@RequestBody(required = false) PvStorageSimulationRequest request) {
        Long pid = resolveExecutableLeafProjectId(request != null ? request.getProjectId() : null);
        if (request != null && request.getProjectId() == null) {
            request.setProjectId(pid);
        }
        PvStorageSimulationResult result = engineService.simulate(request);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("extrapolation365", result.getExtrapolation365());
        data.put("heatPump365", result.getHeatPump365());
        data.put("kpi", result.getKpi());
        return AjaxResult.success("365 天节假日映射外推完成", data);
    }

    /**
     * 上传 Excel/CSV 或粘贴文本解析 D/E/F/AE 逐时序列，并按分类自动持久化至对应模块（电力/热泵/光伏）
     */
    @PostMapping("/import-series")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:exec') or @ss.hasPermi('loadsim:raw:import') or @ss.hasPermi('loadsim:heatpump:edit') or @ss.hasPermi('loadsim:pvdata:edit')")
    @Log(title = "光储荷测算", businessType = BusinessType.IMPORT)
    @SuppressWarnings("unchecked")
    public AjaxResult importSeries(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "textContent", required = false) String textContent,
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "datasetName", required = false) String datasetName,
            @RequestParam(value = "unit", defaultValue = "kW") String unit,
            @RequestParam(value = "scaleFactor", defaultValue = "1.0") Double scaleFactor,
            @RequestParam(value = "referenceCapKw", required = false) Double referenceCapKw,
            @RequestParam(value = "remark", required = false) String remark,
            @RequestParam(value = "autoSave", defaultValue = "true") Boolean autoSave) throws Exception {
        Long targetPid = (Boolean.TRUE.equals(autoSave) || projectId != null)
                ? resolveExecutableLeafProjectId(projectId)
                : null;
        if (Boolean.TRUE.equals(autoSave) && category != null && !category.trim().isEmpty()) {
            checkImportCategoryEditPerm(category);
        }
        Map<String, Object> parsed = new LinkedHashMap<>(engineService.parseImportedSeries(file, textContent));
        List<Double> series = (List<Double>) parsed.get("series");
        List<String> timestamps = (List<String>) parsed.get("timestamps");
        if (Boolean.TRUE.equals(autoSave) && category != null && !category.trim().isEmpty()
                && series != null && !series.isEmpty()) {
            String origName = file != null && file.getOriginalFilename() != null ? file.getOriginalFilename() : "光储中心上传序列.csv";
            LoadCategorizedDataset saved = datasetService.saveDataset(
                    targetPid,
                    category,
                    datasetName,
                    origName,
                    unit,
                    scaleFactor,
                    referenceCapKw,
                    remark != null ? remark : "在光储测算中心手动上传自动分类归档",
                    true,
                    series,
                    timestamps);
            parsed.put("dataset", saved);
            parsed.put("datasetId", saved.getDatasetId());
            parsed.put("savedCategory", saved.getCategory());
            parsed.put("savedCategoryLabel", CategorizedDatasetService.categoryLabel(saved.getCategory()));
        }
        return AjaxResult.success("时序数据解析成功", parsed);
    }

    /**
     * 粘贴大文本解析 D/E/F/AE 逐时序列（使用 JSON Body，避免 8760 行超出 URL 查询长度限制），并按分类自动持久化
     */
    @PostMapping("/import-series-text")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:exec') or @ss.hasPermi('loadsim:raw:import') or @ss.hasPermi('loadsim:heatpump:edit') or @ss.hasPermi('loadsim:pvdata:edit')")
    @Log(title = "光储荷测算", businessType = BusinessType.IMPORT)
    @SuppressWarnings("unchecked")
    public AjaxResult importSeriesText(@RequestBody Map<String, Object> body) throws Exception {
        String textContent = body != null && body.get("textContent") != null ? body.get("textContent").toString() : "";
        String category = body != null && body.get("category") != null ? body.get("category").toString() : null;
        boolean autoSave = body == null || body.get("autoSave") == null || Boolean.parseBoolean(String.valueOf(body.get("autoSave")));
        Long rawPid = body != null && body.get("projectId") != null ? Long.valueOf(String.valueOf(body.get("projectId"))) : null;
        Long targetPid = (autoSave || rawPid != null) ? resolveExecutableLeafProjectId(rawPid) : null;
        if (autoSave && category != null && !category.trim().isEmpty()) {
            checkImportCategoryEditPerm(category);
        }
        Map<String, Object> parsed = new LinkedHashMap<>(engineService.parseImportedSeries(null, textContent));
        List<Double> series = (List<Double>) parsed.get("series");
        List<String> timestamps = (List<String>) parsed.get("timestamps");
        if (autoSave && category != null && !category.trim().isEmpty() && series != null && !series.isEmpty()) {
            String datasetName = body.get("datasetName") != null ? String.valueOf(body.get("datasetName")) : null;
            String unit = body.get("unit") != null ? String.valueOf(body.get("unit")) : "kW";
            Double scaleFactor = body.get("scaleFactor") != null ? Double.valueOf(String.valueOf(body.get("scaleFactor"))) : 1.0;
            Double referenceCapKw = body.get("referenceCapKw") != null ? Double.valueOf(String.valueOf(body.get("referenceCapKw"))) : null;
            String remark = body.get("remark") != null ? String.valueOf(body.get("remark")) : "在光储测算中心手动粘贴自动分类归档";
            LoadCategorizedDataset saved = datasetService.saveDataset(
                    targetPid,
                    category,
                    datasetName,
                    "光储中心文本粘贴.csv",
                    unit,
                    scaleFactor,
                    referenceCapKw,
                    remark,
                    true,
                    series,
                    timestamps);
            parsed.put("dataset", saved);
            parsed.put("datasetId", saved.getDatasetId());
            parsed.put("savedCategory", saved.getCategory());
            parsed.put("savedCategoryLabel", CategorizedDatasetService.categoryLabel(saved.getCategory()));
        }
        return AjaxResult.success("时序文本解析成功", parsed);
    }

    /**
     * 导出包含 25 列 (A~Y) 8760 明细表及收益汇总表的 Excel (GET 方式)
     */
    @GetMapping("/export-excel")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:export')")
    @Log(title = "光储荷测算", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportExcelGet(
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam(value = "simYear", defaultValue = "2026") Integer simYear,
            @RequestParam(value = "pvInstalledCap", defaultValue = "187.0") Double pvInstalledCap,
            @RequestParam(value = "transformerPower", defaultValue = "1152.0") Double transformerPower,
            @RequestParam(value = "essMaxCapacity", defaultValue = "0.0") Double essMaxCapacity,
            @RequestParam(value = "essMaxChargePower", defaultValue = "400.0") Double essMaxChargePower,
            @RequestParam(value = "essMaxDischargePower", defaultValue = "400.0") Double essMaxDischargePower,
            @RequestParam(value = "essInitSocKwh", defaultValue = "20.0") Double essInitSocKwh,
            @RequestParam(value = "baseLoadMode", defaultValue = "EXISTING_SERVICE") String baseLoadMode,
            @RequestParam(value = "heatPumpMode", defaultValue = "BUILTIN_STRATEGY") String heatPumpMode) throws Exception {

        Long pid = resolveExecutableLeafProjectId(projectId);
        PvStorageSimulationRequest req = new PvStorageSimulationRequest();
        req.setProjectId(pid);
        req.setSimYear(simYear);
        req.setPvInstalledCap(pvInstalledCap);
        req.setTransformerPower(transformerPower);
        req.setEssMaxCapacity(essMaxCapacity);
        req.setEssMaxChargePower(essMaxChargePower);
        req.setEssMaxDischargePower(essMaxDischargePower);
        req.setEssInitSocKwh(essInitSocKwh);
        req.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig(baseLoadMode));
        req.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig(heatPumpMode));

        return buildExcelResponse(engineService.exportExcel(req), simYear);
    }

    /**
     * 导出 Excel (POST 方式，支持携带完整自定义参数与上传序列)
     */
    @PostMapping("/export-excel")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:export')")
    @Log(title = "光储荷测算", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportExcelPost(@RequestBody(required = false) PvStorageSimulationRequest request) throws Exception {
        Long pid = resolveExecutableLeafProjectId(request != null ? request.getProjectId() : null);
        if (request != null && request.getProjectId() == null) {
            request.setProjectId(pid);
        }
        int year = (request != null && request.getSimYear() != null) ? request.getSimYear() : 2026;
        return buildExcelResponse(engineService.exportExcel(request), year);
    }

    /**
     * 查询当前系统中可用的负荷数据源列表与就绪状态
     */
    @GetMapping("/data-sources")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view')")
    public AjaxResult getDataSources(@RequestParam(value = "projectId", required = false) Long projectId) {
        Long pid = resolveReadableProjectId(projectId);
        return AjaxResult.success(providerRegistry.describeAvailableDataSources(pid));
    }

    /**
     * 获取默认可配置的分时电价表与热泵 12 时段策略配置
     */
    @GetMapping("/default-config")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view')")
    public AjaxResult getDefaultConfig() {
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("tariffConfig", TouTariffConfig.createDefault());
        cfg.put("heatPumpConfig", HeatPumpStrategyConfig.createDefault());

        PvStorageSimulationRequest.BuiltinCurveParams baseBuiltin = new PvStorageSimulationRequest.BuiltinCurveParams();
        baseBuiltin.setWorkdayProfile24h(com.ruoyi.loadsim.pvstorage.service.provider.BaseLoadProvider.DEFAULT_WORKDAY_PROFILE.clone());
        baseBuiltin.setNonWorkdayProfile24h(com.ruoyi.loadsim.pvstorage.service.provider.BaseLoadProvider.DEFAULT_NON_WORKDAY_PROFILE.clone());
        cfg.put("baseLoadBuiltinDefault", baseBuiltin);
        cfg.put("pvBuiltinDefault", new PvStorageSimulationRequest.BuiltinCurveParams());
        return AjaxResult.success(cfg);
    }

    /**
     * 读取指定项目已保存的源网荷储联合测算配置与最近仿真结果
     */
    @GetMapping("/saved")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view')")
    public AjaxResult getSaved(@RequestParam(value = "projectId", required = false) Long projectId) {
        Long pid = resolveReadableProjectId(projectId);
        return AjaxResult.success(moduleConfigService.getSavedPayload(pid, MODULE_KEY));
    }

    /**
     * 保存指定项目的源网荷储联合测算配置与仿真结果
     */
    @PostMapping("/save")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:exec')")
    @Log(title = "源网荷储联合测算", businessType = BusinessType.UPDATE)
    public AjaxResult save(@RequestBody Map<String, Object> body) {
        Long rawPid = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        Long projectId = resolveExecutableLeafProjectId(rawPid);
        Object config = body != null ? body.get("config") : null;
        Object result = body != null ? body.get("result") : null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "admin";
        moduleConfigService.savePayload(projectId, MODULE_KEY, config, result, username);
        return AjaxResult.success("源网荷储联合测算方案已保存");
    }

    /**
     * 读取指定项目已保存的各分组内置曲线参数配置
     */
    @GetMapping("/builtin-curves")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view')")
    public AjaxResult getBuiltinCurves(@RequestParam(value = "projectId", required = false) Long projectId) {
        Long pid = resolveReadableProjectId(projectId);
        return AjaxResult.success(moduleConfigService.getSavedPayload(pid, MODULE_KEY_BUILTIN));
    }

    /**
     * 保存指定项目的各分组内置曲线参数配置
     */
    @PostMapping("/builtin-curves/save")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:exec')")
    @Log(title = "内置曲线参数管理", businessType = BusinessType.UPDATE)
    public AjaxResult saveBuiltinCurves(@RequestBody Map<String, Object> body) {
        Long rawPid = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        Long projectId = resolveExecutableLeafProjectId(rawPid);
        Object config = body != null ? body.get("config") : null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "admin";
        moduleConfigService.savePayload(projectId, MODULE_KEY_BUILTIN, config, null, username);
        return AjaxResult.success("内置曲线参数已保存");
    }

    /**
     * 预览内置曲线 8760 汇总与典型日曲线（支持按目标年总电量等比例校准）
     */
    @PostMapping("/builtin-curves/preview")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view')")
    public AjaxResult previewBuiltinCurve(
            @RequestParam(value = "category", defaultValue = "BASE_LOAD") String category,
            @RequestParam(value = "targetAnnualEnergyKwh", required = false) Double targetAnnualEnergyKwh,
            @RequestBody(required = false) PvStorageSimulationRequest request) {
        if (request != null && request.getProjectId() != null) {
            projectAccessService.checkProjectReadable(request.getProjectId());
        }
        return AjaxResult.success(engineService.previewBuiltinSeries(request, category, targetAnnualEnergyKwh));
    }

    private Long resolveReadableProjectId(Long projectId) {
        if (projectId == null || projectId <= 0L) {
            return projectAccessService.resolveTargetLeafProjectId(null);
        }
        projectAccessService.checkProjectReadable(projectId);
        return projectId;
    }

    private Long resolveExecutableLeafProjectId(Long projectId) {
        Long pid = projectAccessService.resolveTargetLeafProjectId(projectId);
        projectAccessService.checkLeafProjectExecutable(pid);
        return pid;
    }

    private void checkImportCategoryEditPerm(String rawCategory) {
        String norm = datasetService.normalizeCategory(rawCategory.trim().toUpperCase(Locale.ROOT));
        if (LoadCategorizedDataset.CAT_HEAT_PUMP.equals(norm)) {
            if (!permissionService.hasPermi("loadsim:heatpump:edit") && !permissionService.hasPermi("loadsim:pvstorage:exec")) {
                throw new AccessDeniedException("缺少热泵数据集导入权限！");
            }
        } else if (LoadCategorizedDataset.CAT_PV_BASELINE.equals(norm)) {
            if (!permissionService.hasPermi("loadsim:pvdata:edit") && !permissionService.hasPermi("loadsim:pvstorage:exec")) {
                throw new AccessDeniedException("缺少光伏出力数据集导入权限！");
            }
        } else {
            if (!permissionService.hasPermi("loadsim:raw:import") && !permissionService.hasPermi("loadsim:pvstorage:exec")) {
                throw new AccessDeniedException("缺少电力负荷数据集导入权限！");
            }
        }
    }

    private ResponseEntity<byte[]> buildExcelResponse(byte[] bytes, int year) throws Exception {
        String fileName = URLEncoder.encode("光储荷8760仿真与收益外推_" + year + ".xlsx", StandardCharsets.UTF_8.name())
                .replaceAll("\\+", "%20");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + fileName);
        return ResponseEntity.ok().headers(headers).body(bytes);
    }
}
