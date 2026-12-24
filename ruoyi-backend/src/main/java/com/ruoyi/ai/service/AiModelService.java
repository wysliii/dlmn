package com.ruoyi.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiException;
import com.ruoyi.ai.client.AiCapabilityInferrer;
import com.ruoyi.ai.client.AiGatewayClient;
import com.ruoyi.ai.domain.AiModel;
import com.ruoyi.ai.mapper.AiModelMapper;
import com.ruoyi.ai.security.AiSecretCrypto;
import com.ruoyi.ai.security.AiUrlValidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * AI 模型目录管理服务（自动拉取 /models、下线标记 MISSING、能力与思考参数维护）。
 */
@Service
public class AiModelService {

    private static final Set<String> VALID_MODEL_TYPES = new HashSet<>(
            Arrays.asList("CHAT", "VISION", "REASONING", "EMBEDDING", "RERANK"));
    private static final Set<String> VALID_CAPABILITIES = new HashSet<>(
            Arrays.asList("TEXT", "VISION", "REASONING", "TOOL_CALL", "JSON_MODE", "EMBEDDING", "RERANK"));
    private static final Set<String> VALID_ADAPTERS = new HashSet<>(
            Arrays.asList("AUTO", "OPENAI_REASONING_EFFORT", "DEEPSEEK_QWEN", "EXTRA_BODY", "NONE"));
    private static final Set<String> VALID_EFFORTS = new HashSet<>(
            Arrays.asList("none", "minimal", "low", "medium", "high"));

    private static final TypeReference<List<String>> STR_LIST_TYPE = new TypeReference<List<String>>() {};
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<Map<String, Object>>() {};

    private final AiModelMapper modelMapper;
    private final AiConfigService configService;
    private final AiGatewayClient gatewayClient;
    private final AiCapabilityInferrer capabilityInferrer;
    private final AiUrlValidator urlValidator;
    private final ObjectMapper objectMapper;

    public AiModelService(
            AiModelMapper modelMapper,
            AiConfigService configService,
            AiGatewayClient gatewayClient,
            AiCapabilityInferrer capabilityInferrer,
            AiUrlValidator urlValidator,
            ObjectMapper objectMapper) {
        this.modelMapper = modelMapper;
        this.configService = configService;
        this.gatewayClient = gatewayClient;
        this.capabilityInferrer = capabilityInferrer;
        this.urlValidator = urlValidator;
        this.objectMapper = objectMapper;
    }

    public List<Map<String, Object>> listModelViews(String keyword, String modelType, String capability, Boolean enabledOnly) {
        LambdaQueryWrapper<AiModel> qw = new LambdaQueryWrapper<AiModel>()
                .orderByAsc(AiModel::getSortOrder, AiModel::getModelId);
        if (modelType != null && !modelType.trim().isEmpty()) {
            qw.eq(AiModel::getModelType, modelType.trim().toUpperCase(Locale.ROOT));
        }
        if (Boolean.TRUE.equals(enabledOnly)) {
            qw.eq(AiModel::getEnabled, 1);
        }
        List<AiModel> rows = modelMapper.selectList(qw);
        String kw = keyword != null ? keyword.trim().toLowerCase(Locale.ROOT) : "";
        String capFilter = capability != null ? capability.trim().toUpperCase(Locale.ROOT) : "";

        List<Map<String, Object>> out = new ArrayList<>();
        for (AiModel m : rows) {
            List<String> caps = parseCapabilities(m.getCapabilitiesJson());
            if (!kw.isEmpty()) {
                String hay = (trim(m.getModelId()) + " " + trim(m.getDisplayName()) + " " + trim(m.getProviderHint())).toLowerCase(Locale.ROOT);
                if (!hay.contains(kw)) {
                    continue;
                }
            }
            if (!capFilter.isEmpty() && !caps.contains(capFilter)) {
                continue;
            }
            out.add(toModelView(m, caps));
        }
        return out;
    }

    public AiModel findByIdOrThrow(Long id) {
        AiModel m = modelMapper.selectById(id);
        if (m == null) {
            throw AiException.badRequest("未找到指定的模型记录");
        }
        return m;
    }

