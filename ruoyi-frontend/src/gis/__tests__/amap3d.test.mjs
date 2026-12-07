import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import {
  buildLocaPrismGeoJson,
  buildLocaProvinceGeoJson,
  buildLocaPulseLinkGeoJson,
  buildLocaScatterGeoJson,
  computeStatBarHeightPx,
  dedupeRingPoints,
  estimatePillBox,
  haversineDistanceKm,
  hexToRgba,
  normalizePolygonRingsToAmapPath,
  radToDeg,
  resolveStatBarLayout,
  shiftHexColor,
  spreadColocatedGcjPoints
} from '../amap/amap3dUtils.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))

function rectsOverlapWithPad(a, b, pad = 2) {
  return !(
    a.right + pad <= b.left ||
    a.left - pad >= b.right ||
    a.bottom + pad <= b.top ||
    a.top - pad >= b.bottom
  )
}

test('amap3dUtils: dedupeRingPoints 过滤非法坐标、连续重复点及冗余闭合点', () => {
  const ring = [
    [111.65, 40.82],
    [111.65, 40.82],
    [111.68, 40.84],
    [NaN, 40.85],
    [111.71, 40.81],
    [111.65, 40.82]
  ]
  const out = dedupeRingPoints(ring)
  assert.equal(out.length, 3)
  assert.deepEqual(out, [
    [111.65, 40.82],
    [111.68, 40.84],
    [111.71, 40.81]
  ])
})

test('amap3dUtils: normalizePolygonRingsToAmapPath 按单环、带孔与多面正确归一化层级', () => {
  assert.equal(normalizePolygonRingsToAmapPath([]), null)

  const singleRing = [[[[100, 30], [101, 30], [101, 31]]]]
  assert.deepEqual(normalizePolygonRingsToAmapPath(singleRing), [
    [100, 30],
    [101, 30],
    [101, 31]
  ])

  const withHole = [
    [
      [[100, 30], [102, 30], [102, 32]],
      [[100.5, 30.5], [101, 30.5], [101, 31]]
    ]
  ]
  assert.deepEqual(normalizePolygonRingsToAmapPath(withHole), withHole[0])

  const multiPoly = [
    [[[100, 30], [101, 30], [101, 31]]],
    [[[105, 35], [106, 35], [106, 36]]]
  ]
  assert.deepEqual(normalizePolygonRingsToAmapPath(multiPoly), multiPoly)
})

test('amap3dUtils: 颜色工具、弧度换算、柱高与胶囊尺寸估算', () => {
  assert.equal(radToDeg(Math.PI), 180)
  assert.equal(hexToRgba('#38bdf8', 0.5), 'rgba(56, 189, 248, 0.5)')
  assert.equal(hexToRgba('#fff', 0.8), 'rgba(255, 255, 255, 0.8)')
  assert.match(shiftHexColor('#38bdf8', 20), /^rgb\(\d+, \d+, \d+\)$/)

  const hBase = computeStatBarHeightPx({ ratio: 0.5 }, false)
  const hSel = computeStatBarHeightPx({ ratio: 0.5 }, true)
  const hMin = computeStatBarHeightPx({ ratio: 0 }, false)
  assert.equal(hBase, 82)
  assert.ok(hSel > hBase)
  assert.ok(hMin >= 28)

  const smallPill = estimatePillBox('测试 10kW')
  const widePill = estimatePillBox('巴音镇政府能源站 187.5 kWp')
  assert.ok(smallPill.width >= 74 && widePill.width > smallPill.width)
  assert.ok(widePill.width <= 240)
})

