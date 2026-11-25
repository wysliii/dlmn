/**
 * 高德地图 POI / 地址搜索与坐标解析辅助工具
 */

export function parseAmapLocation(loc) {
  if (!loc) return null
  if (typeof loc.getLng === 'function' && typeof loc.getLat === 'function') {
    const lng = Number(loc.getLng())
    const lat = Number(loc.getLat())
    return Number.isFinite(lng) && Number.isFinite(lat) ? { lng, lat } : null
  }
  if (Array.isArray(loc) && loc.length >= 2) {
    const lng = Number(loc[0])
    const lat = Number(loc[1])
    return Number.isFinite(lng) && Number.isFinite(lat) ? { lng, lat } : null
  }
  if (typeof loc === 'string') {
    const parts = loc.split(',').map((s) => Number(s.trim()))
    if (parts.length >= 2 && Number.isFinite(parts[0]) && Number.isFinite(parts[1])) {
      return { lng: parts[0], lat: parts[1] }
    }
    return null
  }
  if (typeof loc === 'object' && loc.lng != null && loc.lat != null) {
    const lng = Number(loc.lng)
    const lat = Number(loc.lat)
    return Number.isFinite(lng) && Number.isFinite(lat) ? { lng, lat } : null
  }
  return null
}

function asCleanString(val) {
  return typeof val === 'string' ? val.trim() : ''
}

function joinUniqueAddressParts(parts) {
  const cleaned = []
  for (const raw of parts) {
    const s = asCleanString(raw)
    if (!s) continue
    if (cleaned.length > 0 && (cleaned[cleaned.length - 1] === s || cleaned.includes(s))) {
      continue
    }
    cleaned.push(s)
  }
  return cleaned.join(' ')
}

export function normalizeAmapPoiList(rawItems) {
  if (!Array.isArray(rawItems)) return []
  const seen = new Set()
  const out = []

  for (let i = 0; i < rawItems.length; i++) {
    const item = rawItems[i]
    if (!item || typeof item !== 'object') continue

    const name = asCleanString(item.name)
    if (!name) continue

    const pname = asCleanString(item.pname)
    const cityname = asCleanString(item.cityname)
    const adname = asCleanString(item.adname)
    const district = asCleanString(item.district)
    const address = asCleanString(item.address)

    const fullAddress =
      joinUniqueAddressParts(
        pname || cityname || adname
          ? [pname, cityname, adname, address]
          : [district, address]
      ) || address || district

    const parsed = parseAmapLocation(item.location)
    const dedupeKey = `${name}|${fullAddress}|${parsed ? parsed.lng : ''}|${parsed ? parsed.lat : ''}`
    if (seen.has(dedupeKey)) continue
    seen.add(dedupeKey)

    out.push({
      id: asCleanString(item.id) || `poi_${i}_${name}`,
      name,
      fullAddress,
      district: district || joinUniqueAddressParts([pname, cityname, adname]),
      address,
      lng: parsed ? parsed.lng : null,
      lat: parsed ? parsed.lat : null,
      hasLocation: parsed !== null
    })
  }

  return out
}

export function normalizeAmapCityList(rawCities) {
  if (!Array.isArray(rawCities)) return []
  const seen = new Set()
  const out = []

  for (let i = 0; i < rawCities.length; i++) {
    const item = rawCities[i]
    if (!item || typeof item !== 'object') continue

    const name = asCleanString(item.name)
    if (!name) continue

    const adcode = item.adcode != null ? String(item.adcode).trim() : ''
    const citycode = item.citycode != null ? String(item.citycode).trim() : ''
    const key = adcode || citycode || name
    if (seen.has(key)) continue
    seen.add(key)

    const rawCount = Number(item.count)
    out.push({
      id: `city_${i}_${key}`,
      name,
      adcode,
      citycode,
      count: Number.isFinite(rawCount) && rawCount >= 0 ? rawCount : 0
    })
  }

  return out
}

export function formatAmapSearchError(status, result) {
  if (status === 'timeout') {
    return '搜索请求超时，请检查网络连接或稍后重试'
  }
  if (status === 'no_data') {
    return '未找到匹配地点，请尝试输入更具体的城市或地名'
  }
  const code = typeof result === 'string'
    ? result.trim()
    : (typeof result?.info === 'string'
        ? result.info.trim()
        : (typeof result?.message === 'string' ? result.message.trim() : ''))

  if (code === 'INVALID_USER_SCODE') {
    return '搜索失败：安全密钥 (securityJsCode) 未配置或无效，请前往「运维管理 → 地图管理」检查安全密钥'
  }
  if (code === 'INVALID_USER_KEY' || code === 'USERKEY_PLAT_NOMATCH') {
    return '搜索失败：高德 Key 无效或非「Web 端 (JS API)」类型，请检查「运维管理 → 地图管理」'
  }
  if (code === 'DAILY_QUERY_OVER_LIMIT' || code === 'CUQPS_HAS_EXCEEDED_THE_LIMIT') {
    return '搜索失败：当前高德 Key 配额或并发已达上限，请稍后重试'
  }
  if (code) {
    return `地点搜索失败（${code}），请检查网络及「运维管理 → 地图管理」中的 Key 与安全密钥配置`
  }
  return '地点搜索失败，请检查网络连接及高德 Key/安全密钥配置'
}
