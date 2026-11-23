# 综合能源负荷模拟与光储荷评估系统 — 全量部署文档

本文档基于项目当前完整功能（**6 大一级业务中心、20 个前端功能页、Spring Boot 2.7 后端、Vue 3 + Three.js 前端、Python FastAPI + pvlib 纯光伏物理仿真微服务 `pv-calc-service`、MySQL 8.0+ 数据库、Redis 缓存与离线气象数据下载脚本**）编写，覆盖**Docker Compose 容器化部署（推荐）**、**Linux 原生 Systemd + Nginx 部署**、**本地开发 / H2 零依赖快速体验**、**数据库初始化与升级**、**气象数据底座准备**、**验证验收**及**故障排查**全流程。

> 相关专项文档：
> - 整体架构与算法逻辑：[SYSTEM_ARCHITECTURE_AND_LOGIC.md](./SYSTEM_ARCHITECTURE_AND_LOGIC.md)
> - 纯光伏物理仿真微服务专项说明：[PV_GENERATION_ESTIMATION.md](./PV_GENERATION_ESTIMATION.md)

---

## 一、 系统功能清单与部署架构拓扑

### 1.1 六大业务中心与组件依赖矩阵

部署前请先对照各功能模块的服务依赖，明确强依赖与可选依赖项：

| 一级业务中心 | 二级菜单 / 前端路由 | 依赖组件 | 关键部署要求说明 |
| :--- | :--- | :--- | :--- |
| **1. 项目管理中心** | 项目树形管理 (`/loadsim/project-manage`)<br/>项目树级统计与总表 (`/loadsim/tree-summary`)<br/>工作日历与节假日 (`/loadsim/calendar-config`) | 前端 + 后端 + MySQL | 支持多级树形汇总与多 Sheet 流式 Excel 导出（Apache POI SXSSF）；首次启动由 `DataSeedInitializer` 自动初始化 2026 日历与示范项目。 |
| **2. 电力负荷中心** | 电力负荷数据管理 (`/loadsim/raw-import`)<br/>同一时刻负荷累加 (`/loadsim/aggregation`)<br/>数据质量检查 (`/loadsim/data-quality`)<br/>8760小时时序模拟 (`/loadsim/simulation-8760`) | 前端 + 后端 + MySQL | 支持多文件 CSV/Excel 上传（后端单文件上限 `50MB`、单次请求上限 `200MB`）；大跨度 8760 计算需保证 Nginx `proxy_read_timeout >= 300s`。 |
| **3. 热泵管理中心** | 热泵负荷数据管理 (`/heatpump/data-manage`)<br/>热泵策略与电费测算 (`/heatpump/strategy-calc`) | 前端 + 后端 + MySQL | `load_categorized_dataset` 表由建表脚本或后端启动器幂等创建；与项目日历及光储策略双向同步。 |
| **4. 光伏测算中心** | 光伏出力数据管理 (`/pv/baseline-data`)<br/>混凝土屋面光伏评估 (`/loadsim/rooftop-pv`)<br/>光储荷情况测算 (`/loadsim/pv-storage`)<br/>内置曲线参数管理 (`/pv/builtin-curves`) | 前端 + 后端 + MySQL | 屋面 1:1 CAD SVG 排布、多栋楼合并、光储 8760 状态机测算与内置基准曲线配置均在 Java 后端完成，不依赖 Python 微服务。 |
| **4. 光伏测算中心（物理仿真）** | **光伏发电量测算 (`/pv/generation-estimate`)** | 前端 + 后端 + MySQL (`weather_grid_index`) + **Python `pv-calc-service` + 本地气象 CSV** + Redis（可选） | **强依赖** Python 计算微服务与本地标准化 8760h UTC+8 气象 CSV（及数据库索引表 `weather_grid_index`）；Redis 不可用时自动 Fail-Open 降级直连计算；高德地图 Key 可选，默认免 Key 离线中国经纬图。 |
| **5. 组态画布中心** | 组态画布编辑与展示 (`/scada-canvas`) | 前端（含 Three.js 3D）+ 后端 + MySQL | 画布背景图片裁剪与配置以 JSON 存入 `load_project_module_config.config_json`（`LONGTEXT`），MySQL 须配置 `max_allowed_packet >= 128M`；3D 视图需现代浏览器支持 WebGL 2。 |
| **6. 系统管理** | 用户管理 (`/system/user`)<br/>角色管理 (`/system/role`)<br/>菜单管理 (`/system/menu`)<br/>登录日志 (`/system/loginlog`)<br/>操作日志 (`/system/operlog`) | 前端 + 后端 + MySQL | 无状态 JWT + Spring Security RBAC 权限控制；内置登录失败锁定（默认 5 次锁定 10 分钟）与操作审计日志。 |

### 1.2 全功能部署拓扑图

```mermaid
flowchart LR
    U["用户浏览器<br/>Vue 3 + ECharts 5 + Three.js 3D"] -->|"HTTP/HTTPS :80 / :443"| NG["Nginx 反向代理网关<br/>静态托管 dist + SPA 回退"]
    NG -->|"/ 静态资源 & History 路由"| DIST["前端构建产物<br/>ruoyi-frontend/dist"]
    NG -->|"/api/* (client_max_body_size 200M)"| SB["Spring Boot 2.7 后端<br/>ruoyi-loadsim-backend :8080"]
    SB -->|"JDBC :3306"| DB[("MySQL 8.0+<br/>ry_loadsim")]
    SB <-->|"可选 24h 缓存 / Fail-Open :6379"| RD[("Redis 6/7<br/>pv:estimate:v1:*")]
    SB -->|"WebClient POST /api/v1/pv/simulate"| PY["Python 光伏物理计算微服务<br/>pv-calc-service :8000 / :8001"]
    PY -->|"只读挂载 + mtime LRU 缓存"| CSV[("本地 / 共享气象 CSV<br/>8760h UTC+8")]
    DL["离线气象下载工具<br/>download_china_weather.py"] -->|"下载标准化 CSV + 生成入库 SQL"| CSV
    DL -->|"写入索引 weather_grid_index"| DB
```

### 1.3 服务与端口规划表

| 服务名称 | 进程 / 容器标识 | 监听端口 | 是否建议对外开放 | 作用与注意事项 |
| :--- | :--- | :--- | :--- | :--- |
| **Nginx 网关** | `nginx` / `ry-loadsim-frontend` | `80` / `443` | **是**（唯一推荐入口） | 托管 Vue 3 静态文件、`try_files` SPA 回退、反代 `/api/` 至后端，支持 `200M` 上传与 `300s` 读超时。 |
| **Spring Boot 后端** | `ruoyi-loadsim` / `ry-loadsim-backend` | `8080` | 否（仅内网 / 本机） | 核心业务 REST API、负荷 8760、热泵、屋面/光储、组态持久化、RBAC 鉴权与审计。 |
| **Python 光伏微服务** | `pv-calc-service` | 容器内 `8000`<br/>宿主机推荐 `8001` | 否（仅内网 / 本机） | 基于 `pvlib-python` 的无状态 8760h 光伏发电量物理仿真；`application.yml` 默认连接 `http://127.0.0.1:8001`。 |
| **MySQL 数据库** | `mysql` / `ry-loadsim-mysql` | `3306` | 否（仅内网 / 本机） | 业务数据、项目树、8760 序列、气象网格索引与系统权限/审计日志持久化。 |
| **Redis 缓存** | `redis` / `ry-loadsim-redis` | `6379` | 否（仅内网 / 本机） | **可选但推荐**：缓存 `/api/pv/estimate` 测算结果（TTL 24h）；Redis 未启动时后端自动 Fail-Open 降级。 |

