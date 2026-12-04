<template>
  <div class="gis-home-page" :style="layoutCssVars">
    <!-- Three.js WebGL + CSS2D 视口容器 -->
    <div
      ref="viewportRef"
      class="gis-viewport"
      @dblclick="handleViewportDblClick"
      @pointermove="handleViewportPointerMove"
    ></div>

    <!-- 可配置大屏顶部标题栏 -->
    <header v-if="headerVisible" class="gis-screen-header">
      <div class="screen-header-left">
        <span class="header-pulse-dot"></span>
        <div class="header-title-group">
          <h1 class="header-main-title">{{ gisConfig.screenTitle || '全域综合能源数字孪生驾驶舱' }}</h1>
          <span v-if="gisConfig.screenSubtitle" class="header-sub-title">{{ gisConfig.screenSubtitle }}</span>
        </div>
      </div>
      <div class="screen-header-right">
        <span v-if="gisConfig.autoRefreshSeconds > 0" class="header-refresh-badge">
          {{ gisConfig.autoRefreshSeconds }}s 自动同步
        </span>
        <span v-if="gisConfig.showLiveClock" class="header-clock tabular-nums">
          {{ liveClockText }}
        </span>
        <button
          v-if="isBigScreen"
          type="button"
          class="header-exit-btn"
          @click="handleToggleBigScreen"
        >
          退出大屏
        </button>
      </div>
    </header>

    <!-- 直接地图落点拾取提示条 -->
    <div v-if="pickModeProject" class="gis-pick-banner">
      <span>请在 3D 地图上点击「{{ pickModeProject.projectName }}」的实际位置（按 ESC 取消）</span>
      <button type="button" class="notice-action-btn" @click="cancelMapPickMode(true)">
        返回弹窗
      </button>
    </div>

    <!-- 天地图密钥未配置或网络异常提示横幅 -->
    <div v-else-if="bannerNotice" class="gis-notice-banner">
      <span>{{ bannerNotice }}</span>
      <button
        v-if="effectiveBasemap !== 'offline'"
        type="button"
        class="notice-action-btn"
        @click="handleBasemapChange('offline')"
      >
        切换离线底图
      </button>
      <button type="button" class="notice-close-btn" @click="bannerNotice = ''">×</button>
    </div>

    <!-- 左上：核心 KPI -->
    <HomeKpiBar
      v-if="kpiVisible"
      :overview="overview"
      :cards="gisConfig.enabledKpiCards"
      @filter-unlocated="handleFilterUnlocated"
    />

    <!-- KPI 下方：三维指标切换胶囊 + 省域下钻面包屑 -->
    <div v-if="dimBarVisible || activeProvince" class="home-dimension-bar">
      <div v-if="dimBarVisible" class="metric-pill-group">
        <button
          v-for="m in visibleMetricModes"
          :key="m.id"
          type="button"
          :class="['metric-pill-btn', { active: metricMode === m.id }]"
          :style="metricMode === m.id ? { borderColor: m.color, background: 'rgba(29, 78, 216, 0.72)' } : undefined"
          @click="handleMetricModeChange(m.id)"
        >
          <span class="metric-dot" :style="{ background: m.color }"></span>
          <span>{{ m.label }}</span>
        </button>
      </div>

      <button
        v-if="activeProvince"
        type="button"
        class="province-breadcrumb-pill"
        title="点击返回全国视角"
        @click="handleExitProvince"
      >
        <span>全国 / {{ activeProvince }}</span>
        <span class="crumb-close">×</span>
      </button>
    </div>

    <!-- 左下：省域 / 省内地市分布 Top N 与图例 -->
    <HomeProvincePanel
      v-if="gisConfig.showProvincePanel"
      :provinces="overview.provinceTop5"
      :cities="overview.cityTop5"
      :active-province="activeProvince"
      :top-n="gisConfig.provinceTopN"
      @focus-province="handleDrillDownProvince"
      @focus-city="handleFocusCity"
      @exit-province="handleExitProvince"
    />

    <!-- 右侧：项目总览与待重算预警抽屉 -->
    <HomeProjectDrawer
      v-if="gisConfig.showProjectDrawer"
      v-model:keyword="searchKeyword"
      v-model:filter="statusFilter"
      v-model:collapsed="drawerCollapsed"
      :projects="filteredProjects"
      :selected-id="selectedProjectId"
      :stale-count="overview.staleCount"
      :unlocated-count="overview.unlocatedCount"
      :can-edit="canEditProject"
      @select-project="handleSelectProjectFromList"
      @edit-location="openLocationEditor"
    />

    <!-- 地图点位悬浮详情浮窗 -->
    <HomeProjectPopup
      :project="selectedProject"
      :position="popupScreenPos"
      :metrics="selectedProjectMetrics"
      :can-edit="canEditProject"
      :quick-links="quickLinks"
      :show-stats="gisConfig.popupShowStats"
      :show-energy="gisConfig.popupShowEnergy"
      @close="clearSelection"
      @enter-project="handleEnterProject"
      @zoom-to="handleZoomToProject"
      @navigate-module="handleNavigateModule"
      @edit-location="openLocationEditor"
    />

    <!-- 右侧竖排导航工具条（指北针 / 缩放 / 适配视野 / 重置视角 / 全屏大屏） -->
    <div
      v-if="gisConfig.showNavToolbar && !(isPhone && (!drawerCollapsed || Boolean(selectedProject)))"
      class="map-nav-toolbar"
      :style="{ right: navToolbarRight }"
    >
      <button
        type="button"
        class="nav-tool-btn"
        title="指北复位（正北朝上）"
        @click="handleResetNorth"
      >
        <svg
          class="compass-svg"
          viewBox="0 0 24 24"
          width="16"
          height="16"
          :style="{ transform: `rotate(${-bearingDeg}deg)` }"
        >
          <polygon points="12,3 15.5,12 12,10.5 8.5,12" fill="#ef4444" />
          <polygon points="12,21 15.5,12 12,13.5 8.5,12" fill="#93c5fd" />
        </svg>
      </button>
      <button
        type="button"
        class="nav-tool-btn"
        title="放大地图"
        @click="handleZoomStep(0.68)"
      >
        +
      </button>
      <button
        type="button"
        class="nav-tool-btn"
        title="缩小地图"
        @click="handleZoomStep(1.45)"
      >
        −
      </button>
      <button
        type="button"
        class="nav-tool-btn"
        title="适配当前筛选项目视野"
        @click="handleFitFilteredProjects"
      >
        <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2">
          <path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5" />
        </svg>
      </button>
      <button
        type="button"
        class="nav-tool-btn"
        title="重置初始视角"
        @click="handleResetView"
      >
        <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2">
          <path d="M3 12a9 9 0 1 0 3-6.7L3 8" />
          <path d="M3 3v5h5" />
        </svg>
      </button>
      <button
        type="button"
        :class="['nav-tool-btn', { active: isBigScreen }]"
        :title="isBigScreen ? '退出全屏大屏 (ESC)' : '切换全屏大屏模式'"
        @click="handleToggleBigScreen"
      >
        <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2">
          <rect x="3" y="4" width="18" height="14" rx="2" />
          <path d="M8 20h8" />
        </svg>
      </button>
    </div>

    <!-- 右下角 WGS-84 实时坐标与缩放读数 -->
    <div v-if="gisConfig.showCoordReadout && !isMobile" class="coord-status-pill tabular-nums">
      <span>WGS-84</span>
      <span>{{ centerReadout.lng.toFixed(2) }}°E, {{ centerReadout.lat.toFixed(2) }}°N</span>
      <span>Z {{ zoomReadout.toFixed(1) }}</span>
    </div>

    <!-- 项目经纬度与位置快捷补录弹窗 -->
    <el-dialog
      v-model="locationDialogVisible"
      :title="`项目位置维护 · ${editingLocationProject?.projectName || ''}`"
      width="740px"
      append-to-body
      destroy-on-close
    >
      <ProjectLocationPicker v-model="locationDraft" />
      <template #footer>
        <div class="loc-dialog-footer">
          <el-button type="primary" plain @click="startMapPickMode">
            在 3D 地图上点击落点
          </el-button>
          <div style="display: flex; gap: 8px">
            <el-button @click="locationDialogVisible = false">取消</el-button>
            <el-button type="primary" :loading="savingLocation" @click="saveEditedLocation">
              保存定位并飞往
            </el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/store/authStore'
