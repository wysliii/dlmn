# 综合能源负荷模拟与光储荷评估系统 — 整体实现与运行逻辑说明书

本文档全面梳理当前系统的**整体架构设计、六大业务中心菜单布局、各核心模块的运行逻辑与数学计算口径、跨模块分类数据流转机制以及数据库表结构**，供开发维护、业务核对与系统部署参考。

---

## 一、 全局设计原则与技术架构

### 1.1 技术栈
- **后端**：Spring Boot 2.7.18 + MyBatis-Plus 3.5 + Spring Security (JWT + RBAC) + Apache Commons Math3 + Apache POI (SXSSF 流式报表导出)
- **前端**：Vue 3 (Composition API) + Vite 5 + Pinia + Vue Router 4 + Element Plus + ECharts 5
- **数据库**：MySQL 8.0（生产环境） / H2 MySQL 兼容模式（单元与集成测试环境）

### 1.2 全局硬性标准
1. **全系统单位统一标准（无 `W` / `Wh`）**：
   - **功率 / 容量单位**：全系统所有有功功率、无功功率、单块光伏组件额定功率、热泵水泵与主机功率、储能充放电功率、变压器容量均统一采用 **`kW`**（光伏装机标称容量写作 `kWp`），不存在 `W`（瓦）单位。
   - **电量 / 储能容量单位**：全系统所有日累计电量、8760 全年累计电量、供电局年总电量校准值、储能额定容量与实时 SOC 均统一采用 **`kWh`**，不存在 `Wh`（瓦时）单位。
   - **几何与金额单位**：屋面与组件输入尺寸为 **`m`**（米），CAD 1:1 排布图纸坐标与尺寸标注为 **`mm`**（毫米）；电价为 **`元/kWh`**，电费与收益为 **`元`** / **`万元`**。
2. **多项目树形隔离与共享上下文 (`ProjectSharedContext`)**：
   - 所有业务数据（表计导入批次、汇总负荷、质量问题、8760 模拟任务、分类时序数据集、屋面光伏方案、光储测算方案、热泵策略方案、组态画布）均严格绑定 `project_id`。
   - 前端顶部项目切换器切换当前项目时，通过 `GET /api/loadsim/project/shared-context` 一次性同步该项目下所有模块的就绪状态与关键摘要，实现跨模块无缝联动。
3. **逻辑删除与级联清理**：
   - 核心业务表均采用 `del_flag`（`'0'` 正常，`'2'` 逻辑删除）软删除机制；删除项目时自动级联逻辑删除该项目关联的所有子表与分类数据集。

---

## 二、 六大一级菜单架构与代码映射

系统按业务领域划分为 **6 个一级菜单、18 个二级菜单**，动态路由服务 [SysMenuService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/system/service/SysMenuService.java) 在下发角色菜单树时会自动回溯补齐已授权子菜单的父级目录（`M` 类型），确保任意角色侧边栏层级完整。

```mermaid
flowchart TD
    Root["综合能源负荷模拟与光储评估平台"]
    Root --> M1["1. 项目管理中心 (1000)"]
    Root --> M2["2. 电力负荷中心 (2000)"]
    Root --> M3["3. 热泵管理中心 (5000)"]
    Root --> M4["4. 光伏测算中心 (4000)"]
    Root --> M5["5. 组态画布中心 (3000)"]
    Root --> M6["6. 系统管理 (100)"]

    M1 --> M1_1["项目树形管理 (/loadsim/project-manage)"]
    M1 --> M1_2["项目树级统计与总表 (/loadsim/tree-summary)"]
    M1 --> M1_3["工作日历与节假日 (/loadsim/calendar-config)"]

    M2 --> M2_1["电力负荷数据管理 (/loadsim/raw-import)"]
    M2 --> M2_2["同一时刻负荷累加 (/loadsim/aggregation)"]
    M2 --> M2_3["数据质量检查 (/loadsim/data-quality)"]
    M2 --> M2_4["8760小时时序模拟 (/loadsim/simulation-8760)"]

    M3 --> M3_1["热泵负荷数据管理 (/heatpump/data-manage)"]
    M3 --> M3_2["热泵策略与电费测算 (/heatpump/strategy-calc)"]

    M4 --> M4_1["光伏出力数据管理 (/pv/baseline-data)"]
    M4 --> M4_2["混凝土屋面光伏评估 (/loadsim/rooftop-pv)"]
    M4 --> M4_3["光储荷情况测算 (/loadsim/pv-storage)"]

    M5 --> M5_1["组态画布编辑与展示 (/scada-canvas)"]
    M6 --> M6_1["用户 / 角色 / 菜单 / 登录日志 / 操作日志 (/system/*)"]
```

