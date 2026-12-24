package com.ruoyi.loadsim.heatload;

import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.*;
import com.ruoyi.loadsim.heatload.engine.HeatLoadCalculator;
import com.ruoyi.loadsim.heatload.engine.HeatLoadEnums;
import com.ruoyi.loadsim.heatload.service.HeatLoadExcelService;
import com.ruoyi.loadsim.heatload.service.HeatLoadPdfService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/**
 * 6-Sheet 活公式 Excel 导入导出、CSV 导出与 PDFBox 标准 A4 计算书渲染单元测试
 */
public class HeatLoadExcelAndPdfTest {

    private final HeatLoadCalculator calculator = new HeatLoadCalculator();
    private final HeatLoadExcelService excelService = new HeatLoadExcelService();
    private final HeatLoadPdfService pdfService = new HeatLoadPdfService();

    @Test
    public void testExcelExportLiveFormulasAndRoundTripImport() throws Exception {
        HeatLoadConfig cfg = HeatLoadCalculatorTest.buildExcelGoldenConfig();
        ScenarioConfig origSc = cfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);

        byte[] xlsxBytes = excelService.exportLiveFormulaWorkbook(origSc, "巴彦淖尔某中学供暖项目");
        Assertions.assertTrue(xlsxBytes.length > 5000);

        // 1. 验证 6 张表存在且 POI 全表公式求值无错误且结果等于 1337.5 kW
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
            Assertions.assertEquals(6, wb.getNumberOfSheets());
            Assertions.assertNotNull(wb.getSheet("使用说明"));
            Assertions.assertNotNull(wb.getSheet("参数表"));
            Assertions.assertNotNull(wb.getSheet("热区输入"));
            Assertions.assertNotNull(wb.getSheet("围护计算"));
            Assertions.assertNotNull(wb.getSheet("冷风与得热"));
            Sheet summary = wb.getSheet("结果汇总");
            Assertions.assertNotNull(summary);

            FormulaEvaluator eval = wb.getCreationHelper().createFormulaEvaluator();
            for (int s = 0; s < wb.getNumberOfSheets(); s++) {
                Sheet sh = wb.getSheetAt(s);
                for (Row row : sh) {
                    for (Cell cell : row) {
                        if (cell.getCellType() == CellType.FORMULA) {
                            CellValue cv = eval.evaluate(cell);
                            Assertions.assertNotEquals(CellType.ERROR, cv.getCellType(),
                                    "公式求值报错: " + sh.getSheetName() + "!" + cell.getAddress() + " = " + cell.getCellFormula());
                        }
                    }
                }
            }

