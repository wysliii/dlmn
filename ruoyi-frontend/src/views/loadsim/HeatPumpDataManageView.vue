<template>
  <div class="hp-data-page">
    <!-- 顶部当前项目与模块联动说明栏 -->
    <el-card v-if="projectStore.currentProject" class="box-card" shadow="never">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><Upload /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              【{{ projectStore.currentProject.projectName }}】热泵负荷数据管理
              <el-tag size="small" type="primary" effect="plain">{{ projectStore.currentProject.projectCode }}</el-tag>
            </h3>
            <p class="es-banner-desc">
              统一归档本项目的 E 列热泵负荷数据（支持手工上传、热泵策略导出的 8760h 曲线及后续接入的热泵 8760 模拟成果），设为默认后将直接联动至【源网荷储联合测算】E 列计算。
            </p>
          </div>
        </div>
      </div>
    </el-card>

    <el-row :gutter="16">
      <!-- 左侧：热泵负荷数据上传与粘贴录入 -->
      <el-col :xs="24" :lg="9">
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span><el-icon><Upload /></el-icon> 上传热泵运行负荷数据 (E列)</span>
              <div style="display: flex; gap: 8px">
                <el-button
                  v-if="authStore.canNavigate('/heatpump/strategy-calc', 'loadsim:heatpump:view')"
                  type="primary"
                  link
                  size="small"
                  @click="$router.push('/heatpump/strategy-calc')"
                >
                  12时段策略配置 →
                </el-button>
                <el-button
                  v-if="authStore.canNavigate('/loadsim/pv-storage', 'loadsim:pvstorage:view')"
                  type="warning"
                  link
                  size="small"
                  @click="$router.push('/loadsim/pv-storage')"
                >
                  前往光储测算 →
                </el-button>
              </div>
            </div>
          </template>

          <el-form :model="uploadForm" :disabled="!canEdit" label-width="100px" size="default">
            <el-form-item label="当前项目">
              <el-tag type="success" effect="dark">
                {{ projectStore.currentProject?.projectName || '默认项目' }}
              </el-tag>
            </el-form-item>
            <el-form-item label="数据集名称">
              <el-input v-model="uploadForm.datasetName" placeholder="如：1号能源站热泵实测负荷曲线" clearable />
            </el-form-item>
            <el-form-item label="功率单位">
              <el-tag type="primary" effect="plain">统一为千瓦 (kW)</el-tag>
            </el-form-item>
            <el-form-item label="缩放系数">
              <el-input-number v-model="uploadForm.scaleFactor" :min="0.0001" :max="1000" :step="0.1" :precision="4" style="width: 160px" />
            </el-form-item>
            <el-form-item label="设为默认">
              <el-switch v-model="uploadForm.setAsDefault" active-text="设为当前项目默认激活热泵曲线" />
            </el-form-item>
            <el-form-item label="导入方式">
              <el-radio-group v-model="uploadForm.mode" size="small">
                <el-radio-button label="FILE">上传 Excel / CSV 文件</el-radio-button>
                <el-radio-button label="TEXT">直接粘贴逐时数值</el-radio-button>
              </el-radio-group>
            </el-form-item>

            <el-form-item v-if="uploadForm.mode === 'FILE'" label="选择文件">
              <el-upload
                v-model:file-list="fileList"
                drag
                :auto-upload="false"
                :limit="1"
                accept=".xlsx,.xls,.csv,.txt"
                :on-change="handleFileSelect"
                :on-remove="handleFileRemove"
                style="width: 100%"
              >
                <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
                <div class="el-upload__text">拖拽热泵负荷表至此，或 <em>点击选择</em></div>
                <template #tip>
                  <div class="el-upload__tip">
                    支持 24点典型日、多日样本(带时间戳) 或 8760小时全年热泵负荷序列
                  </div>
                </template>
              </el-upload>
            </el-form-item>

            <el-form-item v-else label="粘贴序列">
              <el-input
                v-model="uploadForm.textContent"
                type="textarea"
                :rows="6"
                placeholder="每行一个功率数值，或 [时间戳, 功率]（支持 24 行典型日或 8760 行全年数据）"
              />
            </el-form-item>

            <el-form-item label="备注说明">
              <el-input v-model="uploadForm.remark" placeholder="选填，如：冬季采暖+夏季制冷实测" clearable />
            </el-form-item>

            <el-form-item v-if="canEdit">
              <el-button type="primary" :loading="submitting" @click="submitSave">
                <el-icon><Check /></el-icon> 保存至热泵负荷库
              </el-button>
              <el-button type="success" plain :loading="submitting" @click="insertDemoHeatPumpCurve">
                <el-icon><MagicStick /></el-icon> 生成典型热泵日负荷示例
              </el-button>
            </el-form-item>
            <el-alert
              v-else
              title="当前账号仅具备热泵负荷查看权限，无导入或修改权限"
              type="info"
              :closable="false"
              show-icon
            />
          </el-form>
        </el-card>
      </el-col>

      <!-- 右侧：24小时典型曲线预览与已保存的热泵负荷数据集列表 -->
      <el-col :xs="24" :lg="15">
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>
                <el-icon><TrendCharts /></el-icon>
                热泵 24 小时典型负荷曲线预览 (kW)
                <el-tag v-if="selectedDataset" size="small" type="primary" style="margin-left: 8px">
                  {{ selectedDataset.datasetName }} ({{ selectedDataset.pointCount }} 点 · 折算年耗电 {{ fmtNum(selectedDataset.totalEnergyKwh) }} kWh)
                </el-tag>
              </span>
            </div>
          </template>
          <div ref="chartRef" style="width: 100%; height: 290px"></div>
        </el-card>

        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>当前项目已保存的热泵负荷数据集 ({{ datasets.length }} 份)</span>
              <el-button size="small" @click="fetchDatasets">刷新列表</el-button>
            </div>
          </template>

          <el-table
            :data="datasets"
            border
            stripe
            highlight-current-row
            size="small"
            v-loading="loading"
            @row-click="handleSelectRow"
          >
            <el-table-column prop="datasetId" label="ID" width="55" align="center" />
            <el-table-column prop="datasetName" label="热泵数据集名称" min-width="160" show-overflow-tooltip />
            <el-table-column label="状态" width="95" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.isDefault === 1" type="success" effect="dark" size="small">默认生效</el-tag>
                <el-tag v-else type="info" size="small">备选档案</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="pointCount" label="点数" width="75" align="center">
              <template #default="{ row }">{{ row.pointCount }} 点</template>
            </el-table-column>
            <el-table-column label="单位 / 缩放" width="105" align="center">
              <template #default="{ row }">
                {{ row.unit || 'kW' }} × {{ Number(row.scaleFactor || 1).toFixed(2) }}
              </template>
            </el-table-column>
            <el-table-column label="折算年耗电(kWh)" width="135" align="right">
              <template #default="{ row }">
                <b style="color: #0891b2">{{ fmtNum(row.totalEnergyKwh) }}</b>
              </template>
            </el-table-column>
            <el-table-column label="峰值功率(kW)" width="110" align="right">
              <template #default="{ row }">{{ fmtNum(row.peakPowerKw) }}</template>
            </el-table-column>
            <el-table-column prop="remark" label="来源/备注" min-width="140" show-overflow-tooltip />
            <el-table-column label="操作" width="150" align="center" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-if="canEdit && row.isDefault !== 1"
                  type="primary"
                  link
                  size="small"
                  @click.stop="handleSetDefault(row)"
                >
                  设为默认
                </el-button>
                <el-button
                  v-if="canRemove"
                  type="danger"
                  link
                  size="small"
                  @click.stop="handleDelete(row)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import echarts, { createChartResizeController } from '@/utils/echarts'
