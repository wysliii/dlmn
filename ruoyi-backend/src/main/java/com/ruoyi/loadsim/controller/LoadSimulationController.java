package com.ruoyi.loadsim.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadSimTask;
import com.ruoyi.loadsim.domain.SimulationRequestDto;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadSimulationService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;

/**
 * 8760 小时全年负荷时序模拟控制器（按项目 projectId 区分）
 */
@RestController
@RequestMapping("/api/loadsim/simulate")
public class LoadSimulationController {

    private final LoadSimulationService simulationService;
    private final LoadProjectService projectService;

    public LoadSimulationController(LoadSimulationService simulationService, LoadProjectService projectService) {
        this.simulationService = simulationService;
        this.projectService = projectService;
    }

    @PostMapping("/generate8760")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:exec')")
    public AjaxResult generate8760(@RequestBody SimulationRequestDto request) {
        LoadSimTask task = simulationService.generate8760Simulation(request);
        return AjaxResult.success("已为当前项目成功生成 " + task.getSimYear() + " 年 " + task.getTotalHours() + " 小时负荷数据！", task);
    }

    @GetMapping("/tasks")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:list')")
    public AjaxResult listTasks(@RequestParam(required = false) Long projectId) {
        return AjaxResult.success(simulationService.listTasks(projectId));
    }

    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:list')")
    public AjaxResult queryPage(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long taskId,
            @RequestParam(required = false) Integer monthNum,
            @RequestParam(required = false) String dataDate,
            @RequestParam(required = false) String dayType,
            @RequestParam(required = false) String dataSourceType,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "24") int pageSize) {
        return AjaxResult.success(simulationService.queryPage(
                projectId, taskId, monthNum, dataDate, dayType, dataSourceType, pageNum, pageSize));
    }

    @GetMapping("/analytics")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:list')")
    public AjaxResult getAnalytics(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long taskId,
            @RequestParam(required = false) Integer focusMonth,
            @RequestParam(required = false) String focusDate) {
        return AjaxResult.success(simulationService.getChartAnalytics(projectId, taskId, focusMonth, focusDate));
    }

    @GetMapping("/export/csv")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:export')")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long taskId,
            @RequestParam(defaultValue = "false") boolean includeMeta) throws Exception {
        byte[] bytes = simulationService.exportCsvBytes(projectId, taskId, includeMeta);
        LoadProject proj = projectService.getProject(projectId);
        String projName = proj != null ? proj.getProjectName() : "电力负荷项目";
        String filename = URLEncoder.encode(projName + "_8760小时负荷表.csv", "UTF-8");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(bytes);
    }

    @GetMapping("/export/excel")
    @PreAuthorize("@ss.hasPermi('loadsim:sim:export')")
    public ResponseEntity<byte[]> exportExcel(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long taskId,
            @RequestParam(defaultValue = "false") boolean includeMeta) throws Exception {
        byte[] bytes = simulationService.exportExcelBytes(projectId, taskId, includeMeta);
        LoadProject proj = projectService.getProject(projectId);
        String projName = proj != null ? proj.getProjectName() : "电力负荷项目";
        String filename = URLEncoder.encode(projName + "_8760小时负荷表.xlsx", "UTF-8");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }
}
