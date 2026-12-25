<template>
  <el-card v-loading="calculating" shadow="never" class="hl-card result-card">
    <template #header>
      <div class="res-head">
        <div class="es-sec-title">
          <el-icon><DataAnalysis /></el-icon>
          <span>计算结果汇总（设计工况毛热负荷 · {{ scenarioLabel }}）</span>
          <el-tag v-if="checks.canSaveAndExport" size="small" type="success" effect="dark">校验通过 · 可保存与导出</el-tag>
          <el-tag v-else size="small" type="warning" effect="dark">试算预览（补齐/对齐后可保存与导出）</el-tag>
        </div>
        <div class="res-head-actions">
          <el-button
            v-if="!readonly && !checks.areaAligned && checks.areaSumM2 > 0"
            size="small"
            type="primary"
            plain
            @click="$emit('align-totals', 'area')"
          >
            一键以明细合计更新总面积 ({{ checks.areaSumM2 }} ㎡)
          </el-button>
          <el-button
            v-if="!readonly && checks.personsCheckRequired && !checks.personsAligned"
            size="small"
            type="primary"
            plain
            @click="$emit('align-totals', 'persons')"
          >
            一键以明细合计更新总人数 ({{ checks.personsSum }} 人)
          </el-button>
        </div>
      </div>
    </template>

    <!-- 校验阻断原因条（不隐藏下方已算出的试算结果） -->
    <el-alert
      v-if="!checks.canSaveAndExport && (checks.blockReasons?.length || 0) > 0"
      type="warning"
      show-icon
      :closable="false"
      style="margin-bottom: 12px"
      :title="`当前处于试算状态，以下事项补齐后即可保存与导出正式计算书：${checks.blockReasons.join('；')}`"
    />

    <!-- 字段范围错误列表 -->
    <el-alert
      v-if="fieldErrors.length > 0"
      type="error"
      show-icon
      :closable="false"
      style="margin-bottom: 12px"
    >
      <template #title>存在 {{ fieldErrors.length }} 项输入范围错误，请修正：</template>
      <div v-for="(err, idx) in fieldErrors.slice(0, 5)" :key="idx" class="err-line">· {{ err.message }}</div>
    </el-alert>

    <!-- 双工况改造前后削峰对比条 -->
    <div v-if="comparison" class="cmp-strip">
      <div class="cmp-title">
        <el-icon><TrendCharts /></el-icon>
        <span>现状基准 vs 围护节能改造后 峰值热负荷对比</span>
      </div>
      <div class="cmp-metrics">
        <div class="cmp-cell">
          <span class="cmp-lbl">改造前设计热负荷</span>
          <span class="cmp-val">{{ fmt1(comparison.baselineLoadKw) }} kW <small>({{ fmt1(comparison.baselineHeatIndexWm2) }} W/㎡)</small></span>
        </div>
        <div class="cmp-arrow">→</div>
        <div class="cmp-cell">
          <span class="cmp-lbl">改造后设计热负荷</span>
          <span class="cmp-val text-cyan">{{ fmt1(comparison.retrofitLoadKw) }} kW <small>({{ fmt1(comparison.retrofitHeatIndexWm2) }} W/㎡)</small></span>
        </div>
        <div class="cmp-cell cmp-highlight">
          <span class="cmp-lbl">峰值负荷削减量</span>
          <span class="cmp-val text-emerald">
            {{ comparison.savedLoadKw >= 0 ? '-' : '+' }}{{ fmt1(Math.abs(comparison.savedLoadKw)) }} kW
            <small>({{ comparison.savedLoadPct >= 0 ? '-' : '+' }}{{ fmt1(Math.abs(comparison.savedLoadPct)) }}%)</small>
          </span>
        </div>
        <div class="cmp-cell">
          <span class="cmp-lbl">围护 / 冷风削减</span>
          <span class="cmp-val">{{ fmt1(comparison.savedEnvelopeKw) }} / {{ fmt1(comparison.savedInfiltrationKw) }} kW</span>
        </div>
      </div>
    </div>

    <!-- 8 项核心 KPI 卡片 -->
    <div class="kpi-grid">
      <div class="kpi-tile kpi-primary">
        <div class="k-lbl">设计热负荷合计</div>
        <div class="k-val text-blue">{{ fmt1(totals.designLoadKw) }} <span class="k-unit">kW</span></div>
      </div>
      <div class="kpi-tile kpi-emerald">
        <div class="k-lbl">综合热指标</div>
        <div class="k-val text-emerald">{{ fmt1(totals.heatIndexWm2) }} <span class="k-unit">W/㎡</span></div>
      </div>
      <div class="kpi-tile">
        <div class="k-lbl">围护传热合计</div>
        <div class="k-val">{{ fmt1(totals.envelopeKw) }} <span class="k-unit">kW</span></div>
      </div>
      <div class="kpi-tile">
        <div class="k-lbl">冷风负荷合计</div>
        <div class="k-val">{{ fmt1(totals.infiltrationKw) }} <span class="k-unit">kW</span></div>
      </div>
      <div class="kpi-tile">
        <div class="k-lbl">供暖面积合计</div>
        <div class="k-val">{{ fmt0(totals.areaM2) }} <span class="k-unit">㎡</span></div>
      </div>
      <div class="kpi-tile">
        <div class="k-lbl">加权平均室温</div>
        <div class="k-val">{{ fmt1(totals.weightedIndoorTempC) }} <span class="k-unit">℃</span></div>
      </div>
      <div class="kpi-tile">
        <div class="k-lbl">单位面积冷风</div>
        <div class="k-val">{{ fmt1(totals.infiltrationWm2) }} <span class="k-unit">W/㎡</span></div>
      </div>
      <div class="kpi-tile">
        <div class="k-lbl">室外计算温度</div>
        <div class="k-val">{{ fmt1(outdoorTempC) }} <span class="k-unit">℃</span></div>
      </div>
    </div>

    <!-- 分热区设计热负荷结果汇总表 -->
    <el-table :data="summaryRows" border size="small" class="summary-table" :row-class-name="summaryRowClass">
      <el-table-column prop="name" label="热区" min-width="125" fixed="left">
        <template #default="{ row }">
          <span :class="{ 'tot-text': row._isTotal }">{{ row.name }}</span>
          <el-tag v-if="row.incomplete" size="small" type="warning" effect="plain" style="margin-left: 6px">待补参数</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="围护传热 (kW)" min-width="115" align="right">
        <template #default="{ row }">{{ row.incomplete ? '—' : fmt1(row.envelopeKw) }}</template>
      </el-table-column>
      <el-table-column label="冷风负荷 (kW)" min-width="115" align="right">
        <template #default="{ row }">{{ row.incomplete ? '—' : fmt1(row.infiltrationKw) }}</template>
      </el-table-column>
      <el-table-column label="设计热负荷 (kW)" min-width="125" align="right">
        <template #default="{ row }">
          <b :class="row._isTotal ? 'tot-text' : 'text-blue'">{{ row.incomplete ? '—' : fmt1(row.designLoadKw) }}</b>
        </template>
      </el-table-column>
      <el-table-column label="热指标 (W/㎡)" min-width="115" align="right">
        <template #default="{ row }">{{ row.incomplete ? '—' : fmt1(row.heatIndexWm2) }}</template>
      </el-table-column>
      <el-table-column label="供暖面积 (㎡)" min-width="110" align="right">
        <template #default="{ row }">{{ fmt0(row.areaM2) }}</template>
      </el-table-column>
      <el-table-column label="人数" width="82" align="right">
        <template #default="{ row }">{{ row.persons ?? 0 }}</template>
      </el-table-column>
      <el-table-column label="高度附加" width="88" align="right">
        <template #default="{ row }">{{ row._isTotal || row.incomplete ? '—' : `${(Number(row.heightAddRate || 0) * 100).toFixed(1)}%` }}</template>
      </el-table-column>
      <el-table-column v-if="includeGains" label="白天净负荷 (kW)" min-width="125" align="right">
        <template #default="{ row }">{{ row._isTotal ? '各自时刻' : (row.incomplete ? '—' : fmt1(row.dayNetLoadKw)) }}</template>
      </el-table-column>
    </el-table>

    <!-- 3 张可视化图表 -->
    <el-row :gutter="14" class="charts-row">
      <el-col :xs="24" :lg="9">
        <div class="chart-box">
          <div class="chart-title">分热区围护传热与冷风构成 (kW)</div>
          <div ref="stackChartRef" class="chart-canvas"></div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="7">
        <div class="chart-box">
          <div class="chart-title">全项目五项失热占比</div>
          <div ref="pieChartRef" class="chart-canvas"></div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="8">
        <div class="chart-box">
          <div class="chart-title">各热区面积热指标 (W/㎡ · 绿色带 45~65)</div>
          <div ref="indexChartRef" class="chart-canvas"></div>
        </div>
      </el-col>
    </el-row>

    <!-- 围护结构逐面失热明细（可折叠） -->
    <el-collapse v-model="expandedPanels" class="detail-collapse">
      <el-collapse-item name="faces" :title="`展开查看：围护结构逐面失热明细（共 ${allFaces.length} 面 · Q = U×F×ΔT×k×(1+hr)÷1000）`">
        <el-table :data="allFaces" border size="small" max-height="360">
          <el-table-column prop="zoneName" label="热区" width="120" fixed="left" />
          <el-table-column prop="partLabel" label="部位" width="76" align="center" />
          <el-table-column prop="tier" label="构造档" min-width="135" />
          <el-table-column label="U 值" width="76" align="right">
            <template #default="{ row }">{{ Number(row.u || 0).toFixed(2) }}</template>
          </el-table-column>
          <el-table-column label="面积 (㎡)" width="96" align="right">
            <template #default="{ row }">{{ fmt0(row.areaM2) }}</template>
          </el-table-column>
          <el-table-column label="ΔT (℃)" width="80" align="right">
            <template #default="{ row }">{{ fmt1(row.deltaT) }}</template>
          </el-table-column>
          <el-table-column label="修正 k" width="76" align="right">
            <template #default="{ row }">{{ Number(row.k || 1).toFixed(2) }}</template>
          </el-table-column>
          <el-table-column label="高度附加" width="84" align="right">
            <template #default="{ row }">{{ (Number(row.heightAddRate || 0) * 100).toFixed(1) }}%</template>
          </el-table-column>
          <el-table-column label="失热 (kW)" width="96" align="right">
            <template #default="{ row }"><b>{{ fmt1(row.lossKw) }}</b></template>
          </el-table-column>
        </el-table>
      </el-collapse-item>
    </el-collapse>

    <!-- 工程经验软提醒 -->
    <div v-if="warnings.length > 0" class="warnings-box">
      <div class="warnings-head">工程经验复核提醒（不阻断保存与导出）：</div>
      <div v-for="(w, idx) in warnings" :key="idx" class="warning-line">· {{ w.message }}</div>
    </div>

    <!-- 底部固定口径提醒 -->
    <div class="key-reminder">
      <strong>关键提醒：</strong>峰值功率 ≠ 采暖季耗热量（GJ），不能用「设计热负荷 × 小时数」估算全年热量。体育馆等净高 &gt; 4 m 空间已按 GB 50736-2012 第 5.2.7 条自动附加围护失热；设备容量选型应取「设计热负荷」，不取白天净负荷。
    </div>
  </el-card>
