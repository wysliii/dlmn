import test from 'node:test'
import assert from 'node:assert/strict'
import {
  wgs84ToGcj02,
  gcj02ToWgs84Exact,
  wgs84ToBd09,
  bd09ToWgs84,
  isOutOfChina,
  toWgs84,
  parseCoordPairText
} from '../coordTransform.js'
import {
  dateToDayOfYearNonLeap,
  sliceDay24Hours,
  computeMonthlyAvgDay24Hours,
  findExtremeDays,
  formatAzimuthLabel,
  recommendedTiltByLat,
  buildHourly8760Csv,
  MOUNTING_TYPE_OPTIONS,
  GAMMA_PDC_PRESETS,
  getMountingTypeMeta,
  computeInverterAcKw,
  computeDcAcRatioFromInverter,
  splitLossesConserving,
  combineDcAcLossesPct,
  buildPvEstimatePayload,
  buildPvEstimateSaveConfig,
  buildDefaultSyncedDatasetName
} from '../pvEstimateUtils.js'

test('GCJ-02 <-> WGS-84 高精度往返转换误差 < 1e-6°', () => {
  const cities = [
    { name: '北京', lon: 116.4074, lat: 39.9042 },
    { name: '上海', lon: 121.4737, lat: 31.2304 },
    { name: '广州', lon: 113.2644, lat: 23.1291 },
    { name: '喀什', lon: 75.9897, lat: 39.4677 }
  ]
  for (const c of cities) {
    const [gcjLon, gcjLat] = wgs84ToGcj02(c.lon, c.lat)
    assert.ok(Math.abs(gcjLon - c.lon) > 0.001 || Math.abs(gcjLat - c.lat) > 0.0005, `${c.name} 应产生加密偏移`)
    const [backLon, backLat] = gcj02ToWgs84Exact(gcjLon, gcjLat)
    assert.ok(Math.abs(backLon - c.lon) < 1e-6, `${c.name} 经度还原误差过大`)
    assert.ok(Math.abs(backLat - c.lat) < 1e-6, `${c.name} 纬度还原误差过大`)
  }
})

test('BD-09 <-> WGS-84 往返转换误差 < 1e-5° 且境外坐标不偏移', () => {
  const [bdLon, bdLat] = wgs84ToBd09(121.4737, 31.2304)
  const [backLon, backLat] = bd09ToWgs84(bdLon, bdLat)
  assert.ok(Math.abs(backLon - 121.4737) < 1e-5)
  assert.ok(Math.abs(backLat - 31.2304) < 1e-5)

  assert.equal(isOutOfChina(-0.1276, 51.5072), true)
  const foreign = toWgs84(-0.1276, 51.5072, 'GCJ-02')
  assert.equal(foreign.lon, -0.1276)
  assert.equal(foreign.lat, 51.5072)
  assert.equal(foreign.offsetMeters, 0)
})

test('toWgs84 与 parseCoordPairText 统一处理 GCJ-02/BD-09 与粘贴坐标', () => {
  const gcjRes = toWgs84(121.4737, 31.2304, 'GCJ-02')
  assert.ok(gcjRes.offsetMeters > 100 && gcjRes.offsetMeters < 1000)

  const bdRes = toWgs84(121.4737, 31.2304, 'BD-09')
  assert.ok(bdRes.offsetMeters > 300 && bdRes.offsetMeters < 1500)

  const wgsRes = toWgs84(121.4737, 31.2304, 'WGS-84')
  assert.equal(wgsRes.offsetMeters, 0)
  assert.equal(wgsRes.lon, 121.4737)
  assert.equal(wgsRes.lat, 31.2304)

  assert.deepEqual(parseCoordPairText('121.4737, 31.2304'), { lon: 121.4737, lat: 31.2304 })
  assert.deepEqual(parseCoordPairText('31.2304，121.4737'), { lon: 121.4737, lat: 31.2304 })
  assert.equal(parseCoordPairText('invalid'), null)
})

