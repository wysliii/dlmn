package com.ruoyi.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiChatRequest;
import com.ruoyi.ai.api.AiChatResponse;
import com.ruoyi.ai.api.AiContentPart;
import com.ruoyi.ai.api.AiExecutionContext;
import com.ruoyi.ai.api.AiMessage;
import com.ruoyi.ai.client.AiGatewayClient;
import com.ruoyi.ai.client.AiJsonResponseCleaner;
import com.ruoyi.ai.client.AiThinkingParamMapper;
import com.ruoyi.ai.domain.AiCallLog;
import com.ruoyi.ai.domain.AiGatewayConfig;
import com.ruoyi.ai.domain.AiModel;
import com.ruoyi.ai.mapper.AiModelMapper;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 单模型 6 项专项能力探针服务（TEXT / REASONING / VISION / JSON_MODE / TOOL_CALL / EMBEDDING）：
 * 实测通过后记录 TTFT、总耗时与明细，并在模型未手工锁定能力（capabilityLocked=0）时自动更新能力标签。
 */
@Service
public class AiProbeService {

    /** 最小兜底合法 PNG（1x1 纯红像素，避免极简容器缺少 AWT 字体时视觉探针崩溃） */
    private static final String FALLBACK_RED_PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";

    private final AiModelService modelService;
    private final AiModelMapper modelMapper;
    private final AiConfigService configService;
    private final AiGatewayService gatewayService;
    private final AiGatewayClient gatewayClient;
    private final AiThinkingParamMapper paramMapper;
    private final AiJsonResponseCleaner jsonCleaner;
    private final AiCallLogService callLogService;
    private final ObjectMapper objectMapper;

