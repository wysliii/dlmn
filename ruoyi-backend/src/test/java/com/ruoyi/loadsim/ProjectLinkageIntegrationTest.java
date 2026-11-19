package com.ruoyi.loadsim;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.*;
import com.ruoyi.loadsim.mapper.LoadImportBatchMapper;
import com.ruoyi.loadsim.mapper.LoadProjectModuleConfigMapper;
import com.ruoyi.loadsim.mapper.LoadQualityIssueMapper;
import com.ruoyi.loadsim.pvstorage.service.provider.BaseLoadProvider;
import com.ruoyi.loadsim.rooftoppv.domain.BuildingConsumptionType;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest;
import com.ruoyi.loadsim.rooftoppv.service.LoadConsumptionCalculator;
import com.ruoyi.loadsim.service.DataQualityService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysUser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 同一项目下全模块持久化保存、跨模块数据联动共享、项目隔离与级联清理集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class ProjectLinkageIntegrationTest {

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired
    private LoadProjectModuleConfigMapper moduleConfigMapper;

    @Autowired
    private LoadRawImportService rawImportService;

    @Autowired
    private LoadImportBatchMapper batchMapper;

    @Autowired
    private DataQualityService dataQualityService;

    @Autowired
    private LoadQualityIssueMapper qualityIssueMapper;

    @Autowired
    private BaseLoadProvider baseLoadProvider;

    @Autowired
    private LoadConsumptionCalculator loadConsumptionCalculator;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MockMvc mockMvc;

    @Test
    public void testProjectPersistenceSharedContextScadaAndCascadeDelete() throws Exception {
        String code = "PROJ-LINK-" + System.currentTimeMillis();
        LoadProject pA = new LoadProject();
        pA.setProjectCode(code);
        pA.setProjectName("联动测试项目A");
        pA.setDefaultYear(2026);
        Long pidA = projectService.createProject(pA).getProjectId();

        // 校验重复编码拦截
        LoadProject duplicate = new LoadProject();
        duplicate.setProjectCode(code);
        duplicate.setProjectName("重复编码项目");
        Assertions.assertThrows(IllegalArgumentException.class, () -> projectService.createProject(duplicate));

        LoadProject pB = new LoadProject();
        pB.setProjectCode("PROJ-LINK-B-" + System.currentTimeMillis());
        pB.setProjectName("对照隔离项目B");
        pB.setDefaultYear(2026);
        Long pidB = projectService.createProject(pB).getProjectId();

        String token = buildJwtToken("admin", "admin",
                new HashSet<>(Arrays.asList(
                        "loadsim:project:list",
                        "loadsim:pvstorage:view", "loadsim:pvstorage:exec",
                        "loadsim:rooftop:view", "loadsim:rooftop:edit",
                        "loadsim:scada:view", "loadsim:scada:edit")));

        // 1. 保存项目 A 屋面光伏方案
        Map<String, Object> rooftopBody = new LinkedHashMap<>();
        rooftopBody.put("projectId", pidA);
        rooftopBody.put("config", Collections.singletonMap("form", Collections.singletonMap("simYear", 2026)));
        Map<String, Object> rooftopRes = new LinkedHashMap<>();
        rooftopRes.put("recommendedModuleCount", 42);
        rooftopRes.put("recommendedCapacityKw", 27.3);
        rooftopRes.put("moduleRatedPowerW", 650.0);
        rooftopBody.put("result", rooftopRes);
        mockMvc.perform(post("/api/pv/rooftop-capacity/save")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(rooftopBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 2. 保存项目 A 光储测算方案
        Map<String, Object> pvBody = new LinkedHashMap<>();
        pvBody.put("projectId", pidA);
        Map<String, Object> pvForm = new LinkedHashMap<>();
        pvForm.put("simYear", 2026);
        pvForm.put("pvInstalledCap", 27.3);
        pvForm.put("essMaxCapacity", 100.0);
        pvForm.put("transformerPower", 630.0);
        pvBody.put("config", Collections.singletonMap("form", pvForm));
        List<Map<String, Object>> day24 = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("hourIndex", h);
            pt.put("totalLoadKw", 50.0 + h);
            pt.put("pvPowerKw", h >= 8 && h <= 16 ? 20.0 : 0.0);
            pt.put("gridSupplyKw", 40.0);
            pt.put("heatPumpKw", 12.0);
            day24.add(pt);
        }
        Map<String, Object> pvResult = new LinkedHashMap<>();
        pvResult.put("typicalDay24h", day24);
        pvResult.put("kpi", Collections.singletonMap("totalLoadKwh", 123456.0));
        pvBody.put("result", pvResult);
        mockMvc.perform(post("/api/pv-storage/save")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(pvBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 3. 保存项目 A 组态画布
        Map<String, Object> scadaBody = new LinkedHashMap<>();
        scadaBody.put("projectId", pidA);
        Map<String, Object> scadaCfg = new LinkedHashMap<>();
        scadaCfg.put("templateId", "integrated_microgrid");
        scadaCfg.put("canvasMode", "canvas");
        scadaCfg.put("nodes", Arrays.asList(
                Collections.singletonMap("id", "n1"),
                Collections.singletonMap("id", "n2")));
        scadaCfg.put("edges", Collections.singletonList(Collections.singletonMap("id", "e1")));
        scadaBody.put("config", scadaCfg);
        mockMvc.perform(post("/api/loadsim/scada/save")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(scadaBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 项目 A 组态可读，项目 B 组态为空（严格隔离）
        mockMvc.perform(get("/api/loadsim/scada/saved")
                        .header("Authorization", "Bearer " + token)
                        .param("projectId", String.valueOf(pidA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.exists").value(true))
                .andExpect(jsonPath("$.data.config.nodes.length()").value(2));

        mockMvc.perform(get("/api/loadsim/scada/saved")
                        .header("Authorization", "Bearer " + token)
                        .param("projectId", String.valueOf(pidB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.exists").value(false));

        // 给项目 B 也写一条 SCADA 配置，用于验证删除 A 不会误删 B
        Map<String, Object> scadaB = new LinkedHashMap<>();
        scadaB.put("projectId", pidB);
        scadaB.put("config", Collections.singletonMap("templateId", "blank"));
        mockMvc.perform(post("/api/loadsim/scada/save")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(scadaB)))
                .andExpect(status().isOk());

        // 4. 校验项目 A 跨模块共享上下文接口
        mockMvc.perform(get("/api/loadsim/project/shared-context")
                        .header("Authorization", "Bearer " + token)
                        .param("projectId", String.valueOf(pidA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.rooftopPv.exists").value(true))
                .andExpect(jsonPath("$.data.rooftopPv.recommendedCapacityKw").value(27.3))
                .andExpect(jsonPath("$.data.pvStorage.exists").value(true))
                .andExpect(jsonPath("$.data.pvStorage.typicalDay24h.length()").value(24))
                .andExpect(jsonPath("$.data.scadaCanvas.exists").value(true))
                .andExpect(jsonPath("$.data.scadaCanvas.nodeCount").value(2));

        // 5. 级联删除项目 A 后，load_project_module_config 彻底清理且项目 B 完整保留
        projectService.deleteProject(pidA);
        long remainA = moduleConfigMapper.selectCount(
                new LambdaQueryWrapper<LoadProjectModuleConfig>().eq(LoadProjectModuleConfig::getProjectId, pidA));
        long remainB = moduleConfigMapper.selectCount(
                new LambdaQueryWrapper<LoadProjectModuleConfig>().eq(LoadProjectModuleConfig::getProjectId, pidB));
        Assertions.assertEquals(0L, remainA);
        Assertions.assertEquals(1L, remainB);
    }

    @Test
    public void testLoadConsumptionCalculatorInheritsPvStorageConfigAndProjectIsolation() {
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-ROOF-LINK-" + System.currentTimeMillis());
        proj.setProjectName("屋面消纳继承光储配置测试项目");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        // 1. 新项目尚无 8760 模拟任务时，应准确标识 BUILTIN_FALLBACK
        RooftopPvEvalRequest baseOnlyReq = new RooftopPvEvalRequest();
        baseOnlyReq.setProjectId(pid);
        baseOnlyReq.setSimYear(2026);
        baseOnlyReq.setBuildingConsumptionType(BuildingConsumptionType.GOV_HOSPITAL);
        baseOnlyReq.setLoadDataMode(RooftopPvEvalRequest.LoadDataMode.SERIES_8760);
        baseOnlyReq.setHourlySeriesSource("EXISTING_SERVICE");
        baseOnlyReq.setLoadScaleFactor(BigDecimal.ONE);
        baseOnlyReq.setIncludeHeatPumpLoad(false);
        baseOnlyReq.setIncludeOtherLoad(false);

        LoadConsumptionCalculator.LoadCalculationOutcome baseOutcome =
                loadConsumptionCalculator.calculateLimitFromRequest(baseOnlyReq);
        Assertions.assertTrue(baseOutcome.getStats().getDataSourceUsed().contains("BUILTIN_FALLBACK"));

        // 2. 验证 BaseLoadProvider 跨项目 taskId 隔离（项目 1 的 taskId 不得被本项目读取）
        LoadSimTask foreignTask = baseLoadProvider.resolveTask(1L, 2026, null);
        if (foreignTask != null) {
            Assertions.assertNull(baseLoadProvider.resolveTask(pid, 2026, foreignTask.getTaskId()));
        }

        // 3. 在 PV_STORAGE 保存自定义热泵 (10 kW) 与 F列扩展负荷 (20 kW × 0.5 = 10 kW)
        List<Double> series10 = Collections.nCopies(8760, 10.0);
        List<Double> series20 = Collections.nCopies(8760, 20.0);

        Map<String, Object> pvForm = new LinkedHashMap<>();
        Map<String, Object> hpSrc = new LinkedHashMap<>();
        hpSrc.put("sourceMode", "FILE_UPLOAD");
        hpSrc.put("scaleFactor", 1.0);
        hpSrc.put("customSeries", series10);
        pvForm.put("heatPumpSource", hpSrc);

        Map<String, Object> extSrc = new LinkedHashMap<>();
        extSrc.put("providerCode", "EXT_1");
        extSrc.put("name", "充电桩二期");
        extSrc.put("sourceMode", "FILE_UPLOAD");
        extSrc.put("enabled", true);
        extSrc.put("scaleFactor", 0.5);
        extSrc.put("customSeries", series20);
        pvForm.put("otherLoadSources", Collections.singletonList(extSrc));

        moduleConfigService.savePayload(pid, "PV_STORAGE", Collections.singletonMap("form", pvForm), null, "tester");

        // 开启热泵+扩展负荷重算消纳均值，应准确叠加 10 + 10 = +20 kW
        RooftopPvEvalRequest combinedReq = new RooftopPvEvalRequest();
        combinedReq.setProjectId(pid);
        combinedReq.setSimYear(2026);
        combinedReq.setBuildingConsumptionType(BuildingConsumptionType.GOV_HOSPITAL);
        combinedReq.setLoadDataMode(RooftopPvEvalRequest.LoadDataMode.SERIES_8760);
        combinedReq.setHourlySeriesSource("EXISTING_SERVICE");
        combinedReq.setLoadScaleFactor(BigDecimal.ONE);
        combinedReq.setIncludeHeatPumpLoad(true);
        combinedReq.setIncludeOtherLoad(true);

        LoadConsumptionCalculator.LoadCalculationOutcome combinedOutcome =
                loadConsumptionCalculator.calculateLimitFromRequest(combinedReq);
        double diffKw = combinedOutcome.getLimitKw().subtract(baseOutcome.getLimitKw()).doubleValue();
        Assertions.assertEquals(20.0, diffKw, 0.01);
        Assertions.assertTrue(combinedOutcome.getStats().getDataSourceUsed().contains("+HEAT_PUMP(FILE_UPLOAD)"));
        Assertions.assertTrue(combinedOutcome.getStats().getDataSourceUsed().contains("+OTHER(1项)"));
    }

    @Test
    public void testAggregationClearsObsoleteQualityIssuesOnBatchDelete() {
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-QUAL-CLEAN-" + System.currentTimeMillis());
        proj.setProjectName("质量问题自动清理测试项目");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        StringBuilder badCsv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            badCsv.append(String.format("2026-07-21,表计采样,%02d:00,-15.0000,1.0000\n", h));
        }
        rawImportService.importCsvText(pid, badCsv.toString(), "bad_negative.csv", "M_NEG", "测试负值异常");

        dataQualityService.scanProjectQuality(pid, true);
        long issueCountBefore = qualityIssueMapper.selectCount(
                new LambdaQueryWrapper<LoadQualityIssue>().eq(LoadQualityIssue::getProjectId, pid));
        Assertions.assertTrue(issueCountBefore > 0);

        List<LoadImportBatch> batches = batchMapper.selectList(
                new LambdaQueryWrapper<LoadImportBatch>().eq(LoadImportBatch::getProjectId, pid));
        Assertions.assertEquals(1, batches.size());
        rawImportService.deleteBatch(batches.get(0).getBatchId());

        long issueCountAfter = qualityIssueMapper.selectCount(
                new LambdaQueryWrapper<LoadQualityIssue>().eq(LoadQualityIssue::getProjectId, pid));
        Assertions.assertEquals(0L, issueCountAfter);
    }

    private String buildJwtToken(String username, String roleKey, Set<String> perms) {
        SysUser user = new SysUser();
        user.setUserId(100L);
        user.setUsername(username);
        user.setStatus("0");
        LoginUser loginUser = new LoginUser(user, roleKey, new HashSet<>(perms));
        return jwtTokenService.createToken(loginUser);
    }
}