import { useProjectStore } from '@/store/projectStore'
import { useMapConfigStore } from '@/store/mapConfigStore'
import { homeApi, projectApi } from '@/api/loadsim'
import { useViewport } from '@/composables/useViewport'
import { hasValidProjectCoords } from '@/utils/projectLocationUtils'
import {
  DEFAULT_GIS_HOME_CONFIG,
  GIS_QUICK_LINK_OPTIONS,
  normalizeGisHomeConfig
} from '@/utils/mapConfigUtils'
import ProjectLocationPicker from '@/components/ProjectLocationPicker.vue'
import { GeoEngine } from '@/gis/core/GeoEngine'
import { computeBoundsView } from '@/gis/core/coords'
import { BaseMapLayer } from '@/gis/layers/BaseMapLayer'
import { ProvinceBoundaryLayer } from '@/gis/layers/ProvinceBoundaryLayer'
import { ProjectMarkerLayer } from '@/gis/layers/ProjectMarkerLayer'
import { StatBarLayer } from '@/gis/layers/StatBarLayer'
import { TreeFlylineLayer } from '@/gis/layers/TreeFlylineLayer'
import { ModelLayer } from '@/gis/layers/ModelLayer'
import { Tiles3DLayer } from '@/gis/layers/Tiles3DLayer'
import { resolveEffectiveBasemap } from '@/gis/sources/tileSources'
import {
  STAT_METRIC_LIST,
  STAT_METRIC_MODES,
  buildHomeOverview,
  buildProjectTreeFlylines,
  buildStatBarItems,
  filterHomeProjects,
  normalizeProvinceShortName
} from './homeDataUtils'
import HomeKpiBar from './components/HomeKpiBar.vue'
import HomeProvincePanel from './components/HomeProvincePanel.vue'
import HomeProjectDrawer from './components/HomeProjectDrawer.vue'
import HomeProjectPopup from './components/HomeProjectPopup.vue'

defineOptions({ name: 'GisHomeView' })

const router = useRouter()
const authStore = useAuthStore()
const projectStore = useProjectStore()
const mapConfigStore = useMapConfigStore()
const { isMobile, isPhone } = useViewport()

const metricModes = STAT_METRIC_LIST
const viewportRef = ref(null)
const requestedBasemap = ref('satellite')
const effectiveBasemap = ref('offline')
const pitchDeg = ref(34)
const bearingDeg = ref(0)
const clusterEnabled = ref(true)
const labelsVisible = ref(true)
const flylinesVisible = ref(true)
const metricMode = ref('MARKER')
const activeProvince = ref('')
const searchKeyword = ref('')
const statusFilter = ref('ALL')
const drawerCollapsed = ref(isMobile.value)
const selectedProjectId = ref(null)
const popupScreenPos = ref(null)
const bannerNotice = ref('')
const centerReadout = ref({ lng: 105.0, lat: 36.2 })
const zoomReadout = ref(4.3)
const serverOverview = ref(null)
const isBigScreen = ref(false)
const liveClockText = ref('')

const locationDialogVisible = ref(false)
const savingLocation = ref(false)
const editingLocationProject = ref(null)
const pickModeProject = ref(null)
const locationDraft = ref({
  provinceName: '',
  cityName: '',
  districtName: '',
  locationAddress: '',
  longitude: null,
  latitude: null
})

let engine = null
let baseMapLayer = null
let provinceLayer = null
let flylineLayer = null
let statBarLayer = null
let markerLayer = null
let modelLayer = null
let tiles3DLayer = null
let hasInitializedView = false
let lastProvinceHoverAt = 0
let liveClockTimer = null
let autoRefreshTimer = null
let isAutoRefreshing = false

const gisConfig = computed(() => mapConfigStore.gisHomeConfig || DEFAULT_GIS_HOME_CONFIG)

