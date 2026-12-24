package com.ruoyi.loadsim.survey.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 三类能源费用托管项目调研收资表模板注册中心与口径计算器：
 * - SCHOOL: 学校能源费用托管项目调研收资表
 * - HOSPITAL: 医院能源费用托管项目收资表
 * - GOV_AGENCY: 机关单位能源费用托管项目调研收资表
 *
 * 提供：默认数据结构生成、深度合并与派生字段自动同步、1:1 标准 4 列行列表生成、完备率与缺失项统计、工程核算指标。
 */
public final class SurveyTemplateRegistry {

    public static final String TPL_SCHOOL = "SCHOOL";
    public static final String TPL_HOSPITAL = "HOSPITAL";
    public static final String TPL_GOV_AGENCY = "GOV_AGENCY";

    private SurveyTemplateRegistry() {
    }

    public static String normalizeTemplateType(String raw) {
        if (raw == null) {
            return TPL_GOV_AGENCY;
        }
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if (s.contains("SCHOOL") || s.contains("学校")) {
            return TPL_SCHOOL;
        }
        if (s.contains("HOSPITAL") || s.contains("医院")) {
            return TPL_HOSPITAL;
        }
        if (s.contains("GOV") || s.contains("OFFICE") || s.contains("机关") || s.contains("政务")) {
            return TPL_GOV_AGENCY;
        }
        return TPL_GOV_AGENCY;
    }

    public static String inferTemplateFromSceneType(String sceneType) {
        if (sceneType == null) {
            return TPL_GOV_AGENCY;
        }
        String s = sceneType.trim().toUpperCase(Locale.ROOT);
        if ("SCHOOL".equals(s)) {
            return TPL_SCHOOL;
        }
        if ("HOSPITAL_24H".equals(s) || s.contains("HOSPITAL")) {
            return TPL_HOSPITAL;
        }
        return TPL_GOV_AGENCY;
    }

    public static String getTemplateTitle(String templateType) {
        String tpl = normalizeTemplateType(templateType);
        if (TPL_SCHOOL.equals(tpl)) {
            return "学校能源费用托管项目调研收资表";
        }
        if (TPL_HOSPITAL.equals(tpl)) {
            return "医院能源费用托管项目收资表";
        }
        return "机关单位能源费用托管项目调研收资表";
    }

    public static String getTemplateShortLabel(String templateType) {
        String tpl = normalizeTemplateType(templateType);
        if (TPL_SCHOOL.equals(tpl)) {
            return "学校";
        }
        if (TPL_HOSPITAL.equals(tpl)) {
            return "医院";
        }
        return "机关单位";
    }

    public static List<Map<String, Object>> getTemplateCatalog() {
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(buildTplMeta(TPL_SCHOOL, "学校能源费用托管项目调研收资表", "学校",
                "涵盖教职工/在校生/住校生、寒暑假起止、双季燃气单价、中水利用、生活热水及教学/体育馆/宿舍/办公楼分栋摸底",
                Arrays.asList("教学楼", "体育馆", "宿舍楼", "办公楼")));
        list.add(buildTplMeta(TPL_HOSPITAL, "医院能源费用托管项目收资表", "医院",
                "涵盖职工/床位/住院人数、病房24h连续供暖、手术/ICU温控、净化空调机组(百/千/万级)、噪声敏感提醒及门诊/病房/医技/后勤分栋摸底",
                Arrays.asList("门诊楼", "病房楼", "医技楼", "宿舍/后勤")));
        list.add(buildTplMeta(TPL_GOV_AGENCY, "机关单位能源费用托管项目调研收资表", "机关单位",
                "涵盖机关人数、办公/食堂/值班室分栋用能作息、单双制气价/电价、采暖围护结构及暖通空调照明运维摸底",
                Arrays.asList("办公楼", "食堂", "宿舍/值班室")));
        return list;
    }

