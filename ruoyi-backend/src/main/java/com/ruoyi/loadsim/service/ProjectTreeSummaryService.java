package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.license.ExcelWatermarkHelper;
import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadProjectModuleConfig;
import com.ruoyi.loadsim.domain.LoadSimTask;
import com.ruoyi.loadsim.mapper.LoadProjectModuleConfigMapper;
import com.ruoyi.loadsim.mapper.LoadSimTaskMapper;
import com.ruoyi.loadsim.pvstorage.domain.HeatPumpStrategyConfig;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageHourlyRow;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationResult;
import com.ruoyi.loadsim.pvstorage.domain.TouTariffConfig;
import com.ruoyi.loadsim.pvstorage.service.engine.PvEss8760EngineService;
import com.ruoyi.security.PermissionService;
import com.ruoyi.security.ProjectAccessService;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * 项目树级聚合统计与总表导出服务：
 * 支持以树中任意目录/项目节点为根，向下归集光伏测算、屋面光伏评估与8760基础负荷数据，
 * 生成层级小计、总计、12月合并、24小时典型日合并、365天合并与多Sheet总表导出。
 */
@Service
public class ProjectTreeSummaryService {

    private final LoadProjectService projectService;
    private final LoadProjectModuleConfigMapper moduleConfigMapper;
    private final LoadProjectModuleConfigService moduleConfigService;
    private final LoadSimTaskMapper simTaskMapper;
    private final PvEss8760EngineService pvEssEngineService;
    private final PermissionService permissionService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private ProjectAccessService projectAccessService;

    @Autowired(required = false)
    private CategorizedDatasetService categorizedDatasetService;

    @Autowired(required = false)
    private CoreRuntime coreRuntime;

    public ProjectTreeSummaryService(
            LoadProjectService projectService,
            LoadProjectModuleConfigMapper moduleConfigMapper,
            LoadProjectModuleConfigService moduleConfigService,
            LoadSimTaskMapper simTaskMapper,
            PvEss8760EngineService pvEssEngineService,
            PermissionService permissionService,
            ObjectMapper objectMapper) {
        this.projectService = projectService;
        this.moduleConfigMapper = moduleConfigMapper;
        this.moduleConfigService = moduleConfigService;
        this.simTaskMapper = simTaskMapper;
        this.pvEssEngineService = pvEssEngineService;
        this.permissionService = permissionService;
        this.objectMapper = objectMapper;
    }

    /**
     * 执行树级合并统计（可选对仅保存配置、缺少结果或过期(stale)的节点进行补算）
     */
    public Map<String, Object> executeTreeSummary(
            Long projectId,
            Integer simYear,
            Boolean onlyCalculated,
            Boolean recalcMissing,
            List<Long> selectedProjectIds) {
        return executeTreeSummary(projectId, simYear, onlyCalculated, recalcMissing, selectedProjectIds, "INDEPENDENT_SUM");
    }

    public Map<String, Object> executeTreeSummary(
            Long projectId,
            Integer simYear,
            Boolean onlyCalculated,
            Boolean recalcMissing,
            List<Long> selectedProjectIds,
            String aggregationMode) {

        validateSummaryScopeAccess(projectId, selectedProjectIds);
        if (Boolean.TRUE.equals(recalcMissing)) {
            if (!permissionService.hasPermi("loadsim:pvstorage:exec")) {
                throw new AccessDeniedException("当前账号缺少光储仿真执行权限 (loadsim:pvstorage:exec)，禁止触发缺失项目补算！");
            }
            recalculateMissingPvStorage(projectId, simYear, selectedProjectIds);
        }
        return getTreeSummary(projectId, simYear, onlyCalculated, selectedProjectIds, aggregationMode);
    }

    /**
     * 查询指定树节点及下属子树的聚合统计视图
     */
    public Map<String, Object> getTreeSummary(
            Long projectId,
            Integer simYear,
            Boolean onlyCalculated,
            List<Long> selectedProjectIds) {
        return getTreeSummary(projectId, simYear, onlyCalculated, selectedProjectIds, "INDEPENDENT_SUM");
    }

    public Map<String, Object> getTreeSummary(
            Long projectId,
            Integer simYear,
            Boolean onlyCalculated,
            List<Long> selectedProjectIds,
            String aggregationMode) {

        validateSummaryScopeAccess(projectId, selectedProjectIds);
        String cleanMode = normalizeAggregationMode(aggregationMode);
        SummaryBundle bundle = computeBundle(projectId, simYear, Boolean.TRUE.equals(onlyCalculated), selectedProjectIds, cleanMode);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rootProjectId", bundle.rootNode.project.getProjectId());
        out.put("rootProjectName", bundle.rootNode.project.getProjectName());
        out.put("rootNodeType", bundle.rootNode.project.getNodeType());
        out.put("simYearFilter", simYear);
        out.put("onlyCalculated", Boolean.TRUE.equals(onlyCalculated));
        out.put("aggregationMode", cleanMode);
        out.put("staleNodeCount", bundle.rootNode.rollup.staleNodeCount);
        out.put("parkBusMetrics", bundle.parkBusMetrics);
        out.put("rootSummary", bundle.rootNode.toSummaryMap(false));
        out.put("treeNodes", Collections.singletonList(bundle.rootNode.toSummaryMap(true)));

        List<Map<String, Object>> flatList = new ArrayList<>();
        List<Map<String, Object>> leafList = new ArrayList<>();
        List<Map<String, Object>> groupList = new ArrayList<>();
        for (NodeEntry entry : bundle.flatNodes) {
            Map<String, Object> rowMap = entry.toSummaryMap(false);
            flatList.add(rowMap);
            if (entry.isGroup()) {
                groupList.add(rowMap);
            } else {
                leafList.add(rowMap);
            }
        }
        out.put("flatNodes", flatList);
        out.put("leafProjects", leafList);
        out.put("groupSummaries", groupList);
        out.put("monthlyMerged", bundle.monthlyMerged);
        out.put("typicalDay24hMerged", bundle.typicalDay24hMerged);
        out.put("daily365Merged", bundle.daily365Merged);
        return out;
    }

    /**
     * 导出树级合并统计总表 Excel (.xlsx)
     */
    public byte[] exportTreeSummaryExcel(
            Long projectId,
            Integer simYear,
            Boolean onlyCalculated,
            Boolean includeHourly8760,
            List<Long> selectedProjectIds) throws Exception {
        return exportTreeSummaryExcel(projectId, simYear, onlyCalculated, includeHourly8760, selectedProjectIds, "INDEPENDENT_SUM");
    }

    public byte[] exportTreeSummaryExcel(
            Long projectId,
            Integer simYear,
            Boolean onlyCalculated,
            Boolean includeHourly8760,
            List<Long> selectedProjectIds,
            String aggregationMode) throws Exception {

        validateSummaryScopeAccess(projectId, selectedProjectIds);
        String cleanMode = normalizeAggregationMode(aggregationMode);
        SummaryBundle bundle = computeBundle(projectId, simYear, Boolean.TRUE.equals(onlyCalculated), selectedProjectIds, cleanMode);

        try (SXSSFWorkbook wb = new SXSSFWorkbook(500);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            StylePalette styles = createStylePalette(wb);
            writeTreeMasterSheet(wb, styles, bundle, simYear);
            writePvCombinedSheet(wb, styles, bundle);
            writeMonthlyMergedSheet(wb, styles, bundle);
            writeTypicalDay24hSheet(wb, styles, bundle);
            writeDaily365Sheet(wb, styles, bundle);
            writeGroupComparisonSheet(wb, styles, bundle);

            if (Boolean.TRUE.equals(includeHourly8760)) {
                writeMergedHourly8760Sheet(wb, styles, bundle, simYear);
            }

            ExcelWatermarkHelper.apply(wb, coreRuntime);
            wb.write(bos);
            wb.dispose();
            return bos.toByteArray();
        }
    }

    private String normalizeAggregationMode(String raw) {
        if (raw != null && "UNIFIED_PARK_BUS".equalsIgnoreCase(raw.trim())) {
            return "UNIFIED_PARK_BUS";
        }
        return "INDEPENDENT_SUM";
    }

    private void validateSummaryScopeAccess(Long projectId, List<Long> selectedProjectIds) {
        if (projectAccessService == null || projectAccessService.isUnrestricted()) {
            return;
        }
        if (projectId != null && projectId > 0L) {
            projectAccessService.checkCanViewTreeOrSummaryNode(projectId);
        }
        if (selectedProjectIds != null) {
            for (Long sid : selectedProjectIds) {
                if (sid != null && sid > 0L && !projectAccessService.canAccessProject(sid)) {
                    throw new AccessDeniedException("当前账号未获授权访问指定的子项目 ID: " + sid);
                }
            }
        }
    }

    // ==================== 缺失/过期项目自动补算 ====================