| 一级菜单 | 二级菜单 | 前端路由 | 前端视图组件 | 后端核心 Controller / Service |
| :--- | :--- | :--- | :--- | :--- |
| **项目管理中心** | 项目树形管理 | `/loadsim/project-manage` | [ProjectManageView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/ProjectManageView.vue) | [LoadProjectController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadProjectController.java) / [LoadProjectService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/LoadProjectService.java) |
| **项目管理中心** | 项目树级统计与总表 | `/loadsim/tree-summary` | [ProjectTreeSummaryView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/ProjectTreeSummaryView.vue) | [ProjectTreeSummaryService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/ProjectTreeSummaryService.java) |
| **项目管理中心** | 工作日历与节假日 | `/loadsim/calendar-config` | [CalendarConfigView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/CalendarConfigView.vue) | [CalendarController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/CalendarController.java) / [CalendarService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/CalendarService.java) |
| **电力负荷中心** | 电力负荷数据管理 | `/loadsim/raw-import` | [RawImportView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/RawImportView.vue) | [LoadRawDataController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadRawDataController.java) / [LoadRawImportService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/LoadRawImportService.java) |
| **电力负荷中心** | 同一时刻负荷累加 | `/loadsim/aggregation` | [AggregationView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/AggregationView.vue) | [LoadAggregationController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadAggregationController.java) / [LoadAggregationService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/LoadAggregationService.java) |
| **电力负荷中心** | 数据质量检查 | `/loadsim/data-quality` | [DataQualityView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/DataQualityView.vue) | [DataQualityController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/DataQualityController.java) / [DataQualityService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/DataQualityService.java) |
| **电力负荷中心** | 8760小时时序模拟 | `/loadsim/simulation-8760` | [Simulation8760View.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/Simulation8760View.vue) | [LoadSimulationController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadSimulationController.java) / [LoadSimulationService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/LoadSimulationService.java) |
| **热泵管理中心** | 热泵负荷数据管理 | `/heatpump/data-manage` | [HeatPumpDataManageView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/HeatPumpDataManageView.vue) | [CategorizedDatasetController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/CategorizedDatasetController.java) / [CategorizedDatasetService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/CategorizedDatasetService.java) |
| **热泵管理中心** | 热泵策略与电费测算 | `/heatpump/strategy-calc` | [HeatPumpStrategyView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/HeatPumpStrategyView.vue) | [CategorizedDatasetController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/CategorizedDatasetController.java) / [PvEss8760EngineService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvstorage/service/engine/PvEss8760EngineService.java) |
| **光伏测算中心** | 光伏出力数据管理 | `/pv/baseline-data` | [PvBaselineDataManageView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/PvBaselineDataManageView.vue) | [CategorizedDatasetController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/CategorizedDatasetController.java) / [CategorizedDatasetService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/CategorizedDatasetService.java) |
| **光伏测算中心** | 混凝土屋面光伏评估 | `/loadsim/rooftop-pv` | [RooftopPvEvaluationView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/RooftopPvEvaluationView.vue) | [RooftopPvEvaluationController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/rooftoppv/controller/RooftopPvEvaluationController.java) / [RooftopPvCapacityEvaluatorService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/rooftoppv/service/RooftopPvCapacityEvaluatorService.java) |
| **光伏测算中心** | 光储荷情况测算 | `/loadsim/pv-storage` | [PvStorageCalculation.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/PvStorageCalculation.vue) | [PvStorageSimulationController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvstorage/controller/PvStorageSimulationController.java) / [PvEss8760EngineService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvstorage/service/engine/PvEss8760EngineService.java) |
| **组态画布中心** | 组态画布编辑与展示 | `/scada-canvas` | [ScadaCanvasView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/ScadaCanvasView.vue) | [ScadaCanvasController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/ScadaCanvasController.java) |

---

## 三、 核心业务模块运行逻辑详解

### 3.1 项目管理中心 (`1000`)

