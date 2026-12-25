<template>
  <div class="ai-page">
    <!-- 顶部统计筛选与 KPI 卡 -->
    <div class="top-bar">
      <div class="top-left">
        <span class="page-title">AI 调用日志与用量看板</span>
        <el-radio-group v-model="statDays" size="small" @change="loadAll">
          <el-radio-button :label="7">近 7 天</el-radio-button>
          <el-radio-button :label="30">近 30 天</el-radio-button>
          <el-radio-button :label="90">近 90 天</el-radio-button>
        </el-radio-group>
      </div>
      <div class="top-right">
        <el-button size="small" :loading="loading" @click="loadAll">刷新</el-button>
        <el-button v-if="canClean" size="small" type="danger" plain @click="handleCleanLogs">
          手动清理历史日志
        </el-button>
      </div>
    </div>

    <el-row :gutter="12">
      <el-col :xs="12" :sm="6">
        <el-card shadow="never" class="kpi-card">
          <div class="kpi-label">总调用次数</div>
          <div class="kpi-value">{{ kpi.totalCalls ?? 0 }}</div>
          <div class="kpi-sub">成功率 {{ kpi.successRatePct ?? 0 }}%</div>
        </el-card>
      </el-col>
      <el-col :xs="12" :sm="6">
        <el-card shadow="never" class="kpi-card">
          <div class="kpi-label">累计 Token 消耗</div>
          <div class="kpi-value">{{ formatTokens(kpi.totalTokens) }}</div>
          <div class="kpi-sub">
            入 {{ formatTokens(kpi.promptTokens) }} · 出 {{ formatTokens(kpi.completionTokens) }}
            <template v-if="kpi.reasoningTokens > 0"> · 思 {{ formatTokens(kpi.reasoningTokens) }}</template>
          </div>
        </el-card>
      </el-col>
      <el-col :xs="12" :sm="6">
        <el-card shadow="never" class="kpi-card">
          <div class="kpi-label">平均首字 / 总耗时</div>
          <div class="kpi-value">{{ formatMs(kpi.avgTtftMs) }}</div>
          <div class="kpi-sub">平均总耗时 {{ formatMs(kpi.avgLatencyMs) }}</div>
        </el-card>
      </el-col>
      <el-col :xs="12" :sm="6">
        <el-card shadow="never" class="kpi-card">
          <div class="kpi-label">采纳与质量反馈</div>
          <div class="kpi-value">{{ kpi.adoptedCount ?? 0 }}</div>
          <div class="kpi-sub">好评 {{ kpi.positiveCount ?? 0 }} · 差评 {{ kpi.negativeCount ?? 0 }}</div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 图表区 -->
    <el-row :gutter="12">
      <el-col :xs="24" :lg="14">
        <el-card shadow="never">
          <template #header><span class="card-title">每日调用量与 Token 趋势</span></template>
          <div ref="trendChartRef" class="chart-box" />
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="10">
        <el-card shadow="never">
          <template #header><span class="card-title">模型调用分布 Top 8</span></template>
          <div ref="modelChartRef" class="chart-box" />
        </el-card>
      </el-col>
    </el-row>

    <!-- 日志明细表 -->
    <el-card shadow="never">
      <template #header>
        <div class="filter-bar">
          <el-input v-model="query.sceneCode" size="small" clearable placeholder="场景编码 (如 PLAYGROUND)" style="width: 170px" />
          <el-input v-model="query.modelId" size="small" clearable placeholder="模型 ID" style="width: 170px" />
          <el-select v-model="query.status" size="small" clearable placeholder="全部状态" style="width: 120px">
            <el-option label="SUCCESS" value="SUCCESS" />
            <el-option label="FAILED" value="FAILED" />
            <el-option label="TIMEOUT" value="TIMEOUT" />
            <el-option label="RATE_LIMITED" value="RATE_LIMITED" />
            <el-option label="CANCELLED" value="CANCELLED" />
          </el-select>
          <el-input v-model="query.traceId" size="small" clearable placeholder="按 TraceID 追踪整条链路" style="width: 210px" />
          <el-button size="small" type="primary" @click="handleSearch">查询</el-button>
        </div>
      </template>

      <el-table v-loading="loading" :data="rows" size="small" border stripe>
        <el-table-column prop="createTime" label="时间" width="160" />
        <el-table-column prop="sceneCode" label="场景" width="130" />
        <el-table-column prop="modelId" label="模型" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <span>{{ row.modelId }}</span>
            <el-tag v-if="row.fallbackUsed === 1" size="small" type="warning" style="margin-left: 4px">备用</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="callType" label="类型" width="94" align="center" />
        <el-table-column prop="userName" label="用户" width="90" />
        <el-table-column label="状态" width="105" align="center">
          <template #default="{ row }">
            <el-tag
              size="small"
              :type="row.status === 'SUCCESS' ? 'success' : (row.status === 'CANCELLED' ? 'info' : 'danger')"
            >
              {{ row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="TTFT / 耗时" width="140">
          <template #default="{ row }">
            {{ formatMs(row.ttftMs) }} / {{ formatMs(row.latencyMs) }}
          </template>
        </el-table-column>
        <el-table-column label="Token" width="120">
          <template #default="{ row }">
            <span v-if="row.usageUnknown === 1" style="color: #94a3b8">未知</span>
            <span v-else>{{ formatTokens(row.totalTokens) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="反馈" width="80" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.feedbackScore === 2" size="small" type="success">已采纳</el-tag>
            <el-tag v-else-if="row.feedbackScore === 1" size="small" type="success" effect="plain">赞</el-tag>
            <el-tag v-else-if="row.feedbackScore === -1" size="small" type="danger" effect="plain">踩</el-tag>
            <span v-else style="color: #cbd5e1">-</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button size="small" link type="primary" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager-bar">
        <el-pagination
          v-model:current-page="query.pageNum"
          v-model:page-size="query.pageSize"
          :total="total"
          :page-sizes="[20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          small
          @current-change="loadLogs"
          @size-change="loadLogs"
        />
      </div>
    </el-card>

    <!-- 日志详情抽屉 -->
    <el-drawer v-model="detailVisible" title="AI 调用日志详情" size="580px">
      <el-descriptions v-if="activeLog" :column="isPhone ? 1 : 2" size="small" border>
        <el-descriptions-item label="Request ID" :span="isPhone ? 1 : 2">{{ activeLog.requestId }}</el-descriptions-item>
        <el-descriptions-item label="Trace ID" :span="isPhone ? 1 : 2">{{ activeLog.traceId || '-' }}</el-descriptions-item>
        <el-descriptions-item label="场景">{{ activeLog.sceneCode }}</el-descriptions-item>
        <el-descriptions-item label="模型">{{ activeLog.modelId }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ activeLog.status }}</el-descriptions-item>
        <el-descriptions-item label="流式">{{ activeLog.streamMode === 1 ? '是' : '否' }}</el-descriptions-item>
        <el-descriptions-item label="用户">{{ activeLog.userName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="项目">{{ activeLog.projectName || activeLog.projectId || '-' }}</el-descriptions-item>
        <el-descriptions-item label="TTFT / 耗时">{{ formatMs(activeLog.ttftMs) }} / {{ formatMs(activeLog.latencyMs) }}</el-descriptions-item>
        <el-descriptions-item label="Tokens">入 {{ activeLog.promptTokens }} / 出 {{ activeLog.completionTokens }} / 思 {{ activeLog.reasoningTokens }}</el-descriptions-item>
        <el-descriptions-item v-if="activeLog.errorMsg" label="错误信息" :span="isPhone ? 1 : 2">
          <span style="color: #dc2626">[{{ activeLog.errorCode }}] {{ activeLog.errorMsg }}</span>
        </el-descriptions-item>
      </el-descriptions>

      <template v-if="activeLog?.requestSnapshot">
        <el-divider content-position="left">脱敏请求快照（调试模式）</el-divider>
        <pre class="snap-pre">{{ activeLog.requestSnapshot }}</pre>
      </template>
      <template v-if="activeLog?.responseSnapshot">
        <el-divider content-position="left">脱敏响应快照（调试模式）</el-divider>
        <pre class="snap-pre">{{ activeLog.responseSnapshot }}</pre>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, computed, nextTick, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { aiApi } from '@/api/ai'
import { useAuthStore } from '@/store/authStore'
import { useViewport } from '@/composables/useViewport'
import { formatMs, formatTokens } from '@/utils/aiConfigUtils'
import echarts, { canInitChart, createChartResizeController, ENERGY_CHART_PALETTE } from '@/utils/echarts'

const authStore = useAuthStore()
const { isPhone } = useViewport()
const canClean = computed(() => authStore.hasPermi('ai:log:clean'))

const statDays = ref(7)
const loading = ref(false)
const kpi = ref({})
const dailyTrend = ref([])
const byModel = ref([])

const query = ref({
  pageNum: 1,
  pageSize: 20,
  sceneCode: '',
  modelId: '',
  status: '',
  traceId: ''
})
const rows = ref([])
const total = ref(0)

const detailVisible = ref(false)
const activeLog = ref(null)

const trendChartRef = ref(null)
const modelChartRef = ref(null)
let trendChart = null
let modelChart = null
const resizeController = createChartResizeController(() => {
  trendChart?.resize()
  modelChart?.resize()
})

const renderCharts = async () => {
  await nextTick()
  if (canInitChart(trendChartRef.value)) {
    if (!trendChart) {
      trendChart = echarts.init(trendChartRef.value)
      resizeController.observe(trendChartRef.value)
    }
    const dates = dailyTrend.value.map((d) => d.date)
    trendChart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: ['调用次数', '总 Token'] },
      grid: { left: 48, right: 56, top: 36, bottom: 28 },
      xAxis: { type: 'category', data: dates },
      yAxis: [
        { type: 'value', name: '次数', minInterval: 1 },
        { type: 'value', name: 'Tokens' }
      ],
      series: [
        {
          name: '调用次数',
          type: 'bar',
          data: dailyTrend.value.map((d) => d.calls),
          itemStyle: { color: ENERGY_CHART_PALETTE.primary }
        },
        {
          name: '总 Token',
          type: 'line',
          yAxisIndex: 1,
          smooth: true,
          data: dailyTrend.value.map((d) => d.totalTokens),
          itemStyle: { color: ENERGY_CHART_PALETTE.pv }
        }
      ]
    })
  }

  if (canInitChart(modelChartRef.value)) {
    if (!modelChart) {
      modelChart = echarts.init(modelChartRef.value)
      resizeController.observe(modelChartRef.value)
    }
    const top = byModel.value.slice(0, 8).reverse()
    modelChart.setOption({
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      grid: { left: 130, right: 24, top: 18, bottom: 28 },
      xAxis: { type: 'value', minInterval: 1 },
      yAxis: { type: 'category', data: top.map((m) => m.modelId) },
      series: [
        {
          name: '调用次数',
          type: 'bar',
          data: top.map((m) => m.calls),
          itemStyle: { color: ENERGY_CHART_PALETTE.cyan }
        }
      ]
    })
  }
}

const loadStats = async () => {
  const res = await aiApi.getLogStats(statDays.value)
  const d = res?.data || {}
  kpi.value = d.kpi || {}
  dailyTrend.value = Array.isArray(d.dailyTrend) ? d.dailyTrend : []
  byModel.value = Array.isArray(d.byModel) ? d.byModel : []
  await renderCharts()
}

const loadLogs = async () => {
  const res = await aiApi.listLogs({
    ...query.value,
    days: statDays.value
  })
  const d = res?.data || {}
  rows.value = Array.isArray(d.rows) ? d.rows : []
  total.value = Number(d.total || 0)
}

const loadAll = async () => {
  loading.value = true
  try {
    await Promise.all([loadStats(), loadLogs()])
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  query.value.pageNum = 1
  loadLogs()
}

const openDetail = (row) => {
  activeLog.value = row
  detailVisible.value = true
}

const handleCleanLogs = async () => {
  const { value } = await ElMessageBox.prompt('保留最近多少天的日志？（填 0 将清空全部 AI 调用日志）', '清理历史 AI 调用日志', {
    inputValue: '30',
    inputPattern: /^\d+$/,
    inputErrorMessage: '请输入非负整数'
  })
  const res = await aiApi.cleanLogs(Number(value))
  ElMessage.success(res?.msg || '清理完成')
  await loadAll()
}

onMounted(loadAll)

onBeforeUnmount(() => {
  resizeController.dispose()
  trendChart?.dispose()
  modelChart?.dispose()
})
</script>

<style scoped>
.ai-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.top-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.top-left,
.top-right {
  display: flex;
  align-items: center;
  gap: 10px;
}
.page-title {
  font-size: 16px;
  font-weight: 600;
  color: #0f172a;
}
.kpi-card :deep(.el-card__body) {
  padding: 14px 16px;
}
.kpi-label {
  font-size: 12px;
  color: #64748b;
}
.kpi-value {
  font-size: 22px;
  font-weight: 700;
  color: #1d4ed8;
  margin: 4px 0;
}
.kpi-sub {
  font-size: 11.5px;
  color: #64748b;
}
.card-title {
  font-weight: 600;
  color: #1e293b;
}
.chart-box {
  width: 100%;
  height: 240px;
}
.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}
.pager-bar {
  margin-top: 12px;
  display: flex;
  justify-content: flex-end;
}
.snap-pre {
  margin: 0;
  padding: 10px;
  border-radius: 6px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 240px;
  overflow-y: auto;
}

@media (max-width: 768px) {
  .top-left,
  .top-right {
    flex-wrap: wrap;
    width: 100%;
  }
  .filter-bar > :deep(.el-input),
  .filter-bar > :deep(.el-select) {
    flex: 1 1 140px;
    width: auto !important;
    min-width: 130px;
  }
  .pager-bar {
    justify-content: center;
    overflow-x: auto;
  }
}
</style>
