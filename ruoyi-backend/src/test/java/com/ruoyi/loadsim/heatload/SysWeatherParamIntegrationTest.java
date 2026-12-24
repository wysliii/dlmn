package com.ruoyi.loadsim.heatload;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.heatload.dto.HeatLoadDtos.*;
import com.ruoyi.loadsim.heatload.engine.HeatLoadEnums;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.system.domain.SysWeatherParam;
import com.ruoyi.system.service.SysUserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 运维管理 - GB 50736-2012 内蒙古气象参数库 CRUD、RBAC 与热负荷计算器实时联动集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class SysWeatherParamIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JwtTokenService jwtTokenService;
    @Autowired
    private SysUserService userService;

    private String tokenFor(String username) {
        return jwtTokenService.createToken(userService.loadLoginUserByUsername(username));
    }

    @Test
    public void testSeedCrudLiveHeatLoadSyncAndResetDefaults() throws Exception {
        String adminToken = tokenFor("admin");
        String viewerToken = tokenFor("viewer");

        // 1. 验证开机已自动初始化 GB 50736-2012 内蒙古 14 城完整气象参数
        MvcResult listRes = mockMvc.perform(get("/api/ops/weather-param/list")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode listData = objectMapper.readTree(listRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        Assertions.assertTrue(listData.size() >= 14);

        JsonNode linhe = findByField(listData, "cityKey", "BAYANNUR_LINHE");
        Assertions.assertNotNull(linhe);
        Assertions.assertEquals("53513", linhe.path("stationId").asText());
        Assertions.assertEquals(-15.3, linhe.path("heatingOutdoorTempC").asDouble(), 0.01);
        Assertions.assertEquals(-9.9, linhe.path("winterVentilationTempC").asDouble(), 0.01);
        Assertions.assertEquals(-19.1, linhe.path("winterAcTempC").asDouble(), 0.01);
        Assertions.assertEquals(157, linhe.path("daysLe5c").asInt());

        // 2. viewer 可调用 /active，但禁止访问管理增删改接口 (code=403)
        mockMvc.perform(get("/api/ops/weather-param/active")
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        SysWeatherParam custom = new SysWeatherParam();
        custom.setCityKey("NM_TULIHE_TEST");
        custom.setLeagueCity("呼伦贝尔市");
        custom.setCityName("呼伦贝尔(图里河)");
        custom.setStationName("图里河");
        custom.setStationId("50434");
        custom.setHeatingOutdoorTempC(-34.9);
        custom.setWinterAvgWindSpeed(1.9);
        custom.setElevationM(732.6);
        custom.setAliases("图里河,根河");

        mockMvc.perform(post("/api/ops/weather-param")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(custom)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 3. admin 新增旗县台站，热负荷计算器 params 与 calculate 接口立刻识别并自动按 -34.9℃ 计算
        MvcResult createRes = mockMvc.perform(post("/api/ops/weather-param")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(custom)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        long createdId = objectMapper.readTree(createRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("id").asLong();
        Assertions.assertTrue(createdId > 0);

        MvcResult hlParamsRes = mockMvc.perform(get("/api/loadsim/heat-load/params")
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode hlCities = objectMapper.readTree(hlParamsRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("cities");
        JsonNode foundNew = findByField(hlCities, "key", "NM_TULIHE_TEST");
        Assertions.assertNotNull(foundNew);
        Assertions.assertEquals(-34.9, foundNew.path("outdoorTempC").asDouble(), 0.01);

        HeatLoadConfig calcCfg = HeatLoadCalculatorTest.buildExcelGoldenConfig();
        calcCfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE).getGlobal().setCityKey("NM_TULIHE_TEST");
        calcCfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE).getGlobal().setOutdoorTempC(null);
        MvcResult calcRes = mockMvc.perform(post("/api/loadsim/heat-load/calculate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(calcCfg)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode eff = objectMapper.readTree(calcRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("effectiveSummary");
        Assertions.assertEquals(-34.9, eff.path("outdoorTempC").asDouble(), 0.01);
        Assertions.assertTrue(eff.path("designLoadKw").asDouble() > 2000.0);

        // 4. 修改已有城市乌海温度并验证即时生效，随后一键恢复规范默认并清理测试条目
        JsonNode wuhai = findByField(listData, "cityKey", "WUHAI");
        Assertions.assertNotNull(wuhai);
        long wuhaiId = wuhai.path("id").asLong();
        SysWeatherParam wuhaiEdit = objectMapper.treeToValue(wuhai, SysWeatherParam.class);
        wuhaiEdit.setHeatingOutdoorTempC(-17.5);
        mockMvc.perform(put("/api/ops/weather-param/" + wuhaiId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(wuhaiEdit)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        calcCfg.getScenarios().get(HeatLoadEnums.SCENARIO_BASELINE).getGlobal().setCityKey("WUHAI");
        MvcResult wuhaiCalcRes = mockMvc.perform(post("/api/loadsim/heat-load/calculate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(calcCfg)))
                .andExpect(status().isOk())
                .andReturn();
        Assertions.assertEquals(-17.5, objectMapper.readTree(wuhaiCalcRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("effectiveSummary").path("outdoorTempC").asDouble(), 0.01);

        mockMvc.perform(post("/api/ops/weather-param/reset-defaults")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        mockMvc.perform(delete("/api/ops/weather-param/" + createdId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        // 确认乌海恢复为 -16.0 且图里河测试条目已清理
        MvcResult afterReset = mockMvc.perform(get("/api/loadsim/heat-load/params")
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode resetCities = objectMapper.readTree(afterReset.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("cities");
        Assertions.assertEquals(-16.0, findByField(resetCities, "key", "WUHAI").path("outdoorTempC").asDouble(), 0.01);
        Assertions.assertNull(findByField(resetCities, "key", "NM_TULIHE_TEST"));
    }

    private static JsonNode findByField(JsonNode arr, String field, String expected) {
        if (arr == null || !arr.isArray()) return null;
        for (JsonNode n : arr) {
            if (expected.equals(n.path(field).asText())) {
                return n;
            }
        }
        return null;
    }
}
