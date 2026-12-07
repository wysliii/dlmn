<template>
  <div class="builtin-curve-page">
    <!-- 顶部操作栏 -->
    <el-card shadow="never" style="margin-bottom: 16px">
      <template #header>
        <div class="card-header">
          <div style="display: flex; align-items: center; gap: 10px; flex-wrap: wrap">
            <div class="es-banner-icon" style="width: 34px; height: 34px; border-radius: 8px">
              <el-icon :size="18"><SetUp /></el-icon>
            </div>
            <span class="header-title">
              【{{ projectStore.currentProject?.projectName || '当前项目' }}】通用基准曲线配置（含 8760 年电量等比例校准）
            </span>
          </div>
          <div style="display: flex; gap: 10px; flex-wrap: wrap">
            <el-button @click="resetAllDefaults">恢复系统默认</el-button>
            <el-button type="primary" plain :loading="previewing" @click="runPreview">
              <el-icon><TrendCharts /></el-icon> 生成 8760 预览
            </el-button>
            <el-button v-if="canEdit" type="success" :loading="saving" @click="saveConfig(false)">
              <el-icon><FolderChecked /></el-icon> 保存当前项目配置
            </el-button>
            <el-button v-if="canEdit" type="warning" :loading="saving" @click="saveConfig(true)">
              <el-icon><Sunny /></el-icon> 保存并前往光储测算
            </el-button>
          </div>
        </div>
      </template>

      <div class="calib-bar">
        <div class="calib-item">
          <span class="calib-label">当前分组：</span>
          <el-tag type="primary" effect="dark">{{ activeTabLabel }}</el-tag>
        </div>
        <div class="calib-item">
          <span class="calib-label">测算年份：</span>
          <el-input-number v-model="simYear" :min="2020" :max="2035" size="small" style="width: 110px" @change="runPreview" />
        </div>
        <div class="calib-item">
          <span class="calib-label">目标年总电量校准(kWh)：</span>
          <el-input-number
            v-model="currentCalibration.targetAnnualKwh"
            :min="0"
            :precision="2"
            :controls="false"
            placeholder="选填，如 790992.60"
            size="small"
            style="width: 160px"
            @change="runPreview"
          />
        </div>
        <div class="calib-item">
          <span class="calib-label">或直接缩放系数：</span>
          <el-input-number
            v-model="currentCalibration.scaleFactor"
            :min="0"
            :step="0.05"
            :precision="6"
            :disabled="Boolean(currentCalibration.targetAnnualKwh && currentCalibration.targetAnnualKwh > 0)"
            size="small"
            style="width: 130px"
            @change="runPreview"
          />
          <span
            v-if="currentCalibration.targetAnnualKwh && currentCalibration.targetAnnualKwh > 0"
            style="font-size: 11px; color: #d97706"
          >
            已按目标年总电量等比例校准
          </span>
        </div>
      </div>
    </el-card>

    <!-- 主体：左侧 4 分组参数编辑，右侧 8760 预览图表 -->
    <el-row :gutter="16">
      <el-col :xs="24" :lg="13">
        <el-card shadow="never">
          <el-tabs v-model="activeTab" @tab-change="runPreview">
            <!-- Tab 1: D列 日常基础负荷 -->
            <el-tab-pane label="D列 · 日常基础负荷" name="BASE_LOAD">
              <div class="tab-toolbar">
                <span>编辑 00:00~23:00 工作日与非工作日基础功率 (kW)，支持上方填入目标年总电量自动等比例缩放。</span>
                <el-button size="small" @click="resetGroupDefault('BASE_LOAD')">重置本组</el-button>
              </div>
              <el-table :data="baseRows" border stripe size="small" max-height="460">
                <el-table-column prop="timeLabel" label="时段" width="85" align="center" />
                <el-table-column label="工作日功率 (kW)">
                  <template #default="{ row }">
                    <el-input-number v-model="row.workdayKw" :min="0" :precision="2" size="small" style="width: 100%" />
                  </template>
                </el-table-column>
                <el-table-column label="非工作日功率 (kW)">
                  <template #default="{ row }">
                    <el-input-number v-model="row.nonWorkdayKw" :min="0" :precision="2" size="small" style="width: 100%" />
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>

            <!-- Tab 2: E列 热泵运行负荷 -->
            <el-tab-pane label="E列 · 热泵运行负荷" name="HEAT_PUMP_LOAD">
              <div class="tab-toolbar">
                <div style="display: flex; gap: 12px; flex-wrap: wrap; align-items: center">
                  <span>水泵基础(kW)：<el-input-number v-model="hpConfig.pumpBasePower" :min="0" :precision="1" size="small" style="width: 100px" /></span>
                  <span>单台热泵(kW)：<el-input-number v-model="hpConfig.unitPower" :min="0" :precision="1" size="small" style="width: 100px" /></span>
                </div>
                <el-button size="small" @click="resetGroupDefault('HEAT_PUMP_LOAD')">重置本组</el-button>
              </div>
              <el-table :data="hpConfig.periods" border stripe size="small" max-height="440">
                <el-table-column prop="seq" label="序号" width="55" align="center" />
                <el-table-column label="日期区间" width="115">
                  <template #default="{ row }">{{ row.startMmDd }} ~ {{ row.endMmDd }}</template>
                </el-table-column>
                <el-table-column prop="conditionName" label="工况说明" width="115" />
                <el-table-column label="工作日峰值台数" width="115" align="center">
                  <template #default="{ row }">{{ Math.max(...(row.workdayUnits || [0])) }} 台</template>
                </el-table-column>
                <el-table-column label="非工作日峰值台数" width="125" align="center">
                  <template #default="{ row }">{{ Math.max(...(row.nonWorkdayUnits || [0])) }} 台</template>
                </el-table-column>
                <el-table-column label="工作日台数缩放">
                  <template #default="{ row }">
                    <el-input-number
                      :model-value="Math.max(...(row.workdayUnits || [0]))"
                      :min="0"
                      :max="20"
                      size="small"
                      @change="(val) => scaleHpPeriodUnits(row, val)"
                    />
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>

            <!-- Tab 3: AE列 光伏基准出力 -->
            <el-tab-pane label="AE列 · 光伏基准出力" name="PV_BASELINE">
              <div class="tab-toolbar">
                <span>基准装机默认 187 kWp，可调辐照曲线参数或填入目标年发电量等比例校准。</span>
                <el-button size="small" @click="resetGroupDefault('PV_BASELINE')">重置本组</el-button>
              </div>
              <el-form :model="pvParams" label-width="135px" size="default" style="margin-top: 12px">
                <el-row :gutter="16">
                  <el-col :xs="24" :sm="12">
                    <el-form-item label="基准装机(kWp)">
                      <el-input-number
                        v-model="pvBaseCapRef"
                        :min="1"
                        :precision="2"
                        style="width: 100%"
                        @change="runPreview"
                      />
                    </el-form-item>
                  </el-col>
                  <el-col :xs="24" :sm="12">
                    <el-form-item label="峰值出力系数">
                      <el-input-number v-model="pvParams.pvPeakRatio" :min="0.1" :max="1.2" :step="0.02" :precision="2" style="width: 100%" />
                    </el-form-item>
                  </el-col>
                  <el-col :xs="24" :sm="12">
                    <el-form-item label="季节基准系数">
                      <el-input-number v-model="pvParams.pvSeasonBase" :min="0.2" :max="1.2" :step="0.02" :precision="2" style="width: 100%" />
                    </el-form-item>
                  </el-col>
                  <el-col :xs="24" :sm="12">
                    <el-form-item label="季节波动幅度">
                      <el-input-number v-model="pvParams.pvSeasonAmp" :min="0" :max="0.5" :step="0.02" :precision="2" style="width: 100%" />
                    </el-form-item>
                  </el-col>
                  <el-col :xs="24" :sm="12">
                    <el-form-item label="平均气象系数">
                      <el-input-number v-model="pvParams.pvWeatherBase" :min="0.2" :max="1.2" :step="0.02" :precision="2" style="width: 100%" />
                    </el-form-item>
                  </el-col>
                  <el-col :xs="24" :sm="12">
                    <el-form-item label="天气波动幅度">
                      <el-input-number v-model="pvParams.pvWeatherAmp" :min="0" :max="0.5" :step="0.02" :precision="2" style="width: 100%" />
                    </el-form-item>
                  </el-col>
                  <el-col :xs="24" :sm="12">
                    <el-form-item label="日内钟形指数">
                      <el-input-number v-model="pvParams.pvBellExp" :min="0.5" :max="3.0" :step="0.05" :precision="2" style="width: 100%" />
                    </el-form-item>
                  </el-col>
                  <el-col :xs="24" :sm="12">
                    <el-form-item label="日出 / 日落时刻">
                      <div style="display: flex; gap: 6px; width: 100%">
                        <el-input-number v-model="pvParams.pvSunriseBase" :min="4" :max="9" :step="0.5" :precision="1" :controls="false" style="flex: 1" />
                        <span>/</span>
                        <el-input-number v-model="pvParams.pvSunsetBase" :min="15" :max="21" :step="0.5" :precision="1" :controls="false" style="flex: 1" />
                      </div>
                    </el-form-item>
                  </el-col>
                </el-row>
              </el-form>
            </el-tab-pane>

            <!-- Tab 4: F列 其他扩展负荷 -->
            <el-tab-pane label="F列 · 其他扩展负荷" name="OTHER_LOAD">
              <div class="tab-toolbar">
                <span>配置充电桩、空调冷站等其他扩展负荷 24h 典型曲线 (kW)。</span>
                <el-button size="small" @click="resetGroupDefault('OTHER_LOAD')">清零本组</el-button>
              </div>
              <el-table :data="otherRows" border stripe size="small" max-height="460">
                <el-table-column prop="timeLabel" label="时段" width="85" align="center" />
                <el-table-column label="工作日功率 (kW)">
                  <template #default="{ row }">
                    <el-input-number v-model="row.workdayKw" :min="0" :precision="2" size="small" style="width: 100%" />
                  </template>
                </el-table-column>
                <el-table-column label="非工作日功率 (kW)">
                  <template #default="{ row }">
                    <el-input-number v-model="row.nonWorkdayKw" :min="0" :precision="2" size="small" style="width: 100%" />
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>
          </el-tabs>
        </el-card>
      </el-col>

      <!-- 右侧：8760 预览 KPI 与图表 -->
      <el-col :xs="24" :lg="11">
        <el-card shadow="never" style="margin-bottom: 16px">
          <template #header>
            <span style="font-weight: 600">8760 小时生成与等比例校准结果</span>
          </template>
          <el-row :gutter="12">
            <el-col :xs="24" :sm="12">
              <div class="stat-box">
                <div class="stat-label">原始年总电量</div>
                <div class="stat-val">{{ fmtNum(previewData?.rawAnnualKwh) }} <small>kWh</small></div>
              </div>
            </el-col>
            <el-col :xs="24" :sm="12">
              <div class="stat-box highlight">
                <div class="stat-label">校准后年总电量</div>
                <div class="stat-val text-primary">{{ fmtNum(previewData?.calibratedAnnualKwh) }} <small>kWh</small></div>
              </div>
            </el-col>
            <el-col :xs="24" :sm="12" style="margin-top: 10px">
              <div class="stat-box">
                <div class="stat-label">生效缩放系数</div>
                <div class="stat-val">{{ Number(effectiveScaleRatio).toFixed(6) }}</div>
              </div>
            </el-col>
            <el-col :xs="24" :sm="12" style="margin-top: 10px">
              <div class="stat-box">
                <div class="stat-label">全年最高峰值功率</div>
                <div class="stat-val text-warning">{{ fmtNum(previewData?.calibratedPeakKw) }} <small>kW</small></div>
              </div>
            </el-col>
            <el-col v-if="activeTab === 'PV_BASELINE'" :xs="24" :sm="12" style="margin-top: 10px">
              <div class="stat-box highlight-orange">
                <div class="stat-label">
                  <el-icon style="vertical-align: -1px; margin-right: 2px"><Sunny /></el-icon>
                  基准原始等效时长
                </div>
                <div class="stat-val text-warning">
                  {{ Number(previewData?.rawEquivalentHours || (previewData?.rawAnnualKwh / (pvBaseCapRef || 187)) || 0).toFixed(1) }}
                  <small>h/年</small>
                </div>
              </div>
            </el-col>
            <el-col v-if="activeTab === 'PV_BASELINE'" :xs="24" :sm="12" style="margin-top: 10px">
              <div class="stat-box highlight-orange">
                <div class="stat-label">
                  <el-icon style="vertical-align: -1px; margin-right: 2px"><Sunny /></el-icon>
                  校准后等效时长
                </div>
                <div class="stat-val text-success">
                  {{ Number(previewData?.calibratedEquivalentHours || (previewData?.calibratedAnnualKwh / (pvBaseCapRef || 187)) || 0).toFixed(1) }}
                  <small>h/年</small>
                </div>
              </div>
            </el-col>
          </el-row>
          <div v-if="activeTab === 'PV_BASELINE'" class="pv-ref-tip">
            <span class="es-sec-title" style="font-weight: 400; color: inherit"><el-icon style="color: var(--es-warning)"><InfoFilled /></el-icon><span><b>等效利用小时数校验参考：</b>我国中东部地区通常为 <b>1000 ~ 1300 h/年</b>，内蒙古/西北高辐照地区约 <b>1300 ~ 1750 h/年</b>。通过等效时长可快速确认 8760 曲线数据的准确度与合理性。</span></span>
          </div>
        </el-card>

        <el-card shadow="never" style="margin-bottom: 16px">
          <template #header><span style="font-weight: 600">典型日 24 小时平均曲线 (kW)</span></template>
          <div ref="dayChartRef" style="height: 220px; width: 100%"></div>
        </el-card>

        <el-card shadow="never">
          <template #header><span style="font-weight: 600">1~12 月电量分布 (kWh)</span></template>
          <div ref="monthChartRef" style="height: 220px; width: 100%"></div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onUnmounted, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import echarts, { canInitChart, createChartResizeController } from '@/utils/echarts'