const headerVisible = computed(() => {
  const mode = gisConfig.value.headerDisplayMode
  if (mode === 'ALWAYS') return true
  if (mode === 'BIG_SCREEN_ONLY') return isBigScreen.value
  return false
})

const visibleMetricModes = computed(() => {
  const enabled = Array.isArray(gisConfig.value.enabledMetricModes)
    ? gisConfig.value.enabledMetricModes
    : ['MARKER']
  const list = metricModes.filter((m) => enabled.includes(m.id))
  return list.length > 0 ? list : metricModes.slice(0, 1)
})

const kpiVisible = computed(
  () => Boolean(gisConfig.value.showKpiBar && (gisConfig.value.enabledKpiCards || []).length > 0)
)

const dimBarVisible = computed(
  () => Boolean(gisConfig.value.showDimensionBar && visibleMetricModes.value.length > 0)
)

const layoutCssVars = computed(() => {
  const topOffset = headerVisible.value ? (isMobile.value ? 54 : 58) : 12
  const kpiGap = kpiVisible.value ? (isPhone.value ? 66 : (isMobile.value ? 74 : 70)) : 0
  const dimGap = dimBarVisible.value || activeProvince.value ? (isPhone.value ? 42 : 44) : 0
  return {
    '--gis-top-offset': `${topOffset}px`,
    '--gis-dim-top': `${topOffset + kpiGap}px`,
    '--gis-banner-top': `${topOffset + kpiGap + dimGap}px`
  }
})

const overview = computed(() =>
  buildHomeOverview(projectStore.projects, serverOverview.value, {
    provinceFilter: activeProvince.value,
    topN: gisConfig.value.provinceTopN
  })
)

const filteredProjects = computed(() =>
  filterHomeProjects(projectStore.projects, {
    keyword: searchKeyword.value,
    filter: statusFilter.value,
    provinceFilter: activeProvince.value
  })
)

const canEditProject = computed(() => authStore.hasPermi('loadsim:project:edit'))
const quickLinks = computed(() => {
  const enabled = Array.isArray(gisConfig.value.enabledQuickLinks)
    ? gisConfig.value.enabledQuickLinks
    : []
  return GIS_QUICK_LINK_OPTIONS.filter(
    (item) => enabled.includes(item.id) && authStore.hasPermi(item.perm)
  )
})

const navToolbarRight = computed(() =>
  !isMobile.value && gisConfig.value.showProjectDrawer && !drawerCollapsed.value ? '296px' : '12px'
)

const selectedProject = computed(() => {
  if (!selectedProjectId.value) return null
  return overview.value.locatedProjects.find((p) => p.projectId === selectedProjectId.value) || null
})

const selectedProjectMetrics = computed(() => {
  if (!selectedProjectId.value) return null
  return overview.value.projectMetricsById?.[String(selectedProjectId.value)] || null
})

const getAuthToken = () => {
  if (typeof localStorage === 'undefined') return ''
  return localStorage.getItem('ry_loadsim_token') || ''
}

async function refreshServerOverview() {
  try {
    const res = await homeApi.getOverview()
    serverOverview.value = res?.data || null
  } catch {
    // 首页业务聚合允许在网络波动时降级为项目列表基础指标
  }
}

function syncPopupPosition() {
  if (!engine || !selectedProject.value || !viewportRef.value) {
    if (popupScreenPos.value !== null) {
      popupScreenPos.value = null
    }
    return
  }
  if (isPhone.value) {
    if (!popupScreenPos.value || popupScreenPos.value.x !== 0 || popupScreenPos.value.y !== 0) {
      popupScreenPos.value = { x: 0, y: 0 }
    }
    return
  }
  const activeLayer = metricMode.value === 'MARKER' ? markerLayer : statBarLayer
  const worldPos = activeLayer?.getWorldPositionForProject(selectedProject.value.projectId)
  if (!worldPos) {
    if (popupScreenPos.value !== null) {
      popupScreenPos.value = null
    }
    return
  }
  const screen = engine.worldToScreen(worldPos)
  if (!screen) {
    if (popupScreenPos.value !== null) {
      popupScreenPos.value = null
    }
    return
  }
  const w = viewportRef.value.clientWidth || 800
  const h = viewportRef.value.clientHeight || 600
  if (screen.x < -40 || screen.x > w + 40 || screen.y < -40 || screen.y > h + 40) {
    if (popupScreenPos.value !== null) {
      popupScreenPos.value = null
    }
    return
  }
  const nextX = Math.max(162, Math.min(w - 162, screen.x))
  const minPopupAnchorY = h > 520 ? 390 : 250
  const nextY = Math.max(minPopupAnchorY, Math.min(h - 72, screen.y))
  const curr = popupScreenPos.value
  if (!curr || Math.abs(curr.x - nextX) > 0.5 || Math.abs(curr.y - nextY) > 0.5) {
    popupScreenPos.value = { x: nextX, y: nextY }
  }
}

function getFallbackViewBounds() {
  const cfg = gisConfig.value
  const fallback = {
    lng: cfg.defaultCenterLng,
    lat: cfg.defaultCenterLat,
    distance: cfg.defaultDistanceKm
  }
  if (!cfg.autoFitProjects) {
    return fallback
  }
  return computeBoundsView(overview.value.locatedProjects, fallback)
}

