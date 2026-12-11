/**
 * 路灯前期普查建档纯逻辑与字典工具模块（无 DOM/Vue 依赖，支持 node --test 单元测试）
 */

export const LAMP_TYPE_OPTIONS = [
  { value: 'HPS', label: '高压钠灯', color: '#f59e0b' },
  { value: 'LED', label: 'LED 灯', color: '#10b981' },
  { value: 'METAL_HALIDE', label: '金卤灯', color: '#ef4444' },
  { value: 'SOLAR', label: '太阳能灯', color: '#06b6d4' },
  { value: 'OTHER', label: '其他光源', color: '#64748b' }
]

export const FIXTURE_STYLE_OPTIONS = [
  { value: 'STANDARD_ARM', label: '常规挑臂路灯' },
  { value: 'HIGH_MAST', label: '高杆灯 (15m+)' },
  { value: 'MAGNOLIA_CHINA', label: '玉兰灯 / 中华灯' },
  { value: 'GARDEN', label: '庭院 / 景观草坪灯' },
  { value: 'TUNNEL_BRIDGE', label: '隧道 / 桥下灯' }
]

export const HEIGHT_BAND_OPTIONS = [
  { value: '<=6M', label: '≤ 6m' },
  { value: '8M', label: '8m' },
  { value: '10M', label: '10m' },
  { value: '12M', label: '12m' },
  { value: '15M+', label: '15m+ 高杆' }
]

export const LAMP_STATUS_OPTIONS = [
  { value: 'UNKNOWN', label: '白天未测', type: 'info' },
  { value: 'OK', label: '正常亮灯', type: 'success' },
  { value: 'OFF', label: '不亮(灭灯)', type: 'danger' },
  { value: 'FLICKER', label: '频闪/暗淡', type: 'warning' },
  { value: 'MISSING_HEAD', label: '缺灯头/空杆', type: 'danger' }
]

export const POLE_ISSUE_OPTIONS = [
  { value: 'TILT', label: '杆体倾斜' },
  { value: 'RUST', label: '严重锈蚀' },
  { value: 'BROKEN_ARM', label: '灯臂/灯罩破损' },
  { value: 'EXPOSED_WIRE', label: '线缆裸露隐患' }
]

export const POINT_ROLE_OPTIONS = [
  { value: 'SINGLE', label: '逐杆建档 (1杆)' },
  { value: 'TYPICAL', label: '路段代表杆 (N杆)' },
  { value: 'BOUNDARY', label: '首尾边界打卡 (不计杆数)' },
  { value: 'SPECIAL_FAULT', label: '抽样故障/异形补记' }
]

export const POWER_MODE_OPTIONS = [
  { value: 'UNKNOWN', label: '待实测' },
  { value: 'NIGHT_ONLY', label: '仅夜间通电' },
  { value: 'ALWAYS_ON', label: '24小时常火' }
]

export const SOCKET_TYPE_OPTIONS = [
  { value: 'NONE', label: '无标准接口' },
  { value: 'NEMA', label: 'NEMA 接口' },
  { value: 'ZHAGA', label: 'Zhaga 接口' },
  { value: 'UNKNOWN', label: '待确认' }
]

export const LED_DIMMING_OPTIONS = [
  { value: 'UNKNOWN', label: '未知/待拆检' },
  { value: 'DIMMABLE_0_10V', label: '可调光 (0-10V)' },
  { value: 'DIMMABLE_DALI_PWM', label: '可调光 (DALI/PWM)' },
  { value: 'NON_DIMMABLE', label: '不可调光 (仅两线)' },
  { value: 'NA', label: '非LED不适用' }
]

export const POLE_MATERIAL_OPTIONS = [
  { value: 'STEEL', label: '铁/钢杆' },
  { value: 'ALUMINUM', label: '铝杆' },
  { value: 'CONCRETE', label: '水泥杆' },
  { value: 'OTHER', label: '其他材质' }
]

export const ACCESS_DOOR_OPTIONS = [
  { value: 'GOOD', label: '完好有空间' },
  { value: 'TIGHT', label: '空间狭小' },
  { value: 'DAMAGED_SEALED', label: '破损/封死' },
  { value: 'NONE', label: '无检修门' }
]

