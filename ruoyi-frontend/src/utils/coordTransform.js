/**
 * 中国区坐标系高精度转换工具（纯 ES Module，零第三方依赖）
 * 支持 WGS-84（标准 GPS/后端存储）、GCJ-02（高德/腾讯火星坐标）、BD-09（百度坐标）互转
 */

const PI = Math.PI
const X_PI = (PI * 3000.0) / 180.0
const EARTH_A = 6378245.0
const EARTH_EE = 0.00669342162296594323

/**
 * 判断经纬度是否位于中国国境粗略矩形之外（境外不执行 GCJ-02 偏移）
 */
export function isOutOfChina(lng, lat) {
  return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271
}

function transformLat(x, y) {
  let ret =
    -100.0 +
    2.0 * x +
    3.0 * y +
    0.2 * y * y +
    0.1 * x * y +
    0.2 * Math.sqrt(Math.abs(x))
  ret += ((20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0) / 3.0
  ret += ((20.0 * Math.sin(y * PI) + 40.0 * Math.sin((y / 3.0) * PI)) * 2.0) / 3.0
  ret += ((160.0 * Math.sin((y / 12.0) * PI) + 320 * Math.sin((y * PI) / 30.0)) * 2.0) / 3.0
  return ret
}

function transformLng(x, y) {
  let ret =
    300.0 +
    x +
    2.0 * y +
    0.1 * x * x +
    0.1 * x * y +
    0.1 * Math.sqrt(Math.abs(x))
  ret += ((20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0) / 3.0
  ret += ((20.0 * Math.sin(x * PI) + 40.0 * Math.sin((x / 3.0) * PI)) * 2.0) / 3.0
  ret += ((150.0 * Math.sin((x / 12.0) * PI) + 300.0 * Math.sin((x / 30.0) * PI)) * 2.0) / 3.0
  return ret
}

function gcjDelta(lng, lat) {
  let dLat = transformLat(lng - 105.0, lat - 35.0)
  let dLng = transformLng(lng - 105.0, lat - 35.0)
  const radLat = (lat / 180.0) * PI
  let magic = Math.sin(radLat)
  magic = 1 - EARTH_EE * magic * magic
  const sqrtMagic = Math.sqrt(magic)
  dLat = (dLat * 180.0) / (((EARTH_A * (1 - EARTH_EE)) / (magic * sqrtMagic)) * PI)
  dLng = (dLng * 180.0) / ((EARTH_A / sqrtMagic) * Math.cos(radLat) * PI)
  return [dLng, dLat]
}

/**
 * WGS-84 -> GCJ-02（火星坐标系 / 高德、腾讯）
 */
export function wgs84ToGcj02(lng, lat) {
  const nLng = Number(lng)
  const nLat = Number(lat)
  if (isOutOfChina(nLng, nLat)) {
    return [nLng, nLat]
  }
  const [dLng, dLat] = gcjDelta(nLng, nLat)
  return [nLng + dLng, nLat + dLat]
}

/**
 * GCJ-02 -> WGS-84（标准单步反解）
 */
export function gcj02ToWgs84(lng, lat) {
  const nLng = Number(lng)
  const nLat = Number(lat)
  if (isOutOfChina(nLng, nLat)) {
    return [nLng, nLat]
  }
  const [dLng, dLat] = gcjDelta(nLng, nLat)
  return [nLng - dLng, nLat - dLat]
}

/**
 * GCJ-02 -> WGS-84（不动点迭代高精度反解，往返误差 < 1e-7°）
 */
export function gcj02ToWgs84Exact(lng, lat) {
  const nLng = Number(lng)
  const nLat = Number(lat)
  if (isOutOfChina(nLng, nLat)) {
    return [nLng, nLat]
  }
  let [wgsLng, wgsLat] = gcj02ToWgs84(nLng, nLat)
  for (let i = 0; i < 6; i++) {
    const [testLng, testLat] = wgs84ToGcj02(wgsLng, wgsLat)
    const errLng = nLng - testLng
    const errLat = nLat - testLat
    wgsLng += errLng
    wgsLat += errLat
    if (Math.abs(errLng) < 1e-9 && Math.abs(errLat) < 1e-9) {
      break
    }
  }
  return [wgsLng, wgsLat]
}

/**
 * GCJ-02 -> BD-09（百度坐标系）
 */
export function gcj02ToBd09(lng, lat) {
  const nLng = Number(lng)
  const nLat = Number(lat)
  const z = Math.sqrt(nLng * nLng + nLat * nLat) + 0.00002 * Math.sin(nLat * X_PI)
  const theta = Math.atan2(nLat, nLng) + 0.000003 * Math.cos(nLng * X_PI)
  return [z * Math.cos(theta) + 0.0065, z * Math.sin(theta) + 0.006]
}

/**
 * BD-09 -> GCJ-02
 */
export function bd09ToGcj02(lng, lat) {
  const x = Number(lng) - 0.0065
  const y = Number(lat) - 0.006
  const z = Math.sqrt(x * x + y * y) - 0.00002 * Math.sin(y * X_PI)
  const theta = Math.atan2(y, x) - 0.000003 * Math.cos(x * X_PI)
  return [z * Math.cos(theta), z * Math.sin(theta)]
}

/**
 * BD-09 -> WGS-84
 */
export function bd09ToWgs84(lng, lat) {
  const [gcjLng, gcjLat] = bd09ToGcj02(lng, lat)
  return gcj02ToWgs84Exact(gcjLng, gcjLat)
}

/**
 * WGS-84 -> BD-09
 */
export function wgs84ToBd09(lng, lat) {
  const [gcjLng, gcjLat] = wgs84ToGcj02(lng, lat)
  return gcj02ToBd09(gcjLng, gcjLat)
}

/**
 * 计算两点球面距离（单位：米），用于展示纠偏位移量
 */
export function haversineMeters(lat1, lon1, lat2, lon2) {
  const R = 6371008.8
  const toRad = (deg) => (deg * PI) / 180.0
  const dLat = toRad(lat2 - lat1)
  const dLon = toRad(lon2 - lon1)
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) ** 2
  const c = 2 * Math.asin(Math.min(1.0, Math.sqrt(Math.max(0.0, a))))
  return R * c
}

/**
 * 统一坐标纠偏入口：将 WGS-84 / GCJ-02 / BD-09 转换为 WGS-84（6 位小数）
 */
export function toWgs84(lon, lat, sourceCrs = 'WGS-84') {
  const nLon = Number(lon)
  const nLat = Number(lat)
  if (!Number.isFinite(nLon) || !Number.isFinite(nLat)) {
    throw new Error('经纬度必须为有效数值')
  }
  const crs = String(sourceCrs || 'WGS-84').toUpperCase()
  let wgsLon = nLon
  let wgsLat = nLat

  if (crs === 'GCJ-02' || crs === 'GCJ02') {
    ;[wgsLon, wgsLat] = gcj02ToWgs84Exact(nLon, nLat)
  } else if (crs === 'BD-09' || crs === 'BD09') {
    ;[wgsLon, wgsLat] = bd09ToWgs84(nLon, nLat)
  }

  const offsetMeters =
    crs === 'WGS-84' || crs === 'WGS84'
      ? 0
      : Math.round(haversineMeters(nLat, nLon, wgsLat, wgsLon))

  return {
    lon: Number(wgsLon.toFixed(6)),
    lat: Number(wgsLat.toFixed(6)),
    sourceCrs: crs,
    offsetMeters
  }
}

/**
 * 解析高德/百度拾取器粘贴文本（支持英文/中文逗号、空格、分号，并智能识别中国区 lat/lon 顺序）
 */
export function parseCoordPairText(rawText) {
  if (!rawText || typeof rawText !== 'string') {
    return null
  }
  const cleaned = rawText
    .trim()
    .replace(/，/g, ',')
    .replace(/；|;/g, ',')
    .replace(/\s+/g, ',')
  const parts = cleaned
    .split(',')
    .map((s) => s.trim())
    .filter((s) => s.length > 0)
  if (parts.length !== 2) {
    return null
  }
  const first = Number(parts[0])
  const second = Number(parts[1])
  if (!Number.isFinite(first) || !Number.isFinite(second)) {
    return null
  }

  // 若第一个值位于 [-60, 60] 且第二个值位于 (70, 140]，大概率用户输入了 "纬度,经度"，自动交换顺序
  if (Math.abs(first) <= 60 && second > 70 && second <= 140) {
    return { lon: second, lat: first }
  }
  if (Math.abs(second) <= 90 && Math.abs(first) <= 180) {
    return { lon: first, lat: second }
  }
  return null
}