function applyGisHomeConfigToState(rawCfg, { applyCamera = false } = {}) {
  const cfg = normalizeGisHomeConfig(rawCfg)
  requestedBasemap.value = cfg.defaultBasemap
  const src = mapConfigStore.tiandituTileSource
  effectiveBasemap.value = resolveEffectiveBasemap(cfg.defaultBasemap, src)
  baseMapLayer?.setMode(cfg.defaultBasemap, src)

  const allowedModes = cfg.enabledMetricModes || ['MARKER']
  metricMode.value = allowedModes.includes(cfg.defaultMetricMode)
    ? cfg.defaultMetricMode
    : allowedModes[0] || 'MARKER'
  pitchDeg.value = cfg.defaultPitchDeg
  clusterEnabled.value = cfg.defaultClusterEnabled
  labelsVisible.value = cfg.defaultLabelsVisible
  flylinesVisible.value = cfg.defaultFlylinesVisible
  drawerCollapsed.value = isMobile.value ? true : Boolean(cfg.defaultDrawerCollapsed)

  const normalizedProv = normalizeProvinceShortName(cfg.defaultActiveProvince || '')
  activeProvince.value = normalizedProv && normalizedProv !== '未分省' ? normalizedProv : ''

  markerLayer?.setClusterEnabled(clusterEnabled.value)
  markerLayer?.setLabelsVisible(labelsVisible.value)
  statBarLayer?.setLabelsVisible(labelsVisible.value)
  flylineLayer?.setLabelsVisible(labelsVisible.value)
  flylineLayer?.setVisible(flylinesVisible.value)
  provinceLayer?.setVisible(cfg.showProvinceBoundaries)
  provinceLayer?.setOfflineMode(effectiveBasemap.value === 'offline')
  provinceLayer?.setActiveProvince(activeProvince.value)

  syncSceneLayers()

  if (applyCamera && engine) {
    if (activeProvince.value) {
      const provBounds = provinceLayer?.getProvinceBounds(activeProvince.value)
      if (provBounds) {
        engine.flyTo({
          lng: provBounds.lng,
          lat: provBounds.lat,
          distance: provBounds.distance,
          pitchDeg: Math.max(pitchDeg.value, 36),
          durationMs: 650
        })
        return
      }
    }
    const targetBounds = getFallbackViewBounds()
    engine.flyTo({
      lng: targetBounds.lng,
      lat: targetBounds.lat,
      distance: targetBounds.distance,
      pitchDeg: pitchDeg.value,
      azimuthRad: 0,
      durationMs: 650
    })
  }
}

function syncSceneLayers() {
  const located = overview.value.locatedProjects
  markerLayer?.setData(located)
  markerLayer?.setVisible(metricMode.value === 'MARKER')

  const statItems = buildStatBarItems(located, overview.value.projectMetricsById, metricMode.value)
  statBarLayer?.setData(statItems, STAT_METRIC_MODES[metricMode.value] || STAT_METRIC_MODES.PV_CAP)
  statBarLayer?.setVisible(metricMode.value !== 'MARKER')

  const flyData = buildProjectTreeFlylines(projectStore.projects, {
    provinceFilter: activeProvince.value
  })
  flylineLayer?.setFlylineData(flyData)
  flylineLayer?.setVisible(flylinesVisible.value)

  provinceLayer?.setProjectCounts(overview.value.provinceProjectCounts)
  provinceLayer?.setActiveProvince(activeProvince.value)
  provinceLayer?.setOfflineMode(effectiveBasemap.value === 'offline')

  if (
    !hasInitializedView &&
    located.length > 0 &&
    engine &&
    !activeProvince.value &&
    gisConfig.value.autoFitProjects
  ) {
    hasInitializedView = true
    const bounds = getFallbackViewBounds()
    engine.jumpTo({
      lng: bounds.lng,
      lat: bounds.lat,
      distance: bounds.distance,
      pitchDeg: pitchDeg.value
    })
  }
  syncPopupPosition()
}

function handleBasemapChange(mode) {
  requestedBasemap.value = mode
  const src = mapConfigStore.tiandituTileSource
  effectiveBasemap.value = resolveEffectiveBasemap(mode, src)
  bannerNotice.value = ''
  baseMapLayer?.setMode(mode, src)
  provinceLayer?.setOfflineMode(effectiveBasemap.value === 'offline')
}

function handleMetricModeChange(modeId) {
  metricMode.value = modeId
  syncSceneLayers()
}

function handleResetView() {
  activeProvince.value = ''
  provinceLayer?.setActiveProvince('')
  const bounds = getFallbackViewBounds()
  const resetPitch = gisConfig.value.defaultPitchDeg ?? 34
  pitchDeg.value = resetPitch
  engine?.flyTo({
    lng: bounds.lng,
    lat: bounds.lat,
    distance: bounds.distance,
    pitchDeg: resetPitch,
    azimuthRad: 0,
    durationMs: 750
  })
}

function handleFitFilteredProjects() {
  const located = filteredProjects.value.filter((p) => hasValidProjectCoords(p))
  if (located.length === 0) {
    ElMessage.info('当前筛选条件下暂无已定位项目')
    return
  }
  const bounds = computeBoundsView(located, {
    lng: gisConfig.value.defaultCenterLng,
    lat: gisConfig.value.defaultCenterLat,
    distance: gisConfig.value.defaultDistanceKm
  })
  engine?.flyTo({
    lng: bounds.lng,
    lat: bounds.lat,
    distance: bounds.distance,
    pitchDeg: pitchDeg.value,
    durationMs: 680
  })
}

function handleZoomStep(factor) {
  engine?.zoomBy(factor, 240)
}

function handleResetNorth() {
  engine?.resetNorth(360)
}

function handleFilterUnlocated() {
  statusFilter.value = 'UNLOCATED'
  drawerCollapsed.value = false
}

function handleDrillDownProvince(item) {
  const short = normalizeProvinceShortName(item?.shortName || item?.name || '')
  if (!short || short === '未分省') return
  clearSelection()
  activeProvince.value = short
  provinceLayer?.setHoveredProvince('')
  provinceLayer?.setActiveProvince(short)

  const bounds = provinceLayer?.getProvinceBounds(short)
  if (bounds) {
    engine?.flyTo({
      lng: bounds.lng,
      lat: bounds.lat,
      distance: bounds.distance,
      pitchDeg: Math.max(pitchDeg.value, 36),
      durationMs: 720
    })
  } else if (item?.lng != null && item?.lat != null) {
    engine?.flyTo({
      lng: item.lng,
      lat: item.lat,
      distance: 760,
      pitchDeg: 40,
      durationMs: 700
    })
  }
}

function handleExitProvince() {
  if (!activeProvince.value) return
  clearSelection()
  activeProvince.value = ''
  provinceLayer?.setActiveProvince('')
  const bounds = getFallbackViewBounds()
  engine?.flyTo({
    lng: bounds.lng,
    lat: bounds.lat,
    distance: bounds.distance,
    pitchDeg: pitchDeg.value,
    durationMs: 720
  })
}

