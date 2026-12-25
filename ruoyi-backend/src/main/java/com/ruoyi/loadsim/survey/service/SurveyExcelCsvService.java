package com.ruoyi.loadsim.survey.service;

import com.ruoyi.license.ExcelWatermarkHelper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurveyFile;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 项目前期调研收资表 Excel / CSV 导入与导出服务：
 * - 导出单项目标准 4 列调研表（Excel 5 Sheet 完整台账 + UTF-8 BOM CSV）与空白标准模板
 * - 智能解析导入官方 4 列 Excel (.xlsx/.xls) 或 RFC4180 多行 CSV（支持 UTF-8 / GBK 自动识别与合并单元格还原）
 * - 导出分组/全区域调研收资汇总总表 (.xlsx)
 */
@Service
public class SurveyExcelCsvService {

    private final ProjectSurveyService surveyService;
    private final LoadProjectService projectService;

    public SurveyExcelCsvService(ProjectSurveyService surveyService, LoadProjectService projectService) {
        this.surveyService = surveyService;
        this.projectService = projectService;
    }

    // ==================== 1. 单项目导出 CSV（1:1 对齐官方 4 列格式） ====================

    public byte[] exportSingleCsv(Long projectId, boolean blankTemplate, String overrideTemplateType) {
        Map<String, Object> detail = surveyService.getSurveyDetail(projectId);
        String tpl = (overrideTemplateType != null && !overrideTemplateType.trim().isEmpty())
                ? SurveyTemplateRegistry.normalizeTemplateType(overrideTemplateType)
                : String.valueOf(detail.get("templateType"));
        String title = SurveyTemplateRegistry.getTemplateTitle(tpl);
        Map<String, Object> data = blankTemplate
                ? SurveyTemplateRegistry.createDefaultSurveyData(tpl, "")
                : SurveyTemplateRegistry.asMap(detail.get("surveyData"));
        List<Map<String, Object>> rows = SurveyTemplateRegistry.buildStandardRows(tpl, data, blankTemplate);

        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF'); // UTF-8 BOM for Excel
        sb.append(csvCell("＿＿＿＿＿＿＿＿＿＿＿" + title)).append(",,,\r\n");
        sb.append("项目,调研内容,具体信息,填写说明\r\n");

        String lastSection = null;
        for (Map<String, Object> r : rows) {
            String sec = SurveyTemplateRegistry.str(r.get("section"));
            String col0 = Objects.equals(sec, lastSection) ? "" : sec;
            lastSection = sec;
            sb.append(csvCell(col0)).append(',')
                    .append(csvCell(SurveyTemplateRegistry.str(r.get("itemLabel")))).append(',')
                    .append(csvCell(SurveyTemplateRegistry.str(r.get("valueText")))).append(',')
                    .append(csvCell(SurveyTemplateRegistry.str(r.get("guideText")))).append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ==================== 2. 单项目导出 Excel（5 Sheet 工程台账） ====================

    @SuppressWarnings("unchecked")
    public byte[] exportSingleExcel(Long projectId, boolean blankTemplate, String overrideTemplateType) throws IOException {
        Map<String, Object> detail = surveyService.getSurveyDetail(projectId);
        String tpl = (overrideTemplateType != null && !overrideTemplateType.trim().isEmpty())
                ? SurveyTemplateRegistry.normalizeTemplateType(overrideTemplateType)
                : String.valueOf(detail.get("templateType"));
        String title = SurveyTemplateRegistry.getTemplateTitle(tpl);
        LoadProject proj = detail.get("project") instanceof LoadProject ? (LoadProject) detail.get("project") : null;
        String projName = proj != null ? proj.getProjectName() : "项目";
        Map<String, Object> data = blankTemplate
                ? SurveyTemplateRegistry.createDefaultSurveyData(tpl, "")
                : SurveyTemplateRegistry.asMap(detail.get("surveyData"));
        List<Map<String, Object>> stdRows = SurveyTemplateRegistry.buildStandardRows(tpl, data, blankTemplate);
        Map<String, Object> completeness = SurveyTemplateRegistry.asMap(detail.get("completeness"));

        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Styles st = new Styles(wb);

            // Sheet 1: 调研收资主表 (1:1 官方4列)
            Sheet s1 = wb.createSheet("调研收资主表(4列)");
            s1.setColumnWidth(0, 18 * 256);
            s1.setColumnWidth(1, 36 * 256);
            s1.setColumnWidth(2, 46 * 256);
            s1.setColumnWidth(3, 52 * 256);

            Row rTitle = s1.createRow(0);
            rTitle.setHeightInPoints(28);
            Cell cTitle = rTitle.createCell(0);
            cTitle.setCellValue(blankTemplate ? ("＿＿＿＿＿＿＿＿＿＿＿" + title) : (title + " — " + projName));
            cTitle.setCellStyle(st.title);
            s1.addMergedRegion(new CellRangeAddress(0, 0, 0, 3));

            Row rMeta = s1.createRow(1);
            rMeta.setHeightInPoints(20);
            Cell cMeta = rMeta.createCell(0);
            cMeta.setCellValue(blankTemplate
                    ? "填报说明：请按实填写第3列【具体信息】，填写完成后可直接上传回系统自动导入。"
                    : String.format("项目：%s | 模板：%s | 状态：%s | 完备率：%s%%（%s/%s项） | 踏勘人：%s | 踏勘日期：%s",
                    projName,
                    SurveyTemplateRegistry.getTemplateShortLabel(tpl),
                    detail.get("surveyStatus"),
                    completeness.get("pct"), completeness.get("filledCount"), completeness.get("totalCount"),
                    SurveyTemplateRegistry.str(detail.get("surveyorName")),
                    SurveyTemplateRegistry.str(detail.get("surveyDate"))));
            cMeta.setCellStyle(st.meta);
            s1.addMergedRegion(new CellRangeAddress(1, 1, 0, 3));

            Row rHead = s1.createRow(2);
            rHead.setHeightInPoints(22);
            String[] headers1 = {"项目", "调研内容", "具体信息", "填写说明"};
            for (int i = 0; i < headers1.length; i++) {
                Cell cell = rHead.createCell(i);
                cell.setCellValue(headers1[i]);
                cell.setCellStyle(st.header);
            }

            int rowIdx = 3;
            int secStartRow = rowIdx;
            String prevSec = null;
            for (Map<String, Object> r : stdRows) {
                String sec = SurveyTemplateRegistry.str(r.get("section"));
                String item = SurveyTemplateRegistry.str(r.get("itemLabel"));
                String val = SurveyTemplateRegistry.str(r.get("valueText"));
                String guide = SurveyTemplateRegistry.str(r.get("guideText"));

                Row row = s1.createRow(rowIdx);
                Cell c0 = row.createCell(0);
                c0.setCellValue(sec);
                c0.setCellStyle(st.secCell);

                Cell c1 = row.createCell(1);
                c1.setCellValue(item);
                c1.setCellStyle(st.bodyLeft);

                Cell c2 = row.createCell(2);
                c2.setCellValue(val);
                c2.setCellStyle(st.bodyLeft);

                Cell c3 = row.createCell(3);
                c3.setCellValue(guide);
                c3.setCellStyle(st.guideLeft);

                int lines = Math.max(countLines(val), countLines(guide));
                row.setHeightInPoints(Math.max(20, Math.min(180, lines * 16 + 6)));

                if (prevSec != null && !prevSec.equals(sec)) {
                    if (rowIdx - 1 > secStartRow) {
                        s1.addMergedRegion(new CellRangeAddress(secStartRow, rowIdx - 1, 0, 0));
                    }
                    secStartRow = rowIdx;
                }
                prevSec = sec;
                rowIdx++;
            }
            if (rowIdx - 1 > secStartRow) {
                s1.addMergedRegion(new CellRangeAddress(secStartRow, rowIdx - 1, 0, 0));
            }

            // Sheet 2: 分栋建筑与供暖台账
            writeBuildingsSheet(wb, st, data);
            // Sheet 3: 近三年逐月费用账单
            writeMonthlyBillsSheet(wb, st, data);
            // Sheet 4: 照明空调与设备清查
            writeEquipmentSheet(wb, st, data);
            // Sheet 5: 附件清单与缺失项
            List<LoadProjectSurveyFile> files = detail.get("attachments") instanceof List
                    ? (List<LoadProjectSurveyFile>) detail.get("attachments")
                    : Collections.emptyList();
            List<Map<String, Object>> missing = SurveyTemplateRegistry.asListOfMap(completeness.get("missingItems"));
            writeAttachmentsAndMissingSheet(wb, st, files, missing);

            ExcelWatermarkHelper.apply(wb, null);
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    private void writeBuildingsSheet(XSSFWorkbook wb, Styles st, Map<String, Object> data) {
        Sheet s = wb.createSheet("分栋建筑与供暖台账");
        String[] cols = {"楼栋名称", "功能类型", "建筑面积(㎡)", "层数", "层高(m)", "朝向", "建成年代",
                "节能标准(%)", "暖气片更换", "更换年份", "暖气片形式", "锈蚀说明", "目标室温(℃)", "主管道长度(m)", "敷设方式", "是否破路", "备注"};
        writeRow(s, 0, cols, st.header);
        for (int i = 0; i < cols.length; i++) s.setColumnWidth(i, 15 * 256);

        Map<String, Object> heating = SurveyTemplateRegistry.asMap(data.get("heating"));
        int rIdx = 1;
        for (Map<String, Object> b : SurveyTemplateRegistry.asListOfMap(heating.get("buildings"))) {
            String[] vals = {
                    str(b.get("name")), str(b.get("funcType")), fmt(b.get("areaM2")), fmt(b.get("floors")),
                    fmt(b.get("floorHeightM")), str(b.get("orientation")), fmt(b.get("buildYear")), fmt(b.get("energyStandardPct")),
                    str(b.get("radiatorReplaced")), fmt(b.get("radiatorReplaceYear")), str(b.get("radiatorType")),
                    str(b.get("radiatorCorrosionDesc")), fmt(b.get("targetTempC")), fmt(b.get("pipeLengthM")),
                    str(b.get("pipeLayMode")), str(b.get("breakRoad")), str(b.get("remark"))
            };
            writeRow(s, rIdx++, vals, st.bodyLeft);
        }

        rIdx += 1;
        writeRow(s, rIdx++, new String[]{"超高(>3m)空间名称", "超高部分面积(㎡)", "实际层高(m)", "体积折算新增面积(㎡)"}, st.header);
        for (Map<String, Object> hc : SurveyTemplateRegistry.asListOfMap(heating.get("highCeilingSpaces"))) {
            writeRow(s, rIdx++, new String[]{
                    str(hc.get("name")), fmt(hc.get("areaM2")), fmt(hc.get("heightM")), fmt(hc.get("extraEquivAreaM2"))
            }, st.bodyLeft);
        }
    }

    private void writeMonthlyBillsSheet(XSSFWorkbook wb, Styles st, Map<String, Object> data) {
        Sheet s = wb.createSheet("历年及当年逐月费用与电量账单");
        String[] cols = {"能源类别", "年份", "全年/已产生合计", "1月", "2月", "3月", "4月", "5月", "6月", "7月", "8月", "9月", "10月", "11月", "12月"};
        writeRow(s, 0, cols, st.header);
        s.setColumnWidth(0, 16 * 256);
        for (int i = 1; i < cols.length; i++) s.setColumnWidth(i, 12 * 256);

        int rIdx = 1;
        Map<String, Object> elec = SurveyTemplateRegistry.asMap(data.get("electricity"));
        Map<String, Object> water = SurveyTemplateRegistry.asMap(data.get("water"));
        rIdx = appendMetricBillRows(s, rIdx, "电费(万元)", elec, "annualFees", "monthlyFees", st);
        rIdx = appendMetricBillRows(s, rIdx, "用电量(万kWh)", elec, "annualKwhs", "monthlyKwhs", st);
        rIdx = appendMetricBillRows(s, rIdx, "水费(万元)", water, "annualFees", "monthlyFees", st);
        if (hasAnyMetricData(water, "annualTons", "monthlyTons")) {
            rIdx = appendMetricBillRows(s, rIdx, "用水量(万t)", water, "annualTons", "monthlyTons", st);
        }
        rIdx = appendMetricBillRows(s, rIdx, "燃气费(万元)", SurveyTemplateRegistry.asMap(data.get("gas")), "annualFees", "monthlyFees", st);
        appendMetricBillRows(s, rIdx, "供暖费(万元)", SurveyTemplateRegistry.asMap(data.get("heating")), "annualFees", "monthlyFees", st);
    }

    private boolean hasAnyMetricData(Map<String, Object> sec, String annualKey, String monthlyKey) {
        for (Object v : SurveyTemplateRegistry.asMap(sec.get(annualKey)).values()) {
            if (SurveyTemplateRegistry.toDouble(v) != null) return true;
        }
        for (Object arrObj : SurveyTemplateRegistry.asMap(sec.get(monthlyKey)).values()) {
            if (arrObj instanceof List) {
                for (Object item : (List<?>) arrObj) {
                    if (SurveyTemplateRegistry.toDouble(item) != null) return true;
                }
            }
        }
        return false;
    }

    private int appendMetricBillRows(
            Sheet s, int rIdx, String label, Map<String, Object> sec, String annualKey, String monthlyKey, Styles st) {
        List<Integer> yrs = SurveyTemplateRegistry.getBillYears(sec);
        Map<String, Object> annual = SurveyTemplateRegistry.asMap(sec.get(annualKey));
        Map<String, Object> monthly = SurveyTemplateRegistry.asMap(sec.get(monthlyKey));
        for (Integer y : yrs) {
            String k = String.valueOf(y);
            String[] row = new String[15];
            row[0] = label;
            row[1] = k;
            row[2] = fmt(annual.get(k));
            Object mObj = monthly.get(k);
            if (mObj instanceof List) {
                List<?> ms = (List<?>) mObj;
                for (int m = 0; m < 12; m++) {
                    row[3 + m] = m < ms.size() ? fmt(ms.get(m)) : "";
                }
            } else {
                for (int m = 0; m < 12; m++) row[3 + m] = "";
            }
            writeRow(s, rIdx++, row, st.bodyLeft);
        }
        return rIdx;
    }

    private void writeEquipmentSheet(XSSFWorkbook wb, Styles st, Map<String, Object> data) {
        Sheet s = wb.createSheet("照明空调与设备清查");
        for (int i = 0; i < 7; i++) s.setColumnWidth(i, 18 * 256);
        int rIdx = 0;

        writeRow(s, rIdx++, new String[]{"【一】变压器清单", "类型", "单台容量(kVA)", "台数", "小计容量(kVA)", "型号系列", "运行状态"}, st.header);
        for (Map<String, Object> t : SurveyTemplateRegistry.asListOfMap(SurveyTemplateRegistry.asMap(data.get("electricity")).get("transformers"))) {
            Double cap = SurveyTemplateRegistry.toDouble(t.get("capacityKva"));
            Integer rawCnt = SurveyTemplateRegistry.toInt(t.get("count"));
            int cnt = (rawCnt != null && rawCnt > 0) ? rawCnt : 1;
            String subtotal = cap != null ? SurveyTemplateRegistry.fmtNum(cap * cnt) : "";
            writeRow(s, rIdx++, new String[]{
                    str(t.get("name")), str(t.get("transformerType")), fmt(cap),
                    String.valueOf(cnt), subtotal, str(t.get("model")), str(t.get("status"))
            }, st.bodyLeft);
        }

        rIdx++;
        writeRow(s, rIdx++, new String[]{"【二】老旧灯具清查区域", "灯具类型", "单灯功率(kW)", "数量(盏)", "日均时长(h)", "备注"}, st.header);
        for (Map<String, Object> l : SurveyTemplateRegistry.asListOfMap(SurveyTemplateRegistry.asMap(data.get("lighting")).get("oldLamps"))) {
            writeRow(s, rIdx++, new String[]{str(l.get("area")), str(l.get("lampType")), fmt(l.get("powerKw")), fmt(l.get("count")), fmt(l.get("dailyHours")), str(l.get("remark"))}, st.bodyLeft);
        }

        rIdx++;
        writeRow(s, rIdx++, new String[]{"【三】分体空调统计区域", "匹数/类型", "功率(kW)", "台数", "备注"}, st.header);
        for (Map<String, Object> ac : SurveyTemplateRegistry.asListOfMap(SurveyTemplateRegistry.asMap(data.get("hvac")).get("splitAcList"))) {
            writeRow(s, rIdx++, new String[]{str(ac.get("area")), str(ac.get("horsePower")), fmt(ac.get("powerKw")), fmt(ac.get("count")), str(ac.get("remark"))}, st.bodyLeft);
        }

        rIdx++;
        writeRow(s, rIdx++, new String[]{"【四】中央空调冷热源", "台数", "型号", "制冷量(kW)", "功率(kW/台)", "品牌", "使用年限"}, st.header);
        for (Map<String, Object> ch : SurveyTemplateRegistry.asListOfMap(SurveyTemplateRegistry.asMap(data.get("hvac")).get("centralChillers"))) {
            writeRow(s, rIdx++, new String[]{"冷热源主机", fmt(ch.get("count")), str(ch.get("model")), fmt(ch.get("coolingCapKw")), fmt(ch.get("powerKw")), str(ch.get("brand")), str(ch.get("serviceYears"))}, st.bodyLeft);
        }

        rIdx++;
        writeRow(s, rIdx++, new String[]{"【五】水龙头清查区域", "水龙头形式", "数量(个)", "备注"}, st.header);
        for (Map<String, Object> f : SurveyTemplateRegistry.asListOfMap(SurveyTemplateRegistry.asMap(data.get("water")).get("faucets"))) {
            writeRow(s, rIdx++, new String[]{str(f.get("area")), str(f.get("type")), fmt(f.get("count")), str(f.get("remark"))}, st.bodyLeft);
        }
    }

    private void writeAttachmentsAndMissingSheet(
            XSSFWorkbook wb, Styles st, List<LoadProjectSurveyFile> files, List<Map<String, Object>> missing) {
        Sheet s = wb.createSheet("附件清单与缺失项");
        for (int i = 0; i < 6; i++) s.setColumnWidth(i, 22 * 256);
        int rIdx = 0;

        writeRow(s, rIdx++, new String[]{"分类", "对应条目", "原始文件名", "大小(KB)", "上传人", "上传时间"}, st.header);
        for (LoadProjectSurveyFile f : files) {
            long kb = f.getFileSize() != null ? Math.max(1L, f.getFileSize() / 1024L) : 0L;
            writeRow(s, rIdx++, new String[]{
                    str(f.getSectionCode()), str(f.getItemLabel()), str(f.getOriginalName()),
                    String.valueOf(kb), str(f.getUploadBy()), f.getCreateTime() != null ? String.valueOf(f.getCreateTime()) : ""
            }, st.bodyLeft);
        }

        rIdx += 1;
        writeRow(s, rIdx++, new String[]{"待补齐项所属分类", "缺失调研条目", "填写说明"}, st.header);
        for (Map<String, Object> m : missing) {
            writeRow(s, rIdx++, new String[]{str(m.get("section")), str(m.get("itemLabel")), str(m.get("guideText"))}, st.bodyLeft);
        }
    }

    // ==================== 3. 分组/区域汇总总表导出 (.xlsx) ====================

    @SuppressWarnings("unchecked")
    public byte[] exportRollupExcel(Long rootProjectId) throws IOException {
        Map<String, Object> overview = surveyService.getTreeSurveyOverview(rootProjectId);
        List<Map<String, Object>> items = overview.get("items") instanceof List
                ? (List<Map<String, Object>>) overview.get("items")
                : Collections.emptyList();
        Map<String, Object> summary = SurveyTemplateRegistry.asMap(overview.get("summary"));
        String rootName = SurveyTemplateRegistry.str(overview.get("rootProjectName"));

        List<Map<String, Object>> pastThreeYearFees = SurveyTemplateRegistry.asListOfMap(summary.get("pastThreeYearFees"));
        boolean hasPastThreeYears = !pastThreeYearFees.isEmpty();

        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Styles st = new Styles(wb);
            Sheet s = wb.createSheet("区域收资进度汇总总表");
            List<String> colList = new ArrayList<>(Arrays.asList(
                    "序号", "项目名称", "所属分组", "收资模板", "状态", "完备率(%)", "单位全称", "联系人", "联系方式",
                    "建筑面积(㎡)", "屋顶面积(㎡)", "供暖面积(㎡)", "变压器(kVA)"));
            int yearColStartIdx = colList.size();
            if (hasPastThreeYears) {
                for (Map<String, Object> yf : pastThreeYearFees) {
                    colList.add(str(yf.get("year")) + "年水电气暖总费用(万元)");
                }
            } else {
                colList.addAll(Arrays.asList("年电费(万元)", "年水费(万元)", "年燃气费(万元)", "年供暖费(万元)", "能源总费用(万元)"));
            }
            int yearColEndIdx = colList.size() - 1;
            colList.add("附件数");
            String[] cols = colList.toArray(new String[0]);
            for (int i = 0; i < cols.length; i++) {
                int w = 14 * 256;
                if (i == 1 || i == 6) {
                    w = 24 * 256;
                } else if (hasPastThreeYears && i >= yearColStartIdx && i <= yearColEndIdx) {
                    w = 20 * 256;
                }
                s.setColumnWidth(i, w);
            }

            Row rt = s.createRow(0);
            rt.setHeightInPoints(26);
            Cell ct = rt.createCell(0);
            ct.setCellValue("【" + rootName + "】能源费用托管项目调研收资进度汇总总表");
            ct.setCellStyle(st.title);
            s.addMergedRegion(new CellRangeAddress(0, 0, 0, cols.length - 1));

            Row rm = s.createRow(1);
            Cell cm = rm.createCell(0);
            StringBuilder metaSb = new StringBuilder(String.format(
                    "项目总数：%s | 已建档：%s | 已完备/审核：%s | 平均完备率：%s%% | 合计建筑面积：%s ㎡",
                    summary.get("projectCount"), summary.get("startedCount"), summary.get("completedCount"),
                    summary.get("avgCompletenessPct"), summary.get("totalBuildingAreaM2")));
            if (hasPastThreeYears) {
                for (Map<String, Object> yf : pastThreeYearFees) {
                    metaSb.append(String.format(" | %s年水电气暖总费用：%s 万元", str(yf.get("year")), fmt(yf.get("totalWan"))));
                }
            } else {
                Double fallbackTotal = SurveyTemplateRegistry.toDouble(summary.get("totalEnergyFeeWan"));
                if (fallbackTotal != null && fallbackTotal > 0) {
                    metaSb.append(String.format(" | 合计能源费：%s 万元", summary.get("totalEnergyFeeWan")));
                }
            }
            cm.setCellValue(metaSb.toString());
            cm.setCellStyle(st.meta);
            s.addMergedRegion(new CellRangeAddress(1, 1, 0, cols.length - 1));

            writeRow(s, 2, cols, st.header);
            int rIdx = 3;
            int seq = 1;
            for (Map<String, Object> it : items) {
                List<String> rowVals = new ArrayList<>(Arrays.asList(
                        String.valueOf(seq++),
                        str(it.get("projectName")),
                        str(it.get("parentName")),
                        str(it.get("templateShortLabel")),
                        translateStatus(str(it.get("surveyStatus"))),
                        str(it.get("completenessPct")) + "%",
                        str(it.get("unitName")),
                        str(it.get("contactName")),
                        str(it.get("contactPhone")),
                        fmt(it.get("buildingAreaM2")),
                        fmt(it.get("roofAreaM2")),
                        fmt(it.get("heatingAreaM2")),
                        fmt(it.get("transformerTotalKva"))
                ));
                if (hasPastThreeYears) {
                    Map<String, Object> projYearsMap = SurveyTemplateRegistry.asMap(it.get("pastThreeYearFees"));
                    for (Map<String, Object> yf : pastThreeYearFees) {
                        Map<String, Object> projYf = SurveyTemplateRegistry.asMap(projYearsMap.get(str(yf.get("year"))));
                        Double totalWan = SurveyTemplateRegistry.toDouble(projYf.get("totalWan"));
                        rowVals.add((totalWan != null && totalWan > 0) ? fmt(totalWan) : "");
                    }
                } else {
                    rowVals.add(fmt(it.get("annualElecFeeWan")));
                    rowVals.add(fmt(it.get("annualWaterFeeWan")));
                    rowVals.add(fmt(it.get("annualGasFeeWan")));
                    rowVals.add(fmt(it.get("annualHeatingFeeWan")));
                    rowVals.add(fmt(it.get("totalEnergyFeeWan")));
                }
                rowVals.add(str(it.get("attachmentCount")));
                writeRow(s, rIdx++, rowVals.toArray(new String[0]), st.bodyLeft);
            }
            ExcelWatermarkHelper.apply(wb, null);
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    // ==================== 4. Excel / CSV 智能导入 ====================

    private static final long MAX_IMPORT_FILE_BYTES = 10L * 1024L * 1024L;
    private static final int MAX_IMPORT_ROWS = 2000;
    private static final Pattern PURE_NUMBER_PATTERN = Pattern.compile("^-?\\d+(?:\\.\\d+)?$");

    public Map<String, Object> importFromFile(
            Long projectId,
            MultipartFile file,
            String overrideTemplateType,
            String username) throws IOException {
        // 先校验项目可写权限与可读性，避免未授权请求触发大文件/POI 解析
        surveyService.assertLeafProjectEditable(projectId);
        Map<String, Object> existingDetail = surveyService.getSurveyDetail(projectId);

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择要导入的调研收资表文件 (.xlsx / .xls / .csv)！");
        }
        if (file.getSize() > MAX_IMPORT_FILE_BYTES) {
            throw new IllegalArgumentException("导入文件不能超过 10 MB！");
        }
        String name = file.getOriginalFilename() != null ? file.getOriginalFilename().trim().toLowerCase(Locale.ROOT) : "";
        boolean isExcel = name.endsWith(".xlsx") || name.endsWith(".xls");
        boolean isCsv = name.endsWith(".csv");
        if (!isExcel && !isCsv) {
            throw new IllegalArgumentException("仅支持导入 .xlsx / .xls / .csv 格式的调研收资表文件！");
        }
        List<String[]> rawRows;
        if (isExcel) {
            try (InputStream is = file.getInputStream()) {
                rawRows = readExcelRows(is);
            }
        } else {
            rawRows = readCsvRows(file.getBytes());
            if (rawRows.size() > MAX_IMPORT_ROWS) {
                rawRows = new ArrayList<>(rawRows.subList(0, MAX_IMPORT_ROWS));
            }
        }
        if (rawRows.isEmpty()) {
            throw new IllegalArgumentException("导入文件内容为空，无法解析！");
        }

        String detectedTpl = detectTemplateType(rawRows);
        String targetTpl = (overrideTemplateType != null && !overrideTemplateType.trim().isEmpty())
                ? SurveyTemplateRegistry.normalizeTemplateType(overrideTemplateType)
                : detectedTpl;

        LoadProject proj = existingDetail.get("project") instanceof LoadProject ? (LoadProject) existingDetail.get("project") : null;
        String fallbackName = proj != null ? proj.getProjectName() : "";

        Map<String, Object> surveyData = SurveyTemplateRegistry.createDefaultSurveyData(targetTpl, fallbackName);
        int recognized = applyParsedRowsToSurveyData(targetTpl, rawRows, surveyData);

        Map<String, Object> savePayload = new LinkedHashMap<>();
        savePayload.put("templateType", targetTpl);
        savePayload.put("surveyStatus", recognized >= 15 ? "COMPLETED" : "DRAFT");
        savePayload.put("surveyData", surveyData);

        Map<String, Object> updated = surveyService.saveSurvey(projectId, savePayload, username);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("recognizedCount", recognized);
        result.put("templateType", targetTpl);
        result.put("templateTitle", SurveyTemplateRegistry.getTemplateTitle(targetTpl));
        result.put("survey", updated);
        return result;
    }

    private List<String[]> readExcelRows(InputStream is) throws IOException {
        List<String[]> rows = new ArrayList<>();
        try (Workbook wb = WorkbookFactory.create(is)) {
            Sheet sheet = wb.getSheetAt(0);
            if (sheet == null) {
                return rows;
            }
            int lastRow = Math.min(sheet.getLastRowNum(), MAX_IMPORT_ROWS - 1);
            if (lastRow < 0) {
                return rows;
            }
            DataFormatter formatter = new DataFormatter();
            FormulaEvaluator evaluator = wb.getCreationHelper().createFormulaEvaluator();
            Map<String, String> mergedTopLeftValues = new HashMap<>();
            for (int i = 0; i < sheet.getNumMergedRegions(); i++) {
                CellRangeAddress region = sheet.getMergedRegion(i);
                int rStart = Math.max(0, region.getFirstRow());
                int rEnd = Math.min(region.getLastRow(), lastRow);
                int cStart = Math.max(0, region.getFirstColumn());
                int cEnd = Math.min(region.getLastColumn(), 3);
                if (rStart > rEnd || cStart > cEnd) {
                    continue;
                }
                Row r = sheet.getRow(region.getFirstRow());
                Cell c = r != null ? r.getCell(region.getFirstColumn()) : null;
                String val = formatCell(c, formatter, evaluator);
                for (int rr = rStart; rr <= rEnd; rr++) {
                    for (int cc = cStart; cc <= cEnd; cc++) {
                        mergedTopLeftValues.put(rr + ":" + cc, val);
                    }
                }
            }

            for (int r = 0; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;
                String[] cols = new String[4];
                for (int c = 0; c < 4; c++) {
                    String mVal = mergedTopLeftValues.get(r + ":" + c);
                    if (mVal != null) {
                        cols[c] = mVal;
                    } else {
                        cols[c] = formatCell(row.getCell(c), formatter, evaluator);
                    }
                }
                rows.add(cols);
            }
        }
        return rows;
    }

    private String formatCell(Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (cell == null) return "";
        try {
            return formatter.formatCellValue(cell, evaluator).trim();
        } catch (Throwable e) {
            try {
                return formatter.formatCellValue(cell).trim();
            } catch (Throwable ignored) {
                return "";
            }
        }
    }

    private List<String[]> readCsvRows(byte[] bytes) {
        String text = decodeCsvBytes(bytes);
        return parseRfc4180Csv(text);
    }

    private String decodeCsvBytes(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        String utf8 = new String(bytes, StandardCharsets.UTF_8);
        // 如果存在大量替换字符 U+FFFD，则回退 GBK
        if (utf8.indexOf('\uFFFD') >= 0) {
            try {
                return new String(bytes, Charset.forName("GBK"));
            } catch (Exception ignored) {
            }
        }
        return utf8;
    }

    /**
     * 完整 RFC4180 CSV 解析器：支持引号内换行、双引号转义("")
     */
    public static List<String[]> parseRfc4180Csv(String text) {
        List<String[]> rows = new ArrayList<>();
        if (text == null || text.isEmpty()) return rows;
        List<String> currentRow = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char ch = text.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(ch);
                }
            } else {
                if (ch == '"' && field.length() == 0) {
                    inQuotes = true;
                } else if (ch == ',') {
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                } else if (ch == '\r') {
                    if (i + 1 < len && text.charAt(i + 1) == '\n') {
                        i++;
                    }
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                    rows.add(currentRow.toArray(new String[0]));
                    currentRow.clear();
                } else if (ch == '\n') {
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                    rows.add(currentRow.toArray(new String[0]));
                    currentRow.clear();
                } else {
                    field.append(ch);
                }
            }
        }
        if (field.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(field.toString().trim());
            rows.add(currentRow.toArray(new String[0]));
        }
        return rows;
    }

