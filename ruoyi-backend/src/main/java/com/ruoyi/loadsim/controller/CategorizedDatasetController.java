package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.domain.LoadRawData;
import com.ruoyi.loadsim.pvstorage.domain.HeatPumpStrategyConfig;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationResult;
import com.ruoyi.loadsim.pvstorage.domain.TouTariffConfig;
import com.ruoyi.loadsim.pvstorage.service.engine.PvEss8760EngineService;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.CategorizedDatasetService;
import com.ruoyi.loadsim.service.LoadAggregationService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.security.PermissionService;
import com.ruoyi.security.ProjectAccessService;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * 分类时序数据集（电力负荷 / 热泵负荷 / 光伏基准出力）与热泵独立模块控制器
 */
@RestController
@RequestMapping("/api/loadsim/dataset")
public class CategorizedDatasetController {

    private static final String MODULE_KEY_HEATPUMP = "HEAT_PUMP_CONFIG";

    private final CategorizedDatasetService datasetService;
    private final PvEss8760EngineService pvEssEngineService;
    private final LoadRawImportService rawImportService;
    private final LoadAggregationService aggregationService;
    private final LoadProjectModuleConfigService moduleConfigService;
    private final CalendarService calendarService;
    private final ObjectMapper objectMapper;
    private final ProjectAccessService projectAccessService;
    private final PermissionService permissionService;

    public CategorizedDatasetController(
            CategorizedDatasetService datasetService,
            PvEss8760EngineService pvEssEngineService,
            LoadRawImportService rawImportService,
            LoadAggregationService aggregationService,
            LoadProjectModuleConfigService moduleConfigService,
            CalendarService calendarService,
            ObjectMapper objectMapper,
            ProjectAccessService projectAccessService,
            PermissionService permissionService) {
        this.datasetService = datasetService;
        this.pvEssEngineService = pvEssEngineService;
        this.rawImportService = rawImportService;
        this.aggregationService = aggregationService;
        this.moduleConfigService = moduleConfigService;
        this.calendarService = calendarService;
        this.objectMapper = objectMapper;
        this.projectAccessService = projectAccessService;
        this.permissionService = permissionService;
    }