    private void recalculateMissingPvStorage(Long rootProjectId, Integer simYear, List<Long> selectedProjectIds) {
        List<LoadProject> subtree = projectService.getSubtreePreOrder(rootProjectId);
        Set<Long> selectedSet = toIdSet(selectedProjectIds);
        List<Long> ids = new ArrayList<>();
        for (LoadProject p : subtree) {
            if (!p.isGroupNode()
                    && (projectAccessService == null || projectAccessService.canAccessProject(p.getProjectId()))
                    && (selectedSet.isEmpty() || selectedSet.contains(p.getProjectId()))) {
                ids.add(p.getProjectId());
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        List<LoadProjectModuleConfig> configs = moduleConfigMapper.selectList(
                new LambdaQueryWrapper<LoadProjectModuleConfig>()
                        .in(LoadProjectModuleConfig::getProjectId, ids)
                        .in(LoadProjectModuleConfig::getModuleKey, Arrays.asList("PV_STORAGE", "ROOFTOP_PV")));

        Map<Long, LoadProjectModuleConfig> pvCfgByPid = new HashMap<>();
        Map<Long, LoadProjectModuleConfig> roofCfgByPid = new HashMap<>();
        for (LoadProjectModuleConfig mc : configs) {
            if ("PV_STORAGE".equalsIgnoreCase(mc.getModuleKey())) {
                pvCfgByPid.put(mc.getProjectId(), mc);
            } else if ("ROOFTOP_PV".equalsIgnoreCase(mc.getModuleKey())) {
                roofCfgByPid.put(mc.getProjectId(), mc);
            }
        }
        Set<Long> hasSimTaskPids = new HashSet<>();
        for (LoadSimTask t : simTaskMapper.selectList(
                new LambdaQueryWrapper<LoadSimTask>().in(LoadSimTask::getProjectId, ids))) {
            hasSimTaskPids.add(t.getProjectId());
        }

        String username = resolveCurrentUsername();
        for (Long pid : ids) {
            LoadProjectModuleConfig mc = pvCfgByPid.get(pid);
            if (mc != null && mc.getConfigJson() != null && !mc.getConfigJson().trim().isEmpty()) {
                boolean missingRes = mc.getResultJson() == null || mc.getResultJson().trim().isEmpty();
                boolean isStale = Integer.valueOf(1).equals(mc.getStaleFlag());
                Map<String, Object> cfgMap;
                try {
                    cfgMap = asMap(objectMapper.readValue(mc.getConfigJson(), Object.class));
                } catch (Exception e) {
                    continue;
                }
                Map<String, Object> formMap = cfgMap.get("form") instanceof Map ? asMap(cfgMap.get("form")) : cfgMap;
                Integer cfgYear = asInteger(formMap.get("simYear"), null);
                boolean yearMismatch = simYear != null && !Objects.equals(simYear, cfgYear);
                if (!missingRes && !isStale && !yearMismatch) {
                    continue;
                }
                try {
                    if (simYear != null) {
                        if (cfgMap.get("form") instanceof Map) {
                            Map<String, Object> mutableForm = new LinkedHashMap<>(formMap);
                            mutableForm.put("simYear", simYear);
                            Map<String, Object> mutableCfg = new LinkedHashMap<>(cfgMap);
                            mutableCfg.put("form", mutableForm);
                            cfgMap = mutableCfg;
                        } else {
                            Map<String, Object> mutableCfg = new LinkedHashMap<>(cfgMap);
                            mutableCfg.put("simYear", simYear);
                            cfgMap = mutableCfg;
                        }
                    }
                    PvStorageSimulationRequest req = buildRequestFromSavedConfig(pid, cfgMap, simYear, false);
                    PvStorageSimulationResult res = pvEssEngineService.simulate(req);
                    moduleConfigService.savePayload(pid, "PV_STORAGE", cfgMap, res, username);
                } catch (Exception ignored) {
                }
            } else if (roofCfgByPid.containsKey(pid) || hasSimTaskPids.contains(pid)) {
                // 对已完成屋面光伏评估或 8760 基础负荷模拟、但尚未保存光储测算记录的项目自动初始化并补算
                try {
                    PvStorageSimulationRequest req = new PvStorageSimulationRequest();
                    req.setProjectId(pid);
                    req.setSimYear(simYear != null ? simYear : 2026);
                    double recCap = 187.0;
                    LoadProjectModuleConfig roofMc = roofCfgByPid.get(pid);
                    if (roofMc != null && roofMc.getResultJson() != null && !roofMc.getResultJson().trim().isEmpty()) {
                        Map<String, Object> roofRes = parseJsonMap(roofMc.getResultJson());
                        double roofRec = asDouble(roofRes.get("recommendedCapacityKw"), 0.0);
                        if (roofRec > 0) {
                            recCap = roofRec;
                        }
                    }
                    req.setPvInstalledCap(recCap);
                    List<LoadCategorizedDataset> directPvList = categorizedDatasetService != null
                            ? categorizedDatasetService.listDatasets(pid, LoadCategorizedDataset.CAT_PV_BASELINE, false)
                            : Collections.emptyList();
                    if (!directPvList.isEmpty()) {
                        LoadCategorizedDataset pvDs = directPvList.get(0);
                        PvStorageSimulationRequest.SourceConfig pvSrc = new PvStorageSimulationRequest.SourceConfig("EXISTING_SERVICE");
                        pvSrc.setDatasetId(pvDs.getDatasetId());
                        req.setPvBaselineSource(pvSrc);
                        if (pvDs.getReferenceCapKw() != null && pvDs.getReferenceCapKw().doubleValue() > 0) {
                            req.setPvBaseCapRef(pvDs.getReferenceCapKw().doubleValue());
                        }
                    }
                    List<LoadCategorizedDataset> directHpList = categorizedDatasetService != null
                            ? categorizedDatasetService.listDatasets(pid, LoadCategorizedDataset.CAT_HEAT_PUMP, false)
                            : Collections.emptyList();
                    if (!directHpList.isEmpty()) {
                        LoadCategorizedDataset hpDs = directHpList.stream()
                                .filter(d -> Integer.valueOf(1).equals(d.getIsDefault()))
                                .findFirst()
                                .orElse(directHpList.get(0));
                        PvStorageSimulationRequest.SourceConfig hpSrc = new PvStorageSimulationRequest.SourceConfig("EXISTING_SERVICE");
                        hpSrc.setDatasetId(hpDs.getDatasetId());
                        req.setHeatPumpSource(hpSrc);
                    } else if (Boolean.TRUE.equals(moduleConfigService.getSavedPayload(pid, "HEAT_PUMP_CONFIG").get("exists"))) {
                        req.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("EXISTING_SERVICE"));
                    }
                    PvStorageSimulationResult res = pvEssEngineService.simulate(req);
                    Map<String, Object> autoForm = new LinkedHashMap<>();
                    autoForm.put("projectId", pid);
                    autoForm.put("simYear", req.getSimYear());
                    autoForm.put("pvInstalledCap", req.getPvInstalledCap());
                    autoForm.put("pvBaseCapRef", req.getPvBaseCapRef());
                    if (req.getPvBaselineSource() != null) {
                        autoForm.put("pvBaselineSource", req.getPvBaselineSource());
                    }
                    if (req.getHeatPumpSource() != null) {
                        autoForm.put("heatPumpSource", req.getHeatPumpSource());
                    }
                    autoForm.put("essMaxCapacity", req.getEssMaxCapacity());
                    autoForm.put("transformerPower", req.getTransformerPower());
                    moduleConfigService.savePayload(pid, "PV_STORAGE", Collections.singletonMap("form", autoForm), res, username);
                } catch (Exception ignored) {
                }
            }
        }
    }

    // ==================== 核心树级统计聚合计算 ====================

    private SummaryBundle computeBundle(
            Long rootProjectId,
            Integer simYear,
            boolean onlyCalculated,
            List<Long> selectedProjectIds,
            String aggregationMode) {

        List<LoadProject> tree = projectService.listProjectTree();
        if (tree.isEmpty()) {
            throw new IllegalArgumentException("系统中暂无任何项目节点！");
        }
        LoadProject rootProj = (rootProjectId == null || rootProjectId <= 0L)
                ? projectService.findDefaultRootNode(tree)
                : projectService.findNodeInTree(tree, rootProjectId);
        if (rootProj == null) {
            throw new IllegalArgumentException("未找到指定的树节点: " + rootProjectId);
        }

        List<Long> subtreeIds = new ArrayList<>();
        collectIds(rootProj, subtreeIds);

        // 批量读取所有模块配置与8760任务
        Map<Long, Map<String, LoadProjectModuleConfig>> moduleByProj = new HashMap<>();
        if (!subtreeIds.isEmpty()) {
            List<LoadProjectModuleConfig> configs = moduleConfigMapper.selectList(
                    new LambdaQueryWrapper<LoadProjectModuleConfig>()
                            .in(LoadProjectModuleConfig::getProjectId, subtreeIds)
                            .in(LoadProjectModuleConfig::getModuleKey, Arrays.asList("PV_STORAGE", "ROOFTOP_PV", "SCADA_CANVAS")));
            for (LoadProjectModuleConfig mc : configs) {
                moduleByProj.computeIfAbsent(mc.getProjectId(), k -> new HashMap<>())
                        .put(mc.getModuleKey().toUpperCase(), mc);
            }
        }

        Map<Long, LoadSimTask> latestSimTaskByProj = new HashMap<>();
        if (!subtreeIds.isEmpty()) {
            List<LoadSimTask> allTasks = simTaskMapper.selectList(
                    new LambdaQueryWrapper<LoadSimTask>()
                            .in(LoadSimTask::getProjectId, subtreeIds)
                            .orderByDesc(LoadSimTask::getTaskId));
            for (LoadSimTask task : allTasks) {
                Long pid = task.getProjectId();
                if (!latestSimTaskByProj.containsKey(pid)) {
                    if (simYear == null || Objects.equals(simYear, task.getSimYear())) {
                        latestSimTaskByProj.put(pid, task);
                    }
                }
            }
        }

        Set<Long> selectedSet = toIdSet(selectedProjectIds);
        NodeEntry rootEntry = buildNodeEntryTree(
                rootProj, 0, simYear, onlyCalculated, selectedSet, moduleByProj, latestSimTaskByProj);

        if (rootEntry == null) {
            // 若过滤后根节点为空，则保留空结构根节点避免 NPE
            rootEntry = createEmptyEntry(rootProj, 0);
        }

        // 合并月度、24h典型日、365天逐日曲线（跨年份按 MM-dd 对齐避免翻倍错行）
        List<NodeEntry> flatNodes = new ArrayList<>();
        collectNodeEntriesPreOrder(rootEntry, flatNodes);

        int displayYear = (simYear != null && simYear > 0) ? simYear : resolveDominantYear(flatNodes, rootProj.getDefaultYear());
        double[][] monthlyAcc = new double[13][14];
        double[][] hourly24Acc = new double[24][9];
        Map<String, double[]> daily365Acc = new TreeMap<>();
        Map<String, Integer> daily365Month = new HashMap<>();
        Map<String, String> daily365Type = new HashMap<>();

        for (NodeEntry entry : flatNodes) {
            if (!entry.includedInAggregation || entry.ownPvResultMap == null) {
                continue;
            }
            accumulateMonthly(entry.ownPvResultMap, monthlyAcc);
            accumulateTypicalDay24h(entry.ownPvResultMap, hourly24Acc);
            accumulateDaily365(entry.ownPvResultMap, daily365Acc, daily365Month, daily365Type);
        }

        Map<String, Object> parkBusMetrics = computeParkBusAndCoincidentMetrics(
                rootEntry, flatNodes, simYear, aggregationMode);

        SummaryBundle bundle = new SummaryBundle();
        bundle.rootNode = rootEntry;
        bundle.flatNodes = flatNodes;
        bundle.moduleByProj = moduleByProj;
        bundle.aggregationMode = aggregationMode;
        bundle.parkBusMetrics = parkBusMetrics;
        bundle.monthlyMerged = buildMonthlyMergedRows(monthlyAcc);
        bundle.typicalDay24hMerged = buildTypicalDay24hRows(hourly24Acc);
        bundle.daily365Merged = buildDaily365Rows(daily365Acc, daily365Month, daily365Type, displayYear);
        return bundle;
    }

    private int resolveDominantYear(List<NodeEntry> flatNodes, Integer fallbackYear) {
        for (NodeEntry entry : flatNodes) {
            if (entry.includedInAggregation && entry.pvSimYear != null) {
                return entry.pvSimYear;
            }
        }
        return (fallbackYear != null && fallbackYear > 0) ? fallbackYear : 2026;
    }

    private Map<String, Object> computeParkBusAndCoincidentMetrics(
            NodeEntry rootEntry,
            List<NodeEntry> flatNodes,
            Integer simYear,
            String aggregationMode) {

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("aggregationMode", aggregationMode);

        List<NodeEntry> includedLeaves = new ArrayList<>();
        for (NodeEntry entry : flatNodes) {
            if (entry.includedInAggregation && !entry.isGroup() && entry.ownPvConfigMap != null) {
                includedLeaves.add(entry);
            }
        }
        if (includedLeaves.isEmpty()) {
            out.put("evaluatedLeafCount", 0);
            return out;
        }
        // 为避免树下规模过大造成查询耗时，仅在统一母线模式或子项目数 <= 24 时执行 8760 同时率与余电互济计算
        boolean isUnified = "UNIFIED_PARK_BUS".equalsIgnoreCase(aggregationMode);
        if (!isUnified && includedLeaves.size() > 24) {
            out.put("evaluatedLeafCount", 0);
            return out;
        }

        final int hours = 8760;
        double[] parkLoad = new double[hours];
        double[] parkPvGen = new double[hours];
        double[] sumLeafDirect = new double[hours];
        double[] sumLeafPvToEss = new double[hours];
        double[] sumLeafEssDischarge = new double[hours];

        double sumIndPeakLoadKw = 0.0;
        double totalTransformerKw = 0.0;
        double indDirectKwh = 0.0;
        double indPvGenKwh = 0.0;
        double indPvToEssKwh = 0.0;
        double indGridBuyKwh = 0.0;
        double indCurtailKwh = 0.0;
        int evaluatedCount = 0;

        for (NodeEntry entry : includedLeaves) {
            try {
                Integer targetYear = simYear != null ? simYear : entry.pvSimYear;
                PvStorageSimulationRequest req = buildRequestFromSavedConfig(
                        entry.project.getProjectId(), entry.ownPvConfigMap, targetYear, true);
                PvStorageSimulationResult res = pvEssEngineService.simulate(req);
                List<PvStorageHourlyRow> rows = res != null ? res.getHourlyRows() : null;
                if (rows == null || rows.isEmpty()) {
                    continue;
                }
                evaluatedCount++;
                totalTransformerKw += Math.max(0.0, entry.own.transformerPowerKw);
                double leafPeak = 0.0;
                int limit = Math.min(hours, rows.size());
                for (int t = 0; t < limit; t++) {
                    PvStorageHourlyRow row = rows.get(t);
                    double ld = row.getTotalLoad();
                    if (ld > leafPeak) {
                        leafPeak = ld;
                    }
                    parkLoad[t] += ld;
                    parkPvGen[t] += row.getPvPower();
                    sumLeafDirect[t] += row.getPvDirectToLoad();
                    sumLeafPvToEss[t] += row.getPvToEssCharge();
                    sumLeafEssDischarge[t] += (row.getOverloadEssDischarge() + row.getPeakArbitrageEssDischarge());

                    indPvGenKwh += row.getPvPower();
                    indDirectKwh += row.getPvDirectToLoad();
                    indPvToEssKwh += row.getPvToEssCharge();
                    indGridBuyKwh += row.getGridActualSupply();
                    indCurtailKwh += row.getPvCurtailment();
                }
                sumIndPeakLoadKw += leafPeak;
            } catch (Exception ignored) {
            }
        }

        if (evaluatedCount == 0) {
            out.put("evaluatedLeafCount", 0);
            return out;
        }

        double coincidentPeakLoadKw = 0.0;
        double unifiedDirectKwh = 0.0;
        double unifiedPvToEssKwh = 0.0;
        double unifiedCurtailKwh = 0.0;
        double unifiedGridBuyKwh = 0.0;
        double interProjectMutualPvKwh = 0.0;
        int coincidentOverloadHours = 0;

        for (int t = 0; t < hours; t++) {
            if (parkLoad[t] > coincidentPeakLoadKw) {
                coincidentPeakLoadKw = parkLoad[t];
            }
            double parkDir = Math.min(parkPvGen[t], parkLoad[t]);
            double pvRem = Math.max(0.0, parkPvGen[t] - parkDir);
            double ldRem = Math.max(0.0, parkLoad[t] - parkDir);
            double pvToEss = Math.min(pvRem, sumLeafPvToEss[t]);
            double curtail = Math.max(0.0, pvRem - pvToEss);
            double essOut = Math.min(ldRem, sumLeafEssDischarge[t]);
            double gridBuy = Math.max(0.0, ldRem - essOut);

            unifiedDirectKwh += parkDir;
            unifiedPvToEssKwh += pvToEss;
            unifiedCurtailKwh += curtail;
            unifiedGridBuyKwh += gridBuy;
            interProjectMutualPvKwh += Math.max(0.0, parkDir - sumLeafDirect[t]);
            if (totalTransformerKw > 0.0 && gridBuy > totalTransformerKw) {
                coincidentOverloadHours++;
            }
        }

        double coincidenceFactor = sumIndPeakLoadKw > 1e-6 ? (coincidentPeakLoadKw / sumIndPeakLoadKw) : 1.0;
        double unifiedSelfUseKwh = unifiedDirectKwh + unifiedPvToEssKwh;
        double unifiedSelfUseRate = indPvGenKwh > 1e-6 ? (unifiedSelfUseKwh / indPvGenKwh * 100.0) : 0.0;
        double indSelfUseRate = indPvGenKwh > 1e-6 ? ((indDirectKwh + indPvToEssKwh) / indPvGenKwh * 100.0) : 0.0;

        rootEntry.rollup.sumIndividualPeakLoadKw = sumIndPeakLoadKw;
        rootEntry.rollup.coincidentPeakLoadKw = coincidentPeakLoadKw;
        rootEntry.rollup.coincidenceFactor = coincidenceFactor;
        rootEntry.rollup.coincidentOverloadHours = coincidentOverloadHours;

        out.put("evaluatedLeafCount", evaluatedCount);
        out.put("sumIndividualPeakLoadKw", round2(sumIndPeakLoadKw));
        out.put("coincidentPeakLoadKw", round2(coincidentPeakLoadKw));
        out.put("coincidenceFactor", round4(coincidenceFactor));
        out.put("coincidentOverloadHours", coincidentOverloadHours);
        out.put("totalTransformerCapKw", round2(totalTransformerKw));
        out.put("independentPvSelfUseKwh", round2(indDirectKwh + indPvToEssKwh));
        out.put("independentPvSelfUseRate", round2(indSelfUseRate));
        out.put("independentCurtailmentKwh", round2(indCurtailKwh));
        out.put("independentGridBuyKwh", round2(indGridBuyKwh));
        out.put("unifiedBusDirectKwh", round2(unifiedDirectKwh));
        out.put("unifiedBusSelfUseKwh", round2(unifiedSelfUseKwh));
        out.put("unifiedBusSelfUseRate", round2(unifiedSelfUseRate));
        out.put("unifiedBusCurtailmentKwh", round2(unifiedCurtailKwh));
        out.put("unifiedBusGridBuyKwh", round2(unifiedGridBuyKwh));
        out.put("interProjectMutualPvKwh", round2(interProjectMutualPvKwh));
        return out;
    }

    private NodeEntry buildNodeEntryTree(
            LoadProject proj,
            int depth,
            Integer simYear,
            boolean onlyCalculated,
            Set<Long> selectedSet,
            Map<Long, Map<String, LoadProjectModuleConfig>> moduleByProj,
            Map<Long, LoadSimTask> latestSimTaskByProj) {

        NodeEntry entry = createEmptyEntry(proj, depth);
        Map<String, LoadProjectModuleConfig> mods = moduleByProj.getOrDefault(proj.getProjectId(), Collections.emptyMap());
        LoadSimTask simTask = latestSimTaskByProj.get(proj.getProjectId());

        // 提取当前节点自身数据（GROUP 节点通常自身无模块数据，但若存在也可兼容读取）
        populateOwnMetrics(entry, proj, mods, simTask, simYear);

        boolean selfAuthorized = projectAccessService == null || projectAccessService.canAccessProject(proj.getProjectId());
        boolean selfSelected = selectedSet.isEmpty() || selectedSet.contains(proj.getProjectId());
        boolean selfHasCalc = entry.own.pvCalculatedCount > 0 || entry.own.rooftopCalculatedCount > 0;
        boolean includeSelf = !entry.isGroup() && selfAuthorized && selfSelected && (!onlyCalculated || selfHasCalc);
        entry.includedInAggregation = includeSelf;

        List<LoadProject> children = proj.getChildren() != null ? proj.getChildren() : Collections.emptyList();
        for (LoadProject child : children) {
            NodeEntry childEntry = buildNodeEntryTree(
                    child, depth + 1, simYear, onlyCalculated, selectedSet, moduleByProj, latestSimTaskByProj);
            if (childEntry != null) {
                entry.children.add(childEntry);
            }
        }

        // 计算 rollup = 自身(若纳入) + 所有子节点 rollup
        entry.rollup = new SummaryMetrics();
        if (includeSelf) {
            entry.rollup.addFrom(entry.own);
        }
        for (NodeEntry c : entry.children) {
            entry.rollup.addFrom(c.rollup);
        }
        entry.rollup.recomputeRatios();

        // 若启用了过滤且既不是包含的叶子节点、也没有任何子节点保留，则从树中裁剪该空分支（根节点除外）
        if (depth > 0 && !includeSelf && entry.children.isEmpty()) {
            if (onlyCalculated || !selectedSet.isEmpty()) {
                return null;
            }
        }
        return entry;
    }

    private NodeEntry createEmptyEntry(LoadProject proj, int depth) {
        NodeEntry entry = new NodeEntry();
        entry.project = proj;
        entry.depth = depth;
        entry.own = new SummaryMetrics();
        entry.rollup = new SummaryMetrics();
        return entry;
    }

    private void populateOwnMetrics(
            NodeEntry entry,
            LoadProject proj,
            Map<String, LoadProjectModuleConfig> mods,
            LoadSimTask simTask,
            Integer simYearFilter) {

        SummaryMetrics m = entry.own;
        m.totalNodes = 1;
        if (entry.isGroup()) {
            m.groupCount = 1;
            return;
        }
        m.projectCount = 1;

        // 基础负荷 & 8760 模拟统计
        m.batchCount = proj.getBatchCount() != null ? proj.getBatchCount() : 0L;
        m.aggregatedDayCount = proj.getAggregatedDayCount() != null ? proj.getAggregatedDayCount() : 0L;
        m.simTaskCount = proj.getSimTaskCount() != null ? proj.getSimTaskCount() : 0L;
        if (simTask != null) {
            m.simTaskProjectCount = 1;
            entry.simTaskId = simTask.getTaskId();
            entry.simTaskYear = simTask.getSimYear();
            entry.simAlgorithmCode = simTask.getAlgorithmCode();
            m.simTotalActiveEnergyWh = simTask.getTotalActiveEnergy() != null ? simTask.getTotalActiveEnergy().doubleValue() : 0.0;
            m.simPeakActivePowerSumW = simTask.getPeakActivePower() != null ? simTask.getPeakActivePower().doubleValue() : 0.0;
        }

        // 组态画布
        if (mods.containsKey("SCADA_CANVAS")) {
            m.scadaConfiguredCount = 1;
        }

        // 混凝土屋面光伏评估 (ROOFTOP_PV)
        LoadProjectModuleConfig roofCfg = mods.get("ROOFTOP_PV");
        if (roofCfg != null) {
            entry.rooftopStale = Integer.valueOf(1).equals(roofCfg.getStaleFlag());
            entry.rooftopStaleReason = roofCfg.getStaleReason();
            Map<String, Object> cfg = parseJsonMap(roofCfg.getConfigJson());
            Map<String, Object> form = cfg.get("form") instanceof Map ? asMap(cfg.get("form")) : cfg;
            Map<String, Object> res = parseJsonMap(roofCfg.getResultJson());
            Integer roofYear = asInteger(form.get("simYear"), proj.getDefaultYear());
            if (simYearFilter == null || Objects.equals(simYearFilter, roofYear)) {
                entry.rooftopUpdateTime = roofCfg.getUpdateTime();
                entry.roofLengthEwM = asDouble(res.get("roofLengthEwM"), asDouble(form.get("roofLengthEw"), 0.0));
                entry.roofWidthNsM = asDouble(res.get("roofWidthNsM"), asDouble(form.get("roofWidthNs"), 0.0));
                entry.roofLimitingFactorLabel = asString(res.get("limitingFactorLabel"), "");
                entry.buildingConsumptionType = asString(form.get("buildingConsumptionType"), "");
                if (!res.isEmpty()) {
                    m.rooftopCalculatedCount = 1;
                    m.roofTheoreticalModuleCount = asInt(res.get("theoreticalModuleCount"), 0);
                    m.roofObstacleDeductionCount = asInt(res.get("obstacleDeductionCount"), 0);
                    m.roofPhysicalModuleCount = asInt(res.get("physicalModuleCount"), 0);
                    m.roofPhysicalCapacityKw = asDouble(res.get("physicalCapacityKw"), 0.0);
                    m.roofRecommendedModuleCount = asInt(res.get("recommendedModuleCount"), 0);
                    m.roofRecommendedCapacityKw = asDouble(res.get("recommendedCapacityKw"), 0.0);
                    m.roofConsumptionLimitKw = asDouble(res.get("consumptionLimitKw"), 0.0);
                }
            }
        }

        // 光伏情况测算 (PV_STORAGE)
        LoadProjectModuleConfig pvCfg = mods.get("PV_STORAGE");
        if (pvCfg != null) {
            entry.pvStale = Integer.valueOf(1).equals(pvCfg.getStaleFlag());
            entry.pvStaleReason = pvCfg.getStaleReason();
            Map<String, Object> cfg = parseJsonMap(pvCfg.getConfigJson());
            Map<String, Object> form = cfg.get("form") instanceof Map ? asMap(cfg.get("form")) : cfg;
            Map<String, Object> res = parseJsonMap(pvCfg.getResultJson());
            Integer pvYear = asInteger(form.get("simYear"), proj.getDefaultYear());
            if (simYearFilter == null || Objects.equals(simYearFilter, pvYear)) {
                m.pvConfiguredCount = 1;
                entry.pvStorageUpdateTime = pvCfg.getUpdateTime();
                entry.pvSimYear = pvYear;
                entry.ownPvConfigMap = cfg;

                Map<String, Object> pvMods = asMap(cfg.get("pvModules"));
                m.pvModuleCount = extractPvModuleCount(pvMods);
                m.pvInstalledCapKw = asDouble(form.get("pvInstalledCap"), 0.0);
                m.essMaxCapacityKwh = asDouble(form.get("essMaxCapacity"), 0.0);
                m.transformerPowerKw = asDouble(form.get("transformerPower"), 0.0);

                Map<String, Object> baseSrc = asMap(form.get("baseLoadSource"));
                Map<String, Object> hpSrc = asMap(form.get("heatPumpSource"));
                entry.baseLoadSourceMode = asString(baseSrc.get("sourceMode"), "");
                entry.heatPumpSourceMode = asString(hpSrc.get("sourceMode"), "");

                if (!res.isEmpty()) {
                    m.pvCalculatedCount = 1;
                    entry.ownPvResultMap = res;
                    Map<String, Object> kpi = asMap(res.get("kpi"));
                    m.totalBaseLoadKwh = asDouble(kpi.get("totalBaseLoadKwh"), 0.0);
                    m.totalHeatPumpKwh = asDouble(kpi.get("totalHeatPumpKwh"), 0.0);
                    m.totalOtherLoadKwh = asDouble(kpi.get("totalOtherLoadKwh"), 0.0);
                    m.totalLoadKwh = asDouble(kpi.get("totalLoadKwh"), 0.0);
                    m.totalPvGenKwh = asDouble(kpi.get("totalPvGenKwh"), 0.0);
                    m.totalPvDirectKwh = asDouble(kpi.get("totalPvDirectKwh"), 0.0);
                    m.totalPvCurtailmentKwh = asDouble(kpi.get("totalPvCurtailmentKwh"), 0.0);
                    m.totalPvConsumedKwh = asDouble(kpi.get("totalPvConsumedKwh"),
                            Math.max(0.0, m.totalPvGenKwh - m.totalPvCurtailmentKwh));
                    m.totalPvRevenueYuan = asDouble(kpi.get("totalPvRevenueYuan"), 0.0);
                    m.totalHeatPumpCostYuan = asDouble(kpi.get("totalHeatPumpCostYuan"), 0.0);
                    m.totalNormalGridCostYuan = asDouble(kpi.get("totalNormalGridCostYuan"), 0.0);
                    m.totalEssRevenueYuan = asDouble(kpi.get("totalEssRevenueYuan"), 0.0);
                    m.totalCombinedRevenueYuan = m.totalPvRevenueYuan + m.totalEssRevenueYuan;
                    m.baselineGridCostYuan = asDouble(kpi.get("baselineGridCostYuan"), 0.0);
                    m.actualGridCostYuan = asDouble(kpi.get("actualGridCostYuan"), 0.0);
                    m.actualTotalSavingsYuan = asDouble(kpi.get("actualTotalSavingsYuan"), m.totalCombinedRevenueYuan);
                    m.totalPvToEssKwh = asDouble(kpi.get("totalPvToEssKwh"), 0.0);
                    m.totalGridToEssKwh = asDouble(kpi.get("totalGridToEssKwh"), 0.0);
                    m.totalEssChargeKwh = asDouble(kpi.get("totalEssChargeKwh"), 0.0);
                    m.totalEssDischargeKwh = asDouble(kpi.get("totalEssDischargeKwh"), 0.0);
                    m.totalGridSupplyKwh = asDouble(kpi.get("totalGridSupplyKwh"), 0.0);
                    m.overloadHours = asInt(kpi.get("overloadHours"), 0);
                    m.shortageHours = asInt(kpi.get("shortageHours"), 0);

                    Map<String, Object> extrap = asMap(res.get("extrapolation365"));
                    m.annualExtrapolatedPvRev = asDouble(extrap.get("annualExtrapolatedPvRev"), 0.0);
                    m.annualExtrapolatedEssRev = asDouble(extrap.get("annualExtrapolatedEssRev"), 0.0);
                    m.annualExtrapolatedTotalRev = m.annualExtrapolatedPvRev + m.annualExtrapolatedEssRev;
                }
            }
        }
        if (entry.pvStale || entry.rooftopStale) {
            m.staleNodeCount = 1;
        }
        m.recomputeRatios();
    }

    // ==================== 时序明细合并 ====================

    private void accumulateMonthly(Map<String, Object> res, double[][] acc) {
        List<Object> monthlyStats = asList(res.get("monthlyStats"));
        for (Object item : monthlyStats) {
            Map<String, Object> m = asMap(item);
            int mon = asInt(m.get("month"), 0);
            if (mon < 1 || mon > 12) continue;
            acc[mon][0] += asDouble(m.get("baseLoadKwh"), 0.0);
            acc[mon][1] += asDouble(m.get("heatPumpKwh"), 0.0);
            acc[mon][2] += asDouble(m.get("otherLoadKwh"), 0.0);
            acc[mon][3] += asDouble(m.get("totalLoadKwh"), 0.0);
            acc[mon][4] += asDouble(m.get("pvGenKwh"), 0.0);
            acc[mon][5] += asDouble(m.get("pvDirectKwh"), 0.0);
            acc[mon][6] += asDouble(m.get("pvCurtailmentKwh"), 0.0);
            acc[mon][7] += asDouble(m.get("gridSupplyKwh"), 0.0);
            acc[mon][8] += asDouble(m.get("pvRevenueYuan"), 0.0);
            acc[mon][9] += asDouble(m.get("essRevenueYuan"), 0.0);
            acc[mon][10] += asDouble(m.get("heatPumpCostYuan"), 0.0);
        }
        Map<String, Object> extrap = asMap(res.get("extrapolation365"));
        List<Object> matrix = asList(extrap.get("monthlyMatrix"));
        for (Object item : matrix) {
            Map<String, Object> m = asMap(item);
            int mon = asInt(m.get("month"), 0);
            if (mon < 1 || mon > 12) continue;
            acc[mon][11] += asDouble(m.get("monthTotalPvRev"), 0.0);
            acc[mon][12] += asDouble(m.get("monthTotalEssRev"), 0.0);
        }
    }

    private List<Map<String, Object>> buildMonthlyMergedRows(double[][] acc) {
        List<Map<String, Object>> list = new ArrayList<>(12);
        for (int mon = 1; mon <= 12; mon++) {
            double pvGen = acc[mon][4];
            double pvDir = acc[mon][5];
            double pvCur = acc[mon][6];
            double pvConsumed = Math.max(0.0, pvGen - pvCur);
            double pvRev = acc[mon][8];
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("month", mon);
            row.put("monthLabel", mon + "月");
            row.put("baseLoadKwh", round2(acc[mon][0]));
            row.put("heatPumpKwh", round2(acc[mon][1]));
            row.put("otherLoadKwh", round2(acc[mon][2]));
            row.put("totalLoadKwh", round2(acc[mon][3]));
            row.put("pvGenKwh", round2(pvGen));
            row.put("pvDirectKwh", round2(pvDir));
            row.put("pvSelfUseRate", pvGen > 1e-9 ? round2(pvDir / pvGen * 100.0) : 0.0);
            row.put("pvCurtailmentKwh", round2(pvCur));
            row.put("pvCurtailmentRate", pvGen > 1e-9 ? round2(pvCur / pvGen * 100.0) : 0.0);
            row.put("pvConsumedKwh", round2(pvConsumed));
            row.put("gridSupplyKwh", round2(acc[mon][7]));
            row.put("pvRevenueYuan", round2(pvRev));
            row.put("pvAvgPriceByGen", pvGen > 1e-9 ? round4(pvRev / pvGen) : 0.0);
            row.put("pvAvgPriceByConsumed", pvConsumed > 1e-9 ? round4(pvRev / pvConsumed) : 0.0);
            row.put("essRevenueYuan", round2(acc[mon][9]));
            row.put("combinedRevenueYuan", round2(pvRev + acc[mon][9]));
            row.put("heatPumpCostYuan", round2(acc[mon][10]));
            row.put("extrapolatedPvRevYuan", round2(acc[mon][11]));
            row.put("extrapolatedEssRevYuan", round2(acc[mon][12]));
            list.add(row);
        }
        return list;
    }

    private void accumulateTypicalDay24h(Map<String, Object> res, double[][] acc) {
        List<Object> pts = asList(res.get("typicalDay24h"));
        for (Object item : pts) {
            Map<String, Object> p = asMap(item);
            int h = asInt(p.get("hourIndex"), -1);
            if (h < 0 || h >= 24) continue;
            acc[h][0] += asDouble(p.get("baseLoadKw"), 0.0);
            acc[h][1] += asDouble(p.get("heatPumpKw"), 0.0);
            acc[h][2] += asDouble(p.get("totalLoadKw"), 0.0);
            acc[h][3] += asDouble(p.get("pvPowerKw"), 0.0);
            acc[h][4] += asDouble(p.get("pvDirectKw"), 0.0);
            acc[h][5] += asDouble(p.get("essChargeKw"), 0.0);
            acc[h][6] += asDouble(p.get("essDischargeKw"), 0.0);
            acc[h][7] += asDouble(p.get("gridSupplyKw"), 0.0);
            acc[h][8] += asDouble(p.get("socKwh"), 0.0);
        }
    }

    private List<Map<String, Object>> buildTypicalDay24hRows(double[][] acc) {
        List<Map<String, Object>> list = new ArrayList<>(24);
        for (int h = 0; h < 24; h++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("hourIndex", h);
            row.put("timeLabel", String.format("%02d:00", h));
            row.put("baseLoadKw", round2(acc[h][0]));
            row.put("heatPumpKw", round2(acc[h][1]));
            row.put("totalLoadKw", round2(acc[h][2]));
            row.put("pvPowerKw", round2(acc[h][3]));
            row.put("pvDirectKw", round2(acc[h][4]));
            row.put("essChargeKw", round2(acc[h][5]));
            row.put("essDischargeKw", round2(acc[h][6]));
            row.put("gridSupplyKw", round2(acc[h][7]));
            row.put("socKwh", round2(acc[h][8]));
            list.add(row);
        }
        return list;
    }

    private void accumulateDaily365(
            Map<String, Object> res,
            Map<String, double[]> dailyAcc,
            Map<String, Integer> monthMap,
            Map<String, String> typeMap) {

        List<Object> days = asList(res.get("dailyHeatmap"));
        Map<String, Object> extrap = asMap(res.get("extrapolation365"));
        List<Object> extrapDays = asList(extrap.get("daily365Rows"));
        // 若为样本日模式（dailyHeatmap < 365 天）且已生成完整的 365 天外推序列，则优先使用 365 天完整序列合并
        List<Object> sourceDays = (days.size() < 365 && extrapDays.size() >= 365) ? extrapDays : days;
        for (Object item : sourceDays) {
            Map<String, Object> d = asMap(item);
            String date = asString(d.get("date"), "");
            if (date.isEmpty()) continue;
            // 按月-日(MM-dd)对齐不同年份样本，避免跨年份累加膨胀出多倍天数
            String key = (date.length() >= 10 && date.charAt(4) == '-') ? date.substring(5, 10) : date;
            if ("02-29".equals(key)) {
                continue;
            }
            double[] vec = dailyAcc.computeIfAbsent(key, k -> new double[4]);
            vec[0] += asDouble(d.get("totalLoadKwh"), 0.0);
            vec[1] += asDouble(d.get("pvGenKwh"), 0.0);
            vec[2] += asDouble(d.get("pvRevenueYuan"), 0.0);
            vec[3] += asDouble(d.get("essRevenueYuan"), 0.0);
            monthMap.putIfAbsent(key, asInt(d.get("month"), 0));
            typeMap.putIfAbsent(key, asString(d.get("workdayType"), ""));
        }
    }

    private List<Map<String, Object>> buildDaily365Rows(
            Map<String, double[]> dailyAcc,
            Map<String, Integer> monthMap,
            Map<String, String> typeMap,
            int displayYear) {

        List<Map<String, Object>> list = new ArrayList<>(dailyAcc.size());
        for (Map.Entry<String, double[]> e : dailyAcc.entrySet()) {
            String key = e.getKey();
            String displayDate = (key.length() == 5 && key.charAt(2) == '-')
                    ? (displayYear + "-" + key)
                    : key;
            double[] vec = e.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", displayDate);
            row.put("month", monthMap.getOrDefault(key, 0));
            row.put("workdayType", typeMap.getOrDefault(key, ""));
            row.put("totalLoadKwh", round2(vec[0]));
            row.put("pvGenKwh", round2(vec[1]));
            row.put("pvRevenueYuan", round2(vec[2]));
            row.put("essRevenueYuan", round2(vec[3]));
            row.put("combinedRevenueYuan", round2(vec[2] + vec[3]));
            list.add(row);
        }
        return list;
    }

    // ==================== Excel 总表多 Sheet 导出 ====================

    private void writeTreeMasterSheet(
            SXSSFWorkbook wb,
            StylePalette styles,
            SummaryBundle bundle,
            Integer simYear) {

        Sheet sheet = wb.createSheet("树级汇总与项目明细总表");
        String operator = resolveCurrentUsername();
        String nowStr = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());

        Row titleRow = sheet.createRow(0);
        titleRow.setHeightInPoints(26);
        Cell titleCell = titleRow.createCell(0);
        titleCell.setCellValue("【" + bundle.rootNode.project.getProjectName() + "】项目树级统计与光伏测算汇总总表");
        titleCell.setCellStyle(styles.title);

        Row metaRow = sheet.createRow(1);
        SummaryMetrics rootM = bundle.rootNode.rollup;
        metaRow.createCell(0).setCellValue(String.format(
                "统计范围: %s (%s) | 统计年份: %s | 下属项目: %d个 (已测算光储 %d个 / 屋面评估 %d个 / 8760负荷 %d个) | 导出人: %s | 导出时间: %s",
                bundle.rootNode.project.getProjectName(),
                bundle.rootNode.project.getProjectCode(),
                simYear != null ? simYear + "年" : "全部年份",
                rootM.projectCount, rootM.pvCalculatedCount, rootM.rooftopCalculatedCount,
                rootM.simTaskProjectCount, operator, nowStr));

        String[] headers = {
                "层级结构名称", "节点类型", "项目编码", "所属区域/台区", "场景画像",
                "光储测算状态", "测算年份", "下属项目数",
                "光伏装机容量(kWp)", "储能额定容量(kWh)", "变压器容量(kW)", "光储组件数(块)",
                "日常基础负荷(kWh)", "热泵负荷(kWh)", "其他负荷(kWh)", "全年总负荷(kWh)",
                "光伏总发电量(kWh)", "光伏自发直供(kWh)", "光伏自用率(%)", "光伏弃电量(kWh)", "弃光率(%)",
                "电网实际供电(kWh)", "储能总充电(kWh)", "储能总放电(kWh)",
                "8760光伏收益(元)", "储能全年净收益(元)", "光储合计年收益(元)",
                "365外推光伏收益(元)", "365外推储能收益(元)", "热泵全年电费(元)", "常规电网电费(元)",
                "超载小时数(h)", "缺电小时数(h)",
                "屋面物理组件(块)", "屋面物理装机(kW)", "屋面推荐组件(块)", "屋面推荐装机(kW)", "消纳负荷上限(kW)",
                "导入负荷表(份)", "实测汇总天数(天)", "8760模拟年电量(kWh)"
        };

        Row headerRow = sheet.createRow(3);
        headerRow.setHeightInPoints(24);
        for (int c = 0; c < headers.length; c++) {
            Cell cell = headerRow.createCell(c);
            cell.setCellValue(headers[c]);
            cell.setCellStyle(styles.header);
            sheet.setColumnWidth(c, c == 0 ? 34 * 256 : (c <= 5 ? 18 * 256 : 16 * 256));
        }

        int rowIdx = 4;
        for (NodeEntry entry : bundle.flatNodes) {
            Row r = sheet.createRow(rowIdx++);
            boolean isGroup = entry.isGroup();
            SummaryMetrics m = isGroup ? entry.rollup : entry.own;
            CellStyle textStyle = isGroup ? styles.groupText : styles.cellText;
            CellStyle numStyle = isGroup ? styles.groupNum : styles.cellNum;
            CellStyle intStyle = isGroup ? styles.groupInt : styles.cellInt;
            CellStyle pctStyle = isGroup ? styles.groupPct : styles.cellPct;

            String indent = repeat("    ", entry.depth) + (entry.depth > 0 ? "├─ " : "");
            setStr(r, 0, indent + entry.project.getProjectName() + (isGroup ? " [小计]" : ""), textStyle);
            setStr(r, 1, isGroup ? "分组目录" : "具体项目", textStyle);
            setStr(r, 2, entry.project.getProjectCode(), textStyle);
            setStr(r, 3, entry.project.getRegionName(), textStyle);
            setStr(r, 4, sceneLabel(entry.project.getSceneType()), textStyle);
            setStr(r, 5, entry.resolvePvStatusLabel(), textStyle);
            setStr(r, 6, entry.pvSimYear != null ? String.valueOf(entry.pvSimYear) : "-", textStyle);
            setInt(r, 7, isGroup ? m.projectCount : 1, intStyle);

            setNum(r, 8, m.pvInstalledCapKw, numStyle);
            setNum(r, 9, m.essMaxCapacityKwh, numStyle);
            setNum(r, 10, m.transformerPowerKw, numStyle);
            setInt(r, 11, m.pvModuleCount, intStyle);

            setNum(r, 12, m.totalBaseLoadKwh, numStyle);
            setNum(r, 13, m.totalHeatPumpKwh, numStyle);
            setNum(r, 14, m.totalOtherLoadKwh, numStyle);
            setNum(r, 15, m.totalLoadKwh, numStyle);

            setNum(r, 16, m.totalPvGenKwh, numStyle);
            setNum(r, 17, m.totalPvDirectKwh, numStyle);
            setPct(r, 18, m.pvSelfUseRate, pctStyle);
            setNum(r, 19, m.totalPvCurtailmentKwh, numStyle);
            setPct(r, 20, m.pvCurtailmentRate, pctStyle);

            setNum(r, 21, m.totalGridSupplyKwh, numStyle);
            setNum(r, 22, m.totalEssChargeKwh, numStyle);
            setNum(r, 23, m.totalEssDischargeKwh, numStyle);

            setNum(r, 24, m.totalPvRevenueYuan, numStyle);
            setNum(r, 25, m.totalEssRevenueYuan, numStyle);
            setNum(r, 26, m.totalCombinedRevenueYuan, numStyle);

            setNum(r, 27, m.annualExtrapolatedPvRev, numStyle);
            setNum(r, 28, m.annualExtrapolatedEssRev, numStyle);
            setNum(r, 29, m.totalHeatPumpCostYuan, numStyle);
            setNum(r, 30, m.totalNormalGridCostYuan, numStyle);

            setInt(r, 31, m.overloadHours, intStyle);
            setInt(r, 32, m.shortageHours, intStyle);

            setInt(r, 33, m.roofPhysicalModuleCount, intStyle);
            setNum(r, 34, m.roofPhysicalCapacityKw, numStyle);
            setInt(r, 35, m.roofRecommendedModuleCount, intStyle);
            setNum(r, 36, m.roofRecommendedCapacityKw, numStyle);
            setNum(r, 37, m.roofConsumptionLimitKw, numStyle);

            setInt(r, 38, (int) m.batchCount, intStyle);
            setInt(r, 39, (int) m.aggregatedDayCount, intStyle);
            setNum(r, 40, m.simTotalActiveEnergyWh, numStyle);
        }

        // 底部总计行
        Row totalRow = sheet.createRow(rowIdx);
        totalRow.setHeightInPoints(22);
        setStr(totalRow, 0, "总计（" + bundle.rootNode.project.getProjectName() + "）", styles.totalText);
        setStr(totalRow, 1, "全部汇总", styles.totalText);
        setStr(totalRow, 2, bundle.rootNode.project.getProjectCode(), styles.totalText);
        setStr(totalRow, 3, bundle.rootNode.project.getRegionName(), styles.totalText);
        setStr(totalRow, 4, "-", styles.totalText);
        setStr(totalRow, 5, String.format("已测算 %d/%d", rootM.pvCalculatedCount, rootM.projectCount), styles.totalText);
        setStr(totalRow, 6, simYear != null ? String.valueOf(simYear) : "全部", styles.totalText);
        setInt(totalRow, 7, rootM.projectCount, styles.totalInt);
        writeMetricsToTotalRow(totalRow, rootM, styles);
    }