    private String detectTemplateType(List<String[]> rawRows) {
        StringBuilder all = new StringBuilder();
        for (String[] r : rawRows) {
            for (String c : r) {
                if (c != null) all.append(c).append(' ');
            }
        }
        String joined = all.toString();
        if (joined.contains("学校能源费用托管") || joined.contains("在校学生人数") || joined.contains("寒暑假时间")) {
            return SurveyTemplateRegistry.TPL_SCHOOL;
        }
        if (joined.contains("医院能源费用托管") || joined.contains("床位数") || joined.contains("净化空调机组")) {
            return SurveyTemplateRegistry.TPL_HOSPITAL;
        }
        if (joined.contains("机关单位能源费用托管") || joined.contains("单位人数")) {
            return SurveyTemplateRegistry.TPL_GOV_AGENCY;
        }
        return SurveyTemplateRegistry.TPL_GOV_AGENCY;
    }

    @SuppressWarnings("unchecked")
    private int applyParsedRowsToSurveyData(String tpl, List<String[]> rawRows, Map<String, Object> surveyData) {
        Map<String, Object> general = SurveyTemplateRegistry.asMap(surveyData.get("general"));
        Map<String, Object> elec = SurveyTemplateRegistry.asMap(surveyData.get("electricity"));
        Map<String, Object> gas = SurveyTemplateRegistry.asMap(surveyData.get("gas"));
        Map<String, Object> water = SurveyTemplateRegistry.asMap(surveyData.get("water"));
        Map<String, Object> heating = SurveyTemplateRegistry.asMap(surveyData.get("heating"));
        Map<String, Object> hotWater = SurveyTemplateRegistry.asMap(surveyData.get("hotWater"));
        Map<String, Object> lighting = SurveyTemplateRegistry.asMap(surveyData.get("lighting"));
        Map<String, Object> hvac = SurveyTemplateRegistry.asMap(surveyData.get("hvac"));
        Map<String, Object> op = SurveyTemplateRegistry.asMap(surveyData.get("operation"));

        int count = 0;
        String currentSection = "";
        for (String[] row : rawRows) {
            String c0 = row.length > 0 && row[0] != null ? row[0].trim() : "";
            String c1 = row.length > 1 && row[1] != null ? row[1].trim() : "";
            String c2 = row.length > 2 && row[2] != null ? row[2].trim() : "";
            if (c1.isEmpty() || "调研内容".equals(c1) || c0.startsWith("＿") || c0.startsWith("填报说明")
                    || c0.contains("能源费用托管项目") || (c0.equals(c1) && c1.equals(c2))) {
                continue;
            }
            if (!c0.isEmpty()) {
                currentSection = c0;
            }
            if (c2.isEmpty() || isBlankPlaceholder(c2)) {
                continue;
            }
            String key = normalizeItemKey(c1);
            boolean matched = true;

            if (key.contains("单位名称")) {
                general.put("unitName", c2);
            } else if (key.equals("联系人")) {
                general.put("contactName", c2);
            } else if (key.equals("联系方式")) {
                general.put("contactPhone", c2);
            } else if (key.contains("建筑面积") && !key.contains("层高超3米")) {
                Double v = extractFirstNumber(c2);
                if (v != null) general.put("buildingAreaM2", v);
            } else if (key.contains("投运时间")) {
                general.put("commissionDate", c2);
            } else if (key.contains("房屋产权资料")) {
                general.put("propertyRightsStatus", c2.contains("齐全") && !c2.contains("不") ? "齐全" : "说明");
                general.put("propertyRightsDesc", c2);
            } else if (key.contains("楼层数")) {
                general.put("floorCount", c2);
            } else if (key.contains("屋顶面积")) {
                Double v = extractFirstNumber(c2);
                if (v != null) general.put("roofAreaM2", v);
            } else if (key.contains("屋顶结构及防水情况")) {
                List<String> structs = new ArrayList<>();
                if (c2.contains("平屋顶")) structs.add("平屋顶");
                if (c2.contains("坡屋顶")) structs.add("坡屋顶");
                if (c2.contains("曲面")) structs.add("曲面屋顶");
                if (!structs.isEmpty()) general.put("roofStructures", structs);
                general.put("roofDesc", c2);
            } else if (key.contains("教职工人数")) {
                Integer v = extractFirstInt(c2);
                if (v != null) general.put("staffCount", v);
            } else if (key.contains("在校学生人数")) {
                Integer v = extractFirstInt(c2);
                if (v != null) general.put("studentCount", v);
            } else if (key.contains("住校生人数")) {
                Integer v = extractFirstInt(c2);
                if (v != null) general.put("boardingStudentCount", v);
            } else if (key.contains("寒暑假时间")) {
                parseVacationField(c2, general);
            } else if (key.contains("职工人数")) {
                Integer v = extractFirstInt(c2);
                if (v != null) general.put("hospitalStaffCount", v);
            } else if (key.contains("床位数")) {
                Integer v = extractFirstInt(c2);
                if (v != null) general.put("bedCount", v);
            } else if (key.contains("住院人数")) {
                Integer v = extractFirstInt(c2);
                if (v != null) general.put("lastYearInpatients", v);
            } else if (key.contains("单位人数")) {
                Integer v = extractFirstInt(c2);
                if (v != null) general.put("agencyStaffCount", v);
            } else if (key.contains("变压器台数及容量")) {
                elec.put("transformerText", c2);
                Double kva = parseTransformerTotal(c2);
                if (kva != null) {
                    List<Map<String, Object>> trs = new ArrayList<>();
                    Map<String, Object> tr = new LinkedHashMap<>();
                    tr.put("name", "主变压器(导入)");
                    tr.put("capacityKva", kva);
                    tr.put("count", 1);
                    tr.put("model", c2);
                    tr.put("status", "在用");
                    trs.add(tr);
                    elec.put("transformers", trs);
                }
            } else if (key.contains("电压等级")) {
                elec.put("voltageLevel", c2);
            } else if (key.contains("电费")) {
                parseYearFeesIntoSection(c2, elec);
            } else if (key.contains("电价") && key.contains("结算方式")) {
                elec.put("priceSummaryText", c2);
                if (c2.contains("两部制")) elec.put("tariffSettlementMode", "两部制分时电价");
                else if (c2.contains("分时")) elec.put("tariffSettlementMode", "单一制分时电价");
                else if (c2.contains("固定")) elec.put("tariffSettlementMode", "单一制固定电价");
            } else if (key.contains("8760h") || key.contains("逐时负荷")) {
                elec.put("load8760Status", c2.contains("已") ? "已调取" : "协调中");
                elec.put("load8760Remark", c2);
            } else if (key.contains("电户号")) {
                elec.put("accountNo", c2);
            } else if (key.contains("燃气费") || (key.contains("燃气") && key.contains("费用"))) {
                parseYearFeesIntoSection(c2, gas);
            } else if (key.contains("燃气单价")) {
                parseGasPrice(c2, gas);
            } else if (key.contains("收费形式") && currentSection.contains("燃气")) {
                gas.put("pricingMode", c2);
            } else if (key.contains("供水单位")) {
                water.put("supplier", c2);
            } else if (key.contains("供水单价")) {
                Double v = extractFirstNumber(c2);
                if (v != null) water.put("unitPrice", v);
            } else if (key.contains("水费")) {
                parseYearFeesIntoSection(c2, water);
            } else if (key.contains("绿化用水")) {
                water.put("greeningDesc", c2);
                if (c2.contains("是")) water.put("greeningUseDomestic", "是");
            } else if (key.contains("主要用水方向")) {
                List<String> usages = new ArrayList<>();
                for (String u : Arrays.asList("净化后饮用", "卫生间", "洗浴", "食堂厨房", "绿化")) {
                    if (c2.contains(u)) usages.add(u);
                }
                if (!usages.isEmpty()) water.put("mainUsages", usages);
                water.put("mainUsagesRemark", c2);
            } else if (key.contains("水龙头形式及数量")) {
                water.put("faucetSummaryText", c2);
            } else if (key.contains("中水利用")) {
                water.put("reclaimedWaterDesc", c2);
            } else if (key.contains("供暖方式")) {
                heating.put("heatingMode", c2);
            } else if (key.contains("供暖单价")) {
                Double v = extractFirstNumber(c2);
                if (v != null) heating.put("unitPrice", v);
                heating.put("priceRemark", c2);
            } else if (key.contains("供暖面积")) {
                Double v = extractFirstNumber(c2);
                if (v != null) heating.put("heatingAreaM2", v);
            } else if (key.contains("供暖费")) {
                parseYearFeesIntoSection(c2, heating);
            } else if (key.contains("供暖时间")) {
                heating.put("heatingPeriodText", c2);
            } else if (key.contains("末端散热形式")) {
                List<String> terms = new ArrayList<>();
                for (String t : Arrays.asList("暖气片", "地暖", "风机盘管", "空调箱")) {
                    if (c2.contains(t)) terms.add(t);
                }
                if (!terms.isEmpty()) heating.put("terminalTypes", terms);
            } else if (key.contains("墙体保温")) {
                heating.put("wallInsulationDesc", c2);
                if (c2.contains("无")) heating.put("wallInsulationHas", "无");
                else if (c2.contains("有")) heating.put("wallInsulationHas", "有");
            } else if (key.contains("门窗形式")) {
                heating.put("windowDoorType", c2);
            } else if (key.contains("门窗密封")) {
                heating.put("windowDoorSealDesc", c2);
                for (String s : Arrays.asList("良好", "一般", "较差")) {
                    if (c2.contains(s)) heating.put("windowDoorSeal", s);
                }
            } else if (key.contains("分栋建筑清单")) {
                parseBuildingsFromText(c2, heating);
            } else if (key.contains("建成年代及节能设计标准")) {
                parseBuildingStandardsFromText(c2, heating);
            } else if (key.contains("暖气片更换情况")) {
                parseRadiatorsFromText(c2, heating);
            } else if (key.contains("供暖作息时间")) {
                Map<String, Object> ds = SurveyTemplateRegistry.asMap(heating.get("dailySchedule"));
                if (SurveyTemplateRegistry.TPL_HOSPITAL.equals(tpl)) {
                    ds.put("nightWeekendReduceDesc", c2);
                } else {
                    ds.put("workday", c2);
                }
            } else if (key.contains("室内温度要求")) {
                heating.put("tempRequirementSummary", c2);
            } else if (key.contains("层高超3米建筑面积")) {
                Double a = extractLabeledNumber(c2, "面积");
                Double h = extractLabeledNumber(c2, "层高");
                if (a != null || h != null) {
                    List<Map<String, Object>> hcs = new ArrayList<>();
                    Map<String, Object> hc = new LinkedHashMap<>();
                    hc.put("name", "超高空间(导入)");
                    hc.put("areaM2", a);
                    hc.put("heightM", h);
                    hcs.add(hc);
                    heating.put("highCeilingSpaces", hcs);
                }
            } else if (key.contains("热泵拟安装位置")) {
                Map<String, Object> site = SurveyTemplateRegistry.asMap(heating.get("heatPumpSite"));
                site.put("locationDesc", c2);
                Double a = extractLabeledNumber(c2, "面积");
                Double d = extractLabeledNumber(c2, "距离|楼距");
                if (a != null) site.put("availableAreaM2", a);
                if (d != null) site.put("nearestBuildingDistM", d);
            } else if (key.contains("配电柜至热泵电缆长度")) {
                Map<String, Object> cb = SurveyTemplateRegistry.asMap(heating.get("cableToHeatPump"));
                Double len = extractFirstNumber(c2);
                if (len != null) cb.put("lengthM", len);
                cb.put("routeDesc", c2);
            } else if (key.contains("热泵站至各栋主管道长度")) {
                heating.put("pipeToBuildingsNote", c2);
                parsePipeLengthsFromText(c2, heating);
            } else if (key.contains("拟选主机匹数")) {
                if (c2.contains("30匹") && c2.contains("60匹")) heating.put("recommendedHpUnit", "30匹+60匹组合");
                else if (c2.contains("30")) heating.put("recommendedHpUnit", "30匹");
                else if (c2.contains("60")) heating.put("recommendedHpUnit", "60匹");
                Double basis = extractLabeledNumber(c2, "依据");
                if (basis != null) heating.put("hpBasisAreaM2", basis);
                heating.put("hpSelectionRemark", c2);
            } else if (key.contains("是否供应生活热水")) {
                hotWater.put("enabled", !c2.equals("否") && !c2.contains("无"));
            } else if (key.contains("年供应吨数")) {
                Double v = extractFirstNumber(c2);
                if (v != null) hotWater.put("annualTons", v);
            } else if (key.contains("供应方式") && currentSection.contains("热水")) {
                List<String> modes = new ArrayList<>();
                for (String m : Arrays.asList("电锅炉", "燃煤锅炉", "天然气锅炉", "空气源热泵", "太阳能热水器")) {
                    if (c2.contains(m)) modes.add(m);
                }
                if (!modes.isEmpty()) hotWater.put("supplyModes", modes);
            } else if (key.contains("热水锅炉") || key.contains("太阳能热水器")) {
                hotWater.put("remark", c2);
            } else if (key.contains("节能灯具更换")) {
                lighting.put("ledRetrofitDesc", c2);
            } else if (key.contains("现有老旧灯管")) {
                List<Map<String, Object>> lamps = new ArrayList<>();
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("area", "导入汇总");
                l.put("lampType", "老旧灯管");
                l.put("remark", c2);
                lamps.add(l);
                lighting.put("oldLamps", lamps);
            } else if (key.contains("每日开灯时长")) {
                Double h = extractFirstNumber(c2);
                if (h != null) lighting.put("dailyHours", h);
                lighting.put("dailyHoursRemark", c2);
            } else if (key.contains("是否有地下停车场")) {
                lighting.put("hasUndergroundParking", c2.contains("是") || c2.contains("有"));
            } else if (key.contains("地下停车场照明情况")) {
                lighting.put("hasUndergroundParking", true);
                lighting.put("parkingLightingDesc", c2);
            } else if (key.contains("停车场灯管数量及功率")) {
                lighting.put("hasUndergroundParking", true);
                Double p = extractFirstNumber(c2);
                if (p != null) lighting.put("parkingLampPowerKw", p);
            } else if (key.contains("空调形式")) {
                List<String> ts = new ArrayList<>();
                for (String t : Arrays.asList("分体空调", "中央空调", "净化空调", "多联机")) {
                    if (c2.contains(t)) ts.add(t);
                }
                if (!ts.isEmpty()) hvac.put("hvacTypes", ts);
            } else if (key.contains("分体空调台数")) {
                Integer v = extractFirstInt(c2);
                if (v != null) hvac.put("splitAcTotalCount", v);
            } else if (key.contains("空调功率及台数")) {
                List<Map<String, Object>> acs = new ArrayList<>();
                Map<String, Object> ac = new LinkedHashMap<>();
                ac.put("area", "导入汇总");
                ac.put("remark", c2);
                acs.add(ac);
                hvac.put("splitAcList", acs);
            } else if (key.contains("空调运行情况")) {
                hvac.put("operationDesc", c2);
            } else if (key.contains("冷热源主机")) {
                Map<String, Object> ch = new LinkedHashMap<>();
                ch.put("model", c2);
                Double cap = extractLabeledNumber(c2, "制冷量");
                Double p = extractLabeledNumber(c2, "功率");
                if (cap != null) ch.put("coolingCapKw", cap);
                if (p != null) ch.put("powerKw", p);
                hvac.put("centralChillers", Collections.singletonList(ch));
            } else if (key.contains("冷却塔")) {
                Map<String, Object> ct = new LinkedHashMap<>();
                ct.put("model", c2);
                hvac.put("coolingTowers", Collections.singletonList(ct));
            } else if (key.contains("冷冻/冷却水泵")) {
                Map<String, Object> wp = new LinkedHashMap<>();
                wp.put("usageType", "冷冻/冷却水泵");
                wp.put("hasVfd", c2.contains("有变频") ? "有变频" : (c2.contains("无变频") ? "无变频" : c2));
                hvac.put("waterPumps", Collections.singletonList(wp));
            } else if (key.contains("末端设备")) {
                Map<String, Object> t = SurveyTemplateRegistry.asMap(hvac.get("terminals"));
                t.put("remark", c2);
            } else if (key.contains("多联机")) {
                Map<String, Object> v = SurveyTemplateRegistry.asMap(hvac.get("vrf"));
                v.put("hasVrf", !c2.equals("无"));
                v.put("remark", c2);
            } else if (key.contains("群控系统")) {
                Map<String, Object> gc = SurveyTemplateRegistry.asMap(hvac.get("groupControl"));
                gc.put("hasGroupControl", c2.contains("有") && !c2.contains("无"));
                gc.put("remark", c2);
            } else if (key.contains("服务范围及运行月份")) {
                Map<String, Object> ss = SurveyTemplateRegistry.asMap(hvac.get("serviceScope"));
                ss.put("buildingsDesc", c2);
            } else if (key.contains("净化空调机组")) {
                Map<String, Object> pu = new LinkedHashMap<>();
                pu.put("cleanLevel", c2);
                hvac.put("purificationUnits", Collections.singletonList(pu));
            } else if (key.contains("物业服务公司")) {
                op.put("propertyCompany", c2);
            } else if (key.contains("物业费")) {
                Double v = extractFirstNumber(c2);
                if (v != null) op.put("propertyFeeWan", v);
            } else if (key.contains("自主运维情况")) {
                op.put("selfMaintDesc", c2);
                op.put("selfMaintHas", c2.contains("无") ? "否" : "是");
            } else if (key.contains("外委情况")) {
                op.put("outsourceDesc", c2);
                op.put("outsourceHas", c2.contains("无") ? "否" : "是");
            } else if (key.contains("备品备件")) {
                op.put("sparePartsBoundary", c2);
            } else {
                matched = false;
            }
            if (matched) {
                count++;
            }
        }
        return count;
    }

