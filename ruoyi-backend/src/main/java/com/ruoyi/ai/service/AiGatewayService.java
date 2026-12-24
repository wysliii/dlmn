package com.ruoyi.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiChatRequest;
import com.ruoyi.ai.api.AiChatResponse;
import com.ruoyi.ai.api.AiContentPart;
import com.ruoyi.ai.api.AiException;
import com.ruoyi.ai.api.AiExecutionContext;
import com.ruoyi.ai.api.AiMessage;
import com.ruoyi.ai.api.AiStreamEvent;
import com.ruoyi.ai.api.AiStructuredResult;
import com.ruoyi.ai.client.AiGatewayClient;
import com.ruoyi.ai.client.AiJsonResponseCleaner;
import com.ruoyi.ai.client.AiThinkingParamMapper;
import com.ruoyi.ai.config.AiProperties;
import com.ruoyi.ai.domain.AiCallLog;
import com.ruoyi.ai.domain.AiGatewayConfig;
import com.ruoyi.ai.domain.AiModel;
import com.ruoyi.ai.domain.AiScene;
import com.ruoyi.ai.security.AiDesensitizer;
import com.ruoyi.ai.security.AiRateLimiter;
import com.ruoyi.security.LoginUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AI 统一业务调用门面（未来全站业务功能与业务智能助手的唯一调用入口）：
 * - invokeText: 同步对话/摘要/解读（含场景级备用模型自动降级）
 * - invokeJson: 强类型结构化抽取（内置 JSON 清洗、Schema 校验与失败 1 次自修复重试）
 * - streamToEmitter: 版本化 SSE 流式输出（支持浏览器断开即取消上游生成，避免 Token 浪费）
 * - getRuntimeConfig: 前端全局 aiStore 运行时能力查询（零密钥下发）
 */
@Service
public class AiGatewayService {

    private static final Logger log = LoggerFactory.getLogger(AiGatewayService.class);

    private final AiConfigService configService;
    private final AiModelService modelService;
    private final AiSceneService sceneService;
    private final AiCallLogService callLogService;
    private final AiGatewayClient gatewayClient;
    private final AiThinkingParamMapper paramMapper;
    private final AiJsonResponseCleaner jsonCleaner;
    private final AiDesensitizer desensitizer;
    private final AiRateLimiter rateLimiter;
    private final AiProperties aiProperties;
    private final ObjectMapper objectMapper;
    private final ExecutorService aiStreamExecutor;

    public AiGatewayService(
            AiConfigService configService,
            AiModelService modelService,
            AiSceneService sceneService,
            AiCallLogService callLogService,
            AiGatewayClient gatewayClient,
            AiThinkingParamMapper paramMapper,
            AiJsonResponseCleaner jsonCleaner,
            AiDesensitizer desensitizer,
            AiRateLimiter rateLimiter,
            AiProperties aiProperties,
            ObjectMapper objectMapper,
            @Qualifier("aiStreamExecutor") ExecutorService aiStreamExecutor) {
        this.configService = configService;
        this.modelService = modelService;
        this.sceneService = sceneService;
        this.callLogService = callLogService;
        this.gatewayClient = gatewayClient;
        this.paramMapper = paramMapper;
        this.jsonCleaner = jsonCleaner;
        this.desensitizer = desensitizer;
        this.rateLimiter = rateLimiter;
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;
        this.aiStreamExecutor = aiStreamExecutor;
    }

