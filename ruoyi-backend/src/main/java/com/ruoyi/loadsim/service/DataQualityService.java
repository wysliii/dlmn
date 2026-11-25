package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.LoadAggregatedData;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadQualityIssue;
import com.ruoyi.loadsim.mapper.LoadAggregatedDataMapper;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.mapper.LoadQualityIssueMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 电力负荷数据质量检查与异常日处置服务
 * 支持 R1~R7 自动检出、寒暑假连续低负荷识别、自动剔除与人工处置（保留/剔除/典型日修复/标为寒暑假）
 */
@Service
public class DataQualityService {

    private final LoadAggregatedDataMapper aggregatedDataMapper;
    private final LoadQualityIssueMapper issueMapper;
    private final CalendarService calendarService;
    private final LoadProjectMapper projectMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    public DataQualityService(
            LoadAggregatedDataMapper aggregatedDataMapper,
            LoadQualityIssueMapper issueMapper,
            CalendarService calendarService,
            LoadProjectMapper projectMapper) {
        this.aggregatedDataMapper = aggregatedDataMapper;
        this.issueMapper = issueMapper;
        this.calendarService = calendarService;
        this.projectMapper = projectMapper;
    }

    private String resolveSceneType(Long pid) {
        if (pid == null || projectMapper == null) {
            return "GENERAL";
        }
        LoadProject proj = projectMapper.selectById(pid);
        if (proj == null || proj.getSceneType() == null || proj.getSceneType().trim().isEmpty()) {
            return "GENERAL";
        }
        return proj.getSceneType().trim().toUpperCase();
    }

