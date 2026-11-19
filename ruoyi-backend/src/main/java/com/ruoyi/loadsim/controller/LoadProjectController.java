package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.ProjectSharedContextService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 电力负荷项目维度管理控制器
 */
@RestController
@RequestMapping("/api/loadsim/project")
public class LoadProjectController {

    private final LoadProjectService projectService;
    private final ProjectSharedContextService sharedContextService;

    public LoadProjectController(LoadProjectService projectService, ProjectSharedContextService sharedContextService) {
        this.projectService = projectService;
        this.sharedContextService = sharedContextService;
    }

    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermi('loadsim:project:list')")
    public AjaxResult listProjects() {
        return AjaxResult.success(projectService.listProjects());
    }

    @GetMapping("/shared-context")
    @PreAuthorize("@ss.hasPermi('loadsim:project:list')")
    public AjaxResult getSharedContext(@RequestParam(value = "projectId", defaultValue = "1") Long projectId) {
        return AjaxResult.success(sharedContextService.getSharedContext(projectId));
    }

    @GetMapping("/{projectId}/shared-context")
    @PreAuthorize("@ss.hasPermi('loadsim:project:list')")
    public AjaxResult getSharedContextByPath(@PathVariable Long projectId) {
        return AjaxResult.success(sharedContextService.getSharedContext(projectId));
    }

    @GetMapping("/{projectId}")
    @PreAuthorize("@ss.hasPermi('loadsim:project:list')")
    public AjaxResult getProject(@PathVariable Long projectId) {
        return AjaxResult.success(projectService.getProject(projectId));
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

    @DeleteMapping("/{projectId}")
    @PreAuthorize("@ss.hasPermi('loadsim:project:remove')")
    @Log(title = "负荷项目管理", businessType = BusinessType.DELETE)
    public AjaxResult deleteProject(@PathVariable Long projectId) {
        projectService.deleteProject(projectId);
        return AjaxResult.success("已删除该项目及其关联负荷数据！");
    }
}
