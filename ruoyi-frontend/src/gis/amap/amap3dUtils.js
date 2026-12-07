/**
 * 高德 3D 地图纯数学与屏幕空间避让工具（无外部依赖，可直接单测）
 */

export function radToDeg(rad) {
  return (Number(rad) || 0) * (180 / Math.PI)
}

export function hexToRgba(hex, alpha = 1) {
  const clean = String(hex || '#38bdf8').replace('#', '')
  const full = clean.length === 3
    ? clean.split('').map((c) => c + c).join('')
    : clean.padStart(6, '0').slice(0, 6)
  const num = parseInt(full, 16)
  if (!Number.isFinite(num)) {
    return `rgba(56, 189, 248, ${alpha})`
  }
  const r = (num >> 16) & 255
  const g = (num >> 8) & 255
  const b = num & 255
  return `rgba(${r}, ${g}, ${b}, ${alpha})`
}

export function shiftHexColor(hex, delta = 0) {
  const clean = String(hex || '#38bdf8').replace('#', '')
  const full = clean.length === 3
    ? clean.split('').map((c) => c + c).join('')
    : clean.padStart(6, '0').slice(0, 6)
  const num = parseInt(full, 16)
  if (!Number.isFinite(num)) return '#38bdf8'
  const clamp = (v) => Math.max(0, Math.min(255, Math.round(v)))
  const r = clamp(((num >> 16) & 255) + delta)
  const g = clamp(((num >> 8) & 255) + delta)
  const b = clamp((num & 255) + delta)
  return `rgb(${r}, ${g}, ${b})`
}

export function dedupeRingPoints(ring) {
  const out = []
  for (const pt of ring || []) {
    if (!Array.isArray(pt) || pt.length < 2) continue
    const lng = Number(pt[0])
    const lat = Number(pt[1])
    if (!Number.isFinite(lng) || !Number.isFinite(lat)) continue
    const prev = out[out.length - 1]
    if (prev && Math.abs(prev[0] - lng) < 1e-7 && Math.abs(prev[1] - lat) < 1e-7) {
      continue
    }
    out.push([lng, lat])
  }
  if (out.length >= 2) {
    const first = out[0]
    const last = out[out.length - 1]
    if (Math.abs(first[0] - last[0]) < 1e-7 && Math.abs(first[1] - last[1]) < 1e-7) {
      out.pop()
    }
  }
  return out
}

export function normalizePolygonRingsToAmapPath(gcjPolygons) {
  if (!Array.isArray(gcjPolygons) || gcjPolygons.length === 0) {
    return null
  }
  if (gcjPolygons.length === 1) {
    const firstPoly = gcjPolygons[0]
    if (!Array.isArray(firstPoly) || firstPoly.length === 0) {
      return null
    }
    return firstPoly.length === 1 ? firstPoly[0] : firstPoly
  }
  return gcjPolygons
}

export function computeStatBarHeightPx(item, isSelected = false) {
  const ratio = Math.max(0.06, Math.min(1, Number(item?.ratio) || 0.08))
  return Math.round((28 + ratio * 108) * (isSelected ? 1.16 : 1.0))
}

export function estimatePillBox(text, { minWidth = 74, maxWidth = 240, height = 26 } = {}) {
  const str = String(text ?? '')
  let inner = 0
  for (const ch of str) {
    inner += ch.charCodeAt(0) > 0xff ? 12.2 : 7.2
  }
  const width = Math.max(minWidth, Math.min(maxWidth, Math.ceil(inner + 28)))
  return { width, height }
}

function makePillRect(cx, by, width, height) {
  const halfW = width / 2
  return {
    left: cx - halfW,
    right: cx + halfW,
    top: by - height,
    bottom: by,
    width,
    height
  }
}

function computeRectOverlap(a, b, pad = 5) {
  const xOverlap = Math.min(a.right + pad, b.right) - Math.max(a.left - pad, b.left)
  if (xOverlap <= 0) return 0
  const yOverlap = Math.min(a.bottom + pad, b.bottom) - Math.max(a.top - pad, b.top)
  if (yOverlap <= 0) return 0
  return xOverlap * yOverlap
}

