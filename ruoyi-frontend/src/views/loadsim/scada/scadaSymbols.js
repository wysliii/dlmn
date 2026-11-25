/**
 * 源网荷储与综合能碳原生 SVG 组态图元库及预置模板
 * 采用 100% 原生 SVG 矢量元素设计，确保画布可直接无损导出标准 .svg 文件
 */

export const EDGE_MEDIA = [
  { value: 'ac', label: '交流电 (AC ~)', short: 'AC ~', defaultColor: '#0284c7', pillBg: '#e0f2fe', pillText: '#0369a1' },
  { value: 'dc', label: '直流电 (DC ⎓)', short: 'DC ⎓', defaultColor: '#f59e0b', pillBg: '#fef3c7', pillText: '#b45309' },
  { value: 'hot_water', label: '供热热水', short: '供热', defaultColor: '#ef4444', pillBg: '#fee2e2', pillText: '#b91c1c' },
  { value: 'cold_water', label: '冷水 / 冷却', short: '冷回', defaultColor: '#06b6d4', pillBg: '#cffafe', pillText: '#0e7490' },
  { value: 'signal', label: '控制 / 遥信', short: '信号', defaultColor: '#64748b', pillBg: '#f1f5f9', pillText: '#475569' }
]

const EDGE_MEDIA_MAP = Object.fromEntries(EDGE_MEDIA.map((m) => [m.value, m]))

export function getEdgeMediumMeta(medium) {
  return EDGE_MEDIA_MAP[medium] || EDGE_MEDIA_MAP.ac
}

export const DOOR_CAPABLE_TYPES = new Set([
  'battery_rack',
  'bess_rack_container',
  'ci_ess_cabinet',
  'liquid_bess_container',
  'ac_bess_container'
])

export function hasCabinetDoor(type) {
  return DOOR_CAPABLE_TYPES.has(type)
}

export const PRIMARY_2D_SWITCH_TYPES = new Set([
  'sym_qf',
  'sym_qs',
  'sym_ql',
  'sym_fuse_ql',
  'sym_fuse_qs',
  'sym_dropout_fuse'
])

export const PRIMARY_2D_SYMBOL_TYPES = new Set([
  'sym_qf',
  'sym_qs',
  'sym_ql',
  'sym_fuse_ql',
  'sym_fuse_qs',
  'sym_dropout_fuse',
  'sym_fuse',
  'sym_arrester',
  'sym_hv_arrester',
  'sym_reactor',
  'sym_split_reactor',
  'sym_ac_generator',
  'sym_two_winding_tx',
  'sym_line',
  'sym_other_load',
  'sym_kitchen_load'
])

export const PRIMARY_2D_BADGE_SYMBOL_TYPES = new Set([
  'sym_qf',
  'sym_qs',
  'sym_ql',
  'sym_fuse_ql',
  'sym_fuse_qs',
  'sym_dropout_fuse',
  'sym_fuse',
  'sym_arrester',
  'sym_hv_arrester',
  'sym_reactor',
  'sym_split_reactor',
  'sym_ac_generator',
  'sym_two_winding_tx'
])

export function isPrimary2DSymbol(type) {
  return PRIMARY_2D_SYMBOL_TYPES.has(type)
}

export function isPrimary2DSwitch(type) {
  return PRIMARY_2D_SWITCH_TYPES.has(type)
}

export function hasPrimarySymbolCodeBadge(type) {
  return PRIMARY_2D_BADGE_SYMBOL_TYPES.has(type)
}

/**
 * 解析一次电气符号中间文字符号框（[QF]/[QS]/[QL] 等）是否显示，默认隐藏，支持画布全局与单图元独立控制
 */
export function resolvePrimarySymbolCodeVisible(node, globalShowSymbolCode = false) {
  if (!hasPrimarySymbolCodeBadge(node?.type)) return false
  const p = node?.props
  if (typeof p?.showSymbolCode === 'boolean') return p.showSymbolCode
  return Boolean(globalShowSymbolCode)
}

export const DEFAULT_NODE_FONT_CONFIG_2D = {
  nameFontSize: 16,
  valueFontSize: 16
}

export const DEFAULT_NODE_FONT_CONFIG_3D = {
  nameFontSize: 13,
  valueFontSize: 13
}

export const DEFAULT_NODE_FONT_CONFIG = {
  nameFontSize: DEFAULT_NODE_FONT_CONFIG_2D.nameFontSize,
  valueFontSize: DEFAULT_NODE_FONT_CONFIG_2D.valueFontSize,
  nameFontSize3d: DEFAULT_NODE_FONT_CONFIG_3D.nameFontSize,
  valueFontSize3d: DEFAULT_NODE_FONT_CONFIG_3D.valueFontSize
}

export const WIDGET_FONT_BASELINES = {
  sensor_node: { name: 10, value: 13.5 },
  telemetry_panel: { name: 12, value: 12 },
  header_banner: { name: 17, value: 12.5 },
  data_card: { name: 11, value: 22 },
  gauge_meter: { name: 11.5, value: 16 },
  trend_chart: { name: 11.5, value: 12 },
  zone_platform: { name: 11.5, value: null },
  text_label: { name: 18, value: null }
}

const clampScadaFontSize = (val, fallback = 16, min = 6, max = 48) => {
  const n = Number(val)
  if (!Number.isFinite(n) || n <= 0) return fallback
  return Number(Math.max(min, Math.min(max, n)).toFixed(1))
}

export function getNodeFontBaselines(type, viewMode = '2d') {
  if (WIDGET_FONT_BASELINES[type]) return WIDGET_FONT_BASELINES[type]
  const defaults = viewMode === '3d' ? DEFAULT_NODE_FONT_CONFIG_3D : DEFAULT_NODE_FONT_CONFIG_2D
  return {
    name: defaults.nameFontSize,
    value: defaults.valueFontSize
  }
}

/**
 * 解析节点最终渲染的设备名称字号与实时数值字号（支持 2D / 3D 独立配置：单图元配置优先，其次继承画布全局默认）
 */
export function resolveNodeFontSizes(node, globalConfig = DEFAULT_NODE_FONT_CONFIG, viewMode = '2d') {
  const is3D = viewMode === '3d'
  const defaults = is3D ? DEFAULT_NODE_FONT_CONFIG_3D : DEFAULT_NODE_FONT_CONFIG_2D
  const type = node?.type || ''
  const p = node?.props || {}
  const rawGName = is3D ? globalConfig?.nameFontSize3d : globalConfig?.nameFontSize
  const rawGVal = is3D ? globalConfig?.valueFontSize3d : globalConfig?.valueFontSize
  const gName = clampScadaFontSize(rawGName, defaults.nameFontSize)
  const gVal = clampScadaFontSize(rawGVal, defaults.valueFontSize)

  if (type === 'text_label') {
    const rawTextFs = is3D ? (p.fontSize3d ?? p.nameFontSize3d) : (p.fontSize ?? p.nameFontSize)
    const fs = clampScadaFontSize(rawTextFs, 18)
    return { nameSize: fs, valueSize: fs }
  }

  const base = getNodeFontBaselines(type, viewMode)
  const isCustomBase = Boolean(WIDGET_FONT_BASELINES[type])
  const rawNodeName = is3D ? p.nameFontSize3d : p.nameFontSize
  const rawNodeVal = is3D ? p.valueFontSize3d : p.valueFontSize

  const nameSize =
    rawNodeName != null && rawNodeName !== ''
      ? clampScadaFontSize(rawNodeName, base.name)
      : isCustomBase
        ? clampScadaFontSize(base.name + (gName - defaults.nameFontSize), base.name)
        : gName

  const valFallback = base.value ?? gVal
  const valueSize =
    rawNodeVal != null && rawNodeVal !== ''
      ? clampScadaFontSize(rawNodeVal, valFallback)
      : isCustomBase && base.value != null
        ? clampScadaFontSize(base.value + (gVal - defaults.valueFontSize), base.value)
        : gVal

  return { nameSize, valueSize }
}

/**
 * 各组态设备内嵌 SVG 图元的基准 viewBox 尺寸（用于按比例反向补偿字号，使画布上的文字视觉大小严格统一）
 */
export const SYMBOL_VIEWBOX_MAP = {
  distribution_room: [200, 172],
  pv_array: [185, 158],
  wind_turbine: [170, 178],
  bess_skid: [225, 162],
  stacked_battery: [145, 184],
  ci_ess_cabinet: [155, 184],
  liquid_bess_container: [235, 160],
  ac_bess_container: [230, 160],
  bess_rack_container: [225, 160],
  battery_rack: [135, 192],
  lfp_cell: [140, 164],
  ev_charger: [185, 166],
  heat_pump: [200, 166],
  oil_transformer: [175, 168],
  rccb: [150, 175],
  vcb_breaker: [186, 184],
  hv_switchgear: [240, 168],
  smart_meter: [175, 132],
  grid_source: [175, 168],
  water_tank: [175, 168],
  water_pump: [155, 152],
  valve: [140, 120],
  building_load: [200, 168],
  onoff_valve: [145, 126],
  heat_exchanger: [185, 162],
  cooling_tower: [185, 166],
  string_inverter: [130, 150],
  smoke_detector: [140, 156],
  fire_power_monitor: [146, 188],
  fire_alarm_controller: [195, 194],
  sound_light_alarm: [130, 156],
  fire_network_switch: [196, 124],
  fire_pump: [160, 188],
  exit_sign: [196, 128],
  hydrant_button: [130, 156]
}

export function getSymbolViewBoxSize(type) {
  if (SYMBOL_VIEWBOX_MAP[type]) return SYMBOL_VIEWBOX_MAP[type]
  if (isPrimary2DSymbol(type) && type !== 'sym_line') return [136, 104]
  return null
}

export function getSymbolSvgScale(type, width, height) {
  const vb = getSymbolViewBoxSize(type)
  if (!vb) return 1
  const w = Number(width)
  const h = Number(height)
  if (!Number.isFinite(w) || !Number.isFinite(h) || w <= 0 || h <= 0) return 1
  const raw = Math.min(w / vb[0], h / vb[1])
  return Math.max(0.15, raw)
}

/**
 * 根据储能节点当前工况生成指定电池簇/Pack 及 16 串 LFP 电芯实时监测明细
 */
export function buildPackTelemetry(node, clusterIdx = 1, packIdx = 1) {
  const props = node?.props || {}
  const baseSoc = Math.max(5, Math.min(100, Number(props.soc ?? 88)))
  const seed = (clusterIdx * 13 + packIdx * 7) % 17
  const packSoc = Number(Math.max(4, Math.min(100, baseSoc + ((seed - 8) * 0.18))).toFixed(1))
  const isNodeAlarm = props.status === 'ALARM'
  const isHotPack = isNodeAlarm && clusterIdx === 1 && packIdx === 2
  const baseCellV = 3.12 + (packSoc / 100) * 0.24
  const seriesCount = node?.type === 'lfp_cell' ? 1 : 16
  const cells = []
  let sumV = 0
  let maxV = -Infinity
  let minV = Infinity
  let maxT = -Infinity
  let minT = Infinity

  for (let c = 1; c <= seriesCount; c++) {
    const cSeed = ((clusterIdx * 19 + packIdx * 11 + c * 5) % 23) - 11
    const isFaultCell = isHotPack && (c === 6 || c === 7)
    const vOffset = isFaultCell ? 0.145 : cSeed * 0.0014
    const cellV = Number(Math.max(2.65, Math.min(3.65, baseCellV + vOffset)).toFixed(3))
    const cellT = Number((26.2 + Math.abs(cSeed) * 0.18 + (isFaultCell ? 18.6 : 0)).toFixed(1))
    const cellSoc = Number(Math.max(3, Math.min(100, packSoc + cSeed * 0.12)).toFixed(1))
    const ir = Number((0.36 + ((packIdx + c) % 5) * 0.02 + (isFaultCell ? 0.45 : 0)).toFixed(2))
    sumV += cellV
    if (cellV > maxV) maxV = cellV
    if (cellV < minV) minV = cellV
    if (cellT > maxT) maxT = cellT
    if (cellT < minT) minT = cellT
    cells.push({
      idx: c,
      code: `CELL-${String(c).padStart(2, '0')}`,
      voltage: cellV,
      temp: cellT,
      soc: cellSoc,
      internalRes: ir,
      status: isFaultCell ? 'ALARM' : Math.abs(cSeed) >= 9 ? 'BALANCING' : 'NORMAL'
    })
  }

  const totalP = Math.abs(Number(props.activePower ?? 160))
  const racksCount = Math.max(1, Number(props.clusters || 1))
  const packsPerRack = Math.max(1, Number(props.modules || 8))
  const packVoltage = Number(sumV.toFixed(1))
  const packPower = node?.type === 'lfp_cell' ? totalP : totalP / (racksCount * packsPerRack)
  const packCurrent = Number(((packPower * 1000) / Math.max(1, packVoltage)).toFixed(1))
  const soh = Number((99.2 - ((clusterIdx + packIdx) % 5) * 0.15).toFixed(1))

  return {
    nodeId: node?.id,
    nodeName: node?.name || '储能系统',
    clusterIdx,
    packIdx,
    packCode: node?.type === 'lfp_cell' ? props.code || 'CELL-314Ah' : `R${clusterIdx}-PACK${String(packIdx).padStart(2, '0')}`,
    seriesConfig: node?.type === 'lfp_cell' ? '单体 314Ah LFP 电芯' : `1P${seriesCount}S · 314Ah LFP 液冷插箱`,
    soc: packSoc,
    soh,
    packVoltage,
    current: props.chargeMode === 'CHARGE' ? -packCurrent : props.chargeMode === 'STANDBY' ? 0 : packCurrent,
    maxCellV: Number(maxV.toFixed(3)),
    minCellV: Number(minV.toFixed(3)),
    deltaMv: Math.round((maxV - minV) * 1000),
    maxTemp: Number(maxT.toFixed(1)),
    minTemp: Number(minT.toFixed(1)),
    coolantIn: Number((22.4 + (clusterIdx % 3) * 0.3).toFixed(1)),
    coolantOut: Number((25.1 + (packIdx % 4) * 0.4 + (isHotPack ? 6.2 : 0)).toFixed(1)),
    status: isHotPack ? 'ALARM' : Math.round((maxV - minV) * 1000) > 18 ? 'BALANCING' : 'NORMAL',
    cells
  }
}

