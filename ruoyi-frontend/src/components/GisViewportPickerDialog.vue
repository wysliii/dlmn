<template>
  <el-dialog
    :model-value="modelValue"
    title="可视化选定默认地图视角"
    width="880px"
    append-to-body
    destroy-on-close
    @update:model-value="$emit('update:modelValue', $event)"
    @opened="initPreviewEngine"
    @closed="disposePreviewEngine"
  >
    <div class="picker-toolbar">
      <div class="toolbar-left">
        <el-button size="small" @click="jumpChinaOverview">全国全景</el-button>
        <el-button size="small" @click="fitLocatedProjects">框选全部项目</el-button>
        <el-select
          v-model="selectedProv"
          clearable
          filterable
          size="small"
          placeholder="快速定位省份"
          style="width: 150px"
          @change="handleSelectProvince"
        >
          <el-option
            v-for="p in provinceOptions"
            :key="p.shortName"
            :label="p.shortName"
            :value="p.shortName"
          />
        </el-select>
      </div>
      <div class="toolbar-right">
        <el-button size="small" @click="handleResetNorth">指北复位</el-button>
        <el-button-group size="small">
          <el-button title="拉近" @click="zoomBy(0.68)">+</el-button>
          <el-button title="拉远" @click="zoomBy(1.45)">−</el-button>
        </el-button-group>
        <div class="pitch-ctrl">
          <span class="pitch-lbl">倾角</span>
          <el-slider
            v-model="livePitch"
            :min="0"
            :max="75"
            size="small"
            style="width: 96px"
            @input="handlePitchChange"
          />
          <span class="pitch-val tabular-nums">{{ livePitch }}°</span>
        </div>
      </div>
    </div>

    <div class="picker-stage">
      <div ref="stageRef" class="picker-canvas"></div>
      <AmapCenterPin variant="blue" :lifting="isViewportMoving" />
      <AmapLocateButton
        theme="dark"
        size="md"
        class="stage-locate-btn"
        :loading="locatingUser"
        :located="Boolean(userLocation)"
        title="定位当前位置"
        @click="handleLocateCurrentPosition"
      />
      <div class="stage-hud tabular-nums">
        <span>中心经度：{{ liveLng.toFixed(4) }}°E</span>
        <span>中心纬度：{{ liveLat.toFixed(4) }}°N</span>
        <span>视距：{{ liveDistanceKm }} km</span>
        <span>倾角：{{ livePitch }}°</span>
        <span class="hud-tip">左键拖动平移 · 滚轮缩放视距 · 右键拖动调倾角</span>
      </div>
    </div>

    <template #footer>
      <div class="dialog-footer">
        <span class="footer-note">确认后将自动关闭“初始自动适配项目”，并回填当前视角经纬度、视距与默认倾斜角。</span>
        <div style="display: flex; gap: 8px">
          <el-button @click="$emit('update:modelValue', false)">取消</el-button>
          <el-button type="primary" @click="confirmView">采用当前视角</el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useProjectStore } from '@/store/projectStore'
import { useMapConfigStore } from '@/store/mapConfigStore'
import { useAuthStore } from '@/store/authStore'
import { hasValidProjectCoords } from '@/utils/projectLocationUtils'
import { locateCurrentPosition } from '@/utils/mapGeolocation'
import AmapCenterPin from '@/components/map/AmapCenterPin.vue'
import AmapLocateButton from '@/components/map/AmapLocateButton.vue'
import { Amap3DEngine } from '@/gis/amap/Amap3DEngine'
import { GeoEngine } from '@/gis/core/GeoEngine'
import { computeBoundsView } from '@/gis/core/coords'
import { BaseMapLayer } from '@/gis/layers/BaseMapLayer'
import { ProvinceBoundaryLayer } from '@/gis/layers/ProvinceBoundaryLayer'
import { ProjectMarkerLayer } from '@/gis/layers/ProjectMarkerLayer'
import { isAmapBasemap, resolveEffectiveBasemap } from '@/gis/sources/tileSources'
import chinaProvincesGeo from '@/gis/data/chinaProvincesGeo.json'

const props = defineProps({
  modelValue: {
    type: Boolean,
    default: false
  },
  initialView: {
    type: Object,
    default: () => ({
      lng: 105.0,
      lat: 36.2,
      distanceKm: 4500,
      pitchDeg: 34,
      basemap: 'satellite',
      activeProvince: ''
    })
  }
})

