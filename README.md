# 基于若依 (RuoYi-Vue3) 的综合能源负荷模拟与光储荷评估系统

本项目基于 **RuoYi-Vue (Spring Boot 3.5.16 / JDK 21 + `loadsim-core` 1.0.0 + MyBatis-Plus 3.5.19 + Vue 3.5 + Vite 6 + Pinia 2.3 + Element Plus 2.14 + ECharts 5 + Three.js + MySQL 8.0+)** 与 **Python FastAPI + `pvlib-python`** 微服务架构构建，提供**多级项目树与能源费用托管调研收资、电力负荷同刻累加与 8760 小时高级时序模拟、热泵/节水/照明专项改造计算、异形屋面光伏排布与卫星测绘、物理级光伏发电量计算、源网荷储 8760 联合测算、2D/3D 数字孪生组态、项目级权限/防篡改审计以及 RSA-3072 商业授权**全链路能力。

---

## 文档中心导航

| 文档 | 内容定位 | 适用读者 |
| :--- | :--- | :--- |
| [docs/SYSTEM_ARCHITECTURE_AND_LOGIC.md](docs/SYSTEM_ARCHITECTURE_AND_LOGIC.md) | 系统总体架构、双形态交付、8 大中心菜单映射、核心算法口径、36 张表与 27 个控制器清单 | 架构师、前后端开发、业务核对 |
| [docs/AI_CENTER_DESIGN_AND_GUIDE.md](docs/AI_CENTER_DESIGN_AND_GUIDE.md) | **AI 智能中心（AI Center）设计与实现手册**：零侵入独立架构、Magpie 统一网关、6 项能力探针、两段式 Prompt、五重安全防线、SSE 协议、SPI 扩展与使用/部署指南 | 架构师、前后端开发、管理员、运维人员 |
| [docs/AI_SURVEY_EXTRACT_GUIDE.md](docs/AI_SURVEY_EXTRACT_GUIDE.md) | **收资资料 AI 智能抽取预填与逻辑矛盾校验手册（Phase 2 已落地）**：`com.ruoyi.ai.media` 通用多模态文档预处理、单位自动换算、四态 Diff、12 条零 Token 工程规则体检与业主补数清单 | 能源咨询工程师、前后端开发、管理员 |
| [docs/AI_MCP_AND_AGENT_DESIGN.md](docs/AI_MCP_AND_AGENT_DESIGN.md) | **【规划设计】平台 AI 四阶段演进路线与 Magpie MCP / Agent 接入架构**：不接入红线、MCP Hub 无法联网根因、`ai_mcp_server` 与 ReAct 循环规划方案 | 架构师、AI 平台开发、运维人员 |
| [docs/DEPENDENCY_UPGRADE_GUIDE.md](docs/DEPENDENCY_UPGRADE_GUIDE.md) | **全栈依赖与运行时升级说明书**：JDK 21 / Spring Boot 3.5.16 / MyBatis-Plus 3.5.19 / JJWT 0.13 / PDFBox 3.0.8 / Vue 3.5 / Vite 6 版本对照、破坏性变更迁移、容器升级与故障排查 | 架构师、前后端开发、运维工程师 |
| [docs/LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md](docs/LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md) | **8760 负荷电量联合校准与工作日历联网增强**：分月+典型日+年度联合校准、零 24h 曲线冷启动、多表分表合算、寒暑假区间维护与法定节假日同步 | 算法/前后端开发、测算工程师、管理员 |
| [docs/STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md](docs/STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md) | **市政路灯前期普查建档与二期智慧照明模块**：三层采集模型、微信扫码多码离线 H5（Dexie）、PC 纠偏与功率看板、6 张 `sl_*` 表及导出手册 | 路灯项目经理、前后端开发、现场实施 |
| [docs/GIS_HOME_AND_3D_BUILDING_GUIDE.md](docs/GIS_HOME_AND_3D_BUILDING_GUIDE.md) | 全域 3D GIS 地图首页（双引擎与三级降级、天地图缓存）与 3D 建筑分层技术规范、GLB 接入与用户/运维手册 | 前后端开发、3D 建模师、业务用户、运维管理员 |
| [docs/DEPLOYMENT_GUIDE.md](docs/DEPLOYMENT_GUIDE.md) | 生产级 Docker Compose / Linux 原生 / 本地 H2 部署、数据库初始化升级、气象数据底座与运维排查 | 运维工程师、实施交付人员 |
| [docs/PV_GENERATION_ESTIMATION.md](docs/PV_GENERATION_ESTIMATION.md) | 纯光伏 8760h 物理仿真微服务（`pvlib` + P0 精度纠偏 + Redis 缓存 + 气象网格匹配）专项说明 | 光伏算法与后端联调人员 |
| [docs/LICENSE_DEPLOYMENT_AND_USAGE.md](docs/LICENSE_DEPLOYMENT_AND_USAGE.md) | 商业软件授权（License）硬件指纹采集、安装挂载、现场续期与错误码排查 | 现场实施、商业交付运维 |
| [docs/HEAT_LOAD_CALC_REQUIREMENTS.md](docs/HEAT_LOAD_CALC_REQUIREMENTS.md) | **【规划设计】供暖设计热负荷计算器需求规格说明书（PRD）**：GB 50736 方案阶段峰值热负荷/热指标口径、双工况与三表联动需求、上游只读带入及三件套导出规范 | 产品/业务核对、测算工程师、前后端开发 |
| [docs/HEAT_LOAD_CALC_DESIGN.md](docs/HEAT_LOAD_CALC_DESIGN.md) | **【规划设计】供暖设计热负荷计算器概要与详细设计说明书**：菜单挂载（`5004`）、`HEAT_LOAD_CALC` 独立闭环存储、收资只读预填、Excel/PDF 导入导出与 REST API 架构 | 架构师、前后端开发、测试人员 |
| [docs/MOBILE_ARCHITECTURE_AND_DESIGN.md](docs/MOBILE_ARCHITECTURE_AND_DESIGN.md) | **【规划设计】移动端（H5 / 微信小程序 / App）总体架构与详细设计说明书**：`uni-app` Vue 3 三端选型、38 路由裁剪矩阵、5 大平台抽象层、报告聚合与 Token 续期 API、Nginx `/m/` 与老外链兼容方案 | 产品/项目经理、前后端与移动端开发、运维人员 |

