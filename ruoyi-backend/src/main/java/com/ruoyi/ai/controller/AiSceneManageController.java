package com.ruoyi.ai.controller;

import com.ruoyi.ai.service.AiSceneService;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * AI 智能中心 - 业务场景与两段式 Prompt 管理控制器
 */
@RestController
@RequestMapping("/api/ai/manage/scenes")
public class AiSceneManageController {

    private final AiSceneService sceneService;

    public AiSceneManageController(AiSceneService sceneService) {
        this.sceneService = sceneService;
    }

    @GetMapping
    @PreAuthorize("@ss.hasPermi('ai:scene:view') or @ss.hasPermi('ai:playground:use')")
    public AjaxResult listScenes() {
        return AjaxResult.success(sceneService.listSceneViews());
    }

    @GetMapping("/{sceneCode}")
    @PreAuthorize("@ss.hasPermi('ai:scene:view') or @ss.hasPermi('ai:playground:use')")
    public AjaxResult getScene(@PathVariable String sceneCode) {
        return AjaxResult.success(sceneService.getSceneDetailView(sceneCode));
    }

    @PutMapping("/{sceneCode}")
    @PreAuthorize("@ss.hasPermi('ai:scene:edit')")
    @Log(title = "AI场景与提示词", businessType = BusinessType.UPDATE, isSaveResponseData = false)
    public AjaxResult updateScene(@PathVariable String sceneCode, @RequestBody Map<String, Object> body) {
        return AjaxResult.success("场景配置已保存！", sceneService.updateScene(sceneCode, body, currentUsername()));
    }

    @PostMapping("/{sceneCode}/reset-prompt")
    @PreAuthorize("@ss.hasPermi('ai:scene:edit')")
    @Log(title = "AI场景提示词恢复默认", businessType = BusinessType.CLEAN, isSaveResponseData = false)
    public AjaxResult resetPrompt(@PathVariable String sceneCode) {
        return AjaxResult.success("已恢复为系统默认业务指令！", sceneService.resetPromptToDefault(sceneCode, currentUsername()));
    }

    @PostMapping("/{sceneCode}/rollback")
    @PreAuthorize("@ss.hasPermi('ai:scene:edit')")
    @Log(title = "AI场景提示词版本回滚", businessType = BusinessType.UPDATE, isSaveResponseData = false)
    public AjaxResult rollbackPrompt(@PathVariable String sceneCode, @RequestBody Map<String, Object> body) {
        int version = 0;
        if (body != null && body.get("version") instanceof Number) {
            version = ((Number) body.get("version")).intValue();
        } else if (body != null && body.get("version") != null) {
            version = Integer.parseInt(String.valueOf(body.get("version")).trim());
        }
        return AjaxResult.success("已回滚至历史版本 v" + version + "！", sceneService.rollbackPrompt(sceneCode, version, currentUsername()));
    }

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getName() != null ? auth.getName() : "admin";
    }
}
