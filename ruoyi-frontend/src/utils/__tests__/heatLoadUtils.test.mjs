import test from 'node:test'
import assert from 'node:assert/strict'
import {
  applyEraToZone,
  applyGlobalEra,
  cloneBaselineToRetrofit,
  createEmptyZone,
  onZoneTierChange,
  onZoneUChange,
  restorePartLinkage,
  summarizeLocalChecks
} from '../heatLoadUtils.js'

const MOCK_PARAMS = {
  eraDefaults: {
    PRE_1980: { wall: '370砖墙(无保温)', win: '单玻木窗', roof: '屋面无保温', floor: '地面无保温' },
    Y2015_PLUS: { wall: '节能65%构造', win: 'Low-E中空', roof: '屋面节能改造', floor: '地面有保温' },
    RETROFITTED: { wall: '370砖墙+50mm保温', win: 'Low-E中空', roof: '屋面节能改造', floor: '地面有保温' }
  },
  envelopeTiers: {
    wall: [
      { tier: '370砖墙(无保温)', u: 1.63 },
      { tier: '370砖墙+50mm保温', u: 0.55 },
      { tier: '节能65%构造', u: 0.45 }
    ],
    win: [
      { tier: '单玻木窗', u: 5.0 },
      { tier: 'Low-E中空', u: 1.8 },
      { tier: '三玻两腔', u: 1.5 }
    ],
    roof: [
      { tier: '屋面无保温', u: 1.2 },
      { tier: '屋面节能改造', u: 0.35 }
    ],
    floor: [
      { tier: '地面无保温', u: 0.5 },
      { tier: '地面有保温', u: 0.3 }
    ]
  }
}

test('global era linkage updates non-overridden zones and preserves manual overrides', () => {
  const z1 = createEmptyZone(0, 'PRE_1980', MOCK_PARAMS)
  assert.equal(z1.envelope.wall.tier, '370砖墙(无保温)')
  assert.equal(z1.envelope.wall.u, 1.63)

  // 手动覆盖外窗构造为三玻两腔，并手改外墙 U 值为 0.99
  onZoneTierChange(z1, 'win', '三玻两腔', 'PRE_1980', MOCK_PARAMS)
  onZoneUChange(z1, 'wall', 0.99, MOCK_PARAMS)
  assert.equal(z1.envelope.win.tierOverridden, true)
  assert.equal(z1.envelope.win.u, 1.5)
  assert.equal(z1.envelope.wall.uOverridden, true)

  // 切换全局年代至 Y2015_PLUS：未覆盖的 roof/floor 自动变化，已覆盖的 win 构造与 wall U 保持不动
  const sc = { global: { era: 'Y2015_PLUS' }, zones: [z1] }
  applyGlobalEra(sc, MOCK_PARAMS)
  assert.equal(z1.envelope.roof.tier, '屋面节能改造')
  assert.equal(z1.envelope.roof.u, 0.35)
  assert.equal(z1.envelope.floor.u, 0.3)
  assert.equal(z1.envelope.win.tier, '三玻两腔')
  assert.equal(z1.envelope.wall.u, 0.99)

  // 恢复联动后应回到 Y2015_PLUS 默认值
  restorePartLinkage(z1, 'wall', 'Y2015_PLUS', MOCK_PARAMS)
  restorePartLinkage(z1, 'win', 'Y2015_PLUS', MOCK_PARAMS)
  assert.equal(z1.envelope.wall.u, 0.45)
  assert.equal(z1.envelope.win.tier, 'Low-E中空')
  assert.equal(z1.envelope.win.u, 1.8)
})

test('cloneBaselineToRetrofit switches era to RETROFITTED without mutating baseline', () => {
  const z = createEmptyZone(0, 'PRE_1980', MOCK_PARAMS)
  const base = { label: '现状基准工况', global: { era: 'PRE_1980', totalAreaM2: 5000 }, zones: [z] }
  const retro = cloneBaselineToRetrofit(base, MOCK_PARAMS)
  assert.equal(base.global.era, 'PRE_1980')
  assert.equal(base.zones[0].envelope.wall.u, 1.63)
  assert.equal(retro.global.era, 'RETROFITTED')
  assert.equal(retro.zones[0].envelope.wall.u, 0.55)
  assert.equal(retro.zones[0].envelope.win.u, 1.8)
})

test('summarizeLocalChecks flags missing manual geometry fields and area/persons diffs', () => {
  const z1 = createEmptyZone(0, 'Y2015_PLUS', MOCK_PARAMS)
  z1.areaM2 = 3000
  z1.persons = 200
  // perimeterM / netHeightM / wwr 仍为空
  const chk1 = summarizeLocalChecks({
    global: { totalAreaM2: 4000, totalPersons: 500, includeGains: false },
    zones: [z1]
  })
  assert.equal(chk1.incompleteZoneCount, 1)
  assert.equal(chk1.areaAligned, false)
  assert.equal(chk1.areaDiffM2, -1000)
  assert.equal(chk1.personsCheckRequired, false)

  // 补齐必填几何并对齐总面积
  z1.floors = 3
  z1.structHeightM = 3.9
  z1.netHeightM = 3.3
  z1.perimeterM = 180
  z1.wwr = 0.3
  const chk2 = summarizeLocalChecks({
    global: { totalAreaM2: 3000, totalPersons: 200, includeGains: true },
    zones: [z1]
  })
  assert.equal(chk2.incompleteZoneCount, 0)
  assert.equal(chk2.areaAligned, true)
  assert.equal(chk2.personsAligned, true)
  assert.equal(chk2.personsCheckRequired, true)
})
