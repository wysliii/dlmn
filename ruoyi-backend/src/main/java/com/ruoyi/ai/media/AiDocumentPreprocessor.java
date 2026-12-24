package com.ruoyi.ai.media;

import com.ruoyi.ai.api.AiContentPart;
import com.ruoyi.ai.api.AiPromptGuard;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 通用多模态文档与图片预处理管道（纯 JDK 21 + PDFBox 3.0.8 + POI 5.5.1，零新增依赖、零反向业务依赖）：
 * - 图片 (jpg/jpeg/png/gif/bmp/webp)：等比缩放 <= 1600px、白底转 RGB、JPEG(0.85) Base64；webp 不可解码时 <= 2MB 直传
 * - PDF (pdfbox 3.x Loader)：逐页文本抽取；稀疏页(<30非空字)渲染 144 DPI RGB 图像供视觉模型识别
 * - Word (.docx)：按正文顺序保留段落与 Markdown 表格；旧版 .doc 友好提示
 * - Excel (.xlsx/.xls)：最多 10 Sheet / 每 Sheet 250 非空行 / 30 列 Markdown 表格
 * - 纯文本 (txt/csv/md/json)：UTF-8 严格解码失败自动回退 GB18030
 * - 全部抽取文本与粘贴文本均受预算上限保护并统一用 AiPromptGuard.wrapUntrustedData 包裹防注入。
 */
@Component
public class AiDocumentPreprocessor {

    private static final Logger log = LoggerFactory.getLogger(AiDocumentPreprocessor.class);

    public static final int MAX_FILES = 10;
    public static final long MAX_FILE_BYTES = 20L * 1024L * 1024L;
    public static final int MAX_TEXT_CHARS = 36_000;
    public static final int MAX_IMAGES = 8;
    public static final int MAX_PDF_PAGES = 15;
    public static final int MAX_IMAGE_DIM = 1600;
    public static final int PDF_SPARSE_TEXT_THRESHOLD = 30;
    private static final long MAX_RAW_WEBP_BYTES = 2L * 1024L * 1024L;
    private static final int MAX_EXCEL_SHEETS = 10;
    private static final int MAX_EXCEL_ROWS_PER_SHEET = 250;
    private static final int MAX_EXCEL_COLS = 30;
    private static final Charset GB18030 = Charset.forName("GB18030");

    private static final Set<String> IMAGE_EXTS = new HashSet<>(Arrays.asList("jpg", "jpeg", "png", "gif", "bmp", "webp"));
    private static final Set<String> EXCEL_EXTS = new HashSet<>(Arrays.asList("xlsx", "xls"));
    private static final Set<String> TEXT_EXTS = new HashSet<>(Arrays.asList("txt", "csv", "md", "json"));

