package com.ruoyi.ai.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiException;
import com.ruoyi.ai.api.AiExecutionContext;
import com.ruoyi.ai.api.AiToolCall;
import com.ruoyi.ai.api.AiUsage;
import io.netty.channel.ChannelOption;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.util.InsecureTrustManagerFactory;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.handler.timeout.WriteTimeoutHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * OpenAI 兼容网关 HTTP / SSE 客户端（适配自建 Magpie 及本地模型网关）：
 * 1. 按 (timeoutSeconds, skipSslVerify) 缓存复用的 WebClient，避免连接池泄露；
 * 2. 拆分为“交互通道”与“批量任务通道”双并发信号量，防止大批量任务卡死在线交互；
 * 3. SSE 流式采用 DataBuffer 逐行解码，并返回可取消句柄，客户端断开时立即终止上游 Netty 连接。
 */
@Component
public class AiGatewayClient {

    private static final Logger log = LoggerFactory.getLogger(AiGatewayClient.class);
    private static final int MAX_IN_MEMORY_BYTES = 16 * 1024 * 1024;

    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, WebClient> clientCache = new ConcurrentHashMap<>();

    private volatile int interactiveLimit = 8;
    private volatile int batchLimit = 3;
    private volatile Semaphore interactiveSemaphore = new Semaphore(8, true);
    private volatile Semaphore batchSemaphore = new Semaphore(3, true);

    public AiGatewayClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public static class RemoteModelItem {
        private String id;
        private String ownedBy;

        public RemoteModelItem(String id, String ownedBy) {
            this.id = id;
            this.ownedBy = ownedBy;
        }
        public String getId() { return id; }
        public String getOwnedBy() { return ownedBy; }
    }

    public static class RawChatResult {
        private String content = "";
        private String reasoningContent = "";
        private String finishReason = "";
        private List<AiToolCall> toolCalls = new ArrayList<>();
        private AiUsage usage = new AiUsage();
        private int latencyMs;

        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
        public String getReasoningContent() { return reasoningContent; }
        public void setReasoningContent(String reasoningContent) { this.reasoningContent = reasoningContent; }
        public String getFinishReason() { return finishReason; }
        public void setFinishReason(String finishReason) { this.finishReason = finishReason; }
        public List<AiToolCall> getToolCalls() { return toolCalls; }
        public void setToolCalls(List<AiToolCall> toolCalls) { this.toolCalls = toolCalls; }
        public AiUsage getUsage() { return usage; }
        public void setUsage(AiUsage usage) { this.usage = usage; }
        public int getLatencyMs() { return latencyMs; }
        public void setLatencyMs(int latencyMs) { this.latencyMs = latencyMs; }
    }

    public static class EmbeddingResult {
        private int dimensions;
        private AiUsage usage = new AiUsage();
        private int latencyMs;

        public int getDimensions() { return dimensions; }
        public void setDimensions(int dimensions) { this.dimensions = dimensions; }
        public AiUsage getUsage() { return usage; }
        public void setUsage(AiUsage usage) { this.usage = usage; }
        public int getLatencyMs() { return latencyMs; }
        public void setLatencyMs(int latencyMs) { this.latencyMs = latencyMs; }
    }

    public interface StreamCallback {
        void onThinkingDelta(String delta);
        void onContentDelta(String delta);
        void onComplete(RawChatResult summary, Integer ttftMs);
        void onError(Throwable error);
    }

    public synchronized void updateConcurrencyLimits(int maxInteractive, int maxBatch) {
        int safeInter = Math.max(1, Math.min(maxInteractive, 128));
        int safeBatch = Math.max(1, Math.min(maxBatch, 64));
        if (safeInter != this.interactiveLimit) {
            this.interactiveLimit = safeInter;
            this.interactiveSemaphore = new Semaphore(safeInter, true);
        }
        if (safeBatch != this.batchLimit) {
            this.batchLimit = safeBatch;
            this.batchSemaphore = new Semaphore(safeBatch, true);
        }
    }

