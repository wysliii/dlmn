/**
 * 供暖设计热负荷计算器纯函数联动工具（GB 50736-2012）
 */

export const CUSTOM_CITY_KEY = 'CUSTOM'
export const CUSTOM_TIER = '自定义'
export const MAX_ZONES = 50

export const ERA_OPTIONS = [
  { code: 'PRE_1980', label: '1980年前(无保温)' },
  { code: 'Y1980_2005', label: '1980-2005' },
  { code: 'Y2005_2015', label: '2005-2015(节能50%)' },
  { code: 'Y2015_PLUS', label: '2015年后(节能65%)' },
  { code: 'RETROFITTED', label: '节能改造后' }
]

export const BUILDING_TYPE_OPTIONS = ['公建', '政府', '学校', '酒店', '医院']

export const TERMINAL_OPTIONS = [
  { code: 'RADIATOR', label: '散热器', hint: '净高>4m 每米+2%（上限15%）' },
  { code: 'FLOOR_RADIANT', label: '地暖(地面辐射)', hint: '净高>4m 每米+1%（上限8%）' },
  { code: 'FAN_COIL', label: '风机盘管', hint: '净高>4m 每米+2%（上限15%）' }
]

export const SOLAR_LEVEL_OPTIONS = [
  { code: 'SUNNY', label: '晴天' },
  { code: 'CLOUDY', label: '多云' },
  { code: 'OVERCAST', label: '阴天' }
]

export const ORIENTATION_OPTIONS = [
  { code: 'S', label: '南' },
  { code: 'SE', label: '东南' },
  { code: 'SW', label: '西南' },
  { code: 'E', label: '东' },
  { code: 'W', label: '西' },
  { code: 'N', label: '北' },
  { code: 'ALL', label: '全向' }
]

export const ENVELOPE_PARTS = ['wall', 'win', 'roof', 'floor']

export const PART_LABELS = {
  wall: '外墙',
  win: '外窗',
  roof: '屋面',
  floor: '地面'
}

export function getEraLabel(code) {
  const hit = ERA_OPTIONS.find((e) => e.code === code)
  return hit ? hit.label : code || ''
}

export function getDefaultTier(params, eraCode, part) {
  if (!params || !params.eraDefaults) return ''
  const def = params.eraDefaults[eraCode || 'Y2015_PLUS']
  return def ? def[part] || '' : ''
}

export function lookupTierU(params, part, tier) {
  if (!params || !params.envelopeTiers || !tier) return null
  const list = params.envelopeTiers[part] || []
  const hit = list.find((item) => item.tier === tier)
  return hit ? Number(hit.u) : null
}

export function ensureZoneStructure(zone) {
  if (!zone.envelope) zone.envelope = {}
  for (const part of ENVELOPE_PARTS) {
    if (!zone.envelope[part]) {
      zone.envelope[part] = { tier: '', u: null, k: 1.0, tierOverridden: false, uOverridden: false }
    }
    if (zone.envelope[part].k === undefined || zone.envelope[part].k === null) {
      zone.envelope[part].k = 1.0
    }
  }
  if (!zone.infil) {
    zone.infil = { n1: 0.30, openPerHour: 2, openMinutes: 5, n2: 4 }
  }
  if (!zone.gains) {
    zone.gains = { sensibleWPerPerson: 70, lightingWPerM2: 8 }
  }
  if (!zone.fieldSources) {
    zone.fieldSources = {}
  }
  return zone
}

/**
 * 年代三级联动（单热区）：全局年代 → 热区覆盖年代 → 表C构造档 → 表B U值
 * 严格保护已手动覆盖（tierOverridden / uOverridden）的单元格
 */
export function applyEraToZone(zone, globalEra, params) {
  ensureZoneStructure(zone)
  const effectiveEra = zone.eraOverride || globalEra || 'Y2015_PLUS'
  for (const part of ENVELOPE_PARTS) {
    const cell = zone.envelope[part]
    const defTier = getDefaultTier(params, effectiveEra, part)
    if (!cell.tierOverridden) {
      cell.tier = defTier
    }
    if (!cell.uOverridden && cell.tier !== CUSTOM_TIER) {
      const uVal = lookupTierU(params, part, cell.tier)
      if (uVal !== null) {
        cell.u = uVal
      }
    }
  }
  return zone
}

