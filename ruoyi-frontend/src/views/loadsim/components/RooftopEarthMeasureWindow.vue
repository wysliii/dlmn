<template>
  <div class="earth-measure-root">
    <!-- 全屏/最大化模式浅色遮罩 -->
    <div
      v-if="visible && isMaximized && !isMinimized"
      class="earth-maximize-backdrop"
      @click="isMaximized = false"
    ></div>

    <!-- 最小化悬浮胶囊（保留当前地图视角与测量标注不丢失） -->
    <div
      v-if="visible && isMinimized"
      class="earth-minimized-dock"
      @click="isMinimized = false"
    >
      <span class="dock-dot"></span>
      <span class="dock-title">谷歌地球测量</span>
      <span v-if="measuredSummaryBadge" class="dock-badge">{{ measuredSummaryBadge }}</span>
      <button type="button" class="dock-expand-btn" @click.stop="isMinimized = false">展开</button>
      <button type="button" class="dock-close-btn" title="关闭测量窗口" aria-label="关闭测量窗口" @click.stop="closeWindow">
        <el-icon :size="14"><Close /></el-icon>
      </button>
    </div>

    <!-- 内部可拖拽、可缩放、可最大化悬浮窗口 -->
    <div
      v-if="visible && !isMinimized"
      ref="windowRef"
      :class="[
        'earth-window',
        {
          'is-maximized': isMaximized || isMobileViewport,
          'is-dragging': isDraggingWindow || isResizingWindow
        }
      ]"
      :style="windowStyle"
      role="dialog"
      aria-label="谷歌地球屋顶放大测量内部窗口"
    >
      <!-- 1. 窗口标题栏（可拖拽 / 双击最大化） -->
      <div
        class="earth-win-header"
        @pointerdown="startWindowDrag"
        @dblclick="toggleMaximize"
      >
        <div class="win-title-group">
          <span class="earth-globe-badge" title="谷歌地球同源卫星测绘">
            <el-icon :size="15"><Location /></el-icon>
          </span>
          <span class="win-title-text">谷歌地球 · 屋顶放大测量窗口</span>
          <el-tag size="small" type="success" effect="dark">
            {{ activeBuildingName || '当前屋面' }}
          </el-tag>
          <el-tag size="small" type="info" effect="plain" class="hide-on-xs">
            {{ currentSource.crs }} · Z{{ zoom.toFixed(1) }}
          </el-tag>
        </div>

        <div class="win-header-actions" @pointerdown.stop>
          <button
            type="button"
            class="win-ext-btn"
            @click="openExternalGoogleEarth"
          >
            <el-icon :size="13"><TopRight /></el-icon>
            <span class="btn-label">外部打开谷歌地球</span>
          </button>
          <button
            v-if="!isMobileViewport"
            type="button"
            class="win-ctrl-btn"
            title="最小化（保留当前位置与测量）"
            aria-label="最小化测量窗口"
            @click="isMinimized = true"
          >
            <el-icon :size="15"><Minus /></el-icon>
          </button>
          <button
            v-if="!isMobileViewport"
            type="button"
            class="win-ctrl-btn"
            :title="isMaximized ? '还原窗口大小' : '放大全屏测量'"
            aria-label="放大或还原测量窗口"
            @click="toggleMaximize"
          >
            <el-icon :size="15"><FullScreen /></el-icon>
          </button>
          <button
            type="button"
            class="win-ctrl-btn is-close"
            title="关闭测量窗口"
            aria-label="关闭测量窗口"
            @click="closeWindow"
          >
            <el-icon :size="16"><Close /></el-icon>
          </button>
        </div>
      </div>

      <!-- 2. 搜索定位 + 底图切换 + 测量工具栏 -->
      <div class="earth-toolbar">
        <div class="toolbar-row">
          <!-- 地名/坐标/谷歌地球链接搜索 -->
          <div class="earth-search-box">
            <el-input
              v-model="searchQuery"
              size="small"
              clearable
              placeholder="搜地名/项目地址，或粘贴坐标(116.4,39.9) / 谷歌地球链接"
              @keyup.enter="handleSearch"
              @clear="clearSearch"
            >
              <template #prefix>
                <el-icon><Search /></el-icon>
              </template>
            </el-input>
            <el-button
              size="small"
              type="primary"
              :loading="searching"
              @click="handleSearch"
            >
              定位
            </el-button>

            <!-- 搜索下拉结果 -->
            <div v-if="searchDropdownOpen" class="earth-search-dropdown">
              <div class="dropdown-head">
                <span>{{ searchError ? '定位提示' : `匹配位置 (${searchResults.length})` }}</span>
                <el-button link size="small" @click="searchDropdownOpen = false">收起</el-button>
              </div>
              <div v-if="searchError" class="dropdown-error">{{ searchError }}</div>
              <ul v-else class="dropdown-list">
                <li
                  v-for="item in searchResults"
                  :key="item.id"
                  class="dropdown-item"
                  @click="selectSearchResult(item)"
                >
                  <div class="item-name">{{ item.name }}</div>
                  <div v-if="item.address" class="item-sub">{{ item.address }}</div>
                </li>
              </ul>
            </div>
          </div>

          <!-- 代表城市快捷跳转 & 项目坐标回位 -->
          <el-select
            v-model="selectedPresetKey"
            size="small"
            clearable
            filterable
            placeholder="城市预设"
            style="width: 118px"
            @change="handleCityPresetChange"
          >
            <el-option
              v-for="c in EARTH_CITY_PRESETS"
              :key="c.key"
              :label="c.city"
              :value="c.key"
            />
          </el-select>

          <el-button
            v-if="hasInitialProjectCoord"
            size="small"
            plain
            title="回到当前项目绑定坐标"
            @click="flyToInitialProjectCoord"
          >
            <el-icon><LocationFilled /></el-icon> 项目位置
          </el-button>

          <!-- 底图切换 -->
          <el-radio-group v-model="sourceId" size="small" @change="handleSourceChange">
            <el-radio-button
              v-for="src in EARTH_TILE_SOURCES"
              :key="src.id"
              :label="src.id"
            >
              {{ src.name }}
            </el-radio-button>
          </el-radio-group>

          <el-checkbox
            v-if="currentSource.overlayUrlTemplate"
            v-model="showAmapOverlay"
            size="small"
          >
            路网标注
          </el-checkbox>
        </div>

        <!-- 测量模式与操作提示条 -->
        <div class="toolbar-row measure-mode-row">
          <div class="mode-left">
            <span class="mode-label">测量工具：</span>
            <el-radio-group v-model="measureMode" size="small" @change="handleMeasureModeChange">
              <el-radio-button label="area">多边形框选面积（精准排布）</el-radio-button>
              <el-radio-button label="rect">矩形测长宽 (L×W)</el-radio-button>
              <el-radio-button label="distance">折线测距</el-radio-button>
              <el-radio-button label="pan">仅浏览拖拽</el-radio-button>
            </el-radio-group>
          </div>
          <div class="mode-hint">
            <el-tag size="small" :type="stepHintTagType" effect="plain">
              {{ stepHintText }}
            </el-tag>
          </div>
        </div>
      </div>

      <!-- 3. 卫星瓦片 + SVG 交互测量画布 -->
      <div
        ref="mapViewportRef"
        :class="['earth-map-viewport', { 'is-measure-cursor': measureMode !== 'pan' && !isMapDragging }]"
        @wheel.prevent="handleMapWheel"
        @pointerdown="handleMapPointerDown"
        @pointermove="handleMapPointerMove"
        @pointerup="handleMapPointerUp"
        @pointercancel="handleMapPointerCancel"
        @dblclick.prevent="handleMapDoubleClick"
        @contextmenu.prevent="handleMapRightClick"
      >
        <!-- 底层低倍兜底瓦片（防缩放白屏闪烁） -->
        <div class="tile-layer tile-layer-fallback" aria-hidden="true">
          <img
            v-for="tile in tileResult.fallbackTiles"
            :key="`fb-${tile.key}`"
            :src="appendRetryNonce(tile.url)"
            class="map-tile"
            :style="tileImgStyle(tile)"
            referrerpolicy="no-referrer"
            draggable="false"
            alt=""
          />
        </div>

        <!-- 主分辨率卫星瓦片层 -->
        <div class="tile-layer tile-layer-main" aria-hidden="true">
          <img
            v-for="tile in tileResult.tiles"
            :key="tile.key"
            :src="appendRetryNonce(tile.url)"
            class="map-tile"
            :style="tileImgStyle(tile)"
            referrerpolicy="no-referrer"
            draggable="false"
            alt=""
            @load="onTileLoad(tile.key)"
            @error="onTileError(tile.key)"
          />
          <!-- 可选高德路网标注叠加层 -->
          <img
            v-for="tile in overlayTiles"
            :key="`ov-${tile.key}`"
            :src="appendRetryNonce(tile.overlayUrl)"
            class="map-tile map-tile-overlay"
            :style="tileImgStyle(tile)"
            referrerpolicy="no-referrer"
            draggable="false"
            alt=""
          />
        </div>

        <!-- SVG 实时测量标注与拖拽顶点层 -->
        <svg
          v-if="viewportW > 0 && viewportH > 0"
          class="measure-svg-layer"
          :width="viewportW"
          :height="viewportH"
          :viewBox="`0 0 ${viewportW} ${viewportH}`"
        >
          <!-- 当前位置高德蓝点（呼吸波纹） -->
          <g
            v-if="userLocationScreenPoint"
            :transform="`translate(${userLocationScreenPoint.x}, ${userLocationScreenPoint.y})`"
            pointer-events="none"
          >
            <circle class="earth-user-loc-pulse" cx="0" cy="0" r="14" fill="rgba(22, 119, 255, 0.28)" />
            <circle cx="0" cy="0" r="7" fill="#1677ff" stroke="#ffffff" stroke-width="2.5" />
          </g>

          <!-- 搜索定位/项目定位高德水滴图钉 -->
          <g
            v-if="pinnedScreenPoint"
            :transform="`translate(${pinnedScreenPoint.x}, ${pinnedScreenPoint.y})`"
            pointer-events="none"
          >
            <ellipse cx="0" cy="0" rx="5.5" ry="2.2" fill="rgba(15, 23, 42, 0.34)" />
            <path
              d="M0 -1.5C-4.8 -7.8 -11 -14.8 -11 -21.5C-11 -27.58 -6.08 -32.5 0 -32.5C6.08 -32.5 11 -27.58 11 -21.5C11 -14.8 4.8 -7.8 0 -1.5Z"
              fill="#ef4444"
              stroke="#ffffff"
              stroke-width="2"
              stroke-linejoin="round"
            />
            <circle cx="0" cy="-21.8" r="4.2" fill="#ffffff" />
            <g v-if="pinnedLocation.label" transform="translate(0, -37)">
              <rect
                :x="-Math.min(130, pinnedLocation.label.length * 6.5 + 12) / 2"
                y="-14"
                :width="Math.min(130, pinnedLocation.label.length * 6.5 + 12)"
                height="20"
                rx="4"
                fill="rgba(15, 23, 42, 0.82)"
              />
              <text
                x="0"
                y="-1"
                text-anchor="middle"
                fill="#f8fafc"
                font-size="11"
                font-weight="600"
              >
                {{ pinnedLocation.label.slice(0, 14) }}
              </text>
            </g>
          </g>

          <!-- 模式 A：矩形测长宽 (L × W) -->
          <template v-if="measureMode === 'rect'">
            <!-- 已完成或第3步实时预览矩形 -->
            <template v-if="activeRectGeometry">
              <polygon
                :points="activeRectScreenPolygon"
                :fill="rectCompleted ? 'rgba(37, 99, 235, 0.22)' : 'rgba(59, 130, 246, 0.16)'"
                stroke="#60a5fa"
                stroke-width="2"
                :stroke-dasharray="rectCompleted ? undefined : '6 4'"
              />
              <!-- 高亮东西向边 (L) 与南北向边 (W) -->
              <line
                v-if="rectEdgeLines.ew"
                :x1="rectEdgeLines.ew.x1"
                :y1="rectEdgeLines.ew.y1"
                :x2="rectEdgeLines.ew.x2"
                :y2="rectEdgeLines.ew.y2"
                stroke="#34d399"
                stroke-width="3.2"
              />
              <line
                v-if="rectEdgeLines.ns"
                :x1="rectEdgeLines.ns.x1"
                :y1="rectEdgeLines.ns.y1"
                :x2="rectEdgeLines.ns.x2"
                :y2="rectEdgeLines.ns.y2"
                stroke="#fbbf24"
                stroke-width="3.2"
              />
              <!-- 长宽标签胶囊 -->
              <g
                v-if="rectLabels.ew"
                :transform="`translate(${rectLabels.ew.x}, ${rectLabels.ew.y})`"
                pointer-events="none"
              >
                <rect x="-54" y="-11" width="108" height="22" rx="11" fill="rgba(6, 78, 59, 0.9)" stroke="#34d399" stroke-width="1" />
                <text x="0" y="4" text-anchor="middle" fill="#ecfdf5" font-size="11.5" font-weight="700">
                  {{ rectLabels.ew.text }}
                </text>
              </g>
              <g
                v-if="rectLabels.ns"
                :transform="`translate(${rectLabels.ns.x}, ${rectLabels.ns.y})`"
                pointer-events="none"
              >
                <rect x="-54" y="-11" width="108" height="22" rx="11" fill="rgba(120, 53, 15, 0.9)" stroke="#fbbf24" stroke-width="1" />
                <text x="0" y="4" text-anchor="middle" fill="#fffbeb" font-size="11.5" font-weight="700">
                  {{ rectLabels.ns.text }}
                </text>
              </g>
              <!-- 中心面积标签 -->
              <g
                v-if="rectLabels.center"
                :transform="`translate(${rectLabels.center.x}, ${rectLabels.center.y})`"
                pointer-events="none"
              >
                <rect x="-52" y="-12" width="104" height="24" rx="5" fill="rgba(15, 23, 42, 0.82)" stroke="#60a5fa" stroke-width="1" />
                <text x="0" y="4" text-anchor="middle" fill="#ffffff" font-size="12" font-weight="700">
                  {{ rectLabels.center.text }}
                </text>
              </g>
            </template>

            <!-- 第 1 点到光标之间的橡皮筋预览 -->
            <template v-else-if="rectPoints.length === 1 && hoverScreenPt">
              <line
                :x1="rectScreenPoints[0].x"
                :y1="rectScreenPoints[0].y"
                :x2="hoverScreenPt.x"
                :y2="hoverScreenPt.y"
                stroke="#34d399"
                stroke-width="2.5"
                stroke-dasharray="6 4"
              />
              <g
                v-if="rectFirstEdgePreview"
                :transform="`translate(${(rectScreenPoints[0].x + hoverScreenPt.x) / 2}, ${(rectScreenPoints[0].y + hoverScreenPt.y) / 2})`"
                pointer-events="none"
              >
                <rect x="-42" y="-11" width="84" height="22" rx="11" fill="rgba(15, 23, 42, 0.85)" stroke="#34d399" stroke-width="1" />
                <text x="0" y="4" text-anchor="middle" fill="#ecfdf5" font-size="11.5" font-weight="700">
                  {{ formatDistance(rectFirstEdgePreview.distanceM) }}
                </text>
              </g>
            </template>

            <!-- 控制点手柄（支持完成测量后拖拽微调角点） -->
            <g
              v-for="(sp, idx) in rectScreenPoints"
              :key="`rect-pt-${idx}`"
              :transform="`translate(${sp.x}, ${sp.y})`"
              class="svg-vertex-handle"
              @pointerdown.stop="startVertexDrag('rect', idx, $event)"
            >
              <circle cx="0" cy="0" r="10" fill="rgba(255,255,255,0.18)" />
              <circle cx="0" cy="0" r="5.5" fill="#ffffff" stroke="#1d4ed8" stroke-width="2.5" />
            </g>
          </template>

          <!-- 模式 B：折线测距 -->
          <template v-else-if="measureMode === 'distance'">
            <polyline
              v-if="lineScreenPoints.length >= 2"
              :points="toSvgPointsString(lineScreenPoints)"
              fill="none"
              stroke="#38bdf8"
              stroke-width="3"
              stroke-linecap="round"
              stroke-linejoin="round"
            />
            <line
              v-if="!lineCompleted && lineScreenPoints.length >= 1 && hoverScreenPt"
              :x1="lineScreenPoints[lineScreenPoints.length - 1].x"
              :y1="lineScreenPoints[lineScreenPoints.length - 1].y"
              :x2="hoverScreenPt.x"
              :y2="hoverScreenPt.y"
              stroke="#38bdf8"
              stroke-width="2.2"
              stroke-dasharray="6 4"
            />
            <!-- 各线段长度标签 -->
            <g
              v-for="(seg, idx) in lineSegmentLabels"
              :key="`lseg-${idx}`"
              :transform="`translate(${seg.x}, ${seg.y})`"
              pointer-events="none"
            >
              <rect x="-38" y="-10" width="76" height="20" rx="10" fill="rgba(15, 23, 42, 0.85)" stroke="#38bdf8" stroke-width="1" />
              <text x="0" y="4" text-anchor="middle" fill="#e0f2fe" font-size="11" font-weight="700">
                {{ seg.text }}
              </text>
            </g>
            <g
              v-for="(sp, idx) in lineScreenPoints"
              :key="`line-pt-${idx}`"
              :transform="`translate(${sp.x}, ${sp.y})`"
              class="svg-vertex-handle"
              @pointerdown.stop="startVertexDrag('distance', idx, $event)"
            >
              <circle cx="0" cy="0" r="10" fill="rgba(255,255,255,0.18)" />
              <circle cx="0" cy="0" r="5" fill="#ffffff" stroke="#0284c7" stroke-width="2.5" />
            </g>
          </template>

          <!-- 模式 C：多边形测面积 -->
          <template v-else-if="measureMode === 'area'">
            <polygon
              v-if="areaPreviewScreenPoints.length >= 3"
              :points="toSvgPointsString(areaPreviewScreenPoints)"
              fill="rgba(16, 185, 129, 0.22)"
              stroke="#10b981"
              stroke-width="2.5"
              :stroke-dasharray="areaCompleted ? undefined : '6 4'"
            />
            <polyline
              v-else-if="areaPreviewScreenPoints.length === 2"
              :points="toSvgPointsString(areaPreviewScreenPoints)"
              fill="none"
              stroke="#10b981"
              stroke-width="2.5"
              stroke-dasharray="6 4"
            />
            <g
              v-if="areaCentroidLabel"
              :transform="`translate(${areaCentroidLabel.x}, ${areaCentroidLabel.y})`"
              pointer-events="none"
            >
              <rect x="-62" y="-14" width="124" height="28" rx="6" fill="rgba(6, 78, 59, 0.9)" stroke="#34d399" stroke-width="1" />
              <text x="0" y="4" text-anchor="middle" fill="#ecfdf5" font-size="12" font-weight="700">
                {{ areaCentroidLabel.text }}
              </text>
            </g>
            <g
              v-for="(sp, idx) in areaScreenPoints"
              :key="`area-pt-${idx}`"
              :transform="`translate(${sp.x}, ${sp.y})`"
              class="svg-vertex-handle"
              @pointerdown.stop="startVertexDrag('area', idx, $event)"
            >
              <circle cx="0" cy="0" r="10" fill="rgba(255,255,255,0.18)" />
              <circle cx="0" cy="0" r="5" fill="#ffffff" stroke="#059669" stroke-width="2.5" />
            </g>
          </template>
        </svg>

        <!-- Google 卫星图不可达自动诊断提示条 -->
        <div
          v-if="showTileNetworkWarning"
          class="tile-warning-banner"
          @pointerdown.stop
        >
          <el-icon color="#fbbf24"><WarningFilled /></el-icon>
          <span>
            当前网络暂时无法加载 Google 卫星瓦片（可能需代理）。可切换免代理高清底图继续测量：
          </span>
          <el-button size="small" type="primary" @click="switchSource('esri_sat')">
            切至 Esri 高清卫星
          </el-button>
          <el-button size="small" type="success" @click="switchSource('amap_sat')">
            切至高德卫星
          </el-button>
          <el-button size="small" plain @click="retryCurrentTiles">重试</el-button>
        </div>

        <!-- 右侧谷歌地球风格悬浮缩放控制条与指北针 -->
        <div class="earth-zoom-controls" @pointerdown.stop>
          <div class="compass-pill" title="正北朝上（0°）">
            <span class="compass-n">N</span>
          </div>
          <div class="zoom-stack">
            <button
              type="button"
              class="zoom-btn"
              title="放大一级"
              :disabled="zoom >= currentSource.maxZoom"
              @click="stepZoom(1)"
            >
              <el-icon><ZoomIn /></el-icon>
            </button>
            <div class="zoom-level-pill" :title="zoom > currentSource.maxNativeZoom ? '数字超清放大模式' : '当前缩放级别'">
              Z{{ zoom.toFixed(1) }}
            </div>
            <button
              type="button"
              class="zoom-btn"
              title="缩小一级"
              :disabled="zoom <= currentSource.minZoom"
              @click="stepZoom(-1)"
            >
              <el-icon><ZoomOut /></el-icon>
            </button>
          </div>
          <button
            type="button"
            class="roof-zoom-btn"
            title="一键放大到屋顶精测视角 (Z20)"
            @click="zoomToRoofInspect"
          >
            屋顶 Z20
          </button>
          <AmapLocateButton
            theme="dark"
            size="sm"
            :loading="locatingUser"
            :located="Boolean(userLocation)"
            title="查看当前位置"
            @click="handleLocateCurrentPosition"
          />
        </div>

        <!-- 左下角谷歌地球风格比例尺、经纬度与分辨率 HUD -->
        <div class="earth-hud-bottom-left" @pointerdown.stop>
          <div class="scale-bar-wrap">
            <span class="scale-label">{{ scaleBar.label }}</span>
            <div class="scale-line" :style="{ width: `${scaleBar.widthPx}px` }"></div>
          </div>
          <div class="coord-hud">
            <span>
              {{ (hoverCoord?.lat ?? centerLat).toFixed(6) }}°N,
              {{ (hoverCoord?.lng ?? centerLng).toFixed(6) }}°E
            </span>
            <span class="hud-sep">|</span>
            <span>分辨率 {{ currentResolutionText }}</span>
            <span v-if="zoom > currentSource.maxNativeZoom" class="hud-overzoom">超清放大</span>
          </div>
        </div>
      </div>

      <!-- 4. 底部测量结果与屋顶参数回填栏 -->
      <div class="earth-win-footer">
        <div class="measure-readout">
          <template v-if="measureMode === 'rect' && activeRectGeometry">
            <span class="readout-chip is-ew">
              东西长度 L：<b>{{ effectiveRectDimensions.roofLengthEw.toFixed(2) }} m</b>
            </span>
            <span class="readout-chip is-ns">
              南北宽度 W：<b>{{ effectiveRectDimensions.roofWidthNs.toFixed(2) }} m</b>
            </span>
            <span class="readout-chip">
              屋面面积：<b>{{ formatArea(activeRectGeometry.areaM2) }}</b>
            </span>
            <span v-if="Math.abs(activeRectGeometry.rotationFromEwDeg) > 0.5" class="readout-sub">
              偏角 {{ activeRectGeometry.rotationFromEwDeg }}°
            </span>
          </template>

          <template v-else-if="measureMode === 'distance' && lineMetrics.totalLengthM > 0">
            <span class="readout-chip is-ew">
              总距离：<b>{{ lineMetrics.totalLengthM.toFixed(2) }} m</b>
            </span>
            <span v-if="linePoints.length >= 2" class="readout-sub">
              （{{ lineMetrics.segments.length }} 段 · 东西跨度 {{ lineMetrics.ewSpanM.toFixed(2) }} m · 南北跨度 {{ lineMetrics.nsSpanM.toFixed(2) }} m）
            </span>
          </template>

          <template v-else-if="measureMode === 'area' && areaMetrics.areaM2 > 0">
            <span class="readout-chip is-ew">
              框选面积：<b>{{ formatArea(areaMetrics.areaM2) }}</b>
            </span>
            <span class="readout-chip">
              周长：<b>{{ areaMetrics.perimeterM.toFixed(2) }} m</b>
            </span>
            <span class="readout-chip is-ns">
              顶点数：<b>{{ areaPoints.length }}</b>
            </span>
            <span class="readout-sub">
              外包跨度：{{ areaMetrics.ewSpanM.toFixed(2) }} × {{ areaMetrics.nsSpanM.toFixed(2) }} m
            </span>
          </template>

          <template v-else>
            <span class="readout-empty">
              提示：滚轮可放大至屋顶级别，左键拖拽平移地图，点击屋顶角点即可测出长宽（m）并一键回填。
            </span>
          </template>
        </div>

        <div class="footer-actions">
          <el-button
            v-if="measureMode === 'rect' && rectCompleted"
            size="small"
            plain
            @click="swapRectLw = !swapRectLw"
          >
            <el-icon><Switch /></el-icon> 交换长宽 L/W
          </el-button>

          <el-button
            v-if="canCompleteActivePolylineOrPolygon"
            size="small"
            type="success"
            plain
            @click="completeActiveShape"
          >
            <el-icon><Check /></el-icon> 完成绘制
          </el-button>

          <el-button
            size="small"
            plain
            :disabled="!canUndoMeasure"
            @click="undoLastPoint"
          >
            <el-icon><RefreshLeft /></el-icon> 撤销
          </el-button>

          <el-button
            size="small"
            plain
            :disabled="!hasAnyMeasurePoints"
            @click="clearMeasurements"
          >
            <el-icon><Delete /></el-icon> 清空
          </el-button>

          <!-- 回填操作 -->
          <template v-if="canEdit">
            <template v-if="measureMode === 'distance' && lineMetrics.totalLengthM > 0">
              <el-button
                size="small"
                type="primary"
                plain
                @click="applySingleDistance('ew')"
              >
                填入东西长 L
              </el-button>
              <el-button
                size="small"
                type="warning"
                plain
                @click="applySingleDistance('ns')"
              >
                填入南北宽 W
              </el-button>
            </template>

            <template v-if="applicableRectPair">
              <el-button
                size="small"
                type="primary"
                @click="emitApplyDimensions"
              >
                <template v-if="applicableRectPair.mode === 'polygon'">
                  按框选多边形精准排布 ({{ applicableRectPair.areaM2.toFixed(1) }} m²)
                </template>
                <template v-else>
                  应用至当前楼栋 ({{ applicableRectPair.roofLengthEw.toFixed(2) }}×{{ applicableRectPair.roofWidthNs.toFixed(2) }}m)
                </template>
              </el-button>
              <el-button
                size="small"
                type="success"
                plain
                @click="emitAddBuildingDimensions"
              >
                <el-icon><Plus /></el-icon>
                {{ applicableRectPair.mode === 'polygon' ? '以此多边形新增楼栋' : '以测量尺寸新增楼栋' }}
              </el-button>
            </template>
          </template>
        </div>
      </div>

      <!-- 右下角窗口尺寸调整手柄 -->
      <div
        v-if="!isMaximized && !isMobileViewport"
        class="earth-win-resize-handle"
        title="拖拽调整窗口大小"
        @pointerdown.stop="startWindowResize"
      ></div>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  Check,
  Close,
  Delete,
  FullScreen,
  Location,
  LocationFilled,
  Minus,
  Plus,
  RefreshLeft,
  Search,
  Switch,
  TopRight,
  WarningFilled,
  ZoomIn,
  ZoomOut
} from '@element-plus/icons-vue'
import AmapLocateButton from '@/components/map/AmapLocateButton.vue'
import { useMapConfigStore } from '@/store/mapConfigStore'
import { DEFAULT_AMAP_PLUGINS, ensureAmapPlugins, loadAmapSdk } from '@/utils/amapLoader'
import { gcj02ToWgs84Exact } from '@/utils/coordTransform'
import { normalizeAmapPoiList } from '@/utils/amapSearchUtils'
import { locateCurrentPosition } from '@/utils/mapGeolocation'
import {
  EARTH_CITY_PRESETS,
  EARTH_TILE_SOURCES,
  buildGoogleEarthWebUrl,
  buildOrientedRoofRect,
  clampLat,
  computePolygonMetrics,
  computePolylineMetrics,
  computeScaleBar,
  computeSegmentMetrics,
  computeVisibleTiles,
  computeZoomedCenter,
  formatArea,
  formatDistance,
  getEarthTileSource,
  metersPerPixelAtLat,
  normalizeLng,
  parseEarthLocationInput,
  polygonWgs84ToLocalCadMeters,
  screenPxToWgs84,
  wgs84ToScreenPx
} from '@/utils/earthMeasureUtils'

