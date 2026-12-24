# 供暖设计热负荷计算器 — 概要与详细设计说明书

| 项 | 内容 |
| :--- | :--- |
| 文档版本 | v1.1（2026-12-18 需求访谈定稿版） |
| 对应需求 | [HEAT_LOAD_CALC_REQUIREMENTS.md](./HEAT_LOAD_CALC_REQUIREMENTS.md)（`FR-01` ~ `FR-10`、`D1` ~ `D9`） |
| 上游只读数据源 | 项目管理（`load_project`）、项目收资（`load_project_survey`）、屋面光伏排布（`ROOFTOP_PV`，可选已有周长） |
| 核心设计原则 | ① 后端唯一算法真源（严格对齐 Excel 规范版）；② **零新增业务表**，复用 `load_project_module_config` 承载双工况方案；③ 参数库带版本号可追溯；④ **首期独立闭环、零侵入既有业务代码**（只读拉取上游数据，暂不改动任何下游模块） |

---

## 一、总体架构与数据流拓扑

```mermaid
flowchart LR
    subgraph UP["上游只读数据源与导入 (P1)"]
        PRJ["load_project (只读)<br/>项目名 / 盟市区县 / WGS-84坐标 / scene_type"]
        SUR["load_project_survey (只读)<br/>总面积·人数 / 分栋台账·门窗·末端·超高·照明"]
        ROOF["ROOFTOP_PV (只读，可选)<br/>同名楼栋已有屋面长宽/多边形周长"]
        XLS_IN["既有 6-Sheet Excel 计算表<br/>上传解析一键回填"]
    end

    subgraph HL["新增独立模块：供暖设计热负荷计算 (/heatpump/heat-load)"]
        PRE["HeatLoadPrefillService<br/>只读预填 + 拉取式变更检测 + 差异勾选同步"]
        CALC["HeatLoadCalculator<br/>纯函数双工况引擎 (BASELINE + RETROFIT)"]
        PARAM["HeatLoadParamRegistry<br/>内蒙古14城 + 表B~E (带版本号)"]
        DOC["HeatLoadExcelService & HeatLoadPdfService<br/>标准 A4 计算书 .pdf / 6-Sheet 活公式 .xlsx / .csv"]
        CFG[("load_project_module_config<br/>module_key = HEAT_LOAD_CALC")]
    end

    subgraph FUTURE["后续待接入下游模块 (P2，待相关模块改版定型后再做)"]
        F_DOWN["收资表复核展示 / 热泵选型工作台 /<br/>热泵策略与设备规格库联动 / 项目综合汇总总表"]
    end

    PRJ --> PRE
    SUR --> PRE
    ROOF --> PRE
    XLS_IN --> PRE
    PARAM --> CALC
    PRE --> CALC --> CFG
    CALC --> DOC
    CFG -. "首期暂不接入，仅沉淀标准 effectiveSummary" .-> FUTURE
```

---

## 二、菜单、路由与权限迁移设计

### 2.1 菜单与路由挂载（对应决策 `D2`）

| 属性 | 设计取值 |
| :--- | :--- |
| 父级目录 | `menu_id = 5000`，名称由 `热泵改造` 更新为 **`供暖与热泵改造`**（位于 `7000 专项改造计算` 下第 1 项） |
| 新增菜单 | `menu_id = 5004`，名称 **`供暖设计热负荷计算`**，`order_num = 1`；原有 `5003 / 5001 / 5002` 顺延为 `2 / 3 / 4` |
| 前端路由 | `path: '/heatpump/heat-load'`，`name: 'HeatLoadCalc'`，`component: () => import('@/views/loadsim/heatload/HeatLoadCalcView.vue')` |
| 权限标识 | 页面：`loadsim:heatload:view`（路由兼容 `['loadsim:heatload:view', 'loadsim:heatpump:view']`）；按钮：`50041` `loadsim:heatload:edit`（导入/保存）、`50042` `loadsim:heatload:export`（导出 PDF/Excel/CSV） |
| License 策略 | **不写入** `LicenseInterceptor.ROUTE_FEATURE_RULES`（同收资表与路灯模块，仅校验平台基础授权 + JWT + RBAC + 项目数据权限，现场升级免重签 `license.lic`） |