    private void writeMetricsToTotalRow(Row totalRow, SummaryMetrics m, StylePalette styles) {
        setNum(totalRow, 8, m.pvInstalledCapKw, styles.totalNum);
        setNum(totalRow, 9, m.essMaxCapacityKwh, styles.totalNum);
        setNum(totalRow, 10, m.transformerPowerKw, styles.totalNum);
        setInt(totalRow, 11, m.pvModuleCount, styles.totalInt);
        setNum(totalRow, 12, m.totalBaseLoadKwh, styles.totalNum);
        setNum(totalRow, 13, m.totalHeatPumpKwh, styles.totalNum);
        setNum(totalRow, 14, m.totalOtherLoadKwh, styles.totalNum);
        setNum(totalRow, 15, m.totalLoadKwh, styles.totalNum);
        setNum(totalRow, 16, m.totalPvGenKwh, styles.totalNum);
        setNum(totalRow, 17, m.totalPvDirectKwh, styles.totalNum);
        setPct(totalRow, 18, m.pvSelfUseRate, styles.totalPct);
        setNum(totalRow, 19, m.totalPvCurtailmentKwh, styles.totalNum);
        setPct(totalRow, 20, m.pvCurtailmentRate, styles.totalPct);
        setNum(totalRow, 21, m.totalGridSupplyKwh, styles.totalNum);
        setNum(totalRow, 22, m.totalEssChargeKwh, styles.totalNum);
        setNum(totalRow, 23, m.totalEssDischargeKwh, styles.totalNum);
        setNum(totalRow, 24, m.totalPvRevenueYuan, styles.totalNum);
        setNum(totalRow, 25, m.totalEssRevenueYuan, styles.totalNum);
        setNum(totalRow, 26, m.totalCombinedRevenueYuan, styles.totalNum);
        setNum(totalRow, 27, m.annualExtrapolatedPvRev, styles.totalNum);
        setNum(totalRow, 28, m.annualExtrapolatedEssRev, styles.totalNum);
        setNum(totalRow, 29, m.totalHeatPumpCostYuan, styles.totalNum);
        setNum(totalRow, 30, m.totalNormalGridCostYuan, styles.totalNum);
        setInt(totalRow, 31, m.overloadHours, styles.totalInt);
        setInt(totalRow, 32, m.shortageHours, styles.totalInt);
        setInt(totalRow, 33, m.roofPhysicalModuleCount, styles.totalInt);
        setNum(totalRow, 34, m.roofPhysicalCapacityKw, styles.totalNum);
        setInt(totalRow, 35, m.roofRecommendedModuleCount, styles.totalInt);
        setNum(totalRow, 36, m.roofRecommendedCapacityKw, styles.totalNum);
        setNum(totalRow, 37, m.roofConsumptionLimitKw, styles.totalNum);
        setInt(totalRow, 38, (int) m.batchCount, styles.totalInt);
        setInt(totalRow, 39, (int) m.aggregatedDayCount, styles.totalInt);
        setNum(totalRow, 40, m.simTotalActiveEnergyWh, styles.totalNum);
    }

