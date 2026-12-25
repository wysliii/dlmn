# 综合能源负荷模拟与光储荷评估系统 — 移动端（H5 / 微信小程序 / App）总体架构与详细设计说明书

| 项 | 内容 |
| :--- | :--- |
| 文档版本 | v1.0（2026-12-25 架构确认定稿版） |
| 平台基线 | `RuoYi-LoadSim v3.8.8`（Spring Boot 3.5.16 / JDK 21 / MyBatis-Plus 3.5.19 / Vue 3.5 / Vite 6 / Pinia 2.3） |
| 文档状态 | **【规划设计】** — 已完成架构与范围确认，尚未编码落地 |
| 跨端方案 | `uni-app`（Vue 3 + Vite + Pinia）+ `wot-design-uni`，一套代码编译 **H5 + 微信小程序 + Android/iOS App** |
| 部署基准 | 公网 HTTPS 统一部署（复用现有 Nginx 443 SSL、Spring Boot 后端、MySQL 8.0、Redis 与附件持久化卷） |
| 视觉基准 | 继承 [`.stitch/DESIGN.md`](../.stitch/DESIGN.md)「旗舰深蓝工业智控规范」，并做户外强光与单手触控校准 |

> [!NOTE]
> **文档状态声明**：本文档是移动端（H5、微信小程序、App）正式规划设计说明书。当前仓库中已落地的仅包含 PC 工程内原有的 [StreetlightFieldMobileView.vue](../ruoyi-frontend/src/views/loadsim/streetlight/StreetlightFieldMobileView.vue)、[PublicSurveyFillView.vue](../ruoyi-frontend/src/views/loadsim/PublicSurveyFillView.vue) 及窄屏样式表 [mobile-responsive.css](../ruoyi-frontend/src/styles/mobile-responsive.css)；本文规划的 `packages/shared-utils/`、`ruoyi-mobile/`、`MobileReportController`、Token 续期及 Nginx `/m/` 托管均尚未编码落地。

> **配套文档导航**：
> - 系统总体架构与运行逻辑说明书：[SYSTEM_ARCHITECTURE_AND_LOGIC.md](./SYSTEM_ARCHITECTURE_AND_LOGIC.md)
> - 市政路灯前期普查建档与二期智慧照明手册：[STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md](./STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md)
> - 收资资料 AI 智能抽取预填与逻辑矛盾校验手册：[AI_SURVEY_EXTRACT_GUIDE.md](./AI_SURVEY_EXTRACT_GUIDE.md)
> - 【规划设计】平台 AI 四阶段演进路线与 MCP / Agent 架构：[AI_MCP_AND_AGENT_DESIGN.md](./AI_MCP_AND_AGENT_DESIGN.md)
> - 【规划设计】供暖设计热负荷计算器详细设计说明书：[HEAT_LOAD_CALC_DESIGN.md](./HEAT_LOAD_CALC_DESIGN.md)
> - 生产级部署、容器编排与运维指南：[DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md)
> - 商业软件授权（License）部署与使用指南：[LICENSE_DEPLOYMENT_AND_USAGE.md](./LICENSE_DEPLOYMENT_AND_USAGE.md)
> - 旗舰深蓝工业智控设计系统规范：[.stitch/DESIGN.md](../.stitch/DESIGN.md)

### 已确认核心架构决策清单（`D1` ~ `D4`）

| 编号 | 决策主题 | 已确认结论 | 影响范围 |
| :---: | :--- | :--- | :--- |
| **`D1`** | **跨端技术路线** | 采用 **`uni-app`（Vue 3 + Vite + Pinia）** 一套代码同时覆盖 **H5 + 微信小程序 + Android/iOS App**，并抽取 `packages/shared-utils/` 共享纯计算与字典逻辑 | 工程目录、分包策略、5 大平台抽象层 |
| **`D2`** | **部署网络模式** | 以 **公网 HTTPS 统一部署** 为主（兼容微信 H5 GPS 定位、微信小程序合法域名与公网 App API 访问）；App 端仍预留可选“企业服务器地址”高级设置以备未来私有化扩展 | Nginx 443 SSL、CORS、小程序域名与隐私审核 |
| **`D3`** | **页面裁剪范围** | 按业务刚需聚焦 **P0（10 个核心移动模块）** 与 **P1（4 项二期轻功能）**；重型工程建模、仿真参数矩阵、组态/3D 编辑、AI/运维/系统后台坚决保留 PC 端（移动端仅通过「项目评估成果报告中心」只读呈现核心结论） | 全站 38 个实际视图路由全量映射与 `MobileReportController` |
| **`D4`** | **现有外链去留** | 将现有 `/survey-share/:token` 与 `/streetlight-share/:token` **统一迁入 `ruoyi-mobile/` 工程维护**，通过 Nginx / 入口路由对已印刷老二维码做 100% 无缝兼容，杜绝两套采集代码并行维护 | 分享弹窗生成规则、Nginx 重定向、H5 构建部署 |

---

## 一、 总体定位、三端分工与系统架构拓扑

### 1.1 四项核心设计原则

1. **移动刚需重构，而非 PC 页面镜像**：聚焦 **「外业高频采集（路灯/收资/AI 拍单）+ 现场即时汇报（工作台/成果报告）+ 业主与外包免登录协同」** 三大场景，坚决剔除桌面重型表单、多表 CSV 清洗与 CAD/3D 编辑。
2. **复用 90%+ 既有后端底座与安全边界**：不新建独立移动端后端微服务，直接复用现有 Spring Boot 3.5 的 JWT + `pwd_ver` 强制下线、RBAC 功能权限、单子项目 `data_scope`、SHA-256 防篡改操作审计、RSA-3072 License 商业授权与 `LOADSIM_UPLOAD_DIR` 安全附件存储。
3. **纯计算逻辑与业务口径单一真源**：将 `coordTransform.js`、`streetlightFieldUtils.js`、`surveyFieldOptions.js` 等无 DOM 纯 JS 模块抽至 `packages/shared-utils/`，PC 与移动端共同引用并持续由 `node --test` 单元测试守护，杜绝两端功率/坐标/字典口径漂移。
4. **H5 → 小程序 → App 三阶段渐进交付**：先以 H5（`/m/`）在 3–4 周内完成全部 P0 模块并替代旧外链；再依托公网 HTTPS 快速发布微信小程序（发挥原生地图/相机/转发卡片优势）；最后落地 App（补齐山区无网 4,000+ 杆 SQLite 真离线队列与长期持续定位）。

### 1.2 三端分工与能力对照

| 维度 | H5（`/m/` 独立站点） | 微信小程序 | App（Android 优先 / iOS） |
| :--- | :--- | :--- | :--- |
| **核心定位** | **通用主力入口与免登录外链底座**（扫码即用、浏览器直开） | **公网高频外业与客户/领导转发触达**（微信群卡片直达） | **重度市政路灯外业（4,000+ 杆、山区无网）专属端** |
| **部署与分发** | 同域 Nginx `/m/` 托管，发版即时生效，免审核 | 微信公众平台审核发布（主包 ≤ 2MB，总包 ≤ 20MB） | Android APK 可内部分发/应用商店；iOS 走 TestFlight / App Store |
| **地图与定位** | 高德 JS API 2.0 + 天地图服务端代理降级 + 浏览器 Geolocation | 原生 `<map>` + `wx.getLocation({ type: 'gcj02' })` | 原生高德地图 + 持续高精度 GPS + 无网盲采坐标卡片兜底 |
| **拍照与水印** | `<input capture>` / 相册 + 原生 Canvas 底栏水印压缩 | `wx.chooseMedia` 连拍 + Canvas 2D 底栏水印压缩 | 原生相机连拍 + 高速压图 + 底栏水印 + 本地持久化原图队列 |
| **离线防丢单能力** | `Dexie`（IndexedDB）离线库（受微信内置浏览器清理影响，偶发易失） | `wx.getFileSystemManager()` 本地图片 + 分片元数据队列（单 key ≤ 1MB / 缓存 ≤ 10MB / 文件 ≤ 200MB） | **`plus.sqlite` 真离线关系库 + 持久化本地目录**（断电/强杀永不丢单） |
| **通知与触达** | 浏览器内胶囊提醒 | 微信群卡片分享 + 可选审核结果订阅消息（Phase 2） | 系统级推送 / 后台上传进度提示（Phase 3） |
| **落地优先级** | **Phase 1 首发（MVP）** | **Phase 2 跟进** | **Phase 3 深化** |