### 2.2 数据库幂等升级脚本（`sql/migrate_202612_heat_load_calc.sql`）

同时在 `sql/ry_loadsim_schema.sql`、`ruoyi-backend/src/main/resources/schema-h2.sql` 及 `DataSeedInitializer.java` 中同步种子菜单与角色授权：

```sql
-- 1. 二级目录更名与同级菜单排序顺延
UPDATE sys_menu
   SET menu_name = '供暖与热泵改造',
       remark    = '供暖设计热负荷计算、热泵选型、负荷数据管理与策略测算'
 WHERE menu_id = 5000;

UPDATE sys_menu SET order_num = 2 WHERE menu_id = 5003;
UPDATE sys_menu SET order_num = 3 WHERE menu_id = 5001;
UPDATE sys_menu SET order_num = 4 WHERE menu_id = 5002;

-- 2. 插入供暖设计热负荷计算页面与按钮权限
INSERT INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, menu_type,
                      visible, status, perms, icon, remark, del_flag)
SELECT 5004, '供暖设计热负荷计算', 5000, 1, '/heatpump/heat-load', 'loadsim/heatload/HeatLoadCalcView',
       'C', '0', '0', 'loadsim:heatload:view', 'HotWater', 'GB50736 方案阶段峰值设计热负荷与热指标计算', '0'
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_id = 5004);

INSERT INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, menu_type,
                      visible, status, perms, icon, remark, del_flag)
SELECT 50041, '热负荷导入与保存', 5004, 1, '', '', 'F', '0', '0', 'loadsim:heatload:edit', '#', '', '0'
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_id = 50041);

INSERT INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, menu_type,
                      visible, status, perms, icon, remark, del_flag)
SELECT 50042, '热负荷报告导出', 5004, 2, '', '', 'F', '0', '0', 'loadsim:heatload:export', '#', '', '0'
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_id = 50042);

-- 3. 存量角色平滑继承授权（凡已有热泵查看/编辑权限的角色自动获得对应热负荷权限）
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT DISTINCT rm.role_id, 5004
  FROM sys_role_menu rm
 WHERE rm.menu_id IN (5001, 5002, 5003)
   AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id = rm.role_id AND x.menu_id = 5004);

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT DISTINCT rm.role_id, m.menu_id
  FROM sys_role_menu rm
  JOIN (SELECT 50041 AS menu_id UNION ALL SELECT 50042) m
 WHERE rm.menu_id IN (50011, 50021, 50031)
   AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id = rm.role_id AND x.menu_id = m.menu_id);
```

> 注：与 `migrate_202612_streetlight_survey.sql` 保持一致，对 `sys_role.permissions` 字符串列同步做幂等追加（针对 `operator` / `viewer` 等内置角色），确保双轨权限校验一致通过。

---

## 三、数据存储与双工况模型设计

### 3.1 零新增表存储选型

直接复用现有跨模块方案表 **`load_project_module_config`**，新增模块键 **`module_key = 'HEAT_LOAD_CALC'`**（使系统持久化模块键由 7 类扩展为 8 类）：
- `config_json`：存储双工况输入（`BASELINE` + 可选 `RETROFIT`）、生效主工况标识 `activeScenario`、字段来源标记、收资快照摘要 `prefill` 与报告签署元数据 `reportMeta`。
- `result_json`：存储服务端权威计算出的双工况结果、改造前后对比差值 `comparison` 以及指向当前生效主工况的顶层标准摘要 `effectiveSummary`（便于后续其他模块改版完成后直接读取，无需迁移数据）。
- 完整继承现有的 `del_flag + del_token` 与项目级联删除。

### 3.2 `config_json` 标准结构（支持双工况）

