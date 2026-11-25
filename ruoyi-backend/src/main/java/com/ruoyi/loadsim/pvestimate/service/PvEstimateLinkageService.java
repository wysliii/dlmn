package com.ruoyi.loadsim.pvestimate.service;

import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.pvestimate.exception.PvEstimateException;
import com.ruoyi.loadsim.service.CategorizedDatasetService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 光伏发电量测算 (PV_ESTIMATE) 项目级绑定持久化与下游光储测算联动服务
 */
@Service
public class PvEstimateLinkageService {

    public static final String MODULE_KEY = "PV_ESTIMATE";
    public static final String MODULE_KEY_PV_STORAGE = "PV_STORAGE";
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int HOURS_NON_LEAP_YEAR = 8760;

    private final LoadProjectModuleConfigService moduleConfigService;
    private final CategorizedDatasetService categorizedDatasetService;

    public PvEstimateLinkageService(
            LoadProjectModuleConfigService moduleConfigService,
            CategorizedDatasetService categorizedDatasetService) {
        this.moduleConfigService = moduleConfigService;
        this.categorizedDatasetService = categorizedDatasetService;
    }

    public Map<String, Object> getSaved(Long projectId) {
        return moduleConfigService.getSavedPayload(projectId, MODULE_KEY);
    }

    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public Map<String, Object> saveEstimate(
            Long projectId,
            Map<String, Object> config,
            Map<String, Object> result,
            boolean syncToBaseline,
            String datasetName,
            boolean setAsDefault,
            boolean syncToPvStorage,
            boolean syncInstalledCap,
            String username) {

        Map<String, Object> configCopy = config != null ? new LinkedHashMap<>(config) : new LinkedHashMap<>();
        LoadCategorizedDataset syncedDataset = null;
        boolean pvStorageUpdated = false;

        if (syncToBaseline) {
            if (result == null) {
                throw new PvEstimateException(400, "缺少光伏发电量测算结果，请先执行光伏测算后再同步");
            }
            List<Double> hourlyAcKw = extractHourlySeries(result.get("hourlyAcKw"));
            if (hourlyAcKw.size() != HOURS_NON_LEAP_YEAR) {
                throw new PvEstimateException(400, "缺少完整的 8760 小时交流出力序列，请先执行光伏发电量测算后再同步");
            }

            Double capacityKw = resolveCapacityKw(configCopy);
            if (capacityKw == null || capacityKw <= 0.0) {
                throw new PvEstimateException(400, "装机容量 capacityKw 必须大于 0");
            }

            List<String> timestamps8760 = buildCanonical8760Timestamps();
            String finalDatasetName = (datasetName != null && !datasetName.trim().isEmpty())
                    ? datasetName.trim()
                    : buildDefaultDatasetName(configCopy, result, capacityKw);
            String remark = buildDatasetRemark(configCopy, result, capacityKw);

            syncedDataset = categorizedDatasetService.saveDataset(
                    projectId,
                    LoadCategorizedDataset.CAT_PV_BASELINE,
                    finalDatasetName,
                    "pvlib_estimate_8760.csv",
                    "kW",
                    1.0,
                    capacityKw,
                    remark,
                    setAsDefault,
                    hourlyAcKw,
                    timestamps8760);

            String nowStr = LocalDateTime.now().format(TS_FMT);
            configCopy.put("syncedDatasetId", syncedDataset.getDatasetId());
            configCopy.put("syncedDatasetName", syncedDataset.getDatasetName());
            configCopy.put("syncedReferenceCapKw", capacityKw);
            configCopy.put("syncedAt", nowStr);

            if (syncToPvStorage) {
                pvStorageUpdated = updatePvStorageWithBaseline(
                        projectId, syncedDataset, capacityKw, syncInstalledCap, username);
            }
        }

        moduleConfigService.savePayload(projectId, MODULE_KEY, configCopy, result, username);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("projectId", projectId);
        response.put("saved", moduleConfigService.getSavedPayload(projectId, MODULE_KEY));
        response.put("syncedDataset", syncedDataset);
        response.put("syncedDatasetId", syncedDataset != null ? syncedDataset.getDatasetId() : null);
        response.put("pvStorageUpdated", pvStorageUpdated);
        return response;
    }

    @SuppressWarnings("unchecked")
    private boolean updatePvStorageWithBaseline(
            Long projectId,
            LoadCategorizedDataset syncedDataset,
            double capacityKw,
            boolean syncInstalledCap,
            String username) {

        Map<String, Object> pvSaved = moduleConfigService.getSavedPayload(projectId, MODULE_KEY_PV_STORAGE);
        if (!Boolean.TRUE.equals(pvSaved.get("exists")) || !(pvSaved.get("config") instanceof Map)) {
            return false;
        }
        Map<String, Object> pvCfg = new LinkedHashMap<>((Map<String, Object>) pvSaved.get("config"));
        Object rawForm = pvCfg.get("form");
        Map<String, Object> pvForm = rawForm instanceof Map
                ? new LinkedHashMap<>((Map<String, Object>) rawForm)
                : new LinkedHashMap<>();

        pvForm.put("pvBaseCapRef", capacityKw);
        if (syncInstalledCap) {
            pvForm.put("pvInstalledCap", capacityKw);
        }

        Object rawPvSrc = pvForm.get("pvBaselineSource");
        Map<String, Object> pvSrc = rawPvSrc instanceof Map
                ? new LinkedHashMap<>((Map<String, Object>) rawPvSrc)
                : new LinkedHashMap<>();
        pvSrc.put("sourceMode", "EXISTING_SERVICE");
        pvSrc.put("datasetId", syncedDataset.getDatasetId());
        pvSrc.put("scaleFactor", 1.0);
        pvSrc.put("targetAnnualEnergyKwh", null);
        pvSrc.put("customSeries", null);
        pvSrc.put("customTimestamps", null);
        pvForm.put("pvBaselineSource", pvSrc);

        if (rawForm instanceof Map) {
            pvCfg.put("form", pvForm);
            pvCfg.put("savedSimDigest", "");
        } else {
            pvCfg = pvForm;
        }

        moduleConfigService.savePayload(projectId, MODULE_KEY_PV_STORAGE, pvCfg, null, username);
        moduleConfigService.markModulesStale(
                projectId,
                Collections.singletonList(MODULE_KEY_PV_STORAGE),
                "已同步 pvlib 光伏发电量测算 8760h 曲线，建议重新执行光储仿真");
        return true;
    }

