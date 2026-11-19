package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.service.SysAuditLogService;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysUserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 登录日志与操作日志审计管理全链路集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class AuditLogIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysUserService userService;

    @Autowired
    private SysMenuService menuService;

    @Autowired
    private SysAuditLogService auditLogService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    public void testLoginLogoutFailureLockUnlockAndAuditQueryExport() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());
        String uname = "audit_login_" + suffix;
        userService.createUser(uname, "登录审计测试员", "Pass@123456", "operator", "测试登录审计");

        String customUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36";

        // 1. 登录成功（带代理 IP 头与 User-Agent），应写入 sys_logininfor
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .header("X-Forwarded-For", "192.168.10.88")
                        .header("User-Agent", customUa)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"username\":\"%s\",\"password\":\"Pass@123456\"}", uname)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();

        String userToken = objectMapper.readTree(loginRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
        Assertions.assertFalse(userToken.isEmpty());

        // 2. 安全退出，应记录 LOGOUT
        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer " + userToken)
                        .header("X-Real-IP", "192.168.10.88")
                        .header("User-Agent", customUa))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 3. 连续输错密码触发锁定，每次失败均应记录到登录日志
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .header("X-Forwarded-For", "10.20.30.40")
                            .header("User-Agent", customUa)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"wrong_pwd\"}", uname)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500));
        }

        LoginUser adminLogin = userService.loadLoginUserByUsername("admin");
        String adminToken = jwtTokenService.createToken(adminLogin);

        // 4. 管理员查询该账号的登录日志，验证失败记录、IP、浏览器/OS解析以及锁定账号列表
        String today = LocalDate.now().toString();
        MvcResult queryRes = mockMvc.perform(get("/api/system/loginlog/list")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("userName", uname)
                        .param("beginTime", today)
                        .param("endTime", today)
                        .param("pageNum", "1")
                        .param("pageSize", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();

        JsonNode dataNode = objectMapper.readTree(queryRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        Assertions.assertEquals(7, dataNode.path("total").asInt()); // 1成功 + 1退出 + 5失败
        Assertions.assertTrue(dataNode.path("stats").path("lockedUsers").has(uname));

        JsonNode rows = dataNode.path("rows");
        boolean foundLoginSuccess = false;
        boolean foundLogout = false;
        boolean foundFailure = false;
        for (JsonNode r : rows) {
            if ("LOGIN".equals(r.path("loginType").asText()) && "0".equals(r.path("status").asText())) {
                foundLoginSuccess = true;
                Assertions.assertEquals("192.168.10.88", r.path("ipaddr").asText());
                Assertions.assertEquals("内网IP", r.path("loginLocation").asText());
                Assertions.assertTrue(r.path("browser").asText().contains("Chrome"));
                Assertions.assertEquals("Windows 10/11", r.path("os").asText());
            } else if ("LOGOUT".equals(r.path("loginType").asText())) {
                foundLogout = true;
            } else if ("1".equals(r.path("status").asText())) {
                foundFailure = true;
            }
        }
        Assertions.assertTrue(foundLoginSuccess && foundLogout && foundFailure);

        // 5. 管理员手动解锁账号，解锁后可重新登录
        mockMvc.perform(post("/api/system/loginlog/unlock")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"userName\":\"%s\"}", uname)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"username\":\"%s\",\"password\":\"Pass@123456\"}", uname)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 6. 导出登录日志 Excel
        MvcResult exportRes = mockMvc.perform(get("/api/system/loginlog/export")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("userName", uname))
                .andExpect(status().isOk())
                .andReturn();
        Assertions.assertTrue(exportRes.getResponse().getContentAsByteArray().length > 1000);
    }

    @Test
    public void testOperLogCapturePasswordMaskingProjectContextAndForbiddenAudit() throws Exception {
        LoginUser adminLogin = userService.loadLoginUserByUsername("admin");
        String adminToken = jwtTokenService.createToken(adminLogin);

        // 1. 新增用户：验证敏感参数 password 必须脱敏为 ******
        String suffix = String.valueOf(System.currentTimeMillis());
        String newUname = "mask_user_" + suffix;
        String secretPwd = "SuperSecretPwd999";
        mockMvc.perform(post("/api/system/user/create")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"username\":\"%s\",\"nickName\":\"脱敏测试\",\"password\":\"%s\",\"roleKey\":\"viewer\"}",
                                newUname, secretPwd)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        MvcResult userOpRes = mockMvc.perform(get("/api/system/operlog/list")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("title", "用户管理")
                        .param("keyword", newUname))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode userOpRows = objectMapper.readTree(userOpRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("rows");
        Assertions.assertTrue(userOpRows.size() >= 1);
        String operParam = userOpRows.get(0).path("operParam").asText();
        Assertions.assertFalse(operParam.contains(secretPwd), "操作日志绝不能明文保存密码！");
        Assertions.assertTrue(operParam.contains("******"));

        // 查询单条操作日志详情接口
        long firstOperId = userOpRows.get(0).path("operId").asLong();
        mockMvc.perform(get("/api/system/operlog/" + firstOperId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.operId").value(firstOperId));

        // 2. 创建项目：验证自动提取新建项目的 projectId 并关联 projectName
        String projCode = "PROJ-AUDIT-" + suffix;
        MvcResult projRes = mockMvc.perform(post("/api/loadsim/project/create")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"projectCode\":\"%s\",\"projectName\":\"审计联动测试项目\"}", projCode)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long pid = objectMapper.readTree(projRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("projectId").asLong();

        // 3. 在该项目下上传文件：验证 MultipartFile 元数据正常记录且不抛异常
        String csv = "数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n" +
                "2026-07-21,表计采样,00:00,100.0,10.0\n";
        MockMultipartFile file = new MockMultipartFile(
                "files", "audit_meter.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/loadsim/raw/import")
                        .file(file)
                        .param("projectId", String.valueOf(pid))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 4. 触发业务异常（创建空名称项目）：验证异常状态 status=1 和 errorMsg 被记录
        mockMvc.perform(post("/api/loadsim/project/create")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectName\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        // 5. 越权访问拦截（viewer 尝试创建项目）：应返回 403 且写入“权限拦截”审计记录
        LoginUser viewerLogin = userService.loadLoginUserByUsername("viewer");
        String viewerToken = jwtTokenService.createToken(viewerLogin);
        mockMvc.perform(post("/api/loadsim/project/create")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectName\":\"越权项目\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 6. 按项目筛选操作日志，应包含该项目下的创建和导入记录
        MvcResult projLogsRes = mockMvc.perform(get("/api/system/operlog/list")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode projLogs = objectMapper.readTree(projLogsRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("rows");
        Assertions.assertTrue(projLogs.size() >= 2);
        Assertions.assertEquals("审计联动测试项目", projLogs.get(0).path("projectName").asText());

        // 7. 验证存在异常日志及权限拦截日志
        MvcResult failLogsRes = mockMvc.perform(get("/api/system/operlog/list")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("status", "1"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode failLogs = objectMapper.readTree(failLogsRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("rows");
        boolean hasForbiddenLog = false;
        boolean hasEmptyNameFail = false;
        for (JsonNode n : failLogs) {
            if ("权限拦截".equals(n.path("title").asText()) && "viewer".equals(n.path("operName").asText())) {
                hasForbiddenLog = true;
            }
            if ("负荷项目管理".equals(n.path("title").asText()) && n.path("errorMsg").asText().contains("项目名称不能为空")) {
                hasEmptyNameFail = true;
            }
        }
        Assertions.assertTrue(hasForbiddenLog);
        Assertions.assertTrue(hasEmptyNameFail);

        // 8. 导出操作日志 Excel（返回二进制且本身记录 EXPORT 审计）
        MvcResult exportOpRes = mockMvc.perform(get("/api/system/operlog/export")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andReturn();
        Assertions.assertTrue(exportOpRes.getResponse().getContentAsByteArray().length > 1000);
    }

    @Test
    public void testAuditLogRbacAndLogicalDeleteRetention() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());

        // 1. 创建独立“审计员”角色（仅授予登录日志/操作日志查看与导出，不含删除权限）
        SysRole auditorRole = new SysRole();
        auditorRole.setRoleKey("auditor_" + suffix);
        auditorRole.setRoleName("安全审计员");
        menuService.saveRoleWithMenus(auditorRole, Arrays.asList(100L, 104L, 1042L, 105L, 1052L));

        SysUser auditorUser = userService.createUser("auditor_" + suffix, "审计员", "123456", auditorRole.getRoleKey(), "审计");
        String auditorToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(auditorUser.getUsername()));

        // 未认证请求应返回 401
        mockMvc.perform(get("/api/system/loginlog/list")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/system/operlog/list")).andExpect(status().isUnauthorized());

        // 审计员可以查看并导出，但无权删除/清空
        mockMvc.perform(get("/api/system/loginlog/list")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/system/operlog/list")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/system/operlog/clean")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/system/loginlog/clean")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 2. 超级管理员执行单条逻辑删除与清空，物理库必须保留 del_flag='2'，且清空操作日志后仍记录了清空审计行为
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        auditLogService.recordLoginEvent("del_probe_" + suffix, "探针", "viewer", "LOGIN", "0", "测试删除", null);
        MvcResult loginListRes = mockMvc.perform(get("/api/system/loginlog/list")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("userName", "del_probe_" + suffix))
                .andExpect(status().isOk())
                .andReturn();
        long probeLoginId = objectMapper.readTree(loginListRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("rows").get(0).path("infoId").asLong();

        mockMvc.perform(delete("/api/system/loginlog/" + probeLoginId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        Integer physicalDelLogin = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_logininfor WHERE info_id = ? AND del_flag = '2'",
                Integer.class, probeLoginId);
        Assertions.assertEquals(1, physicalDelLogin);

        // 清空操作日志前确认当前存在记录
        Integer activeBeforeClean = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE del_flag = '0'", Integer.class);
        Assertions.assertTrue(activeBeforeClean != null && activeBeforeClean > 0);

        mockMvc.perform(delete("/api/system/operlog/clean")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 原记录已被逻辑归档(del_flag='2')，同时产生了一条新的“清空/重置”操作日志留痕(del_flag='0')
        Integer archivedOps = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE del_flag = '2'", Integer.class);
        Integer activeAfterClean = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE del_flag = '0'", Integer.class);
        Assertions.assertTrue(archivedOps != null && archivedOps >= activeBeforeClean);
        Assertions.assertEquals(1, activeAfterClean);

        // 单条操作日志逻辑删除验证 + 登录日志清空验证
        MvcResult remainingOperRes = mockMvc.perform(get("/api/system/operlog/list")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        long remainingOperId = objectMapper.readTree(remainingOperRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("rows").get(0).path("operId").asLong();
        mockMvc.perform(delete("/api/system/operlog/" + remainingOperId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        Assertions.assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE oper_id = ? AND del_flag = '2'",
                Integer.class, remainingOperId));

        mockMvc.perform(delete("/api/system/loginlog/clean")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        Assertions.assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_logininfor WHERE del_flag = '0'", Integer.class));
    }
}