```json
{
  "schemaVersion": 1,
  "paramVersion": "GB50736-2012/NM-2026.12",
  "activeScenario": "BASELINE",
  "retrofitEnabled": true,
  "scenarios": {
    "BASELINE": {
      "label": "现状基准工况",
      "global": {
        "cityKey": "BAYANNUR_LINHE",
        "cityName": "巴彦淖尔(临河)",
        "customCity": false,
        "outdoorTempC": -15.3,
        "outdoorTempSource": "GB50736附录A·台站53513",
        "cityMatchBy": "CITY_NAME",
        "buildingType": "学校",
        "totalAreaM2": 28400,
        "totalPersons": 1718,
        "alpha": 0.30,
        "includeGains": false,
        "era": "2015_PLUS",
        "terminal": "RADIATOR",
        "solarLevel": "SUNNY"
      },
      "zones": [
        {
          "zoneId": "z_1",
          "name": "教学楼",
          "funcType": "教学",
          "surveyBuildingRef": "教学楼",
          "eraOverride": null,
          "areaM2": 6753,
          "persons": 1000,
          "floors": 4,
          "structHeightM": 3.9,
          "netHeightM": 3.3,
          "perimeterM": 286.0,
          "wwr": 0.377,
          "indoorTempC": 20.0,
          "orientation": "S",
          "envelope": {
            "wall":  { "tier": "节能65%构造",  "u": 0.45, "k": 1.0, "tierOverridden": false, "uOverridden": false },
            "win":   { "tier": "Low-E中空",    "u": 1.80, "k": 1.0, "tierOverridden": false, "uOverridden": false },
            "roof":  { "tier": "屋面节能改造", "u": 0.35, "k": 1.0, "tierOverridden": false, "uOverridden": false },
            "floor": { "tier": "地面有保温",   "u": 0.30, "k": 1.0, "tierOverridden": false, "uOverridden": false }
          },
          "infil": { "n1": 0.30, "openPerHour": 2, "openMinutes": 5, "n2": 4.0 },
          "gains": { "sensibleWPerPerson": 70, "lightingWPerM2": 8 },
          "fieldSources": {
            "areaM2": "SURVEY",
            "floors": "SURVEY",
            "structHeightM": "SURVEY",
            "netHeightM": "MANUAL",
            "perimeterM": "MANUAL",
            "wwr": "MANUAL"
          }
        }
      ]
    },
    "RETROFIT": null
  },
  "prefill": {
    "surveyId": 12,
    "prefillHash": "sha256:9c41...",
    "syncedAt": "2026-12-18T09:30:00"
  },
  "reportMeta": {
    "projectTitle": "",
    "builderUnit": "",
    "calcStage": "方案设计",
    "calculatorName": "",
    "checkerName": "",
    "reviewerName": "",
    "designOrgName": ""
  }
}
```

**字段来源枚举（`fieldSources.*`）**：
- `SURVEY`：收资表带入（蓝标）
- `ROOFTOP`：屋面光伏排布同名楼栋已有周长带入（蓝标）
- `EXCEL_IMPORT`：上传 Excel 计算表导入（紫标）
- `PENDING_MANUAL`：收资与既有数据中缺失、**留空待工程师手填**（暖黄必填边框提示）
- `MANUAL`：工程师手填或人工修改确认

### 3.3 `result_json` 标准结构

