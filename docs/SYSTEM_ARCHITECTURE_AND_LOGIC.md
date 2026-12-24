# 综合能源负荷模拟与光储荷评估系统 — 整体架构与运行逻辑说明书

本文档全面梳理系统截至 **3.8.8（2026-12）全功能版本** 的**总体架构设计、多模块工程拆分与双形态交付、8 大一级菜单（含三级嵌套目录）映射、核心业务与数学/物理算法口径、跨模块联动失效机制、安全治理与 RSA-3072 商业授权体系、36 张核心数据库表、28 个 REST 控制器以及自动化测试矩阵**。

> **配套文档导航**：
> - AI 智能中心架构设计、实现详解与使用手册：[AI_CENTER_DESIGN_AND_GUIDE.md](./AI_CENTER_DESIGN_AND_GUIDE.md)
> - 收资资料 AI 智能抽取预填与逻辑矛盾校验手册（Phase 2 已落地）：[AI_SURVEY_EXTRACT_GUIDE.md](./AI_SURVEY_EXTRACT_GUIDE.md)
> - 【规划设计】平台 AI 四阶段演进路线与 Magpie MCP / Agent 接入架构：[AI_MCP_AND_AGENT_DESIGN.md](./AI_MCP_AND_AGENT_DESIGN.md)
> - 全栈依赖与运行时升级说明书（JDK 21 / Spring Boot 3.5 / Vue 3.5 / Vite 6）：[DEPENDENCY_UPGRADE_GUIDE.md](./DEPENDENCY_UPGRADE_GUIDE.md)
> - 8760 负荷电量联合校准与工作日历联网增强手册：[LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md](./LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md)
> - 市政路灯前期普查建档与二期智慧照明模块说明书：[STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md](./STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md)
> - 全域 3D GIS 地图首页与 3D 建筑分层技术文档与使用手册：[GIS_HOME_AND_3D_BUILDING_GUIDE.md](./GIS_HOME_AND_3D_BUILDING_GUIDE.md)
> - 全量生产部署、容器编排与运维指南：[DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md)
> - 纯光伏物理仿真微服务专项说明：[PV_GENERATION_ESTIMATION.md](./PV_GENERATION_ESTIMATION.md)
> - 商业软件授权（License）部署与使用指南：[LICENSE_DEPLOYMENT_AND_USAGE.md](./LICENSE_DEPLOYMENT_AND_USAGE.md)

---

## 一、 系统定位、总体架构与多模块工程设计

### 1.1 技术栈全景

| 层级 | 核心技术与版本 | 关键用途 |
| :--- | :--- | :--- |
| **工程构建** | Maven 聚合工程 (`pom.xml`：`loadsim-core` 1.0.0 + `ruoyi-backend` 3.8.8) | 核心算法与授权校验内核与 Spring Boot 业务接入层解耦，支持全源码与离线二进制双形态交付 |
| **后端服务** | Spring Boot 3.5.16 (JDK 21 虚拟线程) + MyBatis-Plus 3.5.19 + Spring Security 6 + JJWT 0.13.0 | 无状态 JWT 认证、RBAC + 项目级数据权限、SHA-256 防篡改审计、Apache Commons Math3 时序仿真、Apache POI 5.5.1 SXSSF 流式导出、Apache PDFBox 3.0.8 计算书 PDF 离线生成 |
| **网关与异步** | Spring WebFlux (`WebClient`) + Spring Data Redis | 阻塞式调用 Python 光伏物理计算微服务、24 小时 Fail-Open 结果缓存 |
| **物理计算微服务** | Python 3.11 + FastAPI + Pydantic v2 + `pvlib-python` + Pandas/NumPy/SciPy (`pv-calc-service`) | 无状态 8760 小时太阳能物理仿真、PVGIS 相位修复、5 档安装热力学模型与 RSA-3072 License 验签 |
| **前端应用** | Vue 3.5 (Composition API) + Vite 6 + Pinia 2.3 + Vue Router 4.5 + Element Plus 2.14 + ECharts 5.5 + Three.js 0.187 + Dexie 4 (IndexedDB) + Supercluster | 响应式能源主题门户、1:1 CAD 矢量 SVG 排布、谷歌地球卫星测量窗、2D/3D 数字孪生组态、业主免登录外链与微信扫码离线路灯普查 H5 |
| **数据与存储** | MySQL 8.0+ / H2 (MySQL 兼容模式) + Redis 6/7（可选）+ 本地文件存储 (`LOADSIM_UPLOAD_DIR`) | 36 张业务/AI 与权限表持久化、收资与路灯现场照片持久化、异步照片 ZIP 导出、气象 CSV 只读底座 |

### 1.2 系统分层架构拓扑

```mermaid
flowchart TD
    UI["Vue 3 前端应用<br/>7大中心 / 26个路由 / Three.js 3D / 业主免登录外链"] -->|"HTTP/HTTPS :80 / :443"| GW["Nginx 反向代理网关<br/>静态托管 dist + /api 转发 (200M / 300s)"]
    GW -->|"REST /api/**"| SEC["Spring Security + AuditRequestCachingFilter + LicenseInterceptor"]
    SEC --> CTRL["Spring Boot 业务接入层 (19个Controller)<br/>项目前期/负荷/热泵/光伏/综合仿真/组态/运维/系统管理"]
    CTRL --> CORE["loadsim-core 核心算法与授权内核<br/>TimeSeriesKernel / RooftopKernel / PvEssKernel / RSA-3072 License"]
    CTRL -->|"JDBC :3306"| MYSQL[("MySQL 8.0+ (ry_loadsim)<br/>26张核心表")]
    CTRL -->|"本地磁盘持久化"| UPLOAD[("收资现场附件目录<br/>LOADSIM_UPLOAD_DIR")]
    CTRL <-->|"24h 缓存 / Fail-Open"| REDIS[("Redis 6/7<br/>pv:estimate:v1:*")]
    CTRL -->|"WebClient POST /api/v1/pv/simulate"| PY["pv-calc-service (FastAPI + pvlib)<br/>无状态光伏物理仿真 + license_guard"]
    PY -->|"只读挂载 + mtime LRU 缓存"| CSV[("标准 8760h UTC+8 气象 CSV<br/>PV_WEATHER_BASE_DIR")]
    CTRL -.->|"启动校验 & 状态查询"| LIC[("RSA-3072 license.lic +<br/>防回拨 license.state")]
    PY -.->|"启动 & 请求热加载校验"| LIC
```

### 1.3 双交付形态说明

| 交付形态 | 目录特征 | 编译与打包方式 | 适用场景 |
| :--- | :--- | :--- | :--- |
| **形态 A：全源码聚合工程** | 根目录含聚合 [pom.xml](../pom.xml) 与 `loadsim-core/` 模块源码 | 根目录执行 `mvn clean package -DskipTests -pl ruoyi-backend -am`；容器构建使用 [Dockerfile.backend.source](../deploy/Dockerfile.backend.source) | 内部研发、全源码交付及定制迭代 |
| **形态 B：业务源码 + 核心组件包** | 无 `loadsim-core/` 源码，混淆后的 `loadsim-core` 预先发布至 `ruoyi-backend/local-repo/` | `ruoyi-backend/` 目录执行 `mvn clean package -DskipTests`；容器构建使用 [Dockerfile.backend](../deploy/Dockerfile.backend) | 客户现场离线二开或商业授权保护交付 |

> 注：`loadsim-core/pom.xml` 内置 `obfuscate` Profile（基于 `proguard-maven-plugin 2.6.1` + `ProGuard 7.6.1` + JDK 21 `jmods`），可在发布形态 B 时对核心算法与 License 验证内部实现进行类重排与混淆，并保留 `com.ruoyi.core.api.**` 与核心 Domain 契约。