const emit = defineEmits(['update:modelValue', 'confirm'])

const projectStore = useProjectStore()
const mapConfigStore = useMapConfigStore()
const authStore = useAuthStore()

const stageRef = ref(null)
const selectedProv = ref('')
const liveLng = ref(105.0)
const liveLat = ref(36.2)
const liveDistanceKm = ref(4500)
const livePitch = ref(34)
const isViewportMoving = ref(false)
const locatingUser = ref(false)
const userLocation = ref(null)

let engine = null
let amapEngine = null
let mountToken = 0
let baseMapLayer = null
let provinceLayer = null
let markerLayer = null
let viewportMoveTimer = null

const provinceOptions = computed(() =>
  (chinaProvincesGeo.features || [])
    .map((f) => f.properties)
    .filter((p) => p && !p.isNineDash && p.shortName)
)

const locatedLeaves = computed(() =>
  (projectStore.projects || []).filter(
    (p) => p && p.nodeType !== 'GROUP' && hasValidProjectCoords(p)
  )
)

const getAuthToken = () => {
  if (typeof localStorage === 'undefined') return ''
  return localStorage.getItem('ry_loadsim_token') || ''
}

function getActiveProvinceBounds(shortName) {
  if (!shortName) return null
  if (amapEngine) return amapEngine.getProvinceBounds(shortName)
  return provinceLayer?.getProvinceBounds(shortName) || null
}

function markViewportMoving() {
  isViewportMoving.value = true
  if (viewportMoveTimer) clearTimeout(viewportMoveTimer)
  viewportMoveTimer = setTimeout(() => {
    isViewportMoving.value = false
    viewportMoveTimer = null
  }, 180)
}

function syncReadoutFromEngine() {
  if (amapEngine) {
    const c = amapEngine.getCenterLngLat()
    liveLng.value = Number(c.lng.toFixed(4))
    liveLat.value = Number(c.lat.toFixed(4))
    liveDistanceKm.value = Math.max(1, Math.min(10000, Number(amapEngine.getDistanceKm().toFixed(1))))
    livePitch.value = Math.max(0, Math.min(75, Math.round(amapEngine.getPitchDeg())))
    return
  }
  if (!engine) return
  const c = engine.getCenterLngLat()
  const dist =
    engine.camera && engine.controls
      ? engine.camera.position.distanceTo(engine.controls.target)
      : liveDistanceKm.value
  liveLng.value = Number(c.lng.toFixed(4))
  liveLat.value = Number(c.lat.toFixed(4))
  liveDistanceKm.value = Math.max(1, Math.min(10000, Number(dist.toFixed(1))))
  livePitch.value = Math.max(0, Math.min(75, Math.round(engine.getPitchDeg?.() ?? livePitch.value)))
}