```json
{
  "calcTime": "2026-12-18T09:35:10",
  "calcBy": "admin",
  "paramVersion": "GB50736-2012/NM-2026.12",
  "activeScenario": "BASELINE",
  "effectiveSummary": {
    "scenarioKey": "BASELINE",
    "scenarioLabel": "现状基准工况",
    "cityName": "巴彦淖尔(临河)",
    "outdoorTempC": -15.3,
    "terminal": "RADIATOR",
    "areaM2": 28400,
    "persons": 1718,
    "envelopeKw": 755.56,
    "infiltrationKw": 581.94,
    "designLoadKw": 1337.50,
    "heatIndexWm2": 47.10,
    "weightedIndoorTempC": 18.29,
    "infiltrationWm2": 20.49,
    "canSaveAndExport": true
  },
  "scenarios": {
    "BASELINE": {
      "checks": {
        "areaSumM2": 28400,
        "areaDiffM2": 0,
        "areaAligned": true,
        "personsSum": 1718,
        "personsDiff": 0,
        "personsAligned": true,
        "personsCheckRequired": false,
        "incompleteZoneCount": 0,
        "canSaveAndExport": true
      },
      "warnings": [
        { "code": "ZONE_HEAT_INDEX_HIGH", "zoneName": "体育馆", "message": "体育馆热指标 71.9 W/㎡ 高于多层节能楼常见区间 (45~65 W/㎡)" }
      ],
      "zones": [
        {
          "zoneId": "z_1",
          "name": "教学楼",
          "areaM2": 6753,
          "persons": 1000,
          "deltaT": 35.3,
          "heightAddRate": 0.0,
          "faces": [
            { "part": "wall",  "tier": "节能65%构造",  "u": 0.45, "areaM2": 2779.58, "k": 1.0, "lossKw": 44.15 },
            { "part": "win",   "tier": "Low-E中空",    "u": 1.80, "areaM2": 1682.02, "k": 1.0, "lossKw": 106.88 },
            { "part": "roof",  "tier": "屋面节能改造", "u": 0.35, "areaM2": 1688.25, "k": 1.0, "lossKw": 20.86 },
            { "part": "floor", "tier": "地面有保温",   "u": 0.30, "areaM2": 1688.25, "k": 1.0, "lossKw": 17.88 }
          ],
          "envelopeKw": 189.77,
          "n3": 0.667,
          "nTotal": 0.500,
          "volumeM3": 22284.9,
          "infiltrationKw": 131.77,
          "designLoadKw": 321.53,
          "heatIndexWm2": 47.61,
          "peopleKw": 0.0,
          "lightingKw": 0.0,
          "solarKw": 0.0,
          "dayNetLoadKw": null
        }
      ],
      "totals": {
        "envelopeKw": 755.56,
        "infiltrationKw": 581.94,
        "designLoadKw": 1337.50,
        "heatIndexWm2": 47.10,
        "areaM2": 28400,
        "persons": 1718,
        "weightedIndoorTempC": 18.29,
        "infiltrationWm2": 20.49,
        "byPart": {
          "wall": 183.96,
          "win": 346.62,
          "roof": 121.14,
          "floor": 103.84,
          "infiltration": 581.94
        }
      }
    },
    "RETROFIT": null
  },
  "comparison": null
}
```

### 3.4 内置参数库设计（对应决策 `D4`）

资源路径：`ruoyi-backend/src/main/resources/heatload/params-NM-2026.12.json`（只读加载至 `HeatLoadParamRegistry`）：
- **表 A（内蒙古 14 城 + 自定义）**：完整内置呼和浩特(`-17.0`, `53463`)、包头(`-16.6`, `53446`)、赤峰(`-16.2`, `54218`)、通辽(`-19.0`, `54135`)、鄂尔多斯东胜(`-16.8`, `53543`)、满洲里(`-28.6`, `50514`)、呼伦贝尔海拉尔(`-31.6`, `50527`)、巴彦淖尔临河(`-15.3`, `53513`)、乌兰察布集宁(`-18.9`, `53480`)、兴安盟乌兰浩特(`-20.5`, `50838`)、锡林郭勒盟锡林浩特(`-25.2`, `54102`)、二连浩特(`-24.3`, `53068`)，以及无独立台站的乌海(`-16.0`, 概算)、阿拉善盟巴彦浩特(`-15.0`, 概算)。每条附行政区划别名数组（如 `["巴彦淖尔", "临河", "乌拉特"]`）与台站经纬度（用于省内无别名匹配时的 Haversine 最近台站回退）。外加特殊项 `CUSTOM`（自定义城市与温度）。
- **表 B（围护构造 U 值）**：外墙 5 档、外窗 6 档、屋面 3 档、地面 2 档（`地面无保温 0.50` / `地面有保温 0.30`），每部位均支持 `自定义`。
- **表 C（5 档年代默认构造）**、**表 D（7 朝向 × 3 太阳档辐射得热强度）**、**表 E（换气次数与得热参考区间）**：与 Excel `参数表` 逐字一致。

---

## 四、后端模块与核心服务设计

### 4.1 包结构（`com.ruoyi.loadsim.heatload`）

