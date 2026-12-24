package com.ruoyi.loadsim.streetlight.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.loadsim.streetlight.domain.SlCabinet;
import com.ruoyi.loadsim.streetlight.domain.SlPole;
import com.ruoyi.loadsim.streetlight.domain.SlRoad;
import com.ruoyi.loadsim.streetlight.domain.SlSurveyFile;
import com.ruoyi.loadsim.streetlight.domain.SlSurveyShare;
import com.ruoyi.loadsim.streetlight.service.StreetlightFileAndExportService;
import com.ruoyi.loadsim.streetlight.service.StreetlightShareInvalidException;
import com.ruoyi.loadsim.streetlight.service.StreetlightShareService;
import com.ruoyi.system.service.TiandituTileProxyService;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 微信扫码免登录路灯普查公开接口 (/api/public/streetlight-share/**)
 * - 基于高熵 shareToken 鉴权并隔离至绑定项目
 * - 滑动窗口防刷限流 + 本机未审核写保护
 */
@RestController
@RequestMapping("/api/public/streetlight-share")
public class PublicStreetlightShareController {

    private static final long RATE_WINDOW_MS = 60_000L;
    private static final int READ_LIMIT_PER_MIN = 120;
    private static final int SYNC_LIMIT_PER_MIN = 60;
    private static final int FILE_LIMIT_PER_MIN = 80;
    private static final int TILE_LIMIT_PER_MIN = 360;
    private static final int MAX_RATE_BUCKETS = 4096;

    private final StreetlightShareService shareService;
    private final StreetlightFileAndExportService fileAndExportService;
    private final TiandituTileProxyService tileProxyService;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Deque<Long>> rateBuckets = new ConcurrentHashMap<>();

    public PublicStreetlightShareController(
            StreetlightShareService shareService,
            StreetlightFileAndExportService fileAndExportService,
            TiandituTileProxyService tileProxyService,
            ObjectMapper objectMapper) {
        this.shareService = shareService;
        this.fileAndExportService = fileAndExportService;
        this.tileProxyService = tileProxyService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/{shareToken}/bootstrap")
    public AjaxResult getBootstrap(
            @PathVariable("shareToken") String shareToken,
            HttpServletRequest request) {
        checkRateLimit("READ", shareToken, request, READ_LIMIT_PER_MIN);
        return AjaxResult.success(shareService.getPublicBootstrap(shareToken));
    }

    @PostMapping("/{shareToken}/sync")
    public AjaxResult syncBatch(
            @PathVariable("shareToken") String shareToken,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        checkRateLimit("SYNC", shareToken, request, SYNC_LIMIT_PER_MIN);
        Map<String, Object> safeBody = body != null ? body : Collections.emptyMap();
        String surveyorName = safeBody.get("surveyorName") != null ? String.valueOf(safeBody.get("surveyorName")).trim() : "";
        String deviceId = safeBody.get("deviceId") != null ? String.valueOf(safeBody.get("deviceId")).trim() : "";
        List<SlCabinet> cabinets = convertList(safeBody.get("cabinets"), new TypeReference<List<SlCabinet>>() {});
        List<SlRoad> roads = convertList(safeBody.get("roads"), new TypeReference<List<SlRoad>>() {});
        List<SlPole> poles = convertList(safeBody.get("poles"), new TypeReference<List<SlPole>>() {});
        return AjaxResult.success("现场数据同步成功",
                shareService.syncPublicBatch(shareToken, surveyorName, deviceId, cabinets, roads, poles));
    }

    @DeleteMapping("/{shareToken}/records/{targetType}/{clientUuid}")
    public AjaxResult deletePublicRecord(
            @PathVariable("shareToken") String shareToken,
            @PathVariable("targetType") String targetType,
            @PathVariable("clientUuid") String clientUuid,
            @RequestParam(value = "surveyorName", defaultValue = "") String surveyorName,
            @RequestParam(value = "deviceId", defaultValue = "") String deviceId,
            HttpServletRequest request) {
        checkRateLimit("SYNC", shareToken, request, SYNC_LIMIT_PER_MIN);
        shareService.deletePublicRecord(shareToken, targetType, clientUuid, surveyorName, deviceId);
        return AjaxResult.success("记录已删除");
    }

    @GetMapping("/{shareToken}/files")
    public AjaxResult listPublicFiles(
            @PathVariable("shareToken") String shareToken,
            @RequestParam(value = "targetType", required = false) String targetType,
            @RequestParam(value = "targetUuid", required = false) String targetUuid,
            HttpServletRequest request) {
        checkRateLimit("READ", shareToken, request, READ_LIMIT_PER_MIN);
        SlSurveyShare share = shareService.requireValidShare(shareToken, false);
        return AjaxResult.success(fileAndExportService.listTargetPhotos(share.getProjectId(), targetType, targetUuid, true));
    }

    @PostMapping("/{shareToken}/files/upload")
    public AjaxResult uploadPublicPhoto(
            @PathVariable("shareToken") String shareToken,
            @RequestParam(value = "fileUuid", required = false) String fileUuid,
            @RequestParam("targetType") String targetType,
            @RequestParam("targetUuid") String targetUuid,
            @RequestParam(value = "photoTag", defaultValue = "general") String photoTag,
            @RequestParam(value = "surveyorName", defaultValue = "") String surveyorName,
            @RequestParam(value = "deviceId", defaultValue = "") String deviceId,
            @RequestParam("file") MultipartFile file,
            HttpServletRequest request) throws IOException {
        checkRateLimit("FILE", shareToken, request, FILE_LIMIT_PER_MIN);
        SlSurveyShare share = shareService.requireValidShare(shareToken, true);
        String uploadBy = "share:" + (surveyorName != null ? surveyorName.trim() : "");
        SlSurveyFile saved = fileAndExportService.uploadPhoto(
                share.getProjectId(), fileUuid, targetType, targetUuid, photoTag,
                surveyorName, deviceId, uploadBy, file, true);
        return AjaxResult.success("现场照片上传成功", saved);
    }

    @GetMapping("/{shareToken}/files/{fileId}/content")
    public ResponseEntity<Resource> viewPublicPhoto(
            @PathVariable("shareToken") String shareToken,
            @PathVariable("fileId") Long fileId,
            HttpServletRequest request) {
        checkRateLimit("READ", shareToken, request, READ_LIMIT_PER_MIN);
        SlSurveyShare share = shareService.requireValidShare(shareToken, false);
        StreetlightFileAndExportService.FileResourceBundle bundle =
                fileAndExportService.loadPhotoResource(fileId, share.getProjectId(), true);
        SlSurveyFile meta = bundle.getMeta();
        ContentDisposition disp = ContentDisposition.inline()
                .filename(meta.getOriginalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disp.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .contentType(MediaType.parseMediaType(meta.getContentType()))
                .body(bundle.getResource());
    }

    @DeleteMapping("/{shareToken}/files/{fileId}")
    public AjaxResult deletePublicPhoto(
            @PathVariable("shareToken") String shareToken,
            @PathVariable("fileId") Long fileId,
            @RequestParam(value = "deviceId", defaultValue = "") String deviceId,
            HttpServletRequest request) {
        checkRateLimit("FILE", shareToken, request, FILE_LIMIT_PER_MIN);
        SlSurveyShare share = shareService.requireValidShare(shareToken, false);
        fileAndExportService.deletePhoto(fileId, share.getProjectId(), deviceId, true);
        return AjaxResult.success("照片已删除");
    }

    /**
     * 公开端天地图降级瓦片代理（凭有效 shareToken 访问，防 Key 泄露）
     */
    @GetMapping("/{shareToken}/tiles/tdt/{layer}/{z}/{x}/{y}")
    public ResponseEntity<byte[]> proxyPublicTile(
            @PathVariable("shareToken") String shareToken,
            @PathVariable("layer") String layer,
            @PathVariable("z") int z,
            @PathVariable("x") int x,
            @PathVariable("y") int y,
            HttpServletRequest request) {
        checkRateLimit("TILE", shareToken, request, TILE_LIMIT_PER_MIN);
        shareService.requireValidShare(shareToken, false);
        TiandituTileProxyService.TileResult result = tileProxyService.fetchTile(layer, z, x, y);
        if (result.getStatus() == 200 && result.getBody() != null) {
            HttpHeaders headers = new HttpHeaders();
            headers.setCacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePublic().getHeaderValue());
            MediaType mt;
            try {
                mt = MediaType.parseMediaType(result.getContentType());
            } catch (Exception ex) {
                mt = MediaType.IMAGE_JPEG;
            }
            return ResponseEntity.ok().headers(headers).contentType(mt).body(result.getBody());
        }
        return ResponseEntity.status(result.getStatus() > 0 ? result.getStatus() : 502).build();
    }

    private <T> List<T> convertList(Object raw, TypeReference<List<T>> ref) {
        if (raw == null) return Collections.emptyList();
        return objectMapper.convertValue(raw, ref);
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
                throw new StreetlightShareInvalidException(429, "操作过于频繁，请稍后再试！");
            }
            timestamps.addLast(now);
        }
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (request == null) return "unknown";
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.trim().isEmpty()) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        String addr = request.getRemoteAddr();
        return addr != null ? addr : "unknown";
    }

    @ExceptionHandler(StreetlightShareInvalidException.class)
    public AjaxResult handleShareInvalid(StreetlightShareInvalidException ex) {
        return AjaxResult.error(ex.getCode(), ex.getMessage());
    }
}
