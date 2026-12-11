package com.ruoyi.loadsim;

import com.ruoyi.common.config.CorsAndExceptionConfig;
import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.LicenseException;
import com.ruoyi.core.api.LoadSimCore;
import com.ruoyi.license.LicenseInterceptor;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadRawData;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationRequest;
import com.ruoyi.loadsim.pvstorage.service.engine.PvEss8760EngineService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.loadsim.service.LoadSimulationService;
import com.ruoyi.loadsim.service.ProjectTreeSummaryService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.service.SysAuditLogService;
import com.ruoyi.system.service.SysUserService;
import org.apache.poi.ooxml.POIXMLProperties;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * License 授权验签、整体拦截、时间防回拨、机器指纹及 Excel OOXML 溯源水印集成测试。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class LicenseIntegrationTest {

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

    @Test
    public void testLicenseStatusRequiresJwtAndReturnsDetails() throws Exception {
        mockMvc.perform(get("/api/license/status"))
                .andExpect(status().isUnauthorized());

        String adminToken = jwtTokenService.createToken(userService.loadLoginUserByUsername("admin"));
        mockMvc.perform(get("/api/license/status")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.licenseId").value(coreRuntime.status().getLicenseId()))
                .andExpect(jsonPath("$.data.customer").value(coreRuntime.status().getCustomer()));
    }

    @Test
    public void testThreeSxssfExportsContainOoxmlLicenseWatermark() throws Exception {
        LoadProject proj = new LoadProject();
        proj.setProjectCode("PROJ-WM-" + System.currentTimeMillis());
        proj.setProjectName("水印测试项目");
        proj.setDefaultYear(2026);
        Long pid = projectService.createProject(proj).getProjectId();

        // 准备 1 天原始负荷并执行 8760 模拟，验证 LoadSimulationService.exportExcel 水印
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
        assertHasWatermark(loadExcel);

        PvStorageSimulationRequest pvReq = new PvStorageSimulationRequest();
        pvReq.setProjectId(pid);
        pvReq.setSimYear(2026);
        byte[] pvExcel = pvEss8760EngineService.exportExcel(pvReq);
        assertHasWatermark(pvExcel);

        byte[] treeExcel = projectTreeSummaryService.exportTreeSummaryExcel(pid, 2026, false, false, null, "INDEPENDENT_SUM");
        assertHasWatermark(treeExcel);
    }

    private void assertHasWatermark(byte[] xlsxBytes) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
            POIXMLProperties.CustomProperties custom = wb.getProperties().getCustomProperties();
            Assertions.assertNotNull(custom.getProperty("LoadSim-LicensedTo"));
            Assertions.assertNotNull(custom.getProperty("LoadSim-LicenseId"));
            Assertions.assertNotNull(custom.getProperty("LoadSim-DeliveryId"));
            Assertions.assertEquals(coreRuntime.status().getLicenseId(), custom.getProperty("LoadSim-LicenseId").getLpwstr());
        }
    }

    @Test
    public void testTamperExpirationFingerprintRollbackAndOverallInterception(@TempDir Path tempDir) throws Exception {
        Path toolJar = locateRepoFile("tools/license-tool/target/license-tool.jar");
        Path privKey = locateRepoFile("tools/license-tool/keys/K2026A_private.pem");
        Assumptions.assumeTrue(toolJar != null && privKey != null, "仅在存在 license-tool 与测试私钥的研发环境执行");

        // 1. 缺失文件 -> L001
        LicenseException missingEx = Assertions.assertThrows(LicenseException.class,
                () -> LoadSimCore.bootstrap(tempDir.resolve("not_exists.lic"), tempDir.resolve("s1.state")));
        Assertions.assertEquals("L001", missingEx.getCode());

        // 2. 正常签发（仅含 loadsim）与整体拦截验证
        Path loadsimOnlyLic = tempDir.resolve("loadsim_only.lic");
        issueByTool(toolJar, privKey, loadsimOnlyLic, "loadsim",
                LocalDate.now().plusDays(30).toString(), 15, "NONE", "", "");
        CoreRuntime restrictedRt = LoadSimCore.bootstrap(loadsimOnlyLic, tempDir.resolve("s2.state"));

        MockMvc guardedMvc = MockMvcBuilders
                .standaloneSetup(new DummyEndpoints())
                .addInterceptors(new LicenseInterceptor(restrictedRt))
                .setControllerAdvice(new CorsAndExceptionConfig(Mockito.mock(SysAuditLogService.class)))
                .build();

        // loadsim、/api/license/**、/api/auth/**、/api/public/streetlight-share/** 放行
        guardedMvc.perform(get("/api/loadsim/simulate/ping")).andExpect(status().isOk());
        guardedMvc.perform(get("/api/license/status")).andExpect(status().isOk());
        guardedMvc.perform(post("/api/auth/login")).andExpect(status().isOk());
        guardedMvc.perform(get("/api/public/streetlight-share/demo-token/bootstrap")).andExpect(status().isOk());

        // pvstorage 未授权 -> 光储、热泵策略、项目树汇总全部整体拦截 403 + L005
        guardedMvc.perform(get("/api/pv-storage/default-config"))
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("L005")));
        guardedMvc.perform(post("/api/loadsim/dataset/heatpump-strategy/calculate"))
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("L005")));
        guardedMvc.perform(post("/api/loadsim/project/tree-summary/execute"))
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("L005")));

        // rooftop 与 pvestimate 互相隔离，均应拦截
        guardedMvc.perform(get("/api/pv/rooftop-capacity/defaults"))
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("L005")));
        guardedMvc.perform(post("/api/pv/estimate"))
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("L005")));

        // 验证 pvestimate 启用时，/api/pv/rooftop-capacity/** 仍被准确拦截（不被 /api/pv/** 误放行）
        Path pvEstOnlyLic = tempDir.resolve("pvest_only.lic");
        issueByTool(toolJar, privKey, pvEstOnlyLic, "pvestimate",
                LocalDate.now().plusDays(30).toString(), 15, "NONE", "", "");
        CoreRuntime pvEstRt = LoadSimCore.bootstrap(pvEstOnlyLic, tempDir.resolve("s_pvest.state"));
        MockMvc pvEstMvc = MockMvcBuilders
                .standaloneSetup(new DummyEndpoints())
                .addInterceptors(new LicenseInterceptor(pvEstRt))
                .setControllerAdvice(new CorsAndExceptionConfig(Mockito.mock(SysAuditLogService.class)))
                .build();
        pvEstMvc.perform(post("/api/pv/estimate")).andExpect(status().isOk());
        pvEstMvc.perform(get("/api/pv/weather-grids")).andExpect(status().isOk());
        pvEstMvc.perform(get("/api/pv/rooftop-capacity/defaults"))
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("L005")));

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

        // 恢复主测试上下文中的全局 runtime，避免影响后续测试
        String envLic = System.getenv("LOADSIM_LICENSE_PATH");
        if (envLic != null && !envLic.trim().isEmpty()) {
            String envState = System.getenv("LOADSIM_LICENSE_STATE_PATH");
            LoadSimCore.bootstrap(Paths.get(envLic), envState != null && !envState.trim().isEmpty() ? Paths.get(envState) : null);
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
        @GetMapping("/api/public/streetlight-share/demo-token/bootstrap") public String slShare() { return "ok"; }
    }
}