#### 1. 项目树形管理 (`ProjectManageView.vue` / `LoadProjectService.java`)
- **树形层级结构**：支持多层父子结构，节点类型分为 `GROUP`（园区/集团汇总分组节点）和 `PROJECT`（具体测算子项目节点）。通过 `ancestors`（如 `0,100,101`）维护祖先路径，内置环路检测防止将父节点移动到其子孙节点下。
- **场景化策略绑定**：每个项目可设置场景类型 `sceneType`：
  - `INDUSTRIAL`（工业园区）/ `COMMERCIAL`（商业公建）：默认启用 10kV 五段分时电价（TOU）与法定节假日日历。
  - `SCHOOL`（学校/高校）：自动启用带寒暑假（`VACATION`）的校历规则，并在光储测算中默认匹配学校固定电价模式。

#### 2. 工作日历与节假日 (`CalendarConfigView.vue` / `CalendarService.java`)
- **三态日类型**：将全年每一天标记为 `WORKDAY`（工作日）、`NON_WORKDAY`（周末及法定节假日）或 `VACATION`（寒暑假）。
- **项目级独立覆盖**：子项目默认继承全局年度日历，也可针对单项目单独划定寒暑假起止区间或手工切换特定日期类型，直接作用于该项目的 8760 负荷模拟、热泵 12 时段测算、屋面光伏 9~16 点消纳均荷提取以及光储 365 天收益外推。

#### 3. 项目树级统计与总表 (`ProjectTreeSummaryView.vue` / `ProjectTreeSummaryService.java`)
- **自底向上递归汇聚**：
  - 支持对整棵项目树（或用户勾选的任意子项目集合）进行实时汇总，支持 `SAVED_ONLY`（仅汇总已保存方案）与 `AUTO_SIMULATE`（未保存项目按默认配置即时补算后汇总）两种模式。
  - **可加和总量指标**（装机容量、储能容量、全年总负荷、光伏总发电量、光伏直供量、弃光量、电网购电量、8760 收益、365 外推收益、屋面物理/推荐容量、12 个月月度电量、24 小时典型日功率曲线）严格按子项目逐项相加。
  - **比率指标**（综合光伏自用率、综合弃光率）在父分组层按汇总后的总直供量/总发电量重新折算，绝不简单平均。
  - **非同时峰值说明**：对各子项目最大电网负荷与充电桩最小余量的代数叠加提供 `peakAggregationNote` 峰值非同时率提示，并输出各子项目关联的分类数据集状态徽标。

---

### 3.2 分类时序数据持久化与跨模块流转机制 (`load_categorized_dataset`)

当用户在【光储荷情况测算】中手动上传或粘贴各分项负荷/出力时序数据，或者在各专门二级菜单中上传数据时，系统会自动将数据按业务类别归档至 `load_categorized_dataset` 表，并设为当前项目在该类别下的默认激活数据集（`is_default = 1`）。

```mermaid
flowchart LR
    subgraph 光储荷情况测算手动上传
        U_D["上传 D列 日常基础负荷"]
        U_F["上传 F列 其他扩展负荷"]
        U_E["上传 E列 热泵运行负荷"]
        U_AE["上传 AE列 光伏基准出力"]
    end

    subgraph 分类数据库表 load_categorized_dataset
        DB_E1[("ELECTRIC_BASE<br/>电力基础负荷")]
        DB_E2[("ELECTRIC_EXT<br/>其他扩展电力负荷")]
        DB_HP[("HEAT_PUMP_LOAD<br/>热泵负荷数据")]
        DB_PV[("PV_BASELINE<br/>光伏基准出力")]
    end

    subgraph 各一级菜单下的二级数据管理页
        M_ELEC["电力负荷中心 -> 电力负荷数据管理<br/>RawImportView.vue"]
        M_HP["热泵管理中心 -> 热泵负荷数据管理<br/>HeatPumpDataManageView.vue"]
        M_PV["光伏测算中心 -> 光伏出力数据管理<br/>PvBaselineDataManageView.vue"]
    end

    U_D -->|自动分类归档| DB_E1 --> M_ELEC
    U_F -->|自动分类归档| DB_E2 --> M_ELEC
    U_E -->|自动分类归档| DB_HP --> M_HP
    U_AE -->|自动分类归档| DB_PV --> M_PV
    M_ELEC -->|一键同步为表计批次| BATCH[("load_import_batch +<br/>load_raw_data 同刻累加")]
```

