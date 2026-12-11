/**
 * 地图配置规范化与展示模式判定工具
 */

export function normalizeRuntimeMapConfig(raw) {
  const amapKey = typeof raw?.amapKey === 'string' ? raw.amapKey.trim() : ''
  const amapSecurityCode = typeof raw?.amapSecurityCode === 'string' ? raw.amapSecurityCode.trim() : ''
  const rawFlag = raw?.configured ?? raw?.enabled
  const configured = Boolean(rawFlag) && amapKey.length > 0

  return {
    provider: 'AMAP',
    configured,
    enabled: configured,
    amapKey: configured ? amapKey : '',
    amapSecurityCode: configured ? amapSecurityCode : ''
  }
}

export function resolveEffectiveMapMode(requestedMode, configured) {
  if (configured === true && requestedMode === 'amap') {
    return 'amap'
  }
  return 'builtin'
}

export function maskAmapKey(raw) {
  const trimmed = typeof raw === 'string' ? raw.trim() : ''
  if (!trimmed) {
    return ''
  }
  if (trimmed.length <= 8) {
    return '****'
  }
  return `${trimmed.slice(0, 4)}****${trimmed.slice(-4)}`
}

export function normalizeTiandituRuntimeConfig(raw) {
  const source = raw?.tianditu && typeof raw.tianditu === 'object' ? raw.tianditu : raw
  const rawTk = typeof source?.tk === 'string'
    ? source.tk
    : (typeof source?.tiandituTk === 'string' ? source.tiandituTk : '')
  const tk = rawTk.trim()
  const rawProxyBase = typeof source?.tileProxyBase === 'string' ? source.tileProxyBase.trim() : ''
  const proxyEnabled = Boolean(source?.proxyEnabled && rawProxyBase)
  const rawFlag = source?.configured ?? source?.enabled
  const configured = Boolean(rawFlag) && (proxyEnabled || tk.length > 0)

  return {
    provider: 'TIANDITU',
    configured,
    enabled: configured,
    proxyEnabled: configured && proxyEnabled,
    tileProxyBase: configured && proxyEnabled ? rawProxyBase : '',
    tk: configured ? tk : ''
  }
}

export const GIS_HEADER_DISPLAY_OPTIONS = Object.freeze([
  { value: 'BIG_SCREEN_ONLY', label: '仅全屏大屏显示' },
  { value: 'ALWAYS', label: '始终显示' },
  { value: 'NEVER', label: '隐藏' }
])

export const GIS_KPI_CARD_OPTIONS = Object.freeze([
  { id: 'PROJECT_TOTAL', label: '项目总数' },
  { id: 'PV_CAP', label: '光伏总装机' },
  { id: 'ESS_AND_GEN', label: '储能与年发电' },
  { id: 'ANNUAL_LOAD', label: '年总用电负荷' },
  { id: 'ANNUAL_SAVINGS', label: '年总节费收益' },
  { id: 'SURVEY_AND_HEALTH', label: '收资与质量健康' }
])

export const GIS_METRIC_MODE_OPTIONS = Object.freeze([
  { id: 'MARKER', label: '点位聚合' },
  { id: 'PV_CAP', label: '光伏装机' },
  { id: 'ESS_CAP', label: '储能容量' },
  { id: 'ANNUAL_LOAD', label: '年用电量' },
  { id: 'ANNUAL_SAVINGS', label: '年节费收益' }
])

