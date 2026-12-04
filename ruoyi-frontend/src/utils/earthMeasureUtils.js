/**
 * 谷歌地球同源卫星影像投影、瓦片金字塔与屋顶大地测量计算工具（纯 ES Module，零第三方依赖）
 * 支持 EPSG:3857 Web Mercator 投影、WGS-84 / GCJ-02 像素级无缝纠偏、
 * 3 点定向矩形（L × W）、折线测距与多边形面积测算。
 */

import {
  wgs84ToGcj02,
  gcj02ToWgs84Exact,
  haversineMeters,
  parseCoordPairText
} from './coordTransform.js'

export const TILE_SIZE = 256
export const MAX_MERCATOR_LAT = 85.05112878
const EARTH_EQUATOR_CIRCUMFERENCE_M = 40075016.68557849
const DEG_TO_RAD = Math.PI / 180
const RAD_TO_DEG = 180 / Math.PI

export const EARTH_TILE_SOURCES = [
  {
    id: 'google_sat',
    name: 'Google 卫星',
    fullName: 'Google 卫星影像（谷歌地球同源）',
    crs: 'WGS-84',
    minZoom: 3,
    maxNativeZoom: 21,
    maxZoom: 23,
    subdomains: ['0', '1', '2', '3'],
    urlTemplate: 'https://mt{s}.google.com/vt/lyrs=s&x={x}&y={y}&z={z}',
    overlayUrlTemplate: null,
    requiresGlobalNet: true,
    attribution: 'Google Satellite'
  },
  {
    id: 'google_hybrid',
    name: 'Google 混合',
    fullName: 'Google 卫星 + 地名路网',
    crs: 'WGS-84',
    minZoom: 3,
    maxNativeZoom: 21,
    maxZoom: 23,
    subdomains: ['0', '1', '2', '3'],
    urlTemplate: 'https://mt{s}.google.com/vt/lyrs=y&hl=zh-CN&x={x}&y={y}&z={z}',
    overlayUrlTemplate: null,
    requiresGlobalNet: true,
    attribution: 'Google Hybrid'
  },
  {
    id: 'esri_sat',
    name: 'Esri 高清卫星',
    fullName: 'Esri World Imagery 高清卫星（免翻墙）',
    crs: 'WGS-84',
    minZoom: 3,
    maxNativeZoom: 19,
    maxZoom: 23,
    subdomains: [],
    urlTemplate: 'https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}',
    overlayUrlTemplate: null,
    requiresGlobalNet: false,
    attribution: 'Esri World Imagery'
  },
  {
    id: 'amap_sat',
    name: '高德卫星',
    fullName: '高德高清卫星影像（国内直连）',
    crs: 'GCJ-02',
    minZoom: 3,
    maxNativeZoom: 18,
    maxZoom: 22,
    subdomains: ['1', '2', '3', '4'],
    urlTemplate: 'https://webst0{s}.is.autonavi.com/appmaptile?style=6&x={x}&y={y}&z={z}',
    overlayUrlTemplate: 'https://webst0{s}.is.autonavi.com/appmaptile?style=8&x={x}&y={y}&z={z}',
    requiresGlobalNet: false,
    attribution: '高德卫星影像'
  }
]