- **整日周期循环平铺对齐 (`SimulationRequestContext.alignSeries`)**：
  - 当上传的分类数据集为 **24 点典型日** 或 **少于 8760 点的多日样本** 时，对齐到 8760 小时仿真序列不会将剩余天数补 `0`，而是按 `24` 小时整日周期边界（`period = (srcSize >= 24) ? (srcSize / 24) * 24 : srcSize`）循环平铺至 8760 小时，确保上传单日或多日样本即可获得物理正确的全年仿真结果。

---

### 3.3 电力负荷中心 (`2000`)

1. **电力负荷数据管理 (`RawImportView.vue` / `LoadRawImportService.java`)**：
   - 支持拖拽上传多份 CSV/Excel 表计采样文件、直接粘贴 CSV 文本（标准 5 列：`数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)`）以及通过 [ManualDayDialog.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/components/ManualDayDialog.vue) 手工录入单日 24 点负荷。
   - 支持自动识别 15 分钟（96 点）、30 分钟（48 点）、1 小时（24 点）采样粒度并归纳为整点序列。
   - 页面底部集成 **「分类归档的电力负荷时序库」**，集中展示从光储测算中心手动上传的 D 列日常负荷与 F 列扩展负荷，并支持一键同步为 24h 表计采样批次。
2. **同一时刻负荷累加 (`AggregationView.vue` / `LoadAggregationService.java`)**：
   - **同表去重、异表同刻相加**：同一 `projectId` 下，相同 `meter_code` 在同一 `(data_date, hour_index)` 的重复上传自动以最新批次覆盖去重；不同 `meter_code`（多块主变/专线表计）在同一时刻的有功功率（`kW`）与无功功率（`kW`）精确累加写入 `load_aggregated_data`。
3. **数据质量检查 (`DataQualityView.vue` / `DataQualityService.java`)**：
   - 内置 7 类规则扫描：`R0_REST_HIGHER_WORKDAY`（休息日高于工作日）、`R1_INCOMPLETE`（小时缺测）、`R3_MAGNITUDE_OUTLIER`（数量级突变）、`R4_NIGHT_HIGHER_DAY`（夜间高于白天）、`R5_MAD_OUTLIER`（MAD 离群波动）、`R6_STUCK_OR_NEGATIVE`（负值/僵死值）、`R7_VACATION_OR_LOW_LOAD`（疑似寒暑假连续低负荷）。
   - 被标记为 `AUTO_EXCLUDED` 或 `EXCLUDED` 的异常日自动从 8760 模拟参考池中隔离；当全部批次被删除时自动清空历史残留质量告警。
4. **8760 小时时序模拟 (`Simulation8760View.vue` / `LoadSimulationService.java`)**：
   - **优先级 1（手动录入 `MANUAL`）与优先级 2（实测正常日 `ORIGINAL`）**：100% 原值填入。
   - **优先级 3（缺失日模拟补全）**：
     - 优先在 **同月 + 同日类型（`WORKDAY` / `NON_WORKDAY` / `VACATION`）** 的干净实测日中选取相近 $K$ 天；若当月无对应类型样本，自动跨月检索并乘以月度季节度日系数（`ADJACENT_MONTH_FALLBACK`）。
     - 支持三种算法：`STL_FOURIER_AR`（STL 趋势分解 + 4 阶傅里叶日内谐波 + 高斯距离衰减核 + $\text{AR}(1)$ 跨日零点 `23:00 → 00:00` 连续平滑）、`IDW_WEIGHTED`（反距离加权）、`NEAREST_COPY`（最近日直接替代）。
   - **年总电量校准**：若填写 `供电局年总电量校准(kWh)`，系统保持已知实测日电量不变，仅对模拟补全天数按比例缩放以精确贴合目标年总电量。

---

### 3.4 热泵管理中心 (`5000`)

1. **热泵负荷数据管理 (`HeatPumpDataManageView.vue`)**：
   - 独立管理当前项目的所有 `HEAT_PUMP_LOAD` 时序数据集（含从光储测算中心 E 列手动上传自动归档的热泵曲线），支持 24 小时典型日热泵负荷曲线预览、默认激活数据集切换与删除。
