package com.ruoyi.loadsim.heatload;

import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.*;
import com.ruoyi.loadsim.heatload.engine.HeatLoadCalculator;
import com.ruoyi.loadsim.heatload.engine.HeatLoadEnums;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

/**
 * 供暖设计热负荷纯函数计算内核单元测试（以 Excel 规范版作为金标准）
 */
public class HeatLoadCalculatorTest {

    private final HeatLoadCalculator calculator = new HeatLoadCalculator();

    public static HeatLoadConfig buildExcelGoldenConfig() {
        HeatLoadConfig cfg = new HeatLoadConfig();
        ScenarioConfig sc = new ScenarioConfig();
        sc.setLabel("现状基准工况");

        GlobalParams g = new GlobalParams();
        g.setCityKey("BAYANNUR_LINHE");
        g.setCityName("巴彦淖尔(临河)");
        g.setOutdoorTempC(-15.3);
        g.setBuildingType("公建");
        g.setTotalAreaM2(28400.0);
        g.setTotalPersons(1718);
        g.setAlpha(0.30);
        g.setIncludeGains(false);
        g.setEra("Y2015_PLUS");
        g.setTerminal("RADIATOR");
        g.setSolarLevel("SUNNY");
        sc.setGlobal(g);

        sc.setZones(Arrays.asList(
                zone("z_1", "教学楼", 6753, 1000, 4, 3.9, 3.3, 286.0, 0.377, 20.0, "S", 0.30, 2, 5, 4, 70, 8),
                zone("z_2", "综合办公", 9300, 109, 4, 3.9, 3.3, 345.0, 0.377, 19.0, "S", 0.30, 2, 5, 4, 100, 9),
                zone("z_3", "宿舍", 5748, 249, 4, 3.5, 3.0, 288.0, 0.250, 19.0, "S", 0.30, 1, 3, 3, 60, 5),
                zone("z_4", "餐厅", 3200, 300, 2, 4.5, 3.8, 166.0, 0.300, 17.0, "E", 0.40, 3, 3, 5, 80, 7),
                zone("z_5", "体育馆", 3399, 60, 1, 10.0, 9.0, 233.6, 0.200, 13.0, "ALL", 0.35, 1, 5, 3, 110, 6)
        ));
        cfg.getScenarios().put(HeatLoadEnums.SCENARIO_BASELINE, sc);
        return cfg;
    }

    private static ZoneInput zone(
            String id, String name, double area, int persons, int floors,
            double hs, double hn, double perim, double wwr, double ti, String ori,
            double n1, double openN, double openT, double n2, double sens, double light) {
        ZoneInput z = new ZoneInput();
        z.setZoneId(id);
        z.setName(name);
        z.setAreaM2(area);
        z.setPersons(persons);
        z.setFloors(floors);
        z.setStructHeightM(hs);
        z.setNetHeightM(hn);
        z.setPerimeterM(perim);
        z.setWwr(wwr);
        z.setIndoorTempC(ti);
        z.setOrientation(ori);
        InfiltrationInput inf = new InfiltrationInput();
        inf.setN1(n1);
        inf.setOpenPerHour(openN);
        inf.setOpenMinutes(openT);
        inf.setN2(n2);
        z.setInfil(inf);
        GainsInput gn = new GainsInput();
        gn.setSensibleWPerPerson(sens);
        gn.setLightingWPerM2(light);
        z.setGains(gn);
        return z;
    }

    @Test
    public void testExcelGoldenBenchmark() {
        HeatLoadConfig cfg = buildExcelGoldenConfig();
        HeatLoadResult res = calculator.calculate(cfg, "tester");
        ScenarioResult sr = res.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);

        Assertions.assertTrue(sr.getChecks().isCanSaveAndExport());
        Assertions.assertTrue(sr.getChecks().isAreaAligned());
        Assertions.assertTrue(sr.getChecks().isPersonsAligned());
        Assertions.assertEquals(5, sr.getZones().size());

        // 逐热区精确比对 Excel 结果汇总表（误差 <= 0.05 kW）
        assertZone(sr.getZones().get(0), "教学楼", 189.8, 131.8, 321.5, 47.6, 0.0);
        assertZone(sr.getZones().get(1), "综合办公", 228.9, 176.3, 405.2, 43.6, 0.0);
        assertZone(sr.getZones().get(2), "宿舍", 140.9, 68.4, 209.3, 36.4, 0.0);
        assertZone(sr.getZones().get(3), "餐厅", 74.9, 82.2, 157.1, 49.1, 0.0);
        assertZone(sr.getZones().get(4), "体育馆", 121.1, 123.3, 244.4, 71.9, 0.10);

