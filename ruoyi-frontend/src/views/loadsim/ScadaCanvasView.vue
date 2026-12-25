<template>
  <div class="scada-workspace" :class="{ 'is-fullscreen': isFullscreen, 'is-dark-mode': canvasConfig.theme === 'dark' }">
    <!-- ==================== 顶部工具栏 ==================== -->
    <div class="scada-toolbar">
      <div class="toolbar-left">
        <el-radio-group v-if="canScadaEdit" v-model="mode" size="small" @change="handleModeChange">
          <el-radio-button value="edit">
            <el-icon><EditPen /></el-icon> 编辑
          </el-radio-button>
          <el-radio-button value="preview">
            <el-icon><Monitor /></el-icon> 展示
          </el-radio-button>
        </el-radio-group>
        <el-tag v-else size="small" type="info" effect="plain">只读展示模式</el-tag>

        <el-select
          v-model="currentTemplateId"
          size="small"
          style="width: 225px"
          placeholder="选择组态图 / 模板"
          @change="handleTemplateChange"
        >
          <el-option v-if="canScadaEdit" label="+ 新增组态图..." :value="CREATE_NEW_OPTION_VALUE" />
          <el-option-group v-if="customDiagrams.length > 0" :label="`新增组态图 (${customDiagrams.length})`">
            <el-option
              v-for="diag in customDiagrams"
              :key="diag.id"
              :label="diag.name"
              :value="diag.id"
            />
          </el-option-group>
          <el-option-group label="预置组态基本模板">
            <el-option
              v-for="tpl in PRESET_TEMPLATES"
              :key="tpl.id"
              :label="tpl.name"
              :value="tpl.id"
            />
          </el-option-group>
        </el-select>

        <el-tooltip v-if="canScadaEdit" content="新增空白组态图或复制当前画布新建" placement="bottom">
          <el-button size="small" type="primary" plain @click="openCreateDiagramDialog">
            <el-icon><Plus /></el-icon> 新增
          </el-button>
        </el-tooltip>

        <template v-if="activeCustomDiagram && canScadaEdit">
          <el-tooltip content="编辑当前新增组态图名称" placement="bottom">
            <el-button size="small" plain @click="promptRenameCustomDiagram">
              <el-icon><Edit /></el-icon> 改名
            </el-button>
          </el-tooltip>
          <el-tooltip v-if="canScadaRemove" content="删除当前新增组态图" placement="bottom">
            <el-button size="small" type="danger" plain @click="deleteCurrentCustomDiagram">
              <el-icon><Delete /></el-icon>
            </el-button>
          </el-tooltip>
        </template>

        <template v-if="mode === 'edit' && canScadaEdit">
          <el-radio-group v-model="pointerMode" size="small" style="margin-left: 2px">
            <el-radio-button value="pan" title="拖拽画布平移（按住 Shift 拖拽空白区也可框选）">平移/点选</el-radio-button>
            <el-radio-button value="marquee" title="左键拖拽矩形框选多个图元">框选</el-radio-button>
          </el-radio-group>
          <el-tooltip content="撤销 (Ctrl+Z)" placement="bottom">
            <el-button size="small" :disabled="historyIndex <= 0" @click="undo">
              <el-icon><RefreshLeft /></el-icon>
            </el-button>
          </el-tooltip>
          <el-tooltip content="重做 (Ctrl+Y)" placement="bottom">
            <el-button size="small" :disabled="historyIndex >= historyStack.length - 1" @click="redo">
              <el-icon><RefreshRight /></el-icon>
            </el-button>
          </el-tooltip>
          <el-tooltip content="复制选中图元 (Ctrl+C / V)" placement="bottom">
            <el-button size="small" :disabled="selectedIds.length === 0 && !selectedNode" @click="duplicateSelectedNode">
              <el-icon><CopyDocument /></el-icon>
            </el-button>
          </el-tooltip>
          <el-tooltip v-if="canScadaRemove" content="删除选中元素 (Delete)" placement="bottom">
            <el-button size="small" type="danger" plain :disabled="selectedIds.length === 0 && !selectedId" @click="deleteSelected">
              <el-icon><Delete /></el-icon>
            </el-button>
          </el-tooltip>
        </template>
      </div>

      <div class="toolbar-center">
        <el-button-group size="small">
          <el-button @click="adjustZoom(-0.1)">-</el-button>
          <el-button title="点击适配整幅画布到当前窗口" @click="resetView">{{ Math.round(zoom * 100) }}% 适配</el-button>
          <el-button @click="adjustZoom(0.1)">+</el-button>
        </el-button-group>

        <el-switch
          v-model="canvasConfig.showGrid"
          size="small"
          inline-prompt
          active-text="网格"
          inactive-text="无网"
        />
        <el-switch
          v-model="isDarkTheme"
          size="small"
          inline-prompt
          active-text="深色"
          inactive-text="浅色"
          @change="handleThemeToggle"
        />
        <el-button
          v-if="canScadaEdit"
          size="small"
          :type="canvasConfig.bgImage ? 'primary' : 'default'"
          plain
          title="选择更换画布背景风格、上传背景图并自由裁剪"
          @click="openBgCropDialog"
        >
          <el-icon><Picture /></el-icon> 更换背景
        </el-button>
        <el-popover
          v-if="canScadaEdit"
          placement="bottom"
          :width="320"
          trigger="click"
        >
          <template #reference>
            <el-button size="small" plain title="独立编辑 2D 与 3D 全局字号">
              全局字号
            </el-button>
          </template>
          <div class="font-popover-panel">
            <div class="font-popover-header">
              <span>全局字号设置（2D / 3D 分开）</span>
            </div>
            <el-radio-group v-model="fontEditDimension" size="small" style="width: 100%; margin-bottom: 10px">
              <el-radio-button value="2d">2D 字号</el-radio-button>
              <el-radio-button value="3d">3D 字号</el-radio-button>
            </el-radio-group>
            <el-form label-width="68px" size="small" class="keep-horizontal-form">
              <el-form-item label="全局字号">
                <div class="font-slider-row">
                  <el-slider
                    v-model="activeGlobalUnifiedFontSize"
                    :min="7"
                    :max="32"
                    :step="1"
                    style="flex: 1; margin: 0 8px 0 2px"
                    @change="recordHistory"
                  />
                  <el-input-number
                    v-model="activeGlobalUnifiedFontSize"
                    :min="6"
                    :max="36"
                    :step="1"
                    controls-position="right"
                    style="width: 72px; flex-shrink: 0"
                    @change="recordHistory"
                  />
                </div>
                <div v-if="isActiveGlobalFontSplit" class="font-split-note">
                  当前名称({{ activeGlobalNameFontSize }})与数值({{ activeGlobalValueFontSize }})分别设置，拖动将同步统一
                </div>
              </el-form-item>
              <el-form-item label="名称字号">
                <div class="font-slider-row">
                  <el-slider
                    v-model="activeGlobalNameFontSize"
                    :min="7"
                    :max="32"
                    :step="1"
                    style="flex: 1; margin: 0 8px 0 2px"
                    @change="recordHistory"
                  />
                  <el-input-number
                    v-model="activeGlobalNameFontSize"
                    :min="6"
                    :max="36"
                    :step="1"
                    controls-position="right"
                    style="width: 72px; flex-shrink: 0"
                    @change="recordHistory"
                  />
                </div>
              </el-form-item>
              <el-form-item label="数值字号">
                <div class="font-slider-row">
                  <el-slider
                    v-model="activeGlobalValueFontSize"
                    :min="7"
                    :max="32"
                    :step="1"
                    style="flex: 1; margin: 0 8px 0 2px"
                    @change="recordHistory"
                  />
                  <el-input-number
                    v-model="activeGlobalValueFontSize"
                    :min="6"
                    :max="36"
                    :step="1"
                    controls-position="right"
                    style="width: 72px; flex-shrink: 0"
                    @change="recordHistory"
                  />
                </div>
              </el-form-item>
            </el-form>
            <div class="font-global-actions">
              <el-button size="small" plain @click="resetActiveGlobalFontToDefault">
                恢复默认
              </el-button>
              <el-button size="small" type="primary" plain @click="applyGlobalFontToAllDiagrams">
                应用到全部组态图
              </el-button>
            </div>
            <div v-if="anyNodeHasCustomFontSize" class="font-size-actions" style="margin-top: 6px; margin-bottom: 0">
              <el-button link type="primary" size="small" @click="resetAllNodesCustomFontSize">
                重置本图单图元{{ fontEditDimension === '3d' ? '3D' : '2D' }}字号
              </el-button>
            </div>
          </div>
        </el-popover>
        <el-button
          size="small"
          :type="is3DScene ? 'primary' : 'default'"
          :disabled="canvasMode === 'rawSvg'"
          @click="toggle3DScene"
        >
          {{ is3DScene ? '返回 2D 画布' : '3D 孪生场景' }}
        </el-button>
      </div>

      <div class="toolbar-right">
        <input
          ref="svgFileInputRef"
          type="file"
          accept=".svg"
          style="display: none"
          @change="handleCustomSvgUpload"
        />
        <input
          ref="jsonFileInputRef"
          type="file"
          accept=".json"
          style="display: none"
          @change="handleJsonImport"
        />
        <input
          ref="bgImageFileInputRef"
          type="file"
          accept="image/*"
          style="display: none"
          @change="handleBgImageFileSelect"
        />

        <el-button
          size="small"
          :type="unackedAlarmCount > 0 ? 'danger' : activeAlarms.length > 0 ? 'warning' : 'info'"
          :plain="unackedAlarmCount === 0"
          :class="{ 'alarm-btn-pulse': unackedAlarmCount > 0 }"
          @click="alarmDrawerVisible = true"
        >
          <el-icon><Bell /></el-icon>
          告警{{ activeAlarms.length > 0 ? ` (${unackedAlarmCount || activeAlarms.length})` : '' }}
        </el-button>

        <el-button v-if="canScadaEdit" size="small" type="warning" plain @click="openRawSvgDialog">
          <el-icon><Document /></el-icon> 整图SVG
        </el-button>

        <el-button v-if="canScadaEdit" size="small" type="primary" plain @click="saveToCurrentProject(false)">
          <el-icon><FolderChecked /></el-icon> 保存
        </el-button>

        <el-button v-if="canScadaExport" size="small" type="success" @click="exportSvgFile">
          <el-icon><Download /></el-icon> {{ is3DScene && canvasMode === 'canvas' ? '导出可旋转 3D SVG' : '导出 SVG' }}
        </el-button>

        <el-dropdown v-if="hasMoreScadaActions" trigger="click" @command="handleMoreExportCommand">
          <el-button size="small">
            更多 <el-icon class="el-icon--right"><ArrowDown /></el-icon>
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item v-if="canScadaEdit" command="importSvgSymbol">导入单个 .svg 图元</el-dropdown-item>
              <el-dropdown-item v-if="canScadaExport" command="viewSvgCode">查看/复制 SVG 源码</el-dropdown-item>
              <el-dropdown-item v-if="canScadaExport && is3DScene" command="export3DSvg">导出当前视角 3D SVG</el-dropdown-item>
              <el-dropdown-item v-if="canScadaExport && is3DScene" command="export3DHtml">导出可旋转 3D 网页 (.html)</el-dropdown-item>
              <el-dropdown-item v-if="canScadaExport && is3DScene" command="exportGlb">导出真 3D 模型 (.glb)</el-dropdown-item>
              <el-dropdown-item v-if="canScadaExport" command="exportPng">导出高清 PNG 图片</el-dropdown-item>
              <el-dropdown-item v-if="canScadaExport" divided command="exportJson">导出组态工程 (.json)</el-dropdown-item>
              <el-dropdown-item v-if="canScadaEdit" command="importJson">导入组态工程 (.json)</el-dropdown-item>
              <el-dropdown-item v-if="canScadaRemove" divided command="resetTemplate">
                {{ activeCustomDiagram ? '清空当前新增组态图' : '恢复当前默认模板' }}
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>

        <el-button size="small" @click="toggleFullscreen">
          <el-icon><FullScreen /></el-icon>
          {{ isFullscreen ? '退出' : '全屏' }}
        </el-button>

        <template v-if="isMobile">
          <el-button
            v-if="mode === 'edit'"
            size="small"
            :type="mobileStencilOpen ? 'primary' : 'default'"
            plain
            @click="toggleMobileStencil"
          >
            图元
          </el-button>
          <el-button
            size="small"
            :type="mobileInspectorOpen ? 'primary' : 'default'"
            plain
            @click="toggleMobileInspector"
          >
            属性
          </el-button>
        </template>
      </div>
    </div>

    <!-- ==================== 主体三栏工作区 ==================== -->
    <div class="scada-body">
      <div
        v-if="isMobile && (mobileStencilOpen || mobileInspectorOpen)"
        class="scada-mobile-backdrop"
        @click="closeMobilePanels"
      />

      <!-- 1. 左侧：组态图元组件库 / 图层管理面板 (编辑模式显示) -->
      <aside
        v-show="mode === 'edit'"
        class="scada-stencil"
        :class="{ 'is-mobile-drawer': isMobile, 'is-mobile-open': isMobile && mobileStencilOpen }"
      >
        <div v-if="isMobile" class="mobile-panel-bar">
          <span>图元库与图层</span>
          <el-button size="small" text @click="mobileStencilOpen = false">
            <el-icon><Close /></el-icon> 关闭
          </el-button>
        </div>
        <div class="stencil-tabs">
          <button
            type="button"
            class="stencil-tab-btn"
            :class="{ active: leftPanelTab === 'symbols' }"
            @click="leftPanelTab = 'symbols'"
          >
            图元组件库
          </button>
          <button
            type="button"
            class="stencil-tab-btn"
            :class="{ active: leftPanelTab === 'layers' }"
            @click="leftPanelTab = 'layers'"
          >
            图层管理 ({{ nodes.length }})
          </button>
        </div>

        <template v-if="leftPanelTab === 'symbols'">
          <div class="stencil-search">
            <el-input
              v-model="stencilKeyword"
              size="small"
              clearable
              placeholder="搜索：热泵 / 储能 / 仪表 / 曲线..."
            />
          </div>

          <div class="stencil-list">
            <el-collapse v-model="activeCategories">
              <el-collapse-item
                v-for="cat in filteredCategories"
                :key="cat.key"
                :title="`${cat.title} (${cat.items.length})`"
                :name="cat.key"
              >
                <div class="symbol-grid">
                  <div
                    v-for="item in cat.items"
                    :key="item.type"
                    class="symbol-card"
                    draggable="true"
                    @dragstart="onStencilDragStart($event, item)"
                    @click="addNodeToCenter(item)"
                  >
                    <div class="symbol-preview">
                      <svg
                        :width="68"
                        :height="48"
                        :viewBox="`0 0 ${item.defaultWidth || 160} ${item.defaultHeight || 130}`"
                        preserveAspectRatio="xMidYMid meet"
                      >
                        <ScadaSymbolNode
                          :node="{
                            id: `stencil_${item.type}`,
                            type: item.type,
                            name: item.name,
                            width: item.defaultWidth || 160,
                            height: item.defaultHeight || 130,
                            color: item.color,
                            props: item.defaultProps || {}
                          }"
                          theme="light"
                          :default-name-font-size="13"
                          :default-value-font-size="13"
                          :default-show-symbol-code="canvasConfig.showPrimarySymbolCode"
                        />
                      </svg>
                    </div>
                    <div class="symbol-name">{{ item.name }}</div>
                  </div>
                </div>
              </el-collapse-item>
            </el-collapse>

            <div class="custom-svg-upload-box">
              <el-button size="small" type="primary" plain style="width: 100%" @click="triggerCustomSvgUpload">
                <el-icon><Plus /></el-icon> 上传自定义 .SVG 图元
              </el-button>
              <div class="upload-tip">
                支持导入任意外部 SVG 矢量图标（如特定型号热泵、阀门、一次图），自动转为可编辑组态节点。
              </div>
            </div>
          </div>
        </template>

        <!-- 图层大纲面板 (逆序显示顶层在最上方) -->
        <template v-else>
          <div class="layer-panel-toolbar">
            <el-input v-model="layerKeyword" size="small" clearable placeholder="筛选图层名称 / 位号..." style="flex: 1" />
          </div>
          <div class="layer-panel-list">
            <div v-if="layersReversed.length === 0" class="layer-empty">暂无匹配图元</div>
            <div
              v-for="layerNode in layersReversed"
              :key="`layer_${layerNode.id}`"
              class="layer-item"
              :class="{
                'is-selected': isNodeSelected(layerNode.id),
                'is-hidden-node': layerNode.hidden
              }"
              @click="selectAndFocusLayer($event, layerNode)"
            >
              <span class="layer-color-dot" :style="{ backgroundColor: layerNode.color || '#38bdf8' }" />
              <div class="layer-meta">
                <div class="layer-name" :title="layerNode.name">{{ layerNode.name }}</div>
                <div class="layer-sub">{{ layerNode.props?.code || layerNode.type }}</div>
              </div>
              <div class="layer-actions" @click.stop>
                <button
                  type="button"
                  class="layer-icon-btn"
                  :class="{ 'is-active': layerNode.locked }"
                  :title="layerNode.locked ? '解锁图元' : '锁定位置与尺寸'"
                  @click="toggleNodeLock(layerNode)"
                >
                  {{ layerNode.locked ? '🔒' : '🔓' }}
                </button>
                <button
                  type="button"
                  class="layer-icon-btn"
                  :class="{ 'is-muted': layerNode.hidden }"
                  :title="layerNode.hidden ? '显示图元' : '隐藏图元'"
                  @click="toggleNodeHidden(layerNode)"
                >
                  {{ layerNode.hidden ? '🙈' : '👁' }}
                </button>
                <button type="button" class="layer-icon-btn" title="上移一层" @click="moveNodeLayer(layerNode, 1)">↑</button>
                <button type="button" class="layer-icon-btn" title="下移一层" @click="moveNodeLayer(layerNode, -1)">↓</button>
              </div>
            </div>
          </div>
        </template>
      </aside>

      <!-- 2. 中间：原生 SVG 交互画布 + 底部项目时序仿真控制栏 -->
      <main class="scada-stage-wrapper">
        <!-- 连线操作提示横幅 -->
        <div v-if="connectingState.active" class="connecting-banner" @mousedown.stop>
          <span>
            正在从 <strong>{{ connectingState.sourceNode?.name }}</strong> 拉出连线 · 介质:
          </span>
          <el-select v-model="defaultEdgeMedium" size="small" style="width: 112px">
            <el-option v-for="m in EDGE_MEDIA" :key="m.value" :label="m.label" :value="m.value" />
          </el-select>
          <span>路径:</span>
          <el-select v-model="defaultEdgeLineType" size="small" style="width: 96px">
            <el-option label="正交折线" value="ortho" />
            <el-option label="平滑曲线" value="bezier" />
            <el-option label="直线" value="straight" />
          </el-select>
          <span>线型:</span>
          <el-select v-model="defaultEdgeDashStyle" size="small" style="width: 84px">
            <el-option label="实线" value="solid" />
            <el-option label="虚线" value="dashed" />
            <el-option label="点划线" value="dashdot" />
            <el-option label="点线" value="dotted" />
          </el-select>
          <el-button size="small" link type="warning" @click="cancelConnecting">取消</el-button>
        </div>

        <!-- 多选浮动对齐与分布工具条 (编辑模式下选中 >= 2 项时显示) -->
        <div
          v-if="mode === 'edit' && selectedIds.length >= 2 && !(is3DScene && canvasMode === 'canvas') && canvasMode === 'canvas'"
          class="multi-align-bar"
          @mousedown.stop
        >
          <span class="multi-count-pill">已多选 {{ selectedIds.length }} 项</span>
          <button type="button" class="align-mini-btn" title="左对齐" @click="alignSelected('left')">左齐</button>
          <button type="button" class="align-mini-btn" title="水平居中对齐" @click="alignSelected('centerX')">水平中</button>
          <button type="button" class="align-mini-btn" title="右对齐" @click="alignSelected('right')">右齐</button>
          <span class="align-sep" />
          <button type="button" class="align-mini-btn" title="顶对齐" @click="alignSelected('top')">顶齐</button>
          <button type="button" class="align-mini-btn" title="垂直居中对齐" @click="alignSelected('centerY')">垂直中</button>
          <button type="button" class="align-mini-btn" title="底对齐" @click="alignSelected('bottom')">底齐</button>
          <span class="align-sep" />
          <button
            type="button"
            class="align-mini-btn"
            :disabled="selectedIds.length < 3"
            title="水平等间距分布 (需至少3个图元)"
            @click="distributeSelected('x')"
          >横等距</button>
          <button
            type="button"
            class="align-mini-btn"
            :disabled="selectedIds.length < 3"
            title="垂直等间距分布 (需至少3个图元)"
            @click="distributeSelected('y')"
          >纵等距</button>
          <span v-if="canScadaRemove" class="align-sep" />
          <button type="button" class="align-mini-btn" title="统一设为首个选中图元宽度" @click="equalizeSelected('width')">等宽</button>
          <button type="button" class="align-mini-btn" title="统一设为首个选中图元高度" @click="equalizeSelected('height')">等高</button>
          <button v-if="canScadaRemove" type="button" class="align-mini-btn is-danger" @click="deleteSelected">批量删</button>
        </div>

        <!-- 展示态悬浮遥测提示条 -->
        <div
          v-if="mode === 'preview' && !is3DScene && hoverNode"
          class="showcase-hover-badge"
        >
          <strong>{{ hoverNode.name }}</strong>
          <span v-if="hoverNode.props?.code" class="hover-code">{{ hoverNode.props.code }}</span>
          <span class="hover-val">{{ getNodeQuickSummary(hoverNode) }}</span>
          <span class="hover-hint">双击打开测控面板</span>
        </div>

        <!-- 真 3D WebGL 数字孪生场景视图（保持实例挂载，切换 2D/3D 毫秒级响应且后台自动暂停渲染） -->
        <Scada3DScene
          v-if="hasMounted3D && canvasMode === 'canvas'"
          v-show="is3DScene"
          ref="scada3dRef"
          :active="is3DScene && canvasMode === 'canvas' && isViewActive"
          :nodes="nodes"
          :edges="edges"
          :canvas-config="canvasConfig"
          :selected-id="selectedId"
          :selected-pack-key="activePackKey"
          :can-export="canScadaExport"
          @select-node="handle3DSelectNode"
          @toggle-switch="handle3DToggleSwitch"
          @toggle-door="handleToggleDoor"
          @toggle-all-doors="handleToggleAllDoors"
          @inspect-pack="handleInspectPack"
        />

        <!-- 2D/2.5D 原生 SVG 画布视口 -->
        <div
          v-show="!(is3DScene && canvasMode === 'canvas')"
          ref="viewportRef"
          class="scada-viewport"
          :class="{ 'is-panning': isPanning || (mode === 'preview' && !isPanning), 'is-marquee': mode === 'edit' && pointerMode === 'marquee' }"
          @dragover.prevent
          @drop="onCanvasDrop"
          @wheel.prevent="onCanvasWheel"
          @mousedown="onViewportMouseDown"
          @mousemove="onViewportMouseMove"
          @mouseup="onViewportMouseUp"
          @touchstart="onViewportTouchStart"
          @touchmove="onViewportTouchMove"
          @touchend="onViewportTouchEnd"
          @touchcancel="onViewportTouchEnd"
        >
          <div
            class="scada-canvas-transform"
            :style="{
              width: canvasConfig.width + 'px',
              height: canvasConfig.height + 'px',
              transform: `translate(${pan.x}px, ${pan.y}px) scale(${zoom})`
            }"
          >
            <!-- 模式1：整图 SVG 源码直载模式（直接渲染外部专业 SVG 并允许点选修改测点） -->
            <div
              v-if="canvasMode === 'rawSvg'"
              ref="rawSvgHostRef"
              class="raw-svg-host"
              :style="{ width: canvasConfig.width + 'px', height: canvasConfig.height + 'px' }"
              @click="onRawSvgClick"
            />

            <!-- 模式2：核心原生 SVG 自由拖拽组态根节点（导出 SVG 时直接序列化此 DOM） -->
            <svg
              v-else
              ref="svgRootRef"
              xmlns="http://www.w3.org/2000/svg"
              :width="canvasConfig.width"
              :height="canvasConfig.height"
              :viewBox="`0 0 ${canvasConfig.width} ${canvasConfig.height}`"
              class="scada-svg-root"
            >
              <defs>
                <!-- 大屏深空径向背景光晕 -->
                <radialGradient id="scada-bg-radial" cx="50%" cy="46%" r="72%">
                  <stop offset="0%" stop-color="#0f2547" />
                  <stop offset="55%" stop-color="#09152b" />
                  <stop offset="100%" stop-color="#040914" />
                </radialGradient>
                <!-- 多套可选画布背景预设渐变 -->
                <linearGradient id="scada-bg-ice-blueprint" x1="0%" y1="0%" x2="100%" y2="100%">
                  <stop offset="0%" stop-color="#f8fcff" />
                  <stop offset="55%" stop-color="#f0f9ff" />
                  <stop offset="100%" stop-color="#e0f2fe" />
                </linearGradient>
                <linearGradient id="scada-bg-mint-green" x1="0%" y1="0%" x2="100%" y2="100%">
                  <stop offset="0%" stop-color="#f7fee7" />
                  <stop offset="50%" stop-color="#f0fdf4" />
                  <stop offset="100%" stop-color="#dcfce7" />
                </linearGradient>
                <linearGradient id="scada-bg-warm-paper" x1="0%" y1="0%" x2="100%" y2="100%">
                  <stop offset="0%" stop-color="#fffdf5" />
                  <stop offset="55%" stop-color="#fffbeb" />
                  <stop offset="100%" stop-color="#fef3c7" />
                </linearGradient>
                <linearGradient id="scada-bg-dark-blueprint" x1="0%" y1="0%" x2="100%" y2="100%">
                  <stop offset="0%" stop-color="#0c2647" />
                  <stop offset="55%" stop-color="#081b33" />
                  <stop offset="100%" stop-color="#05101f" />
                </linearGradient>
                <linearGradient id="scada-bg-dark-carbon" x1="0%" y1="0%" x2="100%" y2="100%">
                  <stop offset="0%" stop-color="#1e293b" />
                  <stop offset="55%" stop-color="#0f172a" />
                  <stop offset="100%" stop-color="#030712" />
                </linearGradient>

                <!-- 科技感点阵与蓝图网格图案 -->
                <pattern
                  id="scada-grid-pattern"
                  :width="canvasConfig.gridSize || 20"
                  :height="canvasConfig.gridSize || 20"
                  patternUnits="userSpaceOnUse"
                >
                  <path
                    :d="`M ${canvasConfig.gridSize || 20} 0 L 0 0 0 ${canvasConfig.gridSize || 20}`"
                    fill="none"
                    :stroke="canvasConfig.theme === 'light' ? '#e2e8f0' : '#162744'"
                    stroke-width="0.9"
                  />
                  <circle
                    cx="0"
                    cy="0"
                    r="1"
                    :fill="canvasConfig.theme === 'light' ? '#cbd5e1' : '#25426e'"
                  />
                </pattern>
              </defs>

              <!-- 1. 背景与数字孪生氛围层（含自定义上传与裁剪背景底图） -->
              <rect
                x="0"
                y="0"
                :width="canvasConfig.width"
                :height="canvasConfig.height"
                :fill="canvasBaseFill"
              />
              <image
                v-if="canvasConfig.bgImage"
                :href="canvasConfig.bgImage"
                x="0"
                y="0"
                :width="canvasConfig.width"
                :height="canvasConfig.height"
                :opacity="canvasConfig.bgImageOpacity ?? 0.92"
                :preserveAspectRatio="bgImagePreserveAspectRatio"
                style="pointer-events: none"
              />
              <rect
                v-if="canvasConfig.showGrid"
                x="0"
                y="0"
                :width="canvasConfig.width"
                :height="canvasConfig.height"
                fill="url(#scada-grid-pattern)"
              />
              <!-- 大屏四角 HUD 科技装饰框线 -->
              <path
                v-if="canvasConfig.theme === 'dark'"
                :d="`M 14 54 L 14 14 L 64 14 M ${canvasConfig.width - 64} 14 L ${canvasConfig.width - 14} 14 L ${canvasConfig.width - 14} 54 M 14 ${canvasConfig.height - 54} L 14 ${canvasConfig.height - 14} L 64 ${canvasConfig.height - 14} M ${canvasConfig.width - 64} ${canvasConfig.height - 14} L ${canvasConfig.width - 14} ${canvasConfig.height - 14} L ${canvasConfig.width - 14} ${canvasConfig.height - 54}`"
                fill="none"
                stroke="#38bdf8"
                stroke-opacity="0.45"
                stroke-width="2"
              />

              <!-- 2. 组态 3D 管道与能源潮流连线层 -->
              <g class="scada-edges-layer">
                <g
                  v-for="edge in edges"
                  :key="edge.id"
                  class="scada-edge-group"
                  @mousedown.stop="selectEdge(edge)"
                >
                  <!-- 透明宽点击热区 -->
                  <path
                    :d="computeEdgePath(edge)"
                    fill="none"
                    stroke="transparent"
                    stroke-width="16"
                    style="cursor: pointer"
                  />
                  <!-- 管线柔和投影底衬 -->
                  <path
                    :d="computeEdgePath(edge)"
                    fill="none"
                    :stroke="canvasConfig.theme === 'dark' ? '#020617' : '#cbd5e1'"
                    :stroke-width="(Number(edge.width) || 3) + 4.5"
                    :stroke-opacity="canvasConfig.theme === 'dark' ? 0.65 : 0.42"
                    stroke-linejoin="round"
                    stroke-linecap="round"
                    transform="translate(0, 2)"
                  />
                  <!-- 管道外护套 / 直流连续底线 -->
                  <path
                    v-if="edge.showSheath !== false"
                    :d="computeEdgePath(edge)"
                    fill="none"
                    :stroke="selectedEdge?.id === edge.id ? '#facc15' : edge.color || '#0284c7'"
                    :stroke-width="(Number(edge.width) || 3) + (selectedEdge?.id === edge.id ? 3.5 : 2.2)"
                    :stroke-opacity="resolveEdgeMedium(edge) === 'dc' ? 0.36 : 0.24"
                    stroke-linejoin="round"
                    stroke-linecap="round"
                  />
                  <!-- 动态潮流/水流亮核脉冲线（支持实线/虚线/点划线/点线自由调节） -->
                  <path
                    :d="computeEdgePath(edge)"
                    fill="none"
                    :stroke="selectedEdge?.id === edge.id ? '#facc15' : edge.color || '#0284c7'"
                    :stroke-width="Number(edge.width) || 3"
                    :stroke-dasharray="getEdgeDashArray(edge)"
                    stroke-linejoin="round"
                    stroke-linecap="round"
                    :class="getEdgeFlowClass(edge)"
                  />
                  <!-- 定向箭头粒子 -->
                  <g v-if="edge.animated && resolveEdgeFlowSymbol(edge) === 'arrow'">
                    <polygon
                      points="-6,-4.2 6.5,0 -6,4.2 -2.6,0"
                      fill="#ffffff"
                      :stroke="edge.color || '#f59e0b'"
                      stroke-width="1.6"
                      stroke-linejoin="round"
                    >
                      <animateMotion
                        :path="computeEdgePath(edge)"
                        :dur="edge.speed === 'fast' ? '1.5s' : edge.speed === 'slow' ? '3.8s' : '2.4s'"
                        :keyPoints="edge.direction === 'reverse' ? '1;0' : '0;1'"
                        keyTimes="0;1"
                        :rotate="edge.direction === 'reverse' ? 'auto-reverse' : 'auto'"
                        calcMode="linear"
                        repeatCount="indefinite"
                      />
                    </polygon>
                  </g>
                  <!-- 交变双环光波能量球 -->
                  <g v-else-if="edge.animated && resolveEdgeFlowSymbol(edge) === 'orb'">
                    <g>
                      <circle r="5.2" fill="none" :stroke="edge.color || '#0284c7'" stroke-opacity="0.5" stroke-width="1.3" />
                      <circle r="3.4" fill="#ffffff" :stroke="edge.color || '#0284c7'" stroke-width="2" />
                      <animateMotion
                        :path="computeEdgePath(edge)"
                        :dur="edge.speed === 'fast' ? '1.6s' : edge.speed === 'slow' ? '4.2s' : '2.6s'"
                        :keyPoints="edge.direction === 'reverse' ? '1;0' : '0;1'"
                        keyTimes="0;1"
                        calcMode="linear"
                        repeatCount="indefinite"
                      />
                    </g>
                  </g>
                  <!-- 流线型圆粒子 -->
                  <circle
                    v-else-if="edge.animated && resolveEdgeFlowSymbol(edge) === 'dot'"
                    :r="resolveEdgeMedium(edge) === 'signal' ? 2.6 : 3.8"
                    fill="#ffffff"
                    :stroke="edge.color || '#0284c7'"
                    stroke-width="1.8"
                  >
                    <animateMotion
                      :path="computeEdgePath(edge)"
                      :dur="edge.speed === 'fast' ? '1.6s' : edge.speed === 'slow' ? '4.2s' : '2.6s'"
                      :keyPoints="edge.direction === 'reverse' ? '1;0' : '0;1'"
                      keyTimes="0;1"
                      calcMode="linear"
                      repeatCount="indefinite"
                    />
                  </circle>
                  <!-- 线路介质角标 (AC~ / DC⎓) 与悬浮文字胶囊标签 -->
                  <g
                    v-if="getEdgePillData(edge).visible"
                    :transform="`translate(${computeEdgeMidpoint(edge).x}, ${computeEdgeMidpoint(edge).y})`"
                  >
                    <rect
                      :x="-getEdgePillData(edge).totalW / 2"
                      y="-10"
                      :width="getEdgePillData(edge).totalW"
                      height="20"
                      rx="10"
                      :fill="canvasConfig.theme === 'dark' ? '#091122' : '#ffffff'"
                      fill-opacity="0.96"
                      :stroke="edge.color || '#0284c7'"
                      stroke-width="1.1"
                    />
                    <g v-if="getEdgePillData(edge).showBadge">
                      <rect
                        :x="-getEdgePillData(edge).totalW / 2 + 3"
                        y="-7.5"
                        :width="getEdgePillData(edge).badgeW"
                        height="15"
                        rx="7.5"
                        :fill="canvasConfig.theme === 'dark' ? edge.color || '#0284c7' : getEdgePillData(edge).badgeBg"
                        :fill-opacity="canvasConfig.theme === 'dark' ? 0.28 : 1"
                      />
                      <text
                        :x="-getEdgePillData(edge).totalW / 2 + 3 + getEdgePillData(edge).badgeW / 2"
                        y="3.2"
                        :fill="canvasConfig.theme === 'dark' ? '#f8fafc' : getEdgePillData(edge).badgeText"
                        font-size="8.8"
                        font-weight="800"
                        text-anchor="middle"
                      >
                        {{ getEdgePillData(edge).badge }}
                      </text>
                    </g>
                    <text
                      v-if="getEdgePillData(edge).text"
                      :x="getEdgePillData(edge).textX"
                      y="3.3"
                      :fill="canvasConfig.theme === 'dark' ? '#e2e8f0' : '#1e293b'"
                      font-size="10"
                      font-weight="600"
                      text-anchor="middle"
                    >
                      {{ getEdgePillData(edge).text }}
                    </text>
                  </g>
                </g>

                <!-- 正在拖拽连线时的临时预览线 -->
                <path
                  v-if="connectingState.active"
                  class="scada-editor-only"
                  :d="`M ${connectingState.startX} ${connectingState.startY} L ${connectingState.currX} ${connectingState.currY}`"
                  fill="none"
                  stroke="#38bdf8"
                  stroke-width="2.5"
                  stroke-dasharray="6 4"
                />
              </g>

              <!-- 3. 组态设备图元层 -->
              <g class="scada-nodes-layer">
                <g
                  v-for="node in visibleNodes"
                  :key="node.id"
                  :transform="`translate(${node.x}, ${node.y}) rotate(${node.rotation || 0}, ${node.width / 2}, ${node.height / 2})`"
                  class="scada-node-wrapper"
                  :style="{ cursor: mode === 'edit' ? (node.locked ? 'not-allowed' : 'move') : 'pointer' }"
                  @mousedown.stop="onNodeMouseDown($event, node)"
                  @mouseup="onNodeMouseUp($event, node)"
                  @click.stop="onNodeClick(node)"
                  @dblclick.stop="onNodeDblClick(node)"
                  @mouseenter="hoverNode = node"
                  @mouseleave="hoverNode = null"
                >
                  <!-- 矢量图元本体 (含实时告警红色脉冲遮罩) -->
                  <ScadaSymbolNode
                    :node="node"
                    :theme="canvasConfig.theme"
                    :is-alarming="alarmingNodeIdSet.has(node.id)"
                    :default-name-font-size="canvasConfig.nameFontSize"
                    :default-value-font-size="canvasConfig.valueFontSize"
                    :default-show-symbol-code="canvasConfig.showPrimarySymbolCode"
                    :editable="mode === 'edit'"
                    @toggle-door="handleToggleDoor"
                    @inspect-pack="handleInspectPack"
                    @start-label-drag="handleStartLabelDrag"
                  />

                  <!-- 编辑模式下的选中高亮框、锁定标、缩放手柄与连接端口 -->
                  <g v-if="mode === 'edit'" class="scada-editor-only">
                    <rect
                      v-if="isNodeSelected(node.id)"
                      x="-3"
                      y="-3"
                      :width="node.width + 6"
                      :height="node.height + 6"
                      rx="8"
                      fill="none"
                      :stroke="node.locked ? '#f59e0b' : '#38bdf8'"
                      stroke-width="1.8"
                      stroke-dasharray="5 3"
                    />

                    <!-- 锁定标志角标 -->
                    <g v-if="node.locked" transform="translate(2, 2)">
                      <rect x="0" y="0" width="18" height="16" rx="4" fill="#f59e0b" fill-opacity="0.9" />
                      <text x="9" y="11.5" font-size="10" text-anchor="middle" fill="#0f172a">🔒</text>
                    </g>

                    <!-- 四角缩放控制手柄 (单选且未锁定时显示) -->
                    <template v-if="selectedIds.length === 1 && selectedNode?.id === node.id && !node.locked">
                      <rect
                        v-for="handle in getResizeHandles(node)"
                        :key="handle.dir"
                        :x="handle.x - 4.5"
                        :y="handle.y - 4.5"
                        width="9"
                        height="9"
                        rx="2"
                        fill="#ffffff"
                        stroke="#0284c7"
                        stroke-width="1.5"
                        :style="{ cursor: handle.cursor }"
                        @mousedown.stop="onResizeHandleMouseDown($event, node, handle.dir)"
                      />
                    </template>

                    <!-- 连接桩锚点 (Ports) -->
                    <circle
                      v-for="port in getNodePorts(node)"
                      :key="port.id"
                      :cx="port.rx * node.width"
                      :cy="port.ry * node.height"
                      :r="connectingState.active || isNodeSelected(node.id) ? (node.type === 'sym_line' ? 4.8 : 5.5) : 4"
                      class="scada-port-dot"
                      :fill="canvasConfig.theme === 'dark' ? '#0f172a' : '#ffffff'"
                      :stroke="canvasConfig.theme === 'dark' ? '#38bdf8' : '#0284c7'"
                      stroke-width="2"
                      @mousedown.stop="onPortMouseDown($event, node, port)"
                      @mouseup.stop="onPortMouseUp($event, node, port)"
                    />
                  </g>
                </g>
              </g>

              <!-- 4. 编辑模式对齐辅助线、直线吸着环与矩形框选框 -->
              <g v-if="mode === 'edit'" class="scada-editor-only">
                <g v-if="connectingState.active && connectingState.snapLine" style="pointer-events: none">
                  <circle
                    :cx="connectingState.snapLine.x"
                    :cy="connectingState.snapLine.y"
                    r="8"
                    fill="#38bdf8"
                    fill-opacity="0.22"
                    stroke="#0ea5e9"
                    stroke-width="2"
                  />
                  <circle
                    :cx="connectingState.snapLine.x"
                    :cy="connectingState.snapLine.y"
                    r="3.2"
                    fill="#0284c7"
                  />
                </g>
                <line
                  v-if="alignGuides.x !== null"
                  :x1="alignGuides.x"
                  y1="0"
                  :x2="alignGuides.x"
                  :y2="canvasConfig.height"
                  stroke="#f43f5e"
                  stroke-width="1.2"
                  stroke-dasharray="4 4"
                />
                <line
                  v-if="alignGuides.y !== null"
                  x1="0"
                  :y1="alignGuides.y"
                  :x2="canvasConfig.width"
                  :y2="alignGuides.y"
                  stroke="#f43f5e"
                  stroke-width="1.2"
                  stroke-dasharray="4 4"
                />
                <rect
                  v-if="marqueeState.active"
                  :x="marqueeRect.x"
                  :y="marqueeRect.y"
                  :width="marqueeRect.w"
                  :height="marqueeRect.h"
                  fill="rgba(56, 189, 248, 0.14)"
                  stroke="#38bdf8"
                  stroke-width="1.5"
                  stroke-dasharray="5 3"
                />
              </g>
            </svg>
          </div>

          <!-- 鹰眼导航缩略图（锚定在视口容器右下角，永不遮挡底部仿真栏） -->
          <ScadaMinimap
            v-if="canvasMode === 'canvas'"
            :nodes="nodes"
            :selected-ids="selectedIds"
            :alarming-ids="Array.from(alarmingNodeIdSet)"
            :canvas-width="canvasConfig.width"
            :canvas-height="canvasConfig.height"
            :pan-x="pan.x"
            :pan-y="pan.y"
            :zoom="zoom"
            :viewport-width="viewportSize.width"
            :viewport-height="viewportSize.height"
            :theme="canvasConfig.theme"
            :bg-color="canvasConfig.bgColor"
            :bg-image="canvasConfig.bgImage"
            :bg-image-opacity="canvasConfig.bgImageOpacity"
            :bg-image-fit="canvasConfig.bgImageFit"
            @mousedown.stop
            @wheel.stop
            @pan-to="handleMinimapPan"
            @fit-canvas="resetView"
          />
        </div>

        <!-- 底部：当前项目 24 小时负荷时序驱动仿真栏 -->
        <div class="scada-sim-bar">
          <div class="sim-bar-left">
            <el-tag size="small" type="primary" :effect="canvasConfig.theme === 'dark' ? 'dark' : 'light'">
              关联项目：{{ projectStore.currentProject?.projectName || '默认示范项目' }}
            </el-tag>
            <el-button
              size="small"
              :type="isSimPlaying ? 'warning' : 'success'"
              @click="toggleSimPlayback"
            >
              <el-icon><VideoPlay v-if="!isSimPlaying" /><VideoPause v-else /></el-icon>
              {{ isSimPlaying ? '暂停时序仿真' : '24h负荷联动回放' }}
            </el-button>
            <el-button size="small" plain @click="syncProjectLoadCurve(false)">
              同步项目实测/模拟负荷
            </el-button>
            <el-tag size="small" type="info" effect="plain">
              数据源：{{ syncSourceLabel }}
            </el-tag>
          </div>

          <div class="sim-bar-slider">
            <span class="time-badge">{{ String(simHour).padStart(2, '0') }}:00</span>
            <el-slider
              v-model="simHour"
              :min="0"
              :max="23"
              :step="1"
              :format-tooltip="(val) => `${String(val).padStart(2, '0')}:00 时刻组态潮流`"
              @input="applyHourlySimulation(simHour)"
            />
          </div>

          <div class="sim-bar-right">
            <span>节点: <strong>{{ nodes.length }}</strong></span>
            <span>管线: <strong>{{ edges.length }}</strong></span>
          </div>
        </div>
      </main>

      <!-- 3. 右侧：组态属性配置与数据修改面板 -->
      <aside
        class="scada-inspector"
        :class="{ 'is-mobile-drawer': isMobile, 'is-mobile-open': isMobile && mobileInspectorOpen }"
      >
        <div v-if="isMobile" class="mobile-panel-bar">
          <span>属性与测控面板</span>
          <el-button size="small" text @click="mobileInspectorOpen = false">
            <el-icon><Close /></el-icon> 关闭
          </el-button>
        </div>
        <!-- 0. 整图 SVG 源码模式：测点实时编辑面板 -->
        <template v-if="canvasMode === 'rawSvg'">
          <div class="inspector-header">
            <span>整图 SVG 测点实时编辑</span>
            <el-tag size="small" type="warning">{{ rawSvgBindings.length }} 个测点</el-tag>
          </div>
          <div class="inspector-content">
            <div style="margin-bottom: 10px; display: flex; gap: 6px">
              <el-input
                v-model="rawSvgSearch"
                size="small"
                clearable
                placeholder="筛选测点 ID 或文字..."
              />
              <el-button size="small" type="primary" plain @click="exitRawSvgMode">返回画布</el-button>
            </div>
            <div v-if="filteredRawSvgBindings.length === 0" style="color: #909399; font-size: 12px; padding: 12px 0">
              未检测到带 id 的文本/指示灯测点，可直接点击「导出 SVG」。
            </div>
            <div
              v-for="item in filteredRawSvgBindings"
              :key="item.id"
              class="raw-binding-card"
              :class="{ 'is-active': selectedRawBindingId === item.id }"
              @click="selectedRawBindingId = item.id"
            >
              <div class="raw-binding-top">
                <span class="raw-binding-id">#{{ item.id }}</span>
                <el-tag size="small" effect="plain">{{ item.tagName }}</el-tag>
              </div>
              <div v-if="item.isText" style="margin-top: 6px; display: flex; gap: 6px; align-items: center">
                <el-input
                  v-model="item.text"
                  size="small"
                  @input="applyRawBindingChange(item)"
                />
                <el-color-picker
                  v-model="item.color"
                  size="small"
                  @change="applyRawBindingChange(item)"
                />
              </div>
              <div v-else style="margin-top: 6px; display: flex; gap: 8px; align-items: center">
                <span style="font-size: 11px; color: #606266">状态/填充色：</span>
                <el-color-picker
                  v-model="item.color"
                  size="small"
                  @change="applyRawBindingChange(item)"
                />
              </div>
            </div>
          </div>
        </template>

        <!-- A. 选中图元节点时：修改组态设备属性 -->
        <template v-else-if="selectedNode">
          <div class="inspector-header">
            <span>图元属性与基本组态修改</span>
            <el-tag size="small" type="primary">{{ selectedNode.type }}</el-tag>
          </div>

          <div class="inspector-content">
            <el-form :disabled="!canScadaEdit" label-width="82px" size="small" class="keep-horizontal-form">
              <div class="section-title">基础标识与外观</div>
              <el-form-item label="设备名称">
                <el-input v-model="selectedNode.name" @change="recordHistory" />
              </el-form-item>
              <el-form-item v-if="selectedNode.type !== 'text_label'" label="字号维度">
                <el-radio-group v-model="fontEditDimension" size="small">
                  <el-radio-button value="2d">2D 字号</el-radio-button>
                  <el-radio-button value="3d">3D 字号</el-radio-button>
                </el-radio-group>
              </el-form-item>
              <el-form-item
                v-if="selectedNode.type !== 'text_label'"
                :label="fontEditDimension === '3d' ? '3D 名称字号' : '2D 名称字号'"
              >
                <div class="font-slider-row">
                  <el-slider
                    v-model="selectedNameFontSizeModel"
                    :min="7"
                    :max="32"
                    :step="1"
                    style="flex: 1; margin: 0 8px 0 2px"
                    @change="recordHistory"
                  />
                  <el-input-number
                    v-model="selectedNameFontSizeModel"
                    :min="6"
                    :max="42"
                    :step="1"
                    controls-position="right"
                    style="width: 72px; flex-shrink: 0"
                    @change="recordHistory"
                  />
                </div>
              </el-form-item>
              <el-form-item
                v-if="!['text_label', 'zone_platform'].includes(selectedNode.type)"
                :label="fontEditDimension === '3d' ? '3D 数值字号' : '2D 数值字号'"
              >
                <div class="font-slider-row">
                  <el-slider
                    v-model="selectedValueFontSizeModel"
                    :min="7"
                    :max="36"
                    :step="1"
                    style="flex: 1; margin: 0 8px 0 2px"
                    @change="recordHistory"
                  />
                  <el-input-number
                    v-model="selectedValueFontSizeModel"
                    :min="6"
                    :max="42"
                    :step="1"
                    controls-position="right"
                    style="width: 72px; flex-shrink: 0"
                    @change="recordHistory"
                  />
                </div>
              </el-form-item>
              <div v-if="hasNodeCustomFontSize || selectedIds.length >= 2" class="font-size-actions">
                <el-button
                  v-if="hasNodeCustomFontSize"
                  link
                  type="primary"
                  size="small"
                  @click="resetSelectedNodeFontSize"
                >恢复{{ fontEditDimension === '3d' ? '3D' : '2D' }}全局字号</el-button>
                <el-button
                  v-if="selectedIds.length >= 2"
                  link
                  type="success"
                  size="small"
                  @click="applySelectedFontSizeToMulti"
                >应用{{ fontEditDimension === '3d' ? '3D' : '2D' }}字号到已选 {{ selectedIds.length }} 项</el-button>
              </div>
              <el-form-item label="设备编号">
                <el-input v-model="selectedNode.props.code" placeholder="如 PDS-01 / HP-01" @change="recordHistory" />
              </el-form-item>
              <el-form-item v-if="selectedNode.props.badgeText !== undefined" label="顶部标识">
                <el-input v-model="selectedNode.props.badgeText" @change="recordHistory" />
              </el-form-item>
              <el-form-item label="主题颜色">
                <div class="color-picker-row">
                  <el-color-picker v-model="selectedNode.color" @change="recordHistory" />
                  <div class="quick-colors">
                    <span
                      v-for="c in ['#3b82f6', '#10b981', '#f59e0b', '#ef4444', '#1e3a8a', '#06b6d4', '#eab308']"
                      :key="c"
                      class="color-swatch"
                      :style="{ background: c }"
                      @click="selectedNode.color = c; recordHistory()"
                    />
                  </div>
                </div>
              </el-form-item>

              <el-form-item label="坐标 (X/Y)">
                <div class="inline-inputs">
                  <el-input-number v-model="selectedNode.x" :step="10" controls-position="right" @change="recordHistory" />
                  <el-input-number v-model="selectedNode.y" :step="10" controls-position="right" @change="recordHistory" />
                </div>
              </el-form-item>
              <el-form-item label="尺寸 (宽/高)">
                <div class="inline-inputs">
                  <el-input-number v-model="selectedNode.width" :min="30" :max="1400" :step="10" controls-position="right" @change="recordHistory" />
                  <el-input-number v-model="selectedNode.height" :min="24" :max="900" :step="10" controls-position="right" @change="recordHistory" />
                </div>
              </el-form-item>
              <el-form-item label="旋转角度">
                <el-slider v-model="selectedNode.rotation" :min="-180" :max="180" :step="15" show-stops @change="recordHistory" />
              </el-form-item>

              <div class="section-title">运行状态与实时遥测数据</div>
              <el-form-item label="运行状态">
                <el-radio-group v-model="selectedNode.props.status" @change="handleNodeStatusChange">
                  <el-radio-button value="RUNNING">
                    {{
                      isBreakerType(selectedNode.type)
                        ? '合闸导通'
                        : selectedNode.type === 'onoff_valve'
                          ? '开启导通'
                          : '运行'
                    }}
                  </el-radio-button>
                  <el-radio-button value="STOPPED">
                    {{
                      isBreakerType(selectedNode.type)
                        ? '分闸断开'
                        : selectedNode.type === 'onoff_valve'
                          ? '关闭截断'
                          : '停机'
                    }}
                  </el-radio-button>
                  <el-radio-button value="ALARM">故障告警</el-radio-button>
                </el-radio-group>
              </el-form-item>

              <el-form-item v-if="selectedNode.props.activePower !== undefined" label="实时主数值">
                <div class="inline-inputs">
                  <el-input-number
                    v-model="selectedNode.props.activePower"
                    :precision="1"
                    :step="10"
                    controls-position="right"
                    style="flex: 2"
                  />
                  <el-input v-model="selectedNode.props.unit" placeholder="单位" style="flex: 1" />
                </div>
              </el-form-item>

              <!-- 配电室专属参数 -->
              <template v-if="selectedNode.type === 'distribution_room'">
                <el-form-item label="电压等级">
                  <el-input v-model="selectedNode.props.voltage" />
                </el-form-item>
                <el-form-item label="无功功率">
                  <el-input-number v-model="selectedNode.props.reactivePower" :step="10" style="width: 100%" />
                </el-form-item>
                <el-form-item label="环境室温(℃)">
                  <el-input-number v-model="selectedNode.props.temperature" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
              </template>

              <!-- 10kV成套高压开关柜列专属参数 -->
              <template v-if="selectedNode.type === 'hv_switchgear'">
                <el-form-item label="电压等级">
                  <el-input v-model="selectedNode.props.voltage" />
                </el-form-item>
                <el-form-item label="母线电流(A)">
                  <el-input-number v-model="selectedNode.props.current" :precision="1" :step="10" style="width: 100%" />
                </el-form-item>
                <el-form-item label="柜体面数">
                  <el-input-number v-model="selectedNode.props.cabinets" :min="1" :max="12" :step="1" style="width: 100%" />
                </el-form-item>
              </template>

              <!-- 水平母线排 / 竖向主母线专属参数（含名称与数值自由位置偏移） -->
              <template v-if="isBusbarType(selectedNode.type)">
                <el-form-item label="电压/显示值">
                  <el-input v-model="selectedNode.props.voltage" placeholder="如 0.4kV / 380V" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="系统频率(Hz)">
                  <el-input-number v-model="selectedNode.props.frequency" :precision="2" :min="0" :step="0.5" style="width: 100%" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="母线电流(A)">
                  <el-input-number v-model="selectedNode.props.current" :precision="1" :min="0" :step="10" style="width: 100%" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="3D 柜体面数">
                  <el-input-number v-model="selectedNode.props.cabinets" :min="3" :max="10" :step="1" placeholder="自动" style="width: 100%" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="名称偏移(X/Y)">
                  <div class="inline-inputs">
                    <el-input-number v-model="selectedNode.props.nameOffsetX" :step="5" controls-position="right" @change="recordHistory" />
                    <el-input-number v-model="selectedNode.props.nameOffsetY" :step="5" controls-position="right" @change="recordHistory" />
                  </div>
                </el-form-item>
                <el-form-item label="数值偏移(X/Y)">
                  <div class="inline-inputs">
                    <el-input-number v-model="selectedNode.props.valueOffsetX" :step="5" controls-position="right" @change="recordHistory" />
                    <el-input-number v-model="selectedNode.props.valueOffsetY" :step="5" controls-position="right" @change="recordHistory" />
                  </div>
                </el-form-item>
                <div class="font-size-actions">
                  <el-button link type="primary" size="small" @click="resetBusbarLabelOffsets(selectedNode)">
                    复位名称与数值位置（支持画布直接拖动）
                  </el-button>
                </div>
              </template>

              <!-- 光伏专属参数 -->
              <template v-if="selectedNode.type === 'pv_array'">
                <el-form-item label="辐照(W/m²)">
                  <el-input-number v-model="selectedNode.props.irradiance" :step="20" style="width: 100%" />
                </el-form-item>
                <el-form-item label="日发电(kWh)">
                  <el-input-number v-model="selectedNode.props.dailyEnergy" :step="50" style="width: 100%" />
                </el-form-item>
              </template>

              <!-- 风电专属参数 -->
              <template v-if="selectedNode.type === 'wind_turbine'">
                <el-form-item label="实时风速(m/s)">
                  <el-input-number v-model="selectedNode.props.windSpeed" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
                <el-form-item label="风轮转速(rpm)">
                  <el-input-number v-model="selectedNode.props.rpm" :step="1" style="width: 100%" />
                </el-form-item>
              </template>

              <!-- 储能专属参数 -->
              <template
                v-if="
                  [
                    'bess_skid',
                    'stacked_battery',
                    'ci_ess_cabinet',
                    'liquid_bess_container',
                    'ac_bess_container',
                    'bess_rack_container',
                    'battery_rack',
                    'lfp_cell'
                  ].includes(selectedNode.type)
                "
              >
                <el-form-item label="充放电状态">
                  <el-select v-model="selectedNode.props.chargeMode" style="width: 100%">
                    <el-option label="放电削峰 (DISCHARGE)" value="DISCHARGE" />
                    <el-option label="谷电充电 (CHARGE)" value="CHARGE" />
                    <el-option label="热备待机 (STANDBY)" value="STANDBY" />
                  </el-select>
                </el-form-item>
                <el-form-item label="电量 SOC(%)">
                  <el-slider v-model="selectedNode.props.soc" :min="0" :max="100" />
                </el-form-item>
                <el-form-item label="额定容量(kWh)">
                  <el-input-number v-model="selectedNode.props.capacity" :step="100" style="width: 100%" />
                </el-form-item>
                <el-form-item v-if="['stacked_battery', 'battery_rack'].includes(selectedNode.type)" label="堆叠/插箱层数">
                  <el-input-number v-model="selectedNode.props.modules" :min="1" :max="12" :step="1" style="width: 100%" />
                </el-form-item>
                <el-form-item v-if="selectedNode.type === 'bess_rack_container'" label="并联电池簇数">
                  <el-input-number v-model="selectedNode.props.clusters" :min="1" :max="12" :step="1" style="width: 100%" />
                </el-form-item>
                <el-form-item v-if="['battery_rack', 'lfp_cell'].includes(selectedNode.type)" label="额定电压">
                  <el-input v-model="selectedNode.props.voltage" />
                </el-form-item>
                <el-form-item v-if="hasCabinetDoor(selectedNode.type)" label="柜门开关">
                  <div style="display: flex; align-items: center; gap: 8px; width: 100%">
                    <el-switch
                      :model-value="isNodeDoorOpened(selectedNode)"
                      active-text="已开门"
                      inactive-text="已关门"
                      @change="(val) => handleToggleDoor(selectedNode, val)"
                    />
                    <el-button size="small" type="primary" plain @click="handleInspectPack({ node: selectedNode, clusterIdx: 1, packIdx: 1 })">
                      查看电芯
                    </el-button>
                  </div>
                </el-form-item>
                <el-form-item v-if="selectedNode.type === 'lfp_cell'" label="电芯诊断">
                  <el-button size="small" type="primary" plain style="width: 100%" @click="handleInspectPack({ node: selectedNode, clusterIdx: 1, packIdx: 1 })">
                    查看单体电芯工况详情
                  </el-button>
                </el-form-item>
                <el-form-item v-if="selectedNode.props.pcsTemp !== undefined" label="PCS腔温(℃)">
                  <el-input-number v-model="selectedNode.props.pcsTemp" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
              </template>

              <!-- 充电桩专属参数 -->
              <template v-if="selectedNode.type === 'ev_charger'">
                <el-form-item label="在充枪数">
                  <el-input-number v-model="selectedNode.props.activeGuns" :min="0" :max="selectedNode.props.totalGuns || 32" style="width: 100%" />
                </el-form-item>
                <el-form-item label="总充电枪数">
                  <el-input-number v-model="selectedNode.props.totalGuns" :min="1" :max="64" style="width: 100%" />
                </el-form-item>
              </template>

              <!-- 热泵专属参数 -->
              <template v-if="selectedNode.type === 'heat_pump'">
                <el-form-item label="能效比 COP">
                  <el-input-number v-model="selectedNode.props.cop" :precision="2" :step="0.1" style="width: 100%" />
                </el-form-item>
                <el-form-item label="供水温度(℃)">
                  <el-input-number v-model="selectedNode.props.supplyTemp" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
                <el-form-item label="回水温度(℃)">
                  <el-input-number v-model="selectedNode.props.returnTemp" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
              </template>

              <!-- 变压器专属参数 -->
              <template v-if="selectedNode.type === 'oil_transformer'">
                <el-form-item v-if="selectedNode.props.voltage !== undefined" label="电压等级">
                  <el-input v-model="selectedNode.props.voltage" />
                </el-form-item>
                <el-form-item label="负载率(%)">
                  <el-slider v-model="selectedNode.props.loadRate" :min="0" :max="120" />
                </el-form-item>
                <el-form-item label="油温/绕组温度">
                  <el-input-number v-model="selectedNode.props.oilTemp" :precision="1" style="width: 100%" />
                </el-form-item>
              </template>

              <!-- 蓄能水箱专属参数 -->
              <template v-if="selectedNode.type === 'water_tank'">
                <el-form-item label="液位高度(%)">
                  <el-slider v-model="selectedNode.props.level" :min="0" :max="100" />
                </el-form-item>
                <el-form-item label="蓄水水温(℃)">
                  <el-input-number v-model="selectedNode.props.temperature" :precision="1" style="width: 100%" />
                </el-form-item>
              </template>

              <!-- 水泵/阀门/建筑负荷参数 -->
              <template v-if="selectedNode.type === 'water_pump'">
                <el-form-item label="流量(m³/h)">
                  <el-input-number v-model="selectedNode.props.flowRate" :precision="1" style="width: 100%" />
                </el-form-item>
                <el-form-item v-if="selectedNode.props.pressure !== undefined" label="扬程压力(MPa)">
                  <el-input-number v-model="selectedNode.props.pressure" :precision="2" :step="0.05" style="width: 100%" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'valve'">
                <el-form-item label="阀门开度(%)">
                  <el-slider v-model="selectedNode.props.opening" :min="0" :max="100" @change="handleValveOpeningChange" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'manifold'">
                <el-form-item label="联箱水温(℃)">
                  <el-input-number v-model="selectedNode.props.temperature" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
                <el-form-item label="管网压力(MPa)">
                  <el-input-number v-model="selectedNode.props.pressure" :precision="2" :step="0.05" style="width: 100%" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'heat_exchanger'">
                <el-form-item label="一次侧温度(℃)">
                  <el-input-number v-model="selectedNode.props.primaryTemp" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
                <el-form-item label="二次侧温度(℃)">
                  <el-input-number v-model="selectedNode.props.secondaryTemp" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'cooling_tower'">
                <el-form-item v-if="selectedNode.props.inletTemp !== undefined" label="冷却进水(℃)">
                  <el-input-number v-model="selectedNode.props.inletTemp" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
                <el-form-item label="冷却出水(℃)">
                  <el-input-number v-model="selectedNode.props.outletTemp" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
                <el-form-item v-if="selectedNode.props.flowRate !== undefined" label="冷却流量(m³/h)">
                  <el-input-number v-model="selectedNode.props.flowRate" :precision="1" :step="5" style="width: 100%" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'smoke_detector'">
                <el-form-item label="烟雾浓度(%obs/m)">
                  <el-input-number v-model="selectedNode.props.smokeDensity" :precision="2" :min="0" :step="0.05" style="width: 100%" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="环境温度(℃)">
                  <el-input-number v-model="selectedNode.props.temperature" :precision="1" :step="0.5" style="width: 100%" @change="recordHistory" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'fire_power_monitor'">
                <el-form-item label="监测电压">
                  <el-input v-model="selectedNode.props.voltage" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="监测电流(A)">
                  <el-input-number v-model="selectedNode.props.current" :precision="1" :min="0" :step="2" style="width: 100%" @change="recordHistory" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'fire_alarm_controller'">
                <el-form-item label="总线回路数">
                  <el-input-number v-model="selectedNode.props.activeLoops" :min="1" :max="64" :step="1" style="width: 100%" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="在线监测点数">
                  <el-input-number v-model="selectedNode.props.onlinePoints" :min="0" :step="20" style="width: 100%" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="故障点位数">
                  <el-input-number v-model="selectedNode.props.faultPoints" :min="0" :step="1" style="width: 100%" @change="recordHistory" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'sound_light_alarm'">
                <el-form-item label="声压级(dB)">
                  <el-input-number v-model="selectedNode.props.soundDb" :min="60" :max="125" :step="1" style="width: 100%" @change="recordHistory" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'fire_network_switch'">
                <el-form-item label="总端口数">
                  <el-input-number v-model="selectedNode.props.portCount" :min="4" :max="48" :step="4" style="width: 100%" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="在线端口数">
                  <el-input-number v-model="selectedNode.props.activePorts" :min="0" :max="selectedNode.props.portCount || 48" :step="1" style="width: 100%" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="吞吐速率(Mbps)">
                  <el-input-number v-model="selectedNode.props.throughput" :min="0" :step="20" style="width: 100%" @change="recordHistory" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'fire_pump'">
                <el-form-item label="额定功率(kW)">
                  <el-input-number v-model="selectedNode.props.ratedPower" :precision="1" :min="1" :step="5" style="width: 100%" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="消防流量(m³/h)">
                  <el-input-number v-model="selectedNode.props.flowRate" :precision="1" :min="0" :step="5" style="width: 100%" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="管网扬程压(MPa)">
                  <el-input-number v-model="selectedNode.props.pressure" :precision="2" :min="0" :step="0.05" style="width: 100%" @change="recordHistory" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'exit_sign'">
                <el-form-item label="备电电量(%)">
                  <el-slider v-model="selectedNode.props.batteryPct" :min="0" :max="100" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="供电电压">
                  <el-input v-model="selectedNode.props.voltage" @change="recordHistory" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'hydrant_button'">
                <el-form-item label="联动水压(MPa)">
                  <el-input-number v-model="selectedNode.props.pressure" :precision="2" :min="0" :step="0.05" style="width: 100%" @change="recordHistory" />
                </el-form-item>
              </template>
              <template v-if="isPrimary2DSymbol(selectedNode.type)">
                <el-form-item v-if="!['sym_other_load', 'sym_kitchen_load'].includes(selectedNode.type)" label="布置方向">
                  <el-radio-group v-model="selectedNode.props.orientation" @change="onPrimary2DOrientationChange(selectedNode)">
                    <el-radio-button value="vertical">垂直</el-radio-button>
                    <el-radio-button value="horizontal">水平</el-radio-button>
                  </el-radio-group>
                </el-form-item>
                <template v-if="selectedNode.type === 'sym_line'">
                  <el-form-item label="线条粗细">
                    <el-slider v-model="selectedNode.props.lineWidth" :min="1.5" :max="10" :step="0.5" @change="recordHistory" />
                  </el-form-item>
                  <el-form-item label="线条样式">
                    <el-select v-model="selectedNode.props.dashStyle" style="width: 100%" @change="recordHistory">
                      <el-option label="连续实线" value="solid" />
                      <el-option label="标准虚线" value="dashed" />
                      <el-option label="工业点划线" value="dashdot" />
                      <el-option label="密集点线" value="dotted" />
                    </el-select>
                  </el-form-item>
                  <div class="section-title">3D 空间尺寸与高度 (m)</div>
                  <el-form-item label="3D 长度(长)">
                    <div class="inline-inputs">
                      <el-input-number v-model="selectedNode.props.length3d" :min="0.2" :max="80" :step="0.2" :precision="2" controls-position="right" style="flex: 1" @change="recordHistory" />
                      <el-button size="small" @click="syncSymLineLength3D(selectedNode)">同2D</el-button>
                    </div>
                  </el-form-item>
                  <el-form-item label="3D 宽度(宽)">
                    <el-input-number v-model="selectedNode.props.width3d" :min="0.01" :max="10" :step="0.02" :precision="2" style="width: 100%" @change="recordHistory" />
                  </el-form-item>
                  <el-form-item label="3D 高度(高)">
                    <el-input-number v-model="selectedNode.props.height3d" :min="0.01" :max="10" :step="0.02" :precision="2" style="width: 100%" @change="recordHistory" />
                  </el-form-item>
                  <el-form-item label="3D 离地(Y)">
                    <el-input-number v-model="selectedNode.props.elevation3d" :min="0" :max="20" :step="0.05" :precision="2" style="width: 100%" @change="recordHistory" />
                  </el-form-item>
                </template>
                <template v-else-if="selectedNode.type === 'sym_other_load' || selectedNode.type === 'sym_kitchen_load'">
                  <el-form-item label="显示名称与数值">
                    <el-switch v-model="selectedNode.props.showLabel" active-text="显示" inactive-text="纯符号" @change="recordHistory" />
                  </el-form-item>
                </template>
                <template v-else>
                  <el-form-item label="种类符号框">
                    <div class="symbol-code-switch-row">
                      <el-switch
                        v-model="selectedNodeShowSymbolCodeModel"
                        active-text="显示"
                        inactive-text="隐藏"
                        @change="recordHistory"
                      />
                      <el-button
                        v-if="hasSelectedNodeCustomSymbolCode"
                        link
                        type="primary"
                        size="small"
                        @click="resetSelectedNodeShowSymbolCode"
                      >跟随全局</el-button>
                    </div>
                  </el-form-item>
                  <el-form-item v-if="selectedNodeShowSymbolCodeModel" label="符号文字符号">
                    <el-input v-model="selectedNode.props.symbolCode" placeholder="QF / QS / QL / FU / L / G / T" @change="recordHistory" />
                  </el-form-item>
                  <el-form-item label="显示名称与状态">
                    <el-switch v-model="selectedNode.props.showLabel" active-text="显示" inactive-text="纯符号" @change="recordHistory" />
                  </el-form-item>
                </template>
                <el-form-item v-if="selectedNode.props.voltage !== undefined" label="电压等级">
                  <el-input v-model="selectedNode.props.voltage" @change="recordHistory" />
                </el-form-item>
                <el-form-item v-if="selectedNode.props.ratedCurrent !== undefined" label="额定电流(A)">
                  <el-input-number v-model="selectedNode.props.ratedCurrent" :min="1" :step="20" style="width: 100%" />
                </el-form-item>
                <el-form-item v-if="selectedNode.props.current !== undefined" label="实时电流(A)">
                  <el-input-number v-model="selectedNode.props.current" :precision="1" :min="0" :step="10" style="width: 100%" />
                </el-form-item>
                <el-form-item v-if="selectedNode.props.reactancePct !== undefined" label="电抗率(%)">
                  <el-input-number v-model="selectedNode.props.reactancePct" :precision="1" :min="0" :step="0.5" style="width: 100%" />
                </el-form-item>
                <el-form-item v-if="selectedNode.props.leakageCurrent !== undefined" label="泄漏电流(mA)">
                  <el-input-number v-model="selectedNode.props.leakageCurrent" :precision="2" :min="0" :step="0.05" style="width: 100%" />
                </el-form-item>
                <el-form-item v-if="selectedNode.props.loadRate !== undefined" label="负载率(%)">
                  <el-input-number v-model="selectedNode.props.loadRate" :precision="1" :min="0" :max="150" :step="1" style="width: 100%" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'rccb'">
                <el-form-item label="负载电流(A)">
                  <el-input-number v-model="selectedNode.props.current" :precision="1" :step="5" style="width: 100%" />
                </el-form-item>
                <el-form-item label="剩余电流(mA)">
                  <el-input-number v-model="selectedNode.props.residualCurrent" :precision="1" :min="0" :step="1" style="width: 100%" />
                </el-form-item>
                <el-form-item label="动作阈值(mA)">
                  <el-input-number v-model="selectedNode.props.tripThreshold" :min="10" :step="10" style="width: 100%" />
                </el-form-item>
                <el-form-item label="额定电流(A)">
                  <el-input-number v-model="selectedNode.props.ratedCurrent" :min="6" :step="16" style="width: 100%" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'vcb_breaker'">
                <el-form-item label="电压等级">
                  <el-input v-model="selectedNode.props.voltage" />
                </el-form-item>
                <el-form-item label="运行电流(A)">
                  <el-input-number v-model="selectedNode.props.current" :precision="1" :step="20" style="width: 100%" />
                </el-form-item>
                <el-form-item label="手车位置">
                  <el-radio-group v-model="selectedNode.props.truckPosition" @change="recordHistory">
                    <el-radio-button value="WORK">工作位</el-radio-button>
                    <el-radio-button value="TEST">试验位</el-radio-button>
                  </el-radio-group>
                </el-form-item>
                <el-form-item label="弹簧储能">
                  <el-switch v-model="selectedNode.props.springCharged" active-text="已储能" inactive-text="未储能" @change="recordHistory" />
                </el-form-item>
                <el-form-item label="动作次数">
                  <el-input-number v-model="selectedNode.props.operations" :min="0" :step="1" style="width: 100%" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'string_inverter'">
                <el-form-item v-if="selectedNode.props.dcPower !== undefined" label="直流输入(kW)">
                  <el-input-number v-model="selectedNode.props.dcPower" :precision="1" :step="10" style="width: 100%" />
                </el-form-item>
                <el-form-item v-if="selectedNode.props.igbtTemp !== undefined" label="IGBT温度(℃)">
                  <el-input-number v-model="selectedNode.props.igbtTemp" :precision="1" :step="0.5" style="width: 100%" />
                </el-form-item>
                <el-form-item label="转换效率(%)">
                  <el-input-number v-model="selectedNode.props.efficiency" :precision="1" :min="80" :max="100" :step="0.1" style="width: 100%" />
                </el-form-item>
                <el-form-item label="日发电量(kWh)">
                  <el-input-number v-model="selectedNode.props.dailyEnergy" :precision="1" :step="20" style="width: 100%" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'telemetry_panel'">
                <div v-for="(row, rIdx) in (selectedNode.props.rows || [])" :key="rIdx" class="telemetry-edit-row">
                  <el-input v-model="row.label" size="small" placeholder="指标名" style="flex: 1" />
                  <el-input v-model="row.value" size="small" placeholder="数值" style="flex: 1.2" />
                  <el-color-picker v-model="row.color" size="small" />
                </div>
              </template>
              <template v-if="selectedNode.type === 'header_banner'">
                <div v-for="(item, iIdx) in (selectedNode.props.items || [])" :key="iIdx" class="telemetry-edit-row">
                  <el-input v-model="item.label" size="small" placeholder="指标名" style="flex: 1" />
                  <el-input v-model="item.value" size="small" placeholder="数值" style="flex: 1.2" />
                  <el-color-picker v-model="item.color" size="small" />
                </div>
              </template>
              <template v-if="selectedNode.type === 'building_load'">
                <el-form-item label="热负荷(kW)">
                  <el-input-number v-model="selectedNode.props.thermalPower" :step="10" style="width: 100%" />
                </el-form-item>
                <el-form-item label="室内温度(℃)">
                  <el-input-number v-model="selectedNode.props.indoorTemp" :precision="1" style="width: 100%" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'text_label'">
                <el-form-item label="字体大小">
                  <el-input-number v-model="selectedNode.props.fontSize" :min="10" :max="48" style="width: 100%" />
                </el-form-item>
              </template>
              <template v-if="selectedNode.type === 'gauge_meter' || selectedNode.type === 'trend_chart'">
                <el-form-item label="实时读数">
                  <div class="inline-inputs">
                    <el-input-number v-model="selectedNode.props.value" :precision="1" :step="5" controls-position="right" style="flex: 2" />
                    <el-input v-model="selectedNode.props.unit" placeholder="单位" style="flex: 1" />
                  </div>
                </el-form-item>
                <el-form-item label="量程范围">
                  <div class="inline-inputs">
                    <el-input-number v-model="selectedNode.props.minValue" controls-position="right" placeholder="下限" style="flex: 1" />
                    <el-input-number v-model="selectedNode.props.maxValue" controls-position="right" placeholder="上限" style="flex: 1" />
                  </div>
                </el-form-item>
              </template>

              <template v-if="!['zone_platform', 'text_label', 'header_banner'].includes(selectedNode.type)">
                <div class="section-title">实时阈值告警规则 (H / L)</div>
                <el-form-item label="高限告警 H">
                  <el-input-number
                    v-model="selectedNode.props.alarmHigh"
                    :precision="1"
                    :step="10"
                    placeholder="不限制"
                    style="width: 100%"
                  />
                </el-form-item>
                <el-form-item label="低限告警 L">
                  <el-input-number
                    v-model="selectedNode.props.alarmLow"
                    :precision="1"
                    :step="10"
                    placeholder="不限制"
                    style="width: 100%"
                  />
                </el-form-item>
              </template>

              <div class="section-title">图层、锁定与快捷操作</div>
              <el-form-item label="画布状态">
                <div class="inline-inputs">
                  <el-checkbox v-model="selectedNode.locked" @change="recordHistory">锁定位置</el-checkbox>
                  <el-checkbox v-model="selectedNode.hidden" @change="recordHistory">隐藏图元</el-checkbox>
                </div>
              </el-form-item>
              <div class="layer-btns">
                <el-button size="small" @click="bringToFront(selectedNode)">置于顶层</el-button>
                <el-button size="small" @click="sendToBack(selectedNode)">置于底层</el-button>
                <el-button v-if="canScadaRemove" size="small" type="danger" plain @click="deleteSelected">删除图元</el-button>
              </div>
            </el-form>
          </div>
        </template>

        <!-- B. 选中连线/管道时：修改管线样式与流动动画 -->
        <template v-else-if="selectedEdge">
          <div class="inspector-header">
            <span>管线与潮流动画属性</span>
            <el-tag size="small" :type="resolveEdgeMedium(selectedEdge) === 'dc' ? 'warning' : 'primary'">
              {{ getEdgeMediumMeta(resolveEdgeMedium(selectedEdge)).short }}
            </el-tag>
          </div>
          <div class="inspector-content">
            <el-form :disabled="!canScadaEdit" label-width="82px" size="small" class="keep-horizontal-form">
              <el-form-item label="线路名称">
                <el-input v-model="selectedEdge.label" placeholder="如：10kV进线 / 680V DC" @change="recordHistory" />
              </el-form-item>
              <el-form-item label="电流 / 介质">
                <el-select v-model="selectedEdge.medium" style="width: 100%" @change="onEdgeMediumChange(selectedEdge)">
                  <el-option v-for="m in EDGE_MEDIA" :key="m.value" :label="m.label" :value="m.value" />
                </el-select>
              </el-form-item>
              <el-form-item label="显示 AC/DC">
                <el-switch
                  :model-value="selectedEdge.showMediumBadge !== false"
                  active-text="线路上标注 AC~/DC⎓ 角标"
                  @change="(val) => { selectedEdge.showMediumBadge = val; recordHistory() }"
                />
              </el-form-item>
              <el-form-item label="连线路径">
                <el-select v-model="selectedEdge.lineType" style="width: 100%" @change="onEdgeLineTypeChange(selectedEdge)">
                  <el-option label="正交折线 (工业母线/管道)" value="ortho" />
                  <el-option label="平滑贝塞尔曲线" value="bezier" />
                  <el-option label="点对点直线" value="straight" />
                </el-select>
              </el-form-item>
              <el-form-item v-if="selectedEdge.lineType === 'ortho' || selectedEdge.lineType === 'bezier'" :label="selectedEdge.lineType === 'ortho' ? '折线走向' : '曲线引出'">
                <el-radio-group v-model="selectedEdge.orthoDir" @change="recordHistory">
                  <el-radio-button value="v">{{ selectedEdge.lineType === 'ortho' ? '先竖后横' : '竖向引出' }}</el-radio-button>
                  <el-radio-button value="h">{{ selectedEdge.lineType === 'ortho' ? '先横后竖' : '水平引出' }}</el-radio-button>
                </el-radio-group>
              </el-form-item>
              <el-form-item v-if="selectedEdge.lineType === 'ortho'" label="折点位置">
                <el-slider v-model="selectedEdge.bendOffset" :min="0.1" :max="0.9" :step="0.05" @change="recordHistory" />
              </el-form-item>
              <el-form-item v-if="selectedEdge.lineType === 'bezier'" label="弯曲弧度">
                <el-slider v-model="selectedEdge.curveTension" :min="0.1" :max="1" :step="0.05" @change="recordHistory" />
              </el-form-item>
              <el-form-item label="线条样式">
                <el-select v-model="selectedEdge.dashStyle" style="width: 100%" @change="recordHistory">
                  <el-option label="连续实线" value="solid" />
                  <el-option label="标准虚线" value="dashed" />
                  <el-option label="工业点划线" value="dashdot" />
                  <el-option label="密集点线" value="dotted" />
                </el-select>
              </el-form-item>
              <el-form-item label="管线颜色">
                <div class="color-picker-row">
                  <el-color-picker v-model="selectedEdge.color" @change="recordHistory" />
                  <div class="quick-colors">
                    <span
                      v-for="c in ['#0284c7', '#16a34a', '#f59e0b', '#e11d48', '#1e3a8a', '#64748b']"
                      :key="c"
                      class="color-swatch"
                      :style="{ background: c }"
                      @click="selectedEdge.color = c; recordHistory()"
                    />
                  </div>
                </div>
              </el-form-item>
              <el-form-item label="线条粗细">
                <el-slider v-model="selectedEdge.width" :min="1.5" :max="10" :step="0.5" @change="recordHistory" />
              </el-form-item>
              <el-form-item label="外层护套">
                <el-switch
                  :model-value="selectedEdge.showSheath !== false"
                  active-text="显示半透明管道护套"
                  @change="(val) => { selectedEdge.showSheath = val; recordHistory() }"
                />
              </el-form-item>
              <el-form-item label="流动动画">
                <el-switch v-model="selectedEdge.animated" active-text="开启潮流/水流动态效果" @change="recordHistory" />
              </el-form-item>
              <el-form-item v-if="selectedEdge.animated" label="流动粒子">
                <el-select v-model="selectedEdge.flowSymbol" style="width: 100%" @change="recordHistory">
                  <el-option label="双环光球" value="orb" />
                  <el-option label="定向箭头" value="arrow" />
                  <el-option label="流线圆点" value="dot" />
                  <el-option label="无粒子(仅线流动)" value="none" />
                </el-select>
              </el-form-item>
              <el-form-item v-if="selectedEdge.animated" label="流动方向">
                <el-radio-group v-model="selectedEdge.direction" @change="recordHistory">
                  <el-radio-button value="forward">正向流动</el-radio-button>
                  <el-radio-button value="reverse">反向流动</el-radio-button>
                </el-radio-group>
              </el-form-item>
              <el-form-item v-if="selectedEdge.animated" label="流动速度">
                <el-radio-group v-model="selectedEdge.speed" @change="recordHistory">
                  <el-radio-button value="slow">慢速</el-radio-button>
                  <el-radio-button value="normal">标准</el-radio-button>
                  <el-radio-button value="fast">高速</el-radio-button>
                </el-radio-group>
              </el-form-item>
              <div class="edge-medium-tip">
                <strong>提示：</strong>路径折线走向、虚实线型与流动粒子样式均已支持独立手动调整。
              </div>
              <div v-if="canScadaRemove" style="margin-top: 14px">
                <el-button type="danger" plain size="small" style="width: 100%" @click="deleteSelected">
                  删除该连线
                </el-button>
              </div>
            </el-form>
          </div>
        </template>

        <!-- C. 未选中任何元素时：修改画布全局属性 -->
        <template v-else>
          <div class="inspector-header">
            <span>画布全局配置</span>
            <el-tag size="small" type="info">{{ is3DScene ? '3D Twin' : 'SVG Canvas' }}</el-tag>
          </div>
          <div class="inspector-content">
            <el-form :disabled="!canScadaEdit" label-width="82px" size="small" class="keep-horizontal-form">
              <div class="section-title">图纸基本信息</div>
              <el-form-item v-if="activeCustomDiagram" label="组态图名称">
                <el-input
                  v-model="customNameDraft"
                  placeholder="输入新增组态图名称"
                  maxlength="60"
                  @change="commitCustomDiagramNameFromInspector"
                  @blur="commitCustomDiagramNameFromInspector(customNameDraft)"
                />
              </el-form-item>
              <el-form-item label="图纸标题">
                <el-input v-model="canvasConfig.title" @change="recordHistory" />
              </el-form-item>
              <el-form-item label="画布宽度">
                <el-input-number v-model="canvasConfig.width" :min="800" :max="3840" :step="80" style="width: 100%" />
              </el-form-item>
              <el-form-item label="画布高度">
                <el-input-number v-model="canvasConfig.height" :min="500" :max="2160" :step="60" style="width: 100%" />
              </el-form-item>
              <div class="section-title">画布背景风格与底图裁剪</div>
              <el-form-item label="背景风格">
                <div class="bg-preset-mini-grid">
                  <div
                    v-for="preset in CANVAS_BG_PRESETS"
                    :key="preset.id"
                    class="bg-preset-mini-item"
                    :class="{ 'is-active': canvasConfig.bgPreset === preset.id }"
                    @click="selectBgPreset(preset)"
                  >
                    <span class="bg-preset-swatch" :style="{ background: preset.preview }" />
                    <span class="bg-preset-name">{{ preset.label }}</span>
                  </div>
                </div>
              </el-form-item>
              <el-form-item label="背景颜色">
                <div class="color-picker-row">
                  <el-color-picker v-model="canvasConfig.bgColor" @change="onCustomBgColorChange" />
                  <div class="quick-colors">
                    <span
                      v-for="bg in ['#ffffff', '#f8fafc', '#f0f9ff', '#f0fdf4', '#fffbeb', '#0b1220']"
                      :key="bg"
                      class="color-swatch"
                      :style="{ background: bg }"
                      @click="onCustomBgColorChange(bg)"
                    />
                  </div>
                </div>
              </el-form-item>
              <el-form-item label="背景底图">
                <div class="bg-upload-actions">
                  <el-button size="small" type="primary" plain @click="triggerBgImageUpload">
                    <el-icon><Upload /></el-icon> 上传并裁剪
                  </el-button>
                  <el-button size="small" @click="openBgCropDialog">
                    <el-icon><Crop /></el-icon> {{ canvasConfig.bgImage ? '重新裁剪' : '背景工作台' }}
                  </el-button>
                  <el-button
                    v-if="canvasConfig.bgImage"
                    size="small"
                    type="danger"
                    plain
                    @click="clearCanvasBgImage"
                  >
                    清除
                  </el-button>
                </div>
                <div v-if="canvasConfig.bgImage" class="bg-thumb-card" title="点击打开裁剪器重新裁剪" @click="openBgCropDialog">
                  <img :src="canvasConfig.bgImage" alt="当前背景底图" class="bg-thumb-img" />
                  <span class="bg-thumb-tip">点击重新裁剪底图</span>
                </div>
              </el-form-item>
              <template v-if="canvasConfig.bgImage">
                <el-form-item label="铺放方式">
                  <el-radio-group v-model="canvasConfig.bgImageFit" size="small" @change="recordHistory">
                    <el-radio-button value="fill">铺满</el-radio-button>
                    <el-radio-button value="contain">适应</el-radio-button>
                    <el-radio-button value="cover">填充</el-radio-button>
                  </el-radio-group>
                </el-form-item>
                <el-form-item label="底图透明">
                  <el-slider
                    v-model="canvasConfig.bgImageOpacity"
                    :min="0.1"
                    :max="1"
                    :step="0.05"
                    @change="recordHistory"
                  />
                </el-form-item>
              </template>
              <el-form-item label="网格步长">
                <el-input-number v-model="canvasConfig.gridSize" :min="10" :max="50" :step="5" style="width: 100%" />
              </el-form-item>
              <div class="section-title">新建连线默认参数</div>
              <el-form-item label="默认介质">
                <el-select v-model="defaultEdgeMedium" style="width: 100%">
                  <el-option v-for="m in EDGE_MEDIA" :key="m.value" :label="m.label" :value="m.value" />
                </el-select>
              </el-form-item>
              <el-form-item label="默认路径">
                <el-select v-model="defaultEdgeLineType" style="width: 100%">
                  <el-option label="正交折线" value="ortho" />
                  <el-option label="平滑贝塞尔曲线" value="bezier" />
                  <el-option label="点对点直线" value="straight" />
                </el-select>
              </el-form-item>
              <el-form-item v-if="defaultEdgeLineType !== 'straight'" :label="defaultEdgeLineType === 'ortho' ? '默认走向' : '默认引出'">
                <el-radio-group v-model="defaultEdgeOrthoDir">
                  <el-radio-button value="v">{{ defaultEdgeLineType === 'ortho' ? '先竖后横' : '竖向引出' }}</el-radio-button>
                  <el-radio-button value="h">{{ defaultEdgeLineType === 'ortho' ? '先横后竖' : '水平引出' }}</el-radio-button>
                </el-radio-group>
              </el-form-item>
              <el-form-item label="默认线型">
                <el-select v-model="defaultEdgeDashStyle" style="width: 100%">
                  <el-option label="连续实线" value="solid" />
                  <el-option label="标准虚线" value="dashed" />
                  <el-option label="工业点划线" value="dashdot" />
                  <el-option label="密集点线" value="dotted" />
                </el-select>
              </el-form-item>
              <el-form-item label="默认粒子">
                <el-select v-model="defaultEdgeFlowSymbol" style="width: 100%">
                  <el-option label="双环光球" value="orb" />
                  <el-option label="定向箭头" value="arrow" />
                  <el-option label="流线圆点" value="dot" />
                  <el-option label="无粒子(仅线流动)" value="none" />
                </el-select>
              </el-form-item>

              <div class="section-title">全局字号配置（2D / 3D 分开编辑）</div>
              <el-form-item label="编辑维度">
                <el-radio-group v-model="fontEditDimension" size="small">
                  <el-radio-button value="2d">2D 画布字号</el-radio-button>
                  <el-radio-button value="3d">3D 场景字号</el-radio-button>
                </el-radio-group>
              </el-form-item>
              <el-form-item label="全局字号">
                <div class="font-slider-row">
                  <el-slider
                    v-model="activeGlobalUnifiedFontSize"
                    :min="7"
                    :max="32"
                    :step="1"
                    style="flex: 1; margin: 0 8px 0 2px"
                    @change="recordHistory"
                  />
                  <el-input-number
                    v-model="activeGlobalUnifiedFontSize"
                    :min="6"
                    :max="36"
                    :step="1"
                    controls-position="right"
                    style="width: 72px; flex-shrink: 0"
                    @change="recordHistory"
                  />
                </div>
                <div v-if="isActiveGlobalFontSplit" class="font-split-note">
                  当前名称({{ activeGlobalNameFontSize }})与数值({{ activeGlobalValueFontSize }})分别设置
                </div>
              </el-form-item>
              <el-form-item label="名称字号">
                <div class="font-slider-row">
                  <el-slider
                    v-model="activeGlobalNameFontSize"
                    :min="7"
                    :max="32"
                    :step="1"
                    style="flex: 1; margin: 0 8px 0 2px"
                    @change="recordHistory"
                  />
                  <el-input-number
                    v-model="activeGlobalNameFontSize"
                    :min="6"
                    :max="36"
                    :step="1"
                    controls-position="right"
                    style="width: 72px; flex-shrink: 0"
                    @change="recordHistory"
                  />
                </div>
              </el-form-item>
              <el-form-item label="数值字号">
                <div class="font-slider-row">
                  <el-slider
                    v-model="activeGlobalValueFontSize"
                    :min="7"
                    :max="32"
                    :step="1"
                    style="flex: 1; margin: 0 8px 0 2px"
                    @change="recordHistory"
                  />
                  <el-input-number
                    v-model="activeGlobalValueFontSize"
                    :min="6"
                    :max="36"
                    :step="1"
                    controls-position="right"
                    style="width: 72px; flex-shrink: 0"
                    @change="recordHistory"
                  />
                </div>
              </el-form-item>
              <div class="font-global-actions">
                <el-button size="small" plain @click="resetActiveGlobalFontToDefault">
                  恢复默认
                </el-button>
                <el-button size="small" type="primary" plain @click="applyGlobalFontToAllDiagrams">
                  应用到全部组态图
                </el-button>
              </div>
              <div v-if="anyNodeHasCustomFontSize" class="font-size-actions" style="margin: 4px 0 10px">
                <el-button link type="primary" size="small" @click="resetAllNodesCustomFontSize">
                  重置单图元{{ fontEditDimension === '3d' ? '3D' : '2D' }}字号，统一跟随全局设置
                </el-button>
              </div>

              <div class="section-title">一次电气符号显示</div>
              <el-form-item label="种类符号框">
                <el-switch
                  v-model="canvasConfig.showPrimarySymbolCode"
                  active-text="显示"
                  inactive-text="隐藏"
                  @change="recordHistory"
                />
              </el-form-item>
              <div v-if="anyNodeHasCustomSymbolCode" class="font-size-actions" style="margin: 0 0 10px">
                <el-button link type="primary" size="small" @click="resetAllNodesCustomSymbolCode">
                  重置单图元符号框设置，统一跟随全局
                </el-button>
              </div>

              <div class="section-title">组态操作指南</div>
              <ul class="help-tips">
                <li><strong>添加设备</strong>：从左侧拖拽图元到画布，或直接点击图元卡片。</li>
                <li><strong>修改组态</strong>：点击画布上任意设备（配电室/热泵/储能/光伏/风电/充电桩），在此面板实时修改名称、功率、SOC、温度、颜色与运行状态。</li>
                <li><strong>设备连线</strong>：鼠标按住图元四周的蓝色圆点拖拽到目标图元圆点即可生成动态潮流/水流管线。</li>
                <li><strong>开关控制</strong>：点击「断路器开关」可直接切换分/合闸并联动下游潮流动画。</li>
                <li><strong>无损导出 SVG</strong>：点击顶部「导出 SVG」可下载纯正矢量 `.svg` 文件。</li>
              </ul>
            </el-form>
          </div>
        </template>
      </aside>
    </div>

    <!-- ==================== 更换画布背景 · 上传与交互式裁剪背景图弹窗 ==================== -->
    <el-dialog
      v-model="bgCropDialogVisible"
      title="更换画布背景 · 上传与裁剪背景图"
      width="800px"
      append-to-body
    >
      <div class="bg-crop-dialog-body">
        <!-- 1. 顶部背景预设与颜色快速切换 -->
        <div class="bg-dialog-section">
          <div class="bg-dialog-sec-hd">
            <span class="sec-title">1. 选择画布背景主题或自定义颜色</span>
            <div class="bg-dialog-inline-tools">
              <span class="tool-lbl">自定义底色：</span>
              <el-color-picker v-model="canvasConfig.bgColor" size="small" @change="onCustomBgColorChange" />
              <el-checkbox v-model="canvasConfig.showGrid" size="small" @change="recordHistory">显示网格</el-checkbox>
            </div>
          </div>
          <div class="bg-preset-dialog-grid">
            <div
              v-for="preset in CANVAS_BG_PRESETS"
              :key="preset.id"
              class="bg-preset-card"
              :class="{ 'is-active': canvasConfig.bgPreset === preset.id }"
              @click="selectBgPreset(preset)"
            >
              <div class="bg-preset-card-preview" :style="{ background: preset.preview }">
                <span class="preset-theme-tag">{{ preset.theme === 'dark' ? '深色' : '浅色' }}</span>
              </div>
              <div class="bg-preset-card-name">{{ preset.label }}</div>
            </div>
          </div>
        </div>

        <!-- 2. 背景图片上传与自由裁剪工作台 -->
        <div class="bg-dialog-section">
          <div class="bg-dialog-sec-hd">
            <span class="sec-title">2. 上传背景底图与交互式裁剪</span>
            <div class="bg-crop-toolbar">
              <el-button size="small" type="primary" @click="triggerBgImageUpload">
                <el-icon><Upload /></el-icon> {{ bgCropState.workingDataUrl ? '更换本地图片' : '选择本地图片' }}
              </el-button>
              <template v-if="bgCropState.workingDataUrl">
                <el-radio-group
                  v-model="bgCropState.aspectMode"
                  size="small"
                  @change="fitCropBoxToAspect(bgCropState.aspectMode, true)"
                >
                  <el-radio-button value="free">自由比例</el-radio-button>
                  <el-radio-button value="canvas">同画布比例</el-radio-button>
                  <el-radio-button value="16:9">16:9</el-radio-button>
                  <el-radio-button value="4:3">4:3</el-radio-button>
                  <el-radio-button value="1:1">1:1</el-radio-button>
                </el-radio-group>
                <el-button-group size="small">
                  <el-button title="向左旋转 90°" @click="transformCropSourceImage(-90, false, false)">
                    <el-icon><RefreshLeft /></el-icon> 左转
                  </el-button>
                  <el-button title="向右旋转 90°" @click="transformCropSourceImage(90, false, false)">
                    <el-icon><RefreshRight /></el-icon> 右转
                  </el-button>
                  <el-button title="水平镜像翻转" @click="transformCropSourceImage(0, true, false)">水平翻转</el-button>
                  <el-button title="垂直镜像翻转" @click="transformCropSourceImage(0, false, true)">垂直翻转</el-button>
                  <el-button title="重置为最大裁剪范围" @click="resetCropBoxToFull">重置框</el-button>
                </el-button-group>
              </template>
            </div>
          </div>

          <!-- 裁剪主画布舞台 -->
          <div
            class="bg-crop-stage"
            :style="{ width: CROP_STAGE_W + 'px', height: CROP_STAGE_H + 'px' }"
            @dragover.prevent
            @drop.prevent="handleBgCropDrop"
          >
            <div v-if="!bgCropState.workingDataUrl" class="bg-crop-empty" @click="triggerBgImageUpload">
              <el-icon class="empty-icon"><Picture /></el-icon>
              <div class="empty-main">点击上传背景图片，或将图片拖拽到此处进行裁剪</div>
              <div class="empty-sub">支持 PNG / JPG / WEBP / SVG 等格式，可按画布比例或自由拖动八向控制点精准裁剪</div>
            </div>

            <div v-else class="bg-crop-img-wrap" :style="cropImgWrapStyle">
              <img :src="bgCropState.workingDataUrl" alt="待裁剪背景图" class="bg-crop-source-img" draggable="false" />

              <!-- 四周半透明暗角遮罩 -->
              <div
                class="crop-mask"
                :style="{ left: '0%', top: '0%', width: '100%', height: bgCropState.box.y * 100 + '%' }"
              />
              <div
                class="crop-mask"
                :style="{
                  left: '0%',
                  top: (bgCropState.box.y + bgCropState.box.h) * 100 + '%',
                  width: '100%',
                  height: Math.max(0, (1 - bgCropState.box.y - bgCropState.box.h) * 100) + '%'
                }"
              />
              <div
                class="crop-mask"
                :style="{
                  left: '0%',
                  top: bgCropState.box.y * 100 + '%',
                  width: bgCropState.box.x * 100 + '%',
                  height: bgCropState.box.h * 100 + '%'
                }"
              />
              <div
                class="crop-mask"
                :style="{
                  left: (bgCropState.box.x + bgCropState.box.w) * 100 + '%',
                  top: bgCropState.box.y * 100 + '%',
                  width: Math.max(0, (1 - bgCropState.box.x - bgCropState.box.w) * 100) + '%',
                  height: bgCropState.box.h * 100 + '%'
                }"
              />

              <!-- 可拖动与八向缩放的裁剪取景框 -->
              <div
                class="bg-crop-box"
                :style="cropBoxStyle"
                @mousedown.stop="startBgCropDrag($event, 'move')"
              >
                <div class="crop-grid-h crop-grid-h1" />
                <div class="crop-grid-h crop-grid-h2" />
                <div class="crop-grid-v crop-grid-v1" />
                <div class="crop-grid-v crop-grid-v2" />
                <span class="crop-size-badge">{{ croppedPixelSizeText }}</span>
                <span
                  v-for="dir in CROP_HANDLE_DIRS"
                  :key="dir"
                  class="crop-handle"
                  :class="`handle-${dir}`"
                  @mousedown.stop="startBgCropDrag($event, dir)"
                />
              </div>
            </div>
          </div>

          <!-- 底部铺放参数栏 -->
          <div class="bg-crop-params-bar">
            <div class="param-item">
              <span class="param-lbl">铺放方式：</span>
              <el-radio-group v-model="canvasConfig.bgImageFit" size="small" @change="recordHistory">
                <el-radio-button value="fill">铺满画布</el-radio-button>
                <el-radio-button value="contain">完整适应</el-radio-button>
                <el-radio-button value="cover">等比填充</el-radio-button>
              </el-radio-group>
            </div>
            <div class="param-item param-slider">
              <span class="param-lbl">底图不透明度：</span>
              <el-slider
                v-model="canvasConfig.bgImageOpacity"
                :min="0.1"
                :max="1"
                :step="0.05"
                style="width: 180px"
                @change="recordHistory"
              />
              <span class="param-val">{{ Math.round((canvasConfig.bgImageOpacity ?? 0.92) * 100) }}%</span>
            </div>
          </div>
        </div>
      </div>
      <template #footer>
        <div class="bg-crop-dialog-footer">
          <div>
            <el-button
              v-if="canvasConfig.bgImage"
              size="small"
              type="danger"
              plain
              @click="clearCanvasBgImage"
            >
              清除画布背景图
            </el-button>
          </div>
          <div style="display: flex; gap: 8px">
            <el-button size="small" @click="bgCropDialogVisible = false">关闭</el-button>
            <el-button
              v-if="bgCropState.workingDataUrl"
              size="small"
              type="info"
              plain
              @click="applyFullWorkingBgImage"
            >
              使用原图(不裁剪)
            </el-button>
            <el-button
              v-if="bgCropState.workingDataUrl"
              size="small"
              type="primary"
              @click="confirmApplyCroppedBgImage"
            >
              确认裁剪并设为背景
            </el-button>
          </div>
        </div>
      </template>
    </el-dialog>

    <!-- ==================== SVG 源码预览与复制弹窗 ==================== -->
    <el-dialog v-model="svgCodeDialogVisible" title="标准 SVG 矢量源码预览与导出" width="760px">
      <div style="margin-bottom: 10px; display: flex; justify-content: space-between; align-items: center">
        <span style="font-size: 13px; color: #606266">
          以下为当前组态画布实时生成的纯净 SVG 矢量源码（已自动剔除编辑辅助框，保留矢量图形与流动动画）：
        </span>
        <div>
          <el-button size="small" type="primary" plain @click="copySvgCode">复制 SVG 源码</el-button>
          <el-button size="small" type="success" @click="exportSvgFile">下载 .svg 文件</el-button>
        </div>
      </div>
      <el-input
        v-model="generatedSvgCode"
        type="textarea"
        :rows="16"
        readonly
        style="font-family: monospace; font-size: 12px"
      />
    </el-dialog>

    <!-- ==================== 整图 SVG 源码导入与测点编辑弹窗 ==================== -->
    <el-dialog v-model="rawSvgDialogVisible" title="导入 / 粘贴整张专业 SVG 组态图" width="760px">
      <div style="margin-bottom: 10px; font-size: 13px; color: #606266; line-height: 1.6">
        可将外部生成的完整 <code>&lt;svg ...&gt;...&lt;/svg&gt;</code> 组态图直接粘贴或上传至画布中，系统会自动识别其中所有带
        <code>id</code> 的文本测点与状态灯，支持在右侧面板实时修改数值、颜色、3D 俯视展示并导出新 <code>.svg</code> 文件。
      </div>
      <div style="margin-bottom: 10px; display: flex; gap: 8px">
        <input ref="rawSvgFileRef" type="file" accept=".svg" style="display: none" @change="handleRawSvgFilePicked" />
        <el-button size="small" type="primary" plain @click="rawSvgFileRef?.click()">从本地选择 .svg 文件</el-button>
      </div>
      <el-input
        v-model="rawSvgDraftText"
        type="textarea"
        :rows="14"
        placeholder="请粘贴 <svg xmlns='http://www.w3.org/2000/svg' ...>...</svg> 完整代码"
        style="font-family: monospace; font-size: 12px"
      />
      <template #footer>
        <el-button @click="rawSvgDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="applyImportedRawSvg">载入画布并识别测点</el-button>
      </template>
    </el-dialog>

    <!-- ==================== 新增组态图弹窗 ==================== -->
    <el-dialog
      v-model="createDiagramDialogVisible"
      title="新增组态图"
      width="440px"
      append-to-body
      @opened="focusCreateDiagramInput"
    >
      <el-form label-width="92px" size="small" @submit.prevent>
        <el-form-item label="组态图名称" required>
          <el-input
            ref="createDiagramNameInputRef"
            v-model="createDiagramForm.name"
            placeholder="请输入组态图名称，如：1#配电室组态图"
            maxlength="60"
            show-word-limit
            @keyup.enter="confirmCreateDiagram"
          />
        </el-form-item>
        <el-form-item label="画布初始化">
          <el-radio-group v-model="createDiagramForm.source">
            <el-radio-button value="blank_light">空白画布(浅色)</el-radio-button>
            <el-radio-button value="blank_dark">空白画布(深色)</el-radio-button>
            <el-radio-button value="clone_current">复制当前画布</el-radio-button>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button size="small" @click="createDiagramDialogVisible = false">取消</el-button>
        <el-button size="small" type="primary" @click="confirmCreateDiagram">确定新增</el-button>
      </template>
    </el-dialog>

    <!-- ==================== 实时阈值告警抽屉 ==================== -->
    <ScadaAlarmDrawer
      v-model="alarmDrawerVisible"
      :alarms="activeAlarms"
      :unacked-count="unackedAlarmCount"
      :can-edit="canScadaEdit"
      @locate-node="locateAlarmNode"
      @ack-alarm="acknowledgeAlarm"
      @ack-all="acknowledgeAllAlarms"
      @clear-acked="clearAckedManualAlarms"
      @trigger-test-alarm="triggerTestAlarm"
    />

    <!-- ==================== 展示态双击远程测控与趋势弹窗 ==================== -->
    <el-dialog
      v-model="showcaseControlVisible"
      :title="`设备实时测控面板 · ${showcaseNode?.name || ''}`"
      width="500px"
    >
      <div v-if="showcaseNode" class="showcase-ctrl-body">
        <div class="ctrl-head-row">
          <el-tag :type="alarmingNodeIdSet.has(showcaseNode.id) ? 'danger' : showcaseNode.props?.status === 'RUNNING' ? 'success' : 'info'" effect="dark">
            {{ alarmingNodeIdSet.has(showcaseNode.id) ? '告警越限 ALARM' : showcaseNode.props?.status || 'RUNNING' }}
          </el-tag>
          <span class="ctrl-code">位号: {{ showcaseNode.props?.code || showcaseNode.id }}</span>
        </div>

        <el-form label-width="105px" size="small" style="margin-top: 12px">
          <el-form-item label="远程启停状态">
            <el-radio-group v-model="showcaseNode.props.status" @change="handleShowcaseStatusChange">
              <el-radio-button value="RUNNING">{{ isBreakerType(showcaseNode.type) ? '合闸' : '运行' }}</el-radio-button>
              <el-radio-button value="STOPPED">{{ isBreakerType(showcaseNode.type) ? '分闸' : '停机' }}</el-radio-button>
              <el-radio-button value="ALARM">模拟故障</el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item v-if="showcaseNode.props.activePower !== undefined" label="有功/负荷数值">
            <el-input-number v-model="showcaseNode.props.activePower" :precision="1" :step="20" style="width: 100%" />
          </el-form-item>

          <el-form-item v-if="showcaseNode.props.dcPower !== undefined" label="直流输入(kW)">
            <el-input-number v-model="showcaseNode.props.dcPower" :precision="1" :step="10" style="width: 100%" />
          </el-form-item>

          <el-form-item v-if="showcaseNode.props.current !== undefined" label="运行电流(A)">
            <el-input-number v-model="showcaseNode.props.current" :precision="1" :step="10" style="width: 100%" />
          </el-form-item>

          <el-form-item v-if="showcaseNode.type === 'rccb'" label="剩余电流(mA)">
            <el-input-number v-model="showcaseNode.props.residualCurrent" :precision="1" :min="0" :step="2" style="width: 100%" />
          </el-form-item>

          <el-form-item v-if="showcaseNode.type === 'vcb_breaker'" label="手车位置">
            <el-radio-group v-model="showcaseNode.props.truckPosition">
              <el-radio-button value="WORK">工作位置</el-radio-button>
              <el-radio-button value="TEST">试验位置</el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item v-if="showcaseNode.props.value !== undefined" label="实时读数">
            <el-input-number v-model="showcaseNode.props.value" :precision="1" :step="10" style="width: 100%" />
          </el-form-item>

          <el-form-item v-if="showcaseNode.type === 'heat_pump'" label="供水设定温度">
            <el-slider v-model="showcaseNode.props.supplyTemp" :min="25" :max="65" :step="0.5" show-input />
          </el-form-item>

          <el-form-item
            v-if="
              [
                'bess_skid',
                'stacked_battery',
                'ci_ess_cabinet',
                'liquid_bess_container',
                'ac_bess_container',
                'bess_rack_container',
                'battery_rack',
                'lfp_cell'
              ].includes(showcaseNode.type)
            "
            label="储能 SOC(%)"
          >
            <el-slider v-model="showcaseNode.props.soc" :min="5" :max="100" show-input />
          </el-form-item>

          <el-form-item v-if="showcaseNode.type === 'valve'" label="阀门开度(%)">
            <el-slider v-model="showcaseNode.props.opening" :min="0" :max="100" show-input />
          </el-form-item>

          <el-form-item label="高/低限阈值">
            <div class="inline-inputs">
              <el-input-number v-model="showcaseNode.props.alarmHigh" :precision="1" :step="10" placeholder="高限 H" style="flex: 1" />
              <el-input-number v-model="showcaseNode.props.alarmLow" :precision="1" :step="10" placeholder="低限 L" style="flex: 1" />
            </div>
          </el-form-item>
        </el-form>

        <!-- 24h 趋势概览 -->
        <div class="ctrl-mini-trend">
          <div class="mini-trend-title">设备 24 小时模拟负荷变化参考曲线</div>
          <svg width="100%" height="74" viewBox="0 0 440 74">
            <rect x="0" y="0" width="440" height="74" rx="6" fill="#f8fafc" stroke="#e2e8f0" stroke-width="1" />
            <polyline
              :points="showcaseMiniTrendPoints"
              fill="none"
              stroke="#0284c7"
              stroke-width="2"
              stroke-linejoin="round"
            />
          </svg>
        </div>
      </div>
      <template #footer>
        <el-button v-if="canScadaEdit" size="small" type="warning" plain @click="triggerTestAlarmOnNode(showcaseNode)">注入越限测试</el-button>
        <el-button size="small" type="primary" @click="showcaseControlVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 电池簇 / PACK 及单体 LFP 电芯工况监测抽屉 -->
    <el-drawer
      v-model="packDrawerVisible"
      title="电池簇 · PACK 及单体电芯实时工况"
      :size="isPhone ? '94vw' : '460px'"
      append-to-body
      @closed="selectedPackState = null"
    >
      <div v-if="inspectedPackTelemetry" class="pack-inspect-body">
        <div class="pack-header-card">
          <div>
            <div class="pack-title-main">{{ inspectedPackTelemetry.nodeName }} · {{ inspectedPackTelemetry.packCode }}</div>
            <div class="pack-sub-meta">{{ inspectedPackTelemetry.seriesConfig }}</div>
          </div>
          <el-tag :type="inspectedPackTelemetry.status === 'ALARM' ? 'danger' : inspectedPackTelemetry.status === 'BALANCING' ? 'warning' : 'success'" effect="dark">
            {{ inspectedPackTelemetry.status === 'ALARM' ? '单芯越限告警' : inspectedPackTelemetry.status === 'BALANCING' ? '主动均衡中' : '电芯均衡正常' }}
          </el-tag>
        </div>

        <!-- 切换簇与 Pack 序号 -->
        <div v-if="inspectedNodeObj && inspectedNodeObj.type !== 'lfp_cell'" class="pack-selector-row">
          <div class="sel-group" v-if="maxClustersForInspected > 1">
            <span>电池簇：</span>
            <el-input-number v-model="packSelector.clusterIdx" :min="1" :max="maxClustersForInspected" size="small" style="width: 96px" />
          </div>
          <div class="sel-group">
            <span>PACK 序号：</span>
            <el-input-number v-model="packSelector.packIdx" :min="1" :max="maxPacksForInspected" size="small" style="width: 96px" />
          </div>
          <el-button v-if="canScadaEdit" size="small" :type="inspectedNodeObj.props?.status === 'ALARM' ? 'success' : 'danger'" plain @click="togglePackAlarmSim">
            {{ inspectedNodeObj.props?.status === 'ALARM' ? '消除告警' : '模拟热越限' }}
          </el-button>
        </div>

        <!-- 核心遥测指标网格 -->
        <div class="pack-kpi-grid">
          <div class="pack-kpi-item">
            <span class="k">PACK 端电压</span>
            <strong class="v">{{ inspectedPackTelemetry.packVoltage }} V</strong>
          </div>
          <div class="pack-kpi-item">
            <span class="k">实时充放电流</span>
            <strong class="v">{{ inspectedPackTelemetry.current }} A</strong>
          </div>
          <div class="pack-kpi-item">
            <span class="k">荷电状态 SOC</span>
            <strong class="v" style="color: #0284c7">{{ inspectedPackTelemetry.soc }}%</strong>
          </div>
          <div class="pack-kpi-item">
            <span class="k">健康度 SOH</span>
            <strong class="v" style="color: #10b981">{{ inspectedPackTelemetry.soh }}%</strong>
          </div>
          <div class="pack-kpi-item">
            <span class="k">最高 / 最低芯温</span>
            <strong class="v">{{ inspectedPackTelemetry.maxTemp }} / {{ inspectedPackTelemetry.minTemp }} ℃</strong>
          </div>
          <div class="pack-kpi-item">
            <span class="k">单体压差 ΔV</span>
            <strong class="v" :style="{ color: inspectedPackTelemetry.deltaMv > 25 ? '#ef4444' : '#0f172a' }">
              {{ inspectedPackTelemetry.deltaMv }} mV
            </strong>
          </div>
          <div class="pack-kpi-item">
            <span class="k">最高 / 最低单体电压</span>
            <strong class="v">{{ inspectedPackTelemetry.maxCellV }} / {{ inspectedPackTelemetry.minCellV }} V</strong>
          </div>
          <div class="pack-kpi-item">
            <span class="k">液冷进 / 出水温</span>
            <strong class="v">{{ inspectedPackTelemetry.coolantIn }} / {{ inspectedPackTelemetry.coolantOut }} ℃</strong>
          </div>
        </div>

        <!-- 16 串单体电芯微阵点击查看 -->
        <div class="cells-section-title">
          单体电芯采样矩阵（点击任意电芯看内阻与热分布，{{ inspectedPackTelemetry.cells.length }} 串）
        </div>
        <div class="cells-matrix-grid">
          <div
            v-for="cell in inspectedPackTelemetry.cells"
            :key="cell.code"
            class="cell-tile"
            :class="[
              `is-${cell.status.toLowerCase()}`,
              { 'is-active': selectedCellIdx === cell.idx }
            ]"
            @click="selectedCellIdx = cell.idx"
          >
            <div class="cell-idx">#{{ cell.idx }}</div>
            <div class="cell-v">{{ cell.voltage }}V</div>
            <div class="cell-t">{{ cell.temp }}℃</div>
          </div>
        </div>

        <!-- 选中单电芯精细卡 -->
        <div v-if="activeCellDetail" class="cell-detail-box">
          <div class="cell-detail-hd">
            <span>{{ inspectedPackTelemetry.packCode }} · {{ activeCellDetail.code }} 单体精查</span>
            <el-tag size="small" :type="activeCellDetail.status === 'ALARM' ? 'danger' : activeCellDetail.status === 'BALANCING' ? 'warning' : 'success'">
              {{ activeCellDetail.status === 'ALARM' ? '温度/压差异常' : activeCellDetail.status === 'BALANCING' ? '主动均衡' : '健康优良' }}
            </el-tag>
          </div>
          <div class="cell-detail-row">
            <span>电芯端电压：<b>{{ activeCellDetail.voltage }} V</b></span>
            <span>核心温度：<b>{{ activeCellDetail.temp }} ℃</b></span>
            <span>直流内阻：<b>{{ activeCellDetail.internalRes }} mΩ</b></span>
            <span>单体 SOC：<b>{{ activeCellDetail.soc }}%</b></span>
          </div>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { defineAsyncComponent, ref, reactive, computed, watch, nextTick, onMounted, onActivated, onDeactivated, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { aggApi, scadaApi } from '@/api/loadsim'
import { useViewport } from '@/composables/useViewport'
import { safeGetStorageItem, safeSetStorageItem } from '@/utils/storageUtils'
import {
  SYMBOL_CATEGORIES,
  PRESET_TEMPLATES,
  EDGE_MEDIA,
  getNodePorts,
  getEdgeMediumMeta,
  inferEdgeMedium,
  hasCabinetDoor,
  buildPackTelemetry,
  PRIMARY_2D_SWITCH_TYPES,
  isPrimary2DSymbol,
  hasPrimarySymbolCodeBadge,
  resolvePrimarySymbolCodeVisible,
  resolveSymLinePortRatio,
  resolveBusbarEdgePortRatio,
  DEFAULT_NODE_FONT_CONFIG,
  DEFAULT_NODE_FONT_CONFIG_2D,
  DEFAULT_NODE_FONT_CONFIG_3D,
  resolveNodeFontSizes
} from './scada/scadaSymbols'
import ScadaSymbolNode from './scada/ScadaSymbolNode.vue'
const Scada3DScene = defineAsyncComponent(() => import('./scada/Scada3DScene.vue'))
import ScadaAlarmDrawer from './scada/ScadaAlarmDrawer.vue'
import ScadaMinimap from './scada/ScadaMinimap.vue'

defineOptions({ name: 'ScadaCanvasView' })

const projectStore = useProjectStore()
const authStore = useAuthStore()
const { isMobile, isPhone } = useViewport()
const canScadaEdit = computed(() => authStore.hasPermi('loadsim:scada:edit'))
const canScadaRemove = computed(() => authStore.hasPermi('loadsim:scada:remove'))
const canScadaExport = computed(() => authStore.hasPermi('loadsim:scada:export'))
const hasMoreScadaActions = computed(() => canScadaExport.value || canScadaEdit.value || canScadaRemove.value)

const mobileStencilOpen = ref(false)
const mobileInspectorOpen = ref(false)
const closeMobilePanels = () => {
  mobileStencilOpen.value = false
  mobileInspectorOpen.value = false
}
const toggleMobileStencil = () => {
  mobileInspectorOpen.value = false
  mobileStencilOpen.value = !mobileStencilOpen.value
}
const toggleMobileInspector = () => {
  mobileStencilOpen.value = false
  mobileInspectorOpen.value = !mobileInspectorOpen.value
}
watch(isMobile, (mobile) => {
  if (!mobile) closeMobilePanels()
  nextTick(() => resetView())
})

// 工作模式：edit | preview
const mode = ref(canScadaEdit.value ? 'edit' : 'preview')
watch(canScadaEdit, (allowed) => {
  if (!allowed) {
    mode.value = 'preview'
  }
})
const canvasMode = ref('canvas') // 'canvas' | 'rawSvg'
const rawSvgCode = ref('')
const isFullscreen = ref(false)
const is3DScene = ref(false)
const hasMounted3D = ref(false)
const CREATE_NEW_OPTION_VALUE = '__create_blank__'
const PRESET_TEMPLATE_ID_SET = new Set(PRESET_TEMPLATES.map((t) => t.id))
const DEFAULT_PRESET_TEMPLATE_ID = PRESET_TEMPLATES[0]?.id || 'blank'

const isViewActive = ref(true)
const currentTemplateId = ref(DEFAULT_PRESET_TEMPLATE_ID)
const customDiagrams = ref([])
const activeCustomDiagram = computed(
  () => customDiagrams.value.find((d) => d.id === currentTemplateId.value) || null
)
const customNameDraft = ref('')
const createDiagramDialogVisible = ref(false)
const createDiagramNameInputRef = ref(null)
const createDiagramForm = reactive({
  name: '',
  source: 'blank_light'
})

watch(
  activeCustomDiagram,
  (diag) => {
    customNameDraft.value = diag ? diag.name : ''
  },
  { immediate: true }
)

// 左侧图元面板搜索与折叠 / 图层管理切换
const leftPanelTab = ref('symbols') // 'symbols' | 'layers'
const layerKeyword = ref('')
const stencilKeyword = ref('')
const activeCategories = ref(['core_energy', 'power_primary', 'power_symbols_2d', 'hvac_load', 'fire_safety', 'widgets'])
const pointerMode = ref('pan') // 'pan' | 'marquee'
const hoverNode = ref(null)

const filteredCategories = computed(() => {
  const kw = stencilKeyword.value.trim().toLowerCase()
  if (!kw) return SYMBOL_CATEGORIES
  return SYMBOL_CATEGORIES.map((cat) => ({
    ...cat,
    items: cat.items.filter(
      (i) =>
        i.name.toLowerCase().includes(kw) ||
        i.type.toLowerCase().includes(kw) ||
        String(i.defaultProps?.symbolCode || '').toLowerCase().includes(kw)
    )
  })).filter((cat) => cat.items.length > 0)
})

// 画布全局配置与图元/连线数据（默认洁净白色工程风格，支持多背景风格切换与底图上传裁剪）
const canvasConfig = reactive({
  title: '蒙科能碳示范园区 — 源网荷储充与热泵冷热联供全景组态图',
  width: 1440,
  height: 860,
  theme: 'light',
  bgPreset: 'solid_white',
  bgColor: '#ffffff',
  bgImage: '',
  bgImageOpacity: 0.92,
  bgImageFit: 'fill',
  showGrid: true,
  gridSize: 20,
  fontDefaultVersion: 3,
  nameFontSize: DEFAULT_NODE_FONT_CONFIG_2D.nameFontSize,
  valueFontSize: DEFAULT_NODE_FONT_CONFIG_2D.valueFontSize,
  nameFontSize3d: DEFAULT_NODE_FONT_CONFIG_3D.nameFontSize,
  valueFontSize3d: DEFAULT_NODE_FONT_CONFIG_3D.valueFontSize,
  showPrimarySymbolCode: false
})

const isDarkTheme = ref(false)
const defaultEdgeMedium = ref('ac')
const defaultEdgeLineType = ref('ortho')
const defaultEdgeOrthoDir = ref('v')
const defaultEdgeDashStyle = ref('dashed')
const defaultEdgeFlowSymbol = ref('orb')
const nodes = ref([])
const edges = ref([])

const visibleNodes = computed(() => nodes.value.filter((n) => !n.hidden))
const layersReversed = computed(() => {
  const kw = layerKeyword.value.trim().toLowerCase()
  const rev = [...nodes.value].reverse()
  if (!kw) return rev
  return rev.filter(
    (n) =>
      String(n.name || '').toLowerCase().includes(kw) ||
      String(n.props?.code || '').toLowerCase().includes(kw) ||
      String(n.type || '').toLowerCase().includes(kw)
  )
})

// 选中状态（支持单选与多选）
const selectedId = ref(null)
const selectedIds = ref([])
const selectedType = ref(null) // 'node' | 'edge' | null

const isNodeSelected = (id) => selectedType.value === 'node' && (selectedIds.value.includes(id) || selectedId.value === id)

const ensureSymLine3DProps = (node) => {
  if (!node || node.type !== 'sym_line') return
  if (!node.props) node.props = {}
  const isVert = node.props.orientation === 'vertical'
  const fallbackLen = Number((((isVert ? node.height : node.width) || 140) * 0.042).toFixed(2))
  if (!(Number(node.props.length3d) > 0)) node.props.length3d = Math.max(0.2, fallbackLen)
  if (!(Number(node.props.width3d) > 0)) node.props.width3d = 0.05
  if (!(Number(node.props.height3d) > 0)) node.props.height3d = 0.03
  if (node.props.elevation3d == null || node.props.elevation3d === '') node.props.elevation3d = 0.55
}

const syncSymLineLength3D = (node) => {
  if (!node || node.type !== 'sym_line') return
  if (!node.props) node.props = {}
  const isVert = node.props.orientation === 'vertical'
  const spanPx = Number(isVert ? node.height : node.width) || 140
  node.props.length3d = Math.max(0.2, Number((spanPx * 0.042).toFixed(2)))
  recordHistory()
}

const isBusbarType = (type) => type === 'busbar' || type === 'busbar_v'

const ensureBusbarEditableProps = (node) => {
  if (!node || !isBusbarType(node.type)) return
  if (!node.props) node.props = {}
  if (node.props.voltage === undefined || node.props.voltage === null) {
    node.props.voltage = node.type === 'busbar_v' ? '380V / 50Hz' : '0.4kV'
  }
  if (node.props.frequency === undefined || node.props.frequency === null || node.props.frequency === '') {
    node.props.frequency = 50.0
  }
  if (node.props.current === undefined || node.props.current === null || node.props.current === '') {
    node.props.current = 0
  }
  if (node.props.nameOffsetX == null) node.props.nameOffsetX = 0
  if (node.props.nameOffsetY == null) node.props.nameOffsetY = 0
  if (node.props.valueOffsetX == null) node.props.valueOffsetX = 0
  if (node.props.valueOffsetY == null) node.props.valueOffsetY = 0
}

const resetBusbarLabelOffsets = (node) => {
  if (!node || !isBusbarType(node.type)) return
  ensureBusbarEditableProps(node)
  node.props.nameOffsetX = 0
  node.props.nameOffsetY = 0
  node.props.valueOffsetX = 0
  node.props.valueOffsetY = 0
  recordHistory()
}

const setNodeSelection = (ids) => {
  const clean = Array.from(new Set(ids.filter(Boolean)))
  if (clean.length === 1) {
    const target = nodes.value.find((n) => n.id === clean[0])
    if (target?.type === 'sym_line') ensureSymLine3DProps(target)
    if (isBusbarType(target?.type)) ensureBusbarEditableProps(target)
  }
  selectedIds.value = clean
  selectedId.value = clean[0] || null
  selectedType.value = clean.length > 0 ? 'node' : null
}

const clearSelection = () => {
  selectedIds.value = []
  selectedId.value = null
  selectedType.value = null
}

const selectedNode = computed(() =>
  selectedType.value === 'node' ? nodes.value.find((n) => n.id === selectedId.value) || null : null
)
watch(
  selectedNode,
  (node) => {
    if (isBusbarType(node?.type)) ensureBusbarEditableProps(node)
    else if (node?.type === 'sym_line') ensureSymLine3DProps(node)
  },
  { immediate: true }
)
const selectedEdge = computed(() =>
  selectedType.value === 'edge' ? edges.value.find((e) => e.id === selectedId.value) || null : null
)

const fontEditDimension = ref('2d')

const clampCanvasGlobalFont = (val, fallback) => {
  const n = Number(val)
  if (!Number.isFinite(n) || n <= 0) return fallback
  return Number(Math.max(6, Math.min(36, n)).toFixed(1))
}

const activeGlobalNameFontSize = computed({
  get: () =>
    fontEditDimension.value === '3d'
      ? Number(canvasConfig.nameFontSize3d ?? DEFAULT_NODE_FONT_CONFIG_3D.nameFontSize)
      : Number(canvasConfig.nameFontSize ?? DEFAULT_NODE_FONT_CONFIG_2D.nameFontSize),
  set: (val) => {
    if (fontEditDimension.value === '3d') {
      canvasConfig.nameFontSize3d = clampCanvasGlobalFont(val, DEFAULT_NODE_FONT_CONFIG_3D.nameFontSize)
    } else {
      canvasConfig.nameFontSize = clampCanvasGlobalFont(val, DEFAULT_NODE_FONT_CONFIG_2D.nameFontSize)
    }
  }
})

const activeGlobalValueFontSize = computed({
  get: () =>
    fontEditDimension.value === '3d'
      ? Number(canvasConfig.valueFontSize3d ?? DEFAULT_NODE_FONT_CONFIG_3D.valueFontSize)
      : Number(canvasConfig.valueFontSize ?? DEFAULT_NODE_FONT_CONFIG_2D.valueFontSize),
  set: (val) => {
    if (fontEditDimension.value === '3d') {
      canvasConfig.valueFontSize3d = clampCanvasGlobalFont(val, DEFAULT_NODE_FONT_CONFIG_3D.valueFontSize)
    } else {
      canvasConfig.valueFontSize = clampCanvasGlobalFont(val, DEFAULT_NODE_FONT_CONFIG_2D.valueFontSize)
    }
  }
})

const activeGlobalUnifiedFontSize = computed({
  get: () => Number(((activeGlobalNameFontSize.value + activeGlobalValueFontSize.value) / 2).toFixed(1)),
  set: (val) => {
    const fallback =
      fontEditDimension.value === '3d'
        ? DEFAULT_NODE_FONT_CONFIG_3D.nameFontSize
        : DEFAULT_NODE_FONT_CONFIG_2D.nameFontSize
    const nextSize = clampCanvasGlobalFont(val, fallback)
    if (fontEditDimension.value === '3d') {
      canvasConfig.nameFontSize3d = nextSize
      canvasConfig.valueFontSize3d = nextSize
    } else {
      canvasConfig.nameFontSize = nextSize
      canvasConfig.valueFontSize = nextSize
    }
  }
})

const isActiveGlobalFontSplit = computed(
  () => activeGlobalNameFontSize.value !== activeGlobalValueFontSize.value
)

const resetActiveGlobalFontToDefault = () => {
  if (fontEditDimension.value === '3d') {
    canvasConfig.nameFontSize3d = DEFAULT_NODE_FONT_CONFIG_3D.nameFontSize
    canvasConfig.valueFontSize3d = DEFAULT_NODE_FONT_CONFIG_3D.valueFontSize
    ElMessage.success('已恢复 3D 场景默认字号（名称 13 / 数值 13）')
  } else {
    canvasConfig.nameFontSize = DEFAULT_NODE_FONT_CONFIG_2D.nameFontSize
    canvasConfig.valueFontSize = DEFAULT_NODE_FONT_CONFIG_2D.valueFontSize
    ElMessage.success('已恢复 2D 画布默认字号（名称 16 / 数值 16）')
  }
  recordHistory()
}

const applyGlobalFontToAllDiagrams = () => {
  stashCurrentTemplateSnapshot()
  const is3D = fontEditDimension.value === '3d'
  const dimLabel = is3D ? '3D' : '2D'
  const targetName = activeGlobalNameFontSize.value
  const targetVal = activeGlobalValueFontSize.value
  let count = 0
  Object.values(savedTemplatesByKey).forEach((entry) => {
    if (!entry || typeof entry !== 'object') return
    if (!entry.canvas || typeof entry.canvas !== 'object') entry.canvas = {}
    if (is3D) {
      entry.canvas.nameFontSize3d = targetName
      entry.canvas.valueFontSize3d = targetVal
    } else {
      entry.canvas.nameFontSize = targetName
      entry.canvas.valueFontSize = targetVal
    }
    entry.canvas.fontDefaultVersion = 3
    count += 1
  })
  recordHistory()
  saveToCurrentProject(true)
  ElMessage.success(
    `已将 ${dimLabel} 全局字号（名称 ${targetName} / 数值 ${targetVal}）应用到项目内全部 ${Math.max(1, count)} 张组态图`
  )
}

const selectedNodeFonts2d = computed(() =>
  selectedNode.value
    ? resolveNodeFontSizes(selectedNode.value, canvasConfig, '2d')
    : { nameSize: DEFAULT_NODE_FONT_CONFIG_2D.nameFontSize, valueSize: DEFAULT_NODE_FONT_CONFIG_2D.valueFontSize }
)

const selectedNodeFonts3d = computed(() =>
  selectedNode.value
    ? resolveNodeFontSizes(selectedNode.value, canvasConfig, '3d')
    : { nameSize: DEFAULT_NODE_FONT_CONFIG_3D.nameFontSize, valueSize: DEFAULT_NODE_FONT_CONFIG_3D.valueFontSize }
)

const selectedNodeFonts = computed(() =>
  fontEditDimension.value === '3d' ? selectedNodeFonts3d.value : selectedNodeFonts2d.value
)

const hasNodeCustomFontSize = computed(() => {
  const p = selectedNode.value?.props
  if (!p) return false
  if (fontEditDimension.value === '3d') {
    return Boolean(p.nameFontSize3d != null || p.valueFontSize3d != null)
  }
  return Boolean(p.nameFontSize != null || p.valueFontSize != null)
})

const anyNodeHasCustomFontSize = computed(() =>
  nodes.value.some((n) => {
    const p = n?.props
    if (!p) return false
    return fontEditDimension.value === '3d'
      ? p.nameFontSize3d != null || p.valueFontSize3d != null
      : p.nameFontSize != null || p.valueFontSize != null
  })
)

const updateSelectedNodeFontField = (kind, rawVal) => {
  const node = selectedNode.value
  if (!node) return
  if (!node.props) node.props = {}
  const field =
    fontEditDimension.value === '3d'
      ? kind === 'name'
        ? 'nameFontSize3d'
        : 'valueFontSize3d'
      : kind === 'name'
        ? 'nameFontSize'
        : 'valueFontSize'
  const n = Number(rawVal)
  if (!Number.isFinite(n) || n <= 0) {
    delete node.props[field]
    return
  }
  node.props[field] = Number(Math.max(6, Math.min(42, n)).toFixed(1))
}

const selectedNameFontSizeModel = computed({
  get: () => selectedNodeFonts.value.nameSize,
  set: (val) => updateSelectedNodeFontField('name', val)
})

const selectedValueFontSizeModel = computed({
  get: () => selectedNodeFonts.value.valueSize,
  set: (val) => updateSelectedNodeFontField('value', val)
})

const resetSelectedNodeFontSize = () => {
  const node = selectedNode.value
  if (!node?.props) return
  if (fontEditDimension.value === '3d') {
    delete node.props.nameFontSize3d
    delete node.props.valueFontSize3d
  } else {
    delete node.props.nameFontSize
    delete node.props.valueFontSize
  }
  recordHistory()
}

const applySelectedFontSizeToMulti = () => {
  if (selectedIds.value.length < 2 || !selectedNode.value) return
  const { nameSize, valueSize } = selectedNodeFonts.value
  const is3D = fontEditDimension.value === '3d'
  const idSet = new Set(selectedIds.value)
  nodes.value.forEach((n) => {
    if (!idSet.has(n.id)) return
    if (!n.props) n.props = {}
    if (n.type === 'text_label') {
      if (is3D) n.props.fontSize3d = nameSize
      else n.props.fontSize = nameSize
    } else if (is3D) {
      n.props.nameFontSize3d = nameSize
      if (n.type !== 'zone_platform') {
        n.props.valueFontSize3d = valueSize
      }
    } else {
      n.props.nameFontSize = nameSize
      if (n.type !== 'zone_platform') {
        n.props.valueFontSize = valueSize
      }
    }
  })
  recordHistory()
  ElMessage.success(
    `已将 ${is3D ? '3D' : '2D'} 字号（名称 ${nameSize} / 数值 ${valueSize}）应用到所选 ${selectedIds.value.length} 项`
  )
}

const resetAllNodesCustomFontSize = () => {
  const is3D = fontEditDimension.value === '3d'
  let changed = 0
  nodes.value.forEach((n) => {
    if (!n?.props) return
    if (is3D) {
      if (n.props.nameFontSize3d != null || n.props.valueFontSize3d != null) {
        delete n.props.nameFontSize3d
        delete n.props.valueFontSize3d
        changed++
      }
    } else if (n.props.nameFontSize != null || n.props.valueFontSize != null) {
      delete n.props.nameFontSize
      delete n.props.valueFontSize
      changed++
    }
  })
  if (changed > 0) {
    recordHistory()
    ElMessage.success(`已重置 ${changed} 个图元的独立 ${is3D ? '3D' : '2D'} 字号，统一跟随全局配置`)
  }
}

const hasSelectedNodeCustomSymbolCode = computed(() => {
  const node = selectedNode.value
  return Boolean(
    node &&
      hasPrimarySymbolCodeBadge(node.type) &&
      typeof node.props?.showSymbolCode === 'boolean'
  )
})

const anyNodeHasCustomSymbolCode = computed(() =>
  nodes.value.some(
    (n) => hasPrimarySymbolCodeBadge(n?.type) && typeof n?.props?.showSymbolCode === 'boolean'
  )
)

const selectedNodeShowSymbolCodeModel = computed({
  get: () =>
    resolvePrimarySymbolCodeVisible(selectedNode.value, canvasConfig.showPrimarySymbolCode),
  set: (val) => {
    const node = selectedNode.value
    if (!node || !hasPrimarySymbolCodeBadge(node.type)) return
    if (!node.props) node.props = {}
    node.props.showSymbolCode = Boolean(val)
  }
})

const resetSelectedNodeShowSymbolCode = () => {
  const node = selectedNode.value
  if (!node?.props || !hasPrimarySymbolCodeBadge(node.type)) return
  delete node.props.showSymbolCode
  recordHistory()
}

const resetAllNodesCustomSymbolCode = () => {
  let changed = 0
  nodes.value.forEach((n) => {
    if (!n?.props || !hasPrimarySymbolCodeBadge(n.type)) return
    if (typeof n.props.showSymbolCode === 'boolean') {
      delete n.props.showSymbolCode
      changed++
    }
  })
  if (changed > 0) {
    recordHistory()
    ElMessage.success(`已重置 ${changed} 个一次图元的种类符号框配置，统一跟随全局`)
  }
}

// 视口缩放与平移
const viewportRef = ref(null)
const svgRootRef = ref(null)
const scada3dRef = ref(null)
const viewportSize = reactive({ width: 1120, height: 680 })
const zoom = ref(0.85)
const pan = reactive({ x: 16, y: 12 })
const isPanning = ref(false)
const panStart = reactive({ x: 0, y: 0, originX: 0, originY: 0 })

// 矩形框选状态
const marqueeState = reactive({
  active: false,
  startX: 0,
  startY: 0,
  currX: 0,
  currY: 0,
  additive: false
})

const marqueeRect = computed(() => ({
  x: Math.min(marqueeState.startX, marqueeState.currX),
  y: Math.min(marqueeState.startY, marqueeState.currY),
  w: Math.abs(marqueeState.currX - marqueeState.startX),
  h: Math.abs(marqueeState.currY - marqueeState.startY)
}))

// 节点拖拽与缩放状态（支持多选联合拖拽与标签独立拖动）
const dragState = reactive({
  mode: null, // 'move' | 'resize' | 'label'
  node: null,
  resizeDir: null,
  labelKind: null,
  startX: 0,
  startY: 0,
  origX: 0,
  origY: 0,
  origW: 0,
  origH: 0,
  origOffsetX: 0,
  origOffsetY: 0,
  labelMoved: false,
  origPositions: []
})

// ==================== 实时阈值告警引擎与展示态远程操控 ====================
const alarmDrawerVisible = ref(false)
const ackedAlarmKeys = ref({})
const clipboardNodes = ref([])
const showcaseControlVisible = ref(false)
const showcaseNode = ref(null)

const BREAKER_TYPES = new Set(['rccb', 'vcb_breaker', ...PRIMARY_2D_SWITCH_TYPES])
const isBreakerType = (type) => BREAKER_TYPES.has(type)

const getNodeMonitoredMetric = (node) => {
  const p = node.props || {}
  if (p.value !== undefined && p.value !== '') return { label: '测点读数', val: Number(p.value), unit: p.unit || '' }
  if (p.activePower !== undefined && p.activePower !== '') return { label: '实时功率', val: Number(p.activePower), unit: p.unit || 'kW' }
  if (node.type === 'rccb' && p.residualCurrent !== undefined && p.residualCurrent !== '') return { label: '剩余电流', val: Number(p.residualCurrent), unit: 'mA' }
  if (node.type === 'smoke_detector' && p.smokeDensity !== undefined && p.smokeDensity !== '') return { label: '烟雾浓度', val: Number(p.smokeDensity), unit: '%obs/m' }
  if (node.type === 'sound_light_alarm' && p.soundDb !== undefined && p.soundDb !== '') return { label: '声压级', val: Number(p.soundDb), unit: 'dB' }
  if (node.type === 'fire_alarm_controller' && p.onlinePoints !== undefined && p.onlinePoints !== '') return { label: '在线点数', val: Number(p.onlinePoints), unit: '点' }
  if (node.type === 'fire_network_switch' && p.activePorts !== undefined && p.activePorts !== '') return { label: '在线端口', val: Number(p.activePorts), unit: '口' }
  if (node.type === 'exit_sign' && p.batteryPct !== undefined && p.batteryPct !== '') return { label: '备电电量', val: Number(p.batteryPct), unit: '%' }
  if (node.type === 'hydrant_button' && p.pressure !== undefined && p.pressure !== '') return { label: '管网水压', val: Number(p.pressure), unit: 'MPa' }
  if (p.current !== undefined && p.current !== '') return { label: '运行电流', val: Number(p.current), unit: p.unit || 'A' }
  if (p.loadRate !== undefined && p.loadRate !== '') return { label: '负载率', val: Number(p.loadRate), unit: '%' }
  if (p.supplyTemp !== undefined && p.supplyTemp !== '') return { label: '供水温度', val: Number(p.supplyTemp), unit: '℃' }
  if (p.temperature !== undefined && p.temperature !== '') return { label: '监测温度', val: Number(p.temperature), unit: '℃' }
  if (p.soc !== undefined && p.soc !== '') return { label: '储能 SOC', val: Number(p.soc), unit: '%' }
  return null
}

const activeAlarms = computed(() => {
  const list = []
  const nowStr = `${String(simHour.value).padStart(2, '0')}:00`
  for (const node of nodes.value) {
    const p = node.props || {}
    if (p.status === 'ALARM') {
      const key = `${node.id}::STATUS_ALARM`
      list.push({
        id: key,
        nodeId: node.id,
        nodeName: node.name,
        code: p.code || '',
        metricLabel: '设备状态',
        valueText: '故障 ALARM',
        thresholdText: '状态异常触发',
        level: 'CRITICAL',
        rule: '设备故障',
        time: ackedAlarmKeys.value[key]?.time || nowStr,
        acknowledged: Boolean(ackedAlarmKeys.value[key])
      })
    }
    if (node.type === 'rccb' && p.tripThreshold && Number(p.residualCurrent) >= Number(p.tripThreshold)) {
      const key = `${node.id}::RCCB_TRIP`
      list.push({
        id: key,
        nodeId: node.id,
        nodeName: node.name,
        code: p.code || '',
        metricLabel: '剩余漏电流',
        valueText: `${p.residualCurrent} mA`,
        thresholdText: `>= ${p.tripThreshold} mA`,
        level: 'CRITICAL',
        rule: '漏电动作越限',
        time: ackedAlarmKeys.value[key]?.time || nowStr,
        acknowledged: Boolean(ackedAlarmKeys.value[key])
      })
    }
    const metric = getNodeMonitoredMetric(node)
    if (!metric || Number.isNaN(metric.val)) continue
    const hi = p.alarmHigh !== undefined && p.alarmHigh !== null && p.alarmHigh !== '' ? Number(p.alarmHigh) : null
    const lo = p.alarmLow !== undefined && p.alarmLow !== null && p.alarmLow !== '' ? Number(p.alarmLow) : null

    if (hi !== null && !Number.isNaN(hi) && metric.val >= hi) {
      const isHH = metric.val >= hi * 1.15
      const key = `${node.id}::HIGH::${hi}`
      list.push({
        id: key,
        nodeId: node.id,
        nodeName: node.name,
        code: p.code || '',
        metricLabel: metric.label,
        valueText: `${metric.val} ${metric.unit}`.trim(),
        thresholdText: `>= ${hi} ${metric.unit}`.trim(),
        level: isHH ? 'CRITICAL' : 'WARNING',
        rule: isHH ? 'HH 严重越上限' : 'H 越上限',
        time: ackedAlarmKeys.value[key]?.time || nowStr,
        acknowledged: Boolean(ackedAlarmKeys.value[key])
      })
    } else if (lo !== null && !Number.isNaN(lo) && metric.val <= lo) {
      const key = `${node.id}::LOW::${lo}`
      list.push({
        id: key,
        nodeId: node.id,
        nodeName: node.name,
        code: p.code || '',
        metricLabel: metric.label,
        valueText: `${metric.val} ${metric.unit}`.trim(),
        thresholdText: `<= ${lo} ${metric.unit}`.trim(),
        level: 'WARNING',
        rule: 'L 越下限',
        time: ackedAlarmKeys.value[key]?.time || nowStr,
        acknowledged: Boolean(ackedAlarmKeys.value[key])
      })
    }
  }
  return list
})

const unackedAlarmCount = computed(() => activeAlarms.value.filter((a) => !a.acknowledged).length)
const alarmingNodeIdSet = computed(() => new Set(activeAlarms.value.map((a) => a.nodeId)))

const showcaseMiniTrendPoints = computed(() => {
  const n = showcaseNode.value
  if (!n) return ''
  const metric = getNodeMonitoredMetric(n)
  const base = metric && !Number.isNaN(metric.val) ? Math.max(10, Math.abs(metric.val)) : 120
  const pts = []
  for (let h = 0; h < 24; h++) {
    const k = 0.55 + Math.max(0, Math.sin(((h - 6) / 14) * Math.PI)) * 0.65
    const x = 14 + (h / 23) * 412
    const y = 60 - Math.min(1.25, k) * 40 * (0.8 + (base % 7) * 0.03)
    pts.push(`${x.toFixed(1)},${Math.max(10, Math.min(64, y)).toFixed(1)}`)
  }
  return pts.join(' ')
})

// 智能对齐辅助线
const alignGuides = reactive({ x: null, y: null })

// 端口连线状态
const connectingState = reactive({
  active: false,
  sourceNode: null,
  sourcePort: null,
  startX: 0,
  startY: 0,
  currX: 0,
  currY: 0,
  snapLine: null
})

// 撤销/重做历史栈与持久化状态管理
const historyStack = ref([])
const historyIndex = ref(-1)
let activeTemplateSnapshotId = DEFAULT_PRESET_TEMPLATE_ID
let savedTemplatesByKey = {}
let hasDirtyUserEdit = false
let isHydratingSnapshot = false
let autoSaveTimer = null
let activeProjectId = null
let loadSeq = 0
const syncSourceLabel = ref('默认典型日')
const linkedTypical24h = ref(null)
const linkedRooftopPv = ref(null)

const getStorageKey = (pid) => {
  const num = Number(pid)
  return num > 0 ? `ry_loadsim_scada_diagram_v5_${num}` : null
}

const safeWriteStorage = (key, valueStr) => {
  const ok = safeSetStorageItem(key, valueStr, { critical: false })
  if (!ok) {
    console.warn('SCADA 浏览器本地缓存超出配额，已跳过本地缓存（服务器数据库保存不受影响）')
  }
  return ok
}

const migrateLegacyNodes = (list) =>
  (Array.isArray(list) ? list : []).map((n) =>
    n?.type === 'ess_storage'
      ? {
          ...n,
          type: 'liquid_bess_container',
          props: {
            doorOpen: false,
            clusters: 6,
            modules: 8,
            ...(n.props || {})
          }
        }
      : n
  )

const stashCurrentTemplateSnapshot = () => {
  const tplKey = activeTemplateSnapshotId || currentTemplateId.value || DEFAULT_PRESET_TEMPLATE_ID
  if (tplKey === CREATE_NEW_OPTION_VALUE) return
  if (canvasMode.value === 'rawSvg' && rawSvgHostRef.value?.innerHTML) {
    rawSvgCode.value = rawSvgHostRef.value.innerHTML
  }
  savedTemplatesByKey[tplKey] = {
    canvasMode: canvasMode.value,
    rawSvgCode: canvasMode.value === 'rawSvg' ? rawSvgCode.value : '',
    canvas: JSON.parse(JSON.stringify({ ...canvasConfig })),
    nodes: JSON.parse(JSON.stringify(nodes.value)),
    edges: JSON.parse(JSON.stringify(edges.value)),
    updatedAt: Date.now()
  }
}

const buildScadaPayloadObj = () => ({
  version: 5,
  templateId: currentTemplateId.value,
  canvasMode: canvasMode.value,
  rawSvgCode: canvasMode.value === 'rawSvg' ? rawSvgCode.value : '',
  is3DScene: is3DScene.value,
  canvas: { ...canvasConfig },
  nodes: nodes.value,
  edges: edges.value,
  customDiagrams: customDiagrams.value,
  byTemplate: savedTemplatesByKey,
  updatedAt: Date.now()
})

const buildScadaResultSummary = (updatedAt) => ({
  templateId: currentTemplateId.value,
  canvasMode: canvasMode.value,
  canvasTitle: canvasConfig.title,
  customDiagramCount: customDiagrams.value.length,
  nodeCount: nodes.value.length,
  edgeCount: edges.value.length,
  updatedAt
})

const saveToCurrentProject = async (silent = false, explicitPid = undefined) => {
  if (!canScadaEdit.value) {
    return
  }
  const isSilent = silent === true
  if (autoSaveTimer) {
    clearTimeout(autoSaveTimer)
    autoSaveTimer = null
  }
  const rawPid = explicitPid ?? activeProjectId ?? projectStore.currentProjectId
  const pid = Number(rawPid)
  const storageKey = getStorageKey(pid)
  if (!pid || !storageKey) return

  stashCurrentTemplateSnapshot()
  const payloadObj = buildScadaPayloadObj()
  const localOk = safeWriteStorage(storageKey, JSON.stringify(payloadObj))
  let dbOk = false
  try {
    await scadaApi.save(
      {
        projectId: pid,
        config: payloadObj,
        result: buildScadaResultSummary(payloadObj.updatedAt)
      },
      isSilent ? { silentError: true } : {}
    )
    dbOk = true
    if (pid === Number(projectStore.currentProjectId)) {
      await projectStore.fetchSharedContext(pid)
    }
  } catch (_) {
    dbOk = false
  }

  if (dbOk || localOk) {
    hasDirtyUserEdit = false
  }
  if (!isSilent) {
    const projName = projectStore.currentProject?.projectName || '当前项目'
    if (dbOk) {
      ElMessage.success(`组态画布已保存到【${projName}】数据库！`)
    } else if (localOk) {
      ElMessage.warning(`已暂存至本地缓存，但写入【${projName}】服务器失败，请检查网络或权限`)
    } else {
      ElMessage.error('保存失败：请导出 .json 工程备份后重试')
    }
  }
}

const scheduleAutoSave = () => {
  if (isHydratingSnapshot || !canScadaEdit.value) return
  hasDirtyUserEdit = true
  if (autoSaveTimer) clearTimeout(autoSaveTimer)
  autoSaveTimer = setTimeout(() => {
    saveToCurrentProject(true)
  }, 400)
}

const recordHistory = (skipAutoSave = false) => {
  const snapshot = JSON.stringify({
    canvas: { ...canvasConfig },
    nodes: nodes.value,
    edges: edges.value
  })
  if (historyIndex.value >= 0 && historyStack.value[historyIndex.value] === snapshot) {
    return
  }
  historyStack.value = historyStack.value.slice(0, historyIndex.value + 1)
  historyStack.value.push(snapshot)
  if (historyStack.value.length > 40) {
    historyStack.value.shift()
  }
  historyIndex.value = historyStack.value.length - 1
  if (!skipAutoSave) scheduleAutoSave()
}

const applyCanvasConfigPatch = (patch = {}, resetFontsToDefault = false) => {
  Object.assign(canvasConfig, patch)
  if (resetFontsToDefault) {
    canvasConfig.bgPreset = patch?.bgPreset || (patch?.theme === 'dark' ? 'dark_radial' : 'solid_white')
    canvasConfig.bgImage = patch?.bgImage || ''
    canvasConfig.bgImageOpacity = patch?.bgImageOpacity ?? 0.92
    canvasConfig.bgImageFit = patch?.bgImageFit || 'fill'
  }
  const isLegacyDefaultPair =
    !patch?.fontDefaultVersion &&
    Number(patch?.nameFontSize) === 11 &&
    Number(patch?.valueFontSize) === 12
  const fallbackName = resetFontsToDefault
    ? DEFAULT_NODE_FONT_CONFIG_2D.nameFontSize
    : (canvasConfig.nameFontSize ?? DEFAULT_NODE_FONT_CONFIG_2D.nameFontSize)
  const fallbackVal = resetFontsToDefault
    ? DEFAULT_NODE_FONT_CONFIG_2D.valueFontSize
    : (canvasConfig.valueFontSize ?? DEFAULT_NODE_FONT_CONFIG_2D.valueFontSize)
  const fallbackName3d = resetFontsToDefault
    ? DEFAULT_NODE_FONT_CONFIG_3D.nameFontSize
    : (canvasConfig.nameFontSize3d ?? DEFAULT_NODE_FONT_CONFIG_3D.nameFontSize)
  const fallbackVal3d = resetFontsToDefault
    ? DEFAULT_NODE_FONT_CONFIG_3D.valueFontSize
    : (canvasConfig.valueFontSize3d ?? DEFAULT_NODE_FONT_CONFIG_3D.valueFontSize)
  canvasConfig.nameFontSize =
    !isLegacyDefaultPair && Number(patch?.nameFontSize) > 0 ? Number(patch.nameFontSize) : fallbackName
  canvasConfig.valueFontSize =
    !isLegacyDefaultPair && Number(patch?.valueFontSize) > 0 ? Number(patch.valueFontSize) : fallbackVal
  canvasConfig.nameFontSize3d =
    Number(patch?.nameFontSize3d) > 0 ? Number(patch.nameFontSize3d) : fallbackName3d
  canvasConfig.valueFontSize3d =
    Number(patch?.valueFontSize3d) > 0 ? Number(patch.valueFontSize3d) : fallbackVal3d
  canvasConfig.fontDefaultVersion = 3
  canvasConfig.showPrimarySymbolCode =
    typeof patch?.showPrimarySymbolCode === 'boolean'
      ? patch.showPrimarySymbolCode
      : resetFontsToDefault
        ? false
        : Boolean(canvasConfig.showPrimarySymbolCode)
}

const applySnapshot = (snapshotInput, markDirtyAfterHydrate = false) => {
  isHydratingSnapshot = true
  try {
    const parsed = typeof snapshotInput === 'string' ? JSON.parse(snapshotInput) : snapshotInput
    if (!parsed || typeof parsed !== 'object') return
    const isBareSingleCanvasImport =
      !parsed.templateId &&
      !Array.isArray(parsed.customDiagrams) &&
      (!parsed.byTemplate || typeof parsed.byTemplate !== 'object')

    applyCanvasConfigPatch(parsed.canvas || {}, true)
    isDarkTheme.value = canvasConfig.theme !== 'light'
    nodes.value = migrateLegacyNodes(parsed.nodes)
    edges.value = Array.isArray(parsed.edges) ? parsed.edges : []

    if (!isBareSingleCanvasImport) {
      if (parsed.byTemplate && typeof parsed.byTemplate === 'object') {
        const cleaned = {}
        Object.entries(parsed.byTemplate).forEach(([k, v]) => {
          if (v && Array.isArray(v.nodes)) {
            cleaned[k] = { ...v, nodes: migrateLegacyNodes(v.nodes) }
          }
        })
        savedTemplatesByKey = cleaned
      } else {
        savedTemplatesByKey = {}
      }

      const nextCustom = []
      const seenCustomIds = new Set()
      const pushCustom = (item) => {
        if (!item || !item.id || PRESET_TEMPLATE_ID_SET.has(item.id) || item.id === CREATE_NEW_OPTION_VALUE) return
        if (seenCustomIds.has(item.id)) return
        seenCustomIds.add(item.id)
        nextCustom.push({
          id: String(item.id),
          name: String(item.name || '').trim() || '新建组态图',
          createdAt: Number(item.createdAt) || Date.now()
        })
      }

      if (Array.isArray(parsed.customDiagrams)) {
        parsed.customDiagrams.forEach(pushCustom)
      }

      // 兼容旧版保存的数据中仅通过 templateId / byTemplate['blank'] 记录的新增组态图
      Object.entries(savedTemplatesByKey).forEach(([k, v]) => {
        if (!PRESET_TEMPLATE_ID_SET.has(k) && !seenCustomIds.has(k)) {
          pushCustom({
            id: k,
            name: v?.canvas?.title || (k === 'blank' ? '新建空白组态画布' : k),
            createdAt: v?.updatedAt || Date.now()
          })
        }
      })
      if (parsed.templateId && !PRESET_TEMPLATE_ID_SET.has(parsed.templateId) && !seenCustomIds.has(parsed.templateId)) {
        pushCustom({
          id: parsed.templateId,
          name: parsed.canvas?.title || (parsed.templateId === 'blank' ? '新建空白组态画布' : parsed.templateId),
          createdAt: parsed.updatedAt || Date.now()
        })
      }
      customDiagrams.value = nextCustom
    }

    if (parsed.templateId && parsed.templateId !== CREATE_NEW_OPTION_VALUE) {
      currentTemplateId.value = parsed.templateId
      activeTemplateSnapshotId = parsed.templateId
    } else {
      activeTemplateSnapshotId = currentTemplateId.value
    }

    canvasMode.value = parsed.canvasMode === 'rawSvg' ? 'rawSvg' : 'canvas'
    rawSvgCode.value = parsed.rawSvgCode || ''
    if (canvasMode.value === 'rawSvg' && rawSvgCode.value) {
      nextTick(() => {
        if (rawSvgHostRef.value) {
          rawSvgHostRef.value.innerHTML = rawSvgCode.value
          extractRawSvgBindings()
        }
      })
    }
  } catch (e) {
    // ignore
  } finally {
    nextTick(() => {
      isHydratingSnapshot = false
      if (markDirtyAfterHydrate) {
        scheduleAutoSave()
      }
    })
  }
}

const undo = () => {
  if (historyIndex.value > 0) {
    historyIndex.value -= 1
    applySnapshot(historyStack.value[historyIndex.value], true)
  }
}

const redo = () => {
  if (historyIndex.value < historyStack.value.length - 1) {
    historyIndex.value += 1
    applySnapshot(historyStack.value[historyIndex.value], true)
  }
}

const loadTemplate = (templateId, silent = false) => {
  isHydratingSnapshot = true
  canvasMode.value = 'canvas'
  rawSvgCode.value = ''
  ackedAlarmKeys.value = {}
  activeTemplateSnapshotId = templateId
  if (templateId === 'blank' || !PRESET_TEMPLATE_ID_SET.has(templateId)) {
    const customMeta = customDiagrams.value.find((d) => d.id === templateId)
    applyCanvasConfigPatch({ title: customMeta?.name || '新建源网荷储组态画布' }, true)
    nodes.value = []
    edges.value = []
    clearSelection()
    recordHistory(true)
    nextTick(() => { isHydratingSnapshot = false })
    return
  }
  const tpl = PRESET_TEMPLATES.find((t) => t.id === templateId) || PRESET_TEMPLATES[0]
  const copy = JSON.parse(JSON.stringify(tpl))
  applyCanvasConfigPatch(copy.canvas || {}, true)
  isDarkTheme.value = canvasConfig.theme !== 'light'
  nodes.value = copy.nodes
  edges.value = copy.edges
  clearSelection()
  recordHistory(true)
  nextTick(() => { isHydratingSnapshot = false })
  if (!silent) {
    ElMessage.success(`已加载组态模板：${tpl.name}`)
  }
}

const resetTransientCanvasState = () => {
  if (autoSaveTimer) {
    clearTimeout(autoSaveTimer)
    autoSaveTimer = null
  }
  clearSelection()
  cancelConnecting()
  ackedAlarmKeys.value = {}
  hoverNode.value = null
  alarmDrawerVisible.value = false
  showcaseNode.value = null
  rawSvgCode.value = ''
  savedTemplatesByKey = {}
  customDiagrams.value = []
  linkedTypical24h.value = null
  linkedRooftopPv.value = null
  syncSourceLabel.value = '默认典型日'
}

const resetHistoryFromCurrent = () => {
  historyStack.value = [
    JSON.stringify({
      canvas: { ...canvasConfig },
      nodes: nodes.value,
      edges: edges.value
    })
  ]
  historyIndex.value = 0
}

const loadProjectDiagramOrDefault = async () => {
  const pid = Number(projectStore.currentProjectId)
  const reqId = ++loadSeq
  resetTransientCanvasState()

  if (pid > 0) {
    activeProjectId = pid
    try {
      const res = await scadaApi.getSaved(pid, { silentError: true })
      if (reqId !== loadSeq) return
      if (res.data?.exists && res.data?.config) {
        applySnapshot(res.data.config, false)
        const sk = getStorageKey(pid)
        if (sk) safeWriteStorage(sk, JSON.stringify(res.data.config))
        resetHistoryFromCurrent()
        hasDirtyUserEdit = false
        await syncProjectLoadCurve(true)
        return
      }
    } catch (_) {
      if (reqId !== loadSeq) return
    }

    const storageKey = getStorageKey(pid)
    const localSaved = storageKey ? safeGetStorageItem(storageKey, null) : null
    if (localSaved) {
      try {
        applySnapshot(localSaved, false)
        resetHistoryFromCurrent()
        hasDirtyUserEdit = false
        await syncProjectLoadCurve(true)
        return
      } catch (e) {
        // fallback to preset
      }
    }
  } else {
    activeProjectId = null
  }

  savedTemplatesByKey = {}
  customDiagrams.value = []
  currentTemplateId.value = DEFAULT_PRESET_TEMPLATE_ID
  activeTemplateSnapshotId = DEFAULT_PRESET_TEMPLATE_ID
  loadTemplate(currentTemplateId.value, true)
  hasDirtyUserEdit = false
  await syncProjectLoadCurve(true)
}

const nextDefaultDiagramName = () => {
  const existingNames = new Set(customDiagrams.value.map((d) => d.name))
  let idx = customDiagrams.value.length + 1
  while (existingNames.has(`新建组态图 ${idx}`)) {
    idx += 1
  }
  return `新建组态图 ${idx}`
}

const openCreateDiagramDialog = () => {
  createDiagramForm.name = nextDefaultDiagramName()
  createDiagramForm.source = isDarkTheme.value ? 'blank_dark' : 'blank_light'
  createDiagramDialogVisible.value = true
}

const focusCreateDiagramInput = () => {
  nextTick(() => {
    const inp = createDiagramNameInputRef.value
    inp?.focus?.()
    inp?.select?.()
  })
}

const confirmCreateDiagram = () => {
  if (!createDiagramDialogVisible.value) return
  const name = String(createDiagramForm.name || '').trim()
  if (!name) {
    ElMessage.warning('请输入组态图名称')
    return
  }
  if (customDiagrams.value.some((d) => d.name === name)) {
    ElMessage.warning(`已存在名为「${name}」的新增组态图，请更换名称`)
    return
  }

  stashCurrentTemplateSnapshot()

  const newId = `custom_${Date.now()}_${Math.floor(Math.random() * 1000)}`
  const now = Date.now()
  customDiagrams.value.push({ id: newId, name, createdAt: now })

  isHydratingSnapshot = true
  try {
    ackedAlarmKeys.value = {}
    if (createDiagramForm.source === 'clone_current') {
      if (canvasMode.value === 'rawSvg' && rawSvgHostRef.value?.innerHTML) {
        const clonedSvg = rawSvgHostRef.value.innerHTML
        canvasMode.value = 'rawSvg'
        rawSvgCode.value = clonedSvg
        nextTick(() => {
          if (rawSvgHostRef.value) {
            rawSvgHostRef.value.innerHTML = rawSvgCode.value
            extractRawSvgBindings()
          }
        })
      } else {
        canvasMode.value = 'canvas'
        rawSvgCode.value = ''
        nodes.value = migrateLegacyNodes(JSON.parse(JSON.stringify(nodes.value)))
        edges.value = JSON.parse(JSON.stringify(edges.value))
      }
      canvasConfig.title = name
    } else {
      const useDark = createDiagramForm.source === 'blank_dark'
      canvasMode.value = 'canvas'
      rawSvgCode.value = ''
      canvasConfig.title = name
      canvasConfig.width = 1480
      canvasConfig.height = 880
      canvasConfig.gridSize = 20
      canvasConfig.theme = useDark ? 'dark' : 'light'
      canvasConfig.bgPreset = useDark ? 'dark_radial' : 'solid_white'
      canvasConfig.bgColor = useDark ? '#0b1220' : '#ffffff'
      canvasConfig.bgImage = ''
      canvasConfig.bgImageOpacity = 0.92
      canvasConfig.bgImageFit = 'fill'
      canvasConfig.showGrid = !useDark
      canvasConfig.fontDefaultVersion = 3
      canvasConfig.nameFontSize = DEFAULT_NODE_FONT_CONFIG_2D.nameFontSize
      canvasConfig.valueFontSize = DEFAULT_NODE_FONT_CONFIG_2D.valueFontSize
      canvasConfig.nameFontSize3d = DEFAULT_NODE_FONT_CONFIG_3D.nameFontSize
      canvasConfig.valueFontSize3d = DEFAULT_NODE_FONT_CONFIG_3D.valueFontSize
      canvasConfig.showPrimarySymbolCode = false
      isDarkTheme.value = useDark
      nodes.value = []
      edges.value = []
    }

    currentTemplateId.value = newId
    activeTemplateSnapshotId = newId
    is3DScene.value = false
    mode.value = 'edit'
    clearSelection()
    cancelConnecting()
    resetHistoryFromCurrent()
  } finally {
    nextTick(() => {
      isHydratingSnapshot = false
    })
  }

  createDiagramDialogVisible.value = false
  stashCurrentTemplateSnapshot()
  const hasPid = Number(activeProjectId ?? projectStore.currentProjectId) > 0
  hasDirtyUserEdit = !hasPid
  if (hasPid) {
    saveToCurrentProject(true)
  }
  setTimeout(() => resetView(), 50)
  ElMessage.success(`已新增组态图：${name}`)
}

const renameCustomDiagram = (diagId, rawNewName) => {
  const target = customDiagrams.value.find((d) => d.id === diagId)
  if (!target) return false
  const nextName = String(rawNewName || '').trim()
  if (!nextName) {
    ElMessage.warning('组态图名称不能为空')
    customNameDraft.value = target.name
    return false
  }
  if (customDiagrams.value.some((d) => d.id !== diagId && d.name === nextName)) {
    ElMessage.warning(`已存在名为「${nextName}」的新增组态图，请使用其他名称`)
    customNameDraft.value = target.name
    return false
  }
  const oldName = target.name
  if (oldName === nextName) return true
  target.name = nextName
  customNameDraft.value = nextName
  if (currentTemplateId.value === diagId && (!canvasConfig.title || canvasConfig.title === oldName)) {
    canvasConfig.title = nextName
  }
  if (savedTemplatesByKey[diagId]?.canvas && (!savedTemplatesByKey[diagId].canvas.title || savedTemplatesByKey[diagId].canvas.title === oldName)) {
    savedTemplatesByKey[diagId].canvas.title = nextName
  }
  saveToCurrentProject(true)
  return true
}

const promptRenameCustomDiagram = () => {
  const target = activeCustomDiagram.value
  if (!target) return
  ElMessageBox.prompt('请输入新的组态图名称', '编辑组态图名称', {
    confirmButtonText: '保存名称',
    cancelButtonText: '取消',
    inputValue: target.name,
    inputValidator: (val) => {
      const trimmed = String(val || '').trim()
      if (!trimmed) return '组态图名称不能为空'
      if (customDiagrams.value.some((d) => d.id !== target.id && d.name === trimmed)) {
        return `已存在名为「${trimmed}」的新增组态图`
      }
      return true
    }
  })
    .then(({ value }) => {
      if (renameCustomDiagram(target.id, value)) {
        ElMessage.success(`组态图已重命名为：${String(value).trim()}`)
      }
    })
    .catch(() => {})
}

const commitCustomDiagramNameFromInspector = (val) => {
  const target = activeCustomDiagram.value
  if (!target) return
  const prevName = target.name
  if (renameCustomDiagram(target.id, val) && target.name !== prevName) {
    ElMessage.success(`已更新组态图名称：${target.name}`)
  }
}

const deleteCurrentCustomDiagram = () => {
  if (!canScadaRemove.value) {
    ElMessage.warning('当前账号没有组态删除权限！')
    return
  }
  const target = activeCustomDiagram.value
  if (!target) return
  ElMessageBox.confirm(`确定删除新增组态图「${target.name}」吗？删除后画布内容将不可恢复。`, '删除确认', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消'
  })
    .then(() => {
      const delId = target.id
      customDiagrams.value = customDiagrams.value.filter((d) => d.id !== delId)
      delete savedTemplatesByKey[delId]
      const fallbackId = customDiagrams.value[0]?.id || PRESET_TEMPLATES[0].id
      activeTemplateSnapshotId = ''
      currentTemplateId.value = fallbackId
      handleTemplateChange(fallbackId)
      ElMessage.success(`已删除组态图：${target.name}`)
    })
    .catch(() => {})
}

