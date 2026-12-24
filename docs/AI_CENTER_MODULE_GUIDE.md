# AI 智能中心 — 独立模块架构、配置与扩展开发手册

本文档说明独立模块 **「AI 智能中心」（一级菜单 `9000`）** 的架构边界、数据库表结构、Magpie 网关接入与安全配置，以及后续业务页面嵌入 AI 与开发业务智能助手（Agent）的扩展契约。

---

## 一、 模块边界与工程位置

AI 智能中心采用 **“同工程独立顶层模块、严格单向解耦”** 架构：

| 层级 | 独立路径 | 与主系统关系 |
| :--- | :--- | :--- |
| **后端模块** | `ruoyi-backend/src/main/java/com/ruoyi/ai/**` | 顶层包与 `loadsim`、`system` 并列；自带 `AiModuleConfig`（`@MapperScan("com.ruoyi.ai.mapper")` + `@EnableScheduling` + `DelegatingSecurityContext` 线程池）、`AiExceptionHandler` 与 `AiDataInitializer`；**绝不反向依赖 `com.ruoyi.loadsim`** |
| **数据库** | 4 张独立 `ai_*` 表 + [sql/migrate_202612_ai_center.sql](../sql/migrate_202612_ai_center.sql) | 启动器在 `ApplicationReadyEvent` 自动建表并幂等注册菜单 `9000` 与 4 个 P0 默认场景 |
| **前端模块** | `ruoyi-frontend/src/views/ai/**`、`components/ai/**`、`api/ai.js`、`store/aiStore.js`、`router/aiRoutes.js` | `router/index.js` 仅追加 1 行 `...aiRoutes` |
| **Nginx SSE** | [deploy/nginx.conf](../deploy/nginx.conf) | 新增 `location ~ ^/api/ai/.*/stream$` 禁用缓冲并延长超时至 `600s` |

---

## 二、 菜单权限与 4 个子页面

超级管理员（`admin`）自动拥有全部权限；其他角色可在 **「系统管理 → 角色管理」** 按子页面自由勾选（例如仅向测试人员开放「在线调测台」，不授予网关 Key 修改权限）：

| 菜单 ID | 页面名称 | 路由 | 查看/使用权限 | 维护权限 |
| :--- | :--- | :--- | :--- | :--- |
| `9001` | 网关与模型 | `/ai/gateway` | `ai:gateway:view` | `ai:gateway:edit` |
| `9002` | 场景与提示词 | `/ai/scenes` | `ai:scene:view` | `ai:scene:edit` |
| `9003` | 在线调测台 | `/ai/playground` | `ai:playground:use` | — |
| `9004` | 调用日志与统计 | `/ai/logs` | `ai:log:view` | `ai:log:clean` |

---

## 三、 对接 Magpie 网关与运维安全配置

### 3.1 快速上手步骤
1. 重新登录系统以刷新菜单缓存，进入 **「AI 智能中心 → 网关与模型」**。
2. 填写你的 Magpie OpenAI 兼容网关地址（如 `https://你的域名/v1` 或 `http://127.0.0.1:3425/v1`）与网关 Key，点击 **「测试连接」**。
3. 开启 **「全局 AI 总开关」** 并保存，点击 **「一键拉取模型」** 自动同步 `/v1/models` 并推断初始能力标签。
4. 为 **默认文本 / 默认视觉 / 默认思考**（以及可选轻量快速模型）绑定对应模型；对重点模型点击 **「能力探针」** 实测 TTFT、思考、识图、JSON 与工具调用。
5. 进入 **「在线调测台」** 进行多轮对话、粘贴截图与查看实际脱敏请求体 JSON。

### 3.2 环境变量与安全边界

| 环境变量 / 属性 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `LOADSIM_AI_CRYPTO_KEY` (`loadsim.ai.crypto-key`) | 空（自动生成文件） | AES-256-GCM 主密钥，加密 `ai_gateway_config.api_key_enc` 与所有自定义请求头；未配置时首次启动自动生成随机 32 字节密钥文件至 `LOADSIM_AI_SECRET_KEY_PATH`，不耦合 `JWT_SECRET` |
| `LOADSIM_AI_SECRET_KEY_PATH` (`loadsim.ai.secret-key-path`) | `./data/ai-secret.key` | 自动生成主密钥持久化路径（Docker 部署请挂载持久卷，避免容器重建后需重填 Key） |
| `LOADSIM_AI_ALLOWED_HOSTS` (`loadsim.ai.allowed-hosts`) | 空（放行公网+本机/局域网，拦截 `169.254.*`） | 可选网关主机白名单，逗号分隔，支持 `*.example.com` |

> **单实例说明**：单用户每分钟限流（`AiRateLimiter`）与网关配置缓存（`AiConfigService`）默认使用进程内实现，适用于当前单实例部署；若未来升级为多副本集群，可将限流器与配置通知切换为 Redis 实现。
> **图片脱敏说明**：隐私脱敏规则仅作用于出站文本内容，不对上传图片的原始像素进行涂抹。

---

## 四、 后续业务接入与业务智能助手扩展指引

### 4.1 业务页面接入 AI（后端 + 前端各需几行）
- **后端**：注入 `AiGatewayService`：
  - 文本解读/报告：`aiGatewayService.invokeText(req)`（自动处理场景模型路由、主备模型降级、脱敏、限流与日志计量）；
  - 强类型结构化抽取（电费单/收资/路灯/校历）：`aiGatewayService.invokeJson(req, TargetDto.class)`（自动附带系统锁定输出格式、剥离 `<think>` 与 Markdown 围栏、Schema 校验及失败 1 次自动纠错重试）；
  - 流式输出：`aiGatewayService.streamToEmitter(req)`（支持版本化 SSE 与客户端断开即中止上游生成）。
- **前端**：
  - 使用公共积木 `<AiAssistButton scene-code="BILL_RECOGNIZE" label="AI 识别电费单" @click="..." />`，自动联动 `useAiStore()` 在未启用时静默隐藏；
  - 用户确认采纳 AI 结果写入业务表时，调用 `aiStore.submitFeedback({ logId, score: 2 })` 即可在日志看板统计采纳率。

### 4.2 未来业务智能助手（Agent）插件扩展（SPI 依赖倒置）
- **注册只读/提案业务工具**：任意业务模块（如 `com.ruoyi.loadsim.pvstorage`）在自己包内新增 `@Component implements com.ruoyi.ai.spi.AiTool`，内部通过 `ProjectAccessService` 校验当前登录用户单子项目级 `data_scope` 权限（异步/流式线程已自动透传 `SecurityContext`）。写操作必须声明 `AccessMode.PROPOSE_WRITE`，仅返回预览提案，由前端 diff 确认后调用原业务写接口。
- **注册项目上下文提供器**：实现 `com.ruoyi.ai.spi.AiContextProvider` 即可在唤起助手时自动注入项目摘要。
- **复用流式前端组件**：未来全局智能助手侧边抽屉可直接复用 `src/components/ai/AiChatStreamPanel.vue` 与版本化 `AiStreamEvent`（已预留 `tool_start`/`tool_end`/`citation`/`proposal` 事件与插槽），且通过 `ai_call_log.trace_id` / `session_id` / `parent_call_id` 串联整条 Agent 调用链（长期用户聊天记录应单建 `ai_chat_session` / `ai_chat_message` 表，不与短期日志表混用）。
