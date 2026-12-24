# 【规划设计】平台 AI 四阶段演进路线与 Magpie MCP / Agent 工具调用接入架构

> [!NOTE]
> **文档状态声明**：本文档汇总平台 AI 建设规划与 **Magpie MCP Hub（联网搜索 / 外部工具）** 接入方案。其中 **Phase 1 AI 智能中心底座** 与 **Phase 2 首个业务场景 `SURVEY_EXTRACT`** 已编码落地；**其余 P0/P1 业务场景、`ai_batch_task` 异步批任务、RAG 知识库、外部 MCP Client 与多轮 Agent Tool-Call 循环均为【规划设计】，尚未编码落地**。

> **配套文档导航**：
> - AI 智能中心底座架构与使用手册：[AI_CENTER_DESIGN_AND_GUIDE.md](./AI_CENTER_DESIGN_AND_GUIDE.md)
> - 收资资料 AI 智能抽取预填与逻辑矛盾校验手册：[AI_SURVEY_EXTRACT_GUIDE.md](./AI_SURVEY_EXTRACT_GUIDE.md)
> - 整体架构与运行逻辑说明书：[SYSTEM_ARCHITECTURE_AND_LOGIC.md](./SYSTEM_ARCHITECTURE_AND_LOGIC.md)

---

## 一、 平台 AI 四阶段演进全景与不接入红线

### 1.1 四阶段演进路线

```mermaid
flowchart LR
    P1["Phase 1（已完成）\nAI 智能中心底座\n网关/模型/探针/场景/调测台/日志\nSPI 契约与前端复用积木"]
    P2["Phase 2（进行中）\nP0 业务场景嵌入\n已完成：SURVEY_EXTRACT + 多模态管道\n待接入：BILL_RECOGNIZE / QUALITY_EXPLAIN / RESULT_REPORT"]
    P3["Phase 3（规划中）\nP1 批量与知识库\nai_batch_task 批任务 (路灯4000+照片)\nGB 50736 与 docs 轻量 RAG"]
    P4["Phase 4（规划中）\nMCP 与全局业务智能助手\nai_mcp_server + Tool-Call Agent 循环\nai_chat_session / 业务 AiTool / 侧边助手"]

    P1 --> P2 --> P3 --> P4
```

| 阶段 | 核心交付与现状 | 复用前期能力 |
| :--- | :--- | :--- |
| **Phase 1（已完成）** | 独立模块 `com.ruoyi.ai` + 4 张 `ai_*` 表 + 4 个管理页 + `AiTool`/`AiContextProvider` SPI + 版本化 `AiStreamEvent v1` + `AiAssistButton` / `AiChatStreamPanel` | — |
| **Phase 2（进行中）** | **已落地**：`com.ruoyi.ai.media` 文档/图片预处理管道、`AiDiffPreviewTable.vue`、`SURVEY_EXTRACT`（收资抽取+双层体检+补数清单）。<br/>**待接入**：① `QUALITY_EXPLAIN`（R0~R7 数据质量异常解读）② `RESULT_REPORT`（8760/光储/热负荷/汇总报告草稿）③ `BILL_RECOGNIZE`（电费单图片/PDF 识别填校准表）④ 校历寒暑假文本与热负荷围护参数抽取 | 直接复用 `AiGatewayService.invokeJson/streamToEmitter`、`AiDocumentPreprocessor`、`AiDiffPreviewTable` 与 `feedback(score=2)` |
| **Phase 3（规划中）** | 新增 `ai_batch_task` 异步批任务引擎（走 `batch_max_concurrency` 批任务通道）支撑市政路灯 4,000+ 现场照片识图；新增轻量向量检索模块（消费 `default_embedding_model`）支撑 `docs/*.md` 与 GB 50736 规范问答 | 复用 `ai_call_log.batch_id`、`default_embedding_model` 与 `BATCH` 公平信号量 |
| **Phase 4（规划中）** | 新增外部 MCP Client（接通 Magpie MCP Hub 等）+ 多轮 Agent Tool-Call 循环 + `ai_chat_session` / `ai_chat_message` 会话表 + 业务模块实现 `AiTool` / `AiContextProvider` + 全局右侧 `<AiAssistantDrawer>` | 复用 `AiToolRegistry`、`AiExecutionContext`、`AiStreamEvent`、`<AiChatStreamPanel>` 与 `trace_id`/`session_id` |

