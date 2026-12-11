package com.ruoyi.loadsim.streetlight.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.streetlight.domain.SlCabinet;
import com.ruoyi.loadsim.streetlight.domain.SlExportTask;
import com.ruoyi.loadsim.streetlight.domain.SlPole;
import com.ruoyi.loadsim.streetlight.domain.SlRoad;
import com.ruoyi.loadsim.streetlight.domain.SlSurveyFile;
import com.ruoyi.loadsim.streetlight.service.StreetlightFileAndExportService;
import com.ruoyi.loadsim.streetlight.service.StreetlightShareService;
import com.ruoyi.loadsim.streetlight.service.StreetlightSurveyService;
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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 路灯前期普查建档与地图台账鉴权控制器 (/api/loadsim/streetlight)
 */
@RestController
@RequestMapping("/api/loadsim/streetlight")
public class StreetlightSurveyController {

    private final StreetlightSurveyService surveyService;
    private final StreetlightShareService shareService;
    private final StreetlightFileAndExportService fileAndExportService;
    private final ObjectMapper objectMapper;

    public StreetlightSurveyController(
            StreetlightSurveyService surveyService,
            StreetlightShareService shareService,
            StreetlightFileAndExportService fileAndExportService,
            ObjectMapper objectMapper) {
        this.surveyService = surveyService;
        this.shareService = shareService;
        this.fileAndExportService = fileAndExportService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/overview")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:view')")
    public AjaxResult listOverview(
            @RequestParam(value = "projectId", required = false) Long projectId,
            @RequestParam(value = "district", required = false) String district,
            @RequestParam(value = "roadName", required = false) String roadName,
            @RequestParam(value = "auditStatus", required = false) String auditStatus,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "onlyNeedFix", required = false) Boolean onlyNeedFix,
            @RequestParam(value = "onlyFault", required = false) Boolean onlyFault) {
        return AjaxResult.success(surveyService.listOverview(projectId, district, roadName, auditStatus, keyword, onlyNeedFix, onlyFault));
    }

    @GetMapping("/dashboard")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:view')")
    public AjaxResult getDashboard(@RequestParam(value = "projectId", required = false) Long projectId) {
        return AjaxResult.success(surveyService.getDashboardStats(projectId));
    }

    @PostMapping("/sync-batch")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:edit')")
    @Log(title = "路灯普查", businessType = BusinessType.UPDATE, isSaveResponseData = false)
    public AjaxResult syncBatch(@RequestBody Map<String, Object> body) {
        Long projectId = parseLong(body.get("projectId"));
        List<SlCabinet> cabinets = convertList(body.get("cabinets"), new TypeReference<List<SlCabinet>>() {});
        List<SlRoad> roads = convertList(body.get("roads"), new TypeReference<List<SlRoad>>() {});
        List<SlPole> poles = convertList(body.get("poles"), new TypeReference<List<SlPole>>() {});
        return AjaxResult.success("批量同步完成",
                surveyService.syncBatch(projectId, cabinets, roads, poles, currentUsername(), null));
    }

    @PostMapping("/cabinet/save")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:edit')")
    @Log(title = "路灯配电箱", businessType = BusinessType.UPDATE)
    public AjaxResult saveCabinet(@RequestBody SlCabinet cabinet) {
        return AjaxResult.success("配电箱已保存",
                surveyService.saveCabinet(cabinet.getProjectId(), cabinet, currentUsername(), null));
    }

    @PostMapping("/road/save")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:edit')")
    @Log(title = "路灯路段", businessType = BusinessType.UPDATE)
    public AjaxResult saveRoad(@RequestBody SlRoad road) {
        return AjaxResult.success("路段模板已保存",
                surveyService.saveRoad(road.getProjectId(), road, currentUsername(), null));
    }

    @PostMapping("/pole/save")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:edit')")
    @Log(title = "路灯灯杆", businessType = BusinessType.UPDATE)
    public AjaxResult savePole(@RequestBody SlPole pole) {
        return AjaxResult.success("灯杆点位已保存",
                surveyService.savePole(pole.getProjectId(), pole, currentUsername(), null));
    }

    @PostMapping("/pole/batch-update")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:edit')")
    @Log(title = "路灯批量纠偏", businessType = BusinessType.UPDATE)
    public AjaxResult batchUpdatePoles(@RequestBody Map<String, Object> body) {
        Long projectId = parseLong(body.get("projectId"));
        List<Long> poleIds = parseLongList(body.get("poleIds"));
        String district = body.containsKey("district") && body.get("district") != null ? String.valueOf(body.get("district")) : null;
        String roadName = body.get("roadName") != null ? String.valueOf(body.get("roadName")) : null;
        String roadUuid = body.containsKey("roadUuid") ? (body.get("roadUuid") != null ? String.valueOf(body.get("roadUuid")) : "") : null;
        String cabinetUuid = body.containsKey("cabinetUuid") ? (body.get("cabinetUuid") != null ? String.valueOf(body.get("cabinetUuid")) : "") : null;
        int updated = surveyService.batchUpdatePoles(projectId, poleIds, district, roadName, roadUuid, cabinetUuid, currentUsername());
        return AjaxResult.success("已批量纠偏 " + updated + " 根灯杆", Collections.singletonMap("updatedCount", updated));
    }

    @PutMapping("/coords")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:edit')")
    @Log(title = "路灯坐标纠偏", businessType = BusinessType.UPDATE)
    public AjaxResult updateCoords(@RequestBody Map<String, Object> body) {
        Long projectId = parseLong(body.get("projectId"));
        String targetType = body.get("targetType") != null ? String.valueOf(body.get("targetType")) : "";
        Long targetId = parseLong(body.get("targetId"));
        BigDecimal lng = parseDecimal(body.get("longitude"));
        BigDecimal lat = parseDecimal(body.get("latitude"));
        surveyService.updateCoords(projectId, targetType, targetId, lng, lat, currentUsername());
        return AjaxResult.success("坐标纠偏已保存");
    }

    @PostMapping("/audit")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:audit')")
    @Log(title = "路灯普查审核转正", businessType = BusinessType.UPDATE)
    public AjaxResult batchAudit(@RequestBody Map<String, Object> body) {
        Long projectId = parseLong(body.get("projectId"));
        String targetType = body.get("targetType") != null ? String.valueOf(body.get("targetType")) : "";
        List<Long> ids = parseLongList(body.get("ids"));
        String auditStatus = body.get("auditStatus") != null ? String.valueOf(body.get("auditStatus")) : "APPROVED";
        String auditRemark = body.get("auditRemark") != null ? String.valueOf(body.get("auditRemark")) : "";
        boolean promote = Boolean.TRUE.equals(body.get("promoteToActive"));
        int cnt = surveyService.batchAudit(projectId, targetType, ids, auditStatus, auditRemark, promote, currentUsername());
        return AjaxResult.success("已审核更新 " + cnt + " 条记录", Collections.singletonMap("updatedCount", cnt));
    }

    @DeleteMapping("/{targetType}/{id}")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:remove')")
    @Log(title = "路灯普查删除", businessType = BusinessType.DELETE)
    public AjaxResult deleteRecord(
            @PathVariable("targetType") String targetType,
            @PathVariable("id") Long id,
            @RequestParam("projectId") Long projectId) {
        surveyService.deleteTarget(projectId, targetType, id, null, null);
        return AjaxResult.success("记录已删除");
    }

    // ==================== 照片安全读写 ====================

    @GetMapping("/files")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:view')")
    public AjaxResult listFiles(
            @RequestParam("projectId") Long projectId,
            @RequestParam(value = "targetType", required = false) String targetType,
            @RequestParam(value = "targetUuid", required = false) String targetUuid) {
        return AjaxResult.success(fileAndExportService.listTargetPhotos(projectId, targetType, targetUuid, false));
    }

    @PostMapping("/files/upload")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:edit')")
    @Log(title = "路灯照片上传", businessType = BusinessType.IMPORT, isSaveResponseData = false)
    public AjaxResult uploadPhoto(
            @RequestParam("projectId") Long projectId,
            @RequestParam(value = "fileUuid", required = false) String fileUuid,
            @RequestParam("targetType") String targetType,
            @RequestParam("targetUuid") String targetUuid,
            @RequestParam(value = "photoTag", defaultValue = "general") String photoTag,
            @RequestParam("file") MultipartFile file) throws IOException {
        SlSurveyFile saved = fileAndExportService.uploadPhoto(
                projectId, fileUuid, targetType, targetUuid, photoTag,
                currentUsername(), "", currentUsername(), file, false);
        return AjaxResult.success("照片上传成功", saved);
    }

    @GetMapping("/files/{fileId}/content")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:view')")
    public ResponseEntity<Resource> downloadPhoto(
            @PathVariable("fileId") Long fileId,
            @RequestParam(value = "download", defaultValue = "false") boolean download) {
        StreetlightFileAndExportService.FileResourceBundle bundle = fileAndExportService.loadPhotoResource(fileId, null, false);
        SlSurveyFile meta = bundle.getMeta();
        ContentDisposition disp = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(meta.getOriginalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disp.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .contentType(MediaType.parseMediaType(meta.getContentType()))
                .body(bundle.getResource());
    }

    @DeleteMapping("/files/{fileId}")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:remove')")
    @Log(title = "路灯照片删除", businessType = BusinessType.DELETE)
    public AjaxResult deletePhoto(@PathVariable("fileId") Long fileId) {
        fileAndExportService.deletePhoto(fileId, null, null, false);
        return AjaxResult.success("照片已删除");
    }

    // ==================== 微信扫码多二维码分享管理 ====================

    @GetMapping("/shares")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:share')")
    public AjaxResult listShares(@RequestParam("projectId") Long projectId) {
        return AjaxResult.success(shareService.listShares(projectId));
    }

    @PostMapping("/shares/save")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:share')")
    @Log(title = "路灯扫码外链配置", businessType = BusinessType.UPDATE)
    public AjaxResult saveShare(@RequestBody Map<String, Object> body) {
        return AjaxResult.success("采集二维码配置已保存", shareService.saveShare(body, currentUsername()));
    }

    @PostMapping("/shares/reset-token")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:share')")
    @Log(title = "路灯扫码令牌重置", businessType = BusinessType.UPDATE)
    public AjaxResult resetShareToken(@RequestBody Map<String, Object> body) {
        Long projectId = parseLong(body.get("projectId"));
        Long shareId = parseLong(body.get("shareId"));
        return AjaxResult.success("二维码令牌已重置，旧码已立即作废",
                shareService.resetShareToken(projectId, shareId, currentUsername()));
    }

    @DeleteMapping("/shares/{shareId}")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:share')")
    @Log(title = "路灯扫码外链删除", businessType = BusinessType.DELETE)
    public AjaxResult deleteShare(@PathVariable("shareId") Long shareId, @RequestParam("projectId") Long projectId) {
        shareService.deleteShare(projectId, shareId);
        return AjaxResult.success("采集二维码已删除");
    }

    // ==================== 三类标准化导出（Excel / GeoJSON / KML / 照片ZIP） ====================

    @GetMapping("/export/excel")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:export')")
    @Log(title = "路灯Excel台账导出", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportExcel(@RequestParam(value = "projectId", required = false) Long projectId) throws IOException {
        byte[] bytes = fileAndExportService.exportExcelLedger(projectId);
        ContentDisposition disp = ContentDisposition.attachment()
                .filename("路灯普查摸底台账与功率测算.xlsx", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disp.toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }

    @GetMapping("/export/geojson")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:export')")
    @Log(title = "路灯GeoJSON导出", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportGeoJson(@RequestParam(value = "projectId", required = false) Long projectId) throws IOException {
        byte[] bytes = fileAndExportService.exportGeoJson(projectId);
        ContentDisposition disp = ContentDisposition.attachment()
                .filename("路灯普查GIS点位_WGS84.geojson", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disp.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .body(bytes);
    }

    @GetMapping("/export/kml")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:export')")
    @Log(title = "路灯KML导出", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportKml(@RequestParam(value = "projectId", required = false) Long projectId) {
        byte[] bytes = fileAndExportService.exportKml(projectId);
        ContentDisposition disp = ContentDisposition.attachment()
                .filename("路灯普查GIS点位_WGS84.kml", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disp.toString())
                .contentType(MediaType.parseMediaType("application/vnd.google-earth.kml+xml;charset=UTF-8"))
                .body(bytes);
    }

    @GetMapping("/export/photos-instant")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:export')")
    @Log(title = "路灯照片即时打包导出", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportInstantPhotos(
            @RequestParam("projectId") Long projectId,
            @RequestParam(value = "district", required = false) String district,
            @RequestParam(value = "roadName", required = false) String roadName) throws IOException {
        byte[] bytes = fileAndExportService.exportInstantPhotoZip(projectId, district, roadName);
        ContentDisposition disp = ContentDisposition.attachment()
                .filename("路灯普查现场照片包.zip", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disp.toString())
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(bytes);
    }

    @PostMapping("/export/photos-async")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:export')")
    @Log(title = "路灯全量照片异步打包", businessType = BusinessType.EXPORT)
    public AjaxResult createAsyncPhotoZip(@RequestBody Map<String, Object> body) {
        Long projectId = parseLong(body.get("projectId"));
        String district = body.get("district") != null ? String.valueOf(body.get("district")) : "";
        String roadName = body.get("roadName") != null ? String.valueOf(body.get("roadName")) : "";
        StreetlightSurveyService.ResolvedNodeScope resolved = surveyService.resolveReadableScope(projectId);
        SlExportTask task = fileAndExportService.createPhotoZipTask(resolved.getNode().getProjectId(), district, roadName, currentUsername());
        fileAndExportService.runPhotoZipTaskAsync(task.getTaskId(), resolved.getNode().getProjectId(), resolved.getLeafProjectIds(), district, roadName);
        return AjaxResult.success("后台照片打包任务已启动，请稍后刷新下载", task);
    }

    @GetMapping("/export/tasks")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:export')")
    public AjaxResult listExportTasks(@RequestParam("projectId") Long projectId) {
        return AjaxResult.success(fileAndExportService.listExportTasks(projectId));
    }

    @GetMapping("/export/tasks/{taskId}")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:export')")
    public AjaxResult getExportTask(@PathVariable("taskId") Long taskId) {
        return AjaxResult.success(fileAndExportService.getExportTask(taskId));
    }

    @GetMapping("/export/tasks/{taskId}/download")
    @PreAuthorize("@ss.hasPermi('loadsim:streetlight:export')")
    public ResponseEntity<Resource> downloadExportTask(@PathVariable("taskId") Long taskId) {
        Resource res = fileAndExportService.loadExportTaskResource(taskId);
        ContentDisposition disp = ContentDisposition.attachment()
                .filename("路灯普查全量现场照片包_#" + taskId + ".zip", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disp.toString())
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(res);
    }

    private <T> List<T> convertList(Object raw, TypeReference<List<T>> ref) {
        if (raw == null) return Collections.emptyList();
        return objectMapper.convertValue(raw, ref);
    }

    private Long parseLong(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number) return ((Number) raw).longValue();
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : Long.parseLong(s);
    }

    private BigDecimal parseDecimal(Object raw) {
        if (raw == null) return null;
        if (raw instanceof BigDecimal) return (BigDecimal) raw;
        return new BigDecimal(String.valueOf(raw).trim());
    }

    private List<Long> parseLongList(Object raw) {
        if (!(raw instanceof Collection)) return Collections.emptyList();
        List<Long> ids = new ArrayList<>();
        for (Object o : (Collection<?>) raw) {
            Long v = parseLong(o);
            if (v != null) ids.add(v);
        }
        return ids;
    }

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getName() != null ? auth.getName() : "admin";
    }
}