const props = defineProps({
  visible: { type: Boolean, default: false },
  initialLat: { type: Number, default: 39.9042 },
  initialLon: { type: Number, default: 116.4074 },
  initialZoom: { type: Number, default: 18 },
  initialSourceId: { type: String, default: 'google_sat' },
  initialPolygonGeo: { type: Array, default: () => [] },
  initialMeasureMode: { type: String, default: 'area' },
  projectName: { type: String, default: '' },
  regionName: { type: String, default: '' },
  activeBuildingName: { type: String, default: '' },
  canEdit: { type: Boolean, default: true }
})

const emit = defineEmits([
  'update:visible',
  'apply-dimensions',
  'add-building-dimensions',
  'view-change'
])

const mapConfigStore = useMapConfigStore()

// ==================== 窗口状态（位置、大小、最大化、最小化） ====================
const windowRef = ref(null)
const mapViewportRef = ref(null)
const isMaximized = ref(false)
const isMinimized = ref(false)
const isDraggingWindow = ref(false)
const isResizingWindow = ref(false)
const winX = ref(60)
const winY = ref(40)
const winW = ref(940)
const winH = ref(640)
const screenWidth = ref(typeof window !== 'undefined' ? window.innerWidth : 1280)
const screenHeight = ref(typeof window !== 'undefined' ? window.innerHeight : 800)