    @SuppressWarnings("unchecked")
    private void parseYearFeesIntoSection(String text, Map<String, Object> sec) {
        Map<String, Object> fees = SurveyTemplateRegistry.asMap(sec.get("annualFees"));
        Map<String, Object> kwhs = sec.get("annualKwhs") instanceof Map ? (Map<String, Object>) sec.get("annualKwhs") : null;
        Map<String, Object> vols = sec.get("annualVolumes") instanceof Map ? (Map<String, Object>) sec.get("annualVolumes") : null;
        Map<String, Object> tons = sec.get("annualTons") instanceof Map ? (Map<String, Object>) sec.get("annualTons") : null;
        List<Integer> yrs = SurveyTemplateRegistry.getBillYears(sec);
        Matcher m = Pattern.compile("(20\\d{2})\\s*[：:年]\\s*([^\\r\\n]+)").matcher(text);
        boolean found = false;
        while (m.find()) {
            String yStr = m.group(1);
            String body = m.group(2);
            Double val = extractFirstNumber(body);
            int y = Integer.parseInt(yStr);
            if (val != null) {
                fees.put(yStr, val);
                if (!yrs.contains(y)) yrs.add(y);
                found = true;
            }
            if (kwhs != null) {
                Matcher km = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*万\\s*kWh", Pattern.CASE_INSENSITIVE).matcher(body);
                if (km.find()) kwhs.put(yStr, Double.parseDouble(km.group(1)));
            }
            if (vols != null) {
                Matcher vm = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*万\\s*m³", Pattern.CASE_INSENSITIVE).matcher(body);
                if (vm.find()) vols.put(yStr, Double.parseDouble(vm.group(1)));
            }
            if (tons != null) {
                Matcher tm = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*万\\s*t", Pattern.CASE_INSENSITIVE).matcher(body);
                if (tm.find()) tons.put(yStr, Double.parseDouble(tm.group(1)));
            }
        }
        if (found) {
            Collections.sort(yrs);
            sec.put("billYears", yrs);
        } else {
            Double v = extractFirstNumber(text);
            if (v != null && !yrs.isEmpty()) {
                fees.put(String.valueOf(yrs.get(yrs.size() - 1)), v);
            }
        }
    }

