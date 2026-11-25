# 光伏发电量测算系统模块 — 架构设计与实现说明书

本文档描述项目中**纯光伏物理仿真测算模块**（`pvlib-python` + FastAPI 计算微服务 + Spring Boot 业务接入 + Vue 3 / ECharts 前端）的完整架构、核心算法口径、代码清单、接口契约、运行部署与排查指南。

> **模块边界**：本模块专注于**单电站 8760 小时物理发电量仿真测算**（年/月/逐时发电量、等效利用小时数、性能比 PR、容量因子 CF），不包含储能充放电调度与分时电价财务收益测算。

---

## 一、全局硬性约束

所有子模块开发与联调均严格遵守以下四项核心约束：

| 约束项 | 统一标准 | 落地位置 |
| :--- | :--- | :--- |
| **坐标系** | 后端及数据库统一使用 **WGS-84**；前端若从高德（`GCJ-02`）或百度（`BD-09`）拾取坐标，必须先转换为 `WGS-84` 再提交后端 | `ruoyi-frontend/src/utils/coordTransform.js` |
| **方位角** | 统一采用罗盘角标准：**`0° = 正北`，`90° = 正东`，`180° = 正南`，`270° = 正西`**（与 `pvlib` 完全一致） | `pv_engine.py`、`PvEstimateService.java`、`pvEstimateUtils.js` |
| **时区与年长** | 本地气象 CSV 时间戳统一为 **ISO-8601 `UTC+8`（北京时间）**；剔除闰年 2 月 29 日，固定 **8760 小时**（参考非闰年 `2026`） | `weather_standardizer.py`、`weather_loader.py` |
| **无状态计算** | Python 计算微服务不直连任何业务数据库，仅接收 Spring Boot 下发的电站参数与气象 CSV 文件路径 | `pv-calc-service/app/` |

---

## 二、整体架构与请求链路

```mermaid
flowchart LR
    U["Vue 3 前端<br/>PvGenerationEstimateView.vue"] -->|1. GCJ-02/BD-09 → WGS-84| U
    U -->|2. POST /api/pv/estimate<br/>JWT + WGS-84 + 电站参数| SB["Spring Boot 接入层<br/>PvEstimateController / Service"]
    SB -->|3. 两阶段 Haversine 查询| DB[("MySQL 8.0<br/>weather_grid_index")]
    SB <-->|4. SHA-256 Key 读写<br/>TTL 24h / Fail-Open| RD[("Redis 缓存")]
    SB -->|5. 未命中缓存<br/>WebClient POST /api/v1/pv/simulate| PY["Python 计算微服务<br/>FastAPI + pvlib-python"]
    PY -->|6. mtime 感知 LRU 缓存读取| CSV[("本地 / 共享挂载卷<br/>8760h UTC+8 CSV")]
    PY -->|7. 8760h 物理出力 + PR + CF| SB
    SB -->|8. 封装 AjaxResult 返回前端| U
```

### 端到端数据流说明
1. **前端选点纠偏**：用户在页面输入或地图选点后，由 `toWgs84()` 实时转换至 `WGS-84`，并展示纠偏位移（米）；同时防抖调用 `GET /api/pv/weather-grids/nearest` 预览即将匹配的本地气象网格。
2. **网格匹配**：Spring Boot 通过 `WeatherGridMatcherService` 执行两阶段空间过滤（先利用 `idx_weather_lat_lon` 索引查 `±2.0°` 外接矩形，稀疏地区回退全表 `READY` 网格），再用 Haversine 半正矢公式选出球面距离最近的气象站。
3. **缓存加速**：`PvEstimateCacheService` 将测算物理参数、匹配区划码、文件路径及其 `checksum_sha256` 拼装计算 SHA-256 键，优先读写 Redis（TTL 默认 `24` 小时）。Redis 不可用时自动 Fail-Open 降级回源。
4. **物理仿真**：未命中缓存时，`PythonPvCalcClient` 通过 `WebClient` 调用 FastAPI `/api/v1/pv/simulate`；Python 端通过 `WeatherLoader`（路径白名单 + `(path, mtime_ns, size)` 有界 LRU 缓存）加载标准 8760 CSV，运行 `pvlib` `ModelChain` 返回结果并回填 Redis 缓存。