    private void writePvCombinedSheet(SXSSFWorkbook wb, StylePalette styles, SummaryBundle bundle) {
        Sheet sheet = wb.createSheet("光伏测算合并汇总表");
        String[] headers = {
                "序号", "完整层级路径", "项目名称", "项目编码", "节点类型", "测算状态",
                "光伏装机(kWp)", "储能容量(kWh)", "变压器(kW)", "全年总负荷(kWh)",
                "光伏发电量(kWh)", "光伏直供电量(kWh)", "自用率(%)", "光伏弃电量(kWh)", "弃光率(%)",
                "电网供电量(kWh)", "8760光伏收益(元)", "储能净收益(元)", "光储总收益(元)",
                "365外推总收益(元)", "屋面物理装机(kW)", "屋面推荐装机(kW)"
        };
        Row hRow = sheet.createRow(0);
        hRow.setHeightInPoints(24);
        for (int c = 0; c < headers.length; c++) {
            Cell cell = hRow.createCell(c);
            cell.setCellValue(headers[c]);
            cell.setCellStyle(styles.header);
            sheet.setColumnWidth(c, c == 1 ? 34 * 256 : (c == 2 ? 26 * 256 : 16 * 256));
        }

        int rIdx = 1;
        int seq = 1;
        for (NodeEntry entry : bundle.flatNodes) {
            if (entry.isGroup()) {
                continue;
            }
            Row r = sheet.createRow(rIdx++);
            SummaryMetrics m = entry.own;
            setInt(r, 0, seq++, styles.cellInt);
            setStr(r, 1, entry.project.getTreePath(), styles.cellText);
            setStr(r, 2, entry.project.getProjectName(), styles.cellText);
            setStr(r, 3, entry.project.getProjectCode(), styles.cellText);
            setStr(r, 4, "具体项目", styles.cellText);
            setStr(r, 5, entry.resolvePvStatusLabel(), styles.cellText);
            setNum(r, 6, m.pvInstalledCapKw, styles.cellNum);
            setNum(r, 7, m.essMaxCapacityKwh, styles.cellNum);
            setNum(r, 8, m.transformerPowerKw, styles.cellNum);
            setNum(r, 9, m.totalLoadKwh, styles.cellNum);
            setNum(r, 10, m.totalPvGenKwh, styles.cellNum);
            setNum(r, 11, m.totalPvDirectKwh, styles.cellNum);
            setPct(r, 12, m.pvSelfUseRate, styles.cellPct);
            setNum(r, 13, m.totalPvCurtailmentKwh, styles.cellNum);
            setPct(r, 14, m.pvCurtailmentRate, styles.cellPct);
            setNum(r, 15, m.totalGridSupplyKwh, styles.cellNum);
            setNum(r, 16, m.totalPvRevenueYuan, styles.cellNum);
            setNum(r, 17, m.totalEssRevenueYuan, styles.cellNum);
            setNum(r, 18, m.totalCombinedRevenueYuan, styles.cellNum);
            setNum(r, 19, m.annualExtrapolatedTotalRev, styles.cellNum);
            setNum(r, 20, m.roofPhysicalCapacityKw, styles.cellNum);
            setNum(r, 21, m.roofRecommendedCapacityKw, styles.cellNum);
        }

        // 各分组小计行
        for (NodeEntry entry : bundle.flatNodes) {
            if (!entry.isGroup()) continue;
            Row r = sheet.createRow(rIdx++);
            SummaryMetrics m = entry.rollup;
            setStr(r, 0, "小计", styles.groupText);
            setStr(r, 1, entry.project.getTreePath(), styles.groupText);
            setStr(r, 2, entry.project.getProjectName() + "（分组汇总 " + m.projectCount + "项）", styles.groupText);
            setStr(r, 3, entry.project.getProjectCode(), styles.groupText);
            setStr(r, 4, "分组小计", styles.groupText);
            setStr(r, 5, String.format("已测算 %d/%d", m.pvCalculatedCount, m.projectCount), styles.groupText);
            setNum(r, 6, m.pvInstalledCapKw, styles.groupNum);
            setNum(r, 7, m.essMaxCapacityKwh, styles.groupNum);
            setNum(r, 8, m.transformerPowerKw, styles.groupNum);
            setNum(r, 9, m.totalLoadKwh, styles.groupNum);
            setNum(r, 10, m.totalPvGenKwh, styles.groupNum);
            setNum(r, 11, m.totalPvDirectKwh, styles.groupNum);
            setPct(r, 12, m.pvSelfUseRate, styles.groupPct);
            setNum(r, 13, m.totalPvCurtailmentKwh, styles.groupNum);
            setPct(r, 14, m.pvCurtailmentRate, styles.groupPct);
            setNum(r, 15, m.totalGridSupplyKwh, styles.groupNum);
            setNum(r, 16, m.totalPvRevenueYuan, styles.groupNum);
            setNum(r, 17, m.totalEssRevenueYuan, styles.groupNum);
            setNum(r, 18, m.totalCombinedRevenueYuan, styles.groupNum);
            setNum(r, 19, m.annualExtrapolatedTotalRev, styles.groupNum);
            setNum(r, 20, m.roofPhysicalCapacityKw, styles.groupNum);
            setNum(r, 21, m.roofRecommendedCapacityKw, styles.groupNum);
        }

        // 合并总计行
        SummaryMetrics rootM = bundle.rootNode.rollup;
        Row t = sheet.createRow(rIdx);
        t.setHeightInPoints(22);
        setStr(t, 0, "总计", styles.totalText);
        setStr(t, 1, bundle.rootNode.project.getTreePath(), styles.totalText);
        setStr(t, 2, bundle.rootNode.project.getProjectName() + "（全部合并）", styles.totalText);
        setStr(t, 3, bundle.rootNode.project.getProjectCode(), styles.totalText);
        setStr(t, 4, "总计", styles.totalText);
        setStr(t, 5, String.format("已测算 %d/%d", rootM.pvCalculatedCount, rootM.projectCount), styles.totalText);
        setNum(t, 6, rootM.pvInstalledCapKw, styles.totalNum);
        setNum(t, 7, rootM.essMaxCapacityKwh, styles.totalNum);
        setNum(t, 8, rootM.transformerPowerKw, styles.totalNum);
        setNum(t, 9, rootM.totalLoadKwh, styles.totalNum);
        setNum(t, 10, rootM.totalPvGenKwh, styles.totalNum);
        setNum(t, 11, rootM.totalPvDirectKwh, styles.totalNum);
        setPct(t, 12, rootM.pvSelfUseRate, styles.totalPct);
        setNum(t, 13, rootM.totalPvCurtailmentKwh, styles.totalNum);
        setPct(t, 14, rootM.pvCurtailmentRate, styles.totalPct);
        setNum(t, 15, rootM.totalGridSupplyKwh, styles.totalNum);
        setNum(t, 16, rootM.totalPvRevenueYuan, styles.totalNum);
        setNum(t, 17, rootM.totalEssRevenueYuan, styles.totalNum);
        setNum(t, 18, rootM.totalCombinedRevenueYuan, styles.totalNum);
        setNum(t, 19, rootM.annualExtrapolatedTotalRev, styles.totalNum);
        setNum(t, 20, rootM.roofPhysicalCapacityKw, styles.totalNum);
        setNum(t, 21, rootM.roofRecommendedCapacityKw, styles.totalNum);
    }

