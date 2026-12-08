<template>
  <div class="building-viewer-overlay" role="dialog" aria-modal="true" :aria-label="headerTitle">
    <!-- Three.js WebGL + CSS2D 视口容器 -->
    <div ref="viewportRef" class="viewer-viewport"></div>

    <!-- Loading Overlay -->
    <div v-if="loadingVisible || loadError" class="loading-overlay">
      <div class="loading-card">
        <div class="loading-title">{{ loadError ? '模型加载失败' : ui.loadingTitle }}</div>
        <div v-if="!loadError" class="loading-bar-track">
          <div class="loading-bar-fill" :style="{ width: `${loadingPercent}%` }"></div>
        </div>
        <div class="loading-percent">{{ loadError || `${loadingPercent}%` }}</div>
        <button v-if="loadError" type="button" class="back-map-btn" style="margin-top: 14px" @click="$emit('close')">
          {{ ui.backButtonLabel }}
        </button>
      </div>
    </div>

    <!-- Top-left Header HUD -->
    <header class="hud-header glass-panel">
      <div class="header-top-row">
        <button type="button" class="back-map-btn" @click="$emit('close')">
          {{ ui.backButtonLabel }}
        </button>
        <span class="project-chip" :title="projectCoordLine">
          {{ project?.projectName || '未命名项目' }} · ID {{ project?.projectId ?? '-' }}
        </span>
      </div>

      <div class="header-main">
        <span class="brand-badge">{{ ui.badge }}</span>
        <div>
          <h1>{{ headerTitle }}</h1>
          <p class="subtitle">{{ projectCoordLine || ui.subtitle }}</p>
        </div>
      </div>

      <div
        class="alert-banner"
        :style="
          alerts.length === 0
            ? {
                background: 'rgba(34, 197, 94, 0.16)',
                borderColor: 'rgba(34, 197, 94, 0.45)',
                color: '#86efac'
              }
            : {
                background: 'rgba(245, 158, 11, 0.16)',
                borderColor: 'rgba(245, 158, 11, 0.45)',
                color: '#fcd34d'
              }
        "
      >
        <span class="pulse-dot" :style="{ background: alerts.length === 0 ? '#22c55e' : '#f59e0b', boxShadow: `0 0 8px ${alerts.length === 0 ? '#22c55e' : '#f59e0b'}` }"></span>
        <span>{{ alertBannerText }}</span>
      </div>
    </header>

    <!-- Right Control Panel -->
    <aside class="side-panel glass-panel">
      <div class="panel-header">
        <span>{{ ui.panelTitle }}</span>
        <button type="button" class="icon-btn" title="折叠/展开面板" @click="panelCollapsed = !panelCollapsed">
          {{ panelCollapsed ? ui.expandLabel : ui.collapseLabel }}
        </button>
      </div>

      <div :class="['panel-body', { collapsed: panelCollapsed }]">
        <section class="panel-section">
          <div class="section-title">{{ ui.visibilitySectionTitle }}</div>
          <div class="checkbox-grid">
            <label v-for="layer in viewerConfig.layers" :key="layer.key" class="check-item">
              <input
                type="checkbox"
                :checked="viewerState.layerVis[layer.key] !== false"
                @change="handleLayerToggle(layer.key, $event.target.checked)"
              />
              {{ layer.label }}
            </label>
          </div>
          <label class="check-item full-row">
            <input
              type="checkbox"
              :checked="viewerState.showAnnotations"
              @change="handleAnnotationsToggle($event.target.checked)"
            />
            {{ ui.annotationsCheckboxLabel }}
          </label>
        </section>

        <section class="panel-section">
          <div class="section-title">{{ ui.zoneSectionTitle }}</div>
          <select v-model="activeZoneId" class="zone-select">
            <option v-for="z in viewerConfig.zones" :key="z.id" :value="z.id">
              {{ z.name }}{{ z.floor ? ` (${z.floor})` : '' }}
            </option>
          </select>

          <div class="status-btn-grid">
            <button
              v-for="[statusKey, stCfg] in statusEntries"
              :key="statusKey"
              type="button"
              :class="['status-btn', { active: currentActiveZoneStatus === statusKey }]"
              :style="{ '--status-color': stCfg.colorHex }"
              @click="$emit('update-zone-status', activeZoneId, statusKey)"
            >
              {{ stCfg.cn }}
            </button>
          </div>
        </section>

        <section class="panel-section">
          <div class="section-title">{{ ui.summarySectionTitle }}</div>
          <div class="zone-summary-list">
            <div
              v-for="z in viewerConfig.zones"
              :key="z.id"
              :class="['summary-row', { selected: z.id === activeZoneId }]"
              @click="activeZoneId = z.id"
            >
              <span>{{ z.name }}</span>
              <span
                class="status-pill"
                :style="getStatusPillStyle(zoneStatuses[z.id] || z.defaultStatus)"
              >
                {{ getStatusConfig(zoneStatuses[z.id] || z.defaultStatus)?.cn || '正常使用' }}
              </span>
            </div>
          </div>
        </section>

        <section class="panel-section row-actions">
          <button type="button" class="secondary-btn" @click="handleResetCamera">
            {{ ui.resetCameraLabel }}
          </button>
          <button
            v-if="ui.showResetStatusButton !== false"
            type="button"
            class="secondary-btn ghost-reset-btn"
            @click="$emit('reset-zone-statuses')"
          >
            {{ ui.resetStatusLabel }}
          </button>
        </section>
      </div>
    </aside>

    <!-- Bottom Explode Dock -->
    <div class="bottom-dock glass-panel">
      <div class="mode-group">
        <button
          v-for="mode in viewerConfig.displayModes"
          :key="mode.id"
          type="button"
          :class="['mode-btn', { active: viewerState.mode === mode.id }]"
          @click="handleModeClick(mode.id)"
        >
          {{ mode.label }}
        </button>
      </div>

      <div class="divider-v"></div>

      <button
        type="button"
        :class="['loop-btn', { playing: viewerState.autoExplode }]"
        @click="handleToggleAutoExplode"
      >
        {{ viewerState.autoExplode ? ui.pauseExplodeLabel : ui.autoExplodeLabel }}
      </button>

      <div class="slider-group">
        <label for="building-explode-slider">{{ ui.explodeSliderLabel }}</label>
        <input
          id="building-explode-slider"
          type="range"
          min="0"
          max="100"
          :value="viewerState.explodePct"
          @input="handleExplodeInput($event.target.value)"
        />
        <span class="slider-val">{{ viewerState.explodePct }}%</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { BuildingViewerEngine } from '@/gis/building/BuildingViewerEngine'
