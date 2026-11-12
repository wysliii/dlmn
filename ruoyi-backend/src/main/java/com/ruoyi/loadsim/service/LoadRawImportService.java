package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.LoadImportBatch;
import com.ruoyi.loadsim.domain.LoadRawData;
import com.ruoyi.loadsim.mapper.LoadImportBatchMapper;
import com.ruoyi.loadsim.mapper.LoadRawDataMapper;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 原始 24 小时电力负荷曲线表导入与解析服务（支持按项目 projectId 隔离）
 * 严格支持表头: 数据日期,采样方式,时间,总有功功率(W),总无功功率(W)
 */
@Service
public class LoadRawImportService {

    private final LoadImportBatchMapper batchMapper;
    private final LoadRawDataMapper rawDataMapper;
    private final LoadAggregationService aggregationService;

    public LoadRawImportService(
            LoadImportBatchMapper batchMapper,
            LoadRawDataMapper rawDataMapper,
            LoadAggregationService aggregationService) {
        this.batchMapper = batchMapper;
        this.rawDataMapper = rawDataMapper;
        this.aggregationService = aggregationService;
    }

    /**
     * 批量上传多个 24 小时负荷曲线文件到指定项目，并自动触发该项目下的同一时刻累加
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importFiles(Long projectId, MultipartFile[] files, String meterNamePrefix, String remark) throws IOException {
        Long pid = projectId != null ? projectId : 1L;
        if (files == null || files.length == 0) {
            throw new IllegalArgumentException("请选择至少一个 CSV 或 Excel 负荷曲线文件！");
        }

        List<LoadImportBatch> importedBatches = new ArrayList<>();
        int totalRecords = 0;

        for (int i = 0; i < files.length; i++) {
            MultipartFile file = files[i];
            if (file.isEmpty()) {
                continue;
            }
            String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename() : ("load_curve_" + (i + 1) + ".csv");
            String meterName = (meterNamePrefix != null && !meterNamePrefix.trim().isEmpty())
                    ? (files.length > 1 ? meterNamePrefix.trim() + "-" + (i + 1) : meterNamePrefix.trim())
                    : extractMeterName(originalName);

            List<LoadRawData> parsedRows;
            String lower = originalName.toLowerCase();
            if (lower.endsWith(".xls") || lower.endsWith(".xlsx")) {
                parsedRows = parseExcelStream(file.getInputStream(), originalName);
            } else {
                parsedRows = parseCsvBytes(file.getBytes(), originalName);
            }

            if (parsedRows.isEmpty()) {
                throw new IllegalArgumentException("文件 [" + originalName + "] 未解析到有效负荷记录，请检查表头格式是否为：数据日期,采样方式,时间,总有功功率(W),总无功功率(W)");
            }

            LoadImportBatch batch = saveBatchAndRows(pid, originalName, meterName, remark, parsedRows);
            importedBatches.add(batch);
            totalRecords += parsedRows.size();
        }

        // 导入完成后自动执行【当前项目同一时刻数据相加】
        Map<String, Object> aggResult = aggregationService.aggregateProjectSameTimePoints(pid);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("projectId", pid);
        res.put("importedFileCount", importedBatches.size());
        res.put("importedRecordCount", totalRecords);
        res.put("batches", importedBatches);
        res.put("aggregationSummary", aggResult);
        return res;
    }

    /**
     * 支持直接粘贴 CSV 文本导入到指定项目
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importCsvText(Long projectId, String csvText, String fileName, String meterName, String remark) {
        Long pid = projectId != null ? projectId : 1L;
        if (csvText == null || csvText.trim().isEmpty()) {
            throw new IllegalArgumentException("粘贴的 CSV 文本内容不能为空！");
        }
        String name = (fileName != null && !fileName.trim().isEmpty()) ? fileName.trim() : "手动粘贴负荷表.csv";
        String meter = (meterName != null && !meterName.trim().isEmpty()) ? meterName.trim() : extractMeterName(name);

        List<LoadRawData> parsedRows = parseCsvLines(Arrays.asList(csvText.split("\\r?\\n")), name);
        if (parsedRows.isEmpty()) {
            throw new IllegalArgumentException("未从文本中解析到有效负荷数据，请确认格式为：数据日期,采样方式,时间,总有功功率(W),总无功功率(W)");
        }

        LoadImportBatch batch = saveBatchAndRows(pid, name, meter, remark, parsedRows);
        Map<String, Object> aggResult = aggregationService.aggregateProjectSameTimePoints(pid);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("projectId", pid);
        res.put("batch", batch);
        res.put("importedRecordCount", parsedRows.size());
        res.put("aggregationSummary", aggResult);
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadImportBatch saveBatchAndRows(Long projectId, String fileName, String meterName, String remark, List<LoadRawData> rows) {
        Long pid = projectId != null ? projectId : 1L;
        LocalDate minDate = rows.stream().map(LoadRawData::getDataDate).min(LocalDate::compareTo).orElse(LocalDate.now());
        LocalDate maxDate = rows.stream().map(LoadRawData::getDataDate).max(LocalDate::compareTo).orElse(LocalDate.now());

        LoadImportBatch batch = new LoadImportBatch();
        batch.setProjectId(pid);
        batch.setBatchNo("BATCH-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 900 + 100));
        batch.setFileName(fileName);
        batch.setMeterName(meterName);
        batch.setRecordCount(rows.size());
        batch.setDateRange(minDate + " ~ " + maxDate);
        batch.setRemark(remark != null ? remark : "表计24小时负荷采样导入");
        batch.setCreateBy("admin");
        batch.setCreateTime(new Date());
        batchMapper.insert(batch);

        Date now = new Date();
        for (LoadRawData row : rows) {
            row.setProjectId(pid);
            row.setBatchId(batch.getBatchId());
            row.setSourceFile(fileName);
            row.setCreateTime(now);
            rawDataMapper.insert(row);
        }
        return batch;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> deleteBatch(Long batchId) {
        LoadImportBatch batch = batchMapper.selectById(batchId);
        Long pid = batch != null && batch.getProjectId() != null ? batch.getProjectId() : 1L;
        rawDataMapper.delete(new LambdaQueryWrapper<LoadRawData>().eq(LoadRawData::getBatchId, batchId));
        batchMapper.deleteById(batchId);
        return aggregationService.aggregateProjectSameTimePoints(pid);
    }

    public List<LoadImportBatch> listBatches(Long projectId) {
        LambdaQueryWrapper<LoadImportBatch> wrapper = new LambdaQueryWrapper<>();
        if (projectId != null) {
            wrapper.eq(LoadImportBatch::getProjectId, projectId);
        }
        wrapper.orderByDesc(LoadImportBatch::getBatchId);
        return batchMapper.selectList(wrapper);
    }

    public List<LoadRawData> listRawData(Long projectId, Long batchId, String dataDate) {
        LambdaQueryWrapper<LoadRawData> wrapper = new LambdaQueryWrapper<>();
        if (projectId != null) {
            wrapper.eq(LoadRawData::getProjectId, projectId);
        }
        if (batchId != null) {
            wrapper.eq(LoadRawData::getBatchId, batchId);
        }
        if (dataDate != null && !dataDate.trim().isEmpty()) {
            wrapper.eq(LoadRawData::getDataDate, LocalDate.parse(dataDate.trim()));
        }
        wrapper.orderByAsc(LoadRawData::getDataDate, LoadRawData::getBatchId, LoadRawData::getHourIndex);
        return rawDataMapper.selectList(wrapper);
    }

    public List<LoadRawData> parseCsvBytes(byte[] bytes, String sourceFile) {
        String contentUtf8 = new String(bytes, StandardCharsets.UTF_8);
        String content = contentUtf8.contains("\uFFFD")
                ? new String(bytes, Charset.forName("GBK"))
                : contentUtf8;
        return parseCsvLines(Arrays.asList(content.split("\\r?\\n")), sourceFile);
    }

    public List<LoadRawData> parseCsvLines(List<String> lines, String sourceFile) {
        List<LoadRawData> list = new ArrayList<>();
        for (String rawLine : lines) {
            if (rawLine == null) {
                continue;
            }
            String line = rawLine.replace("\uFEFF", "").trim();
            if (line.isEmpty() || line.startsWith("#") || line.contains("数据日期") || line.contains("总有功功率")) {
                continue;
            }
            String[] cols = line.split("[,，\\t;]+");
            if (cols.length < 4) {
                continue;
            }
            try {
                LocalDate date = parseFlexibleDate(cols[0].trim());
                String sampleMode = cols.length >= 5 ? cols[1].trim() : "表计采样";
                String timeRaw = cols.length >= 5 ? cols[2].trim() : cols[1].trim();
                int hourIdx = parseHourIndex(timeRaw);
                String timePoint = String.format("%02d:00", hourIdx);

                BigDecimal activePower = new BigDecimal(cols.length >= 5 ? cols[3].trim() : cols[2].trim());
                BigDecimal reactivePower = cols.length >= 5
                        ? new BigDecimal(cols[4].trim())
                        : (cols.length == 4 ? new BigDecimal(cols[3].trim()) : BigDecimal.ZERO);

                LoadRawData row = new LoadRawData();
                row.setSourceFile(sourceFile);
                row.setDataDate(date);
                row.setSampleMode(sampleMode.isEmpty() ? "表计采样" : sampleMode);
                row.setTimePoint(timePoint);
                row.setHourIndex(hourIdx);
                row.setActivePower(activePower);
                row.setReactivePower(reactivePower);
                list.add(row);
            } catch (Exception ignored) {
            }
        }
        return list;
    }

    private List<LoadRawData> parseExcelStream(InputStream is, String sourceFile) throws IOException {
        List<LoadRawData> list = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(is)) {
            DataFormatter formatter = new DataFormatter();
            for (int s = 0; s < workbook.getNumberOfSheets(); s++) {
                Sheet sheet = workbook.getSheetAt(s);
                for (Row row : sheet) {
                    if (row == null || row.getPhysicalNumberOfCells() < 4) {
                        continue;
                    }
                    String c0 = formatter.formatCellValue(row.getCell(0)).trim();
                    if (c0.isEmpty() || c0.contains("数据日期") || c0.contains("日期")) {
                        continue;
                    }
                    try {
                        LocalDate date;
                        Cell dateCell = row.getCell(0);
                        if (dateCell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(dateCell)) {
                            date = dateCell.getDateCellValue().toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
                        } else {
                            date = parseFlexibleDate(c0);
                        }
                        String sampleMode = formatter.formatCellValue(row.getCell(1)).trim();
                        String timeRaw = formatter.formatCellValue(row.getCell(2)).trim();
                        int hourIdx = parseHourIndex(timeRaw);
                        BigDecimal activePower = new BigDecimal(formatter.formatCellValue(row.getCell(3)).trim());
                        String qStr = formatter.formatCellValue(row.getCell(4)).trim();
                        BigDecimal reactivePower = qStr.isEmpty() ? BigDecimal.ZERO : new BigDecimal(qStr);

                        LoadRawData item = new LoadRawData();
                        item.setSourceFile(sourceFile);
                        item.setDataDate(date);
                        item.setSampleMode(sampleMode.isEmpty() ? "表计采样" : sampleMode);
                        item.setTimePoint(String.format("%02d:00", hourIdx));
                        item.setHourIndex(hourIdx);
                        item.setActivePower(activePower);
                        item.setReactivePower(reactivePower);
                        list.add(item);
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return list;
    }

    private LocalDate parseFlexibleDate(String dateStr) {
        String cleaned = dateStr.replace("/", "-").replace(".", "-").trim();
        if (cleaned.contains(" ")) {
            cleaned = cleaned.substring(0, cleaned.indexOf(' '));
        }
        String[] parts = cleaned.split("-");
        if (parts.length == 3) {
            int y = Integer.parseInt(parts[0]);
            int m = Integer.parseInt(parts[1]);
            int d = Integer.parseInt(parts[2]);
            return LocalDate.of(y, m, d);
        }
        return LocalDate.parse(cleaned, DateTimeFormatter.ISO_LOCAL_DATE);
    }

    private int parseHourIndex(String timeRaw) {
        String t = timeRaw.trim();
        if (t.contains(":")) {
            String hPart = t.substring(0, t.indexOf(':'));
            int h = Integer.parseInt(hPart);
            return Math.max(0, Math.min(23, h));
        }
        int val = Integer.parseInt(t.replaceAll("[^0-9]", ""));
        if (val >= 100) {
            val = val / 100;
        }
        return Math.max(0, Math.min(23, val));
    }

    private String extractMeterName(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }
}