### 1.4 四项全局硬性标准

1. **全系统单位统一（无 `W` / `Wh` 混用）**：
   - 功率与光伏装机容量统一使用 **`kW`**（光伏装机标称容量写作 `kWp`，单块组件输入参数 `moduleRatedPowerW` 除外，引擎自动折算为 `kW`）；
   - 电量与储能容量统一使用 **`kWh`**；
   - 屋面几何尺寸采用 **`m`**，CAD 1:1 排布图纸标注采用 **`mm`**，面积采用 **`㎡`**；电价采用 **`元/kWh`**，电费与收益采用 **`元`** / **`万元`**。
2. **地理坐标、太阳方位角与时区基准**：
   - 后端与数据库统一采用 **WGS-84** 坐标系；前端高德（`GCJ-02`）与百度（`BD-09`）坐标通过 `coordTransform.js` 精确反解为 `WGS-84` 后入库与计算；
   - 光伏方位角统一采用罗盘角标准：**`0° = 正北`，`90° = 正东`，`180° = 正南`，`270° = 正西`**；
   - 气象时序统一为 **ISO-8601 `UTC+8`（北京时间）**，剔除闰日（`02-29`），固定 **8760 小时**（参考非闰年 `2026`）。
3. **多项目树形隔离、继承与联动失效 (`stale_flag`)**：
   - 所有业务数据严格绑定 `project_id`；前端通过 `GET /api/loadsim/project/shared-context` 同步项目全链路状态；
   - 支持 **工作日历三级继承**（全局 `0` → 多级分组祖先 → 独立子项目）与 **分组共享参数批量下发 (`GROUP_SHARED_CONFIG`)**；
   - 上游数据或参数变更（如重算 8760 负荷、修改日历、同步光伏基准曲线）时，自动将下游关联配置标记为 `stale_flag = 1` 并附带 `stale_reason`，提示用户重算。
4. **全局逻辑删除与防冲突令牌**：
   - 核心表采用 `del_flag`（`'0'` 正常，`'2'` 删除）与 `del_token`（`0` 有效，`>0` 为已删除主键 ID）联合唯一索引设计，避免逻辑删除后重建同编码项目/用户/日期时触发唯一键冲突。

---

## 二、 八大一级菜单（含三级嵌套目录）与前端路由全景映射

自 2026-12 Plan A 重构及 AI 智能中心（`9000`）接入后，系统采用 `SidebarMenuItem.vue` 递归菜单渲染，整合为 **8 个一级目录、2 个二级子目录、28 个鉴权业务页面与 2 个公开独立页面**。动态路由服务 [SysMenuService.java](../ruoyi-backend/src/main/java/com/ruoyi/system/service/SysMenuService.java) 会在下发角色菜单时自动回溯补齐父级目录（`M` 类型），保证三级嵌套菜单结构完整。

```mermaid
flowchart TD
    Root["综合能源负荷模拟与光储评估平台"]
    Root --> M1["1. 项目与前期管理 (1000)"]
    Root --> M2["2. 电力负荷分析 (2000)"]
    Root --> M3["3. 专项改造计算 (7000)"]
    Root --> M4["4. 综合仿真与汇总 (8000)"]
    Root --> M5["5. 组态画布中心 (3000)"]
    Root --> M8["8. AI 智能中心 (9000)"]
    Root --> M6["6. 运维管理 (6000)"]
    Root --> M7["7. 系统管理 (100)"]

    M1 --> M1_1["项目树形管理 (/loadsim/project-manage)"]
    M1 --> M1_2["项目收资情况表 (/project/survey)"]
    M1 --> M1_3["工作日历与节假日 (/loadsim/calendar-config)"]

    M2 --> M2_1["电力负荷数据管理 (/loadsim/raw-import)"]
    M2 --> M2_2["同一时刻负荷累加 (/loadsim/aggregation)"]
    M2 --> M2_3["数据质量检查 (/loadsim/data-quality)"]
    M2 --> M2_4["8760小时时序模拟 (/loadsim/simulation-8760)"]

    M3 --> M3_HP["热泵改造 (5000)"]
    M3 --> M3_PV["光伏改造 (4000)"]
    M3 --> M3_W["节水改造计算 (/retrofit/water)"]
    M3 --> M3_L["照明改造计算 (/retrofit/lighting)"]
    M3 --> M3_O["其他改造计算 (/retrofit/other)"]
    M3 --> M3_SL["路灯普查与智慧照明 (7100)"]

    M3_SL --> M3_SL1["路灯普查与地图台账 (/streetlight/survey-manage)"]
    M3_SL --> M3_SL2["路灯普查统计与功率看板 (/streetlight/dashboard)"]

    M3_HP --> M3_HP1["热泵选型与改造计算 (/retrofit/heatpump-calc)"]
    M3_HP --> M3_HP2["热泵负荷数据管理 (/heatpump/data-manage)"]
    M3_HP --> M3_HP3["热泵策略与电费测算 (/heatpump/strategy-calc)"]

    M3_PV --> M3_PV1["屋面光伏排布评估 (/loadsim/rooftop-pv)"]
    M3_PV --> M3_PV2["光伏发电量计算 (/pv/generation-estimate)"]
    M3_PV --> M3_PV3["光伏出力数据管理 (/pv/baseline-data)"]

    M4 --> M4_1["源网荷储联合测算 (/loadsim/pv-storage)"]
    M4 --> M4_2["项目综合汇总与总表 (/loadsim/tree-summary)"]

    M5 --> M5_1["组态画布编辑与展示 (/scada-canvas)"]
    M8 --> M8_1["网关与模型 (/ai/gateway)"]
    M8 --> M8_2["场景与提示词 (/ai/scenes)"]
    M8 --> M8_3["在线调测台 (/ai/playground)"]
    M8 --> M8_4["调用日志与统计 (/ai/logs)"]
    M6 --> M6_1["地图管理 (/ops/map-manage)"]
    M7 --> M7_1["用户/角色/菜单/登录日志/操作日志 (/system/*)"]
```

### 完整路由与源码映射表（25 个注册路由）