    public List<RemoteModelItem> fetchModels(
            String baseUrl,
            String apiKey,
            Map<String, String> customHeaders,
            int timeoutSeconds,
            boolean skipSslVerify) {

        WebClient client = getOrCreateClient(timeoutSeconds, skipSslVerify);
        String url = joinUrl(baseUrl, "/models");
        try {
            String raw = client.get()
                    .uri(url)
                    .headers(h -> applyHeaders(h, apiKey, customHeaders))
                    .exchangeToMono(resp -> readBodyOrThrow(resp))
                    .block(Duration.ofSeconds(Math.max(5, timeoutSeconds)));

            if (raw == null || raw.trim().isEmpty()) {
                return Collections.emptyList();
            }
            JsonNode root = objectMapper.readTree(raw);
            JsonNode data = root.has("data") ? root.get("data") : root;
            List<RemoteModelItem> result = new ArrayList<>();
            if (data != null && data.isArray()) {
                for (JsonNode item : data) {
                    String id = item.path("id").asText("").trim();
                    if (!id.isEmpty()) {
                        String owner = item.path("owned_by").asText("").trim();
                        result.add(new RemoteModelItem(id, owner));
                    }
                }
            }
            return result;
        } catch (AiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw wrapTransportException("拉取网关模型列表失败", ex);
        }
    }

    public EmbeddingResult createEmbedding(
            String baseUrl,
            String apiKey,
            Map<String, String> customHeaders,
            String modelId,
            String inputText,
            int timeoutSeconds,
            boolean skipSslVerify,
            AiExecutionContext.Priority priority) {

        Semaphore sem = selectSemaphore(priority);
        acquireOrThrow(sem, timeoutSeconds);
        long start = System.currentTimeMillis();
        try {
            WebClient client = getOrCreateClient(timeoutSeconds, skipSslVerify);
            String url = joinUrl(baseUrl, "/embeddings");
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", modelId);
            body.put("input", inputText);

            String raw = client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(h -> applyHeaders(h, apiKey, customHeaders))
                    .bodyValue(body)
                    .exchangeToMono(resp -> readBodyOrThrow(resp))
                    .block(Duration.ofSeconds(Math.max(5, timeoutSeconds)));

            JsonNode root = objectMapper.readTree(raw);
            EmbeddingResult res = new EmbeddingResult();
            res.setLatencyMs((int) (System.currentTimeMillis() - start));
            JsonNode emb = root.path("data").path(0).path("embedding");
            if (emb.isArray()) {
                res.setDimensions(emb.size());
            }
            res.setUsage(parseUsage(root.get("usage")));
            return res;
        } catch (AiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw wrapTransportException("向量接口调用失败", ex);
        } finally {
            sem.release();
        }
    }

    public RawChatResult chatCompletions(
            String baseUrl,
            String apiKey,
            Map<String, String> customHeaders,
            String endpointPath,
            Map<String, Object> requestBody,
            int timeoutSeconds,
            boolean skipSslVerify,
            AiExecutionContext.Priority priority) {

        Semaphore sem = selectSemaphore(priority);
        acquireOrThrow(sem, timeoutSeconds);
        long start = System.currentTimeMillis();
        try {
            WebClient client = getOrCreateClient(timeoutSeconds, skipSslVerify);
            String url = joinUrl(baseUrl, (endpointPath == null || endpointPath.trim().isEmpty()) ? "/chat/completions" : endpointPath);

            String raw = client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(h -> applyHeaders(h, apiKey, customHeaders))
                    .bodyValue(requestBody)
                    .exchangeToMono(resp -> readBodyOrThrow(resp))
                    .block(Duration.ofSeconds(Math.max(10, timeoutSeconds + 5)));

            return parseNonStreamResponse(raw, (int) (System.currentTimeMillis() - start));
        } catch (AiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw wrapTransportException("网关对话调用失败", ex);
        } finally {
            sem.release();
        }
    }

