# 基于若依 (RuoYi-Vue3) 的综合能源负荷模拟与光储荷评估系统

本项目基于 **RuoYi-Vue (Spring Boot 2.7 + MyBatis-Plus + Vue 3 + Pinia + Element Plus + ECharts 5 + MySQL 8.0)** 架构扩展构建，提供**多层级项目树形管理、电力负荷同刻累加与 8760 小时高级时序模拟、热泵负荷与 12 时段电费测算、混凝土屋面多栋楼光伏分批评估与合并、光储荷 8760 小时仿真与 365 天收益外推，以及微电网数字孪生组态画布**全链路能力。

> 📖 **完整架构与运行逻辑文档**：请参见 [docs/SYSTEM_ARCHITECTURE_AND_LOGIC.md](docs/SYSTEM_ARCHITECTURE_AND_LOGIC.md)
> 🚀 **完整生产与本地部署文档**：请参见 [docs/DEPLOYMENT_GUIDE.md](docs/DEPLOYMENT_GUIDE.md)
> ☀️ **纯光伏物理仿真微服务说明**：请参见 [docs/PV_GENERATION_ESTIMATION.md](docs/PV_GENERATION_ESTIMATION.md)

---

## 一、 核心业务中心与功能特性

系统划分为 **6 大一级业务中心**，全系统功率单位统一为 **`kW`**（无 `W`），电量与储能容量单位统一为 **`kWh`**（无 `Wh`）：

1. **项目管理中心 (`/loadsim/project-manage`)**：
   - **项目树形管理**：支持园区/集团分组节点（`GROUP`）与子项目节点（`PROJECT`）多级树形管理，支持工业、商业及带寒暑假的学校（`SCHOOL`）场景策略。
   - **项目树级统计与总表**：自底向上递归汇总全园区或勾选子项目的 8760 基础负荷、屋面光伏推荐容量、光储 8760 仿真 KPI、365 天外推总收益、12 个月序列及 24 小时典型日功率平衡曲线，支持一键导出多 Sheet 汇总 Excel。
   - **工作日历与节假日**：支持按项目独立维护工作日（`WORKDAY`）、非工作日（`NON_WORKDAY`）与学校寒暑假（`VACATION`）。
2. **电力负荷中心 (`/loadsim/raw-import`)**：
   - **电力负荷数据管理**：支持标准 5 列格式（`数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)`）多文件拖拽上传、CSV 文本粘贴、单日 24 点手工录入，以及集中管理从光储测算中心上传归档的 **D列日常基础负荷 (`ELECTRIC_BASE`)** 与 **F列其他扩展负荷 (`ELECTRIC_EXT`)**。
   - **同一时刻负荷累加**：同表计编码自动去重覆盖、不同表计在同一时刻按 `DECIMAL(16,6)` 高精度相加。
   - **数据质量检查**：内置 R0~R7 七类异常检测规则（休息日倒挂、缺测、数量级突变、昼夜倒挂、MAD 离群、负值/僵死、疑似寒暑假），支持自动/人工剔除与典型日修复。
   - **8760 小时时序模拟**：实测日与手工录入日 100% 原值填入；缺失日结合 `STL_FOURIER_AR`（STL 分解 + 4 阶傅里叶日内谐波 + 高斯距离衰减核 + $\text{AR}(1)$ 跨日零点平滑）、`IDW_WEIGHTED`、`NEAREST_COPY` 算法生成完整 8760 小时序列，并支持供电局年总电量（`kWh`）校准。
3. **热泵管理中心 (`/heatpump/data-manage`)**：
   - **热泵负荷数据管理**：分类保存和管理项目热泵负荷时序数据集（`HEAT_PUMP_LOAD`，含光储测算中心 E 列上传自动归档数据）。
   - **热泵策略与电费测算**：独立配置水泵固定功耗（`kW`）、单台热泵主机功率（`kW`）与全年 12 个季节/时段的开机台数策略，结合项目日历与分时/固定电价测算 365 天耗电量（`kWh`）与电费支出（`元`），与光储测算双向同步。
4. **光伏测算中心 (`/loadsim/rooftop-pv` & `/loadsim/pv-storage`)**：
   - **光伏出力数据管理**：分类保存和管理项目光伏基准出力时序曲线（`PV_BASELINE`，含光储测算中心 AE 列上传自动归档数据），提供等效满发利用小时数与单 `kWp` 标幺曲线预览。
   - **混凝土屋面光伏评估**：支持 **单栋评估** 与 **多栋楼分批计算后合并**（支持 `UNIFIED_LOAD` 统一总荷消纳截断与 `INDEPENDENT_LOAD` 分楼独立消纳累加），自动生成 1:1 CAD 矢量排布图纸（`.svg`）与 6 步工程计算公式推导。
   - **光储荷情况测算**：支持 D/E/F/AE 四路可插拔数据源（手动上传数据自动按电力/热泵/光伏分类落库归档），执行 25 列（A~AD）8760 小时逐时仿真、储能削峰+套利状态机调度、三种分账计费口径（`MARGINAL` / `EXCEL_TRANSFER` / `EXCEL_8760_GROSS`）与 365 天日历外推。
5. **组态画布中心 (`/scada-canvas`)**：
   - 支持 2D / 3D 数字孪生微电网组态画布编辑、拓扑连线与项目仿真数据实时绑定展示。
6. **系统管理 (`/system/*`)**：
   - 基于 RBAC 的用户管理、角色权限分配、菜单管理、登录防爆破锁定与操作审计日志。

---

## 二、 工程目录结构

```text
d:\zdmk\dlmn\
├── docs/
│   ├── DEPLOYMENT_GUIDE.md                    # 全功能生产部署、容器编排、数据库迁移与运维指南
│   ├── SYSTEM_ARCHITECTURE_AND_LOGIC.md       # 系统整体实现、菜单架构与核心算法运行逻辑说明书
│   └── PV_GENERATION_ESTIMATION.md            # 纯光伏物理发电量仿真微服务专项说明
├── sql/
│   ├── ry_loadsim_schema.sql                  # MySQL 8.0 全量初始化建表脚本
│   ├── migrate_202611_menu_and_datasets.sql   # 六大中心菜单重构与分类时序数据集表增量迁移脚本
│   └── migrate_202611_weather_grid_index.sql  # 中国区气象网格索引表与光伏发电量测算菜单迁移脚本
├── sample_data/                               # 预置测试负荷表与 187kWp 光伏 8760 基准出力曲线
├── pv-calc-service/                           # FastAPI + pvlib 纯光伏物理仿真微服务与气象下载脚本
├── ruoyi-backend/                             # Spring Boot + MyBatis-Plus 后端工程
├── ruoyi-frontend/                            # Vue 3 + Vite + Element Plus + ECharts 5 + Three.js 前端工程
└── deploy/                                    # Docker Compose 与 Linux 原生部署脚本
```

---

## 三、 快速验证与部署指南

### 1. 本地测试与打包
```bash
# 运行后端全量 41 项单元与集成测试
mvn -f ruoyi-backend/pom.xml test

# 前端生产打包
npm --prefix ruoyi-frontend run build
```

### 2. Docker Compose 一键部署（推荐）
将项目上传至 Linux 服务器（如 `/opt/dlmn`），执行：
```bash
cd /opt/dlmn/deploy
docker compose up -d --build
```
- **前端访问地址**：`http://<服务器IP>:80`
- **后端 API 地址**：`http://<服务器IP>:8080`
- **MySQL 端口**：`3306`（后端启动时 `DataSeedInitializer` 也会自动幂等校验并补齐最新表结构与六大中心菜单）
