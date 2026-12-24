# 全栈依赖与运行时升级说明书（JDK 21 / Spring Boot 3.5 / Vue 3.5 / Vite 6）

本文档记录综合能源负荷模拟与光储荷评估系统截至 **3.8.8（2026-12）** 的**全栈依赖与运行时大版本升级**，涵盖升级前后完整版本对照、后端破坏性变更与代码迁移明细、前端构建兼容说明、Docker 与 Linux 原生生产升级步骤、形态 B 混淆交付必查项、巡检发现的待对齐细节以及验证命令与故障排查指南。

> **配套文档导航**：
> - 整体架构与运行逻辑说明书：[SYSTEM_ARCHITECTURE_AND_LOGIC.md](./SYSTEM_ARCHITECTURE_AND_LOGIC.md)
> - 全量生产部署、容器编排与运维指南：[DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md)
> - AI 智能中心架构设计、实现详解与使用手册：[AI_CENTER_DESIGN_AND_GUIDE.md](./AI_CENTER_DESIGN_AND_GUIDE.md)

---

## 一、 概述与升级版本对照全景

本次升级面向 **2026-12 长期支持（LTS）与安全基线现代化**，核心目标为完成 **Java 8 → Java 21 LTS**、**Spring Boot 2.7 → 3.5（Jakarta EE 10 / Spring Security 6 / 虚拟线程）**、**MyBatis-Plus 3.5.19**、**JJWT 0.13.0**、**Apache POI 5.5.1**、**新增 Apache PDFBox 3.0.8** 以及 **Vue 3.5 / Vite 6 / Element Plus 2.14 / Axios 1.22 / Node 22 / Nginx 1.27** 全栈平滑演进。

### 1.1 运行时、构建工具与容器基础镜像对照表

| 组件 / 镜像 | 升级前 | 升级后 | 涉及文件与说明 |
| :--- | :--- | :--- | :--- |
| **Java 编译与运行版本** | `1.8`（`<source>` / `<target>`） | **`21` LTS**（`<release>21</release>`） | [loadsim-core/pom.xml](../loadsim-core/pom.xml)、[ruoyi-backend/pom.xml](../ruoyi-backend/pom.xml)；新增 `<parameters>true</parameters>` 与显式 Lombok `annotationProcessorPaths` |
| **`maven-compiler-plugin`**（`loadsim-core`） | `3.8.1` | **`3.13.0`** | [loadsim-core/pom.xml](../loadsim-core/pom.xml)（`ruoyi-backend` 由 Spring Boot 3.5.16 父 POM 托管） |
| **`proguard-maven-plugin`**（`obfuscate` Profile） | `2.6.0` | **`2.6.1`** | [loadsim-core/pom.xml](../loadsim-core/pom.xml) |
| **`proguard-base`**（`obfuscate` Profile） | `7.2.2` | **`7.6.1`** | JDK 8 `rt.jar`/`jce.jar` 改为 JDK 21 `jmods/java.base.jmod` + `java.logging.jmod`，`-keepattributes` 追加 `Record` |
| **后端构建镜像** | `maven:3.8.8-eclipse-temurin-8` | **`maven:3.9.9-eclipse-temurin-21`** | [Dockerfile.backend](../deploy/Dockerfile.backend)、[Dockerfile.backend.source](../deploy/Dockerfile.backend.source) |
| **后端运行镜像** | `eclipse-temurin:8-jre` | **`eclipse-temurin:21-jre`** | 同上 |
| **JVM 启动参数 (`JAVA_OPTS`)** | `-Xms512m -Xmx1024m -Dfile.encoding=UTF-8` | 增加 **`-XX:+UseG1GC -XX:+UseStringDeduplication`** | `Dockerfile.backend`、`Dockerfile.backend.source`、[deploy-linux.sh](../deploy/deploy-linux.sh)（详见 4.4 节待对齐项） |
| **前端构建镜像** | `node:20-alpine` | **`node:22-alpine`** | [Dockerfile.frontend](../deploy/Dockerfile.frontend) |
| **前端静态网关镜像** | `nginx:1.24-alpine` | **`nginx:1.27-alpine`** | [Dockerfile.frontend](../deploy/Dockerfile.frontend) |