</template>

<script setup>
import { ref, computed, watch, nextTick, onMounted, onBeforeUnmount } from 'vue'
import * as echarts from 'echarts'

const props = defineProps({
  scenarioResult: { type: Object, default: () => ({}) },
  comparison: { type: Object, default: null },
  scenarioLabel: { type: String, default: '现状基准工况' },
  outdoorTempC: { type: Number, default: null },
  includeGains: { type: Boolean, default: false },
  calculating: { type: Boolean, default: false },
  readonly: { type: Boolean, default: false }
})

defineEmits(['align-totals'])

const expandedPanels = ref([])
const stackChartRef = ref(null)
const pieChartRef = ref(null)
const indexChartRef = ref(null)

let stackChart = null
let pieChart = null
let indexChart = null
let resizeObserver = null

const checks = computed(() => props.scenarioResult?.checks || {})
const totals = computed(() => props.scenarioResult?.totals || {})
const warnings = computed(() => props.scenarioResult?.warnings || [])
const fieldErrors = computed(() => props.scenarioResult?.fieldErrors || [])
const zoneResults = computed(() => props.scenarioResult?.zones || [])

const summaryRows = computed(() => {
  const rows = zoneResults.value.map((z) => ({ ...z, _isTotal: false }))
  rows.push({
    name: '合计',
    envelopeKw: totals.value.envelopeKw || 0,
    infiltrationKw: totals.value.infiltrationKw || 0,
    designLoadKw: totals.value.designLoadKw || 0,
    heatIndexWm2: totals.value.heatIndexWm2,
    areaM2: totals.value.areaM2 || 0,
    persons: totals.value.persons || 0,
    incomplete: false,
    _isTotal: true
  })
  return rows
})

