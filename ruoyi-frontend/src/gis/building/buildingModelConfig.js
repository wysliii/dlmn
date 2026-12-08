/**
 * 3D 建筑模型运行时配置规范化、项目匹配与标牌可见性纯函数模块（零 DOM / Three.js 依赖）
 */

const EARTH_RADIUS_M = 6378137
const RAD2DEG = 180 / Math.PI
const DEG2RAD = Math.PI / 180

export const DEFAULT_BUILDING_REGISTRY = Object.freeze({
  version: 1,
  enabled: true,
  defaults: {
    amapRenderMode: 'overlay-canvas',
    unitScaleMode: 'meter',
    minAmapZoom: 15,
    maxThreeDistanceKm: 3,
    hideMeshPrefixesOnMap: ['Site_'],
    animateOnMap: true,
    zoneStatusPersistence: 'local',
    localStorageKey: 'ry_loadsim_building_zone_status_v1',
    dracoDecoderPath: '/draco/gltf/'
  },
  bindings: [
    {
      id: 'test-gropius',
      enabled: true,
      match: {
        projectId: null,
        fallbackProjectName: '测试'
      },
      modelId: 'gropius_house',
      displayName: '格罗皮乌斯故居',
      map: {
        scale: 1.0,
        headingDeg: 0,
        altitudeOffsetM: 0,
        offsetEastM: 0,
        offsetNorthM: 0
      },
      focus: {
        amapZoom: 19.3,
        threeDistanceKm: 0.12,
        pitchDeg: 60,
        headingDeg: -20
      },
      entry: {
        popupButtonLabel: '3D 建筑分层',
        clickModelToOpen: true,
        flyBeforeOpenMs: 650,
        zoomButtonUsesFocus: true
      }
    }
  ],
  models: {
    gropius_house: {
      glbUrl: '/building-models/gropius_house/model.glb',
      viewerConfigUrl: '/building-models/gropius_house/viewer.json'
    }
  }
})