---

## 一、 核心业务中心与平台能力（8 大一级中心）

系统统一功率单位 **`kW`**、电量与储能容量单位 **`kWh`**、地理坐标系 **`WGS-84`**、光伏方位角罗盘标准（`0°=正北`，`180°=正南`）及 **`UTC+8`** 固定 **8760 小时**时序基准：

0. **全域 3D GIS 地图首页 (`/home`) 与 3D 建筑分层**：
   - 全屏沉浸式数字孪生首页（默认入口），支持**高德 3D（AMap 2.0 + Loca 2.0）** 与 **Three.js（GeoEngine）** 双引擎及 **高德 → 天地图服务端代理缓存 → 离线政区底图** 三级无缝降级，具备省域/地市下钻、5 维 3D 指标对比、3D 地图直接点击落点；
   - 基于 `registry.json` + `viewer.json` + `.glb` 的零代码接入 **3D 建筑分层与修缮管理**，支持地图实景缩放渲染、独立全屏爆炸拆解/单层隔离与区域状态实时双向同步（详见 [docs/GIS_HOME_AND_3D_BUILDING_GUIDE.md](docs/GIS_HOME_AND_3D_BUILDING_GUIDE.md)）。

1. **项目与前期管理 (`/loadsim/project-manage`、`/project/survey`、`/survey-share/:token`、`/loadsim/calendar-config`)**：
   - 多级项目树（`GROUP` / `PROJECT`）、标准 WGS-84 地理位置、分组共享参数批量下发及下游过期失效标记（`stale_flag`）；
   - 学校/医院/机关三类**项目收资情况表**（10 大板块、Excel/CSV 导入导出、区域进度汇总总表、20MB 现场附件存储与**业主免登录高熵链接填报**）；
   - **全局 → 多级分组 → 子项目** 三级工作日历继承覆盖（`WORKDAY` / `NON_WORKDAY` / `VACATION`），支持**寒暑假起止时间段原子维护（含跨年与收资表一键带入）**及**中国法定节假日与调休补班多源联网同步**（详见 [docs/LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md](docs/LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md)）。