import { ElMessage, ElMessageBox } from 'element-plus'
import { datasetApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'

const projectStore = useProjectStore()
const authStore = useAuthStore()

const canEdit = computed(() =>
  authStore.hasPermi(['loadsim:heatpump:edit', 'loadsim:pvstorage:exec'])
)
const canRemove = computed(() =>
  authStore.hasPermi('loadsim:heatpump:remove')
)

const loading = ref(false)
const submitting = ref(false)
const datasets = ref([])
const selectedDataset = ref(null)
const fileList = ref([])
const selectedFile = ref(null)

const uploadForm = reactive({
  datasetName: '',
  unit: 'kW',
  scaleFactor: 1.0,
  setAsDefault: true,
  mode: 'FILE',
  textContent: '',
  remark: ''
})

const chartRef = ref(null)
let chartInstance = null
const chartResizer = createChartResizeController(() => chartInstance?.resize())

const fmtNum = (v) => {
  const n = Number(v)
  if (!Number.isFinite(n)) return '0.00'
  return n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

const handleFileSelect = (uploadFile) => {
  selectedFile.value = uploadFile.raw
  if (!uploadForm.datasetName && uploadFile.name) {
    uploadForm.datasetName = uploadFile.name.replace(/\.[^.]+$/, '')
  }
}

const handleFileRemove = () => {
  selectedFile.value = null
}

const fetchDatasets = async () => {
  const pid = projectStore.currentProjectId || 1
  loading.value = true
  try {
    const res = await datasetApi.list({ projectId: pid, category: 'HEAT_PUMP_LOAD' })
    datasets.value = res.data || []
    if (datasets.value.length > 0) {
      handleSelectRow(datasets.value[0])
    } else {
      selectedDataset.value = null
      renderChart([])
    }
  } finally {
    loading.value = false
  }
}

const handleSelectRow = (row) => {
  selectedDataset.value = row
  renderChart(row?.preview24h || [])
}

const renderChart = (preview24h) => {
  nextTick(() => {
    if (!chartRef.value) return
    if (!chartInstance) {
      chartInstance = echarts.init(chartRef.value)
    }
    chartResizer.observe(chartRef.value)
    const hours = Array.from({ length: 24 }, (_, i) => `${String(i).padStart(2, '0')}:00`)
    const vals = hours.map((_, i) => Number(preview24h[i] || 0))
    chartInstance.setOption({
      tooltip: { trigger: 'axis' },
      grid: { left: 55, right: 25, top: 30, bottom: 30 },
      xAxis: { type: 'category', data: hours },
      yAxis: { type: 'value', name: '热泵功率 (kW)' },
      series: [
        {
          name: '热泵典型小时负荷(kW)',
          type: 'line',
          smooth: true,
          data: vals,
          itemStyle: { color: '#0891b2' },
          areaStyle: { color: 'rgba(8, 145, 178, 0.15)' }
        }
      ]
    }, true)
  })
}

const submitSave = async () => {
  const pid = projectStore.currentProjectId || 1
  if (uploadForm.mode === 'FILE' && !selectedFile.value) {
    ElMessage.warning('请先选择要上传的热泵负荷 Excel/CSV 文件！')
    return
  }
  if (uploadForm.mode === 'TEXT' && (!uploadForm.textContent || !uploadForm.textContent.trim())) {
    ElMessage.warning('请先粘贴热泵逐时负荷数值！')
    return
  }
  submitting.value = true
  try {
    if (uploadForm.mode === 'FILE') {
      const fd = new FormData()
      fd.append('file', selectedFile.value)
      fd.append('projectId', pid)
      fd.append('category', 'HEAT_PUMP_LOAD')
      if (uploadForm.datasetName) fd.append('datasetName', uploadForm.datasetName)
      fd.append('unit', uploadForm.unit)
      fd.append('scaleFactor', uploadForm.scaleFactor)
      fd.append('setAsDefault', uploadForm.setAsDefault)
      if (uploadForm.remark) fd.append('remark', uploadForm.remark)
      const res = await datasetApi.upload(fd)
      ElMessage.success(res.msg || '热泵负荷数据已保存！')
    } else {
      const res = await datasetApi.saveText({
        projectId: pid,
        category: 'HEAT_PUMP_LOAD',
        datasetName: uploadForm.datasetName || '手动粘贴热泵负荷曲线',
        unit: uploadForm.unit,
        scaleFactor: uploadForm.scaleFactor,
        setAsDefault: uploadForm.setAsDefault,
        remark: uploadForm.remark || '热泵负荷数据管理页面粘贴录入',
        textContent: uploadForm.textContent
      })
      ElMessage.success(res.msg || '热泵负荷数据已保存！')
    }
    fileList.value = []
    selectedFile.value = null
    uploadForm.datasetName = ''
    uploadForm.textContent = ''
    await Promise.all([fetchDatasets(), projectStore.fetchSharedContext(pid)])
  } finally {
    submitting.value = false
  }
}

const insertDemoHeatPumpCurve = async () => {
  const pid = projectStore.currentProjectId || 1
  const demo24 = [
    204, 204, 204, 204, 204, 254, 254, 304, 354, 354, 354, 354,
    304, 304, 354, 354, 354, 304, 254, 254, 204, 204, 204, 204
  ]
  submitting.value = true
  try {
    await datasetApi.saveText({
      projectId: pid,
      category: 'HEAT_PUMP_LOAD',
      datasetName: '典型供暖期24小时热泵负荷示例',
      fileName: '典型热泵24h负荷.csv',
      unit: 'kW',
      scaleFactor: 1.0,
      setAsDefault: true,
      remark: '示例：水泵54kW + 3~6台50kW热泵机组24h出力',
      series: demo24
    })
    ElMessage.success('已生成并激活典型热泵负荷数据集！')
    await Promise.all([fetchDatasets(), projectStore.fetchSharedContext(pid)])
  } finally {
    submitting.value = false
  }
}

const handleSetDefault = async (row) => {
  const pid = projectStore.currentProjectId || 1
  await datasetApi.setDefault(row.datasetId, pid)
  ElMessage.success(`已将【${row.datasetName}】设为当前项目默认热泵负荷数据`)
  await Promise.all([fetchDatasets(), projectStore.fetchSharedContext(pid)])
}

const handleDelete = (row) => {
  ElMessageBox.confirm(`确认删除热泵负荷数据集【${row.datasetName}】吗？`, '删除确认', { type: 'warning' })
    .then(async () => {
      await datasetApi.delete(row.datasetId)
      ElMessage.success('已删除热泵数据集')
      await Promise.all([fetchDatasets(), projectStore.fetchSharedContext(projectStore.currentProjectId)])
    })
    .catch(() => {})
}

watch(
  () => projectStore.currentProjectId,
  () => {
    fetchDatasets()
  }
)

onMounted(() => {
  fetchDatasets()
})

onBeforeUnmount(() => {
  chartResizer.dispose()
  chartInstance?.dispose()
  chartInstance = null
})
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-weight: 600;
}
</style>
