package com.ruoyi.loadsim.survey.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurveyFile;
import com.ruoyi.loadsim.survey.service.ProjectSurveyService;
import com.ruoyi.loadsim.survey.service.ProjectSurveyShareService;
import com.ruoyi.loadsim.survey.service.SurveyShareInvalidException;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

/**
 * 业主免登录收资表分享公开接口：
 * 基于高熵随机 shareToken 授权访问指定项目的收资表，支持自动保存草稿与上传现场附件。
 */
@RestController
@RequestMapping("/api/public/survey-share")
public class PublicSurveyShareController {

    private final ProjectSurveyShareService surveyShareService;

    public PublicSurveyShareController(ProjectSurveyShareService surveyShareService) {
        this.surveyShareService = surveyShareService;
    }

    @GetMapping("/{shareToken}")
    public AjaxResult getPublicDetail(@PathVariable("shareToken") String shareToken) {
        return AjaxResult.success(surveyShareService.getPublicSurveyDetail(shareToken));
    }

    @PostMapping("/{shareToken}/save")
    public AjaxResult savePublicSurvey(
            @PathVariable("shareToken") String shareToken,
            @RequestBody(required = false) Map<String, Object> body) {
        return AjaxResult.success("收资表已保存",
                surveyShareService.savePublicSurvey(shareToken, body != null ? body : Collections.emptyMap()));
    }

    @PostMapping("/{shareToken}/files/upload")
    public AjaxResult uploadPublicAttachment(
            @PathVariable("shareToken") String shareToken,
            @RequestParam(value = "sectionCode", defaultValue = "OTHER") String sectionCode,
            @RequestParam(value = "itemLabel", defaultValue = "") String itemLabel,
            @RequestParam(value = "fillerName", defaultValue = "") String fillerName,
            @RequestParam("file") MultipartFile file) throws IOException {
        return AjaxResult.success("现场资料上传成功！",
                surveyShareService.uploadPublicAttachment(shareToken, sectionCode, itemLabel, fillerName, file));
    }

    @GetMapping("/{shareToken}/files/{fileId}/content")
    public ResponseEntity<Resource> downloadPublicAttachment(
            @PathVariable("shareToken") String shareToken,
            @PathVariable("fileId") Long fileId,
            @RequestParam(value = "download", defaultValue = "false") boolean download) {
        ProjectSurveyService.AttachmentResource ar = surveyShareService.loadPublicAttachmentResource(shareToken, fileId);
        LoadProjectSurveyFile meta = ar.getMeta();
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(meta.getContentType());
        } catch (Exception e) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        ContentDisposition disposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(meta.getOriginalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(mediaType)
                .body(ar.getResource());
    }

    @DeleteMapping("/{shareToken}/files/{fileId}")
    public AjaxResult deletePublicAttachment(
            @PathVariable("shareToken") String shareToken,
            @PathVariable("fileId") Long fileId) {
        return AjaxResult.success("附件已删除",
                surveyShareService.deletePublicAttachment(shareToken, fileId));
    }

    @ExceptionHandler(SurveyShareInvalidException.class)
    public AjaxResult handleShareInvalid(SurveyShareInvalidException ex) {
        return AjaxResult.error(ex.getCode(), ex.getMessage());
    }
}