    public AiPreprocessedMedia preprocess(List<AiDocumentInput> files, String rawPastedText) {
        AiPreprocessedMedia result = new AiPreprocessedMedia();
        int remainingChars = MAX_TEXT_CHARS;

        // 1. 优先处理粘贴文本（确保用户直接粘贴的关键文字不被大附件挤掉预算）
        if (rawPastedText != null && !rawPastedText.trim().isEmpty()) {
            String trimmed = rawPastedText.trim();
            boolean truncated = false;
            if (trimmed.length() > remainingChars) {
                trimmed = trimmed.substring(0, remainingChars);
                truncated = true;
                result.getWarnings().add("粘贴文本超出 " + MAX_TEXT_CHARS + " 字符上限，已按前缀截断");
            }
            result.getWrappedTextBlocks().add(AiPromptGuard.wrapUntrustedData("pasted_text", trimmed));
            remainingChars -= trimmed.length();
            result.setTotalTextChars(result.getTotalTextChars() + trimmed.length());
            result.getSourceSummaries().add(summary("粘贴文本资料", "TEXT", trimmed.length(), 0, 1,
                    truncated ? "TRUNCATED" : "OK", truncated ? "文本已截断" : ""));
        }

        if (files == null || files.isEmpty()) {
            result.setHasImages(!result.getImageParts().isEmpty());
            return result;
        }

        int processedCount = 0;
        for (AiDocumentInput input : files) {
            if (input == null) {
                continue;
            }
            if (processedCount >= MAX_FILES) {
                String warn = "单次最多支持处理 " + MAX_FILES + " 个文件，已跳过多余文件 [" + input.getFileName() + "]";
                result.getWarnings().add(warn);
                result.getSourceSummaries().add(summary(input.getFileName(), "SKIPPED", 0, 0, 0, "SKIPPED", warn));
                continue;
            }
            processedCount++;

            String fileName = input.getFileName();
            String ext = extractExtension(fileName);
            byte[] bytes = input.getBytes();

            if (bytes == null || bytes.length == 0) {
                String warn = "文件 [" + fileName + "] 内容为空，已跳过";
                result.getWarnings().add(warn);
                result.getSourceSummaries().add(summary(fileName, ext.toUpperCase(Locale.ROOT), 0, 0, 0, "SKIPPED", warn));
                continue;
            }
            if (bytes.length > MAX_FILE_BYTES) {
                String warn = "文件 [" + fileName + "] 超过 20MB 单文件上限，已跳过";
                result.getWarnings().add(warn);
                result.getSourceSummaries().add(summary(fileName, ext.toUpperCase(Locale.ROOT), 0, 0, 0, "SKIPPED", warn));
                continue;
            }

            try {
                if (IMAGE_EXTS.contains(ext)) {
                    processImage(input, ext, result);
                } else if ("pdf".equals(ext)) {
                    remainingChars = processPdf(input, result, remainingChars);
                } else if ("docx".equals(ext)) {
                    remainingChars = processDocx(input, result, remainingChars);
                } else if ("doc".equals(ext)) {
                    String warn = "文件 [" + fileName + "] 为旧版二进制 .doc 格式，暂不支持自动解析，请另存为 .docx 或 PDF 后重试";
                    result.getWarnings().add(warn);
                    result.getSourceSummaries().add(summary(fileName, "DOC", 0, 0, 0, "UNSUPPORTED", warn));
                } else if (EXCEL_EXTS.contains(ext)) {
                    remainingChars = processExcel(input, result, remainingChars);
                } else if (TEXT_EXTS.contains(ext)) {
                    remainingChars = processPlainText(input, ext, result, remainingChars);
                } else {
                    String warn = "文件 [" + fileName + "] 格式 (." + ext + ") 暂不支持 AI 抽取，已自动跳过";
                    result.getWarnings().add(warn);
                    result.getSourceSummaries().add(summary(fileName, ext.isEmpty() ? "UNKNOWN" : ext.toUpperCase(Locale.ROOT), 0, 0, 0, "UNSUPPORTED", warn));
                }
            } catch (Exception ex) {
                log.warn("预处理文件 [{}] 失败: {}", fileName, ex.getMessage());
                String warn = "解析文件 [" + fileName + "] 失败：" + safeMsg(ex);
                result.getWarnings().add(warn);
                result.getSourceSummaries().add(summary(fileName, ext.toUpperCase(Locale.ROOT), 0, 0, 0, "FAILED", warn));
            }
        }

        result.setHasImages(!result.getImageParts().isEmpty());
        return result;
    }

    private void processImage(AiDocumentInput input, String ext, AiPreprocessedMedia result) throws IOException {
        if (result.getImageParts().size() >= MAX_IMAGES) {
            String warn = "单次最多附带 " + MAX_IMAGES + " 张图像，已跳过 [" + input.getFileName() + "]";
            result.getWarnings().add(warn);
            result.getSourceSummaries().add(summary(input.getFileName(), "IMAGE", 0, 0, 1, "SKIPPED", warn));
            return;
        }
        byte[] bytes = input.getBytes();
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
        if (img == null) {
            if ("webp".equals(ext)) {
                if (bytes.length <= MAX_RAW_WEBP_BYTES) {
                    String b64 = Base64.getEncoder().encodeToString(bytes);
                    result.getImageParts().add(AiContentPart.imageBase64("image/webp", b64));
                    result.getSourceSummaries().add(summary(input.getFileName(), "IMAGE", 0, 1, 1, "OK", "WEBP 原始图像透传"));
                } else {
                    String warn = "图片 [" + input.getFileName() + "] 为 WEBP 格式且超过 2MB，当前运行环境不支持压缩，已跳过";
                    result.getWarnings().add(warn);
                    result.getSourceSummaries().add(summary(input.getFileName(), "IMAGE", 0, 0, 1, "SKIPPED", warn));
                }
                return;
            }
            String warn = "图片 [" + input.getFileName() + "] 无法解码，已跳过";
            result.getWarnings().add(warn);
            result.getSourceSummaries().add(summary(input.getFileName(), "IMAGE", 0, 0, 1, "FAILED", warn));
            return;
        }
        String b64Jpeg = encodeResizedJpegBase64(img);
        result.getImageParts().add(AiContentPart.imageBase64("image/jpeg", b64Jpeg));
        result.getSourceSummaries().add(summary(input.getFileName(), "IMAGE", 0, 1, 1, "OK", ""));
    }

