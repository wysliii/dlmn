package com.ruoyi.loadsim.rooftoppv;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.pvstorage.domain.HeatPumpStrategyConfig;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.pvstorage.domain.TouTariffConfig;
import com.ruoyi.loadsim.pvstorage.service.provider.BaseLoadProvider;
import com.ruoyi.loadsim.pvstorage.service.provider.SimulationRequestContext;
import com.ruoyi.loadsim.rooftoppv.controller.RooftopPvEvaluationController;
import com.ruoyi.loadsim.rooftoppv.domain.*;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest.LoadDataMode;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest.ModuleSlot;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest.TimeWindowMode;
import com.ruoyi.loadsim.rooftoppv.service.LoadConsumptionCalculator;
import com.ruoyi.loadsim.rooftoppv.service.RooftopPvCapacityEvaluatorService;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysUser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 混凝土屋面光伏容量简要评估模块单元测试与 HTTP 集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class RooftopPvCapacityEvaluatorTest {

    @Autowired
    private RooftopPvCapacityEvaluatorService evaluatorService;

    @Autowired
    private LoadConsumptionCalculator loadConsumptionCalculator;

    @Autowired
    private BaseLoadProvider baseLoadProvider;

    @Autowired
    private CalendarService calendarService;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RooftopPvEvaluationController rooftopPvEvaluationController;

    @Autowired
    private JwtTokenService jwtTokenService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 用例 1：验证 PDF 标准算例基准（25m × 10m 屋面，800mm 女儿墙边距，650W 组件）
     */
    @Test
    public void testStandardBenchmark25x10Roof() {
        RooftopPvEvalRequest req = new RooftopPvEvalRequest();
        RooftopPvEvalResponse res = evaluatorService.evaluate(req);

        Assertions.assertEquals(20, res.getColsPerRow());
        Assertions.assertEquals(2, res.getRowCount());
        Assertions.assertEquals(40, res.getTheoreticalModuleCount());
        Assertions.assertEquals(0, res.getObstacleDeductionCount());
        Assertions.assertEquals(40, res.getPhysicalModuleCount());
        Assertions.assertEquals(26.0, res.getPhysicalCapacityKw().doubleValue(), 1e-6);

        // 北侧剩余距离: 10 - (0.8 + 2.24 + 2.46 + 2.24) = 2.26 m
        Assertions.assertEquals(2.26, res.getNorthRemainDistanceM().doubleValue(), 1e-6);
        // 东侧剩余距离: 25 - (0.8 + 20 * 1.134 + 19 * 0.02) = 1.14 m
        Assertions.assertEquals(1.14, res.getEastWestRemainDistanceM().doubleValue(), 1e-6);

        Assertions.assertEquals(40, res.getRecommendedModuleCount());
        Assertions.assertEquals(26.0, res.getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(LimitingFactor.ROOF_AREA_LIMITED, res.getLimitingFactor());
        Assertions.assertEquals(6, res.getCalculationSteps().size());

        // CAD 渲染参数断言 (mm)
        Assertions.assertNotNull(res.getCadLayout());
        Assertions.assertEquals(25000.0, res.getCadLayout().getRoofLengthMm(), 1e-3);
        Assertions.assertEquals(10000.0, res.getCadLayout().getRoofWidthMm(), 1e-3);
        Assertions.assertEquals(800.0, res.getCadLayout().getParapetEwMm(), 1e-3);
        Assertions.assertEquals(2240.0, res.getCadLayout().getModuleProjLengthMm(), 1e-3);
        Assertions.assertEquals(2460.0, res.getCadLayout().getRowSpacingNsMm(), 1e-3);
        Assertions.assertEquals(2260.0, res.getCadLayout().getNorthRemainMm(), 1e-3);
        Assertions.assertEquals(40, res.getCadLayout().getModules().size());
    }

    /**
     * 用例 2：验证排风扇、空调外机等障碍物避让扣减（直接块数核减 & 矩阵坐标去重 & 组合核减）
     */
    @Test
    public void testObstacleDeductionRecalculation() {
        // 1. 直接按块数核减 3 块
        RooftopPvEvalRequest directReq = new RooftopPvEvalRequest();
        directReq.setObstacleDeductionCount(3);
        RooftopPvEvalResponse directRes = evaluatorService.evaluate(directReq);

        Assertions.assertEquals(40, directRes.getTheoreticalModuleCount());
        Assertions.assertEquals(3, directRes.getObstacleDeductionCount());
        Assertions.assertEquals(37, directRes.getPhysicalModuleCount());
        Assertions.assertEquals(24.05, directRes.getPhysicalCapacityKw().doubleValue(), 1e-6);

        // 2. 矩阵坐标点选避让（含重复坐标与越界坐标过滤）
        RooftopPvEvalRequest slotReq = new RooftopPvEvalRequest();
        slotReq.setDisabledSlots(Arrays.asList(
                new ModuleSlot(0, 4, "排风扇"),
                new ModuleSlot(0, 4, "重复点击"),
                new ModuleSlot(1, 15, "空调外机"),
                new ModuleSlot(9, 99, "越界坐标应忽略")
        ));
        RooftopPvEvalResponse slotRes = evaluatorService.evaluate(slotReq);

        Assertions.assertEquals(2, slotRes.getDisabledSlotCount());
        Assertions.assertEquals(2, slotRes.getObstacleDeductionCount());
        Assertions.assertEquals(38, slotRes.getPhysicalModuleCount());
        Assertions.assertEquals(24.7, slotRes.getPhysicalCapacityKw().doubleValue(), 1e-6);

        long disabledInCad = slotRes.getCadLayout().getModules().stream()
                .filter(RooftopPvEvalResponse.CadModulePlacement::isDisabled)
                .count();
        Assertions.assertEquals(2L, disabledInCad);

        // 3. 混合模式（直接核减 2 + 坐标点选 2 = 扣减 4 块 => 36 块 / 23.4 kW）
        slotReq.setObstacleDeductionCount(2);
        RooftopPvEvalResponse combinedRes = evaluatorService.evaluate(slotReq);
        Assertions.assertEquals(4, combinedRes.getObstacleDeductionCount());
        Assertions.assertEquals(36, combinedRes.getPhysicalModuleCount());
        Assertions.assertEquals(23.4, combinedRes.getPhysicalCapacityKw().doubleValue(), 1e-6);
    }

    /**
     * 用例 3：验证机关/医院（工作日 9~16 点平均负荷 20kW）与学校（含寒暑假 9~16 点平均负荷 15kW）消纳约束截断逻辑
     */
    @Test
    public void testConsumptionConstraintsManualAnd8760Series() {
        // 3.1 手动输入：机关/医院 20 kW => floor(20000 / 650) = 30 块 => 19.5 kW
        RooftopPvEvalRequest govManual = new RooftopPvEvalRequest();
        govManual.setBuildingConsumptionType(BuildingConsumptionType.GOV_HOSPITAL);
        govManual.setLoadDataMode(LoadDataMode.MANUAL);
        govManual.setManualAvgLoadKw(new BigDecimal("20.0"));

        RooftopPvEvalResponse govRes = evaluatorService.evaluate(govManual);
        Assertions.assertEquals(40, govRes.getPhysicalModuleCount());
        Assertions.assertEquals(26.0, govRes.getPhysicalCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(20.0, govRes.getConsumptionLimitKw().doubleValue(), 1e-6);
        Assertions.assertEquals(20.0, govRes.getAllowedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(30, govRes.getMaxModulesByConsumption().intValue());
        Assertions.assertEquals(30, govRes.getRecommendedModuleCount());
        Assertions.assertEquals(19.5, govRes.getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(LimitingFactor.LOAD_CONSUMPTION_LIMITED, govRes.getLimitingFactor());

        // 3.2 手动输入：有寒暑假的学校 15 kW => floor(15000 / 650) = 23 块 => 14.95 kW
        RooftopPvEvalRequest schoolManual = new RooftopPvEvalRequest();
        schoolManual.setBuildingConsumptionType(BuildingConsumptionType.SCHOOL_WITH_VACATION);
        schoolManual.setLoadDataMode(LoadDataMode.MANUAL);
        schoolManual.setManualAvgLoadKw(new BigDecimal("15.0"));

        RooftopPvEvalResponse schoolRes = evaluatorService.evaluate(schoolManual);
        Assertions.assertEquals(15.0, schoolRes.getConsumptionLimitKw().doubleValue(), 1e-6);
        Assertions.assertEquals(23, schoolRes.getRecommendedModuleCount());
        Assertions.assertEquals(14.95, schoolRes.getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(LimitingFactor.LOAD_CONSUMPTION_LIMITED, schoolRes.getLimitingFactor());

        // 3.3 消纳负荷充裕（如 35 kW > 26 kW）=> 屋面面积受限，推荐 40 块 / 26.0 kW
        RooftopPvEvalRequest abundantReq = new RooftopPvEvalRequest();
        abundantReq.setBuildingConsumptionType(BuildingConsumptionType.GOV_HOSPITAL);
        abundantReq.setManualAvgLoadKw(new BigDecimal("35.0"));
        RooftopPvEvalResponse abundantRes = evaluatorService.evaluate(abundantReq);
        Assertions.assertEquals(40, abundantRes.getRecommendedModuleCount());
        Assertions.assertEquals(26.0, abundantRes.getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(LimitingFactor.ROOF_AREA_LIMITED, abundantRes.getLimitingFactor());

        // 3.4 模式 B：8760 小时负荷序列与日历标记自动过滤计算
        // 构造 365 天 × 24 小时 = 8760 点：
        // - 前 182 天为 WORKDAY，9:00~16:00 负荷为 20.0 kW（夜间为 5.0 kW，应被过滤掉）
        // - 第 183~273 天为 NON_WORKDAY（91天），9:00~16:00 负荷为 10.0 kW
        // - 第 274~365 天为 VACATION（92天，含寒暑假），9:00~16:00 负荷为 10.0 kW
        // 验证：工作日均值 = 20.0 kW；含寒暑假全口径均值 = (182*20 + 183*10)/365 = 14.9863 kW
        // 若调整天数比例使全口径恰好为 15.0 kW：182.5 天 -> 200 天 WORKDAY * 20kW + 100 天 VACATION * 5kW -> sum = 4500 / 300 = 15.0 kW!
        // 用 365 天凑精确 15.0 kW：设 146 天 WORKDAY (20 kW) + 219 天 NON_WORKDAY/VACATION (11.666666... or 219*10 + 146*22.5)
        // 更简单：219 天 WORKDAY * 20 kW + 73 天 NON_WORKDAY * 10 kW + 73 天 VACATION * 5 kW -> (219*20 + 73*10 + 73*5)/365 = (4380 + 730 + 365)/365 = 5475/365 = 15.0 kW 精确!
        List<Double> series8760 = new ArrayList<>(8760);
        List<String> dayTypes365 = new ArrayList<>(365);
        for (int d = 0; d < 365; d++) {
            String dayType;
            double daytimeLoad;
            if (d < 219) {
                dayType = "WORKDAY";
                daytimeLoad = 20.0;
            } else if (d < 292) {
                dayType = "NON_WORKDAY";
                daytimeLoad = 10.0;
            } else {
                dayType = "VACATION";
                daytimeLoad = 5.0;
            }
            dayTypes365.add(dayType);
            for (int h = 0; h < 24; h++) {
                // 9~15 点或 9~16 点为日间负荷，其余时段为高/低干扰值（检验是否严格过滤 9~16 点）
                if (h >= 9 && h <= 16) {
                    series8760.add(daytimeLoad);
                } else {
                    series8760.add(999.0);
                }
            }
        }

        // 验证 8760 序列：机关/医院（仅工作日 [9, 15] 共 7 小时段）=> 精确 20.0 kW -> 30 块 / 19.5 kW
        RooftopPvEvalRequest gov8760 = new RooftopPvEvalRequest();
        gov8760.setBuildingConsumptionType(BuildingConsumptionType.GOV_HOSPITAL);
        gov8760.setLoadDataMode(LoadDataMode.SERIES_8760);
        gov8760.setHourlyLoadsKw(series8760);
        gov8760.setDayTypes(dayTypes365);
        gov8760.setTimeWindowMode(TimeWindowMode.HOURLY_SLOTS_9_TO_15);

        RooftopPvEvalResponse gov8760Res = evaluatorService.evaluate(gov8760);
        Assertions.assertEquals(20.0, gov8760Res.getConsumptionLimitKw().doubleValue(), 1e-6);
        Assertions.assertEquals(30, gov8760Res.getRecommendedModuleCount());
        Assertions.assertEquals(19.5, gov8760Res.getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(219, gov8760Res.getLoadConsumptionStats().getMatchedDayCount());
        Assertions.assertEquals(219 * 7, gov8760Res.getLoadConsumptionStats().getMatchedSampleHours());

        // 验证 8760 序列：学校（含寒暑假 [9, 16] 共 8 采样点）=> 精确 15.0 kW -> 23 块 / 14.95 kW
        RooftopPvEvalRequest school8760 = new RooftopPvEvalRequest();
        school8760.setBuildingConsumptionType(BuildingConsumptionType.SCHOOL_WITH_VACATION);
        school8760.setLoadDataMode(LoadDataMode.SERIES_8760);
        school8760.setHourlyLoadsKw(series8760);
        school8760.setDayTypes(dayTypes365);
        school8760.setTimeWindowMode(TimeWindowMode.SAMPLE_POINTS_9_TO_16);

        RooftopPvEvalResponse school8760Res = evaluatorService.evaluate(school8760);
        Assertions.assertEquals(15.0, school8760Res.getConsumptionLimitKw().doubleValue(), 1e-6);
        Assertions.assertEquals(23, school8760Res.getRecommendedModuleCount());
        Assertions.assertEquals(14.95, school8760Res.getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(365, school8760Res.getLoadConsumptionStats().getMatchedDayCount());
        Assertions.assertEquals(365 * 8, school8760Res.getLoadConsumptionStats().getMatchedSampleHours());
        Assertions.assertEquals(73, school8760Res.getLoadConsumptionStats().getVacationDays());
    }

    /**
     * 补充测试：组件倾角自动折算投影长度、HourlySeriesProvider 对接、女儿墙边界校验及 REST 接口测试
     */
    @Test
    public void testTiltAngleProviderIntegrationAndRestApi() throws Exception {
        // 1. 倾角 θ = 20° 自动计算投影长度: 2.382 * cos(20°) ≈ 2.2383 m
        RooftopPvEvalRequest tiltReq = new RooftopPvEvalRequest();
        tiltReq.setTiltAngleDeg(new BigDecimal("20"));
        tiltReq.setCalcProjByTilt(true);
        RooftopPvEvalResponse tiltRes = evaluatorService.evaluate(tiltReq);
        double expectedProj = 2.382 * Math.cos(Math.toRadians(20.0));
        Assertions.assertEquals(expectedProj, tiltRes.getModuleProjLengthNsM().doubleValue(), 1e-4);
        Assertions.assertEquals(2, tiltRes.getRowCount());

        // 2. 直接对接系统 HourlySeriesProvider 接口验证
        Map<LocalDate, String> cal = calendarService.ensureAndGetYearCalendarMap(2026);
        List<LocalDateTime> slots = new ArrayList<>(8760);
        LocalDate d = LocalDate.of(2026, 1, 1);
        while (!d.isAfter(LocalDate.of(2026, 12, 31))) {
            for (int h = 0; h < 24; h++) {
                slots.add(d.atTime(h, 0));
            }
            d = d.plusDays(1);
        }
        PvStorageSimulationRequest simReq = new PvStorageSimulationRequest();
        simReq.setBaseLoadSource(new PvStorageSimulationRequest.SourceConfig("BUILTIN_STRATEGY"));
        SimulationRequestContext ctx = new SimulationRequestContext(
                simReq, 1L, 2026, slots, cal, TouTariffConfig.createDefault(), HeatPumpStrategyConfig.createDefault());
        LoadConsumptionCalculator.LoadCalculationOutcome providerOut =
                loadConsumptionCalculator.calculateFromProvider(
                        baseLoadProvider, ctx, BuildingConsumptionType.GOV_HOSPITAL, 9, 15);
        Assertions.assertTrue(providerOut.getLimitKw().doubleValue() > 100.0);

        // 3. Service 层女儿墙 < 0.8 m 防御校验
        RooftopPvEvalRequest badParapet = new RooftopPvEvalRequest();
        badParapet.setParapetDistance(new BigDecimal("0.6"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> evaluatorService.evaluate(badParapet));

        // 4. REST API 安全与参数校验测试
        mockMvc.perform(post("/api/pv/rooftop-capacity/evaluate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        SysUser adminUser = new SysUser();
        adminUser.setUserId(1L);
        adminUser.setUsername("admin");
        adminUser.setNickName("超级管理员");
        adminUser.setStatus("0");
        LoginUser loginUser = new LoginUser(adminUser, "admin", new HashSet<>(Collections.singletonList("*:*:*")));
        String token = jwtTokenService.createToken(loginUser);

        mockMvc.perform(post("/api/pv/rooftop-capacity/evaluate")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RooftopPvEvalRequest())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.colsPerRow").value(20))
                .andExpect(jsonPath("$.data.rowCount").value(2))
                .andExpect(jsonPath("$.data.physicalModuleCount").value(40))
                .andExpect(jsonPath("$.data.physicalCapacityKw").value(26.0))
                .andExpect(jsonPath("$.data.cadLayout.modules.length()").value(40))
                .andExpect(jsonPath("$.data.cadLayout.modules[0].xMm").value(800.0))
                .andExpect(jsonPath("$.data.cadLayout.modules[0].yMm").value(6960.0));

        // 无权限用户直接调用控制器方法应抛出 AccessDeniedException
        SysUser noPermUser = new SysUser();
        noPermUser.setUserId(2L);
        noPermUser.setUsername("guest");
        noPermUser.setStatus("0");
        LoginUser guestLogin = new LoginUser(noPermUser, "guest", Collections.singleton("loadsim:project:list"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(guestLogin, null, guestLogin.getAuthorities()));
        try {
            Assertions.assertThrows(AccessDeniedException.class,
                    () -> rooftopPvEvaluationController.evaluate(new RooftopPvEvalRequest()));
        } finally {
            SecurityContextHolder.clearContext();
        }

        // 验证 @Valid 校验拦截 parapetDistance = 0.5 < 0.8 返回 code=400
        String invalidJson = "{\"parapetDistance\": 0.5}";
        mockMvc.perform(post("/api/pv/rooftop-capacity/evaluate")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        // 验证 defaults 与 load-preview 接口
        mockMvc.perform(get("/api/pv/rooftop-capacity/defaults")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.baselineResult.physicalCapacityKw").value(26.0));

        mockMvc.perform(get("/api/pv/rooftop-capacity/load-preview")
                        .header("Authorization", "Bearer " + token)
                        .param("projectId", "1")
                        .param("hourlySeriesSource", "BUILTIN_STRATEGY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.govHospital.computedAvgLoadKw").exists())
                .andExpect(jsonPath("$.data.schoolWithVacation.computedAvgLoadKw").exists());
    }

    /**
     * 用例 5：验证多栋楼屋面分批计算与合并总表（UNIFIED_LOAD 统一总荷截断 & INDEPENDENT_LOAD 分楼独立截断）
     */
    @Test
    public void testMultiBuildingBatchCalculationAndMerge() {
        RooftopPvEvalRequest req = new RooftopPvEvalRequest();
        req.setModuleRatedPowerW(new BigDecimal("650.0"));

        // 楼栋 1：25m × 10m 标准屋面 => 物理可装 40 块 (26.0 kW)
        RooftopPvEvalRequest.BuildingRoofItem b1 = new RooftopPvEvalRequest.BuildingRoofItem();
        b1.setBuildingId("B1");
        b1.setBuildingName("1号办公楼");
        b1.setEnabled(true);
        b1.setRoofLengthEw(new BigDecimal("25.0"));
        b1.setRoofWidthNs(new BigDecimal("10.0"));

        // 楼栋 2：25m × 10m 屋面，核减 10 块障碍物 => 物理可装 30 块 (19.5 kW)
        RooftopPvEvalRequest.BuildingRoofItem b2 = new RooftopPvEvalRequest.BuildingRoofItem();
        b2.setBuildingId("B2");
        b2.setBuildingName("2号餐厅楼");
        b2.setEnabled(true);
        b2.setRoofLengthEw(new BigDecimal("25.0"));
        b2.setRoofWidthNs(new BigDecimal("10.0"));
        b2.setObstacleDeductionCount(10);

        req.setBuildings(Arrays.asList(b1, b2));
        req.setActiveBuildingId("B2");

        // 1. 无消纳限制：合并物理总装机 = 40 + 30 = 70 块 = 45.5 kW
        req.setBuildingConsumptionType(BuildingConsumptionType.NONE);
        RooftopPvEvalResponse resNoLimit = evaluatorService.evaluate(req);
        Assertions.assertTrue(Boolean.TRUE.equals(resNoLimit.getMultiBuilding()));
        Assertions.assertEquals(2, resNoLimit.getBuildingCount());
        Assertions.assertEquals(80, resNoLimit.getTheoreticalModuleCount());
        Assertions.assertEquals(10, resNoLimit.getObstacleDeductionCount());
        Assertions.assertEquals(70, resNoLimit.getPhysicalModuleCount());
        Assertions.assertEquals(45.5, resNoLimit.getPhysicalCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(70, resNoLimit.getRecommendedModuleCount());
        Assertions.assertEquals(45.5, resNoLimit.getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals("B2", resNoLimit.getActiveBuildingId());
        Assertions.assertEquals(2, resNoLimit.getBuildingResults().size());

        // 2. UNIFIED_LOAD 统一消纳总荷截断：设项目总日间均荷 = 32.5 kW => 最多可装 floor(32500 / 650) = 50 块 < 70 块
        req.setBuildingConsumptionType(BuildingConsumptionType.GOV_HOSPITAL);
        req.setLoadDataMode(LoadDataMode.MANUAL);
        req.setManualAvgLoadKw(new BigDecimal("32.5"));
        req.setMultiMergeMode("UNIFIED_LOAD");

        RooftopPvEvalResponse resUnified = evaluatorService.evaluate(req);
        Assertions.assertEquals(70, resUnified.getPhysicalModuleCount());
        Assertions.assertEquals(50, resUnified.getRecommendedModuleCount());
        Assertions.assertEquals(32.5, resUnified.getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(LimitingFactor.LOAD_CONSUMPTION_LIMITED, resUnified.getLimitingFactor());

        int sumBuildingRec = resUnified.getBuildingResults().stream()
                .mapToInt(RooftopPvEvalResponse.BuildingEvalDetail::getRecommendedModuleCount)
                .sum();
        Assertions.assertEquals(50, sumBuildingRec);

        // 3. UNIFIED_LOAD 且共用消纳上限充足 (60.0 kW >= 45.5 kW)：保留全部 70 块，Step 6 准确体现同场所合表校核
        req.setManualAvgLoadKw(new BigDecimal("60.0"));
        RooftopPvEvalResponse resUnifiedSufficient = evaluatorService.evaluate(req);
        Assertions.assertEquals(70, resUnifiedSufficient.getRecommendedModuleCount());
        Assertions.assertEquals(LimitingFactor.ROOF_AREA_LIMITED, resUnifiedSufficient.getLimitingFactor());

        // 4. INDEPENDENT_LOAD 分楼独立消纳累加：1号楼(20 kW)与2号楼(15 kW)各自独立截断再汇总
        req.setMultiMergeMode("INDEPENDENT_LOAD");
        b1.setBuildingConsumptionType(BuildingConsumptionType.GOV_HOSPITAL);
        b1.setManualAvgLoadKw(new BigDecimal("20.0"));
        b2.setBuildingConsumptionType(BuildingConsumptionType.SCHOOL_WITH_VACATION);
        b2.setManualAvgLoadKw(new BigDecimal("15.0"));

        RooftopPvEvalResponse resIndep = evaluatorService.evaluate(req);
        Assertions.assertEquals("INDEPENDENT_LOAD", resIndep.getMultiMergeMode());
        Assertions.assertEquals(30, resIndep.getBuildingResults().get(0).getRecommendedModuleCount());
        Assertions.assertEquals(19.5, resIndep.getBuildingResults().get(0).getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(20.0, resIndep.getBuildingResults().get(0).getConsumptionLimitKw().doubleValue(), 1e-6);
        Assertions.assertEquals(23, resIndep.getBuildingResults().get(1).getRecommendedModuleCount());
        Assertions.assertEquals(14.95, resIndep.getBuildingResults().get(1).getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(15.0, resIndep.getBuildingResults().get(1).getConsumptionLimitKw().doubleValue(), 1e-6);
        Assertions.assertEquals(53, resIndep.getRecommendedModuleCount());
        Assertions.assertEquals(34.45, resIndep.getRecommendedCapacityKw().doubleValue(), 1e-6);
        Assertions.assertEquals(35.0, resIndep.getConsumptionLimitKw().doubleValue(), 1e-6);
        Assertions.assertEquals(LimitingFactor.LOAD_CONSUMPTION_LIMITED, resIndep.getLimitingFactor());
    }

    /**
     * 用例 6：验证真实多边形轮廓精准排布（矩形等效、L型凹多边形内缩避让、点选障碍、消纳约束、混合多栋及 REST 序列化）
     */
    @Test
    public void testPolygonContourPrecisionLayoutAndRestApi() throws Exception {
        // 6.1 25m × 10m 矩形多边形应与标准矩形基准完全一致（40 块 / 26.0 kW）
        RooftopPvEvalRequest rectPolyReq = new RooftopPvEvalRequest();
        rectPolyReq.setRoofPolygon(Arrays.asList(
                new RooftopPvEvalRequest.PolygonVertex(0.0, 0.0),
                new RooftopPvEvalRequest.PolygonVertex(25.0, 0.0),
                new RooftopPvEvalRequest.PolygonVertex(25.0, 10.0),
                new RooftopPvEvalRequest.PolygonVertex(0.0, 10.0)
        ));
        RooftopPvEvalResponse rectPolyRes = evaluatorService.evaluate(rectPolyReq);
        Assertions.assertTrue(Boolean.TRUE.equals(rectPolyRes.getPolygonMode()));
        Assertions.assertEquals(250.0, rectPolyRes.getRoofAreaM2().doubleValue(), 1e-4);
        Assertions.assertEquals(70.0, rectPolyRes.getRoofPerimeterM().doubleValue(), 1e-4);
        Assertions.assertEquals(40, rectPolyRes.getTheoreticalModuleCount());
        Assertions.assertEquals(26.0, rectPolyRes.getPhysicalCapacityKw().doubleValue(), 1e-6);
        Assertions.assertNotNull(rectPolyRes.getCadLayout());
        Assertions.assertTrue(Boolean.TRUE.equals(rectPolyRes.getCadLayout().getPolygonMode()));
        Assertions.assertEquals(4, rectPolyRes.getCadLayout().getRoofPolygonMm().size());

        // 6.2 L 型凹多边形（20×20 东北角缺口 10×10，真实面积 = 300 m²）
        // 边界：(0,0)->(10,0)->(10,10)->(20,10)->(20,20)->(0,20)
        RooftopPvEvalRequest lReq = new RooftopPvEvalRequest();
        lReq.setRoofPolygon(Arrays.asList(
                new RooftopPvEvalRequest.PolygonVertex(0.0, 0.0),
                new RooftopPvEvalRequest.PolygonVertex(10.0, 0.0),
                new RooftopPvEvalRequest.PolygonVertex(10.0, 10.0),
                new RooftopPvEvalRequest.PolygonVertex(20.0, 10.0),
                new RooftopPvEvalRequest.PolygonVertex(20.0, 20.0),
                new RooftopPvEvalRequest.PolygonVertex(0.0, 20.0)
        ));
        RooftopPvEvalResponse lRes = evaluatorService.evaluate(lReq);
        Assertions.assertTrue(Boolean.TRUE.equals(lRes.getPolygonMode()));
        Assertions.assertEquals(300.0, lRes.getRoofAreaM2().doubleValue(), 1e-4);
        Assertions.assertEquals(80.0, lRes.getRoofPerimeterM().doubleValue(), 1e-4);
        Assertions.assertTrue(lRes.getTheoreticalModuleCount() > 0);
        // 20×20 满矩形在相同参数下至少可放更多组件，L 型应严格小于 20×20 满矩形
        RooftopPvEvalRequest full20x20Req = new RooftopPvEvalRequest();
        full20x20Req.setRoofLengthEw(new BigDecimal("20.0"));
        full20x20Req.setRoofWidthNs(new BigDecimal("20.0"));
        RooftopPvEvalResponse full20x20Res = evaluatorService.evaluate(full20x20Req);
        Assertions.assertTrue(lRes.getTheoreticalModuleCount() < full20x20Res.getTheoreticalModuleCount());

        // 验证 CAD 中每一块组件都严格避开 [10000,20000]×[0,10000] 缺口且满足内缩 >= 800mm
        for (RooftopPvEvalResponse.CadModulePlacement mod : lRes.getCadLayout().getModules()) {
            double x1 = mod.getXMm();
            double y1 = mod.getYMm();
            double x2 = x1 + mod.getWidthMm();
            double y2 = y1 + mod.getHeightMm();
            Assertions.assertTrue(x1 >= 799.0 && x2 <= 19201.0);
            Assertions.assertTrue(y1 >= 799.0 && y2 <= 19201.0);
            // 若组件上方进入北半部分 (y1 < 10800)，其右边界必须满足 x2 <= 9200 (距 x=10000 缺口壁 >= 800mm)
            if (y1 < 10799.0) {
                Assertions.assertTrue(x2 <= 9201.0,
                        "北半区组件越入东北缺口安全区: x2=" + x2 + ", y1=" + y1);
            }
        }

        // 6.3 梯形/斜边多边形 + 点选障碍 + 机关/医院消纳截断
        RooftopPvEvalRequest trapReq = new RooftopPvEvalRequest();
        trapReq.setRoofPolygon(Arrays.asList(
                new RooftopPvEvalRequest.PolygonVertex(4.0, 0.0),
                new RooftopPvEvalRequest.PolygonVertex(24.0, 0.0),
                new RooftopPvEvalRequest.PolygonVertex(28.0, 12.0),
                new RooftopPvEvalRequest.PolygonVertex(0.0, 12.0)
        ));
        RooftopPvEvalResponse trapBase = evaluatorService.evaluate(trapReq);
        Assertions.assertTrue(trapBase.getTheoreticalModuleCount() > 15);

        RooftopPvEvalResponse.CadModulePlacement firstMod = trapBase.getCadLayout().getModules().get(0);
        trapReq.setDisabledSlots(Collections.singletonList(
                new ModuleSlot(firstMod.getRowIndex(), firstMod.getColIndex(), "空调外机")
        ));
        trapReq.setBuildingConsumptionType(BuildingConsumptionType.GOV_HOSPITAL);
        trapReq.setLoadDataMode(LoadDataMode.MANUAL);
        trapReq.setManualAvgLoadKw(new BigDecimal("6.5"));
        RooftopPvEvalResponse trapConstrained = evaluatorService.evaluate(trapReq);
        Assertions.assertEquals(1, trapConstrained.getDisabledSlotCount());
        Assertions.assertEquals(trapBase.getTheoreticalModuleCount() - 1, trapConstrained.getPhysicalModuleCount());
        Assertions.assertEquals(10, trapConstrained.getRecommendedModuleCount());
        Assertions.assertEquals(LimitingFactor.LOAD_CONSUMPTION_LIMITED, trapConstrained.getLimitingFactor());

        // 6.4 多栋混合模式：1号楼采用 L 型多边形 + 2号楼采用经典 25×10 矩形
        RooftopPvEvalRequest mixedReq = new RooftopPvEvalRequest();
        RooftopPvEvalRequest.BuildingRoofItem bPoly = new RooftopPvEvalRequest.BuildingRoofItem();
        bPoly.setBuildingId("B_POLY");
        bPoly.setBuildingName("L型教学楼");
        bPoly.setEnabled(true);
        bPoly.setRoofPolygon(lReq.getRoofPolygon());

        RooftopPvEvalRequest.BuildingRoofItem bRect = new RooftopPvEvalRequest.BuildingRoofItem();
        bRect.setBuildingId("B_RECT");
        bRect.setBuildingName("标准实验楼");
        bRect.setEnabled(true);
        bRect.setRoofLengthEw(new BigDecimal("25.0"));
        bRect.setRoofWidthNs(new BigDecimal("10.0"));

        mixedReq.setBuildings(Arrays.asList(bPoly, bRect));
        mixedReq.setActiveBuildingId("B_POLY");
        RooftopPvEvalResponse mixedRes = evaluatorService.evaluate(mixedReq);
        Assertions.assertTrue(Boolean.TRUE.equals(mixedRes.getPolygonMode()));
        Assertions.assertEquals(lRes.getPhysicalModuleCount() + 40, mixedRes.getPhysicalModuleCount());
        Assertions.assertTrue(Boolean.TRUE.equals(mixedRes.getBuildingResults().get(0).getPolygonMode()));
        Assertions.assertFalse(Boolean.TRUE.equals(mixedRes.getBuildingResults().get(1).getPolygonMode()));

        // 6.5 REST HTTP MockMvc 序列化验证（确认 xM/yM 与 xMm/yMm Jackson 大小写正确）
        SysUser adminUser = new SysUser();
        adminUser.setUserId(1L);
        adminUser.setUsername("admin");
        adminUser.setNickName("超级管理员");
        adminUser.setStatus("0");
        LoginUser loginUser = new LoginUser(adminUser, "admin", new HashSet<>(Collections.singletonList("*:*:*")));
        String token = jwtTokenService.createToken(loginUser);

        String polyJson = "{\"roofPolygon\":["
                + "{\"xM\":0,\"yM\":0},"
                + "{\"xM\":10,\"yM\":0},"
                + "{\"xM\":10,\"yM\":10},"
                + "{\"xM\":20,\"yM\":10},"
                + "{\"xM\":20,\"yM\":20},"
                + "{\"xM\":0,\"yM\":20}"
                + "]}";
        mockMvc.perform(post("/api/pv/rooftop-capacity/evaluate")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(polyJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.polygonMode").value(true))
                .andExpect(jsonPath("$.data.roofAreaM2").value(300.0))
                .andExpect(jsonPath("$.data.cadLayout.polygonMode").value(true))
                .andExpect(jsonPath("$.data.cadLayout.roofPolygonMm.length()").value(6))
                .andExpect(jsonPath("$.data.cadLayout.roofPolygonMm[3].xMm").value(20000.0))
                .andExpect(jsonPath("$.data.cadLayout.roofPolygonMm[3].yMm").value(10000.0));
    }
}