    /**
     * 对指定项目执行全量数据质量扫描
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> scanProjectQuality(Long projectId, boolean autoExcludeHighSeverity) {
        Long pid = projectId != null ? projectId : 1L;
        List<LoadAggregatedData> allAgg = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid)
                        .orderByAsc(LoadAggregatedData::getDataDate, LoadAggregatedData::getHourIndex));

        if (allAgg.isEmpty()) {
            issueMapper.delete(new LambdaQueryWrapper<LoadQualityIssue>().eq(LoadQualityIssue::getProjectId, pid));
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("projectId", pid);
            empty.put("scannedDays", 0);
            empty.put("issueCount", 0);
            return empty;
        }

        // 记录已人工明确处置过的日期（KEPT / EXCLUDED / FIXED），避免重复扫描覆盖人工决定
        List<LoadQualityIssue> existingIssues = issueMapper.selectList(
                new LambdaQueryWrapper<LoadQualityIssue>().eq(LoadQualityIssue::getProjectId, pid));
        Set<LocalDate> manuallyHandledDates = new HashSet<>();
        for (LoadQualityIssue issue : existingIssues) {
            if (issue.getDataDate() != null && ("KEPT".equals(issue.getStatus())
                    || "EXCLUDED".equals(issue.getStatus())
                    || "FIXED".equals(issue.getStatus()))) {
                manuallyHandledDates.add(issue.getDataDate());
            }
        }

        // 清除待核查/自动剔除/项目级告警，保留人工已处置历史
        issueMapper.delete(new LambdaQueryWrapper<LoadQualityIssue>()
                .eq(LoadQualityIssue::getProjectId, pid)
                .in(LoadQualityIssue::getStatus, Arrays.asList("PENDING", "AUTO_EXCLUDED", "INFO")));

        Map<LocalDate, List<LoadAggregatedData>> byDate = allAgg.stream()
                .collect(Collectors.groupingBy(LoadAggregatedData::getDataDate, TreeMap::new, Collectors.toList()));

        Map<Integer, Map<LocalDate, String>> calCache = new HashMap<>();
        String sceneType = resolveSceneType(pid);

        // 计算每日统计指标（按表计覆盖数 sourceTableCount 分组基线，避免多表项目“双表日”相对“单表日”误报数量级突变）
        Map<LocalDate, DayMetrics> metricsMap = new TreeMap<>();
        Map<Integer, List<Double>> energiesByTableCount = new HashMap<>();
        List<Double> completeEnergies = new ArrayList<>();
        List<Double> workdayEnergies = new ArrayList<>();

        for (Map.Entry<LocalDate, List<LoadAggregatedData>> entry : byDate.entrySet()) {
            LocalDate date = entry.getKey();
            List<LoadAggregatedData> hours = entry.getValue();
            Map<LocalDate, String> calMap = calCache.computeIfAbsent(
                    date.getYear(), y -> calendarService.ensureAndGetYearCalendarMap(pid, y));
            String dayType = calMap.getOrDefault(date, "WORKDAY");

            DayMetrics m = computeDayMetrics(date, dayType, hours);
            metricsMap.put(date, m);
            if (m.hourCount >= 24 && m.negativeCount == 0 && m.dailyEnergy > 0) {
                completeEnergies.add(m.dailyEnergy);
                energiesByTableCount.computeIfAbsent(m.tableCount, k -> new ArrayList<>()).add(m.dailyEnergy);
                if ("WORKDAY".equals(dayType)) {
                    workdayEnergies.add(m.dailyEnergy);
                }
            }
        }

        double globalMedianEnergy = median(completeEnergies);
        double workdayMedian = workdayEnergies.isEmpty() ? globalMedianEnergy : median(workdayEnergies);

        // 识别连续低负荷时段（潜在寒暑假/停运期：连续>=5天日用电量 < 工作日中位数 45%）
        Set<LocalDate> lowLoadStreakDates = detectLowLoadStreaks(metricsMap, workdayMedian);

        Date now = new Date();
        int newIssues = 0;

        for (DayMetrics m : metricsMap.values()) {
            boolean isManual = manuallyHandledDates.contains(m.date) || "手工录入".equals(m.sampleMode);
            List<DetectedRule> rules = new ArrayList<>();

            // R1: 小时不完整 (<20小时判严重缺失 HIGH；20~23小时判轻度缺测 INFO，保留并在模拟时线性插值修复)
            if (m.hourCount < 20) {
                rules.add(new DetectedRule("R1_INCOMPLETE", "HIGH",
                        String.format("当日仅包含 %d/24 小时采样数据，缺测严重（超过4小时）", m.hourCount)));
            } else if (m.hourCount < 24) {
                rules.add(new DetectedRule("R1_INCOMPLETE", "INFO",
                        String.format("当日包含 %d/24 小时采样数据，轻度缺测，建模时将自动线性插值修复", m.hourCount)));
            }
            // R6: 负值或僵死值/全零（连续>=16小时完全相同才判为表计卡死）
            if (m.negativeCount > 0 || m.maxConsecutiveSame >= 16 || (m.dailyEnergy <= 0 && m.hourCount >= 24)) {
                rules.add(new DetectedRule("R6_STUCK_OR_NEGATIVE", "HIGH",
                        String.format("存在异常功率值（负值点数=%d，连续相同点数=%d，日总量=%s Wh）",
                                m.negativeCount, m.maxConsecutiveSame, formatPower(m.dailyEnergy))));
            }
            List<Double> groupEnergies = energiesByTableCount.getOrDefault(m.tableCount, completeEnergies);
            double medianEnergy = groupEnergies.size() >= 3 ? median(groupEnergies) : globalMedianEnergy;
            double madEnergy = mad(groupEnergies.size() >= 3 ? groupEnergies : completeEnergies, medianEnergy);

            // R3: 数量级突变 (>3.5倍同表计数中位数或极低)
            if (medianEnergy > 0 && m.hourCount >= 24) {
                if (m.dailyEnergy > medianEnergy * 3.5) {
                    rules.add(new DetectedRule("R3_MAGNITUDE_OUTLIER", "HIGH",
                            String.format("日电量 %s Wh 远高于项目中位数 %s Wh（%.2f 倍），疑似未平均或重复叠加",
                                    formatPower(m.dailyEnergy), formatPower(medianEnergy), m.dailyEnergy / medianEnergy)));
                } else if (m.dailyEnergy < medianEnergy * 0.05 && !"VACATION".equals(m.dayType)) {
                    rules.add(new DetectedRule("R3_MAGNITUDE_OUTLIER", "HIGH",
                            String.format("日电量 %s Wh 低于项目中位数 5%%（%s Wh），疑似停电或断采",
                                    formatPower(m.dailyEnergy), formatPower(medianEnergy))));
                }
            }
            // R4: 夜间(00:00-05:00)与白天(08:00-17:00)平均功率对比（结合项目场景画像动态放宽）
            double r4Threshold = resolveR4Threshold(sceneType, m.dayType, m.date.getMonthValue());
            if (m.dayAvgPower > 0 && m.nightAvgPower > m.dayAvgPower * r4Threshold) {
                rules.add(new DetectedRule("R4_NIGHT_HIGHER_DAY", "MEDIUM",
                        String.format("夜间平均功率 %s W 高于白天 %s W（夜间/白天=%.2f，当前阈值=%.2f），存在昼夜倒挂",
                                formatPower(m.nightAvgPower), formatPower(m.dayAvgPower),
                                m.nightAvgPower / m.dayAvgPower, r4Threshold)));
            }
            // R5: MAD 稳健离群点
            if (madEnergy > 0 && m.hourCount >= 24 && !"VACATION".equals(m.dayType)) {
                double robustZ = Math.abs(0.6745 * (m.dailyEnergy - medianEnergy) / madEnergy);
                if (robustZ > 3.5 && rules.stream().noneMatch(r -> "R3_MAGNITUDE_OUTLIER".equals(r.code))) {
                    rules.add(new DetectedRule("R5_MAD_OUTLIER", "MEDIUM",
                            String.format("日电量 %s Wh 偏离中位数 %s Wh（稳健 Z-Score=%.2f > 3.5）",
                                    formatPower(m.dailyEnergy), formatPower(medianEnergy), robustZ)));
                }
            }
            // R7: 寒暑假或连续低负荷（已标为 VACATION 保留作为假期专项参考池，不自动剔除）
            if ("VACATION".equals(m.dayType)) {
                rules.add(new DetectedRule("R7_VACATION_OR_LOW_LOAD", "INFO",
                        "日历已标记为【寒暑假/放假】，将作为独立假期参考日保留并用于寒暑假专项模拟"));
            } else if (lowLoadStreakDates.contains(m.date)) {
                rules.add(new DetectedRule("R7_VACATION_OR_LOW_LOAD", "MEDIUM",
                        String.format("连续多日低负荷（当日 %s Wh < 工作日中位数 45%%），疑似学校寒暑假或集中停运期",
                                formatPower(m.dailyEnergy))));
            }

            if (rules.isEmpty()) {
                if (!isManual) {
                    updateDayQualityStatus(pid, m.date, "NORMAL");
                }
                continue;
            }

            if (isManual) {
                continue;
            }

            boolean hasHigh = rules.stream().anyMatch(r -> "HIGH".equals(r.severity));
            boolean onlyInfo = rules.stream().allMatch(r -> "INFO".equals(r.severity));
            boolean autoExclude = autoExcludeHighSeverity && hasHigh;
            String targetAggStatus = autoExclude ? "ABNORMAL_EXCLUDED" : (onlyInfo ? "NORMAL" : "SUSPECT");
            updateDayQualityStatus(pid, m.date, targetAggStatus);

            for (DetectedRule rule : rules) {
                LoadQualityIssue issue = new LoadQualityIssue();
                issue.setProjectId(pid);
                issue.setDataDate(m.date);
                issue.setRuleCode(rule.code);
                issue.setSeverity(rule.severity);
                issue.setStatus(autoExclude ? "AUTO_EXCLUDED" : ("INFO".equals(rule.severity) ? "INFO" : "PENDING"));
                issue.setSummary(rule.summary);
                issue.setDayAvgPower(BigDecimal.valueOf(m.dayAvgPower).setScale(4, RoundingMode.HALF_UP));
                issue.setNightAvgPower(BigDecimal.valueOf(m.nightAvgPower).setScale(4, RoundingMode.HALF_UP));
                issue.setDailyEnergy(BigDecimal.valueOf(m.dailyEnergy).setScale(4, RoundingMode.HALF_UP));
                issue.setCreateTime(now);
                issue.setDelFlag("0");
                issueMapper.insert(issue);
                newIssues++;
            }
        }

        // R0: 项目级统计——同月对齐核查干净数据中是否仍存在“休息日 > 工作日”（消除冬夏跨季样本偏斜）
        List<Double> cleanWorkdays = new ArrayList<>();
        List<Double> cleanNonWorkdays = new ArrayList<>();
        Map<Integer, List<Double>> workByMonth = new HashMap<>();
        Map<Integer, List<Double>> restByMonth = new HashMap<>();
        List<LoadAggregatedData> refreshed = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>().eq(LoadAggregatedData::getProjectId, pid));
        Map<LocalDate, List<LoadAggregatedData>> refreshedByDate = refreshed.stream()
                .collect(Collectors.groupingBy(LoadAggregatedData::getDataDate));
        for (Map.Entry<LocalDate, List<LoadAggregatedData>> e : refreshedByDate.entrySet()) {
            List<LoadAggregatedData> rows = e.getValue();
            String qStatus = rows.get(0).getQualityStatus();
            if ("ABNORMAL_EXCLUDED".equals(qStatus)) {
                continue;
            }
            DayMetrics dm = metricsMap.get(e.getKey());
            if (dm == null) {
                continue;
            }
            int month = dm.date.getMonthValue();
            if ("WORKDAY".equals(dm.dayType)) {
                cleanWorkdays.add(dm.dailyEnergy);
                workByMonth.computeIfAbsent(month, k -> new ArrayList<>()).add(dm.dailyEnergy);
            } else if ("NON_WORKDAY".equals(dm.dayType)) {
                cleanNonWorkdays.add(dm.dailyEnergy);
                restByMonth.computeIfAbsent(month, k -> new ArrayList<>()).add(dm.dailyEnergy);
            }
        }
        List<Double> alignedWorkMeans = new ArrayList<>();
        List<Double> alignedRestMeans = new ArrayList<>();
        for (Integer m : workByMonth.keySet()) {
            if (restByMonth.containsKey(m)) {
                alignedWorkMeans.add(mean(workByMonth.get(m)));
                alignedRestMeans.add(mean(restByMonth.get(m)));
            }
        }
        boolean hasAligned = !alignedWorkMeans.isEmpty();
        double avgWork = hasAligned ? mean(alignedWorkMeans) : mean(cleanWorkdays);
        double avgNonWork = hasAligned ? mean(alignedRestMeans) : mean(cleanNonWorkdays);
        double r0Threshold = "HOSPITAL_24H".equals(sceneType) ? 1.15 : 1.02;
        if (!cleanWorkdays.isEmpty() && !cleanNonWorkdays.isEmpty() && avgNonWork > avgWork * r0Threshold) {
            LoadQualityIssue projIssue = new LoadQualityIssue();
            projIssue.setProjectId(pid);
            projIssue.setDataDate(null);
            projIssue.setRuleCode("R0_REST_HIGHER_WORKDAY");
            projIssue.setSeverity("MEDIUM");
            projIssue.setStatus("PENDING");
            projIssue.setSummary(String.format(
                    "项目级提示：%s，非工作日平均日电量(%s kWh)仍高于工作日(%s kWh)，建议检查是否有未标记的调休/寒暑假或个别高耗能异常日",
                    hasAligned ? "在同月样本对齐对比下" : "剔除已排除异常日后",
                    formatPower(avgNonWork), formatPower(avgWork)));
            projIssue.setCreateTime(now);
            projIssue.setDelFlag("0");
            issueMapper.insert(projIssue);
            newIssues++;
        }

        if (moduleConfigService != null && (newIssues > 0 || autoExcludeHighSeverity)) {
            moduleConfigService.markModulesStale(
                    pid,
                    Arrays.asList("PV_STORAGE", "ROOFTOP_PV"),
                    "数据质量扫描与异常剔除已更新，建议重算光储与屋面方案");
        }
        Map<String, Object> result = getProjectQualityOverview(pid);
        result.put("newIssuesDetected", newIssues);
        return result;
    }

    /**
     * 获取项目数据质量概览与异常问题清单
     */
    public Map<String, Object> getProjectQualityOverview(Long projectId) {
        Long pid = projectId != null ? projectId : 1L;
        List<LoadAggregatedData> allAgg = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid)
                        .orderByAsc(LoadAggregatedData::getDataDate, LoadAggregatedData::getHourIndex));

        Map<LocalDate, List<LoadAggregatedData>> byDate = allAgg.stream()
                .collect(Collectors.groupingBy(LoadAggregatedData::getDataDate, TreeMap::new, Collectors.toList()));
        Map<Integer, Map<LocalDate, String>> calCache = new HashMap<>();

        int normalDays = 0;
        int suspectDays = 0;
        int excludedDays = 0;
        int fixedDays = 0;
        List<Double> cleanWork = new ArrayList<>();
        List<Double> cleanRest = new ArrayList<>();
        List<Double> cleanDayAvg = new ArrayList<>();
        List<Double> cleanNightAvg = new ArrayList<>();

        for (Map.Entry<LocalDate, List<LoadAggregatedData>> e : byDate.entrySet()) {
            LocalDate d = e.getKey();
            List<LoadAggregatedData> hours = e.getValue();
            String qStatus = hours.get(0).getQualityStatus() != null ? hours.get(0).getQualityStatus() : "NORMAL";
            switch (qStatus) {
                case "ABNORMAL_EXCLUDED":
                    excludedDays++;
                    break;
                case "SUSPECT":
                    suspectDays++;
                    break;
                case "FIXED":
                    fixedDays++;
                    break;
                default:
                    normalDays++;
                    break;
            }
            if (!"ABNORMAL_EXCLUDED".equals(qStatus)) {
                Map<LocalDate, String> calMap = calCache.computeIfAbsent(
                        d.getYear(), y -> calendarService.ensureAndGetYearCalendarMap(pid, y));
                String dayType = calMap.getOrDefault(d, "WORKDAY");
                DayMetrics dm = computeDayMetrics(d, dayType, hours);
                if ("WORKDAY".equals(dayType)) {
                    cleanWork.add(dm.dailyEnergy);
                } else if ("NON_WORKDAY".equals(dayType)) {
                    cleanRest.add(dm.dailyEnergy);
                }
                cleanDayAvg.add(dm.dayAvgPower);
                cleanNightAvg.add(dm.nightAvgPower);
            }
        }

        List<LoadQualityIssue> issues = issueMapper.selectList(
                new LambdaQueryWrapper<LoadQualityIssue>()
                        .eq(LoadQualityIssue::getProjectId, pid)
                        .orderByAsc(LoadQualityIssue::getStatus)
                        .orderByDesc(LoadQualityIssue::getSeverity)
                        .orderByAsc(LoadQualityIssue::getDataDate));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("projectId", pid);
        res.put("totalDays", byDate.size());
        res.put("normalDays", normalDays);
        res.put("suspectDays", suspectDays);
        res.put("excludedDays", excludedDays);
        res.put("fixedDays", fixedDays);
        res.put("cleanWorkdayAvgWh", round4(mean(cleanWork)));
        res.put("cleanNonWorkdayAvgWh", round4(mean(cleanRest)));
        res.put("cleanDayAvgW", round4(mean(cleanDayAvg)));
        res.put("cleanNightAvgW", round4(mean(cleanNightAvg)));
        res.put("issues", issues);
        return res;
    }

    /**
     * 人工或批量处置异常问题: KEEP(保留正常) / EXCLUDE(标为异常剔除) / FIX_BY_TYPICAL(典型日曲线修复) / MARK_VACATION(标为寒暑假并剔除)
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> handleIssues(Long projectId, List<Long> issueIds, String action, String operator) {
        Long pid = projectId != null ? projectId : 1L;
        if (issueIds == null || issueIds.isEmpty()) {
            throw new IllegalArgumentException("请选择至少一条异常记录！");
        }
        String op = (operator != null && !operator.trim().isEmpty()) ? operator : "admin";
        Date now = new Date();
        Set<LocalDate> touchedDates = new LinkedHashSet<>();

        for (Long id : issueIds) {
            LoadQualityIssue issue = issueMapper.selectById(id);
            if (issue == null || !pid.equals(issue.getProjectId())) {
                continue;
            }
            if (issue.getDataDate() != null) {
                touchedDates.add(issue.getDataDate());
            } else {
                // 项目级告警仅更新状态
                issue.setStatus("KEEP".equals(action) ? "KEPT" : "EXCLUDED");
                issue.setHandleAction(action);
                issue.setHandleBy(op);
                issue.setHandleTime(now);
                issueMapper.updateById(issue);
            }
        }

        for (LocalDate date : touchedDates) {
            applyDateAction(pid, date, action, op, now);
        }
        if (moduleConfigService != null) {
            moduleConfigService.markModulesStale(
                    pid,
                    Arrays.asList("PV_STORAGE", "ROOFTOP_PV"),
                    "异常日数据处置(" + action + ")已生效，建议重算光储与屋面方案");
        }
        return getProjectQualityOverview(pid);
    }

    /**
     * 直接按日期处置（支持从汇聚表或对比视图直接操作）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> handleDate(Long projectId, LocalDate date, String action, String operator) {
        Long pid = projectId != null ? projectId : 1L;
        String op = (operator != null && !operator.trim().isEmpty()) ? operator : "admin";
        applyDateAction(pid, date, action, op, new Date());
        if (moduleConfigService != null) {
            moduleConfigService.markModulesStale(
                    pid,
                    Arrays.asList("PV_STORAGE", "ROOFTOP_PV"),
                    "日期 " + date + " 质量状态已处置(" + action + ")，建议重算光储与屋面方案");
        }
        return getProjectQualityOverview(pid);
    }

    /**
     * 获取某日 24 小时实测曲线 vs 同月同类型干净典型日(中位数)对比曲线
     */
    public Map<String, Object> getDayComparisonCurve(Long projectId, LocalDate date) {
        Long pid = projectId != null ? projectId : 1L;
        Map<LocalDate, String> calMap = calendarService.ensureAndGetYearCalendarMap(pid, date.getYear());
        String dayType = calMap.getOrDefault(date, "WORKDAY");

        List<LoadAggregatedData> allAgg = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid)
                        .orderByAsc(LoadAggregatedData::getDataDate, LoadAggregatedData::getHourIndex));

        Map<LocalDate, List<LoadAggregatedData>> byDate = allAgg.stream()
                .collect(Collectors.groupingBy(LoadAggregatedData::getDataDate));

        List<LoadAggregatedData> targetHours = byDate.getOrDefault(date, Collections.emptyList());
        Map<Integer, LoadAggregatedData> targetByHour = new HashMap<>();
        for (LoadAggregatedData item : targetHours) {
            targetByHour.put(item.getHourIndex(), item);
        }

        double[] typicalP = computeTypical24Curve(pid, date, dayType, byDate);

        List<Map<String, Object>> points = new ArrayList<>(24);
        for (int h = 0; h < 24; h++) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("hourIndex", h);
            p.put("timePoint", String.format("%02d:00", h));
            LoadAggregatedData actual = targetByHour.get(h);
            p.put("actualActivePower", actual != null ? actual.getTotalActivePower() : null);
            p.put("typicalActivePower", round4(typicalP[h]));
            points.add(p);
        }

        String qualityStatus = targetHours.isEmpty() ? "MISSING"
                : (targetHours.get(0).getQualityStatus() != null ? targetHours.get(0).getQualityStatus() : "NORMAL");

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("projectId", pid);
        res.put("dataDate", date.toString());
        res.put("dayType", dayType);
        res.put("qualityStatus", qualityStatus);
        res.put("points", points);
        return res;
    }

    private void applyDateAction(Long pid, LocalDate date, String action, String op, Date now) {
        String issueStatus;
        String aggStatus;
        if ("KEEP".equals(action)) {
            issueStatus = "KEPT";
            aggStatus = "NORMAL";
        } else if ("MARK_VACATION".equals(action)) {
            calendarService.updateDayType(pid, date, "VACATION", "寒暑假/放假");
            issueStatus = "KEPT";
            aggStatus = "NORMAL";
        } else if ("FIX_BY_TYPICAL".equals(action)) {
            fixDateByTypicalCurve(pid, date);
            issueStatus = "FIXED";
            aggStatus = "FIXED";
        } else {
            // EXCLUDE
            issueStatus = "EXCLUDED";
            aggStatus = "ABNORMAL_EXCLUDED";
        }

        if (!"FIX_BY_TYPICAL".equals(action)) {
            updateDayQualityStatus(pid, date, aggStatus);
        }

        List<LoadQualityIssue> dateIssues = issueMapper.selectList(
                new LambdaQueryWrapper<LoadQualityIssue>()
                        .eq(LoadQualityIssue::getProjectId, pid)
                        .eq(LoadQualityIssue::getDataDate, date));
        for (LoadQualityIssue issue : dateIssues) {
            issue.setStatus(issueStatus);
            issue.setHandleAction(action);
            issue.setHandleBy(op);
            issue.setHandleTime(now);
            issueMapper.updateById(issue);
        }
    }

    private void fixDateByTypicalCurve(Long pid, LocalDate date) {
        Map<LocalDate, String> calMap = calendarService.ensureAndGetYearCalendarMap(pid, date.getYear());
        String dayType = calMap.getOrDefault(date, "WORKDAY");
        List<LoadAggregatedData> allAgg = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>().eq(LoadAggregatedData::getProjectId, pid));
        Map<LocalDate, List<LoadAggregatedData>> byDate = allAgg.stream()
                .collect(Collectors.groupingBy(LoadAggregatedData::getDataDate));

        double[] typicalP = computeTypical24Curve(pid, date, dayType, byDate);
        double[] typicalQ = computeTypical24ReactiveCurve(pid, date, dayType, byDate);

        aggregatedDataMapper.delete(new LambdaQueryWrapper<LoadAggregatedData>()
                .eq(LoadAggregatedData::getProjectId, pid)
                .eq(LoadAggregatedData::getDataDate, date));

        Date now = new Date();
        for (int h = 0; h < 24; h++) {
            LoadAggregatedData row = new LoadAggregatedData();
            row.setProjectId(pid);
            row.setDataDate(date);
            row.setSampleMode("典型日修复");
            row.setTimePoint(String.format("%02d:00", h));
            row.setHourIndex(h);
            row.setTotalActivePower(BigDecimal.valueOf(typicalP[h]).setScale(6, RoundingMode.HALF_UP));
            row.setTotalReactivePower(BigDecimal.valueOf(typicalQ[h]).setScale(6, RoundingMode.HALF_UP));
            row.setSourceTableCount(1);
            row.setIsCompleteDay(1);
            row.setQualityStatus("FIXED");
            row.setUpdateTime(now);
            row.setDelFlag("0");
            row.setDelToken(0L);
            aggregatedDataMapper.insert(row);
        }
    }

    private double[] computeTypical24Curve(Long pid, LocalDate targetDate, String targetType,
                                           Map<LocalDate, List<LoadAggregatedData>> byDate) {
        return computeTypical24Values(pid, targetDate, targetType, byDate, true);
    }

    private double[] computeTypical24ReactiveCurve(Long pid, LocalDate targetDate, String targetType,
                                                   Map<LocalDate, List<LoadAggregatedData>> byDate) {
        return computeTypical24Values(pid, targetDate, targetType, byDate, false);
    }

    private double[] computeTypical24Values(Long pid, LocalDate targetDate, String targetType,
                                            Map<LocalDate, List<LoadAggregatedData>> byDate, boolean active) {
        Map<Integer, Map<LocalDate, String>> calCache = new HashMap<>();
        List<List<LoadAggregatedData>> sameMonthCandidates = new ArrayList<>();
        List<List<LoadAggregatedData>> sameTypeCandidates = new ArrayList<>();
        List<List<LoadAggregatedData>> allCleanCandidates = new ArrayList<>();

        for (Map.Entry<LocalDate, List<LoadAggregatedData>> entry : byDate.entrySet()) {
            LocalDate d = entry.getKey();
            if (d.equals(targetDate)) {
                continue;
            }
            List<LoadAggregatedData> hours = entry.getValue();
            if (hours.size() < 24) {
                continue;
            }
            String qStatus = hours.get(0).getQualityStatus();
            if ("ABNORMAL_EXCLUDED".equals(qStatus) || "SUSPECT".equals(qStatus)) {
                continue;
            }
            String dt = calCache.computeIfAbsent(d.getYear(), y -> calendarService.ensureAndGetYearCalendarMap(pid, y))
                    .getOrDefault(d, "WORKDAY");
            allCleanCandidates.add(hours);
            if (targetType.equals(dt)) {
                sameTypeCandidates.add(hours);
                if (d.getMonthValue() == targetDate.getMonthValue()) {
                    sameMonthCandidates.add(hours);
                }
            }
        }

        List<List<LoadAggregatedData>> pool = !sameMonthCandidates.isEmpty() ? sameMonthCandidates
                : (!sameTypeCandidates.isEmpty() ? sameTypeCandidates : allCleanCandidates);

        double[] curve = new double[24];
        if (pool.isEmpty()) {
            return curve;
        }
        for (int h = 0; h < 24; h++) {
            final int hour = h;
            List<Double> vals = new ArrayList<>();
            for (List<LoadAggregatedData> dayRows : pool) {
                for (LoadAggregatedData r : dayRows) {
                    if (r.getHourIndex() == hour) {
                        BigDecimal v = active ? r.getTotalActivePower() : r.getTotalReactivePower();
                        vals.add(v != null ? v.doubleValue() : 0.0);
                        break;
                    }
                }
            }
            curve[h] = median(vals);
        }
        return curve;
    }

    private void updateDayQualityStatus(Long pid, LocalDate date, String qualityStatus) {
        List<LoadAggregatedData> rows = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid)
                        .eq(LoadAggregatedData::getDataDate, date));
        for (LoadAggregatedData r : rows) {
            r.setQualityStatus(qualityStatus);
            aggregatedDataMapper.updateById(r);
        }
    }

    private Set<LocalDate> detectLowLoadStreaks(Map<LocalDate, DayMetrics> metricsMap, double workdayMedian) {
        Set<LocalDate> result = new HashSet<>();
        if (workdayMedian <= 0) {
            return result;
        }
        double threshold = workdayMedian * 0.45;
        List<LocalDate> streak = new ArrayList<>();
        LocalDate prevDate = null;
        for (DayMetrics m : metricsMap.values()) {
            boolean isLow = m.hourCount >= 24 && m.dailyEnergy > 0 && m.dailyEnergy < threshold;
            boolean consecutive = prevDate != null && prevDate.plusDays(1).equals(m.date);
            if (isLow) {
                if (!consecutive && !streak.isEmpty()) {
                    if (streak.size() >= 5) {
                        result.addAll(streak);
                    }
                    streak.clear();
                }
                streak.add(m.date);
            } else {
                if (streak.size() >= 5) {
                    result.addAll(streak);
                }
                streak.clear();
            }
            prevDate = m.date;
        }
        if (streak.size() >= 5) {
            result.addAll(streak);
        }
        return result;
    }

    private DayMetrics computeDayMetrics(LocalDate date, String dayType, List<LoadAggregatedData> hours) {
        double sumEnergy = 0;
        double daySum = 0;
        int dayCount = 0;
        double nightSum = 0;
        int nightCount = 0;
        int negativeCount = 0;
        int maxSame = 1;
        int currSame = 1;
        int maxTableCount = 1;
        Double prevVal = null;

        List<LoadAggregatedData> sorted = new ArrayList<>(hours);
        sorted.sort(Comparator.comparingInt(LoadAggregatedData::getHourIndex));

        for (LoadAggregatedData h : sorted) {
            if (h.getSourceTableCount() != null && h.getSourceTableCount() > maxTableCount) {
                maxTableCount = h.getSourceTableCount();
            }
            double p = h.getTotalActivePower() != null ? h.getTotalActivePower().doubleValue() : 0.0;
            sumEnergy += p;
            if (p < 0) {
                negativeCount++;
            }
            int idx = h.getHourIndex();
            if (idx >= 8 && idx <= 17) {
                daySum += p;
                dayCount++;
            } else if (idx >= 0 && idx <= 5) {
                nightSum += p;
                nightCount++;
            }
            if (prevVal != null && Math.abs(prevVal - p) < 1e-6) {
                currSame++;
                maxSame = Math.max(maxSame, currSame);
            } else {
                currSame = 1;
            }
            prevVal = p;
        }

        DayMetrics m = new DayMetrics();
        m.date = date;
        m.dayType = dayType;
        m.sampleMode = hours.isEmpty() ? "表计采样" : (hours.get(0).getSampleMode() != null ? hours.get(0).getSampleMode() : "表计采样");
        m.hourCount = hours.size();
        m.tableCount = maxTableCount;
        m.dailyEnergy = sumEnergy;
        m.dayAvgPower = dayCount > 0 ? daySum / dayCount : 0.0;
        m.nightAvgPower = nightCount > 0 ? nightSum / nightCount : 0.0;
        m.negativeCount = negativeCount;
        m.maxConsecutiveSame = maxSame;
        return m;
    }

    private double median(List<Double> values) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int n = sorted.size();
        if (n % 2 == 1) {
            return sorted.get(n / 2);
        }
        return (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
    }

    private double mad(List<Double> values, double med) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        List<Double> devs = new ArrayList<>(values.size());
        for (Double v : values) {
            devs.add(Math.abs(v - med));
        }
        return median(devs);
    }

    private double mean(List<Double> values) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        double sum = 0.0;
        for (Double v : values) {
            sum += v;
        }
        return sum / values.size();
    }

    private BigDecimal round4(double v) {
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP);
    }

    private String formatPower(double v) {
        double abs = Math.abs(v);
        if (abs > 0.0 && abs < 1.0) {
            return String.format("%.4f", v);
        }
        if (abs < 10.0) {
            return String.format("%.2f", v);
        }
        return String.format("%.1f", v);
    }

    private double resolveR4Threshold(String sceneType, String dayType, int month) {
        if ("HOSPITAL_24H".equals(sceneType)) {
            return "WORKDAY".equals(dayType) ? 1.35 : 1.50;
        }
        if ("NORTH_HEATING".equals(sceneType)) {
            boolean winterHeating = (month >= 11 || month <= 3);
            if (winterHeating) {
                return "WORKDAY".equals(dayType) ? 1.50 : 1.65;
            }
        }
        return "WORKDAY".equals(dayType) ? 1.05 : 1.35;
    }

    private static class DayMetrics {
        LocalDate date;
        String dayType;
        String sampleMode;
        int hourCount;
        int tableCount;
        double dailyEnergy;
        double dayAvgPower;
        double nightAvgPower;
        int negativeCount;
        int maxConsecutiveSame;
    }

    private static class DetectedRule {
        final String code;
        final String severity;
        final String summary;

        DetectedRule(String code, String severity, String summary) {
            this.code = code;
            this.severity = severity;
            this.summary = summary;
        }
    }
}
