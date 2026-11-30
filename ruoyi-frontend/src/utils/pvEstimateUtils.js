/**
 * 光伏 8760 小时序列切片、典型日分析与方位角/倾角辅助工具函数
 */

export const DAYS_IN_MONTH_NON_LEAP = [31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]

export const TYPICAL_DAY_PRESETS = [
  { key: 'spring', label: '春分 (03-21)', month: 3, day: 21 },
  { key: 'summer', label: '夏至 (06-21)', month: 6, day: 21 },
  { key: 'autumn', label: '秋分 (09-23)', month: 9, day: 23 },
  { key: 'winter', label: '冬至 (12-21)', month: 12, day: 21 }
]

/**
 * 将 (month, day) 转换为非闰年 0..364 日序；遇到 2 月 29 日安全钳位至 2 月 28 日
 */
export function dateToDayOfYearNonLeap(month, day) {
  const m = Math.max(1, Math.min(12, Math.floor(Number(month) || 1)))
  const maxDay = DAYS_IN_MONTH_NON_LEAP[m - 1]
  let d = Math.floor(Number(day) || 1)
  let clampedLeapDay = false
  if (m === 2 && d === 29) {
    d = 28
    clampedLeapDay = true
  } else {
    d = Math.max(1, Math.min(maxDay, d))
  }
  let offset = 0
  for (let i = 0; i < m - 1; i++) {
    offset += DAYS_IN_MONTH_NON_LEAP[i]
  }
  return { dayIndex: offset + (d - 1), month: m, day: d, clampedLeapDay }
}

/**
 * 将非闰年 0..364 日序还原为月日信息
 */
export function dayIndexToMonthDay(dayIndex) {
  const safeIdx = Math.max(0, Math.min(364, Math.floor(Number(dayIndex) || 0)))
  let rem = safeIdx
  for (let m = 0; m < 12; m++) {
    const dim = DAYS_IN_MONTH_NON_LEAP[m]
    if (rem < dim) {
      const month = m + 1
      const day = rem + 1
      const label = `${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`
      return { month, day, label }
    }
    rem -= dim
  }
  return { month: 12, day: 31, label: '12-31' }
}

/**
 * 从 8760 小时数组中切片指定月日的 24 小时逐时功率
 */
export function sliceDay24Hours(hourlyAcKw, month, day) {
  const series = Array.isArray(hourlyAcKw) ? hourlyAcKw : []
  const { dayIndex, month: safeMonth, day: safeDay, clampedLeapDay } = dateToDayOfYearNonLeap(month, day)
  const start = dayIndex * 24
  const hours = Array.from({ length: 24 }, (_, h) => `${String(h).padStart(2, '0')}:00`)
  const values = Array.from({ length: 24 }, (_, h) => {
    const val = Number(series[start + h] ?? 0)
    return Number.isFinite(val) ? Number(val.toFixed(4)) : 0
  })

  let dailyKwh = 0
  let peakKw = -1
  let peakHour = 0
  for (let h = 0; h < 24; h++) {
    dailyKwh += values[h]
    if (values[h] > peakKw) {
      peakKw = values[h]
      peakHour = h
    }
  }

  return {
    hours,
    values,
    dailyKwh: Number(dailyKwh.toFixed(2)),
    peakKw: Number(Math.max(0, peakKw).toFixed(3)),
    peakHourLabel: hours[peakHour],
    dayIndex,
    month: safeMonth,
    day: safeDay,
    clampedLeapDay
  }
}

/**
 * 计算指定月份（1..12）各小时（0..23）的月平均 24 小时出力曲线
 */
export function computeMonthlyAvgDay24Hours(hourlyAcKw, month) {
  const series = Array.isArray(hourlyAcKw) ? hourlyAcKw : []
  const m = Math.max(1, Math.min(12, Math.floor(Number(month) || 1)))
  const dim = DAYS_IN_MONTH_NON_LEAP[m - 1]
  const { dayIndex: startDay } = dateToDayOfYearNonLeap(m, 1)
  const sums = new Array(24).fill(0)

  for (let d = 0; d < dim; d++) {
    const base = (startDay + d) * 24
    for (let h = 0; h < 24; h++) {
      const val = Number(series[base + h] ?? 0)
      if (Number.isFinite(val)) {
        sums[h] += val
      }
    }
  }

  return sums.map((s) => Number((s / dim).toFixed(3)))
}

/**
 * 扫描 365 天找出全年日累计发电量最高日（峰值日）与最低日（谷值日）
 */