    private void writeMonthlyMergedSheet(SXSSFWorkbook wb, StylePalette styles, SummaryBundle bundle) {
        Sheet sheet = wb.createSheet("12个月合并统计表");
        String[] headers = {
                "月份", "日常基础负荷(kWh)", "热泵负荷(kWh)", "其他负荷(kWh)", "合并总负荷(kWh)",
                "光伏总发电(kWh)", "光伏自发直供(kWh)", "月自用率(%)", "光伏弃电量(kWh)", "月弃光率(%)",
                "电网实际供电(kWh)", "8760光伏收益(元)", "储能净收益(元)", "光储合计收益(元)",
                "热泵电费(元)", "365外推光伏收益(元)", "365外推储能收益(元)"
        };
        Row h = sheet.createRow(0);
        h.setHeightInPoints(24);
        for (int c = 0; c < headers.length; c++) {
            Cell cell = h.createCell(c);
            cell.setCellValue(headers[c]);
            cell.setCellStyle(styles.header);
            sheet.setColumnWidth(c, c == 0 ? 12 * 256 : 17 * 256);
        }

        double[] sums = new double[16];
        int rIdx = 1;
        for (Map<String, Object> m : bundle.monthlyMerged) {
            Row r = sheet.createRow(rIdx++);
            setStr(r, 0, String.valueOf(m.get("monthLabel")), styles.cellText);
            double v0 = asDouble(m.get("baseLoadKwh"), 0.0);
            double v1 = asDouble(m.get("heatPumpKwh"), 0.0);
            double v2 = asDouble(m.get("otherLoadKwh"), 0.0);
            double v3 = asDouble(m.get("totalLoadKwh"), 0.0);
            double v4 = asDouble(m.get("pvGenKwh"), 0.0);
            double v5 = asDouble(m.get("pvDirectKwh"), 0.0);
            double v6 = asDouble(m.get("pvSelfUseRate"), 0.0);
            double v7 = asDouble(m.get("pvCurtailmentKwh"), 0.0);
            double v8 = asDouble(m.get("pvCurtailmentRate"), 0.0);
            double v9 = asDouble(m.get("gridSupplyKwh"), 0.0);
            double v10 = asDouble(m.get("pvRevenueYuan"), 0.0);
            double v11 = asDouble(m.get("essRevenueYuan"), 0.0);
            double v12 = asDouble(m.get("combinedRevenueYuan"), 0.0);
            double v13 = asDouble(m.get("heatPumpCostYuan"), 0.0);
            double v14 = asDouble(m.get("extrapolatedPvRevYuan"), 0.0);
            double v15 = asDouble(m.get("extrapolatedEssRevYuan"), 0.0);

            setNum(r, 1, v0, styles.cellNum);
            setNum(r, 2, v1, styles.cellNum);
            setNum(r, 3, v2, styles.cellNum);
            setNum(r, 4, v3, styles.cellNum);
            setNum(r, 5, v4, styles.cellNum);
            setNum(r, 6, v5, styles.cellNum);
            setPct(r, 7, v6, styles.cellPct);
            setNum(r, 8, v7, styles.cellNum);
            setPct(r, 9, v8, styles.cellPct);
            setNum(r, 10, v9, styles.cellNum);
            setNum(r, 11, v10, styles.cellNum);
            setNum(r, 12, v11, styles.cellNum);
            setNum(r, 13, v12, styles.cellNum);
            setNum(r, 14, v13, styles.cellNum);
            setNum(r, 15, v14, styles.cellNum);
            setNum(r, 16, v15, styles.cellNum);

            sums[0] += v0; sums[1] += v1; sums[2] += v2; sums[3] += v3;
            sums[4] += v4; sums[5] += v5; sums[7] += v7; sums[9] += v9;
            sums[10] += v10; sums[11] += v11; sums[12] += v12; sums[13] += v13;
            sums[14] += v14; sums[15] += v15;
        }
        Row total = sheet.createRow(rIdx);
        setStr(total, 0, "全年合计", styles.totalText);
        setNum(total, 1, sums[0], styles.totalNum);
        setNum(total, 2, sums[1], styles.totalNum);
        setNum(total, 3, sums[2], styles.totalNum);
        setNum(total, 4, sums[3], styles.totalNum);
        setNum(total, 5, sums[4], styles.totalNum);
        setNum(total, 6, sums[5], styles.totalNum);
        setPct(total, 7, sums[4] > 1e-9 ? sums[5] / sums[4] * 100.0 : 0.0, styles.totalPct);
        setNum(total, 8, sums[7], styles.totalNum);
        setPct(total, 9, sums[4] > 1e-9 ? sums[7] / sums[4] * 100.0 : 0.0, styles.totalPct);
        setNum(total, 10, sums[9], styles.totalNum);
        setNum(total, 11, sums[10], styles.totalNum);
        setNum(total, 12, sums[11], styles.totalNum);
        setNum(total, 13, sums[12], styles.totalNum);
        setNum(total, 14, sums[13], styles.totalNum);
        setNum(total, 15, sums[14], styles.totalNum);
        setNum(total, 16, sums[15], styles.totalNum);
    }

