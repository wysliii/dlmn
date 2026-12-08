/**
 * GIS 统一坐标转换与空间尺度工具（纯数学，零 DOM 依赖）
 *
 * 世界坐标系约定（右手 Y-up）：
 * - X 轴正方向：正东（EPSG:3857 X）
 * - Y 轴正方向：高程向上（Altitude）
 * - Z 轴正方向：正南（-EPSG:3857 Y，即 -Z 为正北）
 * - 比例尺：1 世界单位 = 1 km（WORLD_UNITS_PER_METER = 0.001）
 */

export const EARTH_RADIUS_M = 6378137
export const MAX_MERCATOR = Math.PI * EARTH_RADIUS_M
export const MAX_LAT_MERCATOR = 85.0511287798066
export const WORLD_UNITS_PER_METER = 0.001
export const DEFAULT_ORIGIN = Object.freeze({ lng: 105.0, lat: 35.8 })

// WGS-84 椭球参数（供 P4 ECEF / 3D Tiles 坐标转换使用）
const WGS84_A = 6378137.0
const WGS84_E2 = 0.0066943799901413165

const DEG2RAD = Math.PI / 180
const RAD2DEG = 180 / Math.PI

export function clampLat(lat) {
  const num = Number(lat)
  if (!Number.isFinite(num)) return 0
  return Math.max(-MAX_LAT_MERCATOR, Math.min(MAX_LAT_MERCATOR, num))
}

export function normalizeLng(lng) {
  const num = Number(lng)
  if (!Number.isFinite(num)) return 0
  let v = ((num + 180) % 360 + 360) % 360 - 180
  if (v === -180 && num > 0) v = 180
  return v
}

/**
 * WGS-84 经纬度 -> Web Mercator (EPSG:3857) 米制平面坐标
 */
export function lngLatToMercator(lng, lat) {
  const safeLng = normalizeLng(lng)
  const safeLat = clampLat(lat)
  const x = EARTH_RADIUS_M * safeLng * DEG2RAD
  const sinLat = Math.sin(safeLat * DEG2RAD)
  const y = (EARTH_RADIUS_M / 2) * Math.log((1 + sinLat) / (1 - sinLat))
  return { x, y }
}

/**
 * Web Mercator (EPSG:3857) 米制平面坐标 -> WGS-84 经纬度
 */
export function mercatorToLngLat(mx, my) {
  const lng = (Number(mx) / EARTH_RADIUS_M) * RAD2DEG
  const lat = (2 * Math.atan(Math.exp(Number(my) / EARTH_RADIUS_M)) - Math.PI / 2) * RAD2DEG
  return {
    lng: normalizeLng(lng),
    lat: clampLat(lat)
  }
}

/**
 * 局部右手 Y-up 世界坐标原点（默认中国几何中心）
 */
export function getOriginMercator(origin = DEFAULT_ORIGIN) {
  return lngLatToMercator(origin?.lng ?? DEFAULT_ORIGIN.lng, origin?.lat ?? DEFAULT_ORIGIN.lat)
}

/**
 * WGS-84 经纬度 + 海拔(米) -> Three.js 世界坐标 { x, y, z }
 */
export function lngLatToWorld(lng, lat, altMeters = 0, origin = DEFAULT_ORIGIN) {
  const m = lngLatToMercator(lng, lat)
  const o = getOriginMercator(origin)
  return {
    x: (m.x - o.x) * WORLD_UNITS_PER_METER,
    y: Number(altMeters || 0) * WORLD_UNITS_PER_METER,
    z: -(m.y - o.y) * WORLD_UNITS_PER_METER
  }
}

/**
 * Three.js 世界坐标 { x, y, z } -> WGS-84 经纬度 + 海拔(米)
 */
export function worldToLngLat(x, y, z, origin = DEFAULT_ORIGIN) {
  const o = getOriginMercator(origin)
  const mx = o.x + Number(x || 0) / WORLD_UNITS_PER_METER
  const my = o.y - Number(z || 0) / WORLD_UNITS_PER_METER
  const { lng, lat } = mercatorToLngLat(mx, my)
  return {
    lng,
    lat,
    altMeters: Number(y || 0) / WORLD_UNITS_PER_METER
  }
}

