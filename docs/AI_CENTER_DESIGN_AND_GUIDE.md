# AI 智能中心（AI Center）— 架构设计、实现详解与使用手册

本文档基于综合能源负荷模拟与光储荷评估系统截至 **3.8.8（2026-12）Phase 1 底座 + Phase 2 通用多模态管道与首个业务场景 (`SURVEY_EXTRACT`) 已落地版本**的实际代码实现整理，系统化记录 **AI 智能中心（菜单 `9000`）** 的设计原则、数据库模型、RBAC 权限、后端核心引擎与协议适配、五重安全防护、REST/SSE 接口契约、前端可复用积木与二次开发接入规范、管理员/业务使用手册以及生产部署与故障排查指南。

> **配套文档导航**：
> - 收资资料 AI 智能抽取预填与逻辑矛盾校验手册（Phase 2 已落地）：[AI_SURVEY_EXTRACT_GUIDE.md](./AI_SURVEY_EXTRACT_GUIDE.md)
> - 【规划设计】平台 AI 四阶段演进路线与 Magpie MCP / Agent 接入架构：[AI_MCP_AND_AGENT_DESIGN.md](./AI_MCP_AND_AGENT_DESIGN.md)
> - 整体架构与运行逻辑说明书：[SYSTEM_ARCHITECTURE_AND_LOGIC.md](./SYSTEM_ARCHITECTURE_AND_LOGIC.md)
> - 全量生产部署、容器编排与运维指南：[DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md)
> - 8760 负荷电量联合校准与工作日历联网增强手册：[LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md](./LOAD_CALIBRATION_AND_CALENDAR_GUIDE.md)

---

## 一、 模块定位、核心设计原则与工程文件全景

### 1.1 模块定位

AI 智能中心是系统的**第 8 个独立一级业务中心（菜单 `9000`）**，在 Phase 1 阶段聚焦完成**底座治理与调试闭环**，为后续电费账单识图、R0~R7 数据质量解读、测算报告生成、收资资料抽取以及未来全局业务智能助手（Agent）提供统一、安全、可观测、可降级的大模型能力中台：

- **统一网关与模型目录管理**（`/ai/gateway`）：对接 Magpie 或任意 OpenAI 兼容网关，支持公有云聚合订阅与本地私有化推理服务（vLLM / Ollama 等），提供 5 个全局默认模型槽位与一键同步。
- **6 项主动能力探针**：支持 `TEXT`、`REASONING`、`VISION`、`JSON_MODE`、`TOOL_CALL`、`EMBEDDING` 实测校验与延迟/TTFT 指标记录。
- **业务场景与两段式 Prompt 治理**（`/ai/scenes`）：预置 4 个 P0 业务场景种子，物理隔离可编辑业务指令段与系统锁定输出格式段，支持 10 版历史快照回滚与恢复出厂。
- **多模态与深度思考在线调测台**（`/ai/playground`）：支持按单模型/按场景流式或同步对话、图片粘贴压缩上传、深度思考过程折叠展示、请求体 JSON 排障与 SPI 工具清单查看。
- **调用审计与 Token 用量看板**（`/ai/logs`）：记录链路追踪、延迟/TTFT、Token 分项、反馈评分与可选脱敏快照，支持 ECharts 统计图表与每日定时硬删清理。

### 1.2 六大核心设计原则

1. **零侵入独立模块化**：
   - 后端全部源码收敛于 `com.ruoyi.ai.*` 包下，通过 `AiModuleConfig` 独立声明 `@MapperScan("com.ruoyi.ai.mapper")`、`@EnableScheduling` 与双专用线程池，无需修改启动类；
   - `AiExceptionHandler` 限定 `basePackages = "com.ruoyi.ai"`，不侵入全局异常处理配置；
   - `AiDataInitializer` 监听 `ApplicationReadyEvent`，在应用就绪后幂等创建 4 张 `ai_*` 表（兼容 MySQL 8.0+ 与 H2 MySQL 模式）、注册 `9000` 菜单树并写入 4 个 P0 场景种子，初始化异常仅记录日志而不阻断主系统启动；
   - `AiProperties` 为全部外部配置提供零配置安全默认值，无需强制修改 `application.yml`；
   - 前端仅在 [index.js](../ruoyi-frontend/src/router/index.js) 中一行展开 `aiRoutes` 完成路由接入。
2. **Magpie / OpenAI-Compatible 统一网关**：单活主配置（`config_key = 'DEFAULT'`，默认名称 `Magpie Gateway`、协议 `OPENAI_CHAT`），集中管理 5 个全局默认模型槽位：`defaultTextModel`、`defaultVisionModel`、`defaultReasoningModel`、`defaultFastModel`（摘要/命名/路由）、`defaultEmbeddingModel`（RAG 知识库预留）。
3. **依赖倒置（SPI 插件化）**：`com.ruoyi.ai` 对 `com.ruoyi.loadsim` 保持**零反向依赖**。未来业务模块只需将实现了 `AiTool` 或 `AiContextProvider` 接口的类注册为 Spring Bean，即可被 `AiToolRegistry` 自动发现和装配。
4. **两段式 Prompt 与防破坏治理**：将「可编辑业务指令段 (`prompt_instruction`)」与「系统锁定输出格式约束段 (`output_schema_prompt` + `output_schema_json`)」物理分离，后端更新接口禁止覆写锁定段，防止运维微调提示词时破坏结构化 JSON 解析器。
5. **双通道并发隔离与流式断连止损**：网关客户端将 `INTERACTIVE`（在线交互，默认上限 8）与 `BATCH`（异步批量，默认上限 3）拆分为两个独立公平信号量，避免批处理任务饥饿阻塞在线用户；前端中止或浏览器断连时立即调用上游 `Disposable.dispose()` 终止 Netty 流、释放信号量并记录 `CANCELLED`，减少 Token 浪费。
6. **Fail-Open 静默降级与零密钥下发**：`/api/ai/runtime-config` 仅返回全局启停态与场景就绪状态，绝不下发 API Key、网关地址、自定义头或 Prompt 内容；前端 `aiStore` 请求失败时静默降级为关闭态，`AiAssistButton` 自动隐藏，绝不影响主业务流程。

### 1.3 全景分层架构图

```mermaid
flowchart TD
    FE["Vue 3 前端层\n4 个管理视图 + AiAssistButton + AiChatStreamPanel\naiStore (Fail-Open) + streamAiChat (fetch SSE)"]
    NG["Nginx 反向代理网关\nlocation ~ ^/api/ai/.*/stream$\nproxy_buffering off / read_timeout 600s"]
    SEC["Spring Security 鉴权 + RBAC 菜单权限\n5 个 AI Controller + AiExceptionHandler"]
    SVC["核心服务与治理层\nAiGatewayService / AiConfigService / AiModelService\nAiProbeService / AiSceneService / AiCallLogService"]
    GUARD["五重安全防护\nAiSecretCrypto / AiUrlValidator\nAiDesensitizer / AiPromptGuard / AiRateLimiter"]
    ADAPT["协议与解析适配层\nAiThinkingParamMapper / AiThinkingContentParser\nAiJsonResponseCleaner / AiCapabilityInferrer"]
    SPI["依赖倒置 SPI 扩展层\nAiToolRegistry\nAiTool / AiContextProvider (零反向依赖)"]
    CLI["AiGatewayClient\nWebClient 缓存 (16MB) + 双公平信号量\nFlux DataBuffer 逐行 SSE 解码 + 可取消句柄"]
    GW["Magpie / OpenAI 兼容网关\n公有云订阅 / 本地 vLLM / Ollama"]
    DB[("MySQL 8.0+ / H2\nai_gateway_config / ai_model\nai_scene / ai_call_log")]

    FE -->|"REST / SSE"| NG
    NG -->|"HTTP/1.1"| SEC
    SEC --> SVC
    SVC --> GUARD
    SVC --> ADAPT
    SVC --> SPI
    SVC --> CLI
    SVC --> DB
    CLI -->|"HTTP / HTTPS / SSE"| GW
```

### 1.4 工程文件全景清单（67 个 AI 核心文件 + 2 处宿主接入）