    private void writeTypicalDay24hSheet(SXSSFWorkbook wb, StylePalette styles, SummaryBundle bundle) {
        Sheet sheet = wb.createSheet("24小时典型日合并曲线");
        String[] headers = {
                "小时", "时间", "合并基础负荷(kW)", "合并热泵负荷(kW)", "合并总负荷(kW)",
                "合并光伏出力(kW)", "合并光伏直供(kW)", "合并储能充电(kW)",
                "合并储能放电(kW)", "合并电网供电(kW)", "合并储能SOC(kWh)"
        };
        Row h = sheet.createRow(0);
        h.setHeightInPoints(24);
        for (int c = 0; c < headers.length; c++) {
            Cell cell = h.createCell(c);
            cell.setCellValue(headers[c]);
            cell.setCellStyle(styles.header);
            sheet.setColumnWidth(c, 17 * 256);
        }
        int rIdx = 1;
        for (Map<String, Object> pt : bundle.typicalDay24hMerged) {
            Row r = sheet.createRow(rIdx++);
            setInt(r, 0, asInt(pt.get("hourIndex"), 0), styles.cellInt);
            setStr(r, 1, String.valueOf(pt.get("timeLabel")), styles.cellText);
            setNum(r, 2, asDouble(pt.get("baseLoadKw"), 0.0), styles.cellNum);
            setNum(r, 3, asDouble(pt.get("heatPumpKw"), 0.0), styles.cellNum);
            setNum(r, 4, asDouble(pt.get("totalLoadKw"), 0.0), styles.cellNum);
            setNum(r, 5, asDouble(pt.get("pvPowerKw"), 0.0), styles.cellNum);
            setNum(r, 6, asDouble(pt.get("pvDirectKw"), 0.0), styles.cellNum);
            setNum(r, 7, asDouble(pt.get("essChargeKw"), 0.0), styles.cellNum);
            setNum(r, 8, asDouble(pt.get("essDischargeKw"), 0.0), styles.cellNum);
            setNum(r, 9, asDouble(pt.get("gridSupplyKw"), 0.0), styles.cellNum);
            setNum(r, 10, asDouble(pt.get("socKwh"), 0.0), styles.cellNum);
        }
    }

    private void writeDaily365Sheet(SXSSFWorkbook wb, StylePalette styles, SummaryBundle bundle) {
        Sheet sheet = wb.createSheet("365天逐日合并统计");
        String[] headers = {
                "日期", "月份", "日类型", "合并日总负荷(kWh)", "合并日光伏发电(kWh)",
                "合并日光伏收益(元)", "合并日储能收益(元)", "合并日总收益(元)"
        };
        Row h = sheet.createRow(0);
        h.setHeightInPoints(24);
        for (int c = 0; c < headers.length; c++) {
            Cell cell = h.createCell(c);
            cell.setCellValue(headers[c]);
            cell.setCellStyle(styles.header);
            sheet.setColumnWidth(c, 18 * 256);
        }
        int rIdx = 1;
        for (Map<String, Object> d : bundle.daily365Merged) {
            Row r = sheet.createRow(rIdx++);
            setStr(r, 0, String.valueOf(d.get("date")), styles.cellText);
            setInt(r, 1, asInt(d.get("month"), 0), styles.cellInt);
            setStr(r, 2, String.valueOf(d.get("workdayType")), styles.cellText);
            setNum(r, 3, asDouble(d.get("totalLoadKwh"), 0.0), styles.cellNum);
            setNum(r, 4, asDouble(d.get("pvGenKwh"), 0.0), styles.cellNum);
            setNum(r, 5, asDouble(d.get("pvRevenueYuan"), 0.0), styles.cellNum);
            setNum(r, 6, asDouble(d.get("essRevenueYuan"), 0.0), styles.cellNum);
            setNum(r, 7, asDouble(d.get("combinedRevenueYuan"), 0.0), styles.cellNum);
        }
    }

    private void writeGroupComparisonSheet(SXSSFWorkbook wb, StylePalette styles, SummaryBundle bundle) {
        Sheet sheet = wb.createSheet("分组小计对比表");
        String[] headers = {
                "层级路径", "分组名称", "下属项目数", "已测算光储数", "已评估屋面数",
                "光伏装机(kWp)", "储能容量(kWh)", "全年总负荷(kWh)", "光伏发电(kWh)",
                "光伏直供(kWh)", "自用率(%)", "弃电量(kWh)", "弃光率(%)",
                "8760光伏收益(元)", "储能收益(元)", "光储合计收益(元)", "屋面推荐装机(kW)"
        };
        Row h = sheet.createRow(0);
        h.setHeightInPoints(24);
        for (int c = 0; c < headers.length; c++) {
            Cell cell = h.createCell(c);
            cell.setCellValue(headers[c]);
            cell.setCellStyle(styles.header);
            sheet.setColumnWidth(c, c <= 1 ? 28 * 256 : 16 * 256);
        }
        int rIdx = 1;
        for (NodeEntry entry : bundle.flatNodes) {
            if (!entry.isGroup()) continue;
            Row r = sheet.createRow(rIdx++);
            SummaryMetrics m = entry.rollup;
            setStr(r, 0, entry.project.getTreePath(), styles.cellText);
            setStr(r, 1, entry.project.getProjectName(), styles.cellText);
            setInt(r, 2, m.projectCount, styles.cellInt);
            setInt(r, 3, m.pvCalculatedCount, styles.cellInt);
            setInt(r, 4, m.rooftopCalculatedCount, styles.cellInt);
            setNum(r, 5, m.pvInstalledCapKw, styles.cellNum);
            setNum(r, 6, m.essMaxCapacityKwh, styles.cellNum);
            setNum(r, 7, m.totalLoadKwh, styles.cellNum);
            setNum(r, 8, m.totalPvGenKwh, styles.cellNum);
            setNum(r, 9, m.totalPvDirectKwh, styles.cellNum);
            setPct(r, 10, m.pvSelfUseRate, styles.cellPct);
            setNum(r, 11, m.totalPvCurtailmentKwh, styles.cellNum);
            setPct(r, 12, m.pvCurtailmentRate, styles.cellPct);
            setNum(r, 13, m.totalPvRevenueYuan, styles.cellNum);
            setNum(r, 14, m.totalEssRevenueYuan, styles.cellNum);
            setNum(r, 15, m.totalCombinedRevenueYuan, styles.cellNum);
            setNum(r, 16, m.roofRecommendedCapacityKw, styles.cellNum);
        }
    }

    private void writeMergedHourly8760Sheet(
            SXSSFWorkbook wb,
            StylePalette styles,
            SummaryBundle bundle,
            Integer simYear) {

        int hours = 8760;
        String[] timestamps = new String[hours];
        String[] periodNames = new String[hours];
        double[] baseLoad = new double[hours];
        double[] hpLoad = new double[hours];
        double[] otherLoad = new double[hours];
        double[] totalLoad = new double[hours];
        double[] pvPower = new double[hours];
        double[] pvDirect = new double[hours];
        double[] pvSurplus = new double[hours];
        double[] pvToEss = new double[hours];
        double[] pvCurtail = new double[hours];
        double[] gridSupply = new double[hours];
        double[] essCharge = new double[hours];
        double[] essDischarge = new double[hours];
        double[] soc = new double[hours];
        double[] pvRev = new double[hours];
        double[] essRev = new double[hours];

        for (NodeEntry entry : bundle.flatNodes) {
            if (!entry.includedInAggregation || entry.ownPvConfigMap == null) {
                continue;
            }
            Integer targetYear = simYear != null ? simYear : entry.pvSimYear;
            PvStorageSimulationRequest req = buildRequestFromSavedConfig(
                    entry.project.getProjectId(), entry.ownPvConfigMap, targetYear, true);
            PvStorageSimulationResult res = pvEssEngineService.simulate(req);
            List<PvStorageHourlyRow> rows = res.getHourlyRows();
            if (rows == null) continue;
            int limit = Math.min(hours, rows.size());
            for (int t = 0; t < limit; t++) {
                PvStorageHourlyRow row = rows.get(t);
                if (timestamps[t] == null) {
                    timestamps[t] = row.getTimestamp();
                    periodNames[t] = row.getPeriodType();
                }
                baseLoad[t] += row.getBaseLoad();
                hpLoad[t] += row.getHeatPumpLoad();
                otherLoad[t] += row.getOtherLoad();
                totalLoad[t] += row.getTotalLoad();
                pvPower[t] += row.getPvPower();
                pvDirect[t] += row.getPvDirectToLoad();
                pvSurplus[t] += row.getPvSurplus();
                pvToEss[t] += row.getPvToEssCharge();
                pvCurtail[t] += row.getPvCurtailment();
                gridSupply[t] += row.getGridActualSupply();
                essCharge[t] += row.getTotalEssCharge();
                essDischarge[t] += row.getOverloadEssDischarge() + row.getPeakArbitrageEssDischarge();
                soc[t] += row.getCurrentSocKwh();
                pvRev[t] += row.getPvHourlyRevenue();
                essRev[t] += row.getEssHourlyRevenue();
            }
        }

        Sheet sheet = wb.createSheet("8760逐时合并明细");
        String[] headers = {
                "小时序号", "时间戳", "时段", "合并基础负荷(kW)", "合并热泵负荷(kW)", "合并其他负荷(kW)",
                "合并总负荷(kW)", "合并光伏出力(kW)", "合并光伏直供(kW)", "合并光伏余电(kW)",
                "合并光伏充储能(kW)", "合并光伏弃电(kW)", "合并电网供电(kW)", "合并储能总充(kW)",
                "合并储能总放(kW)", "合并储能SOC(kWh)", "合并光伏收益(元)", "合并储能收益(元)"
        };
        Row h = sheet.createRow(0);
        for (int c = 0; c < headers.length; c++) {
            Cell cell = h.createCell(c);
            cell.setCellValue(headers[c]);
            cell.setCellStyle(styles.header);
            sheet.setColumnWidth(c, c == 1 ? 20 * 256 : 16 * 256);
        }
        for (int t = 0; t < hours; t++) {
            if (timestamps[t] == null) continue;
            Row r = sheet.createRow(t + 1);
            r.createCell(0).setCellValue(t + 1);
            r.createCell(1).setCellValue(timestamps[t]);
            r.createCell(2).setCellValue(periodNames[t] != null ? periodNames[t] : "");
            r.createCell(3).setCellValue(round4(baseLoad[t]));
            r.createCell(4).setCellValue(round4(hpLoad[t]));
            r.createCell(5).setCellValue(round4(otherLoad[t]));
            r.createCell(6).setCellValue(round4(totalLoad[t]));
            r.createCell(7).setCellValue(round4(pvPower[t]));
            r.createCell(8).setCellValue(round4(pvDirect[t]));
            r.createCell(9).setCellValue(round4(pvSurplus[t]));
            r.createCell(10).setCellValue(round4(pvToEss[t]));
            r.createCell(11).setCellValue(round4(pvCurtail[t]));
            r.createCell(12).setCellValue(round4(gridSupply[t]));
            r.createCell(13).setCellValue(round4(essCharge[t]));
            r.createCell(14).setCellValue(round4(essDischarge[t]));
            r.createCell(15).setCellValue(round4(soc[t]));
            r.createCell(16).setCellValue(round4(pvRev[t]));
            r.createCell(17).setCellValue(round4(essRev[t]));
        }
    }

