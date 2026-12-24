package com.ruoyi.loadsim.survey;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.config.AiDataInitializer;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.service.SysUserService;
import org.springframework.jdbc.core.JdbcTemplate;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 项目收资 AI 智能抽取、双层矛盾校验、预填应用与安全权限端到端集成测试（H2 + 本地 Mock HTTP 网关）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class SurveyAiExtractIntegrationTest {

    private static HttpServer mockGateway;
    private static String mockBaseUrl;
    private static final AtomicBoolean simulateReasoning502Once = new AtomicBoolean(false);
    private static final AtomicInteger lastRetryMaxTokens = new AtomicInteger(0);
    private static volatile String lastRetryReasoningEffort = "";
    private static volatile Boolean lastRetryEnableThinking = null;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private SysUserService userService;
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private LoadProjectService projectService;
    @Autowired private AiDataInitializer aiDataInitializer;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeAll
    public static void startMock() throws Exception {
        mockGateway = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockGateway.setExecutor(Executors.newCachedThreadPool());
        int port = mockGateway.getAddress().getPort();
        mockBaseUrl = "http://127.0.0.1:" + port + "/v1";

        mockGateway.createContext("/v1/models", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                sendJson(ex, 200, "{\"object\":\"list\",\"data\":[{\"id\":\"survey-mock-vl\",\"owned_by\":\"mock\"}]}");
            }
        });

        mockGateway.createContext("/v1/chat/completions", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                String reqStr = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                ObjectMapper om = new ObjectMapper();
                JsonNode reqNode = om.readTree(reqStr);
                lastRetryMaxTokens.set(reqNode.path("max_tokens").asInt(0));
                lastRetryReasoningEffort = reqNode.path("reasoning_effort").asText("");
                lastRetryEnableThinking = reqNode.has("enable_thinking") ? reqNode.path("enable_thinking").asBoolean() : null;

                if (simulateReasoning502Once.compareAndSet(true, false)) {
                    sendJson(ex, 502, "{\"error\":{\"code\":null,\"message\":\"WorkBuddy: an empty reply (the model answered nothing; try again) — cut at its length, the whole output spent on reasoning (the request's limit was 8192 tokens)\",\"type\":\"api_error\"}}");
                    return;
                }

                String payload = "{"
                        + "\"fields\":["
                        + "{\"fieldKey\":\"general.unitName\",\"value\":\"北城实验中学\",\"unit\":\"\",\"confidence\":0.96,\"evidence\":\"文档标题：北城实验中学\"},"
                        + "{\"fieldKey\":\"general.contactName\",\"value\":\"张主任\",\"unit\":\"\",\"confidence\":0.94,\"evidence\":\"联系人：张主任\"},"
                        + "{\"fieldKey\":\"electricity.annualFees.2024\",\"value\":485000,\"unit\":\"元\",\"confidence\":0.93,\"evidence\":\"2024年电费485000元\"},"
                        + "{\"fieldKey\":\"electricity.annualKwhs.2024\",\"value\":80,\"unit\":\"万kWh\",\"confidence\":0.91,\"evidence\":\"2024年用电量80万度\"},"
                        + "{\"fieldKey\":\"heating.heatingAreaM2\",\"value\":16000,\"unit\":\"㎡\",\"confidence\":0.88,\"evidence\":\"供暖面积16000平米\"},"
                        + "{\"fieldKey\":\"general.buildingAreaM2\",\"value\":12000,\"unit\":\"㎡\",\"confidence\":0.90,\"evidence\":\"总建面12000平米\"}"
                        + "],"
                        + "\"conflicts\":["
                        + "{\"severity\":\"MEDIUM\",\"title\":\"文档中供暖季起止未注明年份\",\"message\":\"需核实是否按10月15日至次年4月15日执行\",\"suggestion\":\"向后勤确认正式供暖日期\",\"relatedFieldKeys\":[\"heating.heatingStartMmDd\"]}"
                        + "],"
                        + "\"missingItems\":[\"近三年逐月电费原始PDF账单\",\"屋顶防水层铺设年份说明\"]"
                        + "}";
                String resp = "{\"id\":\"cmpl-survey-1\",\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":"
                        + new ObjectMapper().writeValueAsString(payload)
                        + "}}],\"usage\":{\"prompt_tokens\":120,\"completion_tokens\":90,\"total_tokens\":210}}";
                sendJson(ex, 200, resp);
            }
        });
        mockGateway.start();
    }

    @AfterAll
    public static void stopMock() {
        if (mockGateway != null) mockGateway.stop(0);
    }

    @Test
    public void testEndToEndSurveyAiExtractApplyValidateAndSecurity() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        // 1. SURVEY_EXTRACT 场景应自动初始化为 implemented = true
        mockMvc.perform(get("/api/ai/manage/scenes/SURVEY_EXTRACT")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.implemented").value(true));

        // 创建两个测试子项目（用于验证业务闭环与跨项目 IDOR 防护）
        LoadProject p1 = createLeafProject("AI收资测试中学A", "SCHOOL");
        LoadProject p2 = createLeafProject("AI收资测试学校B", "SCHOOL");

        // 预先在 p1 写入建筑总面积 10000（后续 AI 提出 12000 应判定 OVERWRITE 不默认勾选）
        Map<String, Object> seedSurvey = new LinkedHashMap<>();
        seedSurvey.put("projectId", p1.getProjectId());
        seedSurvey.put("templateType", "SCHOOL");
        Map<String, Object> seedData = new LinkedHashMap<>();
        seedData.put("general", Collections.singletonMap("buildingAreaM2", 10000.0));
        seedSurvey.put("surveyData", seedData);
        mockMvc.perform(post("/api/loadsim/survey/save")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(seedSurvey)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 在 p2 上传一个附件，用于验证 p1 不能越权读取 p2 附件
        MockMultipartFile p2File = new MockMultipartFile(
                "file", "secret_p2.txt", "text/plain", "project 2 confidential".getBytes(StandardCharsets.UTF_8));
        MvcResult p2Upload = mockMvc.perform(multipart("/api/loadsim/survey/files/upload")
                        .file(p2File)
                        .param("projectId", String.valueOf(p2.getProjectId()))
                        .param("sectionCode", "OTHER")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        long p2FileId = objectMapper.readTree(p2Upload.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("fileId").asLong();

        // 2. 在 AI 未启用时，全局 AiExceptionHandler 应返回明确 AI_DISABLED 而非通用 500
        Map<String, Object> disableGw = new LinkedHashMap<>();
        disableGw.put("enabled", false);
        disableGw.put("baseUrl", mockBaseUrl);
        disableGw.put("apiKey", "mock-key-123");
        mockMvc.perform(put("/api/ai/manage/gateway/config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(disableGw)))
                .andExpect(status().isOk());

        mockMvc.perform(multipart("/api/loadsim/survey/ai/extract")
                        .param("projectId", String.valueOf(p1.getProjectId()))
                        .param("rawText", "北城实验中学 2024年电费485000元")
                        .param("saveUploadedFiles", "false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(503))
                .andExpect(jsonPath("$.errorCode").value("AI_DISABLED"));

        // 3. 启用网关、同步模型并启用 SURVEY_EXTRACT 场景
        Map<String, Object> enableGw = new LinkedHashMap<>();
        enableGw.put("enabled", true);
        enableGw.put("gatewayName", "Mock Gateway");
        enableGw.put("baseUrl", mockBaseUrl);
        enableGw.put("defaultTextModel", "survey-mock-vl");
        enableGw.put("defaultVisionModel", "survey-mock-vl");
        mockMvc.perform(put("/api/ai/manage/gateway/config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(enableGw)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/ai/manage/models/sync")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.addedCount").value(1));

        Map<String, Object> enableScene = new LinkedHashMap<>();
        enableScene.put("enabled", true);
        enableScene.put("modelId", "survey-mock-vl");
        mockMvc.perform(put("/api/ai/manage/scenes/SURVEY_EXTRACT")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(enableScene)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true));

        // 4. IDOR 防护：p1 引用 p2 的附件 ID 必须被拦截
        mockMvc.perform(multipart("/api/loadsim/survey/ai/extract")
                        .param("projectId", String.valueOf(p1.getProjectId()))
                        .param("attachmentIds", String.valueOf(p2FileId))
                        .param("rawText", "补充文本")
                        .param("saveUploadedFiles", "false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not(200)));

        // 5. 正常上传 DOCX + 粘贴文本执行 /extract
        ByteArrayOutputStream docxOut = new ByteArrayOutputStream();
        try (XWPFDocument doc = new XWPFDocument()) {
            XWPFParagraph p = doc.createParagraph();
            p.createRun().setText("北城实验中学调研资料，2024年电费485000元。");
            doc.write(docxOut);
        }
        MockMultipartFile docxFile = new MockMultipartFile(
                "files", "survey_note.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                docxOut.toByteArray());

        MvcResult extractRes = mockMvc.perform(multipart("/api/loadsim/survey/ai/extract")
                        .file(docxFile)
                        .param("projectId", String.valueOf(p1.getProjectId()))
                        .param("rawText", "供暖面积16000平米")
                        .param("saveUploadedFiles", "true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.modelId").value("survey-mock-vl"))
                .andExpect(jsonPath("$.data.savedAttachments.length()").value(1))
                .andExpect(jsonPath("$.data.proposals.length()").value(6))
                .andReturn();

        JsonNode extJson = objectMapper.readTree(extractRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        // 规则层应检出 供暖面积(16000) > 建筑面积(10000)，且 AI 层应包含补充矛盾
        boolean hasRuleConflict = false;
        boolean hasAiConflict = false;
        for (JsonNode c : extJson.path("conflicts")) {
            if ("RULE".equals(c.path("source").asText()) && c.path("title").asText().contains("供暖面积大于总建筑面积")) {
                hasRuleConflict = true;
            }
            if ("AI".equals(c.path("source").asText())) {
                hasAiConflict = true;
            }
        }
        Assertions.assertTrue(hasRuleConflict, "应包含规则层供暖面积矛盾告警");
        Assertions.assertTrue(hasAiConflict, "应包含 AI 层补充矛盾告警");
        Assertions.assertTrue(extJson.path("completenessPreview").path("projectedPct").asInt()
                >= extJson.path("completenessPreview").path("beforePct").asInt());

        // 6. 调用 /apply 仅采纳默认勾选项（电费已自动从 485000 元换算为 48.5 万元；已有 unitName 与 buildingAreaM2 均不被静默覆盖）
        List<Map<String, Object>> toApply = new java.util.ArrayList<>();
        for (JsonNode p : extJson.path("proposals")) {
            if ("electricity.annualFees.2024".equals(p.path("fieldKey").asText())) {
                Assertions.assertEquals(48.5, p.path("proposedValue").asDouble(), 1e-4);
            }
            if ("general.buildingAreaM2".equals(p.path("fieldKey").asText())
                    || "general.unitName".equals(p.path("fieldKey").asText())) {
                Assertions.assertEquals("OVERWRITE", p.path("action").asText());
                Assertions.assertFalse(p.path("defaultChecked").asBoolean());
            }
            if (p.path("defaultChecked").asBoolean()) {
                Map<String, Object> sp = new LinkedHashMap<>();
                sp.put("fieldKey", p.path("fieldKey").asText());
                sp.put("value", objectMapper.treeToValue(p.path("proposedValue"), Object.class));
                sp.put("listMergeMode", p.path("listMergeMode").asText("MERGE"));
                toApply.add(sp);
            }
        }

        Map<String, Object> applyReq = new LinkedHashMap<>();
        applyReq.put("projectId", p1.getProjectId());
        applyReq.put("templateType", "SCHOOL");
        applyReq.put("selectedProposals", toApply);
        mockMvc.perform(post("/api/loadsim/survey/ai/apply")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(applyReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.appliedCount").value(4))
                .andExpect(jsonPath("$.data.survey.surveyData.general.contactName").value("张主任"))
                .andExpect(jsonPath("$.data.survey.surveyData.general.unitName").value("AI收资测试中学A"))
                .andExpect(jsonPath("$.data.survey.surveyData.general.buildingAreaM2").value(10000.0))
                .andExpect(jsonPath("$.data.survey.surveyData.electricity.annualFees.2024").value(48.5));

        // 7. 调用 0-Token /validate 规则体检
        Map<String, Object> valReq = new LinkedHashMap<>();
        valReq.put("projectId", p1.getProjectId());
        valReq.put("includeAiReview", false);
        mockMvc.perform(post("/api/loadsim/survey/ai/validate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(valReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.conflicts").isArray())
                .andExpect(jsonPath("$.data.missingItems").isArray());

        // 8. 权限校验：viewer（无 loadsim:survey:edit 权限）调用 /extract 与 /apply 应被 403 拦截
        String viewerToken = createViewerToken();
        mockMvc.perform(multipart("/api/loadsim/survey/ai/extract")
                        .param("projectId", String.valueOf(p1.getProjectId()))
                        .param("rawText", "test")
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/loadsim/survey/ai/apply")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(applyReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    public void testExistingSurveyExtractUpgradePreservesFields() {
        // 模拟旧版存量 SURVEY_EXTRACT 记录
        jdbcTemplate.update(
                "UPDATE ai_scene SET implemented = 0, enabled = 1, model_id = ?, prompt_instruction = ?, "
                        + "override_params_json = ?, sort_order = 40 WHERE scene_code = 'SURVEY_EXTRACT'",
                "custom-vision",
                "运维自定义指令",
                "{\"temperature\":0.1}"
        );

        aiDataInitializer.initialize();

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT scene_code, scene_name, scene_mode, required_capability, implemented, enabled, "
                        + "model_id, prompt_instruction, override_params_json, sort_order "
                        + "FROM ai_scene WHERE scene_code = 'SURVEY_EXTRACT'"
        );
        Assertions.assertEquals("SURVEY_EXTRACT", row.get("scene_code"));
        Assertions.assertEquals("收资资料抽取预填与矛盾校验", row.get("scene_name"));
        Assertions.assertEquals("STRUCTURED_JSON", row.get("scene_mode"));
        Assertions.assertEquals("VISION", row.get("required_capability"));
        Assertions.assertEquals(1, ((Number) row.get("implemented")).intValue());
        Assertions.assertEquals(1, ((Number) row.get("enabled")).intValue());
        Assertions.assertEquals("custom-vision", row.get("model_id"));
        Assertions.assertEquals("运维自定义指令", row.get("prompt_instruction"));
        Assertions.assertEquals(40, ((Number) row.get("sort_order")).intValue());
        Assertions.assertTrue(String.valueOf(row.get("override_params_json")).contains("\"maxOutputTokens\":8192"));

        // 同时验证损坏空 scene_code 行自愈修复
        jdbcTemplate.update(
                "UPDATE ai_scene SET scene_code = '', scene_name = '', scene_mode = 'TEXT', required_capability = 'TEXT', "
                        + "prompt_instruction = '', sort_order = 100 WHERE scene_code = 'SURVEY_EXTRACT'"
        );
        aiDataInitializer.initialize();
        Map<String, Object> healed = jdbcTemplate.queryForMap(
                "SELECT scene_code, scene_name, scene_mode, required_capability, implemented, model_id, sort_order "
                        + "FROM ai_scene WHERE scene_code = 'SURVEY_EXTRACT'"
        );
        Assertions.assertEquals("SURVEY_EXTRACT", healed.get("scene_code"));
        Assertions.assertEquals("收资资料抽取预填与矛盾校验", healed.get("scene_name"));
        Assertions.assertEquals("STRUCTURED_JSON", healed.get("scene_mode"));
        Assertions.assertEquals("VISION", healed.get("required_capability"));
        Assertions.assertEquals(1, ((Number) healed.get("implemented")).intValue());
        Assertions.assertEquals("custom-vision", healed.get("model_id"));
        Assertions.assertEquals(40, ((Number) healed.get("sort_order")).intValue());
    }

    @Test
    public void testInvokeJsonRetriesOnReasoningExhaustion502() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        LoadProject p = createLeafProject("AI推理耗尽重试测试学校", "SCHOOL");

        Map<String, Object> enableGw = new LinkedHashMap<>();
        enableGw.put("enabled", true);
        enableGw.put("gatewayName", "Mock Gateway");
        enableGw.put("baseUrl", mockBaseUrl);
        enableGw.put("defaultTextModel", "survey-mock-vl");
        enableGw.put("defaultVisionModel", "survey-mock-vl");
        mockMvc.perform(put("/api/ai/manage/gateway/config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(enableGw)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/ai/manage/models/sync")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        Map<String, Object> enableScene = new LinkedHashMap<>();
        enableScene.put("enabled", true);
        enableScene.put("modelId", "survey-mock-vl");
        mockMvc.perform(put("/api/ai/manage/scenes/SURVEY_EXTRACT")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(enableScene)))
                .andExpect(status().isOk());

        lastRetryMaxTokens.set(0);
        lastRetryReasoningEffort = "";
        lastRetryEnableThinking = null;
        simulateReasoning502Once.set(true);

        mockMvc.perform(multipart("/api/loadsim/survey/ai/extract")
                        .param("projectId", String.valueOf(p.getProjectId()))
                        .param("rawText", "北城实验中学 2024年电费485000元 供暖面积16000平米")
                        .param("saveUploadedFiles", "false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.repaired").value(true))
                .andExpect(jsonPath("$.data.proposals.length()").value(6));

        Assertions.assertTrue(lastRetryMaxTokens.get() >= 16384, "重试时 max_tokens 应至少扩容到 16384，实际为 " + lastRetryMaxTokens.get());
        Assertions.assertTrue("none".equals(lastRetryReasoningEffort) || Boolean.FALSE.equals(lastRetryEnableThinking),
                "重试时应显式关闭深度思考，实际 reasoning_effort=" + lastRetryReasoningEffort + ", enable_thinking=" + lastRetryEnableThinking);
    }

    private LoadProject createLeafProject(String name, String sceneType) {
        LoadProject p = new LoadProject();
        p.setProjectName(name);
        p.setProjectCode("AI_TEST_" + System.nanoTime());
        p.setNodeType("PROJECT");
        p.setSceneType(sceneType);
        p.setParentId(0L);
        return projectService.createProject(p);
    }

    private String createViewerToken() {
        String uname = "survey_ai_viewer_" + (System.nanoTime() % 100000);
        try {
            userService.createUser(uname, "只读查看者", "Viewer@123456!", "viewer", "Survey AI integration test viewer");
        } catch (Exception ignored) {
        }
        return jwtTokenService.createToken(userService.loadLoginUserByUsername(uname));
    }

    private static void sendJson(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