---

## 三、项目文件清单

### 3.1 数据库脚本
| 文件 | 说明 |
| :--- | :--- |
| [migrate_202611_weather_grid_index.sql](file:///d:/zdmk/dlmn/sql/migrate_202611_weather_grid_index.sql) | 幂等增量建表 `weather_grid_index`、注册前端菜单 `4003`；文末附 PostgreSQL 14+ 等价 DDL 与 Haversine 查询参考 SQL |
| [ry_loadsim_schema.sql](file:///d:/zdmk/dlmn/sql/ry_loadsim_schema.sql#L417-L445) | 全量初始化建表脚本同步包含 `weather_grid_index` |
| [schema-h2.sql](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/resources/schema-h2.sql#L303-L325) | H2（MySQL 兼容模式）集成测试建表脚本 |

### 3.2 模块 1：气象离线下载与标准化脚本（`pv-calc-service/scripts/`）
| 文件 | 说明 |
| :--- | :--- |
| [china_regions_sample.csv](file:///d:/zdmk/dlmn/pv-calc-service/scripts/data/china_regions_sample.csv) | 内置 45 个中国代表性省会及新疆西部点位 WGS-84 种子表（39 个东经 `≥80°E` + 6 个西经 `<80°E`） |
| [weather_standardizer.py](file:///d:/zdmk/dlmn/pv-calc-service/scripts/weather_standardizer.py) | 纯标准库核心解析、UTC→UTC+8 环形对齐、去闰日、缺时插值、太阳时区物理自检与原子写出模块 |
| [download_china_weather.py](file:///d:/zdmk/dlmn/pv-calc-service/scripts/download_china_weather.py) | 异步批量下载脚本（东西部路由、自动降级、PVGIS 令牌桶限流、`429`/`529` 退避重试、导出 SQL / 直连 MySQL） |
| [requirements-weather.txt](file:///d:/zdmk/dlmn/pv-calc-service/scripts/requirements-weather.txt) | 下载脚本依赖（`httpx`、`pymysql`） |
| [test_download_china_weather.py](file:///d:/zdmk/dlmn/pv-calc-service/scripts/test_download_china_weather.py) | 离线单元测试（8 项测试全部通过） |

### 3.3 模块 2：Python 光伏计算微服务（`pv-calc-service/`）
| 文件 | 说明 |
| :--- | :--- |
| [app/config.py](file:///d:/zdmk/dlmn/pv-calc-service/app/config.py) | 环境变量配置 `ServiceSettings`（目录白名单、缓存大小、默认温度系数与逆变器效率） |
| [app/schemas.py](file:///d:/zdmk/dlmn/pv-calc-service/app/schemas.py) | Pydantic v2 请求/响应/健康检查/错误契约模型 |
| [app/weather_loader.py](file:///d:/zdmk/dlmn/pv-calc-service/app/weather_loader.py) | CSV 格式校验、目录穿越拦截与 `(path, mtime_ns, size)` 线程安全 LRU 缓存 |
| [app/pv_engine.py](file:///d:/zdmk/dlmn/pv-calc-service/app/pv_engine.py) | `pvlib` 物理仿真引擎核心实现 |
| [app/main.py](file:///d:/zdmk/dlmn/pv-calc-service/app/main.py) | FastAPI 应用入口与 `403`/`404`/`422`/`500` 统一异常处理器 |
| [requirements.txt](file:///d:/zdmk/dlmn/pv-calc-service/requirements.txt) / [requirements-dev.txt](file:///d:/zdmk/dlmn/pv-calc-service/requirements-dev.txt) | 生产与测试依赖清单 |
| [Dockerfile](file:///d:/zdmk/dlmn/pv-calc-service/Dockerfile) / [.dockerignore](file:///d:/zdmk/dlmn/pv-calc-service/.dockerignore) | 基于 `python:3.11-slim` 的非 root 生产镜像配置 |
| [tests/test_pv_simulate.py](file:///d:/zdmk/dlmn/pv-calc-service/tests/test_pv_simulate.py) | 基于真实 `pvlib` 晴空辐照与 `TestClient` 的 7 项端到端测试 |

### 3.4 模块 3：Spring Boot 业务接入层（`ruoyi-backend/`）
| 文件 | 说明 |
| :--- | :--- |
| [WeatherGridIndex.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/domain/WeatherGridIndex.java) | `weather_grid_index` MyBatis-Plus 实体 |
| [WeatherGridIndexMapper.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/mapper/WeatherGridIndexMapper.java) | 外接矩形与全表 `READY` 查询 Mapper |
| [PvCalcProperties.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/config/PvCalcProperties.java) | 绑定 `pv.estimate.*` 配置项 |
| [PvCalcClientConfig.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/config/PvCalcClientConfig.java) | 配置 Reactor Netty 超时与 4MB 内存缓冲区的 `pvCalcWebClient` Bean |
| [PvEstimateException.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/exception/PvEstimateException.java) | 携带业务状态码的测算异常类（由 `CorsAndExceptionConfig` 统一捕获） |
| `dto/` 目录（5 个 DTO） | [PvEstimateRequest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/dto/PvEstimateRequest.java)、[PythonPvSimulateRequest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/dto/PythonPvSimulateRequest.java)、[PythonPvSimulateResponse.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/dto/PythonPvSimulateResponse.java)、[MatchedWeatherGridDto.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/dto/MatchedWeatherGridDto.java)、[PvEstimateResponse.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/dto/PvEstimateResponse.java) |
| [HaversineUtils.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/service/HaversineUtils.java) | 球面大圆距离与纬度自适应经度框计算 |
| [WeatherGridMatcherService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/service/WeatherGridMatcherService.java) | 两阶段最近网格匹配与 `1000 km` 超距保护 |
| [PvEstimateCacheService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/service/PvEstimateCacheService.java) | Redis 24 小时 TTL 缓存与 Fail-Open 容错 |
| [PythonPvCalcClient.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/service/PythonPvCalcClient.java) | `WebClient` 阻塞调用、瞬时重试与下游异常分类映射 |
| [PvEstimateService.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/service/PvEstimateService.java) | 测算核心业务编排 |
| [PvEstimateController.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/controller/PvEstimateController.java) | REST 接口 `/api/pv/estimate`、`/api/pv/weather-grids/nearest`、`/api/pv/weather-grids` |
| [PvEstimateIntegrationTest.java](file:///d:/zdmk/dlmn/ruoyi-backend/src/test/java/com/ruoyi/loadsim/pvestimate/PvEstimateIntegrationTest.java) | H2 + 本地 `HttpServer` 仿真桩 + Mock Redis 的 5 项全链路集成测试 |

### 3.5 模块 4：Vue 3 前端页面（`ruoyi-frontend/`）
| 文件 | 说明 |
| :--- | :--- |
| [coordTransform.js](file:///d:/zdmk/dlmn/ruoyi-frontend/src/utils/coordTransform.js) | `WGS-84`、`GCJ-02`、`BD-09` 互转与纠偏距离计算 |
| [pvEstimateUtils.js](file:///d:/zdmk/dlmn/ruoyi-frontend/src/utils/pvEstimateUtils.js) | 8760 小时任意日切片、月平均日曲线、峰/谷日扫描、CSV 生成 |
| [coordAndPvUtils.test.mjs](file:///d:/zdmk/dlmn/ruoyi-frontend/src/utils/__tests__/coordAndPvUtils.test.mjs) | Node 内置测试运行器单元测试（4 项通过） |
| [loadsim.js](file:///d:/zdmk/dlmn/ruoyi-frontend/src/api/loadsim.js#L315-L320) | 导出 `pvEstimateApi` |
| [ChinaMapPicker.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/components/ChinaMapPicker.vue) | 选点组件（内置免 Key 中国交互图 + 随「运维管理 → 地图管理」配置显隐的高德在线地图） |
| [PvGenerationEstimateView.vue](file:///d:/zdmk/dlmn/ruoyi-frontend/src/views/loadsim/PvGenerationEstimateView.vue) | 测算主界面（坐标纠偏、物理参数、4 大 KPI 卡片、月度柱状图联动、典型日 24h 曲线与 CSV 导出） |
| [router/index.js](file:///d:/zdmk/dlmn/ruoyi-frontend/src/router/index.js#L82-L91) | 注册路由 `/pv/generation-estimate` |

---

## 四、各模块核心实现细节

### 4.1 气象数据底座与 UTC+8 标准化
1. **东西部双源路由与自动降级**（`select_source_chain`）：
   - 经度 **`< 80°E`**（如新疆喀什、和田）：直连 **PVGIS 5.3 TMY (`ERA5`)**。
   - 经度 **`≥ 80°E`**（中国中东部）：配置了 `NREL_API_KEY` 时优先调用 **NSRDB Himawari TMY（4km）**；请求失败或超范围时自动降级至 **PVGIS 5.3**；未配置密钥时自动走 PVGIS 兜底。
2. **流控与退避重试**：
   - `AsyncTokenBucketRateLimiter` + `asyncio.Semaphore` 强制将 PVGIS 速率限制在 **`≤ 10.0 req/s`**、并发 **`≤ 10`**（默认 `5.0 req/s`、并发 `5`）。
   - 遇到 HTTP `429`、`529`、`500`、`502`、`503`、`504` 或网络超时，优先遵循响应头 `Retry-After`，否则按指数退避 + 全抖动重试。
3. **UTC → UTC+8 环形年卷绕与半点能量守恒**：
   - TMY 各月数据往往取自不同历史年份。脚本将每条原始记录 `(month, day, hour, minute)` 映射到非闰参考年（默认 `2026`），剔除 `02-29` 后加上 `(8.0 - source_tz_offset_hours) * 60` 分钟偏移，并对全年总分钟数 **`525600`** 取模。使 `12-31 16:00..23:00 UTC` 自动卷绕到 `01-01 00:00..07:00+08:00`，保证 8760 小时无断档。
   - 若上游数据落在半点（如 `:30`），在 8760 小时环上做能量守恒插值（`0.5 * x[i-1] + 0.5 * x[i]`），保持全年总辐照量守恒的同时消除半小时太阳高度角相位误差。
   - **物理自检**：对东经 `[70, 140]` 区域断言北京时间 `09:00–17:00` 平均 GHI 显著高于深夜 `00:00–03:00`（且深夜均值 `≤ 5 W/m²`），防止时区反转。
4. **标准 CSV 6 列规范（UTF-8）**：
   `timestamp,ghi,dni,dhi,temp_air,wind_speed`（时间戳如 `2026-01-01T00:00:00+08:00`）。

### 4.2 Python 光伏计算微服务（`pvlib-python`）
1. **模型链与物性参数**（`pv_engine.py`）：
   - `Location(latitude=req.lat, longitude=req.lon, tz="Asia/Shanghai", altitude=req.altitude)`（计算阶段统一在 `UTC` 索引执行，最终按 `Asia/Shanghai` 排序输出）
   - `PVSystem`：`surface_tilt=req.tilt`，`surface_azimuth=req.azimuth % 360.0`
   - **PVGIS 上游相位自适应修复**（`_repair_pvgis_hourly_start_phase`）：当检测到 PVGIS 5.3 TMY 上游在整点 `HH:00` 截断日出且以整点太阳高度角反算 `DNI` 时，先对日出过渡小时用 5 点积分晴空 × 次小时 `kt` 恢复真实 `GHI`；正常白天严格保留 ERA5 物理原始 `DHI` 并按区间中点 `HH:30` 重算闭合 `DNI`，仅在日出恢复、极低仰角（`zen > 85°`）或原 `DHI` 缺失小时回退 Erbs 分解，消除极早晚背面散射翘尾与早晚两肩偏低问题。
   - **斜面转置与全分量 IAM**：`perez_driesse` 连续斜面转置模型 + AR 减反膜玻璃（`n=1.3`）全分量光学修正（直射/环日使用 `physical`，天空散射/地面反射使用 `marion_diffuse`），`spectral_model="no_loss"`、`losses_model="no_loss"`。
   - **5 档安装方式热力学模型**：
     - `open_rack_glass_polymer`、`open_rack_glass_glass`、`close_mount_glass_glass`（间隙 `<5 cm` 贴近安装）、`insulated_back_glass_polymer` 采用 SAPM 参数；
     - `semi_integrated_rooftop`（工商业架空屋顶，间隙 `≥10 cm`）采用 PVsyst 半集成模型（`u_c=20, u_v=0, module_efficiency=0.20, alpha_absorption=0.9`）。
   - **器件与启动阈值参数**：功率温度系数 `gamma_pdc` 默认 `-0.0035/°C`（前端支持 HJT `-0.26%`、N 型 TOPCon `-0.30%`、单晶 PERC `-0.35%`、常规多晶 `-0.40%` 预设或自定义）、逆变器标称效率 `eta_inv_nom = 0.96`、低功率启动截止阈值 `inverter_startup_pct` 默认 `1.0%`（占逆变器额定直流输入功率 `inverter_pdc0_w`，低于阈值时交流出力置 `0`，消除 `<1 kW` 虚假微光并网小时；传 `0` 可关闭）。
2. **容配比限发与交直流瀑布流扣损**：
   - 逆变器交流上限与直流输入上限换算：
     `pac0_w = (capacity_kw * 1000) / dc_ac_ratio`
     `inverter_pdc0_w = pac0_w / eta_inv_nom`
   - 先扣逆变器前直流损耗（`dc_losses_pct`，默认按总损耗守恒拆分约 `71.4%`），再经 PVWatts 逆变器限发与低功率启动截止判定，最后扣逆变器后交流损耗（`ac_losses_pct`）：
     `net_ac_kw = (p_ac_raw_w / 1000.0) * (1.0 - ac_losses_pct / 100.0)`
3. **IEC 61724 出力指标**：
   - `annual_ac_kwh`：8760 小时净交流出力之和（kWh）
   - `specific_yield_kwh_per_kwp`：`annual_ac_kwh / capacity_kw`（等效满发小时数）
   - `capacity_factor`：`annual_ac_kwh / (capacity_kw * 8760)`
   - `performance_ratio`：`specific_yield_kwh_per_kwp / (sum(poa_global) / 1000.0)`
4. **安全与缓存**（`weather_loader.py`）：
   - 若设置 `PV_WEATHER_BASE_DIR`，通过 `Path.is_relative_to` 严格限制 CSV 必须位于基础目录内，越权返回 `403`；
   - 按 `(resolved_path, st_mtime_ns, st_size)` 缓存已校验的 8760 `DataFrame`，文件更新时自动失效重载。

### 4.3 Spring Boot 业务接入层
1. **REST 接口与权限**：
   - `POST /api/pv/estimate`：核心测算接口（`@PreAuthorize` 校验 `loadsim:pvestimate:view` / `loadsim:pvstorage:view` / `loadsim:rooftop:view`，`@Log` 记录操作审计；支持可选 `projectId` 做项目叶子节点执行校验）。
   - `GET /api/pv/estimate/saved?projectId=...`：读取当前项目在 `load_project_module_config`（`module_key = 'PV_ESTIMATE'`）中已绑定的选点、物理参数与测算结果。
   - `POST /api/pv/estimate/save`：保存当前项目的 `PV_ESTIMATE` 测算方案（校验 `loadsim:pvstorage:exec` / `loadsim:pvdata:edit` / `loadsim:rooftop:edit`）。
   - `POST /api/pv/estimate/sync-baseline`：保存 `PV_ESTIMATE` 并将 8760 小时出力序列（连同 `referenceCapKw = capacityKw`）归档为当前项目 `load_categorized_dataset` 的 `PV_BASELINE` 基准曲线；可选同时联动更新 `PV_STORAGE`（切换 AE 列为 `EXISTING_SERVICE`、对齐 `pvBaseCapRef` 并标记待重算），且结果汇总通过 `GET /api/loadsim/project/shared-context` 的 `pvEstimate` 字段透传。
   - `GET /api/pv/weather-grids/nearest?lat=...&lon=...`：供前端选点即时预览最近气象站。
   - `GET /api/pv/weather-grids`：返回所有 `READY` 状态网格列表，供地图散点展示。
2. **Haversine 两阶段空间匹配**：
   - 第一阶段以目标点为中心取 `±2.0°` 纬度、按 `1 / max(0.2, |cos(lat)|)` 缩放经度范围，走 `idx_weather_lat_lon` 索引检索；若命中为空，第二阶段回退全表 `READY` 网格。
   - 遍历候选点计算 Haversine 球面距离，若最近距离超过 `max-match-distance-km`（默认 `1000.0 km`）抛出 `404` 提示坐标可能不在中国区或非 WGS-84。
3. **Redis 24 小时缓存与 WebClient 容错**：
   - 缓存键：`pv:estimate:v1:` + SHA-256（签名版本 `p0v4`，涵盖经纬度、海拔、容量、倾角、归一化方位角、综合与交直流细分损耗、容配比、安装方式、时间偏移、`gammaPdc`、`inverterStartupPct`、区划码、气象文件路径及文件 SHA-256），写入 TTL 为 **`24` 小时**。支持 `bypassCache: true` 强制重算。
   - `WebClient` 配置 `maxInMemorySize = 4MB`（防止 8760 JSON 响应超出 Reactor Netty 默认 256KB 上限）；遇到瞬时 `5xx` 或网络抖动自动退避重试（默认 `max-retries: 1`），不可恢复错误分类映射为 `400`/`404`/`502`/`503`/`504`。

### 4.4 Vue 3 + ECharts 前端页面
1. **坐标系转换**：`coordTransform.js` 采用标准火星/百度加密逆变换，其中 `GCJ-02 → WGS-84` 使用 6 步不动点迭代反解（`gcj02ToWgs84Exact`），往返误差 `< 1e-6°`，并在 UI 中实时展示换算后的 `WGS-84` 坐标与位移米数。
2. **双模式选点地图**：
   - 默认开启**免 Key 离线中国经纬度画布**（基于 ECharts，叠加中国参考轮廓与东经 `80°E` 数据源分界线，点击画布任意位置或气象网格点即可拾取）。
   - 仅当管理员在「运维管理 → 地图管理」配置并启用高德 Web JS API Key 后显示**高德在线地图**切换入口，点击拾取 `GCJ-02` 后自动反解回传 `WGS-84`；未配置或停用时不显示高德地图。
3. **工程参数与双图表联动导出**：
   - 支持**容配比 (`dcAcRatio`) 与逆变器额定交流功率 (`inverterAcKw`) 双向联动**输入、5 档安装方式、功率温度系数快捷档位及逆变器启动阈值配置。
   - 月度发电量柱状图：支持点击任意月份柱子，联动下方 24 小时图跳转至该月 15 日。
   - 24 小时曲线图：支持任意月日选择、二分二至快捷切换、自动识别全年峰值日/谷值日、叠加当月平均日曲线对比，以及一键导出 UTF-8（带 BOM）8760 小时逐时交流出力 CSV。

---

## 五、接口契约参考

### 5.1 Spring Boot 对外测算接口 `POST /api/pv/estimate`
**请求示例（JSON）**：
```json
{
  "lat": 31.2304,
  "lon": 121.4737,
  "altitude": 13.0,
  "capacityKw": 100.0,
  "tilt": 25.0,
  "azimuth": 180.0,
  "lossesPct": 14.0,
  "dcAcRatio": 1.15,
  "mountingType": "semi_integrated_rooftop",
  "gammaPdc": -0.003,
  "inverterStartupPct": 1.0,
  "bypassCache": false
}
```
> 注：字段同时兼容 snake_case（如 `capacity_kw`、`losses_pct`、`dc_ac_ratio`、`mounting_type`、`dc_losses_pct`、`ac_losses_pct`、`gamma_pdc`、`inverter_startup_pct`、`bypass_cache`）；`altitude`、`gammaPdc`、`inverterStartupPct` 均可省略。

**响应示例（`AjaxResult`）**：
```json
{
  "code": 200,
  "msg": "光伏发电量测算完成",
  "data": {
    "annualAcKwh": 128260.52,
    "specificYieldKwhPerKwp": 1282.61,
    "performanceRatio": 0.7835,
    "capacityFactor": 0.1464,
    "monthlyAcKwh": [7421.3, 8110.5, "...共12项"],
    "hourlyAcKw": [0.0, 0.0, "...共8760项"],
    "matchedGrid": {
      "regionCode": "310100",
      "province": "上海市",
      "city": "上海市",
      "lat": 31.2304,
      "lon": 121.4737,
      "altitude": 13.0,
      "dataSource": "PVGIS",
      "distanceKm": 0.0,
      "filePath": "D:/zdmk/dlmn/pv-calc-service/data/weather/310100_31.2304_121.4737.csv"
    },
    "cacheHit": false,
    "elapsedMs": 312,
    "coordinateSystem": "WGS-84"
  }
}
```

### 5.2 Python 微服务接口 `POST /api/v1/pv/simulate`
- 健康检查：`GET /health`、`GET /api/v1/pv/health`
- 请求字段：`lat`, `lon`, `altitude`, `capacity_kw`, `tilt`, `azimuth`, `losses_pct`, `dc_losses_pct`, `ac_losses_pct`, `dc_ac_ratio`, `mounting_type`, `gamma_pdc`, `inverter_startup_pct`, `irradiance_time_offset_minutes`, `data_source`, `weather_file_path`
- 响应字段：`annual_ac_kwh`, `specific_yield_kwh_per_kwp`, `performance_ratio`, `capacity_factor`, `monthly_ac_kwh`（12 项）, `hourly_ac_kw`（8760 项）

---

## 六、配置参数与环境变量

### 6.1 Spring Boot（`application.yml` / 环境变量）
| 配置项 | 环境变量 | 当前默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `pv.estimate.python-service-url` | `PV_CALC_SERVICE_URL` | `http://127.0.0.1:8001` | Python 微服务地址（本地默认 `8001` 以避开宿主机 `8000` 端口占用；容器内可设为 `http://pv-calc-service:8000`） |
| `pv.estimate.connect-timeout-ms` | `PV_CALC_CONNECT_TIMEOUT_MS` | `5000` | 连接超时（ms） |
| `pv.estimate.read-timeout-ms` | `PV_CALC_READ_TIMEOUT_MS` | `30000` | 响应读取超时（ms） |
| `pv.estimate.max-retries` | `PV_CALC_MAX_RETRIES` | `1` | 瞬时 5xx / 网络抖动重试次数 |
| `pv.estimate.cache-enabled` | `PV_CACHE_ENABLED` | `true`（`h2` profile 下 `false`） | 是否启用 Redis 缓存 |
| `pv.estimate.cache-ttl-hours` | `PV_CACHE_TTL_HOURS` | `24` | Redis 缓存 TTL（小时） |
| `spring.redis.host / port / password / database` | `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` / `REDIS_DB` | `127.0.0.1:6379 / 0` | Redis 连接参数 |

### 6.2 Python 计算微服务环境变量
| 环境变量 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `PV_WEATHER_BASE_DIR` | 空（Dockerfile 中为 `/data/weather`） | 允许读取的气象 CSV 根目录（防止目录穿越） |
| `PV_WEATHER_CACHE_SIZE` | `64` | LRU 缓存最大气象文件数量 |
| `PV_DEFAULT_GAMMA_PDC` | `-0.0035` | 组件功率温度系数（`/°C`） |
| `PV_DEFAULT_ETA_INV_NOM` | `0.96` | 逆变器标称效率 |
| `PV_DEFAULT_INVERTER_STARTUP_PCT` | `1.0` | 逆变器低功率启动截止阈值（`%` 逆变器额定直流输入功率，`0.0~5.0`） |
| `UVICORN_WORKERS` | `2`（Dockerfile） | Uvicorn 工作进程数 |

---

## 七、运行、扩容与测试验证

### 7.1 本地启动顺序
```powershell
# 1. 初始化 MySQL 表与菜单（首次）
mysql -u root -p ry_loadsim < sql/migrate_202611_weather_grid_index.sql

# 2. 下载或补充气象数据（可传入全量地级市/区县 CSV，如 --regions-csv all_cities.csv）
pv-calc-service\.venv\Scripts\python pv-calc-service\scripts\download_china_weather.py `
  --output-dir pv-calc-service\data\weather `
  --db-path-prefix "D:/zdmk/dlmn/pv-calc-service/data/weather" `
  --output-sql pv-calc-service\data\weather\seed_weather_grid_index.sql

# 2b. 增量升级：申请免费 NLR API Key (https://developer.nlr.gov/signup/) 后，
# 将中东部 (>=80°E) 既有 PVGIS 网格升级为 NSRDB Himawari 4km 卫星数据源（西部 <80°E 自动保留 PVGIS）
$env:NREL_API_KEY="你的_NLR_API_KEY"
$env:NREL_EMAIL="你的真实邮箱@example.org"
pv-calc-service\.venv\Scripts\python pv-calc-service\scripts\download_china_weather.py `
  --upgrade-to-nsrdb `
  --output-dir pv-calc-service\data\weather `
  --db-path-prefix "D:/zdmk/dlmn/pv-calc-service/data/weather" `
  --output-sql pv-calc-service\data\weather\seed_weather_grid_index.sql

# 3. 启动 Python 计算微服务
cd pv-calc-service
$env:PV_WEATHER_BASE_DIR="D:/zdmk/dlmn/pv-calc-service/data/weather"
.\.venv\Scripts\python -m uvicorn app.main:app --host 0.0.0.0 --port 8001

# 4. 启动 Java Spring Boot（8080）与 Vue 3 前端（8088）
# 前端访问：光伏测算中心 -> 光伏发电量测算 (/pv/generation-estimate)
```

### 7.2 Docker 生产部署建议
```bash
# 构建 Python 计算镜像
docker build -t pv-calc-service:1.0.0 ./pv-calc-service

# 以只读共享卷方式启动（与离线下载目录挂载一致）
docker run -d --name pv-calc-service -p 8000:8000 \
  -v /opt/dlmn/weather_data:/data/weather:ro \
  -e PV_WEATHER_BASE_DIR=/data/weather \
  pv-calc-service:1.0.0
```
> 若部署到 Linux 容器中，入库 `weather_grid_index.file_path` 应使用容器内路径前缀（运行下载脚本时指定 `--db-path-prefix /data/weather`），并将 Java 后端的 `PV_CALC_SERVICE_URL` 设为 `http://pv-calc-service:8000`（或宿主机地址）。

### 7.3 自动化测试命令清单
```powershell
# 1. 气象下载与 UTC+8 标准化脚本测试（11 项）
python -m unittest discover -s pv-calc-service\scripts -p "test_*.py" -v

# 2. FastAPI + pvlib 计算微服务测试（14 项）
pv-calc-service\.venv\Scripts\pytest -o cache_dir=pv-calc-service\.pytest_cache pv-calc-service\tests -v

# 3. Spring Boot 集成测试与 RBAC 回归测试（9 项）
mvn -f ruoyi-backend\pom.xml test "-Dtest=PvEstimateIntegrationTest,AuditLogIntegrationTest,RbacPermissionIntegrationTest"

# 4. 前端工具函数单元测试（8 项）与 Vite 打包验证
node --test ruoyi-frontend\src\utils\__tests__\coordAndPvUtils.test.mjs
npm --prefix ruoyi-frontend run build
```

---

## 八、常见报错排查

| 现象 / 报错信息 | 原因 | 解决方法 |
| :--- | :--- | :--- |
| `Table 'ry_loadsim.weather_grid_index' doesn't exist` | 尚未建表 | 执行 `sql/migrate_202611_weather_grid_index.sql` |
| `气象网格索引表暂无可用(READY)气象数据` | 表内无记录或 `status != 'READY'` | 运行 `download_china_weather.py` 并导入生成的 SQL |
| `本地气象文件缺失或未挂载`（404） | 数据库中的 `file_path` 与 Python 容器/宿主机实际路径不一致，或超出 `PV_WEATHER_BASE_DIR` | 检查 `weather_grid_index.file_path` 与 `PV_WEATHER_BASE_DIR` 是否指向同一物理目录 |
| `无法连接光伏物理计算微服务`（503）或调用到无关 8000 服务返回 404 | Python 微服务未启动，或端口与 `pv.estimate.python-service-url` 不一致 | 检查服务监听端口及 `application.yml` / `PV_CALC_SERVICE_URL`，修改配置后重启 Spring Boot |
| 未看到「光伏发电量测算」菜单 | 数据库 `sys_menu` 尚未写入 `4003` 或角色未重新登录刷新权限缓存 | 执行迁移脚本或重启 Java 后端（`DataSeedInitializer` 自动补齐）后重新登录 |
