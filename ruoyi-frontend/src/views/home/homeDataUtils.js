import {
  PROJECT_CITY_PRESETS,
  hasValidProjectCoords,
  parseDistrictTextToParts
} from '../../utils/projectLocationUtils.js'

export const SCENE_META_MAP = Object.freeze({
  GENERAL: { label: '常规综合', color: '#3b82f6' },
  OFFICE: { label: '办公/政务', color: '#3b82f6' },
  NORTH_HEATING: { label: '北方电采暖', color: '#3b82f6' },
  SCHOOL: { label: '学校/园区', color: '#f59e0b' },
  HOSPITAL_24H: { label: '医院 24h', color: '#10b981' },
  MUNICIPAL_STREETLIGHT: { label: '市政路灯', color: '#a855f7' }
})

export const STAT_METRIC_MODES = Object.freeze({
  MARKER: { id: 'MARKER', label: '点位聚合', unit: '', color: '#3b82f6' },
  PV_CAP: { id: 'PV_CAP', label: '光伏装机', unit: 'kWp', color: '#38bdf8' },
  ESS_CAP: { id: 'ESS_CAP', label: '储能容量', unit: 'kWh', color: '#10b981' },
  ANNUAL_LOAD: { id: 'ANNUAL_LOAD', label: '年用电量', unit: 'MWh', color: '#f59e0b' },
  ANNUAL_SAVINGS: { id: 'ANNUAL_SAVINGS', label: '年节费收益', unit: '万元', color: '#a855f7' }
})

export const STAT_METRIC_LIST = Object.freeze(Object.values(STAT_METRIC_MODES))

export function getSceneMeta(sceneType) {
  return SCENE_META_MAP[sceneType] || SCENE_META_MAP.GENERAL
}

export function extractLeafProjects(projects) {
  return (Array.isArray(projects) ? projects : []).filter((p) => p && p.nodeType !== 'GROUP')
}

/**
 * 省级行政区短名归一化（注意将长后缀放前面，避免“维吾尔自治区”只截掉“自治区”）
 */
export function normalizeProvinceShortName(raw) {
  const target = typeof raw === 'string' ? raw.trim() : ''
  if (!target) return ''
  return target.replace(/(维吾尔自治区|回族自治区|壮族自治区|特别行政区|自治区|省|市)$/u, '') || target
}

export function resolveProvinceName(project) {
  const raw = typeof project?.provinceName === 'string' ? project.provinceName.trim() : ''
  const fromAddress = !raw
    ? parseDistrictTextToParts(project?.locationAddress).provinceName
    : ''
  const target = raw || fromAddress
  if (!target) {
    return '未分省'
  }
  return normalizeProvinceShortName(target)
}

function resolveCityName(project) {
  const raw = typeof project?.cityName === 'string' ? project.cityName.trim() : ''
  const fromAddress = !raw
    ? parseDistrictTextToParts(project?.locationAddress).cityName
    : ''
  return raw || fromAddress || '未分市'
}

function resolveProvinceCenter(rawProvinceName, locatedMembers) {
  if (locatedMembers.length > 0) {
    const lng = locatedMembers.reduce((s, p) => s + Number(p.longitude), 0) / locatedMembers.length
    const lat = locatedMembers.reduce((s, p) => s + Number(p.latitude), 0) / locatedMembers.length
    return { lng, lat }
  }
  const short = normalizeProvinceShortName(rawProvinceName)
  const preset = PROJECT_CITY_PRESETS.find(
    (c) =>
      c.provinceName === rawProvinceName ||
      normalizeProvinceShortName(c.provinceName) === short ||
      c.provinceName.startsWith(rawProvinceName)
  )
  if (preset) {
    return { lng: preset.lon, lat: preset.lat }
  }
  return null
}

function resolveCityCenter(cityName, locatedMembers) {
  if (locatedMembers.length > 0) {
    const lng = locatedMembers.reduce((s, p) => s + Number(p.longitude), 0) / locatedMembers.length
    const lat = locatedMembers.reduce((s, p) => s + Number(p.latitude), 0) / locatedMembers.length
    return { lng, lat }
  }
  const clean = typeof cityName === 'string' ? cityName.trim() : ''
  if (!clean) return null
  const preset = PROJECT_CITY_PRESETS.find(
    (c) => c.cityName === clean || c.cityName.startsWith(clean) || clean.startsWith(c.cityName)
  )
  return preset ? { lng: preset.lon, lat: preset.lat } : null
}

