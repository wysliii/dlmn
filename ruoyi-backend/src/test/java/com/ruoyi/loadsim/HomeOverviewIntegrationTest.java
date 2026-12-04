package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadProjectModuleConfig;
import com.ruoyi.loadsim.domain.LoadQualityIssue;
import com.ruoyi.loadsim.mapper.LoadProjectModuleConfigMapper;
import com.ruoyi.loadsim.mapper.LoadQualityIssueMapper;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.service.SysUserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Date;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 全域 GIS 首页业务总览接口集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class HomeOverviewIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysUserService userService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadProjectModuleConfigMapper moduleConfigMapper;

    @Autowired
    private LoadQualityIssueMapper qualityIssueMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    public void testHomeOverviewAggregationAndAuth() throws Exception {
        // 1. 未登录返回 401
        mockMvc.perform(get("/api/loadsim/home/overview"))
                .andExpect(status().isUnauthorized());

        String operatorToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("operator"));

        LoadProject proj = new LoadProject();
        proj.setNodeType("PROJECT");
        proj.setParentId(0L);
        proj.setProjectCode("HOME-OV-" + System.currentTimeMillis());
        proj.setProjectName("GIS首页聚合测试站点");
        proj.setProvinceName("内蒙古自治区");
        proj.setCityName("巴彦淖尔市");
        proj.setLongitude(107.0714);
        proj.setLatitude(41.0846);
        proj.setVoltageLevel("10kV");
        proj.setSceneType("OFFICE");
        LoadProject created = projectService.createProject(proj);
        Long pid = created.getProjectId();

        try {
            LoadProjectModuleConfig pvCfg = new LoadProjectModuleConfig();
            pvCfg.setProjectId(pid);
            pvCfg.setModuleKey("PV_STORAGE");
            pvCfg.setConfigJson("{\"form\":{\"pvInstalledCap\":250.5,\"essMaxCapacity\":500.0}}");
            pvCfg.setResultJson("{\"kpi\":{\"totalPvGenKwh\":320000.0,\"totalLoadKwh\":850000.0,\"actualTotalSavingsYuan\":185000.0}}");
            pvCfg.setStaleFlag(0);
            pvCfg.setUpdateBy("admin");
            pvCfg.setUpdateTime(new Date());
            pvCfg.setDelFlag("0");
            pvCfg.setDelToken(0L);
            moduleConfigMapper.insert(pvCfg);

            LoadProjectModuleConfig scadaCfg = new LoadProjectModuleConfig();
            scadaCfg.setProjectId(pid);
            scadaCfg.setModuleKey("SCADA_CANVAS");
            scadaCfg.setConfigJson("{\"nodes\":[]}");
            scadaCfg.setStaleFlag(0);
            scadaCfg.setUpdateBy("admin");
            scadaCfg.setUpdateTime(new Date());
            scadaCfg.setDelFlag("0");
            scadaCfg.setDelToken(0L);
            moduleConfigMapper.insert(scadaCfg);

            for (int i = 0; i < 2; i++) {
                LoadQualityIssue issue = new LoadQualityIssue();
                issue.setProjectId(pid);
                issue.setDataDate(LocalDate.of(2026, 6, 1 + i));
                issue.setRuleCode("NIGHT_GT_DAY");
                issue.setSeverity("HIGH");
                issue.setStatus("PENDING");
                issue.setSummary("测试夜间反超告警");
                issue.setCreateTime(new Date());
                issue.setDelFlag("0");
                qualityIssueMapper.insert(issue);
            }

            MvcResult res = mockMvc.perform(get("/api/loadsim/home/overview")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andReturn();

            JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
            JsonNode data = root.path("data");
            JsonNode summary = data.path("summary");
            Assertions.assertTrue(summary.path("totalPvCapKw").asDouble() >= 250.5);
            Assertions.assertTrue(summary.path("totalEssCapKwh").asDouble() >= 500.0);
            Assertions.assertTrue(summary.path("totalAnnualPvGenKwh").asDouble() >= 320000.0);
            Assertions.assertTrue(summary.path("pendingQualityIssues").asLong() >= 2L);

            JsonNode pm = data.path("projectMetrics").path(String.valueOf(pid));
            Assertions.assertEquals(250.5, pm.path("pvInstalledCapKw").asDouble(), 0.01);
            Assertions.assertEquals(500.0, pm.path("essMaxCapacityKwh").asDouble(), 0.01);
            Assertions.assertEquals(320000.0, pm.path("annualPvGenKwh").asDouble(), 0.01);
            Assertions.assertEquals(185000.0, pm.path("annualSavingsYuan").asDouble(), 0.01);
            Assertions.assertEquals(2L, pm.path("pendingQualityIssues").asLong());
            Assertions.assertTrue(pm.path("hasScada").asBoolean());
            Assertions.assertTrue(pm.path("hasPvStorageCalc").asBoolean());
        } finally {
            jdbcTemplate.update("DELETE FROM load_quality_issue WHERE project_id = ?", pid);
            jdbcTemplate.update("DELETE FROM load_project_module_config WHERE project_id = ?", pid);
            jdbcTemplate.update("DELETE FROM load_project WHERE project_id = ?", pid);
        }
    }
}
