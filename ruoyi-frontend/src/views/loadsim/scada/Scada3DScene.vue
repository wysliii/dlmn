<template>
  <div class="scada-3d-wrapper" :class="`theme-${sceneTheme}`">
    <div ref="containerRef" class="scada-3d-canvas"></div>

    <!-- 顶部弹性叠加栏：控制浮窗与 KPI 指标自动换行防重叠 -->
    <div class="scada-3d-top-overlay">
      <div class="scada-3d-hud">
        <div class="hud-header-row">
          <div class="hud-title">3D 数字孪生场景控制</div>
          <el-radio-group v-model="sceneTheme" size="small" class="theme-switcher">
            <el-radio-button value="studio">洁净白底</el-radio-button>
            <el-radio-button value="daylight">晴朗园区</el-radio-button>
            <el-radio-button value="cyber">深蓝夜视</el-radio-button>
          </el-radio-group>
        </div>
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
        <div class="hud-btns" style="margin-top: 6px">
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
import { inferEdgeMedium, hasCabinetDoor, isPrimary2DSymbol, isPrimary2DSwitch } from './scadaSymbols.js'

const sanitizeId = (val) => String(val || 'x').replace(/[^a-zA-Z0-9_]/g, '_')

const props = defineProps({
  nodes: { type: Array, default: () => [] },
  edges: { type: Array, default: () => [] },
  canvasConfig: { type: Object, required: true },
  selectedId: { type: String, default: null },
  selectedPackKey: { type: String, default: null },
  active: { type: Boolean, default: true }
})

const emit = defineEmits(['select-node', 'toggle-switch', 'toggle-door', 'toggle-all-doors', 'inspect-pack'])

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
const previewDialogVisible = ref(false)
const previewKind = ref('svg')
const previewSrcdoc = ref('')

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
    case 'building_load': {
      const w = Math.min(Math.max(5.6, nw * 0.78), 6.8)
      const d = Math.min(Math.max(3.9, nd * 0.68), 4.8)
      return { w, d, h: 3.9, plinth: [w + 0.58, d + 0.58], ext: [w * 0.48, d * 0.42], portY: 0.65 }
    }
    default:
      if (isPrimary2DSymbol(node?.type)) {
        if (node.type === 'sym_split_reactor') {
          return { w: 1.95, d: 0.42, h: 1.85, plinth: [2.45, 1.55], ext: [0.95, 0.56], portY: 0.72 }
        }
        return { w: 1.65, d: 0.36, h: 1.85, plinth: [2.15, 1.45], ext: [0.82, 0.52], portY: 0.72 }
      }
      return null
  }
}