/**
 * 更改全局年代时，联动刷新该工况下所有热区中未覆盖的构造档与 U 值
 */
export function applyGlobalEra(scenario, params) {
  if (!scenario || !Array.isArray(scenario.zones)) return scenario
  const globalEra = scenario.global?.era || 'Y2015_PLUS'
  for (const z of scenario.zones) {
    applyEraToZone(z, globalEra, params)
  }
  return scenario
}

/**
 * 用户手动更改某热区某部位的构造档下拉
 */
export function onZoneTierChange(zone, part, newTier, globalEra, params) {
  ensureZoneStructure(zone)
  const cell = zone.envelope[part]
  const effectiveEra = zone.eraOverride || globalEra || 'Y2015_PLUS'
  const defTier = getDefaultTier(params, effectiveEra, part)
  cell.tier = newTier
  cell.tierOverridden = Boolean(newTier && defTier && newTier !== defTier)
  if (newTier === CUSTOM_TIER) {
    cell.uOverridden = true
    if (cell.u === null || cell.u === undefined || Number(cell.u) <= 0) {
      cell.u = null
    }
  } else {
    const stdU = lookupTierU(params, part, newTier)
    cell.uOverridden = false
    if (stdU !== null) {
      cell.u = stdU
    }
  }
  return zone
}

/**
 * 用户手动改写某热区某部位的 U 值
 */
export function onZoneUChange(zone, part, newU, params) {
  ensureZoneStructure(zone)
  const cell = zone.envelope[part]
  cell.u = newU
  if (cell.tier === CUSTOM_TIER) {
    cell.uOverridden = true
    return zone
  }
  const stdU = lookupTierU(params, part, cell.tier)
  cell.uOverridden = stdU === null || newU === null || Math.abs(Number(newU) - stdU) > 1e-4
  return zone
}

/**
 * 单格一键恢复跟随年代联动
 */
export function restorePartLinkage(zone, part, globalEra, params) {
  ensureZoneStructure(zone)
  const cell = zone.envelope[part]
  cell.tierOverridden = false
  cell.uOverridden = false
  applyEraToZone(zone, globalEra, params)
  return zone
}

/**
 * 新建空白热区（缺失几何项留空待手填）
 */
export function createEmptyZone(index, globalEra, params) {
  const z = ensureZoneStructure({
    zoneId: `z_${Date.now()}_${index}`,
    name: `热区${index + 1}`,
    funcType: '',
    surveyBuildingRef: '',
    eraOverride: null,
    areaM2: null,
    persons: 0,
    floors: null,
    structHeightM: null,
    netHeightM: null,
    perimeterM: null,
    wwr: null,
    indoorTempC: 20,
    orientation: 'S',
    infil: { n1: 0.30, openPerHour: 2, openMinutes: 5, n2: 4 },
    gains: { sensibleWPerPerson: 70, lightingWPerM2: 8 },
    fieldSources: {
      areaM2: 'PENDING_MANUAL',
      floors: 'PENDING_MANUAL',
      structHeightM: 'PENDING_MANUAL',
      netHeightM: 'PENDING_MANUAL',
      perimeterM: 'PENDING_MANUAL',
      wwr: 'PENDING_MANUAL'
    }
  })
  return applyEraToZone(z, globalEra, params)
}

/**
 * 复制热区（快速录入同类楼栋）
 */
export function duplicateZone(sourceZone, existingNames = []) {
  const copy = JSON.parse(JSON.stringify(sourceZone))
  copy.zoneId = `z_${Date.now()}_${Math.floor(Math.random() * 1000)}`
  let baseName = `${sourceZone.name || '热区'}-副本`
  let candidate = baseName
  let seq = 2
  while (existingNames.includes(candidate)) {
    candidate = `${baseName}${seq++}`
  }
  copy.name = candidate
  copy.surveyBuildingRef = ''
  return copy
}

/**
 * 从现状基准工况克隆生成「节能改造后对比工况」
 */