2. **热泵 12 时段策略与全年电费测算 (`HeatPumpStrategyView.vue`)**：
   - **功率计算模型**：配置水泵固定功耗 $P_{\text{pump}}$（`kW`）、单台热泵主机功率 $P_{\text{unit}}$（`kW`）以及全年 12 个季节/日期区间与每日开机时段（`startHour ~ endHour`）的工作日开机台数 $N_{\text{work}}$、非工作日开机台数 $N_{\text{rest}}$：
     $$P_{\text{hp}}(d, h) = \begin{cases} P_{\text{pump}} + N(d, h) \times P_{\text{unit}}, & N(d, h) > 0 \\ 0, & N(d, h) = 0 \end{cases}$$
   - **365 天日历与分时电价联动**：自动结合当前项目的工作日历与五段分时电价（TOU）或固定电价，逐时计算全年 8760 小时热泵耗电量（`kWh`）与电费（`元`），输出 12 时段能耗电费对比图表，并与【光储荷情况测算】中的 `hpConfig` 双向同步，同时支持一键将生成的 8760h 策略曲线另存为热泵负荷数据集。

---

### 3.5 光伏测算中心 (`4000`)

#### 1. 光伏出力数据管理 (`PvBaselineDataManageView.vue`)
- 独立管理项目下 `PV_BASELINE` 分类的光伏基准出力曲线及对应的参照装机容量 $P_{\text{ref}}$（默认 `187.0 kWp`）。
- 自动计算基准曲线的峰值出力（`kW`）、累计发电量（`kWh`）、等效年满发利用小时数（`h`）与峰值出力率（`%`），并提供 **日均逐时出力 (`kW`) vs 单 `kWp` 标幺出力 (`kW/kWp`)** 双轴预览图。

#### 2. 混凝土屋面光伏评估 (`RooftopPvEvaluationView.vue` / `RooftopPvCapacityEvaluatorService.java`)
- **单栋建筑 6 步几何与消纳推导模型**：
  1. **参数校核与投影折算**：校核四边女儿墙安全距 $d_{\text{parapet}} \ge 0.8\text{ m}$；若按倾角 $\theta$ 计算，南北水平投影长 $L_{\text{proj}} = L_{\text{mod}} \times \cos(\theta)$。
  2. **东西向单行可排块数**：
     $$N_{\text{cols}} = \left\lfloor \frac{L_{\text{ew}} - 2 \times d_{\text{parapet,ew}}}{W_{\text{mod}} + s_{\text{ew}}} \right\rfloor$$
  3. **南北向可布置排数**：
     $$N_{\text{rows}} = \left\lfloor \frac{W_{\text{ns}} - 2 \times d_{\text{parapet,ns}} + d_{\text{row}}}{L_{\text{proj}} + d_{\text{row}}} \right\rfloor$$
  4. **障碍物避让核减**：支持手填核减块数 $N_{\text{manual}}$ 与在 1:1 CAD 图纸上直接点选排风扇/空调外机/透气孔占用坐标 $N_{\text{slot}}$（自动坐标去重与越界过滤）：
     $$N_{\text{physical}} = \max(0,\ N_{\text{cols}} \times N_{\text{rows}} - (N_{\text{manual}} + N_{\text{slot}}))$$
  5. **屋面物理最大装机容量**：
     $$P_{\text{physical,kW}} = N_{\text{physical}} \times P_{\text{mod,kW}}$$
  6. **消纳负荷约束校核**：
     - **机关/医院 (`GOV_HOSPITAL`)**：提取全年**工作日** `9:00 ~ 16:00` 平均负荷 $P_{\text{limit,kW}}$（支持叠加 E 列热泵与 F 列扩展负荷）。
     - **有寒暑假学校 (`SCHOOL_WITH_VACATION`)**：提取全年**所有日（含寒暑假与周末）** `9:00 ~ 16:00` 平均负荷 $P_{\text{limit,kW}}$。
     - **最终推荐块数与容量**：
       $$N_{\text{recommend}} = \min\left(N_{\text{physical}},\ \left\lfloor \frac{P_{\text{limit,kW}}}{P_{\text{mod,kW}}} \right\rfloor\right), \quad P_{\text{recommend,kW}} = N_{\text{recommend}} \times P_{\text{mod,kW}}$$
