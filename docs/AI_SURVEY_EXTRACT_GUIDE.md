# 收资资料 AI 智能抽取预填与逻辑矛盾校验 — 架构设计、实现详解与使用手册

本文档记录 **AI 建设 Phase 2** 首个正式落地的 P0 业务场景——**`SURVEY_EXTRACT`（收资资料抽取预填 + 双层逻辑矛盾校验 + 补数清单，数据库 `implemented = 1`）**，以及随之沉淀的两大跨场景共享积木（后端通用多模态文档预处理管道 `com.ruoyi.ai.media` 与前端通用 Diff 核对表 `AiDiffPreviewTable.vue`）。

> **配套文档导航**：
> - AI 智能中心底座架构与使用手册：[AI_CENTER_DESIGN_AND_GUIDE.md](./AI_CENTER_DESIGN_AND_GUIDE.md)
> - 【规划设计】平台 AI 四阶段演进路线与 Magpie MCP / Agent 接入架构：[AI_MCP_AND_AGENT_DESIGN.md](./AI_MCP_AND_AGENT_DESIGN.md)
> - 整体架构与运行逻辑说明书：[SYSTEM_ARCHITECTURE_AND_LOGIC.md](./SYSTEM_ARCHITECTURE_AND_LOGIC.md)

---

## 一、 业务定位、核心铁律与端到端架构

### 1.1 定位与三大核心铁律

能源费用托管前期调研收资表覆盖 **9 大业务板块**（含学校/医院/机关三套行业模板、分栋建筑、设备台账及多年/逐月账单），手工逐格录入耗时且易发生数量级错位。本模块针对此痛点实现「**多源资料解析 → 白名单抽取 → 单位自动防护换算 → 人工 Diff 核对 → 双层逻辑体检 → 业主补数清单**」完整闭环，并严格遵守三条铁律：

1. **AI 只做“读资料、填表单、查矛盾、列补数”**：所有确定性数值计算（完备率核算、面积/电价/变压器小时数校验、8760 模拟与电费测算）均由后端确定性代码执行，绝不交由大模型推导。
2. **人工确认后才写库（Human-in-the-Loop）**：所有预填项先进入 Diff 核对表供工程师逐项勾选/微调，原值非空字段默认**不勾选**，杜绝静默覆盖人工既有数据。
3. **严格隔离公开免登录外链页**：本功能**仅在内部登录页 `/project/survey` 开放**（校验 JWT + RBAC + 项目数据权限）；业主免登录填报页 `/survey-share/:token` **严禁挂载任何 AI 入口**，防止额度滥用与信息暴露。

### 1.2 端到端数据流图

```mermaid
flowchart LR
    SRC["三种资料来源\n1. 上传新文件 (可选归档)\n2. 复用已有附件 (校验同项目)\n3. 粘贴聊天记录/踏勘纪要"]
    PRE["AiDocumentPreprocessor\nPDF 抽文 / 稀疏页 144 DPI 转图\nDOCX / XLSX / TXT / 图片压缩\nAiPromptGuard 防注入包裹"]
    CAT["SurveyAiExtractService\n+ SurveyAiFieldCatalog\n按模板与聚焦板块生成字段白名单"]
    GW["AiGatewayService.invokeJson\nJSON 清洗 + Schema 校验\n推理耗尽/截断自动关思考扩容重试"]
    POST["结果后处理\n未知键过滤 / 单位自动防护换算\n四态 Diff 生成 / 完备率预览"]
    RULE["SurveyConflictValidator\n12 条零 Token 确定性工程规则\n合并 AI 疑点并按严重度排序"]
    UI["SurveyAiExtractDrawer\n+ AiDiffPreviewTable\n人工勾选 / 行内微调 / 切换合并策略"]
    SAVE["POST /api/loadsim/survey/ai/apply\n安全合入落库 + 重跑规则体检\n回传 feedback(score=2) 采纳统计"]

    SRC --> PRE
    PRE --> CAT
    CAT --> GW
    GW --> POST
    POST --> RULE
    POST --> UI
    RULE --> UI
    UI --> SAVE
```

### 1.3 工程文件清单