| 分组 | 数量 | 文件清单（相对路径链接） |
| :--- | :---: | :--- |
| **SQL 迁移** | 1 | [migrate_202612_ai_center.sql](../sql/migrate_202612_ai_center.sql) |
| **后端 `config`** | 4 | [AiProperties.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/config/AiProperties.java)、[AiModuleConfig.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/config/AiModuleConfig.java)、[AiDataInitializer.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/config/AiDataInitializer.java)、[AiExceptionHandler.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/config/AiExceptionHandler.java) |
| **后端 `api`** | 11 | [AiChatRequest.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiChatRequest.java)、[AiChatResponse.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiChatResponse.java)、[AiContentPart.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiContentPart.java)、[AiException.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiException.java)、[AiExecutionContext.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiExecutionContext.java)、[AiMessage.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiMessage.java)、[AiPromptGuard.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiPromptGuard.java)、[AiStreamEvent.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiStreamEvent.java)、[AiStructuredResult.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiStructuredResult.java)、[AiToolCall.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiToolCall.java)、[AiUsage.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiUsage.java) |
| **后端 `media`（Phase 2 新增）** | 3 | [AiDocumentInput.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/media/AiDocumentInput.java)、[AiPreprocessedMedia.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/media/AiPreprocessedMedia.java)、[AiDocumentPreprocessor.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/media/AiDocumentPreprocessor.java) |
| **后端 `spi`** | 3 | [AiTool.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/spi/AiTool.java)、[AiContextProvider.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/spi/AiContextProvider.java)、[AiToolRegistry.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/spi/AiToolRegistry.java) |
| **后端 `security`** | 4 | [AiSecretCrypto.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/security/AiSecretCrypto.java)、[AiUrlValidator.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/security/AiUrlValidator.java)、[AiDesensitizer.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/security/AiDesensitizer.java)、[AiRateLimiter.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/security/AiRateLimiter.java) |
| **后端 `client`** | 5 | [AiCapabilityInferrer.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/client/AiCapabilityInferrer.java)、[AiGatewayClient.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/client/AiGatewayClient.java)、[AiJsonResponseCleaner.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/client/AiJsonResponseCleaner.java)、[AiThinkingContentParser.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/client/AiThinkingContentParser.java)、[AiThinkingParamMapper.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/client/AiThinkingParamMapper.java) |
| **后端 `service`** | 6 | [AiConfigService.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/service/AiConfigService.java)、[AiModelService.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/service/AiModelService.java)、[AiSceneService.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/service/AiSceneService.java)、[AiGatewayService.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/service/AiGatewayService.java)、[AiProbeService.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/service/AiProbeService.java)、[AiCallLogService.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/service/AiCallLogService.java) |
| **后端 `controller`** | 5 | [AiGatewayManageController.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/controller/AiGatewayManageController.java)、[AiSceneManageController.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/controller/AiSceneManageController.java)、[AiPlaygroundController.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/controller/AiPlaygroundController.java)、[AiRuntimeController.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/controller/AiRuntimeController.java)、[AiCallLogController.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/controller/AiCallLogController.java) |
| **后端 `domain`** | 4 | [AiGatewayConfig.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/domain/AiGatewayConfig.java)、[AiModel.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/domain/AiModel.java)、[AiScene.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/domain/AiScene.java)、[AiCallLog.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/domain/AiCallLog.java) |
| **后端 `mapper`** | 4 | [AiGatewayConfigMapper.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/mapper/AiGatewayConfigMapper.java)、[AiModelMapper.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/mapper/AiModelMapper.java)、[AiSceneMapper.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/mapper/AiSceneMapper.java)、[AiCallLogMapper.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/mapper/AiCallLogMapper.java) |
| **后端测试（`com.ruoyi.ai`）** | 2 | [AiCoreUnitTests.java](../ruoyi-backend/src/test/java/com/ruoyi/ai/AiCoreUnitTests.java)、[AiModuleIntegrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/ai/AiModuleIntegrationTest.java) |
| **前端路由/接口/状态/工具** | 5 | [aiRoutes.js](../ruoyi-frontend/src/router/aiRoutes.js)、[ai.js](../ruoyi-frontend/src/api/ai.js)、[aiStore.js](../ruoyi-frontend/src/store/aiStore.js)、[aiConfigUtils.js](../ruoyi-frontend/src/utils/aiConfigUtils.js)、[aiConfigUtils.test.mjs](../ruoyi-frontend/src/utils/__tests__/aiConfigUtils.test.mjs) |
| **前端可复用组件** | 3 | [AiAssistButton.vue](../ruoyi-frontend/src/components/ai/AiAssistButton.vue)、[AiChatStreamPanel.vue](../ruoyi-frontend/src/components/ai/AiChatStreamPanel.vue)、[AiDiffPreviewTable.vue](../ruoyi-frontend/src/components/ai/AiDiffPreviewTable.vue) |
| **前端管理视图与弹窗** | 7 | [AiGatewayModelView.vue](../ruoyi-frontend/src/views/ai/AiGatewayModelView.vue)、[AiSceneManageView.vue](../ruoyi-frontend/src/views/ai/AiSceneManageView.vue)、[AiPlaygroundView.vue](../ruoyi-frontend/src/views/ai/AiPlaygroundView.vue)、[AiCallLogView.vue](../ruoyi-frontend/src/views/ai/AiCallLogView.vue)、[AiModelEditDrawer.vue](../ruoyi-frontend/src/views/ai/components/AiModelEditDrawer.vue)、[AiModelProbeDialog.vue](../ruoyi-frontend/src/views/ai/components/AiModelProbeDialog.vue)、[AiSceneEditDrawer.vue](../ruoyi-frontend/src/views/ai/components/AiSceneEditDrawer.vue) |
| **宿主极简接入点** | 2 | [index.js](../ruoyi-frontend/src/router/index.js)（展开 `...aiRoutes`）、[nginx.conf](../deploy/nginx.conf)（SSE 无缓冲规则） |

---

## 二、 数据库表结构、自动初始化与 RBAC 权限设计

建表与菜单脚本见 [migrate_202612_ai_center.sql](../sql/migrate_202612_ai_center.sql)，同时可由 [AiDataInitializer.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/config/AiDataInitializer.java) 在应用启动完成阶段幂等自建。

### 2.1 四张独立数据库表

| 表名 | 删除策略与唯一约束 | 核心字段与默认值 | 用途说明 |
| :--- | :--- | :--- | :--- |
| `ai_gateway_config` | 逻辑删除 (`del_flag`/`del_token`)；`uk_ai_gateway_key(config_key, del_token)` | `config_key='DEFAULT'`、`enabled=0`、`gateway_name='Magpie Gateway'`、`base_url`、`api_key_enc`（AES-256-GCM）、`protocol_type='OPENAI_CHAT'`、`custom_headers_enc`、`timeout_seconds=60`、`max_concurrency=8`、`batch_max_concurrency=3`、`skip_ssl_verify=0`、5 默认槽位（`default_text_model`/`default_vision_model`/`default_reasoning_model`/`default_fast_model`/`default_embedding_model`）、`rate_limit_per_min=20`、`desensitize_enabled=1`、`desensitize_rules_json`、`debug_log_snapshot=0`、`log_retention_days=30` | 单活主网关连接、默认模型槽位与全局安全/治理策略 |
| `ai_model` | 逻辑删除；`uk_ai_model_id(model_id, del_token)`、`idx_ai_model_type(model_type, enabled)` | `model_id`、`display_name`、`provider_hint`（`openai`/`anthropic`/`google`/`deepseek`/`qwen`/`glm`/`kimi`/`local`/`custom`）、`source`（`SYNCED`/`MANUAL`）、`sync_status`（`ACTIVE`/`MISSING`）、`enabled=1`、`model_type`（`CHAT`/`VISION`/`REASONING`/`EMBEDDING`/`RERANK`）、`capabilities_json`（`TEXT`/`VISION`/`REASONING`/`TOOL_CALL`/`JSON_MODE`/`EMBEDDING`/`RERANK`）、`capability_locked=0`、`protocol_type='INHERIT'`、`custom_endpoint_path`、`context_window=128000`、`max_output_tokens=4096`、`thinking_enabled=0`、`thinking_adapter='AUTO'`、`reasoning_effort='medium'`、`thinking_budget_tokens`、`temperature=0.30`、`top_p`、`frequency_penalty`、`presence_penalty`、`stream_enabled=1`、`extra_body_json`、`custom_headers_enc`、`last_test_status`（`SUCCESS`/`PARTIAL`/`FAILED`）、`last_test_ttft_ms`、`last_test_latency_ms`、`last_test_time`、`last_test_message`、`last_probe_json` | 模型目录、能力标签、参数预设与最近一次主动探针结果（网关下线时仅标 `MISSING`，不物理删除） |
| `ai_scene` | 逻辑删除；`uk_ai_scene_code(scene_code, del_token)` | `scene_code`、`scene_name`、`scene_group`（`P0`/`P1`/`P2`/`ASSISTANT`）、`scene_mode`（`TEXT`/`STRUCTURED_JSON`/`VISION_JSON`/`AGENT`）、`implemented=0`、`required_capability='TEXT'`、`enabled=0`、`model_id`、`fallback_model_id`、`override_params_json`、`prompt_instruction`、`default_prompt_instruction`、`output_schema_prompt`、`output_schema_json`、`prompt_version=1`、`prompt_history_json`、`desensitize_enabled`（`NULL`=继承、`1`=强开、`0`=强关） | 业务场景路由、备用降级、两段式 Prompt 及最多 10 版变更快照 |
| `ai_call_log` | **硬删除清理**（不存长期聊天记录）；索引覆盖 `create_time`、`scene_code`、`model_id`、`user_name`、`trace_id`、`session_id` | `log_id`、`request_id`、`trace_id`、`session_id`、`parent_call_id`、`batch_id`、`call_type`（`CHAT`/`STRUCTURED`/`TOOL_STEP`/`PROBE`/`BATCH`/`EMBEDDING`）、`scene_code`、`model_id`、`fallback_used`、`user_id`/`user_name`、`project_id`/`project_name`、`status`（`SUCCESS`/`FAILED`/`TIMEOUT`/`RATE_LIMITED`/`CANCELLED`）、`stream_mode`、`ttft_ms`/`latency_ms`、`prompt_tokens`/`completion_tokens`/`reasoning_tokens`/`total_tokens`/`usage_unknown`、`tool_calls_count`、`feedback_score`（`-1`差评/`0`无/`1`好评/`2`已采纳写入）、`feedback_note`、`error_code`/`error_msg`、`request_snapshot`/`response_snapshot` | 全链路调用审计、Token 计费统计、用户采纳反馈与可选脱敏调试快照 |

