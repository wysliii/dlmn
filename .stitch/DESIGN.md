---
name: Smart Energy & Carbon Industrial Control System
colors:
  background: '#f4f6f9'
  on-background: '#0f172a'
  surface: '#ffffff'
  surface-bright: '#ffffff'
  surface-dim: '#e2e8f0'
  surface-container-lowest: '#ffffff'
  surface-container-low: '#f8fafc'
  surface-container: '#f1f5f9'
  surface-container-high: '#e2e8f0'
  surface-container-highest: '#cbd5e1'
  surface-variant: '#f1f5f9'
  on-surface: '#0f172a'
  on-surface-variant: '#334155'
  inverse-surface: '#071429'
  inverse-on-surface: '#f1f5f9'
  inverse-primary: '#93c5fd'
  primary: '#1e40af'
  primary-hover: '#1d4ed8'
  on-primary: '#ffffff'
  primary-container: '#eff6ff'
  on-primary-container: '#1e3a8a'
  primary-fixed: '#dbeafe'
  primary-fixed-dim: '#bfdbfe'
  on-primary-fixed: '#1e3a8a'
  on-primary-fixed-variant: '#1e40af'
  secondary: '#475569'
  on-secondary: '#ffffff'
  secondary-container: '#f1f5f9'
  on-secondary-container: '#334155'
  tertiary: '#0f766e'
  on-tertiary: '#ffffff'
  tertiary-container: '#f0fdfa'
  on-tertiary-container: '#115e59'
  outline: '#cbd5e1'
  outline-variant: '#e2e8f0'
  surface-tint: '#1e40af'
  success: '#059669'
  on-success: '#ffffff'
  success-container: '#ecfdf5'
  warning: '#d97706'
  on-warning: '#ffffff'
  warning-container: '#fffbeb'
  error: '#dc2626'
  on-error: '#ffffff'
  error-container: '#fef2f2'
  on-error-container: '#991b1b'
typography:
  display-md:
    fontFamily: '"PingFang SC", "HarmonyOS Sans SC", "Hiragino Sans GB", "Microsoft YaHei", system-ui, sans-serif'
    fontSize: 22px
    fontWeight: '700'
    lineHeight: 30px
    letterSpacing: -0.01em
  headline-sm:
    fontFamily: '"PingFang SC", "HarmonyOS Sans SC", "Hiragino Sans GB", "Microsoft YaHei", system-ui, sans-serif'
    fontSize: 16px
    fontWeight: '700'
    lineHeight: 24px
    letterSpacing: '0'
  card-title:
    fontFamily: '"PingFang SC", "HarmonyOS Sans SC", "Hiragino Sans GB", "Microsoft YaHei", system-ui, sans-serif'
    fontSize: 14px
    fontWeight: '600'
    lineHeight: 20px
    letterSpacing: '0'
  body-base:
    fontFamily: '"PingFang SC", "HarmonyOS Sans SC", "Hiragino Sans GB", "Microsoft YaHei", system-ui, sans-serif'
    fontSize: 13.5px
    fontWeight: '400'
    lineHeight: 21px
    letterSpacing: '0'
  label-meta:
    fontFamily: '"PingFang SC", "HarmonyOS Sans SC", "Hiragino Sans GB", "Microsoft YaHei", system-ui, sans-serif'
    fontSize: 12px
    fontWeight: '500'
    lineHeight: 16px
    letterSpacing: 0.01em
  kpi-num:
    fontFamily: '"JetBrains Mono", "Cascadia Mono", "SFMono-Regular", Consolas, monospace'
    fontSize: 24px
    fontWeight: '700'
    lineHeight: 30px
    letterSpacing: -0.02em
rounded:
  sm: 4px
  DEFAULT: 6px
  md: 8px
  lg: 10px
  xl: 12px
  full: 9999px
spacing:
  unit: 4px
  xs: 4px
  sm: 8px
  md: 16px
  lg: 20px
  xl: 24px
  gutter: 16px
  margin-mobile: 12px
  margin-desktop: 20px
---

# Design System: 蒙科能碳智慧管理平台 · 旗舰深蓝工业智控规范

## 1. Visual Theme & Atmosphere

本系统是一套面向**源网荷储一体化、光储充测算、8760 小时时序仿真、项目收资与 2D/3D 数字孪生组态**的企业级数字能源工程工作台。视觉气质定位为**旗舰深蓝工业智控风**：以深海藏蓝构建沉稳可靠的系统级导航骨架，以建筑冷灰作为高密度数据与工程表格的静谧承托面，并以克制统一的皇家钴蓝聚焦核心操作与交互焦点。

