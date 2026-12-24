import test from 'node:test'
import assert from 'node:assert/strict'
import {
  createEmptyMonthlyArray,
  mapToMonthlyArray,
  monthlyArrayToMap,
  sumMonthlyTargets,
  parsePastedMonthlyText,
  normalizeDateString,
  parsePastedTypicalDaysText,
  parsePastedTypicalDaysDetailed,
  summarizeDuplicateDates,
  buildTypicalDayItemsFromPreview,
  computeTypicalMonthlyConsistency,
  normalizeHistoricalMonthlyMap,
  buildEditableHistoricalMap,
  resolveEffectiveMonthlyPreview,
  normalizeMeterCalibrationList,
  createEditableMeterItem,
  computeMultiMeterMergeOverview,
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
  assert.equal(
    formatCalibrationBadgeText({
      monthlyTargetEnergies: { 1: 10000, 7: 20000 },
      typicalDayEnergies: [
        { dataDate: '2026-07-08', dailyEnergyKwh: 1800 },
        { dataDate: '2026-07-11', dailyEnergyKwh: 650 }
      ],
      calibrationMode: 'BASELOAD_PRESERVING'
    }),
    '月度 2/12月 + 典型日 2天 · 保留基荷'
  )
  assert.equal(
    formatCalibrationBadgeText({
      typicalDayEnergies: [{ dataDate: '2026-07-08', dailyEnergyKwh: 1800 }],
      calibrationMode: 'PROPORTIONAL'
    }),
    '典型日校准 1天 · 整体等比'
  )
})

test('normalizeDateString 与 parsePastedTypicalDaysText 支持多格式日期与Excel批量粘贴', () => {
  assert.equal(normalizeDateString('2026-7-5'), '2026-07-05')
  assert.equal(normalizeDateString('2025/1/15'), '2025-01-15')
  assert.equal(normalizeDateString('2025年7月24日'), '2025-07-24')
  assert.equal(normalizeDateString('2026-02-30'), '')

  const pasted = [
    '日期\t单日用电量\t备注',
    '2025/01/15\t3850\t冬季供暖工作日',
    '2026-07-24, 4200, 工作日, 夏季高温',
    '2026年7月26日 1150 周末低谷'
  ].join('\n')
  const res = parsePastedTypicalDaysText(pasted, 'KWH')
  assert.equal(res.parsedCount, 3)
  assert.equal(res.items[0].dataDate, '2025-01-15')
  assert.equal(res.items[0].dailyEnergyKwh, 3850)
  assert.equal(res.items[1].dataDate, '2026-07-24')
  assert.equal(res.items[1].dayType, 'WORKDAY')
  assert.equal(res.items[2].dataDate, '2026-07-26')
  assert.equal(res.items[2].dailyEnergyKwh, 1150)

  const resWan = parsePastedTypicalDaysText('2026-07-24\t0.42', 'WAN_KWH')
  assert.equal(resWan.parsedCount, 1)
  assert.equal(resWan.items[0].dailyEnergyKwh, 4200)
})

test('computeTypicalMonthlyConsistency 按日历天数准确识别正常、偏差预警与超月账单冲突', () => {
  const monthly = createEmptyMonthlyArray()
  monthly[6] = 55000 // 7月
  monthly[9] = 20000 // 10月(严重冲突)

  const calCounts = [
    { month: 7, totalDays: 31, workdayCount: 23, nonWorkdayCount: 8, vacationCount: 0 },
    { month: 10, totalDays: 31, workdayCount: 22, nonWorkdayCount: 9, vacationCount: 0 }
  ]
  const calTypes = {
    '2026-07-15': 'WORKDAY',
    '2026-07-18': 'NON_WORKDAY',
    '2026-10-12': 'WORKDAY'
  }
  const checks = computeTypicalMonthlyConsistency({
    monthlyArray: monthly,
    typicalDays: [
      { dataDate: '2026-07-15', dailyEnergyKwh: 2000, representMonthDayType: true },
      { dataDate: '2026-07-18', dailyEnergyKwh: 800, representMonthDayType: true },
      { dataDate: '2026-10-12', dailyEnergyKwh: 3000, representMonthDayType: true }
    ],
    calendarMonthDayCounts: calCounts,
    calendarDayTypes: calTypes,
    simYear: 2026
  })
  assert.equal(checks.length, 2)
  assert.equal(checks[0].month, 7)
  assert.equal(checks[0].estimatedMonthKwh, 52400)
  assert.equal(checks[0].status, 'ok')
  assert.equal(checks[1].month, 10)
  assert.equal(checks[1].status, 'danger')
})

