package com.ruoyi.loadsim.survey.service;

import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.ConflictItemDto;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 收资表确定性工程逻辑矛盾体检器（Layer 1，零 Token、即时可运行）：
 * 涵盖面积关系、学校人数逻辑、电价/单价单位量级异常、变压器满负荷小时数、
 * 分时电价倒挂、单方能耗、逐月与年度账单偏差、开关矛盾及寒暑假区间校验。
 */
@Component
public class SurveyConflictValidator {

    private static final Pattern FULL_DATE_PATTERN = Pattern.compile("^(\\d{4})-(\\d{1,2})-(\\d{1,2})$");
    private static final Pattern MMDD_PATTERN = Pattern.compile("^(\\d{1,2})-(\\d{1,2})$");

    public List<ConflictItemDto> validate(String templateType, Map<String, Object> rawSurveyData) {
        String tpl = SurveyTemplateRegistry.normalizeTemplateType(templateType);
        Map<String, Object> data = SurveyTemplateRegistry.mergeWithDefaults(tpl, rawSurveyData, "");
        Map<String, Object> calc = SurveyTemplateRegistry.computeCompletenessAndMetrics(tpl, data, 0);
        Map<String, Object> metrics = SurveyTemplateRegistry.asMap(calc.get("metrics"));

        Map<String, Object> general = SurveyTemplateRegistry.asMap(data.get("general"));
        Map<String, Object> elec = SurveyTemplateRegistry.asMap(data.get("electricity"));
        Map<String, Object> gas = SurveyTemplateRegistry.asMap(data.get("gas"));
        Map<String, Object> water = SurveyTemplateRegistry.asMap(data.get("water"));
        Map<String, Object> heating = SurveyTemplateRegistry.asMap(data.get("heating"));
        Map<String, Object> hotWater = SurveyTemplateRegistry.asMap(data.get("hotWater"));

        List<ConflictItemDto> list = new ArrayList<>();
        int seq = 1;

        Double buildingArea = toPos(general.get("buildingAreaM2"));
        Double roofArea = toPos(general.get("roofAreaM2"));
        Double heatingArea = toPos(heating.get("heatingAreaM2"));
        Double buildingsAreaSum = toPos(metrics.get("buildingsAreaSumM2"));

        // 1. 供暖面积 > 建筑面积 × 1.05
        if (buildingArea != null && heatingArea != null && heatingArea > buildingArea * 1.05) {
            list.add(ruleConflict(seq++, "HIGH", "heating", "供暖面积大于总建筑面积",
                    String.format("填报供暖面积 %.2f ㎡ 超过了总建筑面积 %.2f ㎡ 的 105%%，疑似口径混用（如含折算超高面积、外围院落或单位误填）。", heatingArea, buildingArea),
                    "请核实供暖收费面积与总建筑面积是否同一范围，超高折算面积应填在“层高超3米建筑面积”中由系统自动累加。",
                    Arrays.asList("heating.heatingAreaM2", "general.buildingAreaM2")));
        }

        // 2. 屋顶面积 > 建筑面积 × 1.05
        if (buildingArea != null && roofArea != null && roofArea > buildingArea * 1.05) {
            String sev = roofArea > buildingArea * 1.5 ? "HIGH" : "MEDIUM";
            list.add(ruleConflict(seq++, sev, "general", "屋顶面积大于总建筑面积",
                    String.format("填报屋顶面积 %.2f ㎡ 超过了总建筑面积 %.2f ㎡ 的 105%%。", roofArea, buildingArea),
                    "请核实屋顶面积是否误填为占地总面积或把单栋/多栋口径弄反。",
                    Arrays.asList("general.roofAreaM2", "general.buildingAreaM2")));
        }

        // 3. 分栋建筑面积之和与总建筑面积偏差 > 20%
        if (buildingArea != null && buildingsAreaSum != null) {
            double ratio = Math.abs(buildingsAreaSum - buildingArea) / buildingArea;
            if (ratio > 0.20) {
                list.add(ruleConflict(seq++, "MEDIUM", "heating", "分栋面积合计与总建筑面积偏差较大",
                        String.format("分栋建筑清单面积合计 %.2f ㎡，与总建筑面积 %.2f ㎡ 偏差 %.1f%%（超过 20%%）。",
                                buildingsAreaSum, buildingArea, ratio * 100.0),
                        "请检查是否有楼栋漏录、重复录入或未核定各栋实测建筑面积。",
                        Arrays.asList("heating.buildings", "general.buildingAreaM2")));
            }
        }

        // 4. 学校住校生人数 > 在校学生总数
        if (SurveyTemplateRegistry.TPL_SCHOOL.equals(tpl)) {
            Integer students = SurveyTemplateRegistry.toInt(general.get("studentCount"));
            Integer boarders = SurveyTemplateRegistry.toInt(general.get("boardingStudentCount"));
            if (students != null && boarders != null && students > 0 && boarders > students) {
                list.add(ruleConflict(seq++, "HIGH", "general", "住校生人数大于在校学生总数",
                        String.format("住校生人数（%d 人）超过在校学生总数（%d 人）。", boarders, students),
                        "请向学校核实住校生与全校在校生口径是否填反。",
                        Arrays.asList("general.boardingStudentCount", "general.studentCount")));
            }
        }

        // 5. 年度电费(万元) 与 用电量(万kWh) 反算均价异常（重点捕捉 元/万元、kWh/万kWh 错误）
        Map<String, Object> elecFees = SurveyTemplateRegistry.asMap(elec.get("annualFees"));
        Map<String, Object> elecKwhs = SurveyTemplateRegistry.asMap(elec.get("annualKwhs"));
        Set<String> elecYears = new TreeSet<>(elecFees.keySet());
        elecYears.addAll(elecKwhs.keySet());
        for (String y : elecYears) {
            Double feeWan = toPos(elecFees.get(y));
            Double kwhWan = toPos(elecKwhs.get(y));
            if (feeWan != null && kwhWan != null) {
                double avgPrice = feeWan / kwhWan; // 万元 / 万kWh == 元/kWh
                if (avgPrice < 0.25 || avgPrice > 1.80) {
                    list.add(ruleConflict(seq++, "HIGH", "electricity", y + "年电费均价超出合理范围",
                            String.format("%s 年电费 %.4f 万元 / 用电量 %.2f 万kWh 反算平均电价为 %.4f 元/kWh（正常通常在 0.25~1.80 元/kWh 之间）。",
                                    y, feeWan, kwhWan, avgPrice),
                            "极可能存在单位误填（如将“元”误作“万元”或“kWh”误作“万kWh”），请核对原始电费账单。",
                            Arrays.asList("electricity.annualFees." + y, "electricity.annualKwhs." + y)));
                }
            }
        }

        // 6. 在用变压器容量(kVA) 与最近年度用电量(万kWh) 反算等效满负荷利用小时数
        Double activeKva = toPos(metrics.get("activeTransformerKva"));
        Double latestElecKwhWan = toPos(metrics.get("latestElecKwhWan"));
        if (activeKva != null && latestElecKwhWan != null) {
            double equivHours = (latestElecKwhWan * 10000.0) / activeKva;
            if (equivHours > 8760.0) {
                list.add(ruleConflict(seq++, "HIGH", "electricity", "变压器等效满负荷小时数超过 8760 小时",
                        String.format("在用变压器 %.0f kVA 与年度用电量 %.2f 万kWh 反算等效满负荷小时数达 %.0f h/年（物理上限 8760 h/年）。",
                                activeKva, latestElecKwhWan, equivHours),
                        "请核查是否漏录变压器台数/容量，或年度用电量单位是否多乘了 10000。",
                        Arrays.asList("electricity.transformers", "electricity.annualKwhs")));
            } else if (equivHours < 150.0) {
                list.add(ruleConflict(seq++, "MEDIUM", "electricity", "变压器等效满负荷小时数偏低",
                        String.format("在用变压器 %.0f kVA 与年度用电量 %.2f 万kWh 反算等效满负荷小时数仅 %.0f h/年（低于 150 h/年）。",
                                activeKva, latestElecKwhWan, equivHours),
                        "请核查是否误将“kWh”填成“万kWh”，或现场变压器存在大马拉小车/部分停运情况。",
                        Arrays.asList("electricity.transformers", "electricity.annualKwhs")));
            }
        }

        // 7. 分时电价高低倒挂
        Double tip = toPos(elec.get("tipPrice"));
        Double peak = toPos(elec.get("peakPrice"));
        Double flat = toPos(elec.get("flatPrice"));
        Double valley = toPos(elec.get("valleyPrice"));
        if (tip != null && peak != null && tip < peak) {
            list.add(ruleConflict(seq++, "HIGH", "electricity", "尖峰电价低于高峰电价",
                    String.format("尖峰电价 %.4f 元/kWh 低于高峰电价 %.4f 元/kWh。", tip, peak),
                    "请核对电价执行表中的尖/峰/平/谷时段电价是否填串列。",
                    Arrays.asList("electricity.tipPrice", "electricity.peakPrice")));
        }
        if (peak != null && flat != null && peak < flat) {
            list.add(ruleConflict(seq++, "HIGH", "electricity", "高峰电价低于平段电价",
                    String.format("高峰电价 %.4f 元/kWh 低于平段电价 %.4f 元/kWh。", peak, flat),
                    "请核对电网代理购电价或账单分时单价。",
                    Arrays.asList("electricity.peakPrice", "electricity.flatPrice")));
        }
        if (flat != null && valley != null && flat < valley) {
            list.add(ruleConflict(seq++, "HIGH", "electricity", "平段电价低于低谷电价",
                    String.format("平段电价 %.4f 元/kWh 低于低谷电价 %.4f 元/kWh。", flat, valley),
                    "请核对电价执行表中的平/谷电价是否填反。",
                    Arrays.asList("electricity.flatPrice", "electricity.valleyPrice")));
        }

        // 8. 单方年总能耗费用异常（< 5 或 > 500 元/㎡·年）
        Double feePerM2 = toPos(metrics.get("feePerM2Yuan"));
        if (feePerM2 != null && (feePerM2 < 5.0 || feePerM2 > 500.0)) {
            list.add(ruleConflict(seq++, "MEDIUM", "electricity", "单方年总能耗费用偏离常规区间",
                    String.format("折算单方年总能耗费用为 %.2f 元/㎡·年（常规公共建筑多在 5~500 元/㎡·年之间）。", feePerM2),
                    "请核实建筑面积与年度水电气暖费用单位（万元）是否匹配。",
                    Arrays.asList("general.buildingAreaM2", "electricity.annualFees")));
        }

        // 9. 供暖单价异常及年度供暖费交叉校核
        Double heatPrice = toPos(heating.get("unitPrice"));
        if (heatPrice != null && (heatPrice < 5.0 || heatPrice > 120.0)) {
            list.add(ruleConflict(seq++, "MEDIUM", "heating", "供暖单价超出常规区间",
                    String.format("当前供暖单价 %.2f 元/㎡/供暖季，偏离常见集中供暖范围（5~120 元/㎡/季）。", heatPrice),
                    "若为自备燃气/燃煤锅炉，建议在单价备注中说明能源单价而非面积单价。",
                    Collections.singletonList("heating.unitPrice")));
        }
        Double latestHeatFeeWan = toPos(metrics.get("latestHeatingFeeWan"));
        if (heatingArea != null && heatPrice != null && latestHeatFeeWan != null
                && heatPrice >= 5.0 && heatPrice <= 120.0) {
            double expectedWan = (heatingArea * heatPrice) / 10000.0;
            if (expectedWan > 0) {
                double diffRatio = Math.abs(latestHeatFeeWan - expectedWan) / expectedWan;
                if (diffRatio > 0.40) {
                    list.add(ruleConflict(seq++, "MEDIUM", "heating", "年度供暖费与“面积×单价”估算偏差较大",
                            String.format("实际供暖费 %.2f 万元，按 %.0f ㎡ × %.2f 元/㎡ 理论估算为 %.2f 万元，偏差 %.1f%%（超 40%%）。",
                                    latestHeatFeeWan, heatingArea, heatPrice, expectedWan, diffRatio * 100.0),
                            "请核实是否存在超高折算收费、停暖减免、多缴/欠缴跨年入账或供暖面积口径差异。",
                            Arrays.asList("heating.annualFees", "heating.heatingAreaM2", "heating.unitPrice")));
                }
            }
        }

        // 10. 逐月账单（已填>=10个月）之和与年度总计偏差 > 15%
        seq = checkMonthlyVsAnnual(list, seq, "electricity", "电费(万元)", elec, "annualFees", "monthlyFees");
        seq = checkMonthlyVsAnnual(list, seq, "electricity", "用电量(万kWh)", elec, "annualKwhs", "monthlyKwhs");
        seq = checkMonthlyVsAnnual(list, seq, "water", "水费(万元)", water, "annualFees", "monthlyFees");
        seq = checkMonthlyVsAnnual(list, seq, "water", "用水量(万t)", water, "annualTons", "monthlyTons");

        // 11. 开关标记矛盾
        if (Boolean.FALSE.equals(gas.get("hasGas"))) {
            boolean hasGasFee = hasAnyPositiveValue(SurveyTemplateRegistry.asMap(gas.get("annualFees")));
            boolean hasGasVol = hasAnyPositiveValue(SurveyTemplateRegistry.asMap(gas.get("annualVolumes")));
            if (hasGasFee || hasGasVol) {
                list.add(ruleConflict(seq++, "LOW", "gas", "“无燃气”开关与燃气账单数据矛盾",
                        "已标记当前项目无天然气供应，但仍填有年度燃气费或用气量数据。",
                        "若实际有用气请打开燃气开关，否则请清空历史燃气费用避免误计入总能耗。",
                        Arrays.asList("gas.hasGas", "gas.annualFees")));
            }
        }
        if (Boolean.FALSE.equals(hotWater.get("enabled"))) {
            Double hwTons = toPos(hotWater.get("annualTons"));
            List<Map<String, Object>> hwEquips = SurveyTemplateRegistry.asListOfMap(hotWater.get("equipments"));
            if (hwTons != null || !hwEquips.isEmpty()) {
                list.add(ruleConflict(seq++, "LOW", "hotWater", "“无生活热水”开关与热水明细矛盾",
                        "当前已关闭生活热水供应开关，但表单中仍存在年供水吨数或热水设备台账。",
                        "请打开“供应生活热水”开关以完整展示和核算热水设备。",
                        Arrays.asList("hotWater.enabled", "hotWater.annualTons")));
            }
        }

        // 12. 学校寒暑假完整性与时长合理性校验
        if (SurveyTemplateRegistry.TPL_SCHOOL.equals(tpl)) {
            seq = checkVacationPair(list, seq, "寒假",
                    SurveyTemplateRegistry.str(general.get("winterVacationStart")),
                    SurveyTemplateRegistry.str(general.get("winterVacationEnd")),
                    90,
                    Arrays.asList("general.winterVacationStart", "general.winterVacationEnd"));
            seq = checkVacationPair(list, seq, "暑假",
                    SurveyTemplateRegistry.str(general.get("summerVacationStart")),
                    SurveyTemplateRegistry.str(general.get("summerVacationEnd")),
                    120,
                    Arrays.asList("general.summerVacationStart", "general.summerVacationEnd"));
        }

        return list;
    }