function computeOutOfBoundsPenalty(rect, vw, vh, margin = 8) {
  let excess = 0
  if (rect.left < margin) excess += margin - rect.left
  if (rect.top < margin) excess += margin - rect.top
  if (vw > margin * 2 && rect.right > vw - margin) excess += rect.right - (vw - margin)
  if (vh > margin * 2 && rect.bottom > vh - margin) excess += rect.bottom - (vh - margin)
  return excess
}

/**
 * 计算 3D 指标柱微错位与标注胶囊屏幕避让布局
 * 1. 同址或极近距离的柱体在屏幕上水平对称分散，避免柱体重叠
 * 2. 标注胶囊按选中态 -> 数值 -> 柱高优先级尝试候选偏移并检测碰撞，必要时产出引导线起终点
 */
export function resolveStatBarLayout(projectedItems, viewport = { width: 1200, height: 800 }, options = {}) {
  const items = Array.isArray(projectedItems) ? projectedItems : []
  const vw = Math.max(120, Number(viewport?.width) || 1200)
  const vh = Math.max(120, Number(viewport?.height) || 800)
  const clusterRadiusX = Number(options.clusterRadiusX ?? 20)
  const clusterRadiusY = Number(options.clusterRadiusY ?? 14)
  const pad = Number(options.pillPadding ?? 5)
  const margin = Number(options.viewportMargin ?? 8)

  if (items.length === 0) return []

  const results = items.map((item) => {
    const x = Number(item?.x) || 0
    const y = Number(item?.y) || 0
    const barH = Number(item?.barH) || 36
    return {
      id: item?.id,
      barX: x,
      barY: y,
      barDx: 0,
      barH,
      pillOffsetX: 0,
      pillOffsetY: item?.showPill ? -(barH + 10) : 4,
      pillRect: null,
      needsLeaderLine: false,
      leaderStart: { x, y: y - barH },
      leaderEnd: { x, y: y - barH - 10 }
    }
  })

  // Phase 1: 按 (x, y, id) 确定性分组，使用连通分量完成同址微错位
  const sortedIndices = items.map((_, i) => i).sort((a, b) => {
    const dx = (Number(items[a]?.x) || 0) - (Number(items[b]?.x) || 0)
    if (Math.abs(dx) > 1e-6) return dx
    const dy = (Number(items[a]?.y) || 0) - (Number(items[b]?.y) || 0)
    if (Math.abs(dy) > 1e-6) return dy
    return String(items[a]?.id ?? '').localeCompare(String(items[b]?.id ?? ''))
  })

  const visited = new Uint8Array(items.length)
  for (const seedPos of sortedIndices) {
    if (visited[seedPos]) continue
    const component = [seedPos]
    visited[seedPos] = 1
    let head = 0
    while (head < component.length) {
      const curIdx = component[head++]
      const cx = Number(items[curIdx]?.x) || 0
      const cy = Number(items[curIdx]?.y) || 0
      for (const candIdx of sortedIndices) {
        if (visited[candIdx]) continue
        const kx = Number(items[candIdx]?.x) || 0
        const ky = Number(items[candIdx]?.y) || 0
        if (Math.abs(kx - cx) <= clusterRadiusX && Math.abs(ky - cy) <= clusterRadiusY) {
          visited[candIdx] = 1
          component.push(candIdx)
        }
      }
    }

    if (component.length >= 2) {
      // 组内按原 x -> y -> id 排序后对称摊开
      component.sort((a, b) => {
        const dx = (Number(items[a]?.x) || 0) - (Number(items[b]?.x) || 0)
        if (Math.abs(dx) > 1e-6) return dx
        const dy = (Number(items[a]?.y) || 0) - (Number(items[b]?.y) || 0)
        if (Math.abs(dy) > 1e-6) return dy
        return String(items[a]?.id ?? '').localeCompare(String(items[b]?.id ?? ''))
      })
      const n = component.length
      const step = Math.min(20, Math.max(14, Math.floor(48 / Math.max(1, n - 1))))
      component.forEach((origIdx, rank) => {
        const barDx = Math.round((rank - (n - 1) / 2) * step)
        const x = Number(items[origIdx]?.x) || 0
        const y = Number(items[origIdx]?.y) || 0
        const barH = results[origIdx].barH
        results[origIdx].barDx = barDx
        results[origIdx].barX = x + barDx
        results[origIdx].leaderStart = { x: x + barDx, y: y - barH }
      })
    }
  }

  // Phase 2: 为可见标注胶囊分配无碰撞屏幕位置
  const pillIndices = items
    .map((item, idx) => ({ item, idx }))
    .filter(({ item }) => Boolean(item?.showPill))
    .sort((a, b) => {
      const selDiff = (b.item?.isSelected ? 1 : 0) - (a.item?.isSelected ? 1 : 0)
      if (selDiff !== 0) return selDiff
      const valDiff = (Number(b.item?.value) || 0) - (Number(a.item?.value) || 0)
      if (Math.abs(valDiff) > 1e-6) return valDiff
      const hDiff = (Number(b.item?.barH) || 0) - (Number(a.item?.barH) || 0)
      if (Math.abs(hDiff) > 1e-6) return hDiff
      return String(a.item?.id ?? '').localeCompare(String(b.item?.id ?? ''))
    })
    .map(({ idx }) => idx)

  const placedRects = []
  for (const idx of pillIndices) {
    const item = items[idx]
    const res = results[idx]
    const x = Number(item?.x) || 0
    const y = Number(item?.y) || 0
    const barX = res.barX
    const topY = y - res.barH

    const est = estimatePillBox(item?.labelText || '')
    const w = Math.max(40, Number(item?.pillWidth) || est.width)
    const h = Math.max(20, Number(item?.pillHeight) || est.height)

    const idealCx = barX
    const idealBy = topY - 10
    const sideShift1 = w * 0.56 + 10
    const sideShift2 = w * 0.85 + 14

    const candidates = [
      [0, 0],
      [0, -32],
      [0, -64],
      [-sideShift1, -6],
      [sideShift1, -6],
      [-sideShift1, -38],
      [sideShift1, -38],
      [0, -96],
      [-sideShift1, 22],
      [sideShift1, 22],
      [-sideShift2, -70],
      [sideShift2, -70],
      [0, -128]
    ]

    let chosenCx = idealCx
    let chosenBy = idealBy
    let chosenRect = makePillRect(chosenCx, chosenBy, w, h)
    let bestScore = Infinity

    for (const [dx, dy] of candidates) {
      const cx = idealCx + dx
      const by = idealBy + dy
      const rect = makePillRect(cx, by, w, h)

      let overlapCount = 0
      let overlapArea = 0
      for (const existing of placedRects) {
        const area = computeRectOverlap(rect, existing, pad)
        if (area > 0) {
          overlapCount += 1
          overlapArea += area
        }
      }
      const oob = computeOutOfBoundsPenalty(rect, vw, vh, margin)
      if (overlapCount === 0 && oob === 0) {
        chosenCx = cx
        chosenBy = by
        chosenRect = rect
        bestScore = 0
        break
      }

      const dist = Math.hypot(dx, dy)
      const score = overlapCount * 100000 + overlapArea * 10 + oob * 500 + dist
      if (score < bestScore) {
        bestScore = score
        chosenCx = cx
        chosenBy = by
        chosenRect = rect
      }
    }

    placedRects.push(chosenRect)
    res.pillRect = chosenRect
    res.pillOffsetX = Math.round(chosenCx - x)
    res.pillOffsetY = Math.round(chosenBy - y)
    res.leaderStart = { x: barX, y: topY }
    res.leaderEnd = { x: chosenCx, y: chosenBy }
    res.needsLeaderLine = Math.hypot(chosenCx - barX, chosenBy - (y - res.barH - 8)) > 10
  }

  return results
}


