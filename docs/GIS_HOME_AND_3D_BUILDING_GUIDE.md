# 全域 3D GIS 地图首页与 3D 建筑分层技术文档与使用手册

本文档面向**系统架构师、前后端开发工程师、3D 建模实施人员、最终业务用户与系统管理员**，系统说明本平台 **全域 3D GIS 地图首页（`/home`）** 与 **3D 建筑分层与修缮管理** 模块的技术架构、后端契约、GLB 模型接入规范及日常业务与运维操作手册。

> **配套文档导航**：
> - 系统总体架构与算法逻辑：[SYSTEM_ARCHITECTURE_AND_LOGIC.md](./SYSTEM_ARCHITECTURE_AND_LOGIC.md)
> - 全量生产部署与运维排查：[DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md)
> - 纯光伏物理仿真微服务专项说明：[PV_GENERATION_ESTIMATION.md](./PV_GENERATION_ESTIMATION.md)
> - 商业授权（License）部署与使用指南：[LICENSE_DEPLOYMENT_AND_USAGE.md](./LICENSE_DEPLOYMENT_AND_USAGE.md)

---

## 目录

- [一、 模块定位与全景架构](#一-模块定位与全景架构)
- [二、 首页双引擎渲染、三级底图降级与后端接口契约](#二-首页双引擎渲染三级底图降级与后端接口契约)
- [三、 3D 建筑分层技术实现与模型接入规范（开发与建模指南）](#三-3d-建筑分层技术实现与模型接入规范开发与建模指南)
- [四、 全域地图首页使用手册（业务用户操作指南）](#四-全域地图首页使用手册业务用户操作指南)
- [五、 3D 建筑分层与修缮管理使用手册（业务用户操作指南）](#五-3d-建筑分层与修缮管理使用手册业务用户操作指南)
- [六、 运维管理：全域 GIS 大屏与底图配置手册（管理员指南）](#六-运维管理全域-gis-大屏与底图配置手册管理员指南)
- [七、 自动化测试与验证命令](#七-自动化测试与验证命令)
- [八、 常见问题排查（FAQ）](#八-常见问题排查faq)

---

## 一、 模块定位与全景架构

### 1.1 模块定位与核心联动

平台以 **全域 3D GIS 地图首页（`/home`）** 作为登录后的默认视觉与业务总入口，并在其之上无缝衔接 **3D 建筑分层与修缮管理**：

1. **全域 3D GIS 地图首页（宏观空间态势）**：
   - 汇聚项目树内所有项目的基础台账、收资完整度、负荷批次、8760 仿真、数据质量告警及光储装机/节费快照；
   - 支持 **高德 3D（AMap 2.0 + Loca 2.0）** 与 **自研 Three.js（GeoEngine）** 双渲染引擎切换，并内置 **高德 3D → 天地图服务端代理 → 离线政区底图** 三级无缝降级链路；
   - 支持省域/地市下钻、多维 3D 指标柱对比、未定位项目补录与 **3D 地图直接点击落点**、大屏样式全量配置化管理。
2. **3D 建筑分层与修缮管理（微观建筑数字孪生）**：
   - 采用**完全数据驱动**静态注册表架构（`registry.json` + `viewer.json` + `.glb`），新增建筑**无需修改或重新编译前后端业务代码**；
   - **实景融合渲染**：当首页地图拉近至绑定项目附近时，直接在 GIS 地图上按真实 `WGS-84` 坐标、比例与朝向渲染 3D 建筑模型，并实时反映区域高亮状态；
   - **独立全屏分层查看器**：点击项目弹窗中的 `3D 建筑分层` 或直接点击地图上的 3D 建筑，即可进入沉浸式全屏查看器，支持楼层爆炸展开/合拢、单层隔离、区域状态切换（修缮中/巡检中/封闭停用/正常使用）、3D 标牌联动与地图实时双向同步。

### 1.2 全景技术架构图

```mermaid
flowchart TD
    USER["用户浏览器 (/home 全屏沉浸式入口)"] --> HV["HomeView.vue<br/>(大屏顶栏/KPI/维度条/省域面板/项目抽屉/弹窗)"]
    HV -->|"根据 runtime-config 选择引擎"| ENG{"GIS 渲染引擎路由"}
    ENG -->|"已启用高德 Key"| AMAP["Amap3DEngine.js<br/>(AMap JS API 2.0 + Loca 2.0 + WGS84↔GCJ02)"]
    ENG -->|"天地图 / 离线底图 / 高德异常降级"| THREE["GeoEngine.js<br/>(Three.js WebGL + CSS2DRenderer + ENU)"]

    AMAP --> AB["AmapBuildingLayer.js<br/>(overlay-canvas / shared-gl 实景建筑)"]
    THREE --> ML["ModelLayer.js<br/>(ENU 局部坐标 GLB 实景建筑)"]

    HV -->|"点击弹窗按钮 / 直接点击地图 3D 建筑"| BVO["BuildingViewerOverlay.vue<br/>(全屏建筑分层与修缮交互 HUD)"]
    BVO --> BVE["BuildingViewerEngine.js<br/>(Three.js + OrbitControls + CSS2D 标牌)"]

    AB & ML & BVE -->|"共享着色/线框/呼吸脉冲"| STYLER["buildingModelStyler.js"]
    HV & AB & ML & BVO <-->|"模型匹配 / 本地状态持久化"| STORE["buildingModelStore.js +<br/>buildingModelConfig.js"]
    STORE -->|"fetch (no-cache)"| ASSETS[("public/building-models/<br/>registry.json / viewer.json / model.glb")]

    HV -->|"GET /api/loadsim/home/overview"| CTRL_HOME["HomeOverviewController /<br/>HomeOverviewService (仅读已落盘快照)"]
    HV -->|"GET /api/ops/map/runtime-config"| CTRL_MAP["SysMapConfigController /<br/>SysMapConfigService"]
    THREE -->|"GET /api/ops/map/tiles/tdt/{layer}/{z}/{x}/{y}"| TDT["TiandituTileProxyService<br/>(离线目录 → 内存 LRU → 磁盘缓存 → 上游)"]
    CTRL_HOME & CTRL_MAP --> DB[("MySQL sys_map_config +<br/>项目/收资/负荷/质量/光储快照表")]
```

### 1.3 核心源码与资产文件清单

| 所属层次 | 文件路径 | 核心职责说明 |
| :--- | :--- | :--- |
| **路由与框架壳** | [router/index.js](../ruoyi-frontend/src/router/index.js) | 定义 `/home`（`name: 'GisHome'`、`meta.fullBleed = true`）及默认根路由重定向与工作台首跳逻辑 |
| **全局导航壳** | [App.vue](../ruoyi-frontend/src/App.vue) | 识别 `fullBleed` 页面隐藏桌面侧边栏，提供左上角滑出菜单抽屉与最近工作台记忆 |
| **首页主视图** | [HomeView.vue](../ruoyi-frontend/src/views/home/HomeView.vue) | 首页全屏 GIS 视口、双引擎调度、键盘 `ESC` 优先级、3D 地图落点选点、自动刷新与建筑弹窗协调 |
| **首页数据处理** | [homeDataUtils.js](../ruoyi-frontend/src/views/home/homeDataUtils.js) | 合并项目树与概览快照、计算 KPI、省/市 Top N 排名、多维 3D 柱状值与场景配色映射 |
| **首页子组件** | [HomeKpiBar.vue](../ruoyi-frontend/src/views/home/components/HomeKpiBar.vue) | 左上可配置 KPI 指标栏（支持点击“未定位”一键筛查） |
| **首页子组件** | [HomeProvincePanel.vue](../ruoyi-frontend/src/views/home/components/HomeProvincePanel.vue) | 左下省域 / 省内地市 Top N 分布柱状图、下钻触发与场景图例 |
| **首页子组件** | [HomeProjectDrawer.vue](../ruoyi-frontend/src/views/home/components/HomeProjectDrawer.vue) | 右侧可折叠项目总览抽屉（关键词搜索、5 类状态标签、行内“补录坐标”） |
| **首页子组件** | [HomeProjectPopup.vue](../ruoyi-frontend/src/views/home/components/HomeProjectPopup.vue) | 地图锚点详情卡（状态标签、收资进度、负荷/光储指标、快捷直达、`3D 建筑分层` 与操作按钮） |
| **3D 建筑弹窗** | [BuildingViewerOverlay.vue](../ruoyi-frontend/src/views/home/components/BuildingViewerOverlay.vue) | 独立全屏 3D 建筑分层 HUD、重点状态告警条、右侧控制面板、底部爆炸控制坞 |
| **高德 3D 引擎** | [Amap3DEngine.js](../ruoyi-frontend/src/gis/amap/Amap3DEngine.js) | 高德 JS API 2.0 + Loca 2.0 3D 城市引擎、坐标系转换、聚合、飞线与 3D 柱标 |
| **高德建筑图层** | [AmapBuildingLayer.js](../ruoyi-frontend/src/gis/amap/AmapBuildingLayer.js) | 高德地图上的实时 GLB 建筑渲染（`overlay-canvas` / `shared-gl`）与射线拾取 |
| **Three.js 引擎** | [GeoEngine.js](../ruoyi-frontend/src/gis/core/GeoEngine.js) | 自研 WebGL + `CSS2DRenderer` 地球/平面地图引擎、按需渲染与省界交互 |
| **Three.js 建筑层** | [ModelLayer.js](../ruoyi-frontend/src/gis/layers/ModelLayer.js) | ENU 局部坐标系下 GLB 建筑加载、距离显隐控制、点击射线拾取与状态同步 |
| **底图与瓦片源** | [tileSources.js](../ruoyi-frontend/src/gis/sources/tileSources.js) | 高德/天地图/离线底图模式定义、三级自动降级算法（`resolveEffectiveBasemap`）与代理 URL 生成 |
| **建筑模型状态库** | [buildingModelStore.js](../ruoyi-frontend/src/store/buildingModelStore.js) | Pinia 状态仓库：加载注册表与 `viewer.json`、生成地图实例规格、维护与持久化区域状态 |
| **建筑配置纯函数** | [buildingModelConfig.js](../ruoyi-frontend/src/gis/building/buildingModelConfig.js) | 零 DOM/Three.js 依赖的配置规范化、4 级项目匹配（`resolveProjectBinding`）与标牌显隐规则 |
| **建筑共享着色器** | [buildingModelStyler.js](../ruoyi-frontend/src/gis/building/buildingModelStyler.js) | 统一处理玻璃半透明、区域体块/线框高亮、围挡道具显隐及脉冲呼吸动画 |
| **建筑独立引擎** | [BuildingViewerEngine.js](../ruoyi-frontend/src/gis/building/BuildingViewerEngine.js) | 独立查看器 Three.js 场景、灯光、阴影、OrbitControls、楼层爆炸插值与 CSS2D 标牌 |
| **静态模型资产** | [registry.json](../ruoyi-frontend/public/building-models/registry.json) | 3D 建筑全局开关、地图挂载默认参数、项目绑定清单与模型资源索引 |
| **内置示例配置** | [viewer.json](../ruoyi-frontend/public/building-models/gropius_house/viewer.json) | 格罗皮乌斯故居示例的楼层控制器、区域状态字典、3D 标牌坐标与 4 套展示模式相机机位 |
| **大屏与地图管理** | [MapManageView.vue](../ruoyi-frontend/src/views/ops/MapManageView.vue) | 运维管理 `/ops/map-manage` 主页面（GIS 大屏配置、高德 Key、天地图与缓存管理 3 页签） |
| **大屏配置表单** | [GisScreenConfigForm.vue](../ruoyi-frontend/src/components/GisScreenConfigForm.vue) | GIS 大屏 5 大分组表单及可视化视角拾取弹窗联动 |
| **配置规范化工具** | [mapConfigUtils.js](../ruoyi-frontend/src/utils/mapConfigUtils.js) | `DEFAULT_GIS_HOME_CONFIG`、大屏参数边界校验、高德与天地图运行时配置规范化 |
| **后端首页接口** | [HomeOverviewController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/HomeOverviewController.java) / [HomeOverviewService.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/HomeOverviewService.java) | `/api/loadsim/home/overview` 快速快照批量聚合接口 |
| **后端地图配置与代理** | [SysMapConfigController.java](../ruoyi-backend/src/main/java/com/ruoyi/system/controller/SysMapConfigController.java) / [TiandituTileProxyService.java](../ruoyi-backend/src/main/java/com/ruoyi/system/service/TiandituTileProxyService.java) | `/api/ops/map/*` 配置治理及天地图 WMTS 代理与离线/内存/磁盘多级缓存 |
| **数据库增量脚本** | [migrate_202612_gis_homepage.sql](../sql/migrate_202612_gis_homepage.sql) | 新增 `menu_id=900` 首页菜单、角色授权、`sys_map_config.config_json` 扩展及默认天地图配置 |

---

## 二、 首页双引擎渲染、三级底图降级与后端接口契约

### 2.1 双 3D GIS 渲染引擎对比

平台前端不强依赖单一在线地图厂商，根据 `GET /api/ops/map/runtime-config` 返回的服务端配置与当前所选底图样式，自动选择底层渲染引擎：

| 对比维度 | 高德 3D 城市引擎 (`Amap3DEngine`) | Three.js 自研引擎 (`GeoEngine`) |
| :--- | :--- | :--- |
| **底层技术栈** | AMap JS API 2.0 + Loca 2.0 + `AMap.CustomLayer` / 透明 WebGL2 叠加层 | Pure Three.js (`WebGLRenderer`) + `CSS2DRenderer` |
| **支持底图样式** | `amap_darkblue`（极夜蓝，默认）、`amap_dark`（幻影黑）、`amap_normal`（标准城市）、`amap_satellite`（卫星影像） | `satellite`（天地图影像）、`vector`（天地图矢量）、`darkvec`（深蓝矢量）、`offline`（离线政区底图） |
| **坐标系适配** | 内部通过 `coordTransform.js` 自动在业务标准 `WGS-84` 与高德 `GCJ-02` 间双向转换 | 原生使用业务标准 `WGS-84` + Web 墨卡托 / 局部 ENU 坐标，无需偏转 |
| **特色空间图层** | 原生 3D 城市建筑楼块（`showBuildings3D`）、可选 3D 山地地形（`showTerrain3D`）、Loca 2.0 省界立体墙/六棱柱/弧线脉冲飞线 | 7 层分层渲染栈：`BaseMapLayer` → `ProvinceBoundaryLayer` → `Tiles3DLayer`（预留）→ `ModelLayer` → `TreeFlylineLayer` → `StatBarLayer` → `ProjectMarkerLayer` |
| **聚合与节能策略** | Supercluster 点位空间聚合；Loca 初始化失败自动降级高德 Canvas 2D 点标 | 按需渲染（相机静止自动停帧），浏览器标签页隐藏时暂停渲染循环 |
| **3D 建筑承载** | `AmapBuildingLayer.js`（支持 `overlay-canvas` 与 `shared-gl`） | `ModelLayer.js`（局部 ENU 坐标系渲染 `.glb`） |
| **异常容错** | 高德 SDK 加载失败或未配置有效 Key 时，自动无缝切换为 Three.js `GeoEngine` | 天地图瓦片加载受限或断网时，提示并支持一键切换为纯离线政区底图 |

> [!NOTE]
> 关于 `showTerrain3D`（3D 山地地形起伏）：关闭地形（默认）时，高德引擎启用 Loca 2.0 立体省界墙、六棱柱与 3D 弧线脉冲飞线；开启地形后为贴合真实高程起伏，系统将自动回退为标准柱标与贴地折线飞线。

### 2.2 三级底图自动降级规则

由 [tileSources.js](../ruoyi-frontend/src/gis/sources/tileSources.js) 中的 `resolveEffectiveBasemap(requestedMode, tiandituSource, amapSource)` 决定最终生效底图：

| 优先级 | 生效条件 | 底图映射与降级结果 |
| :---: | :--- | :--- |
| **1 级（高德 3D）** | 请求高德样式（如 `amap_darkblue`）且后端已启用高德并配置有效 `amapKey` | 直接使用所选高德 3D 样式 |
| **2 级（天地图代理/WMTS）** | 请求高德样式但未配置/停用高德，或直接请求天地图样式，且天地图已启用（代理开启或已配 `tk`） | `amap_satellite` → `satellite`<br/>`amap_normal` → `vector`<br/>`amap_darkblue` / `amap_dark` → `darkvec` |
| **3 级（纯离线兜底）** | 显式选择 `offline`，或高德与天地图均未配置/已停用/网络不可达 | 降级为 `offline`，渲染内置 `chinaProvincesGeo.json` 政区轮廓与经纬网格 |

### 2.3 天地图服务端代理与多级瓦片缓存

为避免在浏览器端暴露天地图 `tk`、突破浏览器并发连接数与第三方防盗链限制，并支持**纯内网离线环境**部署，系统在后端实现了 `TiandituTileProxyService`：

1. **代理端点**：`GET /api/ops/map/tiles/tdt/{layer}/{z}/{x}/{y}`（支持 `img`、`cia`、`vec`、`cva` 四类标准图层）。
2. **四级命中链路（HTTP 响应头 `X-Tile-Cache` 标识来源）**：
   - `HIT-OFFLINE`：优先读取服务器本地离线瓦片包目录，命中即刻返回（断网零外部请求）；
   - `HIT-MEM`：未命中离线目录时检索 L1 内存 LRU 缓存；
   - `HIT-DISK`：未命中内存时读取 L2 本地磁盘持久化缓存（校验 TTL）；
   - **回源抓取**：仅前三级全部未命中时请求天地图 WMTS 上游，并通过 `inFlight` **Single-Flight 单飞去重**避免同一瓦片并发重复回源，内置并发信号量与 429/限流退避重试；返回 `Cache-Control: public, max-age=604800`（浏览器 7 天强缓存）。
3. **服务端环境变量 / `application.yml` 配置项**（均已在 [TiandituTileProxyService.java](../ruoyi-backend/src/main/java/com/ruoyi/system/service/TiandituTileProxyService.java#L109-L128) 中核验）：

| 配置键 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `loadsim.gis.tile-cache-dir` | `./data/gis-tile-cache` | L2 磁盘持久化瓦片缓存目录 |
| `loadsim.gis.tile-offline-dir` | `./data/gis-tile-offline` | 预置离线瓦片包根目录（优先级最高） |
| `loadsim.gis.tile-cache-ttl-days` | `30` | 磁盘缓存瓦片有效天数（最小 `1` 天） |
| `loadsim.gis.tile-disk-max-mb` | `512` | 磁盘缓存容量上限（MB），超限自动清理 |
| `loadsim.gis.tile-memory-max-entries` | `2048` | L1 内存 LRU 最大瓦片条数（最小 `32`） |
| `loadsim.gis.tile-upstream-max-concurrency` | `8` | 向上游天地图发起请求的最大并发数 |
| `loadsim.gis.tile-upstream-min-interval-ms` | `15` | 相邻两次上游请求的最小间隔（毫秒） |
| `loadsim.gis.tianditu-referer` | `""`（空） | 可选：向天地图上游转发请求时附带的 `Referer` 请求头 |

### 2.4 后端 REST 接口与权限清单

| 接口方法与路径 | 权限要求 | 业务说明 |
| :--- | :--- | :--- |
| `GET /api/loadsim/home/overview` | `loadsim:home:view` 或 `loadsim:project:list` | 批量聚合全树项目首页指标快照，**仅读取已持久化数据（`PV_STORAGE`、`ROOFTOP_PV`、`SCADA_CANVAS`、待处理 `load_quality_issue`、最新 `load_sim_task`），绝不触发耗时重仿真**。返回 `summary`（项目总数/已定位/未定位/光储/屋顶光伏/组态/待重算/未处理质量异常数、总光伏装机 `totalPvCapKw`、总储能容量 `totalEssCapKwh`、年光伏发电 `totalAnnualPvGenKwh`、年用电负荷 `totalAnnualLoadKwh`、年节费收益 `totalAnnualSavingsYuan`、`generatedAt`）与按 `projectId` 索引的 `projectMetrics` |
| `GET /api/ops/map/runtime-config` | `isAuthenticated()` | 供已登录用户获取运行时合并配置：`amap`、`tianditu`（含 `proxyEnabled`、`tileProxyBase`）与 `gisHome` |
| `GET /api/ops/map/gis-home` | `ops:map:view` | 读取 GIS 首页大屏配置（管理员编辑用） |
| `PUT /api/ops/map/gis-home` | `ops:map:edit` | 保存 GIS 首页大屏配置，保存后全局实时生效 |
| `DELETE /api/ops/map/gis-home` | `ops:map:edit` | 重置 GIS 首页大屏配置为出厂默认（`DEFAULT_GIS_HOME_CONFIG`） |
| `GET/PUT/DELETE /api/ops/map/config` | `ops:map:view` / `ops:map:edit` | 高德地图 `amapKey` 与 `amapSecurityCode` 查看、保存与清空（日志自动脱敏排除密钥字段） |
| `GET/PUT/DELETE /api/ops/map/tianditu` | `ops:map:view` / `ops:map:edit` | 天地图密钥查看、保存与清空 |
| `POST /api/ops/map/tianditu/test` | `ops:map:view` | 天地图上游连通性测试（支持传入临时待测密钥或使用已保存密钥） |
| `GET /api/ops/map/tianditu/cache-stats` | `ops:map:view` | 查看离线/内存/磁盘命中统计、磁盘占用与上游请求状态 |
| `DELETE /api/ops/map/tianditu/cache` | `ops:map:edit` | 一键清空服务端天地图内存与磁盘瓦片缓存 |

### 2.5 数据库迁移与菜单权限

增量升级脚本 [migrate_202612_gis_homepage.sql](../sql/migrate_202612_gis_homepage.sql) 为幂等脚本，执行后完成以下初始化：
1. 在 `sys_menu` 中写入顶级菜单 `menu_id = 900`（`全域地图首页`，路径 `/home`，组件 `home/HomeView`，权限标识 `loadsim:home:view`），并为内置 `operator` 与 `viewer` 角色自动授权；
2. 扩展 `sys_map_config` 表结构，新增 `config_json TEXT` 字段存储大屏 JSON 配置，`provider` 字段支持 `AMAP`（高德）、`TIANDITU`（天地图）、`GIS_HOME`（GIS 首页大屏配置）三类记录；
3. 若库中尚无 `TIANDITU` 记录，则初始化一条内置默认天地图服务记录（具体 `tk` 密钥保存在数据库 `sys_map_config` 中，可在运维管理页面随时替换）。

---

## 三、 3D 建筑分层技术实现与模型接入规范（开发与建模指南）

### 3.1 数据驱动架构与核心模块解耦

3D 建筑模块完全与具体项目和模型硬编码解耦，由以下三层协同工作：

1. **配置与匹配纯函数层**（[buildingModelConfig.js](../ruoyi-frontend/src/gis/building/buildingModelConfig.js)）：负责注册表及 `viewer.json` 字段规范化、项目绑定优先级判定、区域标牌显隐判定；无任何 DOM/Three.js 依赖，支持 Node 原生单元测试。
2. **共享渲染样式层**（[buildingModelStyler.js](../ruoyi-frontend/src/gis/building/buildingModelStyler.js)）：提取模型内的控制器、区域体块（`Zone_Vol_*`）、自发光边框（`Zone_Wire_*`）、施工/警示道具（`Prop_*`）与玻璃材质（`Mat_Glass*`），同时服务于 **首页双引擎地图实景 3D 建筑** 与 **全屏分层查看器**，保证两处视觉效果与状态动画完全一致。
3. **前端状态仓库**（[buildingModelStore.js](../ruoyi-frontend/src/store/buildingModelStore.js)）：启动或加载首页时通过 `fetch(..., { cache: 'no-cache' })` 拉取 `registry.json` 与关联 `viewer.json`，计算项目绑定并管理区域状态（默认本地持久化于 `localStorage` 键 `ry_loadsim_building_zone_status_v1`）。

### 3.2 `registry.json` 全局注册表规范

文件位于 [ruoyi-frontend/public/building-models/registry.json](../ruoyi-frontend/public/building-models/registry.json)，完整字段规范如下：

```json
{
  "version": 1,
  "enabled": true,
  "defaults": {
    "amapRenderMode": "overlay-canvas",
    "unitScaleMode": "meter",
    "minAmapZoom": 15,
    "maxThreeDistanceKm": 3,
    "hideMeshPrefixesOnMap": ["Site_"],
    "animateOnMap": true,
    "zoneStatusPersistence": "local",
    "localStorageKey": "ry_loadsim_building_zone_status_v1"
  },
  "bindings": [
    {
      "id": "test-gropius",
      "enabled": true,
      "match": {
        "projectId": null,
        "fallbackProjectName": "测试"
      },
      "modelId": "gropius_house",
      "displayName": "格罗皮乌斯故居",
      "map": {
        "scale": 1.0,
        "headingDeg": 0,
        "altitudeOffsetM": 0,
        "offsetEastM": 0,
        "offsetNorthM": 0
      },
      "focus": {
        "amapZoom": 19.3,
        "threeDistanceKm": 0.12,
        "pitchDeg": 60,
        "headingDeg": -20
      },
      "entry": {
        "popupButtonLabel": "3D 建筑分层",
        "clickModelToOpen": true,
        "flyBeforeOpenMs": 650,
        "zoomButtonUsesFocus": true
      }
    }
  ],
  "models": {
    "gropius_house": {
      "glbUrl": "/building-models/gropius_house/model.glb",
      "viewerConfigUrl": "/building-models/gropius_house/viewer.json"
    }
  }
}
```

| 配置段 | 字段 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| 顶层 | `enabled` | `true` | 3D 建筑功能全局总开关，设为 `false` 时地图与弹窗均关闭该能力 |
| `defaults` | `amapRenderMode` | `"overlay-canvas"` | 高德渲染模式：`overlay-canvas`（独立透明 WebGL2 画布，兼容性极佳，推荐）或 `shared-gl`（高德 `GLCustomLayer` 共享上下文） |
| `defaults` | `unitScaleMode` | `"meter"` | 地图缩放模式：`meter`（按真实米制与当前纬度/墨卡托比例缩放）或 `fixed` |
| `defaults` | `minAmapZoom` | `15` | 高德地图仅在缩放等级 `>= minAmapZoom` 时懒挂载并显示 3D 建筑模型 |
| `defaults` | `maxThreeDistanceKm` | `3` | Three.js 地图引擎仅在视距 `<= maxThreeDistanceKm`（千米）内显示 3D 建筑模型 |
| `defaults` | `hideMeshPrefixesOnMap` | `["Site_"]` | 在 GIS 地图实景中隐藏的网格前缀（避免底座草坪/围墙遮挡地图道路） |
| `defaults` | `animateOnMap` | `true` | 是否在地图实景中同步播放区域高亮呼吸脉冲动画 |
| `defaults` | `zoneStatusPersistence` | `"local"` | 区域状态持久化方式：`"local"`（写入浏览器 `localStorage`）或 `"memory"` |
| `defaults` | `localStorageKey` | `"ry_loadsim_building_zone_status_v1"` | 本地存储键名 |
| `bindings[].map` | `scale` / `headingDeg` / `altitudeOffsetM` / `offsetEastM` / `offsetNorthM` | `1.0` / `0` / `0` / `0` / `0` | 控制建筑在 GIS 地图上的整体倍率、顺时针偏航角（度）、海拔高度微调（米）以及相对于项目 `WGS-84` 坐标的东/北偏移量（米） |
| `bindings[].focus` | `amapZoom` / `threeDistanceKm` / `pitchDeg` / `headingDeg` | `19.3` / `0.12` / `60` / `-20` | 点击弹窗“拉近”或打开查看器前自动飞入的最佳观察机位 |
| `bindings[].entry` | `popupButtonLabel` / `clickModelToOpen` / `flyBeforeOpenMs` / `zoomButtonUsesFocus` | `"3D 建筑分层"` / `true` / `650` / `true` | 弹窗入口按钮文案、是否允许点击地图上的 3D 模型直接打开、打开前飞入动画耗时（ms）、“拉近”按钮是否优先使用 `focus` 视角 |

#### 项目绑定匹配严格优先级（`resolveProjectBinding`）

仅对**非 `GROUP` 节点**且**已配置有效 `WGS-84` 经纬度**（用于地图放置与查看器关联）的项目执行匹配，按以下优先级依次判定：

1. **ID 精确锁定（最高优先级，不回退名称）**：只要 `match.projectId` 非空或 `match.projectIds` 数组非空，系统**仅**比对 `project.projectId`；即使项目名称匹配也不回退，防止项目改名后误绑错模型；
2. **项目编码匹配**：若未设置 ID，则精确比对 `match.projectCode === project.projectCode`；
3. **项目名称精确匹配**：精确比对 `match.projectName` 或 `match.fallbackProjectName`（如内置示例 `test-gropius` 仅精确匹配名为 `测试` 的项目，**不会**匹配 `测试1`）；
4. **名称子串模糊匹配**：若以上均未配置，使用 `match.projectNameIncludes` 执行包含匹配。

### 3.3 `viewer.json` 单体建筑配置规范

每个模型在独立目录下维护自己的 `viewer.json`（示例见 [gropius_house/viewer.json](../ruoyi-frontend/public/building-models/gropius_house/viewer.json)），核心配置块说明如下：

1. **`ui` 与 `defaults`**：定制 HUD 文案（徽章、主副标题、面板名称、告警文案模板 `alertTemplate`）以及初始进入模式（`mode: "EXPLODED"`、默认开启高亮标注 `showAnnotations: true`、默认聚焦区域 `activeZoneId`、右侧面板是否默认收起 `panelCollapsed`）。
2. **`naming`**：声明网格与材质识别规则，默认如下：
   - `zoneVolPrefix`: `"Zone_Vol_"`（半透明区域体积盒）
   - `zoneWirePrefix`: `"Zone_Wire_"`（自发光线框高亮）
   - `propPrefix`: `"Prop_"`（施工警示锥桶/围挡等道具）
   - `glassMaterialSubstr`: `"Mat_Glass"`、`glassBlockSubstr`: `"Block"`（玻璃透明度分别设为 `0.28` 和 `0.5`）
3. **`layers`**：定义楼层与环境图层列表：
   - 楼层节点通过 `controller` 绑定模型中对应的父级组/空节点（如 `CTRL_Roof`、`CTRL_Floor_2F`、`CTRL_Floor_1F`）；
   - `explodeOffsetY` 定义满刻度爆炸展开时该楼层沿 Y 轴上浮的米数（例如 `RF = 11.0`、`2F = 5.5`、`1F = 0`）；
   - `meshTag`（如 `"_2F"`、`_1F`）用于在单层隔离模式下过滤跨楼层区域高亮网格，只展示所属楼层的部分；
   - 环境图层通过 `meshPrefix`（如 `"Site_"`）统一控制显隐。
4. **`statuses`**：定义 4 种状态样式字典：
   - `UNDER_RENOVATION`（修缮中，`#f59e0b`，`active: true`，带呼吸脉冲 `pulse: { base: 1.25, amplitude: 0.45, speed: 3.0 }`）
   - `INSPECTION`（巡检中，`#38bdf8`，`active: true`）
   - `CLOSED`（封闭停用，`#ef4444`，`active: true`）
   - `NORMAL`（正常使用，`#22c55e`，`active: false` — 当区域设为 `NORMAL` 时自动隐藏体块、线框、施工道具与 3D 区域标牌）
5. **`zones`（含跨楼层标牌智能聚合）**：
   - 每个区域包含 `id`、`name`、`floor`、`layerKey`、`defaultStatus` 及 `pins[]`（3D 标牌挂点坐标）；
   - 对于跨楼层区域（如主楼梯间 `stairwell`，跨越 `1F+2F`），可通过 `collapsedThreshold`（如 `0.15`）与 `collapsedGuardLayerKey`（如 `"roof"`）配合 `pins[].role` 控制智能显隐：
     - 当 `explode < 0.15` 且屋顶层可见（合拢状态）：隐藏各层独立标牌，仅在屋顶上方显示合并后的 `role: "collapsed"`（如 `[!] 核心楼梯间`）标牌；
     - 当 `explode >= 0.15`（展开状态）：隐藏合并标牌，分别在 1F 与 2F 显示 `role: "layer"` 分层标牌；
     - 当隔离单层（如仅看 1F、屋顶已隐藏）：仅显示当前可见楼层的 `layer` 标牌。
6. **`floorPins` & `displayModes` & `scene/camera/controls/lights/animation`**：
   - `floorPins` 定义左侧阶梯式楼层导览标牌（`1F 一层` / `2F 二层` / `RF 屋顶层`），点击可直接触发对应 `clickMode`（如 `ONLY_1F`、`ONLY_2F`、`EXPLODED`）；
   - `displayModes` 定义底栏 4 种模式（`ASSEMBLED`、`EXPLODED`、`ONLY_1F`、`ONLY_2F`）各自的爆炸百分比 `explode`、图层显隐矩阵 `layers` 与预设平滑插值机位 `camera: { pos, target }`。

### 3.4 Blender / GLB 建模与网格命名规范

为了使 `.glb` 模型在未修改代码的情况下即可正确分层爆炸、玻璃透明化与高亮脉冲，建模导出需遵循以下规范：

| 规范维度 | 命名 / 建模要求 | 引擎处理行为 |
| :--- | :--- | :--- |
| **文件格式与尺度** | glTF 2.0 二进制 `.glb`，**Y 轴朝上（Y-up）**，**1 单位 = 1 米**，建筑物室外地坪基线位于 `Y = 0` | 独立查看器直接按 Y-up 米制渲染；高德地图图层 `AmapBuildingLayer` 会自动执行 `rotation.x = π/2` 转为高德 Z-up 世界坐标 |
| **楼层控制器节点** | 顶层各楼层应分别挂在命名为 `CTRL_Roof`、`CTRL_Floor_2F`、`CTRL_Floor_1F` 的 Empty/Group 父节点下（与 `viewer.json -> layers[].controller` 对应） | 爆炸控制与楼层勾选隐显均直接驱动对应 `CTRL_*` 节点的 `position.y` 与 `visible` |
| **场地环境网格** | 名称以 `Site_` 开头（如道路、草坪、台阶基座、外围树池） | 在独立查看器中可通过“场地环境”复选框开关；在首页 GIS 地图上按 `hideMeshPrefixesOnMap` 自动隐藏，避免遮挡城市底图 |
| **区域半透明体积盒** | `Zone_Vol_<zoneId>_*`（跨楼层区域需在名称末尾/分段含 `_1F` 或 `_2F`） | 自动挂载 `MeshBasicMaterial`（半透明、禁用深度写入、`renderOrder = 3`），随区域状态变色并在 `NORMAL` 时隐藏 |
| **区域自发光线框** | `Zone_Wire_<zoneId>_*`（跨楼层区域同上附带 `_1F`/`_2F` 标签） | 自动挂载 `MeshStandardMaterial` 自发光材质（`renderOrder = 4`），支持随时间正弦呼吸闪烁 |
| **施工/警示道具** | `Prop_<zoneId>_*`（如安全锥桶、警示牌、临时围挡） | 仅在区域状态为 `active: true` 且勾选显示高亮标注时显示 |
| **玻璃与玻璃砖材质** | 材质名包含 `Mat_Glass`；若为磨砂/玻璃砖材质则同时包含 `Block` | 引擎自动开启 `transparent: true`、`DoubleSide`、`depthWrite: false`，玻璃砖透明度 `0.5`，普通玻璃 `0.28` |

### 3.5 新增一栋 3D 建筑的 5 步零代码接入流程

1. **准备模型文件**：按上述命名规范导出 `model.glb`，放置于 `ruoyi-frontend/public/building-models/<modelId>/model.glb`（建议启用 Draco 或纹理压缩，控制体积在数 MB 内以保证首屏秒开；内置示例 `gropius_house/model.glb` 约 735 KB）。
2. **编写 `viewer.json`**：参考 [viewer.json](../ruoyi-frontend/public/building-models/gropius_house/viewer.json) 创建 `ruoyi-frontend/public/building-models/<modelId>/viewer.json`，调整 `layers`、`zones`、标牌坐标 `pins[].position` 及 `displayModes[].camera` 视角参数。
3. **注册模型与项目绑定**：编辑 [registry.json](../ruoyi-frontend/public/building-models/registry.json)，在 `models` 中添加 `<modelId>` 资源路径，并在 `bindings` 中新增绑定项（生产环境建议优先配置 `match.projectId` 精确锁定项目 ID）。
4. **确认目标项目坐标**：在 `项目与前期管理 → 项目管理` 或首页右侧抽屉中确保目标项目已填写有效 `WGS-84` 经纬度（未定位项目不会在地图上挂载 3D 模型）。
5. **刷新验证**：由于前端请求 `registry.json` 与 `viewer.json` 时强制使用 `cache: 'no-cache'`，保存后直接刷新浏览器进入 `/home`（生产环境同步静态文件至 Nginx 静态目录即可），无需重新构建或修改代码。

### 3.6 双引擎地图实景渲染与状态双向同步机制

- **高德 3D 懒挂载机制（[AmapBuildingLayer.js](../ruoyi-frontend/src/gis/amap/AmapBuildingLayer.js)）**：当地图缩放 `< minAmapZoom`（默认 15）时不创建额外 WebGL2 上下文；拉近至 `>= 15` 时懒挂载透明 `<canvas>`（`overlay-canvas` 模式，`z-index: 105`，`pointer-events: none` 保持地图原生拖拽手感），每帧同步 `WGS-84 → GCJ-02` 锚点及高德相机矩阵，同时隐藏 `Site_` 场地网格；支持 `pickAtPixel` 射线拾取。
- **Three.js 实景图层（[ModelLayer.js](../ruoyi-frontend/src/gis/layers/ModelLayer.js)）**：在视距 `<= maxThreeDistanceKm`（默认 3 km）时激活，将模型定位至对应 ENU（东-北-天）米制局部坐标并叠加 `offsetEastM` / `offsetNorthM` / `headingDeg`。
- **实时双向同步**：无论是在独立 3D 查看器中修改区域状态，还是点击“恢复默认状态”，`buildingModelStore` 都会立即更新状态字典并通知 `AmapBuildingLayer` / `ModelLayer` 刷新地图上该 3D 建筑的高亮围挡与呼吸效果，实现“微观调态、宏观实时同步”。

---

## 四、 全域地图首页使用手册（业务用户操作指南）

### 4.1 沉浸式导航与顶部功能区

1. **登录默认入口**：具备 `loadsim:home:view` 权限的用户登录后自动进入 `/home` 全域 GIS 地图首页（无权限用户自动跳转首个有权限的工作台路由）。
2. **沉浸式菜单与工作台切换**：
   - 点击左上角 **`菜单`** 按钮：展开侧滑导航抽屉（可跳转各业务中心页面，底部含当前用户、修改密码、退出登录）。
   - 点击右上角 **`进入工作台`**（若之前访问过其他业务页则显示 **`返回工作台`**）：一键进入具体业务表单页；在工作台页面顶部也可随时点击返回 GIS 首页。
   - **大屏顶栏**（可由管理员配置显隐）：展示系统主/副标题、数据自动同步倒计时徽章、实时电子时钟及 **`全屏 / 退出全屏`** 按钮。

### 4.2 地图操控与键盘快捷键速查

| 操作方式 | 高德 3D 引擎 | Three.js 引擎 | 说明 |
| :--- | :--- | :--- | :--- |
| **左键拖拽** | 平移地图 | 平移地表 | 拖动查看全国各省市区域 |
| **右键拖拽** | 旋转航向 / 俯仰角 | 旋转航向 / 俯仰角 | 高德同时支持 **`Ctrl + 左键拖拽`** |
| **鼠标滚轮** | 缩放层级 | 缩放视距 | 放大至近景（`Z >= 15` 或视距 `<= 3km`）自动浮现 3D 建筑实景模型 |
| **双击省域** | — | 省域下钻 | 在全国视角下双击目标省份可直接下钻查看省内地市分布 |
| **右侧导航条** | 通用 | 通用 | 自上而下依次为：`指北复位`、`3D / 2D` 俯仰一键切换、`放大 (+)`、`缩小 (−)`、`适配当前筛选项目视野`、`重置初始视角`、`浏览器全屏` |
| **右下读数胶囊** | 实时刷新 | 实时刷新 | 显示当前视野中心 `WGS-84` 经纬度、缩放级别 `Z` 与俯仰角 `P°`（屏幕宽度 `<= 900px` 或移动端自动隐藏） |
| **`ESC` 快捷键** | 全局三级优先级 | 全局三级优先级 | **按一次按以下优先级依次退出**：① 关闭已打开的 `3D 建筑分层` 全屏查看器 → ② 取消正在进行的 `3D 地图点击落点` 选点模式 → ③ 退出浏览器全屏状态 |

### 4.3 KPI 指标栏、3D 维度切换与省域下钻

1. **左上 KPI 指标栏**：
   - 最多支持 6 张卡片：`项目总数`（含 `已定位` 与可点击的 **`未定位 N`** 预警标签）、`光伏总装机`、`储能与年发电`、`年总用电负荷`、`年总节费收益`、`收资与质量健康`。
   - 点击 `未定位 N` 会立即将右侧项目抽屉切换至“未定位”标签页，方便集中补录坐标。
   - 当进入某省份下钻视图时，所有 KPI 指标均实时按**当前选中省份内的项目**重新聚合统计。
2. **三维指标胶囊切换**：
   - 支持在 5 种三维视觉表达间一键切换：**`点位聚合`**、**`光伏装机`**（kWp）、**`储能容量`**（kWh）、**`年用电量`**（MWh）、**`年节费收益`**（万元）；切换为后四种数值指标时，地图上对应项目位置将升起 3D 统计柱体与数值悬浮标牌。
3. **左下省域 / 地市分布面板与图例**：
   - 默认展示项目数 Top N（默认 Top 5）省份排名柱状图，以及行业场景配色图例：
     - **蓝色**：综合 / 工商业 / 办公 / 北方电采暖；
     - **琥珀色**：学校 / 园区；
     - **翠绿色**：医院 24h。
   - 点击列表中的任意省份，地图飞往该省并出现面包屑胶囊 **`全国 / XX省 ×`**，左下角列表切换为该省内**地市分布**；点击地市继续聚焦定位；点击面包屑 `×` 或面板顶部“返回全国”退出下钻。

### 4.4 右侧项目抽屉检索与 3D 地图直接点击落点

1. **检索与状态筛选**：
   - 右侧抽屉支持一键折叠/展开；顶部输入框支持按**项目名称、项目编码、省/市/区县、详细地址**模糊搜索；
   - 5 个快捷状态页签：**`全部`**、**`光储`**、**`光伏`**、**`待重算`**（存在过期下游结果的预警项目）、**`未定位`**。
2. **未定位项目补录与“3D 地图直接落点”操作步骤**：
   - 对具备 `loadsim:project:edit` 权限的用户，未定位项目行内会显示 **`补录坐标`** 按钮（已定位项目也可在详情弹窗点击 **`改位置`**）。
   - 点击后打开定位维护弹窗（可传统输入经纬度/使用地图选点）；如需在当前 3D 大屏直接选点，请点击弹窗左下角 **`在 3D 地图上点击落点`**：
     1. 弹窗临时隐藏，视口顶部出现蓝色提示横幅：“请在 3D 地图上点击「xxx」的实际位置（按 ESC 取消）”，鼠标变为十字准星；
     2. 在 3D 地图上直接**左键点击**目标建筑物或地块位置（若为高德引擎会自动将点击处的 `GCJ-02` 坐标高精度反算为标准 `WGS-84` 坐标回填）；
     3. 弹窗重新弹出并已填入拾取的经纬度与地理描述，核对无误后点击 **`保存定位并飞往`**，系统写入数据库并立即将镜头飞往该新落点。
     4. 如需放弃选点，按 `ESC` 键或点击横幅上的 `返回弹窗` 即可恢复。

### 4.5 项目详情悬浮弹窗与多终端自适应

点击地图点位（非聚合状态）或右侧抽屉项目卡片后，地图上方弹出项目详情悬浮卡（点击聚合气泡则自动放大散开该组点位）：
- **基本信息与告警标签**：显示项目名称、行政区划、`WGS-84` 坐标、电压等级（如 `10kV`）、场景类型、`光储联动` / `屋顶光伏` / `待重算` 标签；若存在数据质量异常，会显示可点击的 **`质量异常 N`** 红色按钮，点击直接携带当前项目跳转 `/loadsim/data-quality`。
- **收资与业务数据摘要**：收资完成度进度条、`负荷批次 / 聚合天数 / 8760模拟` 统计格、`光伏装机 / 储能容量 / 年节约` 指标条。
- **模块快捷直达胶囊**：展示当前用户有权限且管理员已启用的快捷入口（最多 7 项：`收资表`、`8760模拟`、`屋顶光伏`、`光储测算`、`综合汇总`、`数据质量`、`组态画布`），点击后**自动选中该项目并直达目标模块**。
- **底部主操作栏**：
  - **`进入工作台`**：切换到该项目最常使用的工作台页面（同时更新项目上下文）；
  - **`3D 建筑分层`**（仅当该项目绑定了 3D 模型时出现）：立即飞入建筑视角并打开全屏 3D 分层查看器；
  - **`拉近`**：平滑飞行聚焦到该项目（若绑定了 3D 模型且 `zoomButtonUsesFocus: true`，将按最佳 `pitch=60°` 近景展示 3D 建筑）；
  - **`改位置`**：有编辑权限时可修改项目经纬度坐标。
- **自适应响应式规则**：
  - `<= 1024px`：自动隐藏左下省域面板，保证核心地图画布空间；
  - `<= 992px`：右侧项目抽屉转为底部可拖拽/折叠面板；
  - `<= 768px`：项目详情弹窗转为底部固定卡片，自动清理拥挤叠加控件。

---

## 五、 3D 建筑分层与修缮管理使用手册（业务用户操作指南）

### 5.1 进入 3D 建筑分层查看器的两种方式

当前系统已内置 **`格罗皮乌斯故居`（`gropius_house`）** 完整双层分层模型示例，默认绑定名为 **`测试`**（已设置有效经纬度）的项目：

- **方式一（弹窗按钮进入）**：在首页抽屉或地图中选中已绑定 3D 模型的项目（如 `测试`），在详情悬浮卡底部点击绿色高亮按钮 **`3D 建筑分层`**。
- **方式二（地图实景直接点击进入）**：点击项目卡片的 **`拉近`** 按钮（或手动滚轮将地图放大至 `Z >= 15` / 视距 `<= 3km` 近景），地图地表上出现立体建筑模型后，**直接鼠标左键点击地图上的 3D 建筑模型**即可触发进入。

> [!TIP]
> 两种方式在打开全屏查看器前，默认都会执行约 **650ms** 的地图聚焦飞入过渡（`flyBeforeOpenMs`），随后平滑叠放全屏 BIM 3D 交互界面。按 **`ESC`** 键或点击左上角 **`← 返回全域地图`** 随时退出。

### 5.2 全屏查看器四大功能分区导览

1. **左上角 HUD 标题与重点状态横幅**：
   - **`← 返回全域地图`** 按钮与当前项目名称、`ID` 徽章；
   - **`BIM 3D`** 标题、建筑名称及项目实时 `WGS-84` 坐标；
   - **动态重点状态横幅**：当全楼所有区域均为 `正常使用` 时显示绿色正常横幅；当任意区域处于 `修缮中`、`巡检中` 或 `封闭停用` 时，自动切换为琥珀色脉冲横幅并汇总提示（例如：“重点状态标注：主楼梯间 (修缮中)”）。
2. **中央 3D 交互场景**：
   - **鼠标操作**：**左键拖拽**绕建筑 360° 轨道旋转；**右键拖拽**平移视野；**滚轮**自由推拉缩放。
   - **3D 空间可点击楼层标牌**：建筑左侧悬浮阶梯式标牌 **`1F 一层`**、**`2F 二层`**、**`RF 屋顶层`**，点击直接切换至对应单层隔离视图或分层展开视图。
   - **3D 空间可点击区域标牌**：各功能区上方悬浮对应标签，点击即可在右侧面板选中该区域；跨楼层区域（如 `主楼梯间`）会在**合拢态**自动合并为屋顶顶部 `[!] 核心楼梯间` 标牌，在**展开态**自动拆分为 `[!] 1F 主楼梯间` 与 `[!] 2F 楼梯间`。
3. **右侧「建筑分层与修缮管理」控制面板**（右上角支持 **`收起 / 展开`**，屏幕 `<= 1100px` 自动收窄）：
   - **① 楼层与环境可见性**：独立勾选 **`屋顶层 RF`**、**`二层 2F`**、**`一层 1F`**、**`场地环境`** 复选框，快速透视内部结构；勾选/取消 **`显示 3D 状态标注与高亮围挡`** 控制区域体块、自发光线框、施工锥桶及 3D 标牌总显隐。
   - **② 区域状态设置**：通过下拉框或点击下方总览列表选定目标区域（内置示例包含 `主楼梯间 (1F+2F)`、`1F 起居餐厅`、`1F 书房`、`2F 主卧`、`2F 西侧露台`），点击 4 色状态按钮一键切换：
     - **`修缮中`**（琥珀橙 `#f59e0b`，亮起半透明体块、自发光围挡、警示道具及动态呼吸脉冲）；
     - **`巡检中`**（天蓝 `#38bdf8`，高亮体块与边框）；
     - **`封闭停用`**（警戒红 `#ef4444`，红色高亮与围挡警示）；
     - **`正常使用`**（翡翠绿 `#22c55e`，关闭告警体块/线框与道具，恢复正常建筑原貌）。
   - **③ 全楼区域状态总览**：一览所有区域的最新状态胶囊，点击任意行可快速切换当前待编辑区域。
   - **④ 视角与重置操作**：
     - **`重置当前视角`**：当您自由旋转缩放后找不到建筑时，点击平滑飞回当前展示模式（合拢/展开/1F/2F）的最佳预设机位；
     - **`恢复默认状态`**：清除当前项目在本地存储中的所有区域状态修改，一键还原至 `viewer.json` 定义的出厂状态（默认仅 `主楼梯间` 为 `修缮中`）。
4. **底部控制坞（Explode Dock）**：
   - **4 种展示模式按钮**：
     - **`完整合拢`**：间距 0%，显示完整建筑与屋顶合拢外观；
     - **`分层展开`**（默认进入模式）：间距 100%，屋顶与二层自动平稳升空，清晰透视各层室内空间与跨层楼梯；
     - **`仅看一层 1F`**：自动隐藏屋顶层与二层（及二层高亮网格），切换俯视近景视角专心查看一层平面；
     - **`仅看二层 2F`**：自动隐藏屋顶层、一层与场地环境，切换专属俯视视角查看二层平面。
   - **`自动分合 / 暂停分合`**：开启或暂停建筑楼层的往复平滑呼吸式拆解动画（适合大屏汇报自动演示）。
   - **`分层间距 (0%–100%)` 滑块**：拖动自由停留在任意爆炸间距；若当前处于 `仅看一层 1F` 或 `仅看二层 2F` 隔离模式下拖动滑块，系统将自动恢复全部楼层显示以便平稳过渡。

> [!IMPORTANT]
> 在右侧面板调整任意区域状态或点击“恢复默认状态”后，无需额外保存按钮：**数据即时保存在浏览器本地，并且当你退出返回全域地图时，首页地图上的对应 3D 建筑实景模型已同步完成颜色与脉冲效果更新**。

---

## 六、 运维管理：全域 GIS 大屏与底图配置手册（管理员指南）

管理员进入左侧工作台 **`运维管理 → 地图管理`**（路由 `/ops/map-manage`），需具备 `ops:map:view`（查看）或 `ops:map:edit`（保存与清缓存）权限。页面提供 3 个配置页签：

### 6.1 页签一：全域 GIS 大屏配置

对应 [GisScreenConfigForm.vue](../ruoyi-frontend/src/components/GisScreenConfigForm.vue)，保存后通过 `PUT /api/ops/map/gis-home` 立即对所有用户首页生效（无需重启服务），支持随时点击“恢复默认配置”还原出厂状态：

| 折叠配置组 | 可配置核心参数与默认值 | 运维说明与建议 |
| :--- | :--- | :--- |
| **一、顶栏与汇报品牌** | `大屏顶栏显示`（默认 `BIG_SCREEN_ONLY` 仅全屏大屏显示，可选 `ALWAYS` / `NEVER`）、`主标题`（默认“全域综合能源数字孪生驾驶舱”）、`副标题`、`显示实时时钟` | 大屏汇报投屏时建议选 `ALWAYS`；日常业务高频切换可保持 `BIG_SCREEN_ONLY` 以增大地图视口 |
| **二、地图底图、视角与图层** | `底图样式`（高德 4 项 / 天地图 3 项 / 离线底图，默认 `amap_darkblue`）、`默认指标视图`（默认 `MARKER`）、`地图 3D 俯仰角`（0~75°，默认 `48°`）、`初始自动适配项目`（默认开启）、`固定中心经纬度/视距`、`默认聚焦省份`、`6 项图层开关`（空间聚合 / 项目名称标注 / 树流光飞线 / 中国省界轮廓 / 3D 城市楼块 / 3D 山地地形起伏） | 当关闭“初始自动适配项目”时，可直接点击 **`📍 地图可视化选定视角`**（或在首页编辑态 **`📍 拾取当前地图视角作为默认视角`**）可视化定位中心点与视距，避免手算经纬度 |
| **三、悬浮面板与控件显隐** | `显示左上 KPI 栏` + `KPI 卡片组合`（最多 6 选，默认前 4 项不含年用电与年节费）、`显示维度切换条` + `允许切换维度`、`省域/地市面板`（默认开启，`Top 3~10`，默认 `5`）、`右侧项目抽屉` + `默认收起`、`右侧导航工具条`、`右下经纬度读数` | 面向领导汇报极简展示时，可勾选默认收起抽屉或精简允许切换的指标维度 |
| **四、项目详情弹窗定制** | `基础负荷批次统计`（默认开启）、`光储装机与节费条`（默认开启）、`模块快捷直达按钮`（默认选中 `收资表`、`8760模拟`、`屋顶光伏`、`光储测算`；可选全 7 项，全部取消则仅保留主操作按钮） | 按项目交付阶段控制卡片精简度，减少无用跳转 |
| **五、大屏数据自动刷新** | `自动轮询频率`：`关闭 (0s)`（默认）/ `30s` / `60s` / `120s` / `300s` | 监控大屏常亮场景建议设为 `60s` 或 `120s`（浏览器标签页隐藏时自动暂停轮询） |

### 6.2 页签二：高德地图选点与 3D 引擎配置

- 在此配置从高德开放平台申请的 **Web 端 (JS API 2.0) Key** 与 **`securityJsCode` 安全密钥**，并开启启用开关；
- 保存后，**首页全域高德 3D 城市引擎** 与 **项目定位选择器（`ProjectLocationPicker`）** 的在线选点能力同步生效；
- 注意高德 JS API 密钥受高德平台域名白名单与当日配额约束；若未配置或配额超限，系统不会报错阻断，首页将自动平稳降级至天地图或离线底图。

### 6.3 页签三：天地图底图与瓦片缓存

- **密钥配置**：填入天地图 Web 服务密钥（`tk`）并开启启用开关（升级脚本默认已预置一份基础服务配置，生产环境建议替换为项目方专属企业级 `tk`）。
- **连通性测试**：点击测试按钮调用 `POST /api/ops/map/tianditu/test`，验证后端服务器出网访问天地图 WMTS 是否正常（支持不保存先测待填密钥）。
- **缓存统计与清理**：实时展示离线命中、内存 LRU 命中、磁盘命中、磁盘当前占用及上游失败次数；如更换底图来源或遭遇临时异常瓦片，可点击一键清空缓存（`DELETE /api/ops/map/tianditu/cache`）。
- **纯内网/无外网环境使用建议**：可将预抓取的标准 XYZ 瓦片目录（按图层/缩放/列/行组织）挂载到后端参数 `loadsim.gis.tile-offline-dir`（默认 `./data/gis-tile-offline`），即可在不通互联网的内网机房实现毫秒级高清影像底图渲染。

---

## 七、 自动化测试与验证命令

仓库针对全域 GIS 首页与 3D 建筑分层模块提供了独立的前后端自动化测试套件：

### 7.1 前端单元测试（Node 原生 `--test` 运行器）

在仓库根目录执行：

```bash
node --test \
  ruoyi-frontend/src/gis/__tests__/buildingModel.test.mjs \
  ruoyi-frontend/src/gis/__tests__/amap3d.test.mjs \
  ruoyi-frontend/src/gis/__tests__/gisCore.test.mjs \
  ruoyi-frontend/src/utils/__tests__/mapConfigUtils.test.mjs \
  ruoyi-frontend/src/utils/__tests__/projectLocationUtils.test.mjs
```

覆盖核心验证范围：
- `buildingModel.test.mjs`：注册表与 `viewer.json` 默认值合并、4 级项目匹配规则、跨楼层标牌合拢/展开/单层隔离显隐、爆炸间距计算及本地状态存储键隔离；
- `amap3d.test.mjs` / `gisCore.test.mjs`：`WGS-84 ↔ GCJ-02` 坐标转换精度、高德与天地图底图三级降级逻辑、天地图代理 URL 构造；
- `mapConfigUtils.test.mjs` / `projectLocationUtils.test.mjs`：大屏配置边界钳制与经纬度校验格式化。

### 7.2 后端集成测试（JUnit 5 + H2）

包含 [HomeOverviewIntegrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/HomeOverviewIntegrationTest.java) 与 [MapConfigIntegrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/MapConfigIntegrationTest.java)，可验证首页概览聚合口径、权限控制、`GIS_HOME` 大屏配置存取及天地图代理缓存逻辑（需按 [DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md) 配置测试 License 环境变量运行）。

---

## 八、 常见问题排查（FAQ）

| 现象 | 常见原因 | 排查与解决方法 |
| :--- | :--- | :--- |
| **首页显示的是离线政区轮廓，而不是高德 3D 或天地图** | 1. 运维管理中未开启高德/天地图或 Key 失效；<br/>2. 后端服务器无法出网且未挂载离线瓦片包；<br/>3. 账号选用了 `offline` 底图模式 | ① 检查 `/ops/map-manage` 中高德 Key 与天地图密钥启用状态并执行天地图“连通性测试”；<br/>② 查看接口 `/api/ops/map/tiles/tdt/...` 返回状态与 `X-Tile-Cache` 头；<br/>③ 在“全域 GIS 大屏配置”中将底图样式调整为 `amap_darkblue` 或 `satellite` |
| **某些项目在地图上看不到** | 该项目属于 `GROUP` 文件夹节点，或尚未配置有效 `WGS-84` 经纬度 | 在首页左上 KPI 栏点击 **`未定位 N`** 或在右侧抽屉切到 **`未定位`** 标签，点击 **`补录坐标`**，使用 **`在 3D 地图上点击落点`** 快速定位保存 |
| **选中项目后，弹窗里没有出现「3D 建筑分层」按钮** | 1. `registry.json` 中全局 `enabled` 或对应 `binding.enabled` 为 `false`；<br/>2. 项目名称/ID 与 `match` 规则不匹配（注意配置了 `projectId` 时不会按名称匹配）；<br/>3. 项目尚未设置经纬度或属于分组节点 | ① 核对 [registry.json](../ruoyi-frontend/public/building-models/registry.json) 中 `bindings[].match` 与当前项目 `projectId` / `projectCode` / `projectName`（注意名称精确匹配，如 `"测试"` 不匹配 `"测试1"`）；<br/>② 确保项目已定位且为 `PROJECT` 节点 |
| **放大地图后依然看不到 3D 建筑模型，或点击 3D 建筑没反应** | 1. 缩放未达阈值（高德需 `zoom >= 15`，Three.js 需视距 `<= 3km`）；<br/>2. `.glb` 路径 404 或模型尺度/偏航/高度偏移过大；<br/>3. `entry.clickModelToOpen` 设为 `false` | ① 点击项目弹窗 **`拉近`** 按钮直接飞入推荐近景；<br/>② 打开浏览器开发者工具 Network 面板确认 `registry.json`、`viewer.json` 与 `model.glb` 均返回 `200`；<br/>③ 若建筑悬浮或沉入地下，在 `bindings[].map` 中微调 `altitudeOffsetM`、`scale` 与 `offsetEastM`/`offsetNorthM` |
| **进入 3D 查看器报错“模型加载失败”，或无玻璃透明/无高亮效果** | 1. `model.glb` 损坏或路径配置错误；<br/>2. 建模时未按规范命名材质与网格（如缺少 `Mat_Glass`、`Zone_Vol_<id>_`、`CTRL_*`） | ① 检查 `viewerConfigUrl` 与 `glbUrl` 是否可正常访问；<br/>② 用 Blender 打开 `.glb` 对照第 3.4 节检查控制器 `CTRL_*`、高亮网格 `Zone_Vol_<id>_*` / `Zone_Wire_<id>_*` 与材质名 `Mat_Glass` 是否与 `viewer.json` 一致 |
| **修改区域“修缮中”状态后，换另一台电脑看又变回默认** | 当前 `zoneStatusPersistence` 默认模式为 `"local"`（存储在当前浏览器 `localStorage` 中，不跨设备/浏览器同步） | 属当前架构设计特性；如需多端协同持久化，后续可扩展后端持久化存储接口并在 `buildingModelStore.js` 中对接 |
| **开启「3D 山地地形起伏」后，六棱柱和弧线飞线样式变平了** | 高德引擎限制下，开启地形高程起伏时 Loca 立体墙/弧线会自动回退为标准柱标与贴地折线 | 属预期保护行为；若大屏展示追求酷炫立体六棱柱与弧线脉冲飞线，建议在“全域 GIS 大屏配置”中关闭“3D 山地地形起伏” |
| **低配办公机或远程桌面进入首页 / 3D 查看器卡顿或黑屏** | 浏览器未开启硬件 WebGL 加速，或同时开启了 3D 城市楼块/地形与高频率刷新 | ① 在浏览器设置中开启硬件加速（确保支持 WebGL2）；<br/>② 在 `/ops/map-manage` 适当关闭 `3D 城市建筑楼块` 与 `3D 山地地形起伏`，并将自动刷新设为 `关闭` 或拉长周期 |