export const EARTH_CITY_PRESETS = [
  { key: 'beijing', province: '北京市', city: '北京市', lon: 116.4074, lat: 39.9042, zoom: 17 },
  { key: 'shanghai', province: '上海市', city: '上海市', lon: 121.4737, lat: 31.2304, zoom: 17 },
  { key: 'guangzhou', province: '广东省', city: '广州市', lon: 113.2644, lat: 23.1291, zoom: 17 },
  { key: 'shenzhen', province: '广东省', city: '深圳市', lon: 114.0579, lat: 22.5431, zoom: 17 },
  { key: 'hangzhou', province: '浙江省', city: '杭州市', lon: 120.1551, lat: 30.2741, zoom: 17 },
  { key: 'nanjing', province: '江苏省', city: '南京市', lon: 118.7969, lat: 32.0603, zoom: 17 },
  { key: 'chengdu', province: '四川省', city: '成都市', lon: 104.0668, lat: 30.5728, zoom: 17 },
  { key: 'wuhan', province: '湖北省', city: '武汉市', lon: 114.3055, lat: 30.5928, zoom: 17 },
  { key: 'xian', province: '陕西省', city: '西安市', lon: 108.9398, lat: 34.3416, zoom: 17 },
  { key: 'zhengzhou', province: '河南省', city: '郑州市', lon: 113.6254, lat: 34.7466, zoom: 17 },
  { key: 'jinan', province: '山东省', city: '济南市', lon: 117.1201, lat: 36.6512, zoom: 17 },
  { key: 'shenyang', province: '辽宁省', city: '沈阳市', lon: 123.4315, lat: 41.8057, zoom: 17 },
  { key: 'harbin', province: '黑龙江省', city: '哈尔滨市', lon: 126.535, lat: 45.8038, zoom: 17 },
  { key: 'hohhot', province: '内蒙古自治区', city: '呼和浩特市', lon: 111.7492, lat: 40.8426, zoom: 17 },
  { key: 'baotou', province: '内蒙古自治区', city: '包头市', lon: 109.8404, lat: 40.6574, zoom: 17 },
  { key: 'ordos', province: '内蒙古自治区', city: '鄂尔多斯市', lon: 109.7813, lat: 39.6083, zoom: 17 },
  { key: 'wulatehouqi', province: '内蒙古自治区', city: '乌拉特后旗', lon: 107.0714, lat: 41.0846, zoom: 17 },
  { key: 'lanzhou', province: '甘肃省', city: '兰州市', lon: 103.8343, lat: 36.0611, zoom: 17 },
  { key: 'urumqi', province: '新疆维吾尔自治区', city: '乌鲁木齐市', lon: 87.6168, lat: 43.8256, zoom: 17 },
  { key: 'lhasa', province: '西藏自治区', city: '拉萨市', lon: 91.1, lat: 29.65, zoom: 17 }
]

export function getEarthTileSource(sourceId) {
  const resolvedId = sourceId === 'wxno_web' ? 'esri_sat' : sourceId
  return EARTH_TILE_SOURCES.find((s) => s.id === resolvedId) || EARTH_TILE_SOURCES[0]
}

export function clampLat(lat) {
  const n = Number(lat)
  if (!Number.isFinite(n)) return 0
  return Math.max(-MAX_MERCATOR_LAT, Math.min(MAX_MERCATOR_LAT, n))
}

export function normalizeLng(lng) {
  const n = Number(lng)
  if (!Number.isFinite(n)) return 0
  const wrapped = ((n + 180) % 360 + 360) % 360 - 180
  return wrapped === -180 && n > 0 ? 180 : wrapped
}

export function wgs84ToDisplayLngLat(lng, lat, crs = 'WGS-84') {
  const nLng = Number(lng)
  const nLat = Number(lat)
  if (String(crs || 'WGS-84').toUpperCase() === 'GCJ-02') {
    return wgs84ToGcj02(nLng, nLat)
  }
  return [nLng, nLat]
}

export function displayToWgs84LngLat(lng, lat, crs = 'WGS-84') {
  const nLng = Number(lng)
  const nLat = Number(lat)
  if (String(crs || 'WGS-84').toUpperCase() === 'GCJ-02') {
    return gcj02ToWgs84Exact(nLng, nLat)
  }
  return [nLng, nLat]
}

/**
 * Web Mercator 经纬度 -> 世界像素坐标 (zoom 级)
 */