    private void parseGasPrice(String text, Map<String, Object> gas) {
        Double hp = extractLabeledNumber(text, "供暖季");
        Double nhp = extractLabeledNumber(text, "非供暖季");
        if (hp != null) gas.put("heatingSeasonPrice", hp);
        if (nhp != null) gas.put("nonHeatingSeasonPrice", nhp);
        if (hp == null && nhp == null) {
            Double v = extractFirstNumber(text);
            if (v != null) gas.put("unitPrice", v);
        }
    }

    private void parseVacationField(String text, Map<String, Object> general) {
        for (String line : text.split("[\\r\\n]+")) {
            Matcher m = Pattern.compile("([0-9]{4}[-/.年][0-9]{1,2}[-/.月][0-9]{1,2}日?|[0-9]{1,2}[-/.月][0-9]{1,2}日?)\\s*[-~至—]+\\s*([0-9]{4}[-/.年][0-9]{1,2}[-/.月][0-9]{1,2}日?|[0-9]{1,2}[-/.月][0-9]{1,2}日?)").matcher(line);
            if (m.find()) {
                if (line.contains("寒假")) {
                    general.put("winterVacationStart", m.group(1));
                    general.put("winterVacationEnd", m.group(2));
                } else if (line.contains("暑")) {
                    general.put("summerVacationStart", m.group(1));
                    general.put("summerVacationEnd", m.group(2));
                }
            }
        }
        general.put("vacationRemark", text);
    }