- **风格参数校准（Taste Spectrum）**：
  - **Density（信息密度）：7 / 10** — 工程测算与台账管理并重，表格、表单与多维度 KPI 卡片紧凑有序，但通过严格 `4px/8px` 节奏留白避免压迫感。
  - **Variance（版式变化）：4 / 10** — 遵循严谨的工业控制秩序：顶部横幅主次分明，主副区域通过比例与留白区分层级，杜绝花哨不对称拼贴。
  - **Motion（动效克制）：4 / 10** — 仅保留基于硬件加速的悬停、切换与微反馈过渡，禁止霓虹外发光与浮夸动画干扰长时间工程作业。
- **核心纠偏原则**：
  - 淘汰此前偏“淡天蓝”的底色（`#e6edf7`）与厚重蓝渐变卡片头（`#f3f7fe -> #e8f0fc`），回归**纯净冷灰底 + 纯白净面 + 1px 精密分割线**的旗舰 SaaS/工控质感。
  - 淘汰所有业务标题、按钮、标签中混用的消费级 Emoji，全面替换为统一规格的 Element Plus 线性工程图标。
  - 彻底清除主按钮上的“AI 荧光蓝外发光阴影”，改为沉稳扁平实体色与微压触感反馈。

---

## 2. Color Palette & Roles

全站严格限定单一主强调色，禁止混入紫色系或高饱和荧光渐变，禁止使用纯黑（`#000000`）。

### Primary Foundation（工程画布与卡片层）
- **Architectural Cool Mist** (`#f4f6f9`) — 全局主工作区画布底色，取代偏蓝的 `#e6edf7`，提升白底卡片与深蓝控件的层次反差。
- **Pure Surface** (`#ffffff`) — 主数据卡片、表单容器、表格行与下拉浮层的纯白背景。
- **Slate Wash** (`#f8fafc`) — 卡片净白头部微灰底、数据表格表头（`th`）、斑马纹奇偶辅助底及只读摘要区块底色。
- **Steel Tint** (`#f1f5f9`) — 嵌套结构面板、分段选择器底槽（`el-segmented`）与悬浮行柔和底色。
- **Whisper Hairline** (`#e2e8f0`) — 卡片外框、卡片头部分割线与表格单元格细线，取代厚重深蓝边框。
- **Precision Border** (`#cbd5e1`) — 输入框、下拉选择器、日期框的默认描边色。

### Deep Navy Chrome（系统级深蓝导航骨架）
- **Abyssal Deep Navy** (`#061328`) — 左侧边栏顶部与底部的深海藏蓝锚点底色。
- **Marine Command Navy** (`#081834`) — 顶部全局导航栏与折叠子菜单浮层的深蓝主底。
- **Deep Slate Navy** (`#0a1e3f`) — 左侧边栏主梯度中段与弹窗深蓝克制标题栏底色（`#0b1e3e`，取消强渐变反差）。
- **Navy Hairline** (`rgba(148, 163, 184, 0.16)`) — 深蓝导航栏与顶栏边界的极细分割线。
- **Ice White** (`#f1f5f9`) — 深蓝导航栏激活态及顶栏主标题文字。
- **Dusk Slate** (`#94a3b8`) — 深蓝导航栏未激活菜单项文字与辅助图标色。

### Single Accent & Interactive（单一旗舰深蓝主色）
- **Imperial Cobalt** (`#1e40af`) — 全站唯一核心主强调色（饱和度克制），用于主提交按钮、横幅左导条、关键数值高亮与核心图标。
- **Active Cobalt** (`#1d4ed8`) — 主按钮悬停态、输入框聚焦边框及激活态文字。
- **Deep Royal Press** (`#1e3a8a`) — 主按钮按下态及深蓝标签文字。
- **Frost Cobalt** (`#eff6ff`) — 侧边栏选中微底、表格选中高亮、横幅图标框浅底及分组树形行淡底。
- **Cobalt Hairline** (`#bfdbfe`) — 朴素主按钮边框与联动提示条细边框。

### Typography & Text Hierarchy（中性墨色阶梯）
- **Obsidian Slate** (`#0f172a`) — 页面标题、卡片主标题、KPI 核心大数字及重要表头文字（取代偏蓝的 `#0f2554`）。
- **Graphite Ink** (`#334155`) — 常规正文、表单输入值、表格内容及项目名称。
- **Steel Gray** (`#475569`) — 数据表格表头文字、字段标签与次级操作文字。
- **Muted Slate** (`#64748b`) — 页面副标题、填写提示、时间戳与辅助说明。
- **Hint Silver** (`#94a3b8`) — 占位符（placeholder）与禁用态辅助字。

