package com.ruoyi.loadsim;

import com.ruoyi.loadsim.domain.*;
import com.ruoyi.loadsim.mapper.*;
import com.ruoyi.loadsim.service.*;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysMenu;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysUserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 全链路逻辑删除集成测试：
 * 验证所有删除操作仅更新 del_flag='2'（含 del_token 防唯一键冲突），绝不物理删库，
 * 且删除后对业务查询完全不可见，同时支持同编码/同账号/同日期重建与多次删除。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class LogicalDeleteIntegrationTest {

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadRawImportService rawImportService;

    @Autowired
    private LoadAggregationService aggregationService;

    @Autowired
    private DataQualityService dataQualityService;

    @Autowired
    private ManualDayDataService manualDayDataService;

    @Autowired
    private CalendarService calendarService;

    @Autowired
    private LoadSimulationService simulationService;

    @Autowired
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired
    private SysUserService userService;

    @Autowired
    private SysMenuService menuService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Test
    public void testProjectCascadeLogicalDeleteAndRecreateSameCodeTwice() {
        String code = "PROJ-LD-" + System.currentTimeMillis();

        // 1. 创建项目并填充全链路关联数据
        LoadProject p1 = new LoadProject();
        p1.setProjectCode(code);
        p1.setProjectName("逻辑删除测试项目1");
        p1.setDefaultYear(2026);
        Long pid1 = projectService.createProject(p1).getProjectId();

        StringBuilder badCsv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            badCsv.append(String.format("2026-07-21,表计采样,%02d:00,-10.0,1.0\n", h));
        }
        rawImportService.importCsvText(pid1, badCsv.toString(), "ld.csv", "M_LD", "逻辑删除测试");
        dataQualityService.scanProjectQuality(pid1, true);

        ManualDayDataDto md = new ManualDayDataDto();
        md.setProjectId(pid1);
        md.setDate(LocalDate.of(2026, 8, 15));
        md.setHourlyValues(Collections.nCopies(24, 120.0));
        manualDayDataService.saveManualDay(md);

        calendarService.updateDayType(pid1, LocalDate.of(2026, 7, 13), "VACATION", "暑假测试");
        moduleConfigService.savePayload(pid1, "SCADA_CANVAS", Collections.singletonMap("templateId", "blank"), null, "tester");

        SimulationRequestDto simReq = new SimulationRequestDto();
        simReq.setProjectId(pid1);
        simReq.setSimYear(2026);
        simulationService.generate8760Simulation(simReq);

        // 2. 删除项目（逻辑删除）
        projectService.deleteProject(pid1);

        // 业务查询应不可见
        Assertions.assertNull(projectService.getProject(pid1));
        Assertions.assertTrue(projectService.listProjects().stream().noneMatch(p -> pid1.equals(p.getProjectId())));
        Assertions.assertTrue(rawImportService.listBatches(pid1).isEmpty());
        Assertions.assertTrue(manualDayDataService.listManualDays(pid1).isEmpty());
        Assertions.assertTrue(simulationService.listTasks(pid1).isEmpty());
        Assertions.assertFalse(Boolean.TRUE.equals(moduleConfigService.getSavedPayload(pid1, "SCADA_CANVAS").get("exists")));

        // 物理库中所有表记录必须仍然存在且 del_flag = '2'
        assertPhysicalRowCounts(pid1, "load_project", "project_id", 1);
        assertPhysicalRowCounts(pid1, "load_import_batch", "project_id", 1);
        assertPhysicalRowCounts(pid1, "load_raw_data", "project_id", 24);
        assertPhysicalRowCounts(pid1, "load_aggregated_data", "project_id", 48);
        assertPhysicalRowCounts(pid1, "load_quality_issue", "project_id", 1);
        assertPhysicalRowCounts(pid1, "manual_day_data", "project_id", 1);
        assertPhysicalRowCounts(pid1, "sys_load_calendar", "project_id", 1);
        assertPhysicalRowCounts(pid1, "load_project_module_config", "project_id", 1);
        assertPhysicalRowCounts(pid1, "load_sim_task", "project_id", 1);
        assertPhysicalRowCounts(pid1, "load_simulated_8760", "project_id", 8760);

        // 3. 使用相同 project_code 重建 -> 删除 -> 再重建，均不得出现唯一键冲突
        LoadProject p2 = new LoadProject();
        p2.setProjectCode(code);
        p2.setProjectName("逻辑删除测试项目2");
        p2.setDefaultYear(2026);
        Long pid2 = projectService.createProject(p2).getProjectId();
        Assertions.assertNotEquals(pid1, pid2);
        projectService.deleteProject(pid2);

        LoadProject p3 = new LoadProject();
        p3.setProjectCode(code);
        p3.setProjectName("逻辑删除测试项目3");
        p3.setDefaultYear(2026);
        Long pid3 = projectService.createProject(p3).getProjectId();
        Assertions.assertNotNull(projectService.getProject(pid3));
        projectService.deleteProject(pid3);
    }

    @Test
    public void testBatchAndManualDayLogicalDeleteAndReuse() {
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-BATCH-LD-" + System.currentTimeMillis());
        proj.setProjectName("批次与手动日逻辑删除测试");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        // 1. 导入批次并删除
        StringBuilder csv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            csv.append(String.format("2026-06-01,表计采样,%02d:00,100.0,10.0\n", h));
        }
        rawImportService.importCsvText(pid, csv.toString(), "june1.csv", "M1", "测试批次");
        List<LoadImportBatch> batches = rawImportService.listBatches(pid);
        Assertions.assertEquals(1, batches.size());
        Long batchId = batches.get(0).getBatchId();

        rawImportService.deleteBatch(batchId);
        Assertions.assertTrue(rawImportService.listBatches(pid).isEmpty());
        Assertions.assertTrue(rawImportService.listRawData(pid, batchId, null).isEmpty());

        Integer batchDeletedInDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM load_import_batch WHERE batch_id = ? AND del_flag = '2'",
                Integer.class, batchId);
        Integer rawDeletedInDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM load_raw_data WHERE batch_id = ? AND del_flag = '2'",
                Integer.class, batchId);
        Assertions.assertEquals(1, batchDeletedInDb);
        Assertions.assertEquals(24, rawDeletedInDb);

        // 2. 手动日录入 -> 逻辑删除 -> 同日期再次录入 -> 再次逻辑删除
        LocalDate targetDate = LocalDate.of(2026, 8, 15);
        ManualDayDataDto dto = new ManualDayDataDto();
        dto.setProjectId(pid);
        dto.setDate(targetDate);
        dto.setHourlyValues(Collections.nCopies(24, 250.0));
        ManualDayData m1 = manualDayDataService.saveManualDay(dto);
        Assertions.assertTrue(manualDayDataService.deleteManualDay(m1.getId(), pid));
        Assertions.assertTrue(manualDayDataService.listManualDays(pid).isEmpty());

        ManualDayData m2 = manualDayDataService.saveManualDay(dto);
        Assertions.assertNotEquals(m1.getId(), m2.getId());
        Assertions.assertTrue(manualDayDataService.deleteManualDay(m2.getId(), pid));

        Integer manualDeletedCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM manual_day_data WHERE project_id = ? AND data_date = ? AND del_flag = '2'",
                Integer.class, pid, java.sql.Date.valueOf(targetDate));
        Assertions.assertEquals(2, manualDeletedCount);

        projectService.deleteProject(pid);
    }

    @Test
    public void testSystemUserRoleMenuLogicalDeleteAndRecreate() {
        String suffix = String.valueOf(System.currentTimeMillis());
        String roleKey = "role_ld_" + suffix;
        String username = "user_ld_" + suffix;

        // 1. 创建角色与菜单关联，然后逻辑删除角色再重建同名角色
        SysRole role1 = new SysRole();
        role1.setRoleKey(roleKey);
        role1.setRoleName("逻辑删除测试角色");
        menuService.saveRoleWithMenus(role1, Arrays.asList(2000L, 2001L));

        menuService.deleteRole(role1.getRoleId());
        Assertions.assertTrue(userService.listRoles().stream().noneMatch(r -> role1.getRoleId().equals(r.getRoleId())));
        Integer roleDelCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_role WHERE role_id = ? AND del_flag = '2'",
                Integer.class, role1.getRoleId());
        Integer roleMenuPreserved = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_role_menu WHERE role_id = ?",
                Integer.class, role1.getRoleId());
        Assertions.assertEquals(1, roleDelCount);
        Assertions.assertEquals(2, roleMenuPreserved);

        SysRole role2 = new SysRole();
        role2.setRoleKey(roleKey);
        role2.setRoleName("重建角色");
        menuService.saveRoleWithMenus(role2, Collections.singletonList(2000L));
        Assertions.assertNotEquals(role1.getRoleId(), role2.getRoleId());

        // 2. 创建用户 -> 逻辑删除 -> 验证不可登录且库内保留 -> 同用户名重建 -> 再删除
        SysUser u1 = userService.createUser(username, "测试用户1", "123456", roleKey, "测试");
        userService.deleteUser(u1.getUserId());
        Assertions.assertNull(userService.loadLoginUserByUsername(username));
        Assertions.assertTrue(userService.listUsers().stream().noneMatch(u -> u1.getUserId().equals(u.getUserId())));
        Integer userDelCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_user WHERE user_id = ? AND del_flag = '2'",
                Integer.class, u1.getUserId());
        Integer userRolePreserved = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_user_role WHERE user_id = ?",
                Integer.class, u1.getUserId());
        Assertions.assertEquals(1, userDelCount);
        Assertions.assertEquals(1, userRolePreserved);

        SysUser u2 = userService.createUser(username, "测试用户2", "123456", roleKey, "重建");
        Assertions.assertNotEquals(u1.getUserId(), u2.getUserId());
        Assertions.assertNotNull(userService.loadLoginUserByUsername(username));
        userService.deleteUser(u2.getUserId());

        // 3. 创建菜单 -> 绑定角色 -> 逻辑删除菜单 -> 角色权限中不可见但库内保留
        SysMenu m = new SysMenu();
        m.setMenuName("逻辑删除测试菜单");
        m.setParentId(2000L);
        m.setMenuType("F");
        m.setPerms("test:ld:btn");
        menuService.saveMenu(m);
        menuService.saveRoleWithMenus(role2, Arrays.asList(2000L, m.getMenuId()));

        menuService.deleteMenu(m.getMenuId());
        Assertions.assertTrue(menuService.listAllMenus().stream().noneMatch(item -> m.getMenuId().equals(item.getMenuId())));
        Assertions.assertFalse(menuService.getMenuIdsByRoleId(role2.getRoleId()).contains(m.getMenuId()));
        Integer menuDelCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_menu WHERE menu_id = ? AND del_flag = '2'",
                Integer.class, m.getMenuId());
        Assertions.assertEquals(1, menuDelCount);

        menuService.deleteRole(role2.getRoleId());
    }

    @Test
    public void testCalendarResetAndReaggregationMultipleTimesWithoutConflict() {
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-REAGG-" + System.currentTimeMillis());
        proj.setProjectName("多次重置与重汇聚测试");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        // 多次设置并重置项目日历覆盖
        for (int i = 0; i < 3; i++) {
            calendarService.updateDayType(pid, LocalDate.of(2026, 7, 13), "VACATION", "暑假" + i);
            calendarService.initYearCalendar(pid, 2026);
        }
        Integer calDeletedCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_load_calendar WHERE project_id = ? AND del_flag = '2'",
                Integer.class, pid);
        Assertions.assertEquals(3, calDeletedCount);

        // 多次汇聚与典型日修复
        StringBuilder csv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            csv.append(String.format("2026-07-20,表计采样,%02d:00,100.0,10.0\n", h));
            csv.append(String.format("2026-07-21,表计采样,%02d:00,5000.0,50.0\n", h));
        }
        rawImportService.importCsvText(pid, csv.toString(), "reagg.csv", "M_REAGG", "重汇聚");
        aggregationService.aggregateProjectSameTimePoints(pid);
        dataQualityService.scanProjectQuality(pid, false);
        dataQualityService.handleDate(pid, LocalDate.of(2026, 7, 21), "FIX_BY_TYPICAL", "admin");
        aggregationService.aggregateProjectSameTimePoints(pid);

        Integer aggActive = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM load_aggregated_data WHERE project_id = ? AND del_flag = '0'",
                Integer.class, pid);
        Integer aggDeleted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM load_aggregated_data WHERE project_id = ? AND del_flag = '2'",
                Integer.class, pid);
        Assertions.assertEquals(48, aggActive);
        Assertions.assertTrue(aggDeleted >= 48);

        projectService.deleteProject(pid);
    }

    @Test
    public void testHttpDeleteEndpointsPerformLogicalDelete() throws Exception {
        LoginUser adminLogin = userService.loadLoginUserByUsername("admin");
        Assertions.assertNotNull(adminLogin);
        String adminToken = jwtTokenService.createToken(adminLogin);

        // 1. 项目、批次、手动日 HTTP DELETE 接口验证
        LoadProject p = new LoadProject();
        p.setProjectCode("PROJ-HTTP-LD-" + System.currentTimeMillis());
        p.setProjectName("HTTP逻辑删除测试项目");
        p.setDefaultYear(2026);
        Long pid = projectService.createProject(p).getProjectId();

        StringBuilder csv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            csv.append(String.format("2026-07-22,表计采样,%02d:00,120.0,12.0\n", h));
        }
        rawImportService.importCsvText(pid, csv.toString(), "http_ld.csv", "M_HTTP", "HTTP测试");
        Long batchId = rawImportService.listBatches(pid).get(0).getBatchId();

        ManualDayDataDto md = new ManualDayDataDto();
        md.setProjectId(pid);
        md.setDate(LocalDate.of(2026, 8, 16));
        md.setHourlyValues(Collections.nCopies(24, 150.0));
        Long manualId = manualDayDataService.saveManualDay(md).getId();

        mockMvc.perform(delete("/api/loadsim/manualDay/" + manualId)
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/loadsim/raw/batch/" + batchId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/loadsim/project/" + pid)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        Assertions.assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM manual_day_data WHERE id = ? AND del_flag = '2'", Integer.class, manualId));
        Assertions.assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM load_import_batch WHERE batch_id = ? AND del_flag = '2'", Integer.class, batchId));
        Assertions.assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM load_project WHERE project_id = ? AND del_flag = '2'", Integer.class, pid));

        // 2. 用户、角色、菜单 HTTP DELETE 接口验证（含已删除用户 Token 立即失效）
        String suffix = String.valueOf(System.currentTimeMillis());
        SysRole role = new SysRole();
        role.setRoleKey("http_role_" + suffix);
        role.setRoleName("HTTP测试角色");
        menuService.saveRoleWithMenus(role, Arrays.asList(2000L, 2001L));

        SysUser tmpUser = userService.createUser("http_user_" + suffix, "HTTP临时用户", "123456", role.getRoleKey(), "测试");
        LoginUser tmpLogin = userService.loadLoginUserByUsername(tmpUser.getUsername());
        String tmpToken = jwtTokenService.createToken(tmpLogin);

        mockMvc.perform(get("/api/loadsim/project/list")
                        .header("Authorization", "Bearer " + tmpToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/system/user/" + tmpUser.getUserId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 被逻辑删除用户的 JWT 必须立即失效
        mockMvc.perform(get("/api/loadsim/project/list")
                        .header("Authorization", "Bearer " + tmpToken))
                .andExpect(status().isUnauthorized());

        SysMenu menu = new SysMenu();
        menu.setMenuName("HTTP逻辑删除测试按钮");
        menu.setParentId(2000L);
        menu.setMenuType("F");
        menu.setPerms("test:http:ld");
        menuService.saveMenu(menu);

        mockMvc.perform(delete("/api/system/menu/" + menu.getMenuId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/system/role/" + role.getRoleId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        Assertions.assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_user WHERE user_id = ? AND del_flag = '2'", Integer.class, tmpUser.getUserId()));
        Assertions.assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_menu WHERE menu_id = ? AND del_flag = '2'", Integer.class, menu.getMenuId()));
        Assertions.assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_role WHERE role_id = ? AND del_flag = '2'", Integer.class, role.getRoleId()));
    }

    private void assertPhysicalRowCounts(Long projectId, String table, String fkCol, int minDeletedCount) {
        Integer active = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + fkCol + " = ? AND del_flag = '0'",
                Integer.class, projectId);
        Integer deleted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + fkCol + " = ? AND del_flag = '2'",
                Integer.class, projectId);
        Assertions.assertEquals(0, active, table + " 不应仍有未删除数据");
        Assertions.assertTrue(deleted != null && deleted >= minDeletedCount,
                table + " 应保留至少 " + minDeletedCount + " 条逻辑删除记录，实际=" + deleted);
    }
}