> **端口特别提示**：`ruoyi-backend/src/main/resources/application.yml` 中 `PV_CALC_SERVICE_URL` 的默认值为 `http://127.0.0.1:8001`（本地宿主机默认使用 `8001` 以避开常见 `8000` 端口冲突），而 `pv-calc-service/Dockerfile` 容器内监听 `8000`。容器编排部署时，请将后端环境变量 `PV_CALC_SERVICE_URL` 显式设为 `http://pv-calc-service:8000`；Linux 原生部署时保持 `127.0.0.1:8001` 对齐即可。

---

## 二、 软硬件环境与前置依赖

### 2.1 服务器资源配置建议

| 档位 | CPU / 内存 / 磁盘 | 组件内存建议配额 | 适用场景 |
| :--- | :--- | :--- | :--- |
| **最小 / 演示配置** | 2 vCPU / 4 GiB RAM（或 2 GiB RAM + 2 GiB Swap） / 40 GB SSD | JVM：`-Xms256m -Xmx768m`<br/>MySQL：`innodb_buffer_pool_size = 256M`<br/>`UVICORN_WORKERS=1~2`<br/>Redis：`maxmemory 128mb` | 单项目演示、测试验证、小规模并发访问（注意 2 GiB 内存机器务必配置 Swap 防编译或大计算 OOM） |
| **推荐生产配置** | 4 vCPU / 8 GiB+ RAM / 50 GB+ SSD | JVM：`-Xms512m -Xmx2048m`<br/>MySQL：`innodb_buffer_pool_size = 1G~2G`<br/>`UVICORN_WORKERS=2~4`<br/>Redis：`maxmemory 256mb~512mb`（`allkeys-lru`） | 多项目并发 8760 模拟、多栋楼屋面评估、多人同时操作 3D 组态与光伏仿真 |

### 2.2 基础软件版本要求

以下版本与仓库构建文件（[pom.xml](../ruoyi-backend/pom.xml)、[package.json](../ruoyi-frontend/package.json)、[pv-calc-service/Dockerfile](../pv-calc-service/Dockerfile)）严格对齐：

| 组件 | 要求版本 | 说明 |
| :--- | :--- | :--- |
| **JDK** | **OpenJDK 8 (`1.8`)** | 编译需 JDK 8（`maven-compiler-plugin` source/target=1.8），运行需 JRE 8+（容器镜像 `eclipse-temurin:8-jre`） |
| **Maven** | **3.8+** | 后端编译打包（容器镜像 `maven:3.8.8-eclipse-temurin-8`） |
| **Node.js & npm** | **Node.js 20 LTS** | 前端 Vite 5.2 + Vue 3.4 + Element Plus + ECharts 5 + Three.js 0.187 构建（容器镜像 `node:20-alpine`） |
| **Python** | **3.11+** | 运行 `pv-calc-service`（镜像 `python:3.11-slim`）及气象离线下载脚本；需安装 `requirements.txt`（核心含 `fastapi`、`uvicorn[standard]`、`pydantic>=2.8`、`pvlib>=0.11`、`pandas`、`numpy`、`scipy`） |
| **MySQL** | **8.0+**（兼容 **8.4**） | 生产数据库；若使用 MySQL 8.4，注意 8.4 已移除 `--default-authentication-plugin` 启动参数 |
| **Redis** | **6.2+ / 7.x**（可选） | 光伏发电量测算 24 小时结果缓存；不启用时可将 `PV_CACHE_ENABLED=false` |
| **Nginx** | **1.24+** | 静态托管与 `/api/` 反向代理 |
| **Docker** | **Docker 24+ & Compose v2** | 若采用容器化一键部署 |

### 2.3 网络与客户端约束

- **纯内网离线能力**：系统核心业务、免 Key 中国经纬交互选点图（内置 ECharts 轮廓）以及本地气象库 `pvlib` 仿真均**不依赖外网**，可全离线部署在内网/政企专网中。
- **外网访问场景**：仅在运行 `download_china_weather.py` 在线抓取 PVGIS / NREL NSRDB 气象数据时需要服务器访问外网；仅在用户在前端切换到「高德在线地图」且配置高德 Key 时需要客户端访问 `webapi.amap.com`。
- **浏览器要求**：建议使用最新版 Chrome / Edge / Firefox，开启硬件加速与 WebGL 2 以获得最佳 Three.js 3D 组态画布体验。

---

## 三、 核心配置项与环境变量总览

### 3.1 Spring Boot 后端配置（`ruoyi-backend/src/main/resources/application.yml`）

| 环境变量 | 对应配置键 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | `spring.profiles.active` | `mysql` | 运行环境配置：`mysql`（生产/常规）或 `h2`（内存零依赖演示/测试） |
| `MYSQL_HOST` | `spring.datasource.url` | `127.0.0.1` | MySQL 主机地址（Docker Compose 中设为 `mysql`） |
| `MYSQL_PORT` | `spring.datasource.url` | `3306` | MySQL 端口 |
| `MYSQL_DB` | `spring.datasource.url` | `ry_loadsim` | 数据库名 |
| `MYSQL_USER` | `spring.datasource.username` | `root` | 数据库用户名（生产建议创建专用账号） |
| `MYSQL_PASS` | `spring.datasource.password` | `root` | 数据库密码（**生产必改**） |
| `JWT_SECRET` | `token.secret` | 内置开发默认串 | HMAC-SHA256 签名密钥，**生产强烈建议覆盖为 64 位以上随机字符串**（可用 `openssl rand -hex 32` 生成） |
| `REDIS_HOST` | `spring.redis.host` | `127.0.0.1` | Redis 主机地址（Docker Compose 中设为 `redis`） |
| `REDIS_PORT` | `spring.redis.port` | `6379` | Redis 端口 |
| `REDIS_PASSWORD` | `spring.redis.password` | 空 | Redis 访问密码（若未设密码留空即可） |
| `REDIS_DB` | `spring.redis.database` | `0` | Redis 数据库索引 |
| `PV_CALC_SERVICE_URL` | `pv.estimate.python-service-url` | `http://127.0.0.1:8001` | Python 光伏物理计算微服务地址；Docker 网络内应设为 `http://pv-calc-service:8000` |
| `PV_CALC_CONNECT_TIMEOUT_MS` | `pv.estimate.connect-timeout-ms` | `5000` | 连接 Python 微服务超时（毫秒） |
| `PV_CALC_READ_TIMEOUT_MS` | `pv.estimate.read-timeout-ms` | `30000` | 读取 Python 仿真响应超时（毫秒） |
| `PV_CALC_MAX_RETRIES` | `pv.estimate.max-retries` | `1` | 瞬时 5xx / 网络抖动重试次数 |
| `PV_CACHE_ENABLED` | `pv.estimate.cache-enabled` | `true`（`h2` 下 `false`） | 是否开启光伏测算 Redis 缓存 |
| `PV_CACHE_TTL_HOURS` | `pv.estimate.cache-ttl-hours` | `24` | Redis 缓存过期时间（小时） |

