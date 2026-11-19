package com.ruoyi.loadsim.pvstorage.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.pvstorage.domain.HeatPumpStrategyConfig;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationResult;
import com.ruoyi.loadsim.pvstorage.domain.TouTariffConfig;
import com.ruoyi.loadsim.pvstorage.service.engine.PvEss8760EngineService;
import com.ruoyi.loadsim.pvstorage.service.provider.HourlySeriesProviderRegistry;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 光伏情况测算（光储荷 8760 小时仿真与全年节假日收益外推）控制器
 */
@RestController
@RequestMapping("/api/pv-storage")
public class PvStorageSimulationController {

    private static final String MODULE_KEY = "PV_STORAGE";

    private final PvEss8760EngineService engineService;
    private final HourlySeriesProviderRegistry providerRegistry;
    private final LoadProjectModuleConfigService moduleConfigService;

    public PvStorageSimulationController(
            PvEss8760EngineService engineService,
            HourlySeriesProviderRegistry providerRegistry,
            LoadProjectModuleConfigService moduleConfigService) {
        this.engineService = engineService;
        this.providerRegistry = providerRegistry;
        this.moduleConfigService = moduleConfigService;
    }

    /**
     * 执行 8760 全年（或样本日）逐时仿真
     */
    @PostMapping("/simulate-8760")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view')")
    @Log(title = "光储荷测算", businessType = BusinessType.EXECUTE)
    public AjaxResult simulate8760(@RequestBody(required = false) PvStorageSimulationRequest request) {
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
        PvStorageSimulationResult result = engineService.simulate(request);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("extrapolation365", result.getExtrapolation365());
        data.put("heatPump365", result.getHeatPump365());
        data.put("kpi", result.getKpi());
        return AjaxResult.success("365 天节假日映射外推完成", data);
    }

    /**
     * 上传 Excel/CSV 或粘贴文本解析 D/E/F/AE 逐时序列
     */
    @PostMapping("/import-series")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:exec')")
    @Log(title = "光储荷测算", businessType = BusinessType.IMPORT)
    public AjaxResult importSeries(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "textContent", required = false) String textContent) throws Exception {
        Map<String, Object> parsed = engineService.parseImportedSeries(file, textContent);
        return AjaxResult.success("时序数据解析成功", parsed);
    }

    /**
     * 粘贴大文本解析 D/E/F/AE 逐时序列（使用 JSON Body，避免 8760 行超出 URL 查询长度限制）
     */
    @PostMapping("/import-series-text")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:exec')")
    @Log(title = "光储荷测算", businessType = BusinessType.IMPORT)
    public AjaxResult importSeriesText(@RequestBody Map<String, Object> body) throws Exception {
        String textContent = body != null && body.get("textContent") != null ? body.get("textContent").toString() : "";
        Map<String, Object> parsed = engineService.parseImportedSeries(null, textContent);
        return AjaxResult.success("时序文本解析成功", parsed);
    }

    /**
     * 导出包含 25 列 (A~Y) 8760 明细表及收益汇总表的 Excel (GET 方式)
     */
    @GetMapping("/export-excel")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:export')")
    @Log(title = "光储荷测算", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportExcelGet(
            @RequestParam(value = "projectId", defaultValue = "1") Long projectId,
            @RequestParam(value = "simYear", defaultValue = "2026") Integer simYear,
            @RequestParam(value = "pvInstalledCap", defaultValue = "187.0") Double pvInstalledCap,
            @RequestParam(value = "transformerPower", defaultValue = "1152.0") Double transformerPower,
            @RequestParam(value = "essMaxCapacity", defaultValue = "0.0") Double essMaxCapacity,
            @RequestParam(value = "essMaxChargePower", defaultValue = "400.0") Double essMaxChargePower,
            @RequestParam(value = "essMaxDischargePower", defaultValue = "400.0") Double essMaxDischargePower,
            @RequestParam(value = "essInitSocKwh", defaultValue = "20.0") Double essInitSocKwh,
            @RequestParam(value = "baseLoadMode", defaultValue = "EXISTING_SERVICE") String baseLoadMode,
            @RequestParam(value = "heatPumpMode", defaultValue = "BUILTIN_STRATEGY") String heatPumpMode) throws Exception {

        PvStorageSimulationRequest req = new PvStorageSimulationRequest();
        req.setProjectId(projectId);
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
        int year = (request != null && request.getSimYear() != null) ? request.getSimYear() : 2026;
        return buildExcelResponse(engineService.exportExcel(request), year);
    }

    /**
     * 查询当前系统中可用的负荷数据源列表与就绪状态
     */
    @GetMapping("/data-sources")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view')")
    public AjaxResult getDataSources(@RequestParam(value = "projectId", defaultValue = "1") Long projectId) {
        return AjaxResult.success(providerRegistry.describeAvailableDataSources(projectId));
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
        return AjaxResult.success(cfg);
    }

    /**
     * 读取指定项目已保存的光伏情况测算配置与最近仿真结果
     */
    @GetMapping("/saved")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:view')")
    public AjaxResult getSaved(@RequestParam(value = "projectId", defaultValue = "1") Long projectId) {
        return AjaxResult.success(moduleConfigService.getSavedPayload(projectId, MODULE_KEY));
    }

    /**
     * 保存指定项目的光伏情况测算配置与仿真结果
     */
    @PostMapping("/save")
    @PreAuthorize("@ss.hasPermi('loadsim:pvstorage:exec')")
    @Log(title = "光储荷测算", businessType = BusinessType.UPDATE)
    public AjaxResult save(@RequestBody Map<String, Object> body) {
        Long projectId = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : 1L;
        Object config = body != null ? body.get("config") : null;
        Object result = body != null ? body.get("result") : null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "admin";
        moduleConfigService.savePayload(projectId, MODULE_KEY, config, result, username);
        return AjaxResult.success("光伏情况测算方案已保存");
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
