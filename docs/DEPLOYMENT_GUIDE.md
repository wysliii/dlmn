# 综合能源负荷模拟与光储荷评估系统 — 全量部署文档

本文档基于系统截至 **3.8.8（2026-12）全功能版本**编写（涵盖 **8 大一级业务中心、Spring Boot 3.5 (JDK 21) + `loadsim-core` 多模块后端、Vue 3.5 + Vite 6 + Three.js 前端、Python FastAPI + `pvlib` 光伏物理计算微服务 `pv-calc-service`、RSA-3072 商业授权体系、MySQL 8.0+ 数据库、Redis 缓存与离线气象下载脚本**），提供可直接落地的 **Docker Compose 容器化部署（推荐）**、**Linux 原生 Systemd + Nginx 部署**、**本地开发 / H2 零依赖体验**、**数据库初始化与增量升级**、**License 指纹采集与配置**、**气象数据准备**、**验收清单**及**故障排查**。

> **配套文档导航**：
> - 整体架构与运行逻辑说明书：[SYSTEM_ARCHITECTURE_AND_LOGIC.md](./SYSTEM_ARCHITECTURE_AND_LOGIC.md)
> - AI 智能中心架构设计、实现详解与使用手册：[AI_CENTER_DESIGN_AND_GUIDE.md](./AI_CENTER_DESIGN_AND_GUIDE.md)
> - 全栈依赖与运行时升级说明书（JDK 21 / Spring Boot 3.5 / Vue 3.5 / Vite 6）：[DEPENDENCY_UPGRADE_GUIDE.md](./DEPENDENCY_UPGRADE_GUIDE.md)
> - 市政路灯前期普查建档与二期智慧照明模块手册：[STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md](./STREETLIGHT_SURVEY_AND_MODULE_GUIDE.md)
> - 纯光伏物理仿真微服务专项说明：[PV_GENERATION_ESTIMATION.md](./PV_GENERATION_ESTIMATION.md)
> - 商业软件授权（License）部署与续期指南：[LICENSE_DEPLOYMENT_AND_USAGE.md](./LICENSE_DEPLOYMENT_AND_USAGE.md)

---

## 一、 系统功能清单与部署架构拓扑

### 1.1 七大业务中心与组件依赖矩阵

| 一级业务中心 | 包含页面 / 路由 | 依赖组件 | 关键部署要求说明 |
| :--- | :--- | :--- | :--- |
| **1. 项目与前期管理** | 项目树形管理 (`/loadsim/project-manage`)<br/>项目收资情况表 (`/project/survey`)<br/>业主免登录收资外链 (`/survey-share/:token`)<br/>工作日历与节假日 (`/loadsim/calendar-config`) | 前端 + 后端 + MySQL + **本地附件目录 (`LOADSIM_UPLOAD_DIR`)** | 收资表支持学校/医院/机关三模板与 20MB 现场资料上传，必须持久化挂载或保护 `LOADSIM_UPLOAD_DIR`；`/survey-share/:token` 对应 `/api/public/survey-share/**` 免登录公开接口。 |
| **2. 电力负荷分析** | 电力负荷数据管理 (`/loadsim/raw-import`)<br/>同一时刻负荷累加 (`/loadsim/aggregation`)<br/>数据质量检查 (`/loadsim/data-quality`)<br/>8760小时时序模拟 (`/loadsim/simulation-8760`) | 前端 + 后端 + MySQL | 支持多表 CSV/Excel 上传（单文件上限 `50MB`、单次请求上限 `200MB`）；8760 模拟受 License `loadsim` 模块控制。 |
| **3. 专项改造计算 → 热泵改造** | 热泵选型与改造计算 (`/retrofit/heatpump-calc`)<br/>热泵负荷数据管理 (`/heatpump/data-manage`)<br/>热泵策略与电费测算 (`/heatpump/strategy-calc`) | 前端 + 后端 + MySQL | 热泵选型自动联动收资表供暖基线；12 时段电费测算受 License `pvstorage` 模块控制。 |
| **3. 专项改造计算 → 光伏改造（排布与数据）** | 屋面光伏排布评估 (`/loadsim/rooftop-pv`)<br/>光伏出力数据管理 (`/pv/baseline-data`) | 前端 + 后端 + MySQL | 支持标准矩形、**异形多边形 (`roofPolygon`)** 排布、1:1 CAD SVG 生成及**谷歌地球屋顶测量悬浮窗**；屋面评估受 License `rooftop` 模块控制。 |
| **3. 专项改造计算 → 光伏改造（物理仿真）** | **光伏发电量计算 (`/pv/generation-estimate`)** | 前端 + 后端 + MySQL (`weather_grid_index`) + **Python `pv-calc-service` + 本地气象 CSV** + Redis（可选） | **强依赖** `pv-calc-service`、标准 8760h UTC+8 气象 CSV 与 `weather_grid_index`；受 License `pvestimate` 模块（Java 与 Python 双端校验）控制；Redis 不可用时自动 Fail-Open 降级。 |
| **3. 专项改造计算（其他）** | 节水改造 (`/retrofit/water`)<br/>照明改造 (`/retrofit/lighting`)<br/>其他改造 (`/retrofit/other`) | 前端 + 后端 + MySQL | 自动同步项目收资情况表基线数据，无需额外微服务。 |
| **3. 专项改造计算 → 路灯普查与智慧照明** | 路灯普查与地图台账 (`/streetlight/survey-manage`)<br/>路灯普查统计与功率看板 (`/streetlight/dashboard`)<br/>微信扫码免登录采集 (`/streetlight-share/:token`)<br/>手机现场端 (`/m/streetlight-field`) | 前端 + 后端 + MySQL (`sl_*` 6表) + **`LOADSIM_UPLOAD_DIR/streetlight`** + **公网 HTTPS (443)** | 手机微信调用 GPS 定位**强制要求公网 HTTPS**；全量照片 ZIP 走 Spring `@Async` 落盘 `LOADSIM_UPLOAD_DIR/streetlight/exports/`（24h 定时清理）；`/streetlight-share/:token` 对应 `/api/public/streetlight-share/**` 公开接口。 |
| **4. 综合仿真与汇总** | 源网荷储联合测算 (`/loadsim/pv-storage`)<br/>项目综合汇总与总表 (`/loadsim/tree-summary`) | 前端 + 后端 + MySQL | 8760 联合测算与树级汇总 Excel 导出受 License `pvstorage` 模块控制。 |
| **5. 组态画布中心** | 组态画布编辑与展示 (`/scada-canvas`) | 前端（含 Three.js 3D）+ 后端 + MySQL | 带背景裁剪图片的画布 JSON 体积较大，MySQL 须配置 `max_allowed_packet >= 128M`；3D 场景需浏览器支持 WebGL 2。 |
| **6. 运维管理** | 地图管理 (`/ops/map-manage`) | 前端 + 后端 + MySQL (`sys_map_config`) | 在线配置/启停高德 Web JS API Key 与安全密钥，实时控制全站高德在线地图显隐（未配置时默认使用免 Key 离线中国经纬图）。 |
| **7. 系统管理** | 用户管理 (`/system/user`)<br/>角色管理 (`/system/role`)<br/>菜单管理 (`/system/menu`)<br/>登录日志 (`/system/loginlog`)<br/>操作日志 (`/system/operlog`) | 前端 + 后端 + MySQL | RBAC + 单子项目级数据权限 (`data_scope`) + 持久化安全策略 (`sys_security_policy`) + `SHA-256` 防篡改操作审计 (`record_hash`)。 |
| **8. AI 智能中心** | 网关与模型 (`/ai/gateway`)<br/>场景与提示词 (`/ai/scenes`)<br/>在线调测台 (`/ai/playground`)<br/>调用日志与统计 (`/ai/logs`) | 前端 + 后端 + MySQL (`ai_*` 4表) + 外部/内网 Magpie 或 OpenAI 兼容网关 | 零额外中间件依赖；**生产必须固定 `LOADSIM_AI_CRYPTO_KEY` 或持久化 `./data/ai-secret.key`**；Nginx 对 `/api/ai/.*/stream$` 须关闭缓冲并延长读超时至 `600s`（详见 [AI_CENTER_DESIGN_AND_GUIDE.md](./AI_CENTER_DESIGN_AND_GUIDE.md)）。 |