| 一级菜单 | 二级 / 三级菜单 | 前端路由 | 前端视图组件 | 后端核心控制器 |
| :--- | :--- | :--- | :--- | :--- |
| **公开独立页** | 系统登录 | `/login` | [LoginView.vue](../ruoyi-frontend/src/views/LoginView.vue) | [AuthController.java](../ruoyi-backend/src/main/java/com/ruoyi/system/controller/AuthController.java) |
| **公开独立页** | 业主免登录收资填报 | `/survey-share/:token` | [PublicSurveyFillView.vue](../ruoyi-frontend/src/views/loadsim/PublicSurveyFillView.vue) | [PublicSurveyShareController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/PublicSurveyShareController.java) |
| **公开独立页** | 微信扫码免登录路灯普查 | `/streetlight-share/:token` | [StreetlightFieldMobileView.vue](../ruoyi-frontend/src/views/loadsim/streetlight/StreetlightFieldMobileView.vue) | [PublicStreetlightShareController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/controller/PublicStreetlightShareController.java) |
| **移动独立页** | 内部账号手机端路灯普查 | `/m/streetlight-field` | [StreetlightFieldMobileView.vue](../ruoyi-frontend/src/views/loadsim/streetlight/StreetlightFieldMobileView.vue) | [StreetlightSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/controller/StreetlightSurveyController.java) |
| **1. 项目与前期管理** | 项目树形管理 | `/loadsim/project-manage` | [ProjectManageView.vue](../ruoyi-frontend/src/views/loadsim/ProjectManageView.vue) | [LoadProjectController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadProjectController.java) |
| **1. 项目与前期管理** | 项目收资情况表 | `/project/survey` | [ProjectSurveyView.vue](../ruoyi-frontend/src/views/loadsim/ProjectSurveyView.vue) | [ProjectSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/ProjectSurveyController.java) |
| **1. 项目与前期管理** | 工作日历与节假日 | `/loadsim/calendar-config` | [CalendarConfigView.vue](../ruoyi-frontend/src/views/loadsim/CalendarConfigView.vue) | [LoadCalendarController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadCalendarController.java) |
| **2. 电力负荷分析** | 电力负荷数据管理 | `/loadsim/raw-import` | [RawImportView.vue](../ruoyi-frontend/src/views/loadsim/RawImportView.vue) | [LoadRawDataController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadRawDataController.java) / [ManualDayDataController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/ManualDayDataController.java) |
| **2. 电力负荷分析** | 同一时刻负荷累加 | `/loadsim/aggregation` | [AggregationView.vue](../ruoyi-frontend/src/views/loadsim/AggregationView.vue) | [LoadAggregationController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadAggregationController.java) |
| **2. 电力负荷分析** | 数据质量检查 | `/loadsim/data-quality` | [DataQualityView.vue](../ruoyi-frontend/src/views/loadsim/DataQualityView.vue) | [LoadQualityController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadQualityController.java) |
| **2. 电力负荷分析** | 8760小时时序模拟 | `/loadsim/simulation-8760` | [Simulation8760View.vue](../ruoyi-frontend/src/views/loadsim/Simulation8760View.vue) | [LoadSimulationController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadSimulationController.java) |
| **3. 专项改造计算 → 热泵改造** | 热泵选型与改造计算 | `/retrofit/heatpump-calc` | [RetrofitWorkspaceView.vue](../ruoyi-frontend/src/views/loadsim/RetrofitWorkspaceView.vue) | [ProjectSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/ProjectSurveyController.java) |
| **3. 专项改造计算 → 热泵改造** | 热泵负荷数据管理 | `/heatpump/data-manage` | [HeatPumpDataManageView.vue](../ruoyi-frontend/src/views/loadsim/HeatPumpDataManageView.vue) | [CategorizedDatasetController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/CategorizedDatasetController.java) |
| **3. 专项改造计算 → 热泵改造** | 热泵策略与电费测算 | `/heatpump/strategy-calc` | [HeatPumpStrategyView.vue](../ruoyi-frontend/src/views/loadsim/HeatPumpStrategyView.vue) | [CategorizedDatasetController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/CategorizedDatasetController.java) |
| **3. 专项改造计算 → 光伏改造** | 屋面光伏排布评估 | `/loadsim/rooftop-pv` | [RooftopPvEvaluationView.vue](../ruoyi-frontend/src/views/loadsim/RooftopPvEvaluationView.vue) | [RooftopPvEvaluationController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/rooftoppv/controller/RooftopPvEvaluationController.java) |
| **3. 专项改造计算 → 光伏改造** | 光伏发电量计算 | `/pv/generation-estimate` | [PvGenerationEstimateView.vue](../ruoyi-frontend/src/views/loadsim/PvGenerationEstimateView.vue) | [PvEstimateController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/controller/PvEstimateController.java) |
| **3. 专项改造计算 → 光伏改造** | 光伏出力数据管理 | `/pv/baseline-data` | [PvBaselineDataManageView.vue](../ruoyi-frontend/src/views/loadsim/PvBaselineDataManageView.vue) | [CategorizedDatasetController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/CategorizedDatasetController.java) |
| **3. 专项改造计算** | 节水改造计算 | `/retrofit/water` | [RetrofitWorkspaceView.vue](../ruoyi-frontend/src/views/loadsim/RetrofitWorkspaceView.vue) | [ProjectSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/ProjectSurveyController.java) |
| **3. 专项改造计算** | 照明改造计算 | `/retrofit/lighting` | [RetrofitWorkspaceView.vue](../ruoyi-frontend/src/views/loadsim/RetrofitWorkspaceView.vue) | [ProjectSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/ProjectSurveyController.java) |
| **3. 专项改造计算** | 其他改造计算 | `/retrofit/other` | [RetrofitWorkspaceView.vue](../ruoyi-frontend/src/views/loadsim/RetrofitWorkspaceView.vue) | [ProjectSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/ProjectSurveyController.java) |
| **3. 专项改造计算 → 路灯普查与智慧照明** | 路灯普查与地图台账 | `/streetlight/survey-manage` | [StreetlightSurveyManageView.vue](../ruoyi-frontend/src/views/loadsim/streetlight/StreetlightSurveyManageView.vue) | [StreetlightSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/controller/StreetlightSurveyController.java) |
| **3. 专项改造计算 → 路灯普查与智慧照明** | 路灯普查统计与功率看板 | `/streetlight/dashboard` | [StreetlightDashboardView.vue](../ruoyi-frontend/src/views/loadsim/streetlight/StreetlightDashboardView.vue) | [StreetlightSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/controller/StreetlightSurveyController.java) |
| **4. 综合仿真与汇总** | 源网荷储联合测算 | `/loadsim/pv-storage` | [PvStorageCalculation.vue](../ruoyi-frontend/src/views/loadsim/PvStorageCalculation.vue) | [PvStorageSimulationController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvstorage/controller/PvStorageSimulationController.java) |
| **4. 综合仿真与汇总** | 项目综合汇总与总表 | `/loadsim/tree-summary` | [ProjectTreeSummaryView.vue](../ruoyi-frontend/src/views/loadsim/ProjectTreeSummaryView.vue) | [LoadProjectController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadProjectController.java) |
| **5. 组态画布中心** | 组态画布编辑与展示 | `/scada-canvas` | [ScadaCanvasView.vue](../ruoyi-frontend/src/views/loadsim/ScadaCanvasView.vue) | [ScadaCanvasController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/ScadaCanvasController.java) |
| **8. AI 智能中心** | 网关与模型 | `/ai/gateway` | [AiGatewayModelView.vue](../ruoyi-frontend/src/views/ai/AiGatewayModelView.vue) | [AiGatewayManageController.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/controller/AiGatewayManageController.java) |
| **8. AI 智能中心** | 场景与提示词 | `/ai/scenes` | [AiSceneManageView.vue](../ruoyi-frontend/src/views/ai/AiSceneManageView.vue) | [AiSceneManageController.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/controller/AiSceneManageController.java) |
| **8. AI 智能中心** | 在线调测台 | `/ai/playground` | [AiPlaygroundView.vue](../ruoyi-frontend/src/views/ai/AiPlaygroundView.vue) | [AiPlaygroundController.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/controller/AiPlaygroundController.java) |
| **8. AI 智能中心** | 调用日志与统计 | `/ai/logs` | [AiCallLogView.vue](../ruoyi-frontend/src/views/ai/AiCallLogView.vue) | [AiCallLogController.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/controller/AiCallLogController.java) |
| **6. 运维管理** | 地图管理 | `/ops/map-manage` | [MapManageView.vue](../ruoyi-frontend/src/views/ops/MapManageView.vue) | [SysMapConfigController.java](../ruoyi-backend/src/main/java/com/ruoyi/system/controller/SysMapConfigController.java) |
| **7. 系统管理** | 用户管理 / 角色管理 / 菜单管理 / 登录日志 / 操作日志 | `/system/user`, `/system/role`, `/system/menu`, `/system/loginlog`, `/system/operlog` | `views/system/*` | [SysUserController.java](../ruoyi-backend/src/main/java/com/ruoyi/system/controller/SysUserController.java) / [SysAuditLogController.java](../ruoyi-backend/src/main/java/com/ruoyi/system/controller/SysAuditLogController.java) |