    /**
     * 发起 SSE 流式调用并返回 Disposable 取消句柄：
     * 调用方可在浏览器断开/超时/用户点击“停止生成”时立刻 dispose()，中止上游网关生成并归还并发槽位。
     */
    public Disposable streamChatCompletions(
            String baseUrl,
            String apiKey,
            Map<String, String> customHeaders,
            String endpointPath,
            Map<String, Object> requestBody,
            int timeoutSeconds,
            boolean skipSslVerify,
            AiExecutionContext.Priority priority,
            StreamCallback callback) {

        final Semaphore sem = selectSemaphore(priority);
        acquireOrThrow(sem, timeoutSeconds);
        final AtomicBoolean released = new AtomicBoolean(false);
        final Runnable releaseOnce = new Runnable() {
            @Override
            public void run() {
                if (released.compareAndSet(false, true)) {
                    sem.release();
                }
            }
        };

        final long startMs = System.currentTimeMillis();
        final AtomicReference<Integer> ttftRef = new AtomicReference<>(null);
        final StringBuilder contentAcc = new StringBuilder();
        final StringBuilder thinkingAcc = new StringBuilder();
        final AiThinkingContentParser.StreamThinkSplitter splitter = new AiThinkingContentParser.StreamThinkSplitter();
        final AtomicReference<String> finishReasonRef = new AtomicReference<>("");
        final AtomicReference<AiUsage> usageRef = new AtomicReference<>(new AiUsage());
        final Map<Integer, AiToolCall> toolCallAcc = new LinkedHashMap<>();
        final StringBuilder lineBuffer = new StringBuilder();
        final AtomicBoolean completed = new AtomicBoolean(false);

        WebClient client = getOrCreateClient(timeoutSeconds, skipSslVerify);
        String url = joinUrl(baseUrl, (endpointPath == null || endpointPath.trim().isEmpty()) ? "/chat/completions" : endpointPath);

        Flux<DataBuffer> flux = client.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                .headers(h -> applyHeaders(h, apiKey, customHeaders))
                .bodyValue(requestBody)
                .exchangeToFlux(resp -> {
                    HttpStatusCode status = resp.statusCode();
                    if (!status.is2xxSuccessful()) {
                        return resp.bodyToMono(String.class)
                                .defaultIfEmpty("")
                                .flatMapMany(errBody -> Flux.<DataBuffer>error(
                                        AiException.upstreamError("上游网关返回 HTTP " + status.value() + ": " + trimErrorBody(errBody), null)));
                    }
                    return resp.bodyToFlux(DataBuffer.class);
                })
                .doFinally(sig -> releaseOnce.run());

        return flux.subscribe(
                dataBuffer -> {
                    try {
                        byte[] bytes = new byte[dataBuffer.readableByteCount()];
                        dataBuffer.read(bytes);
                        String chunk = new String(bytes, StandardCharsets.UTF_8);
                        lineBuffer.append(chunk);
                        processBufferedLines(lineBuffer, startMs, ttftRef, contentAcc, thinkingAcc, splitter, finishReasonRef, usageRef, toolCallAcc, callback);
                    } finally {
                        DataBufferUtils.release(dataBuffer);
                    }
                },
                err -> {
                    releaseOnce.run();
                    if (completed.compareAndSet(false, true)) {
                        Throwable wrapped = (err instanceof AiException) ? err : wrapTransportException("流式调用中断", err);
                        callback.onError(wrapped);
                    }
                },
                () -> {
                    releaseOnce.run();
                    if (completed.compareAndSet(false, true)) {
                        // 处理剩余行与 <think> 残留缓冲
                        if (lineBuffer.length() > 0) {
                            processSingleLine(lineBuffer.toString(), startMs, ttftRef, contentAcc, thinkingAcc, splitter, finishReasonRef, usageRef, toolCallAcc, callback);
                            lineBuffer.setLength(0);
                        }
                        AiThinkingContentParser.SplitResult tail = splitter.flush();
                        if (!tail.getThinking().isEmpty()) {
                            thinkingAcc.append(tail.getThinking());
                            callback.onThinkingDelta(tail.getThinking());
                        }
                        if (!tail.getContent().isEmpty()) {
                            contentAcc.append(tail.getContent());
                            callback.onContentDelta(tail.getContent());
                        }
                        RawChatResult summary = new RawChatResult();
                        summary.setContent(contentAcc.toString());
                        summary.setReasoningContent(thinkingAcc.toString());
                        summary.setFinishReason(finishReasonRef.get());
                        summary.setUsage(usageRef.get());
                        summary.setToolCalls(new ArrayList<AiToolCall>(toolCallAcc.values()));
                        summary.setLatencyMs((int) (System.currentTimeMillis() - startMs));
                        callback.onComplete(summary, ttftRef.get());
                    }
                }
        );
    }