### 1.2 全功能部署拓扑图

```mermaid
flowchart LR
    U["用户浏览器 / 业主免登录外链<br/>Vue 3 + ECharts 5 + Three.js 3D"] -->|"HTTP/HTTPS :80 / :443"| NG["Nginx 反向代理网关<br/>静态托管 dist + SPA 回退"]
    NG -->|"/ 静态资源 & History 路由"| DIST["前端构建产物<br/>ruoyi-frontend/dist"]
    NG -->|"/api/* (client_max_body_size 200M)"| SB["Spring Boot 后端 + loadsim-core<br/>ruoyi-loadsim-backend :8080"]
    SB -->|"JDBC :3306"| DB[("MySQL 8.0+<br/>ry_loadsim (26张表)")]
    SB -->|"收资照片与资料落盘"| UP[("附件持久化目录<br/>LOADSIM_UPLOAD_DIR")]
    SB <-->|"可选 24h 缓存 / Fail-Open :6379"| RD[("Redis 6/7<br/>pv:estimate:v1:*")]
    SB -->|"WebClient POST /api/v1/pv/simulate"| PY["Python 光伏计算微服务<br/>pv-calc-service :8000 / :8001"]
    PY -->|"只读挂载 + mtime LRU 缓存"| CSV[("标准气象 CSV<br/>PV_WEATHER_BASE_DIR")]
    SB -.->|"RSA-3072 验签 + 防回拨状态"| LIC[("license.lic (只读)<br/>license.state (可写)")]
    PY -.->|"启动 & mtime 热重载验签"| LIC
    DL["离线气象下载工具<br/>download_china_weather.py"] -->|"下载标准化 CSV + 生成入库 SQL"| CSV
    DL -->|"写入索引 weather_grid_index"| DB
```

### 1.3 服务与端口规划表

| 服务名称 | 进程 / 容器标识 | 监听端口 | 是否对外开放 | 作用与注意事项 |
| :--- | :--- | :--- | :--- | :--- |
| **Nginx 网关** | `nginx` / `ry-loadsim-frontend` | `80` / `443` | **是**（唯一推荐入口） | 托管 Vue 3 静态文件、SPA 回退、反代 `/api/` 至后端（`200M` 上传、`300s` 读超时）。 |
| **Spring Boot 后端** | `ruoyi-loadsim` / `ry-loadsim-backend` | `8080` | 否（仅内网 / 本机） | 核心业务 API、商业 License 拦截、收资附件存储、审计与权限控制。 |
| **Python 光伏微服务** | `pv-calc-service` | 容器内 `8000`<br/>宿主机推荐 `8001` | 否（仅内网 / 本机） | 基于 `pvlib-python` 的 8760h 光伏物理仿真；须同步挂载 `license.lic` 与气象 CSV 目录。 |
| **MySQL 数据库** | `mysql` / `ry-loadsim-mysql` | `3306` | 否（仅内网 / 本机） | 26 张核心业务、配置、气象网格索引与安全审计表。 |
| **Redis 缓存** | `redis` / `ry-loadsim-redis` | `6379` | 否（仅内网 / 本机） | **可选但推荐**：缓存 `/api/pv/estimate` 测算结果（TTL 24h）；不可用时 Fail-Open 降级。 |

> **端口对齐说明**：`ruoyi-backend/src/main/resources/application.yml` 中 `PV_CALC_SERVICE_URL` 默认为 `http://127.0.0.1:8001`（避开宿主机常见 `8000` 冲突），而 `pv-calc-service/Dockerfile` 容器内监听 `8000`。容器编排时须将后端环境变量 `PV_CALC_SERVICE_URL` 设为 `http://pv-calc-service:8000`。

---

## 二、 软硬件环境、版本依赖与交付形态

### 2.1 服务器资源配额建议

| 档位 | CPU / 内存 / 磁盘 | 组件内存配额 | 适用场景 |
| :--- | :--- | :--- | :--- |
| **最小 / 演示配置** | 2 vCPU / 4 GiB RAM（或 2 GiB + 2 GiB Swap） / 40 GB SSD | JVM：`-Xms256m -Xmx768m`<br/>MySQL：`innodb_buffer_pool_size = 256M`<br/>`UVICORN_WORKERS=1~2`<br/>Redis：`maxmemory 128mb` | 单项目演示、测试验证（2 GiB 内存机器务必配置 Swap 防 OOM） |
| **推荐生产配置** | 4 vCPU / 8 GiB+ RAM / 50 GB+ SSD | JVM：`-Xms512m -Xmx2048m`<br/>MySQL：`innodb_buffer_pool_size = 1G~2G`<br/>`UVICORN_WORKERS=2~4`<br/>Redis：`maxmemory 256mb~512mb`（`allkeys-lru`） | 多项目并发 8760、异形屋面测算、收资外链附件上传、3D 组态与光伏物理仿真 |

### 2.2 基础软件版本与双形态构建说明

| 组件 | 要求版本 | 说明 |
| :--- | :--- | :--- |
| **JDK & Maven** | **OpenJDK 21 LTS** + **Maven 3.9+** | 编译与运行均需 JDK/JRE 21（镜像 `maven:3.9.9-eclipse-temurin-21` / `eclipse-temurin:21-jre`） |
| **Node.js** | **Node.js 22 LTS** | 构建 Vue 3.5 + Vite 6 + Element Plus 2.14 + ECharts 5.5 + Three.js 0.187（镜像 `node:22-alpine`） |
| **Python** | **Python 3.11+** | 运行 `pv-calc-service`（镜像 `python:3.11-slim`）及离线气象脚本（核心依赖见 [requirements.txt](../pv-calc-service/requirements.txt)） |
| **MySQL / Redis / Nginx** | MySQL `8.0+`（兼容 `8.4`）/ Redis `6.2+` / Nginx `1.27+` | MySQL 8.4 注意移除 `--default-authentication-plugin` 参数 |
| **Docker** | Docker `24+` & Compose `v2` | 容器化部署环境 |

**注意区分项目交付形态（决定 Maven 与 Docker 构建命令）**：
- **形态 A（全源码聚合工程）**：仓库根目录存在聚合 `pom.xml` 与 `loadsim-core/` 目录。
  - 原生编译：在**仓库根目录**执行 `mvn clean package -DskipTests -pl ruoyi-backend -am`；
  - 容器构建：构建上下文需指向**仓库根目录 `..`**，并使用 [deploy/Dockerfile.backend.source](../deploy/Dockerfile.backend.source)。
- **形态 B（业务源码 + 混淆内核包）**：无 `loadsim-core/` 目录，核心 JAR 已预先打包至 `ruoyi-backend/local-repo/`。
  - 原生编译：在 `ruoyi-backend/` 目录执行 `mvn clean package -DskipTests`；
  - 容器构建：构建上下文为 `../ruoyi-backend`，使用 [deploy/Dockerfile.backend](../deploy/Dockerfile.backend)。

> 仓库内置一键脚本 [deploy/deploy-linux.sh](../deploy/deploy-linux.sh) 已内置自动检测逻辑，执行 `./deploy-linux.sh build` 会自动识别形态 A 或形态 B。

### 2.3 网络与客户端约束

