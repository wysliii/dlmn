# 市政路灯前期普查建档与二期智慧照明模块 — 架构设计与使用手册

本文档全面说明基于 **RuoYi-LoadSim v3.8.8** 现有底座（Spring Boot 2.7 + MyBatis-Plus 3.5 + MySQL 8.0/H2 + Vue 3.4 + Element Plus + Dexie IndexedDB + 高德 2.0 / 天地图代理）实现的**市政路灯前期普查建档与地图纠偏模块**，以及为**二期正式智慧路灯运维模块**预留的资产转正、物联网绑定与 8760 负荷联动能力。

> **配套文档导航**：
> - 系统总体架构与运行逻辑说明书：[SYSTEM_ARCHITECTURE_AND_LOGIC.md](./SYSTEM_ARCHITECTURE_AND_LOGIC.md)
> - 全量生产部署与数据库升级指南：[DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md)
> - 全域 3D GIS 地图首页与 3D 建筑分层手册：[GIS_HOME_AND_3D_BUILDING_GUIDE.md](./GIS_HOME_AND_3D_BUILDING_GUIDE.md)

---

## 一、 模块定位与核心设计原则

针对 **4,000+ 盏市政路灯**的前期政府/业主普查建档及后续节能改造、智慧照明运维需求，本模块严格遵循四项落地原则：

1. **零新增中间件，100% 沿用现有系统底座**：直接复用当前 MySQL 8.0/H2 数据库、Spring Security + JWT + RBAC + 单子项目级数据权限（`ProjectAccessService`）、`LogicDeleteSqlInjector`（`del_flag` + `del_token`）、`LOADSIM_UPLOAD_DIR` 附件安全存储、`SysMapConfig` 高德/天地图运维中心及 Apache POI SXSSF 流式导出，**不引入 PostgreSQL、独立 FastAPI 服务或第二套 UI 框架**。
2. **三层解耦模型兼顾“全面 BOM 字段”与“单杆 ≤ 10 秒”**：
   - **配电控制柜层（`sl_cabinet`）**：100% 全量开箱建档（约 40~100 台），含电表户号、进线电流/CT、混接负载、亮灯策略等；
   - **路段模板层（`sl_road`）**：进新路填 1 次（30 秒），承载道路等级、默认配电箱、典型灯具款式、高空车通行条件、光学几何与支臂口径，新建灯杆全自动带入；
   - **灯杆点位层（`sl_pole`）**：**默认逐杆极速连拍模式（≤ 10 秒/杆）**，一键“保存并录下一杆 (+1)”自动沿用上一杆全部属性并把杆号末尾数字 `+1`；长支路或摸底阶段可按需切至“路段抽样（`TYPICAL` / `BOUNDARY` / `SPECIAL_FAULT`）”；改造/单灯高阶字段默认折叠为“高级选填区”，绝不拖慢现场节奏。
3. **以微信扫码免登录为主 + 完整离线防丢单**：PC 端支持为同一项目按片区/外包小组生成**多个可独立启停、设有效期、可下载群发海报的二维码**（`/streetlight-share/:token`）；前端引入超轻 **`dexie`（IndexedDB）** 与零依赖原生 Canvas 压图底栏水印，弱网/断网全离线缓存，恢复网络按 **`配电箱 → 路段 → 灯杆 → 照片`** 拓扑顺序幂等同步。
4. **单表全生命周期平滑演进（二期免迁表、免返工）**：`sl_cabinet` / `sl_road` / `sl_pole` 直接作为正式资产表底座，内置 `lifecycle_stage`（`SURVEY → DESIGN → CONSTRUCTING → ACTIVE → RETIRED`）、`asset_code`、`iot_device_uid`、`comm_protocol`、`retrofit_power_w` 锚点字段，一期普查审核后一键转正为二期在运资产。

---

## 二、 系统架构与数据流拓扑