const allFaces = computed(() => {
  const list = []
  for (const z of zoneResults.value) {
    if (z.incomplete || !Array.isArray(z.faces)) continue
    for (const f of z.faces) {
      list.push({ zoneName: z.name, ...f })
    }
  }
  return list
})

function summaryRowClass({ row }) {
  return row._isTotal ? 'hl-total-row' : ''
}

function fmt1(v) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return '-'
  return Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 1, maximumFractionDigits: 1 })
}

function fmt0(v) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return '-'
  return Math.round(Number(v)).toLocaleString('zh-CN')
}

function renderCharts() {
  const validZones = zoneResults.value.filter((z) => !z.incomplete)
  const names = validZones.map((z) => z.name || '热区')

  if (stackChartRef.value) {
    if (!stackChart) stackChart = echarts.init(stackChartRef.value)
    stackChart.setOption({
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      legend: { bottom: 0, textStyle: { fontSize: 11 } },
      grid: { top: 14, left: 48, right: 16, bottom: 38 },
      xAxis: { type: 'category', data: names, axisLabel: { fontSize: 11, interval: 0, rotate: names.length > 6 ? 25 : 0 } },
      yAxis: { type: 'value', name: 'kW', nameTextStyle: { fontSize: 11 }, axisLabel: { fontSize: 11 } },
      series: [
        { name: '围护传热', type: 'bar', stack: 'load', itemStyle: { color: '#1d4ed8' }, data: validZones.map((z) => Number((z.envelopeKw || 0).toFixed(1))) },
        { name: '冷风渗透', type: 'bar', stack: 'load', itemStyle: { color: '#0891b2' }, data: validZones.map((z) => Number((z.infiltrationKw || 0).toFixed(1))) }
      ]
    })
  }

  if (pieChartRef.value) {
    if (!pieChart) pieChart = echarts.init(pieChartRef.value)
    const bp = totals.value.byPart || {}
    const pieData = [
      { name: '外墙', value: Number((bp.wall || 0).toFixed(1)), itemStyle: { color: '#1d4ed8' } },
      { name: '外窗', value: Number((bp.win || 0).toFixed(1)), itemStyle: { color: '#0284c7' } },
      { name: '屋面', value: Number((bp.roof || 0).toFixed(1)), itemStyle: { color: '#059669' } },
      { name: '地面', value: Number((bp.floor || 0).toFixed(1)), itemStyle: { color: '#d97706' } },
      { name: '冷风渗透', value: Number((bp.infiltration || 0).toFixed(1)), itemStyle: { color: '#0891b2' } }
    ]
    pieChart.setOption({
      tooltip: { trigger: 'item', formatter: '{b}: {c} kW ({d}%)' },
      legend: { bottom: 0, textStyle: { fontSize: 11 } },
      series: [{
        type: 'pie',
        radius: ['42%', '68%'],
        center: ['50%', '44%'],
        label: { fontSize: 11, formatter: '{b}\n{d}%' },
        data: pieData
      }]
    })
  }

  if (indexChartRef.value) {
    if (!indexChart) indexChart = echarts.init(indexChartRef.value)
    indexChart.setOption({
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      grid: { top: 14, left: 74, right: 26, bottom: 28 },
      xAxis: { type: 'value', name: 'W/㎡', nameTextStyle: { fontSize: 11 }, axisLabel: { fontSize: 11 } },
      yAxis: { type: 'category', data: names, axisLabel: { fontSize: 11 } },
      series: [{
        name: '面积热指标',
        type: 'bar',
        barMaxWidth: 20,
        data: validZones.map((z) => {
          const val = Number((z.heatIndexWm2 || 0).toFixed(1))
          return {
            value: val,
            itemStyle: { color: val > 65 ? '#d97706' : (val < 45 ? '#0891b2' : '#059669') }
          }
        }),
        label: { show: true, position: 'right', fontSize: 11, formatter: '{c}' },
        markArea: {
          silent: true,
          itemStyle: { color: 'rgba(5, 150, 105, 0.10)' },
          data: [[{ xAxis: 45 }, { xAxis: 65 }]]
        }
      }]
    })
  }
}

