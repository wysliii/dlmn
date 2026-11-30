package com.ruoyi.loadsim.pvstorage.service.engine;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.LoadSimCore;
import com.ruoyi.core.api.kernel.PvEssKernel;
import com.ruoyi.license.ExcelWatermarkHelper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.pvstorage.domain.*;
import com.ruoyi.loadsim.pvstorage.service.provider.HourlySeriesProviderRegistry;
import com.ruoyi.loadsim.pvstorage.service.provider.SimulationRequestContext;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 引擎一（8760小时逐时能量平衡与光储充调度）与引擎二（样本日按月份×工作日类型外推全年365天）核心计算服务
 */
@Service
public class PvEss8760EngineService {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final Pattern DATE_ONLY_PATTERN = Pattern.compile(
            "^(?:\\d{4}[-/年]\\d{1,2}[-/月]\\d{1,2}日?|\\d{1,2}[-/]\\d{1,2}|\\d{1,2}月\\d{1,2}日)$");
    private static final Pattern TIME_ONLY_PATTERN = Pattern.compile(
            "^(?:\\d{1,2}:\\d{1,2}(?::\\d{1,2})?|\\d{1,2}时(?:\\d{1,2}分?)?)$");
    private static final String MODULE_KEY_BUILTIN = "PV_BUILTIN_CURVES";
    private static final ObjectMapper LENIENT_MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final CalendarService calendarService;
    private final HourlySeriesProviderRegistry providerRegistry;
    private final LoadProjectMapper projectMapper;

    @Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired(required = false)
    private CoreRuntime coreRuntime;

    @Autowired(required = false)
    private PvEssKernel pvEssKernel;

    public PvEss8760EngineService(
            CalendarService calendarService,
            HourlySeriesProviderRegistry providerRegistry,
            LoadProjectMapper projectMapper) {
        this.calendarService = calendarService;
        this.providerRegistry = providerRegistry;
        this.projectMapper = projectMapper;
    }

    private PvEssKernel resolveKernel() {
        return pvEssKernel != null ? pvEssKernel : LoadSimCore.currentRuntime().pvEssKernel();
    }

    /**
     * 执行 8760 全年（或样本日）逐时仿真 + 365 天外推计算（核心数学平衡与财务核算委托至 loadsim-core 内核）
     */
    public PvStorageSimulationResult simulate(PvStorageSimulationRequest req) {
        if (req == null) {
            req = new PvStorageSimulationRequest();
        }
        Long projectId = req.getProjectId() != null && req.getProjectId() > 0 ? req.getProjectId() : 1L;
        int simYear = req.getSimYear() != null ? req.getSimYear() : 2026;

        applySavedBuiltinDefaultsIfAbsent(req, projectId);

        TouTariffConfig tariffConfig = req.getTariffConfig() != null
                ? req.getTariffConfig() : buildProjectDefaultTariff(projectId);
        HeatPumpStrategyConfig hpConfig = req.getHeatPumpConfig() != null
                ? req.getHeatPumpConfig() : HeatPumpStrategyConfig.createDefault();

        Map<LocalDate, String> calendarMap = loadCalendarMap(projectId, simYear, req.getHolidayOverrides());
        List<LocalDateTime> timeSlots = buildTimeSlots(simYear, req.getTimestamps());

        SimulationRequestContext ctx = new SimulationRequestContext(
                req, projectId, simYear, timeSlots, calendarMap, tariffConfig, hpConfig);

        double[] baseLoad = providerRegistry.resolveBaseLoad(ctx);
        double[] heatPumpLoad = providerRegistry.resolveHeatPumpLoad(ctx);
        double[] otherLoad = providerRegistry.resolveOtherLoad(ctx);
        double[] pvRawBaseline = providerRegistry.resolvePvBaseline(ctx);

        applyTargetAnnualCalibration(baseLoad, req.getBaseLoadSource());
        applyTargetAnnualCalibration(heatPumpLoad, req.getHeatPumpSource());
        applyTargetAnnualCalibration(pvRawBaseline, req.getPvBaselineSource());

        double pvBaseRef = (ctx.getResolvedPvBaseCapRef() != null && ctx.getResolvedPvBaseCapRef() > 1e-6)
                ? ctx.getResolvedPvBaseCapRef()
                : val(req.getPvBaseCapRef(), 187.0);
        if (pvBaseRef <= 1e-9) {
            pvBaseRef = 187.0;
        }

        return resolveKernel().buildFullSimulationResult(
                req, timeSlots, tariffConfig, hpConfig, calendarMap,
                baseLoad, heatPumpLoad, otherLoad, pvRawBaseline, pvBaseRef);
    }

    /**
     * 引擎一：8760 小时逐时能量平衡与光储充调度（向后兼容公开签名）
     */
    public List<PvStorageHourlyRow> runHourlyBalanceEngine(
            PvStorageSimulationRequest req,
            List<LocalDateTime> timeSlots,
            TouTariffConfig tariffConfig,
            double[] baseLoad,
            double[] heatPumpLoad,
            double[] otherLoad,
            double[] pvRawBaseline) {
        double pvBaseRef = val(req != null ? req.getPvBaseCapRef() : null, 187.0);
        if (pvBaseRef <= 1e-9) {
            pvBaseRef = 187.0;
        }
        return resolveKernel().runHourlyBalanceEngine(
                req, timeSlots, tariffConfig, baseLoad, heatPumpLoad, otherLoad, pvRawBaseline, pvBaseRef);
    }

    /**
     * 引擎二：样本日按「月份 × 工作日/非工作日」映射全年 365 天收益外推引擎
     */
    public PvStorageSimulationResult.Extrapolation365Result extrapolate365(
            List<PvStorageHourlyRow> hourlyRows,
            int year,
            Map<LocalDate, String> calendarMap) {
        return resolveKernel().extrapolate365(hourlyRows, year, calendarMap);
    }

    /**
     * 热泵全年 365 天策略电费表（热泵运行电费 Sheet）
     */
    public PvStorageSimulationResult.HeatPump365Result computeHeatPump365(
            int year,
            Map<LocalDate, String> calendarMap,
            TouTariffConfig tariffConfig,
            HeatPumpStrategyConfig hpConfig) {
        return resolveKernel().computeHeatPump365(year, calendarMap, tariffConfig, hpConfig);
    }

