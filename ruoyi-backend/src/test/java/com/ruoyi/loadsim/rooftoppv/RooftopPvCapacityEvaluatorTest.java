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
}
