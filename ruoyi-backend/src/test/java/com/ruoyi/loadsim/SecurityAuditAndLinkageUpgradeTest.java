package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.service.CategorizedDatasetService;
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
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 权限加固（单子项目级授权/越权提权/会话吊销/分类与全局日历防护）、
 * 审计防篡改（403单条落库/参数脱敏/SHA256验签/子树查询/归档查阅）、
 * 上下级联动（GROUP唯父规则/多级日历继承/分组共享电价/stalePropagation/园区共母线互济）
 * 综合集成回归测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class SecurityAuditAndLinkageUpgradeTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysUserService userService;

    @Autowired
    private SysMenuService menuService;

    @Autowired
    private CategorizedDatasetService datasetService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private List<Long> findMenuIdsByPerms(String... permPrefixes) {
        Set<String> wanted = new HashSet<>(Arrays.asList(permPrefixes));
        List<Long> ids = new ArrayList<>();
        for (SysMenu m : menuService.listAllMenus()) {
            if (m.getPerms() != null && wanted.contains(m.getPerms().trim())) {
                ids.add(m.getMenuId());
            }
        }
        return ids;
    }

    private Long createNode(String adminToken, Long parentId, String nodeType, String code, String name) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("parentId", parentId);
        body.put("nodeType", nodeType);
        body.put("projectCode", code);
        body.put("projectName", name);
        body.put("regionName", "乌拉特后旗");
        body.put("voltageLevel", LoadProject.NODE_TYPE_GROUP.equals(nodeType) ? "汇总目录" : "10kV");
        body.put("defaultYear", 2026);
        MvcResult res = mockMvc.perform(post("/api/loadsim/project/create")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("projectId").asLong();
    }

    private void simulateAndSavePvStorage(String token, Long projectId, double pvCapKw, double essKwh) throws Exception {
        Map<String, Object> simReq = new LinkedHashMap<>();
        simReq.put("projectId", projectId);
        simReq.put("simYear", 2026);
        simReq.put("pvInstalledCap", pvCapKw);
        simReq.put("essMaxCapacity", essKwh);
        simReq.put("transformerPower", 630.0);
        simReq.put("baseLoadSource", Collections.singletonMap("sourceMode", "BUILTIN_STRATEGY"));
        simReq.put("heatPumpSource", Collections.singletonMap("sourceMode", "PENDING_ZERO"));
        simReq.put("pvBaselineSource", Collections.singletonMap("sourceMode", "BUILTIN_STRATEGY"));

        MvcResult simRes = mockMvc.perform(post("/api/pv-storage/simulate-8760")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(simReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode simResultNode = objectMapper.readTree(simRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");

        Map<String, Object> savePayload = new LinkedHashMap<>();
        savePayload.put("projectId", projectId);
        Map<String, Object> cfgMap = new LinkedHashMap<>();
        cfgMap.put("form", simReq);
        savePayload.put("config", cfgMap);
        savePayload.put("result", objectMapper.treeToValue(simResultNode, Map.class));

        mockMvc.perform(post("/api/pv-storage/save")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(savePayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    public void testPrivilegeEscalationBlockAndJwtInvalidationOnPwdChangeAndLogout() throws Exception {
        String suffix = String.valueOf(System.nanoTime());

        // 1. 创建一个具备用户/角色管理权限的非超管管理员
        SysRole subAdminRole = new SysRole();
        subAdminRole.setRoleKey("sub_mgr_" + suffix);
        subAdminRole.setRoleName("二级部门管理员");
        subAdminRole.setStatus("0");
        subAdminRole.setDataScope("1");
        menuService.saveRoleWithMenus(subAdminRole, findMenuIdsByPerms(
                "system:user:list", "system:user:add", "system:user:edit",
                "system:role:list", "system:role:edit"
        ), Collections.emptyList());

        SysUser subMgr = userService.createUser(
                "sub_mgr_u_" + suffix, "二级管理员", "Pass@1234", subAdminRole.getRoleKey(), "提权测试");
        String subMgrToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(subMgr.getUsername()));

        // 非超管不得创建 admin 角色用户
        mockMvc.perform(post("/api/system/user/create")
                        .header("Authorization", "Bearer " + subMgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"username\":\"hack_%s\",\"nickName\":\"越权\",\"password\":\"Pass@1234\",\"roleKey\":\"admin\"}",
                                suffix)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 非超管不得保存/篡改 admin 角色
        mockMvc.perform(post("/api/system/role/save")
                        .header("Authorization", "Bearer " + subMgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleKey\":\"admin\",\"roleName\":\"篡改超管\",\"menuIds\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 非超管不得修改超级管理员账号信息 (admin userId)
        Long adminUserId = userService.loadLoginUserByUsername("admin").getUserId();
        mockMvc.perform(put("/api/system/user/update")
                        .header("Authorization", "Bearer " + subMgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"userId\":%d,\"nickName\":\"被篡改的超管\"}", adminUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 2. 改密后旧 JWT 立即失效 + 登出后旧 JWT 立即失效
        String testUname = "jwt_rev_" + suffix;
        userService.createUser(testUname, "会话吊销测试", "OldPwd@123", "operator", "JWT");

        MvcResult login1 = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"username\":\"%s\",\"password\":\"OldPwd@123\"}", testUname)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String token1 = objectMapper.readTree(login1.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();

        mockMvc.perform(get("/api/auth/getInfo").header("Authorization", "Bearer " + token1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 修改本人密码 -> token1 立即吊销
        mockMvc.perform(put("/api/auth/updatePwd")
                        .header("Authorization", "Bearer " + token1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"OldPwd@123\",\"newPassword\":\"NewPwd@456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/auth/getInfo").header("Authorization", "Bearer " + token1))
                .andExpect(status().isUnauthorized());

        // 用新密码登录获取 token2，退出登录后 token2 立即失效
        MvcResult login2 = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"username\":\"%s\",\"password\":\"NewPwd@456\"}", testUname)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String token2 = objectMapper.readTree(login2.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();

        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/auth/getInfo").header("Authorization", "Bearer " + token2))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void testSingleChildProjectIsolationAndTreeSummaryFiltering() throws Exception {
        String suffix = String.valueOf(System.nanoTime());
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        // 构建同分组下两个兄弟子项目 ChildA 和 ChildB
        Long groupId = createNode(adminToken, 0L, "GROUP", "GRP-ISO-" + suffix, "多租户园区_" + suffix);
        Long childA = createNode(adminToken, groupId, "PROJECT", "CH-A-" + suffix, "一期车间_" + suffix);
        Long childB = createNode(adminToken, groupId, "PROJECT", "CH-B-" + suffix, "二期车间_" + suffix);

        simulateAndSavePvStorage(adminToken, childA, 100.0, 20.0);
        simulateAndSavePvStorage(adminToken, childB, 250.0, 50.0);

        // 创建受限用户（角色默认为 operator，但用户级精确授权为 dataScope=2 且仅含单个子项目 childA）
        String restrictedUname = "child_a_only_" + suffix;
        userService.createUser(
                restrictedUname,
                "一期车间专员",
                "Pass@1234",
                "operator",
                "2",
                Collections.singletonList(childA),
                "仅授权一期车间");
        String userToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(restrictedUname));

        // 1. 项目树应返回父目录(标为 readOnlyNavGroup=true) 且仅包含 childA，绝不泄露同级兄弟 childB
        MvcResult treeRes = mockMvc.perform(get("/api/loadsim/project/tree")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode treeArr = objectMapper.readTree(treeRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        JsonNode groupNode = null;
        for (JsonNode n : treeArr) {
            if (n.path("projectId").asLong() == groupId) {
                groupNode = n;
                break;
            }
        }
        Assertions.assertNotNull(groupNode, "父分组应作为导航祖先目录可见");
        Assertions.assertTrue(groupNode.path("readOnlyNavGroup").asBoolean(), "未直接授权的祖先目录必须标记为只读导航目录");
        Assertions.assertEquals(1, groupNode.path("children").size(), "同级兄弟子项目必须完全过滤不可见");
        Assertions.assertEquals(childA.longValue(), groupNode.path("children").get(0).path("projectId").asLong());

        // 2. 访问已授权的 childA 放行，访问兄弟 childB 严格 403，写入只读父目录 groupId 严格 403
        mockMvc.perform(get("/api/loadsim/project/" + childA).header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(get("/api/loadsim/project/shared-context")
                        .param("projectId", String.valueOf(childA))
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(get("/api/loadsim/calendar/list")
                        .param("year", "2026")
                        .param("projectId", String.valueOf(childA))
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/loadsim/project/" + childB).header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(get("/api/loadsim/calendar/list")
                        .param("year", "2026")
                        .param("projectId", String.valueOf(childB))
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(get("/api/pv-storage/saved")
                        .param("projectId", String.valueOf(childB))
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(put("/api/loadsim/project/update")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"projectId\":%d,\"projectName\":\"越权修改分组\"}", groupId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 3. 查看父分组树级汇总时，仅汇总授权范围内的 childA (100kWp)，绝不汇总 childB (250kWp)
        MvcResult summaryRes = mockMvc.perform(get("/api/loadsim/project/tree-summary")
                        .param("projectId", String.valueOf(groupId))
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode sumData = objectMapper.readTree(summaryRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        Assertions.assertEquals(1, sumData.path("rootSummary").path("rollup").path("projectCount").asInt());
        Assertions.assertEquals(100.0, sumData.path("rootSummary").path("rollup").path("pvInstalledCapKw").asDouble(), 0.01);
        Assertions.assertEquals(1, sumData.path("leafProjects").size());
        Assertions.assertEquals(childA.longValue(), sumData.path("leafProjects").get(0).path("projectId").asLong());
    }

    @Test
    public void testDatasetCategoryAndGlobalCalendarProtection() throws Exception {
        String suffix = String.valueOf(System.nanoTime());
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        Long groupId = createNode(adminToken, 0L, "GROUP", "GRP-CAT-" + suffix, "分类隔离区_" + suffix);
        Long leafId = createNode(adminToken, groupId, "PROJECT", "LEAF-CAT-" + suffix, "分类测试项目_" + suffix);

        LoadCategorizedDataset elecDs = datasetService.saveDataset(
                leafId, "ELECTRIC_BASE", "电力负荷测试", "elec.csv", "kW", 1.0, null,
                "测试", true, Arrays.asList(10.0, 20.0, 30.0), null);
        LoadCategorizedDataset hpDs = datasetService.saveDataset(
                leafId, "HEAT_PUMP_LOAD", "热泵负荷测试", "hp.csv", "kW", 1.0, null,
                "测试", true, Arrays.asList(5.0, 6.0, 7.0), null);

        // 创建仅含电力数据+项目日历权限，但无热泵权限与非超管身份的角色
        SysRole elecRole = new SysRole();
        elecRole.setRoleKey("elec_only_" + suffix);
        elecRole.setRoleName("电力数据专员");
        elecRole.setStatus("0");
        elecRole.setDataScope("2");
        menuService.saveRoleWithMenus(elecRole, findMenuIdsByPerms(
                "loadsim:project:list", "loadsim:raw:list", "loadsim:raw:remove",
                "loadsim:calendar:list", "loadsim:calendar:edit"
        ), Collections.singletonList(leafId));

        userService.createUser("elec_u_" + suffix, "电力专员", "Pass@1234", elecRole.getRoleKey(), "分类测试");
        String elecToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("elec_u_" + suffix));

        // 电力分类放行，热泵分类严格 403
        mockMvc.perform(get("/api/loadsim/dataset/list")
                        .param("projectId", String.valueOf(leafId))
                        .param("category", "ELECTRIC_BASE")
                        .header("Authorization", "Bearer " + elecToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/loadsim/dataset/" + elecDs.getDatasetId())
                        .header("Authorization", "Bearer " + elecToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/loadsim/dataset/list")
                        .param("projectId", String.valueOf(leafId))
                        .param("category", "HEAT_PUMP_LOAD")
                        .header("Authorization", "Bearer " + elecToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/api/loadsim/dataset/" + hpDs.getDatasetId())
                        .header("Authorization", "Bearer " + elecToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/loadsim/dataset/" + hpDs.getDatasetId())
                        .header("Authorization", "Bearer " + elecToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 非超管修改全局日历 (projectId=0) 严格 403；修改已授权子项目日历 (projectId=leafId) 放行
        mockMvc.perform(post("/api/loadsim/calendar/update")
                        .header("Authorization", "Bearer " + elecToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":0,\"calDate\":\"2026-06-15\",\"dayType\":\"VACATION\",\"holidayName\":\"篡改全局\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/loadsim/calendar/reset")
                        .param("year", "2026")
                        .param("projectId", "0")
                        .header("Authorization", "Bearer " + elecToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/loadsim/calendar/update")
                        .header("Authorization", "Bearer " + elecToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"projectId\":%d,\"calDate\":\"2026-06-15\",\"dayType\":\"VACATION\",\"holidayName\":\"项目检修\"}",
                                leafId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    public void testAuditLogIntegritySingle403SubtreeFilterAndArchivedView() throws Exception {
        String suffix = String.valueOf(System.nanoTime());
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        Long groupId = createNode(adminToken, 0L, "GROUP", "GRP-AUD-" + suffix, "审计父分组_" + suffix);
        Long leafId = createNode(adminToken, groupId, "PROJECT", "LEAF-AUD-" + suffix, "审计子项目_" + suffix);

        // 1. 验证控制器方法内部校验抛 403 时，全链路仅生成 1 条“权限拦截”日志，并自动抽取请求体中的 projectId 且脱敏敏感字段
        String restrictedUname = "aud_no_proj_" + suffix;
        Long dummyProjId = createNode(adminToken, groupId, "PROJECT", "DUMMY-" + suffix, "占位项目_" + suffix);
        userService.createUser(
                restrictedUname, "受限执行人", "Pass@1234", "operator", "2",
                Collections.singletonList(dummyProjId), "测试403日志");
        String restrictedToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(restrictedUname));

        Integer beforeCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE oper_name = ? AND title = '权限拦截'",
                Integer.class, restrictedUname);

        mockMvc.perform(post("/api/pv-storage/save")
                        .header("Authorization", "Bearer " + restrictedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"projectId\":%d,\"password\":\"SecretPwd987!\",\"config\":{\"k\":\"v\"}}",
                                leafId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        Integer afterCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE oper_name = ? AND title = '权限拦截'",
                Integer.class, restrictedUname);
        Assertions.assertEquals((beforeCnt != null ? beforeCnt : 0) + 1, afterCnt,
                "403 越权拦截绝不能由切面与全局异常处理器重复写两条日志！");

        // 2. 按父分组 ID 过滤操作日志（应向下涵盖子项目 leafId 的审计记录），验证 projectName、脱敏、SHA-256 校验通过
        MvcResult groupLogRes = mockMvc.perform(get("/api/system/operlog/list")
                        .param("projectId", String.valueOf(groupId))
                        .param("operName", restrictedUname)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode logRows = objectMapper.readTree(groupLogRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("rows");
        Assertions.assertTrue(logRows.size() >= 1, "按父 GROUP 查询应命中下级子项目的审计日志");

        JsonNode targetLog = logRows.get(0);
        long operId = targetLog.path("operId").asLong();
        Assertions.assertEquals(leafId.longValue(), targetLog.path("projectId").asLong());
        Assertions.assertTrue(targetLog.path("projectName").asText().contains("审计子项目_"));
        Assertions.assertFalse(targetLog.path("operParam").asText().contains("SecretPwd987!"));
        Assertions.assertTrue(targetLog.path("operParam").asText().contains("******"));
        Assertions.assertFalse(targetLog.path("recordHash").asText().isEmpty());
        Assertions.assertTrue(targetLog.path("hashVerified").asBoolean());

        // 3. 数据库直接篡改 oper_param -> 详情查询必须识别 hashVerified = false
        jdbcTemplate.update("UPDATE sys_oper_log SET oper_param = '{\"tampered\":true}' WHERE oper_id = ?", operId);
        mockMvc.perform(get("/api/system/operlog/" + operId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.hashVerified").value(false));

        // 4. 逻辑删除归档后：默认不可见，admin 带 includeArchived=true 可查阅，普通 operator 带 includeArchived=true 返回 403
        mockMvc.perform(delete("/api/system/operlog/" + operId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/system/operlog/" + operId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        mockMvc.perform(get("/api/system/operlog/" + operId)
                        .param("includeArchived", "true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.operId").value(operId));

        mockMvc.perform(get("/api/system/operlog/list")
                        .param("includeArchived", "true")
                        .param("operName", restrictedUname)
                        .header("Authorization", "Bearer " + restrictedToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    public void testHierarchyRulesMultiLevelCalendarGroupTariffStaleRecalcAndUnifiedParkBus() throws Exception {
        String suffix = String.valueOf(System.nanoTime());
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        Long rootG = createNode(adminToken, 0L, "GROUP", "GRP-LINK-R-" + suffix, "总园区_" + suffix);
        Long subG = createNode(adminToken, rootG, "GROUP", "GRP-LINK-S-" + suffix, "子分区_" + suffix);
        Long p1 = createNode(adminToken, subG, "PROJECT", "LINK-P1-" + suffix, "联动项目一_" + suffix);
        Long p2 = createNode(adminToken, subG, "PROJECT", "LINK-P2-" + suffix, "联动项目二_" + suffix);

        // 1. 禁止在 PROJECT 下挂载子节点或移动到 PROJECT 下
        mockMvc.perform(post("/api/loadsim/project/create")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"parentId\":%d,\"nodeType\":\"PROJECT\",\"projectCode\":\"BAD-%s\",\"projectName\":\"非法子节点\"}",
                                p1, suffix)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        mockMvc.perform(put("/api/loadsim/project/move")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"projectId\":%d,\"targetParentId\":%d}", p2, p1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        // 2. 多级日历继承 (GLOBAL -> GROUP -> PROJECT)
        mockMvc.perform(post("/api/loadsim/calendar/update")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"projectId\":%d,\"calDate\":\"2026-05-12\",\"dayType\":\"VACATION\",\"holidayName\":\"分区统调放假\"}",
                                subG)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(post("/api/loadsim/calendar/update")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"projectId\":%d,\"calDate\":\"2026-05-13\",\"dayType\":\"NON_WORKDAY\",\"holidayName\":\"项目一专检\"}",
                                p1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        MvcResult calRes = mockMvc.perform(get("/api/loadsim/calendar/list")
                        .param("year", "2026")
                        .param("month", "5")
                        .param("projectId", String.valueOf(p1))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode calRows = objectMapper.readTree(calRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        String scope0512 = null, type0512 = null, scope0513 = null, type0513 = null, scope0514 = null;
        for (JsonNode row : calRows) {
            String d = row.path("calDate").asText();
            if ("2026-05-12".equals(d)) {
                scope0512 = row.path("sourceScope").asText();
                type0512 = row.path("dayType").asText();
            } else if ("2026-05-13".equals(d)) {
                scope0513 = row.path("sourceScope").asText();
                type0513 = row.path("dayType").asText();
            } else if ("2026-05-14".equals(d)) {
                scope0514 = row.path("sourceScope").asText();
            }
        }
        Assertions.assertEquals("GROUP", scope0512);
        Assertions.assertEquals("VACATION", type0512);
        Assertions.assertEquals("PROJECT", scope0513);
        Assertions.assertEquals("NON_WORKDAY", type0513);
        Assertions.assertEquals("GLOBAL", scope0514);

        // 3. 先为 P1, P2 保存光储仿真
        simulateAndSavePvStorage(adminToken, p1, 120.0, 20.0);
        simulateAndSavePvStorage(adminToken, p2, 300.0, 40.0);

        // 4. 更新子分区 GROUP_SHARED_CONFIG (统一固定电价 FIXED = 0.66) -> 应自动继承到下级仿真并标记待重算 stale
        Map<String, Object> tariff = new LinkedHashMap<>();
        tariff.put("pricingMode", "FIXED");
        tariff.put("fixedPrice", 0.66);
        Map<String, Object> groupCfg = new LinkedHashMap<>();
        groupCfg.put("tariffConfig", tariff);
        groupCfg.put("sharePvBaseline", true);
        mockMvc.perform(post("/api/loadsim/project/" + subG + "/group-config")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Collections.singletonMap("config", groupCfg))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 对 P1 执行仿真且不显式传 tariffConfig，应继承自 SubG 的 0.66 固定电价
        Map<String, Object> inheritSimReq = new LinkedHashMap<>();
        inheritSimReq.put("projectId", p1);
        inheritSimReq.put("simYear", 2026);
        inheritSimReq.put("pvInstalledCap", 120.0);
        inheritSimReq.put("baseLoadSource", Collections.singletonMap("sourceMode", "BUILTIN_STRATEGY"));
        inheritSimReq.put("heatPumpSource", Collections.singletonMap("sourceMode", "PENDING_ZERO"));
        inheritSimReq.put("pvBaselineSource", Collections.singletonMap("sourceMode", "BUILTIN_STRATEGY"));
        MvcResult inheritSimRes = mockMvc.perform(post("/api/pv-storage/simulate-8760")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(inheritSimReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode appliedTariff = objectMapper.readTree(inheritSimRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("appliedTariffConfig");
        Assertions.assertEquals("FIXED", appliedTariff.path("pricingMode").asText());
        Assertions.assertEquals(0.66, appliedTariff.path("fixedPrice").asDouble(), 0.0001);

        // 查询 tree-summary 应能观察到 2 个待重算子项目
        MvcResult staleCheckRes = mockMvc.perform(get("/api/loadsim/project/tree-summary")
                        .param("projectId", String.valueOf(subG))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode staleData = objectMapper.readTree(staleCheckRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        Assertions.assertEquals(2, staleData.path("staleNodeCount").asInt());

        // 5. 执行补算并切换为园区共母线互济口径 (UNIFIED_PARK_BUS)
        Map<String, Object> execBody = new LinkedHashMap<>();
        execBody.put("projectId", subG);
        execBody.put("simYear", 2026);
        execBody.put("recalcMissing", true);
        execBody.put("aggregationMode", "UNIFIED_PARK_BUS");
        MvcResult execRes = mockMvc.perform(post("/api/loadsim/project/tree-summary/execute")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(execBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode execData = objectMapper.readTree(execRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        Assertions.assertEquals(0, execData.path("staleNodeCount").asInt(), "补算刷新后 staleNodeCount 必须归零");
        Assertions.assertEquals("UNIFIED_PARK_BUS", execData.path("aggregationMode").asText());

        JsonNode parkBus = execData.path("parkBusMetrics");
        Assertions.assertFalse(parkBus.isMissingNode() && !parkBus.isObject());
        double indPeak = parkBus.path("sumIndividualPeakLoadKw").asDouble();
        double coinPeak = parkBus.path("coincidentPeakLoadKw").asDouble();
        double factor = parkBus.path("coincidenceFactor").asDouble();
        double mutualPv = parkBus.path("interProjectMutualPvKwh").asDouble();
        double indRate = parkBus.path("independentPvSelfUseRate").asDouble();
        double uniRate = parkBus.path("unifiedBusSelfUseRate").asDouble();

        Assertions.assertTrue(coinPeak <= indPeak + 0.01, "园区同时峰值不应超过分户峰值之和");
        Assertions.assertTrue(factor > 0.0 && factor <= 1.0001, "同时率应在 (0, 1] 之间");
        Assertions.assertTrue(mutualPv >= 0.0, "跨项目光伏互济电量应非负");
        Assertions.assertTrue(uniRate >= indRate - 0.01, "共母线光伏自用率不应低于分户独立自用率");
    }
}
