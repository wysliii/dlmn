package com.ruoyi.loadsim;

import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.LicenseException;
import com.ruoyi.core.api.LicenseStatus;
import com.ruoyi.core.api.dto.TimeSeriesInput;
import com.ruoyi.core.api.dto.TimeSeriesValidationInput;
import com.ruoyi.core.api.dto.TimeSeriesValidationResult;
import com.ruoyi.core.api.kernel.TimeSeriesKernel;
import com.ruoyi.core.internal.algo.TimeSeriesKernelImpl;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysUserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.lang.reflect.Constructor;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 8760 负荷模拟精度验证（ASHRAE Guideline 14 留出交叉验证 & 算法横向对比）单元测试与集成测试。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class SimulationValidationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadRawImportService rawImportService;

    @Autowired
    private SysUserService userService;

    @Autowired
    private SysMenuService menuService;

    @Test
    public void testKernelValidationMetricsAndStrategies() {
        TimeSeriesKernelImpl kernel = new TimeSeriesKernelImpl(new Runnable() {
            @Override
            public void run() {
            }
        });

        Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> knownMap = new LinkedHashMap<>();
        Map<LocalDate, String> calendarMap = new LinkedHashMap<>();

        // 构造 2026-07-01 ~ 2026-07-28 共 28 天周期规律极强的合成实测数据（工作日/非工作日/寒暑假）
        LocalDate start = LocalDate.of(2026, 7, 1);
        for (int d = 0; d < 28; d++) {
            LocalDate date = start.plusDays(d);
            DayOfWeek dow = date.getDayOfWeek();
            String dayType;
            if (d >= 21) {
                dayType = "VACATION";
            } else if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                dayType = "NON_WORKDAY";
            } else {
                dayType = "WORKDAY";
            }
            calendarMap.put(date, dayType);

            Map<Integer, TimeSeriesInput.KnownHourSample> hours = new LinkedHashMap<>();
            for (int h = 0; h < 24; h++) {
                double base = "WORKDAY".equals(dayType) ? 120.0 : ("VACATION".equals(dayType) ? 55.0 : 80.0);
                double shape = (h >= 8 && h <= 17) ? 1.8 : 0.7;
                double active = base * shape + Math.sin(h * Math.PI / 12.0) * 8.0 + 10.0;
                hours.put(h, new TimeSeriesInput.KnownHourSample(active, active * 0.15, "表计采样", "NORMAL"));
            }
            knownMap.put(date, hours);
        }

        // 1. FIVE_FOLD_BLOCK 验证
        TimeSeriesValidationInput fiveFoldInput = new TimeSeriesValidationInput();
        fiveFoldInput.setSimYear(2026);
        fiveFoldInput.setAlgorithmCode("STL_FOURIER_AR");
        fiveFoldInput.setSplitStrategy("FIVE_FOLD_BLOCK");
        fiveFoldInput.setCompareAlgorithms(Boolean.TRUE);
        fiveFoldInput.setKnownDayMap(knownMap);
        fiveFoldInput.setCalendarMap(calendarMap);

        TimeSeriesValidationResult res = kernel.validateSimulation(fiveFoldInput);
        Assertions.assertTrue(Boolean.TRUE.equals(res.getEvaluable()));
        Assertions.assertEquals(28, res.getTotalCleanDays());
        Assertions.assertEquals(28, res.getEvaluatedDays());
        Assertions.assertEquals(28 * 24, res.getEvaluatedHours());
        Assertions.assertEquals(5, res.getFoldCount());
        Assertions.assertNotNull(res.getOverallMetrics());
        Assertions.assertNotNull(res.getOverallMetrics().getNmbePct());
        Assertions.assertNotNull(res.getOverallMetrics().getCvRmsePct());
        Assertions.assertNotNull(res.getOverallMetrics().getR2());
        Assertions.assertTrue(Math.abs(res.getOverallMetrics().getNmbePct()) <= 10.0);
        Assertions.assertTrue(res.getOverallMetrics().getCvRmsePct() <= 30.0);
        Assertions.assertTrue(res.getOverallMetrics().getR2() > 0.75);
        Assertions.assertTrue(Boolean.TRUE.equals(res.getOverallMetrics().getAshrae14HourlyPass()));
        Assertions.assertNotNull(res.getOverallMetrics().getLdcTop10NmbePct());
        Assertions.assertNotNull(res.getOverallMetrics().getLdcTop20NmbePct());
        Assertions.assertEquals(3, res.getDayTypeMetrics().size());
        Assertions.assertEquals(3, res.getAlgorithmComparisons().size());
        Assertions.assertNotNull(res.getRecommendedAlgorithm());
        Assertions.assertFalse(res.getLdcCurve().isEmpty());
        Assertions.assertTrue(res.getLdcCurve().size() <= 100);
        Assertions.assertEquals(28, res.getDayDetails().size());

        // 2. WEEKLY_BLOCK 验证
        TimeSeriesValidationInput weeklyInput = new TimeSeriesValidationInput();
        weeklyInput.setSimYear(2026);
        weeklyInput.setSplitStrategy("WEEKLY_BLOCK");
        weeklyInput.setHoldoutRatio(0.20);
        weeklyInput.setCompareAlgorithms(Boolean.FALSE);
        weeklyInput.setKnownDayMap(knownMap);
        weeklyInput.setCalendarMap(calendarMap);

        TimeSeriesValidationResult weeklyRes = kernel.validateSimulation(weeklyInput);
        Assertions.assertTrue(Boolean.TRUE.equals(weeklyRes.getEvaluable()));
        Assertions.assertEquals(1, weeklyRes.getFoldCount());
        Assertions.assertTrue(weeklyRes.getEvaluatedDays() >= 1 && weeklyRes.getEvaluatedDays() < 28);

        // 3. STRATIFIED_RANDOM 可复现性验证
        TimeSeriesValidationInput randInput1 = new TimeSeriesValidationInput();
        randInput1.setSimYear(2026);
        randInput1.setSplitStrategy("STRATIFIED_RANDOM");
        randInput1.setHoldoutRatio(0.20);
        randInput1.setRandomSeed(12345L);
        randInput1.setCompareAlgorithms(Boolean.FALSE);
        randInput1.setKnownDayMap(knownMap);
        randInput1.setCalendarMap(calendarMap);

        TimeSeriesValidationResult randRes1 = kernel.validateSimulation(randInput1);
        TimeSeriesValidationResult randRes2 = kernel.validateSimulation(randInput1);
        Assertions.assertTrue(Boolean.TRUE.equals(randRes1.getEvaluable()));
        Assertions.assertEquals(randRes1.getOverallMetrics().getCvRmsePct(), randRes2.getOverallMetrics().getCvRmsePct());
        Assertions.assertEquals(randRes1.getDayDetails().size(), randRes2.getDayDetails().size());
    }

    @Test
    public void testKernelInsufficientDataExclusionWarningCrossYearAndMultiMeter() {
        TimeSeriesKernelImpl kernel = new TimeSeriesKernelImpl(new Runnable() {
            @Override
            public void run() {
            }
        });

        // 1. 仅 1 天数据 + 3 天被标为 ABNORMAL_EXCLUDED（剔除率 75% > 25%）
        Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> oneDayPlusExcluded = new LinkedHashMap<>();
        for (int d = 0; d < 4; d++) {
            LocalDate date = LocalDate.of(2025, 11, 1 + d);
            String q = d == 0 ? "NORMAL" : "ABNORMAL_EXCLUDED";
            Map<Integer, TimeSeriesInput.KnownHourSample> hours = new LinkedHashMap<>();
            for (int h = 0; h < 24; h++) {
                hours.put(h, new TimeSeriesInput.KnownHourSample(100.0, 15.0, "表计采样", q));
            }
            oneDayPlusExcluded.put(date, hours);
        }

        TimeSeriesValidationInput insufficientInput = new TimeSeriesValidationInput();
        insufficientInput.setSimYear(2026);
        insufficientInput.setKnownDayMap(oneDayPlusExcluded);
        TimeSeriesValidationResult insufficientRes = kernel.validateSimulation(insufficientInput);
        Assertions.assertFalse(Boolean.TRUE.equals(insufficientRes.getEvaluable()));
        Assertions.assertEquals("NOT_EVALUABLE", insufficientRes.getComplianceGrade());
        Assertions.assertEquals(1, insufficientRes.getTotalCleanDays());
        Assertions.assertEquals(3, insufficientRes.getExcludedAbnormalDays());
        Assertions.assertTrue(insufficientRes.getWarnings().stream().anyMatch(w -> w.contains("25%")));

        // 2. 跨年实测数据（2025 年数据验证 simYear=2026）
        Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> crossYearMap = new LinkedHashMap<>();
        for (int d = 0; d < 6; d++) {
            LocalDate date = LocalDate.of(2025, 8, 1 + d);
            Map<Integer, TimeSeriesInput.KnownHourSample> hours = new LinkedHashMap<>();
            for (int h = 0; h < 24; h++) {
                hours.put(h, new TimeSeriesInput.KnownHourSample(150.0 + h * 2.0, 20.0, "表计采样", "NORMAL"));
            }
            crossYearMap.put(date, hours);
        }
        TimeSeriesValidationInput crossYearInput = new TimeSeriesValidationInput();
        crossYearInput.setSimYear(2026);
        crossYearInput.setKnownDayMap(crossYearMap);
        crossYearInput.setCompareAlgorithms(Boolean.FALSE);
        TimeSeriesValidationResult crossYearRes = kernel.validateSimulation(crossYearInput);
        Assertions.assertTrue(Boolean.TRUE.equals(crossYearRes.getEvaluable()));
        Assertions.assertEquals(6, crossYearRes.getEvaluatedDays());

        // 3. 多表计 PER_METER_INDEPENDENT 模式验证
        Map<String, Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>>> perMeter = new LinkedHashMap<>();
        Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> m1 = new LinkedHashMap<>();
        Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> m2 = new LinkedHashMap<>();
        for (int d = 0; d < 5; d++) {
            LocalDate date = LocalDate.of(2026, 5, 1 + d);
            Map<Integer, TimeSeriesInput.KnownHourSample> h1 = new LinkedHashMap<>();
            Map<Integer, TimeSeriesInput.KnownHourSample> h2 = new LinkedHashMap<>();
            for (int h = 0; h < 24; h++) {
                h1.put(h, new TimeSeriesInput.KnownHourSample(100.0 + h, 10.0, "表计采样", "NORMAL"));
                h2.put(h, new TimeSeriesInput.KnownHourSample(50.0 + h * 0.5, 5.0, "表计采样", "NORMAL"));
            }
            m1.put(date, h1);
            m2.put(date, h2);
        }
        perMeter.put("M1", m1);
        perMeter.put("M2", m2);

        TimeSeriesValidationInput meterInput = new TimeSeriesValidationInput();
        meterInput.setSimYear(2026);
        meterInput.setMultiMeterMode("PER_METER_INDEPENDENT");
        meterInput.setPerMeterKnownDayMaps(perMeter);
        meterInput.setCompareAlgorithms(Boolean.FALSE);
        TimeSeriesValidationResult meterRes = kernel.validateSimulation(meterInput);
        Assertions.assertTrue(Boolean.TRUE.equals(meterRes.getEvaluable()));
        Assertions.assertEquals("PER_METER_INDEPENDENT", meterRes.getEffectiveMultiMeterMode());
        Assertions.assertEquals(5, meterRes.getEvaluatedDays());
    }

    @Test
    public void testDeniedKernelThrowsLicenseException() throws Exception {
        LicenseStatus statusNoLoadsim = new LicenseStatus(
                "LIC-TEST", "DLV-TEST", "Test", "T1", "K1",
                Collections.singleton("pvstorage"),
                "2026-01-01", "2026-01-01", "2027-01-01", 15, 365L, false, 15L, "NONE", 1);
        Class<?> implClz = Class.forName("com.ruoyi.core.internal.lic.CoreRuntimeImpl");
        Constructor<?> ctor = implClz.getDeclaredConstructor(
                LicenseStatus.class,
                Class.forName("com.ruoyi.core.internal.lic.LicenseClock"),
                Class.forName("com.ruoyi.core.internal.lic.LicenseStateStore"),
                ZoneId.class, long.class, LocalDate.class, long.class, long.class);
        ctor.setAccessible(true);
        CoreRuntime deniedRuntime = (CoreRuntime) ctor.newInstance(
                statusNoLoadsim, null, null, ZoneId.systemDefault(), 0L, LocalDate.of(2027, 1, 1), 0L, 0L);
        TimeSeriesKernel deniedKernel = deniedRuntime.timeSeriesKernel();

        LicenseException ex = Assertions.assertThrows(LicenseException.class,
                () -> deniedKernel.validateSimulation(new TimeSeriesValidationInput()));
        Assertions.assertEquals("L005", ex.getCode());
    }

    @Test
    public void testValidateEndpointSecurityAndMultiDayResponse() throws Exception {
        // 1. 创建多日实测项目（6 天数据，满足留出验证门槛）
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-VAL-" + System.currentTimeMillis());
        proj.setProjectName("精度验证测试项目");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        for (int d = 0; d < 6; d++) {
            LocalDate date = LocalDate.of(2026, 7, 10 + d);
            StringBuilder csv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
            for (int h = 0; h < 24; h++) {
                double p = (h >= 8 && h <= 18 ? 220.0 : 90.0) + h * 1.5;
                csv.append(String.format("%s,表计采样,%02d:00,%.2f,%.2f\n", date, h, p, p * 0.15));
            }
            rawImportService.importCsvText(pid, csv.toString(), "val_" + date + ".csv", "主表", "M_VAL", "精度测试");
        }

        // 2. 创建仅 1 天数据的项目（应返回 200 且 evaluable = false）
        LoadProject singleDayProj = new LoadProject();
        singleDayProj.setProjectCode("PROJ-VAL-1D-" + System.currentTimeMillis());
        singleDayProj.setProjectName("单日不可评估测试项目");
        singleDayProj.setDefaultYear(2026);
        Long singlePid = projectService.createProject(singleDayProj).getProjectId();
        StringBuilder oneDayCsv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            oneDayCsv.append(String.format("2026-07-21,表计采样,%02d:00,100.00,15.00\n", h));
        }
        rawImportService.importCsvText(singlePid, oneDayCsv.toString(), "val_1d.csv", "主表", "M1D", "单日测试");

        // 3. 未登录 -> 401
        mockMvc.perform(post("/api/loadsim/simulate/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + "}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        // 4. 无模拟权限账号 -> 403
        String suffix = String.valueOf(System.currentTimeMillis());
        SysRole noSimRole = new SysRole();
        noSimRole.setRoleKey("nosim_" + suffix);
        noSimRole.setRoleName("无模拟权限角色");
        noSimRole.setStatus("0");
        menuService.saveRoleWithMenus(noSimRole, Collections.singletonList(2001L));
        SysUser noSimUser = userService.createUser(
                "nosim_u_" + suffix, "无模拟权限测试", "123456", noSimRole.getRoleKey(), "测试");
        String noPermToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(noSimUser.getUsername()));
        mockMvc.perform(post("/api/loadsim/simulate/validate")
                        .header("Authorization", "Bearer " + noPermToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 5. 管理员账号对多日项目调用 -> 200 且返回完整 ASHRAE 14 指标与算法对比
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        mockMvc.perform(post("/api/loadsim/simulate/validate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + ",\"splitStrategy\":\"FIVE_FOLD_BLOCK\",\"compareAlgorithms\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.evaluable").value(true))
                .andExpect(jsonPath("$.data.evaluatedDays").value(6))
                .andExpect(jsonPath("$.data.overallMetrics.nmbePct").isNumber())
                .andExpect(jsonPath("$.data.overallMetrics.cvRmsePct").isNumber())
                .andExpect(jsonPath("$.data.overallMetrics.r2").isNumber())
                .andExpect(jsonPath("$.data.algorithmComparisons.length()").value(3));

        // 6. 仅具只读 loadsim:sim:list 权限的 viewer 账号对种子项目(默认单日)调用 -> 200 且兼容返回 NOT_EVALUABLE
        String viewerToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("viewer"));
        mockMvc.perform(post("/api/loadsim/simulate/validate")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.complianceGrade").isString());

        // 7. 明确仅含 1 天数据的项目调用 -> 200 且 evaluable = false, complianceGrade = NOT_EVALUABLE
        mockMvc.perform(post("/api/loadsim/simulate/validate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + singlePid + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.evaluable").value(false))
                .andExpect(jsonPath("$.data.complianceGrade").value("NOT_EVALUABLE"));
    }
}
