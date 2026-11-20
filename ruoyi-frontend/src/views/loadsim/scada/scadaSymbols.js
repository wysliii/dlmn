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

export function isPrimary2DSymbol(type) {
  return PRIMARY_2D_SYMBOL_TYPES.has(type)
}

export function isPrimary2DSwitch(type) {
  return PRIMARY_2D_SWITCH_TYPES.has(type)
}

export const DEFAULT_NODE_FONT_CONFIG = {
  nameFontSize: 11,
  valueFontSize: 12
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

const clampScadaFontSize = (val, fallback = 11, min = 6, max = 48) => {
  const n = Number(val)
  if (!Number.isFinite(n) || n <= 0) return fallback
  return Number(Math.max(min, Math.min(max, n)).toFixed(1))
}

export function getNodeFontBaselines(type) {
  if (WIDGET_FONT_BASELINES[type]) return WIDGET_FONT_BASELINES[type]
  if (isPrimary2DSymbol(type)) return { name: 9.5, value: 9 }
  return {
    name: DEFAULT_NODE_FONT_CONFIG.nameFontSize,
    value: DEFAULT_NODE_FONT_CONFIG.valueFontSize
  }
}

/**
 * 解析节点最终渲染的设备名称字号与实时数值字号（单图元单独配置优先，其次继承画布全局默认）
 */
export function resolveNodeFontSizes(node, globalConfig = DEFAULT_NODE_FONT_CONFIG) {
  const type = node?.type || ''
  const p = node?.props || {}
  const gName = clampScadaFontSize(globalConfig?.nameFontSize, DEFAULT_NODE_FONT_CONFIG.nameFontSize)
  const gVal = clampScadaFontSize(globalConfig?.valueFontSize, DEFAULT_NODE_FONT_CONFIG.valueFontSize)

  if (type === 'text_label') {
    const fs = clampScadaFontSize(p.fontSize ?? p.nameFontSize, 18)
    return { nameSize: fs, valueSize: fs }
  }

  const base = getNodeFontBaselines(type)
  const isCustomBase = Boolean(WIDGET_FONT_BASELINES[type] || isPrimary2DSymbol(type))
  const nameSize =
    p.nameFontSize != null && p.nameFontSize !== ''
      ? clampScadaFontSize(p.nameFontSize, base.name)
      : isCustomBase
        ? clampScadaFontSize(base.name + (gName - DEFAULT_NODE_FONT_CONFIG.nameFontSize), base.name)
        : gName

  const valFallback = base.value ?? gVal
  const valueSize =
    p.valueFontSize != null && p.valueFontSize !== ''
      ? clampScadaFontSize(p.valueFontSize, valFallback)
      : isCustomBase && base.value != null
        ? clampScadaFontSize(base.value + (gVal - DEFAULT_NODE_FONT_CONFIG.valueFontSize), base.value)
        : gVal

  return { nameSize, valueSize }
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
    id: 'integrated_microgrid',
    name: '模板1：源网荷储充 + 热泵综合能碳全景组态图（推荐）',
    description: '涵盖外部电网、配电室、主变、风电、光伏、储能、充电桩、热泵机组、蓄能水箱及园区负荷的完整源网荷储组态图',
    canvas: {
      title: '蒙科能碳示范园区 — 源网荷储充与热泵冷热联供全景组态图',
      width: 1480,
      height: 880,
      theme: 'light',
      bgColor: '#ffffff',
      showGrid: true,
      gridSize: 20
    },
    nodes: [
      {
        id: 'z_power_grid',
        type: 'zone_platform',
        name: '网 · 10kV 智能配变区',
        x: 40,
        y: 112,
        width: 720,
        height: 175,
        rotation: 0,
        color: '#3b82f6',
        props: { code: 'ZONE-GRID', status: 'RUNNING' }
      },
      {
        id: 'z_clean_gen',
        type: 'zone_platform',
        name: '源 · 分布式风光绿电区',
        x: 800,
        y: 112,
        width: 630,
        height: 175,
        rotation: 0,
        color: '#f59e0b',
        props: { code: 'ZONE-GEN', status: 'RUNNING' }
      },
      {
        id: 'z_storage_ev',
        type: 'zone_platform',
        name: '储 · 液冷储能与超充站',
        x: 40,
        y: 425,
        width: 470,
        height: 200,
        rotation: 0,
        color: '#10b981',
        props: { code: 'ZONE-ESS', status: 'RUNNING' }
      },
      {
        id: 'z_hvac_load',
        type: 'zone_platform',
        name: '荷 · 热泵冷热联供与园区负荷区',
        x: 540,
        y: 425,
        width: 890,
        height: 410,
        rotation: 0,
        color: '#ef4444',
        props: { code: 'ZONE-LOAD', status: 'RUNNING' }
      },
      {
        id: 'n_title',
        type: 'text_label',
        name: '蒙科能碳示范园区 · 源网荷储充与热泵数字孪生组态大屏',
        x: 450,
        y: 22,
        width: 580,
        height: 42,
        rotation: 0,
        color: '#0369a1',
        props: {
          code: 'HEADER',
          status: 'RUNNING',
          fontSize: 21,
          subtitle: '实时潮流监测 / 2.5D SVG 矢量组态'
        }
      },
      {
        id: 'n_kpi_clean',
        type: 'data_card',
        name: '绿电自给率',
        x: 40,
        y: 16,
        width: 175,
        height: 74,
        rotation: 0,
        color: '#059669',
        props: {
          code: 'KPI-GREEN',
          status: 'RUNNING',
          activePower: 68.5,
          unit: '%',
          subtitle: '风光绿电占比'
        }
      },
      {
        id: 'n_kpi_carbon',
        type: 'data_card',
        name: '今日减碳量',
        x: 230,
        y: 16,
        width: 175,
        height: 74,
        rotation: 0,
        color: '#0284c7',
        props: {
          code: 'KPI-CO2',
          status: 'RUNNING',
          activePower: 4.82,
          unit: 'tCO₂',
          subtitle: '累计清洁替代'
        }
      },
      {
        id: 'n_grid',
        type: 'grid_source',
        name: '10kV 外部市政电网',
        x: 75,
        y: 132,
        width: 165,
        height: 138,
        rotation: 0,
        color: '#3b82f6',
        props: {
          code: 'GRID-10kV',
          status: 'RUNNING',
          activePower: 520,
          voltage: '10.3kV',
          unit: 'kW',
          loadFactor: 0.42
        }
      },
      {
        id: 'n_dist_room',
        type: 'distribution_room',
        name: '1# 中心配电室',
        x: 300,
        y: 128,
        width: 185,
        height: 145,
        rotation: 0,
        color: '#3b82f6',
        props: {
          code: 'PDS-01',
          status: 'RUNNING',
          ratedPower: 2500,
          activePower: 1515,
          reactivePower: 295,
          voltage: '10kV/0.4kV',
          temperature: 23.8,
          unit: 'kW',
          badgeText: '10kV高压配电室',
          loadFactor: 1.0
        }
      },
      {
        id: 'n_trans',
        type: 'oil_transformer',
        name: '1# 主变压器',
        x: 560,
        y: 130,
        width: 165,
        height: 148,
        rotation: 0,
        color: '#0284c7',
        props: {
          code: 'S13-2000',
          status: 'RUNNING',
          ratedPower: 2000,
          activePower: 1515,
          loadRate: 75.8,
          oilTemp: 51.2,
          voltage: '10/0.4kV',
          unit: 'kVA',
          loadFactor: 1.0
        }
      },
      {
        id: 'n_pv',
        type: 'pv_array',
        name: '屋顶分布式光伏',
        x: 855,
        y: 130,
        width: 175,
        height: 140,
        rotation: 0,
        color: '#f59e0b',
        props: {
          code: 'PV-800kWp',
          status: 'RUNNING',
          ratedPower: 800,
          activePower: 615,
          irradiance: 865,
          dailyEnergy: 3940,
          unit: 'kW',
          badgeText: '单晶硅光伏阵列',
          loadFactor: 0.45
        }
      },
      {
        id: 'n_wind',
        type: 'wind_turbine',
        name: '分散式风电机组',
        x: 1165,
        y: 120,
        width: 165,
        height: 155,
        rotation: 0,
        color: '#06b6d4',
        props: {
          code: 'WT-500kW',
          status: 'RUNNING',
          ratedPower: 500,
          activePower: 380,
          windSpeed: 8.1,
          rpm: 19,
          unit: 'kW',
          badgeText: '永磁直驱风机',
          loadFactor: 0.28
        }
      },
      {
        id: 'n_bus_main',
        type: 'busbar',
        name: '0.4kV 源网荷储智能主母线 (I段)',
        x: 110,
        y: 335,
        width: 1240,
        height: 36,
        rotation: 0,
        color: '#eab308',
        props: {
          code: 'BUS-0.4kV-I',
          status: 'RUNNING',
          voltage: '0.40kV',
          frequency: 50.01,
          unit: 'kV'
        }
      },
      {
        id: 'n_ess',
        type: 'liquid_bess_container',
        name: '液冷储能集装箱',
        x: 56,
        y: 455,
        width: 215,
        height: 145,
        rotation: 0,
        color: '#10b981',
        props: {
          code: 'BESS-1MWh',
          status: 'RUNNING',
          chargeMode: 'DISCHARGE',
          doorOpen: false,
          ratedPower: 500,
          capacity: 1000,
          activePower: 260,
          soc: 78,
          soh: 99,
          clusters: 6,
          modules: 8,
          unit: 'kW',
          badgeText: '储能削峰填谷',
          loadFactor: 0.2
        }
      },
      {
        id: 'n_charger',
        type: 'ev_charger',
        name: '光储超充桩群',
        x: 300,
        y: 455,
        width: 175,
        height: 145,
        rotation: 0,
        color: '#8b5cf6',
        props: {
          code: 'EV-480kW',
          status: 'RUNNING',
          ratedPower: 480,
          activePower: 340,
          activeGuns: 6,
          totalGuns: 8,
          unit: 'kW',
          badgeText: 'V2G智慧充电站',
          loadFactor: 0.25
        }
      },
      {
        id: 'n_heat_pump',
        type: 'heat_pump',
        name: '超低温空气源热泵',
        x: 580,
        y: 455,
        width: 190,
        height: 145,
        rotation: 0,
        color: '#ef4444',
        props: {
          code: 'HP-350kW',
          status: 'RUNNING',
          mode: 'HEATING',
          ratedPower: 350,
          activePower: 225,
          cop: 3.92,
          supplyTemp: 49.2,
          returnTemp: 41.5,
          unit: 'kW',
          badgeText: '磁悬浮热泵机组',
          loadFactor: 0.18
        }
      },
      {
        id: 'n_meter',
        type: 'smart_meter',
        name: '园区总负荷关口表',
        x: 880,
        y: 465,
        width: 165,
        height: 118,
        rotation: 0,
        color: '#0ea5e9',
        props: {
          code: 'DTSD-101',
          status: 'RUNNING',
          activePower: 710,
          reactivePower: 135,
          powerFactor: 0.98,
          unit: 'kW',
          loadFactor: 0.52
        }
      },
      {
        id: 'n_building',
        type: 'building_load',
        name: '园区办公与产线负荷',
        x: 1175,
        y: 455,
        width: 195,
        height: 148,
        rotation: 0,
        color: '#6366f1',
        props: {
          code: 'BLD-A01',
          status: 'RUNNING',
          activePower: 710,
          thermalPower: 520,
          indoorTemp: 23.0,
          unit: 'kW',
          loadFactor: 0.52
        }
      },
      {
        id: 'n_pump',
        type: 'water_pump',
        name: '热网循环泵',
        x: 615,
        y: 675,
        width: 135,
        height: 120,
        rotation: 0,
        color: '#14b8a6',
        props: {
          code: 'WP-01',
          status: 'RUNNING',
          ratedPower: 22.0,
          activePower: 18.5,
          flowRate: 72.4,
          pressure: 0.45,
          unit: 'kW',
          badgeText: '热网循环水泵'
        }
      },
      {
        id: 'n_tank',
        type: 'water_tank',
        name: '相变蓄能水箱',
        x: 890,
        y: 660,
        width: 155,
        height: 138,
        rotation: 0,
        color: '#0284c7',
        props: {
          code: 'TANK-120T',
          status: 'RUNNING',
          level: 82,
          temperature: 47.6,
          volume: 120,
          unit: '%'
        }
      }
    ],
    edges: [
      {
        id: 'e_grid_room',
        source: 'n_grid',
        sourcePort: 'right',
        target: 'n_dist_room',
        targetPort: 'left',
        lineType: 'ortho',
        medium: 'ac',
        color: '#2563eb',
        width: 3,
        animated: true,
        direction: 'forward',
        speed: 'normal',
        label: '10kV进线'
      },
      {
        id: 'e_room_trans',
        source: 'n_dist_room',
        sourcePort: 'right',
        target: 'n_trans',
        targetPort: 'left',
        lineType: 'ortho',
        medium: 'ac',
        color: '#ea580c',
        width: 3,
        animated: true,
        direction: 'forward',
        speed: 'normal',
        label: '高压馈出'
      },
      {
        id: 'e_trans_bus',
        source: 'n_trans',
        sourcePort: 'bottom',
        target: 'n_bus_main',
        targetPort: 'top-2',
        lineType: 'ortho',
        medium: 'ac',
        color: '#d97706',
        width: 3.5,
        animated: true,
        direction: 'forward',
        speed: 'fast',
        label: '主变并网'
      },
      {
        id: 'e_pv_bus',
        source: 'n_pv',
        sourcePort: 'bottom',
        target: 'n_bus_main',
        targetPort: 'top-3',
        lineType: 'ortho',
        medium: 'dc',
        color: '#f59e0b',
        width: 3,
        animated: true,
        direction: 'forward',
        speed: 'fast',
        label: '光伏并网'
      },
      {
        id: 'e_wind_bus',
        source: 'n_wind',
        sourcePort: 'bottom',
        target: 'n_bus_main',
        targetPort: 'top-4',
        lineType: 'ortho',
        medium: 'ac',
        color: '#0891b2',
        width: 3,
        animated: true,
        direction: 'forward',
        speed: 'normal',
        label: '风电并网'
      },
      {
        id: 'e_bus_ess',
        source: 'n_bus_main',
        sourcePort: 'bottom-1',
        target: 'n_ess',
        targetPort: 'top',
        lineType: 'ortho',
        medium: 'dc',
        color: '#10b981',
        width: 3,
        animated: true,
        direction: 'reverse',
        speed: 'normal',
        label: '储能放电'
      },
      {
        id: 'e_bus_ev',
        source: 'n_bus_main',
        sourcePort: 'bottom-2',
        target: 'n_charger',
        targetPort: 'top',
        lineType: 'ortho',
        medium: 'ac',
        color: '#7c3aed',
        width: 3,
        animated: true,
        direction: 'forward',
        speed: 'normal',
        label: '超充供电'
      },
      {
        id: 'e_bus_hp',
        source: 'n_bus_main',
        sourcePort: 'bottom-3',
        target: 'n_heat_pump',
        targetPort: 'top',
        lineType: 'ortho',
        medium: 'ac',
        color: '#dc2626',
        width: 3,
        animated: true,
        direction: 'forward',
        speed: 'normal',
        label: '热泵供电'
      },
      {
        id: 'e_bus_meter',
        source: 'n_bus_main',
        sourcePort: 'bottom-4',
        target: 'n_meter',
        targetPort: 'top',
        lineType: 'ortho',
        medium: 'ac',
        color: '#0284c7',
        width: 3,
        animated: true,
        direction: 'forward',
        speed: 'normal',
        label: '负荷计量'
      },
      {
        id: 'e_meter_bld',
        source: 'n_meter',
        sourcePort: 'right',
        target: 'n_building',
        targetPort: 'left',
        lineType: 'ortho',
        medium: 'ac',
        color: '#4f46e5',
        width: 3,
        animated: true,
        direction: 'forward',
        speed: 'normal',
        label: '电力输送'
      },
      {
        id: 'e_hp_pump',
        source: 'n_heat_pump',
        sourcePort: 'bottom',
        target: 'n_pump',
        targetPort: 'top',
        lineType: 'ortho',
        medium: 'hot_water',
        color: '#e11d48',
        width: 4,
        animated: true,
        direction: 'forward',
        speed: 'fast',
        label: '49℃供水'
      },
      {
        id: 'e_pump_tank',
        source: 'n_pump',
        sourcePort: 'right',
        target: 'n_tank',
        targetPort: 'left',
        lineType: 'ortho',
        medium: 'hot_water',
        color: '#e11d48',
        width: 4,
        animated: true,
        direction: 'forward',
        speed: 'fast',
        label: '蓄热循环'
      },
      {
        id: 'e_tank_bld',
        source: 'n_tank',
        sourcePort: 'right',
        target: 'n_building',
        targetPort: 'bottom',
        lineType: 'ortho',
        medium: 'hot_water',
        color: '#0284c7',
        width: 4,
        animated: true,
        direction: 'forward',
        speed: 'normal',
        label: '暖通供能管道'
      }
    ]
  },
  {
    id: 'substation_primary',
    name: '模板2：10kV 配电室单母线分段一次接线组态图',
    description: '标准配电室高压进线、断路器分合闸控制、主变、PCS变流器与分段母线拓扑',
    canvas: {
      title: '10kV 配电室一次主接线监控大屏',
      width: 1480,
      height: 880,
      theme: 'light',
      bgColor: '#ffffff',
      showGrid: true,
      gridSize: 20
    },
    nodes: [
      { id: 'pz1', type: 'zone_platform', name: '10kV 高压进线与变配电区', x: 180, y: 78, width: 1120, height: 325, rotation: 0, color: '#3b82f6', props: { code: 'Z-HV', status: 'RUNNING' } },
      { id: 'pz2', type: 'zone_platform', name: '0.4kV 低压馈出与光储超充回路', x: 110, y: 520, width: 1260, height: 310, rotation: 0, color: '#d97706', props: { code: 'Z-LV', status: 'RUNNING' } },
      { id: 'p_title', type: 'text_label', name: '10kV 智能配电室一次主接线监控图', x: 460, y: 18, width: 560, height: 40, rotation: 0, color: '#0369a1', props: { code: 'HDR', status: 'RUNNING', fontSize: 21 } },
      {
        id: 'p_grid',
        type: 'grid_source',
        name: '10kV 专线电源',
        x: 260,
        y: 96,
        width: 170,
        height: 140,
        rotation: 0,
        color: '#3b82f6',
        props: { code: 'LINE-101', status: 'RUNNING', activePower: 1620, voltage: '10.4kV', unit: 'kW' }
      },
      {
        id: 'p_room',
        type: 'distribution_room',
        name: '中心10kV配电室',
        x: 1020,
        y: 96,
        width: 195,
        height: 148,
        rotation: 0,
        color: '#3b82f6',
        props: { code: 'ROOM-10kV', status: 'RUNNING', activePower: 1620, voltage: '10kV', temperature: 22.0, unit: 'kW', badgeText: '无人值守配电室' }
      },
      {
        id: 'p_qf_main',
        type: 'sym_qf',
        name: '10kV进线断路器',
        x: 685,
        y: 112,
        width: 136,
        height: 104,
        rotation: 0,
        color: '#334155',
        props: { code: 'QF-100', symbolCode: 'QF', status: 'RUNNING', orientation: 'vertical', showLabel: true, voltage: '10kV', current: 96.5, unit: 'A' }
      },
      {
        id: 'p_trans1',
        type: 'oil_transformer',
        name: '1# 油浸式变压器',
        x: 658,
        y: 256,
        width: 165,
        height: 148,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'T1-2000kVA', status: 'RUNNING', activePower: 1620, loadRate: 81.0, oilTemp: 54.0, voltage: '10/0.4kV', unit: 'kVA' }
      },
      {
        id: 'p_bus',
        type: 'busbar',
        name: '0.4kV 低压配电主母线',
        x: 180,
        y: 440,
        width: 1120,
        height: 36,
        rotation: 0,
        color: '#eab308',
        props: { code: 'BUS-0.4kV', status: 'RUNNING', voltage: '0.40kV', frequency: 50.0, unit: 'kV' }
      },
      {
        id: 'p_qf_pv',
        type: 'sym_qf',
        name: '光伏并网开关',
        x: 230,
        y: 536,
        width: 136,
        height: 104,
        rotation: 0,
        color: '#334155',
        props: { code: 'QF-PV', symbolCode: 'QF', status: 'RUNNING', orientation: 'vertical', showLabel: true, voltage: '0.4kV', current: 610, unit: 'A' }
      },
      {
        id: 'p_pv',
        type: 'pv_array',
        name: '厂区光伏阵列',
        x: 210,
        y: 672,
        width: 175,
        height: 142,
        rotation: 0,
        color: '#f59e0b',
        props: { code: 'PV-01', status: 'RUNNING', activePower: 420, irradiance: 790, unit: 'kW', badgeText: '低压并网光伏' }
      },
      {
        id: 'p_pcs',
        type: 'string_inverter',
        name: '储能双向变流器',
        x: 578,
        y: 530,
        width: 118,
        height: 126,
        rotation: 0,
        color: '#f97316',
        props: { code: 'PCS-500', status: 'RUNNING', dcPower: 183, activePower: 180, efficiency: 98.5, unit: 'kW' }
      },
      {
        id: 'p_ess',
        type: 'ci_ess_cabinet',
        name: '工商业储能一体柜',
        x: 560,
        y: 668,
        width: 155,
        height: 158,
        rotation: 0,
        color: '#10b981',
        props: {
          code: 'ESS-01',
          status: 'RUNNING',
          chargeMode: 'CHARGE',
          doorOpen: false,
          ratedPower: 180,
          capacity: 380,
          activePower: 180,
          soc: 64,
          modules: 5,
          unit: 'kW',
          badgeText: '工商业储能柜'
        }
      },
      {
        id: 'p_meter',
        type: 'smart_meter',
        name: '超充关口电表',
        x: 840,
        y: 548,
        width: 165,
        height: 115,
        rotation: 0,
        color: '#0ea5e9',
        props: { code: 'PM-EV', status: 'RUNNING', activePower: 290, powerFactor: 0.99, unit: 'kW' }
      },
      {
        id: 'p_ev',
        type: 'ev_charger',
        name: '直流超充站群',
        x: 835,
        y: 676,
        width: 175,
        height: 142,
        rotation: 0,
        color: '#8b5cf6',
        props: { code: 'EV-01', status: 'RUNNING', activePower: 290, activeGuns: 5, totalGuns: 8, unit: 'kW', badgeText: '直流快充群' }
      },
      {
        id: 'p_bld',
        type: 'building_load',
        name: '车间生产总负荷',
        x: 1120,
        y: 625,
        width: 190,
        height: 148,
        rotation: 0,
        color: '#6366f1',
        props: { code: 'LOAD-M1', status: 'RUNNING', activePower: 1090, thermalPower: 260, indoorTemp: 23.2, unit: 'kW' }
      }
    ],
    edges: [
      { id: 'pe1', source: 'p_grid', sourcePort: 'right', target: 'p_qf_main', targetPort: 'left', lineType: 'ortho', medium: 'ac', color: '#2563eb', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '10kV进线' },
      { id: 'pe2', source: 'p_room', sourcePort: 'left', target: 'p_qf_main', targetPort: 'right', lineType: 'ortho', medium: 'signal', color: '#64748b', width: 2.5, animated: true, direction: 'forward', speed: 'slow', label: '配电室遥信' },
      { id: 'pe3', source: 'p_qf_main', sourcePort: 'bottom', target: 'p_trans1', targetPort: 'top', lineType: 'ortho', medium: 'ac', color: '#ea580c', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '高压柜馈出' },
      { id: 'pe4', source: 'p_trans1', sourcePort: 'bottom', target: 'p_bus', targetPort: 'top-3', lineType: 'ortho', medium: 'ac', color: '#d97706', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '0.4kV总进线' },
      { id: 'pe5', source: 'p_pv', sourcePort: 'top', target: 'p_qf_pv', targetPort: 'bottom', lineType: 'ortho', medium: 'ac', color: '#f59e0b', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '光伏发电' },
      { id: 'pe6', source: 'p_qf_pv', sourcePort: 'top', target: 'p_bus', targetPort: 'bottom-1', lineType: 'ortho', medium: 'ac', color: '#f59e0b', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '并网送电' },
      { id: 'pe7', source: 'p_bus', sourcePort: 'bottom-2', target: 'p_pcs', targetPort: 'top', lineType: 'ortho', medium: 'ac', color: '#10b981', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '交流输入' },
      { id: 'pe8', source: 'p_pcs', sourcePort: 'bottom', target: 'p_ess', targetPort: 'top', lineType: 'ortho', medium: 'dc', color: '#f59e0b', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '直流充电' },
      { id: 'pe9', source: 'p_bus', sourcePort: 'bottom-4', target: 'p_meter', targetPort: 'top', lineType: 'ortho', medium: 'ac', color: '#7c3aed', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '计量馈线' },
      { id: 'pe10', source: 'p_meter', sourcePort: 'bottom', target: 'p_ev', targetPort: 'top', lineType: 'ortho', medium: 'dc', color: '#8b5cf6', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '超充供电' },
      { id: 'pe11', source: 'p_bus', sourcePort: 'bottom-5', target: 'p_bld', targetPort: 'top', lineType: 'ortho', medium: 'ac', color: '#4f46e5', width: 3.5, animated: true, direction: 'forward', speed: 'fast', label: '主生产供电' }
    ]
  },
  {
    id: 'hvac_heatpump',
    name: '模板3：热泵冷热联供与分集水器水力组态图（含开关阀）',
    description: '包含双台空气源热泵、热泵电动开关阀、循环泵、板式换热器、蓄能水箱、供水分水器、回水集水器及末端建筑环路',
    canvas: {
      title: '清洁能源热泵供暖与分集水器水力平衡组态图',
      width: 1480,
      height: 880,
      theme: 'light',
      bgColor: '#ffffff',
      showGrid: true,
      gridSize: 20
    },
    nodes: [
      { id: 'hz1', type: 'zone_platform', name: '热源站 · 空气源热泵与开关阀群', x: 36, y: 100, width: 410, height: 470, rotation: 0, color: '#ef4444', props: { code: 'HZ-HP', status: 'RUNNING' } },
      { id: 'hz2', type: 'zone_platform', name: '机房核心 · 换热与蓄能水力站', x: 470, y: 100, width: 455, height: 730, rotation: 0, color: '#0ea5e9', props: { code: 'HZ-CORE', status: 'RUNNING' } },
      { id: 'hz3', type: 'zone_platform', name: '分集水分配区 · 末端供回水环路', x: 950, y: 100, width: 495, height: 730, rotation: 0, color: '#6366f1', props: { code: 'HZ-DIST', status: 'RUNNING' } },
      { id: 'h_title', type: 'text_label', name: '热泵冷热联供 · 开关阀与分集水器水力监控组态图', x: 420, y: 20, width: 640, height: 40, rotation: 0, color: '#e11d48', props: { code: 'HDR', status: 'RUNNING', fontSize: 21 } },
      {
        id: 'h_hp1',
        type: 'heat_pump',
        name: '1# 变频空气源热泵',
        x: 56,
        y: 132,
        width: 185,
        height: 142,
        rotation: 0,
        color: '#ef4444',
        props: { code: 'HP-101', status: 'RUNNING', activePower: 185, cop: 3.95, supplyTemp: 50.2, returnTemp: 42.0, unit: 'kW', badgeText: '主供热热泵' }
      },
      {
        id: 'h_kv1',
        type: 'onoff_valve',
        name: '1#热泵开关阀',
        x: 292,
        y: 152,
        width: 122,
        height: 105,
        rotation: 0,
        color: '#22c55e',
        props: { code: 'KV-101', status: 'RUNNING' }
      },
      {
        id: 'h_hp2',
        type: 'heat_pump',
        name: '2# 变频空气源热泵',
        x: 56,
        y: 382,
        width: 185,
        height: 142,
        rotation: 0,
        color: '#ef4444',
        props: { code: 'HP-102', status: 'RUNNING', activePower: 172, cop: 3.88, supplyTemp: 49.6, returnTemp: 41.8, unit: 'kW', badgeText: '辅供热热泵' }
      },
      {
        id: 'h_kv2',
        type: 'onoff_valve',
        name: '2#热泵开关阀',
        x: 292,
        y: 402,
        width: 122,
        height: 105,
        rotation: 0,
        color: '#22c55e',
        props: { code: 'KV-102', status: 'RUNNING' }
      },
      {
        id: 'h_ct',
        type: 'cooling_tower',
        name: '夏季散热冷却塔',
        x: 130,
        y: 635,
        width: 180,
        height: 145,
        rotation: 0,
        color: '#06b6d4',
        props: {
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
        id: 'h_pump1',
        type: 'water_pump',
        name: '一次侧循环泵',
        x: 495,
        y: 268,
        width: 135,
        height: 120,
        rotation: 0,
        color: '#14b8a6',
        props: { code: 'P-101', status: 'RUNNING', ratedPower: 22.0, activePower: 15.0, flowRate: 85.0, pressure: 0.48, unit: 'kW', badgeText: '一次侧循环泵' }
      },
      {
        id: 'h_hx',
        type: 'heat_exchanger',
        name: '板式换热器',
        x: 710,
        y: 138,
        width: 180,
        height: 142,
        rotation: 0,
        color: '#f97316',
        props: { code: 'HE-101', status: 'RUNNING', activePower: 640, primaryTemp: 50.0, secondaryTemp: 47.5, unit: 'kW' }
      },
      {
        id: 'h_tank',
        type: 'water_tank',
        name: '相变蓄能热水箱',
        x: 722,
        y: 375,
        width: 158,
        height: 142,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'TK-200T', status: 'RUNNING', level: 86, temperature: 48.9, volume: 200, unit: '%' }
      },
      {
        id: 'h_sensor_sup',
        type: 'sensor_node',
        name: '供水总管温度',
        x: 505,
        y: 145,
        width: 142,
        height: 52,
        rotation: 0,
        color: '#fb7185',
        props: { code: 'TT-SUP', status: 'RUNNING', activePower: 49.8, unit: '℃' }
      },
      {
        id: 'h_pump2',
        type: 'water_pump',
        name: '二次变频循环泵',
        x: 505,
        y: 635,
        width: 135,
        height: 120,
        rotation: 0,
        color: '#14b8a6',
        props: { code: 'P-201', status: 'RUNNING', ratedPower: 22.0, activePower: 18.5, flowRate: 92.0, pressure: 0.44, unit: 'kW', badgeText: '二次变频循环泵' }
      },
      {
        id: 'h_manifold_sup',
        type: 'manifold',
        name: '供水分水器 (3路)',
        x: 1020,
        y: 155,
        width: 340,
        height: 76,
        rotation: 0,
        color: '#fb7185',
        props: { code: 'HDR-SUP', status: 'RUNNING', temperature: 47.5, pressure: 0.46, branches: 3, unit: '℃' }
      },
      {
        id: 'h_valve_b1',
        type: 'onoff_valve',
        name: '办公楼支路开关阀',
        x: 985,
        y: 300,
        width: 122,
        height: 105,
        rotation: 0,
        color: '#22c55e',
        props: { code: 'KV-B1', status: 'RUNNING' }
      },
      {
        id: 'h_valve_b2',
        type: 'valve',
        name: '厂房支路调节阀',
        x: 1255,
        y: 300,
        width: 120,
        height: 102,
        rotation: 0,
        color: '#22c55e',
        props: { code: 'YV-B2', status: 'RUNNING', opening: 85, unit: '%' }
      },
      {
        id: 'h_bld1',
        type: 'building_load',
        name: '1# 综合办公楼',
        x: 970,
        y: 465,
        width: 185,
        height: 145,
        rotation: 0,
        color: '#6366f1',
        props: { code: 'BLD-1', status: 'RUNNING', activePower: 195, thermalPower: 740, indoorTemp: 22.8, unit: 'kW' }
      },
      {
        id: 'h_bld2',
        type: 'building_load',
        name: '2# 研发车间',
        x: 1225,
        y: 465,
        width: 185,
        height: 145,
        rotation: 0,
        color: '#6366f1',
        props: { code: 'BLD-2', status: 'RUNNING', activePower: 162, thermalPower: 640, indoorTemp: 21.5, unit: 'kW' }
      },
      {
        id: 'h_manifold_ret',
        type: 'manifold',
        name: '回水集水器 (3路)',
        x: 1020,
        y: 685,
        width: 340,
        height: 76,
        rotation: 0,
        color: '#38bdf8',
        props: { code: 'HDR-RET', status: 'RUNNING', temperature: 41.2, pressure: 0.38, branches: 3, unit: '℃' }
      }
    ],
    edges: [
      { id: 'he1', source: 'h_hp1', sourcePort: 'right', target: 'h_kv1', targetPort: 'left', lineType: 'ortho', medium: 'hot_water', color: '#e11d48', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '50.2℃出水' },
      { id: 'he2', source: 'h_kv1', sourcePort: 'right', target: 'h_pump1', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', color: '#e11d48', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '' },
      { id: 'he3', source: 'h_hp2', sourcePort: 'right', target: 'h_kv2', targetPort: 'left', lineType: 'ortho', medium: 'hot_water', color: '#e11d48', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '49.6℃出水' },
      { id: 'he4', source: 'h_kv2', sourcePort: 'right', target: 'h_pump1', targetPort: 'bottom', lineType: 'ortho', medium: 'hot_water', color: '#e11d48', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '' },
      { id: 'he5', source: 'h_pump1', sourcePort: 'right', target: 'h_hx', targetPort: 'left', lineType: 'ortho', medium: 'hot_water', color: '#e11d48', width: 4.5, animated: true, direction: 'forward', speed: 'fast', label: '一次热源水' },
      { id: 'he6', source: 'h_hx', sourcePort: 'bottom', target: 'h_tank', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', color: '#f43f5e', width: 4.5, animated: true, direction: 'forward', speed: 'normal', label: '蓄能换热' },
      { id: 'he7', source: 'h_hx', sourcePort: 'right', target: 'h_manifold_sup', targetPort: 'left', lineType: 'ortho', medium: 'hot_water', color: '#f43f5e', width: 4.5, animated: true, direction: 'forward', speed: 'fast', label: '二次供水总管' },
      { id: 'he8', source: 'h_manifold_sup', sourcePort: 'bottom-1', target: 'h_valve_b1', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', color: '#f43f5e', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '支路1' },
      { id: 'he9', source: 'h_manifold_sup', sourcePort: 'bottom-3', target: 'h_valve_b2', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', color: '#f43f5e', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '支路2' },
      { id: 'he10', source: 'h_valve_b1', sourcePort: 'bottom', target: 'h_bld1', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', color: '#f43f5e', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '47.5℃供暖' },
      { id: 'he11', source: 'h_valve_b2', sourcePort: 'bottom', target: 'h_bld2', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', color: '#f43f5e', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '47.5℃供暖' },
      { id: 'he12', source: 'h_bld1', sourcePort: 'bottom', target: 'h_manifold_ret', targetPort: 'top-1', lineType: 'ortho', medium: 'cold_water', color: '#0284c7', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '回水1' },
      { id: 'he13', source: 'h_bld2', sourcePort: 'bottom', target: 'h_manifold_ret', targetPort: 'top-3', lineType: 'ortho', medium: 'cold_water', color: '#0284c7', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '回水2' },
      { id: 'he14', source: 'h_manifold_ret', sourcePort: 'left', target: 'h_pump2', targetPort: 'right', lineType: 'ortho', medium: 'cold_water', color: '#0284c7', width: 4, animated: true, direction: 'forward', speed: 'normal', label: '41.2℃总回水' },
      { id: 'he15', source: 'h_pump2', sourcePort: 'top', target: 'h_tank', targetPort: 'left', lineType: 'ortho', medium: 'cold_water', color: '#0284c7', width: 4, animated: true, direction: 'forward', speed: 'normal', label: '回水加压循环' },
      { id: 'he16', source: 'h_ct', sourcePort: 'right', target: 'h_pump2', targetPort: 'left', lineType: 'ortho', medium: 'cold_water', color: '#0891b2', width: 3, animated: false, direction: 'forward', speed: 'normal', label: '夏季冷却备用' }
    ]
  },
  {
    id: 'pv_ess_ev_station',
    name: '模板4：风光储充一体化光储超充站独立组态图',
    description: '光伏阵列 + 分散风电 + 双向PCS + 液冷储能舱 + 直流超充站 + 智能配电室完整风光储充微网',
    canvas: {
      title: '风光储充一体化绿色微电网能源站',
      width: 1480,
      height: 860,
      theme: 'light',
      bgColor: '#ffffff',
      showGrid: true,
      gridSize: 20
    },
    nodes: [
      { id: 's_z1', type: 'zone_platform', name: '清洁发电直流汇流区', x: 50, y: 110, width: 540, height: 220, rotation: 0, color: '#f59e0b', props: { code: 'SZ-1', status: 'RUNNING' } },
      { id: 's_z2', type: 'zone_platform', name: '储能变流与配电枢纽', x: 640, y: 110, width: 780, height: 220, rotation: 0, color: '#10b981', props: { code: 'SZ-2', status: 'RUNNING' } },
      { id: 's_z3', type: 'zone_platform', name: '光储超充服务终端区', x: 50, y: 470, width: 1370, height: 320, rotation: 0, color: '#8b5cf6', props: { code: 'SZ-3', status: 'RUNNING' } },
      { id: 's_title', type: 'text_label', name: '风光储充一体化智慧超充微网组态监控图', x: 460, y: 20, width: 560, height: 40, rotation: 0, color: '#059669', props: { code: 'HDR', status: 'RUNNING', fontSize: 21 } },
      { id: 's_pv', type: 'pv_array', name: '车棚光伏阵列', x: 80, y: 145, width: 175, height: 142, rotation: 0, color: '#f59e0b', props: { code: 'PV-600kWp', status: 'RUNNING', ratedPower: 600, activePower: 485, irradiance: 890, dailyEnergy: 3120, unit: 'kW' } },
      { id: 's_wind', type: 'wind_turbine', name: '园区微风发电', x: 350, y: 135, width: 165, height: 155, rotation: 0, color: '#06b6d4', props: { code: 'WT-200kW', status: 'RUNNING', ratedPower: 200, activePower: 145, windSpeed: 7.4, rpm: 21, unit: 'kW' } },
      { id: 's_pcs', type: 'string_inverter', name: '光储一体变流器', x: 695, y: 150, width: 124, height: 132, rotation: 0, color: '#f97316', props: { code: 'PCS-800', status: 'RUNNING', dcPower: 640, activePower: 630, efficiency: 98.6, unit: 'kW' } },
      {
        id: 's_ess',
        type: 'liquid_bess_container',
        name: '2MWh 液冷储能集装箱',
        x: 916,
        y: 145,
        width: 220,
        height: 145,
        rotation: 0,
        color: '#10b981',
        props: {
          code: 'BESS-2MWh',
          status: 'RUNNING',
          chargeMode: 'DISCHARGE',
          doorOpen: false,
          ratedPower: 1000,
          capacity: 2000,
          activePower: 380,
          soc: 81,
          soh: 99,
          clusters: 6,
          modules: 8,
          unit: 'kW',
          badgeText: '5MWh全液冷架构'
        }
      },
      { id: 's_room', type: 'distribution_room', name: '微网箱式配电室', x: 1185, y: 142, width: 195, height: 148, rotation: 0, color: '#3b82f6', props: { code: 'PDS-EV', status: 'RUNNING', activePower: 1010, reactivePower: 120, voltage: '10kV/0.4kV', temperature: 25.0, unit: 'kW', badgeText: '箱式变电站' } },
      { id: 's_bus', type: 'busbar', name: '750V 直流光储超充母线', x: 120, y: 385, width: 1220, height: 36, rotation: 0, color: '#eab308', props: { code: 'DC-750V', status: 'RUNNING', voltage: '750V DC', unit: 'V' } },
      { id: 's_ev1', type: 'ev_charger', name: '1# 液冷超充区 (600kW)', x: 140, y: 530, width: 185, height: 148, rotation: 0, color: '#8b5cf6', props: { code: 'EV-600A', status: 'RUNNING', ratedPower: 600, activePower: 420, activeGuns: 6, totalGuns: 8, unit: 'kW' } },
      { id: 's_ev2', type: 'ev_charger', name: '2# 直流快充区 (480kW)', x: 520, y: 530, width: 185, height: 148, rotation: 0, color: '#8b5cf6', props: { code: 'EV-480B', status: 'RUNNING', ratedPower: 480, activePower: 310, activeGuns: 5, totalGuns: 8, unit: 'kW' } },
      { id: 's_meter', type: 'smart_meter', name: '微网防逆流关口表', x: 880, y: 545, width: 170, height: 120, rotation: 0, color: '#0ea5e9', props: { code: 'PM-NET', status: 'RUNNING', activePower: 185, powerFactor: 0.99, unit: 'kW' } },
      { id: 's_grid', type: 'grid_source', name: '10kV 市电并网点', x: 1170, y: 530, width: 175, height: 145, rotation: 0, color: '#3b82f6', props: { code: 'GRID-10kV', status: 'RUNNING', activePower: 185, voltage: '10.2kV', unit: 'kW' } }
    ],
    edges: [
      { id: 'se1', source: 's_pv', sourcePort: 'bottom', target: 's_bus', targetPort: 'top-1', lineType: 'ortho', medium: 'dc', color: '#f59e0b', width: 3.5, animated: true, direction: 'forward', speed: 'fast', label: '光伏发电' },
      { id: 'se2', source: 's_wind', sourcePort: 'bottom', target: 's_bus', targetPort: 'top-2', lineType: 'ortho', medium: 'dc', color: '#0891b2', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '风电整流汇入' },
      { id: 'se3', source: 's_pcs', sourcePort: 'bottom', target: 's_bus', targetPort: 'top-3', lineType: 'ortho', medium: 'dc', color: '#0284c7', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '直流稳压' },
      { id: 'se4', source: 's_ess', sourcePort: 'left', target: 's_pcs', targetPort: 'right', lineType: 'ortho', medium: 'dc', color: '#10b981', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '储能放电' },
      { id: 'se5', source: 's_room', sourcePort: 'bottom', target: 's_bus', targetPort: 'top-4', lineType: 'ortho', medium: 'ac', color: '#2563eb', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '配电室供电' },
      { id: 'se6', source: 's_bus', sourcePort: 'bottom-1', target: 's_ev1', targetPort: 'top', lineType: 'ortho', medium: 'dc', color: '#7c3aed', width: 3.5, animated: true, direction: 'forward', speed: 'fast', label: '超充馈线1' },
      { id: 'se7', source: 's_bus', sourcePort: 'bottom-3', target: 's_ev2', targetPort: 'top', lineType: 'ortho', medium: 'dc', color: '#7c3aed', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '快充馈线2' },
      { id: 'se8', source: 's_bus', sourcePort: 'bottom-4', target: 's_meter', targetPort: 'top', lineType: 'ortho', medium: 'ac', color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '网侧计量' },
      { id: 'se9', source: 's_meter', sourcePort: 'right', target: 's_grid', targetPort: 'left', lineType: 'ortho', medium: 'ac', color: '#2563eb', width: 3, animated: true, direction: 'reverse', speed: 'normal', label: '余电/补电' }
    ]
  },
  {
    id: 'pv_scada_pro',
    name: '模板5：分布式光伏并网发电监控组态 (PV-SCADA 工程版)',
    description: '高密度工业工程版：含双光伏组串、直流汇流箱、并网逆变器4行遥测、横置QF断路器、竖向380V发光母线、双向关口表及碳减排统计栏',
    canvas: {
      title: '分布式光伏并网发电系统监控组态 (PV-SCADA)',
      width: 1480,
      height: 880,
      theme: 'light',
      bgColor: '#ffffff',
      showGrid: true,
      gridSize: 20
    },
    nodes: [
      {
        id: 'pv_top_bar',
        type: 'header_banner',
        name: '分布式光伏并网发电系统监控组态 (PV-SCADA)',
        x: 35,
        y: 18,
        width: 1410,
        height: 58,
        rotation: 0,
        color: '#d97706',
        props: {
          code: 'TOP-HUD',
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
        id: 'pv_z_dc',
        type: 'zone_platform',
        name: 'DC 直流汇流发电区',
        x: 35,
        y: 112,
        width: 470,
        height: 640,
        rotation: 0,
        color: '#d97706',
        props: { code: 'Z-DC', status: 'RUNNING' }
      },
      {
        id: 'pv_z_ac',
        type: 'zone_platform',
        name: 'AC 并网逆变与 380V 主母线区',
        x: 530,
        y: 112,
        width: 455,
        height: 640,
        rotation: 0,
        color: '#16a34a',
        props: { code: 'Z-AC', status: 'RUNNING' }
      },
      {
        id: 'pv_z_grid',
        type: 'zone_platform',
        name: '余电上网与自发自用消纳区',
        x: 1010,
        y: 112,
        width: 435,
        height: 640,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'Z-GRID', status: 'RUNNING' }
      },
      {
        id: 'pv_a1',
        type: 'pv_array',
        name: '1# 屋顶光伏阵列 (PV-A)',
        x: 65,
        y: 148,
        width: 195,
        height: 155,
        rotation: 0,
        color: '#f59e0b',
        props: { code: 'PV-A', status: 'RUNNING', ratedPower: 250, activePower: 195.0, irradiance: 865, dailyEnergy: 920, unit: 'kW' }
      },
      {
        id: 'pv_a2',
        type: 'pv_array',
        name: '2# 车棚光伏阵列 (PV-B)',
        x: 65,
        y: 455,
        width: 195,
        height: 155,
        rotation: 0,
        color: '#f59e0b',
        props: { code: 'PV-B', status: 'RUNNING', ratedPower: 250, activePower: 198.5, irradiance: 865, dailyEnergy: 922, unit: 'kW' }
      },
      {
        id: 'pv_comb',
        type: 'busbar_v',
        name: '直流汇流母排',
        x: 388,
        y: 300,
        width: 44,
        height: 152,
        rotation: 0,
        color: '#f59e0b',
        props: { code: 'DC-BUS', status: 'RUNNING', voltage: '700V DC', unit: 'V' }
      },
      {
        id: 'pv_inv',
        type: 'string_inverter',
        name: '并网逆变器 (INV)',
        x: 570,
        y: 280,
        width: 152,
        height: 170,
        rotation: 0,
        color: '#16a34a',
        props: {
          code: 'INV-400K',
          status: 'RUNNING',
          dcPower: 393.5,
          activePower: 386.4,
          efficiency: 98.2,
          dailyEnergy: 1842.6,
          unit: 'kW'
        }
      },
      {
        id: 'pv_qf1',
        type: 'sym_qf',
        name: '并网开关 QF1',
        x: 765,
        y: 274,
        width: 132,
        height: 98,
        rotation: 0,
        color: '#334155',
        props: { code: 'QF1', symbolCode: 'QF', status: 'RUNNING', orientation: 'horizontal', showLabel: true, voltage: '0.4kV' }
      },
      {
        id: 'pv_ac_meter',
        type: 'telemetry_panel',
        name: '光伏并网计量表',
        x: 760,
        y: 415,
        width: 165,
        height: 140,
        rotation: 0,
        color: '#16a34a',
        props: {
          code: 'M-PV',
          status: 'RUNNING',
          rows: [
            { label: 'Uab/Ubc', value: '398.5 V', color: '#16a34a' },
            { label: '三相电流', value: '562.0 A', color: '#16a34a' },
            { label: '功率因数', value: '0.998', color: '#16a34a' },
            { label: '防孤岛保护', value: '投入', color: '#0284c7' }
          ]
        }
      },
      {
        id: 'pv_bus_v',
        type: 'busbar_v',
        name: 'AC 380V 主母线',
        x: 925,
        y: 165,
        width: 42,
        height: 515,
        rotation: 0,
        color: '#16a34a',
        props: { code: 'BUS-380V', status: 'RUNNING', voltage: '380V/50Hz' }
      },
      {
        id: 'pv_qf2',
        type: 'sym_qf',
        name: '关口开关 QF2',
        x: 1020,
        y: 180,
        width: 132,
        height: 98,
        rotation: 0,
        color: '#334155',
        props: { code: 'QF2', symbolCode: 'QF', status: 'RUNNING', orientation: 'horizontal', showLabel: true, voltage: '0.4kV' }
      },
      {
        id: 'pv_pcc',
        type: 'telemetry_panel',
        name: '双向关口电表 (PCC)',
        x: 1030,
        y: 300,
        width: 185,
        height: 135,
        rotation: 0,
        color: '#0284c7',
        props: {
          code: 'PCC-M',
          status: 'RUNNING',
          rows: [
            { label: '当前状态', value: '余电上网', color: '#0284c7' },
            { label: '上网功率', value: '-141.4 kW', color: '#0284c7' },
            { label: '电网频率', value: '50.02 Hz', color: '#16a34a' },
            { label: '双向计量', value: '正常', color: '#d97706' }
          ]
        }
      },
      {
        id: 'pv_trans',
        type: 'oil_transformer',
        name: '10/0.4kV 专变',
        x: 1188,
        y: 150,
        width: 138,
        height: 124,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'T-10kV', status: 'RUNNING', activePower: 141.4, loadRate: 28, oilTemp: 44.5, voltage: '10/0.4kV', unit: 'kVA' }
      },
      {
        id: 'pv_grid',
        type: 'grid_source',
        name: '10kV 公共电网',
        x: 1315,
        y: 285,
        width: 125,
        height: 125,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'GRID-10kV', status: 'RUNNING', activePower: 141.4, voltage: '10.2kV', unit: 'kW' }
      },
      {
        id: 'pv_qf3',
        type: 'sym_qf',
        name: '负荷总开 QF3',
        x: 1020,
        y: 514,
        width: 132,
        height: 98,
        rotation: 0,
        color: '#334155',
        props: { code: 'QF3', symbolCode: 'QF', status: 'RUNNING', orientation: 'horizontal', showLabel: true, voltage: '0.4kV' }
      },
      {
        id: 'pv_bld',
        type: 'building_load',
        name: '大楼内部负荷 (自发自用)',
        x: 1205,
        y: 485,
        width: 195,
        height: 155,
        rotation: 0,
        color: '#16a34a',
        props: { code: 'LOAD-BLD', status: 'RUNNING', activePower: 245.0, thermalPower: 162.5, indoorTemp: 23.0, unit: 'kW' }
      },
      {
        id: 'pv_bottom_bar',
        type: 'header_banner',
        name: '当日电量与减排',
        x: 35,
        y: 785,
        width: 1410,
        height: 58,
        rotation: 0,
        color: '#16a34a',
        props: {
          code: 'BTM-HUD',
          status: 'RUNNING',
          showTitle: false,
          items: [
            { label: '今日发电量', value: '1,842.6 kWh', color: '#16a34a' },
            { label: '今日自发自用', value: '1,168.2 kWh', color: '#d97706' },
            { label: '今日上网电量', value: '674.4 kWh', color: '#0284c7' },
            { label: '今日下网购电', value: '128.0 kWh', color: '#dc2626' },
            { label: '减排 CO₂', value: '1.45 吨', color: '#16a34a' }
          ]
        }
      }
    ],
    edges: [
      { id: 'pve1', source: 'pv_a1', sourcePort: 'right', target: 'pv_comb', targetPort: 'top', lineType: 'ortho', medium: 'dc', color: '#f59e0b', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '685.2V' },
      { id: 'pve2', source: 'pv_a2', sourcePort: 'right', target: 'pv_comb', targetPort: 'bottom', lineType: 'ortho', medium: 'dc', color: '#f59e0b', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '678.0V' },
      { id: 'pve3', source: 'pv_comb', sourcePort: 'right-2', target: 'pv_inv', targetPort: 'left', lineType: 'ortho', medium: 'dc', color: '#ea580c', width: 4.5, animated: true, direction: 'forward', speed: 'fast', label: '直流汇流' },
      { id: 'pve4', source: 'pv_inv', sourcePort: 'right', target: 'pv_qf1', targetPort: 'left', lineType: 'ortho', medium: 'ac', color: '#16a34a', width: 4, animated: true, direction: 'forward', speed: 'fast', label: 'AC输出' },
      { id: 'pve5', source: 'pv_qf1', sourcePort: 'right', target: 'pv_bus_v', targetPort: 'left-2', lineType: 'ortho', medium: 'ac', color: '#16a34a', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '并网' },
      { id: 'pve6', source: 'pv_bus_v', sourcePort: 'right-1', target: 'pv_qf2', targetPort: 'left', lineType: 'ortho', medium: 'ac', color: '#0284c7', width: 4, animated: true, direction: 'forward', speed: 'normal', label: '余电上网' },
      { id: 'pve7', source: 'pv_qf2', sourcePort: 'right', target: 'pv_trans', targetPort: 'left', lineType: 'ortho', medium: 'ac', color: '#0284c7', width: 4, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 'pve8', source: 'pv_trans', sourcePort: 'right', target: 'pv_grid', targetPort: 'top', lineType: 'ortho', medium: 'ac', color: '#0284c7', width: 4, animated: true, direction: 'forward', speed: 'normal', label: '10kV上网' },
      { id: 'pve9', source: 'pv_bus_v', sourcePort: 'right-3', target: 'pv_qf3', targetPort: 'left', lineType: 'ortho', medium: 'ac', color: '#16a34a', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '自用馈线' },
      { id: 'pve10', source: 'pv_qf3', sourcePort: 'right', target: 'pv_bld', targetPort: 'left', lineType: 'ortho', medium: 'ac', color: '#16a34a', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '245.0 kW' }
    ]
  },
  {
    id: 'substation_10kv_dark',
    name: '模板6：10kV 配电室一次主接线组态图（深色版）',
    description: '基于 10kV 一次主接线大屏导出的深色工业级组态模板，包含 10kV 专线电源、油浸式变压器、进线/高压真空断路器、低压母线、光伏阵列与组串式逆变器、储能一体舱/柜、超充关口电表、超充站群与车间总负荷。',
    canvas: {
      title: '10kV 配电室一次主接线监控大屏',
      width: 1480,
      height: 880,
      theme: 'dark',
      bgColor: '#0b1220',
      showGrid: false,
      gridSize: 20
    },
    nodes: [
      {
        id: 't6_n1',
        type: 'text_label',
        name: '10kV 智能配电室一次主接线监控图',
        x: 460,
        y: 18,
        width: 560,
        height: 40,
        rotation: 0,
        color: '#0369a1',
        props: { code: 'HDR', status: 'RUNNING', fontSize: 21 }
      },
      {
        id: 't6_n2',
        type: 'grid_source',
        name: '10kV 专线电源',
        x: 175,
        y: 115,
        width: 170,
        height: 140,
        rotation: 0,
        color: '#3b82f6',
        props: { code: 'LINE-101', status: 'RUNNING', activePower: 1620, voltage: '10.4kV', unit: 'kW' }
      },
      {
        id: 't6_n3',
        type: 'distribution_room',
        name: '中心10kV配电室',
        x: 1030,
        y: 111,
        width: 195,
        height: 148,
        rotation: 0,
        color: '#3b82f6',
        props: { code: 'ROOM-10kV', status: 'RUNNING', activePower: 1620, voltage: '10kV', temperature: 22, unit: 'kW', badgeText: '无人值守配电室' }
      },
      {
        id: 't6_n4',
        type: 'busbar',
        name: '0.4kV 低压配电主母线',
        x: 180,
        y: 440,
        width: 1120,
        height: 36,
        rotation: 0,
        color: '#eab308',
        props: { code: 'BUS-0.4kV', status: 'RUNNING', voltage: '0.40kV', frequency: 50, unit: 'kV' }
      },
      {
        id: 't6_n5',
        type: 'pv_array',
        name: '厂区光伏阵列',
        x: 229,
        y: 670,
        width: 175,
        height: 142,
        rotation: 0,
        color: '#f59e0b',
        props: { code: 'PV-01', status: 'RUNNING', activePower: 420, irradiance: 790, unit: 'kW', badgeText: '低压并网光伏', dailyEnergy: 3820 }
      },
      {
        id: 't6_n6',
        type: 'ci_ess_cabinet',
        name: '工商业储能一体柜',
        x: 630,
        y: 668,
        width: 155,
        height: 158,
        rotation: 0,
        color: '#10b981',
        props: { code: 'ESS-01', status: 'RUNNING', chargeMode: 'CHARGE', doorOpen: false, ratedPower: 180, capacity: 380, activePower: 180, soc: 64, modules: 5, unit: 'kW', badgeText: '工商业储能柜' }
      },
      {
        id: 't6_n7',
        type: 'smart_meter',
        name: '超充关口电表',
        x: 911,
        y: 550,
        width: 104,
        height: 77,
        rotation: 0,
        color: '#0ea5e9',
        props: { code: 'PM-EV', status: 'RUNNING', activePower: 290, powerFactor: 0.99, unit: 'kW' }
      },
      {
        id: 't6_n8',
        type: 'ev_charger',
        name: '直流超充站群',
        x: 875,
        y: 676,
        width: 175,
        height: 142,
        rotation: 0,
        color: '#8b5cf6',
        props: { code: 'EV-01', status: 'RUNNING', activePower: 290, activeGuns: 5, totalGuns: 8, unit: 'kW', badgeText: '直流快充群' }
      },
      {
        id: 't6_n9',
        type: 'building_load',
        name: '车间生产总负荷',
        x: 1110,
        y: 645,
        width: 190,
        height: 148,
        rotation: 0,
        color: '#6366f1',
        props: { code: 'LOAD-M1', status: 'RUNNING', activePower: 1090, thermalPower: 260, indoorTemp: 23.2, unit: 'kW' }
      },
      {
        id: 't6_n10',
        type: 'oil_transformer',
        name: '油浸式变压器',
        x: 475,
        y: 111,
        width: 165,
        height: 148,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'S13-1600', ratedPower: 1600, badgeText: '油浸式电力变压器', status: 'RUNNING', activePower: 1040, voltage: '10/0.4kV', loadRate: 65, oilTemp: 56.2, unit: 'kVA' }
      },
      {
        id: 't6_n11',
        type: 'vcb_breaker',
        name: '高压真空断路器',
        x: 1068,
        y: 275,
        width: 120,
        height: 125,
        rotation: 0,
        color: '#ef4444',
        props: { code: 'VS1-12', ratedCurrent: 1250, status: 'RUNNING', voltage: '10kV', current: 420.5, operations: 128, springCharged: true, truckPosition: 'WORK', unit: 'A' }
      },
      {
        id: 't6_n12',
        type: 'sym_qf',
        name: '10kV进线断路器',
        x: 758,
        y: 132,
        width: 132,
        height: 104,
        rotation: 0,
        color: '#334155',
        props: { code: 'QF-100', symbolCode: 'QF', status: 'RUNNING', current: 96.5, unit: 'A', voltage: '10kV', orientation: 'vertical', showLabel: true }
      },
      {
        id: 't6_n13',
        type: 'string_inverter',
        name: '组串式逆变器',
        x: 275,
        y: 540,
        width: 82,
        height: 78,
        rotation: 0,
        color: '#0ea5e9',
        props: { code: 'INV-100K', status: 'RUNNING', activePower: 96.8, dcPower: 98.4, efficiency: 98.6, unit: 'kW' }
      },
      {
        id: 't6_n14',
        type: 'ci_ess_cabinet',
        name: '工商业储能一体柜',
        x: 465,
        y: 668,
        width: 155,
        height: 158,
        rotation: 0,
        color: '#10b981',
        props: { code: 'ESS-01', status: 'RUNNING', chargeMode: 'CHARGE', doorOpen: false, ratedPower: 180, capacity: 380, activePower: 180, soc: 64, modules: 5, unit: 'kW', badgeText: '工商业储能柜' }
      },
      {
        id: 't6_n15',
        type: 'bess_skid',
        name: '变流储能一体舱',
        x: 550,
        y: 525,
        width: 137,
        height: 86,
        rotation: 0,
        color: '#10b981',
        props: { code: 'BESS-PCS-2M', ratedPower: 1000, badgeText: 'PCS+BESS撬装一体机', capacity: 2150, status: 'RUNNING', chargeMode: 'DISCHARGE', activePower: 680, soc: 82, unit: 'kW' }
      }
    ],
    edges: [
      { id: 't6_e1', source: 't6_n4', sourcePort: 'bottom-4', target: 't6_n7', targetPort: 'top', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#7c3aed', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '计量馈线' },
      { id: 't6_e2', source: 't6_n7', sourcePort: 'bottom', target: 't6_n8', targetPort: 'top', lineType: 'ortho', medium: 'dc', showMediumBadge: true, color: '#8b5cf6', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '超充供电' },
      { id: 't6_e3', source: 't6_n4', sourcePort: 'bottom-5', target: 't6_n9', targetPort: 'top', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#4f46e5', width: 3.5, animated: true, direction: 'forward', speed: 'fast', label: '主生产供电' },
      { id: 't6_e4', source: 't6_n2', sourcePort: 'right', target: 't6_n10', targetPort: 'left', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't6_e5', source: 't6_n10', sourcePort: 'right', target: 't6_n12', targetPort: 'left', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't6_e6', source: 't6_n12', sourcePort: 'right', target: 't6_n3', targetPort: 'left', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't6_e7', source: 't6_n3', sourcePort: 'bottom', target: 't6_n11', targetPort: 'top', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't6_e8', source: 't6_n11', sourcePort: 'bottom', target: 't6_n4', targetPort: 'top-4', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't6_e9', source: 't6_n5', sourcePort: 'top', target: 't6_n13', targetPort: 'bottom', lineType: 'ortho', medium: 'dc', showMediumBadge: true, color: '#f59e0b', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't6_e10', source: 't6_n13', sourcePort: 'top', target: 't6_n4', targetPort: 'bottom-1', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't6_e11', source: 't6_n15', sourcePort: 'top', target: 't6_n4', targetPort: 'bottom-2', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't6_e12', source: 't6_n14', sourcePort: 'top', target: 't6_n15', targetPort: 'bottom', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't6_e13', source: 't6_n6', sourcePort: 'top', target: 't6_n15', targetPort: 'bottom', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' }
    ]
  },
  {
    id: 'ev_charger_station_dark',
    name: '模板7：充电桩供配电监控组态图（深色版）',
    description: '聚焦直流充电桩场站供配电链路，涵盖外部电网电源、油浸式变压器、配电室、双段竖向主母线与多台直流充电桩。',
    canvas: {
      title: '充电桩',
      width: 1480,
      height: 880,
      theme: 'dark',
      bgColor: '#0b1220',
      showGrid: false,
      gridSize: 20
    },
    nodes: [
      {
        id: 't7_n1',
        type: 'ev_charger',
        name: '直流充电桩',
        x: 95,
        y: 535,
        width: 153,
        height: 155,
        rotation: 0,
        color: '#8b5cf6',
        props: { code: 'EV-01', ratedPower: 240, badgeText: '双枪直流充电桩', status: 'RUNNING', activePower: 1051.3, activeGuns: 2, totalGuns: 2, unit: 'kW' }
      },
      {
        id: 't7_n2',
        type: 'busbar_v',
        name: '竖向主母线',
        x: 420,
        y: 135,
        width: 85,
        height: 484,
        rotation: 0,
        color: '#3b82f6',
        props: { code: 'BUS-380V', status: 'RUNNING', voltage: '380V / 50Hz', unit: 'V' }
      },
      {
        id: 't7_n3',
        type: 'busbar_v',
        name: '竖向主母线',
        x: 690,
        y: 24,
        width: 99,
        height: 707,
        rotation: 0,
        color: '#22c55e',
        props: { code: 'BUS-380V', status: 'RUNNING', voltage: '380V / 50Hz', unit: 'V' }
      },
      {
        id: 't7_n4',
        type: 'ev_charger',
        name: '直流充电桩',
        x: 95,
        y: 300,
        width: 153,
        height: 155,
        rotation: 0,
        color: '#8b5cf6',
        props: { code: 'EV-01', ratedPower: 240, badgeText: '双枪直流充电桩', status: 'RUNNING', activePower: 1051.3, activeGuns: 2, totalGuns: 2, unit: 'kW' }
      },
      {
        id: 't7_n5',
        type: 'ev_charger',
        name: '直流充电桩',
        x: 95,
        y: 65,
        width: 153,
        height: 155,
        rotation: 0,
        color: '#8b5cf6',
        props: { code: 'EV-01', ratedPower: 240, badgeText: '双枪直流充电桩', status: 'RUNNING', activePower: 1051.3, activeGuns: 2, totalGuns: 2, unit: 'kW' }
      },
      {
        id: 't7_n6',
        type: 'distribution_room',
        name: '配电室',
        x: 845,
        y: 305,
        width: 185,
        height: 145,
        rotation: 0,
        color: '#3b82f6',
        props: { code: 'PDS-10kV', ratedPower: 2500, reactivePower: 310, badgeText: '智能配电室', status: 'RUNNING', activePower: 184.4, voltage: '10kV/0.4kV', temperature: 24.5, unit: 'kW' }
      },
      {
        id: 't7_n7',
        type: 'oil_transformer',
        name: '油浸式变压器',
        x: 1095,
        y: 326,
        width: 104,
        height: 104,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'S13-1600', ratedPower: 1600, badgeText: '油浸式电力变压器', status: 'RUNNING', activePower: 184.4, voltage: '10/0.4kV', loadRate: 11, oilTemp: 59.3, unit: 'kVA' }
      },
      {
        id: 't7_n8',
        type: 'grid_source',
        name: '外部电网电源',
        x: 1270,
        y: 259,
        width: 183,
        height: 239,
        rotation: 0,
        color: '#2563eb',
        props: { code: 'GRID-10kV', frequency: 50, badgeText: '10kV 市电进线', status: 'RUNNING', activePower: 127.4, voltage: '10.2kV', unit: 'kW' }
      }
    ],
    edges: [
      { id: 't7_e1', source: 't7_n3', sourcePort: 'left-2', target: 't7_n2', targetPort: 'right-2', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't7_e2', source: 't7_n2', sourcePort: 'bottom', target: 't7_n1', targetPort: 'right', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't7_e3', source: 't7_n2', sourcePort: 'left-2', target: 't7_n4', targetPort: 'right', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't7_e4', source: 't7_n2', sourcePort: 'top', target: 't7_n5', targetPort: 'right', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't7_e5', source: 't7_n8', sourcePort: 'left', target: 't7_n7', targetPort: 'right', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't7_e6', source: 't7_n7', sourcePort: 'left', target: 't7_n6', targetPort: 'right', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't7_e7', source: 't7_n6', sourcePort: 'left', target: 't7_n3', targetPort: 'right-2', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' }
    ]
  },
  {
    id: 'pv_scada_dark',
    name: '模板8：分布式光伏并网发电监控组态图（深色版）',
    description: '基于 PV-SCADA 深色看板导出，包含顶/底部汇总信息条、双路光伏阵列、直流汇流箱、组串式逆变器、4P漏电断路器、AC 380V 主母线、配电室、油浸式变压器与 10kV 公共电网。',
    canvas: {
      title: '分布式光伏并网发电系统监控组态 (PV-SCADA)',
      width: 1480,
      height: 880,
      theme: 'dark',
      bgColor: '#0b1220',
      showGrid: false,
      gridSize: 20
    },
    nodes: [
      {
        id: 't8_n1',
        type: 'header_banner',
        name: '分布式光伏并网发电系统监控组态 (PV-SCADA)',
        x: 35,
        y: 18,
        width: 1410,
        height: 58,
        rotation: 0,
        color: '#d97706',
        props: {
          code: 'TOP-HUD',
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
        id: 't8_n2',
        type: 'pv_array',
        name: '1# 屋顶光伏阵列 (PV-A)',
        x: 65,
        y: 185,
        width: 195,
        height: 155,
        rotation: 0,
        color: '#f59e0b',
        props: { code: 'PV-A', status: 'RUNNING', ratedPower: 250, activePower: 83.7, irradiance: 927, dailyEnergy: 920, unit: 'kW' }
      },
      {
        id: 't8_n3',
        type: 'pv_array',
        name: '2# 车棚光伏阵列 (PV-B)',
        x: 65,
        y: 455,
        width: 195,
        height: 155,
        rotation: 0,
        color: '#f59e0b',
        props: { code: 'PV-B', status: 'RUNNING', ratedPower: 250, activePower: 83.7, irradiance: 927, dailyEnergy: 922, unit: 'kW' }
      },
      {
        id: 't8_n4',
        type: 'busbar_v',
        name: '直流汇流母排',
        x: 388,
        y: 300,
        width: 44,
        height: 152,
        rotation: 0,
        color: '#f59e0b',
        props: { code: 'DC-BUS', status: 'RUNNING', voltage: '700V DC', unit: 'V' }
      },
      {
        id: 't8_n5',
        type: 'busbar_v',
        name: 'AC 380V 主母线',
        x: 920,
        y: 77,
        width: 49,
        height: 603,
        rotation: 0,
        color: '#16a34a',
        props: { code: 'BUS-380V', status: 'RUNNING', voltage: '380V/50Hz', unit: 'V' }
      },
      {
        id: 't8_n6',
        type: 'grid_source',
        name: '10kV 公共电网',
        x: 1335,
        y: 314,
        width: 125,
        height: 125,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'GRID-10kV', status: 'RUNNING', activePower: 127.4, voltage: '10.2kV', unit: 'kW' }
      },
      {
        id: 't8_n7',
        type: 'header_banner',
        name: '当日电量与减排',
        x: 35,
        y: 785,
        width: 1410,
        height: 58,
        rotation: 0,
        color: '#16a34a',
        props: {
          code: 'BTM-HUD',
          status: 'RUNNING',
          showTitle: false,
          items: [
            { label: '今日发电量', value: '1,842.6 kWh', color: '#16a34a' },
            { label: '今日自发自用', value: '1,168.2 kWh', color: '#d97706' },
            { label: '今日上网电量', value: '674.4 kWh', color: '#0284c7' },
            { label: '今日下网购电', value: '128.0 kWh', color: '#dc2626' },
            { label: '减排 CO₂', value: '1.45 吨', color: '#16a34a' }
          ]
        }
      },
      {
        id: 't8_n8',
        type: 'string_inverter',
        name: '组串式逆变器',
        x: 565,
        y: 311,
        width: 119,
        height: 130,
        rotation: 0,
        color: '#0ea5e9',
        props: { code: 'INV-100K', status: 'RUNNING', activePower: 82.5, dcPower: 83.7, efficiency: 98.6, unit: 'kW' }
      },
      {
        id: 't8_n9',
        type: 'rccb',
        name: '4P漏电断路器',
        x: 725,
        y: 302,
        width: 136,
        height: 148,
        rotation: 0,
        color: '#10b981',
        props: { code: 'RCCB-4P', ratedCurrent: 63, status: 'RUNNING', current: 43.6, residualCurrent: 2.4, tripThreshold: 30, unit: 'mA' }
      },
      {
        id: 't8_n10',
        type: 'oil_transformer',
        name: '油浸式变压器',
        x: 1180,
        y: 337,
        width: 110,
        height: 79,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'S13-1600', ratedPower: 1600, badgeText: '油浸式电力变压器', status: 'RUNNING', activePower: 184.4, voltage: '10/0.4kV', loadRate: 11, oilTemp: 59.3, unit: 'kVA' }
      },
      {
        id: 't8_n11',
        type: 'distribution_room',
        name: '配电室',
        x: 1015,
        y: 331,
        width: 136,
        height: 90,
        rotation: 0,
        color: '#3b82f6',
        props: { code: 'PDS-10kV', ratedPower: 2500, reactivePower: 310, badgeText: '智能配电室', status: 'RUNNING', activePower: 184.4, voltage: '10kV/0.4kV', temperature: 24.5, unit: 'kW' }
      }
    ],
    edges: [
      { id: 't8_e1', source: 't8_n2', sourcePort: 'right', target: 't8_n4', targetPort: 'top', lineType: 'ortho', medium: 'dc', showMediumBadge: true, color: '#f59e0b', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '685.2V' },
      { id: 't8_e2', source: 't8_n3', sourcePort: 'right', target: 't8_n4', targetPort: 'bottom', lineType: 'ortho', medium: 'dc', showMediumBadge: true, color: '#f59e0b', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '678.0V' },
      { id: 't8_e3', source: 't8_n4', sourcePort: 'right-2', target: 't8_n8', targetPort: 'left', lineType: 'ortho', medium: 'dc', showMediumBadge: true, color: '#f59e0b', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't8_e4', source: 't8_n8', sourcePort: 'right', target: 't8_n9', targetPort: 'left', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't8_e5', source: 't8_n9', sourcePort: 'right', target: 't8_n5', targetPort: 'left-2', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't8_e6', source: 't8_n6', sourcePort: 'left', target: 't8_n10', targetPort: 'right', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't8_e7', source: 't8_n10', sourcePort: 'left', target: 't8_n11', targetPort: 'right', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't8_e8', source: 't8_n11', sourcePort: 'left', target: 't8_n5', targetPort: 'right-2', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' }
    ]
  },
  {
    id: 'integrated_microgrid_dark',
    name: '模板9：源网荷储全景监控组态图（深色版）',
    description: '深色全景源网荷储充与热泵冷热联供组态模板，包含绿电自给率/今日减碳量 KPI 卡片、10kV 市政电网、油浸式变压器、配电室、分布式风光、液冷储能集装箱、超充桩群、空气源热泵、蓄能水箱与智能电表。',
    canvas: {
      title: '蒙科能碳示范园区 — 源网荷储充与热泵冷热联供全景组态图',
      width: 1480,
      height: 880,
      theme: 'dark',
      bgColor: '#0b1220',
      showGrid: false,
      gridSize: 20
    },
    nodes: [
      {
        id: 't9_n1',
        type: 'data_card',
        name: '绿电自给率',
        x: 40,
        y: 16,
        width: 175,
        height: 74,
        rotation: 0,
        color: '#059669',
        props: { code: 'KPI-GREEN', status: 'RUNNING', activePower: 68.5, unit: '%', subtitle: '风光绿电占比' }
      },
      {
        id: 't9_n2',
        type: 'data_card',
        name: '今日减碳量',
        x: 230,
        y: 16,
        width: 175,
        height: 74,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'KPI-CO2', status: 'RUNNING', activePower: 4.82, unit: 'tCO₂', subtitle: '累计清洁替代' }
      },
      {
        id: 't9_n3',
        type: 'grid_source',
        name: '10kV 外部市政电网',
        x: 75,
        y: 132,
        width: 165,
        height: 138,
        rotation: 0,
        color: '#3b82f6',
        props: { code: 'GRID-10kV', status: 'RUNNING', activePower: 520, voltage: '10.3kV', unit: 'kW', loadFactor: 0.42 }
      },
      {
        id: 't9_n4',
        type: 'distribution_room',
        name: '1# 中心配电室',
        x: 490,
        y: 125,
        width: 185,
        height: 145,
        rotation: 0,
        color: '#3b82f6',
        props: { code: 'PDS-01', status: 'RUNNING', ratedPower: 2500, activePower: 1515, reactivePower: 295, voltage: '10kV/0.4kV', temperature: 23.8, unit: 'kW', badgeText: '10kV高压配电室', loadFactor: 1 }
      },
      {
        id: 't9_n5',
        type: 'pv_array',
        name: '屋顶分布式光伏',
        x: 790,
        y: 90,
        width: 175,
        height: 140,
        rotation: 0,
        color: '#f59e0b',
        props: { code: 'PV-800kWp', status: 'RUNNING', ratedPower: 800, activePower: 615, irradiance: 865, dailyEnergy: 3940, unit: 'kW', badgeText: '单晶硅光伏阵列', loadFactor: 0.45 }
      },
      {
        id: 't9_n6',
        type: 'wind_turbine',
        name: '分散式风电机组',
        x: 1080,
        y: 83,
        width: 165,
        height: 155,
        rotation: 0,
        color: '#06b6d4',
        props: { code: 'WT-500kW', status: 'RUNNING', ratedPower: 500, activePower: 380, windSpeed: 8.1, rpm: 19, unit: 'kW', badgeText: '永磁直驱风机', loadFactor: 0.28 }
      },
      {
        id: 't9_n7',
        type: 'busbar',
        name: '0.4kV 源网荷储智能主母线 (I段)',
        x: 110,
        y: 335,
        width: 1240,
        height: 36,
        rotation: 0,
        color: '#eab308',
        props: { code: 'BUS-0.4kV-I', status: 'RUNNING', voltage: '0.40kV', frequency: 50.01, unit: 'kV' }
      },
      {
        id: 't9_n8',
        type: 'liquid_bess_container',
        name: '液冷储能集装箱',
        x: 155,
        y: 475,
        width: 215,
        height: 145,
        rotation: 0,
        color: '#10b981',
        props: { code: 'BESS-1MWh', status: 'RUNNING', chargeMode: 'DISCHARGE', doorOpen: false, ratedPower: 500, capacity: 1000, activePower: 260, soc: 78, soh: 99, clusters: 6, modules: 8, unit: 'kW', badgeText: '储能削峰填谷', loadFactor: 0.2 }
      },
      {
        id: 't9_n9',
        type: 'ev_charger',
        name: '光储超充桩群',
        x: 395,
        y: 475,
        width: 175,
        height: 145,
        rotation: 0,
        color: '#8b5cf6',
        props: { code: 'EV-480kW', status: 'RUNNING', ratedPower: 480, activePower: 340, activeGuns: 6, totalGuns: 8, unit: 'kW', badgeText: 'V2G智慧充电站', loadFactor: 0.25 }
      },
      {
        id: 't9_n10',
        type: 'heat_pump',
        name: '超低温空气源热泵',
        x: 635,
        y: 457,
        width: 190,
        height: 145,
        rotation: 0,
        color: '#ef4444',
        props: { code: 'HP-350kW', status: 'RUNNING', mode: 'HEATING', ratedPower: 350, activePower: 225, cop: 3.92, supplyTemp: 49.2, returnTemp: 41.5, unit: 'kW', badgeText: '磁悬浮热泵机组', loadFactor: 0.18 }
      },
      {
        id: 't9_n11',
        type: 'building_load',
        name: '园区办公与产线负荷',
        x: 1089,
        y: 650,
        width: 227,
        height: 159,
        rotation: 0,
        color: '#6366f1',
        props: { code: 'BLD-A01', status: 'RUNNING', activePower: 710, thermalPower: 520, indoorTemp: 23, unit: 'kW', loadFactor: 0.52 }
      },
      {
        id: 't9_n12',
        type: 'water_pump',
        name: '热网循环泵',
        x: 663,
        y: 675,
        width: 135,
        height: 120,
        rotation: 0,
        color: '#14b8a6',
        props: { code: 'WP-01', status: 'RUNNING', ratedPower: 22, activePower: 18.5, flowRate: 72.4, pressure: 0.45, unit: 'kW', badgeText: '热网循环水泵' }
      },
      {
        id: 't9_n13',
        type: 'water_tank',
        name: '相变蓄能水箱',
        x: 890,
        y: 660,
        width: 155,
        height: 138,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'TANK-120T', status: 'RUNNING', level: 82, temperature: 47.6, volume: 120, unit: '%' }
      },
      {
        id: 't9_n14',
        type: 'oil_transformer',
        name: '油浸式变压器',
        x: 315,
        y: 145,
        width: 111,
        height: 106,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'S13-1600', ratedPower: 1600, badgeText: '油浸式电力变压器', status: 'RUNNING', activePower: 1040, voltage: '10/0.4kV', loadRate: 65, oilTemp: 56.2, unit: 'kVA' }
      },
      {
        id: 't9_n15',
        type: 'smart_meter',
        name: '智能电表',
        x: 1140,
        y: 488,
        width: 125,
        height: 84,
        rotation: 0,
        color: '#0ea5e9',
        props: { code: 'PM-01', reactivePower: 112, badgeText: '双向智能关口表', status: 'RUNNING', activePower: 540.5, powerFactor: 0.98, unit: 'kW' }
      }
    ],
    edges: [
      { id: 't9_e1', source: 't9_n5', sourcePort: 'bottom', target: 't9_n7', targetPort: 'top-3', lineType: 'ortho', medium: 'dc', showMediumBadge: true, color: '#f59e0b', width: 3, animated: true, direction: 'forward', speed: 'fast', label: '光伏并网' },
      { id: 't9_e2', source: 't9_n6', sourcePort: 'bottom', target: 't9_n7', targetPort: 'top-4', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0891b2', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '风电并网' },
      { id: 't9_e3', source: 't9_n7', sourcePort: 'bottom-1', target: 't9_n8', targetPort: 'top', lineType: 'ortho', medium: 'dc', showMediumBadge: true, color: '#10b981', width: 3, animated: true, direction: 'reverse', speed: 'normal', label: '储能放电' },
      { id: 't9_e4', source: 't9_n7', sourcePort: 'bottom-2', target: 't9_n9', targetPort: 'top', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#7c3aed', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '超充供电' },
      { id: 't9_e5', source: 't9_n7', sourcePort: 'bottom-3', target: 't9_n10', targetPort: 'top', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#dc2626', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '热泵供电' },
      { id: 't9_e6', source: 't9_n10', sourcePort: 'bottom', target: 't9_n12', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#e11d48', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '49℃供水' },
      { id: 't9_e7', source: 't9_n12', sourcePort: 'right', target: 't9_n13', targetPort: 'left', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#e11d48', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '蓄热循环' },
      { id: 't9_e8', source: 't9_n3', sourcePort: 'right', target: 't9_n14', targetPort: 'left', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't9_e9', source: 't9_n14', sourcePort: 'right', target: 't9_n4', targetPort: 'left', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't9_e10', source: 't9_n4', sourcePort: 'bottom', target: 't9_n7', targetPort: 'top-2', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't9_e11', source: 't9_n13', sourcePort: 'right', target: 't9_n11', targetPort: 'left', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#ef4444', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't9_e12', source: 't9_n7', sourcePort: 'bottom-5', target: 't9_n15', targetPort: 'top', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' },
      { id: 't9_e13', source: 't9_n15', sourcePort: 'bottom', target: 't9_n11', targetPort: 'top', lineType: 'ortho', medium: 'ac', showMediumBadge: true, color: '#0284c7', width: 3, animated: true, direction: 'forward', speed: 'normal', label: '' }
    ]
  },
  {
    id: 'hvac_heatpump_dark',
    name: '模板10：热泵冷热联供水力平衡组态图（深色版）',
    description: '深色热泵冷热联供水力组态模板，涵盖双台变频空气源热泵、热泵开关阀、夏季散热冷却塔、一/二次侧循环泵、板式换热器、蓄能热水箱、供水总管温度传感器、供回水分集水器及末端开关/调节阀。',
    canvas: {
      title: '清洁能源热泵供暖与分集水器水力平衡组态图',
      width: 1480,
      height: 880,
      theme: 'dark',
      bgColor: '#0b1220',
      showGrid: false,
      gridSize: 20
    },
    nodes: [
      {
        id: 't10_n1',
        type: 'text_label',
        name: '热泵冷热联供 · 开关阀与分集水器水力监控组态图',
        x: 420,
        y: 20,
        width: 640,
        height: 40,
        rotation: 0,
        color: '#e11d48',
        props: { code: 'HDR', status: 'RUNNING', fontSize: 21 }
      },
      {
        id: 't10_n2',
        type: 'heat_pump',
        name: '1# 变频空气源热泵',
        x: 56,
        y: 132,
        width: 185,
        height: 142,
        rotation: 0,
        color: '#ef4444',
        props: { code: 'HP-101', status: 'RUNNING', activePower: 185, cop: 3.95, supplyTemp: 50.2, returnTemp: 42, unit: 'kW', badgeText: '主供热热泵', mode: 'HEATING' }
      },
      {
        id: 't10_n3',
        type: 'onoff_valve',
        name: '1#热泵开关阀',
        x: 292,
        y: 152,
        width: 122,
        height: 105,
        rotation: 0,
        color: '#22c55e',
        props: { code: 'KV-101', status: 'RUNNING', unit: '' }
      },
      {
        id: 't10_n4',
        type: 'heat_pump',
        name: '2# 变频空气源热泵',
        x: 56,
        y: 382,
        width: 185,
        height: 142,
        rotation: 0,
        color: '#ef4444',
        props: { code: 'HP-102', status: 'RUNNING', activePower: 172, cop: 3.88, supplyTemp: 49.6, returnTemp: 41.8, unit: 'kW', badgeText: '辅供热热泵', mode: 'HEATING' }
      },
      {
        id: 't10_n5',
        type: 'onoff_valve',
        name: '2#热泵开关阀',
        x: 292,
        y: 402,
        width: 122,
        height: 105,
        rotation: 0,
        color: '#22c55e',
        props: { code: 'KV-102', status: 'RUNNING', unit: '' }
      },
      {
        id: 't10_n6',
        type: 'cooling_tower',
        name: '夏季散热冷却塔',
        x: 130,
        y: 635,
        width: 180,
        height: 145,
        rotation: 0,
        color: '#06b6d4',
        props: { code: 'CT-01', status: 'RUNNING', ratedPower: 18.5, activePower: 15, inletTemp: 34.5, outletTemp: 29.5, wetBulbTemp: 26.2, flowRate: 120, unit: 'kW', badgeText: '复合流闭式冷却塔' }
      },
      {
        id: 't10_n7',
        type: 'water_pump',
        name: '一次侧循环泵',
        x: 495,
        y: 268,
        width: 135,
        height: 120,
        rotation: 0,
        color: '#14b8a6',
        props: { code: 'P-101', status: 'RUNNING', ratedPower: 22, activePower: 15, flowRate: 85, pressure: 0.48, unit: 'kW', badgeText: '一次侧循环泵' }
      },
      {
        id: 't10_n8',
        type: 'heat_exchanger',
        name: '板式换热器',
        x: 710,
        y: 138,
        width: 180,
        height: 142,
        rotation: 0,
        color: '#f97316',
        props: { code: 'HE-101', status: 'RUNNING', activePower: 640, primaryTemp: 50, secondaryTemp: 47.5, unit: 'kW' }
      },
      {
        id: 't10_n9',
        type: 'water_tank',
        name: '相变蓄能热水箱',
        x: 722,
        y: 375,
        width: 158,
        height: 142,
        rotation: 0,
        color: '#0284c7',
        props: { code: 'TK-200T', status: 'RUNNING', level: 86, temperature: 48.9, volume: 200, unit: '%' }
      },
      {
        id: 't10_n10',
        type: 'sensor_node',
        name: '供水总管温度',
        x: 505,
        y: 145,
        width: 142,
        height: 52,
        rotation: 0,
        color: '#fb7185',
        props: { code: 'TT-SUP', status: 'RUNNING', activePower: 49.8, unit: '℃' }
      },
      {
        id: 't10_n11',
        type: 'water_pump',
        name: '二次变频循环泵',
        x: 505,
        y: 635,
        width: 135,
        height: 120,
        rotation: 0,
        color: '#14b8a6',
        props: { code: 'P-201', status: 'RUNNING', ratedPower: 22, activePower: 18.5, flowRate: 92, pressure: 0.44, unit: 'kW', badgeText: '二次变频循环泵' }
      },
      {
        id: 't10_n12',
        type: 'manifold',
        name: '供水分水器 (3路)',
        x: 1020,
        y: 155,
        width: 340,
        height: 76,
        rotation: 0,
        color: '#fb7185',
        props: { code: 'HDR-SUP', status: 'RUNNING', temperature: 47.5, pressure: 0.46, branches: 3, unit: '℃' }
      },
      {
        id: 't10_n13',
        type: 'onoff_valve',
        name: '办公楼支路开关阀',
        x: 985,
        y: 300,
        width: 122,
        height: 105,
        rotation: 0,
        color: '#22c55e',
        props: { code: 'KV-B1', status: 'RUNNING', unit: '' }
      },
      {
        id: 't10_n14',
        type: 'valve',
        name: '厂房支路调节阀',
        x: 1255,
        y: 300,
        width: 120,
        height: 102,
        rotation: 0,
        color: '#22c55e',
        props: { code: 'YV-B2', status: 'RUNNING', opening: 85, unit: '%' }
      },
      {
        id: 't10_n15',
        type: 'building_load',
        name: '1# 综合办公楼',
        x: 970,
        y: 465,
        width: 185,
        height: 145,
        rotation: 0,
        color: '#6366f1',
        props: { code: 'BLD-1', status: 'RUNNING', activePower: 195, thermalPower: 740, indoorTemp: 22.8, unit: 'kW' }
      },
      {
        id: 't10_n16',
        type: 'building_load',
        name: '2# 研发车间',
        x: 1225,
        y: 465,
        width: 185,
        height: 145,
        rotation: 0,
        color: '#6366f1',
        props: { code: 'BLD-2', status: 'RUNNING', activePower: 162, thermalPower: 640, indoorTemp: 21.5, unit: 'kW' }
      },
      {
        id: 't10_n17',
        type: 'manifold',
        name: '回水集水器 (3路)',
        x: 1020,
        y: 685,
        width: 340,
        height: 76,
        rotation: 0,
        color: '#38bdf8',
        props: { code: 'HDR-RET', status: 'RUNNING', temperature: 41.2, pressure: 0.38, branches: 3, unit: '℃' }
      }
    ],
    edges: [
      { id: 't10_e1', source: 't10_n2', sourcePort: 'right', target: 't10_n3', targetPort: 'left', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#e11d48', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '50.2℃出水' },
      { id: 't10_e2', source: 't10_n3', sourcePort: 'right', target: 't10_n7', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#e11d48', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '' },
      { id: 't10_e3', source: 't10_n4', sourcePort: 'right', target: 't10_n5', targetPort: 'left', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#e11d48', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '49.6℃出水' },
      { id: 't10_e4', source: 't10_n5', sourcePort: 'right', target: 't10_n7', targetPort: 'bottom', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#e11d48', width: 4, animated: true, direction: 'forward', speed: 'fast', label: '' },
      { id: 't10_e5', source: 't10_n7', sourcePort: 'right', target: 't10_n8', targetPort: 'left', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#e11d48', width: 4.5, animated: true, direction: 'forward', speed: 'fast', label: '一次热源水' },
      { id: 't10_e6', source: 't10_n8', sourcePort: 'bottom', target: 't10_n9', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#f43f5e', width: 4.5, animated: true, direction: 'forward', speed: 'normal', label: '蓄能换热' },
      { id: 't10_e7', source: 't10_n8', sourcePort: 'right', target: 't10_n12', targetPort: 'left', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#f43f5e', width: 4.5, animated: true, direction: 'forward', speed: 'fast', label: '二次供水总管' },
      { id: 't10_e8', source: 't10_n12', sourcePort: 'bottom-1', target: 't10_n13', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#f43f5e', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '支路1' },
      { id: 't10_e9', source: 't10_n12', sourcePort: 'bottom-3', target: 't10_n14', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#f43f5e', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '支路2' },
      { id: 't10_e10', source: 't10_n13', sourcePort: 'bottom', target: 't10_n15', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#f43f5e', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '47.5℃供暖' },
      { id: 't10_e11', source: 't10_n14', sourcePort: 'bottom', target: 't10_n16', targetPort: 'top', lineType: 'ortho', medium: 'hot_water', showMediumBadge: false, color: '#f43f5e', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '47.5℃供暖' },
      { id: 't10_e12', source: 't10_n15', sourcePort: 'bottom', target: 't10_n17', targetPort: 'top-1', lineType: 'ortho', medium: 'cold_water', showMediumBadge: false, color: '#0284c7', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '回水1' },
      { id: 't10_e13', source: 't10_n16', sourcePort: 'bottom', target: 't10_n17', targetPort: 'top-3', lineType: 'ortho', medium: 'cold_water', showMediumBadge: false, color: '#0284c7', width: 3.5, animated: true, direction: 'forward', speed: 'normal', label: '回水2' },
      { id: 't10_e14', source: 't10_n17', sourcePort: 'left', target: 't10_n11', targetPort: 'right', lineType: 'ortho', medium: 'cold_water', showMediumBadge: false, color: '#0284c7', width: 4, animated: true, direction: 'forward', speed: 'normal', label: '41.2℃总回水' },
      { id: 't10_e15', source: 't10_n11', sourcePort: 'top', target: 't10_n9', targetPort: 'left', lineType: 'ortho', medium: 'cold_water', showMediumBadge: false, color: '#0284c7', width: 4, animated: true, direction: 'forward', speed: 'normal', label: '回水加压循环' },
      { id: 't10_e16', source: 't10_n6', sourcePort: 'right', target: 't10_n11', targetPort: 'left', lineType: 'ortho', medium: 'cold_water', showMediumBadge: false, color: '#0891b2', width: 3, animated: false, direction: 'forward', speed: 'normal', label: '夏季冷却备用' }
    ]
  }
]
