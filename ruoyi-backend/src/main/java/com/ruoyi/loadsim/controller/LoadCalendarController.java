package com.ruoyi.loadsim.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.loadsim.domain.SysLoadCalendar;
import com.ruoyi.loadsim.service.CalendarService;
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

    public LoadCalendarController(CalendarService calendarService) {
        this.calendarService = calendarService;
    }

    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:list')")
    public AjaxResult listCalendar(
            @RequestParam(defaultValue = "2026") int year,
            @RequestParam(required = false) Integer month) {
        return AjaxResult.success(calendarService.listByYearAndMonth(year, month));
    }

    @PostMapping("/update")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:edit')")
    public AjaxResult updateDayType(@RequestBody Map<String, String> body) {
        LocalDate date = LocalDate.parse(body.get("calDate"));
        String dayType = body.get("dayType");
        String holidayName = body.get("holidayName");
        SysLoadCalendar updated = calendarService.updateDayType(date, dayType, holidayName);
        return AjaxResult.success("已更新 " + date + " 为 " + ("WORKDAY".equals(dayType) ? "工作日" : "非工作日"), updated);
    }

    @PostMapping("/reset")
    @PreAuthorize("@ss.hasPermi('loadsim:calendar:edit')")
    public AjaxResult resetYearCalendar(@RequestParam(defaultValue = "2026") int year) {
        calendarService.initYearCalendar(year);
        return AjaxResult.success("已重置 " + year + " 年法定节假日与工作日历！");
    }
}
