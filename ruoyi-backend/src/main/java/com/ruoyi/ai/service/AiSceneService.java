package com.ruoyi.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiException;
import com.ruoyi.ai.api.AiPromptGuard;
import com.ruoyi.ai.client.AiThinkingParamMapper;
import com.ruoyi.ai.domain.AiGatewayConfig;
import com.ruoyi.ai.domain.AiModel;
import com.ruoyi.ai.domain.AiScene;
import com.ruoyi.ai.mapper.AiSceneMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 业务场景与两段式 Prompt 管理服务（支持 10 版历史回滚、输出格式段锁定、三层合并生效预览与失效模型告警）。
 */
@Service
public class AiSceneService {

    private static final int MAX_HISTORY_VERSIONS = 10;
    private static final TypeReference<List<Map<String, Object>>> HISTORY_TYPE = new TypeReference<List<Map<String, Object>>>() {};
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<Map<String, Object>>() {};

    private final AiSceneMapper sceneMapper;
    private final AiConfigService configService;
    private final AiModelService modelService;
    private final AiThinkingParamMapper paramMapper;
    private final ObjectMapper objectMapper;

    public AiSceneService(
            AiSceneMapper sceneMapper,
            AiConfigService configService,
            AiModelService modelService,
            AiThinkingParamMapper paramMapper,
            ObjectMapper objectMapper) {
        this.sceneMapper = sceneMapper;
        this.configService = configService;
        this.modelService = modelService;
        this.paramMapper = paramMapper;
        this.objectMapper = objectMapper;
    }

    public AiScene findByCode(String sceneCode) {
        if (sceneCode == null || sceneCode.trim().isEmpty()) {
            return null;
        }
        return sceneMapper.selectOne(new LambdaQueryWrapper<AiScene>()
                .eq(AiScene::getSceneCode, sceneCode.trim().toUpperCase(Locale.ROOT))
                .last("LIMIT 1"));
    }

    public AiScene findByCodeOrThrow(String sceneCode) {
        AiScene s = findByCode(sceneCode);
        if (s == null) {
            throw AiException.badRequest("未找到指定的 AI 业务场景 [" + sceneCode + "]");
        }
        return s;
    }

    public List<Map<String, Object>> listSceneViews() {
        List<AiScene> scenes = sceneMapper.selectList(new LambdaQueryWrapper<AiScene>()
                .orderByAsc(AiScene::getSortOrder, AiScene::getSceneCode));
        AiGatewayConfig gateway = configService.getActiveEntity();
        List<Map<String, Object>> out = new ArrayList<>();
        for (AiScene s : scenes) {
            out.add(toSceneView(s, gateway));
        }
        return out;
    }

