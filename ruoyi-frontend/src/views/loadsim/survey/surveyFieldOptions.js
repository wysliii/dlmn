/**
 * 项目调研收资表标准化选项、设备功率预设与日期/作息转换工具
 */

export const getCurrentYear = () => new Date().getFullYear()

export const getDefaultBillYears = () => {
  const cy = getCurrentYear()
  return [cy - 3, cy - 2, cy - 1, cy]
}

export const TRANSFORMER_CAPACITY_OPTIONS = [
  50, 80, 100, 125, 160, 200, 250, 315, 400, 500, 630, 800, 1000, 1250, 1600, 2000, 2500, 3150
]

export const QUICK_TRANSFORMER_CAPS = [315, 500, 630, 800, 1000, 1250]

export const TRANSFORMER_TYPE_OPTIONS = [
  '干式变(SCB)',
  '油浸式(S11/S13)',
  '箱式变(欧变/美变)'
]

export const TRANSFORMER_MODEL_OPTIONS = [
  'SCB14',
  'SCB13',
  'SCB12',
  'SCB11',
  'SCB10',
  'S22',
  'S20',
  'S13',
  'S11'
]

export const TRANSFORMER_STATUS_OPTIONS = ['在用', '备用', '停运', '拟增容']

export const ROOF_WATERPROOF_OPTIONS = [
  'SBS改性沥青卷材',
  'TPO防水卷材',
  'PVC防水卷材',
  '聚氨酯防水涂料',
  '彩钢瓦金属屋面',
  '混凝土刚性防水'
]

export const WINDOW_DOOR_OPTIONS = [
  '断桥铝双层中空玻璃',
  '断桥铝三层中空玻璃',
  '塑钢双层中空玻璃',
  '塑钢单层玻璃',
  '普通铝合金单玻',
  '普通铝合金双玻'
]

export const BUILDING_ORIENTATION_OPTIONS = [
  '南北朝向',
  '坐北朝南',
  '东西朝向',
  '南偏东',
  '南偏西',
  '多朝向/围合'
]

export const ENERGY_STANDARD_OPTIONS = [
  { label: '未执行节能(0%)', value: 0 },
  { label: '节能 30%', value: 30 },
  { label: '节能 50%', value: 50 },
  { label: '节能 65%', value: 65 },
  { label: '节能 75%', value: 75 }
]

export const RADIATOR_TYPE_OPTIONS = [
  '铸铁暖气片',
  '钢制暖气片',
  '铜铝复合暖气片',
  '压铸铝暖气片',
  '地暖盘管',
  '风机盘管'
]

export const PIPE_LAY_MODE_OPTIONS = ['直埋敷设', '架空敷设', '管沟敷设', '沿墙明装']

export const BREAK_ROAD_OPTIONS = ['需破路', '无需破路', '部分破路']

export const LAMP_PRESETS = [
  { label: 'T8荧光灯管(36W)', value: 'T8荧光灯管(36W)', powerKw: 0.036 },
  { label: 'T8荧光灯管(18W)', value: 'T8荧光灯管(18W)', powerKw: 0.018 },
  { label: 'T5荧光灯管(28W)', value: 'T5荧光灯管(28W)', powerKw: 0.028 },
  { label: '格栅灯盘(3×18W)', value: '格栅灯盘(3×18W)', powerKw: 0.054 },
  { label: '普通筒灯/节能灯(15W)', value: '普通筒灯/节能灯(15W)', powerKw: 0.015 },
  { label: 'LED灯管(18W)', value: 'LED灯管(18W)', powerKw: 0.018 },
  { label: 'LED面板灯(36W)', value: 'LED面板灯(36W)', powerKw: 0.036 },
  { label: '金卤灯/高棚灯(250W)', value: '金卤灯/高棚灯(250W)', powerKw: 0.25 },
  { label: '金卤灯(400W)', value: '金卤灯(400W)', powerKw: 0.4 }
]