const isMobileViewport = computed(() => screenWidth.value <= 768)

const windowStyle = computed(() => {
  if (isMaximized.value || isMobileViewport.value) {
    return {}
  }
  return {
    left: `${winX.value}px`,
    top: `${winY.value}px`,
    width: `${winW.value}px`,
    height: `${winH.value}px`
  }
})

let windowInitializedOnce = false
function initWindowGeometry() {
  const sw = window.innerWidth
  const sh = window.innerHeight
  screenWidth.value = sw
  screenHeight.value = sh
  if (windowInitializedOnce) {
    winX.value = Math.max(8, Math.min(sw - 220, winX.value))
    winY.value = Math.max(8, Math.min(sh - 80, winY.value))
    return
  }
  windowInitializedOnce = true
  const targetW = Math.min(980, Math.max(580, Math.round(sw * 0.82)))
  const targetH = Math.min(680, Math.max(460, Math.round(sh * 0.82)))
  winW.value = Math.min(targetW, sw - 24)
  winH.value = Math.min(targetH, sh - 24)
  winX.value = Math.max(12, Math.round((sw - winW.value) / 2))
  winY.value = Math.max(12, Math.round((sh - winH.value) / 2))
}

let dragSession = null
function startWindowDrag(e) {
  if (isMaximized.value || isMobileViewport.value || e.button !== 0) return
  isDraggingWindow.value = true
  dragSession = {
    startX: e.clientX,
    startY: e.clientY,
    origX: winX.value,
    origY: winY.value
  }
  window.addEventListener('pointermove', onWindowDragMove)
  window.addEventListener('pointerup', stopWindowDrag)
}

function onWindowDragMove(e) {
  if (!dragSession) return
  const dx = e.clientX - dragSession.startX
  const dy = e.clientY - dragSession.startY
  const maxX = Math.max(12, window.innerWidth - 200)
  const maxY = Math.max(12, window.innerHeight - 60)
  winX.value = Math.max(-winW.value + 200, Math.min(maxX, dragSession.origX + dx))
  winY.value = Math.max(4, Math.min(maxY, dragSession.origY + dy))
}

function stopWindowDrag() {
  isDraggingWindow.value = false
  dragSession = null
  window.removeEventListener('pointermove', onWindowDragMove)
  window.removeEventListener('pointerup', stopWindowDrag)
}

