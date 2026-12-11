package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.service.SysUserService;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 路灯前期普查建档全链路集成测试（含多二维码外链、离线幂等同步、防误删、分组汇总、功耗/故障口径、Excel/GeoJSON/KML/异步ZIP导出与级联删除）
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class StreetlightSurveyIntegrationTest {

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
    private LoadProjectService projectService;

    private String tokenFor(String username) {
        return jwtTokenService.createToken(userService.loadLoginUserByUsername(username));
    }

    @Test
    public void testFullStreetlightSurveyLifecycleSecurityCalcAndExports() throws Exception {
        String adminToken = tokenFor("admin");
        String operatorToken = tokenFor("operator");
        String viewerToken = tokenFor("viewer");
        String suffix = String.valueOf(System.currentTimeMillis());

        // 1. 构建测试分组与两个路灯子项目（验证单项目编辑 + 父级 GROUP 分组汇总）
        LoadProject group = new LoadProject();
        group.setProjectCode("SL-GRP-" + suffix);
        group.setProjectName("市辖区路灯普查总分组-" + suffix);
        group.setNodeType(LoadProject.NODE_TYPE_GROUP);
        group.setParentId(0L);
        group.setDefaultYear(2026);
        Long groupId = projectService.createProject(group).getProjectId();

        LoadProject p1 = new LoadProject();
        p1.setProjectCode("SL-P1-" + suffix);
        p1.setProjectName("城东片区路灯普查-" + suffix);
        p1.setParentId(groupId);
        p1.setSceneType("MUNICIPAL_STREETLIGHT");
        p1.setRegionName("城东片区");
        p1.setLongitude(116.397128);
        p1.setLatitude(39.916527);
        p1.setDefaultYear(2026);
        Long pid1 = projectService.createProject(p1).getProjectId();

        LoadProject p2 = new LoadProject();
        p2.setProjectCode("SL-P2-" + suffix);
        p2.setProjectName("城西片区路灯普查-" + suffix);
        p2.setParentId(groupId);
        p2.setSceneType("MUNICIPAL_STREETLIGHT");
        p2.setRegionName("城西片区");
        p2.setDefaultYear(2026);
        Long pid2 = projectService.createProject(p2).getProjectId();

        // 2. 验证菜单树包含 7100/7101/7102 且不破坏现有菜单
        MvcResult infoRes = mockMvc.perform(get("/api/auth/getInfo")
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        String infoJson = infoRes.getResponse().getContentAsString(StandardCharsets.UTF_8);
        Assertions.assertTrue(infoJson.contains("/streetlight/survey-manage"), "operator 应可见路灯普查台账菜单");
        Assertions.assertTrue(infoJson.contains("/streetlight/dashboard"), "operator 应可见路灯统计看板菜单");

        // 3. 验证 RBAC：viewer 无权创建扫码二维码
        mockMvc.perform(post("/api/loadsim/streetlight/shares/save")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid1 + ",\"shareName\":\"越权码\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 4. operator 为同一项目创建 2 个按片区区分的微信扫码二维码
        MvcResult share1Res = mockMvc.perform(post("/api/loadsim/streetlight/shares/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid1 + ",\"shareName\":\"城东一队普查码\",\"defaultDistrict\":\"城东一区\",\"expireDays\":30,\"allowUpload\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode share1Node = objectMapper.readTree(share1Res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        Long share1Id = share1Node.path("shareId").asLong();
        String token1 = share1Node.path("shareToken").asText();
        Assertions.assertFalse(token1.isEmpty());

        mockMvc.perform(post("/api/loadsim/streetlight/shares/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid1 + ",\"shareName\":\"城东二队普查码\",\"defaultDistrict\":\"城东二区\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(get("/api/loadsim/streetlight/shares")
                        .param("projectId", String.valueOf(pid1))
                        .header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        // 5. 微信扫码公开引导接口（匿名访问无需 JWT）
        mockMvc.perform(get("/api/public/streetlight-share/" + token1 + "/bootstrap"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.project.projectId").value(pid1))
                .andExpect(jsonPath("$.data.share.defaultDistrict").value("城东一区"));

        // 6. 公开端离线拓扑批量幂等同步（配电箱 -> 路段 -> 4种典型灯杆）
        String cabUuid = UUID.randomUUID().toString();
        String roadUuid = UUID.randomUUID().toString();
        String poleHpsUuid = UUID.randomUUID().toString();
        String poleLedSampleUuid = UUID.randomUUID().toString();
        String poleBoundaryUuid = UUID.randomUUID().toString();
        String poleSolarUuid = UUID.randomUUID().toString();

        Map<String, Object> syncPayload = new LinkedHashMap<>();
        syncPayload.put("surveyorName", "张普查");
        syncPayload.put("deviceId", "dev-device-A");

        Map<String, Object> cab = new LinkedHashMap<>();
        cab.put("clientUuid", cabUuid);
        cab.put("tempCode", "CAB-001");
        cab.put("roadName", "人民大道与中山路口");
        cab.put("phaseType", "3P");
        cab.put("mainBreakerAmp", 160);
        cab.put("loopCount", 6);
        cab.put("signalLevel", 1);
        cab.put("spaceStatus", "NEED_EXT");
        cab.put("hasMixedLoad", 1);
        cab.put("mixedLoadTypesJson", "[\"MONITOR\",\"BILLBOARD\"]");
        cab.put("estLampCount", 50); // 故意与实采产生 >20% 偏差，验证箱杆预警
        cab.put("longitude", 116.397200);
        cab.put("latitude", 39.916600);
        syncPayload.put("cabinets", Collections.singletonList(cab));

        Map<String, Object> road = new LinkedHashMap<>();
        road.put("clientUuid", roadUuid);
        road.put("roadCode", "RD-001");
        road.put("roadName", "人民大道(中山-解放段)");
        road.put("defaultCabinetUuid", cabUuid);
        road.put("surveyGranularity", "SAMPLE");
        road.put("estPoleCount", 30); // 故意与实采产生 >20% 偏差，验证路段预警
        road.put("ballastType", "MAGNETIC");
        road.put("liftTruckAccess", "NARROW_NO_TRUCK");
        syncPayload.put("roads", Collections.singletonList(road));

        // 杆1: 逐杆单杆，高低臂双挑高压钠灯 (主2x250W + 副1x100W = 600W标称 -> 电感x1.15 = 0.690kW实耗)，故障 OFF
        Map<String, Object> pHps = new LinkedHashMap<>();
        pHps.put("clientUuid", poleHpsUuid);
        pHps.put("roadUuid", roadUuid);
        pHps.put("cabinetUuid", cabUuid);
        pHps.put("roadName", "人民大道(中山-解放段)");
        pHps.put("poleNo", "RM-001");
        pHps.put("pointRole", "SINGLE");
        pHps.put("repPoleCount", 1);
        pHps.put("lampType", "HPS");
        pHps.put("mainHeadCount", 2);
        pHps.put("mainPowerW", 250);
        pHps.put("subHeadCount", 1);
        pHps.put("subPowerW", 100);
        pHps.put("powerMode", "NIGHT_ONLY");
        pHps.put("socketType", "NONE");
        pHps.put("poleMaterial", "STEEL");
        pHps.put("poleHeightBand", "15M+");
        pHps.put("lampStatus", "OFF");
        pHps.put("poleIssuesJson", "[\"RUST\"]");
        pHps.put("longitude", 116.397300);
        pHps.put("latitude", 39.916700);
        pHps.put("needMapFix", 1);

        // 杆2: 抽样典型杆，代表 10 杆 LED 1x120W (= 1.200kW)，白天未测 UNKNOWN（不计入故障率分母）
        Map<String, Object> pLed = new LinkedHashMap<>();
        pLed.put("clientUuid", poleLedSampleUuid);
        pLed.put("roadUuid", roadUuid);
        pLed.put("cabinetUuid", cabUuid);
        pLed.put("roadName", "人民大道(中山-解放段)");
        pLed.put("poleNo", "RM-TYP-01");
        pLed.put("pointRole", "TYPICAL");
        pLed.put("repPoleCount", 10);
        pLed.put("lampType", "LED");
        pLed.put("mainHeadCount", 1);
        pLed.put("mainPowerW", 120);
        pLed.put("ledDimmingCap", "DIMMABLE_0_10V");
        pLed.put("lampStatus", "UNKNOWN");
        pLed.put("longitude", 116.397500);
        pLed.put("latitude", 39.916800);

        // 杆3: 首尾边界杆 BOUNDARY（repPoleCount 强制归 0，绝不重复计杆数）
        Map<String, Object> pBoundary = new LinkedHashMap<>();
        pBoundary.put("clientUuid", poleBoundaryUuid);
        pBoundary.put("roadUuid", roadUuid);
        pBoundary.put("cabinetUuid", cabUuid);
        pBoundary.put("roadName", "人民大道(中山-解放段)");
        pBoundary.put("poleNo", "RM-END");
        pBoundary.put("pointRole", "BOUNDARY");
        pBoundary.put("repPoleCount", 99); // 后端必须强制归 0
        pBoundary.put("lampType", "LED");
        pBoundary.put("mainHeadCount", 1);
        pBoundary.put("mainPowerW", 120);
        pBoundary.put("lampStatus", "UNKNOWN");
        pBoundary.put("longitude", 116.398000);
        pBoundary.put("latitude", 39.917000);

        // 杆4: 太阳能路灯（不计入市电功率，但计入总杆数与太阳能统计），状态 OK（实测正常）
        Map<String, Object> pSolar = new LinkedHashMap<>();
        pSolar.put("clientUuid", poleSolarUuid);
        pSolar.put("roadName", "绿道辅路");
        pSolar.put("poleNo", "SOL-001");
        pSolar.put("pointRole", "SINGLE");
        pSolar.put("repPoleCount", 1);
        pSolar.put("lampType", "SOLAR");
        pSolar.put("mainHeadCount", 1);
        pSolar.put("mainPowerW", 80);
        pSolar.put("lampStatus", "OK");
        pSolar.put("longitude", 116.398500);
        pSolar.put("latitude", 39.917200);

        syncPayload.put("poles", Arrays.asList(pHps, pLed, pBoundary, pSolar));
        String syncBodyJson = objectMapper.writeValueAsString(syncPayload);

        // 第一次同步
        MvcResult firstSync = mockMvc.perform(post("/api/public/streetlight-share/" + token1 + "/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(syncBodyJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.syncedCount").value(6))
                .andExpect(jsonPath("$.data.errorCount").value(0))
                .andReturn();
        Long hpsPoleId = objectMapper.readTree(firstSync.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("poles").get(0).path("poleId").asLong();

        // 第二次重放同一批离线队列：验证严格幂等，记录数不变
        mockMvc.perform(post("/api/public/streetlight-share/" + token1 + "/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(syncBodyJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.syncedCount").value(6))
                .andExpect(jsonPath("$.data.errorCount").value(0));

        // 7. 公开端安全防误删测试：另一台设备 device-B 禁止改删 device-A 采集的点位
        mockMvc.perform(delete("/api/public/streetlight-share/" + token1 + "/records/POLE/" + poleHpsUuid)
                        .param("surveyorName", "李别人")
                        .param("deviceId", "dev-device-B"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 8. 公开端照片上传（含幂等 fileUuid）与安全查看
        String fileUuid = UUID.randomUUID().toString();
        MockMultipartFile photo = new MockMultipartFile(
                "file", "lamp_001.jpg", "image/jpeg", "fake-jpeg-binary-content".getBytes(StandardCharsets.UTF_8));
        MvcResult uploadRes = mockMvc.perform(multipart("/api/public/streetlight-share/" + token1 + "/files/upload")
                        .file(photo)
                        .param("fileUuid", fileUuid)
                        .param("targetType", "POLE")
                        .param("targetUuid", poleHpsUuid)
                        .param("photoTag", "pole_full")
                        .param("surveyorName", "张普查")
                        .param("deviceId", "dev-device-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        Long fileId = objectMapper.readTree(uploadRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("fileId").asLong();

        // 重传相同 fileUuid 应返回同一个 fileId
        mockMvc.perform(multipart("/api/public/streetlight-share/" + token1 + "/files/upload")
                        .file(photo)
                        .param("fileUuid", fileUuid)
                        .param("targetType", "POLE")
                        .param("targetUuid", poleHpsUuid)
                        .param("photoTag", "pole_full")
                        .param("surveyorName", "张普查")
                        .param("deviceId", "dev-device-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fileId").value(fileId));

        mockMvc.perform(get("/api/public/streetlight-share/" + token1 + "/files/" + fileId + "/content"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));

        // 9. 向子项目 p2 增加 1 根 200W LED 杆，验证父级 GROUP 分组汇总准确累加
        mockMvc.perform(post("/api/loadsim/streetlight/pole/save")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid2 + ",\"roadName\":\"城西路\",\"poleNo\":\"CX-01\",\"lampType\":\"LED\",\"mainHeadCount\":1,\"mainPowerW\":200,\"longitude\":116.35,\"latitude\":39.91}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 10. 校验单项目 p1 看板口径
        // totalPoleCount = 1(HPS) + 10(LED sample) + 0(BOUNDARY) + 1(SOLAR) = 12
        // gridNominalPowerKw = 0.600(HPS) + 1.200(LED) = 1.800 kW (太阳能0.08kW严格剔除)
        // gridRealPowerKw = 0.600*1.15(=0.690) + 1.200*1.0(=1.200) = 1.890 kW
        // testedPoleCount = 1(HPS OFF) + 1(SOLAR OK) = 2 (10个UNKNOWN全部剔除) -> faultRatePct = 50.0%
        MvcResult dashP1Res = mockMvc.perform(get("/api/loadsim/streetlight/dashboard")
                        .param("projectId", String.valueOf(pid1))
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode dashP1 = objectMapper.readTree(dashP1Res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        Assertions.assertEquals(12, dashP1.path("kpi").path("totalPoleCount").asInt());
        Assertions.assertEquals(1.8, dashP1.path("kpi").path("gridNominalPowerKw").asDouble(), 0.001);
        Assertions.assertEquals(1.89, dashP1.path("kpi").path("gridRealPowerKw").asDouble(), 0.001);
        Assertions.assertEquals(1, dashP1.path("kpi").path("solarPoleCount").asInt());
        Assertions.assertEquals(50.0, dashP1.path("kpi").path("faultRatePct").asDouble(), 0.1);
        Assertions.assertEquals(1, dashP1.path("quality").path("cabinetAlertCount").asInt());
        Assertions.assertEquals(1, dashP1.path("quality").path("roadAlertCount").asInt());
        Assertions.assertEquals(1, dashP1.path("bom").path("needCtCabinets").asInt());
        Assertions.assertEquals(1, dashP1.path("bom").path("highMastPoles").asInt());

        // 校验父级 GROUP 分组汇总看板：totalPoleCount = 12 + 1 = 13，gridRealPowerKw = 1.89 + 0.20 = 2.09 kW
        MvcResult dashGrpRes = mockMvc.perform(get("/api/loadsim/streetlight/dashboard")
                        .param("projectId", String.valueOf(groupId))
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isGroupNode").value(true))
                .andReturn();
        JsonNode dashGrp = objectMapper.readTree(dashGrpRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        Assertions.assertEquals(13, dashGrp.path("kpi").path("totalPoleCount").asInt());
        Assertions.assertEquals(2.09, dashGrp.path("kpi").path("gridRealPowerKw").asDouble(), 0.001);

        // 11. 审核转正测试：admin 审核通过并转正为 ACTIVE 后，原采集设备 device-A 禁止再修改或删除
        mockMvc.perform(post("/api/loadsim/streetlight/audit")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid1 + ",\"targetType\":\"POLE\",\"ids\":[" + hpsPoleId + "],\"auditStatus\":\"APPROVED\",\"promoteToActive\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/public/streetlight-share/" + token1 + "/records/POLE/" + poleHpsUuid)
                        .param("surveyorName", "张普查")
                        .param("deviceId", "dev-device-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 12. 导出测试：5-Sheet Excel、GeoJSON、KML、即时照片 ZIP 与异步照片 ZIP
        MvcResult excelRes = mockMvc.perform(get("/api/loadsim/streetlight/export/excel")
                        .param("projectId", String.valueOf(groupId))
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andReturn();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(excelRes.getResponse().getContentAsByteArray()))) {
            Assertions.assertEquals(5, wb.getNumberOfSheets(), "应导出标准 5-Sheet 路灯普查台账");
        }

        MvcResult geoRes = mockMvc.perform(get("/api/loadsim/streetlight/export/geojson")
                        .param("projectId", String.valueOf(pid1))
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode geoJson = objectMapper.readTree(geoRes.getResponse().getContentAsByteArray());
        Assertions.assertEquals("FeatureCollection", geoJson.path("type").asText());
        Assertions.assertEquals(5, geoJson.path("features").size(), "应含 1 个配电箱 + 4 个灯杆点");

        MvcResult kmlRes = mockMvc.perform(get("/api/loadsim/streetlight/export/kml")
                        .param("projectId", String.valueOf(pid1))
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andReturn();
        Assertions.assertTrue(kmlRes.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("<kml"));

        MvcResult zipRes = mockMvc.perform(get("/api/loadsim/streetlight/export/photos-instant")
                        .param("projectId", String.valueOf(pid1))
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andReturn();
        List<String> zipNames = new ArrayList<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipRes.getResponse().getContentAsByteArray()), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                zipNames.add(entry.getName());
            }
        }
        Assertions.assertEquals(1, zipNames.size());
        Assertions.assertTrue(zipNames.get(0).contains("CAB-001_RM-001_pole_full_01.jpg"), "照片归档命名应规范: " + zipNames.get(0));

        // 异步照片打包任务
        MvcResult asyncRes = mockMvc.perform(post("/api/loadsim/streetlight/export/photos-async")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid1 + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        Long taskId = objectMapper.readTree(asyncRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("taskId").asLong();
        String taskStatus = "PENDING";
        for (int i = 0; i < 30; i++) {
            MvcResult stRes = mockMvc.perform(get("/api/loadsim/streetlight/export/tasks/" + taskId)
                            .header("Authorization", "Bearer " + viewerToken))
                    .andExpect(status().isOk())
                    .andReturn();
            taskStatus = objectMapper.readTree(stRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .path("data").path("taskStatus").asText();
            if ("DONE".equals(taskStatus) || "FAILED".equals(taskStatus)) break;
            Thread.sleep(100);
        }
        Assertions.assertEquals("DONE", taskStatus, "异步照片打包任务应成功完成");
        mockMvc.perform(get("/api/loadsim/streetlight/export/tasks/" + taskId + "/download")
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk());

        // 13. 重置令牌后旧二维码立即失效
        mockMvc.perform(post("/api/loadsim/streetlight/shares/reset-token")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":" + pid1 + ",\"shareId\":" + share1Id + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(get("/api/public/streetlight-share/" + token1 + "/bootstrap"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(404));

        // 14. 删除项目级联清理 sl_* 表
        projectService.deleteProject(pid1);
        projectService.deleteProject(pid2);
        projectService.deleteProject(groupId);
    }
}