export const GIS_QUICK_LINK_OPTIONS = Object.freeze([
  { id: 'SURVEY', label: '收资表', path: '/project/survey', perm: ['loadsim:survey:view', 'loadsim:project:list'] },
  { id: 'SIM_8760', label: '8760模拟', path: '/loadsim/simulation-8760', perm: 'loadsim:sim:list' },
  { id: 'ROOFTOP_PV', label: '屋顶光伏', path: '/loadsim/rooftop-pv', perm: ['loadsim:rooftop:view', 'loadsim:pvstorage:view'] },
  { id: 'PV_STORAGE', label: '光储测算', path: '/loadsim/pv-storage', perm: 'loadsim:pvstorage:view' },
  { id: 'TREE_SUMMARY', label: '综合汇总', path: '/loadsim/tree-summary', perm: 'loadsim:project:summary' },
  { id: 'DATA_QUALITY', label: '数据质量', path: '/loadsim/data-quality', perm: 'loadsim:quality:list' },
  { id: 'SCADA_CANVAS', label: '组态画布', path: '/scada-canvas', perm: 'loadsim:scada:view' },
  { id: 'STREETLIGHT_SURVEY', label: '路灯台账', path: '/streetlight/survey-manage', perm: 'loadsim:streetlight:view' },
  { id: 'STREETLIGHT_DASHBOARD', label: '路灯看板', path: '/streetlight/dashboard', perm: 'loadsim:streetlight:view' }
])

export const GIS_REFRESH_OPTIONS = Object.freeze([
  { value: 0, label: '关闭自动刷新' },
  { value: 30, label: '每 30 秒刷新' },
  { value: 60, label: '每 60 秒刷新' },
  { value: 120, label: '每 2 分钟刷新' },
  { value: 300, label: '每 5 分钟刷新' }
])

export const DEFAULT_GIS_HOME_CONFIG = Object.freeze({
  headerDisplayMode: 'BIG_SCREEN_ONLY',
  screenTitle: '全域综合能源数字孪生驾驶舱',
  screenSubtitle: 'GIS · 8760 时序仿真 · 光储协同',
  showLiveClock: true,
  defaultBasemap: 'amap_darkblue',
  defaultMetricMode: 'MARKER',
  defaultPitchDeg: 48,
  autoFitProjects: true,
  defaultCenterLng: 105.0,
  defaultCenterLat: 36.2,
  defaultDistanceKm: 4500,
  defaultActiveProvince: '',
  defaultClusterEnabled: true,
  defaultLabelsVisible: true,
  defaultFlylinesVisible: true,
  showProvinceBoundaries: true,
  showBuildings3D: true,
  showTerrain3D: false,
  showKpiBar: true,
  enabledKpiCards: ['PROJECT_TOTAL', 'PV_CAP', 'ESS_AND_GEN', 'SURVEY_AND_HEALTH'],
  showDimensionBar: true,
  enabledMetricModes: ['MARKER', 'PV_CAP', 'ESS_CAP', 'ANNUAL_LOAD', 'ANNUAL_SAVINGS'],
  showProvincePanel: true,
  provinceTopN: 5,
  showProjectDrawer: true,
  defaultDrawerCollapsed: false,
  showNavToolbar: true,
  showCoordReadout: true,
  popupShowStats: true,
  popupShowEnergy: true,
  enabledQuickLinks: ['SURVEY', 'SIM_8760', 'ROOFTOP_PV', 'PV_STORAGE'],
  autoRefreshSeconds: 0
})

const ALLOWED_HEADER_DISPLAY_MODES = new Set(GIS_HEADER_DISPLAY_OPTIONS.map((o) => o.value))
const ALLOWED_BASEMAPS = new Set([
  'amap_darkblue',
  'amap_dark',
  'amap_normal',
  'amap_satellite',
  'satellite',
  'vector',
  'darkvec',
  'offline'
])
const ALLOWED_METRIC_MODES = new Set(GIS_METRIC_MODE_OPTIONS.map((o) => o.id))
const ALLOWED_KPI_CARDS = new Set(GIS_KPI_CARD_OPTIONS.map((o) => o.id))
const ALLOWED_QUICK_LINKS = new Set(GIS_QUICK_LINK_OPTIONS.map((o) => o.id))