export function inferEdgeMedium(edge, srcNode = null, tgtNode = null) {
  if (edge?.medium && EDGE_MEDIA_MAP[edge.medium]) {
    return edge.medium
  }
  const label = String(edge?.label || '').toUpperCase()
  if (label.includes('DC') || label.includes('直流') || label.includes('汇流')) return 'dc'
  if (label.includes('AC') || label.includes('交流') || label.includes('KV') || label.includes('供电') || label.includes('并网') || label.includes('上网')) return 'ac'
  if (label.includes('回水') || label.includes('冷却') || label.includes('冷水')) return 'cold_water'
  if (label.includes('热水') || label.includes('供水') || label.includes('供暖') || label.includes('出水') || label.includes('蓄热')) return 'hot_water'
  if (label.includes('遥信') || label.includes('信号') || label.includes('通讯')) return 'signal'

  const srcT = srcNode?.type
  const tgtT = tgtNode?.type
  const involvesElectricOnly = new Set([
    'busbar',
    'busbar_v',
    'rccb',
    'vcb_breaker',
    'smart_meter',
    'oil_transformer',
    'hv_switchgear'
  ])
  const thermalTypes = new Set([
    'water_tank',
    'water_pump',
    'fire_pump',
    'heat_exchanger',
    'cooling_tower',
    'manifold',
    'valve',
    'onoff_valve'
  ])
  if (thermalTypes.has(srcT) || thermalTypes.has(tgtT)) {
    if (
      involvesElectricOnly.has(srcT) ||
      involvesElectricOnly.has(tgtT) ||
      PRIMARY_2D_SYMBOL_TYPES.has(srcT) ||
      PRIMARY_2D_SYMBOL_TYPES.has(tgtT)
    ) {
      return 'ac'
    }
    if (srcT === 'cooling_tower' || tgtT === 'cooling_tower') return 'cold_water'
    if (srcNode?.color === '#38bdf8' || tgtNode?.color === '#38bdf8') return 'cold_water'
    return 'hot_water'
  }

  const fireSignalTypes = new Set([
    'smoke_detector',
    'fire_power_monitor',
    'fire_alarm_controller',
    'sound_light_alarm',
    'fire_network_switch',
    'exit_sign',
    'hydrant_button'
  ])
  if (fireSignalTypes.has(srcT) || fireSignalTypes.has(tgtT)) {
    if (
      involvesElectricOnly.has(srcT) ||
      involvesElectricOnly.has(tgtT) ||
      PRIMARY_2D_SYMBOL_TYPES.has(srcT) ||
      PRIMARY_2D_SYMBOL_TYPES.has(tgtT)
    ) {
      return 'ac'
    }
    return 'signal'
  }

  const invTypes = new Set(['string_inverter'])
  const busIsDc = [srcNode, tgtNode].some(
    (n) => (n?.type === 'busbar' || n?.type === 'busbar_v') && `${n?.name || ''} ${n?.props?.code || ''}`.toUpperCase().includes('DC')
  )
  if (busIsDc) return 'dc'
  if (srcT === 'pv_array' && invTypes.has(tgtT)) return 'dc'
  const dcBatteryTypes = new Set([
    'stacked_battery',
    'ci_ess_cabinet',
    'liquid_bess_container',
    'ac_bess_container',
    'bess_rack_container',
    'battery_rack',
    'lfp_cell'
  ])
  if (
    (dcBatteryTypes.has(srcT) && invTypes.has(tgtT)) ||
    (dcBatteryTypes.has(tgtT) && invTypes.has(srcT)) ||
    (dcBatteryTypes.has(srcT) && dcBatteryTypes.has(tgtT))
  ) {
    return 'dc'
  }
  if (invTypes.has(tgtT) && edge?.targetPort === 'left') return 'dc'
  return 'ac'
}