> **其余内置固定配置（`application.yml`）**：
> - 服务端口：`server.port = 8080`；上传限制：`max-file-size = 50MB`、`max-request-size = 200MB`；时区：`GMT+8`。
> - 安全策略：`token.expireMinutes = 480`（8 小时）、`token.maxRetryCount = 5`（连续错误 5 次锁定）、`token.lockMinutes = 10`（锁定 10 分钟）。
> - 空间匹配：`pv.estimate.bounding-box-deg = 2.0`、`pv.estimate.max-match-distance-km = 1000.0`、`pv.estimate.cache-key-prefix = pv:estimate:v1:`。

### 3.2 Python 光伏计算微服务配置（`pv-calc-service/app/config.py`）

| 环境变量 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `PV_WEATHER_BASE_DIR` | 空（Dockerfile 默认 `/data/weather`） | **生产强烈建议设置**：限制允许读取的气象 CSV 根目录，防止路径穿越；超出目录请求返回 `403` |
| `PV_WEATHER_CACHE_SIZE` | `64` | 进程内 `(resolved_path, mtime_ns, size)` LRU 缓存最大气象文件数（设为 `0` 禁用缓存） |
| `PV_DEFAULT_GAMMA_PDC` | `-0.0035` | 组件功率温度系数（`/°C`） |
| `PV_DEFAULT_ETA_INV_NOM` | `0.96` | 逆变器标称效率（校验范围 `[0.5, 1.0]`） |
| `LOG_LEVEL` | `INFO` | 日志级别（`DEBUG` / `INFO` / `WARNING` / `ERROR`） |
| `UVICORN_WORKERS` | `2`（Dockerfile） | Uvicorn 工作进程数；单机低配可调为 `1`，多核生产可调为 `2~4` |

### 3.3 Vue 3 前端构建期变量（`ruoyi-frontend`）

| 变量名 | 是否必填 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `VITE_AMAP_KEY` | 否 | 空 | 可选的高德地图 Web 端 JS API Key。不配置时，光伏测算页面默认使用内置**免 Key 离线中国经纬交互图**，且仍可在界面输入框临时填入 Key。 |
| `VITE_AMAP_SECURITY_CODE` | 否 | 空 | 高德 Web JS API 2.0 配套安全密钥（与 `VITE_AMAP_KEY` 配合使用）。 |

> 注意：`ruoyi-frontend/src/api/loadsim.js` 中 Axios `baseURL` 固定为 `/api`，**不依赖**后端域名硬编码。生产环境由 Nginx 反代 `/api/` 至后端，开发环境由 `vite.config.js` 代理 `/api` 至 `http://127.0.0.1:8080`。

### 3.4 气象下载脚本常用环境变量与参数（`pv-calc-service/scripts/download_china_weather.py`）

| 环境变量 / 参数 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `NREL_API_KEY` / `--nrel-api-key` | 空 | 可选：配置后中国中东部（经度 `>= 80°E`）优先抓取 NSRDB Himawari TMY（4km），失败自动降级 PVGIS；留空则全部使用免费免 Key 的 PVGIS 5.3 TMY |
| `NREL_EMAIL` / `--nrel-email` | `pv-sim@example.com` | NREL 注册邮箱（仅使用 NSRDB 时需要） |
| `--regions-csv` | `scripts/data/china_regions_sample.csv` | WGS-84 行政区划点位 CSV（内置 45 个代表性省会及新疆西部点位，可扩展为全国地级市/区县） |
| `--output-dir` | `pv-calc-service/data/weather` | 标准化 8760h CSV 本地输出目录 |
| `--db-path-prefix` | `/data/weather` | **极其重要**：写入 `weather_grid_index.file_path` 字段的路径前缀，必须与运行期 `pv-calc-service` 看到的实际目录一致 |
| `--output-sql` | 无 | 导出幂等 `INSERT ... ON DUPLICATE KEY UPDATE` SQL 文件（如 `seed_weather_grid_index.sql`） |
| `--mysql-host` 等 | 读取 `MYSQL_*` 环境变量 | 传入 `--mysql-host` 时直接将索引写入 MySQL `weather_grid_index` 表 |

---

## 四、 数据库初始化与历史版本增量升级

### 4.1 MySQL 参数调优与建库账号

在 MySQL 配置目录（如 `/etc/mysql/mysql.conf.d/99-loadsim.cnf` 或 `/etc/my.cnf.d/99-loadsim.cnf`）写入以下配置并重启 MySQL：

```ini
[mysqld]
character-set-server = utf8mb4
collation-server = utf8mb4_general_ci
max_allowed_packet = 128M
innodb_buffer_pool_size = 512M
innodb_log_buffer_size = 16M
max_connections = 150
```

> 说明：`max_allowed_packet = 128M` 用于保障 8760 小时批量插入及组态画布含内嵌背景图片的大体积 JSON 正常入库。若内存充足（8 GiB+），建议将 `innodb_buffer_pool_size` 调整为 `1G~2G`。
> 若使用 **MySQL 8.4**：请勿在配置或命令行中传入 `--default-authentication-plugin=mysql_native_password`（MySQL 8.4 已移除该参数，传入会导致服务无法启动）。

初始化业务库与专用账号（请替换 `<STRONG_PASSWORD>` 为实际高强度密码）：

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

### 4.2 场景 A：全新空库初始化

1. 导入全量建表脚本 [sql/ry_loadsim_schema.sql](../sql/ry_loadsim_schema.sql)（包含 `load_project`、`load_import_batch`、`load_raw_data`、`load_aggregated_data`、`load_sim_task`、`load_simulated_8760`、`sys_load_calendar`、`sys_menu`、`load_quality_issue`、`sys_user`、`sys_role`、`sys_user_role`、`sys_role_menu`、`manual_day_data`、`load_project_module_config`、`sys_logininfor`、`sys_oper_log`、`weather_grid_index` 共 18 张表及初始菜单）：
   ```bash
   mysql -u root -p < /opt/dlmn/sql/ry_loadsim_schema.sql
   ```
2. 执行六大中心菜单重构与分类时序数据集表脚本 [sql/migrate_202611_menu_and_datasets.sql](../sql/migrate_202611_menu_and_datasets.sql)，以及气象网格菜单/权限脚本 [sql/migrate_202611_weather_grid_index.sql](../sql/migrate_202611_weather_grid_index.sql)：
   ```bash
   mysql -u root -p ry_loadsim < /opt/dlmn/sql/migrate_202611_menu_and_datasets.sql
   mysql -u root -p ry_loadsim < /opt/dlmn/sql/migrate_202611_weather_grid_index.sql
   ```