### Functional States（工程语义状态色）
- **Grid Emerald** (`#059669` / 浅底 `#ecfdf5` / 边框 `#a7f3d0`) — 正常运行、已完备、校验通过、正收益与绿电消纳指标。
- **Solar Amber** (`#d97706` / 浅底 `#fffbeb` / 边框 `#fde68a`) — 待重算、分组目录节点、草稿提醒与光伏出力辅助强调。
- **Fault Crimson** (`#dc2626` / 浅底 `#fef2f2` / 边框 `#fecaca`) — 异常告警、越权拦截、篡改警告与高危删除确认。

---

## 3. Typography Rules

鉴于项目面向内网/离线工业环境部署，严格禁用需外部 CDN 的 `Inter` 或其他在线字体，禁止在后台界面使用衬线字体与大面积渐变标题文字。

### 字体栈定义
- **UI & 中文主字体栈**：`"PingFang SC", "HarmonyOS Sans SC", "Hiragino Sans GB", "Microsoft YaHei", system-ui, -apple-system, sans-serif`
- **工业数据等宽字体栈**：`"JetBrains Mono", "Cascadia Mono", "SFMono-Regular", Consolas, monospace`

### 字号层级与对齐规则
| 语义层级 | 字号 | 字重 | 行高 | 字距 | 应用场景 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Page Title** | `18px` | `700` (Bold) | `26px` | `-0.01em` | 页面主横幅 `.es-banner-title`（含项目前缀） |
| **Section Title** | `15px` | `600` (SemiBold) | `22px` | `0` | 主工作区卡片头、弹窗标题 |
| **Sub-Card Title** | `14px` | `600` (SemiBold) | `20px` | `0` | 二级模块标题、左侧导航分组标题 |
| **Body & Table** | `13.5px` | `400` / `500` | `21px` | `0` | 表单正文、表格内容、段落说明（正文每行不超过 65 汉字） |
| **Table Header & Label** | `12.5px` | `600` (SemiBold) | `18px` | `0.01em` | 表格表头 `th`、表单项标签、状态徽章文字 |
| **KPI Telemetry Value** | `22px–24px` | `700` (Bold) | `28px` | `-0.02em` | 所有 KPI 指标卡数字，强制启用 `font-variant-numeric: tabular-nums` |

- **高密度数值规范**：凡涉及 `kW`、`kWh`、`kWp`、`万元`、`%`、电价、经纬度、时间戳、IP 地址及日志耗时，均必须启用 `tabular-nums`，确保列对齐与零抖动。

---

## 4. Component Stylings（Vue 3 + Element Plus 映射）

### Buttons
- **主按钮（Primary CTA）**：扁平实体 `Imperial Cobalt (#1e40af)` 背景、`1px solid #1e40af`、`6px` 圆角、纯白文字；**严禁添加荧光发光阴影**。悬停切换为 `#1d4ed8`，按下态施加 `transform: translateY(1px)` 实体反馈。每组操作栏至多突出 1 个主按钮，其余采用朴素或中性描边按钮。
- **朴素按钮（Plain / Secondary）**：`#ffffff` 或 `#eff6ff`（仅用于主次区分）配合 `1px solid #cbd5e1`（或 `#bfdbfe`），悬停浅灰/浅蓝微提亮。
- **行内操作按钮（Link）**：严格保留 Element Plus `link` 形态，不附加背景块或阴影。

### Cards & Panels
- **主卡片（`.el-card` / `.box-card`）**：纯白底 `#ffffff`、`10px` 利落圆角、`1px solid #e2e8f0` 细边框、极克制投影 `0 1px 2px rgba(15, 23, 42, 0.04)`。
- **卡片头部（`.el-card__header`）**：改为 `#ffffff` 或 `#f8fafc` 净底配合 `1px solid #e2e8f0` 底分割线；**淘汰厚重蓝渐变卡片头**。
- **密度降噪规则**：同一卡片内的子分区优先使用 `1px solid #e2e8f0` 分割线与 `16px` 留白隔开，减少“卡片套卡片”的多层重边框堆叠。

