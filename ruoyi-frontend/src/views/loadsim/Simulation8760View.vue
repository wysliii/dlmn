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
            <el-button
              v-if="authStore.hasPermi(['loadsim:raw:import', 'loadsim:sim:exec', 'loadsim:raw:remove'])"
              type="warning"
              plain
              @click="openManualDayDialog()"
            >
              <el-icon><EditPen /></el-icon> 手动录入单日负荷 (模拟增强)
            </el-button>
            <el-button v-if="authStore.hasPermi('loadsim:sim:exec')" type="primary" :loading="generating" @click="handleGenerate8760">
              <el-icon><Cpu /></el-icon> 生成当前项目 8760 小时负荷表
            </el-button>
            <el-button v-if="authStore.hasPermi('loadsim:sim:export')" type="success" @click="exportStandard5ColCsv">
              <el-icon><Download /></el-icon> 导出标准 5 列 CSV (数据日期,采样方式,时间,总有功,总无功)
            </el-button>
            <el-button v-if="authStore.hasPermi('loadsim:sim:export')" type="warning" plain @click="exportStandard5ColExcel">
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
          <el-tag type="info" style="margin-left: 6px">
            场景: {{ formatSceneType(projectStore.currentProject?.sceneType) }}
          </el-tag>
        </el-form-item>
        <el-form-item label="模拟年份">
          <el-input-number v-model="simForm.simYear" :min="2020" :max="2035" style="width: 115px" />
        </el-form-item>
        <el-form-item label="高级时序算法模型">
          <el-select v-model="simForm.algorithmCode" style="width: 330px">
            <el-option
              label="日均趋势分离 + 4阶傅里叶日内谐波 + 高斯距离核 + AR(1)跨日平滑 (推荐)"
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
        <el-form-item label="多表计模式">
          <el-select v-model="simForm.multiMeterMode" style="width: 215px">
            <el-option label="按日已汇聚值模拟 (主备/轮换表)" value="BY_DATE_DIRECT" />
            <el-option label="分表独立补全后累加 (并网缺测表)" value="PER_METER_INDEPENDENT" />
          </el-select>
        </el-form-item>
        <el-form-item label="电量校准(月度/基荷保留)">
          <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">
            <el-input-number
              v-model="simForm.targetAnnualEnergy"
              :min="0"
              :precision="2"
              :controls="false"
              placeholder="年总量(选填 kWh)"
              style="width: 125px"
            />
            <el-button type="primary" plain @click="openCalibrationDialog">
              <el-icon><Setting /></el-icon> 配置月度校准
            </el-button>
            <el-tag :type="hasCalibrationEnabled ? 'success' : 'info'" size="small">
              {{ calibrationBadgeText }}
            </el-tag>
          </div>
        </el-form-item>
      </el-form>

      <!-- 按日 / 按月直接模拟快捷操作栏 -->
      <div v-if="authStore.hasPermi('loadsim:sim:exec')" class="target-sim-bar">
        <div class="target-sim-group">
          <span class="target-sim-label">
            <el-icon><Calendar /></el-icon> 按指定日期模拟 (24点)：
          </span>
          <el-date-picker
            v-model="targetSimDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择模拟日期 (如 2026-08-15)"
            style="width: 175px"
          />
          <el-button type="primary" :loading="simulatingDay" @click="handleSimulateDay">
            <el-icon><Cpu /></el-icon> 按日模拟
          </el-button>
          <el-button
            v-if="authStore.hasPermi(['loadsim:raw:import', 'loadsim:sim:exec'])"
            type="warning"
            link
            @click="openManualDayDialog(targetSimDate)"
          >
            <el-icon><EditPen /></el-icon> 录入该日数据
          </el-button>
        </div>

        <el-divider direction="vertical" style="height: 28px" />

        <div class="target-sim-group">
          <span class="target-sim-label">
            <el-icon><DataLine /></el-icon> 按指定月份模拟 (整月)：
          </span>
          <el-date-picker
            v-model="targetSimMonth"
            type="month"
            value-format="YYYY-MM"
            placeholder="选择模拟月份 (如 2026-08)"
            style="width: 155px"
          />
          <el-button type="success" :loading="simulatingMonth" @click="handleSimulateMonth">
            <el-icon><TrendCharts /></el-icon> 按月模拟
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 按日 / 按月专项模拟结果直观展示面板 -->
    <el-card
      v-if="partialSimResult.rows.length > 0"
      class="box-card partial-sim-card"
      shadow="never"
      style="margin-top: 16px; margin-bottom: 16px"
    >
      <template #header>
        <div class="card-header">
          <div style="display: flex; align-items: center; gap: 10px; flex-wrap: wrap">
            <el-tag :type="partialSimResult.mode === 'DAY' ? 'primary' : 'success'" effect="dark">
              {{ partialSimResult.mode === 'DAY' ? '按日模拟结果' : '按月模拟结果' }}
            </el-tag>
            <span style="font-size: 15px; font-weight: 700">
              目标：{{ partialSimResult.targetLabel }} (共 {{ partialSimResult.rows.length }} 小时)
            </span>
            <el-tag type="info" size="small">
              累计有功电量：{{ partialSimStats.totalEnergy.toFixed(4) }} kWh
            </el-tag>
            <el-tag type="danger" size="small">
              最高峰值功率：{{ partialSimStats.peakPower.toFixed(4) }} kW
            </el-tag>
            <el-tag v-if="partialSimStats.manualHours > 0" type="warning" effect="dark" size="small">
              手动录入优先：{{ partialSimStats.manualHours }} 小时 ({{ partialSimStats.manualHours / 24 }} 天)
            </el-tag>
            <el-tag v-if="partialSimStats.originalHours > 0" type="success" size="small">
              实测原值：{{ partialSimStats.originalHours }} 小时
            </el-tag>
            <el-tag v-if="partialSimStats.simulatedHours > 0" type="primary" size="small">
              时序模型模拟：{{ partialSimStats.simulatedHours }} 小时
            </el-tag>
          </div>
          <div style="display: flex; gap: 8px; align-items: center">
            <el-button
              v-if="partialSimResult.mode === 'DAY' && authStore.hasPermi(['loadsim:raw:import', 'loadsim:sim:exec', 'loadsim:raw:remove'])"
              type="warning"
              size="small"
              plain
              @click="openManualDayDialog(partialSimResult.targetLabel)"
            >
              <el-icon><EditPen /></el-icon> 手动录入/调整该日24点数据
            </el-button>
            <el-button size="small" text @click="clearPartialSimResult">收起结果面板</el-button>
          </div>
        </div>
      </template>

      <el-row :gutter="16">
        <el-col :xs="24" :lg="11">
          <div ref="partialSimChartRef" style="width: 100%; height: 320px"></div>
        </el-col>
        <el-col :xs="24" :lg="13">
          <el-table :data="pagedPartialRows" border stripe size="small" max-height="280">
            <el-table-column prop="dataDate" label="数据日期" width="105" align="center" />
            <el-table-column prop="sampleMode" label="采样方式" width="95" align="center">
              <template #default="{ row }">
                <el-tag :type="row.sampleMode === '手工录入' ? 'warning' : 'info'" size="small">
                  {{ row.sampleMode || '表计采样' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="timePoint" label="时间" width="70" align="center" />
            <el-table-column prop="activePower" label="总有功(kW)" width="110" align="right">
              <template #default="{ row }">
                <span style="font-weight: 700; color: var(--es-primary)">{{ Number(row.activePower).toFixed(4) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="reactivePower" label="总无功(kW)" width="105" align="right">
              <template #default="{ row }">
                <span style="font-weight: 600; color: #67C23A">{{ Number(row.reactivePower).toFixed(4) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="dataSourceType" label="数据来源与优先级" width="130" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.dataSourceType === 'MANUAL'" type="warning" effect="dark" size="small">
                  手动录入优先
                </el-tag>
                <el-tag v-else-if="row.dataSourceType === 'ORIGINAL'" type="success" effect="dark" size="small">
                  实测原值填入
                </el-tag>
                <el-tag v-else-if="row.dataSourceType === 'SAME_MONTH_SIM'" type="primary" size="small">
                  同月同类型模拟
                </el-tag>
                <el-tag v-else type="info" size="small">
                  跨月季节补全
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="refDates" label="参考日期及权重说明" min-width="180" show-overflow-tooltip />
          </el-table>
          <div
            v-if="partialSimResult.rows.length > partialPageSize"
            style="margin-top: 8px; display: flex; justify-content: flex-end"
          >
            <el-pagination
              v-model:current-page="partialPageNum"
              v-model:page-size="partialPageSize"
              :page-sizes="[24, 48, 168]"
              small
              layout="total, sizes, prev, pager, next"
              :total="partialSimResult.rows.length"
            />
          </div>
        </el-col>
      </el-row>
    </el-card>

    <!-- 1.5 8760 模拟精度可信度验证卡片 (ASHRAE 14 留出交叉验证) -->
    <SimulationValidationCard
      ref="validationCardRef"
      :project-id="projectStore.currentProjectId || 1"
      :task-id="queryParams.taskId"
      :sim-form="simForm"
      :can-apply-algorithm="authStore.hasPermi('loadsim:sim:exec')"
      @apply-algorithm="handleApplyRecommendedAlgorithm"
    />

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
        <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
          <el-card shadow="never" class="kpi-card">
            <div class="kpi-label">全年总小时数 (单表总行数)</div>
            <div class="kpi-value" style="color: var(--es-primary)">{{ currentTask.totalHours }} <small>小时</small></div>
            <div class="kpi-sub">所属项目：{{ projectStore.currentProject?.projectName }}</div>
          </el-card>
        </el-col>
        <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
          <el-card shadow="never" class="kpi-card">
            <div class="kpi-label">实测填入天数 / 时序模拟天数</div>
            <div class="kpi-value" style="color: #67C23A">
              {{ currentTask.knownDaysCount }} <small>天实测</small> / {{ currentTask.simulatedDaysCount }} <small>天模拟</small>
            </div>
            <div class="kpi-sub">严格按同月 + 工作日/非工作日 + 相近日期替代</div>
          </el-card>
        </el-col>
        <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
          <el-card shadow="never" class="kpi-card">
            <div class="kpi-label">全年累计总有功用电量</div>
            <div class="kpi-value" style="color: #E6A23C">
              {{ Number(currentTask.totalActiveEnergy).toFixed(2) }} <small>kWh</small>
            </div>
            <div class="kpi-sub">
              模型：{{ currentTask.algorithmCode }} (K={{ currentTask.neighborK }})
              <el-link
                v-if="lastCalibrationSummary && lastCalibrationSummary.calibrationType && lastCalibrationSummary.calibrationType !== 'NONE'"
                type="primary"
                :underline="false"
                style="margin-left: 6px; font-size: 12px"
                @click="openCalibrationDialog"
              >
                · {{ lastCalibrationSummary.calibrationMode === 'PROPORTIONAL' ? '整体等比' : '保留基荷' }}校准(查看对比)
              </el-link>
            </div>
          </el-card>
        </el-col>
        <el-col :xs="12" :sm="12" :md="6" style="margin-bottom: 10px">
          <el-card shadow="never" class="kpi-card">
            <div class="kpi-label">全年最高峰值有功负荷</div>
            <div class="kpi-value" style="color: #F56C6C">
              {{ Number(currentTask.peakActivePower).toFixed(4) }} <small>kW</small>
            </div>
            <div class="kpi-sub">导出格式：严格标准 5 列 (数据日期,采样方式,时间,总有功,总无功)</div>
          </el-card>
        </el-col>
      </el-row>

      <!-- 3. 可视化分析图表区 -->
      <el-row :gutter="16">
        <el-col :xs="24" :lg="14">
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

        <el-col :xs="24" :lg="10">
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
              <el-select
                v-if="taskList.length > 0"
                v-model="queryParams.taskId"
                placeholder="切换历史模拟版本"
                size="small"
                style="width: 225px"
                @change="handleTaskChange"
              >
                <el-option
                  v-for="t in taskList"
                  :key="t.taskId"
                  :label="`#${t.taskId} | ${t.simYear}年 (${t.algorithmCode})`"
                  :value="t.taskId"
                />
              </el-select>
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
              <el-select v-model="queryParams.dayType" placeholder="工作日/非工作日/寒暑假" clearable size="small" style="width: 165px" @change="handleSearch">
                <el-option label="工作日 (WORKDAY)" value="WORKDAY" />
                <el-option label="非工作日 (NON_WORKDAY)" value="NON_WORKDAY" />
                <el-option label="寒暑假 (VACATION)" value="VACATION" />
              </el-select>
              <el-select v-model="queryParams.dataSourceType" placeholder="数据来源分类" clearable size="small" style="width: 165px" @change="handleSearch">
                <el-option label="实测填入 (ORIGINAL)" value="ORIGINAL" />
                <el-option label="手动录入 (MANUAL)" value="MANUAL" />
                <el-option label="同月同类型模拟 (SAME_MONTH_SIM)" value="SAME_MONTH_SIM" />
                <el-option label="跨月季节补全 (ADJACENT_MONTH_FALLBACK)" value="ADJACENT_MONTH_FALLBACK" />
              </el-select>
              <el-button type="primary" size="small" @click="handleSearch">查询</el-button>
              <el-button size="small" @click="resetSearch">重置</el-button>
            </div>
          </div>
        </template>

        <el-table :data="tableRows" border stripe size="small" v-loading="tableLoading" max-height="480">
          <!-- 前 5 列严格对应标准导出 5 列：数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW) -->
          <el-table-column prop="dataDate" label="数据日期" width="120" align="center" />
          <el-table-column prop="sampleMode" label="采样方式" width="110" align="center" />
          <el-table-column prop="timePoint" label="时间" width="90" align="center" />
          <el-table-column prop="activePower" label="总有功功率(kW)" width="145" align="right">
            <template #default="{ row }">
              <span style="font-weight: 700; color: var(--es-primary)">{{ Number(row.activePower).toFixed(4) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="reactivePower" label="总无功功率(kW)" width="145" align="right">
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
              <el-tag
                :type="row.dayType === 'WORKDAY' ? 'primary' : (row.dayType === 'VACATION' ? 'danger' : 'warning')"
                size="small"
              >
                {{ row.dayType === 'WORKDAY' ? '工作日' : (row.dayType === 'VACATION' ? '寒暑假' : '非工作日') }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="dataSourceType" label="填充来源" width="135" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.dataSourceType === 'ORIGINAL'" type="success" effect="dark" size="small">
                有数据原值填入
              </el-tag>
              <el-tag v-else-if="row.dataSourceType === 'MANUAL'" type="warning" effect="dark" size="small">
                手动录入基准日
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

    <!-- 手动录入单日 24 点负荷数据弹窗 -->
    <ManualDayDialog ref="manualDayDialogRef" @saved="handleManualDaySaved" />

    <!-- 月度电量校准与基荷保留配置弹窗 -->
    <MonthlyCalibrationDialog
      ref="calibrationDialogRef"
      :can-edit="authStore.hasPermi('loadsim:sim:exec')"
      :survey-monthly-bills="surveyMonthlyBills"
      :last-calibration-summary="lastCalibrationSummary"
      @save-config="handleSaveCalibrationConfig"
      @save-and-generate="handleSaveAndGenerateCalibration"
    />
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import { simApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import ManualDayDialog from './components/ManualDayDialog.vue'
import SimulationValidationCard from './components/SimulationValidationCard.vue'
import MonthlyCalibrationDialog from './components/MonthlyCalibrationDialog.vue'
import { formatCalibrationBadgeText, sumMonthlyTargets } from '@/utils/monthlyCalibrationUtils'

const projectStore = useProjectStore()
const authStore = useAuthStore()
const sceneNames = {
  GENERAL: '通用综合',
  OFFICE: '办公楼/政务',
  SCHOOL: '学校/寒暑假',
  HOSPITAL_24H: '医院24小时',
  NORTH_HEATING: '北方电采暖'
}
const formatSceneType = (code) => sceneNames[code] || sceneNames.GENERAL
const generating = ref(false)
const simulatingDay = ref(false)
const simulatingMonth = ref(false)
const tableLoading = ref(false)
const manualDayDialogRef = ref(null)
const validationCardRef = ref(null)
const calibrationDialogRef = ref(null)
const surveyMonthlyBills = ref([])
const lastCalibrationSummary = ref(null)

const defaultYear = computed(() => projectStore.defaultProjectYear || 2026)

// 按日 / 按月直接模拟的目标选择器绑定值
const targetSimDate = ref(`${defaultYear.value}-08-15`)
const targetSimMonth = ref(`${defaultYear.value}-08`)
const taskList = ref([])

// 按日 / 按月专项模拟结果展示状态
const partialSimResult = reactive({
  mode: 'DAY', // 'DAY' | 'MONTH'
  targetLabel: '',
  rows: []
})
const partialPageNum = ref(1)
const partialPageSize = ref(24)

const pagedPartialRows = computed(() => {
  const all = partialSimResult.rows || []
  const start = (partialPageNum.value - 1) * partialPageSize.value
  return all.slice(start, start + partialPageSize.value)
})

const partialSimStats = computed(() => {
  const rows = partialSimResult.rows || []
  let totalEnergy = 0
  let peakPower = 0
  let manualHours = 0
  let originalHours = 0
  let simulatedHours = 0
  for (const r of rows) {
    const p = Number(r.activePower) || 0
    totalEnergy += p
    if (p > peakPower) peakPower = p
    if (r.dataSourceType === 'MANUAL') {
      manualHours++
    } else if (r.dataSourceType === 'ORIGINAL') {
      originalHours++
    } else {
      simulatedHours++
    }
  }
  return { totalEnergy, peakPower, manualHours, originalHours, simulatedHours }
})

const openManualDayDialog = (defaultDate = null) => {
  const dateStr = typeof defaultDate === 'string' && defaultDate ? defaultDate : targetSimDate.value
  manualDayDialogRef.value?.open(dateStr)
}

const fetchTaskList = async () => {
  const pid = projectStore.currentProjectId || 1
  try {
    const res = await simApi.listTasks(pid)
    taskList.value = res.data || []
  } catch (_) {
    taskList.value = []
  }
}

const fetchLatestTask = async () => {
  await fetchTaskList()
  await Promise.all([fetchAnalytics(), fetchTablePage(), projectStore.fetchProjects()])
}

const handleTaskChange = async () => {
  queryParams.value.pageNum = 1
  await Promise.all([fetchAnalytics(), fetchTablePage()])
  validationCardRef.value?.runValidation()
}

const handleApplyRecommendedAlgorithm = (algCode) => {
  if (!algCode) return
  simForm.value.algorithmCode = algCode
  ElMessage.success(`已切换模拟算法为 ${algCode}，正在同步刷新验证指标...`)
  nextTick(() => {
    validationCardRef.value?.runValidation()
  })
}

const handleManualDaySaved = async () => {
  ElMessage.success('手动录入日数据已并入聚合底层数据池！正在同步刷新当前模拟结果...')
  validationCardRef.value?.runValidation()
  if (partialSimResult.rows && partialSimResult.rows.length > 0) {
    if (partialSimResult.mode === 'DAY') {
      await handleSimulateDay()
      return
    } else if (partialSimResult.mode === 'MONTH') {
      await handleSimulateMonth()
      return
    }
  }
  await fetchLatestTask()
}

const currentTask = ref(null)
const focusMonth = ref(7)

const simForm = ref({
  projectId: 1,
  simYear: projectStore.defaultProjectYear || 2026,
  algorithmCode: 'STL_FOURIER_AR',
  neighborK: 3,
  arRho: 0.55,
  noiseSigma: 0.0,
  strict8760: true,
  multiMeterMode: 'BY_DATE_DIRECT',
  targetAnnualEnergy: undefined,
  monthlyTargetEnergies: {},
  calibrationMode: 'BASELOAD_PRESERVING',
  fixedBaseloadKw: undefined
})

const calibrationBadgeText = computed(() => formatCalibrationBadgeText(simForm.value))
const hasCalibrationEnabled = computed(() => {
  const { filledCount } = sumMonthlyTargets(simForm.value.monthlyTargetEnergies)
  return filledCount > 0 || Number(simForm.value.targetAnnualEnergy) > 0
})

const fetchCalibrationConfig = async () => {
  const pid = projectStore.currentProjectId || 1
  try {
    const res = await simApi.getCalibrationConfig(pid, { silentError: true })
    const data = res.data || {}
    const cfg = data.config || {}
    simForm.value.monthlyTargetEnergies = cfg.monthlyTargetEnergies || {}
    simForm.value.targetAnnualEnergy = cfg.targetAnnualEnergy > 0 ? Number(cfg.targetAnnualEnergy) : undefined
    simForm.value.calibrationMode = cfg.calibrationMode || 'BASELOAD_PRESERVING'
    simForm.value.fixedBaseloadKw =
      cfg.fixedBaseloadKw !== null && cfg.fixedBaseloadKw !== undefined ? Number(cfg.fixedBaseloadKw) : undefined
    surveyMonthlyBills.value = data.surveyMonthlyBills || []
    lastCalibrationSummary.value = data.lastCalibrationSummary || null
  } catch (_) {
    surveyMonthlyBills.value = []
  }
}

const openCalibrationDialog = () => {
  calibrationDialogRef.value?.open(simForm.value)
}

const applyCalibrationPayloadToForm = (payload) => {
  simForm.value.monthlyTargetEnergies = payload.monthlyTargetEnergies || {}
  simForm.value.targetAnnualEnergy = payload.targetAnnualEnergy > 0 ? Number(payload.targetAnnualEnergy) : undefined
  simForm.value.calibrationMode = payload.calibrationMode || 'BASELOAD_PRESERVING'
  simForm.value.fixedBaseloadKw =
    payload.fixedBaseloadKw !== null && payload.fixedBaseloadKw !== undefined ? Number(payload.fixedBaseloadKw) : undefined
}

const handleSaveCalibrationConfig = async (payload) => {
  const pid = projectStore.currentProjectId || 1
  applyCalibrationPayloadToForm(payload)
  const res = await simApi.saveCalibrationConfig({ projectId: pid, ...payload })
  const data = res.data || {}
  if (data.lastCalibrationSummary !== undefined) {
    lastCalibrationSummary.value = data.lastCalibrationSummary
  }
  ElMessage.success('月度电量校准配置已保存！')
}

const handleSaveAndGenerateCalibration = async (payload) => {
  const pid = projectStore.currentProjectId || 1
  applyCalibrationPayloadToForm(payload)
  await simApi.saveCalibrationConfig({ projectId: pid, ...payload })
  await handleGenerate8760()
}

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
const partialSimChartRef = ref(null)
let yearChart = null
let monthHourlyChart = null
let partialSimChart = null
const handleResize = () => {
  yearChart?.resize()
  monthHourlyChart?.resize()
  partialSimChart?.resize()
}

const handleGenerate8760 = async () => {
  generating.value = true
  try {
    const pid = projectStore.currentProjectId || 1
    simForm.value.projectId = pid
    const res = await simApi.generate8760(simForm.value)
    ElMessage.success(res.msg)
    currentTask.value = res.data
    if (res.calibrationSummary !== undefined) {
      lastCalibrationSummary.value = res.calibrationSummary
    }
    queryParams.value.projectId = pid
    queryParams.value.taskId = res.data.taskId
    await fetchTaskList()
    await Promise.all([fetchAnalytics(), fetchTablePage(), projectStore.fetchProjects()])
    validationCardRef.value?.runValidation()
  } finally {
    generating.value = false
  }
}

// 触发按日模拟 (/api/loadsim/simulate/day)
const handleSimulateDay = async () => {
  if (!targetSimDate.value) {
    ElMessage.warning('请先选择要模拟的日期 (如 2026-08-15)！')
    return
  }
  simulatingDay.value = true
  try {
    const pid = projectStore.currentProjectId || 1
    const res = await simApi.simulateDay({
      projectId: pid,
      date: targetSimDate.value,
      algorithmCode: simForm.value.algorithmCode,
      neighborK: simForm.value.neighborK,
      arRho: simForm.value.arRho,
      multiMeterMode: simForm.value.multiMeterMode,
      targetAnnualEnergy: simForm.value.targetAnnualEnergy,
      monthlyTargetEnergies: simForm.value.monthlyTargetEnergies,
      calibrationMode: simForm.value.calibrationMode,
      fixedBaseloadKw: simForm.value.fixedBaseloadKw
    })
    const rows = res.data || []
    partialSimResult.mode = 'DAY'
    partialSimResult.targetLabel = targetSimDate.value
    partialSimResult.rows = rows
    partialPageNum.value = 1
    partialPageSize.value = 24
    ElMessage.success(res.msg || `已成功生成 ${targetSimDate.value} 的 24 小时模拟负荷数据！`)
    renderPartialSimChart()

    const tid = res.taskId || (rows[0] && rows[0].simTaskId) || null
    if (tid) {
      queryParams.value.taskId = tid
    }
    const mNum = parseInt(targetSimDate.value.slice(5, 7), 10)
    if (!isNaN(mNum)) {
      focusMonth.value = mNum
    }
    queryParams.value.dataDate = targetSimDate.value
    queryParams.value.monthNum = null
    queryParams.value.pageNum = 1
    await fetchTaskList()
    await Promise.all([fetchAnalytics(), fetchTablePage(), projectStore.fetchProjects()])
  } finally {
    simulatingDay.value = false
  }
}

// 触发按月模拟 (/api/loadsim/simulate/month)
const handleSimulateMonth = async () => {
  if (!targetSimMonth.value) {
    ElMessage.warning('请先选择要模拟的月份 (如 2026-08)！')
    return
  }
  simulatingMonth.value = true
  try {
    const pid = projectStore.currentProjectId || 1
    const res = await simApi.simulateMonth({
      projectId: pid,
      month: targetSimMonth.value,
      algorithmCode: simForm.value.algorithmCode,
      neighborK: simForm.value.neighborK,
      arRho: simForm.value.arRho,
      multiMeterMode: simForm.value.multiMeterMode,
      targetAnnualEnergy: simForm.value.targetAnnualEnergy,
      monthlyTargetEnergies: simForm.value.monthlyTargetEnergies,
      calibrationMode: simForm.value.calibrationMode,
      fixedBaseloadKw: simForm.value.fixedBaseloadKw
    })
    const rows = res.data || []
    partialSimResult.mode = 'MONTH'
    partialSimResult.targetLabel = targetSimMonth.value
    partialSimResult.rows = rows
    partialPageNum.value = 1
    partialPageSize.value = 24
    ElMessage.success(res.msg || `已成功生成 ${targetSimMonth.value} 整月 (${rows.length} 小时) 模拟负荷数据！`)
    renderPartialSimChart()

    const tid = res.taskId || (rows[0] && rows[0].simTaskId) || null
    if (tid) {
      queryParams.value.taskId = tid
    }
    const mNum = parseInt(targetSimMonth.value.slice(5, 7), 10)
    if (!isNaN(mNum)) {
      focusMonth.value = mNum
      queryParams.value.monthNum = mNum
    }
    queryParams.value.dataDate = ''
    queryParams.value.pageNum = 1
    await Promise.all([fetchAnalytics(), fetchTablePage(), projectStore.fetchProjects()])
  } finally {
    simulatingMonth.value = false
  }
}

const clearPartialSimResult = () => {
  partialSimResult.rows = []
  if (partialSimChart) {
    partialSimChart.dispose()
    partialSimChart = null
  }
}

const renderPartialSimChart = () => {
  nextTick(() => {
    if (!partialSimChartRef.value) return
    if (!partialSimChart) {
      partialSimChart = echarts.init(partialSimChartRef.value)
    }
    const rows = partialSimResult.rows || []
    const isDay = partialSimResult.mode === 'DAY'
    const labels = rows.map((r) => (isDay ? r.timePoint : `${String(r.dataDate).slice(5)} ${r.timePoint}`))
    const pData = rows.map((r) => ({
      value: Number(r.activePower),
      sourceType: r.dataSourceType,
      sampleMode: r.sampleMode,
      refDates: r.refDates,
      itemStyle: {
        color:
          r.dataSourceType === 'MANUAL'
            ? '#E6A23C'
            : r.dataSourceType === 'ORIGINAL'
              ? '#67C23A'
              : '#409EFF'
      }
    }))
    const qData = rows.map((r) => Number(r.reactivePower))

    partialSimChart.setOption({
      title: {
        text: isDay
          ? `${partialSimResult.targetLabel} 单日 24 小时模拟负荷曲线`
          : `${partialSimResult.targetLabel} 整月逐小时模拟负荷曲线 (${rows.length}h)`,
        left: 'center',
        textStyle: { fontSize: 13, fontWeight: 600 }
      },
      tooltip: {
        trigger: 'axis',
        formatter: (params) => {
          if (!params || !params.length) return ''
          const pItem = params[0]
          const qItem = params[1]
          const raw = pItem.data || {}
          const srcLabel =
            raw.sourceType === 'MANUAL'
              ? '<span style="color:#E6A23C;font-weight:700">手动录入优先 (MANUAL)</span>'
              : raw.sourceType === 'ORIGINAL'
                ? '<span style="color:#67C23A;font-weight:700">实测原值 (ORIGINAL)</span>'
                : '<span style="color:#409EFF;font-weight:700">时序模型模拟</span>'
          return [
            `<strong>${pItem.axisValue}</strong>`,
            `数据来源：${srcLabel}`,
            `总有功功率：<strong>${Number(pItem.value).toFixed(4)} kW</strong>`,
            qItem ? `总无功功率：<strong>${Number(qItem.value).toFixed(4)} kW</strong>` : '',
            raw.refDates ? `参考说明：${raw.refDates}` : ''
          ]
            .filter(Boolean)
            .join('<br/>')
        }
      },
      legend: { data: ['总有功功率(kW)', '总无功功率(kW)'], top: 24 },
      grid: { left: '52px', right: '28px', top: '56px', bottom: isDay ? '32px' : '52px' },
      dataZoom: isDay
        ? []
        : [
            { type: 'inside', start: 0, end: 100 },
            { type: 'slider', height: 16, bottom: 8 }
          ],
      xAxis: { type: 'category', data: labels },
      yAxis: { type: 'value', name: '功率(kW)' },
      series: [
        {
          name: '总有功功率(kW)',
          type: 'line',
          showSymbol: isDay,
          symbolSize: 7,
          smooth: true,
          lineStyle: { width: 2.5, color: '#409EFF' },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(64, 158, 255, 0.30)' },
              { offset: 1, color: 'rgba(64, 158, 255, 0.02)' }
            ])
          },
          data: pData
        },
        {
          name: '总无功功率(kW)',
          type: 'line',
          showSymbol: false,
          smooth: true,
          lineStyle: { width: 1.5, type: 'dashed', color: '#67C23A' },
          data: qData
        }
      ]
    }, true)
  })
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
    if (data.calibrationSummary) {
      lastCalibrationSummary.value = data.calibrationSummary
    }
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
      legend: { data: ['日总有功电量(kWh)', '日最高有功功率(kW)'] },
      grid: { left: '55px', right: '55px', top: '38px', bottom: '55px' },
      dataZoom: [
        { type: 'inside', start: 0, end: 100 },
        { type: 'slider', height: 18, bottom: 10 }
      ],
      xAxis: { type: 'category', data: dates },
      yAxis: [
        { type: 'value', name: '日总电量(kWh)' },
        { type: 'value', name: '峰值功率(kW)', splitLine: { show: false } }
      ],
      series: [
        {
          name: '日总有功电量(kWh)',
          type: 'bar',
          data: dailyEnergy,
          itemStyle: { color: '#409EFF' }
        },
        {
          name: '日最高有功功率(kW)',
          type: 'line',
          yAxisIndex: 1,
          smooth: true,
          data: dailyPeak,
          itemStyle: { color: '#E6A23C' }
        }
      ]
    }, true)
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
        color:
          r.dataSourceType === 'MANUAL'
            ? '#E6A23C'
            : r.dataSourceType === 'ORIGINAL'
              ? '#67C23A'
              : '#409EFF'
      }
    }))
    const qData = rows.map((r) => Number(r.reactivePower))

    monthHourlyChart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: ['总有功功率(kW)', '总无功功率(kW)'] },
      grid: { left: '50px', right: '30px', top: '38px', bottom: '55px' },
      dataZoom: [
        { type: 'inside', start: 55, end: 85 },
        { type: 'slider', height: 18, bottom: 10 }
      ],
      xAxis: { type: 'category', data: labels },
      yAxis: { type: 'value', name: '功率(kW)' },
      series: [
        {
          name: '总有功功率(kW)',
          type: 'line',
          showSymbol: false,
          smooth: true,
          lineStyle: { width: 2, color: '#409EFF' },
          data: pData
        },
        {
          name: '总无功功率(kW)',
          type: 'line',
          showSymbol: false,
          smooth: true,
          lineStyle: { width: 1.5, type: 'dashed', color: '#67C23A' },
          data: qData
        }
      ]
    }, true)
  })
}