```mermaid
flowchart TD
    WX["微信扫码免登录采集 H5\n/streetlight-share/:token (主入口)\nDexie IndexedDB 离线库 + 原生 Canvas 底栏水印"] -->|"HTTPS :443"| NGX["Nginx 反向代理网关"]
    MOB["内部账号手机端\n/m/streetlight-field (JWT 登录)"] -->|"HTTPS :443"| NGX
    PC["PC 端路灯工作台\n7000专项改造 -> 7100路灯普查与智慧照明"] -->|"HTTP/HTTPS"| NGX

    NGX --> SEC["Spring Security + Audit\n放行 /api/public/streetlight-share/**"]
    SEC --> CTRL["StreetlightSurveyController\n& PublicStreetlightShareController"]

    CTRL --> SVC["StreetlightSurveyService / ShareService / FileAndExportService"]
    SVC --> MAP["复用 SysMapConfig + 高德/天地图代理\ncoordTransform.js (GCJ-02 <-> WGS-84)"]
    SVC --> ACC["复用 ProjectAccessService\n单项目编辑 & GROUP 父级分组汇总"]
    SVC --> DB[("MySQL 8.0 / H2 (ry_loadsim)\n6张 sl_* 正式资产底座表")]
    SVC --> DISK[("LOADSIM_UPLOAD_DIR/streetlight/\n安全鉴权图片 + @Async 异步照片ZIP")]

    DB -.->|"二期平滑演进：lifecycle_stage=ACTIVE\n绑定 iot_device_uid"| P2["二期智慧路灯运维模块\n单灯/集中器 IoT + 8760负荷曲线 + /home 3D GIS"]
```

---

## 三、 工程文件清单

### 3.1 数据库脚本与启动初始化
| 文件 | 说明 |
| :--- | :--- |
| [sql/migrate_202612_streetlight_survey.sql](../sql/migrate_202612_streetlight_survey.sql) | 生产 MySQL 8.0+ 幂等增量升级脚本（6 张 `sl_*` 表 + 菜单 `7100/7101/7102` 及 `operator`/`viewer` 角色授权） |
| [ruoyi-backend/src/main/resources/schema-h2.sql](../ruoyi-backend/src/main/resources/schema-h2.sql) | H2（MySQL 兼容模式）测试建表同步脚本 |
| [DataSeedInitializer.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/config/DataSeedInitializer.java) | 启动阶段自动幂等建表 `ensureStreetlightTablesExist()` 与菜单种子初始化 |
| [LoadProjectService.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/service/LoadProjectService.java) | 删除项目时级联软删除 `sl_*` 数据与失效外链令牌，且防止有路灯数据的叶子项目被误转为分组 |

### 3.2 后端源码（`com.ruoyi.loadsim.streetlight`）
| 文件 | 核心职责 |
| :--- | :--- |
| `domain/SlCabinet.java`、`SlRoad.java`、`SlPole.java`、`SlSurveyFile.java`、`SlSurveyShare.java`、`SlExportTask.java` | 6 张业务实体（支持 `LogicDeleteSqlInjector` 的 `delFlag`/`delToken` 联合唯一防冲突） |
| `mapper/Sl*Mapper.java`（6 个） | MyBatis-Plus Mapper，已注册至 [RuoYiLoadSimApplication.java](../ruoyi-backend/src/main/java/com/ruoyi/RuoYiLoadSimApplication.java) `@MapperScan` |
| [StreetlightAsyncConfig.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/config/StreetlightAsyncConfig.java) | 启用 `@EnableAsync` / `@EnableScheduling` 与有界异步照片打包线程池 `streetlightExportExecutor` |
| [StreetlightSurveyService.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/service/StreetlightSurveyService.java) | 三层幂等同步、单项目/父级 `GROUP` 汇总、批量纠偏、审核转正、本机防误删校验、功率/故障/预警/BOM 计算引擎 |
| [StreetlightShareService.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/service/StreetlightShareService.java) | 一项目多片区微信扫码二维码生命周期管理、公开引导（含安全地图配置下发与去重点位快照） |
| [StreetlightFileAndExportService.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/service/StreetlightFileAndExportService.java) | 安全图片读写（`nosniff` + `CSP sandbox`）、5-Sheet POI SXSSF 流式 Excel、WGS-84 GeoJSON/KML、按路即时 ZIP 与全量 `@Async` 照片 ZIP（含每日 03:30 清理过期 24h 临时包） |
| [StreetlightSurveyController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/controller/StreetlightSurveyController.java) | PC 端与内部手机端鉴权 REST API（`/api/loadsim/streetlight/**`） |
| [PublicStreetlightShareController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/controller/PublicStreetlightShareController.java) | 微信扫码免登录公开 REST API（`/api/public/streetlight-share/**`，含滑动窗口防刷限流与天地图瓦片降级代理） |
| [StreetlightSurveyIntegrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/StreetlightSurveyIntegrationTest.java) | 14 步端到端 H2 集成测试（涵盖 RBAC、多码、幂等同步、防误删、分组汇总、功率/故障/预警口径、5 类导出与级联删除） |

