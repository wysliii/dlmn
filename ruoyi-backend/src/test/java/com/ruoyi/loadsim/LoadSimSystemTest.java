package com.ruoyi.loadsim;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.loadsim.controller.LoadSimulationController;
import com.ruoyi.loadsim.domain.*;
import com.ruoyi.loadsim.mapper.LoadAggregatedDataMapper;
import com.ruoyi.loadsim.mapper.LoadSimulated8760Mapper;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.DataQualityService;
import com.ruoyi.loadsim.service.LoadAggregationService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.loadsim.service.LoadSimulationService;
import com.ruoyi.loadsim.service.ManualDayDataService;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysUser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 多项目隔离的电力负荷同一时刻累加与 8760 小时高级时序模拟全链路集成测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
public class LoadSimSystemTest {

    @Autowired
    private LoadProjectService projectService;

    @Autowired
    private LoadRawImportService rawImportService;

    @Autowired
    private LoadAggregationService aggregationService;

    @Autowired
    private LoadSimulationService simulationService;

    @Autowired
    private LoadSimulationController simulationController;

    @Autowired
    private DataQualityService dataQualityService;

    @Autowired
    private ManualDayDataService manualDayDataService;

    @Autowired
    private CalendarService calendarService;

    @Autowired
    private LoadAggregatedDataMapper aggregatedDataMapper;

    @Autowired
    private LoadSimulated8760Mapper simulated8760Mapper;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private MockMvc mockMvc;

    @Test
    public void testMultiProjectSameTimeAggregationAnd8760Simulation() {
        List<LoadProject> projects = projectService.listProjects();
        Assertions.assertFalse(projects.isEmpty());
        Long proj1Id = projects.get(0).getProjectId();

        // 1. 验证在项目1下再导入同一天 (2026-07-21) 的第2块电表数据测试同一时刻相加
        String meter2July21 =
                "数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n" +
                "2026-07-21,表计采样,00:00,0.2105,0.0312\n" +
                "2026-07-21,表计采样,01:00,0.1984,0.0298\n" +
                "2026-07-21,表计采样,02:00,0.1850,0.0285\n" +
                "2026-07-21,表计采样,03:00,0.1812,0.0279\n" +
                "2026-07-21,表计采样,04:00,0.1920,0.0291\n" +
                "2026-07-21,表计采样,05:00,0.2055,0.0304\n" +
                "2026-07-21,表计采样,06:00,0.2340,0.0341\n" +
                "2026-07-21,表计采样,07:00,0.2890,0.0412\n" +
                "2026-07-21,表计采样,08:00,0.3840,0.0520\n" +
                "2026-07-21,表计采样,09:00,0.4520,0.0615\n" +
                "2026-07-21,表计采样,10:00,0.5120,0.0680\n" +
                "2026-07-21,表计采样,11:00,0.5340,0.0710\n" +
                "2026-07-21,表计采样,12:00,0.4680,0.0620\n" +
                "2026-07-21,表计采样,13:00,0.3950,0.0530\n" +
                "2026-07-21,表计采样,14:00,0.4120,0.0550\n" +
                "2026-07-21,表计采样,15:00,0.5460,0.0725\n" +
                "2026-07-21,表计采样,16:00,0.5890,0.0782\n" +
                "2026-07-21,表计采样,17:00,0.5620,0.0745\n" +
                "2026-07-21,表计采样,18:00,0.4430,0.0590\n" +
                "2026-07-21,表计采样,19:00,0.3760,0.0498\n" +
                "2026-07-21,表计采样,20:00,0.3420,0.0452\n" +
                "2026-07-21,表计采样,21:00,0.3150,0.0418\n" +
                "2026-07-21,表计采样,22:00,0.2680,0.0365\n" +
                "2026-07-21,表计采样,23:00,0.2310,0.0320";

        rawImportService.importCsvText(proj1Id, meter2July21, "2026-07-21_2号表计负荷表.csv", "2号配变表计", "测试同项目同日同时刻相加");

        // 2. 校验项目1下 2026-07-21 同一时刻累加结果
        Map<LocalDate, Map<Integer, LoadAggregatedData>> aggMap = aggregationService.getKnownAggregatedMap(proj1Id);
        Map<Integer, LoadAggregatedData> july21Agg = aggMap.get(LocalDate.of(2026, 7, 21));
        Assertions.assertNotNull(july21Agg);
        Assertions.assertEquals(24, july21Agg.size());
        Assertions.assertEquals(0, new BigDecimal("0.5612").compareTo(july21Agg.get(0).getTotalActivePower()));
        Assertions.assertEquals(0, new BigDecimal("-0.0024").compareTo(july21Agg.get(9).getTotalReactivePower()));
        Assertions.assertEquals(2, july21Agg.get(0).getSourceTableCount());

        // 3. 运行 STL_FOURIER_AR 高级时序模型为项目1生成 8760 小时负荷表
        SimulationRequestDto req = new SimulationRequestDto();
        req.setProjectId(proj1Id);
        req.setTaskName("项目1-8760小时生成");
        req.setSimYear(2026);
        req.setAlgorithmCode("STL_FOURIER_AR");
        req.setNeighborK(3);
        req.setArRho(0.55);
        req.setNoiseSigma(0.0);
        req.setStrict8760(true);

        LoadSimTask task = simulationService.generate8760Simulation(req);
        Assertions.assertNotNull(task.getTaskId());
        Assertions.assertEquals(8760, task.getTotalHours());

        // 4. 校验标准 5 列格式 CSV 导出 (1行表头 + 8760行数据 = 8761行，严格5列：数据日期,采样方式,时间,总有功功率(W),总无功功率(W))
        byte[] csvBytes = simulationService.exportCsvBytes(proj1Id, task.getTaskId(), false);
        String csvText = new String(csvBytes, StandardCharsets.UTF_8).replace("\uFEFF", "").trim();
        String[] csvLines = csvText.split("\\r?\\n");
        Assertions.assertEquals(8761, csvLines.length);
        Assertions.assertEquals("数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)", csvLines[0]);
        Assertions.assertEquals(5, csvLines[1].split(",").length);
    }

    @Test
    public void testSubHourAveragingMeterDedupAndQualityExclusion() {
        LoadProject p = new LoadProject();
        p.setProjectCode("PROJ-QA-" + System.currentTimeMillis());
        p.setProjectName("质量检查测试项目");
        p.setDefaultYear(2026);
        Long pid = projectService.createProject(p).getProjectId();

        // 1. 模拟15分钟采样(96点/天)：同一小时4个点应求平均(100W)而非累加(400W)
        StringBuilder normalDayCsv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            double power = ((h >= 8 && h <= 17) ? 200.0 : 80.0) + (h % 5) * 3.0;
            for (int m = 0; m < 60; m += 15) {
                normalDayCsv.append(String.format("2026-03-02,表计采样,%02d:%02d,%.2f,10.00\n", h, m, power));
            }
        }
        rawImportService.importCsvText(pid, normalDayCsv.toString(), "m1_0302.csv", "1号表", "M01", "15分钟采样");
        // 同表计编码 M01 重复导入同一天不应翻倍，应去重
        rawImportService.importCsvText(pid, normalDayCsv.toString(), "m1_0302_dup.csv", "1号表", "M01", "重复导入");