---

## 三、 核心业务模块与算法运行逻辑详解

### 3.1 项目与前期管理 (`1000`)

1. **项目树形管理与标准地理位置 (`ProjectManageView.vue` / `LoadProjectService.java`)**：
   - 支持多级树形结构（`GROUP` 分组节点与 `PROJECT` 测算叶子节点），通过 `ancestors`（如 `0,100,101`）维护路径并防环路移动。
   - 场景画像 `sceneType` 支持 `GENERAL` / `OFFICE` / `SCHOOL` / `HOSPITAL_24H` / `NORTH_HEATING`。
   - **标准地理位置 (`ProjectLocationPicker.vue`)**：支持省/市/区县行政区划、详细地址与标准 `WGS-84` 经纬度维护（兼容地图拾取与自动坐标转换），并透传给光伏发电量计算与屋面卫星测绘窗口定位。
   - **分组共享参数下发 (`GROUP_SHARED_CONFIG`)**：支持在分组节点配置共享电价/基准参数并批量下发到下属子项目，自动触发受影响子项目方案刷新。
2. **项目收资情况表与免登录外链分享 (`ProjectSurveyView.vue` / `PublicSurveyFillView.vue` / `ProjectSurveyService.java`)**：
   - **三类行业模板**：`SCHOOL`（学校）、`HOSPITAL`（医院）、`GOV_AGENCY`（机关单位），覆盖 **10 大板块**（总体情况、电力供应、燃气情况、用水情况、供暖与建筑、生活热水、照明系统、空调系统、运维管理、附件与统计），支持保留既有数据的模板切换。
   - **完备率核算与导入导出**：实时计算 `completeness_pct` 与 `filled_item_count / total_item_count`；支持 1:1 标准 4 列 Excel/CSV 空白模板下载、回填导入与区域树级收资汇总 Excel 导出；支持一键将单位概况、供暖面积、寒暑假起止及地理位置同步回项目与工作日历。
   - **现场照片与资料附件**：单文件上限 `20 MB`，允许 `jpg/jpeg/png/webp/gif/bmp/pdf/doc/docx/xls/xlsx/csv/txt/dwg/dxf/zip` 共 16 种格式，落盘路径由 `LOADSIM_UPLOAD_DIR`（默认 `./data/uploads`）控制。
   - **业主免登录分享 (`load_project_survey_share`)**：基于高熵随机 `shareToken` 生成公开链接 `/survey-share/:token`，后台可控制启用/停用、有效期（`expireTime`）、是否允许业主上传附件（`allowUpload`）及一键重置令牌作废旧链；业主端支持自动防抖保存与拍照上传，且仅允许删除业主侧上传的附件。
3. **工作日历三级继承与节假日联网同步 (`CalendarConfigView.vue` / `CalendarService.java` / `StatutoryHolidayOnlineClient.java`)**：
   - 支持 `WORKDAY`（工作日）、`NON_WORKDAY`（休息/法定节假日）、`VACATION`（寒暑假/连续停产）三态；
   - 按 **`全局 (0) → 多级祖先分组 → 当前子项目`** 优先级逐级继承覆盖，作用于 8760 负荷模拟、热泵 12 时段测算、屋面 9~16 点消纳提取与光储 365 天外推；
   - 支持按起止时间段原子维护寒暑假（含跨年识别、文本粘贴识别、收资表一键带入及缩减时安全回退法定节假日/周末），超级管理员可触发多源中国法定节假日与调休补班联网同步（内置 2024–2027 年离线兜底，详见 [LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md](./LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md)）。

### 3.2 跨模块数据流转、分类持久化与下游失效联动

系统通过 `load_categorized_dataset`（分项时序曲线库）和 `load_project_module_config`（模块方案与结果库）两大枢纽表打通全流程数据流：

```mermaid
flowchart LR
    SUR["项目收资情况表<br/>(load_project_survey)"] -->|"基线同步"| RET["专项改造工作台<br/>热泵 / 节水 / 照明 / 其他"]
    SUR -->|"同步寒暑假/地理信息"| PROJ["项目属性与三级日历"]

    SIM8760["8760小时负荷模拟<br/>(load_simulated_8760)"] -->|"D列默认负荷"| PVESS["源网荷储联合测算<br/>(PV_STORAGE)"]
    EST["光伏发电量计算<br/>(PV_ESTIMATE)"] -->|"一键同步 8760h 出力"| DS_PV[("load_categorized_dataset<br/>PV_BASELINE")]
    HP_ST["热泵策略与电费测算<br/>(HEAT_PUMP_CONFIG)"] <-->|"双向同步策略与负荷"| PVESS

    UPLOAD_UI["光储测算手动上传<br/>D / F / E / AE 列"] -->|"自动分类归档"| DS_ALL[("load_categorized_dataset<br/>ELECTRIC_BASE / ELECTRIC_EXT /<br/>HEAT_PUMP_LOAD / PV_BASELINE")]
    DS_ALL -->|"整日24h周期平铺对齐"| PVESS
    DS_PV -->|"切换 AE 列为 EXISTING_SERVICE"| PVESS

    PVESS -->|"结果汇总"| SUM["项目综合汇总与总表<br/>(TreeSummary)"]
    PVESS -->|"实时绑定运行指标"| SCADA["2D / 3D 数字孪生组态<br/>(SCADA_CANVAS)"]
    ROOF["屋面光伏排布评估<br/>(ROOFTOP_PV)"] -->|"装机与推荐容量"| SUM
```

- **7 类模块持久化标识 (`load_project_module_config.module_key`)**：
  `ROOFTOP_PV`、`PV_ESTIMATE`、`PV_STORAGE`、`HEAT_PUMP_CONFIG`、`SCADA_CANVAS`、`GROUP_SHARED_CONFIG`、`SIM_CALIBRATION_CONFIG`。
- **上游变更失效标记 (`stale_flag`) 与自动联动**：当上游重算 8760 基础负荷、更新工作日历、更新热泵负荷/策略或同步光伏 8760 基准曲线时，系统自动更新下游任务/数据集引用并对受影响的 `load_project_module_config` 记录设置 `stale_flag = 1` 与 `stale_reason`，前端进入源网荷储测算或屋面光伏评估时自动重算刷新并展示上下游 4 节点流水线状态。

### 3.3 电力负荷分析 (`2000`)

1. **电力负荷数据管理 (`RawImportView.vue`)**：支持标准 5 列（`数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)`）多文件拖拽导入（自动归纳 15/30/60 分钟采样粒度）、CSV 文本粘贴与单日 24 点手工录入（支持按目标日电量一键等比缩放），以及集中管理从光储测算上传归档的 `ELECTRIC_BASE` / `ELECTRIC_EXT` 数据集（支持一键同步为表计批次）。
2. **同一时刻负荷累加 (`AggregationView.vue`)**：同项目下同 `meter_code` 同刻覆盖去重，不同 `meter_code` 按 `DECIMAL(16,6)` 高精度相加写入 `load_aggregated_data`。
3. **数据质量检查 (`DataQualityView.vue`)**：内置 R0~R7 七类异常检测规则（休息日倒挂、小时缺测、数量级突变、夜间高于白天、MAD 离群、负值/僵死值、疑似寒暑假），支持自动/人工剔除隔离。
4. **8760 小时时序模拟与电量联合校准 (`TimeSeriesKernelImpl.java` / `MonthlyEnergyCalibrator.java` / `ColdStartLoadProfileBuilder.java`)**：实测正常日与手工日 100% 原值填入；缺失日优先同月同日类型（不足时跨月回退 `ADJACENT_MONTH_FALLBACK`），提供 `STL_FOURIER_AR`、`IDW_WEIGHTED`、`NEAREST_COPY` 三种算法；支持**分月账单 + 典型日单日总电量 + 年度兜底三元联合校准**（含跨年典型日映射、日类型比例自学习与夜间保留基荷）、**零 24h 曲线场景模板冷启动 (`TEMPLATE_CALIBRATION`)** 及 **多表号分表独立校准后逐时合表 (`MULTI_METER_CALIBRATION`)**，生成后自动同步刷新下游屋面评估与源网荷储联合测算（详情参见 [LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md](./LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md)）。