    private static Map<String, Object> buildTplMeta(String type, String title, String shortLabel, String desc, List<String> defaultBuildings) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("templateType", type);
        m.put("title", title);
        m.put("shortLabel", shortLabel);
        m.put("description", desc);
        m.put("defaultBuildings", defaultBuildings);
        return m;
    }

    public static List<Map<String, String>> getSectionMetaList(String templateType) {
        String tpl = normalizeTemplateType(templateType);
        List<Map<String, String>> sections = new ArrayList<>();
        sections.add(sec("general", "总体情况", "基本概况、产权、屋顶与人员/假期"));
        sections.add(sec("electricity", "电力供应", "变压器、电压、近三年与逐月电费、电价及8760负荷"));
        sections.add(sec("gas", "燃气情况", "燃气单价、收费形式与近三年燃气费"));
        sections.add(sec("water", "用水情况", "供水单价、水费账单、绿化/水龙头与中水利用"));
        sections.add(sec("heating", "供暖与建筑", "供暖方式、分栋清单、围护结构、作息温度及热泵站址管网"));
        if (!TPL_GOV_AGENCY.equals(tpl)) {
            sections.add(sec("hotWater", "生活热水", "生活热水供应方式、年供水量与设备铭牌"));
        } else {
            sections.add(sec("hotWater", "生活热水(选填)", "机关食堂/值班洗浴等生活热水按需选填"));
        }
        sections.add(sec("lighting", "照明系统", "节能灯具更换、老旧灯管清查与地下停车场照明"));
        sections.add(sec("hvac", "空调系统", "分体空调、中央空调冷热源/水泵/冷却塔/末端/群控/净化机组"));
        sections.add(sec("operation", "运维管理", "物业服务、自主运维、外委维修与备品备件界定"));
        sections.add(sec("attachments", "附件与统计", "现场踏勘照片、账单/铭牌附件与收资完备率核查"));
        return sections;
    }

    private static Map<String, String> sec(String key, String label, String desc) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        m.put("desc", desc);
        return m;
    }

    public static List<Integer> getDefaultBillYears() {
        int currentYear = LocalDate.now().getYear();
        return Arrays.asList(currentYear - 3, currentYear - 2, currentYear - 1, currentYear);
    }

    public static List<Integer> getPastThreeYears() {
        return getPastThreeYears(LocalDate.now().getYear());
    }

    public static List<Integer> getPastThreeYears(int currentYear) {
        return Arrays.asList(currentYear - 3, currentYear - 2, currentYear - 1);
    }

    public static List<Map<String, Object>> computePastThreeYearEnergyFees(Map<String, Object> surveyData) {
        return computePastThreeYearEnergyFees(surveyData, LocalDate.now().getYear());
    }

    public static List<Map<String, Object>> computePastThreeYearEnergyFees(Map<String, Object> surveyData, int currentYear) {
        Map<String, Object> data = asMap(surveyData);
        Map<String, Object> elec = asMap(data.get("electricity"));
        Map<String, Object> water = asMap(data.get("water"));
        Map<String, Object> gas = asMap(data.get("gas"));
        Map<String, Object> heating = asMap(data.get("heating"));
        return computePastThreeYearEnergyFees(elec, water, gas, heating, currentYear);
    }

    private static List<Map<String, Object>> computePastThreeYearEnergyFees(
            Map<String, Object> elec,
            Map<String, Object> water,
            Map<String, Object> gas,
            Map<String, Object> heating,
            int currentYear) {
        boolean hasGas = !Boolean.FALSE.equals(gas.get("hasGas"));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Integer y : getPastThreeYears(currentYear)) {
            String k = String.valueOf(y);
            Double e = extractYearValuePreferAnnual(elec, "annualFees", "monthlyFees", y);
            Double w = extractYearValuePreferAnnual(water, "annualFees", "monthlyFees", y);
            Double g = hasGas ? toDouble(asMap(gas.get("annualFees")).get(k)) : null;
            Double h = toDouble(asMap(heating.get("annualFees")).get(k));

            double total = 0.0;
            if (e != null && e > 0) total += e;
            if (w != null && w > 0) total += w;
            if (g != null && g > 0) total += g;
            if (h != null && h > 0) total += h;
            if (total <= 0) {
                continue;
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("year", y);
            row.put("elecWan", (e != null && e > 0) ? round4(e) : null);
            row.put("waterWan", (w != null && w > 0) ? round4(w) : null);
            row.put("gasWan", (g != null && g > 0) ? round4(g) : null);
            row.put("heatingWan", (h != null && h > 0) ? round4(h) : null);
            row.put("totalWan", round4(total));
            list.add(row);
        }
        return list;
    }

    public static Map<String, Object> createDefaultSurveyData(String templateType, String defaultUnitName) {
        String tpl = normalizeTemplateType(templateType);
        Map<String, Object> root = new LinkedHashMap<>();

        // 1. 总体情况
        Map<String, Object> general = new LinkedHashMap<>();
        general.put("unitName", defaultUnitName != null ? defaultUnitName : "");
        general.put("contactName", "");
        general.put("contactPhone", "");
        general.put("buildingAreaM2", null);
        general.put("commissionDate", "");
        general.put("propertyRightsStatus", "");
        general.put("propertyRightsDesc", "");
        general.put("floorCount", "");
        general.put("aboveGroundFloors", null);
        general.put("undergroundFloors", null);
        general.put("roofAreaM2", null);
        general.put("roofStructures", new ArrayList<String>());
        general.put("roofWaterproofMaterial", "");
        general.put("roofWaterproofDate", "");
        general.put("roofDesc", "");
        // 学校专属
        general.put("staffCount", null);
        general.put("studentCount", null);
        general.put("boardingStudentCount", null);
        general.put("winterVacationStart", "");
        general.put("winterVacationEnd", "");
        general.put("summerVacationStart", "");
        general.put("summerVacationEnd", "");
        general.put("vacationRemark", "");
        // 医院专属
        general.put("hospitalStaffCount", null);
        general.put("bedCount", null);
        general.put("lastYearInpatients", null);
        // 机关专属
        general.put("agencyStaffCount", null);
        root.put("general", general);

        // 2. 电力供应（统一默认包含近三年及今年已产生年份）
        List<Integer> defaultYears = getDefaultBillYears();
        Map<String, Object> electricity = new LinkedHashMap<>();
        electricity.put("transformers", new ArrayList<Map<String, Object>>());
        electricity.put("transformerText", "");
        electricity.put("voltageLevel", "10kV");
        electricity.put("billYears", new ArrayList<>(defaultYears));
        electricity.put("annualFees", initYearDoubleMap(defaultYears));
        electricity.put("annualKwhs", initYearDoubleMap(defaultYears));
        electricity.put("monthlyFees", initYearMonthlyMap(defaultYears));
        electricity.put("monthlyKwhs", initYearMonthlyMap(defaultYears));
        electricity.put("ytdMonths", new LinkedHashMap<String, Object>());
        electricity.put("tariffSettlementMode", "");
        electricity.put("fixedPrice", null);
        electricity.put("tipPrice", null);
        electricity.put("peakPrice", null);
        electricity.put("flatPrice", null);
        electricity.put("valleyPrice", null);
        electricity.put("deepValleyPrice", null);
        electricity.put("basicDemandMode", "");
        electricity.put("basicDemandPrice", null);
        electricity.put("basicDemandRemark", "");
        electricity.put("priceSummaryText", "");
        electricity.put("load8760Status", "待调取");
        electricity.put("load8760Remark", "");
        electricity.put("accountNo", "");
        root.put("electricity", electricity);

        // 3. 燃气
        Map<String, Object> gas = new LinkedHashMap<>();
        gas.put("hasGas", true);
        gas.put("pricingMode", "");
        gas.put("unitPrice", null);
        gas.put("heatingSeasonPrice", null);
        gas.put("nonHeatingSeasonPrice", null);
        gas.put("billYears", new ArrayList<>(defaultYears));
        gas.put("annualFees", initYearDoubleMap(defaultYears));
        gas.put("annualVolumes", initYearDoubleMap(defaultYears));
        gas.put("remark", "");
        root.put("gas", gas);

        // 4. 用水
        Map<String, Object> water = new LinkedHashMap<>();
        water.put("supplier", "");
        water.put("unitPrice", null);
        water.put("billYears", new ArrayList<>(defaultYears));
        water.put("annualFees", initYearDoubleMap(defaultYears));
        water.put("annualTons", initYearDoubleMap(defaultYears));
        water.put("monthlyFees", initYearMonthlyMap(defaultYears));
        water.put("monthlyTons", initYearMonthlyMap(defaultYears));
        water.put("greeningUseDomestic", "");
        water.put("greeningSeparateMeter", "");
        water.put("greeningDesc", "");
        water.put("mainUsages", new ArrayList<String>());
        water.put("mainUsagesRemark", "");
        water.put("faucets", new ArrayList<Map<String, Object>>());
        water.put("faucetSummaryText", "");
        water.put("reclaimedWaterDesc", "");
        root.put("water", water);

        // 5. 供暖与建筑
        Map<String, Object> heating = new LinkedHashMap<>();
        heating.put("heatingMode", "");
        heating.put("unitPrice", null);
        heating.put("priceRemark", "");
        heating.put("heatingAreaM2", null);
        heating.put("adjustedHeatingAreaM2", null);
        heating.put("billYears", new ArrayList<>(defaultYears));
        heating.put("annualFees", initYearDoubleMap(defaultYears));
        heating.put("heatingStartMmDd", "10-15");
        heating.put("heatingEndMmDd", "04-15");
        heating.put("heatingPeriodText", "");
        heating.put("terminalTypes", new ArrayList<String>());
        heating.put("wallInsulationHas", "");
        heating.put("wallInsulationType", "");
        heating.put("wallInsulationYear", "");
        heating.put("wallInsulationDesc", "");
        heating.put("windowDoorType", "");
        heating.put("windowDoorSeal", "");
        heating.put("windowDoorSealDesc", "");
        heating.put("buildings", createDefaultBuildings(tpl));

        Map<String, Object> dailySchedule = new LinkedHashMap<>();
        dailySchedule.put("workday", TPL_GOV_AGENCY.equals(tpl) ? "08:30-18:00" : (TPL_SCHOOL.equals(tpl) ? "08:20-18:00" : "08:00-17:30"));
        dailySchedule.put("weekend", "");
        dailySchedule.put("holiday", "");
        dailySchedule.put("hospitalOutpatient", "08:00-17:30");
        dailySchedule.put("hospitalWard", "24h连续供暖");
        dailySchedule.put("hospitalAdmin", "08:00-17:30");
        dailySchedule.put("nightWeekendReduceDesc", "");
        heating.put("dailySchedule", dailySchedule);

        heating.put("tempRequirementSummary", "");
        heating.put("hardAcceptanceLine", "");
        heating.put("hospitalIcuTempDesc", "");
        heating.put("highCeilingSpaces", new ArrayList<Map<String, Object>>());

        Map<String, Object> hpSite = new LinkedHashMap<>();
        hpSite.put("locationType", "");
        hpSite.put("locationDesc", "");
        hpSite.put("availableAreaM2", null);
        hpSite.put("nearestBuildingDistM", null);
        hpSite.put("noiseSensitiveNote", "");
        heating.put("heatPumpSite", hpSite);

        Map<String, Object> cable = new LinkedHashMap<>();
        cable.put("lengthM", null);
        cable.put("routeDesc", "");
        cable.put("needNewTray", "");
        heating.put("cableToHeatPump", cable);

        heating.put("pipeToBuildingsNote", "");
        heating.put("recommendedHpUnit", "");
        heating.put("hpBasisAreaM2", null);
        heating.put("hpSelectionRemark", "");
        root.put("heating", heating);

        // 6. 生活热水
        Map<String, Object> hotWater = new LinkedHashMap<>();
        hotWater.put("enabled", !TPL_GOV_AGENCY.equals(tpl));
        hotWater.put("annualTons", null);
        hotWater.put("supplyModes", new ArrayList<String>());
        hotWater.put("equipments", new ArrayList<Map<String, Object>>());
        hotWater.put("remark", "");
        root.put("hotWater", hotWater);

        // 7. 照明
        Map<String, Object> lighting = new LinkedHashMap<>();
        lighting.put("ledRetrofitDesc", "");
        lighting.put("oldLamps", new ArrayList<Map<String, Object>>());
        lighting.put("dailyHours", null);
        lighting.put("dailyHoursRemark", "");
        lighting.put("hasUndergroundParking", false);
        lighting.put("parkingSensorControl", "");
        lighting.put("parkingLightingDesc", "");
        lighting.put("parkingLampPowerKw", null);
        lighting.put("parkingLampCount", null);
        lighting.put("parkingLamps", new ArrayList<Map<String, Object>>());
        root.put("lighting", lighting);

        // 8. 空调
        Map<String, Object> hvac = new LinkedHashMap<>();
        hvac.put("hvacTypes", new ArrayList<String>());
        hvac.put("splitAcTotalCount", null);
        hvac.put("splitAcList", new ArrayList<Map<String, Object>>());
        hvac.put("operationDesc", "");
        hvac.put("centralChillers", new ArrayList<Map<String, Object>>());
        hvac.put("coolingTowers", new ArrayList<Map<String, Object>>());
        hvac.put("waterPumps", new ArrayList<Map<String, Object>>());
        Map<String, Object> terminals = new LinkedHashMap<>();
        terminals.put("fcuCount", null);
        terminals.put("ahuCount", null);
        terminals.put("fauCount", null);
        terminals.put("remark", "");
        hvac.put("terminals", terminals);
        Map<String, Object> vrf = new LinkedHashMap<>();
        vrf.put("hasVrf", false);
        vrf.put("outdoorCount", null);
        vrf.put("indoorCount", null);
        vrf.put("brand", "");
        vrf.put("remark", "");
        hvac.put("vrf", vrf);
        Map<String, Object> gc = new LinkedHashMap<>();
        gc.put("hasGroupControl", false);
        gc.put("brand", "");
        gc.put("remark", "");
        hvac.put("groupControl", gc);
        Map<String, Object> serviceScope = new LinkedHashMap<>();
        serviceScope.put("buildingsDesc", "");
        serviceScope.put("startMonth", null);
        serviceScope.put("endMonth", null);
        serviceScope.put("remark", "");
        hvac.put("serviceScope", serviceScope);
        hvac.put("purificationUnits", new ArrayList<Map<String, Object>>());
        root.put("hvac", hvac);

        // 9. 运维
        Map<String, Object> operation = new LinkedHashMap<>();
        operation.put("propertyCompany", "");
        operation.put("propertyFeeWan", null);
        operation.put("selfMaintHas", "");
        operation.put("selfMaintStaffCount", null);
        operation.put("selfMaintAnnualFeeWan", null);
        operation.put("selfMaintScope", "");
        operation.put("selfMaintDesc", "");
        operation.put("outsourceHas", "");
        operation.put("outsourceScope", "");
        operation.put("outsourceAnnualFeeWan", null);
        operation.put("outsourceDesc", "");
        operation.put("sparePartsLimitYuan", null);
        operation.put("sparePartsBoundary", "");
        operation.put("sparePartsSupplier", "");
        root.put("operation", operation);

        return root;
    }

    public static List<Map<String, Object>> createDefaultBuildings(String templateType) {
        String tpl = normalizeTemplateType(templateType);
        List<Map<String, Object>> list = new ArrayList<>();
        if (TPL_SCHOOL.equals(tpl)) {
            list.add(bldg("教学楼", "教学", 20.0));
            list.add(bldg("体育馆", "体育/场馆", 14.0));
            list.add(bldg("宿舍楼", "宿舍", 18.0));
            list.add(bldg("办公楼", "办公", 20.0));
        } else if (TPL_HOSPITAL.equals(tpl)) {
            list.add(bldg("门诊楼", "门诊", 21.0));
            list.add(bldg("病房楼", "病房(24h)", 23.0));
            list.add(bldg("医技楼", "医技", 19.0));
            list.add(bldg("宿舍/后勤", "宿舍/后勤", 18.0));
        } else {
            list.add(bldg("办公楼", "办公", 20.0));
            list.add(bldg("食堂", "食堂", 18.0));
            list.add(bldg("宿舍/值班室", "宿舍/值班", 18.0));
        }
        return list;
    }

    private static Map<String, Object> bldg(String name, String funcType, Double targetTempC) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("funcType", funcType);
        m.put("areaM2", null);
        m.put("floors", null);
        m.put("floorHeightM", null);
        m.put("orientation", "");
        m.put("buildYear", null);
        m.put("energyStandardPct", null);
        m.put("radiatorReplaced", "");
        m.put("radiatorReplaceYear", null);
        m.put("radiatorType", "");
        m.put("radiatorCorrosionDesc", "");
        m.put("targetTempC", targetTempC);
        m.put("pipeLengthM", null);
        m.put("pipeLayMode", "");
        m.put("breakRoad", "");
        m.put("remark", "");
        return m;
    }

    private static Map<String, Object> initYearDoubleMap(List<Integer> years) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Integer y : years) {
            m.put(String.valueOf(y), null);
        }
        return m;
    }

    private static Map<String, Object> initYearMonthlyMap(List<Integer> years) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Integer y : years) {
            List<Double> months = new ArrayList<>(12);
            for (int i = 0; i < 12; i++) {
                months.add(null);
            }
            m.put(String.valueOf(y), months);
        }
        return m;
    }

    /**
     * 将输入数据与模板默认结构深度合并，并计算超高折算面积等派生值
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> mergeWithDefaults(String templateType, Map<String, Object> raw, String fallbackUnitName) {
        String tpl = normalizeTemplateType(templateType);
        Map<String, Object> base = createDefaultSurveyData(tpl, fallbackUnitName);
        if (raw != null) {
            deepMergeMap(base, raw);
        }

        // 1. 统一历史年份与当年(含今年已产生月度槽位)补齐
        int currentYear = LocalDate.now().getYear();
        ensureBillYearsAndMonthlySlots(asMap(base.get("electricity")), true, true, false, false, currentYear);
        ensureBillYearsAndMonthlySlots(asMap(base.get("water")), true, false, true, false, currentYear);
        ensureBillYearsAndMonthlySlots(asMap(base.get("gas")), false, false, false, true, currentYear);
        ensureBillYearsAndMonthlySlots(asMap(base.get("heating")), false, false, false, false, currentYear);

        // 2. 历史手写日期/年份与楼层/变压器结构化温和规整（防止前端打开时突变触发自动保存）
        Map<String, Object> general = asMap(base.get("general"));
        normalizeGeneralFields(general, currentYear);

        Map<String, Object> elec = asMap(base.get("electricity"));
        for (Map<String, Object> tr : asListOfMap(elec.get("transformers"))) {
            Integer cnt = toInt(tr.get("count"));
            if ((cnt == null || cnt <= 0)
                    && (toDouble(tr.get("capacityKva")) != null || !str(tr.get("name")).isEmpty() || !str(tr.get("model")).isEmpty())) {
                tr.put("count", 1);
            }
        }

        // 如果分栋清单为空，补回默认占位行
        Map<String, Object> heating = asMap(base.get("heating"));
        normalizeHeatingFields(heating);
        List<Map<String, Object>> buildings = asListOfMap(heating.get("buildings"));
        if (buildings.isEmpty()) {
            heating.put("buildings", createDefaultBuildings(tpl));
        }
        // 自动计算超高明细项折算增加面积
        List<Map<String, Object>> highCeilings = asListOfMap(heating.get("highCeilingSpaces"));
        double extraHighArea = 0.0;
        for (Map<String, Object> hc : highCeilings) {
            Double area = toDouble(hc.get("areaM2"));
            Double h = toDouble(hc.get("heightM"));
            if (area != null && area > 0 && h != null && h > 3.0) {
                double extra = round2(area * ((h / 3.0) - 1.0));
                hc.put("extraEquivAreaM2", extra);
                extraHighArea += extra;
            } else {
                hc.put("extraEquivAreaM2", 0.0);
            }
        }
        Double rawHeatArea = toDouble(heating.get("heatingAreaM2"));
        if (rawHeatArea != null && rawHeatArea > 0) {
            heating.put("adjustedHeatingAreaM2", round2(rawHeatArea + extraHighArea));
        } else if (extraHighArea > 0) {
            heating.put("adjustedHeatingAreaM2", round2(extraHighArea));
        }

        // 若未人工选择匹数，根据建筑面积/折算供暖面积提供参考
        Double basisArea = toDouble(heating.get("hpBasisAreaM2"));
        if (basisArea == null) {
            basisArea = toDouble(heating.get("adjustedHeatingAreaM2"));
        }
        if (basisArea == null) {
            basisArea = toDouble(heating.get("heatingAreaM2"));
        }
        if (basisArea == null) {
            basisArea = toDouble(general.get("buildingAreaM2"));
        }
        if (basisArea != null && heating.get("hpBasisAreaM2") == null) {
            heating.put("hpBasisAreaM2", round2(basisArea));
        }
        String recUnit = str(heating.get("recommendedHpUnit"));
        if (recUnit.isEmpty() && basisArea != null && basisArea > 0) {
            heating.put("recommendedHpUnit", basisArea < 6000.0 ? "30匹" : "60匹");
        }
        return base;
    }

    @SuppressWarnings("unchecked")
    private static void ensureBillYearsAndMonthlySlots(
            Map<String, Object> sec,
            boolean hasMonthlyFees,
            boolean hasMonthlyKwhs,
            boolean hasMonthlyTons,
            boolean hasAnnualVolumes,
            int currentYear) {
        if (sec == null || sec.isEmpty()) {
            return;
        }
        TreeSet<Integer> yearSet = new TreeSet<>(getDefaultBillYears());
        collectYears(yearSet, sec);
        yearSet.add(currentYear);
        List<Integer> sortedYears = new ArrayList<>(yearSet);
        sec.put("billYears", sortedYears);

        Map<String, Object> annualFees = ensureChildMap(sec, "annualFees");
        Map<String, Object> annualKwhs = hasMonthlyKwhs ? ensureChildMap(sec, "annualKwhs") : null;
        Map<String, Object> annualTons = hasMonthlyTons ? ensureChildMap(sec, "annualTons") : null;
        Map<String, Object> annualVols = hasAnnualVolumes ? ensureChildMap(sec, "annualVolumes") : null;
        Map<String, Object> monthlyFees = hasMonthlyFees ? ensureChildMap(sec, "monthlyFees") : null;
        Map<String, Object> monthlyKwhs = hasMonthlyKwhs ? ensureChildMap(sec, "monthlyKwhs") : null;
        Map<String, Object> monthlyTons = hasMonthlyTons ? ensureChildMap(sec, "monthlyTons") : null;

        for (Integer y : sortedYears) {
            String k = String.valueOf(y);
            if (!annualFees.containsKey(k)) annualFees.put(k, null);
            if (annualKwhs != null && !annualKwhs.containsKey(k)) annualKwhs.put(k, null);
            if (annualTons != null && !annualTons.containsKey(k)) annualTons.put(k, null);
            if (annualVols != null && !annualVols.containsKey(k)) annualVols.put(k, null);
            if (monthlyFees != null) ensureMonthlyArray(monthlyFees, k);
            if (monthlyKwhs != null) ensureMonthlyArray(monthlyKwhs, k);
            if (monthlyTons != null) ensureMonthlyArray(monthlyTons, k);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> ensureChildMap(Map<String, Object> parent, String key) {
        Object obj = parent.get(key);
        if (obj instanceof Map) {
            return (Map<String, Object>) obj;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        parent.put(key, m);
        return m;
    }

    @SuppressWarnings("unchecked")
    private static void ensureMonthlyArray(Map<String, Object> monthlyMap, String yearKey) {
        Object existing = monthlyMap.get(yearKey);
        List<Double> list = new ArrayList<>(12);
        if (existing instanceof List) {
            List<?> raw = (List<?>) existing;
            for (int i = 0; i < 12; i++) {
                list.add(i < raw.size() ? toDouble(raw.get(i)) : null);
            }
        } else {
            for (int i = 0; i < 12; i++) {
                list.add(null);
            }
        }
        monthlyMap.put(yearKey, list);
    }

    private static void normalizeGeneralFields(Map<String, Object> general, int currentYear) {
        if (general == null || general.isEmpty()) return;
        String comm = normalizeYearMonthStr(str(general.get("commissionDate")));
        if (!comm.isEmpty()) {
            general.put("commissionDate", comm);
        }
        String wpDate = normalizeYearOnlyStr(str(general.get("roofWaterproofDate")));
        if (!wpDate.isEmpty()) {
            general.put("roofWaterproofDate", wpDate);
        }
        for (String key : Arrays.asList("winterVacationStart", "winterVacationEnd", "summerVacationStart", "summerVacationEnd")) {
            String v = normalizeVacationDateStr(str(general.get(key)));
            if (!v.isEmpty()) {
                general.put(key, v);
            }
        }
        Integer above = toInt(general.get("aboveGroundFloors"));
        Integer under = toInt(general.get("undergroundFloors"));
        if ((above != null || under != null) && str(general.get("floorCount")).isEmpty()) {
            List<String> parts = new ArrayList<>();
            if (above != null && above > 0) parts.add("地上" + above + "层");
            if (under != null && under > 0) parts.add("地下" + under + "层");
            if (!parts.isEmpty()) {
                general.put("floorCount", String.join("、", parts));
            }
        }
    }

    private static void normalizeHeatingFields(Map<String, Object> heating) {
        if (heating == null || heating.isEmpty()) return;
        String insYr = normalizeYearOnlyStr(str(heating.get("wallInsulationYear")));
        if (!insYr.isEmpty()) {
            heating.put("wallInsulationYear", insYr);
        }
        String hs = normalizeMmDdStr(str(heating.get("heatingStartMmDd")));
        if (!hs.isEmpty()) heating.put("heatingStartMmDd", hs);
        String he = normalizeMmDdStr(str(heating.get("heatingEndMmDd")));
        if (!he.isEmpty()) heating.put("heatingEndMmDd", he);
    }

    private static String normalizeYearMonthStr(String raw) {
        if (raw.isEmpty()) return "";
        Matcher m = Pattern.compile("^(\\d{4})\\s*[年./-]\\s*(\\d{1,2})\\s*月?$").matcher(raw);
        if (m.find()) {
            int y = Integer.parseInt(m.group(1));
            int mo = Integer.parseInt(m.group(2));
            if (mo >= 1 && mo <= 12) {
                return String.format("%04d-%02d", y, mo);
            }
        }
        return raw;
    }

    private static String normalizeYearOnlyStr(String raw) {
        if (raw.isEmpty()) return "";
        Matcher m = Pattern.compile("^(\\d{4})\\s*年?$").matcher(raw);
        if (m.find()) {
            return m.group(1);
        }
        return raw;
    }

    private static String normalizeVacationDateStr(String raw) {
        if (raw.isEmpty()) return "";
        Matcher full = Pattern.compile("^(\\d{4})\\s*[年./-]\\s*(\\d{1,2})\\s*[月./-]\\s*(\\d{1,2})\\s*日?$").matcher(raw);
        if (full.find()) {
            int y = Integer.parseInt(full.group(1));
            int mo = Integer.parseInt(full.group(2));
            int da = Integer.parseInt(full.group(3));
            if (y >= 1900 && y <= 2100 && mo >= 1 && mo <= 12 && da >= 1 && da <= java.time.YearMonth.of(y, mo).lengthOfMonth()) {
                return String.format("%04d-%02d-%02d", y, mo, da);
            }
            return raw;
        }
        // 保留无年份 MM-DD，由 syncToProject 按目标模拟年份成对解析跨年寒假（如 12-25 ~ 02-20）
        Matcher md = Pattern.compile("^(\\d{1,2})\\s*[月./-]\\s*(\\d{1,2})\\s*日?$").matcher(raw);
        if (md.find()) {
            int mo = Integer.parseInt(md.group(1));
            int da = Integer.parseInt(md.group(2));
            if (mo >= 1 && mo <= 12 && da >= 1 && da <= 31) {
                return String.format("%02d-%02d", mo, da);
            }
        }
        return raw;
    }

    private static String normalizeMmDdStr(String raw) {
        if (raw.isEmpty()) return "";
        Matcher m = Pattern.compile("^(?:\\d{4}[年./-])?(\\d{1,2})\\s*[月./-]\\s*(\\d{1,2})\\s*日?$").matcher(raw);
        if (m.find()) {
            int mo = Integer.parseInt(m.group(1));
            int da = Integer.parseInt(m.group(2));
            if (mo >= 1 && mo <= 12 && da >= 1 && da <= 31) {
                return String.format("%02d-%02d", mo, da);
            }
        }
        return raw;
    }

    @SuppressWarnings("unchecked")
    private static void deepMergeMap(Map<String, Object> target, Map<String, Object> source) {
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            String key = entry.getKey();
            Object srcVal = entry.getValue();
            Object tgtVal = target.get(key);
            if (srcVal instanceof Map && tgtVal instanceof Map) {
                deepMergeMap((Map<String, Object>) tgtVal, (Map<String, Object>) srcVal);
            } else if (srcVal != null) {
                target.put(key, srcVal);
            }
        }
    }

    /**
     * 计算工程汇总指标、完备率及缺失项清单
     */
    public static Map<String, Object> computeCompletenessAndMetrics(
            String templateType,
            Map<String, Object> data,
            int attachmentCount) {
        String tpl = normalizeTemplateType(templateType);
        List<Map<String, Object>> rows = buildStandardRows(tpl, data, false);

        int totalItems = rows.size();
        int filledItems = 0;
        Map<String, int[]> secCounter = new LinkedHashMap<>();
        List<Map<String, Object>> missingItems = new ArrayList<>();

        for (Map<String, Object> r : rows) {
            String secKey = str(r.get("sectionKey"));
            String secName = str(r.get("section"));
            String itemLabel = str(r.get("itemLabel"));
            boolean filled = Boolean.TRUE.equals(r.get("filled"));
            int[] cnt = secCounter.computeIfAbsent(secKey, k -> new int[]{0, 0});
            cnt[1]++;
            if (filled) {
                filledItems++;
                cnt[0]++;
            } else {
                Map<String, Object> miss = new LinkedHashMap<>();
                miss.put("sectionKey", secKey);
                miss.put("section", secName);
                miss.put("itemLabel", itemLabel);
                miss.put("guideText", str(r.get("guideText")));
                missingItems.add(miss);
            }
        }

        int pct = totalItems > 0 ? (int) Math.round(filledItems * 100.0 / totalItems) : 0;

        Map<String, Object> sectionStats = new LinkedHashMap<>();
        for (Map.Entry<String, int[]> e : secCounter.entrySet()) {
            int[] cnt = e.getValue();
            Map<String, Object> st = new LinkedHashMap<>();
            st.put("filled", cnt[0]);
            st.put("total", cnt[1]);
            st.put("pct", cnt[1] > 0 ? (int) Math.round(cnt[0] * 100.0 / cnt[1]) : 0);
            sectionStats.put(e.getKey(), st);
        }

        // 计算工程核心 KPI
        Map<String, Object> general = asMap(data.get("general"));
        Map<String, Object> elec = asMap(data.get("electricity"));
        Map<String, Object> gas = asMap(data.get("gas"));
        Map<String, Object> water = asMap(data.get("water"));
        Map<String, Object> heating = asMap(data.get("heating"));
        Map<String, Object> lighting = asMap(data.get("lighting"));
        Map<String, Object> hvac = asMap(data.get("hvac"));

        Double buildingArea = toDouble(general.get("buildingAreaM2"));
        Double roofArea = toDouble(general.get("roofAreaM2"));
        Double heatingArea = toDouble(heating.get("heatingAreaM2"));
        Double adjustedHeatingArea = toDouble(heating.get("adjustedHeatingAreaM2"));
        if (adjustedHeatingArea == null) {
            adjustedHeatingArea = heatingArea;
        }

        // 变压器总容量与在用容量（支持 count * capacityKva）
        double totalTransformerKva = 0.0;
        double activeTransformerKva = 0.0;
        int transformerCount = 0;
        for (Map<String, Object> tr : asListOfMap(elec.get("transformers"))) {
            Double cap = toDouble(tr.get("capacityKva"));
            Integer rawCnt = toInt(tr.get("count"));
            int cnt = (rawCnt != null && rawCnt > 0) ? rawCnt : 1;
            if (cap != null && cap > 0) {
                double sub = cap * cnt;
                totalTransformerKva += sub;
                transformerCount += cnt;
                String st = str(tr.get("status"));
                if (!"停运".equals(st) && !"报废".equals(st)) {
                    activeTransformerKva += sub;
                }
            }
        }
        if (totalTransformerKva <= 0) {
            Double parsedKva = parseSumKvaFromText(str(elec.get("transformerText")));
            if (parsedKva != null) {
                totalTransformerKva = parsedKva;
                activeTransformerKva = parsedKva;
            }
        }

        // 费用汇总（优先取最近完整年度；当年若仅填部分月账单或标记 ytdMonths，单独核算为当年已产生 YTD）
        int currentYear = LocalDate.now().getYear();
        boolean hasGasFlag = !Boolean.FALSE.equals(gas.get("hasGas"));
        Double latestElecFee = extractLatestYearFee(elec, currentYear);
        Double latestElecKwh = extractLatestYearMetric(elec, "annualKwhs", "monthlyKwhs", currentYear);
        Double latestWaterFee = extractLatestYearFee(water, currentYear);
        Double latestGasFee = hasGasFlag ? extractLatestYearFee(gas, currentYear) : Double.valueOf(0.0);
        Double latestHeatingFee = extractLatestYearFee(heating, currentYear);

        Double ytdElecFee = extractYearValuePreferMonthly(elec, "annualFees", "monthlyFees", currentYear);
        Double ytdElecKwh = extractYearValuePreferMonthly(elec, "annualKwhs", "monthlyKwhs", currentYear);
        int ytdElecMonths = resolveYtdMonthCount(elec, currentYear);
        Double ytdWaterFee = extractYearValuePreferMonthly(water, "annualFees", "monthlyFees", currentYear);
        Double ytdGasFee = hasGasFlag ? extractYearValuePreferMonthly(gas, "annualFees", null, currentYear) : null;
        Double ytdHeatingFee = extractYearValuePreferMonthly(heating, "annualFees", null, currentYear);

        Double avgElecPriceYuanPerKwh = null;
        if (latestElecFee != null && latestElecFee > 0 && latestElecKwh != null && latestElecKwh > 0) {
            avgElecPriceYuanPerKwh = round4(latestElecFee / latestElecKwh);
        } else if (ytdElecFee != null && ytdElecFee > 0 && ytdElecKwh != null && ytdElecKwh > 0) {
            avgElecPriceYuanPerKwh = round4(ytdElecFee / ytdElecKwh);
        }

        double totalEnergyFee = 0.0;
        boolean hasAnyFee = false;
        if (latestElecFee != null) {
            totalEnergyFee += latestElecFee;
            hasAnyFee = true;
        }
        if (latestWaterFee != null) {
            totalEnergyFee += latestWaterFee;
            hasAnyFee = true;
        }
        if (hasGasFlag && latestGasFee != null) {
            totalEnergyFee += latestGasFee;
            hasAnyFee = true;
        }
        if (latestHeatingFee != null) {
            totalEnergyFee += latestHeatingFee;
            hasAnyFee = true;
        }

        double ytdTotalFee = 0.0;
        boolean hasYtdPositiveFee = false;
        for (Double f : Arrays.asList(ytdElecFee, ytdWaterFee, ytdGasFee, ytdHeatingFee)) {
            if (f != null && f > 0) {
                ytdTotalFee += f;
                hasYtdPositiveFee = true;
            }
        }
        Double ytdTotalEnergyFee = hasYtdPositiveFee ? round4(ytdTotalFee) : null;
        List<Map<String, Object>> pastThreeYearFees = computePastThreeYearEnergyFees(elec, water, gas, heating, currentYear);

        Double feePerM2Yuan = null;
        if (hasAnyFee && buildingArea != null && buildingArea > 0) {
            feePerM2Yuan = round2((totalEnergyFee * 10000.0) / buildingArea);
        }

        // 照明清查统计
        int oldLampCount = 0;
        double oldLampPowerKw = 0.0;
        for (Map<String, Object> l : asListOfMap(lighting.get("oldLamps"))) {
            Integer c = toInt(l.get("count"));
            Double p = toDouble(l.get("powerKw"));
            if (c != null && c > 0) {
                oldLampCount += c;
                if (p != null && p > 0) {
                    oldLampPowerKw += c * p;
                }
            }
        }

        // 空调统计
        int splitAcCount = 0;
        double splitAcPowerKw = 0.0;
        for (Map<String, Object> ac : asListOfMap(hvac.get("splitAcList"))) {
            Integer c = toInt(ac.get("count"));
            Double p = toDouble(ac.get("powerKw"));
            if (c != null && c > 0) {
                splitAcCount += c;
                if (p != null && p > 0) {
                    splitAcPowerKw += c * p;
                }
            }
        }
        if (splitAcCount == 0 && toInt(hvac.get("splitAcTotalCount")) != null) {
            splitAcCount = toInt(hvac.get("splitAcTotalCount"));
        }

        double chillerCoolingKw = 0.0;
        double chillerPowerKw = 0.0;
        for (Map<String, Object> ch : asListOfMap(hvac.get("centralChillers"))) {
            int cnt = toInt(ch.get("count")) != null ? Math.max(1, toInt(ch.get("count"))) : 1;
            Double cap = toDouble(ch.get("coolingCapKw"));
            Double p = toDouble(ch.get("powerKw"));
            if (cap != null) chillerCoolingKw += cnt * cap;
            if (p != null) chillerPowerKw += cnt * p;
        }

        // 分栋总面积与主管道总长度
        double buildingsAreaSum = 0.0;
        double totalPipeLengthM = 0.0;
        List<Map<String, Object>> buildings = asListOfMap(heating.get("buildings"));
        for (Map<String, Object> b : buildings) {
            Double ba = toDouble(b.get("areaM2"));
            Double pl = toDouble(b.get("pipeLengthM"));
            if (ba != null && ba > 0) buildingsAreaSum += ba;
            if (pl != null && pl > 0) totalPipeLengthM += pl;
        }

        Double basisArea = toDouble(heating.get("hpBasisAreaM2"));
        if (basisArea == null) basisArea = adjustedHeatingArea != null ? adjustedHeatingArea : buildingArea;
        String hpAdvice = str(heating.get("recommendedHpUnit"));
        if (hpAdvice.isEmpty() && basisArea != null && basisArea > 0) {
            hpAdvice = basisArea < 6000.0 ? "30匹" : "60匹";
        }

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("buildingAreaM2", buildingArea);
        metrics.put("roofAreaM2", roofArea);
        metrics.put("heatingAreaM2", heatingArea);
        metrics.put("adjustedHeatingAreaM2", adjustedHeatingArea);
        metrics.put("buildingsAreaSumM2", round2(buildingsAreaSum));
        metrics.put("buildingCount", buildings.size());
        metrics.put("totalPipeLengthM", round2(totalPipeLengthM));
        metrics.put("transformerCount", transformerCount);
        metrics.put("transformerTotalKva", totalTransformerKva > 0 ? round2(totalTransformerKva) : null);
        metrics.put("activeTransformerKva", activeTransformerKva > 0 ? round2(activeTransformerKva) : null);
        metrics.put("currentYear", currentYear);
        metrics.put("latestElecFeeWan", latestElecFee != null ? round4(latestElecFee) : null);
        metrics.put("latestElecKwhWan", latestElecKwh != null ? round2(latestElecKwh) : null);
        metrics.put("avgElecPriceYuanPerKwh", avgElecPriceYuanPerKwh);
        metrics.put("ytdElecFeeWan", ytdElecFee != null ? round4(ytdElecFee) : null);
        metrics.put("ytdElecKwhWan", ytdElecKwh != null ? round2(ytdElecKwh) : null);
        metrics.put("ytdElecMonths", ytdElecMonths > 0 ? ytdElecMonths : null);
        metrics.put("latestWaterFeeWan", latestWaterFee != null ? round4(latestWaterFee) : null);
        metrics.put("ytdWaterFeeWan", ytdWaterFee != null ? round4(ytdWaterFee) : null);
        metrics.put("latestGasFeeWan", latestGasFee != null ? round4(latestGasFee) : null);
        metrics.put("ytdGasFeeWan", ytdGasFee != null ? round4(ytdGasFee) : null);
        metrics.put("latestHeatingFeeWan", latestHeatingFee != null ? round4(latestHeatingFee) : null);
        metrics.put("ytdHeatingFeeWan", ytdHeatingFee != null ? round4(ytdHeatingFee) : null);
        metrics.put("totalEnergyFeeWan", hasAnyFee ? round4(totalEnergyFee) : null);
        metrics.put("ytdTotalEnergyFeeWan", ytdTotalEnergyFee);
        metrics.put("pastThreeYearFees", pastThreeYearFees);
        metrics.put("feePerM2Yuan", feePerM2Yuan);
        metrics.put("oldLampCount", oldLampCount);
        metrics.put("oldLampPowerKw", round2(oldLampPowerKw));
        metrics.put("splitAcCount", splitAcCount);
        metrics.put("splitAcPowerKw", round2(splitAcPowerKw));
        metrics.put("chillerCoolingKw", round2(chillerCoolingKw));
        metrics.put("chillerPowerKw", round2(chillerPowerKw));
        metrics.put("recommendedHpUnit", hpAdvice);
        metrics.put("attachmentCount", attachmentCount);
        metrics.put("annualTrend", buildAnnualFeeTrend(elec, water, gas, heating));

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("pct", pct);
        completeness.put("filledCount", filledItems);
        completeness.put("totalCount", totalItems);
        completeness.put("sectionStats", sectionStats);
        completeness.put("missingItems", missingItems);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("completeness", completeness);
        out.put("metrics", metrics);
        return out;
    }

    private static List<Map<String, Object>> buildAnnualFeeTrend(
            Map<String, Object> elec, Map<String, Object> water, Map<String, Object> gas, Map<String, Object> heating) {
        TreeSet<Integer> years = new TreeSet<>();
        collectYears(years, elec);
        collectYears(years, water);
        collectYears(years, gas);
        collectYears(years, heating);
        if (years.isEmpty()) {
            years.addAll(getDefaultBillYears());
        }

        boolean hasGas = !Boolean.FALSE.equals(gas.get("hasGas"));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Integer y : years) {
            String k = String.valueOf(y);
            Double e = extractYearValuePreferAnnual(elec, "annualFees", "monthlyFees", y);
            Double w = extractYearValuePreferAnnual(water, "annualFees", "monthlyFees", y);
            Double g = hasGas ? toDouble(asMap(gas.get("annualFees")).get(k)) : null;
            Double h = toDouble(asMap(heating.get("annualFees")).get(k));
            double eVal = (e != null && e > 0) ? e : 0.0;
            double wVal = (w != null && w > 0) ? w : 0.0;
            double gVal = (g != null && g > 0) ? g : 0.0;
            double hVal = (h != null && h > 0) ? h : 0.0;
            double total = round4(eVal + wVal + gVal + hVal);
            if (total <= 0) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("year", k);
            row.put("elecWan", round4(eVal));
            row.put("waterWan", round4(wVal));
            row.put("gasWan", round4(gVal));
            row.put("heatingWan", round4(hVal));
            row.put("totalWan", total);
            list.add(row);
        }
        return list;
    }

    private static void collectYears(Set<Integer> years, Map<String, Object> sec) {
        Object yObj = sec.get("billYears");
        if (yObj instanceof List) {
            for (Object o : (List<?>) yObj) {
                Integer y = toInt(o);
                if (y != null && y >= 2015 && y <= 2035) {
                    years.add(y);
                }
            }
        }
        for (String mapKey : Arrays.asList("annualFees", "annualKwhs", "annualVolumes", "annualTons", "monthlyFees", "monthlyKwhs", "monthlyTons")) {
            Map<String, Object> m = asMap(sec.get(mapKey));
            for (String k : m.keySet()) {
                Integer y = toInt(k);
                if (y != null && y >= 2015 && y <= 2035) {
                    years.add(y);
                }
            }
        }
    }

    private static Double extractLatestYearFee(Map<String, Object> sec, int currentYear) {
        return extractLatestYearMetric(sec, "annualFees", "monthlyFees", currentYear);
    }

    private static Double extractLatestYearMetric(Map<String, Object> sec, String annualKey, String monthlyKey, int currentYear) {
        TreeSet<Integer> yearSet = new TreeSet<>(Collections.reverseOrder());
        collectYears(yearSet, sec);
        for (Integer y : yearSet) {
            if (!isPartialCurrentYear(sec, y, currentYear)) {
                Double v = extractYearValuePreferAnnual(sec, annualKey, monthlyKey, y);
                if (v != null && v > 0) {
                    return v;
                }
            }
        }
        for (Integer y : yearSet) {
            Double v = extractYearValuePreferAnnual(sec, annualKey, monthlyKey, y);
            if (v != null && v > 0) {
                return v;
            }
        }
        for (Integer y : yearSet) {
            if (!isPartialCurrentYear(sec, y, currentYear)) {
                Double v = extractYearValuePreferAnnual(sec, annualKey, monthlyKey, y);
                if (v != null) {
                    return v;
                }
            }
        }
        for (Integer y : yearSet) {
            Double v = extractYearValuePreferAnnual(sec, annualKey, monthlyKey, y);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    private static Double extractYearValuePreferAnnual(Map<String, Object> sec, String annualKey, String monthlyKey, int year) {
        Double annual = toDouble(asMap(sec.get(annualKey)).get(String.valueOf(year)));
        if (annual != null && annual > 0) {
            return annual;
        }
        if (monthlyKey != null && countFilledMonths(sec, monthlyKey, year) > 0) {
            double monthlySum = sumMonthlyValues(sec, monthlyKey, year);
            if (monthlySum > 0) {
                return monthlySum;
            }
        }
        return annual;
    }

    private static Double extractYearValuePreferMonthly(Map<String, Object> sec, String annualKey, String monthlyKey, int year) {
        if (monthlyKey != null && countFilledMonths(sec, monthlyKey, year) > 0) {
            return sumMonthlyValues(sec, monthlyKey, year);
        }
        return toDouble(asMap(sec.get(annualKey)).get(String.valueOf(year)));
    }

    private static boolean isPartialCurrentYear(Map<String, Object> sec, int year, int currentYear) {
        if (year != currentYear) {
            return false;
        }
        Integer ytdM = toInt(asMap(sec.get("ytdMonths")).get(String.valueOf(year)));
        if (ytdM != null && ytdM >= 1 && ytdM <= 11) {
            return true;
        }
        int feeMonths = countFilledMonths(sec, "monthlyFees", year);
        if (feeMonths >= 1 && feeMonths <= 11) {
            return true;
        }
        int kwhMonths = countFilledMonths(sec, "monthlyKwhs", year);
        if (kwhMonths >= 1 && kwhMonths <= 11) {
            return true;
        }
        int tonMonths = countFilledMonths(sec, "monthlyTons", year);
        return tonMonths >= 1 && tonMonths <= 11;
    }

    private static int resolveYtdMonthCount(Map<String, Object> sec, int year) {
        int feeM = countFilledMonths(sec, "monthlyFees", year);
        int kwhM = countFilledMonths(sec, "monthlyKwhs", year);
        Integer manualM = toInt(asMap(sec.get("ytdMonths")).get(String.valueOf(year)));
        int best = Math.max(feeM, kwhM);
        if (manualM != null && manualM >= 1 && manualM <= 12) {
            best = Math.max(best, manualM);
        }
        return best;
    }

    private static int countFilledMonths(Map<String, Object> sec, String mapKey, int year) {
        Object obj = asMap(sec.get(mapKey)).get(String.valueOf(year));
        if (!(obj instanceof List)) {
            return 0;
        }
        int cnt = 0;
        List<?> arr = (List<?>) obj;
        for (int i = 0; i < Math.min(12, arr.size()); i++) {
            if (toDouble(arr.get(i)) != null) {
                cnt++;
            }
        }
        return cnt;
    }

    private static double sumMonthlyValues(Map<String, Object> sec, String mapKey, int year) {
        Object obj = asMap(sec.get(mapKey)).get(String.valueOf(year));
        if (!(obj instanceof List)) {
            return 0.0;
        }
        double sum = 0.0;
        List<?> arr = (List<?>) obj;
        for (int i = 0; i < Math.min(12, arr.size()); i++) {
            Double v = toDouble(arr.get(i));
            if (v != null) {
                sum += v;
            }
        }
        return round4(sum);
    }

    /**
     * 生成与官方调研收资表 1:1 对应的标准 4 列行列表（项目、调研内容、具体信息、填写说明）
     */
    public static List<Map<String, Object>> buildStandardRows(
            String templateType,
            Map<String, Object> rawData,
            boolean blankTemplate) {
        String tpl = normalizeTemplateType(templateType);
        Map<String, Object> data = blankTemplate ? createDefaultSurveyData(tpl, "") : mergeWithDefaults(tpl, rawData, "");
        Map<String, Object> general = asMap(data.get("general"));
        Map<String, Object> elec = asMap(data.get("electricity"));
        Map<String, Object> gas = asMap(data.get("gas"));
        Map<String, Object> water = asMap(data.get("water"));
        Map<String, Object> heating = asMap(data.get("heating"));
        Map<String, Object> hotWater = asMap(data.get("hotWater"));
        Map<String, Object> lighting = asMap(data.get("lighting"));
        Map<String, Object> hvac = asMap(data.get("hvac"));
        Map<String, Object> op = asMap(data.get("operation"));

        List<Map<String, Object>> rows = new ArrayList<>();

        // ---------------- 总体情况 ----------------
        String unitGuide = TPL_SCHOOL.equals(tpl) ? "学校完整名称（全称）" : (TPL_HOSPITAL.equals(tpl) ? "单位完整名称（全称）" : "单位名称（全称）");
        addRow(rows, "general", "总体情况", "单位名称", blankTemplate ? "" : str(general.get("unitName")), unitGuide);
        addRow(rows, "general", "总体情况", "联系人", blankTemplate ? "" : str(general.get("contactName")), "");
        addRow(rows, "general", "总体情况", "联系方式", blankTemplate ? "" : str(general.get("contactPhone")), "");
        if (TPL_GOV_AGENCY.equals(tpl)) {
            addRow(rows, "general", "总体情况", "投运时间", blankTemplate ? "" : str(general.get("commissionDate")), "");
            addRow(rows, "general", "总体情况", "房屋产权资料", blankTemplate ? "" : formatPropertyRights(general), "土地证、房产证等产权证明材料是否齐全");
            addRow(rows, "general", "总体情况", "建筑面积（m²）", blankTemplate ? "" : fmtNum(general.get("buildingAreaM2")), "");
            addRow(rows, "general", "总体情况", "楼层数", blankTemplate ? "" : str(general.get("floorCount")), "");
            addRow(rows, "general", "总体情况", "屋顶面积（m²）", blankTemplate ? "" : fmtNum(general.get("roofAreaM2")), "");
            addRow(rows, "general", "总体情况", "屋顶结构及防水情况", blankTemplate ? "" : formatRoofInfo(general), "屋顶结构包括平屋顶、坡屋顶、曲面屋顶。防水层材料及铺设时间。实地踏勘拍照记录。");
            addRow(rows, "general", "总体情况", "单位人数（人）", blankTemplate ? "" : fmtNum(general.get("agencyStaffCount")), "据实填写");
        } else {
            addRow(rows, "general", "总体情况", "建筑面积（m²）", blankTemplate ? "" : fmtNum(general.get("buildingAreaM2")), "");
            addRow(rows, "general", "总体情况", "投运时间", blankTemplate ? "" : str(general.get("commissionDate")), "");
            addRow(rows, "general", "总体情况", "房屋产权资料", blankTemplate ? "" : formatPropertyRights(general), "土地证、房产证等产权证明材料是否齐全");
            addRow(rows, "general", "总体情况", "楼层数", blankTemplate ? "" : str(general.get("floorCount")), "");
            addRow(rows, "general", "总体情况", "屋顶面积（m²）", blankTemplate ? "" : fmtNum(general.get("roofAreaM2")), "");
            addRow(rows, "general", "总体情况", "屋顶结构及防水情况", blankTemplate ? "" : formatRoofInfo(general), "屋顶结构包括平屋顶、坡屋顶、曲面屋顶。防水层材料及铺设时间。实地踏勘拍照记录。");
            if (TPL_SCHOOL.equals(tpl)) {
                addRow(rows, "general", "总体情况", "教职工人数（人）", blankTemplate ? "" : fmtNum(general.get("staffCount")), "");
                addRow(rows, "general", "总体情况", "在校学生人数（人）", blankTemplate ? "" : fmtNum(general.get("studentCount")), "");
                addRow(rows, "general", "总体情况", "住校生人数（人）", blankTemplate ? "" : fmtNum(general.get("boardingStudentCount")), "");
                addRow(rows, "general", "总体情况", "寒暑假时间", blankTemplate ? "寒假：XX月XX日-XX月XX日\n暑假：XX月XX日-XX月XX日" : formatVacationText(general), "寒假：XX月XX日-XX月XX日\n暑假：XX月XX日-XX月XX日");
            } else {
                addRow(rows, "general", "总体情况", "职工人数（人）", blankTemplate ? "" : fmtNum(general.get("hospitalStaffCount")), "");
                addRow(rows, "general", "总体情况", "床位数（人）", blankTemplate ? "" : fmtNum(general.get("bedCount")), "");
                addRow(rows, "general", "总体情况", "上年住院人数（人）", blankTemplate ? "" : fmtNum(general.get("lastYearInpatients")), "如无具体数据，可不填");
            }
        }

        // ---------------- 燃气（学校版位于电力之前，医院/机关在供暖后；这里按原表分别对齐顺序！） ----------------
        if (TPL_SCHOOL.equals(tpl)) {
            appendGasRows(rows, gas, tpl, blankTemplate);
        }

        // ---------------- 电力供应 ----------------
        addRow(rows, "electricity", "电力供应", "变压器台数及容量（kVA）", blankTemplate ? "" : formatTransformers(elec), "");
        addRow(rows, "electricity", "电力供应", "电压等级（kV）", blankTemplate ? "" : str(elec.get("voltageLevel")), "");
        String elecFeeLabel = TPL_HOSPITAL.equals(tpl) ? "近三年度电费（万元）" : "近三年度每年电费（万元/年）";
        addRow(rows, "electricity", "电力供应", elecFeeLabel, blankTemplate ? formatBlankYearTemplate(elec) : formatYearFees(elec), "近三年逐月电费账单，如无三年，提供上一完整年度逐月费用账单");
        addRow(rows, "electricity", "电力供应", "电价（元/kwh）及结算方式", blankTemplate ? "" : formatElecTariff(elec), "单一制固定电价/单一制分时电价/两部制分时电价");
        addRow(rows, "electricity", "电力供应", "上一完整年度8760h逐时负荷曲线", blankTemplate ? "" : format8760Status(elec), "业主配合调取");
        addRow(rows, "electricity", "电力供应", "电户号", blankTemplate ? "" : str(elec.get("accountNo")), "");

        // ---------------- 用水 ----------------
        addRow(rows, "water", "用水", "供水单位", blankTemplate ? "" : str(water.get("supplier")), "");
        addRow(rows, "water", "用水", "供水单价（元/t)", blankTemplate ? "" : fmtNum(water.get("unitPrice")), "");
        String waterFeeLabel = TPL_HOSPITAL.equals(tpl) ? "近三年度水费（万元）" : "近三年度每年水费（万元/年）";
        addRow(rows, "water", "用水", waterFeeLabel, blankTemplate ? formatBlankYearTemplate(water) : formatYearFees(water), "近三年逐月水费账单，如无三年，提供上一完整年度逐月费用账单");
        addRow(rows, "water", "用水", "绿化用水情况", blankTemplate ? "" : formatGreeningWater(water), "绿化用水是否使用生活用水、是否有单独计量");
        addRow(rows, "water", "用水", "主要用水方向", blankTemplate ? "" : formatMainWaterUsage(water), "净化后饮用、卫生间、洗浴");
        addRow(rows, "water", "用水", "水龙头形式及数量", blankTemplate ? "" : formatFaucets(water), "现场拍照计数");
        if (TPL_SCHOOL.equals(tpl)) {
            addRow(rows, "water", "用水", "中水利用情况", blankTemplate ? "" : str(water.get("reclaimedWaterDesc")), "");
        }

        // ---------------- 供暖 ----------------
        addRow(rows, "heating", "供暖", "供暖方式", blankTemplate ? "" : str(heating.get("heatingMode")), "市政集中供暖、自备燃煤锅炉、自备燃气锅炉");
        String heatPriceLabel = TPL_SCHOOL.equals(tpl) ? "集中供暖单价（元/㎡/供暖季）" : "供暖单价（元/m²/供暖季）";
        String heatPriceGuide = TPL_GOV_AGENCY.equals(tpl) ? "如用燃气、燃煤，分别记录能源单价" : "";
        addRow(rows, "heating", "供暖", heatPriceLabel, blankTemplate ? "" : formatHeatingPrice(heating), heatPriceGuide);
        addRow(rows, "heating", "供暖", "供暖面积（m²）", blankTemplate ? "" : formatHeatingArea(heating), "市政按收费面积、自供按实测；层高超3米的建筑按“层高超3米建筑面积”行相应增加");
        addRow(rows, "heating", "供暖", "近三年度每年供暖费（万元/年）", blankTemplate ? formatBlankYearTemplate(heating) : formatYearFees(heating), "近三年供暖费账单，如无三年，提供上一完整年度费用即可");
        addRow(rows, "heating", "供暖", "供暖时间", blankTemplate ? "" : formatHeatingPeriod(heating), "XX月XX日-次年XX月XX日");
        addRow(rows, "heating", "供暖", "末端散热形式", blankTemplate ? "" : joinList(heating.get("terminalTypes")), TPL_HOSPITAL.equals(tpl) ? "暖气片、地暖、风机盘管" : "暖气片、地暖");
        addRow(rows, "heating", "供暖", "墙体保温", blankTemplate ? "" : formatWallInsulation(heating), "现场拍照；注明有无外墙保温、保温做法（EPS/XPS/岩棉）与施工年份");
        addRow(rows, "heating", "供暖", "门窗形式", blankTemplate ? "" : str(heating.get("windowDoorType")), "现场拍照");
        addRow(rows, "heating", "供暖", "门窗密封", blankTemplate ? "" : formatWindowSeal(heating), "现场拍照");
        addRow(rows, "heating", "供暖", "分栋建筑清单（功能/面积/层数/层高/朝向）",
                blankTemplate ? formatBuildingsTemplatePlaceholder(tpl) : formatBuildingsList(heating),
                "★每栋一行：功能｜建筑面积㎡｜层数｜层高m｜朝向｜建成年代；不同功能区用能特点不同，须分别填写、分别做模拟；附外观照片");
        addRow(rows, "heating", "供暖", "建成年代及节能设计标准",
                blankTemplate ? formatBuildingStandardsTemplatePlaceholder(tpl) : formatBuildingStandards(heating),
                "各栋建成年代及执行的建筑节能设计标准（如2006年节能50%、2023年节能65%）；查竣工资料或问后勤，决定围护U值取值");
        addRow(rows, "heating", "供暖", "暖气片更换情况",
                blankTemplate ? formatRadiatorTemplatePlaceholder(tpl) : formatRadiators(heating),
                "各栋是否更换过暖气片、更换年份与形式（铸铁/钢制/铜铝）；未更换注明原片型与锈蚀情况；现场拍照");
        addRow(rows, "heating", "供暖", "供暖作息时间（每日）",
                blankTemplate ? formatScheduleTemplatePlaceholder(tpl) : formatDailySchedule(tpl, heating),
                "每日供暖/使用时段（不是供暖季起止）；用于分时控制与节能量核算");
        addRow(rows, "heating", "供暖", "室内温度要求（℃）",
                blankTemplate ? formatTempTemplatePlaceholder(tpl) : formatTempRequirements(tpl, heating),
                "各功能区验收温度要求；业主口述即可，注明是否有硬性验收线");
        addRow(rows, "heating", "供暖", "层高超3米建筑面积（㎡）",
                blankTemplate ? "超高部分面积　㎡；层高　m" : formatHighCeiling(heating),
                "层高超3米的建筑，供暖面积要在建筑面积基础上相应增加；填超高部分面积与层高，供暖面积按体积折算");
        addRow(rows, "heating", "供暖", "热泵拟安装位置",
                blankTemplate ? "位置：　　　；可用面积　㎡；最近栋距离　m" : formatHpSite(heating),
                TPL_HOSPITAL.equals(tpl)
                        ? "拟建热泵站位置（屋顶/地面/庭院/锅炉房原址）、可用面积、与各楼距离；★须避开门诊/病房噪声敏感侧，现场拍照"
                        : "拟建热泵站位置（屋顶/地面/庭院/锅炉房原址）、可用面积、与各栋距离；★直接决定电缆与主管长度，现场拍照并画示意");
        addRow(rows, "heating", "供暖", "配电柜至热泵电缆长度（m）",
                blankTemplate ? "　　m（路径：　　　）" : formatCable(heating),
                "从低压配电柜（或拟新增配电柜）到热泵机组的电缆路径长度，含桥架/穿管走向；现场步测即可，注明是否需新敷桥架");
        addRow(rows, "heating", "供暖", "热泵站至各栋主管道长度（m）",
                blankTemplate ? formatPipeTemplatePlaceholder(tpl) : formatPipeLengths(heating),
                "热泵站出口至各栋热力入口的主管道路径长度（双管按单程计）；注明地上/直埋、是否破路");
        addRow(rows, "heating", "供暖", "拟选主机匹数",
                blankTemplate ? "□30匹　□60匹（依据：　㎡）" : formatHpUnitSelection(heating),
                "建筑面积低于6000㎡建议选30匹（提高灵活性），其他按60匹选择；按分栋面积初判，最终以热负荷复核");

        // ---------------- 医院/机关 燃气在供暖之后 ----------------
        if (!TPL_SCHOOL.equals(tpl)) {
            appendGasRows(rows, gas, tpl, blankTemplate);
        }

        // ---------------- 热水（学校 & 医院必含；机关若启用也输出） ----------------
        if (!TPL_GOV_AGENCY.equals(tpl) || Boolean.TRUE.equals(hotWater.get("enabled"))) {
            addRow(rows, "hotWater", "热水", "是否供应生活热水", blankTemplate ? "" : (Boolean.TRUE.equals(hotWater.get("enabled")) ? "是" : "否"), "如无，以下不填");
            if (TPL_HOSPITAL.equals(tpl)) {
                addRow(rows, "hotWater", "热水", "供应方式", blankTemplate ? "" : joinList(hotWater.get("supplyModes")), "电锅炉、燃煤锅炉、天然气锅炉");
                addRow(rows, "hotWater", "热水", "年供应吨数", blankTemplate ? "" : fmtNum(hotWater.get("annualTons")), "");
            } else {
                addRow(rows, "hotWater", "热水", "年供应吨数", blankTemplate ? "" : fmtNum(hotWater.get("annualTons")), "");
                addRow(rows, "hotWater", "热水", "供应方式", blankTemplate ? "" : joinList(hotWater.get("supplyModes")), "电锅炉、燃煤锅炉、天然气锅炉");
            }
            addRow(rows, "hotWater", "热水", "热水锅炉/空气源热泵/太阳能热水器台数及型号", blankTemplate ? "" : formatHotWaterEquip(hotWater), "铭牌照片");
        }

        // ---------------- 照明 ----------------
        addRow(rows, "lighting", "照明", "节能灯具更换", blankTemplate ? "" : str(lighting.get("ledRetrofitDesc")), "节能灯具更换时间及覆盖范围，定性描述即可");
        addRow(rows, "lighting", "照明", "现有老旧灯管", blankTemplate ? "" : formatOldLamps(lighting), "现场逐个排查记录功率及个数，现场调研");
        addRow(rows, "lighting", "照明", "每日开灯时长（h）", blankTemplate ? "" : formatLightingHours(lighting), "现场询问负责人后确定，填写单位根据实际情况填写");
        addRow(rows, "lighting", "照明", "是否有地下停车场", blankTemplate ? "" : (Boolean.TRUE.equals(lighting.get("hasUndergroundParking")) ? "是" : "否"), "如无，以下不填");
        addRow(rows, "lighting", "照明", "地下停车场照明情况", blankTemplate ? "" : formatParkingLighting(lighting), "是否有感应控制亮度调节");
        addRow(rows, "lighting", "照明", "停车场灯管数量及功率", blankTemplate ? "" : formatParkingLamps(lighting), "单灯功率、灯个数");

        // ---------------- 空调 ----------------
        addRow(rows, "hvac", "空调", "空调形式", blankTemplate ? "" : joinList(hvac.get("hvacTypes")), "分体空调、中央空调、净化空调");
        addRow(rows, "hvac", "空调", "分体空调台数", blankTemplate ? "" : fmtNum(hvac.get("splitAcTotalCount")), "现场计数");
        addRow(rows, "hvac", "空调", "空调功率及台数", blankTemplate ? "" : formatSplitAcList(hvac), "分体空调分别统计");
        addRow(rows, "hvac", "空调", "空调运行情况", blankTemplate ? "" : str(hvac.get("operationDesc")), "现场询问运维人员空调开机、关机情况");
        addRow(rows, "hvac", "空调", "中央空调—冷热源主机（冷水机组/热泵机组）",
                blankTemplate ? "台数　　台；型号　　　　；\n制冷量　　kW；功率　　kW/台；品牌　　" : formatChillers(hvac),
                "逐台填写并拍铭牌照片；注明使用年限");
        addRow(rows, "hvac", "空调", "中央空调—冷却塔",
                blankTemplate ? "台数　　台；型号　　　　；\n水量　　t/h" : formatTowers(hvac),
                "逐台填写并拍铭牌照片");
        addRow(rows, "hvac", "空调", "中央空调—冷冻/冷却水泵",
                blankTemplate ? "台数　　台；功率　　kW/台；\n□有变频　□无变频" : formatPumps(hvac),
                "拍铭牌照片；注明水泵有无变频器");
        addRow(rows, "hvac", "空调", "中央空调—末端设备（风机盘管/空调箱/新风机组）",
                blankTemplate ? "风机盘管　　台；空调箱　　台；\n新风机组　　台" : formatTerminals(hvac),
                "按类型现场计数；空调箱/新风机组拍铭牌照片");
        addRow(rows, "hvac", "空调", "中央空调—多联机（VRF）",
                blankTemplate ? "室外机　　台；室内机　　台；\n品牌　　　　" : formatVrf(hvac),
                "如无填“无”");
        addRow(rows, "hvac", "空调", "中央空调—群控系统",
                blankTemplate ? "□有（品牌　　　　）　□无" : formatGroupControl(hvac),
                "有群控的拍操作界面照片");
        addRow(rows, "hvac", "空调", "中央空调—服务范围及运行月份",
                blankTemplate ? "服务楼宇　　　　；\n每年　　月至　　月运行" : formatServiceScope(hvac),
                "现场询问运维人员");
        if (TPL_HOSPITAL.equals(tpl)) {
            addRow(rows, "hvac", "空调", "中央空调—净化空调机组（手术/ICU）",
                    blankTemplate ? "台数　　台；级别（百/千/万级）　　；\n□带排风　□不带排风" : formatPurificationUnits(hvac),
                    "逐台填写并拍铭牌照片；注明过滤器级别");
        }

        // ---------------- 运维 ----------------
        addRow(rows, "operation", "运维", "物业服务公司", blankTemplate ? "" : str(op.get("propertyCompany")), "如无不填");
        addRow(rows, "operation", "运维", "物业费（万元）", blankTemplate ? "" : fmtNum(op.get("propertyFeeWan")), "可提供物业合同");
        addRow(rows, "operation", "运维", "自主运维情况", blankTemplate ? "" : formatSelfMaint(op), "是否配置全职运维人员及人数，年费用，服务范围");
        addRow(rows, "operation", "运维", "外委情况", blankTemplate ? "" : formatOutsource(op), "水电气维修服务是否临时外委，服务范围，并预估全年费用");
        addRow(rows, "operation", "运维", "备品备件", blankTemplate ? "" : formatSpareParts(op), "备品备件价格分界线及供应方");

        return rows;
    }

    private static void appendGasRows(List<Map<String, Object>> rows, Map<String, Object> gas, String tpl, boolean blankTemplate) {
        if (TPL_SCHOOL.equals(tpl)) {
            addRow(rows, "gas", "燃气", "近三年度每年燃气费（万元/年）", blankTemplate ? formatBlankYearTemplate(gas) : formatGasYearFees(gas), "");
            addRow(rows, "gas", "燃气", "燃气单价（元/m³）", blankTemplate ? "供暖季：\n非供暖季：" : formatSchoolGasPrice(gas), "");
        } else {
            addRow(rows, "gas", "燃气", "燃气单价（元/m³）", blankTemplate ? "" : formatSimpleGasPrice(gas), "");
            String feeLabel = TPL_GOV_AGENCY.equals(tpl) ? "近三年燃气每年费用（万元）" : "近三年度每年燃气费（万元/年）";
            addRow(rows, "gas", "燃气", feeLabel, blankTemplate ? formatBlankYearTemplate(gas) : formatGasYearFees(gas), "");
            addRow(rows, "gas", "燃气", "收费形式", blankTemplate ? "" : str(gas.get("pricingMode")), "单一制固定气价、阶梯气价");
        }
    }

    private static void addRow(List<Map<String, Object>> rows, String sectionKey, String section, String itemLabel, String valueText, String guideText) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("sectionKey", sectionKey);
        row.put("section", section);
        row.put("itemLabel", itemLabel);
        String val = valueText != null ? valueText.trim() : "";
        row.put("valueText", val);
        row.put("guideText", guideText != null ? guideText : "");
        row.put("filled", !val.isEmpty() && !isPlaceholderOnly(val));
        rows.add(row);
    }

    private static boolean isPlaceholderOnly(String val) {
        String s = val.replaceAll("[\\s　：:—\\-□/（）()m㎡℃台个年%]", "");
        return s.isEmpty();
    }

    // ==================== 格式化输出辅助方法 ====================

    private static String formatPropertyRights(Map<String, Object> g) {
        String st = str(g.get("propertyRightsStatus"));
        String desc = str(g.get("propertyRightsDesc"));
        return joinNonEmpty("；", st, desc);
    }

    private static String formatRoofInfo(Map<String, Object> g) {
        String struct = joinList(g.get("roofStructures"));
        String mat = str(g.get("roofWaterproofMaterial"));
        String date = str(g.get("roofWaterproofDate"));
        String desc = str(g.get("roofDesc"));
        List<String> parts = new ArrayList<>();
        if (!struct.isEmpty()) parts.add("屋顶结构：" + struct);
        if (!mat.isEmpty()) parts.add("防水材料：" + mat);
        if (!date.isEmpty()) parts.add("铺设时间：" + date);
        if (!desc.isEmpty()) parts.add(desc);
        return String.join("；", parts);
    }

    private static String formatVacationText(Map<String, Object> g) {
        String ws = str(g.get("winterVacationStart"));
        String we = str(g.get("winterVacationEnd"));
        String ss = str(g.get("summerVacationStart"));
        String se = str(g.get("summerVacationEnd"));
        String rem = str(g.get("vacationRemark"));
        List<String> lines = new ArrayList<>();
        if (!ws.isEmpty() || !we.isEmpty()) lines.add("寒假：" + ws + " ~ " + we);
        if (!ss.isEmpty() || !se.isEmpty()) lines.add("暑假：" + ss + " ~ " + se);
        if (!rem.isEmpty()) lines.add(rem);
        return String.join("\n", lines);
    }

    private static String formatTransformers(Map<String, Object> elec) {
        List<Map<String, Object>> list = asListOfMap(elec.get("transformers"));
        List<String> parts = new ArrayList<>();
        double total = 0;
        int totalCount = 0;
        for (Map<String, Object> t : list) {
            String name = str(t.get("name"));
            String type = str(t.get("transformerType"));
            Double cap = toDouble(t.get("capacityKva"));
            Integer rawCnt = toInt(t.get("count"));
            int cnt = (rawCnt != null && rawCnt > 0) ? rawCnt : 1;
            String model = str(t.get("model"));
            String status = str(t.get("status"));
            if (cap != null && cap > 0) {
                total += cap * cnt;
                totalCount += cnt;
                StringBuilder item = new StringBuilder();
                item.append(name.isEmpty() ? "变压器" : name);
                if (!type.isEmpty()) item.append("(").append(type).append(")");
                item.append(" ");
                if (cnt > 1) item.append(cnt).append("台×");
                item.append(fmtNum(cap)).append("kVA");
                String meta = joinNonEmpty(", ", model, status);
                if (!meta.isEmpty()) item.append("[").append(meta).append("]");
                parts.add(item.toString());
            }
        }
        String text = str(elec.get("transformerText"));
        if (!parts.isEmpty()) {
            return totalCount + "台合计 " + fmtNum(total) + " kVA [" + String.join("；", parts) + "]" + (text.isEmpty() ? "" : "；" + text);
        }
        return text;
    }

    private static String formatBlankYearTemplate(Map<String, Object> sec) {
        List<Integer> yrs = getBillYears(sec);
        List<String> lines = new ArrayList<>();
        for (Integer y : yrs) {
            lines.add(y + "：");
        }
        return String.join("\n", lines);
    }

    private static String formatYearFees(Map<String, Object> sec) {
        int currentYear = LocalDate.now().getYear();
        List<Integer> yrs = getBillYears(sec);
        Map<String, Object> fees = asMap(sec.get("annualFees"));
        Map<String, Object> kwhs = asMap(sec.get("annualKwhs"));
        Map<String, Object> tons = asMap(sec.get("annualTons"));
        List<String> lines = new ArrayList<>();
        boolean any = false;
        for (Integer y : yrs) {
            String k = String.valueOf(y);
            Double f = toDouble(fees.get(k));
            Double q = toDouble(kwhs.get(k));
            Double t = toDouble(tons.get(k));
            if (f != null || q != null || t != null) {
                any = true;
                StringBuilder sb = new StringBuilder(k).append("：");
                if (f != null) sb.append(fmtNum(f)).append(" 万元");
                if (q != null) sb.append("（").append(fmtNum(q)).append(" 万kWh）");
                if (t != null) sb.append("（").append(fmtNum(t)).append(" 万t）");
                if (isPartialCurrentYear(sec, y, currentYear)) {
                    int mCnt = Math.max(countFilledMonths(sec, "monthlyFees", y),
                            Math.max(countFilledMonths(sec, "monthlyKwhs", y),
                                    toInt(asMap(sec.get("ytdMonths")).get(k)) != null ? toInt(asMap(sec.get("ytdMonths")).get(k)) : 0));
                    if (mCnt > 0) {
                        sb.append(" [截至").append(mCnt).append("月已产生]");
                    }
                }
                lines.add(sb.toString());
            }
        }
        return any ? String.join("\n", lines) : "";
    }

    private static String formatGasYearFees(Map<String, Object> gas) {
        if (Boolean.FALSE.equals(gas.get("hasGas"))) {
            return "无燃气";
        }
        List<Integer> yrs = getBillYears(gas);
        Map<String, Object> fees = asMap(gas.get("annualFees"));
        Map<String, Object> vols = asMap(gas.get("annualVolumes"));
        List<String> lines = new ArrayList<>();
        boolean any = false;
        for (Integer y : yrs) {
            String k = String.valueOf(y);
            Double f = toDouble(fees.get(k));
            Double v = toDouble(vols.get(k));
            if (f != null || v != null) {
                any = true;
                StringBuilder sb = new StringBuilder(k).append("：");
                if (f != null) sb.append(fmtNum(f)).append(" 万元");
                if (v != null) sb.append("（").append(fmtNum(v)).append(" 万m³）");
                lines.add(sb.toString());
            }
        }
        return any ? String.join("\n", lines) : "";
    }

    private static String formatSchoolGasPrice(Map<String, Object> gas) {
        if (Boolean.FALSE.equals(gas.get("hasGas"))) return "无燃气";
        Double hp = toDouble(gas.get("heatingSeasonPrice"));
        Double nhp = toDouble(gas.get("nonHeatingSeasonPrice"));
        if (hp == null && nhp == null) {
            Double u = toDouble(gas.get("unitPrice"));
            return u != null ? fmtNum(u) + " 元/m³" : "";
        }
        List<String> lines = new ArrayList<>();
        if (hp != null) lines.add("供暖季：" + fmtNum(hp) + " 元/m³");
        if (nhp != null) lines.add("非供暖季：" + fmtNum(nhp) + " 元/m³");
        return String.join("\n", lines);
    }

    private static String formatSimpleGasPrice(Map<String, Object> gas) {
        if (Boolean.FALSE.equals(gas.get("hasGas"))) return "无燃气";
        Double u = toDouble(gas.get("unitPrice"));
        if (u != null) return fmtNum(u) + " 元/m³";
        return formatSchoolGasPrice(gas);
    }

    private static String formatElecTariff(Map<String, Object> elec) {
        List<String> parts = new ArrayList<>();
        String mode = str(elec.get("tariffSettlementMode"));
        if (!mode.isEmpty()) parts.add(mode);
        Double fixed = toDouble(elec.get("fixedPrice"));
        if (fixed != null) parts.add("固定 " + fmtNum(fixed) + "元/kWh");
        Double tip = toDouble(elec.get("tipPrice"));
        Double peak = toDouble(elec.get("peakPrice"));
        Double flat = toDouble(elec.get("flatPrice"));
        Double valley = toDouble(elec.get("valleyPrice"));
        Double deepValley = toDouble(elec.get("deepValleyPrice"));
        if (tip != null || peak != null || flat != null || valley != null || deepValley != null) {
            StringBuilder pb = new StringBuilder();
            if (tip != null) pb.append("尖").append(fmtNum(tip)).append("/");
            pb.append("峰").append(fmtNum(peak))
              .append("/平").append(fmtNum(flat))
              .append("/谷").append(fmtNum(valley));
            if (deepValley != null) pb.append("/深谷").append(fmtNum(deepValley));
            parts.add(pb.toString());
        }
        String demandMode = str(elec.get("basicDemandMode"));
        Double demandPrice = toDouble(elec.get("basicDemandPrice"));
        if (!demandMode.isEmpty() || demandPrice != null) {
            parts.add(joinNonEmpty(" ", demandMode, demandPrice != null ? fmtNum(demandPrice) + "元/月" : ""));
        }
        String demand = str(elec.get("basicDemandRemark"));
        if (!demand.isEmpty()) parts.add(demand);
        String summary = str(elec.get("priceSummaryText"));
        if (!summary.isEmpty()) parts.add(summary);
        return String.join("；", parts);
    }

    private static String format8760Status(Map<String, Object> elec) {
        String st = str(elec.get("load8760Status"));
        String rem = str(elec.get("load8760Remark"));
        if (("待调取".equals(st) || st.isEmpty()) && rem.isEmpty()) {
            return "";
        }
        return joinNonEmpty("；", st, rem);
    }

    private static String formatGreeningWater(Map<String, Object> w) {
        List<String> parts = new ArrayList<>();
        String dom = str(w.get("greeningUseDomestic"));
        String sep = str(w.get("greeningSeparateMeter"));
        String desc = str(w.get("greeningDesc"));
        if (!dom.isEmpty()) parts.add("使用生活用水：" + dom);
        if (!sep.isEmpty()) parts.add("单独计量：" + sep);
        if (!desc.isEmpty()) parts.add(desc);
        return String.join("；", parts);
    }

    private static String formatMainWaterUsage(Map<String, Object> w) {
        return joinNonEmpty("；", joinList(w.get("mainUsages")), str(w.get("mainUsagesRemark")));
    }

    private static String formatFaucets(Map<String, Object> w) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> f : asListOfMap(w.get("faucets"))) {
            String area = str(f.get("area"));
            String type = str(f.get("type"));
            Integer cnt = toInt(f.get("count"));
            if (!area.isEmpty() || !type.isEmpty() || cnt != null) {
                parts.add(joinNonEmpty("-", area, type) + (cnt != null ? " " + cnt + "个" : ""));
            }
        }
        String sum = str(w.get("faucetSummaryText"));
        return joinNonEmpty("；", String.join("，", parts), sum);
    }

    private static String formatHeatingPrice(Map<String, Object> h) {
        Double p = toDouble(h.get("unitPrice"));
        String rem = str(h.get("priceRemark"));
        if (p != null && !rem.isEmpty()) return fmtNum(p) + " 元/㎡/供暖季；" + rem;
        if (p != null) return fmtNum(p) + " 元/㎡/供暖季";
        return rem;
    }

    private static String formatHeatingArea(Map<String, Object> h) {
        Double area = toDouble(h.get("heatingAreaM2"));
        Double adj = toDouble(h.get("adjustedHeatingAreaM2"));
        if (area == null && adj == null) return "";
        if (adj != null && area != null && Math.abs(adj - area) > 0.01) {
            return fmtNum(area) + " ㎡（含超高折算后 " + fmtNum(adj) + " ㎡）";
        }
        return fmtNum(area != null ? area : adj) + " ㎡";
    }

    private static String formatHeatingPeriod(Map<String, Object> h) {
        String text = str(h.get("heatingPeriodText"));
        if (!text.isEmpty()) return text;
        String s = str(h.get("heatingStartMmDd"));
        String e = str(h.get("heatingEndMmDd"));
        if (s.isEmpty() && e.isEmpty()) return "";
        return s + " 至 次年 " + e;
    }

    private static String formatWallInsulation(Map<String, Object> h) {
        List<String> parts = new ArrayList<>();
        String has = str(h.get("wallInsulationHas"));
        String type = str(h.get("wallInsulationType"));
        String yr = str(h.get("wallInsulationYear"));
        String desc = str(h.get("wallInsulationDesc"));
        if (!has.isEmpty()) parts.add("外墙保温：" + has);
        if (!type.isEmpty()) parts.add("做法：" + type);
        if (!yr.isEmpty()) parts.add("施工年份：" + yr);
        if (!desc.isEmpty()) parts.add(desc);
        return String.join("；", parts);
    }

    private static String formatWindowSeal(Map<String, Object> h) {
        return joinNonEmpty("；", str(h.get("windowDoorSeal")), str(h.get("windowDoorSealDesc")));
    }

    private static String formatBuildingsTemplatePlaceholder(String tpl) {
        List<Map<String, Object>> def = createDefaultBuildings(tpl);
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < def.size(); i++) {
            lines.add("①②③④⑤".charAt(i) + str(def.get(i).get("name")) + "：");
        }
        return String.join("\n", lines);
    }

    private static String formatBuildingsList(Map<String, Object> h) {
        List<Map<String, Object>> list = asListOfMap(h.get("buildings"));
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> b : list) {
            String name = str(b.get("name"));
            Double area = toDouble(b.get("areaM2"));
            Integer floors = toInt(b.get("floors"));
            Double fh = toDouble(b.get("floorHeightM"));
            String ori = str(b.get("orientation"));
            Integer yr = toInt(b.get("buildYear"));
            if (area != null || floors != null || fh != null || !ori.isEmpty() || yr != null) {
                lines.add(String.format("%s | %s㎡ | %s层 | 层高%sm | %s | %s年",
                        name.isEmpty() ? "建筑" : name,
                        area != null ? fmtNum(area) : "-",
                        floors != null ? floors : "-",
                        fh != null ? fmtNum(fh) : "-",
                        ori.isEmpty() ? "-" : ori,
                        yr != null ? yr : "-"));
            }
        }
        return String.join("\n", lines);
    }

    private static String formatBuildingStandardsTemplatePlaceholder(String tpl) {
        List<Map<String, Object>> def = createDefaultBuildings(tpl);
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> b : def) {
            lines.add(str(b.get("name")) + "：　　年（节能　％）");
        }
        return String.join("\n", lines);
    }

    private static String formatBuildingStandards(Map<String, Object> h) {
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> b : asListOfMap(h.get("buildings"))) {
            Integer yr = toInt(b.get("buildYear"));
            Double pct = toDouble(b.get("energyStandardPct"));
            if (yr != null || pct != null) {
                lines.add(str(b.get("name")) + "：" + (yr != null ? yr + "年" : "-") + "（节能 " + (pct != null ? fmtNum(pct) : "-") + "%）");
            }
        }
        return String.join("\n", lines);
    }

    private static String formatRadiatorTemplatePlaceholder(String tpl) {
        List<Map<String, Object>> def = createDefaultBuildings(tpl);
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> b : def) {
            lines.add(str(b.get("name")) + "：□未换 □已换（　年，形式　）");
        }
        return String.join("\n", lines);
    }

    private static String formatRadiators(Map<String, Object> h) {
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> b : asListOfMap(h.get("buildings"))) {
            String rep = str(b.get("radiatorReplaced"));
            Integer yr = toInt(b.get("radiatorReplaceYear"));
            String type = str(b.get("radiatorType"));
            String corr = str(b.get("radiatorCorrosionDesc"));
            if (!rep.isEmpty() || yr != null || !type.isEmpty() || !corr.isEmpty()) {
                lines.add(str(b.get("name")) + "：" + joinNonEmpty("，", rep, yr != null ? yr + "年" : "", type, corr));
            }
        }
        return String.join("\n", lines);
    }

    private static String formatScheduleTemplatePlaceholder(String tpl) {
        if (TPL_HOSPITAL.equals(tpl)) return "门诊　　—　　　；病房24h；行政　　—　　";
        if (TPL_SCHOOL.equals(tpl)) return "工作日　　—　　　；周末　　—　　；假期　　—　　";
        return "工作日　　—　　　；周末　　—　　";
    }

    private static String formatDailySchedule(String tpl, Map<String, Object> h) {
        Map<String, Object> ds = asMap(h.get("dailySchedule"));
        List<String> parts = new ArrayList<>();
        if (TPL_HOSPITAL.equals(tpl)) {
            if (!str(ds.get("hospitalOutpatient")).isEmpty()) parts.add("门诊 " + str(ds.get("hospitalOutpatient")));
            if (!str(ds.get("hospitalWard")).isEmpty()) parts.add("病房 " + str(ds.get("hospitalWard")));
            if (!str(ds.get("hospitalAdmin")).isEmpty()) parts.add("行政 " + str(ds.get("hospitalAdmin")));
            if (!str(ds.get("nightWeekendReduceDesc")).isEmpty()) parts.add(str(ds.get("nightWeekendReduceDesc")));
        } else {
            if (!str(ds.get("workday")).isEmpty()) parts.add("工作日 " + str(ds.get("workday")));
            if (!str(ds.get("weekend")).isEmpty()) parts.add("周末 " + str(ds.get("weekend")));
            if (TPL_SCHOOL.equals(tpl) && !str(ds.get("holiday")).isEmpty()) parts.add("假期 " + str(ds.get("holiday")));
        }
        return String.join("；", parts);
    }

    private static String formatTempTemplatePlaceholder(String tpl) {
        if (TPL_HOSPITAL.equals(tpl)) return "病房　℃；门诊　℃；医技　℃；手术/ICU　℃";
        if (TPL_SCHOOL.equals(tpl)) return "教学楼　℃；体育馆　℃；宿舍　℃；其他　℃";
        return "办公室　℃；会议室　℃；值班室　℃";
    }

    private static String formatTempRequirements(String tpl, Map<String, Object> h) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> b : asListOfMap(h.get("buildings"))) {
            Double t = toDouble(b.get("targetTempC"));
            if (t != null) {
                parts.add(str(b.get("name")) + " " + fmtNum(t) + "℃");
            }
        }
        if (TPL_HOSPITAL.equals(tpl) && !str(h.get("hospitalIcuTempDesc")).isEmpty()) {
            parts.add("手术/ICU：" + str(h.get("hospitalIcuTempDesc")));
        }
        if (!str(h.get("tempRequirementSummary")).isEmpty()) parts.add(str(h.get("tempRequirementSummary")));
        if (!str(h.get("hardAcceptanceLine")).isEmpty()) parts.add("验收要求：" + str(h.get("hardAcceptanceLine")));
        return String.join("；", parts);
    }

    private static String formatHighCeiling(Map<String, Object> h) {
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> hc : asListOfMap(h.get("highCeilingSpaces"))) {
            String n = str(hc.get("name"));
            Double a = toDouble(hc.get("areaM2"));
            Double ht = toDouble(hc.get("heightM"));
            Double ex = toDouble(hc.get("extraEquivAreaM2"));
            if (a != null || ht != null) {
                lines.add((n.isEmpty() ? "超高空间" : n) + " " + fmtNum(a) + "㎡，层高 " + fmtNum(ht) + "m"
                        + (ex != null && ex > 0 ? "（折算增面积 +" + fmtNum(ex) + "㎡）" : ""));
            }
        }
        return String.join("；", lines);
    }

    private static String formatHpSite(Map<String, Object> h) {
        Map<String, Object> s = asMap(h.get("heatPumpSite"));
        List<String> parts = new ArrayList<>();
        if (!str(s.get("locationType")).isEmpty() || !str(s.get("locationDesc")).isEmpty()) {
            parts.add("位置：" + joinNonEmpty("-", str(s.get("locationType")), str(s.get("locationDesc"))));
        }
        if (toDouble(s.get("availableAreaM2")) != null) parts.add("可用面积 " + fmtNum(s.get("availableAreaM2")) + "㎡");
        if (toDouble(s.get("nearestBuildingDistM")) != null) parts.add("最近楼距 " + fmtNum(s.get("nearestBuildingDistM")) + "m");
        if (!str(s.get("noiseSensitiveNote")).isEmpty()) parts.add("降噪：" + str(s.get("noiseSensitiveNote")));
        return String.join("；", parts);
    }

    private static String formatCable(Map<String, Object> h) {
        Map<String, Object> c = asMap(h.get("cableToHeatPump"));
        List<String> parts = new ArrayList<>();
        if (toDouble(c.get("lengthM")) != null) parts.add(fmtNum(c.get("lengthM")) + "m");
        if (!str(c.get("routeDesc")).isEmpty()) parts.add("路径：" + str(c.get("routeDesc")));
        if (!str(c.get("needNewTray")).isEmpty()) parts.add("桥架：" + str(c.get("needNewTray")));
        return String.join("；", parts);
    }

    private static String formatPipeTemplatePlaceholder(String tpl) {
        List<Map<String, Object>> def = createDefaultBuildings(tpl);
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> b : def) {
            parts.add("至" + str(b.get("name")) + "　m");
        }
        return String.join("；", parts);
    }

    private static String formatPipeLengths(Map<String, Object> h) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> b : asListOfMap(h.get("buildings"))) {
            Double pl = toDouble(b.get("pipeLengthM"));
            if (pl != null) {
                parts.add("至" + str(b.get("name")) + " " + fmtNum(pl) + "m"
                        + (!str(b.get("pipeLayMode")).isEmpty() ? "(" + str(b.get("pipeLayMode")) + ")" : ""));
            }
        }
        if (!str(h.get("pipeToBuildingsNote")).isEmpty()) {
            parts.add(str(h.get("pipeToBuildingsNote")));
        }
        return String.join("；", parts);
    }

    private static String formatHpUnitSelection(Map<String, Object> h) {
        String unit = str(h.get("recommendedHpUnit"));
        Double area = toDouble(h.get("hpBasisAreaM2"));
        String rem = str(h.get("hpSelectionRemark"));
        if (unit.isEmpty() && area == null && rem.isEmpty()) return "";
        return joinNonEmpty("；", unit, area != null ? "依据面积 " + fmtNum(area) + "㎡" : "", rem);
    }

    private static String formatHotWaterEquip(Map<String, Object> hw) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> eq : asListOfMap(hw.get("equipments"))) {
            String t = str(eq.get("equipType"));
            String m = str(eq.get("model"));
            Integer c = toInt(eq.get("count"));
            if (!t.isEmpty() || !m.isEmpty() || c != null) {
                parts.add(joinNonEmpty(" ", t, m, c != null ? c + "台" : ""));
            }
        }
        return joinNonEmpty("；", String.join("；", parts), str(hw.get("remark")));
    }

    private static String formatOldLamps(Map<String, Object> lt) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> l : asListOfMap(lt.get("oldLamps"))) {
            String area = str(l.get("area"));
            String type = str(l.get("lampType"));
            Double kw = toDouble(l.get("powerKw"));
            Integer cnt = toInt(l.get("count"));
            if (!area.isEmpty() || !type.isEmpty() || cnt != null) {
                parts.add(joinNonEmpty("-", area, type) + " " + (kw != null ? fmtNum(kw) + "kW" : "") + (cnt != null ? "×" + cnt + "盏" : ""));
            }
        }
        return String.join("；", parts);
    }

    private static String formatLightingHours(Map<String, Object> lt) {
        Double h = toDouble(lt.get("dailyHours"));
        String rem = str(lt.get("dailyHoursRemark"));
        return joinNonEmpty("；", h != null ? fmtNum(h) + " h/天" : "", rem);
    }

    private static String formatParkingLighting(Map<String, Object> lt) {
        if (!Boolean.TRUE.equals(lt.get("hasUndergroundParking"))) return "";
        return joinNonEmpty("；", str(lt.get("parkingSensorControl")), str(lt.get("parkingLightingDesc")));
    }

    private static String formatParkingLamps(Map<String, Object> lt) {
        if (!Boolean.TRUE.equals(lt.get("hasUndergroundParking"))) return "";
        Double p = toDouble(lt.get("parkingLampPowerKw"));
        Integer c = toInt(lt.get("parkingLampCount"));
        List<String> parts = new ArrayList<>();
        if (p != null || c != null) {
            parts.add((p != null ? fmtNum(p) + "kW/盏" : "") + (c != null ? " 共" + c + "盏" : ""));
        }
        for (Map<String, Object> pl : asListOfMap(lt.get("parkingLamps"))) {
            Double pk = toDouble(pl.get("powerKw"));
            Integer pc = toInt(pl.get("count"));
            if (pk != null || pc != null) {
                parts.add(str(pl.get("area")) + " " + (pk != null ? fmtNum(pk) + "kW" : "") + (pc != null ? "×" + pc : ""));
            }
        }
        return String.join("；", parts);
    }

    private static String formatSplitAcList(Map<String, Object> hvac) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> ac : asListOfMap(hvac.get("splitAcList"))) {
            String hp = str(ac.get("horsePower"));
            Double p = toDouble(ac.get("powerKw"));
            Integer c = toInt(ac.get("count"));
            String area = str(ac.get("area"));
            if (!hp.isEmpty() || p != null || c != null) {
                parts.add(joinNonEmpty("-", area, hp) + " " + (p != null ? fmtNum(p) + "kW" : "") + (c != null ? "×" + c + "台" : ""));
            }
        }
        return String.join("；", parts);
    }

    private static String formatChillers(Map<String, Object> hvac) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> ch : asListOfMap(hvac.get("centralChillers"))) {
            Integer c = toInt(ch.get("count"));
            String m = str(ch.get("model"));
            Double cc = toDouble(ch.get("coolingCapKw"));
            Double p = toDouble(ch.get("powerKw"));
            String b = str(ch.get("brand"));
            if (c != null || !m.isEmpty() || cc != null || p != null || !b.isEmpty()) {
                parts.add(String.format("%s台 %s 制冷%skW 功率%skW %s",
                        c != null ? c : "-", m.isEmpty() ? "-" : m, cc != null ? fmtNum(cc) : "-", p != null ? fmtNum(p) : "-", b));
            }
        }
        return String.join("；", parts);
    }

    private static String formatTowers(Map<String, Object> hvac) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> ct : asListOfMap(hvac.get("coolingTowers"))) {
            Integer c = toInt(ct.get("count"));
            String m = str(ct.get("model"));
            Double wf = toDouble(ct.get("waterFlowTph"));
            if (c != null || !m.isEmpty() || wf != null) {
                parts.add((c != null ? c + "台 " : "") + m + (wf != null ? " 水量" + fmtNum(wf) + "t/h" : ""));
            }
        }
        return String.join("；", parts);
    }

    private static String formatPumps(Map<String, Object> hvac) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> wp : asListOfMap(hvac.get("waterPumps"))) {
            String u = str(wp.get("usageType"));
            Integer c = toInt(wp.get("count"));
            Double p = toDouble(wp.get("powerKw"));
            String vfd = str(wp.get("hasVfd"));
            if (c != null || p != null || !vfd.isEmpty()) {
                parts.add(joinNonEmpty(" ", u, c != null ? c + "台" : "", p != null ? fmtNum(p) + "kW/台" : "", vfd));
            }
        }
        return String.join("；", parts);
    }

    private static String formatTerminals(Map<String, Object> hvac) {
        Map<String, Object> t = asMap(hvac.get("terminals"));
        Integer fcu = toInt(t.get("fcuCount"));
        Integer ahu = toInt(t.get("ahuCount"));
        Integer fau = toInt(t.get("fauCount"));
        if (fcu == null && ahu == null && fau == null && str(t.get("remark")).isEmpty()) return "";
        return joinNonEmpty("；",
                fcu != null ? "风机盘管 " + fcu + "台" : "",
                ahu != null ? "空调箱 " + ahu + "台" : "",
                fau != null ? "新风机组 " + fau + "台" : "",
                str(t.get("remark")));
    }

    private static String formatVrf(Map<String, Object> hvac) {
        Map<String, Object> v = asMap(hvac.get("vrf"));
        if (!Boolean.TRUE.equals(v.get("hasVrf")) && toInt(v.get("outdoorCount")) == null && toInt(v.get("indoorCount")) == null) {
            return str(v.get("remark"));
        }
        return joinNonEmpty("；",
                toInt(v.get("outdoorCount")) != null ? "室外机 " + toInt(v.get("outdoorCount")) + "台" : "",
                toInt(v.get("indoorCount")) != null ? "室内机 " + toInt(v.get("indoorCount")) + "台" : "",
                str(v.get("brand")),
                str(v.get("remark")));
    }

    private static String formatGroupControl(Map<String, Object> hvac) {
        Map<String, Object> gc = asMap(hvac.get("groupControl"));
        if (Boolean.TRUE.equals(gc.get("hasGroupControl"))) {
            return joinNonEmpty("；", "有", str(gc.get("brand")), str(gc.get("remark")));
        }
        return str(gc.get("remark"));
    }

    private static String formatServiceScope(Map<String, Object> hvac) {
        Map<String, Object> ss = asMap(hvac.get("serviceScope"));
        String bd = str(ss.get("buildingsDesc"));
        Integer sm = toInt(ss.get("startMonth"));
        Integer em = toInt(ss.get("endMonth"));
        if (bd.isEmpty() && sm == null && em == null) return str(ss.get("remark"));
        return joinNonEmpty("；", bd, (sm != null || em != null) ? (sm + "月至" + em + "月运行") : "", str(ss.get("remark")));
    }

    private static String formatPurificationUnits(Map<String, Object> hvac) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> pu : asListOfMap(hvac.get("purificationUnits"))) {
            Integer c = toInt(pu.get("count"));
            String lvl = str(pu.get("cleanLevel"));
            String exh = str(pu.get("hasExhaust"));
            String flt = str(pu.get("filterLevel"));
            if (c != null || !lvl.isEmpty() || !exh.isEmpty()) {
                parts.add(joinNonEmpty(" ", c != null ? c + "台" : "", lvl, exh, flt));
            }
        }
        return String.join("；", parts);
    }

    private static String formatSelfMaint(Map<String, Object> op) {
        List<String> parts = new ArrayList<>();
        if (!str(op.get("selfMaintHas")).isEmpty()) parts.add(str(op.get("selfMaintHas")));
        if (toInt(op.get("selfMaintStaffCount")) != null) parts.add(toInt(op.get("selfMaintStaffCount")) + "人");
        if (toDouble(op.get("selfMaintAnnualFeeWan")) != null) parts.add("年费用 " + fmtNum(op.get("selfMaintAnnualFeeWan")) + "万元");
        if (!str(op.get("selfMaintScope")).isEmpty()) parts.add(str(op.get("selfMaintScope")));
        if (!str(op.get("selfMaintDesc")).isEmpty()) parts.add(str(op.get("selfMaintDesc")));
        return String.join("；", parts);
    }

    private static String formatOutsource(Map<String, Object> op) {
        List<String> parts = new ArrayList<>();
        if (!str(op.get("outsourceHas")).isEmpty()) parts.add(str(op.get("outsourceHas")));
        if (!str(op.get("outsourceScope")).isEmpty()) parts.add(str(op.get("outsourceScope")));
        if (toDouble(op.get("outsourceAnnualFeeWan")) != null) parts.add("年费用 " + fmtNum(op.get("outsourceAnnualFeeWan")) + "万元");
        if (!str(op.get("outsourceDesc")).isEmpty()) parts.add(str(op.get("outsourceDesc")));
        return String.join("；", parts);
    }

    private static String formatSpareParts(Map<String, Object> op) {
        Double limitYuan = toDouble(op.get("sparePartsLimitYuan"));
        String limitText = limitYuan != null ? ("单件分界线 " + fmtNum(limitYuan) + " 元") : "";
        return joinNonEmpty("；", limitText, str(op.get("sparePartsBoundary")), str(op.get("sparePartsSupplier")));
    }

    // ==================== 通用工具方法 ====================

    public static List<Integer> getBillYears(Map<String, Object> sec) {
        List<Integer> yrs = new ArrayList<>();
        Object obj = sec.get("billYears");
        if (obj instanceof List) {
            for (Object o : (List<?>) obj) {
                Integer y = toInt(o);
                if (y != null) yrs.add(y);
            }
        }
        if (yrs.isEmpty()) {
            yrs.addAll(getDefaultBillYears());
        }
        return yrs;
    }

    public static Double parseSumKvaFromText(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        double sum = 0;
        boolean found = false;
        Matcher mulM = Pattern.compile("(\\d+)\\s*台?\\s*[×xX*]\\s*(\\d+(?:\\.\\d+)?)\\s*kVA", Pattern.CASE_INSENSITIVE).matcher(text);
        StringBuffer remaining = new StringBuffer();
        while (mulM.find()) {
            int cnt = Integer.parseInt(mulM.group(1));
            double cap = Double.parseDouble(mulM.group(2));
            sum += cnt * cap;
            found = true;
            mulM.appendReplacement(remaining, " ");
        }
        mulM.appendTail(remaining);
        Matcher singleM = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*kVA", Pattern.CASE_INSENSITIVE).matcher(remaining.toString());
        while (singleM.find()) {
            sum += Double.parseDouble(singleM.group(1));
            found = true;
        }
        return found ? sum : null;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object obj) {
        return (obj instanceof Map) ? (Map<String, Object>) obj : Collections.emptyMap();
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> asListOfMap(Object obj) {
        if (!(obj instanceof List)) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : (List<?>) obj) {
            if (item instanceof Map) {
                out.add((Map<String, Object>) item);
            }
        }
        return out;
    }

    public static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    public static Double toDouble(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).doubleValue();
        String s = String.valueOf(o).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return null;
        }
    }

    public static Integer toInt(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).intValue();
        String s = String.valueOf(o).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        try {
            return (int) Math.round(Double.parseDouble(s));
        } catch (Exception e) {
            return null;
        }
    }

    public static String fmtNum(Object o) {
        Double d = toDouble(o);
        if (d == null) return "";
        if (Math.abs(d - Math.rint(d)) < 1e-6) {
            return String.valueOf((long) Math.rint(d));
        }
        return BigDecimal.valueOf(d).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static String joinList(Object obj) {
        if (!(obj instanceof List)) return "";
        List<String> out = new ArrayList<>();
        for (Object o : (List<?>) obj) {
            String s = str(o);
            if (!s.isEmpty()) out.add(s);
        }
        return String.join("、", out);
    }

    private static String joinNonEmpty(String sep, String... items) {
        List<String> out = new ArrayList<>();
        for (String item : items) {
            if (item != null && !item.trim().isEmpty()) {
                out.add(item.trim());
            }
        }
        return String.join(sep, out);
    }

    public static double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    public static double round4(double v) {
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }
}