| 分组 | 数量 | 文件清单（相对路径链接） |
| :--- | :---: | :--- |
| **共享多模态管道**（零业务依赖） | 3 | [AiDocumentInput.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/media/AiDocumentInput.java)、[AiPreprocessedMedia.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/media/AiPreprocessedMedia.java)、[AiDocumentPreprocessor.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/media/AiDocumentPreprocessor.java) |
| **收资 AI 后端服务与接口** | 5 | [ProjectSurveyAiController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/ProjectSurveyAiController.java)、[SurveyAiDtos.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/dto/SurveyAiDtos.java)、[SurveyAiExtractService.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/service/SurveyAiExtractService.java)、[SurveyAiFieldCatalog.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/service/SurveyAiFieldCatalog.java)、[SurveyConflictValidator.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/service/SurveyConflictValidator.java) |
| **后端测试** | 2 | [SurveyAiUnitTests.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/survey/SurveyAiUnitTests.java)、[SurveyAiExtractIntegrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/survey/SurveyAiExtractIntegrationTest.java) |
| **前端共享积木与收资 UI** | 4 | [AiDiffPreviewTable.vue](../ruoyi-frontend/src/components/ai/AiDiffPreviewTable.vue)、[SurveyAiExtractDrawer.vue](../ruoyi-frontend/src/views/loadsim/survey/SurveyAiExtractDrawer.vue)、[surveyAiUtils.js](../ruoyi-frontend/src/utils/surveyAiUtils.js)、[surveyAiUtils.test.mjs](../ruoyi-frontend/src/utils/__tests__/surveyAiUtils.test.mjs) |
| **宿主接入点** | 3 | [ProjectSurveyView.vue](../ruoyi-frontend/src/views/loadsim/ProjectSurveyView.vue)、[SurveyAttachmentsAndStats.vue](../ruoyi-frontend/src/views/loadsim/survey/SurveyAttachmentsAndStats.vue)、[loadsim.js](../ruoyi-frontend/src/api/loadsim.js) |

---

## 二、 通用多模态文档与图片预处理管道（`com.ruoyi.ai.media`）

[AiDocumentPreprocessor.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/media/AiDocumentPreprocessor.java) 放置在 `com.ruoyi.ai.media` 包下，**零新增第三方依赖**（直接复用 JDK 21 + Apache PDFBox 3.0.8 + Apache POI 5.5.1），且对 `com.ruoyi.loadsim` **零反向依赖**，后续电费账单识别（`BILL_RECOGNIZE`）、校历识别与热负荷围护参数抽取均可直接复用。

### 2.1 硬性预算与全局约束

| 常量 | 默认值 | 设计意图 |
| :--- | :--- | :--- |
| `MAX_FILES` | `10` 个 | 限制单次并发解析文件数量 |
| `MAX_FILE_BYTES` | `20 MB` | 与收资附件库单文件上限保持一致 |
| `MAX_TEXT_CHARS` | `36,000` 字符 | **优先分配给粘贴文本**，防止大份附件挤掉用户直接粘贴的关键踏勘纪要 |
| `MAX_IMAGES` | `8` 张 | 控制多模态视觉请求体体积与 Token 消耗 |
| `MAX_PDF_PAGES` | `15` 页 | 防止超厚 PDF 拖垮内存与超时窗口（超限友好告警并截断） |
| `MAX_IMAGE_DIM` | `1600 px` | 等比缩放最大边长，白底转 RGB 后以 JPEG `0.85` 质量压缩 |
| `PDF_SPARSE_TEXT_THRESHOLD` | `30` 非空字 | 低于阈值即判定为扫描图像页，自动转图交视觉模型识别 |

### 2.2 各格式解析策略

