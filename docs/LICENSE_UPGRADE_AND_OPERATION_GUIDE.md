# RuoYi-LoadSim 授权体系升级与运维操作指南（6 模块 / 零重启热更新 / 暗水印）

> **适用对象**：平台研发、交付工程师、现场运维与测试验收人员  
> **适用版本**：RuoYi-LoadSim 3.8.8（Java 21 + Spring Boot 3.5.16 + Vue 3 + Python `pv-calc-service` + ProGuard 7.6.1）  
> **关联文档**：面向客户的部署手册见 [LICENSE_DEPLOYMENT_AND_USAGE.md](./LICENSE_DEPLOYMENT_AND_USAGE.md)

---

## 1. 升级背景与改造范围

本次授权体系升级围绕业务模块扩展、零停机续期运维、流式接口兼容以及导出报表溯源四大目标展开，主要变更如下：

| 维度 | 升级前 | 升级后 |
|---|---|---|
| **技术栈基线** | Spring Boot 2.7.18 | **Java 21 + Spring Boot 3.5.16 + Vue 3 + Python `pv-calc-service` + ProGuard 7.6.1** |
| **商业模块粒度** | 4 大模块（`loadsim`、`pvstorage`、`rooftop`、`pvestimate`） | **6 大模块**（新增 `retrofit` 改造模块、`ai` 智能模块） |
| **授权更新方式** | 手工替换 `license.lic` 后重启后端服务 | **Java + Python 双端零重启热更新**（支持管理员界面上传 `.lic`/`.txt` 或粘贴证书文本，原子落盘并刷新防回拨水位） |
| **前端授权交互** | 仅顶部临期/宽限期横幅 | 新增**「系统授权信息」弹窗**（3 处入口），所有用户可查档案与模块矩阵，管理员可复制指纹并在线续期 |
| **SSE 授权拦截** | `Accept: text/event-stream` 下触发异常易转为 HTTP 406 | 显式返回 `MediaType.APPLICATION_JSON`（HTTP 200，`code: 403`，`[授权受限 L005]`） |
| **报表溯源暗水印** | 3 处 Excel（3 项属性） | **全站 10 处导出报表**（9 处 Excel + 1 处 PDF），统一写入 **4 项自定义溯源属性** |
| **容器挂载策略** | `backend` 与 `pv-calc-service` 均为只读挂载 `:ro` | `backend` 改为读写挂载 `./license:/app/license`；`pv-calc-service` 保持 `:ro` |

---

## 2. 6 大商业模块授权矩阵与路由 / 算法 / 前端对照

系统采用「模块码（全小写）」作为统一授权契约，路由拦截器、核心算法门禁与前端展示保持严格一致：

