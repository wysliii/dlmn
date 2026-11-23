package com.ruoyi.loadsim.pvestimate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.pvestimate.config.PvCalcProperties;
import com.ruoyi.loadsim.pvestimate.dto.PythonPvSimulateRequest;
import com.ruoyi.loadsim.pvestimate.dto.PythonPvSimulateResponse;
import com.ruoyi.loadsim.pvestimate.exception.PvEstimateException;
import io.netty.handler.timeout.ReadTimeoutException;
import io.netty.handler.timeout.WriteTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeoutException;

/**
 * 调用 Python FastAPI + pvlib 计算微服务的 WebClient 客户端（含超时保护、瞬时重试与异常兜底）
 */
@Service
public class PythonPvCalcClient {

    private static final Logger log = LoggerFactory.getLogger(PythonPvCalcClient.class);

    private final WebClient webClient;
    private final PvCalcProperties properties;
    private final ObjectMapper objectMapper;

    public PythonPvCalcClient(
            @Qualifier("pvCalcWebClient") WebClient webClient,
            PvCalcProperties properties,
            ObjectMapper objectMapper) {
        this.webClient = webClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * 调用 POST /api/v1/pv/simulate 执行物理仿真
     */
    public PythonPvSimulateResponse simulate(PythonPvSimulateRequest request) {
        int maxRetries = Math.max(0, properties.getMaxRetries());

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                PythonPvSimulateResponse response = webClient.post()
                        .uri(properties.getSimulatePath())
                        .bodyValue(request)
                        .retrieve()
                        .bodyToMono(PythonPvSimulateResponse.class)
                        .block();

                validateResponse(response);
                return response;
            } catch (WebClientResponseException ex) {
                int rawStatus = ex.getRawStatusCode();
                String detail = extractPythonErrorDetail(ex.getResponseBodyAsString(StandardCharsets.UTF_8), ex.getMessage());
                if (rawStatus >= 400 && rawStatus < 500) {
                    if (rawStatus == 404) {
                        throw new PvEstimateException(404, "本地气象文件缺失或未挂载：" + detail, ex);
                    }
                    throw new PvEstimateException(400, "光伏计算参数或气象数据校验未通过：" + detail, ex);
                }
                if (attempt < maxRetries) {
                    log.warn("Python 计算微服务返回 HTTP {}，即将执行第 {}/{} 次重试: {}",
                            rawStatus, attempt + 1, maxRetries, detail);
                    sleepBackoff(attempt);
                    continue;
                }
                throw new PvEstimateException(502, "光伏物理计算微服务返回异常：" + detail, ex);
            } catch (PvEstimateException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                if (isTimeoutThrowable(ex)) {
                    if (attempt < maxRetries) {
                        log.warn("Python 计算微服务响应超时，即将执行第 {}/{} 次重试", attempt + 1, maxRetries);
                        sleepBackoff(attempt);
                        continue;
                    }
                    throw new PvEstimateException(504, "光伏物理计算微服务响应超时，请稍后重试", ex);
                }
                if (isConnectionThrowable(ex)) {
                    if (attempt < maxRetries) {
                        log.warn("连接 Python 计算微服务异常，即将执行第 {}/{} 次重试: {}",
                                attempt + 1, maxRetries, ex.getMessage());
                        sleepBackoff(attempt);
                        continue;
                    }
                    throw new PvEstimateException(503, "无法连接光伏物理计算微服务，请检查服务运行状态", ex);
                }
                throw new PvEstimateException(502, "调用光伏物理计算微服务发生未知异常：" + ex.getMessage(), ex);
            }
        }

        throw new PvEstimateException(502, "光伏物理计算微服务调用失败");
    }

    private void validateResponse(PythonPvSimulateResponse response) {
        if (response == null
                || response.getAnnualAcKwh() == null
                || response.getMonthlyAcKwh() == null
                || response.getMonthlyAcKwh().size() != 12
                || response.getHourlyAcKw() == null
                || response.getHourlyAcKw().size() != 8760) {
            throw new PvEstimateException(502, "光伏物理计算微服务返回数据结构不完整（要求 12 个月及 8760 小时出力序列）");
        }
    }

    private String extractPythonErrorDetail(String body, String fallback) {
        if (body != null && !body.trim().isEmpty()) {
            try {
                JsonNode root = objectMapper.readTree(body);
                if (root.hasNonNull("message")) {
                    return root.get("message").asText();
                }
                if (root.hasNonNull("detail")) {
                    JsonNode detailNode = root.get("detail");
                    return detailNode.isTextual() ? detailNode.asText() : detailNode.toString();
                }
            } catch (Exception ignored) {
                return body.length() > 240 ? body.substring(0, 240) : body;
            }
        }
        return fallback != null ? fallback : "上游服务未返回详细错误信息";
    }

    private static boolean isTimeoutThrowable(Throwable throwable) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth < 16) {
            if (current instanceof TimeoutException
                    || current instanceof ReadTimeoutException
                    || current instanceof WriteTimeoutException) {
                return true;
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }

    private static boolean isConnectionThrowable(Throwable throwable) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth < 16) {
            if (current instanceof WebClientRequestException || current instanceof ConnectException) {
                return true;
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }

    private static void sleepBackoff(int attempt) {
        try {
            Thread.sleep(200L * (attempt + 1));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
