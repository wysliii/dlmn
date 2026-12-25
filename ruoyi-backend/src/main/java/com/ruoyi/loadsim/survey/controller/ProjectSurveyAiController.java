package com.ruoyi.loadsim.survey.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.ApplyRequest;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.ValidateRequest;
import com.ruoyi.loadsim.survey.service.SurveyAiExtractService;
import com.ruoyi.security.PermissionService;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 项目调研收资表 AI 智能抽取、矛盾体检与预填应用控制器（仅限内部登录且具备收资权限人员调用，绝不开放公开外链）。
 */
@RestController
@RequestMapping("/api/loadsim/survey/ai")
public class ProjectSurveyAiController {

    private final SurveyAiExtractService surveyAiExtractService;
    private final PermissionService permissionService;

    public ProjectSurveyAiController(
            SurveyAiExtractService surveyAiExtractService,
            PermissionService permissionService) {
        this.surveyAiExtractService = surveyAiExtractService;
        this.permissionService = permissionService;
    }

    @PostMapping(value = "/extract", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@ss.hasPermi('loadsim:survey:ai')")
    @Log(title = "收资资料AI智能抽取", businessType = BusinessType.OTHER, isSaveRequestData = false, isSaveResponseData = false)
    public AjaxResult extract(
            @RequestParam("projectId") Long projectId,
            @RequestParam(value = "files", required = false) List<MultipartFile> files,
            @RequestParam(value = "attachmentIds", required = false) List<Long> attachmentIds,
            @RequestParam(value = "rawText", required = false) String rawText,
            @RequestParam(value = "focusSections", required = false) List<String> focusSections,
            @RequestParam(value = "saveUploadedFiles", defaultValue = "true") boolean saveUploadedFiles) throws IOException {
        Map<String, Object> result = surveyAiExtractService.extract(
                projectId, files, attachmentIds, rawText, focusSections, saveUploadedFiles, currentUser());
        return AjaxResult.success("AI 资料抽取与逻辑核验完成", result);
    }

    @PostMapping("/apply")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:edit') and @ss.hasPermi('loadsim:survey:ai')")
    @Log(title = "采纳AI收资预填结果", businessType = BusinessType.UPDATE, isSaveResponseData = false)
    public AjaxResult apply(@RequestBody ApplyRequest request) {
        Map<String, Object> result = surveyAiExtractService.apply(request, currentUser());
        return AjaxResult.success("已采纳所选 AI 预填项并保存收资表", result);
    }

    @PostMapping("/validate")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:view') or @ss.hasPermi('loadsim:survey:edit')")
    public AjaxResult validate(@RequestBody ValidateRequest request) {
        if (request != null && request.isIncludeAiReview() && !permissionService.hasPermi("loadsim:survey:ai")) {
            throw new AccessDeniedException("缺少收资AI智能抽取权限 (loadsim:survey:ai)！");
        }
        Map<String, Object> result = surveyAiExtractService.validate(request, currentUser());
        return AjaxResult.success(result);
    }

    private String currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "admin";
    }
}
