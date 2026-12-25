<template>
  <div class="pv-baseline-manage-page">
    <!-- 顶部说明与操作区 -->
    <el-card shadow="never" class="box-card">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="18"><Sunny /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              光伏基准出力时序数据管理（AE 列 / 标幺化基准库）
              <el-tag type="primary" effect="plain" size="small">
                当前项目：{{ projectStore.currentProject?.projectName || '默认项目' }}
              </el-tag>
            </h3>
            <p class="es-banner-desc">
              统一管理当前项目的光伏基准出力时序数据（包含在本页上传或从【源网荷储联合测算 -> AE列光伏基准出力】手动上传自动归档的曲线）。设为默认的数据集将作为光储 8760h 仿真与单 kWp 标幺化扩容的基准源。
            </p>
          </div>
        </div>
        <div class="es-banner-actions">
          <el-button
            v-if="authStore.canNavigate('/pv/generation-estimate', 'loadsim:pvestimate:view')"
            size="small"
            plain
            @click="$router.push('/pv/generation-estimate')"
          >
            <el-icon><Sunny /></el-icon> 光伏发电量计算
          </el-button>
          <el-button
            v-if="authStore.canNavigate('/loadsim/rooftop-pv', 'loadsim:rooftop:view')"
            size="small"
            plain
            @click="$router.push('/loadsim/rooftop-pv')"
          >
            <el-icon><OfficeBuilding /></el-icon> 屋面光伏排布评估
          </el-button>
          <el-button
            v-if="authStore.canNavigate('/loadsim/pv-storage', 'loadsim:pvstorage:view')"
            size="small"
            type="warning"
            plain
            @click="$router.push('/loadsim/pv-storage')"
          >
            <el-icon><Odometer /></el-icon> 前往源网荷储联合测算
          </el-button>
          <el-button v-if="canEdit" size="small" type="primary" @click="openUploadDialog('FILE')">
            <el-icon><Upload /></el-icon> 上传光伏出力 Excel/CSV
          </el-button>
          <el-button v-if="canEdit" size="small" type="success" plain @click="openUploadDialog('TEXT')">
            <el-icon><DocumentCopy /></el-icon> 粘贴时序文本导入
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 默认激活数据集 KPI 概览 -->
    <el-row :gutter="14" class="kpi-row" v-if="activeDataset">
      <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
        <div class="kpi-box kpi-default">
          <div class="kpi-label">当前默认生效光伏基准曲线</div>
          <div class="kpi-val text-ellipsis" :title="activeDataset.datasetName">{{ activeDataset.datasetName }}</div>
          <div class="kpi-sub">点数：{{ activeDataset.pointCount }} 点 | 文件：{{ activeDataset.fileName || '-' }}</div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
        <div class="kpi-box kpi-cap">
          <div class="kpi-label">基准参照装机容量 (AE列对应容量)</div>
          <div class="kpi-val">{{ formatNum(activeDataset.referenceCapKw || 187, 2) }} <small>kWp</small></div>
          <div class="kpi-sub">峰值出力：{{ formatNum(activeDataset.maxValueKw, 2) }} kW</div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
        <div class="kpi-box kpi-energy">
          <div class="kpi-label">基准曲线累计发电量</div>
          <div class="kpi-val">{{ formatNum(activeDataset.totalEnergyKwh, 1) }} <small>kWh</small></div>
          <div class="kpi-sub">平均出力：{{ formatNum(activeDataset.avgValueKw, 2) }} kW</div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
        <div class="kpi-box kpi-hours">
          <div class="kpi-label">等效年满发利用小时数</div>
          <div class="kpi-val">{{ calcEquivHours(activeDataset) }} <small>h</small></div>
          <div class="kpi-sub">峰值出力率：{{ calcPeakRatio(activeDataset) }}%</div>
        </div>
      </el-col>
    </el-row>

    <!-- 列表与 24h 曲线预览 -->
    <el-row :gutter="14" style="margin-top: 14px">
      <el-col :xs="24" :lg="14">
        <el-card shadow="never">
          <template #header>
            <div class="card-header">
              <span class="es-sec-title"><el-icon><FolderOpened /></el-icon>项目光伏出力数据集列表 ({{ datasetList.length }} 条)</span>
              <el-button size="small" link type="primary" @click="loadList">
                <el-icon><Refresh /></el-icon> 刷新列表
              </el-button>
            </div>
          </template>

          <el-table
            :data="datasetList"
            v-loading="loading"
            border
            stripe
            size="small"
            highlight-current-row
            @row-click="previewDataset"
          >
            <el-table-column prop="datasetId" label="ID" width="60" align="center" />
            <el-table-column label="数据集名称" min-width="170">
              <template #default="{ row }">
                <div style="display: flex; align-items: center; gap: 6px">
                  <el-tag v-if="row.isDefault === 1" type="success" effect="dark" size="small">默认</el-tag>
                  <span style="font-weight: 600">{{ row.datasetName }}</span>
                </div>
                <div style="font-size: 11px; color: #64748b">{{ row.fileName || '-' }}</div>
              </template>
            </el-table-column>
            <el-table-column prop="pointCount" label="点数" width="75" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.pointCount >= 8760 ? 'primary' : 'warning'" effect="plain">
                  {{ row.pointCount }}h
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="参照装机(kWp)" width="115" align="right">
              <template #default="{ row }">{{ formatNum(row.referenceCapKw || 187, 1) }}</template>
            </el-table-column>
            <el-table-column label="峰值出力(kW)" width="110" align="right">
              <template #default="{ row }">{{ formatNum(row.maxValueKw, 2) }}</template>
            </el-table-column>
            <el-table-column label="累计发电(kWh)" width="125" align="right">
              <template #default="{ row }">{{ formatNum(row.totalEnergyKwh, 1) }}</template>
            </el-table-column>
            <el-table-column label="等效满发(h)" width="100" align="right">
              <template #default="{ row }">
                <b style="color: #d97706">{{ calcEquivHours(row) }}</b>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="165" align="center" fixed="right">
              <template #default="{ row }">
                <el-button size="small" link type="primary" @click.stop="previewDataset(row)">预览</el-button>
                <el-button
                  v-if="canEdit && row.isDefault !== 1"
                  size="small"
                  link
                  type="success"
                  @click.stop="handleSetDefault(row)"
                >
                  设为默认
                </el-button>
                <el-button
                  v-if="canRemove"
                  size="small"
                  link
                  type="danger"
                  @click.stop="handleDelete(row)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>

      <el-col :xs="24" :lg="10">
        <el-card shadow="never">
          <template #header>
            <div class="card-header">
              <span class="es-sec-title"><el-icon><TrendCharts /></el-icon>24 小时典型日出力与单 kWp 标幺曲线预览</span>
              <el-tag v-if="selectedDetail" size="small" type="warning">
                {{ selectedDetail.datasetName }}
              </el-tag>
            </div>
          </template>
          <div v-if="!selectedDetail" class="empty-preview">
            请点击列表中的任意光伏数据集查看 24h 曲线与标幺化出力分布
          </div>
          <div v-else>
            <div class="preview-meta">
              <span>参照容量：<b>{{ formatNum(selectedDetail.referenceCapKw || 187, 2) }} kWp</b></span>
              <span>原单位：<b>{{ selectedDetail.unit }}</b> (倍率 {{ selectedDetail.scaleFactor }})</span>
              <span>上传时间：<b>{{ formatTime(selectedDetail.createTime) }}</b></span>
            </div>
            <div ref="curveChartRef" class="curve-chart"></div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 上传 / 文本粘贴弹窗 -->
    <el-dialog
      v-model="dialog.visible"
      :title="dialog.mode === 'FILE' ? '上传光伏基准出力时序文件 (Excel/CSV)' : '粘贴光伏基准出力时序数据'"
      width="560px"
    >
      <el-form label-width="150px" size="small">
        <el-form-item label="数据集名称">
          <el-input v-model="dialog.datasetName" placeholder="如：厂区187kWp实测基准光伏出力曲线" />
        </el-form-item>
        <el-form-item label="对应基准装机容量 (kWp)">
          <el-input-number
            v-model="dialog.referenceCapKw"
            :min="0.1"
            :max="500000"
            :step="10"
            :precision="2"
            style="width: 180px"
          />
          <span class="unit-hint">用于光储测算按装机容量等比缩放</span>
        </el-form-item>
        <el-form-item label="功率单位">
          <el-tag type="warning" effect="plain">统一为千瓦 (kW)</el-tag>
        </el-form-item>
        <el-form-item label="缩放倍率 (Scale)">
          <el-input-number v-model="dialog.scaleFactor" :min="0.0001" :max="10000" :step="0.1" :precision="4" />
        </el-form-item>
        <el-form-item label="设为项目默认基准">
          <el-switch v-model="dialog.setAsDefault" />
        </el-form-item>
        <el-form-item v-if="dialog.mode === 'FILE'" label="选择 Excel/CSV 文件">
          <input type="file" accept=".xlsx,.xls,.csv,.txt" @change="onFileSelected" />
        </el-form-item>
        <el-form-item v-else label="粘贴时序数值">
          <el-input
            v-model="dialog.textContent"
            type="textarea"
            :rows="7"
            placeholder="支持粘贴 24 点（典型日）或 8760 点（全年逐时）光伏出力数据，每行一个数值或包含时间戳+数值两列"
          />
        </el-form-item>
        <el-form-item label="备注说明">
          <el-input v-model="dialog.remark" placeholder="选填：记录气象年份、逆变器编号或数据来源" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button size="small" @click="dialog.visible = false">取消</el-button>
        <el-button size="small" type="primary" :loading="dialog.submitting" @click="submitDialog">
          确认导入并归档至光伏出力库
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import echarts, { createChartResizeController } from '@/utils/echarts'
import { datasetApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'

const projectStore = useProjectStore()
const authStore = useAuthStore()

const canEdit = computed(() =>
  authStore.hasPermi(['loadsim:pvdata:edit', 'loadsim:pvstorage:exec'])
)
const canRemove = computed(() =>
  authStore.hasPermi('loadsim:pvdata:remove')
)

const loading = ref(false)
const datasetList = ref([])
const selectedDetail = ref(null)
const curveChartRef = ref(null)
let curveChart = null
const chartResizer = createChartResizeController(() => curveChart?.resize())

const activeDataset = computed(() =>
  datasetList.value.find(d => d.isDefault === 1) || datasetList.value[0] || null
)

const dialog = reactive({
  visible: false,
  mode: 'FILE',
  datasetName: '',
  referenceCapKw: 187.0,
  unit: 'kW',
  scaleFactor: 1.0,
  setAsDefault: true,
  remark: '',
  file: null,
  textContent: '',
  submitting: false
})

const formatNum = (val, digits = 2) => {
  const n = Number(val)
  if (!Number.isFinite(n)) return '0.00'
  return n.toLocaleString('zh-CN', { minimumFractionDigits: digits, maximumFractionDigits: digits })
}

const formatTime = (t) => {
  if (!t) return '-'
  return String(t).replace('T', ' ').substring(0, 19)
}

const calcEquivHours = (row) => {
  if (!row) return '0.0'
  const refCap = Number(row.referenceCapKw || 187)
  if (refCap <= 0) return '0.0'
  const total = Number(row.totalEnergyKwh || 0)
  // 若仅 24 点，折算全年 365 天等效满发小时
  const factor = (row.pointCount && row.pointCount <= 24) ? 365 : 1
  return ((total * factor) / refCap).toFixed(1)
}

const calcPeakRatio = (row) => {
  if (!row) return '0.0'
  const refCap = Number(row.referenceCapKw || 187)
  if (refCap <= 0) return '0.0'
  return ((Number(row.maxValueKw || 0) / refCap) * 100).toFixed(1)
}

const loadList = async () => {
  loading.value = true
  try {
    const pid = projectStore.currentProjectId || 1
    const res = await datasetApi.list({
      projectId: pid,
      category: 'PV_BASELINE',
      includeSeries: false
    })
    datasetList.value = Array.isArray(res.data) ? res.data : []
    if (datasetList.value.length > 0) {
      const def = datasetList.value.find(d => d.isDefault === 1) || datasetList.value[0]
      await previewDataset(def)
    } else {
      selectedDetail.value = null
    }
  } finally {
    loading.value = false
  }
}

const previewDataset = async (row) => {
  if (!row || !row.datasetId) return
  const res = await datasetApi.getDetail(row.datasetId)
  selectedDetail.value = res.data || row
  await nextTick()
  renderCurveChart()
}

const renderCurveChart = () => {
  if (!curveChartRef.value || !selectedDetail.value) return
  if (!curveChart) {
    curveChart = echarts.init(curveChartRef.value)
  }
  chartResizer.observe(curveChartRef.value)
  const series = Array.isArray(selectedDetail.value.series) ? selectedDetail.value.series : []
  const refCap = Number(selectedDetail.value.referenceCapKw || 187) || 187
  // 提取 24 小时典型日（若 >= 24 点，计算所有天的逐时最高出力日或首日曲线与平均逐时曲线）
  const hours = Array.from({ length: 24 }, (_, h) => `${String(h).padStart(2, '0')}:00`)
  const avg24 = new Array(24).fill(0)
  const counts = new Array(24).fill(0)
  for (let i = 0; i < series.length; i++) {
    const h = i % 24
    avg24[h] += Number(series[i] || 0)
    counts[h]++
  }
  const kwCurve = avg24.map((sum, h) => Number((counts[h] > 0 ? sum / counts[h] : 0).toFixed(2)))
  const perKwpCurve = kwCurve.map(v => Number((v / refCap).toFixed(4)))

  curveChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['日均逐时出力 (kW)', '单 kWp 标幺出力 (kW/kWp)'], top: 4 },
    grid: { left: 55, right: 60, top: 38, bottom: 32 },
    xAxis: { type: 'category', data: hours },
    yAxis: [
      { type: 'value', name: '出力 (kW)' },
      { type: 'value', name: '标幺 (kW/kWp)', max: 1.2 }
    ],
    series: [
      {
        name: '日均逐时出力 (kW)',
        type: 'line',
        smooth: true,
        areaStyle: { color: 'rgba(245, 158, 11, 0.22)' },
        itemStyle: { color: '#f59e0b' },
        data: kwCurve
      },
      {
        name: '单 kWp 标幺出力 (kW/kWp)',
        type: 'line',
        yAxisIndex: 1,
        smooth: true,
        lineStyle: { type: 'dashed', width: 2 },
        itemStyle: { color: '#0284c7' },
        data: perKwpCurve
      }
    ]
  })
}