const handleTemplateChange = (val) => {
  if (val === CREATE_NEW_OPTION_VALUE) {
    currentTemplateId.value = activeTemplateSnapshotId || PRESET_TEMPLATES[0].id
    openCreateDiagramDialog()
    return
  }
  const prevTpl = activeTemplateSnapshotId
  if (prevTpl && prevTpl !== val) {
    stashCurrentTemplateSnapshot()
  }
  activeTemplateSnapshotId = val
  const cached = savedTemplatesByKey[val]
  if (cached && Array.isArray(cached.nodes)) {
    isHydratingSnapshot = true
    canvasMode.value = cached.canvasMode === 'rawSvg' ? 'rawSvg' : 'canvas'
    rawSvgCode.value = cached.rawSvgCode || ''
    applyCanvasConfigPatch(JSON.parse(JSON.stringify(cached.canvas || {})), true)
    isDarkTheme.value = canvasConfig.theme !== 'light'
    nodes.value = migrateLegacyNodes(JSON.parse(JSON.stringify(cached.nodes)))
    edges.value = JSON.parse(JSON.stringify(cached.edges || []))
    if (canvasMode.value === 'rawSvg' && rawSvgCode.value) {
      nextTick(() => {
        if (rawSvgHostRef.value) {
          rawSvgHostRef.value.innerHTML = rawSvgCode.value
          extractRawSvgBindings()
        }
      })
    }
    clearSelection()
    recordHistory(true)
    nextTick(() => { isHydratingSnapshot = false })
    saveToCurrentProject(true)
    const tplTitle =
      PRESET_TEMPLATES.find((t) => t.id === val)?.name ||
      customDiagrams.value.find((d) => d.id === val)?.name ||
      canvasConfig.title ||
      '自定义组态图'
    ElMessage.success(`已切换并恢复上次编辑内容：${tplTitle}`)
    return
  }
  loadTemplate(val)
  saveToCurrentProject(true)
}