export const DEFAULT_VIEWER_CONFIG = Object.freeze({
  version: 1,
  ui: {
    badge: 'BIM 3D',
    title: '格罗皮乌斯故居 · Gropius House',
    subtitle: 'Two-Story Layered Architectural Viewer',
    panelTitle: '建筑分层与修缮管理',
    backButtonLabel: '← 返回全域地图',
    loadingTitle: '正在加载 3D 建筑模型...',
    visibilitySectionTitle: '楼层与环境可见性',
    annotationsCheckboxLabel: '显示 3D 状态标注与高亮围挡',
    zoneSectionTitle: '区域状态设置',
    summarySectionTitle: '全楼区域状态总览',
    resetCameraLabel: '重置当前视角',
    resetStatusLabel: '恢复默认状态',
    showResetStatusButton: true,
    autoExplodeLabel: '自动分合',
    pauseExplodeLabel: '暂停分合',
    explodeSliderLabel: '分层间距',
    collapseLabel: '收起',
    expandLabel: '展开',
    alertNormalText: '全楼各区域当前均处于正常使用状态',
    alertTemplate: '重点状态标注：{items}'
  },
  defaults: {
    mode: 'EXPLODED',
    showAnnotations: true,
    activeZoneId: 'stairwell',
    panelCollapsed: false
  },
  naming: {
    zoneVolPrefix: 'Zone_Vol_',
    zoneWirePrefix: 'Zone_Wire_',
    propPrefix: 'Prop_',
    glassMaterialSubstr: 'Mat_Glass',
    glassBlockSubstr: 'Block',
    glassOpacity: 0.28,
    glassBlockOpacity: 0.5
  },
  layers: [
    { key: 'roof', label: '屋顶层 RF', controller: 'CTRL_Roof', explodeOffsetY: 11.0, defaultVisible: true },
    { key: 'f2', label: '二层 2F', controller: 'CTRL_Floor_2F', explodeOffsetY: 5.5, meshTag: '_2F', defaultVisible: true },
    { key: 'f1', label: '一层 1F', controller: 'CTRL_Floor_1F', explodeOffsetY: 0, meshTag: '_1F', defaultVisible: true },
    { key: 'site', label: '场地环境', meshPrefix: 'Site_', defaultVisible: true }
  ],
  statuses: {
    UNDER_RENOVATION: {
      cn: '修缮中',
      subtitle: '状态：修缮中',
      colorHex: '#f59e0b',
      volColor: '#ff6b08',
      volOpacity: 0.23,
      edgeColor: '#ff7a14',
      emissiveIntensity: 1.5,
      active: true,
      pulse: { base: 1.25, amplitude: 0.45, speed: 3.0 }
    },
    INSPECTION: {
      cn: '巡检中',
      subtitle: '状态：巡检中',
      colorHex: '#38bdf8',
      volColor: '#0ea5e9',
      volOpacity: 0.21,
      edgeColor: '#38bdf8',
      emissiveIntensity: 1.35,
      active: true
    },
    CLOSED: {
      cn: '封闭停用',
      subtitle: '状态：封闭停用',
      colorHex: '#ef4444',
      volColor: '#ef4444',
      volOpacity: 0.24,
      edgeColor: '#f87171',
      emissiveIntensity: 1.5,
      active: true
    },
    NORMAL: {
      cn: '正常使用',
      subtitle: '状态：正常使用',
      colorHex: '#22c55e',
      volColor: '#22c55e',
      volOpacity: 0.14,
      edgeColor: '#4ade80',
      emissiveIntensity: 1.0,
      active: false
    }
  },
  zones: [
    {
      id: 'stairwell',
      name: '主楼梯间',
      floor: '1F+2F',
      layerKey: 'f1',
      defaultStatus: 'UNDER_RENOVATION',
      collapsedThreshold: 0.15,
      collapsedGuardLayerKey: 'roof',
      pins: [
        { suffix: '1F', label: '[!] 1F 主楼梯间', layerKey: 'f1', role: 'layer', position: [-0.4, 3.65, -1.65] },
        { suffix: '2F', label: '[!] 2F 楼梯间', layerKey: 'f2', role: 'layer', position: [-0.4, 6.65, -1.65] },
        { suffix: 'Top', label: '[!] 核心楼梯间', layerKey: 'roof', role: 'collapsed', position: [-0.4, 7.7, -1.65] }
      ]
    },
    {
      id: 'f1_living',
      name: '1F 起居餐厅',
      floor: '1F',
      layerKey: 'f1',
      defaultStatus: 'NORMAL',
      pins: [{ suffix: 'Main', label: '1F 起居餐厅', layerKey: 'f1', role: 'always', position: [-5.4, 3.4, 0.2] }]
    },
    {
      id: 'f1_study',
      name: '1F 书房',
      floor: '1F',
      layerKey: 'f1',
      defaultStatus: 'NORMAL',
      pins: [{ suffix: 'Main', label: '1F 书房', layerKey: 'f1', role: 'always', position: [2.7, 3.4, 0.4] }]
    },
    {
      id: 'f2_master',
      name: '2F 主卧',
      floor: '2F',
      layerKey: 'f2',
      defaultStatus: 'NORMAL',
      pins: [{ suffix: 'Main', label: '2F 主卧', layerKey: 'f2', role: 'always', position: [0.3, 6.4, 2.0] }]
    },
    {
      id: 'f2_deck',
      name: '2F 西侧露台',
      floor: '2F',
      layerKey: 'f2',
      defaultStatus: 'NORMAL',
      pins: [{ suffix: 'Main', label: '2F 西侧露台', layerKey: 'f2', role: 'always', position: [-5.2, 5.3, 0.5] }]
    }
  ],
  floorPins: [
    { key: '1F', title: '1F 一层', sub: '门厅 · 起居 · 书房', accent: '#38bdf8', layerKey: 'f1', position: [-10.4, 1.65, 2.2], clickMode: 'ONLY_1F' },
    { key: '2F', title: '2F 二层', sub: '卧室 · 露台 · 走廊', accent: '#4ade80', layerKey: 'f2', position: [-10.4, 4.45, 2.2], clickMode: 'ONLY_2F' },
    { key: 'RF', title: 'RF 屋顶层', sub: '平屋面 · 天窗', accent: '#c084fc', layerKey: 'roof', position: [-10.4, 6.35, 2.2], clickMode: 'EXPLODED' }
  ],
  displayModes: [
    {
      id: 'ASSEMBLED',
      label: '完整合拢',
      explode: 0.0,
      layers: { roof: true, f2: true, f1: true, site: true },
      camera: { pos: [-22.5, 13.0, 22.5], target: [1.8, 2.8, -0.4] }
    },
    {
      id: 'EXPLODED',
      label: '分层展开',
      explode: 1.0,
      layers: { roof: true, f2: true, f1: true, site: true },
      camera: { pos: [-29.0, 23.0, 30.0], target: [2.2, 6.8, -0.4] }
    },
    {
      id: 'ONLY_1F',
      label: '仅看一层 1F',
      explode: 0.0,
      layers: { roof: false, f2: false, f1: true, site: true },
      camera: { pos: [-12.5, 21.5, 14.5], target: [1.4, 1.2, -0.4] }
    },
    {
      id: 'ONLY_2F',
      label: '仅看二层 2F',
      explode: 0.0,
      layers: { roof: false, f2: true, f1: false, site: false },
      camera: { pos: [-13.0, 23.5, 15.0], target: [1.4, 4.1, -0.4] }
    }
  ],
  scene: {
    backgroundColor: '#dbe5f0',
    fogColor: '#dbe5f0',
    fogNear: 58,
    fogFar: 130,
    environmentIntensity: 0.42,
    toneMappingExposure: 1.08,
    shadowsEnabled: true
  },
  camera: {
    fov: 38,
    near: 0.2,
    far: 260
  },
  controls: {
    enableDamping: true,
    dampingFactor: 0.07,
    minDistance: 8,
    maxDistance: 72,
    maxPolarAngle: 1.52367
  },
  lights: [
    { type: 'hemisphere', skyColor: '#eef6ff', groundColor: '#7b8770', intensity: 0.78 },
    {
      type: 'directional',
      color: '#fff6e8',
      intensity: 2.25,
      position: [-18, 28, 22],
      castShadow: true,
      shadowMapSize: 2048,
      shadowBounds: 22,
      shadowNear: 2,
      shadowFar: 90,
      shadowBias: -0.0005
    },
    { type: 'directional', color: '#d0e2ff', intensity: 0.55, position: [16, 14, -18], castShadow: false }
  ],
  animation: {
    explodeLerpSpeed: 6.5,
    autoExplodeSpeed: 1.15,
    cameraLerpSpeed: 5.0
  }
})