| 序号 | 模块码 (`feature`) | 模块名称 | 覆盖业务功能与受控接口前缀 | 核心算法内核动态门禁 | 未授权时前端/接口行为 |
|---:|---|---|---|---|---|
| 1 | `loadsim` | 电力负荷中心 | 8760 小时时序模拟、日/月模拟、精度验证与负荷总表导出：<br>`/api/loadsim/simulate/**` | `TimeSeriesKernelImpl` 门禁：`() -> requireFeature("loadsim")` | 接口返回 `{ code: 403, msg: "[授权受限 L005] ..." }`；授权弹窗标记「未授权」 |
| 2 | `pvstorage` | 光储荷联合测算 | 光储荷 8760 联合测算、热泵策略与电费测算、项目树级统计汇总与总表导出：<br>`/api/pv-storage/**`<br>`/api/loadsim/dataset/heatpump-strategy/**`<br>`/api/loadsim/project/tree-summary/**` | `PvEssKernelImpl` 门禁：`() -> requireFeature("pvstorage")` | 同上；光储/热泵/树汇总整体受限 |
| 3 | `rooftop` | 混凝土屋面光伏 | 混凝土屋面光伏容量 6 步评估与 1:1 CAD 排布：<br>`/api/pv/rooftop-capacity/**` | `RooftopKernelImpl` 门禁：`() -> requireFeature("rooftop")` | 同上；屋面容量评估流程整体受限 |
| 4 | `pvestimate` | 光伏发电量仿真 | 光伏发电量 8760h 物理仿真与气象网格：<br>`/api/pv/estimate/**`<br>`/api/pv/weather-grids/**`<br>Python `/api/v1/pv/simulate` | Python `LicenseGuard.verify_request("pvestimate")` 动态校验 | Java 侧与 Python 微服务侧均返回 403 `[授权受限 L005]` |
| 5 | `retrofit`（新增） | 节能改造模块 | 供暖设计热负荷计算：`/api/loadsim/heat-load/**`<br>市政路灯普查与地图台账：`/api/loadsim/streetlight/**`<br>路灯微信扫码免登录分享采集页：`/api/public/streetlight-share/**` | 路由级拦截（`LicenseInterceptor`） | 含免登录路灯分享页在内的改造接口统一返回 `[授权受限 L005]` |
| 6 | `ai`（新增） | AI 智能能力中心 | AI 智能能力中心（网关/模型/场景/SSE 流式调测/调用日志/运行时配置）：`/api/ai/**`<br>项目收资 AI 智能抽取/核验/采纳：`/api/loadsim/survey/ai/**` | 路由级拦截（`LicenseInterceptor`）+ SSE JSON 异常适配 | 普通与 SSE 流式接口均返回 HTTP 200 JSON `{ code: 403, msg: "[授权受限 L005] ..." }`；前端 `aiStore` 按授权状态动态加载 |

### 2.1 基础共用接口（不受 `retrofit` / `ai` 拦截）

以下基础共用路径保持放行，确保客户未购买 `retrofit` 或 `ai` 模块时，仍可正常登录、查看/续期授权、开展基础收资与气象参数运维：

- `/api/license/**`（显式白名单，仍受 JWT 登录认证及管理员角色控制）
- `/api/auth/**`（显式白名单）
- `/api/public/survey-share/**`（显式白名单，项目收资免登录分享页）
- `/api/loadsim/survey/**`（基础项目收资接口，不含更细粒度的 `/api/loadsim/survey/ai/**`）
- `/api/ops/weather-param/**`（基础气象参数运维接口）

> **注意**：`/api/public/streetlight-share/**` 已从 `LicenseInterceptor` 顶部放行白名单移除，纳入 `retrofit` 模块受控规则；未授权 `retrofit` 时路灯扫码分享页亦会被拦截。

---

## 3. 零重启热更新架构（Java + Python 双端）

### 3.1 Java 内核热更新设计（`loadsim-core`）

`CoreRuntime` 接口新增两个方法并保留全部既有签名：

- `LicenseStatus reloadFromBytes(byte[] rawLicenseBytes)`：校验并原子热更新当前运行态与磁盘证书文件。
- `boolean isLicenseFileWritable()`：检测 `licensePath` 所在目录及文件本身是否可写（用于前端提前提示只读挂载）。

`CoreRuntimeImpl` 核心实现要点：

1. **不可变快照与并发串行化**：采用 `AtomicReference<ActiveState>` 存储运行态快照（读取无锁、切换原子），热更新入口通过 `reloadLock` 互斥串行，避免并发上传导致文件或状态交错。
2. **三大内核常驻 + 动态门禁**：`TimeSeriesKernelImpl`、`PvEssKernelImpl`、`RooftopKernelImpl` 在启动时均完成实例化，并注入动态回调 `() -> requireFeature("<module>")`。每次执行核心算法前都会读取最新 `stateRef.get()` 执行有效时间与模块权限校验，因此续期增购模块后无需重启即可立即解锁算法能力，模块被回收时亦即时生效。
3. **严格 5 步事务化更新流程**：
   - **Step 1 大小与路径预检**：校验字节非空且 `<= 64KB`（`MAX_LICENSE_BYTES = 65536`），否则抛 `L002`；校验 `licensePath != null`，否则抛 `L001`。
   - **Step 2 纯内存全量验签**：调用 `LicenseVerifier.verifyRawContent(raw, current.stateStore, expectedCoreMajor, false)`，完整执行 4 段格式、签名、版本、主版本号、必填字段、指纹（`HOST`/`NONE`）、有效期/宽限期及防回拨校验；`persistState=false` 确保**校验失败时绝不改动磁盘文件与当前运行态**。
   - **Step 3 原子落盘与备份**：自动确保父目录存在 -> 写入同目录临时文件 `<filename>.tmp` -> 若原文件存在则尽力复制备份为 `<filename>.bak` -> `Files.move(tmp, licensePath, ATOMIC_MOVE, REPLACE_EXISTING)`（若底层文件系统不支持原子移动则降级为 `REPLACE_EXISTING`）。落盘失败时清理 `.tmp` 并抛 `L001`。
   - **Step 4 强制刷新防回拨高水位**：调用 `stateStore.recordIfDue(licenseId, effectiveNowMillis, true)` 将最新时间戳以 HMAC 保护方式强制写入 `license.state`。
   - **Step 5 原子切换运行态**：执行 `stateRef.set(ActiveState.from(verified))` 并记录 INFO 日志，返回最新 `LicenseStatus`。

