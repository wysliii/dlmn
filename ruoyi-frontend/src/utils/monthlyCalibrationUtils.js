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

export const MONTHLY_AGG_RULE_OPTIONS = [
  { value: 'LATEST_AVAILABLE', label: '最新可用年度优先（跨年自动补齐，推荐）' },
  { value: 'SINGLE_YEAR', label: '仅使用指定单一基准年度' },
  { value: 'MULTI_YEAR_AVG', label: '近多年度同月均值（平滑气候波动）' }
]

export const CROSS_YEAR_ADJUST_OPTIONS = [
  { value: 'EXACT_HISTORY', label: '直接沿用历史单月原值（严格对账）' },
  { value: 'CALENDAR_NORMALIZED', label: '按目标年工作日/闰年日历折算' }
]

export const DAY_TYPE_OPTIONS = [
  { value: '', label: '自动按日历' },
  { value: 'WORKDAY', label: '工作日' },
  { value: 'NON_WORKDAY', label: '非工作日' },
  { value: 'VACATION', label: '寒暑假' }
]

export const SCENE_TYPE_OVERRIDE_OPTIONS = [
  { value: '', label: '继承项目默认场景' },
  { value: 'HOSPITAL_24H', label: '医院24小时' },
  { value: 'OFFICE', label: '办公楼/政务' },
  { value: 'SCHOOL', label: '学校/寒暑假' },
  { value: 'NORTH_HEATING', label: '北方电采暖' },
  { value: 'MUNICIPAL_STREETLIGHT', label: '市政路灯照明' },
  { value: 'GENERAL', label: '通用综合' }
]

export function formatDayTypeLabel(dayType) {
  if (dayType === 'WORKDAY') return '工作日'
  if (dayType === 'VACATION') return '寒暑假'
  if (dayType === 'NON_WORKDAY') return '非工作日'
  return '未知'
}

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

function stripThousandsCommasSafe(str, allowCommaDelimiter = false) {
  let s = String(str || '')
  if (!s.includes(',')) return s
  // 带引号的数字如 "1,234.56" 总是千分位
  s = s.replace(/"(\d{1,3}(?:,\d{3})+(?:\.\d+)?)"/g, (_, num) => num.replace(/,/g, ''))
  if (allowCommaDelimiter) {
    // 若全文不含空格/制表符/换行/分号且出现多个逗号，说明是纯 CSV 逗号分隔，不合并千分位
    if (!/[\s\t\r\n;；]/.test(s) && (s.match(/,/g) || []).length >= 2) {
      return s
    }
  }
  let prev
  do {
    prev = s
    s = s.replace(/(^|[^\d.])(\d{1,3}),(\d{3})(?!\d)/g, '$1$2$3')
  } while (s !== prev)
  return s
}

