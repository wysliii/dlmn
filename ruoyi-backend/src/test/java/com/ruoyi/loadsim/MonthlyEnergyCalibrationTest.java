package com.ruoyi.loadsim;

import com.ruoyi.loadsim.algorithm.ColdStartLoadProfileBuilder;
import com.ruoyi.loadsim.algorithm.HistoricalMonthlyTargetResolver;
import com.ruoyi.loadsim.algorithm.MonthlyEnergyCalibrator;
import com.ruoyi.loadsim.domain.EnergyCalibrationSummaryDto;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadSimulated8760;
import com.ruoyi.loadsim.domain.MeterCalibrationConfig;
import com.ruoyi.loadsim.domain.TypicalDayEnergyAnchor;
import com.ruoyi.loadsim.mapper.LoadSimulated8760Mapper;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.loadsim.survey.service.ProjectSurveyService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.service.SysUserService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 8760 月度电量校准（保留基荷、护栏降级、MANUAL/ORIGINAL 优先级保护与收资表月账单联动）测试。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class MonthlyEnergyCalibrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private SysUserService userService;

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadRawImportService rawImportService;

    @Autowired
    private ProjectSurveyService surveyService;

    @Autowired
    private LoadSimulated8760Mapper simulated8760Mapper;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CalendarService calendarService;

    @Test
    public void testCalibratorBaseloadPreservationPriorityAndGuardrails() {
        MonthlyEnergyCalibrator calibrator = new MonthlyEnergyCalibrator();

        // 1. 构造 12 个月 8760 行：夜间(0~5点)固定基荷 50 kW，白天(8~17点) 150 kW，其余 80 kW
        // 另设 1 月 15 日为 MANUAL，1 月 16 日为 ORIGINAL
        List<LoadSimulated8760> rows = buildSynthetic8760(2026);
        for (LoadSimulated8760 r : rows) {
            if (LocalDate.of(2026, 1, 15).equals(r.getDataDate())) {
                r.setDataSourceType("MANUAL");
            } else if (LocalDate.of(2026, 1, 16).equals(r.getDataDate())) {
                r.setDataSourceType("ORIGINAL");
            }
        }

        // 计算 1 月与 7 月校准前电量，并将 1 月目标上调 20%，7 月下调 15%
        double janBefore = sumMonth(rows, 1);
        double julBefore = sumMonth(rows, 7);
        Map<Integer, Double> targets = new TreeMap<>();
        targets.put(1, janBefore * 1.20);
        targets.put(7, julBefore * 0.85);

        EnergyCalibrationSummaryDto summary = calibrator.calibrate(
                rows, targets, null, "BASELOAD_PRESERVING", null);

        Assertions.assertEquals("MONTHLY", summary.getCalibrationType());
        Assertions.assertEquals(2, summary.getCalibratedMonthCount());
        Assertions.assertEquals(janBefore * 1.20, sumMonth(rows, 1), 0.1);
        Assertions.assertEquals(julBefore * 0.85, sumMonth(rows, 7), 0.1);

        // 校验 1 月与 7 月夜间 0~5 点基荷(50 kW) 100% 保留不变，且 MANUAL/ORIGINAL 保持原值
        for (LoadSimulated8760 r : rows) {
            int m = r.getMonthNum();
            int h = r.getHourIndex();
            if (LocalDate.of(2026, 1, 15).equals(r.getDataDate()) || LocalDate.of(2026, 1, 16).equals(r.getDataDate())) {
                double expected = (h <= 5) ? 50.0 : ((h >= 8 && h <= 17) ? 150.0 : 80.0);
                Assertions.assertEquals(expected, r.getActivePower().doubleValue(), 1e-4);
            } else if ((m == 1 || m == 7) && h <= 5) {
                Assertions.assertEquals(50.0, r.getActivePower().doubleValue(), 1e-4, "夜间基荷必须保持不变");
                Assertions.assertEquals(50.0 * 0.15, r.getReactivePower().doubleValue(), 1e-4);
            } else if (m == 1 && h >= 8 && h <= 17) {
                // 增量应被明显放大且保持功率因数 0.15
                Assertions.assertTrue(r.getActivePower().doubleValue() > 150.0);
                Assertions.assertEquals(r.getActivePower().doubleValue() * 0.15, r.getReactivePower().doubleValue(), 1e-3);
            }
        }

        // 2. 护栏降级：目标低于基荷底盘时自动降级为 PROPORTIONAL_FALLBACK，不产生负值且总量守恒
        List<LoadSimulated8760> lowTargetRows = buildSynthetic8760(2026);
        Map<Integer, Double> lowTargets = Collections.singletonMap(3, 10000.0); // 远低于 3 月 50*744 = 37200 kWh 基荷
        EnergyCalibrationSummaryDto fallbackSum = calibrator.calibrate(
                lowTargetRows, lowTargets, null, "BASELOAD_PRESERVING", null);
        EnergyCalibrationSummaryDto.MonthCalibrationReport marRep = fallbackSum.getMonths().get(2);
        Assertions.assertEquals("PROPORTIONAL_FALLBACK", marRep.getAppliedMode());
        Assertions.assertFalse(Boolean.TRUE.equals(marRep.getBaseloadPreserved()));
        Assertions.assertEquals(10000.0, sumMonth(lowTargetRows, 3), 0.1);
        Assertions.assertFalse(fallbackSum.getWarnings().isEmpty());

        // 3. 部分月份 + 年度兜底模式：指定 7 月目标 + 全年总目标
        List<LoadSimulated8760> hybridRows = buildSynthetic8760(2026);
        double totalTarget = 900000.0;
        Map<Integer, Double> partialMonthly = Collections.singletonMap(7, 80000.0);
        EnergyCalibrationSummaryDto hybridSum = calibrator.calibrate(
                hybridRows, partialMonthly, totalTarget, "BASELOAD_PRESERVING", 45.0);
        Assertions.assertEquals("MONTHLY_WITH_ANNUAL_REMAINDER", hybridSum.getCalibrationType());
        Assertions.assertEquals(80000.0, sumMonth(hybridRows, 7), 0.1);
        double allSum = 0.0;
        for (int m = 1; m <= 12; m++) {
            allSum += sumMonth(hybridRows, m);
        }
        Assertions.assertEquals(totalTarget, allSum, 0.5);
    }

    @Test
    public void testSurveyUnitConversionConfigPersistenceAndGenerate8760MonthlyCalibration() throws Exception {
        // 1. 创建测试项目并导入 2 天原始负荷（夜间 40 kW，白天 120 kW）
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-MCAL-" + System.currentTimeMillis());
        proj.setProjectName("月度校准全链路测试项目");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        StringBuilder csv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int d = 1; d <= 2; d++) {
            LocalDate date = LocalDate.of(2026, 7, d);
            for (int h = 0; h < 24; h++) {
                double p = (h <= 5) ? 40.0 : ((h >= 8 && h <= 17) ? 120.0 : 65.0);
                csv.append(String.format("%s,表计采样,%02d:00,%.2f,%.2f\n", date, h, p, p * 0.15));
            }
        }
        rawImportService.importCsvText(pid, csv.toString(), "mcal_init.csv", "主表", "M_CAL", "月度校准测试");

        // 2. 在收资表写入 2025 年月度电量（单位：万 kWh -> [10.0, 8.5, ..., 9.0]）
        com.ruoyi.security.LoginUser adminUser = userService.loadLoginUserByUsername("admin");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(adminUser, null, adminUser.getAuthorities()));
        try {
            Map<String, Object> surveyPayload = new LinkedHashMap<>();
            surveyPayload.put("templateType", "SCHOOL");
            Map<String, Object> surveyData = new LinkedHashMap<>();
            Map<String, Object> elec = new LinkedHashMap<>();
            Map<String, Object> monthlyKwhs = new LinkedHashMap<>();
            monthlyKwhs.put("2025", Arrays.asList(10.0, 8.5, 9.0, 8.0, 9.5, 11.0, 6.0, 5.5, 10.2, 9.8, 9.5, 10.5));
            elec.put("monthlyKwhs", monthlyKwhs);
            surveyData.put("electricity", elec);
            surveyPayload.put("surveyData", surveyData);
            surveyService.saveSurvey(pid, surveyPayload, "admin");
        } finally {
            SecurityContextHolder.clearContext();
        }

        String adminToken = jwtTokenService.createToken(adminUser);
        String viewerToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("viewer"));

        // 3. 查询 calibration-config：未登录 401；admin 200 且自动将万kWh转为kWh (10.0 -> 100000.0)
        mockMvc.perform(get("/api/loadsim/simulate/calibration-config").param("projectId", String.valueOf(pid)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/loadsim/simulate/calibration-config")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.surveyMonthlyBills[0].year").value("2025"))
                .andExpect(jsonPath("$.data.surveyMonthlyBills[0].monthlyKwhs['1']").value(100000.0))
                .andExpect(jsonPath("$.data.surveyMonthlyBills[0].monthlyKwhs['2']").value(85000.0));

        // 4. 保存配置权限校验：只读 viewer -> 403，admin -> 200
        String saveBody = String.format(
                "{\"projectId\":%d,\"calibrationMode\":\"BASELOAD_PRESERVING\",\"monthlyTargetEnergies\":{\"1\":70000,\"7\":65000}}",
                pid);
        mockMvc.perform(post("/api/loadsim/simulate/calibration-config")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saveBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/loadsim/simulate/calibration-config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saveBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.config.monthlyTargetEnergies['1']").value(70000.0))
                .andExpect(jsonPath("$.data.config.monthlyTargetEnergies['7']").value(65000.0));

        // 5. 先执行一次无校准基线模拟，记录校准前分月电量与各小时基荷基准
        String baseRespStr = mockMvc.perform(post("/api/loadsim/simulate/generate8760")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"projectId\":%d,\"simYear\":2026}", pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.totalHours").value(8760))
                .andReturn().getResponse().getContentAsString();
        long baseTaskId = objectMapper.readTree(baseRespStr).path("data").path("taskId").asLong();

        List<LoadSimulated8760> baselineRows = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, baseTaskId)
                        .orderByAsc(LoadSimulated8760::getHourOfYear));
        Assertions.assertEquals(8760, baselineRows.size());
        Map<Integer, LoadSimulated8760> baselineByHoy = new HashMap<>(8760);
        for (LoadSimulated8760 br : baselineRows) {
            baselineByHoy.put(br.getHourOfYear(), br);
        }

        double janBefore = sumMonth(baselineRows, 1);
        double julBefore = sumMonth(baselineRows, 7);
        double janTarget = Math.round(janBefore * 1.18);
        double julTarget = Math.round(julBefore * 0.90);

        // 6. 执行 generate8760 携带分月目标与保留基荷模式，核验落库分月总量、ORIGINAL 原值与低谷基荷未被缩放
        String genBody = String.format(
                "{\"projectId\":%d,\"simYear\":2026,\"calibrationMode\":\"BASELOAD_PRESERVING\",\"monthlyTargetEnergies\":{\"1\":%.0f,\"7\":%.0f}}",
                pid, janTarget, julTarget);
        String respStr = mockMvc.perform(post("/api/loadsim/simulate/generate8760")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(genBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.totalHours").value(8760))
                .andExpect(jsonPath("$.calibrationSummary.calibrationType").value("MONTHLY"))
                .andExpect(jsonPath("$.calibrationSummary.calibratedMonthCount").value(2))
                .andReturn().getResponse().getContentAsString();

        JsonNode respRoot = objectMapper.readTree(respStr);
        long latestTaskId = respRoot.path("data").path("taskId").asLong();
        JsonNode monthsNode = respRoot.path("calibrationSummary").path("months");
        JsonNode janNode = monthsNode.get(0);
        JsonNode julNode = monthsNode.get(6);
        Assertions.assertEquals("BASELOAD_PRESERVING", janNode.path("appliedMode").asText());
        Assertions.assertTrue(janNode.path("baseloadPreserved").asBoolean());
        Assertions.assertEquals("BASELOAD_PRESERVING", julNode.path("appliedMode").asText());
        Assertions.assertTrue(julNode.path("baseloadPreserved").asBoolean());
        double janBaseKw = janNode.path("estimatedBaseloadKw").asDouble();
        double julBaseKw = julNode.path("estimatedBaseloadKw").asDouble();
        Assertions.assertTrue(janBaseKw > 0.0 && julBaseKw > 0.0);

        List<LoadSimulated8760> savedRows = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, latestTaskId)
                        .orderByAsc(LoadSimulated8760::getHourOfYear));
        Assertions.assertEquals(8760, savedRows.size());
        Assertions.assertEquals(janTarget, sumMonth(savedRows, 1), 1.0);
        Assertions.assertEquals(julTarget, sumMonth(savedRows, 7), 1.0);

        int janBaseVerified = 0;
        int julBaseVerified = 0;
        for (LoadSimulated8760 r : savedRows) {
            LoadSimulated8760 base = baselineByHoy.get(r.getHourOfYear());
            double baseP = base.getActivePower().doubleValue();
            double actualP = r.getActivePower().doubleValue();
            if (LocalDate.of(2026, 7, 1).equals(r.getDataDate())
                    || LocalDate.of(2026, 7, 2).equals(r.getDataDate())) {
                Assertions.assertEquals(baseP, actualP, 1e-4, "ORIGINAL 实测日应保持原值");
            } else if (r.getMonthNum() == 1 && baseP <= janBaseKw + 1e-6) {
                Assertions.assertEquals(baseP, actualP, 1e-4, "1月基荷时段应严格保留");
                janBaseVerified++;
            } else if (r.getMonthNum() == 7 && baseP <= julBaseKw + 1e-6) {
                Assertions.assertEquals(baseP, actualP, 1e-4, "7月基荷时段应严格保留");
                julBaseVerified++;
            }
        }
        Assertions.assertTrue(janBaseVerified >= 20, "1月应验证至少20个基荷小时未变化");
        Assertions.assertTrue(julBaseVerified >= 20, "7月应验证至少20个基荷小时未变化");

        // 7. 核验 /analytics 接口同时附带该任务的校准审计摘要
        mockMvc.perform(get("/api/loadsim/simulate/analytics")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(pid))
                        .param("taskId", String.valueOf(latestTaskId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.calibrationSummary.calibrationType").value("MONTHLY"))
                .andExpect(jsonPath("$.data.calibrationSummary.calibratedMonthCount").value(2));
    }

    @Test
    public void testJointMonthlyAndTypicalDayCalibrationScenarios() {
        MonthlyEnergyCalibrator calibrator = new MonthlyEnergyCalibrator();
        Map<LocalDate, String> calMap = buildSimpleCalendar(2025, 2026);

        // 构造含工作日/非工作日区别的 2026 年 8760 骨架
        ColdStartLoadProfileBuilder builder = new ColdStartLoadProfileBuilder();
        Map<Integer, Double> monthlyTargets = new TreeMap<>();
        monthlyTargets.put(1, 75000.0);  // 1月：用跨年2025典型日(工作日3500, 周末1050)
        monthlyTargets.put(3, 60000.0);  // 3月：无典型日，验证继承学到的非工作日/工作日比(~0.30)
        monthlyTargets.put(7, 50000.0);  // 7月：仅锚定工作日(2000 kWh)，月度残差反推周末
        monthlyTargets.put(8, 77000.0);  // 8月：全类型锚定(工作日3000 + 周末1000)，月账单严格守恒+锁日
        monthlyTargets.put(10, 30000.0); // 10月：严重冲突(典型工作日5000×天数>>30000)，验证护栏降级保月总量

        List<TypicalDayEnergyAnchor> anchors = Arrays.asList(
                new TypicalDayEnergyAnchor("2025-01-15", 3500.0, null, true, "上年1月典型工作日"),
                new TypicalDayEnergyAnchor("2025-01-18", 1050.0, null, true, "上年1月典型周末"),
                new TypicalDayEnergyAnchor("2026-07-08", 2000.0, null, true, "7月典型工作日"),
                new TypicalDayEnergyAnchor("2026-08-10", 3000.0, null, true, "8月典型工作日"),
                new TypicalDayEnergyAnchor("2026-08-15", 1000.0, null, true, "8月典型周末"),
                new TypicalDayEnergyAnchor("2026-10-12", 5000.0, null, true, "10月极端冲突样本")
        );

        ColdStartLoadProfileBuilder.ColdStartResult cs = builder.buildSkeleton(
                1L, 100L, 2026, true, "OFFICE", calMap, null, null, monthlyTargets, anchors, null);
        List<LoadSimulated8760> rows = cs.getRows();
        Assertions.assertEquals(8760, rows.size());

        EnergyCalibrationSummaryDto summary = calibrator.calibrate(
                rows, monthlyTargets, anchors, null, "BASELOAD_PRESERVING", null, calMap, "MONTHLY_STRICT");

        Assertions.assertEquals("MONTHLY_AND_TYPICAL", summary.getCalibrationType());
        Assertions.assertEquals(6, summary.getTypicalAnchorCount());
        Assertions.assertNotNull(summary.getLearnedNonWorkdayRatio());
        // 1月跨年(1050/3500=0.30)与8月同年(1000/3000=0.3333)中位数约 0.3167
        Assertions.assertTrue(summary.getLearnedNonWorkdayRatio() >= 0.28 && summary.getLearnedNonWorkdayRatio() <= 0.36,
                "应准确推导非工作日/工作日比例: " + summary.getLearnedNonWorkdayRatio());

        // 1. 核验所有已填月目标严格守恒
        for (Map.Entry<Integer, Double> e : monthlyTargets.entrySet()) {
            Assertions.assertEquals(e.getValue(), sumMonth(rows, e.getKey()), 1.0,
                    e.getKey() + "月总电量必须严格守恒");
        }

        // 2. 核验 7月(Sub-case 1A)：2026-07-08 精确锁定 2000 kWh，且月总量 50000 kWh，残差合理落入非工作日
        Assertions.assertEquals(2000.0, sumDate(rows, LocalDate.of(2026, 7, 8)), 0.5);
        EnergyCalibrationSummaryDto.MonthCalibrationReport julRep = summary.getMonths().get(6);
        Assertions.assertEquals(2000.0, julRep.getWorkdayAvgKwh(), 1.0);
        Assertions.assertNotNull(julRep.getNonWorkdayAvgKwh());
        Assertions.assertTrue(julRep.getNonWorkdayAvgKwh() > 100.0 && julRep.getNonWorkdayAvgKwh() < 2000.0);

        // 3. 核验 8月(Sub-case 1B)：两个同年典型日均精确锁定，月总量 77000 kWh 严格守恒
        Assertions.assertEquals(3000.0, sumDate(rows, LocalDate.of(2026, 8, 10)), 0.5);
        Assertions.assertEquals(1000.0, sumDate(rows, LocalDate.of(2026, 8, 15)), 0.5);

        // 4. 核验 3月(无自身典型日)：继承了约 0.30~0.35 的非工作日/工作日结构比例
        EnergyCalibrationSummaryDto.MonthCalibrationReport marRep = summary.getMonths().get(2);
        Assertions.assertNotNull(marRep.getWorkdayAvgKwh());
        Assertions.assertNotNull(marRep.getNonWorkdayAvgKwh());
        double marRatio = marRep.getNonWorkdayAvgKwh() / marRep.getWorkdayAvgKwh();
        Assertions.assertTrue(marRatio >= 0.20 && marRatio <= 0.45,
                "3月应继承典型日推导出的低非工作日占比，实际=" + marRatio);

        // 5. 核验 10月(极端冲突)：月总量严格守恒 30000 kWh、无负值且产生预警
        Assertions.assertFalse(summary.getWarnings().isEmpty());
        for (LoadSimulated8760 r : rows) {
            Assertions.assertTrue(r.getActivePower().doubleValue() >= 0.0, "功率不得为负");
        }

        // 6. 核验典型日达标明细包含跨年标记
        Assertions.assertEquals(6, summary.getTypicalDays().size());
        boolean foundCrossYear = summary.getTypicalDays().stream()
                .anyMatch(td -> "2025-01-15".equals(td.getDataDate()) && Boolean.TRUE.equals(td.getCrossYear()));
        Assertions.assertTrue(foundCrossYear, "2025-01-15 应标记为跨年参考");
    }

    @Test
    public void testColdStartZeroHourlyDataWithMonthlyAndTypicalDayAnchors() throws Exception {
        // 1. 创建一个完全没有 24h 表计实测数据与手工日的新项目
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-COLD-" + System.currentTimeMillis());
        proj.setProjectName("无24h曲线分月+典型日冷启动测试");
        proj.setSceneType("SCHOOL");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        // 2. 校验无数据且无校准目标时返回友好错误而非 500
        mockMvc.perform(post("/api/loadsim/simulate/generate8760")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"projectId\":%d,\"simYear\":2026}", pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        // 3. 保存分月电量 + 3个具体日期典型日单日总用电量配置
        Map<String, Object> savePayload = new LinkedHashMap<>();
        savePayload.put("projectId", pid);
        savePayload.put("simYear", 2026);
        savePayload.put("calibrationMode", "BASELOAD_PRESERVING");
        Map<Integer, Double> monthly = new TreeMap<>();
        double[] monthBills = {65000, 48000, 62000, 58000, 64000, 72000, 46000, 42000, 68000, 61000, 63000, 70000};
        for (int m = 1; m <= 12; m++) {
            monthly.put(m, monthBills[m - 1]);
        }
        savePayload.put("monthlyTargetEnergies", monthly);
        savePayload.put("typicalDayEnergies", Arrays.asList(
                new TypicalDayEnergyAnchor("2025-01-15", 2600.0, null, true, "上年冬季典型工作日"),
                new TypicalDayEnergyAnchor("2026-07-08", 1800.0, null, true, "7月典型工作日"),
                new TypicalDayEnergyAnchor("2026-07-11", 650.0, null, true, "7月典型周末")
        ));

        mockMvc.perform(post("/api/loadsim/simulate/calibration-config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(savePayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.hasCleanHourlyData").value(false))
                .andExpect(jsonPath("$.data.calendarMonthDayCounts.length()").value(12))
                .andExpect(jsonPath("$.data.config.typicalDayEnergies.length()").value(3));

        // 4. 在零 24h 曲线下直接执行 generate8760，核验冷启动成功并严格守恒月度电量与锁定典型日
        String genResp = mockMvc.perform(post("/api/loadsim/simulate/generate8760")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(savePayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.totalHours").value(8760))
                .andExpect(jsonPath("$.data.algorithmCode").value("TEMPLATE_CALIBRATION"))
                .andExpect(jsonPath("$.data.knownDaysCount").value(0))
                .andExpect(jsonPath("$.data.simulatedDaysCount").value(365))
                .andExpect(jsonPath("$.calibrationSummary.coldStartUsed").value(true))
                .andExpect(jsonPath("$.calibrationSummary.calibrationType").value("MONTHLY_AND_TYPICAL"))
                .andExpect(jsonPath("$.calibrationSummary.typicalDays.length()").value(3))
                .andReturn().getResponse().getContentAsString();

        long taskId = objectMapper.readTree(genResp).path("data").path("taskId").asLong();
        List<LoadSimulated8760> savedRows = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, taskId)
                        .orderByAsc(LoadSimulated8760::getHourOfYear));
        Assertions.assertEquals(8760, savedRows.size());
        Assertions.assertTrue(savedRows.stream().allMatch(r -> "TEMPLATE_CALIBRATED".equals(r.getDataSourceType())));

        for (int m = 1; m <= 12; m++) {
            Assertions.assertEquals(monthBills[m - 1], sumMonth(savedRows, m), 1.5, m + "月总电量应与账单严格一致");
        }
        Assertions.assertEquals(1800.0, sumDate(savedRows, LocalDate.of(2026, 7, 8)), 0.5, "2026-07-08 应精确锁定 1800 kWh");
        Assertions.assertEquals(650.0, sumDate(savedRows, LocalDate.of(2026, 7, 11)), 0.5, "2026-07-11 应精确锁定 650 kWh");
    }

    @Test
    public void testMultiMeterIndependentCalibrationAndHourlyMerge() throws Exception {
        // 1. 创建医院多表项目，并为 1#门诊楼表计 导入 2 天实测 24h 曲线（2#住院楼与 3#空调专变无 24h 曲线，走各自场景冷启动）
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-MM-HOSP-" + System.currentTimeMillis());
        proj.setProjectName("某医院多表号分表校准合算测试");
        proj.setSceneType("HOSPITAL_24H");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        StringBuilder csv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int d = 1; d <= 2; d++) {
            LocalDate date = LocalDate.of(2026, 7, d);
            for (int h = 0; h < 24; h++) {
                double p = (h <= 5) ? 30.0 : ((h >= 8 && h <= 17) ? 110.0 : 50.0);
                csv.append(String.format("%s,表计采样,%02d:00,%.2f,%.2f\n", date, h, p, p * 0.15));
            }
        }
        rawImportService.importCsvText(pid, csv.toString(), "outpatient.csv", "1#门诊楼总表", "M_OUT", "门诊表实测");

        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        // 2. 核验 calibration-config 自动发现已导入表号 M_OUT
        mockMvc.perform(get("/api/loadsim/simulate/calibration-config")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(pid))
                        .param("simYear", "2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.knownMeters[0].meterCode").value("M_OUT"))
                .andExpect(jsonPath("$.data.knownMeters[0].hasHourlyData").value(true));

        // 3. 构造 3 块启用表 + 1 块停用表（各表典型日日期故意错开，验证独立校准后逐时合表不受日期对齐限制）
        MeterCalibrationConfig mOut = new MeterCalibrationConfig("M_OUT", "1#门诊楼总表");
        mOut.setSceneType("OFFICE");
        Map<Integer, Double> outBills = new TreeMap<>();
        double[] outArr = {42000, 38000, 41000, 40000, 43000, 48000, 50000, 51000, 45000, 41000, 42000, 46000};
        for (int m = 1; m <= 12; m++) outBills.put(m, outArr[m - 1]);
        mOut.setMonthlyTargetEnergies(outBills);
        mOut.setTypicalDayEnergies(Arrays.asList(
                new TypicalDayEnergyAnchor("2026-07-08", 1800.0, null, true, "门诊工作日"),
                new TypicalDayEnergyAnchor("2026-07-11", 650.0, null, true, "门诊周末")
        ));

        MeterCalibrationConfig mIn = new MeterCalibrationConfig("M_IN", "2#住院楼总表");
        mIn.setSceneType("HOSPITAL_24H");
        Map<Integer, Double> inBills = new TreeMap<>();
        double[] inArr = {86000, 78000, 84000, 82000, 85000, 90000, 94000, 95000, 88000, 84000, 85000, 90000};
        for (int m = 1; m <= 12; m++) inBills.put(m, inArr[m - 1]);
        mIn.setMonthlyTargetEnergies(inBills);
        mIn.setTypicalDayEnergies(Arrays.asList(
                new TypicalDayEnergyAnchor("2026-07-15", 3100.0, null, true, "住院工作日"),
                new TypicalDayEnergyAnchor("2026-07-19", 2800.0, null, true, "住院周末")
        ));

        MeterCalibrationConfig mChiller = new MeterCalibrationConfig("M_CHILLER", "3#空调制冷专变");
        mChiller.setSceneType("GENERAL");
        Map<Integer, Double> chillerBills = new TreeMap<>();
        chillerBills.put(1, 5000.0);
        chillerBills.put(6, 32000.0);
        chillerBills.put(7, 45000.0);
        chillerBills.put(8, 46000.0);
        chillerBills.put(9, 24000.0);
        mChiller.setMonthlyTargetEnergies(chillerBills);
        mChiller.setTypicalDayEnergies(Collections.singletonList(
                new TypicalDayEnergyAnchor("2026-07-22", 1600.0, null, true, "空调夏季工作日")
        ));

        MeterCalibrationConfig mBackup = new MeterCalibrationConfig("M_BACKUP", "4#备用表(停用)");
        mBackup.setEnabled(false);
        mBackup.setMonthlyTargetEnergies(Collections.singletonMap(7, 999999.0));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("projectId", pid);
        payload.put("simYear", 2026);
        payload.put("calibrationMode", "BASELOAD_PRESERVING");
        payload.put("multiMeterCalibrationEnabled", true);
        payload.put("meterCalibrations", Arrays.asList(mOut, mIn, mChiller, mBackup));

        // 4. 保存多表配置并回读核验
        mockMvc.perform(post("/api/loadsim/simulate/calibration-config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.config.multiMeterCalibrationEnabled").value(true))
                .andExpect(jsonPath("$.data.config.meterCalibrations.length()").value(4));

        // 5. 执行多表独立校准 + 逐时合表生成 8760
        String genResp = mockMvc.perform(post("/api/loadsim/simulate/generate8760")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.totalHours").value(8760))
                .andExpect(jsonPath("$.data.algorithmCode").value("MULTI_METER_CALIBRATION"))
                .andExpect(jsonPath("$.calibrationSummary.multiMeterMerged").value(true))
                .andExpect(jsonPath("$.calibrationSummary.activeMeterCount").value(3))
                .andExpect(jsonPath("$.calibrationSummary.calibrationType").value("MULTI_METER_MERGED"))
                .andExpect(jsonPath("$.calibrationSummary.meterSummaries.length()").value(3))
                .andExpect(jsonPath("$.calibrationSummary.meterSummaries[0].dataSourceMode").value("RAW_METER_CURVE"))
                .andExpect(jsonPath("$.calibrationSummary.meterSummaries[1].dataSourceMode").value("TEMPLATE_COLD_START"))
                .andExpect(jsonPath("$.calibrationSummary.meterSummaries[2].dataSourceMode").value("TEMPLATE_COLD_START"))
                .andReturn().getResponse().getContentAsString();

        JsonNode root = objectMapper.readTree(genResp);
        long taskId = root.path("data").path("taskId").asLong();
        JsonNode meterSums = root.path("calibrationSummary").path("meterSummaries");
        double sumMetersAfter = meterSums.get(0).path("totalAfterEnergyKwh").asDouble()
                + meterSums.get(1).path("totalAfterEnergyKwh").asDouble()
                + meterSums.get(2).path("totalAfterEnergyKwh").asDouble();
        double shareSum = meterSums.get(0).path("sharePct").asDouble()
                + meterSums.get(1).path("sharePct").asDouble()
                + meterSums.get(2).path("sharePct").asDouble();
        Assertions.assertEquals(100.0, shareSum, 0.2, "各启用表计电量占比之和应为 100%");
        Assertions.assertEquals(sumMetersAfter, root.path("calibrationSummary").path("totalAfterEnergyKwh").asDouble(), 1.0);
        Assertions.assertTrue(root.path("calibrationSummary").path("warnings").size() > 0, "缺月表计应输出合表缺月提醒");

        List<LoadSimulated8760> savedRows = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, taskId)
                        .orderByAsc(LoadSimulated8760::getHourOfYear));
        Assertions.assertEquals(8760, savedRows.size());

        // 核验 3 块表账单均齐备的月份(1、6、7、8、9月)，合表总电量严格等于三表账单之和（且不含停用表 999999）
        int[] fullBillMonths = {1, 6, 7, 8, 9};
        for (int m : fullBillMonths) {
            double expectedSum = outBills.get(m) + inBills.get(m) + chillerBills.get(m);
            Assertions.assertEquals(expectedSum, sumMonth(savedRows, m), 2.5,
                    m + "月合表总电量应严格等于三块启用表计账单之和");
        }

        // 6. 核验启用了空表(既无实测曲线也无电量目标)时返回明确校验提示
        MeterCalibrationConfig emptyMeter = new MeterCalibrationConfig("M_EMPTY", "空白表");
        Map<String, Object> badPayload = new LinkedHashMap<>();
        badPayload.put("projectId", pid);
        badPayload.put("simYear", 2026);
        badPayload.put("multiMeterCalibrationEnabled", true);
        badPayload.put("meterCalibrations", Collections.singletonList(emptyMeter));
        mockMvc.perform(post("/api/loadsim/simulate/generate8760")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));
    }

    @Test
    public void testHistoricalMultiYearMonthlyResolutionAndCalendarNormalization() {
        HistoricalMonthlyTargetResolver resolver = new HistoricalMonthlyTargetResolver();
        Map<LocalDate, String> calMap = new HashMap<>();
        calMap.putAll(calendarService.ensureAndGetYearCalendarMap(2024));
        calMap.putAll(calendarService.ensureAndGetYearCalendarMap(2025));
        calMap.putAll(calendarService.ensureAndGetYearCalendarMap(2026));

        Map<Integer, Map<Integer, Double>> hist = new TreeMap<>();
        Map<Integer, Double> y2024 = new TreeMap<>();
        y2024.put(1, 50000.0);
        y2024.put(2, 29000.0); // 2024 闰年 2月 29天
        y2024.put(11, 52000.0);
        y2024.put(12, 54000.0);
        hist.put(2024, y2024);

        Map<Integer, Double> y2025 = new TreeMap<>();
        y2025.put(1, 48000.0); // 2025 春节在1月底(1/28~2/4)
        y2025.put(2, 46000.0);
        y2025.put(5, 58000.0);
        y2025.put(6, 66000.0);
        y2025.put(7, 75000.0);
        hist.put(2025, y2025);

        Map<Integer, Double> y2026 = new TreeMap<>();
        y2026.put(1, 55000.0);
        y2026.put(2, 42000.0);
        hist.put(2026, y2026);

        // 1. LATEST_AVAILABLE + EXACT_HISTORY：1-2月取2026、5-7月取2025、11-12月由2024自动补齐
        HistoricalMonthlyTargetResolver.ResolutionResult rLatest = resolver.resolve(
                2026, true, "OFFICE", hist, null,
                HistoricalMonthlyTargetResolver.RULE_LATEST_AVAILABLE, null,
                HistoricalMonthlyTargetResolver.ADJUST_EXACT_HISTORY, null, calMap);
        Assertions.assertTrue(rLatest.isUsedHistoricalMultiYear());
        Assertions.assertEquals(55000.0, rLatest.getEffectiveMonthlyTargets().get(1), 0.01);
        Assertions.assertEquals("2026年", rLatest.getMonthMetas().get(1).getSourceYearLabel());
        Assertions.assertEquals(75000.0, rLatest.getEffectiveMonthlyTargets().get(7), 0.01);
        Assertions.assertEquals("2025年", rLatest.getMonthMetas().get(7).getSourceYearLabel());
        Assertions.assertEquals(52000.0, rLatest.getEffectiveMonthlyTargets().get(11), 0.01);
        Assertions.assertEquals("2024年", rLatest.getMonthMetas().get(11).getSourceYearLabel());
        Assertions.assertEquals(1.0, rLatest.getMonthMetas().get(11).getCalendarAdjustFactor(), 1e-4);

        // 2. SINGLE_YEAR(2025) + EXACT_HISTORY：仅使用 2025 年
        HistoricalMonthlyTargetResolver.ResolutionResult rSingle = resolver.resolve(
                2026, true, "OFFICE", hist, null,
                HistoricalMonthlyTargetResolver.RULE_SINGLE_YEAR, 2025,
                HistoricalMonthlyTargetResolver.ADJUST_EXACT_HISTORY, null, calMap);
        Assertions.assertEquals(5, rSingle.getEffectiveMonthlyTargets().size());
        Assertions.assertEquals(48000.0, rSingle.getEffectiveMonthlyTargets().get(1), 0.01);
        Assertions.assertNull(rSingle.getEffectiveMonthlyTargets().get(11));

        // 3. MULTI_YEAR_AVG + EXACT_HISTORY：1月取 2024/2025/2026 三年均值
        HistoricalMonthlyTargetResolver.ResolutionResult rAvg = resolver.resolve(
                2026, true, "OFFICE", hist, null,
                HistoricalMonthlyTargetResolver.RULE_MULTI_YEAR_AVG, null,
                HistoricalMonthlyTargetResolver.ADJUST_EXACT_HISTORY, null, calMap);
        Assertions.assertEquals((50000.0 + 48000.0 + 55000.0) / 3.0, rAvg.getEffectiveMonthlyTargets().get(1), 0.05);
        Assertions.assertTrue(rAvg.getMonthMetas().get(1).getSourceYearLabel().contains("3年"));

        // 4. CALENDAR_NORMALIZED：验证 2024 闰年2月(29天) -> 2026 2月(28天) 下调，且 2025 春节跨月 -> 2026(春节在2月)
        Map<Integer, Map<Integer, Double>> hist2024Only = Collections.singletonMap(
                2024, Collections.singletonMap(2, 29000.0));
        HistoricalMonthlyTargetResolver.ResolutionResult rLeap = resolver.resolve(
                2026, true, "MUNICIPAL_STREETLIGHT", hist2024Only, null,
                HistoricalMonthlyTargetResolver.RULE_SINGLE_YEAR, 2024,
                HistoricalMonthlyTargetResolver.ADJUST_CALENDAR_NORMALIZED, null, calMap);
        // 市政路灯日类型权重全为 1.0，2024年2月29天 -> 2026年2月28天 应精确等于 28000 kWh
        Assertions.assertEquals(28000.0, rLeap.getEffectiveMonthlyTargets().get(2), 1.0);
        Assertions.assertTrue(rLeap.getMonthMetas().get(2).getCalendarAdjustFactor() < 0.97);

        Map<Integer, Map<Integer, Double>> hist2025Spring = Collections.singletonMap(2025, y2025);
        HistoricalMonthlyTargetResolver.ResolutionResult rSpring = resolver.resolve(
                2026, true, "OFFICE", hist2025Spring, null,
                HistoricalMonthlyTargetResolver.RULE_SINGLE_YEAR, 2025,
                HistoricalMonthlyTargetResolver.ADJUST_CALENDAR_NORMALIZED, null, calMap);
        // 2025年1月底放春节假而2026年1月仅元旦(工作日更多)，故2026年1月折算系数应 > 1.0；
        // 2026年春节完整落在2月(工作日明显少于2025年2月)，故2026年2月折算系数应 < 1.0
        Assertions.assertTrue(rSpring.getMonthMetas().get(1).getCalendarAdjustFactor() > 1.02,
                "2026年1月工作日多于2025年1月，办公楼折算系数应 > 1.02，实际=" + rSpring.getMonthMetas().get(1).getCalendarAdjustFactor());
        Assertions.assertTrue(rSpring.getMonthMetas().get(2).getCalendarAdjustFactor() < 0.96,
                "2026年2月含春节长假工作日少于2025年2月，办公楼折算系数应 < 0.96，实际=" + rSpring.getMonthMetas().get(2).getCalendarAdjustFactor());
    }

    @Test
    public void testCrossYear2025RawDataAndMultiYearBillsTo2026Simulation() throws Exception {
        // 1. 创建目标模拟年为 2026 的项目，仅导入 2025 年 2 天实测 24h 负荷曲线
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-XYYR-" + System.currentTimeMillis());
        proj.setProjectName("2025年实测+多年度账单模拟2026全链路测试");
        proj.setSceneType("OFFICE");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        StringBuilder csv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        LocalDate[] sampleDates = {LocalDate.of(2025, 7, 15), LocalDate.of(2025, 7, 19)};
        for (LocalDate date : sampleDates) {
            boolean weekend = date.getDayOfWeek().getValue() >= 6;
            for (int h = 0; h < 24; h++) {
                double p = weekend
                        ? ((h <= 5) ? 25.0 : 40.0)
                        : ((h <= 5) ? 30.0 : ((h >= 8 && h <= 17) ? 130.0 : 55.0));
                csv.append(String.format("%s,表计采样,%02d:00,%.2f,%.2f\n", date, h, p, p * 0.15));
            }
        }
        rawImportService.importCsvText(pid, csv.toString(), "raw_2025.csv", "总表", "M_2025", "2025年实测");

        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        // 2. 核验 calibration-config 返回 rawDataYears=[2025] 且返回跨年多年度日历天数 map (含 2024/2025/2026)
        mockMvc.perform(get("/api/loadsim/simulate/calibration-config")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(pid))
                        .param("simYear", "2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.rawDataYears[0]").value(2025))
                .andExpect(jsonPath("$.data.calendarMonthDayCountsByYear['2025'].length()").value(12))
                .andExpect(jsonPath("$.data.calendarMonthDayCountsByYear['2026'].length()").value(12));

        // 3. 构造 2024 + 2025 两年度历史月账单 + 2025年典型日单日总电量，保存并模拟 2026 年（最新年度优先 + 原值对账）
        Map<Integer, Map<Integer, Double>> histBills = new TreeMap<>();
        Map<Integer, Double> bills2024 = new TreeMap<>();
        bills2024.put(1, 52000.0);
        bills2024.put(11, 54000.0);
        bills2024.put(12, 56000.0);
        histBills.put(2024, bills2024);

        Map<Integer, Double> bills2025 = new TreeMap<>();
        double[] arr2025 = {50000, 44000, 53000, 51000, 55000, 62000, 68000, 70000, 59000, 52000};
        for (int m = 1; m <= 10; m++) {
            bills2025.put(m, arr2025[m - 1]);
        }
        histBills.put(2025, bills2025);

        Map<String, Object> reqPayload = new LinkedHashMap<>();
        reqPayload.put("projectId", pid);
        reqPayload.put("simYear", 2026);
        reqPayload.put("calibrationMode", "BASELOAD_PRESERVING");
        reqPayload.put("monthlyAggregationRule", "LATEST_AVAILABLE");
        reqPayload.put("crossYearCalendarAdjust", "EXACT_HISTORY");
        reqPayload.put("historicalMonthlyEnergies", histBills);
        reqPayload.put("typicalDayEnergies", Arrays.asList(
                new TypicalDayEnergyAnchor("2025-07-15", 2500.0, null, true, "2025夏工作日"),
                new TypicalDayEnergyAnchor("2025-07-19", 1000.0, null, true, "2025夏周末")
        ));

        // 保存配置并回读核验多年度结构完整落库
        mockMvc.perform(post("/api/loadsim/simulate/calibration-config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.config.monthlyAggregationRule").value("LATEST_AVAILABLE"))
                .andExpect(jsonPath("$.data.config.historicalMonthlyEnergies['2025']['7']").value(68000.0))
                .andExpect(jsonPath("$.data.config.historicalMonthlyEnergies['2024']['12']").value(56000.0));

        // 执行 2026 年 8760 模拟
        String genResp = mockMvc.perform(post("/api/loadsim/simulate/generate8760")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.totalHours").value(8760))
                .andExpect(jsonPath("$.calibrationSummary.monthlyAggregationRule").value("LATEST_AVAILABLE"))
                .andExpect(jsonPath("$.calibrationSummary.crossYearCalendarAdjust").value("EXACT_HISTORY"))
                .andExpect(jsonPath("$.calibrationSummary.months[0].sourceYearLabel").value("2025年"))
                .andExpect(jsonPath("$.calibrationSummary.months[10].sourceYearLabel").value("2024年"))
                .andExpect(jsonPath("$.calibrationSummary.months[11].sourceYearLabel").value("2024年"))
                .andReturn().getResponse().getContentAsString();

        long taskId = objectMapper.readTree(genResp).path("data").path("taskId").asLong();
        List<LoadSimulated8760> savedRows = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, taskId)
                        .orderByAsc(LoadSimulated8760::getHourOfYear));
        Assertions.assertEquals(8760, savedRows.size());
        Assertions.assertEquals(50000.0, sumMonth(savedRows, 1), 1.5, "1月应取2025年账单");
        Assertions.assertEquals(68000.0, sumMonth(savedRows, 7), 1.5, "7月应取2025年账单");
        Assertions.assertEquals(54000.0, sumMonth(savedRows, 11), 1.5, "11月应由2024年自动补齐");
        Assertions.assertEquals(56000.0, sumMonth(savedRows, 12), 1.5, "12月应由2024年自动补齐");

        // 4. 切换为 CALENDAR_NORMALIZED 再跑一次，验证 2026 年 1 月(春节错位)自动上调且落库总电量等于折算后目标
        reqPayload.put("crossYearCalendarAdjust", "CALENDAR_NORMALIZED");
        String normResp = mockMvc.perform(post("/api/loadsim/simulate/generate8760")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.calibrationSummary.crossYearCalendarAdjust").value("CALENDAR_NORMALIZED"))
                .andReturn().getResponse().getContentAsString();

        JsonNode normRoot = objectMapper.readTree(normResp);
        double janFactor = normRoot.path("calibrationSummary").path("months").get(0).path("calendarAdjustFactor").asDouble();
        double janTarget = normRoot.path("calibrationSummary").path("months").get(0).path("targetEnergyKwh").asDouble();
        Assertions.assertTrue(janFactor > 1.01, "跨年日历折算下2026年1月系数应>1.01，实际=" + janFactor);
        long normTaskId = normRoot.path("data").path("taskId").asLong();
        List<LoadSimulated8760> normRows = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, normTaskId)
                        .orderByAsc(LoadSimulated8760::getHourOfYear));
        Assertions.assertEquals(janTarget, sumMonth(normRows, 1), 1.5, "日历折算后1月电量应严格匹配折算目标");
    }

    private Map<LocalDate, String> buildSimpleCalendar(int... years) {
        Map<LocalDate, String> map = new HashMap<>();
        for (int y : years) {
            LocalDate start = LocalDate.of(y, 1, 1);
            LocalDate end = LocalDate.of(y, 12, 31);
            for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
                int dow = d.getDayOfWeek().getValue();
                map.put(d, (dow == 6 || dow == 7) ? "NON_WORKDAY" : "WORKDAY");
            }
        }
        return map;
    }

    private double sumDate(List<LoadSimulated8760> rows, LocalDate targetDate) {
        double sum = 0.0;
        for (LoadSimulated8760 r : rows) {
            if (targetDate.equals(r.getDataDate()) && r.getActivePower() != null) {
                sum += r.getActivePower().doubleValue();
            }
        }
        return sum;
    }

    private List<LoadSimulated8760> buildSynthetic8760(int year) {
        List<LoadSimulated8760> rows = new ArrayList<>(8760);
        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        int hoy = 1;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (d.isLeapYear() && d.getMonthValue() == 2 && d.getDayOfMonth() == 29) {
                continue;
            }
            for (int h = 0; h < 24; h++) {
                double p = (h <= 5) ? 50.0 : ((h >= 8 && h <= 17) ? 150.0 : 80.0);
                LoadSimulated8760 r = new LoadSimulated8760();
                r.setProjectId(1L);
                r.setSimYear(year);
                r.setHourOfYear(hoy++);
                r.setDataDate(d);
                r.setMonthNum(d.getMonthValue());
                r.setDayType("WORKDAY");
                r.setTimePoint(String.format("%02d:00", h));
                r.setHourIndex(h);
                r.setActivePower(BigDecimal.valueOf(p));
                r.setReactivePower(BigDecimal.valueOf(p * 0.15));
                r.setDataSourceType("SAME_MONTH_SIM");
                rows.add(r);
            }
        }
        return rows;
    }

    private double sumMonth(List<LoadSimulated8760> rows, int month) {
        double sum = 0.0;
        for (LoadSimulated8760 r : rows) {
            if (r.getMonthNum() == month && r.getActivePower() != null) {
                sum += r.getActivePower().doubleValue();
            }
        }
        return sum;
    }
}
