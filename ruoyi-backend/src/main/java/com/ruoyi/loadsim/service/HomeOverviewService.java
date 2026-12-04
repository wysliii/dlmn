package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadProjectModuleConfig;
import com.ruoyi.loadsim.domain.LoadQualityIssue;
import com.ruoyi.loadsim.domain.LoadSimTask;
import com.ruoyi.loadsim.mapper.LoadProjectModuleConfigMapper;
import com.ruoyi.loadsim.mapper.LoadQualityIssueMapper;
import com.ruoyi.loadsim.mapper.LoadSimTaskMapper;
import org.springframework.stereotype.Service;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 全域 GIS 地图首页业务总览聚合服务：
 * 基于已落库的工程配置与测算快照进行批量聚合，不触发耗时仿真计算。
 */
@Service
public class HomeOverviewService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<Map<String, Object>>() {};

    private final LoadProjectService projectService;
    private final LoadProjectModuleConfigMapper moduleConfigMapper;
    private final LoadQualityIssueMapper qualityIssueMapper;
    private final LoadSimTaskMapper simTaskMapper;
    private final ObjectMapper objectMapper;

    public HomeOverviewService(
            LoadProjectService projectService,
            LoadProjectModuleConfigMapper moduleConfigMapper,
            LoadQualityIssueMapper qualityIssueMapper,
            LoadSimTaskMapper simTaskMapper,
            ObjectMapper objectMapper) {
        this.projectService = projectService;
        this.moduleConfigMapper = moduleConfigMapper;
        this.qualityIssueMapper = qualityIssueMapper;
        this.simTaskMapper = simTaskMapper;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> getHomeOverview() {
        List<LoadProject> allProjects = projectService.listProjects();
        List<LoadProject> leaves = new ArrayList<>();
        if (allProjects != null) {
            for (LoadProject p : allProjects) {
                if (p != null && !p.isGroupNode() && p.getProjectId() != null) {
                    leaves.add(p);
                }
            }
        }

        List<Long> leafIds = new ArrayList<>(leaves.size());
        for (LoadProject p : leaves) {
            leafIds.add(p.getProjectId());
        }

        Map<Long, Map<String, LoadProjectModuleConfig>> moduleByProj = new HashMap<>();
        Map<Long, Long> pendingQualityByProj = new HashMap<>();
        Map<Long, LoadSimTask> latestSimByProj = new HashMap<>();

        if (!leafIds.isEmpty()) {
            List<LoadProjectModuleConfig> configs = moduleConfigMapper.selectList(
                    new LambdaQueryWrapper<LoadProjectModuleConfig>()
                            .in(LoadProjectModuleConfig::getProjectId, leafIds)
                            .in(LoadProjectModuleConfig::getModuleKey,
                                    Arrays.asList("PV_STORAGE", "ROOFTOP_PV", "SCADA_CANVAS")));
            if (configs != null) {
                for (LoadProjectModuleConfig mc : configs) {
                    if (mc.getProjectId() == null || mc.getModuleKey() == null) {
                        continue;
                    }
                    moduleByProj.computeIfAbsent(mc.getProjectId(), k -> new HashMap<>())
                            .put(mc.getModuleKey().trim().toUpperCase(Locale.ROOT), mc);
                }
            }

            List<LoadQualityIssue> pendingIssues = qualityIssueMapper.selectList(
                    new LambdaQueryWrapper<LoadQualityIssue>()
                            .select(LoadQualityIssue::getProjectId)
                            .in(LoadQualityIssue::getProjectId, leafIds)
                            .eq(LoadQualityIssue::getStatus, "PENDING"));
            if (pendingIssues != null) {
                for (LoadQualityIssue issue : pendingIssues) {
                    if (issue.getProjectId() != null) {
                        Long pid = issue.getProjectId();
                        pendingQualityByProj.put(pid, pendingQualityByProj.getOrDefault(pid, 0L) + 1L);
                    }
                }
            }

            List<LoadSimTask> tasks = simTaskMapper.selectList(
                    new LambdaQueryWrapper<LoadSimTask>()
                            .in(LoadSimTask::getProjectId, leafIds)
                            .orderByDesc(LoadSimTask::getTaskId));
            if (tasks != null) {
                for (LoadSimTask t : tasks) {
                    if (t.getProjectId() != null && !latestSimByProj.containsKey(t.getProjectId())) {
                        latestSimByProj.put(t.getProjectId(), t);
                    }
                }
            }
        }

        int totalProjects = leaves.size();
        int locatedProjects = 0;
        int unlocatedProjects = 0;
        int pvStorageCount = 0;
        int rooftopPvCount = 0;
        int scadaCount = 0;
        int staleProjectCount = 0;
        long totalPendingQuality = 0L;

        double totalPvCapKw = 0.0;
        double totalEssCapKwh = 0.0;
        double totalAnnualPvGenKwh = 0.0;
        double totalAnnualLoadKwh = 0.0;
        double totalAnnualSavingsYuan = 0.0;

        Map<String, Map<String, Object>> projectMetrics = new LinkedHashMap<>();

        for (LoadProject proj : leaves) {
            Long pid = proj.getProjectId();
            if (hasValidCoords(proj)) {
                locatedProjects += 1;
            } else {
                unlocatedProjects += 1;
            }

            Map<String, LoadProjectModuleConfig> mods = moduleByProj.getOrDefault(pid, Collections.emptyMap());
            LoadProjectModuleConfig pvCfg = mods.get("PV_STORAGE");
            LoadProjectModuleConfig roofCfg = mods.get("ROOFTOP_PV");
            LoadProjectModuleConfig scadaCfg = mods.get("SCADA_CANVAS");
            LoadSimTask simTask = latestSimByProj.get(pid);
            long pendingQuality = pendingQualityByProj.getOrDefault(pid, 0L);

            boolean hasPvStorage = Boolean.TRUE.equals(proj.getHasPvStorage()) || pvCfg != null;
            boolean hasRooftop = Boolean.TRUE.equals(proj.getHasRooftopPv()) || roofCfg != null;
            boolean hasScada = scadaCfg != null;
            boolean isStale = Boolean.TRUE.equals(proj.getHasStaleModules())
                    || (pvCfg != null && Integer.valueOf(1).equals(pvCfg.getStaleFlag()))
                    || (roofCfg != null && Integer.valueOf(1).equals(roofCfg.getStaleFlag()));

            if (hasPvStorage) {
                pvStorageCount += 1;
            }
            if (hasRooftop) {
                rooftopPvCount += 1;
            }
            if (hasScada) {
                scadaCount += 1;
            }
            if (isStale) {
                staleProjectCount += 1;
            }
            totalPendingQuality += pendingQuality;

            double pvInstalledCapKw = 0.0;
            double essMaxCapacityKwh = 0.0;
            double annualPvGenKwh = 0.0;
            double annualLoadKwh = 0.0;
            double annualSavingsYuan = 0.0;
            boolean hasPvStorageCalc = false;

            if (pvCfg != null) {
                Map<String, Object> cfg = parseJsonMap(pvCfg.getConfigJson());
                Map<String, Object> form = cfg.get("form") instanceof Map ? asMap(cfg.get("form")) : cfg;
                pvInstalledCapKw = Math.max(0.0, asDouble(form.get("pvInstalledCap"), 0.0));
                essMaxCapacityKwh = Math.max(0.0, asDouble(form.get("essMaxCapacity"), 0.0));

                Map<String, Object> res = parseJsonMap(pvCfg.getResultJson());
                if (!res.isEmpty()) {
                    hasPvStorageCalc = true;
                    Map<String, Object> kpi = asMap(res.get("kpi"));
                    annualPvGenKwh = Math.max(0.0, asDouble(kpi.get("totalPvGenKwh"), 0.0));
                    annualLoadKwh = Math.max(0.0, asDouble(kpi.get("totalLoadKwh"), 0.0));
                    double pvRev = asDouble(kpi.get("totalPvRevenueYuan"), 0.0);
                    double essRev = asDouble(kpi.get("totalEssRevenueYuan"), 0.0);
                    annualSavingsYuan = asDouble(kpi.get("actualTotalSavingsYuan"), pvRev + essRev);
                }
            }

            double rooftopRecommendedCapKw = 0.0;
            double rooftopPhysicalCapKw = 0.0;
            boolean hasRooftopCalc = false;
            if (roofCfg != null) {
                Map<String, Object> roofRes = parseJsonMap(roofCfg.getResultJson());
                if (!roofRes.isEmpty()) {
                    hasRooftopCalc = true;
                    rooftopRecommendedCapKw = Math.max(0.0, asDouble(roofRes.get("recommendedCapacityKw"), 0.0));
                    rooftopPhysicalCapKw = Math.max(0.0, asDouble(roofRes.get("physicalCapacityKw"), 0.0));
                }
            }

            double effectivePvCapKw = pvInstalledCapKw > 0.0
                    ? pvInstalledCapKw
                    : (rooftopRecommendedCapKw > 0.0 ? rooftopRecommendedCapKw : rooftopPhysicalCapKw);

            if (annualLoadKwh <= 0.0 && simTask != null && simTask.getTotalActiveEnergy() != null) {
                annualLoadKwh = Math.max(0.0, simTask.getTotalActiveEnergy().doubleValue() / 1000.0);
            }

            totalPvCapKw += effectivePvCapKw;
            totalEssCapKwh += essMaxCapacityKwh;
            totalAnnualPvGenKwh += annualPvGenKwh;
            totalAnnualLoadKwh += annualLoadKwh;
            totalAnnualSavingsYuan += annualSavingsYuan;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("projectId", pid);
            item.put("pvInstalledCapKw", round2(effectivePvCapKw));
            item.put("rooftopRecommendedCapKw", round2(rooftopRecommendedCapKw));
            item.put("essMaxCapacityKwh", round2(essMaxCapacityKwh));
            item.put("annualPvGenKwh", round2(annualPvGenKwh));
            item.put("annualLoadKwh", round2(annualLoadKwh));
            item.put("annualSavingsYuan", round2(annualSavingsYuan));
            item.put("pendingQualityIssues", pendingQuality);
            item.put("hasScada", hasScada);
            item.put("hasPvStorageCalc", hasPvStorageCalc);
            item.put("hasRooftopCalc", hasRooftopCalc);
            projectMetrics.put(String.valueOf(pid), item);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalProjects", totalProjects);
        summary.put("locatedProjects", locatedProjects);
        summary.put("unlocatedProjects", unlocatedProjects);
        summary.put("pvStorageCount", pvStorageCount);
        summary.put("rooftopPvCount", rooftopPvCount);
        summary.put("scadaCount", scadaCount);
        summary.put("staleProjectCount", staleProjectCount);
        summary.put("pendingQualityIssues", totalPendingQuality);
        summary.put("totalPvCapKw", round2(totalPvCapKw));
        summary.put("totalEssCapKwh", round2(totalEssCapKwh));
        summary.put("totalAnnualPvGenKwh", round2(totalAnnualPvGenKwh));
        summary.put("totalAnnualLoadKwh", round2(totalAnnualLoadKwh));
        summary.put("totalAnnualSavingsYuan", round2(totalAnnualSavingsYuan));
        summary.put("generatedAt", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("summary", summary);
        out.put("projectMetrics", projectMetrics);
        return out;
    }

    private boolean hasValidCoords(LoadProject p) {
        if (p.getLongitude() == null || p.getLatitude() == null) {
            return false;
        }
        double lng = p.getLongitude();
        double lat = p.getLatitude();
        return Double.isFinite(lng) && Double.isFinite(lat)
                && lng >= -180.0 && lng <= 180.0
                && lat >= -90.0 && lat <= 90.0
                && !(Math.abs(lng) < 1e-6 && Math.abs(lat) < 1e-6);
    }

    private Map<String, Object> parseJsonMap(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json, MAP_TYPE);
            return parsed != null ? parsed : Collections.emptyMap();
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object raw) {
        if (raw instanceof Map) {
            return (Map<String, Object>) raw;
        }
        return Collections.emptyMap();
    }

    private double asDouble(Object val, double def) {
        if (val == null) {
            return def;
        }
        if (val instanceof Number) {
            double d = ((Number) val).doubleValue();
            return Double.isFinite(d) ? d : def;
        }
        try {
            double d = Double.parseDouble(String.valueOf(val).trim());
            return Double.isFinite(d) ? d : def;
        } catch (Exception ex) {
            return def;
        }
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