### 2.2 零侵入幂等初始化机制 (`AiDataInitializer`)

- 在 `ApplicationReadyEvent` 阶段依次执行 `ensureTables()`、`ensureMenus()`、`ensureDefaultScenes()`：
  - 使用 MySQL 与 H2 MySQL 模式兼容的 DDL（如 `AUTO_INCREMENT PRIMARY KEY`、`TIMESTAMP`、`LONGTEXT`），无需修改 `schema-h2.sql` 或 `DataSeedInitializer`；
  - 对 `sys_menu` 按 `menu_id` 查重后再插入，不破坏已有角色菜单授权；
  - 对 `ai_scene` 按 `scene_code` 查重后再写入 4 个 P0 默认场景种子，已调整过的线上 Prompt 不会被重启覆盖；
  - 全流程 `try-catch` 兜底，即使数据库异常也仅打印错误日志，保证主系统正常提供服务。

> **注意**：`AiDataInitializer` 的建表 DDL 中未显式包含 `ai_call_log` 的辅助二级索引（如 `idx_ai_log_time` 等）。生产 MySQL 8.0+ 环境建议优先执行 [migrate_202612_ai_center.sql](../sql/migrate_202612_ai_center.sql) 以获得完整的查询与清理索引性能。

### 2.3 RBAC 菜单树与权限标识（`menu_id = 9000`）

一级目录 `AI 智能中心` 的 `order_num = 5`，自动排在「组态画布中心」之后、「运维管理」之前：

| menu_id | 菜单 / 按钮名称 | 类型 | 路由路径 | 前端组件 | 权限标识 (`perms`) | 图标 |
| :---: | :--- | :---: | :--- | :--- | :--- | :--- |
| `9000` | AI 智能中心 | `M` | `/ai` | — | — | `MagicStick` |
| `9001` | 网关与模型 | `C` | `/ai/gateway` | `ai/AiGatewayModelView` | `ai:gateway:view` | `Connection` |
| `90011` | 网关与模型维护 | `F` | — | — | `ai:gateway:edit` | — |
| `9002` | 场景与提示词 | `C` | `/ai/scenes` | `ai/AiSceneManageView` | `ai:scene:view` | `Collection` |
| `90021` | 场景与提示词维护 | `F` | — | — | `ai:scene:edit` | — |
| `9003` | 在线调测台 | `C` | `/ai/playground` | `ai/AiPlaygroundView` | `ai:playground:use` | `ChatDotRound` |
| `9004` | 调用日志与统计 | `C` | `/ai/logs` | `ai/AiCallLogView` | `ai:log:view` | `DataLine` |
| `90041` | 日志清理 | `F` | — | — | `ai:log:clean` | — |

> **升级提醒**：在存量数据库中执行迁移脚本或重启首次自建后，需在「系统管理 → 角色管理」为目标非超管角色勾选对应菜单/按钮权限，并重新登录以刷新前端动态路由。

### 2.4 预置 4 个 P0 业务场景种子

截至 Phase 2，`SURVEY_EXTRACT` 已正式接入项目收资情况表（`implemented = 1`，详见 [AI_SURVEY_EXTRACT_GUIDE.md](./AI_SURVEY_EXTRACT_GUIDE.md)）；其余 3 个场景种子默认 `enabled = 0`、`implemented = 0`（待接入）。`AiDataInitializer` 升级存量记录时严格采用 `LambdaUpdateWrapper` 精确更新指定列，并内置损坏空 `scene_code` 行的幂等自愈逻辑：

| 场景编码 | 场景名称 | 接入状态 | 模式 | 核心能力 | 默认覆盖参数 | 锁定 JSON Schema（必填键） | 业务挂载点 |
| :--- | :--- | :---: | :--- | :--- | :--- | :--- | :--- |
| `BILL_RECOGNIZE` | 电费账单图片/PDF识别 | 待接入 (`0`) | `VISION_JSON` | `VISION` | `temperature=0.1`, `jsonMode=true`, `streamEnabled=false` | `{"type":"object","required":["records"]}`（含 `meterCode`/`customerName`/`records[]`/`warnings[]`） | 8760 模拟 → 分月电量校准弹窗 |
| `QUALITY_EXPLAIN` | 数据质量异常解读与处置建议 | 待接入 (`0`) | `TEXT` | `TEXT` | `temperature=0.25`, `streamEnabled=true` | 无（自由文本） | 电力负荷分析 → 数据质量检查 |
| `RESULT_REPORT` | 测算结果解读与报告草稿 | 待接入 (`0`) | `TEXT` | `TEXT` | `temperature=0.3`, `streamEnabled=true` | 无（自由文本） | 8760 模拟验证 / 源网荷储 / 项目综合汇总 |
| `SURVEY_EXTRACT` | 收资资料抽取预填与矛盾校验 | **已接入 (`1`)** | `STRUCTURED_JSON` | `VISION` | `temperature=0.1`, `jsonMode=true`, `streamEnabled=false`, **`maxOutputTokens=16384`, `thinkingEnabled=false`** | `{"type":"object","required":["fields","conflicts","missingItems"]}` | 项目收资情况表（仅内部页面 `/project/survey`，公开外链不开放） |

---

## 三、 后端核心架构与运行机制详解

### 3.1 模块配置、双线程池与异常隔离

- **双专用线程池**（[AiModuleConfig.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/config/AiModuleConfig.java)）：
  - `aiStreamExecutor`：核心 4 / 最大 24 / 队列 256 / `CallerRunsPolicy`，使用 **`DelegatingSecurityContextExecutorService`** 包装，确保异步 SSE 推流及未来工具调用线程完整保留当前用户的 Spring `SecurityContext`（用户名、角色与项目权限）。
  - `aiLogExecutor`：核心 1 / 最大 4 / 队列 512 / `DiscardOldestPolicy`，用于异步写入 `ai_call_log`，队列满时丢弃最旧日志任务以防止审计落库反向拖慢主推理链路。
- **独立异常处理**（[AiExceptionHandler.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/config/AiExceptionHandler.java)）：通过 `@RestControllerAdvice(basePackages = "com.ruoyi.ai")` 与 `@Order(Ordered.HIGHEST_PRECEDENCE)` 仅捕获 AI 包内的 `AiException`，统一返回 `AjaxResult` 并附带 `errorCode` 字段：