function toFiniteNumber(val, fallback = 0) {
  const num = Number(val)
  return Number.isFinite(num) ? num : fallback
}

export function formatCapacityKw(kw) {
  const v = Math.max(0, toFiniteNumber(kw, 0))
  if (v >= 1000) {
    return `${(v / 1000).toFixed(2)} MWp`
  }
  return `${v >= 100 ? v.toFixed(0) : v.toFixed(1)} kWp`
}

export function formatEnergyKwh(kwh) {
  const v = Math.max(0, toFiniteNumber(kwh, 0))
  if (v >= 10000000) {
    return `${(v / 10000).toFixed(1)} 万kWh`
  }
  if (v >= 1000) {
    return `${(v / 1000).toFixed(1)} MWh`
  }
  return `${v >= 100 ? v.toFixed(0) : v.toFixed(1)} kWh`
}

export function formatCurrencyYuan(yuan) {
  const v = toFiniteNumber(yuan, 0)
  const abs = Math.abs(v)
  if (abs >= 10000) {
    return `${(v / 10000).toFixed(2)} 万元`
  }
  return `${Math.round(v)} 元`
}

/**
 * 汇总首页核心 KPI（支持全国总览与单省下钻重算）及省/市分布 Top 5
 */
export function buildHomeOverview(projects, serverOverview = null, options = {}) {
  const leaves = extractLeafProjects(projects)
  const provinceFilter = typeof options?.provinceFilter === 'string'
    ? normalizeProvinceShortName(options.provinceFilter)
    : ''
  const rawTopN = Number(options?.topN)
  const topN = Number.isFinite(rawTopN) ? Math.max(1, Math.min(15, Math.round(rawTopN))) : 5

  const globalProvinceBuckets = new Map()
  const provinceProjectCounts = {}

  for (const p of leaves) {
    const provKey = resolveProvinceName(p)
    if (provKey !== '未分省') {
      provinceProjectCounts[provKey] = (provinceProjectCounts[provKey] || 0) + 1
    }
    if (!globalProvinceBuckets.has(provKey)) {
      globalProvinceBuckets.set(provKey, {
        name: provKey,
        rawName: p.provinceName || provKey,
        count: 0,
        locatedMembers: []
      })
    }
    const bucket = globalProvinceBuckets.get(provKey)
    bucket.count += 1
    if (hasValidProjectCoords(p)) {
      bucket.locatedMembers.push(p)
    }
  }

  const provinceTop5 = Array.from(globalProvinceBuckets.values())
    .sort((a, b) => {
      if (a.name === '未分省' && b.name !== '未分省') return 1
      if (b.name === '未分省' && a.name !== '未分省') return -1
      return b.count - a.count
    })
    .slice(0, topN)
    .map((b) => {
      const center = resolveProvinceCenter(b.rawName, b.locatedMembers)
      return {
        name: b.name,
        count: b.count,
        lng: center?.lng ?? null,
        lat: center?.lat ?? null
      }
    })

  const scopedLeaves = provinceFilter
    ? leaves.filter((p) => resolveProvinceName(p) === provinceFilter)
    : leaves
  const located = scopedLeaves.filter((p) => hasValidProjectCoords(p))
  const unlocated = scopedLeaves.filter((p) => !hasValidProjectCoords(p))

  const summary = serverOverview?.summary && typeof serverOverview.summary === 'object'
    ? serverOverview.summary
    : {}
  const projectMetricsById = serverOverview?.projectMetrics && typeof serverOverview.projectMetrics === 'object'
    ? serverOverview.projectMetrics
    : {}

  const provinceMetricMaps = {
    MARKER: { ...provinceProjectCounts },
    PV_CAP: {},
    ESS_CAP: {},
    ANNUAL_LOAD: {},
    ANNUAL_SAVINGS: {}
  }

  for (const p of leaves) {
    const provKey = resolveProvinceName(p)
    if (provKey === '未分省') continue
    const pm = projectMetricsById[String(p.projectId)]
    if (!pm || typeof pm !== 'object') continue
    provinceMetricMaps.PV_CAP[provKey] = (provinceMetricMaps.PV_CAP[provKey] || 0) + Math.max(0, toFiniteNumber(pm.pvInstalledCapKw, 0))
    provinceMetricMaps.ESS_CAP[provKey] = (provinceMetricMaps.ESS_CAP[provKey] || 0) + Math.max(0, toFiniteNumber(pm.essMaxCapacityKwh, 0))
    provinceMetricMaps.ANNUAL_LOAD[provKey] = (provinceMetricMaps.ANNUAL_LOAD[provKey] || 0) + Math.max(0, toFiniteNumber(pm.annualLoadKwh, 0))
    provinceMetricMaps.ANNUAL_SAVINGS[provKey] = (provinceMetricMaps.ANNUAL_SAVINGS[provKey] || 0) + Math.max(0, toFiniteNumber(pm.annualSavingsYuan, 0))
  }

  let pvStorageCount = 0
  let rooftopPvCount = 0
  let staleCount = 0
  let surveyPctSum = 0
  let surveyPctCount = 0

  let scopedPvCapKw = 0
  let scopedEssCapKwh = 0
  let scopedAnnualPvGenKwh = 0
  let scopedAnnualLoadKwh = 0
  let scopedAnnualSavingsYuan = 0
  let scopedPendingQuality = 0
  let scopedScadaCount = 0

  const cityBuckets = new Map()

  for (const p of scopedLeaves) {
    if (p.hasPvStorage) pvStorageCount += 1
    if (p.hasRooftopPv) rooftopPvCount += 1
    if (p.hasStaleModules) staleCount += 1
    if (p.surveyCompletenessPct !== null && p.surveyCompletenessPct !== undefined && p.surveyCompletenessPct !== '') {
      const pct = Number(p.surveyCompletenessPct)
      if (Number.isFinite(pct)) {
        surveyPctSum += Math.max(0, Math.min(100, pct))
        surveyPctCount += 1
      }
    }

    const pm = projectMetricsById[String(p.projectId)]
    if (pm && typeof pm === 'object') {
      scopedPvCapKw += Math.max(0, toFiniteNumber(pm.pvInstalledCapKw, 0))
      scopedEssCapKwh += Math.max(0, toFiniteNumber(pm.essMaxCapacityKwh, 0))
      scopedAnnualPvGenKwh += Math.max(0, toFiniteNumber(pm.annualPvGenKwh, 0))
      scopedAnnualLoadKwh += Math.max(0, toFiniteNumber(pm.annualLoadKwh, 0))
      scopedAnnualSavingsYuan += toFiniteNumber(pm.annualSavingsYuan, 0)
      scopedPendingQuality += Math.max(0, toFiniteNumber(pm.pendingQualityIssues, 0))
      if (pm.hasScada) scopedScadaCount += 1
    }

    if (provinceFilter) {
      const cityKey = resolveCityName(p)
      if (!cityBuckets.has(cityKey)) {
        cityBuckets.set(cityKey, { name: cityKey, count: 0, locatedMembers: [] })
      }
      const cb = cityBuckets.get(cityKey)
      cb.count += 1
      if (hasValidProjectCoords(p)) {
        cb.locatedMembers.push(p)
      }
    }
  }

  const cityTop5 = provinceFilter
    ? Array.from(cityBuckets.values())
        .sort((a, b) => {
          if (a.name === '未分市' && b.name !== '未分市') return 1
          if (b.name === '未分市' && a.name !== '未分市') return -1
          return b.count - a.count
        })
        .slice(0, topN)
        .map((b) => {
          const center = resolveCityCenter(b.name, b.locatedMembers)
          return {
            name: b.name,
            count: b.count,
            lng: center?.lng ?? null,
            lat: center?.lat ?? null
          }
        })
    : []

  const totalCount = scopedLeaves.length
  const locatedCount = located.length
  const avgSurveyPct = surveyPctCount > 0 ? Math.round(surveyPctSum / surveyPctCount) : 0
  const provinceCount = provinceFilter
    ? (scopedLeaves.length > 0 ? 1 : 0)
    : Object.keys(provinceProjectCounts).length

  return {
    activeProvince: provinceFilter,
    totalCount,
    locatedCount,
    unlocatedCount: unlocated.length,
    provinceCount,
    pvStorageCount: provinceFilter ? pvStorageCount : Math.max(pvStorageCount, toFiniteNumber(summary.pvStorageCount, 0)),
    rooftopPvCount: provinceFilter ? rooftopPvCount : Math.max(rooftopPvCount, toFiniteNumber(summary.rooftopPvCount, 0)),
    staleCount: provinceFilter ? staleCount : Math.max(staleCount, toFiniteNumber(summary.staleProjectCount, 0)),
    scadaCount: provinceFilter ? scopedScadaCount : Math.max(scopedScadaCount, toFiniteNumber(summary.scadaCount, 0)),
    pendingQualityIssues: provinceFilter
      ? scopedPendingQuality
      : Math.max(scopedPendingQuality, toFiniteNumber(summary.pendingQualityIssues, 0)),
    totalPvCapKw: provinceFilter ? scopedPvCapKw : toFiniteNumber(summary.totalPvCapKw, scopedPvCapKw),
    totalEssCapKwh: provinceFilter ? scopedEssCapKwh : toFiniteNumber(summary.totalEssCapKwh, scopedEssCapKwh),
    totalAnnualPvGenKwh: provinceFilter
      ? scopedAnnualPvGenKwh
      : toFiniteNumber(summary.totalAnnualPvGenKwh, scopedAnnualPvGenKwh),
    totalAnnualLoadKwh: provinceFilter
      ? scopedAnnualLoadKwh
      : toFiniteNumber(summary.totalAnnualLoadKwh, scopedAnnualLoadKwh),
    totalAnnualSavingsYuan: provinceFilter
      ? scopedAnnualSavingsYuan
      : toFiniteNumber(summary.totalAnnualSavingsYuan, scopedAnnualSavingsYuan),
    avgSurveyPct,
    locatedProjects: located,
    provinceTop5,
    cityTop5,
    provinceProjectCounts,
    provinceMetricMaps,
    projectMetricsById
  }
}