const openUploadDialog = (mode) => {
  dialog.mode = mode
  dialog.datasetName = ''
  dialog.referenceCapKw = 187.0
  dialog.unit = 'kW'
  dialog.scaleFactor = 1.0
  dialog.setAsDefault = true
  dialog.remark = ''
  dialog.file = null
  dialog.textContent = ''
  dialog.visible = true
}

const onUnitChange = (val) => {
  dialog.scaleFactor = val === 'W' ? 1.0 : 1.0
}

const onFileSelected = (e) => {
  const f = e.target.files && e.target.files[0]
  dialog.file = f || null
  if (f && !dialog.datasetName) {
    dialog.datasetName = f.name.replace(/\.[^.]+$/, '')
  }
}

const submitDialog = async () => {
  const pid = projectStore.currentProjectId || 1
  dialog.submitting = true
  try {
    if (dialog.mode === 'FILE') {
      if (!dialog.file) {
        ElMessage.warning('请先选择 Excel 或 CSV 文件')
        return
      }
      await datasetApi.upload({
        file: dialog.file,
        projectId: pid,
        category: 'PV_BASELINE',
        datasetName: dialog.datasetName || dialog.file.name,
        unit: dialog.unit,
        scaleFactor: dialog.scaleFactor,
        referenceCapKw: dialog.referenceCapKw,
        remark: dialog.remark,
        setAsDefault: dialog.setAsDefault
      })
    } else {
      if (!dialog.textContent || !dialog.textContent.trim()) {
        ElMessage.warning('请粘贴光伏出力时序文本')
        return
      }
      await datasetApi.saveText({
        projectId: pid,
        category: 'PV_BASELINE',
        datasetName: dialog.datasetName || '光伏基准出力文本导入',
        fileName: 'pv_baseline_paste.csv',
        unit: dialog.unit,
        scaleFactor: dialog.scaleFactor,
        referenceCapKw: dialog.referenceCapKw,
        remark: dialog.remark,
        setAsDefault: dialog.setAsDefault,
        textContent: dialog.textContent
      })
    }
    ElMessage.success('光伏基准出力数据已保存并归档！')
    dialog.visible = false
    await loadList()
    projectStore.fetchSharedContext()
  } finally {
    dialog.submitting = false
  }
}

