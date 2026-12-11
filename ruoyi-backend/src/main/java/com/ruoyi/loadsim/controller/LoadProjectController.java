package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.ProjectSharedContextService;
import com.ruoyi.loadsim.service.ProjectTreeSummaryService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 电力负荷项目维度管理、树级结构维护与汇总统计导出控制器
 */
@RestController
@RequestMapping("/api/loadsim/project")
public class LoadProjectController {

    private final LoadProjectService projectService;
    private final ProjectSharedContextService sharedContextService;
    private final ProjectTreeSummaryService treeSummaryService;

    public LoadProjectController(
            LoadProjectService projectService,
            ProjectSharedContextService sharedContextService,
            ProjectTreeSummaryService treeSummaryService) {
        this.projectService = projectService;
        this.sharedContextService = sharedContextService;
        this.treeSummaryService = treeSummaryService;
    }

    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermi('loadsim:project:list') or @ss.hasPermi('loadsim:home:view')")
    public AjaxResult listProjects() {
        return AjaxResult.success(projectService.listProjects());
    }

    @GetMapping("/tree")
    @PreAuthorize("@ss.hasPermi('loadsim:project:list') or @ss.hasPermi('loadsim:home:view')")
    public AjaxResult listProjectTree() {
        return AjaxResult.success(projectService.listProjectTree());
    }

    @GetMapping("/shared-context")
    @PreAuthorize("@ss.hasPermi('loadsim:project:list')")
    public AjaxResult getSharedContext(@RequestParam(value = "projectId", required = false) Long projectId) {
        return AjaxResult.success(sharedContextService.getSharedContext(projectId));
    }

    @GetMapping("/{projectId:\\d+}/shared-context")
    @PreAuthorize("@ss.hasPermi('loadsim:project:list')")
    public AjaxResult getSharedContextByPath(@PathVariable Long projectId) {
        return AjaxResult.success(sharedContextService.getSharedContext(projectId));
    }

    @GetMapping("/{projectId:\\d+}")
    @PreAuthorize("@ss.hasPermi('loadsim:project:list')")
    public AjaxResult getProject(@PathVariable Long projectId) {
        return AjaxResult.success(projectService.getProject(projectId));
    }

    @GetMapping("/{groupId:\\d+}/group-config")
    @PreAuthorize("@ss.hasPermi('loadsim:project:list')")
    public AjaxResult getGroupSharedConfig(@PathVariable Long groupId) {
        return AjaxResult.success(projectService.getGroupSharedConfig(groupId));
    }

    @PostMapping("/{groupId:\\d+}/group-config")
    @PreAuthorize("@ss.hasPermi('loadsim:project:edit')")
    @Log(title = "分组共享配置", businessType = BusinessType.UPDATE)
    public AjaxResult saveGroupSharedConfig(
            @PathVariable Long groupId,
            @RequestBody(required = false) Map<String, Object> body) {
        return AjaxResult.success("分组共享配置保存并联动生效！",
                projectService.saveGroupSharedConfig(groupId, body != null ? body : Collections.emptyMap()));
    }

    @PostMapping("/create")
    @PreAuthorize("@ss.hasPermi('loadsim:project:add')")
    @Log(title = "负荷项目管理", businessType = BusinessType.INSERT)
    public AjaxResult createProject(@RequestBody LoadProject project) {
        LoadProject created = projectService.createProject(project);
        return AjaxResult.success("项目 [" + created.getProjectName() + "] 创建成功！", created);
    }

    @PutMapping("/update")
    @PreAuthorize("@ss.hasPermi('loadsim:project:edit')")
    @Log(title = "负荷项目管理", businessType = BusinessType.UPDATE)
    public AjaxResult updateProject(@RequestBody LoadProject project) {
        LoadProject updated = projectService.updateProject(project);
        return AjaxResult.success("项目信息更新成功！", updated);
    }

    @PutMapping("/move")
    @PreAuthorize("@ss.hasPermi('loadsim:project:edit')")
    @Log(title = "负荷项目管理", businessType = BusinessType.UPDATE)
    public AjaxResult moveProject(@RequestBody Map<String, Object> body) {
        Long projectId = parseLong(body != null ? body.get("projectId") : null);
        Long targetParentId = parseLong(body != null ? body.get("targetParentId") : null);
        Integer orderNum = parseInteger(body != null ? body.get("orderNum") : null);
        LoadProject moved = projectService.moveProject(projectId, targetParentId, orderNum);
        return AjaxResult.success("节点层级已更新！", moved);
    }

    @PutMapping("/batch-move")
    @PreAuthorize("@ss.hasPermi('loadsim:project:edit')")
    @Log(title = "负荷项目管理", businessType = BusinessType.UPDATE)
    public AjaxResult batchMoveProjects(@RequestBody Map<String, Object> body) {
        List<Long> projectIds = parseLongList(body != null ? body.get("projectIds") : null);
        Long targetParentId = parseLong(body != null ? body.get("targetParentId") : null);
        int movedCount = projectService.batchMoveProjects(projectIds, targetParentId);
        return AjaxResult.success("已成功调整 " + movedCount + " 个项目/分组的归属层级！", movedCount);
    }

    @DeleteMapping("/{projectId:\\d+}")
    @PreAuthorize("@ss.hasPermi('loadsim:project:remove')")
    @Log(title = "负荷项目管理", businessType = BusinessType.DELETE)
    public AjaxResult deleteProject(@PathVariable Long projectId) {
        projectService.deleteProject(projectId);
        return AjaxResult.success("已删除该项目及其关联负荷数据！");
    }

    // ==================== 树级统计汇总与总表导出 ====================