    private int checkMonthlyVsAnnual(
            List<ConflictItemDto> out,
            int seq,
            String sectionKey,
            String label,
            Map<String, Object> sec,
            String annualKey,
            String monthlyKey) {
        Map<String, Object> annualMap = SurveyTemplateRegistry.asMap(sec.get(annualKey));
        Map<String, Object> monthlyMap = SurveyTemplateRegistry.asMap(sec.get(monthlyKey));
        for (Map.Entry<String, Object> e : monthlyMap.entrySet()) {
            String y = e.getKey();
            Double annualVal = toPos(annualMap.get(y));
            if (annualVal == null || !(e.getValue() instanceof List)) {
                continue;
            }
            List<?> arr = (List<?>) e.getValue();
            int filled = 0;
            double sum = 0.0;
            for (int i = 0; i < Math.min(12, arr.size()); i++) {
                Double m = SurveyTemplateRegistry.toDouble(arr.get(i));
                if (m != null) {
                    filled++;
                    sum += m;
                }
            }
            if (filled >= 10 && sum > 0) {
                double ratio = Math.abs(sum - annualVal) / annualVal;
                if (ratio > 0.15) {
                    out.add(ruleConflict(seq++, "MEDIUM", sectionKey, y + "年逐月" + label + "汇总与年度总计不一致",
                            String.format("%s 年已填 %d 个月逐月之和为 %.3f，与填报年度值 %.3f 偏差 %.1f%%（超 15%%）。",
                                    y, filled, sum, annualVal, ratio * 100.0),
                            "可使用表单内的“按逐月重新汇总”按钮，或核查是否有漏月/重复抄录。",
                            Arrays.asList(sectionKey + "." + annualKey + "." + y, sectionKey + "." + monthlyKey + "." + y)));
                }
            }
        }
        return seq;
    }

