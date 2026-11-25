package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.mapper.LoadCategorizedDatasetMapper;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * 分类时序负荷与出力数据集持久化服务：
 * 统一管理手动上传的：
 * 1. 电力负荷 (ELECTRIC_BASE / ELECTRIC_EXT) -> 归属【电力负荷中心 -> 电力负荷数据管理】
 * 2. 热泵运行负荷 (HEAT_PUMP_LOAD) -> 归属【热泵管理中心 -> 热泵负荷数据管理】
 * 3. 光伏基准出力 (PV_BASELINE) -> 归属【光伏测算中心 -> 光伏出力数据管理】
 */
@Service
public class CategorizedDatasetService {

    private final LoadCategorizedDatasetMapper datasetMapper;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private LoadProjectMapper projectMapper;

    @Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    public CategorizedDatasetService(
            LoadCategorizedDatasetMapper datasetMapper,
            ObjectMapper objectMapper) {
        this.datasetMapper = datasetMapper;
        this.objectMapper = objectMapper;
    }

    public static String normalizeCategory(String rawCategory) {
        if (rawCategory == null || rawCategory.trim().isEmpty()) {
            return LoadCategorizedDataset.CAT_ELECTRIC_BASE;
        }
        String upper = rawCategory.trim().toUpperCase();
        switch (upper) {
            case "BASE_LOAD":
            case "ELECTRIC_BASE":
            case "ELECTRIC":
            case "D":
                return LoadCategorizedDataset.CAT_ELECTRIC_BASE;
            case "OTHER_LOAD":
            case "ELECTRIC_EXT":
            case "EXT_LOAD":
            case "F":
                return LoadCategorizedDataset.CAT_ELECTRIC_EXT;
            case "HEAT_PUMP_LOAD":
            case "HEAT_PUMP":
            case "HEATPUMP":
            case "E":
                return LoadCategorizedDataset.CAT_HEAT_PUMP;
            case "PV_BASELINE":
            case "PV":
            case "AE":
                return LoadCategorizedDataset.CAT_PV_BASELINE;
            default:
                return upper;
        }
    }

    public static String categoryLabel(String category) {
        String norm = normalizeCategory(category);
        switch (norm) {
            case LoadCategorizedDataset.CAT_ELECTRIC_BASE:
                return "电力日常基础负荷 (D列)";
            case LoadCategorizedDataset.CAT_ELECTRIC_EXT:
                return "电力其他扩展负荷 (F列)";
            case LoadCategorizedDataset.CAT_HEAT_PUMP:
                return "热泵运行负荷 (E列)";
            case LoadCategorizedDataset.CAT_PV_BASELINE:
                return "光伏基准出力曲线 (AE列)";
            default:
                return norm;
        }
    }

    /**
     * 查询指定项目与分类下的数据集列表（附带 24 小时预览曲线，不返回庞大的 8760 原文 JSON 以加速列表渲染）
     */
    public List<LoadCategorizedDataset> listDatasets(Long projectId, String category, boolean includeFullSeries) {
        Long pid = (projectId != null && projectId > 0) ? projectId : 1L;
        LambdaQueryWrapper<LoadCategorizedDataset> wrapper = new LambdaQueryWrapper<LoadCategorizedDataset>()
                .eq(LoadCategorizedDataset::getProjectId, pid);
        if (category != null && !category.trim().isEmpty()) {
            String trimmed = category.trim().toUpperCase();
            if ("ELECTRIC_ALL".equals(trimmed)) {
                wrapper.in(LoadCategorizedDataset::getCategory,
                        Arrays.asList(LoadCategorizedDataset.CAT_ELECTRIC_BASE, LoadCategorizedDataset.CAT_ELECTRIC_EXT));
            } else {
                wrapper.eq(LoadCategorizedDataset::getCategory, normalizeCategory(trimmed));
            }
        }
        wrapper.orderByDesc(LoadCategorizedDataset::getIsDefault, LoadCategorizedDataset::getDatasetId);
        List<LoadCategorizedDataset> list = datasetMapper.selectList(wrapper);
        for (LoadCategorizedDataset item : list) {
            hydratePreviewAndOptionalSeries(item, includeFullSeries);
        }
        return list;
    }

    public LoadCategorizedDataset getDatasetDetail(Long datasetId) {
        if (datasetId == null) {
            return null;
        }
        LoadCategorizedDataset entity = datasetMapper.selectById(datasetId);
        if (entity != null) {
            hydratePreviewAndOptionalSeries(entity, true);
        }
        return entity;
    }

