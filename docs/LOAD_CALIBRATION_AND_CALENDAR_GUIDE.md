# 8760 负荷电量联合校准与工作日历联网增强 — 技术文档与使用手册

本文档面向**系统架构师、前后端开发工程师、能源测算咨询工程师与系统管理员**，系统阐述本轮更新涉及的 **8760 负荷电量三元联合校准（分月账单 + 典型日单日总电量 + 年度兜底）、零 24 小时曲线场景模板冷启动、多表号分表独立校准后逐时合表**，以及 **工作日历寒暑假时间段原子维护、中国法定节假日多源联网同步、手工日按电量缩放与收资表跨年寒暑假区间联动** 的技术实现与日常使用手册。

> **配套文档导航**：
> - 系统总体架构与算法逻辑：[SYSTEM_ARCHITECTURE_AND_LOGIC.md](./SYSTEM_ARCHITECTURE_AND_LOGIC.md)
> - 全量生产部署与运维排查：[DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md)
> - 全域 3D GIS 地图首页与 3D 建筑分层手册：[GIS_HOME_AND_3D_BUILDING_GUIDE.md](./GIS_HOME_AND_3D_BUILDING_GUIDE.md)
> - 市政路灯前期普查建档与二期智慧照明手册：[STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md](./STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md)
> - 纯光伏物理仿真微服务专项说明：[PV_GENERATION_ESTIMATION.md](./PV_GENERATION_ESTIMATION.md)
> - 商业授权（License）部署与使用指南：[LICENSE_DEPLOYMENT_AND_USAGE.md](./LICENSE_DEPLOYMENT_AND_USAGE.md)

---

## 目录

