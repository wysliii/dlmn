<template>
  <el-dialog
    v-model="visible"
    title="手动录入单日 24 点负荷数据 (多次录入可显著提升 8760 模拟效果)"
    width="920px"
    top="5vh"
    destroy-on-close
    @opened="onDialogOpened"
    @closed="onDialogClosed"
  >
    <!-- 头部说明卡片 -->
    <el-alert
      type="info"
      :closable="false"
      show-icon
      style="margin-bottom: 14px"
    >
      <template #title>
        <span>
          当前项目：<strong>{{ projectStore.currentProject?.projectName || '默认项目' }}</strong> |
          手动录入的单日 24 点数据将作为标准数据集并入聚合底池，在 8760 模拟时作为已知基准日优先填入，并为同月同类型缺失日提供高精度局部时序参考！
        </span>
      </template>
    </el-alert>

    <el-form :disabled="!canEditManual" label-width="95px" size="default">
      <el-row :gutter="16">
        <el-col :xs="24" :sm="10">
          <el-form-item label="数据日期" required>
            <el-date-picker
              v-model="formData.date"
              type="date"
              placeholder="选择数据所属日期"
              value-format="YYYY-MM-DD"
              style="width: 100%"
              @change="onDateChanged"
            />
          </el-form-item>
        </el-col>
        <el-col :xs="24" :sm="14">
          <el-form-item label="备注说明">
            <el-input
              v-model="formData.remark"
              placeholder="如：8月中伏迎峰度夏负荷 / 周末非工作日低谷样本"
              clearable
            />
          </el-form-item>
        </el-col>
      </el-row>
    </el-form>

    <el-tabs v-model="activeTab" type="border-card" style="margin-bottom: 14px">
      <!-- Tab 1: 批量粘贴 / 快捷预设 -->
      <el-tab-pane name="paste">
        <template #label>
          <span><el-icon><DocumentCopy /></el-icon> 快捷批量粘贴 (推荐)</span>
        </template>
        <div style="display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px; margin-bottom: 8px">
          <div style="font-size: 13px; color: #606266">
            支持从 Excel 或文本直接粘贴负荷数值（支持换行、逗号、全半角空格与制表符）：
            <el-tag
              :type="rawParsedCount === 24 ? 'success' : (rawParsedCount > 0 ? 'warning' : 'info')"
              size="small"
              style="margin-left: 6px"
            >
              {{ parsedTip }}
            </el-tag>
          </div>
          <div v-if="canEditManual" style="display: flex; gap: 6px; flex-wrap: wrap">
            <el-button size="small" type="primary" plain @click="applyPreset('INDUSTRY')">典型两峰一谷工业</el-button>
            <el-button size="small" type="success" plain @click="applyPreset('COMMERCIAL')">典型商业日间高峰</el-button>
            <el-button size="small" type="warning" plain @click="applyPreset('RESIDENTIAL')">典型居民晚高峰</el-button>
            <el-button size="small" text @click="clearValues">清空</el-button>
          </div>
        </div>
        <el-input
          v-model="pasteText"
          :disabled="!canEditManual"
          type="textarea"
          :rows="6"
          placeholder="例如：&#10;0.21, 0.19, 0.18, 0.17, 0.19, 0.22, 0.28, 0.39, 0.48, 0.54, 0.56, 0.51, 0.43, 0.41, 0.46, 0.59, 0.62, 0.57, 0.45, 0.38, 0.34, 0.31, 0.26, 0.22"
          @input="handlePasteInput"
        />
      </el-tab-pane>

      <!-- Tab 2: 24 小时逐点网格 -->
      <el-tab-pane name="grid">
        <template #label>
          <span><el-icon><Grid /></el-icon> 24 小时逐点编辑 (00:00 ~ 23:00)</span>
        </template>
        <div class="hourly-grid">
          <div v-for="h in 24" :key="h - 1" class="hour-cell">
            <span class="hour-label">{{ String(h - 1).padStart(2, '0') }}:00</span>
            <el-input-number
              v-model="hourlyList[h - 1]"
              :disabled="!canEditManual"
              :precision="4"
              :step="0.05"
              :controls="false"
              size="small"
              style="width: 100%"
              @change="onGridValueChanged"
            />
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 24 小时曲线实时预览与统计指标 -->
    <el-card shadow="never" style="margin-bottom: 14px; background: #fafafa">
      <div style="display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px; margin-bottom: 8px">
        <span style="font-weight: 600; font-size: 13px; color: #303133">
          <el-icon><DataLine /></el-icon> 单日 24 小时负荷曲线实时预览 ({{ formData.date || '未选日期' }})
        </span>
        <div style="display: flex; gap: 10px 14px; flex-wrap: wrap; align-items: center; font-size: 13px; color: #606266">
          <span>日总电量：<strong style="color: #409EFF">{{ calcStats.energy.toFixed(4) }} kWh</strong></span>
          <span>最高峰值：<strong style="color: #F56C6C">{{ calcStats.peak.toFixed(4) }} kW</strong></span>
          <span>最低谷值：<strong style="color: #67C23A">{{ calcStats.valley.toFixed(4) }} kW</strong></span>
          <span>峰谷差：<strong>{{ calcStats.diff.toFixed(4) }} kW</strong></span>
          <span v-if="canEditManual" style="display: inline-flex; align-items: center; gap: 6px">
            <el-input-number
              v-model="targetDailyEnergyInput"
              :min="0"
              :precision="2"
              :controls="false"
              size="small"
              placeholder="目标单日电量(kWh)"
              style="width: 135px"
            />
            <el-button size="small" type="primary" plain @click="scaleCurveToDailyEnergy">
              按日电量缩放
            </el-button>
          </span>
        </div>
      </div>
      <div ref="previewChartRef" style="width: 100%; height: 210px"></div>
    </el-card>

    <!-- 当前项目已有手动录入日数据列表 -->
    <div style="margin-bottom: 8px; display: flex; justify-content: space-between; align-items: center">
      <span style="font-size: 13px; font-weight: 600; color: #606266">
        当前项目已录入的手动日数据集 ({{ manualDaysList.length }} 天)
      </span>
      <el-button size="small" link type="primary" @click="fetchManualDays">刷新列表</el-button>
    </div>
    <el-table
      :data="manualDaysList"
      border
      stripe
      size="small"
      max-height="160"
      empty-text="暂无手动录入数据，录入后将显示在此并作为模拟增强基准日"
    >
      <el-table-column prop="dataDate" label="数据日期" width="115" align="center" />
      <el-table-column label="24点状态" width="100" align="center">
        <template #default="{ row }">
          <el-tag type="success" size="small">完整 24 点</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="日总电量 (kWh)" width="125" align="right">
        <template #default="{ row }">
          <span style="font-weight: 600; color: #409EFF">{{ calcRowEnergy(row.hourlyValues) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="峰值功率 (kW)" width="115" align="right">
        <template #default="{ row }">
          <span style="font-weight: 600; color: #F56C6C">{{ calcRowPeak(row.hourlyValues) }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="remark" label="备注说明" min-width="150" show-overflow-tooltip />
      <el-table-column label="操作" width="130" align="center">
        <template #default="{ row }">
          <el-button type="primary" link size="small" @click="loadRowToForm(row)">载入查看</el-button>
          <el-popconfirm
            v-if="authStore.hasPermi('loadsim:raw:remove')"
            title="确定删除该日手动数据并重新聚合项目总负荷？"
            @confirm="handleDeleteRow(row)"
          >
            <template #reference>
              <el-button type="danger" link size="small">删除</el-button>
            </template>
          </el-popconfirm>
        </template>
      </el-table-column>
    </el-table>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button
        v-if="canEditManual"
        type="primary"
        :loading="saving"
        @click="submitSaveManualDay"
      >
        <el-icon><Check /></el-icon> 确认保存并并入数据集
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, reactive, computed, nextTick, onMounted, onBeforeUnmount } from 'vue'
import echarts, { createChartResizeController } from '@/utils/echarts'
import { ElMessage } from 'element-plus'
import { manualDayApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'

const emit = defineEmits(['saved'])
const projectStore = useProjectStore()
const authStore = useAuthStore()
const canEditManual = computed(() => authStore.hasPermi(['loadsim:raw:import', 'loadsim:sim:exec']))

const visible = ref(false)
const saving = ref(false)
const activeTab = ref('paste')
const previewChartRef = ref(null)
let chartInstance = null
const chartResizer = createChartResizeController(() => chartInstance?.resize())

const formData = reactive({
  date: '2026-08-15',
  remark: '夏季典型负荷手动录入'
})

const pasteText = ref('')
const hourlyList = ref(new Array(24).fill(0.35))
const targetDailyEnergyInput = ref(undefined)
const manualDaysList = ref([])
const rawParsedCount = ref(24)

// 统计指标
const calcStats = computed(() => {
  const vals = hourlyList.value || []
  if (vals.length === 0) return { energy: 0, peak: 0, valley: 0, diff: 0 }
  let sum = 0
  let max = -Infinity
  let min = Infinity
  for (const v of vals) {
    const num = Number(v) || 0
    sum += num
    if (num > max) max = num
    if (num < min) min = num
  }
  return {
    energy: sum,
    peak: max === -Infinity ? 0 : max,
    valley: min === Infinity ? 0 : min,
    diff: max - min > 0 ? max - min : 0
  }
})

const parsedTip = computed(() => {
  const cnt = rawParsedCount.value
  if (cnt === 24) return '已精确识别 24 点'
  if (cnt === 0) return '未识别到数值'
  if (cnt === 96) return '已识别 96 点 (15分钟粒度)，自动按小时均值归纳为 24 点'
  if (cnt > 24) return `已识别 ${cnt} 点，自动等权均值归纳为 24 点`
  return `已识别 ${cnt} 点，自动线性内插平滑扩展为 24 点`
})

const open = (defaultDate = null) => {
  visible.value = true
  const defaultYear = projectStore.defaultProjectYear || 2026
  if (typeof defaultDate === 'string' && defaultDate.trim()) {
    formData.date = defaultDate.trim()
  } else {
    formData.date = `${defaultYear}-08-15`
  }
  fetchManualDays()
  if (!pasteText.value || pasteText.value.trim().length === 0) {
    applyPreset('INDUSTRY')
  }
}

const onDialogOpened = () => {
  nextTick(() => {
    initOrUpdateChart()
  })
}

const onDialogClosed = () => {
  if (chartInstance) {
    chartInstance.dispose()
    chartInstance = null
  }
}

const onDateChanged = () => {
  if (chartInstance) {
    updateChartData()
  }
}

// 快捷预设曲线
const applyPreset = (type) => {
  let arr = []
  if (type === 'INDUSTRY') {
    formData.remark = '典型工业两峰一谷负荷'
    arr = [
      0.22, 0.20, 0.18, 0.17, 0.19, 0.23, 0.31, 0.44, 0.58, 0.65, 0.68, 0.62,
      0.48, 0.45, 0.55, 0.70, 0.72, 0.66, 0.49, 0.38, 0.33, 0.29, 0.26, 0.23
    ]
  } else if (type === 'COMMERCIAL') {
    formData.remark = '典型商业日间高峰负荷'
    arr = [
      0.12, 0.11, 0.10, 0.10, 0.11, 0.13, 0.18, 0.28, 0.45, 0.62, 0.75, 0.78,
      0.72, 0.68, 0.74, 0.79, 0.82, 0.76, 0.65, 0.52, 0.39, 0.28, 0.18, 0.14
    ]
  } else if (type === 'RESIDENTIAL') {
    formData.remark = '典型居民晚高峰负荷'
    arr = [
      0.18, 0.15, 0.13, 0.12, 0.12, 0.15, 0.25, 0.36, 0.32, 0.28, 0.29, 0.31,
      0.28, 0.26, 0.27, 0.30, 0.38, 0.52, 0.72, 0.85, 0.81, 0.65, 0.42, 0.26
    ]
  }
  hourlyList.value = arr
  pasteText.value = arr.join(', ')
  rawParsedCount.value = 24
  nextTick(initOrUpdateChart)
}

const clearValues = () => {
  pasteText.value = ''
  hourlyList.value = new Array(24).fill(0)
  rawParsedCount.value = 0
  nextTick(initOrUpdateChart)
}

const scaleCurveToDailyEnergy = () => {
  const target = Number(targetDailyEnergyInput.value)
  if (!Number.isFinite(target) || target <= 0) {
    ElMessage.warning('请先输入大于 0 的目标单日总电量 (kWh)')
    return
  }
  const curSum = calcStats.value.energy
  if (curSum <= 1e-9) {
    ElMessage.warning('当前 24 小时曲线总电量为 0，请先选择预设曲线或粘贴波形')
    return
  }
  const ratio = target / curSum
  hourlyList.value = hourlyList.value.map((v) => Number((Number(v || 0) * ratio).toFixed(4)))
  pasteText.value = hourlyList.value.map((v) => Number(v || 0).toFixed(4)).join(', ')
  rawParsedCount.value = 24
  nextTick(initOrUpdateChart)
  ElMessage.success(`已按目标单日总电量 ${target.toFixed(2)} kWh 等比缩放 24 点负荷曲线`)
}

// 解析粘贴文本为 24 点（严格匹配纯数值，自动跳过粘贴进来的日期 YYYY-MM-DD 或时间 HH:mm 标识）
const NUMERIC_TOKEN_RE = /^[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?$/

const handlePasteInput = () => {
  const text = pasteText.value || ''
  const tokens = text
    .replace(/[，；]/g, ',')
    .split(/[\r\n,;\t\s\u3000]+/)
    .map((s) => s.trim())
    .filter((s) => s.length > 0)

  const nums = []
  for (const t of tokens) {
    if (!NUMERIC_TOKEN_RE.test(t)) {
      continue
    }
    const val = Number(t)
    if (Number.isFinite(val)) {
      nums.push(Math.max(0, val))
    }
  }

  rawParsedCount.value = nums.length
  if (nums.length === 24) {
    hourlyList.value = nums
  } else if (nums.length > 0) {
    // 归一化重采样到 24 点
    hourlyList.value = resampleTo24(nums)
  } else {
    hourlyList.value = new Array(24).fill(0)
  }
  nextTick(initOrUpdateChart)
}

const onGridValueChanged = () => {
  pasteText.value = hourlyList.value.map((v) => Number(v || 0).toFixed(4)).join(', ')
  rawParsedCount.value = 24
  nextTick(initOrUpdateChart)
}

const resampleTo24 = (nums) => {
  if (nums.length === 24) return nums
  if (nums.length === 1) return new Array(24).fill(nums[0])
  // 若大于 24（如 96 点 15 分钟采样），按组等权平均聚合为 24 点
  if (nums.length > 24) {
    const res = []
    const step = nums.length / 24.0
    for (let h = 0; h < 24; h++) {
      let start = Math.round(h * step)
      let end = Math.round((h + 1) * step)
      if (end <= start) end = start + 1
      end = Math.min(end, nums.length)
      let sum = 0
      let count = 0
      for (let j = start; j < end; j++) {
        sum += nums[j]
        count++
      }
      res.push(count > 0 ? sum / count : 0)
    }
    return res
  }
  // 若小于 24，使用线性内插生成平滑 24 点
  const res = []
  const n = nums.length
  for (let i = 0; i < 24; i++) {
    const origIdx = (i * (n - 1)) / 23.0
    const low = Math.floor(origIdx)
    const high = Math.ceil(origIdx)
    if (low === high || high >= n) {
      res.push(nums[Math.min(low, n - 1)])
    } else {
      const frac = origIdx - low
      res.push(nums[low] * (1.0 - frac) + nums[high] * frac)
    }
  }
  return res
}

// 初始化与更新 ECharts
const initOrUpdateChart = () => {
  if (!previewChartRef.value) return
  if (previewChartRef.value.clientWidth === 0 || previewChartRef.value.clientHeight === 0) return
  if (chartInstance && chartInstance.getDom() !== previewChartRef.value) {
    chartInstance.dispose()
    chartInstance = null
  }
  if (!chartInstance) {
    chartInstance = echarts.init(previewChartRef.value)
  } else {
    chartInstance.resize()
  }
  chartResizer.observe(previewChartRef.value)
  updateChartData()
}

const updateChartData = () => {
  if (!chartInstance) return
  const hours = Array.from({ length: 24 }, (_, i) => `${String(i).padStart(2, '0')}:00`)
  const data = hourlyList.value.map((v) => Number(v || 0))

  const option = {
    tooltip: {
      trigger: 'axis',
      formatter: (params) => {
        const p = params[0]
        return `${formData.date || '指定日期'} ${p.name}<br/>有功负荷: <strong>${Number(p.value).toFixed(4)} kW</strong>`
      }
    },
    grid: { top: 25, right: 25, bottom: 25, left: 55 },
    xAxis: {
      type: 'category',
      data: hours,
      axisLabel: { interval: 2, fontSize: 11 }
    },
    yAxis: {
      type: 'value',
      name: '负荷(kW)',
      nameTextStyle: { fontSize: 11 },
      axisLabel: { fontSize: 11 }
    },
    series: [
      {
        name: '有功功率',
        type: 'line',
        smooth: true,
        showSymbol: true,
        symbolSize: 6,
        data,
        itemStyle: { color: '#E6A23C' },
        lineStyle: { width: 2.5, color: '#E6A23C' },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: 'rgba(230, 162, 60, 0.40)' },
            { offset: 1, color: 'rgba(230, 162, 60, 0.02)' }
          ])
        }
      }
    ]
  }
  chartInstance.setOption(option)
}

