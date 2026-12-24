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
import java.util.ArrayList;
import java.util.List;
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

    /**
     * 获取全年工作日历总览（已设置的寒暑假区间列表 + 国家法定节假日与调休汇总 + 在线同步状态）
     */
    @GetMapping("/summary")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:list')")
    public AjaxResult getYearSummary(
            @RequestParam(defaultValue = "2026") int year,
            @RequestParam(required = false) Long projectId) {
        if (projectId != null && projectId > 0L) {
            projectAccessService.checkProjectReadable(projectId);
        }
        return AjaxResult.success(calendarService.getYearSummary(projectId, year));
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

    /**
     * 按时间段直接保存全年寒假/暑假/集中放假区间（自动替换该年旧的寒暑假覆写，被移出的日期安全恢复为法定节假日与周末）
     */
    @PostMapping("/vacation-ranges")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:edit')")
    @Log(title = "寒暑假时间段设置", businessType = BusinessType.UPDATE)
    public AjaxResult saveVacationRanges(@RequestBody Map<String, Object> body) {
        Long projectId = parseLongObj(body.get("projectId"));
        checkCalendarWriteAccess(projectId);
        int year = parseIntObj(body.get("year"), LocalDate.now().getYear());
        boolean replaceExisting = body.get("replaceExistingYearVacations") == null
                || !Boolean.FALSE.equals(body.get("replaceExistingYearVacations"));

        List<CalendarService.VacationRangeInput> inputs = new ArrayList<>();
        Object rawRanges = body.get("ranges");
        if (rawRanges instanceof List<?>) {
            for (Object itemObj : (List<?>) rawRanges) {
                if (!(itemObj instanceof Map<?, ?>)) {
                    continue;
                }
                Map<?, ?> m = (Map<?, ?>) itemObj;
                String sStr = trimToNull(m.get("startDate"));
                String eStr = trimToNull(m.get("endDate"));
                if (sStr == null || eStr == null) {
                    continue;
                }
                LocalDate startDate = LocalDate.parse(sStr);
                LocalDate endDate = LocalDate.parse(eStr);
                String holidayName = trimToNull(m.get("holidayName"));
                String category = trimToNull(m.get("category"));
                inputs.add(new CalendarService.VacationRangeInput(startDate, endDate, holidayName, category));
            }
        }

        Map<String, Object> res = calendarService.saveVacationRanges(projectId, year, inputs, replaceExisting);
        int rangeCount = ((Number) res.get("rangeCount")).intValue();
        int appliedDays = ((Number) res.get("appliedDays")).intValue();
        int clearedOldDays = ((Number) res.get("clearedOldDays")).intValue();
        String msg;
        if (rangeCount == 0) {
            msg = "已清空 " + year + " 年寒暑假设置（恢复 " + clearedOldDays + " 天为继承/法定日历）";
        } else {
            msg = "已保存 " + rangeCount + " 个寒暑假时间段（共 " + appliedDays + " 天）";
        }
        return AjaxResult.success(msg, res);
    }

    /**
     * 安全清除指定区间的自定义覆盖（恢复继承分组与法定节假日/周末，不会把周末误改为工作日）
     */
    @PostMapping("/clear-range")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:edit')")
    @Log(title = "工作日历配置", businessType = BusinessType.CLEAN)
    public AjaxResult clearDateRange(@RequestBody Map<String, Object> body) {
        Long projectId = parseLongObj(body.get("projectId"));
        checkCalendarWriteAccess(projectId);
        LocalDate startDate = LocalDate.parse(String.valueOf(body.get("startDate")));
        LocalDate endDate = LocalDate.parse(String.valueOf(body.get("endDate")));
        int count = calendarService.clearDateRangeOverrides(projectId, startDate, endDate);
        String msg = (projectId != null && projectId > 0L)
                ? "已清除 " + startDate + " ~ " + endDate + " 的自定义覆盖（" + count + " 条），自动恢复法定节假日与周末！"
                : "已恢复全局日历 " + startDate + " ~ " + endDate + "（" + count + " 天）为法定节假日基线！";
        return AjaxResult.success(msg, count);
    }

    /**
     * 联网同步中国法定节假日与调休补班（更新全局基准 projectId=0，仅限超级管理员，保留所有项目的寒暑假覆盖）
     */
    @PostMapping("/sync-holidays")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:edit')")
    @Log(title = "联网同步法定节假日", businessType = BusinessType.UPDATE)
    public AjaxResult syncStatutoryHolidaysOnline(
            @RequestParam(defaultValue = "2026") int year,
            @RequestParam(defaultValue = "false") boolean fallbackToBuiltin) {
        checkCalendarWriteAccess(CalendarService.GLOBAL_PROJECT_ID);
        Map<String, Object> res = calendarService.syncGlobalStatutoryHolidaysOnline(year, fallbackToBuiltin);
        boolean online = Boolean.TRUE.equals(res.get("online"));
        boolean applied = Boolean.TRUE.equals(res.get("applied"));
        if (online) {
            String msg = String.format("已联网同步 %d 年中国法定节假日（来源：%s，放假 %s 天，调休补班 %s 天）！",
                    year, res.get("sourceLabel"), res.get("holidayDaysCount"), res.get("makeupWorkdaysCount"));
            return AjaxResult.success(msg, res);
        }
        if (applied) {
            String msg = String.format("联网获取 %d 年节假日失败，已回退本地内置规则（%s）",
                    year, res.get("fallbackReason"));
            return AjaxResult.success(msg, res);
        }
        String errMsg = String.format("联网获取 %d 年法定节假日失败：%s（当前已有日历未被覆盖）",
                year, res.get("fallbackReason"));
        return AjaxResult.error(errMsg);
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

    private int parseIntObj(Object val, int defaultVal) {
        if (val == null) {
            return defaultVal;
        }
        String s = String.valueOf(val).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return defaultVal;
        }
        return Integer.parseInt(s);
    }

    private String trimToNull(Object val) {
        if (val == null) {
            return null;
        }
        String s = String.valueOf(val).trim();
        return (s.isEmpty() || "null".equalsIgnoreCase(s)) ? null : s;
    }
}