2. **电力负荷分析 (`/loadsim/raw-import`、`/loadsim/aggregation`、`/loadsim/data-quality`、`/loadsim/simulation-8760`)**：
   - 多表 15/30/60 分钟采样导入、单日 24 点手工录入（支持按目标日电量等比缩放）、分类电力数据集同步；同表去重异表同刻高精度累加；
   - R0~R7 数据质量异常检测与处置；`STL_FOURIER_AR` / `IDW_WEIGHTED` / `NEAREST_COPY` 8760 时序模拟，支持**分月账单 + 典型日单日总电量 + 年度兜底三元联合校准（保留基荷）**、**零 24h 曲线场景冷启动 (`TEMPLATE_CALIBRATION`)** 及 **多表号分表独立校准后逐时合表 (`MULTI_METER_CALIBRATION`)**，生成结果直接上下联动屋面光伏评估与源网荷储联合测算（详见 [docs/LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md](docs/LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md)）。
3. **专项改造计算 (`/retrofit/*`、`/heatpump/*`、`/loadsim/rooftop-pv`、`/pv/generation-estimate`、`/pv/baseline-data`)**：
   - **热泵改造**：联动收资基线的热泵选型工作台、热泵负荷管理、12 时段分季节策略与电费测算；
   - **光伏改造**：混凝土屋面标准矩形与**异形多边形 (`roofPolygon`)** 排布、1:1 CAD SVG 生成、**谷歌地球屋顶放大测量悬浮窗**；基于 `pv-calc-service` 的 8760h 光伏发电量物理计算（支持项目绑定与一键同步至 `PV_BASELINE` / 源网荷储）；
   - **节水 / 照明 / 其他改造**：自动同步收资表摸底指标的专项改造前置工作台；
   - **路灯普查与智慧照明 (`/streetlight/survey-manage`、`/streetlight/dashboard`、`/streetlight-share/:token`、`/m/streetlight-field`)**：面向 4,000+ 盏市政路灯的**配电箱 + 路段模板 + 逐杆/抽样**三层普查建档体系；支持 PC 端按片区生成多个微信扫码免登录采集二维码（海报下载、本机未审核防误删）、前端 `Dexie` IndexedDB 离线缓存与原生 Canvas 底栏水印压缩、高德地图拖点纠偏与 `GROUP` 分组汇总功率/故障驾驶舱、5-Sheet Excel / WGS-84 GeoJSON / KML 与 `@Async` 异步全量照片 ZIP 归档，并内置 `lifecycle_stage` / `iot_device_uid` 平滑衔接二期正式智慧路灯模块（详见 [docs/STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md](docs/STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md)）。
4. **综合仿真与汇总 (`/loadsim/pv-storage`、`/loadsim/tree-summary`)**：
   - D/E/F/AE 四路可插拔源网荷储 8760 联合仿真、储能削峰+TOU 套利状态机、三种分账计费口径与 365 天外推；
   - 树级自底向上综合汇总与多 Sheet Excel 总表导出。
5. **组态画布中心 (`/scada-canvas`)**：
   - 2D SVG 与 Three.js 3D 数字孪生微电网组态编辑、背景预设与在线裁剪、母线参数编辑、2D/3D 独立字号及实时数据绑定。