### 1.3 系统集成架构拓扑

```mermaid
flowchart LR
    subgraph Clients["移动端三端产物（一套 ruoyi-mobile 源码）"]
        H5["H5 站点 (/m/)\nDexie + 高德2.0 / 天地图代理"]
        MP["微信小程序\nwx本地文件队列 + 原生map"]
        APP["Android / iOS App\nplus.sqlite 真离线 + 原生GPS"]
    end

    subgraph PC["现有桌面端"]
        WEB["ruoyi-frontend (/)\nVue 3 + Element Plus + Three.js"]
    end

    H5 -->|"HTTPS :443 /m/ + /api/"| NGX["Nginx 反向代理网关\n/ 托管 PC dist\n/m/ 托管移动 H5\n旧外链 UA 兼容转发"]
    WEB -->|"HTTPS :443 /"| NGX
    MP -->|"HTTPS :443 /api/"| NGX
    APP -->|"HTTPS :443 /api/"| NGX

    NGX --> BE["现有 ruoyi-backend (Spring Boot 3.5)\nJWT / pwd_ver / RBAC / data_scope / License\n复用 90%+ Controller + 新增报告聚合/续期"]
    BE --> MYSQL[("MySQL 8.0\nry_loadsim")]
    BE --> FILES[("附件持久化卷\nLOADSIM_UPLOAD_DIR")]
    BE --> REDIS[("Redis 6/7\n缓存 / 限流")]
    BE --> AI["AI 智能中心网关\n/api/loadsim/survey/ai/*"]
    BE --> PV["pv-calc-service\npvlib 8760h 物理计算"]
```

---

## 二、 跨端工程结构、分包策略与 5 大平台抽象层

### 2.1 仓库目录规划

在仓库根目录新增 `packages/shared-utils/` 与 `ruoyi-mobile/`，与现有 `ruoyi-frontend/` 保持平级解耦，绝不把 Element Plus / Three.js 等桌面重依赖带入移动端：

```text
d:\zdmk\dlmn\
├── packages/
│   └── shared-utils/                        # 【新增】PC 与移动端共享纯 JS 逻辑层（零 DOM / 零 Vue 依赖）
│       ├── package.json
│       ├── src/
│       │   ├── coordTransform.js            # 迁自 ruoyi-frontend/src/utils/coordTransform.js（WGS-84/GCJ-02/BD-09）
│       │   ├── streetlightFieldUtils.js     # 迁自 ruoyi-frontend/src/utils/streetlightFieldUtils.js（字典/杆号+1/功率口径）
│       │   ├── surveyFieldOptions.js        # 迁自 ruoyi-frontend/src/views/loadsim/survey/surveyFieldOptions.js（选项预设）
│       │   └── formatters.js                # 统一 kW/kWh/万元/百分比/日期等宽格式化工具
│       └── __tests__/                       # 由 node --test 守护（同时回归 PC 与移动端共用口径）
├── ruoyi-frontend/                          # 现有 PC 桌面端（通过相对引用或 Vite alias 消费 shared-utils）
├── ruoyi-mobile/                            # 【新增】uni-app (Vue 3 + Vite + Pinia) 移动端工程
│   ├── package.json                         # 依赖：@dcloudio/uni-*、vue 3、pinia、wot-design-uni、dexie（仅 H5 构建引入）
│   ├── vite.config.js
│   ├── src/
│   │   ├── main.js
│   │   ├── App.vue                          # 启动初始化、Token 续期检查、License 到期状态、老外链路由接管
│   │   ├── manifest.json                    # H5 base='/m/'、微信小程序 appid/权限声明、App 权限/高德插件配置
│   │   ├── pages.json                       # 主包 + 3 个业务分包 + 4 TabBar 声明
│   │   ├── config/
│   │   │   ├── brand.js                     # 与 PC 对齐 SHOW_ENTERPRISE_BRAND 白标开关
│   │   │   └── env.js                       # API Base URL（App 支持运行时从本地存储读取自定义服务器地址）
│   │   ├── styles/
│   │   │   └── theme.scss                   # 继承 .stitch/DESIGN.md 深蓝工业智控设计 Token（wot-design-uni CSS 变量）
│   │   ├── store/                           # authStore / projectStore / offlineStore / appConfigStore
│   │   ├── api/                             # auth.js / home.js / project.js / survey.js / streetlight.js / report.js / license.js
│   │   ├── platform/                        # ★ 5 大端差异适配器（#ifdef H5 / MP-WEIXIN / APP-PLUS）
│   │   │   ├── requestAdapter.js
│   │   │   ├── geoAdapter.js
│   │   │   ├── mapAdapter.vue
│   │   │   ├── mediaAdapter.js
│   │   │   └── offlineStoreAdapter.js
│   │   ├── pages/                           # 【主包 ≤ 2MB】轻量入口与 4 Tab 骨架
│   │   │   ├── login/index.vue              # 登录 / 强制改密 / App 服务器配置入口
│   │   │   ├── workbench/index.vue          # Tab 1：移动工作台
│   │   │   ├── projects/index.vue           # Tab 2：项目树搜索与切换
│   │   │   ├── field-hub/index.vue          # Tab 3：外业采集中心（路灯/收资/同步队列入口）
│   │   │   └── mine/index.vue               # Tab 4：我的（资料/改密/离线总控/授权/版本）
│   │   ├── sub-survey/                      # 【分包 1】项目收资、AI 拍单预填与业主免登录外链
│   │   │   ├── workspace/index.vue          # 内部收资工作台（10 板块进度卡片）
│   │   │   ├── section-form/index.vue       # 单板块移动端表单 + 分类现场拍照
│   │   │   ├── ai-extract/index.vue         # AI 拍单抽取预填 + Diff 勾选确认 + 12 条规则体检清单
│   │   │   └── public-share/index.vue       # 业主免登录收资填报（/survey-share/:token，无 TabBar、绝无 AI 入口）
│   │   ├── sub-streetlight/                 # 【分包 2】路灯极速普查、统计看板与二期轻审核
│   │   │   ├── field/index.vue              # 双模式统一普查（内部账号 + /streetlight-share/:token 扫码免登录）
│   │   │   ├── dashboard/index.vue          # 路灯统计与功率驾驶舱（单项目 & GROUP 分组汇总）
│   │   │   └── audit/index.vue              # [P1] 路灯轻审核与照片抽检
│   │   └── sub-report/                      # 【分包 3】项目工作空间、成果报告、外链海报与 P1 轻功能
│   │       ├── project-detail/index.vue     # 项目详情、4 节点链路状态、GPS 一键回填坐标
│   │       ├── report-center/index.vue      # 评估成果报告中心（4 Tab 只读报告 + 按需图表组件）
│   │       ├── share-manager/index.vue      # 业主收资链接 & 路灯片区二维码海报生成与转发
│   │       ├── scada-view/index.vue         # [P1] 2D SVG 组态只读监看
│   │       ├── calendar-quick/index.vue     # [P1] 寒暑假起止区间快填
│   │       └── ai-assistant/index.vue       # [P1] 移动端 AI 能源问答助手
└── ruoyi-backend/                           # 现有后端（仅新增 1 个报告聚合控制器与轻量续期/版本接口）
```

