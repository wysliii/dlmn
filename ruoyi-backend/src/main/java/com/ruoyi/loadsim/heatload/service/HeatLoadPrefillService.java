package com.ruoyi.loadsim.heatload.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.*;
import com.ruoyi.loadsim.heatload.engine.HeatLoadEnums;
import com.ruoyi.loadsim.heatload.engine.HeatLoadParamRegistry;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurvey;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 上游数据只读预填、缺失项留空手填、拉取式变更哈希计算与差异对比服务
 * （严格只读 load_project / load_project_survey / ROOFTOP_PV，零侵入上游模块）
 */
@Service
public class HeatLoadPrefillService {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final LoadProjectMapper projectMapper;
    private final LoadProjectSurveyMapper surveyMapper;
    private final LoadProjectModuleConfigService moduleConfigService;
    private final ObjectMapper objectMapper;
    private final HeatLoadParamRegistry registry = HeatLoadParamRegistry.getDefault();

    public HeatLoadPrefillService(
            LoadProjectMapper projectMapper,
            LoadProjectSurveyMapper surveyMapper,
            LoadProjectModuleConfigService moduleConfigService,
            ObjectMapper objectMapper) {
        this.projectMapper = projectMapper;
        this.surveyMapper = surveyMapper;
        this.moduleConfigService = moduleConfigService;
        this.objectMapper = objectMapper;
    }

    public HeatLoadConfig buildInitialConfig(LoadProject project) {
        LoadProjectSurvey survey = findSurvey(project.getProjectId());
        Map<String, Object> surveyData = parseJsonMap(survey != null ? survey.getSurveyJson() : null);
        Map<String, Double> rooftopPerimeters = extractRooftopPerimeters(project.getProjectId());

        HeatLoadConfig cfg = new HeatLoadConfig();
        cfg.setSchemaVersion(1);
        cfg.setParamVersion(registry.getVersion());
        cfg.setActiveScenario(HeatLoadEnums.SCENARIO_BASELINE);
        cfg.setRetrofitEnabled(false);

        List<String> summaryNotes = new ArrayList<>();
        ScenarioConfig baseline = buildScenarioFromUpstream(project, survey, surveyData, rooftopPerimeters, summaryNotes);
        cfg.getScenarios().put(HeatLoadEnums.SCENARIO_BASELINE, baseline);

        PrefillMeta prefill = new PrefillMeta();
        prefill.setSurveyId(survey != null ? survey.getSurveyId() : null);
        prefill.setPrefillHash(computeUpstreamHash(project, survey, surveyData));
        prefill.setSyncedAt(LocalDateTime.now().format(TS_FMT));
        prefill.setLightingDensityRefWm2(computeLightingDensityRef(surveyData, baseline.getGlobal().getTotalAreaM2()));
        prefill.setSourceSummary(summaryNotes);
        cfg.setPrefill(prefill);

        ReportMeta meta = new ReportMeta();
        meta.setProjectTitle(project.getProjectName() != null ? project.getProjectName() : "");
        meta.setBuilderUnit(survey != null && survey.getUnitName() != null ? survey.getUnitName() : "");
        meta.setCalcStage("方案设计");
        cfg.setReportMeta(meta);
        return cfg;
    }

    public String computeUpstreamHash(Long projectId) {
        LoadProject project = projectMapper.selectById(projectId);
        if (project == null) return "";
        LoadProjectSurvey survey = findSurvey(projectId);
        Map<String, Object> surveyData = parseJsonMap(survey != null ? survey.getSurveyJson() : null);
        return computeUpstreamHash(project, survey, surveyData);
    }