### 3.3 前端源码（`ruoyi-frontend/src/`）
| 文件 | 核心职责 |
| :--- | :--- |
| [api/streetlight.js](../ruoyi-frontend/src/api/streetlight.js) | `streetlightApi`（鉴权）与 `publicStreetlightShareApi`（免登录）全套接口封装 |
| [utils/streetlightFieldUtils.js](../ruoyi-frontend/src/utils/streetlightFieldUtils.js) | 全量字典常量、杆号末位 `+1`（`incrementCodeSuffix`）、白天防误填（`defaultLampStatusForClock`）、真实功率核算与纯函数工具 |
| [utils/streetlightDb.js](../ruoyi-frontend/src/utils/streetlightDb.js) | 基于 `dexie` 的 IndexedDB 离线库（`cabinets`/`roads`/`poles`/`photos`/`drafts`/`meta`）与拓扑顺序队列同步器 |
| [utils/streetlightPhotoUtils.js](../ruoyi-frontend/src/utils/streetlightPhotoUtils.js) | 零依赖 Canvas 长边 1280px 压缩（~350KB）与独立深色底部无遮挡水印条绘制 |
| [views/loadsim/streetlight/StreetlightFieldMobileView.vue](../ruoyi-frontend/src/views/loadsim/streetlight/StreetlightFieldMobileView.vue) | 手机 H5 极速采集视图（同时服务 `/streetlight-share/:token` 与 `/m/streetlight-field`），支持高德地图+Supercluster 聚合、无网盲采退化、主界极简 + 高级选填折叠 |
| [views/loadsim/streetlight/StreetlightSurveyManageView.vue](../ruoyi-frontend/src/views/loadsim/streetlight/StreetlightSurveyManageView.vue) | PC 端路灯普查与高德地图拖点纠偏大屏、三表筛选、批量归属修正、审核转正、安全照片预览与异步 ZIP 任务抽屉 |
| [views/loadsim/streetlight/StreetlightShareDialog.vue](../ruoyi-frontend/src/views/loadsim/streetlight/StreetlightShareDialog.vue) | 一项目多片区微信扫码二维码配置与微信群海报一键下载弹窗 |
| [views/loadsim/streetlight/StreetlightDashboardView.vue](../ruoyi-frontend/src/views/loadsim/streetlight/StreetlightDashboardView.vue) | PC 端统计与功率驾驶舱（支持单项目与 `GROUP` 分组跨项目汇总、ECharts 柱状分析、箱杆/路段偏差预警、二期 BOM 初判与故障清册） |
| [utils/__tests__/streetlightUtils.test.mjs](../ruoyi-frontend/src/utils/__tests__/streetlightUtils.test.mjs) | Node 原生单元测试（验证编号自增、昼夜默认状态、主副灯与镇流器损耗及太阳能剔除口径） |

---

## 四、 6 张核心数据库表与菜单权限规划

