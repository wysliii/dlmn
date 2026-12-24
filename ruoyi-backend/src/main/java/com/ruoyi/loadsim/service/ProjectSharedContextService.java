package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.*;
import com.ruoyi.loadsim.mapper.*;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurvey;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyFileMapper;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyMapper;
import com.ruoyi.loadsim.survey.service.SurveyTemplateRegistry;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 项目级跨模块数据共享上下文服务：
 * 将同一项目下的项目基础信息、原始/汇总负荷、手动日数据、质量状态、8760模拟任务、
 * 混凝土屋面光伏评估、光储荷8760测算与组态画布状态聚合成统一的共享视图，确保全链路数据通用与联动。
 */
@Service
public class ProjectSharedContextService {

    private final LoadProjectService projectService;
    private final LoadImportBatchMapper batchMapper;
    private final LoadAggregatedDataMapper aggregatedDataMapper;
    private final ManualDayDataMapper manualDayDataMapper;
    private final LoadQualityIssueMapper qualityIssueMapper;
    private final LoadSimTaskMapper simTaskMapper;
    private final LoadSimulated8760Mapper simulated8760Mapper;
    private final LoadProjectModuleConfigService moduleConfigService;

    @Autowired(required = false)
    private CategorizedDatasetService categorizedDatasetService;

    @Autowired(required = false)
    private ProjectAccessService projectAccessService;

    @Autowired(required = false)
    private LoadProjectSurveyMapper surveyMapper;

    @Autowired(required = false)
    private LoadProjectSurveyFileMapper surveyFileMapper;

    public ProjectSharedContextService(
            LoadProjectService projectService,
            LoadImportBatchMapper batchMapper,
            LoadAggregatedDataMapper aggregatedDataMapper,
            ManualDayDataMapper manualDayDataMapper,
            LoadQualityIssueMapper qualityIssueMapper,
            LoadSimTaskMapper simTaskMapper,
            LoadSimulated8760Mapper simulated8760Mapper,
            LoadProjectModuleConfigService moduleConfigService) {
        this.projectService = projectService;
        this.batchMapper = batchMapper;
        this.aggregatedDataMapper = aggregatedDataMapper;
        this.manualDayDataMapper = manualDayDataMapper;
        this.qualityIssueMapper = qualityIssueMapper;
        this.simTaskMapper = simTaskMapper;
        this.simulated8760Mapper = simulated8760Mapper;
        this.moduleConfigService = moduleConfigService;
    }

