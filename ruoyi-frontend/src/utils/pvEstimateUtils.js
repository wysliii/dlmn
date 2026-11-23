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
