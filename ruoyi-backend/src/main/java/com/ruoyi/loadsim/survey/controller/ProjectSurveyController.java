package com.ruoyi.loadsim.survey.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurveyFile;
import com.ruoyi.loadsim.survey.service.ProjectSurveyService;
import com.ruoyi.loadsim.survey.service.ProjectSurveyShareService;
import com.ruoyi.loadsim.survey.service.SurveyExcelCsvService;
import com.ruoyi.loadsim.survey.service.SurveyTemplateRegistry;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

/**
 * 项目前期能源费用托管调研收资表控制器
 */
@RestController
@RequestMapping("/api/loadsim/survey")
public class ProjectSurveyController {

    private final ProjectSurveyService surveyService;
    private final SurveyExcelCsvService excelCsvService;
    private final ProjectSurveyShareService surveyShareService;

    public ProjectSurveyController(
            ProjectSurveyService surveyService,
            SurveyExcelCsvService excelCsvService,
            ProjectSurveyShareService surveyShareService) {
        this.surveyService = surveyService;
        this.excelCsvService = excelCsvService;
        this.surveyShareService = surveyShareService;
    }

    @GetMapping("/templates")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:view')")
    public AjaxResult getTemplates() {
        return AjaxResult.success(surveyService.getTemplatesMeta());
    }

    @GetMapping("/detail")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:view') or @ss.hasPermi('loadsim:retrofit:view') or @ss.hasPermi('loadsim:project:list')")
    public AjaxResult getDetail(@RequestParam(value = "projectId", required = false) Long projectId) {
        return AjaxResult.success(surveyService.getSurveyDetail(projectId));
    }

    @PostMapping("/save")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:edit')")
    @Log(title = "项目调研收资表", businessType = BusinessType.UPDATE)
    public AjaxResult save(@RequestBody Map<String, Object> body) {
        Long projectId = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        Map<String, Object> detail = surveyService.saveSurvey(projectId, body != null ? body : Collections.emptyMap(), currentUser());
        return AjaxResult.success("项目调研收资表已保存", detail);
    }

    @PostMapping("/switch-template")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:edit')")
    @Log(title = "项目调研收资表", businessType = BusinessType.UPDATE)
    public AjaxResult switchTemplate(@RequestBody Map<String, Object> body) {
        Long projectId = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        String templateType = body != null && body.get("templateType") != null
                ? String.valueOf(body.get("templateType"))
                : SurveyTemplateRegistry.TPL_GOV_AGENCY;
        return AjaxResult.success("已切换调研模板并保留既有数据",
                surveyService.switchTemplate(projectId, templateType, currentUser()));
    }

    @PostMapping("/sync-project")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:edit')")
    @Log(title = "收资表同步项目参数", businessType = BusinessType.UPDATE)
    public AjaxResult syncProject(@RequestBody Map<String, Object> body) {
        Long projectId = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        Map<String, Object> res = surveyService.syncToProject(projectId, body, currentUser());
        return AjaxResult.success("已将收资表基础信息同步至项目及工作日历！", res);
    }

    @GetMapping("/overview")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:view')")
    public AjaxResult getOverview(@RequestParam(value = "rootProjectId", required = false) Long rootProjectId) {
        return AjaxResult.success(surveyService.getTreeSurveyOverview(rootProjectId));
    }