    private PvStorageSimulationRequest buildRequestFromSavedConfig(
            Long projectId,
            Map<String, Object> cfgMap,
            Integer overrideSimYear,
            boolean returnAllHourly) {

        ObjectMapper lenientMapper = objectMapper.copy()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        Map<String, Object> formMap = cfgMap.get("form") instanceof Map
                ? asMap(cfgMap.get("form"))
                : cfgMap;
        PvStorageSimulationRequest req = lenientMapper.convertValue(formMap, PvStorageSimulationRequest.class);
        if (req == null) {
            req = new PvStorageSimulationRequest();
        }
        req.setProjectId(projectId);
        if (overrideSimYear != null) {
            req.setSimYear(overrideSimYear);
        } else if (req.getSimYear() == null) {
            req.setSimYear(2026);
        }
        if (cfgMap.get("tariffConfig") instanceof Map) {
            req.setTariffConfig(lenientMapper.convertValue(cfgMap.get("tariffConfig"), TouTariffConfig.class));
        }
        if (cfgMap.get("hpConfig") instanceof Map) {
            req.setHeatPumpConfig(lenientMapper.convertValue(cfgMap.get("hpConfig"), HeatPumpStrategyConfig.class));
        }
        req.setReturnAllHourly(returnAllHourly);
        return req;
    }

    // ==================== 辅助数据结构与样式工具 ====================

    private static class SummaryBundle {
        NodeEntry rootNode;
        List<NodeEntry> flatNodes;
        Map<Long, Map<String, LoadProjectModuleConfig>> moduleByProj;
        String aggregationMode;
        Map<String, Object> parkBusMetrics;
        List<Map<String, Object>> monthlyMerged;
        List<Map<String, Object>> typicalDay24hMerged;
        List<Map<String, Object>> daily365Merged;
    }

    private static class NodeEntry {
        LoadProject project;
        int depth;
        boolean includedInAggregation;
        SummaryMetrics own;
        SummaryMetrics rollup;
        List<NodeEntry> children = new ArrayList<>();

        Integer pvSimYear;
        Date pvStorageUpdateTime;
        Date rooftopUpdateTime;
        boolean pvStale;
        String pvStaleReason;
        boolean rooftopStale;
        String rooftopStaleReason;
        String baseLoadSourceMode;
        String heatPumpSourceMode;
        Double roofLengthEwM;
        Double roofWidthNsM;
        String roofLimitingFactorLabel;
        String buildingConsumptionType;
        Long simTaskId;
        Integer simTaskYear;
        String simAlgorithmCode;

        Map<String, Object> ownPvConfigMap;
        Map<String, Object> ownPvResultMap;

        boolean isGroup() {
            return project != null && project.isGroupNode();
        }

        String resolvePvStatusLabel() {
            if (isGroup()) {
                return String.format("汇总(%d/%d已测算)", rollup.pvCalculatedCount, rollup.projectCount);
            }
            if (own.pvCalculatedCount > 0) return "已测算";
            if (own.pvConfiguredCount > 0) return "仅配置未测算";
            return "未配置";
        }

        Map<String, Object> toSummaryMap(boolean recursiveChildren) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("projectId", project.getProjectId());
            map.put("parentId", project.getParentId());
            map.put("nodeType", project.getNodeType());
            map.put("projectCode", project.getProjectCode());
            map.put("projectName", project.getProjectName());
            map.put("regionName", project.getRegionName());
            map.put("voltageLevel", project.getVoltageLevel());
            map.put("sceneType", project.getSceneType());
            map.put("defaultYear", project.getDefaultYear());
            map.put("depth", depth);
            map.put("treePath", project.getTreePath());
            map.put("includedInAggregation", includedInAggregation);
            map.put("readOnlyNavGroup", Boolean.TRUE.equals(project.getReadOnlyNavGroup()));

            map.put("pvStatusLabel", resolvePvStatusLabel());
            map.put("pvSimYear", pvSimYear);
            map.put("pvStorageUpdateTime", pvStorageUpdateTime);
            map.put("rooftopUpdateTime", rooftopUpdateTime);
            map.put("pvStale", pvStale);
            map.put("pvStaleReason", pvStaleReason != null ? pvStaleReason : "");
            map.put("rooftopStale", rooftopStale);
            map.put("rooftopStaleReason", rooftopStaleReason != null ? rooftopStaleReason : "");
            map.put("hasStaleModules", isGroup() ? rollup.staleNodeCount > 0 : (pvStale || rooftopStale));
            map.put("staleNodeCount", isGroup() ? rollup.staleNodeCount : ((pvStale || rooftopStale) ? 1 : 0));
            map.put("baseLoadSourceMode", baseLoadSourceMode);
            map.put("heatPumpSourceMode", heatPumpSourceMode);
            map.put("roofLengthEwM", roofLengthEwM);
            map.put("roofWidthNsM", roofWidthNsM);
            map.put("roofLimitingFactorLabel", roofLimitingFactorLabel);
            map.put("buildingConsumptionType", buildingConsumptionType);
            map.put("simTaskId", simTaskId);
            map.put("simTaskYear", simTaskYear);
            map.put("simAlgorithmCode", simAlgorithmCode);

            map.put("own", own.toMap());
            map.put("rollup", rollup.toMap());
            // activeMetrics：对于 GROUP 返回 rollup，对于 PROJECT 返回 own（方便前端直接展示树形表格列）
            map.put("metrics", isGroup() ? rollup.toMap() : own.toMap());