### 1.2 明确不建议接入 AI 的 4 条红线

1. **所有确定性数值计算**：8760 小时时序模拟、pvlib 光伏物理仿真、储能充放电调度、GB 50736 供暖设计热负荷计算、分时电费结算——禁止大模型介入，避免幻觉与口径漂移。
2. **公开免登录外链页**：`/survey-share/:token` 与 `/streetlight-share/:token` 面向公网匿名访问，不挂载任何 AI 按钮或调用入口，防止额度刷爆与滥用。
3. **卫星图直接描屋顶多边形 / 自动生成 3D SCADA 组态**：当前通用视觉模型几何像素定位精度不足，人工复核修正成本高于直接绘制。
4. **普通地址转经纬度**：现有天地图/地理编码与坐标转换已精准且零 Token 成本。

---

## 二、 根因剖析：为何当前模型无法联网搜索或调用 Magpie MCP

### 2.1 协议与职责边界

大模型本身是无状态的文本/多模态推理引擎，不会主动上网或调用外部工具。在 **Magpie** 部署形态中：

- **大模型推理代理接口**（`/v1/chat/completions`）与 **MCP 路由 / MCP Hub**（例如 `http://127.0.0.1:3425/mcp/magpie/hub`，其下可挂载 `magpie-web-search` 等 MCP Server）是**两个相互独立的端点**；
- 当前系统后端只请求 `/v1/chat/completions`，Magpie **不会**自动替大模型去调用 MCP Hub；
- 要让模型使用 `magpie-web-search` 等 MCP 工具，必须由**本系统 Java 后端充当 MCP Client（Host）**连接 `/mcp/magpie/hub`，拉取工具 Schema 传给模型，并在模型返回 `tool_calls` 后由后端发起 `tools/call` 再把结果回喂模型。

### 2.2 代码库现状盘点（已预留 6 项槽位 vs 尚缺 2 块拼图）

| 类别 | 组件 / 位置 | 当前状态 |
| :--- | :--- | :---: |
| 已预留槽位 1 | [AiGatewayClient.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/client/AiGatewayClient.java)：解析非流式/流式 `tool_calls` | **已就绪** |
| 已预留槽位 2 | [AiThinkingParamMapper.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/client/AiThinkingParamMapper.java)：`tools`、`tool_choice` 与 `extra_body_json` 透传 | **已就绪** |
| 已预留槽位 3 | [AiTool.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/spi/AiTool.java) / [AiToolRegistry.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/spi/AiToolRegistry.java)：工具注册表与 OpenAI Schema 转换 | **已就绪** |
| 已预留槽位 4 | [AiStreamEvent.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiStreamEvent.java)：`tool_start` / `tool_end` / `citation` / `proposal` 事件常量 | **已就绪** |
| 已预留槽位 5 | [AiChatStreamPanel.vue](../ruoyi-frontend/src/components/ai/AiChatStreamPanel.vue)：工具事件展示区与 `#message-extra` 插槽 | **已就绪** |
| 已预留槽位 6 | `ai_call_log`：`trace_id`、`session_id`、`parent_call_id`、`call_type='TOOL_STEP'`、`tool_calls_count` | **已就绪** |
| **尚缺拼图 1** | **MCP Client Bridge**：连接 Streamable HTTP / SSE MCP Server（`initialize` / `tools/list` / `tools/call`） | **待实现** |
| **尚缺拼图 2** | **多轮 Agent Tool-Call 循环**：`AiGatewayService` 目前为单轮透传，尚未驱动「执行工具 → 回填 `role=tool` → 再调模型」 | **待实现** |