```text
ruoyi-backend/src/main/java/com/ruoyi/loadsim/heatload/
├── controller/
│   └── HeatLoadCalcController.java      # REST API (/api/loadsim/heat-load/**)
├── service/
│   ├── HeatLoadCalcService.java         # 方案读写、试算、保存、拉取式上游变更检测
│   ├── HeatLoadPrefillService.java      # 项目+收资+ROOFTOP_PV 只读预填与差异对比
│   ├── HeatLoadExcelService.java        # 6-Sheet .xlsx 上传解析导入 & 6-Sheet 活公式 .xlsx 导出 & CSV 导出
│   └── HeatLoadPdfService.java          # 标准 A4《供暖设计热负荷计算书》PDF 直接渲染输出
├── engine/
│   ├── HeatLoadCalculator.java          # 零 Spring 依赖纯函数计算与校验内核
│   ├── HeatLoadParamRegistry.java       # 多版本参数库加载器
│   └── HeatLoadEnums.java               # 年代/末端/朝向/天气/来源枚举
└── dto/
    └── HeatLoadDtos.java                # Config / Scenario / Zone / Result / PrefillDiff DTO
```

### 4.2 计算与对账校验策略（对应决策 `D5`）

1. **实时试算永不盲目锁死**：只要单热区数值合法（面积 `> 0`、层数 `≥ 1`、$U > 0$ 等），`HeatLoadCalculator.calculate()` 始终按热区明细算出各热区及合计负荷，供页面实时查看。
2. **总分对账标志 `checks.canSaveAndExport`**：
   - `areaAligned = Math.abs(areaSum - global.totalAreaM2) < 0.01`（必检）；
   - `personsCheckRequired = Boolean.TRUE.equals(global.includeGains)`；
   - `personsAligned = Math.abs(personsSum - global.totalPersons) < 0.01`；
   - `canSaveAndExport = areaAligned && (!personsCheckRequired || personsAligned)`。
3. **`POST /save` 与 `GET /export/*` 守门**：服务端重算后若 `!canSaveAndExport`，拒绝落库或导出正式报告并返回明确提示（前端同时提供「一键以明细合计更新顶部总数」快捷修正）。

### 4.3 三件套导出与 Excel 导入实现方案（对应决策 `D1`、`D7`、`D8`）

1. **一键直接下载 A4 计算书 PDF（`HeatLoadPdfService`）**：
   - **技术选型**：在 `ruoyi-backend/pom.xml` 引入 Apache 2.0 协议的 **`org.apache.pdfbox:pdfbox:2.0.31`**（无任何商业闭源传染风险，纯 Java 零外部进程依赖），并在 `resources/fonts/` 内置轻量开源思源宋体/黑体子集（约 2~3 MB，保证 Linux Docker 最小化镜像离线渲染中文不乱码）。
   - **版式还原**：第 1 页严格按样本《供暖设计热负荷计算书》绘制：居中大标题 `供 暖 设 计 热 负 荷 计 算 书`、副标题 `DESIGN HEAT LOAD CALCULATION SHEET · 方案阶段`、双列下划线工程抬头表、带表头灰底的「一、设计热负荷汇总」六列表（热区 / 围护传热 kW / 冷风负荷 kW / 设计热负荷 kW / 热指标 W/㎡ / 供暖面积 ㎡ + 合计加粗行）、「二、结论」标准句式、「三、签署」双行签字盖章栏。
   - **可选附录页**：导出请求支持 `includeParamAppendix=true`（第 2 页输出全局参数、围护构造 U 值与冷风渗透计算参数表）及 `includeComparison=true`（双工况开启时输出「现状 vs 围护节能改造前后负荷对比表」）。