> **兼容性提示**：`CoreRuntimeImpl` 完整保留原有 8 参数包内构造器，以兼容历史单元测试通过反射构造受限运行态的场景；当 `clock == null` 时，`requireFeature` 跳过时间校验仅检查模块集合。

### 3.2 Python 微服务热重载设计（`pv-calc-service`）

`pv-calc-service/app/license_guard.py` 内的 `LicenseGuard` 会在每次请求调用 `verify_request("pvestimate")` 时检查 `license.lic` 的 `st_mtime_ns` 与 `st_size`：

- 文件元数据未变化时直接命中内存缓存，零额外验签开销；
- 当 Java 后端完成原子替换或运维人员手工覆盖 `license.lic` 后，共享挂载目录（如 Docker 同源 `./license`）下的文件 `st_mtime_ns` / `st_size` 发生变化，Python 服务将在**下一次请求**自动重读并重新验签生效，无需重启容器或进程。

### 3.3 零重启热更新时序图

```mermaid
sequenceDiagram
    actor Admin as "管理员 (Browser)"
    participant UI as "LicenseInfoDialog.vue"
    participant API as "LicenseController"
    participant Core as "CoreRuntimeImpl (Java)"
    participant FS as "license.lic / .tmp / .bak / license.state"
    participant Py as "pv-calc-service (Python)"

    Admin->>UI: "上传 .lic/.txt 或粘贴文本"
    UI->>API: "POST /api/license/upload 或 /renew-text"
    API->>API: "校验 admin 角色 + @Log 审计(不记录请求体) + 大小/扩展名"
    API->>Core: "reloadFromBytes(bytes)"
    Core->>Core: "加 reloadLock -> 校验 <=64KB -> 纯内存全量验签 (persistState=false)"
    alt 验签或有效期/指纹失败
        Core-->>API: "抛出 LicenseException (L002/L003/L004/L006)"
        API-->>UI: "HTTP 200 JSON { code: 403, msg: '[授权受限 L00x] ...' }"
        Note over Core,FS: "不修改磁盘文件，不切换运行态"
    else 验签通过
        Core->>FS: "写入 .tmp -> 备份原文件为 .bak -> ATOMIC_MOVE 替换 license.lic"
        Core->>FS: "强制刷新 license.state (HMAC 高水位)"
        Core->>Core: "stateRef.set(newActiveState) 原子切换"
        Core-->>API: "返回最新 LicenseStatus"
        API-->>UI: "HTTP 200 JSON (含最新 6 模块矩阵)"
        UI->>UI: "更新顶部横幅并执行 aiStore.reset() + ensureLoaded(true)"
    end
    Note over FS,Py: "下一次光伏仿真请求触发"
    Py->>FS: "stat(license.lic) 检测 mtime_ns / size 变化"
    Py->>Py: "自动重读并验签，热重载生效"
```

### 3.4 SSE 流式接口授权拦截兼容性说明

在 Spring MVC 中，当客户端请求 `/api/ai/playground/chat/stream` 并携带 `Accept: text/event-stream` 请求头时，若异常处理器直接返回 `AjaxResult` 对象，内容协商可能无法将其序列化为 `text/event-stream` 而抛出 `HttpMediaTypeNotAcceptableException`（HTTP 406），导致前端无法拿到清晰的授权错误提示。

