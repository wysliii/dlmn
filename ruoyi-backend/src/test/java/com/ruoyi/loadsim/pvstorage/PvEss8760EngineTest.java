package com.ruoyi.loadsim.pvstorage;

import com.ruoyi.loadsim.pvstorage.domain.*;
import com.ruoyi.loadsim.pvstorage.service.engine.PvEss8760EngineService;
import com.ruoyi.loadsim.pvstorage.service.provider.HourlySeriesProviderRegistry;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.CategorizedDatasetService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.loadsim.service.ProjectSharedContextService;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.*;

/**
 * 光伏+储能+多源负荷 8760 仿真引擎与 365 天外推校验测试
 */
@SpringBootTest
@ActiveProfiles("h2")
public class PvEss8760EngineTest {

    @Autowired
    private PvEss8760EngineService engineService;

    @Autowired
    private CalendarService calendarService;

    @Autowired
    private HourlySeriesProviderRegistry providerRegistry;

    @Autowired
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired
    private CategorizedDatasetService categorizedDatasetService;

    @Autowired
    private ProjectSharedContextService sharedContextService;

    @Test
    public void testHeatPump12PeriodStrategyAnd365Consistency() {
        Map<LocalDate, String> cal = calendarService.ensureAndGetYearCalendarMap(2026);
        TouTariffConfig tariff = TouTariffConfig.createDefault();
        HeatPumpStrategyConfig hp = HeatPumpStrategyConfig.createDefault();

        // 校验 4.3 节公式 54 + 50 * N 与典型日小时功率
        Assertions.assertEquals(304.0, hp.getHourlyPower(LocalDate.of(2026, 1, 5), true, 0), 1e-6);   // 严寒工作日 00:00 (5台)
        Assertions.assertEquals(354.0, hp.getHourlyPower(LocalDate.of(2026, 1, 5), true, 12), 1e-6);  // 严寒工作日 12:00 (6台)
        Assertions.assertEquals(254.0, hp.getHourlyPower(LocalDate.of(2026, 1, 1), false, 0), 1e-6);  // 严寒非工作日 00:00 (4台)
        Assertions.assertEquals(0.0, hp.getHourlyPower(LocalDate.of(2026, 5, 1), true, 12), 1e-6);    // 春季过渡停机
        Assertions.assertEquals(304.0, hp.getHourlyPower(LocalDate.of(2026, 7, 15), true, 13), 1e-6); // 盛夏制冷工作日 13:00 (5台)
        Assertions.assertEquals(0.0, hp.getHourlyPower(LocalDate.of(2026, 7, 18), false, 13), 1e-6);  // 盛夏制冷非工作日 停机

        PvStorageSimulationResult.HeatPump365Result res = engineService.computeHeatPump365(2026, cal, tariff, hp);
        Assertions.assertEquals(12, res.getPeriodSummaries().size());
        Assertions.assertEquals(365, res.getDaily365Rows().size());
        Assertions.assertEquals(1025226.00, res.getAnnualTotalKwh(), 0.01);
        Assertions.assertEquals(468694.11, res.getAnnualTotalCostYuan(), 0.01);
        Assertions.assertEquals(res.getAnnualTotalCostYuan() / res.getAnnualTotalKwh(), res.getAvgPriceYuanPerKwh(), 1e-6);
    }

