package com.ruoyi.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiChatRequest;
import com.ruoyi.ai.api.AiMessage;
import com.ruoyi.ai.api.AiStructuredResult;
import com.ruoyi.ai.service.AiGatewayService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.service.SysUserService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AI 智能中心端到端集成测试（H2 + 本地嵌入式 Mock Magpie HTTP/SSE 网关，不依赖外网）：
 * 覆盖自动建表与 9000 菜单、RBAC 隔离、密钥加密掩码、/models 同步与下线 MISSING、
 * 专项能力探针回写、两段式 Prompt 锁定与版本回滚、结构化 JSON 自动修复、主备降级、
 * SSE 流式异步派发无 403、调用日志统计/反馈与清理。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class AiModuleIntegrationTest {

    private static HttpServer mockMagpie;
    private static String mockBaseUrl;
    private static final AtomicBoolean hideSecondModel = new AtomicBoolean(false);
    private static final AtomicInteger structuredAttempt = new AtomicInteger(0);
    private static final AtomicBoolean failPrimaryOnce = new AtomicBoolean(false);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysUserService userService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AiGatewayService aiGatewayService;

    @BeforeAll
    public static void startMockMagpie() throws Exception {
        mockMagpie = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockMagpie.setExecutor(Executors.newCachedThreadPool());
        int port = mockMagpie.getAddress().getPort();
        mockBaseUrl = "http://127.0.0.1:" + port + "/v1";

        mockMagpie.createContext("/v1/models", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                String body = hideSecondModel.get()
                        ? "{\"object\":\"list\",\"data\":[{\"id\":\"gpt-4o\",\"owned_by\":\"openai\"}]}"
                        : "{\"object\":\"list\",\"data\":[{\"id\":\"gpt-4o\",\"owned_by\":\"openai\"},{\"id\":\"deepseek-r1\",\"owned_by\":\"deepseek\"},{\"id\":\"text-embedding-3-small\",\"owned_by\":\"openai\"}]}";
                sendJson(ex, 200, body);
            }
        });

        mockMagpie.createContext("/v1/embeddings", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                String body = "{\"data\":[{\"embedding\":[0.1,0.2,0.3,0.4]}],\"usage\":{\"prompt_tokens\":6,\"total_tokens\":6}}";
                sendJson(ex, 200, body);
            }
        });

        mockMagpie.createContext("/v1/chat/completions", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                byte[] reqBytes = readAll(ex.getRequestBody());
                String reqStr = new String(reqBytes, StandardCharsets.UTF_8);
                ObjectMapper om = new ObjectMapper();
                JsonNode root = om.readTree(reqStr);
                String model = root.path("model").asText("");
                boolean stream = root.path("stream").asBoolean(false);

                if (failPrimaryOnce.get() && "gpt-4o".equals(model)) {
                    failPrimaryOnce.set(false);
                    sendJson(ex, 502, "{\"error\":{\"message\":\"simulated upstream failure\"}}");
                    return;
                }

                if (stream) {
                    ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=UTF-8");
                    ex.sendResponseHeaders(200, 0);
                    OutputStream os = ex.getResponseBody();
                    String[] events = {
                            "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"分析中...\"}}]}\n\n",
                            "data: {\"choices\":[{\"delta\":{\"content\":\"你好，这是流式测试回复。\"}}]}\n\n",
                            "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":18,\"total_tokens\":30}}\n\n",
                            "data: [DONE]\n\n"
                    };
                    for (String ev : events) {
                        os.write(ev.getBytes(StandardCharsets.UTF_8));
                        os.flush();
                    }
                    os.close();
                    return;
                }

                // 模拟 JSON 探针、工具调用探针与自修复重试
                if (root.has("tools")) {
                    String toolResp = "{\"choices\":[{\"finish_reason\":\"tool_calls\",\"message\":{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":[{\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"query_tou_price\",\"arguments\":\"{\\\"city\\\":\\\"呼和浩特\\\"}\"}}]}}],\"usage\":{\"prompt_tokens\":20,\"completion_tokens\":15,\"total_tokens\":35}}";
                    sendJson(ex, 200, toolResp);
                    return;
                }
                if (reqStr.contains("AUTO_REPAIR_TRIGGER")) {
                    int attempt = structuredAttempt.incrementAndGet();
                    if (attempt == 1) {
                        sendJson(ex, 200, "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":\"not valid json at all\"}}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5,\"total_tokens\":15}}");
                        return;
                    }
                    sendJson(ex, 200, "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"records\\\":[{\\\"year\\\":2025,\\\"month\\\":1,\\\"totalKwh\\\":8888}]}\"}}],\"usage\":{\"prompt_tokens\":25,\"completion_tokens\":15,\"total_tokens\":40}}");
                    return;
                }
                if (reqStr.contains("\"status\":\"ok\"") || reqStr.contains("status")) {
                    sendJson(ex, 200, "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"status\\\":\\\"ok\\\",\\\"value\\\":42}\"}}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":10,\"total_tokens\":20}}");
                    return;
                }

                String resp = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"reasoning_content\":\"深度推理完成\",\"content\":\"391 (model=" + model + ")\"}}],\"usage\":{\"prompt_tokens\":14,\"completion_tokens\":16,\"total_tokens\":30,\"completion_tokens_details\":{\"reasoning_tokens\":8}}}";
                sendJson(ex, 200, resp);
            }
        });

        mockMagpie.start();
    }

    @AfterAll
    public static void stopMockMagpie() {
        if (mockMagpie != null) {
            mockMagpie.stop(0);
        }
    }

    @Test
    public void testFullAiCenterLifecycleAndSseAndFallback() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        String viewerToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("viewer"));

        // 1. 校验 9000 一级菜单树与 4 个 P0 默认场景自动初始化
        Integer menuCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_menu WHERE menu_id IN (9000,9001,90011,9002,90021,9003,9004,90041) AND del_flag='0'",
                Integer.class);
        Assertions.assertEquals(8, menuCnt);

        Integer sceneCnt = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_scene WHERE del_flag='0'", Integer.class);
        Assertions.assertEquals(4, sceneCnt);

        // 2. RBAC 越权校验：viewer 无权查看或修改网关配置，但可查只读 runtime-config（且不含密钥）
        mockMvc.perform(get("/api/ai/manage/gateway/config").header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/api/ai/runtime-config").header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.apiKey").doesNotExist());

        // 3. 保存网关配置（含密钥加密落库 + 连通测试 + 绝不回传明文 Key）
        Map<String, Object> gwBody = new LinkedHashMap<>();
        gwBody.put("enabled", true);
        gwBody.put("gatewayName", "My Magpie");
        gwBody.put("baseUrl", mockBaseUrl);
        gwBody.put("apiKey", "sk-magpie-live-999999");
        gwBody.put("timeoutSeconds", 30);
        gwBody.put("maxConcurrency", 6);
        gwBody.put("batchMaxConcurrency", 2);
        gwBody.put("debugLogSnapshot", true);

        MvcResult saveRes = mockMvc.perform(put("/api/ai/manage/gateway/config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(gwBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.hasApiKey").value(true))
                .andExpect(jsonPath("$.data.apiKey").doesNotExist())
                .andReturn();
        Assertions.assertFalse(saveRes.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("sk-magpie-live-999999"));

        mockMvc.perform(post("/api/ai/manage/gateway/test")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ok").value(true))
                .andExpect(jsonPath("$.data.modelCount").value(3));

        // 4. 自动拉取同步模型，并验证网关下线后标记 MISSING 而非删除
        hideSecondModel.set(false);
        MvcResult sync1 = mockMvc.perform(post("/api/ai/manage/models/sync")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.addedCount").value(3))
                .andReturn();

        JsonNode syncModels = objectMapper.readTree(sync1.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("models");
        Long gpt4oId = null;
        for (JsonNode m : syncModels) {
            if ("gpt-4o".equals(m.path("modelId").asText())) {
                gpt4oId = m.path("id").asLong();
            }
        }
        Assertions.assertNotNull(gpt4oId);

        // 5. 专项能力探针测试（TEXT + JSON_MODE + TOOL_CALL + REASONING）
        Map<String, Object> probeBody = Collections.<String, Object>singletonMap(
                "probes", Arrays.asList("TEXT", "REASONING", "JSON_MODE", "TOOL_CALL"));
        mockMvc.perform(post("/api/ai/manage/models/" + gpt4oId + "/probe")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(probeBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.overallStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.data.passed").value(4));

        // 6. 两段式 Prompt 修改 + 锁定段不可被改写 + 历史版本回滚
        Map<String, Object> sceneUpdate = new LinkedHashMap<>();
        sceneUpdate.put("enabled", true);
        sceneUpdate.put("modelId", "gpt-4o");
        sceneUpdate.put("fallbackModelId", "deepseek-r1");
        sceneUpdate.put("promptInstruction", "自定义账单识别业务指令 v2");
        sceneUpdate.put("outputSchemaPrompt", "试图篡改锁定格式段");

        MvcResult scUpRes = mockMvc.perform(put("/api/ai/manage/scenes/BILL_RECOGNIZE")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sceneUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.promptVersion").value(2))
                .andExpect(jsonPath("$.data.promptInstruction").value("自定义账单识别业务指令 v2"))
                .andReturn();
        // 确认系统锁定格式段未被篡改
        Assertions.assertFalse(scUpRes.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("试图篡改锁定格式段"));

        // 回滚到 v1
        mockMvc.perform(post("/api/ai/manage/scenes/BILL_RECOGNIZE/rollback")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.promptVersion").value(3));

        // 7. 业务门面 invokeJson 自修复重试 + 主备模型降级验证
        structuredAttempt.set(0);
        AiChatRequest jsonReq = new AiChatRequest();
        jsonReq.setSceneCode("BILL_RECOGNIZE");
        jsonReq.setMessages(Collections.singletonList(AiMessage.user("AUTO_REPAIR_TRIGGER")));
        AiStructuredResult<JsonNode> structured = aiGatewayService.invokeJson(jsonReq, JsonNode.class);
        Assertions.assertTrue(structured.isRepaired());
        Assertions.assertEquals(8888, structured.getData().path("records").path(0).path("totalKwh").asInt());

        failPrimaryOnce.set(true);
        AiChatRequest fbReq = new AiChatRequest();
        fbReq.setSceneCode("BILL_RECOGNIZE");
        fbReq.setMessages(Collections.singletonList(AiMessage.user("主备切换测试")));
        com.ruoyi.ai.api.AiChatResponse fbResp = aiGatewayService.invokeText(fbReq);
        Assertions.assertTrue(fbResp.isFallbackUsed());
        Assertions.assertEquals("deepseek-r1", fbResp.getModelId());

        // 8. 验证 SSE 流式接口（Spring Security 异步派发无 403，完整推送 meta/thinking/content/usage/done）
        Map<String, Object> streamMsg = new LinkedHashMap<>();
        streamMsg.put("role", "user");
        streamMsg.put("content", "测试流式");
        Map<String, Object> streamReq = new LinkedHashMap<>();
        streamReq.put("modelId", "gpt-4o");
        streamReq.put("messages", Collections.singletonList(streamMsg));

        MvcResult asyncStart = mockMvc.perform(post("/api/ai/playground/chat/stream")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(streamReq)))
                .andExpect(request().asyncStarted())
                .andReturn();

        MvcResult asyncDone = mockMvc.perform(asyncDispatch(asyncStart))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andReturn();
        String sseBody = asyncDone.getResponse().getContentAsString(StandardCharsets.UTF_8);
        Assertions.assertTrue(sseBody.contains("event:meta"));
        Assertions.assertTrue(sseBody.contains("event:thinking"));
        Assertions.assertTrue(sseBody.contains("event:content"));
        Assertions.assertTrue(sseBody.contains("event:done"));
        Assertions.assertTrue(sseBody.contains("你好，这是流式测试回复"));

        // 9. 验证网关下线模型标记 MISSING、一键清理 MISSING、重拉不冲突、覆盖拉取与批量删除（含默认槽位自动置空）
        hideSecondModel.set(true);
        mockMvc.perform(post("/api/ai/manage/models/sync")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.markedMissingCount").value(2));

        // 9.1 一键清理已下线模型
        mockMvc.perform(delete("/api/ai/manage/models/cleanup?scope=MISSING")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedCount").value(2))
                .andExpect(jsonPath("$.data.models.length()").value(1));

        // 9.2 重新拉取已被逻辑删除的同名模型，验证 del_token 防唯一索引冲突
        hideSecondModel.set(false);
        MvcResult resync = mockMvc.perform(post("/api/ai/manage/models/sync")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.addedCount").value(2))
                .andReturn();

        // 9.3 覆盖拉取模式（replaceMissing=true）：直接删除不在新网关中的旧模型
        hideSecondModel.set(true);
        mockMvc.perform(post("/api/ai/manage/models/sync")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"replaceMissing\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedCount").value(2))
                .andExpect(jsonPath("$.data.models.length()").value(1));

        // 9.4 批量删除模型并校验默认模型槽位自动置空
        gwBody.put("defaultTextModel", "gpt-4o");
        mockMvc.perform(put("/api/ai/manage/gateway/config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(gwBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultTextModel").value("gpt-4o"));

        Map<String, Object> batchDelBody = Collections.<String, Object>singletonMap("ids", Collections.singletonList(gpt4oId));
        mockMvc.perform(post("/api/ai/manage/models/batch-delete")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(batchDelBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedCount").value(1));

        mockMvc.perform(get("/api/ai/manage/gateway/config")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultTextModel").value(""));

        Assertions.assertNotNull(resync);

        // 10. 日志统计、反馈与清理
        mockMvc.perform(get("/api/ai/logs/stats?days=7")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.totalCalls").isNumber());

        mockMvc.perform(post("/api/ai/feedback")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"logId\":" + fbResp.getLogId() + ",\"score\":2,\"note\":\"已采纳写入\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.feedbackScore").value(2));

        mockMvc.perform(delete("/api/ai/logs?retentionDays=0")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }

    private static void sendJson(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static byte[] readAll(java.io.InputStream is) throws IOException {
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) >= 0) {
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }
}