const getPortWorldPos = (node, portId) => {
  let rx = 0.5
  let ry = 0.5
  if (portId === 'top') { rx = 0.5; ry = 0 }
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
  const edgePt = toWorld(node.x + rx * node.width, node.y + ry * node.height)
  const centerPt = toWorld(node.x + node.width / 2, node.y + node.height / 2)

  // 将管线端点从 2D 图元外留白边界精确贴合收拢到 3D 设备实际外壳/法兰处，避免悬空“差一截”
  if (node.type === 'busbar') {
    const zSign = ry < 0.5 ? -1 : ry > 0.5 ? 1 : 0
    return { x: edgePt.x, z: centerPt.z + zSign * 0.2, y: 0.88 }
  }
  if (node.type === 'busbar_v') {
    const xSign = rx < 0.5 ? -1 : rx > 0.5 ? 1 : 0
    return { x: centerPt.x + xSign * 0.2, z: edgePt.z, y: 0.88 }
  }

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
    rccb: [1.62, 0.88],
    vcb_breaker: [1.92, 1.68],
    hv_switchgear: [nw * 0.41, 1.05],
    string_inverter: [0.86, 0.35],
    dc_ac_inverter: [0.82, 0.48],
    building_load: [Math.min(nw * 0.39, 3.45), Math.min(nd * 0.25, 2.2)],
    grid_source: [0.98, 0.65],
    smart_meter: [1.08, 0.72],
    sensor_node: [0.22, 0.22]
  }
  const [hx, hz] = spec?.ext || extentsMap[node.type] || [Math.min(nw * 0.34, 1.65), Math.min(nd * 0.27, 1.2)]
  const u = (rx - 0.5) * 2
  const v = (ry - 0.5) * 2
  return {
    x: centerPt.x + u * hx,
    z: centerPt.z + v * hz,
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
  scene.background = new THREE.Color(th.skyBg)
  scene.fog = new THREE.FogExp2(th.fogColor, th.fogDensity)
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

  // 主园区混凝土硬化台地（带倒角路缘框，接收真实软阴影）
  const groundW = cw + 12
  const groundD = ch + 12
  const slab = new THREE.Mesh(
    new THREE.BoxGeometry(groundW, 0.5, groundD),
    makeMat(th.groundColor, { metalness: 0.08, roughness: 0.88 })
  )
  slab.position.y = -0.26
  slab.receiveShadow = true
  gridGroup.add(slab)

  // 内圈浅色环氧/混凝土作业平台
  const apron = new THREE.Mesh(
    new THREE.BoxGeometry(cw + 4, 0.06, ch + 4),
    makeMat(th.apronColor, { metalness: 0.06, roughness: 0.82 })
  )
  apron.position.y = 0.01
  apron.receiveShadow = true
  gridGroup.add(apron)

  // 四周混凝土路缘石边界
  const borderEdges = new THREE.LineSegments(
    new THREE.EdgesGeometry(new THREE.BoxGeometry(cw + 4.1, 0.1, ch + 4.1)),
    new THREE.LineBasicMaterial({ color: th.curbColor, transparent: true, opacity: 0.75 })
  )
  borderEdges.position.y = 0.03
  gridGroup.add(borderEdges)

  // 柔和低透明度建筑轴线网格（不喧宾夺主）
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
    rccb: [4.05, 2.25],
    vcb_breaker: [4.35, 3.65],
    string_inverter: [2.35, 1.45],
    dc_ac_inverter: [2.2, 1.6],
    grid_source: [2.95, 2.45],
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
    'dc_ac_inverter',
    'grid_source',
    'smart_meter',
    'sensor_node'
  ])
  const cap = compactPlinthTable[node?.type]
  if (!cap) return [nw * 0.88, nd * 0.84]
  if (fixedTypes.has(node?.type)) return cap
  return [Math.min(nw * 0.88, cap[0]), Math.min(nd * 0.84, cap[1])]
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
  if (!['busbar', 'busbar_v', 'text_label', 'header_banner', 'data_card'].includes(node.type)) {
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
    const isAlarm = node.props?.status === 'ALARM'
    const bodyMat = makeMat(0xf8fafc, { metalness: 0.08, roughness: 0.34 })
    const stepMat = makeMat(0xe2e8f0, { metalness: 0.12, roughness: 0.38 })
    const railMat = makeMat(0x94a3b8, { metalness: 0.72, roughness: 0.28 })
    const darkPostMat = makeMat(0x334155, { metalness: 0.55, roughness: 0.4 })
    const clipMat = makeMat(0xfacc15, { roughness: 0.35 })
    const boreMat = makeMat(0x0f172a, { roughness: 0.8 })
    const screwMat = makeMat(0xcbd5e1, { metalness: 0.82, roughness: 0.24 })
    const slotMat = makeMat(0x334155, { metalness: 0.4, roughness: 0.5 })
    const leverMat = makeMat(0x1e293b, { metalness: 0.22, roughness: 0.42 })
    const indColor = isAlarm ? 0xf59e0b : isRunning ? 0xdc2626 : 0x16a34a

    // 后端 35mm 镀锌 DIN 导轨与立柱支架
    for (const px of [-1.48, 1.48]) {
      addBox(g, 0.16, 1.48, 0.18, darkPostMat, px, baseTop + 0.74, -0.68)
      addBox(g, 0.34, 0.07, 0.34, railMat, px, baseTop + 0.035, -0.68)
    }
    addBox(g, 3.55, 0.42, 0.06, railMat, 0, baseTop + 1.42, -0.60)
    addBox(g, 3.55, 0.12, 0.12, railMat, 0, baseTop + 1.62, -0.56)
    addBox(g, 3.55, 0.12, 0.12, railMat, 0, baseTop + 1.22, -0.56)

    // 4P 绝缘壳体后脊背 + 顶部两个黄色导轨锁定卡扣
    addBox(g, 3.20, 2.66, 0.76, bodyMat, 0, baseTop + 1.41, -0.18)
    for (const cx of [-0.80, 0.80]) {
      addBox(g, 0.22, 0.24, 0.18, clipMat, cx, baseTop + 2.82, -0.46)
      addBox(g, 0.26, 0.08, 0.28, clipMat, cx, baseTop + 2.91, -0.39)
    }

    // 上下 4 极独立分格接线端子台（带物理分极缝、深孔腔、十字螺钉、顶孔与 N 极蓝标）
    const poleXs = [-1.20, -0.40, 0.40, 1.20]
    for (let i = 0; i < 4; i++) {
      const px = poleXs[i]
      // 上接线台 & 下接线台（每极宽 0.76，保留 0.04 物理极间缝隙）
      addBox(g, 0.76, 0.64, 0.82, stepMat, px, baseTop + 2.41, 0.02)
      addBox(g, 0.76, 0.64, 0.82, stepMat, px, baseTop + 0.40, 0.02)
      // 顶部圆进线孔
      addCyl(g, 0.17, 0.17, 0.04, 12, boreMat, px, baseTop + 2.74, 0.04, 0, 0, 0, false)

      for (const ty of [baseTop + 2.40, baseTop + 0.40]) {
        // 前向深孔压线腔 + 金属十字螺钉头
        addCyl(g, 0.20, 0.20, 0.05, 14, boreMat, px, ty, 0.415, Math.PI / 2, 0, 0, false)
        addCyl(g, 0.12, 0.12, 0.06, 12, screwMat, px, ty, 0.425, Math.PI / 2, 0, 0, false)
        addBox(g, 0.15, 0.028, 0.02, slotMat, px, ty, 0.455, false, false)
        addBox(g, 0.028, 0.15, 0.02, slotMat, px, ty, 0.455, false, false)
      }
    }
    // 最左侧 N 零线蓝色标识
    addLabelDecal(
      g,
      0.16,
      0.16,
      0xe2e8f0,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#e2e8f0'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#1d4ed8'
        ctx.font = 'bold 160px sans-serif'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText('N', cw / 2, ch / 2 + 8)
      },
      -1.46,
      baseTop + 2.60,
      0.434
    )
    addLabelDecal(
      g,
      0.16,
      0.16,
      0xe2e8f0,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#e2e8f0'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#1d4ed8'
        ctx.font = 'bold 160px sans-serif'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText('N', cw / 2, ch / 2 + 8)
      },
      -1.46,
      baseTop + 0.20,
      0.434
    )

    // 前凸式机构主体面板 + 顶部斜檐 + 横纵极间分界沟槽
    addBox(g, 3.20, 1.38, 0.56, bodyMat, 0, baseTop + 1.40, 0.36)
    addBox(g, 3.20, 0.14, 0.44, stepMat, 0, baseTop + 2.04, 0.32)
    addBox(g, 3.22, 0.035, 0.03, slotMat, 0, baseTop + 1.36, 0.64, false, false)
    for (const sx of [-0.80, 0, 0.80]) {
      addBox(g, 0.025, 1.36, 0.02, stepMat, sx, baseTop + 1.40, 0.64, false, false)
    }

    // 施耐德风格绿色品牌条与 Acti9 iID 清晰丝印铭牌
    addLabelDecal(
      g,
      2.36,
      0.42,
      0xf8fafc,
      (ctx, cw, ch) => {
        ctx.fillStyle = '#f8fafc'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#0f172a'
        ctx.font = 'bold 20px sans-serif'
        ctx.fillText('Acti9', 6, 24)
        ctx.fillStyle = '#334155'
        ctx.font = 'bold 17px sans-serif'
        ctx.fillText('iID  4P', 6, 48)
        ctx.fillStyle = '#16a34a'
        ctx.fillRect(92, 10, cw - 102, 10)
        ctx.font = 'bold 16px sans-serif'
        ctx.fillText(`RCCB  IΔn ${node.props?.tripThreshold ?? 30}mA`, 92, 46)
      },
      0.34,
      baseTop + 1.76,
      0.648
    )

    // 白色立体 T 测试按钮（带凹槽底座与 T 字丝印）
    addBox(g, 0.48, 0.26, 0.05, stepMat, -1.20, baseTop + 1.58, 0.64)
    addBox(g, 0.38, 0.18, 0.12, bodyMat, -1.20, baseTop + 1.58, 0.68)
    addBox(g, 0.12, 0.025, 0.02, slotMat, -1.20, baseTop + 1.61, 0.745, false, false)
    addBox(g, 0.028, 0.09, 0.02, slotMat, -1.20, baseTop + 1.57, 0.745, false, false)

    // 左下角圆弧形操动机构凹槽 + 旋转滚筒 + 斜面状态窗丝印 + 圆手柄
    addBox(g, 0.58, 0.58, 0.10, boreMat, -1.20, baseTop + 0.96, 0.61)
    addCyl(g, 0.26, 0.26, 0.48, 16, bodyMat, -1.20, baseTop + 0.96, 0.58, 0, 0, Math.PI / 2)
    const flagDecal = addLabelDecal(
      g,
      0.40,
      0.16,
      indColor,
      (ctx, cw, ch) => {
        ctx.fillStyle = isAlarm ? '#f59e0b' : isRunning ? '#dc2626' : '#16a34a'
        ctx.fillRect(0, 0, cw, ch)
        ctx.fillStyle = '#ffffff'
        ctx.font = 'bold 54px sans-serif'
        ctx.textAlign = 'center'
        ctx.textBaseline = 'middle'
        ctx.fillText(isAlarm ? 'TRIP' : isRunning ? 'I.ON' : 'O.OFF', cw / 2, ch / 2 + 2)
      },
      -1.20,
      baseTop + 1.18,
      0.775
    )
    flagDecal.rotation.x = -0.58

    const togglePivot = new THREE.Group()
    togglePivot.position.set(-1.20, baseTop + 0.96, 0.60)
    togglePivot.rotation.x = isAlarm ? 0 : isRunning ? -0.58 : 0.58
    addBox(togglePivot, 0.42, 0.11, 0.26, leverMat, 0, 0, 0.13)
    addCyl(togglePivot, 0.095, 0.095, 0.56, 12, leverMat, 0, 0, 0.29, 0, 0, Math.PI / 2)
    g.add(togglePivot)

    addFloatingLabel(g, node, baseTop + 3.45)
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

  // ==================== 14. 水平/垂直绝缘母线排（带支撑瓷瓶支柱） ====================
  else if (node.type === 'busbar' || node.type === 'busbar_v') {
    const isH = node.type === 'busbar'
    const bw = isH ? nw : 0.46
    const bd = isH ? 0.46 : nd
    const barMat = makeMat(0x334155, { metalness: 0.55, roughness: 0.35 })
    const liveMat = makeMat(accentColor, { emissive: accentColor, emissiveIntensity: 0.85, metalness: 0.5 })
    const insMat = makeMat(0xd97706, { metalness: 0.3, roughness: 0.35 })

    // 支撑支柱绝缘子
    const span = isH ? nw : nd
    const postCount = Math.max(2, Math.round(span / 6))
    for (let i = 0; i < postCount; i++) {
      const offset = -span * 0.4 + (span * 0.8 * i) / (postCount - 1)
      addCyl(g, 0.1, 0.14, 0.72, 10, insMat, isH ? offset : 0, 0.36, isH ? 0 : offset)
    }
    addBox(g, bw, 0.34, bd, barMat, 0, 0.88, 0)
    addBox(g, isH ? bw - 0.1 : 0.22, 0.1, isH ? 0.22 : bd - 0.1, liveMat, 0, 1.07, 0)
    addFloatingLabel(g, node, 1.65)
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

    // 4个独立塔腿混凝土基础 + 斜拉塔身角钢
    for (const sx of [-1, 1]) {
      for (const sz of [-1, 1]) {
        addBox(g, 0.32, 0.24, 0.32, concreteMat, sx * 0.64, baseTop + 0.12, sz * 0.64)
        const leg = addCyl(g, 0.055, 0.095, 3.85, 8, steelMat, sx * 0.42, baseTop + 2.05, sz * 0.42)
        leg.rotation.z = sx * 0.13
        leg.rotation.x = -sz * 0.13
      }
    }

    // 两道水平钢横圈与交叉斜撑，构成真实桁架轮廓
    for (const ty of [1.2, 2.2, 3.15]) {
      const hw = ty === 1.2 ? 0.92 : ty === 2.2 ? 0.68 : 0.46
      addBox(g, hw, 0.07, hw, steelMat, 0, baseTop + ty, 0)
    }

    // 上下双层输电横担 + 3相悬挂瓷瓶绝缘子串
    for (const armCfg of [
      { y: 2.55, w: 2.5, xs: [-1.05, 1.05] },
      { y: 3.45, w: 1.9, xs: [-0.82, 0.82] }
    ]) {
      addBox(g, armCfg.w, 0.11, 0.14, steelMat, 0, baseTop + armCfg.y, 0)
      for (const ix of armCfg.xs) {
        for (let k = 0; k < 3; k++) {
          addCyl(g, 0.09, 0.09, 0.06, 10, insMat, ix, baseTop + armCfg.y - 0.12 - k * 0.1, 0)
        }
      }
    }
    // 塔顶避雷线针 + 状态带电标
    addCyl(g, 0.02, 0.06, 0.68, 8, steelMat, 0, baseTop + 4.18, 0)
    addCyl(g, 0.14, 0.14, 0.12, 10, makeMat(0x38bdf8, { emissive: 0x38bdf8, emissiveIntensity: 0.95 }), 0, baseTop + 3.85, 0)
    addFloatingLabel(g, node, baseTop + 4.8)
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

  // ==================== 18A. 组串式光伏并网逆变器 (String Inverter) ====================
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

    // 地面壁挂支架立柱与横梁
    for (const sx of [-0.62, 0.62]) {
      addBox(g, 0.08, 2.15, 0.1, darkMat, sx, baseTop + 1.075, -0.26)
      addBox(g, 0.22, 0.06, 0.28, darkMat, sx, baseTop + 0.03, -0.22)
    }
    addBox(g, 1.38, 0.08, 0.08, darkMat, 0, baseTop + 0.72, -0.24)
    addBox(g, 1.38, 0.08, 0.08, darkMat, 0, baseTop + 2.05, -0.24)

    // 背部铝合金散热翅片组
    addFinBank(g, 14, 0.035, 1.84, 0.14, 1.46, 'x', heatsinkMat, 0, baseTop + 1.35, -0.2)

    // 珍珠白压铸主体外壳与暗色中框
    addBox(g, 1.6, 1.98, 0.28, darkMat, 0, baseTop + 1.35, -0.02)
    addBox(g, 1.64, 2.0, 0.24, shellMat, 0, baseTop + 1.35, 0.04)
    addBox(g, 1.66, 0.06, 0.22, rimMat, 0, baseTop + 2.34, 0.04)

    // 正面 12 颗外圈紧固螺钉
    for (const sx of [-0.56, 0, 0.56]) {
      addCyl(g, 0.022, 0.022, 0.02, 10, screwMat, sx, baseTop + 2.28, 0.165, Math.PI / 2, 0, 0)
      addCyl(g, 0.022, 0.022, 0.02, 10, screwMat, sx, baseTop + 0.42, 0.165, Math.PI / 2, 0, 0)
    }
    for (const sy of [0.68, 1.15, 1.62, 2.08]) {
      addCyl(g, 0.022, 0.022, 0.02, 10, screwMat, -0.74, baseTop + sy, 0.165, Math.PI / 2, 0, 0)
      addCyl(g, 0.022, 0.022, 0.02, 10, screwMat, 0.74, baseTop + sy, 0.165, Math.PI / 2, 0, 0)
    }

    // 两侧不锈钢 U 型拉手
    for (const side of [-1, 1]) {
      const hx = side * 0.91
      addCyl(g, 0.022, 0.022, 0.34, 10, chromeMat, hx, baseTop + 1.48, 0.04)
      addCyl(g, 0.018, 0.018, 0.11, 8, chromeMat, side * 0.85, baseTop + 1.63, 0.04, 0, 0, Math.PI / 2)
      addCyl(g, 0.018, 0.018, 0.11, 8, chromeMat, side * 0.85, baseTop + 1.33, 0.04, 0, 0, Math.PI / 2)
    }

    // 左侧下部直流隔离开关旋钮
    addBox(g, 0.1, 0.18, 0.14, darkMat, -0.86, baseTop + 0.82, 0.02)
    addCyl(g, 0.06, 0.06, 0.06, 12, glandMat, -0.92, baseTop + 0.82, 0.02, 0, 0, Math.PI / 2)

    // 中央深灰跑道形 HMI 面板骨架 + 贴图
    addBox(g, 0.44, 0.32, 0.04, darkMat, 0, baseTop + 1.48, 0.175)
    addCyl(g, 0.16, 0.16, 0.04, 18, darkMat, -0.22, baseTop + 1.48, 0.175, Math.PI / 2, 0, 0)
    addCyl(g, 0.16, 0.16, 0.04, 18, darkMat, 0.22, baseTop + 1.48, 0.175, Math.PI / 2, 0, 0)
    addLabelDecal(g, 0.72, 0.3, 0x334155, (ctx, cw, ch) => {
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
    }, 0, baseTop + 1.48, 0.205)

    // 底部 MC4 PV 直流插头 / COM 通信座 / AC 防水格兰头
    for (const px of [-0.54, -0.45, -0.36]) {
      addCyl(g, 0.026, 0.022, 0.14, 10, glandMat, px, baseTop + 0.28, 0.04)
    }
    addCyl(g, 0.048, 0.044, 0.22, 12, glandMat, -0.22, baseTop + 0.24, 0.05)
    addBox(g, 0.22, 0.16, 0.12, darkMat, 0.0, baseTop + 0.27, 0.04)
    addCyl(g, 0.042, 0.046, 0.28, 12, glandMat, 0.24, baseTop + 0.21, 0.05)
    for (const gx of [0.43, 0.61]) {
      addCyl(g, 0.062, 0.062, 0.36, 14, glandMat, gx, baseTop + 0.17, 0.05)
      addCyl(g, 0.076, 0.076, 0.08, 14, darkMat, gx, baseTop + 0.04, 0.05)
    }

    addFloatingLabel(g, node, baseTop + 2.72)
  }

  // ==================== 18B. DC/AC 逆变器符号块 (DC/AC Inverter) ====================
  else if (node.type === 'dc_ac_inverter') {
    const cw = 1.56
    const ch = 1.72
    const cd = 0.9
    const cabMat = makeMat(0xf1f5f9, { metalness: 0.22, roughness: 0.35 })
    const trimMat = makeMat(0x1e293b, { metalness: 0.5, roughness: 0.4 })
    const orangeMat = makeMat(0xf97316, { metalness: 0.18, roughness: 0.38 })
    const activeHex = isRunning ? 0xf97316 : accentColor

    // 底座与主体柜身、顶帽与状态灯条
    addBox(g, cw + 0.06, 0.14, cd + 0.06, trimMat, 0, baseTop + 0.07, 0)
    addBox(g, cw, ch - 0.18, cd, cabMat, 0, baseTop + 0.14 + (ch - 0.18) / 2, 0)
    addBox(g, cw + 0.08, 0.14, cd + 0.1, trimMat, 0, baseTop + ch + 0.03, 0)
    addBox(g, cw + 0.03, 0.06, cd + 0.03, makeMat(activeHex, { emissive: activeHex, emissiveIntensity: 0.55 }), 0, baseTop + ch - 0.07, 0)

    // 两侧百叶通风孔
    addLouvers(g, 5, cd * 0.54, 0.055, 0.04, baseTop + 0.42, 0.13, -cw / 2 - 0.015, 0, trimMat, 'x')
    addLouvers(g, 5, cd * 0.54, 0.055, 0.04, baseTop + 0.42, 0.13, cw / 2 + 0.015, 0, trimMat, 'x')

    // 正面立体橙色边框 + 对角线 DC/AC 高清符号面板
    const emSide = Math.min(cw * 0.74, ch * 0.62)
    const emY = baseTop + ch * 0.54
    addBox(g, emSide + 0.08, emSide + 0.08, 0.05, orangeMat, 0, emY, cd / 2 + 0.01)
    addLabelDecal(g, emSide, emSide, 0xf97316, (ctx, w2, h2) => {
      // 白底 + 左上橙色三角(白字DC) + 右下白底三角(橙字AC) + 橙色外框与斜线
      ctx.fillStyle = '#ffffff'
      ctx.fillRect(0, 0, w2, h2)
      ctx.fillStyle = '#f97316'
      ctx.beginPath()
      ctx.moveTo(0, 0)
      ctx.lineTo(w2, 0)
      ctx.lineTo(0, h2)
      ctx.closePath()
      ctx.fill()
      ctx.strokeStyle = '#ea580c'
      ctx.lineWidth = Math.max(8, w2 * 0.025)
      ctx.strokeRect(0, 0, w2, h2)
      ctx.beginPath()
      ctx.moveTo(0, h2)
      ctx.lineTo(w2, 0)
      ctx.lineWidth = Math.max(5, w2 * 0.015)
      ctx.stroke()

      const fSize = Math.round(w2 * 0.24)
      ctx.font = `700 ${fSize}px "Microsoft YaHei", Arial, sans-serif`
      ctx.textAlign = 'center'
      ctx.textBaseline = 'middle'
      ctx.fillStyle = '#ffffff'
      ctx.fillText('DC', w2 * 0.29, h2 * 0.3)
      ctx.fillStyle = '#ea580c'
      ctx.fillText('AC', w2 * 0.72, h2 * 0.72)
    }, 0, emY, cd / 2 + 0.042)

    // 底部直流进线与交流出线套管标识柱
    const termMat = makeMat(0xb45309, { metalness: 0.78, roughness: 0.24 })
    for (const tx of [-cw * 0.3, -cw * 0.18]) {
      addCyl(g, 0.04, 0.04, 0.16, 10, makeMat(0xef4444, { metalness: 0.2 }), tx, baseTop + 0.2, cd / 2 + 0.04, Math.PI / 2, 0, 0)
    }
    for (const tx of [cw * 0.16, cw * 0.26, cw * 0.36]) {
      addCyl(g, 0.036, 0.036, 0.16, 10, termMat, tx, baseTop + 0.2, cd / 2 + 0.04, Math.PI / 2, 0, 0)
    }

    addFloatingLabel(g, node, baseTop + ch + 0.65)
  }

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
    const tankMat = makeMat(0xcbd5e1, { metalness: 0.48, roughness: 0.38 })
    const coverMat = makeMat(0xe2e8f0, { metalness: 0.55, roughness: 0.32 })
    const finMat = makeMat(0xdbe2ea, { metalness: 0.58, roughness: 0.34 })
    const steelMat = makeMat(0x64748b, { metalness: 0.72, roughness: 0.3 })
    const porcelainMat = makeMat(0x5c2824, { metalness: 0.15, roughness: 0.22 })
    const lugMat = makeMat(0xe2e8f0, { metalness: 0.85, roughness: 0.2 })

    // 底部双槽钢支脚
    addBox(g, 0.18, 0.14, 1.48, steelMat, -0.68, baseTop + 0.07, 0)
    addBox(g, 0.18, 0.14, 1.48, steelMat, 0.68, baseTop + 0.07, 0)

    // 银灰主油箱及加厚螺栓顶盖
    addBox(g, 2.08, 1.24, 1.12, tankMat, -0.08, baseTop + 0.76, 0)
    addBox(g, 2.22, 0.08, 1.26, coverMat, -0.08, baseTop + 1.4, 0)

    // 前/后/左三面波纹油箱垂直散热翅片阵列
    addFinBank(g, 16, 0.035, 1.04, 0.22, 1.88, 'x', finMat, -0.08, baseTop + 0.78, 0.65)
    addFinBank(g, 16, 0.035, 1.04, 0.22, 1.88, 'x', finMat, -0.08, baseTop + 0.78, -0.65)
    addFinBank(g, 8, 0.2, 0.96, 0.035, 0.92, 'z', finMat, -1.21, baseTop + 0.78, 0)

    // 左下角红色放油阀门手轮 + 高压警示贴图
    addCyl(g, 0.035, 0.035, 0.18, 10, steelMat, -1.16, baseTop + 0.26, 0.38, 0, 0, Math.PI / 2)
    addCyl(g, 0.09, 0.09, 0.03, 14, makeMat(0xdc2626), -1.26, baseTop + 0.26, 0.38, 0, 0, Math.PI / 2)
    addLabelDecal(g, 0.24, 0.22, 0xfacc15, (ctx, cw, ch) => {
      ctx.fillStyle = '#cbd5e1'
      ctx.fillRect(0, 0, cw, ch)
      ctx.fillStyle = '#facc15'
      ctx.strokeStyle = '#0f172a'
      ctx.lineWidth = 6
      ctx.beginPath()
      ctx.moveTo(cw * 0.5, ch * 0.12)
      ctx.lineTo(cw * 0.88, ch * 0.86)
      ctx.lineTo(cw * 0.12, ch * 0.86)
      ctx.closePath()
      ctx.fill()
      ctx.stroke()
    }, 0.75, baseTop + 0.24, 0.58)

    // 右侧高架圆柱形储油柜（油枕）与垂直油位表
    for (const sx of [1.05, 1.35]) {
      addBox(g, 0.07, 0.82, 0.08, steelMat, sx, baseTop + 1.64, -0.22)
    }
    addCyl(g, 0.3, 0.3, 0.92, 22, coverMat, 1.2, baseTop + 2.08, -0.1, Math.PI / 2, 0, 0)
    addCyl(g, 0.055, 0.055, 0.45, 10, steelMat, 0.94, baseTop + 1.72, -0.1, 0, 0, -0.45)
    addLabelDecal(g, 0.54, 0.54, 0xe2e8f0, (ctx, cw, ch) => {
      ctx.fillStyle = '#e2e8f0'
      ctx.fillRect(0, 0, cw, ch)
      ctx.strokeStyle = '#64748b'
      ctx.lineWidth = 8
      ctx.beginPath()
      ctx.arc(cw / 2, ch / 2, cw * 0.44, 0, Math.PI * 2)
      ctx.stroke()
      ctx.fillStyle = '#f8fafc'
      ctx.fillRect(cw * 0.45, ch * 0.2, cw * 0.1, ch * 0.6)
      ctx.fillStyle = '#0284c7'
      ctx.fillRect(cw * 0.46, ch * 0.38, cw * 0.08, ch * 0.4)
    }, 1.2, baseTop + 2.08, 0.37)

    // 顶部后排 3 支高大 HV 棕色伞裙瓷套管
    for (const hx of [-0.66, -0.12, 0.42]) {
      addCyl(g, 0.065, 0.09, 0.76, 12, porcelainMat, hx, baseTop + 1.82, -0.26)
      for (const dy of [1.56, 1.72, 1.88, 2.04]) {
        addCyl(g, 0.135, 0.15, 0.055, 14, porcelainMat, hx, baseTop + dy, -0.26)
      }
      addCyl(g, 0.045, 0.06, 0.14, 12, lugMat, hx, baseTop + 2.26, -0.26)
      addBox(g, 0.08, 0.12, 0.03, lugMat, hx, baseTop + 2.38, -0.26)
    }

    // 顶部前排 4 支 LV 低压棕色瓷套管 + 4孔母排接线端子片
    for (const lx of [-0.62, -0.24, 0.14, 0.52]) {
      addCyl(g, 0.05, 0.07, 0.36, 10, porcelainMat, lx, baseTop + 1.62, 0.28)
      for (const dy of [1.52, 1.64]) {
        addCyl(g, 0.105, 0.115, 0.04, 12, porcelainMat, lx, baseTop + dy, 0.28)
      }
      addCyl(g, 0.025, 0.025, 0.14, 8, lugMat, lx, baseTop + 1.86, 0.28)
      addBox(g, 0.11, 0.14, 0.025, lugMat, lx, baseTop + 1.97, 0.28)
    }

    addFloatingLabel(g, node, baseTop + 2.95)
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
    const cabinets = Math.max(3, Math.min(6, Number(node.props?.cabinets || 5)))
    const bayW = Math.max(1.06, Math.min(1.42, (nw * 0.78) / cabinets))
    const totalW = bayW * cabinets
    const swH = 2.68
    const swD = Math.max(1.75, Math.min(2.35, nd * 0.42))
    const chassisMat = makeMat(0x334155, { roughness: 0.48, metalness: 0.45 })
    const sideMat = makeMat(0xd4dce6, { roughness: 0.36, metalness: 0.22 })
    const doorMat = makeMat(0xf1f5f9, { roughness: 0.28, metalness: 0.1 })
    const roofMat = makeMat(0xcbd5e1, { roughness: 0.38, metalness: 0.32 })
    const darkTrim = makeMat(0x0f172a, { roughness: 0.4, metalness: 0.52 })
    const handleMat = makeMat(0x111827, { roughness: 0.35, metalness: 0.6 })
    const meterGlassMat = makeMat(0x93c5fd, { roughness: 0.15, metalness: 0.2, transparent: true, opacity: 0.65 })
    const tags = ['G1 进线隔离PT柜', 'G2 进线柜', 'G3 计量柜', 'G4 出线柜', 'G5 出线柜', 'G6 联络柜']

    // 1. 底部黑色重型基础槽钢底座（彻底将白色开关柜体与白色基础台拉出反差）
    addBox(g, totalW + 0.12, 0.14, swD + 0.12, darkTrim, 0, baseTop + 0.07, 0)
    const cabBaseY = baseTop + 0.14

    // 2. 深色内缩柜体骨架（形成真实物理门缝/柜间阴影槽）+ 两侧银灰加强钢侧板
    const bodyH = swH - 0.22
    addBox(g, totalW - 0.04, bodyH, swD - 0.06, chassisMat, 0, cabBaseY + bodyH / 2, -0.03)
    // 左右双层工业侧围板 + 立柱装饰筋
    for (const sx of [-1, 1]) {
      addBox(g, 0.06, bodyH, swD, sideMat, sx * (totalW / 2 - 0.01), cabBaseY + bodyH / 2, 0)
      addBox(g, 0.07, bodyH * 0.94, 0.04, chassisMat, sx * (totalW / 2 - 0.01), cabBaseY + bodyH / 2, 0, false)
    }

    // 3. 顶部银灰母线泄压盖板区 + 吊环 + 前方悬挑黑色眉板（位于门板正上方，绝不压挡门面）
    addBox(g, totalW + 0.04, 0.16, swD * 0.72, roofMat, 0, cabBaseY + bodyH + 0.08, -swD * 0.12)
    addBox(g, totalW + 0.06, 0.24, swD * 0.3, darkTrim, 0, cabBaseY + bodyH + 0.12, swD * 0.39)

    const doorFrontZ = swD / 2 + 0.012
    const upperH = 0.66
    const midH = 0.96
    const lowH = 0.72
    const upperY = cabBaseY + lowH + midH + upperH / 2 + 0.08
    const midY = cabBaseY + lowH + midH / 2 + 0.05
    const lowY = cabBaseY + lowH / 2 + 0.02

    for (let i = 0; i < cabinets; i++) {
      const bx = -totalW / 2 + bayW * (i + 0.5)
      const label = tags[i % tags.length]
      const leafW = bayW - 0.055
      const leafD = 0.045
      const isMeterBay = i === 2

      // 顶部每柜母线室独立泄压活门 + 吊装凸耳
      addBox(g, leafW * 0.8, 0.04, swD * 0.42, chassisMat, bx, cabBaseY + bodyH + 0.175, -swD * 0.1, false)

      // 顶部悬挑黑色眉板上的白色高清晰标牌贴图（512px，整数 0x0f172a）
      addLabelDecal(
        g,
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
        512
      )

      // 三扇独立立体珍珠白门扇（上下留真实暗色门缝）
      addBox(g, leafW, upperH, leafD, doorMat, bx, upperY, doorFrontZ)
      addBox(g, leafW, midH, leafD, doorMat, bx, midY, doorFrontZ)
      addBox(g, leafW, lowH, leafD, doorMat, bx, lowY, doorFrontZ)

      // 左侧 6 颗黑色门铰链 & 右侧 3 把黑色立体门把手
      for (const hy of [upperY + 0.18, upperY - 0.18, midY + 0.28, midY - 0.28, lowY + 0.2, lowY - 0.2]) {
        addBox(g, 0.045, 0.09, 0.035, handleMat, bx - leafW / 2 + 0.015, hy, doorFrontZ + leafD / 2 + 0.01, false)
      }
      addBox(g, 0.045, 0.22, 0.045, handleMat, bx + leafW / 2 - 0.06, upperY, doorFrontZ + leafD / 2 + 0.022, false)
      addBox(g, 0.045, 0.34, 0.045, handleMat, bx + leafW / 2 - 0.06, midY, doorFrontZ + leafD / 2 + 0.022, false)
      addBox(g, 0.045, 0.24, 0.045, handleMat, bx + leafW / 2 - 0.06, lowY, doorFrontZ + leafD / 2 + 0.022, false)

      // 上门（仪表室）：G3 为透明计量观察窗（含内嵌表计微屏），其余为立体黑色综保单元 + 三色 LED + 下方触摸屏
      const instZ = doorFrontZ + leafD / 2
      const hmiGlowMat = makeMat(0x0ea5e9, { emissive: 0x0284c7, emissiveIntensity: 0.72, roughness: 0.22 })
      if (isMeterBay) {
        addBox(g, leafW * 0.64, 0.26, 0.035, chassisMat, bx, upperY + 0.12, instZ + 0.01)
        addBox(g, leafW * 0.54, 0.18, 0.02, darkTrim, bx, upperY + 0.12, instZ + 0.022)
        addBox(g, leafW * 0.28, 0.09, 0.01, hmiGlowMat, bx - leafW * 0.08, upperY + 0.12, instZ + 0.028, false)
        addBox(g, leafW * 0.54, 0.18, 0.012, meterGlassMat, bx, upperY + 0.12, instZ + 0.036, false)
        for (const [lx, col] of [[-0.14, 0xfacc15], [0, 0xef4444], [0.14, isRunning ? 0x22c55e : 0x64748b]]) {
          addCyl(g, 0.022, 0.022, 0.025, 10, makeMat(col, { emissive: col, emissiveIntensity: 0.45 }), bx + lx, upperY - 0.06, instZ + 0.012, Math.PI / 2, 0, 0, false)
        }
      } else {
        // 微机综合保护装置立体盒 + 内嵌青色数字微屏
        addBox(g, leafW * 0.3, 0.26, 0.045, darkTrim, bx - leafW * 0.2, upperY + 0.12, instZ + 0.02)
        addBox(g, leafW * 0.2, 0.09, 0.01, hmiGlowMat, bx - leafW * 0.2, upperY + 0.16, instZ + 0.044, false)
        // 右侧分合闸指示灯圆柱组
        for (const [rx, ry, col] of [
          [0.06, 0.17, 0xfacc15],
          [0.16, 0.17, 0xef4444],
          [0.26, 0.17, isRunning ? 0x22c55e : 0x64748b],
          [0.06, 0.06, 0x38bdf8],
          [0.16, 0.06, 0xfacc15],
          [0.26, 0.06, 0x22c55e]
        ]) {
          addCyl(g, 0.02, 0.02, 0.025, 10, makeMat(col, { emissive: col, emissiveIntensity: 0.4 }), bx + leafW * rx, upperY + ry, instZ + 0.012, Math.PI / 2, 0, 0, false)
        }
      }
      // 上门底部 HMI 触摸屏 + 亮屏微光 + 背面散热百叶
      addBox(g, leafW * 0.38, 0.13, 0.025, darkTrim, bx, upperY - 0.2, instZ + 0.012, false)
      addBox(g, leafW * 0.3, 0.075, 0.01, hmiGlowMat, bx, upperY - 0.2, instZ + 0.026, false)
      addLouvers(g, 4, leafW * 0.72, 0.05, 0.035, cabBaseY + 0.45, 0.13, bx, -swD / 2 - 0.02, chassisMat, 'z')

      // 中门（断路器室）高清 512px 贴图：一次模拟图 + 急停 + 4x4 黑色冲孔散热栅 + 操作锁孔 + 高压三角标
      const hasEstop = i !== 0 && !isMeterBay
      addLabelDecal(
        g,
        leafW * 0.86,
        midH * 0.9,
        0xf1f5f9,
        (ctx, cw, ch) => {
          ctx.fillStyle = '#f1f5f9'
          ctx.fillRect(0, 0, cw, ch)
          // 一次模拟图板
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
          // 急停按钮
          if (hasEstop) {
            ctx.fillStyle = '#facc15'
            ctx.fillRect(cw * 0.43, ch * 0.27, cw * 0.14, ch * 0.07)
            ctx.fillStyle = '#dc2626'
            ctx.beginPath()
            ctx.arc(cw * 0.5, ch * 0.305, cw * 0.036, 0, Math.PI * 2)
            ctx.fill()
          }
          // 黑色椭圆形冲孔散热阵列 (4行x5列)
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
          // 操作孔 + 高压闪电三角标 + 红底防夹标识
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
        512
      )

      // 下门（电缆室）高清 512px 贴图：4x4 黑色冲孔散热栅 + 门锁孔 + 警示标
      addLabelDecal(
        g,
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
        512
      )
    }

    addFloatingLabel(g, node, cabBaseY + swH + 0.42)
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
      sym_reactor: 'L',
      sym_split_reactor: 'L',
      sym_ac_generator: 'G',
      sym_two_winding_tx: 'T'
    }
    const codeText = node.props?.symbolCode || defaultCodeTable[node.type] || ''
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
        }

        // 底部文字符号方框 [QF]/[QS]/[L]/[G]/[T]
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
      },
      0,
      panelMidY,
      pd * 0.5 + 0.028,
      512
    )

    addFloatingLabel(g, node, panelBaseY + ph + 0.55)
  }

  // ==================== 19. PCS 变流器 / 直流汇流箱 / 智能电表 / 测点立柱 ====================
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
  if (p.activePower !== undefined) {
    return `${p.activePower}${p.unit || 'kW'}`
  }
  if (isPrimary2DSymbol(node.type)) {
    if (p.current !== undefined) return `${p.current}${p.unit || 'A'}`
    if (p.leakageCurrent !== undefined) return `${p.leakageCurrent}${p.unit || 'mA'}`
    return p.symbolCode || ''
  }
  if (p.temperature !== undefined) {
    return `${p.temperature}℃`
  }
  return ''
}