### Page Banners (`.es-page-banner`)
- 保留左侧 `3px` 实色深蓝竖条（`#1e40af`），将厚重蓝渐变发光图标块改为轻量工业徽章：**`36px × 36px`、`8px` 圆角、`#eff6ff` 浅蓝底 + `1px solid #bfdbfe` 细框 + `#1e40af` 线性图标**。
- 标题采用 `#0f172a`（`17px`–`18px` 加粗），同一行内附属 Tag 控制在 1~2 个精炼状态徽章，避免彩标堆砌；下方副标题使用 `#64748b`（`13px`），单行至两行以内。

### KPI Telemetry Tiles (`.es-kpi-card`)
- 淘汰顶部 3px 彩色粗条的模板化卡片，改为**极简白底卡片（`#ffffff`、`1px solid #e2e8f0`、`8px` 圆角）**：
  - 顶部标签行左对齐，配 `6px` 语义微圆点指示状态（深蓝/翠绿/琥珀/绯红）；
  - 核心数值区使用 `22px–24px` 等宽加粗数字（`#0f172a` 或对应语义深色）；
  - 底部辅助对比文字使用 `12px` `#64748b`，整体高度一致、呼吸感充足。

### Tables, Forms & Inputs
- **表格（`.el-table`）**：表头背景 `#f8fafc`、文字 `#475569`（`12.5px` `font-weight: 600`）、统一 `1px solid #e2e8f0` 细边线、柔和悬停 `#f8fafc`、当前高亮行 `#eff6ff`；所有数值列右对齐并开启 `tabular-nums`。
- **输入框与选择器**：`6px` 圆角、`1px solid #cbd5e1` 默认边线；聚焦态使用 `1px solid #1d4ed8` + 克制焦点环 `0 0 0 2px rgba(30, 64, 175, 0.14)`。
- **弹窗（`.el-dialog`）**：`12px` 圆角、干净细边框；顶部标题栏改为沉稳单色深蓝 `#0b1e3e`（去掉强对比渐变化），文字纯白 `#ffffff`，关闭图标 `#cbd5e1`（悬停纯白）。

### Navigation Chrome (`App.vue`)
- **左侧栏（`.ruoyi-sidebar`）**：深海藏蓝纵深底（`linear-gradient(180deg, #061328 0%, #091b38 100%)`），激活菜单项采用 `rgba(30, 64, 175, 0.34)` 微底 + 左侧 `3px` 纯净 `#60a5fa` 指示条（去掉过强外发光），未激活文字 `#94a3b8`、悬停 `#e2e8f0`。
- **顶部栏（`.ruoyi-header`）**：沉稳深蓝 `#081834` 配 `1px solid rgba(148, 163, 184, 0.16)` 底分割线；保留简洁项目切换胶囊与用户头像徽章（深蓝 `#1e40af` 实底，取消青绿渐变）。
- **品牌开关兼容**：严格保留 `src/config/brand.js` 中 `SHOW_ENTERPRISE_BRAND` 的切换能力，默认保持中性专业标识「能碳管理平台」。

### Loading & Empty States
- 数据加载优先采用尺寸匹配的 `el-skeleton` 骨架屏或半透明局部遮罩，减少整页空白或孤立小转圈。
- 空状态（`el-empty`）配清晰简短的引导动作按钮（如“导入 24 小时负荷数据”或“初始化模板”），避免仅留干瘪“暂无数据”。

---

## 5. Layout Principles & Scope Isolation

- **网格与节奏**：所有多列指标条、表单分栏、卡片网格均遵循 `4px / 8px` 倍数基准（卡片内边距 `16px`–`20px`，卡片间距 `16px`，表单项垂直间距 `16px`）。
- **主工作区容器**：桌面端主内容区维持 `20px` 外边距，宽屏内容阅读宽度保持呼吸有序；禁用 `calc()` 百分比拼凑布局。
- **响应式折叠**：`< 768px` 时多列横幅、KPI 网格、多栏表单必须自然折叠为单列，保证零横向滚动条，交互按钮高度不低于 `36px`（移动端触控区域不低于 `40px`）。
- **特殊画布隔离保护**：
  - `HomeView.vue`（3D GIS 驾驶舱）及其浮层面板保持独立的深色半透明大屏视觉语境。
  - `ScadaCanvasView.vue`、`Scada3DScene.vue`、`ScadaSymbolNode.vue` 等 2D/3D 组态画布及其 SVG 符号库内部绘图配色与图元尺寸**严禁受全局表单/卡片覆写影响**。

---

## 6. Motion & Interaction