### 1.2 后端 Maven 依赖对照表

| 坐标 / 依赖 | 所属模块 | 升级前 | 升级后 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `org.springframework.boot:spring-boot-starter-parent` | `ruoyi-backend` | `2.7.18` | **`3.5.16`** | 升级至 Spring Framework 6.2 / Spring Security 6 / Jakarta EE 10 / 虚拟线程支持 |
| `com.baomidou:mybatis-plus-*-starter` | `ruoyi-backend` | `mybatis-plus-boot-starter:3.5.3.1` | **`mybatis-plus-spring-boot3-starter:3.5.19`** | 切换为 Spring Boot 3 专用 Starter |
| `io.jsonwebtoken:jjwt-api` / `jjwt-impl` / `jjwt-jackson` | `ruoyi-backend` | `0.11.5` | **`0.13.0`** | 统一收敛为 `${jjwt.version}` 属性 |
| `org.apache.poi:poi` / `poi-ooxml` | `ruoyi-backend` | `5.2.3` | **`5.5.1`** | Excel `.xls` / `.xlsx` 导入导出组件安全与兼容升级 |
| `org.apache.pdfbox:pdfbox` | `ruoyi-backend` | 无 | **新增 `3.0.8`** | Apache 2.0 协议，用于标准 A4 供暖设计热负荷计算书 PDF 离线生成 |
| `com.fasterxml.jackson.core:jackson-databind` | `loadsim-core` | `2.13.5`（`provided`） | **`2.19.0`**（`provided`） | 对齐 Spring Boot 3.5 Jackson 主版本 |
| `jakarta.validation:jakarta.validation-api` | `loadsim-core` | `2.0.2`（`provided`） | **`3.0.2`**（`provided`） | Jakarta Bean Validation 3.0（包名由 `javax.validation` 迁至 `jakarta.validation`） |
| `org.apache.commons:commons-math3` | `ruoyi-backend` | `3.6.1` | `3.6.1`（不变） | 傅里叶谐波、LOESS 与矩阵时序计算保持稳定 |
| `com.mysql:mysql-connector-j` / `com.h2database:h2` | `ruoyi-backend` | 父 POM 托管 | 父 POM 托管（跟随 3.5.16） | 数据库驱动随 Spring Boot BOM 自动对齐 |

### 1.3 前端 NPM 依赖对照表

数据来源：[package.json](../ruoyi-frontend/package.json) 声明范围与 `ruoyi-frontend/package-lock.json` 实际解析锁定版本：

| NPM 包名 | `package.json` 声明变化 | `package-lock.json` 锁定版本变化 | 说明 |
| :--- | :--- | :--- | :--- |
| `vue` | `^3.4.27` → **`^3.5.48`** | `3.5.45` → **`3.5.48`** | 响应式系统性能与内存占用优化 |
| `vue-router` | `^4.3.2` → **`^4.5.1`** | `4.6.4` → `4.6.4` | 对齐声明范围基线 |
| `pinia` | `^2.1.7` → **`^2.3.1`** | `2.3.1` → `2.3.1` | 对齐声明范围基线 |
| `element-plus` | `^2.7.2` → **`^2.14.10`** | `2.14.8` → **`2.14.10`** | UI 组件库小版本安全与问题修复 |
| `axios` | `^1.6.8` → **`^1.22.0`** | `1.21.1` → **`1.22.0`** | HTTP 客户端安全修复与稳定升级 |
| `vite`（`devDependencies`） | `^5.2.11` → **`^6.3.5`** | `5.4.21` → **`6.4.6`** | 主版本升级至 Vite 6 构建引擎 |
| `@vitejs/plugin-vue`（`devDependencies`） | `^5.0.4` → **`^5.2.4`** | `5.2.4` → `5.2.4` | 兼容 Vite 6 Vue 单文件组件编译 |
| `esbuild`（传递依赖） | — | `0.21.5` → **`0.25.12`** | 随 Vite 6 升级（`rollup` 保持 `4.68.2`） |
| 保持不变的核心依赖 | `echarts`、`three`、`3d-tiles-renderer`、`dexie`、`qrcode`、`supercluster`、`@element-plus/icons-vue` | 锁版本不变（分别为 `5.6.0`、`0.187.0`、`0.5.4`、`4.4.7`、`1.5.4`、`9.1.0`、`2.3.2`） | 业务可视化、3D 渲染与离线 IndexedDB 无变动 |