function isPlainObject(val) {
  return Boolean(val) && typeof val === 'object' && !Array.isArray(val)
}

function toFiniteNumber(val, fallback) {
  const num = Number(val)
  return Number.isFinite(num) ? num : fallback
}

function toVec3Array(arr, fallback) {
  if (!Array.isArray(arr) || arr.length < 3) return [...fallback]
  const x = toFiniteNumber(arr[0], fallback[0])
  const y = toFiniteNumber(arr[1], fallback[1])
  const z = toFiniteNumber(arr[2], fallback[2])
  return [x, y, z]
}

export function parseHexColorInt(val, fallback = 0x38bdf8) {
  if (typeof val === 'number' && Number.isFinite(val)) {
    return Math.max(0, Math.min(0xffffff, Math.round(val)))
  }
  if (typeof val === 'string') {
    const clean = val.trim().replace(/^#/, '').replace(/^0x/i, '')
    if (/^[0-9a-f]{3}$/i.test(clean)) {
      const expanded = clean
        .split('')
        .map((c) => c + c)
        .join('')
      const num = parseInt(expanded, 16)
      if (Number.isFinite(num)) return num
    }
    if (/^[0-9a-f]{6}$/i.test(clean)) {
      const num = parseInt(clean, 16)
      if (Number.isFinite(num)) return num
    }
  }
  return fallback
}

/**
 * 将局部东北米制微调偏移换算为 WGS-84 经纬度偏移
 */
export function offsetLngLatMeters(lng, lat, eastM = 0, northM = 0) {
  const baseLng = Number(lng)
  const baseLat = Number(lat)
  if (!Number.isFinite(baseLng) || !Number.isFinite(baseLat)) {
    return { lng: baseLng, lat: baseLat }
  }
  const e = Number(eastM) || 0
  const n = Number(northM) || 0
  if (e === 0 && n === 0) {
    return { lng: baseLng, lat: baseLat }
  }
  const latCos = Math.max(0.05, Math.cos(baseLat * DEG2RAD))
  const dLat = (n / EARTH_RADIUS_M) * RAD2DEG
  const dLng = (e / (EARTH_RADIUS_M * latCos)) * RAD2DEG
  return {
    lng: baseLng + dLng,
    lat: baseLat + dLat
  }
}

/**
 * 校验数组或 TypedArray（如 Float32Array / Float64Array）是否包含至少 minLen 个有限数字
 */
export function isVecLike(v, minLen = 3) {
  if (!v || typeof v.length !== 'number' || v.length < minLen) return false
  for (let i = 0; i < minLen; i += 1) {
    if (!Number.isFinite(Number(v[i]))) return false
  }
  return true
}

/**
 * 规范化高德 customCoords.getCameraParams() 返回的相机参数
 * 兼容 Array / Float32Array / Float64Array，并在 fov 为弧度值时自动转为角度
 */
export function normalizeAmapCameraParams(raw) {
  if (!raw || typeof raw !== 'object') return null
  const rawFov = Number(raw.fov)
  const rawNear = Number(raw.near)
  const rawFar = Number(raw.far)
  if (!Number.isFinite(rawFov) || rawFov <= 0 || !Number.isFinite(rawNear) || !Number.isFinite(rawFar)) {
    return null
  }
  if (!isVecLike(raw.position, 3) || !isVecLike(raw.up, 3) || !isVecLike(raw.lookAt, 3)) {
    return null
  }
  const fov = rawFov < 3.2 ? rawFov * RAD2DEG : rawFov
  const near = Math.max(0.01, rawNear)
  const far = Math.max(near + 10, rawFar)
  return {
    fov,
    near,
    far,
    position: [Number(raw.position[0]), Number(raw.position[1]), Number(raw.position[2])],
    up: [Number(raw.up[0]), Number(raw.up[1]), Number(raw.up[2])],
    lookAt: [Number(raw.lookAt[0]), Number(raw.lookAt[1]), Number(raw.lookAt[2])]
  }
}

export function normalizeDracoDecoderPath(rawPath, fallback = '/draco/gltf/') {
  if (typeof rawPath !== 'string' || !rawPath.trim()) {
    return fallback
  }
  const trimmed = rawPath.trim()
  return trimmed.endsWith('/') ? trimmed : `${trimmed}/`
}

export function normalizeBuildingRegistry(raw) {
  const src = isPlainObject(raw) ? raw : {}
  const defDefaults = DEFAULT_BUILDING_REGISTRY.defaults
  const rawDefaults = isPlainObject(src.defaults) ? src.defaults : {}

  const defaults = {
    amapRenderMode: rawDefaults.amapRenderMode === 'shared-gl' ? 'shared-gl' : 'overlay-canvas',
    unitScaleMode: rawDefaults.unitScaleMode === 'mercator' ? 'mercator' : 'meter',
    minAmapZoom: Math.max(3, Math.min(20, toFiniteNumber(rawDefaults.minAmapZoom, defDefaults.minAmapZoom))),
    maxThreeDistanceKm: Math.max(0.05, toFiniteNumber(rawDefaults.maxThreeDistanceKm, defDefaults.maxThreeDistanceKm)),
    hideMeshPrefixesOnMap: Array.isArray(rawDefaults.hideMeshPrefixesOnMap)
      ? rawDefaults.hideMeshPrefixesOnMap.map((s) => String(s)).filter(Boolean)
      : [...defDefaults.hideMeshPrefixesOnMap],
    animateOnMap: rawDefaults.animateOnMap !== undefined ? Boolean(rawDefaults.animateOnMap) : defDefaults.animateOnMap,
    zoneStatusPersistence: ['none', 'local', 'api'].includes(rawDefaults.zoneStatusPersistence)
      ? rawDefaults.zoneStatusPersistence
      : defDefaults.zoneStatusPersistence,
    localStorageKey:
      typeof rawDefaults.localStorageKey === 'string' && rawDefaults.localStorageKey.trim()
        ? rawDefaults.localStorageKey.trim()
        : defDefaults.localStorageKey,
    dracoDecoderPath: normalizeDracoDecoderPath(rawDefaults.dracoDecoderPath, defDefaults.dracoDecoderPath)
  }

  const rawModels = isPlainObject(src.models) ? src.models : DEFAULT_BUILDING_REGISTRY.models
  const models = {}
  for (const [modelId, m] of Object.entries(rawModels)) {
    if (!isPlainObject(m) || typeof m.glbUrl !== 'string' || !m.glbUrl.trim()) continue
    models[modelId] = {
      glbUrl: m.glbUrl.trim(),
      viewerConfigUrl: typeof m.viewerConfigUrl === 'string' && m.viewerConfigUrl.trim() ? m.viewerConfigUrl.trim() : ''
    }
  }
  if (Object.keys(models).length === 0) {
    Object.assign(models, DEFAULT_BUILDING_REGISTRY.models)
  }

  const rawBindings = Array.isArray(src.bindings) ? src.bindings : DEFAULT_BUILDING_REGISTRY.bindings
  const bindings = rawBindings
    .filter((b) => isPlainObject(b) && typeof b.modelId === 'string' && b.modelId.trim())
    .map((b, idx) => {
      const m = isPlainObject(b.match) ? b.match : {}
      const rawMap = isPlainObject(b.map) ? b.map : {}
      const rawFocus = isPlainObject(b.focus) ? b.focus : {}
      const rawEntry = isPlainObject(b.entry) ? b.entry : {}
      const projectIds = Array.isArray(m.projectIds)
        ? m.projectIds.map((id) => Number(id)).filter((id) => Number.isFinite(id))
        : []
      const rawPid = m.projectId !== null && m.projectId !== undefined && m.projectId !== '' ? Number(m.projectId) : null
      const projectId = rawPid !== null && Number.isFinite(rawPid) ? rawPid : null

      return {
        id: typeof b.id === 'string' && b.id.trim() ? b.id.trim() : `binding_${idx + 1}`,
        enabled: b.enabled !== false,
        match: {
          projectId,
          projectIds,
          projectCode: typeof m.projectCode === 'string' ? m.projectCode.trim() : '',
          projectName: typeof m.projectName === 'string' ? m.projectName.trim() : '',
          fallbackProjectName: typeof m.fallbackProjectName === 'string' ? m.fallbackProjectName.trim() : '',
          projectNameIncludes: typeof m.projectNameIncludes === 'string' ? m.projectNameIncludes.trim() : ''
        },
        modelId: b.modelId.trim(),
        displayName: typeof b.displayName === 'string' && b.displayName.trim() ? b.displayName.trim() : '',
        amapRenderMode:
          b.amapRenderMode === 'shared-gl'
            ? 'shared-gl'
            : b.amapRenderMode === 'overlay-canvas'
              ? 'overlay-canvas'
              : defaults.amapRenderMode,
        unitScaleMode:
          b.unitScaleMode === 'mercator'
            ? 'mercator'
            : b.unitScaleMode === 'meter'
              ? 'meter'
              : defaults.unitScaleMode,
        minAmapZoom: Math.max(3, Math.min(20, toFiniteNumber(b.minAmapZoom, defaults.minAmapZoom))),
        maxThreeDistanceKm: Math.max(0.05, toFiniteNumber(b.maxThreeDistanceKm, defaults.maxThreeDistanceKm)),
        hideMeshPrefixesOnMap: Array.isArray(b.hideMeshPrefixesOnMap)
          ? b.hideMeshPrefixesOnMap.map((s) => String(s)).filter(Boolean)
          : [...defaults.hideMeshPrefixesOnMap],
        animateOnMap: b.animateOnMap !== undefined ? Boolean(b.animateOnMap) : defaults.animateOnMap,
        dracoDecoderPath: normalizeDracoDecoderPath(b.dracoDecoderPath, defaults.dracoDecoderPath),
        map: {
          scale: Math.max(0.01, toFiniteNumber(rawMap.scale, 1.0)),
          headingDeg: toFiniteNumber(rawMap.headingDeg, 0),
          altitudeOffsetM: toFiniteNumber(rawMap.altitudeOffsetM, 0),
          offsetEastM: toFiniteNumber(rawMap.offsetEastM, 0),
          offsetNorthM: toFiniteNumber(rawMap.offsetNorthM, 0)
        },
        focus: {
          amapZoom: Math.max(3, Math.min(20, toFiniteNumber(rawFocus.amapZoom, 19.3))),
          threeDistanceKm: Math.max(0.02, toFiniteNumber(rawFocus.threeDistanceKm, 0.12)),
          pitchDeg: Math.max(2, Math.min(78, toFiniteNumber(rawFocus.pitchDeg, 60))),
          headingDeg: toFiniteNumber(rawFocus.headingDeg, -20)
        },
        entry: {
          popupButtonLabel:
            typeof rawEntry.popupButtonLabel === 'string' && rawEntry.popupButtonLabel.trim()
              ? rawEntry.popupButtonLabel.trim()
              : '3D 建筑分层',
          clickModelToOpen: rawEntry.clickModelToOpen !== false,
          flyBeforeOpenMs: Math.max(0, toFiniteNumber(rawEntry.flyBeforeOpenMs, 650)),
          zoomButtonUsesFocus: rawEntry.zoomButtonUsesFocus !== false
        }
      }
    })

  return {
    version: toFiniteNumber(src.version, 1),
    enabled: src.enabled !== false,
    defaults,
    bindings,
    models
  }
}

export function normalizeViewerConfig(raw) {
  const src = isPlainObject(raw) ? raw : {}
  const def = DEFAULT_VIEWER_CONFIG

  const ui = {
    ...def.ui,
    ...(isPlainObject(src.ui) ? src.ui : {})
  }
  const defaults = {
    ...def.defaults,
    ...(isPlainObject(src.defaults) ? src.defaults : {})
  }
  const naming = {
    ...def.naming,
    ...(isPlainObject(src.naming) ? src.naming : {})
  }

  const rawLayers = Array.isArray(src.layers) && src.layers.length > 0 ? src.layers : def.layers
  const layers = rawLayers
    .filter((l) => isPlainObject(l) && typeof l.key === 'string' && l.key.trim())
    .map((l) => ({
      key: l.key.trim(),
      label: typeof l.label === 'string' && l.label.trim() ? l.label.trim() : l.key.trim(),
      controller: typeof l.controller === 'string' && l.controller.trim() ? l.controller.trim() : '',
      explodeOffsetY: toFiniteNumber(l.explodeOffsetY, 0),
      meshTag: typeof l.meshTag === 'string' ? l.meshTag : '',
      meshPrefix: typeof l.meshPrefix === 'string' ? l.meshPrefix : '',
      defaultVisible: l.defaultVisible !== false
    }))

  const rawStatuses = isPlainObject(src.statuses) && Object.keys(src.statuses).length > 0 ? src.statuses : def.statuses
  const statuses = {}
  for (const [k, st] of Object.entries(rawStatuses)) {
    if (!isPlainObject(st)) continue
    const defSt = def.statuses[k] || def.statuses.NORMAL
    statuses[k] = {
      cn: typeof st.cn === 'string' && st.cn ? st.cn : defSt.cn,
      subtitle: typeof st.subtitle === 'string' && st.subtitle ? st.subtitle : `状态：${st.cn || defSt.cn}`,
      colorHex: typeof st.colorHex === 'string' && st.colorHex ? st.colorHex : defSt.colorHex,
      volColor: typeof st.volColor === 'string' || typeof st.volColor === 'number' ? st.volColor : defSt.volColor,
      volOpacity: Math.max(0, Math.min(1, toFiniteNumber(st.volOpacity, defSt.volOpacity))),
      edgeColor: typeof st.edgeColor === 'string' || typeof st.edgeColor === 'number' ? st.edgeColor : defSt.edgeColor,
      emissiveIntensity: Math.max(0, toFiniteNumber(st.emissiveIntensity, defSt.emissiveIntensity)),
      active: st.active !== undefined ? Boolean(st.active) : Boolean(defSt.active),
      pulse: isPlainObject(st.pulse)
        ? {
            base: toFiniteNumber(st.pulse.base, 1.25),
            amplitude: toFiniteNumber(st.pulse.amplitude, 0.45),
            speed: toFiniteNumber(st.pulse.speed, 3.0)
          }
        : null
    }
  }

  const fallbackStatusKey = statuses.NORMAL ? 'NORMAL' : Object.keys(statuses)[0] || 'NORMAL'
  const rawZones = Array.isArray(src.zones) && src.zones.length > 0 ? src.zones : def.zones
  const zones = rawZones
    .filter((z) => isPlainObject(z) && typeof z.id === 'string' && z.id.trim())
    .map((z) => ({
      id: z.id.trim(),
      name: typeof z.name === 'string' && z.name.trim() ? z.name.trim() : z.id.trim(),
      floor: typeof z.floor === 'string' ? z.floor : '',
      layerKey: typeof z.layerKey === 'string' ? z.layerKey : 'f1',
      defaultStatus: statuses[z.defaultStatus] ? z.defaultStatus : fallbackStatusKey,
      collapsedThreshold: toFiniteNumber(z.collapsedThreshold, 0.15),
      collapsedGuardLayerKey: typeof z.collapsedGuardLayerKey === 'string' ? z.collapsedGuardLayerKey : '',
      pins: Array.isArray(z.pins)
        ? z.pins
            .filter((p) => isPlainObject(p))
            .map((p, idx) => ({
              suffix: typeof p.suffix === 'string' && p.suffix ? p.suffix : `P${idx + 1}`,
              label: typeof p.label === 'string' ? p.label : z.name || z.id,
              layerKey: typeof p.layerKey === 'string' ? p.layerKey : z.layerKey || 'f1',
              role: ['layer', 'collapsed', 'always'].includes(p.role) ? p.role : 'always',
              position: toVec3Array(p.position, [0, 2, 0])
            }))
        : []
    }))

  const rawFloorPins = Array.isArray(src.floorPins) ? src.floorPins : def.floorPins
  const floorPins = rawFloorPins
    .filter((p) => isPlainObject(p) && typeof p.key === 'string')
    .map((p) => ({
      key: p.key,
      title: typeof p.title === 'string' ? p.title : p.key,
      sub: typeof p.sub === 'string' ? p.sub : '',
      accent: typeof p.accent === 'string' ? p.accent : '#38bdf8',
      layerKey: typeof p.layerKey === 'string' ? p.layerKey : 'f1',
      position: toVec3Array(p.position, [0, 2, 0]),
      clickMode: typeof p.clickMode === 'string' ? p.clickMode : 'EXPLODED'
    }))

  const rawModes = Array.isArray(src.displayModes) && src.displayModes.length > 0 ? src.displayModes : def.displayModes
  const displayModes = rawModes
    .filter((m) => isPlainObject(m) && typeof m.id === 'string' && m.id.trim())
    .map((m) => {
      const layerMap = {}
      const srcLayers = isPlainObject(m.layers) ? m.layers : {}
      for (const l of layers) {
        layerMap[l.key] = srcLayers[l.key] !== undefined ? Boolean(srcLayers[l.key]) : l.defaultVisible
      }
      return {
        id: m.id.trim(),
        label: typeof m.label === 'string' && m.label.trim() ? m.label.trim() : m.id.trim(),
        explode: Math.max(0, Math.min(1, toFiniteNumber(m.explode, 0))),
        layers: layerMap,
        camera: {
          pos: toVec3Array(m.camera?.pos, [-29, 23, 30]),
          target: toVec3Array(m.camera?.target, [2.2, 6.8, -0.4])
        }
      }
    })

  const scene = {
    ...def.scene,
    ...(isPlainObject(src.scene) ? src.scene : {})
  }
  const camera = {
    ...def.camera,
    ...(isPlainObject(src.camera) ? src.camera : {})
  }
  const controls = {
    ...def.controls,
    ...(isPlainObject(src.controls) ? src.controls : {})
  }
  const lights = Array.isArray(src.lights) && src.lights.length > 0 ? src.lights : def.lights
  const animation = {
    ...def.animation,
    ...(isPlainObject(src.animation) ? src.animation : {})
  }

  return {
    version: toFiniteNumber(src.version, 1),
    ui,
    defaults,
    naming,
    layers,
    statuses,
    zones,
    floorPins,
    displayModes,
    scene,
    camera,
    controls,
    lights,
    animation
  }
}

export function resolveProjectBinding(project, rawRegistry) {
  if (!project || typeof project !== 'object') return null
  const registry = rawRegistry && Array.isArray(rawRegistry.bindings) && rawRegistry.defaults
    ? rawRegistry
    : normalizeBuildingRegistry(rawRegistry)

  if (registry.enabled === false) return null

  const pid = project.projectId != null ? Number(project.projectId) : null
  const pCode = typeof project.projectCode === 'string' ? project.projectCode.trim() : ''
  const pName = typeof project.projectName === 'string' ? project.projectName.trim() : ''

  for (const b of registry.bindings) {
    if (!b || b.enabled === false) continue
    const model = registry.models?.[b.modelId]
    if (!model || !model.glbUrl) continue

    const m = b.match || {}
    const hasExplicitIds = m.projectId !== null || (Array.isArray(m.projectIds) && m.projectIds.length > 0)

    let matched = false
    if (hasExplicitIds) {
      if (pid !== null && Number.isFinite(pid)) {
        if (m.projectId !== null && pid === Number(m.projectId)) {
          matched = true
        } else if (Array.isArray(m.projectIds) && m.projectIds.includes(pid)) {
          matched = true
        }
      }
    } else if (m.projectCode && pCode && pCode === m.projectCode) {
      matched = true
    } else if ((m.projectName || m.fallbackProjectName) && pName) {
      const targetName = m.projectName || m.fallbackProjectName
      if (pName === targetName) {
        matched = true
      }
    } else if (m.projectNameIncludes && pName && pName.includes(m.projectNameIncludes)) {
      matched = true
    }

    if (matched) {
      return {
        ...b,
        model: { ...model }
      }
    }
  }

  return null
}

export function resolveMeshLayerKey(meshName, layers = []) {
  const name = String(meshName || '')
  for (const layer of layers) {
    if (layer?.meshTag && name.includes(layer.meshTag)) {
      return layer.key
    }
  }
  return null
}

export function resolveZonePinVisibility(zone, pin, { showAnnotations, statusActive, layerVis = {}, currentExplode = 1 } = {}) {
  if (!showAnnotations || !statusActive) return false

  const pins = Array.isArray(zone?.pins) ? zone.pins : []
  const hasCollapsedPin = pins.some((p) => p.role === 'collapsed')

  if (hasCollapsedPin) {
    const guardKey = zone.collapsedGuardLayerKey
    const guardVisible = guardKey ? layerVis[guardKey] !== false : true
    const layerPins = pins.filter((p) => p.role === 'layer')
    const visibleLayerPins = layerPins.filter((p) => layerVis[p.layerKey] !== false)

    // 单层隔离查看时，仅保留对应层标牌
    if (!guardVisible && visibleLayerPins.length > 0 && visibleLayerPins.length < layerPins.length) {
      return pin.role === 'layer' && layerVis[pin.layerKey] !== false
    }

    const threshold = Number.isFinite(Number(zone.collapsedThreshold)) ? Number(zone.collapsedThreshold) : 0.15
    if (currentExplode < threshold && guardVisible) {
      return pin.role === 'collapsed'
    }
    return pin.role === 'layer' && layerVis[pin.layerKey] !== false
  }

  const key = pin?.layerKey || zone?.layerKey
  return key ? layerVis[key] !== false : true
}

export function getDefaultZoneStatuses(viewerConfig) {
  const cfg = viewerConfig?.zones ? viewerConfig : normalizeViewerConfig(viewerConfig)
  const out = {}
  for (const z of cfg.zones) {
    out[z.id] = z.defaultStatus || 'NORMAL'
  }
  return out
}

export function mergeZoneStatuses(viewerConfig, overrides = null) {
  const cfg = viewerConfig?.zones ? viewerConfig : normalizeViewerConfig(viewerConfig)
  const base = getDefaultZoneStatuses(cfg)
  if (!isPlainObject(overrides)) return base
  for (const z of cfg.zones) {
    const candidate = overrides[z.id]
    if (typeof candidate === 'string' && cfg.statuses[candidate]) {
      base[z.id] = candidate
    }
  }
  return base
}

export function buildMapModelSpecs(projects, rawRegistry, viewerConfigsByModelId = {}, zoneStatusByBinding = {}) {
  const registry = rawRegistry && Array.isArray(rawRegistry.bindings) && rawRegistry.defaults
    ? rawRegistry
    : normalizeBuildingRegistry(rawRegistry)

  if (registry.enabled === false || !Array.isArray(projects)) return []

  const specs = []
  for (const project of projects) {
    if (!project || project.nodeType === 'GROUP') continue
    const rawLng = Number(project.longitude ?? project.lng)
    const rawLat = Number(project.latitude ?? project.lat)
    if (!Number.isFinite(rawLng) || !Number.isFinite(rawLat)) continue
    if (Math.abs(rawLng) < 1e-6 && Math.abs(rawLat) < 1e-6) continue

    const binding = resolveProjectBinding(project, registry)
    if (!binding) continue

    const rawViewer = viewerConfigsByModelId instanceof Map
      ? viewerConfigsByModelId.get(binding.modelId)
      : viewerConfigsByModelId?.[binding.modelId]
    const viewerConfig = rawViewer ? normalizeViewerConfig(rawViewer) : DEFAULT_VIEWER_CONFIG
    const overrides = zoneStatusByBinding instanceof Map
      ? zoneStatusByBinding.get(binding.id)
      : zoneStatusByBinding?.[binding.id]
    const zoneStatuses = mergeZoneStatuses(viewerConfig, overrides)
    const adjusted = offsetLngLatMeters(rawLng, rawLat, binding.map.offsetEastM, binding.map.offsetNorthM)

    specs.push({
      id: `${binding.id}:${project.projectId}`,
      bindingId: binding.id,
      modelId: binding.modelId,
      projectId: project.projectId,
      projectName: project.projectName || '',
      displayName: binding.displayName || viewerConfig.ui.title || project.projectName || '',
      lng: adjusted.lng,
      lat: adjusted.lat,
      glbUrl: binding.model.glbUrl,
      binding,
      viewerConfig,
      zoneStatuses
    })
  }
  return specs
}