import { hexToRgba } from '@/gis/amap/amap3dUtils'
import { hasValidProjectCoords } from '@/utils/projectLocationUtils'

const props = defineProps({
  project: {
    type: Object,
    required: true
  },
  binding: {
    type: Object,
    required: true
  },
  viewerConfig: {
    type: Object,
    required: true
  },
  zoneStatuses: {
    type: Object,
    required: true
  }
})

const emit = defineEmits(['close', 'update-zone-status', 'reset-zone-statuses'])

const viewportRef = ref(null)
const loadingVisible = ref(true)
const loadingPercent = ref(0)
const loadError = ref('')
const panelCollapsed = ref(Boolean(props.viewerConfig?.defaults?.panelCollapsed))
const activeZoneId = ref(
  props.viewerConfig?.defaults?.activeZoneId || props.viewerConfig?.zones?.[0]?.id || 'stairwell'
)
const viewerState = ref({
  mode: props.viewerConfig?.defaults?.mode || 'EXPLODED',
  explodePct: 100,
  autoExplode: false,
  showAnnotations: props.viewerConfig?.defaults?.showAnnotations !== false,
  layerVis: {}
})

// 绝对禁止将 Three.js 引擎实例放进 ref/reactive
let viewerEngine = null

const ui = computed(() => props.viewerConfig.ui || {})
const headerTitle = computed(() => {
  const bName = props.binding?.displayName
  const pName = props.project?.projectName
  if (pName && bName) return `${pName} · ${bName}`
  return ui.value.title || bName || pName || '3D 建筑分层视图'
})

const projectCoordLine = computed(() => {
  const p = props.project
  if (!p) return ''
  if (hasValidProjectCoords(p)) {
    return `WGS-84 ${Number(p.longitude).toFixed(6)}°E, ${Number(p.latitude).toFixed(6)}°N`
  }
  return ''
})

const statusEntries = computed(() => Object.entries(props.viewerConfig.statuses || {}))

const currentActiveZoneStatus = computed(() => {
  const z = props.viewerConfig.zones?.find((item) => item.id === activeZoneId.value)
  return props.zoneStatuses?.[activeZoneId.value] || z?.defaultStatus || 'NORMAL'
})

