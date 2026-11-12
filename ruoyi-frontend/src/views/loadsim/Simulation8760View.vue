<template>
  <div>
    <!-- 1. 高级时序模型参数配置与一键生成面板 -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span>
            <el-icon><Setting /></el-icon>
            【{{ projectStore.currentProject?.projectName || '当前项目' }}】8760 小时全年负荷模拟与标准 5 列导出
          </span>
          <div style="display: flex; gap: 10px; flex-wrap: wrap">
            <el-button type="primary" :loading="generating" @click="handleGenerate8760">
              <el-icon><Cpu /></el-icon> 生成当前项目 8760 小时负荷表
            </el-button>
            <el-button type="success" @click="exportStandard5ColCsv">
              <el-icon><Download /></el-icon> 导出标准 5 列 CSV (数据日期,采样方式,时间,总有功,总无功)
            </el-button>
            <el-button type="warning" plain @click="exportStandard5ColExcel">
              <el-icon><Download /></el-icon> 导出标准 5 列 Excel (.xlsx)
            </el-button>
          </div>
        </div>
      </template>

      <el-form :inline="true" :model="simForm" size="default">
        <el-form-item label="当前项目">
          <el-tag type="success" effect="dark">
            {{ projectStore.currentProject?.projectName || '默认项目' }}
          </el-tag>
        </el-form-item>
        <el-form-item label="模拟年份">
          <el-input-number v-model="simForm.simYear" :min="2020" :max="2035" style="width: 115px" />
        </el-form-item>
        <el-form-item label="高级时序算法模型">
          <el-select v-model="simForm.algorithmCode" style="width: 330px">
            <el-option
              label="STL分解 + 4阶傅里叶日内谐波 + 高斯距离核 + AR(1)跨日平滑 (推荐)"
              value="STL_FOURIER_AR"
            />
            <el-option
              label="同月同类型相近 K 天反距离加权插值 (IDW_WEIGHTED)"
              value="IDW_WEIGHTED"
            />
            <el-option
              label="同月同类型最近单日直接替代 (NEAREST_COPY)"
              value="NEAREST_COPY"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="相近参考天数 K">
          <el-input-number v-model="simForm.neighborK" :min="1" :max="10" style="width: 105px" />
        </el-form-item>
        <el-form-item label="跨日AR(1)平滑系数 ρ">
          <el-input-number v-model="simForm.arRho" :min="0" :max="0.85" :step="0.05" :precision="2" style="width: 110px" />
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 若当前项目尚未生成 8760 数据的引导提示 -->
    <el-empty
      v-if="!currentTask"
      description="当前项目暂未生成 8760 小时模拟表，请先在该项目下导入 24 小时负荷表，然后点击上方【生成当前项目 8760 小时负荷表】按钮"
    >
      <el-button type="primary" @click="$router.push('/loadsim/raw-import')">
        前往导入该项目 24 小时负荷表
      </el-button>
    </el-empty>

    <template v-else>
      <!-- 2. 核心指标卡片 -->
      <el-row :gutter="16" style="margin-bottom: 16px">
        <el-col :span="6">
          <el-card shadow="never" class="kpi-card">
            <div class="kpi-label">全年总小时数 (单表总行数)</div>
            <div class="kpi-value" style="color: #409EFF">{{ currentTask.totalHours }} <small>小时</small></div>
            <div class="kpi-sub">所属项目：{{ projectStore.currentProject?.projectName }}</div>
          </el-card>
        </el-col>
        <el-col :span="6">
          <el-card shadow="never" class="kpi-card">
            <div class="kpi-label">实测填入天数 / 时序模拟天数</div>
            <div class="kpi-value" style="color: #67C23A">
              {{ currentTask.knownDaysCount }} <small>天实测</small> / {{ currentTask.simulatedDaysCount }} <small>天模拟</small>
            </div>
            <div class="kpi-sub">严格按同月 + 工作日/非工作日 + 相近日期替代</div>
          </el-card>
        </el-col>
        <el-col :span="6">
          <el-card shadow="never" class="kpi-card">
            <div class="kpi-label">全年累计总有功用电量</div>
            <div class="kpi-value" style="color: #E6A23C">
              {{ Number(currentTask.totalActiveEnergy).toFixed(2) }} <small>Wh</small>
            </div>
            <div class="kpi-sub">模型：{{ currentTask.algorithmCode }} (K={{ currentTask.neighborK }})</div>
          </el-card>
        </el-col>
        <el-col :span="6">
          <el-card shadow="never" class="kpi-card">
            <div class="kpi-label">全年最高峰值有功负荷</div>
            <div class="kpi-value" style="color: #F56C6C">
              {{ Number(currentTask.peakActivePower).toFixed(4) }} <small>W</small>
            </div>
            <div class="kpi-sub">导出格式：严格标准 5 列 (数据日期,采样方式,时间,总有功,总无功)</div>
          </el-card>
        </el-col>
      </el-row>

      <!-- 3. 可视化分析图表区 -->
      <el-row :gutter="16">
        <el-col :span="14">
          <el-card class="box-card" shadow="never">
            <template #header>
              <div class="card-header">
                <span><el-icon><TrendCharts /></el-icon> 全年 365 天日总有功电量与峰值趋势图 (支持缩放)</span>
                <el-tag size="small" type="info">点击曲线上任意日期可查看下方当日24小时详情</el-tag>
              </div>
            </template>
            <div ref="yearChartRef" style="width: 100%; height: 300px"></div>
          </el-card>
        </el-col>

        <el-col :span="10">
          <el-card class="box-card" shadow="never">
            <template #header>
              <div class="card-header">
                <span><el-icon><DataLine /></el-icon> 指定月份逐小时连续负荷曲线 (744h)</span>
                <el-select v-model="focusMonth" size="small" style="width: 100px" @change="fetchAnalytics">
                  <el-option v-for="m in 12" :key="m" :label="`${m}月`" :value="m" />
                </el-select>
              </div>
            </template>
            <div ref="monthHourlyChartRef" style="width: 100%; height: 300px"></div>
          </el-card>
        </el-col>
      </el-row>

      <!-- 4. 8760 小时完整数据大表 -->
      <el-card class="box-card" shadow="never">
        <template #header>
          <div class="card-header">
            <span>
              <el-icon><Grid /></el-icon>
              【{{ projectStore.currentProject?.projectName }}】8760 小时全年负荷数据表 (前5列与导出表头完全一致)
            </span>
            <div style="display: flex; gap: 10px; align-items: center; flex-wrap: wrap">
              <el-select v-model="queryParams.monthNum" placeholder="按月份筛选" clearable size="small" style="width: 115px" @change="handleSearch">
                <el-option v-for="m in 12" :key="m" :label="`${m}月`" :value="m" />
              </el-select>
              <el-date-picker
                v-model="queryParams.dataDate"
                type="date"
                value-format="YYYY-MM-DD"
                placeholder="指定日期 (如 2026-07-21)"
                clearable
                size="small"
                style="width: 175px"
                @change="handleSearch"
              />
              <el-select v-model="queryParams.dayType" placeholder="工作日/非工作日" clearable size="small" style="width: 140px" @change="handleSearch">
                <el-option label="工作日 (WORKDAY)" value="WORKDAY" />
                <el-option label="非工作日 (NON_WORKDAY)" value="NON_WORKDAY" />
              </el-select>
              <el-select v-model="queryParams.dataSourceType" placeholder="数据来源分类" clearable size="small" style="width: 165px" @change="handleSearch">
                <el-option label="实测填入 (ORIGINAL)" value="ORIGINAL" />
                <el-option label="同月同类型模拟 (SAME_MONTH_SIM)" value="SAME_MONTH_SIM" />
                <el-option label="跨月季节补全 (ADJACENT_MONTH_FALLBACK)" value="ADJACENT_MONTH_FALLBACK" />
              </el-select>
              <el-button type="primary" size="small" @click="handleSearch">查询</el-button>
              <el-button size="small" @click="resetSearch">重置</el-button>
            </div>
          </div>
        </template>

        <el-table :data="tableRows" border stripe size="small" v-loading="tableLoading" max-height="480">
          <!-- 前 5 列严格对应标准导出 5 列：数据日期,采样方式,时间,总有功功率(W),总无功功率(W) -->
          <el-table-column prop="dataDate" label="数据日期" width="120" align="center" />
          <el-table-column prop="sampleMode" label="采样方式" width="110" align="center" />
          <el-table-column prop="timePoint" label="时间" width="90" align="center" />
          <el-table-column prop="activePower" label="总有功功率(W)" width="145" align="right">
            <template #default="{ row }">
              <span style="font-weight: 700; color: #409EFF">{{ Number(row.activePower).toFixed(4) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="reactivePower" label="总无功功率(W)" width="145" align="right">
            <template #default="{ row }">
              <span :style="{ fontWeight: 700, color: Number(row.reactivePower) < 0 ? '#F56C6C' : '#67C23A' }">
                {{ Number(row.reactivePower).toFixed(4) }}
              </span>
            </template>
          </el-table-column>

          <!-- 页面辅助溯源列（导出标准5列时自动隐藏，仅用于界面核对） -->
          <el-table-column prop="hourOfYear" label="全年小时序号" width="105" align="center" />
          <el-table-column prop="dayType" label="日类型" width="95" align="center">
            <template #default="{ row }">
              <el-tag :type="row.dayType === 'WORKDAY' ? 'primary' : 'warning'" size="small">
                {{ row.dayType === 'WORKDAY' ? '工作日' : '非工作日' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="dataSourceType" label="填充来源" width="135" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.dataSourceType === 'ORIGINAL'" type="success" effect="dark" size="small">
                有数据原值填入
              </el-tag>
              <el-tag v-else-if="row.dataSourceType === 'SAME_MONTH_SIM'" type="primary" size="small">
                同月同类型相近替代
              </el-tag>
              <el-tag v-else type="info" size="small">
                跨月同类型季节补全
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="refDates" label="相近参考日期及权重说明" min-width="240" show-overflow-tooltip />
        </el-table>

        <div style="margin-top: 12px; display: flex; justify-content: flex-end">
          <el-pagination
            v-model:current-page="queryParams.pageNum"
            v-model:page-size="queryParams.pageSize"
            :page-sizes="[24, 48, 168, 720]"
            layout="total, sizes, prev, pager, next, jumper"
            :total="totalRows"
            @size-change="fetchTablePage"
            @current-change="fetchTablePage"
          />
        </div>
      </el-card>
    </template>
  </div>
</template>

<script setup>
import { ref, watch, onMounted, nextTick } from 'vue'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import { simApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'

const projectStore = useProjectStore()
const generating = ref(false)
const tableLoading = ref(false)
const currentTask = ref(null)
const focusMonth = ref(7)

const simForm = ref({
  projectId: 1,
  simYear: 2026,
  algorithmCode: 'STL_FOURIER_AR',
  neighborK: 3,
  arRho: 0.55,
  noiseSigma: 0.0,
  strict8760: true
})

const queryParams = ref({
  projectId: 1,
  taskId: null,
  monthNum: 7,
  dataDate: '',
  dayType: '',
  dataSourceType: '',
  pageNum: 1,
  pageSize: 24
})

const tableRows = ref([])
const totalRows = ref(0)

const yearChartRef = ref(null)
const monthHourlyChartRef = ref(null)
let yearChart = null
let monthHourlyChart = null

const handleGenerate8760 = async () => {
  generating.value = true
  try {
    const pid = projectStore.currentProjectId || 1
    simForm.value.projectId = pid
    const res = await simApi.generate8760(simForm.value)
    ElMessage.success(res.msg)
    currentTask.value = res.data
    queryParams.value.projectId = pid
    queryParams.value.taskId = res.data.taskId
    await Promise.all([fetchAnalytics(), fetchTablePage(), projectStore.fetchProjects()])
  } finally {
    generating.value = false
  }
}

const fetchAnalytics = async () => {
  const pid = projectStore.currentProjectId || 1
  const res = await simApi.getAnalytics({
    projectId: pid,
    taskId: queryParams.value.taskId,
    focusMonth: focusMonth.value
  })
  const data = res.data || {}
  if (data.task) {
    currentTask.value = data.task
    queryParams.value.taskId = data.task.taskId
    renderYearChart(data)
    renderMonthHourlyChart(data.focusMonthHourly || [])
  } else {
    currentTask.value = null
    tableRows.value = []
    totalRows.value = 0
  }
}

const fetchTablePage = async () => {
  tableLoading.value = true
  try {
    queryParams.value.projectId = projectStore.currentProjectId || 1
    const res = await simApi.queryPage(queryParams.value)
    const data = res.data || {}
    tableRows.value = data.rows || []
    totalRows.value = data.total || 0
  } finally {
    tableLoading.value = false
  }
}

const handleSearch = () => {
  queryParams.value.pageNum = 1
  fetchTablePage()
}

const resetSearch = () => {
  queryParams.value.monthNum = null
  queryParams.value.dataDate = ''
  queryParams.value.dayType = ''
  queryParams.value.dataSourceType = ''
  queryParams.value.pageNum = 1
  fetchTablePage()
}

// 一键直接导出严格 5 列标准格式 (携带 JWT Token 安全下载)
const exportStandard5ColCsv = async () => {
  const pid = projectStore.currentProjectId || 1
  const tid = currentTask.value?.taskId
  await simApi.downloadExportCsv(pid, tid, false)
}

const exportStandard5ColExcel = async () => {
  const pid = projectStore.currentProjectId || 1
  const tid = currentTask.value?.taskId
  await simApi.downloadExportExcel(pid, tid, false)
}

const renderYearChart = (data) => {
  nextTick(() => {
    if (!yearChartRef.value) return
    if (!yearChart) {
      yearChart = echarts.init(yearChartRef.value)
      yearChart.on('click', (params) => {
        if (params.name) {
          queryParams.value.dataDate = params.name
          queryParams.value.monthNum = null
          handleSearch()
        }
      })
    }
    const dates = data.dateLabels || []
    const dailyEnergy = data.dailyActiveEnergy || []
    const dailyPeak = data.dailyPeakPower || []

    yearChart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: ['日总有功电量(Wh)', '日最高有功功率(W)'] },
      grid: { left: '55px', right: '55px', top: '38px', bottom: '55px' },
      dataZoom: [
        { type: 'inside', start: 0, end: 100 },
        { type: 'slider', height: 18, bottom: 10 }
      ],
      xAxis: { type: 'category', data: dates },
      yAxis: [
        { type: 'value', name: '日总电量(Wh)' },
        { type: 'value', name: '峰值功率(W)', splitLine: { show: false } }
      ],
      series: [
        {
          name: '日总有功电量(Wh)',
          type: 'bar',
          data: dailyEnergy,
          itemStyle: { color: '#409EFF' }
        },
        {
          name: '日最高有功功率(W)',
          type: 'line',
          yAxisIndex: 1,
          smooth: true,
          data: dailyPeak,
          itemStyle: { color: '#E6A23C' }
        }
      ]
    })
  })
}

const renderMonthHourlyChart = (rows) => {
  nextTick(() => {
    if (!monthHourlyChartRef.value) return
    if (!monthHourlyChart) {
      monthHourlyChart = echarts.init(monthHourlyChartRef.value)
    }
    const labels = rows.map((r) => `${r.dataDate.slice(5)} ${r.timePoint}`)
    const pData = rows.map((r) => ({
      value: Number(r.activePower),
      itemStyle: {
        color: r.dataSourceType === 'ORIGINAL' ? '#67C23A' : '#409EFF'
      }
    }))
    const qData = rows.map((r) => Number(r.reactivePower))

    monthHourlyChart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: ['总有功功率(W)', '总无功功率(W)'] },
      grid: { left: '50px', right: '30px', top: '38px', bottom: '55px' },
      dataZoom: [
        { type: 'inside', start: 55, end: 85 },
        { type: 'slider', height: 18, bottom: 10 }
      ],
      xAxis: { type: 'category', data: labels },
      yAxis: { type: 'value', name: '功率(W)' },
      series: [
        {
          name: '总有功功率(W)',
          type: 'line',
          showSymbol: false,
          smooth: true,
          lineStyle: { width: 2, color: '#409EFF' },
          data: pData
        },
        {
          name: '总无功功率(W)',
          type: 'line',
          showSymbol: false,
          smooth: true,
          lineStyle: { width: 1.5, type: 'dashed', color: '#67C23A' },
          data: qData
        }
      ]
    })
  })
}

watch(
  () => projectStore.currentProjectId,
  async () => {
    queryParams.value.taskId = null
    yearChart = null
    monthHourlyChart = null
    await Promise.all([fetchAnalytics(), fetchTablePage()])
  }
)

onMounted(async () => {
  await Promise.all([fetchAnalytics(), fetchTablePage()])
})
</script>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
  flex-wrap: wrap;
  gap: 8px;
}
.kpi-card {
  border-radius: 6px;
}
.kpi-label {
  font-size: 13px;
  color: #909399;
}
.kpi-value {
  font-size: 24px;
  font-weight: 700;
  margin: 8px 0 4px 0;
}
.kpi-value small {
  font-size: 13px;
  font-weight: 400;
}
.kpi-sub {
  font-size: 12px;
  color: #606266;
}
</style>