    /**
     * 获取指定项目在某分类下的默认激活数据集（若无 is_default=1 则取最新一条；PV_BASELINE 支持沿祖级分组继承共享）
     */
    public LoadCategorizedDataset getActiveDataset(Long projectId, String category) {
        Long pid = (projectId != null && projectId > 0) ? projectId : 1L;
        String normCat = normalizeCategory(category);
        LoadCategorizedDataset entity = datasetMapper.selectOne(
                new LambdaQueryWrapper<LoadCategorizedDataset>()
                        .eq(LoadCategorizedDataset::getProjectId, pid)
                        .eq(LoadCategorizedDataset::getCategory, normCat)
                        .orderByDesc(LoadCategorizedDataset::getIsDefault, LoadCategorizedDataset::getDatasetId)
                        .last("LIMIT 1"));
        if (entity != null) {
            hydratePreviewAndOptionalSeries(entity, true);
            return entity;
        }
        if (LoadCategorizedDataset.CAT_PV_BASELINE.equals(normCat) && projectMapper != null) {
            for (Long ancId : resolveAncestorIdsNearestFirst(pid)) {
                Map<String, Object> groupCfg = moduleConfigService != null
                        ? moduleConfigService.getSavedConfigMap(ancId, "GROUP_SHARED_CONFIG")
                        : Collections.emptyMap();
                boolean shareEnabled = groupCfg == null || groupCfg.isEmpty()
                        || !Boolean.FALSE.equals(groupCfg.get("sharePvBaseline"));
                if (!shareEnabled) {
                    continue;
                }
                LoadCategorizedDataset inherited = null;
                Object explicitDsId = groupCfg != null ? groupCfg.get("sharedPvBaselineDatasetId") : null;
                if (explicitDsId != null) {
                    try {
                        long dsId = Long.parseLong(String.valueOf(explicitDsId).trim());
                        inherited = datasetMapper.selectById(dsId);
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (inherited == null) {
                    inherited = datasetMapper.selectOne(
                            new LambdaQueryWrapper<LoadCategorizedDataset>()
                                    .eq(LoadCategorizedDataset::getProjectId, ancId)
                                    .eq(LoadCategorizedDataset::getCategory, normCat)
                                    .orderByDesc(LoadCategorizedDataset::getIsDefault, LoadCategorizedDataset::getDatasetId)
                                    .last("LIMIT 1"));
                }
                if (inherited != null) {
                    hydratePreviewAndOptionalSeries(inherited, true);
                    return inherited;
                }
            }
        }
        return null;
    }

    /**
     * 解析并保存分类时序数据集
     */
    @Transactional(rollbackFor = Exception.class)
    public LoadCategorizedDataset saveDataset(
            Long projectId,
            String category,
            String datasetName,
            String fileName,
            String unit,
            Double scaleFactor,
            Double referenceCapKw,
            String remark,
            Boolean setAsDefault,
            List<Double> rawSeries,
            List<String> timestamps) {

        if (rawSeries == null || rawSeries.isEmpty()) {
            throw new IllegalArgumentException("上传或粘贴的时序数据不能为空！");
        }
        Long pid = (projectId != null && projectId > 0) ? projectId : 1L;
        String normCat = normalizeCategory(category);
        String cleanUnit = (unit != null && "W".equalsIgnoreCase(unit.trim())) ? "W" : "kW";
        double userScale = (scaleFactor != null && scaleFactor > 0) ? scaleFactor : 1.0;
        double unitToKwFactor = "W".equalsIgnoreCase(cleanUnit) ? 0.001 : 1.0;
        double effectiveKwFactor = userScale * unitToKwFactor;

        int count = rawSeries.size();
        String seriesMode;
        if (count >= 8760) {
            seriesMode = "FULL_8760";
        } else if (count == 24) {
            seriesMode = "TYPICAL_24H";
        } else {
            seriesMode = "SAMPLE_DAYS";
        }

        double sumKw = 0.0;
        double maxKw = 0.0;
        for (Double v : rawSeries) {
            double kw = (v != null && Double.isFinite(v) ? v : 0.0) * effectiveKwFactor;
            sumKw += kw;
            if (kw > maxKw) {
                maxKw = kw;
            }
        }
        double annualTotalEnergyKwh = (count == 24)
                ? sumKw * 365.0
                : (count > 0 && count < 8760 && count % 24 == 0 ? sumKw * (8760.0 / count) : sumKw);

        boolean makeDefault = setAsDefault == null || setAsDefault;
        if (makeDefault) {
            datasetMapper.update(null,
                    new LambdaUpdateWrapper<LoadCategorizedDataset>()
                            .eq(LoadCategorizedDataset::getProjectId, pid)
                            .eq(LoadCategorizedDataset::getCategory, normCat)
                            .set(LoadCategorizedDataset::getIsDefault, 0));
        }

        String finalName = (datasetName != null && !datasetName.trim().isEmpty())
                ? datasetName.trim()
                : ((fileName != null && !fileName.trim().isEmpty()) ? fileName.trim() : (categoryLabel(normCat) + "_" + count + "点"));

        LoadCategorizedDataset entity = new LoadCategorizedDataset();
        entity.setProjectId(pid);
        entity.setCategory(normCat);
        entity.setDatasetName(finalName);
        entity.setFileName(fileName != null && !fileName.trim().isEmpty() ? fileName.trim() : finalName);
        entity.setUnit(cleanUnit);
        entity.setScaleFactor(BigDecimal.valueOf(userScale).setScale(6, RoundingMode.HALF_UP));
        if (referenceCapKw != null && referenceCapKw > 0) {
            entity.setReferenceCapKw(BigDecimal.valueOf(referenceCapKw).setScale(2, RoundingMode.HALF_UP));
        } else if (LoadCategorizedDataset.CAT_PV_BASELINE.equals(normCat)) {
            entity.setReferenceCapKw(new BigDecimal("187.00"));
        }
        entity.setPointCount(count);
        entity.setSeriesMode(seriesMode);
        entity.setTotalEnergyKwh(BigDecimal.valueOf(annualTotalEnergyKwh).setScale(4, RoundingMode.HALF_UP));
        entity.setPeakPowerKw(BigDecimal.valueOf(maxKw).setScale(4, RoundingMode.HALF_UP));
        try {
            entity.setSeriesJson(objectMapper.writeValueAsString(rawSeries));
            if (timestamps != null && !timestamps.isEmpty()) {
                entity.setTimestampsJson(objectMapper.writeValueAsString(timestamps));
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("序列化时序数据失败: " + e.getMessage(), e);
        }
        entity.setIsDefault(makeDefault ? 1 : 0);
        entity.setRemark(remark != null ? remark : ("共 " + count + " 点 (" + seriesMode + ")"));
        entity.setCreateBy(resolveCurrentUsername());
        entity.setCreateTime(new Date());
        entity.setDelFlag("0");

        datasetMapper.insert(entity);
        hydratePreviewAndOptionalSeries(entity, true);
        notifyDatasetStale(pid, "分类时序数据集 [" + finalName + "] 已上传更新，建议重新计算光储评估");
        return entity;
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadCategorizedDataset setDefaultDataset(Long projectId, Long datasetId) {
        LoadCategorizedDataset target = datasetMapper.selectById(datasetId);
        if (target == null) {
            throw new IllegalArgumentException("未找到指定的数据集: " + datasetId);
        }
        if (projectId != null && projectId > 0 && !Objects.equals(projectId, target.getProjectId())) {
            throw new IllegalArgumentException("数据集不属于指定的项目！");
        }
        Long pid = target.getProjectId();
        datasetMapper.update(null,
                new LambdaUpdateWrapper<LoadCategorizedDataset>()
                        .eq(LoadCategorizedDataset::getProjectId, pid)
                        .eq(LoadCategorizedDataset::getCategory, target.getCategory())
                        .set(LoadCategorizedDataset::getIsDefault, 0));
        target.setIsDefault(1);
        datasetMapper.updateById(target);
        hydratePreviewAndOptionalSeries(target, true);
        notifyDatasetStale(pid, "默认分类数据集已切换为 [" + target.getDatasetName() + "]，建议重新计算光储评估");
        return target;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDataset(Long datasetId) {
        if (datasetId == null) {
            return;
        }
        LoadCategorizedDataset existing = datasetMapper.selectById(datasetId);
        if (existing == null) {
            return;
        }
        datasetMapper.deleteById(datasetId);
        if (Integer.valueOf(1).equals(existing.getIsDefault())) {
            LoadCategorizedDataset latest = datasetMapper.selectOne(
                    new LambdaQueryWrapper<LoadCategorizedDataset>()
                            .eq(LoadCategorizedDataset::getProjectId, existing.getProjectId())
                            .eq(LoadCategorizedDataset::getCategory, existing.getCategory())
                            .orderByDesc(LoadCategorizedDataset::getDatasetId)
                            .last("LIMIT 1"));
            if (latest != null) {
                latest.setIsDefault(1);
                datasetMapper.updateById(latest);
            }
        }
        notifyDatasetStale(existing.getProjectId(), "分类数据集 [" + existing.getDatasetName() + "] 已删除，建议重新计算光储评估");
    }

    private void notifyDatasetStale(Long projectId, String reason) {
        if (moduleConfigService == null || projectId == null || projectId <= 0L) {
            return;
        }
        moduleConfigService.markModulesStale(
                projectId, Arrays.asList("PV_STORAGE", "ROOFTOP_PV"), reason);
    }

    private List<Long> resolveAncestorIdsNearestFirst(Long projectId) {
        if (projectMapper == null || projectId == null || projectId <= 0L) {
            return Collections.emptyList();
        }
        LoadProject proj = projectMapper.selectById(projectId);
        if (proj == null || proj.getAncestors() == null || proj.getAncestors().trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> topDown = new ArrayList<>();
        for (String part : proj.getAncestors().split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                try {
                    long id = Long.parseLong(trimmed);
                    if (id > 0L && id != projectId && !topDown.contains(id)) {
                        topDown.add(id);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        Collections.reverse(topDown);
        return topDown;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteByProjectId(Long projectId) {
        if (projectId == null) {
            return;
        }
        datasetMapper.delete(
                new LambdaQueryWrapper<LoadCategorizedDataset>().eq(LoadCategorizedDataset::getProjectId, projectId));
    }

    /**
     * 将数据集转换为换算好单位(kW)与缩放系数的浮点数组序列
     */
    public List<Double> extractNormalizedKwSeries(LoadCategorizedDataset ds) {
        if (ds == null) {
            return Collections.emptyList();
        }
        List<Double> raw = ds.getSeries();
        if (raw == null) {
            hydratePreviewAndOptionalSeries(ds, true);
            raw = ds.getSeries();
        }
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        double unitFactor = "W".equalsIgnoreCase(ds.getUnit()) ? 0.001 : 1.0;
        double scale = ds.getScaleFactor() != null ? ds.getScaleFactor().doubleValue() : 1.0;
        double factor = unitFactor * scale;
        if (Math.abs(factor - 1.0) < 1e-9) {
            return raw;
        }
        List<Double> out = new ArrayList<>(raw.size());
        for (Double v : raw) {
            out.add((v != null ? v : 0.0) * factor);
        }
        return out;
    }

    private void hydratePreviewAndOptionalSeries(LoadCategorizedDataset item, boolean includeFullSeries) {
        if (item == null) {
            return;
        }
        try {
            if (item.getSeriesJson() != null && !item.getSeriesJson().isEmpty()) {
                List<Double> full = objectMapper.readValue(item.getSeriesJson(), new TypeReference<List<Double>>() {});
                double unitFactor = "W".equalsIgnoreCase(item.getUnit()) ? 0.001 : 1.0;
                double scale = item.getScaleFactor() != null ? item.getScaleFactor().doubleValue() : 1.0;
                double factor = unitFactor * scale;

                // 计算 24 小时典型均值预览曲线 (kW)
                double[] sum24 = new double[24];
                int[] cnt24 = new int[24];
                for (int i = 0; i < full.size(); i++) {
                    Double val = full.get(i);
                    double kw = (val != null && Double.isFinite(val) ? val : 0.0) * factor;
                    int h = i % 24;
                    sum24[h] += kw;
                    cnt24[h]++;
                }
                List<Double> preview = new ArrayList<>(24);
                for (int h = 0; h < 24; h++) {
                    double avg = cnt24[h] > 0 ? sum24[h] / cnt24[h] : 0.0;
                    preview.add(Math.round(avg * 1000.0) / 1000.0);
                }
                item.setPreview24h(preview);

                if (includeFullSeries) {
                    item.setSeries(full);
                }
            }
            if (includeFullSeries && item.getTimestampsJson() != null && !item.getTimestampsJson().isEmpty()) {
                item.setTimestamps(objectMapper.readValue(item.getTimestampsJson(), new TypeReference<List<String>>() {}));
            }
        } catch (Exception ignored) {
        }
        if (!includeFullSeries) {
            item.setSeriesJson(null);
            item.setTimestampsJson(null);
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