升级后的 `CorsAndExceptionConfig.handleLicenseException(LicenseException e)` 改为返回显式指定 `MediaType.APPLICATION_JSON` 的 `ResponseEntity<AjaxResult>`：

- HTTP 状态码：保持 `200`（兼容现有前端拦截器与集成测试契约）；
- 响应头：`Content-Type: application/json`；
- 响应体：`{ "code": 403, "msg": "[授权受限 L005] 当前授权未包含「ai」模块权限，请联系厂商增购" }`。

---

## 4. API 契约与权限安全说明

所有 `/api/license/**` 接口均位于 JWT 登录认证保护范围内（未登录返回 401）。

| 接口 | 方法 | 权限要求 | 请求体 / 参数限制 | 审计日志 |
|---|---|---|---|---|
| `/api/license/status` | `GET` | 任意已登录用户 | 无 | - |
| `/api/license/upload` | `POST` | `@PreAuthorize("@ss.hasRole('admin')")` | `multipart/form-data`，字段 `file`；非空、`<= 64KB`、扩展名 `.lic`/`.txt`（忽略大小写） | `@Log(title = "系统授权在线续期", businessType = BusinessType.UPDATE, isSaveRequestData = false)` |
| `/api/license/renew-text` | `POST` | `@PreAuthorize("@ss.hasRole('admin')")` | JSON `{ "content": "<证书文本>" }`；去首尾空白后非空、UTF-8 `<= 64KB` | `@Log(title = "系统授权文本续期", businessType = BusinessType.UPDATE, isSaveRequestData = false)` |

### 4.1 `GET /api/license/status` 返回结构

保留原 `LicenseStatus` 全部 15 个顶层字段，并新增字段：

- **原有 15 个顶层字段**：`licenseId`、`deliveryId`、`customer`、`customerCode`、`kid`、`features`、`issuedAt`、`notBefore`、`expireAt`、`graceDays`、`remainingDays`、`inGrace`、`graceRemainingDays`、`bindMode`、`coreMajor`。
- **新增字段（所有登录用户可见）**：
  - `modules`：按固定顺序（`loadsim`、`pvstorage`、`rooftop`、`pvestimate`、`retrofit`、`ai`）返回的数组，每项含 `{ code, name, description, authorized }`。
  - `canManage`：布尔值，标识当前用户是否拥有 `admin` 角色。
- **管理员专属字段（仅 `canManage == true` 时返回）**：
  - `fingerprints`：`{ fp1, fp2 }`（本机硬件指纹，普通用户响应中**绝不包含**）。
  - `onlineRenewSupported`：布尔值（来自 `coreRuntime.isLicenseFileWritable()`，指示当前证书文件与目录是否支持在线落盘）。

### 4.2 安全控制要点

1. **审计脱敏**：上传与文本续期均配置 `isSaveRequestData = false`，避免将完整证书内容写入操作日志表。
2. **输入校验与失败无副作用**：非 `.lic`/`.txt` 文件或超 64KB 载荷在进入核心内核前即返回 `400`；验签失败时由 `LicenseException` 直接交由全局异常处理器返回 `[授权受限 L00x]`，磁盘与运行态保持不变。
3. **前后端双重权限边界**：前端基于 `detail.canManage && authStore.hasRole('admin')` 控制管理员区域渲染；后端通过 Spring Security `@PreAuthorize` 强制拦截非管理员调用。

---

## 5. 前端「系统授权信息」查看与管理员在线续期指南

组件位置：`ruoyi-frontend/src/components/LicenseInfoDialog.vue`

### 5.1 三个入口

1. **右上角用户下拉菜单**：点击「系统授权信息」。
2. **沉浸式首页抽屉用户操作栏**：点击「授权」。
3. **顶部临期 / 宽限期预警横幅**：点击横幅内的「查看 / 续期」按钮。

### 5.2 页面能力说明

