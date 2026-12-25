<template>
  <div class="es-page-shell sim8760-page">
    <!-- 画布级旗舰页头（一页一主 CTA + 导出收纳下拉） -->
    <PageHeader
      title="8760 小时负荷模拟"
      subtitle="基于实测日样本与高级时序模型重构全年 8760 小时标准 5 列电力负荷曲线。"
    >
      <template #badge>
        <span class="es-meta-pill">
          {{ projectStore.currentProject?.projectName || '当前项目' }} · {{ formatSceneType(projectStore.currentProject?.sceneType) }}
        </span>
      </template>
      <template #actions>
        <el-button
          v-if="authStore.hasPermi(['loadsim:raw:import', 'loadsim:sim:exec', 'loadsim:raw:remove'])"
          @click="openManualDayDialog()"
        >
          <el-icon><EditPen /></el-icon> 录入单日负荷
        </el-button>
        <el-dropdown
          v-if="authStore.hasPermi('loadsim:sim:export')"
          trigger="click"
          @command="handleExportCommand"
        >
          <el-button>
            <el-icon><Download /></el-icon> 导出标准数据 <el-icon style="margin-left: 4px"><ArrowDown /></el-icon>
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="csv">导出标准 5 列 CSV</el-dropdown-item>
              <el-dropdown-item command="excel">导出标准 5 列 Excel (.xlsx)</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button
          v-if="authStore.hasPermi('loadsim:sim:exec')"
          type="primary"
          :loading="generating"
          @click="handleGenerate8760"
        >
          <el-icon><Cpu /></el-icon> 生成 8760 负荷表
        </el-button>
      </template>
    </PageHeader>

    <!-- 上下游工程联动状态条 -->
    <div class="sim-linkage-strip">
      <div class="sim-linkage-info">
        <span class="sim-linkage-label">上下游工程联动：</span>
        <span>
          实测日 <b>{{ calibrationMeta.cleanHourlyDayCount }}</b> 天
          <template v-if="surveyMonthlyBills.length > 0"> · 收资月账单 <b>{{ surveyMonthlyBills.length }}</b> 个月</template>
        </span>
        <span class="sim-linkage-sep">|</span>
        <span>
          最新 8760 任务：
          <b v-if="currentTask">#{{ currentTask.taskId }} ({{ currentTask.simYear }}年 · {{ (Number(currentTask.totalActiveEnergy || 0) / 10000).toFixed(2) }} 万kWh)</b>
          <span v-else class="sim-linkage-muted">未生成</span>
        </span>
        <template v-if="downstreamPvStorage?.exists">
          <span class="sim-linkage-sep">|</span>
          <span>
            下游源网荷储：
            <span
              class="es-dot-badge"
              :class="downstreamPvStorage.stale ? 'is-warning' : 'is-success'"
              :title="downstreamPvStorage.staleReason || ''"
            >
              {{ downstreamPvStorage.stale ? '8760已更新 · 待重算' : '已同步最新' }}
            </span>
          </span>
        </template>
        <template v-if="downstreamRooftop?.exists">
          <span class="sim-linkage-sep">|</span>
          <span>
            屋面光伏：
            <span
              class="es-dot-badge"
              :class="downstreamRooftop.stale ? 'is-warning' : 'is-success'"
              :title="downstreamRooftop.staleReason || ''"
            >
              {{ downstreamRooftop.stale ? '待刷新' : `${Number(downstreamRooftop.recommendedCapacityKw || 0).toFixed(1)} kW` }}
            </span>
          </span>
        </template>
      </div>
      <div class="sim-linkage-nav">
        <el-button
          v-if="authStore.canNavigate('/loadsim/calendar-config', 'loadsim:calendar:list')"
          link
          type="info"
          size="small"
          @click="$router.push('/loadsim/calendar-config')"
        >
          工作日历 →
        </el-button>
        <el-button
          v-if="authStore.canNavigate('/loadsim/rooftop-pv', 'loadsim:rooftop:view')"
          link
          type="primary"
          size="small"
          @click="$router.push('/loadsim/rooftop-pv')"
        >
          屋面光伏评估 →
        </el-button>
        <el-button
          v-if="authStore.canNavigate('/pv/generation-estimate', 'loadsim:pvestimate:view')"
          link
          type="warning"
          size="small"
          @click="$router.push('/pv/generation-estimate')"
        >
          光伏 8760 测算 →
        </el-button>
        <el-button
          v-if="authStore.canNavigate('/loadsim/pv-storage', 'loadsim:pvstorage:view')"
          link
          type="success"
          size="small"
          @click="$router.push('/loadsim/pv-storage')"
        >
          带入源网荷储测算 →
        </el-button>
      </div>
    </div>

    <!-- 1. 规整网格化时序模型配置面板 -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span class="es-card-title">
            <el-icon><Setting /></el-icon>
            时序模型与电量校准配置
          </span>
          <span class="es-dot-badge" :class="hasCalibrationEnabled ? 'is-success' : 'is-muted'">
            {{ calibrationBadgeText }}
          </span>
        </div>
      </template>

      <el-form :model="simForm" label-position="top" size="default" class="es-form-grid">
        <el-form-item label="模拟年份">
          <el-input-number v-model="simForm.simYear" :min="2020" :max="2035" controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-form-item label="高级时序算法模型" class="es-span-2">
          <el-select v-model="simForm.algorithmCode" style="width: 100%">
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
        <el-form-item label="多表计聚合模式">
          <el-select v-model="simForm.multiMeterMode" style="width: 100%">
            <el-option label="按日已汇聚值模拟 (主备/轮换表)" value="BY_DATE_DIRECT" />
            <el-option label="分表独立补全后累加 (并网缺测表)" value="PER_METER_INDEPENDENT" />
          </el-select>
        </el-form-item>
        <el-form-item label="相近参考天数 K">
          <el-input-number v-model="simForm.neighborK" :min="1" :max="10" controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-form-item label="跨日 AR(1) 平滑系数 ρ">
          <el-input-number v-model="simForm.arRho" :min="0" :max="0.85" :step="0.05" :precision="2" controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-form-item label="电量校准（分月账单 / 典型日单日电量 / 年总量）" class="es-span-2">
          <div class="calib-inline-row">
            <el-input-number
              v-model="simForm.targetAnnualEnergy"
              :min="0"
              :precision="2"
              :controls="false"
              placeholder="年总量兜底（选填 kWh）"
              style="flex: 1; min-width: 150px"
            />
            <el-button type="primary" plain @click="openCalibrationDialog">
              <el-icon><Setting /></el-icon> 配置分月 / 典型日校准
            </el-button>
          </div>
        </el-form-item>
      </el-form>

      <!-- 按日 / 按月直接模拟快捷操作栏 -->
      <div v-if="authStore.hasPermi('loadsim:sim:exec')" class="target-sim-bar">
        <div class="target-sim-group">
          <span class="target-sim-label">
            <el-icon><Calendar /></el-icon> 按指定日期模拟 (24点)
          </span>
          <el-date-picker
            v-model="targetSimDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择日期 (如 2026-08-15)"
            style="width: 165px"
          />
          <el-button type="primary" plain :loading="simulatingDay" @click="handleSimulateDay">
            <el-icon><Cpu /></el-icon> 按日模拟
          </el-button>
          <el-button
            v-if="authStore.hasPermi(['loadsim:raw:import', 'loadsim:sim:exec'])"
            size="small"
            plain
            @click="openManualDayDialog(targetSimDate)"
          >
            <el-icon><EditPen /></el-icon> 录入该日数据
          </el-button>
        </div>

        <div class="target-sim-group">
          <span class="target-sim-label">
            <el-icon><DataLine /></el-icon> 按指定月份模拟 (整月)
          </span>
          <el-date-picker
            v-model="targetSimMonth"
            type="month"
            value-format="YYYY-MM"
            placeholder="选择月份 (如 2026-08)"
            style="width: 150px"
          />
          <el-button type="primary" plain :loading="simulatingMonth" @click="handleSimulateMonth">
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
    >
      <template #header>
        <div class="card-header">
          <div class="partial-head-left">
            <span class="es-dot-badge" :class="partialSimResult.mode === 'DAY' ? 'is-primary' : 'is-success'">
              {{ partialSimResult.mode === 'DAY' ? '按日模拟' : '按月模拟' }}
            </span>
            <span class="es-card-title">
              {{ partialSimResult.targetLabel }} · {{ partialSimResult.rows.length }} 小时
            </span>
            <span class="es-meta-pill">累计电量 {{ partialSimStats.totalEnergy.toFixed(2) }} kWh</span>
            <span class="es-meta-pill">最高峰值 {{ partialSimStats.peakPower.toFixed(2) }} kW</span>
            <span v-if="partialSimStats.manualHours > 0" class="es-dot-badge is-warning">
              手录 {{ partialSimStats.manualHours }}h
            </span>
            <span v-if="partialSimStats.originalHours > 0" class="es-dot-badge is-success">
              实测 {{ partialSimStats.originalHours }}h
            </span>
            <span v-if="partialSimStats.simulatedHours > 0" class="es-dot-badge is-primary">
              模拟 {{ partialSimStats.simulatedHours }}h
            </span>
          </div>
          <div style="display: flex; gap: 8px; align-items: center">
            <el-button
              v-if="partialSimResult.mode === 'DAY' && authStore.hasPermi(['loadsim:raw:import', 'loadsim:sim:exec', 'loadsim:raw:remove'])"
              size="small"
              @click="openManualDayDialog(partialSimResult.targetLabel)"
            >
              <el-icon><EditPen /></el-icon> 录入/调整该日24点
            </el-button>
            <el-button size="small" text @click="clearPartialSimResult">收起</el-button>
          </div>
        </div>
      </template>

      <el-row :gutter="16">
        <el-col :xs="24" :lg="11">
          <div ref="partialSimChartRef" style="width: 100%; height: 320px"></div>
        </el-col>
        <el-col :xs="24" :lg="13">
          <el-table :data="pagedPartialRows" stripe size="small" max-height="280">
            <el-table-column prop="dataDate" label="数据日期" width="105" align="center" />
            <el-table-column prop="sampleMode" label="采样方式" width="95" align="center">
              <template #default="{ row }">
                <span class="es-dot-badge" :class="row.sampleMode === '手工录入' ? 'is-warning' : 'is-muted'">
                  {{ row.sampleMode || '表计采样' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="timePoint" label="时间" width="70" align="center" />
            <el-table-column prop="activePower" label="总有功(kW)" width="110" align="right">
              <template #default="{ row }">
                <span class="num-primary">{{ Number(row.activePower).toFixed(4) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="reactivePower" label="总无功(kW)" width="105" align="right">
              <template #default="{ row }">
                <span class="num-success">{{ Number(row.reactivePower).toFixed(4) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="dataSourceType" label="数据来源与优先级" width="130" align="center">
              <template #default="{ row }">
                <span v-if="row.dataSourceType === 'MANUAL'" class="es-dot-badge is-warning">手动录入优先</span>
                <span v-else-if="row.dataSourceType === 'ORIGINAL'" class="es-dot-badge is-success">实测原值填入</span>
                <span v-else-if="row.dataSourceType === 'TEMPLATE_CALIBRATED'" class="es-dot-badge is-cyan">模板校准合成</span>
                <span v-else-if="row.dataSourceType === 'SAME_MONTH_SIM'" class="es-dot-badge is-primary">同月同类型模拟</span>
                <span v-else class="es-dot-badge is-muted">跨月季节补全</span>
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
      description="当前项目暂未生成 8760 小时模拟表：可导入 24 小时表计负荷表，或直接填报分月电量与典型日单日总用电量一键生成 8760"
    >
      <div style="display: flex; gap: 10px; justify-content: center; flex-wrap: wrap">
        <el-button v-if="authStore.hasPermi('loadsim:sim:exec')" type="primary" @click="openCalibrationDialog">
          填报分月 + 典型日电量直接生成
        </el-button>
        <el-button
          v-if="authStore.canNavigate('/loadsim/raw-import', 'loadsim:raw:list')"
          @click="$router.push('/loadsim/raw-import')"
        >
          前往导入 24 小时负荷表
        </el-button>
      </div>
    </el-empty>

    <template v-else>
      <!-- 2. 统一工业遥测 KPI 指标带 -->
      <KpiMetricStrip :items="kpiItems" :columns="4">
        <template #sub-energy>
          <span>
            {{ currentTask.algorithmCode === 'MULTI_METER_CALIBRATION'
              ? '多表号分表校准 → 逐时合表'
              : currentTask.algorithmCode === 'TEMPLATE_CALIBRATION'
                ? '场景模板 + 电量联合校准'
                : `模型 ${currentTask.algorithmCode} (K=${currentTask.neighborK})` }}
            <el-link
              v-if="lastCalibrationSummary && lastCalibrationSummary.calibrationType && lastCalibrationSummary.calibrationType !== 'NONE'"
              type="primary"
              :underline="false"
              style="margin-left: 4px; font-size: 12px"
              @click="openCalibrationDialog"
            >
              · {{ lastCalibrationSummary.calibrationMode === 'PROPORTIONAL' ? '整体等比' : '保留基荷' }}校准(对比)
            </el-link>
          </span>
        </template>
      </KpiMetricStrip>

      <!-- 3. 可视化分析图表区 -->
      <el-row :gutter="16">
        <el-col :xs="24" :lg="14">
          <el-card class="box-card" shadow="never">
            <template #header>
              <div class="card-header">
                <span class="es-card-title"><el-icon><TrendCharts /></el-icon> 全年 365 天日总电量与峰值趋势</span>
                <span class="chart-hint">点击柱条可下钻查看当日 24 小时明细</span>
              </div>
            </template>
            <div ref="yearChartRef" style="width: 100%; height: 300px"></div>
          </el-card>
        </el-col>

        <el-col :xs="24" :lg="10">
          <el-card class="box-card" shadow="never">
            <template #header>
              <div class="card-header">
                <span class="es-card-title"><el-icon><DataLine /></el-icon> 月度逐小时负荷曲线</span>
                <el-select v-model="focusMonth" size="small" style="width: 96px" @change="fetchAnalytics">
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
            <span class="es-card-title">
              <el-icon><Grid /></el-icon>
              8760 小时标准负荷明细表
              <span class="es-meta-pill">前 5 列与导出表头严格一致</span>
            </span>
            <div class="table-filter-strip">
              <el-select
                v-if="taskList.length > 0"
                v-model="queryParams.taskId"
                placeholder="历史版本"
                size="small"
                style="width: 215px"
                @change="handleTaskChange"
              >
                <el-option
                  v-for="t in taskList"
                  :key="t.taskId"
                  :label="`#${t.taskId} | ${t.simYear}年 (${t.algorithmCode})`"
                  :value="t.taskId"
                />
              </el-select>
              <el-select v-model="queryParams.monthNum" placeholder="月份" clearable size="small" style="width: 105px" @change="handleSearch">
                <el-option v-for="m in 12" :key="m" :label="`${m}月`" :value="m" />
              </el-select>
              <el-date-picker
                v-model="queryParams.dataDate"
                type="date"
                value-format="YYYY-MM-DD"
                placeholder="指定日期"
                clearable
                size="small"
                style="width: 145px"
                @change="handleSearch"
              />
              <el-select v-model="queryParams.dayType" placeholder="日类型" clearable size="small" style="width: 135px" @change="handleSearch">
                <el-option label="工作日" value="WORKDAY" />
                <el-option label="非工作日" value="NON_WORKDAY" />
                <el-option label="寒暑假" value="VACATION" />
              </el-select>
              <el-select v-model="queryParams.dataSourceType" placeholder="数据来源" clearable size="small" style="width: 145px" @change="handleSearch">
                <el-option label="实测填入" value="ORIGINAL" />
                <el-option label="手动录入" value="MANUAL" />
                <el-option label="模板校准合成" value="TEMPLATE_CALIBRATED" />
                <el-option label="同月同类型模拟" value="SAME_MONTH_SIM" />
                <el-option label="跨月季节补全" value="ADJACENT_MONTH_FALLBACK" />
              </el-select>
              <el-button type="primary" size="small" @click="handleSearch">查询</el-button>
              <el-button size="small" @click="resetSearch">重置</el-button>
            </div>
          </div>
        </template>

        <el-table :data="tableRows" stripe size="small" v-loading="tableLoading" max-height="480">
          <!-- 前 5 列严格对应标准导出 5 列：数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW) -->
          <el-table-column prop="dataDate" label="数据日期" width="120" align="center" />
          <el-table-column prop="sampleMode" label="采样方式" width="110" align="center" />
          <el-table-column prop="timePoint" label="时间" width="90" align="center" />
          <el-table-column prop="activePower" label="总有功功率(kW)" width="145" align="right">
            <template #default="{ row }">
              <span class="num-primary">{{ Number(row.activePower).toFixed(4) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="reactivePower" label="总无功功率(kW)" width="145" align="right">
            <template #default="{ row }">
              <span :class="Number(row.reactivePower) < 0 ? 'num-danger' : 'num-success'">
                {{ Number(row.reactivePower).toFixed(4) }}
              </span>
            </template>
          </el-table-column>

          <!-- 页面辅助溯源列（导出标准5列时自动隐藏，仅用于界面核对） -->
          <el-table-column prop="hourOfYear" label="小时序号" width="95" align="center" />
          <el-table-column prop="dayType" label="日类型" width="95" align="center">
            <template #default="{ row }">
              <span
                class="es-dot-badge"
                :class="row.dayType === 'WORKDAY' ? 'is-primary' : (row.dayType === 'VACATION' ? 'is-danger' : 'is-warning')"
              >
                {{ row.dayType === 'WORKDAY' ? '工作日' : (row.dayType === 'VACATION' ? '寒暑假' : '非工作日') }}
              </span>
            </template>
          </el-table-column>
          <el-table-column prop="dataSourceType" label="填充来源" width="145" align="center">
            <template #default="{ row }">
              <span v-if="row.dataSourceType === 'ORIGINAL'" class="es-dot-badge is-success">有数据原值填入</span>
              <span v-else-if="row.dataSourceType === 'MANUAL'" class="es-dot-badge is-warning">手动录入基准日</span>
              <span v-else-if="row.dataSourceType === 'TEMPLATE_CALIBRATED'" class="es-dot-badge is-cyan">模板校准合成</span>
              <span v-else-if="row.dataSourceType === 'SAME_MONTH_SIM'" class="es-dot-badge is-primary">同月同类型替代</span>
              <span v-else class="es-dot-badge is-muted">跨月季节补全</span>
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

    <!-- 分月 + 典型日联合电量校准与基荷保留配置弹窗（支持多表号分表合算与多年度历史单月数据） -->
    <MonthlyCalibrationDialog
      ref="calibrationDialogRef"
      :can-edit="authStore.hasPermi('loadsim:sim:exec')"
      :sim-year="simForm.simYear"
      :has-clean-hourly-data="calibrationMeta.hasCleanHourlyData"
      :clean-hourly-day-count="calibrationMeta.cleanHourlyDayCount"
      :raw-data-years="calibrationMeta.rawDataYears"
      :known-meters="calibrationMeta.knownMeters"
      :survey-monthly-bills="surveyMonthlyBills"
      :last-calibration-summary="lastCalibrationSummary"
      :calendar-month-day-counts="calibrationMeta.calendarMonthDayCounts"
      :calendar-month-day-counts-by-year="calibrationMeta.calendarMonthDayCountsByYear"
      :calendar-day-types="calibrationMeta.calendarDayTypes"
      @save-config="handleSaveCalibrationConfig"
      @save-and-generate="handleSaveAndGenerateCalibration"
    />
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import echarts, { ENERGY_CHART_PALETTE, createChartResizeController } from '@/utils/echarts'
import { ElMessage } from 'element-plus'
import { simApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import PageHeader from '@/components/PageHeader.vue'
import KpiMetricStrip from '@/components/KpiMetricStrip.vue'
import ManualDayDialog from './components/ManualDayDialog.vue'
import SimulationValidationCard from './components/SimulationValidationCard.vue'
import MonthlyCalibrationDialog from './components/MonthlyCalibrationDialog.vue'
import {
  formatCalibrationBadgeText,
  sumMonthlyTargets,
  normalizeHistoricalMonthlyMap,
  normalizeTypicalDayList,
  normalizeMeterCalibrationList
} from '@/utils/monthlyCalibrationUtils'

const projectStore = useProjectStore()
const authStore = useAuthStore()
const sceneNames = {
  GENERAL: '通用综合',
  OFFICE: '办公楼/政务',
  SCHOOL: '学校/寒暑假',
  HOSPITAL_24H: '医院24小时',
  NORTH_HEATING: '北方电采暖',
  MUNICIPAL_STREETLIGHT: '市政路灯照明'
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
const calibrationMeta = reactive({
  hasCleanHourlyData: true,
  cleanHourlyDayCount: 0,
  rawDataYears: [],
  knownMeters: [],
  calendarMonthDayCounts: [],
  calendarMonthDayCountsByYear: {},
  calendarDayTypes: {}
})

const defaultYear = computed(() => projectStore.defaultProjectYear || 2026)
const downstreamPvStorage = computed(() => projectStore.sharedContext?.pvStorage || null)
const downstreamRooftop = computed(() => projectStore.sharedContext?.rooftopPv || null)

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

const kpiItems = computed(() => {
  if (!currentTask.value) return []
  return [
    {
      key: 'hours',
      label: '全年总小时数',
      value: String(currentTask.value.totalHours ?? 0),
      unit: '小时',
      tone: 'primary',
      sub: `所属项目：${projectStore.currentProject?.projectName || '-'}`
    },
    {
      key: 'days',
      label: '实测 / 时序模拟天数',
      value: `${currentTask.value.knownDaysCount ?? 0} / ${currentTask.value.simulatedDaysCount ?? 0}`,
      unit: '天',
      tone: 'success',
      sub:
        currentTask.value.algorithmCode === 'MULTI_METER_CALIBRATION'
          ? '按表号独立生成并校准 8760 后逐时累加合成总表'
          : currentTask.value.algorithmCode === 'TEMPLATE_CALIBRATION'
            ? '无24h实测曲线，由场景模板 + 分月/典型日联合校准'
            : '同月 + 工作日/非工作日 + 相近日期替代'
    },
    {
      key: 'energy',
      label: '全年累计总有功电量',
      value: Number(currentTask.value.totalActiveEnergy || 0).toLocaleString('zh-CN', {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2
      }),
      unit: 'kWh',
      tone: 'warning',
      sub: ''
    },
    {
      key: 'peak',
      label: '全年最高峰值负荷',
      value: Number(currentTask.value.peakActivePower || 0).toFixed(4),
      unit: 'kW',
      tone: 'danger',
      sub: '严格对应标准 5 列导出格式'
    }
  ]
})

const handleExportCommand = (cmd) => {
  if (cmd === 'csv') exportStandard5ColCsv()
  else if (cmd === 'excel') exportStandard5ColExcel()
}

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
  historicalMonthlyEnergies: {},
  monthlyAggregationRule: 'LATEST_AVAILABLE',
  monthlySourceYear: null,
  crossYearCalendarAdjust: 'EXACT_HISTORY',
  typicalDayEnergies: [],
  reconciliationStrategy: 'MONTHLY_STRICT',
  calibrationMode: 'BASELOAD_PRESERVING',
  fixedBaseloadKw: undefined,
  multiMeterCalibrationEnabled: false,
  meterCalibrations: []
})

const calibrationBadgeText = computed(() => formatCalibrationBadgeText(simForm.value))
const hasCalibrationEnabled = computed(() => {
  if (simForm.value.multiMeterCalibrationEnabled) {
    return normalizeMeterCalibrationList(simForm.value.meterCalibrations).some((m) => m.enabled !== false)
  }
  const { filledCount } = sumMonthlyTargets(simForm.value.monthlyTargetEnergies)
  const histYears = Object.keys(normalizeHistoricalMonthlyMap(simForm.value.historicalMonthlyEnergies)).length
  const typicalCount = normalizeTypicalDayList(simForm.value.typicalDayEnergies).length
  return filledCount > 0 || histYears > 0 || typicalCount > 0 || Number(simForm.value.targetAnnualEnergy) > 0
})

const fetchCalibrationConfig = async () => {
  const pid = projectStore.currentProjectId || 1
  try {
    const res = await simApi.getCalibrationConfig(pid, {
      simYear: simForm.value.simYear,
      silentError: true
    })
    const data = res.data || {}
    const cfg = data.config || {}
    simForm.value.monthlyTargetEnergies = cfg.monthlyTargetEnergies || {}
    simForm.value.historicalMonthlyEnergies = normalizeHistoricalMonthlyMap(cfg.historicalMonthlyEnergies)
    simForm.value.monthlyAggregationRule = cfg.monthlyAggregationRule || 'LATEST_AVAILABLE'
    simForm.value.monthlySourceYear = cfg.monthlySourceYear ? Number(cfg.monthlySourceYear) : null
    simForm.value.crossYearCalendarAdjust = cfg.crossYearCalendarAdjust || 'EXACT_HISTORY'
    simForm.value.typicalDayEnergies = normalizeTypicalDayList(cfg.typicalDayEnergies)
    simForm.value.reconciliationStrategy = cfg.reconciliationStrategy || 'MONTHLY_STRICT'
    simForm.value.targetAnnualEnergy = cfg.targetAnnualEnergy > 0 ? Number(cfg.targetAnnualEnergy) : undefined
    simForm.value.calibrationMode = cfg.calibrationMode || 'BASELOAD_PRESERVING'
    simForm.value.fixedBaseloadKw =
      cfg.fixedBaseloadKw !== null && cfg.fixedBaseloadKw !== undefined ? Number(cfg.fixedBaseloadKw) : undefined
    simForm.value.multiMeterCalibrationEnabled = Boolean(cfg.multiMeterCalibrationEnabled)
    simForm.value.meterCalibrations = normalizeMeterCalibrationList(cfg.meterCalibrations, {
      rule: simForm.value.monthlyAggregationRule,
      sourceYear: simForm.value.monthlySourceYear,
      simYear: simForm.value.simYear
    })
    surveyMonthlyBills.value = data.surveyMonthlyBills || []
    lastCalibrationSummary.value = data.lastCalibrationSummary || null
    calibrationMeta.hasCleanHourlyData = data.hasCleanHourlyData !== false
    calibrationMeta.cleanHourlyDayCount = Number(data.cleanHourlyDayCount || 0)
    calibrationMeta.rawDataYears = data.rawDataYears || []
    calibrationMeta.knownMeters = data.knownMeters || []
    calibrationMeta.calendarMonthDayCounts = data.calendarMonthDayCounts || []
    calibrationMeta.calendarMonthDayCountsByYear = data.calendarMonthDayCountsByYear || {}
    calibrationMeta.calendarDayTypes = data.calendarDayTypes || {}
  } catch (_) {
    surveyMonthlyBills.value = []
  }
}

const openCalibrationDialog = async () => {
  await fetchCalibrationConfig()
  calibrationDialogRef.value?.open(simForm.value)
}

const applyCalibrationPayloadToForm = (payload) => {
  simForm.value.monthlyTargetEnergies = payload.monthlyTargetEnergies || {}
  simForm.value.historicalMonthlyEnergies = normalizeHistoricalMonthlyMap(payload.historicalMonthlyEnergies)
  simForm.value.monthlyAggregationRule = payload.monthlyAggregationRule || 'LATEST_AVAILABLE'
  simForm.value.monthlySourceYear = payload.monthlySourceYear ? Number(payload.monthlySourceYear) : null
  simForm.value.crossYearCalendarAdjust = payload.crossYearCalendarAdjust || 'EXACT_HISTORY'
  simForm.value.typicalDayEnergies = normalizeTypicalDayList(payload.typicalDayEnergies)
  simForm.value.reconciliationStrategy = payload.reconciliationStrategy || 'MONTHLY_STRICT'
  simForm.value.targetAnnualEnergy = payload.targetAnnualEnergy > 0 ? Number(payload.targetAnnualEnergy) : undefined
  simForm.value.calibrationMode = payload.calibrationMode || 'BASELOAD_PRESERVING'
  simForm.value.fixedBaseloadKw =
    payload.fixedBaseloadKw !== null && payload.fixedBaseloadKw !== undefined ? Number(payload.fixedBaseloadKw) : undefined
  simForm.value.multiMeterCalibrationEnabled = Boolean(payload.multiMeterCalibrationEnabled)
  simForm.value.meterCalibrations = normalizeMeterCalibrationList(payload.meterCalibrations, {
    rule: simForm.value.monthlyAggregationRule,
    sourceYear: simForm.value.monthlySourceYear,
    simYear: simForm.value.simYear
  })
}

const handleSaveCalibrationConfig = async (payload) => {
  const pid = projectStore.currentProjectId || 1
  applyCalibrationPayloadToForm(payload)
  const res = await simApi.saveCalibrationConfig({ projectId: pid, ...payload })
  const data = res.data || {}
  if (data.lastCalibrationSummary !== undefined) {
    lastCalibrationSummary.value = data.lastCalibrationSummary
  }
  if (data.calendarMonthDayCounts) {
    calibrationMeta.calendarMonthDayCounts = data.calendarMonthDayCounts
  }
  if (data.calendarDayTypes) {
    calibrationMeta.calendarDayTypes = data.calendarDayTypes
  }
  ElMessage.success('分月与典型日联合电量校准配置已保存！')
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
const chartResizer = createChartResizeController(() => {
  yearChart?.resize()
  monthHourlyChart?.resize()
  partialSimChart?.resize()
})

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
    await Promise.all([
      fetchAnalytics(),
      fetchTablePage(),
      projectStore.fetchProjects(),
      projectStore.fetchSharedContext(pid)
    ])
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
      historicalMonthlyEnergies: simForm.value.historicalMonthlyEnergies,
      monthlyAggregationRule: simForm.value.monthlyAggregationRule,
      monthlySourceYear: simForm.value.monthlySourceYear,
      crossYearCalendarAdjust: simForm.value.crossYearCalendarAdjust,
      typicalDayEnergies: simForm.value.typicalDayEnergies,
      reconciliationStrategy: simForm.value.reconciliationStrategy,
      calibrationMode: simForm.value.calibrationMode,
      fixedBaseloadKw: simForm.value.fixedBaseloadKw,
      multiMeterCalibrationEnabled: simForm.value.multiMeterCalibrationEnabled,
      meterCalibrations: simForm.value.meterCalibrations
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
    await Promise.all([
      fetchAnalytics(),
      fetchTablePage(),
      projectStore.fetchProjects(),
      projectStore.fetchSharedContext(pid)
    ])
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
      historicalMonthlyEnergies: simForm.value.historicalMonthlyEnergies,
      monthlyAggregationRule: simForm.value.monthlyAggregationRule,
      monthlySourceYear: simForm.value.monthlySourceYear,
      crossYearCalendarAdjust: simForm.value.crossYearCalendarAdjust,
      typicalDayEnergies: simForm.value.typicalDayEnergies,
      reconciliationStrategy: simForm.value.reconciliationStrategy,
      calibrationMode: simForm.value.calibrationMode,
      fixedBaseloadKw: simForm.value.fixedBaseloadKw,
      multiMeterCalibrationEnabled: simForm.value.multiMeterCalibrationEnabled,
      meterCalibrations: simForm.value.meterCalibrations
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
    await Promise.all([
      fetchAnalytics(),
      fetchTablePage(),
      projectStore.fetchProjects(),
      projectStore.fetchSharedContext(pid)
    ])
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
    chartResizer.observe(partialSimChartRef.value)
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
            ? ENERGY_CHART_PALETTE.storage
            : r.dataSourceType === 'ORIGINAL'
              ? ENERGY_CHART_PALETTE.pv
              : ENERGY_CHART_PALETTE.primary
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
              ? '手动录入优先 (MANUAL)'
              : raw.sourceType === 'ORIGINAL'
                ? '实测原值 (ORIGINAL)'
                : raw.sourceType === 'TEMPLATE_CALIBRATED'
                  ? '场景模板联合校准 (TEMPLATE_CALIBRATED)'
                  : '时序模型模拟'
          return [
            `<strong>${pItem.axisValue}</strong>`,
            `数据来源：<strong>${srcLabel}</strong>`,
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
          symbolSize: 6,
          smooth: true,
          itemStyle: { color: ENERGY_CHART_PALETTE.primary },
          lineStyle: { width: 2.5, color: ENERGY_CHART_PALETTE.primary },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(29, 78, 216, 0.22)' },
              { offset: 1, color: 'rgba(29, 78, 216, 0.01)' }
            ])
          },
          data: pData
        },
        {
          name: '总无功功率(kW)',
          type: 'line',
          showSymbol: false,
          smooth: true,
          itemStyle: { color: ENERGY_CHART_PALETTE.pv },
          lineStyle: { width: 1.5, type: 'dashed', color: ENERGY_CHART_PALETTE.pv },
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
    chartResizer.observe(yearChartRef.value)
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
          itemStyle: { color: ENERGY_CHART_PALETTE.primary, borderRadius: [3, 3, 0, 0] }
        },
        {
          name: '日最高有功功率(kW)',
          type: 'line',
          yAxisIndex: 1,
          smooth: true,
          data: dailyPeak,
          itemStyle: { color: ENERGY_CHART_PALETTE.storage }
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
    chartResizer.observe(monthHourlyChartRef.value)
    const labels = rows.map((r) => `${r.dataDate.slice(5)} ${r.timePoint}`)
    const pData = rows.map((r) => ({
      value: Number(r.activePower),
      itemStyle: {
        color:
          r.dataSourceType === 'MANUAL'
            ? ENERGY_CHART_PALETTE.storage
            : r.dataSourceType === 'ORIGINAL'
              ? ENERGY_CHART_PALETTE.pv
              : ENERGY_CHART_PALETTE.primary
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
          itemStyle: { color: ENERGY_CHART_PALETTE.primary },
          lineStyle: { width: 2, color: ENERGY_CHART_PALETTE.primary },
          data: pData
        },
        {
          name: '总无功功率(kW)',
          type: 'line',
          showSymbol: false,
          smooth: true,
          itemStyle: { color: ENERGY_CHART_PALETTE.pv },
          lineStyle: { width: 1.5, type: 'dashed', color: ENERGY_CHART_PALETTE.pv },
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
    await Promise.all([
      fetchAnalytics(),
      fetchTablePage(),
      projectStore.fetchSharedContext(projectStore.currentProjectId || 1)
    ])
  }
)

onMounted(async () => {
  syncYearDefaults()
  await fetchTaskList()
  await fetchCalibrationConfig()
  await Promise.all([
    fetchAnalytics(),
    fetchTablePage(),
    projectStore.fetchSharedContext(projectStore.currentProjectId || 1)
  ])
})

onBeforeUnmount(() => {
  chartResizer.dispose()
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
  gap: 10px;
}
.sim-linkage-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 14px;
  padding: 9px 14px;
  margin-bottom: 14px;
  background: var(--es-primary-soft);
  border: 1px solid var(--es-primary-soft-border);
  border-radius: 10px;
  font-size: 12px;
  color: #334155;
}
.sim-linkage-info {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.sim-linkage-label {
  font-weight: 600;
  color: var(--es-primary-active);
}
.sim-linkage-sep {
  color: #cbd5e1;
  margin: 0 2px;
}
.sim-linkage-muted {
  color: #94a3b8;
}
.sim-linkage-nav {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.calib-inline-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  flex-wrap: wrap;
}
.target-sim-bar {
  margin-top: 16px;
  padding: 12px 14px;
  background: rgba(255, 255, 255, 0.56);
  border: 1px solid rgba(255, 255, 255, 0.84);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.92), 0 4px 12px -4px rgba(15, 23, 42, 0.05);
  border-radius: 12px;
  display: flex;
  align-items: center;
  gap: 12px 24px;
  flex-wrap: wrap;
}
.target-sim-group {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.target-sim-label {
  font-size: 12.5px;
  font-weight: 600;
  color: #334155;
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
.partial-sim-card {
  border-color: #bfdbfe;
}
.partial-head-left {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.chart-hint {
  font-size: 12px;
  font-weight: 400;
  color: #64748b;
}
.table-filter-strip {
  display: flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
}
.num-primary {
  font-family: var(--es-font-mono, monospace);
  font-weight: 700;
  color: var(--es-primary);
}
.num-success {
  font-family: var(--es-font-mono, monospace);
  font-weight: 600;
  color: var(--es-success-deep);
}
.num-danger {
  font-family: var(--es-font-mono, monospace);
  font-weight: 600;
  color: var(--es-danger-deep);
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
}
</style>
