package com.ruoyi.loadsim.survey;

import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.survey.service.ProjectSurveyService;
import com.ruoyi.loadsim.survey.service.SurveyExcelCsvService;
import com.ruoyi.loadsim.survey.service.SurveyTemplateRegistry;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

import static org.mockito.ArgumentMatchers.*;

/**
 * 三类调研收资表模板注册中心与 Excel/CSV 导入导出引擎纯单元测试（不依赖 Spring 上下文与授权环境）
 */
public class SurveyTemplateAndExcelCsvUnitTest {

    @Test
    @SuppressWarnings("unchecked")
    public void testAllThreeTemplatesDefaultsDerivedMetricsAndStandardRows() {
        List<Map<String, Object>> catalog = SurveyTemplateRegistry.getTemplateCatalog();
        Assertions.assertEquals(3, catalog.size());

        Assertions.assertEquals(SurveyTemplateRegistry.TPL_SCHOOL,
                SurveyTemplateRegistry.inferTemplateFromSceneType("SCHOOL"));
        Assertions.assertEquals(SurveyTemplateRegistry.TPL_HOSPITAL,
                SurveyTemplateRegistry.inferTemplateFromSceneType("HOSPITAL_24H"));
        Assertions.assertEquals(SurveyTemplateRegistry.TPL_GOV_AGENCY,
                SurveyTemplateRegistry.inferTemplateFromSceneType("GENERAL"));

        Map<String, Object> schoolDefault = SurveyTemplateRegistry.createDefaultSurveyData(
                SurveyTemplateRegistry.TPL_SCHOOL, "第一实验中学");
        Map<String, Object> hospitalDefault = SurveyTemplateRegistry.createDefaultSurveyData(
                SurveyTemplateRegistry.TPL_HOSPITAL, "市第一人民医院");
        Map<String, Object> govDefault = SurveyTemplateRegistry.createDefaultSurveyData(
                SurveyTemplateRegistry.TPL_GOV_AGENCY, "政务中心机关楼");

        Assertions.assertEquals(4, SurveyTemplateRegistry.asListOfMap(
                SurveyTemplateRegistry.asMap(schoolDefault.get("heating")).get("buildings")).size());
        Assertions.assertEquals(4, SurveyTemplateRegistry.asListOfMap(
                SurveyTemplateRegistry.asMap(hospitalDefault.get("heating")).get("buildings")).size());
        Assertions.assertEquals(3, SurveyTemplateRegistry.asListOfMap(
                SurveyTemplateRegistry.asMap(govDefault.get("heating")).get("buildings")).size());

        // 验证学校：超高折算 (>3m)、30/60匹推荐与工程指标核算
        Map<String, Object> patch = new LinkedHashMap<>();
        Map<String, Object> generalPatch = new LinkedHashMap<>();
        generalPatch.put("buildingAreaM2", 12000.0);
        generalPatch.put("roofAreaM2", 3200.0);
        generalPatch.put("winterVacationStart", "2026-01-15");
        generalPatch.put("winterVacationEnd", "2026-02-25");
        patch.put("general", generalPatch);

        Map<String, Object> elecPatch = new LinkedHashMap<>();
        Map<String, Object> tr = new LinkedHashMap<>();
        tr.put("name", "1#主变");
        tr.put("capacityKva", 800.0);
        elecPatch.put("transformers", Collections.singletonList(tr));
        Map<String, Object> elecFees = new LinkedHashMap<>();
        elecFees.put("2025", 45.0);
        elecFees.put("2026", 46.8);
        elecPatch.put("annualFees", elecFees);
        patch.put("electricity", elecPatch);

        Map<String, Object> heatingPatch = new LinkedHashMap<>();
        heatingPatch.put("heatingAreaM2", 10000.0);
        Map<String, Object> hc = new LinkedHashMap<>();
        hc.put("name", "体育馆");
        hc.put("areaM2", 1000.0);
        hc.put("heightM", 9.0);
        heatingPatch.put("highCeilingSpaces", Collections.singletonList(hc)); // 1000 * (9/3 - 1) = +2000 -> 12000
        patch.put("heating", heatingPatch);

        Map<String, Object> lightingPatch = new LinkedHashMap<>();
        Map<String, Object> lamp = new LinkedHashMap<>();
        lamp.put("area", "教学楼");
        lamp.put("lampType", "T8荧光灯");
        lamp.put("count", 200);
        lamp.put("powerKw", 0.04);
        lightingPatch.put("oldLamps", Collections.singletonList(lamp));
        patch.put("lighting", lightingPatch);

        Map<String, Object> hvacPatch = new LinkedHashMap<>();
        Map<String, Object> ac = new LinkedHashMap<>();
        ac.put("area", "办公区");
        ac.put("count", 15);
        ac.put("powerKw", 2.0);
        hvacPatch.put("splitAcList", Collections.singletonList(ac));
        patch.put("hvac", hvacPatch);

        Map<String, Object> mergedSchool = SurveyTemplateRegistry.mergeWithDefaults(
                SurveyTemplateRegistry.TPL_SCHOOL, patch, "第一实验中学");
        Map<String, Object> mergedHeating = SurveyTemplateRegistry.asMap(mergedSchool.get("heating"));
        Assertions.assertEquals(12000.0, ((Number) mergedHeating.get("adjustedHeatingAreaM2")).doubleValue(), 0.01);
        Assertions.assertEquals("60匹", mergedHeating.get("recommendedHpUnit"));

        // 小面积（< 6000㎡）应推荐 30匹
        Map<String, Object> smallPatch = new LinkedHashMap<>();
        smallPatch.put("heating", Collections.singletonMap("heatingAreaM2", 4200.0));
        Map<String, Object> mergedSmall = SurveyTemplateRegistry.mergeWithDefaults(
                SurveyTemplateRegistry.TPL_GOV_AGENCY, smallPatch, "小型机关楼");
        Assertions.assertEquals("30匹",
                SurveyTemplateRegistry.asMap(mergedSmall.get("heating")).get("recommendedHpUnit"));

        Map<String, Object> eval = SurveyTemplateRegistry.computeCompletenessAndMetrics(
                SurveyTemplateRegistry.TPL_SCHOOL, mergedSchool, 2);
        Map<String, Object> completeness = SurveyTemplateRegistry.asMap(eval.get("completeness"));
        Map<String, Object> metrics = SurveyTemplateRegistry.asMap(eval.get("metrics"));

        Assertions.assertTrue(((Number) completeness.get("pct")).intValue() > 0);
        Assertions.assertFalse(((List<?>) completeness.get("missingItems")).isEmpty());
        Assertions.assertEquals(800.0, ((Number) metrics.get("transformerTotalKva")).doubleValue(), 0.01);
        Assertions.assertEquals(46.8, ((Number) metrics.get("latestElecFeeWan")).doubleValue(), 0.01);
        Assertions.assertEquals(46.8, ((Number) metrics.get("totalEnergyFeeWan")).doubleValue(), 0.01);
        Assertions.assertEquals(200, ((Number) metrics.get("oldLampCount")).intValue());
        Assertions.assertEquals(8.0, ((Number) metrics.get("oldLampPowerKw")).doubleValue(), 0.01);
        Assertions.assertEquals(15, ((Number) metrics.get("splitAcCount")).intValue());
        Assertions.assertEquals(2, ((Number) metrics.get("attachmentCount")).intValue());

        // 验证三套模板标准 4 列行结构与专属特征行
        Assertions.assertTrue(containsLabel(SurveyTemplateRegistry.buildStandardRows(
                SurveyTemplateRegistry.TPL_SCHOOL, mergedSchool, false), "寒暑假时间"));
        Assertions.assertTrue(containsLabel(SurveyTemplateRegistry.buildStandardRows(
                SurveyTemplateRegistry.TPL_SCHOOL, mergedSchool, true), "寒暑假时间"));

        List<Map<String, Object>> hospRows = SurveyTemplateRegistry.buildStandardRows(
                SurveyTemplateRegistry.TPL_HOSPITAL, hospitalDefault, false);
        Assertions.assertTrue(containsLabel(hospRows, "床位数"));
        Assertions.assertTrue(containsLabel(hospRows, "净化空调机组"));

        List<Map<String, Object>> govRows = SurveyTemplateRegistry.buildStandardRows(
                SurveyTemplateRegistry.TPL_GOV_AGENCY, govDefault, false);
        Assertions.assertTrue(containsLabel(govRows, "单位人数"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testExcelAndCsvExportRoundTripImportAndRollup() throws Exception {
        ProjectSurveyService mockSurveyService = Mockito.mock(ProjectSurveyService.class);
        LoadProjectService mockProjectService = Mockito.mock(LoadProjectService.class);
        SurveyExcelCsvService excelCsvService = new SurveyExcelCsvService(mockSurveyService, mockProjectService);

        // 构造覆盖三类模板的样本项目，且故意在单位/项目名中包含关键字以验证合并标题行过滤
        Map<Long, Map<String, Object>> storeByProj = new LinkedHashMap<>();
        storeByProj.put(1L, buildSampleDetail(1L, SurveyTemplateRegistry.TPL_SCHOOL, "乌拉特后旗供暖照明中心实验中学", 12000.0, 46.8, "studentCount", 1800));
        storeByProj.put(2L, buildSampleDetail(2L, SurveyTemplateRegistry.TPL_HOSPITAL, "巴彦淖尔第一人民医院", 28500.0, 120.5, "bedCount", 650));
        storeByProj.put(3L, buildSampleDetail(3L, SurveyTemplateRegistry.TPL_GOV_AGENCY, "旗行政审批机关大楼", 8600.0, 28.4, "agencyStaffCount", 320));

        Mockito.when(mockSurveyService.getSurveyDetail(anyLong())).thenAnswer(inv -> {
            Long pid = inv.getArgument(0);
            Map<String, Object> d = storeByProj.get(pid);
            if (d == null) {
                throw new IllegalArgumentException("Unknown project: " + pid);
            }
            return d;
        });

        Map<String, Object> capturedPayload = new LinkedHashMap<>();
        Mockito.when(mockSurveyService.saveSurvey(anyLong(), anyMap(), anyString())).thenAnswer(inv -> {
            Long pid = inv.getArgument(0);
            Map<String, Object> body = inv.getArgument(1);
            capturedPayload.clear();
            capturedPayload.putAll(body);
            String tpl = String.valueOf(body.get("templateType"));
            Map<String, Object> merged = SurveyTemplateRegistry.mergeWithDefaults(
                    tpl, SurveyTemplateRegistry.asMap(body.get("surveyData")), "");
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("projectId", pid);
            out.put("templateType", tpl);
            out.put("surveyData", merged);
            return out;
        });

        // 1. 验证空白 CSV 模板不会泄漏现有项目数据（包含官方空白占位符，不含项目填写数值）
        byte[] blankSchoolCsv = excelCsvService.exportSingleCsv(1L, true, SurveyTemplateRegistry.TPL_SCHOOL);
        String blankCsvText = new String(blankSchoolCsv, StandardCharsets.UTF_8);
        Assertions.assertTrue(blankCsvText.contains("学校能源费用托管项目调研收资表"));
        Assertions.assertFalse(blankCsvText.contains("乌拉特后旗供暖照明中心实验中学"));
        Assertions.assertFalse(blankCsvText.contains("12000"));
        Assertions.assertFalse(blankCsvText.contains("46.8"));

        // 2. 验证三类模板 Excel(5 Sheet) 与 CSV 导出 + 反向自动识别导入往返
        for (Long pid : Arrays.asList(1L, 2L, 3L)) {
            Map<String, Object> src = storeByProj.get(pid);
            String expectedTpl = String.valueOf(src.get("templateType"));
            Map<String, Object> srcGen = SurveyTemplateRegistry.asMap(
                    SurveyTemplateRegistry.asMap(src.get("surveyData")).get("general"));
            String expectedName = String.valueOf(srcGen.get("unitName"));

            byte[] xlsxBytes = excelCsvService.exportSingleExcel(pid, false, null);
            try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
                Assertions.assertEquals(5, wb.getNumberOfSheets());
                Sheet s0 = wb.getSheetAt(0);
                Assertions.assertEquals("调研收资主表(4列)", s0.getSheetName());
            }

            byte[] csvBytes = excelCsvService.exportSingleCsv(pid, false, null);

            // 导入 Excel (overrideTemplateType = null -> 自动识别)
            MockMultipartFile xlsxFile = new MockMultipartFile("file", "survey_" + pid + ".xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsxBytes);
            Map<String, Object> xlsxImportRes = excelCsvService.importFromFile(pid, xlsxFile, null, "tester");
            Assertions.assertEquals(expectedTpl, xlsxImportRes.get("templateType"));
            Map<String, Object> importedSurvey = SurveyTemplateRegistry.asMap(xlsxImportRes.get("survey"));
            Map<String, Object> importedData = SurveyTemplateRegistry.asMap(importedSurvey.get("surveyData"));
            Map<String, Object> importedGen = SurveyTemplateRegistry.asMap(importedData.get("general"));
            Map<String, Object> importedElecFees = SurveyTemplateRegistry.asMap(
                    SurveyTemplateRegistry.asMap(importedData.get("electricity")).get("annualFees"));
            Assertions.assertEquals(expectedName, importedGen.get("unitName"));
            Assertions.assertEquals(srcGen.get("buildingAreaM2"), importedGen.get("buildingAreaM2"));
            Assertions.assertNotNull(importedElecFees.get("2025"));

            // 导入 CSV (overrideTemplateType = null -> 自动识别)
            MockMultipartFile csvFile = new MockMultipartFile("file", "survey_" + pid + ".csv", "text/csv", csvBytes);
            Map<String, Object> csvImportRes = excelCsvService.importFromFile(pid, csvFile, null, "tester");
            Assertions.assertEquals(expectedTpl, csvImportRes.get("templateType"));
            Map<String, Object> csvGen = SurveyTemplateRegistry.asMap(
                    SurveyTemplateRegistry.asMap(
                            SurveyTemplateRegistry.asMap(csvImportRes.get("survey")).get("surveyData")
                    ).get("general"));
            Assertions.assertEquals(expectedName, csvGen.get("unitName"));
        }

        // 3. 验证 RFC4180 多行引号/转义引号与 GBK 编码 CSV 解析
        String rfcText = "项目,调研内容,具体信息,填写说明\r\n"
                + "综合信息,单位名称,\"第一中学\n\"\"示范校\"\"\",填全称\r\n";
        List<String[]> parsed = SurveyExcelCsvService.parseRfc4180Csv(rfcText);
        Assertions.assertEquals(2, parsed.size());
        Assertions.assertEquals("第一中学\n\"示范校\"", parsed.get(1)[2]);

        String gbkCsv = "＿＿＿＿＿＿＿＿＿＿＿学校能源费用托管项目调研收资表,,,\r\n"
                + "项目,调研内容,具体信息,填写说明\r\n"
                + "综合信息,单位名称,GBK编码实验中学,\r\n"
                + "综合信息,建筑面积,9800㎡,\r\n";
        MockMultipartFile gbkFile = new MockMultipartFile("file", "gbk_school.csv", "text/csv",
                gbkCsv.getBytes(Charset.forName("GBK")));
        Map<String, Object> gbkRes = excelCsvService.importFromFile(1L, gbkFile, null, "tester");
        Assertions.assertEquals(SurveyTemplateRegistry.TPL_SCHOOL, gbkRes.get("templateType"));
        Map<String, Object> gbkGen = SurveyTemplateRegistry.asMap(
                SurveyTemplateRegistry.asMap(
                        SurveyTemplateRegistry.asMap(gbkRes.get("survey")).get("surveyData")
                ).get("general"));
        Assertions.assertEquals("GBK编码实验中学", gbkGen.get("unitName"));
        Assertions.assertEquals(9800.0, ((Number) gbkGen.get("buildingAreaM2")).doubleValue(), 0.01);

        // 4. 验证区域收资进度汇总总表导出 (.xlsx)
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("rootProjectName", "旗公共机构片区");
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("projectCount", 3);
        summary.put("startedCount", 3);
        summary.put("completedCount", 2);
        summary.put("avgCompletenessPct", 68);
        summary.put("totalBuildingAreaM2", 49100.0);
        summary.put("totalEnergyFeeWan", 195.7);
        overview.put("summary", summary);

        Map<String, Object> rowItem = new LinkedHashMap<>();
        rowItem.put("projectName", "第一实验中学");
        rowItem.put("parentName", "旗公共机构片区");
        rowItem.put("templateShortLabel", "学校");
        rowItem.put("surveyStatus", "COMPLETED");
        rowItem.put("completenessPct", 75);
        rowItem.put("unitName", "乌拉特后旗实验中学");
        rowItem.put("contactName", "张老师");
        rowItem.put("contactPhone", "13800001234");
        rowItem.put("buildingAreaM2", 12000.0);
        rowItem.put("roofAreaM2", 3200.0);
        rowItem.put("heatingAreaM2", 10000.0);
        rowItem.put("transformerTotalKva", 800.0);
        rowItem.put("annualElecFeeWan", 46.8);
        rowItem.put("annualWaterFeeWan", 6.2);
        rowItem.put("annualGasFeeWan", 0.0);
        rowItem.put("annualHeatingFeeWan", 32.0);
        rowItem.put("totalEnergyFeeWan", 85.0);
        rowItem.put("attachmentCount", 4);
        overview.put("items", Collections.singletonList(rowItem));

        Mockito.when(mockSurveyService.getTreeSurveyOverview(any())).thenReturn(overview);
        byte[] rollupBytes = excelCsvService.exportRollupExcel(null);
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(rollupBytes))) {
            Assertions.assertEquals(1, wb.getNumberOfSheets());
            Assertions.assertEquals("区域收资进度汇总总表", wb.getSheetName(0));
            Assertions.assertTrue(wb.getSheetAt(0).getRow(3).getCell(1).getStringCellValue().contains("第一实验中学"));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testCurrentYearYtdElectricityTransformersDateNormalizationAndExcelSheets() throws Exception {
        int currentYear = LocalDate.now().getYear();
        int prevYear = currentYear - 1;

        // 1. 机关单位等三类模板均默认包含当前年份及 monthlyKwhs
        for (String tpl : Arrays.asList(
                SurveyTemplateRegistry.TPL_SCHOOL,
                SurveyTemplateRegistry.TPL_HOSPITAL,
                SurveyTemplateRegistry.TPL_GOV_AGENCY)) {
            Map<String, Object> def = SurveyTemplateRegistry.createDefaultSurveyData(tpl, "测试单位");
            Map<String, Object> elec = SurveyTemplateRegistry.asMap(def.get("electricity"));
            List<Integer> yrs = SurveyTemplateRegistry.getBillYears(elec);
            Assertions.assertTrue(yrs.contains(currentYear), tpl + " 应默认包含当年年份 " + currentYear);
            Assertions.assertTrue(elec.get("monthlyKwhs") instanceof Map);
        }

        // 2. 旧数据缺失当前年份、含手写日期、含多台变压器与当年1~5月YTD电费电量
        Map<String, Object> legacy = new LinkedHashMap<>();
        Map<String, Object> gen = new LinkedHashMap<>();
        gen.put("unitName", "测试机关大楼");
        gen.put("commissionDate", "2015年9月");
        gen.put("roofWaterproofDate", "2018年");
        legacy.put("general", gen);

        Map<String, Object> elec = new LinkedHashMap<>();
        elec.put("billYears", Arrays.asList(prevYear - 1, prevYear));
        Map<String, Object> annualFees = new LinkedHashMap<>();
        annualFees.put(String.valueOf(prevYear), 60.0);
        annualFees.put(String.valueOf(currentYear), 25.0);
        elec.put("annualFees", annualFees);

        Map<String, Object> annualKwhs = new LinkedHashMap<>();
        annualKwhs.put(String.valueOf(prevYear), 100.0);
        elec.put("annualKwhs", annualKwhs);

        List<Double> curMonthlyFees = new ArrayList<>(Collections.nCopies(12, (Double) null));
        List<Double> curMonthlyKwhs = new ArrayList<>(Collections.nCopies(12, (Double) null));
        for (int i = 0; i < 5; i++) {
            curMonthlyFees.set(i, 5.0);   // 5个月共 25.0 万元
            curMonthlyKwhs.set(i, 8.0);   // 5个月共 40.0 万kWh
        }
        Map<String, Object> monthlyFees = new LinkedHashMap<>();
        monthlyFees.put(String.valueOf(currentYear), curMonthlyFees);
        Map<String, Object> monthlyKwhs = new LinkedHashMap<>();
        monthlyKwhs.put(String.valueOf(currentYear), curMonthlyKwhs);
        elec.put("monthlyFees", monthlyFees);
        elec.put("monthlyKwhs", monthlyKwhs);

        Map<String, Object> t1 = new LinkedHashMap<>();
        t1.put("name", "1#主变");
        t1.put("transformerType", "干式变(SCB)");
        t1.put("capacityKva", 630.0);
        t1.put("count", 2);
        t1.put("model", "SCB13");
        t1.put("status", "在用");
        Map<String, Object> t2 = new LinkedHashMap<>();
        t2.put("name", "旧备用变");
        t2.put("capacityKva", 400.0);
        t2.put("count", 1);
        t2.put("status", "停运");
        elec.put("transformers", Arrays.asList(t1, t2));
        legacy.put("electricity", elec);

        Map<String, Object> heating = new LinkedHashMap<>();
        heating.put("heatingStartMmDd", "10月15日");
        heating.put("heatingEndMmDd", "04月15日");
        heating.put("wallInsulationYear", "2019年");
        legacy.put("heating", heating);

        Map<String, Object> merged = SurveyTemplateRegistry.mergeWithDefaults(
                SurveyTemplateRegistry.TPL_GOV_AGENCY, legacy, "测试机关大楼");

        // 校验历史手写日期自动规整
        Map<String, Object> mergedGen = SurveyTemplateRegistry.asMap(merged.get("general"));
        Assertions.assertEquals("2015-09", mergedGen.get("commissionDate"));
        Assertions.assertEquals("2018", mergedGen.get("roofWaterproofDate"));
        Map<String, Object> mergedHeat = SurveyTemplateRegistry.asMap(merged.get("heating"));
        Assertions.assertEquals("10-15", mergedHeat.get("heatingStartMmDd"));
        Assertions.assertEquals("04-15", mergedHeat.get("heatingEndMmDd"));
        Assertions.assertEquals("2019", mergedHeat.get("wallInsulationYear"));
        Assertions.assertTrue(SurveyTemplateRegistry.getBillYears(SurveyTemplateRegistry.asMap(merged.get("electricity")))
                .contains(currentYear));

        // 校验 YTD 指标与变压器容量（2*630=1260 在用，400 停运，总装机 1660）
        Map<String, Object> eval = SurveyTemplateRegistry.computeCompletenessAndMetrics(
                SurveyTemplateRegistry.TPL_GOV_AGENCY, merged, 0);
        Map<String, Object> metrics = SurveyTemplateRegistry.asMap(eval.get("metrics"));
        Assertions.assertEquals(3, ((Number) metrics.get("transformerCount")).intValue());
        Assertions.assertEquals(1660.0, ((Number) metrics.get("transformerTotalKva")).doubleValue(), 0.01);
        Assertions.assertEquals(1260.0, ((Number) metrics.get("activeTransformerKva")).doubleValue(), 0.01);
        Assertions.assertEquals(60.0, ((Number) metrics.get("latestElecFeeWan")).doubleValue(), 0.01);
        Assertions.assertEquals(100.0, ((Number) metrics.get("latestElecKwhWan")).doubleValue(), 0.01);
        Assertions.assertEquals(0.6, ((Number) metrics.get("avgElecPriceYuanPerKwh")).doubleValue(), 0.0001);
        Assertions.assertEquals(25.0, ((Number) metrics.get("ytdElecFeeWan")).doubleValue(), 0.01);
        Assertions.assertEquals(40.0, ((Number) metrics.get("ytdElecKwhWan")).doubleValue(), 0.01);
        Assertions.assertEquals(5, ((Number) metrics.get("ytdElecMonths")).intValue());
        Assertions.assertEquals(1260.0, SurveyTemplateRegistry.parseSumKvaFromText("2台×630kVA"), 0.01);

        // 3. 校验 Excel 导出包含逐月用电量与变压器台数/小计容量列
        ProjectSurveyService mockSurveyService = Mockito.mock(ProjectSurveyService.class);
        LoadProjectService mockProjectService = Mockito.mock(LoadProjectService.class);
        SurveyExcelCsvService excelCsvService = new SurveyExcelCsvService(mockSurveyService, mockProjectService);
        LoadProject proj = new LoadProject();
        proj.setProjectId(99L);
        proj.setProjectName("测试机关大楼");
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("projectId", 99L);
        detail.put("project", proj);
        detail.put("templateType", SurveyTemplateRegistry.TPL_GOV_AGENCY);
        detail.put("surveyData", merged);
        detail.put("completeness", eval.get("completeness"));
        Mockito.when(mockSurveyService.getSurveyDetail(99L)).thenReturn(detail);

        byte[] xlsx = excelCsvService.exportSingleExcel(99L, false, null);
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            Sheet billSheet = wb.getSheetAt(2);
            boolean hasKwhRow = false;
            for (int r = 1; r <= billSheet.getLastRowNum(); r++) {
                if ("用电量(万kWh)".equals(billSheet.getRow(r).getCell(0).getStringCellValue())) {
                    hasKwhRow = true;
                    break;
                }
            }
            Assertions.assertTrue(hasKwhRow, "账单 Sheet 应包含用电量(万kWh)逐月行");

            Sheet eqSheet = wb.getSheetAt(3);
            Assertions.assertEquals("台数", eqSheet.getRow(0).getCell(3).getStringCellValue());
            Assertions.assertEquals("小计容量(kVA)", eqSheet.getRow(0).getCell(4).getStringCellValue());
            Assertions.assertEquals("2", eqSheet.getRow(1).getCell(3).getStringCellValue());
            Assertions.assertEquals("1260", eqSheet.getRow(1).getCell(4).getStringCellValue());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testPastThreeYearsEnergyFeesFilteringAndRollupExport() throws Exception {
        int currentYear = LocalDate.now().getYear();
        int y1 = currentYear - 3;
        int y2 = currentYear - 2;
        int y3 = currentYear - 1;

        // 1. 空白收资表且无燃气时，不应伪造 0.0 年度费用或总费用
        Map<String, Object> blankNoGas = SurveyTemplateRegistry.createDefaultSurveyData(
                SurveyTemplateRegistry.TPL_GOV_AGENCY, "空白无气单位");
        SurveyTemplateRegistry.asMap(blankNoGas.get("gas")).put("hasGas", false);
        Map<String, Object> blankEval = SurveyTemplateRegistry.computeCompletenessAndMetrics(
                SurveyTemplateRegistry.TPL_GOV_AGENCY, blankNoGas, 0);
        Map<String, Object> blankMetrics = SurveyTemplateRegistry.asMap(blankEval.get("metrics"));
        Assertions.assertTrue(SurveyTemplateRegistry.asListOfMap(blankMetrics.get("pastThreeYearFees")).isEmpty());
        Assertions.assertTrue(SurveyTemplateRegistry.asListOfMap(blankMetrics.get("annualTrend")).isEmpty());
        Assertions.assertNull(blankMetrics.get("totalEnergyFeeWan"));
        Assertions.assertNull(blankMetrics.get("ytdTotalEnergyFeeWan"));

        // 2. 过去三年部分年份有数据、部分为空，且逐月回退、无燃气忽略残留气费、当年数据分离到 YTD
        Map<String, Object> patch = new LinkedHashMap<>();
        Map<String, Object> elec = new LinkedHashMap<>();
        Map<String, Object> elecAnnual = new LinkedHashMap<>();
        elecAnnual.put(String.valueOf(y3), 45.1234);
        elecAnnual.put(String.valueOf(currentYear), 18.0);
        elec.put("annualFees", elecAnnual);
        Map<String, Object> elecMonthly = new LinkedHashMap<>();
        List<Double> y2Months = new ArrayList<>(Collections.nCopies(12, (Double) null));
        y2Months.set(0, 4.0);
        y2Months.set(1, 6.0);
        elecMonthly.put(String.valueOf(y2), y2Months);
        elec.put("monthlyFees", elecMonthly);
        patch.put("electricity", elec);

        Map<String, Object> water = new LinkedHashMap<>();
        Map<String, Object> waterAnnual = new LinkedHashMap<>();
        waterAnnual.put(String.valueOf(y2), 0.0);
        waterAnnual.put(String.valueOf(y3), 5.5);
        waterAnnual.put(String.valueOf(currentYear), 2.0);
        water.put("annualFees", waterAnnual);
        patch.put("water", water);

        Map<String, Object> gas = new LinkedHashMap<>();
        gas.put("hasGas", false);
        gas.put("annualFees", Collections.singletonMap(String.valueOf(y3), 99.0)); // hasGas=false 时必须忽略
        patch.put("gas", gas);

        Map<String, Object> heating = new LinkedHashMap<>();
        heating.put("annualFees", Collections.singletonMap(String.valueOf(y2), 22.5));
        patch.put("heating", heating);

        Map<String, Object> merged = SurveyTemplateRegistry.mergeWithDefaults(
                SurveyTemplateRegistry.TPL_SCHOOL, patch, "实验小学");
        Map<String, Object> eval = SurveyTemplateRegistry.computeCompletenessAndMetrics(
                SurveyTemplateRegistry.TPL_SCHOOL, merged, 0);
        Map<String, Object> metrics = SurveyTemplateRegistry.asMap(eval.get("metrics"));

        List<Map<String, Object>> pastList = SurveyTemplateRegistry.asListOfMap(metrics.get("pastThreeYearFees"));
        Assertions.assertEquals(2, pastList.size(), "无数据的 " + y1 + " 年不应出现在 pastThreeYearFees 中");

        Assertions.assertEquals(y2, ((Number) pastList.get(0).get("year")).intValue());
        Assertions.assertEquals(10.0, ((Number) pastList.get(0).get("elecWan")).doubleValue(), 0.0001);
        Assertions.assertNull(pastList.get(0).get("waterWan"));
        Assertions.assertEquals(22.5, ((Number) pastList.get(0).get("heatingWan")).doubleValue(), 0.0001);
        Assertions.assertEquals(32.5, ((Number) pastList.get(0).get("totalWan")).doubleValue(), 0.0001);

        Assertions.assertEquals(y3, ((Number) pastList.get(1).get("year")).intValue());
        Assertions.assertEquals(45.1234, ((Number) pastList.get(1).get("elecWan")).doubleValue(), 0.0001);
        Assertions.assertEquals(5.5, ((Number) pastList.get(1).get("waterWan")).doubleValue(), 0.0001);
        Assertions.assertNull(pastList.get(1).get("gasWan"));
        Assertions.assertEquals(50.6234, ((Number) pastList.get(1).get("totalWan")).doubleValue(), 0.0001);

        Assertions.assertEquals(20.0, ((Number) metrics.get("ytdTotalEnergyFeeWan")).doubleValue(), 0.0001);

        List<Map<String, Object>> trend = SurveyTemplateRegistry.asListOfMap(metrics.get("annualTrend"));
        Assertions.assertEquals(3, trend.size(), "annualTrend 仅包含有数据的年份 " + y2 + "/" + y3 + "/" + currentYear);

        // 3. 验证汇总总表导出仅输出有数据的过去年度列
        ProjectSurveyService mockSurveyService = Mockito.mock(ProjectSurveyService.class);
        LoadProjectService mockProjectService = Mockito.mock(LoadProjectService.class);
        SurveyExcelCsvService excelCsvService = new SurveyExcelCsvService(mockSurveyService, mockProjectService);

        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("rootProjectName", "旗片区");
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("projectCount", 2);
        summary.put("startedCount", 2);
        summary.put("completedCount", 1);
        summary.put("avgCompletenessPct", 60);
        summary.put("totalBuildingAreaM2", 18000.0);
        List<Map<String, Object>> sumYears = new ArrayList<>();
        Map<String, Object> sy2 = new LinkedHashMap<>();
        sy2.put("year", y2);
        sy2.put("totalWan", 32.5);
        sy2.put("projectCount", 1);
        Map<String, Object> sy3 = new LinkedHashMap<>();
        sy3.put("year", y3);
        sy3.put("totalWan", 70.6234);
        sy3.put("projectCount", 2);
        sumYears.add(sy2);
        sumYears.add(sy3);
        summary.put("pastThreeYearFees", sumYears);
        overview.put("summary", summary);

        Map<String, Object> row1 = new LinkedHashMap<>();
        row1.put("projectName", "实验小学");
        row1.put("surveyStatus", "COMPLETED");
        row1.put("completenessPct", 70);
        Map<String, Object> r1Years = new LinkedHashMap<>();
        r1Years.put(String.valueOf(y2), Collections.singletonMap("totalWan", 32.5));
        r1Years.put(String.valueOf(y3), Collections.singletonMap("totalWan", 50.6234));
        row1.put("pastThreeYearFees", r1Years);
        row1.put("attachmentCount", 2);

        Map<String, Object> row2 = new LinkedHashMap<>();
        row2.put("projectName", "机关办公楼");
        row2.put("surveyStatus", "DRAFT");
        row2.put("completenessPct", 50);
        row2.put("pastThreeYearFees", Collections.singletonMap(String.valueOf(y3), Collections.singletonMap("totalWan", 20.0)));
        row2.put("attachmentCount", 0);

        overview.put("items", Arrays.asList(row1, row2));
        Mockito.when(mockSurveyService.getTreeSurveyOverview(any())).thenReturn(overview);

        byte[] rollupBytes = excelCsvService.exportRollupExcel(null);
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(rollupBytes))) {
            Sheet sh = wb.getSheetAt(0);
            String meta = sh.getRow(1).getCell(0).getStringCellValue();
            Assertions.assertTrue(meta.contains(y2 + "年水电气暖总费用：32.5 万元"));
            Assertions.assertTrue(meta.contains(y3 + "年水电气暖总费用：70.6234 万元"));
            Assertions.assertFalse(meta.contains(y1 + "年"));

            List<String> headers = new ArrayList<>();
            for (int c = 0; c < sh.getRow(2).getLastCellNum(); c++) {
                headers.add(sh.getRow(2).getCell(c).getStringCellValue());
            }
            Assertions.assertTrue(headers.contains(y2 + "年水电气暖总费用(万元)"));
            Assertions.assertTrue(headers.contains(y3 + "年水电气暖总费用(万元)"));
            Assertions.assertFalse(headers.contains(y1 + "年水电气暖总费用(万元)"));
            Assertions.assertFalse(headers.contains("能源总费用(万元)"));

            int y2Idx = headers.indexOf(y2 + "年水电气暖总费用(万元)");
            int y3Idx = headers.indexOf(y3 + "年水电气暖总费用(万元)");
            Assertions.assertEquals("32.5", sh.getRow(3).getCell(y2Idx).getStringCellValue());
            Assertions.assertEquals("50.6234", sh.getRow(3).getCell(y3Idx).getStringCellValue());
            Assertions.assertEquals("", sh.getRow(4).getCell(y2Idx).getStringCellValue());
            Assertions.assertEquals("20", sh.getRow(4).getCell(y3Idx).getStringCellValue());
        }
    }

    private boolean containsLabel(List<Map<String, Object>> rows, String keyword) {
        for (Map<String, Object> r : rows) {
            if (String.valueOf(r.get("itemLabel")).contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Object> buildSampleDetail(
            Long projectId,
            String templateType,
            String unitName,
            double buildingAreaM2,
            double elecFee2026Wan,
            String specialCountKey,
            int specialCountVal) {
        LoadProject project = new LoadProject();
        project.setProjectId(projectId);
        project.setProjectName(unitName);

        Map<String, Object> data = SurveyTemplateRegistry.createDefaultSurveyData(templateType, unitName);
        Map<String, Object> gen = SurveyTemplateRegistry.asMap(data.get("general"));
        gen.put("unitName", unitName);
        gen.put("buildingAreaM2", buildingAreaM2);
        gen.put(specialCountKey, specialCountVal);

        Map<String, Object> elec = SurveyTemplateRegistry.asMap(data.get("electricity"));
        Map<String, Object> fees = SurveyTemplateRegistry.asMap(elec.get("annualFees"));
        fees.put("2025", elecFee2026Wan);

        Map<String, Object> merged = SurveyTemplateRegistry.mergeWithDefaults(templateType, data, unitName);
        Map<String, Object> eval = SurveyTemplateRegistry.computeCompletenessAndMetrics(templateType, merged, 0);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("projectId", projectId);
        detail.put("project", project);
        detail.put("exists", true);
        detail.put("templateType", templateType);
        detail.put("surveyData", merged);
        detail.put("completeness", eval.get("completeness"));
        detail.put("metrics", eval.get("metrics"));
        return detail;
    }
}