    private void parseBuildingsFromText(String text, Map<String, Object> heating) {
        List<Map<String, Object>> buildings = SurveyTemplateRegistry.asListOfMap(heating.get("buildings"));
        String[] lines = text.split("[\\r\\n]+");
        for (String line : lines) {
            String clean = line.replaceAll("^[①②③④⑤⑥⑦⑧⑨⑩\\d.、\\s]+", "").trim();
            if (clean.isEmpty()) continue;
            String[] segs = clean.split("[｜|]");
            String name = segs[0].split("[：:]")[0].trim();
            if (name.isEmpty()) continue;
            Map<String, Object> target = findOrAddBuilding(buildings, name);
            if (segs.length >= 2) {
                Double a = extractFirstNumber(segs[1]);
                if (a != null) target.put("areaM2", a);
            }
            if (segs.length >= 3) {
                Integer fl = extractFirstInt(segs[2]);
                if (fl != null) target.put("floors", fl);
            }
            if (segs.length >= 4) {
                Double fh = extractFirstNumber(segs[3]);
                if (fh != null) target.put("floorHeightM", fh);
            }
            if (segs.length >= 5 && !"-".equals(segs[4].trim())) {
                target.put("orientation", segs[4].trim());
            }
            if (segs.length >= 6) {
                Integer yr = extractFirstInt(segs[5]);
                if (yr != null) target.put("buildYear", yr);
            }
        }
        heating.put("buildings", buildings);
    }