### 4.1 数据表总览
| 表名 | 唯一与空间索引 | 核心作用与二期锚点 |
| :--- | :--- | :--- |
| `sl_cabinet` | `uk_sl_cab_uuid (client_uuid, del_token)`<br/>`uk_sl_cab_proj_code (project_id, temp_code, del_token)`<br/>`idx_sl_cab_geo (project_id, longitude, latitude)` | 配电控制柜全量建档：含电表户号、总空开(A)、CT 变比、亮灯策略、空间/信号、混接多选；预留 `lifecycle_stage`、`asset_code`、`iot_device_uid`、`comm_protocol` |
| `sl_road` | `uk_sl_road_uuid (client_uuid, del_token)`<br/>`uk_sl_road_proj_code (project_id, road_code, del_token)` | 路段模板（1 条路填 1 次）：默认配电箱、预估杆数、典型款式、支臂口径、高空车通行条件、路宽/杆距/布灯方式、旧 LED 调光能力、镇流器类型 |
| `sl_pole` | `uk_sl_pole_uuid (client_uuid, del_token)`<br/>`idx_sl_pole_proj_cab`、`idx_sl_pole_proj_road`<br/>`idx_sl_pole_geo (project_id, longitude, latitude)` | 灯杆与灯具点位：含 `point_role` + `rep_pole_count`（杜绝抽样重算）、主/副灯不等功率、供电模式、标准口、杆材/检修门/空开/附挂、白天默认 `UNKNOWN` 灯具状态；预留 `asset_code`、`iot_device_uid`、`retrofit_power_w` |
| `sl_survey_file` | `uk_sl_file_uuid (file_uuid, del_token)`<br/>`idx_sl_file_target (project_id, target_type, target_uuid)` | 分类现场照片元数据（`far`/`inside`/`meter`/`nameplate`/`pole_full`/`head_up`/`door_inside`），落盘 `${loadsim.upload-dir}/streetlight/project_{id}/YYYYMMDD/` |
| `sl_survey_share` | `uk_sl_share_token (share_token)`<br/>`idx_sl_share_proj (project_id, enabled)` | 微信扫码免登录外链二维码（支持同项目建多个独立片区码，含启停、过期时间、允许传图、同步计数） |
| `sl_export_task` | `idx_sl_export_proj (project_id, create_time)` | 3.5GB+ 全量照片 ZIP 异步打包任务状态与进度追踪表（24h 定时清理磁盘临时包） |

### 4.2 菜单与按钮权限标识（挂于 `7000 专项改造计算` 下）
> 保留既有 `7002 照明改造计算`（`/retrofit/lighting`）不变，新增平级二级目录 `7100`，确保历史建筑收资与测试零回归。

| 菜单 ID | 名称 | 路由 / 权限标识 | 默认授权角色 |
| :--- | :--- | :--- | :--- |
| `7100` | 路灯普查与智慧照明 | 目录 `/streetlight-center` | `admin`、`operator`、`viewer` |
| `7101` | 路灯普查与地图台账 | `/streetlight/survey-manage` (`loadsim:streetlight:view`) | `admin`、`operator`、`viewer` |
| `71011` | 路灯数据编辑纠偏 | 按钮 `loadsim:streetlight:edit` | `admin`、`operator` |
| `71012` | 路灯数据审核转正 | 按钮 `loadsim:streetlight:audit` | `admin`（可按需授予审核员） |
| `71013` | 路灯数据删除 | 按钮 `loadsim:streetlight:remove` | `admin` |
| `71014` | 台账与照片包导出 | 按钮 `loadsim:streetlight:export` | `admin`、`operator`、`viewer` |
| `71015` | 扫码二维码管理 | 按钮 `loadsim:streetlight:share` | `admin`、`operator` |
| `7102` | 路灯普查统计与功率看板 | `/streetlight/dashboard` (`loadsim:streetlight:view`) | `admin`、`operator`、`viewer` |

---

## 五、 核心算法口径与安全边界

### 1. 折算杆数与真实市电装机功率口径
* **总灯杆数（杜绝抽样重复统计）**：全项目统一按 $\sum \text{rep\_pole\_count}$ 计算，后端强制约束：
  - `SINGLE`（逐杆）恒为 `1`；
  - `BOUNDARY`（首尾边界打卡）恒为 `0`；
  - `TYPICAL`（路段典型样本）为代表杆数 $N$；
  - `SPECIAL_FAULT`（抽样下异形/故障补记）若已包含于典型杆则填 `0`，未包含则填 `1`。
* **市电折算真实总功率（单位统一 `kW`）**：
  - 严格**剔除太阳能路灯（`lamp_type = 'SOLAR'`）**，太阳能单列统计不混入市电改造基线；
  - 高压钠灯/金卤灯按关联路段镇流器类型叠加真实系统功耗系数 $K_{\text{ballast}}$（电感/未知取 **`1.15`**，电子取 **`1.08`**；LED 取 **`1.00`**；其他取 `1.05`）：
  $$P_{\text{real}}(\text{kW}) = \sum_{\text{非太阳能}} \frac{\text{rep\_pole\_count} \times (\text{main\_head\_count} \times \text{main\_power\_w} + \text{sub\_head\_count} \times \text{sub\_power\_w}) \times K_{\text{ballast}}}{1000}$$