const handleModeChange = (val) => {
  if (val === 'preview') {
    clearSelection()
    cancelConnecting()
  } else {
    is3DScene.value = false
    hoverNode.value = null
  }
}

const toggle3DScene = () => {
  is3DScene.value = !is3DScene.value
  if (is3DScene.value) {
    hasMounted3D.value = true
    mode.value = 'preview'
    cancelConnecting()
  }
}

const handle3DSelectNode = (nodeId) => {
  if (!nodeId) {
    clearSelection()
    return
  }
  setNodeSelection([nodeId])
}

const toggleSwitchNode = (node) => {
  node.props.status = node.props.status === 'RUNNING' ? 'STOPPED' : 'RUNNING'
  if (node.type === 'vcb_breaker') {
    node.props.operations = (Number(node.props.operations) || 0) + 1
  }
  syncSwitchEdges(node)
  scheduleAutoSave()
  const label = isBreakerType(node.type)
    ? node.props.status === 'RUNNING'
      ? '合闸导通'
      : '分闸断开'
    : node.props.status === 'RUNNING'
      ? '开启导通'
      : '关闭截断'
  ElMessage.info(`${node.name} 已切换为：${label}`)
}

const handle3DToggleSwitch = (node) => {
  toggleSwitchNode(node)
}

const packDrawerVisible = ref(false)
const selectedPackState = ref(null)
const packSelector = reactive({ clusterIdx: 1, packIdx: 1 })
const selectedCellIdx = ref(1)

