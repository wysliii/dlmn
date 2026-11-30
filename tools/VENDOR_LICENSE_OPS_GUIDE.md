# RuoYi-LoadSim 厂商侧 License 签发与双形态出包操作手册

> **密级提示**：本手册仅限厂商内部研发、交付与商务运维人员使用。`tools/` 目录在执行 `release-pack` 出包时会自动排除，**严禁将私钥、签发工具及本手册交付给任何客户**。

---

## 1. 密钥体系与首次初始化（`K2026A`）

### 1.1 生成厂商密钥对（RSA-3072）

项目已构建纯 Java 签发工具 `tools/license-tool/target/license-tool.jar`（无需本机额外安装 `openssl`）：

```powershell
# 编译签发工具（首次或更新工具后执行）
mvn -f tools\license-tool\pom.xml clean package

# 生成新版本密钥对（如轮换时使用 K2027A）
java -Dfile.encoding=UTF-8 -jar tools\license-tool\target\license-tool.jar keygen `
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
java -Dfile.encoding=UTF-8 -jar tools\license-tool\target\license-tool.jar gen-pub-holder `
  --kid K2026A `
  --pub tools\license-tool\keys\K2026A_public.pem `
  --java-out loadsim-core\src\main\java\com\ruoyi\core\internal\lic\PublicKeyRing.java `
  --py-out pv-calc-service\app\license_keys.py
```

该命令会自动生成：
- Java 侧 `PublicKeyRing.java`（4 段非连续异或分片 + DER SHA-256 自检，防止十六进制编辑器直接替换 Jar 内 PEM 公钥串）；
- Python 侧 `license_keys.py`（纯标准库 RSA `(n, e)` 参数，无需第三方加密库）。

---

## 2. 为客户签发 / 验签 / 查看 License

### 2.1 签发绑定客户服务器的正式 License（推荐 `HOST` 模式）

1. 让客户运行 `java -jar ruoyi-loadsim-backend.jar --loadsim.print-fingerprint` 并提供 `fp1`、`fp2`。
2. 签发 4 段式证书（`LOADSIM-LIC-1.<kid>.<payload>.<sig>`）：

```powershell
java -Dfile.encoding=UTF-8 -jar tools\license-tool\target\license-tool.jar issue `
  --kid K2026A `
  --customer "内蒙古某能源科技有限公司" `
  --customer-code "NMG-001" `
  --delivery-id "DLV-NMG001-20261126" `
  --features "loadsim,pvstorage,rooftop,pvestimate" `
  --not-before "2026-11-26" `
  --expire "2027-11-26" `
  --grace 15 `
  --bind HOST `
  --fp1 "sha256:..." `
  --fp2 "sha256:..." `
  --core-major 1 `
  --key tools\license-tool\keys\K2026A_private.pem `
  --out .\out\NMG001_license.lic
```

### 2.2 签发不绑机器的弹性云 / 测试 License（`NONE` 模式）

```powershell
java -Dfile.encoding=UTF-8 -jar tools\license-tool\target\license-tool.jar issue `
  --kid K2026A `
  --customer "某云原生测试客户" `
  --customer-code "CLOUD-001" `
  --delivery-id "DLV-CLOUD001-20261126" `
  --features "loadsim,pvstorage,rooftop,pvestimate" `
  --expire "2027-06-30" `
  --grace 15 `
  --bind NONE `
  --core-major 1 `
  --key tools\license-tool\keys\K2026A_private.pem `
  --out .\out\CLOUD001_license.lic
```

### 2.3 验签与查看内容

```powershell
# 用公钥自检签发出的证书是否有效
java -Dfile.encoding=UTF-8 -jar tools\license-tool\target\license-tool.jar verify `
  --in .\out\NMG001_license.lic `
  --pub tools\license-tool\keys\K2026A_public.pem

# 解码查看载荷明细
java -Dfile.encoding=UTF-8 -jar tools\license-tool\target\license-tool.jar inspect `
  --in .\out\NMG001_license.lic
```

> **台账登记建议**：每次签发请记录 `licenseId`、`deliveryId`、`customer`、`customerCode`、`features`、`expireAt`、`fp1`/`fp2` 与经办人，配合导出 Excel OOXML 水印完成泄密溯源。

---

## 3. 一键双形态安全出包（`release-pack`）

严禁手工复制项目目录交付！统一使用 `release-pack` 脚本，自动剔除 `.git/`、`backups/`、`deploy/DEPLOY_PROD.md`、`tools/`、密钥、临时证书等敏感资产，并自动注入唯一 `deliveryId` 且完成编译自检。

### 3.1 形态 B（业务源码 + 核心混淆 Jar，商业项目默认推荐）

- Windows PowerShell：
  ```powershell
  .\tools\release-pack.ps1 -Mode jar -Customer NMG001 -DeliveryId DLV-NMG001-20261126
  ```
- Linux / macOS：
  ```bash
  ./tools/release-pack.sh --mode jar --customer NMG001 --delivery-id DLV-NMG001-20261126
  ```

产出物位于 `tools/release-out/`：
- `ruoyi-loadsim-NMG001-jar-<时间戳>.zip`（或 `.tar.gz`）：可直接发给客户；内含 `ruoyi-backend/local-repo/com/ruoyi/loadsim-core/1.0.0/loadsim-core-1.0.0.jar`（已 ProGuard 混淆），已彻底删除 `loadsim-core/` 源码与根 `pom.xml`。
- `ruoyi-loadsim-NMG001-jar-<时间戳>_proguard_map.txt`：**厂商私有归档**，切勿发给客户，用于反查客户线上混淆堆栈。

### 3.2 形态 A（100% 全源码交付，政企/电网强制全源码验收场景）

- Windows PowerShell：
  ```powershell
  .\tools\release-pack.ps1 -Mode source -Customer SGCC01 -DeliveryId DLV-SGCC01-20261126
  ```
- Linux / macOS：
  ```bash
  ./tools/release-pack.sh --mode source --customer SGCC01 --delivery-id DLV-SGCC01-20261126
  ```

脚本会自动剥离 `loadsim-core/pom.xml` 中的混淆插件配置，将 `deploy/Dockerfile.backend` 与 `deploy/docker-compose.yml` 切换为根目录多模块构建模式并验证编译通过。

---

## 4. 交付前核查清单

- [ ] 压缩包内确认不存在 `.git/`、`backups/`、`deploy/DEPLOY_PROD.md`、`tools/`、任何 `.lic` 或 `.pem` 文件。
- [ ] `deliveryId` 与随包签发的 `license.lic` 及厂商台账完全一致。
- [ ] （形态 B）确认交付包内已删除 `loadsim-core/`，抽查 `local-repo` 下 `loadsim-core-1.0.0.jar` 内部类已重包为 `com/ruoyi/core/x/*` 且无 `MIIBIj` 明文公钥串。
- [ ] 向客户同步提供 `docs/LICENSE_DEPLOYMENT_AND_USAGE.md` 与对应 `license.lic`。
