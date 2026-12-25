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
    </header>

    <!-- Right Retrofit Plan Drawer (pops out when clicking a 3D zone or Edit Plan) -->
    <section
      v-if="planDrawerVisible && activeZoneObj"
      :class="['retrofit-plan-drawer', 'glass-panel', { 'is-panel-collapsed': panelCollapsed }]"
      aria-label="区域改造方案"
    >
      <div class="panel-header">
        <div class="drawer-title-wrap">
          <span v-if="activeZoneObj.floor" class="floor-badge">{{ activeZoneObj.floor }}</span>
          <span class="drawer-title-text" :title="activeZoneObj.name">{{ activeZoneObj.name }}</span>
        </div>
        <div class="drawer-header-actions">
          <span class="status-pill" :style="getStatusPillStyle(currentActiveZoneStatus)">
            {{ currentActiveZoneStatusCfg?.cn || '无需改造' }}
          </span>
          <button type="button" class="drawer-close-btn" title="关闭方案面板" aria-label="关闭方案面板" @click="closePlanDrawer">
            <el-icon :size="15"><Close /></el-icon>
          </button>
        </div>
      </div>

      <div class="drawer-body">
        <div class="panel-section">
          <div class="section-title">{{ ui.zoneSectionTitle || '改造情况' }}（实时同步 3D 标色提醒）</div>
          <div class="status-btn-grid">
            <button
              v-for="[statusKey, stCfg] in statusEntries"
              :key="statusKey"
              type="button"
              :disabled="!canEdit"
              :class="['status-btn', { active: currentActiveZoneStatus === statusKey }]"
              :style="{ '--status-color': stCfg.colorHex }"
              @click="canEdit && $emit('update-zone-status', activeZoneId, statusKey)"
            >
              {{ stCfg.cn }}
            </button>
          </div>
        </div>

        <div class="panel-section">
          <div class="section-title">{{ ui.planDrawerTitle || '区域改造方案' }}</div>

          <label class="field-group">
            <span class="field-label">方案标题</span>
            <input
              v-model="draftPlan.title"
              :readonly="!canEdit"
              type="text"
              class="field-input"
              placeholder="例如：空调末端与照明节能改造"
            />
          </label>

          <div class="field-group">
            <span class="field-label">改造类别</span>
            <input
              v-model="draftPlan.category"
              :readonly="!canEdit"
              type="text"
              class="field-input"
              placeholder="输入或点击下方快捷分类"
            />
            <div v-if="canEdit" class="quick-cat-row">
              <button
                v-for="cat in QUICK_PLAN_CATEGORIES"
                :key="cat"
                type="button"
                :class="['cat-chip', { active: draftPlan.category === cat }]"
                @click="draftPlan.category = cat"
              >
                {{ cat }}
              </button>
            </div>
          </div>

          <label class="field-group">
            <span class="field-label">改造方案详情</span>
            <textarea
              v-model="draftPlan.content"
              :readonly="!canEdit"
              rows="5"
              class="field-textarea"
              placeholder="填写具体改造内容、设备更换清单、施工措施及预期效果..."
            ></textarea>
          </label>

          <label v-if="canEdit && !currentActiveZoneStatusCfg?.active && hasDraftPlanContent" class="check-item">
            <input v-model="autoMarkHighlightOnSave" type="checkbox" />
            保存时同步标色提醒改造（设为待改造）
          </label>

          <div v-if="draftPlan.updatedAt" class="plan-updated-tip">
            最近更新：{{ draftPlan.updatedAt }}
          </div>
        </div>

        <div v-if="canEdit" class="drawer-footer">
          <button type="button" class="primary-save-btn" @click="handleSavePlan">
            {{ saveFeedback || '保存改造方案' }}
          </button>
          <button type="button" class="secondary-btn ghost-reset-btn clear-plan-btn" @click="handleClearPlan">
            清空方案
          </button>
        </div>
      </div>
    </section>

    <!-- Right Control Panel (compact edge trigger when collapsed) -->
    <button
      v-if="panelCollapsed"
      type="button"
      class="side-panel-edge-btn glass-panel"
      :title="ui.panelTitle"
      @click="panelCollapsed = false"
    >
      <span class="edge-arrow">‹</span>
      <span>改造管理</span>
    </button>

    <aside v-else class="side-panel glass-panel">
      <div class="panel-header">
        <span>{{ ui.panelTitle }}</span>
        <button type="button" class="icon-btn" title="折叠/展开面板" @click="panelCollapsed = true">
          {{ ui.collapseLabel }}
        </button>
      </div>

      <div class="panel-body">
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
          <div class="section-title">{{ ui.zoneSectionTitle || '改造情况' }}</div>
          <select v-model="activeZoneId" class="zone-select" @change="handleZoneSelectChange">
            <option v-for="z in viewerConfig.zones" :key="z.id" :value="z.id">
              {{ formatZoneOptionLabel(z) }}
            </option>
          </select>

          <div class="status-btn-grid">
            <button
              v-for="[statusKey, stCfg] in statusEntries"
              :key="statusKey"
              type="button"
              :disabled="!canEdit"
              :class="['status-btn', { active: currentActiveZoneStatus === statusKey }]"
              :style="{ '--status-color': stCfg.colorHex }"
              @click="canEdit && $emit('update-zone-status', activeZoneId, statusKey)"
            >
              {{ stCfg.cn }}
            </button>
          </div>

          <div class="plan-preview-box">
            <div class="plan-preview-title">
              {{ currentSavedPlan.title || '暂未填写改造方案' }}
            </div>
            <div v-if="currentSavedPlan.category" class="plan-preview-meta">
              {{ currentSavedPlan.category }}
            </div>
            <button type="button" class="secondary-btn open-plan-btn" @click="openPlanDrawer">
              {{ canEdit ? '编辑 / 查看改造方案' : '查看改造方案' }}
            </button>
          </div>

          <div class="zone-hint">
            点击 3D 场景中的对应区域，右侧弹出改造方案
          </div>
        </section>

        <section class="panel-section row-actions">
          <button type="button" class="secondary-btn" @click="handleResetCamera">
            {{ ui.resetCameraLabel }}
          </button>
          <button
            v-if="canEdit && ui.showResetStatusButton !== false"
            type="button"
            class="secondary-btn ghost-reset-btn"
            @click="handleResetAllStatuses"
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
        :class="['showcase-btn', { active: viewerState.retrofitShowcase }]"
        :title="retrofitZoneCount === 0 ? '暂无待改造区域' : '剥离外立面并闪动展示所有待改造区域'"
        @click="handleToggleRetrofitShowcase"
      >
        {{ showcaseBtnLabel }}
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
import { normalizeZoneRetrofitPlan } from '@/gis/building/buildingModelConfig'
import { hexToRgba } from '@/gis/amap/amap3dUtils'
import { hasValidProjectCoords } from '@/utils/projectLocationUtils'