test('8760 小时切片、闰日钳位、极值日识别与导出 CSV', () => {
  const hourly = new Array(8760).fill(0)
  // 第 1 天 (01-01, dayIndex=0) 中午 12 点 = 40 kW
  hourly[12] = 40
  // 第 172 天 (06-21 夏至, dayIndex=171) 12 点 = 92 kW, 13 点 = 88 kW
  const summerBase = 171 * 24
  hourly[summerBase + 12] = 92
  hourly[summerBase + 13] = 88

  assert.equal(dateToDayOfYearNonLeap(1, 1).dayIndex, 0)
  assert.equal(dateToDayOfYearNonLeap(3, 1).dayIndex, 59)
  assert.equal(dateToDayOfYearNonLeap(12, 31).dayIndex, 364)

  const leapClamp = dateToDayOfYearNonLeap(2, 29)
  assert.equal(leapClamp.clampedLeapDay, true)
  assert.equal(leapClamp.day, 28)

  const summerSlice = sliceDay24Hours(hourly, 6, 21)
  assert.equal(summerSlice.values.length, 24)
  assert.equal(summerSlice.dailyKwh, 180)
  assert.equal(summerSlice.peakKw, 92)
  assert.equal(summerSlice.peakHourLabel, '12:00')

  const juneAvg = computeMonthlyAvgDay24Hours(hourly, 6)
  assert.equal(juneAvg.length, 24)
  assert.ok(Math.abs(juneAvg[12] - 92 / 30) < 1e-2)

  const extremes = findExtremeDays(hourly)
  assert.equal(extremes.peakDay.label, '06-21')
  assert.equal(extremes.peakDay.dailyKwh, 180)

  assert.equal(formatAzimuthLabel(180), '180°（正南）')
  assert.equal(formatAzimuthLabel(360), '0°（正北）')
  assert.equal(recommendedTiltByLat(31.23), 27)

  const csv = buildHourly8760Csv(hourly, { lat: 31.2304, lon: 121.4737, capacityKw: 100 })
  const lines = csv.split('\n')
  assert.equal(lines.length, 8761)
  assert.ok(lines[1].includes('2026-01-01T00:00:00+08:00'))
  assert.ok(lines[8760].includes('2026-12-31T23:00:00+08:00'))
})

test('P0 安装方式选项（含半集成架空屋顶）与未知枚举安全回退', () => {
  assert.deepEqual(
    MOUNTING_TYPE_OPTIONS.map((item) => item.value),
    [
      'open_rack_glass_polymer',
      'open_rack_glass_glass',
      'semi_integrated_rooftop',
      'close_mount_glass_glass',
      'insulated_back_glass_polymer'
    ]
  )
  assert.equal(getMountingTypeMeta('semi_integrated_rooftop').shortLabel, '工商业架空屋顶')
  assert.equal(getMountingTypeMeta('close_mount_glass_glass').shortLabel, '屋面贴近安装')
  assert.equal(getMountingTypeMeta('insulated_back_glass_polymer').shortLabel, '彩钢瓦贴面/BIPV')
  assert.equal(getMountingTypeMeta('unknown_type').value, 'open_rack_glass_polymer')
  assert.equal(getMountingTypeMeta(null).value, 'open_rack_glass_polymer')
  assert.ok(GAMMA_PDC_PRESETS.some((p) => p.valuePct === -0.3))
})

test('容配比与逆变器额定交流功率双向换算与越界钳位', () => {
  assert.equal(computeInverterAcKw(304, 1.283), 236.94)
  assert.equal(computeInverterAcKw(100, 1.15), 86.96)
  assert.equal(computeDcAcRatioFromInverter(304, 237), 1.283)
  assert.equal(computeDcAcRatioFromInverter(100, 10), 3.0)
  assert.equal(computeDcAcRatioFromInverter(100, 500), 0.5)
  assert.equal(computeDcAcRatioFromInverter(100, 0), 1.15)
})

test('P0 直流前损与交流后损守恒拆分及可编辑边界钳位', () => {
  const split14 = splitLossesConserving(14.0)
  assert.deepEqual(split14, { dcLossesPct: 10, acLossesPct: 4.45 })
  const combined14 = combineDcAcLossesPct(split14.dcLossesPct, split14.acLossesPct)
  assert.ok(Math.abs(combined14 - 14.0) < 0.02, `期望等效总损耗接近 14.0%，实际=${combined14}`)

  const clampedHigh = splitLossesConserving(80.0, { clampToEditableBounds: true })
  assert.ok(clampedHigh.dcLossesPct <= 50)
  assert.ok(clampedHigh.acLossesPct <= 30)
})