watch(() => props.scenarioResult, () => {
  nextTick(renderCharts)
}, { deep: true })

onMounted(() => {
  nextTick(renderCharts)
  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(() => {
      stackChart?.resize()
      pieChart?.resize()
      indexChart?.resize()
    })
    if (stackChartRef.value) resizeObserver.observe(stackChartRef.value)
    if (pieChartRef.value) resizeObserver.observe(pieChartRef.value)
    if (indexChartRef.value) resizeObserver.observe(indexChartRef.value)
  }
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  stackChart?.dispose()
  pieChart?.dispose()
  indexChart?.dispose()
})
</script>

<style scoped>
.result-card {
  margin-bottom: 14px;
}
.res-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.res-head-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.err-line {
  font-size: 12px;
  line-height: 1.6;
}
.cmp-strip {
  background: linear-gradient(135deg, rgba(29, 78, 216, 0.06), rgba(5, 150, 105, 0.08));
  border: 1px solid rgba(5, 150, 105, 0.25);
  border-radius: 10px;
  padding: 12px 16px;
  margin-bottom: 14px;
}
.cmp-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 700;
  color: #0b1730;
  margin-bottom: 8px;
}
.cmp-metrics {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.cmp-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.cmp-highlight {
  padding: 4px 12px;
  border-radius: 8px;
  background: rgba(5, 150, 105, 0.12);
}
.cmp-lbl {
  font-size: 11.5px;
  color: #475569;
}
.cmp-val {
  font-size: 15px;
  font-weight: 700;
  color: #0b1730;
  font-variant-numeric: tabular-nums;
}
.cmp-val small {
  font-size: 12px;
  font-weight: 500;
  color: #475569;
}
.cmp-arrow {
  font-size: 18px;
  font-weight: 700;
  color: #64748b;
}
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(168px, 1fr));
  gap: 10px;
  margin-bottom: 14px;
}
.kpi-tile {
  background: #f8fafc;
  border: 1px solid rgba(148, 163, 184, 0.28);
  border-radius: 10px;
  padding: 11px 14px;
}
.kpi-primary {
  background: rgba(29, 78, 216, 0.06);
  border-color: rgba(29, 78, 216, 0.25);
}
.kpi-emerald {
  background: rgba(5, 150, 105, 0.06);
  border-color: rgba(5, 150, 105, 0.25);
}
.k-lbl {
  font-size: 12px;
  color: #64748b;
}
.k-val {
  font-size: 19px;
  font-weight: 700;
  color: #0b1730;
  margin-top: 3px;
  font-variant-numeric: tabular-nums;
}
.k-unit {
  font-size: 12px;
  font-weight: 500;
  color: #64748b;
}
.text-blue { color: #1d4ed8; }
.text-cyan { color: #0891b2; }
.text-emerald { color: #059669; }
.summary-table {
  margin-bottom: 14px;
}
.summary-table :deep(.hl-total-row td) {
  background: rgba(29, 78, 216, 0.08) !important;
  font-weight: 700;
}
.tot-text {
  font-weight: 700;
  color: #1e3a8a;
}
.charts-row {
  margin-bottom: 14px;
}
.chart-box {
  background: #f8fafc;
  border: 1px solid rgba(148, 163, 184, 0.24);
  border-radius: 10px;
  padding: 10px 12px;
  margin-bottom: 10px;
}
.chart-title {
  font-size: 12.5px;
  font-weight: 600;
  color: #334155;
  margin-bottom: 6px;
}
.chart-canvas {
  width: 100%;
  height: 235px;
}
.detail-collapse {
  margin-bottom: 12px;
}
.warnings-box {
  background: rgba(255, 251, 235, 0.72);
  border: 1px solid rgba(252, 211, 77, 0.52);
  border-radius: 10px;
  padding: 10px 14px;
  margin-bottom: 12px;
  font-size: 12.5px;
  color: #92400e;
}
.warnings-head {
  font-weight: 700;
  margin-bottom: 4px;
}
.warning-line {
  line-height: 1.6;
}
.key-reminder {
  background: rgba(241, 246, 253, 0.78);
  border: 1px solid rgba(147, 197, 253, 0.5);
  border-radius: 10px;
  padding: 10px 14px;
  font-size: 12.5px;
  color: #1e3a8a;
  line-height: 1.6;
}
@media (max-width: 768px) {
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
  }
  .kpi-tile {
    padding: 9px 11px;
  }
  .k-val {
    font-size: 16px;
  }
  .cmp-metrics {
    flex-direction: column;
    align-items: stretch;
    gap: 8px;
  }
  .cmp-arrow {
    display: none;
  }
  .chart-canvas {
    height: 205px;
  }
}
</style>
