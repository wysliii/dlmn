<template>
  <div class="hp-strategy-page">
    <!-- 顶部横幅与操作栏 -->
    <el-card shadow="never" class="box-card">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="18"><Odometer /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              热泵 12 时段运行策略与全年电费测算
              <el-tag type="primary" effect="plain" size="small">
                当前项目：{{ projectStore.currentProject?.projectName || '默认项目' }}
              </el-tag>
              <el-tag v-if="lastSaveTime" type="success" effect="plain" size="small">
                已保存方案 ({{ lastSaveTime }})
              </el-tag>
            </h3>
            <p class="es-banner-desc">
              独立配置热泵主机功率、水泵基础功耗及全年 12 个季节/时段的开机台数策略，结合项目工作日历与分时电价自动测算全年 365 天（8760h）热泵耗电量与电费，并与【源网荷储联合测算】双向同步。
            </p>
          </div>
        </div>
        <div class="es-banner-actions">
          <el-button
            v-if="authStore.canNavigate('/heatpump/data-manage', 'loadsim:heatpump:view')"
            size="small"
            plain
            @click="$router.push('/heatpump/data-manage')"
          >
            <el-icon><FolderOpened /></el-icon> 热泵负荷数据管理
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
          <el-button v-if="canEdit" size="small" type="primary" :loading="calculating" @click="runCalculate">
            <el-icon><Cpu /></el-icon> 立即测算 365 天能耗与电费
          </el-button>
          <el-button
            v-if="canEdit"
            size="small"
            type="success"
            :loading="saving"
            @click="saveStrategy"
          >
            <el-icon><FolderChecked /></el-icon> 保存当前策略方案
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- KPI 汇总卡片（玻璃态响应式网格） -->
    <div v-if="calcResult" class="hp-kpi-grid">
      <div class="kpi-box kpi-energy">
        <div class="kpi-label">全年热泵总耗电量 (365天)</div>
        <div class="kpi-val">{{ formatNum(calcResult.annualTotalKwh, 1) }} <small>kWh</small></div>
        <div class="kpi-sub">折合 {{ formatNum((calcResult.annualTotalKwh || 0) / 10000, 2) }} 万kWh</div>
      </div>
      <div class="kpi-box kpi-cost">
        <div class="kpi-label">全年热泵总电费支出</div>
        <div class="kpi-val">{{ formatNum(calcResult.annualTotalCostYuan, 2) }} <small>元</small></div>
        <div class="kpi-sub">折合 {{ formatNum((calcResult.annualTotalCostYuan || 0) / 10000, 4) }} 万元</div>
      </div>
      <div class="kpi-box kpi-price">
        <div class="kpi-label">热泵综合平均度电成本</div>
        <div class="kpi-val">{{ avgUnitPrice }} <small>元/kWh</small></div>
        <div class="kpi-sub">电价模式：{{ tariffConfig.pricingMode === 'FIXED' ? '固定电价' : '分时电价 (TOU)' }}</div>
      </div>
      <div class="kpi-box kpi-power">
        <div class="kpi-label">全年最大运行负荷峰值</div>
        <div class="kpi-val">{{ maxOperatingPowerKw }} <small>kW</small></div>
        <div class="kpi-sub">
          水泵 {{ hpConfig.pumpBasePower }}kW + 单机 {{ hpConfig.unitPower }}kW
        </div>
      </div>
    </div>

    <!-- 基础参数与电价设置 -->
    <el-row :gutter="14" style="margin-top: 14px">
      <el-col :xs="24" :xl="10">
        <el-card shadow="never" class="config-card" style="margin-bottom: 14px">
          <template #header>
            <div class="card-header">
              <span class="es-sec-title"><el-icon><Setting /></el-icon>热泵设备与电价基准参数</span>
              <el-button
                v-if="canEdit && calcResult"
                size="small"
                type="primary"
                link
                :loading="exportingDataset"
                @click="saveGeneratedCurveAsDataset"
              >
                <el-icon><Download /></el-icon> 将当前策略 8760h 曲线存入热泵数据库
              </el-button>
            </div>
          </template>
          <el-form label-width="155px" size="small">
            <el-form-item label="测算年份 (绑定日历)">
              <div class="hp-inline-pair">
                <el-input-number v-model="simYear" :disabled="!canEdit" :min="2020" :max="2035" style="width: 140px" @change="runCalculate" />
                <el-button
                  v-if="authStore.canNavigate('/loadsim/calendar-config', 'loadsim:calendar:list')"
                  size="small"
                  link
                  type="primary"
                  @click="$router.push('/loadsim/calendar-config')"
                >
                  查看项目日历
                </el-button>
              </div>
            </el-form-item>
            <el-form-item label="水泵基础固定功耗 (kW)">
              <div class="hp-inline-pair">
                <el-input-number
                  v-model="hpConfig.pumpBasePower"
                  :min="0"
                  :max="2000"
                  :step="5"
                  :precision="2"
                  :disabled="!canEdit"
                  style="width: 140px"
                />
                <span class="unit-hint">开机时段叠加水泵功率</span>
              </div>
            </el-form-item>
            <el-form-item label="单台热泵主机功率 (kW)">
              <div class="hp-inline-pair">
                <el-input-number
                  v-model="hpConfig.unitPower"
                  :min="0"
                  :max="2000"
                  :step="5"
                  :precision="2"
                  :disabled="!canEdit"
                  style="width: 140px"
                />
                <span class="unit-hint">总功率 = 水泵 + 台数×单机</span>
              </div>
            </el-form-item>
            <el-divider content-position="left">电价测算规则</el-divider>
            <el-form-item label="电价计费模式">
              <el-radio-group v-model="tariffConfig.pricingMode" :disabled="!canEdit" @change="runCalculate">
                <el-radio-button label="TOU">分时电价 (TOU)</el-radio-button>
                <el-radio-button label="FIXED">单一固定电价</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item v-if="tariffConfig.pricingMode === 'FIXED'" label="固定综合电价 (元/kWh)">
              <el-input-number
                v-model="tariffConfig.fixedPrice"
                :min="0"
                :max="5"
                :step="0.05"
                :precision="4"
                :disabled="!canEdit"
                style="width: 160px"
              />
            </el-form-item>
          </el-form>
        </el-card>
      </el-col>

      <el-col :xs="24" :xl="14">
        <el-card shadow="never" class="chart-card">
          <template #header>
            <div class="card-header">
              <span class="es-sec-title"><el-icon><TrendCharts /></el-icon>12 时段热泵全年耗电量 (kWh) 与电费支出 (元) 对比图</span>
              <el-tag size="small" type="info">关联项目工作日历自动区分工作日/非工作日</el-tag>
            </div>
          </template>
          <div ref="periodChartRef" class="period-chart"></div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 12 时段配置与测算结果明细表 -->
    <el-card shadow="never" style="margin-top: 14px">
      <template #header>
        <div class="card-header">
          <span class="es-sec-title"><el-icon><Calendar /></el-icon>热泵全年 12 时段开机台数策略与分时段能耗电费明细表</span>
          <div style="display: flex; gap: 8px; flex-wrap: wrap">
            <el-button v-if="canEdit" size="small" plain @click="resetDefaultStrategy">
              恢复默认 12 时段参数
            </el-button>
            <el-button size="small" type="primary" plain @click="runCalculate">
              刷新测算结果
            </el-button>
          </div>
        </div>
      </template>

      <el-table :data="mergedPeriodRows" border stripe size="small" style="width: 100%">
        <el-table-column prop="seq" label="序号" width="56" align="center" />
        <el-table-column label="季节/时段工况名称" min-width="140">
          <template #default="{ row }">
            <el-input v-if="canEdit && row.raw" v-model="row.raw.conditionName" size="small" />
            <span v-else>{{ row.conditionName || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="日期区间 (MM-DD)" min-width="195" align="center">
          <template #default="{ row }">
            <div v-if="canEdit && row.raw" class="hp-date-range-cell">
              <el-input v-model="row.raw.startMmDd" size="small" placeholder="01-01" style="width: 74px" />
              <span>~</span>
              <el-input v-model="row.raw.endMmDd" size="small" placeholder="02-28" style="width: 74px" />
            </div>
            <span v-else>{{ row.dateRange || `${row.startMmDd || ''} ~ ${row.endMmDd || ''}` }}</span>
          </template>
        </el-table-column>
        <el-table-column label="工作日峰值(台)" width="128" align="center">
          <template #default="{ row }">
            <el-input-number
              :model-value="row.workdayPeakUnits"
              :min="0"
              :max="50"
              :step="1"
              :precision="0"
              size="small"
              :disabled="!canEdit"
              style="width: 102px"
              @change="(val) => scalePeriodUnits(row.raw, 'workdayUnits', val)"
            />
          </template>
        </el-table-column>
        <el-table-column label="非工作日峰值(台)" width="132" align="center">
          <template #default="{ row }">
            <el-input-number
              :model-value="row.nonWorkdayPeakUnits"
              :min="0"
              :max="50"
              :step="1"
              :precision="0"
              size="small"
              :disabled="!canEdit"
              style="width: 102px"
              @change="(val) => scalePeriodUnits(row.raw, 'nonWorkdayUnits', val)"
            />
          </template>
        </el-table-column>
        <el-table-column label="峰值功率(kW)" width="108" align="right">
          <template #default="{ row }">
            <span class="power-cell">{{ formatNum(calcRowPower(row.workdayPeakUnits), 1) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="工作日日耗(kWh)" width="120" align="right">
          <template #default="{ row }">
            <span>{{ formatNum(row.workdayDailyKwh, 1) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="非工作日日耗(kWh)" width="128" align="right">
          <template #default="{ row }">
            <span>{{ formatNum(row.nonWorkdayDailyKwh, 1) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="daysCount" label="天数" width="62" align="center" />
        <el-table-column label="时段累计耗电(kWh)" width="132" align="right">
          <template #default="{ row }">
            <b>{{ formatNum(row.totalKwh, 1) }}</b>
          </template>
        </el-table-column>
        <el-table-column label="时段累计电费(元)" width="130" align="right">
          <template #default="{ row }">
            <b style="color: #d97706">{{ formatNum(row.totalCostYuan, 2) }}</b>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import echarts, { createChartResizeController } from '@/utils/echarts'
import { datasetApi, pvStorageApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'

const projectStore = useProjectStore()
const authStore = useAuthStore()

const canEdit = computed(() =>
  authStore.hasPermi(['loadsim:heatpump:edit', 'loadsim:pvstorage:exec'])
)

const simYear = ref(2026)
const calculating = ref(false)
const saving = ref(false)
const exportingDataset = ref(false)
const lastSaveTime = ref('')

const hpConfig = reactive({
  pumpBasePower: 20,
  unitPower: 39,
  periods: []
})

const tariffConfig = reactive({
  pricingMode: 'TOU',
  fixedPrice: 0.72,
  monthlyPrices: [],
  monthlyRules: []
})

const calcResult = ref(null)
const periodChartRef = ref(null)
let periodChart = null
const chartResizer = createChartResizeController(() => periodChart?.resize())

const peakUnitsOf = (arr) => {
  if (!Array.isArray(arr) || arr.length === 0) return 0
  let mx = 0
  for (const v of arr) {
    const n = Number(v || 0)
    if (Number.isFinite(n) && n > mx) mx = n
  }
  return mx
}

const scalePeriodUnits = (rawPeriod, field, targetPeak) => {
  if (!rawPeriod) return
  const nextVal = Math.max(0, Math.round(Number(targetPeak || 0)))
  const arr = Array.isArray(rawPeriod[field]) && rawPeriod[field].length === 24
    ? rawPeriod[field]
    : new Array(24).fill(0)
  const oldPeak = peakUnitsOf(arr)
  if (nextVal === 0) {
    rawPeriod[field] = new Array(24).fill(0)
    return
  }
  if (oldPeak <= 0) {
    rawPeriod[field] = Array.from({ length: 24 }, (_, h) => (h >= 8 && h < 18 ? nextVal : 0))
    return
  }
  const ratio = nextVal / oldPeak
  rawPeriod[field] = arr.map((u) => {
    const n = Number(u || 0)
    return n > 0 ? Math.max(1, Math.round(n * ratio)) : 0
  })
}

const calcRowPower = (units) => {
  const u = Number(units || 0)
  if (!Number.isFinite(u) || u <= 0) return 0
  return Number(hpConfig.pumpBasePower || 0) + u * Number(hpConfig.unitPower || 0)
}

const avgUnitPrice = computed(() => {
  const direct = Number(calcResult.value?.avgPriceYuanPerKwh)
  if (Number.isFinite(direct) && direct > 0) {
    return direct.toFixed(4)
  }
  const kwh = Number(calcResult.value?.annualTotalKwh || 0)
  const cost = Number(calcResult.value?.annualTotalCostYuan || 0)
  if (kwh <= 0) return '0.0000'
  return (cost / kwh).toFixed(4)
})

const maxOperatingPowerKw = computed(() => {
  let maxP = 0
  for (const p of hpConfig.periods || []) {
    const wdPeak = peakUnitsOf(p.workdayUnits)
    const nwdPeak = peakUnitsOf(p.nonWorkdayUnits)
    maxP = Math.max(maxP, calcRowPower(wdPeak), calcRowPower(nwdPeak))
  }
  return maxP.toFixed(1)
})

const mergedPeriodRows = computed(() => {
  const summaries = calcResult.value?.periodSummaries || []
  return (hpConfig.periods || []).map((p, idx) => {
    const seq = p.seq ?? idx + 1
    const matched = summaries.find((s) => s.seq === seq) || summaries[idx] || {}
    return {
      raw: p,
      seq,
      conditionName: p.conditionName ?? matched.conditionName ?? `时段${seq}`,
      startMmDd: p.startMmDd ?? '',
      endMmDd: p.endMmDd ?? '',
      dateRange: matched.dateRange || `${p.startMmDd || ''} ~ ${p.endMmDd || ''}`,
      workdayPeakUnits: peakUnitsOf(p.workdayUnits),
      nonWorkdayPeakUnits: peakUnitsOf(p.nonWorkdayUnits),
      workdayDailyKwh: Number(matched.workdayDailyKwh ?? 0),
      nonWorkdayDailyKwh: Number(matched.nonWorkdayDailyKwh ?? 0),
      daysCount: matched.daysCount ?? '-',
      totalKwh: Number(matched.totalKwh ?? 0),
      totalCostYuan: Number(matched.totalCostYuan ?? 0)
    }
  })
})

const formatNum = (val, digits = 2) => {
  const n = Number(val)
  if (!Number.isFinite(n)) return '0.00'
  return n.toLocaleString('zh-CN', { minimumFractionDigits: digits, maximumFractionDigits: digits })
}

const applyConfigPayload = (hp, tariff) => {
  if (hp) {
    hpConfig.pumpBasePower = hp.pumpBasePower ?? 54
    hpConfig.unitPower = hp.unitPower ?? 50
    hpConfig.periods = Array.isArray(hp.periods) ? JSON.parse(JSON.stringify(hp.periods)) : []
  }
  if (tariff) {
    tariffConfig.pricingMode = tariff.pricingMode || tariff.tariffMode || 'TOU'
    tariffConfig.fixedPrice = tariff.fixedPrice ?? 0.55
    if (Array.isArray(tariff.monthlyPrices)) {
      tariffConfig.monthlyPrices = JSON.parse(JSON.stringify(tariff.monthlyPrices))
    }
    if (Array.isArray(tariff.monthlyRules)) {
      tariffConfig.monthlyRules = JSON.parse(JSON.stringify(tariff.monthlyRules))
    }
  }
}

const loadProjectStrategy = async () => {
  const pid = projectStore.currentProjectId || 1
  try {
    const res = await datasetApi.getSavedHeatPumpStrategy(pid)
    const data = res.data || {}
    if (data.exists && data.config) {
      const cfg = data.config
      applyConfigPayload(cfg.hpConfig || data.defaultHeatPumpConfig, cfg.tariffConfig || data.defaultTariffConfig)
      if (cfg.simYear) simYear.value = cfg.simYear
      lastSaveTime.value = data.updateTime ? String(data.updateTime).replace('T', ' ').substring(0, 19) : '已保存'
    } else {
      applyConfigPayload(data.defaultHeatPumpConfig, data.defaultTariffConfig)
      lastSaveTime.value = ''
    }
    await runCalculate()
  } catch (e) {
    const defRes = await pvStorageApi.getDefaultConfig()
    if (defRes.data) {
      applyConfigPayload(defRes.data.hpConfig, defRes.data.tariffConfig)
      await runCalculate()
    }
  }
}

const resetDefaultStrategy = async () => {
  const defRes = await pvStorageApi.getDefaultConfig()
  if (defRes.data?.hpConfig) {
    applyConfigPayload(defRes.data.hpConfig, null)
    ElMessage.info('已恢复默认 12 时段热泵运行策略参数')
    await runCalculate()
  }
}

const runCalculate = async () => {
  calculating.value = true
  try {
    const res = await datasetApi.calculateHeatPumpStrategy({
      projectId: projectStore.currentProjectId || 1,
      simYear: simYear.value,
      hpConfig: JSON.parse(JSON.stringify(hpConfig)),
      tariffConfig: JSON.parse(JSON.stringify(tariffConfig))
    })
    calcResult.value = res.data || null
    await nextTick()
    renderPeriodChart()
  } finally {
    calculating.value = false
  }
}

const saveStrategy = async () => {
  saving.value = true
  try {
    await runCalculate()
    const pid = projectStore.currentProjectId || 1
    await datasetApi.saveHeatPumpStrategy({
      projectId: pid,
      config: {
        simYear: simYear.value,
        hpConfig: JSON.parse(JSON.stringify(hpConfig)),
        tariffConfig: JSON.parse(JSON.stringify(tariffConfig))
      },
      result: calcResult.value
    })
    lastSaveTime.value = new Date().toLocaleTimeString()
    ElMessage.success('热泵 12 时段策略与电费测算方案已保存，并已同步至光储测算中心！')
    projectStore.fetchSharedContext(pid)
  } finally {
    saving.value = false
  }
}

const saveGeneratedCurveAsDataset = async () => {
  if (!calcResult.value || !Array.isArray(calcResult.value.hourlySeries8760)) {
    ElMessage.warning('请先执行 365 天策略测算')
    return
  }
  exportingDataset.value = true
  try {
    const pid = projectStore.currentProjectId || 1
    const name = `热泵12时段策略生成曲线(${simYear.value}年)`
    await datasetApi.saveText({
      projectId: pid,
      category: 'HEAT_PUMP_LOAD',
      datasetName: name,
      fileName: 'heatpump_strategy_8760.csv',
      unit: 'kW',
      scaleFactor: 1.0,
      setAsDefault: true,
      remark: `由热泵策略模块自动生成（水泵${hpConfig.pumpBasePower}kW，单机${hpConfig.unitPower}kW）`,
      series: calcResult.value.hourlySeries8760
    })
    ElMessage.success(`已将当前策略 8760h 曲线保存至【热泵负荷数据管理】并设为默认数据集！`)
    projectStore.fetchSharedContext(pid)
  } finally {
    exportingDataset.value = false
  }
}

const renderPeriodChart = () => {
  if (!periodChartRef.value) return
  if (!periodChart) {
    periodChart = echarts.init(periodChartRef.value)
  }
  chartResizer.observe(periodChartRef.value)
  const rows = mergedPeriodRows.value
  const labels = rows.map(r => `时段${r.seq}\n${r.conditionName || r.dateRange || ''}`)
  const energies = rows.map(r => Number((r.totalKwh || 0).toFixed(1)))
  const costs = rows.map(r => Number((r.totalCostYuan || 0).toFixed(2)))

  periodChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['时段耗电量 (kWh)', '时段电费 (元)'], top: 4 },
    grid: { left: 62, right: 65, top: 38, bottom: 58 },
    xAxis: {
      type: 'category',
      data: labels,
      axisLabel: { interval: 0, fontSize: 10.5, rotate: 24 }
    },
    yAxis: [
      { type: 'value', name: '耗电量 (kWh)' },
      { type: 'value', name: '电费 (元)' }
    ],
    series: [
      {
        name: '时段耗电量 (kWh)',
        type: 'bar',
        data: energies,
        barMaxWidth: 26,
        itemStyle: { color: '#ef4444', borderRadius: [4, 4, 0, 0] }
      },
      {
        name: '时段电费 (元)',
        type: 'line',
        yAxisIndex: 1,
        data: costs,
        smooth: true,
        symbolSize: 7,
        itemStyle: { color: '#d97706' },
        lineStyle: { width: 2.5 }
      }
    ]
  })
}

watch(
  () => projectStore.currentProjectId,
  () => {
    loadProjectStrategy()
  }
)

onMounted(() => {
  loadProjectStrategy()
})

onBeforeUnmount(() => {
  chartResizer.dispose()
  if (periodChart) {
    periodChart.dispose()
    periodChart = null
  }
})
</script>

<style scoped>
.hp-strategy-page {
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
.hp-kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-top: 2px;
}
.kpi-box {
  padding: 13px 15px 13px 17px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.78);
  border: 1px solid rgba(255, 255, 255, 0.86);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.94), 0 8px 22px -10px rgba(15, 23, 42, 0.08);
}
@media (max-width: 1200px) {
  .hp-kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 640px) {
  .hp-kpi-grid {
    grid-template-columns: 1fr;
  }
}
.hp-inline-pair {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.hp-date-range-cell {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
}
.kpi-energy {
  border-left: 3px solid #dc2626;
}
.kpi-cost {
  border-left: 3px solid #d97706;
}
.kpi-price {
  border-left: 3px solid var(--es-primary, #1e40af);
}
.kpi-power {
  border-left: 3px solid #059669;
}
.kpi-label {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 6px;
}
.kpi-val {
  font-family: var(--es-font-mono, monospace);
  font-variant-numeric: tabular-nums;
  font-size: 22px;
  font-weight: 700;
  color: #0f172a;
}
.kpi-val small {
  font-size: 12px;
  font-weight: 500;
  color: #64748b;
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
  flex-wrap: wrap;
  gap: 8px;
  font-weight: 600;
}
.unit-hint {
  font-size: 12px;
  color: #64748b;
  white-space: nowrap;
}
.period-chart {
  width: 100%;
  height: 255px;
}
.power-cell {
  font-family: 'Consolas', monospace;
  color: #0f172a;
}
</style>
