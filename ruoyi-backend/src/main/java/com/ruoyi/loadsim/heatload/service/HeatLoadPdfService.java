package com.ruoyi.loadsim.heatload.service;

import com.ruoyi.license.ExcelWatermarkHelper;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.*;
import com.ruoyi.loadsim.heatload.engine.HeatLoadEnums;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 标准 A4《供暖设计热负荷计算书》PDF 离线矢量渲染服务（Apache PDFBox 2.0 + 内置开源 NotoSerifSC 子集）
 */
@Service
public class HeatLoadPdfService {

    private static final float PAGE_W = PDRectangle.A4.getWidth();   // 595.28 pt
    private static final float PAGE_H = PDRectangle.A4.getHeight();  // 841.89 pt
    private static final float MARGIN_X = 52f;
    private static final float MARGIN_TOP = 54f;
    private static final float MARGIN_BOTTOM = 54f;
    private static final float CONTENT_W = PAGE_W - 2 * MARGIN_X;

    private static final String CLASSPATH_REGULAR = "/fonts/NotoSerifSC-Regular-subset.ttf";
    private static final String CLASSPATH_BOLD = "/fonts/NotoSerifSC-Bold-subset.ttf";

    private static final Color COLOR_BLACK = new Color(0x11, 0x18, 0x27);
    private static final Color COLOR_SUB = new Color(0x55, 0x55, 0x55);
    private static final Color COLOR_LINE = new Color(0x33, 0x33, 0x33);
    private static final Color COLOR_HEAD_BG = new Color(0xEE, 0xF0, 0xF3);
    private static final Color COLOR_TOTAL_BG = new Color(0xF6, 0xF7, 0xF9);

    @Value("${loadsim.pdf.font-path:}")
    private String externalFontPath;