    @Test
    public void testEngine1EnergyBalanceAndEssDispatch() {
        PvStorageSimulationRequest req = new PvStorageSimulationRequest();
        req.setProjectId(1L);
        req.setSimYear(2026);
        req.setEssMaxCapacity(800.0);
        req.setEssMinReserve(0.0);
        req.setEssInitSocKwh(20.0);
        req.setEssMaxChargePower(400.0);
        req.setEssMaxDischargePower(400.0);
        req.setEssChargeEff(0.95);
        req.setEssDischargeEff(0.92);
        req.setTransformerPower(1152.0);
        req.setPvInstalledCap(187.0);
        req.setPvBaseCapRef(187.0);
        req.setReturnAllHourly(true);

        req.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        req.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        req.setPvBaselineSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));

        PvStorageSimulationResult res = engineService.simulate(req);
        Assertions.assertEquals(8760, res.getTotalHours());
        Assertions.assertEquals(8760, res.getHourlyRows().size());

        // 校验逐时能量平衡与 SOC 边界
        for (PvStorageHourlyRow row : res.getHourlyRows()) {
            Assertions.assertTrue(row.getCurrentSocKwh() >= -1e-6 && row.getCurrentSocKwh() <= 800.0 + 1e-6);
            Assertions.assertEquals(row.getBaseLoad() + row.getHeatPumpLoad() + row.getOtherLoad(), row.getTotalLoad(), 1e-6);
            Assertions.assertEquals(row.getPvDirectToLoad() + row.getPvToEssCharge() + row.getPvCurtailment(), row.getPvPower(), 1e-6);
            Assertions.assertEquals(row.getPvToEssCharge() + row.getGridToEssCharge(), row.getTotalEssCharge(), 1e-6);
            if (row.getTotalEssCharge() > 1e-6) {
                Assertions.assertEquals(0.0, row.getPeakArbitrageEssDischarge(), 1e-6);
            }
        }

        // 热泵 8760 汇总应与 365 天策略表 100% 一致
        Assertions.assertEquals(res.getHeatPump365().getAnnualTotalKwh(), res.getKpi().getTotalHeatPumpKwh(), 0.01);
        Assertions.assertEquals(res.getHeatPump365().getAnnualTotalCostYuan(), res.getKpi().getTotalHeatPumpCostYuan(), 0.01);

        // 验证无储能模式 (AB2 = 0) 弃光与网购电平衡
        req.setEssMaxCapacity(0.0);
        PvStorageSimulationResult noEss = engineService.simulate(req);
        Assertions.assertEquals(0.0, noEss.getKpi().getTotalEssChargeKwh(), 1e-6);
        Assertions.assertEquals(0.0, noEss.getKpi().getTotalEssDischargeKwh(), 1e-6);
        Assertions.assertEquals(0.0, noEss.getKpi().getTotalEssRevenueYuan(), 1e-6);
    }

    @Test
    public void testSampleDaysExtrapolate365AndProviders() throws Exception {
        // 1. 校验数据源注册中心
        Map<String, Object> ds = providerRegistry.describeAvailableDataSources(1L);
        Assertions.assertNotNull(ds.get("categories"));

        // 2. 构造样本日，验证 365 天外推映射与 2026 节假日日历
        PvStorageSimulationRequest req = new PvStorageSimulationRequest();
        req.setSimYear(2026);
        List<String> ts = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            ts.add(String.format("2026-01-01 %02d:00:00", h)); // 元旦非工作日
        }
        for (int h = 0; h < 24; h++) {
            ts.add(String.format("2026-01-05 %02d:00:00", h)); // 周一工作日
        }
        req.setTimestamps(ts);
        req.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        req.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("PENDING_ZERO"));
        req.setPvBaselineSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));

        PvStorageSimulationResult res = engineService.simulate(req);
        Assertions.assertEquals(48, res.getTotalHours());
        Assertions.assertEquals(2, res.getExtrapolation365().getSampleDayCount());
        Assertions.assertEquals(365, res.getExtrapolation365().getDaily365Rows().size());
        Assertions.assertTrue(res.getExtrapolation365().getAnnualExtrapolatedPvRev() > 0);
        Assertions.assertEquals(0.0, res.getKpi().getTotalHeatPumpKwh(), 1e-6);

        // 3. 校验 Excel 导出字节流非空
        byte[] xlsx = engineService.exportExcel(req);
        Assertions.assertTrue(xlsx.length > 1000);
    }

    @Test
    public void testImportSeriesByRow() throws Exception {
        // 1. 纯数值按行粘贴
        Map<String, Object> r1 = engineService.parseImportedSeries(null, "100.5\n204\n304.0\n");
        Assertions.assertEquals(3, r1.get("count"));

        // 2. 带含空格时间戳 + 逗号分隔（无表头）
        Map<String, Object> r2 = engineService.parseImportedSeries(null,
                "2026-01-01 00:00:00, 304\n2026-01-01 01:00:00, 254\n");
        Assertions.assertEquals(2, r2.get("count"));
        Assertions.assertEquals(2, ((List<?>) r2.get("timestamps")).size());

        // 3. 带中文表头 + 逗号分隔
        Map<String, Object> r3 = engineService.parseImportedSeries(null,
                "时间戳,热泵负荷(kW),日常负荷(kW)\n2026-01-01 00:00:00,304,58.5\n2026-01-01 01:00:00,254,55.2\n");
        Assertions.assertEquals(2, r3.get("count"));
        @SuppressWarnings("unchecked")
        Map<String, List<Double>> cols = (Map<String, List<Double>>) r3.get("columns");
        Assertions.assertEquals(2, cols.size());
        Assertions.assertEquals(304.0, cols.get("热泵负荷(kW)").get(0), 1e-6);
        Assertions.assertEquals(58.5, cols.get("日常负荷(kW)").get(0), 1e-6);
    }

    @Test
    public void testFixedTariffModeForSchool() {
        PvStorageSimulationRequest req = new PvStorageSimulationRequest();
        req.setProjectId(1L);
        req.setSimYear(2026);
        req.setEssMaxCapacity(800.0);
        req.setEssMaxChargePower(400.0);
        req.setEssMaxDischargePower(400.0);
        req.setReturnAllHourly(true);

        TouTariffConfig fixedTariff = TouTariffConfig.createDefault();
        fixedTariff.setPricingMode("FIXED");
        fixedTariff.setFixedPrice(0.52);
        req.setTariffConfig(fixedTariff);

        req.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        req.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        req.setPvBaselineSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));

        PvStorageSimulationResult res = engineService.simulate(req);
        Assertions.assertEquals("FIXED", res.getAppliedTariffConfig().getPricingMode());
        for (PvStorageHourlyRow row : res.getHourlyRows()) {
            Assertions.assertEquals(0.52, row.getTariff(), 1e-6);
            Assertions.assertEquals(0, row.getPeakFlag());
            Assertions.assertEquals("固定", row.getPeriodType());
            Assertions.assertEquals(0.0, row.getGridToEssCharge(), 1e-6);
            Assertions.assertEquals(0.0, row.getPeakArbitrageEssDischarge(), 1e-6);
        }
        Assertions.assertEquals(0.52, res.getHeatPump365().getAvgPriceYuanPerKwh(), 1e-6);
    }

    @Test
    public void testPvEssBillingAccountingModesAndArbitrageSpreadGuard() {
        // Construct a 24-hour day (2026-01-05) with daytime PV surplus and evening peak load
        List<String> ts = new ArrayList<>();
        List<Double> baseLoad = new ArrayList<>();
        List<Double> hpLoad = new ArrayList<>();
        List<Double> pvSeries = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            ts.add(String.format("2026-01-05 %02d:00:00", h));
            hpLoad.add(0.0);
            if (h >= 10 && h <= 14) {
                baseLoad.add(50.0);
                pvSeries.add(350.0); // creates surplus PV to charge ESS
            } else if (h >= 17 && h <= 21) {
                baseLoad.add(320.0); // evening peak triggers ESS discharge
                pvSeries.add(0.0);
            } else {
                baseLoad.add(40.0);
                pvSeries.add(0.0);
            }
        }

        PvStorageSimulationRequest req = new PvStorageSimulationRequest();
        req.setProjectId(1L);
        req.setSimYear(2026);
        req.setTimestamps(ts);
        req.setEssMaxCapacity(1600.0);
        req.setEssMinReserve(0.0);
        req.setEssInitSocKwh(0.0);
        req.setEssMaxChargePower(150.0);
        req.setEssMaxDischargePower(400.0);
        req.setEssChargeEff(0.95);
        req.setEssDischargeEff(0.92);
        req.setPvInstalledCap(187.0);
        req.setPvBaseCapRef(187.0);
        req.setReturnAllHourly(true);

        PvStorageSimulationRequest.SourceConfig baseSrc = new PvStorageSimulationRequest.SourceConfig("FILE_UPLOAD");
        baseSrc.setCustomSeries(baseLoad);
        req.setBaseLoadSource(baseSrc);

        PvStorageSimulationRequest.SourceConfig hpSrc = new PvStorageSimulationRequest.SourceConfig("FILE_UPLOAD");
        hpSrc.setCustomSeries(hpLoad);
        req.setHeatPumpSource(hpSrc);

        PvStorageSimulationRequest.SourceConfig pvSrc = new PvStorageSimulationRequest.SourceConfig("FILE_UPLOAD");
        pvSrc.setCustomSeries(pvSeries);
        req.setPvBaselineSource(pvSrc);

        // 1. MARGINAL mode (default)
        req.setAccountingMode("MARGINAL");
        PvStorageSimulationResult marginalRes = engineService.simulate(req);
        PvStorageSimulationResult.KpiSummary mKpi = marginalRes.getKpi();
        Assertions.assertEquals("MARGINAL", mKpi.getAccountingMode());
        Assertions.assertTrue(mKpi.getTotalPvToEssKwh() > 100.0);
        Assertions.assertTrue(mKpi.getTotalEssDischargeKwh() > 0.0);
        Assertions.assertEquals(0.0, mKpi.getAccountingOverlapDeltaYuan(), 1e-4);
        Assertions.assertEquals(mKpi.getActualTotalSavingsYuan(), mKpi.getCombinedAccountedRevenueYuan(), 1e-4);
        Assertions.assertEquals(mKpi.getActualTotalSavingsYuan(),
                mKpi.getTotalPvRevenueYuan() + mKpi.getTotalEssRevenueYuan(), 1e-4);
        Assertions.assertEquals(mKpi.getActualTotalSavingsYuan(),
                mKpi.getBaselineGridCostYuan() - mKpi.getActualGridCostYuan(), 1e-4);
        for (PvStorageHourlyRow row : marginalRes.getHourlyRows()) {
            Assertions.assertEquals(row.getActualBillSavedYuan(),
                    row.getBaselineGridCostYuan() - row.getActualGridCostYuan(), 1e-6);
        }
        Assertions.assertNotNull(marginalRes.getBillingBreakdown());
        Assertions.assertFalse(marginalRes.getBillingBreakdown().getSampleSteps().isEmpty());
        Assertions.assertFalse(marginalRes.getBillingBreakdown().getAccountingNotes().isEmpty());

        // 2. EXCEL_TRANSFER mode
        req.setAccountingMode("EXCEL_TRANSFER");
        PvStorageSimulationResult transferRes = engineService.simulate(req);
        PvStorageSimulationResult.KpiSummary tKpi = transferRes.getKpi();
        Assertions.assertEquals("EXCEL_TRANSFER", tKpi.getAccountingMode());
        Assertions.assertEquals(0.0, tKpi.getAccountingOverlapDeltaYuan(), 1e-4);
        Assertions.assertEquals(tKpi.getActualTotalSavingsYuan(),
                tKpi.getTotalPvRevenueYuan() + tKpi.getTotalEssRevenueYuan(), 1e-4);
        Assertions.assertTrue(tKpi.getTotalPvRevenueYuan() > mKpi.getTotalPvRevenueYuan());
        Assertions.assertEquals(mKpi.getTotalPvRevenueYuan() + tKpi.getPvTransferToEssValueYuan(),
                tKpi.getTotalPvRevenueYuan(), 1e-4);

        // 3. EXCEL_8760_GROSS mode (surplus PV M*C double-counted by both PV and ESS)
        req.setAccountingMode("EXCEL_8760_GROSS");
        PvStorageSimulationResult grossRes = engineService.simulate(req);
        PvStorageSimulationResult.KpiSummary gKpi = grossRes.getKpi();
        Assertions.assertEquals("EXCEL_8760_GROSS", gKpi.getAccountingMode());
        Assertions.assertTrue(gKpi.getAccountingOverlapDeltaYuan() > 0.0);
        Assertions.assertEquals(gKpi.getPvTransferToEssValueYuan(), gKpi.getAccountingOverlapDeltaYuan(), 1e-4);
        Assertions.assertEquals(gKpi.getCombinedAccountedRevenueYuan() - gKpi.getActualTotalSavingsYuan(),
                gKpi.getAccountingOverlapDeltaYuan(), 1e-4);

        // 4. FIXED tariff: MARGINAL gives positive ESS value when discharging stored curtailed PV;
        // EXCEL_TRANSFER shows round-trip efficiency loss as negative ESS revenue
        // Lower transformer limit to 200 kW so evening 320 kW load triggers overload discharge P even without TOU arbitrage Q
        req.setTransformerPower(200.0);
        TouTariffConfig fixedTariff = TouTariffConfig.createDefault();
        fixedTariff.setPricingMode("FIXED");
        fixedTariff.setFixedPrice(0.55);
        req.setTariffConfig(fixedTariff);

        req.setAccountingMode("MARGINAL");
        PvStorageSimulationResult fixedMarginal = engineService.simulate(req);
        Assertions.assertTrue(fixedMarginal.getKpi().getTotalEssRevenueYuan() > 0.0);
        Assertions.assertEquals(fixedMarginal.getKpi().getActualTotalSavingsYuan(),
                fixedMarginal.getKpi().getCombinedAccountedRevenueYuan(), 1e-4);

        req.setAccountingMode("EXCEL_TRANSFER");
        PvStorageSimulationResult fixedTransfer = engineService.simulate(req);
        Assertions.assertTrue(fixedTransfer.getKpi().getTotalEssRevenueYuan() < 0.0);
        Assertions.assertEquals(fixedTransfer.getKpi().getActualTotalSavingsYuan(),
                fixedTransfer.getKpi().getCombinedAccountedRevenueYuan(), 1e-4);

        // 5. Arbitrage profitability guard under TOU when round-trip efficiency cannot beat peak/valley spread
        req.setTransformerPower(1152.0);
        req.setTariffConfig(TouTariffConfig.createDefault());
        req.setAccountingMode("MARGINAL");
        req.setEssChargeEff(0.1);
        req.setEssDischargeEff(0.1); // 1% RTE requires 100x peak/valley spread, so grid valley charge must block
        PvStorageSimulationResult blockedRes = engineService.simulate(req);
        Assertions.assertEquals(0.0, blockedRes.getKpi().getTotalGridToEssKwh(), 1e-6);
        Assertions.assertTrue(blockedRes.getBillingBreakdown().getArbitrageBlockedHours() > 0);

        // 6. Non-contiguous sample days reset SOC to initialBoundedSoc instead of leaking across months
        List<String> nonContigTs = new ArrayList<>();
        List<Double> nonContigLoad = new ArrayList<>();
        List<Double> nonContigHp = new ArrayList<>();
        List<Double> nonContigPv = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            nonContigTs.add(String.format("2026-01-01 %02d:00:00", h));
            nonContigLoad.add(0.0);
            nonContigHp.add(0.0);
            nonContigPv.add(h >= 11 && h <= 13 ? 200.0 : 0.0); // charges SOC well above 123 kWh on Jan 1
        }
        for (int h = 0; h < 24; h++) {
            nonContigTs.add(String.format("2026-07-15 %02d:00:00", h)); // non-contiguous jump (+195 days)
            nonContigLoad.add(0.0);
            nonContigHp.add(0.0);
            nonContigPv.add(0.0);
        }
        PvStorageSimulationRequest socResetReq = new PvStorageSimulationRequest();
        socResetReq.setProjectId(1L);
        socResetReq.setSimYear(2026);
        socResetReq.setTimestamps(nonContigTs);
        socResetReq.setEssMaxCapacity(800.0);
        socResetReq.setEssMinReserve(0.0);
        socResetReq.setEssInitSocKwh(123.0);
        socResetReq.setEssChargeEff(0.95);
        socResetReq.setEssDischargeEff(0.92);
        socResetReq.setTariffConfig(fixedTariff);
        socResetReq.setReturnAllHourly(true);
        PvStorageSimulationRequest.SourceConfig ncBase = new PvStorageSimulationRequest.SourceConfig("FILE_UPLOAD");
        ncBase.setCustomSeries(nonContigLoad);
        socResetReq.setBaseLoadSource(ncBase);
        PvStorageSimulationRequest.SourceConfig ncHp = new PvStorageSimulationRequest.SourceConfig("FILE_UPLOAD");
        ncHp.setCustomSeries(nonContigHp);
        socResetReq.setHeatPumpSource(ncHp);
        PvStorageSimulationRequest.SourceConfig ncPv = new PvStorageSimulationRequest.SourceConfig("FILE_UPLOAD");
        ncPv.setCustomSeries(nonContigPv);
        socResetReq.setPvBaselineSource(ncPv);

        PvStorageSimulationResult socResetRes = engineService.simulate(socResetReq);
        Assertions.assertTrue(socResetRes.getHourlyRows().get(23).getCurrentSocKwh() > 123.0);
        Assertions.assertEquals(123.0, socResetRes.getHourlyRows().get(24).getCurrentSocKwh(), 1e-6);
    }

    @Test
    public void testPvEquivalentHoursAndPreviewCalibration() {
        // 1. 验证 8760 完整仿真中的实际装机与基准等效利用小时数
        PvStorageSimulationRequest req = new PvStorageSimulationRequest();
        req.setProjectId(1L);
        req.setSimYear(2026);
        req.setPvInstalledCap(187.0);
        req.setPvBaseCapRef(187.0);
        req.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        req.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        req.setPvBaselineSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));

        PvStorageSimulationResult res = engineService.simulate(req);
        // 内置 187kWp 基准 8760 全年总电量约 213,055.67 kWh，等效利用时长约为 1,139.34 h
        Assertions.assertEquals(1139.34, res.getKpi().getPvEquivalentHours(), 0.5);
        Assertions.assertEquals(1139.34, res.getKpi().getPvBaselineEquivalentHours(), 0.5);

        // 2. 扩容到 374 kWp (2倍装机)，实际等效利用小时数依然保持 1,139.34 h
        req.setPvInstalledCap(374.0);
        PvStorageSimulationResult res2 = engineService.simulate(req);
        Assertions.assertEquals(1139.34, res2.getKpi().getPvEquivalentHours(), 0.5);
        Assertions.assertEquals(1139.34, res2.getKpi().getPvBaselineEquivalentHours(), 0.5);
        Assertions.assertEquals(res.getKpi().getTotalPvGenKwh() * 2.0, res2.getKpi().getTotalPvGenKwh(), 1.0);

        // 3. 验证显式目标年发电量等比例校准后的等效利用小时数
        PvStorageSimulationRequest calibReq = new PvStorageSimulationRequest();
        calibReq.setProjectId(1L);
        calibReq.setSimYear(2026);
        calibReq.setPvInstalledCap(187.0);
        calibReq.setPvBaseCapRef(187.0);
        calibReq.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        calibReq.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        PvStorageSimulationRequest.SourceConfig pvCalibSrc = new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY");
        pvCalibSrc.setTargetAnnualEnergyKwh(200000.0);
        calibReq.setPvBaselineSource(pvCalibSrc);
        PvStorageSimulationResult resCalib = engineService.simulate(calibReq);
        double expectedCalibHours = 200000.0 / 187.0; // 1069.52 h
        Assertions.assertEquals(200000.0, resCalib.getKpi().getTotalPvGenKwh(), 1.0);
        Assertions.assertEquals(expectedCalibHours, resCalib.getKpi().getPvBaselineEquivalentHours(), 0.1);
    }

    @Test
    public void testUpstream8760AndHeatPumpSharedContextLinkage() {
        long testPid = 1L;
        Long createdHpDatasetId = null;
        try {
            // 1. 保存项目热泵 12 时段策略，并验证引擎在 req.heatPumpConfig 为空时自动继承
            HeatPumpStrategyConfig customHp = HeatPumpStrategyConfig.createDefault();
            customHp.setPumpBasePower(20.0);
            customHp.setUnitPower(25.0);
            Map<String, Object> hpPayload = new LinkedHashMap<>();
            hpPayload.put("simYear", 2026);
            hpPayload.put("hpConfig", customHp);
            Map<String, Object> hpResSummary = new LinkedHashMap<>();
            hpResSummary.put("annualTotalKwh", 480000.0);
            hpResSummary.put("annualTotalCostYuan", 220000.0);
            moduleConfigService.savePayload(testPid, "HEAT_PUMP_CONFIG", hpPayload, hpResSummary, "test");

            PvStorageSimulationRequest strategyReq = new PvStorageSimulationRequest();
            strategyReq.setProjectId(testPid);
            strategyReq.setSimYear(2026);
            strategyReq.setPvInstalledCap(187.0);
            strategyReq.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
            strategyReq.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("EXISTING_SERVICE"));
            strategyReq.setPvBaselineSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
            PvStorageSimulationResult strategyRes = engineService.simulate(strategyReq);
            Assertions.assertEquals(8760, strategyRes.getTotalHours());
            // 自定义泵功 20 + 单机 25 明显小于默认 54 + 50 (1,025,226 kWh)
            Assertions.assertTrue(strategyRes.getKpi().getTotalHeatPumpKwh() < 600000.0,
                    "应自动采用项目保存的 HEAT_PUMP_CONFIG 策略");

            // 2. 入库一条 24 点热泵负荷数据集（模拟未来 8760/时序热泵入库），验证优先于策略生效且透传共享上下文
            List<Double> constantHp24 = Collections.nCopies(24, 100.0);
            com.ruoyi.loadsim.domain.LoadCategorizedDataset hpDs = categorizedDatasetService.saveDataset(
                    testPid,
                    com.ruoyi.loadsim.domain.LoadCategorizedDataset.CAT_HEAT_PUMP,
                    "测试热泵8760联动曲线",
                    "hp_test.csv",
                    "kW",
                    1.0,
                    null,
                    "test linkage",
                    true,
                    constantHp24,
                    null);
            createdHpDatasetId = hpDs.getDatasetId();

            PvStorageSimulationRequest dsReq = new PvStorageSimulationRequest();
            dsReq.setProjectId(testPid);
            dsReq.setSimYear(2026);
            dsReq.setPvInstalledCap(187.0);
            dsReq.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
            PvStorageSimulationRequest.SourceConfig hpSrc = new PvStorageSimulationRequest.SourceConfig("EXISTING_SERVICE");
            hpSrc.setDatasetId(createdHpDatasetId);
            dsReq.setHeatPumpSource(hpSrc);
            dsReq.setPvBaselineSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
            PvStorageSimulationResult dsRes = engineService.simulate(dsReq);
            Assertions.assertEquals(876000.0, dsRes.getKpi().getTotalHeatPumpKwh(), 1.0,
                    "E列 EXISTING_SERVICE 绑定热泵数据集后应严格按 100kW × 8760h = 876,000 kWh 计算");

            // 3. 验证 ProjectSharedContextService 已移除 builtinCurves 并暴露完整 heatPump 联动摘要
            Map<String, Object> ctx = sharedContextService.getSharedContext(testPid);
            Assertions.assertFalse(ctx.containsKey("builtinCurves"), "共享上下文不应再包含已废弃的 builtinCurves");
            Object hpObj = ctx.get("heatPump");
            Assertions.assertInstanceOf(Map.class, hpObj);
            Map<?, ?> hpCtx = (Map<?, ?>) hpObj;
            Assertions.assertEquals(Boolean.TRUE, hpCtx.get("exists"));
            Assertions.assertEquals(Boolean.TRUE, hpCtx.get("datasetExists"));
            Assertions.assertEquals(Boolean.TRUE, hpCtx.get("strategyExists"));
            Assertions.assertEquals("DATASET_8760", hpCtx.get("readySourceMode"));
            Assertions.assertEquals(createdHpDatasetId, hpCtx.get("activeDatasetId"));
        } finally {
            if (createdHpDatasetId != null) {
                categorizedDatasetService.deleteDataset(createdHpDatasetId);
            }
            com.ruoyi.loadsim.domain.LoadProjectModuleConfig hpEntity =
                    moduleConfigService.getEntity(testPid, "HEAT_PUMP_CONFIG");
            if (hpEntity != null) {
                moduleConfigService.savePayload(testPid, "HEAT_PUMP_CONFIG",
                        Collections.singletonMap("hpConfig", HeatPumpStrategyConfig.createDefault()), null, "test");
            }
        }
    }

    @Test
    public void testExcelTouTariffExactAlignmentAndDefensiveFallback() {
        TouTariffConfig cfg = TouTariffConfig.createDefault();

        // 1. 逐月电价全量精确核对（含尖峰/峰/平/谷/深谷 6 位小数）
        double[][] expectedMonthly = {
                null,
                {0.738361, 0.738361, 0.520625, 0.354121, 0.354121}, // 1月 (大风季)
                {0.749101, 0.749101, 0.527625, 0.358261, 0.358261}, // 2月
                {0.714529, 0.714529, 0.501825, 0.339169, 0.339169}, // 3月
                {0.753281, 0.753281, 0.534525, 0.367241, 0.367241}, // 4月
                {0.749117, 0.749117, 0.525125, 0.353837, 0.353837}, // 5月
                {0.810654, 0.709599, 0.532425, 0.348689, 0.319816}, // 6月 (小风季)
                {0.783184, 0.686041, 0.515725, 0.339101, 0.311346}, // 7月
                {0.791168, 0.691561, 0.516925, 0.335821, 0.307362}, // 8月
                {0.722953, 0.722953, 0.503925, 0.336433, 0.336433}, // 9月
                {0.734773, 0.734773, 0.511325, 0.340453, 0.340453}, // 10月
                {0.709357, 0.709357, 0.495225, 0.331477, 0.331477}, // 11月
                {0.663609, 0.663609, 0.462125, 0.308049, 0.308049}  // 12月
        };

        for (int m = 1; m <= 12; m++) {
            boolean lowWind = (m >= 6 && m <= 8);
            Assertions.assertEquals(lowWind, cfg.isLowWindMonth(m));
            for (int h = 0; h < 24; h++) {
                int expectedFlag;
                if (!lowWind) {
                    if (h < 4) expectedFlag = -1;
                    else if (h < 6) expectedFlag = 0;
                    else if (h < 8) expectedFlag = 1;
                    else if (h < 11) expectedFlag = 0;
                    else if (h < 16) expectedFlag = -1;
                    else if (h < 18) expectedFlag = 0;
                    else if (h < 22) expectedFlag = 1;
                    else expectedFlag = 0;
                } else {
                    if (h < 6) expectedFlag = 0;
                    else if (h < 8) expectedFlag = 1;
                    else if (h < 11) expectedFlag = 0;
                    else if (h < 13) expectedFlag = -1;
                    else if (h < 15) expectedFlag = -2;
                    else if (h < 16) expectedFlag = -1;
                    else if (h < 18) expectedFlag = 0;
                    else if (h < 19) expectedFlag = 1;
                    else if (h < 21) expectedFlag = 2;
                    else if (h < 22) expectedFlag = 1;
                    else expectedFlag = 0;
                }
                int actualFlag = cfg.getPeakFlag(m, h);
                Assertions.assertEquals(expectedFlag, actualFlag, "month=" + m + " hour=" + h);
                int priceIdx = actualFlag == 2 ? 0 : (actualFlag == 1 ? 1 : (actualFlag == 0 ? 2 : (actualFlag == -1 ? 3 : 4)));
                Assertions.assertEquals(expectedMonthly[m][priceIdx], cfg.getTariff(m, actualFlag), 1e-9,
                        "tariff mismatch month=" + m + " hour=" + h);
            }
        }

        // 2. 防御性兜底校验：当传入空的时段数组或空月份表时，不得回退为全平段 0
        TouTariffConfig partial = new TouTariffConfig();
        partial.setLowWindMonths(Collections.emptyList());
        partial.setHighWindHourFlags(new int[0]);
        partial.setLowWindHourFlags(null);
        partial.setMonthlyPrices(Collections.emptyList());

        Assertions.assertEquals(-1, partial.getPeakFlag(1, 12));
        Assertions.assertEquals(0.354121, partial.getTariff(1, -1), 1e-9);
        Assertions.assertEquals(-2, partial.getPeakFlag(7, 13));
        Assertions.assertEquals(0.311346, partial.getTariff(7, -2), 1e-9);
    }

    @Test
    public void testPvRevenueUnitPriceDualDenominatorsAndNoEssExcelFormula() {
        PvStorageSimulationRequest req = new PvStorageSimulationRequest();
        req.setProjectId(1L);
        req.setSimYear(2026);
        req.setEssMaxCapacity(0.0);
        req.setEssMinReserve(0.0);
        req.setEssInitSocKwh(20.0);
        req.setPvInstalledCap(187.0);
        req.setPvBaseCapRef(187.0);
        req.setReturnAllHourly(true);

        req.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        req.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        PvStorageSimulationRequest.SourceConfig pvSrc = new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY");
        pvSrc.setTargetAnnualEnergyKwh(307138.5725);
        req.setPvBaselineSource(pvSrc);

        req.setAccountingMode("MARGINAL");
        PvStorageSimulationResult marginalRes = engineService.simulate(req);
        PvStorageSimulationResult.KpiSummary kpi = marginalRes.getKpi();

        Assertions.assertEquals(307138.5725, kpi.getTotalPvGenKwh(), 1e-2);
        Assertions.assertTrue(kpi.getTotalPvCurtailmentKwh() > 1000.0);
        Assertions.assertEquals(
                kpi.getTotalPvGenKwh() - kpi.getTotalPvCurtailmentKwh(),
                kpi.getTotalPvConsumedKwh(),
                1e-6);

        double sumFullUseRev = 0.0;
        for (PvStorageHourlyRow row : marginalRes.getHourlyRows()) {
            Assertions.assertEquals(
                    row.getBaseLoad() + row.getHeatPumpLoad() + row.getOtherLoad(),
                    row.getTotalLoad(),
                    1e-6);
            double expectedL = Math.min(row.getPvPower(), row.getTotalLoad());
            double expectedM = Math.max(0.0, row.getPvPower() - expectedL);
            Assertions.assertEquals(expectedL, row.getPvDirectToLoad(), 1e-6);
            Assertions.assertEquals(expectedM, row.getPvSurplus(), 1e-6);
            Assertions.assertEquals(0.0, row.getPvToEssCharge(), 1e-6);
            Assertions.assertEquals(expectedM, row.getPvCurtailment(), 1e-6);
            Assertions.assertEquals(
                    (row.getPvPower() - row.getPvCurtailment()) * row.getTariff(),
                    row.getPvHourlyRevenue(),
                    1e-6);
            sumFullUseRev += row.getPvPower() * row.getTariff();
        }

        Assertions.assertEquals(kpi.getTotalPvRevenueYuan() / kpi.getTotalPvGenKwh(), kpi.getPvAvgPriceByGen(), 1e-9);
        Assertions.assertEquals(kpi.getTotalPvRevenueYuan() / kpi.getTotalPvConsumedKwh(), kpi.getPvAvgPriceByConsumed(), 1e-9);
        Assertions.assertEquals(sumFullUseRev, kpi.getPvTheoreticalFullUseRevenueYuan(), 1e-4);
        Assertions.assertEquals(sumFullUseRev / kpi.getTotalPvGenKwh(), kpi.getPvTheoreticalFullUseAvgPrice(), 1e-9);

        // 含中午弃电时，按总发电量分母单价 < 0.40，按实际消纳量分母单价 > 0.40，无弃电理论单价 > 0.40
        Assertions.assertTrue(kpi.getPvAvgPriceByGen() < 0.40, "expected gen unit price < 0.40, got " + kpi.getPvAvgPriceByGen());
        Assertions.assertTrue(kpi.getPvAvgPriceByConsumed() > 0.40, "expected consumed unit price > 0.40, got " + kpi.getPvAvgPriceByConsumed());
        Assertions.assertTrue(kpi.getPvTheoreticalFullUseAvgPrice() > 0.40);

        // 三种分账口径在 E_max=0 时光伏收益与单价应完全一致
        req.setAccountingMode("EXCEL_TRANSFER");
        PvStorageSimulationResult transferRes = engineService.simulate(req);
        Assertions.assertEquals(kpi.getTotalPvRevenueYuan(), transferRes.getKpi().getTotalPvRevenueYuan(), 1e-6);
        Assertions.assertEquals(kpi.getPvAvgPriceByGen(), transferRes.getKpi().getPvAvgPriceByGen(), 1e-9);

        req.setAccountingMode("EXCEL_8760_GROSS");
        PvStorageSimulationResult grossRes = engineService.simulate(req);
        Assertions.assertEquals(kpi.getTotalPvRevenueYuan(), grossRes.getKpi().getTotalPvRevenueYuan(), 1e-6);
        Assertions.assertEquals(kpi.getPvAvgPriceByConsumed(), grossRes.getKpi().getPvAvgPriceByConsumed(), 1e-9);

        // 验证无弃电（大负荷 100% 消纳）场景：总发电单价 == 消纳单价 == 理论100%单价 > 0.40
        PvStorageSimulationRequest fullUseReq = new PvStorageSimulationRequest();
        fullUseReq.setProjectId(1L);
        fullUseReq.setSimYear(2026);
        fullUseReq.setEssMaxCapacity(0.0);
        fullUseReq.setPvInstalledCap(187.0);
        fullUseReq.setPvBaseCapRef(187.0);
        PvStorageSimulationRequest.SourceConfig bigLoad = new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY");
        bigLoad.setScaleFactor(10.0);
        fullUseReq.setBaseLoadSource(bigLoad);
        fullUseReq.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("PENDING_ZERO"));
        fullUseReq.setPvBaselineSource(pvSrc);
        PvStorageSimulationResult fullUseRes = engineService.simulate(fullUseReq);
        Assertions.assertEquals(0.0, fullUseRes.getKpi().getTotalPvCurtailmentKwh(), 1e-6);
        Assertions.assertEquals(fullUseRes.getKpi().getPvAvgPriceByGen(), fullUseRes.getKpi().getPvAvgPriceByConsumed(), 1e-9);
        Assertions.assertEquals(fullUseRes.getKpi().getPvAvgPriceByGen(), fullUseRes.getKpi().getPvTheoreticalFullUseAvgPrice(), 1e-9);
        Assertions.assertTrue(fullUseRes.getKpi().getPvAvgPriceByGen() > 0.40);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testImportSmartColumnSelectionAndMonthDayHourMatching() throws Exception {
        // 1. 多列 CSV 智能识别功率列（不能误选 小时序号/月份/小时）并提取中间时间戳列
        String multiColCsv = "小时序号,时间戳,日期,月份,小时,内置187kWp光伏出力(kW)\n"
                + "1,2026-01-01 00:00:00,2026-01-01,1,0,0.0\n"
                + "2,2026-01-01 08:00:00,2026-01-01,1,8,13.4136\n"
                + "3,2026-01-01 12:00:00,2026-01-01,1,12,57.5993\n";
        Map<String, Object> parsedMulti = engineService.parseImportedSeries(null, multiColCsv);
        Assertions.assertEquals("内置187kWp光伏出力(kW)", parsedMulti.get("selectedColumn"));
        List<Double> multiSeries = (List<Double>) parsedMulti.get("series");
        List<String> multiTs = (List<String>) parsedMulti.get("timestamps");
        Assertions.assertEquals(3, multiSeries.size());
        Assertions.assertEquals(13.4136, multiSeries.get(1), 1e-6);
        Assertions.assertEquals(57.5993, multiSeries.get(2), 1e-6);
        Assertions.assertEquals(3, multiTs.size());
        Assertions.assertEquals("2026-01-01 12:00:00", multiTs.get(2));

        // 2. 分离日期列 + 小时列解析校验（特别防止 2026-01-12 被误判为 1月1日 2点）
        String splitDateHourCsv = "日期,小时,功率(kW)\n"
                + "2026-01-12,8,45.6\n"
                + "2026-07-15,14,120.5\n";
        Map<String, Object> parsedSplit = engineService.parseImportedSeries(null, splitDateHourCsv);
        Assertions.assertEquals("功率(kW)", parsedSplit.get("selectedColumn"));
        List<String> splitTs = (List<String>) parsedSplit.get("timestamps");
        Assertions.assertEquals(2, splitTs.size());
        Assertions.assertEquals("2026-01-12 08:00", splitTs.get(0));
        Assertions.assertEquals(
                Integer.valueOf(1 * 10000 + 12 * 100 + 8),
                com.ruoyi.loadsim.pvstorage.service.provider.SimulationRequestContext.parseMonthDayHourKey(splitTs.get(0)));

        // 3. 原生 Excel (.xlsx) 日期单元格格式化与智能列选择
        byte[] xlsxBytes;
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet("光伏发电功率");
            CellStyle dtStyle = wb.createCellStyle();
            dtStyle.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("m/d h:mm"));
            Row hdr = sh.createRow(0);
            hdr.createCell(0).setCellValue("序号");
            hdr.createCell(1).setCellValue("时间");
            hdr.createCell(2).setCellValue("P_pv(kW)");

            Row r1 = sh.createRow(1);
            r1.createCell(0).setCellValue(1);
            Cell c1 = r1.createCell(1);
            c1.setCellValue(java.time.LocalDateTime.of(2026, 3, 1, 12, 0));
            c1.setCellStyle(dtStyle);
            r1.createCell(2).setCellValue(88.8);

            Row r2 = sh.createRow(2);
            r2.createCell(0).setCellValue(2);
            Cell c2 = r2.createCell(1);
            c2.setCellValue(java.time.LocalDateTime.of(2026, 3, 1, 13, 0));
            c2.setCellStyle(dtStyle);
            r2.createCell(2).setCellValue(99.9);
            wb.write(bos);
            xlsxBytes = bos.toByteArray();
        }
        MockMultipartFile xlsxFile = new MockMultipartFile(
                "file", "pv.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsxBytes);
        Map<String, Object> parsedXlsx = engineService.parseImportedSeries(xlsxFile, null);
        Assertions.assertEquals("P_pv(kW)", parsedXlsx.get("selectedColumn"));
        Assertions.assertEquals(Arrays.asList(88.8, 99.9), parsedXlsx.get("series"));
        List<String> xlsxTs = (List<String>) parsedXlsx.get("timestamps");
        Assertions.assertEquals(2, xlsxTs.size());
        Assertions.assertEquals(
                Integer.valueOf(3 * 10000 + 1 * 100 + 12),
                com.ruoyi.loadsim.pvstorage.service.provider.SimulationRequestContext.parseMonthDayHourKey(xlsxTs.get(0)));

        // 4. 闰年 8784 行（含 2/29）按 月/日 时:00 精确匹配至 2026 年 8760 小时（自动跳过 2/29，不发生 24 小时错位）
        List<String> leapTs = new ArrayList<>(8784);
        List<Double> leapVals = new ArrayList<>(8784);
        LocalDate d = LocalDate.of(2024, 1, 1);
        LocalDate leapEnd = LocalDate.of(2024, 12, 31);
        double expected2026Gen = 0.0;
        while (!d.isAfter(leapEnd)) {
            for (int h = 0; h < 24; h++) {
                leapTs.add(d.getMonthValue() + "/" + d.getDayOfMonth() + " " + h + ":00");
                double val;
                if (d.getMonthValue() == 2 && d.getDayOfMonth() == 29) {
                    val = 777.0; // 闰日特殊值，应被 2026 跳过
                } else if (d.getMonthValue() == 3 && d.getDayOfMonth() == 1 && h == 12) {
                    val = 123.45;
                } else if (d.getMonthValue() == 12 && d.getDayOfMonth() == 31 && h == 23) {
                    val = 67.89;
                } else {
                    val = (h >= 10 && h <= 14) ? 50.0 : 0.0;
                }
                leapVals.add(val);
                if (!(d.getMonthValue() == 2 && d.getDayOfMonth() == 29)) {
                    expected2026Gen += val;
                }
            }
            d = d.plusDays(1);
        }
        Assertions.assertEquals(8784, leapTs.size());

        PvStorageSimulationRequest leapReq = new PvStorageSimulationRequest();
        leapReq.setProjectId(1L);
        leapReq.setSimYear(2026);
        leapReq.setEssMaxCapacity(0.0);
        leapReq.setPvInstalledCap(187.0);
        leapReq.setPvBaseCapRef(187.0);
        leapReq.setReturnAllHourly(true);
        leapReq.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        leapReq.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("PENDING_ZERO"));
        PvStorageSimulationRequest.SourceConfig leapPv = new PvStorageSimulationRequest.SourceConfig("FILE_UPLOAD");
        leapPv.setCustomSeries(leapVals);
        leapPv.setCustomTimestamps(leapTs);
        leapReq.setPvBaselineSource(leapPv);

        PvStorageSimulationResult leapRes = engineService.simulate(leapReq);
        Assertions.assertEquals(8760, leapRes.getTotalHours());
        Assertions.assertEquals(expected2026Gen, leapRes.getKpi().getTotalPvGenKwh(), 1e-4);

        PvStorageHourlyRow mar1Noon = null;
        PvStorageHourlyRow dec31Last = null;
        for (PvStorageHourlyRow row : leapRes.getHourlyRows()) {
            if ("2026-03-01 12:00:00".equals(row.getTimestamp())) mar1Noon = row;
            if ("2026-12-31 23:00:00".equals(row.getTimestamp())) dec31Last = row;
        }
        Assertions.assertNotNull(mar1Noon);
        Assertions.assertNotNull(dec31Last);
        Assertions.assertEquals(123.45, mar1Noon.getPvPower(), 1e-6);
        Assertions.assertEquals(67.89, dec31Last.getPvPower(), 1e-6);

        // 5. 24 点单日序列带 01:00..24:00 时间戳按小时映射并铺满 8760 小时
        List<String> dayTs = new ArrayList<>(24);
        List<Double> dayVals = new ArrayList<>(24);
        for (int h = 1; h <= 24; h++) {
            dayTs.add(String.format("%02d:00", h)); // 1..24 -> 自动移位至 0..23
            dayVals.add(h == 13 ? 111.0 : 10.0); // 第13条 (13:00 -> h=12) 为 111.0
        }
        PvStorageSimulationRequest dayReq = new PvStorageSimulationRequest();
        dayReq.setProjectId(1L);
        dayReq.setSimYear(2026);
        dayReq.setEssMaxCapacity(0.0);
        dayReq.setPvInstalledCap(187.0);
        dayReq.setPvBaseCapRef(187.0);
        dayReq.setReturnAllHourly(true);
        dayReq.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        dayReq.setHeatPumpSource(new PvStorageSimulationRequest.SourceConfig("PENDING_ZERO"));
        PvStorageSimulationRequest.SourceConfig dayPv = new PvStorageSimulationRequest.SourceConfig("FILE_UPLOAD");
        dayPv.setCustomSeries(dayVals);
        dayPv.setCustomTimestamps(dayTs);
        dayReq.setPvBaselineSource(dayPv);

        PvStorageSimulationResult dayRes = engineService.simulate(dayReq);
        Assertions.assertEquals(111.0, dayRes.getHourlyRows().get(12).getPvPower(), 1e-6);
        Assertions.assertEquals(10.0, dayRes.getHourlyRows().get(0).getPvPower(), 1e-6);
        Assertions.assertEquals((23 * 10.0 + 111.0) * 365.0, dayRes.getKpi().getTotalPvGenKwh(), 1e-4);
    }
}