    /**
     * 解析上传的 Excel (.xls/.xlsx) 或 CSV/文本时序数据，提取数值序列与时间戳
     */
    public Map<String, Object> parseImportedSeries(MultipartFile file, String textContent) throws Exception {
        List<String> timestamps = new ArrayList<>();
        Map<String, List<Double>> columns = new LinkedHashMap<>();
        List<String> headers = new ArrayList<>();
        List<String[]> dataRows = new ArrayList<>();

        if (file != null && !file.isEmpty()) {
            String fname = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase() : "";
            if (fname.endsWith(".xlsx") || fname.endsWith(".xls")) {
                parseExcelSheet(file, headers, dataRows);
            } else {
                byte[] bytes = file.getBytes();
                String rawText = decodeTextWithFallback(bytes);
                try (BufferedReader br = new BufferedReader(new java.io.StringReader(rawText))) {
                    parseTextLines(br, headers, dataRows);
                }
            }
        } else if (textContent != null && !textContent.trim().isEmpty()) {
            try (BufferedReader br = new BufferedReader(new java.io.StringReader(textContent))) {
                parseTextLines(br, headers, dataRows);
            }
        }

        extractTimestampsAndColumns(headers, dataRows, timestamps, columns);

        Map.Entry<String, List<Double>> selected = selectPrimarySeriesColumn(columns);
        List<Double> primarySeries = selected != null ? selected.getValue() : Collections.emptyList();
        String selectedColumn = selected != null ? selected.getKey() : null;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("timestamps", timestamps);
        result.put("columns", columns);
        result.put("selectedColumn", selectedColumn);
        result.put("series", primarySeries);
        result.put("count", primarySeries.size());
        return result;
    }

