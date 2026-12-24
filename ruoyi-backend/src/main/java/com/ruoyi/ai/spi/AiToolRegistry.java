package com.ruoyi.ai.spi;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 业务工具与上下文提供器注册中心（自动发现所有 Spring Bean）。
 */
@Component
public class AiToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(AiToolRegistry.class);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<Map<String, Object>>() {};

    private final Map<String, AiTool> toolsByName = new LinkedHashMap<>();
    private final List<AiContextProvider> contextProviders = new ArrayList<>();
    private final ObjectMapper objectMapper;

    public AiToolRegistry(
            List<AiTool> tools,
            List<AiContextProvider> providers,
            ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        if (tools != null) {
            for (AiTool tool : tools) {
                if (tool == null || tool.getName() == null || tool.getName().trim().isEmpty()) {
                    continue;
                }
                String name = tool.getName().trim();
                if (toolsByName.containsKey(name)) {
                    log.warn("检测到重复注册的 AI 工具名称 [{}]，保留先注册实现", name);
                    continue;
                }
                toolsByName.put(name, tool);
            }
        }
        if (providers != null) {
            for (AiContextProvider p : providers) {
                if (p != null) {
                    contextProviders.add(p);
                }
            }
            Collections.sort(contextProviders, new Comparator<AiContextProvider>() {
                @Override
                public int compare(AiContextProvider a, AiContextProvider b) {
                    return Integer.compare(a.getOrder(), b.getOrder());
                }
            });
        }
    }

    public Collection<AiTool> listTools() {
        return Collections.unmodifiableCollection(toolsByName.values());
    }

    public AiTool findTool(String name) {
        return name == null ? null : toolsByName.get(name.trim());
    }

    public List<AiContextProvider> listContextProviders() {
        return Collections.unmodifiableList(contextProviders);
    }

    public List<Map<String, Object>> describeTools() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AiTool t : toolsByName.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", t.getName());
            item.put("description", t.getDescription());
            item.put("domain", t.getDomain());
            item.put("accessMode", t.getAccessMode() != null ? t.getAccessMode().name() : AiTool.AccessMode.READ_ONLY.name());
            item.put("requiredPermission", t.getRequiredPermission() != null ? t.getRequiredPermission() : "");
            item.put("parametersSchema", parseSchema(t.getParametersSchemaJson()));
            out.add(item);
        }
        return out;
    }

    public List<Map<String, Object>> toOpenAiToolSchemas(Set<String> allowedNames) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (AiTool t : toolsByName.values()) {
            if (allowedNames != null && !allowedNames.isEmpty() && !allowedNames.contains(t.getName())) {
                continue;
            }
            Map<String, Object> fn = new LinkedHashMap<>();
            fn.put("name", t.getName());
            fn.put("description", t.getDescription());
            fn.put("parameters", parseSchema(t.getParametersSchemaJson()));
            Map<String, Object> wrapper = new LinkedHashMap<>();
            wrapper.put("type", "function");
            wrapper.put("function", fn);
            list.add(wrapper);
        }
        return list;
    }

    public String assembleContextSummaries(AiExecutionContext context) {
        if (context == null || contextProviders.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (AiContextProvider p : contextProviders) {
            try {
                if (p.supports(context)) {
                    String summary = p.provideSummary(context);
                    if (summary != null && !summary.trim().isEmpty()) {
                        if (sb.length() > 0) {
                            sb.append("\n\n");
                        }
                        sb.append("[").append(p.getName()).append("]\n").append(summary.trim());
                    }
                }
            } catch (Exception ex) {
                log.warn("AI 上下文提供器 [{}] 执行异常，已自动跳过: {}", p.getCode(), ex.getMessage());
            }
        }
        return sb.toString();
    }

    private Map<String, Object> parseSchema(String json) {
        if (json == null || json.trim().isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("type", "object");
            empty.put("properties", Collections.emptyMap());
            return empty;
        }
        try {
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (Exception ex) {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("type", "object");
            fallback.put("properties", Collections.emptyMap());
            return fallback;
        }
    }
}