- **多栋楼屋面分批计算与合并机制 (`buildings` + `multiMergeMode`)**：
  - 支持在同一项目下添加多栋建筑屋面（如「1号主办公楼」、「2号职工餐厅」、「3号会商中心」），每栋楼独立设置长宽、女儿墙距、组件规格及 CAD 避障点位。
  - **模式一：`UNIFIED_LOAD`（统一总荷消纳截断，默认）**：
    1. 先逐栋分批计算各自的理论块数、避障扣减与物理装机上限 $P_{\text{physical},i}$，汇总全项目总物理容量 $P_{\text{physical,total}} = \sum P_{\text{physical},i}$。
    2. 将 $P_{\text{physical,total}}$ 与项目整体 9~16 点日间消纳均荷 $P_{\text{limit,kW}}$ 比对，得出全项目允许安装的总块数上限 $N_{\text{max,total}}$。
    3. 按各栋物理可装块数占比 $N_{\text{physical},i} / N_{\text{physical,total}}$ + 最大余数贪心法，将 $N_{\text{max,total}}$ 精确分配回每栋楼，并同步渲染每栋楼的 CAD 消纳削减虚线框。
  - **模式二：`INDEPENDENT_LOAD`（分楼独立消纳累加）**：
    - 各栋楼按各自的消纳负荷上限独立截断，再将各栋推荐块数与推荐装机容量直接相加合并。

#### 3. 光储荷 8760 情况测算 (`PvStorageCalculation.vue` / `PvEss8760EngineService.java`)
- **四路可插拔时序输入 (`HourlySeriesProvider`)**：
  - **D 列（日常基础负荷）** + **E 列（热泵负荷）** + **F 列（其他扩展负荷）** = **G 列（总用电负荷 $G_t$）**；
  - **AE 列（光伏基准出力 $J_t$）** 按装机比例缩放得出 **I 列（光伏实际出力 $I_t = J_t \times \frac{P_{\text{installed}}}{P_{\text{baseRef}}}$）**。
- **逐时能量平衡与储能调度状态机**：
  - 光伏直供负荷：$K_t = \min(G_t, I_t)$；净剩余负荷：$L_t = G_t - K_t$。
  - 光伏余电充储：$M_t = \min\left(\max(I_t - K_t, 0),\ P_{\text{ch,max}},\ \frac{E_{\text{max}} - \text{SOC}_{t-1}}{\eta_{\text{ch}}}\right)$；弃光量：$N_t = \max(I_t - K_t - M_t, 0)$。
  - 储能放电：包含超变压器容量削峰放电 $P_t$ 与 TOU 高峰/尖峰套利放电 $Q_t$，受可用电量 $(\text{SOC}_{t-1} - E_{\text{min}}) \times \eta_{\text{dis}}$ 与最大放电功率 $P_{\text{dis,max}}$ 约束。
  - 低谷电网充储：在低谷/深谷时段（$H_t \le -1$）且满足套利价差条件 $C_{\text{peak,month}} \times \eta_{\text{ch}} \times \eta_{\text{dis}} > C_t$ 时，从电网充入 $S_t$。
  - 电网总购电：$V_t = U_t + S_t$，其中负荷网购 $U_t = \min(\max(L_t - P_t - Q_t, 0), P_{\text{transformer}})$。
- **三种分账计费口径（总账恒等校验）**：
  - 实省电费总账恒为：$\text{AD}_t = (G_t - V_t) \times C_t \equiv (K_t + P_t + Q_t - S_t) \times C_t$。
  - `MARGINAL`（推荐默认，零重复计费）：光伏收益 $Z_t = K_t \times C_t$，储能收益 $\text{AA}_t = (P_t + Q_t - S_t) \times C_t$，满足 $Z_t + \text{AA}_t \equiv \text{AD}_t$。
  - `EXCEL_TRANSFER`（内部转结）：光伏收益 $Z_t = (K_t + M_t) \times C_t$，储能收益 $\text{AA}_t = (P_t + Q_t - S_t - M_t) \times C_t$，满足 $Z_t + \text{AA}_t \equiv \text{AD}_t$。
  - `EXCEL_8760_GROSS`（历史表格对照）：光伏按 $K_t + M_t$ 计、储能按 $P_t + Q_t - S_t$ 计，页面显式标注重叠项 $\sum M_t \times C_t$。

---

## 四、 数据库核心表结构清单