function getStatusConfig(statusKey) {
  const statuses = props.viewerConfig.statuses || {}
  return statuses[statusKey] || statuses.NORMAL || Object.values(statuses)[0]
}

function getStatusPillStyle(statusKey) {
  const cfg = getStatusConfig(statusKey)
  const color = cfg?.colorHex || '#22c55e'
  return {
    background: hexToRgba(color, 0.22),
    color
  }
}

const alerts = computed(() => {
  const out = []
  for (const z of props.viewerConfig.zones || []) {
    const stKey = props.zoneStatuses?.[z.id] || z.defaultStatus
    const stCfg = getStatusConfig(stKey)
    if (stCfg?.active) {
      out.push(`${z.name} · ${stCfg.cn}`)
    }
  }
  return out
})

const alertBannerText = computed(() => {
  if (alerts.value.length === 0) {
    return ui.value.alertNormalText || '全楼各区域当前均处于正常使用状态'
  }
  const tpl = ui.value.alertTemplate || '重点状态标注：{items}'
  return tpl.replace('{items}', alerts.value.join(' | '))
})

function handleModeClick(modeId) {
  viewerEngine?.setDisplayMode(modeId, true)
}

function handleToggleAutoExplode() {
  viewerEngine?.toggleAutoExplode()
}

function handleExplodeInput(rawVal) {
  viewerEngine?.setExplodeFactor(Number(rawVal) / 100)
}

function handleLayerToggle(layerKey, checked) {
  viewerEngine?.setLayerVisible(layerKey, checked)
}

function handleAnnotationsToggle(checked) {
  viewerEngine?.setShowAnnotations(checked)
}

function handleResetCamera() {
  viewerEngine?.resetCamera()
}

function mountEngine() {
  if (!viewportRef.value) return
  viewerEngine?.dispose()
  viewerEngine = null
  loadingVisible.value = true
  loadingPercent.value = 0
  loadError.value = ''

  viewerEngine = new BuildingViewerEngine(viewportRef.value, {
    glbUrl: props.binding?.model?.glbUrl || '/building-models/gropius_house/model.glb',
    dracoDecoderPath: props.binding?.dracoDecoderPath,
    viewerConfig: props.viewerConfig,
    zoneStatuses: props.zoneStatuses,
    onProgress: (pct) => {
      loadingPercent.value = pct
    },
    onLoaded: () => {
      loadingPercent.value = 100
      setTimeout(() => {
        loadingVisible.value = false
      }, 180)
    },
    onError: (err) => {
      console.error('[BuildingViewerOverlay] Failed to load GLB model:', err)
      loadError.value = '模型加载失败，请检查模型文件与控制台日志'
    },
    onStateChange: (snapshot) => {
      viewerState.value = snapshot
    },
    onSelectZone: (zoneId) => {
      activeZoneId.value = zoneId
    }
  })
}

watch(
  () => props.zoneStatuses,
  (next) => {
    viewerEngine?.setZoneStatuses(next)
  },
  { deep: true }
)

watch(
  () => [props.binding?.id, props.binding?.model?.glbUrl],
  () => {
    mountEngine()
  }
)

onMounted(() => {
  mountEngine()
})

onBeforeUnmount(() => {
  viewerEngine?.dispose()
  viewerEngine = null
})
</script>

