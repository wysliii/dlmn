import test from 'node:test'
import assert from 'node:assert/strict'
import {
  incrementCodeSuffix,
  defaultLampStatusForClock,
  computePoleRealPowerKw,
  parseJsonListSafe,
  stringifyJsonList,
  generateClientUuid
} from '../streetlightFieldUtils.js'

test('incrementCodeSuffix increments trailing digits preserving zero padding', () => {
  assert.equal(incrementCodeSuffix('RM-009'), 'RM-010')
  assert.equal(incrementCodeSuffix('CAB-099'), 'CAB-100')
  assert.equal(incrementCodeSuffix('12'), '13')
  assert.equal(incrementCodeSuffix('RM-A'), 'RM-A-2')
  assert.equal(incrementCodeSuffix('', 'P-001'), 'P-001')
})

test('defaultLampStatusForClock defaults to UNKNOWN in daytime and OK at night', () => {
  assert.equal(defaultLampStatusForClock(new Date('2026-12-11T10:30:00')), 'UNKNOWN')
  assert.equal(defaultLampStatusForClock(new Date('2026-12-11T18:00:00')), 'UNKNOWN')
  assert.equal(defaultLampStatusForClock(new Date('2026-12-11T20:30:00')), 'OK')
  assert.equal(defaultLampStatusForClock(new Date('2026-12-11T05:30:00')), 'OK')
})

test('computePoleRealPowerKw accounts for dual-head, ballast loss, and solar exclusion', () => {
  // High-low arm HPS: 2x250W + 1x100W = 600W * 1.15 = 0.69 kW
  assert.equal(
    computePoleRealPowerKw(
      { repPoleCount: 1, lampType: 'HPS', mainHeadCount: 2, mainPowerW: 250, subHeadCount: 1, subPowerW: 100 },
      'MAGNETIC'
    ),
    0.69
  )
  // Electronic ballast HPS: 250W * 1.08 = 0.27 kW
  assert.equal(
    computePoleRealPowerKw(
      { repPoleCount: 1, lampType: 'HPS', mainHeadCount: 1, mainPowerW: 250, subHeadCount: 0, subPowerW: 0 },
      'ELECTRONIC'
    ),
    0.27
  )
  // Sampled 10 LED poles: 10 * 120W = 1.2 kW
  assert.equal(
    computePoleRealPowerKw({ repPoleCount: 10, lampType: 'LED', mainHeadCount: 1, mainPowerW: 120 }),
    1.2
  )
  // Solar strictly excluded from grid power
  assert.equal(
    computePoleRealPowerKw({ repPoleCount: 5, lampType: 'SOLAR', mainHeadCount: 1, mainPowerW: 80 }),
    0
  )
})

test('parseJsonListSafe and stringifyJsonList handle arrays, JSON, and CSV safely', () => {
  assert.deepEqual(parseJsonListSafe('["RUST","TILT"]'), ['RUST', 'TILT'])
  assert.deepEqual(parseJsonListSafe('MONITOR, BILLBOARD'), ['MONITOR', 'BILLBOARD'])
  assert.deepEqual(parseJsonListSafe(''), [])
  assert.equal(stringifyJsonList(['A', 'B']), '["A","B"]')
  assert.ok(generateClientUuid().length >= 32)
})