- **全离线可用**：核心业务、免 Key 中国交互选点图、`pvlib` 本地气象计算均可在纯内网离线环境运行。
- **需外网场景**：在线抓取 PVGIS / NSRDB 气象数据、`RooftopEarthMeasureWindow` 加载在线卫星底图瓦片、以及在「运维管理 → 地图管理」启用高德在线地图（访问 `webapi.amap.com`）时需网络可达。
- **浏览器要求**：Chrome / Edge / Firefox 最新版，开启 WebGL 2 以支持 3D 数字孪生组态画布。

---

## 三、 核心配置项与环境变量总览

### 3.1 Spring Boot 后端环境变量（[application.yml](../ruoyi-backend/src/main/resources/application.yml)）

| 环境变量 | 配置键 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | `spring.profiles.active` | `mysql` | `mysql`（生产/常规）或 `h2`（内存零依赖演示/测试） |
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_DB` | `spring.datasource.url` | `127.0.0.1` / `3306` / `ry_loadsim` | MySQL 连接地址与库名 |
| `MYSQL_USER` / `MYSQL_PASS` | `spring.datasource.username/password` | `root` / `root` | 数据库账号密码（**生产必改**） |
| `JWT_SECRET` | `token.secret` | 内置开发默认串 | JWT 签名密钥，**生产须用 `openssl rand -hex 32` 覆盖** |
| `LOADSIM_UPLOAD_DIR` | `loadsim.upload-dir` | `./data/uploads` | **新增**：收资表照片与资料附件存储根目录（生产建议设为独立持久化目录如 `/opt/dlmn/uploads` 或容器 `/app/data/uploads`） |
| `LOADSIM_LICENSE_PATH` | `loadsim.license.path` | `/etc/loadsim/license.lic` | **新增**：RSA-3072 授权证书路径（只读） |
| `LOADSIM_LICENSE_STATE_PATH` | `loadsim.license.state-path` | `/var/lib/loadsim/license.state` | **新增**：防时间回拨状态文件路径（服务运行账号须有读写权限） |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` / `REDIS_DB` | `spring.data.redis.*` | `127.0.0.1` / `6379` / 空 / `0` | Redis 连接参数（Spring Boot 3 新配置键） |
| `SPRING_THREADS_VIRTUAL_ENABLED` | `spring.threads.virtual.enabled` | `true` | Java 21 虚拟线程开关（遇第三方驱动兼容问题可设为 `false` 回退） |
| `PV_CALC_SERVICE_URL` | `pv.estimate.python-service-url` | `http://127.0.0.1:8001` | Python 微服务地址（Docker 内设为 `http://pv-calc-service:8000`） |
| `PV_CALC_CONNECT_TIMEOUT_MS` / `PV_CALC_READ_TIMEOUT_MS` / `PV_CALC_MAX_RETRIES` | `pv.estimate.*` | `5000` / `30000` / `1` | 微服务超时与瞬时重试次数 |
| `PV_CACHE_ENABLED` / `PV_CACHE_TTL_HOURS` | `pv.estimate.*` | `true`（`h2` 下 `false`）/ `24` | 光伏仿真 Redis 缓存开关与有效期（小时） |
| `LOADSIM_CALENDAR_ONLINE_SYNC` | `loadsim.calendar.online-sync-enabled` | `true`（`h2` 下 `false`） | 全局年度工作日历初始化时是否优先联网同步中国法定节假日（离线自动回退内置规则） |
| `LOADSIM_CALENDAR_CONNECT_TIMEOUT_MS` / `LOADSIM_CALENDAR_READ_TIMEOUT_MS` | `loadsim.calendar.*` | `4000` / `6000` | 法定节假日联网抓取连接与读取超时（毫秒） |
| `LOADSIM_CALENDAR_CACHE_TTL_MINUTES` | `loadsim.calendar.cache-ttl-minutes` | `360` | 节假日联网响应内存缓存有效时长（分钟） |
| `LOADSIM_CALENDAR_HOLIDAY_URLS` | `loadsim.calendar.custom-source-urls` | 空 | 自定义内网/私有法定节假日 JSON 源 URL（逗号分隔，支持 `{year}` 占位符，详见 [LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md](./LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md)） |
| `LOADSIM_AI_CRYPTO_KEY` | `loadsim.ai.crypto-key` | 空 | **AI 模块生产推荐**：AES-256-GCM 主密钥种子（与 JWT 密钥解耦；未配置时自动派生文件密钥） |
| `LOADSIM_AI_SECRET_KEY_PATH` | `loadsim.ai.secret-key-path` | `./data/ai-secret.key` | 未配置 `LOADSIM_AI_CRYPTO_KEY` 时自动生成并持久化的 32B 密钥文件路径（容器部署须持久化挂载） |
| `LOADSIM_AI_ALLOWED_HOSTS` | `loadsim.ai.allowed-hosts` | 空 | 可选 AI 网关主机白名单（逗号分隔，支持 `*.example.com`）；留空时默认拦截云元数据/链路本地段 |
| `LOADSIM_AI_MAX_DEBUG_SNAPSHOT_CHARS` | `loadsim.ai.max-debug-snapshot-chars` | `2000` | 开启 `debug_log_snapshot` 时请求/响应脱敏快照最大保留字符数 |

### 3.2 Python 光伏计算微服务环境变量（[config.py](../pv-calc-service/app/config.py) & [license_guard.py](../pv-calc-service/app/license_guard.py)）

| 环境变量 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `LOADSIM_LICENSE_PATH` | `/etc/loadsim/license.lic` | **新增**：授权文件路径；启动时及每次仿真请求自动按文件 `mtime` 热校验，须包含 `pvestimate` 模块 |
| `PV_WEATHER_BASE_DIR` | 空（Dockerfile 为 `/data/weather`） | **生产必配**：气象 CSV 目录白名单，防止目录穿越（越权返回 `403`） |
| `PV_WEATHER_CACHE_SIZE` | `64` | `(path, mtime_ns, size)` 线程安全 LRU 缓存条数 |
| `PV_DEFAULT_GAMMA_PDC` | `-0.0035` | 默认组件功率温度系数（`/°C`） |
| `PV_DEFAULT_ETA_INV_NOM` | `0.96` | 默认逆变器标称效率（`[0.5, 1.0]`） |
| `UVICORN_WORKERS` / `LOG_LEVEL` | `2` / `INFO` | Uvicorn 工作进程数与日志级别 |

### 3.3 前端配置说明（在线地图与企业品牌开关）

- **高德在线地图配置化**：自 2026-11 运维地图模块上线后，高德 Web JS API Key 与安全密钥已由管理员在系统内 **「运维管理 → 地图管理 (`/ops/map-manage`)」** 在线配置并存入 `sys_map_config` 表，前端通过 `/api/ops/map/runtime-config` 动态拉取并控制显隐，**无需再修改环境变量或重新打包前端**（保留 `VITE_AMAP_KEY` / `VITE_AMAP_SECURITY_CODE` 仅作历史兼容兜底）。
- **企业品牌展示开关**：通过修改 [ruoyi-frontend/src/config/brand.js](../ruoyi-frontend/src/config/brand.js) 中的 `SHOW_ENTERPRISE_BRAND`（默认 `false`），可在构建前控制页头与登录页的企业 Logo 与品牌名称展示。

---

## 四、 商业授权（License）首次部署准备

系统自 3.8.8 起启用 RSA-3072 模块级授权控制，无有效授权时后端（及开启检验的 Python 服务）会打印硬件指纹并以退出码 **`78`** 退出。完整说明请参见 [LICENSE_DEPLOYMENT_AND_USAGE.md](./LICENSE_DEPLOYMENT_AND_USAGE.md)，核心部署步骤如下：