export const SYMBOL_CATEGORIES = [
  {
    key: 'core_energy',
    title: '源网荷储核心图元',
    items: [
      {
        type: 'distribution_room',
        name: '配电室',
        defaultWidth: 185,
        defaultHeight: 145,
        color: '#3b82f6',
        defaultProps: {
          code: 'PDS-10kV',
          status: 'RUNNING',
          ratedPower: 2500,
          activePower: 1420,
          reactivePower: 310,
          voltage: '10kV/0.4kV',
          temperature: 24.5,
          unit: 'kW',
          badgeText: '智能配电室'
        }
      },
      {
        type: 'pv_array',
        name: '光伏发电',
        defaultWidth: 170,
        defaultHeight: 135,
        color: '#f59e0b',
        defaultProps: {
          code: 'PV-01',
          status: 'RUNNING',
          ratedPower: 800,
          activePower: 615,
          irradiance: 860,
          dailyEnergy: 3820,
          unit: 'kW',
          badgeText: '分布式光伏'
        }
      },
      {
        type: 'wind_turbine',
        name: '风力发电',
        defaultWidth: 155,
        defaultHeight: 150,
        color: '#06b6d4',
        defaultProps: {
          code: 'WT-01',
          status: 'RUNNING',
          ratedPower: 500,
          activePower: 380,
          windSpeed: 7.8,
          rpm: 18,
          unit: 'kW',
          badgeText: '风电机组'
        }
      },
      {
        type: 'bess_skid',
        name: '变流储能一体舱',
        defaultWidth: 225,
        defaultHeight: 146,
        color: '#10b981',
        defaultProps: {
          code: 'BESS-PCS-2M',
          status: 'RUNNING',
          chargeMode: 'DISCHARGE',
          ratedPower: 1000,
          capacity: 2150,
          activePower: 680,
          soc: 82,
          pcsTemp: 34.5,
          unit: 'kW',
          badgeText: 'PCS+BESS撬装一体机'
        }
      },
      {
        type: 'stacked_battery',
        name: '堆叠储能电池塔',
        defaultWidth: 145,
        defaultHeight: 172,
        color: '#10b981',
        defaultProps: {
          code: 'BATT-30K',
          status: 'RUNNING',
          chargeMode: 'DISCHARGE',
          ratedPower: 15,
          capacity: 30,
          activePower: 12.5,
          soc: 100,
          modules: 3,
          unit: 'kW',
          badgeText: '模块化叠放储能系统'
        }
      },
      {
        type: 'ci_ess_cabinet',
        name: '工商业储能一体柜',
        defaultWidth: 155,
        defaultHeight: 172,
        color: '#10b981',
        defaultProps: {
          code: 'CI-BESS-215',
          status: 'RUNNING',
          chargeMode: 'DISCHARGE',
          doorOpen: false,
          ratedPower: 100,
          capacity: 215,
          activePower: 92,
          soc: 88,
          modules: 5,
          unit: 'kW',
          badgeText: '工商业液冷一体柜'
        }
      },
      {
        type: 'liquid_bess_container',
        name: '液冷储能集装箱',
        defaultWidth: 235,
        defaultHeight: 148,
        color: '#10b981',
        defaultProps: {
          code: 'BESS-5MWh-LC',
          status: 'RUNNING',
          chargeMode: 'DISCHARGE',
          doorOpen: false,
          ratedPower: 2500,
          capacity: 5015,
          activePower: 1480,
          soc: 85,
          clusters: 6,
          modules: 8,
          unit: 'kW',
          badgeText: '5MWh全液冷集装箱'
        }
      },
      {
        type: 'ac_bess_container',
        name: '空调型储能集装箱',
        defaultWidth: 230,
        defaultHeight: 148,
        color: '#10b981',
        defaultProps: {
          code: 'BESS-3MWh-AC',
          status: 'RUNNING',
          chargeMode: 'DISCHARGE',
          doorOpen: false,
          ratedPower: 1500,
          capacity: 3350,
          activePower: 1180,
          soc: 79,
          clusters: 4,
          modules: 8,
          unit: 'kW',
          badgeText: '门挂空调储能舱'
        }
      },
      {
        type: 'bess_rack_container',
        name: '储能电池簇方舱',
        defaultWidth: 225,
        defaultHeight: 148,
        color: '#10b981',
        defaultProps: {
          code: 'BESS-6RACK',
          status: 'RUNNING',
          chargeMode: 'DISCHARGE',
          doorOpen: true,
          ratedPower: 1800,
          capacity: 3720,
          activePower: 1360,
          soc: 84,
          clusters: 6,
          modules: 8,
          unit: 'kW',
          badgeText: '开放多簇电池方舱'
        }
      },
      {
        type: 'battery_rack',
        name: '液冷储能电池簇',
        defaultWidth: 135,
        defaultHeight: 180,
        color: '#0ea5e9',
        defaultProps: {
          code: 'RACK-1500V',
          status: 'RUNNING',
          chargeMode: 'DISCHARGE',
          doorOpen: true,
          voltage: '1331.2V',
          ratedPower: 210,
          capacity: 418,
          activePower: 175,
          soc: 91,
          modules: 8,
          unit: 'kW',
          badgeText: '8层液冷高压电池簇'
        }
      },
      {
        type: 'lfp_cell',
        name: 'LFP储能电芯',
        defaultWidth: 140,
        defaultHeight: 152,
        color: '#3b82f6',
        defaultProps: {
          code: 'CELL-314Ah',
          status: 'RUNNING',
          chargeMode: 'DISCHARGE',
          voltage: '3.28V',
          capacity: 1.0,
          activePower: 0.9,
          soc: 95,
          unit: 'kW',
          badgeText: '314Ah磷酸铁锂电芯'
        }
      },
      {
        type: 'ev_charger',
        name: '直流充电桩',
        defaultWidth: 170,
        defaultHeight: 142,
        color: '#8b5cf6',
        defaultProps: {
          code: 'EV-01',
          status: 'RUNNING',
          ratedPower: 240,
          activePower: 180,
          activeGuns: 2,
          totalGuns: 2,
          unit: 'kW',
          badgeText: '双枪直流充电桩'
        }
      },
      {
        type: 'heat_pump',
        name: '热泵机组',
        defaultWidth: 185,
        defaultHeight: 142,
        color: '#ef4444',
        defaultProps: {
          code: 'HP-01',
          status: 'RUNNING',
          mode: 'HEATING', // HEATING | COOLING
          ratedPower: 350,
          activePower: 215,
          cop: 3.85,
          supplyTemp: 48.5,
          returnTemp: 41.2,
          unit: 'kW',
          badgeText: '空气源热泵'
        }
      }
    ]
  },
  {
    key: 'power_symbols_2d',
    title: '2D 一次设备电气符号',
    items: [
      {
        type: 'sym_qf',
        name: '断路器',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'QF-01',
          symbolCode: 'QF',
          status: 'STOPPED', // STOPPED=分闸(标准符号态), RUNNING=合闸导通, ALARM=故障跳闸
          orientation: 'vertical',
          showLabel: true,
          voltage: '10kV',
          ratedCurrent: 1250,
          current: 0,
          unit: 'A'
        }
      },
      {
        type: 'sym_qs',
        name: '隔离开关',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'QS-01',
          symbolCode: 'QS',
          status: 'STOPPED',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10kV',
          ratedCurrent: 630,
          current: 0,
          unit: 'A'
        }
      },
      {
        type: 'sym_ql',
        name: '负荷开关',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'QL-01',
          symbolCode: 'QL',
          status: 'STOPPED',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10kV',
          ratedCurrent: 630,
          current: 0,
          unit: 'A'
        }
      },
      {
        type: 'sym_fuse_ql',
        name: '熔断器式负荷开关',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'Q-01',
          symbolCode: 'Q',
          status: 'STOPPED',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10kV',
          ratedCurrent: 125,
          current: 0,
          unit: 'A'
        }
      },
      {
        type: 'sym_fuse_qs',
        name: '熔断器式隔离开关',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'Q-02',
          symbolCode: 'Q',
          status: 'STOPPED',
          orientation: 'vertical',
          showLabel: true,
          voltage: '0.4kV',
          ratedCurrent: 250,
          current: 0,
          unit: 'A'
        }
      },
      {
        type: 'sym_dropout_fuse',
        name: '跌落式熔断器',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'FU-01',
          symbolCode: 'FU',
          status: 'STOPPED',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10kV',
          ratedCurrent: 100,
          current: 0,
          unit: 'A'
        }
      },
      {
        type: 'sym_fuse',
        name: '熔断器',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'FU-02',
          symbolCode: 'FU',
          status: 'RUNNING',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10kV',
          ratedCurrent: 100,
          current: 68.5,
          unit: 'A'
        }
      },
      {
        type: 'sym_arrester',
        name: '低压避雷器',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'F-01',
          symbolCode: 'F',
          status: 'RUNNING',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10kV',
          leakageCurrent: 0.35,
          unit: 'mA'
        }
      },
      {
        type: 'sym_hv_arrester',
        name: '高压避雷器',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'F-02',
          symbolCode: 'L',
          status: 'RUNNING',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10kV',
          leakageCurrent: 0.25,
          unit: 'mA'
        }
      },
      {
        type: 'sym_reactor',
        name: '电抗器',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'L-01',
          symbolCode: 'L',
          status: 'RUNNING',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10kV',
          reactancePct: 6.0,
          current: 315.0,
          unit: 'A'
        }
      },
      {
        type: 'sym_split_reactor',
        name: '分裂电抗器',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'L-02',
          symbolCode: 'L',
          status: 'RUNNING',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10kV',
          reactancePct: 8.0,
          current: 420.0,
          unit: 'A'
        }
      },
      {
        type: 'sym_ac_generator',
        name: '交流发电机',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'G-01',
          symbolCode: 'G',
          status: 'RUNNING',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10.5kV',
          ratedPower: 1500,
          activePower: 1120,
          frequency: 50.0,
          unit: 'kW'
        }
      },
      {
        type: 'sym_two_winding_tx',
        name: '双绕组变压器',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'T-01',
          symbolCode: 'T',
          status: 'RUNNING',
          orientation: 'vertical',
          showLabel: true,
          voltage: '10/0.4kV',
          ratedPower: 1250,
          activePower: 820,
          loadRate: 65.6,
          unit: 'kVA'
        }
      },
      {
        type: 'sym_line',
        name: '直线',
        defaultWidth: 140,
        defaultHeight: 40,
        color: '#334155',
        defaultProps: {
          code: '',
          symbolCode: '',
          status: 'RUNNING',
          orientation: 'horizontal',
          showLabel: false,
          lineWidth: 3.2,
          dashStyle: 'solid',
          length3d: 5.88,
          width3d: 0.05,
          height3d: 0.03,
          elevation3d: 0.55
        }
      },
      {
        type: 'sym_other_load',
        name: '其它负荷',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'LOAD-01',
          symbolCode: '',
          status: 'RUNNING',
          orientation: 'vertical',
          showLabel: true,
          voltage: '380V'
        }
      },
      {
        type: 'sym_kitchen_load',
        name: '办公楼厨房用电',
        defaultWidth: 136,
        defaultHeight: 104,
        color: '#334155',
        defaultProps: {
          code: 'KIT-01',
          symbolCode: '',
          status: 'RUNNING',
          orientation: 'vertical',
          showLabel: true,
          voltage: '380V',
          activePower: 120,
          unit: 'kW'
        }
      }
    ]
  },
  {
    key: 'power_primary',
    title: '电力一次与配网图元',
    items: [
      {
        type: 'oil_transformer',
        name: '油浸式变压器',
        defaultWidth: 165,
        defaultHeight: 148,
        color: '#0284c7',
        defaultProps: {
          code: 'S13-1600',
          status: 'RUNNING',
          ratedPower: 1600,
          activePower: 1040,
          loadRate: 65,
          oilTemp: 56.2,
          voltage: '10/0.4kV',
          unit: 'kVA',
          badgeText: '油浸式电力变压器'
        }
      },
      {
        type: 'rccb',
        name: '4P漏电断路器',
        defaultWidth: 136,
        defaultHeight: 148,
        color: '#10b981',
        defaultProps: {
          code: 'RCCB-4P',
          status: 'RUNNING', // RUNNING=合闸导通, STOPPED=分闸断开, ALARM=漏电脱扣
          ratedCurrent: 63,
          current: 38.5,
          residualCurrent: 2.4,
          tripThreshold: 30,
          unit: 'mA'
        }
      },
      {
        type: 'vcb_breaker',
        name: '高压真空断路器',
        defaultWidth: 168,
        defaultHeight: 156,
        color: '#ef4444',
        defaultProps: {
          code: 'VS1-10kV',
          status: 'RUNNING', // RUNNING=合闸运行, STOPPED=分闸断开, ALARM=故障跳闸
          voltage: '10kV',
          ratedCurrent: 1250,
          current: 420.5,
          springCharged: true,
          truckPosition: 'WORK', // WORK=工作位置 | TEST=试验位置
          operations: 128,
          unit: 'A'
        }
      },
      {
        type: 'hv_switchgear',
        name: '10kV成套开关柜',
        defaultWidth: 240,
        defaultHeight: 154,
        color: '#2563eb',
        defaultProps: {
          code: 'KYN28-5G',
          status: 'RUNNING',
          voltage: '10kV',
          current: 840.5,
          activePower: 1420,
          cabinets: 5,
          unit: 'kW'
        }
      },
      {
        type: 'busbar',
        name: '水平母线排',
        defaultWidth: 260,
        defaultHeight: 34,
        color: '#eab308',
        defaultProps: {
          code: 'WB-0.4kV',
          status: 'RUNNING',
          voltage: '0.4kV',
          frequency: 50.0,
          unit: 'kV'
        }
      },
      {
        type: 'busbar_v',
        name: '竖向主母线',
        defaultWidth: 40,
        defaultHeight: 360,
        color: '#22c55e',
        defaultProps: {
          code: 'BUS-380V',
          status: 'RUNNING',
          voltage: '380V / 50Hz',
          unit: 'V'
        }
      },
      {
        type: 'smart_meter',
        name: '智能电表',
        defaultWidth: 125,
        defaultHeight: 84,
        color: '#0ea5e9',
        defaultProps: {
          code: 'PM-01',
          status: 'RUNNING',
          activePower: 540.5,
          reactivePower: 112.0,
          powerFactor: 0.98,
          voltage: '0.40kV',
          unit: 'kW',
          badgeText: '双向智能关口表'
        }
      },
      {
        type: 'grid_source',
        name: '外部电网电源',
        defaultWidth: 160,
        defaultHeight: 138,
        color: '#2563eb',
        defaultProps: {
          code: 'GRID-10kV',
          status: 'RUNNING',
          activePower: 685,
          voltage: '10.2kV',
          frequency: 50.0,
          unit: 'kW',
          badgeText: '10kV 市电进线'
        }
      },
      {
        type: 'string_inverter',
        name: '组串式逆变器',
        defaultWidth: 148,
        defaultHeight: 164,
        color: '#0ea5e9',
        defaultProps: {
          code: 'INV-100K',
          status: 'RUNNING',
          dcPower: 98.4,
          activePower: 96.8,
          efficiency: 98.6,
          dailyEnergy: 482.5,
          unit: 'kW'
        }
      }
    ]
  },
  {
    key: 'hvac_load',
    title: '暖通水力与园区负荷',
    items: [
      {
        type: 'onoff_valve',
        name: '热泵开关阀',
        defaultWidth: 120,
        defaultHeight: 105,
        color: '#22c55e',
        defaultProps: {
          code: 'KV-01',
          status: 'RUNNING', // RUNNING=开启, STOPPED=关闭
          unit: '',
          badgeText: '电动二通开关阀'
        }
      },
      {
        type: 'manifold',
        name: '分/集水器',
        defaultWidth: 280,
        defaultHeight: 74,
        color: '#fb7185',
        defaultProps: {
          code: 'HDR-01',
          status: 'RUNNING',
          temperature: 48.2,
          pressure: 0.45,
          branches: 3,
          unit: '℃',
          badgeText: '不锈钢分集水器'
        }
      },
      {
        type: 'heat_exchanger',
        name: '板式换热器',
        defaultWidth: 175,
        defaultHeight: 138,
        color: '#f97316',
        defaultProps: {
          code: 'HE-01',
          status: 'RUNNING',
          ratedPower: 800,
          activePower: 620,
          primaryTemp: 52.0,
          secondaryTemp: 46.5,
          flowRate: 95.0,
          unit: 'kW',
          badgeText: '板式换热机组'
        }
      },
      {
        type: 'cooling_tower',
        name: '闭式冷却塔',
        defaultWidth: 175,
        defaultHeight: 142,
        color: '#06b6d4',
        defaultProps: {
          code: 'CT-01',
          status: 'RUNNING',
          ratedPower: 18.5,
          activePower: 15.0,
          inletTemp: 34.5,
          outletTemp: 29.5,
          wetBulbTemp: 26.2,
          flowRate: 120.0,
          unit: 'kW',
          badgeText: '复合流闭式冷却塔'
        }
      },
      {
        type: 'water_tank',
        name: '蓄能水箱',
        defaultWidth: 155,
        defaultHeight: 138,
        color: '#0284c7',
        defaultProps: {
          code: 'TK-01',
          status: 'RUNNING',
          level: 78,
          temperature: 46.8,
          volume: 120,
          unit: '%',
          badgeText: '不锈钢蓄能水箱'
        }
      },
      {
        type: 'water_pump',
        name: '循环水泵',
        defaultWidth: 135,
        defaultHeight: 120,
        color: '#14b8a6',
        defaultProps: {
          code: 'P-01',
          status: 'RUNNING',
          ratedPower: 30.0,
          activePower: 22.5,
          flowRate: 68.0,
          head: 32.0,
          pressure: 0.42,
          unit: 'kW',
          badgeText: '卧式离心循环泵'
        }
      },
      {
        type: 'valve',
        name: '电动调节阀',
        defaultWidth: 118,
        defaultHeight: 102,
        color: '#22c55e',
        defaultProps: {
          code: 'YV-01',
          status: 'RUNNING',
          opening: 85,
          flowRate: 78.0,
          unit: '%',
          badgeText: '比例电动调节阀'
        }
      },
      {
        type: 'sensor_node',
        name: '温压流量测点',
        defaultWidth: 138,
        defaultHeight: 50,
        color: '#0284c7',
        defaultProps: {
          code: 'TT-01',
          status: 'RUNNING',
          activePower: 48.6,
          unit: '℃',
          badgeText: '工业传感测点'
        }
      },
      {
        type: 'building_load',
        name: '园区建筑负荷',
        defaultWidth: 185,
        defaultHeight: 145,
        color: '#6366f1',
        defaultProps: {
          code: 'LOAD-A',
          status: 'RUNNING',
          ratedPower: 1200,
          activePower: 760,
          thermalPower: 310,
          indoorTemp: 22.5,
          unit: 'kW',
          badgeText: '园区建筑综合负荷'
        }
      }
    ]
  },
  {
    key: 'fire_safety',
    title: '消防与应急联动设备',
    items: [
      {
        type: 'smoke_detector',
        name: '防爆感烟探测器',
        defaultWidth: 124,
        defaultHeight: 136,
        color: '#0ea5e9',
        defaultProps: {
          code: 'SD-01',
          status: 'RUNNING',
          smokeDensity: 0.02,
          temperature: 24.5,
          unit: '%obs/m',
          badgeText: 'Ex防爆感烟探头'
        }
      },
      {
        type: 'fire_power_monitor',
        name: '消防电源监控器',
        defaultWidth: 146,
        defaultHeight: 186,
        color: '#0284c7',
        defaultProps: {
          code: 'FPM-01',
          status: 'RUNNING',
          activePower: 26.8,
          voltage: 'AC 380/220V',
          current: 42.5,
          unit: 'kW',
          badgeText: '消防设备电源状态监控器'
        }
      },
      {
        type: 'fire_alarm_controller',
        name: '火灾报警控制柜',
        defaultWidth: 195,
        defaultHeight: 192,
        color: '#e11d48',
        defaultProps: {
          code: 'FAC-01',
          status: 'RUNNING',
          activeLoops: 8,
          onlinePoints: 1248,
          faultPoints: 0,
          unit: '点',
          badgeText: '琴台式消防联动控制器'
        }
      },
      {
        type: 'sound_light_alarm',
        name: '消防声光警报器',
        defaultWidth: 124,
        defaultHeight: 146,
        color: '#dc2626',
        defaultProps: {
          code: 'SLA-01',
          status: 'RUNNING',
          soundDb: 96,
          unit: 'dB',
          badgeText: '壁挂式火灾声光警报器'
        }
      },
      {
        type: 'fire_network_switch',
        name: '消防网络交换机',
        defaultWidth: 196,
        defaultHeight: 106,
        color: '#0284c7',
        defaultProps: {
          code: 'SW-01',
          status: 'RUNNING',
          portCount: 16,
          activePorts: 14,
          throughput: 860,
          unit: 'Mbps',
          badgeText: '16口消防应急通讯交换机'
        }
      },
      {
        type: 'fire_pump',
        name: '立式消防水泵',
        defaultWidth: 160,
        defaultHeight: 186,
        color: '#dc2626',
        defaultProps: {
          code: 'FP-01',
          status: 'RUNNING',
          ratedPower: 55.0,
          activePower: 45.2,
          flowRate: 108.0,
          pressure: 0.85,
          unit: 'kW',
          badgeText: '立式离心消防主泵'
        }
      },
      {
        type: 'exit_sign',
        name: '安全出口指示灯',
        defaultWidth: 196,
        defaultHeight: 116,
        color: '#16a34a',
        defaultProps: {
          code: 'EX-01',
          status: 'RUNNING',
          batteryPct: 100,
          voltage: 'DC 36V',
          unit: '%',
          badgeText: '安全出口应急疏散灯'
        }
      },
      {
        type: 'hydrant_button',
        name: '消火栓按钮',
        defaultWidth: 124,
        defaultHeight: 146,
        color: '#dc2626',
        defaultProps: {
          code: 'HB-01',
          status: 'RUNNING',
          pressure: 0.62,
          unit: 'MPa',
          badgeText: '消火栓手动启泵按钮'
        }
      }
    ]
  },
  {
    key: 'widgets',
    title: '看板指标与基础图形',
    items: [
      {
        type: 'data_card',
        name: '数据指标卡',
        defaultWidth: 165,
        defaultHeight: 76,
        color: '#0284c7',
        defaultProps: {
          code: 'KPI-01',
          status: 'RUNNING',
          activePower: 96.4,
          unit: '%',
          subtitle: '清洁能源消纳率'
        }
      },
      {
        type: 'text_label',
        name: '组态文本标签',
        defaultWidth: 180,
        defaultHeight: 42,
        color: '#1e293b',
        defaultProps: {
          code: 'TXT',
          status: 'RUNNING',
          fontSize: 16,
          subtitle: '源网荷储微网实时监控'
        }
      },
      {
        type: 'zone_platform',
        name: '2.5D 分区底座',
        defaultWidth: 380,
        defaultHeight: 200,
        color: '#0284c7',
        defaultProps: {
          code: 'ZONE',
          status: 'RUNNING'
        }
      },
      {
        type: 'telemetry_panel',
        name: '多行遥测面板',
        defaultWidth: 200,
        defaultHeight: 135,
        color: '#0284c7',
        defaultProps: {
          code: 'PANEL-01',
          status: 'RUNNING',
          rows: [
            { label: '当前状态', value: '正常运行', color: '#16a34a' },
            { label: '实时功率', value: '386.4 kW', color: '#0284c7' },
            { label: '功率因数', value: '0.998', color: '#d97706' },
            { label: '累计电量', value: '1,842 kWh', color: '#334155' }
          ]
        }
      },
      {
        type: 'header_banner',
        name: '全局监控汇总栏',
        defaultWidth: 1200,
        defaultHeight: 56,
        color: '#0284c7',
        defaultProps: {
          code: 'BANNER',
          status: 'RUNNING',
          showTitle: true,
          items: [
            { label: '运行模式', value: '自发自用·余电上网', color: '#16a34a' },
            { label: '辐照/温', value: '865 W/m² | 42℃', color: '#d97706' },
            { label: '发电功率', value: '386.4 kW', color: '#16a34a' },
            { label: '系统 PR', value: '84.6 %', color: '#0284c7' }
          ]
        }
      },
      {
        type: 'gauge_meter',
        name: '圆形表盘仪',
        defaultWidth: 160,
        defaultHeight: 160,
        color: '#0284c7',
        defaultProps: {
          code: 'GAUGE',
          status: 'RUNNING',
          showTitle: true,
          value: 72.5,
          minValue: 0,
          maxValue: 100,
          unit: '%',
          alarmHigh: 85,
          alarmLow: 15,
          bindMetric: 'loadRate'
        }
      },
      {
        type: 'trend_chart',
        name: '实时趋势曲线',
        defaultWidth: 320,
        defaultHeight: 160,
        color: '#0891b2',
        defaultProps: {
          code: 'TREND',
          status: 'RUNNING',
          showTitle: true,
          value: 268.4,
          minValue: 0,
          maxValue: 400,
          unit: 'kW',
          alarmHigh: 350,
          alarmLow: 20,
          history: [142, 168, 195, 224, 248, 236, 261, 289, 275, 298, 284, 268.4]
        }
      }
    ]
  }
]

