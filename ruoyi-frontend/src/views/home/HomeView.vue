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
        <button
          type="button"
          class="header-menu-btn"
          title="打开系统导航菜单"
          aria-label="打开系统导航菜单"
          @click="handleOpenNavMenu"
        >
          <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round">
            <line x1="4" y1="7" x2="20" y2="7" />
            <line x1="4" y1="12" x2="20" y2="12" />
            <line x1="4" y1="17" x2="20" y2="17" />
          </svg>
          <span class="header-menu-label">菜单</span>
        </button>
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
          type="button"
          class="header-ghost-btn header-fullscreen-btn"
          @click="handleToggleBigScreen"
        >
          {{ isBigScreen ? '退出全屏' : '全屏' }}
        </button>
        <button
          v-if="hasWorkbenchRoute"
          type="button"
          class="header-workbench-btn"
          @click="handleEnterWorkbench"
        >
          <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round">
            <rect x="3" y="3" width="7" height="7" rx="1.5" />
            <rect x="14" y="3" width="7" height="7" rx="1.5" />
            <rect x="3" y="14" width="7" height="7" rx="1.5" />
            <rect x="14" y="14" width="7" height="7" rx="1.5" />
          </svg>
          <span>{{ hasLastWorkbench ? '返回工作台' : '进入工作台' }}</span>
        </button>
      </div>
    </header>

    <!-- 左上角流式叠放：兜底导航 + 核心 KPI + 三维指标切换胶囊 + 提示横幅（绝不互相遮挡） -->
    <div
      v-if="!headerVisible || kpiVisible || dimBarVisible || activeProvince || pickModeProject || bannerNotice"
      class="home-top-left-stack"
    >
      <div v-if="!headerVisible" class="home-floating-nav">
        <button type="button" class="header-menu-btn" title="打开系统导航菜单" @click="handleOpenNavMenu">
          <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round">
            <line x1="4" y1="7" x2="20" y2="7" />
            <line x1="4" y1="12" x2="20" y2="12" />
            <line x1="4" y1="17" x2="20" y2="17" />
          </svg>
          <span>菜单</span>
        </button>
        <button v-if="hasWorkbenchRoute" type="button" class="header-workbench-btn" @click="handleEnterWorkbench">
          <span>{{ hasLastWorkbench ? '返回工作台' : '进入工作台' }}</span>
        </button>
      </div>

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
          <el-icon class="crumb-close"><Close /></el-icon>
        </button>
      </div>

      <!-- 直接地图落点拾取提示条 -->
      <div v-if="pickModeProject" class="gis-pick-banner">
        <span>请在 3D 地图上点击「{{ pickModeProject.projectName }}」的实际位置（按 ESC 取消）</span>
        <button type="button" class="notice-action-btn" @click="cancelMapPickMode(true)">
          返回弹窗
        </button>
      </div>

      <!-- 底图密钥或网络异常提示横幅 -->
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
        <button type="button" class="notice-close-btn" aria-label="关闭提示" @click="bannerNotice = ''">
          <el-icon :size="14"><Close /></el-icon>
        </button>
      </div>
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
      :building-binding="selectedProjectBuildingBinding"
      @close="clearSelection"
      @enter-project="handleEnterProject"
      @zoom-to="handleZoomToProject"
      @navigate-module="handleNavigateModule"
      @edit-location="openLocationEditor"
      @open-building="handleOpenBuildingViewer"
    />

    <!-- 3D 建筑分层与改造交互视图 -->
    <BuildingViewerOverlay
      v-if="activeBuildingViewer"
      :project="activeBuildingViewer.project"
      :binding="activeBuildingViewer.binding"
      :viewer-config="activeBuildingViewer.viewerConfig"
      :zone-statuses="activeBuildingViewerZoneStatuses"
      :zone-plans="activeBuildingViewerZonePlans"
      :can-edit="authStore.hasPermi(['loadsim:project:edit', 'loadsim:retrofit:edit'])"
      @close="closeBuildingViewer"
      @update-zone-status="handleUpdateBuildingZoneStatus"
      @reset-zone-statuses="handleResetBuildingZoneStatuses"
      @update-zone-plan="handleUpdateBuildingZonePlan"
      @clear-zone-plan="handleClearBuildingZonePlan"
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
        :class="['nav-tool-btn nav-tool-text', { active: pitchDeg >= 20 }]"
        :title="pitchDeg >= 20 ? '切换为正射 2D 俯视视角' : '切换为真 3D 立体俯仰视角'"
        @click="handleToggle3DView"
      >
        {{ pitchDeg >= 20 ? '3D' : '2D' }}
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
      <AmapLocateButton
        class="nav-tool-locate"
        theme="dark"
        size="md"
        :loading="locatingUser"
        :located="Boolean(userLocation)"
        title="查看当前位置"
        @click="handleLocateCurrentPosition"
      />
      <button
        type="button"
        :class="['nav-tool-btn', { active: isBigScreen }]"
        :title="isBigScreen ? '退出浏览器全屏 (ESC)' : '浏览器全屏展示'"
        @click="handleToggleBigScreen"
      >
        <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2">
          <rect x="3" y="4" width="18" height="14" rx="2" />
          <path d="M8 20h8" />
        </svg>
      </button>
    </div>

    <!-- 右下角 WGS-84 实时坐标、缩放与 3D 俯仰角读数 -->
    <div v-if="gisConfig.showCoordReadout && !isMobile" class="coord-status-pill tabular-nums">
      <span>WGS-84</span>
      <span>{{ centerReadout.lng.toFixed(2) }}°E, {{ centerReadout.lat.toFixed(2) }}°N</span>
      <span>Z {{ zoomReadout.toFixed(1) }}</span>
      <span>P {{ pitchDeg }}°</span>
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
import { computed, inject, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { resolveFirstWorkbenchPath } from '@/router'
import { useAuthStore } from '@/store/authStore'
import { useProjectStore } from '@/store/projectStore'
import { useMapConfigStore } from '@/store/mapConfigStore'
import { useBuildingModelStore } from '@/store/buildingModelStore'
import { homeApi, projectApi } from '@/api/loadsim'
import { useViewport } from '@/composables/useViewport'
import { hasValidProjectCoords } from '@/utils/projectLocationUtils'
import {
  DEFAULT_GIS_HOME_CONFIG,
  GIS_QUICK_LINK_OPTIONS,
  normalizeGisHomeConfig
} from '@/utils/mapConfigUtils'
import ProjectLocationPicker from '@/components/ProjectLocationPicker.vue'
import AmapLocateButton from '@/components/map/AmapLocateButton.vue'
import { AMAP_PIN_CURSOR_CSS, locateCurrentPosition } from '@/utils/mapGeolocation'
import { Amap3DEngine } from '@/gis/amap/Amap3DEngine'
import { GeoEngine } from '@/gis/core/GeoEngine'
import { computeBoundsView } from '@/gis/core/coords'
import { BaseMapLayer } from '@/gis/layers/BaseMapLayer'
import { ProvinceBoundaryLayer } from '@/gis/layers/ProvinceBoundaryLayer'
import { ProjectMarkerLayer } from '@/gis/layers/ProjectMarkerLayer'
import { StatBarLayer } from '@/gis/layers/StatBarLayer'
import { TreeFlylineLayer } from '@/gis/layers/TreeFlylineLayer'
import { ModelLayer } from '@/gis/layers/ModelLayer'
import { Tiles3DLayer } from '@/gis/layers/Tiles3DLayer'
import { isAmapBasemap, resolveEffectiveBasemap } from '@/gis/sources/tileSources'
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
import BuildingViewerOverlay from './components/BuildingViewerOverlay.vue'

defineOptions({ name: 'GisHomeView' })

const router = useRouter()
const authStore = useAuthStore()
const projectStore = useProjectStore()
const mapConfigStore = useMapConfigStore()
const buildingModelStore = useBuildingModelStore()
const { isMobile, isPhone } = useViewport()

const metricModes = STAT_METRIC_LIST
const viewportRef = ref(null)
const requestedBasemap = ref('amap_darkblue')
const effectiveBasemap = ref('offline')
const activeEngineType = ref('')
const pitchDeg = ref(48)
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
const activeBuildingViewer = ref(null)
const locatingUser = ref(false)
const userLocation = ref(null)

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
let amapEngine = null
let engineMountToken = 0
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
let buildingOpenTimer = null
let buildingOpenToken = 0
let isViewUnmounted = false

const gisConfig = computed(() => mapConfigStore.gisHomeConfig || DEFAULT_GIS_HOME_CONFIG)
const appShellNav = inject('appShellNav', null)
const hasWorkbenchRoute = computed(() =>
  appShellNav ? Boolean(appShellNav.hasWorkbenchRoute.value) : Boolean(resolveFirstWorkbenchPath(authStore))
)
const hasLastWorkbench = computed(() =>
  appShellNav ? Boolean(appShellNav.hasLastWorkbench.value) : false
)

function handleOpenNavMenu() {
  appShellNav?.openNavDrawer?.()
}

function handleEnterWorkbench() {
  if (appShellNav?.enterWorkbench) {
    appShellNav.enterWorkbench()
    return
  }
  const target = resolveFirstWorkbenchPath(authStore)
  if (target) router.push(target)
}

const amapSource = computed(() => ({
  configured: Boolean(mapConfigStore.configured && mapConfigStore.amapKey),
  amapKey: mapConfigStore.amapKey,
  securityJsCode: mapConfigStore.amapSecurityCode
}))

const headerVisible = computed(() => {
  const mode = gisConfig.value.headerDisplayMode
  if (mode === 'NEVER') return false
  if (mode === 'BIG_SCREEN_ONLY') return isBigScreen.value
  return true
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
  const topOffset = headerVisible.value ? (isMobile.value ? 56 : 58) : 12
  let stackRightGap = '302px'
  if (isMobile.value) {
    stackRightGap = '20px'
  } else if (!gisConfig.value.showProjectDrawer) {
    stackRightGap = '24px'
  } else if (drawerCollapsed.value) {
    stackRightGap = '164px'
  }
  return {
    '--gis-top-offset': `${topOffset}px`,
    '--gis-stack-right-gap': stackRightGap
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
    (item) => enabled.includes(item.id) && authStore.canNavigate(item.path, item.perm)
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

const selectedProjectBuildingBinding = computed(() => {
  if (!selectedProject.value) return null
  return buildingModelStore.resolveBindingForProject(selectedProject.value)
})

const activeBuildingViewerZoneStatuses = computed(() => {
  const active = activeBuildingViewer.value
  if (!active) return {}
  return buildingModelStore.getZoneStatuses(active.binding.id, active.binding.modelId)
})

const activeBuildingViewerZonePlans = computed(() => {
  const active = activeBuildingViewer.value
  if (!active) return {}
  return buildingModelStore.getZonePlans(active.binding.id, active.binding.modelId)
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
  const activeEng = amapEngine || engine
  if (!activeEng || !selectedProject.value || !viewportRef.value) {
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

  let screen = null
  if (amapEngine) {
    screen = amapEngine.lngLatToScreen(
      selectedProject.value.longitude,
      selectedProject.value.latitude
    )
  } else if (engine) {
    const activeLayer = metricMode.value === 'MARKER' ? markerLayer : statBarLayer
    const worldPos = activeLayer?.getWorldPositionForProject(selectedProject.value.projectId)
    if (worldPos) {
      screen = engine.worldToScreen(worldPos)
    }
  }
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

function getActiveProvinceBounds(shortName) {
  if (!shortName) return null
  if (amapEngine) return amapEngine.getProvinceBounds(shortName)
  return provinceLayer?.getProvinceBounds(shortName) || null
}

function getActiveMetricRenderData() {
  const located = overview.value.locatedProjects
  const statItems = buildStatBarItems(located, overview.value.projectMetricsById, metricMode.value)
  const metricMeta = STAT_METRIC_MODES[metricMode.value] || STAT_METRIC_MODES.PV_CAP
  const flyData = buildProjectTreeFlylines(projectStore.projects, {
    provinceFilter: activeProvince.value
  })
  const activeProvValues =
    overview.value.provinceMetricMaps?.[metricMode.value] || overview.value.provinceProjectCounts
  const accentColorHex =
    metricMode.value === 'MARKER' || !metricMeta?.color
      ? 0x2563eb
      : parseInt(String(metricMeta.color).replace('#', ''), 16)
  return { located, statItems, metricMeta, flyData, activeProvValues, accentColorHex }
}

function applyGisHomeConfigToState(rawCfg, { applyCamera = false } = {}) {
  const cfg = normalizeGisHomeConfig(rawCfg)
  requestedBasemap.value = cfg.defaultBasemap
  const src = mapConfigStore.tiandituTileSource
  const nextEffective = resolveEffectiveBasemap(cfg.defaultBasemap, src, amapSource.value)
  effectiveBasemap.value = nextEffective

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

  if (amapEngine) {
    amapEngine.setBasemapStyle(nextEffective)
    amapEngine.setBuildingsVisible(cfg.showBuildings3D)
    amapEngine.setClusterEnabled(clusterEnabled.value)
    amapEngine.setLabelsVisible(labelsVisible.value)
    amapEngine.setFlylinesVisible(flylinesVisible.value)
    amapEngine.setProvinceVisible(cfg.showProvinceBoundaries)
    amapEngine.setActiveProvince(activeProvince.value)
  } else if (engine) {
    baseMapLayer?.setMode(nextEffective, src)
    markerLayer?.setClusterEnabled(clusterEnabled.value)
    markerLayer?.setLabelsVisible(labelsVisible.value)
    statBarLayer?.setLabelsVisible(labelsVisible.value)
    flylineLayer?.setLabelsVisible(labelsVisible.value)
    flylineLayer?.setVisible(flylinesVisible.value)
    provinceLayer?.setVisible(cfg.showProvinceBoundaries)
    provinceLayer?.setOfflineMode(effectiveBasemap.value === 'offline')
    provinceLayer?.setActiveProvince(activeProvince.value)
  }

  syncSceneLayers()

  const activeEng = amapEngine || engine
  if (applyCamera && activeEng) {
    if (activeProvince.value) {
      const provBounds = getActiveProvinceBounds(activeProvince.value)
      if (provBounds) {
        activeEng.flyTo({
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
    activeEng.flyTo({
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
  const { located, statItems, metricMeta, flyData, activeProvValues, accentColorHex } =
    getActiveMetricRenderData()

  if (amapEngine) {
    amapEngine.setProjects(located)
    amapEngine.setMetricMode(metricMode.value)
    amapEngine.setStatBars(statItems, metricMeta)
    amapEngine.setFlylineData(flyData)
    amapEngine.setFlylinesVisible(flylinesVisible.value)
    amapEngine.setProvinceMetricValues(activeProvValues, accentColorHex)
    amapEngine.setActiveProvince(activeProvince.value)
  } else if (engine) {
    markerLayer?.setData(located)
    markerLayer?.setVisible(metricMode.value === 'MARKER')

    statBarLayer?.setData(statItems, metricMeta)
    statBarLayer?.setVisible(metricMode.value !== 'MARKER')

    flylineLayer?.setFlylineData(flyData)
    flylineLayer?.setVisible(flylinesVisible.value)

    provinceLayer?.setMetricValues(activeProvValues, accentColorHex)
    provinceLayer?.setActiveProvince(activeProvince.value)
    provinceLayer?.setOfflineMode(effectiveBasemap.value === 'offline')
  }

  syncBuildingModels()

  const activeEng = amapEngine || engine
  if (
    !hasInitializedView &&
    located.length > 0 &&
    activeEng &&
    !activeProvince.value &&
    gisConfig.value.autoFitProjects
  ) {
    hasInitializedView = true
    const bounds = getFallbackViewBounds()
    activeEng.jumpTo({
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
  const nextEff = resolveEffectiveBasemap(mode, src, amapSource.value)
  effectiveBasemap.value = nextEff
  bannerNotice.value = ''
  if (isAmapBasemap(nextEff) && amapEngine) {
    amapEngine.setBasemapStyle(nextEff)
    return
  }
  if (!isAmapBasemap(nextEff) && engine) {
    baseMapLayer?.setMode(nextEff, src)
    provinceLayer?.setOfflineMode(nextEff === 'offline')
    return
  }
  mountActiveEngine({ preserveCamera: true })
}

function handleMetricModeChange(modeId) {
  metricMode.value = modeId
  syncSceneLayers()
}

function handleResetView() {
  activeProvince.value = ''
  if (amapEngine) {
    amapEngine.setActiveProvince('')
  } else {
    provinceLayer?.setActiveProvince('')
  }
  const bounds = getFallbackViewBounds()
  const resetPitch = gisConfig.value.defaultPitchDeg ?? 48
  pitchDeg.value = resetPitch
  ;(amapEngine || engine)?.flyTo({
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
  ;(amapEngine || engine)?.flyTo({
    lng: bounds.lng,
    lat: bounds.lat,
    distance: bounds.distance,
    pitchDeg: pitchDeg.value,
    durationMs: 680
  })
}

function handleZoomStep(factor) {
  ;(amapEngine || engine)?.zoomBy(factor, 240)
}

function handleResetNorth() {
  ;(amapEngine || engine)?.resetNorth(360)
}

function handleToggle3DView() {
  ;(amapEngine || engine)?.toggle3DView?.()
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
  if (amapEngine) {
    amapEngine.setActiveProvince(short)
  } else {
    provinceLayer?.setHoveredProvince('')
    provinceLayer?.setActiveProvince(short)
  }

  const bounds = getActiveProvinceBounds(short)
  const targetEng = amapEngine || engine
  if (bounds) {
    targetEng?.flyTo({
      lng: bounds.lng,
      lat: bounds.lat,
      distance: bounds.distance,
      pitchDeg: Math.max(pitchDeg.value, 36),
      durationMs: 720
    })
  } else if (item?.lng != null && item?.lat != null) {
    targetEng?.flyTo({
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
  if (amapEngine) {
    amapEngine.setActiveProvince('')
  } else {
    provinceLayer?.setActiveProvince('')
  }
  const bounds = getFallbackViewBounds()
  ;(amapEngine || engine)?.flyTo({
    lng: bounds.lng,
    lat: bounds.lat,
    distance: bounds.distance,
    pitchDeg: pitchDeg.value,
    durationMs: 720
  })
}

function handleFocusCity(cityItem) {
  if (cityItem?.lng == null || cityItem?.lat == null) return
  ;(amapEngine || engine)?.flyTo({
    lng: cityItem.lng,
    lat: cityItem.lat,
    distance: amapEngine ? 28 : 240,
    pitchDeg: Math.max(pitchDeg.value, 45),
    durationMs: 680
  })
}

function handleViewportPointerMove(e) {
  if (!engine || amapEngine || !provinceLayer || activeProvince.value || pickModeProject.value) return
  const now = performance.now()
  if (now - lastProvinceHoverAt < 90) return
  lastProvinceHoverAt = now
  const hitProv = engine.pickWith(e.clientX, e.clientY, (rc) => provinceLayer.pickProvinceAtRay(rc))
  provinceLayer.setHoveredProvince(hitProv?.shortName || '')
}

function handleViewportDblClick(e) {
  if (!engine || amapEngine || !provinceLayer || pickModeProject.value) return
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
  if (amapEngine) {
    amapEngine.setSelectedId(project.projectId)
  } else {
    markerLayer?.setSelectedId(project.projectId)
    statBarLayer?.setSelectedId(project.projectId)
  }
  projectStore.setCurrentProjectId(project.projectId)
  ;(amapEngine || engine)?.flyTo({
    lng: Number(project.longitude),
    lat: Number(project.latitude),
    distance,
    pitchDeg: Math.max(pitchDeg.value, amapEngine ? 48 : 38),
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
  selectAndFlyToProject(project, amapEngine ? 12 : 180)
}

function syncBuildingModels() {
  const specs = buildingModelStore.buildMapModelSpecs(overview.value.locatedProjects)
  if (amapEngine) {
    amapEngine.setBuildingModels(specs)
    amapEngine.setBuildingZoneStatuses(buildingModelStore.zoneStatusByBinding)
  } else if (modelLayer) {
    modelLayer.setModels(specs)
    modelLayer.setZoneStatuses(buildingModelStore.zoneStatusByBinding)
  }
}

function handlePickBuildingHit(hit) {
  if (!hit || hit.projectId == null) return
  const project =
    overview.value.locatedProjects.find((p) => p.projectId === hit.projectId) ||
    projectStore.projects.find((p) => p.projectId === hit.projectId)
  if (!project) return
  const binding = buildingModelStore.resolveBindingForProject(project)
  if (!binding) return

  selectedProjectId.value = project.projectId
  projectStore.setCurrentProjectId(project.projectId)
  if (amapEngine) {
    amapEngine.setSelectedId(project.projectId)
  } else {
    markerLayer?.setSelectedId(project.projectId)
    statBarLayer?.setSelectedId(project.projectId)
  }
  syncPopupPosition()

  if (binding.entry?.clickModelToOpen !== false) {
    handleOpenBuildingViewer(project, binding)
  }
}

async function handleOpenBuildingViewer(project, explicitBinding = null) {
  if (!project) return
  const binding = explicitBinding || buildingModelStore.resolveBindingForProject(project)
  if (!binding) return

  if (buildingOpenTimer) {
    clearTimeout(buildingOpenTimer)
    buildingOpenTimer = null
  }
  const token = ++buildingOpenToken
  const viewerConfig = await buildingModelStore.ensureViewerConfig(binding.modelId)
  if (token !== buildingOpenToken) return

  const focus = binding.focus || {}
  const flyMs = Number(binding.entry?.flyBeforeOpenMs ?? 650)
  const activeEng = amapEngine || engine
  if (activeEng && hasValidProjectCoords(project)) {
    const azRad = ((Number(focus.headingDeg ?? -20)) * Math.PI) / 180
    if (amapEngine) {
      amapEngine.flyTo({
        lng: Number(project.longitude),
        lat: Number(project.latitude),
        zoom: Number(focus.amapZoom ?? 19.3),
        pitchDeg: Number(focus.pitchDeg ?? 60),
        azimuthRad: azRad,
        durationMs: Math.max(250, flyMs)
      })
    } else if (engine) {
      engine.flyTo({
        lng: Number(project.longitude),
        lat: Number(project.latitude),
        distance: Number(focus.threeDistanceKm ?? 0.12),
        pitchDeg: Number(focus.pitchDeg ?? 60),
        azimuthRad: azRad,
        durationMs: Math.max(250, flyMs)
      })
    }
  }

  const openNow = () => {
    if (token !== buildingOpenToken) return
    activeBuildingViewer.value = {
      project,
      binding,
      viewerConfig
    }
  }

  if (flyMs > 0 && hasValidProjectCoords(project) && activeEng) {
    buildingOpenTimer = setTimeout(() => {
      buildingOpenTimer = null
      openNow()
    }, flyMs)
  } else {
    openNow()
  }
}

function closeBuildingViewer() {
  buildingOpenToken += 1
  if (buildingOpenTimer) {
    clearTimeout(buildingOpenTimer)
    buildingOpenTimer = null
  }
  activeBuildingViewer.value = null
}

function handleUpdateBuildingZoneStatus(zoneId, statusKey) {
  const active = activeBuildingViewer.value
  if (!active) return
  buildingModelStore.setZoneStatus(active.binding.id, zoneId, statusKey)
}

function handleResetBuildingZoneStatuses() {
  const active = activeBuildingViewer.value
  if (!active) return
  buildingModelStore.resetZoneStatuses(active.binding.id)
  buildingModelStore.resetZonePlans(active.binding.id)
}

function handleUpdateBuildingZonePlan(zoneId, plan) {
  const active = activeBuildingViewer.value
  if (!active) return
  buildingModelStore.setZonePlan(active.binding.id, zoneId, plan)
}

function handleClearBuildingZonePlan(zoneId) {
  const active = activeBuildingViewer.value
  if (!active) return
  buildingModelStore.clearZonePlan(active.binding.id, zoneId)
}

function handleZoomToProject(project) {
  if (!hasValidProjectCoords(project)) return
  const binding = buildingModelStore.resolveBindingForProject(project)
  if (binding && binding.entry?.zoomButtonUsesFocus !== false) {
    const focus = binding.focus || {}
    const azRad = ((Number(focus.headingDeg ?? -20)) * Math.PI) / 180
    selectedProjectId.value = project.projectId
    projectStore.setCurrentProjectId(project.projectId)
    if (amapEngine) {
      amapEngine.setSelectedId(project.projectId)
      pitchDeg.value = Number(focus.pitchDeg ?? 60)
      amapEngine.flyTo({
        lng: Number(project.longitude),
        lat: Number(project.latitude),
        zoom: Number(focus.amapZoom ?? 19.3),
        pitchDeg: Number(focus.pitchDeg ?? 60),
        azimuthRad: azRad,
        durationMs: 680
      })
    } else if (engine) {
      markerLayer?.setSelectedId(project.projectId)
      statBarLayer?.setSelectedId(project.projectId)
      engine.flyTo({
        lng: Number(project.longitude),
        lat: Number(project.latitude),
        distance: Number(focus.threeDistanceKm ?? 0.12),
        pitchDeg: Number(focus.pitchDeg ?? 60),
        azimuthRad: azRad,
        durationMs: 680
      })
    }
    syncPopupPosition()
    return
  }
  if (amapEngine) {
    pitchDeg.value = Math.max(pitchDeg.value, 58)
    selectAndFlyToProject(project, 0.65)
  } else {
    selectAndFlyToProject(project, 26)
  }
}

function handleEnterProject(project) {
  if (!project) return
  projectStore.setCurrentProjectId(project.projectId)
  const target = authStore.canNavigate('/loadsim/project-manage', 'loadsim:project:list')
    ? '/loadsim/project-manage'
    : resolveFirstWorkbenchPath(authStore)
  if (target) router.push(target)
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
  if (amapEngine) {
    amapEngine.setSelectedId(null)
  } else {
    markerLayer?.setSelectedId(null)
    statBarLayer?.setSelectedId(null)
  }
}

function openLocationEditor(project) {
  if (!project) return
  pickModeProject.value = null
  engine?.setCursorOverride(null)
  amapEngine?.setPickGroundMode(false)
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
  engine?.setCursorOverride(AMAP_PIN_CURSOR_CSS)
  amapEngine?.setPickGroundMode(true)
  ElMessage.info('请直接在 3D 地图上左键点击目标位置完成落点')
}

async function handleLocateCurrentPosition() {
  if (locatingUser.value) return
  locatingUser.value = true
  try {
    const res = await locateCurrentPosition({
      allowAmapIpFallback: true,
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
      isApproximate: res.isApproximate,
      city: res.city
    }
    ;(amapEngine || engine)?.setUserLocation(userLocation.value)
    ;(amapEngine || engine)?.flyTo({
      lng: res.wgsLng,
      lat: res.wgsLat,
      zoom: res.zoomHint,
      distance: res.distanceKmHint,
      pitchDeg: Math.min(pitchDeg.value, 45),
      durationMs: 750
    })
    if (res.isApproximate) {
      ElMessage.info(res.message)
    } else {
      ElMessage.success(res.message)
    }
  } finally {
    locatingUser.value = false
  }
}

function cancelMapPickMode(reopenDialog = true) {
  pickModeProject.value = null
  engine?.setCursorOverride(null)
  amapEngine?.setPickGroundMode(false)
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

async function handleToggleBigScreen() {
  if (typeof document === 'undefined') return
  if (document.fullscreenElement) {
    try {
      await document.exitFullscreen?.()
    } catch {
      // ignore
    }
    isBigScreen.value = Boolean(document.fullscreenElement)
    return
  }
  if (document.documentElement?.requestFullscreen) {
    try {
      await document.documentElement.requestFullscreen()
      isBigScreen.value = Boolean(document.fullscreenElement)
      return
    } catch {
      // 浏览器拒绝原生全屏
    }
  }
  isBigScreen.value = false
  ElMessage.info('当前浏览器不支持原生全屏，已处于全屏驾驶舱视图')
}

function onFullscreenChange() {
  if (typeof document === 'undefined') return
  isBigScreen.value = Boolean(document.fullscreenElement)
}

function onGlobalKeyDown(e) {
  if (e.key !== 'Escape') return
  if (activeBuildingViewer.value) {
    closeBuildingViewer()
    return
  }
  if (pickModeProject.value) {
    cancelMapPickMode(true)
    return
  }
  if (typeof document !== 'undefined' && document.fullscreenElement) {
    document.exitFullscreen?.().catch(() => {})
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
  if (isViewUnmounted) return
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
  if (isViewUnmounted) return
  const sec = Number(gisConfig.value.autoRefreshSeconds || 0)
  if (!Number.isFinite(sec) || sec <= 0) return
  autoRefreshTimer = setInterval(async () => {
    if (isViewUnmounted) return
    if (typeof document !== 'undefined' && document.hidden) return
    if (isAutoRefreshing) return
    isAutoRefreshing = true
    try {
      const tasks = [refreshServerOverview()]
      if (authStore.hasPermi(['loadsim:project:list', 'loadsim:home:view'])) {
        tasks.unshift(projectStore.fetchProjects())
      }
      await Promise.all(tasks)
    } catch {
      // 后台自动同步忽略偶发网络波动
    } finally {
      isAutoRefreshing = false
    }
  }, sec * 1000)
}

function disposeCurrentEngines() {
  engineMountToken += 1
  if (amapEngine) {
    amapEngine.dispose()
    amapEngine = null
  }
  if (engine) {
    engine.dispose()
    engine = null
  }
  baseMapLayer = null
  provinceLayer = null
  flylineLayer = null
  statBarLayer = null
  markerLayer = null
  modelLayer = null
  tiles3DLayer = null
  activeEngineType.value = ''
}

function handleCameraStateUpdate({ center, zoom, pitchDeg: curPitch, bearingDeg: curBearing }) {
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
}

function handleMapGroundPick(picked) {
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
}

function resolveCurrentCameraFallback() {
  if (amapEngine) {
    const c = amapEngine.getCenterLngLat()
    return {
      bounds: { lng: c.lng, lat: c.lat, distance: amapEngine.getDistanceKm() },
      pitch: amapEngine.getPitchDeg()
    }
  }
  if (engine) {
    const c = engine.getCenterLngLat()
    const dist =
      engine.camera && engine.controls
        ? engine.camera.position.distanceTo(engine.controls.target)
        : gisConfig.value.defaultDistanceKm
    return {
      bounds: { lng: c.lng, lat: c.lat, distance: dist },
      pitch: engine.getPitchDeg()
    }
  }
  return null
}

function mountThreeEngine(targetBasemap, initialBounds, initialPitch) {
  const tileSource = mapConfigStore.tiandituTileSource
  effectiveBasemap.value = targetBasemap
  if (targetBasemap === 'offline' && !tileSource.configured && !amapSource.value.configured) {
    bannerNotice.value =
      '当前未配置高德或天地图密钥，已自动切换为离线经纬底图（可在“运维管理 → 地图管理”配置）'
  }

  provinceLayer = new ProvinceBoundaryLayer({
    offlineMode: targetBasemap === 'offline'
  })
  provinceLayer.setVisible(gisConfig.value.showProvinceBoundaries)

  let startBounds = initialBounds
  let startPitch = initialPitch
  if (activeProvince.value && !hasInitializedView) {
    const provBounds = provinceLayer.getProvinceBounds(activeProvince.value)
    if (provBounds) {
      startBounds = provBounds
      startPitch = Math.max(pitchDeg.value, 36)
    }
  }

  engine = new GeoEngine(viewportRef.value, {
    initialCenter: {
      lng: startBounds.lng,
      lat: startBounds.lat,
      distance: startBounds.distance,
      pitchDeg: startPitch
    },
    onCameraMove: handleCameraStateUpdate,
    onHover: (hit) => {
      if (pickModeProject.value) return
      const pid = hit?.type === 'project' ? hit.project.projectId : null
      markerLayer?.setHoveredId(pid)
      statBarLayer?.setHoveredId(pid)
    },
    onPick: (hit, pointer) => {
      if (pickModeProject.value && pointer) {
        const picked = engine?.pickGroundLngLatAtClientPoint(pointer.clientX, pointer.clientY)
        handleMapGroundPick(picked)
        return
      }
      if (hit?.type === 'building') {
        handlePickBuildingHit(hit)
      } else if (hit?.type === 'project') {
        selectAndFlyToProject(hit.project, 180)
      } else {
        clearSelection()
      }
    }
  })

  baseMapLayer = new BaseMapLayer({
    mode: targetBasemap,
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

  activeEngineType.value = 'three'
  if (userLocation.value) {
    engine.setUserLocation(userLocation.value)
  }
  if (activeProvince.value) {
    hasInitializedView = true
  } else {
    hasInitializedView = !gisConfig.value.autoFitProjects || overview.value.locatedProjects.length > 0
  }
  syncSceneLayers()
}

async function mountActiveEngine({ preserveCamera = false } = {}) {
  if (!viewportRef.value) return
  const savedCamera = preserveCamera ? resolveCurrentCameraFallback() : null
  disposeCurrentEngines()
  const token = engineMountToken

  const tileSource = mapConfigStore.tiandituTileSource
  const nextEff = resolveEffectiveBasemap(requestedBasemap.value, tileSource, amapSource.value)
  effectiveBasemap.value = nextEff

  const initialBounds = savedCamera ? savedCamera.bounds : getFallbackViewBounds()
  const initialPitch = savedCamera ? savedCamera.pitch : pitchDeg.value

  if (isAmapBasemap(nextEff)) {
    try {
      const inst = new Amap3DEngine(viewportRef.value, {
        amapKey: amapSource.value.amapKey,
        securityJsCode: amapSource.value.securityJsCode,
        basemap: nextEff,
        showBuildings3D: gisConfig.value.showBuildings3D,
        showTerrain3D: gisConfig.value.showTerrain3D,
        showProvinceBoundaries: gisConfig.value.showProvinceBoundaries,
        clusterEnabled: clusterEnabled.value,
        labelsVisible: labelsVisible.value,
        flylinesVisible: flylinesVisible.value,
        metricMode: metricMode.value,
        initialCenter: {
          lng: initialBounds.lng,
          lat: initialBounds.lat,
          distance: initialBounds.distance,
          pitchDeg: initialPitch
        },
        onCameraMove: handleCameraStateUpdate,
        onPickProject: (proj) => {
          selectAndFlyToProject(proj, 12)
        },
        onPickBuilding: (hit) => {
          handlePickBuildingHit(hit)
        },
        onPickGround: (picked) => {
          if (pickModeProject.value) {
            handleMapGroundPick(picked)
          }
        },
        onDrillDownProvince: (item) => {
          handleDrillDownProvince(item)
        },
        onSelectClear: () => {
          clearSelection()
        }
      })
      await inst.init()
      if (token !== engineMountToken || !viewportRef.value) {
        inst.dispose()
        return
      }
      amapEngine = inst
      activeEngineType.value = 'amap'
      bannerNotice.value = ''

      if (activeProvince.value && !savedCamera) {
        const pb = inst.getProvinceBounds(activeProvince.value)
        if (pb) {
          inst.jumpTo({
            lng: pb.lng,
            lat: pb.lat,
            distance: pb.distance,
            pitchDeg: Math.max(pitchDeg.value, 36)
          })
        }
        hasInitializedView = true
      } else {
        hasInitializedView = !gisConfig.value.autoFitProjects || overview.value.locatedProjects.length > 0
      }

      if (pickModeProject.value) {
        inst.setPickGroundMode(true)
      }
      if (userLocation.value) {
        inst.setUserLocation(userLocation.value)
      }
      syncSceneLayers()
      return
    } catch (err) {
      console.warn('[HomeView] AMap 3D init failed, falling back:', err)
      if (token !== engineMountToken || !viewportRef.value) return
      const fallbackEff = resolveEffectiveBasemap(requestedBasemap.value, tileSource, null)
      bannerNotice.value =
        '高德 3D 地图 SDK 加载失败（请检查网络、Key 或安全密钥白名单），已自动降级为备用地图引擎'
      mountThreeEngine(fallbackEff, initialBounds, initialPitch)
      return
    }
  }

  mountThreeEngine(nextEff, initialBounds, initialPitch)
}

onMounted(async () => {
  isViewUnmounted = false
  if (typeof document !== 'undefined') {
    document.addEventListener('fullscreenchange', onFullscreenChange)
    window.addEventListener('keydown', onGlobalKeyDown)
  }

  await mapConfigStore.fetchRuntimeConfig()
  if (isViewUnmounted) return
  buildingModelStore.ensureLoaded()
  refreshServerOverview()
  applyGisHomeConfigToState(gisConfig.value, { applyCamera: false })
  syncClockTimer()
  syncAutoRefreshTimer()

  await mountActiveEngine({ preserveCamera: false })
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
    buildingModelStore.registry,
    buildingModelStore.viewerConfigs,
    buildingModelStore.zoneStatusByBinding
  ],
  () => {
    syncBuildingModels()
  },
  { deep: true }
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
    if (!viewportRef.value || !activeEngineType.value) return
    const normalized = normalizeGisHomeConfig(nextCfg)
    const nextEff = resolveEffectiveBasemap(
      normalized.defaultBasemap,
      mapConfigStore.tiandituTileSource,
      amapSource.value
    )
    const wantEngine = isAmapBasemap(nextEff) ? 'amap' : 'three'
    applyGisHomeConfigToState(normalized, { applyCamera: false })
    if (
      wantEngine !== activeEngineType.value ||
      (wantEngine === 'amap' && amapEngine && normalized.showTerrain3D !== Boolean(amapEngine.showTerrain3D))
    ) {
      mountActiveEngine({ preserveCamera: false })
    }
  },
  { deep: true }
)

watch(
  () => [
    mapConfigStore.configured,
    mapConfigStore.amapKey,
    mapConfigStore.amapSecurityCode,
    mapConfigStore.tiandituConfigured,
    mapConfigStore.tiandituProxyEnabled,
    mapConfigStore.tiandituTileProxyBase,
    mapConfigStore.tiandituTk
  ],
  () => {
    if (!viewportRef.value || !activeEngineType.value) return
    const src = mapConfigStore.tiandituTileSource
    const nextEff = resolveEffectiveBasemap(requestedBasemap.value, src, amapSource.value)
    effectiveBasemap.value = nextEff
    const wantEngine = isAmapBasemap(nextEff) ? 'amap' : 'three'
    if (wantEngine !== activeEngineType.value) {
      mountActiveEngine({ preserveCamera: true })
      return
    }
    if (amapEngine) {
      amapEngine.setBasemapStyle(nextEff)
    } else if (engine) {
      baseMapLayer?.setMode(nextEff, src)
      provinceLayer?.setOfflineMode(nextEff === 'offline')
    }
  }
)

onBeforeUnmount(() => {
  isViewUnmounted = true
  buildingOpenToken += 1
  if (buildingOpenTimer) {
    clearTimeout(buildingOpenTimer)
    buildingOpenTimer = null
  }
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
  disposeCurrentEngines()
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
  z-index: 0;
  isolation: isolate;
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

.header-menu-btn,
.header-ghost-btn,
.header-workbench-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 11px;
  border-radius: 8px;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
  transition: background-color 0.16s ease, border-color 0.16s ease, color 0.16s ease, box-shadow 0.16s ease;
}

.header-menu-btn,
.header-ghost-btn {
  border: 1px solid rgba(96, 165, 250, 0.34);
  background: rgba(12, 34, 76, 0.68);
  color: #e0f2fe;
}

.header-menu-btn:hover,
.header-ghost-btn:hover {
  border-color: rgba(125, 211, 252, 0.72);
  background: rgba(29, 78, 216, 0.56);
  color: #ffffff;
}

.header-workbench-btn {
  border: 1px solid rgba(56, 189, 248, 0.65);
  background: linear-gradient(135deg, rgba(29, 78, 216, 0.88) 0%, rgba(14, 165, 233, 0.78) 100%);
  color: #ffffff;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.25), 0 4px 12px rgba(2, 132, 199, 0.34);
}

.header-workbench-btn:hover {
  border-color: rgba(186, 230, 253, 0.9);
  background: linear-gradient(135deg, rgba(37, 99, 235, 0.96) 0%, rgba(14, 165, 233, 0.92) 100%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.35), 0 6px 16px rgba(14, 165, 233, 0.45);
}

.home-floating-nav {
  pointer-events: auto;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 4px;
  border-radius: 11px;
  background: rgba(4, 14, 36, 0.84);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  border: 1px solid rgba(56, 189, 248, 0.32);
  box-shadow: 0 8px 22px rgba(2, 8, 22, 0.48);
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

.home-top-left-stack {
  position: absolute;
  top: var(--gis-top-offset, 12px);
  left: 12px;
  z-index: 12;
  max-width: calc(100% - var(--gis-stack-right-gap, 302px));
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
  pointer-events: none;
}

.home-dimension-bar {
  position: relative;
  max-width: 100%;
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
  font-size: 13px;
  display: inline-flex;
  align-items: center;
}

.gis-notice-banner,
.gis-pick-banner {
  position: relative;
  pointer-events: auto;
  max-width: 100%;
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 6px 12px;
  border-radius: 12px;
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
    gap: 8px;
  }
  .header-menu-label,
  .header-sub-title,
  .header-refresh-badge,
  .header-clock,
  .header-fullscreen-btn {
    display: none;
  }
  .header-menu-btn {
    padding: 0 8px;
  }
  .header-workbench-btn {
    padding: 0 9px;
    font-size: 12px;
  }
  .header-main-title {
    font-size: 14px;
  }
  .home-top-left-stack {
    top: var(--gis-top-offset, 10px);
    left: 10px;
    right: 10px;
    max-width: none;
    gap: 6px;
  }
  .home-dimension-bar {
    width: 100%;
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
    border-radius: 10px;
    justify-content: flex-start;
    text-align: left;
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
  width: 22px;
  height: 22px;
  padding: 0;
  border-radius: 6px;
  border: 1px solid rgba(251, 191, 36, 0.35);
  background: rgba(255, 255, 255, 0.08);
  color: #fde68a;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}
.notice-close-btn:hover {
  background: rgba(239, 68, 68, 0.35);
  color: #ffffff;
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

.nav-tool-locate {
  width: 36px;
  height: 36px;
}

.nav-tool-btn.active {
  background: #2563eb;
  border-color: #93c5fd;
  color: #ffffff;
}

.nav-tool-text {
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.02em;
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

@media (max-width: 900px) {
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