> 迁移兼容保障：PC 端 `ruoyi-frontend/src/utils/coordTransform.js`、`streetlightFieldUtils.js`、`views/loadsim/survey/surveyFieldOptions.js` 在 Phase 1 抽取时可保留 re-export 薄壳文件，避免一次性大规模改写 PC 端 import 路径，同时确保原有前端单元测试零回归。

### 2.2 微信小程序分包瘦身红线

微信小程序要求 **主包 ≤ 2MB、总包 ≤ 20MB**，严格执行以下拆分规则：

| 包名 | 包含内容 | 体积约束与依赖禁令 |
| :--- | :--- | :--- |
| **主包 `pages/`** | 登录/改密、工作台、项目树、外业入口、我的 | **目标 ≤ 1.2MB**；严禁引入图表库（uCharts/ECharts）、二维码生成库、地图聚合库（Supercluster）、`dexie` |
| **分包 `sub-survey/`** | 现场收资 10 板块、AI 拍单预填与 Diff、业主免登录外链 | **目标 ≤ 1.5MB**；按需加载表单与图片选择组件 |
| **分包 `sub-streetlight/`** | 路灯现场极速普查、路灯统计与功率看板、二期轻审核 | **目标 ≤ 2.0MB**；独立承载 `supercluster`（如 H5 需用）与按需裁剪图表组件 |
| **分包 `sub-report/`** | 项目详情+GPS、成果报告中心、外链海报管理、P1 轻视图 | **目标 ≤ 2.0MB**；仅在此分包引入按需图表库（仅柱状/折线/环形图）与二维码绘制库；**严禁引入 `three`** |

### 2.3 五大平台抽象层（`src/platform/`）

全部端差异通过 `#ifdef H5` / `#ifdef MP-WEIXIN` / `#ifdef APP-PLUS` 隔离在 `src/platform/` 下，业务页面禁止散落平台判定代码：

| 适配器 | 统一契约职责 | H5 实现 | 微信小程序实现 | App（Android/iOS）实现 |
| :--- | :--- | :--- | :--- | :--- |
| **`requestAdapter.js`** | 鉴权 `http` 与免登录 `publicHttp` 双实例、JWT 注入、`401` 静默续期、`multipart` 上传、Blob/临时文件下载 | `uni.request` / `fetch`（支持 `FormData` 与 `Authorization`）；同域 `/api` | `uni.request` + `uni.uploadFile`（公网 HTTPS 合法域名）；并发上传队列限流 | `uni.request` + `uni.uploadFile`；动态读取 `appConfigStore.serverBaseUrl` |
| **`geoAdapter.js`** | `getCurrentPosition()` 统一返回 **`{ lng, lat, accuracy, source: 'wgs84' }`** | 高德定位 / `navigator.geolocation`；强制要求 HTTPS，失败降级提示 | `wx.getLocation({ type: 'gcj02', isHighAccuracy: true })` → **经 `gcj02ToWgs84()` 转换后返回** | `uni.getLocation({ type: 'wgs84', geocode: false })` 或高德原生 SDK（若返回 `gcj02` 则统一反解为 `wgs84`） |
| **`mapAdapter.vue`** | 统一点位渲染、中心准星拾取、飞图定位、外部地图导航 `openNavigation()` | 高德 JS API 2.0 + `SysMapConfig` 运行态配置 + 天地图代理瓦片降级 | 原生 `<map>` 组件（`markers` 传入经 `wgs84ToGcj02()` 转换的坐标）+ `wx.openLocation` 调起导航 | 原生高德地图组件 / 离线无网自动切换「盲采坐标卡片」（标记 `need_map_fix = 1`） |
| **`mediaAdapter.js`** | `captureAndWatermark(meta)` 拍照/选图 → **长边 1280px、JPEG 0.78（~250–450KB）** → 底部深色无遮挡信息条水印 | `<input type="file" capture>` + HTML5 Canvas（对齐现有 `streetlightPhotoUtils.js`） | `wx.chooseMedia` + Offscreen/Canvas 2D 绘制水印并导出临时路径 | 原生相机 + Canvas/原生压缩并持久化写入 App 文档目录 |
| **`offlineStoreAdapter.js`** | 统一 CRUD + 幂等同步队列：`putCabinet/putRoad/putPole/putPhoto`、`getPendingQueue()`、`markSynced()` | **`Dexie`（IndexedDB）** 存结构化记录与压缩 Blob（沿用既有 schema 设计） | `wx.getFileSystemManager()` 持久化压缩 JPEG（上限 200MB 空间内可控清理）+ `uni.setStorage` 分片 JSON 元数据队列（严守单 key ≤ 1MB、总缓存 ≤ 10MB） | **`plus.sqlite` 关系型离线库** + App 私有目录持久化照片文件（支持 4,000+ 杆离线零丢失） |

> [!IMPORTANT]
> **坐标系硬红线（全端强制）**：
> - 数据库与后端 REST API 唯一存储与接收 **`WGS-84`** 经纬度；
> - 高德地图与微信小程序 `wx.getLocation({ type: 'gcj02' })` 输出/消费均为 **`GCJ-02`**；
> - 所有定位写入与表单提交前**必须**通过 `packages/shared-utils` 的 `gcj02ToWgs84()` 归一化；地图打点展示时再通过 `wgs84ToGcj02()` 渲染，严禁把火星坐标直接落库。

> [!TIP]
> **离线幂等同步顺序与防冲突**：所有端同步队列恢复网络后均严格按 **`sl_cabinet`（配电箱）→ `sl_road`（路段模板）→ `sl_pole`（灯杆点位）→ `sl_survey_file`（照片文件）** 四级拓扑顺序分批提交至现有 `/sync-batch` 或 `/sync` 端点；每条记录携带客户端生成唯一 `client_uuid`（照片携带 `file_uuid`），支持弱网断线安全重试且不产生重复数据。

---

## 三、 全站 38 个视图路由移动端裁剪矩阵

对照 [ruoyi-frontend/src/router/index.js](../ruoyi-frontend/src/router/index.js) 与 [ruoyi-frontend/src/router/aiRoutes.js](../ruoyi-frontend/src/router/aiRoutes.js) 全部 **38 个实际视图路由**（另加 `/` 重定向共 39 条路由定义），按「现场移动价值 × 小屏操作可行性」全量映射如下，零遗漏：

> 口径说明：8 个既有路由直接重构/迁入 P0 移动页；3 个既有路由在 P1 提供轻量化移动模式（重编辑态仍留 PC）；其余 27 个路由归入 P2 编辑/后台层——其中 9 个工程测算与汇总页的**只读结论**被聚合进 P0「项目评估成果报告中心」，其余 18 个纯后台/数据清洗/策略编辑页完全保留 PC 端。

### 3.1 P0 必做：10 个核心移动模块（Phase 1 首发）