export function findExtremeDays(hourlyAcKw) {
  const series = Array.isArray(hourlyAcKw) ? hourlyAcKw : []
  if (series.length < 24) {
    return {
      peakDay: { dayIndex: 171, month: 6, day: 21, label: '06-21', dailyKwh: 0 },
      troughDay: { dayIndex: 354, month: 12, day: 21, label: '12-21', dailyKwh: 0 }
    }
  }
  const days = Math.min(365, Math.floor(series.length / 24))
  let bestIdx = 0
  let bestKwh = -Infinity
  let worstIdx = 0
  let worstKwh = Infinity

  for (let d = 0; d < days; d++) {
    let sum = 0
    const base = d * 24
    for (let h = 0; h < 24; h++) {
      const v = Number(series[base + h] ?? 0)
      if (Number.isFinite(v)) sum += v
    }
    if (sum > bestKwh) {
      bestKwh = sum
      bestIdx = d
    }
    if (sum < worstKwh) {
      worstKwh = sum
      worstIdx = d
    }
  }

  return {
    peakDay: { ...dayIndexToMonthDay(bestIdx), dayIndex: bestIdx, dailyKwh: Number(bestKwh.toFixed(2)) },
    troughDay: { ...dayIndexToMonthDay(worstIdx), dayIndex: worstIdx, dailyKwh: Number(worstKwh.toFixed(2)) }
  }
}

/**
 * 归一化罗盘方位角至 [0, 360)
 */
export function normalizeAzimuth(deg) {
  const n = Number(deg)
  if (!Number.isFinite(n)) return 180
  return ((n % 360) + 360) % 360
}

/**
 * 罗盘角语义提示（全系统统一：0°=正北, 90°=正东, 180°=正南, 270°=正西）
 */
export function formatAzimuthLabel(deg) {
  const az = normalizeAzimuth(deg)
  const dirs = ['正北', '东北', '正东', '东南', '正南', '西南', '正西', '西北']
  const idx = Math.round(az / 45) % 8
  return `${az.toFixed(0)}°（${dirs[idx]}）`
}

/**
 * 按纬度给出中国区固定支架推荐倾角（经验值：纬度 * 0.85，限制在 10°~45°）
 */
export function recommendedTiltByLat(lat) {
  const absLat = Math.abs(Number(lat) || 30)
  return Math.round(Math.max(10, Math.min(45, absLat * 0.85)))
}

/**
 * 生成带 UTF-8 BOM 的 8760 小时发电量 CSV 字符串（参考年份 2026 UTC+8）
 */
export function buildHourly8760Csv(hourlyAcKw, meta = {}) {
  const series = Array.isArray(hourlyAcKw) ? hourlyAcKw : []
  const lines = [
    '\uFEFF小时序号,时间戳(UTC+8),日期,小时,交流出力(kW),WGS84纬度,WGS84经度,装机容量(kWp)'
  ]
  const latStr = meta.lat != null ? Number(meta.lat).toFixed(6) : ''
  const lonStr = meta.lon != null ? Number(meta.lon).toFixed(6) : ''
  const capStr = meta.capacityKw != null ? Number(meta.capacityKw).toFixed(2) : ''

  let idx = 0
  for (let m = 1; m <= 12; m++) {
    const dim = DAYS_IN_MONTH_NON_LEAP[m - 1]
    for (let d = 1; d <= dim; d++) {
      const dateStr = `2026-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`
      for (let h = 0; h < 24; h++) {
        const kw = Number(series[idx] ?? 0).toFixed(4)
        const ts = `${dateStr}T${String(h).padStart(2, '0')}:00:00+08:00`
        lines.push(`${idx + 1},${ts},${dateStr},${String(h).padStart(2, '0')}:00,${kw},${latStr},${lonStr},${capStr}`)
        idx++
      }
    }
  }
  return lines.join('\n')
}

export const MOUNTING_TYPE_OPTIONS = [
  {
    value: 'open_rack_glass_polymer',
    label: '地面开架单玻（默认）',
    shortLabel: '地面开架单玻',
    hint: '支架背风散热良好（玻璃/背板），适用于常规地面集中式电站'
  },
  {
    value: 'open_rack_glass_glass',
    label: '地面开架双玻',
    shortLabel: '地面开架双玻',
    hint: '双面玻璃组件地面开架安装，热容略高于单玻组件'
  },
  {
    value: 'semi_integrated_rooftop',
    label: '工商业架空屋顶（间隙 ≥10 cm · PVsyst 半集成）',
    shortLabel: '工商业架空屋顶',
    hint: '屋面架空留有 ≥10 cm 通风间隙，采用 PVsyst 半集成热力学模型 (Uc=20)'
  },
  {
    value: 'close_mount_glass_glass',
    label: '屋面贴近安装（间隙 <5 cm · 紧贴支架）',
    shortLabel: '屋面贴近安装',
    hint: '紧贴屋面安装（空气对流较弱，夏季背板温升偏高）'
  },
  {
    value: 'insulated_back_glass_polymer',
    label: '彩钢瓦贴面平铺 / BIPV（背部绝热）',
    shortLabel: '彩钢瓦贴面/BIPV',
    hint: '组件紧贴彩钢瓦屋面或建筑一体化安装，背部无对流散热、高温降额明显'
  }
]