2. **6-Sheet 活公式 Excel 导出与上传导入（`HeatLoadExcelService`）**：
   - **活公式导出**：复用现有 `poi-ooxml 5.2.3`，动态按 `max(zones.size() + 4, 12)` 行生成 `使用说明 / 参数表 / 热区输入 / 围护计算 / 冷风与得热 / 结果汇总` 6 张 Sheet，写入真实 Excel 公式（`INDEX/MATCH`、`SUMIF`、`SUMPRODUCT`）与 `XSSFDataValidation` 下拉框，并调用 `CreationHelper.createFormulaEvaluator().evaluateAll()` 预求值缓存，确保在任何办公软件打开即显示准确数值且改黄色格自动重算。
   - **Excel 上传导入**：解析上传工作簿的 `热区输入` Sheet：定位第 4 行读取全局参数，扫描「表1 / 表2 / 表3」标题锚点按行读取非空热区名称及其基本参数、构造覆盖/U 值覆盖与渗透得热参数，转换为 `ScenarioConfig` 返回前端回填预览。
3. **结果明细 CSV 导出**：输出 UTF-8 BOM CSV，包含汇总指标头、分热区汇总表及围护四面逐项失热明细表。

### 4.4 上游预填与缺失项手填策略（`HeatLoadPrefillService`，对应决策 `D6`）

| 目标字段 | 自动带入与手填规则 |
| :--- | :--- |
| 城市与 $T_w$ | ① `load_project.city_name / district_name` 匹配内蒙古 14 城别名 → ② 省内 WGS-84 坐标 Haversine 最近台站（`≤ 150 km`）→ ③ 省外或未命中切为 `CUSTOM` 待手填 |
| 总供暖面积 / 总人数 | `survey.heating.heatingAreaM2`（无则取分栋面积合计）；人数按 `SCHOOL / HOSPITAL / GOV_AGENCY` 模板汇总并在分栋间按功能（学生→教学楼、住宿生→宿舍、教职工→办公，其余按面积占比）做初始整数分摊 |
| 供暖末端 / 外窗 / $n_1$ | `survey.heating.terminalTypes` → 散热器/地暖/风盘；`windowDoorType` → 表 B 外窗构造档；`windowDoorSeal` → 良好 `0.30` / 一般 `0.50` / 较差 `0.80` |
| 分栋热区基本参数 | 遍历 `survey.heating.buildings[]`：带入名称、功能、面积、层数、结构层高、朝向、验收室温；按 `wallInsulationYear`、`energyStandardPct`、`buildYear` 推导年代档 |
| **外墙周长 $L$** | 若同项目 `ROOFTOP_PV` 已保存同名楼栋数据，则自动带入 `roofPolygon` 闭合周长或矩形 `2×(roofLengthEw + roofWidthNs)`（`ROOFTOP`）；**没有的直接留空（`null`，标记 `PENDING_MANUAL`），不唤起卫星测绘、也不生成估算假值，由工程师直接手填** |
| **净高 $h_n$ / 窗墙比 $w$** | 净高若匹配到 `survey.heating.highCeilingSpaces[]` 同名超高区域高度则带入，否则留空手填（placeholder 提示参考值）；窗墙比无既有数据时同样留空手填（placeholder 提示 `0.20~0.40`）。已填齐的热区实时计算，未填齐的热区在该行提示“待填几何参数”并阻断最终保存/导出 |

### 4.5 REST API 接口清单（`/api/loadsim/heat-load`）

| 方法 | 路径 | 功能说明 | 权限标识 |
| :--- | :--- | :--- | :--- |
| `GET` | `/params` | 获取内置参数库（内蒙古 14 城表 A + 表 B~E + 版本号） | `heatload:view` 或 `heatpump:view` |
| `GET` | `/detail?projectId=` | 获取项目已保存方案（若未保存过则附带 `prefillDraft` 初始预填草稿及来源摘要） | `heatload:view` + 项目可读 |
| `GET` | `/prefill-diff?projectId=` | 对比当前收资表/屋面排布最新数据与当前方案的逐字段差异 | `heatload:view` + 项目可读 |
| `POST` | `/calculate` | 无状态实时试算（入参完整 `config` 或单工况，返回 `result`，不落库） | `heatload:view` |
| `POST` | `/import/excel` | 上传 6-Sheet `.xlsx` 解析为工况参数 JSON 返回前端预览（`@Log`） | `heatload:edit` |
| `POST` | `/save` | 服务端权威重算、校验总分对齐并持久化至 `HEAT_LOAD_CALC`（`@Log`） | `heatload:edit` + 叶子项目可写 |
| `POST` | `/prefill-ack` | 忽略本次上游收资/位置变更提示，将 `prefillHash` 更新为当前最新快照哈希（`@Log`） | `heatload:edit` + 叶子项目可写 |
| `GET` | `/export/pdf` | 一键直接下载标准 A4《供暖设计热负荷计算书》`.pdf`（支持选工况与附录参数，`@Log`） | `heatload:export` |
| `GET` | `/export/excel` | 一键下载 6-Sheet 活公式 `.xlsx` 计算书（`@Log`） | `heatload:export` |
| `GET` | `/export/csv` | 一键下载结果与逐面明细 `.csv`（`@Log`） | `heatload:export` |