### 1.4 Python 光伏计算微服务说明

`pv-calc-service`（[Dockerfile](../pv-calc-service/Dockerfile) 基于 `python:3.11-slim`，依赖清单 [requirements.txt](../pv-calc-service/requirements.txt)）本次**未作依赖或代码版本变更**，与 Java 后端间的 HTTP JSON 契约保持 100% 向后兼容。

---

## 二、 后端破坏性变更与代码迁移详解

### 2.1 Jakarta EE 10 命名空间迁移（18 个文件，零 `javax.*` 残留）

Spring Boot 3 全面切换至 Jakarta EE 10。本次已将 `javax.servlet.*`、`javax.validation.*`、`javax.annotation.*` 全部迁至 `jakarta.*`（经全库扫描，上述三个旧命名空间残留为 **0**；`javax.crypto.*` 与 `javax.imageio.*` 属 JDK SE 标准库，保持不变）：

| 新命名空间 | 涉及文件数 | 文件清单 |
| :--- | :---: | :--- |
| `jakarta.servlet.*` | 13 | [SysOperLogAspect.java](../ruoyi-backend/src/main/java/com/ruoyi/common/aspect/SysOperLogAspect.java)、[CorsAndExceptionConfig.java](../ruoyi-backend/src/main/java/com/ruoyi/common/config/CorsAndExceptionConfig.java)、[ClientInfoUtils.java](../ruoyi-backend/src/main/java/com/ruoyi/common/utils/ClientInfoUtils.java)、[LicenseInterceptor.java](../ruoyi-backend/src/main/java/com/ruoyi/license/LicenseInterceptor.java)、[PublicStreetlightShareController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/streetlight/controller/PublicStreetlightShareController.java)、[PublicSurveyShareController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/controller/PublicSurveyShareController.java)、[AuditRequestCachingFilter.java](../ruoyi-backend/src/main/java/com/ruoyi/security/AuditRequestCachingFilter.java)、[JwtAuthenticationFilter.java](../ruoyi-backend/src/main/java/com/ruoyi/security/JwtAuthenticationFilter.java)、[JwtTokenService.java](../ruoyi-backend/src/main/java/com/ruoyi/security/JwtTokenService.java)、[SecurityConfig.java](../ruoyi-backend/src/main/java/com/ruoyi/security/SecurityConfig.java)、[AuthController.java](../ruoyi-backend/src/main/java/com/ruoyi/system/controller/AuthController.java)、[SysAuditLogService.java](../ruoyi-backend/src/main/java/com/ruoyi/system/service/SysAuditLogService.java)、[AiPlaygroundController.java](../ruoyi-backend/src/main/java/com/ruoyi/ai/controller/AiPlaygroundController.java) |
| `jakarta.validation.*` | 4 | [RooftopPvEvalRequest.java](../loadsim-core/src/main/java/com/ruoyi/loadsim/rooftoppv/domain/RooftopPvEvalRequest.java)、[PvEstimateController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/controller/PvEstimateController.java)、[PvEstimateRequest.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/pvestimate/dto/PvEstimateRequest.java)、[RooftopPvEvaluationController.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/rooftoppv/controller/RooftopPvEvaluationController.java) |
| `jakarta.annotation.*` | 2 | [JwtTokenService.java](../ruoyi-backend/src/main/java/com/ruoyi/security/JwtTokenService.java)（`@PostConstruct`）、[TiandituTileProxyService.java](../ruoyi-backend/src/main/java/com/ruoyi/system/service/TiandituTileProxyService.java)（`@PreDestroy`） |

