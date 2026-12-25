# RuoYi-LoadSim 软件授权（License）部署与使用指南

> **适用版本**：RuoYi-LoadSim 3.8.8（Java 21 + Spring Boot 3.5.16 + Vue 3 + Python `pv-calc-service`）  
> 本文档面向系统部署人员与现场运维工程师，说明如何在 **Linux 原生环境** 与 **Docker Compose 容器环境** 下完成 License 采集、部署、编译、在线零重启续期及常见授权错误排查。  
> 如需了解本次升级的架构设计、模块矩阵明细、接口契约与验收清单，请参阅 [LICENSE_UPGRADE_AND_OPERATION_GUIDE.md](./LICENSE_UPGRADE_AND_OPERATION_GUIDE.md)。

---

## 1. 授权机制与受控模块说明

系统启动与运行受厂商签发的商业授权文件（`license.lic`）保护，支持按合同购买模块进行精确授权（共 6 大商业模块）：

| 模块标识 (`feature`) | 模块名称 | 覆盖业务功能与接口 |
|---|---|---|
| `loadsim` | 电力负荷中心 | 8760 小时时序模拟、日/月模拟、精度验证与负荷总表导出（`/api/loadsim/simulate/**`） |
| `pvstorage` | 光储荷联合测算 | 光储荷 8760 联合测算、热泵策略与电费测算、项目树级统计汇总与总表导出（`/api/pv-storage/**`、`/api/loadsim/dataset/heatpump-strategy/**`、`/api/loadsim/project/tree-summary/**`） |
| `rooftop` | 混凝土屋面光伏 | 混凝土屋面光伏容量 6 步评估与 1:1 CAD 排布（`/api/pv/rooftop-capacity/**`） |
| `pvestimate` | 光伏发电量仿真 | 基于经纬度与本地气象网格的 8760h 光伏发电量物理仿真（`/api/pv/estimate/**`、`/api/pv/weather-grids/**` 及 Python 微服务 `/api/v1/pv/simulate`） |
| `retrofit` | 节能改造模块 | 供暖设计热负荷计算（`/api/loadsim/heat-load/**`）、市政路灯普查与地图台账（`/api/loadsim/streetlight/**`）、路灯微信扫码免登录分享采集页（`/api/public/streetlight-share/**`） |
| `ai` | AI 智能能力中心 | AI 智能能力中心（`/api/ai/**`，含网关/模型/场景/SSE 流式调测/调用日志/运行时配置）与项目收资 AI 智能抽取/核验/采纳（`/api/loadsim/survey/ai/**`） |

> **说明**：
> - 未购买的模块在系统启动时不会阻断已购买模块的运行，但访问对应页面或接口时会返回 `[授权受限 L005]` 提示（流式接口同样以 JSON 格式返回 `{ code: 403, msg: "[授权受限 L005] ..." }`）。
> - 以下基础共用功能不受 `retrofit` / `ai` 授权限制：基础项目收资（`/api/loadsim/survey/**`，不含 `/ai/**`）、收资免登录分享页（`/api/public/survey-share/**`）、气象参数运维（`/api/ops/weather-param/**`）、授权查询与管理（`/api/license/**`）及认证接口（`/api/auth/**`）。

---

## 2. 编译打包方式（按合同交付形态区分）

> **环境要求**：JDK 21、Maven 3.8+、Node.js 18+（构建前端用）。

### 2.1 形态 A：全源码交付（根目录含 `pom.xml` 与 `loadsim-core/`）

1. **Linux 一键脚本编译**：
   ```bash
   cd deploy && chmod +x deploy-linux.sh
   ./deploy-linux.sh build
   ```
   脚本会自动识别项目根目录 `pom.xml`，从根目录执行 `mvn clean package -DskipTests -pl ruoyi-backend -am`，先编译 `loadsim-core` 再打包后端 `ruoyi-backend/target/ruoyi-loadsim-backend.jar`，随后构建前端 `ruoyi-frontend/dist`。
2. **手动 Maven 编译**：
   ```bash
   # 在项目根目录执行
   mvn clean package -DskipTests -pl ruoyi-backend -am
   ```

### 2.2 形态 B：业务源码 + 核心组件包交付（无 `loadsim-core/`，核心包位于 `ruoyi-backend/local-repo/`）

1. **Linux 一键脚本编译**：
   ```bash
   cd deploy && chmod +x deploy-linux.sh
   ./deploy-linux.sh build
   ```
2. **手动 Maven 离线编译**：
   ```bash
   cd ruoyi-backend
   mvn clean package -DskipTests
   ```
   `ruoyi-backend/pom.xml` 已内置相对目录仓库 `file://${project.basedir}/local-repo`，无需连接外部 Maven 私服即可完成打包。

