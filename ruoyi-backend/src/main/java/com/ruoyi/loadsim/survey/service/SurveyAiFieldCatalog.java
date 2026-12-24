package com.ruoyi.loadsim.survey.service;

import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.FieldProposalDto;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.RawFieldItem;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.SelectedProposal;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 项目调研收资表 AI 字段字典单一真源：
 * - 生成精简准确的 Prompt 字段字典（按行业模板与聚焦板块过滤）
 * - 执行 fieldKey 白名单校验与未知字段过滤
 * - 执行规范单位自动防护换算（元->万元、kWh->万kWh、m³->万m³、t->万t、hotWater 万t->t、W->kW）
 * - 生成逐字段 Diff 提案（FILL / OVERWRITE / MERGE_LIST / SAME）
 * - 执行勾选提案的安全合入（支持楼栋占位行智能替换、按名合并、逐月补齐与账单年份自动扩容）
 */
@Component
public class SurveyAiFieldCatalog {

    private static final Pattern YEAR_MAP_PATTERN = Pattern.compile(
            "^(electricity|gas|water|heating)\\.(annualFees|annualKwhs|annualVolumes|annualTons|monthlyFees|monthlyKwhs|monthlyTons)\\.(20(?:1[5-9]|2\\d|3[0-5]))$");

    private static final Pattern NUM_WITH_UNIT_PATTERN = Pattern.compile(
            "^\\s*([+-]?\\d+(?:,\\d{3})*(?:\\.\\d+)?)\\s*([a-zA-Z\u4e00-\u9fa5²³/%·]*)\\s*$");

    private static final Set<String> KNOWN_SECTIONS = new HashSet<>(Arrays.asList(
            "general", "electricity", "gas", "water", "heating", "hotWater", "lighting", "hvac", "operation"
    ));