    public byte[] generateReportPdf(
            HeatLoadConfig config,
            HeatLoadResult result,
            String scenarioKey,
            boolean includeParamAppendix,
            boolean includeComparison,
            ReportMeta overrideMeta,
            String fallbackProjectName,
            String fallbackCalculator) throws IOException {

        String useKey = (scenarioKey != null && config.getScenarios().containsKey(scenarioKey)
                && result.getScenarios().containsKey(scenarioKey))
                ? scenarioKey
                : result.getActiveScenario();
        ScenarioConfig sc = config.getScenarios().get(useKey);
        ScenarioResult sr = result.getScenarios().get(useKey);
        if (sc == null || sr == null) {
            throw new IllegalArgumentException("未找到可导出的热负荷计算工况结果: " + useKey);
        }

        ReportMeta meta = mergeMeta(config.getReportMeta(), overrideMeta, fallbackProjectName, fallbackCalculator);
        GlobalParams g = sc.getGlobal() != null ? sc.getGlobal() : new GlobalParams();
        TotalsResult totals = sr.getTotals();

        try (PDDocument doc = new PDDocument()) {
            PDFont fontRegular = loadFont(doc, CLASSPATH_REGULAR, false);
            PDFont fontBold = loadFont(doc, CLASSPATH_BOLD, true);

            // ========== 第 1 页：主计算书 ==========
            PdfCursor cur = new PdfCursor(doc, fontRegular, fontBold);
            cur.newPage();

            // 居中主标题与英文副标题
            cur.drawCenteredText("供 暖 设 计 热 负 荷 计 算 书", fontBold, 20f, COLOR_BLACK, 24f);
            String stageText = meta.getCalcStage() != null && !meta.getCalcStage().trim().isEmpty()
                    ? meta.getCalcStage().trim() : "方案设计";
            cur.drawCenteredText("DESIGN HEAT LOAD CALCULATION SHEET  ·  " + stageText, fontRegular, 9.5f, COLOR_SUB, 24f);

            // 工程基础信息两列表（带下划线）
            DecimalFormat df1 = new DecimalFormat("#,##0.0");
            DecimalFormat df0 = new DecimalFormat("#,##0");
            String[][] headerPairs = {
                    {"工程名称：", nonEmpty(meta.getProjectTitle(), fallbackProjectName), "建设地点：", nonEmpty(g.getCityName(), "")},
                    {"建设单位：", nonEmpty(meta.getBuilderUnit(), ""), "计算阶段：", stageText},
                    {"计算人：", nonEmpty(meta.getCalculatorName(), fallbackCalculator), "校核人：", nonEmpty(meta.getCheckerName(), "")},
                    {"计算日期：", LocalDate.now().toString(), "供暖面积：", df0.format(totals.getAreaM2()) + " ㎡"},
                    {"工程总热负荷：", df1.format(totals.getDesignLoadKw()) + " kW", "工程热指标：",
                            (totals.getHeatIndexWm2() != null ? df1.format(totals.getHeatIndexWm2()) : "-") + " W/㎡"}
            };
            drawHeaderInfoGrid(cur, headerPairs);
            cur.advance(14f);

            // 一、设计热负荷汇总
            cur.drawLeftText("一、设计热负荷汇总", fontBold, 12.5f, COLOR_BLACK, 20f);
            float[] sumCols = {120f, 78f, 78f, 82f, 67f, CONTENT_W - 425f};
            String[] sumHeaders = {"热区", "围护传热 kW", "冷风负荷 kW", "设计热负荷 kW", "热指标 W/㎡", "供暖面积 ㎡"};
            int[] sumAlign = {0, 2, 2, 2, 2, 2}; // 0=left, 1=center, 2=right

            cur.drawTableRow(sumCols, sumHeaders, sumAlign, fontBold, 9.5f, 22f, COLOR_HEAD_BG);
            for (ZoneResult zr : sr.getZones()) {
                if (cur.remainingHeight() < 26f) {
                    cur.newPage();
                    cur.drawTableRow(sumCols, sumHeaders, sumAlign, fontBold, 9.5f, 22f, COLOR_HEAD_BG);
                }
                String[] cells = {
                        nonEmpty(zr.getName(), ""),
                        df1.format(zr.getEnvelopeKw()),
                        df1.format(zr.getInfiltrationKw()),
                        df1.format(zr.getDesignLoadKw()),
                        zr.getHeatIndexWm2() != null ? df1.format(zr.getHeatIndexWm2()) : "-",
                        df0.format(zr.getAreaM2())
                };
                cur.drawTableRow(sumCols, cells, sumAlign, fontRegular, 9.5f, 20f, null);
            }
            String[] totCells = {
                    "合计",
                    df1.format(totals.getEnvelopeKw()),
                    df1.format(totals.getInfiltrationKw()),
                    df1.format(totals.getDesignLoadKw()),
                    totals.getHeatIndexWm2() != null ? df1.format(totals.getHeatIndexWm2()) : "-",
                    df0.format(totals.getAreaM2())
            };
            cur.drawTableRow(sumCols, totCells, sumAlign, fontBold, 9.5f, 22f, COLOR_TOTAL_BG);
            cur.advance(16f);

            // 二、结论
            if (cur.remainingHeight() < 155f) {
                cur.newPage();
            }
            cur.drawLeftText("二、结论", fontBold, 12.5f, COLOR_BLACK, 18f);
            String subjectPrefix = "学校".equals(g.getBuildingType()) ? "全校" : "本项目";
            String conclusion = String.format(Locale.ROOT,
                    "%s（%s）设计热负荷合计 %s kW，综合热指标 %s W/㎡，供暖面积合计 %s ㎡；室外计算温度 %s ℃（%s），末端形式：%s。",
                    subjectPrefix,
                    nonEmpty(sc.getLabel(), "现状基准工况"),
                    df1.format(totals.getDesignLoadKw()),
                    totals.getHeatIndexWm2() != null ? df1.format(totals.getHeatIndexWm2()) : "-",
                    df0.format(totals.getAreaM2()),
                    df1.format(g.getOutdoorTempC() != null ? g.getOutdoorTempC() : -15.3),
                    nonEmpty(g.getOutdoorTempSource(), "GB 50736-2012"),
                    HeatLoadEnums.Terminal.fromCodeOrLabel(g.getTerminal()).getLabel());
            cur.drawWrappedText(conclusion, fontRegular, 10f, COLOR_BLACK, 16f);
            cur.drawWrappedText("说明：本结果系最冷设计工况峰值热功率（kW），用于热源及末端设备容量选型，不代表采暖季累计耗热量（GJ）。",
                    fontRegular, 8.5f, COLOR_SUB, 14f);
            cur.advance(14f);

            // 三、签署
            cur.drawLeftText("三、签署", fontBold, 12.5f, COLOR_BLACK, 20f);
            drawSignatureBlock(cur, meta);

            // ========== 可选附录 A：计算参数与围护冷风明细 ==========
            if (includeParamAppendix) {
                cur.newPage();
                cur.drawLeftText("附录 A、热负荷计算参数与围护/冷风明细", fontBold, 13f, COLOR_BLACK, 20f);
                String globalLine = String.format(Locale.ROOT,
                        "城市：%s（Tw = %.1f ℃，%s）  |  建筑类型：%s  |  全局年代：%s  |  末端：%s  |  开窗系数 α = %.2f  |  计入得热：%s",
                        nonEmpty(g.getCityName(), ""),
                        g.getOutdoorTempC() != null ? g.getOutdoorTempC() : 0.0,
                        nonEmpty(g.getOutdoorTempSource(), ""),
                        nonEmpty(g.getBuildingType(), "公建"),
                        eraLabel(g.getEra()),
                        HeatLoadEnums.Terminal.fromCodeOrLabel(g.getTerminal()).getLabel(),
                        g.getAlpha() != null ? g.getAlpha() : 0.30,
                        g.isIncludeGains() ? "是" : "否");
                cur.drawWrappedText(globalLine, fontRegular, 8.5f, COLOR_SUB, 13f);
                cur.advance(8f);

                // A.1 热区基本参数
                cur.drawLeftText("A.1 热区几何与室内参数", fontBold, 10.5f, COLOR_BLACK, 16f);
                float[] p1Cols = {74f, 48f, 30f, 38f, 38f, 44f, 42f, 40f, CONTENT_W - 354f};
                String[] p1H = {"热区", "面积㎡", "层数", "层高m", "净高m", "周长m", "窗墙比", "室温℃", "墙/窗/屋/地 U 值"};
                int[] p1A = {0, 2, 1, 2, 2, 2, 2, 2, 0};
                cur.drawTableRow(p1Cols, p1H, p1A, fontBold, 8.2f, 19f, COLOR_HEAD_BG);
                List<ZoneInput> zInputs = sc.getZones() != null ? sc.getZones() : new ArrayList<>();
                for (int i = 0; i < zInputs.size(); i++) {
                    ZoneInput zi = zInputs.get(i);
                    ZoneResult zr = i < sr.getZones().size() ? sr.getZones().get(i) : null;
                    if (cur.remainingHeight() < 24f) {
                        cur.newPage();
                        cur.drawTableRow(p1Cols, p1H, p1A, fontBold, 8.2f, 19f, COLOR_HEAD_BG);
                    }
                    String uStr = formatZoneUs(zr);
                    String[] row = {
                            nonEmpty(zi.getName(), ""),
                            zi.getAreaM2() != null ? df0.format(zi.getAreaM2()) : "-",
                            zi.getFloors() != null ? String.valueOf(zi.getFloors()) : "-",
                            zi.getStructHeightM() != null ? df1.format(zi.getStructHeightM()) : "-",
                            zi.getNetHeightM() != null ? df1.format(zi.getNetHeightM()) : "-",
                            zi.getPerimeterM() != null ? df1.format(zi.getPerimeterM()) : "-",
                            zi.getWwr() != null ? String.format(Locale.ROOT, "%.3f", zi.getWwr()) : "-",
                            zi.getIndoorTempC() != null ? df1.format(zi.getIndoorTempC()) : "-",
                            uStr
                    };
                    cur.drawTableRow(p1Cols, row, p1A, fontRegular, 8.0f, 18f, null);
                }
                cur.advance(12f);

                // A.2 冷风渗透与高度附加明细
                if (cur.remainingHeight() < 80f) cur.newPage();
                cur.drawLeftText("A.2 冷风渗透、高度附加与逐面失热汇总", fontBold, 10.5f, COLOR_BLACK, 16f);
                float[] p2Cols = {82f, 44f, 52f, 56f, 54f, 60f, 60f, CONTENT_W - 408f};
                String[] p2H = {"热区", "ΔT ℃", "高度附加", "综合换气n", "体积 ㎥", "围护 kW", "冷风 kW", "白天净负荷 kW"};
                int[] p2A = {0, 2, 2, 2, 2, 2, 2, 2};
                cur.drawTableRow(p2Cols, p2H, p2A, fontBold, 8.2f, 19f, COLOR_HEAD_BG);
                for (ZoneResult zr : sr.getZones()) {
                    if (cur.remainingHeight() < 24f) {
                        cur.newPage();
                        cur.drawTableRow(p2Cols, p2H, p2A, fontBold, 8.2f, 19f, COLOR_HEAD_BG);
                    }
                    String[] row = {
                            nonEmpty(zr.getName(), ""),
                            df1.format(zr.getDeltaT()),
                            String.format(Locale.ROOT, "%.1f%%", zr.getHeightAddRate() * 100.0),
                            String.format(Locale.ROOT, "%.3f", zr.getNTotal()),
                            df0.format(zr.getVolumeM3()),
                            df1.format(zr.getEnvelopeKw()),
                            df1.format(zr.getInfiltrationKw()),
                            zr.getDayNetLoadKw() != null ? df1.format(zr.getDayNetLoadKw()) : "—"
                    };
                    cur.drawTableRow(p2Cols, row, p2A, fontRegular, 8.2f, 18f, null);
                }
            }

            // ========== 可选附录 B：现状基准 vs 围护节能改造后对比 ==========
            if (includeComparison && result.getComparison() != null) {
                ScenarioComparison cmp = result.getComparison();
                cur.newPage();
                cur.drawLeftText("附录 B、现状基准与围护节能改造后热负荷对比", fontBold, 13f, COLOR_BLACK, 20f);
                String summaryCmp = String.format(Locale.ROOT,
                        "改造前设计热负荷 %s kW（%s W/㎡） → 改造后 %s kW（%s W/㎡），峰值热负荷削减 %s kW（降幅 %.1f%%），其中围护传热削减 %s kW、冷风负荷削减 %s kW。",
                        df1.format(cmp.getBaselineLoadKw()),
                        cmp.getBaselineHeatIndexWm2() != null ? df1.format(cmp.getBaselineHeatIndexWm2()) : "-",
                        df1.format(cmp.getRetrofitLoadKw()),
                        cmp.getRetrofitHeatIndexWm2() != null ? df1.format(cmp.getRetrofitHeatIndexWm2()) : "-",
                        df1.format(cmp.getSavedLoadKw()),
                        cmp.getSavedLoadPct(),
                        df1.format(cmp.getSavedEnvelopeKw()),
                        df1.format(cmp.getSavedInfiltrationKw()));
                cur.drawWrappedText(summaryCmp, fontRegular, 9.5f, COLOR_BLACK, 15f);
                cur.advance(10f);

                float[] cCols = {110f, 66f, 76f, 76f, 76f, CONTENT_W - 404f};
                String[] cH = {"热区", "面积 ㎡", "改造前 kW", "改造后 kW", "削减 ΔkW", "削减比例"};
                int[] cA = {0, 2, 2, 2, 2, 2};
                cur.drawTableRow(cCols, cH, cA, fontBold, 9.0f, 21f, COLOR_HEAD_BG);
                for (ZoneComparisonItem zi : cmp.getZoneDiffs()) {
                    if (cur.remainingHeight() < 24f) {
                        cur.newPage();
                        cur.drawTableRow(cCols, cH, cA, fontBold, 9.0f, 21f, COLOR_HEAD_BG);
                    }
                    String[] row = {
                            nonEmpty(zi.getZoneName(), ""),
                            df0.format(zi.getAreaM2()),
                            df1.format(zi.getBaselineLoadKw()),
                            df1.format(zi.getRetrofitLoadKw()),
                            df1.format(zi.getSavedLoadKw()),
                            String.format(Locale.ROOT, "%.1f%%", zi.getSavedLoadPct())
                    };
                    cur.drawTableRow(cCols, row, cA, fontRegular, 9.0f, 19f, null);
                }
                String[] totCmp = {
                        "合计",
                        df0.format(totals.getAreaM2()),
                        df1.format(cmp.getBaselineLoadKw()),
                        df1.format(cmp.getRetrofitLoadKw()),
                        df1.format(cmp.getSavedLoadKw()),
                        String.format(Locale.ROOT, "%.1f%%", cmp.getSavedLoadPct())
                };
                cur.drawTableRow(cCols, totCmp, cA, fontBold, 9.0f, 21f, COLOR_TOTAL_BG);
            }

            cur.closeStream();
            addFooters(doc, fontRegular, result.getParamVersion(), result.getCalcTime());
            ExcelWatermarkHelper.applyPdf(doc, null);

            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            doc.save(bos);
            return bos.toByteArray();
        }
    }