async function initPreviewEngine() {
  if (!stageRef.value) return
  disposePreviewEngine()
  const token = ++mountToken

  if (
    authStore.hasPermi(['loadsim:project:list', 'loadsim:home:view']) &&
    (projectStore.projects || []).length === 0
  ) {
    await projectStore.fetchProjects().catch(() => {})
  }
  await mapConfigStore.fetchRuntimeConfig().catch(() => {})
  if (token !== mountToken || !stageRef.value) return

  const iv = props.initialView || {}
  const initLng = Number.isFinite(Number(iv.lng)) ? Number(iv.lng) : 105.0
  const initLat = Number.isFinite(Number(iv.lat)) ? Number(iv.lat) : 36.2
  const initDist = Math.max(1, Math.min(10000, Number(iv.distanceKm) || 4500))
  const initPitch = Math.max(0, Math.min(75, Number(iv.pitchDeg ?? 48)))
  const requestedBasemap = iv.basemap || 'amap_darkblue'
  selectedProv.value = iv.activeProvince || ''

  liveLng.value = initLng
  liveLat.value = initLat
  liveDistanceKm.value = Number(initDist.toFixed(1))
  livePitch.value = Math.round(initPitch)

  const tileSource = mapConfigStore.tiandituTileSource
  const amapSrc = {
    configured: Boolean(mapConfigStore.configured && mapConfigStore.amapKey),
    amapKey: mapConfigStore.amapKey,
    securityJsCode: mapConfigStore.amapSecurityCode
  }
  const effBasemap = resolveEffectiveBasemap(requestedBasemap, tileSource, amapSrc)

  if (isAmapBasemap(effBasemap)) {
    try {
      const inst = new Amap3DEngine(stageRef.value, {
        amapKey: amapSrc.amapKey,
        securityJsCode: amapSrc.securityJsCode,
        basemap: effBasemap,
        showBuildings3D: true,
        showProvinceBoundaries: true,
        clusterEnabled: true,
        labelsVisible: false,
        flylinesVisible: false,
        initialCenter: { lng: initLng, lat: initLat, distance: initDist, pitchDeg: initPitch },
        onCameraMove: () => {
          markViewportMoving()
          syncReadoutFromEngine()
        }
      })
      await inst.init()
      if (token !== mountToken) {
        inst.dispose()
        return
      }
      amapEngine = inst
      amapEngine.setProjects(locatedLeaves.value)
      if (selectedProv.value) {
        amapEngine.setActiveProvince(selectedProv.value)
        if (!Number.isFinite(Number(iv.lng)) || iv.distanceKm == null) {
          const pb = amapEngine.getProvinceBounds(selectedProv.value)
          if (pb) {
            amapEngine.jumpTo({ lng: pb.lng, lat: pb.lat, distance: pb.distance, pitchDeg: initPitch })
          }
        }
      }
      if (userLocation.value) {
        amapEngine.setUserLocation(userLocation.value)
      }
      syncReadoutFromEngine()
      return
    } catch (err) {
      console.warn('[GisViewportPickerDialog] AMap 3D init failed, falling back:', err)
      if (token !== mountToken || !stageRef.value) return
    }
  }

  const threeBasemap = isAmapBasemap(effBasemap)
    ? resolveEffectiveBasemap(requestedBasemap, tileSource, null)
    : effBasemap

  provinceLayer = new ProvinceBoundaryLayer({
    offlineMode: threeBasemap === 'offline'
  })
  const provBounds =
    selectedProv.value && (!Number.isFinite(Number(iv.lng)) || iv.distanceKm == null)
      ? provinceLayer.getProvinceBounds(selectedProv.value)
      : null

  engine = new GeoEngine(stageRef.value, {
    initialCenter: provBounds
      ? { lng: provBounds.lng, lat: provBounds.lat, distance: provBounds.distance, pitchDeg: initPitch }
      : { lng: initLng, lat: initLat, distance: initDist, pitchDeg: initPitch },
    onCameraMove: () => {
      markViewportMoving()
      syncReadoutFromEngine()
    }
  })

  baseMapLayer = new BaseMapLayer({
    mode: threeBasemap,
    tileSource,
    getAuthToken,
    useExternalProvinceOffline: true,
    onModeChange: (eff) => {
      provinceLayer?.setOfflineMode(eff === 'offline')
    }
  })

  markerLayer = new ProjectMarkerLayer({
    clusterEnabled: true,
    labelsVisible: false,
    onClusterClick: ({ lng, lat, expansionZoom }) => {
      const dist = Math.max(12, Math.min(3200, Math.pow(2, 16.4 - (expansionZoom || 8))))
      engine?.flyTo({ lng, lat, distance: dist, durationMs: 520 })
    }
  })

  engine.addLayer(baseMapLayer)
  engine.addLayer(provinceLayer)
  engine.addLayer(markerLayer)
  markerLayer.setData(locatedLeaves.value)
  if (selectedProv.value) {
    provinceLayer.setActiveProvince(selectedProv.value)
  }
  if (userLocation.value) {
    engine.setUserLocation(userLocation.value)
  }
  syncReadoutFromEngine()
}

function jumpChinaOverview() {
  selectedProv.value = ''
  amapEngine?.setActiveProvince('')
  provinceLayer?.setActiveProvince('')
  ;(amapEngine || engine)?.flyTo({
    lng: 105.0,
    lat: 36.2,
    distance: 4500,
    pitchDeg: livePitch.value,
    azimuthRad: 0,
    durationMs: 600
  })
}

