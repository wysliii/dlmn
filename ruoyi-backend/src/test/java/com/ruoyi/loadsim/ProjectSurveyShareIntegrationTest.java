package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurvey;
import com.ruoyi.loadsim.survey.service.ProjectSurveyService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.service.SysUserService;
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

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 项目收资情况表免登录分享与自动保存全链路集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class ProjectSurveyShareIntegrationTest {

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
    private ProjectSurveyService surveyService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String tokenFor(String username) {
        return jwtTokenService.createToken(userService.loadLoginUserByUsername(username));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testShareLifecycleSecurityAutoSaveAttachmentsAndCascadeDelete() throws Exception {
        String operatorToken = tokenFor("operator");
        String viewerToken = tokenFor("viewer");
        String suffix = String.valueOf(System.currentTimeMillis());

        LoadProject schoolProj = new LoadProject();
        schoolProj.setProjectCode("SH-SCH-" + suffix);
        schoolProj.setProjectName("免登录分享实验中学-" + suffix);
        schoolProj.setSceneType("SCHOOL");
        schoolProj.setRegionName("测试区县");
        schoolProj.setDefaultYear(2026);
        Long pid = projectService.createProject(schoolProj).getProjectId();

        LoadProject otherProj = new LoadProject();
        otherProj.setProjectCode("SH-OTH-" + suffix);
        otherProj.setProjectName("隔离对比项目-" + suffix);
        otherProj.setSceneType("OFFICE");
        otherProj.setDefaultYear(2026);
        Long otherPid = projectService.createProject(otherProj).getProjectId();

        // 1. viewer 无 loadsim:survey:edit 权限，严禁读取或生成分享令牌
        mockMvc.perform(get("/api/loadsim/survey/share")
                        .param("projectId", String.valueOf(pid))
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/loadsim/survey/share/save")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + ",\"enabled\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 2. operator 生成分享链接
        MvcResult createShareRes = mockMvc.perform(post("/api/loadsim/survey/share/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + ",\"enabled\":1,\"allowUpload\":1,\"expireDays\":30,\"remark\":\"请核对近三年电费并拍照上传铭牌\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.exists").value(true))
                .andExpect(jsonPath("$.data.enabled").value(1))
                .andExpect(jsonPath("$.data.allowUpload").value(1))
                .andReturn();

        String shareToken = objectMapper.readTree(createShareRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("shareToken").asText();
        Assertions.assertTrue(shareToken.length() >= 32, "分享令牌应具备足够熵长度");

        // 3. 匿名免登录获取收资表详情，且不包含内部敏感字段
        MvcResult pubGetRes = mockMvc.perform(get("/api/public/survey-share/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.projectName").value(schoolProj.getProjectName()))
                .andExpect(jsonPath("$.data.templateType").value("SCHOOL"))
                .andExpect(jsonPath("$.data.shareMeta.allowUpload").value(true))
                .andExpect(jsonPath("$.data.shareMeta.readOnly").value(false))
                .andReturn();

        String pubGetJson = pubGetRes.getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode pubNode = objectMapper.readTree(pubGetJson).path("data");
        Assertions.assertTrue(pubNode.path("projectLinkage").isMissingNode(), "公开响应不应暴露 projectLinkage");
        Assertions.assertFalse(pubGetJson.contains("storagePath"), "公开响应不应暴露 storagePath");

        // 4. 匿名自动保存草稿与提交完成，校验篡改防护 (templateType / REVIEWED)
        Map<String, Object> surveyData = objectMapper.convertValue(pubNode.path("surveyData"), Map.class);
        Map<String, Object> general = (Map<String, Object>) surveyData.get("general");
        general.put("unitName", "实验中学（业主填报）");
        general.put("contactName", "李主任");
        general.put("contactPhone", "13900008888");
        general.put("buildingAreaM2", 8500.0);

        Map<String, Object> elec = (Map<String, Object>) surveyData.get("electricity");
        Map<String, Object> elecFees = (Map<String, Object>) elec.get("annualFees");
        elecFees.put("2026", 36.5);

        Map<String, Object> savePayload = new LinkedHashMap<>();
        savePayload.put("fillerName", "李主任");
        savePayload.put("templateType", "HOSPITAL"); // 尝试伪造模板类型，应被后端强制忽略
        savePayload.put("surveyStatus", "REVIEWED"); // 尝试伪造已审核状态，应降级为 COMPLETED
        savePayload.put("surveyDate", "2026-12-02");
        savePayload.put("surveyData", surveyData);

        mockMvc.perform(post("/api/public/survey-share/" + shareToken + "/save")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(savePayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.surveyStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.data.saveCount").value(1))
                .andExpect(jsonPath("$.data.lastFillerName").value("李主任"))
                .andExpect(jsonPath("$.data.metrics.latestElecFeeWan").value(36.5));

        LoadProjectSurvey dbSurvey = surveyService.findEntityByProjectId(pid);
        Assertions.assertNotNull(dbSurvey);
        Assertions.assertEquals("SCHOOL", dbSurvey.getTemplateType(), "业主保存不应篡改模板类型");
        Assertions.assertEquals("COMPLETED", dbSurvey.getSurveyStatus(), "业主保存不应直接置为 REVIEWED");
        Assertions.assertEquals("业主:李主任", dbSurvey.getUpdateBy());

        // 5. 匿名上传附件、预览下载、跨项目隔离与仅删己方附件
        byte[] pngA = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 9, 8, 7};
        MockMultipartFile internalFile = new MockMultipartFile(
                "file", "internal_plan.png", "image/png", pngA);
        MvcResult internalUpload = mockMvc.perform(multipart("/api/loadsim/survey/files/upload")
                        .file(internalFile)
                        .param("projectId", String.valueOf(pid))
                        .param("sectionCode", "GENERAL")
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andReturn();
        long internalFileId = objectMapper.readTree(internalUpload.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("fileId").asLong();

        byte[] pngB = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 4, 5, 6};
        MockMultipartFile otherFile = new MockMultipartFile(
                "file", "other_proj.png", "image/png", pngB);
        MvcResult otherUpload = mockMvc.perform(multipart("/api/loadsim/survey/files/upload")
                        .file(otherFile)
                        .param("projectId", String.valueOf(otherPid))
                        .param("sectionCode", "GENERAL")
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andReturn();
        long otherFileId = objectMapper.readTree(otherUpload.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("fileId").asLong();

        byte[] pngOwner = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4};
        MockMultipartFile ownerPhoto = new MockMultipartFile(
                "file", "meter_plate.png", "image/png", pngOwner);
        MvcResult ownerUpload = mockMvc.perform(multipart("/api/public/survey-share/" + shareToken + "/files/upload")
                        .file(ownerPhoto)
                        .param("sectionCode", "ELECTRICITY")
                        .param("itemLabel", "变压器铭牌")
                        .param("fillerName", "李主任"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.file.uploaderLabel").value("业主上传"))
                .andExpect(jsonPath("$.data.file.canDelete").value(true))
                .andReturn();
        long ownerFileId = objectMapper.readTree(ownerUpload.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("file").path("fileId").asLong();

        // 预览己方上传附件成功
        mockMvc.perform(get("/api/public/survey-share/" + shareToken + "/files/" + ownerFileId + "/content"))
                .andExpect(status().isOk())
                .andExpect(content().bytes(pngOwner));

        // 跨项目访问附件被拒绝
        mockMvc.perform(get("/api/public/survey-share/" + shareToken + "/files/" + otherFileId + "/content"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(404));

        // 尝试删除内部人员上传的附件被拒绝
        mockMvc.perform(delete("/api/public/survey-share/" + shareToken + "/files/" + internalFileId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 删除业主自己上传的附件成功
        mockMvc.perform(delete("/api/public/survey-share/" + shareToken + "/files/" + ownerFileId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 6. 内部人员将收资表标记为 REVIEWED 后，公开页转为只读，禁止修改与上传
        Map<String, Object> reviewBody = new LinkedHashMap<>();
        reviewBody.put("projectId", pid);
        reviewBody.put("surveyStatus", "REVIEWED");
        reviewBody.put("surveyData", surveyData);
        mockMvc.perform(post("/api/loadsim/survey/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reviewBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.surveyStatus").value("REVIEWED"));

        mockMvc.perform(get("/api/public/survey-share/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shareMeta.readOnly").value(true));

        mockMvc.perform(post("/api/public/survey-share/" + shareToken + "/save")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(savePayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(multipart("/api/public/survey-share/" + shareToken + "/files/upload")
                        .file(ownerPhoto)
                        .param("sectionCode", "ELECTRICITY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 7. 停用、过期与清除有效期为长期有效
        mockMvc.perform(post("/api/loadsim/survey/share/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + ",\"enabled\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(0));

        mockMvc.perform(get("/api/public/survey-share/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(410));

        // 重新启用但设为过去时间 -> 410 过期
        mockMvc.perform(post("/api/loadsim/survey/share/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + ",\"enabled\":1,\"expireTime\":\"2020-01-01 00:00:00\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expired").value(true));

        mockMvc.perform(get("/api/public/survey-share/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(410));

        // 设为长期有效 (expireDays=0) -> expireTime 应清为 null 并恢复 200
        mockMvc.perform(post("/api/loadsim/survey/share/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + ",\"enabled\":1,\"expireDays\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expireTime").value((Object) null))
                .andExpect(jsonPath("$.data.expired").value(false));

        mockMvc.perform(get("/api/public/survey-share/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 8. 重置链接：旧链接作废 (404)，新链接可用 (200)
        MvcResult resetRes = mockMvc.perform(post("/api/loadsim/survey/share/reset-token")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String newToken = objectMapper.readTree(resetRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("shareToken").asText();
        Assertions.assertNotEquals(shareToken, newToken);

        mockMvc.perform(get("/api/public/survey-share/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(404));

        mockMvc.perform(get("/api/public/survey-share/" + newToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 9. 删除项目级联逻辑删除分享记录，新链接立即失效 (404)
        projectService.deleteProject(pid);
        Integer activeShareCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM load_project_survey_share WHERE project_id = ? AND del_flag = '0'",
                Integer.class, pid);
        Assertions.assertEquals(0, activeShareCnt);

        mockMvc.perform(get("/api/public/survey-share/" + newToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(404));
    }
}