- **顶部状态卡**：正常有效（绿色）、到期前 30 天临期（橙黄色）、宽限期（红色），展示剩余天数大字标牌。
- **授权档案详情**：展示授权企业、客户编码、授权编号、交付溯源码、生效日期、到期日期、宽限期、绑定模式（`HOST`=硬件绑定 / `NONE`=不限主机）、签名密钥版本与内核主版本。
- **6 大商业模块矩阵**：以卡片网格展示全部 6 个模块的名称、模块码、业务说明及「已授权」/「未授权」状态（未授权卡片柔和置灰）。
- **管理员专属操作区**：
  1. **本机指纹采集**：展示 `fp1`、`fp2`，支持「一键复制指纹申报信息」（兼容剪贴板 API 与降级复制）。
  2. **在线续期 / 模块升级（双 Tab）**：
     - **上传 `.lic` 文件**：支持拖拽/选择 `.lic` 或 `.txt`（`<= 64KB`），点击「验证并立即激活」；
     - **粘贴证书文本**：粘贴厂商签发的完整授权文本（`<= 64KB`），点击「验证并立即激活」。
  3. **即时状态同步**：续期成功后弹窗立即刷新最新模块矩阵与到期日，同步更新顶部预警横幅，并自动调用 `aiStore.reset()` 与 `aiStore.ensureLoaded(true)`，无需手工刷新浏览器页面。

### 5.3 只读挂载提示与排查

当管理员在弹窗内看到 **「当前证书文件或目录为只读挂载（如 Docker `:ro`），无法在线落盘」** 告警提示时（即 `onlineRenewSupported === false`），按以下顺序排查：

1. **Docker Compose 部署**：检查 `deploy/docker-compose.yml` 中 `backend.volumes` 是否误配为 `./license:/app/license:ro`；应改为可写挂载 `./license:/app/license`，并确认宿主机 `./license` 目录对容器运行用户可写，修改后执行 `docker compose up -d backend`。
2. **Linux 原生部署**：检查后端进程运行账号对 `LOADSIM_LICENSE_PATH` 文件及其父目录（默认 `/etc/loadsim`）是否具有读写与创建临时文件权限（在线热更新需要同目录写 `.tmp` 和 `.bak` 并执行原子移动）。
   ```bash
   # 示例：假设后端运行账号为 loadsim
   sudo chown -R loadsim:loadsim /etc/loadsim
   sudo chmod 750 /etc/loadsim
   sudo chmod 640 /etc/loadsim/license.lic
   ```
3. **只读文件系统或受控合规环境**：若客户安全策略禁止在线写入证书目录，可保持只读挂载并改用手工替换 `license.lic` 后重启后端服务的方式续期（`pv-calc-service` 仍自动按 `mtime` 热重载）。

---

## 6. 全站 10 处导出报表溯源暗水印清单与核查方法

工具类：`com.ruoyi.license.ExcelWatermarkHelper`，统一支持 `SXSSFWorkbook`、`XSSFWorkbook`、`Workbook` 以及 PDFBox `PDDocument`（`applyPdf`）。

### 6.1 写入的 4 项自定义溯源属性

| 属性键 | 来源字段 | 缺失兜底说明 |
|---|---|---|
| `LoadSim-LicensedTo` | `status.getCustomer()` | 为空时跳过 |
| `LoadSim-LicenseId` | `status.getLicenseId()` | 为空时跳过 |
| `LoadSim-DeliveryId` | `status.getDeliveryId()` | 缺省回退 `DeliveryManifest.DELIVERY_ID` |
| `LoadSim-CustomerCode` | `status.getCustomerCode()` | 为空时跳过 |

> **单测安全性**：`ExcelWatermarkHelper` 支持传入 `runtime == null`（内部回退 `LoadSimCore.currentRuntime()`），并在未初始化或写入异常时以 `log.debug` 静默跳过，不阻断纯单元测试执行。

### 6.2 全站 10 处导出报表完整清单

