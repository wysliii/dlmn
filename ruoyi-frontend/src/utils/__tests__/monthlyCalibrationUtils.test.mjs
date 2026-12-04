import test from 'node:test'
import assert from 'node:assert/strict'
import {
  createEmptyMonthlyArray,
  mapToMonthlyArray,
  monthlyArrayToMap,
  sumMonthlyTargets,
  parsePastedMonthlyText,
  formatCalibrationBadgeText
} from '../monthlyCalibrationUtils.js'

test('mapToMonthlyArray 与 monthlyArrayToMap 往返转换并过滤空值与非正数', () => {
  const empty = createEmptyMonthlyArray()
  assert.equal(empty.length, 12)
  assert.ok(empty.every((v) => v === null))

  const arr = mapToMonthlyArray({ 1: 12000.5, '7': 35000, 12: -5, 13: 999 })
  assert.equal(arr[0], 12000.5)
  assert.equal(arr[6], 35000)
  assert.equal(arr[11], null)

  const back = monthlyArrayToMap(arr)
  assert.deepEqual(back, { 1: 12000.5, 7: 35000 })
  assert.deepEqual(sumMonthlyTargets(arr), { filledCount: 2, totalKwh: 47000.5 })
})

test('parsePastedMonthlyText 支持 Excel 粘贴与万kWh换算并忽略文字表头', () => {
  const text = '1月\t10.5\n2月\t8.2\n3月\t9.0'
  const resWan = parsePastedMonthlyText(text, 'WAN_KWH')
  assert.equal(resWan.parsedCount, 3)
  assert.equal(resWan.values[0], 105000)
  assert.equal(resWan.values[1], 82000)
  assert.equal(resWan.values[2], 90000)

  const rowText = '1000 2000 3000 4000 5000 6000 7000 8000 9000 10000 11000 12000'
  const resKwh = parsePastedMonthlyText(rowText, 'KWH')
  assert.equal(resKwh.parsedCount, 12)
  assert.equal(resKwh.values[11], 12000)
})

test('formatCalibrationBadgeText 准确反映月度/年度与校准模式状态', () => {
  assert.equal(formatCalibrationBadgeText({}), '未启用电量校准')
  assert.equal(
    formatCalibrationBadgeText({
      monthlyTargetEnergies: { 1: 10000, 7: 20000 },
      calibrationMode: 'BASELOAD_PRESERVING'
    }),
    '月度校准 2/12月 · 保留基荷'
  )
  assert.equal(
    formatCalibrationBadgeText({
      monthlyTargetEnergies: { 1: 10000 },
      targetAnnualEnergy: 120000,
      calibrationMode: 'PROPORTIONAL'
    }),
    '月度+年度兜底 1/12月 · 整体等比'
  )
  assert.equal(
    formatCalibrationBadgeText({
      targetAnnualEnergy: 500000,
      calibrationMode: 'BASELOAD_PRESERVING'
    }),
    '年度总量校准 · 保留基荷'
  )
})
