/**
 * GIS 底图瓦片源定义（天地图服务端代理缓存 + 直连 WMTS 兼容 + 离线兜底）
 */

export const DEFAULT_TIANDITU_PROXY_BASE = '/api/ops/map/tiles/tdt'

export const AMAP_BASEMAP_MODES = Object.freeze([
  {
    id: 'amap_darkblue',
    label: '高德 3D 极夜蓝',
    mapStyle: 'amap://styles/darkblue',
    isDark: true,
    isSatellite: false
  },
  {
    id: 'amap_dark',
    label: '高德 3D 幻影黑',
    mapStyle: 'amap://styles/dark',
    isDark: true,
    isSatellite: false
  },
  {
    id: 'amap_normal',
    label: '高德 3D 标准城市',
    mapStyle: 'amap://styles/normal',
    isDark: false,
    isSatellite: false
  },
  {
    id: 'amap_satellite',
    label: '高德 3D 卫星影像',
    mapStyle: 'amap://styles/darkblue',
    isDark: true,
    isSatellite: true
  }
])

export const BASEMAP_MODES = Object.freeze([
  { id: 'satellite', label: '天地图影像', requiresTk: true },
  { id: 'vector', label: '天地图矢量', requiresTk: true },
  { id: 'darkvec', label: '深蓝矢量', requiresTk: true },
  { id: 'offline', label: '离线底图', requiresTk: false }
])

const AMAP_MODE_MAP = new Map(AMAP_BASEMAP_MODES.map((m) => [m.id, m]))
const TIANDITU_MODES = new Set(BASEMAP_MODES.map((m) => m.id))

export function isAmapBasemap(mode) {
  return AMAP_MODE_MAP.has(String(mode || '').trim())
}

export function getAmapBasemapMeta(mode) {
  return AMAP_MODE_MAP.get(String(mode || '').trim()) || AMAP_BASEMAP_MODES[0]
}

/**
 * 解析天地图瓦片源参数（兼容字符串 tk 与运行时配置对象）
 */
export function normalizeTiandituTileSource(sourceOrTk) {
  if (typeof sourceOrTk === 'string') {
    const cleanTk = sourceOrTk.trim()
    return {
      configured: cleanTk.length > 0,
      proxyEnabled: false,
      tileProxyBase: '',
      tk: cleanTk
    }
  }
  if (!sourceOrTk || typeof sourceOrTk !== 'object') {
    return {
      configured: false,
      proxyEnabled: false,
      tileProxyBase: '',
      tk: ''
    }
  }
  const tk = typeof sourceOrTk.tk === 'string'
    ? sourceOrTk.tk.trim()
    : (typeof sourceOrTk.tiandituTk === 'string' ? sourceOrTk.tiandituTk.trim() : '')
  const tileProxyBase = typeof sourceOrTk.tileProxyBase === 'string'
    ? sourceOrTk.tileProxyBase.trim().replace(/\/+$/, '')
    : ''
  const proxyEnabled = Boolean(sourceOrTk.proxyEnabled && tileProxyBase)
  const flag = sourceOrTk.configured ?? sourceOrTk.enabled ?? (proxyEnabled || tk.length > 0)
  const configured = Boolean(flag) && (proxyEnabled || tk.length > 0)
  return {
    configured,
    proxyEnabled: configured && proxyEnabled,
    tileProxyBase: configured && proxyEnabled ? tileProxyBase : '',
    tk: configured ? tk : ''
  }
}

/**
 * 构建同源服务端瓦片代理 URL 模板
 */
export function buildProxyTileUrl(layer, proxyBase = DEFAULT_TIANDITU_PROXY_BASE) {
  const cleanLayer = String(layer || 'img').trim().toLowerCase()
  const base = typeof proxyBase === 'string' && proxyBase.trim()
    ? proxyBase.trim().replace(/\/+$/, '')
    : DEFAULT_TIANDITU_PROXY_BASE
  return `${base}/${encodeURIComponent(cleanLayer)}/{z}/{x}/{y}`
}

/**
 * 构建天地图 Web 墨卡托 (TILEMATRIXSET=w) WMTS 瓦片 URL 模板
 * 返回的模板包含 {z}, {x}, {y} 占位符，适配 XYZTilesOverlay
 */
export function buildTiandituWmtsUrl(layer, tk, subdomain = '0') {
  const cleanLayer = String(layer || 'img').trim()
  const cleanTk = typeof tk === 'string' ? tk.trim() : ''
  const sub = String(subdomain ?? '0').trim() || '0'
  if (!cleanTk) {
    return ''
  }
  return (
    `https://t${sub}.tianditu.gov.cn/${cleanLayer}_w/wmts` +
    `?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0` +
    `&LAYER=${encodeURIComponent(cleanLayer)}&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles` +
    `&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&tk=${encodeURIComponent(cleanTk)}`
  )
}

/**
 * 根据请求的底图模式、高德配置与天地图配置决定最终生效模式（高德 3D -> 天地图 -> 离线自动降级）
 */
export function resolveEffectiveBasemap(requestedMode, sourceOrTk, amapSource = null) {
  const mode = String(requestedMode || '').trim()
  const amapReady = Boolean(
    amapSource &&
    amapSource.configured &&
    typeof amapSource.amapKey === 'string' &&
    amapSource.amapKey.trim().length > 0
  )
  const tdtSource = normalizeTiandituTileSource(sourceOrTk)
  const tdtReady = Boolean(tdtSource.configured)

  if (AMAP_MODE_MAP.has(mode)) {
    if (amapReady) return mode
    if (tdtReady) {
      if (mode === 'amap_satellite') return 'satellite'
      if (mode === 'amap_normal') return 'vector'
      return 'darkvec'
    }
    return 'offline'
  }

  if (mode === 'offline') {
    return 'offline'
  }

  if (TIANDITU_MODES.has(mode)) {
    return tdtReady ? mode : 'offline'
  }

  if (amapReady) return 'amap_darkblue'
  if (tdtReady) return 'satellite'
  return 'offline'
}

/**
 * 解析当前生效模式对应的天地图底图与注记图层配置（代理模式优先）
 */
export function resolveTiandituLayerPair(mode, sourceOrTk) {
  const source = normalizeTiandituTileSource(sourceOrTk)
  const effective = resolveEffectiveBasemap(mode, source)
  if (effective === 'offline') {
    return null
  }
  const isVector = effective === 'vector' || effective === 'darkvec'
  const baseLayer = isVector ? 'vec' : 'img'
  const labelLayer = isVector ? 'cva' : 'cia'

  if (source.proxyEnabled) {
    return {
      mode: effective,
      isProxy: true,
      baseUrl: buildProxyTileUrl(baseLayer, source.tileProxyBase),
      labelUrl: buildProxyTileUrl(labelLayer, source.tileProxyBase),
      darkTint: effective === 'darkvec'
    }
  }

  return {
    mode: effective,
    isProxy: false,
    baseUrl: buildTiandituWmtsUrl(baseLayer, source.tk, '0'),
    labelUrl: buildTiandituWmtsUrl(labelLayer, source.tk, '1'),
    darkTint: effective === 'darkvec'
  }
}