            // 结果汇总表：slots=12 -> 合计行在 index 15 (Excel 第 16 行)
            Row totRow = summary.getRow(15);
            double envTot = eval.evaluate(totRow.getCell(1)).getNumberValue();
            double infTot = eval.evaluate(totRow.getCell(2)).getNumberValue();
            double designTot = eval.evaluate(totRow.getCell(3)).getNumberValue();
            double idxTot = eval.evaluate(totRow.getCell(4)).getNumberValue();
            Assertions.assertEquals(755.56, envTot, 0.1);
            Assertions.assertEquals(581.94, infTot, 0.1);
            Assertions.assertEquals(1337.50, designTot, 0.1);
            Assertions.assertEquals(47.10, idxTot, 0.1);
        }

        // 2. 验证将导出的 Excel 上传重新解析导入，无损还原 5 个热区且重算一致
        ScenarioConfig parsed = excelService.parseExcelToScenario(new ByteArrayInputStream(xlsxBytes));
        Assertions.assertEquals(5, parsed.getZones().size());
        Assertions.assertEquals("BAYANNUR_LINHE", parsed.getGlobal().getCityKey());
        Assertions.assertEquals(-15.3, parsed.getGlobal().getOutdoorTempC(), 0.01);

        HeatLoadConfig reCfg = new HeatLoadConfig();
        reCfg.getScenarios().put(HeatLoadEnums.SCENARIO_BASELINE, parsed);
        HeatLoadResult reRes = calculator.calculate(reCfg, "tester");
        Assertions.assertEquals(1337.50, reRes.getEffectiveSummary().getDesignLoadKw(), 0.1);
        Assertions.assertEquals(47.10, reRes.getEffectiveSummary().getHeatIndexWm2(), 0.1);
    }

    @Test
    public void testCsvExportWithUtf8Bom() {
        HeatLoadConfig cfg = HeatLoadCalculatorTest.buildExcelGoldenConfig();
        HeatLoadResult res = calculator.calculate(cfg, "tester");
        byte[] csv = excelService.exportCsv(
                cfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE),
                res.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE),
                "巴彦淖尔某中学");
        String text = new String(csv, StandardCharsets.UTF_8);
        Assertions.assertTrue(text.startsWith("\uFEFF"));
        Assertions.assertTrue(text.contains("教学楼"));
        Assertions.assertTrue(text.contains("1337.5"));
        Assertions.assertTrue(text.contains("围护结构逐面失热明细"));
    }

    @Test
    public void testPdfReportGenerationSingleAndMultiPage() throws Exception {
        HeatLoadConfig cfg = HeatLoadCalculatorTest.buildExcelGoldenConfig();
        // 开启双工况用于验证附录 B
        ScenarioConfig retro = HeatLoadCalculatorTest.buildExcelGoldenConfig().getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
        retro.setLabel("节能改造后工况");
        retro.getGlobal().setEra("Y1980_2005");
        cfg.setRetrofitEnabled(true);
        cfg.getScenarios().put(HeatLoadEnums.SCENARIO_RETROFIT, retro);

        HeatLoadResult res = calculator.calculate(cfg, "测试工程师");
        ReportMeta meta = new ReportMeta();
        meta.setProjectTitle("乌拉特后旗实验中学供暖项目");
        meta.setBuilderUnit("乌拉特后旗教育局");
        meta.setCalcStage("方案设计");
        meta.setCalculatorName("张工");
        meta.setCheckerName("李工");

        // 1. 单页主报告
        byte[] pdfSingle = pdfService.generateReportPdf(cfg, res, HeatLoadEnums.SCENARIO_BASELINE,
                false, false, meta, "实验中学", "张工");
        Assertions.assertTrue(pdfSingle.length > 10000);
        try (PDDocument doc = Loader.loadPDF(pdfSingle)) {
            Assertions.assertEquals(1, doc.getNumberOfPages());
            String extracted = new PDFTextStripper().getText(doc);
            Assertions.assertTrue(extracted.contains("供暖设计热负荷计算书") || extracted.contains("供 暖 设 计 热 负 荷 计 算 书"));
            Assertions.assertTrue(extracted.contains("乌拉特后旗实验中学供暖项目"));
            Assertions.assertTrue(extracted.contains("1,337.5"));
            Assertions.assertTrue(extracted.contains("47.1"));
            Assertions.assertTrue(extracted.contains("体育馆"));
        }

        // 2. 多页含参数附录 + 双工况对比报告
        byte[] pdfMulti = pdfService.generateReportPdf(cfg, res, HeatLoadEnums.SCENARIO_BASELINE,
                true, true, meta, "实验中学", "张工");
        try (PDDocument doc = Loader.loadPDF(pdfMulti)) {
            Assertions.assertTrue(doc.getNumberOfPages() >= 3);
            String extracted = new PDFTextStripper().getText(doc);
            Assertions.assertTrue(extracted.contains("附录 A"));
            Assertions.assertTrue(extracted.contains("附录 B"));
        }
    }

    @Test
    public void testRealUploadedWorkbookIfProvided() throws Exception {
        String path = System.getProperty("heatload.realExcel");
        if (path == null || path.trim().isEmpty()) {
            return;
        }
        java.io.File f = new java.io.File(path);
        if (!f.isFile()) {
            return;
        }
        try (java.io.InputStream is = new java.io.FileInputStream(f)) {
            ScenarioConfig parsed = excelService.parseExcelToScenario(is);
            Assertions.assertEquals(5, parsed.getZones().size());
            Assertions.assertEquals("BAYANNUR_LINHE", parsed.getGlobal().getCityKey());
            Assertions.assertEquals(-15.3, parsed.getGlobal().getOutdoorTempC(), 0.01);
            Assertions.assertEquals(28400.0, parsed.getGlobal().getTotalAreaM2(), 0.01);
            Assertions.assertEquals(1718, parsed.getGlobal().getTotalPersons().intValue());

            HeatLoadConfig cfg = new HeatLoadConfig();
            cfg.getScenarios().put(HeatLoadEnums.SCENARIO_BASELINE, parsed);
            HeatLoadResult res = calculator.calculate(cfg, "tester");
            TotalsResult t = res.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE).getTotals();
            Assertions.assertEquals(755.56, t.getEnvelopeKw(), 0.1);
            Assertions.assertEquals(581.94, t.getInfiltrationKw(), 0.1);
            Assertions.assertEquals(1337.50, t.getDesignLoadKw(), 0.1);
            Assertions.assertEquals(47.10, t.getHeatIndexWm2(), 0.1);
        }
    }
}
