package com.ruoyi.loadsim.heatload.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.*;
import com.ruoyi.loadsim.heatload.service.HeatLoadCalcService;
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
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * 供暖设计热负荷计算器控制器（GB 50736-2012）
 */
@RestController
@RequestMapping("/api/loadsim/heat-load")
public class HeatLoadCalcController {

    private static final long MAX_IMPORT_BYTES = 10L * 1024L * 1024L;
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final HeatLoadCalcService heatLoadCalcService;

    public HeatLoadCalcController(HeatLoadCalcService heatLoadCalcService) {
        this.heatLoadCalcService = heatLoadCalcService;
    }

    @GetMapping("/params")
    @PreAuthorize("@ss.hasPermi('loadsim:heatload:view') or @ss.hasPermi('loadsim:heatpump:view')")
    public AjaxResult getParams() {
        return AjaxResult.success(heatLoadCalcService.getParamsPayload());
    }

    @GetMapping("/detail")
    @PreAuthorize("@ss.hasPermi('loadsim:heatload:view') or @ss.hasPermi('loadsim:heatpump:view')")
    public AjaxResult getDetail(@RequestParam(value = "projectId", required = false) Long projectId) {
        return AjaxResult.success(heatLoadCalcService.getDetail(projectId));
    }

    @GetMapping("/prefill-diff")
    @PreAuthorize("@ss.hasPermi('loadsim:heatload:view') or @ss.hasPermi('loadsim:heatpump:view')")
    public AjaxResult getPrefillDiff(
            @RequestParam("projectId") Long projectId,
            @RequestParam(value = "scenarioKey", required = false) String scenarioKey) {
        return AjaxResult.success(heatLoadCalcService.getPrefillDiff(projectId, scenarioKey));
    }

    @PostMapping("/calculate")
    @PreAuthorize("@ss.hasPermi('loadsim:heatload:view') or @ss.hasPermi('loadsim:heatpump:view')")
    public AjaxResult calculate(@RequestBody HeatLoadConfig config) {
        return AjaxResult.success(heatLoadCalcService.calculate(config, currentUser()));
    }

    @PostMapping("/save")
    @PreAuthorize("@ss.hasPermi('loadsim:heatload:edit')")
    @Log(title = "供暖设计热负荷计算", businessType = BusinessType.UPDATE)
    public AjaxResult save(@RequestBody SaveRequest request) {
        if (request == null || request.getProjectId() == null) {
            return AjaxResult.error(400, "项目ID不能为空");
        }
        return AjaxResult.success("供暖设计热负荷计算方案已保存",
                heatLoadCalcService.save(request.getProjectId(), request.getConfig(), currentUser()));
    }

    @PostMapping("/prefill-ack")
    @PreAuthorize("@ss.hasPermi('loadsim:heatload:edit')")
    @Log(title = "忽略热负荷上游变更提示", businessType = BusinessType.UPDATE)
    public AjaxResult acknowledgeUpstream(@RequestBody Map<String, Object> body) {
        Long projectId = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        if (projectId == null) {
            return AjaxResult.error(400, "项目ID不能为空");
        }
        heatLoadCalcService.acknowledgeUpstreamChange(projectId, currentUser());
        return AjaxResult.success("已忽略本次上游变更提醒");
    }

    @PostMapping("/import/excel")
    @PreAuthorize("@ss.hasPermi('loadsim:heatload:edit')")
    @Log(title = "导入供暖热负荷Excel计算表", businessType = BusinessType.IMPORT)
    public AjaxResult importExcel(@RequestParam("file") MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            return AjaxResult.error(400, "请选择要导入的 Excel 文件");
        }
        if (file.getSize() > MAX_IMPORT_BYTES) {
            return AjaxResult.error(400, "导入文件过大，请控制在 10MB 以内");
        }
        String fn = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase(Locale.ROOT) : "";
        if (!fn.endsWith(".xlsx") && !fn.endsWith(".xls")) {
            return AjaxResult.error(400, "仅支持 .xlsx 或 .xls 格式的供暖热负荷计算表");
        }
        return AjaxResult.success("Excel 热区参数解析成功",
                heatLoadCalcService.importExcelScenario(file.getInputStream(), currentUser()));
    }

    @PostMapping("/export/pdf")
    @PreAuthorize("@ss.hasPermi('loadsim:heatload:export')")
    @Log(title = "导出供暖设计热负荷计算书PDF", businessType = BusinessType.EXPORT)
    public ResponseEntity<byte[]> exportPdf(@RequestBody ExportPdfRequest req) throws IOException {
        byte[] bytes = heatLoadCalcService.exportPdf(req != null ? req : new ExportPdfRequest(), currentUser());
        String pName = req != null && req.getReportMeta() != null && req.getReportMeta().getProjectTitle() != null
                && !req.getReportMeta().getProjectTitle().trim().isEmpty()
                ? req.getReportMeta().getProjectTitle().trim()
                : heatLoadCalcService.resolveProjectName(req != null ? req.getProjectId() : null);
        String filename = sanitizeFilename("供暖设计热负荷计算书_" + pName + "_" + LocalDate.now().format(FILE_DATE) + ".pdf");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.APPLICATION_PDF)
                .body(bytes);
    }

    @GetMapping("/export/excel")
    @PreAuthorize("@ss.hasPermi('loadsim:heatload:export')")
    @Log(title = "导出供暖热负荷6-Sheet活公式Excel", businessType = BusinessType.EXPORT)
    public ResponseEntity<byte[]> exportExcel(
            @RequestParam("projectId") Long projectId,
            @RequestParam(value = "scenarioKey", required = false) String scenarioKey) throws IOException {
        byte[] bytes = heatLoadCalcService.exportExcel(projectId, scenarioKey, currentUser());
        String pName = heatLoadCalcService.resolveProjectName(projectId);
        String filename = sanitizeFilename("供暖设计热负荷计算器_" + pName + "_" + LocalDate.now().format(FILE_DATE) + ".xlsx");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }

    @GetMapping("/export/csv")
    @PreAuthorize("@ss.hasPermi('loadsim:heatload:export')")
    @Log(title = "导出供暖热负荷结果明细CSV", businessType = BusinessType.EXPORT)
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam("projectId") Long projectId,
            @RequestParam(value = "scenarioKey", required = false) String scenarioKey) {
        byte[] bytes = heatLoadCalcService.exportCsv(projectId, scenarioKey, currentUser());
        String pName = heatLoadCalcService.resolveProjectName(projectId);
        String filename = sanitizeFilename("热负荷结果明细_" + pName + "_" + LocalDate.now().format(FILE_DATE) + ".csv");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(bytes);
    }

    private String currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getName() != null ? auth.getName() : "system";
    }

    private static String sanitizeFilename(String name) {
        return name.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_");
    }
}
