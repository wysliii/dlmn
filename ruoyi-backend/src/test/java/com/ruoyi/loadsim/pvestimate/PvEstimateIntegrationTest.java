package com.ruoyi.loadsim.pvestimate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadCategorizedDataset;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadProjectModuleConfig;
import com.ruoyi.loadsim.domain.WeatherGridIndex;
import com.ruoyi.loadsim.mapper.LoadCategorizedDatasetMapper;
import com.ruoyi.loadsim.mapper.LoadProjectModuleConfigMapper;
import com.ruoyi.loadsim.mapper.WeatherGridIndexMapper;
import com.ruoyi.loadsim.pvestimate.config.PvCalcClientConfig;
import com.ruoyi.loadsim.pvestimate.config.PvCalcProperties;
import com.ruoyi.loadsim.pvestimate.dto.PythonPvSimulateRequest;
import com.ruoyi.loadsim.pvestimate.exception.PvEstimateException;
import com.ruoyi.loadsim.pvestimate.service.PythonPvCalcClient;
import com.ruoyi.loadsim.pvestimate.service.WeatherGridMatcherService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.system.service.SysUserService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 光伏发电量测算模块全链路集成测试（H2 + 本地 HttpServer 模拟 Python 微服务 + Mock Redis）
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class PvEstimateIntegrationTest {

    private static HttpServer pythonStubServer;
    private static int stubPort;
    private static final AtomicInteger PYTHON_CALL_COUNT = new AtomicInteger(0);
    private static final Queue<StubPlan> STUB_QUEUE = new ConcurrentLinkedQueue<>();
    private static volatile String lastPythonRequestBody = "";

    private final Map<String, String> fakeRedisStore = new ConcurrentHashMap<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private WeatherGridIndexMapper weatherGridIndexMapper;

    @Autowired
    private WeatherGridMatcherService weatherGridMatcherService;

    @Autowired
    private SysUserService userService;

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired
    private LoadProjectModuleConfigMapper moduleConfigMapper;

    @Autowired
    private LoadCategorizedDatasetMapper categorizedDatasetMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private StringRedisTemplate stringRedisTemplate;

    private String authToken;

    private static class StubPlan {
        final int status;
        final String body;
        final long delayMs;

        StubPlan(int status, String body, long delayMs) {
            this.status = status;
            this.body = body;
            this.delayMs = delayMs;
        }
    }

    @BeforeAll
    static void startStubServer() throws IOException {
        pythonStubServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stubPort = pythonStubServer.getAddress().getPort();
        pythonStubServer.createContext("/api/v1/pv/simulate", PvEstimateIntegrationTest::handleSimulateRequest);
        pythonStubServer.start();
    }

    @AfterAll
    static void stopStubServer() {
        if (pythonStubServer != null) {
            pythonStubServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void overrideProperties(DynamicPropertyRegistry registry) {
        registry.add("pv.estimate.python-service-url", () -> "http://127.0.0.1:" + stubPort);
        registry.add("pv.estimate.cache-enabled", () -> "true");
        registry.add("pv.estimate.cache-ttl-hours", () -> "24");
        registry.add("pv.estimate.max-retries", () -> "1");
        registry.add("pv.estimate.read-timeout-ms", () -> "5000");
    }

    private static void handleSimulateRequest(HttpExchange exchange) throws IOException {
        PYTHON_CALL_COUNT.incrementAndGet();
        lastPythonRequestBody = readAllUtf8(exchange.getRequestBody());

        StubPlan next = STUB_QUEUE.poll();
        int status = 200;
        String respBody;
        if (next != null) {
            if (next.delayMs > 0) {
                try {
                    Thread.sleep(next.delayMs);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            status = next.status;
            respBody = next.body;
        } else {
            respBody = buildDefaultPythonJson();
        }

        byte[] bytes = respBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String readAllUtf8(InputStream is) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int len;
        while ((len = is.read(buf)) != -1) {
            out.write(buf, 0, len);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String buildDefaultPythonJson() {
        List<Double> monthly = new ArrayList<>(12);
        for (int i = 0; i < 12; i++) {
            monthly.add(9600.0 + i);
        }
        List<Double> hourly = new ArrayList<>(8760);
        for (int i = 0; i < 8760; i++) {
            int hourOfDay = i % 24;
            hourly.add((hourOfDay >= 8 && hourOfDay <= 16) ? 25.0 : 0.0);
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("annual_ac_kwh", 115200.5);
            payload.put("specific_yield_kwh_per_kwp", 1152.01);
            payload.put("performance_ratio", 0.8125);
            payload.put("capacity_factor", 0.1315);
            payload.put("monthly_ac_kwh", monthly);
            payload.put("hourly_ac_kw", hourly);
            return new ObjectMapper().writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    @BeforeEach
    void setupState() throws Exception {
        PYTHON_CALL_COUNT.set(0);
        STUB_QUEUE.clear();
        lastPythonRequestBody = "";
        fakeRedisStore.clear();

        jdbcTemplate.execute("DELETE FROM weather_grid_index");
        insertGrid("310100", "上海市", "上海市", "31.230400", "121.473700", "10.00", "PVGIS",
                "/data/weather/310100_31.2304_121.4737.csv", "sha_shanghai");
        insertGrid("110100", "北京市", "北京市", "39.904200", "116.407400", "43.00", "NSRDB",
                "/data/weather/110100_39.9042_116.4074.csv", "sha_beijing");
        insertGrid("653101", "新疆维吾尔自治区", "喀什市", "39.467700", "75.989700", "1290.00", "PVGIS",
                "/data/weather/653101_39.4677_75.9897.csv", "sha_kashi");

        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = Mockito.mock(ValueOperations.class);
        Mockito.when(stringRedisTemplate.opsForValue()).thenReturn(valueOps);
        Mockito.when(valueOps.get(anyString())).thenAnswer(inv -> fakeRedisStore.get(inv.getArgument(0, String.class)));
        Mockito.doAnswer(inv -> {
            String key = inv.getArgument(0, String.class);
            String val = inv.getArgument(1, String.class);
            fakeRedisStore.put(key, val);
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));

        authToken = obtainOperatorToken();
    }

    private void insertGrid(
            String regionCode,
            String province,
            String city,
            String lat,
            String lon,
            String altitude,
            String dataSource,
            String filePath,
            String sha256) {
        WeatherGridIndex entity = new WeatherGridIndex();
        entity.setRegionCode(regionCode);
        entity.setProvince(province);
        entity.setCity(city);
        entity.setLat(new BigDecimal(lat));
        entity.setLon(new BigDecimal(lon));
        entity.setAltitude(new BigDecimal(altitude));
        entity.setDataSource(dataSource);
        entity.setFilePath(filePath);
        entity.setRowCount(8760);
        entity.setChecksumSha256(sha256);
        entity.setStatus("READY");
        weatherGridIndexMapper.insert(entity);
    }

    private String obtainOperatorToken() throws Exception {
        String uname = "pv_est_op_" + System.nanoTime();
        userService.createUser(uname, "光伏测算测试员", "Pass@123456", "operator", "集成测试账号");
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"username\":\"%s\",\"password\":\"Pass@123456\"}", uname)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
    }

    @Test
    public void testNearestGridMatchingAndSparseFallback() {
        // 苏州 (31.2989, 120.5853) 在外接矩形 2° 内直接命中上海
        WeatherGridMatcherService.MatchedGridResult suzhouMatch =
                weatherGridMatcherService.matchNearest(31.2989, 120.5853);
        Assertions.assertEquals("310100", suzhouMatch.getGrid().getRegionCode());
        Assertions.assertTrue(suzhouMatch.getDistanceKm() > 70.0 && suzhouMatch.getDistanceKm() < 100.0);

        // 和田 (37.1142, 79.9222) 在 2° 框外（距喀什约 431 km < 1000 km），自动触发稀疏全表回退并匹配至喀什
        WeatherGridMatcherService.MatchedGridResult sparseMatch =
                weatherGridMatcherService.matchNearest(37.1142, 79.9222);
        Assertions.assertEquals("653101", sparseMatch.getGrid().getRegionCode());
        Assertions.assertTrue(sparseMatch.getDistanceKm() > 400.0 && sparseMatch.getDistanceKm() < 500.0);

        // 大洋中心 (0.0, 0.0) 超出 maxMatchDistanceKm=1000km，应明确报错 404
        PvEstimateException outOfRange = Assertions.assertThrows(
                PvEstimateException.class,
                () -> weatherGridMatcherService.matchNearest(0.0, 0.0));
        Assertions.assertEquals(404, outOfRange.getStatusCode());
    }

    @Test
    public void testEstimateEndToEndWithWebClientAndRedis24hCache() throws Exception {
        String reqJson = "{"
                + "\"lat\":31.2989,"
                + "\"lon\":120.5853,"
                + "\"capacityKw\":100.0,"
                + "\"tilt\":25.0,"
                + "\"azimuth\":180.0,"
                + "\"lossesPct\":14.0,"
                + "\"dcAcRatio\":1.15"
                + "}";

        // 1. 首次请求：走 WebClient 调用 Python 桩并写入 Redis（TTL 24h）
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reqJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.cacheHit").value(false))
                .andExpect(jsonPath("$.data.coordinateSystem").value("WGS-84"))
                .andExpect(jsonPath("$.data.annualAcKwh").value(115200.5))
                .andExpect(jsonPath("$.data.specificYieldKwhPerKwp").value(1152.01))
                .andExpect(jsonPath("$.data.performanceRatio").value(0.8125))
                .andExpect(jsonPath("$.data.capacityFactor").value(0.1315))
                .andExpect(jsonPath("$.data.monthlyAcKwh.length()").value(12))
                .andExpect(jsonPath("$.data.hourlyAcKw.length()").value(8760))
                .andExpect(jsonPath("$.data.matchedGrid.regionCode").value("310100"))
                .andExpect(jsonPath("$.data.matchedGrid.dataSource").value("PVGIS"));

        Assertions.assertEquals(1, PYTHON_CALL_COUNT.get());
        JsonNode sentToPython = objectMapper.readTree(lastPythonRequestBody);
        Assertions.assertEquals(100.0, sentToPython.path("capacity_kw").asDouble(), 1e-6);
        Assertions.assertEquals(14.0, sentToPython.path("losses_pct").asDouble(), 1e-6);
        Assertions.assertEquals(1.15, sentToPython.path("dc_ac_ratio").asDouble(), 1e-6);
        Assertions.assertEquals(10.0, sentToPython.path("altitude").asDouble(), 1e-6);
        Assertions.assertEquals("/data/weather/310100_31.2304_121.4737.csv",
                sentToPython.path("weather_file_path").asText());
        Assertions.assertEquals("open_rack_glass_polymer", sentToPython.path("mounting_type").asText());
        Assertions.assertTrue(sentToPython.path("dc_losses_pct").isNull() || !sentToPython.has("dc_losses_pct"));
        Assertions.assertTrue(sentToPython.path("ac_losses_pct").isNull() || !sentToPython.has("ac_losses_pct"));
        Assertions.assertEquals(30, sentToPython.path("irradiance_time_offset_minutes").asInt());
        Assertions.assertEquals("PVGIS", sentToPython.path("data_source").asText());

        Mockito.verify(stringRedisTemplate.opsForValue(), Mockito.times(1))
                .set(anyString(), anyString(), eq(Duration.ofHours(24)));

        // 2. 相同参数二次请求：命中 Redis 缓存，不触发 Python 调用
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reqJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.cacheHit").value(true))
                .andExpect(jsonPath("$.data.annualAcKwh").value(115200.5));

        Assertions.assertEquals(1, PYTHON_CALL_COUNT.get());

        // 3. 修改倾角为 30.0°：生成新缓存 Key，回源 Python
        String changedTiltJson = reqJson.replace("\"tilt\":25.0", "\"tilt\":30.0");
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changedTiltJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.cacheHit").value(false));

        Assertions.assertEquals(2, PYTHON_CALL_COUNT.get());

        // 4. 修改安装方式 mountingType：生成新缓存 Key 并透传到 Python
        String changedMountingJson = "{"
                + "\"lat\":31.2989,"
                + "\"lon\":120.5853,"
                + "\"capacityKw\":100.0,"
                + "\"tilt\":30.0,"
                + "\"azimuth\":180.0,"
                + "\"lossesPct\":14.0,"
                + "\"dcAcRatio\":1.15,"
                + "\"mountingType\":\"insulated_back_glass_polymer\""
                + "}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changedMountingJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.cacheHit").value(false));

        Assertions.assertEquals(3, PYTHON_CALL_COUNT.get());
        JsonNode sentMounting = objectMapper.readTree(lastPythonRequestBody);
        Assertions.assertEquals("insulated_back_glass_polymer", sentMounting.path("mounting_type").asText());

        // 5. 指定细分 dcLossesPct / acLossesPct：先 miss 回源透传，再请求命中缓存
        String splitLossJson = "{"
                + "\"lat\":31.2989,"
                + "\"lon\":120.5853,"
                + "\"capacityKw\":100.0,"
                + "\"tilt\":30.0,"
                + "\"azimuth\":180.0,"
                + "\"lossesPct\":14.0,"
                + "\"dcAcRatio\":1.15,"
                + "\"mountingType\":\"insulated_back_glass_polymer\","
                + "\"dcLossesPct\":10.5,"
                + "\"acLossesPct\":3.5"
                + "}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(splitLossJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.cacheHit").value(false));

        Assertions.assertEquals(4, PYTHON_CALL_COUNT.get());
        JsonNode sentSplitLoss = objectMapper.readTree(lastPythonRequestBody);
        Assertions.assertEquals(10.5, sentSplitLoss.path("dc_losses_pct").asDouble(), 1e-6);
        Assertions.assertEquals(3.5, sentSplitLoss.path("ac_losses_pct").asDouble(), 1e-6);

        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(splitLossJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.cacheHit").value(true));

        Assertions.assertEquals(4, PYTHON_CALL_COUNT.get());

        // 6. 指定半集成架空屋顶 + 温度系数 gammaPdc + 逆变器启动阈值 inverterStartupPct：先 miss 透传再命中缓存
        String semiRooftopJson = "{"
                + "\"lat\":31.2989,"
                + "\"lon\":120.5853,"
                + "\"capacityKw\":100.0,"
                + "\"tilt\":30.0,"
                + "\"azimuth\":180.0,"
                + "\"lossesPct\":14.0,"
                + "\"dcAcRatio\":1.15,"
                + "\"mountingType\":\"semi_integrated_rooftop\","
                + "\"gammaPdc\":-0.003,"
                + "\"inverterStartupPct\":1.0"
                + "}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(semiRooftopJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.cacheHit").value(false));

        Assertions.assertEquals(5, PYTHON_CALL_COUNT.get());
        JsonNode sentSemiRooftop = objectMapper.readTree(lastPythonRequestBody);
        Assertions.assertEquals("semi_integrated_rooftop", sentSemiRooftop.path("mounting_type").asText());
        Assertions.assertEquals(-0.003, sentSemiRooftop.path("gamma_pdc").asDouble(), 1e-6);
        Assertions.assertEquals(1.0, sentSemiRooftop.path("inverter_startup_pct").asDouble(), 1e-6);

        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(semiRooftopJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.cacheHit").value(true));

        Assertions.assertEquals(5, PYTHON_CALL_COUNT.get());
    }

    @Test
    public void testRedisUnavailableFailOpenDegradation() throws Exception {
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> brokenOps = Mockito.mock(ValueOperations.class);
        Mockito.when(stringRedisTemplate.opsForValue()).thenReturn(brokenOps);
        Mockito.when(brokenOps.get(anyString())).thenThrow(new RedisConnectionFailureException("Redis down"));
        Mockito.doThrow(new RedisConnectionFailureException("Redis down"))
                .when(brokenOps).set(anyString(), anyString(), any(Duration.class));

        String reqJson = "{\"lat\":39.91,\"lon\":116.41,\"capacityKw\":50.0,\"tilt\":32.0,\"azimuth\":180.0}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reqJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.cacheHit").value(false))
                .andExpect(jsonPath("$.data.matchedGrid.regionCode").value("110100"));

        Assertions.assertEquals(1, PYTHON_CALL_COUNT.get());
        JsonNode sentToPython = objectMapper.readTree(lastPythonRequestBody);
        Assertions.assertEquals("NSRDB", sentToPython.path("data_source").asText());
        Assertions.assertEquals(0, sentToPython.path("irradiance_time_offset_minutes").asInt());
    }

    @Test
    public void testPythonUpstream404RetryOn500AndTimeout504() throws Exception {
        String reqJson = "{\"lat\":39.47,\"lon\":75.99,\"capacityKw\":80.0,\"tilt\":35.0,\"azimuth\":180.0}";

        // 1. 下游返回 404 WEATHER_FILE_NOT_FOUND -> 透传 404 错误码，不重试
        STUB_QUEUE.add(new StubPlan(404, "{\"code\":\"WEATHER_FILE_NOT_FOUND\",\"message\":\"文件未挂载\"}", 0));
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reqJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(404));
        Assertions.assertEquals(1, PYTHON_CALL_COUNT.get());

        // 2. 下游首次 500、第二次 200 -> 验证 max-retries=1 自动重试恢复
        PYTHON_CALL_COUNT.set(0);
        STUB_QUEUE.add(new StubPlan(500, "{\"code\":\"INTERNAL\",\"message\":\"transient\"}", 0));
        STUB_QUEUE.add(new StubPlan(200, buildDefaultPythonJson(), 0));
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reqJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.matchedGrid.regionCode").value("653101"));
        Assertions.assertEquals(2, PYTHON_CALL_COUNT.get());

        // 3. 独立短超时客户端验证 504 响应超时兜底
        PvCalcProperties shortProps = new PvCalcProperties();
        shortProps.setPythonServiceUrl("http://127.0.0.1:" + stubPort);
        shortProps.setConnectTimeoutMs(500);
        shortProps.setReadTimeoutMs(500);
        shortProps.setMaxRetries(0);
        WebClient shortWebClient = new PvCalcClientConfig().pvCalcWebClient(shortProps);
        PythonPvCalcClient shortClient = new PythonPvCalcClient(shortWebClient, shortProps, objectMapper);

        STUB_QUEUE.add(new StubPlan(200, buildDefaultPythonJson(), 1500));
        PythonPvSimulateRequest simReq = PythonPvSimulateRequest.builder()
                .lat(39.47)
                .lon(75.99)
                .altitude(1290.0)
                .capacityKw(80.0)
                .tilt(35.0)
                .azimuth(180.0)
                .lossesPct(14.0)
                .dcAcRatio(1.15)
                .weatherFilePath("/data/weather/653101_39.4677_75.9897.csv")
                .build();
        PvEstimateException timeoutEx = Assertions.assertThrows(
                PvEstimateException.class,
                () -> shortClient.simulate(simReq));
        Assertions.assertEquals(504, timeoutEx.getStatusCode());
    }

    @Test
    public void testValidationAndNearestGridEndpoint() throws Exception {
        // 越界参数校验返回 code=400
        String badJson = "{\"lat\":95.0,\"lon\":120.0,\"capacityKw\":-5.0,\"tilt\":25.0,\"azimuth\":400.0}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        // P0 新增枚举与直流/交流损耗越界校验返回 code=400
        String badMountingJson = "{\"lat\":31.23,\"lon\":121.47,\"capacityKw\":100.0,\"tilt\":25.0,\"mountingType\":\"invalid_mount\"}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badMountingJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        String badDcLossJson = "{\"lat\":31.23,\"lon\":121.47,\"capacityKw\":100.0,\"tilt\":25.0,\"dcLossesPct\":55.0}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badDcLossJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        String badAcLossJson = "{\"lat\":31.23,\"lon\":121.47,\"capacityKw\":100.0,\"tilt\":25.0,\"acLossesPct\":35.0}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badAcLossJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        String badGammaPositiveJson = "{\"lat\":31.23,\"lon\":121.47,\"capacityKw\":100.0,\"tilt\":25.0,\"gammaPdc\":0.003}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badGammaPositiveJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        String badGammaTooNegJson = "{\"lat\":31.23,\"lon\":121.47,\"capacityKw\":100.0,\"tilt\":25.0,\"gammaPdc\":-0.35}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badGammaTooNegJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        String badStartupJson = "{\"lat\":31.23,\"lon\":121.47,\"capacityKw\":100.0,\"tilt\":25.0,\"inverterStartupPct\":8.0}";
        mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badStartupJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        // 辅助预览接口 GET /api/pv/weather-grids/nearest & GET /api/pv/weather-grids
        mockMvc.perform(get("/api/pv/weather-grids/nearest")
                        .param("lat", "31.23")
                        .param("lon", "121.47")
                        .header("Authorization", "Bearer " + authToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.regionCode").value("310100"));

        mockMvc.perform(get("/api/pv/weather-grids")
                        .header("Authorization", "Bearer " + authToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(3));
    }

    @Test
    public void testProjectBindingSyncToBaselineAndPvStorageLinkage() throws Exception {
        String suffix = String.valueOf(System.nanoTime());
        LoadProject pA = new LoadProject();
        pA.setProjectCode("PV-EST-A-" + suffix);
        pA.setProjectName("光伏联动测试项目A");
        pA.setDefaultYear(2026);
        Long pidA = projectService.createProject(pA).getProjectId();

        LoadProject pB = new LoadProject();
        pB.setProjectCode("PV-EST-B-" + suffix);
        pB.setProjectName("光伏联动隔离项目B");
        pB.setDefaultYear(2026);
        Long pidB = projectService.createProject(pB).getProjectId();

        // 给项目 A 预先保存一个光储方案，验证后续 sync-baseline 能联动更新其 PV_BASELINE 与 pvBaseCapRef 并标记待重算
        Map<String, Object> oldPvForm = new LinkedHashMap<>();
        oldPvForm.put("projectId", pidA);
        oldPvForm.put("simYear", 2026);
        oldPvForm.put("pvInstalledCap", 187.0);
        oldPvForm.put("pvBaseCapRef", 187.0);
        moduleConfigService.savePayload(pidA, "PV_STORAGE",
                Collections.singletonMap("form", oldPvForm),
                Collections.singletonMap("kpi", Collections.singletonMap("totalPvGenKwh", 100.0)),
                "tester");

        // 1. 执行携带 projectId 的物理仿真测算（304 kWp）
        String estReqJson = "{"
                + "\"projectId\":" + pidA + ","
                + "\"lat\":31.2304,"
                + "\"lon\":121.4737,"
                + "\"capacityKw\":304.0,"
                + "\"tilt\":25.0,"
                + "\"azimuth\":180.0"
                + "}";
        MvcResult estRes = mockMvc.perform(post("/api/pv/estimate")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(estReqJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.hourlyAcKw.length()").value(8760))
                .andReturn();
        Map<?, ?> estResultMap = objectMapper.convertValue(
                objectMapper.readTree(estRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data"),
                Map.class);

        // 2. 保存并同步至当前项目光伏基准库 (PV_BASELINE) 与光储配置 (PV_STORAGE)
        Map<String, Object> estForm = new LinkedHashMap<>();
        estForm.put("capacityKw", 304.0);
        estForm.put("tilt", 25.0);
        estForm.put("azimuth", 180.0);
        estForm.put("dcAcRatio", 1.15);
        estForm.put("mountingType", "semi_integrated_rooftop");
        Map<String, Object> estConfig = new LinkedHashMap<>();
        estConfig.put("sourceCrs", "WGS-84");
        estConfig.put("inputLon", 121.4737);
        estConfig.put("inputLat", 31.2304);
        estConfig.put("wgsLon", 121.4737);
        estConfig.put("wgsLat", 31.2304);
        estConfig.put("form", estForm);

        Map<String, Object> syncBody = new LinkedHashMap<>();
        syncBody.put("projectId", pidA);
        syncBody.put("config", estConfig);
        syncBody.put("result", estResultMap);
        syncBody.put("setAsDefault", true);
        syncBody.put("syncToPvStorage", true);
        syncBody.put("syncInstalledCap", true);

        MvcResult syncRes = mockMvc.perform(post("/api/pv/estimate/sync-baseline")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(syncBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.syncedDatasetId").isNumber())
                .andExpect(jsonPath("$.data.pvStorageUpdated").value(true))
                .andReturn();
        long syncedDatasetId = objectMapper.readTree(syncRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("syncedDatasetId").asLong();

        // 3. 验证项目 A 已持久化 PV_ESTIMATE，项目 B 严格隔离为空
        mockMvc.perform(get("/api/pv/estimate/saved")
                        .header("Authorization", "Bearer " + authToken)
                        .param("projectId", String.valueOf(pidA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.exists").value(true))
                .andExpect(jsonPath("$.data.config.syncedDatasetId").value(syncedDatasetId))
                .andExpect(jsonPath("$.data.config.syncedReferenceCapKw").value(304.0));

        mockMvc.perform(get("/api/pv/estimate/saved")
                        .header("Authorization", "Bearer " + authToken)
                        .param("projectId", String.valueOf(pidB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.exists").value(false));

        // 4. 验证 shared-context 正确透传 pvEstimate 摘要与 PV_BASELINE 数据集
        mockMvc.perform(get("/api/loadsim/project/shared-context")
                        .header("Authorization", "Bearer " + authToken)
                        .param("projectId", String.valueOf(pidA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.pvEstimate.exists").value(true))
                .andExpect(jsonPath("$.data.pvEstimate.capacityKw").value(304.0))
                .andExpect(jsonPath("$.data.pvEstimate.syncedDatasetId").value(syncedDatasetId))
                .andExpect(jsonPath("$.data.categorizedDatasets.pvBaselineList.length()").value(1))
                .andExpect(jsonPath("$.data.categorizedDatasets.pvBaselineList[0].referenceCapKw").value(304.0))
                .andExpect(jsonPath("$.data.pvStorage.stale").value(true))
                .andExpect(jsonPath("$.data.pvStorage.pvInstalledCap").value(304.0));

        // 5. 验证光储 8760 仿真使用 EXISTING_SERVICE 时自动对齐数据集 referenceCapKw=304.0，即使请求携带默认 187.0 也不会比例失真
        // 桩数据为每天 8..16 点共 9 小时每小时 25.0 kW，全年 365 * 9 * 25.0 = 82125.0 kWh
        Map<String, Object> simReq304 = new LinkedHashMap<>();
        simReq304.put("projectId", pidA);
        simReq304.put("simYear", 2026);
        simReq304.put("pvInstalledCap", 304.0);
        simReq304.put("pvBaseCapRef", 187.0);
        simReq304.put("baseLoadSource", Collections.singletonMap("sourceMode", "BUILTIN_STRATEGY"));
        simReq304.put("heatPumpSource", Collections.singletonMap("sourceMode", "PENDING_ZERO"));
        simReq304.put("pvBaselineSource", Collections.singletonMap("sourceMode", "EXISTING_SERVICE"));

        mockMvc.perform(post("/api/pv-storage/simulate-8760")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(simReq304)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.kpi.totalPvGenKwh").value(org.hamcrest.Matchers.closeTo(82125.0, 1e-2)));

        // 将装机容量调整为 152.0 kWp（50%），总发电量应精确等比缩放至 41062.5 kWh
        simReq304.put("pvInstalledCap", 152.0);
        mockMvc.perform(post("/api/pv-storage/simulate-8760")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(simReq304)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.kpi.totalPvGenKwh").value(org.hamcrest.Matchers.closeTo(41062.5, 1e-2)));

        // 6. 验证只读访客 (viewer) 禁止调用 /save 和 /sync-baseline（返回 403）
        String viewerName = "pv_est_viewer_" + suffix;
        userService.createUser(viewerName, "只读访客", "Pass@123456", "viewer", "只读权限校验");
        MvcResult viewerLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"username\":\"%s\",\"password\":\"Pass@123456\"}", viewerName)))
                .andExpect(status().isOk())
                .andReturn();
        String viewerToken = objectMapper.readTree(viewerLogin.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();

        mockMvc.perform(post("/api/pv/estimate/save")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(syncBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/pv/estimate/sync-baseline")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(syncBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 7. 验证级联删除项目 A 后，PV_ESTIMATE 与 PV_BASELINE 彻底清理且项目 B 不受影响
        projectService.deleteProject(pidA);
        long remainModA = moduleConfigMapper.selectCount(
                new LambdaQueryWrapper<LoadProjectModuleConfig>().eq(LoadProjectModuleConfig::getProjectId, pidA));
        long remainDsA = categorizedDatasetMapper.selectCount(
                new LambdaQueryWrapper<LoadCategorizedDataset>().eq(LoadCategorizedDataset::getProjectId, pidA));
        Assertions.assertEquals(0L, remainModA);
        Assertions.assertEquals(0L, remainDsA);
        Assertions.assertNotNull(projectService.getProject(pidB));
    }
}