    private void parseBuildingStandardsFromText(String text, Map<String, Object> heating) {
        List<Map<String, Object>> buildings = SurveyTemplateRegistry.asListOfMap(heating.get("buildings"));
        for (String line : text.split("[\\r\\n]+")) {
            String[] kv = line.split("[：:]", 2);
            if (kv.length < 2) continue;
            Map<String, Object> b = findOrAddBuilding(buildings, kv[0].trim());
            Matcher ym = Pattern.compile("(19\\d{2}|20\\d{2})\\s*年").matcher(kv[1]);
            if (ym.find()) b.put("buildYear", Integer.parseInt(ym.group(1)));
            Matcher pm = Pattern.compile("节能\\s*(\\d+(?:\\.\\d+)?)\\s*%?").matcher(kv[1]);
            if (pm.find()) b.put("energyStandardPct", Double.parseDouble(pm.group(1)));
        }
    }

    private void parseRadiatorsFromText(String text, Map<String, Object> heating) {
        List<Map<String, Object>> buildings = SurveyTemplateRegistry.asListOfMap(heating.get("buildings"));
        for (String line : text.split("[\\r\\n]+")) {
            String[] kv = line.split("[：:]", 2);
            if (kv.length < 2) continue;
            Map<String, Object> b = findOrAddBuilding(buildings, kv[0].trim());
            if (kv[1].contains("已换")) b.put("radiatorReplaced", "已换");
            else if (kv[1].contains("未换")) b.put("radiatorReplaced", "未换");
            b.put("radiatorCorrosionDesc", kv[1].trim());
        }
    }

