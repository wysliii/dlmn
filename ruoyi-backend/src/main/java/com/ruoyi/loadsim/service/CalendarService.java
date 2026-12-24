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
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工作日 / 非工作日历与法定节假日管理服务（支持 全局 -> 多级分组目录 -> 独立子项目 继承覆盖、
 * 寒暑假时间段直接维护及在线联网同步中国法定节假日与调休补班）。
 */
@Service
public class CalendarService {

    public static final long GLOBAL_PROJECT_ID = 0L;

    private final SysLoadCalendarMapper calendarMapper;
    private final ConcurrentHashMap<Integer, Map<String, Object>> yearSyncMetaCache = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private LoadProjectMapper projectMapper;

    @Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    @Autowired(required = false)
    private StatutoryHolidayOnlineClient onlineHolidayClient;

    public CalendarService(SysLoadCalendarMapper calendarMapper) {
        this.calendarMapper = calendarMapper;
    }

    public void setOnlineHolidayClient(StatutoryHolidayOnlineClient onlineHolidayClient) {
        this.onlineHolidayClient = onlineHolidayClient;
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
     * 初始化指定年份的全年工作日/非工作日历（优先在线获取中国法定节假日，离线自动回退内置规则）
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

    /**
     * 显式联网拉取并同步指定年份的全局国家法定节假日与调休补班（仅更新全局基准 projectId=0，不影响各项目寒暑假覆盖）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> syncGlobalStatutoryHolidaysOnline(int year, boolean fallbackToBuiltin) {
        if (year < 2007 || year > 2099) {
            throw new IllegalArgumentException("年份 " + year + " 超出法定节假日同步支持范围 (2007~2099)！");
        }

        StatutoryHolidayOnlineClient.StatutoryHolidayFetchResult fetchResult = (onlineHolidayClient != null)
                ? onlineHolidayClient.fetchYearHolidays(year, true)
                : StatutoryHolidayOnlineClient.StatutoryHolidayFetchResult.failed(year, "未启用在线节假日客户端");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("year", year);

        if (fetchResult.isOnline()) {
            rebuildGlobalYearWithData(year, fetchResult.getStatutoryHolidays(), fetchResult.getMakeupWorkdays());
            Map<String, Object> meta = buildSyncMeta(fetchResult);
            yearSyncMetaCache.put(year, meta);
            notifyCalendarStale(GLOBAL_PROJECT_ID);

            out.put("online", true);
            out.put("applied", true);
            out.put("sourceCode", fetchResult.getSourceCode());
            out.put("sourceLabel", fetchResult.getSourceLabel());
            out.put("sourceUrl", fetchResult.getSourceUrl());
            out.put("officialPapers", fetchResult.getOfficialPapers());
            out.put("fetchedAt", fetchResult.getFetchedAt());
            out.put("holidayDaysCount", fetchResult.getStatutoryHolidays().size());
            out.put("makeupWorkdaysCount", fetchResult.getMakeupWorkdays().size());
            out.put("statutoryHolidays", groupStatutoryHolidayIntervals(fetchResult.getStatutoryHolidays()));
            out.put("makeupWorkdays", formatMakeupWorkdayList(fetchResult.getMakeupWorkdays()));
            return out;
        }

        if (fallbackToBuiltin) {
            Map<LocalDate, String> builtinHolidays = getStatutoryHolidays(year);
            Map<LocalDate, String> builtinMakeups = getMakeupWorkdays(year);
            rebuildGlobalYearWithData(year, builtinHolidays, builtinMakeups);
            Map<String, Object> meta = buildBuiltinSyncMeta(year, fetchResult.getFallbackReason());
            yearSyncMetaCache.put(year, meta);
            notifyCalendarStale(GLOBAL_PROJECT_ID);

            out.put("online", false);
            out.put("applied", true);
            out.put("fallbackApplied", true);
            out.put("sourceCode", "LOCAL_BUILTIN");
            out.put("sourceLabel", "本地内置法定节假日规则");
            out.put("fallbackReason", fetchResult.getFallbackReason());
            out.put("holidayDaysCount", builtinHolidays.size());
            out.put("makeupWorkdaysCount", builtinMakeups.size());
            out.put("statutoryHolidays", groupStatutoryHolidayIntervals(builtinHolidays));
            out.put("makeupWorkdays", formatMakeupWorkdayList(builtinMakeups));
            return out;
        }

        out.put("online", false);
        out.put("applied", false);
        out.put("fallbackApplied", false);
        out.put("sourceCode", "LOCAL_BUILTIN");
        out.put("sourceLabel", "本地内置法定节假日规则");
        out.put("fallbackReason", fetchResult.getFallbackReason());
        return out;
    }

    private void rebuildGlobalYearInternal(int year) {
        Map<LocalDate, String> statutoryHolidays;
        Map<LocalDate, String> makeupWorkdays;

        if (onlineHolidayClient != null && onlineHolidayClient.isOnlineSyncEnabled()) {
            StatutoryHolidayOnlineClient.StatutoryHolidayFetchResult onlineRes =
                    onlineHolidayClient.fetchYearHolidays(year, false);
            if (onlineRes.isOnline()) {
                statutoryHolidays = onlineRes.getStatutoryHolidays();
                makeupWorkdays = onlineRes.getMakeupWorkdays();
                yearSyncMetaCache.put(year, buildSyncMeta(onlineRes));
                rebuildGlobalYearWithData(year, statutoryHolidays, makeupWorkdays);
                return;
            }
            yearSyncMetaCache.put(year, buildBuiltinSyncMeta(year, onlineRes.getFallbackReason()));
        } else {
            yearSyncMetaCache.putIfAbsent(year, buildBuiltinSyncMeta(year, null));
        }

        statutoryHolidays = getStatutoryHolidays(year);
        makeupWorkdays = getMakeupWorkdays(year);
        rebuildGlobalYearWithData(year, statutoryHolidays, makeupWorkdays);
    }

    private void rebuildGlobalYearWithData(
            int year,
            Map<LocalDate, String> statutoryHolidays,
            Map<LocalDate, String> makeupWorkdays) {
        calendarMapper.delete(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .eq(SysLoadCalendar::getProjectId, GLOBAL_PROJECT_ID)
                        .eq(SysLoadCalendar::getCalYear, year));

        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        Date now = new Date();
        List<SysLoadCalendar> batchList = new ArrayList<>(366);

        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            SysLoadCalendar cal = buildBaselineGlobalDay(d, statutoryHolidays, makeupWorkdays, now);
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

    private SysLoadCalendar buildBaselineGlobalDay(
            LocalDate d,
            Map<LocalDate, String> statutoryHolidays,
            Map<LocalDate, String> makeupWorkdays,
            Date now) {
        SysLoadCalendar cal = new SysLoadCalendar();
        cal.setProjectId(GLOBAL_PROJECT_ID);
        cal.setCalDate(d);
        cal.setCalYear(d.getYear());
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
        return cal;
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

    /**
     * 获取指定项目及年份的日历总览：
     * - 合并后的连续寒暑假区间列表（自动识别寒假/暑假/其他，并识别跨年边界与上级分组继承）
     * - 全年国家法定节假日区间与调休补班日期汇总
     * - 工作日/非工作日/寒暑假/自定义覆盖统计与在线同步来源元信息
     */
    public Map<String, Object> getYearSummary(Long projectId, int year) {
        ensureBaselineYearInitialized(year);
        long pid = normalizeProjectId(projectId);
        List<Long> chain = buildInheritanceChain(pid);
        Map<Long, String> projNames = loadProjectNames(chain);

        List<SysLoadCalendar> yearRows = listByYearAndMonth(pid, year, null);
        int workdayCount = 0;
        int nonWorkdayCount = 0;
        int vacationCount = 0;
        int ownOverrideCount = 0;
        int inheritedGroupOverrideCount = 0;

        for (SysLoadCalendar row : yearRows) {
            if ("WORKDAY".equals(row.getDayType())) {
                workdayCount++;
            } else if ("VACATION".equals(row.getDayType())) {
                vacationCount++;
            } else {
                nonWorkdayCount++;
            }
            if ("PROJECT".equals(row.getSourceScope())) {
                ownOverrideCount++;
            } else if ("GROUP".equals(row.getSourceScope())) {
                inheritedGroupOverrideCount++;
            }
        }

        // 1. 提取当前生效的连续寒暑假区间（含跨年寒假边界自动延伸识别）
        List<Map<String, Object>> effectiveVacationRanges =
                extractMergedVacationRanges(pid, year, yearRows, chain, projNames);
        List<Map<String, Object>> ownVacationRanges = new ArrayList<>();
        List<Map<String, Object>> inheritedVacationRanges = new ArrayList<>();
        for (Map<String, Object> item : effectiveVacationRanges) {
            if (Boolean.TRUE.equals(item.get("editable"))) {
                ownVacationRanges.add(item);
            } else if ("GROUP".equals(item.get("sourceScope"))) {
                inheritedVacationRanges.add(item);
            }
        }

        // 2. 提取全局法定节假日与调休补班明细（直接从全局基线 project_id = 0 读取）
        List<SysLoadCalendar> globalRows = calendarMapper.selectList(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .eq(SysLoadCalendar::getProjectId, GLOBAL_PROJECT_ID)
                        .eq(SysLoadCalendar::getCalYear, year)
                        .orderByAsc(SysLoadCalendar::getCalDate));

        Map<LocalDate, String> globalStatutoryMap = new TreeMap<>();
        Map<LocalDate, String> globalMakeupMap = new TreeMap<>();
        for (SysLoadCalendar r : globalRows) {
            String hName = r.getHolidayName() != null ? r.getHolidayName().trim() : "";
            int dow = r.getDayOfWeek() != null ? r.getDayOfWeek() : r.getCalDate().getDayOfWeek().getValue();
            if ("NON_WORKDAY".equals(r.getDayType())) {
                if (!isOrdinaryWeekendLabel(hName) && !hName.isEmpty()) {
                    globalStatutoryMap.put(r.getCalDate(), hName);
                }
            } else if ("WORKDAY".equals(r.getDayType())) {
                if (dow == 6 || dow == 7 || hName.contains("补班") || hName.contains("调休")) {
                    globalMakeupMap.put(r.getCalDate(), hName.isEmpty() ? "调休补班" : hName);
                }
            }
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalDays", yearRows.size());
        stats.put("workdayCount", workdayCount);
        stats.put("nonWorkdayCount", nonWorkdayCount);
        stats.put("vacationCount", vacationCount);
        stats.put("ownOverrideCount", ownOverrideCount);
        stats.put("inheritedGroupOverrideCount", inheritedGroupOverrideCount);
        stats.put("statutoryHolidayDays", globalStatutoryMap.size());
        stats.put("makeupWorkdayDays", globalMakeupMap.size());

        Map<String, Object> syncMeta = yearSyncMetaCache.get(year);
        if (syncMeta == null) {
            syncMeta = buildBuiltinSyncMeta(year, null);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("year", year);
        out.put("projectId", pid);
        out.put("stats", stats);
        out.put("vacationRanges", effectiveVacationRanges);
        out.put("ownVacationRanges", ownVacationRanges);
        out.put("inheritedVacationRanges", inheritedVacationRanges);
        out.put("statutoryHolidays", groupStatutoryHolidayIntervals(globalStatutoryMap));
        out.put("makeupWorkdays", formatMakeupWorkdayList(globalMakeupMap));
        out.put("holidaySyncMeta", syncMeta);
        return out;
    }

    /**
     * 按时间段原子保存寒暑假/集中放假区间：
     * replaceExistingYearVacations = true 时，会先清除当前作用域在该年份（及跨年衔接尾段）旧的 VACATION 覆写，
     * 使被缩减或删除的日期干净回退到上级分组/全局法定节假日与周末基线，再写入新的时间段。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveVacationRanges(
            Long projectId,
            int year,
            List<VacationRangeInput> ranges,
            boolean replaceExistingYearVacations) {
        if (year < 2007 || year > 2099) {
            throw new IllegalArgumentException("目标年份无效: " + year);
        }
        long pid = normalizeProjectId(projectId);
        List<VacationRangeInput> normalizedRanges = new ArrayList<>();
        Set<Integer> touchedYears = new LinkedHashSet<>();
        touchedYears.add(year);

        if (ranges != null) {
            for (VacationRangeInput input : ranges) {
                if (input == null || input.getStartDate() == null || input.getEndDate() == null) {
                    continue;
                }
                LocalDate start = input.getStartDate();
                LocalDate end = input.getEndDate();
                if (end.isBefore(start)) {
                    throw new IllegalArgumentException(
                            "放假区间开始日期不能晚于结束日期：" + start + " ~ " + end);
                }
                long spanDays = ChronoUnit.DAYS.between(start, end) + 1L;
                if (spanDays > 366L) {
                    throw new IllegalArgumentException(
                            "单个寒暑假/放假区间跨度不能超过 366 天（当前为 " + spanDays + " 天）！");
                }
                if (start.getYear() < year - 1 || end.getYear() > year + 1) {
                    throw new IllegalArgumentException(
                            "放假区间 " + start + " ~ " + end + " 距离所选年份 " + year + " 过远，请先切换至对应年份再设置！");
                }
                String category = normalizeVacationCategory(input.getCategory(), input.getHolidayName(), start, end);
                String label = (input.getHolidayName() != null && !input.getHolidayName().trim().isEmpty())
                        ? input.getHolidayName().trim()
                        : defaultVacationRangeLabel(year, category);
                normalizedRanges.add(new VacationRangeInput(start, end, label, category));
                for (int y = start.getYear(); y <= end.getYear(); y++) {
                    touchedYears.add(y);
                }
            }
        }

        for (Integer y : touchedYears) {
            ensureBaselineYearInitialized(y);
        }

        int clearedOldDays = 0;
        if (replaceExistingYearVacations) {
            clearedOldDays = clearOwnYearVacationOverrides(pid, year);
        }

        int appliedDays = 0;
        List<Map<String, Object>> savedSummary = new ArrayList<>();
        for (VacationRangeInput r : normalizedRanges) {
            int cnt = 0;
            for (LocalDate d = r.getStartDate(); !d.isAfter(r.getEndDate()); d = d.plusDays(1)) {
                updateDayTypeInternal(pid, d, "VACATION", r.getHolidayName());
                cnt++;
            }
            appliedDays += cnt;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("startDate", r.getStartDate().toString());
            item.put("endDate", r.getEndDate().toString());
            item.put("days", cnt);
            item.put("holidayName", r.getHolidayName());
            item.put("category", r.getCategory());
            savedSummary.add(item);
        }

        notifyCalendarStale(pid);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("projectId", pid);
        out.put("year", year);
        out.put("clearedOldDays", clearedOldDays);
        out.put("appliedDays", appliedDays);
        out.put("rangeCount", normalizedRanges.size());
        out.put("ranges", savedSummary);
        return out;
    }

    /**
     * 安全清除指定日期区间的自定义覆盖：
     * - 项目/分组作用域 (projectId > 0)：逻辑删除本层覆盖记录，自动恢复继承上级分组与国家法定节假日/周末；
     * - 全局作用域 (projectId = 0)：将区间内日期还原为法定节假日/调休/周末/工作日基线。
     */
    @Transactional(rollbackFor = Exception.class)
    public int clearDateRangeOverrides(Long projectId, LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("开始日期不能晚于结束日期！");
        }
        long spanDays = ChronoUnit.DAYS.between(startDate, endDate) + 1L;
        if (spanDays > 366L) {
            throw new IllegalArgumentException("单次清除日期跨度不能超过 366 天（当前为 " + spanDays + " 天）！");
        }
        long pid = normalizeProjectId(projectId);
        int affected;
        if (pid > GLOBAL_PROJECT_ID) {
            affected = calendarMapper.delete(
                    new LambdaQueryWrapper<SysLoadCalendar>()
                            .eq(SysLoadCalendar::getProjectId, pid)
                            .ge(SysLoadCalendar::getCalDate, startDate)
                            .le(SysLoadCalendar::getCalDate, endDate));
        } else {
            Map<Integer, Map<LocalDate, String>> holByYear = new HashMap<>();
            Map<Integer, Map<LocalDate, String>> mkByYear = new HashMap<>();
            affected = 0;
            for (LocalDate d = startDate; !d.isAfter(endDate); d = d.plusDays(1)) {
                int y = d.getYear();
                ensureBaselineYearInitialized(y);
                if (!holByYear.containsKey(y)) {
                    Map<LocalDate, String>[] pair = resolveBestStatutoryMapsForRestore(y);
                    holByYear.put(y, pair[0]);
                    mkByYear.put(y, pair[1]);
                }
                SysLoadCalendar baseline = buildBaselineGlobalDay(d, holByYear.get(y), mkByYear.get(y), new Date());
                updateDayTypeInternal(GLOBAL_PROJECT_ID, d, baseline.getDayType(), baseline.getHolidayName());
                affected++;
            }
        }
        notifyCalendarStale(pid);
        return affected;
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
        long spanDays = ChronoUnit.DAYS.between(startDate, endDate) + 1L;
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

    private int clearOwnYearVacationOverrides(long pid, int year) {
        if (pid <= GLOBAL_PROJECT_ID) {
            List<SysLoadCalendar> vacRows = calendarMapper.selectList(
                    new LambdaQueryWrapper<SysLoadCalendar>()
                            .eq(SysLoadCalendar::getProjectId, GLOBAL_PROJECT_ID)
                            .eq(SysLoadCalendar::getCalYear, year)
                            .eq(SysLoadCalendar::getDayType, "VACATION"));
            if (vacRows.isEmpty()) {
                return 0;
            }
            Map<LocalDate, String>[] pair = resolveBestStatutoryMapsForRestore(year);
            Date now = new Date();
            for (SysLoadCalendar r : vacRows) {
                SysLoadCalendar baseline = buildBaselineGlobalDay(r.getCalDate(), pair[0], pair[1], now);
                r.setDayType(baseline.getDayType());
                r.setHolidayName(baseline.getHolidayName());
                r.setUpdateTime(now);
                calendarMapper.updateById(r);
            }
            return vacRows.size();
        }

        // 先检查是否与跨年寒假相连（如上年12月下旬连到本年1月1日，或本年12月31日连到次年1-2月）
        List<Long> extraIdsToDelete = new ArrayList<>();
        SysLoadCalendar jan1 = calendarMapper.selectOne(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .eq(SysLoadCalendar::getProjectId, pid)
                        .eq(SysLoadCalendar::getCalDate, LocalDate.of(year, 1, 1))
                        .eq(SysLoadCalendar::getDayType, "VACATION")
                        .last("LIMIT 1"));
        if (jan1 != null) {
            List<SysLoadCalendar> prevDec = calendarMapper.selectList(
                    new LambdaQueryWrapper<SysLoadCalendar>()
                            .eq(SysLoadCalendar::getProjectId, pid)
                            .eq(SysLoadCalendar::getDayType, "VACATION")
                            .ge(SysLoadCalendar::getCalDate, LocalDate.of(year - 1, 12, 1))
                            .le(SysLoadCalendar::getCalDate, LocalDate.of(year - 1, 12, 31))
                            .orderByDesc(SysLoadCalendar::getCalDate));
            LocalDate expected = LocalDate.of(year - 1, 12, 31);
            for (SysLoadCalendar r : prevDec) {
                if (expected.equals(r.getCalDate())) {
                    extraIdsToDelete.add(r.getId());
                    expected = expected.minusDays(1);
                } else {
                    break;
                }
            }
        }

        SysLoadCalendar dec31 = calendarMapper.selectOne(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .eq(SysLoadCalendar::getProjectId, pid)
                        .eq(SysLoadCalendar::getCalDate, LocalDate.of(year, 12, 31))
                        .eq(SysLoadCalendar::getDayType, "VACATION")
                        .last("LIMIT 1"));
        if (dec31 != null) {
            List<SysLoadCalendar> nextEarly = calendarMapper.selectList(
                    new LambdaQueryWrapper<SysLoadCalendar>()
                            .eq(SysLoadCalendar::getProjectId, pid)
                            .eq(SysLoadCalendar::getDayType, "VACATION")
                            .ge(SysLoadCalendar::getCalDate, LocalDate.of(year + 1, 1, 1))
                            .le(SysLoadCalendar::getCalDate, LocalDate.of(year + 1, 3, 15))
                            .orderByAsc(SysLoadCalendar::getCalDate));
            LocalDate expected = LocalDate.of(year + 1, 1, 1);
            for (SysLoadCalendar r : nextEarly) {
                if (expected.equals(r.getCalDate())) {
                    extraIdsToDelete.add(r.getId());
                    expected = expected.plusDays(1);
                } else {
                    break;
                }
            }
        }

        int deleted = calendarMapper.delete(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .eq(SysLoadCalendar::getProjectId, pid)
                        .eq(SysLoadCalendar::getCalYear, year)
                        .eq(SysLoadCalendar::getDayType, "VACATION"));
        if (!extraIdsToDelete.isEmpty()) {
            deleted += calendarMapper.deleteByIds(extraIdsToDelete);
        }
        return deleted;
    }

    private List<Map<String, Object>> extractMergedVacationRanges(
            long pid,
            int year,
            List<SysLoadCalendar> yearRows,
            List<Long> chain,
            Map<Long, String> projNames) {
        List<VacationSegment> segments = new ArrayList<>();
        VacationSegment cur = null;

        for (SysLoadCalendar row : yearRows) {
            if (!"VACATION".equals(row.getDayType())) {
                cur = null;
                continue;
            }
            String scope = row.getSourceScope() != null ? row.getSourceScope() : "GLOBAL";
            String scopeName = row.getSourceProjectName() != null ? row.getSourceProjectName() : "";
            String hName = row.getHolidayName() != null ? row.getHolidayName().trim() : "";

            boolean canMerge = cur != null
                    && cur.endDate.plusDays(1).equals(row.getCalDate())
                    && Objects.equals(cur.sourceScope, scope)
                    && Objects.equals(cur.sourceProjectName, scopeName)
                    && !isConflictingSeasonLabel(cur.holidayName, hName);
            if (canMerge) {
                cur.endDate = row.getCalDate();
                cur.daysInYear++;
                cur.holidayName = chooseBetterVacationLabel(cur.holidayName, hName);
            } else {
                cur = new VacationSegment();
                cur.startDate = row.getCalDate();
                cur.endDate = row.getCalDate();
                cur.daysInYear = 1;
                cur.sourceScope = scope;
                cur.sourceProjectName = scopeName;
                cur.holidayName = hName.isEmpty() ? "寒暑假放假" : hName;
                segments.add(cur);
            }
        }

        // 跨年边界延伸：若首段起于 1月1日，向前探测上年12月；若末段止于 12月31日，向后探测次年1~3月
        if (!segments.isEmpty()) {
            VacationSegment first = segments.get(0);
            if (first.startDate.equals(LocalDate.of(year, 1, 1))) {
                Map<LocalDate, SysLoadCalendar> prevMerged =
                        loadExistingMergedDateWindow(pid, chain, projNames,
                                LocalDate.of(year - 1, 12, 1), LocalDate.of(year - 1, 12, 31));
                LocalDate probe = LocalDate.of(year - 1, 12, 31);
                while (prevMerged.containsKey(probe)) {
                    SysLoadCalendar r = prevMerged.get(probe);
                    if ("VACATION".equals(r.getDayType())
                            && Objects.equals(r.getSourceScope(), first.sourceScope)
                            && Objects.equals(r.getSourceProjectName(), first.sourceProjectName)) {
                        first.startDate = probe;
                        first.holidayName = chooseBetterVacationLabel(first.holidayName, r.getHolidayName());
                        probe = probe.minusDays(1);
                    } else {
                        break;
                    }
                }
            }
            VacationSegment last = segments.get(segments.size() - 1);
            if (last.endDate.equals(LocalDate.of(year, 12, 31))) {
                Map<LocalDate, SysLoadCalendar> nextMerged =
                        loadExistingMergedDateWindow(pid, chain, projNames,
                                LocalDate.of(year + 1, 1, 1), LocalDate.of(year + 1, 3, 15));
                LocalDate probe = LocalDate.of(year + 1, 1, 1);
                while (nextMerged.containsKey(probe)) {
                    SysLoadCalendar r = nextMerged.get(probe);
                    if ("VACATION".equals(r.getDayType())
                            && Objects.equals(r.getSourceScope(), last.sourceScope)
                            && Objects.equals(r.getSourceProjectName(), last.sourceProjectName)) {
                        last.endDate = probe;
                        last.holidayName = chooseBetterVacationLabel(last.holidayName, r.getHolidayName());
                        probe = probe.plusDays(1);
                    } else {
                        break;
                    }
                }
            }
        }

        List<Map<String, Object>> out = new ArrayList<>(segments.size());
        for (VacationSegment seg : segments) {
            long totalDays = ChronoUnit.DAYS.between(seg.startDate, seg.endDate) + 1L;
            String category = normalizeVacationCategory(null, seg.holidayName, seg.startDate, seg.endDate);
            boolean editable = pid > GLOBAL_PROJECT_ID
                    ? "PROJECT".equals(seg.sourceScope)
                    : "GLOBAL".equals(seg.sourceScope);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("startDate", seg.startDate.toString());
            item.put("endDate", seg.endDate.toString());
            item.put("days", (int) totalDays);
            item.put("daysInYear", seg.daysInYear);
            item.put("crossYear", seg.startDate.getYear() != seg.endDate.getYear());
            item.put("holidayName", seg.holidayName);
            item.put("category", category);
            item.put("sourceScope", seg.sourceScope);
            item.put("sourceProjectName", seg.sourceProjectName);
            item.put("editable", editable);
            out.add(item);
        }
        return out;
    }

    private Map<LocalDate, SysLoadCalendar> loadExistingMergedDateWindow(
            long pid,
            List<Long> chain,
            Map<Long, String> projNames,
            LocalDate from,
            LocalDate to) {
        List<SysLoadCalendar> rows = calendarMapper.selectList(
                new LambdaQueryWrapper<SysLoadCalendar>()
                        .in(SysLoadCalendar::getProjectId, chain)
                        .ge(SysLoadCalendar::getCalDate, from)
                        .le(SysLoadCalendar::getCalDate, to)
                        .orderByAsc(SysLoadCalendar::getCalDate));
        if (rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, List<SysLoadCalendar>> byLayer = new HashMap<>();
        for (SysLoadCalendar item : rows) {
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
        return merged;
    }

    private static boolean isConflictingSeasonLabel(String a, String b) {
        String sa = a == null ? "" : a;
        String sb = b == null ? "" : b;
        boolean aWinter = sa.contains("寒假") && !sa.contains("暑假");
        boolean bWinter = sb.contains("寒假") && !sb.contains("暑假");
        boolean aSummer = sa.contains("暑假") && !sa.contains("寒假");
        boolean bSummer = sb.contains("暑假") && !sb.contains("寒假");
        return (aWinter && bSummer) || (aSummer && bWinter);
    }

    private static String chooseBetterVacationLabel(String a, String b) {
        String sa = a == null ? "" : a.trim();
        String sb = b == null ? "" : b.trim();
        if (sa.isEmpty()) return sb.isEmpty() ? "寒暑假放假" : sb;
        if (sb.isEmpty()) return sa;
        boolean aGeneric = sa.equals("寒暑假/放假") || sa.equals("寒暑假放假") || sa.equals("寒暑假/放假(手动调整)");
        boolean bGeneric = sb.equals("寒暑假/放假") || sb.equals("寒暑假放假") || sb.equals("寒暑假/放假(手动调整)");
        if (aGeneric && !bGeneric) return sb;
        return sa;
    }

    private static String normalizeVacationCategory(String rawCategory, String label, LocalDate start, LocalDate end) {
        if (rawCategory != null && !rawCategory.trim().isEmpty()) {
            String c = rawCategory.trim().toUpperCase(Locale.ROOT);
            if ("WINTER".equals(c) || "SUMMER".equals(c) || "OTHER".equals(c)) {
                return c;
            }
        }
        String s = label == null ? "" : label.trim();
        if (s.contains("寒假") && !s.contains("暑假")) {
            return "WINTER";
        }
        if (s.contains("暑假") && !s.contains("寒假")) {
            return "SUMMER";
        }
        if (start != null && end != null) {
            long halfDays = ChronoUnit.DAYS.between(start, end) / 2L;
            int midMonth = start.plusDays(halfDays).getMonthValue();
            if (midMonth == 12 || midMonth == 1 || midMonth == 2) {
                return "WINTER";
            }
            if (midMonth == 6 || midMonth == 7 || midMonth == 8) {
                return "SUMMER";
            }
        }
        return "OTHER";
    }

    private static String defaultVacationRangeLabel(int year, String category) {
        if ("WINTER".equals(category)) {
            return year + "年寒假";
        }
        if ("SUMMER".equals(category)) {
            return year + "年暑假";
        }
        return year + "年集中放假";
    }

    private static boolean isOrdinaryWeekendLabel(String label) {
        return "周六休息".equals(label) || "周日休息".equals(label) || "周末".equals(label);
    }

    private List<Map<String, Object>> groupStatutoryHolidayIntervals(Map<LocalDate, String> holidays) {
        if (holidays == null || holidays.isEmpty()) {
            return Collections.emptyList();
        }
        Map<LocalDate, String> sorted = new TreeMap<>(holidays);
        List<Map<String, Object>> groups = new ArrayList<>();
        LocalDate curStart = null;
        LocalDate curEnd = null;
        String curName = null;
        int curDays = 0;

        for (Map.Entry<LocalDate, String> e : sorted.entrySet()) {
            LocalDate d = e.getKey();
            String name = normalizeStatutoryDisplayName(e.getValue());
            if (curStart != null && curEnd.plusDays(1).equals(d) && Objects.equals(curName, name)) {
                curEnd = d;
                curDays++;
            } else {
                if (curStart != null) {
                    groups.add(buildHolidayIntervalItem(curName, curStart, curEnd, curDays));
                }
                curStart = d;
                curEnd = d;
                curName = name;
                curDays = 1;
            }
        }
        if (curStart != null) {
            groups.add(buildHolidayIntervalItem(curName, curStart, curEnd, curDays));
        }
        return groups;
    }

    private static String normalizeStatutoryDisplayName(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.startsWith("元旦")) return "元旦";
        if (s.isEmpty()) return "法定节假日";
        return s;
    }

    private static Map<String, Object> buildHolidayIntervalItem(String name, LocalDate start, LocalDate end, int days) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("startDate", start.toString());
        m.put("endDate", end.toString());
        m.put("month", start.getMonthValue());
        m.put("days", days);
        return m;
    }

    private List<Map<String, Object>> formatMakeupWorkdayList(Map<LocalDate, String> makeups) {
        if (makeups == null || makeups.isEmpty()) {
            return Collections.emptyList();
        }
        Map<LocalDate, String> sorted = new TreeMap<>(makeups);
        List<Map<String, Object>> out = new ArrayList<>(sorted.size());
        for (Map.Entry<LocalDate, String> e : sorted.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", e.getKey().toString());
            m.put("month", e.getKey().getMonthValue());
            m.put("dayOfWeek", e.getKey().getDayOfWeek().getValue());
            m.put("holidayName", e.getValue());
            out.add(m);
        }
        return out;
    }

    private Map<String, Object> buildSyncMeta(StatutoryHolidayOnlineClient.StatutoryHolidayFetchResult res) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("online", true);
        meta.put("sourceCode", res.getSourceCode());
        meta.put("sourceLabel", res.getSourceLabel());
        meta.put("sourceUrl", res.getSourceUrl());
        meta.put("officialPapers", res.getOfficialPapers());
        meta.put("fetchedAt", res.getFetchedAt());
        meta.put("fallbackReason", null);
        return meta;
    }

    private Map<String, Object> buildBuiltinSyncMeta(int year, String fallbackReason) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("online", false);
        meta.put("sourceCode", "LOCAL_BUILTIN");
        boolean hasOfficialBuiltin = (year >= 2024 && year <= 2027);
        meta.put("sourceLabel", hasOfficialBuiltin
                ? "本地内置法定节假日规则 (" + year + "年完整版)"
                : "本地内置通用规则（建议联网同步最新国务院安排）");
        meta.put("sourceUrl", null);
        meta.put("officialPapers", Collections.emptyList());
        meta.put("fetchedAt", null);
        meta.put("fallbackReason", fallbackReason);
        return meta;
    }

    @SuppressWarnings("unchecked")
    private Map<LocalDate, String>[] resolveBestStatutoryMapsForRestore(int year) {
        if (onlineHolidayClient != null && onlineHolidayClient.isOnlineSyncEnabled()) {
            StatutoryHolidayOnlineClient.StatutoryHolidayFetchResult res =
                    onlineHolidayClient.fetchYearHolidays(year, false);
            if (res.isOnline()) {
                return new Map[]{res.getStatutoryHolidays(), res.getMakeupWorkdays()};
            }
        }
        return new Map[]{getStatutoryHolidays(year), getMakeupWorkdays(year)};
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
        if (year == 2024) {
            // 2024春节 (2月10日~2月17日)
            for (int d = 10; d <= 17; d++) {
                map.put(LocalDate.of(2024, 2, d), "春节");
            }
            // 清明节 (4月4日~4月6日)
            map.put(LocalDate.of(2024, 4, 4), "清明节");
            map.put(LocalDate.of(2024, 4, 5), "清明节");
            map.put(LocalDate.of(2024, 4, 6), "清明节");
            // 劳动节 (5月1日~5月5日)
            map.put(LocalDate.of(2024, 5, 4), "劳动节");
            map.put(LocalDate.of(2024, 5, 5), "劳动节");
            // 端午节 (6月10日)
            map.put(LocalDate.of(2024, 6, 10), "端午节");
            // 中秋节 (9月15日~9月17日)
            map.put(LocalDate.of(2024, 9, 15), "中秋节");
            map.put(LocalDate.of(2024, 9, 16), "中秋节");
            map.put(LocalDate.of(2024, 9, 17), "中秋节");
        } else if (year == 2025) {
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
        } else if (year == 2027) {
            // 2027元旦 (1月1日~1月3日)
            map.put(LocalDate.of(2027, 1, 2), "元旦");
            map.put(LocalDate.of(2027, 1, 3), "元旦");
            // 2027春节 (2月5日~2月13日)
            for (int d = 5; d <= 13; d++) {
                map.put(LocalDate.of(2027, 2, d), "春节");
            }
            // 清明节 (4月3日~4月5日)
            map.put(LocalDate.of(2027, 4, 3), "清明节");
            map.put(LocalDate.of(2027, 4, 4), "清明节");
            map.put(LocalDate.of(2027, 4, 5), "清明节");
            // 劳动节 (5月1日~5月5日)
            map.put(LocalDate.of(2027, 5, 4), "劳动节");
            map.put(LocalDate.of(2027, 5, 5), "劳动节");
            // 端午节 (6月9日)
            map.put(LocalDate.of(2027, 6, 9), "端午节");
            // 中秋节 (9月15日)
            map.put(LocalDate.of(2027, 9, 15), "中秋节");
        }
        return map;
    }

    private Map<LocalDate, String> getMakeupWorkdays(int year) {
        Map<LocalDate, String> map = new HashMap<>();
        if (year == 2024) {
            map.put(LocalDate.of(2024, 2, 4), "春节前调休补班");
            map.put(LocalDate.of(2024, 2, 18), "春节后调休补班");
            map.put(LocalDate.of(2024, 4, 7), "清明节调休补班");
            map.put(LocalDate.of(2024, 4, 28), "劳动节调休补班");
            map.put(LocalDate.of(2024, 5, 11), "劳动节调休补班");
            map.put(LocalDate.of(2024, 9, 14), "中秋节调休补班");
            map.put(LocalDate.of(2024, 9, 29), "国庆节调休补班");
            map.put(LocalDate.of(2024, 10, 12), "国庆节调休补班");
        } else if (year == 2025) {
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
        } else if (year == 2027) {
            map.put(LocalDate.of(2027, 1, 31), "春节前调休补班");
            map.put(LocalDate.of(2027, 2, 14), "春节后调休补班");
            map.put(LocalDate.of(2027, 5, 8), "劳动节调休补班");
            map.put(LocalDate.of(2027, 9, 26), "国庆节调休补班");
            map.put(LocalDate.of(2027, 10, 9), "国庆节调休补班");
        }
        return map;
    }

    private static class VacationSegment {
        LocalDate startDate;
        LocalDate endDate;
        int daysInYear;
        String holidayName;
        String sourceScope;
        String sourceProjectName;
    }

    public static class VacationRangeInput {
        private LocalDate startDate;
        private LocalDate endDate;
        private String holidayName;
        private String category;

        public VacationRangeInput() {
        }

        public VacationRangeInput(LocalDate startDate, LocalDate endDate, String holidayName, String category) {
            this.startDate = startDate;
            this.endDate = endDate;
            this.holidayName = holidayName;
            this.category = category;
        }

        public LocalDate getStartDate() { return startDate; }
        public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
        public LocalDate getEndDate() { return endDate; }
        public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
        public String getHolidayName() { return holidayName; }
        public void setHolidayName(String holidayName) { this.holidayName = holidayName; }
        public String getCategory() { return category; }
        public void setCategory(String category) { this.category = category; }
    }
}