    /**
     * 前端运行时能力查询（供全局 aiStore 判断是否展示各业务页 AI 按钮，绝不下发密钥/URL/Prompt）。
     */
    public Map<String, Object> getRuntimeConfig() {
        AiGatewayConfig gw = configService.getActiveEntity();
        boolean configured = gw != null && gw.getBaseUrl() != null && !gw.getBaseUrl().trim().isEmpty();
        boolean enabled = configured && Integer.valueOf(1).equals(gw.getEnabled());

        Map<String, Object> sceneMap = new LinkedHashMap<>();
        List<Map<String, Object>> sceneViews = sceneService.listSceneViews();
        for (Map<String, Object> sv : sceneViews) {
            String code = String.valueOf(sv.get("sceneCode"));
            boolean sceneOn = Boolean.TRUE.equals(sv.get("enabled"));
            String health = String.valueOf(sv.get("modelHealth"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sceneCode", code);
            item.put("sceneName", sv.get("sceneName"));
            item.put("sceneGroup", sv.get("sceneGroup"));
            item.put("implemented", sv.get("implemented"));
            item.put("enabled", enabled && sceneOn);
            item.put("ready", enabled && sceneOn && "OK".equals(health));
            sceneMap.put(code, item);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", enabled);
        out.put("configured", configured);
        out.put("scenes", sceneMap);
        return out;
    }

    /**
     * 同步调用（支持场景级主备模型自动切换）。
     */
    public AiChatResponse invokeText(AiChatRequest request) {
        PreparedCall call = prepareCall(request, false);
        try {
            return executeSyncCall(call, false);
        } catch (AiException primaryEx) {
            String fallbackModelId = call.scene != null ? trim(call.scene.getFallbackModelId()) : "";
            boolean canFallback = !fallbackModelId.isEmpty()
                    && !fallbackModelId.equals(call.params.getModelId())
                    && (primaryEx.getStatusCode() >= 500 || primaryEx.getStatusCode() == 429);
            if (!canFallback) {
                throw primaryEx;
            }
            AiModel fbModel = modelService.findByModelId(fallbackModelId);
            if (fbModel != null && !Integer.valueOf(1).equals(fbModel.getEnabled())) {
                throw primaryEx;
            }
            log.warn("场景 [{}] 主模型 [{}] 调用异常，自动切换备用模型 [{}]: {}",
                    call.sceneCode, call.params.getModelId(), fallbackModelId, primaryEx.getMessage());

            PreparedCall fbCall = rebuildForFallback(call, fbModel, fallbackModelId);
            return executeSyncCall(fbCall, true);
        }
    }

    /**
     * 强类型结构化 JSON 调用（内置剥离 <think>/围栏 + Schema 校验 + 推理耗尽/截断/格式异常 1 次自修复重试）。
     */
    public <T> AiStructuredResult<T> invokeJson(AiChatRequest request, Class<T> targetType) {
        if (request == null) {
            throw AiException.badRequest("请求参数不能为空");
        }
        request.setJsonMode(Boolean.TRUE);
        request.setStream(Boolean.FALSE);
        AiExecutionContext ctx = ensureContext(request);
        ctx.setCallType("STRUCTURED");

        AiScene scene = !trim(request.getSceneCode()).isEmpty() ? sceneService.findByCode(request.getSceneCode()) : null;
        String schemaJson = !trim(request.getResponseSchemaJson()).isEmpty()
                ? request.getResponseSchemaJson()
                : (scene != null ? trim(scene.getOutputSchemaJson()) : "");
        int baseMaxTokens = resolveEffectiveMaxOutputTokens(request, scene);

        AiChatResponse firstResp;
        try {
            firstResp = invokeText(request);
        } catch (AiException primaryEx) {
            if (!isReasoningExhaustionError(primaryEx)) {
                throw primaryEx;
            }
            log.warn("场景 [{}] 触发推理耗尽/长度截断，自动关闭深度思考并扩容 maxOutputTokens 后重试: {}",
                    request.getSceneCode(), primaryEx.getMessage());
            AiChatRequest compactRetryReq = buildCompactJsonRetryRequest(
                    request, ctx, schemaJson, null, baseMaxTokens, request.getModelId());
            AiChatResponse retryResp = invokeText(compactRetryReq);
            String cleanedRetry = jsonCleaner.extractCleanJson(retryResp.getContent());
            T parsedRetry = jsonCleaner.parseAndValidate(cleanedRetry, targetType, schemaJson);
            return buildStructuredResult(parsedRetry, cleanedRetry, retryResp, true);
        }

        try {
            String cleaned = jsonCleaner.extractCleanJson(firstResp.getContent());
            T parsed = jsonCleaner.parseAndValidate(cleaned, targetType, schemaJson);
            return buildStructuredResult(parsed, cleaned, firstResp, false);
        } catch (AiException firstParseErr) {
            boolean isTruncatedOrEmpty = "length".equalsIgnoreCase(trim(firstResp.getFinishReason()))
                    || trim(firstResp.getContent()).isEmpty();
            AiChatRequest repairReq;
            if (isTruncatedOrEmpty) {
                log.warn("场景 [{}] 首轮输出被截断或为空 (finishReason={})，改为扩容 maxOutputTokens + 禁用思考重跑",
                        request.getSceneCode(), firstResp.getFinishReason());
                repairReq = buildCompactJsonRetryRequest(
                        request, ctx, schemaJson, firstResp.getRequestId(), baseMaxTokens, firstResp.getModelId());
            } else {
                // 非截断语法错误：回传截断保护后的历史响应并请求纠错（串联同一 traceId 与 parentCallId）
                repairReq = new AiChatRequest();
                repairReq.setSceneCode(request.getSceneCode());
                repairReq.setModelId(firstResp.getModelId());
                repairReq.setSystemPromptOverride(request.getSystemPromptOverride());
                repairReq.setPlaygroundMode(request.getPlaygroundMode());
                repairReq.setJsonMode(Boolean.TRUE);
                repairReq.setStream(Boolean.FALSE);
                repairReq.setThinkingEnabled(Boolean.FALSE);
                repairReq.setReasoningEffort("none");
                repairReq.setTemperature(0.0);
                repairReq.setMaxOutputTokens(request.getMaxOutputTokens());
                repairReq.setResponseSchemaJson(schemaJson);

                List<AiMessage> repairMsgs = new ArrayList<>();
                if (request.getMessages() != null) {
                    repairMsgs.addAll(request.getMessages());
                }
                String prevContent = firstResp.getContent() != null ? firstResp.getContent() : "";
                if (prevContent.length() > 4000) {
                    prevContent = prevContent.substring(0, 4000) + "...[TRUNCATED]";
                }
                repairMsgs.add(AiMessage.assistant(prevContent));
                repairMsgs.add(AiMessage.user(
                        "你上一次输出的 JSON 未通过严格解析校验（原因：" + firstParseErr.getMessage()
                                + "）。请仅输出修正后的合法 JSON 对象，不要包含任何解释文字或 Markdown 代码块。"));
                repairReq.setMessages(repairMsgs);

                AiExecutionContext repairCtx = cloneContext(ctx);
                repairCtx.setParentCallId(firstResp.getRequestId());
                repairCtx.setCallType("STRUCTURED");
                repairReq.setContext(repairCtx);
            }

            AiChatResponse secondResp = invokeText(repairReq);
            String cleaned2 = jsonCleaner.extractCleanJson(secondResp.getContent());
            T parsed2 = jsonCleaner.parseAndValidate(cleaned2, targetType, schemaJson);
            return buildStructuredResult(parsed2, cleaned2, secondResp, true);
        }
    }

    private int resolveEffectiveMaxOutputTokens(AiChatRequest request, AiScene scene) {
        if (request != null && request.getMaxOutputTokens() != null && request.getMaxOutputTokens() > 0) {
            return request.getMaxOutputTokens();
        }
        if (scene != null && !trim(scene.getOverrideParamsJson()).isEmpty()) {
            Map<String, Object> ov = paramMapper.parseJsonMap(scene.getOverrideParamsJson());
            Object raw = ov.get("maxOutputTokens");
            if (raw instanceof Number) {
                int v = ((Number) raw).intValue();
                if (v > 0) return v;
            }
        }
        return 8192;
    }

    private boolean isReasoningExhaustionError(AiException ex) {
        if (ex == null || ex.getMessage() == null) {
            return false;
        }
        String m = ex.getMessage().toLowerCase(java.util.Locale.ROOT);
        return m.contains("spent on reasoning")
                || m.contains("cut at its length")
                || m.contains("empty reply");
    }

    private AiChatRequest buildCompactJsonRetryRequest(
            AiChatRequest original,
            AiExecutionContext ctx,
            String schemaJson,
            String parentRequestId,
            int baseMaxTokens,
            String overrideModelId) {
        AiChatRequest retry = new AiChatRequest();
        retry.setSceneCode(original.getSceneCode());
        retry.setModelId(overrideModelId);
        retry.setSystemPromptOverride(original.getSystemPromptOverride());
        retry.setPlaygroundMode(original.getPlaygroundMode());
        retry.setJsonMode(Boolean.TRUE);
        retry.setStream(Boolean.FALSE);
        retry.setThinkingEnabled(Boolean.FALSE);
        retry.setReasoningEffort("none");
        retry.setTemperature(0.0);
        retry.setMaxOutputTokens(Math.min(32768, Math.max(16384, baseMaxTokens * 2)));
        retry.setResponseSchemaJson(schemaJson);

        List<AiMessage> msgs = new ArrayList<>();
        if (original.getMessages() != null) {
            msgs.addAll(original.getMessages());
        }
        msgs.add(AiMessage.user("请跳过冗长思考，不要复述原文，精简 evidence（每项不超过25字），直接输出精简合法且完整的 JSON 对象。"));
        retry.setMessages(msgs);

        AiExecutionContext retryCtx = cloneContext(ctx);
        if (parentRequestId != null && !parentRequestId.isEmpty()) {
            retryCtx.setParentCallId(parentRequestId);
        }
        retryCtx.setCallType("STRUCTURED");
        retry.setContext(retryCtx);
        return retry;
    }

    /**
     * 版本化 SSE 流式输出（支持浏览器断开/超时时立即取消上游 WebClient 订阅）。
     */
    public SseEmitter streamToEmitter(AiChatRequest request) {
        final PreparedCall call = prepareCall(request, true);
        long emitterTimeoutMs = Math.max(30_000L, (call.credentials.getTimeoutSeconds() + 30L) * 1000L);
        final SseEmitter emitter = new SseEmitter(emitterTimeoutMs);

        final AtomicLong seq = new AtomicLong(0);
        final AtomicBoolean finished = new AtomicBoolean(false);
        final AtomicBoolean clientCancelled = new AtomicBoolean(false);
        final AtomicReference<Disposable> upstreamRef = new AtomicReference<>(null);
        final long startMs = System.currentTimeMillis();

        final Runnable cancelUpstream = new Runnable() {
            @Override
            public void run() {
                if (finished.compareAndSet(false, true)) {
                    clientCancelled.set(true);
                    Disposable d = upstreamRef.get();
                    if (d != null && !d.isDisposed()) {
                        d.dispose();
                    }
                    AiCallLog cancelLog = buildBaseLog(call, "CANCELLED");
                    cancelLog.setLatencyMs((int) (System.currentTimeMillis() - startMs));
                    cancelLog.setErrorCode("CLIENT_DISCONNECTED");
                    cancelLog.setErrorMsg("客户端提前中断或超时，已取消上游生成");
                    callLogService.saveQuietly(cancelLog);
                }
            }
        };

        emitter.onCompletion(cancelUpstream);
        emitter.onTimeout(() -> {
            cancelUpstream.run();
            try { emitter.complete(); } catch (Exception ignored) {}
        });
        emitter.onError(err -> cancelUpstream.run());

        // 使用 DelegatingSecurityContext 包装的线程池执行，确保线程内鉴权上下文完整
        aiStreamExecutor.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> metaPayload = new LinkedHashMap<>();
                    metaPayload.put("requestId", call.requestId);
                    metaPayload.put("traceId", call.context.getTraceId());
                    metaPayload.put("modelId", call.params.getModelId());
                    metaPayload.put("sceneCode", call.sceneCode);
                    if (Boolean.TRUE.equals(call.request.getIncludeRawRequestPreview())) {
                        metaPayload.put("rawRequestPreview", call.sanitizedRequestPreview);
                    }
                    sendEventQuietly(emitter, AiStreamEvent.of(AiStreamEvent.TYPE_META, seq.incrementAndGet(), metaPayload));

                    Disposable disp = gatewayClient.streamChatCompletions(
                            call.credentials.getBaseUrl(),
                            call.credentials.getApiKey(),
                            call.mergedHeaders,
                            call.params.getEndpointPath(),
                            call.requestBody,
                            call.credentials.getTimeoutSeconds(),
                            call.credentials.isSkipSslVerify(),
                            call.context.getPriority(),
                            new AiGatewayClient.StreamCallback() {
                                @Override
                                public void onThinkingDelta(String delta) {
                                    if (!finished.get()) {
                                        sendEventQuietly(emitter, AiStreamEvent.delta(AiStreamEvent.TYPE_THINKING, seq.incrementAndGet(), delta));
                                    }
                                }

                                @Override
                                public void onContentDelta(String delta) {
                                    if (!finished.get()) {
                                        sendEventQuietly(emitter, AiStreamEvent.delta(AiStreamEvent.TYPE_CONTENT, seq.incrementAndGet(), delta));
                                    }
                                }

                                @Override
                                public void onComplete(AiGatewayClient.RawChatResult summary, Integer ttftMs) {
                                    if (!finished.compareAndSet(false, true)) {
                                        return;
                                    }
                                    AiCallLog logEntry = buildBaseLog(call, "SUCCESS");
                                    logEntry.setTtftMs(ttftMs);
                                    logEntry.setLatencyMs(summary.getLatencyMs());
                                    applyUsageToLog(logEntry, summary.getUsage());
                                    logEntry.setToolCallsCount(summary.getToolCalls() != null ? summary.getToolCalls().size() : 0);
                                    if (call.debugSnapshot) {
                                        logEntry.setRequestSnapshot(truncateSnapshot(call.sanitizedRequestPreview));
                                        logEntry.setResponseSnapshot(truncateText(summary.getContent()));
                                    }
                                    Long logId = callLogService.saveQuietly(logEntry);

                                    if (summary.getUsage().isUsageUnknown()) {
                                        sendEventQuietly(emitter, AiStreamEvent.warning(seq.incrementAndGet(), "USAGE_UNKNOWN", "上游网关未在流式末尾返回 Token 用量统计"));
                                    }
                                    sendEventQuietly(emitter, AiStreamEvent.of(AiStreamEvent.TYPE_USAGE, seq.incrementAndGet(), summary.getUsage()));

                                    Map<String, Object> donePayload = new LinkedHashMap<>();
                                    donePayload.put("requestId", call.requestId);
                                    donePayload.put("traceId", call.context.getTraceId());
                                    donePayload.put("logId", logId);
                                    donePayload.put("modelId", call.params.getModelId());
                                    donePayload.put("finishReason", summary.getFinishReason());
                                    donePayload.put("ttftMs", ttftMs);
                                    donePayload.put("latencyMs", summary.getLatencyMs());
                                    donePayload.put("toolCalls", summary.getToolCalls());
                                    sendEventQuietly(emitter, AiStreamEvent.of(AiStreamEvent.TYPE_DONE, seq.incrementAndGet(), donePayload));
                                    try {
                                        emitter.complete();
                                    } catch (Exception ignored) {}
                                }

                                @Override
                                public void onError(Throwable error) {
                                    if (!finished.compareAndSet(false, true)) {
                                        return;
                                    }
                                    String errCode = (error instanceof AiException) ? ((AiException) error).getErrorCode() : "STREAM_ERROR";
                                    String status = (error instanceof AiException && ((AiException) error).getStatusCode() == 504) ? "TIMEOUT" : "FAILED";
                                    AiCallLog logEntry = buildBaseLog(call, status);
                                    logEntry.setLatencyMs((int) (System.currentTimeMillis() - startMs));
                                    logEntry.setErrorCode(errCode);
                                    logEntry.setErrorMsg(truncateError(error != null ? error.getMessage() : "流式调用失败"));
                                    callLogService.saveQuietly(logEntry);

                                    sendEventQuietly(emitter, AiStreamEvent.error(seq.incrementAndGet(), errCode, error != null ? error.getMessage() : "流式调用失败"));
                                    try {
                                        emitter.complete();
                                    } catch (Exception ignored) {}
                                }
                            }
                    );
                    upstreamRef.set(disp);
                    if (clientCancelled.get() && !disp.isDisposed()) {
                        disp.dispose();
                    }
                } catch (Exception ex) {
                    if (finished.compareAndSet(false, true)) {
                        String errCode = (ex instanceof AiException) ? ((AiException) ex).getErrorCode() : "AI_ERROR";
                        AiCallLog logEntry = buildBaseLog(call, "FAILED");
                        logEntry.setLatencyMs((int) (System.currentTimeMillis() - startMs));
                        logEntry.setErrorCode(errCode);
                        logEntry.setErrorMsg(truncateError(ex.getMessage()));
                        callLogService.saveQuietly(logEntry);

                        sendEventQuietly(emitter, AiStreamEvent.error(seq.incrementAndGet(), errCode, ex.getMessage()));
                        try {
                            emitter.complete();
                        } catch (Exception ignored) {}
                    }
                }
            }
        });