export const TREE_OCCLUSION_OPTIONS = [
  { value: 'NONE', label: '无遮挡' },
  { value: 'MILD', label: '轻微遮挡' },
  { value: 'SEVERE', label: '严重遮挡' }
]

export const ATTACHMENT_OPTIONS = [
  { value: 'MONITOR', label: '公安/交通监控' },
  { value: 'LIGHTBOX', label: '广告灯箱' },
  { value: '5G_MICRO', label: '5G/通信微站' },
  { value: 'SIGN', label: '交通标志牌' }
]

export const PHASE_TYPE_OPTIONS = [
  { value: '3P', label: '三相四线' },
  { value: '1P', label: '单相供电' },
  { value: 'UNKNOWN', label: '待核实' }
]

export const CONTROL_MODE_OPTIONS = [
  { value: 'TIMER', label: '时控开关' },
  { value: 'LIGHT', label: '光控开关' },
  { value: 'ASTRO', label: '经纬度时控' },
  { value: 'MANUAL', label: '手动闸刀' },
  { value: 'OLD_SMART', label: '旧智能集中器' },
  { value: 'UNKNOWN', label: '未知' }
]

export const SPACE_STATUS_OPTIONS = [
  { value: 'ENOUGH', label: '空间充足' },
  { value: 'TIGHT', label: '空间紧张' },
  { value: 'NEED_EXT', label: '需外挂集中器箱' },
  { value: 'REPLACE_CAB', label: '锈蚀渗水需整换' }
]

export const CABINET_OWNERSHIP_OPTIONS = [
  { value: 'DEDICATED_BOX', label: '路灯专用控制箱' },
  { value: 'BOX_TRANSFORMER', label: '路灯专用箱变' },
  { value: 'SHARED_PUBLIC', label: '公变搭接供电' },
  { value: 'PROPERTY_SHARED', label: '借用物业/他方箱' },
  { value: 'UNKNOWN', label: '待核实' }
]

export const SCHEDULE_OPTIONS = [
  { value: 'UNKNOWN', label: '未知/待核实' },
  { value: 'ALL_NIGHT', label: '全夜全亮' },
  { value: 'HALF_NIGHT_SPLIT', label: '半夜分回路关灯' },
  { value: 'TIMED_OFF', label: '定时全关' }
]

export const MIXED_LOAD_OPTIONS = [
  { value: 'MONITOR', label: '监控摄像头' },
  { value: 'BILLBOARD', label: '广告灯箱/亮化' },
  { value: 'EV_CHARGER', label: '充电桩' },
  { value: 'TRAFFIC', label: '交通信号灯' },
  { value: 'OTHER', label: '其他非路灯负载' }
]

export const ROAD_GRADE_OPTIONS = [
  { value: 'EXPRESS', label: '快速路' },
  { value: 'MAIN', label: '主干道' },
  { value: 'SECONDARY', label: '次干道' },
  { value: 'BRANCH', label: '支路/背街小巷' },
  { value: 'PARK_WALK', label: '公园/绿道/人行道' }
]

export const LIFT_TRUCK_OPTIONS = [
  { value: 'EASY', label: '高空车正常通行' },
  { value: 'TREE_WIRE_BLOCK', label: '树冠/架空线阻挡' },
  { value: 'NARROW_NO_TRUCK', label: '路窄违停进不去(需蜘蛛车/脚手架)' },
  { value: 'NIGHT_TRAFFIC_ONLY', label: '主干道仅限夜间占道' }
]

export const LAYOUT_TYPE_OPTIONS = [
  { value: 'SINGLE_SIDE', label: '单侧布灯' },
  { value: 'DOUBLE_SYM', label: '双侧对称' },
  { value: 'DOUBLE_STAGGER', label: '双侧交错' },
  { value: 'MEDIAN', label: '中央双挑' },
  { value: 'OTHER', label: '其他布灯' }
]

export const PLANNED_STRATEGY_OPTIONS = [
  { value: 'TBD', label: '普查后再定' },
  { value: 'REPLACE_LED_SMART', label: '整灯换LED+单灯' },
  { value: 'RETROFIT_SINGLE_CTRL', label: '利旧加装单灯' },
  { value: 'CABINET_ONLY', label: '仅改集中器/配电箱' },
  { value: 'EXCLUDE_HOLD', label: '暂不改造(待拆迁/未移交)' }
]

