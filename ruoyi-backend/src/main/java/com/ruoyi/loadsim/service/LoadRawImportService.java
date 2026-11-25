package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.LoadImportBatch;
import com.ruoyi.loadsim.domain.LoadRawData;
import com.ruoyi.loadsim.mapper.LoadImportBatchMapper;
import com.ruoyi.loadsim.mapper.LoadRawDataMapper;
import org.apache.poi.ss.usermodel.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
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

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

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
        return importFiles(projectId, files, meterNamePrefix, null, remark);
    }

    /**
     * 批量上传多个 24 小时负荷曲线文件到指定项目（支持指定表计编码，自动将15分钟/30分钟等子小时采样平均归并到小时）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importFiles(Long projectId, MultipartFile[] files, String meterNamePrefix, String meterCodeParam, String remark) throws IOException {
        return importFiles(projectId, files, meterNamePrefix, meterCodeParam, remark, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importFiles(Long projectId, MultipartFile[] files, String meterNamePrefix, String meterCodeParam, String remark, boolean treatFilesAsDistinctMeters) throws IOException {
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
                    ? (files.length > 1 && (meterCodeParam == null || meterCodeParam.trim().isEmpty())
                        ? meterNamePrefix.trim() + "-" + (i + 1) : meterNamePrefix.trim())
                    : extractMeterName(originalName);
            String resolvedMeterCode;
            if (treatFilesAsDistinctMeters && (meterCodeParam == null || meterCodeParam.trim().isEmpty())) {
                if (meterNamePrefix != null && !meterNamePrefix.trim().isEmpty()) {
                    resolvedMeterCode = meterName;
                } else {
                    String stem = extractMeterName(originalName).trim();
                    resolvedMeterCode = stem.isEmpty() ? ("METER_" + (i + 1)) : (stem + "_#" + (i + 1));
                }
            } else {
                resolvedMeterCode = resolveMeterCode(meterCodeParam, meterNamePrefix, originalName);
            }

            List<LoadRawData> parsedRows;
            String lower = originalName.toLowerCase();
            if (lower.endsWith(".xls") || lower.endsWith(".xlsx")) {
                parsedRows = parseExcelStream(file.getInputStream(), originalName);
            } else {
                parsedRows = parseCsvBytes(file.getBytes(), originalName);
            }

            if (parsedRows.isEmpty()) {
                throw new IllegalArgumentException("文件 [" + originalName + "] 未解析到有效负荷记录，请检查表头格式是否为：数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)");
            }

            LoadImportBatch batch = saveBatchAndRows(pid, originalName, resolvedMeterCode, meterName, remark, parsedRows);
            importedBatches.add(batch);
            totalRecords += batch.getRecordCount();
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
        return importCsvText(projectId, csvText, fileName, meterName, null, remark);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importCsvText(Long projectId, String csvText, String fileName, String meterName, String meterCodeParam, String remark) {
        Long pid = projectId != null ? projectId : 1L;
        if (csvText == null || csvText.trim().isEmpty()) {
            throw new IllegalArgumentException("粘贴的 CSV 文本内容不能为空！");
        }
        String name = (fileName != null && !fileName.trim().isEmpty()) ? fileName.trim() : "手动粘贴负荷表.csv";
        String meter = (meterName != null && !meterName.trim().isEmpty()) ? meterName.trim() : extractMeterName(name);
        String resolvedMeterCode = resolveMeterCode(meterCodeParam, meterName, name);

        List<LoadRawData> parsedRows = parseCsvLines(Arrays.asList(csvText.split("\\r?\\n")), name);
        if (parsedRows.isEmpty()) {
            throw new IllegalArgumentException("未从文本中解析到有效负荷数据，请确认格式为：数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)");
        }

        LoadImportBatch batch = saveBatchAndRows(pid, name, resolvedMeterCode, meter, remark, parsedRows);
        Map<String, Object> aggResult = aggregationService.aggregateProjectSameTimePoints(pid);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("projectId", pid);
        res.put("batch", batch);
        res.put("importedRecordCount", batch.getRecordCount());
        res.put("aggregationSummary", aggResult);
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadImportBatch saveBatchAndRows(Long projectId, String fileName, String meterName, String remark, List<LoadRawData> rows) {
        return saveBatchAndRows(projectId, fileName, resolveMeterCode(null, meterName, fileName), meterName, remark, rows);
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadImportBatch saveBatchAndRows(Long projectId, String fileName, String meterCode, String meterName, String remark, List<LoadRawData> rawRows) {
        Long pid = projectId != null ? projectId : 1L;
        List<LoadRawData> rows = normalizeHourlySamples(rawRows);
        int maxSampleCount = rows.stream()
                .mapToInt(r -> r.getSampleCount() != null ? r.getSampleCount() : 1)
                .max().orElse(1);
        int granularityMin = maxSampleCount >= 4 ? 15 : (maxSampleCount == 2 ? 30 : 60);

        LocalDate minDate = rows.stream().map(LoadRawData::getDataDate).min(LocalDate::compareTo).orElse(LocalDate.now());
        LocalDate maxDate = rows.stream().map(LoadRawData::getDataDate).max(LocalDate::compareTo).orElse(LocalDate.now());

        String finalMeterCode = (meterCode != null && !meterCode.trim().isEmpty()) ? meterCode.trim() : "DEFAULT_METER";

        LoadImportBatch batch = new LoadImportBatch();
        batch.setProjectId(pid);
        batch.setBatchNo("BATCH-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 900 + 100));
        batch.setFileName(fileName);
        batch.setMeterCode(finalMeterCode);
        batch.setMeterName(meterName);
        batch.setGranularityMin(granularityMin);
        batch.setRecordCount(rows.size());
        batch.setDateRange(minDate + " ~ " + maxDate);
        batch.setRemark(remark != null ? remark : (granularityMin < 60 ? granularityMin + "分钟采样已按小时均值归并" : "表计24小时负荷采样导入"));
        batch.setCreateBy(resolveCurrentUsername());
        batch.setCreateTime(new Date());
        batch.setDelFlag("0");
        batchMapper.insert(batch);

        Date now = new Date();
        for (LoadRawData row : rows) {
            row.setProjectId(pid);
            row.setBatchId(batch.getBatchId());
            row.setMeterCode(finalMeterCode);
            row.setSourceFile(fileName);
            if (row.getSampleCount() == null) {
                row.setSampleCount(1);
            }
            row.setCreateTime(now);
            row.setDelFlag("0");
        }
        batchInsertRawRows(rows, now);
        return batch;
    }

    private void batchInsertRawRows(final List<LoadRawData> rows, final Date now) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        if (jdbcTemplate == null) {
            for (LoadRawData row : rows) {
                rawDataMapper.insert(row);
            }
            return;
        }
        String sql = "INSERT INTO load_raw_data (" +
                "project_id, batch_id, meter_code, source_file, data_date, sample_mode, time_point, " +
                "hour_index, active_power, reactive_power, sample_count, create_time, del_flag" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        final Timestamp ts = new Timestamp(now.getTime());
        jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                LoadRawData r = rows.get(i);
                ps.setLong(1, r.getProjectId());
                ps.setLong(2, r.getBatchId());
                ps.setString(3, r.getMeterCode());
                ps.setString(4, r.getSourceFile());
                ps.setDate(5, java.sql.Date.valueOf(r.getDataDate()));
                ps.setString(6, r.getSampleMode());
                ps.setString(7, r.getTimePoint());
                ps.setInt(8, r.getHourIndex());
                ps.setBigDecimal(9, r.getActivePower());
                ps.setBigDecimal(10, r.getReactivePower());
                ps.setInt(11, r.getSampleCount() != null ? r.getSampleCount() : 1);
                ps.setTimestamp(12, ts);
                ps.setString(13, "0");
            }

            @Override
            public int getBatchSize() {
                return rows.size();
            }
        });
    }

    private String resolveCurrentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getName() != null && !auth.getName().trim().isEmpty()
                && !"anonymousUser".equalsIgnoreCase(auth.getName())) {
            return auth.getName().trim();
        }
        return "admin";
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> deleteBatch(Long batchId) {
        if (batchId == null) {
            return Collections.emptyMap();
        }
        LoadImportBatch batch = batchMapper.selectById(batchId);
        if (batch == null) {
            return Collections.emptyMap();
        }
        Long pid = batch.getProjectId() != null ? batch.getProjectId() : 1L;
        rawDataMapper.delete(new LambdaQueryWrapper<LoadRawData>().eq(LoadRawData::getBatchId, batchId));
        batchMapper.deleteById(batchId);
        return aggregationService.aggregateProjectSameTimePoints(pid);
    }

    public Long getBatchProjectId(Long batchId) {
        if (batchId == null) {
            return null;
        }
        LoadImportBatch batch = batchMapper.selectById(batchId);
        return batch != null ? batch.getProjectId() : null;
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
        boolean hasDateFilter = dataDate != null && !dataDate.trim().isEmpty();
        if (hasDateFilter) {
            wrapper.eq(LoadRawData::getDataDate, LocalDate.parse(dataDate.trim()));
        }
        wrapper.orderByAsc(LoadRawData::getDataDate, LoadRawData::getBatchId, LoadRawData::getHourIndex);
        if (batchId == null && !hasDateFilter) {
            wrapper.last("LIMIT 10000");
        }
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

    /**
     * 将同一文件内的子小时多点采样(如15分钟4点、30分钟2点)按小时求平均功率，避免误累加放大
     */
    public List<LoadRawData> normalizeHourlySamples(List<LoadRawData> rawRows) {
        if (rawRows == null || rawRows.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, List<LoadRawData>> grouped = new LinkedHashMap<>();
        for (LoadRawData r : rawRows) {
            if (r.getDataDate() == null || r.getHourIndex() == null) {
                continue;
            }
            String key = r.getDataDate() + "#" + r.getHourIndex();
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }

        List<LoadRawData> normalized = new ArrayList<>(grouped.size());
        for (List<LoadRawData> bucket : grouped.values()) {
            LoadRawData first = bucket.get(0);
            int count = bucket.size();
            if (count == 1) {
                if (first.getSampleCount() == null) {
                    first.setSampleCount(1);
                }
                normalized.add(first);
                continue;
            }
            BigDecimal sumP = BigDecimal.ZERO;
            BigDecimal sumQ = BigDecimal.ZERO;
            int validP = 0;
            int validQ = 0;
            for (LoadRawData item : bucket) {
                if (item.getActivePower() != null) {
                    sumP = sumP.add(item.getActivePower());
                    validP++;
                }
                if (item.getReactivePower() != null) {
                    sumQ = sumQ.add(item.getReactivePower());
                    validQ++;
                }
            }
            BigDecimal avgP = validP > 0
                    ? sumP.divide(BigDecimal.valueOf(validP), 6, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            BigDecimal avgQ = validQ > 0
                    ? sumQ.divide(BigDecimal.valueOf(validQ), 6, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            LoadRawData avgRow = new LoadRawData();
            avgRow.setSourceFile(first.getSourceFile());
            avgRow.setDataDate(first.getDataDate());
            avgRow.setSampleMode(first.getSampleMode());
            avgRow.setTimePoint(String.format("%02d:00", first.getHourIndex()));
            avgRow.setHourIndex(first.getHourIndex());
            avgRow.setActivePower(avgP);
            avgRow.setReactivePower(avgQ);
            avgRow.setSampleCount(count);
            normalized.add(avgRow);
        }
        return normalized;
    }

    private String resolveMeterCode(String meterCodeParam, String meterNamePrefix, String fileName) {
        if (meterCodeParam != null && !meterCodeParam.trim().isEmpty()) {
            return meterCodeParam.trim();
        }
        if (meterNamePrefix != null && !meterNamePrefix.trim().isEmpty()) {
            return meterNamePrefix.trim();
        }
        String base = extractMeterName(fileName != null ? fileName : "");
        // 去掉常见日期与导出时间戳后缀，如 _2026-10-21T104324.127 或 -20251018
        String stripped = base
                .replaceAll("[-_]?\\d{4}[-_.]?\\d{2}[-_.]?\\d{2}[T_ -]?\\d{0,6}(\\.\\d+)?", "")
                .replaceAll("[\\s_-]+$", "")
                .trim();
        if (stripped.isEmpty() || stripped.contains("功率查询按日值冻结数据列表")) {
            return "DEFAULT_METER";
        }
        return stripped;
    }
}
