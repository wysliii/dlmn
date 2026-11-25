package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.domain.SysLoadCalendar;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.security.PermissionService;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

/**
 * 工作日 / 非工作日节假日日历配置控制器
 */
@RestController
@RequestMapping("/api/loadsim/calendar")
public class LoadCalendarController {

    private final CalendarService calendarService;
    private final ProjectAccessService projectAccessService;
    private final PermissionService permissionService;

    public LoadCalendarController(
            CalendarService calendarService,
            ProjectAccessService projectAccessService,
            PermissionService permissionService) {
        this.calendarService = calendarService;
        this.projectAccessService = projectAccessService;
        this.permissionService = permissionService;
    }

    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:list')")
    public AjaxResult listCalendar(
            @RequestParam(defaultValue = "2026") int year,
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Long projectId) {
        if (projectId != null && projectId > 0L) {
            projectAccessService.checkProjectReadable(projectId);
        }
        return AjaxResult.success(calendarService.listByYearAndMonth(projectId, year, month));
    }

    @PostMapping("/update")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:edit')")
    @Log(title = "工作日历配置", businessType = BusinessType.UPDATE)
    public AjaxResult updateDayType(@RequestBody Map<String, Object> body) {
        Long projectId = parseLongObj(body.get("projectId"));
        checkCalendarWriteAccess(projectId);
        LocalDate date = LocalDate.parse(String.valueOf(body.get("calDate")));
        String dayType = String.valueOf(body.get("dayType"));
        Object hn = body.get("holidayName");
        String holidayName = hn != null ? String.valueOf(hn) : null;
        SysLoadCalendar updated = calendarService.updateDayType(projectId, date, dayType, holidayName);
        String label = "WORKDAY".equals(dayType) ? "工作日" : ("VACATION".equals(dayType) ? "寒暑假/放假" : "非工作日");
        return AjaxResult.success("已更新 " + date + " 为 " + label, updated);
    }

    @PostMapping("/vacation-range")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:edit')")
    @Log(title = "工作日历配置", businessType = BusinessType.UPDATE)
    public AjaxResult markVacationRange(@RequestBody Map<String, Object> body) {
        Long projectId = parseLongObj(body.get("projectId"));
        checkCalendarWriteAccess(projectId);
        LocalDate startDate = LocalDate.parse(String.valueOf(body.get("startDate")));
        LocalDate endDate = LocalDate.parse(String.valueOf(body.get("endDate")));
        String dayType = body.get("dayType") != null ? String.valueOf(body.get("dayType")) : "VACATION";
        String holidayName = body.get("holidayName") != null ? String.valueOf(body.get("holidayName")) : "寒暑假放假";
        int count = calendarService.markDateRange(projectId, startDate, endDate, dayType, holidayName);
        return AjaxResult.success("已批量设置 " + count + " 天（" + startDate + " ~ " + endDate + "）为 " + holidayName, count);
    }

    @PostMapping("/reset")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:edit')")
    @Log(title = "工作日历配置", businessType = BusinessType.CLEAN)
    public AjaxResult resetYearCalendar(
            @RequestParam(defaultValue = "2026") int year,
            @RequestParam(required = false) Long projectId) {
        checkCalendarWriteAccess(projectId);
        calendarService.initYearCalendar(projectId, year);
        String msg = (projectId != null && projectId > 0L)
                ? "已清除该项目在 " + year + " 年的自定义覆盖，恢复全局法定节假日基准！"
                : "已重置 " + year + " 年全局法定节假日与工作日历！";
        return AjaxResult.success(msg);
    }

    private void checkCalendarWriteAccess(Long projectId) {
        if (projectId == null || projectId <= 0L) {
            if (!permissionService.hasRole("admin") && !projectAccessService.isCurrentOperatorSuperAdmin()) {
                throw new AccessDeniedException("全局国家法定节假日基准仅限超级管理员修改，请先选择具体项目或分组目录！");
            }
            return;
        }
        projectAccessService.checkProjectReadable(projectId);
    }

    private Long parseLongObj(Object val) {
        if (val == null) {
            return null;
        }
        String s = String.valueOf(val).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return null;
        }
        return Long.parseLong(s);
    }
}
