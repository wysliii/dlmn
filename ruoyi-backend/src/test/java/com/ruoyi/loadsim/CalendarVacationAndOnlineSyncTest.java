package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.StatutoryHolidayOnlineClient;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.domain.SysMenu;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.mapper.SysMenuMapper;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysUserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 寒暑假时间段直接设置 + 中国法定节假日联网同步 回归与集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class CalendarVacationAndOnlineSyncTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CalendarService calendarService;

    @Autowired
    private StatutoryHolidayOnlineClient onlineHolidayClient;

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private SysUserService userService;

    @Autowired
    private SysMenuService menuService;

    @Autowired
    private SysMenuMapper menuMapper;

    @Test
    public void testOnlineHolidayClientMultiSourceParsingAndFallback() {
        StatutoryHolidayOnlineClient client = new StatutoryHolidayOnlineClient(
                objectMapper, true, 2000, 2000, 60, "");

        // 1. holiday-cn 主源正常解析（含官方公告链接、法定放假、调休补班）
        client.setHttpFetcher((url, cto, rto) -> {
            if (url.contains("cdn.jsdelivr.net")) {
                String json = "{"
                        + "\"year\":2028,"
                        + "\"papers\":[\"https://www.gov.cn/zhengce/202711/content_test.htm\"],"
                        + "\"days\":["
                        + "  {\"name\":\"元旦\",\"date\":\"2028-01-01\",\"isOffDay\":true},"
                        + "  {\"name\":\"春节\",\"date\":\"2028-01-26\",\"isOffDay\":true},"
                        + "  {\"name\":\"春节\",\"date\":\"2028-01-27\",\"isOffDay\":true},"
                        + "  {\"name\":\"春节\",\"date\":\"2028-01-29\",\"isOffDay\":false}"
                        + "]}";
                return new StatutoryHolidayOnlineClient.HttpFetchResponse(200, json);
            }
            return new StatutoryHolidayOnlineClient.HttpFetchResponse(404, "");
        });

        StatutoryHolidayOnlineClient.StatutoryHolidayFetchResult r1 = client.fetchYearHolidays(2028, true);
        Assertions.assertTrue(r1.isOnline());
        Assertions.assertEquals("HOLIDAY_CN_JSDELIVR", r1.getSourceCode());
        Assertions.assertEquals(3, r1.getStatutoryHolidays().size());
        Assertions.assertEquals("春节", r1.getStatutoryHolidays().get(LocalDate.of(2028, 1, 26)));
        Assertions.assertEquals("春节调休补班", r1.getMakeupWorkdays().get(LocalDate.of(2028, 1, 29)));
        Assertions.assertEquals(1, r1.getOfficialPapers().size());

        // 2. holiday-cn 两个 CDN 均失败，自动降级至 timor.tech 并成功解析
        client.setHttpFetcher((url, cto, rto) -> {
            if (url.contains("jsdelivr.net")) {
                throw new IOException("模拟 CDN 超时");
            }
            if (url.contains("timor.tech")) {
                String json = "{"
                        + "\"code\":0,"
                        + "\"holiday\":{"
                        + "  \"01-01\":{\"holiday\":true,\"name\":\"元旦\",\"date\":\"2029-01-01\"},"
                        + "  \"02-11\":{\"holiday\":false,\"name\":\"春节前补班\",\"target\":\"春节\",\"date\":\"2029-02-11\"},"
                        + "  \"02-13\":{\"holiday\":true,\"name\":\"春节\",\"date\":\"2029-02-13\"}"
                        + "}}";
                return new StatutoryHolidayOnlineClient.HttpFetchResponse(200, json);
            }
            return new StatutoryHolidayOnlineClient.HttpFetchResponse(500, "");
        });

        StatutoryHolidayOnlineClient.StatutoryHolidayFetchResult r2 = client.fetchYearHolidays(2029, true);
        Assertions.assertTrue(r2.isOnline());
        Assertions.assertEquals("TIMOR_TECH", r2.getSourceCode());
        Assertions.assertEquals("春节", r2.getStatutoryHolidays().get(LocalDate.of(2029, 2, 13)));
        Assertions.assertEquals("春节前补班", r2.getMakeupWorkdays().get(LocalDate.of(2029, 2, 11)));

        // 3. 所有在线源均不可用时优雅返回 online=false
        client.setHttpFetcher((url, cto, rto) -> {
            throw new IOException("离线无外网");
        });
        StatutoryHolidayOnlineClient.StatutoryHolidayFetchResult r3 = client.fetchYearHolidays(2030, true);
        Assertions.assertFalse(r3.isOnline());
        Assertions.assertNotNull(r3.getFallbackReason());
        Assertions.assertTrue(r3.getFallbackReason().contains("离线无外网"));
    }

    @Test
    public void testVacationRangesSaveShrinkCrossYearClearAndGroupInheritance() throws Exception {
        String suffix = String.valueOf(System.nanoTime());
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        // 创建教育分组 -> 学校子项目
        LoadProject group = new LoadProject();
        group.setProjectCode("EDU-GRP-" + suffix);
        group.setProjectName("教育系统分组_" + suffix);
        group.setNodeType("GROUP");
        group.setDefaultYear(2026);
        Long groupId = projectService.createProject(group).getProjectId();

        LoadProject school = new LoadProject();
        school.setParentId(groupId);
        school.setProjectCode("EDU-SCH-" + suffix);
        school.setProjectName("第一实验中学_" + suffix);
        school.setNodeType("PROJECT");
        school.setSceneType("SCHOOL");
        school.setDefaultYear(2026);
        Long schoolId = projectService.createProject(school).getProjectId();

        // 1. 在教育分组设置统一寒暑假，验证子学校自动继承并能在 summary 中识别为 inheritedVacationRanges
        String groupPayload = "{"
                + "\"projectId\":" + groupId + ","
                + "\"year\":2026,"
                + "\"replaceExistingYearVacations\":true,"
                + "\"ranges\":["
                + "  {\"startDate\":\"2026-01-15\",\"endDate\":\"2026-02-25\",\"holidayName\":\"2026年寒假\",\"category\":\"WINTER\"},"
                + "  {\"startDate\":\"2026-07-05\",\"endDate\":\"2026-08-31\",\"holidayName\":\"2026年暑假\",\"category\":\"SUMMER\"}"
                + "]}";
        mockMvc.perform(post("/api/loadsim/calendar/vacation-ranges")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(groupPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.rangeCount").value(2))
                .andExpect(jsonPath("$.data.appliedDays").value(100));

        MvcResult inheritedSummaryRes = mockMvc.perform(get("/api/loadsim/calendar/summary")
                        .param("year", "2026")
                        .param("projectId", String.valueOf(schoolId))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.stats.vacationCount").value(100))
                .andExpect(jsonPath("$.data.inheritedVacationRanges.length()").value(2))
                .andExpect(jsonPath("$.data.ownVacationRanges.length()").value(0))
                .andReturn();
        JsonNode inhNode = objectMapper.readTree(inheritedSummaryRes.getResponse().getContentAsString()).path("data");
        Assertions.assertEquals("2026-01-15", inhNode.path("inheritedVacationRanges").get(0).path("startDate").asText());
        Assertions.assertEquals("WINTER", inhNode.path("inheritedVacationRanges").get(0).path("category").asText());

        // 2. 创建独立学校（无分组继承），测试跨年寒假保存 + 缩减替换时被移出日期干净恢复为周末/法定节假日
        LoadProject soloSchool = new LoadProject();
        soloSchool.setProjectCode("SOLO-SCH-" + suffix);
        soloSchool.setProjectName("独立实验学校_" + suffix);
        soloSchool.setNodeType("PROJECT");
        soloSchool.setSceneType("SCHOOL");
        soloSchool.setDefaultYear(2026);
        Long soloId = projectService.createProject(soloSchool).getProjectId();

        String crossYearPayload = "{"
                + "\"projectId\":" + soloId + ","
                + "\"year\":2026,"
                + "\"replaceExistingYearVacations\":true,"
                + "\"ranges\":["
                + "  {\"startDate\":\"2025-12-25\",\"endDate\":\"2026-02-20\",\"holidayName\":\"2026年跨年寒假\",\"category\":\"WINTER\"},"
                + "  {\"startDate\":\"2026-07-10\",\"endDate\":\"2026-08-25\",\"holidayName\":\"2026年暑假\",\"category\":\"SUMMER\"}"
                + "]}";
        mockMvc.perform(post("/api/loadsim/calendar/vacation-ranges")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(crossYearPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 校验 summary 自动识别跨年寒假完整起止 (2025-12-25 ~ 2026-02-20)
        MvcResult crossSummary = mockMvc.perform(get("/api/loadsim/calendar/summary")
                        .param("year", "2026")
                        .param("projectId", String.valueOf(soloId))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ownVacationRanges.length()").value(2))
                .andReturn();
        JsonNode crossFirst = objectMapper.readTree(crossSummary.getResponse().getContentAsString())
                .path("data").path("ownVacationRanges").get(0);
        Assertions.assertEquals("2025-12-25", crossFirst.path("startDate").asText());
        Assertions.assertEquals("2026-02-20", crossFirst.path("endDate").asText());
        Assertions.assertTrue(crossFirst.path("crossYear").asBoolean());

        // 缩减寒假为 2026-01-20 ~ 2026-02-10：
        // - 2025-12-25（跨年尾段）应被自动清除回退为 WORKDAY
        // - 2026-01-01（元旦）应恢复为 NON_WORKDAY（绝不能错变成 WORKDAY）
        // - 2026-02-17（春节）应恢复为 NON_WORKDAY
        // - 2026-01-10（周六）应恢复为 NON_WORKDAY
        // - 2026-01-12（周一）应恢复为 WORKDAY
        String shrunkPayload = "{"
                + "\"projectId\":" + soloId + ","
                + "\"year\":2026,"
                + "\"replaceExistingYearVacations\":true,"
                + "\"ranges\":["
                + "  {\"startDate\":\"2026-01-20\",\"endDate\":\"2026-02-10\",\"holidayName\":\"2026年寒假\",\"category\":\"WINTER\"}"
                + "]}";
        mockMvc.perform(post("/api/loadsim/calendar/vacation-ranges")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(shrunkPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.appliedDays").value(22));

        Map<LocalDate, String> cal2025 = calendarService.ensureAndGetYearCalendarMap(soloId, 2025);
        Map<LocalDate, String> cal2026 = calendarService.ensureAndGetYearCalendarMap(soloId, 2026);
        Assertions.assertEquals("WORKDAY", cal2025.get(LocalDate.of(2025, 12, 25)));
        Assertions.assertEquals("NON_WORKDAY", cal2026.get(LocalDate.of(2026, 1, 1)));
        Assertions.assertEquals("NON_WORKDAY", cal2026.get(LocalDate.of(2026, 1, 10)));
        Assertions.assertEquals("WORKDAY", cal2026.get(LocalDate.of(2026, 1, 12)));
        Assertions.assertEquals("VACATION", cal2026.get(LocalDate.of(2026, 1, 25)));
        Assertions.assertEquals("NON_WORKDAY", cal2026.get(LocalDate.of(2026, 2, 17)));
        Assertions.assertEquals("WORKDAY", cal2026.get(LocalDate.of(2026, 7, 15)));

        // 3. 安全清除指定区间覆盖（clear-range）：清除 2026-01-24(周六) ~ 2026-01-26(周一)
        // 周六、周日应恢复 NON_WORKDAY，周一恢复 WORKDAY
        mockMvc.perform(post("/api/loadsim/calendar/clear-range")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + soloId + ",\"startDate\":\"2026-01-24\",\"endDate\":\"2026-01-26\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        Map<LocalDate, String> afterClear = calendarService.ensureAndGetYearCalendarMap(soloId, 2026);
        Assertions.assertEquals("NON_WORKDAY", afterClear.get(LocalDate.of(2026, 1, 24)));
        Assertions.assertEquals("NON_WORKDAY", afterClear.get(LocalDate.of(2026, 1, 25)));
        Assertions.assertEquals("WORKDAY", afterClear.get(LocalDate.of(2026, 1, 26)));
        Assertions.assertEquals("VACATION", afterClear.get(LocalDate.of(2026, 1, 27)));
    }

    @Test
    public void testOnlineSyncEndpointUpdatesGlobalPreservesProjectVacationAndBlocksNonAdmin() throws Exception {
        String suffix = String.valueOf(System.nanoTime());
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        // 准备非超管但具备 calendar:edit 权限的用户
        LoadProject school = new LoadProject();
        school.setProjectCode("SYNC-SCH-" + suffix);
        school.setProjectName("联网同步测试学校_" + suffix);
        school.setNodeType("PROJECT");
        school.setSceneType("SCHOOL");
        school.setDefaultYear(2028);
        Long schoolId = projectService.createProject(school).getProjectId();

        SysRole role = new SysRole();
        role.setRoleKey("cal_editor_" + suffix);
        role.setRoleName("日历编辑专员");
        role.setStatus("0");
        role.setDataScope("2");
        List<Long> menuIds = menuMapper.selectList(null).stream()
                .filter(m -> "loadsim:calendar:list".equals(m.getPerms()) || "loadsim:calendar:edit".equals(m.getPerms()))
                .map(SysMenu::getMenuId)
                .collect(Collectors.toList());
        menuService.saveRoleWithMenus(role, menuIds, Collections.singletonList(schoolId));
        userService.createUser("cal_u_" + suffix, "日历编辑", "Pass@1234", role.getRoleKey(), "测试");
        String normalToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("cal_u_" + suffix));

        // 1. 非超管调用联网同步全局法定节假日严格 403
        mockMvc.perform(post("/api/loadsim/calendar/sync-holidays")
                        .param("year", "2028")
                        .header("Authorization", "Bearer " + normalToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 先在该学校设置 2028 年暑假，确认后续联网同步全局节假日不会覆盖学校寒暑假
        calendarService.saveVacationRanges(
                schoolId,
                2028,
                Collections.singletonList(new CalendarService.VacationRangeInput(
                        LocalDate.of(2028, 7, 10), LocalDate.of(2028, 8, 20), "2028年暑假", "SUMMER")),
                true);

        try {
            // 2. 注入模拟在线源，超管调用联网同步 2028 年法定节假日
            onlineHolidayClient.setHttpFetcher((url, cto, rto) -> {
                if (url.contains("cdn.jsdelivr.net") && url.contains("2028.json")) {
                    String json = "{"
                            + "\"year\":2028,"
                            + "\"papers\":[\"https://www.gov.cn/zhengce/202711/content_2028.htm\"],"
                            + "\"days\":["
                            + "  {\"name\":\"元旦\",\"date\":\"2028-01-01\",\"isOffDay\":true},"
                            + "  {\"name\":\"元旦\",\"date\":\"2028-01-02\",\"isOffDay\":true},"
                            + "  {\"name\":\"春节\",\"date\":\"2028-01-26\",\"isOffDay\":true},"
                            + "  {\"name\":\"春节\",\"date\":\"2028-01-27\",\"isOffDay\":true},"
                            + "  {\"name\":\"春节\",\"date\":\"2028-01-22\",\"isOffDay\":false}"
                            + "]}";
                    return new StatutoryHolidayOnlineClient.HttpFetchResponse(200, json);
                }
                return new StatutoryHolidayOnlineClient.HttpFetchResponse(404, "");
            });

            mockMvc.perform(post("/api/loadsim/calendar/sync-holidays")
                            .param("year", "2028")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.online").value(true))
                    .andExpect(jsonPath("$.data.holidayDaysCount").value(4))
                    .andExpect(jsonPath("$.data.makeupWorkdaysCount").value(1));

            // 验证全局法定节假日与补班已更新，同时学校暑假完整保留
            Map<LocalDate, String> schoolCal2028 = calendarService.ensureAndGetYearCalendarMap(schoolId, 2028);
            Assertions.assertEquals("NON_WORKDAY", schoolCal2028.get(LocalDate.of(2028, 1, 26)));
            Assertions.assertEquals("WORKDAY", schoolCal2028.get(LocalDate.of(2028, 1, 22)));
            Assertions.assertEquals("VACATION", schoolCal2028.get(LocalDate.of(2028, 7, 15)));

            // 验证 summary 返回在线同步来源与国务院公告链接
            mockMvc.perform(get("/api/loadsim/calendar/summary")
                            .param("year", "2028")
                            .param("projectId", String.valueOf(schoolId))
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.holidaySyncMeta.online").value(true))
                    .andExpect(jsonPath("$.data.holidaySyncMeta.officialPapers[0]")
                            .value("https://www.gov.cn/zhengce/202711/content_2028.htm"));

            // 3. 模拟断网且 fallbackToBuiltin=false，应明确返回错误且不破坏已入库的 2028 联网数据
            onlineHolidayClient.setHttpFetcher((url, cto, rto) -> {
                throw new IOException("模拟断网");
            });
            mockMvc.perform(post("/api/loadsim/calendar/sync-holidays")
                            .param("year", "2028")
                            .param("fallbackToBuiltin", "false")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500));

            // 已入库数据未被破坏
            Map<LocalDate, String> afterFailedSync = calendarService.ensureAndGetYearCalendarMap(schoolId, 2028);
            Assertions.assertEquals("NON_WORKDAY", afterFailedSync.get(LocalDate.of(2028, 1, 26)));
            Assertions.assertEquals("WORKDAY", afterFailedSync.get(LocalDate.of(2028, 1, 22)));
        } finally {
            onlineHolidayClient.setHttpFetcher(null);
            onlineHolidayClient.clearCache();
        }
    }
}