    public AiProbeService(
            AiModelService modelService,
            AiModelMapper modelMapper,
            AiConfigService configService,
            AiGatewayService gatewayService,
            AiGatewayClient gatewayClient,
            AiThinkingParamMapper paramMapper,
            AiJsonResponseCleaner jsonCleaner,
            AiCallLogService callLogService,
            ObjectMapper objectMapper) {
        this.modelService = modelService;
        this.modelMapper = modelMapper;
        this.configService = configService;
        this.gatewayService = gatewayService;
        this.gatewayClient = gatewayClient;
        this.paramMapper = paramMapper;
        this.jsonCleaner = jsonCleaner;
        this.callLogService = callLogService;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> probeModel(Long modelDbId, List<String> requestedProbes, String customImageBase64, String operator) {
        AiModel model = modelService.findByIdOrThrow(modelDbId);
        List<String> probes = normalizeProbeList(requestedProbes, model);

        Map<String, Object> probeResults = new LinkedHashMap<>();
        int passed = 0;
        int failed = 0;
        Integer capturedTtft = null;
        Integer capturedLatency = null;
        Set<String> verifiedCaps = new LinkedHashSet<>();

        for (String p : probes) {
            Map<String, Object> item;
            if ("TEXT".equals(p)) {
                item = runTextStreamProbe(model);
                if (item.get("ttftMs") instanceof Number) {
                    capturedTtft = ((Number) item.get("ttftMs")).intValue();
                }
                if (item.get("latencyMs") instanceof Number) {
                    capturedLatency = ((Number) item.get("latencyMs")).intValue();
                }
            } else if ("REASONING".equals(p)) {
                item = runReasoningProbe(model);
            } else if ("VISION".equals(p)) {
                item = runVisionProbe(model, customImageBase64);
            } else if ("JSON_MODE".equals(p)) {
                item = runJsonProbe(model);
            } else if ("TOOL_CALL".equals(p)) {
                item = runToolCallProbe(model);
            } else if ("EMBEDDING".equals(p)) {
                item = runEmbeddingProbe(model);
                if (capturedLatency == null && item.get("latencyMs") instanceof Number) {
                    capturedLatency = ((Number) item.get("latencyMs")).intValue();
                }
            } else {
                continue;
            }
            probeResults.put(p, item);
            if (Boolean.TRUE.equals(item.get("ok"))) {
                passed++;
                verifiedCaps.add(p);
            } else {
                failed++;
            }
        }

        String overallStatus = failed == 0 && passed > 0 ? "SUCCESS" : (passed > 0 ? "PARTIAL" : "FAILED");
        String summaryMsg = "探针完成：通过 " + passed + " / " + (passed + failed) + " 项";

        // 更新模型最近测试结果；若未手工锁定能力，按实测结果动态更新标签
        model.setLastTestStatus(overallStatus);
        if (capturedTtft != null) model.setLastTestTtftMs(capturedTtft);
        if (capturedLatency != null) model.setLastTestLatencyMs(capturedLatency);
        model.setLastTestTime(new Date());
        model.setLastTestMessage(summaryMsg);
        try {
            model.setLastProbeJson(objectMapper.writeValueAsString(probeResults));
        } catch (Exception ignored) {}

        if (!Integer.valueOf(1).equals(model.getCapabilityLocked())) {
            Set<String> mergedCaps = new LinkedHashSet<>(modelService.parseCapabilities(model.getCapabilitiesJson()));
            for (Map.Entry<String, Object> e : probeResults.entrySet()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> detail = (Map<String, Object>) e.getValue();
                if (Boolean.TRUE.equals(detail.get("ok"))) {
                    mergedCaps.add(e.getKey());
                } else if ("VISION".equals(e.getKey()) || "EMBEDDING".equals(e.getKey())) {
                    // 明确测试失败的强类型能力移除误判标签
                    mergedCaps.remove(e.getKey());
                }
            }
            if (mergedCaps.isEmpty()) {
                mergedCaps.add("TEXT");
            }
            try {
                model.setCapabilitiesJson(objectMapper.writeValueAsString(new ArrayList<String>(mergedCaps)));
            } catch (Exception ignored) {}
        }

        model.setUpdateBy(operator != null ? operator : "");
        model.setUpdateTime(new Date());
        modelMapper.updateById(model);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("modelId", model.getModelId());
        out.put("overallStatus", overallStatus);
        out.put("passed", passed);
        out.put("failed", failed);
        out.put("ttftMs", capturedTtft);
        out.put("latencyMs", capturedLatency);
        out.put("summary", summaryMsg);
        out.put("probes", probeResults);
        out.put("updatedCapabilities", modelService.parseCapabilities(model.getCapabilitiesJson()));
        out.put("capabilityLocked", Integer.valueOf(1).equals(model.getCapabilityLocked()));
        return out;
    }

    private Map<String, Object> runTextStreamProbe(AiModel model) {
        Map<String, Object> r = new LinkedHashMap<>();
        long start = System.currentTimeMillis();
        try {
            AiConfigService.ResolvedGatewayCredentials creds = configService.resolveCredentials(null);
            AiGatewayConfig gw = configService.getActiveEntity();
            Map<String, String> headers = new LinkedHashMap<>(creds.getCustomHeaders());
            headers.putAll(modelService.resolveModelHeaders(model));

            AiChatRequest req = baseProbeReq(model.getModelId(), Collections.singletonList(AiMessage.user("请只回复两个字母：OK")));
            req.setMaxOutputTokens(64);
            req.setTemperature(0.0);
            req.setThinkingEnabled(Boolean.FALSE);

            AiThinkingParamMapper.ResolvedParams params = paramMapper.resolve(gw, model, null, req, model.getModelId());
            Map<String, Object> body = paramMapper.buildOpenAiRequestBody(params, req.getMessages(), true, null, null);

            final CountDownLatch latch = new CountDownLatch(1);
            final AtomicReference<AiGatewayClient.RawChatResult> resRef = new AtomicReference<>();
            final AtomicReference<Integer> ttftRef = new AtomicReference<>();
            final AtomicReference<Throwable> errRef = new AtomicReference<>();

            gatewayClient.streamChatCompletions(
                    creds.getBaseUrl(), creds.getApiKey(), headers, params.getEndpointPath(),
                    body, Math.min(creds.getTimeoutSeconds(), 45), creds.isSkipSslVerify(),
                    AiExecutionContext.Priority.INTERACTIVE,
                    new AiGatewayClient.StreamCallback() {
                        @Override public void onThinkingDelta(String delta) {}
                        @Override public void onContentDelta(String delta) {}
                        @Override public void onComplete(AiGatewayClient.RawChatResult summary, Integer ttftMs) {
                            resRef.set(summary);
                            ttftRef.set(ttftMs);
                            latch.countDown();
                        }
                        @Override public void onError(Throwable error) {
                            errRef.set(error);
                            latch.countDown();
                        }
                    }
            );

            boolean done = latch.await(Math.min(creds.getTimeoutSeconds(), 45) + 5L, TimeUnit.SECONDS);
            if (!done) {
                throw new RuntimeException("流式探针等待超时");
            }
            if (errRef.get() != null) {
                throw new RuntimeException(errRef.get().getMessage());
            }
            AiGatewayClient.RawChatResult res = resRef.get();
            String reply = res != null ? res.getContent().trim() : "";
            r.put("ok", !reply.isEmpty() || (res != null && !res.getReasoningContent().isEmpty()));
            r.put("ttftMs", ttftRef.get());
            r.put("latencyMs", res != null ? res.getLatencyMs() : (int) (System.currentTimeMillis() - start));
            r.put("usage", res != null ? res.getUsage() : null);
            r.put("preview", preview(reply));
            r.put("message", Boolean.TRUE.equals(r.get("ok")) ? "文本流式连通正常" : "响应为空");
            logProbeCall(model.getModelId(), "TEXT", Boolean.TRUE.equals(r.get("ok")), ttftRef.get(), (Integer) r.get("latencyMs"), res != null ? res.getUsage() : null, null);
        } catch (Exception ex) {
            int lat = (int) (System.currentTimeMillis() - start);
            r.put("ok", false);
            r.put("latencyMs", lat);
            r.put("message", ex.getMessage());
            logProbeCall(model.getModelId(), "TEXT", false, null, lat, null, ex.getMessage());
        }
        return r;
    }

    private Map<String, Object> runReasoningProbe(AiModel model) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            AiChatRequest req = baseProbeReq(model.getModelId(),
                    Collections.singletonList(AiMessage.user("计算 17 × 23 的结果，简短给出最终数字即可。")));
            req.setThinkingEnabled(Boolean.TRUE);
            req.setReasoningEffort("low");
            req.setMaxOutputTokens(512);
            AiChatResponse resp = gatewayService.invokeText(req);
            boolean hasThinking = (resp.getReasoningContent() != null && !resp.getReasoningContent().trim().isEmpty())
                    || (resp.getUsage() != null && resp.getUsage().getReasoningTokens() > 0);
            boolean rightAnswer = resp.getContent().contains("391");
            r.put("ok", hasThinking);
            r.put("latencyMs", resp.getLatencyMs());
            r.put("hasReasoningTrace", hasThinking);
            r.put("answerCorrect", rightAnswer);
            r.put("thinkingPreview", preview(resp.getReasoningContent()));
            r.put("preview", preview(resp.getContent()));
            r.put("message", hasThinking ? "检测到深度思考输出（或思考 Token）" : "模型正常回复但未返回思考过程/思考 Token");
        } catch (Exception ex) {
            r.put("ok", false);
            r.put("message", ex.getMessage());
        }
        return r;
    }

    private Map<String, Object> runVisionProbe(AiModel model, String customImageBase64) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            boolean usingBuiltin = (customImageBase64 == null || customImageBase64.trim().isEmpty());
            String imgDataUrl;
            String prompt;
            if (usingBuiltin) {
                BuiltInProbeImage built = createProbePng();
                imgDataUrl = "data:image/png;base64," + built.base64;
                prompt = built.hasText
                        ? "请直接读取图片中的四位数字，只回复数字即可。"
                        : "请说出这张纯色图片的主要颜色（只需回答红色/Red即可）。";
            } else {
                imgDataUrl = customImageBase64.trim();
                prompt = "请用一句话简述这张图片里的主要内容或文字。";
            }
            AiMessage msg = AiMessage.userWithParts(prompt, Collections.singletonList(AiContentPart.imageBase64("image/png", imgDataUrl)));
            AiChatRequest req = baseProbeReq(model.getModelId(), Collections.singletonList(msg));
            req.setMaxOutputTokens(256);
            req.setThinkingEnabled(Boolean.FALSE);
            AiChatResponse resp = gatewayService.invokeText(req);
            String reply = resp.getContent().trim();
            boolean ok = !reply.isEmpty();
            r.put("ok", ok);
            r.put("latencyMs", resp.getLatencyMs());
            r.put("preview", preview(reply));
            r.put("message", ok ? "视觉多模态识图通过" : "视觉响应为空");
        } catch (Exception ex) {
            r.put("ok", false);
            r.put("message", ex.getMessage());
        }
        return r;
    }

    private Map<String, Object> runJsonProbe(AiModel model) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            AiChatRequest req = baseProbeReq(model.getModelId(),
                    Collections.singletonList(AiMessage.user("仅返回一个合法 JSON 对象：{\"status\":\"ok\",\"value\":42}")));
            req.setJsonMode(Boolean.TRUE);
            req.setMaxOutputTokens(128);
            req.setTemperature(0.0);
            req.setThinkingEnabled(Boolean.FALSE);
            AiChatResponse resp = gatewayService.invokeText(req);
            String cleaned = jsonCleaner.extractCleanJson(resp.getContent());
            JsonNode node = jsonCleaner.parseAndValidate(cleaned, JsonNode.class, "{\"type\":\"object\",\"required\":[\"status\",\"value\"]}");
            boolean ok = "ok".equalsIgnoreCase(node.path("status").asText("")) && node.path("value").asInt(-1) == 42;
            r.put("ok", ok);
            r.put("latencyMs", resp.getLatencyMs());
            r.put("preview", preview(cleaned));
            r.put("message", ok ? "JSON 结构化输出校验通过" : "JSON 字段值与预期不符");
        } catch (Exception ex) {
            r.put("ok", false);
            r.put("message", ex.getMessage());
        }
        return r;
    }

    private Map<String, Object> runToolCallProbe(AiModel model) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Map<String, Object> paramsSchema = new LinkedHashMap<>();
            paramsSchema.put("type", "object");
            Map<String, Object> props = new LinkedHashMap<>();
            Map<String, Object> city = new LinkedHashMap<>();
            city.put("type", "string");
            props.put("city", city);
            paramsSchema.put("properties", props);
            paramsSchema.put("required", Collections.singletonList("city"));

            Map<String, Object> fn = new LinkedHashMap<>();
            fn.put("name", "query_tou_price");
            fn.put("description", "查询指定城市的分时电价");
            fn.put("parameters", paramsSchema);

            Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("type", "function");
            tool.put("function", fn);

            AiChatRequest req = baseProbeReq(model.getModelId(),
                    Collections.singletonList(AiMessage.user("请调用 query_tou_price 工具查询呼和浩特的分时电价。")));
            req.setTools(Collections.singletonList(tool));
            req.setToolChoice("auto");
            req.setMaxOutputTokens(256);
            req.setThinkingEnabled(Boolean.FALSE);

            AiChatResponse resp = gatewayService.invokeText(req);
            boolean ok = resp.getToolCalls() != null && !resp.getToolCalls().isEmpty();
            r.put("ok", ok);
            r.put("latencyMs", resp.getLatencyMs());
            r.put("toolCalls", resp.getToolCalls());
            r.put("preview", ok ? resp.getToolCalls().get(0).getName() + "(" + resp.getToolCalls().get(0).getArgumentsJson() + ")" : preview(resp.getContent()));
            r.put("message", ok ? "Function Calling 工具调用通过" : "模型未触发工具调用");
        } catch (Exception ex) {
            r.put("ok", false);
            r.put("message", ex.getMessage());
        }
        return r;
    }

    private Map<String, Object> runEmbeddingProbe(AiModel model) {
        Map<String, Object> r = new LinkedHashMap<>();
        long start = System.currentTimeMillis();
        try {
            AiConfigService.ResolvedGatewayCredentials creds = configService.resolveCredentials(null);
            Map<String, String> headers = new LinkedHashMap<>(creds.getCustomHeaders());
            headers.putAll(modelService.resolveModelHeaders(model));
            AiGatewayClient.EmbeddingResult res = gatewayClient.createEmbedding(
                    creds.getBaseUrl(), creds.getApiKey(), headers,
                    model.getModelId(), "综合能源 8760 负荷模拟向量探测",
                    Math.min(creds.getTimeoutSeconds(), 30), creds.isSkipSslVerify(),
                    AiExecutionContext.Priority.INTERACTIVE);
            boolean ok = res.getDimensions() > 0;
            r.put("ok", ok);
            r.put("dimensions", res.getDimensions());
            r.put("latencyMs", res.getLatencyMs());
            r.put("usage", res.getUsage());
            r.put("message", ok ? ("向量接口通过，维度=" + res.getDimensions()) : "未返回有效向量数组");
            logProbeCall(model.getModelId(), "EMBEDDING", ok, null, res.getLatencyMs(), res.getUsage(), null);
        } catch (Exception ex) {
            int lat = (int) (System.currentTimeMillis() - start);
            r.put("ok", false);
            r.put("latencyMs", lat);
            r.put("message", ex.getMessage());
            logProbeCall(model.getModelId(), "EMBEDDING", false, null, lat, null, ex.getMessage());
        }
        return r;
    }

    private AiChatRequest baseProbeReq(String modelId, List<AiMessage> messages) {
        AiChatRequest req = new AiChatRequest();
        req.setSceneCode("PROBE");
        req.setModelId(modelId);
        req.setMessages(messages);
        req.setPlaygroundMode(Boolean.TRUE);
        req.setStream(Boolean.FALSE);
        AiExecutionContext ctx = new AiExecutionContext();
        ctx.setCallType("PROBE");
        req.setContext(ctx);
        return req;
    }

    private void logProbeCall(String modelId, String probeType, boolean ok, Integer ttftMs, Integer latencyMs, com.ruoyi.ai.api.AiUsage usage, String errMsg) {
        AiCallLog logEntry = new AiCallLog();
        logEntry.setRequestId(AiExecutionContext.newId());
        logEntry.setTraceId(AiExecutionContext.newId());
        logEntry.setCallType("EMBEDDING".equals(probeType) ? "EMBEDDING" : "PROBE");
        logEntry.setSceneCode("PROBE");
        logEntry.setModelId(modelId);
        logEntry.setStatus(ok ? "SUCCESS" : "FAILED");
        logEntry.setStreamMode("TEXT".equals(probeType) ? 1 : 0);
        logEntry.setTtftMs(ttftMs);
        logEntry.setLatencyMs(latencyMs);
        if (usage != null) {
            logEntry.setPromptTokens(usage.getPromptTokens());
            logEntry.setCompletionTokens(usage.getCompletionTokens());
            logEntry.setReasoningTokens(usage.getReasoningTokens());
            logEntry.setTotalTokens(usage.getTotalTokens());
            logEntry.setUsageUnknown(usage.isUsageUnknown() ? 1 : 0);
        } else {
            logEntry.setUsageUnknown(1);
        }
        if (errMsg != null) {
            logEntry.setErrorCode("PROBE_FAILED");
            logEntry.setErrorMsg(errMsg.length() > 500 ? errMsg.substring(0, 500) : errMsg);
        }
        callLogService.saveQuietly(logEntry);
    }

    private List<String> normalizeProbeList(List<String> requested, AiModel model) {
        if (requested != null && !requested.isEmpty()) {
            Set<String> set = new LinkedHashSet<>();
            for (String p : requested) {
                if (p == null) continue;
                String u = p.trim().toUpperCase(Locale.ROOT);
                if ("ALL".equals(u)) {
                    if ("EMBEDDING".equalsIgnoreCase(model.getModelType())) {
                        set.add("EMBEDDING");
                    } else {
                        set.addAll(Arrays.asList("TEXT", "REASONING", "VISION", "JSON_MODE", "TOOL_CALL"));
                    }
                } else {
                    set.add(u);
                }
            }
            if (!set.isEmpty()) {
                return new ArrayList<String>(set);
            }
        }
        if ("EMBEDDING".equalsIgnoreCase(model.getModelType())) {
            return Collections.singletonList("EMBEDDING");
        }
        return Collections.singletonList("TEXT");
    }

    private static class BuiltInProbeImage {
        final String base64;
        final boolean hasText;
        BuiltInProbeImage(String base64, boolean hasText) {
            this.base64 = base64;
            this.hasText = hasText;
        }
    }

    private BuiltInProbeImage createProbePng() {
        try {
            BufferedImage img = new BufferedImage(120, 48, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 120, 48);
            g.setColor(Color.BLACK);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28));
            g.drawString("2026", 24, 34);
            g.dispose();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(img, "png", baos);
            return new BuiltInProbeImage(Base64.getEncoder().encodeToString(baos.toByteArray()), true);
        } catch (Throwable ignored) {
            return new BuiltInProbeImage(FALLBACK_RED_PNG_BASE64, false);
        }
    }

    private String preview(String s) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > 160 ? t.substring(0, 160) + "..." : t;
    }
}