    @GetMapping("/tree-summary")
    @PreAuthorize("@ss.hasPermi('loadsim:project:summary')")
    public AjaxResult getTreeSummary(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Integer simYear,
            @RequestParam(defaultValue = "false") Boolean onlyCalculated,
            @RequestParam(required = false) String selectedProjectIds,
            @RequestParam(defaultValue = "INDEPENDENT_SUM") String aggregationMode) {
        List<Long> selectedIds = parseCommaIds(selectedProjectIds);
        return AjaxResult.success(treeSummaryService.getTreeSummary(projectId, simYear, onlyCalculated, selectedIds, aggregationMode));
    }

    @PostMapping("/tree-summary/execute")
    @PreAuthorize("@ss.hasPermi('loadsim:project:summary')")
    @Log(title = "项目树级统计", businessType = BusinessType.EXECUTE)
    public AjaxResult executeTreeSummary(@RequestBody(required = false) Map<String, Object> body) {
        Long projectId = parseLong(body != null ? body.get("projectId") : null);
        Integer simYear = parseInteger(body != null ? body.get("simYear") : null);
        Boolean onlyCalculated = parseBoolean(body != null ? body.get("onlyCalculated") : null, false);
        Boolean recalcMissing = parseBoolean(body != null ? body.get("recalcMissing") : null, false);
        List<Long> selectedIds = parseLongList(body != null ? body.get("selectedProjectIds") : null);
        String aggregationMode = body != null && body.get("aggregationMode") != null
                ? String.valueOf(body.get("aggregationMode")) : "INDEPENDENT_SUM";
        Map<String, Object> summary = treeSummaryService.executeTreeSummary(
                projectId, simYear, onlyCalculated, recalcMissing, selectedIds, aggregationMode);
        return AjaxResult.success("项目树级合并统计完成！", summary);
    }

    @GetMapping("/tree-summary/export")
    @PreAuthorize("@ss.hasPermi('loadsim:project:export')")
    @Log(title = "项目树级统计", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportTreeSummaryGet(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Integer simYear,
            @RequestParam(defaultValue = "false") Boolean onlyCalculated,
            @RequestParam(defaultValue = "false") Boolean includeHourly8760,
            @RequestParam(required = false) String selectedProjectIds,
            @RequestParam(defaultValue = "INDEPENDENT_SUM") String aggregationMode) throws Exception {
        List<Long> selectedIds = parseCommaIds(selectedProjectIds);
        byte[] bytes = treeSummaryService.exportTreeSummaryExcel(
                projectId, simYear, onlyCalculated, includeHourly8760, selectedIds, aggregationMode);
        return buildExcelResponse(bytes, projectId, simYear);
    }

    @PostMapping("/tree-summary/export")
    @PreAuthorize("@ss.hasPermi('loadsim:project:export')")
    @Log(title = "项目树级统计", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportTreeSummaryPost(@RequestBody(required = false) Map<String, Object> body) throws Exception {
        Long projectId = parseLong(body != null ? body.get("projectId") : null);
        Integer simYear = parseInteger(body != null ? body.get("simYear") : null);
        Boolean onlyCalculated = parseBoolean(body != null ? body.get("onlyCalculated") : null, false);
        Boolean includeHourly8760 = parseBoolean(body != null ? body.get("includeHourly8760") : null, false);
        List<Long> selectedIds = parseLongList(body != null ? body.get("selectedProjectIds") : null);
        String aggregationMode = body != null && body.get("aggregationMode") != null
                ? String.valueOf(body.get("aggregationMode")) : "INDEPENDENT_SUM";
        byte[] bytes = treeSummaryService.exportTreeSummaryExcel(
                projectId, simYear, onlyCalculated, includeHourly8760, selectedIds, aggregationMode);
        return buildExcelResponse(bytes, projectId, simYear);
    }

    private ResponseEntity<byte[]> buildExcelResponse(byte[] bytes, Long projectId, Integer simYear) throws Exception {
        LoadProject root = (projectId != null && projectId > 0L)
                ? projectService.getProject(projectId)
                : projectService.findDefaultRootNode(projectService.listProjectTree());
        String rootName = (root != null && root.getProjectName() != null) ? root.getProjectName() : "项目树";
        String yearSuffix = simYear != null ? ("_" + simYear + "年") : "";
        String fileName = URLEncoder.encode(rootName + "_光伏与负荷树级汇总总表" + yearSuffix + ".xlsx",
                StandardCharsets.UTF_8.name()).replaceAll("\\+", "%20");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + fileName);
        return ResponseEntity.ok().headers(headers).body(bytes);
    }

    private Long parseLong(Object val) {
        if (val == null) return null;
        if (val instanceof Number) return ((Number) val).longValue();
        String s = String.valueOf(val).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        return Long.valueOf(s);
    }

    private Integer parseInteger(Object val) {
        if (val == null) return null;
        if (val instanceof Number) return ((Number) val).intValue();
        String s = String.valueOf(val).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        return Integer.valueOf(s);
    }

    private Boolean parseBoolean(Object val, boolean def) {
        if (val == null) return def;
        if (val instanceof Boolean) return (Boolean) val;
        return "true".equalsIgnoreCase(String.valueOf(val).trim());
    }

    private List<Long> parseLongList(Object raw) {
        if (!(raw instanceof List<?>)) return Collections.emptyList();
        List<Long> ids = new ArrayList<>();
        for (Object item : (List<?>) raw) {
            Long id = parseLong(item);
            if (id != null) ids.add(id);
        }
        return ids;
    }

    private List<Long> parseCommaIds(String raw) {
        if (raw == null || raw.trim().isEmpty()) return Collections.emptyList();
        List<Long> ids = new ArrayList<>();
        for (String part : raw.split(",")) {
            Long id = parseLong(part);
            if (id != null) ids.add(id);
        }
        return ids;
    }
}
