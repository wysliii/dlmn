<template>
  <div class="sl-dashboard-page" v-loading="loading">
    <!-- 顶部切换与导出 -->
    <el-card shadow="never" class="box-card">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon"><el-icon :size="20"><DataBoard /></el-icon></div>
          <div>
            <h3 class="es-banner-title">
              路灯普查统计、真实功率与故障驾驶舱
              <el-tag v-if="dash.isGroupNode" type="warning" size="small" effect="plain" style="margin-left: 6px">
                分组汇总 ({{ dash.leafProjectCount }} 个子项目)
              </el-tag>
            </h3>
            <p class="es-banner-desc">
              自动剔除太阳能灯并折算高压钠灯/金卤灯镇流器损耗；自动剔除白天未测点核算实测故障率；输出箱杆/路段偏差预警与二期改造 BOM 初判。
            </p>
          </div>
        </div>
        <div style="display: flex; gap: 8px; flex-wrap: wrap; align-items: center">
          <el-tree-select
            v-model="selectedNodeId"
            :data="projectStore.projectTree"
            node-key="projectId"
            :props="{ label: 'projectName', children: 'children', value: 'projectId' }"
            check-strictly
            default-expand-all
            filterable
            placeholder="选择单项目或父级分组汇总"
            size="small"
            style="width: 240px"
            @change="handleNodeSelectChange"
          />
          <el-button
            v-if="authStore.canNavigate('/streetlight/survey-manage', 'loadsim:streetlight:view')"
            size="small"
            type="primary"
            plain
            @click="$router.push('/streetlight/survey-manage')"
          >
            <el-icon><MapLocation /></el-icon> 返回地图纠偏台账
          </el-button>
          <el-button
            v-if="authStore.hasPermi('loadsim:streetlight:export')"
            size="small"
            type="success"
            :loading="exporting"
            @click="handleExportExcel"
          >
            <el-icon><Download /></el-icon> 导出 5-Sheet 台账
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 核心 KPI 指标卡 -->
    <div class="sl-kpi-grid">
      <div class="kpi-card">
        <div class="kpi-lbl">配电控制柜</div>
        <div class="kpi-val text-blue">{{ dash.kpi.cabinetCount }} <small>台</small></div>
        <div class="kpi-sub">已登记路段 {{ dash.kpi.roadCount }} 条</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-lbl">普查折算总杆数</div>
        <div class="kpi-val text-slate">{{ dash.kpi.totalPoleCount }} <small>杆</small></div>
        <div class="kpi-sub">逐杆 {{ dash.kpi.singleModePoleCount }} · 抽样 {{ dash.kpi.sampleModePoleCount }}</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-lbl">普查总灯头数</div>
        <div class="kpi-val text-slate">{{ dash.kpi.totalHeadCount }} <small>盏</small></div>
        <div class="kpi-sub">太阳能独立 {{ dash.kpi.solarPoleCount }} 杆</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-lbl">市电折算真实功率</div>
        <div class="kpi-val text-amber">{{ dash.kpi.gridRealPowerKw }} <small>kW</small></div>
        <div class="kpi-sub">光源标称 {{ dash.kpi.gridNominalPowerKw }} kW</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-lbl">实测故障率</div>
        <div class="kpi-val text-red">{{ dash.kpi.faultRatePct }}<small>%</small></div>
        <div class="kpi-sub">实测 {{ dash.kpi.faultPoleCount }}/{{ dash.kpi.testedPoleCount }} · 隐患 {{ dash.kpi.issuePoleCount }}</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-lbl">现场留底照片</div>
        <div class="kpi-val text-teal">{{ dash.kpi.photoCount }} <small>张</small></div>
        <div class="kpi-sub">待纠偏 {{ dash.quality.needMapFixCount }} · 未绑箱 {{ dash.quality.unboundCabinetPoleCount }}</div>
      </div>
    </div>

    <!-- 可视化分析图表 -->
    <div class="sl-two-col-grid">
      <el-card shadow="never" class="box-card">
        <template #header><span class="es-sec-title">光源构成与市电折算真实功率（kW）</span></template>
        <div v-show="dash.byLampType.length > 0" ref="lampChartRef" class="chart-box"></div>
        <el-empty v-if="dash.byLampType.length === 0" :image-size="68" description="当前项目暂无光源构成统计数据" />
      </el-card>
      <el-card shadow="never" class="box-card">
        <template #header><span class="es-sec-title">各片区普查杆数与实测故障分布</span></template>
        <div v-show="dash.byDistrict.length > 0" ref="districtChartRef" class="chart-box"></div>
        <el-empty v-if="dash.byDistrict.length === 0" :image-size="68" description="当前项目暂无片区普查数据" />
      </el-card>
    </div>

    <!-- 对账预警 + 二期改造 BOM 初判 -->
    <div class="sl-two-col-grid">
      <el-card shadow="never" class="box-card">
        <template #header>
          <div style="display: flex; justify-content: space-between; align-items: center">
            <span class="es-sec-title">箱杆与路段偏差预警（超 ±20%）及数据质量待办</span>
            <el-tag size="small" :type="totalAlerts > 0 ? 'danger' : 'success'">
              预警 {{ totalAlerts }} 项
            </el-tag>
          </div>
        </template>
        <div class="quality-pills">
          <el-tag type="warning">盲采待纠偏：{{ dash.quality.needMapFixCount }}</el-tag>
          <el-tag type="warning">低精度(&gt;25m)：{{ dash.quality.lowAccuracyCount }}</el-tag>
          <el-tag type="info">未绑定配电箱：{{ dash.quality.unboundCabinetPoleCount }}</el-tag>
          <el-tag type="info">白天未测亮灯：{{ dash.quality.unknownLampStatusCount }}</el-tag>
          <el-tag type="info">待核常火供电：{{ dash.quality.unknownPowerModeCount }}</el-tag>
        </div>
        <el-table v-if="dash.cabinetAlerts.length > 0" :data="dash.cabinetAlerts" border size="small" style="margin-top: 10px">
          <el-table-column prop="tempCode" label="预警配电箱" width="105" />
          <el-table-column prop="roadName" label="位置" min-width="120" />
          <el-table-column prop="estLampCount" label="估带灯头" width="85" align="right" />
          <el-table-column prop="actualHeadCount" label="实绑灯头" width="85" align="right" />
          <el-table-column label="偏差" width="85" align="right">
            <template #default="{ row }"><span style="color: #dc2626; font-weight: 700">{{ row.diffPct }}%</span></template>
          </el-table-column>
        </el-table>
        <el-table v-if="dash.roadAlerts.length > 0" :data="dash.roadAlerts" border size="small" style="margin-top: 10px">
          <el-table-column prop="roadName" label="预警路段" min-width="130" />
          <el-table-column prop="estPoleCount" label="预估杆数" width="85" align="right" />
          <el-table-column prop="actualPoleCount" label="实采杆数" width="85" align="right" />
          <el-table-column label="偏差" width="85" align="right">
            <template #default="{ row }"><span style="color: #d97706; font-weight: 700">{{ row.diffPct }}%</span></template>
          </el-table-column>
        </el-table>
        <el-empty v-if="totalAlerts === 0" :image-size="60" description="当前配电箱与路段数量对账均在 ±20% 合理区间内" />
      </el-card>

      <el-card shadow="never" class="box-card">
        <template #header><span class="es-sec-title">二期改造硬件选型（BOM）与特种施工初判参考</span></template>
        <div class="bom-grid">
          <div class="bom-item"><span>高压钠灯/金卤灯（拟换LED）</span><strong>{{ dash.bom.hpsMhPoles }} 杆</strong></div>
          <div class="bom-item"><span>旧LED可调光 / 不可调光</span><strong>{{ dash.bom.ledDimmablePoles }} / {{ dash.bom.ledNonDimmablePoles }} 杆</strong></div>
          <div class="bom-item"><span>仅夜间通电 / 24h常火</span><strong>{{ dash.bom.nightOnlyPoles }} / {{ dash.bom.alwaysOnPoles }} 杆</strong></div>
          <div class="bom-item"><span>大小臂双功率(评估一拖二)</span><strong>{{ dash.bom.dualAsymmetricPoles }} 杆</strong></div>
          <div class="bom-item"><span>铁杆无标准口(评估外引天线/PLC)</span><strong>{{ dash.bom.noSocketSteelPoles }} 杆</strong></div>
          <div class="bom-item"><span>无检修门/水泥杆(需抱杆防水盒)</span><strong>{{ dash.bom.noDoorOrSealedPoles }} 杆</strong></div>
          <div class="bom-item"><span>配电箱需配开口CT(&gt;80A)</span><strong>{{ dash.bom.needCtCabinets }} 台</strong></div>
          <div class="bom-item"><span>配电箱弱信号(需箱外天线)</span><strong>{{ dash.bom.needExtAntennaCabinets }} 台</strong></div>
          <div class="bom-item"><span>配电箱需外挂箱/整换</span><strong>{{ dash.bom.needExtBoxCabinets }} 台</strong></div>
          <div class="bom-item"><span>配电箱混接非路灯负载</span><strong style="color: #dc2626">{{ dash.bom.mixedLoadCabinets }} 台</strong></div>
          <div class="bom-item"><span>高杆灯(15m+特种登高车)</span><strong>{{ dash.bom.highMastPoles }} 杆</strong></div>
          <div class="bom-item"><span>高空车受阻/仅夜间施工路段</span><strong>{{ dash.bom.narrowTruckRoads }} 条</strong></div>
        </div>
      </el-card>
    </div>

    <!-- 现状故障与隐患清册 -->
    <el-card shadow="never" class="box-card">
      <template #header><span class="es-sec-title">现状故障与杆体隐患清册（共 {{ dash.faultList.length }} 条）</span></template>
      <el-table :data="dash.faultList" border stripe size="small" max-height="360">
        <el-table-column prop="district" label="片区" width="90" show-overflow-tooltip />
        <el-table-column prop="roadName" label="道路名称" min-width="120" show-overflow-tooltip />
        <el-table-column prop="poleNo" label="杆号" width="84" />
        <el-table-column prop="cabinetTempCode" label="所属配电箱" width="96" />
        <el-table-column label="亮灯状态" width="96">
          <template #default="{ row }">
            <el-tag size="small" type="danger">{{ optionLabel(LAMP_STATUS_OPTIONS, row.lampStatus) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="杆体隐患" min-width="130">
          <template #default="{ row }">
            <el-tag v-for="iss in row.poleIssues || []" :key="iss" size="small" type="warning" style="margin-right: 4px">
              {{ optionLabel(POLE_ISSUE_OPTIONS, iss) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="WGS-84 坐标" width="160" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.longitude != null && row.latitude != null ? `${row.longitude}, ${row.latitude}` : '-' }}
          </template>
        </el-table-column>
        <el-table-column prop="surveyorName" label="普查员" width="84" show-overflow-tooltip />
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onUnmounted, nextTick } from 'vue'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { streetlightApi } from '@/api/streetlight'
import echarts, { canInitChart, createChartResizeController } from '@/utils/echarts'
import { LAMP_TYPE_OPTIONS, LAMP_STATUS_OPTIONS, POLE_ISSUE_OPTIONS, optionLabel } from '@/utils/streetlightFieldUtils'

const projectStore = useProjectStore()
const authStore = useAuthStore()

const selectedNodeId = ref(projectStore.currentProjectId || null)
const loading = ref(false)
const exporting = ref(false)
const lampChartRef = ref(null)
const districtChartRef = ref(null)
let lampChart = null
let districtChart = null

const defaultKpi = () => ({
  cabinetCount: 0,
  roadCount: 0,
  totalPoleCount: 0,
  singleModePoleCount: 0,
  sampleModePoleCount: 0,
  totalHeadCount: 0,
  gridNominalPowerKw: 0,
  gridRealPowerKw: 0,
  solarPoleCount: 0,
  solarPowerKw: 0,
  photoCount: 0,
  testedPoleCount: 0,
  faultPoleCount: 0,
  faultRatePct: 0,
  issuePoleCount: 0
})

const defaultQuality = () => ({
  needMapFixCount: 0,
  lowAccuracyCount: 0,
  unboundCabinetPoleCount: 0,
  unknownLampStatusCount: 0,
  unknownPowerModeCount: 0,
  cabinetAlertCount: 0,
  roadAlertCount: 0
})

const defaultBom = () => ({
  hpsMhPoles: 0,
  ledDimmablePoles: 0,
  ledNonDimmablePoles: 0,
  nightOnlyPoles: 0,
  alwaysOnPoles: 0,
  noSocketSteelPoles: 0,
  noDoorOrSealedPoles: 0,
  highMastPoles: 0,
  dualAsymmetricPoles: 0,
  mixedLoadCabinets: 0,
  needCtCabinets: 0,
  needExtAntennaCabinets: 0,
  needExtBoxCabinets: 0,
  narrowTruckRoads: 0
})

const dash = reactive({
  projectId: null,
  projectName: '',
  isGroupNode: false,
  leafProjectCount: 1,
  kpi: defaultKpi(),
  quality: defaultQuality(),
  bom: defaultBom(),
  byLampType: [],
  byDistrict: [],
  cabinetAlerts: [],
  roadAlerts: [],
  faultList: []
})

const totalAlerts = computed(() => (dash.cabinetAlerts?.length || 0) + (dash.roadAlerts?.length || 0))

const resizeCtrl = createChartResizeController(() => {
  lampChart?.resize()
  districtChart?.resize()
})

const renderCharts = () => {
  if (dash.byLampType.length > 0 && canInitChart(lampChartRef.value)) {
    if (!lampChart) {
      lampChart = echarts.init(lampChartRef.value)
      resizeCtrl.observe(lampChartRef.value)
    }
    const labels = (dash.byLampType || []).map((x) => optionLabel(LAMP_TYPE_OPTIONS, x.lampType))
    lampChart.setOption(
      {
        tooltip: { trigger: 'axis' },
        legend: { bottom: 2 },
        grid: { top: 34, left: 48, right: 50, bottom: 48 },
        xAxis: { type: 'category', data: labels },
        yAxis: [
          { type: 'value', name: '杆数(杆)', minInterval: 1 },
          { type: 'value', name: '功率(kW)' }
        ],
        series: [
          { name: '灯杆数', type: 'bar', barMaxWidth: 36, data: (dash.byLampType || []).map((x) => x.poleCount) },
          {
            name: '折算真实功率(kW)',
            type: 'bar',
            barMaxWidth: 36,
            yAxisIndex: 1,
            data: (dash.byLampType || []).map((x) => x.realPowerKw)
          }
        ]
      },
      true
    )
    lampChart.resize()
  }

  if (dash.byDistrict.length > 0 && canInitChart(districtChartRef.value)) {
    if (!districtChart) {
      districtChart = echarts.init(districtChartRef.value)
      resizeCtrl.observe(districtChartRef.value)
    }
    const dLabels = (dash.byDistrict || []).map((x) => x.district)
    districtChart.setOption(
      {
        tooltip: { trigger: 'axis' },
        legend: { bottom: 2 },
        grid: { top: 34, left: 48, right: 24, bottom: 48 },
        xAxis: { type: 'category', data: dLabels },
        yAxis: { type: 'value', name: '杆数', minInterval: 1 },
        series: [
          { name: '普查杆数', type: 'bar', barMaxWidth: 36, data: (dash.byDistrict || []).map((x) => x.poleCount) },
          {
            name: '实测故障杆',
            type: 'bar',
            barMaxWidth: 36,
            itemStyle: { color: '#e11d48' },
            data: (dash.byDistrict || []).map((x) => x.faultCount)
          }
        ]
      },
      true
    )
    districtChart.resize()
  }
}

const handleNodeSelectChange = (nodeId) => {
  if (nodeId) {
    const node = projectStore.projects.find((p) => p.projectId === Number(nodeId))
    if (node && node.nodeType !== 'GROUP') {
      projectStore.setCurrentProjectId(node.projectId)
    }
  }
  loadDashboard()
}

const handleExportExcel = async () => {
  if (!dash.projectId || exporting.value) return
  exporting.value = true
  try {
    await streetlightApi.exportExcel(dash.projectId)
  } finally {
    exporting.value = false
  }
}

const loadDashboard = async () => {
  loading.value = true
  try {
    const res = await streetlightApi.getDashboard(selectedNodeId.value || undefined)
    const d = res?.data || {}
    dash.projectId = d.projectId
    dash.projectName = d.projectName || ''
    dash.isGroupNode = Boolean(d.isGroupNode)
    dash.leafProjectCount = d.leafProjectCount || 1
    Object.assign(dash.kpi, defaultKpi(), d.kpi || {})
    Object.assign(dash.quality, defaultQuality(), d.quality || {})
    Object.assign(dash.bom, defaultBom(), d.bom || {})
    dash.byLampType = d.byLampType || []
    dash.byDistrict = d.byDistrict || []
    dash.cabinetAlerts = d.cabinetAlerts || []
    dash.roadAlerts = d.roadAlerts || []
    dash.faultList = d.faultList || []
    if (!selectedNodeId.value && d.projectId) {
      selectedNodeId.value = d.projectId
    }
    await nextTick()
    renderCharts()
  } finally {
    loading.value = false
  }
}

watch(
  () => projectStore.currentProjectId,
  (pid) => {
    if (pid && !dash.isGroupNode && pid !== selectedNodeId.value) {
      selectedNodeId.value = pid
      loadDashboard()
    }
  }
)

onMounted(() => {
  loadDashboard()
})

onUnmounted(() => {
  resizeCtrl.dispose()
  lampChart?.dispose()
  districtChart?.dispose()
})
</script>

<style scoped>
.sl-dashboard-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-width: 0;
}
.sl-dashboard-page :deep(.box-card) {
  margin-bottom: 0;
}
.sl-kpi-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 12px;
}
.sl-two-col-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  align-items: stretch;
}
.kpi-card {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  min-width: 0;
  background: rgba(255, 255, 255, 0.78);
  border: 1px solid rgba(255, 255, 255, 0.88);
  box-shadow: var(--es-glass-shadow, 0 8px 24px -10px rgba(15, 23, 42, 0.08));
  border-radius: 12px;
  padding: 13px 14px;
}
.kpi-lbl {
  font-size: 12px;
  color: #475569;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.kpi-val {
  margin-top: 6px;
  font-size: 22px;
  font-weight: 800;
  line-height: 1.2;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}
.kpi-val small {
  font-size: 12px;
  font-weight: 600;
}
.kpi-sub {
  margin-top: 6px;
  font-size: 11.5px;
  color: #64748b;
  line-height: 1.35;
}
.text-blue { color: #1d4ed8; }
.text-slate { color: #0f172a; }
.text-amber { color: #d97706; }
.text-red { color: #e11d48; }
.text-teal { color: #0d9488; }
.chart-box {
  height: 270px;
  width: 100%;
}
.quality-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.bom-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}
.bom-item {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 9px 11px;
  min-height: 44px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #334155;
}
.bom-item strong {
  font-size: 13px;
  color: #0f172a;
  white-space: nowrap;
  flex-shrink: 0;
}

@media (max-width: 1280px) {
  .sl-kpi-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .bom-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 1024px) {
  .sl-two-col-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .sl-kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