| 模块 # | 移动端核心模块 | 对应既有路由 / 来源 | 移动端重构策略 | 适用角色 |
| :---: | :--- | :--- | :--- | :--- |
| **1** | **登录 / 安全改密 / 服务器配置** | `/login` | 适配 `mustChangePwd` 强制首次改密与 `passwordRuleHint`；App 端增加高级「企业服务器地址配置」；Phase 2 支持微信 `openid` 快捷绑定 | 全员 |
| **2** | **移动工作台（轻量总览）** | `/home`（重构） | **剔除 Three.js 3D 建筑渲染**；改为全域 KPI 指标条 + 轻量 2D 地图/省市清单双视图 + 预警摘要（待重算/数据异常）+ 高频入口 + License 到期横幅 | 管理层 / 项目经理 / 工程师 |
| **3** | **项目树浏览与 GPS 落点** | `/loadsim/project-manage`（精简） | 树形搜索切换当前项目、进入项目工作空间、查看 4 节点链路状态（含 `stale_flag` 提醒）、**手机 GPS 一键回填项目 `WGS-84` 经纬度**（裁剪拖拽改树与分组批量共享下发） | 项目经理 / 工程师 |
| **4** | **现场收资工作台 + AI 拍单预填** | `/project/survey`（重构） | 10 板块卡片导航 → 逐板块移动表单 + 现场分类拍照传图；**直连既有 `/api/loadsim/survey/ai/*`**：现场拍电费单/设备铭牌 → 手机端勾选 Diff 预填 → 查看 12 条规则体检缺项与业主补数清单 | 现场勘察工程师 |
| **5** | **业主免登录收资填报** | `/survey-share/:token`（迁入 `D4`） | 迁入 `sub-survey/public-share`，无 TabBar；分板块填报、1 秒防抖自动保存、拍照上传附件、一键提交完成；**严禁挂载任何 AI 入口** | 业主方（免登录） |
| **6** | **路灯现场极速普查（双模式）** | `/streetlight-share/:token`<br/>`/m/streetlight-field`（迁入 `D4`） | 合一维护于 `sub-streetlight/field`；保留三层模型（箱/路/杆）、逐杆 ≤ 10 秒连拍（末位 `+1`）、白天 `06:30–18:30` 默认 `UNKNOWN`、底栏水印压缩；升级三端分层离线队列 | 路灯采集员 / 外包队伍 |
| **7** | **路灯统计与功率看板** | `/streetlight/dashboard`（精简） | 支持单项目与 `GROUP` 分组跨项目汇总：折算总杆数、剔除太阳能后的市电真实功率（`kW`）、实测故障率（剔除 `UNKNOWN`）、片区进度、±20% 偏差预警、故障清册（点击一键调起外部地图导航复核） | 项目经理 / 管理层 |
| **8** | **项目评估成果报告中心（只读聚合）** | 聚合 `/loadsim/tree-summary` 等 9 页结论（见 3.3） | **核心裁剪设计**：将分散在多个工程测算页的最终结论聚合成 **1 个 4-Tab 只读报告页**（综合汇总 / 源网荷储收益与典型日 24h / 屋面光伏与 12 月发电 / 供暖热负荷与改造基线），支持转发长图或 PDF | 项目经理 / 售前 / 管理层 |
| **9** | **外链与采集海报管理** | 对应 `SurveyShareDialog` + `StreetlightShareDialog` | 现场一键创建/启停/延期「业主收资链接」与「路灯多片区二维码海报」，实时查看同步数与完备率，一键转发微信群 | 项目经理 / 现场负责人 |
| **10** | **我的（个人中心与离线总控）** | 对应 `App.vue` 个人菜单 | 个人资料、修改密码（联动 `pwd_ver`）、**离线数据与待同步队列明细/单条重试/缓存清理**、License 授权状态查看、App 版本更新检查、退出登录 | 全员 |

### 3.2 P1 可选：4 项二期轻功能（Phase 3 按需）

| # | 轻量化功能 | 对应既有路由 / 来源 | 明确边界（做什么 / 不做什么） |
| :---: | :--- | :--- | :--- |
| **1** | **路灯普查轻审核与照片抽检** | `/streetlight/survey-manage` | **做**：待审点位筛选、照片大图抽检、批量通过/驳回与转正 `ACTIVE`；**不做**：大屏拖点批量纠偏、GB 级照片 ZIP 打包导出 |
| **2** | **2D SCADA 组态只读监看** | `/scada-canvas` | **做**：已保存 2D SVG 组态双指缩放监看与告警抽屉查看；**不做**：画布编辑、背景图在线裁剪、Three.js 3D 组态 |
| **3** | **工作日历寒暑假快填** | `/loadsim/calendar-config` | **做**：现场沟通后快捷查看与维护学校/医院寒暑假起止区间；**不做**：全国法定节假日多源联网同步运维 |
| **4** | **移动端 AI 能源问答助手** | 复用 `/api/ai/**`（承接规划） | **做**：面向业务人员的对话式问数/缺项解读（依赖 [AI_MCP_AND_AGENT_DESIGN.md](./AI_MCP_AND_AGENT_DESIGN.md) Phase 4）；**不做**：`/ai/playground` Prompt 在线调测台 |

### 3.3 P2 坚决不上移动端：27 个重型工程与后台路由

| 分类 | 路由路径（括号内标注是否只读进入 P0 报告中心） | 剔除原因 |
| :--- | :--- | :--- |
| **重型电力负荷处理（4 页）** | `/loadsim/raw-import`、`/loadsim/aggregation`、`/loadsim/data-quality`、`/loadsim/simulation-8760` | 多表大 CSV 批量导入、8760 逐时清洗、R0~R7 异常处置、三元联合校准与多表合算调优，纯桌面作业（手机仅在项目工作空间显示状态与待处理异常数） |
| **专项测算与汇总编辑态（12 页）** | **只读结论入 P0 报告中心（9 页）**：`/loadsim/tree-summary`、`/loadsim/rooftop-pv`、`/pv/generation-estimate`、`/heatpump/heat-load`、`/retrofit/heatpump-calc`、`/retrofit/water`、`/retrofit/lighting`、`/retrofit/other`、`/loadsim/pv-storage`<br/>**完全保留 PC 端（3 页）**：`/pv/baseline-data`、`/heatpump/data-manage`、`/heatpump/strategy-calc` | 高密度参数表单、1:1 CAD 障碍物点选、谷歌地球屋顶描点、GB 50736 三表联动、12 季节 × 24h 热泵策略矩阵、25 列 8760 光储明细与 8760 曲线维护，手机编辑极易误操作 |
| **AI 智能中心管理后台（4 页）** | `/ai/gateway`、`/ai/scenes`、`/ai/playground`、`/ai/logs` | 网关密钥管理、能力探针、两段式 Prompt 编写与版本回滚、Token 与调用日志审计，纯管理员后台 |
| **运维与系统管理后台（7 页）** | `/ops/map-manage`、`/ops/weather-param`、`/system/user`、`/system/role`、`/system/menu`、`/system/loginlog`、`/system/operlog` | 高德/天地图密钥与气象底座配置、RBAC 菜单权限树、单子项目 `data_scope` 分配、安全防爆破策略与防篡改审计查验，低频高危后台 |

> 注：P1 中的 `/streetlight/survey-manage`、`/scada-canvas`、`/loadsim/calendar-config` 的**重编辑/大屏/运维功能**同样坚决保留在 PC 端。

---

## 四、 移动端信息架构（IA）与核心模块详细设计

### 4.1 双壳导航结构

