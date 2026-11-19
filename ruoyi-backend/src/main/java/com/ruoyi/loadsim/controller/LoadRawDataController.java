package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.service.LoadRawImportService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * 原始 24 小时电力负荷表导入与管理控制器（按项目 projectId 区分）
 */
@RestController
@RequestMapping("/api/loadsim/raw")
public class LoadRawDataController {

    private final LoadRawImportService rawImportService;

    public LoadRawDataController(LoadRawImportService rawImportService) {
        this.rawImportService = rawImportService;
    }

    @GetMapping("/batches")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:list')")
    public AjaxResult listBatches(@RequestParam(required = false) Long projectId) {
        return AjaxResult.success(rawImportService.listBatches(projectId));
    }

    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:list')")
    public AjaxResult listRawData(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long batchId,
            @RequestParam(required = false) String dataDate) {
        return AjaxResult.success(rawImportService.listRawData(projectId, batchId, dataDate));
    }

    @PostMapping("/import")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:import')")
    @Log(title = "原始负荷导入", businessType = BusinessType.IMPORT)
    public AjaxResult importFiles(
            @RequestParam(value = "projectId", defaultValue = "1") Long projectId,
            @RequestParam("files") MultipartFile[] files,
            @RequestParam(required = false) String meterName,
            @RequestParam(required = false) String meterCode,
            @RequestParam(required = false) String remark,
            @RequestParam(value = "treatFilesAsDistinctMeters", defaultValue = "false") boolean treatFilesAsDistinctMeters) throws Exception {
        Map<String, Object> res = rawImportService.importFiles(
                projectId, files, meterName, meterCode, remark, treatFilesAsDistinctMeters);
        return AjaxResult.success("成功导入 " + res.get("importedFileCount") + " 份负荷表到当前项目并完成同一时刻功率累加！", res);
    }

    @PostMapping("/import-text")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:import')")
    @Log(title = "原始负荷导入", businessType = BusinessType.IMPORT)
    public AjaxResult importCsvText(@RequestBody Map<String, Object> body) {
        Long projectId = body.get("projectId") != null ? Long.valueOf(body.get("projectId").toString()) : 1L;
        String csvText = (String) body.get("csvText");
        String fileName = (String) body.get("fileName");
        String meterName = (String) body.get("meterName");
        String meterCode = (String) body.get("meterCode");
        String remark = (String) body.get("remark");
        Map<String, Object> res = rawImportService.importCsvText(projectId, csvText, fileName, meterName, meterCode, remark);
        return AjaxResult.success("成功解析导入 " + res.get("importedRecordCount") + " 条记录到当前项目并完成同一时刻累加！", res);
    }

    @DeleteMapping("/batch/{batchId}")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:remove')")
    @Log(title = "原始负荷导入", businessType = BusinessType.DELETE)
    public AjaxResult deleteBatch(@PathVariable Long batchId) {
        Map<String, Object> res = rawImportService.deleteBatch(batchId);
        return AjaxResult.success("已删除批次并重新计算该项目同一时刻总负荷", res);
    }
}