<style scoped>
.building-viewer-overlay {
  position: fixed;
  inset: 0;
  z-index: 60;
  overflow: hidden;
  font-family: 'Microsoft YaHei', 'PingFang SC', 'Segoe UI', system-ui, -apple-system, sans-serif;
  background: linear-gradient(180deg, #cfdbe8 0%, #e4ecf4 55%, #eef3f8 100%);
  color: #f1f5f9;
  user-select: none;
}

.viewer-viewport {
  position: relative;
  width: 100%;
  height: 100%;
}

.glass-panel {
  background: rgba(15, 23, 42, 0.78);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  border: 1px solid rgba(148, 163, 184, 0.24);
  box-shadow: 0 12px 32px rgba(15, 23, 42, 0.28);
  border-radius: 12px;
}

/* Loading Overlay */
.loading-overlay {
  position: absolute;
  inset: 0;
  z-index: 100;
  background: rgba(15, 23, 42, 0.72);
  backdrop-filter: blur(10px);
  display: flex;
  align-items: center;
  justify-content: center;
}

.loading-card {
  width: 320px;
  padding: 22px 24px;
  background: rgba(15, 23, 42, 0.92);
  border: 1px solid rgba(148, 163, 184, 0.3);
  border-radius: 14px;
  text-align: center;
}

.loading-title {
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 12px;
}

.loading-bar-track {
  width: 100%;
  height: 8px;
  border-radius: 99px;
  background: rgba(148, 163, 184, 0.2);
  overflow: hidden;
}

.loading-bar-fill {
  height: 100%;
  background: linear-gradient(90deg, #38bdf8, #f59e0b);
  transition: width 0.15s ease;
}

.loading-percent {
  margin-top: 8px;
  font-size: 12px;
  color: #cbd5e1;
}

/* Top-left Header */
.hud-header {
  position: absolute;
  top: 16px;
  left: 16px;
  z-index: 20;
  padding: 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-width: 400px;
}

.header-top-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.back-map-btn {
  border: 1px solid rgba(56, 189, 248, 0.48);
  background: rgba(14, 165, 233, 0.22);
  color: #e0f2fe;
  border-radius: 7px;
  padding: 4px 10px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}

.back-map-btn:hover {
  background: rgba(14, 165, 233, 0.42);
  border-color: rgba(125, 211, 252, 0.85);
  color: #ffffff;
}

.project-chip {
  font-size: 11px;
  color: #cbd5e1;
  background: rgba(30, 41, 59, 0.72);
  border: 1px solid rgba(148, 163, 184, 0.25);
  border-radius: 99px;
  padding: 3px 9px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.header-main {
  display: flex;
  align-items: center;
  gap: 10px;
}

.brand-badge {
  background: linear-gradient(135deg, #2563eb, #0ea5e9);
  color: #ffffff;
  font-size: 11px;
  font-weight: 700;
  padding: 4px 7px;
  border-radius: 6px;
  letter-spacing: 0.04em;
  flex-shrink: 0;
}

.hud-header h1 {
  font-size: 15px;
  font-weight: 700;
  line-height: 1.25;
}

.subtitle {
  font-size: 11px;
  color: #94a3b8;
}

.alert-banner {
  display: flex;
  align-items: center;
  gap: 8px;
  border: 1px solid rgba(245, 158, 11, 0.45);
  border-radius: 8px;
  padding: 5px 10px;
  font-size: 12px;
  font-weight: 600;
}

.pulse-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  animation: bv-pulse 1.6s infinite ease-in-out;
  flex-shrink: 0;
}

@keyframes bv-pulse {
  0%,
  100% {
    transform: scale(0.9);
    opacity: 0.75;
  }
  50% {
    transform: scale(1.25);
    opacity: 1;
  }
}

/* Right Side Panel */
.side-panel {
  position: absolute;
  top: 16px;
  right: 16px;
  z-index: 20;
  width: 264px;
  overflow: hidden;
}

@media (max-width: 1100px) {
  .side-panel {
    width: 236px;
  }
  .hud-header {
    max-width: 330px;
    padding: 10px 12px;
  }
}

.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 11px 14px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.18);
  font-size: 13px;
  font-weight: 700;
}

.icon-btn {
  background: rgba(148, 163, 184, 0.16);
  color: #e2e8f0;
  border: 1px solid rgba(148, 163, 184, 0.22);
  border-radius: 6px;
  padding: 2px 8px;
  font-size: 11px;
  cursor: pointer;
}

.icon-btn:hover {
  background: rgba(148, 163, 184, 0.28);
}

.panel-body {
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-height: calc(100vh - 150px);
  overflow-y: auto;
}

.panel-body.collapsed {
  display: none;
}

.panel-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.section-title {
  font-size: 11px;
  font-weight: 700;
  color: #94a3b8;
  letter-spacing: 0.04em;
}

.checkbox-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px 8px;
}

.check-item {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #e2e8f0;
  cursor: pointer;
}

.full-row {
  margin-top: 2px;
}

.zone-select {
  width: 100%;
  padding: 7px 10px;
  border-radius: 8px;
  background: rgba(30, 41, 59, 0.95);
  border: 1px solid rgba(148, 163, 184, 0.3);
  color: #f8fafc;
  font-size: 12px;
  outline: none;
}

.status-btn-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
}