1. **采集目标服务器硬件指纹**（`HOST` 绑定模式）：
   ```bash
   # 使用编译产出的 JAR 直接输出指纹 JSON（不连接数据库、不启动端口）
   java -Dfile.encoding=UTF-8 -jar /opt/dlmn/ruoyi-backend/target/ruoyi-loadsim-backend.jar --loadsim.print-fingerprint
   ```
   将终端输出的 `fp1`（主板/云主机 UUID）与 `fp2`（`/etc/machine-id`）发送给厂商签发 `license.lic`（若用于弹性云/K8s 可申请 `NONE` 不绑定模式）。
2. **放置授权文件与状态目录**：
   - **Linux 原生**：`mkdir -p /etc/loadsim /var/lib/loadsim`，放入 `/etc/loadsim/license.lic`（`chmod 644`），确保服务运行账号对 `/var/lib/loadsim` 拥有读写权限（生成 `license.state`）。
   - **Docker Compose**：放入 `deploy/license/license.lic` 并创建 `deploy/license-state/`，在容器编排中挂载 `/etc/machine-id:/etc/machine-id:ro` 供 `HOST` 模式指纹匹配。
3. **Systemd 防死循环保护**：在服务单元 `[Service]` 段配置 `RestartPreventExitStatus=78`，避免证书失效时被 `systemd` 无限重启刷爆日志。

---

## 五、 数据库初始化与存量老库升级

### 5.1 MySQL 参数调优与建库账号

在 `/etc/mysql/mysql.conf.d/99-loadsim.cnf`（或 `/etc/my.cnf.d/99-loadsim.cnf`）配置并重启 MySQL：

```ini
[mysqld]
character-set-server = utf8mb4
collation-server = utf8mb4_general_ci
max_allowed_packet = 128M
innodb_buffer_pool_size = 512M
innodb_log_buffer_size = 16M
max_connections = 150
```

> 若使用 **MySQL 8.4**：请不要传入 `--default-authentication-plugin=mysql_native_password`，该参数在 8.4 中已移除。

创建业务数据库与账号（替换 `<STRONG_PASSWORD>`）：

```sql
CREATE DATABASE IF NOT EXISTS ry_loadsim
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_general_ci;

CREATE USER IF NOT EXISTS 'loadsim'@'127.0.0.1' IDENTIFIED BY '<STRONG_PASSWORD>';
CREATE USER IF NOT EXISTS 'loadsim'@'localhost' IDENTIFIED BY '<STRONG_PASSWORD>';
GRANT ALL PRIVILEGES ON ry_loadsim.* TO 'loadsim'@'127.0.0.1';
GRANT ALL PRIVILEGES ON ry_loadsim.* TO 'loadsim'@'localhost';
FLUSH PRIVILEGES;
```

### 5.2 场景 A：全新空库初始化

1. 导入全量建表脚本 [sql/ry_loadsim_schema.sql](../sql/ry_loadsim_schema.sql)（包含最新 **25 张核心表**，含项目收资、免登录分享、地图配置、安全策略、项目级数据权限、防篡改审计及气象索引表）与分类数据集表脚本：
   ```bash
   mysql -u root -p < /opt/dlmn/sql/ry_loadsim_schema.sql
   mysql -u root -p ry_loadsim < /opt/dlmn/sql/migrate_202611_menu_and_datasets.sql
   mysql -u root -p ry_loadsim < /opt/dlmn/sql/migrate_202612_menu_and_survey.sql
   mysql -u root -p ry_loadsim < /opt/dlmn/sql/migrate_202612_gis_homepage.sql
   mysql -u root -p ry_loadsim < /opt/dlmn/sql/migrate_202612_p0_p1_hardening.sql
   mysql -u root -p ry_loadsim < /opt/dlmn/sql/migrate_202612_streetlight_survey.sql
   mysql -u root -p ry_loadsim < /opt/dlmn/sql/migrate_202612_ai_center.sql
   ```
   > 执行完毕后数据库即完整拥有全部 **36 张核心表**（含路灯普查 6 表与 AI 智能中心 4 表）及完整 8 大一级菜单（`AiDataInitializer` 启动时亦可幂等自建 AI 表/菜单/P0 场景种子，生产推荐先执行 SQL 以建全索引）。
2. 后端首次启动时，`DataSeedInitializer` 会幂等核验并自动初始化 3 个角色（`admin` / `operator` / `viewer`）、3 个默认账号（`admin/admin123`、`operator/123456`、`viewer/123456`）、2026 年度日历与默认示范项目。

### 5.3 场景 B：存量老库升级迁移（19 个幂等脚本）

> **升级前务必先做全量备份！**
> ```bash
> mysqldump -u root -p --default-character-set=utf8mb4 --single-transaction --routines --triggers --events --databases ry_loadsim > ry_loadsim_before_upgrade_$(date +%Y%m%d_%H%M%S).sql
> ```

按历史演进顺序执行缺失的增量脚本（所有 `sql/migrate_*.sql` 均支持幂等重复执行）：

| 序号 | 增量 SQL 脚本 | 核心升级内容 | 启动器能否代建 |
| :--- | :--- | :--- | :--- |
| 1 | `sql/migrate_202611_data_quality.sql` | 备份旧表、多表计 `meter_code` 与质量异常表 `load_quality_issue` | 部分 |
| 2 | `sql/migrate_202611_scene_calendar.sql` | `load_project.scene_type` 与项目级日历隔离 | 是 |
| 3 | `sql/migrate_202611_pv_storage.sql` | 光伏测算中心 (`4000`) 与光储测算 (`2007`) | 是 |
| 4 | `sql/migrate_202611_rooftop_pv.sql` | 混凝土屋面光伏评估 (`2008`) | 是 |
| 5 | `sql/migrate_202611_logical_delete.sql` | 全表 `del_flag` + 防冲突 `del_token` | 是 |
| 6 | `sql/migrate_202611_audit_logs.sql` | `sys_logininfor`、`sys_oper_log` 与审计日志菜单 | 是 |
| 7 | `sql/migrate_202611_rbac_permissions.sql` | 细粒度按钮权限补齐 | 是 |
| 8 | `sql/migrate_202611_project_tree.sql` | 项目树形结构与树级汇总导出 (`2009`) | 是 |
| 9 | `sql/migrate_202611_menu_and_datasets.sql` | 分类数据集表 `load_categorized_dataset` 与菜单重构 | 是 |
| 10 | `sql/migrate_202611_weather_grid_index.sql` | **气象网格索引表 `weather_grid_index`** 与光伏计算菜单 (`4003`) | **否（表 DDL 必须手动执行！）** |
| 11 | `sql/migrate_202611_ops_map_config.sql` | 运维地图配置表 `sys_map_config` 与菜单 (`6000`/`6001`) | 是 |
| 12 | `sql/migrate_202611_security_audit_linkage.sql` | `sys_role_project`、`sys_user_project`、`pwd_ver`、`record_hash`、`stale_flag` | 是 |
| 13 | `sql/migrate_202611_user_security_upgrade.sql` | 安全策略表 `sys_security_policy` 与 `sys_user` 全生命周期字段 | 是 |
| 14 | `sql/migrate_202612_menu_and_survey.sql` | Plan A 7 大菜单重排、`load_project_survey`、`load_project_survey_file` | 是 |
| 15 | `sql/migrate_202612_project_location.sql` | `load_project` 省市区/地址/WGS-84 经纬度字段 | 是 |
| 16 | `sql/migrate_202612_survey_share.sql` | 业主免登录收资分享表 `load_project_survey_share` | 是 |
| 17 | `sql/migrate_202612_gis_homepage.sql` | 全域 3D GIS 地图首页菜单 (`900`) 与 `sys_map_config` 扩展配置 | 是 |
| 18 | `sql/migrate_202612_p0_p1_hardening.sql` | P0/P1 安全审计与权限加固补丁 | 是 |
| 19 | `sql/migrate_202612_streetlight_survey.sql` | **路灯普查建档与二期智慧照明 6 张表 (`sl_*`)** 及菜单 `7100/7101/7102` | 是 |
| 20 | `sql/migrate_202612_ai_center.sql` | **AI 智能中心 4 张表 (`ai_*`)**（含查询索引）及菜单 `9000`–`90041` | 是（`AiDataInitializer` 可幂等自建，但生产建议执行 SQL 以补齐辅助索引） |