export function haversineDistanceKm(lng1, lat1, lng2, lat2) {
  const rad = Math.PI / 180
  const dLat = (Number(lat2) - Number(lat1)) * rad
  const dLng = (Number(lng2) - Number(lng1)) * rad
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(Number(lat1) * rad) *
      Math.cos(Number(lat2) * rad) *
      Math.sin(dLng / 2) *
      Math.sin(dLng / 2)
  return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)))
}

/**
 * 缩放 < 11 时对同址/极近 GCJ-02 点位按对称经度微错位展开，保证 WebGL 3D 六棱柱相互分离；
 * 缩放 >= 11 进入城区分区尺度后无缝收敛回真实坐标。
 */
export function spreadColocatedGcjPoints(points, zoom = 5) {
  const list = Array.isArray(points) ? points : []
  const z = Number(zoom) || 5
  const out = list.map((p) => ({
    id: p?.id,
    lng: Number(p?.gcjLng ?? p?.lng) || 0,
    lat: Number(p?.gcjLat ?? p?.lat) || 0,
    spreadApplied: false
  }))
  if (list.length <= 1 || z >= 11) {
    return out
  }

  const thresholdDeg = Math.max(0.02, 0.22 * Math.pow(2, 5 - z))
  const indices = list.map((_, i) => i).sort((a, b) => {
    const dx = out[a].lng - out[b].lng
    if (Math.abs(dx) > 1e-7) return dx
    const dy = out[a].lat - out[b].lat
    if (Math.abs(dy) > 1e-7) return dy
    return String(out[a].id ?? '').localeCompare(String(out[b].id ?? ''))
  })

  const visited = new Uint8Array(list.length)
  for (const seed of indices) {
    if (visited[seed]) continue
    const comp = [seed]
    visited[seed] = 1
    let head = 0
    while (head < comp.length) {
      const cur = comp[head++]
      for (const cand of indices) {
        if (visited[cand]) continue
        if (
          Math.abs(out[cand].lng - out[cur].lng) <= thresholdDeg &&
          Math.abs(out[cand].lat - out[cur].lat) <= thresholdDeg
        ) {
          visited[cand] = 1
          comp.push(cand)
        }
      }
    }
    if (comp.length >= 2) {
      comp.sort((a, b) => {
        const dx = out[a].lng - out[b].lng
        if (Math.abs(dx) > 1e-7) return dx
        const dy = out[a].lat - out[b].lat
        if (Math.abs(dy) > 1e-7) return dy
        return String(out[a].id ?? '').localeCompare(String(out[b].id ?? ''))
      })
      const stepDeg = thresholdDeg * 0.72
      const n = comp.length
      comp.forEach((origIdx, rank) => {
        const dLng = (rank - (n - 1) / 2) * stepDeg
        out[origIdx].lng += dLng
        out[origIdx].spreadApplied = Math.abs(dLng) > 1e-9
      })
    }
  }

  return out
}