    public Map<String, Object> getSharedContext(Long projectId) {
        Long targetPid = (projectId == null && projectAccessService != null)
                ? projectAccessService.resolveTargetLeafProjectId(null)
                : projectId;
        if (projectAccessService != null && targetPid != null && targetPid > 0L) {
            projectAccessService.checkCanViewTreeOrSummaryNode(targetPid);
        }
        LoadProject project = projectService.getProject(targetPid);
        if (project == null) {
            throw new IllegalArgumentException("未找到指定项目: " + targetPid);
        }
        Long pid = project.getProjectId();
        if (projectAccessService != null && !projectAccessService.canAccessProject(pid)) {
            project.setReadOnlyNavGroup(true);
            Map<String, Object> emptyStats = new LinkedHashMap<>();
            emptyStats.put("batchCount", 0L);
            emptyStats.put("aggregatedDayCount", 0);
            emptyStats.put("manualDayCount", 0L);
            emptyStats.put("pendingQualityIssues", 0L);
            emptyStats.put("excludedDays", 0);
            emptyStats.put("latestAggDate", null);

            Map<String, Object> navCtx = new LinkedHashMap<>();
            navCtx.put("projectId", pid);
            navCtx.put("project", project);
            navCtx.put("location", buildLocationSummary(project));
            navCtx.put("readOnlyNavGroup", true);
            navCtx.put("rawStats", emptyStats);
            navCtx.put("latestSimTask", null);
            navCtx.put("simTasks", Collections.emptyList());
            navCtx.put("latestAggDate", null);
            navCtx.put("latestAggCurve", Collections.emptyList());
            navCtx.put("latestSimDayDate", null);
            navCtx.put("latestSimDayCurve", Collections.emptyList());
            navCtx.put("rooftopPv", Collections.singletonMap("exists", false));
            navCtx.put("pvStorage", Collections.singletonMap("exists", false));
            navCtx.put("pvEstimate", Collections.singletonMap("exists", false));
            navCtx.put("heatPump", Collections.singletonMap("exists", false));
            navCtx.put("scadaCanvas", Collections.singletonMap("exists", false));
            navCtx.put("survey", Collections.singletonMap("exists", false));
            navCtx.put("categorizedDatasets", Collections.emptyMap());
            return navCtx;
        }

        long batchCount = batchMapper.selectCount(
                new LambdaQueryWrapper<LoadImportBatch>().eq(LoadImportBatch::getProjectId, pid));
        long manualDayCount = manualDayDataMapper.selectCount(
                new LambdaQueryWrapper<ManualDayData>().eq(ManualDayData::getProjectId, pid));
        long pendingQualityCount = qualityIssueMapper.selectCount(
                new LambdaQueryWrapper<LoadQualityIssue>()
                        .eq(LoadQualityIssue::getProjectId, pid)
                        .eq(LoadQualityIssue::getStatus, "PENDING"));

        List<LoadAggregatedData> allAgg = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid)
                        .orderByAsc(LoadAggregatedData::getDataDate, LoadAggregatedData::getHourIndex));

        Set<LocalDate> aggDates = new TreeSet<>();
        Set<LocalDate> excludedDates = new HashSet<>();
        for (LoadAggregatedData row : allAgg) {
            if (row.getDataDate() != null) {
                aggDates.add(row.getDataDate());
                if ("ABNORMAL_EXCLUDED".equals(row.getQualityStatus())) {
                    excludedDates.add(row.getDataDate());
                }
            }
        }

        LocalDate latestAggDate = aggDates.isEmpty() ? null : ((TreeSet<LocalDate>) aggDates).last();
        List<Map<String, Object>> latestAggCurve = new ArrayList<>();
        if (latestAggDate != null) {
            for (LoadAggregatedData row : allAgg) {
                if (latestAggDate.equals(row.getDataDate())) {
                    Map<String, Object> pt = new LinkedHashMap<>();
                    pt.put("hourIndex", row.getHourIndex());
                    pt.put("timePoint", row.getTimePoint());
                    pt.put("totalActivePower", row.getTotalActivePower());
                    pt.put("totalReactivePower", row.getTotalReactivePower());
                    pt.put("qualityStatus", row.getQualityStatus());
                    latestAggCurve.add(pt);
                }
            }
        }

        List<LoadSimTask> simTasks = simTaskMapper.selectList(
                new LambdaQueryWrapper<LoadSimTask>()
                        .eq(LoadSimTask::getProjectId, pid)
                        .orderByDesc(LoadSimTask::getTaskId));

        LoadSimTask latestSimTask = null;
        if (!simTasks.isEmpty()) {
            Integer defYear = project.getDefaultYear();
            latestSimTask = simTasks.stream()
                    .filter(t -> defYear != null && defYear.equals(t.getSimYear()))
                    .findFirst()
                    .orElse(simTasks.get(0));
        }

        LocalDate simDayDate = null;
        List<Map<String, Object>> latestSimDayCurve = new ArrayList<>();
        if (latestSimTask != null) {
            int simYear = latestSimTask.getSimYear() != null ? latestSimTask.getSimYear() : 2026;
            LocalDate preferred = (latestAggDate != null && latestAggDate.getYear() == simYear)
                    ? latestAggDate
                    : LocalDate.of(simYear, 7, 21);
            List<LoadSimulated8760> dayRows = simulated8760Mapper.selectList(
                    new LambdaQueryWrapper<LoadSimulated8760>()
                            .eq(LoadSimulated8760::getSimTaskId, latestSimTask.getTaskId())
                            .eq(LoadSimulated8760::getDataDate, preferred)
                            .orderByAsc(LoadSimulated8760::getHourIndex));
            if (dayRows.isEmpty()) {
                dayRows = simulated8760Mapper.selectList(
                        new LambdaQueryWrapper<LoadSimulated8760>()
                                .eq(LoadSimulated8760::getSimTaskId, latestSimTask.getTaskId())
                                .orderByAsc(LoadSimulated8760::getHourOfYear)
                                .last("LIMIT 24"));
            }
            if (!dayRows.isEmpty()) {
                simDayDate = dayRows.get(0).getDataDate();
                for (LoadSimulated8760 r : dayRows) {
                    Map<String, Object> pt = new LinkedHashMap<>();
                    pt.put("hourIndex", r.getHourIndex());
                    pt.put("timePoint", r.getTimePoint());
                    pt.put("activePower", r.getActivePower());
                    pt.put("reactivePower", r.getReactivePower());
                    pt.put("dataSourceType", r.getDataSourceType());
                    pt.put("dayType", r.getDayType());
                    latestSimDayCurve.add(pt);
                }
            }
        }

        project.setBatchCount(batchCount);
        project.setAggregatedDayCount((long) aggDates.size());
        project.setSimTaskCount((long) simTasks.size());

        Map<String, Object> rawStats = new LinkedHashMap<>();
        rawStats.put("batchCount", batchCount);
        rawStats.put("aggregatedDayCount", aggDates.size());
        rawStats.put("manualDayCount", manualDayCount);
        rawStats.put("pendingQualityIssues", pendingQualityCount);
        rawStats.put("excludedDays", excludedDates.size());
        rawStats.put("latestAggDate", latestAggDate != null ? latestAggDate.toString() : null);

        Map<String, Object> rooftopSummary = buildRooftopSummary(pid);
        Map<String, Object> pvStorageSummary = buildPvStorageSummary(pid);
        Map<String, Object> pvEstimateSummary = buildPvEstimateSummary(pid);
        Map<String, Object> datasetSummary = buildCategorizedDatasetSummary(pid);
        Map<String, Object> heatPumpSummary = buildHeatPumpSummary(pid, datasetSummary);
        Map<String, Object> scadaSummary = buildScadaSummary(pid);
        Map<String, Object> surveySummary = buildSurveySummary(pid);

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("projectId", pid);
        context.put("project", project);
        context.put("location", buildLocationSummary(project));
        context.put("rawStats", rawStats);
        context.put("latestSimTask", latestSimTask);
        context.put("simTasks", simTasks);
        context.put("latestAggDate", latestAggDate != null ? latestAggDate.toString() : null);
        context.put("latestAggCurve", latestAggCurve);
        context.put("latestSimDayDate", simDayDate != null ? simDayDate.toString() : null);
        context.put("latestSimDayCurve", latestSimDayCurve);
        context.put("rooftopPv", rooftopSummary);
        context.put("pvStorage", pvStorageSummary);
        context.put("pvEstimate", pvEstimateSummary);
        context.put("heatPump", heatPumpSummary);
        context.put("scadaCanvas", scadaSummary);
        context.put("survey", surveySummary);
        context.put("categorizedDatasets", datasetSummary);
        return context;
    }

    private Map<String, Object> buildSurveySummary(Long pid) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (surveyMapper == null) {
            out.put("exists", false);
            return out;
        }
        LoadProjectSurvey sv = surveyMapper.selectOne(
                new LambdaQueryWrapper<LoadProjectSurvey>()
                        .eq(LoadProjectSurvey::getProjectId, pid)
                        .last("LIMIT 1"));
        if (sv == null) {
            out.put("exists", false);
            return out;
        }
        out.put("exists", true);
        out.put("surveyId", sv.getSurveyId());
        out.put("templateType", sv.getTemplateType());
        out.put("templateShortLabel", SurveyTemplateRegistry.getTemplateShortLabel(sv.getTemplateType()));
        out.put("surveyStatus", sv.getSurveyStatus());
        out.put("unitName", sv.getUnitName());
        out.put("buildingAreaM2", sv.getBuildingAreaM2());
        out.put("roofAreaM2", sv.getRoofAreaM2());
        out.put("heatingAreaM2", sv.getHeatingAreaM2());
        out.put("transformerTotalKva", sv.getTransformerTotalKva());
        out.put("annualElecFeeWan", sv.getAnnualElecFeeWan());
        out.put("annualWaterFeeWan", sv.getAnnualWaterFeeWan());
        out.put("annualGasFeeWan", sv.getAnnualGasFeeWan());
        out.put("annualHeatingFeeWan", sv.getAnnualHeatingFeeWan());
        out.put("totalEnergyFeeWan", sv.getTotalEnergyFeeWan());
        out.put("completenessPct", sv.getCompletenessPct());
        out.put("updateTime", sv.getUpdateTime());
        long fileCnt = surveyFileMapper != null
                ? surveyFileMapper.selectCount(new LambdaQueryWrapper<com.ruoyi.loadsim.survey.domain.LoadProjectSurveyFile>()
                        .eq(com.ruoyi.loadsim.survey.domain.LoadProjectSurveyFile::getProjectId, pid))
                : 0L;
        out.put("attachmentCount", fileCnt);
        return out;
    }

    private Map<String, Object> buildCategorizedDatasetSummary(Long pid) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (categorizedDatasetService == null) {
            return out;
        }
        List<LoadCategorizedDataset> all = categorizedDatasetService.listDatasets(pid, null, false);
        Map<String, List<LoadCategorizedDataset>> byCat = all.stream()
                .collect(Collectors.groupingBy(LoadCategorizedDataset::getCategory, LinkedHashMap::new, Collectors.toList()));
        out.put("totalCount", all.size());
        out.put("electricBaseList", byCat.getOrDefault(LoadCategorizedDataset.CAT_ELECTRIC_BASE, Collections.emptyList()));
        out.put("electricExtList", byCat.getOrDefault(LoadCategorizedDataset.CAT_ELECTRIC_EXT, Collections.emptyList()));
        out.put("heatPumpList", byCat.getOrDefault(LoadCategorizedDataset.CAT_HEAT_PUMP, Collections.emptyList()));
        out.put("pvBaselineList", byCat.getOrDefault(LoadCategorizedDataset.CAT_PV_BASELINE, Collections.emptyList()));
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildRooftopSummary(Long pid) {
        Map<String, Object> saved = moduleConfigService.getSavedPayload(pid, "ROOFTOP_PV");
        Map<String, Object> out = new LinkedHashMap<>();
        boolean exists = Boolean.TRUE.equals(saved.get("exists"));
        out.put("exists", exists);
        if (!exists) {
            return out;
        }
        out.put("updateTime", saved.get("updateTime"));
        out.put("stale", Boolean.TRUE.equals(saved.get("stale")));
        out.put("staleReason", saved.get("staleReason"));
        Map<String, Object> cfg = asMap(saved.get("config"));
        Map<String, Object> form = cfg.get("form") instanceof Map ? asMap(cfg.get("form")) : cfg;
        Map<String, Object> res = asMap(saved.get("result"));

        out.put("simYear", form.get("simYear"));
        out.put("moduleRatedPowerW", res.get("moduleRatedPowerW") != null ? res.get("moduleRatedPowerW") : form.get("moduleRatedPowerW"));
        out.put("buildingConsumptionType", form.get("buildingConsumptionType"));
        out.put("loadDataMode", form.get("loadDataMode"));
        out.put("hourlySeriesSource", form.get("hourlySeriesSource"));
        out.put("loadScaleFactor", form.get("loadScaleFactor"));
        out.put("simTaskId", form.get("simTaskId"));
        out.put("includeHeatPumpLoad", form.get("includeHeatPumpLoad"));
        out.put("includeOtherLoad", form.get("includeOtherLoad"));

        out.put("physicalModuleCount", res.get("physicalModuleCount"));
        out.put("physicalCapacityKw", res.get("physicalCapacityKw"));
        out.put("recommendedModuleCount", res.get("recommendedModuleCount"));
        out.put("recommendedCapacityKw", res.get("recommendedCapacityKw"));
        out.put("consumptionLimitKw", res.get("consumptionLimitKw"));
        out.put("limitingFactor", res.get("limitingFactor"));
        out.put("limitingFactorLabel", res.get("limitingFactorLabel"));
        out.put("multiBuilding", res.get("multiBuilding"));
        out.put("buildingCount", res.get("buildingCount"));
        out.put("buildingResults", res.get("buildingResults"));
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildPvStorageSummary(Long pid) {
        Map<String, Object> saved = moduleConfigService.getSavedPayload(pid, "PV_STORAGE");
        Map<String, Object> out = new LinkedHashMap<>();
        boolean exists = Boolean.TRUE.equals(saved.get("exists"));
        out.put("exists", exists);
        if (!exists) {
            return out;
        }
        out.put("updateTime", saved.get("updateTime"));
        out.put("stale", Boolean.TRUE.equals(saved.get("stale")));
        out.put("staleReason", saved.get("staleReason"));
        Map<String, Object> cfg = asMap(saved.get("config"));
        Map<String, Object> form = cfg.get("form") instanceof Map ? asMap(cfg.get("form")) : cfg;
        Map<String, Object> res = asMap(saved.get("result"));

        out.put("simYear", form.get("simYear"));
        out.put("pvInstalledCap", form.get("pvInstalledCap"));
        out.put("essMaxCapacity", form.get("essMaxCapacity"));
        out.put("essMaxChargePower", form.get("essMaxChargePower"));
        out.put("essMaxDischargePower", form.get("essMaxDischargePower"));
        out.put("transformerPower", form.get("transformerPower"));
        out.put("pvModules", cfg.get("pvModules"));

        Map<String, Object> baseSrc = asMap(form.get("baseLoadSource"));
        Map<String, Object> hpSrc = asMap(form.get("heatPumpSource"));
        Map<String, Object> pvBaseSrc = asMap(form.get("pvBaselineSource"));
        List<?> otherSources = form.get("otherLoadSources") instanceof List ? (List<?>) form.get("otherLoadSources") : Collections.emptyList();
        out.put("baseLoadSourceMode", baseSrc.get("sourceMode"));
        out.put("baseLoadSimTaskId", baseSrc.get("simTaskId"));
        out.put("baseLoadScaleFactor", baseSrc.get("scaleFactor"));
        out.put("heatPumpSourceMode", hpSrc.get("sourceMode"));
        out.put("heatPumpDatasetId", hpSrc.get("datasetId"));
        out.put("pvBaselineSourceMode", pvBaseSrc.get("sourceMode"));
        out.put("pvBaselineDatasetId", pvBaseSrc.get("datasetId"));
        out.put("otherLoadCount", otherSources.size());
        out.put("hasCustomTariff", cfg.get("tariffConfig") != null);
        out.put("hasCustomHpConfig", cfg.get("hpConfig") != null);

        out.put("kpi", res.get("kpi"));
        out.put("typicalDay24h", res.get("typicalDay24h"));
        return out;
    }

    private Map<String, Object> buildPvEstimateSummary(Long pid) {
        Map<String, Object> saved = moduleConfigService.getSavedPayload(pid, "PV_ESTIMATE");
        Map<String, Object> out = new LinkedHashMap<>();
        boolean exists = Boolean.TRUE.equals(saved.get("exists"));
        out.put("exists", exists);
        if (!exists) {
            return out;
        }
        out.put("updateTime", saved.get("updateTime"));
        out.put("stale", Boolean.TRUE.equals(saved.get("stale")));
        out.put("staleReason", saved.get("staleReason"));
        Map<String, Object> cfg = asMap(saved.get("config"));
        Map<String, Object> form = cfg.get("form") instanceof Map ? asMap(cfg.get("form")) : cfg;
        Map<String, Object> res = asMap(saved.get("result"));

        out.put("sourceCrs", cfg.get("sourceCrs"));
        out.put("wgsLat", cfg.get("wgsLat"));
        out.put("wgsLon", cfg.get("wgsLon"));
        out.put("capacityKw", form.get("capacityKw"));
        out.put("tilt", form.get("tilt"));
        out.put("azimuth", form.get("azimuth"));
        out.put("mountingType", form.get("mountingType"));
        out.put("dcAcRatio", form.get("dcAcRatio"));
        out.put("lossesPct", form.get("lossesPct"));

        out.put("syncedDatasetId", cfg.get("syncedDatasetId"));
        out.put("syncedDatasetName", cfg.get("syncedDatasetName"));
        out.put("syncedReferenceCapKw", cfg.get("syncedReferenceCapKw"));
        out.put("syncedAt", cfg.get("syncedAt"));

        out.put("annualAcKwh", res.get("annualAcKwh"));
        out.put("specificYieldKwhPerKwp", res.get("specificYieldKwhPerKwp"));
        out.put("performanceRatio", res.get("performanceRatio"));
        out.put("capacityFactor", res.get("capacityFactor"));
        Map<String, Object> rawGrid = asMap(res.get("matchedGrid"));
        if (!rawGrid.isEmpty()) {
            Map<String, Object> compactGrid = new LinkedHashMap<>();
            compactGrid.put("regionCode", rawGrid.get("regionCode"));
            compactGrid.put("province", rawGrid.get("province"));
            compactGrid.put("city", rawGrid.get("city"));
            compactGrid.put("dataSource", rawGrid.get("dataSource"));
            compactGrid.put("distanceKm", rawGrid.get("distanceKm"));
            out.put("matchedGrid", compactGrid);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildHeatPumpSummary(Long pid, Map<String, Object> datasetSummary) {
        Map<String, Object> saved = moduleConfigService.getSavedPayload(pid, "HEAT_PUMP_CONFIG");
        boolean strategyExists = Boolean.TRUE.equals(saved.get("exists"));

        List<LoadCategorizedDataset> hpList = Collections.emptyList();
        if (datasetSummary != null && datasetSummary.get("heatPumpList") instanceof List) {
            hpList = (List<LoadCategorizedDataset>) datasetSummary.get("heatPumpList");
        }
        LoadCategorizedDataset activeDs = null;
        for (LoadCategorizedDataset ds : hpList) {
            if (Integer.valueOf(1).equals(ds.getIsDefault())) {
                activeDs = ds;
                break;
            }
        }
        if (activeDs == null && !hpList.isEmpty()) {
            activeDs = hpList.get(0);
        }
        boolean datasetExists = activeDs != null;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("exists", strategyExists || datasetExists);
        out.put("strategyExists", strategyExists);
        out.put("datasetExists", datasetExists);
        out.put("datasetCount", hpList.size());
        out.put("readySourceMode", datasetExists ? "DATASET_8760" : (strategyExists ? "STRATEGY" : "NONE"));

        if (datasetExists) {
            out.put("activeDatasetId", activeDs.getDatasetId());
            out.put("activeDatasetName", activeDs.getDatasetName());
            out.put("activeDatasetPointCount", activeDs.getPointCount());
            out.put("activeDatasetSeriesMode", activeDs.getSeriesMode());
            out.put("activeDatasetTotalKwh", activeDs.getTotalEnergyKwh());
            out.put("activeDatasetPeakKw", activeDs.getPeakPowerKw());
        }
        if (strategyExists) {
            out.put("updateTime", saved.get("updateTime"));
            out.put("stale", Boolean.TRUE.equals(saved.get("stale")));
            out.put("staleReason", saved.get("staleReason"));
            Map<String, Object> cfg = asMap(saved.get("config"));
            Map<String, Object> hpCfg = asMap(cfg.get("hpConfig"));
            if (hpCfg.isEmpty()) {
                hpCfg = asMap(cfg.get("heatPumpConfig"));
            }
            Map<String, Object> res = asMap(saved.get("result"));
            out.put("simYear", cfg.get("simYear"));
            out.put("pumpBasePower", hpCfg.get("pumpBasePower"));
            out.put("unitPower", hpCfg.get("unitPower"));
            List<?> periods = hpCfg.get("periods") instanceof List ? (List<?>) hpCfg.get("periods") : Collections.emptyList();
            out.put("periodCount", periods.size());
            out.put("annualTotalKwh", res.get("annualTotalKwh"));
            out.put("annualTotalCostYuan", res.get("annualTotalCostYuan"));
            out.put("avgPriceYuanPerKwh", res.get("avgPriceYuanPerKwh"));
        }
        return out;
    }

    private Map<String, Object> buildScadaSummary(Long pid) {
        Map<String, Object> saved = moduleConfigService.getSavedPayload(pid, "SCADA_CANVAS");
        Map<String, Object> out = new LinkedHashMap<>();
        boolean exists = Boolean.TRUE.equals(saved.get("exists"));
        out.put("exists", exists);
        if (!exists) {
            return out;
        }
        out.put("updateTime", saved.get("updateTime"));
        out.put("stale", Boolean.TRUE.equals(saved.get("stale")));
        out.put("staleReason", saved.get("staleReason"));
        Map<String, Object> cfg = asMap(saved.get("config"));
        out.put("templateId", cfg.get("templateId"));
        out.put("canvasMode", cfg.get("canvasMode"));
        List<?> nodes = cfg.get("nodes") instanceof List ? (List<?>) cfg.get("nodes") : Collections.emptyList();
        List<?> edges = cfg.get("edges") instanceof List ? (List<?>) cfg.get("edges") : Collections.emptyList();
        out.put("nodeCount", nodes.size());
        out.put("edgeCount", edges.size());
        return out;
    }

    private Map<String, Object> buildLocationSummary(LoadProject project) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (project == null) {
            out.put("configured", false);
            return out;
        }
        Double lng = project.getLongitude();
        Double lat = project.getLatitude();
        boolean configured = lng != null && lat != null && Double.isFinite(lng) && Double.isFinite(lat);
        out.put("configured", configured);
        out.put("provinceName", project.getProvinceName() != null ? project.getProvinceName() : "");
        out.put("cityName", project.getCityName() != null ? project.getCityName() : "");
        out.put("districtName", project.getDistrictName() != null ? project.getDistrictName() : "");
        out.put("locationAddress", project.getLocationAddress() != null ? project.getLocationAddress() : "");
        out.put("longitude", lng);
        out.put("latitude", lat);

        List<String> parts = new ArrayList<>();
        for (String candidate : Arrays.asList(project.getProvinceName(), project.getCityName(), project.getDistrictName())) {
            if (candidate != null && !candidate.trim().isEmpty()) {
                String trimmed = candidate.trim();
                if (!parts.contains(trimmed)) {
                    parts.add(trimmed);
                }
            }
        }
        String displayLabel;
        if (!parts.isEmpty()) {
            displayLabel = String.join(" ", parts);
        } else if (project.getLocationAddress() != null && !project.getLocationAddress().trim().isEmpty()) {
            displayLabel = project.getLocationAddress().trim();
        } else {
            displayLabel = project.getRegionName() != null ? project.getRegionName().trim() : "";
        }
        out.put("displayLabel", displayLabel);
        out.put("recommendedTiltDeg",
                configured ? Math.min(60.0, Math.max(5.0, Math.round(Math.abs(lat) * 0.85 * 10.0) / 10.0)) : null);
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object obj) {
        return (obj instanceof Map) ? (Map<String, Object>) obj : Collections.emptyMap();
    }
}