test('多表计分表归一化、合表总览统计与缺表预警准确', () => {
  const m1 = createEditableMeterItem({
    meterCode: 'M01',
    meterName: '1#门诊总表',
    enabled: true,
    monthlyTargetEnergies: { 1: 40000, 7: 50000 },
    typicalDayEnergies: [{ dataDate: '2026-07-08', dailyEnergyKwh: 1800 }]
  })
  const m2 = createEditableMeterItem({
    meterCode: 'M02',
    meterName: '2#住院总表',
    enabled: true,
    monthlyTargetEnergies: { 1: 60000 },
    typicalDayEnergies: [
      { dataDate: '2026-07-15', dailyEnergyKwh: 3000 },
      { dataDate: '2026-07-18', dailyEnergyKwh: 2600 }
    ]
  })
  const m3 = createEditableMeterItem({
    meterCode: 'M03',
    meterName: '3#备用表',
    enabled: false,
    monthlyTargetEnergies: { 1: 999999 }
  })

  const overview = computeMultiMeterMergeOverview([m1, m2, m3])
  assert.equal(overview.activeMeterCount, 2)
  assert.equal(overview.totalMeterCount, 3)
  assert.equal(overview.grandMonthlyTotalKwh, 150000)
  assert.equal(overview.totalTypicalCount, 3)
  assert.equal(overview.partialMonthCount, 1) // 7月缺 M02
  assert.equal(overview.monthlyRows[0].status, 'complete')
  assert.equal(overview.monthlyRows[0].totalKwh, 100000)
  assert.equal(overview.monthlyRows[6].status, 'partial')
  assert.deepEqual(overview.monthlyRows[6].missingMeterNames, ['2#住院总表'])

  const normalized = normalizeMeterCalibrationList([m1, m2, m3])
  assert.equal(normalized.length, 3)
  assert.equal(
    formatCalibrationBadgeText({
      multiMeterCalibrationEnabled: true,
      meterCalibrations: normalized,
      calibrationMode: 'BASELOAD_PRESERVING'
    }),
    '多表合算 2表 (典型日 3天) · 保留基荷'
  )
})

test('多年度单月数据归一化、三种合成规则(最新优先/单年/多年度均值)与跨年一致预检', () => {
  const hist = normalizeHistoricalMonthlyMap({
    2024: { 1: 50000, 11: 52000, 12: 54000 },
    2025: { 1: 48000, 2: 46000, 7: 70000 },
    2026: { 1: 55000 }
  })
  assert.deepEqual(Object.keys(hist), ['2024', '2025', '2026'])

  // 1. LATEST_AVAILABLE：1月用2026，2/7月用2025，11/12月用2024自动补齐
  const latest = resolveEffectiveMonthlyPreview({
    historicalByYear: hist,
    rule: 'LATEST_AVAILABLE',
    simYear: 2026
  })
  assert.equal(latest.filledCount, 5)
  assert.equal(latest.effectiveMap[1], 55000)
  assert.equal(latest.monthSourceLabels[0], '2026年')
  assert.equal(latest.monthSourceYearNums[0], 2026)
  assert.equal(latest.effectiveMap[7], 70000)
  assert.equal(latest.monthSourceLabels[6], '2025年')
  assert.equal(latest.effectiveMap[12], 54000)
  assert.equal(latest.monthSourceLabels[11], '2024年')

  // 2. SINGLE_YEAR(2025)
  const single = resolveEffectiveMonthlyPreview({
    historicalByYear: hist,
    rule: 'SINGLE_YEAR',
    sourceYear: 2025,
    simYear: 2026
  })
  assert.equal(single.filledCount, 3)
  assert.equal(single.effectiveMap[1], 48000)
  assert.equal(single.effectiveMap[12], undefined)

  // 3. MULTI_YEAR_AVG：1月取三年均值
  const avg = resolveEffectiveMonthlyPreview({
    historicalByYear: hist,
    rule: 'MULTI_YEAR_AVG',
    simYear: 2026
  })
  assert.equal(avg.effectiveMap[1], 51000)
  assert.equal(avg.monthSourceLabels[0], '2024~2026均值')

  // 4. 旧版扁平账单自动落入 preferredSeedYear (simYear - 1 = 2025)
  const seeded = buildEditableHistoricalMap(null, { 1: 42000, 7: 60000 }, 2026, 2025)
  assert.equal(seeded[2025][0], 42000)
  assert.equal(seeded[2025][6], 60000)

  // 5. 同为2025年的月账单+典型日预检应按2025年日历(而非2026年日历)计算，避免春节错位误报
  const checks = computeTypicalMonthlyConsistency({
    monthlyArray: single.effectiveArray, // 2025年2月 = 46000
    typicalDays: [
      { dataDate: '2025-02-12', dailyEnergyKwh: 2000, dayType: 'WORKDAY', representMonthDayType: true },
      { dataDate: '2025-02-15', dailyEnergyKwh: 800, dayType: 'NON_WORKDAY', representMonthDayType: true }
    ],
    calendarMonthDayCountsByYear: {
      2025: [{ month: 2, totalDays: 28, workdayCount: 19, nonWorkdayCount: 9, vacationCount: 0 }],
      2026: [{ month: 2, totalDays: 28, workdayCount: 15, nonWorkdayCount: 13, vacationCount: 0 }]
    },
    monthSourceYearNums: single.monthSourceYearNums,
    simYear: 2026
  })
  assert.equal(checks.length, 1)
  assert.equal(checks[0].checkYear, 2025)
  // 2025年2月: 19*2000 + 9*800 = 45200 (vs 46000 仅差 -1.7% -> ok)；若误用2026年日历则为 40400 (-12%)
  assert.equal(checks[0].estimatedMonthKwh, 45200)
  assert.equal(checks[0].status, 'ok')
  assert.ok(checks[0].message.includes('按2025年日历'))

  // 6. 多表模式携带各表多年度历史账单时，合表总览按合成后的生效值求和
  const mm1 = createEditableMeterItem({
    meterCode: 'H01',
    meterName: '门诊表',
    historicalMonthlyEnergies: {
      2024: { 1: 10000, 12: 12000 },
      2025: { 1: 15000 }
    }
  }, 2026)
  const mm2 = createEditableMeterItem({
    meterCode: 'H02',
    meterName: '住院表',
    historicalMonthlyEnergies: {
      2025: { 1: 25000, 12: 28000 }
    }
  }, 2026)
  const mmOverview = computeMultiMeterMergeOverview([mm1, mm2], { rule: 'LATEST_AVAILABLE', simYear: 2026 })
  assert.equal(mmOverview.monthlyRows[0].totalKwh, 40000) // 1月: 15000(2025) + 25000(2025)
  assert.equal(mmOverview.monthlyRows[11].totalKwh, 40000) // 12月: 12000(2024补齐) + 28000(2025)
  assert.equal(mmOverview.grandMonthlyTotalKwh, 80000)
})

