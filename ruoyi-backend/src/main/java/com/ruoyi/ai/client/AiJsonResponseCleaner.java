package com.ruoyi.ai.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 结构化 JSON 响应清洗与校验器：
 * 自动剥离 <think>...</think>、Markdown ```json ... ``` 围栏与前后解释文字，
 * 解析并按可选 JSON Schema 的 required 顶层字段执行基本契约校验。
 */
@Component
public class AiJsonResponseCleaner {

    private static final Pattern CODE_FENCE = Pattern.compile("```(?:json|JSON)?\\s*([\\s\\S]*?)```");
    private final ObjectMapper objectMapper;

    public AiJsonResponseCleaner(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String extractCleanJson(String rawText) {
        if (rawText == null || rawText.trim().isEmpty()) {
            throw AiException.parseFailed("模型返回内容为空，无法解析 JSON", null);
        }
        AiThinkingContentParser.SplitResult split = AiThinkingContentParser.splitThinkTags(rawText);
        String candidate = split.getContent().trim();
        if (candidate.isEmpty()) {
            candidate = rawText.trim();
        }

        // 1. 若直接合法则直接返回
        if (isValidJson(candidate)) {
            return candidate;
        }

        // 2. 提取 Markdown 代码块
        Matcher m = CODE_FENCE.matcher(candidate);
        while (m.find()) {
            String inner = m.group(1).trim();
            if (isValidJson(inner)) {
                return inner;
            }
        }

        // 3. 截取最外层 { ... } 或 [ ... ]
        String bracketed = sliceOuterJson(candidate);
        if (bracketed != null && isValidJson(bracketed)) {
            return bracketed;
        }

        throw AiException.parseFailed("模型输出不是合法的 JSON 格式", null);
    }

    public <T> T parseAndValidate(String cleanedJson, Class<T> targetType, String outputSchemaJson) {
        try {
            JsonNode tree = objectMapper.readTree(cleanedJson);
            validateBasicSchema(tree, outputSchemaJson);
            if (JsonNode.class.equals(targetType)) {
                return targetType.cast(tree);
            }
            return objectMapper.treeToValue(tree, targetType);
        } catch (AiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw AiException.parseFailed("JSON 反序列化为目标类型失败: " + ex.getMessage(), ex);
        }
    }

    private void validateBasicSchema(JsonNode tree, String outputSchemaJson) {
        if (outputSchemaJson == null || outputSchemaJson.trim().isEmpty()) {
            return;
        }
        try {
            JsonNode schema = objectMapper.readTree(outputSchemaJson);
            JsonNode typeNode = schema.get("type");
            if (typeNode != null && "object".equalsIgnoreCase(typeNode.asText()) && !tree.isObject()) {
                throw AiException.parseFailed("JSON 顶层结构应为对象 (object)", null);
            }
            if (typeNode != null && "array".equalsIgnoreCase(typeNode.asText()) && !tree.isArray()) {
                throw AiException.parseFailed("JSON 顶层结构应为数组 (array)", null);
            }
            JsonNode reqNode = schema.get("required");
            if (reqNode != null && reqNode.isArray() && tree.isObject()) {
                List<String> missing = new ArrayList<>();
                Iterator<JsonNode> it = reqNode.elements();
                while (it.hasNext()) {
                    String field = it.next().asText();
                    if (!tree.has(field)) {
                        missing.add(field);
                    }
                }
                if (!missing.isEmpty()) {
                    throw AiException.parseFailed("JSON 缺少必填字段: " + String.join(", ", missing), null);
                }
            }
        } catch (AiException ex) {
            throw ex;
        } catch (Exception ignored) {
            // Schema 解析异常时不阻塞业务主流程
        }
    }

    private boolean isValidJson(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        char first = s.charAt(0);
        if (first != '{' && first != '[') {
            return false;
        }
        try {
            objectMapper.readTree(s);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private String sliceOuterJson(String s) {
        int objStart = s.indexOf('{');
        int objEnd = s.lastIndexOf('}');
        int arrStart = s.indexOf('[');
        int arrEnd = s.lastIndexOf(']');

        boolean hasObj = objStart >= 0 && objEnd > objStart;
        boolean hasArr = arrStart >= 0 && arrEnd > arrStart;

        if (hasObj && (!hasArr || objStart < arrStart)) {
            return s.substring(objStart, objEnd + 1).trim();
        }
        if (hasArr) {
            return s.substring(arrStart, arrEnd + 1).trim();
        }
        return null;
    }
}