    private List<Double> extractHourlySeries(Object raw) {
        if (!(raw instanceof List<?>)) {
            return Collections.emptyList();
        }
        List<?> list = (List<?>) raw;
        List<Double> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Number) {
                double val = ((Number) item).doubleValue();
                out.add(Double.isFinite(val) ? val : 0.0);
            } else if (item != null) {
                try {
                    double val = Double.parseDouble(String.valueOf(item));
                    out.add(Double.isFinite(val) ? val : 0.0);
                } catch (NumberFormatException ignored) {
                    out.add(0.0);
                }
            } else {
                out.add(0.0);
            }
        }
        return out;
    }

    private Double resolveCapacityKw(Map<String, Object> config) {
        if (config == null) {
            return null;
        }
        Object formObj = config.get("form");
        if (formObj instanceof Map<?, ?>) {
            Double v = toDouble(((Map<?, ?>) formObj).get("capacityKw"));
            if (v != null) {
                return v;
            }
        }
        return toDouble(config.get("capacityKw"));
    }

    private String buildDefaultDatasetName(
            Map<String, Object> config,
            Map<String, Object> result,
            double capacityKw) {
        String locationTag = null;
        Object gridObj = result != null ? result.get("matchedGrid") : null;
        if (gridObj instanceof Map<?, ?>) {
            Object city = ((Map<?, ?>) gridObj).get("city");
            if (city != null && !String.valueOf(city).trim().isEmpty()) {
                locationTag = String.valueOf(city).trim();
            }
        }
        if (locationTag == null || locationTag.isEmpty()) {
            Double lat = toDouble(config.get("wgsLat"));
            Double lon = toDouble(config.get("wgsLon"));
            if (lat != null && lon != null) {
                locationTag = String.format(Locale.ROOT, "%.2fN_%.2fE", lat, lon);
            } else {
                locationTag = "8760物理仿真";
            }
        }
        String capStr = Math.abs(capacityKw - Math.rint(capacityKw)) < 1e-4
                ? String.format(Locale.ROOT, "%.0f", capacityKw)
                : String.format(Locale.ROOT, "%.2f", capacityKw);
        return "pvlib物理仿真_" + locationTag + "_" + capStr + "kWp";
    }

    private String buildDatasetRemark(
            Map<String, Object> config,
            Map<String, Object> result,
            double capacityKw) {
        Map<?, ?> formMap = config.get("form") instanceof Map<?, ?> ? (Map<?, ?>) config.get("form") : Collections.emptyMap();
        Double wgsLat = toDouble(config.get("wgsLat"));
        Double wgsLon = toDouble(config.get("wgsLon"));
        Double tilt = toDouble(formMap.get("tilt"));
        Double azimuth = toDouble(formMap.get("azimuth"));
        Object mounting = formMap.get("mountingType");
        Double annualKwh = result != null ? toDouble(result.get("annualAcKwh")) : null;
        Double specificYield = result != null ? toDouble(result.get("specificYieldKwhPerKwp")) : null;
        Double pr = result != null ? toDouble(result.get("performanceRatio")) : null;

        StringBuilder sb = new StringBuilder("pvlib 8760h物理仿真");
        sb.append(String.format(Locale.ROOT, " | 装机 %.2f kWp", capacityKw));
        if (wgsLon != null && wgsLat != null) {
            sb.append(String.format(Locale.ROOT, " | WGS-84(%.4f°E,%.4f°N)", wgsLon, wgsLat));
        }
        if (tilt != null || azimuth != null) {
            sb.append(String.format(Locale.ROOT, " | 倾角%.1f°/方位%.1f°",
                    tilt != null ? tilt : 0.0, azimuth != null ? azimuth : 180.0));
        }
        if (mounting != null) {
            sb.append(" | ").append(mounting);
        }
        if (annualKwh != null) {
            sb.append(String.format(Locale.ROOT, " | 年发电 %.1f kWh", annualKwh));
        }
        if (specificYield != null) {
            sb.append(String.format(Locale.ROOT, " | 利用 %.1f h", specificYield));
        }
        if (pr != null) {
            sb.append(String.format(Locale.ROOT, " | PR %.1f%%", pr * 100.0));
        }
        return sb.toString();
    }

    private List<String> buildCanonical8760Timestamps() {
        List<String> list = new ArrayList<>(HOURS_NON_LEAP_YEAR);
        LocalDate d = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 12, 31);
        while (!d.isAfter(end)) {
            for (int h = 0; h < 24; h++) {
                list.add(d.atTime(h, 0).format(TS_FMT));
            }
            d = d.plusDays(1);
        }
        return list;
    }

    private Double toDouble(Object obj) {
        if (obj instanceof Number) {
            double v = ((Number) obj).doubleValue();
            return Double.isFinite(v) ? v : null;
        }
        if (obj != null) {
            try {
                double v = Double.parseDouble(String.valueOf(obj).trim());
                return Double.isFinite(v) ? v : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