### 3.4 专项改造计算 (`7000`)

1. **专项改造工作台 (`RetrofitWorkspaceView.vue`)**：覆盖热泵选型（`/retrofit/heatpump-calc`）、节水改造（`/retrofit/water`）、照明改造（`/retrofit/lighting`）、其他改造（`/retrofit/other`），自动拉取并呈现项目收资表的专业基线指标（供暖面积/超高折算/主管长、用水单价/老旧水龙头、老旧灯具功率与开灯时长、空调冷热源与群控信息等），并可一键跳转热泵策略测算或源网荷储联合测算。
2. **热泵管理与 12 时段策略 (`HeatPumpDataManageView.vue` / `HeatPumpStrategyView.vue`)**：管理 `HEAT_PUMP_LOAD` 数据集；支持水泵固定功耗 $P_{\text{pump}}$、单台主机功率 $P_{\text{unit}}$ 及全年 12 个季节区间的工作日/非工作日开机台数策略，结合项目日历与 TOU 分时/固定电价测算 365 天耗电量与电费支出。
3. **屋面光伏排布评估 (`RooftopPvEvaluationView.vue` / `RooftopKernelImpl.java`)**：
   - **标准矩形 6 步推导**：女儿墙安全距校核（$\ge 0.8\text{ m}$）→ 投影长度折算（$L_{\text{proj}} = L_{\text{mod}} \cos\theta$）→ 东西向列数与南北向排数 → 障碍物避让（手填 + CAD 点选坐标扣减）→ 物理装机上限 → 机关/学校 9~16 点消纳负荷截断。
   - **异形多边形屋面排布 (`roofPolygon`)**：支持传入局部平面多边形顶点集合，自动执行内缩安全边界与多边形网格裁剪排布，精确计算异形屋面面积、周长与可装组件阵列。
   - **多栋楼分批合并**：支持 `UNIFIED_LOAD`（统一总荷按物理容量占比 + 最大余数贪心法回分）与 `INDEPENDENT_LOAD`（分楼独立消纳后相加），生成 1:1 CAD 矢量 SVG 排布图纸。
   - **谷歌地球屋顶放大测量窗 (`RooftopEarthMeasureWindow.vue`)**：内置可拖拽/缩放/最小化/全屏悬浮测量窗口，支持多源高清卫星图切换、地名/坐标/谷歌地球链接解析及屋面长宽/多边形描点测绘直接回填评估。
4. **光伏发电量物理计算 (`PvGenerationEstimateView.vue` / `pv-calc-service`)**：
   - **P0 物理精度版**：PVGIS 上游 `HH:00` 截断与反算 DNI 相位自适应修复（`_repair_pvgis_hourly_start_phase`）、`perez_driesse` 连续斜面转置、AR 减反膜玻璃（`n=1.3`）全分量 IAM、5 档安装方式热力学模型（含工商业架空屋顶 `semi_integrated_rooftop` PVsyst 半集成模型）、交直流瀑布流扣损与逆变器启动阈值（默认 `1.0%`）；
   - **项目绑定与联动**：支持绑定到当前项目（`PV_ESTIMATE`），并将 8760h 出力曲线一键同步至项目 `PV_BASELINE` 基准库及 `PV_STORAGE`（详情参见 [PV_GENERATION_ESTIMATION.md](./PV_GENERATION_ESTIMATION.md)）。

### 3.5 综合仿真与汇总 (`8000`)

1. **源网荷储联合测算 (`PvStorageCalculation.vue` / `PvEssKernelImpl.java`)**：
   - D（基础负荷）+ E（热泵负荷）+ F（扩展负荷）= G（总负荷）；AE（光伏基准出力）按装机比缩放为 I（光伏实际出力）；
   - 执行 25 列（A~AD）8760 小时逐时仿真与储能削峰/TOU 套利状态机，支持 `MARGINAL`（零重复计费推荐）、`EXCEL_TRANSFER`、`EXCEL_8760_GROSS` 三种分账口径与 365 天日历外推。
2. **项目综合汇总与总表 (`ProjectTreeSummaryView.vue` / `ProjectTreeSummaryService.java`)**：
   - 支持整树或勾选子项目自底向上递归汇总（`SAVED_ONLY` / `AUTO_SIMULATE` 补算模式），总量指标相加、比率指标按总直供/总发电重算，导出多 Sheet 汇总 Excel。

### 3.6 组态画布中心 (`3000`) & 运维管理 (`6000`)

- **组态画布中心 (`ScadaCanvasView.vue` / `Scada3DScene.vue`)**：支持 2D SVG 与 Three.js 3D 数字孪生实时联动、多套背景预设与图片在线裁剪、母线参数编辑与名称/数值标签拖拽定位、2D/3D 独立字号配置、SVG 矢量与独立 3D 交互 HTML/SVG 导出。
- **运维地图管理 (`MapManageView.vue` / `SysMapConfigController.java`)**：通过数据库 `sys_map_config` 统一配置、启停和清空高德 Web JS API Key 与安全密钥，无需重编前端代码；操作日志显式屏蔽敏感密钥落库（`excludeParamNames = {"amapKey", "amapSecurityCode"}`）。

### 3.7 AI 智能中心 (`9000`)

- 采用**零侵入独立模块**设计（`com.ruoyi.ai.*` 对 `com.ruoyi.loadsim` 零反向依赖），通过 `AiDataInitializer` 在启动就绪阶段幂等创建 4 张 `ai_*` 表、注册 `9000` 菜单树与 4 个 P0 业务场景种子。
- 统一对接 Magpie / OpenAI 兼容网关，支持 5 个全局默认模型槽位、6 项主动能力探针、四层参数合并与深度思考双通道解析、双通道并发信号量隔离、SSE 断连即取消上游连接、两段式 Prompt 锁定与 10 版回滚、五重安全防护（AES-256-GCM / SSRF / 出站文本脱敏 / 防提示词注入 / 滑动窗口限流），以及面向未来智能助手的 `AiTool`/`AiContextProvider` SPI 扩展口与前端 `AiAssistButton`/`AiChatStreamPanel`/`AiDiffPreviewTable` 可复用积木（完整设计与实现见 [AI_CENTER_DESIGN_AND_GUIDE.md](./AI_CENTER_DESIGN_AND_GUIDE.md)）。
- **Phase 2 已落地共享能力与首个场景**：新增零业务依赖的 `com.ruoyi.ai.media` 多模态文档预处理管道（PDFBox 3.0.8 / POI 5.5.1 / 图片压缩），并接通 **`SURVEY_EXTRACT`（项目收资内部页 AI 抽取预填 + 单位防护换算 + 12 条零 Token 工程规则矛盾体检 + 业主补数清单）**（详见 [AI_SURVEY_EXTRACT_GUIDE.md](./AI_SURVEY_EXTRACT_GUIDE.md)；后续 MCP Hub 与多轮 Agent 循环规划见 [AI_MCP_AND_AGENT_DESIGN.md](./AI_MCP_AND_AGENT_DESIGN.md)）。