/**
 * 构建 Loca.PolygonLayer 真 3D 省域立体挤压墙体 GeoJSON
 */
export function buildLocaProvinceGeoJson(
  provinceEntries,
  activeProvince = '',
  provinceValues = {},
  { isDark = true, accentHex = '#2563eb' } = {}
) {
  const entries = Array.isArray(provinceEntries) ? provinceEntries : []
  const values = provinceValues && typeof provinceValues === 'object' ? provinceValues : {}

  let maxVal = 0
  for (const raw of Object.values(values)) {
    const v = Number(raw)
    if (Number.isFinite(v) && v > maxVal) maxVal = v
  }
  const safeMax = Math.max(1e-6, maxVal)

  const features = []
  for (const entry of entries) {
    if (!entry || !Array.isArray(entry.gcjPolygons) || entry.gcjPolygons.length === 0) continue
    const shortName = entry.shortName
    const val = Math.max(0, Number(values[shortName]) || 0)
    const ratio = val > 0 ? Math.min(1, Math.sqrt(val / safeMax)) : 0
    const isActive = Boolean(activeProvince && activeProvince === shortName)

    let height = 2400
    let topColor = isDark ? 'rgba(15, 23, 42, 0.14)' : 'rgba(148, 163, 184, 0.12)'
    let sideTopColor = isDark ? 'rgba(59, 130, 246, 0.42)' : 'rgba(59, 130, 246, 0.35)'
    let sideBottomColor = isDark ? 'rgba(15, 23, 42, 0.05)' : 'rgba(148, 163, 184, 0.06)'

    if (activeProvince) {
      if (isActive) {
        height = 24000
        topColor = isDark ? 'rgba(56, 189, 248, 0.22)' : 'rgba(14, 165, 233, 0.16)'
        sideTopColor = 'rgba(56, 189, 248, 0.92)'
        sideBottomColor = 'rgba(12, 74, 110, 0.28)'
      } else {
        height = val > 0 ? 7500 : 2400
        topColor = isDark ? 'rgba(2, 8, 22, 0.26)' : 'rgba(148, 163, 184, 0.16)'
        sideTopColor = isDark ? 'rgba(30, 58, 138, 0.35)' : 'rgba(100, 116, 139, 0.28)'
        sideBottomColor = 'rgba(2, 8, 22, 0.05)'
      }
    } else if (val > 0) {
      height = Math.round(9000 + ratio * 22000)
      topColor = hexToRgba(accentHex, isDark ? 0.16 + ratio * 0.16 : 0.12 + ratio * 0.14)
      sideTopColor = hexToRgba(accentHex, 0.85)
      sideBottomColor = hexToRgba(accentHex, 0.16)
    }

    features.push({
      type: 'Feature',
      properties: {
        shortName,
        name: entry.name || shortName,
        value: val,
        isActive,
        height,
        topColor,
        sideTopColor,
        sideBottomColor
      },
      geometry: {
        type: 'MultiPolygon',
        coordinates: entry.gcjPolygons
      }
    })
  }

  return {
    type: 'FeatureCollection',
    features
  }
}

