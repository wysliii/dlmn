package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.ManualDayDataDto;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.loadsim.service.ManualDayDataService;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RBAC 权限控制与禁删防护全链路集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class RbacPermissionIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysUserService userService;

    @Autowired
    private SysMenuService menuService;

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadRawImportService rawImportService;

    @Autowired
    private ManualDayDataService manualDayDataService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    public void testNoDeleteRoleCannotDeleteAnyResourceDespiteImportExecOrEditPerms() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());

        // 1. 创建一个拥有全部“查看、导入、修改、模拟、编辑”权限，但没有任何“删除(:remove)”权限的角色
        SysRole noDeleteRole = new SysRole();
        noDeleteRole.setRoleKey("nodelete_" + suffix);
        noDeleteRole.setRoleName("禁删业务员");
        noDeleteRole.setStatus("0");
        menuService.saveRoleWithMenus(noDeleteRole, Arrays.asList(
                2000L, 2001L, 20011L, 20012L,
                2002L, 20021L,
                2003L, 20031L,
                2004L, 20041L, 20042L,
                2005L, 20051L,
                2006L, 20061L,
                4000L, 2007L, 20071L, 20072L, 2008L, 20081L,
                3000L, 3001L,
                100L, 101L, 1011L, 1012L, 102L, 1021L, 103L, 1031L, 104L, 105L
        ));

        SysUser noDeleteUser = userService.createUser(
                "nodelete_u_" + suffix, "禁删测试账号", "123456", noDeleteRole.getRoleKey(), "测试");
        String noDeleteToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(noDeleteUser.getUsername()));

        // 准备测试数据：项目、原始批次、手动日数据、待删角色、待删菜单、待删用户、已保存组态图
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-NODEL-" + suffix);
        proj.setProjectName("禁删测试项目");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        String csv = "数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n2026-07-21,表计采样,00:00,100.0,10.0\n";
        rawImportService.importCsvText(pid, csv, "nodel.csv", "M_ND", "禁删测试");
        Long batchId = rawImportService.listBatches(pid).get(0).getBatchId();

        ManualDayDataDto md = new ManualDayDataDto();
        md.setProjectId(pid);
        md.setDate(LocalDate.of(2026, 8, 15));
        md.setHourlyValues(Collections.nCopies(24, 150.0));
        Long manualId = manualDayDataService.saveManualDay(md).getId();

        SysRole victimRole = new SysRole();
        victimRole.setRoleKey("victim_role_" + suffix);
        victimRole.setRoleName("待删角色");
        menuService.saveRoleWithMenus(victimRole, Collections.singletonList(2000L));

        SysMenu victimMenu = new SysMenu();
        victimMenu.setMenuName("待删菜单_" + suffix);
        victimMenu.setParentId(2000L);
        victimMenu.setMenuType("F");
        victimMenu.setPerms("test:victim:btn");
        menuService.saveMenu(victimMenu);

        SysUser victimUser = userService.createUser(
                "victim_u_" + suffix, "待删用户", "123456", victimRole.getRoleKey(), "待删");

        // 先保存一个含自定义组态图 custom_1 的组态方案
        Map<String, Object> customDiag = new LinkedHashMap<>();
        customDiag.put("id", "custom_1");
        customDiag.put("name", "重要自定义组态图");
        Map<String, Object> scadaCfg1 = new LinkedHashMap<>();
        scadaCfg1.put("templateId", "custom_1");
        scadaCfg1.put("customDiagrams", Collections.singletonList(customDiag));
        scadaCfg1.put("byTemplate", Collections.singletonMap("custom_1", Collections.singletonMap("nodes", Collections.emptyList())));
        Map<String, Object> scadaSave1 = new LinkedHashMap<>();
        scadaSave1.put("projectId", pid);
        scadaSave1.put("config", scadaCfg1);

        mockMvc.perform(post("/api/loadsim/scada/save")
                        .header("Authorization", "Bearer " + noDeleteToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(scadaSave1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 2. 校验：禁删账号尝试删除项目、批次、手动日、用户、角色、菜单、日志均必须返回 403！
        mockMvc.perform(delete("/api/loadsim/project/" + pid)
                        .header("Authorization", "Bearer " + noDeleteToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/loadsim/raw/batch/" + batchId)
                        .header("Authorization", "Bearer " + noDeleteToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/loadsim/manualDay/" + manualId)
                        .header("Authorization", "Bearer " + noDeleteToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/system/user/" + victimUser.getUserId())
                        .header("Authorization", "Bearer " + noDeleteToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/system/role/" + victimRole.getRoleId())
                        .header("Authorization", "Bearer " + noDeleteToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/system/menu/" + victimMenu.getMenuId())
                        .header("Authorization", "Bearer " + noDeleteToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/system/loginlog/clean")
                        .header("Authorization", "Bearer " + noDeleteToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/system/operlog/clean")
                        .header("Authorization", "Bearer " + noDeleteToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 3. 校验：无 loadsim:scada:remove 时，通过 /scada/save 移除已有自定义组态图 custom_1 必须被 403 拦截
        Map<String, Object> scadaCfgDel = new LinkedHashMap<>();
        scadaCfgDel.put("templateId", "integrated_microgrid");
        scadaCfgDel.put("customDiagrams", Collections.emptyList());
        scadaCfgDel.put("byTemplate", Collections.emptyMap());
        Map<String, Object> scadaSaveDel = new LinkedHashMap<>();
        scadaSaveDel.put("projectId", pid);
        scadaSaveDel.put("config", scadaCfgDel);

        mockMvc.perform(post("/api/loadsim/scada/save")
                        .header("Authorization", "Bearer " + noDeleteToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(scadaSaveDel)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 确认所有对象仍完好无损
        Assertions.assertNotNull(projectService.getProject(pid));
        Assertions.assertEquals(1, rawImportService.listBatches(pid).size());
        Assertions.assertEquals(1, manualDayDataService.listManualDays(pid).size());

        // 4. 校验只读访客 (仅 :view) 不能保存覆盖光储、屋面评估与组态方案
        String viewerToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("viewer"));
        mockMvc.perform(post("/api/loadsim/scada/save")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(scadaSave1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/pv-storage/save")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"projectId\":%d,\"config\":{}}", pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/pv/rooftop-capacity/save")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"projectId\":%d,\"config\":{}}", pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 5. 校验停用角色、停用菜单、清空菜单后旧缓存字段均不再授权限
        noDeleteRole.setStatus("1");
        menuService.saveRoleWithMenus(noDeleteRole, null);
        LoginUser disabledRoleUser = userService.loadLoginUserByUsername(noDeleteUser.getUsername());
        Assertions.assertTrue(disabledRoleUser.getPermissions().isEmpty());
        Assertions.assertFalse(disabledRoleUser.isRoleEnabled());

        mockMvc.perform(post("/api/loadsim/scada/save")
                        .header("Authorization", "Bearer " + noDeleteToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(scadaSave1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 恢复角色正常但清空菜单关联（同时人工在库里写回脏缓存 permissions 字段），必须返回空权限
        noDeleteRole.setStatus("0");
        menuService.saveRoleWithMenus(noDeleteRole, Collections.emptyList());
        jdbcTemplate.update("UPDATE sys_role SET permissions = 'loadsim:project:remove,loadsim:raw:remove' WHERE role_id = ?",
                noDeleteRole.getRoleId());
        LoginUser emptyMenuUser = userService.loadLoginUserByUsername(noDeleteUser.getUsername());
        Assertions.assertTrue(emptyMenuUser.getPermissions().isEmpty(), "空菜单角色绝不能回退读取 sys_role.permissions 残留缓存！");

        mockMvc.perform(delete("/api/loadsim/project/" + pid)
                        .header("Authorization", "Bearer " + noDeleteToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 6. 校验停用某按钮菜单后，即使角色勾选了该菜单也不再放行
        SysMenu removeBtn = menuService.listAllMenus().stream()
                .filter(m -> Long.valueOf(20013L).equals(m.getMenuId())).findFirst().orElse(null);
        Assertions.assertNotNull(removeBtn);
        try {
            menuService.saveRoleWithMenus(noDeleteRole, Arrays.asList(2000L, 2001L, 20013L));
            Assertions.assertTrue(userService.loadLoginUserByUsername(noDeleteUser.getUsername())
                    .getPermissions().contains("loadsim:project:remove"));

            removeBtn.setStatus("1");
            menuService.saveMenu(removeBtn);
            Assertions.assertFalse(userService.loadLoginUserByUsername(noDeleteUser.getUsername())
                    .getPermissions().contains("loadsim:project:remove"));

            mockMvc.perform(delete("/api/loadsim/project/" + pid)
                            .header("Authorization", "Bearer " + noDeleteToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));
        } finally {
            removeBtn.setStatus("0");
            menuService.saveMenu(removeBtn);
        }

        // 7. 使用具备删除权限的 admin 完成清理验证
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        mockMvc.perform(delete("/api/loadsim/manualDay/" + manualId)
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/loadsim/raw/batch/" + batchId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/system/user/" + victimUser.getUserId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/system/menu/" + victimMenu.getMenuId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/system/role/" + victimRole.getRoleId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/loadsim/project/" + pid)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        userService.deleteUser(noDeleteUser.getUserId());
        menuService.deleteRole(noDeleteRole.getRoleId());
    }

    @Test
    public void testGranularButtonPermissionsEnforcedAcrossExportShareAiPvAndPolicy() throws Exception {
        String suffix = String.valueOf(System.nanoTime());

        // 1. 校验新增细粒度按钮菜单种子已完整落库
        Map<Long, String> allMenuPerms = new HashMap<>();
        for (SysMenu m : menuService.listAllMenus()) {
            allMenuPerms.put(m.getMenuId(), m.getPerms());
        }
        Assertions.assertEquals("system:user:policy", allMenuPerms.get(1014L));
        Assertions.assertEquals("loadsim:survey:share", allMenuPerms.get(10014L));
        Assertions.assertEquals("loadsim:survey:ai", allMenuPerms.get(10015L));
        Assertions.assertEquals("loadsim:rooftop:export", allMenuPerms.get(20082L));
        Assertions.assertEquals("loadsim:pvestimate:edit", allMenuPerms.get(40031L));
        Assertions.assertEquals("loadsim:pvestimate:export", allMenuPerms.get(40032L));
        Assertions.assertEquals("loadsim:scada:export", allMenuPerms.get(3003L));

        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-BTN-" + suffix);
        proj.setProjectName("按钮级细粒度权限校验项目");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        // 2. 构建仅勾选“收资查看+编辑”、“光伏查看+光储执行(未勾光伏保存)”、“用户查看+修改(未勾安全策略)”的受限角色
        SysRole restrictedRole = new SysRole();
        restrictedRole.setRoleKey("btn_guard_" + suffix);
        restrictedRole.setRoleName("细粒度按钮受限角色");
        restrictedRole.setStatus("0");
        restrictedRole.setDataScope("1");
        menuService.saveRoleWithMenus(restrictedRole, Arrays.asList(
                1000L, 1001L, 10011L,
                4000L, 4003L,
                8000L, 2007L, 20071L,
                100L, 101L, 1012L
        ));

        SysUser restrictedUser = userService.createUser(
                "btn_u_" + suffix, "按钮权限测试员", "Pass@1234", restrictedRole.getRoleKey(), "按钮隔离校验");
        String token = jwtTokenService.createToken(userService.loadLoginUserByUsername(restrictedUser.getUsername()));

        try {
            // (a) 允许正常查看收资详情与 0-Token 规则体检，但严禁导出 Excel/CSV/Rollup、严禁导入、严禁外链分享、严禁 AI 抽取/深度复核
            mockMvc.perform(get("/api/loadsim/survey/detail")
                            .param("projectId", String.valueOf(pid))
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(post("/api/loadsim/survey/ai/validate")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"projectId\":" + pid + ",\"includeAiReview\":false}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(get("/api/loadsim/survey/export/excel")
                            .param("projectId", String.valueOf(pid))
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(get("/api/loadsim/survey/export/csv")
                            .param("projectId", String.valueOf(pid))
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(get("/api/loadsim/survey/export/rollup")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(multipart("/api/loadsim/survey/import")
                            .file("file", "a,b\n1,2\n".getBytes())
                            .param("projectId", String.valueOf(pid))
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(get("/api/loadsim/survey/share")
                            .param("projectId", String.valueOf(pid))
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(post("/api/loadsim/survey/share/save")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"projectId\":" + pid + ",\"enabled\":1}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(multipart("/api/loadsim/survey/ai/extract")
                            .param("projectId", String.valueOf(pid))
                            .param("rawText", "测试文本")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(post("/api/loadsim/survey/ai/validate")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"projectId\":" + pid + ",\"includeAiReview\":true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            // (b) 未勾选 40031 (loadsim:pvestimate:edit) 时，即使有光储执行权限也不得保存光伏测算或强制 bypassCache
            mockMvc.perform(post("/api/pv/estimate/save")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"projectId\":" + pid + ",\"config\":{}}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(post("/api/pv/estimate/sync-baseline")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"projectId\":" + pid + ",\"config\":{}}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(post("/api/pv/estimate")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"projectId\":" + pid + ",\"lat\":40.84,\"lon\":111.75,\"capacityKw\":100.0,\"tilt\":30.0,\"bypassCache\":true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            // (c) 未勾选 1014 (system:user:policy) 时，即使有用户修改权限也不得篡改全局安全策略
            mockMvc.perform(put("/api/system/security-policy")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"loginLockEnabled\":false}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));
        } finally {
            userService.deleteUser(restrictedUser.getUserId());
            menuService.deleteRole(restrictedRole.getRoleId());
            projectService.deleteProject(pid);
        }
    }
}
