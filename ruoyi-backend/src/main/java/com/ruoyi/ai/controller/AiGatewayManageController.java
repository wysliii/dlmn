package com.ruoyi.ai.controller;

import com.ruoyi.ai.security.AiDesensitizer;
import com.ruoyi.ai.service.AiConfigService;
import com.ruoyi.ai.service.AiModelService;
import com.ruoyi.ai.service.AiProbeService;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 智能中心 - 网关配置与模型目录管理控制器
 */
@RestController
@RequestMapping("/api/ai/manage")
public class AiGatewayManageController {

    private final AiConfigService configService;
    private final AiModelService modelService;
    private final AiProbeService probeService;
    private final AiDesensitizer desensitizer;

    public AiGatewayManageController(
            AiConfigService configService,
            AiModelService modelService,
            AiProbeService probeService,
            AiDesensitizer desensitizer) {
        this.configService = configService;
        this.modelService = modelService;
        this.probeService = probeService;
        this.desensitizer = desensitizer;
    }

    @GetMapping("/gateway/config")
    @PreAuthorize("@ss.hasPermi('ai:gateway:view')")
    public AjaxResult getGatewayConfig() {
        return AjaxResult.success(configService.getAdminConfigView());
    }

    @PutMapping("/gateway/config")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(
            title = "AI网关配置",
            businessType = BusinessType.UPDATE,
            excludeParamNames = {"apiKey", "customHeaders"},
            isSaveResponseData = false
    )
    public AjaxResult saveGatewayConfig(@RequestBody Map<String, Object> body) {
        Map<String, Object> data = configService.saveConfig(body, currentUsername());
        return AjaxResult.success("AI 网关配置已保存！", data);
    }

    @DeleteMapping("/gateway/config")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(title = "AI网关配置", businessType = BusinessType.CLEAN, isSaveResponseData = false)
    public AjaxResult clearGatewayConfig() {
        return AjaxResult.success("已清空 AI 网关配置！", configService.clearConfig(currentUsername()));
    }

    @PostMapping("/gateway/test")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(
            title = "AI网关连通测试",
            businessType = BusinessType.OTHER,
            excludeParamNames = {"apiKey", "customHeaders"},
            isSaveResponseData = false
    )
    public AjaxResult testGateway(@RequestBody(required = false) Map<String, Object> body) {
        return AjaxResult.success(configService.testGatewayConnectivity(body));
    }

    @PostMapping("/gateway/desensitize-preview")
    @PreAuthorize("@ss.hasPermi('ai:gateway:view')")
    public AjaxResult previewDesensitize(@RequestBody Map<String, Object> body) {
        String sampleText = body != null && body.get("sampleText") != null ? String.valueOf(body.get("sampleText")) : "";
        boolean enabled = body == null || !Boolean.FALSE.equals(body.get("desensitizeEnabled"));
        String rulesJson = "";
        if (body != null && body.get("desensitizeRules") != null) {
            try {
                rulesJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body.get("desensitizeRules"));
            } catch (Exception ignored) {}
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("original", sampleText);
        out.put("desensitized", desensitizer.desensitize(sampleText, enabled, rulesJson));
        return AjaxResult.success(out);
    }

    @GetMapping("/models")
    @PreAuthorize("@ss.hasPermi('ai:gateway:view') or @ss.hasPermi('ai:scene:view') or @ss.hasPermi('ai:playground:use')")
    public AjaxResult listModels(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String modelType,
            @RequestParam(required = false) String capability,
            @RequestParam(required = false) Boolean enabledOnly) {
        return AjaxResult.success(modelService.listModelViews(keyword, modelType, capability, enabledOnly));
    }

    @PostMapping("/models/sync")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(title = "AI模型同步", businessType = BusinessType.IMPORT, isSaveResponseData = false)
    public AjaxResult syncModels(@RequestBody(required = false) Map<String, Object> body) {
        boolean replaceMissing = body != null && (Boolean.TRUE.equals(body.get("replaceMissing"))
                || "true".equalsIgnoreCase(String.valueOf(body.get("replaceMissing"))));
        Map<String, Object> summary = modelService.syncModelsFromGateway(currentUsername(), replaceMissing);
        String msg = replaceMissing
                ? ("覆盖同步完成：网关返回 " + summary.get("remoteCount") + " 个模型（新增 "
                        + summary.get("addedCount") + "，恢复 " + summary.get("reactivatedCount")
                        + "，清理旧模型 " + summary.get("deletedCount") + "）")
                : ("同步完成：网关返回 " + summary.get("remoteCount") + " 个模型（新增 "
                        + summary.get("addedCount") + "，恢复 " + summary.get("reactivatedCount")
                        + "，下线标记 " + summary.get("markedMissingCount") + "）");
        return AjaxResult.success(msg, summary);
    }