test('resolveStatBarLayout: 同址点位对称微错位且胶囊相互不重叠', () => {
  const layout = resolveStatBarLayout(
    [
      {
        id: 'p1',
        x: 420,
        y: 360,
        barH: 96,
        isSelected: false,
        showPill: true,
        labelText: '巴音镇政府 26.0 kWp',
        value: 26
      },
      {
        id: 'p2',
        x: 421,
        y: 360,
        barH: 40,
        isSelected: false,
        showPill: true,
        labelText: '林草局 0.1 kWp',
        value: 0.1
      }
    ],
    { width: 1000, height: 800 }
  )

  assert.equal(layout.length, 2)
  assert.notEqual(layout[0].barDx, 0)
  assert.notEqual(layout[1].barDx, 0)
  assert.ok(Math.abs(layout[0].barX - layout[1].barX) >= 16)
  assert.ok(layout[0].pillRect && layout[1].pillRect)
  assert.equal(rectsOverlapWithPad(layout[0].pillRect, layout[1].pillRect), false)

  // 相近柱高的同址点位（如两座同容量站）顶部冲突时，必须通过引线避让
  const sameHeightLayout = resolveStatBarLayout(
    [
      {
        id: 'eq1',
        x: 420,
        y: 360,
        barH: 90,
        isSelected: false,
        showPill: true,
        labelText: '测试 187 kWp',
        value: 187
      },
      {
        id: 'eq2',
        x: 421,
        y: 360,
        barH: 90,
        isSelected: false,
        showPill: true,
        labelText: '测试1 187 kWp',
        value: 187
      }
    ],
    { width: 1000, height: 800 }
  )
  assert.equal(rectsOverlapWithPad(sameHeightLayout[0].pillRect, sameHeightLayout[1].pillRect), false)
  assert.ok(sameHeightLayout[0].needsLeaderLine || sameHeightLayout[1].needsLeaderLine)
})

test('resolveStatBarLayout: 四点成对密集聚集时保持零重叠且选中项优先居于正上方', () => {
  const items = [
    {
      id: 1,
      x: 340,
      y: 380,
      barH: 48,
      isSelected: false,
      showPill: true,
      labelText: '巴音镇政府 26.0 kWp',
      value: 26
    },
    {
      id: 2,
      x: 344,
      y: 382,
      barH: 34,
      isSelected: false,
      showPill: true,
      labelText: '林草局 0.1 kWp',
      value: 0.1
    },
    {
      id: 3,
      x: 440,
      y: 385,
      barH: 130,
      isSelected: true,
      showPill: true,
      labelText: '测试 187 kWp',
      value: 187
    },
    {
      id: 4,
      x: 444,
      y: 387,
      barH: 136,
      isSelected: false,
      showPill: true,
      labelText: '测试1 187 kWp',
      value: 187
    }
  ]

  const layout = resolveStatBarLayout(items, { width: 960, height: 820 })
  assert.equal(layout.length, 4)

  // 选中项（index 2）优先级最高，保持在柱顶正上方
  assert.equal(layout[2].needsLeaderLine, false)

  for (let i = 0; i < layout.length; i++) {
    const r = layout[i].pillRect
    assert.ok(r)
    assert.ok(r.left >= 8 && r.top >= 8 && r.right <= 952 && r.bottom <= 812)
    for (let j = i + 1; j < layout.length; j++) {
      assert.equal(rectsOverlapWithPad(r, layout[j].pillRect, 4), false)
    }
  }
})

test('resolveStatBarLayout: 分散点位保持零柱偏移且无需引导线', () => {
  const layout = resolveStatBarLayout(
    [
      { id: 'a', x: 200, y: 400, barH: 70, showPill: true, labelText: '项目A 100 kWp', value: 100 },
      { id: 'b', x: 520, y: 420, barH: 90, showPill: true, labelText: '项目B 200 kWp', value: 200 }
    ],
    { width: 1200, height: 800 }
  )

  assert.equal(layout[0].barDx, 0)
  assert.equal(layout[1].barDx, 0)
  assert.equal(layout[0].needsLeaderLine, false)
  assert.equal(layout[1].needsLeaderLine, false)
})

test('amap3dUtils Loca: haversineDistanceKm 与 spreadColocatedGcjPoints 同址微错位及近景收敛', () => {
  assert.equal(haversineDistanceKm(116.4, 39.9, 116.4, 39.9), 0)
  const bjHohhot = haversineDistanceKm(116.4074, 39.9042, 111.7492, 40.8426)
  assert.ok(bjHohhot > 380 && bjHohhot < 450)

  const macro = spreadColocatedGcjPoints(
    [
      { id: 'a', gcjLng: 111.75, gcjLat: 40.84 },
      { id: 'b', gcjLng: 111.751, gcjLat: 40.841 }
    ],
    5
  )
  assert.equal(macro.length, 2)
  assert.equal(macro[0].spreadApplied, true)
  assert.equal(macro[1].spreadApplied, true)
  assert.ok(Math.abs(macro[0].lng - macro[1].lng) > 0.1)

  const city = spreadColocatedGcjPoints(
    [
      { id: 'a', gcjLng: 111.75, gcjLat: 40.84 },
      { id: 'b', gcjLng: 111.751, gcjLat: 40.841 }
    ],
    12
  )
  assert.equal(city[0].spreadApplied, false)
  assert.equal(city[0].lng, 111.75)
  assert.equal(city[1].lng, 111.751)
})