    /**
     * 查询项目下指定分类（或全部电力分类 ELECTRIC_ALL）的数据集列表
     */
    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:list') or @ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:heatpump:view') or @ss.hasPermi('loadsim:pvdata:view')")
    public AjaxResult list(
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "includeSeries", defaultValue = "false") Boolean includeSeries) {
        Long pid = resolveReadableProjectId(projectId);
        checkCategoryPermission(category, "VIEW");
        List<LoadCategorizedDataset> list = datasetService.listDatasets(pid, category, Boolean.TRUE.equals(includeSeries));
        return AjaxResult.success(list);
    }

    /**
     * 查询单个分类数据集详情（含完整时序数组与时间戳）
     */
    @GetMapping("/{datasetId}")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:list') or @ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:heatpump:view') or @ss.hasPermi('loadsim:pvdata:view')")
    public AjaxResult getDetail(@PathVariable("datasetId") Long datasetId) {
        LoadCategorizedDataset ds = datasetService.getDatasetDetail(datasetId);
        if (ds == null) {
            return AjaxResult.error(404, "未找到指定的数据集");
        }
        projectAccessService.checkProjectReadable(ds.getProjectId());
        checkCategoryPermission(ds.getCategory(), "VIEW");
        return AjaxResult.success(ds);
    }

    /**
     * 查询项目在指定分类下的当前默认激活数据集
     */
    @GetMapping("/active")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:list') or @ss.hasPermi('loadsim:pvstorage:view') or @ss.hasPermi('loadsim:heatpump:view') or @ss.hasPermi('loadsim:pvdata:view')")
    public AjaxResult getActive(
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam("category") String category) {
        Long pid = resolveReadableProjectId(projectId);
        checkCategoryPermission(category, "VIEW");
        LoadCategorizedDataset ds = datasetService.getActiveDataset(pid, category);
        return AjaxResult.success(ds);
    }

    /**
     * 上传 Excel/CSV 文件并按分类保存（电力保存在电力中、热泵保存在热泵中、光伏保存在光伏中）
     */
    @PostMapping("/upload")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:import') or @ss.hasPermi('loadsim:pvstorage:exec') or @ss.hasPermi('loadsim:heatpump:edit') or @ss.hasPermi('loadsim:pvdata:edit')")
    @Log(title = "分类时序数据上传", businessType = BusinessType.IMPORT)
    @SuppressWarnings("unchecked")
    public AjaxResult upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam("category") String category,
            @RequestParam(value = "datasetName", required = false) String datasetName,
            @RequestParam(value = "unit", defaultValue = "kW") String unit,
            @RequestParam(value = "scaleFactor", defaultValue = "1.0") Double scaleFactor,
            @RequestParam(value = "referenceCapKw", required = false) Double referenceCapKw,
            @RequestParam(value = "remark", required = false) String remark,
            @RequestParam(value = "setAsDefault", defaultValue = "true") Boolean setAsDefault,
            @RequestParam(value = "syncToRawBatch", defaultValue = "false") Boolean syncToRawBatch) throws Exception {
        Long pid = resolveExecutableLeafProjectId(projectId);
        checkCategoryPermission(category, "EDIT");
        if (Boolean.TRUE.equals(syncToRawBatch) && !permissionService.hasPermi("loadsim:raw:import")) {
            throw new AccessDeniedException("同步写入表计原始负荷批次需要 loadsim:raw:import 权限！");
        }

        Map<String, Object> parsed = pvEssEngineService.parseImportedSeries(file, null);
        List<Double> series = (List<Double>) parsed.getOrDefault("series", Collections.emptyList());
        List<String> timestamps = (List<String>) parsed.getOrDefault("timestamps", Collections.emptyList());
        String origName = file != null && file.getOriginalFilename() != null ? file.getOriginalFilename() : "uploaded_series.csv";

        LoadCategorizedDataset saved = datasetService.saveDataset(
                pid, category, datasetName, origName, unit, scaleFactor,
                referenceCapKw, remark, setAsDefault, series, timestamps);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dataset", saved);
        out.put("series", series);
        out.put("timestamps", timestamps);
        out.put("count", series.size());
        out.put("category", saved.getCategory());
        out.put("categoryLabel", CategorizedDatasetService.categoryLabel(saved.getCategory()));

        if (Boolean.TRUE.equals(syncToRawBatch)
                && LoadCategorizedDataset.CAT_ELECTRIC_BASE.equals(saved.getCategory())) {
            Map<String, Object> rawSync = syncDatasetToRawMeterBatchInternal(saved, null);
            out.put("rawBatchSync", rawSync);
        }
        return AjaxResult.success("数据已分类保存至【" + CategorizedDatasetService.categoryLabel(saved.getCategory()) + "】", out);
    }

    /**
     * 粘贴文本或直接传入数值数组并按分类保存
     */
    @PostMapping("/save-text")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:import') or @ss.hasPermi('loadsim:pvstorage:exec') or @ss.hasPermi('loadsim:heatpump:edit') or @ss.hasPermi('loadsim:pvdata:edit')")
    @Log(title = "分类时序文本导入", businessType = BusinessType.IMPORT)
    @SuppressWarnings("unchecked")
    public AjaxResult saveText(@RequestBody Map<String, Object> body) throws Exception {
        Long requestedPid = body != null && body.get("projectId") != null ? Long.valueOf(String.valueOf(body.get("projectId"))) : null;
        Long projectId = resolveExecutableLeafProjectId(requestedPid);
        String category = body != null && body.get("category") != null ? String.valueOf(body.get("category")) : "ELECTRIC_BASE";
        checkCategoryPermission(category, "EDIT");
        Boolean syncToRawBatch = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("syncToRawBatch", "false")));
        if (Boolean.TRUE.equals(syncToRawBatch) && !permissionService.hasPermi("loadsim:raw:import")) {
            throw new AccessDeniedException("同步写入表计原始负荷批次需要 loadsim:raw:import 权限！");
        }
        String datasetName = body != null && body.get("datasetName") != null ? String.valueOf(body.get("datasetName")) : null;
        String fileName = body != null && body.get("fileName") != null ? String.valueOf(body.get("fileName")) : "文本粘贴导入.csv";
        String unit = body != null && body.get("unit") != null ? String.valueOf(body.get("unit")) : "kW";
        Double scaleFactor = body != null && body.get("scaleFactor") != null ? Double.valueOf(String.valueOf(body.get("scaleFactor"))) : 1.0;
        Double referenceCapKw = body != null && body.get("referenceCapKw") != null ? Double.valueOf(String.valueOf(body.get("referenceCapKw"))) : null;
        String remark = body != null && body.get("remark") != null ? String.valueOf(body.get("remark")) : null;
        Boolean setAsDefault = body == null || body.get("setAsDefault") == null || Boolean.parseBoolean(String.valueOf(body.get("setAsDefault")));

        List<Double> series = null;
        List<String> timestamps = null;
        if (body != null && body.get("series") instanceof List) {
            List<?> rawList = (List<?>) body.get("series");
            series = new ArrayList<>(rawList.size());
            for (Object item : rawList) {
                if (item != null) {
                    series.add(Double.valueOf(String.valueOf(item)));
                }
            }
        }
        if (body != null && body.get("timestamps") instanceof List) {
            List<?> tsList = (List<?>) body.get("timestamps");
            timestamps = new ArrayList<>(tsList.size());
            for (Object t : tsList) {
                if (t != null) {
                    timestamps.add(String.valueOf(t));
                }
            }
        }
        if (series == null || series.isEmpty()) {
            String textContent = body != null && body.get("textContent") != null ? String.valueOf(body.get("textContent")) : "";
            Map<String, Object> parsed = pvEssEngineService.parseImportedSeries(null, textContent);
            series = (List<Double>) parsed.getOrDefault("series", Collections.emptyList());
            timestamps = (List<String>) parsed.getOrDefault("timestamps", Collections.emptyList());
        }

        LoadCategorizedDataset saved = datasetService.saveDataset(
                projectId, category, datasetName, fileName, unit, scaleFactor,
                referenceCapKw, remark, setAsDefault, series, timestamps);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dataset", saved);
        out.put("series", series);
        out.put("timestamps", timestamps);
        out.put("count", series.size());
        out.put("category", saved.getCategory());
        out.put("categoryLabel", CategorizedDatasetService.categoryLabel(saved.getCategory()));

        if (Boolean.TRUE.equals(syncToRawBatch)
                && LoadCategorizedDataset.CAT_ELECTRIC_BASE.equals(saved.getCategory())) {
            Map<String, Object> rawSync = syncDatasetToRawMeterBatchInternal(saved, null);
            out.put("rawBatchSync", rawSync);
        }
        return AjaxResult.success("数据已分类保存至【" + CategorizedDatasetService.categoryLabel(saved.getCategory()) + "】", out);
    }

    /**
     * 将某条已保存的分类数据集设为当前项目在该分类下的默认生效数据集
     */
    @PutMapping("/set-default/{datasetId}")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:import') or @ss.hasPermi('loadsim:pvstorage:exec') or @ss.hasPermi('loadsim:heatpump:edit') or @ss.hasPermi('loadsim:pvdata:edit')")
    @Log(title = "切换默认分类数据集", businessType = BusinessType.UPDATE)
    public AjaxResult setDefault(
            @PathVariable("datasetId") Long datasetId,
            @RequestParam(value = "projectId", required = false) Long projectId) {
        LoadCategorizedDataset target = datasetService.getDatasetDetail(datasetId);
        if (target == null) {
            return AjaxResult.error(404, "未找到指定的数据集");
        }
        if (projectId != null && projectId > 0 && !Objects.equals(projectId, target.getProjectId())) {
            throw new IllegalArgumentException("数据集不属于指定的项目！");
        }
        projectAccessService.checkLeafProjectExecutable(target.getProjectId());
        checkCategoryPermission(target.getCategory(), "EDIT");
        LoadCategorizedDataset updated = datasetService.setDefaultDataset(target.getProjectId(), datasetId);
        return AjaxResult.success("已切换为当前项目默认数据集：" + updated.getDatasetName(), updated);
    }

    /**
     * 将电力分类数据集一键同步转换为【原始电力负荷表计批次】(load_import_batch + load_raw_data) 并触发同刻累加
     */
    @PostMapping("/sync-to-raw-batch/{datasetId}")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:import')")
    @Log(title = "电力数据集同步至表计批次", businessType = BusinessType.IMPORT)
    public AjaxResult syncToRawBatch(
            @PathVariable("datasetId") Long datasetId,
            @RequestParam(value = "targetDate", required = false) String targetDate) {
        LoadCategorizedDataset ds = datasetService.getDatasetDetail(datasetId);
        if (ds == null) {
            return AjaxResult.error(404, "未找到指定的数据集");
        }
        projectAccessService.checkLeafProjectExecutable(ds.getProjectId());
        Map<String, Object> syncRes = syncDatasetToRawMeterBatchInternal(ds, targetDate);
        return AjaxResult.success("已同步生成电力负荷表计采样批次并完成同一时刻累加！", syncRes);
    }

    /**
     * 删除分类数据集（严格校验删除权限）
     */
    @DeleteMapping("/{datasetId}")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:remove') or @ss.hasPermi('loadsim:heatpump:remove') or @ss.hasPermi('loadsim:pvdata:remove')")
    @Log(title = "删除分类时序数据集", businessType = BusinessType.DELETE)
    public AjaxResult delete(@PathVariable("datasetId") Long datasetId) {
        LoadCategorizedDataset ds = datasetService.getDatasetDetail(datasetId);
        if (ds == null) {
            return AjaxResult.error(404, "未找到指定的数据集");
        }
        projectAccessService.checkLeafProjectExecutable(ds.getProjectId());
        checkCategoryPermission(ds.getCategory(), "REMOVE");
        datasetService.deleteDataset(datasetId);
        return AjaxResult.success("已删除该分类数据集");
    }

    // ==================== 热泵管理中心：热泵 12 时段策略与全年电费独立管理接口 ====================

    @GetMapping("/heatpump-strategy/saved")
    @PreAuthorize("@ss.hasPermi('loadsim:heatpump:view') or @ss.hasPermi('loadsim:pvstorage:view')")
    public AjaxResult getSavedHeatPumpStrategy(@RequestParam(value = "projectId", required = false) Long projectId) {
        Long pid = resolveReadableProjectId(projectId);
        Map<String, Object> hpSaved = moduleConfigService.getSavedPayload(pid, MODULE_KEY_HEATPUMP);
        if (Boolean.TRUE.equals(hpSaved.get("exists"))) {
            return AjaxResult.success(hpSaved);
        }
        // 若尚未单独保存，自动回退读取光储测算模块已保存的 hpConfig 与 tariffConfig
        Map<String, Object> pvSaved = moduleConfigService.getSavedPayload(pid, "PV_STORAGE");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("exists", false);
        out.put("defaultHeatPumpConfig", HeatPumpStrategyConfig.createDefault());
        out.put("defaultTariffConfig", TouTariffConfig.createDefault());
        if (Boolean.TRUE.equals(pvSaved.get("exists")) && pvSaved.get("config") instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> pvCfg = (Map<String, Object>) pvSaved.get("config");
            if (pvCfg.get("hpConfig") != null) {
                out.put("exists", true);
                out.put("config", pvCfg);
            }
        }
        return AjaxResult.success(out);
    }

    @PostMapping("/heatpump-strategy/calculate")
    @PreAuthorize("@ss.hasPermi('loadsim:heatpump:view') or @ss.hasPermi('loadsim:pvstorage:view')")
    @Log(title = "热泵策略与电费测算", businessType = BusinessType.EXECUTE)
    public AjaxResult calculateHeatPump365(@RequestBody(required = false) Map<String, Object> body) {
        Long rawPid = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId"))) : null;
        Long projectId = resolveReadableProjectId(rawPid);
        int simYear = body != null && body.get("simYear") != null
                ? Integer.parseInt(String.valueOf(body.get("simYear"))) : 2026;

        ObjectMapper lenient = objectMapper.copy()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        HeatPumpStrategyConfig hpConfig = (body != null && body.get("hpConfig") != null)
                ? lenient.convertValue(body.get("hpConfig"), HeatPumpStrategyConfig.class)
                : HeatPumpStrategyConfig.createDefault();
        TouTariffConfig tariffConfig = (body != null && body.get("tariffConfig") != null)
                ? lenient.convertValue(body.get("tariffConfig"), TouTariffConfig.class)
                : TouTariffConfig.createDefault();

        Map<LocalDate, String> calMap = calendarService.ensureAndGetYearCalendarMap(projectId, simYear);
        PvStorageSimulationResult.HeatPump365Result result =
                pvEssEngineService.computeHeatPump365(simYear, calMap, tariffConfig, hpConfig);
        return AjaxResult.success("热泵全年 365 天策略能耗与电费测算完成", result);
    }

    @PostMapping("/heatpump-strategy/save")
    @PreAuthorize("@ss.hasPermi('loadsim:heatpump:edit') or @ss.hasPermi('loadsim:pvstorage:exec')")
    @Log(title = "保存热泵策略方案", businessType = BusinessType.UPDATE)
    @SuppressWarnings("unchecked")
    public AjaxResult saveHeatPumpStrategy(@RequestBody Map<String, Object> body) {
        Long rawPid = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId"))) : null;
        Long projectId = resolveExecutableLeafProjectId(rawPid);
        Object config = body != null ? body.get("config") : null;
        Object result = body != null ? body.get("result") : null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "admin";

        moduleConfigService.savePayload(projectId, MODULE_KEY_HEATPUMP, config, result, username);

        // 同步更新该项目 PV_STORAGE 配置中的 hpConfig，并置空旧测算结果 + 标记待重算，避免保留过期结果
        if (config instanceof Map) {
            Map<String, Object> cfgMap = (Map<String, Object>) config;
            Object hpCfgObj = cfgMap.get("hpConfig");
            if (hpCfgObj != null) {
                Map<String, Object> pvSaved = moduleConfigService.getSavedPayload(projectId, "PV_STORAGE");
                if (Boolean.TRUE.equals(pvSaved.get("exists")) && pvSaved.get("config") instanceof Map) {
                    Map<String, Object> pvCfg = new LinkedHashMap<>((Map<String, Object>) pvSaved.get("config"));
                    pvCfg.put("hpConfig", hpCfgObj);
                    moduleConfigService.savePayload(projectId, "PV_STORAGE", pvCfg, null, username);
                }
            }
        }
        moduleConfigService.markModulesStale(
                projectId,
                Collections.singletonList("PV_STORAGE"),
                "热泵 12 时段策略配置已变更，建议重新执行光储仿真测算");
        return AjaxResult.success("热泵 12 时段策略与电费测算方案已保存");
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

    private void checkCategoryPermission(String rawCategory, String op) {
        if (rawCategory == null || rawCategory.trim().isEmpty()) {
            if (!permissionService.hasPermi("loadsim:raw:list") && !permissionService.hasPermi("loadsim:pvstorage:view")) {
                throw new AccessDeniedException("当前账号缺少查看全部分类数据集的权限！");
            }
            return;
        }
        String cat = rawCategory.trim().toUpperCase(Locale.ROOT);
        if ("ELECTRIC_ALL".equals(cat)) {
            if (!permissionService.hasPermi("loadsim:raw:list") && !permissionService.hasPermi("loadsim:pvstorage:view")) {
                throw new AccessDeniedException("缺少电力负荷数据集查看权限！");
            }
            return;
        }
        String norm = datasetService.normalizeCategory(cat);
        if (LoadCategorizedDataset.CAT_HEAT_PUMP.equals(norm)) {
            if ("REMOVE".equals(op)) {
                if (!permissionService.hasPermi("loadsim:heatpump:remove")) {
                    throw new AccessDeniedException("缺少热泵数据集删除权限 (loadsim:heatpump:remove)！");
                }
            } else if ("EDIT".equals(op)) {
                if (!permissionService.hasPermi("loadsim:heatpump:edit") && !permissionService.hasPermi("loadsim:pvstorage:exec")) {
                    throw new AccessDeniedException("缺少热泵数据集编辑权限！");
                }
            } else {
                if (!permissionService.hasPermi("loadsim:heatpump:view") && !permissionService.hasPermi("loadsim:pvstorage:view")) {
                    throw new AccessDeniedException("缺少热泵数据集查看权限！");
                }
            }
        } else if (LoadCategorizedDataset.CAT_PV_BASELINE.equals(norm)) {
            if ("REMOVE".equals(op)) {
                if (!permissionService.hasPermi("loadsim:pvdata:remove")) {
                    throw new AccessDeniedException("缺少光伏出力数据集删除权限 (loadsim:pvdata:remove)！");
                }
            } else if ("EDIT".equals(op)) {
                if (!permissionService.hasPermi("loadsim:pvdata:edit") && !permissionService.hasPermi("loadsim:pvstorage:exec")) {
                    throw new AccessDeniedException("缺少光伏出力数据集编辑权限！");
                }
            } else {
                if (!permissionService.hasPermi("loadsim:pvdata:view") && !permissionService.hasPermi("loadsim:pvstorage:view")) {
                    throw new AccessDeniedException("缺少光伏出力数据集查看权限！");
                }
            }
        } else {
            if ("REMOVE".equals(op)) {
                if (!permissionService.hasPermi("loadsim:raw:remove")) {
                    throw new AccessDeniedException("缺少电力负荷数据集删除权限 (loadsim:raw:remove)！");
                }
            } else if ("EDIT".equals(op)) {
                if (!permissionService.hasPermi("loadsim:raw:import") && !permissionService.hasPermi("loadsim:pvstorage:exec")) {
                    throw new AccessDeniedException("缺少电力负荷数据集编辑权限！");
                }
            } else {
                if (!permissionService.hasPermi("loadsim:raw:list") && !permissionService.hasPermi("loadsim:pvstorage:view")) {
                    throw new AccessDeniedException("缺少电力负荷数据集查看权限！");
                }
            }
        }
    }

    private Map<String, Object> syncDatasetToRawMeterBatchInternal(LoadCategorizedDataset ds, String targetDateStr) {
        List<Double> series = ds.getSeries();
        if (series == null || series.isEmpty()) {
            throw new IllegalArgumentException("数据集序列为空，无法同步为表计批次！");
        }
        List<String> timestamps = ds.getTimestamps();
        List<LoadRawData> rows = new ArrayList<>();
        LocalDate baseDate = (targetDateStr != null && !targetDateStr.trim().isEmpty())
                ? LocalDate.parse(targetDateStr.trim())
                : LocalDate.of(2026, 7, 21);

        if (timestamps != null && timestamps.size() == series.size()) {
            for (int i = 0; i < series.size(); i++) {
                String ts = timestamps.get(i);
                LocalDate date = baseDate;
                int hour = i % 24;
                if (ts != null && ts.length() >= 10) {
                    try {
                        date = LocalDate.parse(ts.substring(0, 10));
                        if (ts.length() >= 13) {
                            hour = Integer.parseInt(ts.substring(11, 13));
                        }
                    } catch (Exception ignored) {
                    }
                }
                LoadRawData r = new LoadRawData();
                r.setDataDate(date);
                r.setHourIndex(hour);
                r.setTimePoint(String.format("%02d:00", hour));
                r.setSampleMode("光储上传同步");
                double val = series.get(i) != null ? series.get(i) : 0.0;
                r.setActivePower(BigDecimal.valueOf(val).setScale(6, RoundingMode.HALF_UP));
                r.setReactivePower(BigDecimal.valueOf(val * 0.15).setScale(6, RoundingMode.HALF_UP));
                r.setSampleCount(1);
                rows.add(r);
            }
        } else {
            // 若无显式时间戳：24 点按单日写入，多日按连续日期写入（最多提取前 365 天）
            int limit = Math.min(series.size(), 8760);
            LocalDate startDate = (limit >= 8760) ? LocalDate.of(2026, 1, 1) : baseDate;
            for (int i = 0; i < limit; i++) {
                int dayOffset = i / 24;
                int hour = i % 24;
                LocalDate date = startDate.plusDays(dayOffset);
                if (date.isLeapYear() && date.getMonthValue() == 2 && date.getDayOfMonth() == 29 && limit == 8760) {
                    date = date.plusDays(1);
                }
                LoadRawData r = new LoadRawData();
                r.setDataDate(date);
                r.setHourIndex(hour);
                r.setTimePoint(String.format("%02d:00", hour));
                r.setSampleMode("光储上传同步");
                double val = series.get(i) != null ? series.get(i) : 0.0;
                r.setActivePower(BigDecimal.valueOf(val).setScale(6, RoundingMode.HALF_UP));
                r.setReactivePower(BigDecimal.valueOf(val * 0.15).setScale(6, RoundingMode.HALF_UP));
                r.setSampleCount(1);
                rows.add(r);
            }
        }

        String meterCode = "DS_ELEC_" + ds.getDatasetId();
        Object batch = rawImportService.saveBatchAndRows(
                ds.getProjectId(),
                ds.getFileName() != null ? ds.getFileName() : ds.getDatasetName(),
                meterCode,
                ds.getDatasetName(),
                "由分类电力数据集 #" + ds.getDatasetId() + " 同步",
                rows);
        Map<String, Object> agg = aggregationService.aggregateProjectSameTimePoints(ds.getProjectId());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("batch", batch);
        res.put("aggregationSummary", agg);
        return res;
    }
}