| 工厂方法 | HTTP 状态码 | `errorCode` | 典型场景 |
| :--- | :---: | :--- | :--- |
| `badRequest` | `400` | `AI_BAD_REQUEST` | URL 非法/SSRF 拦截、参数缺失、场景不存在 |
| `parseFailed` | `422` | `AI_JSON_PARSE_FAILED` | 结构化 JSON 清洗或 Schema 校验失败 |
| `rateLimited` | `429` | `AI_RATE_LIMITED` | 单用户每分钟请求数超限 |
| `upstreamError` | `502` | `AI_UPSTREAM_ERROR` | 上游网关返回异常状态或连接错误 |
| `disabled` | `503` | `AI_DISABLED` | 全局或场景开关未启用 |
| `timeout` | `504` | `AI_TIMEOUT` | 上游网关或信号量等待超时 |

### 3.2 四层参数合并与思考协议适配 (`AiThinkingParamMapper`)

[AiThinkingParamMapper.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/client/AiThinkingParamMapper.java) 按 **`DEFAULT → MODEL → SCENE → REQUEST`** 顺序逐层合并参数，对 `extraBody` 执行递归深度合并（Deep Merge），并同步记录每项参数的来源映射 `sources`（供「场景与提示词」抽屉展示「默认 / 模型 / 场景 / 请求」来源标签）：

- 当 `scene_mode` 为 `STRUCTURED_JSON` 或 `VISION_JSON` 时，自动置 `jsonMode = true`（来源标记为 `SCENE`），并附带场景 `outputSchemaJson`。
- 构造 OpenAI 请求体时，`stream = true` 会自动携带 `stream_options: { "include_usage": true }`；`jsonMode = true` 时携带 `response_format: { "type": "json_object" }`。
- **思考参数适配器对照表**（`applyThinkingFields` + `resolveEffectiveAdapter`）：

| `thinking_adapter` | 适用模型 / `provider_hint` | `thinkingEnabled = true` 时发送字段 | `thinkingEnabled = false` 时行为 |
| :--- | :--- | :--- | :--- |
| `AUTO`（默认） | `qwen`/`deepseek`/`glm` 自动转为 `DEEPSEEK_QWEN`；其余转为 `OPENAI_REASONING_EFFORT` | 见对应目标适配器 | 见对应目标适配器 |
| `DEEPSEEK_QWEN` | DeepSeek、通义千问、智谱 GLM 等 | `enable_thinking: true`；若配置正整数 `thinkingBudgetTokens` 则附加 `thinking_budget` | `enable_thinking: false` |
| `OPENAI_REASONING_EFFORT` | OpenAI、Claude、Gemini、Kimi 及通用 Magpie 端点 | `reasoning_effort`（若未设或为 `none`，默认取 `medium`） | 仅当显式设置 `reasoningEffort` 为 `"none"` 或 `"low"` 时透传对应 `reasoning_effort`（默认 `"medium"` 不发） |
| `EXTRA_BODY` / `NONE` | 厂商私有扩展协议或禁用思考字段 | 跳过内置字段注入（交由 `extra_body_json` 透传或完全不发） | 跳过内置字段注入 |

### 3.3 深度思考双通道解析 (`AiThinkingContentParser`)

[AiThinkingContentParser.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/client/AiThinkingContentParser.java) 统一兼容主流推理网关的两种返回形态：

1. **结构化思考字段**：`extractReasoningField` 依次读取消息或增量 delta 中的 `reasoning_content`、`reasoning`、`thinking`。
2. **内联 `<think>...</think>` 标签**：非流式调用通过 `splitThinkTags` 剥离；流式调用通过有状态 `StreamThinkSplitter` 维护 `inThink` 与 `pending` 缓冲，使用 `trailingPartialTagLength` 精确保留尾部可能与 `<think>` 或 `</think>` 前缀重合的字符，安全处理标签被任意 SSE chunk 截断的边界情况。

### 3.4 网关 HTTP/SSE 客户端、双通道信号量与断连止损 (`AiGatewayClient`)

[AiGatewayClient.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/client/AiGatewayClient.java) 基于 Reactor Netty `WebClient` 实现：

- **客户端缓存复用**：按 `(timeoutSeconds, skipSslVerify)` 缓存 `WebClient` 实例，防止频繁新建连接池泄露；内存编解码缓冲上限为 `16 MB`（`MAX_IN_MEMORY_BYTES`），满足多图 Base64 响应需求。
- **双通道公平信号量隔离**：
  - `INTERACTIVE`（默认 `8`，允许范围 `1..128`）：在线调测、业务页面实时交互与模型探针；
  - `BATCH`（默认 `3`，允许范围 `1..64`）：预留给异步批处理（如路灯照片批识别），避免批任务占满并发槽位。
- **SSE 逐行解码与断连即止损**：`streamChatCompletions` 订阅 `Flux<DataBuffer>` 逐行解码 SSE `data:` 帧，并向调用方返回 Reactor `Disposable`。`AiGatewayService.streamToEmitter` 在 `SseEmitter` 的 `onCompletion`、`onTimeout`、`onError` 回调中立即触发 `dispose()` 终止上游 Netty 连接、释放信号量，并在日志中记为 `CANCELLED`（错误码 `CLIENT_DISCONNECTED`）。
- **Token 用量归一化**：统一兼容 `prompt_tokens` / `input_tokens`、`completion_tokens` / `output_tokens`，并解析 `completion_tokens_details.reasoning_tokens`（或顶层 `reasoning_tokens`）；若流式结束未收到 usage 数据，在 `warning` 事件中向前端发出 `USAGE_UNKNOWN` 提示并置 `usage_unknown = 1`。

### 3.5 统一调用门面 `AiGatewayService` 三大调用流程

[AiGatewayService.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/service/AiGatewayService.java) 是全站业务与调测台的唯一调用入口：

```mermaid
flowchart LR
    REQ["业务 / 调测请求\nAiChatRequest"] --> PREP["prepareCall\n开关校验 / 限流 / 场景与模型解析\n4层参数合并 / 出站文本脱敏 / 拼装两段式Prompt"]
    PREP -->|"invokeText"| SYNC["executeSyncCall\n同步请求上游网关"]
    SYNC -->|"HTTP >= 500 或 429\n且配置了可用 fallbackModelId"| FB["切换备用模型重试\n记录 fallbackUsed=1 + 同 traceId"]
    PREP -->|"invokeJson"| JSON1["强制 jsonMode=true & stream=false\n调用 invokeText"]
    JSON1 --> CLEAN["AiJsonResponseCleaner\n剥离 think 与 Markdown 围栏\n校验 type 与 required 字段"]
    CLEAN -->|"解析或校验失败"| REPAIR["发起 1 次自修复重试\ntemperature=0.0 + parentCallId\n成功则返回 repaired=true"]
    PREP -->|"streamToEmitter"| SSE["aiStreamExecutor 异步推流\nemit meta/thinking/content/warning/usage/done"]
    SSE -->|"浏览器中止/断连"| CANCEL["dispose 上游 Netty 流\n释放信号量 + 记 CANCELLED"]
```