    @PostMapping("/import")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:edit')")
    @Log(title = "导入项目调研收资表", businessType = BusinessType.IMPORT)
    public AjaxResult importSurveyFile(
            @RequestParam("projectId") Long projectId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "templateType", required = false) String templateType) throws IOException {
        Map<String, Object> res = excelCsvService.importFromFile(projectId, file, templateType, currentUser());
        return AjaxResult.success("收资表解析导入成功！", res);
    }

    @GetMapping("/export/excel")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:export') or @ss.hasPermi('loadsim:survey:view')")
    @Log(title = "导出项目调研收资表", businessType = BusinessType.EXPORT)
    public ResponseEntity<byte[]> exportExcel(
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam(value = "blank", defaultValue = "false") boolean blank,
            @RequestParam(value = "templateType", required = false) String templateType) throws IOException {
        byte[] bytes = excelCsvService.exportSingleExcel(projectId, blank, templateType);
        String prefix = blank ? "空白模板_" : "";
        String tplLabel = (templateType != null && !templateType.trim().isEmpty())
                ? SurveyTemplateRegistry.getTemplateTitle(templateType)
                : "项目调研收资表";
        String filename = prefix + tplLabel + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }

    @GetMapping("/export/csv")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:export') or @ss.hasPermi('loadsim:survey:view')")
    @Log(title = "导出项目调研收资表CSV", businessType = BusinessType.EXPORT)
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam(value = "blank", defaultValue = "false") boolean blank,
            @RequestParam(value = "templateType", required = false) String templateType) {
        byte[] bytes = excelCsvService.exportSingleCsv(projectId, blank, templateType);
        String prefix = blank ? "空白模板_" : "";
        String tplLabel = (templateType != null && !templateType.trim().isEmpty())
                ? SurveyTemplateRegistry.getTemplateTitle(templateType)
                : "项目调研收资表";
        String filename = prefix + tplLabel + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(bytes);
    }

    @GetMapping("/export/rollup")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:export') or @ss.hasPermi('loadsim:survey:view')")
    @Log(title = "导出区域收资汇总总表", businessType = BusinessType.EXPORT)
    public ResponseEntity<byte[]> exportRollup(@RequestParam(value = "rootProjectId", required = false) Long rootProjectId) throws IOException {
        byte[] bytes = excelCsvService.exportRollupExcel(rootProjectId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("能源费用托管调研收资进度汇总总表.xlsx", StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }

    @PostMapping("/files/upload")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:edit')")
    @Log(title = "上传收资现场附件", businessType = BusinessType.IMPORT)
    public AjaxResult uploadAttachment(
            @RequestParam("projectId") Long projectId,
            @RequestParam(value = "sectionCode", defaultValue = "OTHER") String sectionCode,
            @RequestParam(value = "itemLabel", defaultValue = "") String itemLabel,
            @RequestParam("file") MultipartFile file) throws IOException {
        LoadProjectSurveyFile saved = surveyService.uploadAttachment(projectId, sectionCode, itemLabel, file, currentUser());
        return AjaxResult.success("现场资料上传成功！", saved);
    }

    @GetMapping("/files/{fileId}/content")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:view')")
    public ResponseEntity<Resource> downloadAttachment(
            @PathVariable Long fileId,
            @RequestParam(value = "download", defaultValue = "false") boolean download) {
        ProjectSurveyService.AttachmentResource ar = surveyService.loadAttachmentResource(fileId);
        LoadProjectSurveyFile meta = ar.getMeta();
        String safeMime = ProjectSurveyService.resolveSafeDownloadContentType(meta);
        MediaType mediaType = MediaType.parseMediaType(safeMime);
        boolean allowInline = !download && ProjectSurveyService.isSafeInlineContentType(safeMime);
        ContentDisposition disposition = (allowInline ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(meta.getOriginalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .contentType(mediaType)
                .body(ar.getResource());
    }

    @DeleteMapping("/files/{fileId}")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:remove')")
    @Log(title = "删除收资现场附件", businessType = BusinessType.DELETE)
    public AjaxResult deleteAttachment(@PathVariable Long fileId) {
        surveyService.deleteAttachment(fileId);
        return AjaxResult.success("附件已删除");
    }

    // ==================== 免登录分享链接管理 ====================

    @GetMapping("/share")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:edit')")
    public AjaxResult getShareConfig(@RequestParam("projectId") Long projectId) {
        return AjaxResult.success(surveyShareService.getShareConfig(projectId));
    }

    @PostMapping("/share/save")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:edit')")
    @Log(title = "项目收资分享配置", businessType = BusinessType.UPDATE, isSaveResponseData = false, excludeParamNames = {"shareToken"})
    public AjaxResult saveShareConfig(@RequestBody Map<String, Object> body) {
        Long projectId = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        return AjaxResult.success("分享配置已保存",
                surveyShareService.saveOrCreateShare(projectId, body, currentUser()));
    }

    @PostMapping("/share/reset-token")
    @PreAuthorize("@ss.hasPermi('loadsim:survey:edit')")
    @Log(title = "重置项目收资分享链接", businessType = BusinessType.UPDATE, isSaveResponseData = false, excludeParamNames = {"shareToken"})
    public AjaxResult resetShareToken(@RequestBody Map<String, Object> body) {
        Long projectId = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        return AjaxResult.success("已生成新分享链接，原链接已失效",
                surveyShareService.resetShareToken(projectId, currentUser()));
    }

    private String currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "admin";
    }
}
