package com.ruoyi.loadsim.pvstorage;

import com.ruoyi.loadsim.pvstorage.domain.*;
import com.ruoyi.loadsim.pvstorage.service.engine.PvEss8760EngineService;
import com.ruoyi.loadsim.pvstorage.service.provider.HourlySeriesProviderRegistry;
import com.ruoyi.loadsim.service.CalendarService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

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
}