export function cloneBaselineToRetrofit(baselineScenario, params) {
  const clone = JSON.parse(JSON.stringify(baselineScenario))
  clone.label = '节能改造后工况'
  if (!clone.global) clone.global = {}
  clone.global.era = 'RETROFITTED'
  if (Array.isArray(clone.zones)) {
    for (const z of clone.zones) {
      z.eraOverride = null
      ensureZoneStructure(z)
      for (const part of ENVELOPE_PARTS) {
        z.envelope[part].tierOverridden = false
        z.envelope[part].uOverridden = false
      }
      applyEraToZone(z, 'RETROFITTED', params)
    }
  }
  return clone
}

/**
 * 本地快速汇总检查（面积/人数对账 & 待手填几何项数量）
 */
export function summarizeLocalChecks(scenario) {
  const zones = Array.isArray(scenario?.zones) ? scenario.zones : []
  const g = scenario?.global || {}
  let areaSum = 0
  let personsSum = 0
  let incompleteCount = 0

  for (const z of zones) {
    if (Number(z.areaM2) > 0) areaSum += Number(z.areaM2)
    if (Number(z.persons) > 0) personsSum += Math.round(Number(z.persons))
    const missing = getZoneMissingFields(z)
    if (missing.length > 0) incompleteCount++
  }

  const topArea = Number(g.totalAreaM2 || 0)
  const areaDiff = Math.round((areaSum - topArea) * 100) / 100
  const areaAligned = topArea > 0 && Math.abs(areaDiff) < 0.01

  const topPersons = Math.round(Number(g.totalPersons || 0))
  const personsDiff = personsSum - topPersons
  const personsAligned = personsDiff === 0

  return {
    areaSumM2: Math.round(areaSum * 100) / 100,
    areaDiffM2: areaDiff,
    areaAligned,
    personsSum,
    personsDiff,
    personsAligned,
    personsCheckRequired: Boolean(g.includeGains),
    incompleteZoneCount: incompleteCount
  }
}

export function getZoneMissingFields(z) {
  const missing = []
  if (!(Number(z?.areaM2) > 0)) missing.push('areaM2')
  if (!(Number(z?.floors) >= 1)) missing.push('floors')
  if (!(Number(z?.structHeightM) > 0)) missing.push('structHeightM')
  if (!(Number(z?.netHeightM) > 0)) missing.push('netHeightM')
  if (!(Number(z?.perimeterM) > 0)) missing.push('perimeterM')
  if (z?.wwr === null || z?.wwr === undefined || z?.wwr === '') missing.push('wwr')
  if (z?.indoorTempC === null || z?.indoorTempC === undefined || z?.indoorTempC === '') missing.push('indoorTempC')
  return missing
}

/**
 * 将用户勾选的上游差异项合并回当前工况
 */
export function applySelectedPrefillDiffs(scenario, diffs, selectedIds, freshScenario, params) {
  const idSet = new Set(selectedIds || [])
  if (!scenario || !Array.isArray(diffs) || idSet.size === 0) return scenario

  const zoneByName = new Map()
  for (const z of scenario.zones || []) {
    if (z.name) zoneByName.set(z.name.trim(), z)
  }

  for (const d of diffs) {
    if (!idSet.has(d.id)) continue
    if (d.scope === 'GLOBAL') {
      if (d.field === 'cityKey' && freshScenario?.global) {
        scenario.global.cityKey = freshScenario.global.cityKey
        scenario.global.cityName = freshScenario.global.cityName
        scenario.global.customCity = freshScenario.global.customCity
        scenario.global.outdoorTempC = freshScenario.global.outdoorTempC
        scenario.global.outdoorTempSource = freshScenario.global.outdoorTempSource
      } else {
        scenario.global[d.field] = d.incomingValue
      }
    } else if (d.action === 'ADD_ZONE' && d.incomingZone) {
      if ((scenario.zones || []).length < MAX_ZONES) {
        const cloned = JSON.parse(JSON.stringify(d.incomingZone))
        applyEraToZone(cloned, scenario.global?.era, params)
        scenario.zones.push(cloned)
        zoneByName.set(cloned.name.trim(), cloned)
      }
    } else if (d.scope === 'ZONE') {
      const target = zoneByName.get((d.zoneName || '').trim())
      if (!target) continue
      target[d.field] = d.incomingValue
      if (!target.fieldSources) target.fieldSources = {}
      target.fieldSources[d.field] = d.incomingSource || 'SURVEY'
      if (d.field === 'eraOverride') {
        applyEraToZone(target, scenario.global?.era, params)
      }
    }
  }
  return scenario
}