export const DEFAULT_GAMMA_PDC_PCT = -0.35
export const DEFAULT_INVERTER_STARTUP_PCT = 1.0
export const DEFAULT_LOSSES_PCT = 18.0
export const DEFAULT_DC_LOSSES_PCT = 12.85
export const DEFAULT_AC_LOSSES_PCT = 5.91

export const GAMMA_PDC_PRESETS = [
  { valuePct: -0.26, label: 'HJT -0.26%' },
  { valuePct: -0.30, label: 'N型 TOPCon -0.30%' },
  { valuePct: -0.35, label: '单晶 PERC -0.35%' },
  { valuePct: -0.40, label: '常规多晶 -0.40%' }
]

/**
 * 由直流装机容量 (kWp) 与容配比 (DC/AC) 计算逆变器额定交流功率 (kW)
 */
export function computeInverterAcKw(capacityKw, dcAcRatio) {
  const cap = Number(capacityKw)
  const ratio = Number(dcAcRatio)
  if (!Number.isFinite(cap) || cap <= 0 || !Number.isFinite(ratio) || ratio <= 0) {
    return 0
  }
  return Number((cap / ratio).toFixed(2))
}

/**
 * 由直流装机容量 (kWp) 与逆变器额定交流功率 (kW) 反算容配比并钳位至 [0.5, 3.0]
 */
export function computeDcAcRatioFromInverter(capacityKw, inverterAcKw) {
  const cap = Number(capacityKw)
  const invAc = Number(inverterAcKw)
  if (!Number.isFinite(cap) || cap <= 0 || !Number.isFinite(invAc) || invAc <= 0) {
    return 1.15
  }
  const clamped = Math.max(0.5, Math.min(3.0, cap / invAc))
  return Number(clamped.toFixed(3))
}

/**
 * 获取安装方式元信息（非法/缺省值统一回退至 open_rack_glass_polymer）
 */
export function getMountingTypeMeta(value) {
  return MOUNTING_TYPE_OPTIONS.find((item) => item.value === value) || MOUNTING_TYPE_OPTIONS[0]
}

/**
 * 按与后端 pv_engine.resolve_dc_ac_losses 一致的总损耗守恒公式自动拆分直流前损与交流后损
 */
export function splitLossesConserving(lossesPct, { clampToEditableBounds = false } = {}) {
  const loss = Math.max(0, Math.min(99.9, Number(lossesPct) || 0))
  const targetFactor = 1.0 - loss / 100.0
  const dcRaw = Math.min(loss * 0.714, loss)
  const dc = clampToEditableBounds ? Math.max(0, Math.min(50, dcRaw)) : dcRaw
  const dcFactor = 1.0 - dc / 100.0
  const acRaw = dcFactor > 0 ? Math.max(0, (1.0 - targetFactor / dcFactor) * 100.0) : 0
  const ac = clampToEditableBounds ? Math.max(0, Math.min(30, acRaw)) : acRaw
  return {
    dcLossesPct: Number(dc.toFixed(2)),
    acLossesPct: Number(ac.toFixed(2))
  }
}

/**
 * 由直流前损与交流后损合并计算等效总非限发损耗 (%)
 */
export function combineDcAcLossesPct(dcLossesPct, acLossesPct) {
  const dc = Math.max(0, Math.min(50, Number(dcLossesPct) || 0))
  const ac = Math.max(0, Math.min(30, Number(acLossesPct) || 0))
  const total = (1.0 - (1.0 - dc / 100.0) * (1.0 - ac / 100.0)) * 100.0
  return Number(total.toFixed(2))
}

/**
 * 组装 POST /api/pv/estimate 请求体（默认模式严格省略 dcLossesPct/acLossesPct 以保持向后兼容）
 */