export function lngLatToWorldPx(lng, lat, zoom) {
  const scale = TILE_SIZE * Math.pow(2, zoom)
  const safeLat = clampLat(lat)
  const sinLat = Math.sin(safeLat * DEG_TO_RAD)
  const x = ((normalizeLng(lng) + 180) / 360) * scale
  const y = (0.5 - Math.log((1 + sinLat) / (1 - sinLat)) / (4 * Math.PI)) * scale
  return { x, y }
}

/**
 * Web Mercator 世界像素坐标 -> 经纬度
 */
export function worldPxToLngLat(x, y, zoom) {
  const scale = TILE_SIZE * Math.pow(2, zoom)
  const lng = (x / scale) * 360 - 180
  const n = Math.PI - (2 * Math.PI * y) / scale
  const lat = RAD_TO_DEG * Math.atan(0.5 * (Math.exp(n) - Math.exp(-n)))
  return {
    lng: normalizeLng(lng),
    lat: clampLat(lat)
  }
}

/**
 * WGS-84 经纬度 -> 屏幕像素坐标（自动依据底图坐标系纠偏，确保切换底图时屋顶位置像素锁定）
 */
export function wgs84ToScreenPx(lng, lat, viewport) {
  const crs = viewport?.crs || 'WGS-84'
  const [cLng, cLat] = wgs84ToDisplayLngLat(viewport.centerLng, viewport.centerLat, crs)
  const [pLng, pLat] = wgs84ToDisplayLngLat(lng, lat, crs)
  const centerWorld = lngLatToWorldPx(cLng, cLat, viewport.zoom)
  const ptWorld = lngLatToWorldPx(pLng, pLat, viewport.zoom)
  return {
    x: viewport.width / 2 + (ptWorld.x - centerWorld.x),
    y: viewport.height / 2 + (ptWorld.y - centerWorld.y)
  }
}

/**
 * 屏幕像素坐标 -> WGS-84 经纬度
 */
export function screenPxToWgs84(screenX, screenY, viewport) {
  const crs = viewport?.crs || 'WGS-84'
  const [cLng, cLat] = wgs84ToDisplayLngLat(viewport.centerLng, viewport.centerLat, crs)
  const centerWorld = lngLatToWorldPx(cLng, cLat, viewport.zoom)
  const targetWorldX = centerWorld.x + (screenX - viewport.width / 2)
  const targetWorldY = centerWorld.y + (screenY - viewport.height / 2)
  const disp = worldPxToLngLat(targetWorldX, targetWorldY, viewport.zoom)
  const [wgsLng, wgsLat] = displayToWgs84LngLat(disp.lng, disp.lat, crs)
  return {
    lng: normalizeLng(wgsLng),
    lat: clampLat(wgsLat)
  }
}

/**
 * 以指定屏幕锚点为中心缩放至 nextZoom，返回保持锚点地理坐标不动的新中心点（WGS-84）
 */
export function computeZoomedCenter(viewport, anchorScreenX, anchorScreenY, nextZoom) {
  const crs = viewport?.crs || 'WGS-84'
  const anchorWgs = screenPxToWgs84(anchorScreenX, anchorScreenY, viewport)
  const [aLng, aLat] = wgs84ToDisplayLngLat(anchorWgs.lng, anchorWgs.lat, crs)
  const anchorWorldNext = lngLatToWorldPx(aLng, aLat, nextZoom)
  const nextCenterWorldX = anchorWorldNext.x - (anchorScreenX - viewport.width / 2)
  const nextCenterWorldY = anchorWorldNext.y - (anchorScreenY - viewport.height / 2)
  const dispCenter = worldPxToLngLat(nextCenterWorldX, nextCenterWorldY, nextZoom)
  const [wgsLng, wgsLat] = displayToWgs84LngLat(dispCenter.lng, dispCenter.lat, crs)
  return {
    centerLng: normalizeLng(wgsLng),
    centerLat: clampLat(wgsLat)
  }
}