    private int processPdf(AiDocumentInput input, AiPreprocessedMedia result, int remainingChars) throws IOException {
        try (PDDocument doc = Loader.loadPDF(input.getBytes())) {
            int totalPages = doc.getNumberOfPages();
            int pagesToRead = Math.min(totalPages, MAX_PDF_PAGES);
            boolean pageTruncated = totalPages > MAX_PDF_PAGES;
            StringBuilder sb = new StringBuilder();
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            PDFRenderer renderer = null;
            int imagesAdded = 0;
            StringBuilder warnBuf = new StringBuilder();

            if (pageTruncated) {
                String w = "PDF [" + input.getFileName() + "] 共 " + totalPages + " 页，仅解析前 " + MAX_PDF_PAGES + " 页";
                result.getWarnings().add(w);
                warnBuf.append(w);
            }

            for (int p = 1; p <= pagesToRead; p++) {
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                String pageText = stripper.getText(doc);
                String cleaned = pageText != null ? pageText.replace('\u00A0', ' ').trim() : "";
                int nonWsLen = countNonWhitespace(cleaned);
                if (nonWsLen >= PDF_SPARSE_TEXT_THRESHOLD) {
                    sb.append("[第 ").append(p).append(" 页]\n").append(cleaned).append("\n\n");
                } else {
                    if (result.getImageParts().size() < MAX_IMAGES) {
                        if (renderer == null) {
                            renderer = new PDFRenderer(doc);
                        }
                        BufferedImage rendered = renderer.renderImageWithDPI(p - 1, 144f, ImageType.RGB);
                        String b64 = encodeResizedJpegBase64(rendered);
                        result.getImageParts().add(AiContentPart.imageBase64("image/jpeg", b64));
                        imagesAdded++;
                        sb.append("[第 ").append(p).append(" 页为扫描图像页，已附视觉图像]\n");
                        if (!cleaned.isEmpty()) {
                            sb.append(cleaned).append("\n");
                        }
                        sb.append("\n");
                    } else {
                        String w = "PDF [" + input.getFileName() + "] 第 " + p + " 页为扫描图像，已达单次 " + MAX_IMAGES + " 张图像上限未附带";
                        result.getWarnings().add(w);
                        if (warnBuf.length() > 0) warnBuf.append("；");
                        warnBuf.append("部分扫描页因图像数量上限跳过");
                    }
                }
            }

            String text = sb.toString().trim();
            int usedChars = 0;
            boolean textTruncated = false;
            if (!text.isEmpty() && remainingChars > 0) {
                if (text.length() > remainingChars) {
                    text = text.substring(0, remainingChars);
                    textTruncated = true;
                    result.getWarnings().add("PDF [" + input.getFileName() + "] 文本超出总字符预算，已截断");
                }
                result.getWrappedTextBlocks().add(AiPromptGuard.wrapUntrustedData(input.getSourceLabel(), text));
                usedChars = text.length();
                remainingChars -= usedChars;
                result.setTotalTextChars(result.getTotalTextChars() + usedChars);
            } else if (!text.isEmpty()) {
                result.getWarnings().add("文本总预算已满，已忽略 PDF [" + input.getFileName() + "] 文本内容");
            }

            String status = (pageTruncated || textTruncated) ? "TRUNCATED" : "OK";
            result.getSourceSummaries().add(summary(input.getFileName(), "PDF", usedChars, imagesAdded, pagesToRead, status, warnBuf.toString()));
            return remainingChars;
        }
    }