> **如需在现场运行后端集成测试（`mvn test`）**：请先导入有效 `license.lic`，并在命令前指定环境变量：
> ```bash
> LOADSIM_LICENSE_PATH=/etc/loadsim/license.lic LOADSIM_LICENSE_STATE_PATH=/tmp/loadsim-test.state mvn test
> ```

---

## 3. 首次部署流程：采集硬件指纹并导入 License

当签发模式为 **宿主机绑定（`HOST`）** 时，需先采集目标服务器指纹发给厂商签发正式 `license.lic`（若为弹性云 / K8s 动态调度环境，可向厂商申请不绑定机器的 `NONE` 模式）。

### 3.1 采集本机指纹的方式

- **方法一（推荐）：使用采集参数直接输出并退出**
  ```bash
  java -Dfile.encoding=UTF-8 -jar ruoyi-backend/target/ruoyi-loadsim-backend.jar --loadsim.print-fingerprint
  ```
  终端将直接输出 JSON（不连接数据库、不启动 Web 端口）：
  ```json
  {
    "fp1": "sha256:...",
    "fp2": "sha256:..."
  }
  ```
- **方法二：无 License 直接启动一次，从报错日志复制**
  系统未检测到 `license.lic` 时会拒绝打开 Web 端口、打印本机 `fp1` / `fp2` 并以退出码 `78` 退出，将日志中的 `fp1` 与 `fp2` 发送给厂商即可。
- **方法三（已登录系统后续换签/增购）：通过页面一键复制**
  管理员登录后打开「系统授权信息」弹窗，可在管理员专属区域查看并一键复制本机 `fp1`、`fp2` 指纹申报信息。

> **说明**：系统校验 `fp1`（主板/云主机 UUID）或 `fp2`（`/etc/machine-id`）**任意一项匹配即通过**，常规系统重装或磁盘迁移不易误触发锁定。

---

## 4. 运行部署配置

### 4.1 Linux 原生 `systemd` 部署

1. **创建授权目录并放置证书**：
   ```bash
   sudo mkdir -p /etc/loadsim /var/lib/loadsim
   sudo cp license.lic /etc/loadsim/license.lic
   sudo chmod 644 /etc/loadsim/license.lic
   # 确保后端运行账号对 /var/lib/loadsim 拥有读写权限（用于写入 license.state）
   # 若需启用管理员网页端「在线零重启续期」，还须赋予后端运行账号对 /etc/loadsim 目录及 license.lic 的写权限：
   # sudo chown -R <后端运行账号>:<组> /etc/loadsim /var/lib/loadsim
   # sudo chmod 750 /etc/loadsim && sudo chmod 640 /etc/loadsim/license.lic
   ```
   > 若安全合规要求禁止服务在线改写授权文件，可保持 `/etc/loadsim` 为只读权限；此时网页端会自动提示只读状态，续期改用命令行替换即可。
2. **注册并启动后端服务**：
   ```bash
   cd deploy
   # 可按需覆盖环境变量后再执行 systemd 注册
   export LOADSIM_LICENSE_PATH=/etc/loadsim/license.lic
   export LOADSIM_LICENSE_STATE_PATH=/var/lib/loadsim/license.state
   sudo -E ./deploy-linux.sh systemd
   sudo systemctl start ruoyi-loadsim
   sudo systemctl status ruoyi-loadsim
   ```
   `deploy-linux.sh` 生成的 `systemd` 单元已内置 `RestartPreventExitStatus=78`：当授权无效时进程退出码为 `78`，`systemd` 不会无限重启刷爆日志。
3. **Python 光伏微服务 `pv-calc.service` 环境变量**：
   在 `/etc/systemd/system/pv-calc.service` 的 `[Service]` 段增加：
   ```ini
   Environment="LOADSIM_LICENSE_PATH=/etc/loadsim/license.lic"
   RestartPreventExitStatus=78
   ```
   然后执行 `sudo systemctl daemon-reload && sudo systemctl restart pv-calc`。

### 4.2 Docker Compose 容器化部署

`deploy/docker-compose.yml` 已配置好授权卷挂载与重启保护（`restart: on-failure:5`）：

1. **放置 License 文件**：
   ```bash
   mkdir -p deploy/license deploy/license-state
   cp license.lic deploy/license/license.lic
   ```
2. **确认挂载配置**：
   - **`backend` 服务**：
     - `./license:/app/license`（**读写挂载**，支持管理员在前端界面在线零重启续期并自动备份原证书）
     - `./license-state:/app/license-state`（可写挂载防时间回拨状态文件）
     - `/etc/machine-id:/etc/machine-id:ro`（将宿主机 `machine-id` 透传给后端容器用于 `HOST` 模式指纹匹配）
   - **`pv-calc-service` 服务**：
     - `./license:/app/license:ro`（**保持只读挂载**；与 `backend` 共享同一宿主机目录，当证书文件被更新后会在下次请求自动热重载）