export function buildTileUrl(source, z, x, y, useOverlay = false) {
  const template = useOverlay ? source?.overlayUrlTemplate : source?.urlTemplate
  if (!template) return null
  const gridCount = Math.pow(2, z)
  if (y < 0 || y >= gridCount) return null
  const wrappedX = ((x % gridCount) + gridCount) % gridCount
  const subs = Array.isArray(source.subdomains) ? source.subdomains : []
  const sub = subs.length > 0 ? subs[Math.abs(wrappedX + y) % subs.length] : ''
  return template
    .replace('{s}', sub)
    .replace('{x}', String(wrappedX))
    .replace('{y}', String(y))
    .replace('{z}', String(z))
}

function buildTilesForZoomLevel(viewport, source, tileZoom, { extraMargin = 1, showOverlay = false } = {}) {
  const crs = source?.crs || 'WGS-84'
  const [cLng, cLat] = wgs84ToDisplayLngLat(viewport.centerLng, viewport.centerLat, crs)
  const centerWorldAtTileZ = lngLatToWorldPx(cLng, cLat, tileZoom)
  const scaleFactor = Math.pow(2, viewport.zoom - tileZoom)
  const tileSizePx = TILE_SIZE * scaleFactor
  const gridCount = Math.pow(2, tileZoom)

  const halfWWorld = viewport.width / 2 / scaleFactor
  const halfHWorld = viewport.height / 2 / scaleFactor

  const minTileX = Math.floor((centerWorldAtTileZ.x - halfWWorld) / TILE_SIZE) - extraMargin
  const maxTileX = Math.floor((centerWorldAtTileZ.x + halfWWorld) / TILE_SIZE) + extraMargin
  const minTileY = Math.max(0, Math.floor((centerWorldAtTileZ.y - halfHWorld) / TILE_SIZE) - extraMargin)
  const maxTileY = Math.min(
    gridCount - 1,
    Math.floor((centerWorldAtTileZ.y + halfHWorld) / TILE_SIZE) + extraMargin
  )

  const tiles = []
  for (let ty = minTileY; ty <= maxTileY; ty++) {
    for (let tx = minTileX; tx <= maxTileX; tx++) {
      const url = buildTileUrl(source, tileZoom, tx, ty, false)
      if (!url) continue
      const left = viewport.width / 2 + (tx * TILE_SIZE - centerWorldAtTileZ.x) * scaleFactor
      const top = viewport.height / 2 + (ty * TILE_SIZE - centerWorldAtTileZ.y) * scaleFactor
      const wrappedX = ((tx % gridCount) + gridCount) % gridCount
      const overlayUrl =
        showOverlay && source.overlayUrlTemplate
          ? buildTileUrl(source, tileZoom, tx, ty, true)
          : null
      tiles.push({
        key: `${source.id}-${tileZoom}-${tx}-${ty}`,
        x: wrappedX,
        y: ty,
        z: tileZoom,
        left,
        top,
        size: tileSizePx,
        url,
        overlayUrl
      })
    }
  }
  return { tiles, tileSizePx }
}

/**
 * 计算当前视口需要渲染的瓦片集合与底层模糊兜底瓦片（支持数字超清放大至 maxZoom）
 */
export function computeVisibleTiles(viewport, source, { extraMargin = 1, showOverlay = false } = {}) {
  if (
    !viewport ||
    !source ||
    !source.urlTemplate ||
    viewport.width <= 0 ||
    viewport.height <= 0
  ) {
    return { nativeZoom: 18, tileSizePx: TILE_SIZE, tiles: [], fallbackTiles: [] }
  }
  const nativeZoom = Math.max(
    source.minZoom,
    Math.min(source.maxNativeZoom, Math.floor(viewport.zoom))
  )
  const { tiles, tileSizePx } = buildTilesForZoomLevel(viewport, source, nativeZoom, {
    extraMargin,
    showOverlay
  })

  let fallbackTiles = []
  if (nativeZoom - source.minZoom >= 1) {
    const fallbackZoom = Math.max(source.minZoom, nativeZoom - 2)
    if (fallbackZoom < nativeZoom) {
      fallbackTiles = buildTilesForZoomLevel(viewport, source, fallbackZoom, {
        extraMargin: 0,
        showOverlay: false
      }).tiles
    }
  }

  return {
    nativeZoom,
    tileSizePx,
    tiles,
    fallbackTiles
  }
}

