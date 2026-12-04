export const ASHRAE14_HOURLY_THRESHOLDS = {
  nmbeAbsMaxPct: 10,
  cvRmseMaxPct: 30,
  r2Min: 0.75,
  ipmvpNmbeAbsMaxPct: 5,
  ipmvpCvRmseMaxPct: 20,
  ldcTopBiasWarnPct: 15,
  maxExcludedRatioPct: 25
}

export const SPLIT_STRATEGY_OPTIONS = [
  { label: '5 折按周块交叉验证 (推荐)', value: 'FIVE_FOLD_BLOCK' },
  { label: '单次按周块留出验证', value: 'WEEKLY_BLOCK' },
  { label: '按日类型分层随机留出', value: 'STRATIFIED_RANDOM' }
]

export const HOLDOUT_RATIO_OPTIONS = [
  { label: '留出 10%', value: 0.1 },
  { label: '留出 15%', value: 0.15 },
  { label: '留出 20% (默认)', value: 0.2 },
  { label: '留出 25%', value: 0.25 },
  { label: '留出 30%', value: 0.3 }
]

const ALGORITHM_LABELS = {
  STL_FOURIER_AR: 'STL + 傅里叶 + AR(1)',
  IDW_WEIGHTED: 'IDW 反距离加权',
  NEAREST_COPY: '最近单日复制'
}

export function formatAlgorithmName(code) {
  return ALGORITHM_LABELS[code] || code || '--'
}

export function formatMetricPct(value, digits = 2, withSign = false) {
  if (value === null || value === undefined || value === '' || !Number.isFinite(Number(value))) {
    return '--'
  }
  const num = Number(value)
  const prefix = withSign && num > 0 ? '+' : ''
  return `${prefix}${num.toFixed(digits)}%`
}

export function formatMetricR2(value, digits = 4) {
  if (value === null || value === undefined || value === '' || !Number.isFinite(Number(value))) {
    return '--'
  }
  return Number(value).toFixed(digits)
}

export function resolveComplianceBadge(grade) {
  switch (grade) {
    case 'EXCELLENT_IPMVP':
      return {
        tagType: 'success',
        effect: 'dark',
        shortText: '优秀 · 满足 IPMVP Option D',
        color: '#67C23A'
      }
    case 'PASS_ASHRAE14':
      return {
        tagType: 'success',
        effect: 'light',
        shortText: '合格 · 满足 ASHRAE 14',
        color: '#67C23A'
      }
    case 'FAIL_ASHRAE14':
      return {
        tagType: 'danger',
        effect: 'dark',
        shortText: '未达标 · 超出 ASHRAE 14 容差',
        color: '#F56C6C'
      }
    default:
      return {
        tagType: 'info',
        effect: 'light',
        shortText: '样本不足 · 暂不可评估',
        color: '#909399'
      }
  }
}

export function resolveMetricStatus(metricKey, value) {
  if (value === null || value === undefined || value === '' || !Number.isFinite(Number(value))) {
    return { pass: null, level: 'info', label: '无有效值' }
  }
  const num = Number(value)
  if (metricKey === 'nmbePct') {
    const absVal = Math.abs(num)
    if (absVal <= ASHRAE14_HOURLY_THRESHOLDS.ipmvpNmbeAbsMaxPct) {
      return { pass: true, level: 'success', label: '优于 IPMVP (±5%)' }
    }
    if (absVal <= ASHRAE14_HOURLY_THRESHOLDS.nmbeAbsMaxPct) {
      return { pass: true, level: 'success', label: '满足 ASHRAE 14 (±10%)' }
    }
    return { pass: false, level: 'danger', label: '超出 ±10% 容差' }
  }
  if (metricKey === 'cvRmsePct') {
    if (num <= ASHRAE14_HOURLY_THRESHOLDS.ipmvpCvRmseMaxPct) {
      return { pass: true, level: 'success', label: '优于 IPMVP (≤20%)' }
    }
    if (num <= ASHRAE14_HOURLY_THRESHOLDS.cvRmseMaxPct) {
      return { pass: true, level: 'success', label: '满足 ASHRAE 14 (≤30%)' }
    }
    return { pass: false, level: 'danger', label: '超出 ≤30% 容差' }
  }
  if (metricKey === 'r2') {
    if (num > ASHRAE14_HOURLY_THRESHOLDS.r2Min) {
      return { pass: true, level: 'success', label: '达标 (>0.75)' }
    }
    if (num >= 0.6) {
      return { pass: false, level: 'warning', label: '偏弱 (<0.75)' }
    }
    return { pass: false, level: 'danger', label: '趋势偏差较大' }
  }
  if (metricKey === 'ldcTop10NmbePct') {
    const absVal = Math.abs(num)
    if (absVal <= 10) {
      return { pass: true, level: 'success', label: '峰值吻合良好' }
    }
    if (absVal <= ASHRAE14_HOURLY_THRESHOLDS.ldcTopBiasWarnPct) {
      return { pass: true, level: 'warning', label: '峰值存在轻度偏差' }
    }
    return {
      pass: false,
      level: 'danger',
      label: num > 0 ? '高负荷区低估(>15%)' : '高负荷区高估(>15%)'
    }
  }
  return { pass: null, level: 'info', label: '--' }
}

export function buildValidationRequestPayload({
  projectId,
  taskId = null,
  simForm = {},
  splitStrategy = 'FIVE_FOLD_BLOCK',
  holdoutRatio = 0.2,
  compareAlgorithms = true
} = {}) {
  const ratioNum = Number(holdoutRatio)
  const clampedRatio = Number.isFinite(ratioNum) ? Math.min(0.3, Math.max(0.1, ratioNum)) : 0.2
  return {
    projectId: projectId || simForm.projectId || 1,
    taskId: taskId || null,
    simYear: simForm.simYear || 2026,
    algorithmCode: simForm.algorithmCode || 'STL_FOURIER_AR',
    neighborK: simForm.neighborK || 3,
    arRho: simForm.arRho !== undefined && simForm.arRho !== null ? Number(simForm.arRho) : 0.55,
    noiseSigma: simForm.noiseSigma !== undefined && simForm.noiseSigma !== null ? Number(simForm.noiseSigma) : 0,
    multiMeterMode: simForm.multiMeterMode || 'BY_DATE_DIRECT',
    splitStrategy: splitStrategy || 'FIVE_FOLD_BLOCK',
    holdoutRatio: clampedRatio,
    compareAlgorithms: Boolean(compareAlgorithms)
  }
}