function parseBoolWithFallback(val, fallback) {
  if (val === undefined || val === null) return fallback
  if (typeof val === 'boolean') return val
  if (typeof val === 'number') return val !== 0
  const s = String(val).trim().toLowerCase()
  if (s === 'false' || s === '0') return false
  if (s === 'true' || s === '1') return true
  return fallback
}

function clampNumber(val, min, max, fallback) {
  if (val === undefined || val === null || val === '') return fallback
  const n = Number(val)
  if (!Number.isFinite(n)) return fallback
  return Math.max(min, Math.min(max, n))
}

function normalizeIdList(raw, allowedSet, defaults, allowEmpty = false) {
  if (!Array.isArray(raw)) {
    return [...defaults]
  }
  const out = []
  const seen = new Set()
  for (const item of raw) {
    if (item == null) continue
    const s = String(item).trim()
    if (allowedSet.has(s) && !seen.has(s)) {
      seen.add(s)
      out.push(s)
    }
  }
  if (out.length === 0 && !allowEmpty) {
    return [...defaults]
  }
  return out
}

export function normalizeGisHomeConfig(raw) {
  const source = raw?.gisHome && typeof raw.gisHome === 'object'
    ? raw.gisHome
    : (raw?.config && typeof raw.config === 'object' ? raw.config : (raw && typeof raw === 'object' ? raw : {}))

  const headerDisplayMode = ALLOWED_HEADER_DISPLAY_MODES.has(String(source.headerDisplayMode || '').trim())
    ? String(source.headerDisplayMode).trim()
    : DEFAULT_GIS_HOME_CONFIG.headerDisplayMode

  const rawTitle = typeof source.screenTitle === 'string' ? source.screenTitle.trim() : ''
  const screenTitle = rawTitle
    ? rawTitle.slice(0, 64)
    : DEFAULT_GIS_HOME_CONFIG.screenTitle

  const hasSubtitle = Object.prototype.hasOwnProperty.call(source, 'screenSubtitle') && source.screenSubtitle != null
  const screenSubtitle = hasSubtitle
    ? String(source.screenSubtitle).trim().slice(0, 96)
    : DEFAULT_GIS_HOME_CONFIG.screenSubtitle

  const defaultBasemap = ALLOWED_BASEMAPS.has(String(source.defaultBasemap || '').trim())
    ? String(source.defaultBasemap).trim()
    : DEFAULT_GIS_HOME_CONFIG.defaultBasemap

  const enabledMetricModes = normalizeIdList(
    source.enabledMetricModes,
    ALLOWED_METRIC_MODES,
    DEFAULT_GIS_HOME_CONFIG.enabledMetricModes,
    false
  )

  let defaultMetricMode = ALLOWED_METRIC_MODES.has(String(source.defaultMetricMode || '').trim())
    ? String(source.defaultMetricMode).trim()
    : DEFAULT_GIS_HOME_CONFIG.defaultMetricMode
  if (!enabledMetricModes.includes(defaultMetricMode)) {
    defaultMetricMode = enabledMetricModes[0]
  }

  const enabledKpiCards = normalizeIdList(
    source.enabledKpiCards,
    ALLOWED_KPI_CARDS,
    DEFAULT_GIS_HOME_CONFIG.enabledKpiCards,
    false
  )

  const enabledQuickLinks = normalizeIdList(
    source.enabledQuickLinks,
    ALLOWED_QUICK_LINKS,
    DEFAULT_GIS_HOME_CONFIG.enabledQuickLinks,
    true
  )

  const rawRefresh = Math.round(clampNumber(source.autoRefreshSeconds, 0, 3600, DEFAULT_GIS_HOME_CONFIG.autoRefreshSeconds))
  const autoRefreshSeconds = rawRefresh === 0 ? 0 : Math.max(15, rawRefresh)

  return {
    headerDisplayMode,
    screenTitle,
    screenSubtitle,
    showLiveClock: parseBoolWithFallback(source.showLiveClock, DEFAULT_GIS_HOME_CONFIG.showLiveClock),
    defaultBasemap,
    defaultMetricMode,
    defaultPitchDeg: Math.round(clampNumber(source.defaultPitchDeg, 0, 75, DEFAULT_GIS_HOME_CONFIG.defaultPitchDeg)),
    autoFitProjects: parseBoolWithFallback(source.autoFitProjects, DEFAULT_GIS_HOME_CONFIG.autoFitProjects),
    defaultCenterLng: Math.round(clampNumber(source.defaultCenterLng, -180, 180, DEFAULT_GIS_HOME_CONFIG.defaultCenterLng) * 1e6) / 1e6,
    defaultCenterLat: Math.round(clampNumber(source.defaultCenterLat, -85, 85, DEFAULT_GIS_HOME_CONFIG.defaultCenterLat) * 1e6) / 1e6,
    defaultDistanceKm: Math.round(clampNumber(source.defaultDistanceKm, 1, 10000, DEFAULT_GIS_HOME_CONFIG.defaultDistanceKm) * 100) / 100,
    defaultActiveProvince: typeof source.defaultActiveProvince === 'string'
      ? source.defaultActiveProvince.trim().slice(0, 32)
      : DEFAULT_GIS_HOME_CONFIG.defaultActiveProvince,
    defaultClusterEnabled: parseBoolWithFallback(source.defaultClusterEnabled, DEFAULT_GIS_HOME_CONFIG.defaultClusterEnabled),
    defaultLabelsVisible: parseBoolWithFallback(source.defaultLabelsVisible, DEFAULT_GIS_HOME_CONFIG.defaultLabelsVisible),
    defaultFlylinesVisible: parseBoolWithFallback(source.defaultFlylinesVisible, DEFAULT_GIS_HOME_CONFIG.defaultFlylinesVisible),
    showProvinceBoundaries: parseBoolWithFallback(source.showProvinceBoundaries, DEFAULT_GIS_HOME_CONFIG.showProvinceBoundaries),
    showBuildings3D: parseBoolWithFallback(source.showBuildings3D, DEFAULT_GIS_HOME_CONFIG.showBuildings3D),
    showTerrain3D: parseBoolWithFallback(source.showTerrain3D, DEFAULT_GIS_HOME_CONFIG.showTerrain3D),
    showKpiBar: parseBoolWithFallback(source.showKpiBar, DEFAULT_GIS_HOME_CONFIG.showKpiBar),
    enabledKpiCards,
    showDimensionBar: parseBoolWithFallback(source.showDimensionBar, DEFAULT_GIS_HOME_CONFIG.showDimensionBar),
    enabledMetricModes,
    showProvincePanel: parseBoolWithFallback(source.showProvincePanel, DEFAULT_GIS_HOME_CONFIG.showProvincePanel),
    provinceTopN: Math.round(clampNumber(source.provinceTopN, 3, 10, DEFAULT_GIS_HOME_CONFIG.provinceTopN)),
    showProjectDrawer: parseBoolWithFallback(source.showProjectDrawer, DEFAULT_GIS_HOME_CONFIG.showProjectDrawer),
    defaultDrawerCollapsed: parseBoolWithFallback(source.defaultDrawerCollapsed, DEFAULT_GIS_HOME_CONFIG.defaultDrawerCollapsed),
    showNavToolbar: parseBoolWithFallback(source.showNavToolbar, DEFAULT_GIS_HOME_CONFIG.showNavToolbar),
    showCoordReadout: parseBoolWithFallback(source.showCoordReadout, DEFAULT_GIS_HOME_CONFIG.showCoordReadout),
    popupShowStats: parseBoolWithFallback(source.popupShowStats, DEFAULT_GIS_HOME_CONFIG.popupShowStats),
    popupShowEnergy: parseBoolWithFallback(source.popupShowEnergy, DEFAULT_GIS_HOME_CONFIG.popupShowEnergy),
    enabledQuickLinks,
    autoRefreshSeconds
  }
}