import { ElMessage } from 'element-plus'
import { SetUp, TrendCharts, FolderChecked, Sunny } from '@element-plus/icons-vue'
import { pvStorageApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'

const router = useRouter()
const projectStore = useProjectStore()
const authStore = useAuthStore()
const canEdit = computed(() => authStore.hasPermi('loadsim:pvstorage:exec'))

const activeTab = ref('BASE_LOAD')
const simYear = ref(2026)
const pvBaseCapRef = ref(187.0)
const previewing = ref(false)
const saving = ref(false)
const previewData = ref(null)

const DEFAULT_BASE_WD = [58, 55, 53, 52, 54, 58, 68, 82, 112, 128, 134, 130, 118, 122, 132, 135, 128, 112, 92, 80, 74, 68, 63, 60]
const DEFAULT_BASE_NWD = [55, 53, 52, 50, 50, 52, 56, 60, 66, 70, 72, 70, 68, 68, 70, 70, 68, 65, 62, 60, 58, 57, 56, 55]

const make24Rows = (wd, nwd) =>
  Array.from({ length: 24 }, (_, h) => ({
    hour: h,
    timeLabel: `${String(h).padStart(2, '0')}:00`,
    workdayKw: Number(wd?.[h] ?? 0),
    nonWorkdayKw: Number(nwd?.[h] ?? 0)
  }))

const baseRows = ref(make24Rows(DEFAULT_BASE_WD, DEFAULT_BASE_NWD))
const otherRows = ref(make24Rows(new Array(24).fill(0), new Array(24).fill(0)))

const hpConfig = reactive({
  pumpBasePower: 54.0,
  unitPower: 50.0,
  periods: []
})

const defaultPvParams = {
  pvPeakRatio: 0.72,
  pvSeasonBase: 0.78,
  pvSeasonAmp: 0.17,
  pvWeatherBase: 0.82,
  pvWeatherAmp: 0.14,
  pvBellExp: 1.35,
  pvSunriseBase: 6.5,
  pvSunsetBase: 18.0
}
const pvParams = reactive({ ...defaultPvParams })

const calibrations = reactive({
  BASE_LOAD: { targetAnnualKwh: null, scaleFactor: 1.0 },
  HEAT_PUMP_LOAD: { targetAnnualKwh: null, scaleFactor: 1.0 },
  PV_BASELINE: { targetAnnualKwh: null, scaleFactor: 1.0 },
  OTHER_LOAD: { targetAnnualKwh: null, scaleFactor: 1.0 }
})

const currentCalibration = computed(() => calibrations[activeTab.value])

const activeTabLabel = computed(() => {
  const map = {
    BASE_LOAD: 'D列 · 日常基础负荷',
    HEAT_PUMP_LOAD: 'E列 · 热泵运行负荷',
    PV_BASELINE: 'AE列 · 光伏基准出力',
    OTHER_LOAD: 'F列 · 其他扩展负荷'
  }
  return map[activeTab.value] || 'D列 · 日常基础负荷'
})

const effectiveScaleRatio = computed(() => {
  const hasTarget = Number(currentCalibration.value.targetAnnualKwh || 0) > 0
  if (hasTarget) {
    return Number(previewData.value?.calibrationRatio || 1.0)
  }
  const userScale = Number(currentCalibration.value.scaleFactor ?? 1.0)
  const calibRatio = Number(previewData.value?.calibrationRatio || 1.0)
  return userScale * calibRatio
})

const dayChartRef = ref(null)
const monthChartRef = ref(null)
let dayChart = null
let monthChart = null

const scaleHpPeriodUnits = (row, newMax) => {
  const arr = row.workdayUnits || []
  const oldMax = Math.max(...arr, 0)
  if (oldMax === 0) {
    row.workdayUnits = arr.map((_, h) => (h >= 8 && h < 17 ? Number(newMax) : 0))
  } else {
    row.workdayUnits = arr.map((u) => Math.round((u / oldMax) * Number(newMax)))
  }
}

const resolveSourceScale = (cat) => {
  const cal = calibrations[cat]
  if (cal?.targetAnnualKwh && Number(cal.targetAnnualKwh) > 0) {
    return 1.0
  }
  return cal?.scaleFactor != null ? Number(cal.scaleFactor) : 1.0
}

const resolveSourceTarget = (cat, includeTarget) => {
  if (!includeTarget) return null
  const val = Number(calibrations[cat]?.targetAnnualKwh || 0)
  return val > 0 ? val : null
}

const buildPreviewPayload = (includeTarget = false) => {
  const pid = projectStore.currentProjectId || 1
  return {
    projectId: pid,
    simYear: simYear.value,
    pvBaseCapRef: pvBaseCapRef.value,
    baseLoadSource: {
      sourceMode: 'BUILTIN_STRATEGY',
      scaleFactor: resolveSourceScale('BASE_LOAD'),
      targetAnnualEnergyKwh: resolveSourceTarget('BASE_LOAD', includeTarget),
      builtinParams: {
        workdayProfile24h: baseRows.value.map((r) => Number(r.workdayKw || 0)),
        nonWorkdayProfile24h: baseRows.value.map((r) => Number(r.nonWorkdayKw || 0))
      }
    },
    heatPumpSource: {
      sourceMode: 'BUILTIN_STRATEGY',
      scaleFactor: resolveSourceScale('HEAT_PUMP_LOAD'),
      targetAnnualEnergyKwh: resolveSourceTarget('HEAT_PUMP_LOAD', includeTarget)
    },
    pvBaselineSource: {
      sourceMode: 'BUILTIN_STRATEGY',
      scaleFactor: resolveSourceScale('PV_BASELINE'),
      targetAnnualEnergyKwh: resolveSourceTarget('PV_BASELINE', includeTarget),
      builtinParams: { ...pvParams }
    },
    otherLoadSources: [
      {
        providerCode: 'BUILTIN_OTHER',
        name: '内置扩展负荷',
        sourceMode: 'BUILTIN_STRATEGY',
        enabled: true,
        scaleFactor: resolveSourceScale('OTHER_LOAD'),
        targetAnnualEnergyKwh: resolveSourceTarget('OTHER_LOAD', includeTarget),
        builtinParams: {
          workdayProfile24h: otherRows.value.map((r) => Number(r.workdayKw || 0)),
          nonWorkdayProfile24h: otherRows.value.map((r) => Number(r.nonWorkdayKw || 0))
        }
      }
    ],
    heatPumpConfig: hpConfig.periods.length ? hpConfig : null
  }
}

const runPreview = async () => {
  previewing.value = true
  try {
    const targetKwh = currentCalibration.value.targetAnnualKwh
    const res = await pvStorageApi.previewBuiltinCurve(
      activeTab.value,
      targetKwh && targetKwh > 0 ? targetKwh : null,
      buildPreviewPayload(false)
    )
    previewData.value = res.data
    await nextTick()
    renderCharts()
  } finally {
    previewing.value = false
  }
}

const saveConfig = async (jumpToCalc = false) => {
  const pid = projectStore.currentProjectId || 1
  saving.value = true
  try {
    const payload = buildPreviewPayload(true)
    const savedAt = Date.now()
    await pvStorageApi.saveBuiltinCurves({
      projectId: pid,
      config: {
        ...payload,
        savedAt,
        calibrations: JSON.parse(JSON.stringify(calibrations))
      }
    })
    await projectStore.fetchSharedContext(pid)
    ElMessage.success('内置曲线参数与等比例校准配置已保存，并已同步至当前项目测算上下文！')
    if (jumpToCalc === true) {
      router.push('/loadsim/pv-storage')
    }
  } finally {
    saving.value = false
  }
}

const resetGroupDefault = async (cat, skipPreview = false) => {
  const res = await pvStorageApi.getDefaultConfig()
  if (cat === 'BASE_LOAD') {
    const def = res.data?.baseLoadBuiltinDefault
    baseRows.value = make24Rows(def?.workdayProfile24h || DEFAULT_BASE_WD, def?.nonWorkdayProfile24h || DEFAULT_BASE_NWD)
  } else if (cat === 'HEAT_PUMP_LOAD') {
    if (res.data?.heatPumpConfig) Object.assign(hpConfig, res.data.heatPumpConfig)
  } else if (cat === 'PV_BASELINE') {
    pvBaseCapRef.value = 187.0
    Object.assign(pvParams, res.data?.pvBuiltinDefault || defaultPvParams)
  } else if (cat === 'OTHER_LOAD') {
    otherRows.value = make24Rows(new Array(24).fill(0), new Array(24).fill(0))
  }
  calibrations[cat].targetAnnualKwh = null
  calibrations[cat].scaleFactor = 1.0
  if (!skipPreview) {
    await runPreview()
  }
}

const resetAllDefaults = async () => {
  for (const cat of ['BASE_LOAD', 'HEAT_PUMP_LOAD', 'PV_BASELINE', 'OTHER_LOAD']) {
    await resetGroupDefault(cat, true)
  }
  await runPreview()
  ElMessage.success('已恢复全部 4 个分组的默认内置曲线参数')
}

const resetLocalStates = () => {
  simYear.value = projectStore.defaultProjectYear || 2026
  pvBaseCapRef.value = 187.0
  baseRows.value = make24Rows(DEFAULT_BASE_WD, DEFAULT_BASE_NWD)
  otherRows.value = make24Rows(new Array(24).fill(0), new Array(24).fill(0))
  Object.assign(pvParams, defaultPvParams)
  hpConfig.pumpBasePower = 54.0
  hpConfig.unitPower = 50.0
  hpConfig.periods = []
  for (const cat of ['BASE_LOAD', 'HEAT_PUMP_LOAD', 'PV_BASELINE', 'OTHER_LOAD']) {
    calibrations[cat].targetAnnualKwh = null
    calibrations[cat].scaleFactor = 1.0
  }
}

const loadProjectBuiltinCurves = async (pid) => {
  resetLocalStates()
  const [defRes, savedRes] = await Promise.all([
    pvStorageApi.getDefaultConfig(),
    pvStorageApi.getBuiltinCurves(pid)
  ])
  if (defRes.data?.heatPumpConfig) Object.assign(hpConfig, defRes.data.heatPumpConfig)
  if (defRes.data?.pvBuiltinDefault) Object.assign(pvParams, defRes.data.pvBuiltinDefault)
  if (defRes.data?.baseLoadBuiltinDefault) {
    baseRows.value = make24Rows(
      defRes.data.baseLoadBuiltinDefault.workdayProfile24h || DEFAULT_BASE_WD,
      defRes.data.baseLoadBuiltinDefault.nonWorkdayProfile24h || DEFAULT_BASE_NWD
    )
  }
  const savedCfg = savedRes.data?.config
  if (savedCfg) {
    if (savedCfg.simYear) simYear.value = savedCfg.simYear
    if (savedCfg.pvBaseCapRef) pvBaseCapRef.value = savedCfg.pvBaseCapRef
    if (savedCfg.baseLoadSource?.builtinParams) {
      baseRows.value = make24Rows(
        savedCfg.baseLoadSource.builtinParams.workdayProfile24h || DEFAULT_BASE_WD,
        savedCfg.baseLoadSource.builtinParams.nonWorkdayProfile24h || DEFAULT_BASE_NWD
      )
    }
    if (savedCfg.heatPumpConfig) Object.assign(hpConfig, savedCfg.heatPumpConfig)
    if (savedCfg.pvBaselineSource?.builtinParams) Object.assign(pvParams, savedCfg.pvBaselineSource.builtinParams)
    if (savedCfg.otherLoadSources?.[0]?.builtinParams) {
      otherRows.value = make24Rows(
        savedCfg.otherLoadSources[0].builtinParams.workdayProfile24h || new Array(24).fill(0),
        savedCfg.otherLoadSources[0].builtinParams.nonWorkdayProfile24h || new Array(24).fill(0)
      )
    }
    const srcMap = {
      BASE_LOAD: savedCfg.baseLoadSource,
      HEAT_PUMP_LOAD: savedCfg.heatPumpSource,
      PV_BASELINE: savedCfg.pvBaselineSource,
      OTHER_LOAD: savedCfg.otherLoadSources?.[0]
    }
    for (const cat of ['BASE_LOAD', 'HEAT_PUMP_LOAD', 'PV_BASELINE', 'OTHER_LOAD']) {
      const cal = savedCfg.calibrations?.[cat]
      const src = srcMap[cat]
      calibrations[cat].targetAnnualKwh =
        cal?.targetAnnualKwh > 0
          ? Number(cal.targetAnnualKwh)
          : src?.targetAnnualEnergyKwh > 0
          ? Number(src.targetAnnualEnergyKwh)
          : null
      calibrations[cat].scaleFactor =
        cal?.scaleFactor != null
          ? Number(cal.scaleFactor)
          : src?.scaleFactor != null
          ? Number(src.scaleFactor)
          : 1.0
    }
  }
  await runPreview()
}

const renderCharts = () => {
  if (!previewData.value) return
  if (dayChartRef.value) {
    chartResizer.observe(dayChartRef.value)
    if (canInitChart(dayChartRef.value)) {
      if (!dayChart) dayChart = echarts.init(dayChartRef.value)
      const d = previewData.value.typical24h || []
      dayChart.setOption({
        tooltip: { trigger: 'axis' },
        grid: { left: 50, right: 20, top: 20, bottom: 28 },
        xAxis: { type: 'category', data: d.map((_, i) => `${String(i).padStart(2, '0')}:00`) },
        yAxis: { type: 'value', name: 'kW' },
        series: [{ type: 'line', smooth: true, areaStyle: { opacity: 0.2 }, data: d.map((v) => Number(v).toFixed(2)), itemStyle: { color: '#409EFF' } }]
      }, true)
    }
  }
  if (monthChartRef.value) {
    chartResizer.observe(monthChartRef.value)
    if (canInitChart(monthChartRef.value)) {
      if (!monthChart) monthChart = echarts.init(monthChartRef.value)
      const m = previewData.value.monthlyKwh || []
      monthChart.setOption({
        tooltip: { trigger: 'axis' },
        grid: { left: 60, right: 20, top: 20, bottom: 28 },
        xAxis: { type: 'category', data: m.map((_, i) => `${i + 1}月`) },
        yAxis: { type: 'value', name: 'kWh' },
        series: [{ type: 'bar', data: m.map((v) => Number(v).toFixed(0)), itemStyle: { color: '#67C23A' } }]
      }, true)
    }
  }
}

const fmtNum = (v) => (v != null && !isNaN(v) ? Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) : '0.00')