    private int checkVacationPair(
            List<ConflictItemDto> out,
            int seq,
            String name,
            String startStr,
            String endStr,
            int maxDays,
            List<String> keys) {
        boolean hasS = !startStr.isEmpty();
        boolean hasE = !endStr.isEmpty();
        if (hasS != hasE) {
            out.add(ruleConflict(seq++, "MEDIUM", "general", name + "起止日期不完整",
                    name + "仅填写了" + (hasS ? "开始日期" : "结束日期") + "，缺少另一侧日期。",
                    "请补齐" + name + "完整起止日期，以便自动同步至项目工作日历。",
                    keys));
            return seq;
        }
        if (!hasS) {
            return seq;
        }
        LocalDate s = parseFlexibleDate(startStr, 2026);
        LocalDate e = parseFlexibleDate(endStr, 2026);
        if (s != null && e != null) {
            long days;
            if (FULL_DATE_PATTERN.matcher(startStr).matches() && FULL_DATE_PATTERN.matcher(endStr).matches()) {
                days = ChronoUnit.DAYS.between(s, e) + 1;
                if (days <= 0) {
                    out.add(ruleConflict(seq++, "MEDIUM", "general", name + "起止日期倒挂",
                            String.format("%s开始日期（%s）晚于结束日期（%s）。", name, startStr, endStr),
                            "请检查年份或月份是否填错。",
                            keys));
                    return seq;
                }
            } else {
                LocalDate endAdj = e.isBefore(s) ? e.plusYears(1) : e;
                days = ChronoUnit.DAYS.between(s, endAdj) + 1;
            }
            if (days > maxDays) {
                out.add(ruleConflict(seq++, "MEDIUM", "general", name + "天数异常偏长",
                        String.format("%s起止（%s ~ %s）合计约 %d 天，超过常见上限 %d 天。", name, startStr, endStr, days, maxDays),
                        "请核对起止年份/月份是否正确。",
                        keys));
            }
        }
        return seq;
    }

