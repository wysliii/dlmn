<template>
  <el-card
    :class="['box-card', 'validation-card', { 'is-card-collapsed': !expanded }]"
    shadow="never"
    style="margin-top: 16px; margin-bottom: 16px"
  >
    <template #header>
      <div class="card-header">
        <div class="validation-title-wrap">
          <el-icon><DataAnalysis /></el-icon>
          <span>8760 模拟精度可信度验证（ASHRAE Guideline 14 留出交叉验证）</span>
          <el-tag
            v-if="validationResult"
            :type="complianceBadge.tagType"
            :effect="complianceBadge.effect"
            size="small"
          >
            {{ complianceBadge.shortText }}
          </el-tag>
          <el-tag v-if="validationResult?.evaluable" type="info" size="small">
            评估样本: {{ validationResult.evaluatedDays }} 天 / {{ validationResult.evaluatedHours }} 小时
          </el-tag>
        </div>
        <div class="validation-actions">
          <el-select
            v-model="splitStrategy"
            size="small"
            style="width: 195px"
            :disabled="loading"
            @change="runValidation"
          >
            <el-option
              v-for="opt in SPLIT_STRATEGY_OPTIONS"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
          <el-select
            v-if="splitStrategy !== 'FIVE_FOLD_BLOCK'"
            v-model="holdoutRatio"
            size="small"
            style="width: 125px"
            :disabled="loading"
            @change="runValidation"
          >
            <el-option
              v-for="opt in HOLDOUT_RATIO_OPTIONS"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
          <el-button type="primary" size="small" plain :loading="loading" @click="runValidation">
            <el-icon><Refresh /></el-icon> 重新验证
          </el-button>
          <el-button size="small" @click="expanded = !expanded">
            <span>{{ expanded ? '收起' : '展开' }}</span>
            <el-icon style="margin-left: 4px"><ArrowUp v-if="expanded" /><ArrowDown v-else /></el-icon>
          </el-button>
        </div>
      </div>
    </template>

    <div v-show="expanded" v-loading="loading">
      <el-alert
        v-if="errorMsg"
        type="error"
        :title="errorMsg"
        show-icon
        :closable="false"
        style="margin-bottom: 12px"
      />

      <el-alert
        v-else-if="validationResult && !validationResult.evaluable"
        type="info"
        show-icon
        :closable="false"
        :title="validationResult.message || '当前有效实测天数不足，至少需要 2 天干净实测数据才能执行留出交叉验证。'"
      >
        <template #default>
          <div style="font-size: 12px; color: #606266; margin-top: 4px">
            当前干净可用日：{{ validationResult.totalCleanDays ?? 0 }} 天；异常剔除日：{{ validationResult.excludedAbnormalDays ?? 0 }} 天（占比 {{ formatMetricPct(validationResult.excludedRatioPct) }}）。
            建议导入多日实测负荷数据后再查看 NMBE、CV(RMSE)、R² 与 LDC 峰值吻合度。
          </div>
        </template>
      </el-alert>

      <template v-else-if="validationResult && validationResult.evaluable">
        <!-- 1. 工程告警条 -->
        <el-alert
          v-if="validationResult.warnings && validationResult.warnings.length > 0"
          type="warning"
          show-icon
          :closable="false"
          style="margin-bottom: 14px"
          title="精度诊断提示与 ASHRAE 14 核查要点"
        >
          <template #default>
            <ul class="warning-list">
              <li v-for="(w, idx) in validationResult.warnings" :key="idx">{{ w }}</li>
            </ul>
          </template>
        </el-alert>

        <!-- 2. 核心统计指标卡 -->
        <el-row :gutter="12" style="margin-bottom: 14px">
          <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 8px">
            <div class="metric-tile">
              <div class="metric-head">
                <span>逐时 NMBE（系统偏差）</span>
                <el-tag :type="nmbeStatus.level" size="small">{{ nmbeStatus.label }}</el-tag>
              </div>
              <div class="metric-val" :style="{ color: metricColor(nmbeStatus.level) }">
                {{ formatMetricPct(overall.nmbePct, 2, true) }}
              </div>
              <div class="metric-sub">
                门槛: ASHRAE 14 ±10% / IPMVP ±5%（正值为低估）
              </div>
            </div>
          </el-col>
          <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 8px">
            <div class="metric-tile">
              <div class="metric-head">
                <span>逐时 CV(RMSE)（离散度）</span>
                <el-tag :type="cvStatus.level" size="small">{{ cvStatus.label }}</el-tag>
              </div>
              <div class="metric-val" :style="{ color: metricColor(cvStatus.level) }">
                {{ formatMetricPct(overall.cvRmsePct, 2, false) }}
              </div>
              <div class="metric-sub">
                门槛: ASHRAE 14 ≤30% / IPMVP ≤20%（RMSE={{ formatKw(overall.rmseKw) }} kW）
              </div>
            </div>
          </el-col>
          <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 8px">
            <div class="metric-tile">
              <div class="metric-head">
                <span>趋势拟合优度 R²</span>
                <el-tag :type="r2Status.level" size="small">{{ r2Status.label }}</el-tag>
              </div>
              <div class="metric-val" :style="{ color: metricColor(r2Status.level) }">
                {{ formatMetricR2(overall.r2, 4) }}
              </div>
              <div class="metric-sub">
                门槛: 建议 &gt;0.75（MAE={{ formatKw(overall.maeKw) }} kW，均值={{ formatKw(overall.measuredMeanKw) }} kW）
              </div>
            </div>
          </el-col>
          <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 8px">
            <div class="metric-tile">
              <div class="metric-head">
                <span>LDC 头部 10% 高峰偏差</span>
                <el-tag :type="ldcTop10Status.level" size="small">{{ ldcTop10Status.label }}</el-tag>
              </div>
              <div class="metric-val" :style="{ color: metricColor(ldcTop10Status.level) }">
                {{ formatMetricPct(overall.ldcTop10NmbePct, 2, true) }}
              </div>
              <div class="metric-sub">
                Top20%: {{ formatMetricPct(overall.ldcTop20NmbePct, 2, true) }} · 极值峰偏: {{ formatMetricPct(overall.peakBiasPct, 2, true) }}
              </div>
            </div>
          </el-col>
        </el-row>

        <!-- 3. 多维诊断 Tabs -->
        <el-tabs v-model="activeTab" @tab-change="handleTabChange">
          <el-tab-pane label="算法横向对比" name="compare">
            <el-table :data="validationResult.algorithmComparisons || []" border stripe size="small">
              <el-table-column label="算法模型" min-width="190">
                <template #default="{ row }">
                  <span style="font-weight: 600">{{ row.algorithmLabel || formatAlgorithmName(row.algorithmCode) }}</span>
                  <el-tag v-if="row.currentSelected" type="primary" size="small" style="margin-left: 6px">当前选用</el-tag>
                  <el-tag v-if="row.recommended" type="success" effect="dark" size="small" style="margin-left: 6px">推荐最优</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="NMBE (%)" width="110" align="right">
                <template #default="{ row }">{{ formatMetricPct(row.metrics?.nmbePct, 2, true) }}</template>
              </el-table-column>
              <el-table-column label="CV(RMSE) (%)" width="120" align="right">
                <template #default="{ row }">
                  <span style="font-weight: 700">{{ formatMetricPct(row.metrics?.cvRmsePct, 2, false) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="R²" width="95" align="right">
                <template #default="{ row }">{{ formatMetricR2(row.metrics?.r2, 4) }}</template>
              </el-table-column>
              <el-table-column label="LDC Top10% 偏差" width="135" align="right">
                <template #default="{ row }">{{ formatMetricPct(row.metrics?.ldcTop10NmbePct, 2, true) }}</template>
              </el-table-column>
              <el-table-column label="ASHRAE 14 达标" width="125" align="center">
                <template #default="{ row }">
                  <el-tag :type="row.metrics?.ashrae14HourlyPass ? 'success' : 'danger'" size="small">
                    {{ row.metrics?.ashrae14HourlyPass ? '达标' : '未达标' }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="145" align="center">
                <template #default="{ row }">
                  <el-button
                    v-if="!row.currentSelected && canApplyAlgorithm"
                    type="primary"
                    link
                    size="small"
                    @click="emit('apply-algorithm', row.algorithmCode)"
                  >
                    切换为当前算法
                  </el-button>
                  <span v-else style="font-size: 12px; color: #909399">
                    {{ row.currentSelected ? '使用中' : '只读' }}
                  </span>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane label="分日类型误差" name="daytype">
            <el-table :data="validationResult.dayTypeMetrics || []" border stripe size="small">
              <el-table-column prop="dayTypeLabel" label="日类型" width="120" align="center" />
              <el-table-column label="评估天数 / 小时" width="140" align="center">
                <template #default="{ row }">
                  {{ row.metrics?.dayCount ?? 0 }} 天 / {{ row.metrics?.hourCount ?? 0 }} h
                </template>
              </el-table-column>
              <el-table-column label="实测均值(kW)" width="120" align="right">
                <template #default="{ row }">{{ formatKw(row.metrics?.measuredMeanKw) }}</template>
              </el-table-column>
              <el-table-column label="NMBE (%)" width="110" align="right">
                <template #default="{ row }">{{ formatMetricPct(row.metrics?.nmbePct, 2, true) }}</template>
              </el-table-column>
              <el-table-column label="CV(RMSE) (%)" width="120" align="right">
                <template #default="{ row }">{{ formatMetricPct(row.metrics?.cvRmsePct, 2, false) }}</template>
              </el-table-column>
              <el-table-column label="R²" width="95" align="right">
                <template #default="{ row }">{{ formatMetricR2(row.metrics?.r2, 4) }}</template>
              </el-table-column>
              <el-table-column label="LDC Top10% 偏差" width="140" align="right">
                <template #default="{ row }">{{ formatMetricPct(row.metrics?.ldcTop10NmbePct, 2, true) }}</template>
              </el-table-column>
              <el-table-column label="ASHRAE 14" width="105" align="center">
                <template #default="{ row }">
                  <el-tag :type="row.metrics?.ashrae14HourlyPass ? 'success' : 'danger'" size="small">
                    {{ row.metrics?.ashrae14HourlyPass ? '达标' : '未达标' }}
                  </el-tag>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane label="LDC 负荷持续曲线" name="ldc">
            <div class="tab-tip">
              负荷持续曲线（Load Duration Curve）将实测与模拟小时负荷各自降序排列对比，灰色阴影区为 Top 10% 与 Top 20% 高峰区间，用于检查是否存在削峰失真。
            </div>
            <div ref="ldcChartRef" style="width: 100%; height: 320px"></div>
          </el-tab-pane>

          <el-tab-pane label="逐日留出误差明细" name="details">
            <el-row :gutter="16">
              <el-col :xs="24" :lg="13">
                <el-table
                  :data="validationResult.dayDetails || []"
                  border
                  stripe
                  size="small"
                  max-height="310"
                  highlight-current-row
                  @current-change="handleSelectDayDetail"
                >
                  <el-table-column prop="dataDate" label="日期" width="105" align="center" sortable />
                  <el-table-column label="日类型" width="85" align="center">
                    <template #default="{ row }">
                      {{ row.dayType === 'WORKDAY' ? '工作日' : (row.dayType === 'VACATION' ? '寒暑假' : '非工作日') }}
                    </template>
                  </el-table-column>
                  <el-table-column prop="foldIndex" label="折" width="55" align="center" />
                  <el-table-column label="实测电量" width="95" align="right">
                    <template #default="{ row }">{{ formatKw(row.actualEnergyKwh, 1) }}</template>
                  </el-table-column>
                  <el-table-column label="模拟电量" width="95" align="right">
                    <template #default="{ row }">{{ formatKw(row.simulatedEnergyKwh, 1) }}</template>
                  </el-table-column>
                  <el-table-column prop="dailyBiasPct" label="日偏差%" width="95" align="right" sortable>
                    <template #default="{ row }">{{ formatMetricPct(row.dailyBiasPct, 2, true) }}</template>
                  </el-table-column>
                  <el-table-column prop="dailyCvRmsePct" label="CV(RMSE)%" width="110" align="right" sortable>
                    <template #default="{ row }">{{ formatMetricPct(row.dailyCvRmsePct, 2, false) }}</template>
                  </el-table-column>
                </el-table>
              </el-col>
              <el-col :xs="24" :lg="11">
                <div ref="dayCompareChartRef" style="width: 100%; height: 310px"></div>
              </el-col>
            </el-row>
          </el-tab-pane>
        </el-tabs>
      </template>
    </div>
  </el-card>
</template>

<script setup>
import { ref, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import echarts, { canInitChart, createChartResizeController } from '@/utils/echarts'
import { simApi } from '@/api/loadsim'
import {
  SPLIT_STRATEGY_OPTIONS,
  HOLDOUT_RATIO_OPTIONS,
  formatMetricPct,
  formatMetricR2,
  formatAlgorithmName,
  resolveComplianceBadge,
  resolveMetricStatus,
  buildValidationRequestPayload
} from '@/utils/simValidationUtils'

const props = defineProps({
  projectId: { type: [Number, String], default: null },
  taskId: { type: [Number, String], default: null },
  simForm: { type: Object, default: () => ({}) },
  canApplyAlgorithm: { type: Boolean, default: false }
})

const emit = defineEmits(['apply-algorithm'])

const expanded = ref(true)
const loading = ref(false)
const errorMsg = ref('')
const validationResult = ref(null)
const splitStrategy = ref('FIVE_FOLD_BLOCK')
const holdoutRatio = ref(0.2)
const activeTab = ref('compare')
const selectedDayDetail = ref(null)

const ldcChartRef = ref(null)
const dayCompareChartRef = ref(null)
let ldcChart = null
let dayCompareChart = null

const overall = computed(() => validationResult.value?.overallMetrics || {})
const complianceBadge = computed(() => resolveComplianceBadge(validationResult.value?.complianceGrade))
const nmbeStatus = computed(() => resolveMetricStatus('nmbePct', overall.value.nmbePct))
const cvStatus = computed(() => resolveMetricStatus('cvRmsePct', overall.value.cvRmsePct))
const r2Status = computed(() => resolveMetricStatus('r2', overall.value.r2))
const ldcTop10Status = computed(() => resolveMetricStatus('ldcTop10NmbePct', overall.value.ldcTop10NmbePct))

const metricColor = (level) => {
  if (level === 'success') return '#67C23A'
  if (level === 'warning') return '#E6A23C'
  if (level === 'danger') return '#F56C6C'
  return '#909399'
}

const formatKw = (val, digits = 2) => {
  if (val === null || val === undefined || !Number.isFinite(Number(val))) return '--'
  return Number(val).toFixed(digits)
}

const disposeCharts = () => {
  if (ldcChart) {
    ldcChart.dispose()
    ldcChart = null
  }
  if (dayCompareChart) {
    dayCompareChart.dispose()
    dayCompareChart = null
  }
}

const renderLdcChart = () => {
  nextTick(() => {
    if (!ldcChartRef.value || activeTab.value !== 'ldc') return
    chartResizer.observe(ldcChartRef.value)
    if (!canInitChart(ldcChartRef.value)) return
    const pts = validationResult.value?.ldcCurve || []
    if (!pts.length) return
    if (!ldcChart) {
      ldcChart = echarts.init(ldcChartRef.value)
    }
    const labels = pts.map((p) => `${Number(p.percentilePct).toFixed(1)}%`)
    const actualData = pts.map((p) => Number(p.actualKw))
    const simData = pts.map((p) => Number(p.simulatedKw))
    let top10Idx = 0
    let top20Idx = 0
    for (let i = pts.length - 1; i >= 0; i--) {
      if (top10Idx === 0 && pts[i].inTop10) top10Idx = i
      if (top20Idx === 0 && pts[i].inTop20) top20Idx = i
    }

    ldcChart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: ['实测负荷 LDC (kW)', '模拟负荷 LDC (kW)'] },
      grid: { left: '56px', right: '24px', top: '42px', bottom: '36px' },
      xAxis: { type: 'category', name: '持续百分位', nameLocation: 'middle', nameGap: 22, data: labels },
      yAxis: { type: 'value', name: '功率(kW)' },
      series: [
        {
          name: '实测负荷 LDC (kW)',
          type: 'line',
          showSymbol: false,
          smooth: true,
          lineStyle: { width: 2.5, color: '#67C23A' },
          data: actualData,
          markArea: {
            silent: true,
            data: [
              [
                { name: 'Top 10%', xAxis: 0, itemStyle: { color: 'rgba(245, 108, 108, 0.12)' } },
                { xAxis: top10Idx }
              ],
              [
                { name: 'Top 20%', xAxis: top10Idx, itemStyle: { color: 'rgba(230, 162, 60, 0.08)' } },
                { xAxis: top20Idx }
              ]
            ]
          }
        },
        {
          name: '模拟负荷 LDC (kW)',
          type: 'line',
          showSymbol: false,
          smooth: true,
          lineStyle: { width: 2.2, type: 'dashed', color: '#409EFF' },
          data: simData
        }
      ]
    }, true)
    ldcChart.resize()
  })
}

const renderDayCompareChart = () => {
  nextTick(() => {
    if (!dayCompareChartRef.value || activeTab.value !== 'details') return
    chartResizer.observe(dayCompareChartRef.value)
    if (!canInitChart(dayCompareChartRef.value)) return
    const detail = selectedDayDetail.value
    if (!detail) return
    if (!dayCompareChart) {
      dayCompareChart = echarts.init(dayCompareChartRef.value)
    }
    const hours = Array.from({ length: 24 }, (_, h) => `${String(h).padStart(2, '0')}:00`)
    dayCompareChart.setOption({
      title: {
        text: `${detail.dataDate} 留出日 24h 实测 vs 模拟对比`,
        left: 'center',
        textStyle: { fontSize: 13, fontWeight: 600 }
      },
      tooltip: { trigger: 'axis' },
      legend: { data: ['实测功率(kW)', '模拟预测(kW)'], top: 24 },
      grid: { left: '52px', right: '20px', top: '54px', bottom: '28px' },
      xAxis: { type: 'category', data: hours },
      yAxis: { type: 'value', name: 'kW' },
      series: [
        {
          name: '实测功率(kW)',
          type: 'line',
          smooth: true,
          lineStyle: { width: 2.5, color: '#67C23A' },
          data: detail.actualHourlyKw || []
        },
        {
          name: '模拟预测(kW)',
          type: 'line',
          smooth: true,
          lineStyle: { width: 2, type: 'dashed', color: '#409EFF' },
          data: detail.simulatedHourlyKw || []
        }
      ]
    }, true)
    dayCompareChart.resize()
  })
}

const handleSelectDayDetail = (row) => {
  if (row) {
    selectedDayDetail.value = row
    renderDayCompareChart()
  }
}

const handleTabChange = (tabName) => {
  if (tabName === 'ldc') {
    renderLdcChart()
  } else if (tabName === 'details') {
    renderDayCompareChart()
  }
}

const handleResize = () => {
  if (activeTab.value === 'ldc' && canInitChart(ldcChartRef.value)) {
    if (!ldcChart && validationResult.value?.ldcCurve?.length) {
      renderLdcChart()
    } else {
      ldcChart?.resize()
    }
  }
  if (activeTab.value === 'details' && canInitChart(dayCompareChartRef.value)) {
    if (!dayCompareChart && selectedDayDetail.value) {
      renderDayCompareChart()
    } else {
      dayCompareChart?.resize()
    }
  }
}
const chartResizer = createChartResizeController(handleResize)

let requestSeq = 0

const runValidation = async () => {
  if (!props.projectId) return
  const seq = ++requestSeq
  loading.value = true
  errorMsg.value = ''
  try {
    const payload = buildValidationRequestPayload({
      projectId: props.projectId,
      taskId: props.taskId,
      simForm: props.simForm,
      splitStrategy: splitStrategy.value,
      holdoutRatio: holdoutRatio.value,
      compareAlgorithms: true
    })
    const res = await simApi.validateSimulation(payload, { silentError: true })
    if (seq !== requestSeq) return
    validationResult.value = res.data || null
    if (!validationResult.value?.evaluable) {
      disposeCharts()
      selectedDayDetail.value = null
      return
    }
    const details = validationResult.value.dayDetails || []
    selectedDayDetail.value = details[0] || null
    if (activeTab.value === 'ldc') {
      renderLdcChart()
    } else if (activeTab.value === 'details') {
      renderDayCompareChart()
    }
  } catch (err) {
    if (seq !== requestSeq) return
    errorMsg.value = err?.message || '精度验证请求失败'
    disposeCharts()
  } finally {
    if (seq === requestSeq) {
      loading.value = false
    }
  }
}

watch(
  () => props.projectId,
  () => {
    disposeCharts()
    validationResult.value = null
    selectedDayDetail.value = null
    runValidation()
  }
)

watch(expanded, (val) => {
  if (val) {
    nextTick(() => {
      if (activeTab.value === 'ldc') renderLdcChart()
      if (activeTab.value === 'details') renderDayCompareChart()
      handleResize()
    })
  }
})

onMounted(() => {
  if (props.projectId) {
    runValidation()
  }
})

onBeforeUnmount(() => {
  chartResizer.dispose()
  disposeCharts()
})

defineExpose({ runValidation })
</script>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}
.validation-title-wrap {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 600;
  flex-wrap: wrap;
}
.validation-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.warning-list {
  margin: 4px 0 0 0;
  padding-left: 18px;
  font-size: 12px;
  line-height: 1.6;
}
.metric-tile {
  border: 1px solid var(--el-border-color-lighter, #ebeef5);
  border-radius: 6px;
  padding: 12px 14px;
  background: var(--el-fill-color-blank, #ffffff);
  height: 100%;
  box-sizing: border-box;
}
.metric-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  font-size: 12px;
  color: #606266;
}
.metric-val {
  font-size: 22px;
  font-weight: 700;
  margin: 6px 0 4px 0;
}
.metric-sub {
  font-size: 11px;
  color: #909399;
  line-height: 1.4;
}
.tab-tip {
  font-size: 12px;
  color: #606266;
  margin-bottom: 8px;
}
.is-card-collapsed :deep(.el-card__header) {
  border-bottom: none !important;
}

@media (max-width: 768px) {
  .validation-actions {
    width: 100%;
  }
  .validation-actions .el-select {
    flex: 1 1 140px;
    width: auto !important;
    max-width: 100%;
  }
  .metric-val {
    font-size: 18px;
  }
}
</style>
