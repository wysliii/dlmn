export const CALIBRATION_MODE_OPTIONS = [
  {
    value: 'BASELOAD_PRESERVING',
    label: '保留基荷，仅缩放温敏/占用增量 (推荐)'
  },
  {
    value: 'PROPORTIONAL',
    label: '传统整体等比缩放'
  }
]

export function createEmptyMonthlyArray() {
  return Array.from({ length: 12 }, () => null)
}

export function mapToMonthlyArray(monthlyMap) {
  const arr = createEmptyMonthlyArray()
  if (!monthlyMap || typeof monthlyMap !== 'object') {
    return arr
  }
  for (let m = 1; m <= 12; m++) {
    const raw = monthlyMap[m] !== undefined ? monthlyMap[m] : monthlyMap[String(m)]
    if (raw !== null && raw !== undefined && raw !== '') {
      const num = Number(raw)
      if (Number.isFinite(num) && num > 0) {
        arr[m - 1] = Number(num.toFixed(2))
      }
    }
  }
  return arr
}

export function monthlyArrayToMap(arr) {
  const map = {}
  if (!Array.isArray(arr)) {
    return map
  }
  for (let i = 0; i < 12; i++) {
    const raw = arr[i]
    if (raw !== null && raw !== undefined && raw !== '') {
      const num = Number(raw)
      if (Number.isFinite(num) && num > 0) {
        map[i + 1] = Number(num.toFixed(2))
      }
    }
  }
  return map
}

export function sumMonthlyTargets(arrOrMap) {
  const arr = Array.isArray(arrOrMap) ? arrOrMap : mapToMonthlyArray(arrOrMap)
  let filledCount = 0
  let totalKwh = 0
  for (let i = 0; i < 12; i++) {
    const val = arr[i]
    if (val !== null && val !== undefined && val !== '') {
      const num = Number(val)
      if (Number.isFinite(num) && num > 0) {
        filledCount++
        totalKwh += num
      }
    }
  }
  return {
    filledCount,
    totalKwh: Number(totalKwh.toFixed(2))
  }
}

export function parsePastedMonthlyText(text, unit = 'KWH') {
  const values = createEmptyMonthlyArray()
  if (!text || typeof text !== 'string') {
    return { values, parsedCount: 0 }
  }
  const factor = unit === 'WAN_KWH' ? 10000 : 1
  const tokens = text
    .trim()
    .split(/[\s,;\t\r\n]+/)
    .map((s) => s.trim())
    .filter(Boolean)

  const nums = []
  for (const token of tokens) {
    const cleaned = token.replace(/,/g, '')
    if (/^-?\d+(\.\d+)?$/.test(cleaned)) {
      const val = Number(cleaned)
      if (Number.isFinite(val)) {
        nums.push(val)
      }
    }
    if (nums.length >= 12) {
      break
    }
  }

  let parsedCount = 0
  for (let i = 0; i < nums.length && i < 12; i++) {
    if (nums[i] > 0) {
      values[i] = Number((nums[i] * factor).toFixed(2))
      parsedCount++
    }
  }
  return { values, parsedCount }
}

export function formatCalibrationBadgeText({
  monthlyTargetEnergies = null,
  targetAnnualEnergy = null,
  calibrationMode = 'BASELOAD_PRESERVING'
} = {}) {
  const { filledCount } = sumMonthlyTargets(monthlyTargetEnergies)
  const hasAnnual = Number(targetAnnualEnergy) > 0
  const modeLabel = calibrationMode === 'PROPORTIONAL' ? '整体等比' : '保留基荷'

  if (filledCount > 0 && hasAnnual && filledCount < 12) {
    return `月度+年度兜底 ${filledCount}/12月 · ${modeLabel}`
  }
  if (filledCount > 0) {
    return `月度校准 ${filledCount}/12月 · ${modeLabel}`
  }
  if (hasAnnual) {
    return `年度总量校准 · ${modeLabel}`
  }
  return '未启用电量校准'
}