test('amap3dUtils Loca: buildLocaProvinceGeoJson 区分下钻高亮高度与全国指标高度', () => {
  const entries = [
    {
      shortName: '内蒙古',
      name: '内蒙古自治区',
      gcjPolygons: [[[[108, 40], [112, 40], [112, 42]]]]
    },
    {
      shortName: '北京',
      name: '北京市',
      gcjPolygons: [[[[116, 39], [117, 39], [117, 40]]]]
    }
  ]

  const activeFc = buildLocaProvinceGeoJson(entries, '内蒙古', { 内蒙古: 4, 北京: 1 }, { isDark: true })
  assert.equal(activeFc.type, 'FeatureCollection')
  assert.equal(activeFc.features.length, 2)
  assert.equal(activeFc.features[0].properties.isActive, true)
  assert.equal(activeFc.features[0].properties.height, 24000)
  assert.equal(activeFc.features[1].properties.height, 7500)

  const nationalFc = buildLocaProvinceGeoJson(entries, '', { 内蒙古: 4, 北京: 0 }, { isDark: true })
  assert.ok(nationalFc.features[0].properties.height > 20000)
  assert.equal(nationalFc.features[1].properties.height, 2400)
})

test('amap3dUtils Loca: buildLocaPrismGeoJson、buildLocaPulseLinkGeoJson 与 buildLocaScatterGeoJson', () => {
  const items = [
    { lng: 111.75, lat: 40.84, value: 187, ratio: 1, project: { projectId: 10, projectName: '测试' } },
    { lng: 111.76, lat: 40.84, value: 187, ratio: 1, project: { projectId: 11, projectName: '测试1' } },
    { lng: 107.1, lat: 41.08, value: 26, ratio: 0.2, project: { projectId: 12, projectName: '巴音镇政府', hasStaleModules: true } }
  ]
  const prismFc = buildLocaPrismGeoJson(items, 10, '#38bdf8', 5)
  assert.equal(prismFc.features.length, 3)
  assert.equal(prismFc.features[0].geometry.type, 'Point')
  assert.equal(prismFc.features[0].properties.isSelected, true)
  assert.equal(prismFc.features[0].properties.radiusPx, 13)
  assert.ok(Math.abs(prismFc.features[0].geometry.coordinates[0] - prismFc.features[1].geometry.coordinates[0]) > 0.1)

  const explicitLinks = buildLocaPulseLinkGeoJson([
    { from: [111.75, 40.84], to: [107.1, 41.08], hasStale: true }
  ])
  assert.equal(explicitLinks.features.length, 1)
  assert.equal(explicitLinks.features[0].properties.hasStale, true)
  assert.ok(explicitLinks.features[0].properties.distanceKm > 350)
  assert.ok(explicitLinks.features[0].properties.arcHeightMeters >= 95000)

  // 无显式项目树父子关系时不自动合成区域互联飞线
  const emptyLinks = buildLocaPulseLinkGeoJson([])
  assert.equal(emptyLinks.features.length, 0)

  const scatterFc = buildLocaScatterGeoJson(
    [{ projectId: 10, longitude: 111.75, latitude: 40.84 }],
    10
  )
  assert.equal(scatterFc.features.length, 1)
  assert.equal(scatterFc.features[0].properties.isSelected, true)
})

test('回归守卫: Amap3DEngine 集成 Loca 2.0 且不引入 three/GLCustomLayer 及无效核心插件参数', () => {
  const engineSrc = fs.readFileSync(path.resolve(__dirname, '../amap/Amap3DEngine.js'), 'utf8')
  assert.doesNotMatch(engineSrc, /from\s+['"]three['"]/)
  assert.doesNotMatch(engineSrc, /WebGLRenderer/)
  assert.doesNotMatch(engineSrc, /GLCustomLayer/)
  assert.doesNotMatch(engineSrc, /['"]AMap\.Buildings['"]/)
  assert.doesNotMatch(engineSrc, /['"]AMap\.TileLayer['"]/)
  assert.match(engineSrc, /loadAmapLocaSdk/)
  assert.match(engineSrc, /CustomLayer/)
  assert.match(engineSrc, /resolveStatBarLayout/)
})