> 注：`JwtTokenService.java` 同时引用 `jakarta.servlet.*` 与 `jakarta.annotation.*`，因此去重后总计 **18 个文件**。

### 2.2 Spring Security 6 迁移（[SecurityConfig.java](../ruoyi-backend/src/main/java/com/ruoyi/security/SecurityConfig.java)）

| 迁移项 | Spring Security 5（旧） | Spring Security 6（新） |
| :--- | :--- | :--- |
| 方法级鉴权注解 | `@EnableGlobalMethodSecurity(prePostEnabled = true)` | `@EnableMethodSecurity(prePostEnabled = true)` |
| 过滤链配置风格 | `.cors().and().csrf().disable()...` 链式 `.and()` | Lambda DSL（`Customizer.withDefaults()`、`AbstractHttpConfigurer::disable`、`sessionManagement(...)`、`exceptionHandling(...)`） |
| 请求授权 matcher | `.authorizeRequests().antMatchers(...)` | `.authorizeHttpRequests(auth -> auth.requestMatchers(...))` |
| XSS 响应头配置 | `.xssProtection().block(true)` | `.xssProtection(xss -> xss.headerValue(XXssProtectionHeaderWriter.HeaderValue.ENABLED_MODE_BLOCK))` |
| **异步与错误派发放行** | 默认不拦截异步二次派发 | 显式新增 **`.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()`** |

> **关键兼容说明**：Spring Security 6 默认会对 `ASYNC` 与 `ERROR` 派发类型再次执行授权校验。显式放行 `DispatcherType.ASYNC` 与 `DispatcherType.ERROR` 可避免 **AI 智能中心 `SseEmitter` 流式响应结束/超时**以及 **`/error` 异常转发**被误判为 `401`/`403`。

### 2.3 JJWT `0.11.5 → 0.13.0` 迁移（[JwtTokenService.java](../ruoyi-backend/src/main/java/com/ruoyi/security/JwtTokenService.java)）

| 操作 | JJWT 0.11.5（旧） | JJWT 0.13.0（新） |
| :--- | :--- | :--- |
| **签发 Token** | `.setClaims(claims).setId(...).setSubject(...).setIssuedAt(...).setExpiration(...).signWith(secretKey, SignatureAlgorithm.HS256)` | `.claims(claims).id(...).subject(...).issuedAt(...).expiration(...).signWith(secretKey, Jwts.SIG.HS256)` |
| **解析验签** | `Jwts.parserBuilder().setSigningKey(secretKey).build().parseClaimsJws(token).getBody()` | `Jwts.parser().verifyWith(secretKey).build().parseSignedClaims(token).getPayload()` |

算法仍为 `HS256`，既有 `JWT_SECRET` 与签发出的 Token 载荷格式完全向后兼容。

### 2.4 MyBatis-Plus `3.5.3.1 → 3.5.19` 适配

| 涉及文件 | 变更内容 |
| :--- | :--- |
| [ruoyi-backend/pom.xml](../ruoyi-backend/pom.xml) | `mybatis-plus-boot-starter` 替换为 `mybatis-plus-spring-boot3-starter` |
| [LogicDeleteSqlInjector.java](../ruoyi-backend/src/main/java/com/ruoyi/common/config/LogicDeleteSqlInjector.java) | `getMethodList` 签名增加首参 `org.apache.ibatis.session.Configuration`；移除已废弃的 `DeleteByMap`；`DeleteBatchByIds` 替换为 `DeleteByIds`（保留逻辑删除同步写 `del_token = 主键` 机制） |
| [SysAuditLogService.java](../ruoyi-backend/src/main/java/com/ruoyi/system/service/SysAuditLogService.java) | `logininforMapper.deleteBatchIds(ids)` / `operLogMapper.deleteBatchIds(ids)` 替换为 `deleteByIds(ids)` |
| [LoadProjectSurveyShare.java](../ruoyi-backend/src/main/java/com/ruoyi/loadsim/survey/domain/LoadProjectSurveyShare.java) | `expireTime` 字段注解 `@TableField(updateStrategy = FieldStrategy.IGNORED)` 替换为 `FieldStrategy.ALWAYS`（确保可将有效期清空为 `null`） |