let resizeSession = null
function startWindowResize(e) {
  if (isMaximized.value || isMobileViewport.value || e.button !== 0) return
  isResizingWindow.value = true
  resizeSession = {
    startX: e.clientX,
    startY: e.clientY,
    origW: winW.value,
    origH: winH.value
  }
  window.addEventListener('pointermove', onWindowResizeMove)
  window.addEventListener('pointerup', stopWindowResize)
}

function onWindowResizeMove(e) {
  if (!resizeSession) return
  const dx = e.clientX - resizeSession.startX
  const dy = e.clientY - resizeSession.startY
  const maxW = Math.max(560, window.innerWidth - winX.value - 8)
  const maxH = Math.max(440, window.innerHeight - winY.value - 8)
  winW.value = Math.max(560, Math.min(maxW, resizeSession.origW + dx))
  winH.value = Math.max(440, Math.min(maxH, resizeSession.origH + dy))
}

function stopWindowResize() {
  isResizingWindow.value = false
  resizeSession = null
  window.removeEventListener('pointermove', onWindowResizeMove)
  window.removeEventListener('pointerup', stopWindowResize)
}

function toggleMaximize() {
  if (isMobileViewport.value) return
  isMaximized.value = !isMaximized.value
}

function closeWindow() {
  isMinimized.value = false
  emit('update:visible', false)
}

// ==================== 地图视口与瓦片状态 ====================
const sourceId = ref(getEarthTileSource(props.initialSourceId || 'google_sat').id)
const showAmapOverlay = ref(true)
const centerLat = ref(clampLat(props.initialLat || 39.9042))
const centerLng = ref(normalizeLng(props.initialLon || 116.4074))
const zoom = ref(Number(props.initialZoom) || 18)
const viewportW = ref(900)
const viewportH = ref(480)
const tileRetryNonce = ref(0)

const loadedTileKeys = new Set()
const failedTileKeys = new Set()
const loadedTileCount = ref(0)
const failedTileCount = ref(0)

const currentSource = computed(() => getEarthTileSource(sourceId.value))

const viewportState = computed(() => ({
  centerLng: centerLng.value,
  centerLat: centerLat.value,
  zoom: zoom.value,
  width: viewportW.value,
  height: viewportH.value,
  crs: currentSource.value.crs
}))

const tileResult = computed(() =>
  computeVisibleTiles(viewportState.value, currentSource.value, {
    extraMargin: 1,
    showOverlay: showAmapOverlay.value
  })
)

const overlayTiles = computed(() =>
  showAmapOverlay.value && currentSource.value.overlayUrlTemplate
    ? tileResult.value.tiles.filter((t) => t.overlayUrl)
    : []
)

const showTileNetworkWarning = computed(
  () => failedTileCount.value >= 4 && loadedTileCount.value === 0
)

const scaleBar = computed(() => computeScaleBar(centerLat.value, zoom.value, 120))
const currentResolutionText = computed(() => {
  const mpp = metersPerPixelAtLat(centerLat.value, zoom.value)
  return mpp >= 1 ? `${mpp.toFixed(1)} m/px` : `${(mpp * 100).toFixed(1)} cm/px`
})

const hasInitialProjectCoord = computed(
  () => Number.isFinite(Number(props.initialLat)) && Number.isFinite(Number(props.initialLon))
)

function tileImgStyle(tile) {
  const size = Math.ceil(tile.size + 0.5)
  return {
    transform: `translate3d(${Math.round(tile.left)}px, ${Math.round(tile.top)}px, 0)`,
    width: `${size}px`,
    height: `${size}px`
  }
}

function appendRetryNonce(url) {
  if (!tileRetryNonce.value) return url
  return url.includes('?') ? `${url}&_r=${tileRetryNonce.value}` : `${url}?_r=${tileRetryNonce.value}`
}

function resetTileStats() {
  loadedTileKeys.clear()
  failedTileKeys.clear()
  loadedTileCount.value = 0
  failedTileCount.value = 0
}

function onTileLoad(key) {
  if (!loadedTileKeys.has(key)) {
    loadedTileKeys.add(key)
    loadedTileCount.value = loadedTileKeys.size
  }
  if (failedTileKeys.has(key)) {
    failedTileKeys.delete(key)
    failedTileCount.value = failedTileKeys.size
  }
}

function onTileError(key) {
  if (!loadedTileKeys.has(key) && !failedTileKeys.has(key)) {
    failedTileKeys.add(key)
    failedTileCount.value = failedTileKeys.size
  }
}

function retryCurrentTiles() {
  resetTileStats()
  tileRetryNonce.value += 1
}

function switchSource(nextId) {
  sourceId.value = getEarthTileSource(nextId).id
  handleSourceChange()
}

function handleSourceChange() {
  resetTileStats()
  const src = currentSource.value
  if (zoom.value > src.maxZoom) zoom.value = src.maxZoom
  if (zoom.value < src.minZoom) zoom.value = src.minZoom
  emitViewChange()
}

let viewChangeTimer = null
function emitViewChange() {
  if (viewChangeTimer) clearTimeout(viewChangeTimer)
  viewChangeTimer = setTimeout(() => {
    viewChangeTimer = null
    emit('view-change', {
      lat: Number(centerLat.value.toFixed(6)),
      lon: Number(centerLng.value.toFixed(6)),
      zoom: Number(zoom.value.toFixed(2)),
      sourceId: sourceId.value
    })
  }, 220)
}

function stepZoom(delta) {
  const src = currentSource.value
  const nextZ = Math.max(src.minZoom, Math.min(src.maxZoom, Number((zoom.value + delta).toFixed(2))))
  zoom.value = nextZ
  emitViewChange()
}

function zoomToRoofInspect() {
  const src = currentSource.value
  zoom.value = Math.min(src.maxZoom, 20)
  emitViewChange()
}

function openExternalGoogleEarth() {
  const url = buildGoogleEarthWebUrl(centerLat.value, centerLng.value, zoom.value)
  window.open(url, '_blank', 'noopener,noreferrer')
}

function flyToLocation(lon, lat, nextZoom = null, label = '') {
  centerLng.value = normalizeLng(lon)
  centerLat.value = clampLat(lat)
  if (nextZoom != null && Number.isFinite(Number(nextZoom))) {
    const src = currentSource.value
    zoom.value = Math.max(src.minZoom, Math.min(src.maxZoom, Number(nextZoom)))
  }
  pinnedLocation.value = {
    lng: centerLng.value,
    lat: centerLat.value,
    label: label || ''
  }
  emitViewChange()
}

function flyToInitialProjectCoord() {
  if (!hasInitialProjectCoord.value) return
  flyToLocation(
    props.initialLon,
    props.initialLat,
    Math.max(zoom.value, 18.5),
    props.projectName || '项目位置'
  )
}

const locatingUser = ref(false)
const userLocation = ref(null)

const userLocationScreenPoint = computed(() => {
  if (!userLocation.value) return null
  return wgs84ToScreenPx(userLocation.value.lng, userLocation.value.lat, viewportState.value)
})

async function handleLocateCurrentPosition() {
  if (locatingUser.value) return
  locatingUser.value = true
  try {
    const res = await locateCurrentPosition({
      allowAmapIpFallback: Boolean(mapConfigStore.configured && mapConfigStore.amapKey),
      amapKey: mapConfigStore.amapKey,
      securityJsCode: mapConfigStore.amapSecurityCode
    })
    if (!res.ok) {
      ElMessage.warning(res.message)
      return
    }
    userLocation.value = {
      lng: res.wgsLng,
      lat: res.wgsLat,
      accuracy: res.accuracy,
      isApproximate: res.isApproximate
    }
    const src = currentSource.value
    centerLng.value = normalizeLng(res.wgsLng)
    centerLat.value = clampLat(res.wgsLat)
    const nextZ = res.isApproximate ? 13 : Math.max(zoom.value, 17)
    zoom.value = Math.max(src.minZoom, Math.min(src.maxZoom, nextZ))
    emitViewChange()
    if (res.isApproximate) {
      ElMessage.info(res.message)
    } else {
      ElMessage.success(res.message)
    }
  } finally {
    locatingUser.value = false
  }
}

// ==================== 搜索定位（坐标 / 链接 / 高德 / Nominatim 兜底） ====================
const searchQuery = ref('')
const selectedPresetKey = ref('')
const searching = ref(false)
const searchResults = ref([])
const searchError = ref('')
const searchDropdownOpen = ref(false)
const pinnedLocation = ref({ lng: null, lat: null, label: '' })

const pinnedScreenPoint = computed(() => {
  if (pinnedLocation.value.lng == null || pinnedLocation.value.lat == null) return null
  return wgs84ToScreenPx(pinnedLocation.value.lng, pinnedLocation.value.lat, viewportState.value)
})

let amapPlaceSearch = null
let amapGeocoder = null
let searchAbortCtrl = null
let activeSearchSeq = 0

function clearSearch() {
  activeSearchSeq += 1
  if (searchAbortCtrl) {
    searchAbortCtrl.abort()
    searchAbortCtrl = null
  }
  searching.value = false
  searchResults.value = []
  searchError.value = ''
  searchDropdownOpen.value = false
}

function handleCityPresetChange(key) {
  if (!key) return
  const preset = EARTH_CITY_PRESETS.find((c) => c.key === key)
  if (preset) {
    flyToLocation(preset.lon, preset.lat, Math.max(zoom.value, preset.zoom), preset.city)
  }
}

async function ensureAmapSearchReady() {
  if (!mapConfigStore.configured || !mapConfigStore.amapKey) return false
  try {
    const AMap = await loadAmapSdk(mapConfigStore.amapKey, mapConfigStore.amapSecurityCode)
    await ensureAmapPlugins(AMap, DEFAULT_AMAP_PLUGINS)
    if (!amapPlaceSearch && AMap.PlaceSearch) {
      amapPlaceSearch = new AMap.PlaceSearch({
        pageSize: 8,
        pageIndex: 1,
        city: '全国',
        extensions: 'base'
      })
    }
    if (!amapGeocoder && AMap.Geocoder) {
      amapGeocoder = new AMap.Geocoder({ city: '全国' })
    }
    return Boolean(amapPlaceSearch || amapGeocoder)
  } catch {
    return false
  }
}