- [一、 变更总览与模块联动架构](#一-变更总览与模块联动架构)
- [二、 8760 电量联合校准、零 24h 曲线冷启动与多表合算技术实现](#二-8760-电量联合校准零-24h-曲线冷启动与多表合算技术实现)
- [三、 工作日历寒暑假区间维护与法定节假日联网同步技术实现](#三-工作日历寒暑假区间维护与法定节假日联网同步技术实现)
- [四、 关联页面交互增强（手工单日录入与收资表）](#四-关联页面交互增强手工单日录入与收资表)
- [五、 业务用户使用手册：8760 电量联合校准与多表合算](#五-业务用户使用手册8760-电量联合校准与多表合算)
- [六、 业务与管理员使用手册：工作日历寒暑假维护与法定节假日联网同步](#六-业务与管理员使用手册工作日历寒暑假维护与法定节假日联网同步)
- [七、 自动化测试与验证命令](#七-自动化测试与验证命令)
- [八、 常见问题排查（FAQ）](#八-常见问题排查faq)

---

## 一、 变更总览与模块联动架构

### 1.1 解决的核心工程痛点

1. **零 24 小时实测曲线无法冷启动 8760**：前期勘察阶段常仅取得电网月度电费账单及少数具体日期的抄表日用电量，无连续 24 小时点表计曲线；本次新增场景模板骨架生成器，可直接结合项目日历与电量目标一键产出完整 8760 小时负荷表。
2. **单一全年总量缩放易导致结构失真**：以往按年总量整体等比放大容易抹平基荷比例、忽略季节/日类型差异；本次升级为**「1–12 月分月账单 + 若干具体日期典型日单日总用电量 + 年度总电量兜底」三元联合校准**，支持跨月自学习日类型比例、防倒挂物理护栏、夜间基荷保留与 `MANUAL`/`ORIGINAL` 优先级保护。
3. **医院/高校/综合园区多块电表口径孤立**：现场多块总表或专变电表分别导出月度账单且各表典型日日期互不对齐；本次新增**多表号分表独立校准后逐时合表**模式，每块表独立生成并校准 8760 曲线（支持实测表与冷启动表混合），最终按同一小时精确相加合成项目总 8760。
4. **寒暑假维护繁琐与国家法定节假日人工维护成本高**：新增寒暑假起止时间段原子替换（支持跨年与收资表一键带入，缩减区间时自动安全恢复周末与法定假日）、任意区间覆写安全清除，以及中国法定节假日与调休补班多源联网同步客户端。

### 1.2 跨模块数据流与联动拓扑

```mermaid
flowchart TD
    SUR["SurveyFormWorkspace.vue\n收资表 (月度账单 / 户号 / 寒暑假起止)"] -->|"同步月度账单与户号"| CAL_UI["MonthlyCalibrationDialog.vue\n分月 / 典型日 / 多表合算配置"]
    SUR -->|"一键带入寒暑假起止"| CAL_VIEW["CalendarConfigView.vue\n寒暑假区间与法定节假日同步"]

    ONLINE["多源法定节假日在线 API\n(Custom -> jsDelivr -> Fastly -> timor -> GitHub)"] -->|"超管联网同步 / 离线内置 2024~2027 兜底"| STAT["StatutoryHolidayOnlineClient.java"]
    STAT --> CAL_SVC["CalendarService.java\n全局(0) -> 分组 -> 项目三级继承与原子替换"]
    CAL_VIEW -->|"POST vacation-ranges / clear-range / sync-holidays"| CAL_SVC

    CAL_SVC -->|"日历映射与月日类型统计"| SIM_SVC["LoadSimulationService.java"]
    CAL_UI -->|"POST calibration-config / generate8760"| SIM_SVC
    MAN["ManualDayDialog.vue\n单日24点录入 (含按日电量等比缩放)"] -->|"MANUAL 原值保护"| SIM_SVC

    SIM_SVC -->|"无24h曲线或分表冷启动"| COLD["ColdStartLoadProfileBuilder.java\n6类场景模板骨架 + 量级预归一化"]
    SIM_SVC -->|"有24h曲线"| ENGINE["TimeSeriesSimulationEngine\nSTL_FOURIER_AR / IDW / NEAREST"]
    COLD & ENGINE --> CALIB["MonthlyEnergyCalibrator.java\n三元联合校准 + 日类型比例自学习 + 基荷保留"]
    CALIB -->|"单表落库 / 多表按hourOfYear逐时累加"| OUT[("load_simulated_8760 &\nSIM_CALIBRATION_CONFIG")]
    OUT -.->|"stale_flag=1 失效标记"| DOWN["下游 PV_STORAGE / ROOFTOP_PV"]
```

### 1.3 本次修改与新增文件完整清单（22 项）

| 所属类别 | 文件路径 | 状态 | 核心变更说明 |
| :--- | :--- | :---: | :--- |
| **后端算法** | [ColdStartLoadProfileBuilder.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/algorithm/ColdStartLoadProfileBuilder.java) | 新增 | 零 24h 曲线场景模板骨架生成器与三档量级预归一化 |
| **后端算法** | [MonthlyEnergyCalibrator.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/algorithm/MonthlyEnergyCalibrator.java) | 修改 | 升级为分月+典型日+年度三元联合校准器，新增跨月日类型学习与残差反推 |
| **后端模型** | [TypicalDayEnergyAnchor.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/domain/TypicalDayEnergyAnchor.java) | 新增 | 典型日单日总用电量锚点 DTO 与多格式日期/日类型标准化 |
| **后端模型** | [MeterCalibrationConfig.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/domain/MeterCalibrationConfig.java) | 新增 | 多表号分表校准配置 DTO（支持分表场景、月账单、典型日与基荷覆写） |
| **后端模型** | [EnergyCalibrationSummaryDto.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/domain/EnergyCalibrationSummaryDto.java) | 修改 | 扩展典型日达标明细、跨月学习比例、冷启动标记及多表分表审计摘要 |
| **后端模型** | [SimulationRequestDto.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/domain/SimulationRequestDto.java) | 修改 | 新增典型日锚点、协调策略及多表分表校准请求参数 |
| **后端服务** | [LoadSimulationService.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/LoadSimulationService.java) | 修改 | 集成零曲线冷启动、联合校准、表号自动发现与多表独立校准逐时合表 |
| **后端服务** | [StatutoryHolidayOnlineClient.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/StatutoryHolidayOnlineClient.java) | 新增 | 多源中国法定节假日与调休补班联网同步客户端（带缓存与安全限制） |
| **后端服务** | [CalendarService.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/CalendarService.java) | 修改 | 寒暑假原子区间维护、跨年识别、安全恢复、总览统计及 2024/2027 内置兜底 |
| **后端控制器** | [LoadSimulationController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadSimulationController.java) | 修改 | `calibration-config` 增加 `simYear` 等上下文，`day`/`month` 透传联合与多表参数 |
| **后端控制器** | [LoadCalendarController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadCalendarController.java) | 修改 | 新增 `/summary`、`/vacation-ranges`、`/clear-range`、`/sync-holidays` 接口 |
| **后端配置** | [application.yml](../ruoyi-backend/src/main/resources/application.yml) | 修改 | 新增 `loadsim.calendar.*` 在线节假日同步配置项（`h2` 档默认关闭在线同步） |
| **前端 API** | [loadsim.js](../ruoyi-frontend/src/api/loadsim.js) | 修改 | 扩展 `simApi.getCalibrationConfig` 与 `calendarApi` 新接口封装 |
| **前端工具** | [monthlyCalibrationUtils.js](../ruoyi-frontend/src/utils/monthlyCalibrationUtils.js) | 修改 | 新增典型日解析、日历一致性预检、多表分表归一化与合表总览计算 |
| **前端页面** | [MonthlyCalibrationDialog.vue](../ruoyi-frontend/src/views/loadsim/components/MonthlyCalibrationDialog.vue) | 修改 | 重构支持单总表/多表分表切换、典型日粘贴/预检、合表矩阵与多口径审计视图 |
| **前端页面** | [Simulation8760View.vue](../ruoyi-frontend/src/views/loadsim/Simulation8760View.vue) | 修改 | 新增 `TEMPLATE_CALIBRATION` / `MULTI_METER_CALIBRATION` 展示与零曲线引导 |
| **前端页面** | [CalendarConfigView.vue](../ruoyi-frontend/src/views/loadsim/CalendarConfigView.vue) | 修改 | 寒暑假区间化编辑、快捷文本粘贴、收资带入、法定节假日联网同步卡片与微调 |
| **前端组件** | [ManualDayDialog.vue](../ruoyi-frontend/src/views/loadsim/components/ManualDayDialog.vue) | 修改 | 新增目标单日电量（kWh）输入与「按日电量缩放」24 点曲线功能 |
| **前端组件** | [SurveyFormWorkspace.vue](../ruoyi-frontend/src/views/loadsim/survey/SurveyFormWorkspace.vue) | 修改 | 寒假/暑假由双单日选择升级为 `daterange` 范围选择，支持跨年归一化与天数徽标 |
| **后端测试** | [MonthlyEnergyCalibrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/MonthlyEnergyCalibrationTest.java) | 修改 | 新增联合校准、零 24h 曲线冷启动及多表分表独立校准逐时合表集成测试 |
| **后端测试** | [CalendarVacationAndOnlineSyncTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/CalendarVacationAndOnlineSyncTest.java) | 新增 | 验证多源节假日解析降级、跨年寒暑假原子替换恢复、分组继承与权限拦截 |
| **前端测试** | [monthlyCalibrationUtils.test.mjs](../ruoyi-frontend/src/utils/__tests__/monthlyCalibrationUtils.test.mjs) | 修改 | 新增典型日粘贴解析、一致性预检、多表台账归一化与合表总览单元测试 |

---

## 二、 8760 电量联合校准、零 24h 曲线冷启动与多表合算技术实现

### 2.1 三种执行路径与任务标识

| 执行路径 | 触发条件 | 任务 `algorithmCode` | 明细 `dataSourceType` | 核心特点 |
| :--- | :--- | :--- | :--- | :--- |
| **常规实测模拟 + 联合校准** | 单总表口径且存在清洗后的 24h 实测负荷日 | `STL_FOURIER_AR` / `IDW_WEIGHTED` / `NEAREST_COPY` | `ORIGINAL` / `MANUAL` / `SAME_MONTH_SIM` / `ADJACENT_MONTH_FALLBACK` | 实测日与手工日原值保留，模拟补全日参与联合电量校准 |
| **零 24h 曲线冷启动** | 单总表口径且可用 24h 实测日为 `0`，同时配置了分月/典型日/年电量目标 | `TEMPLATE_CALIBRATION` | `TEMPLATE_CALIBRATED` | 按 6 类场景标准模板生成骨架后执行三元联合校准；若既无 24h 数据也无电量目标则返回明确参数提示 |
| **多表号分表校准合表** | 开启 `multiMeterCalibrationEnabled = true` | `MULTI_METER_CALIBRATION` | 由各分表合并推导（全实测 `ORIGINAL` / 全模板 `TEMPLATE_CALIBRATED` / 含回退或常规模拟） | 各启用表计按自身数据（有实测走 `RAW_METER_CURVE`，无实测走 `TEMPLATE_COLD_START`）独立生成校准后再按 `hourOfYear` 逐时累加 |

### 2.2 零 24h 曲线冷启动骨架生成器（`ColdStartLoadProfileBuilder.java`）

当项目无可用 24 小时实测曲线时，[ColdStartLoadProfileBuilder.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/algorithm/ColdStartLoadProfileBuilder.java) 执行以下两步构造 8760 初始骨架：

1. **24h 日内轮廓与季节基线选择**：
   - **6 类场景标准模板**：内置 `GENERAL`（通用综合）、`OFFICE`（办公楼/政务）、`SCHOOL`（学校/寒暑假）、`HOSPITAL_24H`（医院 24 小时）、`NORTH_HEATING`（北方电采暖）、`MUNICIPAL_STREETLIGHT`（市政路灯照明）6 套三日型 24 小时轮廓（路灯按傍晚 18:00 至次日 06:00 亮灯曲线构建），并按场景叠加对应 12 个月季节系数。无功功率默认按有功功率的 `0.15` 倍生成。
2. **三档量级预归一化（`computePreNormalizationScale`）**：
   - 为防止后续 `BASELOAD_PRESERVING`（保留基荷模式）误把模板自身的无量纲数值当作真实固定基荷，系统在进入联合校准前会先按目标量级等比缩放初始骨架：
     1. 若已填报分月目标，按「已填月份目标之和 ÷ 对应月份模板原始之和」缩放；
     2. 否则若已填报全年总目标，按「全年总目标 ÷ 模板原始全年总量」缩放；
     3. 否则若仅有典型日锚点，按「各典型日目标之和 ÷ 对应同月同日类型模板日均之和」缩放。

### 2.3 分月 + 典型日 + 年度三元联合校准算法（`MonthlyEnergyCalibrator.java`）

[MonthlyEnergyCalibrator.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/algorithm/MonthlyEnergyCalibrator.java) 同时向后兼容既有 5 参分月/年度签名与最新 8 参联合校准签名：

1. **校准类型判定（`calibrationType`）**：
   - 无典型日：`NONE` / `MONTHLY` / `ANNUAL` / `MONTHLY_WITH_ANNUAL_REMAINDER`；
   - 含典型日：`TYPICAL_ONLY`（仅典型日）、`MONTHLY_AND_TYPICAL`（分月+典型日）、`TYPICAL_WITH_ANNUAL`（典型日+年度兜底）、`MONTHLY_TYPICAL_ANNUAL`（三元全配置）。
2. **典型日锚点解析（[TypicalDayEnergyAnchor.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/domain/TypicalDayEnergyAnchor.java)）**：
   - 支持标准 `yyyy-MM-dd` 及 `yyyy-M-d`、`yyyy/M/d`、`yyyy.M.d` 日期格式，支持 `WORKDAY`/`NON_WORKDAY`/`VACATION` 与中文别名（留空自动按锚点所属年份的项目工作日历识别）；
   - **同年精确锁日 vs 跨年参考**：若锚点日期 `dataDate` 落在目标模拟年份内（`crossYear = false`），系统优先精确锁定该具体日期的总电量；若落在往年（如用 2025 年抄表日指导 2026 年模拟，`crossYear = true`），则作为目标年同月同日类型的典型代表；`representMonthDayType = false` 时仅锁定具体单日，不代表同月同类型其他日期。
3. **跨月日类型比例自学习（`learnDayTypeRatios`）**：
   - 优先从同月成对锚点中提取 `非工作日/工作日`（钳制 `[0.10, 1.30]`）与 `寒暑假/工作日`（钳制 `[0.05, 1.15]`）中位数比例；
   - 若样本跨在不同月份，则利用月度目标日均强度（优先月账单、次选校准前月均）做季节性去偏后再跨月配对，将学到的比例写入 `learnedNonWorkdayRatio` / `learnedVacationRatio`，并用于优化未填典型日月份的内部结构。
4. **逐月 4 类求解分支（默认 `reconciliationStrategy = "MONTHLY_STRICT"`）**：
   - **Case A（有月度账单 + 有该月典型日）**：
     - *Sub-case 1A（部分日类型已锚定 + 存在未锚定日类型）*：先锁定同年具体日期与已锚定日类型，计算 `unanchoredResidual = monthlyTarget - fixedSum - anchoredPlannedSum`，通过物理防倒挂护栏检验（例如已锚定工作日时，隐含 `NON_WORKDAY / WORKDAY` 须处于 `[0.08, 1.25]`、`VACATION / WORKDAY` 处于 `[0.03, 1.10]` 等）后，由未锚定日类型吸收月度残差（多未锚定日类型间继续保持学到的相对比例）。
     - *Sub-case 1B（全类型已锚定或残差触发护栏）*：先将所有可调模拟日按期望日类型结构预对齐；若允许严格锁日且其余模拟日吸收比处于安全区间（含日类型锚点 `[0.45, 2.20]`；仅锁具体日期时放宽至 `[0.15, 5.0]` 且均值比在 `[0.15, 6.0]`），则严格锁定同年具体典型日（`EXACT_LOCKED`）并由当月其余模拟日吸收月账单偏差；若严重冲突导致硬锁不可行，则按结构保持相对比例后整月按月度账单守恒缩放（标为 `RELAXED_FOR_MONTHLY` 并生成告警）。
     - 当典型日推算月电量与月账单偏差超过 `±15%`（`TYPICAL_DEVIATION_WARN_PCT = 15.0`）时记录预警提示核对抄表周期或日历。
   - **Case B（有月度账单 + 无该月典型日）**：先按跨月学到的日类型比例对齐模拟日结构，再执行月度校准。
   - **Case C（无月度账单 + 有该月典型日）**：锁定同年典型日，其余日类型按学习比例联动推算。
   - **Case D（既无月度账单也无典型日）**：无年度目标时仅优化日类型相对比例（`RATIO_ALIGNED`）；若设置了 `targetAnnualEnergy`，则统一承接年度目标扣除已锚定月份后的剩余电量。
5. **保留基荷与数据来源保护（`calibrateBucket`）**：
   - **来源保护优先级**：`MANUAL`（手工录入 24 点）在所有场景下**绝对不参与缩放**；`ORIGINAL`（表计实测曲线）在仅缩放模拟日（`SIM_ONLY`）比值位于 `[0.15, 5.0]` 时保持原值，仅当极端差额导致纯模拟日无法吸收时才会扩展至 `NON_MANUAL`（`MANUAL` 仍不受影响）；典型日锚点落在手工日/实测日时会标为 `SKIPPED_MANUAL` / `SKIPPED_ORIGINAL` 并跳过覆盖。
   - **基荷估算与防越界降级**：`BASELOAD_PRESERVING` 模式下未指定 `fixedBaseloadKw` 时，自动取夜间 0–5 时 `P20` 与全时段 `P10` 的较小值作为基荷底盘 $b_0$，仅按 $\alpha = (\text{targetForPool} - E_{\text{base}}) / E_{\text{var}}$ 缩放增量部分；当增量电量过小、目标低于估算基荷或 $\alpha \notin [0.05, 6.0]$ 时，自动降级为整体等比缩放（`PROPORTIONAL_FALLBACK`），确保功率非负且无功功率按同比例同步更新。

### 2.4 多表号分表独立校准后逐时合表（`LoadSimulationService.java`）

1. **自动表号发现（`discoverProjectMeters`）**：合并查询项目下已导入 24h 表计批次的去重 `meterCode`（标记 `source = "RAW_IMPORT"` 与有效实测天数）以及项目收资表电力板块 `accountNo` 字段（按逗号、顿号、分号、换行拆分为 `source = "SURVEY"`），支持前端一键带入。
2. **分表独立计算与逐时累加**：
   - 按启用状态（`enabled != false`）过滤有效表计；每块表计可配置独立的 `sceneType`、`fixedBaseloadKw`、`targetAnnualEnergy`、分月目标与典型日锚点（**各表典型日日期互不要求同一天**）；
   - 单表有清洗后的 24h 曲线走 `TimeSeriesSimulationEngine`（`RAW_METER_CURVE`），无 24h 曲线走 `ColdStartLoadProfileBuilder`（`TEMPLATE_COLD_START`）；
   - 若某启用表计既无该表 24h 曲线又未填报任何分月/典型日/年电量目标，系统立即报错拦截提示补填或停用该表；
   - 各表分别完成 `MonthlyEnergyCalibrator` 校准后，按相同 `hourOfYear` 精确累加有功/无功功率，并计算校准前同时峰值、合表后总电量、合表同时峰值（`afterPeakKw`）、各分表电量占比（`sharePct`）与缺表月份提醒；
   - **重要口径说明**：多表合算模式下为严格保证合表逐月/全年电量等于各分表账单之和，**不使用项目级手工单日数据覆写合表曲线**（并在 `warnings` 中显式提示）。

### 2.5 配置持久化与后端 REST 接口契约

校准配置与最近一次审计摘要统一持久化于数据库 `load_project_module_config` 表（`module_key = "SIM_CALIBRATION_CONFIG"`），不额外新增数据表。相关接口定义如下：

| 接口方法与路径 | 权限控制 | 核心能力与新增字段说明 |
| :--- | :--- | :--- |
| `GET /api/loadsim/simulate/calibration-config` | `loadsim:sim:list` 或 `loadsim:sim:exec` | 新增可选参数 `simYear`；返回 `hasCleanHourlyData`、`cleanHourlyDayCount`、`knownMeters`、已保存 `config` 与 `lastCalibrationSummary`、收资表月账单 `surveyMonthlyBills`（自动将万 kWh 转为 kWh）、以及基于项目日历生成的 `calendarMonthDayCounts`（各月工作日/非工作日/寒暑假天数）与 `calendarDayTypes`（覆盖目标年、上一年及已填跨年锚点年份） |
| `POST /api/loadsim/simulate/calibration-config` | `loadsim:sim:exec`（及叶子项目写校验） | 保存单总表/多表分表校准配置（支持透传 `simYear` 立即刷新对应年份日历预检结构），并保留既有 `result` 审计摘要 |
| `POST /api/loadsim/simulate/generate8760` | `loadsim:sim:exec`（`loadsim` 模块 License） | 支持传入 `typicalDayEnergies`、`reconciliationStrategy`、`multiMeterCalibrationEnabled`、`meterCalibrations` 等全量参数；执行生成后同步回写 `SIM_CALIBRATION_CONFIG`，并返回完整 `calibrationSummary` 与自动标记下游 `PV_STORAGE`/`ROOFTOP_PV` 为 `stale_flag=1` |
| `POST /api/loadsim/simulate/day` & `/month` | `loadsim:sim:exec` | `buildSimulationRequest` 同步解析 `typicalDayEnergies`、`reconciliationStrategy`、`multiMeterCalibrationEnabled` 与 `meterCalibrations` |
| `GET /api/loadsim/simulate/analytics` | `loadsim:sim:list` | 查询任务统计图表时自动附带对应任务的 `calibrationSummary` |

---

## 三、 工作日历寒暑假区间维护与法定节假日联网同步技术实现

### 3.1 多源中国法定节假日联网客户端（`StatutoryHolidayOnlineClient.java`）

[StatutoryHolidayOnlineClient.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/StatutoryHolidayOnlineClient.java) 支持获取 `2007~2099` 年中国法定放假与调休补班安排：

| 优先级 | 数据源标识 | 接口模板 / 数据格式 | 备注 |
| :---: | :--- | :--- | :--- |
| 1 | `CUSTOM_n` | 配置于 `loadsim.calendar.custom-source-urls`（自动兼容 `holiday-cn` 与 `timor.tech` 格式） | 供纯内网/私有镜像源部署优先命中 |
| 2 | `HOLIDAY_CN_JSDELIVR` | `holiday-cn`（jsDelivr CDN） | 含国务院办公厅放假公告链接 `papers` |
| 3 | `HOLIDAY_CN_FASTLY` | `holiday-cn`（Fastly CDN 镜像） | CDN 容灾 |
| 4 | `TIMOR_TECH` | `timor.tech` 节假日年度 API | 第三方备用 API |
| 5 | `HOLIDAY_CN_GITHUB` | `holiday-cn`（GitHub Raw） | 兜底在线源 |

- **安全与缓存机制**：单次响应体积严格上限 `2 MB`；成功抓取结果在内存按年缓存（默认 `360` 分钟）；所有源均失败时写短时负缓存（`5` 分钟，用户显式点击前端同步按钮时传 `bypassCache = true` 绕过缓存）；在线拉取不可用时，回退至 [CalendarService.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/CalendarService.java) 内置规则（本次已将内置规则从 2025–2026 年扩充至 **2024–2027 年**）。

### 3.2 `application.yml` 配置项说明

已在 [application.yml](../ruoyi-backend/src/main/resources/application.yml) 增加以下环境变量映射（注意 `h2` 演示/测试 Profile 下默认将 `LOADSIM_CALENDAR_ONLINE_SYNC` 设为 `false`，避免离线测试阻塞或外部抖动）：

| 环境变量 | 配置键 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `LOADSIM_CALENDAR_ONLINE_SYNC` | `loadsim.calendar.online-sync-enabled` | `true`（`h2` Profile 为 `false`） | 初始化全局某年份日历时是否优先联网拉取法定节假日 |
| `LOADSIM_CALENDAR_CONNECT_TIMEOUT_MS` | `loadsim.calendar.connect-timeout-ms` | `4000` | 联网同步连接超时（毫秒，最小 `500`） |
| `LOADSIM_CALENDAR_READ_TIMEOUT_MS` | `loadsim.calendar.read-timeout-ms` | `6000` | 联网同步读取超时（毫秒，最小 `1000`） |
| `LOADSIM_CALENDAR_CACHE_TTL_MINUTES` | `loadsim.calendar.cache-ttl-minutes` | `360` | 节假日内存缓存有效时长（分钟） |
| `LOADSIM_CALENDAR_HOLIDAY_URLS` | `loadsim.calendar.custom-source-urls` | 空 | 自定义 JSON 源 URL 模板（逗号分隔，含 `{year}` 占位符） |

### 3.3 寒暑假原子区间维护、跨年延伸与安全恢复（`CalendarService.java`）

1. **区间原子替换（`saveVacationRanges`）**：
   - 限制单段区间不超过 `366` 天，起止年份允许落在 `[year - 1, year + 1]`（满足跨年寒假需求）；
   - 开启 `replaceExistingYearVacations = true`（默认）时，系统会先清理当前作用域下本年度的旧 `VACATION` 覆写，**并自动探测连续衔接的上年 12 月尾段或次年 1–3 月尾段一并清除**；当旧覆写被物理/逻辑清除后，被缩减或删除的日期会严格回退到上级分组或全局国家法定节假日与周末基线，**不会发生“删除寒假却把周六日或春节误改回工作日”的缺陷**；保存完成后通过 `notifyCalendarStale` 自动触发下游重新计算提醒。
2. **跨年边界连续提取（`extractMergedVacationRanges`）**：
   - 按日期连续性、相同继承来源（`GLOBAL` / `GROUP` / `PROJECT`）及不混并寒假/暑假标签的规则合并区间，且在首日为 `1月1日` 或末日为 `12月31日` 时自动向相邻年份探测延伸，正确输出跨年 `startDate`、`endDate`、`crossYear` 标记、`category`（`WINTER` / `SUMMER` / `OTHER`）及区分 `ownVacationRanges`（`editable = true`）与 `inheritedVacationRanges`。
3. **区间安全清除（`clearDateRangeOverrides`）**：支持一键清除任意起止区间内的自定义覆写（项目/分组作用域删除覆盖记录以恢复继承；全局作用域还原为法定/周末基线）。

### 3.4 工作日历控制器接口增强（`LoadCalendarController.java`）

| 接口方法与路径 | 权限控制 | 能力与行为说明 |
| :--- | :--- | :--- |
| `GET /api/loadsim/calendar/list` | `loadsim:calendar:list` + 项目可读校验 | 参数 `month` 改为可选，不传时返回全年 `1~12` 月完整日历行 |
| `GET /api/loadsim/calendar/summary` | `loadsim:calendar:list` + 项目可读校验 | 返回全年日类型统计 `stats`、合并寒暑假 `vacationRanges` / `ownVacationRanges` / `inheritedVacationRanges`、法定节假日区间、调休补班日期与同步来源元信息 `holidaySyncMeta` |
| `POST /api/loadsim/calendar/vacation-ranges` | `loadsim:calendar:edit` + 项目读写/超管校验 | 原子保存寒假、暑假及其他集中放假时间段 |
| `POST /api/loadsim/calendar/clear-range` | `loadsim:calendar:edit` + 项目读写/超管校验 | 安全清除指定日期区间自定义覆盖 |
| `POST /api/loadsim/calendar/sync-holidays` | `loadsim:calendar:edit` + **仅限超级管理员** | 非超管严格返回 `403`；仅重建全局基准 `projectId = 0`，**绝不破坏各项目寒暑假覆盖**；当 `fallbackToBuiltin = false` 且断网时返回错误提示并完整保留已入库全局数据 |

---

## 四、 关联页面交互增强（手工单日录入与收资表）

1. **手工单日 24 点录入弹窗（[ManualDayDialog.vue](../ruoyi-frontend/src/views/loadsim/components/ManualDayDialog.vue)）**：
   - 在预览图工具栏右侧新增「目标单日电量 (kWh)」输入框与 **`按日电量缩放`** 按钮；
   - 点击后自动计算缩放比 $\text{ratio} = \text{target} / \sum_{h=0}^{23} P_h$，对 24 个小时功率做 4 位小数等比缩放，同时回写逗号分隔文本区并实时更新 ECharts 曲线预览与峰谷统计，方便快速基于预设典型曲线构造满足特定日总电量的 `MANUAL` 曲线。
2. **项目收资表工作台（[SurveyFormWorkspace.vue](../ruoyi-frontend/src/views/loadsim/survey/SurveyFormWorkspace.vue)）**：
   - 将学校等行业模板「总体情况」卡片中的寒假时间、暑假时间由双独立日期输入框升级为一体式 `daterange` 区间选择器，继续兼容存储底层 `winterVacationStart` / `winterVacationEnd` / `summerVacationStart` / `summerVacationEnd` 字段；
   - 内置 `normalizeSurveyVacDate` 与 `buildSurveyVacRange` 自动兼容历史 `MM-DD` / `M月D日` 与跨年日期归一化，右侧实时展示 `XX天` 徽标，与工作日历页面的「从收资表带入寒暑假」双向对齐。

---

## 五、 业务用户使用手册：8760 电量联合校准与多表合算

入口：**左侧工作台 → `电力负荷分析` → `8760 小时时序模拟`**（`/loadsim/simulation-8760`），点击右上角或表单内的 **`配置分月 / 典型日校准`** 按钮（若当前项目尚未导入任何 24h 曲线且未生成过 8760，空状态区也提供了 **`填报分月 + 典型日电量直接生成`** 快捷按钮）。

### 5.1 场景 A：无 24h 实测曲线，仅凭月账单 + 典型日冷启动生成 8760

1. 确认弹窗顶部「录入与合表方式」处于 **`单总表口径`**（默认），顶部绿色提示条会显示“无 24h 曲线冷启动模式已就绪”。
2. **填报 1–12 月分月账单**：
   - 若项目收资表已录入用电量，直接选择年份点击 **`从收资表一键带入 (已换算kWh)`**；
   - 或点击 **`粘贴 Excel 12月数据`**，选择单位（`kWh` 或 `万 kWh`），直接粘贴 Excel 中复制的一行或一列 12 个数值（支持自动跳过“1月”等文字表头）并点击解析填入。
3. **填报典型日单日总用电量（推荐同时提供工作日与非工作日/寒暑假代表日）**：
   - 点击 **`+ 添加典型日`** 选择具体日期、输入单日总电量（kWh），或点击 **`批量粘贴典型日 (日期+电量)`** 从 Excel 按行粘贴（示例格式：`2026-07-24  4200  夏季高温工作日`）；
   - 选择具体日期后，系统自动识别该日期在项目工作日历中的日类型（如 `工作日`、`非工作日`、`寒暑假`），跨年历史日期会自动打上 **`跨年`** 橙色标签；如供电局记录日期实际为特殊调休/停产日，可在下拉框手动覆写日类型。
4. **查看一致性预检并生成**：在典型日表格下方实时核对「日历联动一致性预检」，确认无误后点击 **`保存并重新生成 8760`**，系统即按模板冷启动并联合校准生成完整 8760 小时负荷表（明细来源标注为青色 **`模板校准合成`**）。

### 5.2 场景 B：已有 24h 实测曲线下的精细联合校准

1. 右上角校准模式默认选择 **`保留基荷，仅缩放温敏/占用增量 (推荐)`**（可手动指定已知的 `固定基荷功率 (kW)`，留空则由系统按夜间低谷自动估算）；如需整体等比缩放则选 `传统整体等比缩放`。
2. 对“典型日是否代表同月同日类型”的开关（`代表同月同类型`）：
   - **开启（默认）**：既锁定该具体日期的单日电量（同年日期），也作为该月同日类型的日均代表参与其余模拟日与未填月的结构推导；
   - **关闭**：仅把该日期当作特殊个案锁定单日总电量，不向同月其他同类型日推广。
3. 手工录入（`MANUAL`）与正常实测（`ORIGINAL`）日受优先级保护；若需对所有月份中未填报月账单的部分设置年总电量兜底，可在顶部填入 `全年总电量兜底 (kWh)`。

### 5.3 场景 C：多电表分表独立校准后逐时合表

适用于一个园区/医院/学校下挂接多块独立计费电表且各表抄表/典型日口径独立的场景：

1. 在弹窗顶部将「录入与合表方式」切换为 **`多表号分表校准 → 逐时合表`**。
2. **添加分表页签**：
   - 若项目已导入过分表 24h 数据或在收资表填过多个户号，点击工具栏 **`一键带入项目已有表号`** 自动生成对应分表 Tab；
   - 也可点击 **`+ 新增表号`** 手工添加（每块表必填唯一的 **`表号 / 户号`**）。
3. **逐表配置参数**：在各分表页签内分别维护表计名称、`分表场景画像`（留空继承项目默认场景，也可单独指定如 `办公楼` / `医院24小时` / `通用综合`）、分表固定基荷与年兜底电量，并单独粘贴或录入该表的 `1–12 月分月电量` 与 `典型日单日总用电量`（各表典型日日期**不必一致**，临时备用的电表可拨动 `暂不计入` 开关剔除出合表）。系统会提示该表是`已匹配实测 24h 曲线`还是`无该表 24h 曲线，将按分表场景模板冷启动`。
4. **合表汇总总览与生成**：切换至 **`合表汇总总览`** 页签，检查「各分表台账与月度电量占比」及「1–12 月多表合表电量矩阵」（缺表月份会显示黄色预警标记）。确认无误后点击底部 **`保存并按分表合算生成 8760`**。
5. **多口径审计核验**：生成完毕后再次打开校准弹窗底部，可在「最近一次校准审计摘要」切换 **`全项目合表总计`** 或**任意单块表号**，分别核对逐月校准前后对比、工作日/非工作日/寒暑假日均电量、典型日误差与降级预警。

### 5.4 场景 D：单日 24 点手工录入按日电量快速缩放

在 `电力负荷分析` 或 8760 页面打开「单日 24 点手工负荷录入」弹窗，先点击任意行业预设曲线（或粘贴实测 24 点波形），在预览区上方输入 **`目标单日电量(kWh)`** 后点击 **`按日电量缩放`**，即可瞬间将 24 点曲线调整至目标单日电量并预览峰谷差后保存。

---

## 六、 业务与管理员使用手册：工作日历寒暑假维护与法定节假日联网同步

入口：**左侧工作台 → `项目与前期管理` → `工作日历与节假日`**（`/loadsim/calendar-config`）。

### 6.1 学校 / 分组寒暑假时间段设置

1. **选择作用域与年份**：在页面右上角下拉框选择目标学校项目或上级教育分组（建议在集团/教育局分级目录下统一维护寒暑假，下属子项目自动继承，卡片顶部会以橙色胶囊展示继承来源与起止日期），并选定目标年份。
2. **三种方式填写寒假、暑假及其他集中放假区间**：
   - **日期范围直选**：直接在「寒假时间段」「暑假时间段」选择起止日期（寒假支持跨年选取如 `2025-12-25 至 2026-02-20`）；如有春假、秋假或工厂集中检修，可点击 `+ 添加其他区间` 增加自定义放假段并填写名称。
   - **收资文本快捷粘贴**：在下部输入框粘贴文本（例如 `寒假 1月15日-2月25日，暑假 7月5日-8月31日`）点击 **`识别填入`** 自动拆解填入。
   - **从收资表带入**：当当前作用域为具体项目时，点击卡片右上角 **`从收资表带入寒暑假`** 直接读取收资表填写的寒暑假区间。
3. **保存与安全清空**：点击 **`保存寒暑假时间段`** 生效；若日后缩减寒暑假天数或点击 **`清空本年寒暑假`**，被移出的日期会自动恢复为国家法定节假日与周末（不会错误覆盖法定休息日）。

### 6.2 超级管理员一键联网同步国家法定节假日

1. 在右上角选择目标年份（如 `2027`），超级管理员用户可见 **`联网同步 XXXX 年法定节假日`** 主按钮，点击后系统自动按多源优先级从国务院公告权威数据源拉取该年放假与调休补班日期。
2. 同步成功后，下方「国家法定节假日与调休补班一览」卡片实时刷新：
   - 展示同步状态徽标（`已联网同步` / `本地内置规则`）、数据源名称、同步时间及**`国务院放假公告原文`**外链；
   - 展示全年工作日、非工作日、寒暑假、法定放假及调休补班天数 KPI，点击下方任意节日或补班标签可一键定位到下表对应月份。
3. **安全保护说明**：联网同步仅更新全局基准（`ID:0`），**完整保留所有项目和分组已设置的寒暑假**；若服务器断网且拉取失败，当前全局日历不会被破坏。

### 6.3 逐日明细筛选、区间批量微调与恢复继承

- **筛选浏览**：下方「逐日明细与微调」支持选择 **`全年 1~12月`** 或单月，并可按负荷日类型（`工作日` / `非工作日` / `寒暑假`）和继承来源（`当前覆写` / `分组继承` / `全局法定`）过滤。
- **区间批量微调**：点击 **`区间批量微调`** 展开区间操作栏，可指定起止日期与说明一键标为寒暑假/非工作日/工作日，或点击 **`恢复法定基线（清除覆写）`** 安全移除自定义覆盖。
- **单日微调**：表格操作列支持单日一键切换日类型；对于本层手动修改过的日期，点击 **`恢复继承`** 即可撤回自定义修改并重新继承上级分组或全局法定基准。

---

## 七、 自动化测试与验证命令

### 7.1 后端单元测试与 H2 集成测试

在仓库根目录或 `ruoyi-backend/` 执行（需先准备测试用商业授权文件与可写状态路径）：

```bash
LOADSIM_LICENSE_PATH=/path/to/license.lic LOADSIM_LICENSE_STATE_PATH=/tmp/loadsim-test.state \
  mvn -f ruoyi-backend/pom.xml test -Dtest=MonthlyEnergyCalibrationTest,CalendarVacationAndOnlineSyncTest
```

涵盖校验点：
- [MonthlyEnergyCalibrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/MonthlyEnergyCalibrationTest.java)：保留基荷、增量越界降级、`MANUAL`/`ORIGINAL` 原值保护、收资表万 kWh 换算、分月+跨年/同年典型日联合校准、部分类型残差反推与冲突守恒护栏、零 24h 曲线项目冷启动生成（`TEMPLATE_CALIBRATION` / `TEMPLATE_CALIBRATED`）及多表号独立校准逐时合表（`MULTI_METER_CALIBRATION`、停用表排除、启空表拦截）。
- [CalendarVacationAndOnlineSyncTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/CalendarVacationAndOnlineSyncTest.java)：多源节假日客户端解析（jsDelivr → `timor.tech` 降级 → 断网安全返回）、分组寒暑假继承、跨年寒假缩减替换安全恢复周末/元旦/春节、`clear-range` 恢复及非超管调用 `sync-holidays` 严格拦截 `403` 等。

### 7.2 前端工具单元测试（Node 原生 `--test`）

```bash
node --test ruoyi-frontend/src/utils/__tests__/monthlyCalibrationUtils.test.mjs
```

涵盖 [monthlyCalibrationUtils.test.mjs](../ruoyi-frontend/src/utils/__tests__/monthlyCalibrationUtils.test.mjs) 对月度数组/Map 转换、Excel 文本/万 kWh 粘贴解析、多格式日期与典型日文本粘贴、日历联动一致性预检、多表台账归一化与合表总览矩阵及徽标文本格式化的全部断言。

---

## 八、 常见问题排查（FAQ）

| 现象 | 常见原因 | 排查与解决方法 |
| :--- | :--- | :--- |
| **没有 24h 负荷表时点击“生成 8760”提示错误被拦截** | 项目可用 24h 实测日为 `0`，且尚未配置任何分月电量、典型日或全年目标 | 点击空状态引导或右上角 **`配置分月 / 典型日校准`**，至少填写分月账单、典型日或全年电量目标之一后点击 **`保存并重新生成 8760`** |
| **典型日联动预检出现黄色（超 ±15%）或红色冲突提醒** | 典型日与月度总账单差异较大（可能抄表起止跨自然月、该月含寒暑假/停产日尚未配置到日历，或所选典型日属于极端峰/谷值日） | ① 核对项目工作日历寒暑假及节假日是否正确；② 若该日期确为特例日，关闭该行的 **`代表同月同类型`** 开关；③ 若月账单可信，直接保存生成即可，引擎会优先严格守恒月度总电量 |
| **审计表“执行方式”显示「护栏降级等比」(`PROPORTIONAL_FALLBACK`)** | 目标电量低于估算基荷电量、可调负荷无明显波动，或增量缩放系数超出安全范围 `[0.05, 6.0]` | 检查该月目标电量与项目日历是否漏标长假；如确认真实基荷与表单估算有差异，可手工在弹窗填写准确的 **`固定基荷功率 (kW)`** |
| **启用多表合算后，之前录入的“手工单日 24 点”曲线没有覆盖合表结果** | 多表合算模式下系统为保证各分表独立校准之和与各表月账单严格守恒，刻意禁止项目级手工单日覆写合表输出 | 属设计预期行为（审计摘要 `warnings` 也会给出提示）；如需体现单日曲线特征，请将该表实测曲线导入至对应 `meterCode` 批次 |
| **多表合算提示启用空白表错误，或总览矩阵出现黄色「缺表」标签** | ① 某开启计入合表的表计既无实测 24h 曲线也未填任何电量目标；② 该表某个月未填月账单 | ① 对无任何数据的表计补填电量目标或将 `计入合表` 开关关闭；② 个别表缺月属允许范围，系统会自动按该表自身基准或典型日估算后再与其他表逐时累加 |
| **点击「联网同步法定节假日」提示 403 或普通用户看不到按钮** | 全局国家法定节假日基准（`ID:0`）涉及全平台所有项目，仅允许具备超管角色（`admin`）及 `loadsim:calendar:edit` 权限的用户执行 | 使用超级管理员账号登录操作；普通业务员/项目专员只需选择具体分组或学校项目设置各自寒暑假与局部调休覆写 |
| **内网环境无法访问公网 CDN，点击联网同步法定节假日失败** | 生产部署机无出网权限，无法访问 jsDelivr / Fastly / `timor.tech` / GitHub | ① 系统已内置 **2024–2027 年**法定节假日与调休补班兜底规则；② 如需内网同步未来年份，可将合规 JSON 托管于内网 HTTP 服务并配置环境变量 `LOADSIM_CALENDAR_HOLIDAY_URLS`（支持 `{year}` 占位符） |
| **把学校原来的寒假时间改短后，担心空出来的周末或春节变成了工作日** | 误解旧区间直接批量覆盖机制 | 本次采用 `saveVacationRanges` 原子替换：先清理旧年度（含跨年衔接段）的 `VACATION` 标记再写入新区间，移出日期自动回退上级分组与全局法定节假日/周末，绝不会误改周末或法定假日 |