### 2.5 Spring Boot 3 配置键与 Java 21 虚拟线程（[application.yml](../ruoyi-backend/src/main/resources/application.yml)）

- **Redis 配置键迁移**：`spring.redis.*` 迁至 **`spring.data.redis.*`**（环境变量 `REDIS_HOST`/`REDIS_PORT`/`REDIS_PASSWORD`/`REDIS_DB` 名称保持不变）。
- **默认开启 Java 21 虚拟线程**：新增 `spring.threads.virtual.enabled: ${SPRING_THREADS_VIRTUAL_ENABLED:true}`，提高高并发 I/O（如网关 SSE、外部天气/节假日请求、MySQL/Redis 查询）吞吐量；如需回退传统平台线程池，设置环境变量 `SPRING_THREADS_VIRTUAL_ENABLED=false` 重启即可。

### 2.6 Spring Web 常量、测试注解与编译器配置

- **媒体类型常量**（[SysMapConfigController.java](../ruoyi-backend/src/main/java/com/ruoyi/system/controller/SysMapConfigController.java)）：移除已弃用的 `MediaType.APPLICATION_JSON_UTF8`，统一改为 `MediaType.APPLICATION_JSON`。
- **集成测试 Mock 注解**（[PvEstimateIntegrationTest.java](../ruoyi-backend/src/test/java/com/ruoyi/loadsim/pvestimate/PvEstimateIntegrationTest.java)）：`@MockBean`（`org.springframework.boot.test.mock.mockito.MockBean`）替换为 Spring Framework 6.2 推荐的 **`@MockitoBean`**（`org.springframework.test.context.bean.override.mockito.MockitoBean`）。
- **Maven 编译器配置**（[ruoyi-backend/pom.xml](../ruoyi-backend/pom.xml) & [loadsim-core/pom.xml](../loadsim-core/pom.xml)）：
  - 使用 `<release>21</release>` 替代 `<source>/<target>`；
  - 开启 **`<parameters>true</parameters>`**（Spring 6.1+ 依赖字节码参数名解析 `@RequestParam` / `@PathVariable` 未显式命名参数）；
  - 在 `ruoyi-backend` 中显式声明 `<annotationProcessorPaths>` 绑定 Lombok `${lombok.version}`，适配 JDK 21 `javac` 注解处理器策略变化。

### 2.7 形态 B `loadsim-core` ProGuard 混淆链适配（[loadsim-core/pom.xml](../loadsim-core/pom.xml)）

- JDK 9+ 移除 `rt.jar` / `jce.jar`，`obfuscate` Profile 已切换为引用 JDK 21 JPMS 模块库：
  - `-libraryjars '${java.home}/jmods/java.base.jmod'(!**.jar;!module-info.class)`
  - `-libraryjars '${java.home}/jmods/java.logging.jmod'(!**.jar;!module-info.class)`
- `-keepattributes` 追加 `Record`，以完整保留 Java 21 `record` 元数据。

---

## 三、 前端升级与构建兼容分析

- **主要收益**：Vue `3.5.48` 带来响应式依赖追踪内存优化与编译性能提升；Vite `6.4.6` + `esbuild 0.25.12` 缩短开发冷启动与生产打包时间；`element-plus 2.14.10` 与 `axios 1.22.0` 跟进安全与稳定性修复。
- **构建与业务零改动兼容**：核验 [vite.config.js](../ruoyi-frontend/vite.config.js) 的 `manualChunks` 拆包规则（`vendor-gis-three` / `vendor-echarts` / `vendor-element-plus` / `vendor-vue-core`）、路由入口与全部业务视图均无需代码改造即可兼容。
- **镜像同步升级**：[Dockerfile.frontend](../deploy/Dockerfile.frontend) 同步升级构建阶段至 `node:22-alpine`、静态托管阶段至 `nginx:1.27-alpine`。