    private LocalDate parseFlexibleDate(String s, int defaultYear) {
        try {
            Matcher full = FULL_DATE_PATTERN.matcher(s.trim());
            if (full.matches()) {
                return LocalDate.of(Integer.parseInt(full.group(1)), Integer.parseInt(full.group(2)), Integer.parseInt(full.group(3)));
            }
            Matcher md = MMDD_PATTERN.matcher(s.trim());
            if (md.matches()) {
                return LocalDate.of(defaultYear, Integer.parseInt(md.group(1)), Integer.parseInt(md.group(2)));
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private boolean hasAnyPositiveValue(Map<String, Object> m) {
        for (Object v : m.values()) {
            if (toPos(v) != null) {
                return true;
            }
        }
        return false;
    }

    private Double toPos(Object o) {
        Double d = SurveyTemplateRegistry.toDouble(o);
        return (d != null && d > 0) ? d : null;
    }

    private ConflictItemDto ruleConflict(
            int seq,
            String severity,
            String sectionKey,
            String title,
            String message,
            String suggestion,
            List<String> keys) {
        ConflictItemDto c = new ConflictItemDto();
        c.setId("rule-" + seq);
        c.setSeverity(severity);
        c.setSource("RULE");
        c.setSectionKey(sectionKey);
        c.setTitle(title);
        c.setMessage(message);
        c.setSuggestion(suggestion);
        c.setRelatedFieldKeys(keys != null ? new ArrayList<>(keys) : new ArrayList<>());
        return c;
    }
}