| 表名 | 作用说明 | 关键字段 |
| :--- | :--- | :--- |
| `load_project` | 项目树形主表 | `project_id`, `parent_id`, `ancestors`, `node_type` (`GROUP`/`PROJECT`), `scene_type`, `default_year`, `del_flag` |
| `load_calendar` | 工作日历与寒暑假配置表 | `project_id`, `cal_date`, `cal_year`, `day_type` (`WORKDAY`/`NON_WORKDAY`/`VACATION`), `holiday_name` |
| `load_import_batch` | 24h 原始电力表计导入批次表 | `batch_id`, `project_id`, `meter_code`, `meter_name`, `file_name`, `granularity_min`, `record_count` |
| `load_raw_data` | 原始表计逐时采样明细表 | `raw_id`, `batch_id`, `project_id`, `data_date`, `hour_index`, `active_power` (`kW`), `reactive_power` (`kW`) |
| `load_manual_day` | 手工录入单日 24 点负荷表 | `id`, `project_id`, `data_date`, `hourly_values` (`kW`), `remark` |
| `load_aggregated_data` | 同一时刻多表累加负荷表 | `agg_id`, `project_id`, `data_date`, `hour_index`, `total_active_power` (`kW`), `total_reactive_power` (`kW`) |
| `load_quality_issue` | 数据质量异常检出与处置表 | `issue_id`, `project_id`, `data_date`, `rule_code`, `severity`, `status` (`PENDING`/`EXCLUDED`/`KEPT`/`FIXED`) |
| `load_sim_task` | 8760 小时负荷模拟任务主表 | `task_id`, `project_id`, `sim_year`, `algorithm_code`, `total_active_energy` (`kWh`), `peak_active_power` (`kW`) |
| `load_simulated_8760` | 8760 小时模拟结果逐时明细表 | `sim_id`, `sim_task_id`, `project_id`, `hour_of_year`, `data_date`, `hour_index`, `active_power` (`kW`), `data_source_type` |
| `load_categorized_dataset` | **分类时序数据集表（电力/热泵/光伏）** | `dataset_id`, `project_id`, `category` (`ELECTRIC_BASE`/`ELECTRIC_EXT`/`HEAT_PUMP_LOAD`/`PV_BASELINE`), `unit` (`kW`), `reference_cap_kw`, `is_default`, `series_json` |
| `load_project_module_config` | 项目跨模块方案与结果持久化表 | `config_id`, `project_id`, `module_key` (`ROOFTOP_PV`/`PV_STORAGE`/`HEAT_PUMP_CONFIG`/`SCADA_CANVAS`), `config_json`, `result_json` |
| `sys_user` / `sys_role` / `sys_menu` | RBAC 权限与审计日志表 | 含 `sys_user_role`, `sys_role_menu`, `sys_logininfor`, `sys_oper_log` |

---

## 五、 本地构建、测试与运行命令

### 5.1 后端编译与自动化测试（41 项单元与集成测试）
```bash
mvn -f ruoyi-backend/pom.xml test
```
涵盖测试套件：
- [RooftopPvCapacityEvaluatorTest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/test/java/com/ruoyi/loadsim/rooftoppv/RooftopPvCapacityEvaluatorTest.java)：标准 25m×10m 屋面基准、障碍物扣减、机关/学校 8760 消纳截断、**多栋楼分批计算与合并 (`UNIFIED_LOAD`)**。
- [ProjectLinkageIntegrationTest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/test/java/com/ruoyi/loadsim/ProjectLinkageIntegrationTest.java)：跨模块共享上下文、**光储手动上传按电力/热泵/光伏分类自动持久化**、24h 样本循环平铺对齐、过期 `resultJson` 自动清理、级联删除。
- [ProjectTreeSummaryIntegrationTest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/test/java/com/ruoyi/loadsim/ProjectTreeSummaryIntegrationTest.java)：项目树自底向上汇总、勾选过滤、自动补算与 Excel 总表导出。
- [PvEss8760EngineTest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/test/java/com/ruoyi/loadsim/pvstorage/PvEss8760EngineTest.java)：8760 光储荷能量平衡、SOC 状态机、三种分账计费口径、365 天日历外推。
- [LoadSimSystemTest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/test/java/com/ruoyi/loadsim/LoadSimSystemTest.java)：多表同刻累加、数据质量扫描、STL+Fourier+AR(1) 8760 模拟与标准 5 列导出。
- [RbacPermissionIntegrationTest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/test/java/com/ruoyi/loadsim/RbacPermissionIntegrationTest.java)、[LogicalDeleteIntegrationTest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/test/java/com/ruoyi/loadsim/LogicalDeleteIntegrationTest.java)、[AuditLogIntegrationTest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/test/java/com/ruoyi/loadsim/AuditLogIntegrationTest.java)。

### 5.2 前端开发与生产打包
```bash
cd ruoyi-frontend
npm install
npm run dev     # 本地开发服务
npm run build   # 生产构建输出至 ruoyi-frontend/dist
```