---

## 四、 安全治理、权限模型与商业授权架构

### 4.1 认证、RBAC 与单子项目级数据权限

1. **无状态 JWT + 密码版本号即时失效 (`pwd_ver`)**：登录签发含 `pwd_ver` 的 JWT Token；管理员重置密码或用户主动改密后 `pwd_ver` 自增，所有旧 Token 立即失效。
2. **RBAC 功能权限**：`@PreAuthorize("@ss.hasPermi(...)")` 控制到按钮级；管理员可管理用户、角色、菜单树及对角色分配权限。
3. **项目级数据权限 (`data_scope`)**：
   - `sys_role.data_scope` 与 `sys_user.data_scope` 支持 `0` 继承角色、`1` 全部项目、`2` 指定项目/子项目（通过 `sys_role_project` / `sys_user_project` 绑定到具体子项目或分组）、`3` 仅本人创建；
   - `ProjectAccessService` 在各业务接口入口统一执行读写权限与叶子节点可执行校验，防止越权跨项目查询或修改。

### 4.2 安全策略与防篡改审计日志

1. **持久化安全与防爆破策略 (`sys_security_policy`)**：支持配置登录失败锁定开关、连续失败阈值、定时/永久锁定模式、来源 IP 爆破拦截、密码最小长度与复杂度（大小写/数字/特殊字符）、重置密码强制首次改密以及账号有效期截止时间；管理员可在「用户管理」中手动锁定、解锁或强制下线指定账号。
2. **操作日志 SHA-256 防篡改摘要 (`sys_oper_log`)**：
   - 每次写入操作日志时对关键审计要素计算 `SHA-256` 存入 `record_hash`，同时记录操作时关联的 `project_id` 与 `project_name` 快照；
   - 查询接口实时校验 `record_hash` 并返回 `hashVerified` 字段，可识别数据库直接篡改行为；`AuditRequestCachingFilter` 与 `@Log` 切面自动过滤敏感字段；访问被拒（403）亦自动写入审计记录。
3. **登录审计日志 (`sys_logininfor`)**：记录登录成功/失败、退出事件、IP、浏览器/OS 与锁定原因。

### 4.3 商业授权体系（RSA-3072 License）

- **全链路验签**：Java 后端由 `loadsim-core` 在启动阶段及 `LicenseInterceptor` 路由请求阶段校验 `/etc/loadsim/license.lic`（可通过 `LOADSIM_LICENSE_PATH` 覆盖）；Python `pv-calc-service` 通过 `license_guard.py` 在启动及 `/api/v1/pv/simulate` 请求时进行无第三方依赖 RSA-3072 验签并支持按 `mtime` 热重载。
- **硬件绑定与防时间回拨**：支持 `HOST`（匹配主板 UUID `fp1` 或 `/etc/machine-id` `fp2` 任一通过）与 `NONE`（弹性云）模式，通过 `license.state` 防止系统时钟回调超过 24 小时。
- **四个受控商业模块 (`feature`)**：
  - `loadsim`（`/api/loadsim/simulate/**`）
  - `pvstorage`（`/api/pv-storage/**`、`/api/loadsim/dataset/heatpump-strategy/**`、`/api/loadsim/project/tree-summary/**`）
  - `rooftop`（`/api/pv/rooftop-capacity/**`）
  - `pvestimate`（`/api/pv/estimate/**`、`/api/pv/weather-grids/**` 及 Python `/api/v1/pv/simulate`）
- **到期预警与防死循环**：授权无效时进程以退出码 `78` 退出；登录后通过 `/api/license/status` 获取状态，提前 30 天展示黄色预警横幅，宽限期内展示红色告警横幅（详见 [LICENSE_DEPLOYMENT_AND_USAGE.md](./LICENSE_DEPLOYMENT_AND_USAGE.md)）。

### 4.4 业主免登录收资外链安全边界

- 仅 `/api/auth/login`、`/api/auth/logout`、`/api/public/survey-share/**` 与 `/api/public/streetlight-share/**` 放行匿名访问，其余全部 `/api/**` 均受 JWT 强制鉴权保护（`SecurityConfig.java`）。
- 公开分享接口均通过高熵 `shareToken` + 滑动窗口限流保护，其中路灯扫码端额外执行 `create_device_id` 本机归属校验与已审核（`APPROVED`）写锁定，防止外包人员误改他人或已归档数据。

---

## 五、 前端工程特性与健壮性设计

1. **企业品牌全局开关 ([brand.js](../ruoyi-frontend/src/config/brand.js))**：通过常量 `SHOW_ENTERPRISE_BRAND`（默认 `false`）一键控制页头/登录页企业 Logo 与品牌文字的显示或隐藏，便于通用化与白标交付。
2. **`localStorage` 5MB 配额自愈 ([storageUtils.js](../ruoyi-frontend/src/utils/storageUtils.js))**：统一封装前端持久化读写；保护认证令牌、用户信息、菜单与当前项目等关键键永不被误删，当组态底图或 8760 快照占满浏览器存储配额时，按「历史遗留键优先、大体积缓存优先」自动淘汰可重建缓存并重试写入。
3. **全新能源主题与多端响应式适配**：提供侧边栏折叠/移动端抽屉、悬浮窗移动端自动全屏以及 SCADA 画布 2D/3D 独立字号自适应（含 `viewportBreakpoints.test.mjs` 与 `scadaFontConfig.test.mjs` 单元测试保障）。

---

## 六、 数据库完整表结构清单（36 张核心表）

数据库 `ry_loadsim` 全量建表脚本见 [ry_loadsim_schema.sql](../sql/ry_loadsim_schema.sql)（25 张基础表）、[migrate_202611_menu_and_datasets.sql](../sql/migrate_202611_menu_and_datasets.sql)（`load_categorized_dataset` 表）、[migrate_202612_streetlight_survey.sql](../sql/migrate_202612_streetlight_survey.sql)（6 张路灯普查与资产表）与 [migrate_202612_ai_center.sql](../sql/migrate_202612_ai_center.sql)（4 张 AI 智能中心表，亦可由 `AiDataInitializer` 幂等自建），共计 **36 张核心表**：