```mermaid
flowchart TD
    Entry["移动端统一入口"]
    Entry --> AuthShell["已登录主壳（底部 4 Tab，按 RBAC 权限动态裁剪）"]
    Entry --> GuestShell["免登录独立壳（无 TabBar，扫码或链接直达）"]

    AuthShell --> T1["Tab 1 · 工作台\n全域 KPI / 2D 轻地图 / 预警摘要 / 快捷入口"]
    AuthShell --> T2["Tab 2 · 项目\n项目树搜索切换 -> 项目工作空间\n(详情与GPS / 现场收资 / 成果报告 / 外链管理)"]
    AuthShell --> T3["Tab 3 · 外业采集\n路灯极速普查 / 现场收资与AI拍单 / 离线同步队列"]
    AuthShell --> T4["Tab 4 · 我的\n个人资料 / 改密 / 离线缓存总控 / 授权状态 / 版本检查"]

    GuestShell --> G1["业主免登录收资填报\n/m/sub-survey/public-share\n(兼容 /survey-share/:token)"]
    GuestShell --> G2["路灯片区扫码普查\n/m/sub-streetlight/field\n(兼容 /streetlight-share/:token)"]
```

- **动态权限裁剪**：登录后依据 `authStore.permissions` 动态控制 Tab 与功能卡片显隐（例如仅有 `loadsim:streetlight:view` 的外业角色直接默认落入「外业采集」或「路灯看板」）。
- **无 TabBar 隔离**：`/survey-share/:token` 与 `/streetlight-share/:token` 绝不加载任何内部项目列表或主壳底部导航，也不附带系统 JWT `Authorization` 请求头（统一走 `publicRequest`）。

### 4.2 核心模块交互与安全边界细化

1. **登录 / 安全改密（`pages/login`）**
   - 账号密码登录调用 `POST /api/auth/login`，若响应 `mustChangePwd === true`，强制拦截跳转改密表单并展示 `passwordRuleHint`。
   - 登录页右上角/底部隐藏式入口（仅 `#ifdef APP-PLUS` 展示）允许切换自定义服务器地址，默认指向统一公网 HTTPS 域名。
   - **安全约束**：禁止在客户端缓存明文密码；密码修改后服务端 `pwd_ver` 自增，所有旧终端 Token 立即失效。

2. **移动工作台（`pages/workbench`）**
   - 数据源唯一复用 `GET /api/loadsim/home/overview`（纯落库快照聚合，零耗时仿真）与 `GET /api/license/status`。
   - 展示：30 天内/宽限期 License 到期预警横幅、4~6 格等宽 KPI 卡片（项目总数 / 已落点 / 光伏总装机 `kWp` / 储能容量 `kWh` / 预计年收益 `万元` / 待重算与异常数）、2D 轻地图与省市榜单切换、`快捷入口`（开始路灯普查 / 现场收资拍单 / 发收资外链 / 查报告）。

3. **项目树浏览与项目工作空间（`pages/projects` + `sub-report/project-detail`）**
   - 复用 `GET /api/loadsim/project/tree` 与 `GET /api/loadsim/project/shared-context`。
   - 支持按项目名/盟市搜索及分组折叠；点击叶子项目进入工作空间，顶部呈 4 节点状态条（收资 → 负荷模拟 → 光伏/热泵 → 源网荷储，明确高亮 `stale_flag = 1` 过期提醒）。
   - 提供 **「使用当前手机 GPS 更新项目位置」** 动作：经 `geoAdapter` 获取并校验为 `WGS-84` 坐标后调用 `PUT /api/loadsim/project/update`（需 `loadsim:project:edit` 权限）。

4. **现场收资工作台 + AI 拍单预填（`sub-survey/workspace`、`section-form`、`ai-extract`）**
   - 复用 `/api/loadsim/survey/detail`、`save`、`files/upload`、`files/{id}/content`。
   - 将 PC 10 大板块拆解为 **板块完成度进度卡片列表**，点进单板块填报，支持板块顶部一键拍照上传现场铭牌/账单附件（20MB 上限内端侧自动压缩至 ≤ 450KB）。
   - **AI 拍单预填（需 `loadsim:survey:ai` 权限 + `ai` 商业模块授权）**：
     - 工程师现场连续拍摄电费单、变压器铭牌或建筑台账（或选取已上传附件），调用 `POST /api/loadsim/survey/ai/extract`；
     - 手机端以 **可勾选差异卡片** 替代 PC 大宽表（展示「字段名 / 当前值 → AI 抽取建议值 / 来源证据与置信度 / 自动换算说明」），默认不自动覆盖已有人工值，用户勾选后调用 `POST /api/loadsim/survey/ai/apply` 落库；
     - 同步展示 `POST /api/loadsim/survey/ai/validate` 返回的 **12 条零 Token 工程规则矛盾体检** 与可一键复制转发给业主的「缺项补数清单」。
   - **安全红线**：`sub-survey/public-share`（业主免登录外链页）**绝不挂载任何 AI 按钮或调用入口**。

5. **路灯现场极速普查与功率看板（`sub-streetlight/field`、`dashboard`）**
   - **完整继承既有三层建档模型与核心算法口径**（详见 [STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md](./STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md)）：
     - 配电箱全量开箱（`sl_cabinet`）→ 路段模板填 1 次（`sl_road`）→ 灯杆默认逐杆极速连拍（`sl_pole`，≤ 10 秒/杆，「保存并录下一杆 (+1)」沿用上杆属性且 `incrementCodeSuffix` 末位 `+1`）；
     - 移动端 `06:30–18:30` 自动默认 `lamp_status = 'UNKNOWN'`（防止白天误计故障）；
     - 高级改造/单灯接口字段默认折叠至「高级选填区」；
     - 公开扫码端严格维持 **`create_device_id` 本机归属校验 + `APPROVED` 已审核写锁定**（仅可改删本机未审核记录）。
   - **路灯功率看板（`dashboard`）**：支持单项目与 `GROUP` 分组汇总；剔除太阳能后按电感镇流器 `1.15` / 电子 `1.08` / LED `1.00` 计算真实市电总功率（`kW`）；故障率分母剔除 `UNKNOWN`；箱杆/路段偏差超 `±20%` 高亮预警；点击故障杆一键调起高德/腾讯/系统地图导航复核。

6. **项目评估成果报告中心（`sub-report/report-center`）**
   - 单次调用新增聚合接口 `GET /api/loadsim/mobile/project/{projectId}/report-summary`（见第五章），以 4 个轻量 Tab 只读呈现：
     1. **综合汇总**：收资完备率、基础电/水/气/暖年费用、光伏/储能建议规模、预计年总节省（万元）；
     2. **源网荷储**：核心收益 KPI（标注当前口径 `MARGINAL` 等）+ **典型日 24h 曲线**（负荷/光伏/储能充放电简图）；
     3. **光伏评估**：屋面物理/推荐装机与限制因子 + 光伏物理仿真年发电量、利用小时数、PR 与 **12 个月发电量柱状图**；
     4. **供暖与改造**：GB 50736 供暖峰值热负荷与面积热指标（Baseline / Retrofit 对比，若已配置）+ 热泵/节水/照明/其他收资基线摘要。
   - 对当前项目尚未计算或 License 未授权的 Tab 展示清晰引导/授权状态卡片，绝不白屏或报 403。
   - Phase 1 支持生成长图/转发链接提示，Phase 2 支持小程序转发卡片或导出 PDF 链接（复用已有 PC/后端 PDF 导出能力，例如供暖热负荷计算书）。

