<template>
  <div class="hp-strategy-page">
    <!-- 顶部横幅与操作栏 -->
    <el-card shadow="never" class="header-card">
      <div class="header-bar">
        <div>
          <h3 class="page-title">
            🔥 热泵 12 时段运行策略与全年电费测算
            <el-tag type="danger" effect="dark" size="small" style="margin-left: 8px">
              当前项目：{{ projectStore.currentProject?.projectName || '默认项目' }}
            </el-tag>
            <el-tag v-if="lastSaveTime" type="success" effect="plain" size="small" style="margin-left: 6px">
              已保存方案 ({{ lastSaveTime }})
            </el-tag>
          </h3>
          <p class="page-desc">
            独立配置热泵主机功率、水泵基础功耗及全年 12 个季节/时段的开机台数策略，结合项目工作日历与分时电价自动测算全年 365 天（8760h）热泵耗电量与电费，并与【源网荷储联合测算】双向同步。
          </p>
        </div>
        <div class="header-actions">
          <el-button size="small" plain @click="$router.push('/heatpump/data-manage')">
            📂 热泵负荷数据管理
          </el-button>
          <el-button size="small" type="warning" plain @click="$router.push('/loadsim/pv-storage')">
            ⚡ 前往源网荷储联合测算
          </el-button>
          <el-button size="small" type="primary" :loading="calculating" @click="runCalculate">
            🧮 立即测算 365 天能耗与电费
          </el-button>
          <el-button
            v-if="canEdit"
            size="small"
            type="success"
            :loading="saving"
            @click="saveStrategy"
          >
            💾 保存当前策略方案
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- KPI 汇总卡片 -->
    <el-row :gutter="14" class="kpi-row" v-if="calcResult">
      <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
        <div class="kpi-box kpi-energy">
          <div class="kpi-label">全年热泵总耗电量 (365天)</div>
          <div class="kpi-val">{{ formatNum(calcResult.totalEnergyKwh, 1) }} <small>kWh</small></div>
          <div class="kpi-sub">折合 {{ formatNum((calcResult.totalEnergyKwh || 0) / 10000, 2) }} 万kWh</div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
        <div class="kpi-box kpi-cost">
          <div class="kpi-label">全年热泵总电费支出</div>
          <div class="kpi-val">{{ formatNum(calcResult.totalCostYuan, 2) }} <small>元</small></div>
          <div class="kpi-sub">折合 {{ formatNum(calcResult.totalCostWanYuan, 4) }} 万元</div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
        <div class="kpi-box kpi-price">
          <div class="kpi-label">热泵综合平均度电成本</div>
          <div class="kpi-val">{{ avgUnitPrice }} <small>元/kWh</small></div>
          <div class="kpi-sub">电价模式：{{ tariffConfig.tariffMode === 'FIXED' ? '固定电价' : '五段分时电价 (TOU)' }}</div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
        <div class="kpi-box kpi-power">
          <div class="kpi-label">全年最大运行负荷峰值</div>
          <div class="kpi-val">{{ maxOperatingPowerKw }} <small>kW</small></div>
          <div class="kpi-sub">
            水泵 {{ hpConfig.pumpBasePower }}kW + 单机 {{ hpConfig.unitPower }}kW
          </div>
        </div>
      </el-col>
    </el-row>

    <!-- 基础参数与电价设置 -->
    <el-row :gutter="14" style="margin-top: 14px">
      <el-col :xs="24" :lg="10">
        <el-card shadow="never" class="config-card">
          <template #header>
            <div class="card-header">
              <span>⚙️ 热泵设备与电价基准参数</span>
              <el-button
                v-if="canEdit && calcResult"
                size="small"
                type="primary"
                link
                :loading="exportingDataset"
                @click="saveGeneratedCurveAsDataset"
              >
                📥 将当前策略 8760h 曲线存入热泵数据库
              </el-button>
            </div>
          </template>
          <el-form label-width="155px" size="small">
            <el-form-item label="测算年份 (绑定日历)">
              <el-input-number v-model="simYear" :min="2020" :max="2035" style="width: 160px" @change="runCalculate" />
              <el-button size="small" link type="primary" style="margin-left: 8px" @click="$router.push('/loadsim/calendar-config')">
                查看项目日历
              </el-button>
            </el-form-item>
            <el-form-item label="水泵基础固定功耗 (kW)">
              <el-input-number
                v-model="hpConfig.pumpBasePower"
                :min="0"
                :max="2000"
                :step="5"
                :precision="2"
                :disabled="!canEdit"
                style="width: 160px"
              />
              <span class="unit-hint">开机时段叠加水泵功率</span>
            </el-form-item>
            <el-form-item label="单台热泵主机功率 (kW)">
              <el-input-number
                v-model="hpConfig.unitPower"
                :min="0"
                :max="2000"
                :step="5"
                :precision="2"
                :disabled="!canEdit"
                style="width: 160px"
              />
              <span class="unit-hint">总功率 = 水泵 + 台数×单机</span>
            </el-form-item>
            <el-divider content-position="left">电价测算规则</el-divider>
            <el-form-item label="电价计费模式">
              <el-radio-group v-model="tariffConfig.tariffMode" :disabled="!canEdit" @change="runCalculate">
                <el-radio-button label="TOU">五段分时电价 (TOU)</el-radio-button>
                <el-radio-button label="FIXED">单一固定电价</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item v-if="tariffConfig.tariffMode === 'FIXED'" label="固定综合电价 (元/kWh)">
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

      <el-col :xs="24" :lg="14">
        <el-card shadow="never" class="chart-card">
          <template #header>
            <div class="card-header">
              <span>📊 12 时段热泵全年耗电量 (kWh) 与电费支出 (元) 对比图</span>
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
          <span>📅 热泵全年 12 时段开机台数策略与分时段能耗电费明细表</span>
          <div>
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
        <el-table-column prop="periodIndex" label="时段序号" width="75" align="center" />
        <el-table-column label="季节/时段名称" min-width="145">
          <template #default="{ row }">
            <el-input v-if="canEdit" v-model="row.periodName" size="small" />
            <span v-else>{{ row.periodName }}</span>
          </template>
        </el-table-column>
        <el-table-column label="起始日期 (MM-DD)" width="125" align="center">
          <template #default="{ row }">
            <el-input v-if="canEdit" v-model="row.startMonthDay" size="small" placeholder="01-01" />
            <span v-else>{{ row.startMonthDay }}</span>
          </template>
        </el-table-column>
        <el-table-column label="结束日期 (MM-DD)" width="125" align="center">
          <template #default="{ row }">
            <el-input v-if="canEdit" v-model="row.endMonthDay" size="small" placeholder="03-15" />
            <span v-else>{{ row.endMonthDay }}</span>
          </template>
        </el-table-column>
        <el-table-column label="每日运行时段 (时)" width="160" align="center">
          <template #default="{ row }">
            <div style="display: flex; align-items: center; justify-content: center; gap: 4px">
              <el-input-number
                v-model="row.startHour"
                :min="0"
                :max="23"
                size="small"
                controls-position="right"
                :disabled="!canEdit"
                style="width: 65px"
              />
              <span>~</span>
              <el-input-number
                v-model="row.endHour"
                :min="1"
                :max="24"
                size="small"
                controls-position="right"
                :disabled="!canEdit"
                style="width: 65px"
              />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="工作日开机(台)" width="130" align="center">
          <template #default="{ row }">
            <el-input-number
              v-model="row.workdayUnits"
              :min="0"
              :max="50"
              :step="1"
              size="small"
              :disabled="!canEdit"
              style="width: 105px"
            />
          </template>
        </el-table-column>
        <el-table-column label="非工作日开机(台)" width="135" align="center">
          <template #default="{ row }">
            <el-input-number
              v-model="row.nonWorkdayUnits"
              :min="0"
              :max="50"
              :step="1"
              size="small"
              :disabled="!canEdit"
              style="width: 105px"
            />
          </template>
        </el-table-column>
        <el-table-column label="工作日功率(kW)" width="115" align="right">
          <template #default="{ row }">
            <span class="power-cell">{{ formatNum(calcRowPower(row.workdayUnits), 1) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="非工作日功率(kW)" width="125" align="right">
          <template #default="{ row }">
            <span class="power-cell">{{ formatNum(calcRowPower(row.nonWorkdayUnits), 1) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="时段累计耗电(kWh)" width="140" align="right">
          <template #default="{ row }">
            <b>{{ formatNum(row.energyKwh, 1) }}</b>
          </template>
        </el-table-column>
        <el-table-column label="时段累计电费(元)" width="140" align="right">
          <template #default="{ row }">
            <b style="color: #d97706">{{ formatNum(row.costYuan, 2) }}</b>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import * as echarts from 'echarts'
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
  tariffMode: 'TOU',
  fixedPrice: 0.72,
  monthlyRules: []
})

const calcResult = ref(null)
const periodChartRef = ref(null)
let periodChart = null

const calcRowPower = (units) => {
  const u = Number(units || 0)
  if (u <= 0) return 0
  return Number(hpConfig.pumpBasePower || 0) + u * Number(hpConfig.unitPower || 0)
}

const avgUnitPrice = computed(() => {
  if (!calcResult.value || !calcResult.value.totalEnergyKwh || calcResult.value.totalEnergyKwh <= 0) {
    return '0.0000'
  }
  return (calcResult.value.totalCostYuan / calcResult.value.totalEnergyKwh).toFixed(4)
})

const maxOperatingPowerKw = computed(() => {
  let maxP = 0
  for (const p of hpConfig.periods || []) {
    maxP = Math.max(maxP, calcRowPower(p.workdayUnits), calcRowPower(p.nonWorkdayUnits))
  }
  return maxP.toFixed(1)
})

const mergedPeriodRows = computed(() => {
  const summaries = calcResult.value?.periodSummaries || []
  return (hpConfig.periods || []).map((p, idx) => {
    const matched = summaries.find(s => s.periodIndex === p.periodIndex) || summaries[idx] || {}
    return {
      ...p,
      energyKwh: matched.energyKwh ?? 0,
      costYuan: matched.costYuan ?? 0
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
    hpConfig.pumpBasePower = hp.pumpBasePower ?? 20
    hpConfig.unitPower = hp.unitPower ?? 39
    hpConfig.periods = Array.isArray(hp.periods) ? JSON.parse(JSON.stringify(hp.periods)) : []
  }
  if (tariff) {
    tariffConfig.tariffMode = tariff.tariffMode || 'TOU'
    tariffConfig.fixedPrice = tariff.fixedPrice ?? 0.72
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
    projectStore.fetchSharedContext()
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
    projectStore.fetchSharedContext()
  } finally {
    exportingDataset.value = false
  }
}

const renderPeriodChart = () => {
  if (!periodChartRef.value) return
  if (!periodChart) {
    periodChart = echarts.init(periodChartRef.value)
  }
  const rows = mergedPeriodRows.value
  const labels = rows.map(r => `时段${r.periodIndex}\n${r.periodName || ''}`)
  const energies = rows.map(r => Number((r.energyKwh || 0).toFixed(1)))
  const costs = rows.map(r => Number((r.costYuan || 0).toFixed(2)))

  periodChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['时段耗电量 (kWh)', '时段电费 (元)'], top: 4 },
    grid: { left: 60, right: 65, top: 38, bottom: 45 },
    xAxis: {
      type: 'category',
      data: labels,
      axisLabel: { interval: 0, fontSize: 11 }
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
  window.addEventListener('resize', () => periodChart && periodChart.resize())
})

onBeforeUnmount(() => {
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
.kpi-row {
  margin-top: 14px;
}
.kpi-box {
  padding: 14px 16px;
  border-radius: 10px;
  background: #fff;
  border: 1px solid #e2e8f0;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}
.kpi-energy {
  border-left: 4px solid #ef4444;
}
.kpi-cost {
  border-left: 4px solid #f59e0b;
}
.kpi-price {
  border-left: 4px solid #3b82f6;
}
.kpi-power {
  border-left: 4px solid #10b981;
}
.kpi-label {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 6px;
}
.kpi-val {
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
  font-weight: 600;
}
.unit-hint {
  margin-left: 10px;
  font-size: 12px;
  color: #64748b;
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