/**
 * 构建 Loca.PrismLayer 真 3D WebGL 六棱柱指标柱 GeoJSON
 */
export function buildLocaPrismGeoJson(
  statItems,
  selectedId = null,
  metricColor = '#38bdf8',
  zoom = 5,
  toGcjFn = null
) {
  const items = Array.isArray(statItems) ? statItems : []
  const convert = typeof toGcjFn === 'function' ? toGcjFn : (lng, lat) => [lng, lat]

  const gcjInputs = []
  const validItems = []
  items.forEach((item, idx) => {
    const p = item?.project
    const lng = Number(item?.lng ?? p?.longitude ?? p?.lng)
    const lat = Number(item?.lat ?? p?.latitude ?? p?.lat)
    if (!Number.isFinite(lng) || !Number.isFinite(lat)) return
    const [gcjLng, gcjLat] = convert(lng, lat)
    const id = p?.projectId != null ? String(p.projectId) : `${lng}:${lat}:${idx}`
    gcjInputs.push({ id, gcjLng, gcjLat })
    validItems.push({ item, p, id, origGcj: [gcjLng, gcjLat] })
  })

  const spreadCoords = spreadColocatedGcjPoints(gcjInputs, zoom)
  const features = validItems.map(({ item, p, id }, idx) => {
    const sp = spreadCoords[idx]
    const isSelected = p?.projectId != null && p.projectId === selectedId
    const baseHex = isSelected ? '#93c5fd' : (metricColor || '#38bdf8')
    const heightPx = computeStatBarHeightPx(item, isSelected)
    return {
      type: 'Feature',
      properties: {
        id,
        projectId: p?.projectId ?? null,
        name: p?.projectName || '项目',
        ratio: Number(item?.ratio) || 0.08,
        value: Number(item?.value) || 0,
        isSelected,
        heightPx,
        radiusPx: isSelected ? 13 : 10,
        topColor: shiftHexColor(baseHex, isSelected ? 54 : 40),
        sideTopColor: shiftHexColor(baseHex, 18),
        sideBottomColor: hexToRgba(baseHex, 0.28)
      },
      geometry: {
        type: 'Point',
        coordinates: [sp.lng, sp.lat]
      }
    }
  })

  return {
    type: 'FeatureCollection',
    features
  }
}