    private void drawHeaderInfoGrid(PdfCursor cur, String[][] rows) throws IOException {
        float halfW = CONTENT_W / 2f;
        float gap = 18f;
        float colW = halfW - gap / 2f;
        float rowH = 22f;
        for (String[] row : rows) {
            float baseY = cur.y - 14f;
            float lineY = cur.y - rowH + 4f;
            drawLabelValueWithUnderline(cur, MARGIN_X, colW, baseY, lineY, row[0], row[1]);
            drawLabelValueWithUnderline(cur, MARGIN_X + colW + gap, colW, baseY, lineY, row[2], row[3]);
            cur.y -= rowH;
        }
    }

    private void drawLabelValueWithUnderline(
            PdfCursor cur, float x, float width, float textY, float lineY, String label, String value) throws IOException {
        String safeLabel = cur.sanitize(label, cur.fontRegular);
        float labelW = cur.stringWidth(safeLabel, cur.fontRegular, 9.8f);
        cur.writeText(safeLabel, cur.fontRegular, 9.8f, COLOR_BLACK, x, textY);
        String safeVal = cur.sanitize(value, cur.fontRegular);
        cur.writeText(safeVal, cur.fontRegular, 9.8f, COLOR_BLACK, x + labelW + 4f, textY);
        cur.drawLine(x + labelW + 1f, lineY, x + width, lineY, 0.5f, COLOR_LINE);
    }

