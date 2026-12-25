# RuoYi-LoadSim 厂商侧 License 签发与双形态出包操作手册

> **密级提示**：本手册仅限厂商内部研发、交付与商务运维人员使用。`tools/` 目录在执行 `release-pack` 出包时会自动排除，**严禁将私钥、签发工具及本手册交付给任何客户**。  
> **技术栈基线**：Java 21 + Spring Boot 3.5.16 + Vue 3 + Python `pv-calc-service` + ProGuard 7.6.1。

---

## 1. 密钥体系与首次初始化（`K2026A`）

### 1.1 生成厂商密钥对（RSA-3072）

项目已构建纯 Java 签发工具 `tools/license-tool/target/license-tool.jar`（无需本机额外安装 `openssl`）：

```powershell
# 编译签发工具（首次或更新工具后执行）
mvn -f tools\license-tool\pom.xml clean package

# 生成新版本密钥对（如轮换时使用 K2027A）
java "-Dfile.encoding=UTF-8" -jar tools\license-tool\target\license-tool.jar keygen `
  --kid K2026A `
  --out-dir tools\license-tool\keys
```

产物说明：
- `tools/license-tool/keys/K2026A_private.pem`：PKCS#8 私钥，**离线双备份（加密 U 盘 + 保险库），绝不入 Git、绝不交付**。
- `tools/license-tool/keys/K2026A_public.pem`：X.509 公钥。

> **私钥丢失后果**：存量客户的代码/Jar 内仅信任旧公钥，私钥永久丢失后无法为存量客户续签，只能升级代码重新交付含新公钥的版本。  
> **私钥泄露响应**：立即生成新 `kid`（如 `K2027A`），重新运行 `gen-pub-holder` 更新并发布新版本，作废旧 `kid`。

### 1.2 同步内置公钥到 Java 内核与 Python 微服务

```powershell
java "-Dfile.encoding=UTF-8" -jar tools\license-tool\target\license-tool.jar gen-pub-holder `
  --kid K2026A `
  --pub tools\license-tool\keys\K2026A_public.pem `
  --java-out loadsim-core\src\main\java\com\ruoyi\core\internal\lic\PublicKeyRing.java `
  --py-out pv-calc-service\app\license_keys.py
```

该命令会自动生成：
- Java 侧 `PublicKeyRing.java`（4 段非连续异或分片 + DER SHA-256 自检，防止十六进制编辑器直接替换 Jar 内 PEM 公钥串）；
- Python 侧 `license_keys.py`（纯标准库 RSA `(n, e)` 参数，无需第三方加密库）。

---

## 2. 为客户签发 / 验签 / 查看 License（6 大模块）

自本次升级起，`license-tool.jar` 的 `issue` 默认 `--features` 已升级为 6 大标准模块码（全小写）：

| 模块码 | 业务范围 |
|---|---|
| `loadsim` | 电力负荷中心 8760h 时序模拟与精度验证 |
| `pvstorage` | 光储荷 8760 联合测算、热泵策略与电费测算、项目树汇总 |
| `rooftop` | 混凝土屋面光伏容量 6 步评估 |
| `pvestimate` | 光伏发电量 8760h 物理仿真与气象网格（Java + Python） |
| `retrofit` | 供暖设计热负荷计算 + 市政路灯普查与台账 + 路灯微信扫码免登录分享采集页 |
| `ai` | AI 智能能力中心（含 SSE 流式调测）+ 项目收资 AI 智能抽取/核验/采纳 |

> 基础项目收资（`/api/loadsim/survey/**`，不含 `/ai/**`）、收资免登录分享页与气象参数运维不受 `retrofit` / `ai` 拦截。

### 2.1 全量 6 模块正式 License 签发（推荐 `HOST` 模式）

1. 让客户运行 `java -jar ruoyi-loadsim-backend.jar --loadsim.print-fingerprint`（或在已上线系统管理员弹窗一键复制）并提供 `fp1`、`fp2`。
2. 签发 4 段式证书（`LOADSIM-LIC-1.<kid>.<payload>.<sig>`）：