const isNodeDoorOpened = (node) => {
  if (!node) return false
  if (node.props?.doorOpen !== undefined) return Boolean(node.props.doorOpen)
  return ['battery_rack', 'bess_rack_container'].includes(node.type)
}

const handleToggleDoor = (node, forceOpen = undefined) => {
  if (!node || !hasCabinetDoor(node.type)) return
  if (!node.props) node.props = {}
  const nextVal = forceOpen !== undefined ? Boolean(forceOpen) : !isNodeDoorOpened(node)
  node.props.doorOpen = nextVal
  recordHistory()
  ElMessage.success(`${node.name} 已${nextVal ? '打开柜门，可点击内部电池包查看电芯状态' : '关闭柜门'}`)
}

const handleToggleAllDoors = (openFlag) => {
  let changed = 0
  nodes.value.forEach((n) => {
    if (hasCabinetDoor(n.type)) {
      if (!n.props) n.props = {}
      n.props.doorOpen = Boolean(openFlag)
      changed++
    }
  })
  if (changed > 0) {
    recordHistory()
    ElMessage.success(`已为 ${changed} 台储能电池设备一键${openFlag ? '打开柜门' : '关闭柜门'}`)
  }
}

const handleInspectPack = ({ node, clusterIdx = 1, packIdx = 1 }) => {
  if (!node) return
  setNodeSelection([node.id])
  packSelector.clusterIdx = Math.max(1, Number(clusterIdx) || 1)
  packSelector.packIdx = Math.max(1, Number(packIdx) || 1)
  selectedCellIdx.value = 1
  selectedPackState.value = { nodeId: node.id }
  packDrawerVisible.value = true
}

