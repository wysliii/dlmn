<template>
  <div>
    <!-- 当前所属项目科技横幅 -->
    <el-card v-if="projectStore.currentProject" class="box-card" shadow="never">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><Upload /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              【{{ projectStore.currentProject.projectName }}】电力负荷数据管理
              <el-tag size="small" type="primary" effect="plain">{{ projectStore.currentProject.projectCode }}</el-tag>
              <el-tag size="small" type="success" effect="plain">{{ projectStore.currentProject.voltageLevel }}</el-tag>
            </h3>
            <p class="es-banner-desc">
              支持导入 CSV / Excel 24 小时表计负荷曲线或手工录入单日负荷，所有表计数据自动归属当前项目并在同一时刻累加聚合。
            </p>
          </div>
        </div>
      </div>
    </el-card>

    <el-row :gutter="16">
      <el-col :xs="24" :lg="10">
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span><el-icon><Upload /></el-icon> 上传 24 小时电力负荷表至当前项目</span>
              <div style="display: flex; flex-wrap: wrap; gap: 6px">
                <el-button
                  v-if="authStore.hasPermi(['loadsim:raw:import', 'loadsim:sim:exec', 'loadsim:raw:remove'])"
                  type="warning"
                  link
                  @click="openManualDayDialog()"
                >
                  <el-icon><EditPen /></el-icon> 手工录入单日24点数据
                </el-button>
                <el-button v-if="authStore.hasPermi('loadsim:raw:import')" type="primary" link @click="openPasteDialog">
                  <el-icon><DocumentCopy /></el-icon> 直接粘贴CSV数据
                </el-button>
              </div>
            </div>
          </template>

          <el-form :disabled="!authStore.hasPermi('loadsim:raw:import')" label-width="95px" size="default">
            <el-form-item label="当前项目">
              <el-tag type="success" effect="dark">
                {{ projectStore.currentProject?.projectName || '默认项目' }}
              </el-tag>
            </el-form-item>
            <el-form-item label="表计编码">
              <el-input v-model="uploadForm.meterCode" placeholder="选填，同一块表多次导入填相同编码（如 M01）可自动去重" clearable />
            </el-form-item>
            <el-form-item label="表计/台区名">
              <el-input v-model="uploadForm.meterName" placeholder="选填，如：1号主变表计 / 2号专线表计" clearable />
            </el-form-item>
            <el-form-item label="批次备注">
              <el-input v-model="uploadForm.remark" placeholder="选填，如：7月实测采样表" clearable />
            </el-form-item>
            <el-form-item label="多表模式">
              <el-switch
                v-model="uploadForm.treatFilesAsDistinctMeters"
                active-text="按不同表计同刻相加"
                inactive-text="视为同一表计续传"
              />
              <div style="font-size: 12px; color: #909399; line-height: 1.4; margin-top: 2px">
                同时传多栋楼/多专线表计选【开启】；国网导出的同表多日分片文件请保持【关闭】
              </div>
            </el-form-item>
            <el-form-item label="选择文件">
              <el-upload
                ref="uploadRef"
                drag
                multiple
                :auto-upload="false"
                :on-change="handleFileChange"
                :on-remove="handleFileRemove"
                :file-list="fileList"
                accept=".csv,.xls,.xlsx,.txt"
                style="width: 100%"
              >
                <el-icon class="el-icon--upload"><upload-filled /></el-icon>
                <div class="el-upload__text">
                  将多份 24 小时负荷表拖拽至此，或 <em>点击选择文件</em>
                </div>
                <template #tip>
                  <div class="el-upload__tip">
                    标准5列表头：<code>数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)</code>，上传后自动将当前项目同一时刻负荷相加。
                  </div>
                </template>
              </el-upload>
            </el-form-item>
            <el-form-item v-if="authStore.hasPermi('loadsim:raw:import')">
              <el-button type="primary" :loading="uploading" @click="submitUpload">
                <el-icon><Check /></el-icon> 导入至当前项目并累加
              </el-button>
              <el-button type="success" plain :loading="uploading" @click="loadDemoSecondMeter">
                <el-icon><MagicStick /></el-icon> 一键向当前项目追加示例数据
              </el-button>
            </el-form-item>
            <el-alert
              v-else
              title="当前账号仅具备原始负荷查看权限，无导入权限"
              type="info"
              :closable="false"
              show-icon
            />
          </el-form>
        </el-card>
      </el-col>

      <!-- 右侧：单批次24小时双轴曲线预览 -->
      <el-col :xs="24" :lg="14">
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>
                <el-icon><DataAnalysis /></el-icon>
                原始表 24 小时有功/无功曲线预览
                <el-tag v-if="selectedBatch" size="small" type="info" style="margin-left: 8px">
                  {{ selectedBatch.fileName }} ({{ selectedBatch.dateRange }})
                </el-tag>
              </span>
            </div>
          </template>
          <div ref="rawChartRef" style="width: 100%; height: 325px"></div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 已导入批次与原始24小时明细表 -->
    <el-row :gutter="16">
      <el-col :xs="24" :lg="10">
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>当前项目已导入的 24 小时负荷表 ({{ batches.length }} 份)</span>
              <el-button size="small" @click="fetchBatches">刷新</el-button>
            </div>
          </template>
          <el-table
            :data="batches"
            border
            stripe
            highlight-current-row
            size="small"
            max-height="360"
            @row-click="selectBatch"
          >
            <el-table-column prop="batchId" label="ID" width="50" align="center" />
            <el-table-column prop="fileName" label="文件名" min-width="130" show-overflow-tooltip />
            <el-table-column prop="meterCode" label="表计编码" width="100" show-overflow-tooltip />
            <el-table-column prop="granularityMin" label="粒度" width="60" align="center">
              <template #default="{ row }">{{ row.granularityMin || 60 }}m</template>
            </el-table-column>
            <el-table-column prop="dateRange" label="数据日期" width="115" align="center" />
            <el-table-column prop="recordCount" label="条数" width="60" align="center" />
            <el-table-column v-if="authStore.hasPermi('loadsim:raw:remove')" label="操作" width="75" align="center">
              <template #default="{ row }">
                <el-button type="danger" link size="small" @click.stop="handleDeleteBatch(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>

      <el-col :xs="24" :lg="14">
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>原始采样明细 (数据日期, 采样方式, 时间, 总有功功率(kW), 总无功功率(kW))</span>
              <el-tag type="primary" size="small">共 {{ rawRows.length }} 条</el-tag>
            </div>
          </template>
          <el-table :data="rawRows" border stripe size="small" max-height="360">
            <el-table-column prop="dataDate" label="数据日期" width="110" align="center" />
            <el-table-column prop="sampleMode" label="采样方式" width="100" align="center" />
            <el-table-column prop="timePoint" label="时间" width="80" align="center" />
            <el-table-column prop="activePower" label="总有功功率(kW)" min-width="130" align="right">
              <template #default="{ row }">
                <span style="font-weight: 600; color: var(--es-primary)">{{ Number(row.activePower).toFixed(4) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="reactivePower" label="总无功功率(kW)" min-width="130" align="right">
              <template #default="{ row }">
                <span :style="{ color: Number(row.reactivePower) < 0 ? '#F56C6C' : '#67C23A', fontWeight: 600 }">
                  {{ Number(row.reactivePower).toFixed(4) }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="sourceFile" label="来源文件" min-width="140" show-overflow-tooltip />
          </el-table>
        </el-card>
      </el-col>
    </el-row>

    <!-- 粘贴CSV弹窗 -->
    <el-dialog v-model="pasteDialogVisible" title="直接粘贴 24 小时负荷曲线 CSV 文本至当前项目" width="650px">
      <el-form label-width="95px">
        <el-form-item label="所属项目">
          <el-tag type="success">{{ projectStore.currentProject?.projectName }}</el-tag>
        </el-form-item>
        <el-form-item label="文件名标识">
          <el-input v-model="pasteForm.fileName" placeholder="如：2026-07-21_2号表计采样.csv" />
        </el-form-item>
        <el-form-item label="表计编码">
          <el-input v-model="pasteForm.meterCode" placeholder="选填，同一块表多次导入填相同编码（如 M02）可自动去重" clearable />
        </el-form-item>
        <el-form-item label="表计名称">
          <el-input v-model="pasteForm.meterName" placeholder="如：2号配变表计" />
        </el-form-item>
        <el-form-item label="CSV内容">
          <el-input
            v-model="pasteForm.csvText"
            type="textarea"
            :rows="12"
            placeholder="数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)&#10;2026-07-21,表计采样,00:00,0.3507,0.0504..."
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pasteDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="uploading" @click="submitPasteCsv">确认导入并累加</el-button>
      </template>
    </el-dialog>

    <!-- 分类保存的电力负荷序列库（含光储测算中心手动上传的 D列日常负荷 / F列扩展负荷） -->
    <el-card class="box-card" shadow="never" style="margin-top: 16px">
      <template #header>
        <div class="card-header">
          <span class="es-sec-title">
            <el-icon><Lightning /></el-icon>
            <span>分类归档的电力负荷时序库（含光储测算中心手动上传的 D列日常电力负荷 / F列其他扩展负荷）</span>
            <el-tag type="primary" size="small">共 {{ electricDatasets.length }} 条</el-tag>
          </span>
          <div>
            <el-button
              v-if="authStore.canNavigate('/loadsim/pv-storage', 'loadsim:pvstorage:view')"
              size="small"
              type="warning"
              plain
              @click="$router.push('/loadsim/pv-storage')"
            >
              前往源网荷储联合测算
            </el-button>
            <el-button size="small" @click="fetchElectricDatasets">刷新序列库</el-button>
          </div>
        </div>
      </template>

      <el-table :data="electricDatasets" border stripe size="small" max-height="320">
        <el-table-column prop="datasetId" label="ID" width="60" align="center" />
        <el-table-column label="负荷分类" width="175" align="center">
          <template #default="{ row }">
            <el-tag :type="row.category === 'ELECTRIC_BASE' ? 'primary' : 'warning'" size="small">
              {{ row.category === 'ELECTRIC_BASE' ? '电力基础负荷(D列)' : '其他扩展电力负荷(F列)' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="数据集名称" min-width="180">
          <template #default="{ row }">
            <el-tag v-if="row.isDefault === 1" type="success" effect="dark" size="small" style="margin-right: 6px">
              默认
            </el-tag>
            <b>{{ row.datasetName }}</b>
          </template>
        </el-table-column>
        <el-table-column prop="fileName" label="来源文件名" min-width="140" show-overflow-tooltip />
        <el-table-column prop="pointCount" label="时序点数" width="90" align="center">
          <template #default="{ row }">{{ row.pointCount }} 点</template>
        </el-table-column>
        <el-table-column label="峰值负荷(kW)" width="115" align="right">
          <template #default="{ row }">{{ Number(row.maxValueKw || 0).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="平均负荷(kW)" width="115" align="right">
          <template #default="{ row }">{{ Number(row.avgValueKw || 0).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="累计电量(kWh)" width="130" align="right">
          <template #default="{ row }">{{ Number(row.totalEnergyKwh || 0).toFixed(1) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="265" align="center" fixed="right">
          <template #default="{ row }">
            <el-button size="small" link type="primary" @click="previewElectricDataset(row)">
              曲线预览
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:raw:import') && row.isDefault !== 1"
              size="small"
              link
              type="success"
              @click="setDefaultElectricDataset(row)"
            >
              设为默认
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:raw:import') && row.category === 'ELECTRIC_BASE'"
              size="small"
              link
              type="warning"
              @click="syncElectricDatasetToBatch(row)"
            >
              同步至表计批次
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:raw:remove')"
              size="small"
              link
              type="danger"
              @click="deleteElectricDataset(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 手工录入单日 24 点负荷数据弹窗 -->
    <ManualDayDialog ref="manualDayDialogRef" @saved="handleManualDaySaved" />
  </div>
</template>

<script setup>
import { ref, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import echarts, { createChartResizeController } from '@/utils/echarts'
import { ElMessage, ElMessageBox } from 'element-plus'
import { rawApi, datasetApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import ManualDayDialog from './components/ManualDayDialog.vue'

const projectStore = useProjectStore()
const authStore = useAuthStore()
const batches = ref([])
const electricDatasets = ref([])
const selectedBatch = ref(null)
const rawRows = ref([])
const fileList = ref([])
const uploading = ref(false)
const uploadForm = ref({ meterCode: '', meterName: '', remark: '', treatFilesAsDistinctMeters: false })
const manualDayDialogRef = ref(null)

const openManualDayDialog = () => {
  manualDayDialogRef.value?.open()
}

const handleManualDaySaved = async () => {
  await Promise.all([fetchBatches(), projectStore.fetchProjects()])
}

const pasteDialogVisible = ref(false)
const pasteForm = ref({
  fileName: `${projectStore.defaultProjectYear}-07-21_2号主变表计采样.csv`,
  meterCode: '',
  meterName: '2号主变表计',
  csvText: ''
})

const rawChartRef = ref(null)
let chartInstance = null
const chartResizer = createChartResizeController(() => chartInstance?.resize())

const handleFileChange = (file, files) => {
  fileList.value = files
}
const handleFileRemove = (file, files) => {
  fileList.value = files
}

const fetchBatches = async () => {
  const pid = projectStore.currentProjectId || 1
  selectedBatch.value = null
  rawRows.value = []
  const res = await rawApi.listBatches(pid)
  batches.value = res.data || []
  if (batches.value.length > 0) {
    selectBatch(batches.value[0])
  } else {
    renderChart([])
  }
}

const selectBatch = async (batch) => {
  selectedBatch.value = batch
  const res = await rawApi.listRawData({
    projectId: projectStore.currentProjectId || 1,
    batchId: batch.batchId
  })
  rawRows.value = res.data || []
  renderChart(rawRows.value)
}

const renderChart = (rows) => {
  nextTick(() => {
    if (!rawChartRef.value) return
    if (!chartInstance) {
      chartInstance = echarts.init(rawChartRef.value)
    }
    chartResizer.observe(rawChartRef.value)
    const xData = rows.map((r) => `${r.dataDate} ${r.timePoint}`)
    const pData = rows.map((r) => Number(r.activePower))
    const qData = rows.map((r) => Number(r.reactivePower))

    chartInstance.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: ['总有功功率(kW)', '总无功功率(kW)'] },
      grid: { left: '55px', right: '55px', top: '40px', bottom: '35px' },
      xAxis: {
        type: 'category',
        data: xData.map((s) => s.split(' ')[1] || s),
        boundaryGap: false
      },
      yAxis: [
        { type: 'value', name: '有功功率(kW)', splitLine: { lineStyle: { type: 'dashed' } } },
        { type: 'value', name: '无功功率(kW)', splitLine: { show: false } }
      ],
      series: [
        {
          name: '总有功功率(kW)',
          type: 'line',
          smooth: true,
          data: pData,
          itemStyle: { color: '#409EFF' },
          areaStyle: { color: 'rgba(64,158,255,0.15)' }
        },
        {
          name: '总无功功率(kW)',
          type: 'line',
          yAxisIndex: 1,
          smooth: true,
          data: qData,
          itemStyle: { color: '#67C23A' }
        }
      ]
    })
  })
}

const submitUpload = async () => {
  if (fileList.value.length === 0) {
    ElMessage.warning('请先拖拽或选择要上传的 24 小时负荷曲线文件！')
    return
  }
  uploading.value = true
  try {
    const formData = new FormData()
    formData.append('projectId', projectStore.currentProjectId || 1)
    fileList.value.forEach((f) => formData.append('files', f.raw))
    if (uploadForm.value.meterCode) formData.append('meterCode', uploadForm.value.meterCode)
    if (uploadForm.value.meterName) formData.append('meterName', uploadForm.value.meterName)
    if (uploadForm.value.remark) formData.append('remark', uploadForm.value.remark)
    formData.append('treatFilesAsDistinctMeters', uploadForm.value.treatFilesAsDistinctMeters ? 'true' : 'false')

    const res = await rawApi.importFiles(formData)
    ElMessage.success(res.msg || '导入并汇总成功！')
    fileList.value = []
    selectedBatch.value = null
    await fetchBatches()
    await projectStore.fetchProjects()
  } finally {
    uploading.value = false
  }
}

const openPasteDialog = () => {
  const y = projectStore.defaultProjectYear || 2026
  if (!pasteForm.value.fileName || /^\d{4}-07-21_/.test(pasteForm.value.fileName)) {
    pasteForm.value.fileName = `${y}-07-21_2号主变表计采样.csv`
  }
  pasteForm.value.csvText = `数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)
${y}-07-21,表计采样,00:00,0.2105,0.0312
${y}-07-21,表计采样,01:00,0.1984,0.0298
${y}-07-21,表计采样,02:00,0.1850,0.0285
${y}-07-21,表计采样,03:00,0.1812,0.0279
${y}-07-21,表计采样,04:00,0.1920,0.0291
${y}-07-21,表计采样,05:00,0.2055,0.0304
${y}-07-21,表计采样,06:00,0.2340,0.0341
${y}-07-21,表计采样,07:00,0.2890,0.0412
${y}-07-21,表计采样,08:00,0.3840,0.0520
${y}-07-21,表计采样,09:00,0.4520,0.0615
${y}-07-21,表计采样,10:00,0.5120,0.0680
${y}-07-21,表计采样,11:00,0.5340,0.0710
${y}-07-21,表计采样,12:00,0.4680,0.0620
${y}-07-21,表计采样,13:00,0.3950,0.0530
${y}-07-21,表计采样,14:00,0.4120,0.0550
${y}-07-21,表计采样,15:00,0.5460,0.0725
${y}-07-21,表计采样,16:00,0.5890,0.0782
${y}-07-21,表计采样,17:00,0.5620,0.0745
${y}-07-21,表计采样,18:00,0.4430,0.0590
${y}-07-21,表计采样,19:00,0.3760,0.0498
${y}-07-21,表计采样,20:00,0.3420,0.0452
${y}-07-21,表计采样,21:00,0.3150,0.0418
${y}-07-21,表计采样,22:00,0.2680,0.0365
${y}-07-21,表计采样,23:00,0.2310,0.0320`
  pasteDialogVisible.value = true
}

const submitPasteCsv = async () => {
  uploading.value = true
  try {
    const res = await rawApi.importText({
      ...pasteForm.value,
      projectId: projectStore.currentProjectId || 1
    })
    ElMessage.success(res.msg)
    pasteDialogVisible.value = false
    selectedBatch.value = null
    await fetchBatches()
    await projectStore.fetchProjects()
  } finally {
    uploading.value = false
  }
}

const loadDemoSecondMeter = async () => {
  uploading.value = true
  try {
    const pid = projectStore.currentProjectId || 1
    await rawApi.importText({
      projectId: pid,
      fileName: '2026-07-21_2号配变表计采样.csv',
      meterName: '2号配变表计',
      remark: '演示与1号表计在同一时刻(2026-07-21 00:00~23:00)相加',
      csvText: `数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)
2026-07-21,表计采样,00:00,0.2105,0.0312
2026-07-21,表计采样,01:00,0.1984,0.0298
2026-07-21,表计采样,02:00,0.1850,0.0285
2026-07-21,表计采样,03:00,0.1812,0.0279
2026-07-21,表计采样,04:00,0.1920,0.0291
2026-07-21,表计采样,05:00,0.2055,0.0304
2026-07-21,表计采样,06:00,0.2340,0.0341
2026-07-21,表计采样,07:00,0.2890,0.0412
2026-07-21,表计采样,08:00,0.3840,0.0520
2026-07-21,表计采样,09:00,0.4520,0.0615
2026-07-21,表计采样,10:00,0.5120,0.0680
2026-07-21,表计采样,11:00,0.5340,0.0710
2026-07-21,表计采样,12:00,0.4680,0.0620
2026-07-21,表计采样,13:00,0.3950,0.0530
2026-07-21,表计采样,14:00,0.4120,0.0550
2026-07-21,表计采样,15:00,0.5460,0.0725
2026-07-21,表计采样,16:00,0.5890,0.0782
2026-07-21,表计采样,17:00,0.5620,0.0745
2026-07-21,表计采样,18:00,0.4430,0.0590
2026-07-21,表计采样,19:00,0.3760,0.0498
2026-07-21,表计采样,20:00,0.3420,0.0452
2026-07-21,表计采样,21:00,0.3150,0.0418
2026-07-21,表计采样,22:00,0.2680,0.0365
2026-07-21,表计采样,23:00,0.2310,0.0320`
    })
    await rawApi.importText({
      projectId: pid,
      fileName: '2026-07-25_周末非工作日采样.csv',
      meterName: '台区总表',
      remark: '7月非工作日典型负荷样本',
      csvText: `数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)
2026-07-25,表计采样,00:00,0.4620,0.0680
2026-07-25,表计采样,01:00,0.4350,0.0640
2026-07-25,表计采样,02:00,0.3980,0.0610
2026-07-25,表计采样,03:00,0.3820,0.0590
2026-07-25,表计采样,04:00,0.3790,0.0585
2026-07-25,表计采样,05:00,0.3850,0.0600
2026-07-25,表计采样,06:00,0.4020,0.0620
2026-07-25,表计采样,07:00,0.4380,0.0660
2026-07-25,表计采样,08:00,0.4950,0.0720
2026-07-25,表计采样,09:00,0.5820,0.0790
2026-07-25,表计采样,10:00,0.6480,0.0850
2026-07-25,表计采样,11:00,0.6720,0.0880
2026-07-25,表计采样,12:00,0.6540,0.0860
2026-07-25,表计采样,13:00,0.5980,0.0810
2026-07-25,表计采样,14:00,0.5890,0.0795
2026-07-25,表计采样,15:00,0.6320,0.0840
2026-07-25,表计采样,16:00,0.6850,0.0910
2026-07-25,表计采样,17:00,0.7120,0.0940
2026-07-25,表计采样,18:00,0.7450,0.0980
2026-07-25,表计采样,19:00,0.7820,0.1030
2026-07-25,表计采样,20:00,0.7640,0.1010
2026-07-25,表计采样,21:00,0.6920,0.0920
2026-07-25,表计采样,22:00,0.5840,0.0810
2026-07-25,表计采样,23:00,0.4980,0.0720`
    })
    ElMessage.success('已向当前项目成功追加 2026-07-21 第2块电表及 2026-07-25 周末样本，并自动完成同一时刻负荷相加！')
    selectedBatch.value = null
    await fetchBatches()
    await projectStore.fetchProjects()
  } finally {
    uploading.value = false
  }
}

const handleDeleteBatch = (row) => {
  ElMessageBox.confirm(`确认删除批次 [${row.fileName}] 并重新计算当前项目总负荷吗？`, '提示', {
    type: 'warning'
  })
    .then(async () => {
      await rawApi.deleteBatch(row.batchId)
      ElMessage.success('已删除并重新汇总')
      selectedBatch.value = null
      await fetchBatches()
      await projectStore.fetchProjects()
    })
    .catch(() => {})
}

const fetchElectricDatasets = async () => {
  const pid = projectStore.currentProjectId || 1
  const res = await datasetApi.list({
    projectId: pid,
    category: 'ELECTRIC_ALL',
    includeSeries: false
  })
  electricDatasets.value = Array.isArray(res.data) ? res.data : []
}

const previewElectricDataset = async (row) => {
  if (!row?.datasetId) return
  const res = await datasetApi.getDetail(row.datasetId)
  const ds = res.data || row
  const series = Array.isArray(ds.series) ? ds.series : []
  const previewRows = Array.from({ length: Math.min(24, series.length) }, (_, idx) => {
    const val = Number(series[idx] || 0)
    return {
      dataDate: '典型日',
      sampleMode: ds.category === 'ELECTRIC_BASE' ? '电力基础(D列)' : '扩展负荷(F列)',
      timePoint: `${String(idx).padStart(2, '0')}:00`,
      activePower: val.toFixed(4),
      reactivePower: (val * 0.15).toFixed(4),
      sourceFile: ds.fileName || ds.datasetName
    }
  })
  selectedBatch.value = {
    fileName: ds.datasetName,
    dateRange: `${ds.pointCount}点 (${ds.unit})`
  }
  rawRows.value = previewRows
  renderChart(previewRows)
  ElMessage.info(`已在上方图表中预览【${ds.datasetName}】的前 24 小时有功/无功曲线`)
}

const setDefaultElectricDataset = async (row) => {
  const pid = projectStore.currentProjectId || 1
  await datasetApi.setDefault(row.datasetId, pid)
  ElMessage.success(`已将【${row.datasetName}】设为该项目默认数据集`)
  await fetchElectricDatasets()
  projectStore.fetchSharedContext()
}

const syncElectricDatasetToBatch = async (row) => {
  await datasetApi.syncToRawBatch(row.datasetId)
  ElMessage.success(`已将【${row.datasetName}】同步生成为原始电力表计采样批次并完成同一时刻累加！`)
  await Promise.all([fetchBatches(), fetchElectricDatasets(), projectStore.fetchProjects()])
}

const deleteElectricDataset = async (row) => {
  await ElMessageBox.confirm(`确认删除分类电力负荷数据集【${row.datasetName}】吗？`, '删除确认', {
    type: 'warning'
  })
  await datasetApi.delete(row.datasetId)
  ElMessage.success('已删除该分类电力负荷数据集')
  await fetchElectricDatasets()
  projectStore.fetchSharedContext()
}

watch(
  () => projectStore.currentProjectId,
  () => {
    fetchBatches()
    fetchElectricDatasets()
  }
)

onMounted(() => {
  fetchBatches()
  fetchElectricDatasets()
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