---

## 三、 三条落地路径对比与推荐方案

### 3.1 方案一：零代码尝试网关/模型原生联网参数（轻量应急）

若上游网关或所选云端模型自身支持服务端代联网，可直接在「AI 智能中心 → 网关与模型 → 编辑模型」的 `extra_body_json`（或场景 `override_params_json.extraBody`）填入厂商扩展参数（`AiThinkingParamMapper` 会自动深度合并进请求体）：

| 上游 / 协议 | 示例参数 |
| :--- | :--- |
| 阿里云百炼 OpenAI 兼容接口 | `{"enable_search": true}` |
| OpenRouter | `{"plugins": [{"id": "web"}]}` 或直接选用带 `:online` 后缀的模型 ID |
| 智谱 GLM | `{"tools": [{"type": "web_search", "web_search": {"enable": true}}]}` |
| Perplexity 等原生联网模型 | 直接同步并选用 `sonar` / `sonar-pro` |

> 若上游仅做纯协议转发或对接私有本地模型，而工具部署在独立 MCP Server（如 Magpie `/mcp/magpie/hub`），必须采用方案二或方案三。

### 3.2 方案二（标准推荐）：系统内补齐 `MCP Client + ReAct Tool-Call` 循环

```mermaid
flowchart LR
    U["用户对话 / 场景请求\n(勾选启用工具或联网)"] --> SVC["AiGatewayService\n装载启用的 MCP + 本地 AiTool"]
    SVC --> LLM["调用上游网关\n/v1/chat/completions (附 tools)"]
    LLM -->|"返回 tool_calls\n(未超 maxSteps=5)"| EXEC["SSE 推送 tool_start\n路由至 McpClientManager / 本地 AiTool"]
    EXEC --> MCP["Magpie MCP Hub\nPOST /mcp/magpie/hub (JSON-RPC 2.0)"]
    MCP --> SAFE["结果经 AiPromptGuard 包裹\n记 TOOL_STEP 日志 + 推 tool_end"]
    SAFE -->|"追加 role=tool 消息"| LLM
    LLM -->|"无 tool_calls"| OUT["流式输出最终回复\n(可选附 citation 来源)"]
```

规划模块分解如下：

1. **MCP 工具源配置表（规划新增 `ai_mcp_server`）**：
   - 字段建议：`id`、`server_code`、`server_name`、`endpoint_url`（如 `http://<gateway-host>:3425/mcp/magpie/hub`）、`transport_type`（`STREAMABLE_HTTP` / `SSE`）、`reuse_gateway_key`（勾选复用主网关 API Key）、`auth_headers_enc`（复用 `AiSecretCrypto` 加密）、`enabled_tools_json`（工具白名单）、`timeout_seconds`（默认 `15`）、`enabled`、`last_sync_time`、`last_tools_snapshot_json`。
   - 所有出站 `endpoint_url` 复用 [AiUrlValidator.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/security/AiUrlValidator.java) 执行 SSRF 校验。
2. **轻量 Streamable HTTP MCP Client（`McpClientManager`）**：
   - 零重依赖方案：复用现有 Reactor Netty `WebClient` 实现标准 MCP JSON-RPC 2.0 协议——`initialize`（维护 `Mcp-Session-Id` 请求头）→ `tools/list`（发现工具名称、描述与 `inputSchema`）→ `tools/call`（执行调用），同时兼容 `application/json` 与 `text/event-stream` 响应格式；或评估引入兼容 Java 21 / Spring Boot 3.5 的官方 MCP Java SDK。
   - **统一桥接 SPI**：将同步发现的远程 MCP Tool 封装为实现 [AiTool.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/spi/AiTool.java) 的适配器并统一挂入 `AiToolRegistry`，与未来本地业务工具无差别调度。
