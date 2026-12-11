package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadSimTask;
import com.ruoyi.loadsim.mapper.LoadSimTaskMapper;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.HomeOverviewService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.survey.service.SurveyExcelCsvService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.domain.SysMenu;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.mapper.SysMenuMapper;
import com.ruoyi.system.service.SysMapConfigService;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysUserService;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 全栈审查 P0 + P1 修复项回归集成测试：
 * 1. sys_role.permissions 全菜单保存(>1000字符不截断)
 * 2. 附件防存储型 XSS (MIME白名单、魔数校验、强制 attachment、nosniff + CSP sandbox)
 * 3. 项目/分组清空位置 (clearLocation)
 * 4. GIS 首页兜底年负荷单位 (kWh 不再误除 1000)
 * 5. 跨年寒假 (12-25 ~ 02-20) 同步与 CalendarService.markDateRange 最大跨度上限
 * 6. Excel 巨型合并区域 OOM 防护、扩展名校验与 CSV/Excel 公式注入中和
 * 7. 地图密钥最小暴露 & 前后端 RBAC 权限口子对齐
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class P0P1AuditHardeningIntegrationTest {

    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void registerUploadDir(DynamicPropertyRegistry registry) {
        registry.add("loadsim.upload-dir", () -> tempUploadDir.toAbsolutePath().toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private SysUserService userService;

    @Autowired
    private SysMenuService menuService;

    @Autowired
    private SysMenuMapper menuMapper;

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadSimTaskMapper simTaskMapper;

    @Autowired
    private HomeOverviewService homeOverviewService;

    @Autowired
    private CalendarService calendarService;

    @Autowired
    private SysMapConfigService mapConfigService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    public void testFullMenuRolePermissionsBeyond1000Chars() {
        List<Long> allMenuIds = menuMapper.selectList(null).stream()
                .map(SysMenu::getMenuId)
                .collect(Collectors.toList());
        Assertions.assertTrue(allMenuIds.size() >= 60, "系统标准菜单总数应不少于 60");

        String suffix = String.valueOf(System.currentTimeMillis() % 100000);
        SysRole role = new SysRole();
        role.setRoleKey("sub_admin_" + suffix);
        role.setRoleName("全权限副管理员");
        role.setStatus("0");
        role.setDataScope("1");
        try {
            menuService.saveRoleWithMenus(role, allMenuIds);
            Assertions.assertNotNull(role.getRoleId());
            Assertions.assertTrue(role.getPermissions().length() > 1000,
                    "全菜单角色 permissions 缓存长度应超过 1000 字符，实际: " + role.getPermissions().length());
        } finally {
            if (role.getRoleId() != null) {
                menuService.deleteRole(role.getRoleId());
            }
        }
    }

    @Test
    public void testAttachmentXssDefenseAndMagicBytes() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        LoadProject proj = new LoadProject();
        proj.setProjectCode("XSS-PROJ-" + (System.currentTimeMillis() % 100000));
        proj.setProjectName("附件安全校验项目");
        proj.setNodeType(LoadProject.NODE_TYPE_PROJECT);
        Long pid = projectService.createProject(proj).getProjectId();

        try {
            // 1. 上传 .txt 伪造 text/html -> 强制存为 application/octet-stream，下载强制 attachment + nosniff + CSP sandbox
            MockMultipartFile spoofedTxt = new MockMultipartFile(
                    "file", "evil_note.txt", "text/html",
                    "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8));
            MvcResult txtRes = mockMvc.perform(multipart("/api/loadsim/survey/files/upload")
                            .file(spoofedTxt)
                            .param("projectId", String.valueOf(pid))
                            .param("sectionCode", "OTHER")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.contentType").value("application/octet-stream"))
                    .andReturn();
            long txtFileId = objectMapper.readTree(txtRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .path("data").path("fileId").asLong();

            MvcResult dlRes = mockMvc.perform(get("/api/loadsim/survey/files/" + txtFileId + "/content")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox"))
                    .andExpect(content().contentType(MediaType.APPLICATION_OCTET_STREAM))
                    .andReturn();
            String disp = dlRes.getResponse().getHeader("Content-Disposition");
            Assertions.assertNotNull(disp);
            Assertions.assertTrue(disp.startsWith("attachment"), "非图片/PDF 附件必须强制 attachment 下载，实际: " + disp);

            // 2. 伪装成 .png 的 HTML 文件因魔数不匹配被拒绝
            MockMultipartFile fakePng = new MockMultipartFile(
                    "file", "fake.png", "image/png",
                    "<html><script>alert(2)</script></html>".getBytes(StandardCharsets.UTF_8));
            mockMvc.perform(multipart("/api/loadsim/survey/files/upload")
                            .file(fakePng)
                            .param("projectId", String.valueOf(pid))
                            .param("sectionCode", "GENERAL")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500));

            // 3. 合法 PNG 魔数允许 inline 预览并带安全头
            byte[] validPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 1};
            MockMultipartFile realPng = new MockMultipartFile("file", "real.png", "text/html", validPng);
            MvcResult pngRes = mockMvc.perform(multipart("/api/loadsim/survey/files/upload")
                            .file(realPng)
                            .param("projectId", String.valueOf(pid))
                            .param("sectionCode", "GENERAL")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.contentType").value("image/png"))
                    .andReturn();
            long pngFileId = objectMapper.readTree(pngRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .path("data").path("fileId").asLong();

            MvcResult pngDl = mockMvc.perform(get("/api/loadsim/survey/files/" + pngFileId + "/content")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox"))
                    .andExpect(content().contentType(MediaType.IMAGE_PNG))
                    .andReturn();
            Assertions.assertTrue(pngDl.getResponse().getHeader("Content-Disposition").startsWith("inline"));
        } finally {
            projectService.deleteProject(pid);
        }
    }

    @Test
    public void testClearProjectAndGroupLocationPersistsNullCoordinates() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        String suffix = String.valueOf(System.currentTimeMillis() % 100000);

        LoadProject grp = new LoadProject();
        grp.setProjectCode("CLR-GRP-" + suffix);
        grp.setProjectName("清空位置测试分组");
        grp.setNodeType(LoadProject.NODE_TYPE_GROUP);
        grp.setProvinceName("内蒙古自治区");
        grp.setCityName("巴彦淖尔市");
        grp.setDistrictName("乌拉特后旗");
        grp.setLocationAddress("乌拉特后旗中心");
        grp.setLongitude(107.0714);
        grp.setLatitude(41.0846);
        Long grpId = projectService.createProject(grp).getProjectId();
        Long childId = null;
        try {
            // 1. 新建子项目显式 clearLocation=true 时，不继承父分组坐标
            Map<String, Object> createReq = new LinkedHashMap<>();
            createReq.put("parentId", grpId);
            createReq.put("nodeType", "PROJECT");
            createReq.put("projectCode", "CLR-CHILD-" + suffix);
            createReq.put("projectName", "不继承位置子项目");
            createReq.put("clearLocation", true);
            MvcResult createRes = mockMvc.perform(post("/api/loadsim/project/create")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(createReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andReturn();
            childId = objectMapper.readTree(createRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .path("data").path("projectId").asLong();
            LoadProject createdChild = projectService.getProject(childId);
            Assertions.assertNull(createdChild.getLongitude(), "clearLocation=true 创建子项目时不应继承父分组经度");
            Assertions.assertNull(createdChild.getLatitude(), "clearLocation=true 创建子项目时不应继承父分组纬度");

            // 2. 先赋予坐标，再通过 clearLocation=true 清空并验证库中确实置 NULL
            Map<String, Object> setLocReq = new LinkedHashMap<>();
            setLocReq.put("projectId", childId);
            setLocReq.put("provinceName", "内蒙古自治区");
            setLocReq.put("longitude", 107.1234);
            setLocReq.put("latitude", 41.2345);
            mockMvc.perform(put("/api/loadsim/project/update")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(setLocReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
            Assertions.assertEquals(107.1234, projectService.getProject(childId).getLongitude(), 0.0001);

            Map<String, Object> clearLocReq = new LinkedHashMap<>();
            clearLocReq.put("projectId", childId);
            clearLocReq.put("clearLocation", true);
            mockMvc.perform(put("/api/loadsim/project/update")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(clearLocReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
            LoadProject afterClear = projectService.getProject(childId);
            Assertions.assertNull(afterClear.getLongitude(), "清空位置后经度必须落库为 NULL");
            Assertions.assertNull(afterClear.getLatitude(), "清空位置后纬度必须落库为 NULL");
            Assertions.assertEquals("", afterClear.getProvinceName());

            // 3. 分组共享配置 clearLocation=true 同步清空分组节点经纬度
            Map<String, Object> grpCfgReq = new LinkedHashMap<>();
            Map<String, Object> inner = new LinkedHashMap<>();
            inner.put("clearLocation", true);
            inner.put("regionName", "测试区");
            grpCfgReq.put("config", inner);
            mockMvc.perform(post("/api/loadsim/project/" + grpId + "/group-config")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(grpCfgReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
            LoadProject grpAfter = projectService.getProject(grpId);
            Assertions.assertNull(grpAfter.getLongitude(), "分组共享配置清空位置后经度应为 NULL");
            Assertions.assertNull(grpAfter.getLatitude(), "分组共享配置清空位置后纬度应为 NULL");
        } finally {
            if (childId != null) projectService.deleteProject(childId);
            projectService.deleteProject(grpId);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testHomeOverviewAnnualLoadKwhNotDividedBy1000() {
        LoadProject proj = new LoadProject();
        proj.setProjectCode("HOME-KWH-" + (System.currentTimeMillis() % 100000));
        proj.setProjectName("首页负荷单位测试项目");
        proj.setNodeType(LoadProject.NODE_TYPE_PROJECT);
        proj.setLongitude(107.0714);
        proj.setLatitude(41.0846);
        Long pid = projectService.createProject(proj).getProjectId();

        try {
            LoadSimTask task = new LoadSimTask();
            task.setProjectId(pid);
            task.setTaskName("测试8760负荷");
            task.setSimYear(2026);
            task.setAlgorithmCode("STL_FOURIER_AR");
            task.setTotalActiveEnergy(new BigDecimal("123456.78"));
            task.setPeakActivePower(new BigDecimal("45.6"));
            task.setTotalHours(8760);
            task.setCreateTime(new Date());
            task.setDelFlag("0");
            simTaskMapper.insert(task);

            Map<String, Object> overview = homeOverviewService.getHomeOverview();
            Map<String, Map<String, Object>> metricsByPid = (Map<String, Map<String, Object>>) overview.get("projectMetrics");
            Map<String, Object> matched = metricsByPid != null ? metricsByPid.get(String.valueOf(pid)) : null;
            Assertions.assertNotNull(matched);
            Assertions.assertEquals(123456.78, ((Number) matched.get("annualLoadKwh")).doubleValue(), 0.01,
                    "无光储测算项目的兜底年用电负荷应保持 kWh 原值，不得误除以 1000");
        } finally {
            projectService.deleteProject(pid);
        }
    }

    @Test
    public void testCrossYearWinterVacationAndMarkDateRangeCap() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        LoadProject proj = new LoadProject();
        proj.setProjectCode("VAC-PROJ-" + (System.currentTimeMillis() % 100000));
        proj.setProjectName("跨年寒假测试学校");
        proj.setNodeType(LoadProject.NODE_TYPE_PROJECT);
        proj.setSceneType("SCHOOL");
        Long pid = projectService.createProject(proj).getProjectId();

        try {
            Map<String, Object> saveBody = new LinkedHashMap<>();
            saveBody.put("projectId", pid);
            saveBody.put("templateType", "SCHOOL");
            Map<String, Object> surveyData = new LinkedHashMap<>();
            Map<String, Object> general = new LinkedHashMap<>();
            general.put("unitName", "跨年寒假实验中学");
            general.put("winterVacationStart", "12-25");
            general.put("winterVacationEnd", "02-20");
            surveyData.put("general", general);
            saveBody.put("surveyData", surveyData);

            mockMvc.perform(post("/api/loadsim/survey/save")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(saveBody)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.surveyData.general.winterVacationStart").value("12-25"))
                    .andExpect(jsonPath("$.data.surveyData.general.winterVacationEnd").value("02-20"));

            mockMvc.perform(post("/api/loadsim/survey/sync-project")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"projectId\":" + pid + ",\"year\":2026,\"syncVacations\":true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.vacationDaysSynced").value(58));

            Map<LocalDate, String> cal2026 = calendarService.ensureAndGetYearCalendarMap(pid, 2026);
            Map<LocalDate, String> cal2027 = calendarService.ensureAndGetYearCalendarMap(pid, 2027);
            Assertions.assertEquals("VACATION", cal2026.get(LocalDate.of(2026, 12, 25)));
            Assertions.assertEquals("VACATION", cal2027.get(LocalDate.of(2027, 2, 20)));

            // 超出 366 天应抛出参数异常
            Assertions.assertThrows(IllegalArgumentException.class, () ->
                    calendarService.markDateRange(pid, LocalDate.of(2025, 1, 1), LocalDate.of(2027, 1, 1), "VACATION", "超长"));
        } finally {
            projectService.deleteProject(pid);
        }
    }

    @Test
    public void testSpreadsheetFormulaNeutralizationAndMergedRegionDosProtection() throws Exception {
        Assertions.assertEquals("'=CMD|' /C calc'!A0", SurveyExcelCsvService.sanitizeSpreadsheetCell("=CMD|' /C calc'!A0"));
        Assertions.assertEquals("'+SUM(1,2)", SurveyExcelCsvService.sanitizeSpreadsheetCell("+SUM(1,2)"));
        Assertions.assertEquals("'@SUM(1,2)", SurveyExcelCsvService.sanitizeSpreadsheetCell("@SUM(1,2)"));
        Assertions.assertEquals("'-cmd", SurveyExcelCsvService.sanitizeSpreadsheetCell("-cmd"));
        Assertions.assertEquals("-12.5", SurveyExcelCsvService.sanitizeSpreadsheetCell("-12.5"));

        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        LoadProject proj = new LoadProject();
        proj.setProjectCode("XLSX-DOS-" + (System.currentTimeMillis() % 100000));
        proj.setProjectName("导入安全测试项目");
        proj.setNodeType(LoadProject.NODE_TYPE_PROJECT);
        Long pid = projectService.createProject(proj).getProjectId();

        try {
            // 构造含超长合并区域 (0..1000000) 的恶意 Excel，验证不发生 OOM 且能正常截断解析
            byte[] bombXlsx;
            try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                Sheet s = wb.createSheet("Sheet1");
                s.createRow(0).createCell(0).setCellValue("学校能源费用托管项目调研收资表");
                s.createRow(1).createCell(0).setCellValue("综合信息");
                s.getRow(1).createCell(1).setCellValue("单位名称");
                s.getRow(1).createCell(2).setCellValue("安全中学");
                s.addMergedRegion(new CellRangeAddress(5, 1000000, 0, 3));
                wb.write(bos);
                bombXlsx = bos.toByteArray();
            }

            MockMultipartFile bombFile = new MockMultipartFile(
                    "file", "bomb.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bombXlsx);
            mockMvc.perform(multipart("/api/loadsim/survey/import")
                            .file(bombFile)
                            .param("projectId", String.valueOf(pid))
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.survey.surveyData.general.unitName").value("安全中学"));

            // 非允许扩展名应拒绝
            MockMultipartFile badExt = new MockMultipartFile("file", "payload.exe", "application/octet-stream", new byte[]{1, 2, 3});
            mockMvc.perform(multipart("/api/loadsim/survey/import")
                            .file(badExt)
                            .param("projectId", String.valueOf(pid))
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500));
        } finally {
            projectService.deleteProject(pid);
        }
    }

    @Test
    public void testMapSecretsMaskingAndRbacAlignment() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis() % 100000);
        SysRole mapViewRole = null;
        SysUser mapViewUser = null;
        SysRole homeOnlyRole = null;
        SysUser homeOnlyUser = null;
        SysRole retrofitOnlyRole = null;
        SysUser retrofitOnlyUser = null;
        SysUser auditorUser = null;

        try {
            mapConfigService.saveAmapConfig("amap_secret_key_123456", "amap_sec_code_654321", true, "测试", "admin");
            mapConfigService.saveTiandituConfig("tdt_secret_tk_987654", true, "测试", "admin");

            // 1. 仅 ops:map:view 用户不能读取明文密钥
            mapViewRole = new SysRole();
            mapViewRole.setRoleKey("mv_only_" + suffix);
            mapViewRole.setRoleName("仅查看地图");
            mapViewRole.setStatus("0");
            menuService.saveRoleWithMenus(mapViewRole, Arrays.asList(6000L, 6001L));
            mapViewUser = userService.createUser("mv_u_" + suffix, "仅看图", "123456", mapViewRole.getRoleKey(), "");
            String mvToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(mapViewUser.getUsername()));

            mockMvc.perform(get("/api/ops/map/config").header("Authorization", "Bearer " + mvToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.hasKey").value(true))
                    .andExpect(jsonPath("$.data.amapKey").value(""))
                    .andExpect(jsonPath("$.data.amapSecurityCode").value(""));

            mockMvc.perform(get("/api/ops/map/tianditu").header("Authorization", "Bearer " + mvToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.hasKey").value(true))
                    .andExpect(jsonPath("$.data.tiandituTk").value(""));

            // 2. auditor 无 GIS/项目权限，/runtime-config 不下发明文高德密钥
            auditorUser = userService.createUser("aud_u_" + suffix, "审计员", "123456", "auditor", "");
            String auditorToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(auditorUser.getUsername()));
            mockMvc.perform(get("/api/ops/map/runtime-config").header("Authorization", "Bearer " + auditorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.amapKey").value(""))
                    .andExpect(jsonPath("$.data.amapSecurityCode").value(""));

            // 3. 仅 loadsim:home:view 角色可正常读取 /api/loadsim/project/list 渲染地图标点
            homeOnlyRole = new SysRole();
            homeOnlyRole.setRoleKey("home_only_" + suffix);
            homeOnlyRole.setRoleName("仅大屏首页");
            homeOnlyRole.setStatus("0");
            menuService.saveRoleWithMenus(homeOnlyRole, Collections.singletonList(900L));
            homeOnlyUser = userService.createUser("home_u_" + suffix, "首页员", "123456", homeOnlyRole.getRoleKey(), "");
            String homeToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(homeOnlyUser.getUsername()));
            mockMvc.perform(get("/api/loadsim/project/list").header("Authorization", "Bearer " + homeToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            // 4. 仅 loadsim:retrofit:view 角色可读取 /api/loadsim/survey/detail 展示改造基线
            retrofitOnlyRole = new SysRole();
            retrofitOnlyRole.setRoleKey("ret_only_" + suffix);
            retrofitOnlyRole.setRoleName("仅专项改造");
            retrofitOnlyRole.setStatus("0");
            menuService.saveRoleWithMenus(retrofitOnlyRole, Arrays.asList(7000L, 7001L));
            retrofitOnlyUser = userService.createUser("ret_u_" + suffix, "改造员", "123456", retrofitOnlyRole.getRoleKey(), "");
            String retToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(retrofitOnlyUser.getUsername()));
            List<LoadProject> leaves = projectService.listProjects().stream()
                    .filter(p -> !p.isGroupNode()).collect(Collectors.toList());
            if (!leaves.isEmpty()) {
                mockMvc.perform(get("/api/loadsim/survey/detail")
                                .param("projectId", String.valueOf(leaves.get(0).getProjectId()))
                                .header("Authorization", "Bearer " + retToken))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(200));
            }
        } finally {
            if (mapViewUser != null) userService.deleteUser(mapViewUser.getUserId());
            if (mapViewRole != null) menuService.deleteRole(mapViewRole.getRoleId());
            if (homeOnlyUser != null) userService.deleteUser(homeOnlyUser.getUserId());
            if (homeOnlyRole != null) menuService.deleteRole(homeOnlyRole.getRoleId());
            if (retrofitOnlyUser != null) userService.deleteUser(retrofitOnlyUser.getUserId());
            if (retrofitOnlyRole != null) menuService.deleteRole(retrofitOnlyRole.getRoleId());
            if (auditorUser != null) userService.deleteUser(auditorUser.getUserId());
            jdbcTemplate.update("DELETE FROM sys_map_config WHERE provider IN ('AMAP', 'TIANDITU')");
        }
    }
}
