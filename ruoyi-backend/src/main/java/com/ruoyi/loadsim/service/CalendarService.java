package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.SysLoadCalendar;
import com.ruoyi.loadsim.mapper.SysLoadCalendarMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/**
 * 工作日 / 非工作日历与法定节假日管理服务
 */
@Service
public class CalendarService {

    private final SysLoadCalendarMapper calendarMapper;

    public CalendarService(SysLoadCalendarMapper calendarMapper) {
        this.calendarMapper = calendarMapper;
    }

    /**
     * 确保指定年份的全年日历已初始化，并返回 日期 -> WORKDAY/NON_WORKDAY 映射
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<LocalDate, String> ensureAndGetYearCalendarMap(int year) {
        long count = calendarMapper.selectCount(
                new LambdaQueryWrapper<SysLoadCalendar>().eq(SysLoadCalendar::getCalYear, year));
        if (count < 360) {
            initYearCalendar(year);
        }
        List<SysLoadCalendar> list = calendarMapper.selectList(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .eq(SysLoadCalendar::getCalYear, year)
                        .orderByAsc(SysLoadCalendar::getCalDate));
        Map<LocalDate, String> map = new HashMap<>(400);
        for (SysLoadCalendar item : list) {
            map.put(item.getCalDate(), item.getDayType());
        }
        return map;
    }

    /**
     * 初始化指定年份的全年工作日/非工作日历（内置中国法定节假日与调休补班规则）
     */
    @Transactional(rollbackFor = Exception.class)
    public void initYearCalendar(int year) {
        calendarMapper.delete(new LambdaQueryWrapper<SysLoadCalendar>().eq(SysLoadCalendar::getCalYear, year));

        Map<LocalDate, String> statutoryHolidays = getStatutoryHolidays(year);
        Map<LocalDate, String> makeupWorkdays = getMakeupWorkdays(year);

        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);

        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            SysLoadCalendar cal = new SysLoadCalendar();
            cal.setCalDate(d);
            cal.setCalYear(year);
            cal.setCalMonth(d.getMonthValue());
            int dow = d.getDayOfWeek().getValue();
            cal.setDayOfWeek(dow);

            if (statutoryHolidays.containsKey(d)) {
                cal.setDayType("NON_WORKDAY");
                cal.setHolidayName(statutoryHolidays.get(d));
            } else if (makeupWorkdays.containsKey(d)) {
                cal.setDayType("WORKDAY");
                cal.setHolidayName(makeupWorkdays.get(d));
            } else if (dow == 6 || dow == 7) {
                cal.setDayType("NON_WORKDAY");
                cal.setHolidayName(dow == 6 ? "周六休息" : "周日休息");
            } else {
                cal.setDayType("WORKDAY");
                cal.setHolidayName("工作日");
            }
            cal.setUpdateTime(new Date());
            calendarMapper.insert(cal);
        }
    }

    public List<SysLoadCalendar> listByYearAndMonth(int year, Integer month) {
        ensureAndGetYearCalendarMap(year);
        LambdaQueryWrapper<SysLoadCalendar> wrapper = new LambdaQueryWrapper<SysLoadCalendar>()
                .eq(SysLoadCalendar::getCalYear, year);
        if (month != null && month >= 1 && month <= 12) {
            wrapper.eq(SysLoadCalendar::getCalMonth, month);
        }
        wrapper.orderByAsc(SysLoadCalendar::getCalDate);
        return calendarMapper.selectList(wrapper);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysLoadCalendar updateDayType(LocalDate date, String dayType, String holidayName) {
        ensureAndGetYearCalendarMap(date.getYear());
        SysLoadCalendar cal = calendarMapper.selectById(date);
        if (cal == null) {
            cal = new SysLoadCalendar();
            cal.setCalDate(date);
            cal.setCalYear(date.getYear());
            cal.setCalMonth(date.getMonthValue());
            cal.setDayOfWeek(date.getDayOfWeek().getValue());
            cal.setDayType(dayType);
            cal.setHolidayName(holidayName != null ? holidayName : ("WORKDAY".equals(dayType) ? "手动设为工作日" : "手动设为非工作日"));
            cal.setUpdateTime(new Date());
            calendarMapper.insert(cal);
        } else {
            cal.setDayType(dayType);
            if (holidayName != null && !holidayName.trim().isEmpty()) {
                cal.setHolidayName(holidayName.trim());
            } else {
                cal.setHolidayName("WORKDAY".equals(dayType) ? "工作日(手动调整)" : "非工作日(手动调整)");
            }
            cal.setUpdateTime(new Date());
            calendarMapper.updateById(cal);
        }
        return cal;
    }

    private Map<LocalDate, String> getStatutoryHolidays(int year) {
        Map<LocalDate, String> map = new HashMap<>();
        // 通用元旦、五一、国庆法定节假日
        map.put(LocalDate.of(year, 1, 1), "元旦");
        map.put(LocalDate.of(year, 5, 1), "劳动节");
        map.put(LocalDate.of(year, 5, 2), "劳动节");
        map.put(LocalDate.of(year, 5, 3), "劳动节");
        for (int d = 1; d <= 7; d++) {
            map.put(LocalDate.of(year, 10, d), "国庆节");
        }
        if (year == 2026) {
            map.put(LocalDate.of(2026, 1, 2), "元旦休假");
            map.put(LocalDate.of(2026, 1, 3), "元旦休假");
            // 2026春节 (2月17日正月初一，2月15日~2月23日放假)
            for (int d = 15; d <= 23; d++) {
                map.put(LocalDate.of(2026, 2, d), "春节");
            }
            // 清明节 (4月4日~4月6日)
            map.put(LocalDate.of(2026, 4, 4), "清明节");
            map.put(LocalDate.of(2026, 4, 5), "清明节");
            map.put(LocalDate.of(2026, 4, 6), "清明节");
            // 劳动节 (5月1日~5月5日)
            map.put(LocalDate.of(2026, 5, 4), "劳动节");
            map.put(LocalDate.of(2026, 5, 5), "劳动节");
            // 端午节 (6月19日~6月21日)
            map.put(LocalDate.of(2026, 6, 19), "端午节");
            map.put(LocalDate.of(2026, 6, 20), "端午节");
            map.put(LocalDate.of(2026, 6, 21), "端午节");
            // 中秋节 (9月25日~9月27日)
            map.put(LocalDate.of(2026, 9, 25), "中秋节");
            map.put(LocalDate.of(2026, 9, 26), "中秋节");
            map.put(LocalDate.of(2026, 9, 27), "中秋节");
        }
        return map;
    }

    private Map<LocalDate, String> getMakeupWorkdays(int year) {
        Map<LocalDate, String> map = new HashMap<>();
        if (year == 2026) {
            map.put(LocalDate.of(2026, 1, 4), "元旦调休补班");
            map.put(LocalDate.of(2026, 2, 14), "春节前调休补班");
            map.put(LocalDate.of(2026, 2, 28), "春节后调休补班");
            map.put(LocalDate.of(2026, 5, 9), "劳动节调休补班");
            map.put(LocalDate.of(2026, 9, 20), "国庆中秋调休补班");
            map.put(LocalDate.of(2026, 10, 10), "国庆调休补班");
        }
        return map;
    }
}