        // 全项目合计核对
        TotalsResult tot = sr.getTotals();
        Assertions.assertEquals(755.56, tot.getEnvelopeKw(), 0.05);
        Assertions.assertEquals(581.94, tot.getInfiltrationKw(), 0.05);
        Assertions.assertEquals(1337.50, tot.getDesignLoadKw(), 0.05);
        Assertions.assertEquals(47.10, tot.getHeatIndexWm2(), 0.05);
        Assertions.assertEquals(18.29, tot.getWeightedIndoorTempC(), 0.05);
        Assertions.assertEquals(20.49, tot.getInfiltrationWm2(), 0.05);
        Assertions.assertEquals(183.96, tot.getByPart().get("wall"), 0.05);
        Assertions.assertEquals(346.62, tot.getByPart().get("win"), 0.05);
        Assertions.assertEquals(121.14, tot.getByPart().get("roof"), 0.05);
        Assertions.assertEquals(103.84, tot.getByPart().get("floor"), 0.05);
    }

    @Test
    public void testHeightAddOnBoundariesForAllTerminals() {
        Assertions.assertEquals(0.0, HeatLoadEnums.Terminal.RADIATOR.computeHeightAddRate(4.0), 1e-6);
        Assertions.assertEquals(0.01, HeatLoadEnums.Terminal.RADIATOR.computeHeightAddRate(4.5), 1e-6);
        Assertions.assertEquals(0.10, HeatLoadEnums.Terminal.RADIATOR.computeHeightAddRate(9.0), 1e-6);
        Assertions.assertEquals(0.15, HeatLoadEnums.Terminal.RADIATOR.computeHeightAddRate(13.0), 1e-6);
        Assertions.assertEquals(0.15, HeatLoadEnums.Terminal.FAN_COIL.computeHeightAddRate(13.0), 1e-6);

        Assertions.assertEquals(0.0, HeatLoadEnums.Terminal.FLOOR_RADIANT.computeHeightAddRate(4.0), 1e-6);
        Assertions.assertEquals(0.005, HeatLoadEnums.Terminal.FLOOR_RADIANT.computeHeightAddRate(4.5), 1e-6);
        Assertions.assertEquals(0.05, HeatLoadEnums.Terminal.FLOOR_RADIANT.computeHeightAddRate(9.0), 1e-6);
        Assertions.assertEquals(0.08, HeatLoadEnums.Terminal.FLOOR_RADIANT.computeHeightAddRate(13.0), 1e-6);
    }

    @Test
    public void testDaytimeGainsAndPersonsAlignmentRule() {
        HeatLoadConfig cfg = buildExcelGoldenConfig();
        ScenarioConfig sc = cfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);

        // 不计入得热时，人数不一致也不阻断保存
        sc.getGlobal().setTotalPersons(999);
        sc.getGlobal().setIncludeGains(false);
        ScenarioResult srOff = calculator.calculate(cfg, "t").getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
        Assertions.assertTrue(srOff.getChecks().isCanSaveAndExport());
        Assertions.assertNull(srOff.getZones().get(0).getDayNetLoadKw());

        // 开启计入得热时，人数不一致会阻断保存，但仍实时计算白天净负荷
        sc.getGlobal().setIncludeGains(true);
        ScenarioResult srOnMismatch = calculator.calculate(cfg, "t").getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
        Assertions.assertFalse(srOnMismatch.getChecks().isCanSaveAndExport());
        ZoneResult edu = srOnMismatch.getZones().get(0);
        // 教学楼：人员 1000*70/1000 = 70 kW，照明 6753*8/1000 = 54.024 kW，太阳 1682.0232*200/1000 = 336.4046 kW
        Assertions.assertEquals(70.0, edu.getPeopleKw(), 0.05);
        Assertions.assertEquals(54.02, edu.getLightingKw(), 0.05);
        Assertions.assertEquals(336.40, edu.getSolarKw(), 0.05);
        Assertions.assertEquals(edu.getDesignLoadKw() - 70.0 - 54.024 - 336.4046, edu.getDayNetLoadKw(), 0.1);
    }

    @Test
    public void testIncompleteZonePartialCalcAndAreaAlignmentBlock() {
        HeatLoadConfig cfg = buildExcelGoldenConfig();
        ScenarioConfig sc = cfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
        // 模拟缺失外墙周长（留空待手填）
        sc.getZones().get(4).setPerimeterM(null);
        ScenarioResult sr = calculator.calculate(cfg, "t").getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);

        Assertions.assertFalse(sr.getChecks().isCanSaveAndExport());
        Assertions.assertEquals(1, sr.getChecks().getIncompleteZoneCount());
        Assertions.assertTrue(sr.getZones().get(4).isIncomplete());
        Assertions.assertTrue(sr.getZones().get(4).getMissingFields().contains("perimeterM"));
        // 其余 4 个已填齐热区依然正常出数
        Assertions.assertFalse(sr.getZones().get(0).isIncomplete());
        Assertions.assertEquals(321.5, sr.getZones().get(0).getDesignLoadKw(), 0.1);

        // 补齐周长但改动顶部面积使面积不对齐 -> 仍出结果，但禁止保存导出
        sc.getZones().get(4).setPerimeterM(233.6);
        sc.getGlobal().setTotalAreaM2(30000.0);
        ScenarioResult srAreaBad = calculator.calculate(cfg, "t").getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
        Assertions.assertFalse(srAreaBad.getChecks().isAreaAligned());
        Assertions.assertFalse(srAreaBad.getChecks().isCanSaveAndExport());
        Assertions.assertEquals(1337.5, srAreaBad.getTotals().getDesignLoadKw(), 0.1);
    }

    @Test
    public void testDualScenarioComparison() {
        HeatLoadConfig cfg = buildExcelGoldenConfig();
        // 现状改为老旧 1980-2005，对比工况为 2015年后节能65%
        ScenarioConfig base = cfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
        base.getGlobal().setEra("Y1980_2005");

        ScenarioConfig retro = buildExcelGoldenConfig().getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
        retro.setLabel("节能改造后工况");
        retro.getGlobal().setEra("Y2015_PLUS");

        cfg.setRetrofitEnabled(true);
        cfg.setActiveScenario(HeatLoadEnums.SCENARIO_RETROFIT);
        cfg.getScenarios().put(HeatLoadEnums.SCENARIO_RETROFIT, retro);

        HeatLoadResult res = calculator.calculate(cfg, "tester");
        Assertions.assertNotNull(res.getComparison());
        Assertions.assertTrue(res.getComparison().getSavedLoadKw() > 300.0);
        Assertions.assertTrue(res.getComparison().getSavedLoadPct() > 15.0);
        Assertions.assertEquals(HeatLoadEnums.SCENARIO_RETROFIT, res.getActiveScenario());
        Assertions.assertEquals(1337.5, res.getEffectiveSummary().getDesignLoadKw(), 0.1);
    }

    @Test
    public void testJacksonCamelCaseForUOverriddenAndNTotal() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
        EnvelopePartInput part = om.readValue("{\"tier\":\"节能65%构造\",\"u\":0.99,\"k\":1.0,\"uOverridden\":true}", EnvelopePartInput.class);
        Assertions.assertTrue(part.isUOverridden());
        Assertions.assertEquals(0.99, part.getU(), 1e-6);
        String partJson = om.writeValueAsString(part);
        Assertions.assertTrue(partJson.contains("\"uOverridden\":true"), "应序列化为 uOverridden: " + partJson);

        HeatLoadConfig cfg = buildExcelGoldenConfig();
        cfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE).getZones().get(0).getEnvelope().setWall(part);
        HeatLoadResult res = calculator.calculate(cfg, "tester");
        String resJson = om.writeValueAsString(res);
        Assertions.assertTrue(resJson.contains("\"nTotal\":0.5"), "应序列化为 nTotal: " + resJson);
        // 教学楼外墙 U 覆写为 0.99 应真正生效（不再被回退成 0.45）
        Assertions.assertEquals(0.99, res.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE)
                .getZones().get(0).getFaces().get(0).getU(), 1e-6);
    }

    private static void assertZone(ZoneResult z, String name, double env, double inf, double tot, double idx, double hr) {
        Assertions.assertEquals(name, z.getName());
        Assertions.assertEquals(env, z.getEnvelopeKw(), 0.06);
        Assertions.assertEquals(inf, z.getInfiltrationKw(), 0.06);
        Assertions.assertEquals(tot, z.getDesignLoadKw(), 0.06);
        Assertions.assertEquals(idx, z.getHeatIndexWm2(), 0.06);
        Assertions.assertEquals(hr, z.getHeightAddRate(), 1e-4);
    }
}