const handleSetDefault = async (row) => {
  const pid = projectStore.currentProjectId || 1
  await datasetApi.setDefault(row.datasetId, pid)
  ElMessage.success(`已将【${row.datasetName}】设为当前项目默认光伏基准出力曲线`)
  await loadList()
  projectStore.fetchSharedContext()
}

const handleDelete = async (row) => {
  await ElMessageBox.confirm(
    `确定删除光伏基准出力数据集【${row.datasetName}】吗？`,
    '删除确认',
    { type: 'warning' }
  )
  await datasetApi.delete(row.datasetId)
  ElMessage.success('已删除该光伏基准出力数据集')
  await loadList()
  projectStore.fetchSharedContext()
}

watch(
  () => projectStore.currentProjectId,
  () => {
    loadList()
  }
)

onMounted(() => {
  loadList()
})

onBeforeUnmount(() => {
  chartResizer.dispose()
  if (curveChart) {
    curveChart.dispose()
    curveChart = null
  }
})
</script>

<style scoped>
.pv-baseline-manage-page {
  display: flex;
  flex-direction: column;
}
.header-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.page-title {
  margin: 0 0 6px;
  font-size: 18px;
  color: #1e293b;
}
.page-desc {
  margin: 0;
  font-size: 13px;
  color: #64748b;
}
.header-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.kpi-row {
  margin-top: 14px;
}
.kpi-box {
  padding: 12px 14px 12px 16px;
  border-radius: 8px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
}
.kpi-default {
  border-left: 3px solid #059669;
}
.kpi-cap {
  border-left: 3px solid #d97706;
}
.kpi-energy {
  border-left: 3px solid var(--es-primary, #1e40af);
}
.kpi-hours {
  border-left: 3px solid #475569;
}
.kpi-label {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 6px;
}
.kpi-val {
  font-family: var(--es-font-mono, monospace);
  font-variant-numeric: tabular-nums;
  font-size: 20px;
  font-weight: 700;
  color: #0f172a;
}
.text-ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.kpi-sub {
  margin-top: 4px;
  font-size: 12px;
  color: #64748b;
}
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
}
.empty-preview {
  height: 290px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #94a3b8;
  font-size: 13px;
}
.preview-meta {
  display: flex;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 12px;
  color: #475569;
  margin-bottom: 8px;
  padding: 6px 10px;
  background: #f8fafc;
  border-radius: 6px;
}
.curve-chart {
  width: 100%;
  height: 270px;
}
.unit-hint {
  margin-left: 8px;
  font-size: 12px;
  color: #64748b;
}
</style>