function handleFocusCity(cityItem) {
  if (cityItem?.lng == null || cityItem?.lat == null) return
  engine?.flyTo({
    lng: cityItem.lng,
    lat: cityItem.lat,
    distance: 240,
    pitchDeg: Math.max(pitchDeg.value, 40),
    durationMs: 680
  })
}

function handleViewportPointerMove(e) {
  if (!engine || !provinceLayer || activeProvince.value || pickModeProject.value) return
  const now = performance.now()
  if (now - lastProvinceHoverAt < 90) return
  lastProvinceHoverAt = now
  const hitProv = engine.pickWith(e.clientX, e.clientY, (rc) => provinceLayer.pickProvinceAtRay(rc))
  provinceLayer.setHoveredProvince(hitProv?.shortName || '')
}

function handleViewportDblClick(e) {
  if (!engine || !provinceLayer || pickModeProject.value) return
  const hitProj = engine.pickAtClientPoint(e.clientX, e.clientY)
  if (hitProj) return
  const hitProv = engine.pickWith(e.clientX, e.clientY, (rc) => provinceLayer.pickProvinceAtRay(rc))
  if (hitProv?.shortName) {
    handleDrillDownProvince(hitProv)
  }
}

function selectAndFlyToProject(project, distance = 120) {
  if (!project) return
  selectedProjectId.value = project.projectId
  markerLayer?.setSelectedId(project.projectId)
  statBarLayer?.setSelectedId(project.projectId)
  projectStore.setCurrentProjectId(project.projectId)
  engine?.flyTo({
    lng: Number(project.longitude),
    lat: Number(project.latitude),
    distance,
    pitchDeg: Math.max(pitchDeg.value, 38),
    durationMs: 680
  })
  syncPopupPosition()
}

function handleSelectProjectFromList(project) {
  if (!project) return
  if (isMobile.value) {
    drawerCollapsed.value = true
  }
  if (!hasValidProjectCoords(project)) {
    projectStore.setCurrentProjectId(project.projectId)
    if (canEditProject.value) {
      openLocationEditor(project)
    } else {
      ElMessage.info(`项目「${project.projectName}」尚未设置地理坐标，可在“项目树形管理”中补充位置信息`)
    }
    return
  }
  selectAndFlyToProject(project, 180)
}

function handleZoomToProject(project) {
  if (!hasValidProjectCoords(project)) return
  selectAndFlyToProject(project, 26)
}

function handleEnterProject(project) {
  if (!project) return
  projectStore.setCurrentProjectId(project.projectId)
  router.push('/loadsim/project-manage')
}

function handleNavigateModule(path, project) {
  if (!path) return
  if (project?.projectId) {
    projectStore.setCurrentProjectId(project.projectId)
  }
  router.push(path)
}

function clearSelection() {
  selectedProjectId.value = null
  popupScreenPos.value = null
  markerLayer?.setSelectedId(null)
  statBarLayer?.setSelectedId(null)
}

function openLocationEditor(project) {
  if (!project) return
  pickModeProject.value = null
  engine?.setCursorOverride(null)
  editingLocationProject.value = project
  locationDraft.value = {
    provinceName: project.provinceName || '',
    cityName: project.cityName || '',
    districtName: project.districtName || '',
    locationAddress: project.locationAddress || '',
    longitude: hasValidProjectCoords(project) ? Number(project.longitude) : null,
    latitude: hasValidProjectCoords(project) ? Number(project.latitude) : null
  }
  locationDialogVisible.value = true
}

function startMapPickMode() {
  if (!editingLocationProject.value) return
  pickModeProject.value = editingLocationProject.value
  locationDialogVisible.value = false
  engine?.setCursorOverride('crosshair')
  ElMessage.info('请直接在 3D 地图上左键点击目标位置完成落点')
}

function cancelMapPickMode(reopenDialog = true) {
  pickModeProject.value = null
  engine?.setCursorOverride(null)
  if (reopenDialog && editingLocationProject.value) {
    locationDialogVisible.value = true
  }
}

async function saveEditedLocation() {
  const target = editingLocationProject.value
  if (!target) return
  const draft = locationDraft.value || {}
  const lng = Number(draft.longitude)
  const lat = Number(draft.latitude)
  if (!Number.isFinite(lng) || !Number.isFinite(lat) || (Math.abs(lng) < 1e-6 && Math.abs(lat) < 1e-6)) {
    ElMessage.warning('请先选择城市预设、在地图点击或输入有效的 WGS-84 经纬度坐标')
    return
  }

  savingLocation.value = true
  try {
    const res = await projectApi.update({
      projectId: target.projectId,
      provinceName: draft.provinceName || '',
      cityName: draft.cityName || '',
      districtName: draft.districtName || '',
      locationAddress: draft.locationAddress || '',
      longitude: Math.round(lng * 1000000) / 1000000,
      latitude: Math.round(lat * 1000000) / 1000000
    })
    const updatedProj = res?.data || {
      ...target,
      ...draft,
      longitude: lng,
      latitude: lat
    }
    locationDialogVisible.value = false
    await Promise.all([projectStore.fetchProjects(), refreshServerOverview()])
    if (statusFilter.value === 'UNLOCATED') {
      statusFilter.value = 'ALL'
    }
    ElMessage.success(`项目「${target.projectName}」坐标已保存并定位到地图`)
    selectAndFlyToProject(updatedProj, 120)
  } finally {
    savingLocation.value = false
  }
}

function applyBigScreenBodyClass(active) {
  if (typeof document === 'undefined') return
  document.body.classList.toggle('gis-big-screen-mode', Boolean(active))
}

async function handleToggleBigScreen() {
  const next = !isBigScreen.value
  isBigScreen.value = next
  applyBigScreenBodyClass(next)
  if (typeof document !== 'undefined') {
    if (next) {
      if (document.documentElement?.requestFullscreen && !document.fullscreenElement) {
        try {
          await document.documentElement.requestFullscreen()
        } catch {
          // 浏览器拒绝原生全屏时保留页面级沉浸大屏态
        }
      }
    } else if (document.fullscreenElement && document.exitFullscreen) {
      try {
        await document.exitFullscreen()
      } catch {
        // ignore
      }
    }
  }
}

