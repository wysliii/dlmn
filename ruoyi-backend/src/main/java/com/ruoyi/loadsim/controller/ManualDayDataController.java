package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.domain.ManualDayData;
import com.ruoyi.loadsim.domain.ManualDayDataDto;
import com.ruoyi.loadsim.service.ManualDayDataService;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 手动输入单日 24 点负荷数据控制器
 * 提供接口:
 * - POST /api/loadsim/manualDay : 保存手动单日数据并自动并入聚合数据集
 * - GET /api/loadsim/manualDay/list : 获取当前项目的手动录入单日数据列表
 * - DELETE /api/loadsim/manualDay/{id} : 删除指定手动录入日数据并重算
 */
@RestController
@RequestMapping("/api/loadsim/manualDay")
public class ManualDayDataController {

    private final ManualDayDataService manualDayDataService;
    private final ProjectAccessService projectAccessService;

    public ManualDayDataController(
            ManualDayDataService manualDayDataService,
            ProjectAccessService projectAccessService) {
        this.manualDayDataService = manualDayDataService;
        this.projectAccessService = projectAccessService;
    }

    @PostMapping({"", "/"})
    @PreAuthorize("@ss.hasPermi('loadsim:raw:import') or @ss.hasPermi('loadsim:sim:exec')")
    @Log(title = "手动单日负荷", businessType = BusinessType.INSERT)
    public AjaxResult saveManualDay(@RequestBody ManualDayDataDto dto) {
        if (dto == null) {
            throw new IllegalArgumentException("请求体不能为空！");
        }
        Long pid = projectAccessService.resolveTargetLeafProjectId(dto.getProjectId());
        projectAccessService.checkLeafProjectExecutable(pid);
        dto.setProjectId(pid);
        ManualDayData data = manualDayDataService.saveManualDay(dto);
        return AjaxResult.success("单日负荷数据录入成功，已转换为24点记录并成功并入聚合数据集！", data);
    }

    @GetMapping({"", "/list"})
    @PreAuthorize("@ss.hasPermi('loadsim:raw:list') or @ss.hasPermi('loadsim:sim:list')")
    public AjaxResult listManualDays(@RequestParam(value = "projectId", required = false) Long projectId) {
        Long pid = projectAccessService.resolveTargetLeafProjectId(projectId);
        projectAccessService.checkProjectReadable(pid);
        List<ManualDayData> list = manualDayDataService.listManualDays(pid);
        return AjaxResult.success(list);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@ss.hasPermi('loadsim:raw:remove')")
    @Log(title = "手动单日负荷", businessType = BusinessType.DELETE)
    public AjaxResult deleteManualDay(
            @PathVariable Long id,
            @RequestParam(value = "projectId", required = false) Long projectId) {
        if (projectId != null) {
            projectAccessService.checkLeafProjectExecutable(projectId);
        }
        Long existingPid = manualDayDataService.getManualDayProjectId(id);
        if (existingPid != null) {
            projectAccessService.checkLeafProjectExecutable(existingPid);
        }
        boolean ok = manualDayDataService.deleteManualDay(id, projectId);
        return ok ? AjaxResult.success("已删除该日手动数据并重新计算项目总负荷！") : AjaxResult.error("未找到对应记录");
    }
}