    private void drawSignatureBlock(PdfCursor cur, ReportMeta meta) throws IOException {
        float halfW = CONTENT_W / 2f;
        float gap = 22f;
        float colW = halfW - gap / 2f;

        float rowH = 34f;
        // Row 1: 计算人 / 日期 | 校核人 / 日期
        float y1 = cur.y - 16f;
        float l1 = cur.y - rowH + 6f;
        cur.writeText(cur.sanitize("计算人：" + nonEmpty(meta.getCalculatorName(), ""), cur.fontRegular), cur.fontRegular, 9.8f, COLOR_BLACK, MARGIN_X, y1);
        cur.writeText(cur.sanitize("日期：", cur.fontRegular), cur.fontRegular, 9.8f, COLOR_BLACK, MARGIN_X + colW * 0.52f, y1);
        cur.writeText(cur.sanitize("校核人：" + nonEmpty(meta.getCheckerName(), ""), cur.fontRegular), cur.fontRegular, 9.8f, COLOR_BLACK, MARGIN_X + colW + gap, y1);
        cur.writeText(cur.sanitize("日期：", cur.fontRegular), cur.fontRegular, 9.8f, COLOR_BLACK, MARGIN_X + colW + gap + colW * 0.52f, y1);
        cur.drawLine(MARGIN_X, l1, MARGIN_X + CONTENT_W, l1, 0.5f, COLOR_LINE);
        cur.y -= rowH;

        // Row 2: 审核人 / 日期 | 设计单位（盖章）
        float y2 = cur.y - 16f;
        float l2 = cur.y - rowH + 6f;
        cur.writeText(cur.sanitize("审核人：" + nonEmpty(meta.getReviewerName(), ""), cur.fontRegular), cur.fontRegular, 9.8f, COLOR_BLACK, MARGIN_X, y2);
        cur.writeText(cur.sanitize("日期：", cur.fontRegular), cur.fontRegular, 9.8f, COLOR_BLACK, MARGIN_X + colW * 0.52f, y2);
        cur.writeText(cur.sanitize("设计单位（盖章）：" + nonEmpty(meta.getDesignOrgName(), ""), cur.fontRegular), cur.fontRegular, 9.8f, COLOR_BLACK, MARGIN_X + colW + gap, y2);
        cur.drawLine(MARGIN_X, l2, MARGIN_X + CONTENT_W, l2, 0.5f, COLOR_LINE);
        cur.y -= rowH;
    }