- **缓动与时长**：所有按钮、卡片、导航项与抽屉过渡统一采用 `cubic-bezier(0.22, 1, 0.36, 1)`，时长控制在 `150ms–220ms`。
- **硬件加速原则**：只对 `transform` 和 `opacity` 做过渡或轻量级微交互（如列表切换淡入、按钮微压 feedback），**严禁**对 `width`、`height`、`top`、`left` 执行连续关键帧动画。
- **图表生命周期**：所有 ECharts 容器（含 `v-show` 标签页/抽屉内图表）必须通过 `ResizeObserver` + 可见尺寸校验延迟初始化并响应尺寸变化，彻底杜绝隐藏塌陷与图例重叠。

---

## 7. Anti-Patterns (Banned)

以下设计反模式在阶段二及后续开发中**绝对禁止**：

1. **严禁出现 Emoji**：业务页面标题、按钮、单选按钮、标签、弹窗提示中一律不得使用 Emoji。经源码审计，以下文件残留的 Emoji 必须在阶段二全部替换为 Element Plus 专业线性图标：
   - `PvBaselineDataManageView.vue`（11 处）、`HeatPumpStrategyView.vue`（9 处）、`ScadaCanvasView.vue`（6 处工具/提示文本）、`SurveyFormWorkspace.vue`（5 处）、`ProjectSurveyView.vue`（4 处）、`PvStorageCalculation.vue`（4 处）、`SurveySectionHvacLighting.vue`（3 处）、`SurveyAttachmentsAndStats.vue`（3 处）、`SurveySectionHeating.vue`（3 处）、`RetrofitWorkspaceView.vue`（2 处）、`RooftopPvEvaluationView.vue`（2 处）、`HomeProvincePanel.vue`（1 处）、`BuiltinCurveConfigView.vue`（1 处）、`RawImportView.vue`（1 处）。（SCADA SVG 符号内部若涉及图元标注需核查是否属业务 UI）。
2. **严禁使用 `Inter` 字体**与未本地化的外链字体。
3. **严禁使用纯黑 `#000000`**：最深仅可使用 `#040c1f` / `#061328` 或 `#0f172a`。
4. **严禁霓虹外发光阴影**：不得在按钮、卡片或图标徽章上叠加高饱和蓝/紫荧光 `box-shadow`。
5. **严禁厚重蓝渐变卡片头**：卡片头部不得再用大面积渐变蓝底，保持净白/微灰底配 1px 细线。
6. **严禁色彩与 Tag 滥用**：禁止同一卡片顶部塞满不同高饱和色块或过多彩色 `<el-tag>`，同一标题栏附属标签不超过 2 个且以中性/浅底 `plain` 风格为主。
7. **严禁虚构指标与 AI 套话**：不得编写虚假的“99.98% 在线率”“124ms 响应”等假数据面板或 `SYSTEM // 2026` 类无效装饰字符。

---

## 8. Phase 2 Vue Code Rollout Plan（阶段二代码落地规划）

本规范文档经用户审核确认后，按以下三个批次将设计规范精准落入前端源码，并全程以 `npm run build` 与现有前端单元测试验证零回归：

1. **Batch A — 全局设计系统底座**
   - `ruoyi-frontend/src/styles/energy-theme.css`：切换新色彩 Token（`#f4f6f9` 冷灰画布、`#1e40af` 单一深蓝主色、`#0f172a` 墨色体系）、净白卡片头、极简 KPI 卡、去荧光按钮、细线表格与深蓝克制弹窗头。
   - `ruoyi-frontend/src/App.vue`：同步深海藏蓝侧边栏、深蓝顶栏与中性品牌呈现细节，完善主工作区留白。
2. **Batch B — 项目收资与改造工作台精修**
   - `ProjectSurveyView.vue`、`SurveyFormWorkspace.vue`、`SurveyAttachmentsAndStats.vue`、`SurveySectionHeating.vue`、`SurveySectionHvacLighting.vue`、`SurveyRollupOverview.vue`、`RetrofitWorkspaceView.vue`：全面清除 Emoji、精简顶栏操作优先级、统一分区表单细线排版、升级 6 格 KPI 卡与进度列表质感。
3. **Batch C — 项目管理与光储热泵核心测算页精修**
   - `ProjectManageView.vue`、`ProjectTreeSummaryView.vue`、`PvStorageCalculation.vue`、`PvBaselineDataManageView.vue`、`HeatPumpStrategyView.vue`、`RooftopPvEvaluationView.vue`、`BuiltinCurveConfigView.vue`、`RawImportView.vue`（及巡检系统管理页对齐）：清除全部残留 Emoji，统一 `.es-page-banner`、KPI 卡与核心图表区容器边界。
