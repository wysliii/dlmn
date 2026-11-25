package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.service.SysSecurityPolicyService;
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
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 登录失败锁定策略（定时/永久）、密码复杂度与强制改密、精细化用户管理全链路集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class UserManagementAndSecurityPolicyTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysUserService userService;

    @Autowired
    private SysSecurityPolicyService securityPolicyService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Map<String, Object> defaultPolicyPayload() {
        Map<String, Object> def = new LinkedHashMap<>();
        def.put("loginLockEnabled", true);
        def.put("maxLoginAttempts", 5);
        def.put("lockMode", "TIMED");
        def.put("lockDurationMinutes", 10);
        def.put("ipLockEnabled", true);
        def.put("ipMaxAttempts", 30);
        def.put("ipLockMinutes", 5);
        def.put("pwdMinLength", 6);
        def.put("pwdRequireUppercase", false);
        def.put("pwdRequireLowercase", false);
        def.put("pwdRequireDigit", false);
        def.put("pwdRequireSpecial", false);
        def.put("forcePwdChangeOnReset", false);
        def.put("remark", "");
        return def;
    }

    @Test
    public void testDynamicTimedAndPermanentLockoutWithDbPersistence() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        String suffix = String.valueOf(System.nanoTime());

        try {
            // 1. 配置为定时锁定模式：连续失败 3 次锁定 15 分钟
            Map<String, Object> timedCfg = defaultPolicyPayload();
            timedCfg.put("maxLoginAttempts", 3);
            timedCfg.put("lockMode", "TIMED");
            timedCfg.put("lockDurationMinutes", 15);
            mockMvc.perform(put("/api/system/security-policy")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(timedCfg)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.maxLoginAttempts").value(3))
                    .andExpect(jsonPath("$.data.lockMode").value("TIMED"));

            String timedUser = "timed_u_" + suffix;
            SysUser createdTimed = userService.createUser(timedUser, "定时锁测试", "Pass1234", "operator", "定时测试");

            // 前 2 次失败：提示剩余次数
            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"bad1\"}", timedUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("还可尝试 2 次")));

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"bad2\"}", timedUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("还可尝试 1 次")));

            // 第 3 次失败触发定时锁定并持久化到数据库
            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"bad3\"}", timedUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已锁定 15 分钟")));

            Integer dbFlag = jdbcTemplate.queryForObject(
                    "SELECT locked_flag FROM sys_user WHERE user_id = ?", Integer.class, createdTimed.getUserId());
            Assertions.assertEquals(1, dbFlag);

            // 锁定期间即使输入正确密码也必须拒绝登录
            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"Pass1234\"}", timedUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("暂时锁定")));

            // 管理员按用户 ID 解锁后可正常登录，且清零失败次数并记录最后登录 IP/时间
            mockMvc.perform(post("/api/system/user/" + createdTimed.getUserId() + "/unlock")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(post("/api/auth/login")
                            .header("X-Forwarded-For", "192.168.55.66")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"Pass1234\"}", timedUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.user.loginFailCount").value(0))
                    .andExpect(jsonPath("$.data.user.lastLoginIp").value("192.168.55.66"));

            // 2. 切换为永久锁定模式：连续失败 2 次永久锁定（需管理员手动解锁）
            Map<String, Object> permCfg = defaultPolicyPayload();
            permCfg.put("maxLoginAttempts", 2);
            permCfg.put("lockMode", "PERMANENT");
            mockMvc.perform(put("/api/system/security-policy")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(permCfg)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.lockMode").value("PERMANENT"));

            String permUser = "perm_u_" + suffix;
            SysUser createdPerm = userService.createUser(permUser, "永久锁测试", "Pass1234", "operator", "永久测试");

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"wrong1\"}", permUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500));

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"wrong2\"}", permUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("永久锁定")));

            Integer permFlag = jdbcTemplate.queryForObject(
                    "SELECT locked_flag FROM sys_user WHERE user_id = ?", Integer.class, createdPerm.getUserId());
            Assertions.assertEquals(2, permFlag);

            // 登录日志接口 lockedUsers 应返回 -1 表示永久锁定
            MvcResult logRes = mockMvc.perform(get("/api/system/loginlog/list")
                            .header("Authorization", "Bearer " + adminToken)
                            .param("userName", permUser))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andReturn();
            JsonNode logData = objectMapper.readTree(logRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .path("data");
            Assertions.assertEquals(-1L, logData.path("stats").path("lockedUsers").path(permUser).asLong());
            Assertions.assertEquals("PERMANENT", logData.path("stats").path("securityPolicy").path("lockMode").asText());

            // 永久锁期间正确密码亦无法登录，直到管理员解锁
            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"Pass1234\"}", permUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("管理员手动解锁")));

            mockMvc.perform(post("/api/system/user/" + createdPerm.getUserId() + "/unlock")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"Pass1234\"}", permUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        } finally {
            securityPolicyService.savePolicy(defaultPolicyPayload(), "test-cleanup");
        }
    }

    @Test
    public void testPasswordPolicyMustChangePwdAndFineGrainedUserLifecycle() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        String suffix = String.valueOf(System.nanoTime());

        try {
            // 1. 配置强密码策略：最小 8 位 + 必须含大写 + 数字 + 创建/重置默认强制改密
            Map<String, Object> pwdCfg = defaultPolicyPayload();
            pwdCfg.put("pwdMinLength", 8);
            pwdCfg.put("pwdRequireUppercase", true);
            pwdCfg.put("pwdRequireDigit", true);
            pwdCfg.put("forcePwdChangeOnReset", true);
            mockMvc.perform(put("/api/system/security-policy")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(pwdCfg)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            // 弱密码创建用户应被拒绝
            Map<String, Object> weakCreate = new LinkedHashMap<>();
            weakCreate.put("username", "weak_u_" + suffix);
            weakCreate.put("nickName", "弱密码测试");
            weakCreate.put("password", "abc123");
            weakCreate.put("roleKey", "operator");
            mockMvc.perform(post("/api/system/user/create")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(weakCreate)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500));

            // 强密码 + 完整档案字段创建成功，且 mustChangePwd=true
            String strongUname = "arch_u_" + suffix;
            Map<String, Object> strongCreate = new LinkedHashMap<>();
            strongCreate.put("username", strongUname);
            strongCreate.put("nickName", "精细档案专员");
            strongCreate.put("password", "InitPass99");
            strongCreate.put("roleKey", "operator");
            strongCreate.put("department", "乌拉特后旗能源调度中心");
            strongCreate.put("postName", "值班长");
            strongCreate.put("phone", "13800138000");
            strongCreate.put("email", "ops_" + suffix + "@mengke.cn");
            strongCreate.put("remark", "档案完整测试");

            MvcResult createRes = mockMvc.perform(post("/api/system/user/create")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(strongCreate)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.department").value("乌拉特后旗能源调度中心"))
                    .andExpect(jsonPath("$.data.mustChangePwd").value(1))
                    .andReturn();
            long uid = objectMapper.readTree(createRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .path("data").path("userId").asLong();

            // 登录后应返回 mustChangePwd = true
            MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"InitPass99\"}", strongUname)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.mustChangePwd").value(true))
                    .andReturn();
            String userToken = objectMapper.readTree(loginRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .path("data").path("token").asText();

            // 自己改密时弱密码同样拦截，强密码通过并清除 mustChangePwd + 吊销旧 Token
            mockMvc.perform(put("/api/auth/updatePwd")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"oldPassword\":\"InitPass99\",\"newPassword\":\"weakpwd1\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500));

            mockMvc.perform(put("/api/auth/updatePwd")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"oldPassword\":\"InitPass99\",\"newPassword\":\"StrongNew88\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(get("/api/auth/getInfo").header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isUnauthorized());

            // 使用新密码重新登录，mustChangePwd 变为 false，并可编辑个人资料
            MvcResult reloginRes = mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"StrongNew88\"}", strongUname)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.mustChangePwd").value(false))
                    .andReturn();
            String freshToken = objectMapper.readTree(reloginRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .path("data").path("token").asText();

            mockMvc.perform(put("/api/auth/profile")
                            .header("Authorization", "Bearer " + freshToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"nickName\":\"精细档案专员-已更新\",\"postName\":\"高级工程师\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.postName").value("高级工程师"));

            // 分页多维查询 + 详情抽屉接口验证
            mockMvc.perform(get("/api/system/user/page")
                            .header("Authorization", "Bearer " + adminToken)
                            .param("keyword", strongUname)
                            .param("department", "乌拉特后旗能源调度中心")
                            .param("pageNum", "1")
                            .param("pageSize", "10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.total").value(1))
                    .andExpect(jsonPath("$.data.rows[0].postName").value("高级工程师"));

            mockMvc.perform(get("/api/system/user/" + uid)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.user.username").value(strongUname))
                    .andExpect(jsonPath("$.data.recentLoginLogs.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)));

            // 强制下线应立即使 freshToken 失效
            mockMvc.perform(post("/api/system/user/" + uid + "/force-logout")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(get("/api/auth/getInfo").header("Authorization", "Bearer " + freshToken))
                    .andExpect(status().isUnauthorized());

            // 手动永久锁定并验证拒绝登录 -> 管理员解锁并设置过期时间拦截过期账号
            mockMvc.perform(post("/api/system/user/" + uid + "/lock")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"lockMode\":\"PERMANENT\",\"reason\":\"安全复核\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"StrongNew88\"}", strongUname)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("安全复核")));

            // 批量解锁 & 批量停用 & 过期校验
            Map<String, Object> batchUnlock = new LinkedHashMap<>();
            batchUnlock.put("userIds", Collections.singletonList(uid));
            batchUnlock.put("action", "UNLOCK");
            mockMvc.perform(post("/api/system/user/batch")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(batchUnlock)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.successCount").value(1));

            Map<String, Object> expireUpdate = new LinkedHashMap<>();
            expireUpdate.put("userId", uid);
            expireUpdate.put("accountExpireTime", "2020-01-01 00:00:00");
            mockMvc.perform(put("/api/system/user/update")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(expireUpdate)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"username\":\"%s\",\"password\":\"StrongNew88\"}", strongUname)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已过有效期")));

            // 无 user:remove 权限角色调用批量删除必须返回 403
            String operatorToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("operator"));
            mockMvc.perform(post("/api/system/user/batch")
                            .header("Authorization", "Bearer " + operatorToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Collections.singletonMap("userIds", Collections.singletonList(uid)))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            Map<String, Object> batchDelForbidden = new LinkedHashMap<>();
            batchDelForbidden.put("userIds", Collections.singletonList(uid));
            batchDelForbidden.put("action", "DELETE");
            mockMvc.perform(post("/api/system/user/batch")
                            .header("Authorization", "Bearer " + operatorToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(batchDelForbidden)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            // 清理测试用户
            mockMvc.perform(delete("/api/system/user/" + uid)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        } finally {
            securityPolicyService.savePolicy(defaultPolicyPayload(), "test-cleanup");
        }
    }
}