export function resolveSymLinePortRatio(node, portId) {
  const isVert = node?.props?.orientation === 'vertical'
  if (portId === 'center') return { rx: 0.5, ry: 0.5 }
  if (portId === 'top' || portId === 'left') {
    return isVert ? { rx: 0.5, ry: 0 } : { rx: 0, ry: 0.5 }
  }
  if (portId === 'bottom' || portId === 'right') {
    return isVert ? { rx: 0.5, ry: 1 } : { rx: 1, ry: 0.5 }
  }
  if (typeof portId === 'string' && portId.startsWith('at-')) {
    const t = Math.max(0, Math.min(1, Number(portId.slice(3)) / 10000))
    return Number.isFinite(t) ? (isVert ? { rx: 0.5, ry: t } : { rx: t, ry: 0.5 }) : { rx: 0.5, ry: 0.5 }
  }
  return { rx: 0.5, ry: 0.5 }
}

const BUSBAR_LEGACY_TOP_PORTS = [
  { id: 'top-1', rx: 0.15, ry: 0 },
  { id: 'top-2', rx: 0.38, ry: 0 },
  { id: 'top-3', rx: 0.62, ry: 0 },
  { id: 'top-4', rx: 0.85, ry: 0 }
]

const BUSBAR_LEGACY_BOTTOM_PORTS = [
  { id: 'bottom-1', rx: 0.12, ry: 1 },
  { id: 'bottom-2', rx: 0.3, ry: 1 },
  { id: 'bottom-3', rx: 0.5, ry: 1 },
  { id: 'bottom-4', rx: 0.7, ry: 1 },
  { id: 'bottom-5', rx: 0.88, ry: 1 }
]

function buildDenseBusbarRowPorts(prefix, ry, legacyPorts, spanW) {
  const minGap = Math.max(0.025, 16 / Math.max(80, spanW))
  const slots = Math.max(10, Math.min(36, Math.round(spanW / 24)))
  const list = legacyPorts.map((p) => ({ ...p }))
  for (let i = 1; i < slots; i++) {
    const rx = Number((i / slots).toFixed(4))
    if (rx < 0.04 || rx > 0.96) continue
    if (list.some((p) => Math.abs(p.rx - rx) < minGap)) continue
    list.push({ id: `${prefix}-at-${Math.round(rx * 10000)}`, rx, ry })
  }
  return list.sort((a, b) => a.rx - b.rx)
}

export function resolveBusbarEdgePortRatio(portId) {
  if (typeof portId !== 'string') return null
  if (portId.startsWith('top-at-')) {
    const rx = Math.max(0, Math.min(1, Number(portId.slice(7)) / 10000))
    return Number.isFinite(rx) ? { rx, ry: 0 } : null
  }
  if (portId.startsWith('bottom-at-')) {
    const rx = Math.max(0, Math.min(1, Number(portId.slice(10)) / 10000))
    return Number.isFinite(rx) ? { rx, ry: 1 } : null
  }
  return null
}

/**
 * 获取每个图元的四向连接锚点（相对节点宽高比例 0~1）
 */
export function getNodePorts(node) {
  if (node.type === 'busbar') {
    const spanW = Number(node?.width) || 260
    return [
      ...buildDenseBusbarRowPorts('top', 0, BUSBAR_LEGACY_TOP_PORTS, spanW),
      ...buildDenseBusbarRowPorts('bottom', 1, BUSBAR_LEGACY_BOTTOM_PORTS, spanW),
      { id: 'left', rx: 0, ry: 0.5 },
      { id: 'right', rx: 1, ry: 0.5 }
    ]
  }
  if (node.type === 'busbar_v') {
    return [
      { id: 'left-1', rx: 0, ry: 0.22 },
      { id: 'left-2', rx: 0, ry: 0.5 },
      { id: 'left-3', rx: 0, ry: 0.78 },
      { id: 'right-1', rx: 1, ry: 0.22 },
      { id: 'right-2', rx: 1, ry: 0.5 },
      { id: 'right-3', rx: 1, ry: 0.78 },
      { id: 'top', rx: 0.5, ry: 0 },
      { id: 'bottom', rx: 0.5, ry: 1 }
    ]
  }
  if (node.type === 'manifold') {
    return [
      { id: 'top-1', rx: 0.2, ry: 0 },
      { id: 'top-2', rx: 0.5, ry: 0 },
      { id: 'top-3', rx: 0.8, ry: 0 },
      { id: 'bottom-1', rx: 0.2, ry: 1 },
      { id: 'bottom-2', rx: 0.5, ry: 1 },
      { id: 'bottom-3', rx: 0.8, ry: 1 },
      { id: 'left', rx: 0, ry: 0.5 },
      { id: 'right', rx: 1, ry: 0.5 }
    ]
  }
  if (node.type === 'sym_line') {
    const isVert = node.props?.orientation === 'vertical'
    const spanPx = isVert ? Number(node.height) || 40 : Number(node.width) || 140
    const halfSegs = Math.max(2, Math.min(40, Math.round(spanPx / 32)))
    const segs = halfSegs * 2
    const ports = []
    for (let i = 0; i <= segs; i++) {
      const t = i / segs
      const id =
        i === 0
          ? isVert
            ? 'top'
            : 'left'
          : i === segs
            ? isVert
              ? 'bottom'
              : 'right'
            : i === halfSegs
              ? 'center'
              : `at-${Math.round(t * 10000)}`
      ports.push(isVert ? { id, rx: 0.5, ry: t } : { id, rx: t, ry: 0.5 })
    }
    return ports
  }
  if (node.type === 'sym_split_reactor') {
    if (node.props?.orientation === 'horizontal') {
      return [
        { id: 'left', rx: 0, ry: 0.5 },
        { id: 'right-1', rx: 1, ry: 0.11 },
        { id: 'right-2', rx: 1, ry: 0.89 },
        { id: 'top', rx: 0.5, ry: 0 },
        { id: 'bottom', rx: 0.5, ry: 1 }
      ]
    }
    return [
      { id: 'top', rx: 0.5, ry: 0 },
      { id: 'bottom-1', rx: 0.2, ry: 1 },
      { id: 'bottom-2', rx: 0.8, ry: 1 },
      { id: 'left', rx: 0, ry: 0.5 },
      { id: 'right', rx: 1, ry: 0.5 }
    ]
  }
  return [
    { id: 'top', rx: 0.5, ry: 0 },
    { id: 'right', rx: 1, ry: 0.5 },
    { id: 'bottom', rx: 0.5, ry: 1 },
    { id: 'left', rx: 0, ry: 0.5 }
  ]
}

/**
 * 预置示范组态模板（支持一键加载与自由修改）
 */