> **重要提示**：升级完成后，所有在线用户须**退出并重新登录**以刷新角色路由菜单与权限缓存。

---

## 六、 光伏气象数据底座准备与入库（`/pv/generation-estimate` 必需）

由于 `.gitignore` 排除了 `pv-calc-service/data/weather/*.csv`、`*.json` 和 `*.sql`，新环境部署前需准备标准 8760h UTC+8 气象 CSV 并入库索引。

### 6.1 路径前缀三方一致性原则

| 部署形态 | 气象 CSV 实际存放路径 | `--db-path-prefix` 参数 | `PV_WEATHER_BASE_DIR` |
| :--- | :--- | :--- | :--- |
| **Docker Compose 容器** | 宿主机 `/opt/dlmn/weather_data` 挂载到 `/data/weather` | `/data/weather` | `/data/weather` |
| **Linux 原生部署** | `/opt/dlmn/pv-calc-service/data/weather` | `/opt/dlmn/pv-calc-service/data/weather` | `/opt/dlmn/pv-calc-service/data/weather` |
| **Windows 本地开发** | `D:/zdmk/dlmn/pv-calc-service/data/weather` | `D:/zdmk/dlmn/pv-calc-service/data/weather` | `D:/zdmk/dlmn/pv-calc-service/data/weather` |

> 严禁将带 Windows 绝对路径的 `seed_weather_grid_index.sql` 直接导入 Linux 或 Docker 数据库，否则会因路径不存在（404）或不在白名单内（403）导致光伏计算失败。

### 6.2 在线下载 / 离线搬运命令

```bash
# 1. 准备下载脚本虚拟环境
python3 -m venv /tmp/weather-venv
/tmp/weather-venv/bin/pip install -r /opt/dlmn/pv-calc-service/scripts/requirements-weather.txt

# 2. 下载内置 45 个代表性城市点位（Docker 部署示例；原生部署请将 --db-path-prefix 改为原生路径）
mkdir -p /opt/dlmn/weather_data
/tmp/weather-venv/bin/python /opt/dlmn/pv-calc-service/scripts/download_china_weather.py \
  --output-dir /opt/dlmn/weather_data \
  --db-path-prefix /data/weather \
  --output-sql /opt/dlmn/weather_data/seed_weather_grid_index.sql

# 3. 导入索引 SQL 到 MySQL（离线内网部署可将生成目录打包拷入内网后导入）
mysql -u root -p ry_loadsim < /opt/dlmn/weather_data/seed_weather_grid_index.sql
```

校验是否就绪：
```sql
SELECT data_source, status, COUNT(*) AS cnt, MIN(file_path) AS sample_path
FROM ry_loadsim.weather_grid_index
GROUP BY data_source, status;
```

---

## 七、 部署方式一：Docker Compose 容器化部署（推荐）

> **仓库默认编排说明**：仓库现有的 [deploy/docker-compose.yml](../deploy/docker-compose.yml) 已包含 `mysql`、`pv-calc-service`、`backend`、`frontend` 四服务及 License 挂载，但**需要注意三点**：
> 1. 现有 `docker-compose.yml` 使用 `deploy/Dockerfile.backend`（面向**形态 B**），若您的仓库是包含 `loadsim-core/` 的**形态 A** 全源码工程，请将 `backend.build` 改为 `context: ..` + `dockerfile: deploy/Dockerfile.backend.source`；
> 2. 现有 `docker-compose.yml` 未包含可选 `redis` 服务（未启用时自动 Fail-Open）及 `LOADSIM_UPLOAD_DIR` 持久化卷；
> 3. 建议生产环境使用下方**完整 5 服务编排（含 Redis + 附件持久化卷 + 安全端口绑定）**。

### 7.1 准备环境变量与授权文件

```bash
cd /opt/dlmn/deploy
mkdir -p license license-state uploads
# 1. 将厂商签发的 license.lic 放入 deploy/license/license.lic
cp /path/to/license.lic ./license/license.lic

# 2. 创建环境变量文件 .env
cat >.env <<'EOF'
MYSQL_ROOT_PASSWORD=ChangeMe_MysqlRoot_2026!
MYSQL_USER=loadsim
MYSQL_PASSWORD=ChangeMe_Loadsim_2026!
REDIS_PASSWORD=ChangeMe_Redis_2026!
JWT_SECRET=请替换为_openssl_rand_-hex_32_生成的64位随机字符串
WEATHER_DATA_DIR=/opt/dlmn/weather_data
EOF
```

### 7.2 完整 5 服务编排文件 `/opt/dlmn/deploy/docker-compose.full.yml`

> 下方 `backend.build` 默认适配**形态 A（全源码）**；如为形态 B，请将其替换为 `context: ../ruoyi-backend` 与 `dockerfile: ../deploy/Dockerfile.backend`。