export const SPLIT_AC_PRESETS = [
  { label: '1匹挂机 (约0.8kW)', value: '1匹挂机', powerKw: 0.8 },
  { label: '1.5匹挂机 (约1.2kW)', value: '1.5匹挂机', powerKw: 1.2 },
  { label: '2匹挂/柜机 (约1.6kW)', value: '2匹挂/柜机', powerKw: 1.6 },
  { label: '3匹柜机 (约2.4kW)', value: '3匹柜机', powerKw: 2.4 },
  { label: '5匹柜机/吸顶机 (约4.0kW)', value: '5匹柜机', powerKw: 4.0 },
  { label: '10匹商用机 (约8.0kW)', value: '10匹商用机', powerKw: 8.0 }
]

export const SPARE_PARTS_BOUNDARY_OPTIONS = [
  '单件500元以下由运维方承担，以上由业主承担',
  '单件1000元以下由运维方承担，以上由业主承担',
  '单件2000元以下由运维方承担，以上由业主承担',
  '全部常规易损件由托管/运维方承担',
  '全部备品备件由业主方自行采购承担'
]

export const SPARE_PARTS_SUPPLIER_OPTIONS = [
  '托管/运维方',
  '业主单位',
  '物业服务公司',
  '双方按分界线共同承担'
]

export const SCHEDULE_WEEKEND_OPTIONS = [
  '低温防冻值班运行 (10℃)',
  '低温维持运行 (14℃)',
  '与工作日相同正常供暖',
  '周末关闭停止供暖',
  '仅部分值班楼栋供暖'
]

export const SCHEDULE_HOLIDAY_OPTIONS = [
  '寒暑假低温防冻运行 (8~10℃)',
  '寒假仅留校/值班区供暖',
  '寒假全停排空防冻',
  '与正常教学日相同'
]

export const HOSPITAL_WARD_SCHEDULE_OPTIONS = [
  '24h连续供暖',
  '白昼正常供暖+夜间适度降负荷',
  '24h恒温连续供暖'
]

export const YEAR_OPTIONS = (() => {
  const maxY = getCurrentYear() + 1
  const list = []
  for (let y = maxY; y >= 1950; y--) {
    list.push(y)
  }
  return list
})()

export const STRING_YEAR_OPTIONS = (() => {
  const maxY = getCurrentYear()
  const list = []
  for (let y = maxY; y >= 1980; y--) {
    list.push(String(y))
  }
  return list
})()

export const MONTH_OPTIONS = Array.from({ length: 12 }, (_, idx) => ({
  label: `${idx + 1} 月`,
  value: idx + 1
}))

export const calcHeatingSeasonDays = (startMmDd, endMmDd) => {
  const m1 = String(startMmDd || '').match(/^(\d{1,2})-(\d{1,2})$/)
  const m2 = String(endMmDd || '').match(/^(\d{1,2})-(\d{1,2})$/)
  if (!m1 || !m2) return null
  const sm = Number(m1[1])
  const sd = Number(m1[2])
  const em = Number(m2[1])
  const ed = Number(m2[2])
  if (sm < 1 || sm > 12 || em < 1 || em > 12) return null
  const start = new Date(2025, sm - 1, sd)
  const endYear = em < sm || (em === sm && ed < sd) ? 2026 : 2025
  const end = new Date(endYear, em - 1, ed)
  const diff = Math.round((end.getTime() - start.getTime()) / (24 * 3600 * 1000)) + 1
  return diff > 0 && diff <= 366 ? diff : null
}

export const parseTimeRangeStr = (val) => {
  const m = String(val || '').trim().match(/^(\d{1,2}:\d{2})\s*[-~至—]+\s*(\d{1,2}:\d{2})$/)
  if (!m) return null
  const pad = (t) => (t.length === 4 ? `0${t}` : t)
  return [pad(m[1]), pad(m[2])]
}

export const formatTimeRangeArr = (arr) => {
  if (!Array.isArray(arr) || arr.length !== 2 || !arr[0] || !arr[1]) return ''
  return `${arr[0]}-${arr[1]}`
}

const toPositiveNum = (v) => {
  if (v === null || v === undefined || v === '') return null
  const n = Number(v)
  return Number.isFinite(n) && n > 0 ? n : null
}

