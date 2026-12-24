package com.ruoyi.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiException;
import com.ruoyi.ai.client.AiGatewayClient;
import com.ruoyi.ai.domain.AiGatewayConfig;
import com.ruoyi.ai.mapper.AiGatewayConfigMapper;
import com.ruoyi.ai.security.AiDesensitizer;
import com.ruoyi.ai.security.AiSecretCrypto;
import com.ruoyi.ai.security.AiUrlValidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI 主网关与全局运维策略配置服务。
 */
@Service
public class AiConfigService {

    private static final TypeReference<Map<String, String>> STR_MAP_TYPE = new TypeReference<Map<String, String>>() {};

    private final AiGatewayConfigMapper configMapper;
    private final AiSecretCrypto secretCrypto;
    private final AiUrlValidator urlValidator;
    private final AiDesensitizer desensitizer;
    private final AiGatewayClient gatewayClient;
    private final ObjectMapper objectMapper;

    private volatile AiGatewayConfig cachedConfig;
    private volatile boolean cacheLoaded = false;

    public AiConfigService(
            AiGatewayConfigMapper configMapper,
            AiSecretCrypto secretCrypto,
            AiUrlValidator urlValidator,
            AiDesensitizer desensitizer,
            AiGatewayClient gatewayClient,
            ObjectMapper objectMapper) {
        this.configMapper = configMapper;
        this.secretCrypto = secretCrypto;
        this.urlValidator = urlValidator;
        this.desensitizer = desensitizer;
        this.gatewayClient = gatewayClient;
        this.objectMapper = objectMapper;
    }

    public static class ResolvedGatewayCredentials {
        private String baseUrl;
        private String apiKey;
        private Map<String, String> customHeaders = new LinkedHashMap<>();
        private int timeoutSeconds = 60;
        private boolean skipSslVerify = false;

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public Map<String, String> getCustomHeaders() { return customHeaders; }
        public void setCustomHeaders(Map<String, String> customHeaders) { this.customHeaders = customHeaders; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
        public boolean isSkipSslVerify() { return skipSslVerify; }
        public void setSkipSslVerify(boolean skipSslVerify) { this.skipSslVerify = skipSslVerify; }
    }

    public AiGatewayConfig getActiveEntity() {
        if (cacheLoaded) {
            return cachedConfig;
        }
        synchronized (this) {
            if (!cacheLoaded) {
                AiGatewayConfig row = configMapper.selectOne(new LambdaQueryWrapper<AiGatewayConfig>()
                        .eq(AiGatewayConfig::getConfigKey, AiGatewayConfig.DEFAULT_CONFIG_KEY)
                        .last("LIMIT 1"));
                cachedConfig = row;
                cacheLoaded = true;
                if (row != null) {
                    gatewayClient.updateConcurrencyLimits(
                            row.getMaxConcurrency() != null ? row.getMaxConcurrency() : 8,
                            row.getBatchMaxConcurrency() != null ? row.getBatchMaxConcurrency() : 3
                    );
                }
            }
            return cachedConfig;
        }
    }

    public void invalidateCache() {
        cacheLoaded = false;
        cachedConfig = null;
    }