3. 启动 Spring Boot 后端时，`DataSeedInitializer` 也会自动执行幂等核验：
   - 补建缺失表（`manual_day_data`、`load_project_module_config`、`load_categorized_dataset`、`sys_logininfor`、`sys_oper_log`）；
   - 将菜单对齐为 6 大一级中心、20 个前端页面及按钮权限；
   - 若角色/用户表为空，自动初始化 3 个角色与 3 个默认账号：
     - `admin` / `admin123`（超级管理员，全权限）
     - `operator` / `123456`（负荷分析员，业务读写与测算）
     - `viewer` / `123456`（只读访客，查看与报表导出）
   - 若项目表为空，自动初始化「乌拉特后旗」树形根节点及 2 个示例项目（含 `2026-07-21` 样本数据与 8760 基准模拟任务）。

### 4.3 场景 B：存量老库升级迁移

> **升级前务必先做全量备份！**
> ```bash
> mysqldump -u root -p --default-character-set=utf8mb4 --single-transaction --routines --triggers --events --databases ry_loadsim > ry_loadsim_before_upgrade_$(date +%Y%m%d_%H%M%S).sql
> ```

`sql/` 目录下所有 `migrate_202611_*.sql` 脚本均已做幂等处理，建议按功能演进顺序依次执行：

| 序号 | 增量 SQL 脚本 | 升级内容摘要 | 是否可由后端启动器替代 |
| :--- | :--- | :--- | :--- |
| 1 | `sql/migrate_202611_data_quality.sql` | 备份旧表并补充多表计 `meter_code` 与 `load_quality_issue` 质量检查表 | 部分（不建备份表） |
| 2 | `sql/migrate_202611_scene_calendar.sql` | 为 `load_project` 增 `scene_type`，升级 `sys_load_calendar` 支持项目级隔离 | 是（`DataSeedInitializer` 幂等补齐） |
| 3 | `sql/migrate_202611_pv_storage.sql` | 注册「光伏测算中心 (`4000`)」与「光储荷情况测算 (`2007`)」及角色授权 | 是 |
| 4 | `sql/migrate_202611_rooftop_pv.sql` | 注册「混凝土屋面光伏评估 (`2008`)」及角色授权 | 是 |
| 5 | `sql/migrate_202611_logical_delete.sql` | 为全部业务表添加 `del_flag` 与唯一键防冲突 `del_token` | 是 |
| 6 | `sql/migrate_202611_audit_logs.sql` | 新建 `sys_logininfor`、`sys_oper_log` 表并注册日志审计菜单 | 是 |
| 7 | `sql/migrate_202611_rbac_permissions.sql` | 补齐角色/菜单删除及屋面/组态编辑删除等细粒度按钮权限 | 是 |
| 8 | `sql/migrate_202611_project_tree.sql` | `load_project` 增加树形字段、建立默认树根并注册「项目树级统计与总表 (`2009`)」 | 是 |
| 9 | `sql/migrate_202611_menu_and_datasets.sql` | 新建 `load_categorized_dataset` 表、重构六大一级菜单与热泵/光伏数据管理菜单 | 是 |
| 10 | `sql/migrate_202611_weather_grid_index.sql` | **新建 `weather_grid_index` 气象网格索引表**并注册「光伏发电量测算 (`4003`)」菜单 | **否（表 DDL 必须手动执行！）** |

> **关键警示**：`DataSeedInitializer` 仅自动维护 `4003` 菜单项，**不会自动创建 `weather_grid_index` 表**。存量数据库升级时，**必须手动执行 `sql/migrate_202611_weather_grid_index.sql`**！
> 此外，菜单或权限变更后，已在线用户的角色/菜单缓存不会立即刷新，需**退出后重新登录**方可看到最新侧边栏菜单。

---

## 五、 光伏气象数据底座准备与入库（`/pv/generation-estimate` 必需）

由于仓库 `.gitignore` 已排除 `pv-calc-service/data/weather/*.csv`、`*.json` 和 `*.sql`，全新检出代码或新部署服务器时，**必须单独准备标准 8760h 气象 CSV 文件并写入 `weather_grid_index` 表**，否则「光伏发电量测算」页面会提示无可用气象网格。

### 5.1 关键原则：路径前缀必须三方一致

无论采用 Docker 还是原生部署，以下三者的目录指向**必须完全吻合**：

| 部署形态 | 气象 CSV 实际存放路径 | 下载脚本 `--db-path-prefix` 参数 | `pv-calc-service` 环境变量 `PV_WEATHER_BASE_DIR` |
| :--- | :--- | :--- | :--- |
| **Docker Compose 容器** | 宿主机 `/opt/dlmn/weather_data` 挂载到容器 `/data/weather` | `/data/weather` | `/data/weather`（Dockerfile 已默认） |
| **Linux 原生部署** | `/opt/dlmn/pv-calc-service/data/weather` | `/opt/dlmn/pv-calc-service/data/weather` | `/opt/dlmn/pv-calc-service/data/weather` |
| **Windows 本地开发** | `D:/zdmk/dlmn/pv-calc-service/data/weather` | `D:/zdmk/dlmn/pv-calc-service/data/weather` | `D:/zdmk/dlmn/pv-calc-service/data/weather` |

> **切忌混用路径**：切勿将开发机生成的包含 `D:/zdmk/...` 的 `seed_weather_grid_index.sql` 直接导入 Linux 或 Docker 数据库，否则 `pv-calc-service` 会因文件不存在返回 `404` 或因超出 `PV_WEATHER_BASE_DIR` 白名单返回 `403`。

### 5.2 方式 A：服务器联网直接下载与入库

1. 安装下载脚本轻量化依赖：
   ```bash
   python3 -m venv /tmp/weather-venv
   /tmp/weather-venv/bin/pip install -r /opt/dlmn/pv-calc-service/scripts/requirements-weather.txt
   ```
2. 执行批量下载并生成对应环境前缀的入库 SQL：
   - **Docker 部署**（数据存放于 `/opt/dlmn/weather_data`，容器内路径 `/data/weather`）：
     ```bash
     mkdir -p /opt/dlmn/weather_data
     /tmp/weather-venv/bin/python /opt/dlmn/pv-calc-service/scripts/download_china_weather.py \
       --output-dir /opt/dlmn/weather_data \
       --db-path-prefix /data/weather \
       --output-sql /opt/dlmn/weather_data/seed_weather_grid_index.sql
     ```
   - **Linux 原生部署**（数据存放于 `/opt/dlmn/pv-calc-service/data/weather`）：
     ```bash
     mkdir -p /opt/dlmn/pv-calc-service/data/weather
     /tmp/weather-venv/bin/python /opt/dlmn/pv-calc-service/scripts/download_china_weather.py \
       --output-dir /opt/dlmn/pv-calc-service/data/weather \
       --db-path-prefix /opt/dlmn/pv-calc-service/data/weather \
       --output-sql /opt/dlmn/pv-calc-service/data/weather/seed_weather_grid_index.sql
     ```
   - 若持有 NREL API Key（可使 `>=80°E` 中东部点位优先获取 4km 分辨率 NSRDB 数据），可追加 `--nrel-api-key <KEY> --nrel-email <EMAIL>`；若需覆盖全国地级市/区县，可准备含 `region_code,province,city,lat,lon` 列的 CSV 并通过 `--regions-csv` 传入。