- **`invokeText(AiChatRequest)`**：同步调用主模型；当且仅当主模型抛出 `statusCode >= 500` 或 `429`、且场景配置了不同于主模型且未停用的 `fallbackModelId` 时，自动切换备用模型重发，并通过 `traceId`/`parentCallId` 关联日志、标记 `fallbackUsed = 1`。
- **`invokeJson(AiChatRequest, Class<T>)`**：强制 `jsonMode = true`、`stream = false`、`callType = "STRUCTURED"`；先通过 `AiJsonResponseCleaner` 清洗 `<think>` 与 ```` ```json ```` 围栏并校验顶层类型及 `required` 字段；遇 **推理耗尽（`spent on reasoning` / `cut at its length` / `empty reply`）** 或 **输出截断（`finishReason = "length"` / 空正文）** 时自动切换为 `thinkingEnabled = false`、`reasoningEffort = "none"`、`temperature = 0.0` 并扩容 **`maxOutputTokens`（`16384~32768`）** 精简重跑；非截断语法错误则截断前文（`<= 4000` 字）发起 1 次自修复重试（成功返回 `repaired = true`）。
- **`streamToEmitter(AiChatRequest, SseEmitter)`**：通过版本化 `AiStreamEvent v1` 信封逐帧下发；调测模式 (`playgroundMode = true`) 下会在首帧 `meta` 中附带经过 `buildSanitizedPreview` 截断 Base64 图片后的 `rawRequestPreview` 供排查。

### 3.6 模型同步、能力推断与 6 项主动探针

1. **目录同步 (`AiModelService`)**：调用网关 `/models` 接口；新增模型通过 `AiCapabilityInferrer` 自动填入初始属性；已存在模型保留人工调整的参数与能力标签；网关不再返回的 `SYNCED` 模型仅将 `sync_status` 标记为 `MISSING`，不物理删除（避免破坏场景绑定或历史日志引用）。
2. **能力推断规则 (`AiCapabilityInferrer`)**：
   - 自动识别 `RERANK` 与 `EMBEDDING` 模型（默认上下文 `8192`、`thinkingAdapter = "NONE"`）；
   - 按模型名与 `owned_by` 推断厂商标识（`anthropic`/`google`/`deepseek`/`qwen`/`glm`/`kimi`/`openai`/`local`/`custom`）、`VISION`、`REASONING`、`TOOL_CALL`（默认排除 `deepseek-r1-distill`）、默认思考适配器与上下文窗口（Gemini `1,000,000`、GPT-4.1/5 `400,000`、Claude `200,000`、DeepSeek/Qwen/GLM/Kimi/GPT-4o `128,000`，其余 `64,000`）；
   - `modelType` 判定优先级：`supportsReasoning && !supportsVision` → `REASONING`；`supportsVision` → `VISION`；否则 `CHAT`。
3. **6 项主动能力探针 (`AiProbeService`)**：

| 探针项 | 探测方式与判定逻辑 | 记录指标 / 副作用 |
| :--- | :--- | :--- |
| `TEXT` | 流式发送 `"请只回复两个字母：OK"`（`maxOutputTokens=64`，关闭思考，超时上限 45s） | 采集 `ttftMs`、`latencyMs`、`usage`、写 `PROBE` 调用日志 |
| `REASONING` | 开启深度思考（`effort=low`, `maxOutputTokens=512`）提问 `17 × 23` | 以返回思考内容或 `reasoningTokens > 0` 判定 `ok`，同时回传 `answerCorrect` (`391`) |
| `VISION` | 默认由 Java AWT 绘制 120×48 含 `"2026"` 的 PNG（无字体极简容器自动回退 1×1 纯红 PNG），亦支持上传自定义测试图 | 响应非空即判通过；支持前端直传业务账单脱敏样例实测 |
| `JSON_MODE` | 强制 `jsonMode=true`、`temperature=0.0`，要求返回 `{"status":"ok","value":42}` | 经 `AiJsonResponseCleaner` 校验且 `status=="ok" && value==42` |
| `TOOL_CALL` | 注册测试工具 `query_tou_price(city)`，提问查询呼和浩特分时电价 | `resp.toolCalls` 非空即判通过并回显工具参数 |
| `EMBEDDING` | 调用网关 `/embeddings`（测试文本 `"综合能源 8760 负荷模拟向量探测"`） | 返回向量维度 `dimensions > 0` 即判通过，写 `EMBEDDING` 调用日志 |

- **能力自动回写**：探针结束后，仅当模型 **`capabilityLocked == 0`** 时自动合并已通过的能力标签；若 `VISION` 或 `EMBEDDING` 明确探测失败，会自动移除此前可能误判的对应标签。

### 3.7 场景治理、两段式 Prompt 与版本回滚 (`AiSceneService`)

- **`assembleSystemPrompt`**：依次拼接业务指令段（`promptInstruction` 或调测临时覆盖）→ 若为 `VISION_JSON` / `STRUCTURED_JSON` 场景则自动追加 `AiPromptGuard.UNTRUSTED_DATA_SECURITY_NOTE` → 末尾追加系统锁定的 `outputSchemaPrompt`。
- **模型健康态 (`modelHealth`)**：实时评估 `OK`、`UNASSIGNED`、`MODEL_NOT_FOUND`、`MODEL_MISSING`、`MODEL_DISABLED` 五种状态，并在 `/api/ai/runtime-config` 中驱动前端按钮可用态。
- **Prompt 版本治理**：每次修改业务指令段自动将旧版本压入 `prompt_history_json`（最多保留 **10 版**，含 `version`、`operator`、`time`、`promptInstruction`），支持一键回滚至任意历史版本或一键恢复 `default_prompt_instruction`。

### 3.8 调用日志、统计与定时清理 (`AiCallLogService`)

- 通过 `aiLogExecutor` 异步静默写入（`saveQuietly`），写库失败不影响调用返回；
- `getStats(days)` 支持 `1..365` 天窗口聚合，输出 KPI（总调用、成功率、输入/输出/思考/总 Token、平均 TTFT、平均延迟、采纳/好评/差评数）、`dailyTrend`、`byModel`、`byScene` 排名；
- 通过 `@Scheduled(cron = "0 15 3 * * ?")` 每日凌晨 **03:15** 自动读取 `ai_gateway_config.log_retention_days`（默认 30 天）执行过期记录**硬删除**。

---

## 四、 五重安全与合规治理体系

| 安全防线 | 实现类 | 核心机制与关键细节 | 安全边界 / 注意事项 |
| :--- | :--- | :--- | :--- |
| **1. 密钥加密存储** | [AiSecretCrypto.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/security/AiSecretCrypto.java) | 采用 **`AES/GCM/NoPadding`**（`ENC:v1:` 前缀 + 12 字节随机 IV + 128 位 GCM Tag），彻底与 JWT `token.secret` 解耦。主密钥 3 级解析：① `LOADSIM_AI_CRYPTO_KEY` / `loadsim.ai.crypto-key`（SHA-256 派生）→ ② 持久化随机 32B 密钥文件 `LOADSIM_AI_SECRET_KEY_PATH`（默认 `./data/ai-secret.key`，POSIX 自动设 `600`）→ ③ 进程内临时随机密钥兜底。 | 若密钥变化导致解密失败，抛出可读 `DecryptFailedException`，管理页顶部展示 `decryptWarning` 提示重新填写 Key；容器部署务必固定 `LOADSIM_AI_CRYPTO_KEY` 或挂载 `./data` 卷。 |
| **2. SSRF 与请求头防护** | [AiUrlValidator.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/security/AiUrlValidator.java) | 仅允许 `http`/`https`；禁止 `user:pass@` userinfo；强制拦截 `169.254.0.0/16`、`fe80::/10`、`0.0.0.0`、`::`、组播 IP、`metadata.google.internal`、`metadata`、`*.internal.cloudapp.net`；校验 `customEndpointPath` 禁止 `://` 与 `..`；阻止自定义头覆盖敏感头。 | 默认放行 `localhost` 与局域网地址以兼容本地 Magpie/vLLM/Ollama；若部署于多租户或公网云环境，强烈建议设置 `LOADSIM_AI_ALLOWED_HOSTS`（支持 `*.example.com`）严格锁死主机白名单。 |
| **3. 出站文本脱敏** | [AiDesensitizer.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/security/AiDesensitizer.java) | 默认屏蔽 18 位身份证（`[ID_MASKED]`）、中国大陆手机号（`138****1234`）、电子邮箱（`ab***@domain.com`），默认 **`keepMeterAccount: true`** 保留表号/户号；支持附加自定义正则规则（单条最长 200 字符）及管理端在线测试预览。 | **明确边界：脱敏器仅处理文本内容，不对上传图片的原始像素进行涂抹打码**；账单等敏感图片上传前请依合规要求评估网关私有化部署。 |
| **4. 防提示词注入** | [AiPromptGuard.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiPromptGuard.java) | 提供 `wrapUntrustedData(sourceLabel, rawText)` 将外部附件/业主填报文本包裹进 `<untrusted_data source="...">...</untrusted_data>`（并转义闭合标签），同时 `AiSceneService` 为结构化/视觉场景自动注入 `UNTRUSTED_DATA_SECURITY_NOTE`。 | 未来所有业务接入外部文本时必须调用 `wrapUntrustedData` 包裹不可信内容。 |
| **5. 限流与审计脱敏** | [AiRateLimiter.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/security/AiRateLimiter.java) & `@Log` | 按用户名维护 60 秒滑动窗口计数（默认 `20` 次/分钟，`0`=不限）；所有涉及密钥/自定义头的控制器 `@Log` 均显式配置 `excludeParamNames = {"apiKey", "customHeaders"}` 或 `{"customImageBase64"}` 且 `isSaveResponseData = false`；`debug_log_snapshot` 默认关闭，开启时也仅存脱敏后截断文本（默认 ≤ `2000` 字符）。 | `AiRateLimiter` 为进程内实现，适用于当前单实例部署；若未来扩展为多实例集群，需替换为 Redis Lua 滑动窗口。 |