const inspectedNodeObj = computed(() => {
  if (!selectedPackState.value?.nodeId) return null
  return nodes.value.find((n) => n.id === selectedPackState.value.nodeId) || null
})

const activePackKey = computed(() => {
  if (!packDrawerVisible.value || !inspectedNodeObj.value) return null
  return `${inspectedNodeObj.value.id}:${packSelector.clusterIdx}:${packSelector.packIdx}`
})

const maxClustersForInspected = computed(() => {
  const n = inspectedNodeObj.value
  if (!n) return 1
  if (n.type === 'liquid_bess_container') return 6
  if (n.type === 'ac_bess_container') return 4
  if (n.type === 'bess_rack_container') return Math.max(4, Math.min(8, Number(n.props?.clusters || 6)))
  return 1
})

const maxPacksForInspected = computed(() => {
  const n = inspectedNodeObj.value
  if (!n) return 8
  if (n.type === 'ci_ess_cabinet') return Math.max(4, Math.min(6, Number(n.props?.modules || 5)))
  return Math.max(4, Math.min(10, Number(n.props?.modules || 8)))
})

const inspectedPackTelemetry = computed(() => {
  if (!inspectedNodeObj.value) return null
  return buildPackTelemetry(inspectedNodeObj.value, packSelector.clusterIdx, packSelector.packIdx)
})

const activeCellDetail = computed(() => {
  const list = inspectedPackTelemetry.value?.cells || []
  return list.find((c) => c.idx === selectedCellIdx.value) || list[0] || null
})

const togglePackAlarmSim = () => {
  const n = inspectedNodeObj.value
  if (!n) return
  if (!n.props) n.props = {}
  n.props.status = n.props.status === 'ALARM' ? 'RUNNING' : 'ALARM'
  if (n.props.status === 'ALARM') {
    packSelector.clusterIdx = 1
    packSelector.packIdx = 2
    selectedCellIdx.value = 6
  }
  recordHistory()
}

const CANVAS_BG_PRESETS = [
  { id: 'solid_white', label: '纯白工程', theme: 'light', bgColor: '#ffffff', preview: '#ffffff' },
  { id: 'soft_slate', label: '浅灰图纸', theme: 'light', bgColor: '#f8fafc', preview: '#f8fafc' },
  { id: 'ice_blueprint', label: '清透蓝图', theme: 'light', bgColor: '#f0f9ff', preview: 'linear-gradient(135deg, #f8fcff 0%, #dbeafe 100%)' },
  { id: 'mint_green', label: '绿能清新', theme: 'light', bgColor: '#f0fdf4', preview: 'linear-gradient(135deg, #f7fee7 0%, #dcfce7 100%)' },
  { id: 'warm_paper', label: '暖调图纸', theme: 'light', bgColor: '#fffbeb', preview: 'linear-gradient(135deg, #fffdf5 0%, #fef3c7 100%)' },
  { id: 'dark_radial', label: '深空大屏', theme: 'dark', bgColor: '#0b1220', preview: 'radial-gradient(circle, #0f2547 0%, #040914 100%)' },
  { id: 'dark_blueprint', label: '工业深蓝', theme: 'dark', bgColor: '#071526', preview: 'linear-gradient(135deg, #0c2647 0%, #05101f 100%)' },
  { id: 'dark_carbon', label: '碳黑矩阵', theme: 'dark', bgColor: '#090d16', preview: 'linear-gradient(135deg, #1e293b 0%, #030712 100%)' }
]

const canvasBaseFill = computed(() => {
  const preset = canvasConfig.bgPreset
  if (preset === 'custom_color' || preset === 'solid' || preset === 'solid_white' || preset === 'soft_slate') {
    return canvasConfig.bgColor || (canvasConfig.theme === 'dark' ? '#0b1220' : '#ffffff')
  }
  if (preset === 'ice_blueprint') return 'url(#scada-bg-ice-blueprint)'
  if (preset === 'mint_green') return 'url(#scada-bg-mint-green)'
  if (preset === 'warm_paper') return 'url(#scada-bg-warm-paper)'
  if (preset === 'dark_radial') return 'url(#scada-bg-radial)'
  if (preset === 'dark_blueprint') return 'url(#scada-bg-dark-blueprint)'
  if (preset === 'dark_carbon') return 'url(#scada-bg-dark-carbon)'
  return canvasConfig.theme === 'dark' ? 'url(#scada-bg-radial)' : (canvasConfig.bgColor || '#ffffff')
})

const bgImagePreserveAspectRatio = computed(() => {
  if (canvasConfig.bgImageFit === 'contain') return 'xMidYMid meet'
  if (canvasConfig.bgImageFit === 'cover') return 'xMidYMid slice'
  return 'none'
})

const selectBgPreset = (preset) => {
  if (!preset) return
  canvasConfig.bgPreset = preset.id
  canvasConfig.bgColor = preset.bgColor
  canvasConfig.theme = preset.theme
  isDarkTheme.value = preset.theme === 'dark'
  recordHistory()
}

const onCustomBgColorChange = (color) => {
  if (!color) return
  canvasConfig.bgPreset = 'custom_color'
  canvasConfig.bgColor = color
  recordHistory()
}

const handleThemeToggle = (dark) => {
  canvasConfig.theme = dark ? 'dark' : 'light'
  canvasConfig.bgColor = dark ? '#0b1220' : '#ffffff'
  canvasConfig.bgPreset = dark ? 'dark_radial' : 'solid_white'
  recordHistory()
}

// ==================== 背景底图上传与交互式裁剪 ====================
const bgImageFileInputRef = ref(null)
const bgCropDialogVisible = ref(false)
const CROP_STAGE_W = 740
const CROP_STAGE_H = 360
const CROP_STAGE_PAD = 16
const CROP_HANDLE_DIRS = ['nw', 'n', 'ne', 'e', 'se', 's', 'sw', 'w']

const bgCropState = reactive({
  rawSourceUrl: '',
  workingDataUrl: '',
  naturalWidth: 0,
  naturalHeight: 0,
  aspectMode: 'free',
  box: { x: 0.04, y: 0.04, w: 0.92, h: 0.92 },
  dragging: false,
  dragMode: 'move',
  startClientX: 0,
  startClientY: 0,
  origBox: { x: 0.04, y: 0.04, w: 0.92, h: 0.92 }
})

const cropDisplayMetrics = computed(() => {
  const nw = Math.max(1, Number(bgCropState.naturalWidth) || 800)
  const nh = Math.max(1, Number(bgCropState.naturalHeight) || 500)
  const availW = CROP_STAGE_W - CROP_STAGE_PAD * 2
  const availH = CROP_STAGE_H - CROP_STAGE_PAD * 2
  const scale = Math.min(availW / nw, availH / nh)
  const dispW = Math.max(40, Math.round(nw * scale))
  const dispH = Math.max(40, Math.round(nh * scale))
  const left = Math.round((CROP_STAGE_W - dispW) / 2)
  const top = Math.round((CROP_STAGE_H - dispH) / 2)
  return { dispW, dispH, left, top, scale }
})

const cropImgWrapStyle = computed(() => {
  const { dispW, dispH, left, top } = cropDisplayMetrics.value
  return {
    left: `${left}px`,
    top: `${top}px`,
    width: `${dispW}px`,
    height: `${dispH}px`
  }
})

const cropBoxStyle = computed(() => ({
  left: `${(bgCropState.box.x * 100).toFixed(2)}%`,
  top: `${(bgCropState.box.y * 100).toFixed(2)}%`,
  width: `${(bgCropState.box.w * 100).toFixed(2)}%`,
  height: `${(bgCropState.box.h * 100).toFixed(2)}%`
}))

const croppedPixelSizeText = computed(() => {
  if (!bgCropState.naturalWidth || !bgCropState.naturalHeight) return ''
  const pw = Math.max(1, Math.round(bgCropState.box.w * bgCropState.naturalWidth))
  const ph = Math.max(1, Math.round(bgCropState.box.h * bgCropState.naturalHeight))
  return `${pw} × ${ph} px`
})

const getTargetPixelAspect = (modeStr = bgCropState.aspectMode) => {
  if (modeStr === 'canvas') {
    return (Number(canvasConfig.width) || 1440) / (Number(canvasConfig.height) || 860)
  }
  if (modeStr === '16:9') return 16 / 9
  if (modeStr === '4:3') return 4 / 3
  if (modeStr === '1:1') return 1
  return null
}

const resetCropBoxToFull = () => {
  bgCropState.aspectMode = 'free'
  bgCropState.box = { x: 0, y: 0, w: 1, h: 1 }
}

const fitCropBoxToAspect = (modeStr = bgCropState.aspectMode, fullInit = false) => {
  const nw = Math.max(1, Number(bgCropState.naturalWidth) || 800)
  const nh = Math.max(1, Number(bgCropState.naturalHeight) || 500)
  const targetPixelAspect = getTargetPixelAspect(modeStr)
  if (!targetPixelAspect) {
    if (fullInit) {
      bgCropState.box = { x: 0.04, y: 0.04, w: 0.92, h: 0.92 }
    }
    return
  }
  const normAspect = targetPixelAspect * (nh / nw)
  let w = 0.92
  let h = w / normAspect
  if (h > 0.92) {
    h = 0.92
    w = h * normAspect
  }
  w = Math.min(1, Math.max(0.08, w))
  h = Math.min(1, Math.max(0.08, h))
  bgCropState.box = {
    x: Number(((1 - w) / 2).toFixed(4)),
    y: Number(((1 - h) / 2).toFixed(4)),
    w: Number(w.toFixed(4)),
    h: Number(h.toFixed(4))
  }
}

const loadImageIntoCropper = (dataUrl, keepRawSource = false) => {
  if (!dataUrl) return
  const img = new Image()
  img.onload = () => {
    if (!keepRawSource) {
      bgCropState.rawSourceUrl = dataUrl
    }
    bgCropState.workingDataUrl = dataUrl
    bgCropState.naturalWidth = img.naturalWidth || img.width || 1200
    bgCropState.naturalHeight = img.naturalHeight || img.height || 800
    fitCropBoxToAspect(bgCropState.aspectMode, true)
  }
  img.onerror = () => {
    ElMessage.error('背景图片读取失败，请上传有效的图片文件')
  }
  img.src = dataUrl
}

const openBgCropDialog = () => {
  if (!bgCropState.workingDataUrl && canvasConfig.bgImage) {
    loadImageIntoCropper(canvasConfig.bgImage, false)
  }
  bgCropDialogVisible.value = true
}

const triggerBgImageUpload = () => {
  if (bgImageFileInputRef.value) {
    bgImageFileInputRef.value.value = ''
    bgImageFileInputRef.value.click()
  }
}

const readBgImageFile = (file) => {
  if (!file) return
  if (!file.type.startsWith('image/')) {
    ElMessage.warning('请选择图片格式文件（PNG / JPG / WEBP / SVG 等）')
    return
  }
  const reader = new FileReader()
  reader.onload = (ev) => {
    const dataUrl = String(ev.target?.result || '')
    if (dataUrl) {
      loadImageIntoCropper(dataUrl, false)
      bgCropDialogVisible.value = true
    }
  }
  reader.readAsDataURL(file)
}

const handleBgImageFileSelect = (e) => {
  const file = e.target?.files?.[0]
  readBgImageFile(file)
}

const handleBgCropDrop = (e) => {
  const file = e.dataTransfer?.files?.[0]
  readBgImageFile(file)
}

const transformCropSourceImage = (rotateDeg = 0, flipX = false, flipY = false) => {
  if (!bgCropState.workingDataUrl) return
  const img = new Image()
  img.onload = () => {
    const sw = img.naturalWidth || img.width || 800
    const sh = img.naturalHeight || img.height || 600
    const swapDims = Math.abs(rotateDeg) === 90
    const canvas = document.createElement('canvas')
    canvas.width = swapDims ? sh : sw
    canvas.height = swapDims ? sw : sh
    const ctx = canvas.getContext('2d')
    ctx.translate(canvas.width / 2, canvas.height / 2)
    if (rotateDeg) {
      ctx.rotate((rotateDeg * Math.PI) / 180)
    }
    ctx.scale(flipX ? -1 : 1, flipY ? -1 : 1)
    ctx.drawImage(img, -sw / 2, -sh / 2, sw, sh)
    const nextUrl = canvas.toDataURL('image/png')
    loadImageIntoCropper(nextUrl, true)
  }
  img.src = bgCropState.workingDataUrl
}