    public Map<String, Object> getAdminConfigView() {
        AiGatewayConfig row = getActiveEntity();
        Map<String, Object> out = new LinkedHashMap<>();
        String baseUrl = row != null ? trimToEmpty(row.getBaseUrl()) : "";
        boolean decryptWarning = false;
        String apiKeyPlain = "";
        Map<String, String> headersPlain = new LinkedHashMap<>();
        if (row != null) {
            try {
                apiKeyPlain = secretCrypto.decrypt(row.getApiKeyEnc());
            } catch (AiSecretCrypto.DecryptFailedException ex) {
                decryptWarning = true;
            }
            try {
                headersPlain = decryptHeadersMap(row.getCustomHeadersEnc());
            } catch (AiSecretCrypto.DecryptFailedException ex) {
                decryptWarning = true;
            }
        }
        boolean hasApiKey = !apiKeyPlain.isEmpty() || (row != null && !trimToEmpty(row.getApiKeyEnc()).isEmpty());
        boolean configured = !baseUrl.isEmpty() && !decryptWarning;
        boolean enabled = row != null && Integer.valueOf(1).equals(row.getEnabled()) && configured;

        out.put("enabled", enabled);
        out.put("rawEnabled", row != null && Integer.valueOf(1).equals(row.getEnabled()));
        out.put("configured", configured);
        out.put("decryptWarning", decryptWarning);
        out.put("gatewayName", row != null && !trimToEmpty(row.getGatewayName()).isEmpty() ? row.getGatewayName() : "Magpie Gateway");
        out.put("baseUrl", baseUrl);
        out.put("hasApiKey", hasApiKey);
        out.put("apiKeyMasked", decryptWarning ? "[主密钥已变更，请重新填写]" : AiSecretCrypto.maskSecret(apiKeyPlain));
        out.put("protocolType", row != null && !trimToEmpty(row.getProtocolType()).isEmpty() ? row.getProtocolType() : "OPENAI_CHAT");

        List<Map<String, String>> maskedHeaders = new ArrayList<>();
        for (Map.Entry<String, String> e : headersPlain.entrySet()) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("key", e.getKey());
            item.put("valueMasked", AiSecretCrypto.maskSecret(e.getValue()));
            maskedHeaders.add(item);
        }
        out.put("customHeadersMasked", maskedHeaders);
        out.put("hasCustomHeaders", !headersPlain.isEmpty());

        out.put("timeoutSeconds", row != null && row.getTimeoutSeconds() != null ? row.getTimeoutSeconds() : 60);
        out.put("maxConcurrency", row != null && row.getMaxConcurrency() != null ? row.getMaxConcurrency() : 8);
        out.put("batchMaxConcurrency", row != null && row.getBatchMaxConcurrency() != null ? row.getBatchMaxConcurrency() : 3);
        out.put("skipSslVerify", row != null && Integer.valueOf(1).equals(row.getSkipSslVerify()));

        out.put("defaultTextModel", row != null ? trimToEmpty(row.getDefaultTextModel()) : "");
        out.put("defaultVisionModel", row != null ? trimToEmpty(row.getDefaultVisionModel()) : "");
        out.put("defaultReasoningModel", row != null ? trimToEmpty(row.getDefaultReasoningModel()) : "");
        out.put("defaultFastModel", row != null ? trimToEmpty(row.getDefaultFastModel()) : "");
        out.put("defaultEmbeddingModel", row != null ? trimToEmpty(row.getDefaultEmbeddingModel()) : "");

        out.put("rateLimitPerMin", row != null && row.getRateLimitPerMin() != null ? row.getRateLimitPerMin() : 20);
        out.put("desensitizeEnabled", row == null || !Integer.valueOf(0).equals(row.getDesensitizeEnabled()));
        out.put("desensitizeRules", desensitizer.parseRules(row != null ? row.getDesensitizeRulesJson() : null));
        out.put("debugLogSnapshot", row != null && Integer.valueOf(1).equals(row.getDebugLogSnapshot()));
        out.put("logRetentionDays", row != null && row.getLogRetentionDays() != null ? row.getLogRetentionDays() : 30);