export function metersPerPixelAtLat(lat, zoom) {
  const safeLat = Math.max(-85, Math.min(85, Number(lat) || 0))
  return (
    (EARTH_EQUATOR_CIRCUMFERENCE_M * Math.cos(safeLat * DEG_TO_RAD)) /
    (TILE_SIZE * Math.pow(2, zoom))
  )
}

const SCALE_STEPS_M = [
  1, 2, 5, 10, 20, 25, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000, 50000, 100000, 200000,
  500000
]

export function computeScaleBar(lat, zoom, maxWidthPx = 120) {
  const mpp = metersPerPixelAtLat(lat, zoom)
  const maxMeters = mpp * maxWidthPx
  let chosen = SCALE_STEPS_M[0]
  for (const step of SCALE_STEPS_M) {
    if (step <= maxMeters) {
      chosen = step
    } else {
      break
    }
  }
  const widthPx = Math.max(24, Math.round(chosen / mpp))
  const label = chosen >= 1000 ? `${chosen / 1000} km` : `${chosen} m`
  return { meters: chosen, widthPx, label }
}

/**
 * 构造外部 Google Earth Web 直达链接（自动匹配当前中心点与相机高度）
 */
export function buildGoogleEarthWebUrl(lat, lon, zoom = 18) {
  const safeLat = clampLat(Number(lat) || 39.9042)
  const safeLon = normalizeLng(Number(lon) || 116.4074)
  const mpp = metersPerPixelAtLat(safeLat, zoom)
  const camDistance = Math.round(Math.max(60, Math.min(20000000, mpp * 900)))
  return `https://earth.google.com/web/@${safeLat.toFixed(6)},${safeLon.toFixed(6)},0a,${camDistance}d,35y,0h,0t,0r`
}

/**
 * 解析搜索框输入的坐标或谷歌地球/谷歌地图分享链接；普通地名关键词返回 null
 */