3. **启动服务**：
   ```bash
   cd deploy
   docker compose up -d --build
   docker compose logs -f backend pv-calc-service
   ```

---

## 5. 系统授权信息查看、预警横幅与现场续期

### 5.1 授权提醒与「系统授权信息」弹窗

- 用户登录后，系统通过 `GET /api/license/status` 获取授权状态与模块开通情况（受 JWT 登录认证保护，未登录不会泄露授权信息）。
- **到期前 30 天内**：页面顶部展示**黄色预警横幅**，提示企业名称、到期日与剩余天数。
- **进入宽限期（默认到期后 15 天内）**：页面顶部展示**红色告警横幅**，核心测算功能在宽限期内仍可正常使用；超出宽限期后系统停止核心计算服务。
- **打开「系统授权信息」弹窗的 3 个入口**：
  1. 页面右上角用户下拉菜单 → **「系统授权信息」**；
  2. 沉浸式首页抽屉菜单 → **「授权」**；
  3. 顶部临期 / 宽限期预警横幅 → **「查看 / 续期」**。
- **权限分级展示**：
  - **所有登录用户**：可查看授权企业、编码、编号、生效/到期日、宽限期及 6 大商业模块开通矩阵；
  - **仅系统管理员（`admin`）**：额外可见本机硬件指纹（`fp1`/`fp2`）一键复制，以及在线续期/增购激活面板。

### 5.2 现场续期方式一（推荐）：管理员在线零重启续期

拿到厂商新签发的授权文件（`.lic` / `.txt`）或授权文本后，无需 SSH 登录服务器、无需重启服务：

1. 管理员登录系统，打开 **「系统授权信息」** 弹窗。
2. 在「在线续期 / 模块升级」区域选择任一方式：
   - **上传 `.lic` 文件**：拖拽或选取 `.lic` / `.txt` 文件（不超过 64KB）；
   - **粘贴证书文本**：将厂商提供的完整授权文本粘贴到文本框（不超过 64KB）。
3. 点击 **「验证并立即激活」**。系统将先在内存中完成全量校验（校验失败**不会**覆盖原文件或影响当前运行）；校验通过后自动备份原证书、原子更新 `license.lic` 并立即切换运行态。
4. 激活成功后，顶部预警横幅与 AI 模块状态即时刷新；Python 光伏微服务也会在下一次请求自动热重载新授权。

> **提示**：若界面提示「当前证书文件或目录为只读挂载，无法在线落盘」，请按第 4 节检查 Linux 目录写权限或 Docker `backend` 挂载是否误设为 `:ro`，或改用下方方式二手工替换。

### 5.3 现场续期方式二：命令行替换文件续期

- **Linux 原生部署**：
  ```bash
  sudo cp new_license.lic /etc/loadsim/license.lic
  sudo systemctl restart ruoyi-loadsim
  # Python 微服务支持按文件修改时间自动热重载，也可同步重启：
  sudo systemctl restart pv-calc
  ```
- **Docker Compose 部署**：
  ```bash
  cp new_license.lic deploy/license/license.lic
  cd deploy && docker compose restart backend pv-calc-service
  ```

---

## 6. 常见错误码排查指南

| 错误码 | 含义 | 常见原因与处理方式 |
|---|---|---|
| **L001** | 未找到、无法读取或无法写入 `license.lic` | 检查 `LOADSIM_LICENSE_PATH` 或容器挂载路径 `./license/license.lic` 是否存在且可读；若为在线续期时报写入失败，请检查证书目录是否可写或 Docker `backend` 挂载是否误为 `:ro` |
| **L002** | License 格式非法、体积超限或校验失败 | 拷贝过程中文件被截断、编码损坏、被手工修改或超过 64KB 上限，请重新获取原始 `license.lic` |
| **L003** | License 尚未生效或已超过宽限期 | 检查当前时间是否早于 `notBefore` 或已超过 `expireAt + graceDays`，联系厂商续期 |
| **L004** | 服务器硬件指纹不匹配（`HOST` 模式） | 更换了宿主机、或 Docker 容器未挂载 `/etc/machine-id:/etc/machine-id:ro`。在弹窗或终端采集新指纹发厂商换签，或申请 `NONE` 模式 |
| **L005** | 当前功能模块未获授权 | 合同未包含对应模块（如 `loadsim` / `pvstorage` / `rooftop` / `pvestimate` / `retrofit` / `ai`），联系商务增购并在线激活新证书 |
| **L006** | 检测到系统时间异常回调或状态文件异常 | 服务器系统时钟被往回调超过 24 小时，或 `license.state` 被人为修改/损坏。校准 NTP 系统时间后联系厂商处理 |
