package com.ruoyi.loadsim.heatload.service;

import com.ruoyi.license.ExcelWatermarkHelper;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.*;
import com.ruoyi.loadsim.heatload.engine.HeatLoadEnums;
import com.ruoyi.loadsim.heatload.engine.HeatLoadParamRegistry;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.*;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 供暖设计热负荷 6-Sheet 活公式 Excel 导出、既有 Excel 上传解析导入及 CSV 明细导出服务
 */
@Service
public class HeatLoadExcelService {

    private final HeatLoadParamRegistry registry = HeatLoadParamRegistry.getDefault();

    // ==================== 1. 解析上传的 6-Sheet Excel 计算表 ====================

    public ScenarioConfig parseExcelToScenario(InputStream is) throws IOException {
        try (Workbook wb = WorkbookFactory.create(is)) {
            FormulaEvaluator evaluator = wb.getCreationHelper().createFormulaEvaluator();
            Sheet sheet = wb.getSheet("热区输入");
            if (sheet == null) {
                sheet = wb.getNumberOfSheets() > 0 ? wb.getSheetAt(0) : null;
            }
            if (sheet == null) {
                throw new IllegalArgumentException("上传的 Excel 工作簿为空，未找到「热区输入」工作表");
            }

            ScenarioConfig sc = new ScenarioConfig();
            sc.setLabel("Excel导入工况");
            GlobalParams g = new GlobalParams();
            sc.setGlobal(g);

            // 定位顶部全局参数行（扫描包含"城市"和"室外计算温度"的表头行，下一行为数据行）
            int globalValRowIdx = 3; // 默认第4行
            int lastRow = Math.min(sheet.getLastRowNum(), 300);
            for (int r = 0; r <= Math.min(lastRow, 15); r++) {
                String a = readString(sheet.getRow(r), 0, evaluator);
                String b = readString(sheet.getRow(r), 1, evaluator);
                if ("城市".equals(a) && b.contains("室外")) {
                    globalValRowIdx = r + 1;
                    break;
                }
            }
            Row gRow = sheet.getRow(globalValRowIdx);
            if (gRow != null) {
                String cityStr = readString(gRow, 0, evaluator);
                Double twVal = readDouble(gRow, 1, evaluator);
                HeatLoadParamRegistry.CityParam matched = registry.findCityByNameOrAlias(cityStr);
                if (matched != null) {
                    g.setCityKey(matched.getKey());
                    g.setCityName(matched.getName());
                    g.setCustomCity(false);
                    g.setOutdoorTempC(matched.getOutdoorTempC());
                    g.setOutdoorTempSource(matched.getSource());
                    g.setCityMatchBy("EXCEL_IMPORT");
                } else {
                    g.setCityKey(HeatLoadEnums.CUSTOM_CITY_KEY);
                    g.setCityName(cityStr.isEmpty() ? "自定义城市" : cityStr);
                    g.setCustomCity(true);
                    g.setOutdoorTempC(twVal != null ? twVal : -15.3);
                    g.setOutdoorTempSource("Excel导入自定义");
                    g.setCityMatchBy("EXCEL_IMPORT");
                }
                String bType = readString(gRow, 2, evaluator);
                if (!bType.isEmpty()) {
                    g.setBuildingType(bType);
                }
                g.setTotalAreaM2(readDouble(gRow, 3, evaluator));
                Double totP = readDouble(gRow, 4, evaluator);
                g.setTotalPersons(totP != null ? (int) Math.round(totP) : 0);
                Double alpha = readDouble(gRow, 5, evaluator);
                g.setAlpha(alpha != null ? alpha : 0.30);
                String inc = readString(gRow, 6, evaluator);
                g.setIncludeGains("是".equals(inc) || "true".equalsIgnoreCase(inc));
                HeatLoadEnums.Era era = HeatLoadEnums.Era.fromCodeOrLabel(readString(gRow, 7, evaluator));
                g.setEra(era != null ? era.getCode() : HeatLoadEnums.Era.Y2015_PLUS.getCode());
                g.setTerminal(HeatLoadEnums.Terminal.fromCodeOrLabel(readString(gRow, 8, evaluator)).getCode());
                g.setSolarLevel(HeatLoadEnums.SolarLevel.fromCodeOrLabel(readString(gRow, 9, evaluator)).getCode());
            }

            // 定位表1、表2、表3 表头行
            int t1Header = -1, t2Header = -1, t3Header = -1;
            for (int r = globalValRowIdx + 1; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;
                String c0 = readString(row, 0, evaluator);
                String c1 = readString(row, 1, evaluator);
                if ("热区名称".equals(c0)) {
                    if (t1Header < 0 && c1.contains("年代")) {
                        t1Header = r;
                    } else if (t2Header < 0 && c1.contains("外墙")) {
                        t2Header = r;
                    } else if (t3Header < 0 && c1.contains("缝隙")) {
                        t3Header = r;
                    }
                }
            }
            if (t1Header < 0) {
                throw new IllegalArgumentException("未在「热区输入」中识别到「表1 · 热区基本参数」表头（热区名称 / 年代）");
            }

            // 预先按热区名索引表2与表3，同时支持按行偏移兜底
            Map<String, Row> t2ByName = new LinkedHashMap<>();
            List<Row> t2Rows = new ArrayList<>();
            if (t2Header >= 0) {
                int end = t3Header > t2Header ? t3Header - 1 : lastRow;
                for (int r = t2Header + 1; r <= end; r++) {
                    Row row = sheet.getRow(r);
                    String nm = readString(row, 0, evaluator);
                    if (nm.startsWith("表3")) break;
                    t2Rows.add(row);
                    if (!nm.isEmpty()) t2ByName.put(nm, row);
                }
            }
            Map<String, Row> t3ByName = new LinkedHashMap<>();
            List<Row> t3Rows = new ArrayList<>();
            if (t3Header >= 0) {
                for (int r = t3Header + 1; r <= lastRow; r++) {
                    Row row = sheet.getRow(r);
                    String nm = readString(row, 0, evaluator);
                    t3Rows.add(row);
                    if (!nm.isEmpty()) t3ByName.put(nm, row);
                }
            }

            HeatLoadEnums.Era globalEra = HeatLoadEnums.Era.fromCodeOrLabel(g.getEra());
            if (globalEra == null) globalEra = HeatLoadEnums.Era.Y2015_PLUS;

            int t1End = t2Header > t1Header ? t2Header - 1 : lastRow;
            int slotOffset = 0;
            List<ZoneInput> zones = new ArrayList<>();
            for (int r = t1Header + 1; r <= t1End; r++, slotOffset++) {
                Row row = sheet.getRow(r);
                String name = readString(row, 0, evaluator);
                if (name.isEmpty()) continue;
                if ("明细合计".equals(name) || "校验".equals(name) || name.startsWith("表2")) {
                    break;
                }
                if (zones.size() >= HeatLoadEnums.MAX_ZONES) {
                    break;
                }

                ZoneInput z = new ZoneInput();
                z.setZoneId("z_" + (zones.size() + 1));
                z.setName(name);
                HeatLoadEnums.Era zEra = HeatLoadEnums.Era.fromCodeOrLabel(readString(row, 1, evaluator));
                z.setEraOverride(zEra != null ? zEra.getCode() : null);
                z.setAreaM2(readDouble(row, 2, evaluator));
                Double pVal = readDouble(row, 3, evaluator);
                z.setPersons(pVal != null ? (int) Math.round(pVal) : 0);
                Double flVal = readDouble(row, 4, evaluator);
                z.setFloors(flVal != null ? (int) Math.round(flVal) : null);
                z.setStructHeightM(readDouble(row, 5, evaluator));
                z.setNetHeightM(readDouble(row, 6, evaluator));
                z.setPerimeterM(readDouble(row, 7, evaluator));
                z.setWwr(readDouble(row, 8, evaluator));
                Double ti = readDouble(row, 9, evaluator);
                z.setIndoorTempC(ti != null ? ti : 20.0);
                z.setOrientation(HeatLoadEnums.Orientation.fromCodeOrLabel(readString(row, 10, evaluator)).getCode());

                HeatLoadEnums.Era effectiveEra = zEra != null ? zEra : globalEra;

                // 表2：围护构造与U值
                Row r2 = t2ByName.containsKey(name) ? t2ByName.get(name)
                        : (slotOffset < t2Rows.size() ? t2Rows.get(slotOffset) : null);
                EnvelopeInput env = new EnvelopeInput();
                env.setWall(readEnvelopePart(r2, 1, 5, 9, "wall", effectiveEra, evaluator));
                env.setWin(readEnvelopePart(r2, 2, 6, 10, "win", effectiveEra, evaluator));
                env.setRoof(readEnvelopePart(r2, 3, 7, 11, "roof", effectiveEra, evaluator));
                env.setFloor(readEnvelopePart(r2, 4, 8, 12, "floor", effectiveEra, evaluator));
                z.setEnvelope(env);

                // 表3：渗透与得热
                Row r3 = t3ByName.containsKey(name) ? t3ByName.get(name)
                        : (slotOffset < t3Rows.size() ? t3Rows.get(slotOffset) : null);
                InfiltrationInput infil = new InfiltrationInput();
                GainsInput gains = new GainsInput();
                if (r3 != null) {
                    Double n1 = readDouble(r3, 1, evaluator);
                    Double openN = readDouble(r3, 2, evaluator);
                    Double openT = readDouble(r3, 3, evaluator);
                    Double n2 = readDouble(r3, 4, evaluator);
                    Double sens = readDouble(r3, 10, evaluator);
                    Double light = readDouble(r3, 11, evaluator);
                    infil.setN1(n1 != null ? n1 : 0.30);
                    infil.setOpenPerHour(openN != null ? openN : 2.0);
                    infil.setOpenMinutes(openT != null ? openT : 5.0);
                    infil.setN2(n2 != null ? n2 : 4.0);
                    gains.setSensibleWPerPerson(sens != null ? sens : 70.0);
                    gains.setLightingWPerM2(light != null ? light : 8.0);
                }
                z.setInfil(infil);
                z.setGains(gains);

                Map<String, String> srcMap = new LinkedHashMap<>();
                for (String k : Arrays.asList("areaM2", "persons", "floors", "structHeightM", "netHeightM", "perimeterM", "wwr", "indoorTempC")) {
                    srcMap.put(k, HeatLoadEnums.FieldSource.EXCEL_IMPORT);
                }
                z.setFieldSources(srcMap);
                zones.add(z);
            }

            if (zones.isEmpty()) {
                throw new IllegalArgumentException("未在「热区输入」表1中找到有效热区数据行");
            }
            sc.setZones(zones);
            if (g.getTotalAreaM2() == null) {
                double sumA = 0;
                for (ZoneInput z : zones) {
                    if (z.getAreaM2() != null) sumA += z.getAreaM2();
                }
                g.setTotalAreaM2(Math.round(sumA * 100.0) / 100.0);
            }
            return sc;
        }
    }

