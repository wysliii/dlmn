package com.ruoyi.loadsim.heatload.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadProjectModuleConfig;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.*;
import com.ruoyi.loadsim.heatload.engine.HeatLoadCalculator;
import com.ruoyi.loadsim.heatload.engine.HeatLoadEnums;
import com.ruoyi.loadsim.heatload.engine.HeatLoadParamRegistry;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.security.ProjectAccessService;
import com.ruoyi.system.service.SysWeatherParamService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 供暖设计热负荷业务编排服务（读写 HEAT_LOAD_CALC 方案、无状态试算、拉取式上游变更感知、导入导出）
 */
@Service
public class HeatLoadCalcService {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final LoadProjectMapper projectMapper;
    private final LoadProjectModuleConfigService moduleConfigService;
    private final ProjectAccessService projectAccessService;
    private final HeatLoadPrefillService prefillService;
    private final HeatLoadExcelService excelService;
    private final HeatLoadPdfService pdfService;
    private final SysWeatherParamService weatherParamService;
    private final ObjectMapper objectMapper;
    private final HeatLoadParamRegistry paramRegistry = HeatLoadParamRegistry.getDefault();
    private final HeatLoadCalculator calculator = new HeatLoadCalculator(paramRegistry);

    public HeatLoadCalcService(
            LoadProjectMapper projectMapper,
            LoadProjectModuleConfigService moduleConfigService,
            ProjectAccessService projectAccessService,
            HeatLoadPrefillService prefillService,
            HeatLoadExcelService excelService,
            HeatLoadPdfService pdfService,
            SysWeatherParamService weatherParamService,
            ObjectMapper objectMapper) {
        this.projectMapper = projectMapper;
        this.moduleConfigService = moduleConfigService;
        this.projectAccessService = projectAccessService;
        this.prefillService = prefillService;
        this.excelService = excelService;
        this.pdfService = pdfService;
        this.weatherParamService = weatherParamService;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> getParamsPayload() {
        weatherParamService.refreshRegistryCache();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("version", paramRegistry.getVersion());
        out.put("standardName", paramRegistry.getLibrary().getStandardName());
        out.put("cities", paramRegistry.getCities());
        out.put("envelopeTiers", paramRegistry.getLibrary().getEnvelopeTiers());
        out.put("eraDefaults", paramRegistry.getLibrary().getEraDefaults());
        out.put("solarGainWm2", paramRegistry.getLibrary().getSolarGainWm2());
        out.put("referenceNotes", paramRegistry.getLibrary().getReferenceNotes());

        List<Map<String, Object>> terminals = new ArrayList<>();
        for (HeatLoadEnums.Terminal t : HeatLoadEnums.Terminal.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", t.getCode());
            m.put("label", t.getLabel());
            m.put("heightRatePerM", t.getHeightRatePerM());
            m.put("heightCap", t.getHeightCap());
            terminals.add(m);
        }
        out.put("terminals", terminals);

        List<Map<String, String>> orientations = new ArrayList<>();
        for (HeatLoadEnums.Orientation o : HeatLoadEnums.Orientation.values()) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("code", o.getCode());
            m.put("label", o.getLabel());
            orientations.add(m);
        }
        out.put("orientations", orientations);

        List<Map<String, String>> solarLevels = new ArrayList<>();
        for (HeatLoadEnums.SolarLevel s : HeatLoadEnums.SolarLevel.values()) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("code", s.getCode());
            m.put("label", s.getLabel());
            solarLevels.add(m);
        }
        out.put("solarLevels", solarLevels);
        return out;
    }

    public Map<String, Object> getDetail(Long projectId) {
        Long pid = projectId;
        if (pid == null || pid <= 0L) {
            pid = projectAccessService.resolveTargetLeafProjectId(null);
        } else {
            projectAccessService.checkProjectReadable(pid);
        }
        LoadProject project = projectMapper.selectById(pid);
        if (project == null) {
            throw new IllegalArgumentException("未找到指定的项目 (ID=" + pid + ")");
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("projectId", pid);
        out.put("projectName", project.getProjectName());
        out.put("nodeType", project.getNodeType());
        out.put("readOnlyGroup", project.isGroupNode());
        out.put("paramVersion", paramRegistry.getVersion());

        if (project.isGroupNode()) {
            out.put("exists", false);
            out.put("config", null);
            out.put("result", null);
            out.put("upstreamChanged", false);
            return out;
        }

        String latestHash = prefillService.computeUpstreamHash(pid);
        LoadProjectModuleConfig entity = moduleConfigService.getEntity(pid, HeatLoadEnums.MODULE_KEY);
        if (entity != null && entity.getConfigJson() != null && !entity.getConfigJson().trim().isEmpty()) {
            HeatLoadConfig savedCfg = readJson(entity.getConfigJson(), HeatLoadConfig.class);
            HeatLoadResult savedRes = entity.getResultJson() != null && !entity.getResultJson().trim().isEmpty()
                    ? readJson(entity.getResultJson(), HeatLoadResult.class)
                    : calculator.calculate(savedCfg, entity.getUpdateBy());

            String savedHash = savedCfg.getPrefill() != null ? savedCfg.getPrefill().getPrefillHash() : null;
            boolean changed = savedHash != null && !savedHash.isEmpty() && !savedHash.equals(latestHash);

            out.put("exists", true);
            out.put("config", savedCfg);
            out.put("result", savedRes);
            out.put("updateBy", entity.getUpdateBy());
            out.put("updateTime", entity.getUpdateTime());
            out.put("upstreamChanged", changed);
            out.put("upstreamChangeReason", changed ? "项目收资表供暖/分栋信息或项目所在地在保存后发生过变更，可点击「从收资同步更新」查看差异" : "");
            out.put("paramVersionOutdated", savedCfg.getParamVersion() != null && !savedCfg.getParamVersion().equals(paramRegistry.getVersion()));
        } else {
            HeatLoadConfig draft = prefillService.buildInitialConfig(project);
            HeatLoadResult draftRes = calculator.calculate(draft, null);
            out.put("exists", false);
            out.put("config", draft);
            out.put("result", draftRes);
            out.put("upstreamChanged", false);
            out.put("upstreamChangeReason", "");
            out.put("paramVersionOutdated", false);
        }
        return out;
    }

    public HeatLoadResult calculate(HeatLoadConfig config, String username) {
        return calculator.calculate(config, username);
    }

    public Map<String, Object> save(Long projectId, HeatLoadConfig config, String username) {
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        if (config == null) {
            throw new IllegalArgumentException("请提供有效的热负荷计算配置");
        }
        HeatLoadResult result = calculator.calculate(config, username);
        validateCanSaveOrExport(config, result);

        config.setParamVersion(paramRegistry.getVersion());
        if (config.getPrefill() == null) {
            config.setPrefill(new PrefillMeta());
        }
        config.getPrefill().setPrefillHash(prefillService.computeUpstreamHash(projectId));
        config.getPrefill().setSyncedAt(LocalDateTime.now().format(TS_FMT));
        if (config.getReportMeta() == null) {
            config.setReportMeta(new ReportMeta());
        }
        if (config.getReportMeta().getProjectTitle() == null || config.getReportMeta().getProjectTitle().trim().isEmpty()) {
            config.getReportMeta().setProjectTitle(project.getProjectName());
        }

        LoadProjectModuleConfig saved = moduleConfigService.savePayload(
                projectId, HeatLoadEnums.MODULE_KEY, config, result, username);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("projectId", projectId);
        out.put("exists", true);
        out.put("config", config);
        out.put("result", result);
        out.put("updateBy", saved.getUpdateBy());
        out.put("updateTime", saved.getUpdateTime());
        out.put("upstreamChanged", false);
        return out;
    }

    public Map<String, Object> getPrefillDiff(Long projectId, String scenarioKey) {
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        LoadProjectModuleConfig entity = moduleConfigService.getEntity(projectId, HeatLoadEnums.MODULE_KEY);
        HeatLoadConfig savedCfg = entity != null && entity.getConfigJson() != null
                ? readJson(entity.getConfigJson(), HeatLoadConfig.class)
                : null;
        String key = (scenarioKey != null && !scenarioKey.trim().isEmpty()) ? scenarioKey : HeatLoadEnums.SCENARIO_BASELINE;
        ScenarioConfig curSc = savedCfg != null && savedCfg.getScenarios() != null ? savedCfg.getScenarios().get(key) : null;
        List<PrefillDiffItem> diffs = curSc != null
                ? prefillService.computePrefillDiff(projectId, curSc)
                : Collections.emptyList();

        HeatLoadConfig fresh = prefillService.buildInitialConfig(project);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("diffs", diffs);
        out.put("freshScenario", fresh.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE));
        out.put("prefillHash", fresh.getPrefill().getPrefillHash());
        return out;
    }

    public void acknowledgeUpstreamChange(Long projectId, String username) {
        projectAccessService.checkLeafProjectExecutable(projectId);
        LoadProjectModuleConfig entity = moduleConfigService.getEntity(projectId, HeatLoadEnums.MODULE_KEY);
        if (entity == null || entity.getConfigJson() == null) {
            return;
        }
        HeatLoadConfig savedCfg = readJson(entity.getConfigJson(), HeatLoadConfig.class);
        Object savedRes = entity.getResultJson() != null ? readJson(entity.getResultJson(), Object.class) : null;
        if (savedCfg.getPrefill() == null) {
            savedCfg.setPrefill(new PrefillMeta());
        }
        savedCfg.getPrefill().setPrefillHash(prefillService.computeUpstreamHash(projectId));
        moduleConfigService.savePayload(projectId, HeatLoadEnums.MODULE_KEY, savedCfg, savedRes, username);
    }

    public Map<String, Object> importExcelScenario(InputStream is, String username) throws IOException {
        ScenarioConfig sc = excelService.parseExcelToScenario(is);
        HeatLoadConfig tmp = new HeatLoadConfig();
        tmp.getScenarios().put(HeatLoadEnums.SCENARIO_BASELINE, sc);
        HeatLoadResult res = calculator.calculate(tmp, username);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scenario", sc);
        out.put("result", res.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE));
        return out;
    }

    public byte[] exportPdf(ExportPdfRequest req, String username) throws IOException {
        ResolvedExportData data = resolveExportData(req.getProjectId(), req.getConfig(), req.getScenarioKey(), username);
        return pdfService.generateReportPdf(
                data.config, data.result, data.scenarioKey,
                req.isIncludeParamAppendix(), req.isIncludeComparison(),
                req.getReportMeta(), data.projectName, username);
    }

    public byte[] exportExcel(Long projectId, String scenarioKey, String username) throws IOException {
        ResolvedExportData data = resolveExportData(projectId, null, scenarioKey, username);
        ScenarioConfig sc = data.config.getScenarios().get(data.scenarioKey);
        return excelService.exportLiveFormulaWorkbook(sc, data.projectName);
    }

    public byte[] exportCsv(Long projectId, String scenarioKey, String username) {
        ResolvedExportData data = resolveExportData(projectId, null, scenarioKey, username);
        ScenarioConfig sc = data.config.getScenarios().get(data.scenarioKey);
        ScenarioResult sr = data.result.getScenarios().get(data.scenarioKey);
        return excelService.exportCsv(sc, sr, data.projectName);
    }

    public String resolveProjectName(Long projectId) {
        if (projectId == null) return "供暖项目";
        LoadProject p = projectMapper.selectById(projectId);
        return p != null && p.getProjectName() != null ? p.getProjectName() : "项目" + projectId;
    }

    private ResolvedExportData resolveExportData(Long projectId, HeatLoadConfig bodyConfig, String scenarioKey, String username) {
        String projectName = "供暖项目";
        HeatLoadConfig cfg = bodyConfig;
        if (projectId != null && projectId > 0L) {
            projectAccessService.checkProjectReadable(projectId);
            LoadProject p = projectMapper.selectById(projectId);
            if (p != null && p.getProjectName() != null) {
                projectName = p.getProjectName();
            }
            if (cfg == null) {
                LoadProjectModuleConfig entity = moduleConfigService.getEntity(projectId, HeatLoadEnums.MODULE_KEY);
                if (entity == null || entity.getConfigJson() == null) {
                    throw new IllegalArgumentException("当前项目尚未保存供暖设计热负荷计算方案，请先保存后再导出");
                }
                cfg = readJson(entity.getConfigJson(), HeatLoadConfig.class);
            }
        }
        if (cfg == null) {
            throw new IllegalArgumentException("缺少可供导出的热负荷计算数据");
        }
        HeatLoadResult res = calculator.calculate(cfg, username);
        String useKey = (scenarioKey != null && cfg.getScenarios().containsKey(scenarioKey) && res.getScenarios().containsKey(scenarioKey))
                ? scenarioKey : res.getActiveScenario();
        ScenarioResult targetRes = res.getScenarios().get(useKey);
        if (targetRes == null || !targetRes.getChecks().isCanSaveAndExport()) {
            String reason = targetRes != null && !targetRes.getChecks().getBlockReasons().isEmpty()
                    ? String.join("；", targetRes.getChecks().getBlockReasons())
                    : "数据未通过校验";
            throw new IllegalArgumentException("无法导出正式计算书：" + reason);
        }
        return new ResolvedExportData(cfg, res, useKey, projectName);
    }

    private void validateCanSaveOrExport(HeatLoadConfig cfg, HeatLoadResult res) {
        ScenarioResult baseRes = res.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
        if (baseRes == null || !baseRes.getChecks().isCanSaveAndExport()) {
            String msg = baseRes != null && !baseRes.getChecks().getBlockReasons().isEmpty()
                    ? String.join("；", baseRes.getChecks().getBlockReasons())
                    : "现状基准工况存在未填项或校验错误";
            throw new IllegalArgumentException("保存失败（现状基准工况）：" + msg);
        }
        if (cfg.isRetrofitEnabled()) {
            ScenarioResult retroRes = res.getScenarios().get(HeatLoadEnums.SCENARIO_RETROFIT);
            if (retroRes != null && !retroRes.getChecks().isCanSaveAndExport()) {
                String msg = !retroRes.getChecks().getBlockReasons().isEmpty()
                        ? String.join("；", retroRes.getChecks().getBlockReasons())
                        : "节能改造对比工况存在未填项或校验错误";
                throw new IllegalArgumentException("保存失败（节能改造后工况）：" + msg);
            }
        }
    }

    private <T> T readJson(String json, Class<T> clazz) {
        try {
            return objectMapper.readValue(json, clazz);
        } catch (Exception ex) {
            throw new IllegalStateException("反序列化热负荷方案数据失败", ex);
        }
    }

    private static final class ResolvedExportData {
        final HeatLoadConfig config;
        final HeatLoadResult result;
        final String scenarioKey;
        final String projectName;

        ResolvedExportData(HeatLoadConfig config, HeatLoadResult result, String scenarioKey, String projectName) {
            this.config = config;
            this.result = result;
            this.scenarioKey = scenarioKey;
            this.projectName = projectName;
        }
    }
}