3. 将生成的 SQL 导入 MySQL：
   ```bash
   mysql -u root -p ry_loadsim < /opt/dlmn/weather_data/seed_weather_grid_index.sql
   ```

### 5.3 方式 B：离线 / 内网服务器搬运

1. 在可联网的工作站上运行 `download_china_weather.py`，**`--db-path-prefix` 直接填写目标生产环境的路径**（例如容器部署填 `/data/weather`，Linux 原生部署填 `/opt/dlmn/pv-calc-service/data/weather`）：
   ```bash
   python pv-calc-service/scripts/download_china_weather.py \
     --output-dir ./export_weather \
     --db-path-prefix /data/weather \
     --output-sql ./export_weather/seed_weather_grid_index.sql
   ```
2. 将 `export_weather/` 打包（`tar -czf weather_bundle.tar.gz export_weather/`）拷贝至离线内网服务器对应目录解压，并执行：
   ```bash
   mysql -u root -p ry_loadsim < seed_weather_grid_index.sql
   ```

### 5.4 验证入库结果

```sql
SELECT data_source, status, COUNT(*) AS cnt, MIN(file_path) AS sample_path
FROM ry_loadsim.weather_grid_index
GROUP BY data_source, status;
```

确认输出 `status = 'READY'` 记录数与气象 CSV 文件数一致（内置种子表为 `45` 条），且 `sample_path` 前缀与 `PV_WEATHER_BASE_DIR` 一致。

---

## 六、 部署方式一：Docker Compose 全功能容器化部署（推荐）

> **说明**：仓库现有 [deploy/docker-compose.yml](../deploy/docker-compose.yml) 仅包含 `mysql`、`backend`、`frontend` 基础三服务（未集成 `redis` 与 `pv-calc-service`）。为了启用包括**光伏发电量测算**与 **Redis 缓存**在内的全量功能，请参考下方完整 **5 服务编排配置**，在部署目录创建 `docker-compose.full.yml` 与 `.env` 后启动（完全复用现有 [deploy/Dockerfile.backend](../deploy/Dockerfile.backend)、[deploy/Dockerfile.frontend](../deploy/Dockerfile.frontend)、[deploy/nginx.conf](../deploy/nginx.conf) 及 [pv-calc-service/Dockerfile](../pv-calc-service/Dockerfile)）。

### 6.1 准备环境变量文件 `/opt/dlmn/deploy/.env`

```dotenv
MYSQL_ROOT_PASSWORD=ChangeMe_MysqlRoot_2026!
MYSQL_USER=loadsim
MYSQL_PASSWORD=ChangeMe_Loadsim_2026!
REDIS_PASSWORD=ChangeMe_Redis_2026!
# 使用 openssl rand -hex 32 生成 64 位随机十六进制密钥
JWT_SECRET=请替换为_openssl_rand_-hex_32_生成的64位随机字符串
# 宿主机气象 CSV 目录
WEATHER_DATA_DIR=/opt/dlmn/weather_data
```

### 6.2 全功能编排文件 `/opt/dlmn/deploy/docker-compose.full.yml`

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
      - ../sql/migrate_202611_weather_grid_index.sql:/docker-entrypoint-initdb.d/03_migrate_weather_grid_index.sql:ro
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
    container_name: ry-loadsim-pv-calc
    restart: always
    environment:
      TZ: Asia/Shanghai
      PV_WEATHER_BASE_DIR: /data/weather
      PV_WEATHER_CACHE_SIZE: "64"
      PV_DEFAULT_GAMMA_PDC: "-0.0035"
      PV_DEFAULT_ETA_INV_NOM: "0.96"
      UVICORN_WORKERS: "2"
      LOG_LEVEL: INFO
    volumes:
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
      context: ../ruoyi-backend
      dockerfile: ../deploy/Dockerfile.backend
    container_name: ry-loadsim-backend
    restart: always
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
      PV_CALC_CONNECT_TIMEOUT_MS: "5000"
      PV_CALC_READ_TIMEOUT_MS: "30000"
      PV_CALC_MAX_RETRIES: "1"
      PV_CACHE_ENABLED: "true"
      PV_CACHE_TTL_HOURS: "24"
      JAVA_OPTS: "-Xms512m -Xmx1024m -Dfile.encoding=UTF-8"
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

> 提示：
> 1. 若宿主机需通过 Docker 构建包含高德地图 Key 的前端，可给 `deploy/Dockerfile.frontend` 或 `build.args` 传递 `VITE_AMAP_KEY`（或在本地带 `.env.production` 构建后挂载静态目录）。
> 2. 以上配置将 `3306`、`6379`、`8001`、`8080` 均绑定到 `127.0.0.1` 不直接暴露公网，仅对外暴露 `80` 端口。

### 6.3 启动与导入气象索引

```bash
cd /opt/dlmn/deploy

# 1. 确保已按第五节准备好气象 CSV（路径前缀为 /data/weather）至 /opt/dlmn/weather_data
# 2. 构建并启动全套 5 个容器
docker compose -f docker-compose.full.yml --env-file .env up -d --build

# 3. 查看容器状态（确认 mysql/redis/pv-calc-service 均为 healthy）
docker compose -f docker-compose.full.yml ps

# 4. 首次初始化空库后，导入气象网格索引 SQL
docker exec -i ry-loadsim-mysql mysql -u root -p"$(grep MYSQL_ROOT_PASSWORD .env | cut -d= -f2)" ry_loadsim < /opt/dlmn/weather_data/seed_weather_grid_index.sql

# 5. 查看后端启动日志（确认 DataSeedInitializer 执行完成且无异常）
docker logs -f --tail 100 ry-loadsim-backend
```

---

## 七、 部署方式二：Linux 原生部署（Nginx + Systemd + MySQL + Redis + Python）

适用于直接部署在 Ubuntu 22.04+/Debian 或 RHEL/CentOS/Rocky/openEuler 物理机或云主机。

### 7.1 安装系统基础组件

**Ubuntu / Debian**：
```bash
sudo apt-get update
sudo apt-get install -y openjdk-8-jdk maven nodejs npm python3 python3-venv nginx mysql-server redis-server curl openssl
```

> **RHEL / CentOS / Rocky / openEuler**：请将上述包安装替换为 `dnf install -y java-1.8.0-openjdk-devel maven nodejs python3 nginx mysql-server redis curl openssl`（并注意 Nginx 默认配置目录为 `/etc/nginx/conf.d/`，运行用户通常为 `nginx` 而非 `www-data`）。

### 7.2 配置 MySQL 与 Redis