    private EnvelopePartInput readEnvelopePart(
            Row r2, int tierCol, int uCol, int kCol,
            String partKey, HeatLoadEnums.Era effectiveEra, FormulaEvaluator evaluator) {
        EnvelopePartInput p = new EnvelopePartInput();
        String defaultTier = registry.getDefaultTier(effectiveEra, partKey);
        Double defaultU = registry.lookupU(partKey, defaultTier);
        if (r2 == null) {
            p.setTier(defaultTier);
            p.setU(defaultU);
            p.setK(1.0);
            return p;
        }
        String tierStr = readString(r2, tierCol, evaluator);
        Double uVal = readDouble(r2, uCol, evaluator);
        Double kVal = readDouble(r2, kCol, evaluator);
        String finalTier = tierStr.isEmpty() ? defaultTier : tierStr;
        p.setTier(finalTier);
        boolean tierOv = defaultTier != null && !defaultTier.equals(finalTier);
        p.setTierOverridden(tierOv);

        Double tierLookupU = registry.lookupU(partKey, finalTier);
        double finalU = uVal != null ? uVal : (tierLookupU != null ? tierLookupU : (defaultU != null ? defaultU : 0.0));
        p.setU(finalU);
        boolean uOv = HeatLoadEnums.CUSTOM_TIER.equals(finalTier)
                || (tierLookupU != null && Math.abs(finalU - tierLookupU) > 1e-4);
        p.setUOverridden(uOv);
        p.setK(kVal != null && kVal > 0 ? kVal : 1.0);
        return p;
    }

    // ==================== 2. 导出 6-Sheet 活公式 Excel (.xlsx) ====================