const handleResize = () => {
  if (previewData.value && ((dayChartRef.value && !dayChart && canInitChart(dayChartRef.value)) || (monthChartRef.value && !monthChart && canInitChart(monthChartRef.value)))) {
    renderCharts()
  }
  dayChart?.resize()
  monthChart?.resize()
}
const chartResizer = createChartResizeController(handleResize)

watch(
  () => projectStore.currentProjectId,
  (pid) => {
    if (pid) loadProjectBuiltinCurves(pid)
  }
)

onMounted(async () => {
  await loadProjectBuiltinCurves(projectStore.currentProjectId || 1)
})

onUnmounted(() => {
  chartResizer.dispose()
  dayChart?.dispose()
  monthChart?.dispose()
})
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.header-title {
  font-size: 16px;
  font-weight: 700;
  color: #303133;
}
.calib-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px 20px;
}
.calib-item {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  flex-shrink: 0;
}
.calib-label {
  color: #606266;
  white-space: nowrap;
}
.tab-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
  font-size: 13px;
  color: #606266;
  gap: 10px;
  flex-wrap: wrap;
}
.stat-box {
  background: #f8fafc;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 12px;
}
.stat-box.highlight {
  background: var(--es-primary-soft);
  border-color: var(--es-primary-soft-border);
}
.stat-box.highlight-orange {
  background: #fdf6ec;
  border-color: #faecd8;
}
.stat-label {
  font-size: 12px;
  color: var(--es-text-secondary);
  margin-bottom: 4px;
}
.stat-val {
  font-size: 18px;
  font-weight: 700;
  color: var(--es-text-primary);
}
.text-primary { color: var(--es-primary); }
.text-warning { color: var(--es-warning-deep); }
.text-success { color: var(--es-success-deep); }
.pv-ref-tip {
  margin-top: 12px;
  background: #fdf6ec;
  border: 1px solid #faecd8;
  border-radius: 4px;
  padding: 8px 12px;
  font-size: 12px;
  line-height: 1.6;
  color: #b45309;
}
</style>