function fitLocatedProjects() {
  if (locatedLeaves.value.length === 0) {
    ElMessage.info('当前暂无已定位项目，将回到全国全景视角')
    jumpChinaOverview()
    return
  }
  selectedProv.value = ''
  amapEngine?.setActiveProvince('')
  provinceLayer?.setActiveProvince('')
  const bounds = computeBoundsView(locatedLeaves.value, { lng: 105.0, lat: 36.2, distance: 4500 })
  ;(amapEngine || engine)?.flyTo({
    lng: bounds.lng,
    lat: bounds.lat,
    distance: bounds.distance,
    pitchDeg: livePitch.value,
    azimuthRad: 0,
    durationMs: 600
  })
}

function handleSelectProvince(shortName) {
  amapEngine?.setActiveProvince(shortName || '')
  provinceLayer?.setActiveProvince(shortName || '')
  if (!shortName) return
  const b = getActiveProvinceBounds(shortName)
  if (b) {
    ;(amapEngine || engine)?.flyTo({
      lng: b.lng,
      lat: b.lat,
      distance: b.distance,
      pitchDeg: livePitch.value,
      durationMs: 600
    })
  }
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
    selectedProv.value = ''
    amapEngine?.setActiveProvince('')
    provinceLayer?.setActiveProvince('')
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
      distance: res.isApproximate ? 28 : 4,
      pitchDeg: livePitch.value,
      durationMs: 650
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

function zoomBy(factor) {
  ;(amapEngine || engine)?.zoomBy(factor, 220)
}

function handleResetNorth() {
  ;(amapEngine || engine)?.resetNorth(320)
}

function handlePitchChange(val) {
  ;(amapEngine || engine)?.setPitchDeg(Number(val))
}

function confirmView() {
  syncReadoutFromEngine()
  emit('confirm', {
    autoFitProjects: false,
    defaultCenterLng: Math.round(Math.max(-180, Math.min(180, liveLng.value)) * 10000) / 10000,
    defaultCenterLat: Math.round(Math.max(-85, Math.min(85, liveLat.value)) * 10000) / 10000,
    defaultDistanceKm: Math.max(1, Math.min(10000, Math.round(liveDistanceKm.value * 10) / 10)),
    defaultPitchDeg: Math.max(0, Math.min(75, Math.round(livePitch.value)))
  })
  emit('update:modelValue', false)
}

function disposePreviewEngine() {
  mountToken += 1
  if (viewportMoveTimer) {
    clearTimeout(viewportMoveTimer)
    viewportMoveTimer = null
  }
  isViewportMoving.value = false
  amapEngine?.dispose()
  amapEngine = null
  engine?.dispose()
  engine = null
  baseMapLayer = null
  provinceLayer = null
  markerLayer = null
}

onBeforeUnmount(() => {
  disposePreviewEngine()
})
</script>

<style scoped>
.picker-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.toolbar-left,
.toolbar-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.pitch-ctrl {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--es-surface-sub, #f8fafc);
  border: 1px solid var(--es-border, #e2e8f0);
}

.pitch-lbl,
.pitch-val {
  font-size: 12px;
  color: var(--es-text-regular, #475569);
}

.picker-stage {
  position: relative;
  height: 440px;
  width: 100%;
  border-radius: 10px;
  overflow: hidden;
  background: #040c1f;
  border: 1px solid rgba(59, 130, 246, 0.35);
}

.picker-canvas {
  width: 100%;
  height: 100%;
}

.stage-locate-btn {
  position: absolute;
  right: 12px;
  bottom: 52px;
  z-index: 8;
}

.stage-hud {
  position: absolute;
  left: 12px;
  right: 12px;
  bottom: 10px;
  z-index: 6;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  padding: 7px 12px;
  border-radius: 8px;
  background: rgba(6, 20, 46, 0.84);
  backdrop-filter: blur(8px);
  border: 1px solid rgba(96, 165, 250, 0.28);
  color: #e0f2fe;
  font-size: 12px;
  pointer-events: none;
}

.hud-tip {
  margin-left: auto;
  color: rgba(147, 197, 253, 0.86);
}

.dialog-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.footer-note {
  font-size: 12px;
  color: var(--es-text-secondary, #64748b);
}

@media (max-width: 768px) {
  .picker-stage {
    height: 310px;
  }
  .hud-tip {
    display: none;
  }
  .stage-hud {
    left: 8px;
    right: 8px;
    bottom: 8px;
    gap: 8px;
    padding: 6px 10px;
    font-size: 11px;
  }
  .dialog-footer > div {
    width: 100%;
    justify-content: flex-end;
  }
}
</style>