        out.put("remark", row != null ? trimToEmpty(row.getRemark()) : "");
        out.put("updateBy", row != null ? trimToEmpty(row.getUpdateBy()) : "");
        out.put("updateTime", row != null ? row.getUpdateTime() : null);
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public Map<String, Object> saveConfig(Map<String, Object> body, String operator) {
        if (body == null) {
            throw AiException.badRequest("配置参数不能为空");
        }
        AiGatewayConfig existing = getActiveEntity();
        String rawBaseUrl = strVal(body.get("baseUrl"));
        String normalizedUrl = rawBaseUrl.isEmpty() ? "" : urlValidator.validateAndNormalizeBaseUrl(rawBaseUrl);

        String gatewayName = strVal(body.get("gatewayName"));
        if (gatewayName.isEmpty()) {
            gatewayName = "Magpie Gateway";
        }
        if (gatewayName.length() > 100) {
            throw AiException.badRequest("网关名称不能超过 100 个字符");
        }

        boolean wantEnabled = boolVal(body.get("enabled"), false);
        int effectiveEnabled = (wantEnabled && !normalizedUrl.isEmpty()) ? 1 : 0;

        int timeout = clampInt(intVal(body.get("timeoutSeconds"), 60), 5, 600);
        int maxConc = clampInt(intVal(body.get("maxConcurrency"), 8), 1, 128);
        int batchConc = clampInt(intVal(body.get("batchMaxConcurrency"), 3), 1, 64);
        int rateLimit = clampInt(intVal(body.get("rateLimitPerMin"), 20), 0, 6000);
        int retentionDays = clampInt(intVal(body.get("logRetentionDays"), 30), 1, 365);

        String apiKeyEnc = existing != null ? trimToEmpty(existing.getApiKeyEnc()) : "";
        boolean clearApiKey = boolVal(body.get("clearApiKey"), false);
        String newApiKey = strVal(body.get("apiKey"));
        if (clearApiKey) {
            apiKeyEnc = "";
        } else if (!newApiKey.isEmpty()) {
            if (newApiKey.length() > 512) {
                throw AiException.badRequest("网关 API Key 长度不能超过 512 个字符");
            }
            apiKeyEnc = secretCrypto.encrypt(newApiKey);
        }

        String headersEnc = existing != null ? trimToEmpty(existing.getCustomHeadersEnc()) : "";
        if (body.containsKey("customHeaders")) {
            Map<String, String> cleanHeaders = parseIncomingHeaders(body.get("customHeaders"));
            headersEnc = encryptHeadersMap(cleanHeaders);
        }

        String rulesJson = existing != null ? trimToEmpty(existing.getDesensitizeRulesJson()) : "";
        if (body.get("desensitizeRules") instanceof Map) {
            try {
                rulesJson = objectMapper.writeValueAsString(body.get("desensitizeRules"));
            } catch (Exception ex) {
                throw AiException.badRequest("脱敏规则 JSON 格式错误");
            }
        }

        String remark = strVal(body.get("remark"));
        if (remark.length() > 500) {
            throw AiException.badRequest("备注不能超过 500 个字符");
        }

        AiGatewayConfig entity = existing != null ? existing : new AiGatewayConfig();
        entity.setConfigKey(AiGatewayConfig.DEFAULT_CONFIG_KEY);
        entity.setEnabled(effectiveEnabled);
        entity.setGatewayName(gatewayName);
        entity.setBaseUrl(normalizedUrl);
        entity.setApiKeyEnc(apiKeyEnc);
        entity.setProtocolType("OPENAI_CHAT");
        entity.setCustomHeadersEnc(headersEnc);
        entity.setTimeoutSeconds(timeout);
        entity.setMaxConcurrency(maxConc);
        entity.setBatchMaxConcurrency(batchConc);
        entity.setSkipSslVerify(boolVal(body.get("skipSslVerify"), false) ? 1 : 0);

        entity.setDefaultTextModel(strVal(body.get("defaultTextModel")));
        entity.setDefaultVisionModel(strVal(body.get("defaultVisionModel")));
        entity.setDefaultReasoningModel(strVal(body.get("defaultReasoningModel")));
        entity.setDefaultFastModel(strVal(body.get("defaultFastModel")));
        entity.setDefaultEmbeddingModel(strVal(body.get("defaultEmbeddingModel")));

        entity.setRateLimitPerMin(rateLimit);
        entity.setDesensitizeEnabled(boolVal(body.get("desensitizeEnabled"), true) ? 1 : 0);
        entity.setDesensitizeRulesJson(rulesJson);
        entity.setDebugLogSnapshot(boolVal(body.get("debugLogSnapshot"), false) ? 1 : 0);
        entity.setLogRetentionDays(retentionDays);
        entity.setRemark(remark);
        entity.setUpdateBy(trimToEmpty(operator));
        entity.setUpdateTime(new Date());

        if (existing == null) {
            entity.setDelFlag("0");
            entity.setDelToken(0L);
            configMapper.insert(entity);
        } else {
            configMapper.updateById(entity);
        }

        gatewayClient.updateConcurrencyLimits(maxConc, batchConc);
        invalidateCache();
        return getAdminConfigView();
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> clearConfig(String operator) {
        AiGatewayConfig existing = getActiveEntity();
        if (existing != null && existing.getId() != null) {
            existing.setUpdateBy(trimToEmpty(operator));
            existing.setUpdateTime(new Date());
            configMapper.updateById(existing);
            configMapper.deleteById(existing.getId());
        }
        invalidateCache();
        return getAdminConfigView();
    }

    @Transactional(rollbackFor = Exception.class)
    public void clearDeletedDefaultModels(Set<String> deletedModelIds, String operator) {
        if (deletedModelIds == null || deletedModelIds.isEmpty()) {
            return;
        }
        AiGatewayConfig existing = getActiveEntity();
        if (existing == null || existing.getId() == null) {
            return;
        }
        boolean changed = false;
        if (deletedModelIds.contains(trimToEmpty(existing.getDefaultTextModel()))) {
            existing.setDefaultTextModel("");
            changed = true;
        }
        if (deletedModelIds.contains(trimToEmpty(existing.getDefaultVisionModel()))) {
            existing.setDefaultVisionModel("");
            changed = true;
        }
        if (deletedModelIds.contains(trimToEmpty(existing.getDefaultReasoningModel()))) {
            existing.setDefaultReasoningModel("");
            changed = true;
        }
        if (deletedModelIds.contains(trimToEmpty(existing.getDefaultFastModel()))) {
            existing.setDefaultFastModel("");
            changed = true;
        }
        if (deletedModelIds.contains(trimToEmpty(existing.getDefaultEmbeddingModel()))) {
            existing.setDefaultEmbeddingModel("");
            changed = true;
        }
        if (changed) {
            existing.setUpdateBy(trimToEmpty(operator));
            existing.setUpdateTime(new Date());
            configMapper.updateById(existing);
            invalidateCache();
        }
    }

    public ResolvedGatewayCredentials resolveCredentials(Map<String, Object> transientOverrides) {
        AiGatewayConfig saved = getActiveEntity();
        String baseUrl = saved != null ? trimToEmpty(saved.getBaseUrl()) : "";
        String apiKey = "";
        Map<String, String> headers = new LinkedHashMap<>();
        int timeout = saved != null && saved.getTimeoutSeconds() != null ? saved.getTimeoutSeconds() : 60;
        boolean skipSsl = saved != null && Integer.valueOf(1).equals(saved.getSkipSslVerify());

        if (saved != null) {
            try {
                apiKey = secretCrypto.decrypt(saved.getApiKeyEnc());
                headers.putAll(decryptHeadersMap(saved.getCustomHeadersEnc()));
            } catch (AiSecretCrypto.DecryptFailedException ex) {
                boolean overriddenKey = transientOverrides != null && !strVal(transientOverrides.get("apiKey")).isEmpty();
                if (!overriddenKey) {
                    throw AiException.badRequest(ex.getMessage());
                }
            }
        }

        if (transientOverrides != null) {
            String ovUrl = strVal(transientOverrides.get("baseUrl"));
            if (!ovUrl.isEmpty()) {
                baseUrl = ovUrl;
            }
            String ovKey = strVal(transientOverrides.get("apiKey"));
            if (!ovKey.isEmpty()) {
                apiKey = ovKey;
            }
            if (transientOverrides.containsKey("customHeaders")) {
                headers = parseIncomingHeaders(transientOverrides.get("customHeaders"));
            }
            if (transientOverrides.get("timeoutSeconds") != null) {
                timeout = clampInt(intVal(transientOverrides.get("timeoutSeconds"), timeout), 5, 600);
            }
            if (transientOverrides.get("skipSslVerify") != null) {
                skipSsl = boolVal(transientOverrides.get("skipSslVerify"), skipSsl);
            }
        }

        String normalized = urlValidator.validateAndNormalizeBaseUrl(baseUrl);
        ResolvedGatewayCredentials creds = new ResolvedGatewayCredentials();
        creds.setBaseUrl(normalized);
        creds.setApiKey(apiKey);
        creds.setCustomHeaders(headers);
        creds.setTimeoutSeconds(timeout);
        creds.setSkipSslVerify(skipSsl);
        return creds;
    }

    public Map<String, Object> testGatewayConnectivity(Map<String, Object> transientOverrides) {
        ResolvedGatewayCredentials creds = resolveCredentials(transientOverrides);
        long start = System.currentTimeMillis();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("baseUrl", creds.getBaseUrl());
        try {
            List<AiGatewayClient.RemoteModelItem> models = gatewayClient.fetchModels(
                    creds.getBaseUrl(),
                    creds.getApiKey(),
                    creds.getCustomHeaders(),
                    Math.min(creds.getTimeoutSeconds(), 30),
                    creds.isSkipSslVerify()
            );
            long latency = System.currentTimeMillis() - start;
            res.put("ok", true);
            res.put("latencyMs", latency);
            res.put("modelCount", models.size());
            List<String> sample = new ArrayList<>();
            for (int i = 0; i < Math.min(8, models.size()); i++) {
                sample.add(models.get(i).getId());
            }
            res.put("sampleModels", sample);
            res.put("message", "网关连通成功，共发现 " + models.size() + " 个可用模型（耗时 " + latency + " ms）");
        } catch (Exception ex) {
            long latency = System.currentTimeMillis() - start;
            res.put("ok", false);
            res.put("latencyMs", latency);
            res.put("modelCount", 0);
            res.put("sampleModels", Collections.emptyList());
            res.put("message", ex.getMessage());
        }
        return res;
    }

    public String encryptHeadersMap(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) {
            return "";
        }
        try {
            return secretCrypto.encrypt(objectMapper.writeValueAsString(headers));
        } catch (Exception ex) {
            throw AiException.badRequest("自定义请求头序列化失败: " + ex.getMessage());
        }
    }

