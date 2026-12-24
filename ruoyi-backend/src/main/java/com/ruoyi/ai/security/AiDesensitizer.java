package com.ruoyi.ai.security;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 出站文本隐私脱敏器：
 * 默认屏蔽中国大陆手机号、18位身份证号、电子邮箱，保留电表号/户号以便账单与项目匹配；
 * 支持运维按 JSON 配置开关与附加自定义正则规则。
 * 说明：本脱敏器仅作用于文本内容，不对上传图片原始像素进行涂抹。
 */
@Component
public class AiDesensitizer {

    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<!\\d)(1[3-9]\\d)(\\d{4})(\\d{4})(?!\\d)");
    private static final Pattern ID_CARD_PATTERN = Pattern.compile("(?<![0-9A-Za-z])([1-9]\\d{5})(19|20)\\d{2}(0[1-9]|1[0-2])(0[1-9]|[12]\\d|3[01])\\d{3}[0-9Xx](?![0-9A-Za-z])");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("([A-Za-z0-9._%+-]{1,2})[A-Za-z0-9._%+-]*(@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<Map<String, Object>>() {};

    private final ObjectMapper objectMapper;

    public AiDesensitizer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public static Map<String, Object> defaultRules() {
        Map<String, Object> rules = new LinkedHashMap<>();
        rules.put("maskPhone", true);
        rules.put("maskIdCard", true);
        rules.put("maskEmail", true);
        rules.put("keepMeterAccount", true);
        rules.put("customRegexes", new ArrayList<Map<String, Object>>());
        return rules;
    }

    public Map<String, Object> parseRules(String rulesJson) {
        Map<String, Object> merged = defaultRules();
        if (rulesJson == null || rulesJson.trim().isEmpty()) {
            return merged;
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(rulesJson, MAP_TYPE);
            if (parsed != null) {
                merged.putAll(parsed);
            }
        } catch (Exception ignored) {
            // 配置解析失败退回默认规则
        }
        return merged;
    }

    @SuppressWarnings("unchecked")
    public String desensitize(String text, boolean enabled, String rulesJson) {
        if (!enabled || text == null || text.isEmpty()) {
            return text;
        }
        Map<String, Object> rules = parseRules(rulesJson);
        String out = text;
        if (isTrue(rules.get("maskIdCard"), true)) {
            out = ID_CARD_PATTERN.matcher(out).replaceAll("[ID_MASKED]");
        }
        if (isTrue(rules.get("maskPhone"), true)) {
            out = PHONE_PATTERN.matcher(out).replaceAll("$1****$3");
        }
        if (isTrue(rules.get("maskEmail"), true)) {
            out = EMAIL_PATTERN.matcher(out).replaceAll("$1***$2");
        }
        Object customObj = rules.get("customRegexes");
        if (customObj instanceof List) {
            for (Object item : (List<Object>) customObj) {
                if (!(item instanceof Map)) {
                    continue;
                }
                Map<String, Object> m = (Map<String, Object>) item;
                if (!isTrue(m.get("enabled"), true)) {
                    continue;
                }
                String regex = m.get("pattern") != null ? String.valueOf(m.get("pattern")).trim() : "";
                String replacement = m.get("replacement") != null ? String.valueOf(m.get("replacement")) : "[MASKED]";
                if (regex.isEmpty() || regex.length() > 200) {
                    continue;
                }
                try {
                    out = Pattern.compile(regex).matcher(out).replaceAll(replacement);
                } catch (Exception ignored) {
                    // 跳过非法自定义正则，不阻断主流程
                }
            }
        }
        return out;
    }

    private boolean isTrue(Object val, boolean defaultVal) {
        if (val == null) {
            return defaultVal;
        }
        if (val instanceof Boolean) {
            return (Boolean) val;
        }
        String s = String.valueOf(val).trim();
        return !"false".equalsIgnoreCase(s) && !"0".equals(s);
    }
}
