# 3D 建筑模型建模与接入复用规范

本规范面向后续所有需要接入本项目（`ruoyi-frontend` GIS 首页 + 3D 建筑分层视图）的三维建筑模型（含自建 Blender 模型与外包交付模型）。严格遵循本规范交付后，只需放入模型资产并维护运行时 JSON 配置，**无需修改前端代码即可直接上线复用**。

---

## 一、目录与命名规范（零代码接入结构）

所有建筑模型资产与运行时配置统一放置在 [ruoyi-frontend/public/building-models/](file:///d:/zdmk/dlmn/ruoyi-frontend/public/building-models) 下，每栋建筑独占一个以 `modelId` 命名的子目录：

```text
ruoyi-frontend/public/building-models/
├── registry.json                    # 全局注册表（项目绑定 + 地图落位参数 + 模型索引）
├── gropius_house/                   # 示例建筑（目录名 = modelId）
│   ├── model.glb
│   └── viewer.json
└── <modelId>/                       # 新增楼栋：新建目录即可
    ├── model.glb                    # 建筑三维模型
    └── viewer.json                  # 楼层 / 区域 / 状态 / 展示模式 / 标牌 / 灯光配置
```

- **`modelId` 命名**：仅允许**小写字母 + 数字 + 下划线**（如 `hq_office_8f`、`plant_a_01`），严禁中文、空格及特殊符号，全局唯一。
- **`bindings[].id` 命名**：全局唯一（如 `proj_42_office_8f`）。**上线后禁止随意修改**，因为浏览器 `localStorage` 会以其作为区域状态持久化键。

---

## 二、Blender 建模与导出规范

### 1. 单位、原点与朝向
- **单位与比例**：严格采用 **`1 单位 = 1 米`（真实 1:1 尺度）** 建模。导出前务必对所有对象执行 `Apply All Transforms`（保证缩放为 `(1, 1, 1)`，无负缩放）。
- **世界原点（贴地防漂移）**：
  - 建筑水平投影中心放在世界原点 `(0, 0)`；
  - **一层室外地坪标高严格位于 `Z = 0`**（Blender 为 Z-up，导出 glTF `+Y Up` 后即 `Y = 0`），确保模型落到地图上精准贴地。
- **朝向解耦**：建模时**一律按正交摆正建**（Blender `-Y` 为正南/主立面，导出后为 Three.js `+Z` 朝南、`-Z` 朝北、`+X` 朝东）。真实地块的旋转角度统一通过 `registry.json` 的 `map.headingDeg` 调整，不要在 Blender 里斜着建模。

### 2. glTF 2.0 导出设置
- **导出格式**：`glTF Binary (.glb)`。
- **导出前状态**：必须处于**「完整合拢」**状态，且所有参与展示的集合与网格均取消隐藏。
- **必须勾选**：`+Y Up`、`Apply Modifiers`、Materials 选 `Export`。
- **禁止勾选**：`Cameras`、`Lights`、`Animations`（相机、灯光、动画由前端按 `viewer.json` 统一接管，防止污染场景）。
- **Draco 压缩（已支持，大建筑推荐开启）**：
  - 前端已内置离线 `DRACOLoader`，解码器静态托管在 [public/draco/gltf/](file:///d:/zdmk/dlmn/ruoyi-frontend/public/draco/gltf)，**无需访问外部 CDN**，内网离线环境可直接使用。
  - 中大型多楼层办公楼（如 8 层）导出时建议勾选 `Compression (Draco)`，推荐量化参数：位置 `14 bit`、法线 `10 bit`、UV `12 bit`（既大幅压缩体积，又不损伤建筑直角边精度）。

---

## 三、模型内部层级与节点命名规范

前端 [buildingModelStyler.js](file:///d:/zdmk/dlmn/ruoyi-frontend/src/gis/building/buildingModelStyler.js) 与 [BuildingViewerEngine.js](file:///d:/zdmk/dlmn/ruoyi-frontend/src/gis/building/BuildingViewerEngine.js) 通过节点命名解析楼层控制、状态高亮与玻璃通透效果，建模时须遵守以下约定：

### 1. 楼层控制父节点（用于分层展开与单层显隐）
```text
CTRL_Building_Root          # 总根空节点（可选，位于 0,0,0）
├── CTRL_Floor_1F           # 1F 空节点（位于 0,0,0），下挂 1F 全部结构/软装/区域盒
├── CTRL_Floor_2F           # 2F 空节点（位于 0,0,0），下挂 2F 全部内容
├── ...
├── CTRL_Floor_8F           # 8F 空节点（位于 0,0,0）
├── CTRL_Roof               # 屋顶空节点（位于 0,0,0），下挂屋面/女儿墙/顶楼设备
└── Site_*                  # 场地环境（草坪/道路/围墙），直接挂在根下，不归属楼层
```

> **关键铁律**：所有 `CTRL_*` 空节点在合拢状态下的**局部坐标必须为 `(0, 0, 0)`**，各层实际高度由子网格自身顶点的世界高度体现（例如 2F 地板网格在 `Z = 3.8m`）。前端展开楼层采用绝对赋值 `ctrl.position.y = factor * explodeOffsetY`，若控制空节点本身带有非零坐标，合拢时会发生错位或穿模。

### 2. 场地环境网格（地图自动隐藏）
- 仅用于 3D 详情展示、**不希望压盖真实地图底图**的底板/草坪/配景道路，网格名统一以 **`Site_`** 开头（如 `Site_Ground`、`Site_Lawn`）。
- 在地图视图上会依据 `registry.json` 的 `hideMeshPrefixesOnMap: ["Site_"]` 自动隐藏；进入 3D 详情视图后恢复可勾选显示。

### 3. 可交互状态区域网格（修缮 / 巡检 / 告警 / 能耗高亮）
每个需要状态高亮的区域（`<zoneId>` 需与 `viewer.json` 中的 `zones[].id` 严格一致），挂在对应 `CTRL_Floor_xF` 下，按三段式命名：

| 类型 | 命名格式 | 示例 | 作用 |
| :--- | :--- | :--- | :--- |
| 半透明体积盒 | `Zone_Vol_<zoneId>_<layerTag>` | `Zone_Vol_f3_mr01_3F` | 区域半透明高亮罩，前端自动接管材质 |
| 发光线框 | `Zone_Wire_<zoneId>_<layerTag>` | `Zone_Wire_f3_mr01_3F` | 区域边缘高亮框，支持呼吸闪烁动画 |
| 状态道具（可选） | `Prop_<zoneId>_<layerTag>` | `Prop_stairwell_1F` | 仅在非正常状态时显示的围栏、警示牌等 |

- **`<zoneId>` 后必须紧跟下划线 `_`**（引擎按前缀 `Zone_Vol_${zoneId}_` 匹配），避免前导名称包含歧义。
- **`<layerTag>`（如 `1F`、`2F`、`3F`）** 须与 `viewer.json` 中 `layers[].meshTag`（如 `_1F`、`_2F`、`_3F`）对应，用于跨多层区域在单层隔离查看时按层显隐。

### 4. 玻璃材质命名
- 透明幕墙/隔断玻璃材质名需包含 **`Mat_Glass`**（如 `Mat_Glass_Curtain`、`Mat_Glass_Partition`）；
- 半透磨砂/玻璃砖材质名需同时包含 **`Block`**（如 `Mat_Glass_Block`）；
- 前端会自动关闭其阴影并开启双面半透明混合（`depthWrite: false`），透明度由 `viewer.json` 的 `naming.glassOpacity` / `glassBlockOpacity` 统一控制。

### 5. 面向室内交互与 IoT 的扩展命名约定
后续在多楼层办公楼中接入**房间点击拾取**与 **IoT 设备实时点位**时，统一沿用以下命名规范：
- **房间点击热区**：在对应房间地板上方 `+0.02m`（防止 Z-fighting 闪烁）放置贴地薄片网格，命名为 `SPACE__<spaceId>`（双下划线分隔，如 `SPACE__F03_MR_01`）。
- **IoT 设备锚点**：在设备实际安装位置与高度放置空节点（Empty），挂在对应楼层 `CTRL_Floor_xF` 下，命名为 `IOT__<deviceId>`（如 `IOT__DEV_TH_0301`），由前端读取坐标后以 `InstancedMesh` 或 `CSS2DObject` 统一挂载图标与实时数据牌。

---

## 四、WebGL 性能与轻量化红线

| 指标 | 中小型建筑（2~3 层） | 大型办公楼（6~10 层） | 优化建议 |
| :--- | :--- | :--- | :--- |
| 单 `.glb` 体积（Draco 后） | ≤ 2 MB | ≤ 5~8 MB | 超过 10 MB 建议按楼层拆包加载 |
| 三角面数 | ≤ 5 万面 | ≤ 15~20 万面 | 办公桌椅等重复软装务必使用极简低模 |
| Mesh 对象数量 | ≤ 80 个 | ≤ 200 个 | 同楼层同材质的静态墙体/楼板尽量合并（Join） |
| 单张贴图分辨率 | ≤ 1024×1024 | ≤ 1024×1024（主立面最多 2K） | 优先纯色 PBR + 轻量 JPEG/WebP，禁止 4K PNG |

---

## 五、运行时配置文件编写规范

### 1. [registry.json](file:///d:/zdmk/dlmn/ruoyi-frontend/public/building-models/registry.json) 接入规范
每新增一栋楼，在 `models` 与 `bindings` 中各补充一条记录：
- **精确绑定项目**：正式环境务必填写数据库中的精确数字 **`"projectId"`**；一旦设置了有效 `projectId`，解析逻辑将严格只按 ID 匹配，不会因修改项目名称而失配（`fallbackProjectName` 仅在 `projectId: null` 时用于临时联调）。
- **地图落位微调**：
  - `map.scale`：默认 `1.0`（真实 1:1），不影响进入 3D 分层视图后的 1:1 比例；
  - `map.headingDeg` / `offsetEastM` / `offsetNorthM` / `altitudeOffsetM`：对照底图现场微调，保存刷新即生效；
  - `defaults.dracoDecoderPath`：默认 `"/draco/gltf/"`（离线解码器路径，末尾必须带 `/`）。
- **按体量设置聚焦视距**：
  - 20m 级别小建筑：`focus.amapZoom ≈ 19.3`、`threeDistanceKm ≈ 0.12`；
  - 40m~60m 级别 8 层办公楼：建议设为 `focus.amapZoom ≈ 18.3 ~ 18.8`、`threeDistanceKm ≈ 0.22 ~ 0.30`。

### 2. `viewer.json` 编写规范（大建筑必调项）
可复制 [gropius_house/viewer.json](file:///d:/zdmk/dlmn/ruoyi-frontend/public/building-models/gropius_house/viewer.json) 作为模板修改。接入体量更大的楼栋（如 8 层办公楼）时，**必须同步放大以下 4 组参数**：
1. **`layers[]`**：从顶到底列出（`roof`、`f8` … `f1`、`site`），按展开间距递增设置 `explodeOffsetY`（例如每层间隔 `4.5m ~ 5.5m`）。
2. **`displayModes[]`**：配置合拢、展开及关键单层视图的按钮顺序、图层可见性组合与相机预设 `camera.pos / camera.target`。
3. **裁剪面、雾效与缩放极限**：
   - `camera.far`：从 `260` 放大至 `500 ~ 800`；
   - `controls.minDistance / maxDistance`：建议设为 `12 ~ 160`；
   - `scene.fogNear / fogFar`：建议放大至 `120 ~ 320`，防止高楼层被雾化遮挡。
4. **平行光阴影包围盒（极易遗漏）**：
   - `lights[]` 中主太阳光的 `shadowBounds`（默认 `22` 米半径）需放大至建筑半宽 + 展开高度（如 `45 ~ 65`），`shadowFar` 放大至 `160 ~ 220`，否则阴影会被半途截断。
5. **跨层区域标牌规则**：
   - 贯通多层的区域（如楼梯间）在 `zones[].pins[]` 中配置各层 `role: "layer"` 标牌与 1 个顶部 `role: "collapsed"` 标牌，并设置 `collapsedGuardLayerKey: "roof"`；单层区域只需 1 个 `role: "always"` 标牌。

---

## 六、新模型上线验收清单

1. **资产与配置就位**：`public/building-models/<modelId>/model.glb` 与 `viewer.json` 已放置，JSON 语法合法；若使用 Draco 压缩，确认 `public/draco/gltf/` 解码器完整。
2. **绑定关系锁定**：`registry.json` 已填入目标项目的准确 `projectId` 且 `bindings[].id` 全局唯一。
3. **合拢姿态检查**：进入 3D 建筑视图切至「完整合拢」，各层无缝贴合、无穿模、一层地坪贴齐 `Y = 0`、玻璃通透正常。
4. **展开与阴影检查**：切至「分层展开」及单层隔离视图，楼层与 CSS2D 标牌跟随准确，无阴影裁切与雾效吃字。
5. **状态联动与持久化**：切换区域状态后，告警横幅与 3D 高亮实时更新；返回地图后地图实体同步变色；刷新浏览器后状态保留；点击「恢复默认状态」正常复位。
6. **双地图引擎验证**：分别在**高德 3D** 与**天地图 / 离线底图**下点击「拉近」，核对楼体尺寸、朝向与贴地位置，且点击地图建筑与点击弹窗按钮均可顺利进入 3D 视图。
7. **自动化回归检查**：执行以下测试命令确认配置解析与回归守卫全部通过：
   ```bash
   node --test ruoyi-frontend/src/gis/__tests__/*.test.mjs
   ```