| 业务域 | 表名 | 作用说明 | 关键字段 |
| :--- | :--- | :--- | :--- |
| **项目与前期收资 (5)** | `load_project` | 多级项目树形主表（含标准地理坐标） | `project_id`, `parent_id`, `ancestors`, `node_type`, `scene_type`, `province_name`, `city_name`, `district_name`, `longitude`, `latitude`, `del_flag`, `del_token` |
| | `sys_load_calendar` | 工作日历与寒暑假配置表（三级继承） | `id`, `project_id` (`0`=全局, `>0`=分组/项目覆盖), `cal_date`, `cal_year`, `day_type`, `holiday_name`, `del_flag`, `del_token` |
| | `load_project_survey` | 项目前期能源费用托管调研收资表 | `survey_id`, `project_id`, `template_type` (`SCHOOL`/`HOSPITAL`/`GOV_AGENCY`), `survey_status`, `completeness_pct`, `survey_json` (`LONGTEXT`) |
| | `load_project_survey_file` | 收资现场照片与文档附件表 | `file_id`, `project_id`, `survey_id`, `section_code`, `original_name`, `storage_path`, `file_size`, `is_image`, `upload_by` |
| | `load_project_survey_share` | 收资表业主免登录分享链接表 | `share_id`, `project_id`, `share_token`, `enabled`, `expire_time`, `allow_upload`, `last_save_time`, `save_count` |
| **电力负荷与模拟 (7)** | `load_import_batch` | 24h 原始表计导入批次表 | `batch_id`, `project_id`, `batch_no`, `meter_code`, `granularity_min`, `record_count`, `date_range` |
| | `load_raw_data` | 原始表计逐时采样明细表 | `id`, `project_id`, `batch_id`, `meter_code`, `data_date`, `hour_index`, `active_power` (`kW`), `reactive_power` (`kW`) |
| | `manual_day_data` | 手工录入单日 24 点负荷表 | `id`, `project_id`, `data_date`, `hourly_values`, `del_flag`, `del_token` |
| | `load_aggregated_data` | 同一时刻多表累加总负荷表 | `id`, `project_id`, `data_date`, `hour_index`, `total_active_power`, `total_reactive_power`, `quality_status`, `del_token` |
| | `load_quality_issue` | 负荷数据质量异常检出与处置表 | `issue_id`, `project_id`, `data_date`, `rule_code`, `severity`, `status`, `handle_action` |
| | `load_sim_task` | 8760 小时模拟任务主表 | `task_id`, `project_id`, `sim_year`, `algorithm_code`, `total_active_energy` (`kWh`), `peak_active_power` (`kW`) |
| | `load_simulated_8760` | 8760 小时全年模拟逐时结果表 | `id`, `project_id`, `sim_task_id`, `hour_of_year`, `data_date`, `hour_index`, `active_power`, `data_source_type` |
| **分类曲线与方案 (2)** | `load_categorized_dataset` | 分类时序负荷与出力数据集表 | `dataset_id`, `project_id`, `category` (`ELECTRIC_BASE`/`ELECTRIC_EXT`/`HEAT_PUMP_LOAD`/`PV_BASELINE`), `reference_cap_kw`, `is_default`, `series_json` |
| | `load_project_module_config` | 跨模块方案、测算结果与失效标记表 | `id`, `project_id`, `module_key`, `config_json`, `result_json`, `stale_flag`, `stale_reason`, `del_token` |
| **气象与运维配置 (2)** | `weather_grid_index` | 中国区本地 TMY 气象网格索引表 | `id`, `region_code`, `province`, `city`, `lat`, `lon`, `altitude`, `data_source` (`NSRDB`/`PVGIS`), `file_path`, `checksum_sha256`, `status` |
| | `sys_map_config` | 运维管理 - 高德地图配置表 | `id`, `provider` (`AMAP`), `enabled`, `amap_key`, `amap_security_code`, `del_token` |
| **权限与安全审计 (10)** | `sys_user` | 系统用户档案与安全状态表 | `user_id`, `username`, `password`, `data_scope`, `pwd_ver`, `login_fail_count`, `locked_flag`, `lock_until`, `must_change_pwd`, `account_expire_time` |
| | `sys_role` | 系统角色与数据范围表 | `role_id`, `role_key`, `role_name`, `data_scope`, `permissions`, `del_token` |
| | `sys_menu` | 多级菜单与按钮权限标识表 | `menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type` (`M`/`C`/`F`), `perms` |
| | `sys_user_role` | 用户与角色关联表 | `user_id`, `role_id` |
| | `sys_role_menu` | 角色与菜单权限关联表 | `role_id`, `menu_id` |
| | `sys_role_project` | 角色与项目数据权限关联表 | `role_id`, `project_id` |
| | `sys_user_project` | 用户与单子项目数据权限关联表 | `user_id`, `project_id` |
| | `sys_security_policy` | 全局登录安全与密码复杂度策略表 | `id`, `policy_key`, `login_lock_enabled`, `max_login_attempts`, `lock_mode`, `ip_lock_enabled`, `pwd_min_length`, `pwd_require_*` |
| | `sys_logininfor` | 系统登录/退出审计日志表 | `info_id`, `user_name`, `ipaddr`, `login_type`, `status`, `msg`, `login_time` |
| | `sys_oper_log` | 防篡改系统操作审计日志表 | `oper_id`, `title`, `business_type`, `oper_name`, `project_id`, `project_name`, `oper_url`, `status`, `cost_time`, `record_hash` |
| **路灯普查与智慧照明 (6)** | `sl_cabinet` | 路灯配电控制柜普查与资产表 | `cabinet_id`, `project_id`, `client_uuid`, `lifecycle_stage`, `temp_code`, `meter_account_no`, `main_breaker_amp`, `has_mixed_load`, `longitude`, `latitude`, `iot_device_uid`, `del_token` |
| | `sl_road` | 路灯路段模板与光学/施工基线表 | `road_id`, `project_id`, `client_uuid`, `road_code`, `road_name`, `default_cabinet_uuid`, `est_pole_count`, `typical_fixture_style`, `arm_diameter_mm`, `lift_truck_access`, `del_token` |
| | `sl_pole` | 路灯灯杆与灯具点位及资产表 | `pole_id`, `project_id`, `client_uuid`, `lifecycle_stage`, `road_uuid`, `cabinet_uuid`, `point_role`, `rep_pole_count`, `lamp_type`, `main_power_w`, `sub_power_w`, `lamp_status`, `longitude`, `latitude`, `iot_device_uid`, `del_token` |
| | `sl_survey_file` | 路灯现场分类照片元数据表 | `file_id`, `project_id`, `file_uuid`, `target_type`, `target_uuid`, `photo_tag`, `storage_path`, `create_device_id`, `del_token` |
| | `sl_survey_share` | 路灯微信扫码免登录多片区二维码表 | `share_id`, `project_id`, `share_name`, `share_token`, `enabled`, `expire_time`, `allow_upload`, `default_district`, `sync_count`, `del_token` |
| | `sl_export_task` | 路灯大体积照片包异步打包任务表 | `task_id`, `project_id`, `export_type`, `task_status`, `progress_pct`, `file_path`, `file_size`, `finish_time` |
| **AI 智能中心 (4)** | `ai_gateway_config` | AI 主网关连接、默认模型槽位与全局策略表 | `id`, `config_key`, `enabled`, `base_url`, `api_key_enc`, `timeout_seconds`, `max_concurrency`, `batch_max_concurrency`, `default_*_model`, `rate_limit_per_min`, `desensitize_enabled`, `log_retention_days`, `del_token` |
| | `ai_model` | AI 模型目录、能力标签与探针结果表 | `id`, `model_id`, `provider_hint`, `source`, `sync_status`, `enabled`, `model_type`, `capabilities_json`, `capability_locked`, `thinking_adapter`, `last_test_status`, `last_probe_json`, `del_token` |
| | `ai_scene` | AI 业务场景、两段式 Prompt 与历史版本表 | `id`, `scene_code`, `scene_group`, `scene_mode`, `implemented`, `enabled`, `model_id`, `fallback_model_id`, `prompt_instruction`, `output_schema_prompt`, `prompt_version`, `prompt_history_json`, `del_token` |
| | `ai_call_log` | AI 调用审计、Token 用量与反馈日志表（硬删除清理） | `log_id`, `request_id`, `trace_id`, `call_type`, `scene_code`, `model_id`, `fallback_used`, `status`, `ttft_ms`, `latency_ms`, `prompt_tokens`, `completion_tokens`, `reasoning_tokens`, `total_tokens`, `feedback_score`, `create_time` |

---

## 七、 后端 REST API 模块总览（28 个 Controller）