7. **外链与采集海报管理（`sub-report/share-manager`）**
   - 手机端直接调用既有 `survey` / `streetlight` share API，支持：创建/启停/延期/重置令牌「业主收资链接」，以及多片区「路灯采集二维码」管理与 **带项目/片区/有效期水印的微信群海报保存与转发**。
   - 统一生成新地址前缀 `/m/survey-share/:token` 与 `/m/streetlight-share/:token`（或由短路径 `/survey-share/:token` 经 Nginx 自动分流，详见第七章）。

8. **个人中心与离线总控（`pages/mine`）**
   - 展示账号、角色与数据范围摘要，支持修改密码与退出登录；
   - **离线数据总控**：按 `待同步 / 失败 / 已同步` 分组展示离线配电箱、路段、灯杆、照片条数与占用空间，支持一键全量重传、单条失败原因查看与安全清理已同步缓存（**禁止误删未同步记录**）；
   - 展示商业授权状态（到期时间/已开通模块）与 App 版本检查入口（Phase 3）。

---

## 五、 后端最小增量设计与 API 契约

### 5.1 直接复用的既有后端控制器（零改动）

| 控制器 | 核心复用接口 | 对应移动端模块 |
| :--- | :--- | :--- |
| [AuthController.java](../ruoyi-backend/src/main/java/com/ruoyi/system/controller/AuthController.java) | `/api/auth/login`、`getInfo`、`profile`、`updatePwd`、`logout` | 登录、强制改密、个人中心 |
| [HomeOverviewController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/HomeOverviewController.java) | `GET /api/loadsim/home/overview` | 移动工作台（秒开批量快照） |
| [LoadProjectController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/controller/LoadProjectController.java) | `/api/loadsim/project/tree`、`shared-context`、`PUT /update` | 项目树、状态条、GPS 落点 |
| [ProjectSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/ProjectSurveyController.java) | `/api/loadsim/survey/detail`、`save`、`files/*`、`share/*` | 现场收资工作台、外链管理 |
| [ProjectSurveyAiController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/ProjectSurveyAiController.java) | `/api/loadsim/survey/ai/extract`、`apply`、`validate` | AI 拍单预填与规则体检 |
| [PublicSurveyShareController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/PublicSurveyShareController.java) | `/api/public/survey-share/{token}/**` | 业主免登录收资填报 |
| [StreetlightSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/controller/StreetlightSurveyController.java) | `/api/loadsim/streetlight/overview`、`dashboard`、`sync-batch`、`files/*`、`shares/*`、`audit` | 路灯普查、看板、海报、[P1]轻审核 |
| [PublicStreetlightShareController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/controller/PublicStreetlightShareController.java) | `/api/public/streetlight-share/{token}/**` | 微信扫码免登录路灯普查 |
| [LicenseController.java](../ruoyi-backend/src/main/java/com/ruoyi/license/LicenseController.java) | `GET /api/license/status` | 到期预警横幅与授权信息 |

### 5.2 四项低侵入后端增量设计

#### 增量 1：移动端单项目成果报告聚合接口（Phase 1 必做）

- **新增组件**：`com.ruoyi.loadsim.mobile.controller.MobileReportController` + `MobileReportService`
- **接口路径**：`GET /api/loadsim/mobile/project/{projectId}/report-summary`
- **鉴权规则**：
  - `@PreAuthorize("@ss.hasPermi('loadsim:project:list') or @ss.hasPermi('loadsim:project:summary')")`
  - **不写入** `LicenseInterceptor.ROUTE_FEATURE_RULES` 整体拦截，防止单一模块未授权导致整页 403；改由 Service 层**逐模块校验**：
    1. 先调用 `ProjectAccessService` 校验当前用户是否具备 `projectId` 读取权限（`GROUP` 节点支持返回只读树级汇总或按子项目口径提示）；
    2. 按 `CoreRuntime.hasFeature(feature)`（对应现有 6 大模块：`loadsim` / `pvstorage` / `rooftop` / `pvestimate` / `retrofit` / `ai`）与 `PermissionService` 权限**逐块裁切**，未授权模块返回 `{"authorized": false, "exists": false}`，严禁绕过商业授权泄漏数据。
- **体积红线**：**严禁下发 8760 小时全量逐时数组**；仅下发汇总 KPI、12 个月发电量数组（12 点）及典型日 24 小时数组（24 点），保证弱网下单次响应 **≤ 30KB**。
- **标准响应 JSON 结构示例**：

```json
{
  "code": 200,
  "msg": "操作成功",
  "data": {
    "project": {
      "projectId": 101,
      "projectName": "某市第一中学能源托管项目",
      "nodeType": "PROJECT",
      "sceneType": "SCHOOL",
      "regionName": "内蒙古 · 呼和浩特市 · 新城区",
      "longitude": 111.670801,
      "latitude": 40.818311
    },
    "licensedModules": {
      "loadsim": true,
      "pvstorage": true,
      "rooftop": true,
      "pvestimate": true,
      "retrofit": true,
      "ai": true
    },
    "pipelineStatus": {
      "surveyCompletenessPct": 86.5,
      "hasAggregatedLoad": true,
      "pendingQualityIssues": 2,
      "hasSim8760": true,
      "hasRooftopPv": true,
      "hasPvEstimate": true,
      "hasPvStorage": true,
      "hasHeatLoad": true,
      "staleModules": ["PV_STORAGE"]
    },
    "surveySummary": {
      "authorized": true,
      "exists": true,
      "templateType": "SCHOOL",
      "buildingAreaM2": 42000,
      "roofAreaM2": 6500,
      "heatingAreaM2": 38000,
      "totalEnergyFeeWan": 286.4,
      "attachmentCount": 18
    },
    "pvStorageReport": {
      "authorized": true,
      "exists": true,
      "stale": true,
      "staleReason": "基础8760负荷已重算",
      "billingMode": "MARGINAL",
      "pvInstalledCapKw": 480.0,
      "essMaxCapacityKwh": 400.0,
      "kpi": {
        "totalLoadKwh": 1245000,
        "totalPvGenKwh": 672000,
        "selfConsumptionPct": 78.4,
        "actualTotalSavingsYuan": 412800
      },
      "typicalDay24h": [
        { "hour": 0, "loadKw": 82.1, "pvKw": 0.0, "essKw": 0.0 }
      ]
    },
    "rooftopPvReport": {
      "authorized": true,
      "exists": true,
      "physicalCapacityKw": 520.0,
      "recommendedCapacityKw": 480.0,
      "limitingFactorLabel": "消纳负荷受限",
      "buildingCount": 4
    },
    "pvEstimateReport": {
      "authorized": true,
      "exists": true,
      "capacityKw": 480.0,
      "annualAcKwh": 672000,
      "specificYieldKwhPerKwp": 1400.0,
      "performanceRatio": 0.81,
      "monthlyAcKwh": [36500, 44200, 61000, 66800, 72500, 71000, 68400, 64300, 58100, 52000, 41200, 36000]
    },
    "heatLoadReport": {
      "authorized": true,
      "exists": true,
      "activeScenario": "RETROFIT",
      "baselinePeakKw": 2480.0,
      "baselineIndexWPerM2": 65.2,
      "retrofitPeakKw": 1960.0,
      "retrofitIndexWPerM2": 51.6
    },
    "retrofitSummary": {
      "authorized": true,
      "hasStreetlight": true,
      "streetlightPoleCount": 420,
      "streetlightRealPowerKw": 52.8
    },
    "generatedAt": "2026-12-25 14:30:00"
  }
}
```

#### 增量 2：移动端 Token 安全续期接口（Phase 1 必做）