test('P0 测算请求体组装：默认模式省略细分损耗，专业模式透传细分损耗', () => {
  const baseForm = {
    capacityKw: 100,
    tilt: 25,
    azimuth: 180,
    lossesPct: 14,
    dcLossesPct: 10,
    acLossesPct: 4.44,
    dcAcRatio: 1.15,
    mountingType: 'insulated_back_glass_polymer',
    altitude: undefined
  }

  const defaultPayload = buildPvEstimatePayload({
    lat: 31.2304,
    lon: 121.4737,
    form: baseForm,
    useSplitLosses: false,
    bypassCache: false
  })
  assert.equal(defaultPayload.mountingType, 'insulated_back_glass_polymer')
  assert.equal(defaultPayload.lossesPct, 14)
  assert.equal('dcLossesPct' in defaultPayload, false)
  assert.equal('acLossesPct' in defaultPayload, false)
  assert.equal('gammaPdc' in defaultPayload, false)
  assert.equal('inverterStartupPct' in defaultPayload, false)
  assert.equal('altitude' in defaultPayload, false)

  const splitPayload = buildPvEstimatePayload({
    lat: 31.2304,
    lon: 121.4737,
    form: {
      ...baseForm,
      mountingType: 'semi_integrated_rooftop',
      dcLossesPct: 12,
      acLossesPct: 3.5,
      gammaPdcPct: -0.3,
      inverterStartupPct: 1.0,
      altitude: 15
    },
    useSplitLosses: true,
    bypassCache: true
  })
  assert.equal(splitPayload.mountingType, 'semi_integrated_rooftop')
  assert.equal(splitPayload.dcLossesPct, 12)
  assert.equal(splitPayload.acLossesPct, 3.5)
  assert.equal(splitPayload.lossesPct, 15.08)
  assert.equal(splitPayload.gammaPdc, -0.003)
  assert.equal(splitPayload.inverterStartupPct, 1.0)
  assert.equal(splitPayload.altitude, 15)
  assert.equal(splitPayload.bypassCache, true)
})

test('项目绑定保存快照与同步基准曲线命名工具函数', () => {
  const cfg = buildPvEstimateSaveConfig({
    sourceCrs: 'GCJ-02',
    inputLon: 121.4783,
    inputLat: 31.2285,
    wgsLon: 121.4737,
    wgsLat: 31.2304,
    selectedCityKey: '310100',
    useSplitLosses: true,
    form: {
      capacityKw: 304,
      tilt: 25,
      azimuth: 360,
      lossesPct: 14,
      dcLossesPct: 10.5,
      acLossesPct: 3.5,
      dcAcRatio: 1.283,
      inverterAcKw: 236.94,
      mountingType: 'semi_integrated_rooftop',
      gammaPdcPct: -0.3,
      inverterStartupPct: 1.0,
      altitude: ''
    },
    syncMeta: {
      syncedDatasetId: 88,
      syncedDatasetName: 'pvlib物理仿真_上海市_304kWp',
      syncedReferenceCapKw: 304,
      syncedAt: '2026-11-25 13:00:00'
    }
  })

  assert.equal(cfg.sourceCrs, 'GCJ-02')
  assert.equal(cfg.wgsLon, 121.4737)
  assert.equal(cfg.useSplitLosses, true)
  assert.equal(cfg.form.azimuth, 0)
  assert.equal(cfg.form.altitude, null)
  assert.equal(cfg.syncedDatasetId, 88)
  assert.equal(cfg.syncedReferenceCapKw, 304)

  assert.equal(
    buildDefaultSyncedDatasetName({
      matchedGrid: { city: '上海市' },
      wgsLat: 31.2304,
      wgsLon: 121.4737,
      capacityKw: 304
    }),
    'pvlib物理仿真_上海市_304kWp'
  )
  assert.equal(
    buildDefaultSyncedDatasetName({
      matchedGrid: null,
      wgsLat: 31.2304,
      wgsLon: 121.4737,
      capacityKw: 27.35
    }),
    'pvlib物理仿真_31.23N_121.47E_27.35kWp'
  )
})