    public String computeUpstreamHash(LoadProject project, LoadProjectSurvey survey, Map<String, Object> surveyData) {
        Map<String, Object> canonical = new LinkedHashMap<>();
        if (project != null) {
            canonical.put("provinceName", str(project.getProvinceName()));
            canonical.put("cityName", str(project.getCityName()));
            canonical.put("districtName", str(project.getDistrictName()));
            canonical.put("longitude", project.getLongitude());
            canonical.put("latitude", project.getLatitude());
            canonical.put("sceneType", str(project.getSceneType()));
        }
        if (survey != null) {
            canonical.put("templateType", str(survey.getTemplateType()));
            Map<String, Object> general = asMap(surveyData.get("general"));
            Map<String, Object> gSnap = new LinkedHashMap<>();
            gSnap.put("buildingAreaM2", general.get("buildingAreaM2"));
            gSnap.put("studentCount", general.get("studentCount"));
            gSnap.put("staffCount", general.get("staffCount"));
            gSnap.put("boardingStudentCount", general.get("boardingStudentCount"));
            gSnap.put("hospitalStaffCount", general.get("hospitalStaffCount"));
            gSnap.put("bedCount", general.get("bedCount"));
            gSnap.put("agencyStaffCount", general.get("agencyStaffCount"));
            canonical.put("general", gSnap);

            Map<String, Object> heating = asMap(surveyData.get("heating"));
            Map<String, Object> hSnap = new LinkedHashMap<>();
            hSnap.put("heatingAreaM2", heating.get("heatingAreaM2"));
            hSnap.put("terminalTypes", heating.get("terminalTypes"));
            hSnap.put("wallInsulationHas", heating.get("wallInsulationHas"));
            hSnap.put("wallInsulationYear", heating.get("wallInsulationYear"));
            hSnap.put("windowDoorType", heating.get("windowDoorType"));
            hSnap.put("windowDoorSeal", heating.get("windowDoorSeal"));
            hSnap.put("highCeilingSpaces", heating.get("highCeilingSpaces"));

            List<Map<String, Object>> bSnaps = new ArrayList<>();
            for (Object item : asList(heating.get("buildings"))) {
                Map<String, Object> bm = asMap(item);
                Map<String, Object> bs = new LinkedHashMap<>();
                bs.put("name", bm.get("name"));
                bs.put("funcType", bm.get("funcType"));
                bs.put("areaM2", bm.get("areaM2"));
                bs.put("floors", bm.get("floors"));
                bs.put("floorHeightM", bm.get("floorHeightM"));
                bs.put("orientation", bm.get("orientation"));
                bs.put("buildYear", bm.get("buildYear"));
                bs.put("energyStandardPct", bm.get("energyStandardPct"));
                bs.put("targetTempC", bm.get("targetTempC"));
                bSnaps.add(bs);
            }
            hSnap.put("buildings", bSnaps);
            canonical.put("heating", hSnap);
        }
        try {
            String json = objectMapper.writeValueAsString(canonical);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(json.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : dig) hex.append(String.format("%02x", b));
            return "sha256:" + hex;
        } catch (Exception ex) {
            return "";
        }
    }

    public List<PrefillDiffItem> computePrefillDiff(Long projectId, ScenarioConfig currentScenario) {
        LoadProject project = projectMapper.selectById(projectId);
        if (project == null) return Collections.emptyList();
        HeatLoadConfig freshCfg = buildInitialConfig(project);
        ScenarioConfig incoming = freshCfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
        if (currentScenario == null || incoming == null) return Collections.emptyList();

        List<PrefillDiffItem> diffs = new ArrayList<>();
        GlobalParams cg = currentScenario.getGlobal() != null ? currentScenario.getGlobal() : new GlobalParams();
        GlobalParams ig = incoming.getGlobal() != null ? incoming.getGlobal() : new GlobalParams();

        compareGlobalField(diffs, "cityKey", "城市", cg.getCityName(), ig.getCityName(), cg.getCityMatchBy(), ig.getCityMatchBy());
        compareGlobalField(diffs, "totalAreaM2", "总供暖面积(㎡)", cg.getTotalAreaM2(), ig.getTotalAreaM2(), null, HeatLoadEnums.FieldSource.SURVEY);
        compareGlobalField(diffs, "totalPersons", "总人数", cg.getTotalPersons(), ig.getTotalPersons(), null, HeatLoadEnums.FieldSource.SURVEY);
        compareGlobalField(diffs, "terminal", "供暖末端", cg.getTerminal(), ig.getTerminal(), null, HeatLoadEnums.FieldSource.SURVEY);

        Map<String, ZoneInput> curByName = new LinkedHashMap<>();
        if (currentScenario.getZones() != null) {
            for (ZoneInput z : currentScenario.getZones()) {
                if (z.getName() != null && !z.getName().trim().isEmpty()) {
                    curByName.put(z.getName().trim(), z);
                }
            }
        }
        Set<String> incomingNames = new HashSet<>();
        if (incoming.getZones() != null) {
            for (ZoneInput iz : incoming.getZones()) {
                String nm = iz.getName() != null ? iz.getName().trim() : "";
                if (nm.isEmpty()) continue;
                incomingNames.add(nm);
                ZoneInput cz = curByName.get(nm);
                if (cz == null) {
                    PrefillDiffItem add = new PrefillDiffItem();
                    add.setId("ADD:" + nm);
                    add.setScope("ZONE");
                    add.setZoneName(nm);
                    add.setField("_zone");
                    add.setFieldLabel("新增楼栋热区");
                    add.setCurrentValue("（当前无）");
                    add.setIncomingValue(nm + " (" + (iz.getAreaM2() != null ? iz.getAreaM2() + "㎡" : "-") + ")");
                    add.setIncomingSource(HeatLoadEnums.FieldSource.SURVEY);
                    add.setDefaultChecked(true);
                    add.setAction("ADD_ZONE");
                    add.setIncomingZone(iz);
                    diffs.add(add);
                    continue;
                }
                compareZoneField(diffs, cz, iz, "areaM2", "面积(㎡)", cz.getAreaM2(), iz.getAreaM2());
                compareZoneField(diffs, cz, iz, "floors", "层数", cz.getFloors(), iz.getFloors());
                compareZoneField(diffs, cz, iz, "structHeightM", "结构层高(m)", cz.getStructHeightM(), iz.getStructHeightM());
                compareZoneField(diffs, cz, iz, "indoorTempC", "室内温度(℃)", cz.getIndoorTempC(), iz.getIndoorTempC());
                compareZoneField(diffs, cz, iz, "orientation", "主导朝向", cz.getOrientation(), iz.getOrientation());
                compareZoneField(diffs, cz, iz, "eraOverride", "热区年代档", cz.getEraOverride(), iz.getEraOverride());
                if (iz.getPerimeterM() != null) {
                    compareZoneField(diffs, cz, iz, "perimeterM", "外墙周长(m)", cz.getPerimeterM(), iz.getPerimeterM());
                }
                if (iz.getNetHeightM() != null) {
                    compareZoneField(diffs, cz, iz, "netHeightM", "净高(m)", cz.getNetHeightM(), iz.getNetHeightM());
                }
            }
        }
        return diffs;
    }

