<template>
  <div>
    <el-card v-if="projectStore.currentProject" class="box-card" shadow="never">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><WarnTriangleFilled /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              【{{ projectStore.currentProject.projectName }}】数据质量检查与异常日处置中心
            </h3>
            <p class="es-banner-desc">
              自动检出夜间大于白天、休息日高于工作日、寒暑假低负荷及缺测/突变异常日，支持自动剔除与人工处置（被剔除的异常日不参与 8760 模拟参考池）。
            </p>
          </div>
        </div>
      </div>
    </el-card>

    <!-- 操作栏与核心健康度指标 -->
    <el-card shadow="never" style="margin-bottom: 14px">
      <template #header>
        <div class="card-header">
          <span><el-icon><WarnTriangleFilled /></el-icon> 数据质量检查与异常日处置中心</span>
          <div v-if="authStore.hasPermi('loadsim:quality:handle')" style="display: flex; gap: 8px; align-items: center; flex-wrap: wrap">
            <el-switch v-model="autoExcludeHigh" active-text="高危异常自动剔除" />
            <el-button type="primary" :loading="scanning" @click="runScan">
              <el-icon><Search /></el-icon> 一键质量扫描
            </el-button>
            <el-button type="danger" plain :disabled="selectedIds.length === 0" @click="batchHandle('EXCLUDE')">
              批量标为异常剔除
            </el-button>
            <el-button type="warning" plain :disabled="selectedIds.length === 0" @click="batchHandle('MARK_VACATION')">
              批量标为寒暑假
            </el-button>
            <el-button type="success" plain :disabled="selectedIds.length === 0" @click="batchHandle('KEEP')">
              批量保留正常
            </el-button>
          </div>
        </div>
      </template>

      <el-row :gutter="14">
        <el-col :xs="12" :sm="8" :md="4" style="margin-bottom: 10px">
          <el-statistic title="已汇总总天数" :value="overview.totalDays || 0" suffix="天" />
        </el-col>
        <el-col :xs="12" :sm="8" :md="4" style="margin-bottom: 10px">
          <el-statistic title="正常可用天数" :value="overview.normalDays || 0" suffix="天" />
        </el-col>
        <el-col :xs="12" :sm="8" :md="4" style="margin-bottom: 10px">
          <el-statistic title="异常剔除(不参模拟)" :value="overview.excludedDays || 0" suffix="天" />
        </el-col>
        <el-col :xs="12" :sm="8" :md="4" style="margin-bottom: 10px">
          <el-statistic title="待核查天数" :value="overview.suspectDays || 0" suffix="天" />
        </el-col>
        <el-col :xs="12" :sm="8" :md="4" style="margin-bottom: 10px">
          <el-statistic title="干净工作日 vs 休息日均值(kWh)" :value="fmtVal(overview.cleanWorkdayAvgWh)">
            <template #suffix>
              <span style="font-size: 12px; color: #909399"> / {{ fmtVal(overview.cleanNonWorkdayAvgWh) }}</span>
            </template>
          </el-statistic>
        </el-col>
        <el-col :xs="12" :sm="8" :md="4" style="margin-bottom: 10px">
          <el-statistic title="干净白天 vs 夜间均值(kW)" :value="fmtVal(overview.cleanDayAvgW)">
            <template #suffix>
              <span style="font-size: 12px; color: #909399"> / {{ fmtVal(overview.cleanNightAvgW) }}</span>
            </template>
          </el-statistic>
        </el-col>
      </el-row>
    </el-card>

    <el-row :gutter="16">
      <!-- 左侧异常记录清单 -->
      <el-col :xs="24" :lg="14">
        <el-card shadow="never">
          <template #header>
            <div class="card-header">
              <span>检出异常问题清单 ({{ issues.length }} 条)</span>
              <el-button size="small" @click="fetchOverview">刷新</el-button>
            </div>
          </template>
          <el-table
            :data="issues"
            border
            stripe
            size="small"
            max-height="480"
            @selection-change="onSelectionChange"
            @row-click="onSelectIssue"
          >
            <el-table-column v-if="authStore.hasPermi('loadsim:quality:handle')" type="selection" width="42" align="center" />
            <el-table-column prop="dataDate" label="日期" width="102" align="center">
              <template #default="{ row }">{{ row.dataDate || '项目汇总' }}</template>
            </el-table-column>
            <el-table-column prop="ruleCode" label="异常规则" width="145" show-overflow-tooltip>
              <template #default="{ row }">
                <el-tag :type="row.severity === 'HIGH' ? 'danger' : (row.severity === 'MEDIUM' ? 'warning' : 'info')" size="small">
                  {{ formatRuleName(row.ruleCode) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="status" label="处置状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag :type="statusTagType(row.status)" effect="dark" size="small">
                  {{ formatStatus(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="summary" label="异常说明" min-width="200" show-overflow-tooltip />
            <el-table-column v-if="authStore.hasPermi('loadsim:quality:handle')" label="人工处置" width="215" align="center" fixed="right">
              <template #default="{ row }">
                <el-button v-if="row.dataDate" type="danger" link size="small" @click.stop="handleSingle(row, 'EXCLUDE')">剔除</el-button>
                <el-button v-if="row.dataDate" type="warning" link size="small" @click.stop="handleSingle(row, 'MARK_VACATION')">寒暑假</el-button>
                <el-button v-if="row.dataDate" type="primary" link size="small" @click.stop="handleSingle(row, 'FIX_BY_TYPICAL')">典型日修复</el-button>
                <el-button type="success" link size="small" @click.stop="handleSingle(row, 'KEEP')">保留</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>

      <!-- 右侧：异常日 vs 同月同类型典型日 24小时曲线对比 -->
      <el-col :xs="24" :lg="10">
        <el-card shadow="never">
          <template #header>
            <div class="card-header">
              <span>
                实测曲线 vs 典型日对比
                <el-tag v-if="selectedDate" size="small" type="info" style="margin-left: 6px">
                  {{ selectedDate }} ({{ curveMeta.dayType }})
                </el-tag>
              </span>
            </div>
          </template>
          <div ref="curveChartRef" style="width: 100%; height: 480px"></div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import echarts, { createChartResizeController } from '@/utils/echarts'
import { ElMessage } from 'element-plus'
import { qualityApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'

const projectStore = useProjectStore()
const authStore = useAuthStore()
const overview = ref({})
const issues = ref([])
const selectedIds = ref([])
const selectedDate = ref('')
const curveMeta = ref({})
const autoExcludeHigh = ref(true)
const scanning = ref(false)
const curveChartRef = ref(null)
let chartInstance = null
const chartResizer = createChartResizeController(() => chartInstance?.resize())

const ruleLabels = {
  R0_REST_HIGHER_WORKDAY: '休息日>工作日',
  R1_INCOMPLETE: '小时缺测',
  R3_MAGNITUDE_OUTLIER: '数量级突变',
  R4_NIGHT_HIGHER_DAY: '夜间高于白天',
  R5_MAD_OUTLIER: '离群波动(MAD)',
  R6_STUCK_OR_NEGATIVE: '负值/僵死值',
  R7_VACATION_OR_LOW_LOAD: '寒暑假/连续低负荷'
}
const formatRuleName = (code) => ruleLabels[code] || code

const statusLabels = {
  PENDING: '待核查',
  AUTO_EXCLUDED: '自动剔除',
  EXCLUDED: '人工剔除',
  KEPT: '已保留',
  FIXED: '已修复',
  INFO: '提示保留'
}
const formatStatus = (s) => statusLabels[s] || s
const statusTagType = (s) => {
  if (s === 'EXCLUDED' || s === 'AUTO_EXCLUDED') return 'danger'
  if (s === 'KEPT' || s === 'FIXED') return 'success'
  if (s === 'INFO') return 'info'
  return 'warning'
}
const fmtVal = (v) => {
  const n = Number(v || 0)
  const abs = Math.abs(n)
  if (abs > 0 && abs < 1) return n.toFixed(4)
  if (abs < 10) return n.toFixed(2)
  return n.toFixed(1)
}

const fetchOverview = async () => {
  const pid = projectStore.currentProjectId || 1
  selectedIds.value = []
  const res = await qualityApi.overview(pid)
  overview.value = res.data || {}
  issues.value = overview.value.issues || []
  const firstWithDate = issues.value.find((i) => i.dataDate)
  if (firstWithDate) {
    await loadDayCurve(firstWithDate.dataDate)
  } else {
    selectedDate.value = ''
    curveMeta.value = {}
    renderCurve([])
  }
}

const runScan = async () => {
  scanning.value = true
  try {
    const pid = projectStore.currentProjectId || 1
    const res = await qualityApi.scan(pid, autoExcludeHigh.value)
    ElMessage.success(res.msg || '扫描完成！')
    overview.value = res.data || {}
    issues.value = overview.value.issues || []
    selectedIds.value = []
    const firstWithDate = issues.value.find((i) => i.dataDate)
    if (firstWithDate) {
      await loadDayCurve(firstWithDate.dataDate)
    } else {
      selectedDate.value = ''
      curveMeta.value = {}
      renderCurve([])
    }
    await projectStore.fetchSharedContext(pid)
  } finally {
    scanning.value = false
  }
}

const onSelectionChange = (rows) => {
  selectedIds.value = rows.map((r) => r.issueId)
}

const onSelectIssue = (row) => {
  if (row && row.dataDate) {
    loadDayCurve(row.dataDate)
  }
}

const handleSingle = async (row, action) => {
  const pid = projectStore.currentProjectId || 1
  const res = await qualityApi.handle({ projectId: pid, issueIds: [row.issueId], action })
  ElMessage.success(res.msg || '处置成功')
  overview.value = res.data || {}
  issues.value = overview.value.issues || []
  selectedIds.value = []
  if (row.dataDate) await loadDayCurve(row.dataDate)
  await projectStore.fetchSharedContext(pid)
}

const batchHandle = async (action) => {
  const pid = projectStore.currentProjectId || 1
  const res = await qualityApi.handle({ projectId: pid, issueIds: selectedIds.value, action })
  ElMessage.success(res.msg || '批量处置成功')
  overview.value = res.data || {}
  issues.value = overview.value.issues || []
  selectedIds.value = []
  await projectStore.fetchSharedContext(pid)
}

const loadDayCurve = async (dateStr) => {
  selectedDate.value = dateStr
  const pid = projectStore.currentProjectId || 1
  const res = await qualityApi.dayCurve(pid, dateStr)
  curveMeta.value = res.data || {}
  renderCurve(curveMeta.value.points || [])
}

const renderCurve = (points) => {
  nextTick(() => {
    if (!curveChartRef.value) return
    if (!chartInstance) {
      chartInstance = echarts.init(curveChartRef.value)
    }
    chartResizer.observe(curveChartRef.value)
    chartInstance.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: ['当日实测曲线(kW)', '同月同类型典型日(kW)'] },
      grid: { left: '55px', right: '25px', top: '40px', bottom: '30px' },
      xAxis: { type: 'category', data: points.map((p) => p.timePoint), boundaryGap: false },
      yAxis: { type: 'value', name: '功率(kW)', splitLine: { lineStyle: { type: 'dashed' } } },
      series: [
        {
          name: '当日实测曲线(kW)',
          type: 'line',
          smooth: true,
          data: points.map((p) => p.actualActivePower),
          itemStyle: { color: '#F56C6C' }
        },
        {
          name: '同月同类型典型日(kW)',
          type: 'line',
          smooth: true,
          lineStyle: { type: 'dashed' },
          data: points.map((p) => p.typicalActivePower),
          itemStyle: { color: '#409EFF' }
        }
      ]
    }, true)
  })
}

watch(() => projectStore.currentProjectId, () => {
  fetchOverview()
})

onMounted(() => {
  fetchOverview()
})

onBeforeUnmount(() => {
  chartResizer.dispose()
  if (chartInstance) {
    chartInstance.dispose()
    chartInstance = null
  }
})
</script>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}
</style>