| 文件格式 | 解析方式与容错处理 |
| :--- | :--- |
| **图片**（`jpg`/`jpeg`/`png`/`gif`/`bmp`/`webp`） | `ImageIO` 解码后先填充白底再绘入 RGB（防止透明 PNG 转 JPEG 变黑），缩放 `<= 1600px` 输出 `image/jpeg` Base64；若极简环境无法解码 `webp`，在文件 `<= 2 MB` 时原样透传 `image/webp` Base64，超限跳过并告警 |
| **PDF**（`.pdf`） | 使用 PDFBox 3.x `Loader.loadPDF` 逐页执行 `PDFTextStripper`（按位置排序）；单页非空白字符 `< 30` 时使用 `PDFRenderer` 按 **`144 DPI`** 渲染 RGB 图像（受 `MAX_IMAGES` 控制） |
| **Word**（`.docx`） | 按正文顺序遍历 `IBodyElement`，保留段落与 `XWPFTable`（转换为 Markdown 表格）；旧版二进制 **`.doc`** 友好跳过并提示另存为 `.docx` 或 `.pdf` |
| **Excel**（`.xlsx`/`.xls`） | `WorkbookFactory.create` + `DataFormatter(Locale.CHINA)`，最多读取 **`10` 个 Sheet**、每 Sheet 最多 **`250` 非空行**、最多 **`30` 列**，输出 Markdown 表格 |
| **纯文本**（`.txt`/`.csv`/`.md`/`.json`） | 自动剔除 UTF-8 BOM，优先按严格 UTF-8 解码，出现非法/不可映射字节时自动回退 **`GB18030`** |
| **其他格式**（如 `.dwg`/`.dxf`/`.zip`） | 自动跳过并在 `preprocessWarnings` 与 `sourceSummaries` 中明示原因 |
| **提示词注入防护** | 全部粘贴文本与文档抽取文本均统一经 `AiPromptGuard.wrapUntrustedData(sourceLabel, text)` 包裹后传入模型 |

---

## 三、 收资字段白名单、单位防护换算与安全合入（`SurveyAiFieldCatalog`）

[SurveyAiFieldCatalog.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/service/SurveyAiFieldCatalog.java) 是 AI 抽取 Prompt 字段字典、白名单校验、单位防护换算、Diff 生成与安全合入的**单一真源**。

### 3.1 白名单覆盖范围

- 覆盖全部 **9 大结构化板块**：`general`（总体情况）、`electricity`（电力供应）、`gas`（燃气情况）、`water`（用水情况）、`heating`（供暖与建筑）、`hotWater`（生活热水）、`lighting`（照明系统）、`hvac`（空调系统）、`operation`（运维管理）。
- 自动按当前模板（`SCHOOL` / `HOSPITAL` / `GOV_AGENCY`）与可选 `focusSections` 过滤 Prompt 字段字典（例如学校寒暑假/住校生、医院床位/净化空调/ICU 温控、机关单位人数）。
- 支持动态年份账单键（`YYYY` 限定 `2015~2035`）：`electricity`/`gas`/`water`/`heating` 对应的 `annualFees`、`annualKwhs`、`annualVolumes`、`annualTons`、`monthlyFees`、`monthlyKwhs`、`monthlyTons`。
- 任何不在白名单或值非法的幻觉字段会被自动过滤，并汇总至返回体的 `ignoredFields` 供排查。

### 3.2 单位自动防护换算规则

系统拦截大模型最常出现的数量级错位，并在提案中附带蓝色 `unitConversionNote` 供工程师复核：

| 目标规范单位 | 识别到的原文单位 | 自动换算系数 | 特别说明 |
| :--- | :--- | :---: | :--- |
| `万元` / `万元/年` | 不含「万」的 `元` / `rmb` / `cny` | `÷ 10000` | 防止把元级账单直接写入万元栏 |
| `万kWh` | `MWh` / `兆瓦时` | `÷ 10` | 兆瓦时自动折算为万kWh |
| `万kWh` | 不含「万」的 `kWh` / `度` / `千瓦时` | `÷ 10000` | 防止把度数直接写入万kWh |
| `万m³` | 不含「万」的 `m³` / `m3` / `立方` / `方` | `÷ 10000` | 燃气年/月用气量量级保护 |
| `万t` | 不含「万」的 `t` / `吨` / `m³` / `m3` / `立方` | `÷ 10000` | 用水总量量级保护 |
| **`t/年`（仅 `hotWater.annualTons`）** | 含「万」且含 `t` / `吨` | **`× 10000`** | **特殊陷阱防护**：生活热水年供应量规范单位是 **`t/年`**，而非 `万t` |
| `kW`（含设备表 `powerKw` 列） | `W` / `瓦`（排除 `kW`/`MW`） | `÷ 1000` | 灯具/设备铭牌功率自动折算为 `kW` |
| `㎡` | 含「万」且含 `㎡` / `m2` / `平` | `× 10000` | 建筑面积万平折算为平米 |