// 查询当前项目的手动日列表
const fetchManualDays = async () => {
  const pid = projectStore.currentProjectId || 1
  try {
    const res = await manualDayApi.list(pid)
    manualDaysList.value = res.data || []
  } catch (err) {
    console.error('获取手动日列表失败', err)
  }
}

const calcRowEnergy = (hourlyValuesStr) => {
  if (!hourlyValuesStr) return '0.00'
  const parts = hourlyValuesStr.split(',')
  let sum = 0
  for (const p of parts) {
    sum += parseFloat(p) || 0
  }
  return sum.toFixed(2)
}

const calcRowPeak = (hourlyValuesStr) => {
  if (!hourlyValuesStr) return '0.00'
  const parts = hourlyValuesStr.split(',')
  let max = 0
  for (const p of parts) {
    const v = parseFloat(p) || 0
    if (v > max) max = v
  }
  return max.toFixed(4)
}

const loadRowToForm = (row) => {
  formData.date = row.dataDate
  formData.remark = row.remark || ''
  const parts = (row.hourlyValues || '').split(',').map((s) => parseFloat(s) || 0)
  hourlyList.value = parts.length === 24 ? parts : resampleTo24(parts)
  pasteText.value = hourlyList.value.join(', ')
  rawParsedCount.value = 24
  nextTick(initOrUpdateChart)
  ElMessage.info(`已载入 ${row.dataDate} 的 24 点负荷数据`)
}