test('本地增强典型日解析：兼容缺年份/两位年/紧凑日期/千分位/中文冒号粘连/序号跳过/峰平谷合计', () => {
  const messy = [
    '2024年典型日明细：',
    '1、7月15日：3,850.5度 夏季高峰',
    '2  07-24  0.42万kWh',
    '25/08/05  1#门诊楼  2,100  36℃',
    '20250910  峰:1200 平:1500 谷:800 合计:3500',
    '2025-10-12  1000  1200  800  3000',
    '7.28  1,650'
  ].join('\n')

  const res = parsePastedTypicalDaysDetailed(messy, { unit: 'KWH', defaultYear: 2025 })
  assert.equal(res.ignoredLines.length, 1)
  assert.equal(res.ignoredLines[0].contextYearFound, 2024)
  assert.equal(res.rows.length, 6)

  // 第1行继承标题行 2024 年，跳过序号 1、并识别千分位 3,850.5
  assert.equal(res.rows[0].dataDate, '2024-07-15')
  assert.equal(res.rows[0].dailyEnergyKwh, 3850.5)
  assert.equal(res.rows[0].status, 'needs_review')

  // 第2行识别行内显式“万kWh”自动换算为 4200
  assert.equal(res.rows[1].dataDate, '2024-07-24')
  assert.equal(res.rows[1].dailyEnergyKwh, 4200)

  // 第3行两位年 25 -> 2025，忽略 1# 与 36℃
  assert.equal(res.rows[2].dataDate, '2025-08-05')
  assert.equal(res.rows[2].dailyEnergyKwh, 2100)
  assert.equal(res.rows[2].status, 'ok')

  // 第4行紧凑8位日期 + 合计关键词
  assert.equal(res.rows[3].dataDate, '2025-09-10')
  assert.equal(res.rows[3].dailyEnergyKwh, 3500)

  // 第5行无关键词时识别 1000+1200+800=3000 自动取总值 3000
  assert.equal(res.rows[4].dataDate, '2025-10-12')
  assert.equal(res.rows[4].dailyEnergyKwh, 3000)

  // 第6行点号月日 7.28 继承前文更新后的 2025 年
  assert.equal(res.rows[5].dataDate, '2025-07-28')
  assert.equal(res.rows[5].dailyEnergyKwh, 1650)
})