---

## 五、模块解耦边界与拉取式上游变更感知（对应决策 `D9`）

### 5.1 首期零侵入既有业务代码原则

由于下游热泵选型、热泵策略、热泵设备管理及综合汇总相关模块后续仍有改版计划，**首期（P1）严格做到对现有业务代码零侵入**：
- **不修改** `ProjectSurveyService.java`、`SurveySectionHeating.vue`；
- **不修改** `ProjectSharedContextService.java`、`RetrofitWorkspaceView.vue`、`HeatPumpStrategyView.vue`；
- **不修改** `ProjectTreeSummaryService.java`、`ProjectTreeSummaryView.vue`；
- 唯一触碰的公共文件仅为菜单/路由注册（`router/index.js`、`api/loadsim.js`、`DataSeedInitializer.java` 与 SQL 迁移脚本）。

### 5.2 拉取式上游变更感知（Pull-based Change Detection）

为了在不修改 `ProjectSurveyService.saveSurvey()` 与 `LoadProjectService.update()` 的前提下感知上游收资表或项目城市的变化：
1. `HeatLoadCalcService.save()` 保存方案时，调用 `HeatLoadPrefillService.computeUpstreamHash(projectId)` 对当前项目的省市区/坐标及收资表供暖与分栋核心字段计算规范化 SHA-256 摘要，存入 `config_json.prefill.prefillHash`。
2. 当用户再次打开热负荷页面调用 `GET /api/loadsim/heat-load/detail?projectId=` 时，服务端实时重算一次 `currentHash` 并与已存的 `prefillHash` 比对：
   - 若不一致，在响应中返回 `upstreamChanged: true` 与变更说明（“项目收资表或项目所在地在保存后发生过更新”）；
   - 用户可点击「对比并同步差异」（调用 `GET /prefill-diff` 勾选要更新的字段）或点击「忽略本次变更」（调用 `POST /prefill-ack` 刷新基准哈希）。

### 5.3 后续下游联动预留（P2 待相关模块修改完成后再行设计接入）

`result_json` 顶层已沉淀标准化的 `effectiveSummary`（含 `areaM2`、`designLoadKw`、`heatIndexWm2`、`envelopeKw`、`infiltrationKw`、`outdoorTempC`）与分热区 `zones[]` 结果。待后续热泵选型、热泵设备管理及策略模块改版定型后，再统一设计接入下游展示、主机台数换算与树级总表汇总。

---

## 六、前端视图与组件设计

### 6.1 目录与组件拆分

```text
ruoyi-frontend/src/views/loadsim/heatload/
├── HeatLoadCalcView.vue             # 主工作台：项目横幅、失效提示、双工况切换栏、导入导出工具栏
├── HeatLoadGlobalBar.vue            # 顶部全局参数横排卡片（内蒙古14城+自定义温度、一键对齐总数）
├── HeatZoneThreeTables.vue          # 核心三表组件：默认「上下三表平铺」，支持一键切「Tab紧凑视图」
├── HeatLoadResultSection.vue        # KPI 卡片、双工况对比卡、结果汇总表、围护逐面折叠表、3张 ECharts
├── HeatLoadPrefillDiffDialog.vue    # 从收资表同步更新时的逐字段差异勾选弹窗
├── HeatLoadExportPdfDialog.vue      # 导出 PDF 前的工程抬头/签署信息补填与附录页勾选弹窗
└── HeatLoadHelpDrawerOrCollapse.vue # 折叠使用说明、公式出处、参数表 A~E 速查弹窗
ruoyi-frontend/src/utils/heatLoadUtils.js            # 年代三级联动 applyEra、多边形周长换算、颜色角标工具
ruoyi-frontend/src/utils/__tests__/heatLoadUtils.test.mjs
```