export function parseEarthLocationInput(rawText) {
  if (!rawText || typeof rawText !== 'string') return null
  const text = rawText.trim()
  if (!text) return null

  // 1. Google Earth / Google Maps URL: .../@lat,lng,...
  const atMatch = text.match(/@(-?\d+(?:\.\d+)?),\s*(-?\d+(?:\.\d+)?)(?:,([0-9.]+)([a-zA-Z]))?/)
  if (atMatch) {
    const lat = Number(atMatch[1])
    const lon = Number(atMatch[2])
    if (Number.isFinite(lat) && Number.isFinite(lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180) {
      let zoom = null
      if (atMatch[3] && atMatch[4]?.toLowerCase() === 'z') {
        const z = Number(atMatch[3])
        if (Number.isFinite(z)) zoom = Math.max(3, Math.min(22, z))
      }
      return {
        lon: Number(lon.toFixed(6)),
        lat: Number(lat.toFixed(6)),
        zoom,
        label: `链接定位 (${lon.toFixed(5)}, ${lat.toFixed(5)})`
      }
    }
  }

  // 2. 纯经纬度对
  const pair = parseCoordPairText(text)
  if (pair) {
    return {
      lon: Number(pair.lon.toFixed(6)),
      lat: Number(pair.lat.toFixed(6)),
      zoom: null,
      label: `坐标定位 (${pair.lon.toFixed(5)}, ${pair.lat.toFixed(5)})`
    }
  }

  return null
}

/**
 * WGS-84 椭球体在指定纬度处的子午圈与卯酉圈每度米数
 */
export function metersPerDegreeAtLat(latDeg) {
  const phi = clampLat(latDeg) * DEG_TO_RAD
  const mPerDegLat =
    111132.92 - 559.82 * Math.cos(2 * phi) + 1.175 * Math.cos(4 * phi)
  const mPerDegLng =
    111412.84 * Math.cos(phi) - 93.5 * Math.cos(3 * phi)
  return { mPerDegLat, mPerDegLng }
}

/**
 * WGS-84 坐标转换至以 origin 为原点的局部东北天 (ENU, 单位米) 平面坐标
 */
export function wgs84ToEnu(lng, lat, originLng, originLat) {
  const { mPerDegLat, mPerDegLng } = metersPerDegreeAtLat(originLat)
  return {
    eastM: (lng - originLng) * mPerDegLng,
    northM: (lat - originLat) * mPerDegLat
  }
}

export function enuToWgs84(eastM, northM, originLng, originLat) {
  const { mPerDegLat, mPerDegLng } = metersPerDegreeAtLat(originLat)
  return {
    lng: normalizeLng(originLng + eastM / mPerDegLng),
    lat: clampLat(originLat + northM / mPerDegLat)
  }
}

export function computeSegmentMetrics(p1, p2) {
  const midLat = (p1.lat + p2.lat) / 2
  const { mPerDegLat, mPerDegLng } = metersPerDegreeAtLat(midLat)
  const dEastM = (p2.lng - p1.lng) * mPerDegLng
  const dNorthM = (p2.lat - p1.lat) * mPerDegLat
  const distanceM = haversineMeters(p1.lat, p1.lng, p2.lat, p2.lng)
  const bearingDeg = ((Math.atan2(dEastM, dNorthM) * RAD_TO_DEG) % 360 + 360) % 360
  const orientationLabel = Math.abs(dEastM) >= Math.abs(dNorthM) ? '偏东西向' : '偏南北向'
  return {
    distanceM,
    dEastM,
    dNorthM,
    bearingDeg,
    orientationLabel,
    midpoint: {
      lng: (p1.lng + p2.lng) / 2,
      lat: (p1.lat + p2.lat) / 2
    }
  }
}

export function computePolylineMetrics(points) {
  const list = Array.isArray(points) ? points : []
  const segments = []
  let totalLengthM = 0

  for (let i = 0; i < list.length - 1; i++) {
    const seg = computeSegmentMetrics(list[i], list[i + 1])
    segments.push(seg)
    totalLengthM += seg.distanceM
  }

  let ewSpanM = 0
  let nsSpanM = 0
  if (list.length >= 2) {
    const origin = list[0]
    const enuPts = list.map((p) => wgs84ToEnu(p.lng, p.lat, origin.lng, origin.lat))
    const easts = enuPts.map((p) => p.eastM)
    const norths = enuPts.map((p) => p.northM)
    ewSpanM = Math.max(...easts) - Math.min(...easts)
    nsSpanM = Math.max(...norths) - Math.min(...norths)
  }

  return {
    segments,
    totalLengthM,
    ewSpanM,
    nsSpanM
  }
}

export function computePolygonMetrics(points) {
  const list = Array.isArray(points) ? points : []
  if (list.length < 3) {
    const polyLine = computePolylineMetrics(list)
    return {
      segments: polyLine.segments,
      areaM2: 0,
      perimeterM: polyLine.totalLengthM,
      ewSpanM: polyLine.ewSpanM,
      nsSpanM: polyLine.nsSpanM,
      centroid: list[0] ? { ...list[0] } : null
    }
  }

  const closed = [...list, list[0]]
  const segments = []
  let perimeterM = 0
  for (let i = 0; i < list.length; i++) {
    const seg = computeSegmentMetrics(closed[i], closed[i + 1])
    segments.push(seg)
    perimeterM += seg.distanceM
  }

  const origin = list[0]
  const enuPts = list.map((p) => wgs84ToEnu(p.lng, p.lat, origin.lng, origin.lat))
  let signedArea2 = 0
  let cx = 0
  let cy = 0
  const n = enuPts.length
  for (let i = 0; i < n; i++) {
    const a = enuPts[i]
    const b = enuPts[(i + 1) % n]
    const cross = a.eastM * b.northM - b.eastM * a.northM
    signedArea2 += cross
    cx += (a.eastM + b.eastM) * cross
    cy += (a.northM + b.northM) * cross
  }
  const areaM2 = Math.abs(signedArea2) / 2
  const easts = enuPts.map((p) => p.eastM)
  const norths = enuPts.map((p) => p.northM)
  const ewSpanM = Math.max(...easts) - Math.min(...easts)
  const nsSpanM = Math.max(...norths) - Math.min(...norths)

  let centroid
  if (Math.abs(signedArea2) > 1e-6) {
    centroid = enuToWgs84(cx / (3 * signedArea2), cy / (3 * signedArea2), origin.lng, origin.lat)
  } else {
    const avgLng = list.reduce((s, p) => s + p.lng, 0) / n
    const avgLat = list.reduce((s, p) => s + p.lat, 0) / n
    centroid = { lng: avgLng, lat: avgLat }
  }

  return {
    segments,
    areaM2,
    perimeterM,
    ewSpanM,
    nsSpanM,
    centroid
  }
}

/**
 * 根据 3 个测量控制点构建任意朝向的屋顶矩形几何，自动判定东西长 (L) 与南北宽 (W)
 * @param {{lng:number, lat:number}} p1 第 1 个角点
 * @param {{lng:number, lat:number}} p2 相邻第 2 个角点（定义第一条屋檐方向）
 * @param {{lng:number, lat:number}} p3 对侧任意点（垂直投影定义另一边宽度）
 */
export function buildOrientedRoofRect(p1, p2, p3) {
  if (!p1 || !p2 || !p3) return null
  const e1 = wgs84ToEnu(p2.lng, p2.lat, p1.lng, p1.lat)
  const edge1LengthM = Math.hypot(e1.eastM, e1.northM)
  if (edge1LengthM < 1e-4) return null

  const uEast = e1.eastM / edge1LengthM
  const uNorth = e1.northM / edge1LengthM
  // 逆时针法向量
  const vEast = -uNorth
  const vNorth = uEast

  const p3Enu = wgs84ToEnu(p3.lng, p3.lat, p1.lng, p1.lat)
  const relEast = p3Enu.eastM - e1.eastM
  const relNorth = p3Enu.northM - e1.northM
  const signedWidthM = relEast * vEast + relNorth * vNorth
  const edge2LengthM = Math.abs(signedWidthM)

  const c1 = { lng: p1.lng, lat: p1.lat }
  const c2 = { lng: p2.lng, lat: p2.lat }
  const c3 = enuToWgs84(
    e1.eastM + signedWidthM * vEast,
    e1.northM + signedWidthM * vNorth,
    p1.lng,
    p1.lat
  )
  const c4 = enuToWgs84(signedWidthM * vEast, signedWidthM * vNorth, p1.lng, p1.lat)

  const corners = [c1, c2, c3, c4]
  const isEdge1Ew = Math.abs(uEast) >= Math.abs(uNorth)
  const ewEdgeIndex = isEdge1Ew ? 0 : 1
  const roofLengthEwM = isEdge1Ew ? edge1LengthM : edge2LengthM
  const roofWidthNsM = isEdge1Ew ? edge2LengthM : edge1LengthM

  // 计算东西向参考边与正东西轴的偏角 (-45° ~ +45°)
  const ewVec = isEdge1Ew
    ? { east: uEast, north: uNorth }
    : { east: vEast * (signedWidthM >= 0 ? 1 : -1), north: vNorth * (signedWidthM >= 0 ? 1 : -1) }
  const signEast = ewVec.east >= 0 ? 1 : -1
  const rotationFromEwDeg = Number(
    (Math.atan2(ewVec.north * signEast, Math.abs(ewVec.east)) * RAD_TO_DEG).toFixed(1)
  )

  const edgeMidpoints = [
    { lng: (c1.lng + c2.lng) / 2, lat: (c1.lat + c2.lat) / 2 },
    { lng: (c2.lng + c3.lng) / 2, lat: (c2.lat + c3.lat) / 2 },
    { lng: (c3.lng + c4.lng) / 2, lat: (c3.lat + c4.lat) / 2 },
    { lng: (c4.lng + c1.lng) / 2, lat: (c4.lat + c1.lat) / 2 }
  ]

  const center = {
    lng: (c1.lng + c2.lng + c3.lng + c4.lng) / 4,
    lat: (c1.lat + c2.lat + c3.lat + c4.lat) / 4
  }

  return {
    corners,
    edgeMidpoints,
    ewEdgeIndex,
    edge1LengthM,
    edge2LengthM,
    roofLengthEwM,
    roofWidthNsM,
    areaM2: edge1LengthM * edge2LengthM,
    perimeterM: 2 * (edge1LengthM + edge2LengthM),
    rotationFromEwDeg,
    center
  }
}

export function formatDistance(meters) {
  const m = Number(meters)
  if (!Number.isFinite(m)) return '0.00 m'
  if (m >= 1000) return `${(m / 1000).toFixed(3)} km`
  return `${m.toFixed(2)} m`
}

export function formatArea(areaM2) {
  const a = Number(areaM2)
  if (!Number.isFinite(a)) return '0.0 m²'
  if (a >= 1000000) return `${(a / 1000000).toFixed(3)} km²`
  return `${a.toFixed(1)} m²`
}

export function matchCityPresetByText(text) {
  if (!text || typeof text !== 'string') return null
  const normalized = text.trim()
  if (!normalized) return null
  for (const preset of EARTH_CITY_PRESETS) {
    const shortCity = preset.city.replace(/[市旗县区]/g, '')
    const shortProv = preset.province.replace(/(省|市|自治区|维吾尔|回族|壮族)/g, '')
    if (
      normalized.includes(preset.city) ||
      (shortCity.length >= 2 && normalized.includes(shortCity)) ||
      (shortProv.length >= 2 && normalized.includes(shortProv))
    ) {
      return preset
    }
  }
  return null
}

/**
 * 将谷歌地球框选的 WGS-84 多边形转换为后端 CAD 局部平面多边形（单位 m，原点为包络西北角，x向东、y向南）
 */
export function polygonWgs84ToLocalCadMeters(wgsPoints) {
  const list = Array.isArray(wgsPoints) ? wgsPoints : []
  if (list.length < 3) return null
  const validPts = list.filter(
    (p) => p && Number.isFinite(Number(p.lng)) && Number.isFinite(Number(p.lat))
  )
  if (validPts.length < 3) return null

  const metrics = computePolygonMetrics(validPts)
  if (!(metrics.areaM2 >= 0.5) || !(metrics.ewSpanM > 0.1) || !(metrics.nsSpanM > 0.1)) {
    return null
  }

  const origin = validPts[0]
  const enuPts = validPts.map((p) => wgs84ToEnu(Number(p.lng), Number(p.lat), origin.lng, origin.lat))
  const minEast = Math.min(...enuPts.map((p) => p.eastM))
  const maxNorth = Math.max(...enuPts.map((p) => p.northM))

  const vertices = enuPts.map((p) => ({
    xM: Number((p.eastM - minEast).toFixed(4)),
    yM: Number((maxNorth - p.northM).toFixed(4))
  }))

  return {
    vertices,
    areaM2: metrics.areaM2,
    perimeterM: metrics.perimeterM,
    spanEwM: metrics.ewSpanM,
    spanNsM: metrics.nsSpanM
  }
}