    private void parsePipeLengthsFromText(String text, Map<String, Object> heating) {
        List<Map<String, Object>> buildings = SurveyTemplateRegistry.asListOfMap(heating.get("buildings"));
        for (Map<String, Object> b : buildings) {
            String bName = SurveyTemplateRegistry.str(b.get("name"));
            if (bName.isEmpty()) continue;
            Matcher m = Pattern.compile(Pattern.quote(bName) + "\\s*(\\d+(?:\\.\\d+)?)\\s*m").matcher(text);
            if (m.find()) {
                b.put("pipeLengthM", Double.parseDouble(m.group(1)));
            }
        }
    }

    private Map<String, Object> findOrAddBuilding(List<Map<String, Object>> buildings, String name) {
        for (Map<String, Object> b : buildings) {
            if (name.equals(SurveyTemplateRegistry.str(b.get("name")))) {
                return b;
            }
        }
        Map<String, Object> created = new LinkedHashMap<>();
        created.put("name", name);
        created.put("funcType", name);
        buildings.add(created);
        return created;
    }

    private boolean isBlankPlaceholder(String c2) {
        String s = c2.replaceAll("[\\s　：:—\\-□/（）()m㎡℃台个年%①②③④至与、]", "");
        return s.isEmpty() || s.matches("^(20\\d{2})+$") || s.equals("供暖季非供暖季");
    }

