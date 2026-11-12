package com.ruoyi.loadsim;

import com.ruoyi.loadsim.domain.*;
import com.ruoyi.loadsim.service.LoadAggregationService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.loadsim.service.LoadSimulationService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 多项目隔离的电力负荷同一时刻累加与 8760 小时高级时序模拟全链路集成测试
 */
@SpringBootTest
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
        Assertions.assertEquals("数据日期,采样方式,时间,总有功功率(W),总无功功率(W)", csvLines[0]);
        Assertions.assertEquals(5, csvLines[1].split(",").length);
    }
}