        // 2. 导入一个夜间大于白天的异常日 (2026-03-03)
        StringBuilder nightHighCsv = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            double power = (h <= 5) ? 500.0 : 100.0;
            nightHighCsv.append(String.format("2026-03-03,表计采样,%02d:00,%.2f,10.00\n", h, power));
        }
        rawImportService.importCsvText(pid, nightHighCsv.toString(), "m1_0303.csv", "1号表", "M01", "夜间异常");

        Map<LocalDate, Map<Integer, LoadAggregatedData>> agg = aggregationService.getKnownAggregatedMap(pid);
        Assertions.assertEquals(0, new BigDecimal("200.000000").compareTo(agg.get(LocalDate.of(2026, 3, 2)).get(10).getTotalActivePower()));
        Assertions.assertEquals(1, agg.get(LocalDate.of(2026, 3, 2)).get(10).getSourceTableCount());

        // 3. 执行数据质量扫描，应检出 R4_NIGHT_HIGHER_DAY
        Map<String, Object> scanRes = dataQualityService.scanProjectQuality(pid, true);
        @SuppressWarnings("unchecked")
        List<LoadQualityIssue> issues = (List<LoadQualityIssue>) scanRes.get("issues");
        Assertions.assertTrue(issues.stream().anyMatch(i -> "R4_NIGHT_HIGHER_DAY".equals(i.getRuleCode())));

        // 4. 人工将 2026-03-03 标为异常剔除，确认其不参与8760模拟参考池
        dataQualityService.handleDate(pid, LocalDate.of(2026, 3, 3), "EXCLUDE", "tester");

        SimulationRequestDto req = new SimulationRequestDto();
        req.setProjectId(pid);
        req.setSimYear(2026);
        req.setStrict8760(true);
        LoadSimTask task = simulationService.generate8760Simulation(req);
        Assertions.assertEquals(8760, task.getTotalHours());
        // 仅2026-03-02为实测原值，2026-03-03被剔除后由模型模拟填充
        Assertions.assertEquals(1, task.getKnownDaysCount());
    }

    @Test
    public void testManualDayDataStorageAggregationAnd8760Priority() {
        LoadProject p = new LoadProject();
        p.setProjectCode("PROJ-MANUAL-" + System.currentTimeMillis());
        p.setProjectName("手动录入负荷测试项目");
        p.setDefaultYear(2026);
        Long pid = projectService.createProject(p).getProjectId();

        // 1. 创建包含 24 小时负荷值的手动录入日 (2026-08-15)
        List<Double> aug15Values = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            // 构造明显特征：早晚高峰
            double val = (h >= 9 && h <= 11) ? 350.0 : ((h >= 14 && h <= 16) ? 420.0 : 120.0);
            aug15Values.add(val);
        }

        ManualDayDataDto dto = new ManualDayDataDto();
        dto.setProjectId(pid);
        dto.setDate(LocalDate.of(2026, 8, 15));
        dto.setHourlyValues(aug15Values);
        dto.setRemark("8月15日夏季典型负荷手动录入");

        ManualDayData saved = manualDayDataService.saveManualDay(dto);
        Assertions.assertNotNull(saved.getId());

        // 验证可从数据库列表中查询到该记录
        List<ManualDayData> list = manualDayDataService.listManualDays(pid);
        Assertions.assertEquals(1, list.size());
        Assertions.assertEquals(LocalDate.of(2026, 8, 15), list.get(0).getDataDate());
        Assertions.assertEquals(24, list.get(0).parseHourlyValuesList().size());

        // 2. 验证 LoadAggregationService 自动将手动日数据并入聚合数据集
        Map<LocalDate, Map<Integer, LoadAggregatedData>> aggMap = aggregationService.getKnownAggregatedMap(pid);
        Assertions.assertTrue(aggMap.containsKey(LocalDate.of(2026, 8, 15)));
        Map<Integer, LoadAggregatedData> aug15Agg = aggMap.get(LocalDate.of(2026, 8, 15));
        Assertions.assertEquals(24, aug15Agg.size());
        Assertions.assertEquals("手工录入", aug15Agg.get(0).getSampleMode());
        Assertions.assertEquals(0, new BigDecimal("420.000000").compareTo(aug15Agg.get(15).getTotalActivePower()));

        // 3. 执行 8760 模拟生成，验证缺失日补全中优先使用手动提供的完整日数据 (MANUAL/MANUAL_DIRECT)
        SimulationRequestDto simReq = new SimulationRequestDto();
        simReq.setProjectId(pid);
        simReq.setSimYear(2026);
        simReq.setAlgorithmCode("STL_FOURIER_AR");
        simReq.setStrict8760(true);

        LoadSimTask simTask = simulationService.generate8760Simulation(simReq);
        Assertions.assertEquals(8760, simTask.getTotalHours());
        // 验证 knownDaysCount 计入了手动录入日
        Assertions.assertEquals(1, simTask.getKnownDaysCount());
        Assertions.assertEquals(364, simTask.getSimulatedDaysCount());

        // 查询 2026-08-15 这一天在 8760 结果表中的明细
        Map<String, Object> pageRes = simulationService.queryPage(
                pid, simTask.getTaskId(), 8, "2026-08-15", null, null, 1, 30);
        @SuppressWarnings("unchecked")
        List<LoadSimulated8760> aug15SimRows = (List<LoadSimulated8760>) pageRes.get("rows");
        Assertions.assertEquals(24, aug15SimRows.size());
        for (LoadSimulated8760 row : aug15SimRows) {
            Assertions.assertEquals("MANUAL", row.getDataSourceType());
            Assertions.assertEquals("MANUAL_DIRECT", row.getAlgorithmUsed());
            Assertions.assertEquals("手工录入", row.getSampleMode());
            Assertions.assertTrue(row.getRefDates().contains("手动录入 100%"));
        }
        Assertions.assertEquals(0, new BigDecimal("420.000000").compareTo(aug15SimRows.get(15).getActivePower()));

        // 4. 多次手动录入：再添加一天 2026-01-10 (冬季典型日)，验证提升参考效果
        List<Double> jan10Values = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            jan10Values.add(500.0); // 采暖恒定高负荷
        }
        ManualDayDataDto jan10Dto = new ManualDayDataDto();
        jan10Dto.setProjectId(pid);
        jan10Dto.setDate(LocalDate.of(2026, 1, 10));
        jan10Dto.setHourlyValues(jan10Values);
        jan10Dto.setRemark("1月10日冬季采暖负荷");
        manualDayDataService.saveManualDay(jan10Dto);

        List<ManualDayData> list2 = manualDayDataService.listManualDays(pid);
        Assertions.assertEquals(2, list2.size());

        // 重新生成 8760 模拟
        LoadSimTask task2 = simulationService.generate8760Simulation(simReq);
        Assertions.assertEquals(2, task2.getKnownDaysCount());
        Assertions.assertEquals(363, task2.getSimulatedDaysCount());

        // 验证 1月份的其他模拟日（如 2026-01-11）优先以同月的手动录入日 2026-01-10 作为参考
        Map<String, Object> jan11Page = simulationService.queryPage(
                pid, task2.getTaskId(), 1, "2026-01-11", null, null, 1, 30);
        @SuppressWarnings("unchecked")
        List<LoadSimulated8760> jan11Rows = (List<LoadSimulated8760>) jan11Page.get("rows");
        Assertions.assertEquals(24, jan11Rows.size());
        Assertions.assertTrue(jan11Rows.get(0).getRefDates().contains("2026-01-10"));

        // 5. 验证删除手动录入日后自动重新汇聚
        boolean deleted = manualDayDataService.deleteManualDay(saved.getId(), pid);
        Assertions.assertTrue(deleted);
        List<ManualDayData> listAfterDelete = manualDayDataService.listManualDays(pid);
        Assertions.assertEquals(1, listAfterDelete.size());
        Assertions.assertEquals(LocalDate.of(2026, 1, 10), listAfterDelete.get(0).getDataDate());
    }

    @Test
    public void testManualDataNormalizationEdgeCases() {
        // 1. 测试单值扩充到 24 点
        List<Double> single = new ArrayList<>();
        single.add(100.0);
        List<Double> normSingle = manualDayDataService.normalizeHourlyValues(single);
        Assertions.assertEquals(24, normSingle.size());
        for (Double d : normSingle) {
            Assertions.assertEquals(100.0, d, 1e-6);
        }

        // 2. 测试 4 点线性内插扩充到 24 点
        List<Double> four = new ArrayList<>();
        four.add(0.0);
        four.add(30.0);
        four.add(60.0);
        four.add(90.0);
        List<Double> normFour = manualDayDataService.normalizeHourlyValues(four);
        Assertions.assertEquals(24, normFour.size());
        Assertions.assertEquals(0.0, normFour.get(0), 1e-6);
        Assertions.assertEquals(90.0, normFour.get(23), 1e-6);

        // 3. 测试 96 点 (15分钟) 压缩均值到 24 点
        List<Double> ninetySix = new ArrayList<>();
        for (int i = 0; i < 96; i++) {
            ninetySix.add(200.0);
        }
        List<Double> norm96 = manualDayDataService.normalizeHourlyValues(ninetySix);
        Assertions.assertEquals(24, norm96.size());
        for (Double d : norm96) {
            Assertions.assertEquals(200.0, d, 1e-6);
        }

        // 4. 测试 null、NaN、负值边界清洗（不抛异常且负值截断为0）
        List<Double> dirty = new ArrayList<>();
        dirty.add(100.0);
        dirty.add(null);
        dirty.add(-50.0);
        dirty.add(Double.NaN);
        dirty.add(Double.POSITIVE_INFINITY);
        List<Double> normDirty = manualDayDataService.normalizeHourlyValues(dirty);
        Assertions.assertEquals(24, normDirty.size());
        for (Double d : normDirty) {
            Assertions.assertNotNull(d);
            Assertions.assertTrue(d >= 0.0);
            Assertions.assertFalse(Double.isNaN(d));
            Assertions.assertFalse(Double.isInfinite(d));
        }

        // 5. 测试实体 ManualDayData 针对 null 列表及非合法字符串的健壮解析
        ManualDayData entity = new ManualDayData();
        List<Double> listWithNull = new ArrayList<>();
        listWithNull.add(10.0);
        listWithNull.add(null);
        listWithNull.add(20.0);
        entity.setHourlyValuesFromList(listWithNull);
        Assertions.assertTrue(entity.getHourlyValues().contains("0.000000"));
        entity.setHourlyValues("10.5,invalid, ,-3.2,50.0");
        List<Double> parsed = entity.parseHourlyValuesList();
        Assertions.assertEquals(24, parsed.size());
        Assertions.assertEquals(10.5, parsed.get(0), 1e-6);
        Assertions.assertEquals(0.0, parsed.get(1), 1e-6);
        Assertions.assertEquals(0.0, parsed.get(3), 1e-6);
        Assertions.assertEquals(50.0, parsed.get(4), 1e-6);
    }

    @Test
    public void testMultiMeterIndependentModeWithManualDayDataPriorityAndExport() throws Exception {
        LoadProject p = new LoadProject();
        p.setProjectCode("PROJ-MULTI-METER-" + System.currentTimeMillis());
        p.setProjectName("多表计与手动数据测试");
        p.setDefaultYear(2026);
        Long pid = projectService.createProject(p).getProjectId();

        // 1. 导入两块并网运行表计：1号表(100W)与2号表(50W)，覆盖 2026-03-02
        StringBuilder csv1 = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        StringBuilder csv2 = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            csv1.append(String.format("2026-03-02,表计采样,%02d:00,100.00,15.00\n", h));
            csv2.append(String.format("2026-03-02,表计采样,%02d:00,50.00,7.50\n", h));
        }
        rawImportService.importCsvText(pid, csv1.toString(), "meter1_0302.csv", "1号表", "M1", "1号表采样");
        rawImportService.importCsvText(pid, csv2.toString(), "meter2_0302.csv", "2号表", "M2", "2号表采样");

        // 2. 手动录入缺失日 2026-08-15 的全厂 24 点真实负荷 (500W)
        List<Double> manualAug15 = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            manualAug15.add(500.0);
        }
        ManualDayDataDto mDto = new ManualDayDataDto();
        mDto.setProjectId(pid);
        mDto.setDate(LocalDate.of(2026, 8, 15));
        mDto.setHourlyValues(manualAug15);
        mDto.setRemark("8月15日全厂实测负荷手动录入");
        ManualDayData saved = manualDayDataService.saveManualDay(mDto);
        Assertions.assertNotNull(saved.getId());

        // 3. 验证跨项目安全隔离：使用错误的 projectId 删除应被拒绝
        boolean wrongDelete = manualDayDataService.deleteManualDay(saved.getId(), 99999L);
        Assertions.assertFalse(wrongDelete);
        Assertions.assertEquals(1, manualDayDataService.listManualDays(pid).size());

        // 4. 验证 LoadAggregationService.getAggregationOverview 的 sampleMode 字段
        Map<String, Object> overview = aggregationService.getAggregationOverview(pid, "2026-08-15");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> summaries = (List<Map<String, Object>>) overview.get("dailySummaries");
        Assertions.assertEquals(2, summaries.size());
        Map<String, Object> mar02Summary = summaries.stream()
                .filter(s -> "2026-03-02".equals(s.get("dataDate"))).findFirst().orElse(null);
        Map<String, Object> aug15Summary = summaries.stream()
                .filter(s -> "2026-08-15".equals(s.get("dataDate"))).findFirst().orElse(null);
        Assertions.assertNotNull(mar02Summary);
        Assertions.assertNotNull(aug15Summary);
        Assertions.assertEquals("表计采样", mar02Summary.get("sampleMode"));
        Assertions.assertEquals("手工录入", aug15Summary.get("sampleMode"));

        // 5. 执行多表计独立补全叠加模拟 (PER_METER_INDEPENDENT)
        SimulationRequestDto simReq = new SimulationRequestDto();
        simReq.setProjectId(pid);
        simReq.setSimYear(2026);
        simReq.setAlgorithmCode("STL_FOURIER_AR");
        simReq.setMultiMeterMode("PER_METER_INDEPENDENT");
        simReq.setStrict8760(true);

        LoadSimTask simTask = simulationService.generate8760Simulation(simReq);
        Assertions.assertEquals(8760, simTask.getTotalHours());
        // 2天基准已知日 (2026-03-02表计汇总日 + 2026-08-15手动录入日)
        Assertions.assertEquals(2, simTask.getKnownDaysCount());
        Assertions.assertEquals(363, simTask.getSimulatedDaysCount());

        // 6. 核心断言：在多表计补全模式下，2026-08-15 必须严格采用手动提供的 500W 原值
        // 绝不可被自动估算错误叠加（如 meter1估算 + meter2估算 + 手动数据 = 1000W+）
        Map<String, Object> aug15Page = simulationService.queryPage(
                pid, simTask.getTaskId(), 8, "2026-08-15", null, null, 1, 30);
        @SuppressWarnings("unchecked")
        List<LoadSimulated8760> aug15Rows = (List<LoadSimulated8760>) aug15Page.get("rows");
        Assertions.assertEquals(24, aug15Rows.size());
        for (LoadSimulated8760 row : aug15Rows) {
            Assertions.assertEquals("MANUAL", row.getDataSourceType());
            Assertions.assertEquals("MANUAL_DIRECT", row.getAlgorithmUsed());
            Assertions.assertEquals("手工录入", row.getSampleMode());
            Assertions.assertEquals(0, new BigDecimal("500.000000").compareTo(row.getActivePower()));
        }

        // 7. 导出验证：CSV 导出与 Excel 导出应正确包含 MANUAL 和 手工录入 元数据
        byte[] csvMetaBytes = simulationService.exportCsvBytes(pid, simTask.getTaskId(), true);
        String csvMeta = new String(csvMetaBytes, StandardCharsets.UTF_8);
        Assertions.assertTrue(csvMeta.contains("2026-08-15,手工录入"));
        Assertions.assertTrue(csvMeta.contains("手动录入"));

        byte[] excelBytes = simulationService.exportExcelBytes(pid, simTask.getTaskId(), true);
        Assertions.assertTrue(excelBytes.length > 1000);
    }

    /**
     * 针对新 API (/api/loadsim/simulate/day 与 /api/loadsim/simulate/month) 的正常模拟与手动数据优先级测试
     */
    @Test
    public void testSimulateDayAndMonthApiWithManualDataPriority() throws Exception {
        LoadProject p = new LoadProject();
        p.setProjectCode("PROJ-DAY-MONTH-" + System.currentTimeMillis());
        p.setProjectName("按日与按月模拟专项测试项目");
        p.setDefaultYear(2026);
        Long pid = projectService.createProject(p).getProjectId();

        // 1. 先导入 2026-08-10 的原始表计数据 (恒定 100W) 和 2026-08-15 的原始表计数据 (恒定 150W)
        StringBuilder csvAug10 = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        StringBuilder csvAug15Raw = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            csvAug10.append(String.format("2026-08-10,表计采样,%02d:00,100.00,15.00\n", h));
            csvAug15Raw.append(String.format("2026-08-15,表计采样,%02d:00,150.00,22.50\n", h));
        }
        rawImportService.importCsvText(pid, csvAug10.toString(), "m1_0810.csv", "1号表", "M1", "8月10日表计");
        rawImportService.importCsvText(pid, csvAug15Raw.toString(), "m1_0815.csv", "1号表", "M1", "8月15日表计");

        // 模拟 2026-08-15 先被质量扫描标为 ABNORMAL_EXCLUDED 异常剔除，随后用户手动录入 2026-08-15 真实数据 (660W)
        dataQualityService.handleDate(pid, LocalDate.of(2026, 8, 15), "EXCLUDE", "tester");

        List<Double> manualAug15 = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            manualAug15.add(660.0);
        }
        ManualDayDataDto mDto = new ManualDayDataDto();
        mDto.setProjectId(pid);
        mDto.setDate(LocalDate.of(2026, 8, 15));
        mDto.setHourlyValues(manualAug15);
        mDto.setRemark("8月15日手动录入覆盖原表计及剔除状态");
        manualDayDataService.saveManualDay(mDto);

        // 再手动录入一个完全无表计数据的缺失日 2026-08-20 (880W)
        List<Double> manualAug20 = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            manualAug20.add(880.0);
        }
        ManualDayDataDto mDto20 = new ManualDayDataDto();
        mDto20.setProjectId(pid);
        mDto20.setDate(LocalDate.of(2026, 8, 20));
        mDto20.setHourlyValues(manualAug20);
        mDto20.setRemark("8月20日纯手动录入日");
        manualDayDataService.saveManualDay(mDto20);

        // 2. 验证按日模拟 (simulateDay)：
        // (a) 模拟有同日冲突的 2026-08-15 -> 必须严格优先采用手动录入的 660W
        SimulationRequestDto dayReq = new SimulationRequestDto();
        dayReq.setProjectId(pid);
        List<LoadSimulated8760> aug15Sim = simulationService.simulateDay(dayReq, LocalDate.of(2026, 8, 15));
        Assertions.assertEquals(24, aug15Sim.size());
        for (int h = 0; h < 24; h++) {
            LoadSimulated8760 row = aug15Sim.get(h);
            Assertions.assertEquals(h, row.getHourIndex());
            Assertions.assertEquals("MANUAL", row.getDataSourceType());
            Assertions.assertEquals("MANUAL_DIRECT", row.getAlgorithmUsed());
            Assertions.assertEquals("手工录入", row.getSampleMode());
            Assertions.assertEquals(0, new BigDecimal("660.000000").compareTo(row.getActivePower()));
        }

        // (b) 模拟未知缺失日 2026-08-21 (工作日) -> 应正常生成 24 小时模拟值，且优先参考相近的手动录入工作日 2026-08-20
        List<LoadSimulated8760> aug21Sim = simulationService.simulateDay(dayReq, LocalDate.of(2026, 8, 21));
        Assertions.assertEquals(24, aug21Sim.size());
        for (int h = 0; h < 24; h++) {
            LoadSimulated8760 row = aug21Sim.get(h);
            Assertions.assertEquals(h, row.getHourIndex());
            Assertions.assertEquals(LocalDate.of(2026, 8, 21), row.getDataDate());
            Assertions.assertEquals("SAME_MONTH_SIM", row.getDataSourceType());
            Assertions.assertTrue(row.getActivePower().doubleValue() > 0);
            Assertions.assertTrue(row.getRefDates().contains("2026-08-20"));
        }

        // (c) 验证闰年 2月29日 (2024-02-29) 按日模拟也能正确返回 24 条记录
        List<LoadSimulated8760> leapDaySim = simulationService.simulateDay(dayReq, LocalDate.of(2024, 2, 29));
        Assertions.assertEquals(24, leapDaySim.size());
        Assertions.assertEquals(LocalDate.of(2024, 2, 29), leapDaySim.get(0).getDataDate());

        // 3. 验证按月模拟 (simulateMonth)：2026-08 应返回 31 * 24 = 744 条按小时升序的记录
        List<LoadSimulated8760> augMonthSim = simulationService.simulateMonth(dayReq, YearMonth.of(2026, 8));
        Assertions.assertEquals(744, augMonthSim.size());

        // (d) 验证闰年 2月 (2024-02) 按月模拟应返回完整 29 天 * 24 = 696 条记录（包含 2024-02-29）
        List<LoadSimulated8760> leapFebMonthSim = simulationService.simulateMonth(dayReq, YearMonth.of(2024, 2));
        Assertions.assertEquals(696, leapFebMonthSim.size());
        Assertions.assertTrue(leapFebMonthSim.stream().anyMatch(r -> LocalDate.of(2024, 2, 29).equals(r.getDataDate())));

        // (e) 验证在设置了极端 targetAnnualEnergy（触发非模拟部分缩放分支）时，手动录入日功率依然保持原值最高优先级不变
        SimulationRequestDto extremeCalibReq = new SimulationRequestDto();
        extremeCalibReq.setProjectId(pid);
        extremeCalibReq.setTargetAnnualEnergy(50000.0);
        List<LoadSimulated8760> extremeCalibDaySim = simulationService.simulateDay(extremeCalibReq, LocalDate.of(2026, 8, 15));
        Assertions.assertEquals(24, extremeCalibDaySim.size());
        for (LoadSimulated8760 row : extremeCalibDaySim) {
            Assertions.assertEquals("MANUAL", row.getDataSourceType());
            Assertions.assertEquals(0, new BigDecimal("660.000000").compareTo(row.getActivePower()));
        }
        // 校验升序排列与手动日/实测日状态
        int manualHourCount = 0;
        int originalHourCount = 0;
        int prevHourOfYear = 0;
        for (LoadSimulated8760 r : augMonthSim) {
            Assertions.assertEquals(8, r.getMonthNum());
            Assertions.assertTrue(r.getHourOfYear() > prevHourOfYear);
            prevHourOfYear = r.getHourOfYear();
            if (LocalDate.of(2026, 8, 15).equals(r.getDataDate())) {
                Assertions.assertEquals("MANUAL", r.getDataSourceType());
                Assertions.assertEquals(0, new BigDecimal("660.000000").compareTo(r.getActivePower()));
                manualHourCount++;
            } else if (LocalDate.of(2026, 8, 20).equals(r.getDataDate())) {
                Assertions.assertEquals("MANUAL", r.getDataSourceType());
                Assertions.assertEquals(0, new BigDecimal("880.000000").compareTo(r.getActivePower()));
                manualHourCount++;
            } else if (LocalDate.of(2026, 8, 10).equals(r.getDataDate())) {
                Assertions.assertEquals("ORIGINAL", r.getDataSourceType());
                Assertions.assertEquals(0, new BigDecimal("100.000000").compareTo(r.getActivePower()));
                originalHourCount++;
            }
        }
        Assertions.assertEquals(48, manualHourCount);
        Assertions.assertEquals(24, originalHourCount);

        // 4. 通过 MockMvc 验证 HTTP 接口 (Query 参数方式与 JSON Body 方式)
        String execToken = buildTestJwtToken("admin", "admin", Collections.singleton("loadsim:sim:exec"));

        // Query 参数调用 /api/loadsim/simulate/day
        mockMvc.perform(post("/api/loadsim/simulate/day")
                        .header("Authorization", "Bearer " + execToken)
                        .param("projectId", String.valueOf(pid))
                        .param("date", "2026-08-15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.taskId").isNumber())
                .andExpect(jsonPath("$.data.length()").value(24))
                .andExpect(jsonPath("$.data[0].dataSourceType").value("MANUAL"))
                .andExpect(jsonPath("$.data[0].sampleMode").value("手工录入"))
                .andExpect(jsonPath("$.data[0].activePower").value(660.0));

        // JSON Body 方式调用 /api/loadsim/simulate/month (2026-02 共 28*24 = 672 小时)
        String monthJson = String.format("{\"projectId\": %d, \"month\": \"2026-02\", \"algorithmCode\": \"IDW_WEIGHTED\", \"neighborK\": 2}", pid);
        mockMvc.perform(post("/api/loadsim/simulate/month")
                        .header("Authorization", "Bearer " + execToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(monthJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.taskId").isNumber())
                .andExpect(jsonPath("$.data.length()").value(672));
    }

    /**
     * 针对新 API (/api/loadsim/simulate/day 与 /api/loadsim/simulate/month) 的参数校验与错误处理测试
     */
    @Test
    public void testSimulateDayAndMonthErrorHandling() throws Exception {
        String execToken = buildTestJwtToken("admin", "admin", Collections.singleton("loadsim:sim:exec"));
        SecurityContextHolder.getContext().setAuthentication(
                buildAuthentication("admin", "admin", Collections.singleton("loadsim:sim:exec")));
        try {
            // 1. Controller 直接调用：非法日期格式、空日期、非法月份格式、空月份、非法 projectId
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateDay(1L, "invalid-date"));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateDay(1L, "2026-13-01"));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateDay(1L, "2026-02-30"));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateDay(1L, ""));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateDay(1L, null));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateDay(null, "2026-07-21"));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateDay(0L, "2026-07-21"));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateDay(-5L, "2026-07-21"));

            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateMonth(1L, "invalid-month"));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateMonth(1L, "2026-13"));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateMonth(1L, "2026-00"));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateMonth(1L, "   "));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateMonth(1L, null));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateMonth(null, "2026-07"));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateMonth(-1L, "2026-07"));

            // 2. Service 层边界校验：null 目标日期/月份、超出合理范围的年份、空数据项目
            SimulationRequestDto req = new SimulationRequestDto();
            req.setProjectId(1L);
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationService.simulateDay(req, null));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationService.simulateMonth(req, null));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationService.simulateDay(req, LocalDate.of(1800, 1, 1)));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationService.simulateMonth(req, YearMonth.of(2200, 1)));

            // 创建无任何负荷数据的空项目，调用按日/按月模拟应抛出异常提示无可用实测负荷数据
            LoadProject emptyProj = new LoadProject();
            emptyProj.setProjectCode("PROJ-EMPTY-" + System.currentTimeMillis());
            emptyProj.setProjectName("无数据空项目");
            Long emptyPid = projectService.createProject(emptyProj).getProjectId();
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateDay(emptyPid, "2026-07-21"));
            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> simulationController.simulateMonth(emptyPid, "2026-07"));

            // 3. MockMvc HTTP 层面错误响应校验（应由全局异常处理器捕获并返回 code=500 及具体错误消息）
            mockMvc.perform(post("/api/loadsim/simulate/day")
                            .header("Authorization", "Bearer " + execToken)
                            .param("projectId", "1")
                            .param("date", "2026-99-99"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.msg").exists());

            mockMvc.perform(post("/api/loadsim/simulate/month")
                            .header("Authorization", "Bearer " + execToken)
                            .param("projectId", "1")
                            .param("month", "2026/07"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.msg").exists());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    /**
     * 针对新 API (/api/loadsim/simulate/day 与 /api/loadsim/simulate/month) 的权限与安全控制测试
     */
    @Test
    public void testSimulateDayAndMonthSecurityAndPermissions() throws Exception {
        // 1. 未登录 (无 JWT Token) 访问 /api/loadsim/simulate/day 与 /month -> 应被拦截返回 HTTP 401
        mockMvc.perform(post("/api/loadsim/simulate/day")
                        .param("projectId", "1")
                        .param("date", "2026-07-21"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        mockMvc.perform(post("/api/loadsim/simulate/month")
                        .param("projectId", "1")
                        .param("month", "2026-07"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        // 2. 已登录但仅具备只读权限 (viewer 账号仅具 :list 权限，无 loadsim:sim:exec) -> 应返回 403 权限不足
        String readOnlyToken = buildTestJwtToken("viewer", "viewer", Collections.singleton("loadsim:sim:list"));

        mockMvc.perform(post("/api/loadsim/simulate/day")
                        .header("Authorization", "Bearer " + readOnlyToken)
                        .param("projectId", "1")
                        .param("date", "2026-07-21"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/api/loadsim/simulate/month")
                        .header("Authorization", "Bearer " + readOnlyToken)
                        .param("projectId", "1")
                        .param("month", "2026-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 3. 方法级 @PreAuthorize 直接调用校验：只读用户调用 Controller 抛出 AccessDeniedException
        SecurityContextHolder.getContext().setAuthentication(
                buildAuthentication("viewer_user", "viewer", Collections.singleton("loadsim:sim:list")));
        try {
            Assertions.assertThrows(AccessDeniedException.class,
                    () -> simulationController.simulateDay(1L, "2026-07-21"));
            Assertions.assertThrows(AccessDeniedException.class,
                    () -> simulationController.simulateMonth(1L, "2026-07"));
        } finally {
            SecurityContextHolder.clearContext();
        }

        // 4. 具备 loadsim:sim:exec 权限的用户正常调用成功
        SecurityContextHolder.getContext().setAuthentication(
                buildAuthentication("exec_user", "operator", Collections.singleton("loadsim:sim:exec")));
        try {
            AjaxResult dayRes = simulationController.simulateDay(1L, "2026-07-21");
            Assertions.assertEquals(200, dayRes.get("code"));
            @SuppressWarnings("unchecked")
            List<LoadSimulated8760> dayRows = (List<LoadSimulated8760>) dayRes.get("data");
            Assertions.assertEquals(24, dayRows.size());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    /**
     * 针对手动录入单日负荷控制器 (/api/loadsim/manualDay) 的 HTTP 端到端增删查与权限测试
     */
    @Test
    public void testManualDayControllerHttpEndpointsAndPermissions() throws Exception {
        LoadProject p = new LoadProject();
        p.setProjectCode("PROJ-MANUAL-HTTP-" + System.currentTimeMillis());
        p.setProjectName("手动录入HTTP控制器测试项目");
        p.setDefaultYear(2026);
        Long pid = projectService.createProject(p).getProjectId();

        String importToken = buildTestJwtToken("operator", "operator",
                new HashSet<>(java.util.Arrays.asList("loadsim:raw:list", "loadsim:raw:import")));
        String adminToken = buildTestJwtToken("admin", "admin",
                Collections.singleton("*:*:*"));
        String viewerToken = buildTestJwtToken("viewer", "viewer",
                Collections.singleton("loadsim:raw:list"));

        // 1. 打开弹窗查询列表 GET /api/loadsim/manualDay/list -> 200 空数组
        mockMvc.perform(get("/api/loadsim/manualDay/list")
                        .header("Authorization", "Bearer " + viewerToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(0));

        // 2. 只读用户尝试保存 POST /api/loadsim/manualDay -> 403 权限不足
        String bodyJson = String.format(
                "{\"projectId\": %d, \"date\": \"2026-08-15\", \"hourlyValues\": [0.25, 0.30, 0.35, 0.40], \"remark\": \"测试录入\"}",
                pid);
        mockMvc.perform(post("/api/loadsim/manualDay")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        // 3. 具备导入权限的用户保存 POST /api/loadsim/manualDay -> 200 成功
        mockMvc.perform(post("/api/loadsim/manualDay")
                        .header("Authorization", "Bearer " + importToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.dataDate").value("2026-08-15"));

        // 4. 再次查询列表应有 1 条记录
        List<ManualDayData> savedList = manualDayDataService.listManualDays(pid);
        Assertions.assertEquals(1, savedList.size());
        Long recordId = savedList.get(0).getId();

        mockMvc.perform(get("/api/loadsim/manualDay/list")
                        .header("Authorization", "Bearer " + importToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(recordId));

        // 5. 只读用户及仅具导入/模拟权限(无 loadsim:raw:remove)的 operator 尝试删除均应返回 403，
        // 具备删除权限的 admin 删除该记录 DELETE /api/loadsim/manualDay/{id} -> 200 成功
        mockMvc.perform(delete("/api/loadsim/manualDay/" + recordId)
                        .header("Authorization", "Bearer " + viewerToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/loadsim/manualDay/" + recordId)
                        .header("Authorization", "Bearer " + importToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(delete("/api/loadsim/manualDay/" + recordId)
                        .header("Authorization", "Bearer " + adminToken)
                        .param("projectId", String.valueOf(pid)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        Assertions.assertTrue(manualDayDataService.listManualDays(pid).isEmpty());
    }

    @Test
    public void testProjectCalendarIsolationAndSchoolVacationPreservation() {
        LoadProject schoolProj = new LoadProject();
        schoolProj.setProjectCode("PROJ-SCHOOL-ISO-" + System.currentTimeMillis());
        schoolProj.setProjectName("测试高校寒暑假项目");
        schoolProj.setSceneType("SCHOOL");
        schoolProj.setDefaultYear(2026);
        Long schoolPid = projectService.createProject(schoolProj).getProjectId();

        LoadProject hospProj = new LoadProject();
        hospProj.setProjectCode("PROJ-HOSP-ISO-" + System.currentTimeMillis());
        hospProj.setProjectName("测试医院24小时对照项目");
        hospProj.setSceneType("HOSPITAL_24H");
        hospProj.setDefaultYear(2026);
        Long hospPid = projectService.createProject(hospProj).getProjectId();

        // 1. 仅在学校项目中将 2026-07-13~2026-07-15 标记为寒暑假 (VACATION)，医院项目应保持原样不串台
        calendarService.markDateRange(schoolPid, LocalDate.of(2026, 7, 13), LocalDate.of(2026, 7, 15), "VACATION", "暑假");
        Map<LocalDate, String> schoolCal = calendarService.ensureAndGetYearCalendarMap(schoolPid, 2026);
        Map<LocalDate, String> hospCal = calendarService.ensureAndGetYearCalendarMap(hospPid, 2026);
        Assertions.assertEquals("VACATION", schoolCal.get(LocalDate.of(2026, 7, 13)));
        Assertions.assertEquals("WORKDAY", hospCal.get(LocalDate.of(2026, 7, 13)));

        // 2. 向学校项目导入：正常开学工作日(1000W) + 实测暑假低负荷日 2026-07-13 (200W)
        String schoolCsv = buildConstantDayCsv("2026-09-07", 1000.0, 100.0) +
                buildConstantDayCsvRowsOnly("2026-07-13", 200.0, 20.0);
        rawImportService.importCsvText(schoolPid, schoolCsv, "school.csv", "SCHOOL_METER", "学校实测");

        // 执行质量扫描：已标记 VACATION 的实测日不得再被 AUTO_EXCLUDED 丢弃，而应保留作为假期参考池
        dataQualityService.scanProjectQuality(schoolPid, true);
        List<LoadAggregatedData> vacRows = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, schoolPid)
                        .eq(LoadAggregatedData::getDataDate, LocalDate.of(2026, 7, 13)));
        Assertions.assertEquals(24, vacRows.size());
        Assertions.assertNotEquals("ABNORMAL_EXCLUDED", vacRows.get(0).getQualityStatus());

        SimulationRequestDto req = new SimulationRequestDto();
        req.setProjectId(schoolPid);
        req.setSimYear(2026);
        req.setAlgorithmCode("STL_FOURIER_AR");
        LoadSimTask task = simulationService.generate8760Simulation(req);

        // 检查同在暑假且未实测的 2026-07-14 应优先参考实测暑假日 2026-07-13（均值约200W，绝非开学1000W）
        List<LoadSimulated8760> jul14 = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, task.getTaskId())
                        .eq(LoadSimulated8760::getDataDate, LocalDate.of(2026, 7, 14)));
        Assertions.assertEquals(24, jul14.size());
        Assertions.assertEquals("VACATION", jul14.get(0).getDayType());
        double jul14Mean = jul14.stream().mapToDouble(r -> r.getActivePower().doubleValue()).average().orElse(0.0);
        Assertions.assertTrue(jul14Mean < 350.0, "未实测寒暑假日应参考已测假期日约200W，实际=" + jul14Mean);

        // 3. 若另一个学校项目没有任何实测 VACATION 日，仅有非工作日 600W，模拟寒暑假时应施加 0.55 基荷折减
        LoadProject schoolNoVac = new LoadProject();
        schoolNoVac.setProjectCode("PROJ-SCHOOL-NOVAC-" + System.currentTimeMillis());
        schoolNoVac.setProjectName("无假期样本学校");
        schoolNoVac.setSceneType("SCHOOL");
        schoolNoVac.setDefaultYear(2026);
        Long school2Pid = projectService.createProject(schoolNoVac).getProjectId();
        calendarService.markDateRange(school2Pid, LocalDate.of(2026, 2, 2), LocalDate.of(2026, 2, 6), "VACATION", "寒假");
        String csvNoVac = buildConstantDayCsv("2026-02-01", 600.0, 60.0); // 2026-02-01 为周日 NON_WORKDAY
        rawImportService.importCsvText(school2Pid, csvNoVac, "novac.csv", "M2", "无假期样本");
        SimulationRequestDto req2 = new SimulationRequestDto();
        req2.setProjectId(school2Pid);
        req2.setSimYear(2026);
        LoadSimTask task2 = simulationService.generate8760Simulation(req2);
        List<LoadSimulated8760> feb03 = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, task2.getTaskId())
                        .eq(LoadSimulated8760::getDataDate, LocalDate.of(2026, 2, 3)));
        double feb03Mean = feb03.stream().mapToDouble(r -> r.getActivePower().doubleValue()).average().orElse(0.0);
        Assertions.assertTrue(feb03Mean > 250.0 && feb03Mean < 420.0,
                "无假期样本退化为非工作日应乘0.55折减约330W，实际=" + feb03Mean);

        // 验证项目删除级联清理日历与质量问题无残留
        projectService.deleteProject(schoolPid);
        Assertions.assertEquals("WORKDAY", calendarService.ensureAndGetYearCalendarMap(hospPid, 2026).get(LocalDate.of(2026, 7, 13)));
    }

    @Test
    public void testFixByTypicalPersistsAcrossReaggregationAndSimulation() {
        LoadProject p = new LoadProject();
        p.setProjectCode("PROJ-FIX-KEEP-" + System.currentTimeMillis());
        p.setProjectName("典型日修复持久化测试");
        p.setDefaultYear(2026);
        Long pid = projectService.createProject(p).getProjectId();

        // 2026-07-20 正常工作日 500W，2026-07-21 异常尖峰工作日 5000W
        String csv = buildConstantDayCsv("2026-07-20", 500.0, 50.0) +
                buildConstantDayCsvRowsOnly("2026-07-21", 5000.0, 500.0);
        rawImportService.importCsvText(pid, csv, "fix.csv", "M_FIX", "测试");
        dataQualityService.scanProjectQuality(pid, false);

        dataQualityService.handleDate(pid, LocalDate.of(2026, 7, 21), "FIX_BY_TYPICAL", "admin");

        // 执行 8760 全年模拟（内部会自动再次调用 aggregateProjectSameTimePoints 重算汇总表）
        SimulationRequestDto req = new SimulationRequestDto();
        req.setProjectId(pid);
        req.setSimYear(2026);
        LoadSimTask task = simulationService.generate8760Simulation(req);

        List<LoadAggregatedData> jul21Agg = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid)
                        .eq(LoadAggregatedData::getDataDate, LocalDate.of(2026, 7, 21)));
        Assertions.assertEquals(24, jul21Agg.size());
        Assertions.assertEquals("FIXED", jul21Agg.get(0).getQualityStatus());
        Assertions.assertEquals(500.0, jul21Agg.get(0).getTotalActivePower().doubleValue(), 5.0);

        List<LoadSimulated8760> jul21Sim = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, task.getTaskId())
                        .eq(LoadSimulated8760::getDataDate, LocalDate.of(2026, 7, 21)));
        Assertions.assertEquals(500.0, jul21Sim.get(10).getActivePower().doubleValue(), 5.0);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testHospitalSceneR4RelaxationAndR1MinorInterpolation() {
        LoadProject hosp = new LoadProject();
        hosp.setProjectCode("PROJ-HOSP-R4-" + System.currentTimeMillis());
        hosp.setProjectName("医院24小时连续运行测试");
        hosp.setSceneType("HOSPITAL_24H");
        hosp.setDefaultYear(2026);
        Long pid = projectService.createProject(hosp).getProjectId();

        // 构造一天夜间(0-5点)=125W, 白天(8-17点)=100W（夜间/白天=1.25）：通用建筑报错R4，医院放宽至1.35不报错
        StringBuilder sb = new StringBuilder("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n");
        for (int h = 0; h < 24; h++) {
            double pVal = (h <= 5) ? (124.0 + h * 0.4) : (98.0 + (h % 5));
            sb.append(String.format("2026-05-11,表计采样,%02d:00,%.2f,15.0\n", h, pVal));
        }
        // 构造第二天 2026-05-12 仅缺测 2 小时（22/24 小时 -> INFO 保留并在模拟时线性插值补齐）
        for (int h = 0; h < 24; h++) {
            if (h == 10 || h == 11) {
                continue;
            }
            sb.append(String.format("2026-05-12,表计采样,%02d:00,%.2f,15.0\n", h, 100.0 + h));
        }
        rawImportService.importCsvText(pid, sb.toString(), "hosp.csv", "HOSP_M1", "医院曲线");

        Map<String, Object> overview = dataQualityService.scanProjectQuality(pid, true);
        List<LoadQualityIssue> issues = (List<LoadQualityIssue>) overview.get("issues");
        Assertions.assertTrue(issues.stream().noneMatch(i -> "R4_NIGHT_HIGHER_DAY".equals(i.getRuleCode())),
                "医院场景夜间/白天=1.25<=1.35不应误报R4昼夜倒挂");
        Assertions.assertEquals(0, ((Number) overview.get("excludedDays")).intValue(),
                "轻度缺测22/24小时应标为INFO并保留，不得自动剔除");

        SimulationRequestDto req = new SimulationRequestDto();
        req.setProjectId(pid);
        req.setSimYear(2026);
        LoadSimTask task = simulationService.generate8760Simulation(req);
        List<LoadSimulated8760> may12 = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, task.getTaskId())
                        .eq(LoadSimulated8760::getDataDate, LocalDate.of(2026, 5, 12))
                        .orderByAsc(LoadSimulated8760::getHourIndex));
        Assertions.assertEquals(24, may12.size());
        Assertions.assertEquals("ORIGINAL", may12.get(10).getDataSourceType());
        // 09:00=109, 12:00=112 -> 10:00线性插值约110
        Assertions.assertEquals(110.0, may12.get(10).getActivePower().doubleValue(), 0.5);
    }

    @Test
    public void testCircularSeasonDistanceAndWideSeasonalScaling() {
        LoadProject north = new LoadProject();
        north.setProjectCode("PROJ-NORTH-HEAT-" + System.currentTimeMillis());
        north.setProjectName("北方采暖冬夏双峰测试");
        north.setSceneType("NORTH_HEATING");
        north.setDefaultYear(2026);
        Long pid = projectService.createProject(north).getProjectId();

        // 1月冬季采暖高峰(420W，连续两天)，5月过渡期低谷(200W)，10月秋季(210W)
        String csv = buildConstantDayCsv("2026-01-15", 420.0, 40.0) +
                buildConstantDayCsvRowsOnly("2026-01-16", 420.0, 40.0) +
                buildConstantDayCsvRowsOnly("2026-05-15", 200.0, 20.0) +
                buildConstantDayCsvRowsOnly("2026-10-15", 210.0, 21.0);
        rawImportService.importCsvText(pid, csv, "north.csv", "NORTH_M1", "北方采暖");

        SimulationRequestDto req = new SimulationRequestDto();
        req.setProjectId(pid);
        req.setSimYear(2026);
        req.setNeighborK(1); // K=1 严格检验距离最近参考日的选择
        LoadSimTask task = simulationService.generate8760Simulation(req);

        // 2026-12-15 (冬季) 应当按年内气候环形距离优先匹配 1月(相距约31天)，而不是线性距离更近的10月(61天)
        List<LoadSimulated8760> dec15 = simulated8760Mapper.selectList(
                new LambdaQueryWrapper<LoadSimulated8760>()
                        .eq(LoadSimulated8760::getSimTaskId, task.getTaskId())
                        .eq(LoadSimulated8760::getDataDate, LocalDate.of(2026, 12, 15)));
        Assertions.assertEquals(24, dec15.size());
        String ref = dec15.get(0).getRefDates();
        Assertions.assertTrue(ref.contains("2026-01-15") || ref.contains("2026-01-16"),
                "12月冬季模拟应优先匹配年内循环相近的1月冬季实测日，实际参考=" + ref);
        double decMean = dec15.stream().mapToDouble(r -> r.getActivePower().doubleValue()).average().orElse(0.0);
        Assertions.assertTrue(decMean > 320.0, "冬季模拟应保持高采暖负荷水平(>320W)，实际=" + decMean);
    }

    @Test
    public void testMultiFileDistinctMetersOption() throws Exception {
        LoadProject p = new LoadProject();
        p.setProjectCode("PROJ-DISTINCT-M-" + System.currentTimeMillis());
        p.setProjectName("多文件独立表计累加选项测试");
        p.setDefaultYear(2026);
        Long pid = projectService.createProject(p).getProjectId();

        byte[] f1Bytes = buildConstantDayCsv("2026-07-21", 100.0, 10.0).getBytes(StandardCharsets.UTF_8);
        byte[] f2Bytes = buildConstantDayCsv("2026-07-21", 200.0, 20.0).getBytes(StandardCharsets.UTF_8);
        MockMultipartFile f1 = new MockMultipartFile("files", "功率查询按日值冻结数据列表 (1).csv", "text/csv", f1Bytes);
        MockMultipartFile f2 = new MockMultipartFile("files", "功率查询按日值冻结数据列表 (2).csv", "text/csv", f2Bytes);

        // 开启 treatFilesAsDistinctMeters = true，同名模板导出文件应作为两块不同表计同刻相加 (100+200=300W)
        rawImportService.importFiles(pid, new MockMultipartFile[]{f1, f2}, null, null, "多楼栋并网表", true);
        List<LoadAggregatedData> agg = aggregatedDataMapper.selectList(
                new LambdaQueryWrapper<LoadAggregatedData>()
                        .eq(LoadAggregatedData::getProjectId, pid)
                        .eq(LoadAggregatedData::getDataDate, LocalDate.of(2026, 7, 21)));
        Assertions.assertEquals(24, agg.size());
        Assertions.assertEquals(2, agg.get(0).getSourceTableCount());
        Assertions.assertEquals(300.0, agg.get(0).getTotalActivePower().doubleValue(), 0.01);
    }

    private String buildConstantDayCsv(String dateStr, double active, double reactive) {
        return "数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n" + buildConstantDayCsvRowsOnly(dateStr, active, reactive);
    }

    private String buildConstantDayCsvRowsOnly(String dateStr, double active, double reactive) {
        StringBuilder sb = new StringBuilder();
        for (int h = 0; h < 24; h++) {
            double val = active + h * 0.1;
            sb.append(String.format("%s,表计采样,%02d:00,%.4f,%.4f\n", dateStr, h, val, reactive));
        }
        return sb.toString();
    }

    private String buildTestJwtToken(String username, String roleKey, Set<String> perms) {
        SysUser user = new SysUser();
        user.setUserId(99L);
        user.setUsername(username);
        user.setStatus("0");
        LoginUser loginUser = new LoginUser(user, roleKey, new HashSet<>(perms));
        return jwtTokenService.createToken(loginUser);
    }

    private UsernamePasswordAuthenticationToken buildAuthentication(String username, String roleKey, Set<String> perms) {
        SysUser user = new SysUser();
        user.setUserId(99L);
        user.setUsername(username);
        user.setStatus("0");
        LoginUser loginUser = new LoginUser(user, roleKey, new HashSet<>(perms));
        return new UsernamePasswordAuthenticationToken(loginUser, null, loginUser.getAuthorities());
    }
}