const addFloatingLabel = (group, node, _yHeight, isZone = false) => {
  const div = document.createElement('div')
  div.className = isZone ? 'scada-3d-zone-tag' : 'scada-3d-node-tag'
  const accent = node.props?.status === 'ALARM' ? '#ef4444' : node.color || '#0284c7'
  div.style.borderColor = accent

  if (isZone) {
    div.textContent = node.name
  } else {
    const valStr = getNodeStatusValStr(node)
    div.innerHTML = `<span class="tag-name">${node.name}</span>${valStr ? `<span class="tag-val" style="color:${accent}">${valStr}</span>` : ''}`
  }

  // 设备名称固定放置在设备前下方底座处，不再顶在设备头顶遮挡视图
  const [, plinthD] = getNodePlinthFootprint(node)
  const labelY = 0.12
  const zOffset = isZone ? 0 : ['busbar', 'busbar_v'].includes(node.type) ? 0.88 : plinthD * 0.5 + 0.92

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
  const midX = (p1.x + p2.x) / 2
  const midZ = (p1.z + p2.z) / 2
  const pipeY = 0.55

  const isVerticalFirst =
    (edge.sourcePort && (edge.sourcePort.startsWith('top') || edge.sourcePort.startsWith('bottom'))) ||
    Math.abs(p2.z - p1.z) > Math.abs(p2.x - p1.x)

  const pts = []
  if ((p1.y ?? pipeY) > pipeY + 0.05) {
    pts.push(new THREE.Vector3(p1.x, p1.y, p1.z))
  }
  if (isVerticalFirst) {
    pts.push(
      new THREE.Vector3(p1.x, pipeY, p1.z),
      new THREE.Vector3(p1.x, pipeY, midZ),
      new THREE.Vector3(p2.x, pipeY, midZ),
      new THREE.Vector3(p2.x, pipeY, p2.z)
    )
  } else {
    pts.push(
      new THREE.Vector3(p1.x, pipeY, p1.z),
      new THREE.Vector3(midX, pipeY, p1.z),
      new THREE.Vector3(midX, pipeY, p2.z),
      new THREE.Vector3(p2.x, pipeY, p2.z)
    )
  }
  if ((p2.y ?? pipeY) > pipeY + 0.05) {
    pts.push(new THREE.Vector3(p2.x, p2.y, p2.z))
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

  // 中段管架支墩，增强工业管道落地真实感
  const midPt = curve.getPointAt(0.5)
  addCyl(g, 0.055, 0.075, pipeY, 8, makeMat(0x64748b, { metalness: 0.65 }), midPt.x, pipeY / 2, midPt.z)

  const medium = inferEdgeMedium(edge, srcNode, tgtNode)
  edgeCurvesForExport.push({
    edge,
    curve,
    medium,
    color: '#' + edgeColor.getHexString()
  })

  if (edge.animated) {
    const spd = edge.speed === 'fast' ? 0.55 : edge.speed === 'slow' ? 0.22 : 0.36
    const dir = edge.direction === 'reverse' ? -1 : 1
    for (let k = 0; k < 2; k++) {
      const geo =
        medium === 'dc'
          ? new THREE.BoxGeometry(tubeRadius * 2.1, tubeRadius * 2.1, tubeRadius * 3.8)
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
  for (const item of labelTargets) {
    const latest = nodeMap.get(item.nodeId)
    if (!latest) continue
    item.node = latest
    const div = item.div
    if (!div) continue
    const accent = latest.props?.status === 'ALARM' ? '#ef4444' : latest.color || '#0284c7'
    div.style.borderColor = accent
    if (item.isZone) {
      div.textContent = latest.name
    } else {
      const valStr = getNodeStatusValStr(latest)
      const nameEl = div.querySelector('.tag-name')
      if (nameEl) nameEl.textContent = latest.name
      let valEl = div.querySelector('.tag-val')
      if (valStr) {
        if (!valEl) {
          valEl = document.createElement('span')
          valEl.className = 'tag-val'
          div.appendChild(valEl)
        }
        valEl.style.color = accent
        valEl.textContent = valStr
      } else if (valEl) {
        valEl.remove()
      }
    }
  }
}

const rebuildSceneFromCanvas = () => {
  if (!devicesGroup || !zonesGroup || !edgesGroup) return
  needsRebuild = false
  spinningParts.length = 0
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

  renderer = new THREE.WebGLRenderer({ antialias: true, preserveDrawingBuffer: true, powerPreference: 'high-performance' })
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
  animateLoopFn = () => {
    if (!props.active) {
      animFrameId = null
      return
    }
    animFrameId = requestAnimationFrame(animateLoopFn)
    const dt = Math.min(clock.getDelta(), 0.05)

    for (const item of spinningParts) {
      if (item.axis === 'z') item.mesh.rotation.z -= dt * item.speed
      else if (item.axis === 'x') item.mesh.rotation.x += dt * item.speed
      else item.mesh.rotation.y += dt * item.speed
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
  bgRect.setAttribute('fill', th.skyBg)
  underLayer.appendChild(bgRect)

  const cw = (Number(props.canvasConfig?.width) || 1480) * SCALE
  const ch = (Number(props.canvasConfig?.height) || 880) * SCALE
  const halfW = cw / 2 + 4
  const halfH = ch / 2 + 4

  // 透视地面台地多边形（浅色主题显着区分天空与地面）
  const deckCorners = [
    projectPt(-halfW, 0, -halfH),
    projectPt(halfW, 0, -halfH),
    projectPt(halfW, 0, halfH),
    projectPt(-halfW, 0, halfH)
  ]
  const deckPoly = document.createElementNS('http://www.w3.org/2000/svg', 'polygon')
  deckPoly.setAttribute('points', deckCorners.map((p) => `${p.x},${p.y}`).join(' '))
  deckPoly.setAttribute('fill', `#${th.apronColor.toString(16).padStart(6, '0')}`)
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
  for (const item of labelTargets) {
    if (item.isZone) continue
    const worldPos = toWorld(item.node.x + item.node.width / 2, item.node.y + item.node.height / 2)
    const labelZ = worldPos.z + (item.zOffset || 0)
    const p = projectPt(worldPos.x, item.yHeight, labelZ)
    if (p.z > 1) continue
    const text = getNodeLabelText(item.node)
    const boxW = Math.max(108, text.length * 11.4 + 24)
    const accent = item.node.props?.status === 'ALARM' ? '#ef4444' : item.node.color || '#0284c7'
    interactiveLabels.push({
      p: [Number(worldPos.x.toFixed(2)), Number(item.yHeight.toFixed(2)), Number(labelZ.toFixed(2))],
      text,
      bw: Math.round(boxW),
      accent
    })

    const gTag = document.createElementNS('http://www.w3.org/2000/svg', 'g')
    gTag.setAttribute('transform', `translate(${p.x}, ${p.y})`)

    const rect = document.createElementNS('http://www.w3.org/2000/svg', 'rect')
    rect.setAttribute('x', String(-boxW / 2))
    rect.setAttribute('y', '-12')
    rect.setAttribute('width', String(boxW))
    rect.setAttribute('height', '24')
    rect.setAttribute('rx', '12')
    rect.setAttribute('fill', th.tagBg)
    rect.setAttribute('fill-opacity', String(th.tagOpacity))
    rect.setAttribute('stroke', accent)
    rect.setAttribute('stroke-width', '1.4')

    const txt = document.createElementNS('http://www.w3.org/2000/svg', 'text')
    txt.setAttribute('x', '0')
    txt.setAttribute('y', '4')
    txt.setAttribute('fill', th.tagText)
    txt.setAttribute('font-size', '12')
    txt.setAttribute('font-weight', 'bold')
    txt.setAttribute('text-anchor', 'middle')
    txt.textContent = text

    gTag.appendChild(rect)
    gTag.appendChild(txt)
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
  ctx.drawImage(renderer.domElement, 0, 0)

  const projVec = new THREE.Vector3()
  ctx.font = 'bold 13px "Microsoft YaHei", sans-serif'
  ctx.textAlign = 'center'
  ctx.textBaseline = 'middle'
  for (const item of labelTargets) {
    if (item.isZone) continue
    const worldPos = toWorld(item.node.x + item.node.width / 2, item.node.y + item.node.height / 2)
    projVec.set(worldPos.x, item.yHeight, worldPos.z + (item.zOffset || 0)).project(camera)
    if (projVec.z > 1) continue
    const sx = (projVec.x * 0.5 + 0.5) * w
    const sy = (-projVec.y * 0.5 + 0.5) * h
    const text = getNodeLabelText(item.node)
    const metrics = ctx.measureText(text)
    const bw = metrics.width + 24
    const bh = 26
    ctx.fillStyle = th.isDark ? 'rgba(11, 20, 38, 0.92)' : 'rgba(255, 255, 255, 0.94)'
    ctx.strokeStyle = item.node.color || '#0284c7'
    ctx.lineWidth = 1.6
    ctx.beginPath()
    ctx.roundRect(sx - bw / 2, sy - bh / 2, bw, bh, 13)
    ctx.fill()
    ctx.stroke()
    ctx.fillStyle = th.tagText
    ctx.fillText(text, sx, sy + 1)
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
  const labels = labelTargets
    .filter((it) => !it.isZone)
    .map((it) => {
      const wp = toWorld(it.node.x + it.node.width / 2, it.node.y + it.node.height / 2)
      const valText = getNodeStatusValStr(it.node)
      return {
        x: Number(wp.x.toFixed(2)),
        y: Number(it.yHeight.toFixed(2)),
        z: Number((wp.z + (it.zOffset || 0)).toFixed(2)),
        name: it.node.name,
        val: valText,
        accent: it.node.props?.status === 'ALARM' ? '#ef4444' : it.node.color || '#0284c7'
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
      display: flex; align-items: center; gap: 6px;
      padding: 2px 10px; border-radius: 12px; font-size: 11px; font-weight: 700; white-space: nowrap;
      border: 1.4px solid #0284c7; background: rgba(255,255,255,0.93); color: #0f172a;
      box-shadow: 0 3px 10px rgba(15,23,42,0.16);
    }
    .theme-cyber .node-tag { background: rgba(8,15,32,0.9); color: #f1f5f9; box-shadow: 0 3px 10px rgba(0,0,0,0.48); }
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
        p.cabinets,
        p.clusters,
        p.modules,
        p.truckPosition,
        p.springCharged,
        p.orientation,
        p.chargeMode,
        p.soc !== undefined ? Math.round(Number(p.soc)) : '',
        p.level !== undefined ? Math.round(Number(p.level)) : ''
      ].join('|')
    })
    .join(';')
  const eSig = props.edges
    .map((e) => [e.id, e.source, e.sourcePort, e.target, e.targetPort, e.color, e.width, e.animated ? 1 : 0, e.direction, e.speed, e.medium].join('|'))
    .join(';')
  return `${nSig}||${eSig}`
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
  () => props.nodes.map((n) => `${n.id}:${n.name}:${n.color}:${getNodeStatusValStr(n)}`).join('|'),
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
.scada-3d-canvas {
  width: 100%;
  height: 100%;
  position: relative;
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
</style>

<style>
.scada-3d-node-tag {
  background: rgba(255, 255, 255, 0.93);
  border: 1.4px solid #0284c7;
  border-radius: 12px;
  padding: 2px 10px;
  color: #0f172a;
  font-size: 11px;
  font-weight: 700;
  white-space: nowrap;
  display: flex;
  align-items: center;
  gap: 6px;
  box-shadow: 0 3px 10px rgba(15, 23, 42, 0.18);
}
.theme-cyber .scada-3d-node-tag {
  background: rgba(8, 15, 32, 0.9);
  color: #f1f5f9;
  box-shadow: 0 3px 10px rgba(0, 0, 0, 0.5);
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