async function searchWithAmap(kw, seq) {
  const ready = await ensureAmapSearchReady()
  if (!ready || seq !== activeSearchSeq) return false

  return new Promise((resolve) => {
    let settled = false
    const timer = setTimeout(() => {
      if (!settled) {
        settled = true
        resolve(false)
      }
    }, 5500)

    const finish = (items) => {
      if (settled) return
      settled = true
      clearTimeout(timer)
      if (seq !== activeSearchSeq) {
        resolve(true)
        return
      }
      if (items && items.length > 0) {
        searchResults.value = items.map((p) => {
          const [wgsLon, wgsLat] = gcj02ToWgs84Exact(p.lng, p.lat)
          return {
            id: p.id,
            name: p.name,
            address: p.fullAddress || p.district || '',
            lng: wgsLon,
            lat: wgsLat
          }
        })
        searchError.value = ''
        searchDropdownOpen.value = true
        resolve(true)
      } else {
        resolve(false)
      }
    }

    if (amapPlaceSearch) {
      amapPlaceSearch.search(kw, (status, result) => {
        if (status === 'complete' && result?.poiList?.pois?.length > 0) {
          const items = normalizeAmapPoiList(result.poiList.pois).filter((p) => p.hasLocation)
          if (items.length > 0) {
            finish(items)
            return
          }
        }
        if (amapGeocoder) {
          amapGeocoder.getLocation(kw, (gStatus, gRes) => {
            if (gStatus === 'complete' && gRes?.geocodes?.length > 0) {
              const mapped = normalizeAmapPoiList(
                gRes.geocodes.map((g, idx) => ({
                  id: `geo_${idx}`,
                  name: g.formattedAddress || kw,
                  district: g.district || g.city || '',
                  location: g.location
                }))
              ).filter((p) => p.hasLocation)
              finish(mapped)
              return
            }
            finish([])
          })
        } else {
          finish([])
        }
      })
    } else if (amapGeocoder) {
      amapGeocoder.getLocation(kw, (gStatus, gRes) => {
        if (gStatus === 'complete' && gRes?.geocodes?.length > 0) {
          const mapped = normalizeAmapPoiList(
            gRes.geocodes.map((g, idx) => ({
              id: `geo_${idx}`,
              name: g.formattedAddress || kw,
              district: g.district || g.city || '',
              location: g.location
            }))
          ).filter((p) => p.hasLocation)
          finish(mapped)
          return
        }
        finish([])
      })
    } else {
      finish([])
    }
  })
}

async function searchWithNominatim(kw, seq) {
  if (searchAbortCtrl) searchAbortCtrl.abort()
  searchAbortCtrl = new AbortController()
  const timer = setTimeout(() => searchAbortCtrl?.abort(), 6000)
  try {
    const url = `https://nominatim.openstreetmap.org/search?format=json&limit=6&accept-language=zh-CN&q=${encodeURIComponent(kw)}`
    const resp = await fetch(url, { signal: searchAbortCtrl.signal })
    clearTimeout(timer)
    if (seq !== activeSearchSeq) return
    if (!resp.ok) throw new Error('地理编码服务暂不可用')
    const data = await resp.json()
    if (!Array.isArray(data) || data.length === 0) {
      searchResults.value = []
      searchError.value = '未找到匹配地点，可直接输入经纬度（如 116.4074, 39.9042）或粘贴谷歌地球链接'
      searchDropdownOpen.value = true
      return
    }
    searchResults.value = data.map((row, idx) => ({
      id: `osm_${row.place_id || idx}`,
      name: String(row.display_name || kw).split(',')[0],
      address: row.display_name || '',
      lng: Number(row.lon),
      lat: Number(row.lat)
    }))
    searchError.value = ''
    searchDropdownOpen.value = true
  } catch (err) {
    clearTimeout(timer)
    if (seq !== activeSearchSeq) return
    searchResults.value = []
    searchError.value =
      err?.name === 'AbortError'
        ? '地名搜索超时，建议直接输入「经度, 纬度」或选择上方代表城市定位'
        : '地名搜索服务连接失败，可直接输入「经度, 纬度」或选择城市预设'
    searchDropdownOpen.value = true
  }
}

async function handleSearch() {
  const kw = searchQuery.value.trim()
  if (!kw) {
    clearSearch()
    return
  }

  // 1. 优先识别直接坐标或谷歌地球/谷歌地图 URL
  const parsed = parseEarthLocationInput(kw)
  if (parsed) {
    searchDropdownOpen.value = false
    searchError.value = ''
    flyToLocation(parsed.lon, parsed.lat, parsed.zoom ?? Math.max(zoom.value, 18.5), parsed.label)
    return
  }

  const seq = ++activeSearchSeq
  searching.value = true
  searchError.value = ''
  searchResults.value = []

  try {
    const amapHandled = await searchWithAmap(kw, seq)
    if (!amapHandled && seq === activeSearchSeq) {
      await searchWithNominatim(kw, seq)
    }
  } finally {
    if (seq === activeSearchSeq) {
      searching.value = false
    }
  }
}

function selectSearchResult(item) {
  if (!item || !Number.isFinite(item.lng) || !Number.isFinite(item.lat)) return
  searchQuery.value = item.name
  searchDropdownOpen.value = false
  flyToLocation(item.lng, item.lat, Math.max(zoom.value, 18.5), item.name)
}

// ==================== 屋顶交互测量状态与实时几何投影 ====================
const measureMode = ref(props.initialMeasureMode || 'area') // 'area' | 'rect' | 'distance' | 'pan'
const rectPoints = ref([])
const swapRectLw = ref(false)
const linePoints = ref([])
const lineCompleted = ref(false)
const areaPoints = ref([])
const areaCompleted = ref(false)
const hoverCoord = ref(null)

const rectCompleted = computed(() => rectPoints.value.length === 3)

const rectScreenPoints = computed(() =>
  rectPoints.value.map((p) => wgs84ToScreenPx(p.lng, p.lat, viewportState.value))
)
const lineScreenPoints = computed(() =>
  linePoints.value.map((p) => wgs84ToScreenPx(p.lng, p.lat, viewportState.value))
)
const areaScreenPoints = computed(() =>
  areaPoints.value.map((p) => wgs84ToScreenPx(p.lng, p.lat, viewportState.value))
)

const hoverScreenPt = computed(() => {
  if (!hoverCoord.value) return null
  return wgs84ToScreenPx(hoverCoord.value.lng, hoverCoord.value.lat, viewportState.value)
})

const rectFirstEdgePreview = computed(() => {
  if (rectPoints.value.length !== 1 || !hoverCoord.value) return null
  return computeSegmentMetrics(rectPoints.value[0], hoverCoord.value)
})

const activeRectGeometry = computed(() => {
  if (rectPoints.value.length === 3) {
    return buildOrientedRoofRect(rectPoints.value[0], rectPoints.value[1], rectPoints.value[2])
  }
  if (rectPoints.value.length === 2 && hoverCoord.value) {
    return buildOrientedRoofRect(rectPoints.value[0], rectPoints.value[1], hoverCoord.value)
  }
  return null
})

const effectiveRectDimensions = computed(() => {
  if (!activeRectGeometry.value) return null
  const g = activeRectGeometry.value
  return swapRectLw.value
    ? { roofLengthEw: g.roofWidthNsM, roofWidthNs: g.roofLengthEwM }
    : { roofLengthEw: g.roofLengthEwM, roofWidthNs: g.roofWidthNsM }
})

const activeRectScreenCorners = computed(() => {
  if (!activeRectGeometry.value) return []
  return activeRectGeometry.value.corners.map((c) =>
    wgs84ToScreenPx(c.lng, c.lat, viewportState.value)
  )
})

const activeRectScreenPolygon = computed(() =>
  toSvgPointsString(activeRectScreenCorners.value)
)

const rectEdgeLines = computed(() => {
  const g = activeRectGeometry.value
  const sc = activeRectScreenCorners.value
  if (!g || sc.length !== 4) return { ew: null, ns: null }
  const idx0 = g.ewEdgeIndex
  const idx1 = (idx0 + 1) % 4
  const idx2 = (idx0 + 2) % 4
  const rawEw = { x1: sc[idx0].x, y1: sc[idx0].y, x2: sc[idx1].x, y2: sc[idx1].y }
  const rawNs = { x1: sc[idx1].x, y1: sc[idx1].y, x2: sc[idx2].x, y2: sc[idx2].y }
  return swapRectLw.value ? { ew: rawNs, ns: rawEw } : { ew: rawEw, ns: rawNs }
})

const rectLabels = computed(() => {
  const g = activeRectGeometry.value
  const eff = effectiveRectDimensions.value
  const sc = activeRectScreenCorners.value
  if (!g || !eff || sc.length !== 4) return { ew: null, ns: null, center: null }

  const ewIdx = swapRectLw.value ? (g.ewEdgeIndex + 1) % 4 : g.ewEdgeIndex
  const nsIdx = (ewIdx + 1) % 4
  const ewScreen = wgs84ToScreenPx(
    g.edgeMidpoints[ewIdx].lng,
    g.edgeMidpoints[ewIdx].lat,
    viewportState.value
  )
  const nsScreen = wgs84ToScreenPx(
    g.edgeMidpoints[nsIdx].lng,
    g.edgeMidpoints[nsIdx].lat,
    viewportState.value
  )
  const centerScreen = wgs84ToScreenPx(g.center.lng, g.center.lat, viewportState.value)

  return {
    ew: {
      x: ewScreen.x,
      y: ewScreen.y,
      text: `长 L = ${eff.roofLengthEw.toFixed(2)} m`
    },
    ns: {
      x: nsScreen.x,
      y: nsScreen.y,
      text: `宽 W = ${eff.roofWidthNs.toFixed(2)} m`
    },
    center: {
      x: centerScreen.x,
      y: centerScreen.y,
      text: formatArea(g.areaM2)
    }
  }
})

const lineMetrics = computed(() => computePolylineMetrics(linePoints.value))
const lineSegmentLabels = computed(() =>
  lineMetrics.value.segments.map((seg) => {
    const pt = wgs84ToScreenPx(seg.midpoint.lng, seg.midpoint.lat, viewportState.value)
    return {
      x: pt.x,
      y: pt.y,
      text: formatDistance(seg.distanceM)
    }
  })
)

const areaPreviewGeoPoints = computed(() => {
  if (!areaCompleted.value && hoverCoord.value && areaPoints.value.length >= 1) {
    return [...areaPoints.value, hoverCoord.value]
  }
  return areaPoints.value
})

const areaPreviewScreenPoints = computed(() =>
  areaPreviewGeoPoints.value.map((p) => wgs84ToScreenPx(p.lng, p.lat, viewportState.value))
)

const areaMetrics = computed(() => computePolygonMetrics(areaPreviewGeoPoints.value))

const areaCentroidLabel = computed(() => {
  if (areaPreviewGeoPoints.value.length < 3 || !areaMetrics.value.centroid) return null
  const pt = wgs84ToScreenPx(
    areaMetrics.value.centroid.lng,
    areaMetrics.value.centroid.lat,
    viewportState.value
  )
  return {
    x: pt.x,
    y: pt.y,
    text: formatArea(areaMetrics.value.areaM2)
  }
})

const applicablePolygonLocal = computed(() => {
  if (measureMode.value !== 'area' || areaPoints.value.length < 3) return null
  return polygonWgs84ToLocalCadMeters(areaPoints.value)
})