test('本地增强典型日解析：兼容残缺行留表补全、单行多组、两行拆开、横排表格、CR换行与同日求和合并', () => {
  // 1) 缺“号”与残缺行不静默丢弃
  const incompleteText = [
    '2025年7月 4200 工作日',
    '7月周末 1150',
    '2025-08-10 工作日',
    '夏季最高日 4800度'
  ].join('\n')
  const inc = parsePastedTypicalDaysDetailed(incompleteText, { unit: 'KWH', defaultYear: 2025 })
  assert.equal(inc.rows.length, 4)
  assert.equal(inc.rows[0].status, 'needs_review')
  assert.equal(inc.rows[0].dataDate.slice(0, 7), '2025-07')
  assert.equal(inc.rows[0].dailyEnergyKwh, 4200)
  assert.equal(inc.rows[1].status, 'needs_review')
  assert.equal(inc.rows[1].dayType, 'NON_WORKDAY')
  assert.equal(inc.rows[1].dailyEnergyKwh, 1150)
  assert.equal(inc.rows[2].status, 'incomplete') // 缺电量
  assert.equal(inc.rows[2].dataDate, '2025-08-10')
  assert.equal(inc.rows[2].dailyEnergyKwh, null)
  assert.equal(inc.rows[3].status, 'incomplete') // 缺日期
  assert.equal(inc.rows[3].dataDate, '')
  assert.equal(inc.rows[3].dailyEnergyKwh, 4800)

  // 2) 单行塞入多组日期+电量
  const oneLine = '2025-01-15 3850；2025-07-24 4200；2025-07-26 1150'
  const rOne = parsePastedTypicalDaysDetailed(oneLine, { unit: 'KWH' })
  assert.equal(rOne.items.length, 3)
  assert.equal(rOne.items[0].dailyEnergyKwh, 3850)
  assert.equal(rOne.items[1].dailyEnergyKwh, 4200)
  assert.equal(rOne.items[2].dailyEnergyKwh, 1150)

  // 3) 竖向两行拆开（含旧 Mac CR 换行）
  const vertical = '2025-01-15\r3850\r2025-07-24\r4200'
  const rVert = parsePastedTypicalDaysDetailed(vertical, { unit: 'KWH' })
  assert.equal(rVert.items.length, 2)
  assert.equal(rVert.items[0].dataDate, '2025-01-15')
  assert.equal(rVert.items[1].dailyEnergyKwh, 4200)

  // 4) 横向两行表格（第一行日期，第二行电量）
  const horizontal = '日期\t2025-01-15\t2025-07-24\t2025-07-26\n电量\t3850\t4200\t1150'
  const rHoriz = parsePastedTypicalDaysDetailed(horizontal, { unit: 'KWH' })
  assert.equal(rHoriz.items.length, 3)
  assert.equal(rHoriz.items[2].dataDate, '2025-07-26')
  assert.equal(rHoriz.items[2].dailyEnergyKwh, 1150)

  // 5) 同一日期多行（如分时/峰平谷）不再悄悄只剩最后一行，可准确识别并按日求和
  const sameDayRows = [
    '2025-07-15 00:00 1200 峰',
    '2025-07-15 08:00 1500 平',
    '2025-07-15 16:00 800 谷'
  ].join('\n')
  const rDup = parsePastedTypicalDaysDetailed(sameDayRows, { unit: 'KWH' })
  assert.equal(rDup.rows.length, 3)
  const dupGroups = summarizeDuplicateDates(rDup.rows)
  assert.equal(dupGroups.length, 1)
  assert.equal(dupGroups[0].dataDate, '2025-07-15')
  assert.equal(dupGroups[0].count, 3)
  assert.equal(dupGroups[0].sumKwh, 3500)
  assert.equal(dupGroups[0].lastKwh, 800)

  const summed = buildTypicalDayItemsFromPreview(rDup.rows, 'SUM')
  assert.equal(summed.length, 1)
  assert.equal(summed[0].dailyEnergyKwh, 3500)

  const keptLast = buildTypicalDayItemsFromPreview(rDup.rows, 'KEEP_LAST')
  assert.equal(keptLast.length, 1)
  assert.equal(keptLast[0].dailyEnergyKwh, 800)

  // 6) 月度粘贴支持千分位逗号同时不破坏纯 CSV 逗号分隔
  const monthlyThousands = parsePastedMonthlyText('1月\t12,500.5\n2月\t9,800', 'KWH')
  assert.equal(monthlyThousands.parsedCount, 2)
  assert.equal(monthlyThousands.values[0], 12500.5)
  assert.equal(monthlyThousands.values[1], 9800)
  const monthlyCsv = parsePastedMonthlyText('100,200,300', 'KWH')
  assert.equal(monthlyCsv.parsedCount, 3)
  assert.equal(monthlyCsv.values[0], 100)
  assert.equal(monthlyCsv.values[1], 200)
  assert.equal(monthlyCsv.values[2], 300)
})