- **现状**：[JwtTokenService.java](../ruoyi-backend/src/main/java/com/ruoyi/security/JwtTokenService.java) 默认签发 `token.expireMinutes: 480`（8 小时）；对于持续数天的外业普查易频繁掉线。
- **方案**：在 [AuthController.java](../ruoyi-backend/src/main/java/com/ruoyi/system/controller/AuthController.java) 新增 **`POST /api/auth/refresh`**（PC 端保持原有 480 分钟策略不变）。
  - 每次续期严格校验请求体中携带的短期有效 Token 或独立签名 Refresh Credential，并**强制回查数据库 `sys_user` 五大安全状态**：
    1. `status == "0"`（未停用）
    2. `lockedFlag == 0`（未锁定）
    3. `accountExpireTime == null || accountExpireTime.after(now)`（未过有效期）
    4. `pwdVer` 与令牌内 `pwdVer` 一致（改密/重置即刻踢下线）
    5. `mustChangePwd != 1`（强制首改期间拒绝长效续期）
  - 校验通过后签发新 JWT Token（建议移动续期窗口 7 天内可无感续签，超时重登），零削弱现有防爆破与强制下线能力。

#### 增量 3：微信小程序账号绑定登录（Phase 2 可选）

- 仅面向**内部已建账号**；外部免登录采集与业主填报**继续沿用现有高熵 `shareToken` 接口**。
- 规划新增独立幂等迁移脚本 `sql/migrate_202701_mobile_wx.sql`，新建关联表 `sys_user_oauth`（`id`, `user_id`, `platform`=`WX_MINI`, `app_id`, `openid`, `unionid`, `bind_time`, `del_flag`, `del_token`）。
- 新增端点：`POST /api/auth/wx-mini/login`（凭 `wx.login()` `code` 换 `openid`，未绑定引导先用账号密码登录并调用 `POST /api/auth/wx-mini/bind` 绑定）；已绑定用户登录仍强制复用 `SysUser` 停用/锁定/有效期/`mustChangePwd` 校验与登录审计记录。

#### 增量 4：App 版本更新检查接口（Phase 3）

- 新增端点：`GET /api/public/app/version?platform=android|ios&currentVersion=1.0.0`（在 [SecurityConfig.java](../ruoyi-backend/src/main/java/com/ruoyi/security/SecurityConfig.java) 显式匿名放行，带限流）。
- 响应：`{ latestVersion, minSupportedVersion, forceUpdate, downloadUrl, sha256, changelog, releaseTime }`，供 App 启动及「我的 → 检查更新」调用。

---

## 六、 视觉与交互设计规范（继承 `.stitch/DESIGN.md`）

严格延续 [`.stitch/DESIGN.md`](../.stitch/DESIGN.md) 定义的 **「旗舰深蓝工业智控风」**，映射为 `ruoyi-mobile/src/styles/theme.scss` 中的 `wot-design-uni` CSS 变量：

| 设计 Token | 取值 | 移动端使用场景 |
| :--- | :--- | :--- |
| **画布底色** | `#f4f6f9`（Architectural Cool Mist） | 所有主页面背景（纯白卡片之上层次分明） |
| **顶栏深蓝** | `#081834`（Marine Command Navy） | 统一导航栏与外业状态吸顶栏，文字 `#f1f5f9` |
| **卡片纯白面** | `#ffffff` + `1px solid #e2e8f0` | KPI 卡片、表单分组、报告块、列表项（`10px` 圆角） |
| **唯一主强调色** | `#1e40af`（Imperial Cobalt） | 主按钮、激活态 Tab、横幅左侧 `3px` 导条、关键数值 |
| **语义状态色** | 翠绿 `#059669` / 琥珀 `#d97706` / 绯红 `#dc2626` | 已同步/正常/正收益、待同步/待重算/高压钠灯、故障/离线报错/超限告警 |
| **等宽数值** | `font-variant-numeric: tabular-nums` | 强制用于 `kW`、`kWh`、`kWp`、`万元`、经纬度、杆数、百分比、时间戳 |

### 移动端户外强光与单手操作专属校准

1. **触控热区下限**：常规图标/列表行操作区 ≥ **`44×44px`**；外业路灯普查底部主动作栏（「录配电箱」「录灯杆 (+1)」）高度 ≥ **`52px`**，高对比度实体色区分。
2. **顶部常驻状态胶囊**：外业采集页顶部固定展示 `当前项目/路段 | 在线/离线圆点 | 待同步条数`，点击即可拉起离线队列抽屉。
3. **安全区与白标兼容**：所有固定底栏、底部弹出抽屉强制附加 `padding-bottom: env(safe-area-inset-bottom)`；保留 `SHOW_ENTERPRISE_BRAND` 白标开关，默认中性标识「能碳管理平台」。
4. **反模式禁令（严格延续）**：严禁使用消费级 Emoji、严禁纯黑 `#000000`、严禁霓虹外发光阴影、严禁未本地化的外部 CDN 字体、严禁在卡片头部使用厚重蓝渐变。

---

## 七、 公网 HTTPS 部署、Nginx 路由与老外链无缝兼容

### 7.1 Nginx 443 SSL 增量托管方案

基于现有 [deploy/nginx.conf](../deploy/nginx.conf) 底部预留的 443 SSL 模板，启用 HTTPS 并新增 `/m/` 与老外链智能接管规则：

```nginx
# 1. 根据 User-Agent 识别移动浏览器（用于平滑接管已印刷的老二维码外链）
map $http_user_agent $is_mobile_ua {
    default 0;
    "~*(Android|webOS|iPhone|iPad|iPod|BlackBerry|IEMobile|Opera Mini|MicroMessenger|Mobile)" 1;
}

server {
    listen       443 ssl http2;
    server_name  your-domain.example.com;
    # ...（复用 deploy/nginx.conf 现有 SSL / gzip / client_max_body_size 200M 配置）...

    # 2. 老外链 100% 兼容：已发出的 /survey-share/:token 与 /streetlight-share/:token
    #    手机端/微信扫码自动 302 到新移动 H5 对应哈希/历史路由；PC 浏览器打开收资表仍走桌面端兼容页
    location ~ ^/survey-share/([^/]+)$ {
        if ($is_mobile_ua = 1) {
            return 302 /m/#/sub-survey/public-share/index?token=$1;
        }
        root   /usr/share/nginx/html;
        try_files $uri /index.html;
    }

    location ~ ^/streetlight-share/([^/]+)$ {
        return 302 /m/#/sub-streetlight/field/index?token=$1;
    }

    # 3. 新移动端 H5 站点托管（入口 HTML 禁用强缓存，哈希资源 1 年不可变缓存）
    location = /m {
        return 301 /m/;
    }

    location = /m/index.html {
        root   /usr/share/nginx/html;
        add_header Cache-Control "no-cache";
    }

    location ^~ /m/assets/ {
        root   /usr/share/nginx/html;
        expires 1y;
        add_header Cache-Control "public, max-age=31536000, immutable";
        access_log off;
    }

    location ^~ /m/ {
        root   /usr/share/nginx/html;
        index  index.html;
        try_files $uri $uri/ /m/index.html;
    }

    # 4. 其余 /、/api/、瓦片缓存、SSE 流式接口与大包 ZIP 下载保持 deploy/nginx.conf 原规则不变
}
```