/**
 * 给定纬度处的墨卡托比例因子 (1 / cos φ)
 */
export function mercatorScaleAtLat(lat) {
  const safeLat = clampLat(lat)
  return 1 / Math.max(0.05, Math.cos(safeLat * DEG2RAD))
}

/**
 * 将真实物理米制尺寸换算为当前纬度处的世界坐标尺寸（校正墨卡托拉伸，供 P3 模型使用）
 */
export function metersToWorldUnits(meters, lat) {
  return Number(meters || 0) * WORLD_UNITS_PER_METER * mercatorScaleAtLat(lat)
}

/**
 * 计算指定经纬度在世界坐标系下的局部 ENU 锚点与尺度因子（供 P3 glTF 模型使用）
 */
export function getEnuTransform(lng, lat, altMeters = 0, origin = DEFAULT_ORIGIN) {
  const position = lngLatToWorld(lng, lat, altMeters, origin)
  const unitScale = metersToWorldUnits(1, lat)
  return {
    position,
    unitScale
  }
}

/**
 * WGS-84 经纬度 + 海拔(米) -> 地心地固坐标系 ECEF (米，供 P4 3D Tiles / 地球模式使用)
 */
export function lngLatToEcef(lng, lat, altMeters = 0) {
  const lonR = normalizeLng(lng) * DEG2RAD
  const latR = Number(lat || 0) * DEG2RAD
  const alt = Number(altMeters || 0)
  const sinLat = Math.sin(latR)
  const cosLat = Math.cos(latR)
  const n = WGS84_A / Math.sqrt(1 - WGS84_E2 * sinLat * sinLat)
  return {
    x: (n + alt) * cosLat * Math.cos(lonR),
    y: (n + alt) * cosLat * Math.sin(lonR),
    z: (n * (1 - WGS84_E2) + alt) * sinLat
  }
}

/**
 * 计算点集合在默认视图下的中心经纬度与推荐相机距离（世界单位）
 */
export function computeBoundsView(points, fallback = { lng: 105.0, lat: 36.2, distance: 4600 }) {
  const valid = (Array.isArray(points) ? points : []).filter(
    (p) => Number.isFinite(Number(p?.lng ?? p?.longitude)) && Number.isFinite(Number(p?.lat ?? p?.latitude))
  )
  if (valid.length === 0) {
    return { ...fallback }
  }
  if (valid.length === 1) {
    return {
      lng: Number(valid[0].lng ?? valid[0].longitude),
      lat: Number(valid[0].lat ?? valid[0].latitude),
      distance: 520
    }
  }
  let minLng = Infinity
  let maxLng = -Infinity
  let minLat = Infinity
  let maxLat = -Infinity
  for (const p of valid) {
    const lng = Number(p.lng ?? p.longitude)
    const lat = Number(p.lat ?? p.latitude)
    if (lng < minLng) minLng = lng
    if (lng > maxLng) maxLng = lng
    if (lat < minLat) minLat = lat
    if (lat > maxLat) maxLat = lat
  }
  const centerLng = (minLng + maxLng) / 2
  const centerLat = (minLat + maxLat) / 2
  const pMin = lngLatToWorld(minLng, minLat)
  const pMax = lngLatToWorld(maxLng, maxLat)
  const span = Math.hypot(pMax.x - pMin.x, pMax.z - pMin.z)
  const distance = Math.max(420, Math.min(5400, span * 1.15))
  return {
    lng: centerLng,
    lat: centerLat,
    distance
  }
}

/**
 * 相机视距 (km) -> 高德 2.0 3D 缩放级别（对齐 GeoEngine getApproxZoom 尺度）
 */
export function distanceKmToAmapZoom(distanceKm) {
  const d = Math.max(0.04, Math.min(15000, Number(distanceKm) || 4500))
  return Math.max(3.2, Math.min(20, Number((16.2 - Math.log2(d)).toFixed(2))))
}

/**
 * 高德 2.0 3D 缩放级别 -> 相机等效视距 (km)
 */
export function amapZoomToDistanceKm(zoom) {
  const z = Math.max(3.0, Math.min(20.0, Number(zoom) || 4.1))
  return Math.max(0.04, Math.min(12000, Number(Math.pow(2, 16.2 - z).toFixed(2))))
}