    public byte[] exportLiveFormulaWorkbook(ScenarioConfig sc, String projectName) throws IOException {
        GlobalParams g = sc.getGlobal() != null ? sc.getGlobal() : new GlobalParams();
        List<ZoneInput> zones = sc.getZones() != null ? sc.getZones() : Collections.emptyList();
        int slots = Math.min(HeatLoadEnums.MAX_ZONES, Math.max(zones.size() + 4, 12));

        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            StyleKit sk = new StyleKit(wb);

            buildGuideSheet(wb, sk, projectName);
            int customCityRow = buildParamSheet(wb, sk, g);
            buildZoneInputSheet(wb, sk, g, zones, slots, customCityRow);
            buildEnvelopeCalcSheet(wb, sk, slots);
            buildInfilCalcSheet(wb, sk, slots);
            buildSummarySheet(wb, sk, slots);

            wb.setForceFormulaRecalculation(true);
            wb.getCreationHelper().createFormulaEvaluator().evaluateAll();

            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ExcelWatermarkHelper.apply(wb, null);
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    private void buildGuideSheet(XSSFWorkbook wb, StyleKit sk, String projectName) {
        XSSFSheet ws = wb.createSheet("使用说明");
        ws.setColumnWidth(0, 120 * 256);
        String[] lines = new String[]{
                "供暖设计热负荷计算器 · Excel 活公式版（GB 50736-2012 规范口径 / 导出项目：" + (projectName != null ? projectName : "") + "）",
                "",
                "一、颜色与操作约定",
                "黄色/金色单元格 = 可输入（带下拉的已加数据验证）；灰色单元格 = 活公式自动计算；深蓝 = 合计/关键结果；绿色 = 校验通过。",
                "在「热区输入」修改任意黄色格后，围护计算、冷风与得热、结果汇总将全自动重算。",
                "",
                "二、增删热区（三表联动）",
                "表1、表2、表3 行行对齐。在表1空白行填入「热区名称」即可启用新热区，清空名称即删除。",
                "",
                "三、核心公式与出处（GB 50736-2012）",
                "ΔT = Ti − Tw；外墙毛面积 = 周长L × 结构层高hs × 层数n；窗面积 = 毛面积 × 窗墙比w；墙净面积 = 毛面积 − 窗面积；屋面/地面面积 = 热区面积 ÷ 层数n。",
                "高度附加 hr：净高 ≤ 4m 为 0；否则 min((净高−4)×附加率, 上限)。散热器/风机盘管 2%/m 上限 15%；地暖(地面辐射) 1%/m 上限 8%（GB 50736-2012 第 5.2.7 条），仅作用于围护结构。",
                "围护失热 q = U × F × ΔT × k × (1 + hr) ÷ 1000 [kW]；冷风负荷 Q_inf = 0.335 × (n1 + α×N×t/60×n2) × (A×净高) × ΔT ÷ 1000 [kW]。",
                "设计热负荷 = 围护传热 + 冷风负荷；热指标 = 设计热负荷 × 1000 ÷ 供暖面积 [W/㎡]。峰值功率 ≠ 采暖季耗热量(GJ)，设备选型取设计热负荷。"
        };
        for (int i = 0; i < lines.length; i++) {
            Row r = ws.createRow(i);
            Cell c = r.createCell(0);
            c.setCellValue(lines[i]);
            if (i == 0) c.setCellStyle(sk.titleBar);
            else if (lines[i].startsWith("一、") || lines[i].startsWith("二、") || lines[i].startsWith("三、")) c.setCellStyle(sk.sectionBar);
            else c.setCellStyle(sk.plainText);
        }
    }

    /**
     * @return 城市列表末尾行号（1-based Excel 行号，若为自定义城市会追加到末尾）
     */
    private int buildParamSheet(XSSFWorkbook wb, StyleKit sk, GlobalParams g) {
        XSSFSheet ws = wb.createSheet("参数表");
        ws.setColumnWidth(0, 22 * 256);
        ws.setColumnWidth(1, 14 * 256);
        ws.setColumnWidth(2, 28 * 256);
        ws.setColumnWidth(3, 10 * 256);
        ws.setColumnWidth(4, 20 * 256);
        ws.setColumnWidth(5, 10 * 256);
        ws.setColumnWidth(6, 3 * 256);
        for (int c = 7; c <= 11; c++) ws.setColumnWidth(c, 20 * 256);

        Row r0 = ws.createRow(0);
        setStyled(r0, 0, "参数表（版本：" + registry.getVersion() + "）", sk.titleBar);

        Row r2 = ws.createRow(2);
        setStyled(r2, 0, "【表A】城市供暖室外计算温度 ℃", sk.sectionBar);
        setStyled(r2, 3, "【表B】围护构造 U 值 W/(㎡·K)", sk.sectionBar);
        setStyled(r2, 7, "【表C】年代/节能档 默认构造", sk.sectionBar);

        Row r3 = ws.createRow(3);
        String[] hA = {"城市", "室外计算温度 ℃", "出处", "部位", "构造档", "U 值", "", "年代档", "外墙", "外窗", "屋面", "地面"};
        for (int c = 0; c < hA.length; c++) {
            if (!hA[c].isEmpty()) setStyled(r3, c, hA[c], sk.tableHead);
        }

        List<HeatLoadParamRegistry.CityParam> cities = new ArrayList<>(registry.getCities());
        boolean hasCustom = g.isCustomCity() || HeatLoadEnums.CUSTOM_CITY_KEY.equalsIgnoreCase(g.getCityKey());
        if (hasCustom) {
            HeatLoadParamRegistry.CityParam custom = new HeatLoadParamRegistry.CityParam();
            custom.setKey(HeatLoadEnums.CUSTOM_CITY_KEY);
            custom.setName(g.getCityName() != null && !g.getCityName().trim().isEmpty() ? g.getCityName().trim() : "自定义城市");
            custom.setOutdoorTempC(g.getOutdoorTempC() != null ? g.getOutdoorTempC() : -15.0);
            custom.setSource(g.getOutdoorTempSource() != null && !g.getOutdoorTempSource().trim().isEmpty() ? g.getOutdoorTempSource() : "自定义");
            cities.add(custom);
        }

        // 构造表B平铺行（外墙5 + 外窗6 + 屋面3 + 地面2 = 16行，行5..20）
        List<Object[]> tableB = new ArrayList<>();
        for (HeatLoadParamRegistry.TierUParam t : registry.getTiersForPart("wall")) tableB.add(new Object[]{"外墙", t.getTier(), t.getU()});
        for (HeatLoadParamRegistry.TierUParam t : registry.getTiersForPart("win")) tableB.add(new Object[]{"外窗", t.getTier(), t.getU()});
        for (HeatLoadParamRegistry.TierUParam t : registry.getTiersForPart("roof")) tableB.add(new Object[]{"屋面", t.getTier(), t.getU()});
        for (HeatLoadParamRegistry.TierUParam t : registry.getTiersForPart("floor")) tableB.add(new Object[]{"地面", t.getTier(), t.getU()});

        List<HeatLoadEnums.Era> eras = Arrays.asList(HeatLoadEnums.Era.values());

        int maxRows = Math.max(cities.size(), Math.max(tableB.size(), eras.size()));
        for (int i = 0; i < maxRows; i++) {
            Row row = ws.createRow(4 + i);
            if (i < cities.size()) {
                HeatLoadParamRegistry.CityParam cp = cities.get(i);
                setStyled(row, 0, cp.getName(), sk.plainCell);
                setNum(row, 1, cp.getOutdoorTempC(), sk.num1);
                setStyled(row, 2, cp.getSource(), sk.plainCell);
            }
            if (i < tableB.size()) {
                Object[] b = tableB.get(i);
                setStyled(row, 3, (String) b[0], sk.plainCell);
                setStyled(row, 4, (String) b[1], sk.plainCell);
                setNum(row, 5, (Double) b[2], sk.num2);
            }
            if (i < eras.size()) {
                HeatLoadEnums.Era era = eras.get(i);
                setStyled(row, 7, era.getLabel(), sk.plainCell);
                setStyled(row, 8, registry.getDefaultTier(era, "wall"), sk.plainCell);
                setStyled(row, 9, registry.getDefaultTier(era, "win"), sk.plainCell);
                setStyled(row, 10, registry.getDefaultTier(era, "roof"), sk.plainCell);
                setStyled(row, 11, registry.getDefaultTier(era, "floor"), sk.plainCell);
            }
        }

        // 表D：太阳辐射得热强度（固定在第22行起始，即 0-based index 21）
        int dStart = Math.max(4 + maxRows + 1, 21);
        Row rdTitle = ws.createRow(dStart);
        setStyled(rdTitle, 0, "【表D】太阳辐射得热强度 W/㎡（已含 SHGC0.62×遮挡0.85）", sk.sectionBar);
        Row rdHead = ws.createRow(dStart + 1);
        setStyled(rdHead, 0, "朝向", sk.tableHead);
        setStyled(rdHead, 1, "晴天", sk.tableHead);
        setStyled(rdHead, 2, "多云", sk.tableHead);
        setStyled(rdHead, 3, "阴天", sk.tableHead);

        HeatLoadEnums.Orientation[] oris = HeatLoadEnums.Orientation.values();
        for (int i = 0; i < oris.length; i++) {
            Row r = ws.createRow(dStart + 2 + i);
            setStyled(r, 0, oris[i].getLabel(), sk.plainCell);
            setNum(r, 1, registry.lookupSolarWm2(oris[i], HeatLoadEnums.SolarLevel.SUNNY), sk.intCell);
            setNum(r, 2, registry.lookupSolarWm2(oris[i], HeatLoadEnums.SolarLevel.CLOUDY), sk.intCell);
            setNum(r, 3, registry.lookupSolarWm2(oris[i], HeatLoadEnums.SolarLevel.OVERCAST), sk.intCell);
        }

        int eStart = dStart + 2 + oris.length + 1;
        Row reTitle = ws.createRow(eStart);
        setStyled(reTitle, 0, "【表E】换气次数与得热取值参考", sk.sectionBar);
        List<String> notes = registry.getLibrary().getReferenceNotes();
        for (int i = 0; i < notes.size(); i++) {
            Row r = ws.createRow(eStart + 1 + i);
            setStyled(r, 0, notes.get(i), sk.plainText);
        }

        return 4 + cities.size(); // 1-based Excel last city row (5..lastCityRow)
    }

    private void buildZoneInputSheet(
            XSSFWorkbook wb, StyleKit sk, GlobalParams g,
            List<ZoneInput> zones, int slots, int lastCityRowExcel) {
        XSSFSheet ws = wb.createSheet("热区输入");
        ws.createFreezePane(1, 7);
        int[] widths = {18, 18, 12, 10, 8, 11, 10, 11, 10, 11, 11, 11, 10, 10, 10, 12};
        for (int c = 0; c < widths.length; c++) ws.setColumnWidth(c, widths[c] * 256);

        // 计算参数表表D在 Excel 中的 1-based 行号
        int tableBRows = 16; // 5+6+3+2
        int maxParamRows = Math.max(lastCityRowExcel - 4, tableBRows);
        int dStart0 = Math.max(4 + maxParamRows + 1, 21);
        int dHeadRow = dStart0 + 2; // 1-based
        int dDataStart = dHeadRow + 1;
        int dDataEnd = dDataStart + 6;

        Row r0 = ws.createRow(0);
        setStyled(r0, 0, "热区输入 · 顶部横排参数 + 三张对齐的热区表（金=可填/下拉，灰=公式自动）", sk.titleBar);
        Row r1 = ws.createRow(1);
        setStyled(r1, 0, "表1填「热区名称」即启用该行（表2/表3同行联动），清空即删除；预留 " + slots + " 行。", sk.plainText);

        Row r2 = ws.createRow(2);
        String[] gHeaders = {"城市", "室外计算温度℃", "建筑类型", "总供暖面积㎡", "总人数", "开窗系数α", "计入得热", "建成年代(全局)", "供暖末端", "白天太阳档"};
        for (int c = 0; c < gHeaders.length; c++) setStyled(r2, c, gHeaders[c], sk.tableHead);

        Row r3 = ws.createRow(3); // Excel row 4
        String cityLabel = g.getCityName() != null ? g.getCityName() : "巴彦淖尔(临河)";
        setStyled(r3, 0, cityLabel, sk.globalInput);
        setFormula(r3, 1, "INDEX(参数表!$B$5:$B$" + lastCityRowExcel + ",MATCH($A$4,参数表!$A$5:$A$" + lastCityRowExcel + ",0))", sk.formula1);
        setStyled(r3, 2, g.getBuildingType() != null ? g.getBuildingType() : "公建", sk.globalInput);
        setNum(r3, 3, g.getTotalAreaM2() != null ? g.getTotalAreaM2() : 0.0, sk.globalInputInt);
        setNum(r3, 4, g.getTotalPersons() != null ? g.getTotalPersons() : 0, sk.globalInputInt);
        setNum(r3, 5, g.getAlpha() != null ? g.getAlpha() : 0.30, sk.globalInput2);
        setStyled(r3, 6, g.isIncludeGains() ? "是" : "否", sk.globalInput);
        HeatLoadEnums.Era gEra = HeatLoadEnums.Era.fromCodeOrLabel(g.getEra());
        setStyled(r3, 7, (gEra != null ? gEra : HeatLoadEnums.Era.Y2015_PLUS).getLabel(), sk.globalInput);
        setStyled(r3, 8, HeatLoadEnums.Terminal.fromCodeOrLabel(g.getTerminal()).getLabel(), sk.globalInput);
        setStyled(r3, 9, HeatLoadEnums.SolarLevel.fromCodeOrLabel(g.getSolarLevel()).getLabel(), sk.globalInput);

        // 表1（标题第6行 idx=5，表头第7行 idx=6，数据第8..(7+slots)行）
        int t1StartExcel = 8;
        int t1EndExcel = t1StartExcel + slots - 1;
        Row r5 = ws.createRow(5);
        setStyled(r5, 0, "表1 · 热区基本参数（一行一热区；面积/人数直接填）", sk.sectionBar);
        Row r6 = ws.createRow(6);
        String[] t1H = {"热区名称", "年代(覆盖)", "面积㎡", "人数", "层数", "结构层高m", "净高m", "外墙周长m", "窗墙比", "室内温度℃", "主导朝向"};
        for (int c = 0; c < t1H.length; c++) setStyled(r6, c, t1H[c], sk.tableHead);

        for (int i = 0; i < slots; i++) {
            Row r = ws.createRow(7 + i);
            ZoneInput z = i < zones.size() ? zones.get(i) : null;
            setStyled(r, 0, z != null && z.getName() != null ? z.getName() : "", sk.inputCell);
            HeatLoadEnums.Era ze = z != null ? HeatLoadEnums.Era.fromCodeOrLabel(z.getEraOverride()) : null;
            setStyled(r, 1, ze != null ? ze.getLabel() : "", sk.inputCell);
            if (z != null && z.getAreaM2() != null) setNum(r, 2, z.getAreaM2(), sk.inputInt); else setStyled(r, 2, "", sk.inputInt);
            if (z != null && z.getPersons() != null) setNum(r, 3, z.getPersons(), sk.inputInt); else setStyled(r, 3, "", sk.inputInt);
            if (z != null && z.getFloors() != null) setNum(r, 4, z.getFloors(), sk.inputInt); else setStyled(r, 4, "", sk.inputInt);
            if (z != null && z.getStructHeightM() != null) setNum(r, 5, z.getStructHeightM(), sk.input1); else setStyled(r, 5, "", sk.input1);
            if (z != null && z.getNetHeightM() != null) setNum(r, 6, z.getNetHeightM(), sk.input1); else setStyled(r, 6, "", sk.input1);
            if (z != null && z.getPerimeterM() != null) setNum(r, 7, z.getPerimeterM(), sk.input1); else setStyled(r, 7, "", sk.input1);
            if (z != null && z.getWwr() != null) setNum(r, 8, z.getWwr(), sk.input3); else setStyled(r, 8, "", sk.input3);
            if (z != null && z.getIndoorTempC() != null) setNum(r, 9, z.getIndoorTempC(), sk.input1); else setStyled(r, 9, "", sk.input1);
            setStyled(r, 10, z != null ? HeatLoadEnums.Orientation.fromCodeOrLabel(z.getOrientation()).getLabel() : "", sk.inputCell);
        }

        int sumRow0 = 7 + slots;
        int sumRowExcel = sumRow0 + 1;
        Row rSum = ws.createRow(sumRow0);
        setStyled(rSum, 0, "明细合计", sk.titleBar);
        setFormula(rSum, 2, "SUM(C" + t1StartExcel + ":C" + t1EndExcel + ")", sk.totalInt);
        setFormula(rSum, 3, "SUM(D" + t1StartExcel + ":D" + t1EndExcel + ")", sk.totalInt);

        int chkRow0 = sumRow0 + 1;
        Row rChk = ws.createRow(chkRow0);
        setStyled(rChk, 0, "校验", sk.okCell);
        setFormula(rChk, 2, "IF(ABS(C" + sumRowExcel + "-$D$4)<0.01,\"✓面积对齐\",\"✗面积差\"&TEXT(C" + sumRowExcel + "-$D$4,\"0\"))", sk.okCell);
        setFormula(rChk, 3, "IF(ABS(D" + sumRowExcel + "-$E$4)<0.01,\"✓人数对齐\",\"✗人数差\"&TEXT(D" + sumRowExcel + "-$E$4,\"0\"))", sk.okCell);

        // 表2：围护构造与 U 值
        int t2Title0 = chkRow0 + 2;
        int t2Head0 = t2Title0 + 1;
        int t2Start0 = t2Head0 + 1;
        int t2StartExcel = t2Start0 + 1;
        Row rt2Title = ws.createRow(t2Title0);
        setStyled(rt2Title, 0, "表2 · 围护构造与 U 值（构造档由年代活公式带出，若单热区手动覆盖则直接写入覆盖值）", sk.sectionBar);
        Row rt2Head = ws.createRow(t2Head0);
        String[] t2H = {"热区名称", "外墙构造", "外窗构造", "屋面构造", "地面构造", "外墙U", "外窗U", "屋面U", "地面U", "外墙k", "外窗k", "屋面k", "地面k"};
        for (int c = 0; c < t2H.length; c++) setStyled(rt2Head, c, t2H[c], sk.tableHead);

        for (int i = 0; i < slots; i++) {
            int r1Ex = t1StartExcel + i;
            int r2Ex = t2StartExcel + i;
            Row r = ws.createRow(t2Start0 + i);
            ZoneInput z = i < zones.size() ? zones.get(i) : null;
            EnvelopeInput env = z != null && z.getEnvelope() != null ? z.getEnvelope() : null;

            setFormula(r, 0, "IF(A" + r1Ex + "=\"\",\"\",A" + r1Ex + ")", sk.formulaText);

            // 构造档（若被手动覆盖则写静态值，否则写活公式联动年代）
            writeTierCell(r, 1, env != null ? env.getWall() : null, "IF($A" + r2Ex + "=\"\",\"\",INDEX(参数表!$I$5:$I$9,MATCH(IF(B" + r1Ex + "=\"\",$H$4,B" + r1Ex + "),参数表!$H$5:$H$9,0)))", sk);
            writeTierCell(r, 2, env != null ? env.getWin() : null, "IF($A" + r2Ex + "=\"\",\"\",INDEX(参数表!$J$5:$J$9,MATCH(IF(B" + r1Ex + "=\"\",$H$4,B" + r1Ex + "),参数表!$H$5:$H$9,0)))", sk);
            writeTierCell(r, 3, env != null ? env.getRoof() : null, "IF($A" + r2Ex + "=\"\",\"\",INDEX(参数表!$K$5:$K$9,MATCH(IF(B" + r1Ex + "=\"\",$H$4,B" + r1Ex + "),参数表!$H$5:$H$9,0)))", sk);
            writeTierCell(r, 4, env != null ? env.getFloor() : null, "IF($A" + r2Ex + "=\"\",\"\",INDEX(参数表!$L$5:$L$9,MATCH(IF(B" + r1Ex + "=\"\",$H$4,B" + r1Ex + "),参数表!$H$5:$H$9,0)))", sk);

            // U 值（若手动覆盖或自定义则写数值，否则活公式查表B）
            writeUCell(r, 5, env != null ? env.getWall() : null, "IF($A" + r2Ex + "=\"\",\"\",IF(B" + r2Ex + "=\"自定义\",0,INDEX(参数表!$F$5:$F$9,MATCH(B" + r2Ex + ",参数表!$E$5:$E$9,0))))", sk);
            writeUCell(r, 6, env != null ? env.getWin() : null, "IF($A" + r2Ex + "=\"\",\"\",IF(C" + r2Ex + "=\"自定义\",0,INDEX(参数表!$F$10:$F$15,MATCH(C" + r2Ex + ",参数表!$E$10:$E$15,0))))", sk);
            writeUCell(r, 7, env != null ? env.getRoof() : null, "IF($A" + r2Ex + "=\"\",\"\",IF(D" + r2Ex + "=\"自定义\",0,INDEX(参数表!$F$16:$F$18,MATCH(D" + r2Ex + ",参数表!$E$16:$E$18,0))))", sk);
            writeUCell(r, 8, env != null ? env.getFloor() : null, "IF($A" + r2Ex + "=\"\",\"\",IF(E" + r2Ex + "=\"自定义\",0,INDEX(参数表!$F$19:$F$20,MATCH(E" + r2Ex + ",参数表!$E$19:$E$20,0))))", sk);

            setNum(r, 9, env != null && env.getWall() != null && env.getWall().getK() != null ? env.getWall().getK() : 1.0, sk.input2);
            setNum(r, 10, env != null && env.getWin() != null && env.getWin().getK() != null ? env.getWin().getK() : 1.0, sk.input2);
            setNum(r, 11, env != null && env.getRoof() != null && env.getRoof().getK() != null ? env.getRoof().getK() : 1.0, sk.input2);
            setNum(r, 12, env != null && env.getFloor() != null && env.getFloor().getK() != null ? env.getFloor().getK() : 1.0, sk.input2);
        }

        // 表3：渗透与得热
        int t3Title0 = t2Start0 + slots + 1;
        int t3Head0 = t3Title0 + 1;
        int t3Start0 = t3Head0 + 1;
        int t3StartExcel = t3Start0 + 1;
        int envEndExcel = 3 + slots * 4;
        Row rt3Title = ws.createRow(t3Title0);
        setStyled(rt3Title, 0, "表3 · 渗透与得热（人数来自表1；冷风与得热活公式自动计算）", sk.sectionBar);
        Row rt3Head = ws.createRow(t3Head0);
        String[] t3H = {"热区名称", "缝隙n1", "开窗N", "时长t", "换气n2", "折算n3", "综合换气n", "体积m³", "冷风kW", "人数", "人均显热", "照明密度", "人员kW", "照明kW", "太阳kW", "白天净负荷"};
        for (int c = 0; c < t3H.length; c++) setStyled(rt3Head, c, t3H[c], sk.tableHead);

        for (int i = 0; i < slots; i++) {
            int r1Ex = t1StartExcel + i;
            int r3Ex = t3StartExcel + i;
            Row r = ws.createRow(t3Start0 + i);
            ZoneInput z = i < zones.size() ? zones.get(i) : null;
            InfiltrationInput inf = z != null && z.getInfil() != null ? z.getInfil() : null;
            GainsInput gn = z != null && z.getGains() != null ? z.getGains() : null;

            setFormula(r, 0, "IF(A" + r1Ex + "=\"\",\"\",A" + r1Ex + ")", sk.formulaText);
            if (z != null && inf != null && inf.getN1() != null) setNum(r, 1, inf.getN1(), sk.input2); else setStyled(r, 1, "", sk.input2);
            if (z != null && inf != null && inf.getOpenPerHour() != null) setNum(r, 2, inf.getOpenPerHour(), sk.inputInt); else setStyled(r, 2, "", sk.inputInt);
            if (z != null && inf != null && inf.getOpenMinutes() != null) setNum(r, 3, inf.getOpenMinutes(), sk.inputInt); else setStyled(r, 3, "", sk.inputInt);
            if (z != null && inf != null && inf.getN2() != null) setNum(r, 4, inf.getN2(), sk.inputInt); else setStyled(r, 4, "", sk.inputInt);

            setFormula(r, 5, "IF($A" + r3Ex + "=\"\",0,C" + r3Ex + "*D" + r3Ex + "/60*E" + r3Ex + ")", sk.formula3);
            setFormula(r, 6, "IF($A" + r3Ex + "=\"\",0,B" + r3Ex + "+$F$4*F" + r3Ex + ")", sk.formula3);
            setFormula(r, 7, "IF($A" + r3Ex + "=\"\",0,C" + r1Ex + "*G" + r1Ex + ")", sk.formulaInt);
            setFormula(r, 8, "IF($A" + r3Ex + "=\"\",0,0.335*G" + r3Ex + "*H" + r3Ex + "*(J" + r1Ex + "-$B$4)/1000)", sk.formula1);
            setFormula(r, 9, "IF($A" + r3Ex + "=\"\",0,D" + r1Ex + ")", sk.formulaInt);

            if (z != null && gn != null && gn.getSensibleWPerPerson() != null) setNum(r, 10, gn.getSensibleWPerPerson(), sk.inputInt); else setStyled(r, 10, "", sk.inputInt);
            if (z != null && gn != null && gn.getLightingWPerM2() != null) setNum(r, 11, gn.getLightingWPerM2(), sk.input1); else setStyled(r, 11, "", sk.input1);

            setFormula(r, 12, "IF($A" + r3Ex + "=\"\",0,IF($G$4=\"是\",J" + r3Ex + "*K" + r3Ex + "/1000,0))", sk.formula1);
            setFormula(r, 13, "IF($A" + r3Ex + "=\"\",0,IF($G$4=\"是\",C" + r1Ex + "*L" + r3Ex + "/1000,0))", sk.formula1);
            setFormula(r, 14, "IF($A" + r3Ex + "=\"\",0,IF($G$4=\"是\",H" + r1Ex + "*F" + r1Ex + "*E" + r1Ex + "*I" + r1Ex
                    + "*INDEX(参数表!$B$" + dDataStart + ":$D$" + dDataEnd + ",MATCH(K" + r1Ex + ",参数表!$A$" + dDataStart + ":$A$" + dDataEnd
                    + ",0),MATCH($J$4,参数表!$B$" + dHeadRow + ":$D$" + dHeadRow + ",0))/1000,0))", sk.formula1);
            setFormula(r, 15, "IF($A" + r3Ex + "=\"\",\"\",IF($G$4=\"是\",(SUMIF(围护计算!$A$4:$A$" + envEndExcel
                    + ",$A" + r3Ex + ",围护计算!$I$4:$I$" + envEndExcel + ")+I" + r3Ex + ")-(M" + r3Ex + "+N" + r3Ex + "+O" + r3Ex + "),\"\"))", sk.formula1);
        }

        // 数据验证下拉列表
        XSSFDataValidationHelper dv = new XSSFDataValidationHelper(ws);
        addFormulaListDv(ws, dv, "=参数表!$A$5:$A$" + lastCityRowExcel, 3, 3, 0, 0);
        addExplicitListDv(ws, dv, new String[]{"公建", "政府", "学校", "酒店", "医院"}, 3, 3, 2, 2);
        addExplicitListDv(ws, dv, new String[]{"否", "是"}, 3, 3, 6, 6);
        addFormulaListDv(ws, dv, "=参数表!$H$5:$H$9", 3, 3, 7, 7);
        addFormulaListDv(ws, dv, "=参数表!$H$5:$H$9", 7, 7 + slots - 1, 1, 1);
        addExplicitListDv(ws, dv, new String[]{"散热器", "地暖(地面辐射)", "风机盘管"}, 3, 3, 8, 8);
        addExplicitListDv(ws, dv, new String[]{"晴天", "多云", "阴天"}, 3, 3, 9, 9);
        addExplicitListDv(ws, dv, new String[]{"南", "东南", "西南", "东", "西", "北", "全向"}, 7, 7 + slots - 1, 10, 10);
        addExplicitListDv(ws, dv, new String[]{"370砖墙(无保温)", "490砖墙(无保温)", "节能50%构造", "370砖墙+50mm保温", "节能65%构造", "自定义"}, t2Start0, t2Start0 + slots - 1, 1, 1);
        addExplicitListDv(ws, dv, new String[]{"单玻木窗", "双玻塑窗", "双玻中空塑钢", "断桥铝双玻", "Low-E中空", "三玻两腔", "自定义"}, t2Start0, t2Start0 + slots - 1, 2, 2);
        addExplicitListDv(ws, dv, new String[]{"屋面无保温", "屋面有保温", "屋面节能改造", "自定义"}, t2Start0, t2Start0 + slots - 1, 3, 3);
        addExplicitListDv(ws, dv, new String[]{"地面无保温", "地面有保温", "自定义"}, t2Start0, t2Start0 + slots - 1, 4, 4);
    }

    private void buildEnvelopeCalcSheet(XSSFWorkbook wb, StyleKit sk, int slots) {
        XSSFSheet ws = wb.createSheet("围护计算");
        ws.createFreezePane(0, 3);
        int[] widths = {16, 10, 18, 9, 11, 9, 9, 11, 12};
        for (int c = 0; c < widths.length; c++) ws.setColumnWidth(c, widths[c] * 256);

        Row r0 = ws.createRow(0);
        setStyled(r0, 0, "围护结构逐面失热（Q = U × F × ΔT × k × (1 + hr) ÷ 1000）—— 每热区4面，引用表2", sk.titleBar);
        Row r1 = ws.createRow(1);
        setStyled(r1, 0, "外墙用结构层高×层数×周长，屋面/地面=该热区面积÷层数；高度附加按末端取值、只加围护。", sk.plainText);
        Row r2 = ws.createRow(2);
        String[] h = {"热区", "部位", "构造档", "U值", "面积㎡", "ΔT", "修正k", "高度附加", "失热kW"};
        for (int c = 0; c < h.length; c++) setStyled(r2, c, h[c], sk.tableHead);

        int t1StartExcel = 8;
        int t2StartExcel = 7 + slots + 5; // sumRow0(7+slots), chkRow0(+1), empty(+2), t2Title(+3), t2Head(+4), t2Start0(+5) -> 1-based = 7+slots+6? Let's match exact!
        // Verify exact 1-based row of t2Start0 in buildZoneInputSheet:
        // sumRow0 = 7 + slots
        // chkRow0 = 8 + slots
        // t2Title0 = 10 + slots
        // t2Head0 = 11 + slots
        // t2Start0 = 12 + slots -> 1-based Excel row = 13 + slots
        t2StartExcel = 13 + slots;

        String[] partNames = {"外墙", "外窗", "屋面", "地面"};
        String[] tierCols = {"B", "C", "D", "E"};
        String[] uCols = {"F", "G", "H", "I"};
        String[] kCols = {"J", "K", "L", "M"};

        int curRow0 = 3;
        for (int i = 0; i < slots; i++) {
            int r1Ex = t1StartExcel + i;
            int r2Ex = t2StartExcel + i;
            String hrFormula = "IF(热区输入!G" + r1Ex + ">4,MIN((热区输入!G" + r1Ex
                    + "-4)*IF(OR(热区输入!$I$4=\"散热器\",热区输入!$I$4=\"风机盘管\"),0.02,0.01),"
                    + "IF(OR(热区输入!$I$4=\"散热器\",热区输入!$I$4=\"风机盘管\"),0.15,0.08)),0)";

            for (int p = 0; p < 4; p++) {
                int exRow = curRow0 + 1;
                Row r = ws.createRow(curRow0++);
                setFormula(r, 0, "IF(热区输入!A" + r1Ex + "=\"\",\"\",热区输入!A" + r1Ex + ")", sk.formulaText);
                setStyled(r, 1, partNames[p], sk.plainCell);
                setFormula(r, 2, "IF($A" + exRow + "=\"\",\"\",热区输入!" + tierCols[p] + r2Ex + ")", sk.formulaText);
                setFormula(r, 3, "IF($A" + exRow + "=\"\",0,热区输入!" + uCols[p] + r2Ex + ")", sk.formula2);

                String areaFormula;
                if (p == 0) {
                    areaFormula = "IF($A" + exRow + "=\"\",0,热区输入!H" + r1Ex + "*热区输入!F" + r1Ex + "*热区输入!E" + r1Ex + "*(1-热区输入!I" + r1Ex + "))";
                } else if (p == 1) {
                    areaFormula = "IF($A" + exRow + "=\"\",0,热区输入!H" + r1Ex + "*热区输入!F" + r1Ex + "*热区输入!E" + r1Ex + "*热区输入!I" + r1Ex + ")";
                } else {
                    areaFormula = "IF($A" + exRow + "=\"\",0,热区输入!C" + r1Ex + "/IF(热区输入!E" + r1Ex + "=0,1,热区输入!E" + r1Ex + "))";
                }
                setFormula(r, 4, areaFormula, sk.formulaInt);
                setFormula(r, 5, "IF($A" + exRow + "=\"\",0,热区输入!J" + r1Ex + "-热区输入!$B$4)", sk.formula1);
                setFormula(r, 6, "IF($A" + exRow + "=\"\",0,热区输入!" + kCols[p] + r2Ex + ")", sk.formula2);
                setFormula(r, 7, "IF($A" + exRow + "=\"\",0," + hrFormula + ")", sk.formulaPct);
                setFormula(r, 8, "IF($A" + exRow + "=\"\",0,D" + exRow + "*E" + exRow + "*F" + exRow + "*G" + exRow + "*(1+H" + exRow + ")/1000)", sk.formula1);
            }
        }
    }

    private void buildInfilCalcSheet(XSSFWorkbook wb, StyleKit sk, int slots) {
        XSSFSheet ws = wb.createSheet("冷风与得热");
        ws.createFreezePane(0, 3);
        int[] widths = {16, 11, 11, 12, 11, 11, 11, 11, 14};
        for (int c = 0; c < widths.length; c++) ws.setColumnWidth(c, widths[c] * 256);

        Row r0 = ws.createRow(0);
        setStyled(r0, 0, "冷风渗透与室内得热（逐热区，引用表3）", sk.titleBar);
        Row r1 = ws.createRow(1);
        setStyled(r1, 0, "n = n1 + α×n3；冷风 = 0.335×n×V×ΔT÷1000；得热仅「计入得热=是」时扣减。", sk.plainText);
        Row r2 = ws.createRow(2);
        String[] h = {"热区", "折算n3", "综合换气n", "体积m³", "冷风kW", "人员kW", "照明kW", "太阳kW", "白天净负荷kW"};
        for (int c = 0; c < h.length; c++) setStyled(r2, c, h[c], sk.tableHead);

        // t3Start0 = t2Start0 + slots + 3 = (12 + slots) + slots + 3 = 15 + 2*slots -> 1-based = 16 + 2*slots
        int t3StartExcel = 16 + 2 * slots;
        for (int i = 0; i < slots; i++) {
            int exRow = 4 + i;
            int r3Ex = t3StartExcel + i;
            Row r = ws.createRow(3 + i);
            setFormula(r, 0, "IF(热区输入!A" + r3Ex + "=\"\",\"\",热区输入!A" + r3Ex + ")", sk.formulaText);
            setFormula(r, 1, "IF($A" + exRow + "=\"\",0,热区输入!F" + r3Ex + ")", sk.formula3);
            setFormula(r, 2, "IF($A" + exRow + "=\"\",0,热区输入!G" + r3Ex + ")", sk.formula3);
            setFormula(r, 3, "IF($A" + exRow + "=\"\",0,热区输入!H" + r3Ex + ")", sk.formulaInt);
            setFormula(r, 4, "IF($A" + exRow + "=\"\",0,热区输入!I" + r3Ex + ")", sk.formula1);
            setFormula(r, 5, "IF($A" + exRow + "=\"\",0,热区输入!M" + r3Ex + ")", sk.formula1);
            setFormula(r, 6, "IF($A" + exRow + "=\"\",0,热区输入!N" + r3Ex + ")", sk.formula1);
            setFormula(r, 7, "IF($A" + exRow + "=\"\",0,热区输入!O" + r3Ex + ")", sk.formula1);
            setFormula(r, 8, "IF($A" + exRow + "=\"\",\"\",热区输入!P" + r3Ex + ")", sk.formula1);
        }
    }

    private void buildSummarySheet(XSSFWorkbook wb, StyleKit sk, int slots) {
        XSSFSheet ws = wb.createSheet("结果汇总");
        int[] widths = {20, 14, 14, 15, 13, 13, 11, 14};
        for (int c = 0; c < widths.length; c++) ws.setColumnWidth(c, widths[c] * 256);

        int t1StartExcel = 8;
        int t1EndExcel = t1StartExcel + slots - 1;
        int sumRowInputExcel = 8 + slots;
        int envEndExcel = 3 + slots * 4;

        Row r0 = ws.createRow(0);
        setStyled(r0, 0, "计算结果汇总（设计工况毛热负荷）", sk.titleBar);

        Row r1 = ws.createRow(1);
        setFormula(r1, 0,
                "IF(AND(ABS(热区输入!$C$" + sumRowInputExcel + "-热区输入!$D$4)<0.01,OR(热区输入!$G$4<>\"是\",ABS(热区输入!$D$" + sumRowInputExcel + "-热区输入!$E$4)<0.01)),"
                        + "\"✓ 校验通过，可正常出具结果\","
                        + "\"✗ 面积或人数与顶部总控未对齐：面积差 \"&TEXT(热区输入!$C$" + sumRowInputExcel + "-热区输入!$D$4,\"0\")&\" ㎡、人数差 \"&TEXT(热区输入!$D$" + sumRowInputExcel + "-热区输入!$E$4,\"0\")&\" 人\")",
                sk.okCell);

        Row r2 = ws.createRow(2);
        String[] h = {"热区", "围护kW", "冷风kW", "设计热负荷kW", "热指标W/㎡", "供暖面积㎡", "人数", "白天净负荷kW"};
        for (int c = 0; c < h.length; c++) setStyled(r2, c, h[c], sk.tableHead);

        for (int i = 0; i < slots; i++) {
            int exRow = 4 + i;
            int r1Ex = t1StartExcel + i;
            Row r = ws.createRow(3 + i);
            setFormula(r, 0, "IF(热区输入!A" + r1Ex + "=\"\",\"\",热区输入!A" + r1Ex + ")", sk.formulaText);
            setFormula(r, 1, "IF($A" + exRow + "=\"\",0,SUMIF(围护计算!$A$4:$A$" + envEndExcel + ",$A" + exRow + ",围护计算!$I$4:$I$" + envEndExcel + "))", sk.formula1);
            setFormula(r, 2, "IF($A" + exRow + "=\"\",0,冷风与得热!E" + exRow + ")", sk.formula1);
            setFormula(r, 3, "IF($A" + exRow + "=\"\",0,B" + exRow + "+C" + exRow + ")", sk.formula1);
            setFormula(r, 4, "IF(OR($A" + exRow + "=\"\",F" + exRow + "=0),\"\",D" + exRow + "*1000/F" + exRow + ")", sk.formula1);
            setFormula(r, 5, "IF($A" + exRow + "=\"\",0,热区输入!C" + r1Ex + ")", sk.formulaInt);
            setFormula(r, 6, "IF($A" + exRow + "=\"\",0,热区输入!D" + r1Ex + ")", sk.formulaInt);
            setFormula(r, 7, "IF($A" + exRow + "=\"\",\"\",冷风与得热!I" + exRow + ")", sk.formula1);
        }

        int totRow0 = 3 + slots;
        int totRowEx = totRow0 + 1;
        int lastDataEx = totRowEx - 1;
        Row rTot = ws.createRow(totRow0);
        setStyled(rTot, 0, "合计", sk.titleBar);
        setFormula(rTot, 1, "SUM(B4:B" + lastDataEx + ")", sk.total1);
        setFormula(rTot, 2, "SUM(C4:C" + lastDataEx + ")", sk.total1);
        setFormula(rTot, 3, "SUM(D4:D" + lastDataEx + ")", sk.total1);
        setFormula(rTot, 4, "IF(OR(F" + totRowEx + "=\"\",F" + totRowEx + "=0),\"\",D" + totRowEx + "*1000/F" + totRowEx + ")", sk.total1);
        setFormula(rTot, 5, "SUM(F4:F" + lastDataEx + ")", sk.totalInt);
        setFormula(rTot, 6, "SUM(G4:G" + lastDataEx + ")", sk.totalInt);
        setStyled(rTot, 7, "各自时刻", sk.titleBar);

        int kpiStart0 = totRow0 + 2;
        Row rKpiH = ws.createRow(kpiStart0);
        setStyled(rKpiH, 0, "关键指标", sk.sectionBar);

        String[][] kpis = {
                {"设计热负荷合计 kW", "D" + totRowEx, "1"},
                {"综合热指标 W/㎡", "E" + totRowEx, "1"},
                {"供暖面积合计 ㎡", "F" + totRowEx, "0"},
                {"围护传热合计 kW", "B" + totRowEx, "1"},
                {"冷风负荷合计 kW", "C" + totRowEx, "1"},
                {"总人数", "G" + totRowEx, "0"},
                {"室外计算温度 ℃", "热区输入!$B$4", "1"},
                {"建筑类型", "热区输入!$C$4", "text"},
                {"供暖末端", "热区输入!$I$4", "text"},
                {"加权平均室温 ℃", "IF(OR(F" + totRowEx + "=\"\",F" + totRowEx + "=0),\"\",SUMPRODUCT(F4:F" + lastDataEx + ",热区输入!$J$" + t1StartExcel + ":$J$" + t1EndExcel + ")/F" + totRowEx + ")", "1"},
                {"单位面积冷风 W/㎡", "IF(OR(F" + totRowEx + "=\"\",F" + totRowEx + "=0),\"\",C" + totRowEx + "*1000/F" + totRowEx + ")", "1"}
        };
        for (int i = 0; i < kpis.length; i++) {
            Row r = ws.createRow(kpiStart0 + 1 + i);
            setStyled(r, 0, kpis[i][0], sk.okCell);
            CellStyle st = "0".equals(kpis[i][2]) ? sk.okInt : ("1".equals(kpis[i][2]) ? sk.ok1 : sk.okCell);
            setFormula(r, 1, kpis[i][1], st);
        }
    }

    // ==================== 3. 导出 CSV 明细 ====================

    public byte[] exportCsv(ScenarioConfig sc, ScenarioResult sr, String projectName) {
        GlobalParams g = sc.getGlobal() != null ? sc.getGlobal() : new GlobalParams();
        TotalsResult t = sr.getTotals();
        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF'); // UTF-8 BOM
        sb.append("供暖设计热负荷计算结果明细\n");
        sb.append("工程名称,").append(csvEsc(projectName))
                .append(",工况,").append(csvEsc(sc.getLabel()))
                .append(",城市,").append(csvEsc(g.getCityName()))
                .append(",室外计算温度(℃),").append(fmt1(g.getOutdoorTempC()))
                .append(",供暖末端,").append(csvEsc(HeatLoadEnums.Terminal.fromCodeOrLabel(g.getTerminal()).getLabel())).append("\n");
        sb.append("总供暖面积(㎡),").append(fmt0(t.getAreaM2()))
                .append(",围护传热合计(kW),").append(fmt1(t.getEnvelopeKw()))
                .append(",冷风负荷合计(kW),").append(fmt1(t.getInfiltrationKw()))
                .append(",设计热负荷合计(kW),").append(fmt1(t.getDesignLoadKw()))
                .append(",综合热指标(W/㎡),").append(fmt1(t.getHeatIndexWm2())).append("\n\n");

        sb.append("一、分热区设计热负荷汇总\n");
        sb.append("热区,围护传热(kW),冷风负荷(kW),设计热负荷(kW),热指标(W/㎡),供暖面积(㎡),人数,加权/室内温差(℃),高度附加(%),白天净负荷(kW)\n");
        for (ZoneResult zr : sr.getZones()) {
            sb.append(csvEsc(zr.getName())).append(",")
                    .append(fmt1(zr.getEnvelopeKw())).append(",")
                    .append(fmt1(zr.getInfiltrationKw())).append(",")
                    .append(fmt1(zr.getDesignLoadKw())).append(",")
                    .append(fmt1(zr.getHeatIndexWm2())).append(",")
                    .append(fmt0(zr.getAreaM2())).append(",")
                    .append(zr.getPersons()).append(",")
                    .append(fmt1(zr.getDeltaT())).append(",")
                    .append(String.format(Locale.ROOT, "%.1f%%", zr.getHeightAddRate() * 100.0)).append(",")
                    .append(zr.getDayNetLoadKw() != null ? fmt1(zr.getDayNetLoadKw()) : "").append("\n");
        }
        sb.append("合计,")
                .append(fmt1(t.getEnvelopeKw())).append(",")
                .append(fmt1(t.getInfiltrationKw())).append(",")
                .append(fmt1(t.getDesignLoadKw())).append(",")
                .append(fmt1(t.getHeatIndexWm2())).append(",")
                .append(fmt0(t.getAreaM2())).append(",")
                .append(t.getPersons()).append(",,,各自时刻\n\n");

        sb.append("二、围护结构逐面失热明细\n");
        sb.append("热区,部位,构造档,U值(W/㎡·K),面积(㎡),ΔT(℃),修正k,高度附加(%),失热(kW)\n");
        for (ZoneResult zr : sr.getZones()) {
            for (FaceLossResult f : zr.getFaces()) {
                sb.append(csvEsc(zr.getName())).append(",")
                        .append(csvEsc(f.getPartLabel())).append(",")
                        .append(csvEsc(f.getTier())).append(",")
                        .append(String.format(Locale.ROOT, "%.2f", f.getU())).append(",")
                        .append(fmt0(f.getAreaM2())).append(",")
                        .append(fmt1(f.getDeltaT())).append(",")
                        .append(String.format(Locale.ROOT, "%.2f", f.getK())).append(",")
                        .append(String.format(Locale.ROOT, "%.1f%%", f.getHeightAddRate() * 100.0)).append(",")
                        .append(fmt1(f.getLossKw())).append("\n");
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ==================== 辅助方法 ====================

    private void writeTierCell(Row r, int col, EnvelopePartInput p, String formula, StyleKit sk) {
        if (p != null && p.isTierOverridden() && p.getTier() != null && !p.getTier().isEmpty()) {
            setStyled(r, col, p.getTier(), sk.inputCell);
        } else {
            setFormula(r, col, formula, sk.formulaText);
        }
    }

    private void writeUCell(Row r, int col, EnvelopePartInput p, String formula, StyleKit sk) {
        if (p != null && (p.isUOverridden() || HeatLoadEnums.CUSTOM_TIER.equals(p.getTier())) && p.getU() != null) {
            setNum(r, col, p.getU(), sk.input2);
        } else {
            setFormula(r, col, formula, sk.formula2);
        }
    }

    private void addFormulaListDv(XSSFSheet ws, XSSFDataValidationHelper helper, String formula, int r1, int r2, int c1, int c2) {
        DataValidationConstraint constraint = helper.createFormulaListConstraint(formula);
        CellRangeAddressList addr = new CellRangeAddressList(r1, r2, c1, c2);
        DataValidation validation = helper.createValidation(constraint, addr);
        validation.setShowErrorBox(false);
        ws.addValidationData(validation);
    }

    private void addExplicitListDv(XSSFSheet ws, XSSFDataValidationHelper helper, String[] items, int r1, int r2, int c1, int c2) {
        DataValidationConstraint constraint = helper.createExplicitListConstraint(items);
        CellRangeAddressList addr = new CellRangeAddressList(r1, r2, c1, c2);
        DataValidation validation = helper.createValidation(constraint, addr);
        validation.setShowErrorBox(false);
        ws.addValidationData(validation);
    }

    private void setStyled(Row r, int col, String val, CellStyle st) {
        Cell c = r.createCell(col);
        c.setCellValue(val != null ? val : "");
        c.setCellStyle(st);
    }

    private void setNum(Row r, int col, double val, CellStyle st) {
        Cell c = r.createCell(col);
        c.setCellValue(val);
        c.setCellStyle(st);
    }

    private void setFormula(Row r, int col, String formula, CellStyle st) {
        Cell c = r.createCell(col);
        c.setCellFormula(formula);
        c.setCellStyle(st);
    }

    private CellValue safeEvaluate(Cell c, FormulaEvaluator evaluator) {
        if (c == null || c.getCellType() != CellType.FORMULA || evaluator == null) {
            return null;
        }
        try {
            CellValue cv = evaluator.evaluate(c);
            if (cv != null && cv.getCellType() != CellType.ERROR) {
                return cv;
            }
        } catch (Exception ignored) {
            // 部分外部 Excel（如动态数组公式 / _xlfn.*）无法由 POI 直接求值，回退读取缓存值
        }
        return null;
    }

    private String formatNumericAsString(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) {
            return String.valueOf((long) Math.rint(v));
        }
        return String.valueOf(v);
    }

    private Double parseDoubleStr(String s) {
        if (s == null || s.trim().isEmpty()) return null;
        try {
            return Double.parseDouble(s.trim().replace(",", ""));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String readString(Row row, int col, FormulaEvaluator evaluator) {
        if (row == null) return "";
        Cell c = row.getCell(col);
        if (c == null) return "";
        if (c.getCellType() == CellType.FORMULA) {
            CellValue cv = safeEvaluate(c, evaluator);
            if (cv != null) {
                if (cv.getCellType() == CellType.STRING) {
                    return cv.getStringValue() != null ? cv.getStringValue().trim() : "";
                }
                if (cv.getCellType() == CellType.NUMERIC) {
                    return formatNumericAsString(cv.getNumberValue());
                }
                if (cv.getCellType() == CellType.BOOLEAN) {
                    return String.valueOf(cv.getBooleanValue());
                }
                return "";
            }
            try {
                CellType cached = c.getCachedFormulaResultType();
                if (cached == CellType.STRING) {
                    String s = c.getStringCellValue();
                    return s != null ? s.trim() : "";
                }
                if (cached == CellType.NUMERIC) {
                    return formatNumericAsString(c.getNumericCellValue());
                }
                if (cached == CellType.BOOLEAN) {
                    return String.valueOf(c.getBooleanCellValue());
                }
            } catch (Exception ignored) {
                return "";
            }
            return "";
        }
        if (c.getCellType() == CellType.STRING) {
            String s = c.getStringCellValue();
            return s != null ? s.trim() : "";
        }
        if (c.getCellType() == CellType.NUMERIC) {
            return formatNumericAsString(c.getNumericCellValue());
        }
        if (c.getCellType() == CellType.BOOLEAN) {
            return String.valueOf(c.getBooleanCellValue());
        }
        return "";
    }

    private Double readDouble(Row row, int col, FormulaEvaluator evaluator) {
        if (row == null) return null;
        Cell c = row.getCell(col);
        if (c == null) return null;
        try {
            if (c.getCellType() == CellType.FORMULA) {
                CellValue cv = safeEvaluate(c, evaluator);
                if (cv != null) {
                    if (cv.getCellType() == CellType.NUMERIC) return cv.getNumberValue();
                    if (cv.getCellType() == CellType.STRING) return parseDoubleStr(cv.getStringValue());
                    return null;
                }
                CellType cached = c.getCachedFormulaResultType();
                if (cached == CellType.NUMERIC) return c.getNumericCellValue();
                if (cached == CellType.STRING) return parseDoubleStr(c.getStringCellValue());
                return null;
            }
            if (c.getCellType() == CellType.NUMERIC) {
                return c.getNumericCellValue();
            }
            if (c.getCellType() == CellType.STRING) {
                return parseDoubleStr(c.getStringCellValue());
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private static String csvEsc(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static String fmt1(Double v) {
        return v == null ? "" : String.format(Locale.ROOT, "%.1f", v);
    }

    private static String fmt0(Double v) {
        return v == null ? "" : String.format(Locale.ROOT, "%.0f", v);
    }

    private static final class StyleKit {
        final CellStyle titleBar, sectionBar, tableHead, plainText, plainCell, num1, num2, intCell;
        final CellStyle globalInput, globalInputInt, globalInput2;
        final CellStyle inputCell, inputInt, input1, input2, input3;
        final CellStyle formulaText, formulaInt, formula1, formula2, formula3, formulaPct;
        final CellStyle totalInt, total1, okCell, okInt, ok1;

        StyleKit(XSSFWorkbook wb) {
            DataFormat df = wb.createDataFormat();
            short fInt = df.getFormat("0");
            short f1 = df.getFormat("0.0");
            short f2 = df.getFormat("0.00");
            short f3 = df.getFormat("0.000");
            short fPct = df.getFormat("0.0%");

            XSSFFont fontWhiteBold = makeFont(wb, true, new byte[]{(byte) 255, (byte) 255, (byte) 255}, 11);
            XSSFFont fontNavyBold = makeFont(wb, true, new byte[]{0x1F, 0x38, 0x64}, 10);
            XSSFFont fontNormal = makeFont(wb, false, new byte[]{0x1E, 0x29, 0x3B}, 10);

            titleBar = makeStyle(wb, new byte[]{0x2F, 0x55, (byte) 0x97}, fontWhiteBold, true, null);
            sectionBar = makeStyle(wb, new byte[]{(byte) 0xD9, (byte) 0xE2, (byte) 0xF3}, fontNavyBold, false, null);
            tableHead = makeStyle(wb, new byte[]{0x44, 0x72, (byte) 0xC4}, fontWhiteBold, true, null);
            plainText = makeStyle(wb, null, fontNormal, false, null);
            plainCell = makeStyle(wb, null, fontNormal, true, null);
            num1 = makeStyle(wb, null, fontNormal, true, f1);
            num2 = makeStyle(wb, null, fontNormal, true, f2);
            intCell = makeStyle(wb, null, fontNormal, true, fInt);

            byte[] gold = {(byte) 0xFF, (byte) 0xE6, (byte) 0x99};
            globalInput = makeStyle(wb, gold, fontNormal, true, null);
            globalInputInt = makeStyle(wb, gold, fontNormal, true, fInt);
            globalInput2 = makeStyle(wb, gold, fontNormal, true, f2);

            byte[] paleGold = {(byte) 0xFF, (byte) 0xF2, (byte) 0xCC};
            inputCell = makeStyle(wb, paleGold, fontNormal, true, null);
            inputInt = makeStyle(wb, paleGold, fontNormal, true, fInt);
            input1 = makeStyle(wb, paleGold, fontNormal, true, f1);
            input2 = makeStyle(wb, paleGold, fontNormal, true, f2);
            input3 = makeStyle(wb, paleGold, fontNormal, true, f3);

            byte[] gray = {(byte) 0xF2, (byte) 0xF2, (byte) 0xF2};
            formulaText = makeStyle(wb, gray, fontNormal, true, null);
            formulaInt = makeStyle(wb, gray, fontNormal, true, fInt);
            formula1 = makeStyle(wb, gray, fontNormal, true, f1);
            formula2 = makeStyle(wb, gray, fontNormal, true, f2);
            formula3 = makeStyle(wb, gray, fontNormal, true, f3);
            formulaPct = makeStyle(wb, gray, fontNormal, true, fPct);

            byte[] darkBlue = {0x2F, 0x55, (byte) 0x97};
            totalInt = makeStyle(wb, darkBlue, fontWhiteBold, true, fInt);
            total1 = makeStyle(wb, darkBlue, fontWhiteBold, true, f1);

            byte[] green = {(byte) 0xE2, (byte) 0xEF, (byte) 0xDA};
            okCell = makeStyle(wb, green, fontNormal, true, null);
            okInt = makeStyle(wb, green, fontNormal, true, fInt);
            ok1 = makeStyle(wb, green, fontNormal, true, f1);
        }

        private XSSFFont makeFont(XSSFWorkbook wb, boolean bold, byte[] rgb, int size) {
            XSSFFont f = wb.createFont();
            f.setFontName("Microsoft YaHei");
            f.setBold(bold);
            f.setFontHeightInPoints((short) size);
            f.setColor(new XSSFColor(rgb, null));
            return f;
        }

        private XSSFCellStyle makeStyle(XSSFWorkbook wb, byte[] bgRgb, XSSFFont font, boolean bordered, Short numFmt) {
            XSSFCellStyle st = wb.createCellStyle();
            st.setFont(font);
            st.setVerticalAlignment(VerticalAlignment.CENTER);
            if (bgRgb != null) {
                st.setFillForegroundColor(new XSSFColor(bgRgb, null));
                st.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            if (bordered) {
                st.setBorderTop(BorderStyle.THIN);
                st.setBorderBottom(BorderStyle.THIN);
                st.setBorderLeft(BorderStyle.THIN);
                st.setBorderRight(BorderStyle.THIN);
            }
            if (numFmt != null) {
                st.setDataFormat(numFmt);
            }
            return st;
        }
    }
}