> 路由模式说明：`uni-app` H5 推荐采用 `hash` 路由模式挂载在 `/m/` 下（`/m/#/sub-survey/public-share/index?token=...`），可规避部分老旧微信 WebView 与静态代理在嵌套动态路径下刷新 404 的问题；同时 Phase 1 同步改造 PC 端 [SurveyShareDialog.vue](../ruoyi-frontend/src/views/loadsim/survey/SurveyShareDialog.vue) 与 [StreetlightShareDialog.vue](../ruoyi-frontend/src/views/loadsim/streetlight/StreetlightShareDialog.vue)，新生成的链接与海报直接指向 `/m/` 新入口（或继续输出短链 `/survey-share/:token` 与 `/streetlight-share/:token` 享受服务端自动分流，推荐海报使用短链以降低二维码密度、提升弱光扫码成功率）。

### 7.2 前端容器镜像双产物构建（规划更新 `deploy/Dockerfile.frontend`）

将现有单阶段 `ruoyi-frontend` 构建扩展为多阶段合并打包，**零新增容器实例**：

1. `pc-builder` 阶段：复制 `packages/shared-utils` 与 `ruoyi-frontend`，执行 `npm run build` 产出 `/usr/share/nginx/html/`；
2. `mobile-builder` 阶段：复制 `packages/shared-utils` 与 `ruoyi-mobile`，执行 `npm run build:h5` 产出 `/usr/share/nginx/html/m/`；
3. `nginx:1.27-alpine` 运行阶段：同时托管 PC `/` 与移动 `/m/` 两套静态产物。

### 7.3 公网微信小程序上线前置核查清单（`D2` 必做）

| 核查项 | 具体要求 | 责任时机 |
| :--- | :--- | :--- |
| **域名备案与 TLS** | 主域名完成 ICP 备案，部署有效 CA 签发 TLS 1.2/1.3 证书（禁止自签证书） | Phase 1 上线前 |
| **小程序合法域名** | 在微信公众平台配置 `request`、`uploadFile`、`downloadFile` 合法域名（`https://your-domain.example.com`） | Phase 2 开发联调前 |
| **地理位置接口审核** | 提前申请 `wx.getLocation`（`getFuzzyLocation` 精度不足，路灯建档需高精度）所需行业类目与调用场景视频证明 | **Phase 1 并行提前提交**（审核周期最长） |
| **用户隐私保护指引** | 在小程序后台声明采集「位置信息」「相机/相册（上传现场照片）」「剪贴板（复制外链/补数清单）」，并在端侧接入隐私授权弹窗 | Phase 2 提审前 |
| **CORS 与高德 Key 安全** | 生产环境变量 `CORS_ALLOWED_ORIGIN_PATTERNS` 补入公网 HTTPS 域名；高德 Web JS Key 绑定对应域名白名单 | Phase 1 上线前 |

---

## 八、 分阶段实施路线图、风险应对与验证矩阵

### 8.1 三阶段路线图与验收里程碑

| 阶段 | 周期 | 核心交付内容 | 验收标准 |
| :--- | :---: | :--- | :--- |
| **Phase 1：H5 首发（MVP）** | 3–4 周 | 1. 抽取 `packages/shared-utils/` 并保证 PC 单测全绿<br/>2. 后端落地 `MobileReportController` + `POST /api/auth/refresh`<br/>3. 搭建 `ruoyi-mobile/`，完成全部 **10 个 P0 模块**<br/>4. 更新 Nginx `/m/` 托管、老外链分流与双产物 Dockerfile | 公网 HTTPS 下手机浏览器/微信内跑通：登录/强改密、工作台、项目定位、收资+AI拍单预填、业主外链自动保存、路灯离线采集同步、路灯看板、报告中心（≤30KB）、二维码海报、离线队列；老 `/survey-share/` 与 `/streetlight-share/` 扫码 100% 不断链 |
| **Phase 2：微信小程序** | 1–2 周 | 1. 主包瘦身（≤ 2MB）与 3 个分包校验<br/>2. 完成 `mp-weixin` 条件编译适配（原生 `<map>`、`wx.getLocation`、`wx.chooseMedia`、Canvas 2D 水印、本地文件队列）<br/>3. 微信群转发卡片（业主收资/路灯普查直达）<br/>4. 可选 `sys_user_oauth` + `wx-mini/login` 与审核订阅消息 | 通过微信真机体验版验证（iOS + Android），完成隐私协议与 `wx.getLocation` 类目过审并正式发布 |
| **Phase 3：App 与 P1 增强** | 2–3 周 | 1. Android（优先）/ iOS 打包、`plus.sqlite` 真离线库 + 持久化图片目录<br/>2. `GET /api/public/app/version` 与应用内更新检查 + 可选服务器切换<br/>3. 按需补齐 4 项 P1 轻功能（路灯轻审核、2D SCADA 只读、寒暑假快填、AI 助手） | 飞行模式断网连续采集 ≥ 200 杆并强制杀进程重启，数据与水印照片 0 丢失，恢复网络后按拓扑顺序幂等同步完成 |

### 8.2 主要风险与应对措施

| 风险点 | 风险等级 | 应对方案 |
| :--- | :---: | :--- |
| 微信 `wx.getLocation` 类目审核驳回或延迟 | 高 | Phase 1 同步提交申请材料（实拍路灯普查录像说明强刚需）；若过渡期受阻，小程序端引导使用「地图拖点选址」+ H5 外链并轨 |
| 微信 H5 弱网/后台切出导致 IndexedDB 数据丢失 | 中 | 在 H5 采集端持续强化“有网自动静默增量同步 + 顶部显著待同步计数提醒”；对于 4,000+ 杆高强度外业项目优先下发 Phase 3 Android App |
| PC 与移动端共享工具抽取后回归风险 | 低 | 抽取至 `packages/shared-utils/` 后在 PC 旧路径保留 re-export 薄壳，保持 `node --test` 与 `npm run build` 零修改通过 |
| 小程序图表/地图库撑爆 2MB 主包 | 中 | 图表与二维码严格下沉至 `sub-report/` / `sub-streetlight/` 分包，并在 CI 增加打包体积阈值告警 |
| 老二维码海报已打印张贴 | 中 | Nginx 层面保留 `/survey-share/:token` 与 `/streetlight-share/:token` 永久兼容分流，绝不下线老 URL |

### 8.3 自动化测试与回归验证矩阵

| 层级 | 测试对象 | 验证重点 |
| :--- | :--- | :--- |
| **共享纯函数** | `packages/shared-utils/__tests__/*.test.mjs` | `node --test` 校验 `WGS-84 ↔ GCJ-02` 双向误差、杆号末位 `+1`、白天默认 `UNKNOWN`、镇流器功耗系数（1.15/1.08/1.00）与太阳能剔除 |
| **PC 回归** | `ruoyi-frontend` 既有单元测试 + `npm run build` | 确认抽取 `shared-utils` 后 PC 页面打包与 `scada`/`gis`/`utils` 测试零回归 |
| **后端 H2 集成** | `MobileReportControllerTest` & `AuthRefreshSecurityTest` | ① 单子项目 `data_scope` 越权返回 403；② `CoreRuntime.hasFeature` 缺模块时仅裁剪对应节点并返回 `authorized: false`（不报整页 403 且不泄露数据）；③ 不下发 8760 全量数组且响应 ≤ 30KB；④ `refresh` 对停用/锁定/过期/`pwdVer` 变更/`mustChangePwd=1` 账号严格拒绝 |
| **端到端冒烟** | H5（iOS Safari + Android 微信）/ 小程序真机 / App 真机 | 断网连拍 → 杀进程 → 联网按序幂等同步；AI 拍单预填 Diff 勾选；业主外链确认无 AI 入口；老二维码 302 跳转可用；本机防误删与 `APPROVED` 写保护生效 |