---

## 四、 生产运维升级指南与已知待对齐细节

### 4.1 Docker Compose 升级步骤

```bash
cd /opt/dlmn/deploy
# 拉取最新代码后强制重建前后端镜像（避免复用 JDK 8 / Node 20 旧缓存层）
docker compose build --no-cache backend frontend
docker compose up -d
# 验证容器内运行时版本
docker exec ry-loadsim-backend java -version
docker exec ry-loadsim-frontend nginx -v
```

### 4.2 Linux 原生部署升级步骤

```bash
# Ubuntu / Debian 安装 OpenJDK 21（RHEL/CentOS/Rocky/openEuler 使用: sudo dnf install -y java-21-openjdk-devel）
sudo apt-get update && sudo apt-get install -y openjdk-21-jdk

# 确认系统默认 Java / Maven / Node 版本（推荐 JDK 21 / Maven 3.9+ / Node 22 LTS）
java -version
mvn -version
node -v

# 如机器保留多个 JDK，可在构建与 Systemd 中显式指定 JDK 21 路径
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export PATH="$JAVA_HOME/bin:$PATH"

# 重新编译并更新服务（若使用 systemd，请同步更新 ExecStart 为 JDK 21 的 java 路径并追加 GC 参数）
cd /opt/dlmn/deploy && ./deploy-linux.sh build && sudo systemctl restart ruoyi-loadsim
```

### 4.3 外部配置与形态 B 交付必查项

1. **外部 `application-prod.yml`**：若生产服务器存在外部覆盖配置文件，务必将旧键 `spring.redis.*` 替换为 **`spring.data.redis.*`**，否则后端会忽略配置并尝试连接默认的 `127.0.0.1:6379`。
2. **形态 B 离线交付（`local-repo`）**：必须使用 **JDK 21** 执行 `mvn -f loadsim-core/pom.xml clean package -Pobfuscate` 重新生成混淆后的 `loadsim-core-1.0.0.jar`，替换 `ruoyi-backend/local-repo/com/ruoyi/loadsim-core/1.0.0/` 下的旧 JDK 8 构件包（旧包内引用 `javax.validation.*`，在 Spring Boot 3 下会导致请求校验失效或 `NoClassDefFoundError`）。
3. **虚拟线程快速回退**：若特定现场 JDBC 驱动或监控 Agent 与虚拟线程冲突，可在环境变量中添加 `SPRING_THREADS_VIRTUAL_ENABLED=false` 一键切回平台线程池。

### 4.4 本次巡检发现的 2 处微小待对齐项

> 以下两项不影响核心运行原理，本次文档整理遵循“不改动非文档文件”原则仅作透明记录，建议后续代码维护时一并对齐：

1. [deploy/docker-compose.yml](../deploy/docker-compose.yml) 第 64 行的 `JAVA_OPTS` 仍为 `"-Xms512m -Xmx1024m -Dfile.encoding=UTF-8"`，尚未同步追加 `-XX:+UseG1GC -XX:+UseStringDeduplication`（`Dockerfile.backend`、`Dockerfile.backend.source` 与 `deploy-linux.sh` 已追加）。
2. [loadsim-core/pom.xml](../loadsim-core/pom.xml) 第 53 行注释写作 `ProGuard 7.10.0 + jmods`，实际 POM 依赖版本为 `com.guardsquare:proguard-base:7.6.1`。

---

## 五、 验证命令矩阵与升级故障排查 FAQ

### 5.1 自动化构建与测试验证命令