    public Map<String, Object> getSceneDetailView(String sceneCode) {
        AiScene scene = findByCodeOrThrow(sceneCode);
        return toSceneView(scene, configService.getActiveEntity());
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> updateScene(String sceneCode, Map<String, Object> body, String operator) {
        AiScene scene = findByCodeOrThrow(sceneCode);
        if (body == null) {
            throw AiException.badRequest("更新内容不能为空");
        }
        Date now = new Date();
        if (body.containsKey("enabled")) {
            scene.setEnabled(boolVal(body.get("enabled"), false) ? 1 : 0);
        }
        if (body.containsKey("modelId")) {
            scene.setModelId(strVal(body.get("modelId")));
        }
        if (body.containsKey("fallbackModelId")) {
            scene.setFallbackModelId(strVal(body.get("fallbackModelId")));
        }
        if (body.containsKey("desensitizeEnabled")) {
            Object d = body.get("desensitizeEnabled");
            if (d == null || "".equals(String.valueOf(d).trim())) {
                scene.setDesensitizeEnabled(null);
            } else {
                scene.setDesensitizeEnabled(boolVal(d, true) ? 1 : 0);
            }
        }
        if (body.containsKey("overrideParams")) {
            Object ov = body.get("overrideParams");
            if (ov == null) {
                scene.setOverrideParamsJson("");
            } else if (ov instanceof Map) {
                try {
                    scene.setOverrideParamsJson(objectMapper.writeValueAsString(ov));
                } catch (Exception ex) {
                    throw AiException.badRequest("参数覆盖配置序列化失败");
                }
            } else if (ov instanceof String) {
                String raw = ((String) ov).trim();
                if (raw.isEmpty()) {
                    scene.setOverrideParamsJson("");
                } else {
                    try {
                        Map<String, Object> parsed = objectMapper.readValue(raw, MAP_TYPE);
                        scene.setOverrideParamsJson(objectMapper.writeValueAsString(parsed));
                    } catch (Exception ex) {
                        throw AiException.badRequest("overrideParamsJson 必须是合法 JSON 对象");
                    }
                }
            }
        }

        // 只允许编辑业务指令段 promptInstruction，禁止覆盖系统锁定的 outputSchemaPrompt / outputSchemaJson
        if (body.containsKey("promptInstruction")) {
            String newPrompt = body.get("promptInstruction") != null ? String.valueOf(body.get("promptInstruction")) : "";
            String oldPrompt = scene.getPromptInstruction() != null ? scene.getPromptInstruction() : "";
            if (!newPrompt.equals(oldPrompt)) {
                pushPromptHistory(scene, oldPrompt, operator, now);
                scene.setPromptInstruction(newPrompt);
                scene.setPromptVersion((scene.getPromptVersion() != null ? scene.getPromptVersion() : 1) + 1);
            }
        }

        scene.setUpdateBy(trim(operator));
        scene.setUpdateTime(now);
        sceneMapper.updateById(scene);
        return toSceneView(scene, configService.getActiveEntity());
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> resetPromptToDefault(String sceneCode, String operator) {
        AiScene scene = findByCodeOrThrow(sceneCode);
        String def = scene.getDefaultPromptInstruction() != null ? scene.getDefaultPromptInstruction() : "";
        String cur = scene.getPromptInstruction() != null ? scene.getPromptInstruction() : "";
        Date now = new Date();
        if (!def.equals(cur)) {
            pushPromptHistory(scene, cur, operator, now);
            scene.setPromptInstruction(def);
            scene.setPromptVersion((scene.getPromptVersion() != null ? scene.getPromptVersion() : 1) + 1);
            scene.setUpdateBy(trim(operator));
            scene.setUpdateTime(now);
            sceneMapper.updateById(scene);
        }
        return toSceneView(scene, configService.getActiveEntity());
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rollbackPrompt(String sceneCode, int targetVersion, String operator) {
        AiScene scene = findByCodeOrThrow(sceneCode);
        List<Map<String, Object>> history = parseHistory(scene.getPromptHistoryJson());
        String foundPrompt = null;
        for (Map<String, Object> item : history) {
            Object v = item.get("version");
            if (v instanceof Number && ((Number) v).intValue() == targetVersion) {
                foundPrompt = item.get("promptInstruction") != null ? String.valueOf(item.get("promptInstruction")) : "";
                break;
            }
        }
        if (foundPrompt == null) {
            throw AiException.badRequest("未找到版本号 v" + targetVersion + " 的历史提示词记录");
        }
        Date now = new Date();
        pushPromptHistory(scene, scene.getPromptInstruction(), operator, now);
        scene.setPromptInstruction(foundPrompt);
        scene.setPromptVersion((scene.getPromptVersion() != null ? scene.getPromptVersion() : 1) + 1);
        scene.setUpdateBy(trim(operator));
        scene.setUpdateTime(now);
        sceneMapper.updateById(scene);
        return toSceneView(scene, configService.getActiveEntity());
    }

    /**
     * 解析场景实际应使用的模型 ID 与来源说明。
     */
    public String[] resolveEffectiveModelAndSource(AiScene scene, AiGatewayConfig gateway) {
        if (scene != null && !trim(scene.getModelId()).isEmpty()) {
            return new String[]{trim(scene.getModelId()), "SCENE"};
        }
        if (gateway == null) {
            return new String[]{"", "UNASSIGNED"};
        }
        String cap = scene != null ? trim(scene.getRequiredCapability()).toUpperCase(Locale.ROOT) : "TEXT";
        if ("VISION".equals(cap) && !trim(gateway.getDefaultVisionModel()).isEmpty()) {
            return new String[]{trim(gateway.getDefaultVisionModel()), "DEFAULT_VISION"};
        }
        if ("REASONING".equals(cap) && !trim(gateway.getDefaultReasoningModel()).isEmpty()) {
            return new String[]{trim(gateway.getDefaultReasoningModel()), "DEFAULT_REASONING"};
        }
        if ("EMBEDDING".equals(cap) && !trim(gateway.getDefaultEmbeddingModel()).isEmpty()) {
            return new String[]{trim(gateway.getDefaultEmbeddingModel()), "DEFAULT_EMBEDDING"};
        }
        if (!trim(gateway.getDefaultTextModel()).isEmpty()) {
            return new String[]{trim(gateway.getDefaultTextModel()), "DEFAULT_TEXT"};
        }
        return new String[]{"", "UNASSIGNED"};
    }

    /**
     * 拼装最终系统提示词：可编辑业务指令段 + 防注入安全声明 + 系统只读锁定输出格式约束。
     */
    public String assembleSystemPrompt(AiScene scene, String requestOverride, boolean appendUntrustedGuard) {
        StringBuilder sb = new StringBuilder();
        String base = (requestOverride != null && !requestOverride.trim().isEmpty())
                ? requestOverride.trim()
                : (scene != null ? trim(scene.getPromptInstruction()) : "");
        if (!base.isEmpty()) {
            sb.append(base);
        }
        if (appendUntrustedGuard) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(AiPromptGuard.UNTRUSTED_DATA_SECURITY_NOTE);
        }
        if (scene != null && !trim(scene.getOutputSchemaPrompt()).isEmpty()) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(trim(scene.getOutputSchemaPrompt()));
        }
        return sb.toString();
    }

    public Map<String, Object> toSceneView(AiScene s, AiGatewayConfig gateway) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", s.getId());
        v.put("sceneCode", s.getSceneCode());
        v.put("sceneName", s.getSceneName());
        v.put("sceneGroup", s.getSceneGroup());
        v.put("sceneMode", s.getSceneMode());
        v.put("implemented", Integer.valueOf(1).equals(s.getImplemented()));
        v.put("requiredCapability", s.getRequiredCapability());
        v.put("enabled", Integer.valueOf(1).equals(s.getEnabled()));
        v.put("modelId", trim(s.getModelId()));
        v.put("fallbackModelId", trim(s.getFallbackModelId()));
        v.put("overrideParams", paramMapper.parseJsonMap(s.getOverrideParamsJson()));

        v.put("promptInstruction", s.getPromptInstruction() != null ? s.getPromptInstruction() : "");
        v.put("defaultPromptInstruction", s.getDefaultPromptInstruction() != null ? s.getDefaultPromptInstruction() : "");
        v.put("outputSchemaPrompt", s.getOutputSchemaPrompt() != null ? s.getOutputSchemaPrompt() : "");
        v.put("outputSchemaJson", s.getOutputSchemaJson() != null ? s.getOutputSchemaJson() : "");
        v.put("hasLockedSchema", !trim(s.getOutputSchemaPrompt()).isEmpty());
        v.put("promptVersion", s.getPromptVersion() != null ? s.getPromptVersion() : 1);
        v.put("promptHistory", parseHistory(s.getPromptHistoryJson()));

        v.put("desensitizeEnabled", s.getDesensitizeEnabled() == null ? null : (s.getDesensitizeEnabled() == 1));
        v.put("description", trim(s.getDescription()));
        v.put("sortOrder", s.getSortOrder());
        v.put("updateBy", trim(s.getUpdateBy()));
        v.put("updateTime", s.getUpdateTime());

        String[] resolvedModel = resolveEffectiveModelAndSource(s, gateway);
        String effModelId = resolvedModel[0];
        String modelSource = resolvedModel[1];
        AiModel modelEntity = effModelId.isEmpty() ? null : modelService.findByModelId(effModelId);

        String health = "OK";
        String healthMsg = "";
        if (effModelId.isEmpty()) {
            health = "UNASSIGNED";
            healthMsg = "尚未配置场景模型或全局默认模型";
        } else if (modelEntity == null) {
            health = "MODEL_NOT_FOUND";
            healthMsg = "模型 [" + effModelId + "] 不在本地模型目录中";
        } else if ("MISSING".equalsIgnoreCase(modelEntity.getSyncStatus())) {
            health = "MODEL_MISSING";
            healthMsg = "模型 [" + effModelId + "] 在最近一次网关同步中已下线，请更换模型";
        } else if (!Integer.valueOf(1).equals(modelEntity.getEnabled())) {
            health = "MODEL_DISABLED";
            healthMsg = "模型 [" + effModelId + "] 当前处于停用状态";
        }

        v.put("effectiveModelId", effModelId);
        v.put("modelSource", modelSource);
        v.put("modelHealth", health);
        v.put("modelHealthMessage", healthMsg);

        AiThinkingParamMapper.ResolvedParams effParams = paramMapper.resolve(gateway, modelEntity, s, null, effModelId);
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("modelId", effParams.getModelId());
        preview.put("thinkingEnabled", effParams.isThinkingEnabled());
        preview.put("thinkingAdapter", effParams.getThinkingAdapter());
        preview.put("reasoningEffort", effParams.getReasoningEffort());
        preview.put("thinkingBudgetTokens", effParams.getThinkingBudgetTokens());
        preview.put("temperature", effParams.getTemperature());
        preview.put("topP", effParams.getTopP());
        preview.put("maxOutputTokens", effParams.getMaxOutputTokens());
        preview.put("streamEnabled", effParams.isStreamEnabled());
        preview.put("jsonMode", effParams.isJsonMode());
        preview.put("extraBody", effParams.getExtraBody());
        preview.put("sources", effParams.getSources());
        v.put("effectivePreview", preview);
        return v;
    }

    private void pushPromptHistory(AiScene scene, String oldPrompt, String operator, Date now) {
        List<Map<String, Object>> history = new ArrayList<>(parseHistory(scene.getPromptHistoryJson()));
        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("version", scene.getPromptVersion() != null ? scene.getPromptVersion() : 1);
        snap.put("promptInstruction", oldPrompt != null ? oldPrompt : "");
        snap.put("updateBy", trim(operator));
        snap.put("savedAt", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(now));
        history.add(0, snap);
        while (history.size() > MAX_HISTORY_VERSIONS) {
            history.remove(history.size() - 1);
        }
        try {
            scene.setPromptHistoryJson(objectMapper.writeValueAsString(history));
        } catch (Exception ignored) {}
    }

    private List<Map<String, Object>> parseHistory(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            List<Map<String, Object>> list = objectMapper.readValue(json, HISTORY_TYPE);
            return list != null ? list : Collections.<Map<String, Object>>emptyList();
        } catch (Exception ex) {
            return Collections.emptyList();
        }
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
}