function onFullscreenChange() {
  if (typeof document === 'undefined') return
  if (!document.fullscreenElement && isBigScreen.value) {
    isBigScreen.value = false
    applyBigScreenBodyClass(false)
  }
}

function onGlobalKeyDown(e) {
  if (e.key !== 'Escape') return
  if (pickModeProject.value) {
    cancelMapPickMode(true)
    return
  }
  if (isBigScreen.value) {
    handleToggleBigScreen()
  }
}

function formatClockNow() {
  const now = new Date()
  const pad = (n) => String(n).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())} ${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}`
}

function syncClockTimer() {
  if (liveClockTimer) {
    clearInterval(liveClockTimer)
    liveClockTimer = null
  }
  if (headerVisible.value && gisConfig.value.showLiveClock) {
    liveClockText.value = formatClockNow()
    liveClockTimer = setInterval(() => {
      liveClockText.value = formatClockNow()
    }, 1000)
  }
}

function syncAutoRefreshTimer() {
  if (autoRefreshTimer) {
    clearInterval(autoRefreshTimer)
    autoRefreshTimer = null
  }
  const sec = Number(gisConfig.value.autoRefreshSeconds || 0)
  if (!Number.isFinite(sec) || sec <= 0) return
  autoRefreshTimer = setInterval(async () => {
    if (typeof document !== 'undefined' && document.hidden) return
    if (isAutoRefreshing) return
    isAutoRefreshing = true
    try {
      await Promise.all([projectStore.fetchProjects(), refreshServerOverview()])
    } catch {
      // 后台自动同步忽略偶发网络波动
    } finally {
      isAutoRefreshing = false
    }
  }, sec * 1000)
}

onMounted(async () => {
  if (typeof document !== 'undefined') {
    document.addEventListener('fullscreenchange', onFullscreenChange)
    window.addEventListener('keydown', onGlobalKeyDown)
  }

  await Promise.all([mapConfigStore.fetchRuntimeConfig(), refreshServerOverview()])
  applyGisHomeConfigToState(gisConfig.value, { applyCamera: false })
  syncClockTimer()
  syncAutoRefreshTimer()

  const tileSource = mapConfigStore.tiandituTileSource
  effectiveBasemap.value = resolveEffectiveBasemap(requestedBasemap.value, tileSource)
  if (!tileSource.configured) {
    bannerNotice.value = '当前未配置或已停用天地图密钥，已自动切换为离线经纬底图（可在“运维管理 → 地图管理”配置）'
  }

  const initialBounds = getFallbackViewBounds()

  engine = new GeoEngine(viewportRef.value, {
    initialCenter: {
      lng: initialBounds.lng,
      lat: initialBounds.lat,
      distance: initialBounds.distance,
      pitchDeg: pitchDeg.value
    },
    onCameraMove: ({ center, zoom, pitchDeg: curPitch, bearingDeg: curBearing }) => {
      if (
        Math.abs(centerReadout.value.lng - center.lng) > 0.005 ||
        Math.abs(centerReadout.value.lat - center.lat) > 0.005
      ) {
        centerReadout.value = center
      }
      if (Math.abs(zoomReadout.value - zoom) > 0.04) {
        zoomReadout.value = zoom
      }
      if (Math.abs(pitchDeg.value - curPitch) >= 1) {
        pitchDeg.value = curPitch
      }
      if (curBearing != null && Math.abs(bearingDeg.value - curBearing) >= 1) {
        bearingDeg.value = curBearing
      }
      syncPopupPosition()
    },
    onHover: (hit) => {
      if (pickModeProject.value) return
      const pid = hit?.type === 'project' ? hit.project.projectId : null
      markerLayer?.setHoveredId(pid)
      statBarLayer?.setHoveredId(pid)
    },
    onPick: (hit, pointer) => {
      if (pickModeProject.value && pointer) {
        const picked = engine?.pickGroundLngLatAtClientPoint(pointer.clientX, pointer.clientY)
        if (!picked) {
          ElMessage.warning('未能解析有效地理坐标，请点击地图区域或按 ESC 返回')
          return
        }
        locationDraft.value = {
          ...(locationDraft.value || {}),
          longitude: picked.lng,
          latitude: picked.lat
        }
        cancelMapPickMode(true)
        ElMessage.success(`已拾取坐标：${picked.lng.toFixed(4)}°E, ${picked.lat.toFixed(4)}°N，请确认后保存`)
        return
      }
      if (hit?.type === 'project') {
        selectAndFlyToProject(hit.project, 180)
      } else {
        clearSelection()
      }
    }
  })

  baseMapLayer = new BaseMapLayer({
    mode: requestedBasemap.value,
    tileSource,
    getAuthToken,
    useExternalProvinceOffline: true,
    onModeChange: (eff) => {
      effectiveBasemap.value = eff
      provinceLayer?.setOfflineMode(eff === 'offline')
    },
    onTileRecover: () => {
      bannerNotice.value = ''
    },
    onTileError: (err) => {
      if (effectiveBasemap.value !== 'offline') {
        if (err?.tileErrorKind === 'auth_error') {
          bannerNotice.value = '天地图密钥鉴权失败或配额受限，请检查运维地图配置中的 tk 与域名白名单'
        } else if (err?.tileErrorKind === 'rate_limit') {
          bannerNotice.value = '天地图瓦片请求频率受限，系统正在自动重试，请稍候或切换离线底图'
        } else {
          bannerNotice.value = '天地图在线瓦片请求异常，请检查外网连通性或密钥配额（可切换离线底图继续浏览）'
        }
      }
    }
  })

  provinceLayer = new ProvinceBoundaryLayer({
    offlineMode: effectiveBasemap.value === 'offline'
  })
  provinceLayer.setVisible(gisConfig.value.showProvinceBoundaries)

  flylineLayer = new TreeFlylineLayer({
    labelsVisible: labelsVisible.value
  })

  statBarLayer = new StatBarLayer({
    labelsVisible: labelsVisible.value
  })

  markerLayer = new ProjectMarkerLayer({
    clusterEnabled: clusterEnabled.value,
    labelsVisible: labelsVisible.value,
    onClusterClick: ({ lng, lat, expansionZoom }) => {
      const dist = Math.max(12, Math.min(3200, Math.pow(2, 16.4 - (expansionZoom || 8))))
      engine?.flyTo({ lng, lat, distance: dist, durationMs: 620 })
    }
  })

  // 预留 P3 模型层与 P4 三维城市层，保持场景图层树结构可扩展
  modelLayer = new ModelLayer()
  tiles3DLayer = new Tiles3DLayer()

  engine.addLayer(baseMapLayer)
  engine.addLayer(provinceLayer)
  engine.addLayer(tiles3DLayer)
  engine.addLayer(modelLayer)
  engine.addLayer(flylineLayer)
  engine.addLayer(statBarLayer)
  engine.addLayer(markerLayer)

  if (activeProvince.value) {
    const provBounds = provinceLayer.getProvinceBounds(activeProvince.value)
    if (provBounds) {
      engine.jumpTo({
        lng: provBounds.lng,
        lat: provBounds.lat,
        distance: provBounds.distance,
        pitchDeg: Math.max(pitchDeg.value, 36)
      })
    }
    hasInitializedView = true
  } else {
    hasInitializedView = !gisConfig.value.autoFitProjects || overview.value.locatedProjects.length > 0
  }
  syncSceneLayers()
})

watch(
  () => [
    overview.value.locatedProjects,
    overview.value.provinceProjectCounts,
    overview.value.projectMetricsById,
    activeProvince.value
  ],
  () => {
    syncSceneLayers()
  }
)

watch(
  () => [
    headerVisible.value,
    gisConfig.value.showLiveClock
  ],
  () => {
    syncClockTimer()
  }
)

watch(
  () => gisConfig.value.autoRefreshSeconds,
  () => {
    syncAutoRefreshTimer()
  }
)

watch(
  () => mapConfigStore.gisHomeConfig,
  (nextCfg) => {
    if (!engine) return
    applyGisHomeConfigToState(nextCfg, { applyCamera: false })
  },
  { deep: true }
)

watch(
  () => [
    mapConfigStore.tiandituConfigured,
    mapConfigStore.tiandituProxyEnabled,
    mapConfigStore.tiandituTileProxyBase,
    mapConfigStore.tiandituTk
  ],
  () => {
    const src = mapConfigStore.tiandituTileSource
    effectiveBasemap.value = resolveEffectiveBasemap(requestedBasemap.value, src)
    baseMapLayer?.setMode(requestedBasemap.value, src)
    provinceLayer?.setOfflineMode(effectiveBasemap.value === 'offline')
  }
)

onBeforeUnmount(() => {
  if (liveClockTimer) {
    clearInterval(liveClockTimer)
    liveClockTimer = null
  }
  if (autoRefreshTimer) {
    clearInterval(autoRefreshTimer)
    autoRefreshTimer = null
  }
  if (typeof document !== 'undefined') {
    document.removeEventListener('fullscreenchange', onFullscreenChange)
    window.removeEventListener('keydown', onGlobalKeyDown)
    if (document.fullscreenElement && document.exitFullscreen) {
      document.exitFullscreen().catch(() => {})
    }
  }
  applyBigScreenBodyClass(false)
  engine?.dispose()
  engine = null
  baseMapLayer = null
  provinceLayer = null
  flylineLayer = null
  statBarLayer = null
  markerLayer = null
  modelLayer = null
  tiles3DLayer = null
})
</script>

<style scoped>
.gis-home-page {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
  background: #040c1f;
}

.gis-viewport {
  position: relative;
  width: 100%;
  height: 100%;
}

.gis-screen-header {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 46px;
  padding: 0 18px;
  z-index: 16;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  background: linear-gradient(
    90deg,
    rgba(4, 14, 36, 0.92) 0%,
    rgba(11, 34, 78, 0.86) 50%,
    rgba(4, 14, 36, 0.92) 100%
  );
  border-bottom: 1px solid rgba(56, 189, 248, 0.35);
  box-shadow: 0 6px 24px rgba(2, 8, 22, 0.55);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  pointer-events: auto;
}

.screen-header-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.header-pulse-dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: #38bdf8;
  box-shadow: 0 0 12px rgba(56, 189, 248, 0.95);
  flex-shrink: 0;
}

.header-title-group {
  display: flex;
  align-items: baseline;
  gap: 10px;
  min-width: 0;
}

.header-main-title {
  margin: 0;
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.04em;
  color: #f8fafc;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.header-sub-title {
  font-size: 12px;
  color: rgba(147, 197, 253, 0.86);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.screen-header-right {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.header-refresh-badge {
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(16, 185, 129, 0.16);
  border: 1px solid rgba(52, 211, 153, 0.45);
  color: #6ee7b7;
  font-size: 11px;
}

.header-clock {
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  font-size: 13px;
  font-weight: 600;
  color: #bae6fd;
}

.header-exit-btn {
  border: 1px solid rgba(96, 165, 250, 0.45);
  background: rgba(30, 58, 138, 0.6);
  color: #e0f2fe;
  border-radius: 6px;
  padding: 3px 10px;
  font-size: 12px;
  cursor: pointer;
}

.header-exit-btn:hover {
  background: rgba(37, 99, 235, 0.85);
  color: #ffffff;
}

.home-dimension-bar {
  position: absolute;
  top: var(--gis-dim-top, 82px);
  left: 12px;
  z-index: 12;
  max-width: calc(100% - 300px);
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  pointer-events: none;
}

.metric-pill-group {
  pointer-events: auto;
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  padding: 4px 6px;
  border-radius: 10px;
  background: rgba(6, 20, 46, 0.8);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  border: 1px solid rgba(96, 165, 250, 0.24);
  box-shadow: 0 6px 18px rgba(2, 8, 22, 0.42);
}

.metric-pill-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: 1px solid transparent;
  background: transparent;
  color: #cbd5e1;
  border-radius: 7px;
  padding: 4px 9px;
  font-size: 12px;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, border-color 0.15s ease;
}

.metric-pill-btn:hover {
  background: rgba(59, 130, 246, 0.22);
  color: #ffffff;
}

.metric-pill-btn.active {
  color: #ffffff;
  font-weight: 600;
}

.metric-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}

.province-breadcrumb-pill {
  pointer-events: auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  border-radius: 999px;
  border: 1px solid rgba(56, 189, 248, 0.65);
  background: rgba(14, 116, 144, 0.42);
  backdrop-filter: blur(10px);
  color: #e0f2fe;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.province-breadcrumb-pill:hover {
  background: rgba(14, 116, 144, 0.68);
  color: #ffffff;
}

.crumb-close {
  font-size: 14px;
  line-height: 1;
}

.gis-notice-banner,
.gis-pick-banner {
  position: absolute;
  top: var(--gis-banner-top, 124px);
  left: 50%;
  transform: translateX(-50%);
  z-index: 16;
  max-width: min(560px, calc(100% - 316px));
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 12px;
  border-radius: 999px;
  background: rgba(15, 37, 84, 0.9);
  border: 1px solid rgba(251, 191, 36, 0.45);
  color: #fde68a;
  font-size: 12px;
  backdrop-filter: blur(10px);
}

.gis-pick-banner {
  background: rgba(29, 78, 216, 0.92);
  border-color: rgba(147, 197, 253, 0.78);
  color: #ffffff;
}

@media (max-width: 768px) {
  .gis-screen-header {
    padding: 0 10px;
  }
  .header-sub-title,
  .header-refresh-badge {
    display: none;
  }
  .header-main-title {
    font-size: 14px;
  }
  .home-dimension-bar {
    top: var(--gis-dim-top, 120px);
    left: 10px;
    right: 10px;
    max-width: none;
    flex-wrap: nowrap;
    overflow-x: auto;
    scrollbar-width: none;
    pointer-events: auto;
    -webkit-overflow-scrolling: touch;
  }
  .home-dimension-bar::-webkit-scrollbar {
    display: none;
  }
  .metric-pill-group {
    flex-wrap: nowrap;
    flex-shrink: 0;
  }
  .metric-pill-btn {
    white-space: nowrap;
  }
  .province-breadcrumb-pill {
    flex-shrink: 0;
    white-space: nowrap;
  }
  .gis-notice-banner,
  .gis-pick-banner {
    top: var(--gis-banner-top, 162px);
    max-width: calc(100% - 20px);
    border-radius: 12px;
    flex-wrap: wrap;
    justify-content: center;
    text-align: center;
  }
  .map-nav-toolbar {
    bottom: calc(14px + env(safe-area-inset-bottom));
    right: 10px !important;
  }
  .loc-dialog-footer > div {
    flex-wrap: wrap;
  }
}

.notice-action-btn {
  border: 1px solid rgba(251, 191, 36, 0.5);
  background: rgba(245, 158, 11, 0.22);
  color: #fef3c7;
  border-radius: 6px;
  padding: 2px 8px;
  font-size: 12px;
  cursor: pointer;
}

.notice-close-btn {
  border: none;
  background: transparent;
  color: #fde68a;
  font-size: 15px;
  line-height: 1;
  cursor: pointer;
}

.map-nav-toolbar {
  position: absolute;
  bottom: 46px;
  z-index: 14;
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: right 0.2s ease;
}

.nav-tool-btn {
  width: 36px;
  height: 36px;
  border-radius: 10px;
  border: 1px solid rgba(96, 165, 250, 0.3);
  background: rgba(6, 20, 46, 0.85);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  color: #dbeafe;
  font-size: 16px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  box-shadow: 0 6px 18px rgba(2, 8, 22, 0.45);
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.nav-tool-btn:hover {
  background: rgba(37, 99, 235, 0.75);
  border-color: rgba(147, 197, 253, 0.75);
  color: #ffffff;
}

.nav-tool-btn.active {
  background: #2563eb;
  border-color: #93c5fd;
  color: #ffffff;
}

.compass-svg {
  transition: transform 0.1s linear;
}

.coord-status-pill {
  position: absolute;
  right: 12px;
  bottom: 12px;
  z-index: 14;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  border-radius: 8px;
  background: rgba(4, 12, 31, 0.8);
  border: 1px solid rgba(96, 165, 250, 0.24);
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  font-size: 12px;
  color: rgba(191, 219, 254, 0.85);
}

@media (max-width: 1280px) {
  .coord-status-pill {
    display: none;
  }
}

.loc-dialog-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

:deep(.gis-cluster-badge) {
  pointer-events: auto;
  min-width: 30px;
  height: 30px;
  padding: 0 8px;
  border-radius: 999px;
  border: 1.5px solid #bfdbfe;
  background: radial-gradient(circle at 32% 30%, #60a5fa 0%, #1d4ed8 100%);
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
  box-shadow: 0 0 14px rgba(59, 130, 246, 0.72);
  transition: transform 0.15s ease;
}

:deep(.gis-cluster-badge:hover) {
  transform: scale(1.12);
}

:deep(.gis-marker-label) {
  pointer-events: none;
  padding: 2px 8px;
  border-radius: 6px;
  background: rgba(6, 20, 46, 0.82);
  border: 1px solid rgba(96, 165, 250, 0.38);
  color: #f8fafc;
  font-size: 12px;
  font-weight: 500;
  white-space: nowrap;
  box-shadow: 0 4px 12px rgba(2, 8, 22, 0.45);
}

:deep(.gis-marker-label.is-selected) {
  background: rgba(29, 78, 216, 0.92);
  border-color: rgba(147, 197, 253, 0.92);
  font-weight: 600;
}

:deep(.gis-stat-label) {
  pointer-events: none;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(6, 20, 46, 0.86);
  border: 1px solid rgba(56, 189, 248, 0.45);
  color: #f8fafc;
  font-size: 12px;
  white-space: nowrap;
  box-shadow: 0 4px 12px rgba(2, 8, 22, 0.48);
}

:deep(.gis-stat-label .stat-name) {
  font-weight: 500;
}

:deep(.gis-stat-label .stat-val) {
  font-weight: 700;
  color: #7dd3fc;
}

:deep(.gis-stat-label.is-selected) {
  background: rgba(29, 78, 216, 0.94);
  border-color: rgba(147, 197, 253, 0.95);
}
</style>
