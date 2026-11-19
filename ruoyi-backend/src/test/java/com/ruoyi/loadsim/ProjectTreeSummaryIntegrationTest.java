package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.SimulationRequestDto;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.loadsim.service.LoadSimulationService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysUserService;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 项目树级结构、分层合并统计、总表导出、RBAC权限与操作审计日志全链路集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class ProjectTreeSummaryIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired
    private LoadRawImportService rawImportService;

    @Autowired
    private LoadSimulationService simulationService;

    @Autowired
    private SysMenuService menuService;

    @Autowired
    private SysUserService userService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    public void testProjectTreeHierarchyMoveBatchMoveCycleAndDeleteProtection() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        // 1. 创建区域根分组 + 子分组 + 两个叶子项目
        LoadProject rootArea = new LoadProject();
        rootArea.setProjectCode("AREA-WL-" + suffix);
        rootArea.setProjectName("乌拉特后旗测试区_" + suffix);
        rootArea.setNodeType(LoadProject.NODE_TYPE_GROUP);
        rootArea.setParentId(0L);
        rootArea.setOrderNum(1);
        Long rootId = projectService.createProject(rootArea).getProjectId();

        LoadProject schoolGroup = new LoadProject();
        schoolGroup.setProjectCode("GRP-SCH-" + suffix);
        schoolGroup.setProjectName("教育系统_" + suffix);
        schoolGroup.setNodeType(LoadProject.NODE_TYPE_GROUP);
        schoolGroup.setParentId(rootId);
        schoolGroup.setOrderNum(1);
        Long schoolGrpId = projectService.createProject(schoolGroup).getProjectId();

        LoadProject govGroup = new LoadProject();
        govGroup.setProjectCode("GRP-GOV-" + suffix);
        govGroup.setProjectName("党政机关_" + suffix);
        govGroup.setNodeType(LoadProject.NODE_TYPE_GROUP);
        govGroup.setParentId(rootId);
        govGroup.setOrderNum(2);
        Long govGrpId = projectService.createProject(govGroup).getProjectId();

        LoadProject p1 = new LoadProject();
        p1.setProjectCode("SCH-1-" + suffix);
        p1.setProjectName("第一中学_" + suffix);
        p1.setParentId(rootId);
        Long p1Id = projectService.createProject(p1).getProjectId();

        LoadProject p2 = new LoadProject();
        p2.setProjectCode("SCH-2-" + suffix);
        p2.setProjectName("第二中学_" + suffix);
        p2.setParentId(rootId);
        Long p2Id = projectService.createProject(p2).getProjectId();

        // 2. 验证 ancestors 路径（ancestors 为父链祖辈路径，不含节点自身）
        Assertions.assertEquals("0," + rootId, projectService.getProject(schoolGrpId).getAncestors());
        Assertions.assertEquals("0," + rootId, projectService.getProject(p1Id).getAncestors());

        // 3. 批量归属移动到 schoolGroup 下，验证 ancestors 自动更新
        Map<String, Object> batchMoveReq = new LinkedHashMap<>();
        batchMoveReq.put("projectIds", Arrays.asList(p1Id, p2Id));
        batchMoveReq.put("targetParentId", schoolGrpId);
        mockMvc.perform(put("/api/loadsim/project/batch-move")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(batchMoveReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(2));

        Assertions.assertEquals(schoolGrpId, projectService.getProject(p1Id).getParentId());
        Assertions.assertEquals("0," + rootId + "," + schoolGrpId, projectService.getProject(p1Id).getAncestors());

        // 4. 移动子分组 schoolGroup 到 govGroup 下，验证下属子孙 p1/p2 的 ancestors 级联更新
        Map<String, Object> moveGrpReq = new LinkedHashMap<>();
        moveGrpReq.put("projectId", schoolGrpId);
        moveGrpReq.put("targetParentId", govGrpId);
        moveGrpReq.put("orderNum", 5);
        mockMvc.perform(put("/api/loadsim/project/move")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(moveGrpReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        Assertions.assertEquals("0," + rootId + "," + govGrpId + "," + schoolGrpId,
                projectService.getProject(p1Id).getAncestors());

        // 5. 防止循环引用：将 govGroup 移动到其下属 p1 下面必须被拒绝
        Map<String, Object> cycleReq = new LinkedHashMap<>();
        cycleReq.put("projectId", govGrpId);
        cycleReq.put("targetParentId", p1Id);
        mockMvc.perform(put("/api/loadsim/project/move")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(cycleReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        // 6. 非空父节点禁止直接删除
        mockMvc.perform(delete("/api/loadsim/project/" + schoolGrpId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        // 7. 通过 /tree 接口查看结构树
        mockMvc.perform(get("/api/loadsim/project/tree")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 8. 依次从叶到根逻辑删除清理
        projectService.deleteProject(p1Id);
        projectService.deleteProject(p2Id);
        projectService.deleteProject(schoolGrpId);
        projectService.deleteProject(govGrpId);
        projectService.deleteProject(rootId);

        Integer deletedCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM load_project WHERE project_id IN (?, ?, ?, ?, ?) AND del_flag = '2'",
                Integer.class, p1Id, p2Id, schoolGrpId, govGrpId, rootId);
        Assertions.assertEquals(5, deletedCnt);
    }

    @Test
    public void testTreeSummaryAggregationWeightedRatesAndMasterExcelExport() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        // 构造树：根分组 -> (子分组A[项目1, 项目2] + 项目3[仅配置未测算])
        LoadProject root = new LoadProject();
        root.setProjectCode("SUM-ROOT-" + suffix);
        root.setProjectName("乌拉特后旗汇总测试_" + suffix);
        root.setNodeType(LoadProject.NODE_TYPE_GROUP);
        root.setParentId(0L);
        Long rootId = projectService.createProject(root).getProjectId();

        LoadProject grpA = new LoadProject();
        grpA.setProjectCode("SUM-GRPA-" + suffix);
        grpA.setProjectName("学校板块_" + suffix);
        grpA.setNodeType(LoadProject.NODE_TYPE_GROUP);
        grpA.setParentId(rootId);
        Long grpAId = projectService.createProject(grpA).getProjectId();

        LoadProject proj1 = new LoadProject();
        proj1.setProjectCode("SUM-P1-" + suffix);
        proj1.setProjectName("第一小学_" + suffix);
        proj1.setParentId(grpAId);
        Long pid1 = projectService.createProject(proj1).getProjectId();

        LoadProject proj2 = new LoadProject();
        proj2.setProjectCode("SUM-P2-" + suffix);
        proj2.setProjectName("第二小学_" + suffix);
        proj2.setParentId(grpAId);
        Long pid2 = projectService.createProject(proj2).getProjectId();

        LoadProject proj3 = new LoadProject();
        proj3.setProjectCode("SUM-P3-" + suffix);
        proj3.setProjectName("林草大楼(待补算)_" + suffix);
        proj3.setParentId(rootId);
        Long pid3 = projectService.createProject(proj3).getProjectId();

        // 写入项目1：PV=100kWp，发电=1000kWh，直供=800kWh (80%)，弃光=200kWh (20%)，总负荷=1200kWh，光伏收益=500元，屋面=110kW
        savePvConfigAndResult(pid1, 2026, 100.0, 50.0, 630.0, 1200.0, 1000.0, 800.0, 200.0, 500.0, 120.0, 480.0);
        saveRooftopConfigAndResult(pid1, 2026, 120.0, 110.0, 180, 169);

        // 写入项目2：PV=300kWp，发电=3000kWh，直供=1200kWh (40%)，弃光=1800kWh (60%)，总负荷=1500kWh，光伏收益=900元
        // 加权自用率应为 (800+1200)/(1000+3000) = 2000/4000 = 50.00%（而非简单平均 (80+40)/2 = 60%！）
        savePvConfigAndResult(pid2, 2026, 300.0, 0.0, 1000.0, 1500.0, 3000.0, 1200.0, 1800.0, 900.0, 0.0, 850.0);
        saveRooftopConfigAndResult(pid2, 2026, 320.0, 300.0, 500, 460);

        // 写入项目3：仅保存配置，result 为 null（用于验证未测算状态与补算功能）
        Map<String, Object> p3Form = new LinkedHashMap<>();
        p3Form.put("projectId", pid3);
        p3Form.put("simYear", 2026);
        p3Form.put("pvInstalledCap", 50.0);
        p3Form.put("essMaxCapacity", 0.0);
        p3Form.put("transformerPower", 400.0);
        p3Form.put("baseLoadSource", Collections.singletonMap("sourceMode", "BUILTIN_STRATEGY"));
        p3Form.put("heatPumpSource", Collections.singletonMap("sourceMode", "PENDING_ZERO"));
        p3Form.put("pvBaselineSource", Collections.singletonMap("sourceMode", "BUILTIN_STRATEGY"));
        Map<String, Object> p3Cfg = new LinkedHashMap<>();
        p3Cfg.put("form", p3Form);
        p3Cfg.put("pvModules", Collections.singletonMap("canteen", 80));
        moduleConfigService.savePayload(pid3, "PV_STORAGE", p3Cfg, null, "admin");

        // 为项目1导入一份基础负荷并生成 8760 模拟任务
        StringBuilder csv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            csv.append(String.format("2026-07-21,表计采样,%02d:00,100.0,10.0\n", h));
        }
        rawImportService.importCsvText(pid1, csv.toString(), "p1.csv", "M1", "测试");
        SimulationRequestDto simReq = new SimulationRequestDto();
        simReq.setProjectId(pid1);
        simReq.setSimYear(2026);
        simulationService.generate8760Simulation(simReq);

        // 1. 查询树级汇总统计（不补算）
        MvcResult sumRes = mockMvc.perform(get("/api/loadsim/project/tree-summary")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(rootId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();

        JsonNode data = objectMapper.readTree(sumRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        JsonNode rootRollup = data.path("rootSummary").path("rollup");
        Assertions.assertEquals(3, rootRollup.path("projectCount").asInt());
        Assertions.assertEquals(2, rootRollup.path("pvCalculatedCount").asInt());
        Assertions.assertEquals(3, rootRollup.path("pvConfiguredCount").asInt());
        Assertions.assertEquals(2, rootRollup.path("rooftopCalculatedCount").asInt());
        Assertions.assertEquals(1, rootRollup.path("simTaskProjectCount").asInt());

        // 验证核心数值与加权自用率/弃光率
        Assertions.assertEquals(450.0, rootRollup.path("pvInstalledCapKw").asDouble(), 0.01); // 100 + 300 + 50
        Assertions.assertEquals(50.0, rootRollup.path("essMaxCapacityKwh").asDouble(), 0.01);
        Assertions.assertEquals(2030.0, rootRollup.path("transformerPowerKw").asDouble(), 0.01);
        Assertions.assertEquals(2700.0, rootRollup.path("totalLoadKwh").asDouble(), 0.01);
        Assertions.assertEquals(4000.0, rootRollup.path("totalPvGenKwh").asDouble(), 0.01);
        Assertions.assertEquals(2000.0, rootRollup.path("totalPvDirectKwh").asDouble(), 0.01);
        Assertions.assertEquals(50.0, rootRollup.path("pvSelfUseRate").asDouble(), 0.01);
        Assertions.assertEquals(50.0, rootRollup.path("pvCurtailmentRate").asDouble(), 0.01);
        Assertions.assertEquals(1400.0, rootRollup.path("totalPvRevenueYuan").asDouble(), 0.01);
        Assertions.assertEquals(120.0, rootRollup.path("totalEssRevenueYuan").asDouble(), 0.01);
        Assertions.assertEquals(1520.0, rootRollup.path("totalCombinedRevenueYuan").asDouble(), 0.01);
        Assertions.assertEquals(410.0, rootRollup.path("roofRecommendedCapacityKw").asDouble(), 0.01);

        // 验证月度合并与24h典型日合并
        Assertions.assertEquals(12, data.path("monthlyMerged").size());
        Assertions.assertEquals(4000.0, data.path("monthlyMerged").get(0).path("pvGenKwh").asDouble(), 0.01);
        Assertions.assertEquals(24, data.path("typicalDay24hMerged").size());
        Assertions.assertEquals(50.0, data.path("typicalDay24hMerged").get(12).path("pvPowerKw").asDouble(), 0.01);

        // 2. 验证按子项目勾选过滤（仅选 pid1）
        MvcResult filteredRes = mockMvc.perform(get("/api/loadsim/project/tree-summary")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(rootId))
                        .param("selectedProjectIds", String.valueOf(pid1)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode filteredRollup = objectMapper.readTree(filteredRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("rootSummary").path("rollup");
        Assertions.assertEquals(1, filteredRollup.path("projectCount").asInt());
        Assertions.assertEquals(1000.0, filteredRollup.path("totalPvGenKwh").asDouble(), 0.01);
        Assertions.assertEquals(80.0, filteredRollup.path("pvSelfUseRate").asDouble(), 0.01);

        // 3. 验证导出树级汇总总表 Excel（含 8760 逐时合并 Sheet）
        Map<String, Object> exportBody = new LinkedHashMap<>();
        exportBody.put("projectId", rootId);
        exportBody.put("includeHourly8760", true);
        MvcResult exportRes = mockMvc.perform(post("/api/loadsim/project/tree-summary/export")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(exportBody)))
                .andExpect(status().isOk())
                .andReturn();

        byte[] xlsxBytes = exportRes.getResponse().getContentAsByteArray();
        Assertions.assertTrue(xlsxBytes.length > 5000);
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
            Assertions.assertNotNull(wb.getSheet("树级汇总与项目明细总表"));
            Assertions.assertNotNull(wb.getSheet("光伏测算合并汇总表"));
            Assertions.assertNotNull(wb.getSheet("12个月合并统计表"));
            Assertions.assertNotNull(wb.getSheet("24小时典型日合并曲线"));
            Assertions.assertNotNull(wb.getSheet("365天逐日合并统计"));
            Assertions.assertNotNull(wb.getSheet("分组小计对比表"));
            Sheet hourlySheet = wb.getSheet("8760逐时合并明细");
            Assertions.assertNotNull(hourlySheet);
            Assertions.assertEquals(8761, hourlySheet.getPhysicalNumberOfRows());

            Sheet pvCombinedSheet = wb.getSheet("光伏测算合并汇总表");
            Row grandTotalRow = pvCombinedSheet.getRow(pvCombinedSheet.getLastRowNum());
            Assertions.assertEquals("总计", grandTotalRow.getCell(0).getStringCellValue());
            Assertions.assertEquals(450.0, grandTotalRow.getCell(6).getNumericCellValue(), 0.01);
            Assertions.assertEquals(4000.0, grandTotalRow.getCell(10).getNumericCellValue(), 0.01);
            Assertions.assertEquals(50.0, grandTotalRow.getCell(12).getNumericCellValue(), 0.01);
            Assertions.assertEquals(1520.0, grandTotalRow.getCell(18).getNumericCellValue(), 0.01);
        }

        // 4. 执行“补算缺失光储并统计” (recalcMissing=true)，校验项目3自动完成计算
        Map<String, Object> execBody = new LinkedHashMap<>();
        execBody.put("projectId", rootId);
        execBody.put("recalcMissing", true);
        MvcResult execRes = mockMvc.perform(post("/api/loadsim/project/tree-summary/execute")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(execBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();

        JsonNode afterExecRollup = objectMapper.readTree(execRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("rootSummary").path("rollup");
        Assertions.assertEquals(3, afterExecRollup.path("pvCalculatedCount").asInt());
        Assertions.assertTrue(afterExecRollup.path("totalPvGenKwh").asDouble() > 4000.0);

        // 清理测试节点
        projectService.deleteProject(pid1);
        projectService.deleteProject(pid2);
        projectService.deleteProject(grpAId);
        projectService.deleteProject(pid3);
        projectService.deleteProject(rootId);
    }

    @Test
    public void testTreeSummaryRbacPermissionsAndAuditLogging() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());

        LoadProject root = new LoadProject();
        root.setProjectCode("RBAC-ROOT-" + suffix);
        root.setProjectName("权限日志测试旗_" + suffix);
        root.setNodeType(LoadProject.NODE_TYPE_GROUP);
        Long rootId = projectService.createProject(root).getProjectId();

        LoadProject child = new LoadProject();
        child.setProjectCode("RBAC-CH-" + suffix);
        child.setProjectName("权限测试子项目_" + suffix);
        child.setParentId(rootId);
        Long childId = projectService.createProject(child).getProjectId();

        // 角色A：仅有树级统计查看权 (2000, 2001, 2009)，无导出(20091)、无编辑(20012)、无补算执行(20071)
        SysRole summaryOnlyRole = new SysRole();
        summaryOnlyRole.setRoleKey("sum_only_" + suffix);
        summaryOnlyRole.setRoleName("仅统计只读员");
        menuService.saveRoleWithMenus(summaryOnlyRole, Arrays.asList(2000L, 2001L, 2009L));
        SysUser sumUser = userService.createUser("sum_u_" + suffix, "统计只读", "123456", summaryOnlyRole.getRoleKey(), "");
        String sumToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(sumUser.getUsername()));

        // 角色B：仅有项目列表(2001)，连统计查看(2009)都没有
        SysRole listOnlyRole = new SysRole();
        listOnlyRole.setRoleKey("list_only_" + suffix);
        listOnlyRole.setRoleName("基础列表员");
        menuService.saveRoleWithMenus(listOnlyRole, Arrays.asList(2000L, 2001L));
        SysUser listUser = userService.createUser("list_u_" + suffix, "列表员", "123456", listOnlyRole.getRoleKey(), "");
        String listToken = jwtTokenService.createToken(userService.loadLoginUserByUsername(listUser.getUsername()));

        // 未登录访问应返回 401
        mockMvc.perform(get("/api/loadsim/project/tree")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/loadsim/project/tree-summary")).andExpect(status().isUnauthorized());

        // 角色B 访问 tree-summary 必须 403
        mockMvc.perform(get("/api/loadsim/project/tree-summary")
                        .header("Authorization", "Bearer " + listToken)
                        .param("projectId", String.valueOf(rootId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 角色A 可以查询和执行普通汇总统计
        mockMvc.perform(get("/api/loadsim/project/tree-summary")
                        .header("Authorization", "Bearer " + sumToken)
                        .param("projectId", String.valueOf(rootId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(post("/api/loadsim/project/tree-summary/execute")
                        .header("Authorization", "Bearer " + sumToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"projectId\":%d,\"recalcMissing\":false}", rootId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 角色A 尝试补算(recalcMissing=true)、导出总表、移动节点均必须被 403 拦截
        mockMvc.perform(post("/api/loadsim/project/tree-summary/execute")
                        .header("Authorization", "Bearer " + sumToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"projectId\":%d,\"recalcMissing\":true}", rootId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(get("/api/loadsim/project/tree-summary/export")
                        .header("Authorization", "Bearer " + sumToken)
                        .param("projectId", String.valueOf(rootId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(put("/api/loadsim/project/move")
                        .header("Authorization", "Bearer " + sumToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"projectId\":%d,\"targetParentId\":0}", childId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 具备完整权限的 admin 执行移动与导出
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        mockMvc.perform(put("/api/loadsim/project/batch-move")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"projectIds\":[%d],\"targetParentId\":%d}", childId, rootId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/loadsim/project/tree-summary/export")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(rootId)))
                .andExpect(status().isOk());

        // 校验审计日志 sys_oper_log 完整记录了 EXECUTE、EXPORT、UPDATE 以及 403 权限拦截（含 projectId 关联）
        Integer execLogCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE title = '项目树级统计' AND business_type = 7 AND project_id = ? AND status = 0",
                Integer.class, rootId);
        Integer exportLogCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE title = '项目树级统计' AND business_type = 5 AND project_id = ? AND status = 0",
                Integer.class, rootId);
        Integer moveLogCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE title = '负荷项目管理' AND business_type = 2 AND project_id = ? AND status = 0",
                Integer.class, rootId);
        Integer deniedLogCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE title = '权限拦截' AND oper_name = ? AND project_id = ? AND status = 1",
                Integer.class, sumUser.getUsername(), rootId);

        Assertions.assertTrue(execLogCnt != null && execLogCnt >= 1);
        Assertions.assertTrue(exportLogCnt != null && exportLogCnt >= 1);
        Assertions.assertTrue(moveLogCnt != null && moveLogCnt >= 1);
        Assertions.assertTrue(deniedLogCnt != null && deniedLogCnt >= 2);

        // 校验 sys_menu 中 2009 / 20091 已存在且默认角色 operator / viewer 已授予
        Integer menu2009 = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sys_menu WHERE menu_id IN (2009, 20091) AND del_flag = '0'", Integer.class);
        Assertions.assertEquals(2, menu2009);
        LoginUser operatorLogin = userService.loadLoginUserByUsername("operator");
        Assertions.assertTrue(operatorLogin.getPermissions().contains("loadsim:project:summary"));
        Assertions.assertTrue(operatorLogin.getPermissions().contains("loadsim:project:export"));

        // 清理
        projectService.deleteProject(childId);
        projectService.deleteProject(rootId);
        userService.deleteUser(sumUser.getUserId());
        userService.deleteUser(listUser.getUserId());
        menuService.deleteRole(summaryOnlyRole.getRoleId());
        menuService.deleteRole(listOnlyRole.getRoleId());
    }

    private void savePvConfigAndResult(
            Long projectId,
            int simYear,
            double pvCap,
            double essCap,
            double trCap,
            double totalLoad,
            double pvGen,
            double pvDirect,
            double pvCurtail,
            double pvRev,
            double essRev,
            double gridSupply) {

        Map<String, Object> form = new LinkedHashMap<>();
        form.put("projectId", projectId);
        form.put("simYear", simYear);
        form.put("pvInstalledCap", pvCap);
        form.put("essMaxCapacity", essCap);
        form.put("transformerPower", trCap);
        form.put("baseLoadSource", Collections.singletonMap("sourceMode", "BUILTIN_STRATEGY"));
        form.put("heatPumpSource", Collections.singletonMap("sourceMode", "PENDING_ZERO"));

        Map<String, Object> pvModules = new LinkedHashMap<>();
        pvModules.put("canteen", 10);
        pvModules.put("building", 20);
        pvModules.put("meeting", 5);

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("form", form);
        config.put("pvModules", pvModules);

        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("totalBaseLoadKwh", totalLoad);
        kpi.put("totalHeatPumpKwh", 0.0);
        kpi.put("totalOtherLoadKwh", 0.0);
        kpi.put("totalLoadKwh", totalLoad);
        kpi.put("totalPvGenKwh", pvGen);
        kpi.put("totalPvDirectKwh", pvDirect);
        kpi.put("pvSelfUseRate", pvGen > 0 ? pvDirect / pvGen * 100.0 : 0.0);
        kpi.put("totalPvCurtailmentKwh", pvCurtail);
        kpi.put("pvCurtailmentRate", pvGen > 0 ? pvCurtail / pvGen * 100.0 : 0.0);
        kpi.put("totalPvRevenueYuan", pvRev);
        kpi.put("totalEssRevenueYuan", essRev);
        kpi.put("totalGridSupplyKwh", gridSupply);

        Map<String, Object> m1 = new LinkedHashMap<>();
        m1.put("month", 1);
        m1.put("baseLoadKwh", totalLoad);
        m1.put("totalLoadKwh", totalLoad);
        m1.put("pvGenKwh", pvGen);
        m1.put("pvDirectKwh", pvDirect);
        m1.put("pvCurtailmentKwh", pvCurtail);
        m1.put("gridSupplyKwh", gridSupply);
        m1.put("pvRevenueYuan", pvRev);
        m1.put("essRevenueYuan", essRev);

        List<Map<String, Object>> typical = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("hourIndex", h);
            pt.put("totalLoadKw", 10.0);
            pt.put("pvPowerKw", h == 12 ? 25.0 : 0.0);
            pt.put("pvDirectKw", h == 12 ? 10.0 : 0.0);
            pt.put("gridSupplyKw", h == 12 ? 0.0 : 10.0);
            typical.add(pt);
        }

        Map<String, Object> extrap = new LinkedHashMap<>();
        extrap.put("annualExtrapolatedPvRev", pvRev);
        extrap.put("annualExtrapolatedEssRev", essRev);

        Map<String, Object> day1 = new LinkedHashMap<>();
        day1.put("date", simYear + "-01-01");
        day1.put("month", 1);
        day1.put("workdayType", "NON_WORKDAY");
        day1.put("totalLoadKwh", totalLoad / 365.0);
        day1.put("pvGenKwh", pvGen / 365.0);
        day1.put("pvRevenueYuan", pvRev / 365.0);
        day1.put("essRevenueYuan", essRev / 365.0);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("kpi", kpi);
        result.put("monthlyStats", Collections.singletonList(m1));
        result.put("typicalDay24h", typical);
        result.put("extrapolation365", extrap);
        result.put("dailyHeatmap", Collections.singletonList(day1));

        moduleConfigService.savePayload(projectId, "PV_STORAGE", config, result, "admin");
    }

    private void saveRooftopConfigAndResult(
            Long projectId, int simYear, double physKw, double recKw, int physMod, int recMod) {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("projectId", projectId);
        form.put("simYear", simYear);
        form.put("roofLengthEw", 50.0);
        form.put("roofWidthNs", 20.0);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("physicalModuleCount", physMod);
        result.put("physicalCapacityKw", physKw);
        result.put("recommendedModuleCount", recMod);
        result.put("recommendedCapacityKw", recKw);
        result.put("consumptionLimitKw", recKw);
        result.put("limitingFactorLabel", "消纳约束受限");

        moduleConfigService.savePayload(projectId, "ROOFTOP_PV", Collections.singletonMap("form", form), result, "admin");
    }

    @Test
    public void testMultiAreaPvModulesAggregationInTreeSummary() throws Exception {
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));

        LoadProject p = new LoadProject();
        p.setProjectCode("AREA-MULTI-" + System.currentTimeMillis());
        p.setProjectName("多区域组件汇总测试项目");
        p.setNodeType(LoadProject.NODE_TYPE_PROJECT);
        p.setDefaultYear(2026);
        Long pid = projectService.createProject(p).getProjectId();

        Map<String, Object> form = new LinkedHashMap<>();
        form.put("projectId", pid);
        form.put("simYear", 2026);
        form.put("pvInstalledCap", 130.0);

        List<Map<String, Object>> areas = new ArrayList<>();
        areas.add(areaItem("1号楼", 50));
        areas.add(areaItem("2号楼", 60));
        areas.add(areaItem("3号楼", 40));
        areas.add(areaItem("4号车棚", 30));
        areas.add(areaItem("5号食堂", 20));
        Map<String, Object> pvModules = new LinkedHashMap<>();
        pvModules.put("areas", areas);
        pvModules.put("kwPerModule", 0.65);

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("form", form);
        config.put("pvModules", pvModules);

        moduleConfigService.savePayload(pid, "PV_STORAGE", config, null, "admin");

        MvcResult res = mockMvc.perform(get("/api/loadsim/project/tree-summary")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();

        JsonNode rollup = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("rootSummary").path("rollup");
        Assertions.assertEquals(200, rollup.path("pvModuleCount").asInt());
    }

    private Map<String, Object> areaItem(String name, int count) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("count", count);
        return m;
    }
}