.status-btn {
  padding: 7px 8px;
  border-radius: 7px;
  border: 1px solid rgba(148, 163, 184, 0.26);
  background: rgba(30, 41, 59, 0.72);
  color: #e2e8f0;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s ease;
}

.status-btn:hover {
  border-color: rgba(248, 250, 252, 0.5);
}

.status-btn.active {
  border-color: var(--status-color, #38bdf8);
  background: color-mix(in srgb, var(--status-color, #38bdf8) 24%, transparent);
  color: #ffffff;
  box-shadow: 0 0 10px color-mix(in srgb, var(--status-color, #38bdf8) 35%, transparent);
}

.zone-summary-list {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.summary-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 6px 8px;
  border-radius: 7px;
  background: rgba(30, 41, 59, 0.55);
  border: 1px solid transparent;
  font-size: 12px;
  cursor: pointer;
}

.summary-row:hover,
.summary-row.selected {
  border-color: rgba(148, 163, 184, 0.45);
  background: rgba(51, 65, 85, 0.65);
}

.status-pill {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 7px;
  border-radius: 99px;
}

.row-actions {
  gap: 6px;
}

.secondary-btn {
  width: 100%;
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid rgba(148, 163, 184, 0.3);
  background: rgba(30, 41, 59, 0.8);
  color: #f1f5f9;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.secondary-btn:hover {
  background: rgba(51, 65, 85, 0.9);
}

.ghost-reset-btn {
  background: rgba(15, 23, 42, 0.6);
  color: #cbd5e1;
  font-weight: 500;
}

/* Bottom Dock */
.bottom-dock {
  position: absolute;
  bottom: 18px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 20;
  padding: 10px 14px;
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  max-width: calc(100vw - 32px);
}

.mode-group {
  display: flex;
  align-items: center;
  gap: 6px;
}

.mode-btn,
.loop-btn {
  padding: 7px 12px;
  border-radius: 8px;
  border: 1px solid rgba(148, 163, 184, 0.25);
  background: rgba(30, 41, 59, 0.75);
  color: #e2e8f0;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: all 0.15s ease;
}

.mode-btn:hover,
.loop-btn:hover {
  background: rgba(51, 65, 85, 0.92);
}

.mode-btn.active {
  background: #2563eb;
  border-color: #60a5fa;
  color: #ffffff;
  box-shadow: 0 0 12px rgba(37, 99, 235, 0.45);
}

.loop-btn.playing {
  background: #d97706;
  border-color: #fbbf24;
  color: #ffffff;
}

.divider-v {
  width: 1px;
  height: 24px;
  background: rgba(148, 163, 184, 0.25);
}

.slider-group {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #cbd5e1;
}

.slider-group input[type='range'] {
  width: 120px;
  accent-color: #38bdf8;
  cursor: pointer;
}

.slider-val {
  min-width: 36px;
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  color: #f8fafc;
}

/* 3D CSS2D Floating Pins */
:deep(.css2d-floor-pin) {
  pointer-events: auto;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.86);
  border: 1px solid rgba(148, 163, 184, 0.35);
  box-shadow: 0 6px 18px rgba(15, 23, 42, 0.35);
  color: #f8fafc;
  font-size: 12px;
  white-space: nowrap;
  cursor: pointer;
}

:deep(.css2d-floor-pin .tag-bar) {
  width: 4px;
  height: 22px;
  border-radius: 2px;
}

:deep(.css2d-floor-pin .tag-title) {
  font-weight: 700;
  font-size: 12px;
  line-height: 1.2;
}

:deep(.css2d-floor-pin .tag-sub) {
  font-size: 10px;
  color: #cbd5e1;
}

:deep(.css2d-zone-pin) {
  pointer-events: auto;
  display: flex;
  flex-direction: column;
  align-items: center;
  cursor: pointer;
}

:deep(.css2d-zone-card) {
  padding: 6px 11px;
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.9);
  border: 1.5px solid #f59e0b;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.35);
  text-align: center;
  white-space: nowrap;
}

:deep(.css2d-zone-title) {
  font-size: 12px;
  font-weight: 700;
  color: #f8fafc;
}

:deep(.css2d-zone-status) {
  font-size: 11px;
  font-weight: 700;
  margin-top: 1px;
}

:deep(.css2d-zone-stem) {
  width: 2px;
  height: 22px;
  background: currentColor;
}

:deep(.css2d-zone-dot) {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: currentColor;
}
</style>