    public Map<String, String> decryptHeadersMap(String enc) {
        if (enc == null || enc.trim().isEmpty()) {
            return new LinkedHashMap<>();
        }
        String plain = secretCrypto.decrypt(enc);
        if (plain.isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, String> map = objectMapper.readValue(plain, STR_MAP_TYPE);
            return map != null ? new LinkedHashMap<>(map) : new LinkedHashMap<String, String>();
        } catch (Exception ex) {
            return new LinkedHashMap<>();
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, String> parseIncomingHeaders(Object raw) {
        Map<String, String> clean = new LinkedHashMap<>();
        if (raw == null) {
            return clean;
        }
        if (raw instanceof Map) {
            for (Map.Entry<Object, Object> e : ((Map<Object, Object>) raw).entrySet()) {
                putValidatedHeader(clean, e.getKey(), e.getValue());
            }
        } else if (raw instanceof List) {
            for (Object item : (List<Object>) raw) {
                if (item instanceof Map) {
                    Map<Object, Object> m = (Map<Object, Object>) item;
                    putValidatedHeader(clean, m.get("key"), m.get("value"));
                }
            }
        }
        return clean;
    }

    private void putValidatedHeader(Map<String, String> target, Object kObj, Object vObj) {
        String k = kObj != null ? String.valueOf(kObj).trim() : "";
        String v = vObj != null ? String.valueOf(vObj).trim() : "";
        if (k.isEmpty()) {
            return;
        }
        if (k.contains("\r") || k.contains("\n") || v.contains("\r") || v.contains("\n")) {
            throw AiException.badRequest("自定义请求头不能包含换行符");
        }
        if ("authorization".equalsIgnoreCase(k) || "host".equalsIgnoreCase(k) || "content-length".equalsIgnoreCase(k)) {
            throw AiException.badRequest("禁止在自定义请求头中覆盖系统保留头 [" + k + "]");
        }
        target.put(k, v);
    }

    private String trimToEmpty(String s) { return s == null ? "" : s.trim(); }
    private String strVal(Object o) { return o == null ? "" : String.valueOf(o).trim(); }
    private boolean boolVal(Object o, boolean def) {
        if (o == null) return def;
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof Number) return ((Number) o).intValue() != 0;
        String s = String.valueOf(o).trim();
        return "true".equalsIgnoreCase(s) || "1".equals(s);
    }
    private int intVal(Object o, int def) {
        if (o == null) return def;
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.parseInt(String.valueOf(o).trim()); } catch (Exception ex) { return def; }
    }
    private int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