    @PostMapping("/models")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(title = "AI模型目录", businessType = BusinessType.INSERT, excludeParamNames = {"customHeaders"}, isSaveResponseData = false)
    public AjaxResult createModel(@RequestBody Map<String, Object> body) {
        return AjaxResult.success("模型新增成功！", modelService.createManualModel(body, currentUsername()));
    }

    @PutMapping("/models/{id}")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(title = "AI模型目录", businessType = BusinessType.UPDATE, excludeParamNames = {"customHeaders"}, isSaveResponseData = false)
    public AjaxResult updateModel(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return AjaxResult.success("模型配置保存成功！", modelService.updateModel(id, body, currentUsername()));
    }

    @DeleteMapping("/models/{id}")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(title = "AI模型目录", businessType = BusinessType.DELETE, isSaveResponseData = false)
    public AjaxResult deleteModel(@PathVariable Long id) {
        modelService.deleteModel(id, currentUsername());
        return AjaxResult.success("模型已删除！");
    }

    @PostMapping("/models/batch-delete")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(title = "AI模型目录", businessType = BusinessType.DELETE, isSaveResponseData = false)
    @SuppressWarnings("unchecked")
    public AjaxResult batchDelete(@RequestBody Map<String, Object> body) {
        List<Long> ids = parseIdList(body);
        int count = modelService.batchDeleteModels(ids, currentUsername());
        return AjaxResult.success("已批量删除 " + count + " 个模型！", Collections.singletonMap("deletedCount", count));
    }

    @DeleteMapping("/models/cleanup")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(title = "AI模型目录", businessType = BusinessType.CLEAN, isSaveResponseData = false)
    public AjaxResult cleanupModels(@RequestParam(defaultValue = "MISSING") String scope) {
        Map<String, Object> res = modelService.cleanupModels(scope, currentUsername());
        String label = "ALL".equalsIgnoreCase(String.valueOf(res.get("scope")))
                ? "全部模型"
                : ("SYNCED".equalsIgnoreCase(String.valueOf(res.get("scope"))) ? "自动拉取模型" : "已下线模型");
        return AjaxResult.success("已清理 " + res.get("deletedCount") + " 个" + label + "！", res);
    }

    @PutMapping("/models/batch-enable")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(title = "AI模型目录", businessType = BusinessType.UPDATE, isSaveResponseData = false)
    public AjaxResult batchEnable(@RequestBody Map<String, Object> body) {
        List<Long> ids = parseIdList(body);
        boolean enabled = body == null || !Boolean.FALSE.equals(body.get("enabled"));
        int count = modelService.batchUpdateEnabled(ids, enabled, currentUsername());
        return AjaxResult.success("已批量" + (enabled ? "启用 " : "停用 ") + count + " 个模型");
    }

    @SuppressWarnings("unchecked")
    private List<Long> parseIdList(Map<String, Object> body) {
        List<Long> ids = new ArrayList<>();
        if (body != null && body.get("ids") instanceof List) {
            for (Object item : (List<Object>) body.get("ids")) {
                if (item instanceof Number) {
                    ids.add(((Number) item).longValue());
                } else if (item != null) {
                    try { ids.add(Long.parseLong(String.valueOf(item).trim())); } catch (Exception ignored) {}
                }
            }
        }
        return ids;
    }

    @PostMapping("/models/{id}/probe")
    @PreAuthorize("@ss.hasPermi('ai:gateway:edit')")
    @Log(title = "AI模型能力探针", businessType = BusinessType.OTHER, excludeParamNames = {"customImageBase64"}, isSaveResponseData = false)
    @SuppressWarnings("unchecked")
    public AjaxResult probeModel(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        List<String> probes = new ArrayList<>();
        String customImg = "";
        if (body != null) {
            if (body.get("probes") instanceof List) {
                for (Object p : (List<Object>) body.get("probes")) {
                    if (p != null) probes.add(String.valueOf(p));
                }
            }
            if (body.get("customImageBase64") != null) {
                customImg = String.valueOf(body.get("customImageBase64"));
            }
        }
        return AjaxResult.success(probeService.probeModel(id, probes, customImg, currentUsername()));
    }

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getName() != null ? auth.getName() : "admin";
    }
}