    private void processBufferedLines(
            StringBuilder lineBuffer,
            long startMs,
            AtomicReference<Integer> ttftRef,
            StringBuilder contentAcc,
            StringBuilder thinkingAcc,
            AiThinkingContentParser.StreamThinkSplitter splitter,
            AtomicReference<String> finishReasonRef,
            AtomicReference<AiUsage> usageRef,
            Map<Integer, AiToolCall> toolCallAcc,
            StreamCallback callback) {

        int nl;
        while ((nl = lineBuffer.indexOf("\n")) >= 0) {
            String line = lineBuffer.substring(0, nl);
            lineBuffer.delete(0, nl + 1);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            processSingleLine(line, startMs, ttftRef, contentAcc, thinkingAcc, splitter, finishReasonRef, usageRef, toolCallAcc, callback);
        }
    }

    private void processSingleLine(
            String rawLine,
            long startMs,
            AtomicReference<Integer> ttftRef,
            StringBuilder contentAcc,
            StringBuilder thinkingAcc,
            AiThinkingContentParser.StreamThinkSplitter splitter,
            AtomicReference<String> finishReasonRef,
            AtomicReference<AiUsage> usageRef,
            Map<Integer, AiToolCall> toolCallAcc,
            StreamCallback callback) {

        String line = rawLine != null ? rawLine.trim() : "";
        if (line.isEmpty() || line.startsWith(":")) {
            return;
        }
        String payload = line;
        if (line.startsWith("data:")) {
            payload = line.substring(5).trim();
        } else if (!line.startsWith("{")) {
            return;
        }
        if ("[DONE]".equals(payload) || payload.isEmpty()) {
            return;
        }

        try {
            JsonNode root = objectMapper.readTree(payload);
            if (root.has("usage") && !root.get("usage").isNull()) {
                usageRef.set(parseUsage(root.get("usage")));
            }
            JsonNode choices = root.get("choices");
            if (choices != null && choices.isArray() && choices.size() > 0) {
                JsonNode choice = choices.get(0);
                String fr = choice.path("finish_reason").asText("");
                if (!fr.isEmpty() && !"null".equals(fr)) {
                    finishReasonRef.set(fr);
                }
                JsonNode delta = choice.has("delta") ? choice.get("delta") : choice.get("message");
                if (delta != null && !delta.isNull()) {
                    String reasoningDelta = AiThinkingContentParser.extractReasoningField(delta);
                    if (!reasoningDelta.isEmpty()) {
                        ttftRef.compareAndSet(null, (int) (System.currentTimeMillis() - startMs));
                        thinkingAcc.append(reasoningDelta);
                        callback.onThinkingDelta(reasoningDelta);
                    }
                    JsonNode contentNode = delta.get("content");
                    if (contentNode != null && contentNode.isTextual()) {
                        String rawContentDelta = contentNode.asText();
                        if (!rawContentDelta.isEmpty()) {
                            ttftRef.compareAndSet(null, (int) (System.currentTimeMillis() - startMs));
                            AiThinkingContentParser.SplitResult sr = splitter.feed(rawContentDelta);
                            if (!sr.getThinking().isEmpty()) {
                                thinkingAcc.append(sr.getThinking());
                                callback.onThinkingDelta(sr.getThinking());
                            }
                            if (!sr.getContent().isEmpty()) {
                                contentAcc.append(sr.getContent());
                                callback.onContentDelta(sr.getContent());
                            }
                        }
                    }
                    JsonNode tcNodes = delta.get("tool_calls");
                    if (tcNodes != null && tcNodes.isArray()) {
                        for (JsonNode tc : tcNodes) {
                            int idx = tc.path("index").asInt(0);
                            AiToolCall cur = toolCallAcc.get(idx);
                            if (cur == null) {
                                cur = new AiToolCall("", "", "");
                                toolCallAcc.put(idx, cur);
                            }
                            if (tc.has("id") && tc.get("id").isTextual()) {
                                cur.setId(tc.get("id").asText());
                            }
                            JsonNode fn = tc.get("function");
                            if (fn != null) {
                                if (fn.has("name") && fn.get("name").isTextual()) {
                                    cur.setName((cur.getName() != null ? cur.getName() : "") + fn.get("name").asText());
                                }
                                if (fn.has("arguments") && fn.get("arguments").isTextual()) {
                                    cur.setArgumentsJson((cur.getArgumentsJson() != null ? cur.getArgumentsJson() : "") + fn.get("arguments").asText());
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("忽略无法解析的 SSE 数据帧: {}", ex.getMessage());
        }
    }

    private RawChatResult parseNonStreamResponse(String raw, int latencyMs) {
        if (raw == null || raw.trim().isEmpty()) {
            throw AiException.upstreamError("上游网关返回空响应体", null);
        }
        try {
            JsonNode root = objectMapper.readTree(raw);
            if (root.has("error") && !root.get("error").isNull()) {
                String msg = root.get("error").path("message").asText(root.get("error").toString());
                throw AiException.upstreamError("上游网关报错: " + msg, null);
            }
            RawChatResult res = new RawChatResult();
            res.setLatencyMs(latencyMs);
            res.setUsage(parseUsage(root.get("usage")));

            JsonNode choice = root.path("choices").path(0);
            res.setFinishReason(choice.path("finish_reason").asText(""));
            JsonNode message = choice.path("message");

            String explicitReasoning = AiThinkingContentParser.extractReasoningField(message);
            String rawContent = extractTextContent(message.get("content"));

            AiThinkingContentParser.SplitResult split = AiThinkingContentParser.splitThinkTags(rawContent);
            String combinedThinking = explicitReasoning;
            if (!split.getThinking().isEmpty()) {
                combinedThinking = combinedThinking.isEmpty() ? split.getThinking() : (combinedThinking + "\n" + split.getThinking());
            }
            res.setReasoningContent(combinedThinking);
            res.setContent(split.getContent());

            JsonNode tcNodes = message.get("tool_calls");
            if (tcNodes != null && tcNodes.isArray()) {
                List<AiToolCall> list = new ArrayList<>();
                for (JsonNode tc : tcNodes) {
                    String id = tc.path("id").asText("");
                    String name = tc.path("function").path("name").asText("");
                    String args = tc.path("function").path("arguments").asText("{}");
                    list.add(new AiToolCall(id, name, args));
                }
                res.setToolCalls(list);
            }
            return res;
        } catch (AiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw AiException.upstreamError("解析上游网关响应失败: " + ex.getMessage(), ex);
        }
    }

    private String extractTextContent(JsonNode contentNode) {
        if (contentNode == null || contentNode.isNull()) {
            return "";
        }
        if (contentNode.isTextual()) {
            return contentNode.asText();
        }
        if (contentNode.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode part : contentNode) {
                if (part.isTextual()) {
                    sb.append(part.asText());
                } else if (part.has("text") && part.get("text").isTextual()) {
                    sb.append(part.get("text").asText());
                }
            }
            return sb.toString();
        }
        return contentNode.toString();
    }

    private AiUsage parseUsage(JsonNode usageNode) {
        AiUsage u = new AiUsage();
        if (usageNode == null || usageNode.isNull() || !usageNode.isObject()) {
            u.setUsageUnknown(true);
            return u;
        }
        int prompt = usageNode.path("prompt_tokens").asInt(usageNode.path("input_tokens").asInt(0));
        int comp = usageNode.path("completion_tokens").asInt(usageNode.path("output_tokens").asInt(0));
        int total = usageNode.path("total_tokens").asInt(prompt + comp);
        int reasoning = 0;
        if (usageNode.has("completion_tokens_details")) {
            reasoning = usageNode.path("completion_tokens_details").path("reasoning_tokens").asInt(0);
        } else if (usageNode.has("reasoning_tokens")) {
            reasoning = usageNode.path("reasoning_tokens").asInt(0);
        }
        u.setPromptTokens(prompt);
        u.setCompletionTokens(comp);
        u.setReasoningTokens(reasoning);
        u.setTotalTokens(total > 0 ? total : (prompt + comp));
        u.setUsageUnknown(total == 0 && prompt == 0 && comp == 0);
        return u;
    }

    private Mono<String> readBodyOrThrow(org.springframework.web.reactive.function.client.ClientResponse resp) {
        HttpStatusCode status = resp.statusCode();
        return resp.bodyToMono(String.class).defaultIfEmpty("").flatMap(body -> {
            if (!status.is2xxSuccessful()) {
                return Mono.error(AiException.upstreamError("上游网关返回 HTTP " + status.value() + ": " + trimErrorBody(body), null));
            }
            return Mono.just(body);
        });
    }

    private void applyHeaders(HttpHeaders headers, String apiKey, Map<String, String> customHeaders) {
        if (apiKey != null && !apiKey.trim().isEmpty()) {
            headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey.trim());
        }
        if (customHeaders != null && !customHeaders.isEmpty()) {
            for (Map.Entry<String, String> e : customHeaders.entrySet()) {
                if (e.getKey() != null && !e.getKey().trim().isEmpty() && e.getValue() != null) {
                    headers.set(e.getKey().trim(), e.getValue());
                }
            }
        }
    }

    private WebClient getOrCreateClient(int timeoutSeconds, boolean skipSslVerify) {
        final int safeTimeout = Math.max(5, Math.min(timeoutSeconds, 600));
        String cacheKey = safeTimeout + ":" + skipSslVerify;
        return clientCache.computeIfAbsent(cacheKey, k -> buildWebClient(safeTimeout, skipSslVerify));
    }

    private WebClient buildWebClient(int timeoutSeconds, boolean skipSslVerify) {
        int connectMs = Math.min(15000, timeoutSeconds * 1000);
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectMs)
                .responseTimeout(Duration.ofSeconds(timeoutSeconds))
                .doOnConnected(conn -> conn
                        .addHandlerLast(new ReadTimeoutHandler(timeoutSeconds, TimeUnit.SECONDS))
                        .addHandlerLast(new WriteTimeoutHandler(timeoutSeconds, TimeUnit.SECONDS)));

        if (skipSslVerify) {
            try {
                SslContext sslContext = SslContextBuilder.forClient()
                        .trustManager(InsecureTrustManagerFactory.INSTANCE)
                        .build();
                httpClient = httpClient.secure(spec -> spec.sslContext(sslContext));
            } catch (Exception ex) {
                log.warn("构造跳过 SSL 校验上下文失败，回退默认校验: {}", ex.getMessage());
            }
        }

        ExchangeStrategies strategies = ExchangeStrategies.builder()
                .codecs(c -> c.defaultCodecs().maxInMemorySize(MAX_IN_MEMORY_BYTES))
                .build();

        return WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .exchangeStrategies(strategies)
                .build();
    }

    private Semaphore selectSemaphore(AiExecutionContext.Priority priority) {
        return priority == AiExecutionContext.Priority.BATCH ? batchSemaphore : interactiveSemaphore;
    }

    private void acquireOrThrow(Semaphore sem, int timeoutSeconds) {
        try {
            boolean ok = sem.tryAcquire(Math.min(10, Math.max(2, timeoutSeconds / 3)), TimeUnit.SECONDS);
            if (!ok) {
                throw AiException.rateLimited("当前 AI 并发通道繁忙，请稍后重试！");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw AiException.upstreamError("等待 AI 并发许可被中断", ex);
        }
    }

    private String joinUrl(String baseUrl, String path) {
        String b = baseUrl != null ? baseUrl.trim() : "";
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        String p = (path == null || path.trim().isEmpty()) ? "" : path.trim();
        if (!p.isEmpty() && !p.startsWith("/")) {
            p = "/" + p;
        }
        return b + p;
    }

    private AiException wrapTransportException(String prefix, Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof AiException) {
                return (AiException) cur;
            }
            if (cur instanceof TimeoutException || cur instanceof io.netty.handler.timeout.ReadTimeoutException) {
                return AiException.timeout(prefix + "：请求超时，请检查网关响应或调大超时秒数", ex);
            }
            cur = cur.getCause();
        }
        String msg = ex != null && ex.getMessage() != null ? ex.getMessage() : "网络连接异常";
        return AiException.upstreamError(prefix + "：" + trimErrorBody(msg), ex);
    }

    private String trimErrorBody(String body) {
        if (body == null) {
            return "";
        }
        String clean = body.replaceAll("\\s+", " ").trim();
        return clean.length() > 360 ? clean.substring(0, 360) + "..." : clean;
    }
}