export function parsePastedMonthlyText(text, unit = 'KWH') {
  const values = createEmptyMonthlyArray()
  if (!text || typeof text !== 'string') {
    return { values, parsedCount: 0 }
  }
  const factor = unit === 'WAN_KWH' ? 10000 : 1
  const normalizedText = stripThousandsCommasSafe(text.trim(), true)
  const tokens = normalizedText
    .split(/[\s,;\t\r\n，；]+/)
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

function buildValidDateString(y, m, d) {
  if (!Number.isInteger(y) || !Number.isInteger(m) || !Number.isInteger(d)) return ''
  if (y < 1970 || y > 2100 || m < 1 || m > 12 || d < 1 || d > 31) return ''
  const dt = new Date(y, m - 1, d)
  if (dt.getFullYear() !== y || dt.getMonth() !== m - 1 || dt.getDate() !== d) return ''
  return `${String(y).padStart(4, '0')}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`
}

export function normalizeDateString(raw) {
  if (!raw || typeof raw !== 'string') return ''
  const s = raw.trim()
  if (!s) return ''
  // 支持 YYYY-MM-DD / YYYY/M/D / YYYY.M.D / YYYY年M月D日(号) / 8位紧凑 YYYYMMDD
  const cnMatch = s.match(/(\d{4})\s*年\s*(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]?/)
  if (cnMatch) {
    return buildValidDateString(Number(cnMatch[1]), Number(cnMatch[2]), Number(cnMatch[3]))
  }
  const stdMatch = s.match(/(?:^|[^\d])(\d{4})\s*[-/.]\s*(\d{1,2})\s*[-/.]\s*(\d{1,2})(?!\d)/)
  if (stdMatch) {
    return buildValidDateString(Number(stdMatch[1]), Number(stdMatch[2]), Number(stdMatch[3]))
  }
  const compactMatch = s.match(/(?:^|[^\d])((?:19|20)\d{2})(0[1-9]|1[0-2])(0[1-9]|[12]\d|3[01])(?!\d)/)
  if (compactMatch) {
    return buildValidDateString(Number(compactMatch[1]), Number(compactMatch[2]), Number(compactMatch[3]))
  }
  return ''
}

export function normalizeDayTypeOverride(raw) {
  if (!raw || typeof raw !== 'string') return ''
  const t = raw.trim()
  const u = t.toUpperCase()
  if (u === 'WORKDAY' || t === '工作日' || t === '平日') return 'WORKDAY'
  if (u === 'NON_WORKDAY' || t === '非工作日' || t === '周末' || t === '节假日' || t === '双休' || t === '休息日') return 'NON_WORKDAY'
  if (u === 'VACATION' || t === '寒暑假' || t === '寒假' || t === '暑假' || t === '假期' || t === '停产') return 'VACATION'
  return ''
}

function inferDayTypeHintFromText(text) {
  if (!text || typeof text !== 'string') return ''
  if (/寒暑假|寒假|暑假|停产/.test(text)) return 'VACATION'
  if (/非工作日|周末|节假日|双休|周六|周日|星期六|星期日|星期天|休息日|春节|国庆|五一|端午|中秋|清明|元旦/.test(text)) {
    return 'NON_WORKDAY'
  }
  if (/工作日|平日|周[一二三四五]|星期[一二三四五]/.test(text)) return 'WORKDAY'
  return ''
}

export function pickRepresentativeDateForMonth(year, month, targetDayType = 'WORKDAY', calendarDayTypes = {}) {
  const y = Number(year)
  const m = Number(month)
  if (!Number.isInteger(y) || !Number.isInteger(m) || m < 1 || m > 12) return ''
  const daysInMonth = new Date(y, m, 0).getDate()
  // 从月中 15 号向两侧扩散查找首个匹配日类型的具体日期
  const order = []
  for (let delta = 0; delta < daysInMonth; delta++) {
    const up = 15 + delta
    const down = 15 - delta
    if (up <= daysInMonth) order.push(up)
    if (delta > 0 && down >= 1) order.push(down)
  }
  const want = normalizeDayTypeOverride(targetDayType) || 'WORKDAY'
  for (const d of order) {
    const ds = buildValidDateString(y, m, d)
    if (!ds) continue
    const dt = resolveAnchorDayType({ dataDate: ds }, calendarDayTypes)
    if (dt === want) return ds
  }
  return buildValidDateString(y, m, Math.min(15, daysInMonth))
}

export function resolveAnchorDayType(anchor, calendarDayTypes = {}) {
  if (!anchor) return 'WORKDAY'
  const explicit = normalizeDayTypeOverride(anchor.dayType)
  if (explicit) return explicit
  const dateStr = normalizeDateString(anchor.dataDate)
  if (!dateStr) return 'WORKDAY'
  if (calendarDayTypes && calendarDayTypes[dateStr]) {
    return calendarDayTypes[dateStr]
  }
  const [y, m, d] = dateStr.split('-').map(Number)
  const dow = new Date(y, m - 1, d).getDay()
  return dow === 0 || dow === 6 ? 'NON_WORKDAY' : 'WORKDAY'
}

export function normalizeTypicalDayList(list) {
  if (!Array.isArray(list)) return []
  const byDate = new Map()
  for (const item of list) {
    if (!item || typeof item !== 'object') continue
    const dataDate = normalizeDateString(item.dataDate || item.date || '')
    const energy = Number(item.dailyEnergyKwh ?? item.energyKwh)
    if (!dataDate || !Number.isFinite(energy) || energy <= 0) continue
    byDate.set(dataDate, {
      dataDate,
      dailyEnergyKwh: Number(energy.toFixed(2)),
      dayType: normalizeDayTypeOverride(item.dayType || ''),
      representMonthDayType: item.representMonthDayType !== false,
      remark: item.remark ? String(item.remark).trim() : ''
    })
  }
  return Array.from(byDate.values()).sort((a, b) => a.dataDate.localeCompare(b.dataDate))
}

function findDateMatchesInLine(line, contextYear, defaultYear, calendarDayTypes) {
  const matches = []
  const occupied = []
  const isOverlapping = (start, end) => occupied.some(([s, e]) => start < e && end > s)
  const addMatch = (start, end, info) => {
    if (isOverlapping(start, end)) return
    occupied.push([start, end])
    matches.push({ start, end, ...info })
  }

  const pushRegex = (regex, handler) => {
    regex.lastIndex = 0
    let m
    while ((m = regex.exec(line)) !== null) {
      const res = handler(m)
      if (res && res.dataDate) {
        addMatch(res.start, res.end, res)
      }
    }
  }

  // 1) 完整 4 位年份中文日期：2025年7月24日 / 2025年7月24号 / 2025年7月24（不误吃 "2025年7月 1500" 的电量数字）
  pushRegex(/(\d{4})\s*年\s*(\d{1,2})\s*月(?:\s*(\d{1,2})\s*[日号]|(\d{1,2})(?![\d.]|\s*(?:万|kwh|千瓦时|度|mwh)))/gi, (m) => {
    const y = Number(m[1])
    const dayNum = Number(m[3] || m[4])
    const dataDate = buildValidDateString(y, Number(m[2]), dayNum)
    if (!dataDate) return null
    return {
      start: m.index,
      end: m.index + m[0].length,
      rawDate: m[0],
      dataDate,
      explicitYear: y,
      inferredYear: false,
      inferredDay: false,
      isDotMonthDay: false
    }
  })

  // 2) 完整 4 位年份分隔日期：2025-07-24 / 2025/7/24 / 2025.7.24
  pushRegex(/(^|[^\d])(\d{4})\s*[-/.]\s*(\d{1,2})\s*[-/.]\s*(\d{1,2})(?!\d)/g, (m) => {
    const prefixLen = m[1].length
    const y = Number(m[2])
    const dataDate = buildValidDateString(y, Number(m[3]), Number(m[4]))
    if (!dataDate) return null
    return {
      start: m.index + prefixLen,
      end: m.index + m[0].length,
      rawDate: m[0].slice(prefixLen),
      dataDate,
      explicitYear: y,
      inferredYear: false,
      inferredDay: false,
      isDotMonthDay: false
    }
  })

  // 3) 8 位紧凑日期：20250724
  pushRegex(/(^|[^\d])((?:19|20)\d{2})(0[1-9]|1[0-2])(0[1-9]|[12]\d|3[01])(?!\d)/g, (m) => {
    const prefixLen = m[1].length
    const y = Number(m[2])
    const dataDate = buildValidDateString(y, Number(m[3]), Number(m[4]))
    if (!dataDate) return null
    return {
      start: m.index + prefixLen,
      end: m.index + m[0].length,
      rawDate: m[0].slice(prefixLen),
      dataDate,
      explicitYear: y,
      inferredYear: false,
      inferredDay: false,
      isDotMonthDay: false
    }
  })

  // 4) 两位年份日期：25年7月24日 / 25-07-24 / 25/7/24 / 25.7.24
  pushRegex(/(^|[^\d])(\d{2})\s*年\s*(\d{1,2})\s*月(?:\s*(\d{1,2})\s*[日号]|(\d{1,2})(?![\d.]|\s*(?:万|kwh|千瓦时|度|mwh)))/gi, (m) => {
    const prefixLen = m[1].length
    const yy = Number(m[2])
    if (yy < 15 || yy > 45) return null
    const y = 2000 + yy
    const dayNum = Number(m[4] || m[5])
    const dataDate = buildValidDateString(y, Number(m[3]), dayNum)
    if (!dataDate) return null
    return {
      start: m.index + prefixLen,
      end: m.index + m[0].length,
      rawDate: m[0].slice(prefixLen),
      dataDate,
      explicitYear: y,
      inferredYear: false,
      inferredDay: false,
      isDotMonthDay: false
    }
  })
  pushRegex(/(^|[^\d:/.-])(\d{2})[-/.](\d{1,2})[-/.](\d{1,2})(?![\d:/.-])/g, (m) => {
    const prefixLen = m[1].length
    const yy = Number(m[2])
    if (yy < 15 || yy > 45) return null
    const y = 2000 + yy
    const dataDate = buildValidDateString(y, Number(m[3]), Number(m[4]))
    if (!dataDate) return null
    return {
      start: m.index + prefixLen,
      end: m.index + m[0].length,
      rawDate: m[0].slice(prefixLen),
      dataDate,
      explicitYear: y,
      inferredYear: false,
      inferredDay: false,
      isDotMonthDay: false
    }
  })

  const fillYear = Number(contextYear) || Number(defaultYear) || 2025
  const yearFromContext = Boolean(contextYear && contextYear !== defaultYear)

  // 5) 缺年份的月日：7月24日 / 7月24号 / 7月24 / 07-24 / 7/24
  pushRegex(/(^|[^\d年])(\d{1,2})\s*月(?:\s*(\d{1,2})\s*[日号]|(\d{1,2})(?![\d.]|\s*(?:万|kwh|千瓦时|度|mwh)))/gi, (m) => {
    const prefixLen = m[1].length
    const dayNum = Number(m[3] || m[4])
    const dataDate = buildValidDateString(fillYear, Number(m[2]), dayNum)
    if (!dataDate) return null
    return {
      start: m.index + prefixLen,
      end: m.index + m[0].length,
      rawDate: m[0].slice(prefixLen),
      dataDate,
      explicitYear: null,
      inferredYear: true,
      inferredYearSource: yearFromContext ? 'CONTEXT' : 'DEFAULT',
      inferredDay: false,
      isDotMonthDay: false
    }
  })
  pushRegex(/(^|[^\d:/.-])(\d{1,2})[-/](\d{1,2})(?![\d:/.-])/g, (m) => {
    const prefixLen = m[1].length
    const dataDate = buildValidDateString(fillYear, Number(m[2]), Number(m[3]))
    if (!dataDate) return null
    return {
      start: m.index + prefixLen,
      end: m.index + m[0].length,
      rawDate: m[0].slice(prefixLen),
      dataDate,
      explicitYear: null,
      inferredYear: true,
      inferredYearSource: yearFromContext ? 'CONTEXT' : 'DEFAULT',
      inferredDay: false,
      isDotMonthDay: false
    }
  })

  // 6) 点号月日 7.24（仅当尚未匹配到更明确日期，且行内还有其他正数、且该点号数不带电量/温度单位时启用）
  if (matches.length === 0) {
    pushRegex(/(^|[^\d.])(\d{1,2})\.(\d{1,2})(?![\d.])/g, (m) => {
      const prefixLen = m[1].length
      const start = m.index + prefixLen
      const end = m.index + m[0].length
      const afterSlice = line.slice(end, end + 6)
      if (/^\s*(?:万|kwh|千瓦时|度|mwh|兆瓦时|%|℃|°c|元|kw\b)/i.test(afterSlice)) return null
      const restLine = line.slice(0, start) + ' ' + line.slice(end)
      if (!/\d+(?:\.\d+)?/.test(restLine)) return null
      const dataDate = buildValidDateString(fillYear, Number(m[2]), Number(m[3]))
      if (!dataDate) return null
      return {
        start,
        end,
        rawDate: m[0].slice(prefixLen),
        dataDate,
        explicitYear: null,
        inferredYear: true,
        inferredYearSource: yearFromContext ? 'CONTEXT' : 'DEFAULT',
        inferredDay: false,
        isDotMonthDay: true
      }
    })
  }

  // 7) 仅有年月或月份（缺具体“号”）：如 2025年7月 工作日 4200 / 7月周末 1150 / 2025-07 4200
  if (matches.length === 0) {
    const hintDt = inferDayTypeHintFromText(line) || 'WORKDAY'
    pushRegex(/(?:(\d{4})\s*年\s*)?(\d{1,2})\s*月份?/g, (m) => {
      const y = m[1] ? Number(m[1]) : fillYear
      const mon = Number(m[2])
      if (mon < 1 || mon > 12) return null
      const recommended = pickRepresentativeDateForMonth(y, mon, hintDt, calendarDayTypes)
      if (!recommended) return null
      return {
        start: m.index,
        end: m.index + m[0].length,
        rawDate: m[0],
        dataDate: recommended,
        explicitYear: m[1] ? y : null,
        inferredYear: !m[1],
        inferredYearSource: !m[1] ? (yearFromContext ? 'CONTEXT' : 'DEFAULT') : null,
        inferredDay: true,
        inferredMonth: mon,
        inferredDayType: hintDt,
        isDotMonthDay: false
      }
    })
    if (matches.length === 0) {
      pushRegex(/(^|[^\d])(\d{4})[-/.](0?[1-9]|1[0-2])(?![-\d/.])/g, (m) => {
        const prefixLen = m[1].length
        const y = Number(m[2])
        const mon = Number(m[3])
        const recommended = pickRepresentativeDateForMonth(y, mon, hintDt, calendarDayTypes)
        if (!recommended) return null
        return {
          start: m.index + prefixLen,
          end: m.index + m[0].length,
          rawDate: m[0].slice(prefixLen),
          dataDate: recommended,
          explicitYear: y,
          inferredYear: false,
          inferredDay: true,
          inferredMonth: mon,
          inferredDayType: hintDt,
          isDotMonthDay: false
        }
      })
    }
  }

  return matches.sort((a, b) => a.start - b.start)
}

function extractEnergyCandidatesFromText(text, unit = 'KWH', dateRange = null) {
  const baseFactor = unit === 'WAN_KWH' ? 10000 : 1
  // 用等长空格替换日期段与时分秒段，保留原始字符坐标以便判断数字与日期的先后关系
  const chars = text.split('')
  if (dateRange) {
    for (let i = Math.max(0, dateRange.start); i < Math.min(chars.length, dateRange.end); i++) {
      chars[i] = ' '
    }
  }
  let masked = chars.join('')
  masked = masked.replace(/\b\d{1,2}:\d{2}(?::\d{2})?\b/g, (m) => ' '.repeat(m.length))
  // 屏蔽明显是编号/表号/星期/温度/百分比/金额的片段，避免误识别成电量
  masked = masked.replace(/([#＃]\s*\d+|\d+\s*[#＃号栋楼层表台路期]|(?:周|星期)\s*[1-7])/g, (m) => ' '.repeat(m.length))

  const candidates = []
  // 直接匹配带千分位逗号或普通数字，保持 start/end 与原文完全对齐
  const numRegex = /(\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:\.\d+)?)/g
  let m
  while ((m = numRegex.exec(masked)) !== null) {
    const rawNum = m[1]
    const val = Number(rawNum.replace(/,/g, ''))
    if (!Number.isFinite(val) || val <= 0) continue
    const start = m.index
    const end = start + rawNum.length
    const before = masked.slice(Math.max(0, start - 14), start)
    const after = masked.slice(end, Math.min(masked.length, end + 12))

    // 跳过行首序号如 "1、" "2." "3)"
    const beforeAll = masked.slice(0, start).trim()
    if (!beforeAll && /^\s*[、.．)）]\s*/.test(after) && Number.isInteger(val) && val <= 999) {
      continue
    }
    // 跳过明显是日期片段(年/月/日/号)、温度、百分比、单价、纯功率(kW但非kWh)的数值
    if (/^\s*(?:年|月|日|号|℃|°c|%|元|倍|kw(?!h)|kva|hz|v\b|a\b)/i.test(after)) {
      continue
    }

    let factor = baseFactor
    let unitNote = ''
    let hasExplicitEnergyUnit = false
    if (/^\s*万\s*(?:kwh|千瓦时|度)?/i.test(after)) {
      factor = 10000
      hasExplicitEnergyUnit = true
      if (unit !== 'WAN_KWH') unitNote = '识别到“万”单位已自动换算为 kWh'
    } else if (/^\s*(?:mwh|兆瓦时)/i.test(after)) {
      factor = 1000
      hasExplicitEnergyUnit = true
      unitNote = '识别到 MWh 单位已自动换算为 kWh'
    } else if (/^\s*(?:kwh|千瓦时|度)/i.test(after)) {
      factor = 1
      hasExplicitEnergyUnit = true
      if (unit === 'WAN_KWH') unitNote = '原文本显式标明 kWh/度，已按 kWh 保留'
    }

    const hasTotalKeyword = /(?:总电量|总用电量|单日电量|日用电量|日电量|合计|总计|用电量|电量|总有功|总|峰平谷总)\s*[:：=\s]*$/.test(
      before
    )
    const isAfterDate = dateRange ? start >= dateRange.end : true
    const isLeadingSmallInt =
      dateRange && start < dateRange.start && !beforeAll && Number.isInteger(val) && val <= 999 && !hasExplicitEnergyUnit

    candidates.push({
      start,
      end,
      rawNum,
      rawVal: val,
      kwh: Number((val * factor).toFixed(2)),
      hasTotalKeyword,
      hasExplicitEnergyUnit,
      isAfterDate,
      isLeadingSmallInt,
      unitNote
    })
  }
  return candidates
}

function pickBestEnergyCandidate(candidates) {
  if (!candidates || candidates.length === 0) return null
  if (candidates.length === 1) {
    return candidates[0].isLeadingSmallInt ? null : candidates[0]
  }
  // 优先级 1：明确带“合计/总电量/电量”关键词
  const byKeyword = candidates.filter((c) => c.hasTotalKeyword)
  if (byKeyword.length > 0) return byKeyword[byKeyword.length - 1]

  // 优先级 2：明确带电量单位（kWh/度/万度/MWh）
  const byUnit = candidates.filter((c) => c.hasExplicitEnergyUnit)
  if (byUnit.length === 1) return byUnit[0]
  if (byUnit.length > 1) {
    const afterDateUnit = byUnit.filter((c) => c.isAfterDate)
    const pool = afterDateUnit.length > 0 ? afterDateUnit : byUnit
    // 若最后一项约等于前面各项之和（如峰+平+谷=总），优先取总值
    const sumBefore = pool.slice(0, -1).reduce((s, c) => s + c.kwh, 0)
    const last = pool[pool.length - 1]
    if (pool.length >= 3 && sumBefore > 0 && Math.abs(last.kwh - sumBefore) / Math.max(last.kwh, sumBefore) <= 0.03) {
      return last
    }
    return pool[0]
  }

  // 优先级 3：位于日期之后的数字（天然跳过行首序号列）
  const afterDate = candidates.filter((c) => c.isAfterDate)
  if (afterDate.length === 1) return afterDate[0]
  if (afterDate.length >= 2) {
    const sumBefore = afterDate.slice(0, -1).reduce((s, c) => s + c.kwh, 0)
    const last = afterDate[afterDate.length - 1]
    if (afterDate.length >= 3 && sumBefore > 0 && Math.abs(last.kwh - sumBefore) / Math.max(last.kwh, sumBefore) <= 0.03) {
      return last
    }
    return afterDate[0]
  }

  // 优先级 4：无日期后的数字时，从非序号候选中取最靠近日期的一项
  const nonSerial = candidates.filter((c) => !c.isLeadingSmallInt)
  return nonSerial.length > 0 ? nonSerial[nonSerial.length - 1] : null
}

function extractDayTypeAndRemark(line, dateMatch, energyCand) {
  let cleaned = line
  const ranges = []
  if (dateMatch) ranges.push([dateMatch.start, dateMatch.end])
  if (energyCand) {
    // 同时清理紧跟数字后的电量单位
    const afterSlice = line.slice(energyCand.end)
    const unitM = afterSlice.match(/^\s*(?:万?\s*(?:kwh|千瓦时|度)|mwh|兆瓦时)/i)
    ranges.push([energyCand.start, energyCand.end + (unitM ? unitM[0].length : 0)])
  }
  ranges.sort((a, b) => b[0] - a[0])
  for (const [s, e] of ranges) {
    cleaned = cleaned.slice(0, s) + ' ' + cleaned.slice(e)
  }
  cleaned = cleaned
    .replace(/\b\d{1,2}:\d{2}(?::\d{2})?\b/g, ' ')
    .replace(/(?:日期|时间|单日总用电量|单日电量|日用电量|日电量|总电量|用电量|电量|合计|总计)\s*[:：=]/g, ' ')
    .replace(/^[0-9]+[、.．)）]\s*/, '')

  const tokens = cleaned
    .replace(/[，；]/g, ',')
    .split(/[\t,;|:：]+|\s+/)
    .map((s) => s.trim())
    .filter((s) => s && !/^[-—_=]+$/.test(s))

  let dayType = ''
  const remarkParts = []
  for (const tok of tokens) {
    const dt = normalizeDayTypeOverride(tok)
    if (dt && !dayType) {
      dayType = dt
    } else {
      remarkParts.push(tok)
    }
  }
  if (!dayType && dateMatch?.inferredDay && dateMatch.inferredDayType) {
    dayType = dateMatch.inferredDayType
  }
  return {
    dayType,
    remark: remarkParts.join(' ').trim()
  }
}

function detectStandaloneContextYear(line) {
  const m = line.match(/(?:^|[^\d])(20\d{2})\s*年?(?:$|[^\d])/)
  if (!m) return null
  const y = Number(m[1])
  return y >= 2000 && y <= 2100 ? y : null
}

function parseSingleTypicalSegment({ segment, lineNo, unit, contextYear, defaultYear, calendarDayTypes }) {
  const dateMatches = findDateMatchesInLine(segment, contextYear, defaultYear, calendarDayTypes)
  const dateMatch = dateMatches[0] || null
  const energyCands = extractEnergyCandidatesFromText(
    segment,
    unit,
    dateMatch ? { start: dateMatch.start, end: dateMatch.end } : null
  )
  const energyCand = pickBestEnergyCandidate(energyCands)

  if (!dateMatch && !energyCand) {
    return { kind: 'ignored', lineNo, rawLine: segment }
  }
  // 若仅模糊匹配到“某月”(缺具体几号)且整行无电量数值，同时像标题行(含“明细/汇总/表/如下”或以冒号结尾)，则视为标题行而非残缺记录
  if (
    dateMatch?.inferredDay &&
    !energyCand &&
    /(?:明细|清单|汇总|列表|统计|数据|表头|如下|典型日)\s*[:：]?$|[:：]$/.test(segment.trim())
  ) {
    return { kind: 'ignored', lineNo, rawLine: segment, explicitYear: dateMatch.explicitYear || null }
  }

  const { dayType, remark } = extractDayTypeAndRemark(segment, dateMatch, energyCand)
  const issues = []
  let status = 'ok'

  if (!dateMatch) {
    status = 'incomplete'
    issues.push('缺少具体日期，请直接选择日期')
  } else {
    if (dateMatch.inferredDay) {
      status = 'needs_review'
      issues.push(
        `仅识别到 ${dateMatch.dataDate.slice(0, 4)}年${dateMatch.inferredMonth}月（缺具体几号），已按日历暂推 ${dateMatch.dataDate}，请核对`
      )
    } else if (dateMatch.inferredYear) {
      status = 'needs_review'
      const yearSrc = dateMatch.inferredYearSource === 'CONTEXT' ? '上文年份' : '默认年份'
      issues.push(`原文本缺年份，已按${yearSrc}补全为 ${dateMatch.dataDate}${dateMatch.isDotMonthDay ? '（点号月日）' : ''}，请核对`)
    }
  }

  if (!energyCand) {
    status = 'incomplete'
    issues.push('缺少单日总电量数值，请直接补填')
  } else if (energyCand.unitNote) {
    if (status === 'ok') status = 'needs_review'
    issues.push(energyCand.unitNote)
  }

  return {
    kind: 'row',
    uid: `paste_row_${lineNo}_${Math.random().toString(36).slice(2, 7)}`,
    lineNo: String(lineNo),
    rawLine: segment,
    dataDate: dateMatch ? dateMatch.dataDate : '',
    dailyEnergyKwh: energyCand ? energyCand.kwh : null,
    dayType,
    representMonthDayType: true,
    remark,
    explicitYear: dateMatch?.explicitYear || null,
    inferredYear: Boolean(dateMatch?.inferredYear),
    inferredDay: Boolean(dateMatch?.inferredDay),
    status,
    issues
  }
}

/**
 * 统计预览列表中是否存在重复日期（如分时 24h、峰平谷分项或同日重复粘贴）
 */
export function summarizeDuplicateDates(rows = []) {
  const byDate = new Map()
  for (const r of rows) {
    const d = normalizeDateString(r?.dataDate || '')
    const e = Number(r?.dailyEnergyKwh)
    if (!d || !Number.isFinite(e) || e <= 0) continue
    if (!byDate.has(d)) byDate.set(d, [])
    byDate.get(d).push(r)
  }
  const groups = []
  for (const [dataDate, list] of byDate.entries()) {
    if (list.length > 1) {
      const sumKwh = Number(list.reduce((s, x) => s + Number(x.dailyEnergyKwh || 0), 0).toFixed(2))
      const lastKwh = Number(Number(list[list.length - 1].dailyEnergyKwh || 0).toFixed(2))
      groups.push({ dataDate, count: list.length, sumKwh, lastKwh })
    }
  }
  groups.sort((a, b) => a.dataDate.localeCompare(b.dataDate))
  return groups
}

/**
 * 根据预览表与重复日期策略（SUM: 同日累加求和 / KEEP_LAST: 保留最后一条）生成最终典型日列表
 */
export function buildTypicalDayItemsFromPreview(rows = [], duplicateStrategy = 'SUM') {
  if (!Array.isArray(rows)) return []
  const mode = String(duplicateStrategy || 'SUM').toUpperCase()
  const byDate = new Map()
  for (const r of rows) {
    if (!r || typeof r !== 'object') continue
    const dataDate = normalizeDateString(r.dataDate || '')
    const energy = Number(r.dailyEnergyKwh)
    if (!dataDate || !Number.isFinite(energy) || energy <= 0) continue
    const dayType = normalizeDayTypeOverride(r.dayType || '')
    const remark = r.remark ? String(r.remark).trim() : ''
    const repFlag = r.representMonthDayType !== false

    if (mode === 'SUM' && byDate.has(dataDate)) {
      const prev = byDate.get(dataDate)
      const mergedRemark =
        remark && prev.remark && !prev.remark.includes(remark)
          ? `${prev.remark}; ${remark}`
          : (prev.remark || remark)
      byDate.set(dataDate, {
        dataDate,
        dailyEnergyKwh: Number((prev.dailyEnergyKwh + energy).toFixed(2)),
        dayType: prev.dayType || dayType,
        representMonthDayType: prev.representMonthDayType && repFlag,
        remark: mergedRemark
      })
    } else {
      byDate.set(dataDate, {
        dataDate,
        dailyEnergyKwh: Number(energy.toFixed(2)),
        dayType,
        representMonthDayType: repFlag,
        remark
      })
    }
  }
  return Array.from(byDate.values()).sort((a, b) => a.dataDate.localeCompare(b.dataDate))
}

/**
 * 本地增强型典型日文本解析引擎（返回逐行诊断预审明细，不静默丢弃残缺行，不静默吞掉同日重复行）。
 * 支持：
 * - 完整/两位年/紧凑8位/缺年份月日/仅含月份缺“号”的残缺日期
 * - 上下文年份自动继承（如标题行写“2025年典型日”，明细行只写“7月15日”）
 * - 千分位逗号、中文冒号粘连、行内显式“万度/万kWh/MWh”换算、跳过序号列、峰平谷+合计自动取合计
 * - 单行粘贴多组日期+电量、竖向跨两行配对（一行日期下一行电量）、横向两行表格配对（第一行全日期第二行全电量）
 * - 同日多行重复检测（支持按同日求和合并或保留最后一条）
 */
export function parsePastedTypicalDaysDetailed(
  text,
  {
    unit = 'KWH',
    defaultYear = 2025,
    calendarDayTypes = {},
    duplicateStrategy = 'KEEP_LAST'
  } = {}
) {
  if (!text || typeof text !== 'string' || !text.trim()) {
    return {
      rows: [],
      ignoredLines: [],
      duplicateDateGroups: [],
      items: [],
      parsedCount: 0,
      stats: { totalInputLines: 0, okCount: 0, reviewCount: 0, incompleteCount: 0, ignoredCount: 0 }
    }
  }

  const rawLines = text.split(/\r\n|\r|\n/)
  const nonEmpty = []
  for (let i = 0; i < rawLines.length; i++) {
    const trimmed = rawLines[i].trim()
    if (trimmed) {
      nonEmpty.push({ lineNo: i + 1, text: trimmed })
    }
  }

  const rows = []
  const ignoredLines = []
  let contextYear = null

  let idx = 0
  while (idx < nonEmpty.length) {
    const cur = nonEmpty[idx]
    const dateMatches = findDateMatchesInLine(cur.text, contextYear, defaultYear, calendarDayTypes)

    // 情况 1：横向两行表格（当前行有 >=2 个日期且无电量，下一行无日期且有 >=2 个正数电量）
    if (dateMatches.length >= 2) {
      let strippedDates = cur.text
      for (let k = dateMatches.length - 1; k >= 0; k--) {
        strippedDates = strippedDates.slice(0, dateMatches[k].start) + ' ' + strippedDates.slice(dateMatches[k].end)
      }
      const curEnergies = extractEnergyCandidatesFromText(strippedDates, unit, null)
      if (curEnergies.length === 0 && idx + 1 < nonEmpty.length) {
        const next = nonEmpty[idx + 1]
        const nextDates = findDateMatchesInLine(next.text, contextYear, defaultYear, calendarDayTypes)
        const nextEnergies = extractEnergyCandidatesFromText(next.text, unit, null)
        if (nextDates.length === 0 && nextEnergies.length >= 2) {
          const pairCount = Math.max(dateMatches.length, nextEnergies.length)
          for (let p = 0; p < pairCount; p++) {
            const dm = dateMatches[p] || null
            const ec = nextEnergies[p] || null
            if (dm?.explicitYear) contextYear = dm.explicitYear
            const issues = []
            let status = 'ok'
            if (!dm) {
              status = 'incomplete'
              issues.push('横排表格缺对应日期，请补选')
            } else if (dm.inferredDay) {
              status = 'needs_review'
              issues.push(`横排日期缺具体几号，已暂推 ${dm.dataDate}，请核对`)
            } else if (dm.inferredYear) {
              status = 'needs_review'
              issues.push(`横排日期缺年份，已补全为 ${dm.dataDate}，请核对`)
            }
            if (!ec) {
              status = 'incomplete'
              issues.push('横排表格缺对应电量，请补填')
            } else if (ec.unitNote) {
              if (status === 'ok') status = 'needs_review'
              issues.push(ec.unitNote)
            }
            rows.push({
              uid: `paste_h_${cur.lineNo}_${p}`,
              lineNo: `${cur.lineNo}-${next.lineNo}`,
              rawLine: `${dm ? dm.rawDate : '(缺日期)'} / ${ec ? ec.rawNum : '(缺电量)'}`,
              dataDate: dm ? dm.dataDate : '',
              dailyEnergyKwh: ec ? ec.kwh : null,
              dayType: dm?.inferredDay ? (dm.inferredDayType || '') : '',
              representMonthDayType: true,
              remark: '',
              explicitYear: dm?.explicitYear || null,
              inferredYear: Boolean(dm?.inferredYear),
              inferredDay: Boolean(dm?.inferredDay),
              status,
              issues
            })
          }
          idx += 2
          continue
        }
      }

      // 情况 2：单行塞入多组“日期 + 电量”（如用分号/逗号/空格连写在一行里）
      if (curEnergies.length >= 2) {
        for (let k = 0; k < dateMatches.length; k++) {
          const segStart = k === 0 ? 0 : dateMatches[k].start
          const segEnd = k + 1 < dateMatches.length ? dateMatches[k + 1].start : cur.text.length
          const seg = cur.text.slice(segStart, segEnd).trim()
          if (!seg) continue
          const parsed = parseSingleTypicalSegment({
            segment: seg,
            lineNo: `${cur.lineNo}.${k + 1}`,
            unit,
            contextYear,
            defaultYear,
            calendarDayTypes
          })
          if (parsed.kind === 'row') {
            if (parsed.explicitYear) contextYear = parsed.explicitYear
            rows.push(parsed)
          }
        }
        idx += 1
        continue
      }
    }

    // 情况 3：竖向两行拆开（当前行几乎只有日期/日期标签且无电量，紧邻下一行几乎只有电量/电量标签且无日期）
    if (dateMatches.length === 1 && idx + 1 < nonEmpty.length) {
      const dm = dateMatches[0]
      const curEnergies = extractEnergyCandidatesFromText(cur.text, unit, { start: dm.start, end: dm.end })
      const curRest = (cur.text.slice(0, dm.start) + ' ' + cur.text.slice(dm.end))
        .replace(/(?:数据日期|采样日期|日期|时间)\s*[:：=]?/g, '')
        .replace(/[\s,，;；:：|、\-—]+/g, '')
      if (curEnergies.length === 0 && curRest.length === 0) {
        const next = nonEmpty[idx + 1]
        const nextDates = findDateMatchesInLine(next.text, contextYear, defaultYear, calendarDayTypes)
        const nextEnergies = extractEnergyCandidatesFromText(next.text, unit, null)
        if (nextDates.length === 0 && nextEnergies.length === 1) {
          const ne = nextEnergies[0]
          const nextRest = (next.text.slice(0, ne.start) + ' ' + next.text.slice(ne.end))
            .replace(/(?:单日总用电量|单日电量|日用电量|日电量|总用电量|总电量|用电量|电量|合计|总计)\s*[:：=]?/g, '')
            .replace(/^\s*(?:万?\s*(?:kwh|千瓦时|度)|mwh|兆瓦时)/gi, '')
            .replace(/(?:万?\s*(?:kwh|千瓦时|度)|mwh|兆瓦时)/gi, '')
            .replace(/[\s,，;；:：|、\-—]+/g, '')
          if (nextRest.length === 0) {
            const combined = `${cur.text}  ${next.text}`
            const parsed = parseSingleTypicalSegment({
              segment: combined,
              lineNo: `${cur.lineNo}-${next.lineNo}`,
              unit,
              contextYear,
              defaultYear,
              calendarDayTypes
            })
            if (parsed.kind === 'row') {
              if (parsed.explicitYear) contextYear = parsed.explicitYear
              rows.push(parsed)
              idx += 2
              continue
            }
          }
        }
      }
    }

    // 情况 4：普通单行解析（同时识别仅含年份的标题行作为后续行上下文年份）
    const parsed = parseSingleTypicalSegment({
      segment: cur.text,
      lineNo: cur.lineNo,
      unit,
      contextYear,
      defaultYear,
      calendarDayTypes
    })
    if (parsed.kind === 'row') {
      if (parsed.explicitYear) contextYear = parsed.explicitYear
      rows.push(parsed)
    } else {
      const headerYear = detectStandaloneContextYear(cur.text)
      if (headerYear) {
        contextYear = headerYear
      }
      ignoredLines.push({ lineNo: cur.lineNo, rawLine: cur.text, contextYearFound: headerYear || null })
    }
    idx += 1
  }

  const duplicateDateGroups = summarizeDuplicateDates(rows)
  const dupSet = new Set(duplicateDateGroups.map((g) => g.dataDate))
  for (const r of rows) {
    r.isDuplicateDate = Boolean(r.dataDate && dupSet.has(r.dataDate))
  }

  const items = buildTypicalDayItemsFromPreview(rows, duplicateStrategy)
  const stats = {
    totalInputLines: nonEmpty.length,
    okCount: rows.filter((r) => r.status === 'ok').length,
    reviewCount: rows.filter((r) => r.status === 'needs_review').length,
    incompleteCount: rows.filter((r) => r.status === 'incomplete').length,
    ignoredCount: ignoredLines.length
  }

  return {
    rows,
    ignoredLines,
    duplicateDateGroups,
    items,
    parsedCount: items.length,
    stats
  }
}

/**
 * 解析粘贴的典型日单日总用电量文本（兼容旧调用签名，底层已升级为增强容错引擎）
 */
export function parsePastedTypicalDaysText(text, unit = 'KWH', options = {}) {
  const detail = parsePastedTypicalDaysDetailed(text, {
    unit,
    defaultYear: options.defaultYear || 2025,
    calendarDayTypes: options.calendarDayTypes || {},
    duplicateStrategy: options.duplicateStrategy || 'KEEP_LAST'
  })
  return {
    items: detail.items,
    parsedCount: detail.parsedCount,
    detail
  }
}

/**
 * 结合项目工作日历天数，预检「典型日单日总用电量」与「分月总电量账单」之间的一致性偏差
 */
export function normalizeHistoricalMonthlyMap(rawHist) {
  const out = {}
  if (!rawHist || typeof rawHist !== 'object') return out
  const years = Object.keys(rawHist)
    .map((k) => Number(k))
    .filter((y) => Number.isInteger(y) && y >= 2000 && y <= 2100)
    .sort((a, b) => a - b)

  for (const y of years) {
    const val = rawHist[y] !== undefined ? rawHist[y] : rawHist[String(y)]
    const mMap = Array.isArray(val) ? monthlyArrayToMap(val) : monthlyArrayToMap(mapToMonthlyArray(val))
    if (Object.keys(mMap).length > 0) {
      out[y] = mMap
    }
  }
  return out
}

export function buildEditableHistoricalMap(rawHistorical, fallbackMonthly, simYear = 2026, preferredSeedYear = null) {
  const hist = normalizeHistoricalMonthlyMap(rawHistorical)
  const out = {}
  for (const yKey of Object.keys(hist)) {
    out[Number(yKey)] = mapToMonthlyArray(hist[yKey])
  }
  const hasAnyHist = Object.keys(out).length > 0
  if (!hasAnyHist) {
    const fallbackArr = Array.isArray(fallbackMonthly) ? fallbackMonthly.slice(0, 12) : mapToMonthlyArray(fallbackMonthly)
    const fallbackSum = sumMonthlyTargets(fallbackArr)
    const seedYear = Number(preferredSeedYear) || Number(simYear) - 1
    if (fallbackSum.filledCount > 0) {
      out[seedYear] = fallbackArr
    } else {
      out[Number(simYear) - 1] = createEmptyMonthlyArray()
      out[Number(simYear)] = createEmptyMonthlyArray()
    }
  }
  return out
}

export function resolveEffectiveMonthlyPreview({
  historicalByYear = {},
  fallbackMonthly = null,
  rule = 'LATEST_AVAILABLE',
  sourceYear = null,
  simYear = 2026
} = {}) {
  const hist = normalizeHistoricalMonthlyMap(historicalByYear)
  const years = Object.keys(hist)
    .map(Number)
    .sort((a, b) => a - b)

  if (years.length === 0) {
    const arr = Array.isArray(fallbackMonthly) ? fallbackMonthly.slice(0, 12) : mapToMonthlyArray(fallbackMonthly)
    const { filledCount, totalKwh } = sumMonthlyTargets(arr)
    return {
      effectiveArray: arr,
      effectiveMap: monthlyArrayToMap(arr),
      monthSourceLabels: Array.from({ length: 12 }, () => ''),
      monthSourceYearNums: Array.from({ length: 12 }, () => null),
      filledCount,
      totalKwh,
      usedHistorical: false,
      summaryText: filledCount > 0 ? `已填 ${filledCount}/12 个月 · 合计 ${totalKwh.toLocaleString('zh-CN')} kWh` : '暂未填报分月电量'
    }
  }

  const normRule = ['SINGLE_YEAR', 'MULTI_YEAR_AVG'].includes(String(rule || '').toUpperCase())
    ? String(rule).toUpperCase()
    : 'LATEST_AVAILABLE'

  let resolvedSingle = Number(sourceYear)
  if (normRule === 'SINGLE_YEAR' && (!Number.isInteger(resolvedSingle) || !hist[resolvedSingle])) {
    const le = years.filter((y) => y <= simYear)
    resolvedSingle = le.length > 0 ? le[le.length - 1] : years[years.length - 1]
  }

  const effectiveArray = createEmptyMonthlyArray()
  const monthSourceLabels = Array.from({ length: 12 }, () => '')
  const monthSourceYearNums = Array.from({ length: 12 }, () => null)
  const yearUsageCount = new Map()

  for (let m = 1; m <= 12; m++) {
    const pickedYears = []
    const pickedVals = []
    if (normRule === 'SINGLE_YEAR') {
      const v = hist[resolvedSingle]?.[m]
      if (v > 0) {
        pickedYears.push(resolvedSingle)
        pickedVals.push(v)
      }
    } else if (normRule === 'MULTI_YEAR_AVG') {
      for (const y of years) {
        const v = hist[y]?.[m]
        if (v > 0) {
          pickedYears.push(y)
          pickedVals.push(v)
        }
      }
    } else {
      let bestLe = null
      let bestAny = null
      for (const y of years) {
        if (hist[y]?.[m] > 0) {
          if (y <= simYear && (bestLe === null || y > bestLe)) bestLe = y
          if (bestAny === null || y > bestAny) bestAny = y
        }
      }
      const chosen = bestLe !== null ? bestLe : bestAny
      if (chosen !== null) {
        pickedYears.push(chosen)
        pickedVals.push(hist[chosen][m])
      }
    }

    if (pickedVals.length > 0) {
      const avg = pickedVals.reduce((s, v) => s + v, 0) / pickedVals.length
      effectiveArray[m - 1] = Number(avg.toFixed(2))
      if (pickedYears.length === 1) {
        monthSourceLabels[m - 1] = `${pickedYears[0]}年`
        monthSourceYearNums[m - 1] = pickedYears[0]
        yearUsageCount.set(pickedYears[0], (yearUsageCount.get(pickedYears[0]) || 0) + 1)
      } else {
        monthSourceLabels[m - 1] = `${pickedYears[0]}~${pickedYears[pickedYears.length - 1]}均值`
        monthSourceYearNums[m - 1] = pickedYears[pickedYears.length - 1]
      }
    }
  }

  const { filledCount, totalKwh } = sumMonthlyTargets(effectiveArray)
  let summaryText = '暂未填报分月电量'
  if (filledCount > 0) {
    if (normRule === 'MULTI_YEAR_AVG') {
      summaryText = `多年度同月均值 (${years.join('/')}年) · 覆盖 ${filledCount}/12 月 · 合计 ${totalKwh.toLocaleString('zh-CN', { maximumFractionDigits: 2 })} kWh`
    } else if (normRule === 'SINGLE_YEAR') {
      summaryText = `基准年 ${resolvedSingle}年 · 覆盖 ${filledCount}/12 月 · 合计 ${totalKwh.toLocaleString('zh-CN', { maximumFractionDigits: 2 })} kWh`
    } else {
      const parts = Array.from(yearUsageCount.entries())
        .sort((a, b) => b[0] - a[0])
        .map(([y, cnt]) => `${y}年(${cnt}月)`)
      summaryText = `生效来源：${parts.join(' + ')} · 共 ${filledCount}/12 月 · 合计 ${totalKwh.toLocaleString('zh-CN', { maximumFractionDigits: 2 })} kWh`
    }
  }

  return {
    effectiveArray,
    effectiveMap: monthlyArrayToMap(effectiveArray),
    monthSourceLabels,
    monthSourceYearNums,
    filledCount,
    totalKwh,
    usedHistorical: true,
    summaryText
  }
}

export function computeTypicalMonthlyConsistency({
  monthlyArray = [],
  typicalDays = [],
  calendarMonthDayCounts = [],
  calendarMonthDayCountsByYear = null,
  monthSourceYearNums = null,
  calendarDayTypes = {},
  simYear = 2026
} = {}) {
  const cleanAnchors = normalizeTypicalDayList(typicalDays)
  if (cleanAnchors.length === 0) return []

  const getMonthCal = (month, targetYear) => {
    const yearList =
      (calendarMonthDayCountsByYear && (calendarMonthDayCountsByYear[targetYear] || calendarMonthDayCountsByYear[String(targetYear)])) ||
      calendarMonthDayCounts ||
      []
    const found = yearList.find((mc) => mc && Number(mc.month) === Number(month))
    if (found) return found
    return {
      month,
      totalDays: new Date(targetYear, month, 0).getDate(),
      workdayCount: 22,
      nonWorkdayCount: 8,
      vacationCount: 0
    }
  }

  // 按月归纳典型日锚点与日类型均值
  const byMonth = new Map()
  for (const a of cleanAnchors) {
    const m = Number(a.dataDate.slice(5, 7))
    const dt = resolveAnchorDayType(a, calendarDayTypes)
    if (!byMonth.has(m)) byMonth.set(m, [])
    byMonth.get(m).push({ ...a, resolvedDayType: dt })
  }

  // 从同月成对锚点学习项目 非工作日/工作日、寒暑假/工作日 比例
  const nwdRatios = []
  const vacRatios = []
  const monthTypeAvg = new Map()
  for (const [m, list] of byMonth.entries()) {
    const sums = {}
    const cnts = {}
    for (const a of list) {
      if (!a.representMonthDayType) continue
      sums[a.resolvedDayType] = (sums[a.resolvedDayType] || 0) + a.dailyEnergyKwh
      cnts[a.resolvedDayType] = (cnts[a.resolvedDayType] || 0) + 1
    }
    const avgs = {}
    for (const dt of Object.keys(sums)) {
      avgs[dt] = sums[dt] / cnts[dt]
    }
    monthTypeAvg.set(m, avgs)
    if (avgs.WORKDAY > 0 && avgs.NON_WORKDAY > 0) {
      nwdRatios.push(avgs.NON_WORKDAY / avgs.WORKDAY)
    }
    if (avgs.WORKDAY > 0 && avgs.VACATION > 0) {
      vacRatios.push(avgs.VACATION / avgs.WORKDAY)
    }
  }
  const learnedNwdRatio = nwdRatios.length
    ? nwdRatios.reduce((s, v) => s + v, 0) / nwdRatios.length
    : 0.7
  const learnedVacRatio = vacRatios.length
    ? vacRatios.reduce((s, v) => s + v, 0) / vacRatios.length
    : 0.45

  const checks = []
  for (const m of Array.from(byMonth.keys()).sort((a, b) => a - b)) {
    const list = byMonth.get(m)
    const avgs = monthTypeAvg.get(m) || {}
    // 若该月账单来自某历史年份(如2025)且典型日也属于该年，使用该历史年份的日历天数核验（避免春节错位误报）
    const billYear = Array.isArray(monthSourceYearNums) ? monthSourceYearNums[m - 1] : null
    const anchorYears = Array.from(new Set(list.map((a) => Number(a.dataDate.slice(0, 4)))))
    const checkYear =
      billYear && anchorYears.length === 1 && anchorYears[0] === billYear ? billYear : simYear
    const cal = getMonthCal(m, checkYear)
    const mTarget = Number(monthlyArray?.[m - 1] || 0)

    // 估算各日类型日均电量
    let wdEst = avgs.WORKDAY || null
    let nwdEst = avgs.NON_WORKDAY || null
    let vacEst = avgs.VACATION || null
    if (wdEst != null) {
      if (nwdEst == null) nwdEst = wdEst * learnedNwdRatio
      if (vacEst == null) vacEst = wdEst * learnedVacRatio
    } else if (nwdEst != null) {
      wdEst = nwdEst / Math.max(0.1, learnedNwdRatio)
      if (vacEst == null) vacEst = wdEst * learnedVacRatio
    } else if (vacEst != null) {
      wdEst = vacEst / Math.max(0.05, learnedVacRatio)
      nwdEst = wdEst * learnedNwdRatio
    } else {
      const avgAll = list.reduce((s, a) => s + a.dailyEnergyKwh, 0) / list.length
      wdEst = avgAll
      nwdEst = avgAll * learnedNwdRatio
      vacEst = avgAll * learnedVacRatio
    }

    const anchoredDaysSum =
      (avgs.WORKDAY ? cal.workdayCount * avgs.WORKDAY : 0) +
      (avgs.NON_WORKDAY ? cal.nonWorkdayCount * avgs.NON_WORKDAY : 0) +
      (avgs.VACATION ? cal.vacationCount * avgs.VACATION : 0)
    const estimatedMonthKwh = Number(
      (cal.workdayCount * wdEst + cal.nonWorkdayCount * nwdEst + cal.vacationCount * vacEst).toFixed(1)
    )
    const yearNote = checkYear !== simYear ? ` [按${checkYear}年日历]` : ''

    if (mTarget > 0) {
      const diffPct = Number((((estimatedMonthKwh - mTarget) / mTarget) * 100).toFixed(1))
      let status = 'ok'
      let message = `推算月电量 ${estimatedMonthKwh.toLocaleString('zh-CN')} vs 账单 ${mTarget.toLocaleString('zh-CN')} kWh（偏差 ${diffPct >= 0 ? '+' : ''}${diffPct}%）${yearNote}`
      if (anchoredDaysSum > mTarget * 1.02) {
        status = 'danger'
        message += ' · 已锚定典型日×天数已超月账单，生成时将按月账单守恒并保持日类型比例统筹缩放'
      } else if (Math.abs(diffPct) > 15) {
        status = 'warn'
        message += ' · 偏差超 15%，建议核对抄表周期/工作日历或典型日代表性'
      }
      checks.push({
        month: m,
        checkYear,
        anchorCount: list.length,
        monthlyTargetKwh: mTarget,
        estimatedMonthKwh,
        diffPct,
        status,
        message
      })
    } else {
      checks.push({
        month: m,
        checkYear,
        anchorCount: list.length,
        monthlyTargetKwh: null,
        estimatedMonthKwh,
        diffPct: null,
        status: 'info',
        message: `未填 ${m}月账单，将按典型日推算约 ${estimatedMonthKwh.toLocaleString('zh-CN')} kWh（工作日${cal.workdayCount}天/非工作日${cal.nonWorkdayCount}天${cal.vacationCount > 0 ? `/寒暑假${cal.vacationCount}天` : ''}）${yearNote}`
      })
    }
  }
  return checks
}

export function normalizeMeterCalibrationList(list, { rule = 'LATEST_AVAILABLE', sourceYear = null, simYear = 2026 } = {}) {
  if (!Array.isArray(list)) return []
  const byCode = new Map()
  for (const item of list) {
    if (!item || typeof item !== 'object') continue
    const meterCode = String(item.meterCode || '').trim()
    if (!meterCode) continue
    const meterName = String(item.meterName || '').trim() || meterCode
    const histMap = normalizeHistoricalMonthlyMap(item.historicalByYear || item.historicalMonthlyEnergies)
    const fallbackMap = Array.isArray(item.monthlyArray)
      ? monthlyArrayToMap(item.monthlyArray)
      : monthlyArrayToMap(mapToMonthlyArray(item.monthlyTargetEnergies))
    const resolved =
      Object.keys(histMap).length > 0
        ? resolveEffectiveMonthlyPreview({
            historicalByYear: histMap,
            rule: item.monthlyAggregationRule || rule,
            sourceYear: item.monthlySourceYear || sourceYear,
            simYear
          }).effectiveMap
        : fallbackMap
    const typicalDayEnergies = normalizeTypicalDayList(item.typicalDayEnergies)
    const annualNum = Number(item.targetAnnualEnergy)
    const fixedNum =
      item.fixedBaseloadKw !== null && item.fixedBaseloadKw !== undefined && item.fixedBaseloadKw !== ''
        ? Number(item.fixedBaseloadKw)
        : null
    byCode.set(meterCode, {
      meterCode,
      meterName,
      enabled: item.enabled !== false,
      sceneType: String(item.sceneType || '').trim().toUpperCase(),
      monthlyTargetEnergies: resolved,
      historicalMonthlyEnergies: histMap,
      monthlyAggregationRule: String(item.monthlyAggregationRule || '').trim().toUpperCase(),
      monthlySourceYear: Number.isInteger(Number(item.monthlySourceYear)) && Number(item.monthlySourceYear) >= 2000 ? Number(item.monthlySourceYear) : null,
      crossYearCalendarAdjust: String(item.crossYearCalendarAdjust || '').trim().toUpperCase(),
      typicalDayEnergies,
      targetAnnualEnergy: Number.isFinite(annualNum) && annualNum > 0 ? Number(annualNum.toFixed(2)) : null,
      fixedBaseloadKw: fixedNum !== null && Number.isFinite(fixedNum) && fixedNum >= 0 ? Number(fixedNum.toFixed(2)) : null,
      remark: item.remark ? String(item.remark).trim() : ''
    })
  }
  return Array.from(byCode.values())
}

let meterUiUid = 1
export function createEditableMeterItem(partial = {}, simYear = 2026) {
  const uid = partial.uid || `meter_${Date.now()}_${meterUiUid++}`
  const historicalByYear = buildEditableHistoricalMap(
    partial.historicalByYear || partial.historicalMonthlyEnergies,
    partial.monthlyArray || partial.monthlyTargetEnergies,
    simYear,
    simYear - 1
  )
  const years = Object.keys(historicalByYear).map(Number).sort((a, b) => b - a)
  const activeYear = partial.activeYear && historicalByYear[partial.activeYear]
    ? Number(partial.activeYear)
    : (years.find((y) => sumMonthlyTargets(historicalByYear[y]).filledCount > 0) || years[0] || simYear - 1)
  const monthlyArray = Array.isArray(partial.monthlyArray)
    ? partial.monthlyArray.slice(0, 12)
    : mapToMonthlyArray(partial.monthlyTargetEnergies)
  const annualNum = Number(partial.targetAnnualEnergy)
  const fixedNum =
    partial.fixedBaseloadKw !== null && partial.fixedBaseloadKw !== undefined && partial.fixedBaseloadKw !== ''
      ? Number(partial.fixedBaseloadKw)
      : undefined
  return {
    uid,
    meterCode: String(partial.meterCode || '').trim(),
    meterName: String(partial.meterName || '').trim(),
    enabled: partial.enabled !== false,
    sceneType: String(partial.sceneType || '').trim().toUpperCase(),
    historicalByYear,
    activeYear,
    monthlyArray,
    monthlyAggregationRule: String(partial.monthlyAggregationRule || '').trim().toUpperCase(),
    monthlySourceYear: partial.monthlySourceYear ? Number(partial.monthlySourceYear) : null,
    crossYearCalendarAdjust: String(partial.crossYearCalendarAdjust || '').trim().toUpperCase(),
    typicalDayEnergies: normalizeTypicalDayList(partial.typicalDayEnergies).map((t) => ({ ...t })),
    targetAnnualEnergy: Number.isFinite(annualNum) && annualNum > 0 ? Number(annualNum.toFixed(2)) : undefined,
    fixedBaseloadKw: fixedNum !== undefined && Number.isFinite(fixedNum) && fixedNum >= 0 ? Number(fixedNum.toFixed(2)) : undefined,
    remark: partial.remark ? String(partial.remark).trim() : ''
  }
}

export function computeMultiMeterMergeOverview(localMeters = [], { rule = 'LATEST_AVAILABLE', sourceYear = null, simYear = 2026 } = {}) {
  const allMeters = Array.isArray(localMeters) ? localMeters : []
  const activeMeters = allMeters.filter((m) => m && m.enabled !== false && String(m.meterCode || '').trim())

  const getMeterEffectiveArr = (m) => {
    if (m.historicalByYear && Object.keys(normalizeHistoricalMonthlyMap(m.historicalByYear)).length > 0) {
      return resolveEffectiveMonthlyPreview({
        historicalByYear: m.historicalByYear,
        rule: m.monthlyAggregationRule || rule,
        sourceYear: m.monthlySourceYear || sourceYear,
        simYear
      }).effectiveArray
    }
    if (m.historicalMonthlyEnergies && Object.keys(normalizeHistoricalMonthlyMap(m.historicalMonthlyEnergies)).length > 0) {
      return resolveEffectiveMonthlyPreview({
        historicalByYear: m.historicalMonthlyEnergies,
        rule: m.monthlyAggregationRule || rule,
        sourceYear: m.monthlySourceYear || sourceYear,
        simYear
      }).effectiveArray
    }
    return Array.isArray(m.monthlyArray) ? m.monthlyArray : mapToMonthlyArray(m.monthlyTargetEnergies)
  }

  const meterRows = allMeters.map((m) => {
    const arr = getMeterEffectiveArr(m)
    const { filledCount, totalKwh } = sumMonthlyTargets(arr)
    const typicalCount = normalizeTypicalDayList(m.typicalDayEnergies).length
    const histYears = Object.keys(normalizeHistoricalMonthlyMap(m.historicalByYear || m.historicalMonthlyEnergies)).map(Number)
    const code = String(m.meterCode || '').trim()
    return {
      uid: m.uid || code,
      meterCode: code || '(未填表号)',
      meterName: String(m.meterName || '').trim() || code || '(未命名表)',
      enabled: m.enabled !== false,
      sceneType: m.sceneType || '',
      histYears,
      filledMonths: filledCount,
      typicalCount,
      monthlyTotalKwh: totalKwh,
      targetAnnualEnergy: Number(m.targetAnnualEnergy) > 0 ? Number(m.targetAnnualEnergy) : null,
      sharePct: 0
    }
  })

  const grandMonthlyTotalKwh = Number(
    meterRows
      .filter((r) => r.enabled)
      .reduce((s, r) => s + r.monthlyTotalKwh, 0)
      .toFixed(2)
  )
  for (const r of meterRows) {
    r.sharePct =
      r.enabled && grandMonthlyTotalKwh > 0 ? Number(((r.monthlyTotalKwh * 100) / grandMonthlyTotalKwh).toFixed(1)) : 0
  }

  let partialMonthCount = 0
  const monthlyRows = []
  for (let m = 1; m <= 12; m++) {
    const perMeterKwh = {}
    let totalKwh = 0
    let filledMeterCount = 0
    const missingMeterNames = []

    for (const meter of activeMeters) {
      const code = String(meter.meterCode || '').trim()
      const name = String(meter.meterName || '').trim() || code
      const arr = getMeterEffectiveArr(meter)
      const val = Number(arr[m - 1] || 0)
      if (Number.isFinite(val) && val > 0) {
        perMeterKwh[code] = Number(val.toFixed(2))
        totalKwh += val
        filledMeterCount++
      } else {
        perMeterKwh[code] = null
        missingMeterNames.push(name)
      }
    }

    let status = 'empty'
    if (activeMeters.length > 0) {
      if (filledMeterCount === activeMeters.length) status = 'complete'
      else if (filledMeterCount > 0) {
        status = 'partial'
        partialMonthCount++
      }
    }

    monthlyRows.push({
      month: m,
      perMeterKwh,
      totalKwh: Number(totalKwh.toFixed(2)),
      filledMeterCount,
      activeMeterCount: activeMeters.length,
      missingMeterNames,
      status
    })
  }

  const totalTypicalCount = activeMeters.reduce(
    (sum, m) => sum + normalizeTypicalDayList(m.typicalDayEnergies).length,
    0
  )

  return {
    activeMeters,
    activeMeterCount: activeMeters.length,
    totalMeterCount: allMeters.length,
    meterRows,
    monthlyRows,
    grandMonthlyTotalKwh,
    partialMonthCount,
    totalTypicalCount
  }
}

export function formatCalibrationBadgeText({
  monthlyTargetEnergies = null,
  historicalMonthlyEnergies = null,
  monthlyAggregationRule = 'LATEST_AVAILABLE',
  monthlySourceYear = null,
  simYear = 2026,
  typicalDayEnergies = null,
  targetAnnualEnergy = null,
  calibrationMode = 'BASELOAD_PRESERVING',
  multiMeterCalibrationEnabled = false,
  meterCalibrations = null
} = {}) {
  const modeLabel = calibrationMode === 'PROPORTIONAL' ? '整体等比' : '保留基荷'

  if (multiMeterCalibrationEnabled) {
    const active = normalizeMeterCalibrationList(meterCalibrations).filter((m) => m.enabled !== false)
    if (active.length === 0) {
      return `多表合算(待配置表计) · ${modeLabel}`
    }
    const totalTyp = active.reduce((s, m) => s + (m.typicalDayEnergies?.length || 0), 0)
    return totalTyp > 0
      ? `多表合算 ${active.length}表 (典型日 ${totalTyp}天) · ${modeLabel}`
      : `多表合算 ${active.length}表 · ${modeLabel}`
  }

  const resolvedMonthly = resolveEffectiveMonthlyPreview({
    historicalByYear: historicalMonthlyEnergies,
    fallbackMonthly: monthlyTargetEnergies,
    rule: monthlyAggregationRule,
    sourceYear: monthlySourceYear,
    simYear
  })
  const filledCount = resolvedMonthly.filledCount
  const typicalCount = normalizeTypicalDayList(typicalDayEnergies).length
  const hasAnnual = Number(targetAnnualEnergy) > 0

  if (typicalCount > 0) {
    if (filledCount > 0 && hasAnnual && filledCount < 12) {
      return `月度 ${filledCount}/12月 + 典型日 ${typicalCount}天 + 年度兜底 · ${modeLabel}`
    }
    if (filledCount > 0) {
      return `月度 ${filledCount}/12月 + 典型日 ${typicalCount}天 · ${modeLabel}`
    }
    if (hasAnnual) {
      return `年度 + 典型日 ${typicalCount}天 · ${modeLabel}`
    }
    return `典型日校准 ${typicalCount}天 · ${modeLabel}`
  }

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