```powershell
java "-Dfile.encoding=UTF-8" -jar tools\license-tool\target\license-tool.jar issue `
  --kid K2026A `
  --customer "内蒙古某能源科技有限公司" `
  --customer-code "NMG-001" `
  --delivery-id "DLV-NMG001-20261224" `
  --features "loadsim,pvstorage,rooftop,pvestimate,retrofit,ai" `
  --not-before "2026-12-24" `
  --expire "2027-12-24" `
  --grace 15 `
  --bind HOST `
  --fp1 "sha256:..." `
  --fp2 "sha256:..." `
  --core-major 1 `
  --key tools\license-tool\keys\K2026A_private.pem `
  --out .\out\NMG001_license.lic
```

### 2.2 按合同裁剪 `retrofit` / `ai` 模块签发示例

根据客户采购清单精确指定 `--features`（支持增购后重签，客户管理员在前端在线零重启导入即可立即解锁）：

- **示例 A：标准 4 模块（未购买 `retrofit` 与 `ai`）**
  ```powershell
  java "-Dfile.encoding=UTF-8" -jar tools\license-tool\target\license-tool.jar issue `
    --kid K2026A `
    --customer "某标准版客户" `
    --customer-code "STD-002" `
    --delivery-id "DLV-STD002-20261224" `
    --features "loadsim,pvstorage,rooftop,pvestimate" `
    --expire "2027-12-24" `
    --grace 15 `
    --bind HOST `
    --fp1 "sha256:..." `
    --fp2 "sha256:..." `
    --core-major 1 `
    --key tools\license-tool\keys\K2026A_private.pem `
    --out .\out\STD002_no_retrofit_ai.lic
  ```
- **示例 B：含改造模块 `retrofit`，不含 `ai`**
  ```powershell
  java "-Dfile.encoding=UTF-8" -jar tools\license-tool\target\license-tool.jar issue `
    --kid K2026A `
    --customer "某市政节能改造客户" `
    --customer-code "RET-003" `
    --delivery-id "DLV-RET003-20261224" `
    --features "loadsim,pvstorage,rooftop,pvestimate,retrofit" `
    --expire "2027-12-24" `
    --grace 15 `
    --bind HOST `
    --fp1 "sha256:..." `
    --fp2 "sha256:..." `
    --core-major 1 `
    --key tools\license-tool\keys\K2026A_private.pem `
    --out .\out\RET003_with_retrofit.lic
  ```
- **示例 C：含 `ai` 智能能力，不含 `retrofit` 改造模块**
  ```powershell
  java "-Dfile.encoding=UTF-8" -jar tools\license-tool\target\license-tool.jar issue `
    --kid K2026A `
    --customer "某光储 AI 示范客户" `
    --customer-code "AI-004" `
    --delivery-id "DLV-AI004-20261224" `
    --features "loadsim,pvstorage,rooftop,pvestimate,ai" `
    --expire "2027-12-24" `
    --grace 15 `
    --bind HOST `
    --fp1 "sha256:..." `
    --fp2 "sha256:..." `
    --core-major 1 `
    --key tools\license-tool\keys\K2026A_private.pem `
    --out .\out\AI004_with_ai.lic
  ```

### 2.3 签发不绑机器的弹性云 / 测试 License（`NONE` 模式）

```powershell
java "-Dfile.encoding=UTF-8" -jar tools\license-tool\target\license-tool.jar issue `
  --kid K2026A `
  --customer "某云原生测试客户" `
  --customer-code "CLOUD-001" `
  --delivery-id "DLV-CLOUD001-20261224" `
  --features "loadsim,pvstorage,rooftop,pvestimate,retrofit,ai" `
  --expire "2027-06-30" `
  --grace 15 `
  --bind NONE `
  --core-major 1 `
  --key tools\license-tool\keys\K2026A_private.pem `
  --out .\out\CLOUD001_license.lic
```