---

## 五、 REST API 接口契约与版本化 SSE 协议

### 5.1 全量 REST 接口清单（5 个控制器 / 25 个接口）

| 控制器 | HTTP 方法与完整路径 | 权限要求 | `@Log` 脱敏/说明 |
| :--- | :--- | :--- | :--- |
| **`AiGatewayManageController`**<br/>`/api/ai/manage` | `GET /gateway/config` | `ai:gateway:view` | 读取网关脱敏视图（含密钥掩码与 `decryptWarning`） |
| | `PUT /gateway/config` | `ai:gateway:edit` | 屏蔽 `apiKey`/`customHeaders`；保存网关、5 默认槽位与全局策略 |
| | `DELETE /gateway/config` | `ai:gateway:edit` | 清空主网关配置 |
| | `POST /gateway/test` | `ai:gateway:edit` | 屏蔽 `apiKey`/`customHeaders`；测试网关 `/models` 连通性 |
| | `POST /gateway/desensitize-preview` | `ai:gateway:view` | 在线预览文本脱敏规则效果 |
| | `GET /models` | `ai:gateway:view` / `ai:scene:view` / `ai:playground:use` | 查询模型目录（支持筛选与关键字） |
| | `POST /models/sync` | `ai:gateway:edit` | 从网关 `/models` 一键拉取同步并自动推断能力 |
| | `POST /models` | `ai:gateway:edit` | 屏蔽 `customHeaders`；手工新增模型 |
| | `PUT /models/{id}` | `ai:gateway:edit` | 屏蔽 `customHeaders`；编辑模型参数/思考策略/锁定能力 |
| | `DELETE /models/{id}` | `ai:gateway:edit` | 逻辑删除模型 |
| | `PUT /models/batch-enable` | `ai:gateway:edit` | 批量启用/停用模型 |
| | `POST /models/{id}/probe` | `ai:gateway:edit` | 屏蔽 `customImageBase64`；执行 6 项专项能力探针 |
| **`AiSceneManageController`**<br/>`/api/ai/manage/scenes` | `GET ""` | `ai:scene:view` / `ai:playground:use` | 场景列表（含模型健康态与三层生效预览） |
| | `GET /{sceneCode}` | `ai:scene:view` / `ai:playground:use` | 单个场景详情与历史版本快照 |
| | `PUT /{sceneCode}` | `ai:scene:edit` | 更新场景启停/绑定/覆盖参数/业务指令段（忽略锁定 Schema 字段） |
| | `POST /{sceneCode}/reset-prompt` | `ai:scene:edit` | 一键恢复出厂默认业务指令段 |
| | `POST /{sceneCode}/rollback` | `ai:scene:edit` | 回滚业务指令段至指定历史版本号 |
| **`AiPlaygroundController`**<br/>`/api/ai/playground` | `POST /chat` | `ai:playground:use` | 同步对话调测 |
| | `POST /chat/stream` | `ai:playground:use` | `text/event-stream` 流式对话调测（设 `X-Accel-Buffering: no` 与 `Cache-Control: no-cache, no-transform`） |
| | `GET /tools` | `ai:playground:use` | 查看 `AiToolRegistry` 自动发现的 SPI 工具与上下文提供器清单 |
| **`AiRuntimeController`**<br/>`/api/ai` | `GET /runtime-config` | `isAuthenticated()` | 零密钥运行时能力状态（供前端 `aiStore` 拉取） |
| | `POST /feedback` | `isAuthenticated()` | 提交调用反馈（`-1`差评 / `0`取消 / `1`好评 / `2`已采纳写入） |
| **`AiCallLogController`**<br/>`/api/ai/logs` | `GET ""` | `ai:log:view` | 分页查询调用日志（支持 `sceneCode`/`modelId`/`status`/`userName`/`traceId`/`days`） |
| | `GET /stats` | `ai:log:view` | 查询 KPI 与趋势统计（默认 `days=7`，范围 `1..365`） |
| | `DELETE ""` | `ai:log:clean` | 手动硬删除超过 `retentionDays`（默认 `30`，`0`=全清）的调用日志 |

### 5.2 版本化 SSE 事件信封 (`AiStreamEvent v1`)

所有流式 SSE 帧的 `data:` 载荷均为统一 JSON 信封（定义于 [AiStreamEvent.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/api/AiStreamEvent.java)）：

```json
{
  "version": "1",
  "type": "content",
  "seq": 12,
  "ts": 1766294400000,
  "payload": { "delta": "根据 8760 模拟结果..." }
}
```

| 事件类型 (`type`) | 阶段状态 | `payload` 主要结构与说明 |
| :--- | :---: | :--- |
| `meta` | Phase 1 已实现 | 会话元数据（`requestId`/`traceId`/`modelId`/`sceneCode` 等；调测模式附带脱敏 `rawRequestPreview`） |
| `thinking` | Phase 1 已实现 | `{ "delta": "..." }` — 思考过程增量文本 |
| `content` | Phase 1 已实现 | `{ "delta": "..." }` — 正文回复增量文本 |
| `warning` | Phase 1 已实现 | `{ "code": "...", "message": "..." }` — 非致命告警（例如 `USAGE_UNKNOWN`） |
| `usage` | Phase 1 已实现 | Token 用量明细（`promptTokens`/`completionTokens`/`reasoningTokens`/`totalTokens`/`usageUnknown`） |
| `done` | Phase 1 已实现 | `{ "logId", "ttftMs", "latencyMs", "toolCalls", ... }` — 流式完成摘要，供前端绑定反馈与展示速度指标 |
| `error` | Phase 1 已实现 | `{ "code": "...", "message": "..." }` — 致命错误（限流/上游失败/超时等） |
| `tool_start` | 预留（Agent） | 工具开始执行通知 |
| `tool_end` | 预留（Agent） | 工具执行结果回传 |
| `citation` | 预留（Agent） | 知识库/数据来源引用锚点 |
| `proposal` | 预留（Agent） | `PROPOSE_WRITE` 结构化写入提案与 diff（待用户确认后落库） |

---

## 六、 前端架构、可复用积木与二次开发接入指南

### 6.1 前端分层与关键实现

- **路由注册**（[aiRoutes.js](../ruoyi-frontend/src/router/aiRoutes.js)）：集中导出 `/ai/gateway`、`/ai/scenes`、`/ai/playground`、`/ai/logs` 4 条子路由，宿主路由表 [index.js](../ruoyi-frontend/src/router/index.js) 仅需展开 `...aiRoutes`。
- **原生 SSE 客户端**（[ai.js](../ruoyi-frontend/src/api/ai.js) → `streamAiChat`）：
  - 不使用浏览器 `EventSource`（无法携带 `POST` 请求体与 `Authorization` Header），也不使用 Axios 浏览器端（不支持逐块流式消费），而是采用原生 **`fetch` + `ReadableStream` + `TextDecoder` + `AbortController`**；
  - 自动从 `authStore` 注入 `Authorization: Bearer <token>`，遇 HTTP `401` 自动触发登出并跳转登录页；
  - 通过纯函数 `parseSseBuffer`（[aiConfigUtils.js](../ruoyi-frontend/src/utils/aiConfigUtils.js)）处理任意分片边界截断的 SSE 事件解析。
- **全局零密钥 Store**（[aiStore.js](../ruoyi-frontend/src/store/aiStore.js)）：
  - 对并发调用 `ensureLoaded()` 进行 Promise 去重，切换账号 Token 时自动 `reset()`；
  - 拉取失败时执行 **Fail-Open 静默降级**，置 `enabled = false` 不阻塞任何页面；
  - 提供 `isSceneEnabled(sceneCode)`、`isSceneReady(sceneCode)` 与 `submitFeedback({ logId, requestId, score, note })`。