| 控制器 | 基础路径 | 核心接口能力 | License 模块约束 |
| :--- | :--- | :--- | :--- |
| `AuthController` | `/api/auth` | 登录、登出、获取用户信息/路由菜单、个人修改密码 | 放行（公开登录） |
| `LicenseController` | `/api/license` | 查询授权详情、到期预警与已授权模块列表（`GET /status`） | 放行（需 JWT） |
| `LoadProjectController` | `/api/loadsim/project` | 项目树查询/CRUD/移动、共享上下文、分组共享下发、树级综合汇总与导出 | `tree-summary/**` → `pvstorage` |
| `ProjectSurveyController` | `/api/loadsim/survey` | 三类模板、收资保存/切换、区域汇总、Excel/CSV 导出导入、附件上传下载、外链分享管理 | JWT + 权限 |
| `ProjectSurveyAiController` | `/api/loadsim/survey/ai` | 内部收资页 AI 多模态资料抽取预填、人工勾选采纳保存、0-Token 规则与 AI 双层逻辑矛盾体检（不开放公开外链） | JWT + 权限 |
| `PublicSurveyShareController` | `/api/public/survey-share` | 业主免登录通过 `shareToken` 获取/自动保存收资表、上传/下载/删除本人附件 | 放行（高熵 Token 保护） |
| `StreetlightSurveyController` | `/api/loadsim/streetlight` | 路灯配电箱/路段/灯杆台账与分组看板、批量纠偏、审核转正、多二维码管理、5-Sheet Excel/GeoJSON/KML/异步照片 ZIP 导出 | JWT + 权限 |
| `PublicStreetlightShareController` | `/api/public/streetlight-share` | 微信扫码免登录路灯普查引导、离线拓扑幂等同步、照片上传预览、天地图降级瓦片代理与本机未审核防误删 | 放行（高熵 Token + 限流） |
| `LoadCalendarController` | `/api/loadsim/calendar` | 年度/月度日历查询、全年总览统计、寒暑假区间原子保存、区间安全清除、超管联网同步法定节假日与三级继承还原 | JWT + 权限 |
| `LoadRawDataController` | `/api/loadsim/raw` | 原始 CSV/Excel/文本导入、批次列表、曲线查看、批次删除 | JWT + 权限 |
| `ManualDayDataController` | `/api/loadsim/manual-day` | 手工单日 24 点负荷录入、查询与删除 | JWT + 权限 |
| `LoadAggregationController` | `/api/loadsim/agg` | 同一时刻多表累加计算与对比曲线查询 | JWT + 权限 |
| `LoadQualityController` | `/api/loadsim/quality` | R0~R7 质量扫描、异常清单查询与保留/剔除/典型日修复 | JWT + 权限 |
| `LoadSimulationController` | `/api/loadsim/simulate` | 执行 8760 模拟（含零曲线冷启动/多表分表合算）、分月+典型日电量校准配置、任务列表、曲线查询、精度验证与 CSV/Excel 导出 | **`loadsim`** |
| `CategorizedDatasetController` | `/api/loadsim/dataset` | `ELECTRIC_BASE`/`ELECTRIC_EXT`/`HEAT_PUMP_LOAD`/`PV_BASELINE` CRUD 及热泵 12 时段电费测算 | `heatpump-strategy/**` → **`pvstorage`** |
| `RooftopPvEvaluationController` | `/api/pv/rooftop-capacity` | 屋面单栋/多栋/异形多边形评估、CAD SVG 数据与项目方案保存 | **`rooftop`** |
| `PvEstimateController` | `/api/pv` | 光伏 8760 物理仿真、方案保存、同步至 `PV_BASELINE` 及最近气象网格匹配 | **`pvestimate`** |
| `PvStorageSimulationController` | `/api/pv-storage` | 源网荷储 8760 仿真、方案保存、分类序列导入与 Excel 导出 | **`pvstorage`** |
| `ScadaCanvasController` | `/api/loadsim/scada` | 2D/3D 组态画布配置与项目方案读写（含防越权删除校验） | JWT + 权限 |
| `SysMapConfigController` | `/api/ops/map` | 前台地图运行态查询（登录即可）与后台高德 Key 配置/停用/清空 | JWT + 权限 |
| `SysUserController` | `/api/system` | 用户全生命周期管理、锁定/解锁/强退、角色与项目范围授权、菜单管理与安全策略配置 | JWT + 权限 |
| `SysAuditLogController` | `/api/system` | 登录日志查询/导出/解锁、操作日志查询/SHA-256 验真/导出/清理 | JWT + 权限 |
| `AiGatewayManageController` | `/api/ai/manage` | AI 网关配置读写/清空/连通测试、脱敏预览、模型同步/CRUD/批量启停与 6 项能力探针 | JWT + 权限 |
| `AiSceneManageController` | `/api/ai/manage/scenes` | AI 业务场景列表/详情/更新、默认 Prompt 恢复与 10 版历史快照回滚 | JWT + 权限 |
| `AiPlaygroundController` | `/api/ai/playground` | AI 同步对话、SSE 流式对话调测（`X-Accel-Buffering: no`）与已注册 SPI 工具列表 | JWT + 权限 |
| `AiRuntimeController` | `/api/ai` | 零密钥运行时能力状态查询（`GET /runtime-config`）与调用质量反馈提交（`POST /feedback`） | JWT（已登录） |
| `AiCallLogController` | `/api/ai/logs` | AI 调用日志分页查询、KPI/趋势聚合统计与过期日志手动清理 | JWT + 权限 |

---

## 八、 构建编译与自动化测试矩阵

### 8.1 编译打包命令

```bash
# 形态 A（含 pom.xml 与 loadsim-core）：根目录聚合编译后端（并同步产出 ruoyi-loadsim-backend.jar）
mvn clean package -DskipTests -pl ruoyi-backend -am

# 形态 B（仅有 ruoyi-backend 与 local-repo）：离线编译后端
mvn -f ruoyi-backend/pom.xml clean package -DskipTests

# 前端生产打包
npm --prefix ruoyi-frontend install --registry=https://registry.npmmirror.com
npm --prefix ruoyi-frontend run build
```

### 8.2 全栈自动化测试套件

> **测试提示**：当前版本引入了商业授权检查，在运行后端测试套件前须指定有效的测试授权文件路径（`LOADSIM_LICENSE_PATH`）与临时状态文件路径（`LOADSIM_LICENSE_STATE_PATH`）。

1. **后端 Spring Boot 单元与 H2 集成测试（21 个测试类 / 90 个测试用例）**：
   ```bash
   LOADSIM_LICENSE_PATH=/path/to/license.lic LOADSIM_LICENSE_STATE_PATH=/tmp/loadsim-test.state \
     mvn -f ruoyi-backend/pom.xml test
   ```
   含新增 `StreetlightSurveyIntegrationTest` 及 `P0P1AuditHardeningIntegrationTest` 等全量回归套件。

2. **前端工具与配置单元测试（12 个测试文件 / 85 个测试用例，Node 原生测试运行器）**：
   ```bash
   node --test ruoyi-frontend/src/utils/__tests__/*.test.mjs ruoyi-frontend/src/views/loadsim/scada/__tests__/*.test.mjs ruoyi-frontend/src/gis/__tests__/*.test.mjs
   ```
   含新增 `streetlightUtils.test.mjs`、`gisCore.test.mjs`、`amap3d.test.mjs`、`buildingModel.test.mjs` 等全量测试。

3. **Python 气象脚本与物理计算微服务测试**：
   ```bash
   # 气象下载与 UTC+8 标准化测试（8 项）
   python -m unittest discover -s pv-calc-service/scripts -p "test_*.py" -v

   # FastAPI + pvlib 微服务端到端测试
   pv-calc-service/.venv/bin/pytest -o cache_dir=pv-calc-service/.pytest_cache pv-calc-service/tests -v
   ```