    private void addFooters(PDDocument doc, PDFont font, String paramVersion, String calcTime) throws IOException {
        int total = doc.getNumberOfPages();
        String leftText = "参数库 " + nonEmpty(paramVersion, "GB50736-2012/NM-2026.12")
                + "  ·  生成时间 " + nonEmpty(calcTime, LocalDate.now().toString());
        for (int i = 0; i < total; i++) {
            PDPage page = doc.getPage(i);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                cs.setNonStrokingColor(COLOR_SUB);
                cs.beginText();
                cs.setFont(font, 8f);
                cs.newLineAtOffset(MARGIN_X, 26f);
                cs.showText(sanitizeStatic(leftText, font));
                cs.endText();

                String rightText = "第 " + (i + 1) + " / " + total + " 页";
                String safeRight = sanitizeStatic(rightText, font);
                float rw = font.getStringWidth(safeRight) / 1000f * 8f;
                cs.beginText();
                cs.setFont(font, 8f);
                cs.newLineAtOffset(PAGE_W - MARGIN_X - rw, 26f);
                cs.showText(safeRight);
                cs.endText();
            }
        }
    }

    private PDFont loadFont(PDDocument doc, String classpathPath, boolean bold) throws IOException {
        if (externalFontPath != null && !externalFontPath.trim().isEmpty()) {
            File ext = new File(externalFontPath.trim());
            if (ext.isFile()) {
                return PDType0Font.load(doc, ext);
            }
        }
        try (InputStream is = HeatLoadPdfService.class.getResourceAsStream(classpathPath)) {
            if (is != null) {
                return PDType0Font.load(doc, is, true);
            }
        }
        // OS 常见中文字体兜底（Windows / Linux）
        String[] fallbacks = bold
                ? new String[]{"C:/Windows/Fonts/simhei.ttf", "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc", "/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc"}
                : new String[]{"C:/Windows/Fonts/simfang.ttf", "C:/Windows/Fonts/simhei.ttf", "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc"};
        for (String fp : fallbacks) {
            File f = new File(fp);
            if (f.isFile() && fp.toLowerCase(Locale.ROOT).endsWith(".ttf")) {
                return PDType0Font.load(doc, f);
            }
        }
        throw new IOException("未找到可用的中文字体文件，请检查 classpath:" + classpathPath);
    }

    private ReportMeta mergeMeta(ReportMeta base, ReportMeta over, String fallbackTitle, String fallbackCalc) {
        ReportMeta m = new ReportMeta();
        m.setProjectTitle(firstNonEmpty(over != null ? over.getProjectTitle() : null,
                base != null ? base.getProjectTitle() : null, fallbackTitle));
        m.setBuilderUnit(firstNonEmpty(over != null ? over.getBuilderUnit() : null,
                base != null ? base.getBuilderUnit() : null, ""));
        m.setCalcStage(firstNonEmpty(over != null ? over.getCalcStage() : null,
                base != null ? base.getCalcStage() : null, "方案设计"));
        m.setCalculatorName(firstNonEmpty(over != null ? over.getCalculatorName() : null,
                base != null ? base.getCalculatorName() : null, fallbackCalc));
        m.setCheckerName(firstNonEmpty(over != null ? over.getCheckerName() : null,
                base != null ? base.getCheckerName() : null, ""));
        m.setReviewerName(firstNonEmpty(over != null ? over.getReviewerName() : null,
                base != null ? base.getReviewerName() : null, ""));
        m.setDesignOrgName(firstNonEmpty(over != null ? over.getDesignOrgName() : null,
                base != null ? base.getDesignOrgName() : null, ""));
        return m;
    }

    private String formatZoneUs(ZoneResult zr) {
        if (zr == null || zr.getFaces() == null || zr.getFaces().isEmpty()) return "-";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < zr.getFaces().size(); i++) {
            if (i > 0) sb.append("/");
            sb.append(String.format(Locale.ROOT, "%.2f", zr.getFaces().get(i).getU()));
        }
        return sb.toString();
    }

    private String eraLabel(String code) {
        HeatLoadEnums.Era e = HeatLoadEnums.Era.fromCodeOrLabel(code);
        return e != null ? e.getLabel() : nonEmpty(code, "");
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }

    private static String nonEmpty(String v, String fallback) {
        return v != null && !v.trim().isEmpty() ? v.trim() : (fallback != null ? fallback : "");
    }

    private static String sanitizeStatic(String text, PDFont font) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\r' || ch == '\n' || ch == '\t') {
                sb.append(' ');
                continue;
            }
            String s = String.valueOf(ch);
            try {
                font.encode(s);
                sb.append(ch);
            } catch (Exception ex) {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    private static final class PdfCursor {
        final PDDocument doc;
        final PDFont fontRegular;
        final PDFont fontBold;
        PDPageContentStream cs;
        float y;

        PdfCursor(PDDocument doc, PDFont fontRegular, PDFont fontBold) {
            this.doc = doc;
            this.fontRegular = fontRegular;
            this.fontBold = fontBold;
        }

        void newPage() throws IOException {
            closeStream();
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            cs = new PDPageContentStream(doc, page);
            y = PAGE_H - MARGIN_TOP;
        }

        void closeStream() throws IOException {
            if (cs != null) {
                cs.close();
                cs = null;
            }
        }

        float remainingHeight() {
            return y - MARGIN_BOTTOM;
        }

        void advance(float delta) {
            y -= delta;
        }

        String sanitize(String text, PDFont font) {
            return sanitizeStatic(text, font);
        }

        float stringWidth(String safeText, PDFont font, float size) throws IOException {
            return font.getStringWidth(safeText) / 1000f * size;
        }

        void writeText(String safeText, PDFont font, float size, Color color, float x, float baseY) throws IOException {
            cs.setNonStrokingColor(color);
            cs.beginText();
            cs.setFont(font, size);
            cs.newLineAtOffset(x, baseY);
            cs.showText(safeText);
            cs.endText();
        }

        void drawLine(float x1, float y1, float x2, float y2, float lw, Color color) throws IOException {
            cs.setStrokingColor(color);
            cs.setLineWidth(lw);
            cs.moveTo(x1, y1);
            cs.lineTo(x2, y2);
            cs.stroke();
        }

        void drawCenteredText(String text, PDFont font, float size, Color color, float lineHeight) throws IOException {
            String safe = sanitize(text, font);
            float w = stringWidth(safe, font, size);
            writeText(safe, font, size, color, (PAGE_W - w) / 2f, y - size * 0.85f);
            y -= lineHeight;
        }

        void drawLeftText(String text, PDFont font, float size, Color color, float lineHeight) throws IOException {
            String safe = sanitize(text, font);
            writeText(safe, font, size, color, MARGIN_X, y - size * 0.85f);
            y -= lineHeight;
        }

        void drawWrappedText(String text, PDFont font, float size, Color color, float lineHeight) throws IOException {
            String safe = sanitize(text, font);
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < safe.length(); i++) {
                char ch = safe.charAt(i);
                line.append(ch);
                if (stringWidth(line.toString(), font, size) > CONTENT_W) {
                    if (line.length() > 1) {
                        line.deleteCharAt(line.length() - 1);
                        if (remainingHeight() < lineHeight) newPage();
                        writeText(line.toString(), font, size, color, MARGIN_X, y - size * 0.85f);
                        y -= lineHeight;
                        line.setLength(0);
                        line.append(ch);
                    }
                }
            }
            if (line.length() > 0) {
                if (remainingHeight() < lineHeight) newPage();
                writeText(line.toString(), font, size, color, MARGIN_X, y - size * 0.85f);
                y -= lineHeight;
            }
        }

        void drawTableRow(float[] colWidths, String[] cells, int[] align, PDFont font, float size, float rowH, Color fill) throws IOException {
            float topY = y;
            float botY = y - rowH;
            if (fill != null) {
                cs.setNonStrokingColor(fill);
                cs.addRect(MARGIN_X, botY, CONTENT_W, rowH);
                cs.fill();
            }
            cs.setStrokingColor(COLOR_LINE);
            cs.setLineWidth(0.5f);
            cs.addRect(MARGIN_X, botY, CONTENT_W, rowH);
            cs.stroke();

            float x = MARGIN_X;
            float textY = botY + (rowH - size) / 2f + size * 0.18f;
            for (int i = 0; i < colWidths.length; i++) {
                if (i > 0) {
                    drawLine(x, topY, x, botY, 0.5f, COLOR_LINE);
                }
                String txt = i < cells.length ? sanitize(cells[i], font) : "";
                float pad = 5f;
                float maxW = colWidths[i] - 2 * pad;
                while (txt.length() > 1 && stringWidth(txt, font, size) > maxW) {
                    txt = txt.substring(0, txt.length() - 1);
                }
                float tw = stringWidth(txt, font, size);
                float tx;
                int al = i < align.length ? align[i] : 0;
                if (al == 2) tx = x + colWidths[i] - pad - tw;
                else if (al == 1) tx = x + (colWidths[i] - tw) / 2f;
                else tx = x + pad;
                writeText(txt, font, size, COLOR_BLACK, tx, textY);
                x += colWidths[i];
            }
            y = botY;
        }
    }
}