export function buildPvEstimatePayload({ lat, lon, form, useSplitLosses = false, bypassCache = false }) {
  const payload = {
    lat,
    lon,
    capacityKw: Number(form.capacityKw),
    tilt: Number(form.tilt),
    azimuth: Number(normalizeAzimuth(form.azimuth).toFixed(2)),
    dcAcRatio: Number(form.dcAcRatio),
    mountingType: getMountingTypeMeta(form.mountingType).value,
    bypassCache: Boolean(bypassCache)
  }

  if (useSplitLosses) {
    const dcLossesPct = Number(form.dcLossesPct)
    const acLossesPct = Number(form.acLossesPct)
    payload.dcLossesPct = dcLossesPct
    payload.acLossesPct = acLossesPct
    payload.lossesPct = combineDcAcLossesPct(dcLossesPct, acLossesPct)
  } else {
    payload.lossesPct = Number(form.lossesPct)
  }

  if (form.gammaPdcPct !== null && form.gammaPdcPct !== undefined && form.gammaPdcPct !== '') {
    payload.gammaPdc = Number((Number(form.gammaPdcPct) / 100).toFixed(6))
  }

  if (
    form.inverterStartupPct !== null &&
    form.inverterStartupPct !== undefined &&
    form.inverterStartupPct !== ''
  ) {
    payload.inverterStartupPct = Number(Number(form.inverterStartupPct).toFixed(2))
  }

  if (form.altitude !== null && form.altitude !== undefined && form.altitude !== '') {
    payload.altitude = Number(form.altitude)
  }

  return payload
}

/**
 * 组装用于保存项目 PV_ESTIMATE 方案的持久化配置快照
 */
export function buildPvEstimateSaveConfig({
  sourceCrs = 'WGS-84',
  inputLon,
  inputLat,
  wgsLon,
  wgsLat,
  selectedCityKey = '',
  useSplitLosses = false,
  form,
  syncMeta = null
}) {
  const cfg = {
    sourceCrs,
    inputLon: Number(inputLon),
    inputLat: Number(inputLat),
    wgsLon: Number(wgsLon),
    wgsLat: Number(wgsLat),
    selectedCityKey: selectedCityKey || '',
    useSplitLosses: Boolean(useSplitLosses),
    form: {
      capacityKw: Number(form?.capacityKw ?? 100),
      tilt: Number(form?.tilt ?? 25),
      azimuth: Number(normalizeAzimuth(form?.azimuth ?? 180).toFixed(2)),
      lossesPct: Number(form?.lossesPct ?? DEFAULT_LOSSES_PCT),
      dcLossesPct: Number(form?.dcLossesPct ?? DEFAULT_DC_LOSSES_PCT),
      acLossesPct: Number(form?.acLossesPct ?? DEFAULT_AC_LOSSES_PCT),
      dcAcRatio: Number(form?.dcAcRatio ?? 1.15),
      inverterAcKw: Number(form?.inverterAcKw ?? computeInverterAcKw(form?.capacityKw ?? 100, form?.dcAcRatio ?? 1.15)),
      mountingType: getMountingTypeMeta(form?.mountingType).value,
      gammaPdcPct: Number(form?.gammaPdcPct ?? DEFAULT_GAMMA_PDC_PCT),
      inverterStartupPct: Number(form?.inverterStartupPct ?? DEFAULT_INVERTER_STARTUP_PCT),
      altitude: form?.altitude !== null && form?.altitude !== undefined && form?.altitude !== '' ? Number(form.altitude) : null
    }
  }
  if (syncMeta && typeof syncMeta === 'object') {
    if (syncMeta.syncedDatasetId != null) cfg.syncedDatasetId = syncMeta.syncedDatasetId
    if (syncMeta.syncedDatasetName) cfg.syncedDatasetName = syncMeta.syncedDatasetName
    if (syncMeta.syncedReferenceCapKw != null) cfg.syncedReferenceCapKw = Number(syncMeta.syncedReferenceCapKw)
    if (syncMeta.syncedAt) cfg.syncedAt = syncMeta.syncedAt
  }
  return cfg
}

/**
 * 生成同步至项目光伏基准库 (PV_BASELINE) 的默认数据集名称
 */
export function buildDefaultSyncedDatasetName({ matchedGrid = null, wgsLat = null, wgsLon = null, capacityKw = 100 }) {
  const city = matchedGrid?.city ? String(matchedGrid.city).trim() : ''
  const locTag =
    city ||
    (Number.isFinite(Number(wgsLat)) && Number.isFinite(Number(wgsLon))
      ? `${Number(wgsLat).toFixed(2)}N_${Number(wgsLon).toFixed(2)}E`
      : '8760物理仿真')
  const cap = Number(capacityKw)
  const capStr = Number.isFinite(cap)
    ? Math.abs(cap - Math.round(cap)) < 1e-4
      ? String(Math.round(cap))
      : cap.toFixed(2)
    : '100'
  return `pvlib物理仿真_${locTag}_${capStr}kWp`
}