/**
 * 列表关键词、快捷状态与省域下钻筛选
 */
export function filterHomeProjects(projects, { keyword = '', filter = 'ALL', provinceFilter = '' } = {}) {
  const leaves = extractLeafProjects(projects)
  const q = typeof keyword === 'string' ? keyword.trim().toLowerCase() : ''
  const prov = typeof provinceFilter === 'string' ? normalizeProvinceShortName(provinceFilter) : ''

  return leaves.filter((p) => {
    if (prov && resolveProvinceName(p) !== prov) return false
    if (filter === 'PV_STORAGE' && !p.hasPvStorage) return false
    if (filter === 'ROOFTOP_PV' && !p.hasRooftopPv) return false
    if (filter === 'STALE' && !p.hasStaleModules) return false
    if (filter === 'UNLOCATED' && hasValidProjectCoords(p)) return false
    if (q) {
      const text = [
        p.projectName,
        p.projectCode,
        p.provinceName,
        p.cityName,
        p.districtName,
        p.regionName,
        p.locationAddress
      ]
        .filter(Boolean)
        .join(' ')
        .toLowerCase()
      if (!text.includes(q)) return false
    }
    return true
  })
}

/**
 * 生成 3D 统计柱图层所需的归一化高度与展示标签
 */
export function buildStatBarItems(locatedProjects, projectMetricsById = {}, metricMode = 'PV_CAP') {
  const mode = STAT_METRIC_MODES[metricMode] && metricMode !== 'MARKER'
    ? metricMode
    : 'PV_CAP'
  const list = Array.isArray(locatedProjects) ? locatedProjects.filter((p) => hasValidProjectCoords(p)) : []
  const metricsMap = projectMetricsById && typeof projectMetricsById === 'object' ? projectMetricsById : {}

  const rawEntries = list.map((p) => {
    const pm = metricsMap[String(p.projectId)] || {}
    let rawValue = 0
    if (mode === 'PV_CAP') {
      rawValue = Math.max(0, toFiniteNumber(pm.pvInstalledCapKw, 0))
    } else if (mode === 'ESS_CAP') {
      rawValue = Math.max(0, toFiniteNumber(pm.essMaxCapacityKwh, 0))
    } else if (mode === 'ANNUAL_LOAD') {
      rawValue = Math.max(0, toFiniteNumber(pm.annualLoadKwh, 0))
    } else if (mode === 'ANNUAL_SAVINGS') {
      rawValue = Math.max(0, toFiniteNumber(pm.annualSavingsYuan, 0))
    }
    return { project: p, rawValue }
  })

  const maxValue = rawEntries.reduce((m, item) => Math.max(m, item.rawValue), 0)

  const sortedByVal = [...rawEntries].sort((a, b) => b.rawValue - a.rawValue)
  const topIds = new Set(
    sortedByVal
      .filter((x) => x.rawValue > 0)
      .slice(0, 10)
      .map((x) => x.project.projectId)
  )

  return rawEntries.map(({ project, rawValue }) => {
    const ratio = rawValue > 0 && maxValue > 0
      ? 0.18 + 0.82 * Math.sqrt(rawValue / maxValue)
      : 0.08
    let formattedValue = '0'
    if (mode === 'PV_CAP') {
      formattedValue = formatCapacityKw(rawValue)
    } else if (mode === 'ESS_CAP' || mode === 'ANNUAL_LOAD') {
      formattedValue = formatEnergyKwh(rawValue)
    } else if (mode === 'ANNUAL_SAVINGS') {
      formattedValue = formatCurrencyYuan(rawValue)
    }

    return {
      project,
      lng: Number(project.longitude),
      lat: Number(project.latitude),
      rawValue,
      ratio,
      formattedValue,
      isTopLabel: topIds.has(project.projectId)
    }
  })
}

