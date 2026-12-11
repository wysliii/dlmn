package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.SysLoadCalendar;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.mapper.SysLoadCalendarMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.*;

/**
 * 工作日 / 非工作日历与法定节假日管理服务（支持 全局 -> 多级分组目录 -> 独立子项目 继承覆盖）
 */
@Service
public class CalendarService {

    public static final long GLOBAL_PROJECT_ID = 0L;

    private final SysLoadCalendarMapper calendarMapper;

    @Autowired(required = false)
    private LoadProjectMapper projectMapper;

    @Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    public CalendarService(SysLoadCalendarMapper calendarMapper) {
        this.calendarMapper = calendarMapper;
    }

    private long normalizeProjectId(Long projectId) {
        return (projectId != null && projectId > 0L) ? projectId : GLOBAL_PROJECT_ID;
    }

    private void ensureBaselineYearInitialized(int year) {
        long count = calendarMapper.selectCount(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .eq(SysLoadCalendar::getProjectId, GLOBAL_PROJECT_ID)
                        .eq(SysLoadCalendar::getCalYear, year));
        if (count < 360) {
            rebuildGlobalYearInternal(year);
        }
    }

    /**
     * 确保指定年份的基准日历已初始化，并返回全局基准 日期 -> dayType 映射
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<LocalDate, String> ensureAndGetYearCalendarMap(int year) {
        return ensureAndGetYearCalendarMap(GLOBAL_PROJECT_ID, year);
    }

    /**
     * 返回指定项目的全年日历映射（全局基准 -> 祖级分组覆盖 -> 本项目覆盖）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<LocalDate, String> ensureAndGetYearCalendarMap(Long projectId, int year) {
        ensureBaselineYearInitialized(year);
        long pid = normalizeProjectId(projectId);
        List<Long> chain = buildInheritanceChain(pid);
        List<SysLoadCalendar> allRows = calendarMapper.selectList(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .in(SysLoadCalendar::getProjectId, chain)
                        .eq(SysLoadCalendar::getCalYear, year)
                        .orderByAsc(SysLoadCalendar::getCalDate));

        Map<Long, List<SysLoadCalendar>> byLayer = new HashMap<>();
        for (SysLoadCalendar item : allRows) {
            byLayer.computeIfAbsent(normalizeProjectId(item.getProjectId()), k -> new ArrayList<>()).add(item);
        }

        Map<LocalDate, String> map = new HashMap<>(400);
        for (Long layerPid : chain) {
            for (SysLoadCalendar item : byLayer.getOrDefault(layerPid, Collections.emptyList())) {
                map.put(item.getCalDate(), item.getDayType());
            }
        }
        return map;
    }

    /**
     * 初始化指定年份的全年工作日/非工作日历（内置中国法定节假日与调休补班规则）
     */
    @Transactional(rollbackFor = Exception.class)
    public void initYearCalendar(int year) {
        initYearCalendar(GLOBAL_PROJECT_ID, year);
    }

    /**
     * 重置日历：projectId > 0 仅清空该项目自定义覆盖（恢复全局/分组基准），projectId = 0 重建全局法定日历
     */
    @Transactional(rollbackFor = Exception.class)
    public void initYearCalendar(Long projectId, int year) {
        long pid = normalizeProjectId(projectId);
        if (pid > 0L) {
            calendarMapper.delete(
                    new LambdaQueryWrapper<SysLoadCalendar>()
                            .eq(SysLoadCalendar::getProjectId, pid)
                            .eq(SysLoadCalendar::getCalYear, year));
            notifyCalendarStale(pid);
            return;
        }
        rebuildGlobalYearInternal(year);
        notifyCalendarStale(GLOBAL_PROJECT_ID);
    }

    private void rebuildGlobalYearInternal(int year) {
        calendarMapper.delete(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .eq(SysLoadCalendar::getProjectId, GLOBAL_PROJECT_ID)
                        .eq(SysLoadCalendar::getCalYear, year));

        Map<LocalDate, String> statutoryHolidays = getStatutoryHolidays(year);
        Map<LocalDate, String> makeupWorkdays = getMakeupWorkdays(year);

        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        Date now = new Date();
        List<SysLoadCalendar> batchList = new ArrayList<>(366);

        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            SysLoadCalendar cal = new SysLoadCalendar();
            cal.setProjectId(GLOBAL_PROJECT_ID);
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
            cal.setUpdateTime(now);
            cal.setDelFlag("0");
            cal.setDelToken(0L);
            batchList.add(cal);
        }

