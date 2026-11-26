/**
 * 浏览器 localStorage 安全读写与配额自愈工具：
 * - 认证令牌/用户/菜单/当前项目等关键键永不被缓存清理误删
 * - 当大体积页面缓存（SCADA 底图画布、光储 8760 快照、屋面评估快照）占满 5MB 配额时，
 *   写入关键键或新缓存前自动按「历史遗留优先、大体积优先」逐个驱逐可重建缓存
 */

const LEGACY_EVICTABLE_PATTERNS = [
  /^ry_loadsim_scada_diagram_v[1-4]_/,
  /^scada_diagram_project_/
]

const CURRENT_EVICTABLE_PATTERNS = [
  /^ry_loadsim_scada_diagram_v\d+_/,
  /^ry_loadsim_pv_storage_/,
  /^ry_loadsim_rooftop_pv_/
]

function resolveStorage(explicitStorage) {
  if (explicitStorage) return explicitStorage
  try {
    return typeof globalThis !== 'undefined' && globalThis.localStorage ? globalThis.localStorage : null
  } catch (_) {
    return null
  }
}

function isLegacyCacheKey(key) {
  return LEGACY_EVICTABLE_PATTERNS.some((re) => re.test(key))
}

function isEvictableCacheKey(key) {
  return isLegacyCacheKey(key) || CURRENT_EVICTABLE_PATTERNS.some((re) => re.test(key))
}

function getStorageKeyList(storage) {
  if (!storage) return []
  try {
    if (typeof storage.length === 'number' && typeof storage.key === 'function') {
      const keys = []
      for (let i = 0; i < storage.length; i += 1) {
        const k = storage.key(i)
        if (k) keys.push(k)
      }
      return keys
    }
    return Object.keys(storage)
  } catch (_) {
    return []
  }
}

function collectEvictableEntries(excludeKey, storage) {
  const entries = []
  for (const k of getStorageKeyList(storage)) {
    if (!k || k === excludeKey || !isEvictableCacheKey(k)) continue
    let size = 0
    try {
      const raw = storage.getItem(k)
      size = typeof raw === 'string' ? raw.length : 0
    } catch (_) {
      size = 0
    }
    entries.push({
      key: k,
      legacy: isLegacyCacheKey(k),
      size
    })
  }
  entries.sort((a, b) => {
    if (a.legacy !== b.legacy) return a.legacy ? -1 : 1
    return b.size - a.size
  })
  return entries
}

export function safeGetStorageItem(key, fallback = null, storage = null) {
  const s = resolveStorage(storage)
  if (!s || !key) return fallback
  try {
    const val = s.getItem(key)
    return val === null || val === undefined ? fallback : val
  } catch (_) {
    return fallback
  }
}

export function safeReadJsonStorage(key, fallback = null, storage = null) {
  const raw = safeGetStorageItem(key, null, storage)
  if (!raw) return fallback
  try {
    return JSON.parse(raw)
  } catch (_) {
    return fallback
  }
}

export function safeRemoveStorageItem(key, storage = null) {
  const s = resolveStorage(storage)
  if (!s || !key) return
  try {
    s.removeItem(key)
  } catch (_) {}
}

/**
 * 写入字符串到 localStorage；如触发配额超限 (QuotaExceededError)，
 * 自动驱逐可重建的大体积模块缓存（旧版本优先、体积从大到小），绝不驱逐认证/菜单/当前项目等关键键。
 */
export function safeSetStorageItem(key, valueStr, { critical = false, storage = null } = {}) {
  const s = resolveStorage(storage)
  if (!s || !key) return false
  const text = typeof valueStr === 'string' ? valueStr : String(valueStr ?? '')
  try {
    s.setItem(key, text)
    return true
  } catch (_) {
    // 清理遗留与大体积模块缓存后重试
    const candidates = collectEvictableEntries(key, s)
    let legacyRemoved = false
    for (const item of candidates) {
      if (item.legacy) {
        safeRemoveStorageItem(item.key, s)
        legacyRemoved = true
      }
    }
    if (legacyRemoved) {
      try {
        s.setItem(key, text)
        return true
      } catch (_) {}
    }

    for (const item of candidates) {
      if (item.legacy) continue
      safeRemoveStorageItem(item.key, s)
      try {
        s.setItem(key, text)
        return true
      } catch (_) {}
    }

    // 非关键大缓存若依然超出配额（例如单条大于 5MB），移除自身旧缓存防止占满空间
    if (!critical && isEvictableCacheKey(key)) {
      safeRemoveStorageItem(key, s)
    }
    return false
  }
}