### 3.3 四态 Diff 动作与安全合入策略

| `action` | 判定条件 | `defaultChecked` | 合并 / 写入行为 |
| :--- | :--- | :---: | :--- |
| **`FILL`** | 原值为空（或 `heating.buildings` 全为空白占位行） | 置信度 `>= 0.6` 时为 `true` | 直接填入空缺字段；若为逐月数组且仅补空月，同样归为 `FILL` |
| **`OVERWRITE`** | 原值非空且与 AI 提取值不一致 | **`false`** | **绝不静默覆盖既有填报**，必须人工显式勾选确认 |
| **`MERGE_LIST`** | 字符串列表/台账表已有内容且包含新项 | 置信度 `>= 0.6` 时为 `true` | 默认 **`MERGE`**（列表去重追加；台账表按业务键如楼栋 `name`、变压器 `name`、设备 `model`、水泵 `usageType` 等合并非空字段），前端可切换为 `REPLACE` |
| **`SAME`** | 原值与提取值语义/数值一致（相对误差 `<= 1e-4`） | `false`（复选框禁用） | 默认隐藏，可通过勾选「显示一致项」查看 |

**合入时的三项智能联动**：
1. **`heating.buildings` 占位行智能替换**：若原楼栋清单全是未填面积/层数/建年/管长的默认空白占位行，采纳时自动由 `MERGE` 切换为 `REPLACE`。
2. **账单年份自动扩容与年度合计补齐**：写入动态年份或逐月数组时自动将对应年份并入 `billYears`；逐月数组合入后若对应年度总计为空，自动按已填月份求和回填。
3. **生活热水开关自动联动**：采纳任意非空生活热水数据时自动置 `hotWater.enabled = true`。

---

## 四、 双层逻辑矛盾体检与补数清单（`SurveyConflictValidator`）

### 4.1 Layer 1：12 条确定性工程规则（零 Token、AI 关闭时独立可用）

[SurveyConflictValidator.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/service/SurveyConflictValidator.java) 实时基于收资表数据运行以下 12 类工程合理性校验：

| # | 严重度 | 校验规则 | 触发阈值 / 逻辑 |
| :-: | :---: | :--- | :--- |
| 1 | `HIGH` | 供暖面积大于总建筑面积 | `heatingAreaM2 > buildingAreaM2 × 1.05` |
| 2 | `MEDIUM`/`HIGH` | 屋顶面积大于总建筑面积 | `> 1.05` 判中危，`> 1.5` 判高危 |
| 3 | `MEDIUM` | 分栋面积合计与总建筑面积偏差过大 | 相对偏差 `> 20%` |
| 4 | `HIGH` | 学校住校生人数大于在校学生总数 | `boardingStudentCount > studentCount` |
| 5 | `HIGH` | 年度电费均价超出合理区间 | 万元/万kWh 反算均价 `< 0.25` 或 `> 1.80` 元/kWh（捕捉元/万元、kWh/万kWh 错填） |
| 6 | `HIGH`/`MEDIUM` | 变压器等效满负荷利用小时异常 | `> 8760 h/年`（高危，物理不可能）或 `< 150 h/年`（中危） |
| 7 | `HIGH` | 分时电价高低倒挂 | `tip < peak`、`peak < flat` 或 `flat < valley` |
| 8 | `MEDIUM` | 单方年总能耗费用偏离常规区间 | `< 5` 或 `> 500` 元/㎡·年 |
| 9 | `MEDIUM` | 供暖单价及「面积 × 单价」交叉偏差 | 单价 `< 5` 或 `> 120` 元/㎡/季；或实缴供暖费与理论估算偏差 `> 40%` |
| 10 | `MEDIUM` | 逐月账单汇总与年度总计不一致 | 已填 `>= 10` 个月且求和与年度值偏差 `> 15%`（覆盖电费/电量/水费/水量） |
| 11 | `LOW` | 开关标记与明细数据矛盾 | `hasGas = false` 但有气费/气量；`hotWater.enabled = false` 但有热水吨数或设备 |
| 12 | `MEDIUM` | 学校寒暑假区间完整性与时长合理性 | 缺起或止日期、完整日期起止倒挂、寒假 `> 90` 天或暑假 `> 120` 天 |