    private ScenarioConfig buildScenarioFromUpstream(
            LoadProject project,
            LoadProjectSurvey survey,
            Map<String, Object> surveyData,
            Map<String, Double> rooftopPerimeters,
            List<String> notes) {
        ScenarioConfig sc = new ScenarioConfig();
        sc.setLabel("现状基准工况");
        GlobalParams g = new GlobalParams();
        sc.setGlobal(g);

        // 1. 匹配城市（内蒙古 14 城别名 -> 省内经纬度最近台站 -> 自定义）
        HeatLoadParamRegistry.CityParam matched = matchProjectCity(project, notes);
        if (matched != null) {
            g.setCityKey(matched.getKey());
            g.setCityName(matched.getName());
            g.setCustomCity(false);
            g.setOutdoorTempC(matched.getOutdoorTempC());
            g.setOutdoorTempSource(matched.getSource());
        } else {
            g.setCityKey(HeatLoadEnums.CUSTOM_CITY_KEY);
            String fallbackName = firstNonEmpty(project.getCityName(), project.getDistrictName(), project.getProvinceName(), "自定义城市");
            g.setCityName(fallbackName);
            g.setCustomCity(true);
            g.setOutdoorTempC(null);
            g.setOutdoorTempSource("");
            g.setCityMatchBy("CUSTOM_REQUIRED");
            notes.add("城市：[" + fallbackName + "] 不在内置内蒙古14城列表中，请手填室外计算温度与规范出处");
        }

        // 2. 建筑类型
        String tplType = survey != null ? str(survey.getTemplateType()) : "";
        String scene = str(project.getSceneType());
        if ("SCHOOL".equalsIgnoreCase(tplType) || "SCHOOL".equalsIgnoreCase(scene)) {
            g.setBuildingType("学校");
        } else if ("HOSPITAL".equalsIgnoreCase(tplType) || "HOSPITAL_24H".equalsIgnoreCase(scene)) {
            g.setBuildingType("医院");
        } else if ("GOV_AGENCY".equalsIgnoreCase(tplType) || "OFFICE".equalsIgnoreCase(scene)) {
            g.setBuildingType("政府");
        } else {
            g.setBuildingType("公建");
        }

        Map<String, Object> general = asMap(surveyData.get("general"));
        Map<String, Object> heating = asMap(surveyData.get("heating"));

        // 3. 末端形式、门窗类型与门窗密封
        List<Object> termList = asList(heating.get("terminalTypes"));
        g.setTerminal(mapTerminalTypes(termList));
        if (!termList.isEmpty()) {
            notes.add("供暖末端 ← 收资表：" + HeatLoadEnums.Terminal.fromCodeOrLabel(g.getTerminal()).getLabel());
        }
        String mappedWinTier = mapWindowDoorType(str(heating.get("windowDoorType")));
        Double mappedN1 = mapWindowDoorSealToN1(str(heating.get("windowDoorSeal")));
        Integer wallInsYear = toInt(heating.get("wallInsulationYear"));

        // 超高空间索引（按名称匹配净高）
        Map<String, Double> highCeilingByName = new LinkedHashMap<>();
        for (Object hc : asList(heating.get("highCeilingSpaces"))) {
            Map<String, Object> hm = asMap(hc);
            String hn = str(hm.get("name"));
            Double hh = toDouble(hm.get("heightM"));
            if (!hn.isEmpty() && hh != null && hh > 0) {
                highCeilingByName.put(hn, hh);
            }
        }

        // 4. 总人数与分栋热区
        int totalPersons = computeTotalPersons(tplType, general);
        g.setTotalPersons(totalPersons);

        List<Object> buildings = asList(heating.get("buildings"));
        List<ZoneInput> zones = new ArrayList<>();
        Map<HeatLoadEnums.Era, Double> eraAreaWeight = new LinkedHashMap<>();
        double buildingAreaSum = 0.0;

        for (int i = 0; i < buildings.size() && zones.size() < HeatLoadEnums.MAX_ZONES; i++) {
            Map<String, Object> bm = asMap(buildings.get(i));
            String bName = str(bm.get("name"));
            Double area = toDouble(bm.get("areaM2"));
            if (bName.isEmpty() && (area == null || area <= 0)) {
                continue;
            }
            if (bName.isEmpty()) {
                bName = "楼栋" + (i + 1);
            }
            ZoneInput z = new ZoneInput();
            z.setZoneId("z_" + (zones.size() + 1));
            z.setName(bName);
            z.setSurveyBuildingRef(bName);
            String funcType = str(bm.get("funcType"));
            z.setFuncType(funcType);

            Map<String, String> srcs = z.getFieldSources();
            if (area != null && area > 0) {
                z.setAreaM2(area);
                buildingAreaSum += area;
                srcs.put("areaM2", HeatLoadEnums.FieldSource.SURVEY);
            } else {
                srcs.put("areaM2", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            }
            Integer floors = toInt(bm.get("floors"));
            if (floors != null && floors >= 1) {
                z.setFloors(floors);
                srcs.put("floors", HeatLoadEnums.FieldSource.SURVEY);
            } else {
                srcs.put("floors", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            }
            Double fh = toDouble(bm.get("floorHeightM"));
            if (fh != null && fh > 0) {
                z.setStructHeightM(fh);
                srcs.put("structHeightM", HeatLoadEnums.FieldSource.SURVEY);
            } else {
                srcs.put("structHeightM", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            }

            // 净高：仅当超高空间台账有同名高度时带入，否则留空手填
            Double hcHeight = findMatchingHighCeiling(bName, highCeilingByName);
            if (hcHeight != null) {
                z.setNetHeightM(hcHeight);
                srcs.put("netHeightM", HeatLoadEnums.FieldSource.SURVEY);
            } else {
                z.setNetHeightM(null);
                srcs.put("netHeightM", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            }

            // 外墙周长：仅当同项目 ROOFTOP_PV 有同名楼栋屋面数据时带入，否则留空手填（不唤起卫星、不填估算假数）
            Double roofPerim = findMatchingRooftopPerimeter(bName, rooftopPerimeters);
            if (roofPerim != null && roofPerim > 0) {
                z.setPerimeterM(Math.round(roofPerim * 10.0) / 10.0);
                srcs.put("perimeterM", HeatLoadEnums.FieldSource.ROOFTOP);
            } else {
                z.setPerimeterM(null);
                srcs.put("perimeterM", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            }

            // 窗墙比：收资表无该项，留空手填
            z.setWwr(null);
            srcs.put("wwr", HeatLoadEnums.FieldSource.PENDING_MANUAL);

            Double tTemp = toDouble(bm.get("targetTempC"));
            if (tTemp != null && tTemp >= 5 && tTemp <= 32) {
                z.setIndoorTempC(tTemp);
                srcs.put("indoorTempC", HeatLoadEnums.FieldSource.SURVEY);
            } else {
                z.setIndoorTempC(defaultIndoorTempByFunc(funcType, bName));
                srcs.put("indoorTempC", HeatLoadEnums.FieldSource.MANUAL);
            }

            String oriStr = str(bm.get("orientation"));
            z.setOrientation(HeatLoadEnums.Orientation.fromCodeOrLabel(oriStr).getCode());
            if (!oriStr.isEmpty()) {
                srcs.put("orientation", HeatLoadEnums.FieldSource.SURVEY);
            }

            Integer buildYear = toInt(bm.get("buildYear"));
            Double energyStd = toDouble(bm.get("energyStandardPct"));
            HeatLoadEnums.Era zEra = inferEra(buildYear, energyStd, wallInsYear);
            z.setEraOverride(zEra.getCode());
            eraAreaWeight.merge(zEra, area != null && area > 0 ? area : 1.0, Double::sum);

            // 外窗构造覆盖（若收资有明确门窗类型）
            EnvelopeInput env = buildDefaultEnvelope(zEra);
            if (mappedWinTier != null) {
                EnvelopePartInput winPart = env.getWin();
                String defWin = registry.getDefaultTier(zEra, "win");
                winPart.setTier(mappedWinTier);
                winPart.setU(registry.lookupU("win", mappedWinTier));
                winPart.setTierOverridden(!mappedWinTier.equals(defWin));
                winPart.setUOverridden(false);
            }
            z.setEnvelope(env);

            // 渗透与得热按功能给参考初值
            applyInfilAndGainsDefaults(z, funcType, bName, mappedN1);
            zones.add(z);
        }

        // 全局年代 = 分栋年代的面积加权众数；与全局一致的楼栋 eraOverride 置 null（跟随全局）
        HeatLoadEnums.Era globalEra = HeatLoadEnums.Era.Y2015_PLUS;
        double maxW = -1.0;
        for (Map.Entry<HeatLoadEnums.Era, Double> e : eraAreaWeight.entrySet()) {
            if (e.getValue() > maxW) {
                maxW = e.getValue();
                globalEra = e.getKey();
            }
        }
        g.setEra(globalEra.getCode());
        for (ZoneInput z : zones) {
            if (globalEra.getCode().equals(z.getEraOverride())) {
                z.setEraOverride(null);
            }
        }

        // 若收资表尚无楼栋明细，初始化 1 条空白热区供手填
        if (zones.isEmpty()) {
            ZoneInput blank = new ZoneInput();
            blank.setZoneId("z_1");
            blank.setName("1号楼");
            blank.setIndoorTempC(20.0);
            blank.setOrientation("S");
            blank.setEnvelope(buildDefaultEnvelope(globalEra));
            blank.getFieldSources().put("areaM2", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            blank.getFieldSources().put("floors", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            blank.getFieldSources().put("structHeightM", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            blank.getFieldSources().put("netHeightM", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            blank.getFieldSources().put("perimeterM", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            blank.getFieldSources().put("wwr", HeatLoadEnums.FieldSource.PENDING_MANUAL);
            zones.add(blank);
            notes.add("当前项目收资表暂无分栋台账，已创建默认空热区行，请手填或上传 Excel 计算表");
        } else {
            allocatePersonsToZones(zones, tplType, general, totalPersons);
            notes.add("已从收资表分栋台账带入 " + zones.size() + " 个热区（缺失的周长/净高/窗墙比已留空待手填）");
        }

        Double heatArea = toDouble(heating.get("heatingAreaM2"));
        if (heatArea == null && survey != null && survey.getHeatingAreaM2() != null) {
            heatArea = survey.getHeatingAreaM2().doubleValue();
        }
        if (heatArea == null || heatArea <= 0) {
            if (buildingAreaSum > 0) {
                heatArea = buildingAreaSum;
            } else {
                heatArea = toDouble(general.get("buildingAreaM2"));
                if ((heatArea == null || heatArea <= 0) && survey != null && survey.getBuildingAreaM2() != null) {
                    heatArea = survey.getBuildingAreaM2().doubleValue();
                }
            }
        }
        g.setTotalAreaM2(heatArea != null && heatArea > 0 ? Math.round(heatArea * 100.0) / 100.0 : null);
        sc.setZones(zones);
        return sc;
    }

    private HeatLoadParamRegistry.CityParam matchProjectCity(LoadProject project, List<String> notes) {
        String[] candidates = {
                project.getDistrictName(),
                project.getCityName(),
                project.getLocationAddress(),
                project.getRegionName()
        };
        for (String c : candidates) {
            HeatLoadParamRegistry.CityParam hit = registry.findCityByNameOrAlias(c);
            if (hit != null) {
                notes.add("城市 ← 项目位置名称匹配：" + hit.getName() + " (" + hit.getOutdoorTempC() + " ℃)");
                return hit;
            }
        }
        String prov = str(project.getProvinceName());
        if ((prov.isEmpty() || prov.contains("内蒙古")) && project.getLatitude() != null && project.getLongitude() != null) {
            HeatLoadParamRegistry.CityParam near = registry.findNearestCity(project.getLatitude(), project.getLongitude(), 150.0);
            if (near != null) {
                notes.add("城市 ← 按项目经纬度就近匹配：" + near.getName() + " (" + near.getOutdoorTempC() + " ℃)");
                return near;
            }
        }
        return null;
    }

    private Map<String, Double> extractRooftopPerimeters(Long projectId) {
        Map<String, Double> map = new LinkedHashMap<>();
        try {
            Map<String, Object> roofCfg = moduleConfigService.getSavedConfigMap(projectId, "ROOFTOP_PV");
            if (roofCfg == null || roofCfg.isEmpty()) return map;
            List<Object> bldList = asList(roofCfg.get("buildings"));
            if (!bldList.isEmpty()) {
                for (Object item : bldList) {
                    Map<String, Object> bm = asMap(item);
                    String nm = str(bm.get("buildingName"));
                    Double perim = computePerimeterFromRoofMap(bm);
                    if (!nm.isEmpty() && perim != null && perim > 0) {
                        map.put(nm, perim);
                    }
                }
            } else {
                String nm = str(roofCfg.get("buildingName"));
                Double perim = computePerimeterFromRoofMap(roofCfg);
                if (!nm.isEmpty() && perim != null && perim > 0) {
                    map.put(nm, perim);
                }
            }
        } catch (Exception ignored) {
            // 只读容错
        }
        return map;
    }

    private Double computePerimeterFromRoofMap(Map<String, Object> m) {
        List<Object> poly = asList(m.get("roofPolygon"));
        if (poly.size() >= 3) {
            double sum = 0.0;
            for (int i = 0; i < poly.size(); i++) {
                Map<String, Object> p1 = asMap(poly.get(i));
                Map<String, Object> p2 = asMap(poly.get((i + 1) % poly.size()));
                Double x1 = toDouble(p1.get("x")), y1 = toDouble(p1.get("y"));
                Double x2 = toDouble(p2.get("x")), y2 = toDouble(p2.get("y"));
                if (x1 == null || y1 == null || x2 == null || y2 == null) return null;
                sum += Math.hypot(x2 - x1, y2 - y1);
            }
            return sum > 0 ? sum : null;
        }
        Double ew = toDouble(m.get("roofLengthEw"));
        Double ns = toDouble(m.get("roofWidthNs"));
        if (ew != null && ew > 0 && ns != null && ns > 0) {
            return 2.0 * (ew + ns);
        }
        return null;
    }

    private Double findMatchingRooftopPerimeter(String buildingName, Map<String, Double> map) {
        if (map.isEmpty() || buildingName == null) return null;
        if (map.containsKey(buildingName)) return map.get(buildingName);
        for (Map.Entry<String, Double> e : map.entrySet()) {
            if (e.getKey().contains(buildingName) || buildingName.contains(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }

    private Double findMatchingHighCeiling(String buildingName, Map<String, Double> map) {
        if (map.isEmpty() || buildingName == null) return null;
        if (map.containsKey(buildingName)) return map.get(buildingName);
        for (Map.Entry<String, Double> e : map.entrySet()) {
            if (e.getKey().contains(buildingName) || buildingName.contains(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }

    private EnvelopeInput buildDefaultEnvelope(HeatLoadEnums.Era era) {
        EnvelopeInput env = new EnvelopeInput();
        env.setWall(makePart(era, "wall"));
        env.setWin(makePart(era, "win"));
        env.setRoof(makePart(era, "roof"));
        env.setFloor(makePart(era, "floor"));
        return env;
    }

    private EnvelopePartInput makePart(HeatLoadEnums.Era era, String part) {
        EnvelopePartInput p = new EnvelopePartInput();
        String tier = registry.getDefaultTier(era, part);
        p.setTier(tier);
        p.setU(registry.lookupU(part, tier));
        p.setK(1.0);
        return p;
    }

    private void applyInfilAndGainsDefaults(ZoneInput z, String funcType, String name, Double sealN1) {
        String key = (funcType + " " + name).trim();
        InfiltrationInput inf = z.getInfil();
        GainsInput g = z.getGains();
        if (key.contains("宿舍") || key.contains("公寓")) {
            inf.setN1(sealN1 != null ? sealN1 : 0.30);
            inf.setOpenPerHour(1.0);
            inf.setOpenMinutes(3.0);
            inf.setN2(3.0);
            g.setSensibleWPerPerson(60.0);
            g.setLightingWPerM2(5.0);
        } else if (key.contains("餐厅") || key.contains("食堂")) {
            inf.setN1(sealN1 != null ? sealN1 : 0.40);
            inf.setOpenPerHour(3.0);
            inf.setOpenMinutes(3.0);
            inf.setN2(5.0);
            g.setSensibleWPerPerson(80.0);
            g.setLightingWPerM2(6.0);
        } else if (key.contains("体育") || key.contains("操场") || key.contains("礼堂")) {
            inf.setN1(sealN1 != null ? sealN1 : 0.35);
            inf.setOpenPerHour(1.0);
            inf.setOpenMinutes(5.0);
            inf.setN2(3.0);
            g.setSensibleWPerPerson(110.0);
            g.setLightingWPerM2(6.0);
        } else if (key.contains("办公") || key.contains("行政") || key.contains("综合")) {
            inf.setN1(sealN1 != null ? sealN1 : 0.30);
            inf.setOpenPerHour(2.0);
            inf.setOpenMinutes(5.0);
            inf.setN2(4.0);
            g.setSensibleWPerPerson(70.0);
            g.setLightingWPerM2(9.0);
        } else if (key.contains("病房")) {
            inf.setN1(sealN1 != null ? sealN1 : 0.30);
            inf.setOpenPerHour(1.0);
            inf.setOpenMinutes(3.0);
            inf.setN2(3.0);
            g.setSensibleWPerPerson(60.0);
            g.setLightingWPerM2(7.0);
        } else {
            inf.setN1(sealN1 != null ? sealN1 : 0.30);
            inf.setOpenPerHour(2.0);
            inf.setOpenMinutes(5.0);
            inf.setN2(4.0);
            g.setSensibleWPerPerson(75.0);
            g.setLightingWPerM2(8.0);
        }
    }

    private void allocatePersonsToZones(List<ZoneInput> zones, String tplType, Map<String, Object> general, int totalPersons) {
        if (zones.isEmpty() || totalPersons <= 0) {
            for (ZoneInput z : zones) z.setPersons(0);
            return;
        }
        double sumArea = 0;
        int maxIdx = 0;
        double maxArea = -1;
        for (int i = 0; i < zones.size(); i++) {
            double a = zones.get(i).getAreaM2() != null ? zones.get(i).getAreaM2() : 1.0;
            sumArea += a;
            if (a > maxArea) {
                maxArea = a;
                maxIdx = i;
            }
        }
        int allocated = 0;
        for (ZoneInput z : zones) {
            double a = z.getAreaM2() != null ? z.getAreaM2() : 1.0;
            int p = (int) Math.floor(totalPersons * (a / sumArea));
            z.setPersons(p);
            allocated += p;
        }
        int rem = totalPersons - allocated;
        zones.get(maxIdx).setPersons(zones.get(maxIdx).getPersons() + rem);
    }

    private int computeTotalPersons(String tplType, Map<String, Object> general) {
        if ("SCHOOL".equalsIgnoreCase(tplType)) {
            return nz(toInt(general.get("studentCount"))) + nz(toInt(general.get("staffCount")));
        }
        if ("HOSPITAL".equalsIgnoreCase(tplType)) {
            return nz(toInt(general.get("hospitalStaffCount"))) + nz(toInt(general.get("bedCount")));
        }
        if ("GOV_AGENCY".equalsIgnoreCase(tplType)) {
            return nz(toInt(general.get("agencyStaffCount")));
        }
        int sum = nz(toInt(general.get("studentCount"))) + nz(toInt(general.get("staffCount")))
                + nz(toInt(general.get("agencyStaffCount"))) + nz(toInt(general.get("hospitalStaffCount")));
        return Math.max(sum, 0);
    }

    private Double computeLightingDensityRef(Map<String, Object> surveyData, Double totalAreaM2) {
        if (totalAreaM2 == null || totalAreaM2 <= 0) return null;
        Map<String, Object> lighting = asMap(surveyData.get("lighting"));
        double kwSum = 0;
        for (Object item : asList(lighting.get("lamps"))) {
            Map<String, Object> m = asMap(item);
            Double p = toDouble(m.get("powerKw"));
            Double c = toDouble(m.get("count"));
            if (p != null && c != null && p > 0 && c > 0) kwSum += p * c;
        }
        if (kwSum <= 0) return null;
        return Math.round((kwSum * 1000.0 / totalAreaM2) * 10.0) / 10.0;
    }

    private HeatLoadEnums.Era inferEra(Integer buildYear, Double energyStd, Integer wallInsYear) {
        if (wallInsYear != null && buildYear != null && wallInsYear > buildYear) {
            return HeatLoadEnums.Era.RETROFITTED;
        }
        if (energyStd != null && energyStd > 0) {
            if (energyStd >= 65) return HeatLoadEnums.Era.Y2015_PLUS;
            if (energyStd >= 50) return HeatLoadEnums.Era.Y2005_2015;
            return HeatLoadEnums.Era.Y1980_2005;
        }
        if (buildYear != null) {
            if (buildYear < 1980) return HeatLoadEnums.Era.PRE_1980;
            if (buildYear < 2005) return HeatLoadEnums.Era.Y1980_2005;
            if (buildYear < 2015) return HeatLoadEnums.Era.Y2005_2015;
            return HeatLoadEnums.Era.Y2015_PLUS;
        }
        return HeatLoadEnums.Era.Y2015_PLUS;
    }

    private String mapTerminalTypes(List<Object> list) {
        boolean hasRad = false, hasFloor = false, hasFan = false;
        for (Object o : list) {
            String s = str(o);
            if (s.contains("暖气片") || s.contains("散热器")) hasRad = true;
            else if (s.contains("地暖")) hasFloor = true;
            else if (s.contains("盘管") || s.contains("空调")) hasFan = true;
        }
        if (hasFloor && !hasRad && !hasFan) return HeatLoadEnums.Terminal.FLOOR_RADIANT.getCode();
        if (hasFan && !hasRad) return HeatLoadEnums.Terminal.FAN_COIL.getCode();
        return HeatLoadEnums.Terminal.RADIATOR.getCode();
    }

    private String mapWindowDoorType(String s) {
        if (s == null || s.isEmpty()) return null;
        if (s.contains("断桥铝") && s.contains("三")) return "三玻两腔";
        if (s.contains("断桥铝")) return "断桥铝双玻";
        if (s.contains("塑钢") && s.contains("中空")) return "双玻中空塑钢";
        if (s.contains("单层") || s.contains("单玻")) return "单玻木窗";
        if (s.contains("双玻")) return "双玻塑窗";
        return null;
    }

    private Double mapWindowDoorSealToN1(String s) {
        if ("良好".equals(s)) return 0.30;
        if ("一般".equals(s)) return 0.50;
        if ("较差".equals(s)) return 0.80;
        return null;
    }

    private double defaultIndoorTempByFunc(String funcType, String name) {
        String key = (funcType + " " + name);
        if (key.contains("体育")) return 13.0;
        if (key.contains("餐厅") || key.contains("食堂")) return 17.0;
        if (key.contains("宿舍") || key.contains("办公")) return 19.0;
        return 20.0;
    }

    private void compareGlobalField(List<PrefillDiffItem> diffs, String field, String label, Object cur, Object inc, String curSrc, String incSrc) {
        if (inc == null || Objects.equals(cur, inc)) return;
        PrefillDiffItem item = new PrefillDiffItem();
        item.setId("GLOBAL:" + field);
        item.setScope("GLOBAL");
        item.setZoneName("全局参数");
        item.setField(field);
        item.setFieldLabel(label);
        item.setCurrentValue(cur);
        item.setIncomingValue(inc);
        item.setCurrentSource(curSrc);
        item.setIncomingSource(incSrc);
        item.setDefaultChecked(!HeatLoadEnums.FieldSource.MANUAL.equals(curSrc));
        item.setAction("UPDATE");
        diffs.add(item);
    }

    private void compareZoneField(List<PrefillDiffItem> diffs, ZoneInput cz, ZoneInput iz, String field, String label, Object cur, Object inc) {
        if (inc == null) return;
        if (cur instanceof Number && inc instanceof Number) {
            if (Math.abs(((Number) cur).doubleValue() - ((Number) inc).doubleValue()) < 1e-4) return;
        } else if (Objects.equals(cur, inc)) {
            return;
        }
        String curSrc = cz.getFieldSources() != null ? cz.getFieldSources().get(field) : null;
        String incSrc = iz.getFieldSources() != null ? iz.getFieldSources().get(field) : HeatLoadEnums.FieldSource.SURVEY;
        PrefillDiffItem item = new PrefillDiffItem();
        item.setId("ZONE:" + cz.getName() + ":" + field);
        item.setScope("ZONE");
        item.setZoneName(cz.getName());
        item.setField(field);
        item.setFieldLabel(label);
        item.setCurrentValue(cur);
        item.setIncomingValue(inc);
        item.setCurrentSource(curSrc);
        item.setIncomingSource(incSrc);
        boolean isManual = HeatLoadEnums.FieldSource.MANUAL.equals(curSrc) || HeatLoadEnums.FieldSource.EXCEL_IMPORT.equals(curSrc);
        item.setDefaultChecked(!isManual);
        item.setAction("UPDATE");
        diffs.add(item);
    }

    private LoadProjectSurvey findSurvey(Long projectId) {
        if (projectId == null) return null;
        return surveyMapper.selectOne(new LambdaQueryWrapper<LoadProjectSurvey>()
                .eq(LoadProjectSurvey::getProjectId, projectId)
                .last("LIMIT 1"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonMap(String json) {
        if (json == null || json.trim().isEmpty()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object obj) {
        return obj instanceof Map ? (Map<String, Object>) obj : Collections.emptyMap();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object obj) {
        return obj instanceof List ? (List<Object>) obj : Collections.emptyList();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static String firstNonEmpty(String... arr) {
        for (String s : arr) {
            if (s != null && !s.trim().isEmpty()) return s.trim();
        }
        return "";
    }

    private static Double toDouble(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).doubleValue();
        try {
            String s = String.valueOf(o).trim();
            return s.isEmpty() ? null : Double.parseDouble(s);
        } catch (Exception ex) {
            return null;
        }
    }

    private static Integer toInt(Object o) {
        Double d = toDouble(o);
        return d == null ? null : (int) Math.round(d);
    }

    private static int nz(Integer v) {
        return v == null ? 0 : Math.max(v, 0);
    }
}