* **实测故障率口径（防止白天摸排歪曲故障率）**：移动端在 `06:30–18:30` 自动将 `lamp_status` 默认置为 `UNKNOWN`（白天未测）；看板核算故障率时严格剔除 `UNKNOWN` 点位，仅以已实测亮灯的杆数为分母。
* **自动对账预警**：
  - 配电箱：`est_lamp_count > 0` 且实绑总灯头数与预估偏差超 `±20%` 自动进入预警列表；
  - 路段：`est_pole_count > 0` 且实采折算杆数与预估偏差超 `±20%` 自动进入预警列表。

### 2. 微信扫码免登录安全防线
* `SecurityConfig` 仅放行 `/api/public/streetlight-share/**`，通过 24 字节高熵随机 `shareToken` 强绑定单一 `project_id`，禁止跨项目读写；
* 内置按 `IP + Token 前缀` 滑动窗口限流（读 120/min、同步 60/min、传图 80/min、瓦片代理 360/min）；
* 手机端首次打开自动生成持久化 `create_device_id`；外链用户可见同项目已采点位防漏采重采，但**仅允许修改/删除本机采集且 `audit_status != 'APPROVED'` 的未审核记录**，一旦管理员审核通过（或他人采集），公开端修改/删除即返回 `403`。

---

## 六、 REST API 接口速查

### 6.1 鉴权管理端（`/api/loadsim/streetlight`）
| 方法与路径 | 权限 | 说明 |
| :--- | :--- | :--- |
| `GET /overview` | `loadsim:streetlight:view` | 查询单项目或父级 `GROUP` 的配电箱/路段/灯杆全量明细（支持片区/道路/审核/待纠偏/故障/关键词筛选） |
| `GET /dashboard` | `loadsim:streetlight:view` | 获取单项目或父级 `GROUP` 汇总看板 KPI、光源/片区统计、对账预警、BOM 初判与故障清册 |
| `POST /sync-batch` | `loadsim:streetlight:edit` | 拓扑批量幂等同步（`cabinets → roads → poles`） |
| `POST /cabinet/save`、`/road/save`、`/pole/save` | `loadsim:streetlight:edit` | 单条新增/修改 |
| `POST /pole/batch-update` | `loadsim:streetlight:edit` | 批量修正选中灯杆的片区、道路名与配电箱归属 |
| `PUT /coords` | `loadsim:streetlight:edit` | PC 地图拖拽单点坐标纠偏（WGS-84，自动清除 `need_map_fix`） |
| `POST /audit` | `loadsim:streetlight:audit` | 批量审核通过/驳回，支持 `promoteToActive=true` 一键转正为二期在运资产（`ACTIVE`）并生成 `asset_code` |
| `DELETE /{targetType}/{id}` | `loadsim:streetlight:remove` | 逻辑删除指定配电箱/路段/灯杆及其挂载照片 |
| `GET /files`、`POST /files/upload`、`GET /files/{fileId}/content`、`DELETE /files/{fileId}` | `view` / `edit` / `remove` | 现场分类照片安全读写与预览 |
| `GET /shares`、`POST /shares/save`、`POST /shares/reset-token`、`DELETE /shares/{shareId}` | `loadsim:streetlight:share` | 多片区采集二维码管理与令牌重置 |
| `GET /export/excel`、`/export/geojson`、`/export/kml` | `loadsim:streetlight:export` | 导出 5-Sheet Excel 台账、WGS-84 GeoJSON 与 KML（奥维互动地图） |
| `GET /export/photos-instant` | `loadsim:streetlight:export` | 即时打包当前筛选照片 ZIP（≤ 300 张，规范命名 `片区/道路/箱号_杆号_分类_序号.jpg`） |
| `POST /export/photos-async`、`GET /export/tasks`、`GET /export/tasks/{taskId}`、`GET /export/tasks/{taskId}/download` | `loadsim:streetlight:export` | 后台 `@Async` 异步全量照片打包、进度轮询与下载 |