const applicableRectPair = computed(() => {
  if (measureMode.value === 'rect' && rectCompleted.value && effectiveRectDimensions.value) {
    return {
      roofLengthEw: effectiveRectDimensions.value.roofLengthEw,
      roofWidthNs: effectiveRectDimensions.value.roofWidthNs,
      areaM2: activeRectGeometry.value?.areaM2 || 0,
      roofPolygon: null,
      roofPolygonGeo: null,
      mode: 'rect'
    }
  }
  if (measureMode.value === 'area' && applicablePolygonLocal.value) {
    const local = applicablePolygonLocal.value
    return {
      roofLengthEw: local.spanEwM,
      roofWidthNs: local.spanNsM,
      areaM2: local.areaM2,
      roofPolygon: local.vertices,
      roofPolygonGeo: areaPoints.value.map((p) => ({
        lng: Number(Number(p.lng).toFixed(6)),
        lat: Number(Number(p.lat).toFixed(6))
      })),
      mode: 'polygon'
    }
  }
  return null
})

const measuredSummaryBadge = computed(() => {
  if (applicableRectPair.value) {
    if (applicableRectPair.value.mode === 'polygon') {
      return `${applicableRectPair.value.areaM2.toFixed(1)}m²`
    }
    return `${applicableRectPair.value.roofLengthEw.toFixed(1)}×${applicableRectPair.value.roofWidthNs.toFixed(1)}m`
  }
  if (measureMode.value === 'distance' && lineMetrics.value.totalLengthM > 0) {
    return `${lineMetrics.value.totalLengthM.toFixed(1)}m`
  }
  return ''
})

const stepHintText = computed(() => {
  if (measureMode.value === 'pan') {
    return '浏览模式：滚轮放大，左键拖拽平移查看屋面细节'
  }
  if (measureMode.value === 'rect') {
    if (rectPoints.value.length === 0) return '步骤 1/3：点击屋顶第 1 个角点'
    if (rectPoints.value.length === 1) return '步骤 2/3：点击相邻角点确定屋面长边'
    if (rectPoints.value.length === 2) return '步骤 3/3：向垂直方向点击确定屋面宽度'
    return '矩形完成：可拖动 3 个控制角点微调，或点击下方「应用至当前楼栋」'
  }
  if (measureMode.value === 'distance') {
    if (linePoints.value.length === 0) return '点击起点开始测距（可拖拽平移后继续点击）'
    if (!lineCompleted.value) return '继续点击下一个点，双击或右键撤销，点击「完成绘制」结束'
    return '测距完成：可拖动端点微调，或直接填入长 L / 宽 W'
  }
  if (areaPoints.value.length < 3) return '依次点击屋顶边界角点（至少 3 点），支持拖拽平移'
  if (!areaCompleted.value) return '继续加点或双击/点击「完成绘制」锁定多边形'
  return '面积测量完成：可拖动顶点微调，或将包络长×宽应用至楼栋'
})

const stepHintTagType = computed(() => {
  if (
    (measureMode.value === 'rect' && rectCompleted.value) ||
    (measureMode.value === 'distance' && lineCompleted.value) ||
    (measureMode.value === 'area' && areaCompleted.value)
  ) {
    return 'success'
  }
  return measureMode.value === 'pan' ? 'info' : 'warning'
})

const hasAnyMeasurePoints = computed(() => {
  if (measureMode.value === 'rect') return rectPoints.value.length > 0
  if (measureMode.value === 'distance') return linePoints.value.length > 0
  if (measureMode.value === 'area') return areaPoints.value.length > 0
  return false
})

const canUndoMeasure = computed(() => hasAnyMeasurePoints.value)

const canCompleteActivePolylineOrPolygon = computed(() => {
  if (measureMode.value === 'distance') return !lineCompleted.value && linePoints.value.length >= 2
  if (measureMode.value === 'area') return !areaCompleted.value && areaPoints.value.length >= 3
  return false
})