6. **运维管理 (`/ops/map-manage`)**：
   - 统一治理全域 GIS 大屏样式与视角默认参数、高德 3D JS API 密钥与安全密钥、天地图密钥、连通性测试及服务端离线/内存/磁盘三级瓦片缓存；未配置在线底图时前端默认使用免 Key 离线政区交互图。
7. **系统管理 (`/system/*`)**：
   - RBAC 菜单/按钮权限、**单子项目级数据权限 (`data_scope`)**、持久化登录防爆破与密码复杂度策略、密码版本号强制下线（`pwd_ver`）、**SHA-256 防篡改操作审计 (`record_hash`)** 与登录审计日志；
   - 商业授权（RSA-3072 License）按模块控制（`loadsim` / `pvstorage` / `rooftop` / `pvestimate`），支持到期 30 天预警与宽限期提示。
8. **AI 智能中心 (`/ai/gateway`、`/ai/scenes`、`/ai/playground`、`/ai/logs`)**：
   - 零侵入独立底座（`com.ruoyi.ai.*` + 4 张 `ai_*` 表 + `AiTool`/`AiContextProvider` 依赖倒置 SPI）；对接 Magpie / OpenAI 兼容统一网关，管理 5 个默认模型槽位与 6 项主动能力探针；
   - 提供两段式 Prompt 治理与 10 版快照回滚、多模态/深度思考 SSE 流式在线调测台、AES-256-GCM 独立加密/SSRF/出站文本脱敏/防提示词注入/滑动窗口限流五重防护，以及 Token 与采纳率审计看板（详见 [docs/AI_CENTER_DESIGN_AND_GUIDE.md](docs/AI_CENTER_DESIGN_AND_GUIDE.md)）；
   - **Phase 2 已落地**：沉淀 `com.ruoyi.ai.media` 通用多模态文档预处理管道与 `AiDiffPreviewTable.vue`，并率先打通 **`SURVEY_EXTRACT`（项目收资表内部页 AI 资料抽取预填 + 12 条零 Token 工程规则矛盾体检 + 业主补数清单）**（详见 [docs/AI_SURVEY_EXTRACT_GUIDE.md](docs/AI_SURVEY_EXTRACT_GUIDE.md) 与规划文档 [docs/AI_MCP_AND_AGENT_DESIGN.md](docs/AI_MCP_AND_AGENT_DESIGN.md)）。

---

## 二、 工程目录结构

