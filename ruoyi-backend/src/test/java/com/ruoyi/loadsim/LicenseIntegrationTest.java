package com.ruoyi.loadsim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.common.config.CorsAndExceptionConfig;
import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.LicenseException;
import com.ruoyi.core.api.LicenseStatus;
import com.ruoyi.core.api.LoadSimCore;
import com.ruoyi.license.LicenseController;
import com.ruoyi.license.LicenseInterceptor;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadRawData;
import com.ruoyi.loadsim.heatload.HeatLoadCalculatorTest;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.HeatLoadConfig;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.HeatLoadResult;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.ReportMeta;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.ScenarioConfig;
import com.ruoyi.loadsim.heatload.engine.HeatLoadCalculator;
import com.ruoyi.loadsim.heatload.engine.HeatLoadEnums;
import com.ruoyi.loadsim.heatload.service.HeatLoadExcelService;
import com.ruoyi.loadsim.heatload.service.HeatLoadPdfService;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.pvstorage.service.engine.PvEss8760EngineService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.loadsim.service.LoadSimulationService;
import com.ruoyi.loadsim.service.ProjectTreeSummaryService;
import com.ruoyi.loadsim.streetlight.service.StreetlightFileAndExportService;
import com.ruoyi.loadsim.survey.service.SurveyExcelCsvService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.security.LoginUser;
import com.ruoyi.security.PermissionService;
import com.ruoyi.system.service.SysAuditLogService;
import com.ruoyi.system.service.SysUserService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.poi.ooxml.POIXMLProperties;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * License 授权验签、6 模块整体拦截、SSE 异常兼容、在线热续期 RBAC、机器指纹及 Excel/PDF 溯源水印集成测试。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class LicenseIntegrationTest {

    private static final List<String> EXPECTED_MODULE_CODES = Arrays.asList(
            "loadsim", "pvstorage", "rooftop", "pvestimate", "retrofit", "ai"
    );

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SysUserService userService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private CoreRuntime coreRuntime;

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadRawImportService rawImportService;

    @Autowired
    private LoadSimulationService loadSimulationService;

    @Autowired
    private PvEss8760EngineService pvEss8760EngineService;

    @Autowired
    private ProjectTreeSummaryService projectTreeSummaryService;

    @Autowired
    private HeatLoadExcelService heatLoadExcelService;

    @Autowired
    private HeatLoadPdfService heatLoadPdfService;

    @Autowired
    private StreetlightFileAndExportService streetlightFileAndExportService;

    @Autowired
    private SurveyExcelCsvService surveyExcelCsvService;

    @Autowired
    private SysAuditLogService sysAuditLogService;

    @Test
    public void testLicenseStatusRequiresJwtAndReturnsDetailsAndRbac() throws Exception {
        mockMvc.perform(get("/api/license/status"))
                .andExpect(status().isUnauthorized());

        LicenseStatus beforeStatus = coreRuntime.status();
        Path envLicPath = resolveEnvLicensePath();
        byte[] beforeDiskBytes = (envLicPath != null && Files.isRegularFile(envLicPath))
                ? Files.readAllBytes(envLicPath) : null;

        // 非管理员（viewer）：返回原 15 字段 + 6 项 modules + canManage=false，绝不包含 fingerprints 与 onlineRenewSupported
        String viewerToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("viewer"));
        mockMvc.perform(get("/api/license/status")
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.licenseId").value(beforeStatus.getLicenseId()))
                .andExpect(jsonPath("$.data.deliveryId").exists())
                .andExpect(jsonPath("$.data.customer").value(beforeStatus.getCustomer()))
                .andExpect(jsonPath("$.data.customerCode").exists())
                .andExpect(jsonPath("$.data.kid").exists())
                .andExpect(jsonPath("$.data.features").isArray())
                .andExpect(jsonPath("$.data.issuedAt").exists())
                .andExpect(jsonPath("$.data.notBefore").exists())
                .andExpect(jsonPath("$.data.expireAt").exists())
                .andExpect(jsonPath("$.data.graceDays").exists())
                .andExpect(jsonPath("$.data.remainingDays").exists())
                .andExpect(jsonPath("$.data.inGrace").exists())
                .andExpect(jsonPath("$.data.graceRemainingDays").exists())
                .andExpect(jsonPath("$.data.bindMode").exists())
                .andExpect(jsonPath("$.data.coreMajor").exists())
                .andExpect(jsonPath("$.data.modules", Matchers.hasSize(6)))
                .andExpect(jsonPath("$.data.modules[0].code").value("loadsim"))
                .andExpect(jsonPath("$.data.modules[1].code").value("pvstorage"))
                .andExpect(jsonPath("$.data.modules[2].code").value("rooftop"))
                .andExpect(jsonPath("$.data.modules[3].code").value("pvestimate"))
                .andExpect(jsonPath("$.data.modules[4].code").value("retrofit"))
                .andExpect(jsonPath("$.data.modules[5].code").value("ai"))
                .andExpect(jsonPath("$.data.modules[0].name").isNotEmpty())
                .andExpect(jsonPath("$.data.modules[0].description").isNotEmpty())
                .andExpect(jsonPath("$.data.modules[0].authorized").isBoolean())
                .andExpect(jsonPath("$.data.canManage").value(false))
                .andExpect(jsonPath("$.data.fingerprints").doesNotExist())
                .andExpect(jsonPath("$.data.onlineRenewSupported").doesNotExist());

        // 非管理员调用 upload / renew-text 必须 403 拒绝且未改动运行态或证书文件
        MockMultipartFile viewerFile = new MockMultipartFile(
                "file", "renew.lic", "text/plain",
                "LOADSIM-LIC-1.K2026A.dGVzdA.dGVzdA".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/license/upload")
                        .file(viewerFile)
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/license/renew-text")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"LOADSIM-LIC-1.K2026A.dGVzdA.dGVzdA\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        Assertions.assertEquals(beforeStatus.getLicenseId(), coreRuntime.status().getLicenseId());
        if (beforeDiskBytes != null) {
            Assertions.assertArrayEquals(beforeDiskBytes, Files.readAllBytes(envLicPath));
        }

        // 管理员（admin）：返回 6 项 modules、canManage=true、fingerprints(fp1/fp2)、onlineRenewSupported
        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        mockMvc.perform(get("/api/license/status")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.licenseId").value(beforeStatus.getLicenseId()))
                .andExpect(jsonPath("$.data.customer").value(beforeStatus.getCustomer()))
                .andExpect(jsonPath("$.data.modules", Matchers.hasSize(6)))
                .andExpect(jsonPath("$.data.canManage").value(true))
                .andExpect(jsonPath("$.data.fingerprints").isMap())
                .andExpect(jsonPath("$.data.fingerprints.fp1").exists())
                .andExpect(jsonPath("$.data.fingerprints.fp2").exists())
                .andExpect(jsonPath("$.data.onlineRenewSupported").isBoolean());

        // 管理员无效扩展名 / 空文件 / 超大文件 / 空文本 -> 400 且不改动当前运行态与磁盘文件
        MockMultipartFile badExtFile = new MockMultipartFile(
                "file", "bad.exe", "application/octet-stream",
                "LOADSIM-LIC-1.K2026A.dGVzdA.dGVzdA".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/license/upload")
                        .file(badExtFile)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        MockMultipartFile emptyFile = new MockMultipartFile(
                "file", "empty.lic", "text/plain", new byte[0]);
        mockMvc.perform(multipart("/api/license/upload")
                        .file(emptyFile)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        byte[] oversize = new byte[64 * 1024 + 1];
        Arrays.fill(oversize, (byte) 'A');
        MockMultipartFile hugeFile = new MockMultipartFile(
                "file", "huge.lic", "text/plain", oversize);
        mockMvc.perform(multipart("/api/license/upload")
                        .file(hugeFile)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(post("/api/license/renew-text")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        Assertions.assertEquals(beforeStatus.getLicenseId(), coreRuntime.status().getLicenseId());
        if (beforeDiskBytes != null) {
            Assertions.assertArrayEquals(beforeDiskBytes, Files.readAllBytes(envLicPath));
        }
    }

    @Test
    public void testAllTenExportsContainLicenseWatermark() throws Exception {
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-WM-" + System.currentTimeMillis());
        proj.setProjectName("水印测试项目");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        LoginUser admin = userService.loadLoginUserByUsername("admin");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin, null, Collections.emptyList()));
        try {
            // 1. 电力负荷 8760 Excel (SXSSF)
            List<LoadRawData> rawDay = new ArrayList<>();
            for (int h = 0; h < 24; h++) {
                LoadRawData d = new LoadRawData();
                d.setProjectId(pid);
                d.setDataDate(LocalDate.of(2026, 1, 5));
                d.setHourIndex(h);
                d.setTimePoint(String.format("%02d:00", h));
                d.setActivePower(java.math.BigDecimal.valueOf(100 + h));
                d.setReactivePower(java.math.BigDecimal.valueOf(20));
                d.setSampleMode("表计采样");
                rawDay.add(d);
            }
            rawImportService.saveBatchAndRows(pid, "wm_batch.csv", "M1", "watermark test", rawDay);
            com.ruoyi.loadsim.domain.SimulationRequestDto simReq = new com.ruoyi.loadsim.domain.SimulationRequestDto();
            simReq.setProjectId(pid);
            simReq.setSimYear(2026);
            Long taskId = loadSimulationService.generate8760Simulation(simReq).getTaskId();

            byte[] loadExcel = loadSimulationService.exportExcelBytes(pid, taskId, true);
            assertHasWatermark(loadExcel, "LoadSimulationService.exportExcelBytes");

            // 2. 光储荷 8760 Excel (SXSSF)
            PvStorageSimulationRequest pvReq = new PvStorageSimulationRequest();
            pvReq.setProjectId(pid);
            pvReq.setSimYear(2026);
            byte[] pvExcel = pvEss8760EngineService.exportExcel(pvReq);
            assertHasWatermark(pvExcel, "PvEss8760EngineService.exportExcel");

            // 3. 项目树级汇总 Excel (SXSSF)
            byte[] treeExcel = projectTreeSummaryService.exportTreeSummaryExcel(pid, 2026, false, false, null, "INDEPENDENT_SUM");
            assertHasWatermark(treeExcel, "ProjectTreeSummaryService.exportTreeSummaryExcel");

            // 4. 供暖热负荷活公式 Excel (XSSF)
            HeatLoadConfig hlCfg = HeatLoadCalculatorTest.buildExcelGoldenConfig();
            ScenarioConfig hlScenario = hlCfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE);
            byte[] heatExcel = heatLoadExcelService.exportLiveFormulaWorkbook(hlScenario, "水印测试供暖项目");
            assertHasWatermark(heatExcel, "HeatLoadExcelService.exportLiveFormulaWorkbook");

            // 5. 供暖热负荷 PDF 计算书 (PDFBox 3)
            HeatLoadResult hlRes = new HeatLoadCalculator().calculate(hlCfg, "admin");
            ReportMeta hlMeta = new ReportMeta();
            hlMeta.setProjectTitle("水印测试供暖项目");
            hlMeta.setBuilderUnit("测试单位");
            hlMeta.setCalcStage("方案设计");
            hlMeta.setCalculatorName("张工");
            hlMeta.setCheckerName("李工");
            byte[] heatPdf = heatLoadPdfService.generateReportPdf(
                    hlCfg, hlRes, HeatLoadEnums.SCENARIO_BASELINE, false, false, hlMeta, "水印测试供暖项目", "张工");
            assertPdfHasWatermark(heatPdf, "HeatLoadPdfService.generateReportPdf");

            // 6. 路灯 5-Sheet 台账 Excel (SXSSF)
            byte[] streetlightExcel = streetlightFileAndExportService.exportExcelLedger(pid);
            assertHasWatermark(streetlightExcel, "StreetlightFileAndExportService.exportExcelLedger");

            // 7. 项目收资单表 Excel (XSSF)
            byte[] surveySingleExcel = surveyExcelCsvService.exportSingleExcel(pid, false, null);
            assertHasWatermark(surveySingleExcel, "SurveyExcelCsvService.exportSingleExcel");

            // 8. 区域收资汇总 Excel (XSSF)
            byte[] surveyRollupExcel = surveyExcelCsvService.exportRollupExcel(null);
            assertHasWatermark(surveyRollupExcel, "SurveyExcelCsvService.exportRollupExcel");

            // 9. 登录日志 Excel (XSSF)
            byte[] loginLogExcel = sysAuditLogService.exportLoginLogsExcel(null, null, null, null, null, null);
            assertHasWatermark(loginLogExcel, "SysAuditLogService.exportLoginLogsExcel");

            // 10. 操作日志 Excel (XSSF)
            byte[] operLogExcel = sysAuditLogService.exportOperLogsExcel(null, null, null, null, null, null, null, null);
            assertHasWatermark(operLogExcel, "SysAuditLogService.exportOperLogsExcel");
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void assertHasWatermark(byte[] xlsxBytes, String label) throws Exception {
        LicenseStatus st = coreRuntime.status();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
            POIXMLProperties.CustomProperties custom = wb.getProperties().getCustomProperties();
            assertCustomProp(custom, "LoadSim-LicensedTo", st.getCustomer(), label);
            assertCustomProp(custom, "LoadSim-LicenseId", st.getLicenseId(), label);
            if (st.getDeliveryId() != null && !st.getDeliveryId().isEmpty()) {
                assertCustomProp(custom, "LoadSim-DeliveryId", st.getDeliveryId(), label);
            } else {
                Assertions.assertNotNull(custom.getProperty("LoadSim-DeliveryId"), label + " 缺少 LoadSim-DeliveryId");
            }
            assertCustomProp(custom, "LoadSim-CustomerCode", st.getCustomerCode(), label);
        }
    }

    private static void assertCustomProp(
            POIXMLProperties.CustomProperties custom, String key, String expected, String label) {
        Assertions.assertNotNull(custom.getProperty(key), label + " 缺少自定义属性 " + key);
        Assertions.assertEquals(expected, custom.getProperty(key).getLpwstr(), label + " 属性不匹配 " + key);
    }

    private void assertPdfHasWatermark(byte[] pdfBytes, String label) throws Exception {
        LicenseStatus st = coreRuntime.status();
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            PDDocumentInformation info = doc.getDocumentInformation();
            Assertions.assertNotNull(info, label + " 缺少 PDDocumentInformation");
            Assertions.assertEquals(st.getCustomer(), info.getCustomMetadataValue("LoadSim-LicensedTo"),
                    label + " PDF 缺少或不匹配 LoadSim-LicensedTo");
            Assertions.assertEquals(st.getLicenseId(), info.getCustomMetadataValue("LoadSim-LicenseId"),
                    label + " PDF 缺少或不匹配 LoadSim-LicenseId");
            if (st.getDeliveryId() != null && !st.getDeliveryId().isEmpty()) {
                Assertions.assertEquals(st.getDeliveryId(), info.getCustomMetadataValue("LoadSim-DeliveryId"),
                        label + " PDF 缺少或不匹配 LoadSim-DeliveryId");
            } else {
                Assertions.assertNotNull(info.getCustomMetadataValue("LoadSim-DeliveryId"),
                        label + " PDF 缺少 LoadSim-DeliveryId");
            }
            Assertions.assertEquals(st.getCustomerCode(), info.getCustomMetadataValue("LoadSim-CustomerCode"),
                    label + " PDF 缺少或不匹配 LoadSim-CustomerCode");
        }
    }

    @Test
    public void testTamperExpirationFingerprintRollbackAndOverallInterception(@TempDir Path tempDir) throws Exception {
        Path toolJar = locateRepoFile("tools/license-tool/target/license-tool.jar");
        Path privKey = locateRepoFile("tools/license-tool/keys/K2026A_private.pem");
        Assumptions.assumeTrue(toolJar != null && privKey != null, "仅在存在 license-tool 与测试私钥的研发环境执行");

        try {
            // 1. 缺失文件 -> L001
            LicenseException missingEx = Assertions.assertThrows(LicenseException.class,
                    () -> LoadSimCore.bootstrap(tempDir.resolve("not_exists.lic"), tempDir.resolve("s1.state")));
            Assertions.assertEquals("L001", missingEx.getCode());

            // 2. 正常签发（仅含 loadsim）与整体拦截验证
            Path loadsimOnlyLic = tempDir.resolve("loadsim_only.lic");
            issueByTool(toolJar, privKey, loadsimOnlyLic, "loadsim",
                    LocalDate.now().plusDays(30).toString(), 15, "NONE", "", "");
            CoreRuntime restrictedRt = LoadSimCore.bootstrap(loadsimOnlyLic, tempDir.resolve("s2.state"));

            MockMvc guardedMvc = buildGuardedMvc(restrictedRt);

            // loadsim、/api/license/**、/api/auth/** 与基础共用接口（收资模板、收资扫码、气象参数）放行
            guardedMvc.perform(get("/api/loadsim/simulate/ping")).andExpect(status().isOk());
            guardedMvc.perform(get("/api/license/status")).andExpect(status().isOk());
            guardedMvc.perform(post("/api/auth/login")).andExpect(status().isOk());
            guardedMvc.perform(get("/api/loadsim/survey/templates")).andExpect(status().isOk());
            guardedMvc.perform(get("/api/public/survey-share/demo/bootstrap")).andExpect(status().isOk());
            guardedMvc.perform(get("/api/ops/weather-param/active")).andExpect(status().isOk());

            // retrofit 未授权 -> 供暖热负荷、路灯台账、路灯免登录扫码分享全部返回 403 + L005
            assertBlockedL005(guardedMvc, get("/api/loadsim/heat-load/params"));
            assertBlockedL005(guardedMvc, get("/api/loadsim/streetlight/overview"));
            assertBlockedL005(guardedMvc, get("/api/public/streetlight-share/demo-token/bootstrap"));

            // ai 未授权 -> 运行时配置、网关配置、收资 AI 核验返回 403 + L005
            assertBlockedL005(guardedMvc, get("/api/ai/runtime-config"));
            assertBlockedL005(guardedMvc, get("/api/ai/manage/gateway/config"));
            assertBlockedL005(guardedMvc, post("/api/loadsim/survey/ai/validate"));

            // SSE 流式接口 406 回归验证：Accept: text/event-stream 时必须返回 HTTP 200 JSON（绝不是 406）
            guardedMvc.perform(post("/api/ai/playground/chat/stream")
                            .accept(MediaType.TEXT_EVENT_STREAM))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.code").value(403))
                    .andExpect(jsonPath("$.msg").value(Matchers.containsString("L005")));

            // pvstorage 未授权 -> 光储、热泵策略、项目树汇总全部整体拦截 403 + L005
            assertBlockedL005(guardedMvc, get("/api/pv-storage/default-config"));
            assertBlockedL005(guardedMvc, post("/api/loadsim/dataset/heatpump-strategy/calculate"));
            assertBlockedL005(guardedMvc, post("/api/loadsim/project/tree-summary/execute"));

            // rooftop 与 pvestimate 互相隔离，均应拦截
            assertBlockedL005(guardedMvc, get("/api/pv/rooftop-capacity/defaults"));
            assertBlockedL005(guardedMvc, post("/api/pv/estimate"));

            // 验证 pvestimate 启用时，/api/pv/rooftop-capacity/** 仍被准确拦截（不被 /api/pv/** 误放行）
            Path pvEstOnlyLic = tempDir.resolve("pvest_only.lic");
            issueByTool(toolJar, privKey, pvEstOnlyLic, "pvestimate",
                    LocalDate.now().plusDays(30).toString(), 15, "NONE", "", "");
            CoreRuntime pvEstRt = LoadSimCore.bootstrap(pvEstOnlyLic, tempDir.resolve("s_pvest.state"));
            MockMvc pvEstMvc = buildGuardedMvc(pvEstRt);
            pvEstMvc.perform(post("/api/pv/estimate")).andExpect(status().isOk());
            pvEstMvc.perform(get("/api/pv/weather-grids")).andExpect(status().isOk());
            assertBlockedL005(pvEstMvc, get("/api/pv/rooftop-capacity/defaults"));

            // 验证仅签发 retrofit 时：3 个 retrofit 受控接口放行，ai/pvstorage/rooftop/pvestimate 仍被拦截
            Path retrofitOnlyLic = tempDir.resolve("retrofit_only.lic");
            issueByTool(toolJar, privKey, retrofitOnlyLic, "retrofit",
                    LocalDate.now().plusDays(30).toString(), 15, "NONE", "", "");
            CoreRuntime retrofitRt = LoadSimCore.bootstrap(retrofitOnlyLic, tempDir.resolve("s_retrofit.state"));
            MockMvc retrofitMvc = buildGuardedMvc(retrofitRt);
            retrofitMvc.perform(get("/api/loadsim/heat-load/params")).andExpect(status().isOk());
            retrofitMvc.perform(get("/api/loadsim/streetlight/overview")).andExpect(status().isOk());
            retrofitMvc.perform(get("/api/public/streetlight-share/demo-token/bootstrap")).andExpect(status().isOk());
            assertBlockedL005(retrofitMvc, get("/api/ai/runtime-config"));
            assertBlockedL005(retrofitMvc, get("/api/pv-storage/default-config"));
            assertBlockedL005(retrofitMvc, get("/api/pv/rooftop-capacity/defaults"));
            assertBlockedL005(retrofitMvc, post("/api/pv/estimate"));

            // 验证仅签发 ai 时：上述 AI 接口（含 SSE 流式端点）放行，retrofit 仍被拦截
            Path aiOnlyLic = tempDir.resolve("ai_only.lic");
            issueByTool(toolJar, privKey, aiOnlyLic, "ai",
                    LocalDate.now().plusDays(30).toString(), 15, "NONE", "", "");
            CoreRuntime aiRt = LoadSimCore.bootstrap(aiOnlyLic, tempDir.resolve("s_ai.state"));
            MockMvc aiMvc = buildGuardedMvc(aiRt);
            aiMvc.perform(get("/api/ai/runtime-config")).andExpect(status().isOk());
            aiMvc.perform(get("/api/ai/manage/gateway/config")).andExpect(status().isOk());
            aiMvc.perform(post("/api/loadsim/survey/ai/validate")).andExpect(status().isOk());
            aiMvc.perform(post("/api/ai/playground/chat/stream")
                            .accept(MediaType.TEXT_EVENT_STREAM))
                    .andExpect(status().isOk());
            assertBlockedL005(aiMvc, get("/api/loadsim/heat-load/params"));
            assertBlockedL005(aiMvc, get("/api/loadsim/streetlight/overview"));
            assertBlockedL005(aiMvc, get("/api/public/streetlight-share/demo-token/bootstrap"));

            // 3. 篡改载荷或 kid -> L002
            String raw = new String(Files.readAllBytes(loadsimOnlyLic), StandardCharsets.UTF_8).trim();
            String[] parts = raw.split("\\.");
            Path tamperedKidLic = tempDir.resolve("tamper_kid.lic");
            Files.write(tamperedKidLic, ("LOADSIM-LIC-1.K9999X." + parts[2] + "." + parts[3]).getBytes(StandardCharsets.UTF_8));
            LicenseException tamperEx = Assertions.assertThrows(LicenseException.class,
                    () -> LoadSimCore.bootstrap(tamperedKidLic, tempDir.resolve("s3.state")));
            Assertions.assertEquals("L002", tamperEx.getCode());

            // 4. 过期超宽限期 -> L003；宽限期内 -> 可用且 inGrace=true
            Path expiredLic = tempDir.resolve("expired.lic");
            issueByTool(toolJar, privKey, expiredLic, "loadsim",
                    LocalDate.now().minusDays(20).toString(), 5, "NONE", "", "");
            LicenseException expEx = Assertions.assertThrows(LicenseException.class,
                    () -> LoadSimCore.bootstrap(expiredLic, tempDir.resolve("s4.state")));
            Assertions.assertEquals("L003", expEx.getCode());

            Path graceLic = tempDir.resolve("grace.lic");
            issueByTool(toolJar, privKey, graceLic, "loadsim",
                    LocalDate.now().minusDays(2).toString(), 15, "NONE", "", "");
            CoreRuntime graceRt = LoadSimCore.bootstrap(graceLic, tempDir.resolve("s5.state"));
            Assertions.assertTrue(graceRt.status().isInGrace());

            // 5. HOST 模式指纹匹配与不匹配 L004
            Path mismatchHostLic = tempDir.resolve("host_mismatch.lic");
            issueByTool(toolJar, privKey, mismatchHostLic, "loadsim",
                    LocalDate.now().plusDays(10).toString(), 15, "HOST", "sha256:0000", "sha256:1111");
            LicenseException hostEx = Assertions.assertThrows(LicenseException.class,
                    () -> LoadSimCore.bootstrap(mismatchHostLic, tempDir.resolve("s6.state")));
            Assertions.assertEquals("L004", hostEx.getCode());

            Map<String, String> fps = LoadSimCore.collectFingerprints();
            String fp1 = fps.getOrDefault("fp1", "");
            String fp2 = fps.getOrDefault("fp2", "");
            if (!fp1.isEmpty() || !fp2.isEmpty()) {
                Path matchHostLic = tempDir.resolve("host_match.lic");
                issueByTool(toolJar, privKey, matchHostLic, "loadsim",
                        LocalDate.now().plusDays(10).toString(), 15, "HOST", fp1, fp2);
                CoreRuntime hostRt = LoadSimCore.bootstrap(matchHostLic, tempDir.resolve("s7.state"));
                Assertions.assertEquals("HOST", hostRt.status().getBindMode());
            }

            // 6. 状态文件 HMAC 篡改 -> L006
            Path statePath = tempDir.resolve("tamper.state");
            LoadSimCore.bootstrap(loadsimOnlyLic, statePath);
            Assertions.assertTrue(Files.exists(statePath));
            Files.write(statePath, "{\"licenseId\":\"X\",\"maxEpochMillis\":9999999999999,\"hmac\":\"bad\"}".getBytes(StandardCharsets.UTF_8));
            LicenseException stateEx = Assertions.assertThrows(LicenseException.class,
                    () -> LoadSimCore.bootstrap(loadsimOnlyLic, statePath));
            Assertions.assertEquals("L006", stateEx.getCode());
        } finally {
            restoreGlobalRuntime();
        }
    }

    @Test
    public void testHotReloadKernelAndStandaloneAdminController(@TempDir Path tempDir) throws Exception {
        Path toolJar = locateRepoFile("tools/license-tool/target/license-tool.jar");
        Path privKey = locateRepoFile("tools/license-tool/keys/K2026A_private.pem");
        Assumptions.assumeTrue(toolJar != null && privKey != null, "仅在存在 license-tool 与测试私钥的研发环境执行");

        try {
            // 1. 内核级在线热续期全场景（全部在 @TempDir 内执行，严禁触碰本机真实 dev-license.lic）
            Path activeLic = tempDir.resolve("hot_reload.lic");
            Path activeState = tempDir.resolve("hot_reload.state");
            String initExpire = LocalDate.now().plusDays(30).toString();
            issueByTool(toolJar, privKey, activeLic, "loadsim", initExpire, 15, "NONE", "", "");
            byte[] originalBytes = Files.readAllBytes(activeLic);

            CoreRuntime hotRt = LoadSimCore.bootstrap(activeLic, activeState);
            LicenseStatus initialStatus = hotRt.status();
            Assertions.assertTrue(hotRt.isLicenseFileWritable());
            Assertions.assertEquals(initExpire, initialStatus.getExpireAt());
            Assertions.assertTrue(hotRt.hasFeature("loadsim"));
            Assertions.assertFalse(hotRt.hasFeature("retrofit"));
            Assertions.assertFalse(hotRt.hasFeature("ai"));

            // 初始未授权模块与算法内核均抛 L005
            Assertions.assertEquals("L005", Assertions.assertThrows(LicenseException.class,
                    () -> hotRt.pvEssKernel().extrapolate365(Collections.emptyList(), 2026, Collections.emptyMap())).getCode());
            Assertions.assertEquals("L005", Assertions.assertThrows(LicenseException.class,
                    () -> hotRt.rooftopKernel().evaluate(null, null)).getCode());
            Assertions.assertEquals("L005", Assertions.assertThrows(LicenseException.class,
                    () -> hotRt.requireFeature("retrofit")).getCode());
            Assertions.assertEquals("L005", Assertions.assertThrows(LicenseException.class,
                    () -> hotRt.requireFeature("ai")).getCode());

            // 1a. 传入篡改内容 -> 抛 L002，磁盘原文件字节与 status() 不变
            String origTrimmed = new String(originalBytes, StandardCharsets.UTF_8).trim();
            String[] origParts = origTrimmed.split("\\.");
            byte[] tamperedBytes = ("LOADSIM-LIC-1.K9999X." + origParts[2] + "." + origParts[3])
                    .getBytes(StandardCharsets.UTF_8);
            Assertions.assertEquals("L002", Assertions.assertThrows(LicenseException.class,
                    () -> hotRt.reloadFromBytes(tamperedBytes)).getCode());
            Assertions.assertArrayEquals(originalBytes, Files.readAllBytes(activeLic));
            Assertions.assertEquals(initialStatus.getLicenseId(), hotRt.status().getLicenseId());
            Assertions.assertEquals(initialStatus.getFeatures(), hotRt.status().getFeatures());

            // 1b. 传入过期证书 -> 抛 L003，磁盘原文件字节与 status() 不变
            Path expiredCert = tempDir.resolve("hot_expired.lic");
            issueByTool(toolJar, privKey, expiredCert, "loadsim,pvstorage,rooftop,pvestimate,retrofit,ai",
                    LocalDate.now().minusDays(20).toString(), 5, "NONE", "", "");
            byte[] expiredBytes = Files.readAllBytes(expiredCert);
            Assertions.assertEquals("L003", Assertions.assertThrows(LicenseException.class,
                    () -> hotRt.reloadFromBytes(expiredBytes)).getCode());
            Assertions.assertArrayEquals(originalBytes, Files.readAllBytes(activeLic));
            Assertions.assertEquals(initialStatus.getLicenseId(), hotRt.status().getLicenseId());

            // 1c. 传入合法全量 6 模块新证书 -> 磁盘原子更新、同一实例 status() 切换、算法内核与模块立即解锁
            Path fullCert1 = tempDir.resolve("hot_full_v1.lic");
            String fullExpire1 = LocalDate.now().plusDays(180).toString();
            issueByTool(toolJar, privKey, fullCert1, "loadsim,pvstorage,rooftop,pvestimate,retrofit,ai",
                    fullExpire1, 15, "NONE", "", "");
            byte[] fullBytes1 = Files.readAllBytes(fullCert1);
            String expectedLicId1 = extractPayloadLicenseId(fullBytes1);

            LicenseStatus reloadedStatus = hotRt.reloadFromBytes(fullBytes1);
            Assertions.assertEquals(expectedLicId1, reloadedStatus.getLicenseId());
            Assertions.assertEquals(fullExpire1, reloadedStatus.getExpireAt());
            Assertions.assertEquals(expectedLicId1, hotRt.status().getLicenseId());
            Assertions.assertEquals(fullExpire1, hotRt.status().getExpireAt());
            Assertions.assertTrue(hotRt.status().getFeatures().containsAll(EXPECTED_MODULE_CODES));
            Assertions.assertEquals(
                    new String(fullBytes1, StandardCharsets.UTF_8).trim() + "\n",
                    new String(Files.readAllBytes(activeLic), StandardCharsets.UTF_8));
            Assertions.assertTrue(Files.exists(tempDir.resolve("hot_reload.lic.bak")));

            // 原未授权内核与模块立即解锁生效（无需重启或更换实例）
            Assertions.assertDoesNotThrow(() -> hotRt.requireFeature("retrofit"));
            Assertions.assertDoesNotThrow(() -> hotRt.requireFeature("ai"));
            Assertions.assertDoesNotThrow(() ->
                    hotRt.pvEssKernel().extrapolate365(Collections.emptyList(), 2026, Collections.emptyMap()));
            Assertions.assertDoesNotThrow(() -> hotRt.rooftopKernel().evaluate(null, null));

            // 2. 独立 Standalone MockMvc + @TempDir CoreRuntime + Admin PermissionService mock：验证合法 upload 与 renew-text
            PermissionService adminPerm = Mockito.mock(PermissionService.class);
            Mockito.when(adminPerm.hasRole("admin")).thenReturn(true);
            MockMvc adminControllerMvc = MockMvcBuilders
                    .standaloneSetup(new LicenseController(hotRt, adminPerm))
                    .setControllerAdvice(new CorsAndExceptionConfig(Mockito.mock(SysAuditLogService.class)))
                    .build();

            Path fullCert2 = tempDir.resolve("hot_full_v2.lic");
            String fullExpire2 = LocalDate.now().plusDays(240).toString();
            issueByTool(toolJar, privKey, fullCert2, "loadsim,pvstorage,rooftop,pvestimate,retrofit,ai",
                    fullExpire2, 15, "NONE", "", "");
            byte[] fullBytes2 = Files.readAllBytes(fullCert2);
            String expectedLicId2 = extractPayloadLicenseId(fullBytes2);

            MockMultipartFile validUpload = new MockMultipartFile("file", "upgrade.lic", "text/plain", fullBytes2);
            adminControllerMvc.perform(multipart("/api/license/upload").file(validUpload))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.licenseId").value(expectedLicId2))
                    .andExpect(jsonPath("$.data.expireAt").value(fullExpire2))
                    .andExpect(jsonPath("$.data.modules", Matchers.hasSize(6)))
                    .andExpect(jsonPath("$.data.canManage").value(true))
                    .andExpect(jsonPath("$.data.onlineRenewSupported").value(true));
            Assertions.assertEquals(expectedLicId2, hotRt.status().getLicenseId());

            Path fullCert3 = tempDir.resolve("hot_full_v3.lic");
            String fullExpire3 = LocalDate.now().plusDays(300).toString();
            issueByTool(toolJar, privKey, fullCert3, "loadsim,pvstorage,rooftop,pvestimate,retrofit,ai",
                    fullExpire3, 15, "NONE", "", "");
            byte[] fullBytes3 = Files.readAllBytes(fullCert3);
            String expectedLicId3 = extractPayloadLicenseId(fullBytes3);
            String content3 = new String(fullBytes3, StandardCharsets.UTF_8).trim();

            adminControllerMvc.perform(post("/api/license/renew-text")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(JSON.writeValueAsString(Collections.singletonMap("content", content3))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.licenseId").value(expectedLicId3))
                    .andExpect(jsonPath("$.data.expireAt").value(fullExpire3))
                    .andExpect(jsonPath("$.data.modules", Matchers.hasSize(6)));
            Assertions.assertEquals(expectedLicId3, hotRt.status().getLicenseId());
            Assertions.assertEquals(content3 + "\n", new String(Files.readAllBytes(activeLic), StandardCharsets.UTF_8));
        } finally {
            restoreGlobalRuntime();
        }
    }

    private static MockMvc buildGuardedMvc(CoreRuntime runtime) {
        return MockMvcBuilders
                .standaloneSetup(new DummyEndpoints())
                .addInterceptors(new LicenseInterceptor(runtime))
                .setControllerAdvice(new CorsAndExceptionConfig(Mockito.mock(SysAuditLogService.class)))
                .build();
    }

    private static void assertBlockedL005(
            MockMvc mvc, org.springframework.test.web.servlet.RequestBuilder req) throws Exception {
        mvc.perform(req)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.msg").value(Matchers.containsString("L005")));
    }

    private static String extractPayloadLicenseId(byte[] licBytes) throws Exception {
        String raw = new String(licBytes, StandardCharsets.UTF_8).trim();
        String[] parts = raw.split("\\.", -1);
        JsonNode root = JSON.readTree(Base64.getUrlDecoder().decode(parts[2]));
        return root.path("licenseId").asText();
    }

    private static Path resolveEnvLicensePath() {
        String envLic = System.getenv("LOADSIM_LICENSE_PATH");
        return (envLic != null && !envLic.trim().isEmpty()) ? Paths.get(envLic) : null;
    }

    private static void restoreGlobalRuntime() {
        Path envLic = resolveEnvLicensePath();
        if (envLic != null) {
            String envState = System.getenv("LOADSIM_LICENSE_STATE_PATH");
            LoadSimCore.bootstrap(envLic,
                    envState != null && !envState.trim().isEmpty() ? Paths.get(envState) : null);
        }
    }

    private static Path locateRepoFile(String relative) {
        Path p1 = Paths.get(relative);
        if (Files.isRegularFile(p1)) return p1;
        Path p2 = Paths.get("..", relative);
        if (Files.isRegularFile(p2)) return p2;
        return null;
    }

    private static void issueByTool(
            Path toolJar, Path privKey, Path outLic, String features, String expire,
            int grace, String bind, String fp1, String fp2) throws Exception {
        List<String> cmd = new ArrayList<>(Arrays.asList(
                "java", "-Dfile.encoding=UTF-8", "-jar", toolJar.toAbsolutePath().toString(),
                "issue", "--kid", "K2026A",
                "--customer", "UnitTestCustomer", "--customer-code", "UT-01",
                "--delivery-id", "DLV-UT",
                "--features", features, "--expire", expire, "--grace", String.valueOf(grace),
                "--bind", bind, "--core-major", "1",
                "--key", privKey.toAbsolutePath().toString(),
                "--out", outLic.toAbsolutePath().toString()
        ));
        if (!fp1.isEmpty()) {
            cmd.add("--fp1");
            cmd.add(fp1);
        }
        if (!fp2.isEmpty()) {
            cmd.add("--fp2");
            cmd.add(fp2);
        }
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        boolean ok = p.waitFor(15, TimeUnit.SECONDS);
        Assertions.assertTrue(ok && p.exitValue() == 0, "license-tool issue failed");
    }

    @RestController
    static class DummyEndpoints {
        @GetMapping("/api/loadsim/simulate/ping") public String loadsim() { return "ok"; }
        @GetMapping("/api/license/status") public String lic() { return "ok"; }
        @PostMapping("/api/auth/login") public String auth() { return "ok"; }
        @GetMapping("/api/pv-storage/default-config") public String pvStorage() { return "ok"; }
        @PostMapping("/api/loadsim/dataset/heatpump-strategy/calculate") public String hp() { return "ok"; }
        @PostMapping("/api/loadsim/project/tree-summary/execute") public String tree() { return "ok"; }
        @GetMapping("/api/pv/rooftop-capacity/defaults") public String rooftop() { return "ok"; }
        @PostMapping("/api/pv/estimate") public String pvEst() { return "ok"; }
        @GetMapping("/api/pv/weather-grids") public String grids() { return "ok"; }
        @GetMapping("/api/loadsim/heat-load/params") public String heatLoad() { return "ok"; }
        @GetMapping("/api/loadsim/streetlight/overview") public String streetlight() { return "ok"; }
        @GetMapping("/api/public/streetlight-share/demo-token/bootstrap") public String slShare() { return "ok"; }
        @GetMapping("/api/loadsim/survey/templates") public String surveyTemplates() { return "ok"; }
        @GetMapping("/api/public/survey-share/demo/bootstrap") public String surveyShare() { return "ok"; }
        @GetMapping("/api/ops/weather-param/active") public String weatherActive() { return "ok"; }
        @GetMapping("/api/ai/runtime-config") public String aiRuntime() { return "ok"; }
        @GetMapping("/api/ai/manage/gateway/config") public String aiGateway() { return "ok"; }
        @PostMapping("/api/loadsim/survey/ai/validate") public String surveyAiValidate() { return "ok"; }
        @PostMapping(value = "/api/ai/playground/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        public String aiChatStream() { return "data: ok\n\n"; }
    }
}