            if (recursiveChildren) {
                List<Map<String, Object>> childMaps = new ArrayList<>();
                for (NodeEntry c : children) {
                    childMaps.add(c.toSummaryMap(true));
                }
                map.put("children", childMaps);
            }
            return map;
        }
    }

    private static class SummaryMetrics {
        int totalNodes;
        int projectCount;
        int groupCount;
        int pvConfiguredCount;
        int pvCalculatedCount;
        int rooftopCalculatedCount;
        int simTaskProjectCount;
        int scadaConfiguredCount;
        int staleNodeCount;

        int pvModuleCount;
        double pvInstalledCapKw;
        double essMaxCapacityKwh;
        double transformerPowerKw;
        double sumIndividualPeakLoadKw;
        double coincidentPeakLoadKw;
        double coincidenceFactor;
        int coincidentOverloadHours;

        double totalBaseLoadKwh;
        double totalHeatPumpKwh;
        double totalOtherLoadKwh;
        double totalLoadKwh;
        double totalPvGenKwh;
        double totalPvDirectKwh;
        double pvSelfUseRate;
        double totalPvCurtailmentKwh;
        double pvCurtailmentRate;
        double totalPvConsumedKwh;
        double totalGridSupplyKwh;
        double totalEssChargeKwh;
        double totalPvToEssKwh;
        double totalGridToEssKwh;
        double totalEssDischargeKwh;
        double totalPvRevenueYuan;
        double pvAvgPriceByGen;
        double pvAvgPriceByConsumed;
        double totalEssRevenueYuan;
        double totalCombinedRevenueYuan;
        double baselineGridCostYuan;
        double actualGridCostYuan;
        double actualTotalSavingsYuan;
        double annualExtrapolatedPvRev;
        double annualExtrapolatedEssRev;
        double annualExtrapolatedTotalRev;
        double totalHeatPumpCostYuan;
        double heatPumpAvgPrice;
        double totalNormalGridCostYuan;
        int overloadHours;
        int shortageHours;

        int roofTheoreticalModuleCount;
        int roofObstacleDeductionCount;
        int roofPhysicalModuleCount;
        double roofPhysicalCapacityKw;
        int roofRecommendedModuleCount;
        double roofRecommendedCapacityKw;
        double roofConsumptionLimitKw;

        long batchCount;
        long aggregatedDayCount;
        long simTaskCount;
        double simTotalActiveEnergyWh;
        double simPeakActivePowerSumW;

        void addFrom(SummaryMetrics o) {
            if (o == null) return;
            this.totalNodes += o.totalNodes;
            this.projectCount += o.projectCount;
            this.groupCount += o.groupCount;
            this.pvConfiguredCount += o.pvConfiguredCount;
            this.pvCalculatedCount += o.pvCalculatedCount;
            this.rooftopCalculatedCount += o.rooftopCalculatedCount;
            this.simTaskProjectCount += o.simTaskProjectCount;
            this.scadaConfiguredCount += o.scadaConfiguredCount;
            this.staleNodeCount += o.staleNodeCount;

            this.pvModuleCount += o.pvModuleCount;
            this.pvInstalledCapKw += o.pvInstalledCapKw;
            this.essMaxCapacityKwh += o.essMaxCapacityKwh;
            this.transformerPowerKw += o.transformerPowerKw;

            this.totalBaseLoadKwh += o.totalBaseLoadKwh;
            this.totalHeatPumpKwh += o.totalHeatPumpKwh;
            this.totalOtherLoadKwh += o.totalOtherLoadKwh;
            this.totalLoadKwh += o.totalLoadKwh;
            this.totalPvGenKwh += o.totalPvGenKwh;
            this.totalPvDirectKwh += o.totalPvDirectKwh;
            this.totalPvCurtailmentKwh += o.totalPvCurtailmentKwh;
            this.totalPvConsumedKwh += o.totalPvConsumedKwh;
            this.totalGridSupplyKwh += o.totalGridSupplyKwh;
            this.totalEssChargeKwh += o.totalEssChargeKwh;
            this.totalPvToEssKwh += o.totalPvToEssKwh;
            this.totalGridToEssKwh += o.totalGridToEssKwh;
            this.totalEssDischargeKwh += o.totalEssDischargeKwh;
            this.totalPvRevenueYuan += o.totalPvRevenueYuan;
            this.totalEssRevenueYuan += o.totalEssRevenueYuan;
            this.totalCombinedRevenueYuan += o.totalCombinedRevenueYuan;
            this.baselineGridCostYuan += o.baselineGridCostYuan;
            this.actualGridCostYuan += o.actualGridCostYuan;
            this.actualTotalSavingsYuan += o.actualTotalSavingsYuan;
            this.annualExtrapolatedPvRev += o.annualExtrapolatedPvRev;
            this.annualExtrapolatedEssRev += o.annualExtrapolatedEssRev;
            this.annualExtrapolatedTotalRev += o.annualExtrapolatedTotalRev;
            this.totalHeatPumpCostYuan += o.totalHeatPumpCostYuan;
            this.totalNormalGridCostYuan += o.totalNormalGridCostYuan;
            this.overloadHours += o.overloadHours;
            this.shortageHours += o.shortageHours;

            this.roofTheoreticalModuleCount += o.roofTheoreticalModuleCount;
            this.roofObstacleDeductionCount += o.roofObstacleDeductionCount;
            this.roofPhysicalModuleCount += o.roofPhysicalModuleCount;
            this.roofPhysicalCapacityKw += o.roofPhysicalCapacityKw;
            this.roofRecommendedModuleCount += o.roofRecommendedModuleCount;
            this.roofRecommendedCapacityKw += o.roofRecommendedCapacityKw;
            this.roofConsumptionLimitKw += o.roofConsumptionLimitKw;

            this.batchCount += o.batchCount;
            this.aggregatedDayCount += o.aggregatedDayCount;
            this.simTaskCount += o.simTaskCount;
            this.simTotalActiveEnergyWh += o.simTotalActiveEnergyWh;
            this.simPeakActivePowerSumW += o.simPeakActivePowerSumW;
        }

        void recomputeRatios() {
            double consumedPv = totalPvConsumedKwh > 1e-9
                    ? totalPvConsumedKwh
                    : Math.max(0.0, totalPvDirectKwh + totalPvToEssKwh);
            this.pvSelfUseRate = totalPvGenKwh > 1e-9 ? (consumedPv / totalPvGenKwh) * 100.0 : 0.0;
            this.pvCurtailmentRate = totalPvGenKwh > 1e-9 ? (totalPvCurtailmentKwh / totalPvGenKwh) * 100.0 : 0.0;
            this.pvAvgPriceByGen = totalPvGenKwh > 1e-9 ? (totalPvRevenueYuan / totalPvGenKwh) : 0.0;
            this.pvAvgPriceByConsumed = consumedPv > 1e-9 ? (totalPvRevenueYuan / consumedPv) : 0.0;
            this.heatPumpAvgPrice = totalHeatPumpKwh > 1e-9 ? (totalHeatPumpCostYuan / totalHeatPumpKwh) : 0.0;
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("totalNodes", totalNodes);
            m.put("projectCount", projectCount);
            m.put("groupCount", groupCount);
            m.put("pvConfiguredCount", pvConfiguredCount);
            m.put("pvCalculatedCount", pvCalculatedCount);
            m.put("rooftopCalculatedCount", rooftopCalculatedCount);
            m.put("simTaskProjectCount", simTaskProjectCount);
            m.put("scadaConfiguredCount", scadaConfiguredCount);
            m.put("staleNodeCount", staleNodeCount);

            m.put("pvModuleCount", pvModuleCount);
            m.put("pvInstalledCapKw", round2(pvInstalledCapKw));
            m.put("essMaxCapacityKwh", round2(essMaxCapacityKwh));
            m.put("transformerPowerKw", round2(transformerPowerKw));
            m.put("sumIndividualPeakLoadKw", round2(sumIndividualPeakLoadKw));
            m.put("coincidentPeakLoadKw", round2(coincidentPeakLoadKw));
            m.put("coincidenceFactor", round4(coincidenceFactor));
            m.put("coincidentOverloadHours", coincidentOverloadHours);

            m.put("totalBaseLoadKwh", round2(totalBaseLoadKwh));
            m.put("totalHeatPumpKwh", round2(totalHeatPumpKwh));
            m.put("totalOtherLoadKwh", round2(totalOtherLoadKwh));
            m.put("totalLoadKwh", round2(totalLoadKwh));
            m.put("totalPvGenKwh", round2(totalPvGenKwh));
            m.put("totalPvDirectKwh", round2(totalPvDirectKwh));
            m.put("pvSelfUseRate", round2(pvSelfUseRate));
            m.put("totalPvCurtailmentKwh", round2(totalPvCurtailmentKwh));
            m.put("pvCurtailmentRate", round2(pvCurtailmentRate));
            m.put("totalPvConsumedKwh", round2(totalPvConsumedKwh));
            m.put("totalGridSupplyKwh", round2(totalGridSupplyKwh));
            m.put("totalEssChargeKwh", round2(totalEssChargeKwh));
            m.put("totalPvToEssKwh", round2(totalPvToEssKwh));
            m.put("totalGridToEssKwh", round2(totalGridToEssKwh));
            m.put("totalEssDischargeKwh", round2(totalEssDischargeKwh));
            m.put("totalPvRevenueYuan", round2(totalPvRevenueYuan));
            m.put("pvAvgPriceByGen", round4(pvAvgPriceByGen));
            m.put("pvAvgPriceByConsumed", round4(pvAvgPriceByConsumed));
            m.put("totalEssRevenueYuan", round2(totalEssRevenueYuan));
            m.put("totalCombinedRevenueYuan", round2(totalCombinedRevenueYuan));
            m.put("baselineGridCostYuan", round2(baselineGridCostYuan));
            m.put("actualGridCostYuan", round2(actualGridCostYuan));
            m.put("actualTotalSavingsYuan", round2(actualTotalSavingsYuan));
            m.put("annualExtrapolatedPvRev", round2(annualExtrapolatedPvRev));
            m.put("annualExtrapolatedEssRev", round2(annualExtrapolatedEssRev));
            m.put("annualExtrapolatedTotalRev", round2(annualExtrapolatedTotalRev));
            m.put("totalHeatPumpCostYuan", round2(totalHeatPumpCostYuan));
            m.put("heatPumpAvgPrice", round4(heatPumpAvgPrice));
            m.put("totalNormalGridCostYuan", round2(totalNormalGridCostYuan));
            m.put("overloadHours", overloadHours);
            m.put("shortageHours", shortageHours);

            m.put("roofTheoreticalModuleCount", roofTheoreticalModuleCount);
            m.put("roofObstacleDeductionCount", roofObstacleDeductionCount);
            m.put("roofPhysicalModuleCount", roofPhysicalModuleCount);
            m.put("roofPhysicalCapacityKw", round2(roofPhysicalCapacityKw));
            m.put("roofRecommendedModuleCount", roofRecommendedModuleCount);
            m.put("roofRecommendedCapacityKw", round2(roofRecommendedCapacityKw));
            m.put("roofConsumptionLimitKw", round2(roofConsumptionLimitKw));

            m.put("batchCount", batchCount);
            m.put("aggregatedDayCount", aggregatedDayCount);
            m.put("simTaskCount", simTaskCount);
            m.put("simTotalActiveEnergyWh", round2(simTotalActiveEnergyWh));
            m.put("simPeakActivePowerSumW", round2(simPeakActivePowerSumW));
            return m;
        }
    }

    private static class StylePalette {
        CellStyle title;
        CellStyle header;
        CellStyle cellText;
        CellStyle cellNum;
        CellStyle cellInt;
        CellStyle cellPct;
        CellStyle groupText;
        CellStyle groupNum;
        CellStyle groupInt;
        CellStyle groupPct;
        CellStyle totalText;
        CellStyle totalNum;
        CellStyle totalInt;
        CellStyle totalPct;
    }

    private StylePalette createStylePalette(Workbook wb) {
        StylePalette p = new StylePalette();
        DataFormat fmt = wb.createDataFormat();
        short numFmt = fmt.getFormat("#,##0.00");
        short intFmt = fmt.getFormat("#,##0");
        short pctFmt = fmt.getFormat("0.00\"%\"");

        Font titleFont = wb.createFont();
        titleFont.setBold(true);
        titleFont.setFontHeightInPoints((short) 14);
        p.title = wb.createCellStyle();
        p.title.setFont(titleFont);

        Font headerFont = wb.createFont();
        headerFont.setBold(true);
        headerFont.setColor(IndexedColors.WHITE.getIndex());
        p.header = wb.createCellStyle();
        p.header.setFont(headerFont);
        p.header.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
        p.header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        p.header.setAlignment(HorizontalAlignment.CENTER);
        p.header.setVerticalAlignment(VerticalAlignment.CENTER);
        applyThinBorder(p.header);

        p.cellText = baseCellStyle(wb, false, IndexedColors.WHITE.getIndex(), HorizontalAlignment.LEFT);
        p.cellNum = baseCellStyle(wb, false, IndexedColors.WHITE.getIndex(), HorizontalAlignment.RIGHT);
        p.cellNum.setDataFormat(numFmt);
        p.cellInt = baseCellStyle(wb, false, IndexedColors.WHITE.getIndex(), HorizontalAlignment.RIGHT);
        p.cellInt.setDataFormat(intFmt);
        p.cellPct = baseCellStyle(wb, false, IndexedColors.WHITE.getIndex(), HorizontalAlignment.RIGHT);
        p.cellPct.setDataFormat(pctFmt);

        p.groupText = baseCellStyle(wb, true, IndexedColors.PALE_BLUE.getIndex(), HorizontalAlignment.LEFT);
        p.groupNum = baseCellStyle(wb, true, IndexedColors.PALE_BLUE.getIndex(), HorizontalAlignment.RIGHT);
        p.groupNum.setDataFormat(numFmt);
        p.groupInt = baseCellStyle(wb, true, IndexedColors.PALE_BLUE.getIndex(), HorizontalAlignment.RIGHT);
        p.groupInt.setDataFormat(intFmt);
        p.groupPct = baseCellStyle(wb, true, IndexedColors.PALE_BLUE.getIndex(), HorizontalAlignment.RIGHT);
        p.groupPct.setDataFormat(pctFmt);

        p.totalText = baseCellStyle(wb, true, IndexedColors.LEMON_CHIFFON.getIndex(), HorizontalAlignment.LEFT);
        p.totalNum = baseCellStyle(wb, true, IndexedColors.LEMON_CHIFFON.getIndex(), HorizontalAlignment.RIGHT);
        p.totalNum.setDataFormat(numFmt);
        p.totalInt = baseCellStyle(wb, true, IndexedColors.LEMON_CHIFFON.getIndex(), HorizontalAlignment.RIGHT);
        p.totalInt.setDataFormat(intFmt);
        p.totalPct = baseCellStyle(wb, true, IndexedColors.LEMON_CHIFFON.getIndex(), HorizontalAlignment.RIGHT);
        p.totalPct.setDataFormat(pctFmt);
        return p;
    }

    private CellStyle baseCellStyle(Workbook wb, boolean bold, short fillColor, HorizontalAlignment align) {
        CellStyle s = wb.createCellStyle();
        if (bold) {
            Font f = wb.createFont();
            f.setBold(true);
            s.setFont(f);
        }
        if (fillColor != IndexedColors.WHITE.getIndex()) {
            s.setFillForegroundColor(fillColor);
            s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        }
        s.setAlignment(align);
        s.setVerticalAlignment(VerticalAlignment.CENTER);
        applyThinBorder(s);
        return s;
    }

    private void applyThinBorder(CellStyle s) {
        s.setBorderTop(BorderStyle.THIN);
        s.setBorderBottom(BorderStyle.THIN);
        s.setBorderLeft(BorderStyle.THIN);
        s.setBorderRight(BorderStyle.THIN);
    }

    private void setStr(Row r, int col, String val, CellStyle style) {
        Cell c = r.createCell(col);
        String safeVal = val != null ? val : "";
        if (!safeVal.isEmpty()) {
            String trimmed = safeVal.trim();
            char rawFirst = safeVal.charAt(0);
            char trimFirst = trimmed.isEmpty() ? rawFirst : trimmed.charAt(0);
            if (rawFirst == '=' || rawFirst == '+' || rawFirst == '-' || rawFirst == '@'
                    || rawFirst == '\t' || rawFirst == '\r'
                    || trimFirst == '=' || trimFirst == '+' || trimFirst == '-' || trimFirst == '@') {
                safeVal = "'" + safeVal;
            }
        }
        c.setCellValue(safeVal);
        c.setCellStyle(style);
    }

    private void setNum(Row r, int col, double val, CellStyle style) {
        Cell c = r.createCell(col);
        c.setCellValue(Double.isFinite(val) ? round2(val) : 0.0);
        c.setCellStyle(style);
    }

    private void setPct(Row r, int col, double pctVal, CellStyle style) {
        Cell c = r.createCell(col);
        c.setCellValue(Double.isFinite(pctVal) ? round2(pctVal) : 0.0);
        c.setCellStyle(style);
    }

    private void setInt(Row r, int col, int val, CellStyle style) {
        Cell c = r.createCell(col);
        c.setCellValue(val);
        c.setCellStyle(style);
    }

    private void collectIds(LoadProject node, List<Long> ids) {
        ids.add(node.getProjectId());
        if (node.getChildren() != null) {
            for (LoadProject c : node.getChildren()) {
                collectIds(c, ids);
            }
        }
    }

    private void collectNodeEntriesPreOrder(NodeEntry node, List<NodeEntry> out) {
        out.add(node);
        for (NodeEntry c : node.children) {
            collectNodeEntriesPreOrder(c, out);
        }
    }

    private Set<Long> toIdSet(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> set = new LinkedHashSet<>();
        for (Long id : ids) {
            if (id != null && id > 0L) {
                set.add(id);
            }
        }
        return set;
    }

    private int extractPvModuleCount(Map<String, Object> pvMods) {
        if (pvMods == null || pvMods.isEmpty()) {
            return 0;
        }
        Object areasObj = pvMods.get("areas");
        if (areasObj instanceof List) {
            int sum = 0;
            for (Object item : (List<?>) areasObj) {
                Map<String, Object> areaMap = asMap(item);
                sum += Math.max(0, asInt(areaMap.get("count"), 0));
            }
            return sum;
        }
        return asInt(pvMods.get("canteen"), 0)
                + asInt(pvMods.get("building"), 0)
                + asInt(pvMods.get("meeting"), 0);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonMap(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            Object parsed = objectMapper.readValue(json, Object.class);
            return (parsed instanceof Map) ? (Map<String, Object>) parsed : Collections.emptyMap();
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object obj) {
        return (obj instanceof Map) ? (Map<String, Object>) obj : Collections.emptyMap();
    }

    @SuppressWarnings("unchecked")
    private List<Object> asList(Object obj) {
        return (obj instanceof List) ? (List<Object>) obj : Collections.emptyList();
    }

    private double asDouble(Object obj, double def) {
        if (obj instanceof Number) {
            double v = ((Number) obj).doubleValue();
            return Double.isFinite(v) ? v : def;
        }
        if (obj != null) {
            try {
                double v = Double.parseDouble(String.valueOf(obj).trim());
                return Double.isFinite(v) ? v : def;
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private int asInt(Object obj, int def) {
        if (obj instanceof Number) {
            return ((Number) obj).intValue();
        }
        if (obj != null) {
            try {
                return (int) Math.round(Double.parseDouble(String.valueOf(obj).trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private Integer asInteger(Object obj, Integer def) {
        if (obj instanceof Number) {
            return ((Number) obj).intValue();
        }
        if (obj != null) {
            try {
                return Integer.parseInt(String.valueOf(obj).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private String asString(Object obj, String def) {
        return obj != null ? String.valueOf(obj) : def;
    }

    private static double round2(double v) {
        return Double.isFinite(v) ? Math.round(v * 100.0) / 100.0 : 0.0;
    }

    private static double round4(double v) {
        return Double.isFinite(v) ? Math.round(v * 10000.0) / 10000.0 : 0.0;
    }

    private String repeat(String s, int n) {
        if (n <= 0) return "";
        StringBuilder sb = new StringBuilder(s.length() * n);
        for (int i = 0; i < n; i++) sb.append(s);
        return sb.toString();
    }

    private String sceneLabel(String code) {
        if (code == null) return "通用综合";
        switch (code.toUpperCase()) {
            case "OFFICE": return "办公楼/政务";
            case "SCHOOL": return "学校/寒暑假";
            case "HOSPITAL_24H": return "医院24小时";
            case "NORTH_HEATING": return "北方电采暖";
            case "MUNICIPAL_STREETLIGHT": return "市政路灯照明";
            default: return "通用综合";
        }
    }

    private String resolveCurrentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getName() != null && !auth.getName().trim().isEmpty()
                && !"anonymousUser".equalsIgnoreCase(auth.getName())) {
            return auth.getName().trim();
        }
        return "admin";
    }
}