export const PRESET_TEMPLATES = [
  {
    "id": "factory_primary_power",
    "name": "工厂一次配电",
    "description": "工厂一次配电系统监控组态图",
    "canvas": {
      "title": "工厂一次配电",
      "width": 1680,
      "height": 1180,
      "theme": "dark",
      "bgPreset": "dark_blueprint",
      "bgColor": "#071526",
      "bgImage": "data:image/jpeg;base64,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",
      "bgImageOpacity": 0.1,
      "bgImageFit": "fill",
      "showGrid": false,
      "gridSize": 20,
      "fontDefaultVersion": 3,
      "nameFontSize": 16,
      "valueFontSize": 16,
      "nameFontSize3d": 13,
      "valueFontSize3d": 13
    },
    "nodes": [
      {
        "id": "node_1795143867204_89",
        "type": "busbar",
        "name": "",
        "x": 141,
        "y": 213,
        "width": 505,
        "height": 26,
        "rotation": 0,
        "color": "#3b82f6",
        "props": {
          "code": "WB-0.4kV",
          "status": "RUNNING",
          "voltage": "10kV",
          "frequency": 50,
          "unit": "kV",
          "nameFontSize": 24,
          "valueFontSize": 24,
          "current": 0,
          "nameOffsetX": -288,
          "nameOffsetY": 37,
          "valueOffsetX": -292,
          "valueOffsetY": 31
        }
      },
      {
        "id": "node_1795143883276_172",
        "type": "grid_source",
        "name": "外部电网电源",
        "x": 652,
        "y": 56,
        "width": 123,
        "height": 135,
        "rotation": 0,
        "color": "#2563eb",
        "props": {
          "code": "GRID-10kV",
          "status": "RUNNING",
          "activePower": 0,
          "voltage": "10.2kV",
          "frequency": 50,
          "unit": "kW",
          "badgeText": "10kV 市电进线"
        }
      },
      {
        "id": "node_1795143911486_650",
        "type": "sym_qf",
        "name": "断路器",
        "x": 325,
        "y": 261,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QF-01",
          "symbolCode": "QF",
          "status": "RUNNING",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 1250,
          "current": 41.3,
          "unit": "A"
        }
      },
      {
        "id": "node_1795143913810_308",
        "type": "sym_qf",
        "name": "断路器",
        "x": 1122,
        "y": 261,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QF-01",
          "symbolCode": "QF",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 1250,
          "current": 41.3,
          "unit": "A"
        }
      },
      {
        "id": "node_1795143924304_613",
        "type": "sym_two_winding_tx",
        "name": "",
        "x": 325,
        "y": 371,
        "width": 136,
        "height": 164,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "T-01",
          "symbolCode": "T",
          "status": "RUNNING",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10/0.4kV",
          "ratedPower": 1250,
          "activePower": 400,
          "loadRate": 32,
          "unit": "kVA",
          "nameFontSize": 18,
          "valueFontSize": 18
        }
      },
      {
        "id": "node_1795143927147_360",
        "type": "sym_two_winding_tx",
        "name": "",
        "x": 1122,
        "y": 366,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "T-01",
          "symbolCode": "T",
          "status": "RUNNING",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10/0.4kV",
          "ratedPower": 1250,
          "activePower": 400,
          "loadRate": 32,
          "unit": "kVA"
        }
      },
      {
        "id": "node_1795144246808_730",
        "type": "sym_two_winding_tx",
        "name": "",
        "x": 800,
        "y": 366,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "T-01",
          "symbolCode": "T",
          "status": "RUNNING",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10/0.4kV",
          "ratedPower": 1250,
          "activePower": 400,
          "loadRate": 32,
          "unit": "kVA"
        }
      },
      {
        "id": "node_1795144271336_14",
        "type": "distribution_room",
        "name": "设备用房楼空调泵房",
        "x": 240,
        "y": 688,
        "width": 143,
        "height": 120,
        "rotation": 0,
        "color": "#3b82f6",
        "props": {
          "code": "PDS-10kV",
          "status": "RUNNING",
          "ratedPower": 2500,
          "activePower": 0,
          "reactivePower": 310,
          "voltage": "10kV/0.4kV",
          "temperature": 24.5,
          "unit": "kW",
          "badgeText": "智能配电室"
        }
      },
      {
        "id": "node_1795144344124_82",
        "type": "building_load",
        "name": "办公楼",
        "x": 380,
        "y": 687,
        "width": 157,
        "height": 120,
        "rotation": 0,
        "color": "#6366f1",
        "props": {
          "code": "LOAD-A",
          "status": "RUNNING",
          "ratedPower": 1200,
          "activePower": 0,
          "thermalPower": 310,
          "indoorTemp": 22.5,
          "unit": "kW",
          "badgeText": "园区建筑综合负荷"
        }
      },
      {
        "id": "node_1795144384864_517",
        "type": "sym_ql",
        "name": "",
        "x": 246,
        "y": 578,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144465955_985",
        "type": "sym_ql",
        "name": "",
        "x": 390,
        "y": 578,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144490956_156",
        "type": "sym_ql",
        "name": "",
        "x": 1018,
        "y": 587,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144497520_248",
        "type": "sym_ql",
        "name": "",
        "x": 1140,
        "y": 588,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144509696_5",
        "type": "ci_ess_cabinet",
        "name": "工商业储能一体柜",
        "x": 1033,
        "y": 675,
        "width": 106,
        "height": 145,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "CI-BESS-215",
          "status": "RUNNING",
          "chargeMode": "DISCHARGE",
          "doorOpen": false,
          "ratedPower": 100,
          "capacity": 215,
          "activePower": 0,
          "soc": 88,
          "modules": 5,
          "unit": "kW",
          "badgeText": "工商业液冷一体柜"
        }
      },
      {
        "id": "node_1795144511610_922",
        "type": "ci_ess_cabinet",
        "name": "工商业储能一体柜",
        "x": 1148,
        "y": 682,
        "width": 108,
        "height": 133,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "CI-BESS-215",
          "status": "RUNNING",
          "chargeMode": "DISCHARGE",
          "doorOpen": false,
          "ratedPower": 100,
          "capacity": 215,
          "activePower": 0,
          "soc": 88,
          "modules": 5,
          "unit": "kW",
          "badgeText": "工商业液冷一体柜"
        }
      },
      {
        "id": "node_1795144526881_937",
        "type": "bess_rack_container",
        "name": "储能电池簇方舱",
        "x": 1268,
        "y": 693,
        "width": 225,
        "height": 110,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "BESS-6RACK",
          "status": "RUNNING",
          "chargeMode": "DISCHARGE",
          "doorOpen": false,
          "ratedPower": 1800,
          "capacity": 3720,
          "activePower": 0,
          "soc": 84,
          "clusters": 6,
          "modules": 8,
          "unit": "kW",
          "badgeText": "开放多簇电池方舱"
        }
      },
      {
        "id": "node_1795144590936_590",
        "type": "sym_ql",
        "name": "",
        "x": 1312,
        "y": 587,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144622532_742",
        "type": "sym_ql",
        "name": "负荷开关",
        "x": 127,
        "y": 863,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144626242_23",
        "type": "sym_ql",
        "name": "负荷开关",
        "x": 242,
        "y": 863,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144680210_667",
        "type": "building_load",
        "name": "园区建筑负荷",
        "x": 521,
        "y": 993,
        "width": 185,
        "height": 145,
        "rotation": 0,
        "color": "#6366f1",
        "props": {
          "code": "LOAD-A",
          "status": "RUNNING",
          "ratedPower": 1200,
          "activePower": 0,
          "thermalPower": 310,
          "indoorTemp": 22.5,
          "unit": "kW",
          "badgeText": "园区建筑综合负荷"
        }
      },
      {
        "id": "node_1795144734938_587",
        "type": "sym_ql",
        "name": "负荷开关",
        "x": 546,
        "y": 869,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144737401_468",
        "type": "sym_ql",
        "name": "负荷开关",
        "x": 386,
        "y": 869,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144740656_232",
        "type": "sym_ql",
        "name": "负荷开关",
        "x": 723,
        "y": 869,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144788487_750",
        "type": "sym_ql",
        "name": "负荷开关",
        "x": 1009,
        "y": 869,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144817857_793",
        "type": "pv_array",
        "name": "光伏发电",
        "x": 1338,
        "y": 999,
        "width": 117,
        "height": 112,
        "rotation": 0,
        "color": "#f59e0b",
        "props": {
          "code": "PV-01",
          "status": "RUNNING",
          "ratedPower": 18,
          "activePower": 8.1,
          "irradiance": 927,
          "dailyEnergy": 3820,
          "unit": "kW",
          "badgeText": "分布式光伏"
        }
      },
      {
        "id": "node_1795144863181_638",
        "type": "sym_qf",
        "name": "5DL",
        "x": 800,
        "y": 593,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QF-01",
          "symbolCode": "QF",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 1250,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795145452614_382",
        "type": "sym_ql",
        "name": "",
        "x": 505,
        "y": 578,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795145557944_738",
        "type": "sym_qs",
        "name": "隔离开关",
        "x": 646,
        "y": 261,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QS-01",
          "symbolCode": "QS",
          "status": "STOPPED",
          "orientation": "horizontal",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795145594669_0",
        "type": "busbar",
        "name": "",
        "x": 780,
        "y": 213,
        "width": 765,
        "height": 26,
        "rotation": 0,
        "color": "#3b82f6",
        "props": {
          "code": "WB-10kV",
          "status": "RUNNING",
          "voltage": "10kV",
          "frequency": 50,
          "unit": "kV",
          "nameFontSize": 24,
          "valueFontSize": 24,
          "current": 0,
          "nameOffsetX": 427,
          "nameOffsetY": 37,
          "valueOffsetX": 423,
          "valueOffsetY": 28
        },
        "locked": false
      },
      {
        "id": "node_1795145747661_601",
        "type": "busbar",
        "name": "",
        "x": 170,
        "y": 529,
        "width": 576,
        "height": 26,
        "rotation": 0,
        "color": "#3b82f6",
        "props": {
          "code": "WB-0.4kV",
          "status": "RUNNING",
          "voltage": "0.4kV",
          "frequency": 50,
          "unit": "kV",
          "nameFontSize": 24,
          "valueFontSize": 24,
          "current": 0,
          "nameOffsetX": 0,
          "nameOffsetY": 0,
          "valueOffsetX": -334,
          "valueOffsetY": 30
        }
      },
      {
        "id": "node_1795145781186_425",
        "type": "busbar",
        "name": "",
        "x": 1013,
        "y": 529,
        "width": 463,
        "height": 26,
        "rotation": 0,
        "color": "#3b82f6",
        "props": {
          "code": "WB-0.4kV",
          "status": "RUNNING",
          "voltage": "0.4kV",
          "frequency": 50,
          "unit": "kV",
          "nameFontSize": 24,
          "valueFontSize": 24,
          "current": 0,
          "nameOffsetX": 270,
          "nameOffsetY": 30,
          "valueOffsetX": 272,
          "valueOffsetY": 32
        }
      },
      {
        "id": "node_1795146048994_0",
        "type": "string_inverter",
        "name": "组串式逆变器",
        "x": 1177,
        "y": 889,
        "width": 49,
        "height": 64,
        "rotation": 0,
        "color": "#0ea5e9",
        "props": {
          "code": "INV-100K",
          "status": "RUNNING",
          "dcPower": 8.1,
          "activePower": 8,
          "efficiency": 98.6,
          "dailyEnergy": 482.5,
          "unit": "kW"
        },
        "locked": false
      },
      {
        "id": "node_1795146085773_0",
        "type": "pv_array",
        "name": "光伏发电",
        "x": 1143,
        "y": 999,
        "width": 117,
        "height": 112,
        "rotation": 0,
        "color": "#f59e0b",
        "props": {
          "code": "PV-01",
          "status": "RUNNING",
          "ratedPower": 18,
          "activePower": 8.1,
          "irradiance": 927,
          "dailyEnergy": 3820,
          "unit": "kW",
          "badgeText": "分布式光伏"
        },
        "locked": false
      },
      {
        "id": "node_1795146085948_0",
        "type": "pv_array",
        "name": "光伏发电",
        "x": 1240,
        "y": 999,
        "width": 117,
        "height": 112,
        "rotation": 0,
        "color": "#f59e0b",
        "props": {
          "code": "PV-01",
          "status": "RUNNING",
          "ratedPower": 18,
          "activePower": 8.1,
          "irradiance": 927,
          "dailyEnergy": 3820,
          "unit": "kW",
          "badgeText": "分布式光伏"
        },
        "locked": false
      },
      {
        "id": "node_1795146451323_129",
        "type": "sym_line",
        "name": "直线",
        "x": 198,
        "y": 833,
        "width": 1213,
        "height": 26,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "",
          "symbolCode": "",
          "status": "RUNNING",
          "orientation": "horizontal",
          "showLabel": false,
          "lineWidth": 3.2,
          "dashStyle": "solid",
          "length3d": 50.95,
          "width3d": 0.05,
          "height3d": 0.03,
          "elevation3d": 0.55
        }
      },
      {
        "id": "node_1795146730166_0",
        "type": "ci_ess_cabinet",
        "name": "工商业储能一体柜",
        "x": 257,
        "y": 994,
        "width": 106,
        "height": 145,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "CI-BESS-215",
          "status": "RUNNING",
          "chargeMode": "DISCHARGE",
          "doorOpen": false,
          "ratedPower": 100,
          "capacity": 215,
          "activePower": 0,
          "soc": 88,
          "modules": 5,
          "unit": "kW",
          "badgeText": "工商业液冷一体柜"
        },
        "locked": false
      },
      {
        "id": "node_1795146730343_0",
        "type": "ci_ess_cabinet",
        "name": "工商业储能一体柜",
        "x": 142,
        "y": 993,
        "width": 106,
        "height": 145,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "CI-BESS-215",
          "status": "RUNNING",
          "chargeMode": "DISCHARGE",
          "doorOpen": false,
          "ratedPower": 100,
          "capacity": 215,
          "activePower": 0,
          "soc": 88,
          "modules": 5,
          "unit": "kW",
          "badgeText": "工商业液冷一体柜"
        },
        "locked": false
      },
      {
        "id": "node_1795154525705_39",
        "type": "sym_other_load",
        "name": "其它负荷",
        "x": 505,
        "y": 696,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "LOAD-01",
          "symbolCode": "",
          "status": "RUNNING",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "380V"
        }
      },
      {
        "id": "node_1795154533793_243",
        "type": "sym_kitchen_load",
        "name": "办公楼厨房用电",
        "x": 387,
        "y": 1014,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "KIT-01",
          "symbolCode": "",
          "status": "RUNNING",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "380V",
          "activePower": 30,
          "unit": "kW"
        }
      },
      {
        "id": "node_1795155371216_544",
        "type": "stacked_battery",
        "name": "1号储能柜",
        "x": 746,
        "y": 999,
        "width": 89,
        "height": 111,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "BATT-30K",
          "status": "RUNNING",
          "chargeMode": "DISCHARGE",
          "ratedPower": 15,
          "capacity": 30,
          "activePower": 0,
          "soc": 100,
          "modules": 3,
          "unit": "kW",
          "badgeText": "模块化叠放储能系统"
        }
      },
      {
        "id": "node_1795155468064_0",
        "type": "stacked_battery",
        "name": "2号储能柜",
        "x": 887,
        "y": 999,
        "width": 89,
        "height": 111,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "BATT-30K",
          "status": "STOPPED",
          "chargeMode": "DISCHARGE",
          "ratedPower": 15,
          "capacity": 30,
          "activePower": 0,
          "soc": 100,
          "modules": 3,
          "unit": "kW",
          "badgeText": "模块化叠放储能系统"
        },
        "locked": false
      },
      {
        "id": "node_1795155468276_0",
        "type": "stacked_battery",
        "name": "3号储能柜",
        "x": 1033,
        "y": 999,
        "width": 89,
        "height": 111,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "BATT-30K",
          "status": "RUNNING",
          "chargeMode": "DISCHARGE",
          "ratedPower": 15,
          "capacity": 30,
          "activePower": 0,
          "soc": 100,
          "modules": 3,
          "unit": "kW",
          "badgeText": "模块化叠放储能系统"
        },
        "locked": false
      },
      {
        "id": "node_1795156949348_0",
        "type": "string_inverter",
        "name": "组串式逆变器",
        "x": 1273,
        "y": 889,
        "width": 49,
        "height": 64,
        "rotation": 0,
        "color": "#0ea5e9",
        "props": {
          "code": "INV-100K",
          "status": "RUNNING",
          "dcPower": 8.1,
          "activePower": 8,
          "efficiency": 98.6,
          "dailyEnergy": 482.5,
          "unit": "kW"
        },
        "locked": false
      },
      {
        "id": "node_1795156949561_0",
        "type": "string_inverter",
        "name": "组串式逆变器",
        "x": 1371,
        "y": 889,
        "width": 49,
        "height": 64,
        "rotation": 0,
        "color": "#0ea5e9",
        "props": {
          "code": "INV-100K",
          "status": "RUNNING",
          "dcPower": 8.1,
          "activePower": 8,
          "efficiency": 98.6,
          "dailyEnergy": 482.5,
          "unit": "kW"
        },
        "locked": false
      },
      {
        "id": "node_1795161555444_0",
        "type": "sym_ql",
        "name": "负荷开关",
        "x": 864,
        "y": 869,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        },
        "locked": false
      }
    ],
    "edges": [
      {
        "id": "edge_1795145519369",
        "source": "node_1795144465955_985",
        "sourcePort": "bottom",
        "target": "node_1795144344124_82",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795145525532",
        "source": "node_1795143911486_650",
        "sourcePort": "bottom",
        "target": "node_1795143924304_613",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795145678148",
        "source": "node_1795143867204_89",
        "sourcePort": "right",
        "target": "node_1795145557944_738",
        "targetPort": "left",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": true,
        "color": "#0284c7",
        "width": 3,
        "animated": false,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795145680576",
        "source": "node_1795145557944_738",
        "sourcePort": "right",
        "target": "node_1795145594669_0",
        "targetPort": "left",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": true,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795145712881",
        "source": "node_1795145594669_0",
        "sourcePort": "bottom-1",
        "target": "node_1795144246808_730",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795145988777",
        "source": "node_1795144490956_156",
        "sourcePort": "bottom",
        "target": "node_1795144509696_5",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": false,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795145995965",
        "source": "node_1795144497520_248",
        "sourcePort": "bottom",
        "target": "node_1795144511610_922",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795145999604",
        "source": "node_1795144590936_590",
        "sourcePort": "bottom",
        "target": "node_1795144526881_937",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": false,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146191442",
        "source": "node_1795143883276_172",
        "sourcePort": "right",
        "target": "node_1795145594669_0",
        "targetPort": "top-3",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": true,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146203888",
        "source": "node_1795143883276_172",
        "sourcePort": "left",
        "target": "node_1795143867204_89",
        "targetPort": "top-2",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": true,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146247282",
        "source": "node_1795143867204_89",
        "sourcePort": "bottom-3",
        "target": "node_1795143911486_650",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": true,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146252085",
        "source": "node_1795144246808_730",
        "sourcePort": "bottom",
        "target": "node_1795144863181_638",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146265517",
        "source": "node_1795143913810_308",
        "sourcePort": "bottom",
        "target": "node_1795143927147_360",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": false,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146342260",
        "source": "node_1795145747661_601",
        "sourcePort": "bottom-3",
        "target": "node_1795144465955_985",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146353196",
        "source": "node_1795145747661_601",
        "sourcePort": "bottom-4",
        "target": "node_1795145452614_382",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146378155",
        "source": "node_1795144384864_517",
        "sourcePort": "bottom",
        "target": "node_1795144271336_14",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": false,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146381896",
        "source": "node_1795144465955_985",
        "sourcePort": "bottom",
        "target": "node_1795144344124_82",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146929259",
        "source": "node_1795144734938_587",
        "sourcePort": "bottom",
        "target": "node_1795144680210_667",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795150926316",
        "source": "node_1795144626242_23",
        "sourcePort": "bottom",
        "target": "node_1795146730166_0",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795150931054",
        "source": "node_1795144622532_742",
        "sourcePort": "bottom",
        "target": "node_1795146730343_0",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795150955364",
        "source": "node_1795145747661_601",
        "sourcePort": "bottom-3",
        "target": "node_1795144465955_985",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795150959282",
        "source": "node_1795145747661_601",
        "sourcePort": "bottom-4",
        "target": "node_1795145452614_382",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795151008482",
        "source": "node_1795143924304_613",
        "sourcePort": "bottom",
        "target": "node_1795145747661_601",
        "targetPort": "top-2",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795154540433",
        "source": "node_1795144737401_468",
        "sourcePort": "bottom",
        "target": "node_1795154533793_243",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795154548947",
        "source": "node_1795145452614_382",
        "sourcePort": "bottom",
        "target": "node_1795154525705_39",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795154923833",
        "source": "node_1795145747661_601",
        "sourcePort": "bottom-at-2500",
        "target": "node_1795144384864_517",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156817717",
        "source": "node_1795146451323_129",
        "sourcePort": "left",
        "target": "node_1795144622532_742",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156827493",
        "source": "node_1795146451323_129",
        "sourcePort": "at-921",
        "target": "node_1795144626242_23",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156832477",
        "source": "node_1795146451323_129",
        "sourcePort": "at-2105",
        "target": "node_1795144737401_468",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156836898",
        "source": "node_1795146451323_129",
        "sourcePort": "at-3421",
        "target": "node_1795144734938_587",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156904627",
        "source": "node_1795146451323_129",
        "sourcePort": "at-4868",
        "target": "node_1795144740656_232",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156908865",
        "source": "node_1795144740656_232",
        "sourcePort": "bottom",
        "target": "node_1795155371216_544",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156919356",
        "source": "node_1795144788487_750",
        "sourcePort": "bottom",
        "target": "node_1795155468276_0",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156927366",
        "source": "node_1795146451323_129",
        "sourcePort": "at-7237",
        "target": "node_1795144788487_750",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156970434",
        "source": "node_1795146451323_129",
        "sourcePort": "at-9079",
        "target": "node_1795156949348_0",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "reverse",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156980497",
        "source": "node_1795146451323_129",
        "sourcePort": "at-9868",
        "target": "node_1795156949561_0",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "reverse",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157000200",
        "source": "node_1795146085773_0",
        "sourcePort": "top",
        "target": "node_1795146048994_0",
        "targetPort": "bottom",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "dc",
        "showMediumBadge": false,
        "color": "#16a34a",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157007694",
        "source": "node_1795146085948_0",
        "sourcePort": "top",
        "target": "node_1795156949348_0",
        "targetPort": "bottom",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "dc",
        "showMediumBadge": false,
        "color": "#16a34a",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157013199",
        "source": "node_1795144817857_793",
        "sourcePort": "top",
        "target": "node_1795156949561_0",
        "targetPort": "bottom",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "dc",
        "showMediumBadge": false,
        "color": "#16a34a",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157068475",
        "source": "node_1795146048994_0",
        "sourcePort": "top",
        "target": "node_1795146451323_129",
        "targetPort": "at-8289",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157174945",
        "source": "node_1795144863181_638",
        "sourcePort": "bottom",
        "target": "node_1795146451323_129",
        "targetPort": "at-5526",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157227904",
        "source": "node_1795145781186_425",
        "sourcePort": "bottom-at-1579",
        "target": "node_1795144490956_156",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157252531",
        "source": "node_1795145781186_425",
        "sourcePort": "bottom-at-4211",
        "target": "node_1795144497520_248",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157334228",
        "source": "node_1795145781186_425",
        "sourcePort": "bottom-at-7895",
        "target": "node_1795144590936_590",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157358115",
        "source": "node_1795143927147_360",
        "sourcePort": "bottom",
        "target": "node_1795145781186_425",
        "targetPort": "top-2",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157366220",
        "source": "node_1795145594669_0",
        "sourcePort": "bottom-at-5313",
        "target": "node_1795143913810_308",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795161562034",
        "source": "node_1795146451323_129",
        "sourcePort": "at-6053",
        "target": "node_1795161555444_0",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795161565435",
        "source": "node_1795161555444_0",
        "sourcePort": "bottom",
        "target": "node_1795155468064_0",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      }
    ]
  },
  {
    "id": "ev_charger",
    "name": "充电桩",
    "description": "充电桩供配电监控组态图",
    "canvas": {
      "title": "充电桩",
      "width": 800,
      "height": 650,
      "theme": "dark",
      "bgPreset": "dark_radial",
      "bgColor": "#0b1220",
      "bgImage": "",
      "bgImageOpacity": 0.92,
      "bgImageFit": "fill",
      "showGrid": true,
      "gridSize": 20,
      "fontDefaultVersion": 3,
      "nameFontSize": 16,
      "valueFontSize": 16,
      "nameFontSize3d": 13,
      "valueFontSize3d": 13
    },
    "nodes": [
      {
        "id": "node_1795144384864_517",
        "type": "sym_ql",
        "name": "",
        "x": 151,
        "y": 233,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144465955_985",
        "type": "sym_ql",
        "name": "",
        "x": 279,
        "y": 233,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795145452614_382",
        "type": "sym_ql",
        "name": "",
        "x": 405,
        "y": 233,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795162048813_0",
        "type": "sym_ql",
        "name": "",
        "x": 517,
        "y": 233,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        },
        "locked": false
      },
      {
        "id": "node_1795162049037_0",
        "type": "sym_ql",
        "name": "",
        "x": 643,
        "y": 233,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        },
        "locked": false
      },
      {
        "id": "node_1795162086919_856",
        "type": "ev_charger",
        "name": "直流充电桩",
        "x": 134,
        "y": 365,
        "width": 170,
        "height": 142,
        "rotation": 0,
        "color": "#8b5cf6",
        "props": {
          "code": "EV-01",
          "status": "RUNNING",
          "ratedPower": 240,
          "activePower": 180,
          "activeGuns": 2,
          "totalGuns": 2,
          "unit": "kW",
          "badgeText": "双枪直流充电桩"
        }
      },
      {
        "id": "node_1795162088175_167",
        "type": "ev_charger",
        "name": "直流充电桩",
        "x": 388,
        "y": 365,
        "width": 170,
        "height": 142,
        "rotation": 0,
        "color": "#8b5cf6",
        "props": {
          "code": "EV-01",
          "status": "RUNNING",
          "ratedPower": 240,
          "activePower": 180,
          "activeGuns": 2,
          "totalGuns": 2,
          "unit": "kW",
          "badgeText": "双枪直流充电桩"
        }
      },
      {
        "id": "node_1795162089589_209",
        "type": "ev_charger",
        "name": "直流充电桩",
        "x": 500,
        "y": 365,
        "width": 170,
        "height": 142,
        "rotation": 0,
        "color": "#8b5cf6",
        "props": {
          "code": "EV-01",
          "status": "RUNNING",
          "ratedPower": 240,
          "activePower": 180,
          "activeGuns": 2,
          "totalGuns": 2,
          "unit": "kW",
          "badgeText": "双枪直流充电桩"
        }
      },
      {
        "id": "node_1795162090872_643",
        "type": "ev_charger",
        "name": "直流充电桩",
        "x": 626,
        "y": 365,
        "width": 170,
        "height": 142,
        "rotation": 0,
        "color": "#8b5cf6",
        "props": {
          "code": "EV-01",
          "status": "RUNNING",
          "ratedPower": 240,
          "activePower": 180,
          "activeGuns": 2,
          "totalGuns": 2,
          "unit": "kW",
          "badgeText": "双枪直流充电桩"
        }
      },
      {
        "id": "node_1795162094149_920",
        "type": "ev_charger",
        "name": "直流充电桩",
        "x": 262,
        "y": 365,
        "width": 170,
        "height": 142,
        "rotation": 0,
        "color": "#8b5cf6",
        "props": {
          "code": "EV-01",
          "status": "RUNNING",
          "ratedPower": 240,
          "activePower": 180,
          "activeGuns": 2,
          "totalGuns": 2,
          "unit": "kW",
          "badgeText": "双枪直流充电桩"
        }
      },
      {
        "id": "node_1795162127010_0",
        "type": "sym_ql",
        "name": "",
        "x": 40,
        "y": 240,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        },
        "locked": false
      },
      {
        "id": "node_1795163497685_0",
        "type": "ev_charger",
        "name": "直流充电桩",
        "x": 23,
        "y": 365,
        "width": 170,
        "height": 142,
        "rotation": 0,
        "color": "#8b5cf6",
        "props": {
          "code": "EV-01",
          "status": "RUNNING",
          "ratedPower": 240,
          "activePower": 180,
          "activeGuns": 2,
          "totalGuns": 2,
          "unit": "kW",
          "badgeText": "双枪直流充电桩"
        },
        "locked": false
      },
      {
        "id": "node_1795163656656_337",
        "type": "sym_line",
        "name": "直线",
        "x": 108,
        "y": 180,
        "width": 603,
        "height": 26,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "",
          "symbolCode": "",
          "status": "RUNNING",
          "orientation": "horizontal",
          "showLabel": false,
          "lineWidth": 3.2,
          "dashStyle": "solid",
          "length3d": 25.33,
          "width3d": 0.05,
          "height3d": 0.03,
          "elevation3d": 0.55
        }
      },
      {
        "id": "node_1795163693106_425",
        "type": "sym_qf",
        "name": "断路器",
        "x": 340,
        "y": 35,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QF-01",
          "symbolCode": "QF",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 1250,
          "current": 0,
          "unit": "A"
        }
      }
    ],
    "edges": [
      {
        "id": "edge_1795163526063",
        "source": "node_1795162127010_0",
        "sourcePort": "bottom",
        "target": "node_1795163497685_0",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163536220",
        "source": "node_1795144384864_517",
        "sourcePort": "bottom",
        "target": "node_1795162086919_856",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163546024",
        "source": "node_1795144465955_985",
        "sourcePort": "bottom",
        "target": "node_1795162094149_920",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163551270",
        "source": "node_1795145452614_382",
        "sourcePort": "bottom",
        "target": "node_1795162088175_167",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163564552",
        "source": "node_1795162048813_0",
        "sourcePort": "bottom",
        "target": "node_1795162089589_209",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163570781",
        "source": "node_1795162049037_0",
        "sourcePort": "bottom",
        "target": "node_1795162090872_643",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163697226",
        "source": "node_1795163693106_425",
        "sourcePort": "bottom",
        "target": "node_1795163656656_337",
        "targetPort": "center",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163700812",
        "source": "node_1795163656656_337",
        "sourcePort": "left",
        "target": "node_1795162127010_0",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163708936",
        "source": "node_1795163656656_337",
        "sourcePort": "at-6053",
        "target": "node_1795145452614_382",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163718619",
        "source": "node_1795163656656_337",
        "sourcePort": "at-7895",
        "target": "node_1795162048813_0",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163721728",
        "source": "node_1795163656656_337",
        "sourcePort": "right",
        "target": "node_1795162049037_0",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163734934",
        "source": "node_1795163656656_337",
        "sourcePort": "at-3947",
        "target": "node_1795144465955_985",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163768344",
        "source": "node_1795163656656_337",
        "sourcePort": "at-1842",
        "target": "node_1795144384864_517",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      }
    ]
  },
  {
    "id": "load_monitor",
    "name": "负荷",
    "description": "园区用电负荷监控组态图",
    "canvas": {
      "title": "负荷",
      "width": 800,
      "height": 680,
      "theme": "dark",
      "bgPreset": "dark_radial",
      "bgColor": "#0b1220",
      "bgImage": "",
      "bgImageOpacity": 0.92,
      "bgImageFit": "fill",
      "showGrid": true,
      "gridSize": 20,
      "fontDefaultVersion": 3,
      "nameFontSize": 16,
      "valueFontSize": 16,
      "nameFontSize3d": 13,
      "valueFontSize3d": 13
    },
    "nodes": [
      {
        "id": "node_1795144271336_14",
        "type": "distribution_room",
        "name": "设备用房楼空调泵房",
        "x": 185,
        "y": 385,
        "width": 143,
        "height": 120,
        "rotation": 0,
        "color": "#3b82f6",
        "props": {
          "code": "PDS-10kV",
          "status": "RUNNING",
          "ratedPower": 2500,
          "activePower": 0,
          "reactivePower": 310,
          "voltage": "10kV/0.4kV",
          "temperature": 24.5,
          "unit": "kW",
          "badgeText": "智能配电室"
        }
      },
      {
        "id": "node_1795144344124_82",
        "type": "building_load",
        "name": "办公楼",
        "x": 325,
        "y": 384,
        "width": 157,
        "height": 120,
        "rotation": 0,
        "color": "#6366f1",
        "props": {
          "code": "LOAD-A",
          "status": "RUNNING",
          "ratedPower": 1200,
          "activePower": 0,
          "thermalPower": 310,
          "indoorTemp": 22.5,
          "unit": "kW",
          "badgeText": "园区建筑综合负荷"
        }
      },
      {
        "id": "node_1795144384864_517",
        "type": "sym_ql",
        "name": "",
        "x": 191,
        "y": 275,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144465955_985",
        "type": "sym_ql",
        "name": "",
        "x": 335,
        "y": 275,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795145452614_382",
        "type": "sym_ql",
        "name": "",
        "x": 448,
        "y": 275,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795154525705_39",
        "type": "sym_other_load",
        "name": "其它负荷",
        "x": 448,
        "y": 393,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "LOAD-01",
          "symbolCode": "",
          "status": "RUNNING",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "380V"
        }
      },
      {
        "id": "node_1795163821517_830",
        "type": "sym_line",
        "name": "直线",
        "x": 258,
        "y": 221,
        "width": 257,
        "height": 54,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "",
          "symbolCode": "",
          "status": "RUNNING",
          "orientation": "horizontal",
          "showLabel": false,
          "lineWidth": 3.2,
          "dashStyle": "solid",
          "length3d": 10.79,
          "width3d": 0.05,
          "height3d": 0.03,
          "elevation3d": 0.55
        }
      },
      {
        "id": "node_1795163850072_336",
        "type": "sym_qf",
        "name": "断路器",
        "x": 335,
        "y": 110,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QF-01",
          "symbolCode": "QF",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 1250,
          "current": 0,
          "unit": "A"
        }
      }
    ],
    "edges": [
      {
        "id": "edge_1795145519369",
        "source": "node_1795144465955_985",
        "sourcePort": "bottom",
        "target": "node_1795144344124_82",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146378155",
        "source": "node_1795144384864_517",
        "sourcePort": "bottom",
        "target": "node_1795144271336_14",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": false,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795146381896",
        "source": "node_1795144465955_985",
        "sourcePort": "bottom",
        "target": "node_1795144344124_82",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795154548947",
        "source": "node_1795145452614_382",
        "sourcePort": "bottom",
        "target": "node_1795154525705_39",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163832259",
        "source": "node_1795163821517_830",
        "sourcePort": "left",
        "target": "node_1795144384864_517",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163839795",
        "source": "node_1795163821517_830",
        "sourcePort": "at-5625",
        "target": "node_1795144465955_985",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163843039",
        "source": "node_1795163821517_830",
        "sourcePort": "right",
        "target": "node_1795145452614_382",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163854321",
        "source": "node_1795163850072_336",
        "sourcePort": "bottom",
        "target": "node_1795163821517_830",
        "targetPort": "at-5625",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      }
    ]
  },
  {
    "id": "energy_storage",
    "name": "储能",
    "description": "储能系统监控组态图",
    "canvas": {
      "title": "储能",
      "width": 800,
      "height": 680,
      "theme": "dark",
      "bgPreset": "dark_radial",
      "bgColor": "#0b1220",
      "bgImage": "",
      "bgImageOpacity": 0.92,
      "bgImageFit": "fill",
      "showGrid": true,
      "gridSize": 20,
      "fontDefaultVersion": 3,
      "nameFontSize": 16,
      "valueFontSize": 16,
      "nameFontSize3d": 13,
      "valueFontSize3d": 13
    },
    "nodes": [
      {
        "id": "node_1795144740656_232",
        "type": "sym_ql",
        "name": "负荷开关",
        "x": 170,
        "y": 326,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144788487_750",
        "type": "sym_ql",
        "name": "负荷开关",
        "x": 459,
        "y": 326,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795144863181_638",
        "type": "sym_qf",
        "name": "5DL",
        "x": 315,
        "y": 85,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QF-01",
          "symbolCode": "QF",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 1250,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795146451323_129",
        "type": "sym_line",
        "name": "直线",
        "x": 238,
        "y": 267,
        "width": 289,
        "height": 26,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "",
          "symbolCode": "",
          "status": "RUNNING",
          "orientation": "horizontal",
          "showLabel": false,
          "lineWidth": 3.2,
          "dashStyle": "solid",
          "length3d": 12.14,
          "width3d": 0.05,
          "height3d": 0.03,
          "elevation3d": 0.55
        }
      },
      {
        "id": "node_1795155371216_544",
        "type": "stacked_battery",
        "name": "1号储能柜",
        "x": 193,
        "y": 456,
        "width": 89,
        "height": 111,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "BATT-30K",
          "status": "RUNNING",
          "chargeMode": "DISCHARGE",
          "ratedPower": 15,
          "capacity": 30,
          "activePower": 0,
          "soc": 100,
          "modules": 3,
          "unit": "kW",
          "badgeText": "模块化叠放储能系统"
        }
      },
      {
        "id": "node_1795155468064_0",
        "type": "stacked_battery",
        "name": "2号储能柜",
        "x": 338,
        "y": 456,
        "width": 89,
        "height": 111,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "BATT-30K",
          "status": "STOPPED",
          "chargeMode": "DISCHARGE",
          "ratedPower": 15,
          "capacity": 30,
          "activePower": 0,
          "soc": 100,
          "modules": 3,
          "unit": "kW",
          "badgeText": "模块化叠放储能系统"
        },
        "locked": false
      },
      {
        "id": "node_1795155468276_0",
        "type": "stacked_battery",
        "name": "3号储能柜",
        "x": 483,
        "y": 456,
        "width": 89,
        "height": 111,
        "rotation": 0,
        "color": "#10b981",
        "props": {
          "code": "BATT-30K",
          "status": "RUNNING",
          "chargeMode": "DISCHARGE",
          "ratedPower": 15,
          "capacity": 30,
          "activePower": 0,
          "soc": 100,
          "modules": 3,
          "unit": "kW",
          "badgeText": "模块化叠放储能系统"
        },
        "locked": false
      },
      {
        "id": "node_1795161515396_0",
        "type": "sym_ql",
        "name": "负荷开关",
        "x": 315,
        "y": 326,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QL-01",
          "symbolCode": "QL",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 630,
          "current": 0,
          "unit": "A"
        },
        "locked": false
      }
    ],
    "edges": [
      {
        "id": "edge_1795156908865",
        "source": "node_1795144740656_232",
        "sourcePort": "bottom",
        "target": "node_1795155371216_544",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795156919356",
        "source": "node_1795144788487_750",
        "sourcePort": "bottom",
        "target": "node_1795155468276_0",
        "targetPort": "top",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795161448924",
        "source": "node_1795144863181_638",
        "sourcePort": "bottom",
        "target": "node_1795146451323_129",
        "targetPort": "center",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795161520414",
        "source": "node_1795161515396_0",
        "sourcePort": "bottom",
        "target": "node_1795155468064_0",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795161523506",
        "source": "node_1795146451323_129",
        "sourcePort": "center",
        "target": "node_1795161515396_0",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163921657",
        "source": "node_1795146451323_129",
        "sourcePort": "left",
        "target": "node_1795144740656_232",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795163925044",
        "source": "node_1795146451323_129",
        "sourcePort": "right",
        "target": "node_1795144788487_750",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      }
    ]
  },
  {
    "id": "pv_generation",
    "name": "光伏",
    "description": "光伏发电系统监控组态图",
    "canvas": {
      "title": "光伏",
      "width": 800,
      "height": 680,
      "theme": "dark",
      "bgPreset": "dark_radial",
      "bgColor": "#0b1220",
      "bgImage": "",
      "bgImageOpacity": 0.92,
      "bgImageFit": "fill",
      "showGrid": true,
      "gridSize": 20,
      "fontDefaultVersion": 3,
      "nameFontSize": 16,
      "valueFontSize": 16,
      "nameFontSize3d": 13,
      "valueFontSize3d": 13
    },
    "nodes": [
      {
        "id": "node_1795144817857_793",
        "type": "pv_array",
        "name": "光伏发电",
        "x": 447,
        "y": 415,
        "width": 117,
        "height": 112,
        "rotation": 0,
        "color": "#f59e0b",
        "props": {
          "code": "PV-01",
          "status": "RUNNING",
          "ratedPower": 18,
          "activePower": 8.1,
          "irradiance": 927,
          "dailyEnergy": 3820,
          "unit": "kW",
          "badgeText": "分布式光伏"
        }
      },
      {
        "id": "node_1795144863181_638",
        "type": "sym_qf",
        "name": "",
        "x": 340,
        "y": 90,
        "width": 136,
        "height": 104,
        "rotation": 0,
        "color": "#334155",
        "props": {
          "code": "QF-01",
          "symbolCode": "QF",
          "status": "STOPPED",
          "orientation": "vertical",
          "showLabel": true,
          "voltage": "10kV",
          "ratedCurrent": 1250,
          "current": 0,
          "unit": "A"
        }
      },
      {
        "id": "node_1795145781186_425",
        "type": "busbar",
        "name": "",
        "x": 164,
        "y": 228,
        "width": 463,
        "height": 28,
        "rotation": 0,
        "color": "#3b82f6",
        "props": {
          "code": "WB-0.4kV",
          "status": "RUNNING",
          "voltage": "0.4kV",
          "frequency": 50,
          "unit": "kV",
          "nameFontSize": 24,
          "valueFontSize": 24,
          "current": 0,
          "nameOffsetX": 270,
          "nameOffsetY": 30,
          "valueOffsetX": 272,
          "valueOffsetY": 32
        }
      },
      {
        "id": "node_1795146048994_0",
        "type": "string_inverter",
        "name": "组串式逆变器",
        "x": 278,
        "y": 305,
        "width": 49,
        "height": 64,
        "rotation": 0,
        "color": "#0ea5e9",
        "props": {
          "code": "INV-100K",
          "status": "RUNNING",
          "dcPower": 8.1,
          "activePower": 8,
          "efficiency": 98.6,
          "dailyEnergy": 482.5,
          "unit": "kW"
        },
        "locked": false
      },
      {
        "id": "node_1795146085773_0",
        "type": "pv_array",
        "name": "光伏发电",
        "x": 244,
        "y": 415,
        "width": 117,
        "height": 112,
        "rotation": 0,
        "color": "#f59e0b",
        "props": {
          "code": "PV-01",
          "status": "RUNNING",
          "ratedPower": 18,
          "activePower": 8.1,
          "irradiance": 927,
          "dailyEnergy": 3820,
          "unit": "kW",
          "badgeText": "分布式光伏"
        },
        "locked": false
      },
      {
        "id": "node_1795146085948_0",
        "type": "pv_array",
        "name": "光伏发电",
        "x": 338,
        "y": 415,
        "width": 117,
        "height": 112,
        "rotation": 0,
        "color": "#f59e0b",
        "props": {
          "code": "PV-01",
          "status": "RUNNING",
          "ratedPower": 18,
          "activePower": 8.1,
          "irradiance": 927,
          "dailyEnergy": 3820,
          "unit": "kW",
          "badgeText": "分布式光伏"
        },
        "locked": false
      },
      {
        "id": "node_1795156949348_0",
        "type": "string_inverter",
        "name": "组串式逆变器",
        "x": 371,
        "y": 305,
        "width": 49,
        "height": 64,
        "rotation": 0,
        "color": "#0ea5e9",
        "props": {
          "code": "INV-100K",
          "status": "RUNNING",
          "dcPower": 8.1,
          "activePower": 8,
          "efficiency": 98.6,
          "dailyEnergy": 482.5,
          "unit": "kW"
        },
        "locked": false
      },
      {
        "id": "node_1795156949561_0",
        "type": "string_inverter",
        "name": "组串式逆变器",
        "x": 480,
        "y": 305,
        "width": 49,
        "height": 64,
        "rotation": 0,
        "color": "#0ea5e9",
        "props": {
          "code": "INV-100K",
          "status": "RUNNING",
          "dcPower": 8.1,
          "activePower": 8,
          "efficiency": 98.6,
          "dailyEnergy": 482.5,
          "unit": "kW"
        },
        "locked": false
      }
    ],
    "edges": [
      {
        "id": "edge_1795157000200",
        "source": "node_1795146085773_0",
        "sourcePort": "top",
        "target": "node_1795146048994_0",
        "targetPort": "bottom",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "dc",
        "showMediumBadge": false,
        "color": "#16a34a",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157007694",
        "source": "node_1795146085948_0",
        "sourcePort": "top",
        "target": "node_1795156949348_0",
        "targetPort": "bottom",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "dc",
        "showMediumBadge": false,
        "color": "#16a34a",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795157013199",
        "source": "node_1795144817857_793",
        "sourcePort": "top",
        "target": "node_1795156949561_0",
        "targetPort": "bottom",
        "lineType": "bezier",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "dc",
        "showMediumBadge": false,
        "color": "#16a34a",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795161709615",
        "source": "node_1795146048994_0",
        "sourcePort": "top",
        "target": "node_1795145781186_425",
        "targetPort": "bottom-2",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795161724771",
        "source": "node_1795156949348_0",
        "sourcePort": "top",
        "target": "node_1795145781186_425",
        "targetPort": "bottom-3",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795161730156",
        "source": "node_1795156949561_0",
        "sourcePort": "top",
        "target": "node_1795145781186_425",
        "targetPort": "bottom-at-7368",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795161770699",
        "source": "node_1795144863181_638",
        "sourcePort": "bottom",
        "target": "node_1795145781186_425",
        "targetPort": "top-at-5263",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "ac",
        "showMediumBadge": false,
        "color": "#0284c7",
        "width": 3,
        "animated": true,
        "direction": "reverse",
        "speed": "normal",
        "label": ""
      }
    ]
  },
  {
    "id": "fire_protection",
    "name": "消防",
    "description": "消防监控联动组态图",
    "canvas": {
      "title": "消防",
      "width": 1280,
      "height": 880,
      "theme": "dark",
      "bgPreset": "dark_radial",
      "bgColor": "#0b1220",
      "bgImage": "",
      "bgImageOpacity": 0.92,
      "bgImageFit": "fill",
      "showGrid": false,
      "gridSize": 20,
      "fontDefaultVersion": 3,
      "nameFontSize": 16,
      "valueFontSize": 16,
      "nameFontSize3d": 13,
      "valueFontSize3d": 13
    },
    "nodes": [
      {
        "id": "node_1795165214931_938",
        "type": "fire_alarm_controller",
        "name": "火灾报警控制柜",
        "x": 536,
        "y": 41,
        "width": 195,
        "height": 192,
        "rotation": 0,
        "color": "#e11d48",
        "props": {
          "code": "FAC-01",
          "status": "RUNNING",
          "activeLoops": 8,
          "onlinePoints": 1248,
          "faultPoints": 0,
          "unit": "点",
          "badgeText": "琴台式消防联动控制器"
        }
      },
      {
        "id": "node_1795165217367_894",
        "type": "fire_power_monitor",
        "name": "消防电源监控器",
        "x": 219,
        "y": 379,
        "width": 131,
        "height": 153,
        "rotation": 0,
        "color": "#0284c7",
        "props": {
          "code": "FPM-01",
          "status": "RUNNING",
          "activePower": 26.8,
          "voltage": "AC 380/220V",
          "current": 42.5,
          "unit": "kW",
          "badgeText": "消防设备电源状态监控器"
        }
      },
      {
        "id": "node_1795165220291_494",
        "type": "smoke_detector",
        "name": "防爆感烟探测器",
        "x": 349,
        "y": 591,
        "width": 99,
        "height": 117,
        "rotation": 0,
        "color": "#0ea5e9",
        "props": {
          "code": "SD-01",
          "status": "RUNNING",
          "smokeDensity": 0.02,
          "temperature": 24.5,
          "unit": "%obs/m",
          "badgeText": "Ex防爆感烟探头"
        }
      },
      {
        "id": "node_1795165230371_0",
        "type": "sound_light_alarm",
        "name": "消防声光警报器",
        "x": 515,
        "y": 589,
        "width": 73,
        "height": 107,
        "rotation": 0,
        "color": "#dc2626",
        "props": {
          "code": "SLA-01",
          "status": "RUNNING",
          "soundDb": 96,
          "unit": "dB",
          "badgeText": "壁挂式火灾声光警报器"
        }
      },
      {
        "id": "node_1795165232295_250",
        "type": "fire_network_switch",
        "name": "消防网络交换机",
        "x": 535,
        "y": 235,
        "width": 196,
        "height": 106,
        "rotation": 0,
        "color": "#0284c7",
        "props": {
          "code": "SW-01",
          "status": "RUNNING",
          "portCount": 16,
          "activePorts": 14,
          "throughput": 860,
          "unit": "Mbps",
          "badgeText": "16口消防应急通讯交换机"
        }
      },
      {
        "id": "node_1795165237217_713",
        "type": "fire_pump",
        "name": "立式消防水泵",
        "x": 138,
        "y": 593,
        "width": 78,
        "height": 112,
        "rotation": 0,
        "color": "#dc2626",
        "props": {
          "code": "FP-01",
          "status": "RUNNING",
          "ratedPower": 55,
          "activePower": 45.2,
          "flowRate": 108,
          "pressure": 0.85,
          "unit": "kW",
          "badgeText": "立式离心消防主泵"
        }
      },
      {
        "id": "node_1795165240575_130",
        "type": "exit_sign",
        "name": "安全出口指示灯",
        "x": 792,
        "y": 602,
        "width": 133,
        "height": 84,
        "rotation": 0,
        "color": "#16a34a",
        "props": {
          "code": "EX-01",
          "status": "RUNNING",
          "batteryPct": 100,
          "voltage": "DC 36V",
          "unit": "%",
          "badgeText": "安全出口应急疏散灯"
        }
      },
      {
        "id": "node_1795165242407_848",
        "type": "hydrant_button",
        "name": "消火栓按钮",
        "x": 247,
        "y": 594,
        "width": 78,
        "height": 110,
        "rotation": 0,
        "color": "#dc2626",
        "props": {
          "code": "HB-01",
          "status": "RUNNING",
          "pressure": 0.62,
          "unit": "MPa",
          "badgeText": "消火栓手动启泵按钮"
        }
      },
      {
        "id": "node_1795165244419_63",
        "type": "hydrant_button",
        "name": "消火栓按钮",
        "x": 677,
        "y": 587,
        "width": 83,
        "height": 111,
        "rotation": 0,
        "color": "#dc2626",
        "props": {
          "code": "HB-01",
          "status": "RUNNING",
          "pressure": 0.62,
          "unit": "MPa",
          "badgeText": "消火栓手动启泵按钮"
        }
      },
      {
        "id": "node_1795165246899_89",
        "type": "hydrant_button",
        "name": "消火栓按钮",
        "x": 970,
        "y": 592,
        "width": 84,
        "height": 105,
        "rotation": 0,
        "color": "#dc2626",
        "props": {
          "code": "HB-01",
          "status": "RUNNING",
          "pressure": 0.62,
          "unit": "MPa",
          "badgeText": "消火栓手动启泵按钮"
        }
      },
      {
        "id": "node_1795165315991_50",
        "type": "sound_light_alarm",
        "name": "消防声光警报器",
        "x": 1118,
        "y": 597,
        "width": 74,
        "height": 104,
        "rotation": 0,
        "color": "#dc2626",
        "props": {
          "code": "SLA-01",
          "status": "RUNNING",
          "soundDb": 96,
          "unit": "dB",
          "badgeText": "壁挂式火灾声光警报器"
        }
      },
      {
        "id": "node_1795165429722_0",
        "type": "fire_power_monitor",
        "name": "消防电源监控器",
        "x": 945,
        "y": 379,
        "width": 131,
        "height": 153,
        "rotation": 0,
        "color": "#0284c7",
        "props": {
          "code": "FPM-01",
          "status": "RUNNING",
          "activePower": 26.8,
          "voltage": "AC 380/220V",
          "current": 42.5,
          "unit": "kW",
          "badgeText": "消防设备电源状态监控器"
        },
        "locked": false
      },
      {
        "id": "node_1795165430038_0",
        "type": "fire_power_monitor",
        "name": "消防电源监控器",
        "x": 565,
        "y": 379,
        "width": 131,
        "height": 153,
        "rotation": 0,
        "color": "#0284c7",
        "props": {
          "code": "FPM-01",
          "status": "RUNNING",
          "activePower": 26.8,
          "voltage": "AC 380/220V",
          "current": 42.5,
          "unit": "kW",
          "badgeText": "消防设备电源状态监控器"
        },
        "locked": false
      }
    ],
    "edges": [
      {
        "id": "edge_1795165638517",
        "source": "node_1795165214931_938",
        "sourcePort": "bottom",
        "target": "node_1795165232295_250",
        "targetPort": "top",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "reverse",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165693280",
        "source": "node_1795165217367_894",
        "sourcePort": "top",
        "target": "node_1795165232295_250",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165695104",
        "source": "node_1795165430038_0",
        "sourcePort": "top",
        "target": "node_1795165232295_250",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165712554",
        "source": "node_1795165429722_0",
        "sourcePort": "top",
        "target": "node_1795165232295_250",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165735336",
        "source": "node_1795165237217_713",
        "sourcePort": "top",
        "target": "node_1795165217367_894",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165740293",
        "source": "node_1795165242407_848",
        "sourcePort": "top",
        "target": "node_1795165217367_894",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165749296",
        "source": "node_1795165220291_494",
        "sourcePort": "top",
        "target": "node_1795165217367_894",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165756419",
        "source": "node_1795165230371_0",
        "sourcePort": "top",
        "target": "node_1795165430038_0",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165761127",
        "source": "node_1795165244419_63",
        "sourcePort": "top",
        "target": "node_1795165430038_0",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165794313",
        "source": "node_1795165240575_130",
        "sourcePort": "top",
        "target": "node_1795165429722_0",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165800298",
        "source": "node_1795165246899_89",
        "sourcePort": "top",
        "target": "node_1795165429722_0",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      },
      {
        "id": "edge_1795165806787",
        "source": "node_1795165315991_50",
        "sourcePort": "top",
        "target": "node_1795165429722_0",
        "targetPort": "bottom",
        "lineType": "ortho",
        "orthoDir": "v",
        "bendOffset": 0.5,
        "curveTension": 0.5,
        "dashStyle": "dashed",
        "flowSymbol": "orb",
        "showSheath": true,
        "medium": "signal",
        "showMediumBadge": false,
        "color": "#64748b",
        "width": 3,
        "animated": true,
        "direction": "forward",
        "speed": "normal",
        "label": ""
      }
    ]
  }
]