const onBgCropMouseMove = (e) => {
  if (!bgCropState.dragging) return
  const { dispW, dispH } = cropDisplayMetrics.value
  const dx = (e.clientX - bgCropState.startClientX) / Math.max(1, dispW)
  const dy = (e.clientY - bgCropState.startClientY) / Math.max(1, dispH)
  const orig = bgCropState.origBox
  const minSize = 0.06

  if (bgCropState.dragMode === 'move') {
    const nx = Math.max(0, Math.min(1 - orig.w, orig.x + dx))
    const ny = Math.max(0, Math.min(1 - orig.h, orig.y + dy))
    bgCropState.box.x = Number(nx.toFixed(4))
    bgCropState.box.y = Number(ny.toFixed(4))
    return
  }

  let left = orig.x
  let top = orig.y
  let right = orig.x + orig.w
  let bottom = orig.y + orig.h
  const dir = bgCropState.dragMode

  if (dir.includes('w')) left = Math.max(0, Math.min(right - minSize, orig.x + dx))
  if (dir.includes('e')) right = Math.min(1, Math.max(left + minSize, orig.x + orig.w + dx))
  if (dir.includes('n')) top = Math.max(0, Math.min(bottom - minSize, orig.y + dy))
  if (dir.includes('s')) bottom = Math.min(1, Math.max(top + minSize, orig.y + orig.h + dy))

  let w = right - left
  let h = bottom - top

  const targetPixelAspect = getTargetPixelAspect(bgCropState.aspectMode)
  if (targetPixelAspect && bgCropState.naturalWidth > 0 && bgCropState.naturalHeight > 0) {
    const normAspect = targetPixelAspect * (bgCropState.naturalHeight / bgCropState.naturalWidth)
    if (dir === 'n' || dir === 's') {
      w = Math.min(1, h * normAspect)
      const cx = orig.x + orig.w / 2
      left = Math.max(0, Math.min(1 - w, cx - w / 2))
      right = left + w
      h = w / normAspect
      if (dir === 'n') top = bottom - h
      else bottom = top + h
    } else {
      h = Math.min(1, w / normAspect)
      if (dir === 'w' || dir === 'e') {
        const cy = orig.y + orig.h / 2
        top = Math.max(0, Math.min(1 - h, cy - h / 2))
        bottom = top + h
      } else if (dir.includes('n')) {
        top = Math.max(0, bottom - h)
        h = bottom - top
        w = h * normAspect
        if (dir.includes('w')) left = right - w
        else right = left + w
      } else {
        bottom = Math.min(1, top + h)
        h = bottom - top
        w = h * normAspect
        if (dir.includes('w')) left = right - w
        else right = left + w
      }
    }
  }

  bgCropState.box = {
    x: Number(Math.max(0, left).toFixed(4)),
    y: Number(Math.max(0, top).toFixed(4)),
    w: Number(Math.max(minSize, Math.min(1 - left, w)).toFixed(4)),
    h: Number(Math.max(minSize, Math.min(1 - top, h)).toFixed(4))
  }
}

const onBgCropMouseUp = () => {
  bgCropState.dragging = false
  window.removeEventListener('mousemove', onBgCropMouseMove)
  window.removeEventListener('mouseup', onBgCropMouseUp)
}

const startBgCropDrag = (e, dir = 'move') => {
  if (!bgCropState.workingDataUrl) return
  e.preventDefault()
  bgCropState.dragging = true
  bgCropState.dragMode = dir
  bgCropState.startClientX = e.clientX
  bgCropState.startClientY = e.clientY
  bgCropState.origBox = { ...bgCropState.box }
  window.addEventListener('mousemove', onBgCropMouseMove)
  window.addEventListener('mouseup', onBgCropMouseUp)
}

const applyFullWorkingBgImage = () => {
  if (!bgCropState.workingDataUrl) return
  bgCropState.box = { x: 0, y: 0, w: 1, h: 1 }
  confirmApplyCroppedBgImage()
}

const confirmApplyCroppedBgImage = () => {
  if (!bgCropState.workingDataUrl) {
    bgCropDialogVisible.value = false
    return
  }
  const img = new Image()
  img.onload = () => {
    const nw = img.naturalWidth || img.width || 1200
    const nh = img.naturalHeight || img.height || 800
    const sx = Math.max(0, Math.round(bgCropState.box.x * nw))
    const sy = Math.max(0, Math.round(bgCropState.box.y * nh))
    const sw = Math.max(1, Math.min(nw - sx, Math.round(bgCropState.box.w * nw)))
    const sh = Math.max(1, Math.min(nh - sy, Math.round(bgCropState.box.h * nh)))

    const maxSide = 1920
    const outScale = Math.min(1, maxSide / Math.max(sw, sh))
    const outW = Math.max(1, Math.round(sw * outScale))
    const outH = Math.max(1, Math.round(sh * outScale))

    const canvas = document.createElement('canvas')
    canvas.width = outW
    canvas.height = outH
    const ctx = canvas.getContext('2d')
    ctx.drawImage(img, sx, sy, sw, sh, 0, 0, outW, outH)

    const isPngLike =
      bgCropState.workingDataUrl.startsWith('data:image/png') ||
      bgCropState.workingDataUrl.startsWith('data:image/svg')
    const outDataUrl =
      isPngLike && outW * outH <= 1440 * 960
        ? canvas.toDataURL('image/png')
        : canvas.toDataURL('image/jpeg', 0.9)

    canvasConfig.bgImage = outDataUrl
    if (canvasConfig.bgImageOpacity == null) canvasConfig.bgImageOpacity = 0.92
    if (!canvasConfig.bgImageFit) canvasConfig.bgImageFit = 'fill'
    recordHistory()
    bgCropDialogVisible.value = false
    ElMessage.success(`已裁剪并设置画布背景图（${outW} × ${outH} px）`)
  }
  img.src = bgCropState.workingDataUrl
}

const clearCanvasBgImage = () => {
  canvasConfig.bgImage = ''
  recordHistory()
  ElMessage.info('已清除画布背景底图')
}

// ==================== 缩放与视口平移 ====================
const syncViewportSize = () => {
  if (!viewportRef.value) return
  viewportSize.width = viewportRef.value.clientWidth || 1120
  viewportSize.height = viewportRef.value.clientHeight || 680
}

const handleMinimapPan = ({ panX, panY }) => {
  pan.x = Math.round(panX)
  pan.y = Math.round(panY)
}

const adjustZoom = (delta) => {
  const minZoom = isMobile.value ? 0.2 : 0.35
  const next = Math.min(2.2, Math.max(minZoom, Number((zoom.value + delta).toFixed(2))))
  zoom.value = next
}

const resetView = () => {
  if (!viewportRef.value) {
    zoom.value = 0.85
    pan.x = 16
    pan.y = 12
    return
  }
  syncViewportSize()
  const padding = isMobile.value ? 12 : 24
  const vw = Math.max(120, viewportRef.value.clientWidth - padding)
  const vh = Math.max(120, viewportRef.value.clientHeight - padding)
  const scale = Math.min(vw / canvasConfig.width, vh / canvasConfig.height, 1)
  const minZoom = isMobile.value ? 0.2 : 0.45
  zoom.value = Math.max(minZoom, Number(scale.toFixed(2)))
  pan.x = Math.max(6, Math.round((viewportRef.value.clientWidth - canvasConfig.width * zoom.value) / 2))
  pan.y = Math.max(6, Math.round((viewportRef.value.clientHeight - canvasConfig.height * zoom.value) / 2))
}

const onCanvasWheel = (e) => {
  const delta = e.deltaY < 0 ? 0.08 : -0.08
  adjustZoom(delta)
}

const screenToCanvas = (clientX, clientY) => {
  const rect = svgRootRef.value.getBoundingClientRect()
  return {
    x: Math.round((clientX - rect.left) / zoom.value),
    y: Math.round((clientY - rect.top) / zoom.value)
  }
}

// ==================== 添加、拖拽、缩放图元 ====================
const createNodeFromSymbol = (item, x, y) => {
  const id = `node_${Date.now()}_${Math.floor(Math.random() * 1000)}`
  return {
    id,
    type: item.type,
    name: item.name,
    x: Math.max(10, Math.round(x)),
    y: Math.max(10, Math.round(y)),
    width: item.defaultWidth || 130,
    height: item.defaultHeight || 100,
    rotation: 0,
    color: item.color || '#3b82f6',
    props: JSON.parse(JSON.stringify(item.defaultProps || { status: 'RUNNING' }))
  }
}

const onStencilDragStart = (e, item) => {
  e.dataTransfer.setData('application/scada-symbol', JSON.stringify(item))
}

const onCanvasDrop = (e) => {
  if (mode.value !== 'edit') return
  const raw = e.dataTransfer.getData('application/scada-symbol')
  if (!raw) return
  const item = JSON.parse(raw)
  const pt = screenToCanvas(e.clientX, e.clientY)
  const newNode = createNodeFromSymbol(
    item,
    pt.x - (item.defaultWidth || 130) / 2,
    pt.y - (item.defaultHeight || 100) / 2
  )
  nodes.value.push(newNode)
  setNodeSelection([newNode.id])
  recordHistory()
}

const addNodeToCenter = (item) => {
  if (mode.value !== 'edit') {
    mode.value = 'edit'
  }
  const offset = (nodes.value.length % 6) * 24
  const newNode = createNodeFromSymbol(
    item,
    canvasConfig.width / 2 - (item.defaultWidth || 130) / 2 + offset,
    canvasConfig.height / 2 - (item.defaultHeight || 100) / 2 + offset
  )
  nodes.value.push(newNode)
  setNodeSelection([newNode.id])
  recordHistory()
  if (isMobile.value) {
    mobileStencilOpen.value = false
  }
  ElMessage.success(`已添加【${item.name}】到画布`)
}

const getResizeHandles = (node) => [
  { dir: 'nw', x: 0, y: 0, cursor: 'nwse-resize' },
  { dir: 'ne', x: node.width, y: 0, cursor: 'nesw-resize' },
  { dir: 'se', x: node.width, y: node.height, cursor: 'nwse-resize' },
  { dir: 'sw', x: 0, y: node.height, cursor: 'nesw-resize' }
]

const onNodeMouseDown = (e, node) => {
  if (connectingState.active && node.type === 'sym_line' && connectingState.sourceNode?.id !== node.id && svgRootRef.value) {
    const pt = screenToCanvas(e.clientX, e.clientY)
    const snap = computeSymLineSnap(node, pt) || connectingState.snapLine
    if (snap) {
      onPortMouseUp(e, node, { id: snap.portId })
      return
    }
  }

  if (e.shiftKey) {
    if (selectedType.value !== 'node') {
      setNodeSelection([node.id])
    } else if (selectedIds.value.includes(node.id)) {
      setNodeSelection(selectedIds.value.filter((id) => id !== node.id))
    } else {
      setNodeSelection([...selectedIds.value, node.id])
    }
    return
  }

  if (selectedType.value !== 'node' || !selectedIds.value.includes(node.id)) {
    setNodeSelection([node.id])
  } else {
    selectedId.value = node.id
  }

  if (mode.value !== 'edit') return
  if (node.locked) {
    ElMessage.warning(`「${node.name}」已锁定，请在图层管理或属性面板解锁后再移动`)
    return
  }

  const pt = screenToCanvas(e.clientX, e.clientY)
  const movable = nodes.value.filter((n) => isNodeSelected(n.id) && !n.locked)
  dragState.mode = 'move'
  dragState.node = node
  dragState.startX = pt.x
  dragState.startY = pt.y
  dragState.origX = node.x
  dragState.origY = node.y
  dragState.origPositions = movable.map((n) => ({ node: n, origX: n.x, origY: n.y }))
}

const onResizeHandleMouseDown = (e, node, dir) => {
  if (mode.value !== 'edit' || node.locked) return
  const pt = screenToCanvas(e.clientX, e.clientY)
  dragState.mode = 'resize'
  dragState.node = node
  dragState.resizeDir = dir
  dragState.startX = pt.x
  dragState.startY = pt.y
  dragState.origX = node.x
  dragState.origY = node.y
  dragState.origW = node.width
  dragState.origH = node.height
}

const handleStartLabelDrag = ({ event, node, labelKind }) => {
  if (!event || !node || connectingState.active || mode.value !== 'edit' || node.locked) return
  setNodeSelection([node.id])
  ensureBusbarEditableProps(node)
  const pt = screenToCanvas(event.clientX, event.clientY)
  dragState.mode = 'label'
  dragState.node = node
  dragState.labelKind = labelKind === 'name' ? 'name' : 'value'
  dragState.startX = pt.x
  dragState.startY = pt.y
  dragState.origOffsetX = Number(dragState.labelKind === 'name' ? node.props.nameOffsetX : node.props.valueOffsetX) || 0
  dragState.origOffsetY = Number(dragState.labelKind === 'name' ? node.props.nameOffsetY : node.props.valueOffsetY) || 0
  dragState.labelMoved = false
}

const getNodeQuickSummary = (node) => {
  const m = getNodeMonitoredMetric(node)
  if (!m) return node.props?.status || 'RUNNING'
  return `${m.label}: ${m.val} ${m.unit}`.trim()
}

const onNodeDblClick = (node) => {
  if (['zone_platform', 'header_banner', 'text_label'].includes(node.type)) return
  if (mode.value === 'preview') {
    showcaseNode.value = node
    showcaseControlVisible.value = true
  }
}

const handleShowcaseStatusChange = () => {
  if (showcaseNode.value) {
    syncSwitchEdges(showcaseNode.value)
  }
}

const onNodeClick = (node) => {
  // 运行展示模式下：点击断路器或热泵开关阀可直接一键切换通断并联动管线水流/电流动画
  if (mode.value === 'preview' && (isBreakerType(node.type) || node.type === 'onoff_valve')) {
    toggleSwitchNode(node)
  }
}

const handleNodeStatusChange = () => {
  if (selectedNode.value) {
    syncSwitchEdges(selectedNode.value)
    recordHistory()
  }
}

const handleValveOpeningChange = () => {
  if (!selectedNode.value) return
  const opening = Number(selectedNode.value.props?.opening ?? 0)
  selectedNode.value.props.status = opening > 0 ? 'RUNNING' : 'STOPPED'
  syncSwitchEdges(selectedNode.value)
  recordHistory()
}

const syncSwitchEdges = (node) => {
  const active = node.props?.status === 'RUNNING'
  edges.value.forEach((edge) => {
    if (edge.source === node.id || edge.target === node.id) {
      edge.animated = active
    }
  })
}

const selectEdge = (edge) => {
  if (!edge.medium) {
    edge.medium = resolveEdgeMedium(edge)
  }
  if (!edge.lineType) {
    edge.lineType = 'ortho'
  }
  if (!edge.orthoDir) {
    edge.orthoDir = resolveEdgeOrthoDir(edge)
  }
  if (edge.bendOffset == null) {
    edge.bendOffset = 0.5
  }
  if (edge.curveTension == null) {
    edge.curveTension = 0.5
  }
  if (!edge.dashStyle) {
    edge.dashStyle = resolveEdgeDashStyle(edge)
  }
  if (!edge.flowSymbol) {
    edge.flowSymbol = resolveEdgeFlowSymbol(edge)
  }
  if (edge.showSheath === undefined) {
    edge.showSheath = true
  }
  selectedIds.value = []
  selectedId.value = edge.id
  selectedType.value = 'edge'
}

const onEdgeMediumChange = (edge) => {
  if (!edge) return
  const meta = getEdgeMediumMeta(edge.medium)
  if (edge.medium === 'ac' || edge.medium === 'dc') {
    edge.showMediumBadge = true
  }
  edge.color = meta.defaultColor
  recordHistory()
}

const onEdgeLineTypeChange = (edge) => {
  if (!edge) return
  if (!edge.orthoDir) {
    edge.orthoDir = resolveEdgeOrthoDir(edge)
  }
  if (edge.bendOffset == null) {
    edge.bendOffset = 0.5
  }
  if (edge.curveTension == null) {
    edge.curveTension = 0.5
  }
  recordHistory()
}

const onPrimary2DOrientationChange = (node) => {
  if (!node) return
  if (node.type === 'sym_line') {
    const prevW = Number(node.width) || 140
    const prevH = Number(node.height) || 40
    const cx = node.x + prevW / 2
    const cy = node.y + prevH / 2
    node.width = Math.max(40, prevH)
    node.height = Math.max(26, prevW)
    node.x = Math.max(0, Math.round(cx - node.width / 2))
    node.y = Math.max(0, Math.round(cy - node.height / 2))
    const isVert = node.props?.orientation === 'vertical'
    const remap = isVert ? { left: 'top', right: 'bottom' } : { top: 'left', bottom: 'right' }
    for (const edge of edges.value) {
      if (edge.source === node.id && remap[edge.sourcePort]) {
        edge.sourcePort = remap[edge.sourcePort]
      }
      if (edge.target === node.id && remap[edge.targetPort]) {
        edge.targetPort = remap[edge.targetPort]
      }
    }
  }
  recordHistory()
}

const onViewportMouseDown = (e) => {
  if (connectingState.active) {
    cancelConnecting()
    return
  }
  const isBg = e.target === viewportRef.value || e.target === svgRootRef.value || e.target.tagName === 'rect'
  if (!isBg) return

  if (mode.value === 'edit' && (pointerMode.value === 'marquee' || e.shiftKey)) {
    const pt = screenToCanvas(e.clientX, e.clientY)
    marqueeState.active = true
    marqueeState.startX = pt.x
    marqueeState.startY = pt.y
    marqueeState.currX = pt.x
    marqueeState.currY = pt.y
    marqueeState.additive = Boolean(e.shiftKey)
    if (!e.shiftKey) clearSelection()
    return
  }

  clearSelection()
  isPanning.value = true
  panStart.x = e.clientX
  panStart.y = e.clientY
  panStart.originX = pan.x
  panStart.originY = pan.y
}

const onViewportMouseMove = (e) => {
  if (connectingState.active && svgRootRef.value) {
    const pt = screenToCanvas(e.clientX, e.clientY)
    const snap = findNearestSymLineSnap(pt)
    connectingState.snapLine = snap
    connectingState.currX = snap ? snap.x : pt.x
    connectingState.currY = snap ? snap.y : pt.y
    return
  }

  if (marqueeState.active && svgRootRef.value) {
    const pt = screenToCanvas(e.clientX, e.clientY)
    marqueeState.currX = pt.x
    marqueeState.currY = pt.y
    return
  }

  if (dragState.mode === 'move' && dragState.node) {
    const pt = screenToCanvas(e.clientX, e.clientY)
    const step = canvasConfig.showGrid ? 5 : 1
    let nx = Math.round((dragState.origX + (pt.x - dragState.startX)) / step) * step
    let ny = Math.round((dragState.origY + (pt.y - dragState.startY)) / step) * step

    // 智能对齐辅助线检测（仅对非多选成员进行吸附）
    alignGuides.x = null
    alignGuides.y = null
    const cx = nx + dragState.node.width / 2
    const cy = ny + dragState.node.height / 2
    for (const other of visibleNodes.value) {
      if (isNodeSelected(other.id)) continue
      const ocx = other.x + other.width / 2
      const ocy = other.y + other.height / 2
      if (Math.abs(cx - ocx) < 6) {
        nx = Math.round(ocx - dragState.node.width / 2)
        alignGuides.x = ocx
      }
      if (Math.abs(cy - ocy) < 6) {
        ny = Math.round(ocy - dragState.node.height / 2)
        alignGuides.y = ocy
      }
    }

    const dx = Math.max(-dragState.origX, Math.min(canvasConfig.width - 30 - dragState.origX, nx - dragState.origX))
    const dy = Math.max(-dragState.origY, Math.min(canvasConfig.height - 30 - dragState.origY, ny - dragState.origY))
    dragState.origPositions.forEach((item) => {
      item.node.x = Math.max(0, Math.min(canvasConfig.width - 30, item.origX + dx))
      item.node.y = Math.max(0, Math.min(canvasConfig.height - 30, item.origY + dy))
    })
    return
  }

  if (dragState.mode === 'resize' && dragState.node) {
    const pt = screenToCanvas(e.clientX, e.clientY)
    const dx = pt.x - dragState.startX
    const dy = pt.y - dragState.startY
    const dir = dragState.resizeDir
    if (dir.includes('e')) {
      dragState.node.width = Math.max(40, dragState.origW + dx)
    }
    if (dir.includes('s')) {
      dragState.node.height = Math.max(26, dragState.origH + dy)
    }
    if (dir.includes('w')) {
      const nw = Math.max(40, dragState.origW - dx)
      dragState.node.x = dragState.origX + (dragState.origW - nw)
      dragState.node.width = nw
    }
    if (dir.includes('n')) {
      const nh = Math.max(26, dragState.origH - dy)
      dragState.node.y = dragState.origY + (dragState.origH - nh)
      dragState.node.height = nh
    }
    if (dragState.node.type === 'sym_line') {
      const isVert = dragState.node.props?.orientation === 'vertical'
      const spanPx = isVert ? dragState.node.height : dragState.node.width
      dragState.node.props.length3d = Math.max(0.2, Number((spanPx * 0.042).toFixed(2)))
    }
    return
  }

  if (dragState.mode === 'label' && dragState.node) {
    const pt = screenToCanvas(e.clientX, e.clientY)
    const dxCanvas = pt.x - dragState.startX
    const dyCanvas = pt.y - dragState.startY
    const rad = (-(Number(dragState.node.rotation) || 0) * Math.PI) / 180
    const cos = Math.cos(rad)
    const sin = Math.sin(rad)
    const nextX = Math.round(dragState.origOffsetX + (dxCanvas * cos - dyCanvas * sin))
    const nextY = Math.round(dragState.origOffsetY + (dxCanvas * sin + dyCanvas * cos))
    if (!dragState.node.props) dragState.node.props = {}
    if (dragState.labelKind === 'name') {
      dragState.node.props.nameOffsetX = nextX
      dragState.node.props.nameOffsetY = nextY
    } else {
      dragState.node.props.valueOffsetX = nextX
      dragState.node.props.valueOffsetY = nextY
    }
    if (Math.abs(dxCanvas) > 1 || Math.abs(dyCanvas) > 1) {
      dragState.labelMoved = true
    }
    return
  }

  if (isPanning.value) {
    pan.x = panStart.originX + (e.clientX - panStart.x)
    pan.y = panStart.originY + (e.clientY - panStart.y)
  }
}

const onViewportMouseUp = () => {
  if (connectingState.active && connectingState.snapLine) {
    const snap = connectingState.snapLine
    onPortMouseUp(null, snap.node, { id: snap.portId })
    return
  }
  if (marqueeState.active) {
    const { x, y, w, h } = marqueeRect.value
    if (w > 6 && h > 6) {
      const hits = visibleNodes.value.filter(
        (n) =>
          n.type !== 'zone_platform' &&
          n.x < x + w &&
          n.x + (n.width || 0) > x &&
          n.y < y + h &&
          n.y + (n.height || 0) > y
      )
      const hitIds = hits.map((n) => n.id)
      if (marqueeState.additive) {
        setNodeSelection([...selectedIds.value, ...hitIds])
      } else {
        setNodeSelection(hitIds)
      }
    }
    marqueeState.active = false
  }
  if (dragState.mode) {
    const shouldRecord = dragState.mode !== 'label' || dragState.labelMoved
    dragState.mode = null
    dragState.node = null
    dragState.labelKind = null
    dragState.labelMoved = false
    dragState.origPositions = []
    alignGuides.x = null
    alignGuides.y = null
    if (shouldRecord) recordHistory()
  }
  isPanning.value = false
}

// 移动端单指拖动平移与双指捏合缩放
const touchGesture = reactive({
  mode: null, // 'pan' | 'pinch'
  startX: 0,
  startY: 0,
  originX: 0,
  originY: 0,
  moved: false,
  startDist: 0,
  startZoom: 1,
  anchorCanvasX: 0,
  anchorCanvasY: 0
})

const getTouchDistance = (t1, t2) => {
  const dx = t1.clientX - t2.clientX
  const dy = t1.clientY - t2.clientY
  return Math.hypot(dx, dy)
}

const onViewportTouchStart = (e) => {
  if (!viewportRef.value) return
  if (e.touches.length >= 2) {
    const t1 = e.touches[0]
    const t2 = e.touches[1]
    const dist = getTouchDistance(t1, t2)
    if (dist < 10) return
    const rect = viewportRef.value.getBoundingClientRect()
    const midX = (t1.clientX + t2.clientX) / 2 - rect.left
    const midY = (t1.clientY + t2.clientY) / 2 - rect.top
    touchGesture.mode = 'pinch'
    touchGesture.startDist = dist
    touchGesture.startZoom = zoom.value
    touchGesture.anchorCanvasX = (midX - pan.x) / zoom.value
    touchGesture.anchorCanvasY = (midY - pan.y) / zoom.value
    isPanning.value = false
    return
  }
  if (e.touches.length === 1) {
    const t = e.touches[0]
    touchGesture.mode = 'pan'
    touchGesture.startX = t.clientX
    touchGesture.startY = t.clientY
    touchGesture.originX = pan.x
    touchGesture.originY = pan.y
    touchGesture.moved = false
  }
}

const onViewportTouchMove = (e) => {
  if (!viewportRef.value) return
  if (touchGesture.mode === 'pinch' && e.touches.length >= 2) {
    e.preventDefault()
    const t1 = e.touches[0]
    const t2 = e.touches[1]
    const dist = getTouchDistance(t1, t2)
    if (touchGesture.startDist <= 0) return
    const minZoom = isMobile.value ? 0.2 : 0.35
    const nextZoom = Math.min(2.2, Math.max(minZoom, Number((touchGesture.startZoom * (dist / touchGesture.startDist)).toFixed(3))))
    const rect = viewportRef.value.getBoundingClientRect()
    const midX = (t1.clientX + t2.clientX) / 2 - rect.left
    const midY = (t1.clientY + t2.clientY) / 2 - rect.top
    zoom.value = nextZoom
    pan.x = Math.round(midX - touchGesture.anchorCanvasX * nextZoom)
    pan.y = Math.round(midY - touchGesture.anchorCanvasY * nextZoom)
    return
  }
  if (touchGesture.mode === 'pan' && e.touches.length === 1) {
    const t = e.touches[0]
    const dx = t.clientX - touchGesture.startX
    const dy = t.clientY - touchGesture.startY
    if (!touchGesture.moved && Math.hypot(dx, dy) < 6) return
    touchGesture.moved = true
    isPanning.value = true
    e.preventDefault()
    pan.x = Math.round(touchGesture.originX + dx)
    pan.y = Math.round(touchGesture.originY + dy)
  }
}

const onViewportTouchEnd = (e) => {
  if (!e.touches || e.touches.length === 0) {
    touchGesture.mode = null
    touchGesture.moved = false
    isPanning.value = false
  } else if (e.touches.length === 1 && touchGesture.mode === 'pinch') {
    const t = e.touches[0]
    touchGesture.mode = 'pan'
    touchGesture.startX = t.clientX
    touchGesture.startY = t.clientY
    touchGesture.originX = pan.x
    touchGesture.originY = pan.y
    touchGesture.moved = false
  }
}

// ==================== 端口连线与正交路径算法 ====================
const getPortPosition = (node, portId) => {
  let found
  if (node.type === 'sym_line') {
    found = resolveSymLinePortRatio(node, portId)
  } else {
    const ports = getNodePorts(node)
    found = ports.find((p) => p.id === portId) || (node.type === 'busbar' ? resolveBusbarEdgePortRatio(portId) : null) || ports[0]
  }
  let px = node.x + found.rx * node.width
  let py = node.y + found.ry * node.height
  if (node.type === 'sym_line' && node.rotation) {
    const cx = node.x + node.width / 2
    const cy = node.y + node.height / 2
    const rad = (Number(node.rotation) * Math.PI) / 180
    const cos = Math.cos(rad)
    const sin = Math.sin(rad)
    const dx = px - cx
    const dy = py - cy
    px = cx + dx * cos - dy * sin
    py = cy + dx * sin + dy * cos
  }
  return {
    x: Math.round(px),
    y: Math.round(py)
  }
}

const computeSymLineSnap = (node, pt) => {
  const w = Number(node.width) || 140
  const h = Number(node.height) || 40
  const cx = node.x + w / 2
  const cy = node.y + h / 2
  const rad = -((Number(node.rotation) || 0) * Math.PI) / 180
  const cos = Math.cos(rad)
  const sin = Math.sin(rad)
  const dx = pt.x - cx
  const dy = pt.y - cy
  const lx = w / 2 + dx * cos - dy * sin
  const ly = h / 2 + dx * sin + dy * cos
  const isVert = node.props?.orientation === 'vertical'
  const span = isVert ? h : w
  const posAlong = isVert ? ly : lx
  const distPerp = Math.abs(isVert ? lx - w / 2 : ly - h / 2)
  if (posAlong < -12 || posAlong > span + 12 || distPerp > 24) {
    return null
  }
  let t = Math.max(0, Math.min(1, posAlong / Math.max(1, span)))
  if (t <= 0.025) t = 0
  else if (t >= 0.975) t = 1
  else if (Math.abs(t - 0.5) <= 0.02) t = 0.5
  const portId =
    t === 0
      ? isVert
        ? 'top'
        : 'left'
      : t === 1
        ? isVert
          ? 'bottom'
          : 'right'
        : t === 0.5
          ? 'center'
          : `at-${Math.round(t * 10000)}`
  const worldPt = getPortPosition(node, portId)
  return { node, portId, x: worldPt.x, y: worldPt.y, dist: distPerp }
}

const findNearestSymLineSnap = (pt) => {
  let best = null
  for (const n of visibleNodes.value) {
    if (n.type !== 'sym_line' || n.id === connectingState.sourceNode?.id) continue
    const hit = computeSymLineSnap(n, pt)
    if (hit && (!best || hit.dist < best.dist)) {
      best = hit
    }
  }
  return best
}

const onNodeMouseUp = (e, node) => {
  if (!connectingState.active || node.type !== 'sym_line' || connectingState.sourceNode?.id === node.id) {
    return
  }
  e.stopPropagation()
  const pt = svgRootRef.value ? screenToCanvas(e.clientX, e.clientY) : null
  const snap = (pt && computeSymLineSnap(node, pt)) || connectingState.snapLine
  const portId = snap?.portId || (node.props?.orientation === 'vertical' ? 'top' : 'center')
  onPortMouseUp(e, node, { id: portId })
}

const onPortMouseDown = (e, node, port) => {
  if (mode.value !== 'edit') return
  const pos = getPortPosition(node, port.id)
  connectingState.active = true
  connectingState.sourceNode = node
  connectingState.sourcePort = port.id
  connectingState.startX = pos.x
  connectingState.startY = pos.y
  connectingState.currX = pos.x
  connectingState.currY = pos.y
  connectingState.snapLine = null
}

const onPortMouseUp = (e, targetNode, targetPort) => {
  if (!connectingState.active || !connectingState.sourceNode) return
  if (connectingState.sourceNode.id === targetNode.id) {
    cancelConnecting()
    return
  }
  const medium = defaultEdgeMedium.value || 'ac'
  const medMeta = getEdgeMediumMeta(medium)
  const newEdge = {
    id: `edge_${Date.now()}`,
    source: connectingState.sourceNode.id,
    sourcePort: connectingState.sourcePort,
    target: targetNode.id,
    targetPort: targetPort.id,
    lineType: defaultEdgeLineType.value || 'ortho',
    orthoDir: defaultEdgeOrthoDir.value || 'v',
    bendOffset: 0.5,
    curveTension: 0.5,
    dashStyle: defaultEdgeDashStyle.value || 'dashed',
    flowSymbol: defaultEdgeFlowSymbol.value || 'orb',
    showSheath: true,
    medium,
    showMediumBadge: medium === 'ac' || medium === 'dc',
    color: medMeta.defaultColor || connectingState.sourceNode.color || '#0284c7',
    width: 3,
    animated: true,
    direction: 'forward',
    speed: 'normal',
    label: ''
  }
  edges.value.push(newEdge)
  selectedId.value = newEdge.id
  selectedType.value = 'edge'
  cancelConnecting()
  recordHistory()
}

const cancelConnecting = () => {
  connectingState.active = false
  connectingState.sourceNode = null
  connectingState.sourcePort = null
  connectingState.snapLine = null
}

const computeEdgePoints = (edge) => {
  const srcNode = nodes.value.find((n) => n.id === edge.source)
  const tgtNode = nodes.value.find((n) => n.id === edge.target)
  if (!srcNode || !tgtNode) {
    return { p1: { x: 0, y: 0 }, p2: { x: 0, y: 0 } }
  }
  return {
    p1: getPortPosition(srcNode, edge.sourcePort),
    p2: getPortPosition(tgtNode, edge.targetPort)
  }
}

const EDGE_DASH_ARRAYS = {
  solid: undefined,
  dashed: '8 4',
  dashdot: '10 5 3 5',
  dotted: '3 5'
}

const EDGE_FLOW_SYMBOLS = new Set(['orb', 'arrow', 'dot', 'none'])

const resolveEdgeOrthoDir = (edge, pts) => {
  if (edge?.orthoDir === 'v' || edge?.orthoDir === 'h') return edge.orthoDir
  if (edge?.sourcePort && (edge.sourcePort.startsWith('top') || edge.sourcePort.startsWith('bottom'))) {
    return 'v'
  }
  const pair = pts || (edge?.source && edge?.target ? computeEdgePoints(edge) : null)
  if (pair) {
    return Math.abs(pair.p2.y - pair.p1.y) > Math.abs(pair.p2.x - pair.p1.x) ? 'v' : 'h'
  }
  return defaultEdgeOrthoDir.value || 'v'
}

const resolveEdgeDashStyle = (edge) => {
  if (edge?.dashStyle && Object.prototype.hasOwnProperty.call(EDGE_DASH_ARRAYS, edge.dashStyle)) {
    return edge.dashStyle
  }
  if (!edge?.animated) return 'solid'
  const med = resolveEdgeMedium(edge)
  if (med === 'ac') return 'dashdot'
  if (med === 'signal') return 'dotted'
  return 'dashed'
}

const getEdgeDashArray = (edge) => EDGE_DASH_ARRAYS[resolveEdgeDashStyle(edge)]

const resolveEdgeFlowSymbol = (edge) => {
  if (edge?.flowSymbol && EDGE_FLOW_SYMBOLS.has(edge.flowSymbol)) {
    return edge.flowSymbol
  }
  const med = resolveEdgeMedium(edge)
  if (med === 'ac') return 'arrow'
  if (med === 'signal') return 'dot'
  return 'orb'
}

const computeEdgeBezierControls = (edge, p1, p2) => {
  const tension = Math.max(0.1, Math.min(1, Number(edge.curveTension ?? 0.5)))
  const dir = resolveEdgeOrthoDir(edge, { p1, p2 })
  if (dir === 'v') {
    const dy = (p2.y - p1.y) * tension
    return { c1: { x: p1.x, y: p1.y + dy }, c2: { x: p2.x, y: p2.y - dy } }
  }
  const dx = (p2.x - p1.x) * tension
  return { c1: { x: p1.x + dx, y: p1.y }, c2: { x: p2.x - dx, y: p2.y } }
}

const computeEdgePath = (edge) => {
  const { p1, p2 } = computeEdgePoints(edge)
  if (edge.lineType === 'straight') {
    return `M ${p1.x} ${p1.y} L ${p2.x} ${p2.y}`
  }
  if (edge.lineType === 'bezier') {
    const { c1, c2 } = computeEdgeBezierControls(edge, p1, p2)
    return `M ${p1.x} ${p1.y} C ${Math.round(c1.x)} ${Math.round(c1.y)}, ${Math.round(c2.x)} ${Math.round(c2.y)}, ${p2.x} ${p2.y}`
  }
  const bend = Math.max(0.1, Math.min(0.9, Number(edge.bendOffset ?? 0.5)))
  const dir = resolveEdgeOrthoDir(edge, { p1, p2 })
  if (dir === 'v') {
    const midY = Math.round(p1.y + (p2.y - p1.y) * bend)
    return `M ${p1.x} ${p1.y} L ${p1.x} ${midY} L ${p2.x} ${midY} L ${p2.x} ${p2.y}`
  }
  const midX = Math.round(p1.x + (p2.x - p1.x) * bend)
  return `M ${p1.x} ${p1.y} L ${midX} ${p1.y} L ${midX} ${p2.y} L ${p2.x} ${p2.y}`
}

const computeEdgeMidpoint = (edge) => {
  const { p1, p2 } = computeEdgePoints(edge)
  if (edge.lineType === 'straight') {
    return {
      x: Math.round((p1.x + p2.x) / 2),
      y: Math.round((p1.y + p2.y) / 2)
    }
  }
  if (edge.lineType === 'bezier') {
    const { c1, c2 } = computeEdgeBezierControls(edge, p1, p2)
    return {
      x: Math.round((p1.x + 3 * c1.x + 3 * c2.x + p2.x) / 8),
      y: Math.round((p1.y + 3 * c1.y + 3 * c2.y + p2.y) / 8)
    }
  }
  const bend = Math.max(0.1, Math.min(0.9, Number(edge.bendOffset ?? 0.5)))
  const dir = resolveEdgeOrthoDir(edge, { p1, p2 })
  if (dir === 'v') {
    return {
      x: Math.round((p1.x + p2.x) / 2),
      y: Math.round(p1.y + (p2.y - p1.y) * bend)
    }
  }
  return {
    x: Math.round(p1.x + (p2.x - p1.x) * bend),
    y: Math.round((p1.y + p2.y) / 2)
  }
}

const nodeMap = computed(() => new Map(nodes.value.map((n) => [n.id, n])))

const resolveEdgeMedium = (edge) =>
  inferEdgeMedium(edge, nodeMap.value.get(edge.source), nodeMap.value.get(edge.target))

const calcSvgTextWidth = (str, unitPx = 6.4) => {
  let px = 0
  for (const ch of String(str || '')) {
    px += ch.charCodeAt(0) > 255 ? 10.6 : unitPx
  }
  return px
}

const getEdgePillData = (edge) => {
  const medium = resolveEdgeMedium(edge)
  const meta = getEdgeMediumMeta(medium)
  const text = String(edge.label || '').trim()
  const showBadge =
    edge.showMediumBadge === true ||
    (edge.showMediumBadge !== false && (medium === 'ac' || medium === 'dc'))
  if (!showBadge && !text) return { visible: false }

  const badge = meta.short
  const badgeW = showBadge ? Math.max(28, Math.round(calcSvgTextWidth(badge, 6.2) + 9)) : 0
  const textW = text ? Math.round(calcSvgTextWidth(text, 6.4)) : 0
  const padL = showBadge ? 3 : 7
  const padR = text ? 8 : 3
  const gap = showBadge && text ? 5 : 0
  const totalW = padL + badgeW + gap + textW + padR
  const textX = -totalW / 2 + padL + badgeW + gap + textW / 2

  return {
    visible: true,
    showBadge,
    badge,
    badgeW,
    badgeBg: meta.pillBg,
    badgeText: meta.pillText,
    text,
    textX,
    totalW
  }
}