### 6.2 关键交互细节

1. **三表平铺与行高亮同步**：在默认「上下三表平铺」模式下，鼠标悬停或聚焦表 1 第 $i$ 行（如“体育馆”）时，表 2 与表 3 的第 $i$ 行同步浅蓝高亮；表 1 增删/排序行时三表原子同步。
2. **待手填项渐进式试算**：预填后若部分楼栋缺失外墙周长、净高或窗墙比，对应输入框以暖黄色边框高亮显示“待手填”，**已填齐参数的楼栋照常实时算出围护与冷风负荷**，顶部汇总栏提示“尚有 X 个热区待补填几何参数（补齐后可保存/导出）”。
3. **颜色语义与 Excel 一致**：可编辑输入格保持暖色/浅金描边提示，自动计算只读列灰底，手动脱离年代联动的构造/U 值格右上角带「已覆盖（点击恢复）」微标。

---

## 七、自动化测试与验收矩阵

| 测试层级 | 测试类 / 脚本 | 覆盖重点 |
| :--- | :--- | :--- |
| 后端算法单测 | `HeatLoadCalculatorTest` | ① **Excel 金标准用例**（巴彦淖尔临河 `-15.3 ℃` 5 栋楼 → `755.6 + 581.9 = 1337.5 kW`、`47.1 W/㎡`、`18.3 ℃`，逐格误差 `< 0.05`）；② 净高 `> 4m` 三种末端高度附加与封顶边界；③ 开启「计入得热」三项得热扣减与不跨热区求和；④ 双工况削峰差值计算；⑤ 面积/人数总分对账在不同 `includeGains` 下的放行与拦截 |
| 导入导出单测 | `HeatLoadExcelAndPdfTest` | ① 读取附件《供暖设计热负荷计算器.xlsx》导入后再重算，结果与原表完全一致；② 导出 6-Sheet `.xlsx` 后用 POI `FormulaEvaluator` 全表求值无 `#REF!/#NAME?` 且结果一致；③ 导出 `.pdf` 非空、页数符合附录开关且文本流可提取出工程名称与总负荷 |
| 集成测试 | `HeatLoadIntegrationTest` | ① 首次打开从收资表 + `ROOFTOP_PV` 只读预填（缺失几何项留空待手填）；② 收资表修改供暖面积后重新查询 `detail` 准确识别 `upstreamChanged=true`，仅改备注不触发；③ 双工况保存与读取幂等还原；④ RBAC 与项目级 `data_scope` 越权拦截 |
| 前端单测 | `heatLoadUtils.test.mjs` | `applyEra` 全局/单行覆盖/单部位覆盖与恢复、总分对账与待手填项状态计算 |

---

## 八、分步实施排期建议（P1 · 独立闭环 4 步落地）

1. **Step 1 — 内核与参数库**：落地 `params-NM-2026.12.json`、`HeatLoadParamRegistry`、`HeatLoadCalculator` 及金标准单元测试。
2. **Step 2 — 导入导出引擎**：落地 `HeatLoadExcelService`（6-Sheet 活公式导出 + `.xlsx` 上传解析导入 + CSV）与 `HeatLoadPdfService`（PDFBox 标准 A4 计算书渲染）。
3. **Step 3 — 业务编排与菜单权限**：落地 `migrate_202612_heat_load_calc.sql`、`DataSeedInitializer`、`HeatLoadPrefillService`（只读预填 + 拉取式变更检测）、`HeatLoadCalcService`、`HeatLoadCalcController`。
4. **Step 4 — 前端工作台与全量测试**：开发 `HeatLoadCalcView`（双工况、三表平铺/Tab 切换、Excel 上传回填、图表、PDF 导出弹窗）并跑通全栈自动化测试。