1. **MySQL**：按 [4.1 节](#41-mysql-参数调优与建库账号)与 [4.2 节](#42-场景-a全新空库初始化)完成调优配置、建库赋权与建表初始化。
2. **Redis**：编辑 `/etc/redis/redis.conf`（仅监听本机、设置密码与内存上限）：
   ```ini
   bind 127.0.0.1 ::1
   requirepass <REDIS_STRONG_PASSWORD>
   maxmemory 256mb
   maxmemory-policy allkeys-lru
   ```
   重启并设为开机自启：
   ```bash
   sudo systemctl enable --now redis-server
   ```

### 7.3 编译前后端并部署 Python 微服务

假设代码存放于 `/opt/dlmn`：

```bash
# 1. 编译 Spring Boot 后端 JAR
cd /opt/dlmn/ruoyi-backend
mvn clean package -DskipTests
# 产物: /opt/dlmn/ruoyi-backend/target/ruoyi-loadsim-backend.jar

# 2. 构建 Vue 3 前端静态产物
cd /opt/dlmn/ruoyi-frontend
# 可选：若需默认开启高德在线地图，可提前写入 .env.production
# printf "VITE_AMAP_KEY=你的Key\nVITE_AMAP_SECURITY_CODE=你的安全密钥\n" > .env.production
npm install --registry=https://registry.npmmirror.com
npm run build
# 产物: /opt/dlmn/ruoyi-frontend/dist/
sudo chmod -R a+rX /opt/dlmn/ruoyi-frontend/dist

# 3. 安装 Python 光伏物理仿真微服务虚拟环境
cd /opt/dlmn/pv-calc-service
python3 -m venv .venv
.venv/bin/pip install --upgrade pip
.venv/bin/pip install -r requirements.txt
```

> 若服务器所在网络无法直接构建前后端，可在本地打包后仅上传 `ruoyi-loadsim-backend.jar`、`ruoyi-frontend/dist/`、`pv-calc-service/` 及 `sql/` 目录；也可调用仓库内置脚本 [deploy/deploy-linux.sh](../deploy/deploy-linux.sh) 执行 `build`、`start`、`stop`、`status`。

### 7.4 准备气象数据并入库

按 [5.2 节](#52-方式-a服务器联网直接下载与入库)或 [5.3 节](#53-方式-b离线--内网服务器搬运)将气象 CSV 置于 `/opt/dlmn/pv-calc-service/data/weather`，确保 `--db-path-prefix` 为 `/opt/dlmn/pv-calc-service/data/weather` 并已导入 `weather_grid_index`。

### 7.5 配置 Python 微服务 Systemd（端口 `8001`）

创建专用低权限系统用户并配置 `/etc/systemd/system/pv-calc-service.service`：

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
Environment="LOG_LEVEL=INFO"
ExecStart=/opt/dlmn/pv-calc-service/.venv/bin/uvicorn app.main:app --host 127.0.0.1 --port 8001 --workers 2
Restart=on-failure
RestartSec=5
StandardOutput=append:/var/log/pv-calc-service.log
StandardError=append:/var/log/pv-calc-service.log

[Install]
WantedBy=multi-user.target
EOF

sudo systemctl daemon-reload
sudo systemctl enable --now pv-calc-service
```

### 7.6 配置后端 Systemd 服务（端口 `8080`）

请替换 `<LOADSIM_DB_PASSWORD>` 与 `<REDIS_STRONG_PASSWORD>`：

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
Environment="JWT_SECRET=${JWT_SEC}"
ExecStart=/usr/bin/java -Xms512m -Xmx1024m -Dfile.encoding=UTF-8 -jar /opt/dlmn/ruoyi-backend/target/ruoyi-loadsim-backend.jar
Restart=on-failure
RestartSec=10
StandardOutput=append:/var/log/ruoyi-loadsim.log
StandardError=append:/var/log/ruoyi-loadsim.log

[Install]
WantedBy=multi-user.target
EOF

sudo systemctl daemon-reload
sudo systemctl enable --now ruoyi-loadsim
```

### 7.7 配置 Nginx 业务网关（HTTP & 可选 HTTPS）

写入 `/etc/nginx/sites-available/dlmn.conf`（RHEL/CentOS 请写入 `/etc/nginx/conf.d/dlmn.conf`）：

```nginx
server {
    listen 80 default_server;
    listen [::]:80 default_server;
    server_name _;

    # 支持大体积 CSV/Excel 批量导入及带裁剪背景图片的组态 JSON 保存
    client_max_body_size 200M;

    # 启用 gzip 压缩（加速 Three.js 与 ECharts 静态包下载）
    gzip on;
    gzip_min_length 1024;
    gzip_types text/plain text/css application/javascript application/json image/svg+xml;

    root /opt/dlmn/ruoyi-frontend/dist;
    index index.html index.htm;

    # Vue Router History 模式单页应用回退
    location / {
        try_files $uri $uri/ /index.html;
    }

    # 静态资源长缓存
    location /assets/ {
        expires 30d;
        add_header Cache-Control "public, immutable";
    }

    # 后端 Spring Boot API 反向代理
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

启用站点并检测重载：

```bash
sudo rm -f /etc/nginx/sites-enabled/default
sudo ln -sfn /etc/nginx/sites-available/dlmn.conf /etc/nginx/sites-enabled/dlmn.conf
sudo nginx -t && sudo systemctl enable --now nginx && sudo systemctl reload nginx
```

> **HTTPS 生产建议**：生产域名启用 HTTPS 时，新增 `listen 443 ssl http2;` 配置 SSL 证书并将 `80` 端口 `return 301 https://$host$request_uri;`，其余 `location /` 与 `location /api/` 保持不变即可。

---

## 八、 部署方式三：本地开发与零依赖 H2 快速体验

### 8.1 模式 1：H2 内存零依赖模式（无需 MySQL / Redis）

适合快速功能演示与前端 UI 联调（重启后内存数据重置；注意 H2 模式下 `pv.estimate.cache-enabled` 自动为 `false`）：

```bash
# 终端 1：启动 Spring Boot 后端（自动执行 schema-h2.sql + DataSeedInitializer）
mvn -f ruoyi-backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=h2"

# 终端 2：启动 Vue 3 Vite 开发服务器（端口 8088，自动代理 /api -> 127.0.0.1:8080）
cd ruoyi-frontend
npm install
npm run dev
```

浏览器访问：`http://localhost:8088`（默认账号 `admin` / `admin123`）。

### 8.2 模式 2：本地全功能联调（含光伏物理计算微服务）

1. 在本地 MySQL 导入 `sql/ry_loadsim_schema.sql` 及升级脚本（若为全新库），运行 `download_china_weather.py`（`--db-path-prefix` 设为本地绝对路径如 `D:/zdmk/dlmn/pv-calc-service/data/weather`）并导入 `seed_weather_grid_index.sql`。
2. （可选）启动本地 Redis（`127.0.0.1:6379`）。
3. 启动 Python 微服务（Windows PowerShell 示例，监听 `8001` 以匹配 `application.yml` 默认配置）：
   ```powershell
   cd pv-calc-service
   python -m venv .venv
   .\.venv\Scripts\pip install -r requirements.txt
   $env:PV_WEATHER_BASE_DIR="D:/zdmk/dlmn/pv-calc-service/data/weather"
   .\.venv\Scripts\python -m uvicorn app.main:app --host 0.0.0.0 --port 8001
   ```
4. 启动 Spring Boot 后端（默认 `mysql` profile，端口 `8080`）与 Vite 前端（端口 `8088`）：
   ```powershell
   mvn -f ruoyi-backend/pom.xml spring-boot:run
   npm --prefix ruoyi-frontend run dev
   ```

---

## 九、 部署验证与全功能验收清单

### 9.1 发布前自动化测试套件

在部署打包前，建议在本地或 CI 环境执行全量回归测试（已覆盖 9 个后端测试类、气象脚本测试、Python 微服务测试及前端工具单元测试）：

```bash
# 1. 后端 Spring Boot 全量单元测试与 H2 集成测试
mvn -f ruoyi-backend/pom.xml test

# 2. 气象下载与 UTC+8 标准化脚本单元测试（8 项）
python -m unittest discover -s pv-calc-service/scripts -p "test_*.py" -v

# 3. FastAPI + pvlib 计算微服务端到端测试（7 项）
pv-calc-service/.venv/bin/pytest -o cache_dir=pv-calc-service/.pytest_cache pv-calc-service/tests -v
# Windows 请使用: pv-calc-service\.venv\Scripts\pytest

# 4. 前端坐标纠偏与切片工具单元测试（4 项）及生产打包检查
node --test ruoyi-frontend/src/utils/__tests__/coordAndPvUtils.test.mjs
npm --prefix ruoyi-frontend run build
```

### 9.2 部署后服务探活与 API 冒烟测试

> **注意**：后端工程未引入 `spring-boot-starter-actuator`，**不存在** `/actuator/health` 端点，请直接通过业务认证接口验证后端可用性。

```bash
# 1. 检查 Python 光伏计算微服务健康状态（原生部署用 127.0.0.1:8001；容器内用 localhost:8001 或容器 IP:8000）
curl -fsS http://127.0.0.1:8001/health
# 期望返回: {"status":"ok","service":"pv-calc-service","pvlib_version":"...","cache_entries":...}

# 2. 检查 Redis（如已启用）
redis-cli -a "<REDIS_STRONG_PASSWORD>" ping
# 期望返回: PONG

# 3. 验证网关 + 后端登录并获取 JWT Token
LOGIN_JSON=$(curl -fsS -X POST http://127.0.0.1/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"<ADMIN_PASSWORD>"}')
echo "$LOGIN_JSON" | head -c 300

# 4. 携带 Token 验证已就绪气象网格列表（应返回非空 READY 网格数据）
TOKEN=$(echo "$LOGIN_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['data']['token'])")
curl -fsS http://127.0.0.1/api/pv/weather-grids -H "Authorization: Bearer $TOKEN" | head -c 300
```

### 9.3 六大中心功能人工端到端验收清单

| 序号 | 验收模块 | 操作要点 | 预期通过标准 |
| :--- | :--- | :--- | :--- |
| 1 | **登录与 RBAC** | 分别用 `admin`、`operator`、`viewer` 登录，查看侧边栏与按钮状态 | 6 大一级菜单展示完整；`viewer` 仅可查看和导出，无新增/修改/删除权限；错误密码连续输错 5 次触发锁定并记入登录日志。 |
| 2 | **项目管理中心** | 创建分组节点与子项目；打开「项目树级统计与总表」并导出 Excel；修改项目工作日历 | 父分组自底向上实时汇聚子项目容量与收益；多 Sheet Excel 正常下载；学校场景支持设置寒暑假区间。 |
| 3 | **电力负荷中心** | 上传 `sample_data/2026-07-21_表计1_负荷曲线.csv` 与 `表计2`；执行同刻累加；运行质量扫描；生成 8760 模拟并导出 | 同一时刻多表自动精确相加（`kW`）；异常日检出并支持保留/剔除；8760 全年负荷曲线与导出 CSV 完整无缺时。 |
| 4 | **热泵管理中心** | 打开「热泵负荷数据管理」与「热泵策略与电费测算」 | 可查看分类数据集；调整 12 时段开机台数与电价后实时测算 365 天耗电量（`kWh`）与电费（`元`）。 |
| 5 | **屋面与光储测算** | 「混凝土屋面光伏评估」添加多栋楼执行 `UNIFIED_LOAD` 合并；「光储荷情况测算」运行 8760 仿真；「内置曲线参数管理」试算保存 | 自动生成 1:1 CAD 矢量排布 SVG 与 6 步推导；光储 D/E/F/AE 曲线与三种计费口径总账恒等，可切换 D/E/F/AE 数据源自动归档。 |
| 6 | **光伏发电量测算** | 打开 `/pv/generation-estimate`，在免 Key 中国图点击城市点位并点击测算；以相同参数再次测算 | 返回 4 大 KPI（年发电量/等效利用小时/PR/CF）及 12 月 + 24h 曲线；开启 Redis 时第二次请求返回 `cacheHit: true` 且耗时大幅下降。 |
| 7 | **组态画布中心** | 打开 `/scada-canvas`，切换 2D/3D 模式、更换或裁剪背景图、保存画布并刷新页面 | 3D 场景 WebGL 正常渲染；大体积背景裁剪保存成功（校验 `max_allowed_packet`）；刷新后拓扑与数值联动还原。 |
| 8 | **审计日志** | 访问 `/system/loginlog` 与 `/system/operlog` | 完整记录登录/退出及上述核心测算/修改操作的参数与耗时，支持筛选导出。 |

---

## 十、 日常运维、版本升级、备份恢复与安全加固

### 10.1 日常巡检与日志命令

- **Docker Compose 部署**：
  ```bash
  cd /opt/dlmn/deploy
  docker compose -f docker-compose.full.yml ps
  docker logs -f --tail 200 ry-loadsim-backend
  docker logs -f --tail 200 ry-loadsim-pv-calc
  docker logs -f --tail 200 ry-loadsim-frontend
  ```
- **Linux 原生 Systemd 部署**：
  ```bash
  systemctl status mysql redis-server pv-calc-service ruoyi-loadsim nginx
  ss -tlnp | grep -E '80|443|3306|6379|8001|8080'
  tail -f /var/log/ruoyi-loadsim.log /var/log/pv-calc-service.log
  tail -f /var/log/nginx/error.log /var/log/nginx/access.log
  ```

### 10.2 版本升级发布标准流程

1. **备份先行**：执行 MySQL 全量导出备份（见 10.3 节）。
2. **数据库变更**：若新版本包含 `sql/migrate_*.sql` 变更，先按序执行对应增量 SQL。
3. **更新运行产物**：
   - Docker 方式：拉取最新代码后在 `/opt/dlmn/deploy` 执行 `docker compose -f docker-compose.full.yml --env-file .env up -d --build`。
   - 原生方式：替换 `ruoyi-loadsim-backend.jar`、覆盖 `ruoyi-frontend/dist/`（执行 `chmod -R a+rX`）、若 `pv-calc-service/requirements.txt` 有变更则执行 `.venv/bin/pip install -r requirements.txt`，随后依次重启：
     ```bash
     sudo systemctl restart pv-calc-service
     sudo systemctl restart ruoyi-loadsim
     sudo nginx -t && sudo systemctl reload nginx
     ```
4. **通知重新登录**：涉及菜单/权限变更时，通知用户退出重新登录以刷新前端权限路由缓存。

### 10.3 数据库自动备份与恢复

生产环境建议配置每日定时备份（使用 `~/.my.cnf` 凭据文件避免命令行暴露密码）：

```bash
cat >/usr/local/bin/backup-ry-loadsim.sh <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
BACKUP_DIR="/opt/backups/ry_loadsim"
mkdir -p "${BACKUP_DIR}"
STAMP="$(date +%Y%m%d_%H%M%S)"
OUT_FILE="${BACKUP_DIR}/ry_loadsim_${STAMP}.sql.gz"
TMP_FILE="${OUT_FILE}.tmp"

mysqldump --defaults-extra-file=/root/.my.cnf \
  --default-character-set=utf8mb4 \
  --single-transaction --routines --triggers --events \
  --databases ry_loadsim | gzip -c > "${TMP_FILE}"

gzip -t "${TMP_FILE}"
mv "${TMP_FILE}" "${OUT_FILE}"
# 自动保留最近 30 天备份
find "${BACKUP_DIR}" -name "ry_loadsim_*.sql.gz" -mtime +30 -delete
EOF

chmod +x /usr/local/bin/backup-ry-loadsim.sh
```

添加每天凌晨 02:30 定时任务：
```bash
(crontab -l 2>/dev/null; echo "30 2 * * * /usr/local/bin/backup-ry-loadsim.sh >> /var/log/ry_loadsim_backup.log 2>&1") | crontab -
```

从备份恢复：
```bash
gunzip -c /opt/backups/ry_loadsim/ry_loadsim_YYYYMMDD_HHMMSS.sql.gz | mysql -u root -p
```

> 若扩展或自定义了全国气象 CSV 文件，请同步对气象数据目录（如 `/opt/dlmn/weather_data`）做定期归档备份。

### 10.4 生产安全加固清单

1. **立即修改默认账号密码**：上线后第一时间登录系统，在右上角个人中心或「系统管理 -> 用户管理」修改 `admin`（默认 `admin123`）、`operator`（默认 `123456`）、`viewer`（默认 `123456`）密码，或停用不需要的演示账号。
2. **强制覆盖 `JWT_SECRET`**：勿使用 `application.yml` 默认值，使用 `openssl rand -hex 32` 生成独立密钥注入生产环境。
3. **最小网络暴露面**：云安全组 / 防火墙仅放行 `80` / `443`（以及限定白名单 IP 的 SSH `22`）；`3306`、`6379`、`8000/8001`、`8080` 严格限制仅本机或内网访问。
4. **锁定气象目录白名单**：生产环境必须设置 `PV_WEATHER_BASE_DIR`，并以只读权限（`:ro`）挂载气象目录至 `pv-calc-service`。
5. **Redis 与数据库口令加固**：禁止无密码公网暴露 Redis；MySQL 业务账号仅授予 `ry_loadsim.*` 库级权限。
6. **开启 HTTPS**：对外网提供服务时务必配置 TLS 证书，防止 JWT Token 与登录凭据明文传输。

---

## 十一、 常见故障排查指南

| 现象 / 报错信息 | 根因分析 | 排查与解决方法 |
| :--- | :--- | :--- |
| **刷新非首页路由返回 Nginx `404`** | 未配置 Vue History 路由回退 | 检查 Nginx `location /` 是否配置 `try_files $uri $uri/ /index.html;`，并确认前端 `dist/index.html` 对 Nginx 运行用户（`www-data` 或 `nginx`）可读。 |
| **批量上传表格或保存大图组态报 `413 Request Entity Too Large`** | Nginx 默认请求体上限为 `1M` | 确认 Nginx `server` 块已配置 `client_max_body_size 200M;` 并执行 `nginx -t && systemctl reload nginx`。 |
| **保存组态画布或大批量 8760 数据报 `Packet for query is too large`** | MySQL `max_allowed_packet` 过小 | 在 MySQL 配置中设置 `max_allowed_packet = 128M` 并重启 MySQL。 |
| **大跨度 8760 / 多栋楼计算出现 `504 Gateway Time-out` 或 `502`** | 后端超时或进程异常 | 检查 Nginx `proxy_read_timeout 300s;`；查看 `/var/log/ruoyi-loadsim.log` 或 `docker logs ry-loadsim-backend` 确认 JVM 未 OOM。 |
| **MySQL 8.4 启动失败：`unknown variable 'default-authentication-plugin=mysql_native_password'`** | MySQL 8.4 移除了旧认证插件参数 | Docker Compose 或 `my.cnf` 中改用 `mysql:8.0` 镜像，或删去 `--default-authentication-plugin` 参数。 |
| **打开「光伏发电量测算」报错 `Table 'ry_loadsim.weather_grid_index' doesn't exist`** | 老库升级漏执行增量 SQL | 手动执行 `mysql -u root -p ry_loadsim < sql/migrate_202611_weather_grid_index.sql`。 |
| **提示 `气象网格索引表暂无可用(READY)气象数据`** | 未下载气象数据或未导入索引 SQL | 按第五节运行 `download_china_weather.py` 并导入 `seed_weather_grid_index.sql`。 |
| **光伏测算返回 `403`（路径不允许）或 `404`（本地气象文件缺失）** | 数据库 `file_path` 与 `pv-calc-service` 所在机器/容器路径不一致或不在 `PV_WEATHER_BASE_DIR` 内 | 核对 `SELECT file_path FROM weather_grid_index LIMIT 5;` 与 `PV_WEATHER_BASE_DIR` 是否一致，重新用正确 `--db-path-prefix` 生成或 `UPDATE` 路径前缀。 |
| **光伏测算报 `503 无法连接光伏物理计算微服务` 或下游 `404`** | `pv-calc-service` 未启动，或 `PV_CALC_SERVICE_URL` 端口（`8000` vs `8001`）不匹配 | 检查 `curl http://127.0.0.1:8001/health`（容器内检查 `http://pv-calc-service:8000/health`），核对后端 `PV_CALC_SERVICE_URL` 配置后重启后端。 |
| **Redis 未启动时系统是否崩溃？** | 已内置 Fail-Open 容错 | 不会崩溃。后端日志会打印降级警告并直连 Python 微服务计算；恢复 Redis 后自动恢复 24h 缓存，也可设置 `PV_CACHE_ENABLED=false` 关闭缓存。 |
| **升级后侧边栏未出现「热泵管理中心」/「光伏发电量测算」等新菜单** | 角色缓存或浏览器本地菜单未刷新 | 确认数据库已升级后，在前端右上角退出登录再重新登录；如为自定义角色，需在「系统管理 -> 角色管理」中手动勾选新菜单授权。 |
| **3D 组态画布黑屏或高德地图无显示** | 浏览器未开启 WebGL 或未配置高德 Key | 更换 Chrome/Edge 并启用硬件加速；高德在线模式需填入有效 `VITE_AMAP_KEY`，或直接切回默认的「离线中国经纬交互图（免 Key）」。 |