### 4.2 Layer 2：AI 语义复核与业主补数清单

- **矛盾合并与定位**：将 `RULE`（规则引擎）与 `AI`（跨文档语义矛盾）去重合并，按 `HIGH → MEDIUM → LOW` 排序，每条卡片提供 **「定位去改 →」** 按钮直达对应表单板块。
- **补数清单与一键复制**：合并系统完备率缺项（`SYSTEM`）与 AI 建议补项（`AI`），通过 [surveyAiUtils.js](../ruoyi-frontend/src/utils/surveyAiUtils.js) 的 `formatOwnerMissingChecklistText` 按板块分组生成可直接发给业主的微信/钉钉文本（可选择是否附带矛盾核实疑问）。

---

## 五、 接口契约、权限防护与前端交互

### 5.1 REST API 清单（`ProjectSurveyAiController`）

基础路径：`/api/loadsim/survey/ai`

| HTTP 方法与路径 | 权限标识 | `@Log` 配置 | 核心行为与安全校验 |
| :--- | :--- | :--- | :--- |
| `POST /extract` | `loadsim:survey:edit` | `isSaveRequestData=false`, `isSaveResponseData=false` | `multipart/form-data`（支持 `projectId`、`files`、`attachmentIds`、`rawText`、`focusSections`、`saveUploadedFiles`）；先读字节数组再借 `ByteArrayMultipartFile` 归档（防止输入流二次读取），对 `attachmentIds` 强制调用 `loadAttachmentResourceForProject(fid, projectId)` 杜绝跨项目 IDOR |
| `POST /apply` | `loadsim:survey:edit` | `isSaveResponseData=false` | 校验叶子项目可执行权限，合入用户勾选/微调的提案并调用 `surveyService.saveSurvey` 持久化；保存后立即重跑 Layer 1 规则体检并返回最新矛盾与缺项 |
| `POST /validate` | `loadsim:survey:view` or `edit` | — | `includeAiReview=false` 时零 Token 即时返回规则体检结果；为 `true` 时额外校验叶子项目可执行权限后调用 AI 进行语义矛盾复核 |

### 5.2 前端入口与共享组件

- **挂载点（仅内部页 `/project/survey`）**：
  - [ProjectSurveyView.vue](../ruoyi-frontend/src/views/loadsim/ProjectSurveyView.vue)：顶部栏挂载 `AiAssistButton`（`SURVEY_EXTRACT`，「AI 资料抽取预填」）与独立 0-Token **「逻辑体检」** 按钮；缺失项抽屉新增「一键复制发给业主」与「用 AI 从资料补齐」。
  - [SurveyAttachmentsAndStats.vue](../ruoyi-frontend/src/views/loadsim/survey/SurveyAttachmentsAndStats.vue)：在 `canEdit && !shareToken && attachments.length > 0` 双重守卫下展示「AI 抽取已有附件」（公开外链绝不展示）。
- **核心抽屉 [SurveyAiExtractDrawer.vue](../ruoyi-frontend/src/views/loadsim/survey/SurveyAiExtractDrawer.vue)**：
  - 3 个 Tab：`1. 导入资料抽取`、`2. 预填核对 Diff`、`3. 矛盾校验 & 补数清单`；
  - 细化三态未就绪提示（区分「全局 AI 总开关未开 / 当前场景未启用 / 绑定模型不可用」）；
  - 监听 `projectId` 变化自动执行 **`resetDrawerState()`**，切换项目时彻底清空上传列表、Diff 项、勾选状态、矛盾与补数清单并回到 Tab 1，防止跨项目串数；
  - Tab 3 顶部保留 **「一键复制发给业主」** 按钮（已移除冗余的只读话术预览框）；
  - 点击「确认采纳并保存收资表」成功后，自动调用 `aiStore.submitFeedback({ logId, requestId, score: 2 })` 计入日志看板「已采纳写入」。
- **通用核对组件 [AiDiffPreviewTable.vue](../ruoyi-frontend/src/components/ai/AiDiffPreviewTable.vue)**：支持板块/动作/高置信度(`>=80%`)/关键字筛选、快捷全选新增/高置信/清空、展开查看 `fieldKey`/规范单位/换算说明/原文依据/12 月明细或台账 JSON、标量行内微调与列表 `追加合并 / 替换原有` 切换。