| 序号 | 状态 | 业务模块 | 服务类与导出方法 | 对象类型 | 关联导出接口 |
|---:|---|---|---|---|---|
| 1 | 原有 | `loadsim` | `LoadSimulationService.exportExcelBytes` | `SXSSFWorkbook` | `GET /api/loadsim/simulate/export/excel` |
| 2 | 原有 | `pvstorage` | `PvEss8760EngineService.exportExcel` | `SXSSFWorkbook` | `GET/POST /api/pv-storage/export-excel` |
| 3 | 原有 | `pvstorage` | `ProjectTreeSummaryService.exportTreeSummaryExcel` | `SXSSFWorkbook` | `GET/POST /api/loadsim/project/tree-summary/export` |
| 4 | 新增 | `retrofit` | `HeatLoadExcelService.exportLiveFormulaWorkbook` | `XSSFWorkbook` | `GET /api/loadsim/heat-load/export/excel` |
| 5 | 新增 | `retrofit` | `HeatLoadPdfService.generateReportPdf` | `PDDocument` | `POST /api/loadsim/heat-load/export/pdf` |
| 6 | 新增 | `retrofit` | `StreetlightFileAndExportService.exportExcelLedger` | `SXSSFWorkbook` | `GET /api/loadsim/streetlight/export/excel` |
| 7 | 新增 | 基础共用 | `SurveyExcelCsvService.exportSingleExcel` | `XSSFWorkbook` | `GET /api/loadsim/survey/export/excel` |
| 8 | 新增 | 基础共用 | `SurveyExcelCsvService.exportRollupExcel` | `XSSFWorkbook` | `GET /api/loadsim/survey/export/rollup` |
| 9 | 新增 | 系统审计 | `SysAuditLogService.exportLoginLogsExcel` | `Workbook` (`XSSFWorkbook`) | `GET /api/system/loginlog/export` |
| 10 | 新增 | 系统审计 | `SysAuditLogService.exportOperLogsExcel` | `Workbook` (`XSSFWorkbook`) | `GET /api/system/operlog/export` |

### 6.3 Excel / PDF 暗水印核查方法

#### Excel（`.xlsx`）核查

`.xlsx` 本质为 ZIP 压缩包，4 项属性保存在 `docProps/custom.xml` 中：

- **PowerShell**：
  ```powershell
  Add-Type -AssemblyName System.IO.Compression.FileSystem
  $zip = [System.IO.Compression.ZipFile]::OpenRead(".\report.xlsx")
  $entry = $zip.GetEntry("docProps/custom.xml")
  if ($entry) {
    $reader = New-Object System.IO.StreamReader($entry.Open())
    $reader.ReadToEnd()
    $reader.Close()
  }
  $zip.Dispose()
  ```
- **Linux / macOS**：
  ```bash
  unzip -p report.xlsx docProps/custom.xml
  ```
- **WPS / Microsoft Excel 桌面端**：打开文件 ->「文件」->「信息 / 属性」->「自定义」，可直接查看 `LoadSim-LicensedTo`、`LoadSim-LicenseId`、`LoadSim-DeliveryId`、`LoadSim-CustomerCode`。

#### PDF（`.pdf`）核查

4 项属性写入 PDF 文档信息字典（`DocumentInformation` 自定义元数据）：

- **Linux（`poppler-utils`）**：
  ```bash
  pdfinfo report.pdf
  ```
- **Python（`pypdf`）**：
  ```python
  from pypdf import PdfReader
  meta = PdfReader("report.pdf").metadata
  for k in ("/LoadSim-LicensedTo", "/LoadSim-LicenseId", "/LoadSim-DeliveryId", "/LoadSim-CustomerCode"):
      print(k, "=>", meta.get(k))
  ```
- **Adobe Acrobat Reader**：打开文件 ->「文件」->「属性」->「自定义」。

---

## 7. 部署配置变更清单

### 7.1 `deploy/docker-compose.yml`

```yaml
services:
  pv-calc-service:
    volumes:
      - ./license:/app/license:ro            # 保持只读，按 mtime 自动热重载
      - ../pv-calc-service/data/weather:/data/weather:ro

  backend:
    volumes:
      - ./license:/app/license               # 改为读写挂载，支持管理员在线续期
      - ./license-state:/app/license-state   # 防时间回拨高水位状态目录（可写）
      - /etc/machine-id:/etc/machine-id:ro   # 透传宿主机 machine-id（HOST 模式）
```