    private void parseExcelSheet(MultipartFile file, List<String> headers, List<String[]> dataRows) throws Exception {
        try (Workbook wb = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = wb.getSheetAt(0);
            DataFormatter fmt = new DataFormatter();
            FormulaEvaluator evaluator = wb.getCreationHelper().createFormulaEvaluator();
            boolean checkedHeader = false;
            for (int r = 0; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null || row.getLastCellNum() <= 0) continue;
                int lastCol = row.getLastCellNum();
                String[] vals = new String[lastCol];
                boolean anyNonEmpty = false;
                for (int c = 0; c < lastCol; c++) {
                    String cellVal = formatCell(row.getCell(c), fmt, evaluator);
                    vals[c] = cellVal;
                    if (!cellVal.isEmpty()) anyNonEmpty = true;
                }
                if (!anyNonEmpty) continue;

                if (!checkedHeader) {
                    checkedHeader = true;
                    boolean firstRowIsHeader = false;
                    for (int c = 0; c < lastCol; c++) {
                        String cellVal = vals[c];
                        if (!cellVal.isEmpty() && parseNumber(cellVal) == null && !looksLikeDateOrTime(cellVal)) {
                            firstRowIsHeader = true;
                            break;
                        }
                    }
                    if (firstRowIsHeader) {
                        for (int c = 0; c < lastCol; c++) {
                            headers.add(vals[c].isEmpty() ? ("列" + (c + 1)) : vals[c]);
                        }
                        continue;
                    }
                    for (int c = 0; c < lastCol; c++) {
                        headers.add("列" + (c + 1));
                    }
                }
                dataRows.add(vals);
            }
        }
    }

    private void parseTextLines(BufferedReader br, List<String> headers, List<String[]> dataRows) throws Exception {
        String line;
        boolean checkedHeader = false;
        while ((line = br.readLine()) != null) {
            line = line.replace("\uFEFF", "").trim();
            if (line.isEmpty()) continue;
            // 若包含逗号、制表符或分号，则按分隔符拆分，避免把 "2026-01-01 00:00:00" 中间的空格拆开
            String[] rawParts = (line.contains(",") || line.contains("\t") || line.contains(";"))
                    ? line.split("[,\\t;]+")
                    : line.split("\\s+");
            String[] parts = new String[rawParts.length];
            for (int i = 0; i < rawParts.length; i++) {
                parts[i] = rawParts[i].trim();
            }
            if (!checkedHeader) {
                checkedHeader = true;
                boolean hasTextHeader = false;
                for (String trimmed : parts) {
                    if (!trimmed.isEmpty() && parseNumber(trimmed) == null && !looksLikeDateOrTime(trimmed)) {
                        hasTextHeader = true;
                        break;
                    }
                }
                if (hasTextHeader) {
                    for (int i = 0; i < parts.length; i++) {
                        String h = parts[i];
                        headers.add(h.isEmpty() ? ("列" + (i + 1)) : h);
                    }
                    continue;
                }
                for (int i = 0; i < parts.length; i++) {
                    headers.add("列" + (i + 1));
                }
            }
            dataRows.add(parts);
        }
    }

    private void extractTimestampsAndColumns(
            List<String> headers,
            List<String[]> dataRows,
            List<String> timestamps,
            Map<String, List<Double>> columns) {
        if (dataRows.isEmpty()) {
            return;
        }
        int colCount = headers.size();
        for (String[] row : dataRows) {
            if (row.length > colCount) {
                for (int c = colCount; c < row.length; c++) {
                    headers.add("列" + (c + 1));
                }
                colCount = row.length;
            }
        }
        if (colCount == 0) {
            return;
        }

        int[] fullDtCount = new int[colCount];
        int[] dateOnlyCount = new int[colCount];
        int[] timeOnlyCount = new int[colCount];
        int[] numCount = new int[colCount];
        int[] hourNumCount = new int[colCount];

        for (String[] row : dataRows) {
            for (int c = 0; c < row.length; c++) {
                String v = row[c];
                if (v == null || v.isEmpty()) continue;
                Double num = parseNumber(v);
                if (num != null) {
                    numCount[c]++;
                    if (num >= 0.0 && num <= 24.0 && Math.abs(num - Math.rint(num)) < 1e-6) {
                        hourNumCount[c]++;
                    }
                } else if (SimulationRequestContext.parseMonthDayHourKey(v) != null) {
                    fullDtCount[c]++;
                } else if (DATE_ONLY_PATTERN.matcher(v).matches()) {
                    dateOnlyCount[c]++;
                } else if (TIME_ONLY_PATTERN.matcher(v).matches()) {
                    timeOnlyCount[c]++;
                }
            }
        }

        int fullDtCol = -1;
        for (int c = 0; c < colCount; c++) {
            if (fullDtCount[c] > 0 && fullDtCount[c] >= numCount[c]) {
                fullDtCol = c;
                break;
            }
        }

        int dateCol = -1;
        int timeCol = -1;
        int monthCol = -1;
        int dayCol = -1;
        int hourCol = -1;
        if (fullDtCol < 0) {
            for (int c = 0; c < colCount; c++) {
                if (dateOnlyCount[c] > 0 && dateOnlyCount[c] >= numCount[c]) {
                    dateCol = c;
                    break;
                }
            }
            if (dateCol >= 0) {
                for (int c = 0; c < colCount; c++) {
                    if (c == dateCol) continue;
                    if (timeOnlyCount[c] > 0 && timeOnlyCount[c] >= numCount[c]) {
                        timeCol = c;
                        break;
                    }
                }
                if (timeCol < 0) {
                    for (int c = 0; c < colCount; c++) {
                        if (c == dateCol) continue;
                        if (numCount[c] > 0 && hourNumCount[c] == numCount[c] && isHourHeader(headers.get(c))) {
                            timeCol = c;
                            break;
                        }
                    }
                }
            }
            if (dateCol < 0 || timeCol < 0) {
                for (int c = 0; c < colCount; c++) {
                    if (numCount[c] <= 0) continue;
                    String h = headers.get(c);
                    if (monthCol < 0 && isMonthHeader(h)) {
                        monthCol = c;
                    } else if (dayCol < 0 && isDayHeader(h)) {
                        dayCol = c;
                    } else if (hourCol < 0 && isHourHeader(h)) {
                        hourCol = c;
                    }
                }
            }
        }

        for (String[] row : dataRows) {
            boolean rowHasNumeric = false;
            for (int c = 0; c < row.length; c++) {
                if (c == fullDtCol) continue;
                String cellVal = row[c];
                String colName = c < headers.size() ? headers.get(c) : ("列" + (c + 1));
                Double num = parseNumber(cellVal);
                if (num != null) {
                    columns.computeIfAbsent(colName, k -> new ArrayList<>()).add(num);
                    rowHasNumeric = true;
                }
            }

            if (!rowHasNumeric) {
                continue;
            }
            String ts = null;
            if (fullDtCol >= 0) {
                String v = cellAt(row, fullDtCol);
                if (!v.isEmpty() && parseNumber(v) == null && looksLikeDateOrTime(v)) {
                    ts = v.replace("/", "-");
                }
            } else if (dateCol >= 0 && timeCol >= 0) {
                String d = cellAt(row, dateCol);
                String tm = cellAt(row, timeCol);
                if (!d.isEmpty() && !tm.isEmpty()) {
                    Double hNum = parseNumber(tm);
                    if (hNum != null) {
                        ts = d.replace("/", "-") + " " + String.format("%02d:00", (int) Math.round(hNum));
                    } else {
                        ts = d.replace("/", "-") + " " + tm;
                    }
                }
            } else if (monthCol >= 0 && dayCol >= 0 && hourCol >= 0) {
                Double m = parseNumber(cellAt(row, monthCol));
                Double d = parseNumber(cellAt(row, dayCol));
                Double h = parseNumber(cellAt(row, hourCol));
                if (m != null && d != null && h != null) {
                    ts = String.format("%d/%d %02d:00",
                            (int) Math.round(m), (int) Math.round(d), (int) Math.round(h));
                }
            } else if (row.length > 1) {
                String v0 = cellAt(row, 0);
                if (!v0.isEmpty() && parseNumber(v0) == null && looksLikeDateOrTime(v0)) {
                    ts = v0.replace("/", "-");
                }
            }
            if (ts != null) {
                timestamps.add(ts);
            }
        }
    }

    private Map.Entry<String, List<Double>> selectPrimarySeriesColumn(Map<String, List<Double>> columns) {
        if (columns == null || columns.isEmpty()) {
            return null;
        }
        Map.Entry<String, List<Double>> nonMetaFallback = null;
        Map.Entry<String, List<Double>> firstNonEmpty = null;
        for (Map.Entry<String, List<Double>> entry : columns.entrySet()) {
            List<Double> vals = entry.getValue();
            if (vals == null || vals.isEmpty()) continue;
            if (firstNonEmpty == null) {
                firstNonEmpty = entry;
            }
            String h = entry.getKey() != null ? entry.getKey().toLowerCase(Locale.ROOT) : "";
            if (isAlwaysMetadataColumn(h)) {
                continue;
            }
            if (hasPowerOrLoadKeyword(h)) {
                return entry;
            }
            if (!isCalendarMetadataColumn(h) && nonMetaFallback == null) {
                nonMetaFallback = entry;
            }
        }
        if (nonMetaFallback != null) {
            return nonMetaFallback;
        }
        return firstNonEmpty != null ? firstNonEmpty : columns.entrySet().iterator().next();
    }

    private boolean hasPowerOrLoadKeyword(String lowerHeader) {
        return lowerHeader.contains("功率") || lowerHeader.contains("出力") || lowerHeader.contains("发电")
                || lowerHeader.contains("负荷") || lowerHeader.contains("电量") || lowerHeader.contains("pv")
                || lowerHeader.contains("load") || lowerHeader.contains("power") || lowerHeader.contains("kw");
    }

    private boolean isAlwaysMetadataColumn(String lowerHeader) {
        return lowerHeader.contains("序号") || lowerHeader.contains("行号") || lowerHeader.equals("id")
                || lowerHeader.contains("index") || lowerHeader.contains("时段标志") || lowerHeader.contains("flag")
                || lowerHeader.contains("电价") || lowerHeader.contains("tariff") || lowerHeader.contains("price")
                || lowerHeader.contains("时间戳") || lowerHeader.equals("日期") || lowerHeader.equals("time")
                || lowerHeader.equals("date");
    }

    private boolean isCalendarMetadataColumn(String lowerHeader) {
        return lowerHeader.contains("年份") || lowerHeader.equals("year") || lowerHeader.contains("月份")
                || lowerHeader.equals("month") || lowerHeader.equals("月") || lowerHeader.equals("日")
                || lowerHeader.equals("day") || lowerHeader.equals("小时") || lowerHeader.equals("hour")
                || lowerHeader.equals("时");
    }

    private boolean isMonthHeader(String header) {
        if (header == null) return false;
        String h = header.trim().toLowerCase(Locale.ROOT);
        if (hasPowerOrLoadKeyword(h) || isAlwaysMetadataColumn(h)) return false;
        return "月".equals(h) || "月份".equals(h) || "month".equals(h) || h.contains("月份") || h.contains("month");
    }

    private boolean isDayHeader(String header) {
        if (header == null) return false;
        String h = header.trim().toLowerCase(Locale.ROOT);
        if (hasPowerOrLoadKeyword(h) || isAlwaysMetadataColumn(h)) return false;
        return "日".equals(h) || "天".equals(h) || "day".equals(h);
    }

    private boolean isHourHeader(String header) {
        if (header == null) return false;
        String h = header.trim().toLowerCase(Locale.ROOT);
        if (hasPowerOrLoadKeyword(h) || isAlwaysMetadataColumn(h)) return false;
        return "小时".equals(h) || "时".equals(h) || "hour".equals(h) || "hr".equals(h)
                || "hours".equals(h) || h.contains("小时") || h.contains("hour");
    }

    private String cellAt(String[] row, int idx) {
        if (row == null || idx < 0 || idx >= row.length || row[idx] == null) {
            return "";
        }
        return row[idx].trim();
    }

    private String formatCell(Cell cell, DataFormatter fmt, FormulaEvaluator evaluator) {
        if (cell == null) return "";
        try {
            CellType cellType = cell.getCellType();
            double numVal = 0.0;
            boolean isNumericDate = false;
            if (cellType == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
                numVal = cell.getNumericCellValue();
                isNumericDate = true;
            } else if (cellType == CellType.FORMULA && evaluator != null) {
                CellValue cv = evaluator.evaluate(cell);
                if (cv != null && cv.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
                    numVal = cv.getNumberValue();
                    isNumericDate = true;
                }
            }
            if (isNumericDate) {
                LocalDateTime ldt = DateUtil.getLocalDateTime(numVal);
                if (ldt != null) {
                    if (ldt.getSecond() >= 30) {
                        ldt = ldt.plusMinutes(1);
                    }
                    ldt = ldt.withSecond(0).withNano(0);
                    if (numVal >= 0.0 && numVal < 1.0) {
                        return String.format("%02d:%02d", ldt.getHour(), ldt.getMinute());
                    }
                    return ldt.format(TS_FMT);
                }
            }
            return fmt.formatCellValue(cell, evaluator).trim();
        } catch (Exception e) {
            return fmt.formatCellValue(cell).trim();
        }
    }

    private Double parseNumber(String s) {
        if (s == null || s.isEmpty()) return null;
        String clean = s.replace(",", "").trim();
        if (clean.isEmpty()) return null;
        try {
            double v = Double.parseDouble(clean);
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean looksLikeDateOrTime(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
        if (SimulationRequestContext.parseMonthDayHourKey(t) != null
                || DATE_ONLY_PATTERN.matcher(t).matches()
                || TIME_ONLY_PATTERN.matcher(t).matches()) {
            return true;
        }
        return t.matches(".*\\d[-/:]\\d.*");
    }

    private String decodeTextWithFallback(byte[] bytes) {
        String utf8 = new String(bytes, StandardCharsets.UTF_8);
        if (!utf8.contains("\uFFFD")) {
            return utf8;
        }
        return new String(bytes, java.nio.charset.Charset.forName("GBK"));
    }

    /**
     * 导出包含 25 列 (A~Y) 8760 明细表、365 天收益外推表与热泵电费表的完整 Excel
     */
    public byte[] exportExcel(PvStorageSimulationRequest req) throws Exception {
        PvStorageSimulationRequest exportReq = req != null ? req : new PvStorageSimulationRequest();
        exportReq.setReturnAllHourly(true);
        PvStorageSimulationResult res = simulate(exportReq);

        try (SXSSFWorkbook wb = new SXSSFWorkbook(500);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            // Sheet 1: 8760逐时仿真明细 (A~Y + Z + AE + 分账收益 + 实省电费总账)
            Sheet s1 = wb.createSheet("8760逐时仿真明细");
            String[] h1 = {
                    "A_时间戳", "B_时段名称", "C_分时电价(元/kWh)", "D_日常基础负荷(kW)", "E_热泵运行负荷(kW)",
                    "F_其他负荷(kW)", "G_总负荷(kW)", "H_是否超载", "I_光伏发电功率(kW)", "J_超载功率(kW)",
                    "K_光伏直供负荷(kW)", "L_光伏余电(kW)", "M_光伏余电充储能(kW)", "N_光伏弃电(kW)",
                    "O_光伏直供后净负荷(kW)", "P_超载削峰放电(kW)", "Q_高电价套利放电(kW)", "R_变压器富余容量(kW)",
                    "S_低谷电网充储能(kW)", "T_储能总充电(kW)", "U_小时初储能电量(kWh)", "V_电网实际供电(kW)",
                    "W_缺电功率(kW)", "X_储能单小时收益(元)", "Y_可供充电桩余量(kW)", "Z_时段标志",
                    "AE_187kWp基准出力(kW)", "光伏单小时收益(元)", "无光储基准电费(元)", "有光储实付电费(元)", "实省电费总账(元)"
            };
            Row r0 = s1.createRow(0);
            for (int c = 0; c < h1.length; c++) {
                r0.createCell(c).setCellValue(h1[c]);
            }
            List<PvStorageHourlyRow> rows = res.getHourlyRows();
            for (int i = 0; i < rows.size(); i++) {
                PvStorageHourlyRow d = rows.get(i);
                Row r = s1.createRow(i + 1);
                r.createCell(0).setCellValue(d.getTimestamp());
                r.createCell(1).setCellValue(d.getPeriodType());
                r.createCell(2).setCellValue(d.getTariff());
                r.createCell(3).setCellValue(d.getBaseLoad());
                r.createCell(4).setCellValue(d.getHeatPumpLoad());
                r.createCell(5).setCellValue(d.getOtherLoad());
                r.createCell(6).setCellValue(d.getTotalLoad());
                r.createCell(7).setCellValue(d.isOverload() ? "是" : "否");
                r.createCell(8).setCellValue(d.getPvPower());
                r.createCell(9).setCellValue(d.getOverloadPower());
                r.createCell(10).setCellValue(d.getPvDirectToLoad());
                r.createCell(11).setCellValue(d.getPvSurplus());
                r.createCell(12).setCellValue(d.getPvToEssCharge());
                r.createCell(13).setCellValue(d.getPvCurtailment());
                r.createCell(14).setCellValue(d.getNetLoadAfterPv());
                r.createCell(15).setCellValue(d.getOverloadEssDischarge());
                r.createCell(16).setCellValue(d.getPeakArbitrageEssDischarge());
                r.createCell(17).setCellValue(d.getTransformerMargin());
                r.createCell(18).setCellValue(d.getGridToEssCharge());
                r.createCell(19).setCellValue(d.getTotalEssCharge());
                r.createCell(20).setCellValue(d.getCurrentSocKwh());
                r.createCell(21).setCellValue(d.getGridActualSupply());
                r.createCell(22).setCellValue(d.getPowerShortage());
                r.createCell(23).setCellValue(d.getEssHourlyRevenue());
                r.createCell(24).setCellValue(d.getEvChargerAvailablePower());
                r.createCell(25).setCellValue(d.getPeakFlag());
                r.createCell(26).setCellValue(d.getPvRawBaseline());
                r.createCell(27).setCellValue(d.getPvHourlyRevenue());
                r.createCell(28).setCellValue(d.getBaselineGridCostYuan());
                r.createCell(29).setCellValue(d.getActualGridCostYuan());
                r.createCell(30).setCellValue(d.getActualBillSavedYuan());
            }

            // Sheet 2: 365天收益外推汇总
            Sheet s2 = wb.createSheet("365天收益外推汇总");
            Row s2h = s2.createRow(0);
            String[] h2 = {"月份", "样本工作日天数", "样本非工作日天数", "全年工作日天数", "全年非工作日天数",
                    "工作日日均光伏收益(元)", "非工作日日均光伏收益(元)", "月外推光伏总收益(元)",
                    "工作日日均储能收益(元)", "非工作日日均储能收益(元)", "月外推储能总收益(元)"};
            for (int c = 0; c < h2.length; c++) s2h.createCell(c).setCellValue(h2[c]);
            List<PvStorageSimulationResult.MonthWorkdayAvg> mat = res.getExtrapolation365().getMonthlyMatrix();
            for (int i = 0; i < mat.size(); i++) {
                PvStorageSimulationResult.MonthWorkdayAvg m = mat.get(i);
                Row r = s2.createRow(i + 1);
                r.createCell(0).setCellValue(m.getMonth() + "月");
                r.createCell(1).setCellValue(m.getWorkdaySampleCount());
                r.createCell(2).setCellValue(m.getNonWorkdaySampleCount());
                r.createCell(3).setCellValue(m.getCalendarWorkdayCount());
                r.createCell(4).setCellValue(m.getCalendarNonWorkdayCount());
                r.createCell(5).setCellValue(m.getWorkdayAvgPvRev());
                r.createCell(6).setCellValue(m.getNonWorkdayAvgPvRev());
                r.createCell(7).setCellValue(m.getMonthTotalPvRev());
                r.createCell(8).setCellValue(m.getWorkdayAvgEssRev());
                r.createCell(9).setCellValue(m.getNonWorkdayAvgEssRev());
                r.createCell(10).setCellValue(m.getMonthTotalEssRev());
            }

            // Sheet 3: 热泵全年电费
            Sheet s3 = wb.createSheet("热泵12时段全年电费");
            Row s3h = s3.createRow(0);
            String[] h3 = {"序号", "日期区间", "工况说明", "工作日日耗电(kWh)", "非工作日日耗电(kWh)", "全年天数", "区间总耗电(kWh)", "区间总电费(元)"};
            for (int c = 0; c < h3.length; c++) s3h.createCell(c).setCellValue(h3[c]);
            List<PvStorageSimulationResult.HeatPumpPeriodRow> hpList = res.getHeatPump365().getPeriodSummaries();
            for (int i = 0; i < hpList.size(); i++) {
                PvStorageSimulationResult.HeatPumpPeriodRow p = hpList.get(i);
                Row r = s3.createRow(i + 1);
                r.createCell(0).setCellValue(p.getSeq());
                r.createCell(1).setCellValue(p.getDateRange());
                r.createCell(2).setCellValue(p.getConditionName());
                r.createCell(3).setCellValue(p.getWorkdayDailyKwh());
                r.createCell(4).setCellValue(p.getNonWorkdayDailyKwh());
                r.createCell(5).setCellValue(p.getDaysCount());
                r.createCell(6).setCellValue(p.getTotalKwh());
                r.createCell(7).setCellValue(p.getTotalCostYuan());
            }

            // Sheet 4: 计费口径与实省电费总账核对
            writeBillingAccountingSheet(wb, res);

            ExcelWatermarkHelper.apply(wb, coreRuntime);
            wb.write(bos);
            wb.dispose();
            return bos.toByteArray();
        }
    }

    private void writeBillingAccountingSheet(SXSSFWorkbook wb, PvStorageSimulationResult res) {
        Sheet s4 = wb.createSheet("计费口径与实省电费总账");
        PvStorageSimulationResult.KpiSummary k = res.getKpi();
        PvStorageSimulationResult.BillingBreakdown b = res.getBillingBreakdown();
        String[][] rows = {
                {"项目", "数值 / 公式", "说明"},
                {"分账计费口径", b != null ? b.getAccountingModeLabel() : k.getAccountingMode(), "支持 MARGINAL / EXCEL_TRANSFER / EXCEL_8760_GROSS"},
                {"电价模式", b != null ? b.getPricingModeLabel() : "-", "分时电价 (TOU) 或固定电价 (FIXED)"},
                {"光伏单小时收益公式", b != null ? b.getPvRevenueFormula() : "-", "按所选口径归因到光伏侧的省电收益"},
                {"储能单小时收益公式", b != null ? b.getEssRevenueFormula() : "-", "按所选口径归因到储能侧的净收益"},
                {"无光储基准电网电费 (元)", String.format("%.2f", k.getBaselineGridCostYuan()), "SUM(总负荷G × 电价C)"},
                {"有光储实付电网电费 (元)", String.format("%.2f", k.getActualGridCostYuan()), "SUM(电网实际供电V × 电价C)，含低谷充储电费"},
                {"实省电费总账 (元)", String.format("%.2f", k.getActualTotalSavingsYuan()), "基准电费 - 实付电费 = SUM((G - V) × C)"},
                {"电费节省率 (%)", String.format("%.2f%%", k.getBillSavingsRate()), "实省电费总账 / 无光储基准电费"},
                {"光伏全年分账收益 (元)", String.format("%.2f", k.getTotalPvRevenueYuan()), "其中直供基准 SUM(K×C)=" + String.format("%.2f", k.getPvDirectRevenueYuan())},
                {"年光伏实际消纳电量 Σ(I-N) (kWh)", String.format("%.4f", k.getTotalPvConsumedKwh()), "实际消纳电量 = 总发电量 SUM(I) - 弃电量 SUM(N)"},
                {"光伏收益单价-按总发电量 ΣY/ΣI (元/kWh)", String.format("%.6f", k.getPvAvgPriceByGen()), "总收益 / 总发电量（含弃电分摊）"},
                {"光伏收益单价-按实际消纳电量 ΣY/Σ(I-N) (元/kWh)", String.format("%.6f", k.getPvAvgPriceByConsumed()), "总收益 / 实际消纳电量（度电避险电价）"},
                {"无弃电100%自发自用理论收益 Σ(I×C) (元)", String.format("%.2f", k.getPvTheoreticalFullUseRevenueYuan()), "假设全部发电均按分时电价消纳时的理论收益上限"},
                {"无弃电100%自发自用理论单价 (元/kWh)", String.format("%.6f", k.getPvTheoreticalFullUseAvgPrice()), "SUM(I×C) / SUM(I)"},
                {"储能全年分账净收益 (元)", String.format("%.2f", k.getTotalEssRevenueYuan()), "放电总值 SUM((P+Q)×C)=" + String.format("%.2f", k.getEssDischargeValueYuan()) + "，低谷购电 SUM(S×C)=" + String.format("%.2f", k.getGridEssChargeCostYuan())},
                {"光伏 + 储能分账合计 (元)", String.format("%.2f", k.getCombinedAccountedRevenueYuan()), "与实省电费总账差额=" + String.format("%.2f", k.getAccountingOverlapDeltaYuan())},
                {"光伏余电充储总量 M (kWh)", String.format("%.2f", k.getTotalPvToEssKwh()), "真实由光伏余电充入储能的电量"},
                {"电网低谷充储总量 S (kWh)", String.format("%.2f", k.getTotalGridToEssKwh()), "低谷时段从电网购买充入储能的电量"},
                {"光伏装机等效利用小时数 (h)", String.format("%.2f", k.getPvEquivalentHours()), "全年实际总发电量 / 实际装机容量 SUM(I)/P_pv"},
                {"光伏基准出力等效时长 (h)", String.format("%.2f", k.getPvBaselineEquivalentHours()), "基准8760总电量 / 基准容量 SUM(AE)/P_base"},
                {"期初 / 期末储能电量 (kWh)", b != null ? String.format("%.2f / %.2f (Δ=%.2f)", b.getInitSocKwh(), b.getFinalSocKwh(), b.getSocDeltaKwh()) : "-", "跨年或期末剩余未放电量的物理存量变化"}
        };
        for (int i = 0; i < rows.length; i++) {
            Row r = s4.createRow(i);
            for (int c = 0; c < rows[i].length; c++) {
                r.createCell(c).setCellValue(rows[i][c]);
            }
        }
    }

    /**
     * 预览指定分类的 8760 内置曲线，并支持按目标年总电量 (kWh) 等比例校准
     */
    public Map<String, Object> previewBuiltinSeries(
            PvStorageSimulationRequest req,
            String category,
            Double targetAnnualEnergyKwh) {
        if (req == null) {
            req = new PvStorageSimulationRequest();
        }
        Long projectId = req.getProjectId() != null && req.getProjectId() > 0 ? req.getProjectId() : 1L;
        int simYear = req.getSimYear() != null ? req.getSimYear() : 2026;
        TouTariffConfig tariffConfig = req.getTariffConfig() != null
                ? req.getTariffConfig() : buildProjectDefaultTariff(projectId);
        HeatPumpStrategyConfig hpConfig = req.getHeatPumpConfig() != null
                ? req.getHeatPumpConfig() : HeatPumpStrategyConfig.createDefault();
        Map<LocalDate, String> calendarMap = loadCalendarMap(projectId, simYear, req.getHolidayOverrides());
        List<LocalDateTime> timeSlots = buildTimeSlots(simYear, req.getTimestamps());

        SimulationRequestContext ctx = new SimulationRequestContext(
                req, projectId, simYear, timeSlots, calendarMap, tariffConfig, hpConfig);

        String cat = category != null ? category.trim().toUpperCase() : "BASE_LOAD";
        double[] rawSeries;
        if ("HEAT_PUMP_LOAD".equals(cat)) {
            rawSeries = providerRegistry.resolveHeatPumpLoad(ctx);
        } else if ("PV_BASELINE".equals(cat)) {
            rawSeries = providerRegistry.resolvePvBaseline(ctx);
        } else if ("OTHER_LOAD".equals(cat)) {
            List<PvStorageSimulationRequest.ExtLoadSource> exts = req.getOtherLoadSources();
            List<Double> savedTargets = new ArrayList<>();
            if (exts != null) {
                for (PvStorageSimulationRequest.ExtLoadSource ext : exts) {
                    savedTargets.add(ext != null ? ext.getTargetAnnualEnergyKwh() : null);
                    if (ext != null) {
                        ext.setTargetAnnualEnergyKwh(null);
                    }
                }
            }
            try {
                rawSeries = providerRegistry.resolveOtherLoad(ctx);
            } finally {
                if (exts != null) {
                    for (int i = 0; i < exts.size() && i < savedTargets.size(); i++) {
                        if (exts.get(i) != null) {
                            exts.get(i).setTargetAnnualEnergyKwh(savedTargets.get(i));
                        }
                    }
                }
            }
        } else {
            rawSeries = providerRegistry.resolveBaseLoad(ctx);
        }

        double rawAnnualKwh = 0.0;
        double rawPeakKw = 0.0;
        for (double v : rawSeries) {
            rawAnnualKwh += v;
            if (v > rawPeakKw) rawPeakKw = v;
        }

        Double effectiveTarget = targetAnnualEnergyKwh != null
                ? targetAnnualEnergyKwh
                : resolveSourceTargetKwh(req, cat);
        double calibrationRatio = 1.0;
        if (effectiveTarget != null && effectiveTarget > 0 && rawAnnualKwh > 1e-9) {
            calibrationRatio = effectiveTarget / rawAnnualKwh;
        }

        double[] calibrated = new double[rawSeries.length];
        double calibratedAnnualKwh = 0.0;
        double calibratedPeakKw = 0.0;
        double[] monthlyKwh = new double[12];
        double[] typical24h = new double[24];
        int[] typicalCnt = new int[24];

        for (int i = 0; i < rawSeries.length; i++) {
            double val = rawSeries[i] * calibrationRatio;
            calibrated[i] = val;
            calibratedAnnualKwh += val;
            if (val > calibratedPeakKw) calibratedPeakKw = val;
            if (i < timeSlots.size()) {
                LocalDateTime dt = timeSlots.get(i);
                monthlyKwh[dt.getMonthValue() - 1] += val;
                int h = dt.getHour();
                typical24h[h] += val;
                typicalCnt[h]++;
            }
        }
        for (int h = 0; h < 24; h++) {
            if (typicalCnt[h] > 0) {
                typical24h[h] /= typicalCnt[h];
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("category", cat);
        out.put("totalHours", rawSeries.length);
        out.put("rawAnnualKwh", rawAnnualKwh);
        out.put("rawPeakKw", rawPeakKw);
        out.put("calibrationRatio", calibrationRatio);
        out.put("calibratedAnnualKwh", calibratedAnnualKwh);
        out.put("calibratedPeakKw", calibratedPeakKw);
        out.put("monthlyKwh", monthlyKwh);
        out.put("typical24h", typical24h);

        double pvBaseRef = val(req.getPvBaseCapRef(), 187.0);
        if (pvBaseRef <= 1e-9) {
            pvBaseRef = 187.0;
        }
        double rawEquivalentHours = pvBaseRef > 0 ? (rawAnnualKwh / pvBaseRef) : 0.0;
        double calibratedEquivalentHours = pvBaseRef > 0 ? (calibratedAnnualKwh / pvBaseRef) : 0.0;
        out.put("pvBaseCapRef", pvBaseRef);
        out.put("rawEquivalentHours", rawEquivalentHours);
        out.put("calibratedEquivalentHours", calibratedEquivalentHours);
        return out;
    }

    private TouTariffConfig buildProjectDefaultTariff(Long projectId) {
        if (projectMapper != null && projectId != null && moduleConfigService != null) {
            for (Long ancId : resolveAncestorIdsNearestFirst(projectId)) {
                Map<String, Object> groupCfg = moduleConfigService.getSavedConfigMap(ancId, "GROUP_SHARED_CONFIG");
                if (groupCfg != null && groupCfg.get("tariffConfig") instanceof Map) {
                    try {
                        TouTariffConfig inherited = LENIENT_MAPPER.convertValue(
                                groupCfg.get("tariffConfig"), TouTariffConfig.class);
                        if (inherited != null) {
                            return inherited;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        TouTariffConfig cfg = TouTariffConfig.createDefault();
        if (projectMapper != null && projectId != null) {
            LoadProject proj = projectMapper.selectById(projectId);
            String scene = proj != null ? proj.getSceneType() : null;
            if ((scene == null || "GENERAL".equalsIgnoreCase(scene)) && !resolveAncestorIdsNearestFirst(projectId).isEmpty()) {
                for (Long ancId : resolveAncestorIdsNearestFirst(projectId)) {
                    LoadProject anc = projectMapper.selectById(ancId);
                    if (anc != null && "SCHOOL".equalsIgnoreCase(anc.getSceneType())) {
                        scene = "SCHOOL";
                        break;
                    }
                }
            }
            if ("SCHOOL".equalsIgnoreCase(scene)) {
                cfg.setPricingMode("FIXED");
            }
        }
        return cfg;
    }

    private List<Long> resolveAncestorIdsNearestFirst(Long projectId) {
        if (projectId == null || projectId <= 0L || projectMapper == null) {
            return Collections.emptyList();
        }
        LoadProject proj = projectMapper.selectById(projectId);
        if (proj == null || proj.getAncestors() == null || proj.getAncestors().trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> topDown = new ArrayList<>();
        for (String part : proj.getAncestors().split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                try {
                    long id = Long.parseLong(trimmed);
                    if (id > 0L && id != projectId && !topDown.contains(id)) {
                        topDown.add(id);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        Collections.reverse(topDown);
        return topDown;
    }

    private Map<LocalDate, String> loadCalendarMap(Long projectId, int year, Map<String, String> overrides) {
        Map<LocalDate, String> map = new HashMap<>(calendarService.ensureAndGetYearCalendarMap(projectId, year));
        if (overrides != null) {
            for (Map.Entry<String, String> e : overrides.entrySet()) {
                try {
                    LocalDate d = LocalDate.parse(e.getKey(), DATE_FMT);
                    map.put(d, e.getValue());
                } catch (Exception ignored) {
                }
            }
        }
        return map;
    }

    private boolean isWorkday(LocalDate d, Map<LocalDate, String> calendarMap) {
        String type = calendarMap.get(d);
        if (type != null) {
            return "WORKDAY".equalsIgnoreCase(type);
        }
        int dow = d.getDayOfWeek().getValue();
        return dow >= 1 && dow <= 5;
    }

    private List<LocalDateTime> buildTimeSlots(int year, List<String> rawTimestamps) {
        if (rawTimestamps != null && !rawTimestamps.isEmpty()) {
            List<LocalDateTime> list = new ArrayList<>(rawTimestamps.size());
            DateTimeFormatter shortFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
            for (String s : rawTimestamps) {
                String clean = s.trim().replace("T", " ");
                if (clean.length() == 16) {
                    list.add(LocalDateTime.parse(clean, shortFmt));
                } else {
                    list.add(LocalDateTime.parse(clean, TS_FMT));
                }
            }
            return list;
        }
        List<LocalDateTime> slots = new ArrayList<>(8760);
        LocalDate d = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        while (!d.isAfter(end)) {
            if (!(d.getMonthValue() == 2 && d.getDayOfMonth() == 29)) {
                for (int h = 0; h < 24; h++) {
                    slots.add(d.atTime(h, 0));
                }
            }
            d = d.plusDays(1);
        }
        return slots;
    }

    @SuppressWarnings("unchecked")
    private void applySavedBuiltinDefaultsIfAbsent(PvStorageSimulationRequest req, Long projectId) {
        if (moduleConfigService == null || projectId == null) {
            return;
        }
        Map<String, Object> saved = moduleConfigService.getSavedConfigMap(projectId, MODULE_KEY_BUILTIN);
        if (saved == null || saved.isEmpty()) {
            for (Long ancId : resolveAncestorIdsNearestFirst(projectId)) {
                Map<String, Object> ancBuiltin = moduleConfigService.getSavedConfigMap(ancId, MODULE_KEY_BUILTIN);
                if (ancBuiltin != null && !ancBuiltin.isEmpty()) {
                    saved = ancBuiltin;
                    break;
                }
                Map<String, Object> groupCfg = moduleConfigService.getSavedConfigMap(ancId, "GROUP_SHARED_CONFIG");
                if (groupCfg != null && groupCfg.get("builtinCurves") instanceof Map) {
                    saved = (Map<String, Object>) groupCfg.get("builtinCurves");
                    if (saved != null && !saved.isEmpty()) {
                        break;
                    }
                }
            }
        }
        if (saved == null || saved.isEmpty()) {
            return;
        }
        Map<?, ?> calibrationsMap = (saved.get("calibrations") instanceof Map)
                ? (Map<?, ?>) saved.get("calibrations") : null;

        PvStorageSimulationRequest.SourceConfig pvSrc = req.getPvBaselineSource();
        boolean pvModeIsBuiltin = pvSrc == null || pvSrc.getSourceMode() == null
                || "BUILTIN_STRATEGY".equalsIgnoreCase(pvSrc.getSourceMode());
        boolean pvReqHasExplicit = pvSrc != null
                && (pvSrc.getBuiltinParams() != null || pvSrc.getTargetAnnualEnergyKwh() != null);
        Double savedBaseCap = toDouble(saved.get("pvBaseCapRef"));
        if (pvModeIsBuiltin && savedBaseCap != null && savedBaseCap > 0
                && (req.getPvBaseCapRef() == null || (!pvReqHasExplicit && Math.abs(req.getPvBaseCapRef() - 187.0) < 1e-6))) {
            req.setPvBaseCapRef(savedBaseCap);
        }

        if (req.getBaseLoadSource() != null
                && "BUILTIN_STRATEGY".equalsIgnoreCase(req.getBaseLoadSource().getSourceMode())) {
            applySourceConfigDefaults(req.getBaseLoadSource(), saved.get("baseLoadSource"), calibrationsMap, "BASE_LOAD");
        }
        if (req.getHeatPumpSource() != null
                && "BUILTIN_STRATEGY".equalsIgnoreCase(req.getHeatPumpSource().getSourceMode())) {
            if (req.getHeatPumpConfig() == null && saved.get("heatPumpConfig") != null) {
                try {
                    HeatPumpStrategyConfig parsed = LENIENT_MAPPER.convertValue(
                            saved.get("heatPumpConfig"), HeatPumpStrategyConfig.class);
                    if (parsed != null && parsed.getPeriods() != null && !parsed.getPeriods().isEmpty()) {
                        req.setHeatPumpConfig(parsed);
                    }
                } catch (Exception ignored) {
                }
            }
            applySourceConfigDefaults(req.getHeatPumpSource(), saved.get("heatPumpSource"), calibrationsMap, "HEAT_PUMP_LOAD");
        }
        if (pvSrc != null && "BUILTIN_STRATEGY".equalsIgnoreCase(pvSrc.getSourceMode())) {
            applySourceConfigDefaults(pvSrc, saved.get("pvBaselineSource"), calibrationsMap, "PV_BASELINE");
        }
    }

    private void applySourceConfigDefaults(
            PvStorageSimulationRequest.SourceConfig target,
            Object savedSourceObj,
            Map<?, ?> calibrationsMap,
            String calKey) {
        if (target == null) {
            return;
        }
        boolean hadExplicit = target.getBuiltinParams() != null || target.getTargetAnnualEnergyKwh() != null;
        PvStorageSimulationRequest.SourceConfig savedCfg = null;
        if (savedSourceObj != null) {
            try {
                savedCfg = LENIENT_MAPPER.convertValue(savedSourceObj, PvStorageSimulationRequest.SourceConfig.class);
            } catch (Exception ignored) {
            }
        }
        if (target.getBuiltinParams() == null && savedCfg != null && savedCfg.getBuiltinParams() != null) {
            target.setBuiltinParams(savedCfg.getBuiltinParams());
        }

        Map<?, ?> calItem = (calibrationsMap != null && calibrationsMap.get(calKey) instanceof Map)
                ? (Map<?, ?>) calibrationsMap.get(calKey) : null;

        if (target.getTargetAnnualEnergyKwh() == null) {
            Double t = savedCfg != null ? savedCfg.getTargetAnnualEnergyKwh() : null;
            if (t == null && calItem != null) {
                t = toDouble(calItem.get("targetAnnualKwh"));
            }
            if (t != null && t > 0) {
                target.setTargetAnnualEnergyKwh(t);
            }
        }
        if (target.getScaleFactor() == null || (!hadExplicit && Math.abs(target.getScaleFactor() - 1.0) < 1e-9)) {
            Double sf = savedCfg != null ? savedCfg.getScaleFactor() : null;
            if (sf == null && calItem != null) {
                sf = toDouble(calItem.get("scaleFactor"));
            }
            if (sf != null && sf >= 0) {
                target.setScaleFactor(sf);
            }
        }
    }

    private void applyTargetAnnualCalibration(double[] series, PvStorageSimulationRequest.SourceConfig cfg) {
        if (series == null || series.length < 8700 || cfg == null) {
            return;
        }
        if (!"BUILTIN_STRATEGY".equalsIgnoreCase(cfg.getSourceMode())) {
            return;
        }
        Double targetKwh = cfg.getTargetAnnualEnergyKwh();
        if (targetKwh == null || targetKwh <= 0) {
            return;
        }
        double sum = 0.0;
        for (double v : series) {
            sum += v;
        }
        if (sum > 1e-9) {
            double ratio = targetKwh / sum;
            for (int i = 0; i < series.length; i++) {
                series[i] *= ratio;
            }
        }
    }

    private Double resolveSourceTargetKwh(PvStorageSimulationRequest req, String cat) {
        if (req == null) {
            return null;
        }
        if ("HEAT_PUMP_LOAD".equals(cat)) {
            return req.getHeatPumpSource() != null ? req.getHeatPumpSource().getTargetAnnualEnergyKwh() : null;
        } else if ("PV_BASELINE".equals(cat)) {
            return req.getPvBaselineSource() != null ? req.getPvBaselineSource().getTargetAnnualEnergyKwh() : null;
        } else if ("OTHER_LOAD".equals(cat)) {
            if (req.getOtherLoadSources() != null && !req.getOtherLoadSources().isEmpty()
                    && req.getOtherLoadSources().get(0) != null) {
                return req.getOtherLoadSources().get(0).getTargetAnnualEnergyKwh();
            }
            return null;
        }
        return req.getBaseLoadSource() != null ? req.getBaseLoadSource().getTargetAnnualEnergyKwh() : null;
    }

    private static Double toDouble(Object val) {
        if (val instanceof Number) {
            return ((Number) val).doubleValue();
        }
        if (val != null) {
            try {
                return Double.parseDouble(val.toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private static double val(Double v, double def) {
        return v != null ? v : def;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static boolean isNumeric(String s) {
        if (s == null || s.isEmpty()) return false;
        try {
            Double.parseDouble(s);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
