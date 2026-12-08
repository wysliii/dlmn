package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysUserService;
import com.ruoyi.system.service.TiandituTileProxyService;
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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 运维管理 -> 地图管理（高德地图 Key 配置化管理）全链路集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class MapConfigIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SysUserService userService;

    @Autowired
    private SysMenuService menuService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TiandituTileProxyService tileProxyService;

    @Test
    public void testMenusAndFullMapConfigLifecycleAndRbac() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        String operatorToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("operator"));
        String viewerToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("viewer"));

        // 1. 校验「运维管理 -> 地图管理」菜单及权限按钮已初始化
        Integer seededMenus = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_menu WHERE menu_id IN (6000, 6001, 60011) AND del_flag = '0'",
                Integer.class);
        Assertions.assertEquals(3, seededMenus);

        MvcResult adminInfoRes = mockMvc.perform(get("/api/auth/getInfo")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode adminMenus = objectMapper.readTree(adminInfoRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("menus");
        boolean adminHasOpsMap = false;
        for (JsonNode m : adminMenus) {
            if ("运维管理".equals(m.path("menuName").asText()) && "/ops".equals(m.path("path").asText())) {
                for (JsonNode child : m.path("children")) {
                    if ("地图管理".equals(child.path("menuName").asText())
                            && "/ops/map-manage".equals(child.path("path").asText())) {
                        adminHasOpsMap = true;
                    }
                }
            }
        }
        Assertions.assertTrue(adminHasOpsMap, "超级管理员菜单应包含 运维管理 -> 地图管理");

        MvcResult opInfoRes = mockMvc.perform(get("/api/auth/getInfo")
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode opMenus = objectMapper.readTree(opInfoRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("menus");
        for (JsonNode m : opMenus) {
            Assertions.assertNotEquals("运维管理", m.path("menuName").asText(), "默认 operator 角色不应自动授予运维管理");
        }

        // 未登录访问 runtime-config 返回 401
        mockMvc.perform(get("/api/ops/map/runtime-config"))
                .andExpect(status().isUnauthorized());

        // 2. 初始未配置状态：management & runtime 均返回 configured=false，不返回 Key
        mockMvc.perform(get("/api/ops/map/config")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.configured").value(false))
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.hasKey").value(false))
                .andExpect(jsonPath("$.data.amapKey").value(""));

        for (String tok : Arrays.asList(adminToken, operatorToken, viewerToken)) {
            mockMvc.perform(get("/api/ops/map/runtime-config")
                            .header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.configured").value(false))
                    .andExpect(jsonPath("$.data.amapKey").value(""))
                    .andExpect(jsonPath("$.data.amapSecurityCode").value(""));
        }

        // 3. RBAC 校验：operator / viewer 不可访问 /api/ops/map/config
        for (String tok : Arrays.asList(operatorToken, viewerToken)) {
            mockMvc.perform(get("/api/ops/map/config")
                            .header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(put("/api/ops/map/config")
                            .header("Authorization", "Bearer " + tok)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"amapKey\":\"test-key-123456\",\"enabled\":true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(delete("/api/ops/map/config")
                            .header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));
        }

        String testKey = "1234567890abcdef1234567890abcdef";
        String testSec = "sec9876543210fedcba9876543210abcd";
        String suffix = String.valueOf(System.currentTimeMillis());
        SysRole viewOnlyRole = null;
        SysUser viewOnlyUser = null;

        try {
            // 4. 输入校验：包含空白字符的 Key 拒绝保存
            Map<String, Object> badReq = new LinkedHashMap<>();
            badReq.put("amapKey", "bad key with space");
            badReq.put("amapSecurityCode", "");
            badReq.put("enabled", true);
            mockMvc.perform(put("/api/ops/map/config")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(badReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500));

            // 5. 保存有效 Key 与安全密钥
            Map<String, Object> saveReq = new LinkedHashMap<>();
            saveReq.put("amapKey", "  " + testKey + "  ");
            saveReq.put("amapSecurityCode", "  " + testSec + "  ");
            saveReq.put("enabled", true);
            saveReq.put("remark", "测试高德密钥");

            mockMvc.perform(put("/api/ops/map/config")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(saveReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.configured").value(true))
                    .andExpect(jsonPath("$.data.enabled").value(true))
                    .andExpect(jsonPath("$.data.hasKey").value(true))
                    .andExpect(jsonPath("$.data.amapKey").value(testKey))
                    .andExpect(jsonPath("$.data.amapKeyMasked").value("1234****cdef"))
                    .andExpect(jsonPath("$.data.amapSecurityCode").value(testSec))
                    .andExpect(jsonPath("$.data.hasSecurityCode").value(true));

            // 所有已登录用户读取 runtime-config 均可见已启用的配置
            for (String tok : Arrays.asList(adminToken, operatorToken, viewerToken)) {
                mockMvc.perform(get("/api/ops/map/runtime-config")
                                .header("Authorization", "Bearer " + tok))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(200))
                        .andExpect(jsonPath("$.data.configured").value(true))
                        .andExpect(jsonPath("$.data.enabled").value(true))
                        .andExpect(jsonPath("$.data.amapKey").value(testKey))
                        .andExpect(jsonPath("$.data.amapSecurityCode").value(testSec));
            }

            // 校验审计日志已脱敏，绝不落盘明文 amapKey / amapSecurityCode
            List<String> operParams = jdbcTemplate.queryForList(
                    "SELECT oper_param FROM sys_oper_log WHERE title = '地图管理' ORDER BY oper_id DESC",
                    String.class);
            Assertions.assertFalse(operParams.isEmpty());
            for (String p : operParams) {
                if (p != null) {
                    Assertions.assertFalse(p.contains(testKey), "审计日志不应保存明文 amapKey");
                    Assertions.assertFalse(p.contains(testSec), "审计日志不应保存明文 amapSecurityCode");
                }
            }

            // 6. 仅授予 ops:map:view 权限的角色可查看 /config，但不可 PUT/DELETE
            viewOnlyRole = new SysRole();
            viewOnlyRole.setRoleKey("map_viewer_" + suffix);
            viewOnlyRole.setRoleName("地图只读运维");
            viewOnlyRole.setStatus("0");
            menuService.saveRoleWithMenus(viewOnlyRole, Arrays.asList(6000L, 6001L));
            viewOnlyUser = userService.createUser("map_v_" + suffix, "地图查看员", "123456", viewOnlyRole.getRoleKey(), "测试");
            String mapViewerToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(viewOnlyUser.getUsername()));

            mockMvc.perform(get("/api/ops/map/config")
                            .header("Authorization", "Bearer " + mapViewerToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.configured").value(true));

            mockMvc.perform(put("/api/ops/map/config")
                            .header("Authorization", "Bearer " + mapViewerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"amapKey\":\"other\",\"enabled\":true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(delete("/api/ops/map/config")
                            .header("Authorization", "Bearer " + mapViewerToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            // 7. 停用开关：保留库中 Key，但 runtime-config 返回 configured=false 且清空 Key/安全密钥
            Map<String, Object> disableReq = new LinkedHashMap<>();
            disableReq.put("amapKey", testKey);
            disableReq.put("amapSecurityCode", testSec);
            disableReq.put("enabled", false);
            disableReq.put("remark", "暂时停用高德地图");

            mockMvc.perform(put("/api/ops/map/config")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(disableReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.configured").value(false))
                    .andExpect(jsonPath("$.data.enabled").value(false))
                    .andExpect(jsonPath("$.data.hasKey").value(true));

            mockMvc.perform(get("/api/ops/map/runtime-config")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.configured").value(false))
                    .andExpect(jsonPath("$.data.amapKey").value(""))
                    .andExpect(jsonPath("$.data.amapSecurityCode").value(""));

            // 8. 传入空 Key 时即使 enabled=true 也应归一化为未启用
            Map<String, Object> emptyKeyReq = new LinkedHashMap<>();
            emptyKeyReq.put("amapKey", "   ");
            emptyKeyReq.put("amapSecurityCode", "");
            emptyKeyReq.put("enabled", true);
            mockMvc.perform(put("/api/ops/map/config")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(emptyKeyReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.configured").value(false))
                    .andExpect(jsonPath("$.data.enabled").value(false))
                    .andExpect(jsonPath("$.data.hasKey").value(false));

            // 9. 重新写入后再执行清空（逻辑删除），并验证可再次写入不触发唯一索引冲突
            mockMvc.perform(put("/api/ops/map/config")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(saveReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.configured").value(true));

            mockMvc.perform(delete("/api/ops/map/config")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.configured").value(false))
                    .andExpect(jsonPath("$.data.hasKey").value(false));

            Integer deletedRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM sys_map_config WHERE provider = 'AMAP' AND del_flag = '2' AND del_token > 0",
                    Integer.class);
            Assertions.assertTrue(deletedRows != null && deletedRows >= 1, "清空配置应执行逻辑删除并设置 del_token");

            // 清空后再次保存，不得出现唯一索引冲突
            mockMvc.perform(put("/api/ops/map/config")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(saveReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.configured").value(true));

            // 清理为未配置状态
            mockMvc.perform(delete("/api/ops/map/config")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        } finally {
            if (viewOnlyUser != null) {
                userService.deleteUser(viewOnlyUser.getUserId());
            }
            if (viewOnlyRole != null) {
                menuService.deleteRole(viewOnlyRole.getRoleId());
            }
            jdbcTemplate.update("DELETE FROM sys_map_config WHERE provider = 'AMAP'");
        }
    }

    @Test
    public void testTiandituMapConfigLifecycleAndRbac() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        String operatorToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("operator"));
        String viewerToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("viewer"));

        final String customTk = "test_tianditu_tk_1234567890abcdef";

        try {
            jdbcTemplate.update("DELETE FROM sys_map_config WHERE provider = 'TIANDITU'");

            // 1. 初始状态未预置天地图密钥，所有已登录用户查询 runtime-config 均应返回未配置且不暴露明文 tk
            mockMvc.perform(get("/api/ops/map/runtime-config")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.tianditu.configured").value(false))
                    .andExpect(jsonPath("$.data.tianditu.enabled").value(false))
                    .andExpect(jsonPath("$.data.tianditu.proxyEnabled").value(false))
                    .andExpect(jsonPath("$.data.tianditu.tileProxyBase").value(""))
                    .andExpect(jsonPath("$.data.tianditu.tk").value(""));

            // 2. RBAC：operator / viewer 不可读写或清空 /api/ops/map/tianditu
            for (String tok : Arrays.asList(operatorToken, viewerToken)) {
                mockMvc.perform(get("/api/ops/map/tianditu")
                                .header("Authorization", "Bearer " + tok))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(403));

                mockMvc.perform(put("/api/ops/map/tianditu")
                                .header("Authorization", "Bearer " + tok)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"tiandituTk\":\"hacked\",\"enabled\":true}"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(403));

                mockMvc.perform(delete("/api/ops/map/tianditu")
                                .header("Authorization", "Bearer " + tok))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(403));
            }

            // 3. admin 保存新天地图密钥并校验审计日志脱敏
            Map<String, Object> saveReq = new LinkedHashMap<>();
            saveReq.put("tiandituTk", "  " + customTk + "  ");
            saveReq.put("enabled", true);
            saveReq.put("remark", "测试天地图密钥");

            mockMvc.perform(put("/api/ops/map/tianditu")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(saveReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.configured").value(true))
                    .andExpect(jsonPath("$.data.tiandituTk").value(customTk))
                    .andExpect(jsonPath("$.data.tiandituTkMasked").value("test****cdef"));

            mockMvc.perform(get("/api/ops/map/runtime-config")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.tianditu.configured").value(true))
                    .andExpect(jsonPath("$.data.tianditu.enabled").value(true))
                    .andExpect(jsonPath("$.data.tianditu.proxyEnabled").value(true))
                    .andExpect(jsonPath("$.data.tianditu.tileProxyBase").value("/api/ops/map/tiles/tdt"))
                    .andExpect(jsonPath("$.data.tianditu.tk").value(""));

            List<String> operParams = jdbcTemplate.queryForList(
                    "SELECT oper_param FROM sys_oper_log WHERE title = '地图管理' ORDER BY oper_id DESC",
                    String.class);
            for (String p : operParams) {
                if (p != null) {
                    Assertions.assertFalse(p.contains(customTk), "审计日志不应保存明文 tiandituTk");
                }
            }

            // 4. 停用天地图后 runtime-config 返回 tianditu.configured=false 与空 tk
            Map<String, Object> disableReq = new LinkedHashMap<>();
            disableReq.put("tiandituTk", customTk);
            disableReq.put("enabled", false);
            mockMvc.perform(put("/api/ops/map/tianditu")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(disableReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.configured").value(false))
                    .andExpect(jsonPath("$.data.hasKey").value(true));

            mockMvc.perform(get("/api/ops/map/runtime-config")
                            .header("Authorization", "Bearer " + viewerToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.tianditu.configured").value(false))
                    .andExpect(jsonPath("$.data.tianditu.proxyEnabled").value(false))
                    .andExpect(jsonPath("$.data.tianditu.tileProxyBase").value(""))
                    .andExpect(jsonPath("$.data.tianditu.tk").value(""));

            // 5. 清空配置执行逻辑删除
            mockMvc.perform(delete("/api/ops/map/tianditu")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.configured").value(false))
                    .andExpect(jsonPath("$.data.hasKey").value(false));
        } finally {
            jdbcTemplate.update("DELETE FROM sys_map_config WHERE provider = 'TIANDITU'");
        }
    }

    @Test
    public void testTiandituTileProxyCachingAndValidation() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        String operatorToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("operator"));
        final String testTk = "test_tianditu_tk_0000000000000001";
        final byte[] fakePng = new byte[]{
                (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
                0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52
        };
        AtomicInteger upstreamCalls = new AtomicInteger(0);

        tileProxyService.clearCache();
        tileProxyService.setUpstreamTileFetcher((url, referer) -> {
            upstreamCalls.incrementAndGet();
            return new TiandituTileProxyService.UpstreamResponse(200, "image/png", fakePng);
        });

        try {
            Map<String, Object> initReq = new LinkedHashMap<>();
            initReq.put("tiandituTk", testTk);
            initReq.put("enabled", true);
            initReq.put("remark", "测试天地图瓦片代理密钥");
            mockMvc.perform(put("/api/ops/map/tianditu")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(initReq)))
                    .andExpect(status().isOk());
            // 1. 未登录不可访问代理瓦片
            mockMvc.perform(get("/api/ops/map/tiles/tdt/img/4/13/6"))
                    .andExpect(status().isUnauthorized());

            // 2. 非法图层与越界坐标返回 400
            mockMvc.perform(get("/api/ops/map/tiles/tdt/evil/4/13/6")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isBadRequest());

            mockMvc.perform(get("/api/ops/map/tiles/tdt/img/2/99/0")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isBadRequest());

            // 3. 首次拉取 -> MISS，二次拉取 -> 命中内存 HIT-MEM，清内存后再拉 -> 命中磁盘 HIT-DISK
            MvcResult r1 = mockMvc.perform(get("/api/ops/map/tiles/tdt/img/4/13/6")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-Tile-Cache", "MISS"))
                    .andReturn();
            Assertions.assertArrayEquals(fakePng, r1.getResponse().getContentAsByteArray());
            Assertions.assertTrue(String.valueOf(r1.getResponse().getHeader("Cache-Control")).contains("public"));
            Assertions.assertEquals(1, upstreamCalls.get());

            mockMvc.perform(get("/api/ops/map/tiles/tdt/img/4/13/6")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-Tile-Cache", "HIT-MEM"));
            Assertions.assertEquals(1, upstreamCalls.get());

            tileProxyService.clearMemoryCache();
            mockMvc.perform(get("/api/ops/map/tiles/tdt/img/4/13/6")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-Tile-Cache", "HIT-DISK"));
            Assertions.assertEquals(1, upstreamCalls.get());

            // 4. 连通性测试、缓存统计与清理接口 RBAC
            mockMvc.perform(post("/api/ops/map/tianditu/test")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"tiandituTk\":\"" + testTk + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.ok").value(true));

            mockMvc.perform(get("/api/ops/map/tianditu/cache-stats")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(get("/api/ops/map/tianditu/cache-stats")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.diskFileCount").value(1))
                    .andExpect(jsonPath("$.data.diskMaxBytes").value(512L * 1024L * 1024L))
                    .andExpect(jsonPath("$.data.upstreamMaxConcurrency").value(8));

            mockMvc.perform(delete("/api/ops/map/tianditu/cache")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(delete("/api/ops/map/tianditu/cache")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.stats.diskFileCount").value(0));

            // 5. 停用天地图后代理未命中瓦片返回 503
            Map<String, Object> disableReq = new LinkedHashMap<>();
            disableReq.put("tiandituTk", testTk);
            disableReq.put("enabled", false);
            mockMvc.perform(put("/api/ops/map/tianditu")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(disableReq)))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/ops/map/tiles/tdt/vec/4/12/5")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isServiceUnavailable());
        } finally {
            tileProxyService.setUpstreamTileFetcher(null);
            tileProxyService.clearCache();
            jdbcTemplate.update("DELETE FROM sys_map_config WHERE provider = 'TIANDITU'");
        }
    }

    @Test
    public void testGisHomeConfigLifecycleAndRbac() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        String operatorToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("operator"));
        String viewerToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("viewer"));

        try {
            // 1. 普通登录用户可从 runtime-config 读取默认 gisHome 配置
            mockMvc.perform(get("/api/ops/map/runtime-config")
                            .header("Authorization", "Bearer " + viewerToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.gisHome.headerDisplayMode").value("BIG_SCREEN_ONLY"))
                    .andExpect(jsonPath("$.data.gisHome.defaultBasemap").value("amap_darkblue"))
                    .andExpect(jsonPath("$.data.gisHome.showBuildings3D").value(true))
                    .andExpect(jsonPath("$.data.gisHome.showTerrain3D").value(false))
                    .andExpect(jsonPath("$.data.gisHome.provinceTopN").value(5))
                    .andExpect(jsonPath("$.data.gisHome.showKpiBar").value(true));

            // 2. 非运维权限访问管理接口均应被拦截
            mockMvc.perform(get("/api/ops/map/gis-home")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(put("/api/ops/map/gis-home")
                            .header("Authorization", "Bearer " + viewerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            mockMvc.perform(delete("/api/ops/map/gis-home")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403));

            // 3. 管理员保存自定义大屏配置（校验范围裁剪与字段归一化）
            Map<String, Object> customCfg = new LinkedHashMap<>();
            customCfg.put("headerDisplayMode", "ALWAYS");
            customCfg.put("screenTitle", "  南京江北能源示范区GIS态势大屏  ");
            customCfg.put("screenSubtitle", "多能互补实时调度中心");
            customCfg.put("defaultBasemap", "amap_darkblue");
            customCfg.put("defaultMetricMode", "ANNUAL_SAVINGS");
            customCfg.put("defaultPitchDeg", 90);
            customCfg.put("autoFitProjects", false);
            customCfg.put("defaultCenterLng", 118.7969);
            customCfg.put("defaultCenterLat", 32.0603);
            customCfg.put("defaultDistanceKm", 2.5);
            customCfg.put("defaultActiveProvince", "江苏省");
            customCfg.put("showBuildings3D", false);
            customCfg.put("showTerrain3D", true);
            customCfg.put("provinceTopN", 25);
            customCfg.put("enabledKpiCards", java.util.Arrays.asList("PROJECT_TOTAL", "ANNUAL_SAVINGS", "INVALID"));
            customCfg.put("enabledMetricModes", java.util.Arrays.asList("MARKER", "PV_CAP"));
            customCfg.put("enabledQuickLinks", new java.util.ArrayList<String>());
            customCfg.put("showCoordReadout", false);
            customCfg.put("autoRefreshSeconds", 60);

            Map<String, Object> saveReq = new LinkedHashMap<>();
            saveReq.put("config", customCfg);
            saveReq.put("remark", "集成测试自定义大屏配置");

            mockMvc.perform(put("/api/ops/map/gis-home")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(saveReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.customized").value(true))
                    .andExpect(jsonPath("$.data.config.headerDisplayMode").value("ALWAYS"))
                    .andExpect(jsonPath("$.data.config.screenTitle").value("南京江北能源示范区GIS态势大屏"))
                    .andExpect(jsonPath("$.data.config.screenSubtitle").value("多能互补实时调度中心"))
                    .andExpect(jsonPath("$.data.config.defaultBasemap").value("amap_darkblue"))
                    .andExpect(jsonPath("$.data.config.defaultMetricMode").value("MARKER"))
                    .andExpect(jsonPath("$.data.config.defaultPitchDeg").value(75))
                    .andExpect(jsonPath("$.data.config.autoFitProjects").value(false))
                    .andExpect(jsonPath("$.data.config.defaultDistanceKm").value(2.5))
                    .andExpect(jsonPath("$.data.config.defaultActiveProvince").value("江苏省"))
                    .andExpect(jsonPath("$.data.config.showBuildings3D").value(false))
                    .andExpect(jsonPath("$.data.config.showTerrain3D").value(true))
                    .andExpect(jsonPath("$.data.config.provinceTopN").value(10))
                    .andExpect(jsonPath("$.data.config.enabledKpiCards.length()").value(2))
                    .andExpect(jsonPath("$.data.config.enabledQuickLinks.length()").value(0))
                    .andExpect(jsonPath("$.data.config.autoRefreshSeconds").value(60));

            // 4. 所有用户立即可从 runtime-config 读取更新后的配置
            mockMvc.perform(get("/api/ops/map/runtime-config")
                            .header("Authorization", "Bearer " + operatorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.gisHome.headerDisplayMode").value("ALWAYS"))
                    .andExpect(jsonPath("$.data.gisHome.screenTitle").value("南京江北能源示范区GIS态势大屏"))
                    .andExpect(jsonPath("$.data.gisHome.provinceTopN").value(10))
                    .andExpect(jsonPath("$.data.gisHome.showCoordReadout").value(false));

            // 5. 重置默认配置后可再次保存（验证 provider 唯一约束与逻辑恢复兼容）
            mockMvc.perform(delete("/api/ops/map/gis-home")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.customized").value(false))
                    .andExpect(jsonPath("$.data.config.headerDisplayMode").value("BIG_SCREEN_ONLY"))
                    .andExpect(jsonPath("$.data.config.provinceTopN").value(5));

            mockMvc.perform(put("/api/ops/map/gis-home")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(saveReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.customized").value(true));
        } finally {
            mockMvc.perform(delete("/api/ops/map/gis-home")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk());
        }
    }
}