    public AiModel findByModelId(String modelId) {
        if (modelId == null || modelId.trim().isEmpty()) {
            return null;
        }
        return modelMapper.selectOne(new LambdaQueryWrapper<AiModel>()
                .eq(AiModel::getModelId, modelId.trim())
                .last("LIMIT 1"));
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> syncModelsFromGateway(String operator) {
        return syncModelsFromGateway(operator, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> syncModelsFromGateway(String operator, boolean replaceMissing) {
        AiConfigService.ResolvedGatewayCredentials creds = configService.resolveCredentials(null);
        List<AiGatewayClient.RemoteModelItem> remoteModels = gatewayClient.fetchModels(
                creds.getBaseUrl(),
                creds.getApiKey(),
                creds.getCustomHeaders(),
                creds.getTimeoutSeconds(),
                creds.isSkipSslVerify()
        );

        List<AiModel> existingList = modelMapper.selectList(new LambdaQueryWrapper<AiModel>());
        Map<String, AiModel> existingById = new HashMap<>();
        for (AiModel m : existingList) {
            existingById.put(m.getModelId(), m);
        }

        Set<String> remoteIds = new LinkedHashSet<>();
        int addedCount = 0;
        int reactivatedCount = 0;
        int keptCount = 0;
        Date now = new Date();
        int nextOrder = existingList.size() * 10 + 10;

        for (AiGatewayClient.RemoteModelItem item : remoteModels) {
            String mid = item.getId();
            if (mid == null || mid.trim().isEmpty() || !remoteIds.add(mid.trim())) {
                continue;
            }
            mid = mid.trim();
            AiModel exist = existingById.get(mid);
            if (exist == null) {
                AiCapabilityInferrer.InferenceResult inf = capabilityInferrer.infer(mid, item.getOwnedBy());
                AiModel entity = new AiModel();
                entity.setModelId(mid);
                entity.setDisplayName(mid);
                entity.setProviderHint(inf.getProviderHint());
                entity.setSource("SYNCED");
                entity.setSyncStatus("ACTIVE");
                entity.setEnabled(1);
                entity.setSortOrder(nextOrder);
                nextOrder += 10;
                entity.setModelType(inf.getModelType());
                entity.setCapabilitiesJson(writeJsonQuietly(inf.getCapabilities(), "[\"TEXT\"]"));
                entity.setCapabilityLocked(0);
                entity.setProtocolType("INHERIT");
                entity.setCustomEndpointPath("");
                entity.setContextWindow(inf.getContextWindow());
                entity.setMaxOutputTokens(inf.getMaxOutputTokens());
                entity.setThinkingEnabled(inf.isThinkingEnabled() ? 1 : 0);
                entity.setThinkingAdapter(inf.getThinkingAdapter());
                entity.setReasoningEffort("medium");
                entity.setTemperature(new BigDecimal("0.30"));
                entity.setStreamEnabled(1);
                entity.setUpdateBy(trim(operator));
                entity.setUpdateTime(now);
                entity.setDelFlag("0");
                entity.setDelToken(0L);
                modelMapper.insert(entity);
                addedCount++;
            } else {
                if ("MISSING".equalsIgnoreCase(exist.getSyncStatus())) {
                    exist.setSyncStatus("ACTIVE");
                    exist.setUpdateBy(trim(operator));
                    exist.setUpdateTime(now);
                    modelMapper.updateById(exist);
                    reactivatedCount++;
                } else {
                    keptCount++;
                }
            }
        }

        // 处理不在当前网关列表中的旧 SYNCED 模型：覆盖模式直接删除，默认模式标记 MISSING
        int markedMissingCount = 0;
        int deletedCount = 0;
        Set<String> deletedModelIds = new LinkedHashSet<>();
        for (AiModel exist : existingList) {
            if ("SYNCED".equalsIgnoreCase(exist.getSource())
                    && !remoteIds.contains(exist.getModelId())) {
                if (replaceMissing) {
                    exist.setUpdateBy(trim(operator));
                    exist.setUpdateTime(now);
                    modelMapper.updateById(exist);
                    modelMapper.deleteById(exist.getId());
                    deletedModelIds.add(exist.getModelId());
                    deletedCount++;
                } else if (!"MISSING".equalsIgnoreCase(exist.getSyncStatus())) {
                    exist.setSyncStatus("MISSING");
                    exist.setUpdateBy(trim(operator));
                    exist.setUpdateTime(now);
                    modelMapper.updateById(exist);
                    markedMissingCount++;
                }
            }
        }
        if (!deletedModelIds.isEmpty()) {
            configService.clearDeletedDefaultModels(deletedModelIds, operator);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("remoteCount", remoteIds.size());
        summary.put("addedCount", addedCount);
        summary.put("reactivatedCount", reactivatedCount);
        summary.put("keptCount", keptCount);
        summary.put("markedMissingCount", markedMissingCount);
        summary.put("deletedCount", deletedCount);
        summary.put("replaceMissing", replaceMissing);
        summary.put("models", listModelViews(null, null, null, null));
        return summary;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createManualModel(Map<String, Object> body, String operator) {
        String modelId = strVal(body.get("modelId"));
        if (modelId.isEmpty() || modelId.length() > 160) {
            throw AiException.badRequest("模型 ID 不能为空且不能超过 160 个字符");
        }
        if (findByModelId(modelId) != null) {
            throw AiException.badRequest("模型 ID [" + modelId + "] 已存在");
        }
        AiCapabilityInferrer.InferenceResult inf = capabilityInferrer.infer(modelId, "");
        AiModel entity = new AiModel();
        entity.setModelId(modelId);
        entity.setDisplayName(strVal(body.get("displayName")).isEmpty() ? modelId : strVal(body.get("displayName")));
        entity.setProviderHint(strVal(body.get("providerHint")).isEmpty() ? inf.getProviderHint() : strVal(body.get("providerHint")));
        entity.setSource("MANUAL");
        entity.setSyncStatus("ACTIVE");
        entity.setEnabled(boolVal(body.get("enabled"), true) ? 1 : 0);
        entity.setModelType(inf.getModelType());
        entity.setCapabilitiesJson(writeJsonQuietly(inf.getCapabilities(), "[\"TEXT\"]"));
        entity.setCapabilityLocked(0);
        entity.setContextWindow(inf.getContextWindow());
        entity.setMaxOutputTokens(inf.getMaxOutputTokens());
        entity.setThinkingEnabled(inf.isThinkingEnabled() ? 1 : 0);
        entity.setThinkingAdapter(inf.getThinkingAdapter());
        applyEditableFields(entity, body, operator, true);
        entity.setDelFlag("0");
        entity.setDelToken(0L);
        modelMapper.insert(entity);
        return toModelView(entity, parseCapabilities(entity.getCapabilitiesJson()));
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> updateModel(Long id, Map<String, Object> body, String operator) {
        AiModel entity = findByIdOrThrow(id);
        applyEditableFields(entity, body, operator, false);
        modelMapper.updateById(entity);
        return toModelView(entity, parseCapabilities(entity.getCapabilitiesJson()));
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteModel(Long id, String operator) {
        AiModel entity = findByIdOrThrow(id);
        entity.setUpdateBy(trim(operator));
        entity.setUpdateTime(new Date());
        modelMapper.updateById(entity);
        modelMapper.deleteById(id);
        configService.clearDeletedDefaultModels(Collections.singleton(entity.getModelId()), operator);
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchDeleteModels(List<Long> ids, String operator) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        Date now = new Date();
        Set<String> deletedModelIds = new LinkedHashSet<>();
        for (Long id : ids) {
            AiModel m = modelMapper.selectById(id);
            if (m != null) {
                m.setUpdateBy(trim(operator));
                m.setUpdateTime(now);
                modelMapper.updateById(m);
                modelMapper.deleteById(id);
                deletedModelIds.add(m.getModelId());
                deleted++;
            }
        }
        if (!deletedModelIds.isEmpty()) {
            configService.clearDeletedDefaultModels(deletedModelIds, operator);
        }
        return deleted;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> cleanupModels(String scope, String operator) {
        String normalized = (scope == null || scope.trim().isEmpty())
                ? "MISSING"
                : scope.trim().toUpperCase(Locale.ROOT);
        LambdaQueryWrapper<AiModel> qw = new LambdaQueryWrapper<>();
        if ("MISSING".equals(normalized)) {
            qw.eq(AiModel::getSyncStatus, "MISSING");
        } else if ("SYNCED".equals(normalized)) {
            qw.eq(AiModel::getSource, "SYNCED");
        } else if (!"ALL".equals(normalized)) {
            throw AiException.badRequest("不支持的模型清理范围: " + normalized + "（支持 MISSING / SYNCED / ALL）");
        }

        List<AiModel> targets = modelMapper.selectList(qw);
        Date now = new Date();
        Set<String> deletedModelIds = new LinkedHashSet<>();
        for (AiModel m : targets) {
            m.setUpdateBy(trim(operator));
            m.setUpdateTime(now);
            modelMapper.updateById(m);
            modelMapper.deleteById(m.getId());
            deletedModelIds.add(m.getModelId());
        }
        if (!deletedModelIds.isEmpty()) {
            configService.clearDeletedDefaultModels(deletedModelIds, operator);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("scope", normalized);
        res.put("deletedCount", targets.size());
        res.put("models", listModelViews(null, null, null, null));
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchUpdateEnabled(List<Long> ids, boolean enabled, String operator) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        int updated = 0;
        Date now = new Date();
        for (Long id : ids) {
            AiModel m = modelMapper.selectById(id);
            if (m != null) {
                m.setEnabled(enabled ? 1 : 0);
                m.setUpdateBy(trim(operator));
                m.setUpdateTime(now);
                modelMapper.updateById(m);
                updated++;
            }
        }
        return updated;
    }

    public Map<String, String> resolveModelHeaders(AiModel model) {
        if (model == null || trim(model.getCustomHeadersEnc()).isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            return configService.decryptHeadersMap(model.getCustomHeadersEnc());
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }

    public List<String> parseCapabilities(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.singletonList("TEXT");
        }
        try {
            List<String> list = objectMapper.readValue(json, STR_LIST_TYPE);
            return list != null && !list.isEmpty() ? list : Collections.singletonList("TEXT");
        } catch (Exception ex) {
            return Collections.singletonList("TEXT");
        }
    }

    public Map<String, Object> toModelView(AiModel m, List<String> caps) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", m.getId());
        v.put("modelId", m.getModelId());
        v.put("displayName", trim(m.getDisplayName()).isEmpty() ? m.getModelId() : m.getDisplayName());
        v.put("providerHint", trim(m.getProviderHint()));
        v.put("source", trim(m.getSource()));
        v.put("syncStatus", trim(m.getSyncStatus()).isEmpty() ? "ACTIVE" : m.getSyncStatus());
        v.put("enabled", Integer.valueOf(1).equals(m.getEnabled()));
        v.put("sortOrder", m.getSortOrder() != null ? m.getSortOrder() : 100);
        v.put("modelType", trim(m.getModelType()));
        v.put("capabilities", caps);
        v.put("capabilityLocked", Integer.valueOf(1).equals(m.getCapabilityLocked()));
        v.put("protocolType", trim(m.getProtocolType()).isEmpty() ? "INHERIT" : m.getProtocolType());
        v.put("customEndpointPath", trim(m.getCustomEndpointPath()));
        v.put("contextWindow", m.getContextWindow());
        v.put("maxOutputTokens", m.getMaxOutputTokens());
        v.put("thinkingEnabled", Integer.valueOf(1).equals(m.getThinkingEnabled()));
        v.put("thinkingAdapter", trim(m.getThinkingAdapter()).isEmpty() ? "AUTO" : m.getThinkingAdapter());
        v.put("reasoningEffort", trim(m.getReasoningEffort()).isEmpty() ? "medium" : m.getReasoningEffort());
        v.put("thinkingBudgetTokens", m.getThinkingBudgetTokens());
        v.put("temperature", m.getTemperature() != null ? m.getTemperature().doubleValue() : null);
        v.put("topP", m.getTopP() != null ? m.getTopP().doubleValue() : null);
        v.put("frequencyPenalty", m.getFrequencyPenalty() != null ? m.getFrequencyPenalty().doubleValue() : null);
        v.put("presencePenalty", m.getPresencePenalty() != null ? m.getPresencePenalty().doubleValue() : null);
        v.put("streamEnabled", !Integer.valueOf(0).equals(m.getStreamEnabled()));
        v.put("extraBodyJson", trim(m.getExtraBodyJson()));

        List<Map<String, String>> maskedHeaders = new ArrayList<>();
        try {
            Map<String, String> dec = configService.decryptHeadersMap(m.getCustomHeadersEnc());
            for (Map.Entry<String, String> e : dec.entrySet()) {
                Map<String, String> h = new LinkedHashMap<>();
                h.put("key", e.getKey());
                h.put("valueMasked", AiSecretCrypto.maskSecret(e.getValue()));
                maskedHeaders.add(h);
            }
        } catch (Exception ignored) {}
        v.put("customHeadersMasked", maskedHeaders);
        v.put("hasCustomHeaders", !maskedHeaders.isEmpty());

        v.put("lastTestStatus", trim(m.getLastTestStatus()));
        v.put("lastTestTtftMs", m.getLastTestTtftMs());
        v.put("lastTestLatencyMs", m.getLastTestLatencyMs());
        v.put("lastTestTime", m.getLastTestTime());
        v.put("lastTestMessage", trim(m.getLastTestMessage()));
        v.put("lastProbe", parseJsonMapQuietly(m.getLastProbeJson()));
        v.put("remark", trim(m.getRemark()));
        v.put("updateBy", trim(m.getUpdateBy()));
        v.put("updateTime", m.getUpdateTime());
        return v;
    }

    @SuppressWarnings("unchecked")
    private void applyEditableFields(AiModel entity, Map<String, Object> body, String operator, boolean isCreate) {
        if (body.containsKey("displayName")) {
            String dn = strVal(body.get("displayName"));
            entity.setDisplayName(dn.isEmpty() ? entity.getModelId() : dn);
        }
        if (body.containsKey("providerHint")) {
            String ph = strVal(body.get("providerHint"));
            if (!ph.isEmpty()) entity.setProviderHint(ph.toLowerCase(Locale.ROOT));
        }
        if (body.containsKey("enabled")) {
            entity.setEnabled(boolVal(body.get("enabled"), true) ? 1 : 0);
        }
        if (body.containsKey("sortOrder")) {
            entity.setSortOrder(intVal(body.get("sortOrder"), 100));
        }
        if (body.containsKey("modelType")) {
            String mt = strVal(body.get("modelType")).toUpperCase(Locale.ROOT);
            if (!VALID_MODEL_TYPES.contains(mt)) {
                throw AiException.badRequest("不支持的模型主类型: " + mt);
            }
            entity.setModelType(mt);
        }
        if (body.get("capabilities") instanceof List) {
            Set<String> cleanCaps = new LinkedHashSet<>();
            for (Object item : (List<Object>) body.get("capabilities")) {
                String c = item != null ? String.valueOf(item).trim().toUpperCase(Locale.ROOT) : "";
                if (VALID_CAPABILITIES.contains(c)) {
                    cleanCaps.add(c);
                }
            }
            if (cleanCaps.isEmpty()) {
                cleanCaps.add("TEXT");
            }
            entity.setCapabilitiesJson(writeJsonQuietly(new ArrayList<String>(cleanCaps), "[\"TEXT\"]"));
        }
        if (body.containsKey("capabilityLocked")) {
            entity.setCapabilityLocked(boolVal(body.get("capabilityLocked"), false) ? 1 : 0);
        }
        if (body.containsKey("customEndpointPath")) {
            entity.setCustomEndpointPath(urlValidator.validateCustomEndpointPath(strVal(body.get("customEndpointPath"))));
        }
        if (body.containsKey("contextWindow")) {
            Integer cw = nullableInt(body.get("contextWindow"));
            entity.setContextWindow(cw != null && cw > 0 ? cw : 128000);
        }
        if (body.containsKey("maxOutputTokens")) {
            Integer mo = nullableInt(body.get("maxOutputTokens"));
            entity.setMaxOutputTokens(mo != null && mo > 0 ? mo : 4096);
        }
        if (body.containsKey("thinkingEnabled")) {
            entity.setThinkingEnabled(boolVal(body.get("thinkingEnabled"), false) ? 1 : 0);
        }
        if (body.containsKey("thinkingAdapter")) {
            String ta = strVal(body.get("thinkingAdapter")).toUpperCase(Locale.ROOT);
            if (!VALID_ADAPTERS.contains(ta)) {
                throw AiException.badRequest("不支持的思考适配模式: " + ta);
            }
            entity.setThinkingAdapter(ta);
        }
        if (body.containsKey("reasoningEffort")) {
            String re = strVal(body.get("reasoningEffort")).toLowerCase(Locale.ROOT);
            if (!re.isEmpty() && !VALID_EFFORTS.contains(re)) {
                throw AiException.badRequest("不支持的思考强度: " + re);
            }
            entity.setReasoningEffort(re.isEmpty() ? "medium" : re);
        }
        if (body.containsKey("thinkingBudgetTokens")) {
            Integer tb = nullableInt(body.get("thinkingBudgetTokens"));
            entity.setThinkingBudgetTokens(tb != null && tb > 0 ? tb : null);
        }
        if (body.containsKey("temperature")) {
            entity.setTemperature(nullableDecimal(body.get("temperature"), 0.0, 2.0));
        }
        if (body.containsKey("topP")) {
            entity.setTopP(nullableDecimal(body.get("topP"), 0.0, 1.0));
        }
        if (body.containsKey("frequencyPenalty")) {
            entity.setFrequencyPenalty(nullableDecimal(body.get("frequencyPenalty"), -2.0, 2.0));
        }
        if (body.containsKey("presencePenalty")) {
            entity.setPresencePenalty(nullableDecimal(body.get("presencePenalty"), -2.0, 2.0));
        }
        if (body.containsKey("streamEnabled")) {
            entity.setStreamEnabled(boolVal(body.get("streamEnabled"), true) ? 1 : 0);
        }
        if (body.containsKey("extraBodyJson")) {
            String eb = strVal(body.get("extraBodyJson"));
            if (!eb.isEmpty()) {
                try {
                    Map<String, Object> parsed = objectMapper.readValue(eb, MAP_TYPE);
                    entity.setExtraBodyJson(objectMapper.writeValueAsString(parsed));
                } catch (Exception ex) {
                    throw AiException.badRequest("extra_body 必须是合法的 JSON 对象: " + ex.getMessage());
                }
            } else {
                entity.setExtraBodyJson("");
            }
        }
        if (body.containsKey("customHeaders")) {
            Map<String, String> headers = configService.parseIncomingHeaders(body.get("customHeaders"));
            entity.setCustomHeadersEnc(configService.encryptHeadersMap(headers));
        }
        if (body.containsKey("remark")) {
            String rk = strVal(body.get("remark"));
            if (rk.length() > 500) {
                throw AiException.badRequest("备注不能超过 500 个字符");
            }
            entity.setRemark(rk);
        }
        entity.setUpdateBy(trim(operator));
        entity.setUpdateTime(new Date());
    }

    private Map<String, Object> parseJsonMapQuietly(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }

    private String writeJsonQuietly(Object obj, String fallback) {
        try { return objectMapper.writeValueAsString(obj); } catch (Exception ex) { return fallback; }
    }
    private String trim(String s) { return s == null ? "" : s.trim(); }
    private String strVal(Object o) { return o == null ? "" : String.valueOf(o).trim(); }
    private boolean boolVal(Object o, boolean def) {
        if (o == null) return def;
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof Number) return ((Number) o).intValue() != 0;
        String s = String.valueOf(o).trim();
        return "true".equalsIgnoreCase(s) || "1".equals(s);
    }
    private int intVal(Object o, int def) {
        Integer n = nullableInt(o);
        return n != null ? n : def;
    }
    private Integer nullableInt(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            String s = String.valueOf(o).trim();
            return s.isEmpty() ? null : Integer.parseInt(s);
        } catch (Exception ex) {
            return null;
        }
    }
    private BigDecimal nullableDecimal(Object o, double min, double max) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        if (s.isEmpty()) return null;
        try {
            double v = Double.parseDouble(s);
            if (v < min || v > max) {
                throw AiException.badRequest("采样参数超出有效范围 [" + min + ", " + max + "]");
            }
            return BigDecimal.valueOf(v);
        } catch (AiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw AiException.badRequest("采样参数格式不合法: " + s);
        }
    }
}