### 2.4 验签与查看内容

```powershell
# 用公钥自检签发出的证书是否有效
java "-Dfile.encoding=UTF-8" -jar tools\license-tool\target\license-tool.jar verify `
  --in .\out\NMG001_license.lic `
  --pub tools\license-tool\keys\K2026A_public.pem

# 解码查看载荷明细
java "-Dfile.encoding=UTF-8" -jar tools\license-tool\target\license-tool.jar inspect `
  --in .\out\NMG001_license.lic
```

> **台账登记建议**：每次签发请记录 `licenseId`、`deliveryId`、`customer`、`customerCode`、`features`、`expireAt`、`fp1`/`fp2` 与经办人，配合全站 Excel / PDF 四属性暗水印完成泄密溯源。

---

## 3. 一键双形态安全出包（`release-pack`）

严禁手工复制项目目录交付！统一使用 `release-pack` 脚本，自动剔除 `.git/`、`backups/`、`deploy/DEPLOY_PROD.md`、`tools/`、密钥、临时证书等敏感资产，并自动注入唯一 `deliveryId` 且完成编译自检。

### 3.1 形态 B（业务源码 + 核心混淆 Jar，商业项目默认推荐）

- Windows PowerShell：
  ```powershell
  .\tools\release-pack.ps1 -Mode jar -Customer NMG001 -DeliveryId DLV-NMG001-20261224
  ```
- Linux / macOS：
  ```bash
  ./tools/release-pack.sh --mode jar --customer NMG001 --delivery-id DLV-NMG001-20261224
  ```

产出物位于 `tools/release-out/`：
- `ruoyi-loadsim-NMG001-jar-<时间戳>.zip`（或 `.tar.gz`）：可直接发给客户；内含 `ruoyi-backend/local-repo/com/ruoyi/loadsim-core/1.0.0/loadsim-core-1.0.0.jar`（已由 ProGuard 7.6.1 混淆），已彻底删除 `loadsim-core/` 源码与根 `pom.xml`。
- `ruoyi-loadsim-NMG001-jar-<时间戳>_proguard_map.txt`：**厂商私有归档**，切勿发给客户，用于反查客户线上混淆堆栈。

### 3.2 形态 A（100% 全源码交付，政企/电网强制全源码验收场景）

- Windows PowerShell：
  ```powershell
  .\tools\release-pack.ps1 -Mode source -Customer SGCC01 -DeliveryId DLV-SGCC01-20261224
  ```
- Linux / macOS：
  ```bash
  ./tools/release-pack.sh --mode source --customer SGCC01 --delivery-id DLV-SGCC01-20261224
  ```

脚本会自动剥离 `loadsim-core/pom.xml` 中的混淆插件配置，将 `deploy/Dockerfile.backend` 与 `deploy/docker-compose.yml` 切换为根目录多模块构建模式并验证编译通过。

---

## 4. 导出报表四属性暗水印溯源查验指南

平台现已对全站 **10 处导出报表**统一通过 `ExcelWatermarkHelper` 注入 **4 项自定义溯源属性**（Excel 写入 OOXML `docProps/custom.xml`，PDF 写入 `DocumentInformation` 自定义元数据）：

| 属性键 | 含义 | 对应签发台账字段 |
|---|---|---|
| `LoadSim-LicensedTo` | 授权企业名称 | `customer` |
| `LoadSim-LicenseId` | 唯一授权编号 | `licenseId` |
| `LoadSim-DeliveryId` | 交付溯源码 | `deliveryId`（缺省回退构建期 `DeliveryManifest.DELIVERY_ID`） |
| `LoadSim-CustomerCode` | 客户编码 | `customerCode` |

### 4.1 覆盖的 10 处导出报表清单

1. **原有 3 处（Excel）**：负荷 8760 模拟总表（`LoadSimulationService.exportExcelBytes`）、光储荷 8760 联合测算表（`PvEss8760EngineService.exportExcel`）、项目树级统计汇总表（`ProjectTreeSummaryService.exportTreeSummaryExcel`）。
2. **本次新增 7 处（6 处 Excel + 1 处 PDF）**：
   - 供暖设计热负荷公式工作簿（`HeatLoadExcelService.exportLiveFormulaWorkbook`，Excel）
   - 供暖设计热负荷计算报告（`HeatLoadPdfService.generateReportPdf`，PDF）
   - 市政路灯普查台账（`StreetlightFileAndExportService.exportExcelLedger`，Excel）
   - 项目收资单项目导出（`SurveyExcelCsvService.exportSingleExcel`，Excel）
   - 项目收资总览汇总导出（`SurveyExcelCsvService.exportRollupExcel`，Excel）
   - 登录日志导出（`SysAuditLogService.exportLoginLogsExcel`，Excel）
   - 操作日志导出（`SysAuditLogService.exportOperLogsExcel`，Excel）

### 4.2 提取与比对步骤

#### Excel（`.xlsx`）提取

- **Windows PowerShell**：
  ```powershell
  Add-Type -AssemblyName System.IO.Compression.FileSystem
  $zip = [System.IO.Compression.ZipFile]::OpenRead(".\suspected.xlsx")
  $entry = $zip.GetEntry("docProps/custom.xml")
  if ($entry) {
    $sr = New-Object System.IO.StreamReader($entry.Open())
    $sr.ReadToEnd()
    $sr.Close()
  } else {
    Write-Warning "未找到 docProps/custom.xml（可能被二次另存擦除）"
  }
  $zip.Dispose()
  ```
- **Linux / macOS**：
  ```bash
  unzip -p suspected.xlsx docProps/custom.xml
  ```

#### PDF（`.pdf`）提取

- **Python（`pypdf`）**：
  ```python
  from pypdf import PdfReader
  info = PdfReader("suspected.pdf").metadata
  for k in ("/LoadSim-LicensedTo", "/LoadSim-LicenseId", "/LoadSim-DeliveryId", "/LoadSim-CustomerCode"):
      print(k, "=", info.get(k))
  ```
- **Linux（`poppler-utils`）**：
  ```bash
  pdfinfo suspected.pdf | grep -i LoadSim
  ```

#### 溯源核验动作

1. 根据提取到的 `LoadSim-LicenseId`、`LoadSim-DeliveryId`、`LoadSim-CustomerCode` 与厂商签发台账交叉比对，锁定对应客户与交付批次。
2. 必要时对交付包中 `DeliveryManifest.DELIVERY_ID` 与证书 `deliveryId` 做一致性复核。
3. 导出件若经第三方工具重新打印/另存可能丢失元数据，建议结合原始文件哈希与业务日志时间段综合研判。

---

## 5. 交付前核查清单

- [ ] 压缩包内确认不存在 `.git/`、`backups/`、`deploy/DEPLOY_PROD.md`、`tools/`、任何 `.lic` 或 `.pem` 文件。
- [ ] `deliveryId` 与随包签发的 `license.lic` 及厂商台账完全一致，且 `--features` 与合同购买模块（6 大模块子集）完全匹配。
- [ ] （形态 B）确认交付包内已删除 `loadsim-core/`，抽查 `local-repo` 下 `loadsim-core-1.0.0.jar` 内部类已重包为 `com/ruoyi/core/x/*` 且无 `MIIBIj` 明文公钥串。
- [ ] 向客户同步提供 `docs/LICENSE_DEPLOYMENT_AND_USAGE.md` 与对应 `license.lic`，**严禁夹带本手册、`*_proguard_map.txt` 及任何 `tools/` 文件**。
- [ ] 交付验收时抽查 1 份 Excel 与 1 份 PDF 导出报表，确认 4 项溯源暗水印属性可正确提取。