        if (jdbcTemplate != null && !batchList.isEmpty()) {
            String sql = "INSERT INTO sys_load_calendar (" +
                    "project_id, cal_date, cal_year, cal_month, day_of_week, day_type, holiday_name, " +
                    "update_time, del_flag, del_token" +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
            final Timestamp ts = new Timestamp(now.getTime());
            jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
                @Override
                public void setValues(PreparedStatement ps, int i) throws SQLException {
                    SysLoadCalendar c = batchList.get(i);
                    ps.setLong(1, c.getProjectId());
                    ps.setDate(2, java.sql.Date.valueOf(c.getCalDate()));
                    ps.setInt(3, c.getCalYear());
                    ps.setInt(4, c.getCalMonth());
                    ps.setInt(5, c.getDayOfWeek());
                    ps.setString(6, c.getDayType());
                    ps.setString(7, c.getHolidayName());
                    ps.setTimestamp(8, ts);
                    ps.setString(9, "0");
                    ps.setLong(10, 0L);
                }

                @Override
                public int getBatchSize() {
                    return batchList.size();
                }
            });
        } else {
            for (SysLoadCalendar cal : batchList) {
                calendarMapper.insert(cal);
            }
        }
    }

    public List<SysLoadCalendar> listByYearAndMonth(int year, Integer month) {
        return listByYearAndMonth(GLOBAL_PROJECT_ID, year, month);
    }

    public List<SysLoadCalendar> listByYearAndMonth(Long projectId, int year, Integer month) {
        ensureBaselineYearInitialized(year);
        long pid = normalizeProjectId(projectId);
        List<Long> chain = buildInheritanceChain(pid);

        LambdaQueryWrapper<SysLoadCalendar> wrapper = new LambdaQueryWrapper<SysLoadCalendar>()
                .in(SysLoadCalendar::getProjectId, chain)
                .eq(SysLoadCalendar::getCalYear, year);
        if (month != null && month >= 1 && month <= 12) {
            wrapper.eq(SysLoadCalendar::getCalMonth, month);
        }
        wrapper.orderByAsc(SysLoadCalendar::getCalDate);
        List<SysLoadCalendar> allRows = calendarMapper.selectList(wrapper);

        Map<Long, String> projNames = loadProjectNames(chain);
        Map<Long, List<SysLoadCalendar>> byLayer = new HashMap<>();
        for (SysLoadCalendar item : allRows) {
            byLayer.computeIfAbsent(normalizeProjectId(item.getProjectId()), k -> new ArrayList<>()).add(item);
        }

        Map<LocalDate, SysLoadCalendar> merged = new TreeMap<>();
        for (Long layerPid : chain) {
            String scope = layerPid == GLOBAL_PROJECT_ID
                    ? "GLOBAL"
                    : (layerPid == pid ? "PROJECT" : "GROUP");
            String scopeName = layerPid == GLOBAL_PROJECT_ID
                    ? "全局法定节假日"
                    : projNames.getOrDefault(layerPid, "节点 #" + layerPid);
            for (SysLoadCalendar item : byLayer.getOrDefault(layerPid, Collections.emptyList())) {
                item.setSourceScope(scope);
                item.setSourceProjectName(scopeName);
                merged.put(item.getCalDate(), item);
            }
        }
        return new ArrayList<>(merged.values());
    }

    @Transactional(rollbackFor = Exception.class)
    public SysLoadCalendar updateDayType(LocalDate date, String dayType, String holidayName) {
        return updateDayType(GLOBAL_PROJECT_ID, date, dayType, holidayName);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysLoadCalendar updateDayType(Long projectId, LocalDate date, String dayType, String holidayName) {
        SysLoadCalendar cal = updateDayTypeInternal(projectId, date, dayType, holidayName);
        notifyCalendarStale(normalizeProjectId(projectId));
        return cal;
    }

    private SysLoadCalendar updateDayTypeInternal(Long projectId, LocalDate date, String dayType, String holidayName) {
        ensureBaselineYearInitialized(date.getYear());
        long pid = normalizeProjectId(projectId);
        SysLoadCalendar cal = calendarMapper.selectOne(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .eq(SysLoadCalendar::getProjectId, pid)
                        .eq(SysLoadCalendar::getCalDate, date)
                        .last("LIMIT 1"));
        String label = (holidayName != null && !holidayName.trim().isEmpty())
                ? holidayName.trim()
                : defaultHolidayLabel(dayType, cal != null);
        if (cal == null) {
            cal = new SysLoadCalendar();
            cal.setProjectId(pid);
            cal.setCalDate(date);
            cal.setCalYear(date.getYear());
            cal.setCalMonth(date.getMonthValue());
            cal.setDayOfWeek(date.getDayOfWeek().getValue());
            cal.setDayType(dayType);
            cal.setHolidayName(label);
            cal.setUpdateTime(new Date());
            cal.setDelFlag("0");
            cal.setDelToken(0L);
            calendarMapper.insert(cal);
        } else {
            cal.setDayType(dayType);
            cal.setHolidayName(label);
            cal.setUpdateTime(new Date());
            calendarMapper.updateById(cal);
        }
        return cal;
    }

    /**
     * 批量设置学校寒暑假/放假日期区间（支持按项目隔离覆盖）
     */
    @Transactional(rollbackFor = Exception.class)
    public int markDateRange(LocalDate startDate, LocalDate endDate, String dayType, String holidayName) {
        return markDateRange(GLOBAL_PROJECT_ID, startDate, endDate, dayType, holidayName);
    }

    @Transactional(rollbackFor = Exception.class)
    public int markDateRange(Long projectId, LocalDate startDate, LocalDate endDate, String dayType, String holidayName) {
        if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("开始日期不能晚于结束日期！");
        }
        long spanDays = java.time.temporal.ChronoUnit.DAYS.between(startDate, endDate) + 1L;
        if (spanDays > 366L) {
            throw new IllegalArgumentException("单次批量设置日期跨度不能超过 366 天（当前为 " + spanDays + " 天）！");
        }
        String targetType = (dayType != null && !dayType.trim().isEmpty()) ? dayType.trim() : "VACATION";
        int count = 0;
        for (LocalDate d = startDate; !d.isAfter(endDate); d = d.plusDays(1)) {
            updateDayTypeInternal(projectId, d, targetType, holidayName);
            count++;
        }
        notifyCalendarStale(normalizeProjectId(projectId));
        return count;
    }

    private List<Long> buildInheritanceChain(long pid) {
        List<Long> chain = new ArrayList<>();
        chain.add(GLOBAL_PROJECT_ID);
        if (pid <= GLOBAL_PROJECT_ID || projectMapper == null) {
            return chain;
        }
        LoadProject proj = projectMapper.selectById(pid);
        if (proj != null && proj.getAncestors() != null && !proj.getAncestors().trim().isEmpty()) {
            for (String part : proj.getAncestors().split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    try {
                        long ancId = Long.parseLong(trimmed);
                        if (ancId > GLOBAL_PROJECT_ID && ancId != pid && !chain.contains(ancId)) {
                            chain.add(ancId);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        if (!chain.contains(pid)) {
            chain.add(pid);
        }
        return chain;
    }

    private Map<Long, String> loadProjectNames(List<Long> chain) {
        List<Long> ids = new ArrayList<>();
        for (Long id : chain) {
            if (id != null && id > GLOBAL_PROJECT_ID) {
                ids.add(id);
            }
        }
        if (ids.isEmpty() || projectMapper == null) {
            return Collections.emptyMap();
        }
        Map<Long, String> map = new HashMap<>();
        for (LoadProject p : projectMapper.selectBatchIds(ids)) {
            map.put(p.getProjectId(), p.getProjectName());
        }
        return map;
    }

    private void notifyCalendarStale(long pid) {
        if (moduleConfigService == null) {
            return;
        }
        String reason = pid <= GLOBAL_PROJECT_ID
                ? "全局节假日日历基准已更新，请重新测算光储及热泵策略"
                : "所属项目或分组工作日历已调整，请重新测算光储及热泵策略";
        moduleConfigService.markSubtreeModulesStale(
                pid, Arrays.asList("PV_STORAGE", "ROOFTOP_PV", "HEAT_PUMP_CONFIG"), reason);
    }

    private String defaultHolidayLabel(String dayType, boolean isUpdate) {
        if ("WORKDAY".equals(dayType)) {
            return isUpdate ? "工作日(手动调整)" : "手动设为工作日";
        }
        if ("VACATION".equals(dayType)) {
            return isUpdate ? "寒暑假/放假(手动调整)" : "寒暑假/放假";
        }
        return isUpdate ? "非工作日(手动调整)" : "手动设为非工作日";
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
        if (year == 2025) {
            // 2025春节 (1月28日~2月4日)
            for (int d = 28; d <= 31; d++) {
                map.put(LocalDate.of(2025, 1, d), "春节");
            }
            for (int d = 1; d <= 4; d++) {
                map.put(LocalDate.of(2025, 2, d), "春节");
            }
            // 清明节 (4月4日~4月6日)
            map.put(LocalDate.of(2025, 4, 4), "清明节");
            map.put(LocalDate.of(2025, 4, 5), "清明节");
            map.put(LocalDate.of(2025, 4, 6), "清明节");
            // 劳动节 (5月1日~5月5日)
            map.put(LocalDate.of(2025, 5, 4), "劳动节");
            map.put(LocalDate.of(2025, 5, 5), "劳动节");
            // 端午节 (5月31日~6月2日)
            map.put(LocalDate.of(2025, 5, 31), "端午节");
            map.put(LocalDate.of(2025, 6, 1), "端午节");
            map.put(LocalDate.of(2025, 6, 2), "端午节");
            // 国庆中秋 (10月1日~10月8日)
            map.put(LocalDate.of(2025, 10, 8), "国庆中秋");
        } else if (year == 2026) {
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
        if (year == 2025) {
            map.put(LocalDate.of(2025, 1, 26), "春节前调休补班");
            map.put(LocalDate.of(2025, 2, 8), "春节后调休补班");
            map.put(LocalDate.of(2025, 4, 27), "劳动节调休补班");
            map.put(LocalDate.of(2025, 9, 28), "国庆中秋调休补班");
            map.put(LocalDate.of(2025, 10, 11), "国庆中秋调休补班");
        } else if (year == 2026) {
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