### 6.2 两大可复用 UI 积木

1. **[AiAssistButton.vue](../ruoyi-frontend/src/components/ai/AiAssistButton.vue)**（业务页一键挂载按钮）：
   - 挂载时自动调用 `aiStore.ensureLoaded()`；
   - 默认 `hideWhenDisabled: true`（全局或场景未启用时静默隐藏，完全不干扰传统手工流程）；
   - 当场景已启用但绑定模型未就绪时自动禁用按钮，并通过 Tooltip 提示具体原因。
2. **[AiChatStreamPanel.vue](../ruoyi-frontend/src/components/ai/AiChatStreamPanel.vue)**（通用多轮流式对话面板，可直接复用于未来侧边栏智能助手）：
   - 支持多轮上下文对话、最多 **4 张图片**上传或剪贴板直接粘贴（前端 Canvas 自动缩放至最大边长 `1600px` 并压缩为 JPEG 质量 `0.85`）；
   - 支持可折叠深度思考过程盒、TTFT / 总耗时 / Token 分项 / `tok/s` 速度指标、原始请求体 JSON 预览、一键复制、点赞/点踩反馈；
   - 支持 `Ctrl+Enter` 发送、`停止生成`（触发 `AbortController.abort()` 联动后端断连止损）；
   - 预留 `toolEvents` 渲染与 `#message-extra` 插槽，后续接入 Agent 提案卡片无需重写对话面板。

### 6.3 开发者二次开发接入实战模板

#### 示例 1：业务后端调用结构化 JSON 抽取 (`invokeJson`)

```java
// 在业务模块 Service 中注入 AiGatewayService（不产生反向依赖）
AiChatRequest req = new AiChatRequest();
req.setSceneCode("BILL_RECOGNIZE");
AiExecutionContext ctx = new AiExecutionContext();
ctx.setProjectId(projectId);
ctx.setProjectName(projectName);
req.setContext(ctx);

// 凡是外部 OCR/上传/业主填报文本，入模前必须包裹防提示词注入边界标签
String safeText = AiPromptGuard.wrapUntrustedData("bill_ocr_text", rawOcrText);
req.setMessages(Collections.singletonList(AiMessage.user(safeText)));

AiStructuredResult<BillExtractDto> result = aiGatewayService.invokeJson(req, BillExtractDto.class);
BillExtractDto dto = result.getData();
// 可返回 result.getLogId() 给前端，供用户在预览确认并写入业务表后回传 score=2（已采纳）
```

#### 示例 2：业务模块向未来智能助手暴露 `AiTool` / `AiContextProvider` SPI

```java
@Component
public class ProjectLoadSummaryTool implements AiTool {

    private final ProjectAccessService projectAccessService;

    public ProjectLoadSummaryTool(ProjectAccessService projectAccessService) {
        this.projectAccessService = projectAccessService;
    }

    @Override
    public String getName() { return "get_project_8760_summary"; }

    @Override
    public String getDescription() { return "读取指定项目的 8760 模拟负荷峰值与年电量概况"; }

    @Override
    public String getParametersSchemaJson() {
        return "{\"type\":\"object\",\"properties\":{\"projectId\":{\"type\":\"integer\"}},\"required\":[\"projectId\"]}";
    }

    @Override
    public AccessMode getAccessMode() { return AccessMode.READ_ONLY; } // 写库操作必须使用 PROPOSE_WRITE

    @Override
    public String getDomain() { return "loadsim"; }

    @Override
    public Object execute(Map<String, Object> arguments, AiExecutionContext context) {
        Long projectId = Long.valueOf(String.valueOf(arguments.get("projectId")));
        // 强制安全规范：在工具内部校验当前登录用户的数据权限范围
        projectAccessService.checkProjectReadable(projectId);
        // ...返回可序列化的摘要 Map
        return Collections.singletonMap("projectId", projectId);
    }
}
```

#### 示例 3：业务前端页面集成 `AiAssistButton` 并上报采纳反馈

```vue
<template>
  <AiAssistButton
    scene-code="RESULT_REPORT"
    label="AI 生成结论草稿"
    :loading="aiRunning"
    @click="handleOpenReportDrawer"
  />
</template>

<script setup>
import { ref } from 'vue'
import AiAssistButton from '@/components/ai/AiAssistButton.vue'
import { useAiStore } from '@/store/aiStore'

const aiStore = useAiStore()
const aiRunning = ref(false)

const handleAdoptResult = async (logId) => {
  // 用户确认将 AI 建议写入业务表后，回传 score = 2 计入“已采纳写入”看板指标
  await aiStore.submitFeedback({
    logId,
    score: 2,
    note: '用户确认采纳并写入项目报告'
  })
}
</script>
```

---

## 七、 管理员与业务使用手册

### 7.1 四步冷启动上线流程

1. **配置网关与策略**：进入 **「AI 智能中心 → 网关与模型」(`/ai/gateway`)**，填入网关 `Base URL`（例如 `http://127.0.0.1:3425/v1` 或企业内网聚合网关地址）、`API Key`、超时与并发上限，点击 **「测试连通性」**；通过后开启全局启用开关并保存。
2. **同步模型与执行探针**：点击 **「从网关同步模型」** 拉取模型列表；按需开启/停用模型并配置 **5 个全局默认模型槽位**；对关键模型点击 **「探针」** 实测 `TEXT`/`REASONING`/`VISION`/`JSON_MODE`/`TOOL_CALL`/`EMBEDDING` 能力与首字延迟。
3. **绑定场景与微调 Prompt**：进入 **「AI 智能中心 → 场景与提示词」(`/ai/scenes`)**，确认目标场景模型健康状态为 `OK`，按需指定主/备降级模型、脱敏覆盖策略与业务指令段 Prompt（锁定 JSON Schema 段落只读保护），保存后开启场景开关。
4. **在线调测台端到端验证**：进入 **「AI 智能中心 → 在线调测台」(`/ai/playground`)**，选择「按业务场景」或「按单个模型」发起对话/识图/深度思考测试，点击 **「查看请求体 JSON」** 核对参数合并结果，并在 **「调用日志与统计」(`/ai/logs`)** 核验耗时、TTFT 与 Token 消耗。

### 7.2 四个管理页面功能说明

| 页面名称与路由 | 核心功能与操作要点 |
| :--- | :--- |
| **网关与模型** (`/ai/gateway`) | 状态横幅（含主密钥变更 `decryptWarning` 告警）→ 网关连接与 5 个默认模型槽位 → 安全治理参数（限流、脱敏开关与 **脱敏预览弹窗**、调试快照开关、日志保留天数）→ 模型目录搜索/筛选/批量启停 → **[AiModelEditDrawer.vue](../ruoyi-frontend/src/views/ai/components/AiModelEditDrawer.vue)** 手工增改模型与锁定能力标签 → **[AiModelProbeDialog.vue](../ruoyi-frontend/src/views/ai/components/AiModelProbeDialog.vue)** 6 项主动探针（支持上传自定义测试图片）→ 一键跳转调测台。 |
| **场景与提示词** (`/ai/scenes`) | 场景列表展示分组（`P0`）、接入状态（待接入/已接入）、模型健康标签与快捷启停开关 → **[AiSceneEditDrawer.vue](../ruoyi-frontend/src/views/ai/components/AiSceneEditDrawer.vue)** 配置主/备降级模型、场景脱敏三态覆写（继承/强制开/强制关）、思考与采样参数覆写、三层参数生效预览（附来源标签）、两段式 Prompt 编辑器（可编辑指令段 + 只读锁定 Schema 段）、恢复默认与 10 版历史快照回滚。 |
| **在线调测台** (`/ai/playground`) | 左侧参数面板（切换「按单个模型」/「按业务场景」、流式/同步开关、深度思考与强度、JSON 模式、温度/最大输出 Token、系统提示词覆盖、**已注册 SPI 工具抽屉**）+ 右侧 `AiChatStreamPanel` 多轮多模态交互区 + 脱敏请求体 JSON 排障抽屉。 |
| **调用日志与统计** (`/ai/logs`) | 7 / 30 / 90 天统计范围切换 → 4 张 KPI 卡片（总调用与成功率、输入/输出/思考 Token 明细、平均 TTFT 与总耗时、已采纳/好评/差评统计）→ 2 张 ECharts 图表（每日调用量与 Token 双轴趋势、Top 8 模型分布）→ 多维筛选日志列表（场景/模型/状态/`traceId`）→ 详情抽屉（含开启 `debug_log_snapshot` 时的脱敏请求/响应快照）→ 手动日志清理。 |