function toSvgPointsString(pts) {
  return pts.map((p) => `${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(' ')
}

function handleMeasureModeChange() {
  hoverCoord.value = null
}

function completeActiveShape() {
  if (measureMode.value === 'distance' && linePoints.value.length >= 2) {
    lineCompleted.value = true
  } else if (measureMode.value === 'area' && areaPoints.value.length >= 3) {
    areaCompleted.value = true
  }
}

function undoLastPoint() {
  if (measureMode.value === 'rect') {
    rectPoints.value.pop()
    swapRectLw.value = false
  } else if (measureMode.value === 'distance') {
    if (lineCompleted.value) {
      lineCompleted.value = false
    } else {
      linePoints.value.pop()
    }
  } else if (measureMode.value === 'area') {
    if (areaCompleted.value) {
      areaCompleted.value = false
    } else {
      areaPoints.value.pop()
    }
  }
}

function clearMeasurements() {
  if (measureMode.value === 'rect') {
    rectPoints.value = []
    swapRectLw.value = false
  } else if (measureMode.value === 'distance') {
    linePoints.value = []
    lineCompleted.value = false
  } else if (measureMode.value === 'area') {
    areaPoints.value = []
    areaCompleted.value = false
  } else {
    rectPoints.value = []
    linePoints.value = []
    areaPoints.value = []
    lineCompleted.value = false
    areaCompleted.value = false
    swapRectLw.value = false
  }
}

// ==================== 地图画布交互（平移、滚轮居中缩放、双指缩放、测点点击、顶点拖拽） ====================
const isMapDragging = ref(false)
const activePointers = new Map()
let mapPanSession = null
let pinchSession = null
let vertexDragSession = null

function getRelativeCoords(clientX, clientY) {
  const rect = mapViewportRef.value?.getBoundingClientRect()
  if (!rect) return { x: 0, y: 0 }
  return {
    x: clientX - rect.left,
    y: clientY - rect.top
  }
}

function handleMapWheel(e) {
  const rel = getRelativeCoords(e.clientX, e.clientY)
  const src = currentSource.value
  const step = e.deltaY < 0 ? 0.5 : -0.5
  const nextZ = Math.max(src.minZoom, Math.min(src.maxZoom, Number((zoom.value + step).toFixed(2))))
  if (nextZ === zoom.value) return
  const nextCenter = computeZoomedCenter(viewportState.value, rel.x, rel.y, nextZ)
  centerLng.value = nextCenter.centerLng
  centerLat.value = nextCenter.centerLat
  zoom.value = nextZ
  emitViewChange()
}

function startVertexDrag(mode, index, e) {
  if (e.button !== 0) return
  vertexDragSession = { mode, index }
  window.addEventListener('pointermove', onVertexDragMove)
  window.addEventListener('pointerup', stopVertexDrag)
}

function onVertexDragMove(e) {
  if (!vertexDragSession) return
  const rel = getRelativeCoords(e.clientX, e.clientY)
  const wgs = screenPxToWgs84(rel.x, rel.y, viewportState.value)
  if (vertexDragSession.mode === 'rect' && rectPoints.value[vertexDragSession.index]) {
    rectPoints.value[vertexDragSession.index] = wgs
  } else if (vertexDragSession.mode === 'distance' && linePoints.value[vertexDragSession.index]) {
    linePoints.value[vertexDragSession.index] = wgs
  } else if (vertexDragSession.mode === 'area' && areaPoints.value[vertexDragSession.index]) {
    areaPoints.value[vertexDragSession.index] = wgs
  }
}

function stopVertexDrag() {
  vertexDragSession = null
  window.removeEventListener('pointermove', onVertexDragMove)
  window.removeEventListener('pointerup', stopVertexDrag)
}

function handleMapPointerDown(e) {
  if (vertexDragSession) return
  activePointers.set(e.pointerId, { clientX: e.clientX, clientY: e.clientY })

  // 双指缩放开始
  if (activePointers.size === 2) {
    mapPanSession = null
    isMapDragging.value = false
    const pts = Array.from(activePointers.values())
    const dist = Math.hypot(pts[1].clientX - pts[0].clientX, pts[1].clientY - pts[0].clientY)
    const mid = getRelativeCoords((pts[0].clientX + pts[1].clientX) / 2, (pts[0].clientY + pts[1].clientY) / 2)
    pinchSession = {
      startDist: Math.max(10, dist),
      startZoom: zoom.value,
      anchorX: mid.x,
      anchorY: mid.y
    }
    return
  }

  if (e.pointerType === 'mouse' && e.button !== 0) return

  const rel = getRelativeCoords(e.clientX, e.clientY)
  mapPanSession = {
    pointerId: e.pointerId,
    startX: e.clientX,
    startY: e.clientY,
    relX: rel.x,
    relY: rel.y,
    origCenterLng: centerLng.value,
    origCenterLat: centerLat.value,
    moved: false
  }
  try {
    mapViewportRef.value?.setPointerCapture?.(e.pointerId)
  } catch {
    // 忽略指针捕获异常
  }
}

function handleMapPointerMove(e) {
  if (activePointers.has(e.pointerId)) {
    activePointers.set(e.pointerId, { clientX: e.clientX, clientY: e.clientY })
  }

  // 双指缩放进行中
  if (pinchSession && activePointers.size === 2) {
    const pts = Array.from(activePointers.values())
    const dist = Math.hypot(pts[1].clientX - pts[0].clientX, pts[1].clientY - pts[0].clientY)
    const ratio = dist / pinchSession.startDist
    const src = currentSource.value
    const nextZ = Math.max(
      src.minZoom,
      Math.min(src.maxZoom, Number((pinchSession.startZoom + Math.log2(ratio)).toFixed(2)))
    )
    if (Math.abs(nextZ - zoom.value) >= 0.02) {
      const nextCenter = computeZoomedCenter(
        viewportState.value,
        pinchSession.anchorX,
        pinchSession.anchorY,
        nextZ
      )
      centerLng.value = nextCenter.centerLng
      centerLat.value = nextCenter.centerLat
      zoom.value = nextZ
      emitViewChange()
    }
    return
  }

  const rel = getRelativeCoords(e.clientX, e.clientY)
  if (!vertexDragSession && viewportW.value > 0 && viewportH.value > 0) {
    hoverCoord.value = screenPxToWgs84(rel.x, rel.y, viewportState.value)
  }

  if (!mapPanSession || mapPanSession.pointerId !== e.pointerId) return
  const dx = e.clientX - mapPanSession.startX
  const dy = e.clientY - mapPanSession.startY
  if (!mapPanSession.moved && Math.hypot(dx, dy) >= 5) {
    mapPanSession.moved = true
    isMapDragging.value = true
  }
  if (mapPanSession.moved) {
    const origViewport = {
      ...viewportState.value,
      centerLng: mapPanSession.origCenterLng,
      centerLat: mapPanSession.origCenterLat
    }
    const nextCenter = screenPxToWgs84(
      viewportW.value / 2 - dx,
      viewportH.value / 2 - dy,
      origViewport
    )
    centerLng.value = nextCenter.lng
    centerLat.value = nextCenter.lat
  }
}

function handleMapPointerUp(e) {
  activePointers.delete(e.pointerId)
  if (activePointers.size < 2) {
    pinchSession = null
  }
  try {
    mapViewportRef.value?.releasePointerCapture?.(e.pointerId)
  } catch {
    // 忽略指针释放异常
  }

  if (!mapPanSession || mapPanSession.pointerId !== e.pointerId) return
  const wasMoved = mapPanSession.moved
  mapPanSession = null
  isMapDragging.value = false

  if (wasMoved) {
    emitViewChange()
    return
  }

  if (e.pointerType === 'mouse' && e.button !== 0) return

  // 短点击：放置测量点
  const rel = getRelativeCoords(e.clientX, e.clientY)
  const pt = screenPxToWgs84(rel.x, rel.y, viewportState.value)
  placeMeasureVertex(pt)
}

function handleMapPointerCancel(e) {
  activePointers.delete(e.pointerId)
  if (activePointers.size < 2) pinchSession = null
  if (mapPanSession && mapPanSession.pointerId === e.pointerId) {
    mapPanSession = null
    isMapDragging.value = false
  }
}

function placeMeasureVertex(pt) {
  if (measureMode.value === 'pan') return
  if (measureMode.value === 'rect') {
    if (rectPoints.value.length >= 3) {
      // 已完成后再次点击：开始测量下一栋屋面
      rectPoints.value = [pt]
      swapRectLw.value = false
      return
    }
    rectPoints.value.push(pt)
    return
  }
  if (measureMode.value === 'distance') {
    if (lineCompleted.value) {
      linePoints.value = [pt]
      lineCompleted.value = false
      return
    }
    linePoints.value.push(pt)
    return
  }
  if (measureMode.value === 'area') {
    if (areaCompleted.value) {
      areaPoints.value = [pt]
      areaCompleted.value = false
      return
    }
    areaPoints.value.push(pt)
  }
}

function handleMapDoubleClick() {
  if (measureMode.value === 'distance' && !lineCompleted.value && linePoints.value.length >= 2) {
    // 双击会先触发一次单击，去掉可能重复的末尾极近点
    if (linePoints.value.length >= 3) {
      const a = linePoints.value[linePoints.value.length - 2]
      const b = linePoints.value[linePoints.value.length - 1]
      if (computeSegmentMetrics(a, b).distanceM < 0.3) {
        linePoints.value.pop()
      }
    }
    lineCompleted.value = true
  } else if (measureMode.value === 'area' && !areaCompleted.value && areaPoints.value.length >= 3) {
    if (areaPoints.value.length >= 4) {
      const a = areaPoints.value[areaPoints.value.length - 2]
      const b = areaPoints.value[areaPoints.value.length - 1]
      if (computeSegmentMetrics(a, b).distanceM < 0.3) {
        areaPoints.value.pop()
      }
    }
    areaCompleted.value = true
  }
}

function handleMapRightClick() {
  if (canUndoMeasure.value) {
    undoLastPoint()
  }
}

// ==================== 回填屋顶评估尺寸 ====================
function emitApplyDimensions() {
  if (!applicableRectPair.value) return
  emit('apply-dimensions', {
    roofLengthEw: Number(applicableRectPair.value.roofLengthEw.toFixed(2)),
    roofWidthNs: Number(applicableRectPair.value.roofWidthNs.toFixed(2)),
    areaM2: Number(applicableRectPair.value.areaM2.toFixed(2)),
    roofPolygon: applicableRectPair.value.roofPolygon,
    roofPolygonGeo: applicableRectPair.value.roofPolygonGeo,
    mode: applicableRectPair.value.mode,
    centerLat: Number(centerLat.value.toFixed(6)),
    centerLon: Number(centerLng.value.toFixed(6)),
    zoom: Number(zoom.value.toFixed(2)),
    sourceId: sourceId.value
  })
}

function emitAddBuildingDimensions() {
  if (!applicableRectPair.value) return
  emit('add-building-dimensions', {
    roofLengthEw: Number(applicableRectPair.value.roofLengthEw.toFixed(2)),
    roofWidthNs: Number(applicableRectPair.value.roofWidthNs.toFixed(2)),
    areaM2: Number(applicableRectPair.value.areaM2.toFixed(2)),
    roofPolygon: applicableRectPair.value.roofPolygon,
    roofPolygonGeo: applicableRectPair.value.roofPolygonGeo,
    mode: applicableRectPair.value.mode,
    centerLat: Number(centerLat.value.toFixed(6)),
    centerLon: Number(centerLng.value.toFixed(6)),
    zoom: Number(zoom.value.toFixed(2)),
    sourceId: sourceId.value
  })
}

function applySingleDistance(axis) {
  const len = Number(lineMetrics.value.totalLengthM.toFixed(2))
  if (!(len > 0)) return
  emit('apply-dimensions', {
    roofLengthEw: axis === 'ew' ? len : null,
    roofWidthNs: axis === 'ns' ? len : null,
    areaM2: null,
    mode: 'distance',
    centerLat: Number(centerLat.value.toFixed(6)),
    centerLon: Number(centerLng.value.toFixed(6)),
    zoom: Number(zoom.value.toFixed(2)),
    sourceId: sourceId.value
  })
}

// ==================== 生命周期与观察器 ====================
let viewportResizeObserver = null
function attachViewportObserver() {
  if (viewportResizeObserver) {
    viewportResizeObserver.disconnect()
    viewportResizeObserver = null
  }
  if (typeof ResizeObserver !== 'undefined' && mapViewportRef.value) {
    const updateSize = () => {
      if (!mapViewportRef.value) return
      const rect = mapViewportRef.value.getBoundingClientRect()
      if (rect.width > 0 && rect.height > 0) {
        viewportW.value = Math.round(rect.width)
        viewportH.value = Math.round(rect.height)
      }
    }
    updateSize()
    viewportResizeObserver = new ResizeObserver(updateSize)
    viewportResizeObserver.observe(mapViewportRef.value)
  }
}

function handleWindowResize() {
  screenWidth.value = window.innerWidth
  screenHeight.value = window.innerHeight
  if (windowInitializedOnce) {
    winX.value = Math.max(-winW.value + 200, Math.min(screenWidth.value - 200, winX.value))
    winY.value = Math.max(4, Math.min(screenHeight.value - 60, winY.value))
  }
}

function handleEscKeydown(e) {
  if (!props.visible || isMinimized.value) return
  if (e.key !== 'Escape') return
  if (searchDropdownOpen.value) {
    searchDropdownOpen.value = false
    return
  }
  if (isMaximized.value) {
    isMaximized.value = false
  }
}

watch(
  () => props.visible,
  async (val) => {
    if (val) {
      isMinimized.value = false
      initWindowGeometry()
      if (Array.isArray(props.initialPolygonGeo) && props.initialPolygonGeo.length >= 3) {
        areaPoints.value = props.initialPolygonGeo
          .filter((p) => p && Number.isFinite(Number(p.lng)) && Number.isFinite(Number(p.lat)))
          .map((p) => ({ lng: Number(p.lng), lat: Number(p.lat) }))
        if (areaPoints.value.length >= 3) {
          areaCompleted.value = true
          measureMode.value = 'area'
          const polyMetrics = computePolygonMetrics(areaPoints.value)
          if (polyMetrics.centroid) {
            centerLat.value = clampLat(polyMetrics.centroid.lat)
            centerLng.value = normalizeLng(polyMetrics.centroid.lng)
          }
        }
      } else if (props.initialMeasureMode) {
        measureMode.value = props.initialMeasureMode
      }
      if (!pinnedLocation.value.lng && hasInitialProjectCoord.value) {
        centerLat.value = clampLat(props.initialLat)
        centerLng.value = normalizeLng(props.initialLon)
        zoom.value = Number(props.initialZoom) || 18
        if (props.initialSourceId) sourceId.value = getEarthTileSource(props.initialSourceId).id
        pinnedLocation.value = {
          lng: centerLng.value,
          lat: centerLat.value,
          label: props.projectName || '项目定位'
        }
      }
      await nextTick()
      attachViewportObserver()
    } else {
      if (viewportResizeObserver) {
        viewportResizeObserver.disconnect()
        viewportResizeObserver = null
      }
    }
  }
)

watch(
  () => isMinimized.value,
  async (min) => {
    if (!min && props.visible) {
      await nextTick()
      attachViewportObserver()
    }
  }
)

watch(
  () => [props.initialLat, props.initialLon, props.initialZoom, props.initialSourceId],
  ([lat, lon, z, srcId]) => {
    if (props.visible) return
    if (Number.isFinite(Number(lat)) && Number.isFinite(Number(lon))) {
      centerLat.value = clampLat(Number(lat))
      centerLng.value = normalizeLng(Number(lon))
      pinnedLocation.value = {
        lng: centerLng.value,
        lat: centerLat.value,
        label: props.projectName || '项目定位'
      }
    }
    if (Number.isFinite(Number(z))) {
      zoom.value = Number(z)
    }
    if (srcId) {
      sourceId.value = getEarthTileSource(srcId).id
    }
  }
)

onMounted(() => {
  mapConfigStore.fetchRuntimeConfig(false)
  window.addEventListener('resize', handleWindowResize)
  window.addEventListener('keydown', handleEscKeydown)
  if (props.visible) {
    initWindowGeometry()
    nextTick(attachViewportObserver)
  }
})

onBeforeUnmount(() => {
  if (viewChangeTimer) clearTimeout(viewChangeTimer)
  if (searchAbortCtrl) searchAbortCtrl.abort()
  stopWindowDrag()
  stopWindowResize()
  stopVertexDrag()
  window.removeEventListener('resize', handleWindowResize)
  window.removeEventListener('keydown', handleEscKeydown)
  if (viewportResizeObserver) {
    viewportResizeObserver.disconnect()
    viewportResizeObserver = null
  }
})
</script>

<style scoped>
.earth-maximize-backdrop {
  position: fixed;
  inset: 0;
  z-index: 1840;
  background: rgba(6, 20, 46, 0.56);
  backdrop-filter: blur(2px);
}

.earth-minimized-dock {
  position: fixed;
  right: 24px;
  bottom: 20px;
  z-index: 1850;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 8px 14px;
  background: #0f2554;
  color: #f8fafc;
  border: 1px solid #3b82f6;
  border-radius: 999px;
  box-shadow: 0 8px 24px rgba(6, 20, 46, 0.35);
  cursor: pointer;
  font-size: 13px;
}

.dock-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #34d399;
  box-shadow: 0 0 8px #34d399;
}

.dock-title {
  font-weight: 600;
}

.dock-badge {
  padding: 1px 8px;
  border-radius: 999px;
  background: rgba(59, 130, 246, 0.25);
  border: 1px solid rgba(147, 197, 253, 0.5);
  color: #bfdbfe;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.dock-expand-btn {
  border: 1px solid rgba(147, 197, 253, 0.45);
  background: rgba(59, 130, 246, 0.28);
  color: #e0f2fe;
  border-radius: 999px;
  padding: 2px 9px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.dock-expand-btn:hover {
  background: #2563eb;
  color: #ffffff;
}

.dock-close-btn {
  width: 24px;
  height: 24px;
  border-radius: 50%;
  border: 1px solid rgba(148, 163, 184, 0.32);
  background: rgba(255, 255, 255, 0.1);
  color: #e2e8f0;
  padding: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.dock-close-btn:hover {
  background: rgba(239, 68, 68, 0.82);
  border-color: rgba(254, 202, 202, 0.75);
  color: #ffffff;
}

.earth-window {
  position: fixed;
  z-index: 1850;
  display: flex;
  flex-direction: column;
  background: #ffffff;
  border: 1px solid #cbd5e1;
  border-radius: 10px;
  box-shadow: 0 18px 48px rgba(10, 31, 71, 0.28);
  overflow: hidden;
  user-select: none;
}

.earth-window.is-maximized {
  inset: 14px !important;
  width: auto !important;
  height: auto !important;
  border-radius: 10px;
}

.earth-window.is-dragging {
  transition: none;
}

.earth-win-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 8px 12px;
  background: linear-gradient(90deg, #06142e 0%, #0a1f47 65%, #103066 100%);
  color: #f8fafc;
  cursor: move;
  flex-shrink: 0;
}

.win-title-group {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex-wrap: wrap;
}

.earth-globe-badge {
  width: 24px;
  height: 24px;
  border-radius: 6px;
  background: rgba(59, 130, 246, 0.25);
  border: 1px solid rgba(147, 197, 253, 0.45);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #93c5fd;
  flex-shrink: 0;
}

.win-title-text {
  font-size: 14px;
  font-weight: 700;
  letter-spacing: 0.2px;
  white-space: nowrap;
}

.win-header-actions {
  display: flex;
  align-items: center;
  gap: 5px;
  flex-shrink: 0;
}

.win-ext-btn {
  height: 28px;
  padding: 0 10px;
  border-radius: 7px;
  border: 1px solid rgba(125, 211, 252, 0.48);
  background: rgba(14, 165, 233, 0.22);
  color: #e0f2fe;
  font-size: 12px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.win-ext-btn:hover {
  background: rgba(14, 165, 233, 0.42);
  border-color: rgba(186, 230, 253, 0.8);
  color: #ffffff;
}

.win-ctrl-btn {
  width: 28px;
  height: 28px;
  padding: 0;
  border-radius: 7px;
  border: 1px solid rgba(148, 163, 184, 0.28);
  background: rgba(255, 255, 255, 0.09);
  color: #e2e8f0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.win-ctrl-btn:hover {
  color: #ffffff;
  background: rgba(255, 255, 255, 0.2);
  border-color: rgba(191, 219, 254, 0.55);
}

.win-ctrl-btn.is-close:hover {
  color: #ffffff;
  background: rgba(239, 68, 68, 0.82);
  border-color: rgba(254, 202, 202, 0.75);
}

.earth-toolbar {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 8px 12px;
  background: #f8fafc;
  border-bottom: 1px solid #e2e8f0;
  flex-shrink: 0;
}

.toolbar-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.earth-search-box {
  position: relative;
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 1;
  min-width: 240px;
}

.earth-search-dropdown {
  position: absolute;
  top: calc(100% + 4px);
  left: 0;
  right: 0;
  z-index: 30;
  background: #ffffff;
  border: 1px solid #cbd5e1;
  border-radius: 6px;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.18);
  overflow: hidden;
}

.dropdown-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 10px;
  font-size: 12px;
  font-weight: 600;
  color: #475569;
  background: #f1f5f9;
  border-bottom: 1px solid #e2e8f0;
}

.dropdown-error {
  padding: 8px 10px;
  font-size: 12px;
  color: #d97706;
  line-height: 1.5;
}

.dropdown-list {
  list-style: none;
  margin: 0;
  padding: 0;
  max-height: 220px;
  overflow-y: auto;
}

.dropdown-item {
  padding: 7px 10px;
  cursor: pointer;
  border-bottom: 1px solid #f1f5f9;
}

.dropdown-item:hover {
  background: #eff6ff;
}

.item-name {
  font-size: 12.5px;
  font-weight: 600;
  color: #0f172a;
}

.item-sub {
  font-size: 11px;
  color: #64748b;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.measure-mode-row {
  justify-content: space-between;
}

.mode-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.mode-label {
  font-size: 12px;
  font-weight: 600;
  color: #475569;
}

.earth-map-viewport {
  position: relative;
  flex: 1;
  min-height: 240px;
  background: #0b1322;
  overflow: hidden;
  touch-action: none;
  cursor: grab;
}

.earth-map-viewport:active {
  cursor: grabbing;
}

.earth-map-viewport.is-measure-cursor {
  cursor: crosshair;
}

.tile-layer {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.tile-layer-fallback {
  z-index: 1;
  opacity: 0.75;
}

.tile-layer-main {
  z-index: 2;
}

.map-tile {
  position: absolute;
  top: 0;
  left: 0;
  user-select: none;
  pointer-events: none;
  will-change: transform;
}

.measure-svg-layer {
  position: absolute;
  inset: 0;
  z-index: 5;
  pointer-events: auto;
}

.svg-vertex-handle {
  cursor: move;
}

.earth-user-loc-pulse {
  transform-box: fill-box;
  transform-origin: center;
  animation: earthUserLocPulse 2.1s ease-out infinite;
}

@keyframes earthUserLocPulse {
  0% {
    transform: scale(0.55);
    opacity: 0.9;
  }
  75% {
    transform: scale(1.35);
    opacity: 0;
  }
  100% {
    transform: scale(1.35);
    opacity: 0;
  }
}

.tile-warning-banner {
  position: absolute;
  top: 10px;
  left: 12px;
  right: 76px;
  z-index: 15;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 8px 12px;
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.88);
  border: 1px solid rgba(251, 191, 36, 0.55);
  color: #f8fafc;
  font-size: 12px;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.35);
}

.earth-zoom-controls {
  position: absolute;
  right: 12px;
  bottom: 24px;
  z-index: 16;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.compass-pill {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: rgba(15, 23, 42, 0.84);
  border: 1px solid rgba(148, 163, 184, 0.45);
  color: #f8fafc;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 800;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.3);
}

.compass-n {
  color: #f87171;
}

.zoom-stack {
  display: flex;
  flex-direction: column;
  background: rgba(15, 23, 42, 0.86);
  border: 1px solid rgba(148, 163, 184, 0.4);
  border-radius: 8px;
  overflow: hidden;
  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.35);
}

.zoom-btn {
  width: 34px;
  height: 32px;
  border: none;
  background: transparent;
  color: #f8fafc;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
}

.zoom-btn:hover:not(:disabled) {
  background: rgba(59, 130, 246, 0.35);
}

.zoom-btn:disabled {
  opacity: 0.38;
  cursor: not-allowed;
}

.zoom-level-pill {
  padding: 3px 2px;
  text-align: center;
  font-size: 10.5px;
  font-weight: 700;
  color: #93c5fd;
  background: rgba(30, 58, 138, 0.45);
  border-top: 1px solid rgba(148, 163, 184, 0.25);
  border-bottom: 1px solid rgba(148, 163, 184, 0.25);
  font-variant-numeric: tabular-nums;
}

.roof-zoom-btn {
  padding: 4px 7px;
  border-radius: 6px;
  border: 1px solid rgba(96, 165, 250, 0.55);
  background: rgba(29, 78, 216, 0.88);
  color: #ffffff;
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.3);
}

.roof-zoom-btn:hover {
  background: #2563eb;
}

.earth-hud-bottom-left {
  position: absolute;
  left: 12px;
  bottom: 10px;
  z-index: 16;
  display: flex;
  flex-direction: column;
  gap: 4px;
  pointer-events: none;
}

.scale-bar-wrap {
  display: inline-flex;
  flex-direction: column;
  align-items: flex-start;
  width: fit-content;
  padding: 3px 7px 4px;
  border-radius: 4px;
  background: rgba(15, 23, 42, 0.72);
  color: #f8fafc;
}

.scale-label {
  font-size: 10.5px;
  font-weight: 600;
  margin-bottom: 2px;
  font-variant-numeric: tabular-nums;
}

.scale-line {
  height: 5px;
  border-left: 2px solid #f8fafc;
  border-right: 2px solid #f8fafc;
  border-bottom: 2px solid #f8fafc;
}

.coord-hud {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 8px;
  border-radius: 4px;
  background: rgba(15, 23, 42, 0.76);
  color: #e2e8f0;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.hud-sep {
  color: #64748b;
}

.hud-overzoom {
  padding: 0 5px;
  border-radius: 3px;
  background: rgba(245, 158, 11, 0.25);
  color: #fcd34d;
  font-weight: 600;
}

.earth-win-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding: 8px 12px;
  background: #f8fafc;
  border-top: 1px solid #e2e8f0;
  flex-shrink: 0;
}

.measure-readout {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 12px;
  color: #334155;
}

.readout-chip {
  display: inline-flex;
  align-items: center;
  padding: 3px 8px;
  border-radius: 6px;
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  color: #1e3a8a;
  font-variant-numeric: tabular-nums;
}

.readout-chip.is-ew {
  background: #ecfdf5;
  border-color: #a7f3d0;
  color: #065f46;
}

.readout-chip.is-ns {
  background: #fffbeb;
  border-color: #fde68a;
  color: #92400e;
}

.readout-sub {
  color: #64748b;
  font-size: 12px;
}

.readout-empty {
  color: #64748b;
  font-size: 12px;
}

.footer-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.earth-win-resize-handle {
  position: absolute;
  right: 2px;
  bottom: 2px;
  width: 14px;
  height: 14px;
  z-index: 20;
  cursor: nwse-resize;
  background: linear-gradient(
    135deg,
    transparent 45%,
    #94a3b8 45%,
    #94a3b8 58%,
    transparent 58%,
    transparent 74%,
    #94a3b8 74%,
    #94a3b8 88%,
    transparent 88%
  );
}

@media (max-width: 768px) {
  .earth-window.is-maximized {
    inset: 4px !important;
    border-radius: 10px;
  }
  .earth-win-header {
    padding: 8px 10px;
  }
  .earth-toolbar {
    padding: 6px 8px;
    gap: 6px;
  }
  .toolbar-row {
    gap: 6px;
  }
  .toolbar-row :deep(.el-radio-group) {
    max-width: 100%;
    flex-wrap: nowrap;
    overflow-x: auto;
    scrollbar-width: none;
    -webkit-overflow-scrolling: touch;
  }
  .toolbar-row :deep(.el-radio-group::-webkit-scrollbar) {
    display: none;
  }
  .toolbar-row :deep(.el-radio-button) {
    flex-shrink: 0;
  }
  .hide-on-xs,
  .btn-label {
    display: none;
  }
  .earth-search-box {
    min-width: 100%;
  }
  .earth-win-footer {
    padding: 8px 10px calc(8px + env(safe-area-inset-bottom));
  }
  .earth-minimized-dock {
    max-width: calc(100vw - 24px);
    right: 12px;
    bottom: calc(12px + env(safe-area-inset-bottom));
  }
}
</style>