        return emitter;
    }

    private AiChatResponse executeSyncCall(PreparedCall call, boolean fallbackUsed) {
        long start = System.currentTimeMillis();
        try {
            AiGatewayClient.RawChatResult raw = gatewayClient.chatCompletions(
                    call.credentials.getBaseUrl(),
                    call.credentials.getApiKey(),
                    call.mergedHeaders,
                    call.params.getEndpointPath(),
                    call.requestBody,
                    call.credentials.getTimeoutSeconds(),
                    call.credentials.isSkipSslVerify(),
                    call.context.getPriority()
            );

            AiCallLog logEntry = buildBaseLog(call, "SUCCESS");
            logEntry.setFallbackUsed(fallbackUsed ? 1 : 0);
            logEntry.setLatencyMs(raw.getLatencyMs());
            applyUsageToLog(logEntry, raw.getUsage());
            logEntry.setToolCallsCount(raw.getToolCalls() != null ? raw.getToolCalls().size() : 0);
            if (call.debugSnapshot) {
                logEntry.setRequestSnapshot(truncateSnapshot(call.sanitizedRequestPreview));
                logEntry.setResponseSnapshot(truncateText(raw.getContent()));
            }
            Long logId = callLogService.saveQuietly(logEntry);

            AiChatResponse resp = new AiChatResponse();
            resp.setRequestId(call.requestId);
            resp.setTraceId(call.context.getTraceId());
            resp.setLogId(logId);
            resp.setModelId(call.params.getModelId());
            resp.setFallbackUsed(fallbackUsed);
            resp.setContent(raw.getContent());
            resp.setReasoningContent(raw.getReasoningContent());
            resp.setFinishReason(raw.getFinishReason());
            resp.setToolCalls(raw.getToolCalls());
            resp.setUsage(raw.getUsage());
            resp.setLatencyMs(raw.getLatencyMs());
            if (Boolean.TRUE.equals(call.request.getIncludeRawRequestPreview())) {
                resp.setRawRequestPreview(call.sanitizedRequestPreview);
            }
            return resp;
        } catch (AiException ex) {
            AiCallLog logEntry = buildBaseLog(call, ex.getStatusCode() == 504 ? "TIMEOUT" : "FAILED");
            logEntry.setFallbackUsed(fallbackUsed ? 1 : 0);
            logEntry.setLatencyMs((int) (System.currentTimeMillis() - start));
            logEntry.setErrorCode(ex.getErrorCode());
            logEntry.setErrorMsg(truncateError(ex.getMessage()));
            if (call.debugSnapshot) {
                logEntry.setRequestSnapshot(truncateSnapshot(call.sanitizedRequestPreview));
            }
            callLogService.saveQuietly(logEntry);
            throw ex;
        }
    }

    private PreparedCall prepareCall(AiChatRequest request, boolean forceStream) {
        if (request == null) {
            throw AiException.badRequest("请求体不能为空");
        }
        AiGatewayConfig gateway = configService.getActiveEntity();
        boolean isPlayground = Boolean.TRUE.equals(request.getPlaygroundMode());
        if (gateway == null || trim(gateway.getBaseUrl()).isEmpty()) {
            throw AiException.disabled("AI 网关尚未配置，请前往「AI 智能中心 -> 网关与模型」完成配置");
        }
        if (!isPlayground && !Integer.valueOf(1).equals(gateway.getEnabled())) {
            throw AiException.disabled("全局 AI 服务当前处于停用状态");
        }

        AiExecutionContext ctx = ensureContext(request);
        int rateLimit = gateway.getRateLimitPerMin() != null ? gateway.getRateLimitPerMin() : 20;
        if (rateLimit > 0) {
            try {
                rateLimiter.checkAndAcquire(ctx.getUsername(), rateLimit);
            } catch (AiException rlEx) {
                AiCallLog rlLog = new AiCallLog();
                rlLog.setRequestId(AiExecutionContext.newId());
                rlLog.setTraceId(ctx.getTraceId());
                rlLog.setSceneCode(!trim(request.getSceneCode()).isEmpty() ? trim(request.getSceneCode()) : "PLAYGROUND");
                rlLog.setModelId(trim(request.getModelId()));
                rlLog.setUserId(ctx.getUserId());
                rlLog.setUserName(trim(ctx.getUsername()));
                rlLog.setProjectId(ctx.getProjectId());
                rlLog.setStatus("RATE_LIMITED");
                rlLog.setErrorCode(rlEx.getErrorCode());
                rlLog.setErrorMsg(rlEx.getMessage());
                callLogService.saveQuietly(rlLog);
                throw rlEx;
            }
        }

        AiScene scene = null;
        String sceneCode = trim(request.getSceneCode());
        if (!sceneCode.isEmpty() && !"PLAYGROUND".equalsIgnoreCase(sceneCode) && !"PROBE".equalsIgnoreCase(sceneCode)) {
            scene = sceneService.findByCodeOrThrow(sceneCode);
            if (!isPlayground && !Integer.valueOf(1).equals(scene.getEnabled())) {
                throw AiException.disabled("业务场景 [" + scene.getSceneName() + "] 当前未启用");
            }
        }
        if (sceneCode.isEmpty()) {
            sceneCode = "PLAYGROUND";
        }

        String effectiveModelId = trim(request.getModelId());
        if (effectiveModelId.isEmpty() && scene != null) {
            effectiveModelId = sceneService.resolveEffectiveModelAndSource(scene, gateway)[0];
        }
        if (effectiveModelId.isEmpty()) {
            boolean hasImage = requestHasImage(request.getMessages());
            if (hasImage && !trim(gateway.getDefaultVisionModel()).isEmpty()) {
                effectiveModelId = trim(gateway.getDefaultVisionModel());
            } else {
                effectiveModelId = trim(gateway.getDefaultTextModel());
            }
        }
        if (effectiveModelId.isEmpty()) {
            throw AiException.badRequest("未指定模型且未配置全局默认模型，请先在「网关与模型」中配置默认模型");
        }

        AiModel modelEntity = modelService.findByModelId(effectiveModelId);
        if (!isPlayground && modelEntity != null && !Integer.valueOf(1).equals(modelEntity.getEnabled())) {
            throw AiException.disabled("目标模型 [" + effectiveModelId + "] 当前已停用");
        }

        AiConfigService.ResolvedGatewayCredentials creds = configService.resolveCredentials(null);
        Map<String, String> mergedHeaders = new LinkedHashMap<>(creds.getCustomHeaders());
        mergedHeaders.putAll(modelService.resolveModelHeaders(modelEntity));

        AiThinkingParamMapper.ResolvedParams resolvedParams = paramMapper.resolve(gateway, modelEntity, scene, request, effectiveModelId);
        boolean stream = forceStream && resolvedParams.isStreamEnabled();

        boolean desensitizeOn = !Integer.valueOf(0).equals(gateway.getDesensitizeEnabled());
        if (scene != null && scene.getDesensitizeEnabled() != null) {
            desensitizeOn = scene.getDesensitizeEnabled() == 1;
        }
        String rulesJson = gateway.getDesensitizeRulesJson();

        List<AiMessage> finalMessages = buildFinalMessages(scene, request, desensitizeOn, rulesJson);
        if (finalMessages.isEmpty()) {
            throw AiException.badRequest("对话消息列表不能为空");
        }

        Map<String, Object> reqBody = paramMapper.buildOpenAiRequestBody(
                resolvedParams,
                finalMessages,
                stream,
                request.getTools(),
                request.getToolChoice()
        );

        PreparedCall call = new PreparedCall();
        call.requestId = AiExecutionContext.newId();
        call.sceneCode = sceneCode;
        call.scene = scene;
        call.gateway = gateway;
        call.request = request;
        call.context = ctx;
        call.credentials = creds;
        call.mergedHeaders = mergedHeaders;
        call.params = resolvedParams;
        call.finalMessages = finalMessages;
        call.streamMode = stream;
        call.requestBody = reqBody;
        call.sanitizedRequestPreview = paramMapper.buildSanitizedPreview(reqBody);
        call.debugSnapshot = Integer.valueOf(1).equals(gateway.getDebugLogSnapshot());
        return call;
    }

    private PreparedCall rebuildForFallback(PreparedCall original, AiModel fbModel, String fbModelId) {
        PreparedCall fb = new PreparedCall();
        fb.requestId = AiExecutionContext.newId();
        fb.sceneCode = original.sceneCode;
        fb.scene = original.scene;
        fb.gateway = original.gateway;
        fb.request = original.request;
        fb.context = cloneContext(original.context);
        fb.context.setParentCallId(original.requestId);
        fb.credentials = original.credentials;
        fb.mergedHeaders = new LinkedHashMap<>(original.credentials.getCustomHeaders());
        fb.mergedHeaders.putAll(modelService.resolveModelHeaders(fbModel));
        fb.params = paramMapper.resolve(original.gateway, fbModel, original.scene, original.request, fbModelId);
        fb.finalMessages = original.finalMessages;
        fb.streamMode = false;
        fb.requestBody = paramMapper.buildOpenAiRequestBody(
                fb.params, fb.finalMessages, false, original.request.getTools(), original.request.getToolChoice());
        fb.sanitizedRequestPreview = paramMapper.buildSanitizedPreview(fb.requestBody);
        fb.debugSnapshot = original.debugSnapshot;
        return fb;
    }

    private List<AiMessage> buildFinalMessages(AiScene scene, AiChatRequest request, boolean desensitizeOn, String rulesJson) {
        List<AiMessage> out = new ArrayList<>();
        String sysPrompt = sceneService.assembleSystemPrompt(
                scene,
                request.getSystemPromptOverride(),
                scene != null && ("VISION_JSON".equalsIgnoreCase(scene.getSceneMode()) || "STRUCTURED_JSON".equalsIgnoreCase(scene.getSceneMode()))
        );
        if (!sysPrompt.isEmpty()) {
            out.add(AiMessage.system(sysPrompt));
        }
        if (request.getMessages() != null) {
            for (AiMessage m : request.getMessages()) {
                if (m == null) continue;
                if ("system".equalsIgnoreCase(m.getRole()) && !sysPrompt.isEmpty()) {
                    continue;
                }
                out.add(desensitizeMessage(m, desensitizeOn, rulesJson));
            }
        }
        return out;
    }

    private AiMessage desensitizeMessage(AiMessage src, boolean enabled, String rulesJson) {
        AiMessage copy = new AiMessage();
        copy.setRole(src.getRole());
        copy.setToolCallId(src.getToolCallId());
        copy.setName(src.getName());
        copy.setToolCalls(src.getToolCalls());
        if (src.getParts() != null && !src.getParts().isEmpty()) {
            List<AiContentPart> newParts = new ArrayList<>();
            for (AiContentPart p : src.getParts()) {
                if (p == null) continue;
                AiContentPart pc = new AiContentPart();
                pc.setType(p.getType());
                pc.setMimeType(p.getMimeType());
                pc.setDetail(p.getDetail());
                if (AiContentPart.TYPE_TEXT.equalsIgnoreCase(p.getType())) {
                    pc.setText(desensitizer.desensitize(p.getText(), enabled, rulesJson));
                } else {
                    pc.setData(p.getData());
                }
                newParts.add(pc);
            }
            copy.setParts(newParts);
        } else {
            copy.setContent(desensitizer.desensitize(src.getContent(), enabled, rulesJson));
        }
        return copy;
    }

    private AiCallLog buildBaseLog(PreparedCall call, String status) {
        AiCallLog logEntry = new AiCallLog();
        logEntry.setRequestId(call.requestId);
        logEntry.setTraceId(call.context.getTraceId());
        logEntry.setSessionId(trim(call.context.getSessionId()));
        logEntry.setParentCallId(trim(call.context.getParentCallId()));
        logEntry.setBatchId(trim(call.context.getBatchId()));
        logEntry.setCallType(trim(call.context.getCallType()).isEmpty() ? "CHAT" : call.context.getCallType());
        logEntry.setSceneCode(call.sceneCode);
        logEntry.setModelId(call.params.getModelId());
        logEntry.setUserId(call.context.getUserId());
        logEntry.setUserName(trim(call.context.getUsername()));
        logEntry.setProjectId(call.context.getProjectId());
        logEntry.setProjectName(trim(call.context.getProjectName()));
        logEntry.setStatus(status);
        logEntry.setStreamMode(call.streamMode ? 1 : 0);
        logEntry.setCreateTime(new Date());
        return logEntry;
    }

    private void applyUsageToLog(AiCallLog logEntry, com.ruoyi.ai.api.AiUsage usage) {
        if (usage == null) {
            logEntry.setUsageUnknown(1);
            return;
        }
        logEntry.setPromptTokens(usage.getPromptTokens());
        logEntry.setCompletionTokens(usage.getCompletionTokens());
        logEntry.setReasoningTokens(usage.getReasoningTokens());
        logEntry.setTotalTokens(usage.getTotalTokens());
        logEntry.setUsageUnknown(usage.isUsageUnknown() ? 1 : 0);
    }

    private <T> AiStructuredResult<T> buildStructuredResult(T data, String cleanedJson, AiChatResponse resp, boolean repaired) {
        AiStructuredResult<T> r = new AiStructuredResult<>();
        r.setData(data);
        r.setCleanedJson(cleanedJson);
        r.setRawContent(resp.getContent());
        r.setReasoningContent(resp.getReasoningContent());
        r.setRepaired(repaired);
        r.setResponse(resp);
        return r;
    }

    private AiExecutionContext ensureContext(AiChatRequest req) {
        AiExecutionContext ctx = req.getContext();
        if (ctx == null) {
            ctx = new AiExecutionContext();
            req.setContext(ctx);
        }
        ctx.ensureTraceId();
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null) {
            if (trim(ctx.getUsername()).isEmpty()) {
                ctx.setUsername(auth.getName());
            }
            if (ctx.getUserId() == null && auth.getPrincipal() instanceof LoginUser) {
                ctx.setUserId(((LoginUser) auth.getPrincipal()).getUserId());
            }
        }
        return ctx;
    }

    private AiExecutionContext cloneContext(AiExecutionContext src) {
        AiExecutionContext c = new AiExecutionContext();
        c.setUserId(src.getUserId());
        c.setUsername(src.getUsername());
        c.setProjectId(src.getProjectId());
        c.setProjectName(src.getProjectName());
        c.setSessionId(src.getSessionId());
        c.setTraceId(src.getTraceId());
        c.setParentCallId(src.getParentCallId());
        c.setBatchId(src.getBatchId());
        c.setCallType(src.getCallType());
        c.setPriority(src.getPriority());
        return c;
    }

    private void sendEventQuietly(SseEmitter emitter, AiStreamEvent event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            emitter.send(SseEmitter.event().name(event.getType()).data(json, MediaType.APPLICATION_JSON));
        } catch (Exception ex) {
            log.debug("SSE 发送事件 [{}] 失败（客户端可能已断开）: {}", event.getType(), ex.getMessage());
        }
    }

    private boolean requestHasImage(List<AiMessage> messages) {
        if (messages == null) return false;
        for (AiMessage m : messages) {
            if (m != null && m.hasImagePart()) return true;
        }
        return false;
    }

    private String truncateSnapshot(Object obj) {
        try {
            return truncateText(objectMapper.writeValueAsString(obj));
        } catch (Exception ex) {
            return "";
        }
    }

    private String truncateText(String s) {
        if (s == null) return "";
        int max = aiProperties.getMaxDebugSnapshotChars();
        return s.length() <= max ? s : (s.substring(0, max) + "...[TRUNCATED]");
    }

    private String truncateError(String s) {
        if (s == null) return "";
        return s.length() <= 950 ? s : s.substring(0, 950);
    }

    private String trim(String s) { return s == null ? "" : s.trim(); }

    private static class PreparedCall {
        String requestId;
        String sceneCode;
        AiScene scene;
        AiGatewayConfig gateway;
        AiChatRequest request;
        AiExecutionContext context;
        AiConfigService.ResolvedGatewayCredentials credentials;
        Map<String, String> mergedHeaders;
        AiThinkingParamMapper.ResolvedParams params;
        List<AiMessage> finalMessages;
        boolean streamMode;
        Map<String, Object> requestBody;
        Map<String, Object> sanitizedRequestPreview;
        boolean debugSnapshot;
    }
}