    private int processDocx(AiDocumentInput input, AiPreprocessedMedia result, int remainingChars) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(input.getBytes()))) {
            StringBuilder sb = new StringBuilder();
            for (IBodyElement elem : doc.getBodyElements()) {
                if (elem instanceof XWPFParagraph) {
                    String txt = ((XWPFParagraph) elem).getText();
                    if (txt != null && !txt.trim().isEmpty()) {
                        sb.append(txt.trim()).append('\n');
                    }
                } else if (elem instanceof XWPFTable) {
                    appendWordTable((XWPFTable) elem, sb);
                    sb.append('\n');
                }
            }
            return appendTextBlock(input, "DOCX", sb.toString().trim(), result, remainingChars);
        }
    }

    private void appendWordTable(XWPFTable table, StringBuilder sb) {
        List<XWPFTableRow> rows = table.getRows();
        if (rows == null || rows.isEmpty()) {
            return;
        }
        for (XWPFTableRow row : rows) {
            List<XWPFTableCell> cells = row.getTableCells();
            if (cells == null || cells.isEmpty()) {
                continue;
            }
            StringBuilder line = new StringBuilder("|");
            boolean anyNonEmpty = false;
            for (XWPFTableCell cell : cells) {
                String c = cell != null && cell.getText() != null
                        ? cell.getText().replaceAll("[\\r\\n]+", " ").replace("|", "\\|").trim()
                        : "";
                if (!c.isEmpty()) {
                    anyNonEmpty = true;
                }
                line.append(' ').append(c).append(" |");
            }
            if (anyNonEmpty) {
                sb.append(line).append('\n');
            }
        }
    }

    private int processExcel(AiDocumentInput input, AiPreprocessedMedia result, int remainingChars) throws IOException {
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(input.getBytes()))) {
            DataFormatter formatter = new DataFormatter(Locale.CHINA);
            StringBuilder sb = new StringBuilder();
            int sheetCount = Math.min(wb.getNumberOfSheets(), MAX_EXCEL_SHEETS);
            boolean truncated = wb.getNumberOfSheets() > MAX_EXCEL_SHEETS;

            for (int si = 0; si < sheetCount; si++) {
                Sheet sheet = wb.getSheetAt(si);
                if (sheet == null) {
                    continue;
                }
                StringBuilder sheetBuf = new StringBuilder();
                int nonEmptyRows = 0;
                int lastRow = sheet.getLastRowNum();
                for (int ri = sheet.getFirstRowNum(); ri <= lastRow; ri++) {
                    Row row = sheet.getRow(ri);
                    if (row == null) {
                        continue;
                    }
                    int colLimit = Math.min(Math.max(0, (int) row.getLastCellNum()), MAX_EXCEL_COLS);
                    String[] vals = new String[colLimit];
                    int lastNonEmptyCol = -1;
                    for (int ci = 0; ci < colLimit; ci++) {
                        Cell cell = row.getCell(ci);
                        String v = cell == null ? "" : formatter.formatCellValue(cell);
                        v = v == null ? "" : v.replaceAll("[\\r\\n]+", " ").replace("|", "\\|").trim();
                        vals[ci] = v;
                        if (!v.isEmpty()) {
                            lastNonEmptyCol = ci;
                        }
                    }
                    if (lastNonEmptyCol < 0) {
                        continue;
                    }
                    nonEmptyRows++;
                    if (nonEmptyRows > MAX_EXCEL_ROWS_PER_SHEET) {
                        truncated = true;
                        sheetBuf.append("...（工作表行数超过 ").append(MAX_EXCEL_ROWS_PER_SHEET).append(" 行，后续已省略）\n");
                        break;
                    }
                    sheetBuf.append('|');
                    for (int ci = 0; ci <= lastNonEmptyCol; ci++) {
                        sheetBuf.append(' ').append(vals[ci]).append(" |");
                    }
                    sheetBuf.append('\n');
                }
                if (nonEmptyRows > 0) {
                    sb.append("### Sheet: ").append(sheet.getSheetName()).append('\n').append(sheetBuf).append('\n');
                }
            }

            if (truncated) {
                result.getWarnings().add("Excel [" + input.getFileName() + "] 工作表或行数超限，已做精简截断");
            }
            return appendTextBlock(input, "EXCEL", sb.toString().trim(), result, remainingChars);
        }
    }

    private int processPlainText(AiDocumentInput input, String ext, AiPreprocessedMedia result, int remainingChars) {
        String decoded = decodeUtf8OrGb18030(input.getBytes()).trim();
        return appendTextBlock(input, ext.toUpperCase(Locale.ROOT), decoded, result, remainingChars);
    }

    private int appendTextBlock(
            AiDocumentInput input,
            String kind,
            String rawText,
            AiPreprocessedMedia result,
            int remainingChars) {
        if (rawText == null || rawText.isEmpty()) {
            String warn = "文件 [" + input.getFileName() + "] 未提取到有效文字内容";
            result.getWarnings().add(warn);
            result.getSourceSummaries().add(summary(input.getFileName(), kind, 0, 0, 0, "EMPTY", warn));
            return remainingChars;
        }
        if (remainingChars <= 0) {
            String warn = "文本总预算 (" + MAX_TEXT_CHARS + " 字) 已满，已跳过 [" + input.getFileName() + "]";
            result.getWarnings().add(warn);
            result.getSourceSummaries().add(summary(input.getFileName(), kind, 0, 0, 0, "SKIPPED", warn));
            return 0;
        }
        String text = rawText;
        boolean truncated = false;
        if (text.length() > remainingChars) {
            text = text.substring(0, remainingChars);
            truncated = true;
            result.getWarnings().add("文件 [" + input.getFileName() + "] 文本超出剩余预算，已截断至 " + text.length() + " 字");
        }
        result.getWrappedTextBlocks().add(AiPromptGuard.wrapUntrustedData(input.getSourceLabel(), text));
        result.setTotalTextChars(result.getTotalTextChars() + text.length());
        result.getSourceSummaries().add(summary(input.getFileName(), kind, text.length(), 0, 0,
                truncated ? "TRUNCATED" : "OK", truncated ? "文本已截断" : ""));
        return remainingChars - text.length();
    }

    private String encodeResizedJpegBase64(BufferedImage src) throws IOException {
        int w = src.getWidth();
        int h = src.getHeight();
        int maxSide = Math.max(w, h);
        int targetW = w;
        int targetH = h;
        if (maxSide > MAX_IMAGE_DIM) {
            double scale = (double) MAX_IMAGE_DIM / maxSide;
            targetW = Math.max(1, (int) Math.round(w * scale));
            targetH = Math.max(1, (int) Math.round(h * scale));
        }

        // 先填充白底再绘入 RGB，避免透明 PNG 转 JPEG 变黑或色彩异常
        BufferedImage rgb = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, targetW, targetH);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, targetW, targetH, null);
        } finally {
            g.dispose();
        }

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (writers.hasNext()) {
            ImageWriter writer = writers.next();
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(bos)) {
                writer.setOutput(ios);
                ImageWriteParam param = writer.getDefaultWriteParam();
                if (param.canWriteCompressed()) {
                    param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    param.setCompressionQuality(0.85f);
                }
                writer.write(null, new IIOImage(rgb, null, null), param);
            } finally {
                writer.dispose();
            }
        } else {
            ImageIO.write(rgb, "jpg", bos);
        }
        return Base64.getEncoder().encodeToString(bos.toByteArray());
    }

    private String decodeUtf8OrGb18030(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException ex) {
            return new String(bytes, GB18030);
        }
    }

    private int countNonWhitespace(String s) {
        int c = 0;
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isWhitespace(s.charAt(i))) {
                c++;
            }
        }
        return c;
    }

    private String extractExtension(String filename) {
        if (filename == null) {
            return "";
        }
        int idx = filename.lastIndexOf('.');
        if (idx < 0 || idx == filename.length() - 1) {
            return "";
        }
        return filename.substring(idx + 1).trim().toLowerCase(Locale.ROOT);
    }

    private Map<String, Object> summary(String name, String kind, int chars, int images, int pages, String status, String warning) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("kind", kind);
        m.put("chars", chars);
        m.put("images", images);
        m.put("pages", pages);
        m.put("status", status);
        m.put("warning", warning != null ? warning : "");
        return m;
    }

    private String safeMsg(Exception ex) {
        String m = ex.getMessage();
        return (m == null || m.trim().isEmpty()) ? ex.getClass().getSimpleName() : m.trim();
    }
}