```yaml
services:
  mysql:
    image: mysql:8.0
    container_name: ry-loadsim-mysql
    restart: always
    environment:
      TZ: Asia/Shanghai
      MYSQL_ROOT_PASSWORD: ${MYSQL_ROOT_PASSWORD}
      MYSQL_DATABASE: ry_loadsim
      MYSQL_USER: ${MYSQL_USER}
      MYSQL_PASSWORD: ${MYSQL_PASSWORD}
    command:
      - --character-set-server=utf8mb4
      - --collation-server=utf8mb4_general_ci
      - --default-authentication-plugin=mysql_native_password
      - --max_allowed_packet=128M
      - --innodb_buffer_pool_size=512M
    ports:
      - "127.0.0.1:3306:3306"
    volumes:
      - ./mysql_data:/var/lib/mysql
      - ../sql/ry_loadsim_schema.sql:/docker-entrypoint-initdb.d/01_ry_loadsim_schema.sql:ro
      - ../sql/migrate_202611_menu_and_datasets.sql:/docker-entrypoint-initdb.d/02_migrate_menu_and_datasets.sql:ro
      - ../sql/migrate_202612_menu_and_survey.sql:/docker-entrypoint-initdb.d/03_migrate_menu_and_survey.sql:ro
    healthcheck:
      test: ["CMD-SHELL", "mysqladmin ping -h 127.0.0.1 -uroot -p\"$$MYSQL_ROOT_PASSWORD\""]
      interval: 10s
      timeout: 5s
      retries: 10

  redis:
    image: redis:7-alpine
    container_name: ry-loadsim-redis
    restart: always
    command: >
      redis-server
      --requirepass ${REDIS_PASSWORD}
      --maxmemory 256mb
      --maxmemory-policy allkeys-lru
      --appendonly yes
    ports:
      - "127.0.0.1:6379:6379"
    volumes:
      - ./redis_data:/data
    healthcheck:
      test: ["CMD-SHELL", "redis-cli -a \"$$REDIS_PASSWORD\" ping | grep -q PONG"]
      interval: 10s
      timeout: 5s
      retries: 5

  pv-calc-service:
    build:
      context: ../pv-calc-service
      dockerfile: Dockerfile
    container_name: ry-loadsim-pvcalc
    restart: on-failure:5
    environment:
      TZ: Asia/Shanghai
      PV_WEATHER_BASE_DIR: /data/weather
      PV_WEATHER_CACHE_SIZE: "64"
      PV_DEFAULT_GAMMA_PDC: "-0.0035"
      PV_DEFAULT_ETA_INV_NOM: "0.96"
      LOADSIM_LICENSE_PATH: /app/license/license.lic
      UVICORN_WORKERS: "2"
      LOG_LEVEL: INFO
    volumes:
      - ./license:/app/license:ro
      - ${WEATHER_DATA_DIR:-../pv-calc-service/data/weather}:/data/weather:ro
    ports:
      - "127.0.0.1:8001:8000"
    healthcheck:
      test: ["CMD", "curl", "-fsS", "http://127.0.0.1:8000/health"]
      interval: 30s
      timeout: 5s
      retries: 3
      start_period: 15s

  backend:
    build:
      context: ..
      dockerfile: deploy/Dockerfile.backend.source
    container_name: ry-loadsim-backend
    restart: on-failure:5
    depends_on:
      mysql:
        condition: service_healthy
      redis:
        condition: service_healthy
      pv-calc-service:
        condition: service_healthy
    environment:
      TZ: Asia/Shanghai
      SPRING_PROFILES_ACTIVE: mysql
      MYSQL_HOST: mysql
      MYSQL_PORT: 3306
      MYSQL_DB: ry_loadsim
      MYSQL_USER: ${MYSQL_USER}
      MYSQL_PASS: ${MYSQL_PASSWORD}
      JWT_SECRET: ${JWT_SECRET}
      REDIS_HOST: redis
      REDIS_PORT: 6379
      REDIS_PASSWORD: ${REDIS_PASSWORD}
      REDIS_DB: "0"
      PV_CALC_SERVICE_URL: http://pv-calc-service:8000
      PV_CACHE_ENABLED: "true"
      PV_CACHE_TTL_HOURS: "24"
      LOADSIM_UPLOAD_DIR: /app/data/uploads
      LOADSIM_LICENSE_PATH: /app/license/license.lic
      LOADSIM_LICENSE_STATE_PATH: /app/license-state/license.state
      JAVA_OPTS: "-Xms512m -Xmx1024m -XX:+UseG1GC -XX:+UseStringDeduplication -Dfile.encoding=UTF-8"
    volumes:
      - ./license:/app/license:ro
      - ./license-state:/app/license-state
      - ./uploads:/app/data/uploads
      - /etc/machine-id:/etc/machine-id:ro
    ports:
      - "127.0.0.1:8080:8080"

  frontend:
    build:
      context: ../ruoyi-frontend
      dockerfile: ../deploy/Dockerfile.frontend
    container_name: ry-loadsim-frontend
    restart: always
    depends_on:
      - backend
    ports:
      - "80:80"
    volumes:
      - ./nginx.conf:/etc/nginx/conf.d/default.conf:ro
```

### 7.3 启动服务与导入气象索引

```bash
cd /opt/dlmn/deploy
docker compose -f docker-compose.full.yml --env-file .env up -d --build
docker compose -f docker-compose.full.yml ps

# 导入气象网格索引（首次初始化后执行）
docker exec -i ry-loadsim-mysql mysql -u root -p"$(grep MYSQL_ROOT_PASSWORD .env | cut -d= -f2)" ry_loadsim < /opt/dlmn/weather_data/seed_weather_grid_index.sql

# 查看启动与授权校验日志
docker logs -f --tail 100 ry-loadsim-backend
```

---

## 八、 部署方式二：Linux 原生部署（Nginx + Systemd + MySQL + Redis + Python）

### 8.1 安装基础环境与配置数据库/Redis

**Ubuntu / Debian**：
```bash
sudo apt-get update
sudo apt-get install -y openjdk-21-jdk maven nodejs npm python3 python3-venv nginx mysql-server redis-server curl openssl
```
> RHEL / CentOS / Rocky / openEuler 使用 `dnf install -y java-21-openjdk-devel maven nodejs python3 nginx mysql-server redis curl openssl`。