```bash
# 1. 后端编译（形态 A，需在 JDK 21 + Maven 3.9+ 环境执行）
mvn clean package -DskipTests -pl ruoyi-backend -am

# 2. 后端单元与 H2 集成测试（需传入有效 License 与临时状态文件）
LOADSIM_LICENSE_PATH=/path/to/license.lic LOADSIM_LICENSE_STATE_PATH=/tmp/loadsim-test.state \
  mvn -f ruoyi-backend/pom.xml test

# 3. 无本地 JDK 21 时，可使用容器完成形态 A 后端验证
docker run --rm -v "$(pwd):/build" -w /build maven:3.9.9-eclipse-temurin-21 \
  mvn clean package -DskipTests -pl ruoyi-backend -am

# 4. 前端单元测试与生产构建
node --test ruoyi-frontend/src/utils/__tests__/*.test.mjs \
  ruoyi-frontend/src/views/loadsim/scada/__tests__/*.test.mjs \
  ruoyi-frontend/src/gis/__tests__/*.test.mjs
npm --prefix ruoyi-frontend run build
```

> **本地环境实测说明**：截至本次文档生成时，当前工作站默认 `PATH` 下的 Java 与 Maven 仍为 `JDK 1.8.0_91` 与 `Apache Maven 3.6.0`（Node 为 `v26.13.0`），因此后端编译与 JUnit 回归测试须在切换 `JDK 21` / 使用 `maven:3.9.9-eclipse-temurin-21` 容器后执行。

### 5.2 升级常见故障排查 FAQ

| 现象 / 报错信息 | 根因分析 | 排查与解决方法 |
| :--- | :--- | :--- |
| **`UnsupportedClassVersionError`（`class file version 65.0`）** | 运行环境仍为 JDK 8 / 11 / 17 | 确认 `java -version` 为 `21`，更新 Systemd `ExecStart` 或切换到 `eclipse-temurin:21-jre` 镜像。 |
| **`Name for argument of type [...] not specified`** | 外部或二开编译缺少 `-parameters` 编译选项 | 确认 `maven-compiler-plugin` 已配置 `<parameters>true</parameters>` 并执行 `mvn clean` 全量重编。 |
| **Redis 突然无法连接或始终连 `127.0.0.1:6379`** | 外部配置文件仍沿用旧键 `spring.redis.*` | 将外部 `application-prod.yml` 中的 `spring.redis.*` 全面替换为 `spring.data.redis.*`。 |
| **AI 流式对话（`SseEmitter`）结束或超时报 `403` / `401`** | Spring Security 6 拦截 `ASYNC`/`ERROR` 二次派发 | 确认 [SecurityConfig.java](../ruoyi-backend/src/main/java/com/ruoyi/security/SecurityConfig.java) 已配置 `.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()`。 |
| **`LogicDeleteSqlInjector` 编译或启动报方法签名不匹配** | MyBatis-Plus 3.5.19 移除了 `DeleteByMap` 并变更 `getMethodList` 签名 | 核对自定义注入器首参包含 `Configuration`，并将 `DeleteBatchByIds` / `deleteBatchIds` 改为 `DeleteByIds` / `deleteByIds`。 |
| **测试编译提示 `@MockBean` 已废弃或找不到** | Spring Boot 3.4+/3.5 迁移至 Spring Framework `@MockitoBean` | 将 `org.springframework.boot.test.mock.mockito.MockBean` 替换为 `org.springframework.test.context.bean.override.mockito.MockitoBean`。 |
| **形态 B 打包后 `@Valid` 参数校验不生效或报 `javax.validation` 缺类** | `local-repo/` 仍存放 JDK 8 旧版 `loadsim-core-1.0.0.jar` | 使用 JDK 21 运行 `mvn -f loadsim-core/pom.xml clean package -Pobfuscate` 重新生成并替换构件包。 |
| **生产监控 Agent / JDBC 驱动在虚拟线程下表现异常** | 第三方老版本 Agent 对 JDK 21 虚拟线程钉住（pinning）敏感 | 临时设置环境变量 `SPRING_THREADS_VIRTUAL_ENABLED=false` 回退传统线程池并排查驱动版本。 |