const handleDeleteRow = async (row) => {
  const pid = projectStore.currentProjectId || 1
  try {
    await manualDayApi.delete(row.id, pid)
    ElMessage.success(`已删除 ${row.dataDate} 的手动负荷数据并重新汇聚`)
    fetchManualDays()
    emit('saved')
  } catch (err) {
    // handled by interceptor
  }
}

// 提交保存
const submitSaveManualDay = async () => {
  if (!formData.date) {
    ElMessage.warning('请先选择数据日期！')
    return
  }
  if (activeTab.value === 'paste' && rawParsedCount.value === 0) {
    ElMessage.warning('请先录入或粘贴有效的负荷数值！')
    return
  }
  if (!hourlyList.value || hourlyList.value.length === 0) {
    ElMessage.warning('请录入或粘贴 24 小时负荷数据！')
    return
  }

  const pid = projectStore.currentProjectId || 1
  saving.value = true
  try {
    await manualDayApi.save({
      projectId: pid,
      date: formData.date,
      hourlyValues: hourlyList.value,
      remark: formData.remark
    })
    ElMessage.success(`成功保存 ${formData.date} 的 24 点负荷数据并并入数据集！`)
    fetchManualDays()
    emit('saved')
  } catch (err) {
    // handled by interceptor
  } finally {
    saving.value = false
  }
}

defineExpose({
  open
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
.hourly-grid {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 8px;
  max-height: 240px;
  overflow-y: auto;
  padding: 4px;
}
.hour-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  background: #fdfdfd;
  border: 1px solid #ebeef5;
  border-radius: 4px;
  padding: 4px 6px;
}
.hour-label {
  font-size: 11px;
  color: #909399;
  font-weight: 600;
  text-align: center;
}

@media (max-width: 768px) {
  .hourly-grid {
    grid-template-columns: repeat(3, 1fr);
    max-height: 280px;
  }
}

@media (max-width: 420px) {
  .hourly-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