    private static final Map<String, String> SECTION_LABELS;
    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("general", "总体情况");
        m.put("electricity", "电力供应");
        m.put("gas", "燃气情况");
        m.put("water", "用水情况");
        m.put("heating", "供暖与建筑");
        m.put("hotWater", "生活热水");
        m.put("lighting", "照明系统");
        m.put("hvac", "空调系统");
        m.put("operation", "运维管理");
        SECTION_LABELS = Collections.unmodifiableMap(m);
    }

    public enum DataKind {
        STRING, NUMBER, INT, BOOLEAN, STRING_LIST, TABLE_LIST
    }

    public static class FieldDef {
        final String key;
        final String section;
        final String label;
        final DataKind kind;
        final String unit;
        final String templateScope; // ALL / SCHOOL / HOSPITAL / GOV_AGENCY
        final String hint;
        final List<String> tableCols;
        final String tableDedupKey;

        FieldDef(String key, String section, String label, DataKind kind, String unit, String templateScope, String hint) {
            this(key, section, label, kind, unit, templateScope, hint, Collections.emptyList(), null);
        }

        FieldDef(String key, String section, String label, DataKind kind, String unit, String templateScope, String hint,
                 List<String> tableCols, String tableDedupKey) {
            this.key = key;
            this.section = section;
            this.label = label;
            this.kind = kind;
            this.unit = unit == null ? "" : unit;
            this.templateScope = templateScope == null ? "ALL" : templateScope;
            this.hint = hint == null ? "" : hint;
            this.tableCols = tableCols != null ? tableCols : Collections.emptyList();
            this.tableDedupKey = tableDedupKey;
        }

        boolean appliesTo(String tpl) {
            return "ALL".equals(templateScope) || templateScope.equals(tpl);
        }
    }

    private static final List<FieldDef> STATIC_FIELDS;
    private static final Map<String, FieldDef> STATIC_FIELD_MAP;

    static {
        List<FieldDef> list = new ArrayList<>();

        // 1. general 总体情况
        list.add(f("general.unitName", "general", "单位名称", DataKind.STRING, "", "ALL", "完整全称"));
        list.add(f("general.contactName", "general", "联系人", DataKind.STRING, "", "ALL", ""));
        list.add(f("general.contactPhone", "general", "联系方式", DataKind.STRING, "", "ALL", "手机号或座机"));
        list.add(f("general.buildingAreaM2", "general", "总建筑面积", DataKind.NUMBER, "㎡", "ALL", ""));
        list.add(f("general.commissionDate", "general", "投运时间", DataKind.STRING, "", "ALL", "YYYY-MM"));
        list.add(f("general.propertyRightsStatus", "general", "房屋产权资料状态", DataKind.STRING, "", "ALL", "齐全/部分齐全/缺失"));
        list.add(f("general.propertyRightsDesc", "general", "房屋产权资料说明", DataKind.STRING, "", "ALL", ""));
        list.add(f("general.aboveGroundFloors", "general", "地上楼层数", DataKind.INT, "层", "ALL", ""));
        list.add(f("general.undergroundFloors", "general", "地下楼层数", DataKind.INT, "层", "ALL", ""));
        list.add(f("general.floorCount", "general", "楼层数描述", DataKind.STRING, "", "ALL", ""));
        list.add(f("general.roofAreaM2", "general", "屋顶面积", DataKind.NUMBER, "㎡", "ALL", ""));
        list.add(f("general.roofStructures", "general", "屋顶结构", DataKind.STRING_LIST, "", "ALL", "可选:平屋顶/坡屋顶/曲面屋顶"));
        list.add(f("general.roofWaterproofMaterial", "general", "屋顶防水材料", DataKind.STRING, "", "ALL", ""));
        list.add(f("general.roofWaterproofDate", "general", "防水铺设年份", DataKind.STRING, "", "ALL", "YYYY"));
        list.add(f("general.roofDesc", "general", "屋顶及防水说明", DataKind.STRING, "", "ALL", ""));
        // 学校专属
        list.add(f("general.staffCount", "general", "教职工人数", DataKind.INT, "人", "SCHOOL", ""));
        list.add(f("general.studentCount", "general", "在校学生人数", DataKind.INT, "人", "SCHOOL", ""));
        list.add(f("general.boardingStudentCount", "general", "住校生人数", DataKind.INT, "人", "SCHOOL", ""));
        list.add(f("general.winterVacationStart", "general", "寒假开始日期", DataKind.STRING, "", "SCHOOL", "YYYY-MM-DD或MM-DD"));
        list.add(f("general.winterVacationEnd", "general", "寒假结束日期", DataKind.STRING, "", "SCHOOL", "YYYY-MM-DD或MM-DD"));
        list.add(f("general.summerVacationStart", "general", "暑假开始日期", DataKind.STRING, "", "SCHOOL", "YYYY-MM-DD或MM-DD"));
        list.add(f("general.summerVacationEnd", "general", "暑假结束日期", DataKind.STRING, "", "SCHOOL", "YYYY-MM-DD或MM-DD"));
        list.add(f("general.vacationRemark", "general", "寒暑假补充说明", DataKind.STRING, "", "SCHOOL", ""));
        // 医院专属
        list.add(f("general.hospitalStaffCount", "general", "医院职工人数", DataKind.INT, "人", "HOSPITAL", ""));
        list.add(f("general.bedCount", "general", "床位数", DataKind.INT, "张", "HOSPITAL", ""));
        list.add(f("general.lastYearInpatients", "general", "上年住院人数", DataKind.INT, "人", "HOSPITAL", ""));
        // 机关专属
        list.add(f("general.agencyStaffCount", "general", "单位人数", DataKind.INT, "人", "GOV_AGENCY", ""));

        // 2. electricity 电力供应
        list.add(f("electricity.voltageLevel", "electricity", "电压等级", DataKind.STRING, "kV", "ALL", "如10kV/35kV/0.4kV"));
        list.add(f("electricity.accountNo", "electricity", "电户号", DataKind.STRING, "", "ALL", ""));
        list.add(f("electricity.tariffSettlementMode", "electricity", "电价结算方式", DataKind.STRING, "", "ALL", "单一制固定电价/单一制分时电价/两部制分时电价"));
        list.add(f("electricity.fixedPrice", "electricity", "固定电价", DataKind.NUMBER, "元/kWh", "ALL", ""));
        list.add(f("electricity.tipPrice", "electricity", "尖峰电价", DataKind.NUMBER, "元/kWh", "ALL", ""));
        list.add(f("electricity.peakPrice", "electricity", "高峰电价", DataKind.NUMBER, "元/kWh", "ALL", ""));
        list.add(f("electricity.flatPrice", "electricity", "平段电价", DataKind.NUMBER, "元/kWh", "ALL", ""));
        list.add(f("electricity.valleyPrice", "electricity", "低谷电价", DataKind.NUMBER, "元/kWh", "ALL", ""));
        list.add(f("electricity.deepValleyPrice", "electricity", "深谷电价", DataKind.NUMBER, "元/kWh", "ALL", ""));
        list.add(f("electricity.basicDemandMode", "electricity", "基本电费模式", DataKind.STRING, "", "ALL", "按容量/按需量"));
        list.add(f("electricity.basicDemandPrice", "electricity", "基本电价单价", DataKind.NUMBER, "元/kVA·月", "ALL", ""));
        list.add(f("electricity.basicDemandRemark", "electricity", "基本电费备注", DataKind.STRING, "", "ALL", ""));
        list.add(f("electricity.priceSummaryText", "electricity", "电价补充说明", DataKind.STRING, "", "ALL", ""));
        list.add(f("electricity.load8760Status", "electricity", "8760负荷曲线获取状态", DataKind.STRING, "", "ALL", "已调取/待调取/部分获取"));
        list.add(f("electricity.transformerText", "electricity", "变压器描述", DataKind.STRING, "", "ALL", ""));
        list.add(tbl("electricity.transformers", "electricity", "变压器台账", "ALL",
                Arrays.asList("name", "transformerType", "capacityKva", "count", "model", "status"), "name",
                "字段:{name,transformerType,capacityKva(数值kVA),count(台),model,status(在用/备用/停运/拟增容)}"));

        // 3. gas 燃气情况
        list.add(f("gas.hasGas", "gas", "是否有燃气", DataKind.BOOLEAN, "", "ALL", "true/false"));
        list.add(f("gas.pricingMode", "gas", "燃气计价方式", DataKind.STRING, "", "ALL", ""));
        list.add(f("gas.unitPrice", "gas", "燃气单价", DataKind.NUMBER, "元/m³", "ALL", ""));
        list.add(f("gas.heatingSeasonPrice", "gas", "供暖季气价", DataKind.NUMBER, "元/m³", "ALL", ""));
        list.add(f("gas.nonHeatingSeasonPrice", "gas", "非供暖季气价", DataKind.NUMBER, "元/m³", "ALL", ""));
        list.add(f("gas.remark", "gas", "燃气备注", DataKind.STRING, "", "ALL", ""));

        // 4. water 用水情况
        list.add(f("water.supplier", "water", "供水单位", DataKind.STRING, "", "ALL", ""));
        list.add(f("water.unitPrice", "water", "供水单价", DataKind.NUMBER, "元/t", "ALL", ""));
        list.add(f("water.greeningUseDomestic", "water", "绿化是否用生活水", DataKind.STRING, "", "ALL", "是/否/无绿化"));
        list.add(f("water.greeningSeparateMeter", "water", "绿化是否单独计量", DataKind.STRING, "", "ALL", "是/否"));
        list.add(f("water.greeningDesc", "water", "绿化用水说明", DataKind.STRING, "", "ALL", ""));
        list.add(f("water.mainUsages", "water", "主要用水方向", DataKind.STRING_LIST, "", "ALL", "净化后饮用/卫生间/洗浴/食堂厨房/医疗实验/绿化"));
        list.add(f("water.faucetSummaryText", "water", "水龙头汇总描述", DataKind.STRING, "", "ALL", ""));
        list.add(f("water.reclaimedWaterDesc", "water", "中水利用情况", DataKind.STRING, "", "SCHOOL", ""));
        list.add(tbl("water.faucets", "water", "水龙头明细", "ALL",
                Arrays.asList("area", "type", "count", "remark"), "area",
                "字段:{area,type,count(个),remark}"));

        // 5. heating 供暖与建筑
        list.add(f("heating.heatingMode", "heating", "供暖方式", DataKind.STRING, "", "ALL", "市政集中供暖/自备燃气锅炉/自备燃煤锅炉/空气源热泵"));
        list.add(f("heating.unitPrice", "heating", "供暖单价", DataKind.NUMBER, "元/㎡/供暖季", "ALL", ""));
        list.add(f("heating.priceRemark", "heating", "供暖单价备注", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.heatingAreaM2", "heating", "供暖面积", DataKind.NUMBER, "㎡", "ALL", "不含超高折算"));
        list.add(f("heating.heatingStartMmDd", "heating", "供暖开始月日", DataKind.STRING, "", "ALL", "MM-DD"));
        list.add(f("heating.heatingEndMmDd", "heating", "供暖结束月日", DataKind.STRING, "", "ALL", "MM-DD"));
        list.add(f("heating.terminalTypes", "heating", "末端散热形式", DataKind.STRING_LIST, "", "ALL", "暖气片/地暖/风机盘管"));
        list.add(f("heating.wallInsulationHas", "heating", "有无外墙保温", DataKind.STRING, "", "ALL", "有/无/部分有"));
        list.add(f("heating.wallInsulationType", "heating", "外墙保温做法", DataKind.STRING, "", "ALL", "EPS/XPS/岩棉等"));
        list.add(f("heating.wallInsulationYear", "heating", "保温施工年份", DataKind.STRING, "", "ALL", "YYYY"));
        list.add(f("heating.wallInsulationDesc", "heating", "墙体保温说明", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.windowDoorType", "heating", "门窗形式", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.windowDoorSeal", "heating", "门窗密封情况", DataKind.STRING, "", "ALL", "良好/一般/较差"));
        list.add(f("heating.windowDoorSealDesc", "heating", "门窗密封说明", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.dailySchedule.workday", "heating", "工作日供暖作息", DataKind.STRING, "", "ALL", "如08:00-18:00"));
        list.add(f("heating.dailySchedule.weekend", "heating", "周末供暖作息", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.dailySchedule.holiday", "heating", "假期供暖作息", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.dailySchedule.hospitalOutpatient", "heating", "门诊楼供暖作息", DataKind.STRING, "", "HOSPITAL", ""));
        list.add(f("heating.dailySchedule.hospitalWard", "heating", "病房楼供暖作息", DataKind.STRING, "", "HOSPITAL", ""));
        list.add(f("heating.dailySchedule.hospitalAdmin", "heating", "行政楼供暖作息", DataKind.STRING, "", "HOSPITAL", ""));
        list.add(f("heating.dailySchedule.nightWeekendReduceDesc", "heating", "夜间/周末降负荷说明", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.tempRequirementSummary", "heating", "室内温度要求", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.hardAcceptanceLine", "heating", "硬性验收温度线", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.hospitalIcuTempDesc", "heating", "手术/ICU温控要求", DataKind.STRING, "", "HOSPITAL", ""));
        list.add(f("heating.heatPumpSite.locationType", "heating", "热泵站址位置类型", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.heatPumpSite.locationDesc", "heating", "热泵站址描述", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.heatPumpSite.availableAreaM2", "heating", "热泵可用场地面积", DataKind.NUMBER, "㎡", "ALL", ""));
        list.add(f("heating.heatPumpSite.nearestBuildingDistM", "heating", "距最近楼栋距离", DataKind.NUMBER, "m", "ALL", ""));
        list.add(f("heating.heatPumpSite.noiseSensitiveNote", "heating", "噪声敏感提示", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.cableToHeatPump.lengthM", "heating", "热泵配电电缆长度", DataKind.NUMBER, "m", "ALL", ""));
        list.add(f("heating.cableToHeatPump.routeDesc", "heating", "电缆敷设路径", DataKind.STRING, "", "ALL", ""));
        list.add(f("heating.cableToHeatPump.needNewTray", "heating", "是否需新增桥架", DataKind.STRING, "", "ALL", "是/否"));
        list.add(f("heating.pipeToBuildingsNote", "heating", "热泵至各栋管网说明", DataKind.STRING, "", "ALL", ""));
        list.add(tbl("heating.buildings", "heating", "分栋建筑清单", "ALL",
                Arrays.asList("name", "funcType", "areaM2", "floors", "floorHeightM", "orientation", "buildYear",
                        "energyStandardPct", "radiatorReplaced", "radiatorReplaceYear", "radiatorType", "targetTempC",
                        "pipeLengthM", "pipeLayMode", "breakRoad", "remark"), "name",
                "字段:{name,funcType,areaM2(㎡),floors(层),floorHeightM(m),orientation,buildYear(年),energyStandardPct(0/30/50/65/75),radiatorReplaced,radiatorReplaceYear,radiatorType,targetTempC(℃),pipeLengthM(m),pipeLayMode,breakRoad,remark}"));
        list.add(tbl("heating.highCeilingSpaces", "heating", "层高超3米空间明细", "ALL",
                Arrays.asList("name", "areaM2", "heightM"), "name",
                "字段:{name,areaM2(㎡),heightM(m)}"));

        // 6. hotWater 生活热水（注意 annualTons 规范单位为 t/年，非万t！）
        list.add(f("hotWater.enabled", "hotWater", "是否供应生活热水", DataKind.BOOLEAN, "", "ALL", "true/false"));
        list.add(f("hotWater.annualTons", "hotWater", "生活热水年供应量", DataKind.NUMBER, "t/年", "ALL", "注意单位为吨/年(t/年)，不是万t"));
        list.add(f("hotWater.supplyModes", "hotWater", "生活热水供应方式", DataKind.STRING_LIST, "", "ALL", "电锅炉/燃煤锅炉/天然气锅炉/空气源热泵/太阳能热水器"));
        list.add(f("hotWater.remark", "hotWater", "生活热水补充说明", DataKind.STRING, "", "ALL", ""));
        list.add(tbl("hotWater.equipments", "hotWater", "生活热水设备清单", "ALL",
                Arrays.asList("equipType", "model", "count", "powerKw", "installYear", "remark"), "model",
                "字段:{equipType,model,count(台),powerKw(单台kW),installYear,remark}"));

        // 7. lighting 照明系统
        list.add(f("lighting.ledRetrofitDesc", "lighting", "LED节能改造情况", DataKind.STRING, "", "ALL", ""));
        list.add(f("lighting.dailyHours", "lighting", "日均照明时长", DataKind.NUMBER, "h/天", "ALL", ""));
        list.add(f("lighting.dailyHoursRemark", "lighting", "照明时长说明", DataKind.STRING, "", "ALL", ""));
        list.add(f("lighting.hasUndergroundParking", "lighting", "是否有地下停车场", DataKind.BOOLEAN, "", "ALL", "true/false"));
        list.add(f("lighting.parkingSensorControl", "lighting", "地库照明感应控制", DataKind.STRING, "", "ALL", ""));
        list.add(f("lighting.parkingLightingDesc", "lighting", "地库照明说明", DataKind.STRING, "", "ALL", ""));
        list.add(f("lighting.parkingLampPowerKw", "lighting", "地库灯具单灯功率", DataKind.NUMBER, "kW", "ALL", "单灯kW，若为W可注明unit"));
        list.add(f("lighting.parkingLampCount", "lighting", "地库灯具数量", DataKind.INT, "盏", "ALL", ""));
        list.add(tbl("lighting.oldLamps", "lighting", "老旧灯具清查清单", "ALL",
                Arrays.asList("area", "lampType", "powerKw", "count", "dailyHours", "remark"), "lampType",
                "字段:{area,lampType,powerKw(单盏kW),count(盏),dailyHours(h),remark}"));

        // 8. hvac 空调系统
        list.add(f("hvac.hvacTypes", "hvac", "空调系统类型", DataKind.STRING_LIST, "", "ALL", "分体空调/多联机/中央空调/净化空调"));
        list.add(f("hvac.splitAcTotalCount", "hvac", "分体空调总台数", DataKind.INT, "台", "ALL", ""));
        list.add(f("hvac.operationDesc", "hvac", "空调运行说明", DataKind.STRING, "", "ALL", ""));
        list.add(f("hvac.terminals.fcuCount", "hvac", "风机盘管数量", DataKind.INT, "台", "ALL", ""));
        list.add(f("hvac.terminals.ahuCount", "hvac", "组合式空调箱(AHU)数量", DataKind.INT, "台", "ALL", ""));
        list.add(f("hvac.terminals.fauCount", "hvac", "新风机组(FAU)数量", DataKind.INT, "台", "ALL", ""));
        list.add(f("hvac.terminals.remark", "hvac", "空调末端备注", DataKind.STRING, "", "ALL", ""));
        list.add(f("hvac.vrf.hasVrf", "hvac", "是否有VRV/多联机", DataKind.BOOLEAN, "", "ALL", "true/false"));
        list.add(f("hvac.vrf.outdoorCount", "hvac", "多联机外机数", DataKind.INT, "台", "ALL", ""));
        list.add(f("hvac.vrf.indoorCount", "hvac", "多联机内机数", DataKind.INT, "台", "ALL", ""));
        list.add(f("hvac.vrf.brand", "hvac", "多联机品牌", DataKind.STRING, "", "ALL", ""));
        list.add(f("hvac.groupControl.hasGroupControl", "hvac", "是否配置空调群控", DataKind.BOOLEAN, "", "ALL", "true/false"));
        list.add(f("hvac.groupControl.brand", "hvac", "群控品牌", DataKind.STRING, "", "ALL", ""));
        list.add(f("hvac.serviceScope.buildingsDesc", "hvac", "中央空调覆盖楼栋", DataKind.STRING, "", "ALL", ""));
        list.add(f("hvac.serviceScope.startMonth", "hvac", "制冷起始月", DataKind.INT, "月", "ALL", "1-12"));
        list.add(f("hvac.serviceScope.endMonth", "hvac", "制冷结束月", DataKind.INT, "月", "ALL", "1-12"));
        list.add(tbl("hvac.splitAcList", "hvac", "分体空调清单", "ALL",
                Arrays.asList("area", "horsePower", "powerKw", "count", "remark"), "horsePower",
                "字段:{area,horsePower,powerKw(单台kW),count(台),remark}"));
        list.add(tbl("hvac.centralChillers", "hvac", "中央空调冷热源主机", "ALL",
                Arrays.asList("count", "model", "coolingCapKw", "powerKw", "brand", "serviceYears"), "model",
                "字段:{count(台),model,coolingCapKw(kW),powerKw(kW),brand,serviceYears(年)}"));
        list.add(tbl("hvac.coolingTowers", "hvac", "冷却塔清单", "ALL",
                Arrays.asList("count", "model", "waterFlowTph"), "model",
                "字段:{count(台),model,waterFlowTph(t/h)}"));
        list.add(tbl("hvac.waterPumps", "hvac", "空调水泵清单", "ALL",
                Arrays.asList("usageType", "count", "powerKw", "hasVfd"), "usageType",
                "字段:{usageType(冷冻水泵/冷却水泵/采暖循环泵),count(台),powerKw(kW),hasVfd(有变频/无变频)}"));
        list.add(tbl("hvac.purificationUnits", "hvac", "净化空调机组", "HOSPITAL",
                Arrays.asList("count", "cleanLevel", "hasExhaust", "filterLevel", "area"), "area",
                "字段:{count(台),cleanLevel(百级/千级/万级),hasExhaust,filterLevel,area}"));

        // 9. operation 运维管理
        list.add(f("operation.propertyCompany", "operation", "物业公司名称", DataKind.STRING, "", "ALL", ""));
        list.add(f("operation.propertyFeeWan", "operation", "年物业费", DataKind.NUMBER, "万元/年", "ALL", ""));
        list.add(f("operation.selfMaintHas", "operation", "是否有自主运维", DataKind.STRING, "", "ALL", "是/否"));
        list.add(f("operation.selfMaintStaffCount", "operation", "自主运维人数", DataKind.INT, "人", "ALL", ""));
        list.add(f("operation.selfMaintAnnualFeeWan", "operation", "自主运维年费用", DataKind.NUMBER, "万元/年", "ALL", ""));
        list.add(f("operation.selfMaintScope", "operation", "自主运维范围", DataKind.STRING, "", "ALL", ""));
        list.add(f("operation.outsourceHas", "operation", "是否有外委维保", DataKind.STRING, "", "ALL", "是/否"));
        list.add(f("operation.outsourceScope", "operation", "外委维保范围", DataKind.STRING, "", "ALL", ""));
        list.add(f("operation.outsourceAnnualFeeWan", "operation", "外委维保年费用", DataKind.NUMBER, "万元/年", "ALL", ""));
        list.add(f("operation.sparePartsLimitYuan", "operation", "备品备件分界金额", DataKind.NUMBER, "元", "ALL", ""));
        list.add(f("operation.sparePartsBoundary", "operation", "备品备件承担界定", DataKind.STRING, "", "ALL", ""));
        list.add(f("operation.sparePartsSupplier", "operation", "备品备件采购主体", DataKind.STRING, "", "ALL", ""));

        STATIC_FIELDS = Collections.unmodifiableList(list);
        Map<String, FieldDef> map = new LinkedHashMap<>();
        for (FieldDef fd : list) {
            map.put(fd.key, fd);
        }
        STATIC_FIELD_MAP = Collections.unmodifiableMap(map);
    }

    private static FieldDef f(String key, String sec, String label, DataKind kind, String unit, String scope, String hint) {
        return new FieldDef(key, sec, label, kind, unit, scope, hint);
    }

    private static FieldDef tbl(String key, String sec, String label, String scope, List<String> cols, String dedupKey, String hint) {
        return new FieldDef(key, sec, label, DataKind.TABLE_LIST, "", scope, hint, cols, dedupKey);
    }

    public String getSectionLabel(String sectionKey) {
        return SECTION_LABELS.getOrDefault(sectionKey, sectionKey != null ? sectionKey : "其他");
    }

    public String resolveSectionFromFieldKey(String fieldKey) {
        if (fieldKey == null || fieldKey.trim().isEmpty()) {
            return "general";
        }
        String prefix = fieldKey.trim().split("\\.")[0];
        return KNOWN_SECTIONS.contains(prefix) ? prefix : "general";
    }

    /**
     * 按行业模板与可选聚焦板块生成紧凑准确的 Prompt 字段字典。
     */
    public String buildPromptFieldDictionary(String templateType, List<String> focusSections) {
        String tpl = SurveyTemplateRegistry.normalizeTemplateType(templateType);
        Set<String> focus = normalizeFocusSections(focusSections);

        StringBuilder sb = new StringBuilder();
        sb.append("【可用 fieldKey 白名单与规范单位（当前模板：").append(SurveyTemplateRegistry.getTemplateShortLabel(tpl)).append("）】\n");
        String currentSec = "";
        for (FieldDef def : STATIC_FIELDS) {
            if (!def.appliesTo(tpl)) continue;
            if (!focus.isEmpty() && !focus.contains(def.section)) continue;
            if (!def.section.equals(currentSec)) {
                currentSec = def.section;
                sb.append("\n## ").append(getSectionLabel(currentSec)).append(" (").append(currentSec).append(")\n");
            }
            sb.append("- ").append(def.key).append(": ").append(def.label);
            if (!def.unit.isEmpty()) sb.append(" [单位:").append(def.unit).append("]");
            if (def.kind == DataKind.STRING_LIST) sb.append(" [字符串数组]");
            else if (def.kind == DataKind.TABLE_LIST) sb.append(" [对象数组]");
            else if (def.kind == DataKind.BOOLEAN) sb.append(" [布尔]");
            if (!def.hint.isEmpty()) sb.append(" — ").append(def.hint);
            sb.append('\n');
        }

        sb.append("\n## 动态年份账单 key（YYYY 取 2015~2035）\n");
        if (focus.isEmpty() || focus.contains("electricity")) {
            sb.append("- electricity.annualFees.YYYY [万元], electricity.annualKwhs.YYYY [万kWh]\n");
            sb.append("- electricity.monthlyFees.YYYY [12长度数组, 万元, 1~12月顺序, 缺失填null], electricity.monthlyKwhs.YYYY [12长度数组, 万kWh]\n");
        }
        if (focus.isEmpty() || focus.contains("gas")) {
            sb.append("- gas.annualFees.YYYY [万元], gas.annualVolumes.YYYY [万m³]\n");
        }
        if (focus.isEmpty() || focus.contains("water")) {
            sb.append("- water.annualFees.YYYY [万元], water.annualTons.YYYY [万t]\n");
            sb.append("- water.monthlyFees.YYYY [12长度数组, 万元], water.monthlyTons.YYYY [12长度数组, 万t]\n");
        }
        if (focus.isEmpty() || focus.contains("heating")) {
            sb.append("- heating.annualFees.YYYY [万元]\n");
        }
        return sb.toString();
    }

    public static class BuildProposalsResult {
        private final List<FieldProposalDto> proposals = new ArrayList<>();
        private final List<String> ignoredFields = new ArrayList<>();

        public List<FieldProposalDto> getProposals() { return proposals; }
        public List<String> getIgnoredFields() { return ignoredFields; }
    }

    /**
     * 将 LLM 返回的 fields 与当前收资数据比对，生成带自动单位换算和动作标注的 Diff 提案列表。
     */
    public BuildProposalsResult buildProposals(
            String templateType,
            Map<String, Object> currentSurveyData,
            List<RawFieldItem> rawFields) {
        String tpl = SurveyTemplateRegistry.normalizeTemplateType(templateType);
        Map<String, Object> currentData = SurveyTemplateRegistry.mergeWithDefaults(tpl, currentSurveyData, "");
        BuildProposalsResult res = new BuildProposalsResult();
        if (rawFields == null || rawFields.isEmpty()) {
            return res;
        }

        // 若同一 fieldKey 重复出现，保留置信度更高者
        Map<String, RawFieldItem> deduped = new LinkedHashMap<>();
        for (RawFieldItem item : rawFields) {
            if (item == null || item.getFieldKey() == null || item.getFieldKey().trim().isEmpty()) {
                continue;
            }
            String key = item.getFieldKey().trim();
            if (item.getValue() == null) {
                continue;
            }
            RawFieldItem prev = deduped.get(key);
            double prevConf = prev != null && prev.getConfidence() != null ? prev.getConfidence() : -1.0;
            double curConf = item.getConfidence() != null ? item.getConfidence() : 0.7;
            if (prev == null || curConf >= prevConf) {
                deduped.put(key, item);
            }
        }

        int seq = 1;
        for (Map.Entry<String, RawFieldItem> entry : deduped.entrySet()) {
            String key = entry.getKey();
            RawFieldItem raw = entry.getValue();
            double conf = clampConfidence(raw.getConfidence());
            String evidence = raw.getEvidence() != null ? raw.getEvidence().trim() : "";

            ParsedTarget target = resolveTarget(tpl, key);
            if (target == null) {
                res.getIgnoredFields().add(key);
                continue;
            }

            Object currentVal = readValueAtPath(currentData, key);
            StringBuilder convNote = new StringBuilder();
            Object normalizedProposed = normalizeValue(target, raw.getValue(), raw.getUnit(), convNote);
            if (normalizedProposed == null) {
                res.getIgnoredFields().add(key + "(值无效)");
                continue;
            }

            FieldProposalDto p = new FieldProposalDto();
            p.setId("prop-" + (seq++));
            p.setSectionKey(target.section);
            p.setSectionLabel(getSectionLabel(target.section));
            p.setFieldKey(key);
            p.setFieldLabel(target.label);
            p.setValueType(target.valueType);
            p.setUnit(target.unit);
            p.setCurrentValue(currentVal);
            p.setProposedValue(normalizedProposed);
            p.setConfidence(round2(conf));
            p.setEvidence(evidence);
            p.setUnitConversionNote(convNote.toString());

            computeActionAndDisplays(tpl, target, currentVal, normalizedProposed, conf, p);
            res.getProposals().add(p);
        }
        return res;
    }

    /**
     * 安全合入用户勾选的预填提案到收资表副本上，并返回新数据与实际应用条数。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> applyProposals(
            String templateType,
            Map<String, Object> baseSurveyData,
            List<SelectedProposal> selections,
            String fallbackUnitName,
            int[] appliedCounter) {
        String tpl = SurveyTemplateRegistry.normalizeTemplateType(templateType);
        Map<String, Object> patched = deepCopyMap(SurveyTemplateRegistry.mergeWithDefaults(tpl, baseSurveyData, fallbackUnitName));
        int applied = 0;

        if (selections != null) {
            for (SelectedProposal sel : selections) {
                if (sel == null || sel.getFieldKey() == null || sel.getFieldKey().trim().isEmpty()) {
                    continue;
                }
                String key = sel.getFieldKey().trim();
                ParsedTarget target = resolveTarget(tpl, key);
                if (target == null || sel.getValue() == null) {
                    continue;
                }
                Object normalized = normalizeValue(target, sel.getValue(), target.unit, new StringBuilder());
                if (normalized == null) {
                    continue;
                }

                if ("YEAR_MAP_VALUE".equals(target.valueType)) {
                    ensureBillYear(patched, target.section, target.year);
                    writeValueAtPath(patched, key, normalized);
                    applied++;
                } else if ("MONTHLY_ARRAY".equals(target.valueType)) {
                    ensureBillYear(patched, target.section, target.year);
                    List<Double> incoming = (List<Double>) normalized;
                    Object existingObj = readValueAtPath(patched, key);
                    List<Double> mergedMonths = new ArrayList<>(12);
                    for (int i = 0; i < 12; i++) {
                        Double inc = i < incoming.size() ? incoming.get(i) : null;
                        Double cur = (existingObj instanceof List && i < ((List<?>) existingObj).size())
                                ? SurveyTemplateRegistry.toDouble(((List<?>) existingObj).get(i))
                                : null;
                        mergedMonths.add(inc != null ? inc : cur);
                    }
                    writeValueAtPath(patched, key, mergedMonths);
                    // 若对应年度汇总为空，则自动用逐月合计补齐
                    autoRollupAnnualIfEmpty(patched, target.section, target.mapKey, target.year, mergedMonths);
                    applied++;
                } else if ("STRING_LIST".equals(target.valueType)) {
                    String mode = sel.getListMergeMode() != null ? sel.getListMergeMode().toUpperCase(Locale.ROOT) : "MERGE";
                    List<String> incList = (List<String>) normalized;
                    if ("REPLACE".equals(mode)) {
                        writeValueAtPath(patched, key, new ArrayList<>(incList));
                    } else {
                        Set<String> set = new LinkedHashSet<>();
                        Object curObj = readValueAtPath(patched, key);
                        if (curObj instanceof List) {
                            for (Object o : (List<?>) curObj) {
                                String s = SurveyTemplateRegistry.str(o);
                                if (!s.isEmpty()) set.add(s);
                            }
                        }
                        set.addAll(incList);
                        writeValueAtPath(patched, key, new ArrayList<>(set));
                    }
                    applied++;
                } else if ("TABLE_LIST".equals(target.valueType)) {
                    List<Map<String, Object>> incRows = (List<Map<String, Object>>) normalized;
                    List<Map<String, Object>> curRows = SurveyTemplateRegistry.asListOfMap(readValueAtPath(patched, key));
                    String mode = sel.getListMergeMode() != null ? sel.getListMergeMode().toUpperCase(Locale.ROOT) : "MERGE";
                    if ("heating.buildings".equals(key) && isAllBlankPlaceholderBuildings(curRows)) {
                        mode = "REPLACE";
                    }
                    if ("REPLACE".equals(mode)) {
                        writeValueAtPath(patched, key, deepCopyListOfMap(incRows));
                    } else {
                        writeValueAtPath(patched, key, mergeTableRows(curRows, incRows, target.tableDedupKey));
                    }
                    applied++;
                } else {
                    writeValueAtPath(patched, key, normalized);
                    applied++;
                }

                // 若采纳了生活热水任一实质数据，自动开启 hotWater.enabled
                if ("hotWater".equals(target.section) && !"hotWater.enabled".equals(key) && !isEmptyValue(normalized)) {
                    Map<String, Object> hw = SurveyTemplateRegistry.asMap(patched.get("hotWater"));
                    hw.put("enabled", true);
                    patched.put("hotWater", hw);
                }
            }
        }

        if (appliedCounter != null && appliedCounter.length > 0) {
            appliedCounter[0] = applied;
        }
        return SurveyTemplateRegistry.mergeWithDefaults(tpl, patched, fallbackUnitName);
    }

    // ==================== 内部解析、单位换算与 Diff 算法 ====================

    private static class ParsedTarget {
        String key;
        String section;
        String label;
        String valueType; // SCALAR / STRING_LIST / YEAR_MAP_VALUE / MONTHLY_ARRAY / TABLE_LIST
        DataKind dataKind;
        String unit;
        Integer year;
        String mapKey;
        List<String> tableCols = Collections.emptyList();
        String tableDedupKey;
    }

    private ParsedTarget resolveTarget(String tpl, String fieldKey) {
        FieldDef def = STATIC_FIELD_MAP.get(fieldKey);
        if (def != null) {
            if (!def.appliesTo(tpl)) {
                return null;
            }
            ParsedTarget t = new ParsedTarget();
            t.key = def.key;
            t.section = def.section;
            t.label = def.label;
            t.dataKind = def.kind;
            t.unit = def.unit;
            t.tableCols = def.tableCols;
            t.tableDedupKey = def.tableDedupKey;
            if (def.kind == DataKind.STRING_LIST) t.valueType = "STRING_LIST";
            else if (def.kind == DataKind.TABLE_LIST) t.valueType = "TABLE_LIST";
            else t.valueType = "SCALAR";
            return t;
        }

        Matcher m = YEAR_MAP_PATTERN.matcher(fieldKey);
        if (m.matches()) {
            String sec = m.group(1);
            String mapKey = m.group(2);
            int year = Integer.parseInt(m.group(3));

            if ("electricity".equals(sec) && !Arrays.asList("annualFees", "annualKwhs", "monthlyFees", "monthlyKwhs").contains(mapKey)) return null;
            if ("gas".equals(sec) && !Arrays.asList("annualFees", "annualVolumes").contains(mapKey)) return null;
            if ("water".equals(sec) && !Arrays.asList("annualFees", "annualTons", "monthlyFees", "monthlyTons").contains(mapKey)) return null;
            if ("heating".equals(sec) && !"annualFees".equals(mapKey)) return null;

            ParsedTarget t = new ParsedTarget();
            t.key = fieldKey;
            t.section = sec;
            t.mapKey = mapKey;
            t.year = year;
            t.dataKind = DataKind.NUMBER;
            t.valueType = mapKey.startsWith("monthly") ? "MONTHLY_ARRAY" : "YEAR_MAP_VALUE";
            t.unit = resolveYearMapUnit(mapKey);
            t.label = resolveYearMapLabel(sec, mapKey, year);
            return t;
        }
        return null;
    }

    private String resolveYearMapUnit(String mapKey) {
        if ("annualFees".equals(mapKey) || "monthlyFees".equals(mapKey)) return "万元";
        if ("annualKwhs".equals(mapKey) || "monthlyKwhs".equals(mapKey)) return "万kWh";
        if ("annualVolumes".equals(mapKey)) return "万m³";
        if ("annualTons".equals(mapKey) || "monthlyTons".equals(mapKey)) return "万t";
        return "";
    }

    private String resolveYearMapLabel(String sec, String mapKey, int year) {
        String prefix = year + "年";
        if ("electricity".equals(sec)) {
            if ("annualFees".equals(mapKey)) return prefix + "年度电费";
            if ("annualKwhs".equals(mapKey)) return prefix + "年用电量";
            if ("monthlyFees".equals(mapKey)) return prefix + "逐月电费";
            if ("monthlyKwhs".equals(mapKey)) return prefix + "逐月用电量";
        } else if ("gas".equals(sec)) {
            if ("annualFees".equals(mapKey)) return prefix + "年度燃气费";
            if ("annualVolumes".equals(mapKey)) return prefix + "年用气量";
        } else if ("water".equals(sec)) {
            if ("annualFees".equals(mapKey)) return prefix + "年度水费";
            if ("annualTons".equals(mapKey)) return prefix + "年用水量";
            if ("monthlyFees".equals(mapKey)) return prefix + "逐月水费";
            if ("monthlyTons".equals(mapKey)) return prefix + "逐月用水量";
        } else if ("heating".equals(sec)) {
            return prefix + "年度供暖费";
        }
        return prefix + mapKey;
    }

    @SuppressWarnings("unchecked")
    private Object normalizeValue(ParsedTarget target, Object rawValue, String rawUnit, StringBuilder convNote) {
        if ("MONTHLY_ARRAY".equals(target.valueType)) {
            List<Double> out = new ArrayList<>(12);
            for (int i = 0; i < 12; i++) out.add(null);
            boolean any = false;
            String unitHint = rawUnit != null ? rawUnit : "";
            double factor = resolveUnitConversionFactor(target.key, target.unit, unitHint, convNote);

            if (rawValue instanceof List) {
                List<?> arr = (List<?>) rawValue;
                for (int i = 0; i < Math.min(12, arr.size()); i++) {
                    Double n = parseFlexibleNumber(arr.get(i), null);
                    if (n != null && n >= 0) {
                        out.set(i, roundSmart(n * factor, target.unit));
                        any = true;
                    }
                }
            } else if (rawValue instanceof Map) {
                Map<?, ?> map = (Map<?, ?>) rawValue;
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    Integer monthIdx = SurveyTemplateRegistry.toInt(String.valueOf(e.getKey()).replaceAll("[^0-9]", ""));
                    if (monthIdx != null && monthIdx >= 1 && monthIdx <= 12) {
                        Double n = parseFlexibleNumber(e.getValue(), null);
                        if (n != null && n >= 0) {
                            out.set(monthIdx - 1, roundSmart(n * factor, target.unit));
                            any = true;
                        }
                    }
                }
            }
            return any ? out : null;
        }

        if ("STRING_LIST".equals(target.valueType)) {
            List<String> out = new ArrayList<>();
            if (rawValue instanceof List) {
                for (Object o : (List<?>) rawValue) {
                    String s = SurveyTemplateRegistry.str(o);
                    if (!s.isEmpty() && !out.contains(s)) out.add(s);
                }
            } else if (rawValue instanceof String) {
                for (String part : ((String) rawValue).split("[,，、;；/|\\s]+")) {
                    String s = part.trim();
                    if (!s.isEmpty() && !out.contains(s)) out.add(s);
                }
            }
            return out.isEmpty() ? null : out;
        }

        if ("TABLE_LIST".equals(target.valueType)) {
            if (!(rawValue instanceof List)) {
                return null;
            }
            List<Map<String, Object>> rows = new ArrayList<>();
            String listUnit = rawUnit != null ? rawUnit : "";
            boolean convertedW = false;
            for (Object item : (List<?>) rawValue) {
                if (!(item instanceof Map)) continue;
                Map<String, Object> src = (Map<String, Object>) item;
                Map<String, Object> clean = new LinkedHashMap<>();
                for (String col : target.tableCols) {
                    if (!src.containsKey(col) || src.get(col) == null) continue;
                    Object cv = src.get(col);
                    if (isNumericTableCol(col)) {
                        StringBuilder cellUnit = new StringBuilder();
                        Double num = parseFlexibleNumber(cv, cellUnit);
                        if (num != null) {
                            if ("powerKw".equals(col) && isWattUnit(cellUnit.toString(), listUnit)) {
                                num = num / 1000.0;
                                convertedW = true;
                            }
                            clean.put(col, isIntTableCol(col) ? (int) Math.round(num) : round4(num));
                        }
                    } else {
                        String s = SurveyTemplateRegistry.str(cv);
                        if (!s.isEmpty()) clean.put(col, s);
                    }
                }
                if (!clean.isEmpty()) {
                    rows.add(clean);
                }
            }
            if (convertedW && convNote.length() == 0) {
                convNote.append("已自动将部分功率由 W 换算为 kW (÷1000)");
            }
            return rows.isEmpty() ? null : rows;
        }

        // SCALAR / YEAR_MAP_VALUE
        switch (target.dataKind) {
            case BOOLEAN:
                return parseBoolean(rawValue);
            case INT: {
                Double n = parseFlexibleNumber(rawValue, null);
                return n != null ? (int) Math.round(n) : null;
            }
            case NUMBER: {
                StringBuilder inlineUnit = new StringBuilder();
                Double n = parseFlexibleNumber(rawValue, inlineUnit);
                if (n == null) return null;
                String effectiveUnit = (rawUnit != null && !rawUnit.trim().isEmpty()) ? rawUnit.trim() : inlineUnit.toString();
                double factor = resolveUnitConversionFactor(target.key, target.unit, effectiveUnit, convNote);
                return roundSmart(n * factor, target.unit);
            }
            default: {
                String s = SurveyTemplateRegistry.str(rawValue);
                return s.isEmpty() ? null : s;
            }
        }
    }

    /**
     * 核心单位自动防护换算：拦截常见数量级错位（元/万元、kWh/万kWh、m³/万m³、t/万t、hotWater 万t/t、W/kW）。
     */
    double resolveUnitConversionFactor(String fieldKey, String targetUnit, String rawUnit, StringBuilder noteOut) {
        if (targetUnit == null || targetUnit.isEmpty() || rawUnit == null || rawUnit.trim().isEmpty()) {
            return 1.0;
        }
        String u = rawUnit.trim().toLowerCase(Locale.ROOT).replace(" ", "");

        if ("万元".equals(targetUnit) || "万元/年".equals(targetUnit)) {
            if (!u.contains("万") && (u.contains("元") || "rmb".equals(u) || "cny".equals(u))) {
                appendNote(noteOut, "原单位 [" + rawUnit + "] 已自动换算为万元 (÷10000)");
                return 0.0001;
            }
        } else if ("万kwh".equals(targetUnit.toLowerCase(Locale.ROOT))) {
            if (u.contains("mwh") || u.contains("兆瓦时")) {
                appendNote(noteOut, "原单位 [" + rawUnit + "] 已自动换算为万kWh (÷10)");
                return 0.1;
            }
            if (!u.contains("万") && (u.contains("kwh") || u.contains("度") || u.contains("千瓦时"))) {
                appendNote(noteOut, "原单位 [" + rawUnit + "] 已自动换算为万kWh (÷10000)");
                return 0.0001;
            }
        } else if ("万m³".equals(targetUnit)) {
            if (!u.contains("万") && (u.contains("m³") || u.contains("m3") || u.contains("立方") || u.contains("方"))) {
                appendNote(noteOut, "原单位 [" + rawUnit + "] 已自动换算为万m³ (÷10000)");
                return 0.0001;
            }
        } else if ("万t".equals(targetUnit)) {
            if (!u.contains("万") && (u.equals("t") || u.contains("吨") || u.contains("m³") || u.contains("m3") || u.contains("立方"))) {
                appendNote(noteOut, "原单位 [" + rawUnit + "] 已自动换算为万t (÷10000)");
                return 0.0001;
            }
        } else if ("t/年".equals(targetUnit) && "hotWater.annualTons".equals(fieldKey)) {
            if (u.contains("万") && (u.contains("t") || u.contains("吨"))) {
                appendNote(noteOut, "原单位 [" + rawUnit + "] 已自动换算为 t/年 (×10000)");
                return 10000.0;
            }
        } else if ("kw".equals(targetUnit.toLowerCase(Locale.ROOT))) {
            if (isWattUnit(u, "")) {
                appendNote(noteOut, "原单位 [" + rawUnit + "] 已自动换算为 kW (÷1000)");
                return 0.001;
            }
        } else if ("㎡".equals(targetUnit)) {
            if (u.contains("万") && (u.contains("㎡") || u.contains("m2") || u.contains("平"))) {
                appendNote(noteOut, "原单位 [" + rawUnit + "] 已自动换算为 ㎡ (×10000)");
                return 10000.0;
            }
        }
        return 1.0;
    }

    private boolean isWattUnit(String primary, String fallback) {
        String u = (primary != null && !primary.isEmpty()) ? primary : (fallback != null ? fallback : "");
        u = u.trim().toLowerCase(Locale.ROOT);
        if (u.isEmpty() || u.contains("kw") || u.contains("千瓦") || u.contains("mw")) {
            return false;
        }
        return u.equals("w") || u.equals("瓦") || u.startsWith("w/") || u.endsWith("w");
    }

    private void computeActionAndDisplays(
            String tpl,
            ParsedTarget target,
            Object currentVal,
            Object proposedVal,
            double conf,
            FieldProposalDto p) {
        p.setCurrentDisplay(formatDisplay(target, currentVal));
        p.setProposedDisplay(formatDisplay(target, proposedVal));

        if ("TABLE_LIST".equals(target.valueType)) {
            List<Map<String, Object>> curRows = SurveyTemplateRegistry.asListOfMap(currentVal);
            if (curRows.isEmpty() || ("heating.buildings".equals(target.key) && isAllBlankPlaceholderBuildings(curRows))) {
                p.setAction("FILL");
                p.setListMergeMode("REPLACE");
                p.setDefaultChecked(conf >= 0.6);
            } else {
                p.setAction("MERGE_LIST");
                p.setListMergeMode("MERGE");
                p.setDefaultChecked(conf >= 0.6);
            }
            return;
        }

        if ("STRING_LIST".equals(target.valueType)) {
            List<String> curList = toStrList(currentVal);
            List<String> propList = toStrList(proposedVal);
            if (curList.isEmpty()) {
                p.setAction("FILL");
                p.setListMergeMode("REPLACE");
                p.setDefaultChecked(conf >= 0.6);
            } else if (new HashSet<>(curList).containsAll(propList)) {
                p.setAction("SAME");
                p.setListMergeMode("MERGE");
                p.setDefaultChecked(false);
            } else {
                p.setAction("MERGE_LIST");
                p.setListMergeMode("MERGE");
                p.setDefaultChecked(conf >= 0.6);
            }
            return;
        }

        if ("MONTHLY_ARRAY".equals(target.valueType)) {
            List<?> curArr = currentVal instanceof List ? (List<?>) currentVal : Collections.emptyList();
            List<?> propArr = (List<?>) proposedVal;
            boolean hasCurAny = false;
            boolean hasNewFill = false;
            boolean hasOverwrite = false;
            for (int i = 0; i < 12; i++) {
                Double cv = i < curArr.size() ? SurveyTemplateRegistry.toDouble(curArr.get(i)) : null;
                Double pv = i < propArr.size() ? SurveyTemplateRegistry.toDouble(propArr.get(i)) : null;
                if (cv != null) hasCurAny = true;
                if (pv != null) {
                    if (cv == null) hasNewFill = true;
                    else if (!numbersRoughlyEqual(cv, pv)) hasOverwrite = true;
                }
            }
            if (!hasNewFill && !hasOverwrite) {
                p.setAction("SAME");
                p.setDefaultChecked(false);
            } else if (!hasCurAny || (hasNewFill && !hasOverwrite)) {
                p.setAction("FILL");
                p.setDefaultChecked(conf >= 0.6);
            } else {
                p.setAction("OVERWRITE");
                p.setDefaultChecked(false);
            }
            return;
        }

        if (isEmptyValue(currentVal)) {
            p.setAction("FILL");
            p.setDefaultChecked(conf >= 0.6);
        } else if (valuesRoughlyEqual(currentVal, proposedVal)) {
            p.setAction("SAME");
            p.setDefaultChecked(false);
        } else {
            p.setAction("OVERWRITE");
            p.setDefaultChecked(false);
        }
    }

    private String formatDisplay(ParsedTarget target, Object val) {
        if (isEmptyValue(val)) return "（空）";
        if ("TABLE_LIST".equals(target.valueType)) {
            List<Map<String, Object>> rows = SurveyTemplateRegistry.asListOfMap(val);
            if ("heating.buildings".equals(target.key) && isAllBlankPlaceholderBuildings(rows)) {
                return "（仅默认空白占位行 " + rows.size() + " 条）";
            }
            List<String> names = new ArrayList<>();
            for (int i = 0; i < Math.min(3, rows.size()); i++) {
                Map<String, Object> r = rows.get(i);
                Object nm = r.getOrDefault("name", r.getOrDefault("area", r.getOrDefault("model", r.getOrDefault("lampType", r.getOrDefault("usageType", "项")))));
                names.add(String.valueOf(nm));
            }
            return rows.size() + " 条明细" + (names.isEmpty() ? "" : "（" + String.join("、", names) + (rows.size() > 3 ? " 等" : "") + "）");
        }
        if ("STRING_LIST".equals(target.valueType)) {
            return String.join("、", toStrList(val));
        }
        if ("MONTHLY_ARRAY".equals(target.valueType)) {
            List<?> arr = (List<?>) val;
            List<String> parts = new ArrayList<>();
            for (int i = 0; i < Math.min(12, arr.size()); i++) {
                Double d = SurveyTemplateRegistry.toDouble(arr.get(i));
                if (d != null) parts.add((i + 1) + "月:" + stripTrailingZeros(d));
            }
            if (parts.isEmpty()) return "（空）";
            String suffix = target.unit.isEmpty() ? "" : " " + target.unit;
            return "已含 " + parts.size() + " 个月" + suffix + "（" + String.join("，", parts.subList(0, Math.min(4, parts.size()))) + (parts.size() > 4 ? " ..." : "") + "）";
        }
        if (val instanceof Boolean) {
            return ((Boolean) val) ? "是" : "否";
        }
        if (val instanceof Number) {
            return stripTrailingZeros(((Number) val).doubleValue()) + (target.unit.isEmpty() ? "" : " " + target.unit);
        }
        return String.valueOf(val) + (target.unit.isEmpty() || String.valueOf(val).contains(target.unit) ? "" : " " + target.unit);
    }

    public boolean isAllBlankPlaceholderBuildings(List<Map<String, Object>> buildings) {
        if (buildings == null || buildings.isEmpty()) {
            return true;
        }
        for (Map<String, Object> b : buildings) {
            if (b.get("areaM2") != null || b.get("floors") != null || b.get("buildYear") != null || b.get("pipeLengthM") != null) {
                return false;
            }
        }
        return true;
    }

    private List<Map<String, Object>> mergeTableRows(
            List<Map<String, Object>> existing,
            List<Map<String, Object>> incoming,
            String dedupKey) {
        List<Map<String, Object>> out = deepCopyListOfMap(existing);
        if (dedupKey == null || dedupKey.isEmpty()) {
            out.addAll(deepCopyListOfMap(incoming));
            return out;
        }
        Map<String, Map<String, Object>> index = new HashMap<>();
        for (Map<String, Object> r : out) {
            String k = normalizeRowKey(r.get(dedupKey));
            if (!k.isEmpty()) index.put(k, r);
        }
        for (Map<String, Object> inc : incoming) {
            String k = normalizeRowKey(inc.get(dedupKey));
            Map<String, Object> target = !k.isEmpty() ? index.get(k) : null;
            if (target != null) {
                for (Map.Entry<String, Object> e : inc.entrySet()) {
                    if (!isEmptyValue(e.getValue())) {
                        target.put(e.getKey(), e.getValue());
                    }
                }
            } else {
                Map<String, Object> copy = new LinkedHashMap<>(inc);
                out.add(copy);
                if (!k.isEmpty()) index.put(k, copy);
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private void ensureBillYear(Map<String, Object> data, String section, Integer year) {
        if (year == null) return;
        Map<String, Object> sec = SurveyTemplateRegistry.asMap(data.get(section));
        TreeSet<Integer> yrs = new TreeSet<>(SurveyTemplateRegistry.getDefaultBillYears());
        Object existing = sec.get("billYears");
        if (existing instanceof List) {
            for (Object o : (List<?>) existing) {
                Integer y = SurveyTemplateRegistry.toInt(o);
                if (y != null) yrs.add(y);
            }
        }
        yrs.add(year);
        sec.put("billYears", new ArrayList<>(yrs));
        data.put(section, sec);
    }

    private void autoRollupAnnualIfEmpty(
            Map<String, Object> data,
            String section,
            String monthlyMapKey,
            Integer year,
            List<Double> mergedMonths) {
        if (year == null || monthlyMapKey == null) return;
        String annualKey = monthlyMapKey.replace("monthly", "annual");
        Map<String, Object> sec = SurveyTemplateRegistry.asMap(data.get(section));
        Map<String, Object> annualMap = new LinkedHashMap<>(SurveyTemplateRegistry.asMap(sec.get(annualKey)));
        String yk = String.valueOf(year);
        if (SurveyTemplateRegistry.toDouble(annualMap.get(yk)) != null) {
            return;
        }
        double sum = 0.0;
        int cnt = 0;
        for (Double d : mergedMonths) {
            if (d != null) {
                sum += d;
                cnt++;
            }
        }
        if (cnt > 0) {
            annualMap.put(yk, round4(sum));
            sec.put(annualKey, annualMap);
            data.put(section, sec);
        }
    }

    @SuppressWarnings("unchecked")
    private Object readValueAtPath(Map<String, Object> root, String dotPath) {
        String[] parts = dotPath.split("\\.");
        Object cur = root;
        for (String p : parts) {
            if (cur instanceof Map) {
                cur = ((Map<String, Object>) cur).get(p);
            } else {
                return null;
            }
        }
        return cur;
    }

    @SuppressWarnings("unchecked")
    private void writeValueAtPath(Map<String, Object> root, String dotPath, Object val) {
        String[] parts = dotPath.split("\\.");
        Map<String, Object> cur = root;
        for (int i = 0; i < parts.length - 1; i++) {
            Object next = cur.get(parts[i]);
            if (!(next instanceof Map)) {
                Map<String, Object> created = new LinkedHashMap<>();
                cur.put(parts[i], created);
                cur = created;
            } else {
                cur = (Map<String, Object>) next;
            }
        }
        cur.put(parts[parts.length - 1], val);
    }

    private Double parseFlexibleNumber(Object v, StringBuilder unitOut) {
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).doubleValue();
        String s = String.valueOf(v).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        Matcher m = NUM_WITH_UNIT_PATTERN.matcher(s);
        if (m.matches()) {
            try {
                double d = Double.parseDouble(m.group(1).replace(",", ""));
                if (unitOut != null && m.group(2) != null && !m.group(2).isEmpty()) {
                    unitOut.append(m.group(2));
                }
                return Double.isFinite(d) ? d : null;
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private Boolean parseBoolean(Object v) {
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).intValue() != 0;
        String s = String.valueOf(v).trim().toLowerCase(Locale.ROOT);
        if (Arrays.asList("true", "1", "yes", "是", "有", "开启").contains(s)) return Boolean.TRUE;
        if (Arrays.asList("false", "0", "no", "否", "无", "关闭").contains(s)) return Boolean.FALSE;
        return null;
    }

    private boolean isEmptyValue(Object v) {
        if (v == null) return true;
        if (v instanceof String) return ((String) v).trim().isEmpty();
        if (v instanceof List) {
            List<?> l = (List<?>) v;
            if (l.isEmpty()) return true;
            for (Object item : l) {
                if (!isEmptyValue(item)) return false;
            }
            return true;
        }
        return false;
    }

    private boolean valuesRoughlyEqual(Object a, Object b) {
        Double na = SurveyTemplateRegistry.toDouble(a);
        Double nb = SurveyTemplateRegistry.toDouble(b);
        if (na != null && nb != null) {
            return numbersRoughlyEqual(na, nb);
        }
        return Objects.equals(String.valueOf(a).trim(), String.valueOf(b).trim());
    }

    private boolean numbersRoughlyEqual(double a, double b) {
        double eps = Math.max(1e-4, Math.abs(b) * 1e-4);
        return Math.abs(a - b) <= eps;
    }

    private boolean isNumericTableCol(String col) {
        return Arrays.asList("capacityKva", "count", "areaM2", "floors", "floorHeightM", "buildYear",
                "energyStandardPct", "radiatorReplaceYear", "targetTempC", "pipeLengthM", "heightM",
                "powerKw", "dailyHours", "coolingCapKw", "serviceYears", "waterFlowTph").contains(col);
    }

    private boolean isIntTableCol(String col) {
        return Arrays.asList("count", "floors", "buildYear", "energyStandardPct", "radiatorReplaceYear", "serviceYears").contains(col);
    }

    private double roundSmart(double v, String unit) {
        if ("万元".equals(unit) || "万元/年".equals(unit) || "元/kWh".equals(unit) || "kW".equals(unit)) {
            return round4(v);
        }
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private double round4(double v) {
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    private double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private String stripTrailingZeros(double v) {
        return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
    }

    private double clampConfidence(Double raw) {
        if (raw == null || !Double.isFinite(raw)) return 0.7;
        return Math.max(0.0, Math.min(1.0, raw));
    }

    private void appendNote(StringBuilder sb, String note) {
        if (sb == null || note == null || note.isEmpty()) return;
        if (sb.length() > 0) sb.append("；");
        sb.append(note);
    }

    private String normalizeRowKey(Object v) {
        return v == null ? "" : String.valueOf(v).trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    private List<String> toStrList(Object v) {
        if (!(v instanceof List)) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        for (Object o : (List<?>) v) {
            String s = SurveyTemplateRegistry.str(o);
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private Set<String> normalizeFocusSections(List<String> raw) {
        if (raw == null || raw.isEmpty()) return Collections.emptySet();
        Set<String> out = new LinkedHashSet<>();
        for (String s : raw) {
            if (s != null && KNOWN_SECTIONS.contains(s.trim())) {
                out.add(s.trim());
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> deepCopyMap(Map<String, Object> src) {
        Map<String, Object> copy = new LinkedHashMap<>();
        if (src == null) return copy;
        for (Map.Entry<String, Object> e : src.entrySet()) {
            Object v = e.getValue();
            if (v instanceof Map) {
                copy.put(e.getKey(), deepCopyMap((Map<String, Object>) v));
            } else if (v instanceof List) {
                List<Object> lCopy = new ArrayList<>();
                for (Object item : (List<?>) v) {
                    if (item instanceof Map) {
                        lCopy.add(deepCopyMap((Map<String, Object>) item));
                    } else {
                        lCopy.add(item);
                    }
                }
                copy.put(e.getKey(), lCopy);
            } else {
                copy.put(e.getKey(), v);
            }
        }
        return copy;
    }

    private List<Map<String, Object>> deepCopyListOfMap(List<Map<String, Object>> src) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (src == null) return out;
        for (Map<String, Object> m : src) {
            out.add(deepCopyMap(m));
        }
        return out;
    }
}