---

## 八、 环境变量、生产部署要点、测试现状与 FAQ

### 8.1 环境变量全表（`loadsim.ai.*`）

| 环境变量 | Spring 配置键 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `LOADSIM_AI_CRYPTO_KEY` | `loadsim.ai.crypto-key` | 空 | **生产强烈推荐**：AES-256-GCM 主密钥种子（经 SHA-256 派生为 32 字节密钥），务必妥善保管并跨重启保持一致 |
| `LOADSIM_AI_SECRET_KEY_PATH` | `loadsim.ai.secret-key-path` | `./data/ai-secret.key` | 未设置 `LOADSIM_AI_CRYPTO_KEY` 时自动生成并持久化的 32 字节密钥文件路径（Linux 自动设 `600` 权限） |
| `LOADSIM_AI_ALLOWED_HOSTS` | `loadsim.ai.allowed-hosts` | 空 | 可选网关主机白名单（逗号分隔，支持通配符如 `*.example.com`）；留空时默认拦截云元数据/链路本地段并放行公网与内网地址 |
| `LOADSIM_AI_MAX_DEBUG_SNAPSHOT_CHARS` | `loadsim.ai.max-debug-snapshot-chars` | `2000` | 开启 `debug_log_snapshot` 时请求/响应脱敏快照最大保留字符数（下限 `200`） |

> **容器持久化强提醒**：在 Docker Compose / K8s 部署时，必须**显式配置 `LOADSIM_AI_CRYPTO_KEY`** 或**持久化挂载 `./data`（或 `LOADSIM_AI_SECRET_KEY_PATH` 所在目录）**；否则容器重建后生成的新密钥将无法解密数据库中已保存的 `api_key_enc` 与 `custom_headers_enc`，导致页面提示 `decryptWarning` 需重新填写密钥。

### 8.2 Nginx SSE 流式代理要求

仓库 [deploy/nginx.conf](../deploy/nginx.conf) 的 HTTP `:80` 配置段已内置如下 AI SSE 无缓冲代理块（必须在通用 `location /api/` 之前匹配）：

```nginx
location ~ ^/api/ai/.*/stream$ {
    proxy_pass               http://backend:8080;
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
```

> **重要提醒**：若您启用了 [deploy/nginx.conf](../deploy/nginx.conf) 底部注释中的 **HTTPS 443 模板**，或使用 **Linux 原生部署的 `/etc/nginx/sites-available/dlmn.conf`**（`proxy_pass` 指向 `http://127.0.0.1:8080`），务必同步复制上述 `location ~ ^/api/ai/.*/stream$` 配置段，否则长思考模型会出现整段卡顿、无法逐字吐出或 300s 断流现象。

### 8.3 自动化测试现状

| 端别 | 测试路径 | 当前状态 | 说明 |
| :--- | :--- | :--- | :--- |
| **前端单元测试** | [aiConfigUtils.test.mjs](../ruoyi-frontend/src/utils/__tests__/aiConfigUtils.test.mjs)（4 项）、[surveyAiUtils.test.mjs](../ruoyi-frontend/src/utils/__tests__/surveyAiUtils.test.mjs)（4 项） | **已实现（8/8 通过）** | 覆盖 SSE 跨分片截断解析、JSON 对象校验、模型能力过滤、健康状态格式化、收资支持格式、Diff 多维筛选与业主补数清单分组格式化。 |
| **后端单元与集成测试** | [AiCoreUnitTests.java](../ruoyi-backend/src/test/java/com/ruoyi/ai/AiCoreUnitTests.java)（7 项）、[AiModuleIntegrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/ai/AiModuleIntegrationTest.java)（1 项全链路）、[SurveyAiUnitTests.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/survey/SurveyAiUnitTests.java)（3 项）、[SurveyAiExtractIntegrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/survey/SurveyAiExtractIntegrationTest.java)（3 项） | **已实现（共 14 项 `@Test`）** | 覆盖 AES-GCM 自动密钥与解密失败降级、SSRF 防护、文本脱敏保留户号、能力推断与三层参数合并（含 `reasoning_effort`）、跨分片 `<think>` 状态机、JSON 清洗、SPI 注册与限流、Mock Magpie 全链路 SSE/降级、多模态文档预处理、收资单位换算/双层矛盾/IDOR 与 403 权限拦截、存量升级保字段及 HTTP 502 推理耗尽自动扩容关思考重试（运行需 JDK 21 与有效 License）。 |

### 8.4 运维常见故障排查 FAQ

| 现象 / 报错 | 根因分析 | 排查与解决方法 |
| :--- | :--- | :--- |
| **管理页顶部显示 `decryptWarning` 且调用失败** | 容器重建或环境变量变更导致主密钥与 `api_key_enc` 不匹配 | 检查 `LOADSIM_AI_CRYPTO_KEY` 或 `./data/ai-secret.key` 是否一致；若密钥已丢失，在「网关与模型」重新填写并保存 `API Key`（及模型自定义头）即可恢复。 |
| **在线调测台整段卡顿数秒后一次性弹出，非逐字流式** | Nginx 反向代理开启了缓冲或缺少 `X-Accel-Buffering: no` | 核对 Nginx 配置中是否存在 `location ~ ^/api/ai/.*/stream$` 且配置了 `proxy_buffering off;`、`proxy_cache off;` 与 `Connection "";`，重载 Nginx 后重试。 |
| **模型列表某模型状态变为 `MISSING` 且场景告警** | 上游网关 `/models` 不再返回该 `model_id`，系统执行了软下线保护 | 确认网关侧路由组是否改名/停用；在「场景与提示词」切换绑定到有效 `ACTIVE` 模型，或等网关恢复后重新同步。 |
| **流式回答结束提示 `USAGE_UNKNOWN` / Token 显示为 0** | 部分兼容网关或旧版代理未在流式末尾返回 `usage` 块 | 属正常告警降级，不影响正文输出；如需精确计量，请确认网关已支持 OpenAI `stream_options.include_usage: true`。 |
| **保存网关报错「目标地址被安全策略拦截」或「不在白名单中」** | 触发 `AiUrlValidator` SSRF 防护或 `LOADSIM_AI_ALLOWED_HOSTS` 限制 | 禁止填写 `169.254.*`、`fe80::*`、`0.0.0.0` 或云元数据域名；若启用了主机白名单，将目标域名加入 `LOADSIM_AI_ALLOWED_HOSTS` 后重启后端。 |
| **接口返回 `429 AI_RATE_LIMITED`** | 触发单用户每分钟滑动窗口限流 | 默认每用户 `20` 次/分钟；管理员可在「网关与模型」调高 `rate_limit_per_min` 或设为 `0`（不限）。 |
| **为什么上传的账单照片中手机号/身份证号未被打码？** | 设计边界：`AiDesensitizer` 仅作用于出站文本字段 | 系统不会篡改上传图片的原始像素；高敏感证件/账单识图建议对接私有化内网模型网关。 |
| **探针报 SSL 握手失败或长思考模型探针超时** | 私有网关使用自签证书或网关响应较慢 | 在「网关与模型」开启 `skip_ssl_verify`（仅限可信内网自签场景）；调大 `timeout_seconds`（文本探针内部等待上限为 `min(timeoutSeconds, 45)` 秒）。 |
| **结构化抽取报 HTTP 502 `whole output spent on reasoning`** | 重度思考模型将全部 `maxOutputTokens` 耗费在思考链中导致正文为空，或误绑了不支持 `JSON_MODE` 的模型 | 确保场景绑定了通过 `VISION`+`JSON_MODE` 探针的模型，并在场景覆写中设置 `thinkingEnabled: false` 与 `maxOutputTokens >= 16384`（`invokeJson` 已内置自动关思考+扩容重试兜底）。 |
| **收资抽取时联系人手机号被掩码为 `138****1234`** | 全局默认开启出站文本隐私脱敏 | 前往「AI 智能中心 → 场景与提示词 → 编辑 `SURVEY_EXTRACT`」将「脱敏策略」设为 **「强制关闭」**（仅放开收资场景，不影响其他场景脱敏）。 |