按 [5.1 节](#51-mysql-参数调优与建库账号)与 [5.2 节](#52-场景-a全新空库初始化)完成 MySQL 初始化；配置 `/etc/redis/redis.conf`（`bind 127.0.0.1 ::1`、`requirepass <REDIS_STRONG_PASSWORD>`、`maxmemory 256mb`、`maxmemory-policy allkeys-lru`）并执行 `sudo systemctl enable --now redis-server`。

### 8.2 编译前后端并构建 Python 虚拟环境

```bash
# 1. 编译后端（形态 A 自动从根目录聚合编译；形态 B 自动在 ruoyi-backend 编译）
cd /opt/dlmn/deploy && chmod +x deploy-linux.sh
./deploy-linux.sh build
sudo chmod -R a+rX /opt/dlmn/ruoyi-frontend/dist

# 2. 创建收资附件持久化目录
sudo mkdir -p /opt/dlmn/uploads

# 3. 安装 Python 微服务依赖
cd /opt/dlmn/pv-calc-service
python3 -m venv .venv
.venv/bin/pip install --upgrade pip
.venv/bin/pip install -r requirements.txt
```

### 8.3 部署授权证书并配置 Systemd 服务

按 [第四节](#四-商业授权license首次部署准备)放置 `/etc/loadsim/license.lic` 并准备 `/var/lib/loadsim`；同时按 [第六节](#六-光伏气象数据底座准备与入库pvgeneration-estimate-必需)将气象 CSV 置于 `/opt/dlmn/pv-calc-service/data/weather`。

**1. Python 光伏微服务 `/etc/systemd/system/pv-calc-service.service`（端口 `8001`）**：
```bash
sudo useradd --system --no-create-home --shell /usr/sbin/nologin pvcalc || true
sudo chown -R pvcalc:pvcalc /opt/dlmn/pv-calc-service/data/weather

sudo tee /etc/systemd/system/pv-calc-service.service >/dev/null <<'EOF'
[Unit]
Description=PV Physics Simulation Microservice (FastAPI + pvlib)
After=network.target

[Service]
Type=simple
User=pvcalc
Group=pvcalc
WorkingDirectory=/opt/dlmn/pv-calc-service
Environment="TZ=Asia/Shanghai"
Environment="PV_WEATHER_BASE_DIR=/opt/dlmn/pv-calc-service/data/weather"
Environment="PV_WEATHER_CACHE_SIZE=64"
Environment="PV_DEFAULT_GAMMA_PDC=-0.0035"
Environment="PV_DEFAULT_ETA_INV_NOM=0.96"
Environment="LOADSIM_LICENSE_PATH=/etc/loadsim/license.lic"
Environment="LOG_LEVEL=INFO"
ExecStart=/opt/dlmn/pv-calc-service/.venv/bin/uvicorn app.main:app --host 127.0.0.1 --port 8001 --workers 2
Restart=on-failure
RestartSec=5
RestartPreventExitStatus=78
StandardOutput=append:/var/log/pv-calc-service.log
StandardError=append:/var/log/pv-calc-service.log

[Install]
WantedBy=multi-user.target
EOF
sudo systemctl daemon-reload && sudo systemctl enable --now pv-calc-service
```

**2. Spring Boot 后端 `/etc/systemd/system/ruoyi-loadsim.service`（端口 `8080`）**：
```bash
JWT_SEC=$(openssl rand -hex 32)
sudo tee /etc/systemd/system/ruoyi-loadsim.service >/dev/null <<EOF
[Unit]
Description=RuoYi LoadSim 8760 Hour Integrated Energy Simulation Backend
After=network.target mysql.service redis-server.service pv-calc-service.service
Requires=mysql.service

[Service]
Type=simple
WorkingDirectory=/opt/dlmn/ruoyi-backend
Environment="SPRING_PROFILES_ACTIVE=mysql"
Environment="MYSQL_HOST=127.0.0.1"
Environment="MYSQL_PORT=3306"
Environment="MYSQL_DB=ry_loadsim"
Environment="MYSQL_USER=loadsim"
Environment="MYSQL_PASS=<LOADSIM_DB_PASSWORD>"
Environment="REDIS_HOST=127.0.0.1"
Environment="REDIS_PORT=6379"
Environment="REDIS_PASSWORD=<REDIS_STRONG_PASSWORD>"
Environment="REDIS_DB=0"
Environment="PV_CALC_SERVICE_URL=http://127.0.0.1:8001"
Environment="PV_CACHE_ENABLED=true"
Environment="LOADSIM_UPLOAD_DIR=/opt/dlmn/uploads"
Environment="LOADSIM_LICENSE_PATH=/etc/loadsim/license.lic"
Environment="LOADSIM_LICENSE_STATE_PATH=/var/lib/loadsim/license.state"
Environment="JWT_SECRET=${JWT_SEC}"
ExecStart=/usr/bin/java -Xms512m -Xmx1024m -XX:+UseG1GC -XX:+UseStringDeduplication -Dfile.encoding=UTF-8 -jar /opt/dlmn/ruoyi-backend/target/ruoyi-loadsim-backend.jar
Restart=on-failure
RestartSec=10
RestartPreventExitStatus=78
StandardOutput=append:/var/log/ruoyi-loadsim.log
StandardError=append:/var/log/ruoyi-loadsim.log

[Install]
WantedBy=multi-user.target
EOF
sudo systemctl daemon-reload && sudo systemctl enable --now ruoyi-loadsim
```

### 8.4 配置 Nginx 网关

写入 `/etc/nginx/sites-available/dlmn.conf`（RHEL/CentOS 写入 `/etc/nginx/conf.d/dlmn.conf`）：

```nginx
server {
    listen 80 default_server;
    listen [::]:80 default_server;
    server_name _;

    client_max_body_size 200M;

    gzip on;
    gzip_min_length 1024;
    gzip_types text/plain text/css application/javascript application/json image/svg+xml;

    root /opt/dlmn/ruoyi-frontend/dist;
    index index.html index.htm;

    location / {
        try_files $uri $uri/ /index.html;
    }

    location /assets/ {
        expires 30d;
        add_header Cache-Control "public, immutable";
    }

    location ~ ^/api/ai/.*/stream$ {
        proxy_pass               http://127.0.0.1:8080;
        proxy_http_version       1.1;
        proxy_set_header         Host              $host;
        proxy_set_header         X-Real-IP         $remote_addr;
        proxy_set_header         X-Forwarded-For   $proxy_add_x_forwarded_for;
        proxy_set_header         X-Forwarded-Proto $scheme;
        proxy_set_header         Connection        "";
        proxy_buffering          off;
        proxy_cache              off;
        proxy_read_timeout       600s;
        proxy_send_timeout       600s;
        add_header               X-Accel-Buffering no;
    }

    location /api/ {
        proxy_pass         http://127.0.0.1:8080/api/;
        proxy_http_version 1.1;
        proxy_set_header   Host              $host;
        proxy_set_header   X-Real-IP         $remote_addr;
        proxy_set_header   X-Forwarded-For   $proxy_add_x_forwarded_for;
        proxy_set_header   X-Forwarded-Proto $scheme;
        proxy_connect_timeout 30s;
        proxy_read_timeout    300s;
        proxy_send_timeout    300s;
    }
}
```

启用配置并重载：
```bash
sudo rm -f /etc/nginx/sites-enabled/default
sudo ln -sfn /etc/nginx/sites-available/dlmn.conf /etc/nginx/sites-enabled/dlmn.conf
sudo nginx -t && sudo systemctl enable --now nginx && sudo systemctl reload nginx
```

---

## 九、 部署方式三：本地开发与零依赖 H2 快速体验

### 9.1 H2 内存零依赖模式（无需 MySQL / Redis）

```bash
# 终端 1：先安装 loadsim-core 至本地仓库（形态 A 首次必需）并指定测试/开发 License 启动 H2 模式
mvn clean install -DskipTests -pl loadsim-core
LOADSIM_LICENSE_PATH=/path/to/license.lic LOADSIM_LICENSE_STATE_PATH=./tmp-test.state \
  mvn -f ruoyi-backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=h2"

# 终端 2：启动前端 Vite 开发服务（端口 8088，自动代理 /api -> 127.0.0.1:8080）
cd ruoyi-frontend && npm install && npm run dev
```

### 9.2 本地全功能联调（Windows PowerShell 示例）

```powershell
# 1. 启动 Python 微服务（端口 8001）
cd pv-calc-service
$env:PV_WEATHER_BASE_DIR="D:/zdmk/dlmn/pv-calc-service/data/weather"
$env:LOADSIM_LICENSE_PATH="D:/zdmk/dlmn/tools/release-out/DEV_LOCAL_license.lic"
.\.venv\Scripts\python -m uvicorn app.main:app --host 0.0.0.0 --port 8001

# 2. 启动后端（MySQL 模式，端口 8080）
$env:LOADSIM_LICENSE_PATH="D:/zdmk/dlmn/tools/release-out/DEV_LOCAL_license.lic"
$env:LOADSIM_LICENSE_STATE_PATH="D:/zdmk/dlmn/tmp-license.state"
mvn -f ruoyi-backend/pom.xml spring-boot:run

# 3. 启动前端（端口 8088）
npm --prefix ruoyi-frontend run dev
```

---

## 十、 部署验证与全功能验收清单

### 10.1 自动化回归测试套件

```bash
# 1. 后端全量 16 个测试类（需传入有效 License 路径）
LOADSIM_LICENSE_PATH=/path/to/license.lic LOADSIM_LICENSE_STATE_PATH=/tmp/loadsim-test.state \
  mvn -f ruoyi-backend/pom.xml test

# 2. 前端 8 个单元测试文件（工具与 SCADA 字号配置）
node --test ruoyi-frontend/src/utils/__tests__/*.test.mjs ruoyi-frontend/src/views/loadsim/scada/__tests__/*.test.mjs

# 3. 前端生产构建检查
npm --prefix ruoyi-frontend run build

# 4. Python 气象下载脚本（8 项）与计算微服务测试
python -m unittest discover -s pv-calc-service/scripts -p "test_*.py" -v
pv-calc-service/.venv/bin/pytest -o cache_dir=pv-calc-service/.pytest_cache pv-calc-service/tests -v
```

### 10.2 服务探活与 API 冒烟测试

> 后端未引入 Spring Boot Actuator（无 `/actuator/health`），请使用 `/api/auth/login` 与 `/api/license/status` 验活。

```bash
# 1. Python 微服务探活
curl -fsS http://127.0.0.1:8001/health

# 2. Redis 探活（如已启用）
redis-cli -a "<REDIS_STRONG_PASSWORD>" ping

# 3. 登录获取 JWT
LOGIN_JSON=$(curl -fsS -X POST http://127.0.0.1/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"<ADMIN_PASSWORD>"}')
TOKEN=$(echo "$LOGIN_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['data']['token'])")

# 4. 验证授权状态与气象网格索引
curl -fsS http://127.0.0.1/api/license/status -H "Authorization: Bearer $TOKEN"
curl -fsS http://127.0.0.1/api/pv/weather-grids -H "Authorization: Bearer $TOKEN" | head -c 300
```

### 10.3 全功能端到端人工验收清单

| 序号 | 验收模块 | 操作要点 | 预期通过标准 |
| :--- | :--- | :--- | :--- |
| 1 | **授权与安全策略** | 登录查看顶部横幅；用 `operator` / `viewer` 验证权限；测试项目级 `data_scope` | 授权状态正常或按规则展示预警横幅；项目数据严格隔离；改密后旧 Token 立即失效。 |
| 2 | **项目前期收资与外链** | 编辑学校/医院/机关收资表、上传照片附件、生成业主外链并在无登录态浏览器打开填报 | 附件持久化落盘且可预览下载；外链自动保存草稿并回显；一键同步项目与寒暑假日历成功。 |
| 3 | **电力负荷分析** | 导入 `sample_data/2026-07-21_表计1/2`、累加、质量扫描、8760 模拟与下游联动同步 | 同刻相加精准；异常日可处置；8760 模拟及导出 CSV 完整无缺时，下游光储与屋面自动感知更新。 |
| 4 | **专项改造计算** | 打开热泵/节水/照明/其他工作台；测试热泵 12 时段电费测算 | 自动显示收资摸底指标；12 时段能耗电费计算与光储联动同步。 |
| 5 | **屋面排布与卫星测量** | 测试矩形、异形多边形排布及多栋楼合并；打开谷歌地球测量窗描点回填 | 生成 1:1 CAD SVG 排布图；测量窗口可拖拽缩放且尺寸/坐标正确回填。 |
| 6 | **光伏物理计算与联动** | 在 `/pv/generation-estimate` 选点仿真并点击「同步至基准库」；二次同参重算 | 第二次请求 Redis 命中 (`cacheHit=true`)；`PV_BASELINE` 自动入库且 `PV_STORAGE` 同步更新。 |
| 7 | **源网荷储与树级汇总** | 运行 8760 联合测算；打开「项目综合汇总与总表」并导出多 Sheet Excel | 三种分账口径总账恒等；上级分组递归汇总正确，Excel 导出无错列。 |
| 8 | **组态画布与运维地图** | 打开 `/scada-canvas` 保存 2D/3D 方案；在 `/ops/map-manage` 启停高德 Key | 3D WebGL 正常渲染；高德 Key 保存/停用后光伏及项目选点页实时同步显隐。 |
| 9 | **防篡改审计日志** | 访问 `/system/loginlog` 与 `/system/operlog` | 操作记录包含项目名称快照，摘要校验列显示验证通过。 |

---

## 十一、 日常运维、备份恢复与故障排查

### 11.1 日常巡检与备份恢复

- **巡检命令**：
  - Docker：`docker compose -f docker-compose.full.yml ps` & `docker logs -f --tail 100 ry-loadsim-backend`
  - Systemd：`systemctl status mysql redis-server pv-calc-service ruoyi-loadsim nginx` & `tail -f /var/log/ruoyi-loadsim.log /var/log/pv-calc-service.log`
- **双维度备份**：每日定期备份 **MySQL (`ry_loadsim`)** 与 **收资附件目录 (`LOADSIM_UPLOAD_DIR`)**（如 `/opt/dlmn/uploads` 或 `deploy/uploads/`），以免恢复数据库后附件文件缺失：
  ```bash
  # 数据库备份示例
  mysqldump --defaults-extra-file=/root/.my.cnf --default-character-set=utf8mb4 \
    --single-transaction --routines --triggers --events --databases ry_loadsim \
    | gzip -c > /opt/backups/ry_loadsim_$(date +%Y%m%d_%H%M%S).sql.gz
  # 附件目录备份示例
  tar -czf /opt/backups/uploads_$(date +%Y%m%d).tar.gz -C /opt/dlmn uploads
  ```
- **安全加固**：上线后立即修改 `admin`/`operator`/`viewer` 默认密码；覆盖 `JWT_SECRET`；仅对外开放 `80`/`443` 端口；启用 HTTPS；锁定 `PV_WEATHER_BASE_DIR`。

### 11.2 常见故障排查指南

| 现象 / 报错信息 | 根因分析 | 排查与解决方法 |
| :--- | :--- | :--- |
| **进程启动即退出且退出码为 `78`（`L001`~`L006`）** | 商业 License 校验未通过 | 查看日志错误码：`L001` 缺文件、`L002` 签名损坏、`L003` 过期、`L004` 硬件指纹不匹配（检查容器是否挂载 `/etc/machine-id`）、`L006` 时间回调超过 24h。详查 [LICENSE_DEPLOYMENT_AND_USAGE.md](./LICENSE_DEPLOYMENT_AND_USAGE.md)。 |
| **接口返回 `[授权受限 L005]`** | 当前 `license.lic` 未购买该模块 | 确认购买模块是否涵盖 `loadsim` / `pvstorage` / `rooftop` / `pvestimate`。 |
| **形态 A Docker 构建后端报 `Could not find artifact com.ruoyi:loadsim-core`** | 错用了面向形态 B 的 `Dockerfile.backend` | 改为使用 `context: ..` 与 `dockerfile: deploy/Dockerfile.backend.source`。 |
| **收资附件上传成功但重启/重建容器后无法下载（404）** | 未持久化挂载 `LOADSIM_UPLOAD_DIR` | 在容器编排中挂载 `./uploads:/app/data/uploads` 并设置 `LOADSIM_UPLOAD_DIR=/app/data/uploads`。 |
| **业主外链 `/survey-share/:token` 提示失效或无权限上传** | 分享未启用、已过期或令牌已重置 | 在「项目收资情况表 → 免登录分享」检查启用状态、有效期与「允许业主上传附件」开关，确认使用最新生成链接。 |
| **刷新非首页返回 `404` / 上传报 `413` / 保存大图组态报 `Packet too large`** | Nginx SPA 回退 / 请求体上限 / MySQL 数据包上限 | 确认 Nginx 含 `try_files $uri $uri/ /index.html;` 与 `client_max_body_size 200M;`；MySQL 设置 `max_allowed_packet = 128M`。 |
| **光伏计算报 `Table 'ry_loadsim.weather_grid_index' doesn't exist`** | 老库升级漏执行建表脚本 | 手动执行 `mysql -u root -p ry_loadsim < sql/migrate_202611_weather_grid_index.sql`。 |
| **光伏计算返回 `403` 或 `404`（气象文件）** | 数据库 `file_path` 与 `PV_WEATHER_BASE_DIR` 不一致 | 核对 `weather_grid_index.file_path` 前缀与运行环境实际目录完全一致。 |
| **光伏计算报 `503` 无法连接微服务** | `pv-calc-service` 未启动或 `8000`/`8001` 端口错配 | 检查 `/health` 接口，对齐 `PV_CALC_SERVICE_URL`（原生 `8001` / Docker `http://pv-calc-service:8000`）。 |
| **未启用 Redis 是否会崩溃？** | 已内置 Fail-Open 降级 | 不会崩溃，日志提示降级后直连计算；恢复 Redis 后自动恢复 24h 缓存。 |
| **升级后看不到新菜单或高德地图不显示** | 前端菜单缓存未刷新 / 未在运维管理启用地图 | 退出重新登录刷新菜单；管理员前往「运维管理 → 地图管理」配置并启用高德 Key。 |
| **AI 网关管理页提示 `decryptWarning` 且密钥解密失败** | 容器重建或密钥变更导致 `api_key_enc` 与主密钥不匹配 | 固定 `LOADSIM_AI_CRYPTO_KEY` 或持久化挂载 `./data/ai-secret.key`；若旧密钥丢失请在「AI 智能中心 → 网关与模型」重填并保存 `API Key`。 |
| **AI 在线调测台整段卡顿不逐字流式输出** | Nginx 启用了代理缓冲或缺少 SSE 专属匹配段 | 确认 Nginx（含 HTTPS 443 模板及原生配置）已在 `location /api/` 前添加 `location ~ ^/api/ai/.*/stream$`（`proxy_buffering off`、`proxy_cache off`、`read_timeout 600s`）。 |