```text
d:\zdmk\dlmn\
├── pom.xml                                    # Maven 多模块聚合配置（形态 A）
├── loadsim-core/                              # 核心算法与 RSA-3072 License 授权内核（支持 ProGuard 混淆）
├── ruoyi-backend/                             # Spring Boot 3.5 (JDK 21) + MyBatis-Plus 3.5.19 后端接入层（支持形态 B local-repo 离线打包）
├── ruoyi-frontend/                            # Vue 3 + Vite + Element Plus + ECharts 5 + Three.js 前端工程
├── pv-calc-service/                           # FastAPI + pvlib-python 光伏物理仿真微服务与气象下载脚本
├── sql/
│   ├── ry_loadsim_schema.sql                  # MySQL 8.0+ 全量建表脚本（25 张基础表）
│   └── migrate_*.sql                          # 幂等增量升级脚本（含分类数据集、地图、安全、收资、分享、路灯普查 6 表与 AI 智能中心 4 表）
├── docs/
│   ├── SYSTEM_ARCHITECTURE_AND_LOGIC.md       # 系统整体实现、菜单架构与核心算法运行逻辑说明书
│   ├── AI_CENTER_DESIGN_AND_GUIDE.md          # AI 智能中心架构设计、实现详解、SPI 接入与使用手册
│   ├── AI_SURVEY_EXTRACT_GUIDE.md             # Phase 2 收资资料 AI 抽取预填、多模态管道与逻辑体检手册
│   ├── AI_MCP_AND_AGENT_DESIGN.md             # 【规划设计】AI 四阶段演进路线与 Magpie MCP / Agent 接入架构
│   ├── DEPENDENCY_UPGRADE_GUIDE.md            # 全栈依赖与运行时升级说明书（JDK 21 / Spring Boot 3.5 / Vite 6）
│   ├── LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md # 8760 电量联合校准、冷启动、多表合算与工作日历联网同步指南
│   ├── STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md # 市政路灯前期普查建档与二期智慧照明模块架构及使用手册
│   ├── GIS_HOME_AND_3D_BUILDING_GUIDE.md      # 全域 3D GIS 地图首页与 3D 建筑分层技术文档及使用手册
│   ├── DEPLOYMENT_GUIDE.md                    # 全功能生产部署、容器编排、数据库迁移与运维指南
│   ├── PV_GENERATION_ESTIMATION.md            # 纯光伏物理发电量仿真微服务专项说明
│   ├── LICENSE_DEPLOYMENT_AND_USAGE.md        # 商业授权部署、指纹采集与续期指南
│   ├── HEAT_LOAD_CALC_REQUIREMENTS.md         # 【规划设计】供暖设计热负荷计算器需求规格说明书（PRD）
│   ├── HEAT_LOAD_CALC_DESIGN.md               # 【规划设计】供暖设计热负荷计算器概要与详细设计说明书
│   └── MOBILE_ARCHITECTURE_AND_DESIGN.md      # 【规划设计】移动端（H5 / 微信小程序 / App）总体架构与详细设计说明书
├── deploy/                                    # Docker Compose、Dockerfile（形态 A/B）、Nginx 与 Linux 原生脚本
├── sample_data/                               # 预置表计负荷样本与 187kWp 光伏 8760 基准出力曲线
└── tools/                                     # 厂商授权签发工具与发布打包脚本
```

---

## 三、 快速验证与部署指引

### 1. 本地编译与自动化测试

```bash
# 形态 A 根目录聚合编译后端
mvn clean package -DskipTests -pl ruoyi-backend -am

# 运行后端全量单元与集成测试（需指定有效 License 与状态路径）
LOADSIM_LICENSE_PATH=/path/to/license.lic LOADSIM_LICENSE_STATE_PATH=/tmp/loadsim-test.state \
  mvn -f ruoyi-backend/pom.xml test

# 前端单元测试与生产打包
node --test ruoyi-frontend/src/utils/__tests__/*.test.mjs ruoyi-frontend/src/views/loadsim/scada/__tests__/*.test.mjs ruoyi-frontend/src/gis/__tests__/*.test.mjs
npm --prefix ruoyi-frontend run build

# Python 气象脚本与计算微服务测试
python -m unittest discover -s pv-calc-service/scripts -p "test_*.py" -v
pv-calc-service/.venv/bin/pytest -o cache_dir=pv-calc-service/.pytest_cache pv-calc-service/tests -v
```

### 2. 生产容器化与原生部署

1. 采集硬件指纹并放入授权文件（参见 [docs/LICENSE_DEPLOYMENT_AND_USAGE.md](docs/LICENSE_DEPLOYMENT_AND_USAGE.md)）。
2. 初始化 MySQL 数据库并准备标准 8760h 气象 CSV 与 `weather_grid_index` 索引（参见 [docs/DEPLOYMENT_GUIDE.md](docs/DEPLOYMENT_GUIDE.md)）。
3. 启动服务：
   - **Docker Compose**：在 `deploy/` 目录配置 `license/`、`license-state/` 与编排文件后执行 `docker compose up -d --build`（全源码形态 A 请使用 `deploy/Dockerfile.backend.source`，完整 5 服务编排含 Redis 与附件持久化卷详见 [docs/DEPLOYMENT_GUIDE.md](docs/DEPLOYMENT_GUIDE.md)）。
   - **Linux 原生**：使用 `deploy/deploy-linux.sh build && sudo -E ./deploy-linux.sh systemd` 配合 `pv-calc-service` 与 Nginx 启动全量服务。
