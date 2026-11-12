# 基于若依 (RuoYi-Vue3) 的电力负荷汇聚与 8760 小时高级时序模拟系统

本项目基于 **RuoYi-Vue (Spring Boot + MyBatis-Plus + Vue 3 + Element Plus + ECharts 5 + MySQL)** 开源架构扩展构建，专门用于**多份 24 小时电力负荷曲线表的同一时刻累加汇总**，并在此基础上运用**高级时间序列混合算法（STL 分解 + 4 阶傅里叶日内谐波 + 高斯距离衰减核 + AR(1) 跨日零点平滑 + 季节性跨月补全）**生成完整的 **8760 小时全年负荷数据表**。

---

## 一、 核心功能特性

1. **完美适配真实表计采样格式**：
   - 标准表头：`数据日期,采样方式,时间,总有功功率(W),总无功功率(W)`（支持 `00:00 ~ 23:00` 及负无功功率如 `-0.0639`）。
   - 支持批量拖拽上传多个 `.csv`、`.xls`、`.xlsx` 文件，自动识别 UTF-8 与 GBK 编码，也支持在页面直接粘贴 CSV 文本导入。
2. **同一时刻多表功率精确相加 (`load_aggregated_data`)**：
   - 按 `(数据日期, 时间点)` 自动将多块电表/多个台区在同一时刻的 `总有功功率(W)` 与 `总无功功率(W)` 采用 `DECIMAL(16,6)` 高精度累加。
   - 提供可视化对比图，直观对比各分表 24 小时曲线与累加后的总负荷曲线。
3. **8760 小时全年负荷单表生成 (`load_simulated_8760`)**：
   - **有数据的日期**：100% 按照相应日期的实测汇总数据原值填入（标记为 `ORIGINAL`）。
   - **无数据的日期**：
     - 优先检索 **同月 + 同类型（工作日 `WORKDAY` / 非工作日 `NON_WORKDAY`）** 中日期相近的有负荷天数；
     - 若某个月无对应日类型实测数据，自动启用 **相邻月份同类型日 + 月度季节性度日系数** 跨月补全（标记为 `ADJACENT_MONTH_FALLBACK`）。
   - **三种可切换时序算法**：
     - `STL_FOURIER_AR`（推荐默认）：STL 季节-趋势分解 + 4 阶离散傅里叶谐波重构 + 高斯核距离加权 + $AR(1)$ 跨日零点（`23:00 → 00:00`）连续性平滑；
     - `IDW_WEIGHTED`：同月同类型相近 $K$ 天反距离加权插值；
     - `NEAREST_COPY`：同月同类型最近单日直接替代。
4. **一键导出标准 CSV / Excel**：
   - 支持导出**纯标准 5 列格式**（`数据日期,采样方式,时间,总有功功率(W),总无功功率(W)`，共 8760 行数据），或导出**含模拟溯源扩展列**（全年小时序数、月份、日类型、算法模型、参考相近日期及权重）的完整分析表。

---

## 二、 工程目录结构

```text
d:\zdmk\dlmn\
├── sql/
│   └── ry_loadsim_schema.sql       # MySQL 8.0 完整建表、若依菜单注册、2026-07-21真实样本初始化脚本
├── sample_data/                    # 预置的多份测试 CSV 负荷表（含用户提供的 2026-07-21 原始表）
│   ├── 2026-07-21_表计1_负荷曲线.csv
│   ├── 2026-07-21_表计2_负荷曲线.csv
│   ├── 2026-07-24_工作日汇总样本.csv
│   └── 2026-07-25_非工作日周末样本.csv
├── ruoyi-backend/                  # Spring Boot + MyBatis-Plus + Commons Math3 后端工程
├── ruoyi-frontend/                 # RuoYi-Vue3 (Vue 3 + Vite + Element Plus + ECharts 5) 前端工程
└── deploy/                         # Linux 生产部署目录
    ├── docker-compose.yml          # Linux Docker Compose 一键编排文件
    ├── Dockerfile.backend          # 后端容器镜像构建文件
    ├── Dockerfile.frontend         # 前端容器镜像构建文件
    ├── nginx.conf                  # Nginx 静态托管与 /api 反向代理配置
    └── deploy-linux.sh             # Linux 原生 Jar + Nginx + Systemd 一键部署脚本
```

---

## 三、 Linux 服务器部署指南

### 方式 1：Docker Compose 一键部署（推荐）
将整個项目上传至 Linux 服务器（如 `/opt/dlmn`），执行：
```bash
cd /opt/dlmn/deploy
docker compose up -d --build
```
- **前端访问地址**：`http://<服务器IP>:80`
- **后端 API 地址**：`http://<服务器IP>:8080`
- **MySQL 端口**：`3306`（容器启动时会自动执行 `sql/ry_loadsim_schema.sql` 初始化库表与预置数据）

### 方式 2：Linux 原生部署（Nginx + Jar + MySQL + Systemd）
1. 在 MySQL 中导入数据库脚本：
   ```bash
   mysql -u root -p < /opt/dlmn/sql/ry_loadsim_schema.sql
   ```
2. 使用脚本一键编译、启动并注册开机自启：
   ```bash
   cd /opt/dlmn/deploy
   chmod +x deploy-linux.sh
   export MYSQL_HOST=127.0.0.1 MYSQL_PORT=3306 MYSQL_DB=ry_loadsim MYSQL_USER=root MYSQL_PASS=您的密码
   ./deploy-linux.sh build
   ./deploy-linux.sh start
   ./deploy-linux.sh systemd
   ```
3. 将 `ruoyi-frontend/dist` 配置到宿主机 Nginx（参考 `deploy/nginx.conf`）。