export const AUDIT_STATUS_OPTIONS = [
  { value: 'DRAFT', label: '草稿', type: 'info' },
  { value: 'SUBMITTED', label: '待审核', type: 'warning' },
  { value: 'APPROVED', label: '已审核', type: 'success' },
  { value: 'REJECTED', label: '已驳回', type: 'danger' }
]

export const CABINET_PHOTO_TAGS = [
  { value: 'far', label: '箱体远景照' },
  { value: 'inside', label: '开门内部全貌' },
  { value: 'meter', label: '电表/表号特写' },
  { value: 'nameplate', label: '铭牌/回路标识' }
]

export const POLE_PHOTO_TAGS = [
  { value: 'pole_full', label: '灯杆全景照' },
  { value: 'head_up', label: '灯头仰拍特写' },
  { value: 'door_inside', label: '检修门接线照(选拍)' }
]

export function optionLabel(options, value, fallback = '-') {
  const found = (options || []).find((o) => o.value === value)
  return found ? found.label : (value || fallback)
}

/**
 * 杆号 / 临时编号末位数字自动 +1（保留前导零，如 RM-009 -> RM-010，CAB-099 -> CAB-100）
 */
export function incrementCodeSuffix(rawCode, fallbackPrefix = 'P-001') {
  const s = String(rawCode || '').trim()
  if (!s) return fallbackPrefix
  const m = s.match(/^(.*?)(\d+)$/)
  if (m) {
    const prefix = m[1]
    const numStr = m[2]
    const nextNum = parseInt(numStr, 10) + 1
    const padded = String(nextNum).padStart(numStr.length, '0')
    return `${prefix}${padded}`
  }
  return `${s}-2`
}

/**
 * 防白天误填：06:30~18:30 默认 UNKNOWN（白天未测），其余时段默认 OK
 */
export function defaultLampStatusForClock(now = new Date()) {
  const d = now instanceof Date ? now : new Date(now)
  const mins = d.getHours() * 60 + d.getMinutes()
  return mins >= 6 * 60 + 30 && mins <= 18 * 60 + 30 ? 'UNKNOWN' : 'OK'
}

export function resolveBallastFactor(lampType, ballastType = 'UNKNOWN') {
  const lt = String(lampType || 'OTHER').toUpperCase()
  if (lt === 'LED' || lt === 'SOLAR') return 1.0
  if (lt === 'HPS' || lt === 'METAL_HALIDE') {
    return String(ballastType || '').toUpperCase() === 'ELECTRONIC' ? 1.08 : 1.15
  }
  return 1.05
}

export function computePoleRealPowerKw(pole, ballastType = 'UNKNOWN') {
  if (!pole) return 0
  const rep = Math.max(0, Number(pole.repPoleCount ?? 1))
  const mainH = Math.max(0, Number(pole.mainHeadCount ?? 0))
  const mainW = Math.max(0, Number(pole.mainPowerW ?? 0))
  const subH = Math.max(0, Number(pole.subHeadCount ?? 0))
  const subW = Math.max(0, Number(pole.subPowerW ?? 0))
  const nomKw = (rep * (mainH * mainW + subH * subW)) / 1000
  if (String(pole.lampType || '').toUpperCase() === 'SOLAR') {
    return 0
  }
  return Math.round(nomKw * resolveBallastFactor(pole.lampType, ballastType) * 1000) / 1000
}

export function parseJsonListSafe(raw) {
  if (Array.isArray(raw)) return raw.filter((v) => v !== null && v !== undefined && String(v).trim() !== '')
  if (!raw || typeof raw !== 'string') return []
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return raw
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean)
  }
}

export function stringifyJsonList(list) {
  if (!Array.isArray(list)) return '[]'
  return JSON.stringify(list.filter((v) => v !== null && v !== undefined && String(v).trim() !== ''))
}

export function generateClientUuid() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0
    const v = c === 'x' ? r : (r & 0x3) | 0x8
    return v.toString(16)
  })
}
