package com.ruoyi.loadsim.heatload;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.*;
import com.ruoyi.loadsim.heatload.engine.HeatLoadEnums;
import com.ruoyi.loadsim.heatload.service.HeatLoadExcelService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.survey.service.ProjectSurveyService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.service.SysUserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 供暖设计热负荷计算器端到端 H2 集成测试（只读预填、手填补齐、拉取式上游变更检测、导入导出与 RBAC 鉴权）
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class HeatLoadIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JwtTokenService jwtTokenService;
    @Autowired
    private SysUserService userService;
    @Autowired
    private LoadProjectService projectService;
    @Autowired
    private ProjectSurveyService surveyService;
    @Autowired
    private HeatLoadExcelService excelService;

    private String tokenFor(String username) {
        return jwtTokenService.createToken(userService.loadLoginUserByUsername(username));
    }

    @Test
    public void testEndToEndPrefillSaveUpstreamDetectImportExportAndRbac() throws Exception {
        String adminToken = tokenFor("admin");
        String viewerToken = tokenFor("viewer");

        // 1. 新建巴彦淖尔叶子子项目并录入收资表（含 2 栋楼，不填外墙周长/窗墙比）
        LoadProject p = new LoadProject();
        p.setParentId(0L);
        p.setNodeType(LoadProject.NODE_TYPE_PROJECT);
        p.setProjectCode("HL_TEST_" + System.currentTimeMillis());
        p.setProjectName("临河第一中学供暖测试项目");
        p.setProvinceName("内蒙古自治区");
        p.setCityName("巴彦淖尔市");
        p.setDistrictName("临河区");
        p.setSceneType("SCHOOL");
        LoadProject created = projectService.createProject(p);
        Long pid = created.getProjectId();

        Map<String, Object> surveyPayload = new LinkedHashMap<>();
        surveyPayload.put("templateType", "SCHOOL");
        Map<String, Object> surveyData = new LinkedHashMap<>();
        Map<String, Object> general = new LinkedHashMap<>();
        general.put("studentCount", 800);
        general.put("staffCount", 100);
        surveyData.put("general", general);

        Map<String, Object> heating = new LinkedHashMap<>();
        heating.put("heatingAreaM2", 10000);
        heating.put("terminalTypes", Collections.singletonList("暖气片"));
        heating.put("windowDoorSeal", "良好");
        List<Map<String, Object>> buildings = new ArrayList<>();
        Map<String, Object> b1 = new LinkedHashMap<>();
        b1.put("name", "教学楼");
        b1.put("funcType", "教学");
        b1.put("areaM2", 6000);
        b1.put("floors", 4);
        b1.put("floorHeightM", 3.9);
        b1.put("buildYear", 2018);
        b1.put("energyStandardPct", 65);
        b1.put("targetTempC", 20);
        b1.put("orientation", "南北朝向");
        buildings.add(b1);

        Map<String, Object> b2 = new LinkedHashMap<>();
        b2.put("name", "宿舍楼");
        b2.put("funcType", "宿舍");
        b2.put("areaM2", 4000);
        b2.put("floors", 4);
        b2.put("floorHeightM", 3.5);
        b2.put("buildYear", 2018);
        b2.put("energyStandardPct", 65);
        b2.put("targetTempC", 19);
        b2.put("orientation", "南北朝向");
        buildings.add(b2);
        heating.put("buildings", buildings);
        surveyData.put("heating", heating);
        surveyPayload.put("surveyData", surveyData);
        surveyService.saveSurvey(pid, surveyPayload, "admin");

        // 2. 参数库接口校验
        MvcResult paramsRes = mockMvc.perform(get("/api/loadsim/heat-load/params")
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode paramsJson = objectMapper.readTree(paramsRes.getResponse().getContentAsString()).path("data");
        Assertions.assertEquals(14, paramsJson.path("cities").size());

        // 3. 首次进入详情：应自动匹配巴彦淖尔(临河) -15.3℃，带入 2 栋楼，缺失周长/净高/窗墙比留空(null)
        MvcResult detailRes = mockMvc.perform(get("/api/loadsim/heat-load/detail")
                        .param("projectId", String.valueOf(pid))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode detailData = objectMapper.readTree(detailRes.getResponse().getContentAsString()).path("data");
        Assertions.assertFalse(detailData.path("exists").asBoolean());
        JsonNode draftZones = detailData.path("config").path("scenarios").path("BASELINE").path("zones");
        Assertions.assertEquals(2, draftZones.size());
        Assertions.assertEquals("BAYANNUR_LINHE", detailData.path("config").path("scenarios").path("BASELINE").path("global").path("cityKey").asText());
        Assertions.assertTrue(draftZones.get(0).path("perimeterM").isNull());
        Assertions.assertTrue(draftZones.get(0).path("netHeightM").isNull());
        Assertions.assertTrue(draftZones.get(0).path("wwr").isNull());

        // 4. 未手填周长时尝试保存应返回业务错误
        HeatLoadConfig draftCfg = objectMapper.treeToValue(detailData.path("config"), HeatLoadConfig.class);
        SaveRequest badSave = new SaveRequest();
        badSave.setProjectId(pid);
        badSave.setConfig(draftCfg);
        MvcResult badSaveRes = mockMvc.perform(post("/api/loadsim/heat-load/save")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badSave)))
                .andExpect(status().isOk())
                .andReturn();
        Assertions.assertNotEquals(200, objectMapper.readTree(badSaveRes.getResponse().getContentAsString()).path("code").asInt());

        // 5. 手填补齐缺失几何参数后保存成功
        ScenarioConfig baseSc = draftCfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
        baseSc.getZones().get(0).setPerimeterM(260.0);
        baseSc.getZones().get(0).setNetHeightM(3.3);
        baseSc.getZones().get(0).setWwr(0.35);
        baseSc.getZones().get(1).setPerimeterM(220.0);
        baseSc.getZones().get(1).setNetHeightM(3.0);
        baseSc.getZones().get(1).setWwr(0.25);

        // viewer 无 edit 权限，保存应返回业务码 403
        mockMvc.perform(post("/api/loadsim/heat-load/save")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badSave)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // admin 保存成功
        MvcResult okSaveRes = mockMvc.perform(post("/api/loadsim/heat-load/save")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badSave)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode okSaveBody = objectMapper.readTree(okSaveRes.getResponse().getContentAsString());
        Assertions.assertEquals(200, okSaveBody.path("code").asInt());
        Assertions.assertTrue(okSaveBody.path("data").path("result").path("effectiveSummary").path("designLoadKw").asDouble() > 100.0);

        // 6. 拉取式上游变更检测：仅改收资备注不触发；修改楼栋面积后应触发 upstreamChanged = true
        surveyPayload.put("remark", "仅补充调研备注");
        surveyService.saveSurvey(pid, surveyPayload, "admin");
        MvcResult afterRemarkRes = mockMvc.perform(get("/api/loadsim/heat-load/detail")
                        .param("projectId", String.valueOf(pid))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        Assertions.assertFalse(objectMapper.readTree(afterRemarkRes.getResponse().getContentAsString())
                .path("data").path("upstreamChanged").asBoolean());

        b1.put("areaM2", 6500);
        heating.put("heatingAreaM2", 10500);
        surveyService.saveSurvey(pid, surveyPayload, "admin");
        MvcResult afterAreaChangeRes = mockMvc.perform(get("/api/loadsim/heat-load/detail")
                        .param("projectId", String.valueOf(pid))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        Assertions.assertTrue(objectMapper.readTree(afterAreaChangeRes.getResponse().getContentAsString())
                .path("data").path("upstreamChanged").asBoolean());

        // 7. 导出三件套（PDF / 6-Sheet Excel / CSV）与上传导入 Excel
        ExportPdfRequest pdfReq = new ExportPdfRequest();
        pdfReq.setProjectId(pid);
        pdfReq.setIncludeParamAppendix(true);
        MvcResult pdfRes = mockMvc.perform(post("/api/loadsim/heat-load/export/pdf")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(pdfReq)))
                .andExpect(status().isOk())
                .andReturn();
        Assertions.assertTrue(pdfRes.getResponse().getContentAsByteArray().length > 8000);

        MvcResult xlsxRes = mockMvc.perform(get("/api/loadsim/heat-load/export/excel")
                        .param("projectId", String.valueOf(pid))
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andReturn();
        byte[] exportedXlsx = xlsxRes.getResponse().getContentAsByteArray();
        Assertions.assertTrue(exportedXlsx.length > 5000);

        mockMvc.perform(get("/api/loadsim/heat-load/export/csv")
                        .param("projectId", String.valueOf(pid))
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk());

        MockMultipartFile uploadFile = new MockMultipartFile(
                "file", "calc.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                excelService.exportLiveFormulaWorkbook(
                        HeatLoadCalculatorTest.buildExcelGoldenConfig().getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE),
                        "导入测试"));
        MvcResult importRes = mockMvc.perform(multipart("/api/loadsim/heat-load/import/excel")
                        .file(uploadFile)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode importBody = objectMapper.readTree(importRes.getResponse().getContentAsString());
        Assertions.assertEquals(200, importBody.path("code").asInt());
        Assertions.assertEquals(5, importBody.path("data").path("scenario").path("zones").size());
        Assertions.assertEquals(1337.5, importBody.path("data").path("result").path("totals").path("designLoadKw").asDouble(), 0.1);
    }

    @Test
    public void testProjectWithoutSurveyOrAreaDoesNotThrowNpe() throws Exception {
        String adminToken = tokenFor("admin");

        LoadProject p = new LoadProject();
        p.setParentId(0L);
        p.setNodeType(LoadProject.NODE_TYPE_PROJECT);
        p.setProjectCode("HL_EMPTY_" + System.currentTimeMillis());
        p.setProjectName("无收资空白供暖测试项目");
        p.setProvinceName("内蒙古自治区");
        p.setCityName("呼和浩特市");
        p.setSceneType("OFFICE");
        LoadProject created = projectService.createProject(p);
        Long pid = created.getProjectId();

        MvcResult detailRes = mockMvc.perform(get("/api/loadsim/heat-load/detail")
                        .param("projectId", String.valueOf(pid))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode detailBody = objectMapper.readTree(detailRes.getResponse().getContentAsByteArray());
        Assertions.assertEquals(200, detailBody.path("code").asInt());
        JsonNode detailData = detailBody.path("data");
        Assertions.assertFalse(detailData.path("exists").asBoolean());
        JsonNode baseline = detailData.path("config").path("scenarios").path(HeatLoadEnums.SCENARIO_BASELINE);
        Assertions.assertTrue(baseline.path("global").path("totalAreaM2").isNull());
        Assertions.assertEquals(1, baseline.path("zones").size());
        Assertions.assertEquals("z_1", baseline.path("zones").get(0).path("zoneId").asText());
        Assertions.assertEquals("1号楼", baseline.path("zones").get(0).path("name").asText());

        MvcResult diffRes = mockMvc.perform(get("/api/loadsim/heat-load/prefill-diff")
                        .param("projectId", String.valueOf(pid))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode diffBody = objectMapper.readTree(diffRes.getResponse().getContentAsByteArray());
        Assertions.assertEquals(200, diffBody.path("code").asInt());
    }
}
