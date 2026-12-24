import test from 'node:test'
import assert from 'node:assert/strict'
import {
  isSurveyAiSupportedFile,
  filterProposals,
  summarizeProposalSelection,
  formatOwnerMissingChecklistText
} from '../surveyAiUtils.js'

test('isSurveyAiSupportedFile 识别支持的文档与图片格式并排除 CAD/旧版 doc', () => {
  assert.equal(isSurveyAiSupportedFile('电费单.PDF'), true)
  assert.equal(isSurveyAiSupportedFile('情况说明.docx'), true)
  assert.equal(isSurveyAiSupportedFile('铭牌.jpg'), true)
  assert.equal(isSurveyAiSupportedFile('bill.xlsx'), true)
  assert.equal(isSurveyAiSupportedFile('总平面.dwg'), false)
  assert.equal(isSurveyAiSupportedFile('旧版文档.doc'), false)
  assert.equal(isSurveyAiSupportedFile('无后缀文件'), false)
})

test('filterProposals 支持隐藏一致项、按板块/动作/高置信度/关键词过滤', () => {
  const sample = [
    { id: '1', sectionKey: 'general', sectionLabel: '总体情况', fieldKey: 'general.buildingAreaM2', fieldLabel: '总建筑面积', action: 'FILL', confidence: 0.95, currentDisplay: '（空）', proposedDisplay: '12000 ㎡', evidence: '建筑面积12000平' },
    { id: '2', sectionKey: 'electricity', sectionLabel: '电力供应', fieldKey: 'electricity.voltageLevel', fieldLabel: '电压等级', action: 'OVERWRITE', confidence: 0.72, currentDisplay: '10kV', proposedDisplay: '35kV', evidence: '35kV进线' },
    { id: '3', sectionKey: 'general', sectionLabel: '总体情况', fieldKey: 'general.unitName', fieldLabel: '单位名称', action: 'SAME', confidence: 0.99, currentDisplay: '第一中学', proposedDisplay: '第一中学', evidence: '第一中学' }
  ]

  assert.deepEqual(filterProposals(sample).map((x) => x.id), ['1', '2'])
  assert.deepEqual(filterProposals(sample, { showSame: true }).map((x) => x.id), ['1', '2', '3'])
  assert.deepEqual(filterProposals(sample, { sectionKey: 'electricity' }).map((x) => x.id), ['2'])
  assert.deepEqual(filterProposals(sample, { actionFilter: 'HIGH_CONF' }).map((x) => x.id), ['1'])
  assert.deepEqual(filterProposals(sample, { actionFilter: 'OVERWRITE' }).map((x) => x.id), ['2'])
  assert.deepEqual(filterProposals(sample, { keyword: '35kv' }).map((x) => x.id), ['2'])
})

test('summarizeProposalSelection 准确汇总各类勾选数量', () => {
  const sample = [
    { id: '1', action: 'FILL' },
    { id: '2', action: 'OVERWRITE' },
    { id: '3', action: 'MERGE_LIST' },
    { id: '4', action: 'FILL' }
  ]
  const res = summarizeProposalSelection(sample, ['1', '2', '3'])
  assert.deepEqual(res, { total: 3, fillCount: 1, overwriteCount: 1, mergeListCount: 1 })
})

test('formatOwnerMissingChecklistText 正确分组缺失项与矛盾核实提示并处理空清单', () => {
  const text = formatOwnerMissingChecklistText({
    projectName: 'XX中学',
    templateShortLabel: '学校',
    missingItems: [
      { section: '电力供应', itemLabel: '近三年度每年电费', guideText: '提供逐月账单' },
      { section: '供暖', itemLabel: '暖气片更换情况', guideText: '' }
    ],
    conflicts: [
      { severity: 'HIGH', title: '供暖面积大于总建筑面积', message: '供暖面积15000㎡大于总建筑面积10000㎡' }
    ]
  })
  assert.match(text, /XX中学/)
  assert.match(text, /学校/)
  assert.match(text, /电力供应：/)
  assert.match(text, /近三年度每年电费（提供逐月账单）/)
  assert.match(text, /需协助复核确认的数据疑问/)
  assert.match(text, /\[重要\] 供暖面积大于总建筑面积/)

  const emptyText = formatOwnerMissingChecklistText({
    projectName: 'XX医院',
    missingItems: [],
    conflicts: []
  })
  assert.match(emptyText, /基本齐备/)
  assert.doesNotMatch(emptyText, /需协助复核确认的数据疑问/)
})