const getEdgeFlowClass = (edge) => {
  if (!edge.animated) return ''
  const dashStyle = resolveEdgeDashStyle(edge)
  if (dashStyle === 'solid') return ''
  const dir = edge.direction === 'reverse' ? 'reverse' : 'forward'
  const spd = edge.speed || 'normal'
  if (dashStyle === 'dashdot') {
    return `scada-edge-flow-ac-${dir}-${spd}`
  }
  if (dashStyle === 'dotted') {
    return `scada-edge-flow-signal-${dir}-${spd}`
  }
  return `scada-edge-flow-${dir}-${spd}`
}

// ==================== 复制、删除、图层排序、多选对齐分布与告警操作 ====================
const duplicateSelectedNode = () => {
  const targets =
    selectedType.value === 'node' && selectedIds.value.length > 0
      ? nodes.value.filter((n) => selectedIds.value.includes(n.id))
      : selectedNode.value
        ? [selectedNode.value]
        : []
  if (!targets.length) return
  const newIds = []
  targets.forEach((src, i) => {
    const clone = JSON.parse(JSON.stringify(src))
    clone.id = `node_${Date.now()}_${i}`
    clone.locked = false
    clone.x += 28
    clone.y += 28
    clone.name = `${clone.name}_副本`
    nodes.value.push(clone)
    newIds.push(clone.id)
  })
  setNodeSelection(newIds)
  recordHistory()
}

const deleteSelected = () => {
  if (!canScadaRemove.value) {
    ElMessage.warning('当前账号没有组态删除权限！')
    return
  }
  if (selectedType.value === 'edge' && selectedId.value) {
    edges.value = edges.value.filter((e) => e.id !== selectedId.value)
    clearSelection()
    recordHistory()
    return
  }
  const delIds = selectedIds.value.length > 0 ? selectedIds.value : selectedId.value ? [selectedId.value] : []
  if (!delIds.length) return
  const removable = nodes.value.filter((n) => delIds.includes(n.id) && !n.locked).map((n) => n.id)
  if (removable.length === 0) {
    ElMessage.warning('选中图元处于锁定状态，请先在图层面板解锁后再删除')
    return
  }
  const rmSet = new Set(removable)
  nodes.value = nodes.value.filter((n) => !rmSet.has(n.id))
  edges.value = edges.value.filter((e) => !rmSet.has(e.source) && !rmSet.has(e.target))
  clearSelection()
  recordHistory()
}

const bringToFront = (node) => {
  const idx = nodes.value.findIndex((n) => n.id === node.id)
  if (idx >= 0 && idx < nodes.value.length - 1) {
    const [item] = nodes.value.splice(idx, 1)
    nodes.value.push(item)
    recordHistory()
  }
}

const sendToBack = (node) => {
  const idx = nodes.value.findIndex((n) => n.id === node.id)
  if (idx > 0) {
    const [item] = nodes.value.splice(idx, 1)
    nodes.value.unshift(item)
    recordHistory()
  }
}

const moveNodeLayer = (node, delta) => {
  const idx = nodes.value.findIndex((n) => n.id === node.id)
  const target = idx + delta
  if (idx < 0 || target < 0 || target >= nodes.value.length) return
  const [item] = nodes.value.splice(idx, 1)
  nodes.value.splice(target, 0, item)
  recordHistory()
}

const toggleNodeLock = (node) => {
  node.locked = !node.locked
  recordHistory()
}

const toggleNodeHidden = (node) => {
  node.hidden = !node.hidden
  recordHistory()
}

const focusNodeCenter = (node) => {
  if (!node) return
  syncViewportSize()
  const cx = node.x + (node.width || 120) / 2
  const cy = node.y + (node.height || 100) / 2
  pan.x = Math.round(viewportSize.width / 2 - cx * zoom.value)
  pan.y = Math.round(viewportSize.height / 2 - cy * zoom.value)
}

const selectAndFocusLayer = (e, layerNode) => {
  if (e.shiftKey && selectedType.value === 'node') {
    const next = selectedIds.value.includes(layerNode.id)
      ? selectedIds.value.filter((id) => id !== layerNode.id)
      : [...selectedIds.value, layerNode.id]
    setNodeSelection(next)
  } else {
    setNodeSelection([layerNode.id])
    focusNodeCenter(layerNode)
  }
}

const getSelectedEditableNodes = () => nodes.value.filter((n) => selectedIds.value.includes(n.id) && !n.locked)

const alignSelected = (type) => {
  const items = getSelectedEditableNodes()
  if (items.length < 2) {
    ElMessage.warning('请至少选择 2 个未锁定的图元再对齐')
    return
  }
  if (type === 'left') {
    const minX = Math.min(...items.map((n) => n.x))
    items.forEach((n) => { n.x = minX })
  } else if (type === 'right') {
    const maxR = Math.max(...items.map((n) => n.x + (n.width || 0)))
    items.forEach((n) => { n.x = Math.round(maxR - (n.width || 0)) })
  } else if (type === 'centerX') {
    const minX = Math.min(...items.map((n) => n.x))
    const maxR = Math.max(...items.map((n) => n.x + (n.width || 0)))
    const mid = (minX + maxR) / 2
    items.forEach((n) => { n.x = Math.round(mid - (n.width || 0) / 2) })
  } else if (type === 'top') {
    const minY = Math.min(...items.map((n) => n.y))
    items.forEach((n) => { n.y = minY })
  } else if (type === 'bottom') {
    const maxB = Math.max(...items.map((n) => n.y + (n.height || 0)))
    items.forEach((n) => { n.y = Math.round(maxB - (n.height || 0)) })
  } else if (type === 'centerY') {
    const minY = Math.min(...items.map((n) => n.y))
    const maxB = Math.max(...items.map((n) => n.y + (n.height || 0)))
    const mid = (minY + maxB) / 2
    items.forEach((n) => { n.y = Math.round(mid - (n.height || 0) / 2) })
  }
  recordHistory()
}

const distributeSelected = (axis) => {
  const items = getSelectedEditableNodes()
  if (items.length < 3) return
  if (axis === 'x') {
    const sorted = [...items].sort((a, b) => a.x - b.x)
    const minX = sorted[0].x
    const maxR = sorted[sorted.length - 1].x + (sorted[sorted.length - 1].width || 0)
    const sumW = sorted.reduce((acc, n) => acc + (n.width || 0), 0)
    const gap = (maxR - minX - sumW) / (sorted.length - 1)
    let cur = minX
    sorted.forEach((n) => {
      n.x = Math.round(cur)
      cur += (n.width || 0) + gap
    })
  } else {
    const sorted = [...items].sort((a, b) => a.y - b.y)
    const minY = sorted[0].y
    const maxB = sorted[sorted.length - 1].y + (sorted[sorted.length - 1].height || 0)
    const sumH = sorted.reduce((acc, n) => acc + (n.height || 0), 0)
    const gap = (maxB - minY - sumH) / (sorted.length - 1)
    let cur = minY
    sorted.forEach((n) => {
      n.y = Math.round(cur)
      cur += (n.height || 0) + gap
    })
  }
  recordHistory()
}

const equalizeSelected = (dim) => {
  const items = getSelectedEditableNodes()
  if (items.length < 2) return
  const anchor = nodes.value.find((n) => n.id === selectedIds.value[0]) || items[0]
  items.forEach((n) => {
    if (dim === 'width') n.width = anchor.width
    else n.height = anchor.height
  })
  recordHistory()
}

const locateAlarmNode = (nodeId) => {
  const node = nodes.value.find((n) => n.id === nodeId)
  if (!node) return
  setNodeSelection([node.id])
  focusNodeCenter(node)
  alarmDrawerVisible.value = false
}

const acknowledgeAlarm = (alarmKey) => {
  ackedAlarmKeys.value = {
    ...ackedAlarmKeys.value,
    [alarmKey]: { time: `${String(simHour.value).padStart(2, '0')}:00` }
  }
}

const acknowledgeAllAlarms = () => {
  const next = { ...ackedAlarmKeys.value }
  activeAlarms.value.forEach((a) => {
    if (!next[a.id]) {
      next[a.id] = { time: a.time }
    }
  })
  ackedAlarmKeys.value = next
  ElMessage.success('已全部确认当前活动告警 (ACK)')
}

const clearAckedManualAlarms = () => {
  nodes.value.forEach((n) => {
    if (n.props?.status === 'ALARM') {
      n.props.status = 'RUNNING'
    }
  })
  ackedAlarmKeys.value = {}
  ElMessage.info('已复位手动故障状态与已确认记录')
}

const triggerTestAlarmOnNode = (node) => {
  if (!node) return
  node.props = node.props || {}
  if (node.props.value !== undefined) {
    const hi = Number(node.props.alarmHigh || 80)
    node.props.alarmHigh = hi
    node.props.value = Number((hi * 1.18).toFixed(1))
  } else if (node.props.activePower !== undefined) {
    const cur = Number(node.props.activePower || 200)
    const hi = Math.max(100, Math.round(cur * 0.85))
    node.props.alarmHigh = hi
    node.props.activePower = Number((hi * 1.2).toFixed(1))
  } else {
    node.props.status = 'ALARM'
  }
  ElMessage.warning(`已触发【${node.name}】越限模拟告警！`)
}

const triggerTestAlarm = () => {
  const candidate =
    nodes.value.find((n) => ['heat_pump', 'oil_transformer', 'gauge_meter', 'pv_array', 'liquid_bess_container', 'ci_ess_cabinet'].includes(n.type)) ||
    nodes.value.find((n) => !['zone_platform', 'header_banner', 'text_label'].includes(n.type))
  if (!candidate) {
    ElMessage.warning('画布暂无可触发告警的设备图元')
    return
  }
  triggerTestAlarmOnNode(candidate)
}

// ==================== 导入外部自定义 SVG 与导出标准 SVG / PNG / JSON ====================
const svgFileInputRef = ref(null)
const jsonFileInputRef = ref(null)
const svgCodeDialogVisible = ref(false)
const generatedSvgCode = ref('')

const triggerCustomSvgUpload = () => {
  svgFileInputRef.value?.click()
}

const handleCustomSvgUpload = (e) => {
  const file = e.target.files?.[0]
  if (!file) return
  const reader = new FileReader()
  reader.onload = () => {
    const rawSvg = String(reader.result || '')
    const parser = new DOMParser()
    const doc = parser.parseFromString(rawSvg, 'image/svg+xml')
    const svgEl = doc.querySelector('svg')
    if (!svgEl) {
      ElMessage.error('无法解析该 SVG 文件，请检查文件格式！')
      return
    }
    const viewBox =
      svgEl.getAttribute('viewBox') ||
      `0 0 ${parseFloat(svgEl.getAttribute('width')) || 100} ${parseFloat(svgEl.getAttribute('height')) || 100}`
    // 移除可能存在的安全脚本标签
    svgEl.querySelectorAll('script').forEach((s) => s.remove())
    const newNode = {
      id: `custom_svg_${Date.now()}`,
      type: 'custom_svg',
      name: file.name.replace(/\.svg$/i, ''),
      x: Math.round(canvasConfig.width / 2 - 70),
      y: Math.round(canvasConfig.height / 2 - 60),
      width: 140,
      height: 115,
      rotation: 0,
      color: '#38bdf8',
      props: {
        code: 'CUSTOM-SVG',
        status: 'RUNNING',
        activePower: 120,
        unit: 'kW',
        viewBox,
        svgInner: svgEl.innerHTML
      }
    }
    nodes.value.push(newNode)
    selectedId.value = newNode.id
    selectedType.value = 'node'
    recordHistory()
    ElMessage.success(`成功导入外部 SVG 图元：${newNode.name}`)
    e.target.value = ''
  }
  reader.readAsText(file)
}

const SVG_FLOW_ANIMATION_CSS = `
  @keyframes scada-flow-forward { from { stroke-dashoffset: 24; } to { stroke-dashoffset: 0; } }
  @keyframes scada-flow-reverse { from { stroke-dashoffset: 0; } to { stroke-dashoffset: 24; } }
  @keyframes scada-flow-ac-forward { from { stroke-dashoffset: 23; } to { stroke-dashoffset: 0; } }
  @keyframes scada-flow-ac-reverse { from { stroke-dashoffset: 0; } to { stroke-dashoffset: 23; } }
  @keyframes scada-flow-dc-forward { from { stroke-dashoffset: 18; } to { stroke-dashoffset: 0; } }
  @keyframes scada-flow-dc-reverse { from { stroke-dashoffset: 0; } to { stroke-dashoffset: 18; } }
  @keyframes scada-flow-sig-forward { from { stroke-dashoffset: 16; } to { stroke-dashoffset: 0; } }
  @keyframes scada-flow-sig-reverse { from { stroke-dashoffset: 0; } to { stroke-dashoffset: 16; } }
  .scada-edge-flow-forward-slow { animation: scada-flow-forward 1.6s linear infinite; }
  .scada-edge-flow-forward-normal { animation: scada-flow-forward 0.9s linear infinite; }
  .scada-edge-flow-forward-fast { animation: scada-flow-forward 0.45s linear infinite; }
  .scada-edge-flow-reverse-slow { animation: scada-flow-reverse 1.6s linear infinite; }
  .scada-edge-flow-reverse-normal { animation: scada-flow-reverse 0.9s linear infinite; }
  .scada-edge-flow-reverse-fast { animation: scada-flow-reverse 0.45s linear infinite; }
  .scada-edge-flow-ac-forward-slow { animation: scada-flow-ac-forward 1.6s linear infinite; }
  .scada-edge-flow-ac-forward-normal { animation: scada-flow-ac-forward 0.9s linear infinite; }
  .scada-edge-flow-ac-forward-fast { animation: scada-flow-ac-forward 0.48s linear infinite; }
  .scada-edge-flow-ac-reverse-slow { animation: scada-flow-ac-reverse 1.6s linear infinite; }
  .scada-edge-flow-ac-reverse-normal { animation: scada-flow-ac-reverse 0.9s linear infinite; }
  .scada-edge-flow-ac-reverse-fast { animation: scada-flow-ac-reverse 0.48s linear infinite; }
  .scada-edge-flow-dc-forward-slow { animation: scada-flow-dc-forward 1.5s linear infinite; }
  .scada-edge-flow-dc-forward-normal { animation: scada-flow-dc-forward 0.85s linear infinite; }
  .scada-edge-flow-dc-forward-fast { animation: scada-flow-dc-forward 0.44s linear infinite; }
  .scada-edge-flow-dc-reverse-slow { animation: scada-flow-dc-reverse 1.5s linear infinite; }
  .scada-edge-flow-dc-reverse-normal { animation: scada-flow-dc-reverse 0.85s linear infinite; }
  .scada-edge-flow-dc-reverse-fast { animation: scada-flow-dc-reverse 0.44s linear infinite; }
  .scada-edge-flow-signal-forward-slow { animation: scada-flow-sig-forward 1.6s linear infinite; }
  .scada-edge-flow-signal-forward-normal { animation: scada-flow-sig-forward 0.95s linear infinite; }
  .scada-edge-flow-signal-forward-fast { animation: scada-flow-sig-forward 0.55s linear infinite; }
  .scada-edge-flow-signal-reverse-slow { animation: scada-flow-sig-reverse 1.6s linear infinite; }
  .scada-edge-flow-signal-reverse-normal { animation: scada-flow-sig-reverse 0.95s linear infinite; }
  .scada-edge-flow-signal-reverse-fast { animation: scada-flow-sig-reverse 0.55s linear infinite; }
`

// ==================== 整图专业 SVG 源码直载与测点编辑 ====================
const rawSvgHostRef = ref(null)
const rawSvgFileRef = ref(null)
const rawSvgDialogVisible = ref(false)
const rawSvgDraftText = ref('')
const rawSvgBindings = ref([])
const rawSvgSearch = ref('')
const selectedRawBindingId = ref('')

const filteredRawSvgBindings = computed(() => {
  const kw = rawSvgSearch.value.trim().toLowerCase()
  if (!kw) return rawSvgBindings.value
  return rawSvgBindings.value.filter(
    (b) => b.id.toLowerCase().includes(kw) || (b.text && b.text.toLowerCase().includes(kw))
  )
})

const openRawSvgDialog = () => {
  rawSvgDialogVisible.value = true
}

const handleRawSvgFilePicked = (e) => {
  const file = e.target.files?.[0]
  if (!file) return
  const reader = new FileReader()
  reader.onload = () => {
    rawSvgDraftText.value = String(reader.result || '')
    e.target.value = ''
  }
  reader.readAsText(file)
}

const applyImportedRawSvg = async () => {
  const text = rawSvgDraftText.value.trim()
  if (!text || !text.includes('<svg')) {
    ElMessage.warning('请粘贴或选择有效的 <svg>...</svg> 源代码！')
    return
  }
  const parser = new DOMParser()
  const doc = parser.parseFromString(text, 'image/svg+xml')
  const svgEl = doc.querySelector('svg')
  if (!svgEl) {
    ElMessage.error('SVG 解析失败，请检查标签格式是否正确。')
    return
  }
  svgEl.querySelectorAll('script').forEach((s) => s.remove())

  const vb = svgEl.getAttribute('viewBox')
  if (vb) {
    const parts = vb.trim().split(/[\s,]+/).map(Number)
    if (parts.length === 4 && parts[2] > 0 && parts[3] > 0) {
      canvasConfig.width = parts[2]
      canvasConfig.height = parts[3]
    }
  }
  svgEl.setAttribute('width', String(canvasConfig.width))
  svgEl.setAttribute('height', String(canvasConfig.height))

  canvasMode.value = 'rawSvg'
  rawSvgDialogVisible.value = false
  await nextTick()
  if (rawSvgHostRef.value) {
    rawSvgHostRef.value.innerHTML = new XMLSerializer().serializeToString(svgEl)
    rawSvgCode.value = rawSvgHostRef.value.innerHTML
    extractRawSvgBindings()
    scheduleAutoSave()
  }
  setTimeout(() => resetView(), 50)
  ElMessage.success(`已载入整张 SVG 组态图，识别出 ${rawSvgBindings.value.length} 个可编辑测点！`)
}

const extractRawSvgBindings = () => {
  if (!rawSvgHostRef.value) return
  const svg = rawSvgHostRef.value.querySelector('svg')
  if (!svg) return
  const list = []
  svg.querySelectorAll('[id]').forEach((el) => {
    const tag = el.tagName.toLowerCase()
    const id = el.getAttribute('id')
    if (!id) return
    if (tag === 'text' || tag === 'tspan') {
      list.push({
        id,
        tagName: tag,
        isText: true,
        text: el.textContent || '',
        color: el.getAttribute('fill') || '#38bdf8'
      })
    } else if (tag === 'circle' || tag === 'rect' || tag === 'path') {
      list.push({
        id,
        tagName: tag,
        isText: false,
        text: '',
        color: el.getAttribute('fill') || el.getAttribute('stroke') || '#4ade80'
      })
    }
  })
  rawSvgBindings.value = list
}

const applyRawBindingChange = (item) => {
  if (!rawSvgHostRef.value) return
  const target = rawSvgHostRef.value.querySelector(`[id="${CSS.escape(item.id)}"]`)
  if (!target) return
  if (item.isText) {
    target.textContent = item.text
    if (item.color) target.setAttribute('fill', item.color)
  } else if (item.color) {
    target.setAttribute('fill', item.color)
  }
  rawSvgCode.value = rawSvgHostRef.value.innerHTML
  scheduleAutoSave()
}

const onRawSvgClick = (e) => {
  const elWithId = e.target?.closest?.('[id]')
  if (elWithId && rawSvgHostRef.value?.contains(elWithId)) {
    const id = elWithId.getAttribute('id')
    if (rawSvgBindings.value.some((b) => b.id === id)) {
      selectedRawBindingId.value = id
    }
  }
}

const exitRawSvgMode = () => {
  canvasMode.value = 'canvas'
  rawSvgCode.value = ''
  scheduleAutoSave()
  setTimeout(() => resetView(), 50)
}

/**
 * 生成纯净的标准 SVG 字符串（自动剔除编辑手柄、连接桩圆点、网格与辅助线，并内联流动动画样式）
 */
const buildCleanSvgString = () => {
  if (is3DScene.value && canvasMode.value === 'canvas' && scada3dRef.value) {
    return scada3dRef.value.build3DSvgString()
  }
  if (canvasMode.value === 'rawSvg' && rawSvgHostRef.value) {
    const rawSvg = rawSvgHostRef.value.querySelector('svg')
    if (!rawSvg) return ''
    return `<?xml version="1.0" encoding="UTF-8" standalone="no"?>\n${new XMLSerializer().serializeToString(rawSvg)}`
  }
  if (!svgRootRef.value) return ''
  const cloneSvg = svgRootRef.value.cloneNode(true)
  cloneSvg.querySelectorAll('.scada-editor-only').forEach((el) => el.remove())
  let defsEl = cloneSvg.querySelector('defs')
  if (!defsEl) {
    defsEl = document.createElementNS('http://www.w3.org/2000/svg', 'defs')
    cloneSvg.insertBefore(defsEl, cloneSvg.firstChild)
  }
  const styleEl = document.createElementNS('http://www.w3.org/2000/svg', 'style')
  styleEl.setAttribute('type', 'text/css')
  styleEl.textContent = SVG_FLOW_ANIMATION_CSS
  defsEl.insertBefore(styleEl, defsEl.firstChild)
  cloneSvg.setAttribute('xmlns', 'http://www.w3.org/2000/svg')
  cloneSvg.setAttribute('xmlns:xlink', 'http://www.w3.org/1999/xlink')
  cloneSvg.setAttribute('version', '1.1')
  const serializer = new XMLSerializer()
  const raw = serializer.serializeToString(cloneSvg)
  return `<?xml version="1.0" encoding="UTF-8" standalone="no"?>\n<!-- 由蒙科能碳组态画布中心导出 (${canvasConfig.title}) -->\n${raw}`
}

const export3DInteractiveHtmlFile = () => {
  scada3dRef.value?.exportInteractive3DHtml()
}