### 6.2 微信扫码公开端（`/api/public/streetlight-share/{shareToken}`）
| 方法与路径 | 说明 |
| :--- | :--- |
| `GET /bootstrap` | 校验令牌有效性，返回项目元信息、二维码配置、高德/天地图安全运行态配置及同项目去重点位快照 |
| `POST /sync` | 离线队列拓扑幂等批量同步（自动记录 `share_id`、`create_device_id`、`surveyor_name` 并累加 `sync_count`） |
| `DELETE /records/{targetType}/{clientUuid}` | 仅允许删除本机采集且未审核通过的记录 |
| `GET /files`、`POST /files/upload`、`GET /files/{fileId}/content`、`DELETE /files/{fileId}` | 按 `file_uuid` 幂等上传压缩水印照片、预览与删除本机照片 |
| `GET /tiles/tdt/{layer}/{z}/{x}/{y}` | 天地图瓦片降级限流代理（隐藏后端天地图密钥） |

---

## 七、 现场作业与上线操作指引

### 1. 管理员发码与上线准备（3 步）
1. **生产数据库与 HTTPS**：在生产 MySQL 执行 [migrate_202612_streetlight_survey.sql](../sql/migrate_202612_streetlight_survey.sql)；在 [deploy/nginx.conf](../deploy/nginx.conf) 配置公网域名与 `443 ssl` HTTPS 证书（手机微信调用 GPS 强制要求 HTTPS）；在 **「运维管理 → 地图管理」** 启用高德地图 Key。
2. **建立项目树**：在 **「项目树形管理」** 新建路灯项目（场景画像选 **`市政路灯照明 (MUNICIPAL_STREETLIGHT)`**；若多片区分标段可在父级 `GROUP` 分组下建多个子项目，看板自动支持分组汇总）。
3. **生成片区二维码**：进入 **「专项改造计算 → 路灯普查与智慧照明 → 路灯普查与地图台账」**，点击 **「微信扫码发码(二维码)」**，按队伍/片区新建二维码并下载海报发微信群。

### 2. 现场人员 10 秒作业流
1. 微信扫码打开链接 → 首次登记真实姓名；
2. 遇到控制柜：点左下 **`+ 记配电箱`** → 核对落点 → 选填基本信息 + 拍箱体远景/开门全貌/电表特写 → 保存；
3. 进入一条新路：点顶部路段胶囊条 → 30 秒建好路段模板（绑定默认配电箱）；
4. 沿路逐杆普查：点右下 **`+ 记灯杆`** → 首杆选好光源/功率/杆高 → 点 **`保存并继续录下一杆 (+1)`** → 下一杆仅需**确认位置 → 拍 1 张照 → 提交**；无网区自动离线缓存，有信号后点右上角橙色 **`同步(N)`** 一键清零。

### 3. 回归验证命令
```bash
# 后端全量测试（含 StreetlightSurveyIntegrationTest，90 个用例）
LOADSIM_LICENSE_PATH=/path/to/license.lic LOADSIM_LICENSE_STATE_PATH=/tmp/loadsim-test.state \
  mvn -f ruoyi-backend/pom.xml test

# 前端单元测试（含 streetlightUtils.test.mjs，85 个用例）与生产构建
node --test ruoyi-frontend/src/utils/__tests__/*.test.mjs ruoyi-frontend/src/views/loadsim/scada/__tests__/*.test.mjs ruoyi-frontend/src/gis/__tests__/*.test.mjs
npm --prefix ruoyi-frontend run build
```

---

## 八、 二期正式智慧路灯模块平滑演进路线

一期普查数据完成 PC 端审核并点击 **「审核并转正资产 (ACTIVE)」** 后，二期无需重建数据库或迁移表，直接基于同一批 `sl_cabinet` / `sl_road` / `sl_pole` 扩展：
1. **物联网硬件上线**：现场安装集中器与单灯控制器时，扫码将硬件唯一标识写入预留列 `iot_device_uid` 与 `comm_protocol`（Cat.1 / NB-IoT / PLC / LoRa），直接承接既有 GIS 坐标、配电箱拓扑与历史踏勘照片；
2. **8760 负荷曲线与源网荷储联动**：按项目经纬度计算全年 365 天日落开灯/日出关灯与后半夜调光曲线，生成改造前/后 8760 小时路灯负荷写入 `load_categorized_dataset`，改造经济性结论写入 `load_project_module_config`（`module_key = 'STREETLIGHT_RETROFIT'`）汇入项目综合总表；
3. **全域 3D GIS 首页大屏接入**：在 `/home`（[HomeView.vue](../ruoyi-frontend/src/views/home/HomeView.vue)）叠加路灯项目配电箱/路段分布与故障告警图层。