/**
 * 构建 Loca.PulseLinkLayer 真 3D 抛物线飞线 GeoJSON（仅渲染显式传入的项目树父子关联飞线）
 */
export function buildLocaPulseLinkGeoJson(flyArcs = [], { toGcjFn = null } = {}) {
  const convert = typeof toGcjFn === 'function' ? toGcjFn : (lng, lat) => [lng, lat]
  const arcs = Array.isArray(flyArcs) ? flyArcs : []
  const features = []

  for (const arc of arcs) {
    if (!Array.isArray(arc?.from) || !Array.isArray(arc?.to)) continue
    const fLng = Number(arc.from[0])
    const fLat = Number(arc.from[1])
    const tLng = Number(arc.to[0])
    const tLat = Number(arc.to[1])
    if (!Number.isFinite(fLng) || !Number.isFinite(fLat) || !Number.isFinite(tLng) || !Number.isFinite(tLat)) {
      continue
    }
    const distanceKm = haversineDistanceKm(fLng, fLat, tLng, tLat)
    const fromGcj = convert(fLng, fLat)
    const toGcj = convert(tLng, tLat)
    features.push({
      type: 'Feature',
      properties: {
        distanceKm: Math.round(distanceKm),
        arcHeightMeters: Math.round(Math.max(95000, Math.min(850000, distanceKm * 360))),
        hasStale: Boolean(arc.hasStale)
      },
      geometry: {
        type: 'LineString',
        coordinates: [fromGcj, toGcj]
      }
    })
  }

  return {
    type: 'FeatureCollection',
    features
  }
}

/**
 * 构建 Loca.ScatterLayer 动态脉冲呼吸光环点位 GeoJSON
 */
export function buildLocaScatterGeoJson(projects = [], selectedId = null, toGcjFn = null) {
  const convert = typeof toGcjFn === 'function' ? toGcjFn : (lng, lat) => [lng, lat]
  const list = Array.isArray(projects) ? projects : []
  const features = []
  for (const p of list) {
    const lng = Number(p?.longitude ?? p?.lng)
    const lat = Number(p?.latitude ?? p?.lat)
    if (!Number.isFinite(lng) || !Number.isFinite(lat)) continue
    features.push({
      type: 'Feature',
      properties: {
        projectId: p?.projectId ?? null,
        isSelected: Boolean(selectedId != null && p?.projectId === selectedId),
        hasStale: Boolean(p?.hasStaleModules)
      },
      geometry: {
        type: 'Point',
        coordinates: convert(lng, lat)
      }
    })
  }
  return {
    type: 'FeatureCollection',
    features
  }
}

/**
 * 离屏绘制 128×128 霓虹同心波纹贴图（自包含 DataURL，不依赖外部 CDN 资源）
 */
export function createPulseRingTextureDataUrl(colorHex = '#38bdf8') {
  if (typeof document === 'undefined') return ''
  try {
    const canvas = document.createElement('canvas')
    canvas.width = 128
    canvas.height = 128
    const ctx = canvas.getContext('2d')
    if (!ctx) return ''

    const grad = ctx.createRadialGradient(64, 64, 6, 64, 64, 60)
    grad.addColorStop(0, hexToRgba(colorHex, 0.92))
    grad.addColorStop(0.35, hexToRgba(colorHex, 0.42))
    grad.addColorStop(0.75, hexToRgba(colorHex, 0.14))
    grad.addColorStop(1, hexToRgba(colorHex, 0))
    ctx.fillStyle = grad
    ctx.fillRect(0, 0, 128, 128)

    ctx.beginPath()
    ctx.arc(64, 64, 42, 0, Math.PI * 2)
    ctx.lineWidth = 3
    ctx.strokeStyle = hexToRgba(colorHex, 0.78)
    ctx.stroke()

    ctx.beginPath()
    ctx.arc(64, 64, 22, 0, Math.PI * 2)
    ctx.lineWidth = 2.5
    ctx.strokeStyle = 'rgba(224, 242, 254, 0.9)'
    ctx.stroke()

    return canvas.toDataURL('image/png')
  } catch {
    return ''
  }
}