> **重要**：`backend` 与 `pv-calc-service` 必须挂载**同一个宿主机 `./license` 目录**，这样 Java 后端原子替换 `license.lic` 后，Python 容器可在下次请求直接感知新文件并热重载。

### 7.2 Linux 原生部署（`deploy/deploy-linux.sh` / `systemd`）

- 保持环境变量 `LOADSIM_LICENSE_PATH`（默认 `/etc/loadsim/license.lic`）与 `LOADSIM_LICENSE_STATE_PATH`（默认 `/var/lib/loadsim/license.state`）。
- 启用在线续期时，后端运行账号须对 `LOADSIM_LICENSE_PATH` 及其所在目录拥有写权限（用于生成 `.tmp`/`.bak` 并原子移动）；`pv-calc.service` 仅需读权限。
- `systemd` 单元保持 `RestartPreventExitStatus=78`，确保启动期授权无效时不陷入重启死循环。

---

## 8. 升级回归验收清单

- [ ] **编译与构建**：`loadsim-core`、`ruoyi-backend`（Java 21 + Spring Boot 3.5.16）、`ruoyi-frontend` 及 ProGuard 7.6.1 混淆打包均无错误。
- [ ] **6 模块全量放行**：导入含 6 大模块的 `license.lic` 后，负荷、光储、屋面、光伏仿真、供暖热负荷、路灯普查与分享页、AI 能力中心及收资 AI 抽取均可正常访问。
- [ ] **按模块精确拦截**：
  - [ ] 不含 `retrofit` 时，`/api/loadsim/heat-load/**`、`/api/loadsim/streetlight/**`、`/api/public/streetlight-share/**` 均返回 `[授权受限 L005]`；基础收资 `/api/loadsim/survey/**` 与 `/api/public/survey-share/**`、`/api/ops/weather-param/**` 仍可用。
  - [ ] 不含 `ai` 时，`/api/ai/**` 与 `/api/loadsim/survey/ai/**` 返回 `[授权受限 L005]`。
- [ ] **SSE 拦截兼容性**：不含 `ai` 时，带 `Accept: text/event-stream` 请求 `/api/ai/playground/chat/stream`，确认返回 **HTTP 200**、`Content-Type: application/json`，体为 `{ "code": 403, "msg": "[授权受限 L005] ..." }`，**不得出现 HTTP 406**。
- [ ] **零重启热更新**：
  - [ ] 运行态先导入 4 模块证书，再通过管理员 UI 上传/粘贴 6 模块证书，不重启 Java 与 Python 服务，立即验证 `retrofit`/`ai` 与核心算法均已解锁；
  - [ ] 提交篡改文本、超 64KB 文件或错误扩展名文件，确认被拒绝且原证书文件、高水位与运行态均未被破坏；
  - [ ] 确认目录中生成 `.bak` 备份且无残留 `.tmp` 文件。
- [ ] **权限隔离与审计**：
  - [ ] 普通用户调用 `GET /api/license/status` 不返回 `fingerprints` 与 `onlineRenewSupported`；
  - [ ] 普通用户调用 `/api/license/upload` 与 `/api/license/renew-text` 返回 403 权限不足；
  - [ ] 管理员续期后操作日志记录「系统授权在线续期 / 系统授权文本续期」，且**未记录证书原文**。
- [ ] **只读挂载提示**：将证书目录设为只读后打开管理员弹窗，确认提示 `onlineRenewSupported === false` 只读告警；恢复可写后告警消失。
- [ ] **10 处导出暗水印核查**：逐一导出第 6.2 节全部 9 份 Excel 与 1 份 PDF，校验均包含 `LoadSim-LicensedTo`、`LoadSim-LicenseId`、`LoadSim-DeliveryId`、`LoadSim-CustomerCode` 4 项属性且与当前生效证书一致。
- [ ] **部署核查**：`deploy/docker-compose.yml` 中 `backend` 为 `./license:/app/license`，`pv-calc-service` 为 `./license:/app/license:ro`。