/**
 * 构建项目树（GROUP 目录 ↔ 下属节点）三维流光飞线拓扑
 */
export function buildProjectTreeFlylines(projects, { provinceFilter = '' } = {}) {
  const list = Array.isArray(projects) ? projects.filter((p) => p && p.projectId != null) : []
  if (list.length === 0) {
    return { arcs: [], hubs: [] }
  }

  const provFilter = typeof provinceFilter === 'string'
    ? normalizeProvinceShortName(provinceFilter)
    : ''

  const nodeById = new Map()
  const childrenByParent = new Map()
  for (const p of list) {
    const pid = Number(p.projectId)
    nodeById.set(pid, p)
    const parentId = Number(p.parentId || 0)
    if (!childrenByParent.has(parentId)) {
      childrenByParent.set(parentId, [])
    }
    childrenByParent.get(parentId).push(p)
  }

  const coordMemo = new Map()

  const resolveNodeCoord = (nodeId) => {
    if (coordMemo.has(nodeId)) return coordMemo.get(nodeId)

    const node = nodeById.get(nodeId)
    let result = null
    if (node && node.nodeType !== 'GROUP' && hasValidProjectCoords(node)) {
      result = {
        lng: Number(node.longitude),
        lat: Number(node.latitude),
        explicit: true
      }
    }

    coordMemo.set(nodeId, result)
    return result
  }

  const provMemo = new Map()
  const collectNodeProvinces = (nodeId) => {
    if (provMemo.has(nodeId)) return provMemo.get(nodeId)
    const set = new Set()
    provMemo.set(nodeId, set)
    const node = nodeById.get(nodeId)
    if (!node) return set
    if (node.nodeType !== 'GROUP') {
      const pName = resolveProvinceName(node)
      if (pName !== '未分省') set.add(pName)
    } else {
      const children = childrenByParent.get(nodeId) || []
      for (const c of children) {
        for (const cp of collectNodeProvinces(Number(c.projectId))) {
          set.add(cp)
        }
      }
    }
    return set
  }

  const arcs = []
  const hubChildCounts = new Map()

  for (const child of list) {
    const childId = Number(child.projectId)
    const parentId = Number(child.parentId || 0)
    if (!parentId || !nodeById.has(parentId)) continue

    const parent = nodeById.get(parentId)
    const childCoord = resolveNodeCoord(childId)
    const parentCoord = resolveNodeCoord(parentId)
    if (!childCoord || !parentCoord) continue

    const spanDeg = Math.hypot(childCoord.lng - parentCoord.lng, childCoord.lat - parentCoord.lat)
    if (spanDeg < 0.002) continue

    if (provFilter) {
      const childProvs = collectNodeProvinces(childId)
      const parentProvs = collectNodeProvinces(parentId)
      if (!childProvs.has(provFilter) && !parentProvs.has(provFilter)) {
        continue
      }
    }

    arcs.push({
      id: `${childId}->${parentId}`,
      hubId: parentId,
      hubName: parent.projectName || '区域汇总中心',
      projectId: childId,
      projectName: child.projectName || '项目节点',
      from: [childCoord.lng, childCoord.lat],
      to: [parentCoord.lng, parentCoord.lat],
      hasStale: Boolean(child.hasStaleModules || parent.hasStaleModules)
    })
    hubChildCounts.set(parentId, (hubChildCounts.get(parentId) || 0) + 1)
  }

  const hubs = []
  for (const [hubId, childCount] of hubChildCounts.entries()) {
    const parent = nodeById.get(hubId)
    const coord = resolveNodeCoord(hubId)
    if (parent && coord) {
      hubs.push({
        projectId: hubId,
        projectName: parent.projectName || '区域汇总中心',
        lng: coord.lng,
        lat: coord.lat,
        childCount
      })
    }
  }

  return { arcs, hubs }
}
