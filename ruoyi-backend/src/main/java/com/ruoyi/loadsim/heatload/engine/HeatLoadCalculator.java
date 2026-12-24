package com.ruoyi.loadsim.heatload.engine;

import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 供暖设计热负荷纯函数计算与校验内核（零 Spring 依赖，严格对齐 Excel 规范版公式）
 */
public class HeatLoadCalculator {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final HeatLoadParamRegistry registry;

    public HeatLoadCalculator() {
        this(HeatLoadParamRegistry.getDefault());
    }

    public HeatLoadCalculator(HeatLoadParamRegistry registry) {
        this.registry = registry;
    }

    public HeatLoadResult calculate(HeatLoadConfig config, String calcBy) {
        HeatLoadResult result = new HeatLoadResult();
        result.setCalcTime(LocalDateTime.now().format(TS_FMT));
        result.setCalcBy(calcBy != null ? calcBy : "");
        result.setParamVersion(registry.getVersion());

        if (config == null) {
            result.getFieldErrors().add(new FieldErrorItem("GLOBAL", "config", "热负荷计算参数不能为空"));
            return result;
        }

        Map<String, ScenarioConfig> scenarios = config.getScenarios();
        if (scenarios == null || !scenarios.containsKey(HeatLoadEnums.SCENARIO_BASELINE)
                || scenarios.get(HeatLoadEnums.SCENARIO_BASELINE) == null) {
            result.getFieldErrors().add(new FieldErrorItem("BASELINE", "scenarios.BASELINE", "缺少现状基准工况配置"));
            return result;
        }

        ScenarioConfig baseCfg = scenarios.get(HeatLoadEnums.SCENARIO_BASELINE);
        ScenarioResult baseRes = calculateScenario(HeatLoadEnums.SCENARIO_BASELINE, baseCfg);
        result.getScenarios().put(HeatLoadEnums.SCENARIO_BASELINE, baseRes);
        result.getFieldErrors().addAll(baseRes.getFieldErrors());

        ScenarioConfig retroCfg = config.isRetrofitEnabled() ? scenarios.get(HeatLoadEnums.SCENARIO_RETROFIT) : null;
        ScenarioResult retroRes = null;
        if (retroCfg != null) {
            retroRes = calculateScenario(HeatLoadEnums.SCENARIO_RETROFIT, retroCfg);
            result.getScenarios().put(HeatLoadEnums.SCENARIO_RETROFIT, retroRes);
            result.getFieldErrors().addAll(retroRes.getFieldErrors());
            result.setComparison(buildComparison(baseRes, retroRes));
        }

        String activeKey = HeatLoadEnums.SCENARIO_RETROFIT.equalsIgnoreCase(config.getActiveScenario()) && retroRes != null
                ? HeatLoadEnums.SCENARIO_RETROFIT
                : HeatLoadEnums.SCENARIO_BASELINE;
        result.setActiveScenario(activeKey);

        ScenarioConfig activeCfg = HeatLoadEnums.SCENARIO_RETROFIT.equals(activeKey) ? retroCfg : baseCfg;
        ScenarioResult activeRes = HeatLoadEnums.SCENARIO_RETROFIT.equals(activeKey) ? retroRes : baseRes;
        result.setEffectiveSummary(buildEffectiveSummary(activeKey, activeCfg, activeRes));
        return result;
    }

