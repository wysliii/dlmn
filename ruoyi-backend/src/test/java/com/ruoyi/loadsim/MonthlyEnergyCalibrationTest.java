package com.ruoyi.loadsim;

import com.ruoyi.loadsim.algorithm.MonthlyEnergyCalibrator;
import com.ruoyi.loadsim.domain.EnergyCalibrationSummaryDto;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadSimulated8760;
import com.ruoyi.loadsim.mapper.LoadSimulated8760Mapper;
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
