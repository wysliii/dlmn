<template>
  <div class="scada-3d-wrapper" :class="`theme-${sceneTheme}`" :style="wrapper3dBgStyle">
    <!-- 叠加在 3D 背景色之上的上传背景底图层 -->
    <div
      v-if="hasCustomBgImage && bg3dOverlayMode === 'backdrop'"
      class="scada-3d-bg-image-overlay"
      :style="bg3dImageOverlayStyle"
    />
    <div ref="containerRef" class="scada-3d-canvas"></div>

    <!-- 顶部弹性叠加栏：控制浮窗与 KPI 指标自动换行防重叠 -->
    <div class="scada-3d-top-overlay">
      <div class="scada-3d-hud">
        <div class="hud-header-row">
          <div class="hud-title">3D 数字孪生场景控制</div>
          <div style="display: flex; align-items: center; gap: 6px; flex-wrap: wrap">
            <el-button
              v-if="isPhone"
              size="small"
              type="primary"
              plain
              @click="hudCollapsed = !hudCollapsed"
            >
              {{ hudCollapsed ? '展开控制' : '收起' }}
            </el-button>
            <el-radio-group
              v-show="!isPhone || !hudCollapsed"
              v-model="sceneTheme"
              size="small"
              class="theme-switcher"
              @change="onManual3DThemeChange"
            >
              <el-radio-button value="studio">洁净白底</el-radio-button>
              <el-radio-button value="daylight">晴朗园区</el-radio-button>
              <el-radio-button value="cyber">深蓝夜视</el-radio-button>
            </el-radio-group>
            <el-radio-group
              v-if="hasCustomBgImage"
              v-show="!isPhone || !hudCollapsed"
              v-model="bg3dOverlayMode"
              size="small"
              title="切换上传背景图在 3D 场景中的叠加方式"
            >
              <el-radio-button value="backdrop">3D背景叠加</el-radio-button>
              <el-radio-button value="floor">3D台地贴图</el-radio-button>
            </el-radio-group>
          </div>
        </div>
        <div v-show="!isPhone || !hudCollapsed" class="hud-collapsible-body">
          <div class="hud-btns">
            <el-button size="small" type="primary" plain @click="setCameraPreset('iso')">45° 立体全景</el-button>
            <el-button size="small" plain @click="setCameraPreset('top')">顶视俯瞰</el-button>
            <el-button size="small" plain @click="setCameraPreset('front')">低视角平视</el-button>
            <el-button v-if="selectedNodeObj" size="small" type="info" plain @click="focusNodeInCamera(selectedNodeObj)">
              近距聚焦
            </el-button>
            <el-button
              v-if="selectedNodeHasDoor"
              size="small"
              :type="selectedDoorOpen ? 'warning' : 'success'"
              @click="emit('toggle-door', selectedNodeObj)"
            >
              {{ selectedDoorOpen ? '关门' : '开门查电芯' }}
            </el-button>
            <el-button v-if="hasAnyDoorDevice" size="small" plain @click="toggleAllDoors">
              {{ anyDoorClosed ? '全部开门' : '全部关门' }}
            </el-button>
            <el-button size="small" :type="autoRotate ? 'success' : 'default'" plain @click="autoRotate = !autoRotate">
              {{ autoRotate ? '停止巡航' : '自动巡航' }}
            </el-button>
          </div>
          <div v-if="canExport" class="hud-btns" style="margin-top: 6px">
            <el-button size="small" type="success" @click="download3DSvg">导出可旋转 3D SVG (.svg)</el-button>
            <el-button size="small" type="primary" plain @click="exportInteractive3DHtml">导出 WebGL 3D 网页 (.html)</el-button>
            <el-button size="small" type="warning" plain @click="export3DGlb">导出 3D 模型 (.glb)</el-button>
            <el-button size="small" plain @click="export3DPng">导出高清图 (.png)</el-button>
            <el-button size="small" type="info" plain @click="openInteractivePreview('svg')">预览导出旋转效果</el-button>
          </div>
          <div class="hud-tip">
            左键拖拽旋转 · 滚轮拉近查看细节（最近 2m） · 双击设备自动近距聚焦 · 点击储能柜门可开关门并点击内部电池包查电芯
          </div>
        </div>
      </div>

      <!-- 悬浮展示画布中的 KPI 指标卡 -->
      <div v-if="kpiNodes.length > 0" class="scada-3d-kpi-bar">
        <div
          v-for="kpi in kpiNodes"
          :key="kpi.id"
          class="kpi-pill"
          :style="{ borderColor: kpi.color || '#0284c7' }"
          @click="emit('select-node', kpi.id)"
        >
          <span class="kpi-name">{{ kpi.name }}</span>
          <span class="kpi-val" :style="{ color: kpi.color || '#0284c7' }">
            {{ kpi.props?.activePower ?? 0 }} {{ kpi.props?.unit || '' }}
          </span>
        </div>
      </div>
    </div>

    <!-- 导出文件实时交互预览弹窗（直接验看 .svg / .html 导出后的 3D 旋转效果） -->
    <el-dialog
      v-model="previewDialogVisible"
      title="导出文件三维旋转在线预览"
      width="88%"
      top="4vh"
      destroy-on-close
      append-to-body
    >
      <div class="preview-toolbar">
        <el-radio-group v-model="previewKind" size="small" @change="refreshInteractivePreview">
          <el-radio-button value="svg">预览可旋转 3D SVG (.svg)</el-radio-button>
          <el-radio-button value="html">预览离线 WebGL 3D 网页 (.html)</el-radio-button>
        </el-radio-group>
        <el-button
          size="small"
          type="success"
          @click="previewKind === 'svg' ? download3DSvg() : exportInteractive3DHtml()"
        >
          下载当前 {{ previewKind === 'svg' ? '.svg' : '.html' }} 文件
        </el-button>
      </div>
      <iframe
        v-if="previewSrcdoc"
        :srcdoc="previewSrcdoc"
        class="export-preview-iframe"
      />
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, watch, nextTick, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { CSS2DRenderer, CSS2DObject } from 'three/examples/jsm/renderers/CSS2DRenderer.js'
import { SVGRenderer } from 'three/examples/jsm/renderers/SVGRenderer.js'
import { GLTFExporter } from 'three/examples/jsm/exporters/GLTFExporter.js'
import { RoomEnvironment } from 'three/examples/jsm/environments/RoomEnvironment.js'
import viewerRuntimeCode from './standalone3dRuntime.bundle.txt?raw'
import { buildInteractiveSvgPayload, attachInteractive3DSvgBehavior } from './scada3dSvgInteractive.js'
import { useViewport } from '@/composables/useViewport'
import {
  inferEdgeMedium,
  hasCabinetDoor,
  isPrimary2DSymbol,
  isPrimary2DSwitch,
  resolvePrimarySymbolCodeVisible,
  resolveSymLinePortRatio,
  resolveBusbarEdgePortRatio,
  resolveNodeFontSizes
} from './scadaSymbols.js'

const sanitizeId = (val) => String(val || 'x').replace(/[^a-zA-Z0-9_]/g, '_')

const props = defineProps({
  nodes: { type: Array, default: () => [] },
  edges: { type: Array, default: () => [] },
  canvasConfig: { type: Object, required: true },
  selectedId: { type: String, default: null },
  selectedPackKey: { type: String, default: null },
  active: { type: Boolean, default: true },
  canExport: { type: Boolean, default: true }
})

const emit = defineEmits(['select-node', 'toggle-switch', 'toggle-door', 'toggle-all-doors', 'inspect-pack'])

const { isPhone } = useViewport()
const hudCollapsed = ref(isPhone.value)
watch(isPhone, (phone) => {
  hudCollapsed.value = phone
})

const isNodeDoorOpen = (n) => {
  if (!n) return false
  if (n.props?.doorOpen !== undefined) return Boolean(n.props.doorOpen)
  return ['battery_rack', 'bess_rack_container'].includes(n.type)
}

const selectedNodeObj = computed(() => props.nodes.find((n) => n.id === props.selectedId) || null)
const selectedNodeHasDoor = computed(() => Boolean(selectedNodeObj.value && hasCabinetDoor(selectedNodeObj.value.type)))
const selectedDoorOpen = computed(() => isNodeDoorOpen(selectedNodeObj.value))
const hasAnyDoorDevice = computed(() => props.nodes.some((n) => hasCabinetDoor(n.type)))
const anyDoorClosed = computed(() => props.nodes.some((n) => hasCabinetDoor(n.type) && !isNodeDoorOpen(n)))

const toggleAllDoors = () => {
  emit('toggle-all-doors', anyDoorClosed.value)
}

const SCENE_THEMES = {
  daylight: {
    isDark: false,
    skyBg: '#dce8f5',
    fogColor: '#dce8f5',
    fogDensity: 0.0042,
    groundColor: 0xcbd6e2,
    apronColor: 0xdbe3ec,
    curbColor: 0x94a3b8,
    gridMain: 0xb0c0d2,
    gridSub: 0xc1cedb,
    gridOpacity: 0.24,
    svgGridStroke: '#94a3b8',
    svgGridOpacity: '0.22',
    plinthColor: 0xe2e8f0,
    plinthSkirt: 0x64748b,
    envIntensity: 0.68,
    ambientColor: 0xffffff,
    ambientIntensity: 0.85,
    hemiSky: 0xe0f2fe,
    hemiGround: 0x94a3b8,
    hemiIntensity: 0.8,
    keyColor: 0xfff8eb,
    keyIntensity: 1.85,
    rimColor: 0xbae6fd,
    rimIntensity: 0.6,
    exposure: 1.05,
    tagBg: '#ffffff',
    tagText: '#0f172a',
    tagOpacity: 0.94
  },
  studio: {
    isDark: false,
    skyBg: '#f8fafc',
    fogColor: '#f8fafc',
    fogDensity: 0.0026,
    groundColor: 0xf1f5f9,
    apronColor: 0xffffff,
    curbColor: 0xcbd5e1,
    gridMain: 0xdbe2ea,
    gridSub: 0xe2e8f0,
    gridOpacity: 0.22,
    svgGridStroke: '#e2e8f0',
    svgGridOpacity: '0.45',
    plinthColor: 0xffffff,
    plinthSkirt: 0x94a3b8,
    envIntensity: 0.78,
    ambientColor: 0xffffff,
    ambientIntensity: 1.0,
    hemiSky: 0xffffff,
    hemiGround: 0xe2e8f0,
    hemiIntensity: 0.85,
    keyColor: 0xffffff,
    keyIntensity: 1.75,
    rimColor: 0xe0f2fe,
    rimIntensity: 0.55,
    exposure: 1.04,
    tagBg: '#ffffff',
    tagText: '#0f172a',
    tagOpacity: 0.96
  },
  cyber: {
    isDark: true,
    skyBg: '#0c172b',
    fogColor: '#0c172b',
    fogDensity: 0.0052,
    groundColor: 0x16233b,
    apronColor: 0x1d2d4a,
    curbColor: 0x334155,
    gridMain: 0x263f66,
    gridSub: 0x1b2e4d,
    gridOpacity: 0.25,
    svgGridStroke: '#1e3a5f',
    svgGridOpacity: '0.32',
    plinthColor: 0x24344d,
    plinthSkirt: 0x0f172a,
    envIntensity: 0.58,
    ambientColor: 0xe2e8f0,
    ambientIntensity: 0.95,
    hemiSky: 0x93c5fd,
    hemiGround: 0x1e293b,
    hemiIntensity: 0.7,
    keyColor: 0xf8fafc,
    keyIntensity: 1.65,
    rimColor: 0x38bdf8,
    rimIntensity: 0.75,
    exposure: 1.15,
    tagBg: '#0b1426',
    tagText: '#f1f5f9',
    tagOpacity: 0.92
  }
}

const containerRef = ref(null)
const autoRotate = ref(false)
const sceneTheme = ref(props.canvasConfig?.theme === 'dark' ? 'cyber' : 'studio')
const bg3dOverlayMode = ref('backdrop') // 'backdrop' | 'floor'
const preferCanvasBgColor = ref(false)
const previewDialogVisible = ref(false)
const previewKind = ref('svg')
const previewSrcdoc = ref('')

const hasCustomBgImage = computed(() => Boolean(props.canvasConfig?.bgImage))

const effective3DBgColor = computed(() => {
  const th = SCENE_THEMES[sceneTheme.value] || SCENE_THEMES.daylight
  const cfgColor = props.canvasConfig?.bgColor
  if (preferCanvasBgColor.value && cfgColor) {
    return cfgColor
  }
  if (cfgColor && cfgColor !== '#ffffff' && cfgColor !== '#0b1220') {
    return cfgColor
  }
  return th.skyBg
})

const wrapper3dBgStyle = computed(() => ({
  backgroundColor: effective3DBgColor.value
}))

const bg3dImageOverlayStyle = computed(() => {
  if (!props.canvasConfig?.bgImage) return {}
  const fit = props.canvasConfig?.bgImageFit || 'fill'
  const bgSize = fit === 'contain' ? 'contain' : fit === 'cover' ? 'cover' : '100% 100%'
  return {
    backgroundImage: `url("${props.canvasConfig.bgImage}")`,
    backgroundSize: bgSize,
    backgroundPosition: 'center center',
    backgroundRepeat: 'no-repeat',
    opacity: Number(props.canvasConfig?.bgImageOpacity ?? 0.92)
  }
})

const onManual3DThemeChange = () => {
  preferCanvasBgColor.value = false
}

const kpiNodes = computed(() => props.nodes.filter((n) => n.type === 'data_card'))

const SCALE = 0.042

let scene = null
let camera = null
let renderer = null
let labelRenderer = null
let controls = null
let envRenderTarget = null
let lightsGroup = null
let gridGroup = null
let zonesGroup = null
let edgesGroup = null
let devicesGroup = null
let animFrameId = null
let resizeObserver = null

const raycaster = new THREE.Raycaster()
const pointer = new THREE.Vector2()
let pointerDownPos = { x: 0, y: 0 }
let needsRebuild = false
let animateLoopFn = null
let resizeRendererFn = null

const spinningParts = []
const pulseItems = []
const doorAnimItems = []
const prevDoorFracs = new Map()
const edgeParticleItems = []
const pickableMeshes = []
const labelTargets = []
const zoneRectsForExport = []
const edgeCurvesForExport = []
const deviceSelectionMap = new Map()
const edgeVisualMap = new Map()
const packVisualMap = new Map()

const markShadowsDirty = () => {
  if (renderer?.shadowMap) {
    renderer.shadowMap.needsUpdate = true
  }
}

const stopAnimLoop = () => {
  if (animFrameId) {
    cancelAnimationFrame(animFrameId)
    animFrameId = null
  }
}

const startAnimLoop = () => {
  if (!animateLoopFn || animFrameId || !props.active) return
  animFrameId = requestAnimationFrame(animateLoopFn)
}

const getTheme = () => SCENE_THEMES[sceneTheme.value] || SCENE_THEMES.daylight

const toWorld = (cx, cy) => {
  const cw = Number(props.canvasConfig?.width) || 1480
  const ch = Number(props.canvasConfig?.height) || 880
  return {
    x: (cx - cw / 2) * SCALE,
    z: (cy - ch / 2) * SCALE
  }
}

const getScaledNodeDims = (node) => ({
  nw: Math.max(2.2, (Number(node?.width) || 140) * SCALE),
  nd: Math.max(1.8, (Number(node?.height) || 110) * SCALE)
})

const getSwitchgearLineupMetrics = (node) => {
  const { nw, nd } = getScaledNodeDims(node)
  if (node?.type === 'busbar' || node?.type === 'busbar_v') {
    const isVertical = node.type === 'busbar_v'
    const axisLen = isVertical ? nd : nw
    const explicit = Number(node?.props?.cabinets)
    const cabinets = explicit > 0 ? Math.max(3, Math.min(10, explicit)) : Math.max(3, Math.min(10, Math.round((axisLen * 0.72) / 1.45)))
    const bayW = Math.max(1.08, Math.min(1.75, (axisLen * 0.78) / cabinets))
    return { cabinets, bayW, totalW: bayW * cabinets, swD: 1.95, isVertical }
  }
  const cabinets = Math.max(3, Math.min(6, Number(node?.props?.cabinets || 5)))
  const bayW = Math.max(1.06, Math.min(1.42, (nw * 0.78) / cabinets))
  return { cabinets, bayW, totalW: bayW * cabinets, swD: Math.max(1.75, Math.min(2.35, nd * 0.42)), isVertical: false }
}

const resolveSymLine3DMetrics = (node) => {
  const p = node?.props || {}
  const isHoriz = p.orientation !== 'vertical'
  const fallbackLen = (isHoriz ? Number(node?.width) || 140 : Number(node?.height) || 40) * SCALE
  const len3d = Math.max(0.2, Number(p.length3d) > 0 ? Number(p.length3d) : fallbackLen)
  const w3d = Math.max(0.01, Number(p.width3d) > 0 ? Number(p.width3d) : 0.05)
  const h3d = Math.max(0.01, Number(p.height3d) > 0 ? Number(p.height3d) : 0.03)
  const elev3d =
    p.elevation3d !== undefined && p.elevation3d !== null && p.elevation3d !== ''
      ? Math.max(0, Number(p.elevation3d))
      : 0.55
  return { isHoriz, len3d, w3d, h3d, elev3d }
}

/**
 * 统一初始/通用 3D 设备规范尺寸、基础台座 footprint 与管线吸附边界，保证比例协调且接口严丝合缝
 */
const getNormalizedDeviceSpec = (node) => {
  const { nw, nd } = getScaledNodeDims(node)
  switch (node?.type) {
    case 'cooling_tower': {
      const w = Math.min(Math.max(2.75, nw * 0.48), 3.35)
      const d = Math.min(Math.max(2.35, nd * 0.46), 2.85)
      return { w, d, h: 2.58, plinth: [w + 1.05, d + 0.56], ext: [w * 0.5 + 0.14, d * 0.5 + 0.06], portY: 1.15 }
    }
    case 'heat_pump': {
      const w = Math.min(Math.max(3.1, nw * 0.56), 4.1)
      const d = Math.min(Math.max(2.1, nd * 0.45), 2.55)
      return { w, d, h: 2.35, plinth: [w + 0.56, d + 0.52], ext: [w * 0.5 + 0.08, d * 0.5 + 0.05], portY: 0.72 }
    }
    case 'water_tank': {
      const r = Math.min(Math.max(1.25, Math.min(nw, nd) * 0.26), 1.62)
      return { r, w: r * 2, d: r * 2, h: 3.25, plinth: [r * 2.48, r * 2.48], ext: [r * 0.98, r * 0.98], portY: 0.85 }
    }
    case 'manifold': {
      const w = Math.min(Math.max(3.6, nw * 0.62), 6.2)
      return { w, d: 1.0, h: 1.85, plinth: [w + 0.58, 1.72], ext: [w * 0.48, 0.48], portY: 0.95 }
    }
    case 'heat_exchanger': {
      const w = Math.min(Math.max(2.6, nw * 0.48), 3.45)
      return { w, d: 1.35, h: 2.05, plinth: [w + 0.56, 2.05], ext: [w * 0.5 + 0.16, 0.56], portY: 0.9 }
    }
    case 'distribution_room': {
      const w = Math.min(Math.max(4.4, nw * 0.72), 5.95)
      const d = Math.min(Math.max(3.0, nd * 0.64), 4.05)
      return { w, d, h: 2.65, plinth: [w + 0.65, d + 0.65], ext: [w * 0.5 + 0.06, d * 0.5 + 0.06], portY: 0.75 }
    }
    case 'grid_source':
      return { w: 4.25, d: 2.55, h: 7.86, plinth: [3.45, 3.15], ext: [1.78, 0.6], portY: 3.92 }
    case 'building_load': {
      const w = Math.min(Math.max(5.6, nw * 0.78), 6.8)
      const d = Math.min(Math.max(3.9, nd * 0.68), 4.8)
      return { w, d, h: 3.9, plinth: [w + 0.58, d + 0.58], ext: [w * 0.48, d * 0.42], portY: 0.65 }
    }
    case 'smoke_detector':
      return { w: 1.55, d: 1.55, h: 1.85, plinth: [2.05, 1.95], ext: [0.72, 0.72], portY: 0.62 }
    case 'fire_power_monitor':
      return { w: 1.9, d: 0.9, h: 2.5, plinth: [2.45, 1.58], ext: [0.95, 0.45], portY: 0.72 }
    case 'fire_alarm_controller':
      return { w: 3.8, d: 2.0, h: 2.7, plinth: [4.4, 2.65], ext: [1.9, 1.0], portY: 0.72 }
    case 'sound_light_alarm':
      return { w: 1.65, d: 0.95, h: 2.15, plinth: [2.15, 1.55], ext: [0.82, 0.48], portY: 0.72 }
    case 'fire_network_switch':
      return { w: 3.4, d: 1.5, h: 0.95, plinth: [3.95, 2.05], ext: [1.7, 0.72], portY: 0.56 }
    case 'fire_pump':
      return { w: 3.2, d: 1.85, h: 3.15, plinth: [3.8, 2.45], ext: [1.55, 0.72], portY: 0.62 }
    case 'exit_sign':
      return { w: 3.3, d: 0.48, h: 1.55, plinth: [3.8, 1.4], ext: [1.62, 0.28], portY: 0.72 }
    case 'hydrant_button':
      return { w: 1.75, d: 0.85, h: 2.05, plinth: [2.25, 1.48], ext: [0.86, 0.45], portY: 0.72 }
    case 'sym_arrester':
      return { w: 2.32, d: 1.24, h: 2.15, plinth: [2.85, 1.85], ext: [1.14, 0.58], portY: 0.72 }
    case 'sym_hv_arrester':
      return { w: 2.72, d: 0.92, h: 2.26, plinth: [3.2, 1.48], ext: [1.34, 0.45], portY: 0.72 }
    case 'sym_dropout_fuse':
      return { w: 2.15, d: 1.15, h: 2.38, plinth: [2.75, 1.75], ext: [0.95, 0.55], portY: 0.72 }
    case 'sym_split_reactor':
      return { w: 3.45, d: 1.48, h: 2.42, plinth: [3.95, 2.15], ext: [1.7, 0.68], portY: 0.72 }
    case 'sym_ql':
      return { w: 2.18, d: 2.52, h: 1.15, plinth: [2.75, 3.05], ext: [1.1, 1.26], portY: 0.55 }
    case 'sym_qs':
      return { w: 3.38, d: 1.85, h: 1.78, plinth: [3.88, 2.38], ext: [1.62, 0.84], portY: 0.72 }
    case 'sym_ac_generator':
      return { w: 6.15, d: 2.45, h: 2.75, plinth: [6.7, 2.95], ext: [2.98, 1.12], portY: 0.75 }
    case 'sym_qf':
      return { w: 2.65, d: 2.15, h: 1.15, plinth: [3.2, 2.7], ext: [1.32, 1.08], portY: 0.55 }
    case 'sym_fuse_qs':
      return { w: 2.08, d: 1.38, h: 2.42, plinth: [2.65, 1.95], ext: [1.0, 0.66], portY: 0.72 }
    case 'sym_fuse_ql':
      return { w: 3.18, d: 1.78, h: 3.18, plinth: [3.65, 2.25], ext: [1.56, 0.84], portY: 0.72 }
    case 'sym_two_winding_tx':
      return { w: 2.95, d: 1.68, h: 2.65, plinth: [3.55, 2.15], ext: [1.45, 0.92], portY: 0.72 }
    case 'sym_fuse':
      return { w: 1.48, d: 1.56, h: 2.22, plinth: [2.15, 2.05], ext: [0.68, 0.72], portY: 0.72 }
    case 'busbar': {
      const { totalW, swD } = getSwitchgearLineupMetrics(node)
      return { w: totalW, d: swD, h: 2.68, plinth: [totalW + 0.65, swD + 0.56], ext: [totalW * 0.46, swD * 0.52], portY: 0.58 }
    }
    case 'busbar_v': {
      const { totalW, swD } = getSwitchgearLineupMetrics(node)
      return { w: swD, d: totalW, h: 2.68, plinth: [swD + 0.56, totalW + 0.65], ext: [swD * 0.52, totalW * 0.46], portY: 0.58 }
    }
    case 'smart_meter':
      return { w: 1.72, d: 0.92, h: 2.34, plinth: [2.45, 1.75], ext: [0.88, 0.44], portY: 0.72 }
    case 'sym_line': {
      const { isHoriz, len3d, w3d, h3d, elev3d } = resolveSymLine3DMetrics(node)
      return {
        w: isHoriz ? len3d : w3d,
        d: isHoriz ? w3d : len3d,
        h: h3d,
        plinth: isHoriz ? [len3d, Math.max(0.25, w3d)] : [Math.max(0.25, w3d), len3d],
        ext: isHoriz ? [len3d * 0.5, 0] : [0, len3d * 0.5],
        portY: elev3d
      }
    }
    default:
      if (isPrimary2DSymbol(node?.type)) {
        return { w: 1.65, d: 0.36, h: 1.85, plinth: [2.15, 1.45], ext: [0.82, 0.52], portY: 0.72 }
      }
      return null
  }
}

const getPortWorldPos = (node, portId) => {
  let rx = 0.5
  let ry = 0.5
  if (node?.type === 'sym_line') {
    const ratio = resolveSymLinePortRatio(node, portId)
    rx = ratio.rx
    ry = ratio.ry
  } else if (node?.type === 'busbar' && (portId?.startsWith('top-at-') || portId?.startsWith('bottom-at-'))) {
    const ratio = resolveBusbarEdgePortRatio(portId)
    if (ratio) {
      rx = ratio.rx
      ry = ratio.ry
    }
  } else if (portId === 'top') { rx = 0.5; ry = 0 }
  else if (portId === 'bottom') { rx = 0.5; ry = 1 }
  else if (portId === 'left') { rx = 0; ry = 0.5 }
  else if (portId === 'right') { rx = 1; ry = 0.5 }
  else if (portId?.startsWith('top-')) {
    const idx = Number(portId.split('-')[1]) || 1
    rx = node.type === 'manifold' ? [0.2, 0.5, 0.8][idx - 1] ?? 0.5 : [0.15, 0.38, 0.62, 0.85][idx - 1] ?? 0.5
    ry = 0
  } else if (portId?.startsWith('bottom-')) {
    const idx = Number(portId.split('-')[1]) || 1
    rx =
      node.type === 'sym_split_reactor'
        ? [0.2, 0.8][idx - 1] ?? 0.5
        : node.type === 'manifold'
          ? [0.2, 0.5, 0.8][idx - 1] ?? 0.5
          : [0.12, 0.3, 0.5, 0.7, 0.88][idx - 1] ?? 0.5
    ry = 1
  } else if (portId?.startsWith('left-')) {
    const idx = Number(portId.split('-')[1]) || 1
    rx = 0
    ry = [0.22, 0.5, 0.78][idx - 1] ?? 0.5
  } else if (portId?.startsWith('right-')) {
    const idx = Number(portId.split('-')[1]) || 1
    rx = 1
    ry = node.type === 'sym_split_reactor' ? [0.11, 0.89][idx - 1] ?? 0.5 : [0.22, 0.5, 0.78][idx - 1] ?? 0.5
  }

  const { nw, nd } = getScaledNodeDims(node)
  const spec = getNormalizedDeviceSpec(node)
  const centerPt = toWorld(node.x + node.width / 2, node.y + node.height / 2)

  // 将管线端点从 2D 图元外留白边界精确贴合收拢到 3D 设备实际外壳/法兰处，避免悬空“差一截”
  const extentsMap = {
    pv_array: [nw * 0.36, nd * 0.28],
    wind_turbine: [0.82, 0.82],
    bess_skid: [2.9, 1.22],
    stacked_battery: [1.12, 0.48],
    ci_ess_cabinet: [1.18, 0.72],
    liquid_bess_container: [Math.max(5.6, nw * 0.8) * 0.5, 1.15],
    ac_bess_container: [Math.max(5.5, nw * 0.8) * 0.5, 1.2],
    bess_rack_container: [Math.max(5.5, nw * 0.8) * 0.5, 1.12],
    battery_rack: [0.95, 0.72],
    lfp_cell: [1.05, 0.56],
    ev_charger: [0.58, 0.38],
    water_pump: [1.55, 0.72],
    onoff_valve: [0.72, 0.4],
    valve: [0.72, 0.4],
    oil_transformer: [1.45, 0.92],
    rccb: [1.82, 1.48],
    vcb_breaker: [1.92, 1.68],
    hv_switchgear: [nw * 0.41, 1.05],
    string_inverter: [0.92, 1.16],
    building_load: [Math.min(nw * 0.39, 3.45), Math.min(nd * 0.25, 2.2)],
    grid_source: [0.98, 0.65],
    smart_meter: [1.08, 0.72],
    sensor_node: [0.22, 0.22]
  }
  const [hx, hz] = spec?.ext || extentsMap[node.type] || [Math.min(nw * 0.34, 1.65), Math.min(nd * 0.27, 1.2)]
  const u = (rx - 0.5) * 2
  const v = (ry - 0.5) * 2
  let dx = u * hx
  let dz = v * hz
  if (node?.type === 'sym_line' && node?.rotation) {
    const rad = (Number(node.rotation) * Math.PI) / 180
    const cos = Math.cos(rad)
    const sin = Math.sin(rad)
    const rx0 = dx * cos - dz * sin
    const rz0 = dx * sin + dz * cos
    dx = rx0
    dz = rz0
  }
  return {
    x: centerPt.x + dx,
    z: centerPt.z + dz,
    y: spec?.portY ?? 0.58
  }
}

const clearGroup = (group) => {
  if (!group) return
  while (group.children.length > 0) {
    const child = group.children[0]
    group.remove(child)
    child.traverse((obj) => {
      if (obj.geometry) obj.geometry.dispose()
      if (obj.userData?.sharedSelPackMat) obj.userData.sharedSelPackMat.dispose()
      if (obj.material) {
        const mats = Array.isArray(obj.material) ? obj.material : [obj.material]
        mats.forEach((m) => {
          if (m.map) m.map.dispose()
          m.dispose()
        })
      }
      if (obj.element && obj.element.parentNode) {
        obj.element.parentNode.removeChild(obj.element)
      }
    })
  }
}

const makeMat = (color, opts = {}) =>
  new THREE.MeshStandardMaterial({
    color,
    metalness: opts.metalness ?? 0.28,
    roughness: opts.roughness ?? 0.48,
    emissive: opts.emissive ?? 0x000000,
    emissiveIntensity: opts.emissiveIntensity ?? 0,
    transparent: opts.transparent ?? false,
    opacity: opts.opacity ?? 1,
    side: opts.side ?? THREE.FrontSide
  })

const addBox = (parent, w, h, d, mat, x = 0, y = 0, z = 0, cast = true, receive = true) => {
  const m = new THREE.Mesh(new THREE.BoxGeometry(w, h, d), mat)
  m.position.set(x, y, z)
  m.castShadow = cast
  m.receiveShadow = receive
  parent.add(m)
  return m
}

const addCyl = (parent, rt, rb, h, seg, mat, x = 0, y = 0, z = 0, rx = 0, ry = 0, rz = 0, cast = true) => {
  const m = new THREE.Mesh(new THREE.CylinderGeometry(rt, rb, h, seg), mat)
  m.position.set(x, y, z)
  m.rotation.set(rx, ry, rz)
  m.castShadow = cast
  m.receiveShadow = true
  parent.add(m)
  return m
}

const addOpenFanStack = (parent, { rTop, rBot, h, seg = 24, wallColor = 0x94a3b8, rimMat, throatMat, guardMat, x = 0, baseY = 0, z = 0 }) => {
  const wallMat = makeMat(wallColor, { metalness: 0.45, roughness: 0.36, side: THREE.DoubleSide })
  const wall = new THREE.Mesh(new THREE.CylinderGeometry(rTop, rBot, h, seg, 1, true), wallMat)
  wall.position.set(x, baseY + h / 2, z)
  wall.castShadow = true
  wall.receiveShadow = true
  parent.add(wall)

  // 顶部翻边风口环 + 底部内缩暗色底腔隔板（位于旋转扇叶下方，避免闭合圆柱顶盖遮挡风扇）
  const lip = new THREE.Mesh(new THREE.TorusGeometry(rTop - 0.02, 0.032, 10, seg), rimMat)
  lip.rotation.x = Math.PI / 2
  lip.position.set(x, baseY + h - 0.015, z)
  lip.castShadow = true
  parent.add(lip)

  addCyl(parent, rBot * 0.92, rBot * 0.92, 0.06, seg, throatMat, x, baseY + h * 0.18, z, 0, 0, 0, false)

  if (guardMat) {
    addBox(parent, (rTop - 0.04) * 2, 0.02, 0.024, guardMat, x, baseY + h + 0.01, z, false)
    addBox(parent, 0.024, 0.02, (rTop - 0.04) * 2, guardMat, x, baseY + h + 0.01, z, false)
    const ring = new THREE.Mesh(new THREE.TorusGeometry(rTop * 0.56, 0.012, 8, seg), guardMat)
    ring.rotation.x = Math.PI / 2
    ring.position.set(x, baseY + h + 0.01, z)
    parent.add(ring)
  }
}

const addLouvers = (parent, count, w, h, d, startY, stepY, x, z, mat, axis = 'z') => {
  for (let i = 0; i < count; i++) {
    const slat = addBox(
      parent,
      axis === 'z' ? w : d,
      h,
      axis === 'z' ? d : w,
      mat,
      x,
      startY + i * stepY,
      z,
      false,
      false
    )
    if (axis === 'z') slat.rotation.x = 0.25
    else slat.rotation.z = 0.25
  }
}

const addFinBank = (parent, count, w, h, d, span, axis, mat, ox, oy, oz) => {
  for (let i = 0; i < count; i++) {
    const t = count === 1 ? 0 : (i / (count - 1) - 0.5) * span
    const x = axis === 'x' ? ox + t : ox
    const z = axis === 'z' ? oz + t : oz
    addBox(parent, w, h, d, mat, x, oy, z, true, true)
  }
}

const addFlangePipe = (parent, r, len, flangeR, pipeMat, flangeMat, x, y, z, rx = 0, rz = 0) => {
  const grp = new THREE.Group()
  grp.position.set(x, y, z)
  grp.rotation.set(rx, 0, rz)
  addCyl(grp, r, r, len, 12, pipeMat, 0, 0, 0)
  addCyl(grp, flangeR, flangeR, 0.08, 14, flangeMat, 0, len / 2 - 0.04, 0)
  parent.add(grp)
  return grp
}

const addLabelDecal = (parent, w, h, fallbackHex, drawFn, x, y, z, resW = 256) => {
  const canvas = document.createElement('canvas')
  canvas.width = resW
  canvas.height = Math.max(64, Math.round((resW * h) / w))
  const ctx = canvas.getContext('2d')
  drawFn(ctx, canvas.width, canvas.height)
  const tex = new THREE.CanvasTexture(canvas)
  tex.colorSpace = THREE.SRGBColorSpace
  tex.anisotropy = 4
  const mat = new THREE.MeshStandardMaterial({
    color: 0xffffff,
    map: tex,
    roughness: 0.45,
    metalness: 0.08
  })
  mat.userData.svgHex = fallbackHex
  const plane = new THREE.Mesh(new THREE.PlaneGeometry(w, h), mat)
  plane.position.set(x, y, z)
  parent.add(plane)
  return plane
}

/**
 * 构建中空深腔 ISO 集装箱外壳（含顶/底槽钢框架、8角角件、波纹顶棚及双侧瓦楞壁，开门可见真正内腔）
 */
const addIsoContainerShell = (g, w, h, d, baseTop, opts = {}) => {
  const frameDark = makeMat(0x111827, { roughness: 0.44, metalness: 0.56 })
  const roofMat = makeMat(opts.roofColor ?? 0xdde4ee, { roughness: 0.36, metalness: 0.2 })
  const wallMat = makeMat(opts.wallColor ?? 0xdce4ee, { roughness: 0.34, metalness: 0.18 })
  const ribMat = makeMat(0xc5d0de, { roughness: 0.4, metalness: 0.24 })
  const caveMat = makeMat(0x0b1220, { roughness: 0.65, metalness: 0.2 })
  const steelLugMat = makeMat(0x94a3b8, { roughness: 0.3, metalness: 0.78 })

  // 底部黑色槽钢底座（带叉车孔饰块与侧吊耳）
  addBox(g, w + 0.1, 0.15, d + 0.08, frameDark, 0, baseTop + 0.075, 0)
  const boxBase = baseTop + 0.15
  const innerH = h - 0.16

  // 真实中空内腔五面：底地板 + 顶棚板 + 后背板 + 左/右端墙（前面完全开放用于安装可动画门与内置电池簇）
  addBox(g, w - 0.16, 0.05, d - 0.12, caveMat, 0, boxBase + 0.025, -0.02)
  addBox(g, w, 0.12, d, roofMat, 0, boxBase + innerH + 0.06, 0)
  addBox(g, w - 0.12, innerH, 0.08, wallMat, 0, boxBase + innerH / 2, -d / 2 + 0.04)
  addBox(g, 0.08, innerH, d, wallMat, -w / 2 + 0.04, boxBase + innerH / 2, 0)
  addBox(g, 0.08, innerH, d, wallMat, w / 2 - 0.04, boxBase + innerH / 2, 0)

  // 内部黑色背衬吸音/防火衬墙
  addBox(g, w - 0.2, innerH - 0.08, 0.03, caveMat, 0, boxBase + innerH / 2, -d / 2 + 0.095, false)

  // 顶部与四立柱黑色框架及 8 枚 ISO 集装箱角件 + 屋顶波纹加劲肋
  addBox(g, w + 0.1, 0.14, d + 0.08, frameDark, 0, boxBase + innerH + 0.07, 0)
  for (let k = -9; k <= 9; k++) {
    addBox(g, 0.075, 0.05, d - 0.16, ribMat, (k / 9) * (w * 0.45), boxBase + innerH + 0.14, 0, false)
  }
  for (const sx of [-1, 1]) {
    for (let kz = -4; kz <= 4; kz++) {
      addBox(g, 0.04, innerH - 0.08, 0.08, ribMat, sx * (w / 2 + 0.02), boxBase + innerH / 2, kz * (d * 0.1), false)
    }
    for (const sz of [-1, 1]) {
      // 上/下标准 ISO 角件
      addBox(g, 0.18, 0.19, 0.18, frameDark, sx * (w / 2 + 0.01), boxBase + innerH + 0.06, sz * (d / 2 + 0.01), false)
      addBox(g, 0.18, 0.19, 0.18, frameDark, sx * (w / 2 + 0.01), baseTop + 0.08, sz * (d / 2 + 0.01), false)
      // 角落立柱
      addBox(g, 0.11, innerH, 0.11, opts.cornerWhite ? roofMat : frameDark, sx * (w / 2 - 0.01), boxBase + innerH / 2, sz * (d / 2 - 0.01))
    }
    // 前端底框吊环
    addCyl(g, 0.045, 0.045, 0.03, 12, steelLugMat, sx * w * 0.25, baseTop + 0.08, d / 2 + 0.05, Math.PI / 2, 0, 0, false)
    // 上隅黄黑安全警戒条
    addLabelDecal(
      g,
      0.56,
      0.095,
      0xfacc15,
      (ctx, dw, dh) => {
        ctx.fillStyle = '#0f172a'
        ctx.fillRect(0, 0, dw, dh)
        ctx.fillStyle = '#facc15'
        for (let s = -2; s < 10; s++) {
          ctx.beginPath()
          ctx.moveTo(s * 32, 0)
          ctx.lineTo(s * 32 + 16, 0)
          ctx.lineTo(s * 32 + 4, dh)
          ctx.lineTo(s * 32 - 12, dh)
          ctx.closePath()
          ctx.fill()
        }
      },
      sx * (w / 2 - 0.36),
      boxBase + innerH + 0.07,
      d / 2 + 0.056,
      256
    )
  }
  return { boxBase, innerH, frameDark, roofMat, wallMat, ribMat, caveMat, steelLugMat }
}

/**
 * 创建带铰链枢轴的真 3D 开关门组（切换 doorOpen 时绕铰链平滑旋转，门网格带 userData.isDoor）
 */
const addHingedDoor = (g, node, keySuffix, opts) => {
  const { hingeX, doorY, hingeZ, openAngle, hingeH = 0.09, hingeYOffsets = [], leafHeight = 2.0, makeDoorContent } = opts
  const pivot = new THREE.Group()
  pivot.position.set(hingeX, doorY, hingeZ)
  g.add(pivot)

  const hingeMat = makeMat(0x334155, { roughness: 0.35, metalness: 0.7 })
  for (const hy of hingeYOffsets) {
    addCyl(pivot, 0.022, 0.022, hingeH, 10, hingeMat, 0, hy, 0.01, 0, 0, 0, false)
  }

  makeDoorContent(pivot)

  pivot.traverse((ch) => {
    if (ch.isMesh) {
      ch.userData.isDoor = true
      ch.userData.nodeId = node.id
    }
  })

  const animKey = `${node.id}:${keySuffix}`
  const isOpen = isNodeDoorOpen(node)
  const targetFrac = isOpen ? 1 : 0
  const curFrac = prevDoorFracs.has(animKey) ? prevDoorFracs.get(animKey) : targetFrac
  pivot.rotation.y = openAngle * curFrac
  doorAnimItems.push({ key: animKey, nodeId: node.id, pivot, openAngle, curFrac, targetFrac })
  return pivot
}

/**
 * 高精细度 3D 液冷/风冷储能电池簇单元（独立机架与集装箱内置簇共用），每个 Pack 可被独立点击与选中高亮
 */
const addBatteryRackUnit = (parent, node, clusterIdx, opts) => {
  const {
    cx = 0,
    baseY = 0,
    cz = 0,
    w = 1.48,
    h = 2.28,
    d = 0.78,
    packCount = 8,
    isRunning = true,
    showManifolds = true,
    withCombinerBottom = false
  } = opts
  const frameMat = makeMat(0xcfd8e3, { roughness: 0.34, metalness: 0.25 })
  const railMat = makeMat(0x475569, { roughness: 0.45, metalness: 0.5 })
  const packBodyMat = makeMat(0xeef2f7, { roughness: 0.28, metalness: 0.14 })
  const packDarkMat = makeMat(0x1e293b, { roughness: 0.48, metalness: 0.35 })
  const msdMat = makeMat(0xf97316, { roughness: 0.3, metalness: 0.18 })
  const wireRed = makeMat(0xdc2626, { roughness: 0.4, metalness: 0.22 })
  const wireBlack = makeMat(0x0f172a, { roughness: 0.45, metalness: 0.28 })
  const pipeSupply = makeMat(0xea580c, { roughness: 0.34, metalness: 0.26 })
  const pipeReturn = makeMat(0x2563eb, { roughness: 0.34, metalness: 0.26 })
  const alarmFlag = node.props?.status === 'ALARM'

  // 4 根垂直立柱
  for (const sx of [-1, 1]) {
    for (const sz of [-1, 1]) {
      addBox(parent, 0.045, h, 0.045, frameMat, cx + sx * (w / 2 - 0.025), baseY + h / 2, cz + sz * (d / 2 - 0.025))
    }
  }
  // 顶部高压盒与断路开关单元
  const hvH = Math.min(0.24, h * 0.11)
  const hvY = baseY + h - hvH / 2 - 0.02
  addBox(parent, w - 0.1, hvH, d - 0.06, packBodyMat, cx, hvY, cz)
  addCyl(parent, 0.018, 0.018, 0.025, 10, makeMat(isRunning ? 0x22c55e : 0x64748b, { emissive: isRunning ? 0x22c55e : 0x000000, emissiveIntensity: 0.65 }), cx - w * 0.24, hvY + 0.02, cz + d / 2 - 0.01, Math.PI / 2, 0, 0, false)
  addBox(parent, w * 0.16, hvH * 0.32, 0.02, wireBlack, cx - w * 0.24, hvY - hvH * 0.2, cz + d / 2 - 0.012, false)
  addBox(parent, w * 0.16, hvH * 0.38, 0.04, pipeReturn, cx + 0.04, hvY, cz + d / 2, false)

  // 底部高压汇流控制箱（方舱模式等显示）
  const bottomReserve = withCombinerBottom ? Math.min(0.32, h * 0.15) : 0.06
  if (withCombinerBottom) {
    const cbY = baseY + bottomReserve / 2
    addBox(parent, w - 0.1, bottomReserve - 0.04, d - 0.05, frameMat, cx, cbY, cz)
    addBox(parent, 0.05, bottomReserve * 0.45, 0.04, msdMat, cx - w * 0.3, cbY, cz + d / 2 - 0.01, false)
    addCyl(parent, 0.02, 0.02, 0.025, 10, makeMat(isRunning ? 0x22c55e : 0xef4444, { emissive: isRunning ? 0x22c55e : 0xef4444, emissiveIntensity: 0.6 }), cx + w * 0.12, cbY, cz + d / 2 - 0.01, Math.PI / 2, 0, 0, false)
  }

  // 两侧垂直 HV 直流总线 + 液冷进/回总管
  const busSpan = h - hvH - bottomReserve
  const busMidY = baseY + bottomReserve + busSpan / 2
  addCyl(parent, 0.016, 0.016, busSpan, 10, wireRed, cx - w / 2 + 0.075, busMidY, cz + d * 0.36)
  addCyl(parent, 0.015, 0.015, busSpan, 10, wireBlack, cx - w / 2 + 0.11, busMidY, cz + d * 0.36)
  if (showManifolds) {
    addCyl(parent, 0.02, 0.02, busSpan + 0.04, 10, pipeReturn, cx + w / 2 - 0.12, busMidY, cz + d * 0.36)
    addCyl(parent, 0.024, 0.024, busSpan + 0.04, 10, pipeSupply, cx + w / 2 - 0.07, busMidY, cz + d * 0.36)
  }

  // 内部各层可独立点击的液冷 Pack 插箱
  const innerW = w - (showManifolds ? 0.32 : 0.2)
  const packX = cx - (showManifolds ? 0.02 : 0)
  const slotStep = busSpan / packCount
  const packH = slotStep * 0.76
  const sharedSelPackMat =
    parent.userData.sharedSelPackMat ||
    (parent.userData.sharedSelPackMat = makeMat(0xe0f2fe, {
      roughness: 0.25,
      metalness: 0.18,
      emissive: 0x0284c7,
      emissiveIntensity: 0.35
    }))
  for (let p = 1; p <= packCount; p++) {
    const py = baseY + bottomReserve + (packCount - p + 0.5) * slotStep
    const isHotPack = alarmFlag && clusterIdx === 1 && p === 2
    const packKey = `${node.id}:${clusterIdx}:${p}`
    const isSelectedPack = props.selectedPackKey === packKey

    // 托架导轨
    addBox(parent, w - 0.12, 0.016, d - 0.08, railMat, cx, py - packH / 2 - 0.008, cz, false)
    // Pack 主体托盘（预挂载高亮边线与材质缓存，支持 O(1) 切换选中态而不整场重建）
    const defaultMat = isHotPack
      ? makeMat(0xfee2e2, { roughness: 0.3, metalness: 0.14, emissive: 0xef4444, emissiveIntensity: 0.32 })
      : packBodyMat
    const trayMesh = addBox(parent, innerW, packH, d - 0.12, isSelectedPack ? sharedSelPackMat : defaultMat, cx - (showManifolds ? 0.02 : 0), py, cz + 0.02)
    trayMesh.userData.packInfo = { nodeId: node.id, clusterIdx, packIdx: p }

    // 顶部暗灰液冷板边框 + 前置橙色 MSD + 红黑快插 + 状态灯
    const fz = cz + d / 2 - 0.032
    addBox(parent, innerW - 0.02, packH * 0.16, 0.02, packDarkMat, packX, py + packH * 0.36, fz, false)
    const msdMesh = addBox(parent, Math.max(0.055, innerW * 0.085), packH * 0.52, 0.035, msdMat, packX - innerW * 0.18, py, fz + 0.012, false)
    msdMesh.userData.packInfo = { nodeId: node.id, clusterIdx, packIdx: p }
    addBox(parent, 0.06, packH * 0.26, 0.025, wireRed, packX - innerW * 0.42, py + packH * 0.14, fz + 0.008, false)
    addBox(parent, 0.06, packH * 0.26, 0.025, wireBlack, packX - innerW * 0.42, py - packH * 0.16, fz + 0.008, false)

    // 运行/告警状态 LED + 横向快速液冷分支管嘴
    const ledCol = isHotPack ? 0xef4444 : isRunning ? 0x22c55e : 0x64748b
    addCyl(parent, 0.013, 0.013, 0.016, 8, makeMat(ledCol, { emissive: ledCol, emissiveIntensity: 0.85 }), packX + innerW * 0.38, py, fz + 0.008, Math.PI / 2, 0, 0, false)
    if (showManifolds) {
      addBox(parent, 0.1, 0.016, 0.018, pipeSupply, cx + w / 2 - 0.12, py, cz + d * 0.3, false)
      addBox(parent, 0.07, 0.014, 0.016, pipeReturn, cx + w / 2 - 0.15, py - packH * 0.18, cz + d * 0.3, false)
    }
    const hi = new THREE.LineSegments(
      new THREE.EdgesGeometry(new THREE.BoxGeometry(innerW + 0.03, packH + 0.03, d - 0.08)),
      new THREE.LineBasicMaterial({ color: 0x0ea5e9 })
    )
    hi.position.set(packX, py, cz + 0.02)
    hi.visible = isSelectedPack
    parent.add(hi)
    packVisualMap.set(packKey, { trayMesh, defaultMat, selMat: sharedSelPackMat, hi })
  }
}

const setupLightingAndTheme = () => {
  if (!scene || !lightsGroup) return
  const th = getTheme()
  const useBackdropImage = hasCustomBgImage.value && bg3dOverlayMode.value === 'backdrop'
  const bgCol = effective3DBgColor.value || th.skyBg
  if (useBackdropImage) {
    scene.background = null
    scene.fog = null
    if (renderer) renderer.setClearColor(0x000000, 0)
  } else {
    scene.background = new THREE.Color(bgCol)
    scene.fog = new THREE.FogExp2(bgCol, th.fogDensity)
    if (renderer) renderer.setClearColor(new THREE.Color(bgCol), 1)
  }
  scene.environmentIntensity = th.envIntensity
  if (renderer) renderer.toneMappingExposure = th.exposure

  clearGroup(lightsGroup)

  const ambientLight = new THREE.AmbientLight(th.ambientColor, th.ambientIntensity)
  lightsGroup.add(ambientLight)

  const hemiLight = new THREE.HemisphereLight(th.hemiSky, th.hemiGround, th.hemiIntensity)
  lightsGroup.add(hemiLight)

  const dirLight = new THREE.DirectionalLight(th.keyColor, th.keyIntensity)
  dirLight.position.set(28, 46, 30)
  dirLight.castShadow = true
  dirLight.shadow.mapSize.width = 1024
  dirLight.shadow.mapSize.height = 1024
  dirLight.shadow.camera.near = 6
  dirLight.shadow.camera.far = 140
  dirLight.shadow.bias = -0.0005
  dirLight.shadow.normalBias = 0.025
  const d = 44
  dirLight.shadow.camera.left = -d
  dirLight.shadow.camera.right = d
  dirLight.shadow.camera.top = d
  dirLight.shadow.camera.bottom = -d
  lightsGroup.add(dirLight)
  markShadowsDirty()

  const rimLight = new THREE.DirectionalLight(th.rimColor, th.rimIntensity)
  rimLight.position.set(-26, 20, -24)
  lightsGroup.add(rimLight)
}

const buildFloorGrid = () => {
  if (!gridGroup) return
  clearGroup(gridGroup)
  const th = getTheme()
  const cw = (Number(props.canvasConfig?.width) || 1480) * SCALE
  const ch = (Number(props.canvasConfig?.height) || 880) * SCALE
  const useBackdropImage = hasCustomBgImage.value && bg3dOverlayMode.value === 'backdrop'
  const useFloorImage = hasCustomBgImage.value && bg3dOverlayMode.value === 'floor'

  // 主园区混凝土硬化台地（当开启 3D 背景图叠加时自动转为半透明晶透底座，不遮挡底层背景图）
  const groundW = cw + 12
  const groundD = ch + 12
  const slab = new THREE.Mesh(
    new THREE.BoxGeometry(groundW, 0.5, groundD),
    useBackdropImage
      ? makeMat(th.groundColor, { metalness: 0.08, roughness: 0.88, transparent: true, opacity: 0.12, depthWrite: false })
      : makeMat(th.groundColor, { metalness: 0.08, roughness: 0.88 })
  )
  slab.position.y = -0.26
  slab.receiveShadow = true
  gridGroup.add(slab)

  // 内圈浅色环氧/混凝土作业平台
  const apron = new THREE.Mesh(
    new THREE.BoxGeometry(cw + 4, 0.06, ch + 4),
    useBackdropImage
      ? makeMat(th.apronColor, { metalness: 0.06, roughness: 0.82, transparent: true, opacity: 0.16, depthWrite: false })
      : makeMat(th.apronColor, { metalness: 0.06, roughness: 0.82 })
  )
  apron.position.y = 0.01
  apron.receiveShadow = true
  gridGroup.add(apron)

  // 当选择「3D台地贴图」模式时，将上传并裁剪后的背景图直接叠加在 3D 作业平台表面
  if (useFloorImage && props.canvasConfig?.bgImage) {
    const texLoader = new THREE.TextureLoader()
    const tex = texLoader.load(props.canvasConfig.bgImage, () => {
      markShadowsDirty()
    })
    tex.colorSpace = THREE.SRGBColorSpace
    const imgPlane = new THREE.Mesh(
      new THREE.PlaneGeometry(cw + 3.8, ch + 3.8),
      new THREE.MeshBasicMaterial({
        map: tex,
        transparent: true,
        opacity: Number(props.canvasConfig?.bgImageOpacity ?? 0.92),
        depthWrite: false
      })
    )
    imgPlane.rotation.x = -Math.PI / 2
    imgPlane.position.y = 0.042
    gridGroup.add(imgPlane)
  }

  // 四周混凝土路缘石边界
  const borderEdges = new THREE.LineSegments(
    new THREE.EdgesGeometry(new THREE.BoxGeometry(cw + 4.1, 0.1, ch + 4.1)),
    new THREE.LineBasicMaterial({ color: th.curbColor, transparent: true, opacity: 0.75 })
  )
  borderEdges.position.y = 0.03
  gridGroup.add(borderEdges)

  // 柔和低透明度建筑轴线网格（不喧宾夺主）
  if (props.canvasConfig?.showGrid !== false) {
    const grid = new THREE.GridHelper(Math.max(cw, ch) + 6, 32, th.gridMain, th.gridSub)
    grid.position.y = 0.045
    if (Array.isArray(grid.material)) {
      grid.material.forEach((m) => { m.transparent = true; m.opacity = th.gridOpacity })
    } else if (grid.material) {
      grid.material.transparent = true
      grid.material.opacity = th.gridOpacity
    }
    gridGroup.add(grid)
  }
}

const buildTaperedBlade = (bladeMat, rootLen = 2.05) => {
  const grp = new THREE.Group()
  // 根部圆柱接柄 + 气动渐缩叶身
  addCyl(grp, 0.075, 0.1, 0.42, 8, bladeMat, 0, 0.21, 0)
  const mid = addBox(grp, 0.24, rootLen * 0.55, 0.045, bladeMat, 0, 0.4 + rootLen * 0.26, 0)
  mid.rotation.y = 0.18
  const tip = new THREE.Mesh(new THREE.CylinderGeometry(0.03, 0.11, rootLen * 0.48, 6), bladeMat)
  tip.scale.set(1.0, 1.0, 0.35)
  tip.position.set(0, 0.4 + rootLen * 0.75, 0)
  tip.rotation.y = 0.28
  tip.castShadow = true
  grp.add(tip)
  return grp
}

const getNodePlinthFootprint = (node) => {
  const { nw, nd } = getScaledNodeDims(node)
  const spec = getNormalizedDeviceSpec(node)
  if (spec?.plinth) return spec.plinth

  const compactPlinthTable = {
    wind_turbine: [2.65, 2.65],
    ev_charger: [3.05, 1.95],
    water_pump: [3.95, 2.05],
    onoff_valve: [1.95, 1.45],
    valve: [1.95, 1.45],
    oil_transformer: [3.65, 2.15],
    rccb: [4.15, 3.45],
    vcb_breaker: [4.35, 3.65],
    string_inverter: [2.55, 2.85],
    grid_source: [3.45, 3.15],
    smart_meter: [2.6, 1.9],
    sensor_node: [1.35, 1.35],
    stacked_battery: [2.7, 1.45],
    ci_ess_cabinet: [2.8, 1.9],
    battery_rack: [2.4, 1.85],
    lfp_cell: [2.5, 1.5],
    bess_skid: [6.4, 3.15],
    liquid_bess_container: [9.0, 3.35],
    ac_bess_container: [8.8, 3.35],
    bess_rack_container: [8.6, 3.15],
    hv_switchgear: [8.8, 3.0],
    building_load: [7.4, 5.2],
    pv_array: [9.2, 4.8]
  }
  const fixedTypes = new Set([
    'wind_turbine',
    'ev_charger',
    'water_pump',
    'onoff_valve',
    'valve',
    'oil_transformer',
    'rccb',
    'vcb_breaker',
    'string_inverter',
    'grid_source',
    'smart_meter',
    'sensor_node'
  ])
  const cap = compactPlinthTable[node?.type]
  if (!cap) return [nw * 0.88, nd * 0.84]
  if (fixedTypes.has(node?.type)) return cap
  return [Math.min(nw * 0.88, cap[0]), Math.min(nd * 0.84, cap[1])]
}

/**
 * 构建 S11/S13 油浸式双绕组电力变压器（波纹散热片、高架圆筒储油柜、前3HV/4LV深釉瓷套管与多螺栓端盖）
 * 供 `oil_transformer` 与 `sym_two_winding_tx` 统一复用
 */
const buildOilImmersedTransformer = (g, node, baseTop, isRunning) => {
  const tankMat = makeMat(0xcfd6de, { metalness: 0.44, roughness: 0.36 })
  const coverMat = makeMat(0xe2e8f0, { metalness: 0.52, roughness: 0.3 })
  const finMat = makeMat(0xdce3ec, { metalness: 0.54, roughness: 0.34 })
  const steelMat = makeMat(0x94a3b8, { metalness: 0.65, roughness: 0.32 })
  const boltMat = makeMat(0x64748b, { metalness: 0.78, roughness: 0.28 })
  const porcelainMat = makeMat(0x3e1e19, { metalness: 0.16, roughness: 0.15 })
  const lugMat = makeMat(0xe5eaef, { metalness: 0.85, roughness: 0.2 })
  const drainRedMat = makeMat(0xdc2626, { metalness: 0.12, roughness: 0.34 })
  const statusHex = node.props?.status === 'ALARM' ? 0xef4444 : isRunning ? 0x22c55e : 0x64748b
  const statusLedMat = makeMat(statusHex, { emissive: statusHex, emissiveIntensity: 0.85 })

  // 1. 底部双槽钢支脚（含槽钢上下翼缘及腹板立体结构）
  for (const sx of [-0.68, 0.58]) {
    addBox(g, 0.04, 0.14, 1.48, steelMat, sx - 0.08, baseTop + 0.07, 0)
    addBox(g, 0.18, 0.032, 1.48, steelMat, sx, baseTop + 0.125, 0)
    addBox(g, 0.18, 0.032, 1.48, steelMat, sx, baseTop + 0.016, 0, false)
  }

  // 2. 银灰主油箱体与外挑螺栓顶盖
  addBox(g, 2.08, 1.24, 1.12, tankMat, -0.08, baseTop + 0.76, 0)
  addBox(g, 2.26, 0.08, 1.28, coverMat, -0.08, baseTop + 1.4, 0)
  // 顶盖四周一圈紧固螺栓头
  for (let bi = -5; bi <= 5; bi++) {
    const bx = -0.08 + bi * 0.2
    addCyl(g, 0.022, 0.022, 0.024, 6, boltMat, bx, baseTop + 1.45, 0.58, 0, 0, 0, false)
    addCyl(g, 0.022, 0.022, 0.024, 6, boltMat, bx, baseTop + 1.45, -0.58, 0, 0, 0, false)
  }
  for (const bz of [-0.34, 0, 0.34]) {
    addCyl(g, 0.022, 0.022, 0.024, 6, boltMat, -1.14, baseTop + 1.45, bz, 0, 0, 0, false)
    addCyl(g, 0.022, 0.022, 0.024, 6, boltMat, 0.98, baseTop + 1.45, bz, 0, 0, 0, false)
  }

  // 3. 前/后/左三面波纹油箱垂直散热翅片阵列（底部留出光滑裙边展示阀门与铭牌） + 正面波纹中部小铭牌
  addFinBank(g, 17, 0.032, 0.96, 0.24, 1.9, 'x', finMat, -0.08, baseTop + 0.86, 0.68)
  addFinBank(g, 17, 0.032, 0.96, 0.24, 1.9, 'x', finMat, -0.08, baseTop + 0.86, -0.68)
  addFinBank(g, 8, 0.22, 0.9, 0.032, 0.92, 'z', finMat, -1.23, baseTop + 0.89, 0)
  addBox(g, 0.2, 0.14, 0.025, coverMat, 0.06, baseTop + 1.04, 0.805, false, false)

  // 4. 左下角红色放油阀门手轮、铭牌标签与右下角高压触电三角警示牌
  addCyl(g, 0.035, 0.035, 0.18, 10, boltMat, -1.16, baseTop + 0.22, 0.36, 0, 0, Math.PI / 2)
  addCyl(g, 0.088, 0.088, 0.028, 16, drainRedMat, -1.26, baseTop + 0.22, 0.36, 0, 0, Math.PI / 2)
  // 左下白底橙头铭牌贴花
  addLabelDecal(
    g,
    0.26,
    0.14,
    0xf8fafc,
    (ctx, cw, ch) => {
      ctx.fillStyle = '#f8fafc'
      ctx.fillRect(0, 0, cw, ch)
      ctx.strokeStyle = '#334155'
      ctx.lineWidth = 4
      ctx.strokeRect(2, 2, cw - 4, ch - 4)
      ctx.fillStyle = '#ea580c'
      ctx.fillRect(6, 6, cw - 12, ch * 0.28)
      ctx.fillStyle = '#0f172a'
      ctx.fillRect(10, ch * 0.48, cw - 20, ch * 0.14)
      ctx.fillRect(10, ch * 0.7, cw * 0.65, ch * 0.14)
    },
    -0.8,
    baseTop + 0.22,
    0.568,
    128
  )
  // 右下黄底黑框带闪电高压警示牌
  addLabelDecal(
    g,
    0.22,
    0.2,
    0xfacc15,
    (ctx, cw, ch) => {
      ctx.fillStyle = '#cfd6de'
      ctx.fillRect(0, 0, cw, ch)
      ctx.fillStyle = '#facc15'
      ctx.strokeStyle = '#0f172a'
      ctx.lineWidth = 6
      ctx.beginPath()
      ctx.moveTo(cw * 0.5, ch * 0.1)
      ctx.lineTo(cw * 0.9, ch * 0.88)
      ctx.lineTo(cw * 0.1, ch * 0.88)
      ctx.closePath()
      ctx.fill()
      ctx.stroke()
      // 闪电符号
      ctx.fillStyle = '#0f172a'
      ctx.beginPath()
      ctx.moveTo(cw * 0.52, ch * 0.32)
      ctx.lineTo(cw * 0.42, ch * 0.58)
      ctx.lineTo(cw * 0.52, ch * 0.58)
      ctx.lineTo(cw * 0.46, ch * 0.8)
      ctx.lineTo(cw * 0.62, ch * 0.5)
      ctx.lineTo(cw * 0.51, ch * 0.5)
      ctx.closePath()
      ctx.fill()
    },
    0.72,
    baseTop + 0.25,
    0.568,
    128
  )
  // 状态指示灯（顶盖前缘右侧运行指示灯）
  addCyl(g, 0.032, 0.032, 0.024, 14, statusLedMat, 0.92, baseTop + 1.4, 0.646, Math.PI / 2, 0, 0, false)

  // 5. 右侧高架圆柱形储油柜（油枕）、鹅颈连通管、呼吸器立管与多螺栓端盖液位计
  for (const sx of [1.0, 1.36]) {
    addBox(g, 0.075, 0.84, 0.085, coverMat, sx, baseTop + 1.66, -0.22)
  }
  addBox(g, 0.48, 0.06, 0.2, steelMat, 1.18, baseTop + 1.44, -0.18)
  addCyl(g, 0.31, 0.31, 0.96, 26, coverMat, 1.2, baseTop + 2.1, -0.06, Math.PI / 2, 0, 0)
  // 前圆盘法兰及四周 12 颗端盖螺栓
  addCyl(g, 0.325, 0.325, 0.035, 26, tankMat, 1.2, baseTop + 2.1, 0.425, Math.PI / 2, 0, 0)
  for (let bi = 0; bi < 12; bi++) {
    const ang = (bi / 12) * Math.PI * 2
    addCyl(
      g,
      0.018,
      0.018,
      0.022,
      6,
      boltMat,
      1.2 + Math.cos(ang) * 0.265,
      baseTop + 2.1 + Math.sin(ang) * 0.265,
      0.448,
      Math.PI / 2,
      0,
      0,
      false
    )
  }
  // 垂直胶囊形油位计视窗
  addLabelDecal(
    g,
    0.1,
    0.34,
    0xe2e8f0,
    (ctx, cw, ch) => {
      ctx.fillStyle = '#94a3b8'
      ctx.fillRect(0, 0, cw, ch)
      ctx.fillStyle = '#f8fafc'
      ctx.fillRect(cw * 0.22, ch * 0.08, cw * 0.56, ch * 0.84)
      ctx.fillStyle = '#334155'
      ctx.fillRect(cw * 0.38, ch * 0.18, cw * 0.24, ch * 0.66)
    },
    1.2,
    baseTop + 2.1,
    0.446,
    96
  )
  // 瓦斯弯管（油箱顶法兰至储油柜底部）与右侧呼吸器立管
  addCyl(g, 0.08, 0.08, 0.05, 16, coverMat, 0.84, baseTop + 1.46, 0.08)
  addCyl(g, 0.048, 0.048, 0.22, 12, steelMat, 0.84, baseTop + 1.56, 0.08)
  addCyl(g, 0.048, 0.048, 0.36, 12, steelMat, 0.99, baseTop + 1.72, 0.04, 0, 0, -0.78)
  addCyl(g, 0.036, 0.036, 0.9, 12, steelMat, 1.38, baseTop + 1.28, -0.36)

  // 6. 顶部后排 3 支高大 HV 深釉红棕伞裙瓷套管（含法兰底座、3层主伞裙、银亮钟形帽与单孔出线板）
  for (const hx of [-0.66, -0.1, 0.46]) {
    const hz = -0.24
    addCyl(g, 0.135, 0.145, 0.05, 18, steelMat, hx, baseTop + 1.46, hz)
    addCyl(g, 0.072, 0.095, 0.78, 18, porcelainMat, hx, baseTop + 1.84, hz)
    for (const dy of [1.6, 1.8, 2.0]) {
      addCyl(g, 0.115, 0.17, 0.072, 20, porcelainMat, hx, baseTop + dy, hz)
    }
    addCyl(g, 0.042, 0.078, 0.14, 16, lugMat, hx, baseTop + 2.28, hz)
    addBox(g, 0.065, 0.12, 0.025, lugMat, hx, baseTop + 2.4, hz)
  }

  // 7. 顶部前排 4 支 LV 低压深棕瓷套管（法兰底环 + 宽伞裙 + 银色圆柱引线杆 + 4孔母排接线掌）
  for (const lx of [-0.64, -0.26, 0.12, 0.5]) {
    const lz = 0.26
    addCyl(g, 0.1, 0.105, 0.04, 16, steelMat, lx, baseTop + 1.45, lz)
    addCyl(g, 0.048, 0.075, 0.24, 16, porcelainMat, lx, baseTop + 1.58, lz)
    addCyl(g, 0.068, 0.12, 0.062, 18, porcelainMat, lx, baseTop + 1.54, lz)
    addCyl(g, 0.026, 0.026, 0.18, 12, lugMat, lx, baseTop + 1.78, lz)
    addBox(g, 0.105, 0.13, 0.022, lugMat, lx, baseTop + 1.92, lz)
    for (const dx of [-0.026, 0.026]) {
      for (const dy of [1.89, 1.95]) {
        addCyl(g, 0.012, 0.012, 0.03, 8, boltMat, lx + dx, baseTop + dy, lz, Math.PI / 2, 0, 0, false)
      }
    }
  }

  addFloatingLabel(g, node, baseTop + 2.95)
}

/**
 * 构建 10kV 中置式成套高压开关柜列（供 `hv_switchgear`、`busbar`、`busbar_v` 统一复用）
 * `busbar_v` 自动绕 Y 轴旋转 90° 沿纵向排布，正面柜门朝向 +X
 */
const buildHvSwitchgearLineup = (g, node, baseTop, isRunning) => {
  const { cabinets, bayW, totalW, swD, isVertical } = getSwitchgearLineupMetrics(node)
  const swH = 2.68
  const chassisMat = makeMat(0x334155, { roughness: 0.48, metalness: 0.45 })
  const sideMat = makeMat(0xd4dce6, { roughness: 0.36, metalness: 0.22 })
  const doorMat = makeMat(0xf1f5f9, { roughness: 0.28, metalness: 0.1 })
  const roofMat = makeMat(0xcbd5e1, { roughness: 0.38, metalness: 0.32 })
  const darkTrim = makeMat(0x0f172a, { roughness: 0.4, metalness: 0.52 })
  const handleMat = makeMat(0x111827, { roughness: 0.35, metalness: 0.6 })
  const meterGlassMat = makeMat(0x93c5fd, { roughness: 0.15, metalness: 0.2, transparent: true, opacity: 0.65 })
  const tags = ['G1 进线隔离PT柜', 'G2 进线柜', 'G3 计量柜', 'G4 出线柜', 'G5 出线柜', 'G6 联络柜']
  const roleTags = ['进线隔离PT柜', '进线柜', '计量柜', '出线柜', '出线柜', '联络柜']
  const decalRes = cabinets > 6 ? 256 : 512

  const wrap = new THREE.Group()
  if (isVertical) wrap.rotation.y = Math.PI / 2
  g.add(wrap)

  // 1. 底部黑色重型基础槽钢底座
  addBox(wrap, totalW + 0.12, 0.14, swD + 0.12, darkTrim, 0, baseTop + 0.07, 0)
  const cabBaseY = baseTop + 0.14

  // 2. 深色内缩柜体骨架 + 两侧银灰加强钢侧板
  const bodyH = swH - 0.22
  addBox(wrap, totalW - 0.04, bodyH, swD - 0.06, chassisMat, 0, cabBaseY + bodyH / 2, -0.03)
  for (const sx of [-1, 1]) {
    addBox(wrap, 0.06, bodyH, swD, sideMat, sx * (totalW / 2 - 0.01), cabBaseY + bodyH / 2, 0)
    addBox(wrap, 0.07, bodyH * 0.94, 0.04, chassisMat, sx * (totalW / 2 - 0.01), cabBaseY + bodyH / 2, 0, false)
  }

  // 3. 顶部银灰母线泄压盖板区 + 前方悬挑黑色眉板
  addBox(wrap, totalW + 0.04, 0.16, swD * 0.72, roofMat, 0, cabBaseY + bodyH + 0.08, -swD * 0.12)
  addBox(wrap, totalW + 0.06, 0.24, swD * 0.3, darkTrim, 0, cabBaseY + bodyH + 0.12, swD * 0.39)

  const doorFrontZ = swD / 2 + 0.012
  const upperH = 0.66
  const midH = 0.96
  const lowH = 0.72
  const upperY = cabBaseY + lowH + midH + upperH / 2 + 0.08
  const midY = cabBaseY + lowH + midH / 2 + 0.05
  const lowY = cabBaseY + lowH / 2 + 0.02

  for (let i = 0; i < cabinets; i++) {
    const bx = -totalW / 2 + bayW * (i + 0.5)
    const label = i < tags.length ? tags[i] : `G${i + 1} ${roleTags[i % roleTags.length]}`
    const leafW = bayW - 0.055
    const leafD = 0.045
    const isMeterBay = i === 2

    // 顶部每柜母线室独立泄压活门
    addBox(wrap, leafW * 0.8, 0.04, swD * 0.42, chassisMat, bx, cabBaseY + bodyH + 0.175, -swD * 0.1, false)

    // 顶部悬挑黑色眉板标牌贴图
    addLabelDecal(
      wrap,
      leafW * 0.94,
      0.18,
      0x0f172a,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#0f172a'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#38bdf8'
        ctx.beginPath()
        ctx.arc(cw * 0.09, ch * 0.5, ch * 0.2, 0, Math.PI * 2)
        ctx.fill()
        ctx.fillStyle = '#f8fafc'
        ctx.font = `bold ${Math.round(ch * 0.44)}px "Microsoft YaHei", sans-serif`
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(label, cw * 0.53, ch * 0.52)
      },
      bx,
      cabBaseY + bodyH + 0.12,
      swD * 0.54 + 0.008,
      decalRes
    )

    // 三扇独立立体珍珠白门扇
    addBox(wrap, leafW, upperH, leafD, doorMat, bx, upperY, doorFrontZ)
    addBox(wrap, leafW, midH, leafD, doorMat, bx, midY, doorFrontZ)
    addBox(wrap, leafW, lowH, leafD, doorMat, bx, lowY, doorFrontZ)

    // 门铰链 & 门把手
    for (const hy of [upperY + 0.18, upperY - 0.18, midY + 0.28, midY - 0.28, lowY + 0.2, lowY - 0.2]) {
      addBox(wrap, 0.045, 0.09, 0.035, handleMat, bx - leafW / 2 + 0.015, hy, doorFrontZ + leafD / 2 + 0.01, false)
    }
    addBox(wrap, 0.045, 0.22, 0.045, handleMat, bx + leafW / 2 - 0.06, upperY, doorFrontZ + leafD / 2 + 0.022, false)
    addBox(wrap, 0.045, 0.34, 0.045, handleMat, bx + leafW / 2 - 0.06, midY, doorFrontZ + leafD / 2 + 0.022, false)
    addBox(wrap, 0.045, 0.24, 0.045, handleMat, bx + leafW / 2 - 0.06, lowY, doorFrontZ + leafD / 2 + 0.022, false)

    // 上门（仪表室）：G3 为透明计量观察窗，其余为微机综保单元 + 三色 LED
    const instZ = doorFrontZ + leafD / 2
    const hmiGlowMat = makeMat(0x0ea5e9, { emissive: 0x0284c7, emissiveIntensity: 0.72, roughness: 0.22 })
    if (isMeterBay) {
      addBox(wrap, leafW * 0.64, 0.26, 0.035, chassisMat, bx, upperY + 0.12, instZ + 0.01)
      addBox(wrap, leafW * 0.54, 0.18, 0.02, darkTrim, bx, upperY + 0.12, instZ + 0.022)
      addBox(wrap, leafW * 0.28, 0.09, 0.01, hmiGlowMat, bx - leafW * 0.08, upperY + 0.12, instZ + 0.028, false)
      addBox(wrap, leafW * 0.54, 0.18, 0.012, meterGlassMat, bx, upperY + 0.12, instZ + 0.036, false)
      for (const [lx, col] of [[-0.14, 0xfacc15], [0, 0xef4444], [0.14, isRunning ? 0x22c55e : 0x64748b]]) {
        addCyl(wrap, 0.022, 0.022, 0.025, 10, makeMat(col, { emissive: col, emissiveIntensity: 0.45 }), bx + lx, upperY - 0.06, instZ + 0.012, Math.PI / 2, 0, 0, false)
      }
    } else {
      addBox(wrap, leafW * 0.3, 0.26, 0.045, darkTrim, bx - leafW * 0.2, upperY + 0.12, instZ + 0.02)
      addBox(wrap, leafW * 0.2, 0.09, 0.01, hmiGlowMat, bx - leafW * 0.2, upperY + 0.16, instZ + 0.044, false)
      for (const [rx, ry, col] of [
        [0.06, 0.17, 0xfacc15],
        [0.16, 0.17, 0xef4444],
        [0.26, 0.17, isRunning ? 0x22c55e : 0x64748b],
        [0.06, 0.06, 0x38bdf8],
        [0.16, 0.06, 0xfacc15],
        [0.26, 0.06, 0x22c55e]
      ]) {
        addCyl(wrap, 0.02, 0.02, 0.025, 10, makeMat(col, { emissive: col, emissiveIntensity: 0.4 }), bx + leafW * rx, upperY + ry, instZ + 0.012, Math.PI / 2, 0, 0, false)
      }
    }
    // 上门底部 HMI 触摸屏 + 背面散热百叶
    addBox(wrap, leafW * 0.38, 0.13, 0.025, darkTrim, bx, upperY - 0.2, instZ + 0.012, false)
    addBox(wrap, leafW * 0.3, 0.075, 0.01, hmiGlowMat, bx, upperY - 0.2, instZ + 0.026, false)
    addLouvers(wrap, 4, leafW * 0.72, 0.05, 0.035, cabBaseY + 0.45, 0.13, bx, -swD / 2 - 0.02, chassisMat, 'z')

    // 中门（断路器室）高清贴图
    const hasEstop = i !== 0 && !isMeterBay
    addLabelDecal(
      wrap,
      leafW * 0.86,
      midH * 0.9,
      0xf1f5f9,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#f1f5f9'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#e2e8f0'
        ctx.strokeStyle = '#94a3b8'
        ctx.lineWidth = 4
        ctx.fillRect(cw * 0.36, ch * 0.05, cw * 0.28, ch * 0.18)
        ctx.strokeRect(cw * 0.36, ch * 0.05, cw * 0.28, ch * 0.18)
        ctx.strokeStyle = '#dc2626'
        ctx.lineWidth = 6
        ctx.beginPath()
        ctx.moveTo(cw * 0.5, ch * 0.07)
        ctx.lineTo(cw * 0.5, ch * 0.21)
        ctx.stroke()
        if (hasEstop) {
          ctx.fillStyle = '#facc15'
          ctx.fillRect(cw * 0.43, ch * 0.27, cw * 0.14, ch * 0.07)
          ctx.fillStyle = '#dc2626'
          ctx.beginPath()
          ctx.arc(cw * 0.5, ch * 0.305, cw * 0.036, 0, Math.PI * 2)
          ctx.fill()
        }
        ctx.fillStyle = '#0f172a'
        for (let r = 0; r < 4; r++) {
          for (let c = 0; c < 5; c++) {
            const rx = cw * (0.2 + c * 0.125 + (r % 2 === 1 ? 0.02 : 0))
            const ry = ch * (0.42 + r * 0.055)
            ctx.beginPath()
            ctx.roundRect(rx, ry, cw * 0.095, ch * 0.028, 6)
            ctx.fill()
          }
        }
        ctx.fillStyle = '#334155'
        ctx.beginPath()
        ctx.arc(cw * 0.5, ch * 0.74, cw * 0.035, 0, Math.PI * 2)
        ctx.fill()
        ctx.fillStyle = '#facc15'
        ctx.strokeStyle = '#0f172a'
        ctx.lineWidth = 3
        ctx.beginPath()
        ctx.moveTo(cw * 0.8, ch * 0.71)
        ctx.lineTo(cw * 0.9, ch * 0.82)
        ctx.lineTo(cw * 0.7, ch * 0.82)
        ctx.closePath()
        ctx.fill()
        ctx.stroke()
        ctx.fillStyle = '#dc2626'
        ctx.fillRect(cw * 0.72, ch * 0.86, cw * 0.16, ch * 0.06)
      },
      bx,
      midY,
      instZ + 0.006,
      decalRes
    )

    // 下门（电缆室）高清贴图
    addLabelDecal(
      wrap,
      leafW * 0.86,
      lowH * 0.88,
      0xf1f5f9,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#f1f5f9'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#dc2626'
        ctx.fillRect(cw * 0.72, ch * 0.08, cw * 0.16, ch * 0.075)
        ctx.fillStyle = '#0f172a'
        for (let r = 0; r < 4; r++) {
          for (let c = 0; c < 5; c++) {
            const rx = cw * (0.2 + c * 0.125 + (r % 2 === 1 ? 0.02 : 0))
            const ry = ch * (0.28 + r * 0.078)
            ctx.beginPath()
            ctx.roundRect(rx, ry, cw * 0.095, ch * 0.036, 6)
            ctx.fill()
          }
        }
        ctx.fillStyle = '#334155'
        ctx.beginPath()
        ctx.arc(cw * 0.5, ch * 0.78, cw * 0.035, 0, Math.PI * 2)
        ctx.fill()
      },
      bx,
      lowY,
      instZ + 0.006,
      decalRes
    )
  }

  addFloatingLabel(g, node, cabBaseY + swH + 0.42)
}

/**
 * 将正立面对 +Z 的模块化设备子组放倒平铺到台座顶面，正面朝上 (+Y)、原顶部朝向 -Z
 */
const layGroupFlatOnBase = (sub, baseTop, zMin, yMid, scale = 1.0) => {
  sub.rotation.x = -Math.PI / 2
  sub.position.set(0, baseTop - zMin * scale, yMid * scale)
  sub.scale.setScalar(scale)
}

const buildModular4PAirBreaker = (g, node, baseTop, isRunning, scale = 1.0) => {
  const isAlarm = node.props?.status === 'ALARM'
  const bodyMat = makeMat(0xf4f6f9, { metalness: 0.06, roughness: 0.34 })
  const stepMat = makeMat(0xe5eaf0, { metalness: 0.1, roughness: 0.38 })
  const railMat = makeMat(0x94a3b8, { metalness: 0.72, roughness: 0.28 })
  const clipMat = makeMat(0xeab308, { roughness: 0.32 })
  const boreMat = makeMat(0x0f172a, { roughness: 0.8 })
  const screwMat = makeMat(0xcbd5e1, { metalness: 0.84, roughness: 0.22 })
  const slotMat = makeMat(0x334155, { metalness: 0.4, roughness: 0.5 })
  const leverMat = makeMat(0x2b303a, { metalness: 0.2, roughness: 0.46 })
  const indColor = isAlarm ? 0xf59e0b : isRunning ? 0xdc2626 : 0x16a34a

  const sub = new THREE.Group()
  g.add(sub)

  // 后端 35mm 镀锌 DIN 导轨（放倒后平贴在底座上）
  addBox(sub, 3.55, 0.42, 0.06, railMat, 0, 1.42, -0.6)
  addBox(sub, 3.55, 0.12, 0.12, railMat, 0, 1.62, -0.56)
  addBox(sub, 3.55, 0.12, 0.12, railMat, 0, 1.22, -0.56)

  // 4P 绝缘壳体后脊背 + 顶部两个黄色导轨锁定卡扣
  addBox(sub, 3.2, 2.66, 0.76, bodyMat, 0, 1.41, -0.18)
  for (const cx of [-0.8, 0.8]) {
    addBox(sub, 0.22, 0.24, 0.18, clipMat, cx, 2.82, -0.46)
    addBox(sub, 0.28, 0.08, 0.3, clipMat, cx, 2.91, -0.39)
  }

  // 上下 4 极独立分格接线端子台（带银色孔环圈、深孔腔、十字螺钉、顶进线孔与 N 极蓝标）
  const poleXs = [-1.2, -0.4, 0.4, 1.2]
  for (let i = 0; i < 4; i++) {
    const px = poleXs[i]
    addBox(sub, 0.76, 0.64, 0.82, stepMat, px, 2.41, 0.02)
    addBox(sub, 0.76, 0.64, 0.82, stepMat, px, 0.4, 0.02)
    addCyl(sub, 0.17, 0.17, 0.04, 14, boreMat, px, 2.74, 0.04, 0, 0, 0, false)

    for (const ty of [2.4, 0.4]) {
      const bezel = new THREE.Mesh(new THREE.TorusGeometry(0.21, 0.032, 8, 18), screwMat)
      bezel.position.set(px, ty, 0.428)
      sub.add(bezel)
      addCyl(sub, 0.19, 0.19, 0.05, 14, boreMat, px, ty, 0.415, Math.PI / 2, 0, 0, false)
      addCyl(sub, 0.12, 0.12, 0.06, 12, screwMat, px, ty, 0.425, Math.PI / 2, 0, 0, false)
      addBox(sub, 0.15, 0.028, 0.02, slotMat, px, ty, 0.456, false, false)
      addBox(sub, 0.028, 0.15, 0.02, slotMat, px, ty, 0.456, false, false)
    }
  }
  for (const ny of [2.6, 0.2]) {
    addLabelDecal(
      sub,
      0.16,
      0.16,
      0xe5eaf0,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#e5eaf0'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#1d4ed8'
        ctx.font = 'bold 160px sans-serif'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText('N', cw / 2, ch / 2 + 8)
      },
      -1.46,
      ny,
      0.434,
      64
    )
  }

  // 前凸式机构主体面板 + 顶部斜檐 + 横纵极间分界沟槽
  addBox(sub, 3.2, 1.38, 0.56, bodyMat, 0, 1.4, 0.36)
  addBox(sub, 3.2, 0.14, 0.44, stepMat, 0, 2.04, 0.32)
  addBox(sub, 3.22, 0.03, 0.03, slotMat, 0, 1.36, 0.64, false, false)
  for (const sx of [-0.8, 0, 0.8]) {
    addBox(sub, 0.024, 1.36, 0.02, stepMat, sx, 1.4, 0.64, false, false)
  }

  // Schneider Electric 绿色品牌横条与 iID 丝印铭牌
  addLabelDecal(
    sub,
    2.36,
    0.42,
    0xf4f6f9,
    (ctx, cw, ch) => {
      ctx.fillStyle = '#f4f6f9'
      ctx.fillRect(0, 0, cw, ch)
      ctx.fillStyle = '#009530'
      ctx.font = 'bold 21px Arial, sans-serif'
      ctx.fillText('Schneider', 4, 22)
      ctx.font = '14px Arial, sans-serif'
      ctx.fillText('Electric', 28, 36)
      ctx.fillRect(108, 12, cw - 116, 11)
      ctx.fillStyle = '#334155'
      ctx.font = 'bold 16px Arial, sans-serif'
      ctx.fillText('iID', 4, 54)
      ctx.font = 'bold 13px Arial, sans-serif'
      const rated = node.type === 'rccb' ? `IΔn ${node.props?.tripThreshold ?? 30}mA` : `${node.props?.voltage || '400V'} ${node.props?.ratedCurrent || 100}A`
      ctx.fillText(rated, 108, 52)
    },
    0.34,
    1.76,
    0.648
  )

  // 白色立体 T 测试按钮（带凹槽底座与 T 字丝印）
  addBox(sub, 0.48, 0.26, 0.05, stepMat, -1.2, 1.58, 0.64)
  addBox(sub, 0.38, 0.18, 0.12, bodyMat, -1.2, 1.58, 0.68)
  addBox(sub, 0.12, 0.025, 0.02, slotMat, -1.2, 1.61, 0.745, false, false)
  addBox(sub, 0.028, 0.09, 0.02, slotMat, -1.2, 1.57, 0.745, false, false)

  // 左下角圆弧形操动机构凹槽 + 旋转白色滚筒 + 斜面 O.OFF / I.ON 状态窗 + 宽幅黑灰拨动手柄
  addBox(sub, 0.6, 0.58, 0.1, boreMat, -1.2, 0.96, 0.61)
  addCyl(sub, 0.27, 0.27, 0.48, 18, bodyMat, -1.2, 0.96, 0.58, 0, 0, Math.PI / 2)
  const flagDecal = addLabelDecal(
    sub,
    0.42,
    0.16,
    indColor,
    (ctx, cw, ch) => {
      ctx.fillStyle = isAlarm ? '#f59e0b' : isRunning ? '#dc2626' : '#16a34a'
      ctx.fillRect(0, 0, cw, ch)
      ctx.fillStyle = '#ffffff'
      ctx.font = 'bold 54px Arial, sans-serif'
      ctx.textAlign = 'center'
      ctx.textBaseline = 'middle'
      ctx.fillText(isAlarm ? 'TRIP' : isRunning ? 'I.ON' : 'O.OFF', cw / 2, ch / 2 + 2)
    },
    -1.2,
    1.18,
    0.775,
    128
  )
  flagDecal.rotation.x = -0.58

  const togglePivot = new THREE.Group()
  togglePivot.position.set(-1.2, 0.96, 0.6)
  togglePivot.rotation.x = isAlarm ? 0 : isRunning ? -0.58 : 0.58
  addBox(togglePivot, 0.44, 0.11, 0.26, bodyMat, 0, 0, 0.12)
  addCyl(togglePivot, 0.105, 0.105, 0.62, 14, leverMat, 0, 0, 0.29, 0, 0, Math.PI / 2)
  sub.add(togglePivot)

  layGroupFlatOnBase(sub, baseTop, -0.63, 1.515, scale)
  addFloatingLabel(g, node, baseTop + 1.65 * scale)
}

const build3DDeviceGroup = (node) => {
  const g = new THREE.Group()
  const th = getTheme()
  const accentHex = node.props?.status === 'ALARM' ? '#ef4444' : node.color || '#0284c7'
  const accentColor = new THREE.Color(accentHex)
  const isRunning = (node.props?.status || 'RUNNING') === 'RUNNING'
  const statusHex = node.props?.status === 'ALARM' ? 0xef4444 : isRunning ? 0x22c55e : 0x94a3b8
  const nw = Math.max(2.2, (Number(node.width) || 140) * SCALE)
  const nd = Math.max(1.8, (Number(node.height) || 110) * SCALE)

  // 工业预制混凝土设备基础墩 + 钢制裙边 + 正面低矮状态灯带
  if (!['text_label', 'header_banner', 'data_card', 'sym_line'].includes(node.type)) {
    const [plinthW, plinthD] = getNodePlinthFootprint(node)
    addBox(
      g,
      plinthW,
      0.16,
      plinthD,
      makeMat(th.plinthColor, { metalness: 0.08, roughness: 0.86 }),
      0,
      0.1,
      0,
      true,
      true
    )
    addBox(
      g,
      plinthW + 0.12,
      0.05,
      plinthD + 0.12,
      makeMat(th.plinthSkirt, { metalness: 0.3, roughness: 0.65 }),
      0,
      0.04,
      0,
      false,
      true
    )
    const barMat = makeMat(props.selectedId === node.id ? 0xfacc15 : accentColor, {
      emissive: props.selectedId === node.id ? 0xfacc15 : accentColor,
      emissiveIntensity: 0.85
    })
    addBox(g, plinthW * 0.62, 0.06, 0.06, barMat, 0, 0.14, plinthD * 0.5 + 0.02, false, false)
    const selRing = new THREE.LineSegments(
      new THREE.EdgesGeometry(new THREE.BoxGeometry(plinthW + 0.24, 0.22, plinthD + 0.24)),
      new THREE.LineBasicMaterial({ color: 0xfacc15 })
    )
    selRing.position.y = 0.12
    selRing.visible = props.selectedId === node.id
    g.add(selRing)
    deviceSelectionMap.set(node.id, { barMat, accentHex, selRing })
  }

  const baseTop = 0.18

  // ==================== 1. 智能配电室 (工业预制舱+屋檐+百叶+透视开关柜) ====================
  if (node.type === 'distribution_room') {
    const spec = getNormalizedDeviceSpec(node)
    const bw = spec?.w || nw * 0.72
    const bh = spec?.h || 2.65
    const bd = spec?.d || nd * 0.64
    const wallMat = makeMat(0xe2e8f0, { metalness: 0.18, roughness: 0.55 })
    const trimMat = makeMat(0x334155, { metalness: 0.45, roughness: 0.42 })
    const roofMat = makeMat(0x475569, { metalness: 0.5, roughness: 0.38 })

    // 主舱体与下部暗色踢脚墙裙
    addBox(g, bw, bh, bd, wallMat, 0, baseTop + bh / 2, 0)
    addBox(g, bw + 0.05, 0.34, bd + 0.05, trimMat, 0, baseTop + 0.17, 0)

    // 外墙建筑装饰竖肋
    for (const sx of [-0.36, 0.36]) {
      addBox(g, 0.12, bh, bd + 0.06, makeMat(0xcbd5e1, { metalness: 0.25 }), sx * bw, baseTop + bh / 2, 0)
    }

    // 双层女儿墙屋顶 + 蓝灰门头挑檐 + 屋顶风机/避雷针
    addBox(g, bw + 0.36, 0.24, bd + 0.36, roofMat, 0, baseTop + bh + 0.12, 0)
    addBox(g, bw + 0.42, 0.12, bd + 0.42, makeMat(0x2563eb, { metalness: 0.45, roughness: 0.3 }), 0, baseTop + bh + 0.28, 0)
    addCyl(g, 0.28, 0.34, 0.28, 12, trimMat, -bw * 0.26, baseTop + bh + 0.44, -bd * 0.15)
    addCyl(g, 0.025, 0.04, 0.75, 8, makeMat(0x94a3b8, { metalness: 0.8 }), bw * 0.36, baseTop + bh + 0.7, -bd * 0.3)

    // 两侧散热百叶窗（沿 Z 向展开，X 轴向突出）
    addLouvers(g, 4, bd * 0.44, 0.075, 0.08, baseTop + 1.05, 0.22, -bw / 2 - 0.03, 0, trimMat, 'x')
    addLouvers(g, 4, bd * 0.44, 0.075, 0.08, baseTop + 1.05, 0.22, bw / 2 + 0.03, 0, trimMat, 'x')

    // 正面右侧防盗双开门 + 黄黑安全警示条
    addBox(g, bw * 0.26, 1.68, 0.08, trimMat, bw * 0.28, baseTop + 0.94, bd / 2 + 0.03)
    addBox(g, bw * 0.28, 0.12, 0.1, makeMat(0xf59e0b), bw * 0.28, baseTop + 0.12, bd / 2 + 0.05)

    // 正面左侧 3 面 10kV KYN28 高压开关柜（独立突出展示柜体、仪表屏、断路器手柄）
    for (let i = 0; i < 3; i++) {
      const cx = -bw * 0.32 + i * (bw * 0.22)
      addBox(g, bw * 0.19, 1.62, 0.18, makeMat(0x1e293b, { metalness: 0.5, roughness: 0.35 }), cx, baseTop + 0.98, bd / 2 + 0.09)
      addBox(g, bw * 0.15, 0.42, 0.06, makeMat(0x0ea5e9, { emissive: 0x0284c7, emissiveIntensity: 0.55 }), cx, baseTop + 1.48, bd / 2 + 0.19)
      addBox(g, bw * 0.06, 0.08, 0.08, makeMat(statusHex, { emissive: statusHex, emissiveIntensity: 0.85 }), cx, baseTop + 1.1, bd / 2 + 0.19)
    }

    addFloatingLabel(g, node, baseTop + bh + 1.35)
  }

  // ==================== 2. 光伏阵列 (混凝土基础+镀锌钢架+铝合金边框+单晶硅电池板) ====================
  else if (node.type === 'pv_array') {
    const steelMat = makeMat(0x94a3b8, { metalness: 0.72, roughness: 0.32 })
    const concreteMat = makeMat(0x64748b, { metalness: 0.1, roughness: 0.85 })
    const aluMat = makeMat(0xe2e8f0, { metalness: 0.78, roughness: 0.26 })
    const cellMat = makeMat(0x0f2d5c, { metalness: 0.58, roughness: 0.14, emissive: 0x0c4a6e, emissiveIntensity: 0.2 })
    const pvSpan = Math.min(nw * 0.78, 8.2)
    const rowStep = Math.min(nd * 0.19, 1.05)

    for (const row of [-1, 1]) {
      const rz = row * rowStep
      // 混凝土配重墩 + 前后H型钢立柱 + 横向檩条
      for (const sx of [-pvSpan * 0.35, pvSpan * 0.35]) {
        addBox(g, 0.32, 0.18, 0.32, concreteMat, sx, baseTop + 0.09, rz)
        addCyl(g, 0.065, 0.075, 0.95, 8, steelMat, sx, baseTop + 0.62, rz - 0.1)
        addCyl(g, 0.055, 0.065, 0.66, 8, steelMat, sx, baseTop + 0.45, rz + 0.25)
      }
      addBox(g, pvSpan * 0.92, 0.09, 0.09, steelMat, 0, baseTop + 0.85, rz - 0.06)

      const pw = pvSpan
      const pd = Math.min(nd * 0.36, 1.9)
      const panelGroup = new THREE.Group()
      panelGroup.position.set(0, baseTop + 1.02, rz + 0.04)
      panelGroup.rotation.x = 0.4

      // 铝合金外框底盘 + 略内凹单晶硅深蓝玻璃板
      addBox(panelGroup, pw + 0.08, 0.09, pd + 0.08, aluMat, 0, 0, 0)
      addBox(panelGroup, pw - 0.06, 0.11, pd - 0.06, cellMat, 0, 0.015, 0)

      // 银色电池片栅线（6 列 × 2 行网格）
      const gridPts = []
      const cols = 6
      for (let i = 1; i < cols; i++) {
        const gx = -pw / 2 + (pw * i) / cols
        gridPts.push(new THREE.Vector3(gx, 0.078, -pd / 2 + 0.04), new THREE.Vector3(gx, 0.078, pd / 2 - 0.04))
      }
      gridPts.push(new THREE.Vector3(-pw / 2 + 0.04, 0.078, 0), new THREE.Vector3(pw / 2 - 0.04, 0.078, 0))
      const cellLines = new THREE.LineSegments(
        new THREE.BufferGeometry().setFromPoints(gridPts),
        new THREE.LineBasicMaterial({ color: 0x93c5fd })
      )
      panelGroup.add(cellLines)
      g.add(panelGroup)
    }
    addFloatingLabel(g, node, baseTop + 2.15)
  }

  // ==================== 3. 风力发电机组 (混凝土承台+锥形塔筒+机舱风速仪+渐缩气动叶片) ====================
  else if (node.type === 'wind_turbine') {
    const towerMat = makeMat(0xf1f5f9, { metalness: 0.35, roughness: 0.38 })
    const metalDark = makeMat(0x475569, { metalness: 0.6, roughness: 0.35 })

    // 圆形混凝土基础台座 + 检修门
    addCyl(g, 0.85, 0.98, 0.34, 16, makeMat(0x94a3b8, { roughness: 0.85 }), 0, baseTop + 0.17, 0)
    addBox(g, 0.28, 0.5, 0.2, metalDark, 0, baseTop + 0.56, 0.28)

    // 锥形变径钢塔筒 + 航空红白警示环
    addCyl(g, 0.18, 0.38, 4.3, 16, towerMat, 0, baseTop + 2.42, 0)
    addCyl(g, 0.22, 0.24, 0.24, 16, makeMat(0xef4444, { roughness: 0.4 }), 0, baseTop + 3.85, 0)

    // 流线型柱状机舱 + 后部散热器 + 测风仪与航标灯
    addBox(g, 0.64, 0.62, 1.38, towerMat, 0, baseTop + 4.72, -0.05)
    addBox(g, 0.56, 0.44, 0.28, metalDark, 0, baseTop + 4.82, -0.78)
    addCyl(g, 0.025, 0.025, 0.42, 8, metalDark, 0, baseTop + 5.2, -0.45)
    addCyl(g, 0.06, 0.06, 0.1, 8, makeMat(0xef4444, { emissive: 0xef4444, emissiveIntensity: 1.0 }), 0, baseTop + 5.42, -0.45)

    // 锥形导流罩 + 静止青色轮毂底环 + 独立可旋转 3 叶片组
    addCyl(g, 0.04, 0.32, 0.68, 14, towerMat, 0, baseTop + 4.72, 0.98, Math.PI / 2, 0, 0)
    addCyl(g, 0.32, 0.32, 0.1, 14, makeMat(0x06b6d4, { emissive: 0x06b6d4, emissiveIntensity: 0.45 }), 0, baseTop + 4.72, 0.68, Math.PI / 2, 0, 0)

    const bladesGroup = new THREE.Group()
    bladesGroup.name = `spin_wind_${sanitizeId(node.id)}`
    bladesGroup.position.set(0, baseTop + 4.72, 0.72)
    for (let i = 0; i < 3; i++) {
      const bladePivot = new THREE.Group()
      bladePivot.rotation.z = (i * Math.PI * 2) / 3
      bladePivot.add(buildTaperedBlade(towerMat, 2.05))
      bladesGroup.add(bladePivot)
    }
    g.add(bladesGroup)
    if (isRunning) {
      spinningParts.push({
        mesh: bladesGroup,
        axis: 'z',
        speed: 2.6,
        svgKind: 'wind_blades',
        radius: 2.45,
        bladeColor: '#f8fafc',
        hubColor: '#06b6d4'
      })
    }
    addFloatingLabel(g, node, baseTop + 6.1)
  }

  // ==================== 5. 立式双枪直流充电桩 (防撞柱+工业桩身+触摸屏+双枪头) ====================
  else if (node.type === 'ev_charger') {
    const whiteShell = makeMat(0xf8fafc, { metalness: 0.22, roughness: 0.28 })
    const graphiteMat = makeMat(0x1e293b, { metalness: 0.45, roughness: 0.35 })

    // 两侧黄黑防护防撞立柱
    for (const side of [-1, 1]) {
      addCyl(g, 0.085, 0.085, 0.88, 10, makeMat(0xf59e0b, { roughness: 0.35 }), side * 1.05, baseTop + 0.44, 0.42)
    }

    // 充电桩主柜体 + 深灰前脸操作面 + 状态顶灯冠
    addBox(g, 1.12, 2.25, 0.68, whiteShell, 0, baseTop + 1.125, 0)
    addBox(g, 0.9, 1.88, 0.08, graphiteMat, 0, baseTop + 1.15, 0.36)
    addBox(g, 1.18, 0.18, 0.74, makeMat(statusHex, { emissive: statusHex, emissiveIntensity: 0.85 }), 0, baseTop + 2.34, 0)

    // 触控 HMI 屏幕（实时充电功率示数）+ 刷卡区 + 急停按钮
    addLabelDecal(
      g,
      0.66,
      0.48,
      0x0ea5e9,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#0b1526'
        ctx.fillRect(0, 0, cw, ch)
        ctx.strokeStyle = '#38bdf8'
        ctx.lineWidth = 4
        ctx.strokeRect(4, 4, cw - 8, ch - 8)
        ctx.fillStyle = '#38bdf8'
        ctx.font = 'bold 34px Consolas, monospace'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(`${node.props?.activePower ?? 180}kW`, cw / 2, ch * 0.42)
        ctx.fillStyle = '#22c55e'
        ctx.font = 'bold 20px sans-serif'
        ctx.fillText(`GUN ${node.props?.activeGuns ?? 2}/${node.props?.totalGuns ?? 2} READY`, cw / 2, ch * 0.76)
      },
      0,
      baseTop + 1.66,
      0.41
    )
    addBox(g, 0.34, 0.2, 0.06, makeMat(0x38bdf8, { emissive: 0x0284c7, emissiveIntensity: 0.35 }), -0.15, baseTop + 1.14, 0.41)
    addCyl(g, 0.065, 0.065, 0.08, 10, makeMat(0xef4444), 0.22, baseTop + 1.14, 0.42, Math.PI / 2, 0, 0)

    // 双侧枪座 + 重载液冷充电线缆 + 拔插枪头
    for (const side of [-1, 1]) {
      addBox(g, 0.16, 0.34, 0.24, graphiteMat, side * 0.62, baseTop + 1.15, 0.04)
      addBox(g, 0.13, 0.28, 0.13, makeMat(0x6366f1), side * 0.68, baseTop + 1.34, 0.09)
      const curve = new THREE.CatmullRomCurve3([
        new THREE.Vector3(side * 0.58, baseTop + 1.78, 0),
        new THREE.Vector3(side * 0.94, baseTop + 0.96, 0.15),
        new THREE.Vector3(side * 0.7, baseTop + 1.2, 0.08)
      ])
      const cable = new THREE.Mesh(
        new THREE.TubeGeometry(curve, 12, 0.05, 8, false),
        makeMat(0x1e293b, { roughness: 0.6 })
      )
      cable.castShadow = true
      g.add(cable)
    }
    addFloatingLabel(g, node, baseTop + 3.1)
  }

  // ==================== 6. 空气源热泵机组 (减振底座+百叶翅片+双喇叭口风机罩+侧水路法兰) ====================
  else if (node.type === 'heat_pump') {
    const spec = getNormalizedDeviceSpec(node)
    const hw = spec?.w || 3.6
    const hh = spec?.h || 2.35
    const hd = spec?.d || 2.35
    const frameMat = makeMat(0xe2e8f0, { metalness: 0.34, roughness: 0.38 })
    const darkMat = makeMat(0x334155, { metalness: 0.5, roughness: 0.45 })
    const finMat = makeMat(0x64748b, { metalness: 0.65, roughness: 0.32 })
    const hotPipe = makeMat(0xe11d48, { metalness: 0.35, roughness: 0.3 })
    const coldPipe = makeMat(0x0284c7, { metalness: 0.35, roughness: 0.3 })

    // 底部槽钢机座与角柱框架
    addBox(g, hw + 0.08, 0.16, hd + 0.08, darkMat, 0, baseTop + 0.08, 0)
    addBox(g, hw, hh * 0.86, hd * 0.88, frameMat, 0, baseTop + hh * 0.48, 0)

    // 正面及两侧蒸发器铝翅片百叶 + 中央电控箱门
    addLouvers(g, 7, hw * 0.28, 0.055, 0.07, baseTop + 0.36, 0.21, -hw * 0.29, hd * 0.45, finMat, 'z')
    addLouvers(g, 7, hw * 0.28, 0.055, 0.07, baseTop + 0.36, 0.21, hw * 0.29, hd * 0.45, finMat, 'z')
    addLouvers(g, 7, hd * 0.66, 0.055, 0.07, baseTop + 0.36, 0.21, -hw * 0.51, 0, finMat, 'x')
    addBox(g, hw * 0.22, hh * 0.7, 0.1, darkMat, 0, baseTop + hh * 0.48, hd * 0.46)
    addBox(g, hw * 0.14, 0.22, 0.05, makeMat(0x38bdf8, { emissive: 0x0284c7, emissiveIntensity: 0.55 }), 0, baseTop + hh * 0.64, hd * 0.52)

    // 右侧进/回水保温管道法兰接口
    addFlangePipe(g, 0.1, 0.32, 0.18, hotPipe, darkMat, hw * 0.5 + 0.12, baseTop + 1.38, 0.18, 0, -Math.PI / 2)
    addFlangePipe(g, 0.1, 0.32, 0.18, coldPipe, darkMat, hw * 0.5 + 0.12, baseTop + 0.62, 0.18, 0, -Math.PI / 2)

    // 顶部声学导流盖板（珊瑚红工业顶框）
    addBox(g, hw + 0.1, 0.18, hd + 0.1, makeMat(0xdc2626, { metalness: 0.35, roughness: 0.35 }), 0, baseTop + hh + 0.06, 0)

    // 对称双顶喇叭口风机筒 + 电机中心毂 + 4片倾角风扇 + 防护网
    const fanR = Math.min(hw * 0.2, hd * 0.36)
    for (const side of [-1, 1]) {
      const fx = side * (hw * 0.25)
      const fanBaseY = baseTop + hh + 0.14
      const fanStackH = 0.38
      addOpenFanStack(g, {
        rTop: fanR,
        rBot: fanR * 0.9,
        h: fanStackH,
        seg: 20,
        wallColor: 0x334155,
        rimMat: darkMat,
        throatMat: makeMat(0x0f172a),
        guardMat: makeMat(0x94a3b8),
        x: fx,
        baseY: fanBaseY,
        z: 0
      })

      const blades = new THREE.Group()
      blades.name = `spin_hp_${sanitizeId(node.id)}_${side > 0 ? 'r' : 'l'}`
      blades.position.set(fx, fanBaseY + fanStackH * 0.66, 0)
      addCyl(blades, fanR * 0.22, fanR * 0.22, 0.14, 12, makeMat(0xe2e8f0, { metalness: 0.6 }), 0, 0, 0)
      for (let b = 0; b < 4; b++) {
        const bp = new THREE.Group()
        bp.rotation.y = (b * Math.PI) / 2
        const blade = addBox(bp, fanR * 0.68, 0.04, 0.18, makeMat(0xf8fafc, { metalness: 0.3 }), fanR * 0.42, 0, 0)
        blade.rotation.x = 0.35
        blades.add(bp)
      }
      g.add(blades)
      if (isRunning) {
        spinningParts.push({
          mesh: blades,
          axis: 'y',
          speed: 5.5,
          svgKind: 'fan_blades',
          radius: fanR * 0.82,
          bladeColor: '#e2e8f0',
          hubColor: '#94a3b8'
        })
      }
    }
    addFloatingLabel(g, node, baseTop + hh + 1.25)
  }

  // ==================== 7. 蓄能水箱 (不锈钢外包护壳+加强箍+爬梯+液位计视镜+两侧法兰管口) ====================
  else if (node.type === 'water_tank') {
    const spec = getNormalizedDeviceSpec(node)
    const radius = spec?.r || 1.45
    const tankH = spec?.h || 3.25
    const lvl = Math.min(100, Math.max(10, Number(node.props?.level ?? 80))) / 100
    const cladMat = makeMat(0xdbe2ea, { metalness: 0.62, roughness: 0.28 })
    const steelMat = makeMat(0x475569, { metalness: 0.65, roughness: 0.35 })

    // 圆形混凝土垫层 + 罐体主身
    addCyl(g, radius * 1.12, radius * 1.18, 0.2, 20, makeMat(0x94a3b8, { roughness: 0.85 }), 0, baseTop + 0.1, 0)
    addCyl(g, radius, radius, tankH, 24, cladMat, 0, baseTop + 0.2 + tankH / 2, 0)

    // 3 道不锈钢加强环带 + 锥形人孔顶盖与呼吸阀
    for (const ry of [0.25, 0.55, 0.85]) {
      addCyl(g, radius * 1.03, radius * 1.03, 0.08, 24, steelMat, 0, baseTop + 0.2 + tankH * ry, 0)
    }
    addCyl(g, radius * 0.35, radius * 1.04, 0.32, 22, cladMat, 0, baseTop + 0.36 + tankH, 0)
    addCyl(g, 0.22, 0.22, 0.24, 12, steelMat, 0.28, baseTop + tankH + 0.56, 0)

    // 正面外置高对比液位观察视镜 + 动态液位柱
    const gaugeH = tankH * 0.78
    addBox(g, 0.24, gaugeH + 0.16, 0.12, steelMat, 0, baseTop + 0.2 + tankH * 0.5, radius + 0.04)
    addBox(
      g,
      0.13,
      gaugeH * lvl,
      0.14,
      makeMat(0x0ea5e9, { emissive: 0x0284c7, emissiveIntensity: 0.85 }),
      0,
      baseTop + 0.2 + tankH * 0.11 + (gaugeH * lvl) / 2,
      radius + 0.06
    )

    // 左侧检修直爬梯
    addCyl(g, 0.03, 0.03, tankH, 6, steelMat, -radius - 0.12, baseTop + 0.2 + tankH / 2, 0.15)
    addCyl(g, 0.03, 0.03, tankH, 6, steelMat, -radius - 0.12, baseTop + 0.2 + tankH / 2, -0.15)
    for (let s = 0; s < 7; s++) {
      addBox(g, 0.04, 0.04, 0.3, steelMat, -radius - 0.12, baseTop + 0.5 + s * 0.42, 0)
    }

    // 左右进出水管法兰短节
    addFlangePipe(g, 0.13, 0.4, 0.22, steelMat, steelMat, radius + 0.18, baseTop + 0.75, 0, 0, -Math.PI / 2)
    addFlangePipe(g, 0.13, 0.4, 0.22, steelMat, steelMat, radius + 0.18, baseTop + tankH - 0.35, 0, 0, -Math.PI / 2)
    addFlangePipe(g, 0.13, 0.4, 0.22, steelMat, steelMat, -radius - 0.18, baseTop + 0.75, 0, 0, Math.PI / 2)

    addFloatingLabel(g, node, baseTop + tankH + 1.2)
  }

  // ==================== 8. 卧式端吸离心循环泵 (横向布置：散热筋电机+联轴器轴承座+蜗壳泵头+切向法兰) ====================
  else if (node.type === 'water_pump') {
    const plinthMat = makeMat(0x475569, { metalness: 0.38, roughness: 0.62 })
    const footMat = makeMat(0x334155, { metalness: 0.5, roughness: 0.45 })
    const darkMat = makeMat(0x1e293b, { metalness: 0.5, roughness: 0.42 })
    const motorMat = makeMat(0x1d4ed8, { metalness: 0.48, roughness: 0.34 })
    const pumpMat = makeMat(0x0d9488, { metalness: 0.52, roughness: 0.28 })
    const darkTealMat = makeMat(0x0f766e, { metalness: 0.55, roughness: 0.32 })
    const flangeMat = makeMat(0x94a3b8, { metalness: 0.74, roughness: 0.26 })

    const skidTop = baseTop + 0.24
    const axisY = skidTop + 0.72

    // 公共铸铁型钢撬块底座与四角地脚垫块
    addBox(g, 3.55, 0.24, 1.55, plinthMat, 0, baseTop + 0.12, 0)
    for (const sx of [-1.62, 1.62]) {
      for (const sz of [-0.62, 0.62]) {
        addBox(g, 0.22, 0.08, 0.22, flangeMat, sx, skidTop + 0.04, sz, false, true)
      }
    }

    // 左侧：YE3 工业异步电机 + 机座底脚 + 5 道同心环状散热筋 + 后端风罩 + 顶部接线盒
    for (const fx of [-1.08, -0.56]) {
      addBox(g, 0.24, 0.36, 0.86, footMat, fx, skidTop + 0.18, 0)
    }
    addCyl(g, 0.48, 0.48, 1.12, 18, motorMat, -0.82, axisY, 0, 0, 0, Math.PI / 2)
    for (let k = -2; k <= 2; k++) {
      addCyl(g, 0.525, 0.525, 0.06, 18, flangeMat, -0.82 + k * 0.19, axisY, 0, 0, 0, Math.PI / 2)
    }
    addCyl(g, 0.36, 0.48, 0.28, 16, darkMat, -1.52, axisY, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.3, 0.3, 0.04, 14, makeMat(0x0f172a), -1.67, axisY, 0, 0, 0, Math.PI / 2)
    addBox(g, 0.36, 0.24, 0.36, darkMat, -0.82, axisY + 0.56, 0)

    // 中部：轴承托架 + 刚性主轴 + 可旋转机械联轴器盘（绕 X 轴运转）
    addBox(g, 0.32, 0.64, 0.68, footMat, 0.26, skidTop + 0.32, 0)
    addCyl(g, 0.24, 0.28, 0.48, 14, darkMat, 0.26, axisY, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.09, 0.09, 0.34, 12, flangeMat, -0.12, axisY, 0, 0, 0, Math.PI / 2)
    addBox(g, 0.34, 0.22, 0.58, makeMat(0xeab308, { roughness: 0.45 }), -0.12, skidTop + 0.11, 0)

    const shaftGrp = new THREE.Group()
    shaftGrp.name = `spin_pump_${sanitizeId(node.id)}`
    shaftGrp.position.set(-0.12, axisY, 0)
    addCyl(shaftGrp, 0.24, 0.24, 0.18, 14, makeMat(0xf59e0b, { metalness: 0.55 }), 0, 0, 0, 0, 0, Math.PI / 2)
    addBox(shaftGrp, 0.14, 0.52, 0.07, makeMat(0xfef08a), 0, 0, 0)
    addBox(shaftGrp, 0.14, 0.07, 0.52, makeMat(0xfef08a), 0, 0, 0)
    g.add(shaftGrp)
    if (isRunning) {
      spinningParts.push({
        mesh: shaftGrp,
        axis: 'x',
        speed: 7.5,
        svgKind: 'pump_coupling',
        radius: 0.28,
        bladeColor: '#fef08a',
        hubColor: '#f59e0b'
      })
    }

    // 右侧：蜗壳泵支撑底座 + 离心蜗壳体 + 端盖 + 右向吸入口法兰 + 顶部切向出水口法兰 + 出口压力表
    addBox(g, 0.36, 0.44, 0.78, footMat, 0.76, skidTop + 0.22, 0)
    addCyl(g, 0.66, 0.66, 0.48, 22, pumpMat, 0.76, axisY, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.56, 0.56, 0.06, 20, darkTealMat, 1.01, axisY, 0, 0, 0, Math.PI / 2)
    addFlangePipe(g, 0.21, 0.52, 0.36, pumpMat, flangeMat, 1.28, axisY, 0, 0, -Math.PI / 2)
    addFlangePipe(g, 0.19, 0.72, 0.34, pumpMat, flangeMat, 0.76, axisY + 0.76, -0.24, 0, 0)
    addCyl(g, 0.03, 0.03, 0.24, 8, flangeMat, 0.76, axisY + 0.7, 0.22)
    addCyl(g, 0.13, 0.13, 0.07, 12, makeMat(0xf8fafc), 0.76, axisY + 0.86, 0.22, Math.PI / 2, 0, 0)

    addFloatingLabel(g, node, baseTop + 2.65)
  }

  // ==================== 9. 闭式冷却塔 (复合流结构：可见蓄水底盆+百叶进风室+镀铝锌盘管箱+蛇形铜盘管视窗+检修门+爬梯+喷淋泵+喇叭风筒) ====================
  else if (node.type === 'cooling_tower') {
    const spec = getNormalizedDeviceSpec(node)
    const cw = spec?.w || 3.15
    const cd = spec?.d || 2.65
    const bodyH = spec?.h || 2.58
    const cx = -0.18
    const galvMat = makeMat(0xdce4ee, { metalness: 0.28, roughness: 0.34 })
    const seamMat = makeMat(0x94a3b8, { metalness: 0.45, roughness: 0.38 })
    const basinMat = makeMat(0x64748b, { metalness: 0.55, roughness: 0.32 })
    const waterMat = makeMat(0x06b6d4, { metalness: 0.12, roughness: 0.14, transparent: true, opacity: 0.82 })
    const accentMat = makeMat(0x0284c7, { metalness: 0.38, roughness: 0.3 })
    const darkMat = makeMat(0x1e293b, { metalness: 0.5, roughness: 0.42 })
    const copperMat = makeMat(0xd97706, { metalness: 0.78, roughness: 0.22 })
    const hotCollar = makeMat(0xef4444, { metalness: 0.3, roughness: 0.32 })
    const coldCollar = makeMat(0x0ea5e9, { metalness: 0.3, roughness: 0.32 })
    const ladderMat = makeMat(0x475569, { metalness: 0.72, roughness: 0.28 })

    // 1. 不锈钢深集水底盆（含右侧外延泵位甲板、盆顶开放水池水面与正面玻璃液位视镜）
    const basinH = 0.4
    addBox(g, cw + 0.74, basinH, cd + 0.16, basinMat, cx + 0.28, baseTop + basinH / 2, 0)
    const tankBase = baseTop + basinH
    addBox(g, cw - 0.14, 0.05, cd - 0.14, waterMat, cx, tankBase + 0.02, 0, false)
    addBox(g, 0.09, 0.24, 0.04, darkMat, cx + cw * 0.16, baseTop + 0.22, cd / 2 + 0.09, false)
    addBox(g, 0.045, 0.16, 0.05, waterMat, cx + cw * 0.16, baseTop + 0.2, cd / 2 + 0.105, false)

    // 2. 下部开放式湿空进风喷淋室（内缩深腔+四周防溅百叶+四角重型立柱）
    const louverZoneH = 0.72
    addBox(g, cw - 0.32, louverZoneH, cd - 0.32, darkMat, cx, tankBase + louverZoneH / 2, 0)
    for (const sx of [-1, 1]) {
      for (const sz of [-1, 1]) {
        addBox(g, 0.14, louverZoneH, 0.14, basinMat, cx + sx * (cw / 2 - 0.05), tankBase + louverZoneH / 2, sz * (cd / 2 - 0.05))
      }
    }
    addLouvers(g, 5, cw * 0.76, 0.045, 0.06, tankBase + 0.16, 0.125, cx, cd / 2 - 0.04, seamMat, 'z')
    addLouvers(g, 5, cw * 0.76, 0.045, 0.06, tankBase + 0.16, 0.125, cx, -cd / 2 + 0.04, seamMat, 'z')
    addLouvers(g, 5, cd * 0.74, 0.045, 0.06, tankBase + 0.16, 0.125, cx - cw / 2 + 0.04, 0, seamMat, 'x')

    // 3. 上部镀铝锌模块化闭式盘管箱体 + 中腰连接法兰 + 顶部蓝色收水檐梁
    const upperStart = tankBase + louverZoneH
    const upperH = bodyH - louverZoneH
    addBox(g, cw, upperH, cd, galvMat, cx, upperStart + upperH / 2, 0)
    addBox(g, cw + 0.08, 0.09, cd + 0.08, seamMat, cx, upperStart, 0)
    addBox(g, cw + 0.08, 0.15, cd + 0.08, accentMat, cx, tankBase + bodyH - 0.05, 0)
    for (const sx of [-1, 1]) {
      for (const sz of [-1, 1]) {
        addBox(g, 0.1, upperH, 0.1, seamMat, cx + sx * (cw / 2 - 0.01), upperStart + upperH / 2, sz * (cd / 2 - 0.01), false)
      }
    }

    // 4. 正面左侧上部：蛇形紫铜闭式换热盘管透视窗（窗框四周独立边框+深腔衬底+外凸紫铜蛇管，零 Z-fighting）
    const winW = cw * 0.36
    const winH = upperH * 0.58
    const winX = cx - cw * 0.19
    const winY = upperStart + upperH * 0.52
    addBox(g, winW, winH, 0.024, darkMat, winX, winY, cd / 2 + 0.016, false)
    // 上/下/左/右不锈钢凸出视窗框
    addBox(g, winW + 0.08, 0.05, 0.09, seamMat, winX, winY + winH / 2 + 0.02, cd / 2 + 0.05)
    addBox(g, winW + 0.08, 0.05, 0.09, seamMat, winX, winY - winH / 2 - 0.02, cd / 2 + 0.05)
    addBox(g, 0.05, winH, 0.09, seamMat, winX - winW / 2 - 0.015, winY, cd / 2 + 0.05)
    addBox(g, 0.05, winH, 0.09, seamMat, winX + winW / 2 + 0.015, winY, cd / 2 + 0.05)
    // 6 排水平紫铜换热盘管 + 左右蛇形U型连接弯头
    for (let r = 0; r < 6; r++) {
      const py = winY - winH * 0.36 + r * (winH * 0.72 / 5)
      addCyl(g, 0.028, 0.028, winW - 0.12, 10, copperMat, winX, py, cd / 2 + 0.062, 0, 0, Math.PI / 2, false)
      if (r < 5) {
        const bendSide = r % 2 === 0 ? 1 : -1
        addCyl(g, 0.026, 0.026, winH * 0.72 / 5, 8, copperMat, winX + bendSide * (winW / 2 - 0.07), py + winH * 0.072, cd / 2 + 0.062, 0, 0, 0, false)
      }
    }

    // 5. 正面右侧上部：带 EPDM 密封边框与不锈钢锁扣的检修门 + 左侧外挂安全爬梯
    const doorW = cw * 0.28
    const doorH = upperH * 0.62
    const doorX = cx + cw * 0.21
    addBox(g, doorW, doorH, 0.024, darkMat, doorX, winY, cd / 2 + 0.015)
    addBox(g, doorW - 0.07, doorH - 0.07, 0.024, seamMat, doorX, winY, cd / 2 + 0.032)
    addBox(g, 0.04, 0.16, 0.035, darkMat, doorX - doorW * 0.32, winY, cd / 2 + 0.056, false)

    const ladX = cx - cw / 2 + 0.16
    addCyl(g, 0.022, 0.022, bodyH + 0.38, 8, ladderMat, ladX - 0.09, tankBase + bodyH / 2 + 0.18, cd / 2 + 0.09)
    addCyl(g, 0.022, 0.022, bodyH + 0.38, 8, ladderMat, ladX + 0.09, tankBase + bodyH / 2 + 0.18, cd / 2 + 0.09)
    for (let r = 0; r < 8; r++) {
      addCyl(g, 0.015, 0.015, 0.18, 8, ladderMat, ladX, tankBase + 0.2 + r * 0.32, cd / 2 + 0.09, 0, 0, Math.PI / 2, false)
    }

    // 6. 右侧外置立式喷淋水泵 + 无缝对接喷淋回水立管与顶弯头 + 左侧内循环盘管红/蓝双法兰
    const pumpX = cx + cw / 2 + 0.32
    const headerY = tankBase + bodyH - 0.24
    addCyl(g, 0.17, 0.19, 0.34, 14, accentMat, pumpX, tankBase + 0.18, 0.12)
    addCyl(g, 0.135, 0.135, 0.28, 12, darkMat, pumpX, tankBase + 0.49, 0.12)
    const riserBot = tankBase + 0.62
    const riserLen = headerY - riserBot
    addFlangePipe(g, 0.072, riserLen, 0.125, accentMat, darkMat, pumpX, riserBot + riserLen / 2, 0.12)
    addCyl(g, 0.088, 0.088, 0.14, 12, darkMat, pumpX, headerY, 0.12, 0, 0, Math.PI / 2)
    const elbowW = pumpX - (cx + cw / 2 - 0.04)
    addFlangePipe(g, 0.072, elbowW, 0.125, accentMat, darkMat, cx + cw / 2 - 0.04 + elbowW / 2, headerY, 0.12, 0, Math.PI / 2)
    // 内循环高温进（红）与冷却回（蓝）盘管法兰
    addFlangePipe(g, 0.095, 0.36, 0.16, hotCollar, seamMat, cx - cw / 2 - 0.16, upperStart + upperH * 0.72, 0.16, 0, Math.PI / 2)
    addFlangePipe(g, 0.095, 0.36, 0.16, coldCollar, seamMat, cx - cw / 2 - 0.16, upperStart + upperH * 0.28, 0.16, 0, Math.PI / 2)

    // 7. 顶部宽口径上下贯通玻璃钢喇叭风筒 + 防异物防护丝网 + 5叶外露高速轴流风机
    const stackRTop = Math.min(cw, cd) * 0.4
    const stackRBot = Math.min(cw, cd) * 0.34
    const stackH = 0.62
    const stackBaseY = tankBase + bodyH
    const stackY = stackBaseY + stackH / 2
    addOpenFanStack(g, {
      rTop: stackRTop,
      rBot: stackRBot,
      h: stackH,
      seg: 26,
      wallColor: 0x94a3b8,
      rimMat: seamMat,
      throatMat: darkMat,
      guardMat: ladderMat,
      x: cx,
      baseY: stackBaseY,
      z: 0
    })

    const fan = new THREE.Group()
    fan.name = `spin_ct_${sanitizeId(node.id)}`
    fan.position.set(cx, stackBaseY + stackH * 0.66, 0)
    addCyl(fan, 0.22, 0.22, 0.16, 14, darkMat, 0, 0, 0)
    addCyl(fan, 0.14, 0.14, 0.04, 14, makeMat(0xe2e8f0, { metalness: 0.7 }), 0, 0.09, 0)
    const bladeLen = stackRTop * 0.64
    for (let b = 0; b < 5; b++) {
      const bp = new THREE.Group()
      bp.rotation.y = (b * Math.PI * 2) / 5
      const blade = addBox(bp, bladeLen, 0.045, 0.22, makeMat(0x38bdf8, { metalness: 0.25, roughness: 0.3 }), bladeLen * 0.56, 0, 0)
      blade.rotation.x = 0.36
      fan.add(bp)
    }
    g.add(fan)
    if (isRunning) {
      spinningParts.push({
        mesh: fan,
        axis: 'y',
        speed: 4.8,
        svgKind: 'fan_blades',
        radius: stackRTop * 0.78,
        bladeColor: '#38bdf8',
        hubColor: '#334155'
      })
    }
    addFloatingLabel(g, node, stackY + 0.65)
  }

  // ==================== 10. 开关阀 / 电动调节阀 (双法兰阀体+阀盖+电动执行器+手轮) ====================
  else if (node.type === 'onoff_valve' || node.type === 'valve') {
    const vColor = isRunning ? 0x22c55e : 0xef4444
    const bodyMat = makeMat(0x475569, { metalness: 0.65, roughness: 0.32 })
    const steelMat = makeMat(0x94a3b8, { metalness: 0.72, roughness: 0.25 })

    // 水平法兰阀体 + 阀颈支架
    addCyl(g, 0.32, 0.32, 1.45, 14, bodyMat, 0, baseTop + 0.56, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.52, 0.52, 0.12, 14, steelMat, -0.68, baseTop + 0.56, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.52, 0.52, 0.12, 14, steelMat, 0.68, baseTop + 0.56, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.22, 0.28, 0.55, 12, steelMat, 0, baseTop + 0.98, 0)

    // 顶部电动执行器本体 + 开关指示灯帽 + 侧手轮
    addBox(g, 0.88, 0.68, 0.74, makeMat(0x1e293b, { metalness: 0.45 }), 0, baseTop + 1.56, 0)
    addCyl(g, 0.24, 0.28, 0.2, 14, makeMat(vColor, { emissive: vColor, emissiveIntensity: 0.8 }), 0, baseTop + 1.98, 0)
    addCyl(g, 0.34, 0.34, 0.06, 14, makeMat(0xdc2626), 0.56, baseTop + 1.56, 0, 0, 0, Math.PI / 2)
    addFloatingLabel(g, node, baseTop + 2.6)
  }

  // ==================== 11. 分/集水器 (卧式钢制集管+封头法兰+鞍形支座+压力温度表+3支路法兰) ====================
  else if (node.type === 'manifold') {
    const spec = getNormalizedDeviceSpec(node)
    const mw = spec?.w || 4.8
    const steelMat = makeMat(0x64748b, { metalness: 0.68, roughness: 0.28 })
    const bandMat = makeMat(accentColor, { emissive: accentColor, emissiveIntensity: 0.26 })
    const darkMat = makeMat(0x334155, { metalness: 0.5 })

    // 鞍式支撑架（宽集管自动 3 支座，常规 2 支座）
    const saddleXs = mw > 4.8 ? [-mw * 0.34, 0, mw * 0.34] : [-mw * 0.3, mw * 0.3]
    for (const sx of saddleXs) {
      addBox(g, 0.24, 0.56, 0.84, darkMat, sx, baseTop + 0.28, 0)
    }

    // 主筒体 + 保温色带 + 左右封头盲板法兰
    addCyl(g, 0.44, 0.44, mw, 20, steelMat, 0, baseTop + 0.9, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.46, 0.46, mw * 0.78, 20, bandMat, 0, baseTop + 0.9, 0, 0, 0, Math.PI / 2)
    for (const side of [-1, 1]) {
      addCyl(g, 0.52, 0.52, 0.1, 20, darkMat, side * (mw / 2 + 0.04), baseTop + 0.9, 0, 0, 0, Math.PI / 2)
    }
    // 与 top-1/2/3 对齐的 3 支路法兰接管
    for (const rx of [-0.288, 0, 0.288]) {
      addFlangePipe(g, 0.13, 0.48, 0.22, steelMat, darkMat, rx * mw, baseTop + 1.5, 0)
    }
    // 压力表与温度表表盘
    addCyl(g, 0.14, 0.14, 0.08, 12, makeMat(0xf8fafc), -mw * 0.15, baseTop + 1.48, 0.28, Math.PI / 2, 0, 0)
    addCyl(g, 0.12, 0.12, 0.08, 12, makeMat(0xfef08a), mw * 0.15, baseTop + 1.48, 0.28, Math.PI / 2, 0, 0)
    addFloatingLabel(g, node, baseTop + 2.2)
  }

  // ==================== 13B. 4P 漏电保护断路器 (DIN导轨+分极白壳+黄色卡扣+深孔螺钉+弧形拨柄) ====================
  else if (node.type === 'rccb') {
    buildModular4PAirBreaker(g, node, baseTop, isRunning, 1.0)
  }

  // ==================== 13C. 10kV 手车式高压真空断路器 (VS1 固封极柱+梅花触头+三栏机构门+波纹管航插+推进底盘车) ====================
  else if (node.type === 'vcb_breaker') {
    const isAlarm = node.props?.status === 'ALARM'
    const steelMat = makeMat(0xcbd5e1, { metalness: 0.78, roughness: 0.24 })
    const chromeMat = makeMat(0xe2e8f0, { metalness: 0.88, roughness: 0.18 })
    const gunmetalMat = makeMat(0x2d3748, { metalness: 0.55, roughness: 0.38 })
    const darkMat = makeMat(0x1e293b, { metalness: 0.45, roughness: 0.45 })
    const faceMat = makeMat(0xe2e8f0, { metalness: 0.24, roughness: 0.34 })
    const seamMat = makeMat(0x64748b, { metalness: 0.4, roughness: 0.5 })
    const epoxyMat = makeMat(0x4e211d, { metalness: 0.15, roughness: 0.34 })
    const brassMat = makeMat(0xf59e0b, { metalness: 0.75, roughness: 0.25 })

    // 1. 底部推进底盘车（两侧槽钢轨道 + 前后横梁 + 四轮 + 丝杠摇进孔 + 双拉手）
    addBox(g, 0.26, 0.30, 2.96, steelMat, -1.78, baseTop + 0.15, 0)
    addBox(g, 0.26, 0.30, 2.96, steelMat, 1.78, baseTop + 0.15, 0)
    addBox(g, 3.84, 0.32, 0.28, steelMat, 0, baseTop + 0.16, 1.36)
    addBox(g, 3.84, 0.24, 0.24, steelMat, 0, baseTop + 0.12, -1.36)
    addBox(g, 3.32, 0.10, 2.48, darkMat, 0, baseTop + 0.10, 0)

    for (const sx of [-1.94, 1.94]) {
      for (const sz of [0.92, -0.30]) {
        addCyl(g, 0.18, 0.18, 0.12, 12, steelMat, sx, baseTop + 0.17, sz, 0, 0, Math.PI / 2)
        addCyl(g, 0.09, 0.09, 0.16, 10, darkMat, sx, baseTop + 0.17, sz, 0, 0, Math.PI / 2)
      }
    }
    // 左右镀铬 U 型推进解锁拉手
    for (const hx of [-1.12, 1.12]) {
      addBox(g, 0.56, 0.05, 0.05, chromeMat, hx, baseTop + 0.18, 1.60)
      addBox(g, 0.05, 0.05, 0.14, chromeMat, hx - 0.26, baseTop + 0.18, 1.54)
      addBox(g, 0.05, 0.05, 0.14, chromeMat, hx + 0.26, baseTop + 0.18, 1.54)
    }
    // 中央丝杠摇进摇出插孔法兰
    addCyl(g, 0.21, 0.21, 0.10, 14, chromeMat, 0, baseTop + 0.18, 1.52, Math.PI / 2, 0, 0)
    addCyl(g, 0.10, 0.10, 0.12, 10, darkMat, 0, baseTop + 0.18, 1.53, Math.PI / 2, 0, 0)

    // 2. 深灰铁壳机构机架、高背板、左右侧板、轴孔、吊钩标识及L形底座耳板
    addBox(g, 3.40, 2.54, 0.12, gunmetalMat, 0, baseTop + 1.56, -0.18)
    addBox(g, 0.14, 2.46, 1.56, gunmetalMat, -1.66, baseTop + 1.52, 0.04)
    addBox(g, 0.14, 2.46, 1.56, gunmetalMat, 1.66, baseTop + 1.52, 0.04)
    addBox(g, 3.32, 2.04, 1.24, gunmetalMat, 0, baseTop + 1.36, 0.14)
    // 顶部后背铭牌与侧壁细节
    addLabelDecal(
      g,
      0.86,
      0.38,
      0xf8fafc,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#f8fafc'
        ctx.fillRect(0, 0, cw, ch)
        ctx.strokeStyle = '#64748b'
        ctx.lineWidth = 4
        ctx.strokeRect(2, 2, cw - 4, ch - 4)
        ctx.fillStyle = '#0f172a'
        ctx.font = 'bold 24px sans-serif'
        ctx.fillText('VS1-12 / 1250A', 12, 38)
        ctx.fillStyle = '#475569'
        ctx.font = '18px monospace'
        ctx.fillText('10kV  31.5kA  50Hz', 12, 72)
      },
      -1.06,
      baseTop + 2.54,
      -0.11
    )
    addCyl(g, 0.20, 0.20, 0.08, 14, chromeMat, -1.75, baseTop + 0.86, 0.28, 0, 0, Math.PI / 2)
    addBox(g, 0.04, 0.22, 0.14, makeMat(0xfacc15), -1.74, baseTop + 1.75, 0.35, false, false)
    addBox(g, 0.38, 0.32, 0.48, steelMat, -1.86, baseTop + 0.56, -0.44)
    addCyl(g, 0.045, 0.045, 0.06, 8, brassMat, -1.94, baseTop + 0.50, -0.34, Math.PI / 2, 0, 0, false)
    addCyl(g, 0.045, 0.045, 0.06, 8, brassMat, -1.94, baseTop + 0.50, -0.54, Math.PI / 2, 0, 0, false)

    // 3. 正面三栏银灰铝合金操动机构面板
    addBox(g, 2.86, 1.94, 0.09, faceMat, 0, baseTop + 1.36, 0.78)
    addBox(g, 0.03, 1.88, 0.03, seamMat, -0.48, baseTop + 1.36, 0.825, false, false)
    addBox(g, 0.03, 1.88, 0.03, seamMat, 0.48, baseTop + 1.36, 0.825, false, false)
    for (let li = 0; li < 4; li++) {
      addBox(g, 2.74, 0.022, 0.02, seamMat, 0, baseTop + 2.08 + li * 0.06, 0.83, false, false)
    }

    // 左栏：分合闸指示 + 黄色储能窗 + 计数器 + 正确朝上高压警示三角
    const stateCol = isAlarm ? 0xef4444 : isRunning ? 0xdc2626 : 0x16a34a
    addBox(g, 0.36, 0.24, 0.04, darkMat, -0.96, baseTop + 1.86, 0.82)
    addLabelDecal(
      g,
      0.28,
      0.16,
      stateCol,
      (ctx, cw, ch) => {
        ctx.fillStyle = isAlarm ? '#ef4444' : isRunning ? '#dc2626' : '#16a34a'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#ffffff'
        ctx.font = 'bold 74px sans-serif'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(isRunning ? '合 I' : '分 O', cw / 2, ch / 2 + 2)
      },
      -0.96,
      baseTop + 1.86,
      0.848
    )
    addBox(g, 0.36, 0.22, 0.04, darkMat, -0.96, baseTop + 1.50, 0.82)
    addLabelDecal(
      g,
      0.28,
      0.15,
      node.props?.springCharged !== false ? 0xfacc15 : 0x94a3b8,
      (ctx, cw, ch) => {
        ctx.fillStyle = node.props?.springCharged !== false ? '#facc15' : '#94a3b8'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#0f172a'
        ctx.font = 'bold 58px sans-serif'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(node.props?.springCharged !== false ? '已储能' : '未储能', cw / 2, ch / 2 + 2)
      },
      -0.96,
      baseTop + 1.50,
      0.848
    )
    addBox(g, 0.36, 0.16, 0.04, darkMat, -0.96, baseTop + 1.18, 0.82)
    addLabelDecal(
      g,
      0.30,
      0.12,
      0x0f172a,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#09111e'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#e2e8f0'
        ctx.font = 'bold 62px monospace'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(String(node.props?.operations ?? 128).padStart(5, '0'), cw / 2, ch / 2 + 2)
      },
      -0.96,
      baseTop + 1.18,
      0.848
    )
    addCyl(g, 0.15, 0.15, 0.04, 3, makeMat(0xdc2626), -0.96, baseTop + 0.68, 0.83, -Math.PI / 2, 0, 0, false)
    addCyl(g, 0.095, 0.095, 0.045, 3, makeMat(0xfef08a), -0.96, baseTop + 0.675, 0.835, -Math.PI / 2, 0, 0, false)

    // 中栏：绿色合闸按钮 + 红色分闸按钮 + 铭牌技术参数板
    addBox(g, 0.26, 0.24, 0.07, makeMat(0x16a34a), -0.21, baseTop + 1.86, 0.84)
    addLabelDecal(
      g,
      0.22,
      0.20,
      0x16a34a,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#16a34a'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#ffffff'
        ctx.font = 'bold 120px sans-serif'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText('I', cw / 2, ch / 2 + 6)
      },
      -0.21,
      baseTop + 1.86,
      0.878
    )
    addBox(g, 0.26, 0.24, 0.07, makeMat(0xdc2626), 0.21, baseTop + 1.86, 0.84)
    addLabelDecal(
      g,
      0.22,
      0.20,
      0xdc2626,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#dc2626'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#ffffff'
        ctx.font = 'bold 120px sans-serif'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText('O', cw / 2, ch / 2 + 6)
      },
      0.21,
      baseTop + 1.86,
      0.878
    )
    addLabelDecal(
      g,
      0.74,
      0.66,
      0xe2e8f0,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#e2e8f0'
        ctx.fillRect(0, 0, cw, ch)
        ctx.strokeStyle = '#94a3b8'
        ctx.lineWidth = 4
        ctx.strokeRect(2, 2, cw - 4, ch - 4)
        ctx.fillStyle = '#0f172a'
        ctx.font = 'bold 28px sans-serif'
        ctx.fillText('VS1(ZN63A)-12', 14, 38)
        ctx.fillStyle = '#334155'
        ctx.font = '20px monospace'
        ctx.fillText(`Ue: ${node.props?.voltage || '10kV'}`, 14, 76)
        ctx.fillText(`Ie: ${node.props?.ratedCurrent ?? 1250} A`, 14, 108)
        ctx.fillText('Isc: 31.5 kA', 14, 140)
        ctx.fillText(node.props?.truckPosition === 'TEST' ? 'POS: TEST' : 'POS: WORK', 14, 174)
      },
      0,
      baseTop + 0.96,
      0.832
    )

    // 右栏：深槽与手动储能手柄
    addBox(g, 0.22, 1.06, 0.08, makeMat(0x09111e), 0.96, baseTop + 1.14, 0.81)
    addBox(g, 0.12, 0.78, 0.14, darkMat, 0.96, baseTop + 1.14, 0.85)

    // 4. 顶部柔性波纹管与倾斜重载二次航空插头
    const hoseCurve = new THREE.CatmullRomCurve3([
      new THREE.Vector3(-0.56, baseTop + 2.38, 0.28),
      new THREE.Vector3(-0.34, baseTop + 2.82, 0.28),
      new THREE.Vector3(0.20, baseTop + 2.90, 0.28),
      new THREE.Vector3(0.68, baseTop + 2.70, 0.28)
    ])
    const hoseMesh = new THREE.Mesh(
      new THREE.TubeGeometry(hoseCurve, 16, 0.10, 10, false),
      makeMat(0x1e293b, { roughness: 0.7 })
    )
    hoseMesh.castShadow = true
    g.add(hoseMesh)
    const upAxis = new THREE.Vector3(0, 1, 0)
    const ribMat = makeMat(0x0f172a, { roughness: 0.6 })
    for (let ri = 1; ri <= 11; ri++) {
      const t = ri / 12
      const pt = hoseCurve.getPointAt(t)
      const tan = hoseCurve.getTangentAt(t).normalize()
      const rib = new THREE.Mesh(new THREE.CylinderGeometry(0.125, 0.125, 0.035, 10), ribMat)
      rib.position.copy(pt)
      rib.quaternion.setFromUnitVectors(upAxis, tan)
      g.add(rib)
    }
    const plugGrp = new THREE.Group()
    plugGrp.position.set(1.06, baseTop + 2.66, 0.28)
    plugGrp.rotation.z = -0.22
    addBox(plugGrp, 0.76, 0.34, 0.36, makeMat(0x475569, { metalness: 0.45, roughness: 0.38 }), 0, 0, 0)
    addBox(plugGrp, 0.42, 0.24, 0.42, makeMat(0x64748b, { metalness: 0.55 }), 0.12, -0.04, 0)
    g.add(plugGrp)

    // 5. 后侧三相环氧树脂固封极柱 + 上下绝缘臂 + 8瓣梅花触头
    for (const px of [-1.04, 0, 1.04]) {
      // 主固封极柱筒身与防污闪伞裙
      addCyl(g, 0.29, 0.29, 2.26, 16, epoxyMat, px, baseTop + 1.48, -0.76)
      addCyl(g, 0.32, 0.32, 0.10, 16, epoxyMat, px, baseTop + 2.54, -0.76)
      addCyl(g, 0.33, 0.33, 0.07, 16, epoxyMat, px, baseTop + 1.56, -0.76)
      addBox(g, 0.54, 0.32, 0.54, gunmetalMat, px, baseTop + 0.40, -0.76)

      // 上下水平导电臂与梅花触头
      for (const armY of [baseTop + 2.12, baseTop + 0.96]) {
        addCyl(g, 0.17, 0.22, 0.86, 14, epoxyMat, px, armY, -1.18, Math.PI / 2, 0, 0)
        addCyl(g, 0.21, 0.21, 0.06, 14, epoxyMat, px, armY, -1.38, Math.PI / 2, 0, 0)
        // 中心镀银导电杆 + 2 道弹簧抱箍 + 8 片放射状梅花触指
        addCyl(g, 0.11, 0.11, 0.24, 12, chromeMat, px, armY, -1.68, Math.PI / 2, 0, 0)
        addCyl(g, 0.165, 0.165, 0.032, 12, makeMat(0x475569, { metalness: 0.7 }), px, armY, -1.64, Math.PI / 2, 0, 0)
        addCyl(g, 0.165, 0.165, 0.032, 12, makeMat(0x475569, { metalness: 0.7 }), px, armY, -1.74, Math.PI / 2, 0, 0)
        for (let fi = 0; fi < 8; fi++) {
          const ang = (fi * Math.PI) / 4
          addBox(
            g,
            0.042,
            0.042,
            0.22,
            chromeMat,
            px + Math.cos(ang) * 0.138,
            armY + Math.sin(ang) * 0.138,
            -1.69,
            false,
            false
          )
        }
      }
    }

    addFloatingLabel(g, node, baseTop + 3.65)
  }

  // ==================== 14. 水平/垂直主母线（复用 10kV 中置式成套高压开关柜列 3D 建模） ====================
  else if (node.type === 'busbar' || node.type === 'busbar_v') {
    buildHvSwitchgearLineup(g, node, baseTop, isRunning)
  }

  // ==================== 15. 园区智慧办公大楼与洁净研发厂房群 (现代玻璃幕墙塔楼 + 悬挑门厅 + 空中连廊 + 真锯齿天窗厂房) ====================
  else if (node.type === 'building_load') {
    const spec = getNormalizedDeviceSpec(node)
    const bSpan = spec?.w || 6.1
    const bDepth = spec?.d || 4.1
    const stoneMat = makeMat(0x475569, { metalness: 0.2, roughness: 0.72 })
    const facadeMat = makeMat(0xf1f5f9, { metalness: 0.14, roughness: 0.36 })
    const wingMat = makeMat(0xe2e8f0, { metalness: 0.22, roughness: 0.42 })
    const mullionMat = makeMat(0x1e293b, { metalness: 0.48, roughness: 0.38 })
    const roofDeckMat = makeMat(0x64748b, { metalness: 0.25, roughness: 0.65 })
    const glassMat = makeMat(0x0284c7, {
      metalness: 0.72,
      roughness: 0.12,
      emissive: 0x0369a1,
      emissiveIntensity: th.isDark ? 0.58 : 0.2
    })
    const lobbyGlassMat = makeMat(0x38bdf8, {
      metalness: 0.55,
      roughness: 0.14,
      emissive: 0x0ea5e9,
      emissiveIntensity: isRunning ? 0.42 : 0.12
    })
    const warmWindowMat = makeMat(0xfef3c7, {
      metalness: 0.2,
      roughness: 0.25,
      emissive: 0xfde047,
      emissiveIntensity: isRunning ? 0.42 : 0.05
    })
    const greenMat = makeMat(0x16a34a, { metalness: 0.05, roughness: 0.85 })
    const pvMat = makeMat(0x0f2d5c, { metalness: 0.58, roughness: 0.14 })

    // 1. 园区建筑石材台基、大门入口台阶与两侧绿化花坛
    addBox(g, bSpan * 0.96, 0.14, bDepth * 0.9, stoneMat, 0, baseTop + 0.07, 0)
    const podiumTop = baseTop + 0.14

    // 2. 1# 现代化四层玻璃幕墙研发办公主楼（白色外框柱+连续玻璃幕墙+金属竖梃+层间铝板腰线）
    const w1 = bSpan * 0.45
    const h1 = 3.85
    const d1 = bDepth * 0.62
    const x1 = -bSpan * 0.21

    // 绿化花池与主楼入口踏步
    addBox(g, w1 * 0.64, 0.08, 0.42, facadeMat, x1, podiumTop + 0.04, d1 / 2 + 0.2)
    for (const side of [-1, 1]) {
      addBox(g, 0.68, 0.12, 0.28, stoneMat, x1 + side * (w1 * 0.36), podiumTop + 0.06, d1 / 2 + 0.22)
      addBox(g, 0.58, 0.14, 0.2, greenMat, x1 + side * (w1 * 0.36), podiumTop + 0.15, d1 / 2 + 0.22)
    }

    // 主楼内缩连续深蓝低辐射玻璃幕墙核体
    addBox(g, w1 - 0.12, h1 - 0.1, d1 - 0.12, glassMat, x1, podiumTop + h1 / 2, 0)
    // 四个转角白色实体结构柱（包裹幕墙角部，彻底避免“色带乱贴”）
    for (const sx of [-1, 1]) {
      for (const sz of [-1, 1]) {
        addBox(g, 0.26, h1, 0.26, facadeMat, x1 + sx * (w1 / 2 - 0.11), podiumTop + h1 / 2, sz * (d1 / 2 - 0.11))
      }
    }
    // 首层挑高基座与 2~4 层白色铝板层间水平腰线、顶部女儿墙压顶
    addBox(g, w1 - 0.02, 0.26, d1 - 0.02, facadeMat, x1, podiumTop + 0.13, 0)
    for (const ly of [0.96, 1.88, 2.8, 3.74]) {
      addBox(g, w1 - 0.02, ly === 3.74 ? 0.24 : 0.2, d1 - 0.02, facadeMat, x1, podiumTop + ly, 0)
      addBox(g, w1 - 0.06, 0.05, d1 - 0.06, mullionMat, x1, podiumTop + ly - 0.11, 0, false)
    }
    // 前后与左右立面精细金属幕墙竖梃网格
    for (const mf of [-0.3, -0.1, 0.1, 0.3]) {
      for (const zSide of [-1, 1]) {
        addBox(g, 0.045, h1 - 0.24, 0.05, mullionMat, x1 + mf * w1, podiumTop + h1 / 2, zSide * (d1 / 2 - 0.045), false)
      }
    }
    for (const ms of [-0.22, 0.22]) {
      for (const xSide of [-1, 1]) {
        addBox(g, 0.05, h1 - 0.24, 0.045, mullionMat, x1 + xSide * (w1 / 2 - 0.045), podiumTop + h1 / 2, ms * d1, false)
      }
    }
    // 错落有致的暖光照明办公窗格点缀（体现真实在营办公楼层次）
    for (const [wxOff, wyOff] of [
      [-0.2, 2.34],
      [0.2, 1.42],
      [0.0, 3.26],
      [-0.2, 1.42]
    ]) {
      addBox(g, w1 * 0.16, 0.48, 0.03, warmWindowMat, x1 + wxOff * w1, podiumTop + wyOff, d1 / 2 - 0.052, false)
    }

    // 首层大堂透明玻璃门厅 + 悬挑入口白色铝塑雨棚 + 钢拉杆 + 建筑门头招牌
    addBox(g, w1 * 0.44, 0.78, 0.08, lobbyGlassMat, x1, podiumTop + 0.48, d1 / 2 - 0.03, false)
    addBox(g, 0.04, 0.78, 0.1, mullionMat, x1, podiumTop + 0.48, d1 / 2 - 0.02, false)
    const canopyZ = d1 / 2 + 0.24
    addBox(g, w1 * 0.64, 0.09, 0.5, facadeMat, x1, podiumTop + 0.94, canopyZ)
    addBox(g, w1 * 0.66, 0.035, 0.52, mullionMat, x1, podiumTop + 0.99, canopyZ, false)
    for (const rx of [-0.24, 0.24]) {
      addCyl(g, 0.018, 0.018, 0.46, 8, mullionMat, x1 + rx * w1, podiumTop + 1.15, d1 / 2 + 0.16, -0.7, 0, 0, false)
    }
    addLabelDecal(
      g,
      w1 * 0.56,
      0.16,
      0x1e293b,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#0f172a'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#38bdf8'
        ctx.font = 'bold 30px "Microsoft YaHei", sans-serif'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText('OFFICE · 智慧办公中心', cw / 2, ch / 2 + 1)
      },
      x1,
      podiumTop + 0.96,
      canopyZ + 0.265
    )

    // 办公主楼屋顶平台：防滑屋面 + VRF 空调机房间 + 屋顶分布式微光伏顶棚 + 通信信号标杆
    addBox(g, w1 - 0.34, 0.06, d1 - 0.34, roofDeckMat, x1, podiumTop + h1 + 0.02, 0, false)
    addBox(g, w1 * 0.38, 0.42, d1 * 0.34, facadeMat, x1 - w1 * 0.18, podiumTop + h1 + 0.24, -d1 * 0.12)
    addLouvers(g, 3, w1 * 0.3, 0.04, 0.04, podiumTop + h1 + 0.14, 0.1, x1 - w1 * 0.18, -d1 * 0.12 + d1 * 0.18, mullionMat, 'z')
    const roofPv = addBox(g, w1 * 0.44, 0.05, d1 * 0.42, pvMat, x1 + w1 * 0.2, podiumTop + h1 + 0.22, 0.08)
    roofPv.rotation.x = 0.24
    addCyl(g, 0.025, 0.035, 0.72, 8, mullionMat, x1 - w1 * 0.26, podiumTop + h1 + 0.72, -d1 * 0.16)
    addCyl(g, 0.055, 0.055, 0.08, 10, makeMat(statusHex, { emissive: statusHex, emissiveIntensity: 0.95 }), x1 - w1 * 0.26, podiumTop + h1 + 1.08, -d1 * 0.16)

    // 3. 二层空中全透明玻璃连廊（物理衔接主办公楼与右侧研发车间）
    const x2 = bSpan * 0.25
    const w2 = bSpan * 0.38
    const h2 = 2.22
    const d2 = bDepth * 0.56
    const leftEdge1 = x1 + w1 / 2
    const rightEdge2 = x2 - w2 / 2
    const bridgeLen = Math.max(0.32, rightEdge2 - leftEdge1 + 0.12)
    const bridgeCx = (leftEdge1 + rightEdge2) / 2
    addBox(g, bridgeLen, 0.68, d2 * 0.44, lobbyGlassMat, bridgeCx, podiumTop + 1.48, -0.04)
    addBox(g, bridgeLen + 0.04, 0.1, d2 * 0.48, facadeMat, bridgeCx, podiumTop + 1.86, -0.04)
    addBox(g, bridgeLen + 0.04, 0.1, d2 * 0.48, mullionMat, bridgeCx, podiumTop + 1.1, -0.04)

    // 4. 2# 数字化研发车间 / 配套产线翼楼（真实三跨锯齿形采光天窗屋面 + 高窗 + 卷帘大门 + 侧机电接口箱）
    addBox(g, w2, h2, d2, wingMat, x2, podiumTop + h2 / 2, 0.04)
    addBox(g, w2 + 0.04, 0.22, d2 + 0.04, mullionMat, x2, podiumTop + 0.11, 0.04)
    // 三跨锯齿天窗屋面（倾斜白板+竖向/斜向蓝色采光天窗）
    const sawCount = 3
    const bayW = w2 / sawCount
    for (let s = 0; s < sawCount; s++) {
      const bx = x2 - w2 / 2 + bayW * (s + 0.5)
      const sawRoof = addBox(g, bayW * 0.92, 0.09, d2 + 0.08, facadeMat, bx, podiumTop + h2 + 0.22, 0.04)
      sawRoof.rotation.z = 0.28
      addBox(g, 0.06, 0.38, d2 - 0.04, glassMat, bx + bayW * 0.42, podiumTop + h2 + 0.19, 0.04)
    }
    // 车间横向高窗带与竖向窗框分割
    addBox(g, w2 * 0.84, 0.44, 0.05, glassMat, x2, podiumTop + 1.62, 0.04 + d2 / 2 + 0.012, false)
    for (const vx of [-0.28, 0, 0.28]) {
      addBox(g, 0.045, 0.46, 0.06, mullionMat, x2 + vx * w2, podiumTop + 1.62, 0.04 + d2 / 2 + 0.015, false)
    }
    // 物流电动卷帘门（带橙色警示防撞柱与安全门眉）+ 右侧能源机电计量接驳箱
    addBox(g, w2 * 0.46, 1.06, 0.06, mullionMat, x2 - w2 * 0.14, podiumTop + 0.58, 0.04 + d2 / 2 + 0.015)
    for (const gy of [0.32, 0.54, 0.76, 0.96]) {
      addBox(g, w2 * 0.42, 0.03, 0.075, roofDeckMat, x2 - w2 * 0.14, podiumTop + gy, 0.04 + d2 / 2 + 0.02, false)
    }
    addBox(g, w2 * 0.2, 0.86, 0.05, lobbyGlassMat, x2 + w2 * 0.28, podiumTop + 0.52, 0.04 + d2 / 2 + 0.015, false)
    for (const bx of [-w2 * 0.4, w2 * 0.12]) {
      addCyl(g, 0.045, 0.045, 0.52, 8, makeMat(0xf59e0b), x2 + bx, podiumTop + 0.26, 0.04 + d2 / 2 + 0.14)
    }
    // 右外墙机电接入终端箱（供电与冷热水管线接驳点）
    addBox(g, 0.18, 0.72, 0.56, stoneMat, x2 + w2 / 2 + 0.08, podiumTop + 0.52, 0.04)
    addFlangePipe(g, 0.08, 0.24, 0.14, makeMat(0xe11d48), mullionMat, x2 + w2 / 2 + 0.2, podiumTop + 0.68, -0.1, 0, -Math.PI / 2)
    addFlangePipe(g, 0.08, 0.24, 0.14, makeMat(0x0284c7), mullionMat, x2 + w2 / 2 + 0.2, podiumTop + 0.36, 0.12, 0, -Math.PI / 2)

    addFloatingLabel(g, node, baseTop + h1 + 1.35)
  }

  // ==================== 16. 10kV 外部市政电网铁塔 (四柱桁架+交叉斜腹杆+双横担+绝缘子串) ====================
  else if (node.type === 'grid_source') {
    const steelMat = makeMat(0x64748b, { metalness: 0.72, roughness: 0.3 })
    const concreteMat = makeMat(0x94a3b8, { roughness: 0.85 })
    const insMat = makeMat(0x0ea5e9, { metalness: 0.3, roughness: 0.2 })
    const towerScale = 1.7
    const towerSub = new THREE.Group()
    towerSub.position.set(0, baseTop, 0)
    towerSub.scale.setScalar(towerScale)
    g.add(towerSub)

    // 4个独立塔腿混凝土基础 + 斜拉塔身角钢
    for (const sx of [-1, 1]) {
      for (const sz of [-1, 1]) {
        addBox(towerSub, 0.32, 0.24, 0.32, concreteMat, sx * 0.64, 0.12, sz * 0.64)
        const leg = addCyl(towerSub, 0.055, 0.095, 3.85, 8, steelMat, sx * 0.42, 2.05, sz * 0.42)
        leg.rotation.z = sx * 0.13
        leg.rotation.x = -sz * 0.13
      }
    }

    // 三道水平钢横圈与交叉斜撑，构成真实桁架轮廓
    for (const ty of [1.2, 2.2, 3.15]) {
      const hw = ty === 1.2 ? 0.92 : ty === 2.2 ? 0.68 : 0.46
      addBox(towerSub, hw, 0.07, hw, steelMat, 0, ty, 0)
    }

    // 上下双层输电横担 + 3相悬挂瓷瓶绝缘子串
    for (const armCfg of [
      { y: 2.55, w: 2.5, xs: [-1.05, 1.05] },
      { y: 3.45, w: 1.9, xs: [-0.82, 0.82] }
    ]) {
      addBox(towerSub, armCfg.w, 0.11, 0.14, steelMat, 0, armCfg.y, 0)
      for (const ix of armCfg.xs) {
        for (let k = 0; k < 3; k++) {
          addCyl(towerSub, 0.09, 0.09, 0.06, 10, insMat, ix, armCfg.y - 0.12 - k * 0.1, 0)
        }
      }
    }
    // 塔顶避雷线针 + 状态带电标
    addCyl(towerSub, 0.02, 0.06, 0.68, 8, steelMat, 0, 4.18, 0)
    addCyl(towerSub, 0.14, 0.14, 0.12, 10, makeMat(0x38bdf8, { emissive: 0x38bdf8, emissiveIntensity: 0.95 }), 0, 3.85, 0)
    addFloatingLabel(g, node, baseTop + 4.8 * towerScale)
  }

  // ==================== 17. 板式换热器 (前后碳钢压紧板+不锈钢波纹换热板片组+四法兰接口) ====================
  else if (node.type === 'heat_exchanger') {
    const spec = getNormalizedDeviceSpec(node)
    const hw = spec?.w || 3.1
    const plateMat = makeMat(0xea580c, { metalness: 0.4, roughness: 0.38 })
    const packMat = makeMat(0xdbe2ea, { metalness: 0.78, roughness: 0.22 })
    const steelMat = makeMat(0x475569, { metalness: 0.68, roughness: 0.3 })
    const hotPipe = makeMat(0xe11d48, { metalness: 0.35 })
    const coldPipe = makeMat(0x0284c7, { metalness: 0.35 })

    addBox(g, hw, 0.16, 1.35, steelMat, 0, baseTop + 0.08, 0)
    addBox(g, 0.22, 1.85, 1.15, plateMat, -hw * 0.34, baseTop + 1.08, 0)
    addBox(g, 0.22, 1.85, 1.15, plateMat, hw * 0.34, baseTop + 1.08, 0)
    addFinBank(g, 10, 0.045, 1.65, 1.02, hw * 0.52, 'x', packMat, 0, baseTop + 1.08, 0)
    // 上下导杆及拉紧螺杆
    addCyl(g, 0.055, 0.055, hw * 0.94, 8, steelMat, 0, baseTop + 2.02, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.045, 0.045, hw * 0.94, 8, steelMat, 0, baseTop + 0.42, 0.46, 0, 0, Math.PI / 2)
    addCyl(g, 0.045, 0.045, hw * 0.94, 8, steelMat, 0, baseTop + 0.42, -0.46, 0, 0, Math.PI / 2)
    // 一次侧（左）+ 二次侧（右）四法兰进出接口
    addFlangePipe(g, 0.11, 0.36, 0.19, hotPipe, steelMat, -hw * 0.48, baseTop + 1.65, 0.26, 0, Math.PI / 2)
    addFlangePipe(g, 0.11, 0.36, 0.19, coldPipe, steelMat, -hw * 0.48, baseTop + 0.65, 0.26, 0, Math.PI / 2)
    addFlangePipe(g, 0.11, 0.36, 0.19, hotPipe, steelMat, hw * 0.48, baseTop + 1.65, -0.26, 0, -Math.PI / 2)
    addFlangePipe(g, 0.11, 0.36, 0.19, coldPipe, steelMat, hw * 0.48, baseTop + 0.65, -0.26, 0, -Math.PI / 2)
    addFloatingLabel(g, node, baseTop + 2.65)
  }

  // ==================== 18. KPI卡片/仪表盘/趋势图/顶部文字在 3D 地面不生成遮挡块 ====================
  else if (['text_label', 'header_banner', 'data_card', 'gauge_meter', 'trend_chart'].includes(node.type)) {
    return g
  }

  // ==================== 18A. 组串式光伏并网逆变器 (String Inverter，平铺放倒展示正面HMI) ====================
  else if (node.type === 'string_inverter') {
    const running = isRunning
    const isAlarm = node.props?.status === 'ALARM'
    const shellMat = makeMat(0xf1f5f9, { metalness: 0.16, roughness: 0.36 })
    const rimMat = makeMat(0xcbd5e1, { metalness: 0.35, roughness: 0.4 })
    const darkMat = makeMat(0x1e293b, { metalness: 0.4, roughness: 0.48 })
    const chromeMat = makeMat(0xe2e8f0, { metalness: 0.82, roughness: 0.2 })
    const screwMat = makeMat(0x475569, { metalness: 0.75, roughness: 0.25 })
    const heatsinkMat = makeMat(0x334155, { metalness: 0.62, roughness: 0.42 })
    const glandMat = makeMat(0x0f172a, { metalness: 0.12, roughness: 0.52 })

    const sub = new THREE.Group()
    g.add(sub)

    // 背部挂架导轨与横梁（放倒后平贴在底座表面）
    for (const sx of [-0.62, 0.62]) {
      addBox(sub, 0.08, 2.05, 0.1, darkMat, sx, 1.32, -0.26)
    }
    addBox(sub, 1.38, 0.08, 0.08, darkMat, 0, 0.72, -0.24)
    addBox(sub, 1.38, 0.08, 0.08, darkMat, 0, 2.05, -0.24)

    // 背部铝合金散热翅片组
    addFinBank(sub, 14, 0.035, 1.84, 0.14, 1.46, 'x', heatsinkMat, 0, 1.35, -0.2)

    // 珍珠白压铸主体外壳与暗色中框
    addBox(sub, 1.6, 1.98, 0.28, darkMat, 0, 1.35, -0.02)
    addBox(sub, 1.64, 2.0, 0.24, shellMat, 0, 1.35, 0.04)
    addBox(sub, 1.66, 0.06, 0.22, rimMat, 0, 2.34, 0.04)

    // 正面 12 颗外圈紧固螺钉
    for (const sx of [-0.56, 0, 0.56]) {
      addCyl(sub, 0.022, 0.022, 0.02, 10, screwMat, sx, 2.28, 0.165, Math.PI / 2, 0, 0)
      addCyl(sub, 0.022, 0.022, 0.02, 10, screwMat, sx, 0.42, 0.165, Math.PI / 2, 0, 0)
    }
    for (const sy of [0.68, 1.15, 1.62, 2.08]) {
      addCyl(sub, 0.022, 0.022, 0.02, 10, screwMat, -0.74, sy, 0.165, Math.PI / 2, 0, 0)
      addCyl(sub, 0.022, 0.022, 0.02, 10, screwMat, 0.74, sy, 0.165, Math.PI / 2, 0, 0)
    }

    // 两侧不锈钢 U 型拉手
    for (const side of [-1, 1]) {
      const hx = side * 0.91
      addCyl(sub, 0.022, 0.022, 0.34, 10, chromeMat, hx, 1.48, 0.04)
      addCyl(sub, 0.018, 0.018, 0.11, 8, chromeMat, side * 0.85, 1.63, 0.04, 0, 0, Math.PI / 2)
      addCyl(sub, 0.018, 0.018, 0.11, 8, chromeMat, side * 0.85, 1.33, 0.04, 0, 0, Math.PI / 2)
    }

    // 左侧下部直流隔离开关旋钮
    addBox(sub, 0.1, 0.18, 0.14, darkMat, -0.86, 0.82, 0.02)
    addCyl(sub, 0.06, 0.06, 0.06, 12, glandMat, -0.92, 0.82, 0.02, 0, 0, Math.PI / 2)

    // 中央深灰跑道形 HMI 面板骨架 + 贴图
    addBox(sub, 0.44, 0.32, 0.04, darkMat, 0, 1.48, 0.175)
    addCyl(sub, 0.16, 0.16, 0.04, 18, darkMat, -0.22, 1.48, 0.175, Math.PI / 2, 0, 0)
    addCyl(sub, 0.16, 0.16, 0.04, 18, darkMat, 0.22, 1.48, 0.175, Math.PI / 2, 0, 0)
    addLabelDecal(sub, 0.72, 0.3, 0x334155, (ctx, cw, ch) => {
      ctx.fillStyle = '#f1f5f9'
      ctx.fillRect(0, 0, cw, ch)
      const r = (ch - 8) / 2
      ctx.fillStyle = '#363b42'
      ctx.beginPath()
      ctx.arc(4 + r, ch / 2, r, Math.PI / 2, -Math.PI / 2)
      ctx.arc(cw - 4 - r, ch / 2, r, -Math.PI / 2, Math.PI / 2)
      ctx.closePath()
      ctx.fill()
      // 左侧 4 颗状态指示灯
      const leds = [running ? '#22c55e' : '#64748b', running ? '#22c55e' : '#64748b', '#22c55e', isAlarm ? '#ef4444' : '#64748b']
      leds.forEach((col, i) => {
        ctx.fillStyle = col
        ctx.beginPath()
        ctx.arc(cw * 0.16, ch * (0.28 + i * 0.15), ch * 0.036, 0, Math.PI * 2)
        ctx.fill()
      })
      // 中央 LCD 显示屏
      ctx.fillStyle = running ? '#0f172a' : '#1e293b'
      ctx.fillRect(cw * 0.34, ch * 0.2, cw * 0.34, ch * 0.6)
      ctx.strokeStyle = '#64748b'
      ctx.lineWidth = 3
      ctx.strokeRect(cw * 0.34, ch * 0.2, cw * 0.34, ch * 0.6)
      ctx.fillStyle = isAlarm ? '#f87171' : running ? '#38bdf8' : '#94a3b8'
      ctx.font = '700 22px Consolas, sans-serif'
      ctx.textAlign = 'center'
      ctx.textBaseline = 'middle'
      ctx.fillText(node.props?.activePower !== undefined ? `${node.props.activePower}kW` : 'ON', cw * 0.51, ch * 0.5)
      // 右侧菱形 4 按键
      ctx.strokeStyle = '#cbd5e1'
      ctx.lineWidth = 2.5
      for (const [bx, by] of [[0.82, 0.32], [0.82, 0.68], [0.75, 0.5], [0.89, 0.5]]) {
        ctx.beginPath()
        ctx.arc(cw * bx, ch * by, ch * 0.068, 0, Math.PI * 2)
        ctx.stroke()
      }
    }, 0, 1.48, 0.205)

    // 下端 MC4 PV 直流插头 / COM 通信座 / AC 防水格兰头
    for (const px of [-0.54, -0.45, -0.36]) {
      addCyl(sub, 0.026, 0.022, 0.14, 10, glandMat, px, 0.28, 0.04)
    }
    addCyl(sub, 0.048, 0.044, 0.22, 12, glandMat, -0.22, 0.24, 0.05)
    addBox(sub, 0.22, 0.16, 0.12, darkMat, 0.0, 0.27, 0.04)
    addCyl(sub, 0.042, 0.046, 0.28, 12, glandMat, 0.24, 0.21, 0.05)
    for (const gx of [0.43, 0.61]) {
      addCyl(sub, 0.062, 0.062, 0.36, 14, glandMat, gx, 0.17, 0.05)
      addCyl(sub, 0.076, 0.076, 0.08, 14, darkMat, gx, 0.04, 0.05)
    }

    layGroupFlatOnBase(sub, baseTop, -0.31, 1.185, 1.0)
    addFloatingLabel(g, node, baseTop + 0.85)
  }

  // ==================== 18C. 2.5D/3D 堆叠式模块化储能电池塔 (stacked_battery) ====================

  // ==================== 18C. 撬装式变流储能一体舱 (BESS Skid: PCS + 储能集装箱) ====================
  else if (node.type === 'bess_skid') {
    const skidMat = makeMat(0x334155, { metalness: 0.65, roughness: 0.42 })
    const bodyMat = makeMat(0xf8fafc, { metalness: 0.16, roughness: 0.36 })
    const frameMat = makeMat(0x475569, { metalness: 0.48, roughness: 0.45 })
    const steelMat = makeMat(0xcbd5e1, { metalness: 0.78, roughness: 0.24 })
    const hoodMat = makeMat(0x1e293b, { metalness: 0.45, roughness: 0.46 })

    // 共用重型钢制撬装大底座
    addBox(g, 5.8, 0.22, 2.35, skidMat, 0, baseTop + 0.11, 0)
    const deckTop = baseTop + 0.22

    // 左侧两台户外 PCS 储能变流控制柜（珍珠白门板 + 炭黑顶部排风框 + 前控制指示）
    for (const px of [-2.22, -1.24]) {
      addBox(g, 0.86, 1.98, 1.65, bodyMat, px, deckTop + 0.99, 0)
      addBox(g, 0.9, 0.34, 1.69, frameMat, px, deckTop + 2.02, 0)
      addLouvers(g, 3, 0.72, 0.04, 0.05, deckTop + 1.92, 0.09, px, 0.85, hoodMat, 'z')
      // 前门控制按钮与急停贴图
      addLabelDecal(g, 0.76, 0.52, 0xf1f5f9, (ctx, cw, ch) => {
        ctx.fillStyle = '#f8fafc'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#1d4ed8'
        ctx.beginPath()
        ctx.arc(cw * 0.22, ch * 0.26, 12, 0, Math.PI * 2)
        ctx.fill()
        const leds = [isRunning ? '#22c55e' : '#64748b', '#eab308', '#ef4444']
        leds.forEach((col, i) => {
          ctx.fillStyle = col
          ctx.beginPath()
          ctx.arc(cw * (0.3 + i * 0.16), ch * 0.54, 7, 0, Math.PI * 2)
          ctx.fill()
        })
        ctx.fillStyle = '#1e293b'
        ctx.beginPath()
        ctx.arc(cw * 0.35, ch * 0.78, 10, 0, Math.PI * 2)
        ctx.fill()
        ctx.fillStyle = '#facc15'
        ctx.beginPath()
        ctx.arc(cw * 0.62, ch * 0.78, 14, 0, Math.PI * 2)
        ctx.fill()
        ctx.fillStyle = '#dc2626'
        ctx.beginPath()
        ctx.arc(cw * 0.62, ch * 0.78, 8, 0, Math.PI * 2)
        ctx.fill()
      }, px, deckTop + 1.4, 0.835)
    }

    // PCS 侧面/前挂式 2 台机柜热管理空调（含上下进排风与圆形扇轮）
    for (const ax of [-1.42, -0.96]) {
      addBox(g, 0.34, 1.38, 0.26, bodyMat, ax, deckTop + 1.05, 0.94)
      addBox(g, 0.26, 0.24, 0.04, frameMat, ax, deckTop + 1.12, 1.08)
      addCyl(g, 0.12, 0.12, 0.05, 16, hoodMat, ax, deckTop + 0.66, 1.08, Math.PI / 2, 0, 0)
    }

    // 中部过渡波纹墙 + 顶部空调冷机风道箱
    addBox(g, 0.5, 2.1, 1.95, steelMat, -0.58, deckTop + 1.05, -0.05)
    addBox(g, 0.75, 0.42, 1.45, bodyMat, -0.52, deckTop + 1.92, 0.1)

    // 右侧 ISO 标准集装箱电池储能舱（4扇百叶对开门 + 垂直锁杆 + 顶角件）
    addBox(g, 3.25, 2.34, 2.1, bodyMat, 1.15, deckTop + 1.17, 0)
    addBox(g, 3.3, 0.12, 2.15, frameMat, 1.15, deckTop + 2.36, 0)
    for (const dx of [-0.12, 0.72, 1.56, 2.4]) {
      addBox(g, 0.74, 2.1, 0.04, makeMat(0xf1f5f9), dx, deckTop + 1.14, 1.06)
      addCyl(g, 0.024, 0.024, 2.04, 8, steelMat, dx + 0.26, deckTop + 1.14, 1.1)
      addLouvers(g, 4, 0.52, 0.04, 0.05, deckTop + 0.45, 0.11, dx, 1.08, frameMat, 'z')
      addLouvers(g, 4, 0.52, 0.04, 0.05, deckTop + 1.12, 0.11, dx, 1.08, frameMat, 'z')
    }
    addLabelDecal(g, 0.48, 0.22, 0xf8fafc, (ctx, cw, ch) => {
      ctx.fillStyle = '#f8fafc'
      ctx.fillRect(0, 0, cw, ch)
      ctx.fillStyle = '#1d4ed8'
      ctx.beginPath()
      ctx.arc(cw * 0.25, ch * 0.5, ch * 0.36, 0, Math.PI * 2)
      ctx.fill()
      ctx.fillStyle = '#0f172a'
      ctx.font = '700 22px sans-serif'
      ctx.textAlign = 'left'
      ctx.textBaseline = 'middle'
      ctx.fillText('BESS', cw * 0.45, ch * 0.5)
    }, -0.12, deckTop + 1.95, 1.09)

    addFloatingLabel(g, node, deckTop + 2.85)
  }

  // ==================== 18D. 油浸式电力变压器 (Oil-Immersed Power Transformer) ====================
  else if (node.type === 'oil_transformer') {
    buildOilImmersedTransformer(g, node, baseTop, isRunning)
  }

  // ==================== 18E. 堆叠式模块化储能电池塔 (stacked_battery) ====================
  else if (node.type === 'stacked_battery') {
    const bw = 1.96
    const bd = 0.66
    // 采用珍珠微银冷色调代替纯白(0xffffff)，避免在白色 studio 光照下高光过曝融成白块
    const shellBody = makeMat(0xeef2f6, { roughness: 0.34, metalness: 0.12 })
    const facePlate = makeMat(0xf5f8fb, { roughness: 0.28, metalness: 0.08 })
    const sideChamfer = makeMat(0xd5dde7, { roughness: 0.4, metalness: 0.18 })
    const seamDark = makeMat(0x475569, { roughness: 0.5, metalness: 0.42 })
    const padMat = makeMat(0x1e293b, { roughness: 0.55, metalness: 0.48 })
    const boltMat = makeMat(0x64748b, { roughness: 0.35, metalness: 0.72 })
    const plugNeg = makeMat(0x0f172a, { roughness: 0.4, metalness: 0.28 })
    const plugPos = makeMat(0xea580c, { roughness: 0.34, metalness: 0.2 })

    // 底部防震橡胶钢垫板，与白色混凝土基础台清晰分层
    addBox(g, bw + 0.18, 0.045, bd + 0.18, padMat, 0, baseTop + 0.0225, 0)
    const towerBaseY = baseTop + 0.045

    // 桥拱镂空底座：左右支脚 + 后缩深灰散热内腔 + 顶部横梁（前后通透真拱孔）
    const archH = 0.28
    const legW = 0.36
    addBox(g, legW, 0.19, bd, shellBody, -bw / 2 + legW / 2, towerBaseY + 0.095, 0)
    addBox(g, legW, 0.19, bd, shellBody, bw / 2 - legW / 2, towerBaseY + 0.095, 0)
    // 拱顶底层内缩暗色散热门条
    addBox(g, bw - legW * 2, 0.15, bd * 0.45, padMat, 0, towerBaseY + 0.115, -bd * 0.24)
    for (let k = -3; k <= 3; k++) {
      addBox(g, 0.025, 0.13, bd * 0.42, boltMat, k * 0.14, towerBaseY + 0.115, -bd * 0.12, false)
    }
    // 底座上方连续过渡颈梁（与上方模块 front 平面精确齐平）
    addBox(g, bw, 0.1, bd, sideChamfer, 0, towerBaseY + archH - 0.05, 0)
    addBox(g, bw - 0.08, 0.095, bd * 0.14, facePlate, 0, towerBaseY + archH - 0.05, bd * 0.45)

    // 堆叠电池模组层（含真实内收暗色阴影卡缝、双色壳体侧倒角与右侧沉孔螺钉）
    const modules = Math.max(2, Math.min(5, Number(node.props?.modules || 3)))
    const modH = 0.62
    let curY = towerBaseY + archH
    for (let i = 0; i < modules; i++) {
      // 模块分隔深灰卡缝垫圈
      addBox(g, bw - 0.04, 0.024, bd - 0.03, seamDark, 0, curY + 0.012, 0)
      // 侧银骨架与微微突出的珍珠白前面板（形成丰富光影倒角）
      addBox(g, bw, modH - 0.024, bd, sideChamfer, 0, curY + modH / 2 + 0.012, 0)
      addBox(g, bw - 0.08, modH - 0.036, bd * 0.14, facePlate, 0, curY + modH / 2 + 0.012, bd * 0.45)
      // 右侧面上下2颗沉孔螺钉
      for (const sy of [curY + 0.1, curY + modH - 0.08]) {
        addCyl(g, 0.02, 0.02, 0.02, 10, boltMat, bw / 2 + 0.004, sy, bd * 0.34, 0, 0, Math.PI / 2, false)
        addCyl(g, 0.02, 0.02, 0.02, 10, boltMat, bw * 0.44, sy, bd * 0.52, Math.PI / 2, 0, 0, false)
      }
      curY += modH
    }
    // 背部铝制墙贴挂轨
    addBox(g, 0.14, curY - towerBaseY + 0.36, 0.06, boltMat, -bw * 0.28, (towerBaseY + curY + 0.36) / 2, -bd / 2 - 0.03)
    addBox(g, 0.14, curY - towerBaseY + 0.36, 0.06, boltMat, bw * 0.28, (towerBaseY + curY + 0.36) / 2, -bd / 2 - 0.03)

    // 顶部 BMS 主控机头（含左上红标、居中玻璃 OLED、右上凹陷双色 90° HV DC 快插端子仓）
    const bmsH = 0.56
    addBox(g, bw - 0.04, 0.024, bd - 0.03, seamDark, 0, curY + 0.012, 0)
    // 左侧/中央完整箱体 + 右上凹腔上沿封顶板 + 底座底沿衬板
    addBox(g, bw * 0.78, bmsH - 0.024, bd, sideChamfer, -bw * 0.11, curY + bmsH / 2 + 0.012, 0)
    addBox(g, bw * 0.74, bmsH - 0.036, bd * 0.14, facePlate, -bw * 0.11, curY + bmsH / 2 + 0.012, bd * 0.45)
    addBox(g, bw * 0.22, 0.06, bd, sideChamfer, bw * 0.39, curY + bmsH - 0.03, 0)
    addBox(g, bw * 0.22, 0.045, bd, sideChamfer, bw * 0.39, curY + 0.0225, 0)
    // 右侧深色内凹接口舱背板与侧盲板
    addBox(g, bw * 0.21, bmsH - 0.09, bd * 0.68, padMat, bw * 0.37, curY + bmsH * 0.48, -bd * 0.12)

    // 右上黑色负极(-) 与 右下橙红色正极(+) 90° 直角 HV DC 快插 + COM 接口
    addBox(g, 0.12, 0.09, 0.11, plugNeg, bw * 0.41, curY + bmsH * 0.68, bd * 0.12)
    addCyl(g, 0.045, 0.04, 0.16, 12, plugNeg, bw * 0.42, curY + bmsH * 0.52, bd * 0.14)
    addCyl(g, 0.03, 0.03, 0.05, 10, boltMat, bw * 0.48, curY + bmsH * 0.68, 0.0, 0, 0, Math.PI / 2)
    addBox(g, 0.14, 0.11, 0.13, plugPos, bw * 0.44, curY + bmsH * 0.36, bd * 0.18)
    addCyl(g, 0.052, 0.044, 0.22, 12, plugPos, bw * 0.46, curY + bmsH * 0.14, bd * 0.2)

    // BMS 左上角红色品牌徽标贴图（精确贴齐 facePlate 前面）
    addLabelDecal(
      g,
      0.34,
      0.1,
      0xdc2626,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#f5f8fb'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#dc2626'
        ctx.fillRect(cw * 0.06, ch * 0.18, cw * 0.72, ch * 0.34)
        ctx.fillStyle = '#ef4444'
        ctx.fillRect(cw * 0.06, ch * 0.62, cw * 0.46, ch * 0.2)
      },
      -bw * 0.33,
      curY + bmsH * 0.78,
      bd * 0.52 + 0.005,
      256
    )

    // 前置镶边黑色玻璃 OLED 环形 SOC 显示屏（512px 高清绘制 + 整数 0x0f172a）
    addBox(g, 0.68, 0.34, 0.035, seamDark, -bw * 0.1, curY + bmsH * 0.46, bd * 0.52 + 0.01)
    const socVal = Math.max(0, Math.min(100, Math.round(Number(node.props?.soc ?? 100))))
    addLabelDecal(
      g,
      0.64,
      0.3,
      0x0f172a,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#0f172a'
        ctx.fillRect(0, 0, cw, ch)
        for (let d = 0; d < 4; d++) {
          ctx.fillStyle = d === 3 && !isRunning ? '#64748b' : '#38bdf8'
          ctx.beginPath()
          ctx.arc(cw * 0.16, ch * (0.28 + d * 0.15), ch * 0.035, 0, Math.PI * 2)
          ctx.fill()
        }
        const cx = cw * 0.5
        const cy = ch * 0.5
        const r = Math.min(cw, ch) * 0.34
        ctx.beginPath()
        ctx.arc(cx, cy, r, 0, Math.PI * 2)
        ctx.strokeStyle = '#1e293b'
        ctx.lineWidth = Math.max(10, ch * 0.075)
        ctx.stroke()
        ctx.beginPath()
        ctx.arc(cx, cy, r, -Math.PI / 2, -Math.PI / 2 + (Math.PI * 2 * socVal) / 100)
        ctx.strokeStyle = isRunning ? '#38bdf8' : '#f59e0b'
        ctx.lineWidth = Math.max(10, ch * 0.075)
        ctx.lineCap = 'round'
        ctx.stroke()
        ctx.fillStyle = '#f8fafc'
        ctx.font = `bold ${Math.round(ch * 0.25)}px Arial, sans-serif`
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(`${socVal}%`, cx, cy)
        for (let d = 0; d < 3; d++) {
          ctx.fillStyle = d === 1 ? '#38bdf8' : '#94a3b8'
          ctx.beginPath()
          ctx.arc(cw * 0.84, ch * (0.3 + d * 0.2), ch * 0.035, 0, Math.PI * 2)
          ctx.fill()
        }
      },
      -bw * 0.1,
      curY + bmsH * 0.46,
      bd * 0.52 + 0.031,
      512
    )

    addFloatingLabel(g, node, curY + bmsH + 0.46)
  }

  // ==================== 18F. 10kV 中置式成套高压开关柜列 (hv_switchgear) ====================
  else if (node.type === 'hv_switchgear') {
    buildHvSwitchgearLineup(g, node, baseTop, isRunning)
  }

  // ==================== 18G. 工商业液冷储能一体柜 (ci_ess_cabinet，支持开关门+内部Pack点击) ====================
  else if (node.type === 'ci_ess_cabinet') {
    const cw = 2.04
    const cd = 1.24
    const ch = 2.52
    const baseDark = makeMat(0x111827, { roughness: 0.46, metalness: 0.56 })
    const wallMat = makeMat(0xdce4ee, { roughness: 0.34, metalness: 0.18 })
    const caveMat = makeMat(0x0b1220, { roughness: 0.65, metalness: 0.2 })
    const doorMat = makeMat(0xf4f7fb, { roughness: 0.28, metalness: 0.12 })
    const handleMat = makeMat(0x0f172a, { roughness: 0.35, metalness: 0.58 })
    const bevelMat = makeMat(0xc5d0de, { roughness: 0.38, metalness: 0.25 })

    // 底部黑色重型槽钢底座 + 中空深腔外壳（顶棚+左右墙+后背墙）
    addBox(g, cw + 0.08, 0.14, cd + 0.08, baseDark, 0, baseTop + 0.07, 0)
    const bodyBase = baseTop + 0.14
    const innerH = ch - 0.16
    addBox(g, cw - 0.12, 0.05, cd - 0.1, caveMat, 0, bodyBase + 0.025, 0)
    addBox(g, cw, 0.1, cd, bevelMat, 0, bodyBase + ch - 0.05, 0)
    addBox(g, cw - 0.12, innerH, 0.08, wallMat, 0, bodyBase + innerH / 2, -cd / 2 + 0.04)
    addBox(g, 0.08, innerH, cd, wallMat, -cw / 2 + 0.04, bodyBase + innerH / 2, 0)
    addBox(g, 0.08, innerH, cd, wallMat, cw / 2 - 0.04, bodyBase + innerH / 2, 0)
    addBox(g, cw - 0.16, innerH - 0.04, 0.03, caveMat, 0, bodyBase + innerH / 2, -cd / 2 + 0.095, false)

    // 柜内实景装机：上方 5 层可点击液冷 LFP Pack 簇 + 底部工业 PCS 变流单元
    const pcsH = 0.54
    addBox(g, cw - 0.26, pcsH, cd - 0.24, makeMat(0x334155, { metalness: 0.45 }), 0, bodyBase + 0.06 + pcsH / 2, -0.02)
    addBox(g, 0.52, 0.2, 0.02, makeMat(0x0ea5e9, { emissive: 0x0284c7, emissiveIntensity: 0.65 }), -0.36, bodyBase + 0.34, cd / 2 - 0.12, false)
    addBatteryRackUnit(g, node, 1, {
      cx: 0,
      baseY: bodyBase + pcsH + 0.08,
      cz: -0.02,
      w: cw - 0.22,
      h: innerH - pcsH - 0.12,
      d: cd - 0.22,
      packCount: Math.max(4, Math.min(6, Number(node.props?.modules || 5))),
      isRunning,
      showManifolds: true
    })

    // 贯穿正中的黑色竖向隔柱（梯形绿光状态灯带 + 红色急停按钮）
    const splitX = 0.28
    addBox(g, 0.11, innerH - 0.02, 0.06, handleMat, splitX, bodyBase + innerH / 2, cd / 2 + 0.005)
    const litCount = Math.ceil((Math.max(0, Math.min(100, Number(node.props?.soc ?? 88))) / 100) * 7)
    for (let li = 0; li < 7; li++) {
      const col = isRunning && li < litCount ? 0x22c55e : 0x334155
      addBox(g, 0.055, 0.032, 0.02, makeMat(col, { emissive: col, emissiveIntensity: li < litCount && isRunning ? 0.7 : 0 }), splitX, bodyBase + innerH - 0.24 - li * 0.07, cd / 2 + 0.04, false)
    }
    addCyl(g, 0.04, 0.04, 0.04, 14, makeMat(0xfacc15), splitX, bodyBase + innerH * 0.54, cd / 2 + 0.035, Math.PI / 2, 0, 0, false)
    addCyl(g, 0.03, 0.032, 0.055, 14, makeMat(0xdc2626), splitX, bodyBase + innerH * 0.54, cd / 2 + 0.05, Math.PI / 2, 0, 0, false)

    // 左宽门（左侧铰链外摆）+ 右窄门（右侧铰链外摆）
    const leftW = cw / 2 + splitX - 0.06
    const rightW = cw / 2 - splitX - 0.06
    addHingedDoor(g, node, 'ciL', {
      hingeX: -cw / 2 + 0.02,
      doorY: bodyBase + innerH / 2,
      hingeZ: cd / 2 + 0.01,
      openAngle: -Math.PI * 0.65,
      hingeYOffsets: [innerH * 0.34, 0, -innerH * 0.34],
      makeDoorContent: (pv) => {
        addBox(pv, leftW, innerH - 0.04, 0.045, doorMat, leftW / 2, 0, 0)
        addBox(pv, 0.055, 0.24, 0.04, handleMat, leftW - 0.1, -innerH * 0.1, 0.032, false)
        addLabelDecal(
          pv,
          0.16,
          0.72,
          0xdc2626,
          (ctx, dw, dh) => {
            ctx.fillStyle = '#cbd5e1'
            ctx.fillRect(0, 0, dw, dh * 0.26)
            ctx.fillStyle = '#dc2626'
            ctx.fillRect(0, dh * 0.28, dw, dh * 0.72)
          },
          0.11,
          innerH * 0.3,
          0.026,
          256
        )
      }
    })
    addHingedDoor(g, node, 'ciR', {
      hingeX: cw / 2 - 0.02,
      doorY: bodyBase + innerH / 2,
      hingeZ: cd / 2 + 0.01,
      openAngle: Math.PI * 0.65,
      hingeYOffsets: [innerH * 0.34, 0, -innerH * 0.34],
      makeDoorContent: (pv) => {
        addBox(pv, rightW, innerH - 0.04, 0.045, doorMat, -rightW / 2, 0, 0)
        addBox(pv, 0.055, 0.24, 0.04, handleMat, -rightW + 0.1, -innerH * 0.1, 0.032, false)
        addLabelDecal(
          pv,
          rightW * 0.72,
          innerH * 0.88,
          0xe2e8f0,
          (ctx, dw, dh) => {
            ctx.fillStyle = '#f4f7fb'
            ctx.fillRect(0, 0, dw, dh)
            ctx.fillStyle = '#334155'
            for (let b = 0; b < 3; b++) {
              const y0 = dh * (0.04 + b * 0.31)
              for (let r = 0; r < 14; r++) {
                for (let c = 0; c < 6; c++) {
                  ctx.fillRect(dw * (0.08 + c * 0.145 + (r % 2) * 0.04), y0 + r * (dh * 0.019), dw * 0.1, dh * 0.01)
                }
              }
            }
          },
          -rightW / 2 + 0.05,
          0,
          0.026,
          512
        )
      }
    })

    // 右侧壁高压闪电警示标贴图
    const sideWarn = addLabelDecal(
      g,
      0.24,
      0.22,
      0xfacc15,
      (ctx, dw, dh) => {
        ctx.fillStyle = '#dce4ee'
        ctx.fillRect(0, 0, dw, dh)
        ctx.fillStyle = '#facc15'
        ctx.strokeStyle = '#0f172a'
        ctx.lineWidth = 8
        ctx.beginPath()
        ctx.moveTo(dw * 0.5, dh * 0.1)
        ctx.lineTo(dw * 0.88, dh * 0.88)
        ctx.lineTo(dw * 0.12, dh * 0.88)
        ctx.closePath()
        ctx.fill()
        ctx.stroke()
      },
      cw / 2 + 0.008,
      bodyBase + 0.62,
      cd * 0.15,
      256
    )
    sideWarn.rotation.y = Math.PI / 2

    addFloatingLabel(g, node, bodyBase + ch + 0.44)
  }

  // ==================== 18H. 6门全液冷集装箱储能舱 (liquid_bess_container，可开关6门+内6簇点击) ====================
  else if (node.type === 'liquid_bess_container') {
    const cw = Math.max(5.6, nw * 0.8)
    const ch = 2.52
    const cd = 2.24
    const { boxBase, innerH, frameDark } = addIsoContainerShell(g, cw, ch, cd, baseTop)
    const doorMat = makeMat(0xf4f7fb, { roughness: 0.28, metalness: 0.1 })
    const ventMat = makeMat(0x94a3b8, { roughness: 0.35, metalness: 0.45 })
    const slatMat = makeMat(0x475569, { roughness: 0.42, metalness: 0.5 })

    // 最左端满高液冷散热风墙（含真实凹框百叶栅格）
    const louverW = cw * 0.095
    const louverX = -cw / 2 + louverW / 2 + 0.08
    addBox(g, louverW, innerH - 0.08, 0.06, makeMat(0xdbe2ea), louverX, boxBase + innerH / 2, cd / 2 - 0.02)
    addLouvers(g, 16, louverW * 0.82, 0.04, 0.04, boxBase + 0.18, (innerH - 0.36) / 15, louverX, cd / 2 + 0.02, slatMat, 'z')

    // 内部 6 簇独立精密液冷电池架 + 6 扇可平滑旋转外开的仓门
    const baySpan = (cw - louverW - 0.24) / 6
    const startBayX = -cw / 2 + louverW + 0.16
    const packsPerRack = Math.max(6, Math.min(8, Number(node.props?.modules || 8)))
    for (let i = 0; i < 6; i++) {
      const bx = startBayX + baySpan * (i + 0.5)
      addBatteryRackUnit(g, node, i + 1, {
        cx: bx,
        baseY: boxBase + 0.06,
        cz: -0.06,
        w: baySpan - 0.08,
        h: innerH - 0.14,
        d: cd - 0.34,
        packCount: packsPerRack,
        isRunning,
        showManifolds: true
      })

      const dw = baySpan - 0.04
      const dh = innerH - 0.08
      addHingedDoor(g, node, `lc_${i}`, {
        hingeX: bx - dw / 2,
        doorY: boxBase + innerH / 2,
        hingeZ: cd / 2 + 0.01,
        openAngle: -Math.PI * 0.58,
        hingeYOffsets: [dh * 0.36, 0, -dh * 0.36],
        makeDoorContent: (pv) => {
          addBox(pv, dw, dh, 0.045, doorMat, dw / 2, 0, 0)
          addCyl(pv, 0.11, 0.11, 0.035, 14, ventMat, dw * 0.54, dh * 0.22, 0.032, Math.PI / 2, 0, 0, false)
          addBox(pv, 0.04, 0.18, 0.035, frameDark, dw * 0.14, -dh * 0.06, 0.034, false)
          addLabelDecal(
            pv,
            dw * 0.92,
            dh * 0.92,
            0xf4f7fb,
            (ctx, cw2, ch2) => {
              ctx.fillStyle = '#f4f7fb'
              ctx.fillRect(0, 0, cw2, ch2)
              ctx.fillStyle = '#cbd5e1'
              ctx.fillRect(0, 0, cw2 * 0.14, ch2 * 0.12)
              ctx.fillStyle = '#dc2626'
              ctx.fillRect(0, ch2 * 0.13, cw2 * 0.14, ch2 * 0.28)
              if (i === 0) {
                ctx.fillStyle = '#ffffff'
                ctx.strokeStyle = '#94a3b8'
                ctx.lineWidth = 4
                ctx.fillRect(cw2 * 0.25, ch2 * 0.05, cw2 * 0.28, ch2 * 0.11)
                ctx.strokeRect(cw2 * 0.25, ch2 * 0.05, cw2 * 0.28, ch2 * 0.11)
                ctx.fillRect(cw2 * 0.58, ch2 * 0.05, cw2 * 0.28, ch2 * 0.11)
                ctx.strokeRect(cw2 * 0.58, ch2 * 0.05, cw2 * 0.28, ch2 * 0.11)
              }
              ctx.fillStyle = '#facc15'
              ctx.strokeStyle = '#0f172a'
              ctx.lineWidth = 4
              ctx.beginPath()
              ctx.moveTo(cw2 * 0.52, ch2 * 0.84)
              ctx.lineTo(cw2 * 0.68, ch2 * 0.93)
              ctx.lineTo(cw2 * 0.36, ch2 * 0.93)
              ctx.closePath()
              ctx.fill()
              ctx.stroke()
            },
            dw / 2,
            0,
            0.027,
            256
          )
        }
      })
    }

    addFloatingLabel(g, node, boxBase + ch + 0.48)
  }

  // ==================== 18I. 门挂空调式储能集装箱 (ac_bess_container，可开4门+外挂风扇旋转) ====================
  else if (node.type === 'ac_bess_container') {
    const cw = Math.max(5.5, nw * 0.8)
    const ch = 2.52
    const cd = 2.24
    const { boxBase, innerH, frameDark, ribMat } = addIsoContainerShell(g, cw, ch, cd, baseTop, { cornerWhite: true })
    const doorMat = makeMat(0xf4f7fb, { roughness: 0.28, metalness: 0.1 })
    const gasketDark = makeMat(0x1e293b, { roughness: 0.6, metalness: 0.15 })
    const acBodyMat = makeMat(0xf8fafc, { roughness: 0.28, metalness: 0.12 })
    const acDark = makeMat(0x1e293b, { roughness: 0.45, metalness: 0.4 })
    const acRotorBlade = makeMat(0x94a3b8, { roughness: 0.35, metalness: 0.7 })

    // 最左控制舱门（集成仪表窗+发光青色触摸 HMI 屏）
    const ctrlW = cw * 0.18
    const pairW = (cw - ctrlW - 0.32) / 4
    const ctrlX = -cw / 2 + ctrlW / 2 + 0.12
    const doorH = innerH - 0.08
    addHingedDoor(g, node, 'ac_ctrl', {
      hingeX: ctrlX - ctrlW / 2,
      doorY: boxBase + innerH / 2,
      hingeZ: cd / 2 + 0.01,
      openAngle: -Math.PI * 0.56,
      hingeYOffsets: [doorH * 0.36, 0, -doorH * 0.36],
      makeDoorContent: (pv) => {
        addBox(pv, ctrlW, doorH, 0.045, gasketDark, ctrlW / 2, 0, 0)
        addBox(pv, ctrlW - 0.07, doorH - 0.07, 0.04, doorMat, ctrlW / 2, 0, 0.018)
        addBox(pv, ctrlW * 0.46, 0.28, 0.04, acBodyMat, ctrlW / 2, doorH * 0.24, 0.048)
        addBox(pv, ctrlW * 0.42, 0.2, 0.035, frameDark, ctrlW / 2, 0, 0.046)
        addBox(pv, ctrlW * 0.34, 0.13, 0.015, makeMat(0x0ea5e9, { emissive: 0x0284c7, emissiveIntensity: 0.75 }), ctrlW / 2, 0, 0.064, false)
      }
    })

    // 舱内 4 排标准可点击液冷/风冷电池簇 + 4 扇真双开集装箱门（其中2扇随门外摆的立式空调含运转扇叶）
    const packsPerRack = Math.max(6, Math.min(8, Number(node.props?.modules || 8)))
    for (let i = 0; i < 4; i++) {
      const dx = -cw / 2 + ctrlW + 0.22 + pairW * (i + 0.5)
      addBatteryRackUnit(g, node, i + 1, {
        cx: dx,
        baseY: boxBase + 0.06,
        cz: -0.06,
        w: pairW - 0.08,
        h: innerH - 0.14,
        d: cd - 0.34,
        packCount: packsPerRack,
        isRunning,
        showManifolds: false
      })

      const isLeftLeaf = i % 2 === 0
      const dw = pairW - 0.04
      addHingedDoor(g, node, `ac_${i}`, {
        hingeX: isLeftLeaf ? dx - dw / 2 : dx + dw / 2,
        doorY: boxBase + innerH / 2,
        hingeZ: cd / 2 + 0.01,
        openAngle: isLeftLeaf ? -Math.PI * 0.56 : Math.PI * 0.56,
        hingeYOffsets: [doorH * 0.36, 0, -doorH * 0.36],
        makeDoorContent: (pv) => {
          const lx = isLeftLeaf ? dw / 2 : -dw / 2
          addBox(pv, dw, doorH, 0.045, gasketDark, lx, 0, 0)
          addBox(pv, dw - 0.07, doorH - 0.07, 0.04, doorMat, lx, 0, 0.018)
          // 垂直锁杆与镀铬把手
          const rodOff = isLeftLeaf ? dw * 0.36 : -dw * 0.36
          addCyl(pv, 0.02, 0.02, doorH - 0.06, 8, ribMat, lx + rodOff, 0, 0.055)
          addBox(pv, 0.14, 0.035, 0.035, frameDark, lx + rodOff - (isLeftLeaf ? 0.05 : -0.05), -doorH * 0.34, 0.058, false)

          // 外挂工业空调机组（安装在2个右门扇上，开门时随门联动摆开）
          if (i === 1 || i === 3) {
            const acW = dw * 0.72
            const acH = doorH * 0.68
            const acY = doorH * 0.06
            const acZ = 0.2
            addBox(pv, acW, acH, 0.32, acBodyMat, lx, acY, acZ)
            addBox(pv, acW * 0.78, acH * 0.36, 0.04, acDark, lx, acY + acH * 0.14, acZ + 0.165)
            addLouvers(pv, 6, acW * 0.7, 0.03, 0.025, acY + acH * 0.02, (acH * 0.3) / 5, lx, acZ + 0.185, makeMat(0xcbd5e1), 'z')
            // 下方深腔排风扇环与转动叶轮
            const fanY = acY - acH * 0.27
            addCyl(pv, acW * 0.26, acW * 0.26, 0.04, 16, acDark, lx, fanY, acZ + 0.165, Math.PI / 2, 0, 0)
            const rotor = new THREE.Group()
            rotor.position.set(lx, fanY, acZ + 0.19)
            rotor.name = `ac_fan_${sanitizeId(node.id)}_${i}`
            for (const ang of [0, Math.PI / 2]) {
              const b = addBox(rotor, acW * 0.42, 0.045, 0.018, acRotorBlade, 0, 0, 0, false)
              b.rotation.z = ang
            }
            addCyl(rotor, 0.04, 0.04, 0.025, 10, frameDark, 0, 0, 0.005, Math.PI / 2, 0, 0, false)
            pv.add(rotor)
            if (isRunning) {
              spinningParts.push({ mesh: rotor, axis: 'z', speed: 5.5, svgKind: 'fan_blades', radius: acW * 0.23, bladeColor: '#cbd5e1', hubColor: '#334155' })
            }
          }
        }
      })
    }

    addFloatingLabel(g, node, boxBase + ch + 0.48)
  }

  // ==================== 18J. 开放视窗多簇储能电池方舱 (bess_rack_container，默认开门展露6簇真三维机架+可关双门) ====================
  else if (node.type === 'bess_rack_container') {
    const cw = Math.max(5.5, nw * 0.8)
    const ch = 2.52
    const cd = 2.2
    const { boxBase, innerH, frameDark, wallMat } = addIsoContainerShell(g, cw, ch, cd, baseTop, { cornerWhite: true, wallColor: 0xe6ecf4 })
    const rimMat = makeMat(0xf1f5f9, { roughness: 0.3, metalness: 0.14 })
    const packMat = makeMat(0xf4f7fb, { roughness: 0.3, metalness: 0.14 })
    const glassDoorFrame = makeMat(0xe2e8f0, { roughness: 0.32, metalness: 0.28 })
    const glassPaneMat = makeMat(0xbae6fd, { roughness: 0.14, metalness: 0.15, transparent: true, opacity: 0.34 })

    // 右侧独立高压电气隔室（「非气勿入」标牌 + 大急停 + 双白控制箱）
    const ctrlW = cw * 0.135
    const ctrlX = cw / 2 - ctrlW / 2 - 0.04
    addBox(g, ctrlW, innerH - 0.04, cd - 0.08, rimMat, ctrlX, boxBase + innerH / 2, 0)
    addBox(g, ctrlW * 0.62, 0.44, 0.12, packMat, ctrlX, boxBase + innerH * 0.42, cd / 2 - 0.01)
    addCyl(g, 0.055, 0.055, 0.06, 14, makeMat(0xdc2626), ctrlX + 0.05, boxBase + innerH * 0.72, cd / 2 - 0.01, Math.PI / 2, 0, 0)
    addLabelDecal(
      g,
      ctrlW * 0.74,
      0.16,
      0xdc2626,
      (ctx, dw, dh) => {
        ctx.fillStyle = '#dc2626'
        ctx.fillRect(0, 0, dw, dh)
        ctx.fillStyle = '#ffffff'
        ctx.font = `bold ${Math.round(dh * 0.56)}px "Microsoft YaHei", sans-serif`
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText('非气勿入', dw / 2, dh / 2)
      },
      ctrlX,
      boxBase + innerH * 0.82,
      cd / 2 + 0.008,
      256
    )

    // 开放内凹多簇安装区（真实深槽嵌入式 6 列电池簇+底部汇流控制箱）
    const openW = cw - ctrlW - 0.32
    const openX = -cw / 2 + 0.16 + openW / 2
    const clusters = Math.max(4, Math.min(8, Number(node.props?.clusters || 6)))
    const packsPerRack = Math.max(6, Math.min(8, Number(node.props?.modules || 8)))
    const colW = openW / clusters
    for (let i = 0; i < clusters; i++) {
      const rx = openX - openW / 2 + colW * (i + 0.5)
      addBatteryRackUnit(g, node, i + 1, {
        cx: rx,
        baseY: boxBase + 0.06,
        cz: -0.08,
        w: colW - 0.06,
        h: innerH - 0.14,
        d: cd - 0.34,
        packCount: packsPerRack,
        isRunning,
        showManifolds: false,
        withCombinerBottom: true
      })
    }

    // 前置可开关透明安全防护双开门（默认开门摆向两侧，关门时合上透视安全门）
    const doorHalfW = openW / 2 - 0.02
    const bayLeftEdge = openX - openW / 2
    const bayRightEdge = openX + openW / 2
    const doorH = innerH - 0.06
    for (const side of ['L', 'R']) {
      const isLeft = side === 'L'
      addHingedDoor(g, node, `br_${side}`, {
        hingeX: isLeft ? bayLeftEdge : bayRightEdge,
        doorY: boxBase + innerH / 2,
        hingeZ: cd / 2 + 0.02,
        openAngle: isLeft ? -Math.PI * 0.66 : Math.PI * 0.66,
        hingeYOffsets: [doorH * 0.38, 0, -doorH * 0.38],
        makeDoorContent: (pv) => {
          const cx = isLeft ? doorHalfW / 2 : -doorHalfW / 2
          // 金属门四周边框+中央钢化安全视窗
          addBox(pv, doorHalfW, 0.12, 0.04, glassDoorFrame, cx, doorH / 2 - 0.06, 0)
          addBox(pv, doorHalfW, 0.14, 0.04, glassDoorFrame, cx, -doorH / 2 + 0.07, 0)
          addBox(pv, 0.1, doorH, 0.04, glassDoorFrame, isLeft ? 0.05 : -0.05, 0, 0)
          addBox(pv, 0.1, doorH, 0.04, glassDoorFrame, isLeft ? doorHalfW - 0.05 : -doorHalfW + 0.05, 0, 0)
          addBox(pv, doorHalfW - 0.2, doorH - 0.26, 0.015, glassPaneMat, cx, -0.01, 0, false, false)
          addBox(pv, 0.04, 0.22, 0.035, frameDark, isLeft ? doorHalfW - 0.08 : -doorHalfW + 0.08, -0.06, 0.03, false)
        }
      })
    }

    addFloatingLabel(g, node, boxBase + ch + 0.46)
  }

  // ==================== 18K. 单簇液冷储能电池架 (battery_rack，高精细机架+可开关通风玻璃门+点击任意Pack) ====================
  else if (node.type === 'battery_rack') {
    const rw = 1.72
    const rd = 1.06
    const rh = 2.66
    const frameMat = makeMat(0xdce4ee, { roughness: 0.34, metalness: 0.18 })
    const sideMat = makeMat(0xcbd5e1, { roughness: 0.38, metalness: 0.22 })
    const innerDark = makeMat(0x0f172a, { roughness: 0.55, metalness: 0.35 })
    const footMat = makeMat(0x94a3b8, { roughness: 0.38, metalness: 0.65 })
    const padDark = makeMat(0x1e293b, { roughness: 0.52, metalness: 0.4 })
    const glassMat = makeMat(0x93c5fd, { roughness: 0.14, metalness: 0.18, transparent: true, opacity: 0.3 })

    // 底部防震黑垫板 + 四角螺栓地脚支架
    addBox(g, rw + 0.12, 0.04, rd + 0.12, padDark, 0, baseTop + 0.02, 0)
    const rackFloor = baseTop + 0.04
    for (const fx of [-rw / 2 + 0.09, rw / 2 - 0.09]) {
      for (const fz of [-rd / 2 + 0.09, rd / 2 - 0.09]) {
        addBox(g, 0.16, 0.12, 0.16, footMat, fx, rackFloor + 0.06, fz)
      }
    }

    // 机架外框（左/右/顶/深腔后背壁）
    const bodyBase = rackFloor + 0.12
    const bodyH = rh - 0.12
    addBox(g, 0.07, bodyH, rd, sideMat, -rw / 2 + 0.035, bodyBase + bodyH / 2, 0)
    addBox(g, 0.07, bodyH, rd, sideMat, rw / 2 - 0.035, bodyBase + bodyH / 2, 0)
    addBox(g, rw, 0.07, rd, frameMat, 0, bodyBase + bodyH - 0.035, 0)
    addBox(g, rw - 0.14, bodyH - 0.07, 0.06, innerDark, 0, bodyBase + (bodyH - 0.07) / 2, -rd / 2 + 0.03)

    // 内部 8 层全精度液冷 Pack 单元+左侧红黑直流总排+右侧蓝橙液冷集分管路
    addBatteryRackUnit(g, node, 1, {
      cx: 0,
      baseY: bodyBase + 0.03,
      cz: -0.02,
      w: rw - 0.16,
      h: bodyH - 0.1,
      d: rd - 0.18,
      packCount: Math.max(4, Math.min(10, Number(node.props?.modules || 8))),
      isRunning,
      showManifolds: true
    })

    // 前置可动画铰链钢框钢化玻璃/百叶门（默认开门摆于左侧铰链，关门合上机架正面）
    const doorW = rw - 0.04
    const doorH = bodyH - 0.06
    addHingedDoor(g, node, 'rack_front', {
      hingeX: -rw / 2 + 0.02,
      doorY: bodyBase + bodyH / 2,
      hingeZ: rd / 2 + 0.015,
      openAngle: -Math.PI * 0.68,
      hingeYOffsets: [doorH * 0.36, 0, -doorH * 0.36],
      makeDoorContent: (pv) => {
        addBox(pv, doorW, 0.12, 0.035, frameMat, doorW / 2, doorH / 2 - 0.06, 0)
        addBox(pv, doorW, 0.24, 0.035, frameMat, doorW / 2, -doorH / 2 + 0.12, 0)
        addBox(pv, 0.11, doorH, 0.035, frameMat, 0.055, 0, 0)
        addBox(pv, 0.11, doorH, 0.035, frameMat, doorW - 0.055, 0, 0)
        addBox(pv, doorW - 0.22, doorH - 0.36, 0.015, glassMat, doorW / 2, 0.05, 0, false, false)
        addLouvers(pv, 4, doorW * 0.72, 0.024, 0.025, -doorH / 2 + 0.06, 0.042, doorW / 2, 0.018, padDark, 'z')
        addBox(pv, 0.045, 0.24, 0.035, padDark, doorW - 0.07, -0.05, 0.028, false)
      }
    })

    addFloatingLabel(g, node, bodyBase + bodyH + 0.44)
  }

  // ==================== 18L. LFP 方形铝壳储能电芯 (lfp_cell，拉丝铝肩环+黄铜正极+防爆阀+可点击详情) ====================
  else if (node.type === 'lfp_cell') {
    const cw = 1.64
    const cd = 0.62
    const ch = 2.02
    const cradleMat = makeMat(0x1e293b, { roughness: 0.48, metalness: 0.5 })
    const blueBody = makeMat(0x2e42bc, { roughness: 0.26, metalness: 0.16 })
    const blueBevel = makeMat(0x223299, { roughness: 0.32, metalness: 0.22 })
    const alumRimMat = makeMat(0xe2e8f0, { roughness: 0.2, metalness: 0.85 })
    const capMat = makeMat(0x182132, { roughness: 0.42, metalness: 0.32 })
    const posGold = makeMat(0xd97706, { roughness: 0.2, metalness: 0.85 })
    const posBright = makeMat(0xfbbf24, { roughness: 0.22, metalness: 0.78 })
    const negSilver = makeMat(0x94a3b8, { roughness: 0.22, metalness: 0.82 })
    const ventMat = makeMat(0xf1f5f9, { roughness: 0.16, metalness: 0.88 })

    // 实验室防滑炭黑测试托座 + 两侧铜排接夹装饰
    addBox(g, cw + 0.22, 0.07, cd + 0.22, cradleMat, 0, baseTop + 0.035, 0)
    const cellBase = baseTop + 0.07

    // 钴蓝绝缘膜方壳单体电芯主壳体 + 侧边绝缘膜压线倒角
    const filmH = ch - 0.14
    const filmMesh = addBox(g, cw, filmH, cd, blueBody, 0, cellBase + filmH / 2, 0)
    filmMesh.userData.packInfo = { nodeId: node.id, clusterIdx: 1, packIdx: 1 }
    addBox(g, 0.035, filmH, cd + 0.008, blueBevel, -cw / 2 + 0.018, cellBase + filmH / 2, 0, false)
    addBox(g, 0.035, filmH, cd + 0.008, blueBevel, cw / 2 - 0.018, cellBase + filmH / 2, 0, false)
    addBox(g, 0.015, filmH * 0.96, 0.01, makeMat(0x4f63e8), -cw / 2 + 0.06, cellBase + filmH / 2, cd / 2 + 0.003, false)

    // 顶部金属裸铝肩圈（蓝色膜上沿至黑绝缘盖板之间的拉丝铝焊接台阶）
    const shoulderY = cellBase + filmH + 0.02
    addBox(g, cw - 0.02, 0.04, cd - 0.02, alumRimMat, 0, shoulderY, 0)

    // 顶部哑光黑绝缘盖板
    const capY = shoulderY + 0.055
    addBox(g, cw + 0.01, 0.08, cd + 0.01, capMat, 0, capY, 0)

    // 顶盖精密三件套：左黄铜阶梯正极柱(+) · 居中内凹金属防爆安全阀 · 右银灰阶梯负极柱(-)
    const topPinY = capY + 0.055
    addCyl(g, 0.19, 0.2, 0.025, 22, cradleMat, -cw * 0.32, capY + 0.045, 0, 0, 0, 0, false)
    addCyl(g, 0.16, 0.165, 0.05, 22, posGold, -cw * 0.32, topPinY, 0)
    addCyl(g, 0.11, 0.11, 0.058, 18, posBright, -cw * 0.32, topPinY + 0.004, 0, 0, 0, 0, false)
    addCyl(g, 0.055, 0.055, 0.066, 14, negSilver, -cw * 0.32, topPinY + 0.006, 0, 0, 0, 0, false)

    // 居中金属防爆阀与下沉底座
    addBox(g, 0.28, 0.02, 0.14, cradleMat, 0, capY + 0.045, 0, false)
    addBox(g, 0.22, 0.032, 0.1, ventMat, 0, capY + 0.054, 0, false)

    // 右侧银灰阶梯负极柱(-)
    addCyl(g, 0.19, 0.2, 0.025, 22, cradleMat, cw * 0.32, capY + 0.045, 0, 0, 0, 0, false)
    addCyl(g, 0.16, 0.165, 0.05, 22, negSilver, cw * 0.32, topPinY, 0)
    addCyl(g, 0.075, 0.075, 0.064, 14, cradleMat, cw * 0.32, topPinY + 0.005, 0, 0, 0, 0, false)

    // 前面柔和丝印激光铭牌（无厚边框贴纸感）
    addLabelDecal(
      g,
      cw * 0.56,
      0.26,
      0x2e42bc,
      (ctx, dw, dh) => {
        ctx.fillStyle = '#2e42bc'
        ctx.fillRect(0, 0, dw, dh)
        ctx.fillStyle = 'rgba(255,255,255,0.88)'
        ctx.font = `bold ${Math.round(dh * 0.34)}px Arial, sans-serif`
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(`314Ah LFP · ${node.props?.voltage || '3.28V'}`, dw / 2, dh * 0.38)
        ctx.fillStyle = '#bae6fd'
        ctx.font = `bold ${Math.round(dh * 0.26)}px Arial, sans-serif`
        ctx.fillText(`SOC ${Math.round(node.props?.soc ?? 95)}% · 点击查电芯`, dw / 2, dh * 0.74)
      },
      0,
      cellBase + filmH * 0.52,
      cd / 2 + 0.004,
      512
    )

    addFloatingLabel(g, node, capY + 0.48)
  }

  // ==================== 18A-2. 4P 模块化浪涌保护器 / 低压避雷器 (sym_arrester, 3D 导轨插拔式 SPD) ====================
  else if (node.type === 'sym_arrester') {
    const whiteMat = makeMat(0xedf1f6, { metalness: 0.06, roughness: 0.36 })
    const seamWhite = makeMat(0xd5dde7, { metalness: 0.08, roughness: 0.42 })
    const redBody = makeMat(0xe03226, { metalness: 0.14, roughness: 0.34 })
    const redRib = makeMat(0xc82319, { metalness: 0.16, roughness: 0.38 })
    const steelMat = makeMat(0x94a3b8, { metalness: 0.76, roughness: 0.26 })
    const screwMat = makeMat(0xcbd5e1, { metalness: 0.84, roughness: 0.22 })
    const darkHole = makeMat(0x1e293b, { metalness: 0.35, roughness: 0.6 })
    const copperMat = makeMat(0xd97706, { metalness: 0.85, roughness: 0.22 })
    const alarmFlag = node.props?.status === 'ALARM'

    const flagHex = alarmFlag ? 0xef4444 : isRunning ? 0x16a34a : 0x334155
    const flagMat = makeMat(flagHex, {
      metalness: 0.1,
      roughness: 0.28,
      emissive: alarmFlag ? 0xef4444 : isRunning ? 0x15803d : 0x000000,
      emissiveIntensity: alarmFlag ? 1.25 : isRunning ? 0.45 : 0
    })
    if (alarmFlag) pulseItems.push({ mat: flagMat, min: 0.45, max: 2.0, speed: 9.0 })

    // 1. 底部 TH35 铝合金 DIN 导轨安装底座与背板立柱
    const spdBase = baseTop + 0.14
    addBox(g, 2.52, 0.12, 0.26, steelMat, 0, baseTop + 0.06, -0.34)
    addBox(g, 2.56, 0.42, 0.08, steelMat, 0, spdBase + 0.96, -0.44)
    addBox(g, 2.6, 0.14, 0.12, screwMat, 0, spdBase + 0.96, -0.42)

    // 2. 4联白色高分子模块化底座壳体 (L1, L2, L3, N)
    const poleNames = ['L1', 'L2', 'L3', 'N']
    const poleW = 0.56
    const stepX = 0.575
    const baseH = 2.02
    const topShH = 0.48
    const botShH = 0.44
    const modH = baseH - topShH - botShH

    for (let i = 0; i < 4; i++) {
      const px = (i - 1.5) * stepX
      // 后主支撑身 + 顶部接线肩台 + 底部加厚接线台
      addBox(g, poleW, baseH, 0.72, seamWhite, px, spdBase + baseH / 2, -0.08)
      addBox(g, poleW, topShH, 0.48, whiteMat, px, spdBase + baseH - topShH / 2, 0.06)
      addBox(g, poleW, botShH, 0.62, whiteMat, px, spdBase + botShH / 2, 0.13)

      // 顶部进线孔槽与铜端子引线
      addBox(g, 0.18, 0.04, 0.12, darkHole, px, spdBase + baseH + 0.01, 0.04, false)
      addCyl(g, 0.028, 0.028, 0.18, 10, copperMat, px, spdBase + baseH + 0.1, -0.02)

      // 顶部前面板深孔紧固螺丝与 L1/L2/L3/N 黑字丝印
      addCyl(g, 0.095, 0.095, 0.06, 14, darkHole, px, spdBase + baseH - 0.15, 0.28, Math.PI / 2, 0, 0, false)
      addCyl(g, 0.072, 0.072, 0.04, 14, screwMat, px, spdBase + baseH - 0.15, 0.295, Math.PI / 2, 0, 0, false)
      addLabelDecal(g, 0.34, 0.14, 0xedf1f6, (ctx, dw, dh) => {
        ctx.fillStyle = '#edf1f6'
        ctx.fillRect(0, 0, dw, dh)
        ctx.fillStyle = '#0f172a'
        ctx.font = `bold ${Math.round(dh * 0.78)}px Arial, sans-serif`
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(poleNames[i], dw / 2, dh / 2)
      }, px, spdBase + baseH - 0.34, 0.304, 96)

      // 第3极 (N旁 PE接地底座) 接地符号与防松螺钉
      if (i === 2) {
        addCyl(g, 0.095, 0.095, 0.06, 14, darkHole, px, spdBase + 0.18, 0.42, Math.PI / 2, 0, 0, false)
        addCyl(g, 0.072, 0.072, 0.04, 14, screwMat, px, spdBase + 0.18, 0.435, Math.PI / 2, 0, 0, false)
        addLabelDecal(g, 0.22, 0.16, 0xedf1f6, (ctx, dw, dh) => {
          ctx.fillStyle = '#edf1f6'
          ctx.fillRect(0, 0, dw, dh)
          ctx.strokeStyle = '#0f172a'
          ctx.lineWidth = 6
          ctx.beginPath()
          ctx.arc(dw / 2, dh / 2, dh * 0.38, 0, Math.PI * 2)
          ctx.stroke()
          ctx.beginPath()
          ctx.moveTo(dw / 2, dh * 0.22)
          ctx.lineTo(dw / 2, dh * 0.52)
          ctx.moveTo(dw * 0.32, dh * 0.52)
          ctx.lineTo(dw * 0.68, dh * 0.52)
          ctx.moveTo(dw * 0.38, dh * 0.64)
          ctx.lineTo(dw * 0.62, dh * 0.64)
          ctx.moveTo(dw * 0.44, dh * 0.76)
          ctx.lineTo(dw * 0.56, dh * 0.76)
          ctx.stroke()
        }, px, spdBase + 0.36, 0.444, 96)
      }

      // 3. 前凸红色可插拔浪涌保护模块盒体 + 锁定舌片 + 左侧抽拔棱边 + 状态指示窗 + 铭牌参数
      const modY = spdBase + botShH + modH / 2
      addBox(g, poleW - 0.025, modH - 0.03, 0.42, redBody, px, modY, 0.33)
      // 上/下插入底座槽口的红色卡扣舌片
      addBox(g, 0.065, 0.11, 0.08, redRib, px, spdBase + baseH - topShH + 0.04, 0.32, false)
      addBox(g, 0.065, 0.09, 0.08, redRib, px, spdBase + botShH - 0.03, 0.42, false)
      // 左侧竖向防滑扣手棱条
      addBox(g, 0.07, modH * 0.48, 0.06, redRib, px - poleW * 0.4, modY + 0.06, 0.54, false)

      // 真实3D内凹视窗状态旗标（绿=正常, 红闪=劣化告警）
      addBox(g, 0.24, 0.2, 0.03, darkHole, px + 0.04, modY + 0.06, 0.535, false)
      addBox(g, 0.2, 0.16, 0.03, flagMat, px + 0.04, modY + 0.06, 0.542, false)

      // 上/下红色模块表面高精度品牌及技术参数贴图 (Surge Protective Device / Uc~420V / Imax 100kA / In 60kA / Up≤2.5kV)
      addLabelDecal(g, poleW - 0.14, 0.34, 0xe03226, (ctx, dw, dh) => {
        ctx.fillStyle = '#e03226'
        ctx.fillRect(0, 0, dw, dh)
        ctx.fillStyle = '#3b0a0a'
        ctx.font = `italic 900 ${Math.round(dh * 0.26)}px Arial, sans-serif`
        ctx.textAlign = 'center'
        ctx.fillText('SPD-PRO', dw / 2, dh * 0.36)
        ctx.font = `bold ${Math.round(dh * 0.15)}px Arial, sans-serif`
        ctx.fillText('Surge Protective', dw / 2, dh * 0.65)
        ctx.fillText('Device', dw / 2, dh * 0.87)
      }, px + 0.03, modY + 0.33, 0.545, 160)

      addLabelDecal(g, poleW - 0.14, 0.38, 0xe03226, (ctx, dw, dh) => {
        ctx.fillStyle = '#e03226'
        ctx.fillRect(0, 0, dw, dh)
        ctx.fillStyle = '#1e0808'
        ctx.font = `bold ${Math.round(dh * 0.19)}px Arial, sans-serif`
        ctx.textAlign = 'left'
        ctx.fillText('Uc ~ 420V', dw * 0.06, dh * 0.22)
        ctx.fillText('Imax 100kA', dw * 0.06, dh * 0.46)
        ctx.fillText('In   60kA', dw * 0.06, dh * 0.7)
        ctx.fillText('Up <= 2.5kV', dw * 0.06, dh * 0.93)
      }, px + 0.03, modY - 0.26, 0.545, 160)
    }

    // 4. 左侧外壳合格检验米黄封签贴纸
    const qcSeal = addLabelDecal(g, 0.28, 0.42, 0xd6b88d, (ctx, dw, dh) => {
      ctx.fillStyle = '#d5dde7'
      ctx.fillRect(0, 0, dw, dh)
      ctx.fillStyle = '#e7d2b5'
      ctx.beginPath()
      ctx.ellipse(dw / 2, dh / 2, dw * 0.42, dh * 0.44, 0, 0, Math.PI * 2)
      ctx.fill()
      ctx.strokeStyle = '#9a7b4f'
      ctx.lineWidth = 6
      ctx.stroke()
    }, -(1.5 * stepX + poleW * 0.5 + 0.006), spdBase + baseH * 0.6, -0.02, 64)
    qcSeal.rotation.y = -Math.PI / 2

    addFloatingLabel(g, node, spdBase + baseH + 0.6)
  }

  // ==================== 18A-3. 10kV 户外硅橡胶跌落式熔断器 (sym_dropout_fuse, 合闸紧锁 / 分闸真实跌落倾倒) ====================
  else if (node.type === 'sym_dropout_fuse') {
    const polyMat = makeMat(0xbcc5cf, { metalness: 0.08, roughness: 0.36 })
    const shedMat = makeMat(0xacb6c2, { metalness: 0.06, roughness: 0.4 })
    const tubeMat = makeMat(0xcfd6df, { metalness: 0.14, roughness: 0.34 })
    const steelMat = makeMat(0xd4dce6, { metalness: 0.76, roughness: 0.24 })
    const darkSteel = makeMat(0x64748b, { metalness: 0.68, roughness: 0.32 })
    const brassMat = makeMat(0xc5a265, { metalness: 0.68, roughness: 0.3 })
    const boltMat = makeMat(0x94a3b8, { metalness: 0.82, roughness: 0.22 })

    const insX = -0.44
    const insBot = baseTop + 0.82
    const insH = 1.68
    const insTop = insBot + insH
    const insMidY = insBot + insH * 0.5

    // 1. 左侧镀锌横担安装立柱及中部绝缘子抱箍斜撑臂（含防松螺槽造型）
    addBox(g, 0.36, 0.08, 0.42, darkSteel, -0.98, baseTop + 0.04, 0)
    addBox(g, 0.12, insMidY - baseTop, 0.16, darkSteel, -0.98, (baseTop + insMidY) * 0.5, 0)
    const arm = addBox(g, 0.74, 0.08, 0.16, steelMat, -0.72, insMidY - 0.05, 0.06)
    arm.rotation.z = 0.2
    addBox(g, 0.14, 0.025, 0.07, darkSteel, -0.92, insMidY - 0.09, 0.06, false)
    // 中部复合绝缘子抱箍套环
    addCyl(g, 0.175, 0.175, 0.22, 16, polyMat, insX, insMidY, 0)

    // 2. 左侧复合硅橡胶伞裙支柱绝缘子（核心柱体 + 上6片/下6片渐变斜锥伞裙）
    addCyl(g, 0.13, 0.13, insH, 16, polyMat, insX, insMidY, 0)
    addCyl(g, 0.175, 0.175, 0.22, 16, polyMat, insX, insTop - 0.06, 0)
    addCyl(g, 0.175, 0.175, 0.2, 16, polyMat, insX, insBot + 0.04, 0)
    for (let s = 0; s < 6; s++) {
      const uy = insMidY + 0.16 + s * 0.112
      addCyl(g, 0.19, 0.34, 0.068, 22, shedMat, insX, uy, 0)
      const ly = insBot + 0.16 + s * 0.112
      addCyl(g, 0.19, 0.34, 0.068, 22, shedMat, insX, ly, 0)
    }

    // 3. 顶部导电灭弧鸭嘴罩、上进线端子螺栓及弹簧弹片卡扣
    const topCapY = insTop - 0.02
    addBox(g, 0.46, 0.08, 0.18, steelMat, insX + 0.2, topCapY + 0.04, 0)
    // 上方 L 型高压进线接线端子与六角紧固螺母
    addBox(g, 0.07, 0.26, 0.18, steelMat, insX + 0.18, topCapY + 0.17, 0)
    addCyl(g, 0.045, 0.045, 0.16, 10, boltMat, insX + 0.1, topCapY + 0.2, 0, 0, 0, Math.PI / 2)
    // 顶部不锈钢两侧翼片灭弧鸭嘴罩 + 顶锁钉
    addBox(g, 0.72, 0.045, 0.24, steelMat, insX + 0.62, topCapY + 0.04, 0)
    for (const sz of [-0.11, 0.11]) {
      addBox(g, 0.7, 0.14, 0.032, steelMat, insX + 0.62, topCapY - 0.03, sz)
    }
    addCyl(g, 0.02, 0.02, 0.09, 8, boltMat, insX + 0.86, topCapY + 0.1, 0)
    // U形弹片挂钩骨架
    addBox(g, 0.34, 0.035, 0.28, steelMat, insX + 0.78, topCapY - 0.19, 0, false)

    // 4. 下部导电支撑架、出线接线螺栓与黄铜转轴合页座
    const botBracketY = insBot - 0.02
    addBox(g, 0.56, 0.085, 0.2, steelMat, insX + 0.24, botBracketY + 0.04, 0)
    addCyl(g, 0.04, 0.04, 0.14, 10, boltMat, insX + 0.28, botBracketY + 0.11, 0)
    // 下部外接螺栓组件
    addBox(g, 0.18, 0.14, 0.18, darkSteel, insX + 0.14, botBracketY - 0.08, 0)
    addCyl(g, 0.042, 0.042, 0.18, 10, boltMat, insX + 0.06, botBracketY - 0.1, 0, 0, 0, Math.PI / 2)
    // 下部黄铜转轴座（承接熔丝管转动轴销）
    const pivotX = 0.42
    const pivotY = insBot + 0.04
    addBox(g, 0.42, 0.16, 0.22, brassMat, 0.22, pivotY - 0.03, 0)
    addCyl(g, 0.04, 0.04, 0.28, 10, boltMat, pivotX, pivotY, 0, Math.PI / 2, 0, 0)

    // 5. 右侧可旋转式跌落熔丝管（RUNNING=合闸垂直锁入鸭嘴罩；STOPPED/ALARM=真实向下跌落 ~112°）
    const tubeLen = insTop - pivotY - 0.16
    const fusePivot = new THREE.Group()
    fusePivot.position.set(pivotX, pivotY, 0)
    fusePivot.rotation.z = isRunning ? 0.045 : -1.96
    g.add(fusePivot)

    // 下黄铜轴套箍与灭弧尾翼
    addCyl(fusePivot, 0.125, 0.13, 0.24, 16, brassMat, 0, 0.08, 0)
    addBox(fusePivot, 0.18, 0.08, 0.16, darkSteel, -0.05, -0.08, 0)
    // 灰白色环氧玻璃丝熔丝管本体
    addCyl(fusePivot, 0.1, 0.1, tubeLen - 0.26, 18, tubeMat, 0, tubeLen * 0.5, 0)
    // 中上部黄/黑/白警告铭牌环带
    addCyl(fusePivot, 0.104, 0.104, 0.2, 18, makeMat(0xf8fafc, { roughness: 0.35 }), 0, tubeLen * 0.62, 0)
    addCyl(fusePivot, 0.106, 0.106, 0.045, 18, makeMat(0xfacc15, { roughness: 0.35 }), 0, tubeLen * 0.66, 0)
    addCyl(fusePivot, 0.106, 0.106, 0.04, 18, makeMat(0x1e293b, { roughness: 0.45 }), 0, tubeLen * 0.55, 0)
    // 顶部瓷隔离圈 + 黄铜动触头帽 + 圆形黄铜操作拉环
    addCyl(fusePivot, 0.106, 0.106, 0.1, 16, makeMat(0xe7e5e4, { roughness: 0.25 }), 0, tubeLen - 0.08, 0)
    addCyl(fusePivot, 0.132, 0.132, 0.2, 16, brassMat, 0, tubeLen - 0.22, 0)
    addCyl(fusePivot, 0.085, 0.095, 0.08, 14, brassMat, 0, tubeLen + 0.01, 0)
    const pullRing = new THREE.Mesh(new THREE.TorusGeometry(0.145, 0.026, 10, 22), brassMat)
    pullRing.position.set(0.24, tubeLen - 0.22, 0)
    pullRing.castShadow = true
    fusePivot.add(pullRing)

    addFloatingLabel(g, node, insTop + 0.55)
  }

  // ==================== 18A-4. 三相环氧浇注干式铁心分裂电抗器 (sym_split_reactor) ====================
  else if (node.type === 'sym_split_reactor') {
    const steelDark = makeMat(0x1e293b, { metalness: 0.62, roughness: 0.36 })
    const steelBeam = makeMat(0x27272a, { metalness: 0.65, roughness: 0.32 })
    const channelMat = makeMat(0x475569, { metalness: 0.68, roughness: 0.3 })
    const boltMat = makeMat(0xcbd5e1, { metalness: 0.84, roughness: 0.22 })
    const redCoil = makeMat(0xdc2626, { metalness: 0.14, roughness: 0.28 })
    const redPad = makeMat(0xef4444, { metalness: 0.08, roughness: 0.42 })
    const orangeRod = makeMat(0xea580c, { metalness: 0.16, roughness: 0.34 })
    const coreYellow = makeMat(0xeab308, { metalness: 0.22, roughness: 0.42 })
    const innerSleeve = makeMat(0xf8fafc, { metalness: 0.06, roughness: 0.38 })
    const innerHole = makeMat(0x0f172a, { metalness: 0.3, roughness: 0.65 })
    const washerRed = makeMat(0xe11d48, { metalness: 0.12, roughness: 0.35 })

    const skidH = 0.18
    const botBeamY = baseTop + skidH + 0.11
    const beamLen = 3.36
    const beamH = 0.22
    const beamZ = 0.32

    // 1. 底部双纵向槽钢安装滑轨底座 + 螺栓孔
    for (const sx of [-1.04, 1.04]) {
      addBox(g, 0.24, skidH, 1.38, channelMat, sx, baseTop + skidH / 2, 0)
      addBox(g, 0.26, 0.035, 1.4, steelDark, sx, baseTop + skidH - 0.01, 0, false)
    }

    // 2. 下夹件双并行槽钢横梁 + 顶部夹件双并行槽钢横梁
    const topBeamY = baseTop + skidH + 1.98
    for (const sz of [-beamZ, beamZ]) {
      addBox(g, beamLen, beamH, 0.14, steelBeam, 0, botBeamY, sz)
      addBox(g, beamLen + 0.04, 0.032, 0.24, steelDark, 0, botBeamY + beamH * 0.45, sz)
      addBox(g, beamLen + 0.04, 0.032, 0.24, steelDark, 0, botBeamY - beamH * 0.45, sz)

      addBox(g, beamLen, beamH, 0.14, steelBeam, 0, topBeamY, sz)
      addBox(g, beamLen + 0.04, 0.032, 0.24, steelDark, 0, topBeamY + beamH * 0.45, sz)
      addBox(g, beamLen + 0.04, 0.032, 0.24, steelDark, 0, topBeamY - beamH * 0.45, sz)
    }

    // 3. 黄色绝缘包封上下铁轭与三柱铁心衬板
    const coilH = 1.44
    const coilMidY = (botBeamY + topBeamY) * 0.5
    addBox(g, 2.95, 0.22, 0.42, coreYellow, 0, botBeamY + 0.12, 0)
    addBox(g, 2.95, 0.22, 0.42, coreYellow, 0, topBeamY - 0.12, 0)

    // 4. 三相红色环氧树脂浇注电抗线圈 + 内白色散热气道筒 + 红方形压紧垫块 + 顶压螺杆 + 夹件红垫片螺栓
    const coilCenters = [-1.04, 0, 1.04]
    for (const cx of coilCenters) {
      addCyl(g, 0.43, 0.43, coilH, 26, redCoil, cx, coilMidY, 0)
      addCyl(g, 0.28, 0.28, coilH + 0.14, 20, innerSleeve, cx, coilMidY, 0)
      // 柱心暗色铁芯叠片及散热气道内腔
      addCyl(g, 0.23, 0.23, coilH + 0.155, 18, innerHole, cx, coilMidY, 0, 0, 0, 0, false)
      addBox(g, 0.24, topBeamY - botBeamY - 0.14, 0.24, steelDark, cx, coilMidY, 0, false)

      // 上/下四向红色弹性压紧垫块与顶部镀锌顶压螺杆
      for (const pxOff of [-0.26, 0.26]) {
        for (const pzOff of [-0.24, 0.24]) {
          addBox(g, 0.18, 0.16, 0.18, redPad, cx + pxOff, coilMidY + coilH / 2 + 0.06, pzOff)
          addBox(g, 0.18, 0.16, 0.18, redPad, cx + pxOff, coilMidY - coilH / 2 - 0.06, pzOff)
          addCyl(g, 0.024, 0.024, 0.38, 10, boltMat, cx + pxOff, topBeamY + 0.04, pzOff, 0, 0, 0, false)
        }
      }

      // 前后夹件横梁中心位置红圈垫片穿心螺栓
      for (const sz of [-beamZ - 0.08, beamZ + 0.08]) {
        addCyl(g, 0.075, 0.075, 0.03, 14, washerRed, cx, topBeamY, sz, Math.PI / 2, 0, 0, false)
        addCyl(g, 0.036, 0.036, 0.05, 8, boltMat, cx, topBeamY, sz + Math.sign(sz) * 0.015, Math.PI / 2, 0, 0, false)
        addCyl(g, 0.075, 0.075, 0.03, 14, washerRed, cx, botBeamY, sz, Math.PI / 2, 0, 0, false)
        addCyl(g, 0.036, 0.036, 0.05, 8, boltMat, cx, botBeamY, sz + Math.sign(sz) * 0.015, Math.PI / 2, 0, 0, false)
      }
    }

    // 5. 四对垂直橘红/红色玻璃纤维穿心绝缘拉杆 + 上下金属紧固螺母端头（精确穿入上下夹件槽钢翼缘）
    const rodXPositions = [-1.56, -0.52, 0.52, 1.56]
    const rodH = topBeamY - botBeamY - 0.12
    for (const rx of rodXPositions) {
      for (const rz of [-0.39, 0.39]) {
        addCyl(g, 0.032, 0.032, rodH, 10, orangeRod, rx, coilMidY, rz)
        addCyl(g, 0.026, 0.026, 0.32, 10, boltMat, rx, topBeamY + 0.02, rz)
        addCyl(g, 0.05, 0.05, 0.05, 6, boltMat, rx, topBeamY + 0.14, rz)
        addCyl(g, 0.026, 0.026, 0.24, 10, boltMat, rx, botBeamY - 0.02, rz)
        addCyl(g, 0.05, 0.05, 0.05, 6, boltMat, rx, botBeamY - 0.11, rz)
      }
    }

    // 6. 顶部 4 只黑钢立式起吊耳与双组分裂分支出线架
    for (const lx of [-0.74, 0.74]) {
      addBox(g, 0.18, 0.2, 0.06, steelDark, lx, topBeamY + 0.18, -0.18)
      addBox(g, 0.18, 0.2, 0.06, steelDark, lx, topBeamY + 0.18, 0.18)
    }
    for (const bx of [-1.08, 1.08]) {
      addBox(g, 0.46, 0.14, 0.16, steelBeam, bx, topBeamY + 0.16, 0.16)
      addBox(g, 0.08, 0.22, 0.12, channelMat, bx, topBeamY + 0.2, 0)
    }

    addFloatingLabel(g, node, topBeamY + 0.72)
  }

  // ==================== 18A-5. 4P 塑壳式负荷开关 (sym_ql, 放倒平铺展示 3VM 四极灰黑壳体 + 顶部铜排腔 + 黑色手柄) ====================
  else if (node.type === 'sym_ql') {
    const rearMat = makeMat(0x1f242c, { metalness: 0.24, roughness: 0.54 })
    const slateMat = makeMat(0x7489a1, { metalness: 0.16, roughness: 0.4 })
    const slateLight = makeMat(0x889db4, { metalness: 0.14, roughness: 0.36 })
    const holeMat = makeMat(0x0b1220, { metalness: 0.3, roughness: 0.68 })
    const copperMat = makeMat(0xc07a3e, { metalness: 0.84, roughness: 0.24 })
    const silverMat = makeMat(0xe2e8f0, { metalness: 0.85, roughness: 0.2 })
    const leverMat = makeMat(0x14171c, { metalness: 0.22, roughness: 0.44 })
    const alarmFlag = node.props?.status === 'ALARM'

    const sub = new THREE.Group()
    g.add(sub)
    const swBase = 0
    const w = 2.16
    const totalH = 2.38
    // 1. 后背深灰黑色绝缘主壳体 + 两侧冷却槽肋
    addBox(sub, w, totalH, 0.44, rearMat, 0, swBase + totalH * 0.5, -0.18)
    for (const sx of [-w / 2 - 0.015, w / 2 + 0.015]) {
      for (const ry of [0.35, 1.0, 1.55, 2.0]) {
        addBox(sub, 0.03, 0.08, 0.38, holeMat, sx, swBase + ry, -0.18, false)
      }
    }

    // 2. 顶部黑色深腔 4 极灭弧/进线端子隔室 + 内露重型纯铜母排端子片
    const chamberY = swBase + totalH - 0.12
    for (let p = 0; p < 5; p++) {
      const wx = -w / 2 + 0.035 + p * ((w - 0.07) / 4)
      addBox(sub, 0.055, 0.34, 0.44, rearMat, wx, chamberY + 0.08, -0.18)
    }
    addBox(sub, w, 0.34, 0.05, rearMat, 0, chamberY + 0.08, -0.38)
    const poleStep = (w - 0.12) / 4
    const topLabels = ['N', '1', '3', '5']
    const botLabels = ['N', '2', '4', '6']
    for (let i = 0; i < 4; i++) {
      const px = (i - 1.5) * poleStep
      addBox(sub, poleStep - 0.1, 0.07, 0.26, copperMat, px, chamberY + 0.02, -0.16)
      addCyl(sub, 0.055, 0.055, 0.03, 12, silverMat, px, chamberY + 0.06, -0.16, 0, 0, 0, false)
    }

    // 3. 下部 4 极灰蓝接线鼻壳体 (N, 2, 4, 6) + 上部 4 极前端子区 (N, 1, 3, 5)
    const botTermH = 0.36
    const lowSkirtH = 0.44
    const midFaceH = 0.86
    const shldrH = 0.24
    const topTermH = 0.36
    const botTermY = swBase + botTermH / 2
    const lowSkirtY = swBase + botTermH + lowSkirtH / 2
    const midFaceY = swBase + botTermH + lowSkirtH + midFaceH / 2
    const shldrY = swBase + botTermH + lowSkirtH + midFaceH + shldrH / 2
    const topTermY = swBase + totalH - topTermH / 2 - 0.12

    addBox(sub, w, botTermH, 0.34, slateMat, 0, botTermY, 0.12)
    addBox(sub, w, topTermH, 0.34, slateMat, 0, topTermY, 0.12)
    for (let i = 0; i < 4; i++) {
      const px = (i - 1.5) * poleStep
      // 上接线圆孔与 N/1/3/5 标牌
      addCyl(sub, 0.08, 0.08, 0.04, 14, holeMat, px, topTermY - 0.04, 0.28, Math.PI / 2, 0, 0, false)
      addLabelDecal(sub, 0.18, 0.11, 0x7489a1, (ctx, dw, dh) => {
        ctx.fillStyle = '#7489a1'
        ctx.fillRect(0, 0, dw, dh)
        ctx.fillStyle = '#1e293b'
        ctx.font = `bold ${Math.round(dh * 0.78)}px Arial, sans-serif`
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(topLabels[i], dw / 2, dh / 2)
      }, px, topTermY + 0.09, 0.294, 64)
      // 下接线圆孔与 N/2/4/6 标牌
      addCyl(sub, 0.08, 0.08, 0.04, 14, holeMat, px, botTermY, 0.28, Math.PI / 2, 0, 0, false)
      addLabelDecal(sub, 0.18, 0.11, 0x7489a1, (ctx, dw, dh) => {
        ctx.fillStyle = '#7489a1'
        ctx.fillRect(0, 0, dw, dh)
        ctx.fillStyle = '#1e293b'
        ctx.font = `bold ${Math.round(dh * 0.78)}px Arial, sans-serif`
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(botLabels[i], dw / 2, dh / 2)
      }, px, botTermY + 0.11, 0.294, 64)
      if (i > 0) {
        const sx = (i - 2) * poleStep
        addBox(sub, 0.02, topTermH, 0.03, holeMat, sx, topTermY, 0.29, false)
        addBox(sub, 0.02, botTermH, 0.03, holeMat, sx, botTermY, 0.29, false)
      }
    }

    // 4. 中下部整板、上盖斜肩与盖板固定银螺钉
    addBox(sub, w, lowSkirtH, 0.42, slateMat, 0, lowSkirtY, 0.17)
    addBox(sub, w, shldrH, 0.42, slateMat, 0, shldrY, 0.17)
    for (const sx of [-0.78, -0.34, 0.68]) {
      addCyl(sub, 0.048, 0.048, 0.04, 12, silverMat, sx, shldrY, 0.375, Math.PI / 2, 0, 0, false)
    }

    // 5. 前凸中控护面面板 + SIEMENS/3VM 蓝绿品牌标贴 + 中心可拨动黑手柄
    addBox(sub, w, midFaceH, 0.48, slateLight, 0, midFaceY, 0.2)
    addBox(sub, 0.52, midFaceH - 0.02, 0.04, slateMat, -0.8, midFaceY, 0.44)
    addLabelDecal(sub, 1.56, midFaceH - 0.06, 0x889db4, (ctx, dw, dh) => {
      ctx.fillStyle = '#889db4'
      ctx.fillRect(0, 0, dw, dh)
      ctx.strokeStyle = '#475569'
      ctx.lineWidth = 3
      ctx.strokeRect(2, 2, dw - 4, dh - 4)
      // SIEMENS 标志色块
      ctx.fillStyle = '#0d9488'
      ctx.fillRect(dw * 0.04, dh * 0.08, dw * 0.22, dh * 0.11)
      ctx.fillStyle = '#ffffff'
      ctx.font = `900 ${Math.round(dh * 0.08)}px Arial, sans-serif`
      ctx.textAlign = 'center'
      ctx.textBaseline = 'middle'
      ctx.fillText('SIEMENS', dw * 0.15, dh * 0.138)
      // 额定技术参数微文字块
      ctx.fillStyle = '#e2e8f0'
      ctx.fillRect(dw * 0.04, dh * 0.25, dw * 0.19, dh * 0.04)
      ctx.fillRect(dw * 0.04, dh * 0.34, dw * 0.16, dh * 0.04)
      ctx.fillRect(dw * 0.04, dh * 0.43, dw * 0.21, dh * 0.04)
      ctx.fillRect(dw * 0.04, dh * 0.52, dw * 0.18, dh * 0.04)
      // 右上角 3VM / CE 标识与右下角二维码块
      ctx.font = `bold ${Math.round(dh * 0.085)}px Arial, sans-serif`
      ctx.fillText('3VM', dw * 0.87, dh * 0.16)
      ctx.font = `bold ${Math.round(dh * 0.075)}px Arial, sans-serif`
      ctx.fillText('CE', dw * 0.87, dh * 0.31)
      ctx.fillStyle = '#f8fafc'
      ctx.fillRect(dw * 0.82, dh * 0.74, dw * 0.11, dh * 0.16)
      ctx.fillStyle = '#1e293b'
      ctx.fillRect(dw * 0.835, dh * 0.76, dw * 0.08, dh * 0.12)
    }, 0.26, midFaceY, 0.445, 256)

    // 手柄凹槽框 + 运行/分闸/故障状态可旋转黑拨动手柄 (RUNNING=向上合闸, STOPPED=向下分闸, ALARM=居中脱扣)
    const toggleX = 0.04
    addBox(sub, 0.34, 0.54, 0.06, slateMat, toggleX, midFaceY, 0.445)
    addBox(sub, 0.24, 0.44, 0.05, holeMat, toggleX, midFaceY, 0.46)
    const leverPivot = new THREE.Group()
    leverPivot.position.set(toggleX, midFaceY, 0.44)
    leverPivot.rotation.x = alarmFlag ? 0 : isRunning ? -0.52 : 0.55
    sub.add(leverPivot)
    addCyl(leverPivot, 0.1, 0.1, 0.18, 14, leverMat, 0, 0, 0, 0, 0, Math.PI / 2)
    addBox(leverPivot, 0.17, 0.11, 0.28, leverMat, 0, 0, 0.14)
    addBox(leverPivot, 0.19, 0.12, 0.08, makeMat(alarmFlag ? 0xef4444 : isRunning ? 0x22c55e : 0x334155, { emissive: alarmFlag ? 0xef4444 : isRunning ? 0x16a34a : 0x000000, emissiveIntensity: alarmFlag ? 1.1 : isRunning ? 0.45 : 0 }), 0, 0, 0.26, false)

    layGroupFlatOnBase(sub, baseTop, -0.41, 1.255, 1.0)
    addFloatingLabel(g, node, baseTop + 1.25)
  }

  // ==================== 18A-6. 户内三极双柱式隔离开关 (sym_qs, 灰底座架 + 左出操作轴 + 铜编织接地带 + 6瓷瓶 + 三相同步刀闸) ====================
  else if (node.type === 'sym_qs') {
    const frameMat = makeMat(0xbec6cf, { metalness: 0.42, roughness: 0.44 })
    const frameDark = makeMat(0x88939f, { metalness: 0.52, roughness: 0.4 })
    const shaftMat = makeMat(0xc4ccd4, { metalness: 0.58, roughness: 0.34 })
    const tipSteel = makeMat(0x64748b, { metalness: 0.78, roughness: 0.28 })
    const porcelainMat = makeMat(0xeef2f7, { metalness: 0.08, roughness: 0.24 })
    const ribMat = makeMat(0xf8fafc, { metalness: 0.06, roughness: 0.2 })
    const capRed = makeMat(0xc2410c, { metalness: 0.14, roughness: 0.36 })
    const bladeSilver = makeMat(0xdce2e8, { metalness: 0.84, roughness: 0.22 })
    const brassMat = makeMat(0xc5a258, { metalness: 0.74, roughness: 0.28 })
    const strapCopper = makeMat(0xa86428, { metalness: 0.48, roughness: 0.42 })

    const chassisY = baseTop + 0.12
    const frameW = 3.04
    const frameD = 1.48

    // 1. 底座 L 型灰钢底架（左右侧纵梁 + 前后瓷瓶承重横梁 + 铭牌）
    for (const sx of [-frameW / 2, frameW / 2]) {
      addBox(g, 0.14, 0.18, frameD, frameMat, sx, baseTop + 0.09, 0)
      addBox(g, 0.26, 0.04, frameD + 0.06, frameDark, sx, baseTop + 0.02, 0, false)
    }
    for (const sz of [-0.46, 0.46]) {
      addBox(g, frameW, 0.14, 0.22, frameMat, 0, chassisY + 0.04, sz)
    }
    addLabelDecal(g, 0.46, 0.11, 0xe2e8f0, (ctx, dw, dh) => {
      ctx.fillStyle = '#e2e8f0'
      ctx.fillRect(0, 0, dw, dh)
      ctx.strokeStyle = '#64748b'
      ctx.lineWidth = 4
      ctx.strokeRect(2, 2, dw - 4, dh - 4)
      ctx.fillStyle = '#334155'
      ctx.fillRect(dw * 0.12, dh * 0.32, dw * 0.76, dh * 0.14)
      ctx.fillRect(dw * 0.12, dh * 0.62, dw * 0.56, dh * 0.14)
    }, 0.56, chassisY + 0.04, 0.576, 128)

    // 2. 向左伸出的三根联动操作圆轴及端部传动销 + 铜编织软接地带
    const shaftZs = [-0.26, 0.24, 0.68]
    for (let si = 0; si < shaftZs.length; si++) {
      const sz = shaftZs[si]
      const shaftLen = frameW + 0.58 + (si === 1 ? 0.18 : 0)
      const scx = -0.26 - (si === 1 ? 0.08 : 0)
      addCyl(g, 0.048, 0.048, shaftLen, 12, shaftMat, scx, chassisY + 0.02, sz, 0, 0, Math.PI / 2)
      addCyl(g, 0.045, 0.045, 0.18, 12, tipSteel, scx - shaftLen / 2 - 0.08, chassisY + 0.02, sz, 0, 0, Math.PI / 2)
    }
    // 前传动轴铜编织软接地线束（斜垂向正前台面） + 镀锌带孔接地压片
    const strap = addBox(g, 0.16, 0.03, 0.54, strapCopper, -0.44, baseTop + 0.12, 0.88)
    strap.rotation.x = 0.3
    addCyl(g, 0.06, 0.06, 0.07, 10, strapCopper, -0.44, chassisY + 0.11, 0.68, Math.PI / 2, 0, 0)
    addBox(g, 0.17, 0.04, 0.16, tipSteel, -0.44, baseTop + 0.025, 1.11)
    addCyl(g, 0.035, 0.035, 0.05, 10, frameDark, -0.44, baseTop + 0.028, 1.11, 0, 0, 0, false)

    // 3. A/B/C 三极双柱瓷瓶绝缘子 + 垂直出线铜母排 + 刀闸传动连杆 + 可分合闸双片动触刀
    const poleXs = [-1.04, 0, 1.04]
    const insBaseY = chassisY + 0.11
    const insH = 0.68
    const contactY = insBaseY + insH + 0.12

    for (const px of poleXs) {
      for (const sz of [-0.46, 0.46]) {
        // 白色柱形波纹瓷套管 + 6 圈瓷伞裙 + 顶橘红环氧胶合帽
        addCyl(g, 0.14, 0.145, insH, 18, porcelainMat, px, insBaseY + insH / 2, sz)
        for (let r = 0; r < 6; r++) {
          const ry = insBaseY + 0.1 + r * 0.1
          addCyl(g, 0.215, 0.215, 0.042, 20, ribMat, px, ry, sz)
        }
        addCyl(g, 0.135, 0.145, 0.06, 16, capRed, px, insBaseY + insH + 0.02, sz)
      }

      // 前/后两柱顶银镀层出线端子板（每组两颗黄铜紧固螺栓）与前侧带压力弹簧夹头
      addBox(g, 0.16, 0.46, 0.05, bladeSilver, px, contactY + 0.18, 0.52)
      addBox(g, 0.16, 0.36, 0.05, bladeSilver, px, contactY + 0.14, -0.52)
      for (const dy of [0.24, 0.36]) {
        addCyl(g, 0.032, 0.032, 0.14, 8, brassMat, px, contactY + dy, 0.52, Math.PI / 2, 0, 0, false)
        addCyl(g, 0.03, 0.03, 0.12, 8, brassMat, px, contactY + dy - 0.06, -0.52, Math.PI / 2, 0, 0, false)
      }
      // 前触头弹性压力螺杆弹簧件
      addCyl(g, 0.062, 0.062, 0.26, 12, brassMat, px, contactY + 0.06, 0.46, 0, 0, Math.PI / 2, false)

      // 下部螺栓轴脚 + 斜向灰色绝缘连杆臂
      addBox(g, 0.28, 0.06, 0.14, frameMat, px, insBaseY + 0.02, 0.68)
      addBox(g, 0.06, 0.26, 0.08, bladeSilver, px, insBaseY + 0.15, 0.72)
      const link = addBox(g, 0.055, 0.88, 0.055, frameMat, px, insBaseY + 0.56, 0.6)
      link.rotation.x = -0.28

      // 后方绞接可转动双片动触刀（RUNNING=水平合闸嵌入前触头; STOPPED/ALARM=向上拉开 ~50° 形成可见空气断口）
      const bladePivot = new THREE.Group()
      bladePivot.position.set(px, contactY + 0.08, -0.46)
      bladePivot.rotation.x = isRunning ? 0 : -0.88
      g.add(bladePivot)
      for (const bxOff of [-0.048, 0.048]) {
        addBox(bladePivot, 0.032, 0.14, 1.0, bladeSilver, bxOff, 0, 0.48)
      }
      addCyl(bladePivot, 0.038, 0.038, 0.16, 10, brassMat, 0, 0, 0, 0, 0, Math.PI / 2, false)
      addCyl(bladePivot, 0.038, 0.038, 0.18, 10, brassMat, 0, 0, 0.82, 0, 0, Math.PI / 2, false)
    }

    addFloatingLabel(g, node, contactY + 0.75)
  }

  // ==================== 18A-7. 重型蓝黑 V 型柴油/燃气同步交流发电机组 (sym_ac_generator) ====================
  else if (node.type === 'sym_ac_generator') {
    const skidBlack = makeMat(0x111827, { metalness: 0.56, roughness: 0.44 })
    const skidWeb = makeMat(0x1f2937, { metalness: 0.48, roughness: 0.52 })
    const blueMain = makeMat(0x1976b8, { metalness: 0.34, roughness: 0.34 })
    const blueDeep = makeMat(0x12578a, { metalness: 0.38, roughness: 0.38 })
    const exhaustFoil = makeMat(0xdce2e8, { metalness: 0.52, roughness: 0.36 })
    const steelPipe = makeMat(0x94a3b8, { metalness: 0.76, roughness: 0.28 })
    const whiteMat = makeMat(0xf1f5f9, { metalness: 0.12, roughness: 0.32 })
    const alarmFlag = node.props?.status === 'ALARM'

    // 1. 重型黑钢工字钢公共底座撬块 + 不锈钢管线 + 前置紧急停机小盒
    const skidH = 0.28
    const skidTop = baseTop + skidH
    const skidW = 6.08
    const skidD = 2.02
    addBox(g, skidW, 0.06, skidD, skidBlack, 0, baseTop + 0.03, 0)
    addBox(g, skidW - 0.08, skidH - 0.12, skidD - 0.12, skidWeb, 0, baseTop + skidH * 0.5, 0)
    addBox(g, skidW, 0.06, skidD, skidBlack, 0, skidTop - 0.03, 0)
    for (const rx of [-2.4, -1.2, 0, 1.2, 2.4]) {
      addBox(g, 0.06, skidH - 0.08, skidD + 0.02, skidBlack, rx, baseTop + skidH * 0.5, 0, false)
    }
    addCyl(g, 0.022, 0.022, 3.6, 8, steelPipe, -0.2, baseTop + 0.18, skidD * 0.5 + 0.03, 0, 0, Math.PI / 2, false)
    addBox(g, 0.24, 0.26, 0.18, whiteMat, -1.78, skidTop + 0.13, skidD * 0.42)
    addCyl(g, 0.04, 0.04, 0.04, 10, makeMat(0xdc2626), -1.78, skidTop + 0.2, skidD * 0.42 + 0.1, Math.PI / 2, 0, 0, false)

    // 2. 左侧大型黑框水箱散热器总成（含斜撑钢桁架、黑色双顶冷却弯管与转动风叶）
    const radX = -2.42
    const radW = 0.72
    const radH = 2.38
    const radD = 2.14
    addBox(g, radW, radH, radD, skidBlack, radX, skidTop + radH / 2, 0)
    addBox(g, radW + 0.04, radH - 0.24, radD - 0.28, skidWeb, radX, skidTop + radH / 2, 0)
    for (const sz of [-radD * 0.44, radD * 0.44]) {
      const brace = addBox(g, 0.12, 1.88, 0.12, skidBlack, radX + 0.62, skidTop + 0.88, sz)
      brace.rotation.z = 0.34
    }
    for (const pz of [-0.36, 0.36]) {
      addCyl(g, 0.06, 0.06, 0.92, 10, skidBlack, radX + 0.56, skidTop + radH - 0.12, pz, 0, 0, Math.PI / 2)
      addCyl(g, 0.055, 0.055, 0.72, 10, skidBlack, radX + 1.0, skidTop + radH - 0.48, pz, 0, 0, 0)
    }
    const radFan = new THREE.Group()
    radFan.name = `spin_genrad_${sanitizeId(node.id)}`
    radFan.position.set(radX - radW / 2 - 0.03, skidTop + radH * 0.5, 0)
    addCyl(radFan, 0.22, 0.22, 0.1, 14, steelPipe, 0, 0, 0, 0, 0, Math.PI / 2)
    for (let b = 0; b < 6; b++) {
      const bp = new THREE.Group()
      bp.rotation.x = (b * Math.PI) / 3
      const blade = addBox(bp, 0.04, 0.72, 0.18, skidWeb, 0, 0.42, 0)
      blade.rotation.y = 0.35
      radFan.add(bp)
    }
    g.add(radFan)
    if (isRunning) {
      spinningParts.push({
        mesh: radFan,
        axis: 'x',
        speed: 4.5,
        svgKind: 'fan_blades',
        radius: 0.76,
        bladeColor: '#475569',
        hubColor: '#1e293b'
      })
    }

    // 3. 中部蓝色 V 型多缸重型驱动发动机（V型缸盖阵列 + 顶部银色涡轮增压排烟管 + 底部三联白滤清器）
    const engCenterX = -0.46
    const axisY = skidTop + 0.78
    addBox(g, 2.38, 0.92, 1.08, blueDeep, engCenterX, skidTop + 0.54, 0)
    addBox(g, 2.26, 0.36, 1.24, blueMain, engCenterX, axisY + 0.24, 0)
    for (let c = 0; c < 6; c++) {
      const cx = -1.42 + c * 0.38
      for (const sz of [-1, 1]) {
        const cylHead = addBox(g, 0.3, 0.38, 0.36, blueMain, cx, axisY + 0.54, sz * 0.46)
        cylHead.rotation.x = sz * 0.36
        addBox(g, 0.26, 0.08, 0.22, blueDeep, cx, axisY + 0.72, sz * 0.52, false)
      }
    }
    // 顶部双银白隔热排烟消音弯口与增压总管
    addCyl(g, 0.18, 0.18, 1.92, 14, blueMain, engCenterX, axisY + 0.76, 0, 0, 0, Math.PI / 2)
    for (const tx of [-1.18, -0.02]) {
      addCyl(g, 0.16, 0.16, 0.44, 14, exhaustFoil, tx, axisY + 1.04, 0.16)
      addCyl(g, 0.18, 0.16, 0.12, 14, steelPipe, tx, axisY + 1.28, 0.16)
    }
    // 前下缸体三联白色旋装式滤清器罐
    for (const fx of [-0.76, -0.54, -0.32]) {
      addCyl(g, 0.082, 0.082, 0.34, 12, whiteMat, fx, skidTop + 0.36, 0.64)
    }

    // 4. 右侧蓝色大型同步交流发电机定子筒体 + 进风飞轮过渡罩 + 顶部蓝色高压出线箱 + 尾部网罩
    const altX = 1.98
    addCyl(g, 0.68, 0.66, 0.52, 22, blueMain, 1.02, axisY + 0.06, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.74, 0.74, 1.38, 24, blueMain, altX, axisY + 0.06, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.68, 0.74, 0.32, 22, blueDeep, altX + 0.84, axisY + 0.06, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.54, 0.68, 0.16, 20, blueMain, altX + 1.02, axisY + 0.06, 0, 0, 0, Math.PI / 2)
    // 发电机顶部矩形大功率出线接线箱
    addBox(g, 1.24, 0.48, 0.96, blueMain, altX - 0.06, axisY + 0.96, 0)
    addBox(g, 1.28, 0.06, 1.0, blueDeep, altX - 0.06, axisY + 1.21, 0)
    addBox(g, 0.64, 0.28, 0.04, blueDeep, altX - 0.06, axisY + 0.96, 0.5, false)

    // 5. 前右方立式米白色双屏并联主控柜（含顶部状态信号灯、双数显控制器与急停旋钮）
    const cabX = 1.28
    const cabZ = skidD * 0.44 + 0.08
    const cabW = 0.88
    const cabH = 1.32
    const cabD = 0.34
    addBox(g, cabW, cabH, cabD, whiteMat, cabX, skidTop + cabH / 2 + 0.06, cabZ)
    addLabelDecal(g, cabW - 0.08, cabH - 0.08, 0xf1f5f9, (ctx, dw, dh) => {
      ctx.fillStyle = '#f8fafc'
      ctx.fillRect(0, 0, dw, dh)
      ctx.strokeStyle = '#cbd5e1'
      ctx.lineWidth = 4
      ctx.strokeRect(2, 2, dw - 4, dh - 4)
      // 顶部状态灯排
      const lampCols = ['#ef4444', isRunning ? '#22c55e' : '#64748b', '#eab308', '#38bdf8', '#22c55e', alarmFlag ? '#ef4444' : '#475569']
      for (let i = 0; i < lampCols.length; i++) {
        ctx.fillStyle = lampCols[i]
        ctx.beginPath()
        ctx.arc(dw * (0.14 + i * 0.14), dh * 0.1, dh * 0.025, 0, Math.PI * 2)
        ctx.fill()
      }
      // 双黑色数字控制仪表屏
      for (const sx of [0.1, 0.54]) {
        ctx.fillStyle = '#0f172a'
        ctx.fillRect(dw * sx, dh * 0.17, dw * 0.36, dh * 0.2)
        ctx.fillStyle = isRunning ? '#38bdf8' : '#475569'
        ctx.fillRect(dw * (sx + 0.04), dh * 0.21, dw * 0.28, dh * 0.09)
      }
      // 钥匙开关、指示钮与红色急停按钮
      ctx.fillStyle = '#334155'
      ctx.beginPath()
      ctx.arc(dw * 0.28, dh * 0.48, dh * 0.032, 0, Math.PI * 2)
      ctx.arc(dw * 0.5, dh * 0.48, dh * 0.032, 0, Math.PI * 2)
      ctx.fill()
      ctx.fillStyle = '#dc2626'
      ctx.beginPath()
      ctx.arc(dw * 0.74, dh * 0.48, dh * 0.042, 0, Math.PI * 2)
      ctx.fill()
      ctx.fillStyle = '#94a3b8'
      ctx.fillRect(dw * 0.12, dh * 0.66, dw * 0.06, dh * 0.14)
    }, cabX, skidTop + cabH / 2 + 0.06, cabZ + cabD / 2 + 0.015, 256)

    addFloatingLabel(g, node, skidTop + radH + 0.6)
  }

  // ==================== 18A-8. 4P 空气开关 / 断路器 (sym_qf, 复用统一 4P 施耐德导轨空开建模) ====================
  else if (node.type === 'sym_qf') {
    buildModular4PAirBreaker(g, node, baseTop, isRunning, 0.74)
  }

  // ==================== 18A-9. 熔断器式隔离开关 (sym_fuse_qs, TENGEN 红黑条形带拉手隔离开关) ====================
  else if (node.type === 'sym_fuse_qs') {
    const blackBaseMat = makeMat(0x1b1d21, { metalness: 0.14, roughness: 0.44 })
    const blackRecessMat = makeMat(0x101216, { metalness: 0.1, roughness: 0.55 })
    const redCoverMat = makeMat(0xd41c24, { metalness: 0.06, roughness: 0.24 })
    const yellowHandleMat = makeMat(0xecd426, { metalness: 0.05, roughness: 0.28 })
    const brassPivotMat = makeMat(0xc5a864, { metalness: 0.74, roughness: 0.26 })
    const copperBusMat = makeMat(0xd97706, { metalness: 0.85, roughness: 0.25 })
    const ceramicMat = makeMat(0xf1f5f9, { metalness: 0.04, roughness: 0.35 })
    const silverMetalMat = makeMat(0xdbe2ea, { metalness: 0.86, roughness: 0.2 })
    const darkGlassMat = makeMat(0x181c24, {
      metalness: 0.42,
      roughness: 0.12,
      emissive: isRunning ? 0x14532d : 0x3b0d0c,
      emissiveIntensity: 0.25,
    })

    // 1. 底部黑色带安装缺口与双孔的底座模块 + 下方矩形装饰框
    addBox(g, 1.88, 0.34, 0.78, blackBaseMat, 0, baseTop + 0.17, -0.14)
    // 左右前角安装固定凸台
    addBox(g, 0.22, 0.34, 0.12, blackBaseMat, -0.82, baseTop + 0.17, 0.28)
    addBox(g, 0.22, 0.34, 0.12, blackBaseMat, 0.82, baseTop + 0.17, 0.28)
    addBox(g, 0.32, 0.34, 0.12, blackBaseMat, 0, baseTop + 0.17, 0.28)
    // 左右安装孔洞凹槽
    addCyl(g, 0.065, 0.065, 0.08, 16, blackRecessMat, -0.54, baseTop + 0.14, 0.25, Math.PI / 2, 0, 0, false)
    addCyl(g, 0.065, 0.065, 0.08, 16, blackRecessMat, 0.54, baseTop + 0.14, 0.25, Math.PI / 2, 0, 0, false)
    // 中下部黑色小铭牌槽边框
    addBox(g, 0.52, 0.14, 0.02, blackRecessMat, 0, baseTop + 0.15, 0.345, false, false)

    // 2. 主黑色绝缘基座（分阶梯后壳、顶部防弧隔板、后部三极铜排引出端子）
    addBox(g, 1.88, 1.72, 0.66, blackBaseMat, 0, baseTop + 1.2, -0.18)
    // 后部上下多层阶梯灭弧室护罩
    addBox(g, 1.82, 0.78, 0.16, blackBaseMat, 0, baseTop + 1.58, -0.56)
    addBox(g, 1.82, 0.62, 0.12, blackBaseMat, 0, baseTop + 0.82, -0.54)
    // 顶部黑色角隔弧挡板（露出于红盖上方后侧）
    addBox(g, 0.32, 0.26, 0.58, blackBaseMat, -0.76, baseTop + 2.18, -0.22)
    addBox(g, 0.32, 0.26, 0.58, blackBaseMat, 0.76, baseTop + 2.18, -0.22)
    addBox(g, 1.16, 0.18, 0.42, blackBaseMat, 0, baseTop + 2.14, -0.3)

    // 内部三极陶瓷 NH 刀型熔断器芯 & 上下接线紫铜排（分闸掀开红盖时可见）
    for (const px of [-0.52, 0, 0.52]) {
      // 上下进出线铜排（穿出背壳）
      addBox(g, 0.24, 0.1, 0.46, copperBusMat, px, baseTop + 1.88, -0.42)
      addBox(g, 0.24, 0.1, 0.46, copperBusMat, px, baseTop + 0.56, -0.42)
      addCyl(g, 0.04, 0.04, 0.06, 12, silverMetalMat, px, baseTop + 1.94, -0.56, 0, 0, 0, false)
      addCyl(g, 0.04, 0.04, 0.06, 12, silverMetalMat, px, baseTop + 0.62, -0.56, 0, 0, 0, false)
      // 前腔静触头夹片与陶瓷熔芯
      addBox(g, 0.16, 0.16, 0.14, copperBusMat, px, baseTop + 1.66, 0.1)
      addBox(g, 0.16, 0.16, 0.14, copperBusMat, px, baseTop + 0.8, 0.1)
      addBox(g, 0.26, 0.7, 0.2, ceramicMat, px, baseTop + 1.23, 0.04)
      addBox(g, 0.18, 0.1, 0.03, silverMetalMat, px, baseTop + 1.23, 0.15, false, false)
    }

    // 3. 底部固定红色下护裙 + 左右亮银固定螺钉
    addBox(g, 1.66, 0.28, 0.14, redCoverMat, 0, baseTop + 0.46, 0.22)
    addCyl(g, 0.035, 0.035, 0.03, 12, silverMetalMat, -0.74, baseTop + 0.41, 0.295, Math.PI / 2, 0, 0, false)
    addCyl(g, 0.035, 0.035, 0.03, 12, silverMetalMat, 0.74, baseTop + 0.41, 0.295, Math.PI / 2, 0, 0, false)

    // 4. 右侧黄铜镀锌 L 形曲柄连杆铰链机构（及左侧对称隐蔽轴销）
    addBox(g, 0.08, 0.18, 0.36, brassPivotMat, 0.96, baseTop + 0.68, 0.08)
    const linkDiag = addBox(g, 0.07, 0.42, 0.16, brassPivotMat, 0.96, baseTop + 0.5, -0.02)
    linkDiag.rotation.x = 0.42
    addCyl(g, 0.042, 0.042, 0.04, 12, brassPivotMat, 1.0, baseTop + 0.64, -0.08, 0, 0, Math.PI / 2, false)
    addCyl(g, 0.042, 0.042, 0.04, 12, brassPivotMat, 1.0, baseTop + 0.38, 0.03, 0, 0, Math.PI / 2, false)
    // 左侧底部隐蔽转轴销
    addCyl(g, 0.045, 0.045, 0.1, 12, brassPivotMat, -0.96, baseTop + 0.58, 0.08, 0, 0, Math.PI / 2, false)

    // 5. 可绕底部前掀的红色熔断器拉盖组件（合闸闭合 0；分闸/告警前倾打开以示断口）
    const lidPivot = new THREE.Group()
    lidPivot.position.set(0, baseTop + 0.6, 0.12)
    lidPivot.rotation.x = isRunning ? 0 : 0.44
    g.add(lidPivot)

    // 下段红色主体面板
    addBox(lidPivot, 1.84, 0.88, 0.38, redCoverMat, 0, 0.44, 0.18)
    // 上段略向前凸出的阶梯铭牌罩壳
    addBox(lidPivot, 1.84, 0.72, 0.44, redCoverMat, 0, 1.24, 0.21)
    // 上下段之间的水平斜切过渡筋
    const stepTrim = addBox(lidPivot, 1.82, 0.08, 0.06, redCoverMat, 0, 0.88, 0.4)
    stepTrim.rotation.x = -0.35

    // 6. 顶部亮黄色 U 形人体工学双臂拉手（从上罩左右耳凸伸出并高挑横跨顶部）
    for (const hx of [-0.68, 0.68]) {
      // 红色底座圆凸台
      addCyl(lidPivot, 0.14, 0.15, 0.06, 18, redCoverMat, hx, 1.32, 0.43, Math.PI / 2, 0, 0, false)
      // 黄色前伸水平连接臂
      addCyl(lidPivot, 0.095, 0.105, 0.34, 18, yellowHandleMat, hx, 1.32, 0.58, Math.PI / 2, 0, 0)
      // 前弯头圆球关节
      const frontElbow = new THREE.Mesh(new THREE.SphereGeometry(0.105, 16, 14), yellowHandleMat)
      frontElbow.position.set(hx, 1.32, 0.74)
      frontElbow.castShadow = true
      lidPivot.add(frontElbow)
      // 黄色竖直立柱臂
      addCyl(lidPivot, 0.1, 0.1, 0.42, 18, yellowHandleMat, hx, 1.53, 0.74)
      // 顶弯头圆球关节
      const topElbow = new THREE.Mesh(new THREE.SphereGeometry(0.102, 16, 14), yellowHandleMat)
      topElbow.position.set(hx, 1.74, 0.74)
      topElbow.castShadow = true
      lidPivot.add(topElbow)
    }
    // 顶部横向黄色长握杆
    addCyl(lidPivot, 0.1, 0.1, 1.36, 18, yellowHandleMat, 0, 1.74, 0.74, 0, 0, Math.PI / 2)

    // 7. 上部深灰色 TENGEN 品牌及电气参数铭牌贴花
    addLabelDecal(
      lidPivot,
      0.86,
      0.48,
      0x2c3037,
      (ctx, w, h) => {
        ctx.fillStyle = '#2c3037'
        ctx.fillRect(0, 0, w, h)
        ctx.strokeStyle = '#9ca3af'
        ctx.lineWidth = 3
        ctx.strokeRect(2, 2, w - 4, h - 4)
        ctx.fillStyle = '#ffffff'
        ctx.font = 'bold 26px "Microsoft YaHei", sans-serif'
        ctx.textAlign = 'left'
        ctx.fillText('TENGEN', 14, 34)
        ctx.fillStyle = '#cbd5e1'
        ctx.font = '13px sans-serif'
        ctx.textAlign = 'right'
        ctx.fillText('HR17B-400/30', w - 14, 32)
        // 参数表格行
        const rows = [
          ['Ue', 'AC 690V', 'Ie', '400 A'],
          ['Ui', '1000 V', 'Uimp', '8 kV'],
          ['Cat.', 'AC-22B', 'Freq', '50 Hz'],
        ]
        ctx.font = 'bold 13px monospace'
        rows.forEach((r, idx) => {
          const y0 = 50 + idx * 24
          ctx.fillStyle = '#475569'
          ctx.fillRect(12, y0, w - 24, 18)
          ctx.fillStyle = '#f8fafc'
          ctx.fillRect(46, y0 + 2, 74, 14)
          ctx.fillRect(w - 78, y0 + 2, 64, 14)
          ctx.fillStyle = '#e2e8f0'
          ctx.textAlign = 'left'
          ctx.fillText(r[0], 16, y0 + 14)
          ctx.fillText(r[2], w / 2 + 4, y0 + 14)
          ctx.fillStyle = '#0f172a'
          ctx.fillText(r[1], 50, y0 + 13)
          ctx.fillText(r[3], w - 74, y0 + 13)
        })
      },
      0,
      1.26,
      0.436,
      256
    )

    // 8. 中下部三颗圆形光学熔体检测窗（外红凸圈 + 亮银内环 + 暗色反光视窗）
    for (const wx of [-0.52, 0, 0.52]) {
      addCyl(lidPivot, 0.185, 0.195, 0.04, 24, redCoverMat, wx, 0.48, 0.375, Math.PI / 2, 0, 0, false)
      addCyl(lidPivot, 0.155, 0.155, 0.046, 24, silverMetalMat, wx, 0.48, 0.378, Math.PI / 2, 0, 0, false)
      addCyl(lidPivot, 0.135, 0.135, 0.052, 24, darkGlassMat, wx, 0.48, 0.381, Math.PI / 2, 0, 0, false)
    }

    // 9. 左下角白色二维码标识小贴纸
    addLabelDecal(
      lidPivot,
      0.34,
      0.13,
      0xf8fafc,
      (ctx, w, h) => {
        ctx.fillStyle = '#f8fafc'
        ctx.fillRect(0, 0, w, h)
        ctx.strokeStyle = '#cbd5e1'
        ctx.lineWidth = 2
        ctx.strokeRect(1, 1, w - 2, h - 2)
        // 左侧迷你二维码矩阵
        ctx.fillStyle = '#0f172a'
        const qSize = h - 12
        for (let r = 0; r < 6; r++) {
          for (let c = 0; c < 6; c++) {
            if ((r * 7 + c * 3) % 2 === 0 || (r < 2 && c < 2) || (r < 2 && c > 3) || (r > 3 && c < 2)) {
              ctx.fillRect(8 + c * (qSize / 6), 6 + r * (qSize / 6), qSize / 6 - 1, qSize / 6 - 1)
            }
          }
        }
        ctx.font = 'bold 12px monospace'
        ctx.textAlign = 'left'
        ctx.fillText('TENGEN', qSize + 14, h * 0.46)
        ctx.font = '10px monospace'
        ctx.fillStyle = '#475569'
        ctx.fillText('HR17B-400', qSize + 14, h * 0.78)
      },
      -0.66,
      0.12,
      0.375,
      160
    )

    addFloatingLabel(g, node, baseTop + 2.45)
  }

  // ==================== 18A-10. 熔断器式负荷开关 (sym_fuse_ql, FZRN25 10kV 红棕环氧真空负荷开关-熔断器组合) ====================
  else if (node.type === 'sym_fuse_ql') {
    const epoxyMat = makeMat(0x9e3422, { metalness: 0.08, roughness: 0.24 })
    const epoxyDarkMat = makeMat(0x7c2618, { metalness: 0.08, roughness: 0.3 })
    const porcelainMat = makeMat(0xf4f6f8, { metalness: 0.05, roughness: 0.22 })
    const chassisWhiteMat = makeMat(0xe5eaef, { metalness: 0.26, roughness: 0.42 })
    const galvSteelMat = makeMat(0xcbd3dc, { metalness: 0.7, roughness: 0.28 })
    const brushedAluMat = makeMat(0xdce2e8, { metalness: 0.84, roughness: 0.22 })
    const zincGoldMat = makeMat(0xc6b174, { metalness: 0.66, roughness: 0.32 })
    const copperBrassMat = makeMat(0xc88936, { metalness: 0.84, roughness: 0.24 })
    const darkShaftMat = makeMat(0x475569, { metalness: 0.76, roughness: 0.3 })
    const blackWireMat = makeMat(0x1e293b, { metalness: 0.15, roughness: 0.65 })
    const statusLedHex = node.props?.status === 'ALARM' ? 0xef4444 : isRunning ? 0x22c55e : 0xef4444
    const statusLedMat = makeMat(statusLedHex, { emissive: statusLedHex, emissiveIntensity: 0.85 })

    // 1. 后部白色金属安装背板框架与右侧延伸机构挂板
    addBox(g, 2.24, 1.98, 0.07, chassisWhiteMat, -0.22, baseTop + 1.56, -0.44)
    addBox(g, 2.24, 0.07, 0.26, chassisWhiteMat, -0.22, baseTop + 2.52, -0.34)
    addBox(g, 2.24, 0.07, 0.22, chassisWhiteMat, -0.22, baseTop + 0.62, -0.36)
    // 右侧白色斜角吊板 + 灰色铭牌 + 黑色柔性进线导管
    addBox(g, 0.06, 1.05, 0.56, chassisWhiteMat, 0.82, baseTop + 2.04, -0.2)
    const sideTag = addLabelDecal(
      g,
      0.24,
      0.32,
      0xdbe2ea,
      (ctx, dw, dh) => {
        ctx.fillStyle = '#e2e8f0'
        ctx.fillRect(0, 0, dw, dh)
        ctx.strokeStyle = '#64748b'
        ctx.lineWidth = 3
        ctx.strokeRect(2, 2, dw - 4, dh - 4)
        ctx.fillStyle = '#0f172a'
        ctx.font = 'bold 14px monospace'
        ctx.fillText('FZRN25A', 10, 26)
        ctx.font = '11px monospace'
        ctx.fillStyle = '#334155'
        ctx.fillText('12kV/125A', 10, 48)
        ctx.fillRect(10, 62, dw - 20, 4)
        ctx.fillRect(10, 76, dw - 30, 4)
      },
      0.855,
      baseTop + 1.88,
      -0.12,
      128
    )
    sideTag.rotation.y = Math.PI / 2
    // 顶部黑胶护套软管 & 铜压接环
    addCyl(g, 0.032, 0.032, 0.26, 10, blackWireMat, 0.9, baseTop + 2.32, 0.02, 0.8, 0, -0.4)
    addCyl(g, 0.045, 0.045, 0.06, 12, zincGoldMat, 0.86, baseTop + 2.38, -0.06, 0, 0, Math.PI / 2, false)

    // 横穿背板至右侧操动机构的主传动轴与接地联动圆轴
    for (const sy of [baseTop + 1.18, baseTop + 0.94, baseTop + 0.44]) {
      addCyl(g, 0.042, 0.042, 2.52, 14, brushedAluMat, 0.02, sy, -0.14, 0, 0, Math.PI / 2)
    }

    // 2. A/B/C 三相红棕环氧极柱 + 上伞裙 + 真空灭弧室 + 白色高压瓷熔断管 + 接地动刀
    const poleXs = [-1.08, -0.34, 0.4]
    for (const px of poleXs) {
      // 2a. 上部红棕环氧套管芯柱 + 4层锥形防污伞裙
      addCyl(g, 0.16, 0.21, 0.86, 20, epoxyMat, px, baseTop + 2.48, 0.06)
      for (let si = 0; si < 4; si++) {
        const sy = baseTop + 2.15 + si * 0.21
        const rBot = 0.34 - si * 0.024
        const rTop = rBot - 0.055
        addCyl(g, rTop, rBot, 0.075, 22, epoxyMat, px, sy, 0.06)
      }
      // 顶部倒角折弯紫铜/黄铜出线端子排及紧固螺栓
      addBox(g, 0.12, 0.035, 0.26, copperBrassMat, px, baseTop + 2.98, 0.1)
      addCyl(g, 0.032, 0.032, 0.09, 10, copperBrassMat, px, baseTop + 3.01, 0.18, 0, 0, 0, false)

      // 2b. 上下环氧罩之间的“C”字形背/侧结构连臂（前方敞开显露铝色真空灭弧室）
      addBox(g, 0.44, 0.22, 0.38, epoxyMat, px, baseTop + 1.98, 0.04)
      addBox(g, 0.16, 0.54, 0.28, epoxyMat, px - 0.16, baseTop + 1.62, -0.02)
      addBox(g, 0.38, 1.05, 0.24, epoxyMat, px, baseTop + 0.84, 0.02)
      // 侧板底角螺钉
      for (const bx of [-0.14, 0.14]) {
        addCyl(g, 0.022, 0.022, 0.26, 8, galvSteelMat, px + bx, baseTop + 0.42, 0.06, 0, 0, Math.PI / 2, false)
      }

      // 中部外露亮银铝壳圆柱形真空灭弧室 + 下方锥形环氧绝缘颈座
      addCyl(g, 0.12, 0.12, 0.42, 22, brushedAluMat, px, baseTop + 1.72, 0.15)
      addCyl(g, 0.135, 0.18, 0.22, 20, epoxyMat, px, baseTop + 1.44, 0.15)
      addBox(g, 0.26, 0.14, 0.26, epoxyDarkMat, px, baseTop + 1.32, 0.18)

      // 极柱后侧斜向带伞裙红色绝缘拉杆（随分合闸状态偏转摆动）
      const pushrodGroup = new THREE.Group()
      pushrodGroup.position.set(px, baseTop + 1.06, -0.18)
      pushrodGroup.rotation.x = isRunning ? -0.45 : -0.78
      g.add(pushrodGroup)
      addCyl(pushrodGroup, 0.068, 0.068, 0.46, 14, epoxyMat, 0, 0.2, 0)
      for (const ry of [0.08, 0.19, 0.3]) {
        addCyl(pushrodGroup, 0.105, 0.115, 0.045, 16, epoxyMat, 0, ry, 0)
      }

      // 2c. 正前方大号白色圆柱形高压限流瓷熔断器筒（带上下金属帽、弹簧卡箍、参数印字）
      const fuseZ = 0.31
      addCyl(g, 0.145, 0.145, 0.72, 24, porcelainMat, px, baseTop + 0.84, fuseZ)
      // 上下不锈钢金属帽
      addCyl(g, 0.158, 0.158, 0.14, 24, brushedAluMat, px, baseTop + 1.24, fuseZ)
      addCyl(g, 0.158, 0.158, 0.12, 24, brushedAluMat, px, baseTop + 0.44, fuseZ)
      // 顶部小型卡环与上下铁丝弹簧卡箍
      addCyl(g, 0.085, 0.085, 0.05, 16, galvSteelMat, px, baseTop + 1.33, fuseZ)
      addBox(g, 0.34, 0.018, 0.06, galvSteelMat, px, baseTop + 1.28, fuseZ + 0.14, false, false)
      addBox(g, 0.34, 0.018, 0.06, galvSteelMat, px, baseTop + 0.39, fuseZ + 0.14, false, false)
      // 瓷筒正面印字贴花
      addLabelDecal(
        g,
        0.16,
        0.5,
        0xf4f6f8,
        (ctx, dw, dh) => {
          ctx.fillStyle = '#f4f6f8'
          ctx.fillRect(0, 0, dw, dh)
          ctx.fillStyle = '#dc2626'
          ctx.fillRect(dw * 0.22, dh * 0.14, 8, dh * 0.24)
          ctx.font = 'bold 12px sans-serif'
          ctx.fillText('XRNT', dw * 0.38, dh * 0.26)
          ctx.fillStyle = '#1e293b'
          ctx.font = '10px monospace'
          ctx.fillText('12kV', dw * 0.24, dh * 0.5)
          ctx.fillText('125A', dw * 0.24, dh * 0.65)
          ctx.fillStyle = '#991b1b'
          ctx.font = '9px sans-serif'
          ctx.fillText('40kA', dw * 0.24, dh * 0.82)
        },
        px,
        baseTop + 0.84,
        fuseZ + 0.148,
        96
      )

      // 熔断器底托撞击脱扣盒 + 下伸镀银/铜排接线脚与双六角螺栓
      addBox(g, 0.16, 0.1, 0.2, epoxyDarkMat, px, baseTop + 0.34, 0.26)
      addBox(g, 0.12, 0.32, 0.045, brushedAluMat, px, baseTop + 0.18, 0.25)
      for (const by of [0.1, 0.21]) {
        addCyl(g, 0.032, 0.032, 0.08, 6, zincGoldMat, px, baseTop + by, 0.27, Math.PI / 2, 0, 0, false)
      }
      // 底部斜向镀银接地静/动刀片（合闸时向下分开，分闸时微抬示出状态变化）
      const earthBlade = addBox(g, 0.055, 0.22, 0.08, galvSteelMat, px, baseTop + 0.22, 0.08)
      earthBlade.rotation.x = isRunning ? -0.45 : 0.25
    }

    // 底部右侧接地开关联动连杆与微型辅助接线小支架
    addBox(g, 1.56, 0.04, 0.06, galvSteelMat, 0.06, baseTop + 0.32, -0.02)
    addBox(g, 0.16, 0.18, 0.12, galvSteelMat, 0.86, baseTop + 0.3, -0.02)

    // 3. 右侧弹簧操动机构齿轮箱（黄锌钢板、双啮合齿轮、驱动电机与二次端子排）
    const mechX = 1.02
    addBox(g, 0.04, 0.96, 0.56, zincGoldMat, mechX - 0.16, baseTop + 0.92, 0.04)
    addBox(g, 0.04, 0.96, 0.56, zincGoldMat, mechX + 0.14, baseTop + 0.92, 0.04)
    addBox(g, 0.34, 0.28, 0.26, darkShaftMat, mechX, baseTop + 1.18, -0.02)
    // 储能小电机盒
    addBox(g, 0.22, 0.24, 0.24, galvSteelMat, mechX, baseTop + 1.28, 0.18)
    // 上下双啮合铜金齿轮（齿轮本体 + 外缘齿牙块）
    const gears = [
      { y: baseTop + 1.38, r: 0.115, teeth: 14 },
      { y: baseTop + 1.17, r: 0.095, teeth: 12 },
    ]
    for (const gr of gears) {
      addCyl(g, gr.r, gr.r, 0.055, 20, zincGoldMat, mechX + 0.175, gr.y, 0.2, 0, 0, Math.PI / 2)
      addCyl(g, 0.038, 0.038, 0.075, 12, brushedAluMat, mechX + 0.185, gr.y, 0.2, 0, 0, Math.PI / 2, false)
      for (let ti = 0; ti < gr.teeth; ti++) {
        const ang = (ti / gr.teeth) * Math.PI * 2
        const tooth = new THREE.Mesh(new THREE.BoxGeometry(0.048, 0.024, 0.024), zincGoldMat)
        tooth.position.set(mechX + 0.175, gr.y + Math.sin(ang) * gr.r, 0.2 + Math.cos(ang) * gr.r)
        tooth.rotation.x = -ang
        g.add(tooth)
      }
    }
    // 储能大凸轮盘 & 内部黑色储能弹簧筒
    addCyl(g, 0.17, 0.17, 0.08, 22, zincGoldMat, mechX, baseTop + 0.9, 0.08, 0, 0, Math.PI / 2)
    addCyl(g, 0.085, 0.085, 0.42, 16, darkShaftMat, mechX - 0.06, baseTop + 0.72, -0.14, 0.35, 0, 0)

    // 中上部二次辅助接线端子排 + 黄色线号牌 + 灰色波纹导线管
    addBox(g, 0.18, 0.14, 0.34, darkShaftMat, mechX + 0.12, baseTop + 1.72, 0.06)
    addBox(g, 0.05, 0.1, 0.28, makeMat(0xfacc15, { roughness: 0.4 }), mechX + 0.2, baseTop + 1.72, 0.08)
    addCyl(g, 0.036, 0.036, 0.42, 10, galvSteelMat, mechX - 0.06, baseTop + 1.56, 0.04, 0, 0, Math.PI / 2)

    // 4. 最右侧竖立不锈钢/镀锌前置操动面板（带一次模拟接线图、分合闸指示灯与双操作孔）
    const panelX = 1.4
    const panelZ = 0.32
    addBox(g, 0.26, 1.08, 0.28, galvSteelMat, panelX, baseTop + 0.66, panelZ - 0.06)
    addBox(g, 0.14, 1.08, 0.24, zincGoldMat, panelX - 0.12, baseTop + 0.66, panelZ - 0.08)
    // 面板双操作主轴圆座与六角轴头
    for (const py of [baseTop + 0.94, baseTop + 0.68]) {
      addCyl(g, 0.055, 0.055, 0.05, 16, zincGoldMat, panelX, py, panelZ + 0.09, Math.PI / 2, 0, 0, false)
      addCyl(g, 0.025, 0.025, 0.08, 6, darkShaftMat, panelX, py, panelZ + 0.1, Math.PI / 2, 0, 0, false)
    }
    // 面板侧面分/合状态指示窗（联动 statusLedMat）
    addBox(g, 0.03, 0.09, 0.04, statusLedMat, panelX - 0.19, baseTop + 0.72, panelZ - 0.06, false, false)
    // 面板正面一次接线示意图贴花
    addLabelDecal(
      g,
      0.24,
      1.02,
      0xdce2e8,
      (ctx, dw, dh) => {
        ctx.fillStyle = '#dce2e8'
        ctx.fillRect(0, 0, dw, dh)
        ctx.strokeStyle = '#64748b'
        ctx.lineWidth = 3
        ctx.strokeRect(2, 2, dw - 4, dh - 4)
        // 右上角红蓝徽标
        ctx.fillStyle = '#dc2626'
        ctx.fillRect(dw - 34, 10, 24, 12)
        // 一次模拟线图
        ctx.strokeStyle = '#334155'
        ctx.lineWidth = 3
        ctx.beginPath()
        ctx.moveTo(dw * 0.5, 24)
        ctx.lineTo(dw * 0.5, dh * 0.74)
        ctx.stroke()
        // 分合指示徽章
        ctx.fillStyle = isRunning ? '#16a34a' : '#dc2626'
        ctx.fillRect(dw * 0.26, dh * 0.42, dw * 0.48, 22)
        ctx.fillStyle = '#ffffff'
        ctx.font = 'bold 13px monospace'
        ctx.textAlign = 'center'
        ctx.fillText(isRunning ? 'ON' : 'OFF', dw * 0.5, dh * 0.42 + 16)
        ctx.fillStyle = '#334155'
        ctx.font = 'bold 11px sans-serif'
        ctx.fillText('FZRN25A', dw * 0.5, dh * 0.9)
      },
      panelX,
      baseTop + 0.66,
      panelZ + 0.085,
      128
    )

    addFloatingLabel(g, node, baseTop + 3.22)
  }

  // ==================== 18A-11. 双绕组变压器 (sym_two_winding_tx, 复用统一油浸式变压器建模) ====================
  else if (node.type === 'sym_two_winding_tx') {
    buildOilImmersedTransformer(g, node, baseTop, isRunning)
  }

  // ==================== 18A-12. 熔断器 (sym_fuse, Eaton Bussmann DIN 00 高速方形刀型熔断器) ====================
  else if (node.type === 'sym_fuse') {
    const isAlarm = node.props?.status === 'ALARM'
    const ceramicMat = makeMat(0xf1ede0, { metalness: 0.04, roughness: 0.36 })
    const steelPlateMat = makeMat(0xcbd3dc, { metalness: 0.8, roughness: 0.25 })
    const bladeMat = makeMat(0xd5dde5, { metalness: 0.85, roughness: 0.22 })
    const screwMat = makeMat(0xdbe2ea, { metalness: 0.86, roughness: 0.2 })
    const slotDarkMat = makeMat(0x475569, { metalness: 0.4, roughness: 0.55 })
    const whiteClipMat = makeMat(0xf8fafc, { roughness: 0.35 })
    const redIndMat = makeMat(isAlarm ? 0xef4444 : 0xb91c1c, {
      metalness: 0.1,
      roughness: 0.28,
      emissive: isAlarm ? 0xef4444 : 0x000000,
      emissiveIntensity: isAlarm ? 0.65 : 0,
    })

    // 1. 底部与顶部锻造倒圆边刀型触头（底部触头落在 baseTop 上）
    const addKnifeBlade = (cy, h) => {
      addBox(g, 0.22, h, 0.34, bladeMat, 0, cy, 0)
      addCyl(g, 0.11, 0.11, h, 14, bladeMat, 0, cy, 0.17)
      addCyl(g, 0.11, 0.11, h, 14, bladeMat, 0, cy, -0.17)
    }
    addKnifeBlade(baseTop + 0.18, 0.36)
    addKnifeBlade(baseTop + 1.98, 0.4)

    // 2. 底部与顶部金属端盖板（含前后带 U 型凹槽的拔插抓耳 + 四角十字沉头螺钉）
    const bodyBotY = baseTop + 0.4
    const bodyH = 1.32
    const bodyTopY = bodyBotY + bodyH
    for (const py of [bodyBotY - 0.025, bodyTopY + 0.025]) {
      addBox(g, 1.02, 0.055, 1.08, steelPlateMat, 0, py, 0)
      // 前/后熔断器操作抓耳（左右双叉片形成中心缺口）
      for (const sideZ of [0.64, -0.64]) {
        addBox(g, 0.13, 0.04, 0.22, steelPlateMat, -0.15, py, sideZ)
        addBox(g, 0.13, 0.04, 0.22, steelPlateMat, 0.15, py, sideZ)
        addBox(g, 0.24, 0.04, 0.08, steelPlateMat, 0, py, sideZ > 0 ? 0.56 : -0.56)
      }
    }
    // 顶部四角平头螺钉 + 十字凹槽 + 右侧白色塑料卡扣 + 前端红色熔断指示钮
    for (const sx of [-0.34, 0.34]) {
      for (const sz of [-0.36, 0.36]) {
        addCyl(g, 0.068, 0.072, 0.042, 16, screwMat, sx, bodyTopY + 0.065, sz)
        addBox(g, 0.07, 0.012, 0.016, slotDarkMat, sx, bodyTopY + 0.086, sz, false, false)
        addBox(g, 0.016, 0.012, 0.07, slotDarkMat, sx, bodyTopY + 0.086, sz, false, false)
      }
    }
    addBox(g, 0.05, 0.055, 0.16, whiteClipMat, 0.515, bodyTopY + 0.01, 0.02, false, false)
    // 顶部红色机械指示按钮与垫圈（ALARM 时向上弹出并亮红提示）
    addCyl(g, 0.095, 0.095, 0.024, 18, screwMat, 0, bodyTopY + 0.056, 0.36, 0, 0, 0, false)
    addCyl(g, 0.062, 0.062, isAlarm ? 0.075 : 0.032, 16, redIndMat, 0, bodyTopY + (isAlarm ? 0.088 : 0.066), 0.36, 0, 0, 0, false)

    // 3. 米白色块状陶瓷绝缘外壳主体 + 略缩进圆润角边视觉
    addBox(g, 1.06, bodyH, 1.12, ceramicMat, 0, bodyBotY + bodyH / 2, 0)

    // 4. 正面 EATON BUSSMANN 170M2698 标签贴纸
    addLabelDecal(
      g,
      0.86,
      1.18,
      0xf8fafc,
      (ctx, dw, ch) => {
        ctx.fillStyle = '#f8fafc'
        ctx.fillRect(0, 0, dw, ch)
        ctx.fillStyle = '#111827'
        ctx.textAlign = 'center'
        ctx.font = '900 36px sans-serif'
        ctx.fillText('EATON', dw * 0.48, 44)
        ctx.font = 'bold 20px sans-serif'
        ctx.fillText('BUSSMANN', dw * 0.46, 70)
        ctx.font = '15px sans-serif'
        ctx.fillText('SERIES', dw * 0.62, 88)
        ctx.font = 'bold 24px monospace'
        ctx.fillText('170M2698', dw * 0.48, 118)
        ctx.font = 'bold 17px sans-serif'
        ctx.fillText('63A   690V~', dw * 0.5, 144)
        ctx.font = '18px sans-serif'
        ctx.fillText('High Speed', dw * 0.48, 174)
        ctx.fillText('Full Range', dw * 0.48, 196)
        ctx.font = '900 30px sans-serif'
        ctx.fillText('EAC CE', dw * 0.48, 234)
        // 熔断器 IEC 小图标
        ctx.strokeStyle = '#111827'
        ctx.lineWidth = 3
        ctx.strokeRect(dw * 0.36, 248, 26, 10)
        ctx.beginPath()
        ctx.moveTo(dw * 0.24, 253)
        ctx.lineTo(dw * 0.72, 253)
        ctx.stroke()
        ctx.font = 'bold 22px sans-serif'
        ctx.fillText('DIN 00', dw * 0.48, 286)
        ctx.font = 'bold 15px monospace'
        ctx.fillText('2.3294mΩ(21°C)', dw * 0.48, 308)
        ctx.fillText('INDIA', dw * 0.48, 328)
        ctx.font = '13px monospace'
        ctx.fillText('220303/OA003S', dw * 0.48, 346)
      },
      -0.02,
      bodyBotY + bodyH / 2,
      0.566,
      256
    )

    // 右侧转折延伸认证贴纸（UKCA + 环保警示图标 + 电工安全标识）
    const rightSticker = addLabelDecal(
      g,
      0.34,
      1.18,
      0xf8fafc,
      (ctx, dw, ch) => {
        ctx.fillStyle = '#f8fafc'
        ctx.fillRect(0, 0, dw, ch)
        ctx.fillStyle = '#111827'
        ctx.textAlign = 'center'
        ctx.font = '900 28px sans-serif'
        ctx.fillText('UK', dw * 0.5, 52)
        ctx.fillText('CA', dw * 0.5, 80)
        // 禁止丢弃环保桶图标
        ctx.strokeStyle = '#111827'
        ctx.lineWidth = 3
        ctx.strokeRect(dw * 0.28, 120, dw * 0.44, 48)
        ctx.beginPath()
        ctx.moveTo(dw * 0.2, 114)
        ctx.lineTo(dw * 0.8, 174)
        ctx.moveTo(dw * 0.8, 114)
        ctx.lineTo(dw * 0.2, 174)
        ctx.stroke()
        ctx.fillRect(dw * 0.3, 184, dw * 0.4, 10)
        // 八边形安全警示人像框
        ctx.beginPath()
        ctx.arc(dw * 0.5, 252, 28, 0, Math.PI * 2)
        ctx.stroke()
        ctx.fillRect(dw * 0.38, 240, dw * 0.24, 24)
      },
      0.535,
      bodyBotY + bodyH / 2,
      0.35,
      128
    )
    rightSticker.rotation.y = Math.PI / 2

    addFloatingLabel(g, node, baseTop + 2.38)
  }

  // ==================== 18A-13. 高压避雷器 (sym_hv_arrester, 三相红橙硅橡胶五伞裙金属帽氧化锌避雷器柱组) ====================
  else if (node.type === 'sym_hv_arrester') {
    const bodyRedMat = makeMat(0xd9381e, { metalness: 0.08, roughness: 0.24 })
    const rimCapMat = makeMat(0xdedbd0, { metalness: 0.86, roughness: 0.18 })
    const plateMat = makeMat(0x88929e, { metalness: 0.72, roughness: 0.34 })
    const brassNutMat = makeMat(0xc5a86b, { metalness: 0.82, roughness: 0.26 })

    const addThreadedEnd = (px, dir, yBase) => {
      // 上下端部紧固垫片、双六角铜螺母与带螺纹环的全丝杆
      addCyl(g, 0.175, 0.175, 0.016, 22, plateMat, px, yBase + dir * 0.008, 0, 0, 0, 0, false)
      addCyl(g, 0.088, 0.088, 0.018, 18, brassNutMat, px, yBase + dir * 0.025, 0, 0, 0, 0, false)
      addCyl(g, 0.072, 0.072, 0.042, 6, brassNutMat, px, yBase + dir * 0.056, 0)
      addCyl(g, 0.072, 0.072, 0.042, 6, brassNutMat, px, yBase + dir * 0.104, 0)
      addCyl(g, 0.036, 0.036, 0.26, 14, brassNutMat, px, yBase + dir * 0.13, 0)
      for (const dy of [0.16, 0.185, 0.21, 0.235]) {
        addCyl(g, 0.043, 0.043, 0.011, 14, brassNutMat, px, yBase + dir * dy, 0, 0, 0, 0, false)
      }
    }

    for (const px of [-0.94, 0, 0.94]) {
      // 1. 底部与顶部香槟银亮面金属端帽
      addCyl(g, 0.195, 0.195, 0.1, 24, rimCapMat, px, baseTop + 0.3, 0)
      addCyl(g, 0.195, 0.195, 0.1, 24, rimCapMat, px, baseTop + 1.89, 0)

      // 2. 红橙色高光硅橡胶芯棒主体与 5 层宽碟形伞裙
      addCyl(g, 0.185, 0.185, 1.56, 26, bodyRedMat, px, baseTop + 1.1, 0)
      for (let si = 0; si < 5; si++) {
        const sy = baseTop + 0.56 + si * 0.26
        addCyl(g, 0.185, 0.4, 0.068, 28, bodyRedMat, px, sy, 0)
        addCyl(g, 0.4, 0.382, 0.022, 28, bodyRedMat, px, sy - 0.045, 0)
      }

      // 3. 上下端螺纹导杆与双层六角黄铜螺母（下导杆直达 baseTop）
      addThreadedEnd(px, 1, baseTop + 1.94)
      addThreadedEnd(px, -1, baseTop + 0.26)
    }

    addFloatingLabel(g, node, baseTop + 2.42)
  }

  // ==================== 18B-0. 2D 一次设备电气符号：直线 (sym_line，3D 同步显示为一根线并支持手动调长宽高) ====================
  else if (node.type === 'sym_line') {
    const { isHoriz, len3d, w3d, h3d, elev3d } = resolveSymLine3DMetrics(node)
    const rawColor = String(node.color || '').trim()
    const lower = rawColor.toLowerCase()
    const isDefaultInk = !lower || lower === '#334155' || lower === '#1e293b' || lower === '#0f172a'
    const resolvedHex =
      node.props?.status === 'ALARM'
        ? '#ef4444'
        : node.props?.status === 'STOPPED'
          ? th.isDark
            ? '#94a3b8'
            : '#64748b'
          : isDefaultInk
            ? th.isDark
              ? '#e2e8f0'
              : '#1e293b'
            : rawColor
    const activeHex = props.selectedId === node.id ? '#facc15' : resolvedHex
    const lineMat = makeMat(activeHex, {
      metalness: 0,
      roughness: 1,
      emissive: activeHex,
      emissiveIntensity: 0.92
    })
    const lineBasicMat = new THREE.LineBasicMaterial({ color: activeHex })
    const dashPatterns = {
      dashed: [0.55, 0.32],
      dashdot: [0.72, 0.24, 0.2, 0.24],
      dotted: [0.16, 0.26]
    }
    const pattern = dashPatterns[node.props?.dashStyle || 'solid']
    const centerY = h3d <= 0.12 ? elev3d : elev3d + (h3d - 0.03) * 0.5
    const segVerts = []
    const addSegment = (a, b) => {
      const segLen = b - a
      if (segLen <= 0.01) return
      const mid = (a + b) / 2
      addBox(
        g,
        isHoriz ? segLen : w3d,
        h3d,
        isHoriz ? w3d : segLen,
        lineMat,
        isHoriz ? mid : 0,
        centerY,
        isHoriz ? 0 : mid,
        false,
        false
      )
      segVerts.push(isHoriz ? a : 0, centerY, isHoriz ? 0 : a, isHoriz ? b : 0, centerY, isHoriz ? 0 : b)
    }

    if (!pattern) {
      addSegment(-len3d / 2, len3d / 2)
    } else {
      let cur = -len3d / 2
      let idx = 0
      while (cur < len3d / 2 - 0.02) {
        const segLen = Math.min(pattern[idx % pattern.length], len3d / 2 - cur)
        if (idx % 2 === 0 && segLen > 0.02) {
          addSegment(cur, cur + segLen)
        }
        cur += segLen
        idx++
      }
    }

    if (segVerts.length > 0) {
      const lineGeo = new THREE.BufferGeometry()
      lineGeo.setAttribute('position', new THREE.Float32BufferAttribute(segVerts, 3))
      g.add(new THREE.LineSegments(lineGeo, lineBasicMat))
    }

    if (node.rotation) {
      g.rotation.y = -((Number(node.rotation) || 0) * Math.PI) / 180
    }
    deviceSelectionMap.set(node.id, { barMat: lineMat, lineBasicMat, accentHex: resolvedHex })
  }

  // ==================== 18B. 2D 一次设备标准电气符号 3D 立式铭牌单元 ====================
  else if (isPrimary2DSymbol(node.type)) {
    const spec = getNormalizedDeviceSpec(node) || { w: 1.65, d: 0.36, h: 1.85 }
    const pw = spec.w
    const ph = spec.h
    const pd = spec.d
    const frameMat = makeMat(0x334155, { metalness: 0.58, roughness: 0.34 })
    const postMat = makeMat(0x64748b, { metalness: 0.68, roughness: 0.32 })
    const ceramicMat = makeMat(0x7c2d12, { metalness: 0.16, roughness: 0.28 })
    const copperMat = makeMat(0xd97706, { metalness: 0.85, roughness: 0.22 })
    const panelWhiteMat = makeMat(0xf8fafc, { metalness: 0.08, roughness: 0.42 })
    const isSw = isPrimary2DSwitch(node.type)
    const ledHex = node.props?.status === 'ALARM' ? 0xef4444 : isSw ? (isRunning ? 0xef4444 : 0x64748b) : isRunning ? 0x22c55e : 0x94a3b8
    const ledMat = makeMat(ledHex, { emissive: ledHex, emissiveIntensity: 0.85 })

    // 双立柱支架 + 底部安装法兰
    for (const sx of [-pw * 0.34, pw * 0.34]) {
      addBox(g, 0.14, 0.42, 0.18, postMat, sx, baseTop + 0.21, 0)
      addBox(g, 0.26, 0.06, 0.34, frameMat, sx, baseTop + 0.03, 0)
    }
    const panelBaseY = baseTop + 0.36
    const panelMidY = panelBaseY + ph * 0.5
    // 外框壳体 + 洁白搪瓷正面面板 + 顶部状态指示灯带
    addBox(g, pw, ph, pd, frameMat, 0, panelMidY, 0)
    addBox(g, pw - 0.12, ph - 0.12, 0.04, panelWhiteMat, 0, panelMidY, pd * 0.5 + 0.004)
    addBox(g, pw - 0.18, 0.055, 0.06, ledMat, 0, panelBaseY + ph - 0.045, pd * 0.5 + 0.012)

    // 顶部/底部陶瓷绝缘套管与铜接线端子
    addCyl(g, 0.065, 0.085, 0.28, 12, ceramicMat, 0, panelBaseY + ph + 0.14, 0)
    addCyl(g, 0.032, 0.032, 0.14, 10, copperMat, 0, panelBaseY + ph + 0.33, 0)
    if (node.type === 'sym_split_reactor') {
      for (const bx of [-pw * 0.32, pw * 0.32]) {
        addCyl(g, 0.055, 0.072, 0.22, 12, ceramicMat, bx, panelBaseY - 0.11, 0)
        addCyl(g, 0.028, 0.028, 0.1, 10, copperMat, bx, panelBaseY - 0.24, 0)
      }
    } else if (node.type !== 'sym_ac_generator') {
      addCyl(g, 0.06, 0.075, 0.22, 12, ceramicMat, 0, panelBaseY - 0.11, 0)
      addCyl(g, 0.03, 0.03, 0.1, 10, copperMat, 0, panelBaseY - 0.24, 0)
    }

    // 正面高清 Canvas 2D 标准电气符号绘制
    const defaultCodeTable = {
      sym_qf: 'QF',
      sym_qs: 'QS',
      sym_ql: 'QL',
      sym_fuse_ql: 'Q',
      sym_fuse_qs: 'Q',
      sym_dropout_fuse: 'FU',
      sym_fuse: 'FU',
      sym_arrester: 'F',
      sym_hv_arrester: 'L',
      sym_reactor: 'L',
      sym_split_reactor: 'L',
      sym_ac_generator: 'G',
      sym_two_winding_tx: 'T',
      sym_other_load: '',
      sym_kitchen_load: ''
    }
    const showCodeBadge = resolvePrimarySymbolCodeVisible(node, props.canvasConfig?.showPrimarySymbolCode)
    const codeText = showCodeBadge ? (node.props?.symbolCode || defaultCodeTable[node.type] || '') : ''
    const ink = node.props?.status === 'ALARM' ? '#dc2626' : isSw && isRunning ? '#dc2626' : '#1e293b'
    addLabelDecal(
      g,
      pw - 0.16,
      ph - 0.18,
      '#ffffff',
      (ctx, dw, dh) => {
        ctx.fillStyle = '#ffffff'
        ctx.fillRect(0, 0, dw, dh)
        ctx.strokeStyle = '#cbd5e1'
        ctx.lineWidth = Math.max(2, dw * 0.008)
        ctx.strokeRect(4, 4, dw - 8, dh - 8)

        const cx = dw * 0.5
        const topY = dh * 0.07
        const botY = dh * 0.72
        const lw = Math.max(4, dw * 0.022)
        ctx.strokeStyle = ink
        ctx.fillStyle = ink
        ctx.lineWidth = lw
        ctx.lineCap = 'square'
        ctx.lineJoin = 'miter'

        const drawSwitchHead = (headKind) => {
          const contactY = dh * 0.29
          const hingeY = dh * 0.53
          const bladeLen = hingeY - contactY
          ctx.beginPath()
          ctx.moveTo(cx, topY)
          ctx.lineTo(cx, contactY)
          ctx.moveTo(cx, hingeY)
          ctx.lineTo(cx, botY)
          ctx.stroke()

          if (headKind === 'x') {
            const d = dw * 0.055
            ctx.beginPath()
            ctx.moveTo(cx - d, contactY - d)
            ctx.lineTo(cx + d, contactY + d)
            ctx.moveTo(cx + d, contactY - d)
            ctx.lineTo(cx - d, contactY + d)
            ctx.stroke()
          } else {
            const bw = dw * 0.07
            ctx.beginPath()
            ctx.moveTo(cx - bw, contactY)
            ctx.lineTo(cx + bw, contactY)
            ctx.stroke()
          }

          ctx.save()
          ctx.translate(cx, hingeY)
          if (!isRunning) ctx.rotate((-43 * Math.PI) / 180)
          ctx.beginPath()
          ctx.moveTo(0, 0)
          ctx.lineTo(0, -bladeLen)
          ctx.stroke()
          if (['sym_fuse_ql', 'sym_fuse_qs', 'sym_dropout_fuse'].includes(node.type)) {
            const fw = dw * 0.088
            const fh = bladeLen * 0.64
            ctx.lineWidth = lw * 0.72
            ctx.strokeRect(-fw / 2, -bladeLen * 0.84, fw, fh)
            ctx.lineWidth = lw
          }
          ctx.restore()

          if (headKind === 't_circle') {
            const cr = dw * 0.03
            ctx.beginPath()
            ctx.arc(cx, contactY + cr + lw * 0.4, cr, 0, Math.PI * 2)
            ctx.fillStyle = '#ffffff'
            ctx.fill()
            ctx.lineWidth = lw * 0.75
            ctx.stroke()
            ctx.lineWidth = lw
            ctx.fillStyle = ink
          }

          if (node.type === 'sym_dropout_fuse') {
            const ax1 = cx - dw * 0.14
            const ay1 = hingeY - dh * 0.03
            const ax2 = cx - dw * 0.26
            const ay2 = hingeY + dh * 0.09
            ctx.beginPath()
            ctx.moveTo(ax1, ay1)
            ctx.lineTo(ax2 + 6, ay2 - 6)
            ctx.stroke()
            ctx.beginPath()
            ctx.moveTo(ax2, ay2)
            ctx.lineTo(ax2 + dw * 0.055, ay2 - dh * 0.015)
            ctx.lineTo(ax2 + dw * 0.015, ay2 - dh * 0.055)
            ctx.closePath()
            ctx.fill()
          }
        }

        if (node.type === 'sym_qf') drawSwitchHead('x')
        else if (node.type === 'sym_qs' || node.type === 'sym_fuse_qs' || node.type === 'sym_dropout_fuse') drawSwitchHead('t')
        else if (node.type === 'sym_ql' || node.type === 'sym_fuse_ql') drawSwitchHead('t_circle')
        else if (node.type === 'sym_fuse') {
          ctx.beginPath()
          ctx.moveTo(cx, topY)
          ctx.lineTo(cx, botY)
          ctx.stroke()
          ctx.strokeRect(cx - dw * 0.09, dh * 0.18, dw * 0.18, dh * 0.42)
        } else if (node.type === 'sym_arrester') {
          ctx.beginPath()
          ctx.moveTo(cx, topY)
          ctx.lineTo(cx, dh * 0.38)
          ctx.moveTo(cx, dh * 0.6)
          ctx.lineTo(cx, botY)
          ctx.stroke()
          ctx.strokeRect(cx - dw * 0.09, dh * 0.18, dw * 0.18, dh * 0.42)
          ctx.beginPath()
          ctx.moveTo(cx - dw * 0.05, dh * 0.35)
          ctx.lineTo(cx + dw * 0.05, dh * 0.35)
          ctx.lineTo(cx, dh * 0.49)
          ctx.closePath()
          ctx.fill()
        } else if (node.type === 'sym_hv_arrester') {
          ctx.beginPath()
          ctx.moveTo(cx, topY)
          ctx.lineTo(cx, dh * 0.29)
          ctx.moveTo(cx, dh * 0.49)
          ctx.lineTo(cx, dh * 0.62)
          ctx.moveTo(cx - dw * 0.14, dh * 0.62)
          ctx.lineTo(cx + dw * 0.14, dh * 0.62)
          ctx.moveTo(cx - dw * 0.09, dh * 0.66)
          ctx.lineTo(cx + dw * 0.09, dh * 0.66)
          ctx.moveTo(cx - dw * 0.04, dh * 0.7)
          ctx.lineTo(cx + dw * 0.04, dh * 0.7)
          ctx.stroke()
          ctx.strokeRect(cx - dw * 0.085, dh * 0.18, dw * 0.17, dh * 0.31)
          ctx.beginPath()
          ctx.moveTo(cx - dw * 0.05, dh * 0.29)
          ctx.lineTo(cx + dw * 0.05, dh * 0.29)
          ctx.lineTo(cx, dh * 0.43)
          ctx.closePath()
          ctx.stroke()
        } else if (node.type === 'sym_reactor') {
          const r = dw * 0.18
          const ry = dh * 0.38
          ctx.beginPath()
          ctx.moveTo(cx, topY)
          ctx.lineTo(cx, ry - r)
          ctx.arc(cx, ry, r, -Math.PI / 2, 0, true)
          ctx.lineTo(cx, ry)
          ctx.lineTo(cx, botY)
          ctx.stroke()
        } else if (node.type === 'sym_split_reactor') {
          const R = dw * 0.22
          const r = dw * 0.1
          const ay = dh * 0.42
          const legL = cx - R - r * 0.95
          const legR = cx + R + r * 0.95
          ctx.beginPath()
          ctx.moveTo(cx, topY)
          ctx.lineTo(cx, ay - R)
          ctx.stroke()
          ctx.beginPath()
          ctx.arc(cx, ay, R, Math.PI, 0, false)
          ctx.stroke()
          ctx.beginPath()
          ctx.arc(cx - R + r, ay, r, Math.PI, Math.PI / 2, true)
          ctx.lineTo(cx - R + r, ay)
          ctx.lineTo(legL, ay)
          ctx.lineTo(legL, botY)
          ctx.stroke()
          ctx.beginPath()
          ctx.arc(cx + R - r, ay, r, 0, Math.PI / 2, false)
          ctx.lineTo(cx + R - r, ay)
          ctx.lineTo(legR, ay)
          ctx.lineTo(legR, botY)
          ctx.stroke()
        } else if (node.type === 'sym_ac_generator') {
          const r = dw * 0.2
          const cy = dh * 0.42
          ctx.beginPath()
          ctx.moveTo(cx, topY)
          ctx.lineTo(cx, cy - r)
          ctx.stroke()
          ctx.beginPath()
          ctx.arc(cx, cy, r, 0, Math.PI * 2)
          ctx.stroke()
          ctx.beginPath()
          ctx.moveTo(cx - r * 0.68, cy)
          ctx.bezierCurveTo(cx - r * 0.42, cy - r * 0.56, cx - r * 0.14, cy - r * 0.56, cx, cy)
          ctx.bezierCurveTo(cx + r * 0.14, cy + r * 0.56, cx + r * 0.42, cy + r * 0.56, cx + r * 0.68, cy)
          ctx.stroke()
        } else if (node.type === 'sym_two_winding_tx') {
          const r = dw * 0.155
          const cy1 = dh * 0.31
          const cy2 = dh * 0.51
          ctx.beginPath()
          ctx.moveTo(cx, topY)
          ctx.lineTo(cx, cy1 - r)
          ctx.moveTo(cx, cy2 + r)
          ctx.lineTo(cx, botY)
          ctx.stroke()
          ctx.beginPath()
          ctx.arc(cx, cy1, r, 0, Math.PI * 2)
          ctx.stroke()
          ctx.beginPath()
          ctx.arc(cx, cy2, r, 0, Math.PI * 2)
          ctx.stroke()
        } else if (node.type === 'sym_other_load') {
          const bw = dw * 0.58
          const bh = dh * 0.48
          const bx = cx - bw / 2
          const by = dh * 0.16
          ctx.fillStyle = ink
          ctx.beginPath()
          ctx.roundRect(bx, by, bw, bh, dw * 0.06)
          ctx.fill()
          ctx.fillStyle = '#ffffff'
          ctx.beginPath()
          ctx.roundRect(bx + bw * 0.12, by + bh * 0.14, bw * 0.76, bh * 0.48, dw * 0.03)
          ctx.fill()
          ctx.fillStyle = ink
          ctx.beginPath()
          ctx.moveTo(cx - bw * 0.14, by + bh * 0.2)
          ctx.lineTo(cx - bw * 0.28, by + bh * 0.38)
          ctx.lineTo(cx - bw * 0.18, by + bh * 0.38)
          ctx.lineTo(cx - bw * 0.22, by + bh * 0.54)
          ctx.lineTo(cx - bw * 0.06, by + bh * 0.34)
          ctx.lineTo(cx - bw * 0.16, by + bh * 0.34)
          ctx.closePath()
          ctx.fill()
          ctx.strokeStyle = ink
          ctx.lineWidth = lw * 0.85
          ctx.beginPath()
          ctx.arc(cx + bw * 0.14, by + bh * 0.44, bw * 0.14, Math.PI, 0, false)
          ctx.stroke()
          ctx.beginPath()
          ctx.moveTo(cx + bw * 0.13, by + bh * 0.46)
          ctx.lineTo(cx + bw * 0.22, by + bh * 0.24)
          ctx.stroke()
          ctx.fillStyle = '#ffffff'
          for (const dx of [-bw * 0.22, 0, bw * 0.22]) {
            ctx.beginPath()
            ctx.arc(cx + dx, by + bh * 0.8, bw * 0.052, 0, Math.PI * 2)
            ctx.fill()
          }
        } else if (node.type === 'sym_kitchen_load') {
          const bw = dw * 0.56
          const bh = dh * 0.24
          const bx = cx - bw / 2
          const by = dh * 0.4
          ctx.strokeStyle = ink
          ctx.lineWidth = lw * 0.9
          ctx.strokeRect(bx, by, bw, bh)
          ctx.fillStyle = ink
          for (const dx of [-bw * 0.25, 0, bw * 0.25]) {
            ctx.beginPath()
            ctx.arc(cx + dx, by + bh * 0.5, bw * 0.055, 0, Math.PI * 2)
            ctx.fill()
          }
          ctx.beginPath()
          ctx.moveTo(bx + bw * 0.2, by + bh)
          ctx.lineTo(bx + bw * 0.2, by + bh + dh * 0.07)
          ctx.moveTo(bx + bw * 0.8, by + bh)
          ctx.lineTo(bx + bw * 0.8, by + bh + dh * 0.07)
          ctx.stroke()
          ctx.beginPath()
          ctx.moveTo(bx + bw * 0.2, by)
          ctx.lineTo(bx + bw * 0.2, by - dh * 0.18)
          ctx.arc(bx + bw * 0.32, by - dh * 0.18, bw * 0.12, Math.PI, 0, false)
          ctx.lineTo(bx + bw * 0.44, by - dh * 0.14)
          ctx.stroke()
          ctx.beginPath()
          ctx.moveTo(cx + bw * 0.2, by - dh * 0.25)
          ctx.lineTo(cx + bw * 0.04, by - dh * 0.13)
          ctx.lineTo(cx + bw * 0.16, by - dh * 0.13)
          ctx.lineTo(cx + bw * 0.1, by - dh * 0.03)
          ctx.lineTo(cx + bw * 0.3, by - dh * 0.16)
          ctx.lineTo(cx + bw * 0.18, by - dh * 0.16)
          ctx.closePath()
          ctx.fill()
        }

        // 底部文字符号方框 [QF]/[QS]/[L]/[G]/[T] 或负荷标签
        if (codeText) {
          const bw = dw * 0.36
          const bh = dh * 0.15
          const bx = cx - bw / 2
          const by = dh * 0.78
          ctx.fillStyle = '#ffffff'
          ctx.fillRect(bx, by, bw, bh)
          ctx.strokeStyle = ink
          ctx.lineWidth = Math.max(2.5, dw * 0.012)
          ctx.strokeRect(bx, by, bw, bh)
          ctx.fillStyle = ink
          ctx.font = `bold ${Math.round(dh * 0.1)}px Arial, sans-serif`
          ctx.textAlign = 'center'
          ctx.textBaseline = 'middle'
          ctx.fillText(codeText, cx, by + bh * 0.52)
        } else if (node.type === 'sym_other_load' || node.type === 'sym_kitchen_load') {
          const footer =
            node.props?.activePower !== undefined
              ? `${node.props.activePower} ${node.props?.unit || 'kW'}`
              : node.name || ''
          if (footer) {
            ctx.fillStyle = ink
            ctx.font = `bold ${Math.round(dh * 0.105)}px "Microsoft YaHei", sans-serif`
            ctx.textAlign = 'center'
            ctx.textBaseline = 'middle'
            ctx.fillText(footer, cx, dh * 0.85)
          }
        }
      },
      0,
      panelMidY,
      pd * 0.5 + 0.028,
      512
    )

    addFloatingLabel(g, node, panelBaseY + ph + 0.55)
  }

  // ==================== 18F. 消防与应急联动设备 3D 组件群 (8类实体高精度模型) ====================
  // 18F-1. 防爆感烟火灾探测器 (支架斜倾环形阶梯感烟腔体 + 径向进烟孔 + Ex铭牌 + LED指示珠)
  else if (node.type === 'smoke_detector') {
    const absWhite = makeMat(0xf1f5f9, { metalness: 0.08, roughness: 0.3 })
    const absRim = makeMat(0xdce4ee, { metalness: 0.1, roughness: 0.38 })
    const darkChamber = makeMat(0x0f172a, { metalness: 0.35, roughness: 0.55 })
    const postMat = makeMat(0x64748b, { metalness: 0.72, roughness: 0.28 })
    const alarmFlag = node.props?.status === 'ALARM'

    // 底部防爆总线接线盒与不锈钢鹅颈安装支架
    addBox(g, 0.56, 0.34, 0.46, postMat, 0, baseTop + 0.17, -0.18)
    addCyl(g, 0.055, 0.065, 0.92, 12, postMat, 0, baseTop + 0.76, -0.22)
    addCyl(g, 0.05, 0.05, 0.28, 12, postMat, 0, baseTop + 1.16, -0.1, Math.PI / 2, 0, 0)

    const head = new THREE.Group()
    head.position.set(0, baseTop + 1.18, 0.08)
    head.rotation.x = 0.52 // 前倾 ~30° 便于 3D 俯视角度清晰辨识感烟腔与 Ex 标识
    g.add(head)

    // 外径安装底座与台阶感烟顶盖
    addCyl(head, 0.68, 0.72, 0.18, 28, absRim, 0, 0.09, 0)
    addCyl(head, 0.62, 0.66, 0.1, 28, absWhite, 0, 0.22, 0)
    // 内缩深色进烟迷宫底腔 + 8 条放射隔筋
    addCyl(head, 0.48, 0.48, 0.14, 24, darkChamber, 0, 0.28, 0)
    for (let k = 0; k < 8; k++) {
      const ang = (k * Math.PI) / 4
      const rib = addBox(head, 0.075, 0.18, 0.24, absWhite, Math.sin(ang) * 0.39, 0.32, Math.cos(ang) * 0.39)
      rib.rotation.y = ang
    }
    // 两侧突出卡扣护耳 + 中央圆形检测腔盖
    for (const sx of [-1, 1]) {
      addBox(head, 0.22, 0.14, 0.14, absWhite, sx * 0.46, 0.36, 0)
    }
    addCyl(head, 0.34, 0.36, 0.16, 24, absWhite, 0, 0.38, 0)
    // Ex 防爆标识牌（贴附前斜上环面）
    const exDecal = addLabelDecal(head, 0.22, 0.15, 0xe2e8f0, (ctx, dw, dh) => {
      ctx.fillStyle = '#e2e8f0'
      ctx.fillRect(0, 0, dw, dh)
      ctx.strokeStyle = '#64748b'
      ctx.lineWidth = 6
      ctx.strokeRect(3, 3, dw - 6, dh - 6)
      ctx.fillStyle = '#dc2626'
      ctx.font = `900 ${Math.round(dh * 0.7)}px Arial, sans-serif`
      ctx.textAlign = 'center'
      ctx.textBaseline = 'middle'
      ctx.fillText('Ex', dw / 2, dh / 2 + 2)
    }, -0.34, 0.29, -0.34, 128)
    exDecal.rotation.x = -Math.PI / 2
    exDecal.rotation.z = 0.5

    // 底部状态指示 LED 珠
    const ledMat = makeMat(alarmFlag ? 0xef4444 : isRunning ? 0x22c55e : 0x64748b, {
      emissive: alarmFlag ? 0xef4444 : isRunning ? 0x22c55e : 0x000000,
      emissiveIntensity: alarmFlag ? 1.4 : isRunning ? 0.85 : 0
    })
    addCyl(head, 0.065, 0.075, 0.08, 12, absRim, 0.22, 0.28, 0.46)
    const ledDot = new THREE.Mesh(new THREE.SphereGeometry(0.045, 12, 12), ledMat)
    ledDot.position.set(0.22, 0.32, 0.46)
    head.add(ledDot)
    if (alarmFlag) pulseItems.push({ mat: ledMat, min: 0.4, max: 2.2, speed: 9.0 })

    addFloatingLabel(g, node, baseTop + 1.9)
  }

  // 18F-2. 消防设备电源状态监控器 (立柜框架壁挂机箱 + 上黑面LCD与4x4键盘 + 门锁 + 喇叭孔 + 黑热敏打印机)
  else if (node.type === 'fire_power_monitor') {
    const shellMat = makeMat(0xe2e8f0, { metalness: 0.24, roughness: 0.36 })
    const sideMat = makeMat(0xcbd5e1, { metalness: 0.28, roughness: 0.4 })
    const bezelMat = makeMat(0x18181b, { metalness: 0.35, roughness: 0.45 })
    const frameMat = makeMat(0x475569, { metalness: 0.65, roughness: 0.32 })
    const w = 1.62
    const h = 2.08
    const d = 0.56
    const standH = 0.28
    const boxBase = baseTop + standH

    // 底部安装支架立脚
    for (const sx of [-0.54, 0.54]) {
      addBox(g, 0.14, standH, 0.46, frameMat, sx, baseTop + standH / 2, 0)
    }
    // 浅灰箱体与右侧黑色门合页
    addBox(g, w, h, d, sideMat, 0, boxBase + h / 2, 0)
    addBox(g, w - 0.06, h - 0.06, 0.05, shellMat, 0, boxBase + h / 2, d / 2 + 0.015)
    for (const hy of [0.36, 1.72]) {
      addBox(g, 0.08, 0.16, 0.09, bezelMat, w / 2 + 0.02, boxBase + hy, d / 2)
    }

    // 上部嵌入式黑色监控显示屏与 4x4 薄膜按键面板贴图
    addBox(g, w * 0.78, h * 0.32, 0.04, bezelMat, 0, boxBase + h * 0.72, d / 2 + 0.042)
    addLabelDecal(g, w * 0.74, h * 0.29, 0x0f172a, (ctx, dw, dh) => {
      ctx.fillStyle = '#18181b'
      ctx.fillRect(0, 0, dw, dh)
      ctx.fillStyle = '#0f172a'
      ctx.strokeStyle = '#475569'
      ctx.lineWidth = 4
      ctx.fillRect(dw * 0.06, dh * 0.2, dw * 0.44, dh * 0.55)
      ctx.strokeRect(dw * 0.06, dh * 0.2, dw * 0.44, dh * 0.55)
      ctx.fillStyle = '#38bdf8'
      ctx.fillRect(dw * 0.1, dh * 0.32, dw * 0.32, dh * 0.07)
      ctx.fillStyle = '#22c55e'
      ctx.fillRect(dw * 0.1, dh * 0.48, dw * 0.26, dh * 0.07)
      ctx.strokeStyle = '#cbd5e1'
      ctx.lineWidth = 2
      for (let r = 0; r < 4; r++) {
        for (let c = 0; c < 4; c++) {
          ctx.strokeRect(dw * (0.56 + c * 0.095), dh * (0.12 + r * 0.175), dw * 0.072, dh * 0.12)
        }
      }
      ctx.fillStyle = '#e2e8f0'
      ctx.font = `bold ${Math.round(dh * 0.11)}px "Microsoft YaHei", sans-serif`
      ctx.textAlign = 'center'
      ctx.fillText('消防设备电源状态监控器', dw * 0.74, dh * 0.91)
    }, 0, boxBase + h * 0.72, d / 2 + 0.064, 256)

    // 左侧门锁把手 + 右下黑色热敏打印机
    addBox(g, 0.12, 0.32, 0.06, makeMat(0x94a3b8, { metalness: 0.72 }), -w * 0.28, boxBase + h * 0.44, d / 2 + 0.05)
    addBox(g, 0.06, 0.09, 0.07, makeMat(0x0284c7), -w * 0.28, boxBase + h * 0.41, d / 2 + 0.055)
    addBox(g, 0.48, 0.26, 0.045, bezelMat, w * 0.2, boxBase + h * 0.22, d / 2 + 0.045)
    addCyl(g, 0.025, 0.025, 0.05, 8, makeMat(statusHex, { emissive: statusHex, emissiveIntensity: 0.8 }), w * 0.02, boxBase + h * 0.29, d / 2 + 0.05, Math.PI / 2, 0, 0)

    addFloatingLabel(g, node, boxBase + h + 0.6)
  }

  // 18F-3. 火灾报警控制柜 / 琴台式联动控制台 (梯形琴台机身 + 突出键盘桌沿 + 双门底座 + 主机屏与6排多线联动盘)
  else if (node.type === 'fire_alarm_controller') {
    const cabMat = makeMat(0xdce3ec, { metalness: 0.28, roughness: 0.36 })
    const trimMat = makeMat(0x94a3b8, { metalness: 0.45, roughness: 0.38 })
    const kickMat = makeMat(0x475569, { metalness: 0.55, roughness: 0.48 })
    const panelDark = makeMat(0x0f172a, { metalness: 0.3, roughness: 0.42 })
    const w = 3.55
    const baseH = 1.05
    const deskY = baseTop + 0.16 + baseH

    // 底部踢脚底座 + 双门下机柜
    addBox(g, w - 0.14, 0.16, 1.48, kickMat, 0, baseTop + 0.08, 0)
    addBox(g, w, baseH, 1.38, cabMat, 0, baseTop + 0.16 + baseH / 2, -0.05)
    for (const sx of [-0.84, 0.84]) {
      addBox(g, 1.54, baseH - 0.12, 0.04, trimMat, sx, baseTop + 0.16 + baseH / 2, 0.65)
      addBox(g, 0.06, 0.22, 0.06, kickMat, sx * 0.24, baseTop + 0.16 + baseH * 0.58, 0.68)
    }

    // 腰部突出全宽操作琴台桌沿
    addBox(g, w + 0.24, 0.14, 1.88, cabMat, 0, deskY + 0.07, 0.18)
    addBox(g, w + 0.26, 0.06, 1.9, trimMat, 0, deskY + 0.03, 0.18)

    // 上部微后倾主机控制柜体
    const turret = new THREE.Group()
    turret.position.set(0, deskY + 0.14, -0.18)
    turret.rotation.x = -0.12
    g.add(turret)
    const thH = 1.24
    addBox(turret, w, thH, 0.94, cabMat, 0, thH / 2, 0)
    addBox(turret, w - 0.12, thH - 0.12, 0.04, trimMat, 0, thH / 2, 0.48)

    // 左半区主机屏幕+快捷键+总线盘贴图
    addBox(turret, 1.56, thH - 0.18, 0.04, panelDark, -0.84, thH / 2, 0.49)
    addLabelDecal(turret, 1.48, thH - 0.24, 0x1e293b, (ctx, dw, dh) => {
      ctx.fillStyle = '#e2e8f0'
      ctx.fillRect(0, 0, dw, dh)
      ctx.fillStyle = '#0f172a'
      ctx.fillRect(dw * 0.04, dh * 0.06, dw * 0.58, dh * 0.44)
      ctx.fillStyle = '#60a5fa'
      ctx.fillRect(dw * 0.07, dh * 0.1, dw * 0.52, dh * 0.36)
      ctx.fillStyle = '#334155'
      ctx.fillRect(dw * 0.66, dh * 0.06, dw * 0.28, dh * 0.44)
      ctx.fillStyle = '#ef4444'
      ctx.fillRect(dw * 0.7, dh * 0.12, dw * 0.08, dh * 0.08)
      ctx.fillStyle = '#f97316'
      ctx.fillRect(dw * 0.82, dh * 0.12, dw * 0.08, dh * 0.08)
      ctx.fillStyle = '#1e293b'
      ctx.fillRect(dw * 0.04, dh * 0.56, dw * 0.9, dh * 0.14)
      ctx.fillStyle = '#64748b'
      ctx.fillRect(dw * 0.04, dh * 0.75, dw * 0.9, dh * 0.09)
      ctx.fillRect(dw * 0.04, dh * 0.87, dw * 0.9, dh * 0.09)
    }, -0.84, thH / 2, 0.515, 256)

    // 右半区 6 排多线红绿联动状态指示矩阵贴图
    addLabelDecal(turret, 1.54, thH - 0.22, 0x94a3b8, (ctx, dw, dh) => {
      ctx.fillStyle = '#94a3b8'
      ctx.fillRect(0, 0, dw, dh)
      for (let r = 0; r < 6; r++) {
        const y = dh * (0.04 + r * 0.156)
        ctx.fillStyle = '#cbd5e1'
        ctx.fillRect(dw * 0.03, y, dw * 0.94, dh * 0.13)
        for (let c = 0; c < 8; c++) {
          ctx.fillStyle = '#ef4444'
          ctx.beginPath()
          ctx.arc(dw * (0.08 + c * 0.114), y + dh * 0.065, dh * 0.025, 0, Math.PI * 2)
          ctx.fill()
          ctx.fillStyle = '#16a34a'
          ctx.beginPath()
          ctx.arc(dw * (0.12 + c * 0.114), y + dh * 0.065, dh * 0.025, 0, Math.PI * 2)
          ctx.fill()
        }
      }
    }, 0.84, thH / 2, 0.515, 256)

    addFloatingLabel(g, node, deskY + thH + 0.62)
  }

  // 18F-4. 消防声光警报器 (红背板 + 竖向/顶部FIRE标 + 鸣笛声栅 + 凸出棱镜红光爆闪罩)
  else if (node.type === 'sound_light_alarm') {
    const redMat = makeMat(0xdc2626, { metalness: 0.18, roughness: 0.34 })
    const darkRed = makeMat(0x7f1d1d, { metalness: 0.22, roughness: 0.42 })
    const postMat = makeMat(0x475569, { metalness: 0.7, roughness: 0.3 })
    const alarmFlag = node.props?.status === 'ALARM'

    addBox(g, 0.22, 0.42, 0.24, postMat, 0, baseTop + 0.21, -0.08)
    const bodyBase = baseTop + 0.34
    const bw = 1.42
    const bh = 1.46
    // 后背红色安装板 + 突出报警器主壳
    addBox(g, bw, bh, 0.16, redMat, 0, bodyBase + bh / 2, -0.05)
    addBox(g, bw * 0.72, bh * 0.9, 0.28, redMat, 0.14, bodyBase + bh / 2, 0.15)
    // 顶部 FIRE 标识贴图
    addLabelDecal(g, bw * 0.64, 0.22, 0xdc2626, (ctx, dw, dh) => {
      ctx.fillStyle = '#dc2626'
      ctx.fillRect(0, 0, dw, dh)
      ctx.fillStyle = '#f8fafc'
      ctx.font = `900 ${Math.round(dh * 0.72)}px Arial, sans-serif`
      ctx.textAlign = 'center'
      ctx.textBaseline = 'middle'
      ctx.fillText('FIRE', dw * 0.48, dh * 0.54)
    }, 0.14, bodyBase + bh * 0.85, 0.298, 128)
    // 中部 5 道高声压出音栅格
    addLouvers(g, 5, bw * 0.64, 0.036, 0.04, bodyBase + bh * 0.53, 0.068, 0.14, 0.295, darkRed, 'z')
    // 底部宝石红半透明穹顶频闪灯罩
    const domeMat = makeMat(0xef4444, {
      metalness: 0.12,
      roughness: 0.14,
      transparent: true,
      opacity: 0.9,
      emissive: alarmFlag ? 0xff1e00 : isRunning ? 0x991b1b : 0x000000,
      emissiveIntensity: alarmFlag ? 1.6 : isRunning ? 0.38 : 0.04
    })
    const dome = new THREE.Mesh(new THREE.SphereGeometry(0.36, 20, 16), domeMat)
    dome.scale.set(1.1, 0.88, 0.75)
    dome.position.set(0.14, bodyBase + bh * 0.24, 0.28)
    dome.castShadow = true
    g.add(dome)
    if (alarmFlag) pulseItems.push({ mat: domeMat, min: 0.35, max: 2.35, speed: 11.0 })

    addFloatingLabel(g, node, bodyBase + bh + 0.58)
  }

  // 18F-5. 消防网络交换机 (1U 黑色金属机架机箱 + 左侧指示灯阵 + 右侧16口RJ45网口排)
  else if (node.type === 'fire_network_switch') {
    const chasMat = makeMat(0x1e293b, { metalness: 0.55, roughness: 0.36 })
    const topMat = makeMat(0x27272a, { metalness: 0.45, roughness: 0.42 })
    const earMat = makeMat(0x64748b, { metalness: 0.75, roughness: 0.28 })
    const sw = 3.15
    const sh = 0.46
    const sd = 1.24

    // 机架撑耳支架（抬升机箱方便识别前面板网口与指示灯）
    for (const sx of [-sw / 2 - 0.05, sw / 2 + 0.05]) {
      addBox(g, 0.12, 0.58, 0.36, earMat, sx, baseTop + 0.29, sd * 0.25)
      addBox(g, 0.12, 0.58, 0.36, earMat, sx, baseTop + 0.29, -sd * 0.25)
    }
    const bodyY = baseTop + 0.34
    addBox(g, sw, sh, sd, topMat, 0, bodyY + sh / 2, 0)
    addBox(g, sw - 0.04, sh - 0.04, 0.05, chasMat, 0, bodyY + sh / 2, sd / 2 + 0.015)

    // 前面板左牌与右侧 2x8 16口高清贴图
    addLabelDecal(g, sw - 0.1, sh - 0.08, 0x18181b, (ctx, dw, dh) => {
      ctx.fillStyle = '#18181b'
      ctx.fillRect(0, 0, dw, dh)
      ctx.fillStyle = '#f8fafc'
      ctx.font = `900 ${Math.round(dh * 0.26)}px Arial, sans-serif`
      ctx.fillText('TP-LINK', dw * 0.03, dh * 0.38)
      ctx.fillStyle = '#eab308'
      ctx.font = `bold ${Math.round(dh * 0.16)}px Arial, sans-serif`
      ctx.fillText('16-PORT FIRE SWITCH', dw * 0.03, dh * 0.66)
      for (let r = 0; r < 2; r++) {
        for (let c = 0; c < 6; c++) {
          ctx.fillStyle = isRunning && r + c < 6 ? '#22c55e' : '#52525b'
          ctx.beginPath()
          ctx.arc(dw * (0.28 + c * 0.025), dh * (0.36 + r * 0.28), dh * 0.055, 0, Math.PI * 2)
          ctx.fill()
        }
      }
      ctx.fillStyle = '#e2e8f0'
      ctx.fillRect(dw * 0.48, dh * 0.16, dw * 0.49, dh * 0.68)
      for (let r = 0; r < 2; r++) {
        for (let c = 0; c < 8; c++) {
          ctx.fillStyle = '#09090b'
          ctx.fillRect(dw * (0.495 + c * 0.059), dh * (0.22 + r * 0.31), dw * 0.046, dh * 0.24)
        }
      }
    }, 0, bodyY + sh / 2, sd / 2 + 0.045, 512)

    addFloatingLabel(g, node, bodyY + sh + 0.55)
  }

  // 18F-6. 立式消防水泵 (深红铸铁底脚 + 蜗壳双侧法兰管道接口 + 透空联轴旋转轴 + 垂直散热筋电机 + 红色接线盒 + 顶风罩)
  else if (node.type === 'fire_pump') {
    const redMat = makeMat(0xdc2626, { metalness: 0.42, roughness: 0.32 })
    const darkRed = makeMat(0x991b1b, { metalness: 0.48, roughness: 0.36 })
    const finMat = makeMat(0xb91c1c, { metalness: 0.52, roughness: 0.34 })
    const steelMat = makeMat(0xcbd5e1, { metalness: 0.78, roughness: 0.24 })
    const capYellow = makeMat(0xfacc15, { metalness: 0.2, roughness: 0.4 })
    const pipeAxisY = baseTop + 0.56

    // 底部矩形固定底座
    addBox(g, 1.38, 0.16, 1.32, darkRed, 0, baseTop + 0.08, 0)
    // 中央涡壳与左右对称水平大口径法兰管口
    addCyl(g, 0.64, 0.68, 0.52, 22, redMat, 0, pipeAxisY, 0)
    addCyl(g, 0.26, 0.42, 0.92, 16, redMat, -0.78, pipeAxisY, 0, 0, 0, Math.PI / 2)
    addCyl(g, 0.26, 0.42, 0.92, 16, redMat, 0.78, pipeAxisY, 0, 0, 0, -Math.PI / 2)
    for (const sx of [-1.24, 1.24]) {
      addCyl(g, 0.46, 0.46, 0.1, 18, darkRed, sx, pipeAxisY, 0, 0, 0, Math.PI / 2)
    }
    addCyl(g, 0.28, 0.28, 0.12, 14, capYellow, -1.27, pipeAxisY, 0, 0, 0, Math.PI / 2)

    // 联轴支架 + 可旋转不锈钢立式水泵主轴 (axis: 'y')
    const lanternY = pipeAxisY + 0.44
    addCyl(g, 0.48, 0.52, 0.08, 18, darkRed, 0, pipeAxisY + 0.28, 0)
    addCyl(g, 0.48, 0.48, 0.08, 18, darkRed, 0, lanternY + 0.26, 0)
    for (const ang of [0.78, 2.36, 3.93, 5.5]) {
      addBox(g, 0.1, 0.44, 0.1, darkRed, Math.cos(ang) * 0.36, lanternY, Math.sin(ang) * 0.36)
    }
    const shaft = new THREE.Group()
    shaft.name = `spin_fp_${sanitizeId(node.id)}`
    shaft.position.set(0, lanternY, 0)
    addCyl(shaft, 0.11, 0.11, 0.42, 12, steelMat, 0, 0, 0)
    addBox(shaft, 0.36, 0.08, 0.12, makeMat(0xfef08a), 0, 0, 0)
    g.add(shaft)
    if (isRunning) {
      spinningParts.push({
        mesh: shaft,
        axis: 'y',
        speed: 8.0,
        svgKind: 'pump_coupling',
        radius: 0.24,
        bladeColor: '#fef08a',
        hubColor: '#dc2626'
      })
    }

    // 垂直重型散热肋电机主缸体 + 径向12片散热翅片 + 左右银色吊环
    const motorBase = lanternY + 0.3
    const motorH = 1.04
    addCyl(g, 0.54, 0.54, motorH, 22, redMat, 0, motorBase + motorH / 2, 0)
    for (let k = 0; k < 12; k++) {
      const ang = (k * Math.PI * 2) / 12
      const fin = addBox(g, 0.04, motorH - 0.08, 0.14, finMat, Math.sin(ang) * 0.56, motorBase + motorH / 2, Math.cos(ang) * 0.56)
      fin.rotation.y = ang
    }
    for (const sx of [-1, 1]) {
      const lug = new THREE.Mesh(new THREE.TorusGeometry(0.11, 0.028, 8, 16), steelMat)
      lug.position.set(sx * 0.66, motorBase + motorH * 0.58, 0)
      g.add(lug)
    }

    // 正面外凸红色防爆接线盒与橘白警示贴
    addBox(g, 0.52, 0.48, 0.32, redMat, 0.12, motorBase + motorH * 0.34, 0.54)
    addLabelDecal(g, 0.22, 0.28, 0xf8fafc, (ctx, dw, dh) => {
      ctx.fillStyle = '#f8fafc'
      ctx.fillRect(0, 0, dw, dh)
      ctx.fillStyle = '#f97316'
      ctx.fillRect(0, 0, dw * 0.32, dh)
    }, 0.12, motorBase + motorH * 0.34, 0.706, 64)

    // 顶部圆柱红电机风罩与银色参数铭牌
    const capY = motorBase + motorH
    addCyl(g, 0.55, 0.56, 0.52, 22, redMat, 0, capY + 0.26, 0)
    addCyl(g, 0.52, 0.52, 0.04, 20, darkRed, 0, capY + 0.53, 0)
    addLabelDecal(g, 0.42, 0.26, 0xf8fafc, (ctx, dw, dh) => {
      ctx.fillStyle = '#e2e8f0'
      ctx.fillRect(0, 0, dw, dh)
      ctx.fillStyle = '#0284c7'
      ctx.fillRect(dw * 0.06, dh * 0.12, dw * 0.2, dh * 0.76)
      ctx.fillStyle = '#334155'
      ctx.fillRect(dw * 0.32, dh * 0.22, dw * 0.58, dh * 0.12)
      ctx.fillRect(dw * 0.32, dh * 0.46, dw * 0.52, dh * 0.12)
      ctx.fillRect(dw * 0.32, dh * 0.7, dw * 0.46, dh * 0.12)
    }, 0.08, capY + 0.28, 0.565, 128)

    addFloatingLabel(g, node, capY + 0.92)
  }

  // 18F-7. 安全出口应急疏散指示灯箱 (黑框双面发光绿标 + 上下拉丝银边框 + 奔跑小人与EXIT字样)
  else if (node.type === 'exit_sign') {
    const frameMat = makeMat(0x0f172a, { metalness: 0.45, roughness: 0.38 })
    const aluMat = makeMat(0xdce4ee, { metalness: 0.76, roughness: 0.24 })
    const sw = 3.05
    const sh = 1.06
    const sd = 0.22
    const boxY = baseTop + 0.28

    // 两根底座安装短立柱
    for (const sx of [-1.02, 1.02]) {
      addCyl(g, 0.045, 0.055, 0.3, 10, aluMat, sx, baseTop + 0.15, 0)
    }
    addBox(g, sw, sh, sd, frameMat, 0, boxY + sh / 2, 0)
    addBox(g, sw + 0.04, 0.09, sd + 0.04, aluMat, 0, boxY + sh - 0.02, 0)
    addBox(g, sw + 0.04, 0.09, sd + 0.04, aluMat, 0, boxY + 0.02, 0)

    const glowActive = isRunning || node.props?.status === 'ALARM'
    const drawSignFace = (ctx, dw, dh) => {
      ctx.fillStyle = '#09090b'
      ctx.fillRect(0, 0, dw, dh)
      ctx.fillStyle = glowActive ? '#22c55e' : '#166534'
      ctx.font = `900 ${Math.round(dh * 0.24)}px "Microsoft YaHei", sans-serif`
      ctx.textAlign = 'center'
      ctx.textBaseline = 'middle'
      ctx.fillText('安全出口', dw * 0.21, dh * 0.52)
      ctx.font = `800 ${Math.round(dh * 0.34)}px Arial, sans-serif`
      ctx.fillText('EXIT', dw * 0.78, dh * 0.52)
      // 绿框与奔跑指示图形
      ctx.fillRect(dw * 0.4, dh * 0.12, dw * 0.2, dh * 0.76)
      ctx.fillStyle = '#09090b'
      ctx.fillRect(dw * 0.425, dh * 0.18, dw * 0.15, dh * 0.7)
      ctx.fillStyle = glowActive ? '#22c55e' : '#166534'
      ctx.beginPath()
      ctx.arc(dw * 0.51, dh * 0.31, dh * 0.075, 0, Math.PI * 2)
      ctx.fill()
      ctx.fillRect(dw * 0.46, dh * 0.42, dw * 0.08, dh * 0.24)
      ctx.fillRect(dw * 0.44, dh * 0.66, dw * 0.04, dh * 0.16)
      ctx.fillRect(dw * 0.52, dh * 0.62, dw * 0.045, dh * 0.2)
    }
    const frontFace = addLabelDecal(g, sw - 0.12, sh - 0.2, 0x22c55e, drawSignFace, 0, boxY + sh / 2, sd / 2 + 0.015, 512)
    frontFace.material.emissive = new THREE.Color(glowActive ? 0x16a34a : 0x000000)
    frontFace.material.emissiveMap = frontFace.material.map
    frontFace.material.emissiveIntensity = glowActive ? 0.55 : 0

    addFloatingLabel(g, node, boxY + sh + 0.55)
  }

  // 18F-8. 消火栓按钮 (红色斜面立桩盒 + 顶部"消火栓按钮"与动作/反馈灯 + 白色方形按压启泵面板)
  else if (node.type === 'hydrant_button') {
    const redMat = makeMat(0xdc2626, { metalness: 0.18, roughness: 0.34 })
    const darkRed = makeMat(0x991b1b, { metalness: 0.24, roughness: 0.42 })
    const postMat = makeMat(0x475569, { metalness: 0.7, roughness: 0.3 })
    const alarmFlag = node.props?.status === 'ALARM'

    addBox(g, 0.24, 0.42, 0.24, postMat, 0, baseTop + 0.21, -0.06)
    const boxY = baseTop + 0.34
    const bw = 1.46
    const bh = 1.46
    addBox(g, bw, bh, 0.34, darkRed, 0, boxY + bh / 2, 0)
    addBox(g, bw - 0.08, bh - 0.08, 0.08, redMat, 0, boxY + bh / 2, 0.18)

    // 顶部"消火栓按钮"牌及右侧 动作 / 反馈 LED
    addLabelDecal(g, bw * 0.58, 0.28, 0xdc2626, (ctx, dw, dh) => {
      ctx.fillStyle = '#dc2626'
      ctx.fillRect(0, 0, dw, dh)
      ctx.strokeStyle = '#7f1d1d'
      ctx.lineWidth = 6
      ctx.strokeRect(3, 3, dw - 6, dh - 6)
      ctx.fillStyle = '#ffffff'
      ctx.font = `bold ${Math.round(dh * 0.56)}px "Microsoft YaHei", sans-serif`
      ctx.textAlign = 'center'
      ctx.textBaseline = 'middle'
      ctx.fillText('消火栓按钮', dw / 2, dh / 2 + 2)
    }, -0.08, boxY + bh * 0.8, 0.228, 256)

    const actMat = makeMat(alarmFlag ? 0xfacc15 : 0x450a0a, { emissive: alarmFlag ? 0xfacc15 : 0x000000, emissiveIntensity: alarmFlag ? 1.5 : 0 })
    const fbMat = makeMat(alarmFlag ? 0x22c55e : 0x450a0a, { emissive: alarmFlag ? 0x22c55e : 0x000000, emissiveIntensity: alarmFlag ? 1.2 : 0 })
    addBox(g, 0.16, 0.07, 0.04, actMat, bw * 0.32, boxY + bh * 0.84, 0.225)
    addBox(g, 0.16, 0.07, 0.04, fbMat, bw * 0.32, boxY + bh * 0.74, 0.225)
    if (alarmFlag) pulseItems.push({ mat: actMat, min: 0.45, max: 2.0, speed: 8.5 })

    // 下部白色按压面板与 → ● ← 按下启动标识贴图
    addLabelDecal(g, bw * 0.74, bh * 0.44, 0xffffff, (ctx, dw, dh) => {
      ctx.fillStyle = '#ffffff'
      ctx.fillRect(0, 0, dw, dh)
      ctx.strokeStyle = '#7f1d1d'
      ctx.lineWidth = 10
      ctx.strokeRect(5, 5, dw - 10, dh - 10)
      ctx.fillStyle = '#0f172a'
      ctx.beginPath()
      ctx.arc(dw / 2, dh * 0.42, dh * 0.095, 0, Math.PI * 2)
      ctx.fill()
      ctx.strokeStyle = '#0f172a'
      ctx.lineWidth = 8
      ctx.beginPath()
      ctx.moveTo(dw * 0.18, dh * 0.42)
      ctx.lineTo(dw * 0.38, dh * 0.42)
      ctx.moveTo(dw * 0.82, dh * 0.42)
      ctx.lineTo(dw * 0.62, dh * 0.42)
      ctx.stroke()
      ctx.font = `bold ${Math.round(dh * 0.2)}px "Microsoft YaHei", sans-serif`
      ctx.textAlign = 'center'
      ctx.fillText('按下启动', dw / 2, dh * 0.78)
    }, 0, boxY + bh * 0.36, 0.23, 256)

    addFloatingLabel(g, node, boxY + bh + 0.58)
  }

  // ==================== 18C. 三相四线智能远程电能表 (smart_meter, DTSY2329 型带翻盖与背光液晶屏) ====================
  else if (node.type === 'smart_meter') {
    const isAlarm = node.props?.status === 'ALARM'
    const shellMat = makeMat(0xeef2f6, { metalness: 0.06, roughness: 0.28 })
    const rimMat = makeMat(0xf8fafc, { metalness: 0.04, roughness: 0.24 })
    const backMat = makeMat(0xcbd5e1, { metalness: 0.28, roughness: 0.4 })
    const holeMat = makeMat(0x1e293b, { roughness: 0.72 })
    const screwMat = makeMat(0x94a3b8, { metalness: 0.84, roughness: 0.22 })
    const clearCoverMat = makeMat(0xffffff, {
      metalness: 0.14,
      roughness: 0.12,
      transparent: true,
      opacity: 0.34,
    })
    const alarmLedMat = makeMat(isAlarm ? 0xef4444 : 0x334155, {
      emissive: isAlarm ? 0xef4444 : 0x000000,
      emissiveIntensity: isAlarm ? 0.9 : 0,
    })
    const ctrlLedMat = makeMat(isRunning ? 0x22c55e : 0x475569, {
      emissive: isRunning ? 0x22c55e : 0x000000,
      emissiveIntensity: isRunning ? 0.85 : 0,
    })
    const pulseLedMat = makeMat(isRunning ? 0x38bdf8 : 0x475569, {
      emissive: isRunning ? 0x38bdf8 : 0x000000,
      emissiveIntensity: isRunning ? 0.85 : 0,
    })

    // 1. 背面导轨/挂墙安装背板与下部端子盒外壳
    addBox(g, 1.7, 2.16, 0.18, backMat, 0, baseTop + 1.12, -0.26)
    addBox(g, 1.62, 0.46, 0.56, shellMat, 0, baseTop + 0.23, -0.04)
    addBox(g, 1.06, 0.42, 0.04, rimMat, 0, baseTop + 0.23, 0.26)
    // 下部左右接线端子铅封螺钉槽
    for (const sx of [-0.66, 0.66]) {
      addBox(g, 0.09, 0.28, 0.02, holeMat, sx, baseTop + 0.23, 0.242, false, false)
      addCyl(g, 0.036, 0.036, 0.025, 14, screwMat, sx, baseTop + 0.24, 0.248, Math.PI / 2, 0, 0, false)
    }

    // 2. 上部主体壳体与顶角螺钉盖帽
    addBox(g, 1.64, 1.82, 0.62, shellMat, 0, baseTop + 1.35, -0.02)
    for (const cx of [-0.7, 0.7]) {
      addCyl(g, 0.055, 0.055, 0.02, 16, rimMat, cx, baseTop + 2.17, 0.295, Math.PI / 2, 0, 0, false)
    }

    // 3. 上半部内嵌液晶显示窗四边立体边框 + 液晶面板贴花（三相四线智能远程电能表）
    const lcdY = baseTop + 1.77
    addBox(g, 1.24, 0.06, 0.035, rimMat, 0, lcdY + 0.43, 0.305)
    addBox(g, 1.24, 0.06, 0.035, rimMat, 0, lcdY - 0.43, 0.305)
    addBox(g, 0.07, 0.88, 0.035, rimMat, -0.585, lcdY, 0.305)
    addBox(g, 0.07, 0.88, 0.035, rimMat, 0.585, lcdY, 0.305)

    const kwhNum = Number(node.props?.activePower ?? 540.5)
    const lcdVal = Number.isFinite(kwhNum) ? kwhNum.toFixed(2).padStart(8, '0') : '00000.00'
    addLabelDecal(
      g,
      1.1,
      0.8,
      0xe8edf3,
      (ctx, dw, dh) => {
        ctx.fillStyle = '#e8edf3'
        ctx.fillRect(0, 0, dw, dh)
        ctx.strokeStyle = '#cbd5e1'
        ctx.lineWidth = 4
        ctx.strokeRect(2, 2, dw - 4, dh - 4)

        // 顶部中文标题
        ctx.fillStyle = '#1e293b'
        ctx.font = 'bold 21px "Microsoft YaHei", sans-serif'
        ctx.textAlign = 'center'
        ctx.fillText('三相四线智能远程电能表', dw * 0.5, 42)

        // 中央天蓝色背光液晶屏
        const sx = dw * 0.22
        const sy = dh * 0.27
        const sw = dw * 0.53
        const sh = dh * 0.32
        const grad = ctx.createLinearGradient(sx, sy, sx, sy + sh)
        grad.addColorStop(0, '#93c5fd')
        grad.addColorStop(1, '#bfdbfe')
        ctx.fillStyle = grad
        ctx.fillRect(sx, sy, sw, sh)
        ctx.strokeStyle = '#1e293b'
        ctx.lineWidth = 2.5
        ctx.strokeRect(sx, sy, sw, sh)
        ctx.fillStyle = '#0f172a'
        ctx.font = '12px "Microsoft YaHei", sans-serif'
        ctx.textAlign = 'left'
        ctx.fillText('总', sx + 10, sy + 16)
        ctx.textAlign = 'right'
        ctx.fillText('电量 kWh', sx + sw - 8, sy + 16)
        ctx.font = 'bold 34px monospace'
        ctx.textAlign = 'center'
        ctx.fillText(lcdVal, sx + sw * 0.5, sy + sh * 0.72)

        // 左侧圆圈①与接线标识 + 液晶右下角单位
        ctx.fillStyle = '#334155'
        ctx.font = 'bold 14px sans-serif'
        ctx.textAlign = 'left'
        ctx.fillText('kWh', sx + sw + 6, sy + sh - 2)
        ctx.textAlign = 'center'
        ctx.fillText('①', dw * 0.13, sy + 20)
        ctx.fillText('回', dw * 0.13, sy + 44)
        ctx.fillText('Y', dw * 0.13, sy + 68)

        // 右侧 LED 状态文字（告警 / 控闸 / 脉冲）
        ctx.font = 'bold 12px "Microsoft YaHei", sans-serif'
        ctx.textAlign = 'left'
        ctx.fillText('告警', dw * 0.87, sy + 14)
        ctx.fillText('控闸', dw * 0.87, sy + 42)
        ctx.fillText('脉冲', dw * 0.87, sy + 70)

        // 国标标准号 + 绿色 4G LTE 与无线蓝牙标识
        ctx.fillStyle = '#475569'
        ctx.font = '12px monospace'
        ctx.textAlign = 'center'
        ctx.fillText('GB/T17215.321-2021   GB/T18460.3-2001', dw * 0.5, dh * 0.74)
        ctx.fillStyle = '#15803d'
        ctx.font = 'italic bold 24px sans-serif'
        ctx.textAlign = 'left'
        ctx.fillText('4G LTE', dw * 0.14, dh * 0.89)
        ctx.strokeStyle = '#334155'
        ctx.lineWidth = 2.5
        ctx.beginPath()
        ctx.arc(dw * 0.76, dh * 0.86, 12, 0, Math.PI * 2)
        ctx.stroke()
        ctx.beginPath()
        ctx.arc(dw * 0.76, dh * 0.86, 18, -0.5, 0.5)
        ctx.stroke()
      },
      0,
      lcdY,
      0.294,
      384
    )
    // 三颗 3D 发光指示灯珠（告警、控闸、脉冲）
    addCyl(g, 0.022, 0.022, 0.016, 12, alarmLedMat, 0.37, lcdY + 0.145, 0.298, Math.PI / 2, 0, 0, false)
    addCyl(g, 0.022, 0.022, 0.016, 12, ctrlLedMat, 0.37, lcdY + 0.055, 0.298, Math.PI / 2, 0, 0, false)
    addCyl(g, 0.022, 0.022, 0.016, 12, pulseLedMat, 0.37, lcdY - 0.035, 0.298, Math.PI / 2, 0, 0, false)

    // 4. 中下部参数铭牌、双椭圆实体按键与透明铰链翻盖护罩
    const panelY = baseTop + 0.88
    addLabelDecal(
      g,
      1.32,
      0.52,
      0xe5ebf2,
      (ctx, dw, dh) => {
        ctx.fillStyle = '#e5ebf2'
        ctx.fillRect(0, 0, dw, dh)
        ctx.strokeStyle = '#cbd5e1'
        ctx.lineWidth = 3
        ctx.strokeRect(2, 2, dw - 4, dh - 4)
        ctx.fillStyle = '#1e293b'
        ctx.font = 'bold 16px "Microsoft YaHei", sans-serif'
        ctx.textAlign = 'left'
        ctx.fillText('DTSY2329型  3×220/380V  50Hz (RS485)', 18, 28)

        // 中部资产条码区与二维码框
        ctx.fillStyle = '#ffffff'
        ctx.fillRect(18, 42, dw * 0.56, 48)
        ctx.fillStyle = '#334155'
        for (let b = 0; b < 18; b++) {
          ctx.fillRect(26 + b * 6, 48, b % 2 === 0 ? 3 : 2, 26)
        }
        ctx.fillStyle = '#0f172a'
        ctx.fillRect(dw * 0.58, 44, 44, 44)
        ctx.fillStyle = '#f8fafc'
        ctx.fillRect(dw * 0.58 + 6, 50, 12, 12)
        ctx.fillRect(dw * 0.58 + 26, 50, 12, 12)
        ctx.fillRect(dw * 0.58 + 6, 70, 12, 12)

        // 底部品牌标志
        ctx.fillStyle = '#2563eb'
        ctx.fillRect(18, dh - 32, 16, 16)
        ctx.fillStyle = '#0f172a'
        ctx.font = 'bold 15px "Microsoft YaHei", sans-serif'
        ctx.fillText('HONOCII  宏诺电气科技', 44, dh - 18)
      },
      -0.02,
      panelY,
      0.294,
      384
    )
    // 右侧上下双枚白色椭圆按钮
    addBox(g, 0.14, 0.1, 0.024, rimMat, 0.36, panelY + 0.055, 0.304)
    addBox(g, 0.14, 0.1, 0.024, rimMat, 0.36, panelY - 0.065, 0.304)
    // 透明保护翻盖 + 左侧铰链扣 + 右侧圆形铅封锁扣
    addBox(g, 1.38, 0.55, 0.022, clearCoverMat, -0.02, panelY, 0.324, false, false)
    addBox(g, 0.08, 0.18, 0.045, rimMat, -0.68, panelY, 0.315, false)
    addCyl(g, 0.055, 0.055, 0.04, 16, rimMat, 0.58, panelY - 0.02, 0.322, Math.PI / 2, 0, 0, false)

    addFloatingLabel(g, node, baseTop + 2.45)
  }

  // ==================== 19. PCS 变流器 / 直流汇流箱 / 测点立柱 ====================
  else {
    const cw = Math.min(Math.max(1.45, nw * 0.42), 2.1)
    const ch = node.type === 'sensor_node' ? 1.5 : 1.98
    const cd = Math.min(Math.max(1.05, nd * 0.36), 1.48)
    const cabMat = makeMat(0xe2e8f0, { metalness: 0.32, roughness: 0.38 })
    const trimMat = makeMat(0x1e293b, { metalness: 0.5, roughness: 0.4 })

    if (node.type === 'sensor_node') {
      addCyl(g, 0.07, 0.09, 1.35, 10, makeMat(0x94a3b8, { metalness: 0.7 }), 0, baseTop + 0.68, 0)
      addCyl(g, 0.32, 0.32, 0.16, 16, trimMat, 0, baseTop + 1.48, 0, Math.PI / 2, 0, 0)
      addCyl(g, 0.25, 0.25, 0.18, 16, makeMat(0x0ea5e9, { emissive: 0x0284c7, emissiveIntensity: 0.5 }), 0, baseTop + 1.48, 0.02, Math.PI / 2, 0, 0)
      addFloatingLabel(g, node, baseTop + 2.15)
    } else {
      addBox(g, cw, ch, cd, cabMat, 0, baseTop + ch / 2, 0)
      addBox(g, cw + 0.08, 0.16, cd + 0.1, trimMat, 0, baseTop + ch + 0.06, 0)
      addBox(g, cw + 0.04, 0.08, cd + 0.04, makeMat(accentColor, { emissive: accentColor, emissiveIntensity: 0.7 }), 0, baseTop + ch - 0.12, 0)
      // 正面嵌入式液晶显示模块与下部散热百叶
      addBox(g, cw * 0.68, 0.58, 0.08, makeMat(0x0f172a), 0, baseTop + ch * 0.66, cd / 2 + 0.03)
      addBox(g, cw * 0.58, 0.44, 0.09, makeMat(0x0ea5e9, { emissive: 0x0284c7, emissiveIntensity: 0.55 }), 0, baseTop + ch * 0.66, cd / 2 + 0.05)
      addLouvers(g, 3, cw * 0.64, 0.05, 0.06, baseTop + 0.28, 0.16, 0, cd / 2 + 0.03, trimMat, 'z')
      addFloatingLabel(g, node, baseTop + ch + 0.95)
    }
  }

  return g
}

const isSwitchBreaker = (type) => ['rccb', 'vcb_breaker'].includes(type) || isPrimary2DSwitch(type)

const getNodeStatusValStr = (node) => {
  const p = node.props || {}
  if (node.type === 'cooling_tower') {
    const t = p.outletTemp !== undefined ? `${p.outletTemp}℃` : ''
    const pw = p.activePower !== undefined ? `${p.activePower}kW` : ''
    return t && pw ? `${t} · ${pw}` : t || pw
  }
  if (node.type === 'water_pump') {
    const fl = p.flowRate !== undefined ? `${p.flowRate}m³/h` : ''
    const pw = p.activePower !== undefined ? `${p.activePower}kW` : ''
    return fl && pw ? `${fl} · ${pw}` : fl || pw
  }
  if (node.type === 'water_tank') {
    const lvl = p.level !== undefined ? `${p.level}%` : ''
    const tp = p.temperature !== undefined ? `${p.temperature}℃` : ''
    return lvl && tp ? `${lvl} · ${tp}` : tp || lvl
  }
  if (node.type === 'valve') {
    return p.opening !== undefined ? `开度 ${p.opening}%` : p.status === 'RUNNING' ? '开启' : '关闭'
  }
  if (node.type === 'onoff_valve') {
    return p.status === 'RUNNING' ? '开启' : '关闭'
  }
  if (isSwitchBreaker(node.type)) {
    return p.status === 'RUNNING' ? '合闸' : '分闸'
  }
  if (node.type === 'smoke_detector') {
    if (p.status === 'ALARM') return '火警告警!'
    return p.smokeDensity !== undefined ? `${p.smokeDensity}${p.unit || '%obs/m'}` : '正常监视'
  }
  if (node.type === 'fire_alarm_controller') {
    return p.onlinePoints !== undefined ? `在线 ${p.onlinePoints}${p.unit || '点'}` : '自动监控'
  }
  if (node.type === 'sound_light_alarm') {
    if (p.status === 'ALARM') return `鸣响 ${p.soundDb ?? 96}${p.unit || 'dB'}`
    return p.status === 'STOPPED' ? '已屏蔽' : '监视待命'
  }
  if (node.type === 'fire_network_switch') {
    return p.activePorts !== undefined ? `${p.activePorts}/${p.portCount ?? 16}口` : '环网在线'
  }
  if (node.type === 'fire_pump') {
    const pw = p.activePower !== undefined ? `${p.activePower}${p.unit || 'kW'}` : '待命'
    const pr = p.pressure !== undefined ? `${p.pressure}MPa` : ''
    return pr ? `${pw} · ${pr}` : pw
  }
  if (node.type === 'exit_sign') {
    return p.batteryPct !== undefined ? `备电 ${Math.round(p.batteryPct)}%` : '主电常亮'
  }
  if (node.type === 'hydrant_button') {
    if (p.status === 'ALARM') return '已启泵!'
    return p.pressure !== undefined ? `${p.pressure}${p.unit || 'MPa'}` : '正常巡检'
  }
  if (node.type === 'busbar' || node.type === 'busbar_v') {
    const vStr = p.voltage !== undefined && p.voltage !== null && p.voltage !== '' ? String(p.voltage) : ''
    const hasCur = p.current !== undefined && p.current !== null && p.current !== '' && Number(p.current) !== 0
    const cStr = hasCur ? `${p.current}A` : ''
    if (vStr && cStr) return `${vStr} · ${cStr}`
    if (vStr || cStr) return vStr || cStr
    return p.frequency !== undefined && p.frequency !== '' ? `${p.frequency}Hz` : ''
  }
  if (p.activePower !== undefined) {
    return `${p.activePower}${p.unit || 'kW'}`
  }
  if (isPrimary2DSymbol(node.type)) {
    if (node.type === 'sym_line') return ''
    if (p.current !== undefined) return `${p.current}${p.unit || 'A'}`
    if (p.leakageCurrent !== undefined) return `${p.leakageCurrent}${p.unit || 'mA'}`
    return resolvePrimarySymbolCodeVisible(node, props.canvasConfig?.showPrimarySymbolCode)
      ? (p.symbolCode || '')
      : ''
  }
  if (p.temperature !== undefined) {
    return `${p.temperature}℃`
  }
  return ''
}

const LIGHT_3D_TAG_COLORS = {
  '#eab308': '#b45309',
  '#facc15': '#b45309',
  '#22c55e': '#15803d',
  '#06b6d4': '#0e7490',
  '#fbbf24': '#d97706',
  '#4ade80': '#16a34a',
  '#38bdf8': '#0284c7',
  '#f59e0b': '#d97706',
  '#22d3ee': '#0891b2'
}

const get3DTagValColor = (accent, isDark = false) => {
  if (isDark) return accent
  return LIGHT_3D_TAG_COLORS[String(accent || '').toLowerCase()] || accent
}

const syncFloatingTagElement = (div, node, isDarkThemeScene, isZone = false) => {
  if (!div || !node) return
  const accent = node.props?.status === 'ALARM' ? '#ef4444' : node.color || '#0284c7'
  const valColor = get3DTagValColor(accent, isDarkThemeScene)
  const { nameSize, valueSize } = resolveNodeFontSizes(node, props.canvasConfig, '3d')

  if (isZone) {
    div.style.borderColor = accent
    div.style.fontSize = `${nameSize}px`
    div.textContent = node.name || ''
    return
  }

  let nameEl = div.querySelector('.tag-name')
  if (!nameEl) {
    nameEl = document.createElement('span')
    nameEl.className = 'tag-name'
    div.appendChild(nameEl)
  }
  nameEl.style.fontSize = `${nameSize}px`
  nameEl.textContent = node.name || ''

  const valStr = getNodeStatusValStr(node)
  let valEl = div.querySelector('.tag-val')
  if (valStr) {
    if (!valEl) {
      valEl = document.createElement('span')
      valEl.className = 'tag-val'
      div.appendChild(valEl)
    }
    valEl.style.color = valColor
    valEl.style.fontSize = `${valueSize}px`
    valEl.textContent = valStr
  } else if (valEl) {
    valEl.remove()
  }
}

const addFloatingLabel = (group, node, _yHeight, isZone = false) => {
  const div = document.createElement('div')
  div.className = isZone ? 'scada-3d-zone-tag' : 'scada-3d-node-tag'
  syncFloatingTagElement(div, node, getTheme().isDark, isZone)

  // 设备名称固定放置在设备前下方底座处，不再顶在设备头顶遮挡视图
  const [, plinthD] = getNodePlinthFootprint(node)
  const labelY = 0.12
  const zOffset = isZone ? 0 : plinthD * 0.5 + 0.92

  const label = new CSS2DObject(div)
  label.position.set(0, labelY, zOffset)
  group.add(label)
  labelTargets.push({ nodeId: node.id, node, yHeight: labelY, zOffset, isZone, div })
}

const build3DEdgeGroup = (edge) => {
  const srcNode = props.nodes.find((n) => n.id === edge.source)
  const tgtNode = props.nodes.find((n) => n.id === edge.target)
  if (!srcNode || !tgtNode) return null

  const p1 = getPortWorldPos(srcNode, edge.sourcePort)
  const p2 = getPortWorldPos(tgtNode, edge.targetPort)
  const bendRatio = Math.max(0.08, Math.min(0.92, Number(edge.bendOffset ?? 0.5)))
  const midX = p1.x + (p2.x - p1.x) * bendRatio
  const midZ = p1.z + (p2.z - p1.z) * bendRatio
  const pipeY = 0.55
  const isGridAerial = srcNode.type === 'grid_source' || tgtNode.type === 'grid_source'
  const runY = isGridAerial ? Math.max(pipeY, p1.y ?? pipeY, p2.y ?? pipeY, 3.92) : pipeY

  const isVerticalFirst =
    edge.orthoDir === 'v'
      ? true
      : edge.orthoDir === 'h'
        ? false
        : (edge.sourcePort && (edge.sourcePort.startsWith('top') || edge.sourcePort.startsWith('bottom'))) ||
          Math.abs(p2.z - p1.z) > Math.abs(p2.x - p1.x)

  const pts = []
  if (edge.lineType === 'straight') {
    if (isGridAerial) {
      const p1y = p1.y ?? runY
      const p2y = p2.y ?? runY
      const spanSag = Math.abs(p1y - p2y) < 0.25 ? -0.22 : Math.max(0.35, (runY - Math.min(p1y, p2y)) * 0.55)
      const steps = 14
      for (let si = 0; si <= steps; si++) {
        const t = si / steps
        pts.push(
          new THREE.Vector3(
            p1.x + (p2.x - p1.x) * t,
            p1y + (p2y - p1y) * t + Math.sin(Math.PI * t) * spanSag,
            p1.z + (p2.z - p1.z) * t
          )
        )
      }
    } else {
      if ((p1.y ?? pipeY) > pipeY + 0.05) pts.push(new THREE.Vector3(p1.x, p1.y, p1.z))
      pts.push(new THREE.Vector3(p1.x, pipeY, p1.z), new THREE.Vector3(p2.x, pipeY, p2.z))
      if ((p2.y ?? pipeY) > pipeY + 0.05) pts.push(new THREE.Vector3(p2.x, p2.y, p2.z))
    }
  } else if (edge.lineType === 'bezier') {
    const tension = Math.max(0.1, Math.min(1, Number(edge.curveTension ?? 0.5)))
    const startY = isGridAerial ? (p1.y ?? runY) : pipeY
    const endY = isGridAerial ? (p2.y ?? runY) : pipeY
    const ctrlY = isGridAerial ? runY : pipeY
    if (!isGridAerial && (p1.y ?? pipeY) > pipeY + 0.05) {
      pts.push(new THREE.Vector3(p1.x, p1.y, p1.z))
    }
    const pStart = new THREE.Vector3(p1.x, startY, p1.z)
    const pEnd = new THREE.Vector3(p2.x, endY, p2.z)
    let c1, c2
    if (isVerticalFirst) {
      const dz = (p2.z - p1.z) * tension
      c1 = new THREE.Vector3(p1.x, ctrlY, p1.z + dz)
      c2 = new THREE.Vector3(p2.x, ctrlY, p2.z - dz)
    } else {
      const dx = (p2.x - p1.x) * tension
      c1 = new THREE.Vector3(p1.x + dx, ctrlY, p1.z)
      c2 = new THREE.Vector3(p2.x - dx, ctrlY, p2.z)
    }
    const bez = new THREE.CubicBezierCurve3(pStart, c1, c2, pEnd)
    pts.push(...bez.getPoints(16))
    if (!isGridAerial && (p2.y ?? pipeY) > pipeY + 0.05) {
      pts.push(new THREE.Vector3(p2.x, p2.y, p2.z))
    }
  } else {
    if (Math.abs((p1.y ?? runY) - runY) > 0.05) {
      pts.push(new THREE.Vector3(p1.x, p1.y, p1.z))
    }
    if (isVerticalFirst) {
      pts.push(
        new THREE.Vector3(p1.x, runY, p1.z),
        new THREE.Vector3(p1.x, runY, midZ),
        new THREE.Vector3(p2.x, runY, midZ),
        new THREE.Vector3(p2.x, runY, p2.z)
      )
    } else {
      pts.push(
        new THREE.Vector3(p1.x, runY, p1.z),
        new THREE.Vector3(midX, runY, p1.z),
        new THREE.Vector3(midX, runY, p2.z),
        new THREE.Vector3(p2.x, runY, p2.z)
      )
    }
    if (Math.abs((p2.y ?? runY) - runY) > 0.05) {
      pts.push(new THREE.Vector3(p2.x, p2.y, p2.z))
    }
  }

  const curve = new THREE.CatmullRomCurve3(pts, false, 'catmullrom', 0.1)
  const origColorHex = edge.color || '#0284c7'
  const edgeColor = new THREE.Color(props.selectedId === edge.id ? '#facc15' : origColorHex)
  const g = new THREE.Group()

  const tubeRadius = Math.max(0.095, (Number(edge.width) || 3) * 0.032)
  const tubeMat = makeMat(edgeColor, {
    metalness: 0.35,
    roughness: 0.35,
    emissive: edgeColor,
    emissiveIntensity: edge.animated ? 0.32 : 0.1
  })
  const tube = new THREE.Mesh(new THREE.TubeGeometry(curve, 36, tubeRadius, 8, false), tubeMat)
  tube.castShadow = true
  g.add(tube)
  edgeVisualMap.set(edge.id, { tubeMat, origColorHex })

  // 起止接口金属连接端子箍，视觉上锚固于设备接口壁面
  const collarMat = makeMat(0x64748b, { metalness: 0.72, roughness: 0.28 })
  addCyl(g, tubeRadius * 1.55, tubeRadius * 1.55, 0.16, 10, collarMat, p1.x, p1.y ?? pipeY, p1.z)
  addCyl(g, tubeRadius * 1.55, tubeRadius * 1.55, 0.16, 10, collarMat, p2.x, p2.y ?? pipeY, p2.z)

  // 中段管架支墩（仅地面走线生成，外部电网架空空中线不落柱）
  if (!isGridAerial) {
    const midPt = curve.getPointAt(0.5)
    addCyl(g, 0.055, 0.075, pipeY, 8, makeMat(0x64748b, { metalness: 0.65 }), midPt.x, pipeY / 2, midPt.z)
  }

  const medium = inferEdgeMedium(edge, srcNode, tgtNode)
  edgeCurvesForExport.push({
    edge,
    curve,
    medium,
    color: '#' + edgeColor.getHexString()
  })

  const flowSym = edge.flowSymbol || (medium === 'ac' ? 'arrow' : medium === 'signal' ? 'dot' : 'orb')
  if (edge.animated && flowSym !== 'none') {
    const spd = edge.speed === 'fast' ? 0.55 : edge.speed === 'slow' ? 0.22 : 0.36
    const dir = edge.direction === 'reverse' ? -1 : 1
    for (let k = 0; k < 2; k++) {
      const geo =
        flowSym === 'arrow'
          ? new THREE.BoxGeometry(tubeRadius * 2.1, tubeRadius * 2.1, tubeRadius * 3.8)
          : flowSym === 'dot'
            ? new THREE.SphereGeometry(tubeRadius * 1.15, 8, 8)
            : new THREE.SphereGeometry(tubeRadius * 1.65, 10, 10)
      const orb = new THREE.Mesh(geo, makeMat(0xffffff, { emissive: edgeColor, emissiveIntensity: 1.4 }))
      g.add(orb)
      edgeParticleItems.push({
        mesh: orb,
        curve,
        t: k * 0.5,
        speed: spd,
        dir
      })
    }
  }
  return g
}

const updateSelectionVisuals = () => {
  const selId = props.selectedId
  deviceSelectionMap.forEach((item, id) => {
    const isSel = id === selId
    if (item.selRing) item.selRing.visible = isSel
    if (item.barMat) {
      const col = new THREE.Color(isSel ? 0xfacc15 : item.accentHex)
      item.barMat.color.copy(col)
      item.barMat.emissive.copy(col)
    }
    if (item.lineBasicMat) {
      item.lineBasicMat.color.set(isSel ? 0xfacc15 : item.accentHex)
    }
  })
  edgeVisualMap.forEach((item, id) => {
    const isSel = id === selId
    if (item.tubeMat) {
      const col = new THREE.Color(isSel ? '#facc15' : item.origColorHex)
      item.tubeMat.color.copy(col)
      item.tubeMat.emissive.copy(col)
    }
  })
}

const updatePackHighlightVisuals = () => {
  const key = props.selectedPackKey
  packVisualMap.forEach((item, packKey) => {
    const isSel = packKey === key
    if (item.hi) item.hi.visible = isSel
    if (item.trayMesh) item.trayMesh.material = isSel ? item.selMat : item.defaultMat
  })
}

const updateDoorTargets = () => {
  const nodeMap = new Map(props.nodes.map((n) => [n.id, n]))
  let changed = false
  for (const dItem of doorAnimItems) {
    const latestNode = nodeMap.get(dItem.nodeId)
    if (!latestNode) continue
    const nextTarget = isNodeDoorOpen(latestNode) ? 1 : 0
    if (dItem.targetFrac !== nextTarget) {
      dItem.targetFrac = nextTarget
      changed = true
    }
  }
  if (changed) markShadowsDirty()
}

const updateDynamicNodeReadouts = () => {
  const nodeMap = new Map(props.nodes.map((n) => [n.id, n]))
  const isDarkThemeScene = getTheme().isDark
  for (const item of labelTargets) {
    const latest = nodeMap.get(item.nodeId)
    if (!latest) continue
    item.node = latest
    syncFloatingTagElement(item.div, latest, isDarkThemeScene, item.isZone)
  }
}

const rebuildSceneFromCanvas = () => {
  if (!devicesGroup || !zonesGroup || !edgesGroup) return
  needsRebuild = false
  spinningParts.length = 0
  pulseItems.length = 0
  doorAnimItems.length = 0
  edgeParticleItems.length = 0
  pickableMeshes.length = 0
  labelTargets.length = 0
  zoneRectsForExport.length = 0
  edgeCurvesForExport.length = 0
  deviceSelectionMap.clear()
  edgeVisualMap.clear()
  packVisualMap.clear()
  clearGroup(zonesGroup)
  clearGroup(edgesGroup)
  clearGroup(devicesGroup)

  for (const node of props.nodes) {
    if (['text_label', 'header_banner', 'data_card'].includes(node.type)) continue
    const pos = toWorld(node.x + node.width / 2, node.y + node.height / 2)

    if (node.type === 'zone_platform') {
      const nw = Math.max(2.2, (Number(node.width) || 140) * SCALE)
      const nd = Math.max(1.8, (Number(node.height) || 110) * SCALE)
      const accentColor = new THREE.Color(node.color || '#0284c7')
      const zg = new THREE.Group()
      zg.position.set(pos.x, 0, pos.z)

      const pad = new THREE.Mesh(
        new THREE.BoxGeometry(nw, 0.06, nd),
        makeMat(accentColor, { transparent: true, opacity: getTheme().isDark ? 0.14 : 0.1 })
      )
      pad.position.y = 0.055
      pad.receiveShadow = true
      zg.add(pad)

      const border = new THREE.LineSegments(
        new THREE.EdgesGeometry(new THREE.BoxGeometry(nw, 0.08, nd)),
        new THREE.LineBasicMaterial({ color: accentColor, transparent: true, opacity: 0.72 })
      )
      border.position.y = 0.06
      zg.add(border)
      zonesGroup.add(zg)

      zoneRectsForExport.push({
        name: node.name,
        color: node.color || '#0284c7',
        corners: [
          new THREE.Vector3(pos.x - nw / 2, 0.05, pos.z - nd / 2),
          new THREE.Vector3(pos.x + nw / 2, 0.05, pos.z - nd / 2),
          new THREE.Vector3(pos.x + nw / 2, 0.05, pos.z + nd / 2),
          new THREE.Vector3(pos.x - nw / 2, 0.05, pos.z + nd / 2)
        ]
      })
      continue
    }

    const devGroup = build3DDeviceGroup(node)
    devGroup.position.set(pos.x, 0, pos.z)
    devGroup.userData = { nodeId: node.id, nodeType: node.type }
    devGroup.traverse((child) => {
      if (child.isMesh) {
        child.userData.nodeId = node.id
        pickableMeshes.push(child)
      }
    })
    devicesGroup.add(devGroup)
  }

  for (const edge of props.edges) {
    const eg = build3DEdgeGroup(edge)
    if (eg) edgesGroup.add(eg)
  }
  markShadowsDirty()
}

const initThree = () => {
  const el = containerRef.value
  if (!el) return

  scene = new THREE.Scene()
  const width = el.clientWidth || 1000
  const height = el.clientHeight || 650

  camera = new THREE.PerspectiveCamera(40, width / height, 0.5, 350)
  camera.position.set(0, 39, 54)

  renderer = new THREE.WebGLRenderer({
    antialias: true,
    alpha: true,
    preserveDrawingBuffer: true,
    powerPreference: 'high-performance'
  })
  renderer.setSize(width, height)
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5))
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = THREE.PCFSoftShadowMap
  renderer.shadowMap.autoUpdate = false
  renderer.toneMapping = THREE.ACESFilmicToneMapping
  el.appendChild(renderer.domElement)

  // 生成物理环境光照贴图（让玻璃、不锈钢、铝材呈现真实金属与镜面质感）
  const pmremGenerator = new THREE.PMREMGenerator(renderer)
  envRenderTarget = pmremGenerator.fromScene(new RoomEnvironment(), 0.04)
  scene.environment = envRenderTarget.texture
  pmremGenerator.dispose()

  labelRenderer = new CSS2DRenderer()
  labelRenderer.setSize(width, height)
  labelRenderer.domElement.style.position = 'absolute'
  labelRenderer.domElement.style.top = '0'
  labelRenderer.domElement.style.left = '0'
  labelRenderer.domElement.style.pointerEvents = 'none'
  el.appendChild(labelRenderer.domElement)

  controls = new OrbitControls(camera, renderer.domElement)
  controls.enableDamping = true
  controls.dampingFactor = 0.07
  controls.maxPolarAngle = Math.PI / 2.04
  controls.minDistance = 2.0
  controls.maxDistance = 110
  controls.target.set(0, 0.6, 1)

  lightsGroup = new THREE.Group()
  gridGroup = new THREE.Group()
  zonesGroup = new THREE.Group()
  edgesGroup = new THREE.Group()
  devicesGroup = new THREE.Group()
  scene.add(lightsGroup, gridGroup, zonesGroup, edgesGroup, devicesGroup)

  setupLightingAndTheme()
  buildFloorGrid()
  rebuildSceneFromCanvas()

  renderer.domElement.addEventListener('pointerdown', onCanvasPointerDown)
  renderer.domElement.addEventListener('pointerup', onCanvasPointerUp)
  renderer.domElement.addEventListener('dblclick', onCanvasDblClick)

  resizeRendererFn = () => {
    if (!containerRef.value || !renderer || !camera || !labelRenderer) return
    const nw = containerRef.value.clientWidth
    const nh = containerRef.value.clientHeight
    if (nw <= 0 || nh <= 0) return
    camera.aspect = nw / nh
    camera.updateProjectionMatrix()
    renderer.setSize(nw, nh)
    labelRenderer.setSize(nw, nh)
  }
  resizeObserver = new ResizeObserver(resizeRendererFn)
  resizeObserver.observe(el)

  const clock = new THREE.Clock()
  let animElapsed = 0
  animateLoopFn = () => {
    if (!props.active) {
      animFrameId = null
      return
    }
    animFrameId = requestAnimationFrame(animateLoopFn)
    const dt = Math.min(clock.getDelta(), 0.05)
    animElapsed += dt

    for (const item of spinningParts) {
      if (item.axis === 'z') item.mesh.rotation.z -= dt * item.speed
      else if (item.axis === 'x') item.mesh.rotation.x += dt * item.speed
      else item.mesh.rotation.y += dt * item.speed
    }

    for (const pi of pulseItems) {
      const wave = 0.5 + 0.5 * Math.sin(animElapsed * pi.speed)
      pi.mat.emissiveIntensity = pi.min + (pi.max - pi.min) * wave
    }

    let doorsMoving = false
    for (const dItem of doorAnimItems) {
      if (Math.abs(dItem.targetFrac - dItem.curFrac) > 0.002) {
        dItem.curFrac += (dItem.targetFrac - dItem.curFrac) * Math.min(1, dt * 8.5)
        dItem.pivot.rotation.y = dItem.openAngle * dItem.curFrac
        prevDoorFracs.set(dItem.key, dItem.curFrac)
        doorsMoving = true
      }
    }
    if (doorsMoving) markShadowsDirty()

    for (const p of edgeParticleItems) {
      p.t += dt * p.speed * p.dir
      if (p.t > 1) p.t -= 1
      if (p.t < 0) p.t += 1
      const pos = p.curve.getPointAt(Math.max(0, Math.min(1, p.t)))
      p.mesh.position.copy(pos)
    }

    controls.autoRotate = autoRotate.value
    controls.autoRotateSpeed = 0.85
    controls.update()
    renderer.render(scene, camera)
    labelRenderer.render(scene, camera)
  }
  if (props.active) {
    clock.getDelta()
    startAnimLoop()
  }
}

const onCanvasPointerDown = (e) => {
  pointerDownPos = { x: e.clientX, y: e.clientY }
}

const focusNodeInCamera = (node) => {
  if (!node || !camera || !controls) return
  const wp = toWorld(node.x + node.width / 2, node.y + node.height / 2)
  controls.target.set(wp.x, 1.35, wp.z)
  camera.position.set(wp.x + 2.4, 3.2, wp.z + 5.2)
  controls.update()
}

const raycastPick = (e) => {
  if (!renderer || !camera) return null
  const rect = renderer.domElement.getBoundingClientRect()
  pointer.x = ((e.clientX - rect.left) / rect.width) * 2 - 1
  pointer.y = -((e.clientY - rect.top) / rect.height) * 2 + 1
  raycaster.setFromCamera(pointer, camera)
  const hits = raycaster.intersectObjects(pickableMeshes, false)
  return hits.length > 0 ? hits[0] : null
}

const onCanvasDblClick = (e) => {
  const hit = raycastPick(e)
  const nid = hit?.object?.userData?.nodeId
  if (!nid) return
  const targetNode = props.nodes.find((n) => n.id === nid)
  if (targetNode) {
    emit('select-node', nid)
    focusNodeInCamera(targetNode)
  }
}

const onCanvasPointerUp = (e) => {
  const dist = Math.hypot(e.clientX - pointerDownPos.x, e.clientY - pointerDownPos.y)
  if (dist > 5) return
  const hit = raycastPick(e)
  if (hit) {
    const ud = hit.object.userData || {}
    const nid = ud.nodeId
    if (nid) {
      const targetNode = props.nodes.find((n) => n.id === nid)
      emit('select-node', nid)
      if (targetNode && ud.packInfo) {
        emit('inspect-pack', {
          node: targetNode,
          clusterIdx: ud.packInfo.clusterIdx,
          packIdx: ud.packInfo.packIdx
        })
      } else if (targetNode && ud.isDoor && hasCabinetDoor(targetNode.type)) {
        emit('toggle-door', targetNode)
      } else if (targetNode && (isSwitchBreaker(targetNode.type) || targetNode.type === 'onoff_valve')) {
        emit('toggle-switch', targetNode)
      }
    }
  } else {
    emit('select-node', null)
  }
}

const setCameraPreset = (preset) => {
  if (!camera || !controls) return
  if (preset === 'iso') camera.position.set(0, 39, 54)
  else if (preset === 'top') camera.position.set(0, 60, 5)
  else if (preset === 'front') camera.position.set(0, 17, 54)
  controls.target.set(0, 0.6, 1)
  controls.update()
}

const getNodeLabelText = (node) => {
  const valStr = getNodeStatusValStr(node)
  return valStr ? `${node.name} · ${valStr}` : node.name
}

const build3DSvgString = () => {
  if (!scene || !camera) return ''
  const th = getTheme()
  const w = 1600
  const h = 900
  const exportAspect = w / h
  const exportCam = camera.clone()
  if (camera.aspect > exportAspect) {
    const vRad = THREE.MathUtils.degToRad(camera.fov)
    const targetVRad = 2 * Math.atan(Math.tan(vRad / 2) * (camera.aspect / exportAspect))
    exportCam.fov = Math.min(68, THREE.MathUtils.radToDeg(targetVRad))
  }
  exportCam.aspect = exportAspect
  exportCam.updateProjectionMatrix()
  exportCam.updateMatrixWorld()

  const prevGridVis = gridGroup.visible
  const prevZonesVis = zonesGroup.visible
  const prevEdgesVis = edgesGroup.visible
  gridGroup.visible = false
  zonesGroup.visible = false
  edgesGroup.visible = false

  // 临时隐藏静止的旋转叶轮/风扇网格，稍后用透视矩阵投影生成带原生 60fps 旋转动画的 SVG 矢量叶轮层
  const prevSpinVis = spinningParts.map((sp) => {
    const v = sp.mesh.visible
    if (sp.svgKind) sp.mesh.visible = false
    return v
  })

  const svgColorRestore = []
  devicesGroup.traverse((obj) => {
    const mats = Array.isArray(obj.material) ? obj.material : obj.material ? [obj.material] : []
    mats.forEach((m) => {
      if (m.userData?.svgHex !== undefined) {
        svgColorRestore.push([m, m.color.getHex()])
        m.color.setHex(m.userData.svgHex)
      }
    })
  })

  const svgRenderer = new SVGRenderer()
  svgRenderer.setSize(w, h)
  svgRenderer.setPrecision(2)
  svgRenderer.setQuality('high')
  svgRenderer.overdraw = 0.45
  svgRenderer.render(scene, exportCam)

  svgColorRestore.forEach(([m, prevHex]) => m.color.setHex(prevHex))

  spinningParts.forEach((sp, idx) => {
    sp.mesh.visible = prevSpinVis[idx]
  })
  gridGroup.visible = prevGridVis
  zonesGroup.visible = prevZonesVis
  edgesGroup.visible = prevEdgesVis

  const svgEl = svgRenderer.domElement
  svgEl.setAttribute('xmlns', 'http://www.w3.org/2000/svg')
  svgEl.setAttribute('version', '1.1')

  const projVec = new THREE.Vector3()
  const projectPtFloat = (x, y, z) => {
    projVec.set(x, y, z).project(exportCam)
    return {
      x: projVec.x * (w / 2),
      y: -projVec.y * (h / 2),
      z: projVec.z
    }
  }
  const projectPt = (x, y, z) => {
    const p = projectPtFloat(x, y, z)
    return {
      x: Number(p.x.toFixed(1)),
      y: Number(p.y.toFixed(1)),
      z: p.z
    }
  }

  const underLayer = document.createElementNS('http://www.w3.org/2000/svg', 'g')
  underLayer.setAttribute('id', 'scada-3d-underlayer')

  const defs = document.createElementNS('http://www.w3.org/2000/svg', 'defs')
  const styleEl = document.createElementNS('http://www.w3.org/2000/svg', 'style')
  styleEl.setAttribute('type', 'text/css')
  styleEl.textContent = `
    @keyframes scada3d-flow-fwd { from { stroke-dashoffset: 24; } to { stroke-dashoffset: 0; } }
    @keyframes scada3d-flow-rev { from { stroke-dashoffset: 0; } to { stroke-dashoffset: 24; } }
    @keyframes scada3d-flow-ac-fwd { from { stroke-dashoffset: 23; } to { stroke-dashoffset: 0; } }
    @keyframes scada3d-flow-ac-rev { from { stroke-dashoffset: 0; } to { stroke-dashoffset: 23; } }
    @keyframes scada3d-flow-dc-fwd { from { stroke-dashoffset: 18; } to { stroke-dashoffset: 0; } }
    @keyframes scada3d-flow-dc-rev { from { stroke-dashoffset: 0; } to { stroke-dashoffset: 18; } }
    .s3d-flow-fwd { stroke-dasharray: 8 6; animation: scada3d-flow-fwd 0.9s linear infinite; }
    .s3d-flow-rev { stroke-dasharray: 8 6; animation: scada3d-flow-rev 0.9s linear infinite; }
    .s3d-flow-ac-fwd { stroke-dasharray: 10 5 3 5; animation: scada3d-flow-ac-fwd 0.9s linear infinite; }
    .s3d-flow-ac-rev { stroke-dasharray: 10 5 3 5; animation: scada3d-flow-ac-rev 0.9s linear infinite; }
    .s3d-flow-dc-fwd { stroke-dasharray: 12 6; animation: scada3d-flow-dc-fwd 0.85s linear infinite; }
    .s3d-flow-dc-rev { stroke-dasharray: 12 6; animation: scada3d-flow-dc-rev 0.85s linear infinite; }
  `
  defs.appendChild(styleEl)
  underLayer.appendChild(defs)

  const bgRect = document.createElementNS('http://www.w3.org/2000/svg', 'rect')
  bgRect.setAttribute('x', String(-w / 2))
  bgRect.setAttribute('y', String(-h / 2))
  bgRect.setAttribute('width', String(w))
  bgRect.setAttribute('height', String(h))
  bgRect.setAttribute('fill', effective3DBgColor.value || th.skyBg)
  underLayer.appendChild(bgRect)

  if (hasCustomBgImage.value && props.canvasConfig?.bgImage) {
    const bgImgEl = document.createElementNS('http://www.w3.org/2000/svg', 'image')
    bgImgEl.setAttribute('x', String(-w / 2))
    bgImgEl.setAttribute('y', String(-h / 2))
    bgImgEl.setAttribute('width', String(w))
    bgImgEl.setAttribute('height', String(h))
    bgImgEl.setAttribute('href', props.canvasConfig.bgImage)
    bgImgEl.setAttribute('opacity', String(props.canvasConfig?.bgImageOpacity ?? 0.92))
    const fit = props.canvasConfig?.bgImageFit
    bgImgEl.setAttribute(
      'preserveAspectRatio',
      fit === 'contain' ? 'xMidYMid meet' : fit === 'cover' ? 'xMidYMid slice' : 'none'
    )
    underLayer.appendChild(bgImgEl)
  }

  const cw = (Number(props.canvasConfig?.width) || 1480) * SCALE
  const ch = (Number(props.canvasConfig?.height) || 880) * SCALE
  const halfW = cw / 2 + 4
  const halfH = ch / 2 + 4

  // 透视地面台地多边形（浅色主题显着区分天空与地面，叠加背景图时自动半透明透出底图）
  const deckCorners = [
    projectPt(-halfW, 0, -halfH),
    projectPt(halfW, 0, -halfH),
    projectPt(halfW, 0, halfH),
    projectPt(-halfW, 0, halfH)
  ]
  const deckPoly = document.createElementNS('http://www.w3.org/2000/svg', 'polygon')
  deckPoly.setAttribute('points', deckCorners.map((p) => `${p.x},${p.y}`).join(' '))
  deckPoly.setAttribute('fill', `#${th.apronColor.toString(16).padStart(6, '0')}`)
  if (hasCustomBgImage.value) {
    deckPoly.setAttribute('fill-opacity', '0.18')
  }
  deckPoly.setAttribute('stroke', `#${th.curbColor.toString(16).padStart(6, '0')}`)
  deckPoly.setAttribute('stroke-width', '1.6')
  underLayer.appendChild(deckPoly)

  const gridSvg = document.createElementNS('http://www.w3.org/2000/svg', 'g')
  gridSvg.setAttribute('stroke', th.svgGridStroke)
  gridSvg.setAttribute('stroke-width', '0.85')
  gridSvg.setAttribute('stroke-opacity', th.svgGridOpacity)
  const steps = 18
  for (let i = 0; i <= steps; i++) {
    const gx = -halfW + (halfW * 2 * i) / steps
    const a = projectPt(gx, 0, -halfH)
    const b = projectPt(gx, 0, halfH)
    const l1 = document.createElementNS('http://www.w3.org/2000/svg', 'line')
    l1.setAttribute('x1', String(a.x)); l1.setAttribute('y1', String(a.y))
    l1.setAttribute('x2', String(b.x)); l1.setAttribute('y2', String(b.y))
    gridSvg.appendChild(l1)

    const gz = -halfH + (halfH * 2 * i) / steps
    const c = projectPt(-halfW, 0, gz)
    const d = projectPt(halfW, 0, gz)
    const l2 = document.createElementNS('http://www.w3.org/2000/svg', 'line')
    l2.setAttribute('x1', String(c.x)); l2.setAttribute('y1', String(c.y))
    l2.setAttribute('x2', String(d.x)); l2.setAttribute('y2', String(d.y))
    gridSvg.appendChild(l2)
  }
  underLayer.appendChild(gridSvg)

  for (const zItem of zoneRectsForExport) {
    const pts = zItem.corners.map((v) => {
      const p = projectPt(v.x, v.y, v.z)
      return `${p.x},${p.y}`
    }).join(' ')
    const poly = document.createElementNS('http://www.w3.org/2000/svg', 'polygon')
    poly.setAttribute('points', pts)
    poly.setAttribute('fill', zItem.color)
    poly.setAttribute('fill-opacity', th.isDark ? '0.12' : '0.09')
    poly.setAttribute('stroke', zItem.color)
    poly.setAttribute('stroke-width', '1.4')
    poly.setAttribute('stroke-opacity', '0.65')
    poly.setAttribute('stroke-dasharray', '6 4')
    underLayer.appendChild(poly)
  }

  const pipesGroup = document.createElementNS('http://www.w3.org/2000/svg', 'g')
  pipesGroup.setAttribute('id', 'scada-3d-pipelines')
  for (const item of edgeCurvesForExport) {
    const pts3D = item.curve.getPoints(24)
    const d = pts3D
      .map((pt, i) => {
        const p = projectPt(pt.x, pt.y, pt.z)
        return `${i === 0 ? 'M' : 'L'} ${p.x} ${p.y}`
      })
      .join(' ')

    const basePath = document.createElementNS('http://www.w3.org/2000/svg', 'path')
    basePath.setAttribute('d', d)
    basePath.setAttribute('fill', 'none')
    basePath.setAttribute('stroke', item.color)
    basePath.setAttribute('stroke-width', String(Math.max(4.5, (Number(item.edge.width) || 3) * 1.5)))
    basePath.setAttribute('stroke-opacity', th.isDark ? '0.32' : '0.26')
    basePath.setAttribute('stroke-linecap', 'round')
    basePath.setAttribute('stroke-linejoin', 'round')
    pipesGroup.appendChild(basePath)

    const corePath = document.createElementNS('http://www.w3.org/2000/svg', 'path')
    corePath.setAttribute('d', d)
    corePath.setAttribute('fill', 'none')
    corePath.setAttribute('stroke', item.color)
    corePath.setAttribute('stroke-width', String(Math.max(2.2, Number(item.edge.width) || 2.5)))
    corePath.setAttribute('stroke-linecap', 'round')
    corePath.setAttribute('stroke-linejoin', 'round')
    if (item.edge.animated) {
      const medCls = item.medium === 'ac' ? 'ac-' : item.medium === 'dc' ? 'dc-' : ''
      corePath.setAttribute('class', item.edge.direction === 'reverse' ? `s3d-flow-${medCls}rev` : `s3d-flow-${medCls}fwd`)
    }
    pipesGroup.appendChild(corePath)
  }
  underLayer.appendChild(pipesGroup)

  svgEl.insertBefore(underLayer, svgEl.firstChild)

  // 3.5 动态旋转设备叶轮层（基于精确 3D->2D 透视雅可比矩阵投影 + SMIL <animateTransform> 旋转动画）
  const animRotorsGroup = document.createElementNS('http://www.w3.org/2000/svg', 'g')
  animRotorsGroup.setAttribute('id', 'scada-3d-spinning-rotors')
  const tmpCenter = new THREE.Vector3()
  const tmpQuat = new THREE.Quaternion()
  const tmpE1 = new THREE.Vector3()
  const tmpE2 = new THREE.Vector3()

  for (const sp of spinningParts) {
    if (!sp.svgKind || !sp.mesh) continue
    sp.mesh.updateWorldMatrix(true, false)
    sp.mesh.getWorldPosition(tmpCenter)
    if (sp.mesh.parent) sp.mesh.parent.getWorldQuaternion(tmpQuat)
    else tmpQuat.identity()

    if (sp.axis === 'z') {
      tmpE1.set(1, 0, 0).applyQuaternion(tmpQuat)
      tmpE2.set(0, 1, 0).applyQuaternion(tmpQuat)
    } else if (sp.axis === 'x') {
      tmpE1.set(0, 1, 0).applyQuaternion(tmpQuat)
      tmpE2.set(0, 0, 1).applyQuaternion(tmpQuat)
    } else {
      tmpE1.set(1, 0, 0).applyQuaternion(tmpQuat)
      tmpE2.set(0, 0, 1).applyQuaternion(tmpQuat)
    }

    const p0 = projectPtFloat(tmpCenter.x, tmpCenter.y, tmpCenter.z)
    if (p0.z > 1) continue
    const p1 = projectPtFloat(tmpCenter.x + tmpE1.x, tmpCenter.y + tmpE1.y, tmpCenter.z + tmpE1.z)
    const p2 = projectPtFloat(tmpCenter.x + tmpE2.x, tmpCenter.y + tmpE2.y, tmpCenter.z + tmpE2.z)

    const ax = p1.x - p0.x
    const ay = p1.y - p0.y
    const bx = p2.x - p0.x
    const by = p2.y - p0.y

    const matWrap = document.createElementNS('http://www.w3.org/2000/svg', 'g')
    matWrap.setAttribute(
      'transform',
      `matrix(${ax.toFixed(3)} ${ay.toFixed(3)} ${bx.toFixed(3)} ${by.toFixed(3)} ${p0.x.toFixed(1)} ${p0.y.toFixed(1)})`
    )

    const spinInner = document.createElementNS('http://www.w3.org/2000/svg', 'g')
    const dur = (Math.PI * 2 / Math.max(0.8, sp.speed || 2.6)).toFixed(2)
    const anim = document.createElementNS('http://www.w3.org/2000/svg', 'animateTransform')
    anim.setAttribute('attributeName', 'transform')
    anim.setAttribute('type', 'rotate')
    anim.setAttribute('from', '0 0 0')
    anim.setAttribute('to', '360 0 0')
    anim.setAttribute('dur', `${dur}s`)
    anim.setAttribute('repeatCount', 'indefinite')
    spinInner.appendChild(anim)

    const r = sp.radius || 1.5
    if (sp.svgKind === 'wind_blades') {
      for (const deg of [0, 120, 240]) {
        const bladePath = document.createElementNS('http://www.w3.org/2000/svg', 'path')
        bladePath.setAttribute(
          'd',
          `M -0.09 0.18 L -0.15 0.58 L -0.045 ${r} L 0.045 ${r} L 0.15 0.58 L 0.09 0.18 Z`
        )
        bladePath.setAttribute('fill', sp.bladeColor || '#f8fafc')
        bladePath.setAttribute('stroke', '#475569')
        bladePath.setAttribute('stroke-width', '1.1')
        bladePath.setAttribute('vector-effect', 'non-scaling-stroke')
        bladePath.setAttribute('transform', `rotate(${deg})`)
        spinInner.appendChild(bladePath)
      }
      const cap = document.createElementNS('http://www.w3.org/2000/svg', 'circle')
      cap.setAttribute('cx', '0')
      cap.setAttribute('cy', '0')
      cap.setAttribute('r', '0.26')
      cap.setAttribute('fill', sp.hubColor || '#06b6d4')
      cap.setAttribute('stroke', '#f8fafc')
      cap.setAttribute('stroke-width', '1.2')
      cap.setAttribute('vector-effect', 'non-scaling-stroke')
      spinInner.appendChild(cap)
    } else if (sp.svgKind === 'fan_blades') {
      for (const deg of [0, 90, 180, 270]) {
        const fanBlade = document.createElementNS('http://www.w3.org/2000/svg', 'path')
        fanBlade.setAttribute(
          'd',
          `M 0.08 -0.045 L ${(r * 0.9).toFixed(3)} -0.13 Q ${r.toFixed(3)} 0 ${(r * 0.9).toFixed(3)} 0.13 L 0.08 0.045 Z`
        )
        fanBlade.setAttribute('fill', sp.bladeColor || '#e2e8f0')
        fanBlade.setAttribute('stroke', '#334155')
        fanBlade.setAttribute('stroke-width', '1')
        fanBlade.setAttribute('vector-effect', 'non-scaling-stroke')
        fanBlade.setAttribute('transform', `rotate(${deg})`)
        spinInner.appendChild(fanBlade)
      }
      const hub = document.createElementNS('http://www.w3.org/2000/svg', 'circle')
      hub.setAttribute('cx', '0')
      hub.setAttribute('cy', '0')
      hub.setAttribute('r', '0.16')
      hub.setAttribute('fill', sp.hubColor || '#64748b')
      spinInner.appendChild(hub)
    } else if (sp.svgKind === 'pump_coupling') {
      for (const deg of [0, 90]) {
        const bar = document.createElementNS('http://www.w3.org/2000/svg', 'rect')
        bar.setAttribute('x', String(-r))
        bar.setAttribute('y', '-0.06')
        bar.setAttribute('width', String(r * 2))
        bar.setAttribute('height', '0.12')
        bar.setAttribute('rx', '0.04')
        bar.setAttribute('fill', sp.bladeColor || '#fef08a')
        bar.setAttribute('stroke', '#b45309')
        bar.setAttribute('stroke-width', '0.9')
        bar.setAttribute('vector-effect', 'non-scaling-stroke')
        bar.setAttribute('transform', `rotate(${deg})`)
        spinInner.appendChild(bar)
      }
      const c = document.createElementNS('http://www.w3.org/2000/svg', 'circle')
      c.setAttribute('cx', '0')
      c.setAttribute('cy', '0')
      c.setAttribute('r', '0.14')
      c.setAttribute('fill', sp.hubColor || '#f59e0b')
      spinInner.appendChild(c)
    }

    matWrap.appendChild(spinInner)
    animRotorsGroup.appendChild(matWrap)
  }
  svgEl.appendChild(animRotorsGroup)

  const interactiveLabels = []
  const hudGroup = document.createElementNS('http://www.w3.org/2000/svg', 'g')
  hudGroup.setAttribute('id', 'scada-3d-hud-labels')
  const haloStroke = th.isDark ? '#0c172b' : '#ffffff'
  for (const item of labelTargets) {
    if (item.isZone) continue
    const worldPos = toWorld(item.node.x + item.node.width / 2, item.node.y + item.node.height / 2)
    const labelZ = worldPos.z + (item.zOffset || 0)
    const p = projectPt(worldPos.x, item.yHeight, labelZ)
    if (p.z > 1) continue
    const valStr = getNodeStatusValStr(item.node)
    const accent = item.node.props?.status === 'ALARM' ? '#ef4444' : item.node.color || '#0284c7'
    const valColor = get3DTagValColor(accent, th.isDark)
    const { nameSize, valueSize } = resolveNodeFontSizes(item.node, props.canvasConfig, '3d')
    interactiveLabels.push({
      p: [Number(worldPos.x.toFixed(2)), Number(item.yHeight.toFixed(2)), Number(labelZ.toFixed(2))],
      name: item.node.name || '',
      val: valStr,
      valColor,
      accent,
      nameFontSize: nameSize,
      valueFontSize: valueSize
    })

    const gTag = document.createElementNS('http://www.w3.org/2000/svg', 'g')
    gTag.setAttribute('transform', `translate(${p.x}, ${p.y})`)

    const nameY = valStr ? String(-Math.max(3, Math.round(valueSize * 0.35))) : '4'
    const valY = String(Math.max(9, Math.round(valueSize * 0.95)))

    const txtName = document.createElementNS('http://www.w3.org/2000/svg', 'text')
    txtName.setAttribute('x', '0')
    txtName.setAttribute('y', nameY)
    txtName.setAttribute('fill', th.tagText)
    txtName.setAttribute('stroke', haloStroke)
    txtName.setAttribute('stroke-width', '3')
    txtName.setAttribute('paint-order', 'stroke')
    txtName.setAttribute('font-size', String(nameSize))
    txtName.setAttribute('font-weight', 'bold')
    txtName.setAttribute('text-anchor', 'middle')
    txtName.textContent = item.node.name || ''
    gTag.appendChild(txtName)

    if (valStr) {
      const txtVal = document.createElementNS('http://www.w3.org/2000/svg', 'text')
      txtVal.setAttribute('x', '0')
      txtVal.setAttribute('y', valY)
      txtVal.setAttribute('fill', valColor)
      txtVal.setAttribute('stroke', haloStroke)
      txtVal.setAttribute('stroke-width', '3')
      txtVal.setAttribute('paint-order', 'stroke')
      txtVal.setAttribute('font-size', String(valueSize))
      txtVal.setAttribute('font-weight', 'bold')
      txtVal.setAttribute('font-family', 'monospace')
      txtVal.setAttribute('text-anchor', 'middle')
      txtVal.textContent = valStr
      gTag.appendChild(txtVal)
    }

    hudGroup.appendChild(gTag)
  }

  const kpiGroup = document.createElementNS('http://www.w3.org/2000/svg', 'g')
  kpiGroup.setAttribute('id', 'scada-3d-kpi-cards')
  kpiNodes.value.forEach((kpi, idx) => {
    const kx = w / 2 - 190 - idx * 185
    const ky = -h / 2 + 28
    const gKpi = document.createElementNS('http://www.w3.org/2000/svg', 'g')
    gKpi.setAttribute('transform', `translate(${kx}, ${ky})`)
    const r = document.createElementNS('http://www.w3.org/2000/svg', 'rect')
    r.setAttribute('width', '172')
    r.setAttribute('height', '32')
    r.setAttribute('rx', '8')
    r.setAttribute('fill', th.tagBg)
    r.setAttribute('fill-opacity', String(th.tagOpacity))
    r.setAttribute('stroke', kpi.color || '#0284c7')
    r.setAttribute('stroke-width', '1.4')
    const t = document.createElementNS('http://www.w3.org/2000/svg', 'text')
    t.setAttribute('x', '86')
    t.setAttribute('y', '20')
    t.setAttribute('fill', th.tagText)
    t.setAttribute('font-size', '11.5')
    t.setAttribute('font-weight', 'bold')
    t.setAttribute('text-anchor', 'middle')
    t.textContent = `${kpi.name}: ${kpi.props?.activePower ?? 0}${kpi.props?.unit || ''}`
    gKpi.appendChild(r)
    gKpi.appendChild(t)
    kpiGroup.appendChild(gKpi)
  })

  svgEl.appendChild(hudGroup)
  svgEl.appendChild(kpiGroup)

  const interactivePayload = buildInteractiveSvgPayload({
    w,
    h,
    camera: exportCam,
    controls,
    theme: th,
    halfW,
    halfH,
    zones: zoneRectsForExport,
    edges: edgeCurvesForExport,
    spinningParts,
    labels: interactiveLabels,
    devicesGroup
  })
  const scriptTag = attachInteractive3DSvgBehavior(svgEl, underLayer, hudGroup, interactivePayload)

  const rawXml = new XMLSerializer().serializeToString(svgEl)
  const fullSvg = rawXml.replace(/<\/svg>\s*$/i, `\n${scriptTag}\n</svg>`)
  return `<?xml version="1.0" encoding="UTF-8" standalone="no"?>\n<!-- 由蒙科能碳 3D 数字孪生场景投影导出（在现代浏览器中直接打开支持鼠标拖拽 360° 三维旋转与缩放） -->\n${fullSvg}`
}

const download3DSvg = () => {
  const svgStr = build3DSvgString()
  if (!svgStr) return
  const blob = new Blob([svgStr], { type: 'image/svg+xml;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  const safeTitle = (props.canvasConfig?.title || '3D组态视角').replace(/[\\/:*?"<>|]/g, '_')
  link.href = url
  link.download = `${safeTitle}_可旋转3D.svg`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  setTimeout(() => URL.revokeObjectURL(url), 1500)
  ElMessage.success('已导出可 360° 拖拽旋转的 3D 矢量 .svg 文件（双击在浏览器打开即可拖拽旋转）！')
}

const export3DPng = () => {
  if (!renderer || !scene || !camera) return
  const th = getTheme()
  renderer.render(scene, camera)
  const w = renderer.domElement.width
  const h = renderer.domElement.height
  const off = document.createElement('canvas')
  off.width = w
  off.height = h
  const ctx = off.getContext('2d')

  // 1. 先绘制 3D 背景底色
  ctx.fillStyle = effective3DBgColor.value || th.skyBg
  ctx.fillRect(0, 0, w, h)

  const finishDrawAndDownload = () => {
    ctx.drawImage(renderer.domElement, 0, 0)

    const projVec = new THREE.Vector3()
    ctx.textAlign = 'center'
    ctx.textBaseline = 'middle'
    ctx.lineJoin = 'round'
    const haloColor = th.isDark ? 'rgba(11, 20, 38, 0.92)' : 'rgba(255, 255, 255, 0.94)'
    for (const item of labelTargets) {
      if (item.isZone) continue
      const worldPos = toWorld(item.node.x + item.node.width / 2, item.node.y + item.node.height / 2)
      projVec.set(worldPos.x, item.yHeight, worldPos.z + (item.zOffset || 0)).project(camera)
      if (projVec.z > 1) continue
      const sx = (projVec.x * 0.5 + 0.5) * w
      const sy = (-projVec.y * 0.5 + 0.5) * h
      const valStr = getNodeStatusValStr(item.node)
      const accent = item.node.props?.status === 'ALARM' ? '#ef4444' : item.node.color || '#0284c7'
      const valColor = get3DTagValColor(accent, th.isDark)
      const { nameSize, valueSize } = resolveNodeFontSizes(item.node, props.canvasConfig, '3d')
      const nPx = Math.max(9, Math.round(nameSize * 1.15))
      const vPx = Math.max(9, Math.round(valueSize * 1.15))
      const nameY = valStr ? sy - Math.max(7, Math.round((nPx + vPx) * 0.3)) : sy
      const valY = sy + Math.max(8, Math.round(vPx * 0.68))

      ctx.strokeStyle = haloColor
      ctx.lineWidth = 3.5
      ctx.font = `bold ${nPx}px "Microsoft YaHei", sans-serif`
      ctx.strokeText(item.node.name || '', sx, nameY)
      ctx.fillStyle = th.tagText
      ctx.fillText(item.node.name || '', sx, nameY)
      if (valStr) {
        ctx.font = `bold ${vPx}px "Microsoft YaHei", sans-serif`
        ctx.strokeText(valStr, sx, valY)
        ctx.fillStyle = valColor
        ctx.fillText(valStr, sx, valY)
      }
    }

    off.toBlob((blob) => {
      if (!blob) return
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      const safeTitle = (props.canvasConfig?.title || '3D组态图').replace(/[\\/:*?"<>|]/g, '_')
      link.href = url
      link.download = `${safeTitle}_3D.png`
      link.click()
      URL.revokeObjectURL(url)
      ElMessage.success('已导出 3D 高清截图 (.png)！')
    }, 'image/png')
  }

  // 2. 若开启了 3D 背景图叠加，则将上传图片按透明度与铺放模式叠加在 3D 背景色之上
  if (hasCustomBgImage.value && bg3dOverlayMode.value === 'backdrop' && props.canvasConfig?.bgImage) {
    const bgImg = new Image()
    bgImg.onload = () => {
      ctx.save()
      ctx.globalAlpha = Number(props.canvasConfig?.bgImageOpacity ?? 0.92)
      const fit = props.canvasConfig?.bgImageFit || 'fill'
      const iw = bgImg.naturalWidth || bgImg.width || w
      const ih = bgImg.naturalHeight || bgImg.height || h
      if (fit === 'contain' || fit === 'cover') {
        const scale = fit === 'contain' ? Math.min(w / iw, h / ih) : Math.max(w / iw, h / ih)
        const dw = iw * scale
        const dh = ih * scale
        ctx.drawImage(bgImg, (w - dw) / 2, (h - dh) / 2, dw, dh)
      } else {
        ctx.drawImage(bgImg, 0, 0, w, h)
      }
      ctx.restore()
      finishDrawAndDownload()
    }
    bgImg.onerror = () => finishDrawAndDownload()
    bgImg.src = props.canvasConfig.bgImage
    return
  }

  finishDrawAndDownload()
}

const buildGlbArrayBuffer = () =>
  new Promise((resolve, reject) => {
    if (!scene) return reject(new Error('3D 场景未初始化'))
    const exporter = new GLTFExporter()
    const exportRoot = new THREE.Group()
    exportRoot.name = props.canvasConfig?.title || 'Scada3DTwin'
    const copyClean = (src, target) => {
      for (const ch of src.children) {
        if (ch.isCSS2DObject) continue
        if (ch.isMesh || ch.isLine) {
          const cloned = ch.clone(false)
          if (ch.name) cloned.name = ch.name
          if (ch.userData && Object.keys(ch.userData).length > 0) {
            cloned.userData = { ...ch.userData }
          }
          target.add(cloned)
        } else if (ch.isGroup || ch.type === 'Object3D') {
          const sub = new THREE.Group()
          if (ch.name) sub.name = ch.name
          if (ch.userData && Object.keys(ch.userData).length > 0) {
            sub.userData = { ...ch.userData }
          }
          sub.position.copy(ch.position)
          sub.rotation.copy(ch.rotation)
          sub.scale.copy(ch.scale)
          copyClean(ch, sub)
          target.add(sub)
        }
      }
    }
    if (gridGroup) copyClean(gridGroup, exportRoot)
    if (zonesGroup) copyClean(zonesGroup, exportRoot)
    if (edgesGroup) copyClean(edgesGroup, exportRoot)
    if (devicesGroup) copyClean(devicesGroup, exportRoot)

    const tracks = []
    const times = [0, 0.5, 1.0, 1.5, 2.0]
    for (const sp of spinningParts) {
      if (!sp.mesh?.name) continue
      const axisVec =
        sp.axis === 'z'
          ? new THREE.Vector3(0, 0, -1)
          : sp.axis === 'x'
            ? new THREE.Vector3(1, 0, 0)
            : new THREE.Vector3(0, 1, 0)
      const vals = []
      const q = new THREE.Quaternion()
      for (let i = 0; i < times.length; i++) {
        q.setFromAxisAngle(axisVec, (i * Math.PI) / 2)
        vals.push(q.x, q.y, q.z, q.w)
      }
      tracks.push(new THREE.QuaternionKeyframeTrack(`${sp.mesh.name}.quaternion`, times, vals))
    }
    const animations = tracks.length > 0 ? [new THREE.AnimationClip('ScadaTwinMotion', 2.0, tracks)] : []

    exporter.parse(
      exportRoot,
      (result) => resolve(result),
      (err) => reject(err),
      { binary: true, animations }
    )
  })

const uint8ToBase64 = (bytes) => {
  let binary = ''
  const chunk = 0x8000
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk))
  }
  return btoa(binary)
}

const export3DGlb = async () => {
  try {
    const result = await buildGlbArrayBuffer()
    const blob = new Blob([result], { type: 'model/gltf-binary' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    const safeTitle = (props.canvasConfig?.title || '3D组态孪生模型').replace(/[\\/:*?"<>|]/g, '_')
    link.href = url
    link.download = `${safeTitle}.glb`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(url)
    ElMessage.success('已导出带设备运转动画的标准 3D 模型文件 (.glb)！')
  } catch (err) {
    ElMessage.error(`3D 模型导出失败: ${err?.message || err}`)
  }
}

const buildInteractive3DHtmlString = async () => {
  const buffer = await buildGlbArrayBuffer()
  const glbBase64 = uint8ToBase64(new Uint8Array(buffer))
  const isDarkStandalone = sceneTheme.value === 'cyber'
  const labels = labelTargets
    .filter((it) => !it.isZone)
    .map((it) => {
      const wp = toWorld(it.node.x + it.node.width / 2, it.node.y + it.node.height / 2)
      const valText = getNodeStatusValStr(it.node)
      const accent = it.node.props?.status === 'ALARM' ? '#ef4444' : it.node.color || '#0284c7'
      const { nameSize, valueSize } = resolveNodeFontSizes(it.node, props.canvasConfig, '3d')
      return {
        x: Number(wp.x.toFixed(2)),
        y: Number(it.yHeight.toFixed(2)),
        z: Number((wp.z + (it.zOffset || 0)).toFixed(2)),
        name: it.node.name,
        val: valText,
        accent,
        valColor: get3DTagValColor(accent, isDarkStandalone),
        nameFontSize: nameSize,
        valueFontSize: valueSize
      }
    })

  const edgePaths = edgeCurvesForExport.map((item) => ({
    points: item.curve.getPoints(16).map((v) => [Number(v.x.toFixed(2)), Number(v.y.toFixed(2)), Number(v.z.toFixed(2))]),
    color: item.color,
    width: Number(item.edge.width) || 3,
    animated: !!item.edge.animated,
    speed: item.edge.speed === 'fast' ? 0.55 : item.edge.speed === 'slow' ? 0.22 : 0.36,
    dir: item.edge.direction === 'reverse' ? -1 : 1
  }))

  const nodeInfos = props.nodes
    .filter((n) => !['zone_platform', 'text_label', 'header_banner', 'data_card'].includes(n.type))
    .map((n) => {
      const p = n.props || {}
      const metrics = []
      if (p.code) metrics.push({ k: '设备编码', v: p.code })
      if (p.activePower !== undefined) metrics.push({ k: '实时功率/流量', v: `${p.activePower} ${p.unit || 'kW'}` })
      if (p.dcPower !== undefined) metrics.push({ k: '直流输入功率', v: `${p.dcPower} kW` })
      if (p.efficiency !== undefined) metrics.push({ k: '转换效率', v: `${p.efficiency}%` })
      if (p.igbtTemp !== undefined) metrics.push({ k: 'IGBT 温度', v: `${p.igbtTemp}℃` })
      if (p.dailyEnergy !== undefined) metrics.push({ k: '日发电量', v: `${p.dailyEnergy} kWh` })
      if (p.ratedPower !== undefined) metrics.push({ k: '额定容量', v: `${p.ratedPower} ${p.unit || 'kW'}` })
      if (p.loadRate !== undefined) metrics.push({ k: '负载率', v: `${p.loadRate}%` })
      if (p.oilTemp !== undefined) metrics.push({ k: '油温/绕组温度', v: `${p.oilTemp}℃` })
      if (p.pcsTemp !== undefined) metrics.push({ k: 'PCS 腔温', v: `${p.pcsTemp}℃` })
      if (p.voltage) metrics.push({ k: '电压等级', v: p.voltage })
      if (p.current !== undefined) metrics.push({ k: '运行电流', v: `${p.current} A` })
      if (p.residualCurrent !== undefined) metrics.push({ k: '剩余漏电流', v: `${p.residualCurrent} mA` })
      if (p.truckPosition) metrics.push({ k: '手车位置', v: p.truckPosition === 'TEST' ? '试验位置' : '工作位置' })
      if (p.soc !== undefined) metrics.push({ k: '储能 SOC', v: `${p.soc}%` })
      if (p.level !== undefined) metrics.push({ k: '液位高度', v: `${p.level}%` })
      if (p.temperature !== undefined) metrics.push({ k: '实时温度', v: `${p.temperature}℃` })
      if (p.supplyTemp !== undefined) metrics.push({ k: '供/回水温', v: `${p.supplyTemp}℃ / ${p.returnTemp ?? '-'}℃` })
      if (p.smokeDensity !== undefined) metrics.push({ k: '烟雾浓度', v: `${p.smokeDensity} %obs/m` })
      if (p.onlinePoints !== undefined) metrics.push({ k: '在线点位', v: `${p.onlinePoints} 点 (${p.activeLoops ?? 8} 回路)` })
      if (p.soundDb !== undefined) metrics.push({ k: '报警声压', v: `${p.soundDb} dB` })
      if (p.activePorts !== undefined) metrics.push({ k: '网口在线', v: `${p.activePorts}/${p.portCount ?? 16} 口` })
      if (p.batteryPct !== undefined) metrics.push({ k: '备电电量', v: `${p.batteryPct}%` })
      if (p.pressure !== undefined) metrics.push({ k: '管网水压', v: `${p.pressure} MPa` })
      if (p.windSpeed !== undefined) metrics.push({ k: '实时风速', v: `${p.windSpeed} m/s` })
      if (p.irradiance !== undefined) metrics.push({ k: '太阳辐照度', v: `${p.irradiance} W/m²` })
      return {
        id: n.id,
        name: n.name,
        type: n.type,
        color: n.color || '#0284c7',
        statusLabel: p.status === 'ALARM' ? '告警' : p.status === 'STOPPED' ? '停运' : '运行中',
        metrics
      }
    })

  const kpis = kpiNodes.value.map((k) => ({
    name: k.name,
    val: `${k.props?.activePower ?? 0} ${k.props?.unit || ''}`,
    color: k.color || '#0284c7'
  }))

  const title = props.canvasConfig?.title || '蒙科能碳 3D 数字孪生场景'
  const escHtml = (s) => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')
  const payload = {
    title,
    theme: sceneTheme.value,
    themes: SCENE_THEMES,
    glbBase64,
    labels,
    edgePaths,
    nodeInfos,
    kpis,
    cameraPos: camera ? [Number(camera.position.x.toFixed(2)), Number(camera.position.y.toFixed(2)), Number(camera.position.z.toFixed(2))] : [0, 39, 54],
    targetPos: controls ? [Number(controls.target.x.toFixed(2)), Number(controls.target.y.toFixed(2)), Number(controls.target.z.toFixed(2))] : [0, 0.6, 1]
  }
  const safePayloadJson = JSON.stringify(payload).replace(/<\/script/gi, '<\\/script')
  const safeRuntimeJs = viewerRuntimeCode.replace(/<\/script/gi, '<\\/script')

  return `<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>${escHtml(title)} — 可交互 3D 数字孪生</title>
  <style>
    * { box-sizing: border-box; margin: 0; padding: 0; }
    html, body, #viewport { width: 100%; height: 100%; overflow: hidden; font-family: "Microsoft YaHei", "Segoe UI", sans-serif; }
    body.theme-daylight { background: #dce8f5; color: #0f172a; }
    body.theme-studio { background: #edf2f7; color: #0f172a; }
    body.theme-cyber { background: #0c172b; color: #f1f5f9; }
    #viewport canvas { display: block; outline: none; }
    #labels-layer { position: fixed; inset: 0; pointer-events: none; overflow: hidden; z-index: 4; }
    .node-tag {
      position: absolute; top: 0; left: 0;
      display: flex; flex-direction: column; align-items: center; gap: 1px;
      padding: 0; border-radius: 0; font-size: 11px; font-weight: 700; line-height: 1.25; white-space: nowrap;
      border: none; background: transparent; color: #0f172a; text-align: center;
      box-shadow: none;
      text-shadow: 0 1px 2px rgba(255,255,255,0.95), 0 0 6px rgba(255,255,255,0.9);
    }
    .theme-cyber .node-tag { background: transparent; color: #f1f5f9; box-shadow: none; text-shadow: 0 1px 3px rgba(2,6,23,0.96), 0 0 6px rgba(2,6,23,0.9); }
    .t-val { font-family: monospace; }
    .top-bar {
      position: fixed; top: 14px; left: 16px; right: 16px; z-index: 10;
      display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 10px;
      pointer-events: none;
    }
    .hud-card {
      pointer-events: auto; padding: 10px 14px; border-radius: 10px;
      background: rgba(255,255,255,0.9); border: 1px solid rgba(148,163,184,0.45);
      backdrop-filter: blur(8px); box-shadow: 0 6px 20px rgba(15,23,42,0.12);
    }
    .theme-cyber .hud-card { background: rgba(9,17,34,0.88); border-color: rgba(56,189,248,0.45); color: #e2e8f0; }
    .hud-title-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 8px; flex-wrap: wrap; }
    .hud-title { font-size: 13.5px; font-weight: 700; color: #0369a1; }
    .theme-cyber .hud-title { color: #38bdf8; }
    .btn-row { display: flex; gap: 6px; flex-wrap: wrap; }
    .btn {
      cursor: pointer; border: 1px solid #cbd5e1; background: #fff; color: #334155;
      border-radius: 5px; padding: 4px 10px; font-size: 12px; font-weight: 600; transition: all .15s;
    }
    .btn:hover { border-color: #0284c7; color: #0284c7; }
    .btn.active { background: #0284c7; border-color: #0284c7; color: #fff; }
    .theme-cyber .btn { background: #0f172a; border-color: #334155; color: #e2e8f0; }
    .theme-cyber .btn.active { background: #0284c7; border-color: #38bdf8; color: #fff; }
    .hud-tip { margin-top: 6px; font-size: 11px; color: #64748b; }
    .theme-cyber .hud-tip { color: #94a3b8; }
    #kpi-bar { pointer-events: auto; display: flex; flex-wrap: wrap; gap: 10px; }
    .kpi-pill {
      padding: 7px 14px; border-radius: 8px; border: 1.5px solid #0284c7;
      background: rgba(255,255,255,0.92); backdrop-filter: blur(8px);
      display: flex; align-items: center; gap: 8px; box-shadow: 0 4px 14px rgba(15,23,42,0.1);
    }
    .theme-cyber .kpi-pill { background: rgba(9,19,38,0.88); }
    .kpi-name { font-size: 12px; font-weight: 600; }
    .kpi-val { font-family: monospace; font-size: 14px; font-weight: 700; }
    #node-info-card {
      display: none; position: fixed; right: 16px; bottom: 16px; width: 270px; z-index: 12;
      padding: 12px 14px; border-radius: 10px; background: rgba(255,255,255,0.94);
      border: 1px solid #cbd5e1; box-shadow: 0 8px 24px rgba(15,23,42,0.18); backdrop-filter: blur(8px);
    }
    .theme-cyber #node-info-card { background: rgba(9,19,38,0.94); border-color: #334155; color: #f1f5f9; }
    .info-hdr { display: flex; justify-content: space-between; align-items: center; font-size: 14px; font-weight: 700; margin-bottom: 4px; }
    .info-hdr button { background: none; border: none; font-size: 18px; cursor: pointer; color: inherit; }
    .info-sub { font-size: 11.5px; color: #64748b; margin-bottom: 8px; }
    .theme-cyber .info-sub { color: #94a3b8; }
    .info-row { display: flex; justify-content: space-between; font-size: 12px; padding: 4px 0; border-top: 1px dashed rgba(148,163,184,0.35); }
  </style>
</head>
<body class="theme-${sceneTheme.value}">
  <div id="viewport"></div>
  <div id="labels-layer"></div>
  <div class="top-bar">
    <div class="hud-card">
      <div class="hud-title-row">
        <div class="hud-title">${escHtml(title)} (可交互 3D)</div>
        <div class="btn-row">
          <button class="btn theme-btn" data-theme="daylight">晴朗园区</button>
          <button class="btn theme-btn" data-theme="studio">浅灰工程</button>
          <button class="btn theme-btn" data-theme="cyber">深蓝夜视</button>
        </div>
      </div>
      <div class="btn-row">
        <button class="btn preset-btn" data-preset="iso">45° 立体全景</button>
        <button class="btn preset-btn" data-preset="top">顶视俯瞰</button>
        <button class="btn preset-btn" data-preset="front">低视角平视</button>
        <button class="btn" id="toggle-autorotate">自动巡航</button>
      </div>
      <div class="hud-tip">左键拖拽 360° 三维旋转 · 滚轮缩放 · 右键平移 · 点击 3D 设备查看运行参数</div>
    </div>
    <div id="kpi-bar"></div>
  </div>
  <div id="node-info-card"></div>
  <script>${safeRuntimeJs}<\/script>
  <script>window.initScadaStandalone3D(${safePayloadJson});<\/script>
</body>
</html>`
}

const exportInteractive3DHtml = async () => {
  try {
    const htmlDoc = await buildInteractive3DHtmlString()
    const blob = new Blob([htmlDoc], { type: 'text/html;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    const safeTitle = (props.canvasConfig?.title || '3D组态孪生场景').replace(/[\\/:*?"<>|]/g, '_')
    link.href = url
    link.download = `${safeTitle}_3D可旋转场景.html`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    setTimeout(() => URL.revokeObjectURL(url), 1500)
    ElMessage.success('已导出纯离线可 360° 三维旋转的 3D 网页 (.html)！双击即可在浏览器拖拽旋转查看')
  } catch (err) {
    ElMessage.error(`可交互 3D 网页导出失败: ${err?.message || err}`)
  }
}

const refreshInteractivePreview = async () => {
  try {
    if (previewKind.value === 'svg') {
      const svgStr = build3DSvgString()
      const svgBody = svgStr.replace(/<\?xml[\s\S]*?\?>/i, '')
      previewSrcdoc.value = `<!DOCTYPE html><html><head><meta charset="UTF-8"><style>html,body{margin:0;width:100%;height:100%;overflow:hidden;background:${getTheme().skyBg};display:flex;align-items:center;justify-content:center}svg{width:100%;height:100%;display:block;touch-action:none}</style></head><body>${svgBody}</body></html>`
    } else {
      previewSrcdoc.value = await buildInteractive3DHtmlString()
    }
  } catch (err) {
    ElMessage.error(`预览生成失败: ${err?.message || err}`)
  }
}

const openInteractivePreview = async (kind = 'svg') => {
  previewKind.value = kind
  previewSrcdoc.value = ''
  previewDialogVisible.value = true
  await refreshInteractivePreview()
}

defineExpose({
  build3DSvgString,
  download3DSvg,
  export3DPng,
  export3DGlb,
  exportInteractive3DHtml,
  openInteractivePreview
})

const getSceneStructureSignature = () => {
  const nSig = props.nodes
    .map((n) => {
      const p = n.props || {}
      return [
        n.id,
        n.type,
        n.x,
        n.y,
        n.width,
        n.height,
        n.rotation,
        n.color,
        n.hidden ? 1 : 0,
        p.status,
        p.voltage,
        p.cabinets,
        p.clusters,
        p.modules,
        p.truckPosition,
        p.springCharged,
        p.orientation,
        p.lineWidth,
        p.dashStyle,
        p.length3d,
        p.width3d,
        p.height3d,
        p.elevation3d,
        p.showSymbolCode ?? '',
        p.symbolCode ?? '',
        p.chargeMode,
        p.soc !== undefined ? Math.round(Number(p.soc)) : '',
        p.level !== undefined ? Math.round(Number(p.level)) : ''
      ].join('|')
    })
    .join(';')
  const eSig = props.edges
    .map((e) =>
      [
        e.id,
        e.source,
        e.sourcePort,
        e.target,
        e.targetPort,
        e.lineType,
        e.orthoDir,
        e.bendOffset,
        e.curveTension,
        e.flowSymbol,
        e.color,
        e.width,
        e.animated ? 1 : 0,
        e.direction,
        e.speed,
        e.medium
      ].join('|')
    )
    .join(';')
  const cfgSig = props.canvasConfig?.showPrimarySymbolCode ? 1 : 0
  return `${cfgSig}||${nSig}||${eSig}`
}

watch(getSceneStructureSignature, () => {
  if (!devicesGroup) return
  if (props.active) {
    rebuildSceneFromCanvas()
  } else {
    needsRebuild = true
  }
})

watch(
  () => props.selectedId,
  () => {
    if (props.active) updateSelectionVisuals()
  }
)

watch(
  () => props.selectedPackKey,
  () => {
    if (props.active) updatePackHighlightVisuals()
  }
)

watch(
  () => props.nodes.map((n) => `${n.id}:${isNodeDoorOpen(n) ? 1 : 0}`).join('|'),
  () => {
    if (props.active) updateDoorTargets()
    else needsRebuild = true
  }
)

watch(
  () =>
    props.nodes
      .map(
        (n) =>
          `${n.id}:${n.name}:${n.color}:${n.props?.nameFontSize3d ?? ''}:${n.props?.valueFontSize3d ?? ''}:${n.props?.fontSize3d ?? ''}:${getNodeStatusValStr(n)}`
      )
      .join('|'),
  () => {
    if (props.active && !needsRebuild) updateDynamicNodeReadouts()
  }
)

watch(
  () => [props.canvasConfig?.nameFontSize3d, props.canvasConfig?.valueFontSize3d],
  () => {
    if (props.active && !needsRebuild) updateDynamicNodeReadouts()
  }
)

watch(
  () => props.active,
  async (val) => {
    if (val) {
      await nextTick()
      resizeRendererFn?.()
      if (needsRebuild) {
        rebuildSceneFromCanvas()
      } else {
        updateSelectionVisuals()
        updatePackHighlightVisuals()
        updateDoorTargets()
        updateDynamicNodeReadouts()
      }
      startAnimLoop()
    } else {
      stopAnimLoop()
    }
  }
)

watch(
  () => [props.canvasConfig?.width, props.canvasConfig?.height],
  () => {
    if (!props.active) {
      needsRebuild = true
      return
    }
    buildFloorGrid()
    rebuildSceneFromCanvas()
  }
)

watch(sceneTheme, () => {
  setupLightingAndTheme()
  buildFloorGrid()
  if (props.active) rebuildSceneFromCanvas()
  else needsRebuild = true
})

watch(
  () => props.canvasConfig?.theme,
  (t) => {
    sceneTheme.value = t === 'dark' ? 'cyber' : 'studio'
  }
)

watch(
  () => [props.canvasConfig?.bgColor, props.canvasConfig?.bgPreset],
  () => {
    preferCanvasBgColor.value = true
    setupLightingAndTheme()
    buildFloorGrid()
  }
)

watch(
  () => [
    props.canvasConfig?.bgImage,
    props.canvasConfig?.bgImageOpacity,
    props.canvasConfig?.bgImageFit,
    props.canvasConfig?.showGrid,
    bg3dOverlayMode.value
  ],
  () => {
    setupLightingAndTheme()
    buildFloorGrid()
  }
)

onMounted(() => {
  initThree()
})

onBeforeUnmount(() => {
  stopAnimLoop()
  if (resizeObserver) resizeObserver.disconnect()
  if (renderer?.domElement) {
    renderer.domElement.removeEventListener('pointerdown', onCanvasPointerDown)
    renderer.domElement.removeEventListener('pointerup', onCanvasPointerUp)
    renderer.domElement.removeEventListener('dblclick', onCanvasDblClick)
  }
  deviceSelectionMap.clear()
  edgeVisualMap.clear()
  packVisualMap.clear()
  clearGroup(lightsGroup)
  clearGroup(gridGroup)
  clearGroup(zonesGroup)
  clearGroup(edgesGroup)
  clearGroup(devicesGroup)
  envRenderTarget?.dispose()
  controls?.dispose()
  renderer?.dispose()
  if (labelRenderer?.domElement?.parentNode) {
    labelRenderer.domElement.parentNode.removeChild(labelRenderer.domElement)
  }
})
</script>

<style scoped>
.scada-3d-wrapper {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
  background: #f8fafc;
}
.scada-3d-wrapper.theme-daylight {
  background: #dce8f5;
}
.scada-3d-wrapper.theme-studio {
  background: #f8fafc;
}
.scada-3d-wrapper.theme-cyber {
  background: #0c172b;
}
.scada-3d-bg-image-overlay {
  position: absolute;
  inset: 0;
  z-index: 0;
  pointer-events: none;
  transition: opacity 0.18s ease;
}
.scada-3d-canvas {
  width: 100%;
  height: 100%;
  position: relative;
  z-index: 1;
}
.scada-3d-top-overlay {
  position: absolute;
  top: 12px;
  left: 14px;
  right: 14px;
  z-index: 10;
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 10px;
  pointer-events: none;
}
.scada-3d-hud {
  pointer-events: auto;
  background: rgba(255, 255, 255, 0.88);
  border: 1px solid rgba(148, 163, 184, 0.45);
  border-radius: 10px;
  padding: 10px 14px;
  backdrop-filter: blur(8px);
  color: #1e293b;
  box-shadow: 0 6px 20px rgba(15, 23, 42, 0.1);
}
.theme-cyber .scada-3d-hud {
  background: rgba(9, 17, 34, 0.86);
  border-color: rgba(56, 189, 248, 0.45);
  color: #e2e8f0;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.45);
}
.hud-header-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}
.hud-title {
  font-size: 13px;
  font-weight: 700;
  color: #0369a1;
}
.theme-cyber .hud-title {
  color: #38bdf8;
}
.hud-btns {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
.hud-tip {
  margin-top: 7px;
  font-size: 11px;
  color: #64748b;
}
.theme-cyber .hud-tip {
  color: #94a3b8;
}
.scada-3d-kpi-bar {
  pointer-events: auto;
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.kpi-pill {
  background: rgba(255, 255, 255, 0.9);
  border: 1.5px solid #0284c7;
  border-radius: 8px;
  padding: 7px 14px;
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  backdrop-filter: blur(8px);
  box-shadow: 0 4px 14px rgba(15, 23, 42, 0.1);
}
.theme-cyber .kpi-pill {
  background: rgba(9, 19, 38, 0.88);
}
.kpi-name {
  color: #334155;
  font-size: 12px;
  font-weight: 600;
}
.theme-cyber .kpi-name {
  color: #cbd5e1;
}
.kpi-val {
  font-family: monospace;
  font-size: 14px;
  font-weight: 700;
}
.preview-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}
.export-preview-iframe {
  width: 100%;
  height: 70vh;
  border: 1px solid #cbd5e1;
  border-radius: 8px;
  display: block;
}

@media (max-width: 768px) {
  .scada-3d-top-overlay {
    top: 8px;
    left: 8px;
    right: 8px;
    gap: 6px;
  }
  .scada-3d-hud {
    width: 100%;
    padding: 8px 10px;
  }
  .hud-header-row {
    margin-bottom: 0;
  }
  .hud-collapsible-body {
    margin-top: 8px;
  }
  .hud-tip {
    display: none;
  }
  .scada-3d-kpi-bar {
    width: 100%;
    flex-wrap: nowrap;
    overflow-x: auto;
    scrollbar-width: none;
    gap: 6px;
    -webkit-overflow-scrolling: touch;
  }
  .scada-3d-kpi-bar::-webkit-scrollbar {
    display: none;
  }
  .kpi-pill {
    flex-shrink: 0;
    padding: 5px 10px;
  }
  .preview-toolbar {
    flex-wrap: wrap;
    gap: 8px;
  }
}
</style>

<style>
.scada-3d-node-tag {
  background: transparent;
  border: none;
  border-radius: 0;
  padding: 0;
  color: #0f172a;
  font-size: 11px;
  font-weight: 700;
  line-height: 1.25;
  white-space: nowrap;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 1px;
  text-align: center;
  box-shadow: none;
  text-shadow: 0 1px 2px rgba(255, 255, 255, 0.95), 0 0 6px rgba(255, 255, 255, 0.9);
}
.theme-cyber .scada-3d-node-tag {
  background: transparent;
  color: #f1f5f9;
  box-shadow: none;
  text-shadow: 0 1px 3px rgba(2, 6, 23, 0.96), 0 0 6px rgba(2, 6, 23, 0.9);
}
.scada-3d-node-tag .tag-name,
.scada-3d-node-tag .tag-val {
  line-height: 1.25;
}
.scada-3d-node-tag .tag-val {
  font-family: monospace;
  font-weight: 700;
}
.scada-3d-zone-tag {
  background: rgba(255, 255, 255, 0.86);
  border: 1px dashed #0284c7;
  border-radius: 6px;
  padding: 2px 8px;
  color: #0369a1;
  font-size: 11px;
  font-weight: 700;
  white-space: nowrap;
}
.theme-cyber .scada-3d-zone-tag {
  background: rgba(15, 23, 42, 0.82);
  color: #bae6fd;
}
</style>
