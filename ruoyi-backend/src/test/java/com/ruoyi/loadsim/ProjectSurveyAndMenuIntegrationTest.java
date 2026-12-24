package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.SysLoadCalendar;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyFileMapper;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyMapper;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.service.SysUserService;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Plan A 3 级菜单整合正名 + 三类能源费用托管调研收资表全链路集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class ProjectSurveyAndMenuIntegrationTest {

    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void registerUploadDir(DynamicPropertyRegistry registry) {
        registry.add("loadsim.upload-dir", () -> tempUploadDir.toAbsolutePath().toString());
    }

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
    private CalendarService calendarService;

    @Autowired
    private LoadProjectSurveyMapper surveyMapper;

    @Autowired
    private LoadProjectSurveyFileMapper surveyFileMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String tokenFor(String username) {
        return jwtTokenService.createToken(userService.loadLoginUserByUsername(username));
    }

    @Test
    public void testPlanAThreeLevelMenuTreeForAdminOperatorViewer() throws Exception {
        for (String user : Arrays.asList("admin", "operator", "viewer")) {
            MvcResult res = mockMvc.perform(get("/api/auth/getInfo")
                            .header("Authorization", "Bearer " + tokenFor(user)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andReturn();

            JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
            JsonNode menus = root.path("data").path("menus");
            int minTopMenus = "admin".equals(user) ? 7 : 5;
            Assertions.assertTrue(menus.isArray() && menus.size() >= minTopMenus, user + " 应有至少" + minTopMenus + "个一级菜单");

            // 0. 全域地图首页 (900)
            JsonNode m900 = findMenuById(menus, 900L);
            Assertions.assertNotNull(m900, user + " 应包含全域地图首页菜单");
            Assertions.assertEquals("/home", m900.path("path").asText());

            // 1. 项目与前期管理 -> 项目收资情况表
            JsonNode m1000 = findMenuById(menus, 1000L);
            Assertions.assertNotNull(m1000);
            Assertions.assertEquals("项目与前期管理", m1000.path("menuName").asText());
            Assertions.assertNotNull(findMenuById(m1000.path("children"), 1001L), user + " 应可见项目收资情况表");

            // 2. 电力负荷分析 -> 2002 / 2003 / 2006 / 2004（已下线 4002 通用基准曲线配置）
            JsonNode m2000 = findMenuById(menus, 2000L);
            Assertions.assertNotNull(m2000);
            Assertions.assertEquals("电力负荷分析", m2000.path("menuName").asText());
            Assertions.assertNotNull(findMenuById(m2000.path("children"), 2002L));
            Assertions.assertNotNull(findMenuById(m2000.path("children"), 2003L));
            Assertions.assertNotNull(findMenuById(m2000.path("children"), 2006L));
            Assertions.assertNotNull(findMenuById(m2000.path("children"), 2004L));
            Assertions.assertNull(findMenuById(m2000.path("children"), 4002L), user + " 电力负荷分析下不应再包含已下线的通用基准曲线配置");

            // 3. 专项改造计算 (7000) -> 3级目录 (供暖与热泵改造5000 / 光伏改造4000 / 水7001 / 照明7002 / 其他7003)
            JsonNode m7000 = findMenuById(menus, 7000L);
            Assertions.assertNotNull(m7000);
            Assertions.assertEquals("专项改造计算", m7000.path("menuName").asText());
            JsonNode m5000 = findMenuById(m7000.path("children"), 5000L);
            Assertions.assertNotNull(m5000);
            Assertions.assertEquals("供暖与热泵改造", m5000.path("menuName").asText());
            Assertions.assertNotNull(findMenuById(m5000.path("children"), 5004L));
            Assertions.assertEquals("供暖设计热负荷计算", findMenuById(m5000.path("children"), 5004L).path("menuName").asText());
            Assertions.assertNotNull(findMenuById(m5000.path("children"), 5003L));
            Assertions.assertNotNull(findMenuById(m5000.path("children"), 5001L));
            Assertions.assertNotNull(findMenuById(m5000.path("children"), 5002L));

            JsonNode m4000 = findMenuById(m7000.path("children"), 4000L);
            Assertions.assertNotNull(m4000);
            Assertions.assertEquals("光伏改造", m4000.path("menuName").asText());
            Assertions.assertEquals("屋面光伏排布评估", findMenuById(m4000.path("children"), 2008L).path("menuName").asText());
            Assertions.assertEquals("光伏发电量计算", findMenuById(m4000.path("children"), 4003L).path("menuName").asText());
            Assertions.assertNotNull(findMenuById(m4000.path("children"), 4001L));

            Assertions.assertNotNull(findMenuById(m7000.path("children"), 7001L));
            Assertions.assertNotNull(findMenuById(m7000.path("children"), 7002L));
            Assertions.assertNotNull(findMenuById(m7000.path("children"), 7003L));

            // 4. 综合仿真与汇总 (8000) -> 源网荷储联合测算 (2007) & 项目综合汇总与总表 (2009)
            JsonNode m8000 = findMenuById(menus, 8000L);
            Assertions.assertNotNull(m8000);
            Assertions.assertEquals("综合仿真与汇总", m8000.path("menuName").asText());
            Assertions.assertEquals("源网荷储联合测算", findMenuById(m8000.path("children"), 2007L).path("menuName").asText());
            Assertions.assertEquals("项目综合汇总与总表", findMenuById(m8000.path("children"), 2009L).path("menuName").asText());
        }
    }

    @Test
    public void testThreeTemplatesSaveSwitchSyncCalendarAttachmentsExcelCsvRoundtripAndCascadeDelete() throws Exception {
        String adminToken = tokenFor("admin");
        String operatorToken = tokenFor("operator");
        String suffix = String.valueOf(System.currentTimeMillis());

        // 1. 创建学校项目与目标导入项目
        LoadProject schoolProj = new LoadProject();
        schoolProj.setProjectCode("SCH-" + suffix);
        schoolProj.setProjectName("第一实验中学-" + suffix);
        schoolProj.setSceneType("SCHOOL");
        schoolProj.setDefaultYear(2026);
        Long schoolPid = projectService.createProject(schoolProj).getProjectId();

        LoadProject targetProj = new LoadProject();
        targetProj.setProjectCode("IMP-" + suffix);
        targetProj.setProjectName("导入验证中学-" + suffix);
        targetProj.setSceneType("GENERAL");
        targetProj.setDefaultYear(2026);
        Long targetPid = projectService.createProject(targetProj).getProjectId();

        // 2. 获取初始草稿（应自动推断 SCHOOL 模板及 4 栋预设楼栋）
        MvcResult initRes = mockMvc.perform(get("/api/loadsim/survey/detail")
                        .param("projectId", String.valueOf(schoolPid))
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.templateType").value("SCHOOL"))
                .andReturn();
        JsonNode initData = objectMapper.readTree(initRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        Assertions.assertEquals(4, initData.path("surveyData").path("heating").path("buildings").size());

        // 3. 构造完整学校调研数据（含寒暑假、超高>3m、变压器、三年电费、分栋清单、30/60匹）并保存
        Map<String, Object> surveyData = objectMapper.convertValue(initData.path("surveyData"), Map.class);
        Map<String, Object> general = (Map<String, Object>) surveyData.get("general");
        general.put("unitName", "乌拉特后旗第一实验中学");
        general.put("contactName", "张老师");
        general.put("contactPhone", "13800001234");
        general.put("buildingAreaM2", 12000.0);
        general.put("roofAreaM2", 3200.0);
        general.put("staffCount", 120);
        general.put("studentCount", 1800);
        general.put("boardingStudentCount", 600);
        general.put("winterVacationStart", "2026-01-15");
        general.put("winterVacationEnd", "2026-01-20");
        general.put("summerVacationStart", "2026-07-10");
        general.put("summerVacationEnd", "2026-07-15");

        Map<String, Object> elec = (Map<String, Object>) surveyData.get("electricity");
        Map<String, Object> tr = new LinkedHashMap<>();
        tr.put("name", "1#箱变");
        tr.put("capacityKva", 800.0);
        tr.put("model", "SCB13-800");
        tr.put("status", "在用");
        elec.put("transformers", Collections.singletonList(tr));
        elec.put("voltageLevel", "10kV");
        Map<String, Object> elecFees = (Map<String, Object>) elec.get("annualFees");
        elecFees.put("2024", 42.5);
        elecFees.put("2025", 45.0);
        elecFees.put("2026", 46.8);
        elec.put("tariffSettlementMode", "单一制分时电价");

        Map<String, Object> heating = (Map<String, Object>) surveyData.get("heating");
        heating.put("heatingMode", "市政集中供暖");
        heating.put("unitPrice", 32.0);
        heating.put("heatingAreaM2", 10000.0);
        Map<String, Object> hc = new LinkedHashMap<>();
        hc.put("name", "体育馆超高大厅");
        hc.put("areaM2", 1000.0);
        hc.put("heightM", 9.0);
        heating.put("highCeilingSpaces", Collections.singletonList(hc)); // 1000*(9/3-1) = +2000 -> 12000㎡
        List<Map<String, Object>> bldgs = (List<Map<String, Object>>) heating.get("buildings");
        bldgs.get(0).put("areaM2", 5000.0);
        bldgs.get(0).put("pipeLengthM", 85.0);

        Map<String, Object> saveBody = new LinkedHashMap<>();
        saveBody.put("projectId", schoolPid);
        saveBody.put("templateType", "SCHOOL");
        saveBody.put("surveyStatus", "COMPLETED");
        saveBody.put("surveyDate", "2026-12-02");
        saveBody.put("surveyorName", "王工");
        saveBody.put("surveyData", surveyData);

        MvcResult saveRes = mockMvc.perform(post("/api/loadsim/survey/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(saveBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.metrics.adjustedHeatingAreaM2").value(12000.0))
                .andExpect(jsonPath("$.data.metrics.transformerTotalKva").value(800.0))
                .andExpect(jsonPath("$.data.metrics.recommendedHpUnit").value("60匹"))
                .andReturn();
        JsonNode savedNode = objectMapper.readTree(saveRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        Assertions.assertTrue(savedNode.path("completeness").path("pct").asInt() > 20);

        // 4. 校验模板切换保留通用数据 (SCHOOL -> HOSPITAL -> SCHOOL)
        mockMvc.perform(post("/api/loadsim/survey/switch-template")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + schoolPid + ",\"templateType\":\"HOSPITAL\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.templateType").value("HOSPITAL"))
                .andExpect(jsonPath("$.data.surveyData.general.unitName").value("乌拉特后旗第一实验中学"));

        mockMvc.perform(post("/api/loadsim/survey/switch-template")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + schoolPid + ",\"templateType\":\"SCHOOL\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.templateType").value("SCHOOL"));

        // 5. 校验一键同步至项目与寒暑假至工作日历
        mockMvc.perform(post("/api/loadsim/survey/sync-project")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + schoolPid + ",\"year\":2026,\"syncSceneType\":true,\"syncVoltageLevel\":true,\"syncVacations\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.vacationDaysSynced").value(12));

        Map<LocalDate, String> cal2026 = calendarService.ensureAndGetYearCalendarMap(schoolPid, 2026);
        Assertions.assertEquals("VACATION", cal2026.get(LocalDate.of(2026, 1, 16)));
        Assertions.assertEquals("VACATION", cal2026.get(LocalDate.of(2026, 7, 12)));

        // 6. 校验附件上传、鉴权预览下载与权限隔离删除
        byte[] validPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4};
        MockMultipartFile photo = new MockMultipartFile(
                "file", "rooftop_photo.png", "image/png", validPng);
        MvcResult uploadRes = mockMvc.perform(multipart("/api/loadsim/survey/files/upload")
                        .file(photo)
                        .param("projectId", String.valueOf(schoolPid))
                        .param("sectionCode", "GENERAL")
                        .param("itemLabel", "屋顶防水")
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isImage").value(1))
                .andReturn();
        Long fileId = objectMapper.readTree(uploadRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("fileId").asLong();

        mockMvc.perform(get("/api/loadsim/survey/files/" + fileId + "/content")
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(validPng));

        // operator 无 loadsim:survey:remove 权限，删除应返回 403
        mockMvc.perform(delete("/api/loadsim/survey/files/" + fileId)
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // admin 有删除权限
        mockMvc.perform(delete("/api/loadsim/survey/files/" + fileId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 7. 校验导出 Excel (5 Sheets) & CSV 并反向导入到 targetPid
        MvcResult xlsxRes = mockMvc.perform(get("/api/loadsim/survey/export/excel")
                        .param("projectId", String.valueOf(schoolPid))
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andReturn();
        byte[] xlsxBytes = xlsxRes.getResponse().getContentAsByteArray();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
            Assertions.assertEquals(5, wb.getNumberOfSheets());
            Sheet s1 = wb.getSheetAt(0);
            Assertions.assertEquals("调研收资主表(4列)", s1.getSheetName());
        }

        MvcResult csvRes = mockMvc.perform(get("/api/loadsim/survey/export/csv")
                        .param("projectId", String.valueOf(schoolPid))
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andReturn();
        byte[] csvBytes = csvRes.getResponse().getContentAsByteArray();
        String csvText = new String(csvBytes, StandardCharsets.UTF_8);
        Assertions.assertTrue(csvText.contains("学校能源费用托管项目调研收资表"));
        Assertions.assertTrue(csvText.contains("乌拉特后旗第一实验中学"));

        // 反向导入 CSV 至新项目并校验核心字段还原
        MockMultipartFile importCsv = new MockMultipartFile("file", "survey_import.csv", "text/csv", csvBytes);
        mockMvc.perform(multipart("/api/loadsim/survey/import")
                        .file(importCsv)
                        .param("projectId", String.valueOf(targetPid))
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.templateType").value("SCHOOL"))
                .andExpect(jsonPath("$.data.survey.surveyData.general.unitName").value("乌拉特后旗第一实验中学"))
                .andExpect(jsonPath("$.data.survey.surveyData.general.buildingAreaM2").value(12000.0))
                .andExpect(jsonPath("$.data.survey.surveyData.electricity.annualFees.2026").value(46.8));

        // 8. 校验区域进度总览与汇总导出，以及 shared-context 包含 survey
        mockMvc.perform(get("/api/loadsim/survey/overview")
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.projectCount").isNumber());

        MvcResult rollupRes = mockMvc.perform(get("/api/loadsim/survey/export/rollup")
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andReturn();
        Assertions.assertTrue(rollupRes.getResponse().getContentAsByteArray().length > 1000);

        mockMvc.perform(get("/api/loadsim/project/shared-context")
                        .param("projectId", String.valueOf(schoolPid))
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.survey.exists").value(true))
                .andExpect(jsonPath("$.data.survey.unitName").value("乌拉特后旗第一实验中学"));

        // 9. 校验删除项目级联逻辑删除收资表与附件
        projectService.deleteProject(schoolPid);
        Integer activeSurvCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM load_project_survey WHERE project_id = ? AND del_flag = '0'",
                Integer.class, schoolPid);
        Assertions.assertEquals(0, activeSurvCnt);
    }

    @Test
    public void testProjectLocationCreateInheritUpdateAndSharedContext() throws Exception {
        String operatorToken = tokenFor("operator");
        String suffix = String.valueOf(System.currentTimeMillis());

        // 1. 创建含标准位置信息的分组节点 (GROUP)
        Map<String, Object> groupBody = new LinkedHashMap<>();
        groupBody.put("nodeType", "GROUP");
        groupBody.put("parentId", 0);
        groupBody.put("projectName", "乌拉特后旗教育分组-" + suffix);
        groupBody.put("projectCode", "GRP-LOC-" + suffix);
        groupBody.put("provinceName", "内蒙古自治区");
        groupBody.put("cityName", "巴彦淖尔市");
        groupBody.put("districtName", "乌拉特后旗");
        groupBody.put("locationAddress", "内蒙古自治区巴彦淖尔市乌拉特后旗");
        groupBody.put("longitude", 107.0714);
        groupBody.put("latitude", 41.0846);

        MvcResult grpRes = mockMvc.perform(post("/api/loadsim/project/create")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(groupBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.longitude").value(107.0714))
                .andExpect(jsonPath("$.data.latitude").value(41.0846))
                .andReturn();
        Long groupId = objectMapper.readTree(grpRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("projectId").asLong();

        // 2. 创建未传位置字段的子项目 -> 应自动继承父分组位置并填充 regionName
        Map<String, Object> childBody = new LinkedHashMap<>();
        childBody.put("nodeType", "PROJECT");
        childBody.put("parentId", groupId);
        childBody.put("projectName", "第一中学节能项目-" + suffix);
        childBody.put("projectCode", "PROJ-LOC-" + suffix);
        childBody.put("sceneType", "SCHOOL");

        MvcResult childRes = mockMvc.perform(post("/api/loadsim/project/create")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(childBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.provinceName").value("内蒙古自治区"))
                .andExpect(jsonPath("$.data.cityName").value("巴彦淖尔市"))
                .andExpect(jsonPath("$.data.districtName").value("乌拉特后旗"))
                .andExpect(jsonPath("$.data.regionName").value("乌拉特后旗"))
                .andExpect(jsonPath("$.data.longitude").value(107.0714))
                .andExpect(jsonPath("$.data.latitude").value(41.0846))
                .andReturn();
        Long childId = objectMapper.readTree(childRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("projectId").asLong();

        // 3. 精确坐标更新、局部更新保留与非法坐标拦截
        Map<String, Object> updateBody = new LinkedHashMap<>();
        updateBody.put("projectId", childId);
        updateBody.put("longitude", 107.081234);
        updateBody.put("latitude", 41.091234);
        mockMvc.perform(put("/api/loadsim/project/update")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.longitude").value(107.081234))
                .andExpect(jsonPath("$.data.latitude").value(41.091234));

        // 仅改 remark 局部更新不得清空既有坐标
        Map<String, Object> remarkOnly = new LinkedHashMap<>();
        remarkOnly.put("projectId", childId);
        remarkOnly.put("remark", "局部更新备注测试");
        mockMvc.perform(put("/api/loadsim/project/update")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(remarkOnly)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.longitude").value(107.081234))
                .andExpect(jsonPath("$.data.locationAddress").value("内蒙古自治区巴彦淖尔市乌拉特后旗"));

        // 越界与单边坐标拦截
        mockMvc.perform(put("/api/loadsim/project/update")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + childId + ",\"longitude\":200.0,\"latitude\":40.0}"))
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not(200)));
        mockMvc.perform(put("/api/loadsim/project/update")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + childId + ",\"longitude\":107.0}"))
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not(200)));

        // 4. shared-context 应透出项目位置汇总与推荐倾角
        mockMvc.perform(get("/api/loadsim/project/shared-context")
                        .param("projectId", String.valueOf(childId))
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.project.longitude").value(107.081234))
                .andExpect(jsonPath("$.data.project.latitude").value(41.091234))
                .andExpect(jsonPath("$.data.location.configured").value(true))
                .andExpect(jsonPath("$.data.location.recommendedTiltDeg").isNumber());

        // 5. 分组共享配置级联更新组位置与下级项目位置
        Map<String, Object> sharedCfgInner = new LinkedHashMap<>();
        sharedCfgInner.put("provinceName", "内蒙古自治区");
        sharedCfgInner.put("cityName", "呼和浩特市");
        sharedCfgInner.put("districtName", "新城区");
        sharedCfgInner.put("locationAddress", "内蒙古自治区呼和浩特市新城区");
        sharedCfgInner.put("longitude", 111.7492);
        sharedCfgInner.put("latitude", 40.8426);
        sharedCfgInner.put("cascadeBasicAttrsToChildren", true);

        Map<String, Object> sharedCfgReq = Collections.singletonMap("config", sharedCfgInner);
        mockMvc.perform(post("/api/loadsim/project/" + groupId + "/group-config")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sharedCfgReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.cascadedBasicCount").value(1));

        LoadProject updatedChild = projectService.getProject(childId);
        Assertions.assertEquals("呼和浩特市", updatedChild.getCityName());
        Assertions.assertEquals(111.7492, updatedChild.getLongitude(), 0.0001);
        Assertions.assertEquals(40.8426, updatedChild.getLatitude(), 0.0001);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testTreeSurveyOverviewAndRollupPastThreeYearsAggregation() throws Exception {
        String operatorToken = tokenFor("operator");
        String suffix = String.valueOf(System.currentTimeMillis());
        int currentYear = LocalDate.now().getYear();
        int y1 = currentYear - 3;
        int y2 = currentYear - 2;
        int y3 = currentYear - 1;

        LoadProject grp = new LoadProject();
        grp.setNodeType("GROUP");
        grp.setParentId(0L);
        grp.setProjectName("三年汇总测试分组-" + suffix);
        grp.setProjectCode("GRP-3Y-" + suffix);
        Long grpId = projectService.createProject(grp).getProjectId();

        LoadProject pA = new LoadProject();
        pA.setNodeType("PROJECT");
        pA.setParentId(grpId);
        pA.setProjectName("项目A-" + suffix);
        pA.setProjectCode("PA-3Y-" + suffix);
        pA.setSceneType("SCHOOL");
        Long pidA = projectService.createProject(pA).getProjectId();

        LoadProject pB = new LoadProject();
        pB.setNodeType("PROJECT");
        pB.setParentId(grpId);
        pB.setProjectName("项目B-" + suffix);
        pB.setProjectCode("PB-3Y-" + suffix);
        pB.setSceneType("GENERAL");
        Long pidB = projectService.createProject(pB).getProjectId();

        // 项目A：填写 y2（电+水+暖 = 60.0）与 y3（电+气 = 50.0），y1 不填
        Map<String, Object> dataA = new LinkedHashMap<>();
        dataA.put("general", Collections.singletonMap("unitName", "实验小学A"));
        Map<String, Object> elecA = new LinkedHashMap<>();
        Map<String, Object> elecFeesA = new LinkedHashMap<>();
        elecFeesA.put(String.valueOf(y2), 30.0);
        elecFeesA.put(String.valueOf(y3), 40.0);
        elecA.put("annualFees", elecFeesA);
        dataA.put("electricity", elecA);
        dataA.put("water", Collections.singletonMap("annualFees", Collections.singletonMap(String.valueOf(y2), 5.0)));
        dataA.put("gas", Collections.singletonMap("annualFees", Collections.singletonMap(String.valueOf(y3), 10.0)));
        dataA.put("heating", Collections.singletonMap("annualFees", Collections.singletonMap(String.valueOf(y2), 25.0)));

        Map<String, Object> saveA = new LinkedHashMap<>();
        saveA.put("projectId", pidA);
        saveA.put("templateType", "SCHOOL");
        saveA.put("surveyStatus", "COMPLETED");
        saveA.put("surveyData", dataA);
        mockMvc.perform(post("/api/loadsim/survey/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(saveA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 项目B：仅填 y3（逐月电费之和 15.0 + 水费 3.5，hasGas=false 忽略残留气费），y1/y2 均不填
        Map<String, Object> dataB = new LinkedHashMap<>();
        dataB.put("general", Collections.singletonMap("unitName", "机关楼B"));
        List<Double> bMonths = new ArrayList<>(Collections.nCopies(12, (Double) null));
        bMonths.set(0, 10.0);
        bMonths.set(1, 5.0);
        dataB.put("electricity", Collections.singletonMap("monthlyFees", Collections.singletonMap(String.valueOf(y3), bMonths)));
        dataB.put("water", Collections.singletonMap("annualFees", Collections.singletonMap(String.valueOf(y3), 3.5)));
        Map<String, Object> gasB = new LinkedHashMap<>();
        gasB.put("hasGas", false);
        gasB.put("annualFees", Collections.singletonMap(String.valueOf(y3), 99.0));
        dataB.put("gas", gasB);

        Map<String, Object> saveB = new LinkedHashMap<>();
        saveB.put("projectId", pidB);
        saveB.put("templateType", "GOV_AGENCY");
        saveB.put("surveyStatus", "DRAFT");
        saveB.put("surveyData", dataB);
        mockMvc.perform(post("/api/loadsim/survey/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(saveB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 校验 /api/loadsim/survey/overview 仅返回有数据的 y2 和 y3，省略无数据的 y1
        MvcResult ovRes = mockMvc.perform(get("/api/loadsim/survey/overview")
                        .param("rootProjectId", String.valueOf(grpId))
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.summary.pastThreeYears.length()").value(2))
                .andExpect(jsonPath("$.data.summary.pastThreeYears[0]").value(y2))
                .andExpect(jsonPath("$.data.summary.pastThreeYears[1]").value(y3))
                .andReturn();

        JsonNode ovData = objectMapper.readTree(ovRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        JsonNode sumYears = ovData.path("summary").path("pastThreeYearFees");
        Assertions.assertEquals(2, sumYears.size());
        Assertions.assertEquals(y2, sumYears.get(0).path("year").asInt());
        Assertions.assertEquals(30.0, sumYears.get(0).path("elecWan").asDouble(), 0.0001);
        Assertions.assertEquals(5.0, sumYears.get(0).path("waterWan").asDouble(), 0.0001);
        Assertions.assertTrue(sumYears.get(0).path("gasWan").isNull());
        Assertions.assertEquals(25.0, sumYears.get(0).path("heatingWan").asDouble(), 0.0001);
        Assertions.assertEquals(60.0, sumYears.get(0).path("totalWan").asDouble(), 0.0001);
        Assertions.assertEquals(1, sumYears.get(0).path("projectCount").asInt());

        Assertions.assertEquals(y3, sumYears.get(1).path("year").asInt());
        Assertions.assertEquals(55.0, sumYears.get(1).path("elecWan").asDouble(), 0.0001);
        Assertions.assertEquals(3.5, sumYears.get(1).path("waterWan").asDouble(), 0.0001);
        Assertions.assertEquals(10.0, sumYears.get(1).path("gasWan").asDouble(), 0.0001);
        Assertions.assertTrue(sumYears.get(1).path("heatingWan").isNull());
        Assertions.assertEquals(68.5, sumYears.get(1).path("totalWan").asDouble(), 0.0001);
        Assertions.assertEquals(2, sumYears.get(1).path("projectCount").asInt());

        JsonNode rowA = null;
        JsonNode rowB = null;
        for (JsonNode item : ovData.path("items")) {
            if (item.path("projectId").asLong() == pidA) rowA = item;
            if (item.path("projectId").asLong() == pidB) rowB = item;
        }
        Assertions.assertNotNull(rowA);
        Assertions.assertNotNull(rowB);
        Assertions.assertFalse(rowA.path("pastThreeYearFees").has(String.valueOf(y1)));
        Assertions.assertEquals(60.0, rowA.path("pastThreeYearFees").path(String.valueOf(y2)).path("totalWan").asDouble(), 0.0001);
        Assertions.assertEquals(50.0, rowA.path("pastThreeYearFees").path(String.valueOf(y3)).path("totalWan").asDouble(), 0.0001);
        Assertions.assertFalse(rowB.path("pastThreeYearFees").has(String.valueOf(y1)));
        Assertions.assertFalse(rowB.path("pastThreeYearFees").has(String.valueOf(y2)));
        Assertions.assertEquals(18.5, rowB.path("pastThreeYearFees").path(String.valueOf(y3)).path("totalWan").asDouble(), 0.0001);

        // 校验分组汇总总表 Excel 导出动态列与数值
        MvcResult rollupRes = mockMvc.perform(get("/api/loadsim/survey/export/rollup")
                        .param("rootProjectId", String.valueOf(grpId))
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andReturn();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(rollupRes.getResponse().getContentAsByteArray()))) {
            Sheet sh = wb.getSheetAt(0);
            String meta = sh.getRow(1).getCell(0).getStringCellValue();
            Assertions.assertTrue(meta.contains(y2 + "年水电气暖总费用：60 万元"));
            Assertions.assertTrue(meta.contains(y3 + "年水电气暖总费用：68.5 万元"));
            Assertions.assertFalse(meta.contains(y1 + "年"));

            List<String> headers = new ArrayList<>();
            for (int c = 0; c < sh.getRow(2).getLastCellNum(); c++) {
                headers.add(sh.getRow(2).getCell(c).getStringCellValue());
            }
            int y2Idx = headers.indexOf(y2 + "年水电气暖总费用(万元)");
            int y3Idx = headers.indexOf(y3 + "年水电气暖总费用(万元)");
            Assertions.assertTrue(y2Idx > 0 && y3Idx > 0);
            Assertions.assertEquals(-1, headers.indexOf(y1 + "年水电气暖总费用(万元)"));

            for (int r = 3; r <= sh.getLastRowNum(); r++) {
                String pName = sh.getRow(r).getCell(1).getStringCellValue();
                if (pName.startsWith("项目A-")) {
                    Assertions.assertEquals("60", sh.getRow(r).getCell(y2Idx).getStringCellValue());
                    Assertions.assertEquals("50", sh.getRow(r).getCell(y3Idx).getStringCellValue());
                } else if (pName.startsWith("项目B-")) {
                    Assertions.assertEquals("", sh.getRow(r).getCell(y2Idx).getStringCellValue());
                    Assertions.assertEquals("18.5", sh.getRow(r).getCell(y3Idx).getStringCellValue());
                }
            }
        }
    }

    private JsonNode findMenuById(JsonNode menus, long targetId) {
        if (menus == null || !menus.isArray()) return null;
        for (JsonNode m : menus) {
            if (m.path("menuId").asLong() == targetId) {
                return m;
            }
        }
        return null;
    }
}
