<template>
  <div>
    <!-- 顶部汇总操作与说明 -->
    <el-card class="box-card" shadow="never">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><Histogram /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              【{{ projectStore.currentProject?.projectName || '当前项目' }}】同一时刻多表电力负荷累加总览
            </h3>
            <p class="es-banner-desc">
              仅针对当前项目内上传的所有 24 小时表，按 <code>数据日期 + 时间点 (00:00 ~ 23:00)</code> 将 <strong>总有功功率(kW)</strong> 与 <strong>总无功功率(kW)</strong> 精确相加。
            </p>
          </div>
        </div>
        <div class="es-banner-actions">
          <el-button v-if="authStore.hasPermi('loadsim:agg:exec')" type="primary" :loading="loading" @click="handleExecuteAgg">
            <el-icon><Refresh /></el-icon> 重新计算当前项目同一时刻累加
          </el-button>
          <el-button
            v-if="authStore.canNavigate('/loadsim/simulation-8760', 'loadsim:sim:list')"
            type="success"
            @click="$router.push('/loadsim/simulation-8760')"
          >
            下一步：生成该项目 8760 小时模拟数据 <el-icon><ArrowRight /></el-icon>
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 多表叠加 vs 累加总负荷对比曲线 -->
    <el-row :gutter="16">
      <el-col :xs="24" :lg="9">
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>当前项目已汇总实测日期 ({{ dailySummaries.length }} 天)</span>
              <el-tag size="small" type="success">点击行切换对比曲线</el-tag>
            </div>
          </template>
          <el-table
            :data="dailySummaries"
            border
            stripe
            highlight-current-row
            size="small"
            max-height="360"
            @row-click="handleSelectDate"
          >
            <el-table-column prop="dataDate" label="数据日期" width="105" align="center" />
            <el-table-column prop="dayType" label="日类型" width="85" align="center">
              <template #default="{ row }">
                <el-tag
                  :type="row.dayType === 'WORKDAY' ? 'primary' : (row.dayType === 'VACATION' ? 'danger' : 'warning')"
                  size="small"
                >
                  {{ row.dayType === 'WORKDAY' ? '工作日' : (row.dayType === 'VACATION' ? '寒暑假' : '非工作日') }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="sourceTableCount" label="叠加表数" width="75" align="center">
              <template #default="{ row }">
                <el-tag type="info" size="small">{{ row.sourceTableCount }} 表</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="dailyActiveEnergy" label="日累计有功(kWh)" min-width="115" align="right" />
            <el-table-column prop="peakActivePower" label="最大有功(kW)" width="115" align="right" />
          </el-table>
        </el-card>
      </el-col>

      <el-col :xs="24" :lg="15">
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>
                <el-icon><Histogram /></el-icon>
                同一时刻各分表负荷 vs 累加总用电负荷对比图
                <el-tag v-if="selectedDate" type="primary" size="small" style="margin-left: 8px">
                  {{ selectedDate }} (共 {{ subTables.length }} 份分表相加)
                </el-tag>
              </span>
            </div>
          </template>
          <div style="position: relative; width: 100%; height: 340px">
            <div ref="aggChartRef" style="width: 100%; height: 100%"></div>
            <el-empty
              v-if="aggregatedRows.length === 0 && !loading"
              description="当前项目暂无已累加日曲线，请先导入 24 小时负荷表后点击上方【重新计算】"
              :image-size="72"
              style="position: absolute; inset: 0; display: flex; flex-direction: column; justify-content: center; pointer-events: none"
            />
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 选中日期的 24 小时同一时刻累加明细表 -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span>{{ selectedDate || '' }} 同一时刻累加结果明细表 (标准 5 列数据预览)</span>
          <el-tag type="primary" size="small">共 {{ aggregatedRows.length }} 小时</el-tag>
        </div>
      </template>
      <el-table :data="aggregatedRows" border stripe size="small" max-height="420">
        <el-table-column prop="dataDate" label="数据日期" width="130" align="center" />
        <el-table-column prop="sampleMode" label="采样方式" width="130" align="center" />
        <el-table-column prop="timePoint" label="时间" width="110" align="center" />
        <el-table-column prop="totalActivePower" label="总有功功率(kW)" min-width="180" align="right">
          <template #default="{ row }">
            <span style="font-weight: 700; color: var(--es-primary)">{{ Number(row.totalActivePower).toFixed(4) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="totalReactivePower" label="总无功功率(kW)" min-width="180" align="right">
          <template #default="{ row }">
            <span :style="{ fontWeight: 700, color: Number(row.totalReactivePower) < 0 ? '#F56C6C' : '#67C23A' }">
              {{ Number(row.totalReactivePower).toFixed(4) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="sourceTableCount" label="参与相加表数" width="130" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.sourceTableCount > 1 ? 'success' : 'info'">
              {{ row.sourceTableCount }} 张表相加
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import echarts, { createChartResizeController } from '@/utils/echarts'
import { ElMessage } from 'element-plus'
import { aggApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'

const projectStore = useProjectStore()
const authStore = useAuthStore()
const loading = ref(false)
const dailySummaries = ref([])
const selectedDate = ref(null)
const aggregatedRows = ref([])
const subTables = ref([])

const aggChartRef = ref(null)
let aggChart = null
const chartResizer = createChartResizeController(() => aggChart?.resize())

const fetchOverview = async (dateStr) => {
  loading.value = true
  try {
    const pid = projectStore.currentProjectId || 1
    const res = await aggApi.getOverview(pid, dateStr)
    const data = res.data || {}
    dailySummaries.value = data.dailySummaries || []
    selectedDate.value = data.selectedDate || null
    aggregatedRows.value = data.selectedDateAggregated || []
    subTables.value = data.selectedDateSubTables || []
    renderComparisonChart()
  } finally {
    loading.value = false
  }
}

const handleSelectDate = (row) => {
  fetchOverview(row.dataDate)
}

const handleExecuteAgg = async () => {
  loading.value = true
  try {
    const pid = projectStore.currentProjectId || 1
    const res = await aggApi.execute(pid)
    ElMessage.success(res.msg)
    await Promise.all([fetchOverview(selectedDate.value), projectStore.fetchProjects()])
  } finally {
    loading.value = false
  }
}

const renderComparisonChart = () => {
  nextTick(() => {
    if (!aggChartRef.value) return
    if (!aggChart) {
      aggChart = echarts.init(aggChartRef.value)
    }
    chartResizer.observe(aggChartRef.value)
    const hours = Array.from({ length: 24 }, (_, i) => `${String(i).padStart(2, '0')}:00`)
    const totalActive = new Array(24).fill(0)
    const totalReactive = new Array(24).fill(0)

    aggregatedRows.value.forEach((r) => {
      totalActive[r.hourIndex] = Number(r.totalActivePower)
      totalReactive[r.hourIndex] = Number(r.totalReactivePower)
    })

    const series = [
      {
        name: '累加总有功功率(kW)',
        type: 'line',
        smooth: true,
        lineStyle: { width: 3, color: '#409EFF' },
        itemStyle: { color: '#409EFF' },
        areaStyle: { color: 'rgba(64,158,255,0.16)' },
        data: totalActive
      },
      {
        name: '累加总无功功率(kW)',
        type: 'line',
        smooth: true,
        lineStyle: { width: 2, type: 'dashed', color: '#67C23A' },
        itemStyle: { color: '#67C23A' },
        data: totalReactive
      }
    ]

    subTables.value.forEach((sub) => {
      const subP = new Array(24).fill(0)
      ;(sub.records || []).forEach((r) => {
        subP[r.hourIndex] = Number(r.activePower)
      })
      series.push({
        name: `分表: ${sub.name}`,
        type: 'bar',
        stack: 'subMeters',
        barMaxWidth: 18,
        itemStyle: { opacity: 0.65 },
        data: subP
      })
    })

    aggChart.setOption(
      {
        tooltip: { trigger: 'axis' },
        legend: { top: 0 },
        grid: { left: '55px', right: '35px', top: '42px', bottom: '30px' },
        xAxis: { type: 'category', data: hours },
        yAxis: { type: 'value', name: '功率 (kW)' },
        series
      },
      true
    )
  })
}

watch(
  () => projectStore.currentProjectId,
  () => {
    fetchOverview(null)
  }
)

onMounted(() => {
  fetchOverview()
})

onBeforeUnmount(() => {
  chartResizer.dispose()
  if (aggChart) {
    aggChart.dispose()
    aggChart = null
  }
})
</script>

<style scoped>
.agg-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}
</style>
