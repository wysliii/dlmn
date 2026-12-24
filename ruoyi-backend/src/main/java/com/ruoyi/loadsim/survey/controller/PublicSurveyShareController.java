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

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 业主免登录收资表分享公开接口：
 * 基于高熵随机 shareToken 授权访问指定项目的收资表，支持自动保存草稿与上传现场附件。
 */
@RestController
@RequestMapping("/api/public/survey-share")
public class PublicSurveyShareController {

    private static final long RATE_WINDOW_MS = 60_000L;
    private static final int READ_LIMIT_PER_MIN = 60;
    private static final int SAVE_LIMIT_PER_MIN = 30;
    private static final int FILE_OP_LIMIT_PER_MIN = 20;
    private static final int MAX_RATE_BUCKETS = 4096;

    private final ProjectSurveyShareService surveyShareService;
    private final ConcurrentHashMap<String, Deque<Long>> rateBuckets = new ConcurrentHashMap<>();

    public PublicSurveyShareController(ProjectSurveyShareService surveyShareService) {
        this.surveyShareService = surveyShareService;
    }

    @GetMapping("/{shareToken}")
    public AjaxResult getPublicDetail(
            @PathVariable("shareToken") String shareToken,
            HttpServletRequest request) {
        checkRateLimit("READ", shareToken, request, READ_LIMIT_PER_MIN);
        return AjaxResult.success(surveyShareService.getPublicSurveyDetail(shareToken));
    }

    @PostMapping("/{shareToken}/save")
    public AjaxResult savePublicSurvey(
            @PathVariable("shareToken") String shareToken,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        checkRateLimit("SAVE", shareToken, request, SAVE_LIMIT_PER_MIN);
        return AjaxResult.success("收资表已保存",
                surveyShareService.savePublicSurvey(shareToken, body != null ? body : Collections.emptyMap()));
    }

    @PostMapping("/{shareToken}/files/upload")
    public AjaxResult uploadPublicAttachment(
            @PathVariable("shareToken") String shareToken,
            @RequestParam(value = "sectionCode", defaultValue = "OTHER") String sectionCode,
            @RequestParam(value = "itemLabel", defaultValue = "") String itemLabel,
            @RequestParam(value = "fillerName", defaultValue = "") String fillerName,
            @RequestParam("file") MultipartFile file,
            HttpServletRequest request) throws IOException {
        checkRateLimit("FILE", shareToken, request, FILE_OP_LIMIT_PER_MIN);
        return AjaxResult.success("现场资料上传成功！",
                surveyShareService.uploadPublicAttachment(shareToken, sectionCode, itemLabel, fillerName, file));
    }

    @GetMapping("/{shareToken}/files/{fileId}/content")
    public ResponseEntity<Resource> downloadPublicAttachment(
            @PathVariable("shareToken") String shareToken,
            @PathVariable("fileId") Long fileId,
            @RequestParam(value = "download", defaultValue = "false") boolean download,
            HttpServletRequest request) {
        checkRateLimit("READ", shareToken, request, READ_LIMIT_PER_MIN);
        ProjectSurveyService.AttachmentResource ar = surveyShareService.loadPublicAttachmentResource(shareToken, fileId);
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

    @DeleteMapping("/{shareToken}/files/{fileId}")
    public AjaxResult deletePublicAttachment(
            @PathVariable("shareToken") String shareToken,
            @PathVariable("fileId") Long fileId,
            HttpServletRequest request) {
        checkRateLimit("FILE", shareToken, request, FILE_OP_LIMIT_PER_MIN);
        return AjaxResult.success("附件已删除",
                surveyShareService.deletePublicAttachment(shareToken, fileId));
    }

    private void checkRateLimit(String action, String shareToken, HttpServletRequest request, int limit) {
        String ip = resolveClientIp(request);
        String tokenPrefix = shareToken != null && shareToken.length() > 16 ? shareToken.substring(0, 16) : String.valueOf(shareToken);
        String bucketKey = action + ":" + ip + ":" + tokenPrefix;
        long now = System.currentTimeMillis();
        if (rateBuckets.size() > MAX_RATE_BUCKETS) {
            rateBuckets.entrySet().removeIf(e -> {
                Deque<Long> q = e.getValue();
                synchronized (q) {
                    while (!q.isEmpty() && now - q.peekFirst() > RATE_WINDOW_MS) {
                        q.pollFirst();
                    }
                    return q.isEmpty();
                }
            });
        }
        Deque<Long> timestamps = rateBuckets.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && now - timestamps.peekFirst() > RATE_WINDOW_MS) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= limit) {
                throw new SurveyShareInvalidException(429, "操作过于频繁，请稍后再试！");
            }
            timestamps.addLast(now);
        }
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.trim().isEmpty()) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        String addr = request.getRemoteAddr();
        return addr != null ? addr : "unknown";
    }

    @ExceptionHandler(SurveyShareInvalidException.class)
    public AjaxResult handleShareInvalid(SurveyShareInvalidException ex) {
        return AjaxResult.error(ex.getCode(), ex.getMessage());
    }
}