const round4 = (v) => Math.round(Number(v || 0) * 10000) / 10000

export const getPastThreeYears = (currentYear = getCurrentYear()) => [
  currentYear - 3,
  currentYear - 2,
  currentYear - 1
]

export const extractYearFeePreferAnnual = (sec, year) => {
  if (!sec || typeof sec !== 'object') return null
  const k = String(year)
  const annual = toPositiveNum(sec.annualFees?.[k])
  if (annual !== null) return annual
  const monthly = sec.monthlyFees?.[k]
  if (Array.isArray(monthly)) {
    let sum = 0
    let hasPositive = false
    for (let i = 0; i < Math.min(12, monthly.length); i++) {
      const m = toPositiveNum(monthly[i])
      if (m !== null) {
        sum += m
        hasPositive = true
      }
    }
    if (hasPositive) return round4(sum)
  }
  return null
}

const extractYearFeePreferMonthly = (sec, year) => {
  if (!sec || typeof sec !== 'object') return null
  const k = String(year)
  const monthly = sec.monthlyFees?.[k]
  if (Array.isArray(monthly)) {
    let sum = 0
    let hasPositive = false
    for (let i = 0; i < Math.min(12, monthly.length); i++) {
      const m = toPositiveNum(monthly[i])
      if (m !== null) {
        sum += m
        hasPositive = true
      }
    }
    if (hasPositive) return round4(sum)
  }
  return toPositiveNum(sec.annualFees?.[k])
}

export const computePastThreeYearFeesFromSurveyData = (surveyData, currentYear = getCurrentYear()) => {
  const data = surveyData || {}
  const elec = data.electricity || {}
  const water = data.water || {}
  const gas = data.gas || {}
  const heating = data.heating || {}
  const hasGas = gas.hasGas !== false

  const list = []
  for (const yr of getPastThreeYears(currentYear)) {
    const k = String(yr)
    const e = extractYearFeePreferAnnual(elec, yr)
    const w = extractYearFeePreferAnnual(water, yr)
    const g = hasGas ? toPositiveNum(gas.annualFees?.[k]) : null
    const h = toPositiveNum(heating.annualFees?.[k])
    const total = (e || 0) + (w || 0) + (g || 0) + (h || 0)
    if (total <= 0) continue
    list.push({
      year: yr,
      elecWan: e !== null ? round4(e) : null,
      waterWan: w !== null ? round4(w) : null,
      gasWan: g !== null ? round4(g) : null,
      heatingWan: h !== null ? round4(h) : null,
      totalWan: round4(total)
    })
  }
  return list
}

export const computeCurrentYearTotalFeeFromSurveyData = (surveyData, currentYear = getCurrentYear()) => {
  const data = surveyData || {}
  const elec = data.electricity || {}
  const water = data.water || {}
  const gas = data.gas || {}
  const heating = data.heating || {}
  const hasGas = gas.hasGas !== false
  const k = String(currentYear)

  const e = extractYearFeePreferMonthly(elec, currentYear)
  const w = extractYearFeePreferMonthly(water, currentYear)
  const g = hasGas ? toPositiveNum(gas.annualFees?.[k]) : null
  const h = toPositiveNum(heating.annualFees?.[k])
  const total = (e || 0) + (w || 0) + (g || 0) + (h || 0)
  return total > 0 ? round4(total) : null
}

export const formatYearFeeBreakdown = (item) => {
  if (!item || typeof item !== 'object') return ''
  const parts = []
  const fmt = (v) => Number(v).toLocaleString('zh-CN', { maximumFractionDigits: 2 })
  if (Number(item.elecWan) > 0) parts.push(`电 ${fmt(item.elecWan)}万`)
  if (Number(item.waterWan) > 0) parts.push(`水 ${fmt(item.waterWan)}万`)
  if (Number(item.gasWan) > 0) parts.push(`气 ${fmt(item.gasWan)}万`)
  if (Number(item.heatingWan) > 0) parts.push(`暖 ${fmt(item.heatingWan)}万`)
  return parts.join(' · ')
}