    public ScenarioResult calculateScenario(String scenarioKey, ScenarioConfig sc) {
        ScenarioResult sr = new ScenarioResult();
        if (sc == null) {
            sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, "scenario", "工况配置为空"));
            return sr;
        }
        GlobalParams g = sc.getGlobal() != null ? sc.getGlobal() : new GlobalParams();
        List<ZoneInput> zones = sc.getZones() != null ? sc.getZones() : new ArrayList<>();

        // 1. 解析并规范化全局城市温度、年代、末端与太阳档
        double outdoorTempC = resolveOutdoorTemp(scenarioKey, g, sr);
        HeatLoadEnums.Era globalEra = HeatLoadEnums.Era.fromCodeOrLabel(g.getEra());
        if (globalEra == null) {
            globalEra = HeatLoadEnums.Era.Y2015_PLUS;
        }
        HeatLoadEnums.Terminal terminal = HeatLoadEnums.Terminal.fromCodeOrLabel(g.getTerminal());
        HeatLoadEnums.SolarLevel solarLevel = HeatLoadEnums.SolarLevel.fromCodeOrLabel(g.getSolarLevel());
        double alpha = g.getAlpha() != null ? g.getAlpha() : 0.30;
        if (alpha < 0.0 || alpha > 1.0) {
            sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, "global.alpha", "开窗系数 α 必须在 0 ~ 1 之间"));
        }

        if (zones.isEmpty()) {
            sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, "zones", "请至少添加 1 个热区"));
        } else if (zones.size() > HeatLoadEnums.MAX_ZONES) {
            sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, "zones", "单工况最多支持 " + HeatLoadEnums.MAX_ZONES + " 个热区"));
        }

        // 2. 逐热区计算
        Set<String> seenNames = new HashSet<>();
        double totalAreaAll = 0.0;
        double calcAreaSum = 0.0;
        int totalPersonsAll = 0;
        double sumEnvelope = 0.0;
        double sumInfiltration = 0.0;
        double sumWall = 0.0;
        double sumWin = 0.0;
        double sumRoof = 0.0;
        double sumFloor = 0.0;
        double weightedTempNumerator = 0.0;
        int incompleteCount = 0;

        for (int i = 0; i < zones.size(); i++) {
            ZoneInput z = zones.get(i);
            String prefix = "zones[" + i + "]";
            ZoneResult zr = new ZoneResult();
            zr.setZoneId(z.getZoneId() != null && !z.getZoneId().trim().isEmpty() ? z.getZoneId() : "z_" + (i + 1));
            String zName = z.getName() != null ? z.getName().trim() : "";
            zr.setName(zName);

            if (zName.isEmpty()) {
                sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, prefix + ".name", "第 " + (i + 1) + " 行热区名称不能为空"));
            } else if (!seenNames.add(zName)) {
                sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, prefix + ".name", "热区名称 [" + zName + "] 重复"));
            }

            if (z.getAreaM2() != null && z.getAreaM2() > 0) {
                zr.setAreaM2(z.getAreaM2());
                totalAreaAll += z.getAreaM2();
            }
            int zPersons = z.getPersons() != null ? z.getPersons() : 0;
            if (zPersons < 0) {
                sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, prefix + ".persons", "热区 [" + zName + "] 人数不能为负数"));
            } else {
                zr.setPersons(zPersons);
                totalPersonsAll += zPersons;
            }

            // 年代生效规则：热区覆盖优先，否则跟随全局
            HeatLoadEnums.Era zoneEra = HeatLoadEnums.Era.fromCodeOrLabel(z.getEraOverride());
            HeatLoadEnums.Era effectiveEra = zoneEra != null ? zoneEra : globalEra;
            zr.setEffectiveEra(effectiveEra.getCode());
            zr.setEffectiveEraLabel(effectiveEra.getLabel());

            // 检查待手填几何必填项
            List<String> missing = new ArrayList<>();
            if (z.getAreaM2() == null || z.getAreaM2() <= 0) {
                missing.add("areaM2");
            }
            if (z.getFloors() == null || z.getFloors() < 1) {
                missing.add("floors");
            }
            if (z.getStructHeightM() == null || z.getStructHeightM() <= 0) {
                missing.add("structHeightM");
            }
            if (z.getNetHeightM() == null || z.getNetHeightM() <= 0) {
                missing.add("netHeightM");
            }
            if (z.getPerimeterM() == null || z.getPerimeterM() <= 0) {
                missing.add("perimeterM");
            }
            if (z.getWwr() == null) {
                missing.add("wwr");
            }
            if (z.getIndoorTempC() == null) {
                missing.add("indoorTempC");
            }

            // 数值范围硬校验
            boolean hasRangeError = false;
            if (z.getStructHeightM() != null && z.getNetHeightM() != null && z.getNetHeightM() > z.getStructHeightM() + 1e-6) {
                sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, prefix + ".netHeightM",
                        "热区 [" + zName + "] 净高 (" + z.getNetHeightM() + "m) 不能大于结构层高 (" + z.getStructHeightM() + "m)"));
                hasRangeError = true;
            }
            if (z.getWwr() != null && (z.getWwr() < 0.0 || z.getWwr() > 0.90)) {
                sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, prefix + ".wwr",
                        "热区 [" + zName + "] 窗墙比必须在 0 ~ 0.90 之间"));
                hasRangeError = true;
            }
            if (z.getIndoorTempC() != null && (z.getIndoorTempC() < 5.0 || z.getIndoorTempC() > 32.0)) {
                sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, prefix + ".indoorTempC",
                        "热区 [" + zName + "] 室内温度应在 5 ~ 32 ℃ 之间"));
                hasRangeError = true;
            }

            // 解析 4 个部位的构造档与 U 值
            EnvelopeInput env = z.getEnvelope() != null ? z.getEnvelope() : new EnvelopeInput();
            ResolvedPart wall = resolvePart(scenarioKey, prefix + ".envelope.wall", zName, "wall", "外墙", effectiveEra, env.getWall(), sr);
            ResolvedPart win = resolvePart(scenarioKey, prefix + ".envelope.win", zName, "win", "外窗", effectiveEra, env.getWin(), sr);
            ResolvedPart roof = resolvePart(scenarioKey, prefix + ".envelope.roof", zName, "roof", "屋面", effectiveEra, env.getRoof(), sr);
            ResolvedPart floor = resolvePart(scenarioKey, prefix + ".envelope.floor", zName, "floor", "地面", effectiveEra, env.getFloor(), sr);
            if (!wall.valid || !win.valid || !roof.valid || !floor.valid) {
                hasRangeError = true;
            }

            InfiltrationInput infil = z.getInfil() != null ? z.getInfil() : new InfiltrationInput();
            double n1 = infil.getN1() != null ? infil.getN1() : 0.0;
            double openN = infil.getOpenPerHour() != null ? infil.getOpenPerHour() : 0.0;
            double openT = infil.getOpenMinutes() != null ? infil.getOpenMinutes() : 0.0;
            double n2 = infil.getN2() != null ? infil.getN2() : 0.0;
            if (n1 < 0 || n1 > 3.0) {
                sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, prefix + ".infil.n1",
                        "热区 [" + zName + "] 缝隙换气 n1 应在 0 ~ 3.0 次/h 之间"));
                hasRangeError = true;
            }
            if (openN < 0 || openT < 0 || n2 < 0) {
                sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, prefix + ".infil",
                        "热区 [" + zName + "] 开窗渗透参数不能为负数"));
                hasRangeError = true;
            }

            if (!missing.isEmpty()) {
                zr.setIncomplete(true);
                zr.setMissingFields(missing);
                incompleteCount++;
                sr.getZones().add(zr);
                continue;
            }
            if (hasRangeError) {
                sr.getZones().add(zr);
                continue;
            }

            double area = z.getAreaM2();
            int floors = Math.max(z.getFloors(), 1);
            double hs = z.getStructHeightM();
            double hn = z.getNetHeightM();
            double perimeter = z.getPerimeterM();
            double wwr = z.getWwr();
            double ti = z.getIndoorTempC();
            double deltaT = ti - outdoorTempC;
            double hr = terminal.computeHeightAddRate(hn);

            double grossWallArea = perimeter * hs * floors;
            double wallNetArea = grossWallArea * (1.0 - wwr);
            double winArea = grossWallArea * wwr;
            double roofFloorArea = area / floors;

            FaceLossResult fWall = buildFace(wall, wallNetArea, deltaT, hr);
            FaceLossResult fWin = buildFace(win, winArea, deltaT, hr);
            FaceLossResult fRoof = buildFace(roof, roofFloorArea, deltaT, hr);
            FaceLossResult fFloor = buildFace(floor, roofFloorArea, deltaT, hr);
            zr.getFaces().add(fWall);
            zr.getFaces().add(fWin);
            zr.getFaces().add(fRoof);
            zr.getFaces().add(fFloor);

            double envKw = fWall.getLossKw() + fWin.getLossKw() + fRoof.getLossKw() + fFloor.getLossKw();

            double n3 = openN * openT / 60.0 * n2;
            double nTot = n1 + alpha * n3;
            double volume = area * hn;
            double infKw = HeatLoadEnums.AIR_HEAT_FACTOR * nTot * volume * deltaT / 1000.0;
            double designKw = envKw + infKw;
            double heatIndex = designKw * 1000.0 / area;

            zr.setDeltaT(round4(deltaT));
            zr.setHeightAddRate(round4(hr));
            zr.setEnvelopeKw(round4(envKw));
            zr.setN3(round4(n3));
            zr.setNTotal(round4(nTot));
            zr.setVolumeM3(round2(volume));
            zr.setInfiltrationKw(round4(infKw));
            zr.setDesignLoadKw(round4(designKw));
            zr.setHeatIndexWm2(round2(heatIndex));

            if (g.isIncludeGains()) {
                GainsInput gains = z.getGains() != null ? z.getGains() : new GainsInput();
                double sensible = gains.getSensibleWPerPerson() != null ? gains.getSensibleWPerPerson() : 0.0;
                double lighting = gains.getLightingWPerM2() != null ? gains.getLightingWPerM2() : 0.0;
                HeatLoadEnums.Orientation ori = HeatLoadEnums.Orientation.fromCodeOrLabel(z.getOrientation());
                double solarWm2 = registry.lookupSolarWm2(ori, solarLevel);

                double peopleKw = zPersons * sensible / 1000.0;
                double lightingKw = area * lighting / 1000.0;
                double solarKw = winArea * solarWm2 / 1000.0;
                double dayNet = designKw - (peopleKw + lightingKw + solarKw);
                zr.setPeopleKw(round4(peopleKw));
                zr.setLightingKw(round4(lightingKw));
                zr.setSolarKw(round4(solarKw));
                zr.setDayNetLoadKw(round4(dayNet));
            } else {
                zr.setPeopleKw(0.0);
                zr.setLightingKw(0.0);
                zr.setSolarKw(0.0);
                zr.setDayNetLoadKw(null);
            }

            sr.getZones().add(zr);

            calcAreaSum += area;
            sumEnvelope += envKw;
            sumInfiltration += infKw;
            sumWall += fWall.getLossKw();
            sumWin += fWin.getLossKw();
            sumRoof += fRoof.getLossKw();
            sumFloor += fFloor.getLossKw();
            weightedTempNumerator += ti * area;

            if (heatIndex < 35.0 || heatIndex > 80.0) {
                sr.getWarnings().add(new WarningItem("ZONE_HEAT_INDEX_OUTLIER", zr.getZoneId(), zName,
                        String.format("热区 [%s] 热指标 %.1f W/㎡ 超出常规区间（常见 45~65 W/㎡），请核对层高、周长与 U 值", zName, heatIndex)));
            }
        }

        // 3. 汇总统计
        TotalsResult totals = sr.getTotals();
        totals.setAreaM2(round2(totalAreaAll));
        totals.setCalculatedAreaM2(round2(calcAreaSum));
        totals.setPersons(totalPersonsAll);
        totals.setEnvelopeKw(round4(sumEnvelope));
        totals.setInfiltrationKw(round4(sumInfiltration));
        double totalDesignKw = sumEnvelope + sumInfiltration;
        totals.setDesignLoadKw(round4(totalDesignKw));
        if (calcAreaSum > 0) {
            double compIdx = totalDesignKw * 1000.0 / calcAreaSum;
            double infWm2 = sumInfiltration * 1000.0 / calcAreaSum;
            totals.setHeatIndexWm2(round2(compIdx));
            totals.setWeightedIndoorTempC(round2(weightedTempNumerator / calcAreaSum));
            totals.setInfiltrationWm2(round2(infWm2));

            if (compIdx < 45.0 || compIdx > 65.0) {
                sr.getWarnings().add(new WarningItem("TOTAL_HEAT_INDEX_NOTICE", null, null,
                        String.format("全项目综合热指标 %.1f W/㎡ 不在多层节能楼常见参考区间（45~65 W/㎡）内，请结合建筑年代与体形系数复核", compIdx)));
            }
            double infSharePct = totalDesignKw > 0 ? sumInfiltration * 100.0 / totalDesignKw : 0.0;
            if (infWm2 < 15.0 || infWm2 > 35.0 || infSharePct < 25.0 || infSharePct > 40.0) {
                sr.getWarnings().add(new WarningItem("INFILTRATION_NOTICE", null, null,
                        String.format("冷风渗透 %.1f W/㎡（占总热负荷 %.1f%%），经验参考区间为 15~35 W/㎡ 且占比 25%%~40%%", infWm2, infSharePct)));
            }
        }
        Map<String, Double> byPart = new LinkedHashMap<>();
        byPart.put("wall", round2(sumWall));
        byPart.put("win", round2(sumWin));
        byPart.put("roof", round2(sumRoof));
        byPart.put("floor", round2(sumFloor));
        byPart.put("infiltration", round2(sumInfiltration));
        totals.setByPart(byPart);

        // 4. 灵活总分对账（实时试算不锁死，保存/导出守门）
        ScenarioChecks checks = sr.getChecks();
        checks.setAreaSumM2(round2(totalAreaAll));
        double topArea = g.getTotalAreaM2() != null ? g.getTotalAreaM2() : 0.0;
        double areaDiff = totalAreaAll - topArea;
        checks.setAreaDiffM2(round2(areaDiff));
        boolean areaAligned = topArea > 0 && Math.abs(areaDiff) < 0.01;
        checks.setAreaAligned(areaAligned);

        checks.setPersonsSum(totalPersonsAll);
        int topPersons = g.getTotalPersons() != null ? g.getTotalPersons() : 0;
        int personsDiff = totalPersonsAll - topPersons;
        checks.setPersonsDiff(personsDiff);
        boolean personsAligned = personsDiff == 0;
        checks.setPersonsAligned(personsAligned);
        checks.setPersonsCheckRequired(g.isIncludeGains());
        checks.setIncompleteZoneCount(incompleteCount);
        checks.setErrorCount(sr.getFieldErrors().size());

        List<String> blockReasons = checks.getBlockReasons();
        if (!sr.getFieldErrors().isEmpty()) {
            blockReasons.add("存在 " + sr.getFieldErrors().size() + " 项参数范围或必填错误");
        }
        if (incompleteCount > 0) {
            blockReasons.add("尚有 " + incompleteCount + " 个热区未补齐手填几何参数（周长/净高/窗墙比等）");
        }
        if (!areaAligned) {
            if (topArea <= 0) {
                blockReasons.add("顶部总供暖面积未填写或 ≤ 0");
            } else {
                blockReasons.add(String.format("热区面积合计 (%.1f ㎡) 与顶部总供暖面积 (%.1f ㎡) 偏差 %.1f ㎡", totalAreaAll, topArea, areaDiff));
            }
        }
        if (g.isIncludeGains() && !personsAligned) {
            blockReasons.add(String.format("已开启「计入得热」，热区人数合计 (%d 人) 与顶部总人数 (%d 人) 偏差 %d 人", totalPersonsAll, topPersons, personsDiff));
        }
        checks.setCanSaveAndExport(blockReasons.isEmpty());

        return sr;
    }

    private double resolveOutdoorTemp(String scenarioKey, GlobalParams g, ScenarioResult sr) {
        if (g.isCustomCity() || HeatLoadEnums.CUSTOM_CITY_KEY.equalsIgnoreCase(g.getCityKey())) {
            if (g.getOutdoorTempC() == null) {
                sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, "global.outdoorTempC", "自定义城市必须填写室外计算温度"));
                return -15.0;
            }
            if (g.getOutdoorTempC() < -50.0 || g.getOutdoorTempC() > 10.0) {
                sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, "global.outdoorTempC", "室外计算温度应在 -50 ~ 10 ℃ 之间"));
            }
            if (g.getOutdoorTempSource() == null || g.getOutdoorTempSource().trim().isEmpty()) {
                sr.getWarnings().add(new WarningItem("CUSTOM_CITY_NO_SOURCE", null, null,
                        "当前为自定义室外计算温度，建议补充地方标准或气象台站出处"));
            }
            return g.getOutdoorTempC();
        }
        HeatLoadParamRegistry.CityParam city = registry.findCityByKey(g.getCityKey());
        if (city == null) {
            city = registry.findCityByNameOrAlias(g.getCityName());
        }
        if (city == null) {
            if (g.getOutdoorTempC() != null) {
                return g.getOutdoorTempC();
            }
            sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, "global.cityKey", "请选择内置城市或切换为自定义城市温度"));
            return -15.3;
        }
        g.setCityKey(city.getKey());
        g.setCityName(city.getName());
        g.setOutdoorTempC(city.getOutdoorTempC());
        g.setOutdoorTempSource(city.getSource());
        if (city.isEstimated()) {
            sr.getWarnings().add(new WarningItem("ESTIMATED_CITY_TEMP", null, null,
                    city.getName() + " 在 GB 50736-2012 附录A 无独立气象台站，当前采用概算参考值 (" + city.getOutdoorTempC() + " ℃)，正式设计请核对地方标准"));
        }
        return city.getOutdoorTempC();
    }

    private ResolvedPart resolvePart(
            String scenarioKey,
            String pathPrefix,
            String zoneName,
            String partKey,
            String partLabel,
            HeatLoadEnums.Era effectiveEra,
            EnvelopePartInput input,
            ScenarioResult sr) {
        EnvelopePartInput p = input != null ? input : new EnvelopePartInput();
        String tier = p.isTierOverridden() && p.getTier() != null && !p.getTier().trim().isEmpty()
                ? p.getTier().trim()
                : registry.getDefaultTier(effectiveEra, partKey);
        if (tier == null || tier.isEmpty()) {
            tier = p.getTier() != null ? p.getTier().trim() : "";
        }

        Double uVal;
        if (p.isUOverridden() || HeatLoadEnums.CUSTOM_TIER.equals(tier)) {
            uVal = p.getU();
        } else {
            uVal = registry.lookupU(partKey, tier);
            if (uVal == null) {
                uVal = p.getU();
            }
        }
        double kVal = p.getK() != null ? p.getK() : 1.0;

        boolean ok = true;
        if (uVal == null || uVal <= 0.0) {
            sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, pathPrefix + ".u",
                    "热区 [" + zoneName + "] " + partLabel + "传热系数 U 必须大于 0"));
            ok = false;
        }
        if (kVal <= 0.0 || kVal > 3.0) {
            sr.getFieldErrors().add(new FieldErrorItem(scenarioKey, pathPrefix + ".k",
                    "热区 [" + zoneName + "] " + partLabel + "修正系数 k 应在 0 ~ 3.0 之间"));
            ok = false;
        }
        return new ResolvedPart(partKey, partLabel, tier, uVal != null ? uVal : 0.0, kVal, ok);
    }

    private FaceLossResult buildFace(ResolvedPart p, double areaM2, double deltaT, double hr) {
        FaceLossResult f = new FaceLossResult();
        f.setPart(p.partKey);
        f.setPartLabel(p.partLabel);
        f.setTier(p.tier);
        f.setU(round4(p.u));
        f.setAreaM2(round2(areaM2));
        f.setDeltaT(round4(deltaT));
        f.setK(round4(p.k));
        f.setHeightAddRate(round4(hr));
        double lossKw = p.u * areaM2 * deltaT * p.k * (1.0 + hr) / 1000.0;
        f.setLossKw(round4(lossKw));
        return f;
    }

    private EffectiveSummary buildEffectiveSummary(String activeKey, ScenarioConfig cfg, ScenarioResult res) {
        EffectiveSummary s = new EffectiveSummary();
        GlobalParams g = cfg.getGlobal() != null ? cfg.getGlobal() : new GlobalParams();
        HeatLoadEnums.Terminal terminal = HeatLoadEnums.Terminal.fromCodeOrLabel(g.getTerminal());
        s.setScenarioKey(activeKey);
        s.setScenarioLabel(cfg.getLabel() != null && !cfg.getLabel().trim().isEmpty()
                ? cfg.getLabel()
                : (HeatLoadEnums.SCENARIO_RETROFIT.equals(activeKey) ? "节能改造后工况" : "现状基准工况"));
        s.setCityName(g.getCityName());
        s.setOutdoorTempC(g.getOutdoorTempC());
        s.setOutdoorTempSource(g.getOutdoorTempSource());
        s.setTerminal(terminal.getCode());
        s.setTerminalLabel(terminal.getLabel());
        TotalsResult t = res.getTotals();
        s.setAreaM2(t.getAreaM2());
        s.setPersons(t.getPersons());
        s.setEnvelopeKw(round2(t.getEnvelopeKw()));
        s.setInfiltrationKw(round2(t.getInfiltrationKw()));
        s.setDesignLoadKw(round2(t.getDesignLoadKw()));
        s.setHeatIndexWm2(t.getHeatIndexWm2());
        s.setWeightedIndoorTempC(t.getWeightedIndoorTempC());
        s.setInfiltrationWm2(t.getInfiltrationWm2());
        s.setCanSaveAndExport(res.getChecks().isCanSaveAndExport());
        return s;
    }

    private ScenarioComparison buildComparison(ScenarioResult baseRes, ScenarioResult retroRes) {
        ScenarioComparison cmp = new ScenarioComparison();
        TotalsResult bt = baseRes.getTotals();
        TotalsResult rt = retroRes.getTotals();
        cmp.setBaselineLoadKw(round2(bt.getDesignLoadKw()));
        cmp.setRetrofitLoadKw(round2(rt.getDesignLoadKw()));
        double saved = bt.getDesignLoadKw() - rt.getDesignLoadKw();
        cmp.setSavedLoadKw(round2(saved));
        cmp.setSavedLoadPct(bt.getDesignLoadKw() > 0 ? round2(saved * 100.0 / bt.getDesignLoadKw()) : 0.0);
        cmp.setBaselineHeatIndexWm2(bt.getHeatIndexWm2());
        cmp.setRetrofitHeatIndexWm2(rt.getHeatIndexWm2());
        if (bt.getHeatIndexWm2() != null && rt.getHeatIndexWm2() != null) {
            cmp.setSavedHeatIndexWm2(round2(bt.getHeatIndexWm2() - rt.getHeatIndexWm2()));
        }
        cmp.setBaselineEnvelopeKw(round2(bt.getEnvelopeKw()));
        cmp.setRetrofitEnvelopeKw(round2(rt.getEnvelopeKw()));
        cmp.setSavedEnvelopeKw(round2(bt.getEnvelopeKw() - rt.getEnvelopeKw()));
        cmp.setBaselineInfiltrationKw(round2(bt.getInfiltrationKw()));
        cmp.setRetrofitInfiltrationKw(round2(rt.getInfiltrationKw()));
        cmp.setSavedInfiltrationKw(round2(bt.getInfiltrationKw() - rt.getInfiltrationKw()));

        Map<String, ZoneResult> retroMap = new LinkedHashMap<>();
        for (ZoneResult rz : retroRes.getZones()) {
            if (rz.getName() != null) {
                retroMap.put(rz.getName(), rz);
            }
        }
        for (ZoneResult bz : baseRes.getZones()) {
            ZoneResult rz = retroMap.get(bz.getName());
            if (rz == null) {
                continue;
            }
            ZoneComparisonItem item = new ZoneComparisonItem();
            item.setZoneName(bz.getName());
            item.setAreaM2(bz.getAreaM2());
            item.setBaselineLoadKw(round2(bz.getDesignLoadKw()));
            item.setRetrofitLoadKw(round2(rz.getDesignLoadKw()));
            double zSaved = bz.getDesignLoadKw() - rz.getDesignLoadKw();
            item.setSavedLoadKw(round2(zSaved));
            item.setSavedLoadPct(bz.getDesignLoadKw() > 0 ? round2(zSaved * 100.0 / bz.getDesignLoadKw()) : 0.0);
            item.setBaselineHeatIndexWm2(bz.getHeatIndexWm2());
            item.setRetrofitHeatIndexWm2(rz.getHeatIndexWm2());
            cmp.getZoneDiffs().add(item);
        }
        return cmp;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static final class ResolvedPart {
        final String partKey;
        final String partLabel;
        final String tier;
        final double u;
        final double k;
        final boolean valid;

        ResolvedPart(String partKey, String partLabel, String tier, double u, double k, boolean valid) {
            this.partKey = partKey;
            this.partLabel = partLabel;
            this.tier = tier;
            this.u = u;
            this.k = k;
            this.valid = valid;
        }
    }
}
