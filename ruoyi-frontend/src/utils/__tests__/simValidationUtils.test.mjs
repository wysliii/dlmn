import test from 'node:test'
import assert from 'node:assert/strict'
import {
  ASHRAE14_HOURLY_THRESHOLDS,
  formatMetricPct,
  formatMetricR2,
  formatAlgorithmName,
  resolveComplianceBadge,
  resolveMetricStatus,
  buildValidationRequestPayload
} from '../simValidationUtils.js'

test('formatMetricPct 与 formatMetricR2 正确处理空值、符号与小数位', () => {
  assert.equal(formatMetricPct(null), '--')
  assert.equal(formatMetricPct(undefined), '--')
  assert.equal(formatMetricPct(Number.NaN), '--')
  assert.equal(formatMetricPct(3.456, 2, true), '+3.46%')
  assert.equal(formatMetricPct(-4.123, 2, true), '-4.12%')
  assert.equal(formatMetricPct(0, 2, true), '0.00%')
  assert.equal(formatMetricR2(0.891234), '0.8912')
  assert.equal(formatMetricR2(null), '--')
})

test('resolveComplianceBadge 正确映射四档可信度等级', () => {
  assert.equal(resolveComplianceBadge('EXCELLENT_IPMVP').tagType, 'success')
  assert.equal(resolveComplianceBadge('PASS_ASHRAE14').tagType, 'success')
  assert.equal(resolveComplianceBadge('FAIL_ASHRAE14').tagType, 'danger')
  assert.equal(resolveComplianceBadge('NOT_EVALUABLE').tagType, 'info')
  assert.equal(resolveComplianceBadge(undefined).tagType, 'info')
})

test('resolveMetricStatus 准确判定 ASHRAE 14 与 IPMVP 边界', () => {
  assert.equal(ASHRAE14_HOURLY_THRESHOLDS.nmbeAbsMaxPct, 10)
  assert.equal(ASHRAE14_HOURLY_THRESHOLDS.cvRmseMaxPct, 30)

  assert.equal(resolveMetricStatus('nmbePct', -4.9).pass, true)
  assert.equal(resolveMetricStatus('nmbePct', 9.9).pass, true)
  assert.equal(resolveMetricStatus('nmbePct', -10.0).pass, true)
  assert.equal(resolveMetricStatus('nmbePct', 10.01).pass, false)

  assert.equal(resolveMetricStatus('cvRmsePct', 19.5).pass, true)
  assert.equal(resolveMetricStatus('cvRmsePct', 30.0).pass, true)
  assert.equal(resolveMetricStatus('cvRmsePct', 30.1).pass, false)

  assert.equal(resolveMetricStatus('r2', 0.76).pass, true)
  assert.equal(resolveMetricStatus('r2', 0.75).pass, false)

  assert.equal(resolveMetricStatus('ldcTop10NmbePct', 16.2).pass, false)
  assert.match(resolveMetricStatus('ldcTop10NmbePct', 16.2).label, /低估/)
  assert.match(resolveMetricStatus('ldcTop10NmbePct', -16.2).label, /高估/)
})

test('buildValidationRequestPayload 与 formatAlgorithmName 正确组装默认与钳位参数', () => {
  assert.equal(formatAlgorithmName('STL_FOURIER_AR'), 'STL + 傅里叶 + AR(1)')
  assert.equal(formatAlgorithmName('IDW_WEIGHTED'), 'IDW 反距离加权')
  assert.equal(formatAlgorithmName('NEAREST_COPY'), '最近单日复制')

  const payload = buildValidationRequestPayload({
    projectId: 12,
    taskId: 88,
    simForm: {
      simYear: 2025,
      algorithmCode: 'IDW_WEIGHTED',
      neighborK: 4,
      arRho: 0.4,
      noiseSigma: 0.02,
      multiMeterMode: 'PER_METER_INDEPENDENT'
    },
    splitStrategy: 'WEEKLY_BLOCK',
    holdoutRatio: 0.85,
    compareAlgorithms: true
  })

  assert.deepEqual(payload, {
    projectId: 12,
    taskId: 88,
    simYear: 2025,
    algorithmCode: 'IDW_WEIGHTED',
    neighborK: 4,
    arRho: 0.4,
    noiseSigma: 0.02,
    multiMeterMode: 'PER_METER_INDEPENDENT',
    splitStrategy: 'WEEKLY_BLOCK',
    holdoutRatio: 0.3,
    compareAlgorithms: true
  })
})