---

## 六、 实战调优、运维配置与测试矩阵

### 6.1 重度思考模型 HTTP 502 推理耗尽自修复

在接入带重度深度思考的聚合网关模型时，曾实测遇到 **HTTP 502 `whole output spent on reasoning`（8192 Token 全耗在思考链中导致正文为空）** 与 **`finishReason=length` 截断后重试放大**问题。系统已在代码与默认配置层完成四重加固：

1. **`AiThinkingParamMapper`**：`OPENAI_REASONING_EFFORT` 分支在 `thinkingEnabled = false` 且 `reasoningEffort` 为 `"none"` 或 `"low"` 时显式透传 `reasoning_effort`（默认 `"medium"` 仍不发送）。
2. **`AiGatewayService.invokeJson`**：
   - 捕获上游异常含 `"spent on reasoning"` / `"cut at its length"` / `"empty reply"` 时，自动切换为 **`thinkingEnabled = false`、`reasoningEffort = "none"`、`temperature = 0.0`、扩容 `maxOutputTokens`（`16384~32768`）** 精简重跑（不拼接残缺前文）；
   - 首轮返回被截断（`finishReason = "length"`）或正文为空时同样走扩容+关思考重跑；非截断语法错误时将回传的上一轮正文截断在 `4000` 字以内。
3. **默认种子参数升级（`AiDataInitializer`）**：`SURVEY_EXTRACT` 默认覆盖参数升级为 `{"temperature":0.1,"jsonMode":true,"streamEnabled":false,"maxOutputTokens":16384,"thinkingEnabled":false}`。
4. **精简 Prompt 约束（`SurveyAiExtractService`）**：限制每项 `evidence <= 25` 字、跳过空值字段、`conflicts <= 8` 条、`missingItems <= 10` 条。

> **存量库升级与自愈保护**：[AiDataInitializer.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/config/AiDataInitializer.java) 对存量 `SURVEY_EXTRACT` 的升级改用 `LambdaUpdateWrapper` 精确更新指定列（严禁使用 `new AiScene()` + `updateById`，避免实体类非空默认值清空存量字段），并内置空 `scene_code` 损坏记录自动修复逻辑（保留已配 `model_id` / `fallback_model_id`）。

### 6.2 联系人手机号不脱敏配置方式

收资抽取业务通常需要保留客户联系人手机号（`general.contactPhone`）。由于默认全局出站文本脱敏（`ai_gateway_config.desensitize_enabled = 1`）会将手机号掩码为 `138****1234`，管理员可按需二选一配置：

- **推荐（仅放开收资场景，不影响全站其他场景）**：进入 **「AI 智能中心 → 场景与提示词」** → 编辑 **`SURVEY_EXTRACT`** → 将「脱敏策略」由「继承全局」改为 **「强制关闭」** 并保存。
- **全局放开（仅限可信内网/私有网关环境）**：在 **「AI 智能中心 → 网关与模型」** 取消勾选「开启文本隐私脱敏」并保存。

### 6.3 自动化测试覆盖

| 测试文件 | 测试范围与重点用例 |
| :--- | :--- |
| [SurveyAiUnitTests.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/survey/SurveyAiUnitTests.java)（3 项） | 多模态预处理（PNG/PDF/DOCX/XLSX/CSV/不支持格式跳过）、`SurveyAiFieldCatalog` 单位换算与 Diff/合入、`SurveyConflictValidator` 核心工程矛盾规则 |
| [SurveyAiExtractIntegrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/survey/SurveyAiExtractIntegrationTest.java)（3 项） | 端到端抽取/归档/单位换算/防静默覆盖/双层矛盾/0-Token 体检/未启用 `AI_DISABLED`/跨项目 IDOR 与 `viewer` 403 拦截、存量 `SURVEY_EXTRACT` 升级保字段不丢失、模拟 HTTP 502 `"whole output spent on reasoning"` 自动扩容关思考重试成功 |
| [surveyAiUtils.test.mjs](../ruoyi-frontend/src/utils/__tests__/surveyAiUtils.test.mjs)（4 项） | 支持文件扩展名判断、Diff 列表多维筛选、勾选分类统计、业主补数清单分组与空清单格式化 |