    private String normalizeItemKey(String s) {
        return s.replace("（", "(").replace("）", ")").replaceAll("\\s+", "");
    }

    private Double extractFirstNumber(String text) {
        if (text == null) return null;
        Matcher m = Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(text);
        return m.find() ? Double.parseDouble(m.group(1)) : null;
    }

    private Integer extractFirstInt(String text) {
        Double d = extractFirstNumber(text);
        return d != null ? (int) Math.round(d) : null;
    }

    private Double extractLabeledNumber(String text, String labelRegex) {
        if (text == null) return null;
        Matcher m = Pattern.compile("(?:^|[\\s；;，,（(])(?:" + labelRegex + ")[：:\\s]*(\\d+(?:\\.\\d+)?)").matcher(text);
        return m.find() ? Double.parseDouble(m.group(1)) : null;
    }

    private Double parseTransformerTotal(String text) {
        Matcher sumM = Pattern.compile("合计\\s*(\\d+(?:\\.\\d+)?)\\s*kVA", Pattern.CASE_INSENSITIVE).matcher(text);
        if (sumM.find()) return Double.parseDouble(sumM.group(1));
        Matcher mulM = Pattern.compile("(\\d+)\\s*[台×*]\\s*(\\d+(?:\\.\\d+)?)\\s*(?:kVA|KVA)", Pattern.CASE_INSENSITIVE).matcher(text);
        if (mulM.find()) return Integer.parseInt(mulM.group(1)) * Double.parseDouble(mulM.group(2));
        return extractFirstNumber(text);
    }

    public static String sanitizeSpreadsheetCell(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        char first = s.charAt(0);
        if (first == '=' || first == '+' || first == '@' || first == '\t' || first == '\r') {
            return "'" + s;
        }
        if (first == '-' && !PURE_NUMBER_PATTERN.matcher(s.trim()).matches()) {
            return "'" + s;
        }
        return s;
    }

    private String csvCell(String s) {
        String safe = sanitizeSpreadsheetCell(s);
        boolean needQuote = safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r");
        if (!needQuote) return safe;
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }

    private void writeRow(Sheet s, int rowIdx, String[] vals, CellStyle style) {
        Row r = s.createRow(rowIdx);
        r.setHeightInPoints(20);
        for (int i = 0; i < vals.length; i++) {
            Cell c = r.createCell(i);
            c.setCellValue(sanitizeSpreadsheetCell(vals[i]));
            c.setCellStyle(style);
        }
    }

    private int countLines(String s) {
        if (s == null || s.isEmpty()) return 1;
        int c = 1;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\n') c++;
        }
        return c;
    }

    private String translateStatus(String st) {
        if ("COMPLETED".equals(st)) return "已完备";
        if ("REVIEWED".equals(st)) return "已审核";
        if ("DRAFT".equals(st)) return "草稿";
        return "未填报";
    }

    private String str(Object o) { return SurveyTemplateRegistry.str(o); }
    private String fmt(Object o) { return SurveyTemplateRegistry.fmtNum(o); }

    private static class Styles {
        final CellStyle title;
        final CellStyle meta;
        final CellStyle header;
        final CellStyle secCell;
        final CellStyle bodyLeft;
        final CellStyle guideLeft;

        Styles(Workbook wb) {
            Font fTitle = wb.createFont();
            fTitle.setBold(true);
            fTitle.setFontHeightInPoints((short) 13);
            fTitle.setColor(IndexedColors.WHITE.getIndex());
            title = wb.createCellStyle();
            title.setFont(fTitle);
            title.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            title.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            title.setAlignment(HorizontalAlignment.CENTER);
            title.setVerticalAlignment(VerticalAlignment.CENTER);

            Font fMeta = wb.createFont();
            fMeta.setFontHeightInPoints((short) 10);
            meta = wb.createCellStyle();
            meta.setFont(fMeta);
            meta.setFillForegroundColor(IndexedColors.PALE_BLUE.getIndex());
            meta.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            meta.setAlignment(HorizontalAlignment.LEFT);
            meta.setVerticalAlignment(VerticalAlignment.CENTER);

            Font fHead = wb.createFont();
            fHead.setBold(true);
            fHead.setFontHeightInPoints((short) 10);
            header = wb.createCellStyle();
            header.setFont(fHead);
            header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setAlignment(HorizontalAlignment.CENTER);
            header.setVerticalAlignment(VerticalAlignment.CENTER);
            setBorder(header);

            Font fSec = wb.createFont();
            fSec.setBold(true);
            fSec.setFontHeightInPoints((short) 10);
            secCell = wb.createCellStyle();
            secCell.setFont(fSec);
            secCell.setAlignment(HorizontalAlignment.CENTER);
            secCell.setVerticalAlignment(VerticalAlignment.CENTER);
            secCell.setWrapText(true);
            setBorder(secCell);

            bodyLeft = wb.createCellStyle();
            bodyLeft.setAlignment(HorizontalAlignment.LEFT);
            bodyLeft.setVerticalAlignment(VerticalAlignment.CENTER);
            bodyLeft.setWrapText(true);
            setBorder(bodyLeft);

            Font fGuide = wb.createFont();
            fGuide.setColor(IndexedColors.GREY_50_PERCENT.getIndex());
            fGuide.setFontHeightInPoints((short) 9);
            guideLeft = wb.createCellStyle();
            guideLeft.setFont(fGuide);
            guideLeft.setAlignment(HorizontalAlignment.LEFT);
            guideLeft.setVerticalAlignment(VerticalAlignment.CENTER);
            guideLeft.setWrapText(true);
            setBorder(guideLeft);
        }

        private void setBorder(CellStyle cs) {
            cs.setBorderTop(BorderStyle.THIN);
            cs.setBorderBottom(BorderStyle.THIN);
            cs.setBorderLeft(BorderStyle.THIN);
            cs.setBorderRight(BorderStyle.THIN);
        }
    }
}