const exportSvgFile = () => {
  const svgContent = buildCleanSvgString()
  if (!svgContent) return
  const blob = new Blob([svgContent], { type: 'image/svg+xml;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  const safeTitle = (canvasConfig.title || '源网荷储组态图').replace(/[\\/:*?"<>|]/g, '_')
  link.href = url
  link.download = `${safeTitle}.svg`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
  ElMessage.success('已成功导出标准矢量 .svg 文件！')
}

const exportPngFile = () => {
  if (is3DScene.value && canvasMode.value === 'canvas' && scada3dRef.value) {
    scada3dRef.value.export3DPng()
    return
  }
  const svgContent = buildCleanSvgString()
  if (!svgContent) return
  const img = new Image()
  const svgBlob = new Blob([svgContent], { type: 'image/svg+xml;charset=utf-8' })
  const url = URL.createObjectURL(svgBlob)
  img.onload = () => {
    const canvas = document.createElement('canvas')
    const scale = 2
    canvas.width = canvasConfig.width * scale
    canvas.height = canvasConfig.height * scale
    const ctx = canvas.getContext('2d')
    ctx.scale(scale, scale)
    ctx.drawImage(img, 0, 0)
    URL.revokeObjectURL(url)
    canvas.toBlob((pngBlob) => {
      if (!pngBlob) return
      const pngUrl = URL.createObjectURL(pngBlob)
      const link = document.createElement('a')
      const safeTitle = (canvasConfig.title || '源网荷储组态图').replace(/[\\/:*?"<>|]/g, '_')
      link.href = pngUrl
      link.download = `${safeTitle}.png`
      document.body.appendChild(link)
      link.click()
      document.body.removeChild(link)
      URL.revokeObjectURL(pngUrl)
      ElMessage.success('已成功导出 2x 高清 .png 组态图！')
    }, 'image/png')
  }
  img.src = url
}

const copySvgCode = async () => {
  try {
    await navigator.clipboard.writeText(generatedSvgCode.value)
    ElMessage.success('SVG 源码已复制到剪贴板！')
  } catch (e) {
    ElMessage.warning('请手动全选复制文本框中的 SVG 代码')
  }
}

const handleMoreExportCommand = (cmd) => {
  if (cmd === 'importSvgSymbol') {
    triggerCustomSvgUpload()
  } else if (cmd === 'viewSvgCode') {
    generatedSvgCode.value = buildCleanSvgString()
    svgCodeDialogVisible.value = true
  } else if (cmd === 'export3DSvg') {
    scada3dRef.value?.download3DSvg()
  } else if (cmd === 'export3DHtml') {
    export3DInteractiveHtmlFile()
  } else if (cmd === 'exportPng') {
    exportPngFile()
  } else if (cmd === 'exportGlb') {
    scada3dRef.value?.export3DGlb()
  } else if (cmd === 'exportJson') {
    const jsonStr = JSON.stringify(
      { canvas: canvasConfig, nodes: nodes.value, edges: edges.value },
      null,
      2
    )
    const blob = new Blob([jsonStr], { type: 'application/json;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `${canvasConfig.title || '组态工程'}.json`
    link.click()
    URL.revokeObjectURL(url)
    ElMessage.success('已导出组态工程 .json 文件')
  } else if (cmd === 'importJson') {
    jsonFileInputRef.value?.click()
  } else if (cmd === 'resetTemplate') {
    const confirmMsg = activeCustomDiagram.value
      ? `确定清空新增组态图「${activeCustomDiagram.value.name}」的画布内容吗？`
      : '确定恢复当前模板初始状态吗？当前模板已保存的修改将重置。'
    ElMessageBox.confirm(confirmMsg, '提示', {
      type: 'warning'
    })
      .then(() => {
        delete savedTemplatesByKey[currentTemplateId.value]
        loadTemplate(currentTemplateId.value)
        saveToCurrentProject(true)
      })
      .catch(() => {})
  }
}

const handleJsonImport = (e) => {
  const file = e.target.files?.[0]
  if (!file) return
  const reader = new FileReader()
  reader.onload = () => {
    try {
      applySnapshot(String(reader.result || ''), true)
      nextTick(() => recordHistory(false))
      ElMessage.success('组态工程 JSON 导入成功！')
    } catch (err) {
      ElMessage.error('JSON 文件格式不正确')
    }
    e.target.value = ''
  }
  reader.readAsText(file)
}

// ==================== 24小时项目负荷时序联动仿真 ====================
const simHour = ref(11)
const isSimPlaying = ref(false)
const hourlyBaseCurve = ref([
  0.52, 0.48, 0.45, 0.44, 0.46, 0.54, 0.68, 0.82, 0.94, 1.05, 1.15, 1.18,
  1.08, 0.98, 1.06, 1.22, 1.26, 1.19, 1.02, 0.88, 0.78, 0.71, 0.62, 0.56
])
let simTimer = null

const syncProjectLoadCurve = async (silent = false) => {
  const isSilent = silent === true
  const pid = Number(projectStore.currentProjectId)
  if (!pid) return

  const ctx = await projectStore.fetchSharedContext(pid)
  linkedRooftopPv.value = ctx?.rooftopPv || null

  const applyWithGuard = () => {
    if (isSilent) {
      const prev = isHydratingSnapshot
      isHydratingSnapshot = true
      applyHourlySimulation(simHour.value)
      nextTick(() => {
        isHydratingSnapshot = prev
      })
    } else {
      applyHourlySimulation(simHour.value)
    }
  }

  const pvDay = ctx?.pvStorage?.typicalDay24h
  if (Array.isArray(pvDay) && pvDay.length >= 24) {
    const ordered = [...pvDay].sort((a, b) => Number(a.hourIndex || 0) - Number(b.hourIndex || 0)).slice(0, 24)
    linkedTypical24h.value = {
      points: ordered,
      essMaxCapacity: Number(ctx?.pvStorage?.essMaxCapacity || 0),
      pvInstalledCap: Number(ctx?.pvStorage?.pvInstalledCap || 0),
      transformerPower: Number(ctx?.pvStorage?.transformerPower || 0)
    }
    const vals = ordered.map((p) => Number(p.totalLoadKw || 0))
    const maxVal = Math.max(...vals, 0.001)
    hourlyBaseCurve.value = vals.map((v) => Math.max(0.25, Number(((v / maxVal) * 1.25).toFixed(2))))
    syncSourceLabel.value = '光储24h典型日'
    applyWithGuard()
    if (!isSilent) {
      ElMessage.success('已从当前项目【光储情况测算】同步 24h 源网荷储实景功率曲线！')
    }
    return
  }

  linkedTypical24h.value = null
  const simDay = ctx?.latestSimDayCurve
  if (Array.isArray(simDay) && simDay.length >= 24) {
    const vals = simDay.slice(0, 24).map((r) => Number(r.activePower || 0))
    const maxVal = Math.max(...vals, 0.001)
    hourlyBaseCurve.value = vals.map((v) => Math.max(0.25, Number(((v / maxVal) * 1.25).toFixed(2))))
    syncSourceLabel.value = `8760模拟(${ctx.latestSimDayDate || '最新'})`
    applyWithGuard()
    if (!isSilent) {
      ElMessage.success(`已同步当前项目【8760负荷模拟】(${ctx.latestSimDayDate || '最新'})曲线！`)
    }
    return
  }

  const aggDay = ctx?.latestAggCurve
  if (Array.isArray(aggDay) && aggDay.length >= 24) {
    const vals = aggDay.slice(0, 24).map((r) => Number(r.totalActivePower || 0))
    const maxVal = Math.max(...vals, 0.001)
    hourlyBaseCurve.value = vals.map((v) => Math.max(0.25, Number(((v / maxVal) * 1.25).toFixed(2))))
    syncSourceLabel.value = `实测汇总(${ctx.latestAggDate || '最新'})`
    applyWithGuard()
    if (!isSilent) {
      ElMessage.success(`已同步当前项目【多表汇总实测】(${ctx.latestAggDate || '最新'})负荷曲线！`)
    }
    return
  }

  try {
    const res = await aggApi.getOverview(pid)
    const curve = res.data?.selectedDateAggregated || []
    if (curve.length >= 24) {
      const vals = curve.slice(0, 24).map((r) => Number(r.totalActivePower || 0))
      const maxVal = Math.max(...vals, 0.001)
      hourlyBaseCurve.value = vals.map((v) => Math.max(0.25, Number(((v / maxVal) * 1.25).toFixed(2))))
      syncSourceLabel.value = `实测汇总(${res.data?.selectedDate || '最新'})`
      applyWithGuard()
      if (!isSilent) {
        ElMessage.success('已同步当前项目实测负荷曲线并驱动组态潮流！')
      }
      return
    }
  } catch (e) {
    // 使用内置典型日曲线
  }

  syncSourceLabel.value = ctx?.rooftopPv?.recommendedCapacityKw ? '典型日+屋面光伏' : '默认典型日'
  applyWithGuard()
  if (!isSilent) {
    ElMessage.info('当前项目暂无实测/光储仿真结果，已应用典型 24 小时源网荷储出力曲线')
  }
}

const applyHourlySimulation = (hour) => {
  const factor = Number(hourlyBaseCurve.value[hour] || 1.0)
  const realPt = linkedTypical24h.value?.points?.[hour] || null
  const rooftopRecKw = Number(linkedRooftopPv.value?.recommendedCapacityKw || 0)
  // 光伏日照钟形曲线 (06:00~18:00)
  const pvFactor = hour >= 6 && hour <= 18 ? Math.sin(((hour - 6) / 12) * Math.PI) : 0
  // 风电出力波动系数
  const windFactor = 0.55 + 0.35 * Math.cos(((hour + 3) / 24) * Math.PI * 2)

  nodes.value.forEach((node) => {
    if (!node.props || node.props.status !== 'RUNNING') return
    if (node.type === 'pv_array') {
      if (realPt) {
        const pvCap = linkedTypical24h.value.pvInstalledCap
        if (pvCap > 0) node.props.ratedPower = Number(pvCap.toFixed(1))
        node.props.activePower = Number(Number(realPt.pvPowerKw || 0).toFixed(1))
      } else {
        if (rooftopRecKw > 0) node.props.ratedPower = Number(rooftopRecKw.toFixed(1))
        const rated = Number(node.props.ratedPower || 800)
        node.props.activePower = Number((rated * pvFactor * 0.85).toFixed(1))
      }
      node.props.irradiance = Math.round(pvFactor * 960)
    } else if (node.type === 'wind_turbine') {
      const rated = Number(node.props.ratedPower || 500)
      node.props.activePower = Number((rated * Math.max(0.15, windFactor)).toFixed(1))
      node.props.windSpeed = Number((4.5 + windFactor * 5.2).toFixed(1))
    } else if (
      [
        'bess_skid',
        'stacked_battery',
        'ci_ess_cabinet',
        'liquid_bess_container',
        'ac_bess_container',
        'bess_rack_container',
        'battery_rack',
        'lfp_cell'
      ].includes(node.type)
    ) {
      if (realPt) {
        const dis = Number(realPt.essDischargeKw || 0)
        const chg = Number(realPt.essChargeKw || 0)
        node.props.chargeMode = dis >= chg ? 'DISCHARGE' : 'CHARGE'
        node.props.activePower = Number(Math.max(dis, chg).toFixed(1))
        const essMax = Number(linkedTypical24h.value?.essMaxCapacity || 0)
        if (essMax > 0) {
          node.props.soc = Math.min(100, Math.max(0, Math.round((Number(realPt.socKwh || 0) / essMax) * 100)))
        }
      } else {
        const isPeakHour = (hour >= 10 && hour <= 12) || (hour >= 15 && hour <= 20)
        node.props.chargeMode = isPeakHour ? 'DISCHARGE' : 'CHARGE'
        const essPowerTable = {
          bess_skid: [680, 480],
          stacked_battery: [12.5, 8.5],
          ci_ess_cabinet: [92, 72],
          liquid_bess_container: [1480, 1120],
          ac_bess_container: [1180, 880],
          bess_rack_container: [1360, 1020],
          battery_rack: [175, 132],
          lfp_cell: [0.9, 0.7]
        }
        const [disP, chgP] = essPowerTable[node.type] || [92, 72]
        const baseP = isPeakHour ? disP : chgP
        node.props.activePower = Number((baseP * factor).toFixed(1))
        node.props.soc = Math.min(96, Math.max(20, Math.round(50 + Math.sin((hour / 24) * Math.PI * 2) * 32)))
      }
    } else if (node.type === 'ev_charger') {
      node.props.activePower = realPt
        ? Number(Number(realPt.evAvailableKw || 0).toFixed(1))
        : Number((280 * factor).toFixed(1))
      node.props.activeGuns = Math.min(node.props.totalGuns || 8, Math.max(1, Math.round(5 * factor)))
    } else if (node.type === 'heat_pump') {
      node.props.activePower = realPt
        ? Number(Number(realPt.heatPumpKw || 0).toFixed(1))
        : Number((210 * factor).toFixed(1))
      node.props.supplyTemp = Number((47.5 + factor * 2.2).toFixed(1))
    } else if (node.type === 'heat_exchanger') {
      node.props.activePower = Number((580 * factor).toFixed(1))
      node.props.primaryTemp = Number((48.5 + factor * 2.0).toFixed(1))
      node.props.secondaryTemp = Number((45.0 + factor * 1.8).toFixed(1))
    } else if (node.type === 'cooling_tower') {
      node.props.activePower = Number((14.0 * factor).toFixed(1))
      node.props.outletTemp = Number((27.5 + factor * 2.2).toFixed(1))
    } else if (node.type === 'string_inverter') {
      const eff = Number(node.props.efficiency || 98.6) / 100
      if (realPt) {
        node.props.dcPower = Number(Number(realPt.pvPowerKw || 0).toFixed(1))
        node.props.activePower = Number((node.props.dcPower * eff).toFixed(1))
      } else if (node.props.dcPower !== undefined) {
        node.props.dcPower = Number((115 * pvFactor).toFixed(1))
        node.props.activePower = Number((node.props.dcPower * eff).toFixed(1))
      } else {
        node.props.activePower = Number((115 * eff * pvFactor).toFixed(1))
      }
    } else if (node.type === 'manifold') {
      node.props.temperature = Number((node.color === '#38bdf8' ? 39.5 + factor * 1.6 : 46.2 + factor * 1.8).toFixed(1))
    } else if (node.type === 'sensor_node') {
      node.props.activePower = Number((47.2 + factor * 2.1).toFixed(1))
    } else if (node.type === 'gauge_meter') {
      const lo = Number(node.props.minValue ?? 0)
      const hi = Number(node.props.maxValue ?? 100)
      node.props.value = Number((lo + (hi - lo) * Math.min(0.95, Math.max(0.18, factor * 0.65))).toFixed(1))
    } else if (node.type === 'trend_chart') {
      const nextVal = realPt
        ? Number(Number(realPt.totalLoadKw || 0).toFixed(1))
        : Number((220 * factor + (hour % 3) * 18).toFixed(1))
      node.props.value = nextVal
      const hist = Array.isArray(node.props.history) ? [...node.props.history] : [140, 165, 190, 210, 235, 220, 245, 260, 250, 275, 265, 240]
      hist.push(nextVal)
      if (hist.length > 16) hist.shift()
      node.props.history = hist
    } else if (isBreakerType(node.type)) {
      if (node.props.status === 'RUNNING') {
        const baseCurrent = node.type === 'vcb_breaker' ? 380 : node.type === 'rccb' ? 36 : 165
        node.props.current = Number((baseCurrent * factor).toFixed(1))
      } else {
        node.props.current = 0
      }
    } else if (['sym_fuse', 'sym_reactor', 'sym_split_reactor'].includes(node.type)) {
      const baseI = node.type === 'sym_split_reactor' ? 420 : node.type === 'sym_reactor' ? 315 : 68
      node.props.current = node.props.status === 'RUNNING' ? Number((baseI * factor).toFixed(1)) : 0
    } else if (node.type === 'sym_other_load' || node.type === 'sym_kitchen_load') {
      if (node.props.activePower !== undefined) {
        const baseLoad = node.type === 'sym_kitchen_load' ? 120 : 80
        node.props.activePower = node.props.status === 'RUNNING' ? Number((baseLoad * factor).toFixed(1)) : 0
      }
    } else if (node.type === 'sym_ac_generator' || node.type === 'sym_two_winding_tx') {
      const rated = Number(node.props.ratedPower || 1250)
      node.props.activePower = Number((rated * Math.min(0.92, Math.max(0.32, factor * 0.78))).toFixed(1))
      if (node.props.loadRate !== undefined) {
        node.props.loadRate = Number(((node.props.activePower / Math.max(1, rated)) * 100).toFixed(1))
      }
    } else if (
      node.type === 'distribution_room' ||
      node.type === 'hv_switchgear' ||
      node.type === 'oil_transformer' ||
      node.type === 'smart_meter' ||
      node.type === 'building_load' ||
      node.type === 'grid_source'
    ) {
      if (realPt) {
        const val = node.type === 'grid_source'
          ? Number(realPt.gridSupplyKw || 0)
          : Number(realPt.totalLoadKw || 0)
        node.props.activePower = Number(val.toFixed(1))
        const txCap = Number(linkedTypical24h.value?.transformerPower || 0)
        if (node.props.loadRate !== undefined && txCap > 0) {
          node.props.loadRate = Math.min(100, Math.round((Number(realPt.gridSupplyKw || val) / txCap) * 100))
        }
      } else {
        const base = ['distribution_room', 'hv_switchgear', 'oil_transformer'].includes(node.type) ? 1280 : 620
        node.props.activePower = Number((base * factor).toFixed(1))
        if (node.props.loadRate !== undefined) {
          node.props.loadRate = Math.min(98, Math.round(62 * factor))
        }
      }
      if (node.type === 'hv_switchgear' || node.props.current !== undefined) {
        node.props.current = Number((680 * factor).toFixed(1))
      }
      if (node.props.oilTemp !== undefined) {
        node.props.oilTemp = Number((46 + factor * 11).toFixed(1))
      }
    }
  })
}

const toggleSimPlayback = () => {
  isSimPlaying.value = !isSimPlaying.value
  if (isSimPlaying.value) {
    simTimer = setInterval(() => {
      simHour.value = (simHour.value + 1) % 24
      applyHourlySimulation(simHour.value)
    }, 1200)
  } else if (simTimer) {
    clearInterval(simTimer)
    simTimer = null
  }
}

const toggleFullscreen = () => {
  isFullscreen.value = !isFullscreen.value
  setTimeout(() => resetView(), 80)
}

let resizeObs = null

// 键盘快捷键支持 (Ctrl+C/V/A/Z/Y, 方向键微调, Delete/Esc)
const onKeyDown = (e) => {
  if (['INPUT', 'TEXTAREA'].includes(document.activeElement?.tagName)) return
  const ctrl = e.ctrlKey || e.metaKey
  const key = e.key.toLowerCase()

  if (e.key === 'Escape') {
    cancelConnecting()
    marqueeState.active = false
    if (isFullscreen.value) isFullscreen.value = false
    return
  }
  if (ctrl && key === 's') {
    e.preventDefault()
    saveToCurrentProject(false)
    return
  }
  if (ctrl && key === 'z') {
    e.preventDefault()
    undo()
    return
  }
  if (ctrl && key === 'y') {
    e.preventDefault()
    redo()
    return
  }
  if (mode.value !== 'edit' || !canScadaEdit.value) return

  if (e.key === 'Delete' || e.key === 'Backspace') {
    if (canScadaRemove.value) {
      deleteSelected()
    } else {
      ElMessage.warning('当前账号没有组态删除权限！')
    }
  } else if (ctrl && key === 'a') {
    e.preventDefault()
    setNodeSelection(visibleNodes.value.filter((n) => n.type !== 'zone_platform').map((n) => n.id))
  } else if (ctrl && key === 'c') {
    const picked = nodes.value.filter((n) => isNodeSelected(n.id))
    if (picked.length > 0) {
      clipboardNodes.value = JSON.parse(JSON.stringify(picked))
      ElMessage.success(`已复制 ${picked.length} 个图元 (Ctrl+V 粘贴)`)
    }
  } else if (ctrl && key === 'v' && clipboardNodes.value.length > 0) {
    e.preventDefault()
    const newIds = []
    clipboardNodes.value.forEach((src, i) => {
      const clone = JSON.parse(JSON.stringify(src))
      clone.id = `node_${Date.now()}_${i}`
      clone.locked = false
      clone.x += 24
      clone.y += 24
      nodes.value.push(clone)
      newIds.push(clone.id)
    })
    setNodeSelection(newIds)
    recordHistory()
  } else if (['arrowleft', 'arrowright', 'arrowup', 'arrowdown'].includes(key)) {
    const movable = getSelectedEditableNodes()
    if (!movable.length) return
    e.preventDefault()
    const step = e.shiftKey ? 10 : 1
    const dx = key === 'arrowleft' ? -step : key === 'arrowright' ? step : 0
    const dy = key === 'arrowup' ? -step : key === 'arrowdown' ? step : 0
    movable.forEach((n) => {
      n.x = Math.max(0, Math.min(canvasConfig.width - 30, n.x + dx))
      n.y = Math.max(0, Math.min(canvasConfig.height - 30, n.y + dy))
    })
    recordHistory()
  }
}

watch(is3DScene, (v) => {
  if (v) hasMounted3D.value = true
  fontEditDimension.value = v ? '3d' : '2d'
})

watch(
  [nodes, edges, canvasConfig],
  () => {
    if (!isHydratingSnapshot && !isSimPlaying.value) {
      scheduleAutoSave()
    }
  },
  { deep: true }
)

watch(
  () => projectStore.currentProjectId,
  async (newPid, oldPid) => {
    if (newPid === oldPid) return
    if (oldPid && hasDirtyUserEdit) {
      await saveToCurrentProject(true, oldPid)
    } else if (!oldPid && newPid && hasDirtyUserEdit) {
      await saveToCurrentProject(true, newPid)
      return
    }
    await loadProjectDiagramOrDefault()
  }
)

const flushSaveOnUnload = () => {
  if (hasDirtyUserEdit) {
    const pid = activeProjectId || projectStore.currentProjectId
    if (!pid) return
    const key = getStorageKey(pid)
    if (key) {
      stashCurrentTemplateSnapshot()
      safeWriteStorage(key, JSON.stringify(buildScadaPayloadObj()))
    }
  }
}

onMounted(() => {
  isViewActive.value = true
  loadProjectDiagramOrDefault()
  setTimeout(() => resetView(), 60)
  if (viewportRef.value && typeof ResizeObserver !== 'undefined') {
    resizeObs = new ResizeObserver(() => syncViewportSize())
    resizeObs.observe(viewportRef.value)
  }
  window.addEventListener('keydown', onKeyDown)
  window.addEventListener('beforeunload', flushSaveOnUnload)
})

onActivated(async () => {
  isViewActive.value = true
  nextTick(() => syncViewportSize())
  window.removeEventListener('keydown', onKeyDown)
  window.addEventListener('keydown', onKeyDown)
  const currPid = Number(projectStore.currentProjectId)
  if (currPid > 0 && Number(activeProjectId) !== currPid) {
    await loadProjectDiagramOrDefault()
  } else if (currPid > 0 && !isSimPlaying.value) {
    await syncProjectLoadCurve(true)
  }
})

onDeactivated(() => {
  isViewActive.value = false
  if (hasDirtyUserEdit) saveToCurrentProject(true)
  window.removeEventListener('keydown', onKeyDown)
})

onBeforeUnmount(() => {
  isViewActive.value = false
  if (hasDirtyUserEdit) saveToCurrentProject(true)
  if (autoSaveTimer) clearTimeout(autoSaveTimer)
  if (simTimer) clearInterval(simTimer)
  if (resizeObs) resizeObs.disconnect()
  window.removeEventListener('keydown', onKeyDown)
  window.removeEventListener('beforeunload', flushSaveOnUnload)
  window.removeEventListener('mousemove', onBgCropMouseMove)
  window.removeEventListener('mouseup', onBgCropMouseUp)
})
</script>

<style scoped>
.scada-workspace {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 88px);
  background: #f8fafc;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid #dcdfe6;
}
.scada-workspace.is-fullscreen {
  position: fixed;
  inset: 0;
  z-index: 2500;
  height: 100vh;
  border-radius: 0;
}

/* 顶部工具栏 */
.scada-toolbar {
  min-height: 46px;
  height: auto;
  background: #ffffff;
  border-bottom: 1px solid #e4e7ed;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  padding: 6px 12px;
  gap: 8px;
  flex-shrink: 0;
}
.toolbar-left,
.toolbar-center,
.toolbar-right {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: nowrap;
  white-space: nowrap;
}

/* 主体布局 */
.scada-body {
  flex: 1;
  display: flex;
  overflow: hidden;
}

/* 左侧图元库 */
.scada-stencil {
  width: 245px;
  background: #ffffff;
  border-right: 1px solid #e4e7ed;
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
}
.stencil-header {
  padding: 10px 12px;
  font-size: 13px;
  font-weight: 600;
  color: #303133;
  border-bottom: 1px solid #ebeef5;
  background: #f8fafc;
}
.stencil-search {
  padding: 8px 10px;
  border-bottom: 1px solid #ebeef5;
}
.stencil-list {
  flex: 1;
  overflow-y: auto;
  padding: 0 10px 14px;
}
.symbol-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 8px;
  padding-top: 4px;
}
.symbol-card {
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  padding: 8px 6px;
  background: #f8fafc;
  cursor: grab;
  text-align: center;
  transition: all 0.18s;
  user-select: none;
}
.symbol-card:hover {
  border-color: #409eff;
  background: #ecf5ff;
  transform: translateY(-1px);
  box-shadow: 0 2px 6px rgba(64, 158, 255, 0.18);
}
.symbol-preview {
  height: 54px;
  border-radius: 6px;
  background: linear-gradient(180deg, #ffffff 0%, #f1f5f9 100%);
  border: 1px solid #e2e8f0;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 6px;
  overflow: hidden;
}
.symbol-name {
  font-size: 12px;
  font-weight: 600;
  color: #303133;
}
.custom-svg-upload-box {
  margin-top: 12px;
  padding: 10px;
  background: #f0f9eb;
  border: 1px dashed #b3e19d;
  border-radius: 6px;
}
.upload-tip {
  margin-top: 6px;
  font-size: 11px;
  color: #606266;
  line-height: 1.4;
}

/* 中间画布舞台（整体白色工程风格，深色模式下可切换回深蓝底） */
.scada-stage-wrapper {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: #f1f5f9;
  position: relative;
  overflow: hidden;
}
.is-dark-mode .scada-stage-wrapper {
  background: #1e293b;
}
.connecting-banner {
  position: absolute;
  top: 10px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 20;
  background: rgba(255, 255, 255, 0.96);
  color: #0369a1;
  border: 1px solid #38bdf8;
  box-shadow: 0 6px 18px rgba(15, 23, 42, 0.12);
  padding: 6px 14px;
  border-radius: 20px;
  font-size: 12.5px;
  display: flex;
  align-items: center;
  gap: 10px;
  white-space: nowrap;
}
.is-dark-mode .connecting-banner {
  background: rgba(15, 23, 42, 0.92);
  color: #38bdf8;
}
.scada-viewport {
  flex: 1;
  position: relative;
  overflow: hidden;
  cursor: default;
  touch-action: none;
}
.scada-viewport.is-panning {
  cursor: grab;
}
.scada-canvas-transform {
  transform-origin: 0 0;
  border: 1px solid #e2e8f0;
  box-shadow: 0 8px 28px rgba(15, 23, 42, 0.1);
  transition: transform 0.35s cubic-bezier(0.22, 1, 0.36, 1);
}
.is-dark-mode .scada-canvas-transform {
  border-color: #1e293b;
  box-shadow: 0 12px 42px rgba(0, 0, 0, 0.55);
}
.scada-canvas-transform.is-3d-tilt {
  transform-origin: center center;
  box-shadow: 0 36px 80px rgba(2, 6, 23, 0.85), 0 0 0 1px rgba(56, 189, 248, 0.3);
}
.scada-svg-root {
  display: block;
  user-select: none;
}
.scada-port-dot {
  cursor: crosshair;
  transition: r 0.15s, fill 0.15s;
}
.scada-port-dot:hover {
  r: 7;
  fill: #0284c7;
}

/* 底部 24h 时序仿真控制条（白色风格） */
.scada-sim-bar {
  min-height: 44px;
  background: #ffffff;
  border-top: 1px solid #e2e8f0;
  color: #334155;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  padding: 6px 14px;
  gap: 8px 14px;
  flex-shrink: 0;
}
.is-dark-mode .scada-sim-bar {
  background: #0f172a;
  border-top-color: #334155;
  color: #e2e8f0;
}
.sim-bar-left {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}
.sim-bar-slider {
  flex: 1 1 170px;
  min-width: 150px;
  max-width: 460px;
  display: flex;
  align-items: center;
  gap: 10px;
}
.time-badge {
  background: #f0f9ff;
  border: 1px solid #0284c7;
  color: #0369a1;
  padding: 2px 8px;
  border-radius: 4px;
  font-family: monospace;
  font-weight: 700;
  font-size: 13px;
  white-space: nowrap;
}
.is-dark-mode .time-badge {
  background: #1e293b;
  border-color: #38bdf8;
  color: #38bdf8;
}
.sim-bar-right {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 12px;
  color: #475569;
  white-space: nowrap;
  flex-shrink: 0;
}
.is-dark-mode .sim-bar-right {
  color: #94a3b8;
}
.edge-medium-tip {
  margin-top: 8px;
  padding: 8px 10px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  font-size: 11.5px;
  color: #475569;
  line-height: 1.5;
}

/* 右侧组态属性面板 */
.scada-inspector {
  width: 295px;
  background: #ffffff;
  border-left: 1px solid #e4e7ed;
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
}
.inspector-header {
  padding: 10px 14px;
  font-size: 13px;
  font-weight: 600;
  color: #303133;
  border-bottom: 1px solid #ebeef5;
  background: #f8fafc;
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.inspector-content {
  flex: 1;
  overflow-y: auto;
  padding: 12px 14px;
}
.section-title {
  font-size: 12px;
  font-weight: 700;
  color: #409eff;
  margin: 10px 0 10px;
  padding-left: 8px;
  border-left: 3px solid #409eff;
}
.inline-inputs {
  display: flex;
  gap: 6px;
  width: 100%;
}
.font-slider-row {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
}
.font-size-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin: -6px 0 8px;
}
.symbol-code-switch-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.font-split-note {
  margin-top: 3px;
  font-size: 11px;
  color: #d97706;
  line-height: 1.35;
}
.font-global-actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
}
.font-global-actions .el-button {
  flex: 1;
}
.font-popover-panel {
  padding: 2px;
}
.font-popover-header {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin-bottom: 8px;
  font-size: 12.5px;
  font-weight: 700;
  color: #0f172a;
}
.color-picker-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.quick-colors {
  display: flex;
  gap: 5px;
}
.color-swatch {
  width: 16px;
  height: 16px;
  border-radius: 4px;
  cursor: pointer;
  border: 1px solid rgba(0, 0, 0, 0.15);
}
.layer-btns {
  display: flex;
  gap: 6px;
  margin-top: 6px;
}
.help-tips {
  margin: 0;
  padding-left: 16px;
  font-size: 12px;
  color: #606266;
  line-height: 1.65;
}
.help-tips li {
  margin-bottom: 6px;
}
.raw-svg-host {
  display: block;
}
.raw-binding-card {
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  padding: 8px 10px;
  margin-bottom: 8px;
  background: #f8fafc;
  cursor: pointer;
  transition: all 0.15s;
}
.raw-binding-card.is-active {
  border-color: #409eff;
  background: #ecf5ff;
}
.raw-binding-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.raw-binding-id {
  font-family: monospace;
  font-size: 12px;
  font-weight: 700;
  color: #303133;
}
.telemetry-edit-row {
  display: flex;
  align-items: center;
  gap: 5px;
  margin-bottom: 6px;
}

/* 实时画布管道/潮流动态流动动画 (区分 AC 交流交变脉冲 / DC 直流脉冲 / 水流 / 信号) */
@keyframes scada-flow-forward {
  from { stroke-dashoffset: 24; }
  to { stroke-dashoffset: 0; }
}
@keyframes scada-flow-reverse {
  from { stroke-dashoffset: 0; }
  to { stroke-dashoffset: 24; }
}
@keyframes scada-flow-ac-forward {
  from { stroke-dashoffset: 23; }
  to { stroke-dashoffset: 0; }
}
@keyframes scada-flow-ac-reverse {
  from { stroke-dashoffset: 0; }
  to { stroke-dashoffset: 23; }
}
@keyframes scada-flow-dc-forward {
  from { stroke-dashoffset: 18; }
  to { stroke-dashoffset: 0; }
}
@keyframes scada-flow-dc-reverse {
  from { stroke-dashoffset: 0; }
  to { stroke-dashoffset: 18; }
}
@keyframes scada-flow-sig-forward {
  from { stroke-dashoffset: 16; }
  to { stroke-dashoffset: 0; }
}
@keyframes scada-flow-sig-reverse {
  from { stroke-dashoffset: 0; }
  to { stroke-dashoffset: 16; }
}
.scada-edge-flow-forward-slow { animation: scada-flow-forward 1.6s linear infinite; }
.scada-edge-flow-forward-normal { animation: scada-flow-forward 0.9s linear infinite; }
.scada-edge-flow-forward-fast { animation: scada-flow-forward 0.45s linear infinite; }
.scada-edge-flow-reverse-slow { animation: scada-flow-reverse 1.6s linear infinite; }
.scada-edge-flow-reverse-normal { animation: scada-flow-reverse 0.9s linear infinite; }
.scada-edge-flow-reverse-fast { animation: scada-flow-reverse 0.45s linear infinite; }
.scada-edge-flow-ac-forward-slow { animation: scada-flow-ac-forward 1.6s linear infinite; }
.scada-edge-flow-ac-forward-normal { animation: scada-flow-ac-forward 0.9s linear infinite; }
.scada-edge-flow-ac-forward-fast { animation: scada-flow-ac-forward 0.48s linear infinite; }
.scada-edge-flow-ac-reverse-slow { animation: scada-flow-ac-reverse 1.6s linear infinite; }
.scada-edge-flow-ac-reverse-normal { animation: scada-flow-ac-reverse 0.9s linear infinite; }
.scada-edge-flow-ac-reverse-fast { animation: scada-flow-ac-reverse 0.48s linear infinite; }
.scada-edge-flow-dc-forward-slow { animation: scada-flow-dc-forward 1.5s linear infinite; }
.scada-edge-flow-dc-forward-normal { animation: scada-flow-dc-forward 0.85s linear infinite; }
.scada-edge-flow-dc-forward-fast { animation: scada-flow-dc-forward 0.44s linear infinite; }
.scada-edge-flow-dc-reverse-slow { animation: scada-flow-dc-reverse 1.5s linear infinite; }
.scada-edge-flow-dc-reverse-normal { animation: scada-flow-dc-reverse 0.85s linear infinite; }
.scada-edge-flow-dc-reverse-fast { animation: scada-flow-dc-reverse 0.44s linear infinite; }
.scada-edge-flow-signal-forward-slow { animation: scada-flow-sig-forward 1.6s linear infinite; }
.scada-edge-flow-signal-forward-normal { animation: scada-flow-sig-forward 0.95s linear infinite; }
.scada-edge-flow-signal-forward-fast { animation: scada-flow-sig-forward 0.55s linear infinite; }
.scada-edge-flow-signal-reverse-slow { animation: scada-flow-sig-reverse 1.6s linear infinite; }
.scada-edge-flow-signal-reverse-normal { animation: scada-flow-sig-reverse 0.95s linear infinite; }
.scada-edge-flow-signal-reverse-fast { animation: scada-flow-sig-reverse 0.55s linear infinite; }

/* HMI 增强组件样式：告警脉冲按钮、左侧图元/图层切页、多选浮动工具栏、展示悬停栏 */
@keyframes toolbarAlarmGlow {
  0%, 100% { box-shadow: 0 0 0 0 rgba(239, 68, 68, 0.55); }
  50% { box-shadow: 0 0 0 5px rgba(239, 68, 68, 0); }
}

.alarm-btn-pulse {
  animation: toolbarAlarmGlow 1.3s infinite;
}

.stencil-tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  border-bottom: 1px solid #e4e7ed;
  background: #f8fafc;
}

.stencil-tab-btn {
  border: none;
  background: transparent;
  padding: 9px 8px;
  font-size: 12px;
  font-weight: 600;
  color: #64748b;
  cursor: pointer;
  border-bottom: 2px solid transparent;
  transition: all 0.15s;
}

.stencil-tab-btn.active {
  color: #0284c7;
  background: #ffffff;
  border-bottom-color: #0284c7;
}

.layer-panel-toolbar {
  padding: 8px 10px;
  border-bottom: 1px solid #f1f5f9;
  display: flex;
  gap: 6px;
}

.layer-panel-list {
  flex: 1;
  overflow-y: auto;
  padding: 6px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.layer-empty {
  text-align: center;
  color: #94a3b8;
  font-size: 12px;
  padding: 24px 0;
}

.layer-item {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 6px 8px;
  border-radius: 6px;
  border: 1px solid #e2e8f0;
  background: #ffffff;
  cursor: pointer;
  transition: all 0.15s;
}

.layer-item:hover {
  border-color: #93c5fd;
  background: #f0f9ff;
}

.layer-item.is-selected {
  border-color: #0284c7;
  background: #e0f2fe;
}

.layer-item.is-hidden-node {
  opacity: 0.52;
}

.layer-color-dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  flex-shrink: 0;
}

.layer-meta {
  flex: 1;
  min-width: 0;
}

.layer-name {
  font-size: 12px;
  font-weight: 600;
  color: #1e293b;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.layer-sub {
  font-size: 10px;
  color: #64748b;
  font-family: monospace;
}

.layer-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.layer-icon-btn {
  border: none;
  background: transparent;
  padding: 2px 4px;
  border-radius: 4px;
  cursor: pointer;
  font-size: 11px;
  color: #475569;
  line-height: 1;
}

.layer-icon-btn:hover {
  background: #e2e8f0;
  color: #0f172a;
}

.layer-icon-btn.is-active {
  background: #fef3c7;
}

.layer-icon-btn.is-muted {
  color: #94a3b8;
}

.scada-viewport.is-marquee {
  cursor: crosshair;
}

.multi-align-bar {
  position: absolute;
  top: 10px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 30;
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 5px 10px;
  background: rgba(255, 255, 255, 0.96);
  border: 1px solid #cbd5e1;
  border-radius: 8px;
  box-shadow: 0 6px 18px rgba(15, 23, 42, 0.12);
  white-space: nowrap;
}

.is-dark-mode .multi-align-bar {
  background: rgba(15, 23, 42, 0.92);
  border-color: #334155;
  box-shadow: 0 8px 22px rgba(0, 0, 0, 0.38);
}

.multi-count-pill {
  font-size: 11px;
  font-weight: 700;
  color: #0284c7;
  padding-right: 4px;
}

.is-dark-mode .multi-count-pill {
  color: #38bdf8;
}

.align-mini-btn {
  border: 1px solid #cbd5e1;
  background: #f8fafc;
  color: #334155;
  font-size: 11px;
  padding: 3px 7px;
  border-radius: 5px;
  cursor: pointer;
}

.is-dark-mode .align-mini-btn {
  border-color: #334155;
  background: #1e293b;
  color: #e2e8f0;
}

.align-mini-btn:hover:not(:disabled) {
  background: #0284c7;
  border-color: #0284c7;
  color: #ffffff;
}

.align-mini-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.align-mini-btn.is-danger {
  border-color: #fecaca;
  color: #dc2626;
}

.align-mini-btn.is-danger:hover {
  background: #dc2626;
  color: #ffffff;
}

.align-sep {
  width: 1px;
  height: 14px;
  background: #cbd5e1;
  margin: 0 2px;
}

.is-dark-mode .align-sep {
  background: #334155;
}

.showcase-hover-badge {
  position: absolute;
  top: 12px;
  left: 14px;
  z-index: 29;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 12px;
  background: rgba(255, 255, 255, 0.96);
  border: 1px solid #38bdf8;
  border-radius: 8px;
  color: #0f172a;
  font-size: 12px;
  pointer-events: none;
  box-shadow: 0 6px 18px rgba(15, 23, 42, 0.12);
}

.is-dark-mode .showcase-hover-badge {
  background: rgba(15, 23, 42, 0.9);
  color: #f8fafc;
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.35);
}

.hover-code {
  font-family: monospace;
  font-size: 11px;
  color: #64748b;
}

.hover-val {
  color: #16a34a;
  font-weight: 700;
}

.is-dark-mode .hover-val {
  color: #4ade80;
}

.hover-hint {
  font-size: 11px;
  color: #0284c7;
  border-left: 1px solid #cbd5e1;
  padding-left: 8px;
}

.is-dark-mode .hover-hint {
  color: #38bdf8;
  border-left-color: #334155;
}

.ctrl-head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.ctrl-code {
  font-family: monospace;
  font-size: 12px;
  color: #64748b;
}

.ctrl-mini-trend {
  margin-top: 8px;
}

.mini-trend-title {
  font-size: 12px;
  font-weight: 600;
  color: #334155;
  margin-bottom: 6px;
}

.pack-inspect-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.pack-header-card {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 14px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
}
.pack-title-main {
  font-size: 15px;
  font-weight: 700;
  color: #0f172a;
}
.pack-sub-meta {
  font-size: 12px;
  color: #64748b;
  margin-top: 2px;
}
.pack-selector-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding: 8px 10px;
  background: #f1f5f9;
  border-radius: 8px;
  font-size: 12px;
  color: #334155;
}
.sel-group {
  display: flex;
  align-items: center;
  gap: 4px;
}
.pack-kpi-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 8px;
}
.pack-kpi-item {
  padding: 8px 10px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.pack-kpi-item .k {
  font-size: 11px;
  color: #64748b;
}
.pack-kpi-item .v {
  font-size: 14px;
  color: #0f172a;
}
.cells-section-title {
  font-size: 12.5px;
  font-weight: 700;
  color: #1e293b;
}
.cells-matrix-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 6px;
}
.cell-tile {
  padding: 6px 4px;
  border-radius: 6px;
  border: 1px solid #cbd5e1;
  background: #f0fdf4;
  text-align: center;
  cursor: pointer;
  transition: all 0.15s ease;
}
.cell-tile.is-balancing {
  background: #f0f9ff;
  border-color: #7dd3fc;
}
.cell-tile.is-alarm {
  background: #fef2f2;
  border-color: #ef4444;
}
.cell-tile.is-active {
  box-shadow: 0 0 0 2px #0284c7;
  transform: translateY(-1px);
}
.cell-idx {
  font-size: 10px;
  font-weight: 700;
  color: #475569;
}
.cell-v {
  font-size: 11.5px;
  font-weight: 700;
  color: #0f172a;
}
.cell-t {
  font-size: 10px;
  color: #64748b;
}
.cell-detail-box {
  padding: 10px 12px;
  background: #f8fafc;
  border: 1px solid #cbd5e1;
  border-radius: 8px;
}
.cell-detail-hd {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12.5px;
  font-weight: 700;
  color: #0f172a;
  margin-bottom: 8px;
}
.cell-detail-row {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 6px;
  font-size: 12px;
  color: #334155;
}

/* ==================== 画布背景切换与背景底图裁剪工作台 ==================== */
.bg-preset-mini-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 6px;
  width: 100%;
}
.bg-preset-mini-item {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px 8px;
  border-radius: 6px;
  border: 1px solid #cbd5e1;
  background: #f8fafc;
  cursor: pointer;
  transition: all 0.15s ease;
}
.bg-preset-mini-item:hover {
  border-color: #38bdf8;
}
.bg-preset-mini-item.is-active {
  border-color: #0284c7;
  background: #e0f2fe;
  box-shadow: 0 0 0 1px rgba(2, 132, 199, 0.25);
}
.bg-preset-swatch {
  width: 18px;
  height: 18px;
  border-radius: 4px;
  border: 1px solid rgba(15, 23, 42, 0.18);
  flex-shrink: 0;
}
.bg-preset-name {
  font-size: 11.5px;
  color: #1e293b;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.bg-upload-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  width: 100%;
}
.bg-thumb-card {
  margin-top: 8px;
  width: 100%;
  height: 92px;
  border-radius: 8px;
  border: 1px solid #cbd5e1;
  overflow: hidden;
  position: relative;
  cursor: pointer;
  background: #0f172a;
}
.bg-thumb-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.bg-thumb-tip {
  position: absolute;
  inset: auto 0 0 0;
  background: rgba(15, 23, 42, 0.72);
  color: #f8fafc;
  font-size: 11px;
  text-align: center;
  padding: 3px 0;
}

.bg-crop-dialog-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.bg-dialog-section {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 12px 14px;
}
.bg-dialog-sec-hd {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}
.bg-dialog-sec-hd .sec-title {
  font-size: 13.5px;
  font-weight: 700;
  color: #0f172a;
}
.bg-dialog-inline-tools {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: #475569;
}
.bg-preset-dialog-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 10px;
}
.bg-preset-card {
  border: 1px solid #cbd5e1;
  border-radius: 8px;
  overflow: hidden;
  background: #ffffff;
  cursor: pointer;
  transition: all 0.16s ease;
}
.bg-preset-card:hover {
  border-color: #38bdf8;
  transform: translateY(-1px);
}
.bg-preset-card.is-active {
  border-color: #0284c7;
  box-shadow: 0 0 0 2px rgba(2, 132, 199, 0.25);
}
.bg-preset-card-preview {
  height: 44px;
  position: relative;
  border-bottom: 1px solid #e2e8f0;
}
.preset-theme-tag {
  position: absolute;
  right: 6px;
  bottom: 4px;
  font-size: 10px;
  padding: 1px 6px;
  border-radius: 10px;
  background: rgba(15, 23, 42, 0.65);
  color: #f8fafc;
}
.bg-preset-card-name {
  font-size: 12px;
  font-weight: 600;
  color: #1e293b;
  text-align: center;
  padding: 5px 4px;
}
.bg-crop-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.bg-crop-stage {
  position: relative;
  margin: 0 auto;
  border-radius: 8px;
  border: 1px dashed #94a3b8;
  background-color: #0f172a;
  background-image:
    linear-gradient(45deg, #1e293b 25%, transparent 25%),
    linear-gradient(-45deg, #1e293b 25%, transparent 25%),
    linear-gradient(45deg, transparent 75%, #1e293b 75%),
    linear-gradient(-45deg, transparent 75%, #1e293b 75%);
  background-size: 20px 20px;
  background-position: 0 0, 0 10px, 10px -10px, -10px 0;
  overflow: hidden;
  user-select: none;
}
.bg-crop-empty {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: #cbd5e1;
  cursor: pointer;
  gap: 8px;
  transition: background 0.15s ease;
}
.bg-crop-empty:hover {
  background: rgba(56, 189, 248, 0.08);
}
.bg-crop-empty .empty-icon {
  font-size: 42px;
  color: #38bdf8;
}
.bg-crop-empty .empty-main {
  font-size: 14px;
  font-weight: 700;
  color: #f1f5f9;
}
.bg-crop-empty .empty-sub {
  font-size: 12px;
  color: #94a3b8;
}
.bg-crop-img-wrap {
  position: absolute;
  user-select: none;
}
.bg-crop-source-img {
  width: 100%;
  height: 100%;
  display: block;
  pointer-events: none;
}
.crop-mask {
  position: absolute;
  background: rgba(2, 6, 23, 0.62);
  pointer-events: none;
}
.bg-crop-box {
  position: absolute;
  border: 2px solid #38bdf8;
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.35);
  cursor: move;
  box-sizing: border-box;
}
.crop-grid-h,
.crop-grid-v {
  position: absolute;
  pointer-events: none;
}
.crop-grid-h {
  left: 0;
  right: 0;
  border-top: 1px dashed rgba(255, 255, 255, 0.55);
}
.crop-grid-h1 {
  top: 33.33%;
}
.crop-grid-h2 {
  top: 66.66%;
}
.crop-grid-v {
  top: 0;
  bottom: 0;
  border-left: 1px dashed rgba(255, 255, 255, 0.55);
}
.crop-grid-v1 {
  left: 33.33%;
}
.crop-grid-v2 {
  left: 66.66%;
}
.crop-size-badge {
  position: absolute;
  left: 6px;
  top: 6px;
  background: rgba(15, 23, 42, 0.82);
  color: #38bdf8;
  border: 1px solid rgba(56, 189, 248, 0.45);
  border-radius: 4px;
  padding: 1px 6px;
  font-size: 11px;
  font-weight: 700;
  pointer-events: none;
}
.crop-handle {
  position: absolute;
  width: 10px;
  height: 10px;
  background: #ffffff;
  border: 2px solid #0284c7;
  border-radius: 2px;
  box-sizing: border-box;
}
.crop-handle.handle-nw {
  left: -5px;
  top: -5px;
  cursor: nwse-resize;
}
.crop-handle.handle-n {
  left: calc(50% - 5px);
  top: -5px;
  cursor: ns-resize;
}
.crop-handle.handle-ne {
  right: -5px;
  top: -5px;
  cursor: nesw-resize;
}
.crop-handle.handle-e {
  right: -5px;
  top: calc(50% - 5px);
  cursor: ew-resize;
}
.crop-handle.handle-se {
  right: -5px;
  bottom: -5px;
  cursor: nwse-resize;
}
.crop-handle.handle-s {
  left: calc(50% - 5px);
  bottom: -5px;
  cursor: ns-resize;
}
.crop-handle.handle-sw {
  left: -5px;
  bottom: -5px;
  cursor: nesw-resize;
}
.crop-handle.handle-w {
  left: -5px;
  top: calc(50% - 5px);
  cursor: ew-resize;
}
.bg-crop-params-bar {
  margin-top: 10px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}
.bg-crop-params-bar .param-item {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #334155;
}
.bg-crop-params-bar .param-lbl {
  font-weight: 600;
}
.bg-crop-params-bar .param-val {
  min-width: 38px;
  font-weight: 700;
  color: #0284c7;
}
.bg-crop-dialog-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  width: 100%;
}

/* ==================== 移动端 / 平板端 SCADA 响应式适配 ==================== */
.scada-body {
  position: relative;
}
.scada-mobile-backdrop {
  position: absolute;
  inset: 0;
  z-index: 40;
  background: rgba(15, 23, 42, 0.48);
  backdrop-filter: blur(1px);
}
.mobile-panel-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
  font-size: 13px;
  font-weight: 700;
  color: #0f172a;
  background: #f1f5f9;
  border-bottom: 1px solid #e2e8f0;
  flex-shrink: 0;
}
.scada-stencil.is-mobile-drawer,
.scada-inspector.is-mobile-drawer {
  position: absolute;
  top: 0;
  bottom: 0;
  z-index: 45;
  box-shadow: 0 12px 32px rgba(15, 23, 42, 0.24);
  transition: transform 0.22s ease;
}
.scada-stencil.is-mobile-drawer {
  left: 0;
  width: min(82vw, 290px);
  transform: translateX(-105%);
}
.scada-stencil.is-mobile-drawer.is-mobile-open {
  transform: translateX(0);
}
.scada-inspector.is-mobile-drawer {
  right: 0;
  width: min(86vw, 320px);
  transform: translateX(105%);
}
.scada-inspector.is-mobile-drawer.is-mobile-open {
  transform: translateX(0);
}

@media (max-width: 992px) {
  .scada-workspace {
    height: calc(100vh - 118px);
    height: calc(100dvh - 118px);
  }
  .scada-workspace.is-fullscreen {
    height: 100vh;
    height: 100dvh;
  }
  .scada-toolbar {
    flex-wrap: nowrap;
    overflow-x: auto;
    overflow-y: hidden;
    -webkit-overflow-scrolling: touch;
    justify-content: flex-start;
    padding: 6px 8px;
    gap: 8px;
  }
  .toolbar-left,
  .toolbar-center,
  .toolbar-right {
    flex-shrink: 0;
  }
  .toolbar-left .el-select {
    width: 165px !important;
  }
  .scada-sim-bar {
    padding: 6px 10px;
    gap: 6px 10px;
  }
  .sim-bar-slider {
    min-width: 120px;
  }
}

@media (max-width: 640px) {
  .bg-preset-dialog-grid {
    grid-template-columns: repeat(2, 1fr);
  }
  .cells-matrix-grid {
    grid-template-columns: repeat(3, 1fr);
  }
  .bg-crop-dialog-footer {
    flex-wrap: wrap;
    gap: 8px;
  }
  .sim-bar-right {
    width: 100%;
    justify-content: flex-end;
  }
}
</style>