const syncYearDefaults = () => {
  const y = projectStore.defaultProjectYear || 2026
  simForm.value.simYear = y
  targetSimDate.value = `${y}-08-15`
  targetSimMonth.value = `${y}-08`
}

const disposeAnalyticsCharts = () => {
  if (yearChart) {
    yearChart.dispose()
    yearChart = null
  }
  if (monthHourlyChart) {
    monthHourlyChart.dispose()
    monthHourlyChart = null
  }
}

watch(
  () => projectStore.currentProjectId,
  async () => {
    queryParams.value.taskId = null
    currentTask.value = null
    syncYearDefaults()
    clearPartialSimResult()
    disposeAnalyticsCharts()
    await fetchTaskList()
    await fetchCalibrationConfig()
    await Promise.all([fetchAnalytics(), fetchTablePage()])
  }
)

onMounted(async () => {
  syncYearDefaults()
  window.addEventListener('resize', handleResize)
  await fetchTaskList()
  await fetchCalibrationConfig()
  await Promise.all([fetchAnalytics(), fetchTablePage()])
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  disposeAnalyticsCharts()
  if (partialSimChart) {
    partialSimChart.dispose()
    partialSimChart = null
  }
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
.target-sim-bar {
  margin-top: 8px;
  padding: 12px 14px;
  background: var(--es-primary-soft);
  border: 1px dashed var(--es-primary-soft-border);
  border-radius: 8px;
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.target-sim-group {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.target-sim-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--es-text-primary);
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.partial-sim-card {
  border: 1px solid var(--es-primary-soft-border);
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

@media (max-width: 768px) {
  .target-sim-bar {
    flex-direction: column;
    align-items: stretch;
    gap: 10px;
    padding: 10px 12px;
  }
  .target-sim-bar :deep(.el-divider--vertical) {
    display: none;
  }
  .target-sim-group {
    width: 100%;
  }
  .target-sim-group :deep(.el-date-editor) {
    width: 100% !important;
  }
  .kpi-value {
    font-size: 18px;
  }
}
</style>
