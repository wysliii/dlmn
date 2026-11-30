# RuoYi-LoadSim 软件授权（License）部署与使用指南

> **适用版本**：RuoYi-LoadSim 3.8.8（Spring Boot 2.7.18 + Vue 3 + Python `pv-calc-service`）
> 本文档面向系统部署人员与现场运维工程师，说明如何在 **Linux 原生环境** 与 **Docker Compose 容器环境** 下完成 License 采集、部署、编译、续期及常见授权错误排查。

---

## 1. 授权机制与受控模块说明

系统启动与运行受厂商签发的商业授权文件（`license.lic`）保护，支持按合同购买模块进行精确授权：

| 模块标识 (`feature`) | 覆盖业务功能与接口 |
|---|---|
| `loadsim` | 电力负荷中心：8760 小时时序模拟、日/月模拟及负荷总表导出（`/api/loadsim/simulate/**`） |
| `pvstorage` | 光伏测算中心（光储荷 8760 联合测算）、热泵策略与电费测算、项目树级统计汇总与总表导出（`/api/pv-storage/**`、`/api/loadsim/dataset/heatpump-strategy/**`、`/api/loadsim/project/tree-summary/**`） |
| `rooftop` | 光伏测算中心：混凝土屋面光伏容量 6 步评估与 1:1 CAD 排布（`/api/pv/rooftop-capacity/**`） |
| `pvestimate` | 光伏测算中心：基于经纬度与本地气象网格的 8760h 光伏发电量物理仿真（`/api/pv/estimate/**`、`/api/pv/weather-grids/**` 及 Python 微服务 `/api/v1/pv/simulate`） |

> 注：未购买的模块在系统启动时不会阻断已购买模块的运行，但访问对应页面或接口时会返回 `[授权受限 L005]` 提示。

---

## 2. 编译打包方式（按合同交付形态区分）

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

### 3.1 采集本机指纹的两种方法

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

> **说明**：系统校验 `fp1`（主板/云主机 UUID）或 `fp2`（`/etc/machine-id`）**任意一项匹配即通过**，常规系统重装或磁盘迁移不易误触发锁定。

---

## 4. 运行部署配置

### 4.1 Linux 原生 `systemd` 部署

1. **创建授权目录并放置证书**：
   ```bash
   sudo mkdir -p /etc/loadsim /var/lib/loadsim
   sudo cp license.lic /etc/loadsim/license.lic
   sudo chmod 644 /etc/loadsim/license.lic
   # 若服务以非 root 账号运行，请确保该账号对 /var/lib/loadsim 拥有读写权限（用于写入 license.state）
   ```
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
2. **确认挂载配置**（`deploy/docker-compose.yml` 中 `backend` 与 `pv-calc-service` 已默认包含）：
   - `./license:/app/license:ro`（只读挂载授权文件）
   - `./license-state:/app/license-state`（可写挂载防时间回拨状态文件）
   - `/etc/machine-id:/etc/machine-id:ro`（将宿主机 `machine-id` 透传给后端容器用于 `HOST` 模式指纹匹配）
3. **启动服务**：
   ```bash
   cd deploy
   docker compose up -d --build
   docker compose logs -f backend pv-calc-service
   ```

---

## 5. 前端预警横幅与现场续期

### 5.1 前端提醒机制

- 用户登录后，系统通过 `GET /api/license/status` 获取授权剩余天数与宽限期状态（该接口受 JWT 登录认证保护，未登录不会泄露授权信息）。
- **到期前 30 天内**：页面顶部展示**黄色预警横幅**，提示企业名称、到期日与剩余天数。
- **进入宽限期（默认到期后 15 天内）**：页面顶部展示**红色告警横幅**，核心测算功能在宽限期内仍可正常使用；超出宽限期后系统停止核心计算服务。

### 5.2 现场续期操作（无需重编代码）

拿到厂商新签发的 `license.lic` 后替换外部挂载文件并重启即可：

- **Linux 原生部署**：
  ```bash
  sudo cp new_license.lic /etc/loadsim/license.lic
  sudo systemctl restart ruoyi-loadsim
  # Python 微服务支持按文件 mtime 自动热加载，也可同步重启：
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
| **L001** | 未找到或无法读取 `license.lic` | 检查环境变量 `LOADSIM_LICENSE_PATH` 或容器挂载路径 `./license/license.lic` 是否存在且权限可读 |
| **L002** | License 格式非法或数字签名校验失败 | 拷贝过程中文件被截断、编码损坏或被手工修改了内容，请重新传输原始 `license.lic` |
| **L003** | License 尚未生效或已超过宽限期 | 检查当前时间是否早于 `notBefore` 或已超过 `expireAt + graceDays`，联系厂商续期 |
| **L004** | 服务器硬件指纹不匹配（`HOST` 模式） | 更换了宿主机、或 Docker 容器未挂载 `/etc/machine-id:/etc/machine-id:ro`。采集新指纹发厂商换签，或申请 `NONE` 模式 |
| **L005** | 当前功能模块未获授权 | 合同未包含该模块（如未购 `pvstorage` 时光储/热泵/树汇总整体受限），联系商务增购 |
| **L006** | 检测到系统时间异常回调或状态文件异常 | 服务器系统时钟被往回调超过 24 小时，或 `license.state` 被人为修改/损坏。校准 NTP 系统时间后联系厂商处理 |