3. **`AiGatewayService` 多轮 Tool-Call 循环（同步 + SSE 流式）**：
   - 请求或场景启用工具时下发筛选后的 OpenAI `tools` Schema；
   - 收到 `tool_calls` 后校验步数上限（建议 `maxSteps = 5`）与单步超时（`10~15s`），依次执行工具、经 `AiPromptGuard.wrapUntrustedData(...)` 隔离外部返回文本、写 `ai_call_log`（`callType = "TOOL_STEP"`，串联同一 `traceId` / `parentCallId`），并向前端推送 `tool_start` / `tool_end` / `citation` 事件。
4. **前端联动改造范围**：
   - 「网关与模型」（`/ai/gateway`）：新增 **MCP 工具源管理** Tab（新增/编辑/连通测试/一键同步工具清单与单个工具启停）；
   - 「在线调测台」（`/ai/playground`）与「场景编辑抽屉」：增加 **「启用工具 / 联网搜索」** 开关及工具白名单勾选；
   - [AiChatStreamPanel.vue](../ruoyi-frontend/src/components/ai/AiChatStreamPanel.vue)：接通已预留的 `tool_start` / `tool_end` 气泡步骤展示与来源引用渲染。

### 3.3 方案三：面向不支持 `TOOL_CALL` 模型的兜底方案

对于未通过「模型探针 → `TOOL_CALL`」检测的模型（如部分本地蒸馏/小参数模型），可提供两种兼容兜底：

1. **搜索前置（Search-then-Answer）**：当用户勾选“联网搜索”时，后端先主动调用一次搜索 MCP（拿到 Top-K 网页摘要），经 `AiPromptGuard.wrapUntrustedData` 拼入上下文后再交由主模型总结——**不依赖模型具备 Function Calling 能力**。
2. **双模型路由**：复用网关已预留的 `defaultFastModel`（选用支持 `TOOL_CALL` 的快/小模型）负责改写搜索词并触发 MCP；拿到检索结果后再交由主模型或深度思考模型生成最终答案。

---

## 四、 Magpie MCP Hub 对接注意事项与安全规范

### 4.1 Magpie 侧 3 项关键配置检查

1. **关闭「代码模式」**：Magpie MCP 路由默认开启的「代码模式」倾向于将工具封装为编写代码批量调用的形式（更适合编程类 Agent），普通对话模型易出错；**建议关闭**以直接暴露 `magpie-web-search` 等原始工具，显著提高常规 `TOOL_CALL` 模型成功率。
2. **留意「按需加载工具」阈值**：Magpie 在挂载超过 `10` 个工具时会触发按需加载机制；当前仅挂 2 个搜索工具时不受影响，未来若扩充超过 10 个工具，建议关闭该选项或在后端按场景做工具白名单裁剪。
3. **跨机 / Docker 容器地址与鉴权**：若 Java 后端与 Magpie 不在同一宿主机（或在 Docker 容器内），须将 `http://127.0.0.1:3425/mcp/magpie/hub` 中的 `127.0.0.1` 替换为实际可达 IP/域名，并在请求头携带网关密钥（`Authorization: Bearer <网关 API Key>`）。

### 4.2 安全与稳定性红线

- **防间接提示词注入**：所有来自网页搜索或外部 MCP 的返回文本必须经 [AiPromptGuard.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiPromptGuard.java) 包裹 `<untrusted_data>` 标签后再喂回模型。
- **公网搜索query脱敏边界**：开启公网搜索时应仅按场景/手动开关开放，避免将项目名称、户号、电费明细等敏感数据原样送入外部搜索引擎（可结合 `AiDesensitizer` 对外发 query 做脱敏提示）。
- **超时与并发保护**：MCP 工具调用须设置独立超时（建议 `10~15s`）与最大循环步数（建议 `<= 5` 步），避免慢网页响应拖垮 `aiStreamExecutor` 并发池。
- **写操作人机确认（Human-in-the-Loop）**：无论本地 `AiTool` 还是外部 MCP 工具，凡涉及修改业务数据的操作必须声明 `AccessMode.PROPOSE_WRITE`，仅返回结构化变更提案与 diff，经前端人工确认后调用原业务接口落库。