const QUICK_PLAN_CATEGORIES = ['暖通空调', '照明节能', '围护结构', '机电自控', '室内修缮']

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
  },
  zonePlans: {
    type: Object,
    default: () => ({})
  },
  canEdit: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits(['close', 'update-zone-status', 'reset-zone-statuses', 'update-zone-plan', 'clear-zone-plan'])

const viewportRef = ref(null)
const loadingVisible = ref(true)
const loadingPercent = ref(0)
const loadError = ref('')
const panelCollapsed = ref(props.viewerConfig?.defaults?.panelCollapsed !== false)
const activeZoneId = ref(
  props.viewerConfig?.defaults?.activeZoneId || props.viewerConfig?.zones?.[0]?.id || 'stairwell'
)
const planDrawerVisible = ref(false)
const autoMarkHighlightOnSave = ref(true)
const saveFeedback = ref('')
const showcaseEmptyTip = ref('')
let saveFeedbackTimer = null
let showcaseTipTimer = null
const draftPlan = ref(normalizeZoneRetrofitPlan({}))

const viewerState = ref({
  mode: props.viewerConfig?.defaults?.mode || 'EXPLODED',
  explodePct: 100,
  retrofitShowcase: false,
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

const activeZoneObj = computed(
  () => props.viewerConfig.zones?.find((item) => item.id === activeZoneId.value) || null
)

const currentActiveZoneStatus = computed(() => {
  return props.zoneStatuses?.[activeZoneId.value] || activeZoneObj.value?.defaultStatus || 'NORMAL'
})

const currentActiveZoneStatusCfg = computed(() => getStatusConfig(currentActiveZoneStatus.value))

const currentSavedPlan = computed(() => {
  const z = activeZoneObj.value
  const raw = props.zonePlans?.[activeZoneId.value] || z?.retrofitPlan
  return normalizeZoneRetrofitPlan(raw)
})

const hasDraftPlanContent = computed(() =>
  Boolean(draftPlan.value.title || draftPlan.value.category || draftPlan.value.content)
)

const retrofitZoneCount = computed(() => {
  let count = 0
  for (const z of props.viewerConfig.zones || []) {
    const stKey = props.zoneStatuses?.[z.id] || z.defaultStatus || 'NORMAL'
    if (getStatusConfig(stKey)?.active) count += 1
  }
  return count
})

const showcaseBtnLabel = computed(() => {
  if (showcaseEmptyTip.value) return showcaseEmptyTip.value
  if (viewerState.value.retrofitShowcase) {
    return `退出改造区展示 (${retrofitZoneCount.value})`
  }
  return `一键展示改造区 (${retrofitZoneCount.value})`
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

function formatZoneOptionLabel(z) {
  const stKey = props.zoneStatuses?.[z.id] || z.defaultStatus || 'NORMAL'
  const stCfg = getStatusConfig(stKey)
  const plan = normalizeZoneRetrofitPlan(props.zonePlans?.[z.id] || z.retrofitPlan)
  const badges = []
  if (stCfg?.active) badges.push(stCfg.cn)
  if (plan.title || plan.content) badges.push('有方案')
  const floorPart = z.floor ? ` (${z.floor})` : ''
  return badges.length > 0 ? `${z.name}${floorPart} [${badges.join(' · ')}]` : `${z.name}${floorPart}`
}

function syncDraftFromSaved() {
  draftPlan.value = normalizeZoneRetrofitPlan(currentSavedPlan.value)
}

function openPlanDrawer() {
  syncDraftFromSaved()
  planDrawerVisible.value = true
  saveFeedback.value = ''
  viewerEngine?.setSelectedZone(activeZoneId.value)
}

function closePlanDrawer() {
  planDrawerVisible.value = false
  saveFeedback.value = ''
  viewerEngine?.setSelectedZone(null)
}

function handleZoneSelectChange() {
  syncDraftFromSaved()
  planDrawerVisible.value = true
  saveFeedback.value = ''
  viewerEngine?.setSelectedZone(activeZoneId.value)
}

function handleSavePlan() {
  if (!activeZoneId.value) return
  const payload = {
    ...normalizeZoneRetrofitPlan(draftPlan.value),
    updatedAt: new Date().toISOString().slice(0, 10)
  }
  emit('update-zone-plan', activeZoneId.value, payload)
  if (autoMarkHighlightOnSave.value && !currentActiveZoneStatusCfg.value?.active && hasDraftPlanContent.value) {
    const highlightKey = props.viewerConfig.statuses?.TO_RETROFIT
      ? 'TO_RETROFIT'
      : (props.viewerConfig.statuses?.INSPECTION
          ? 'INSPECTION'
          : Object.entries(props.viewerConfig.statuses || {}).find(([, cfg]) => cfg?.active)?.[0])
    if (highlightKey) {
      emit('update-zone-status', activeZoneId.value, highlightKey)
    }
  }
  saveFeedback.value = '已保存'
  clearTimeout(saveFeedbackTimer)
  saveFeedbackTimer = setTimeout(() => {
    saveFeedback.value = ''
  }, 1800)
}

function handleClearPlan() {
  if (!activeZoneId.value) return
  emit('clear-zone-plan', activeZoneId.value)
  draftPlan.value = normalizeZoneRetrofitPlan({})
  saveFeedback.value = ''
}

function handleResetAllStatuses() {
  emit('reset-zone-statuses')
  saveFeedback.value = ''
}

function handleModeClick(modeId) {
  viewerEngine?.setDisplayMode(modeId, true)
}

function handleToggleRetrofitShowcase() {
  const res = viewerEngine?.toggleRetrofitShowcase()
  if (res && res.count === 0) {
    showcaseEmptyTip.value = '暂无待改造区域'
    clearTimeout(showcaseTipTimer)
    showcaseTipTimer = setTimeout(() => {
      showcaseEmptyTip.value = ''
    }, 2000)
  } else {
    showcaseEmptyTip.value = ''
  }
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
  planDrawerVisible.value = false
  saveFeedback.value = ''
  panelCollapsed.value = props.viewerConfig?.defaults?.panelCollapsed !== false
  activeZoneId.value =
    props.viewerConfig?.defaults?.activeZoneId || props.viewerConfig?.zones?.[0]?.id || 'stairwell'
  syncDraftFromSaved()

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
      syncDraftFromSaved()
      planDrawerVisible.value = true
      saveFeedback.value = ''
    }
  })
}

watch(
  [activeZoneId, () => props.zonePlans?.[activeZoneId.value]],
  () => {
    syncDraftFromSaved()
  },
  { immediate: true }
)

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
  clearTimeout(saveFeedbackTimer)
  clearTimeout(showcaseTipTimer)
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

/* Right Side Panel & Compact Edge Trigger */
.side-panel-edge-btn {
  position: absolute;
  top: 16px;
  right: 0;
  z-index: 20;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 8px 11px 8px 13px;
  border-radius: 10px 0 0 10px;
  border-right: none;
  font-size: 12px;
  font-weight: 600;
  color: #e2e8f0;
  cursor: pointer;
}

.side-panel-edge-btn:hover {
  color: #ffffff;
  border-color: rgba(125, 211, 252, 0.55);
}

.edge-arrow {
  font-size: 14px;
  line-height: 1;
  color: #38bdf8;
}

.side-panel {
  position: absolute;
  top: 16px;
  right: 16px;
  z-index: 20;
  width: 272px;
  overflow: hidden;
}

/* Right Popout Retrofit Plan Drawer */
.retrofit-plan-drawer {
  position: absolute;
  top: 16px;
  right: 304px;
  z-index: 25;
  width: 348px;
  max-height: calc(100vh - 115px);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.retrofit-plan-drawer.is-panel-collapsed {
  top: 60px;
  right: 16px;
  max-height: calc(100vh - 155px);
}

.drawer-title-wrap {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.floor-badge {
  background: rgba(56, 189, 248, 0.22);
  border: 1px solid rgba(56, 189, 248, 0.45);
  color: #7dd3fc;
  font-size: 11px;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 5px;
  flex-shrink: 0;
}

.drawer-title-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.drawer-header-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.drawer-body {
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  overflow-y: auto;
}

.field-group {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.field-label {
  font-size: 11px;
  font-weight: 600;
  color: #cbd5e1;
}

.field-input,
.field-textarea {
  width: 100%;
  box-sizing: border-box;
  padding: 7px 9px;
  border-radius: 7px;
  background: rgba(30, 41, 59, 0.92);
  border: 1px solid rgba(148, 163, 184, 0.28);
  color: #f8fafc;
  font-size: 12px;
  font-family: inherit;
  outline: none;
  user-select: text;
}

.field-input:focus,
.field-textarea:focus {
  border-color: #38bdf8;
}

.field-textarea {
  resize: vertical;
  min-height: 86px;
  line-height: 1.45;
}

.quick-cat-row {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.cat-chip {
  padding: 2px 8px;
  border-radius: 99px;
  border: 1px solid rgba(148, 163, 184, 0.26);
  background: rgba(30, 41, 59, 0.72);
  color: #cbd5e1;
  font-size: 11px;
  cursor: pointer;
}

.cat-chip.active,
.cat-chip:hover {
  border-color: #38bdf8;
  background: rgba(14, 165, 233, 0.22);
  color: #f0f9ff;
}

.plan-updated-tip {
  font-size: 11px;
  color: #94a3b8;
}

.drawer-footer {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-top: 2px;
}

.primary-save-btn {
  flex: 1;
  padding: 8px 12px;
  border-radius: 8px;
  border: 1px solid rgba(56, 189, 248, 0.6);
  background: linear-gradient(135deg, #0284c7, #2563eb);
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
}

.primary-save-btn:hover {
  filter: brightness(1.08);
}

.clear-plan-btn {
  width: auto;
  padding: 8px 12px;
}

@media (max-width: 1100px) {
  .side-panel {
    width: 244px;
  }
  .retrofit-plan-drawer:not(.is-panel-collapsed) {
    right: 274px;
  }
  .hud-header {
    max-width: 330px;
    padding: 10px 12px;
  }
}

@media (max-width: 960px) {
  .retrofit-plan-drawer {
    right: 16px;
    z-index: 30;
    width: min(348px, calc(100vw - 32px));
  }
}

@media (max-width: 768px) {
  .hud-header {
    top: 10px;
    left: 10px;
    right: 92px;
    max-width: none;
    padding: 9px 12px;
    gap: 6px;
  }
  .hud-header h1 {
    font-size: 13.5px;
  }
  .subtitle {
    display: none;
  }
  .side-panel-edge-btn {
    top: 12px;
    padding: 7px 10px;
  }
  .side-panel {
    top: auto;
    left: 10px;
    right: 10px;
    bottom: 76px;
    width: auto;
    max-height: 54dvh;
    z-index: 26;
  }
  .panel-body {
    max-height: calc(54dvh - 46px);
  }
  .retrofit-plan-drawer,
  .retrofit-plan-drawer.is-panel-collapsed {
    top: auto;
    left: 10px;
    right: 10px;
    bottom: 76px;
    width: auto;
    max-height: 62dvh;
    z-index: 32;
  }
  .bottom-dock {
    bottom: calc(10px + env(safe-area-inset-bottom));
    left: 10px;
    right: 10px;
    transform: none;
    max-width: none;
    padding: 8px 10px;
    gap: 8px;
    justify-content: space-between;
  }
  .divider-v {
    display: none;
  }
  .slider-group {
    width: 100%;
    justify-content: space-between;
  }
  .slider-group input[type='range'] {
    flex: 1;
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
  border: 1px solid rgba(148, 163, 184, 0.28);
  border-radius: 7px;
  padding: 4px 10px;
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.icon-btn:hover {
  background: rgba(56, 189, 248, 0.22);
  border-color: rgba(125, 211, 252, 0.55);
  color: #ffffff;
}

.drawer-close-btn {
  width: 28px;
  height: 28px;
  padding: 0;
  border-radius: 7px;
  background: rgba(148, 163, 184, 0.16);
  border: 1px solid rgba(148, 163, 184, 0.28);
  color: #e2e8f0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.drawer-close-btn:hover {
  background: rgba(239, 68, 68, 0.3);
  border-color: rgba(248, 113, 113, 0.6);
  color: #ffffff;
}

.panel-body {
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-height: calc(100vh - 150px);
  overflow-y: auto;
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

.status-pill {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 7px;
  border-radius: 99px;
}

.plan-preview-box {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 8px 10px;
  border-radius: 8px;
  background: rgba(30, 41, 59, 0.62);
  border: 1px solid rgba(148, 163, 184, 0.2);
}

.plan-preview-title {
  font-size: 12px;
  font-weight: 600;
  color: #f1f5f9;
  line-height: 1.35;
}

.plan-preview-meta {
  font-size: 11px;
  color: #94a3b8;
}

.open-plan-btn {
  padding: 6px 8px;
  border-color: rgba(56, 189, 248, 0.42);
  background: rgba(14, 165, 233, 0.16);
  color: #bae6fd;
}

.open-plan-btn:hover {
  background: rgba(14, 165, 233, 0.3);
  color: #ffffff;
}

.zone-hint {
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.4;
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
  flex-wrap: wrap;
}

.mode-btn,
.showcase-btn {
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

.mode-btn:hover {
  background: rgba(51, 65, 85, 0.92);
}

.showcase-btn {
  border-color: rgba(255, 106, 0, 0.55);
  background: rgba(234, 88, 12, 0.24);
  color: #fed7aa;
}

.showcase-btn:hover {
  background: rgba(234, 88, 12, 0.42);
  color: #ffffff;
}

.showcase-btn.active {
  border-color: #fbbf24;
  background: linear-gradient(135deg, #ea580c, #dc2626);
  color: #ffffff;
  box-shadow: 0 0 14px rgba(255, 77, 26, 0.65);
  animation: bv-showcase-glow 1.1s infinite ease-in-out;
}

@keyframes bv-showcase-glow {
  0%,
  100% {
    box-shadow: 0 0 10px rgba(255, 77, 26, 0.5);
  }
  50% {
    box-shadow: 0 0 20px rgba(251, 191, 36, 0.85);
  }
}

.mode-btn.active {
  background: #2563eb;
  border-color: #60a5fa;
  color: #ffffff;
  box-shadow: 0 0 12px rgba(37, 99, 235, 0.45);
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
