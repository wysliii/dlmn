<template>
  <div class="es-page-shell pv-storage-page">
    <!-- 画布级旗舰页头（一页一主 CTA + 更多操作收敛下拉） -->
    <PageHeader
      title="源网荷储联合测算"
      subtitle="光储荷 8760 小时联合仿真、分时电价削峰填谷与全年 365 天收益外推。"
    >
      <template #badge>
        <span class="es-meta-pill">{{ projectStore.currentProject?.projectName || '当前项目' }}</span>
        <span v-if="isResultStale" class="es-dot-badge is-warning" :title="backendStaleReason || '参数已变动'">
          {{ backendStaleReason ? '上游已更新 · 待重算' : '参数已变动 · 待重算' }}
        </span>
      </template>
      <template #actions>
        <el-button @click="configCollapsed = !configCollapsed">
          <el-icon><Setting /></el-icon>
          <span>{{ configCollapsed ? '展开参数配置' : '收起参数配置' }}</span>
          <el-icon style="margin-left: 4px"><ArrowDown v-if="configCollapsed" /><ArrowUp v-else /></el-icon>
        </el-button>
        <el-button
          v-if="canEditPvStorage"
          :loading="saving"
          @click="saveToProject(false)"
        >
          <el-icon><FolderChecked /></el-icon> 保存方案
        </el-button>
        <el-dropdown
          v-if="hasMoreToolbarActions"
          trigger="click"
          @command="handleMoreToolbarAction"
        >
          <el-button>
            更多操作 <el-icon style="margin-left: 4px"><ArrowDown /></el-icon>
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item
                v-if="authStore.hasPermi('loadsim:pvstorage:export')"
                command="exportExcel"
                :disabled="exporting"
              >
                导出 25 列 8760 &amp; 365 天报表 (.xlsx)
              </el-dropdown-item>
              <el-dropdown-item
                v-if="authStore.canNavigate('/loadsim/tree-summary', 'loadsim:project:summary')"
                command="summary"
              >
                前往多项目合并统计总表
              </el-dropdown-item>
              <el-dropdown-item
                v-if="authStore.canNavigate('/loadsim/rooftop-pv', 'loadsim:rooftop:view')"
                divided
                command="rooftop"
              >
                前往屋面光伏排布评估
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button v-if="canEditPvStorage" type="primary" :loading="simulating" @click="runSimulation(true)">
          <el-icon><Cpu /></el-icon> 执行 8760 仿真
        </el-button>
      </template>
    </PageHeader>

    <!-- 上游变更失效提醒条（若存在未自动消化的待重算原因） -->
    <el-alert
      v-if="backendStale && backendStaleReason"
      :title="`上游联动提示：${backendStaleReason}`"
      type="warning"
      show-icon
      :closable="false"
      style="margin-bottom: 12px"
    >
      <template #default>
        <div v-if="canEditPvStorage" style="display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-top: 2px">
          <span style="font-size: 12px">点击右侧按钮即可立即采用最新上游 8760 数据重新仿真并保存。</span>
          <el-button type="warning" size="small" :loading="simulating" @click="runSimulation(true)">
            立即重算刷新
          </el-button>
        </div>
      </template>
    </el-alert>

    <!-- 1. 工程流水线联动状态栏 + 参数与多源数据配置面板 -->
    <el-card v-show="!configCollapsed" class="box-card" shadow="never">
      <!-- 4 列上下游工程流水线状态（8760 基础负荷 · 屋面排布 · 光伏 8760 · 热泵负荷/策略） -->
      <div class="es-pipeline-grid">
        <div class="pipe-node">
          <div class="pipe-head">
            <span class="pipe-step">01 · 8760 基础负荷</span>
            <span
              class="es-dot-badge"
              :class="latestProjectSimTask ? (isBaseLoadSyncedToLatest ? 'is-success' : 'is-warning') : 'is-muted'"
            >
              {{ latestProjectSimTask ? (isBaseLoadSyncedToLatest ? `已联动 #${latestProjectSimTask.taskId}` : `待采用 #${latestProjectSimTask.taskId}`) : '未模拟' }}
            </span>
          </div>
          <div class="pipe-body">
            <template v-if="latestProjectSimTask">
              <b>
                {{ latestProjectSimTask.simYear }}年 ·
                {{ (Number(latestProjectSimTask.totalActiveEnergy || 0) / 10000).toFixed(2) }} 万kWh
              </b>
              <span class="pipe-sub">
                峰值 {{ Number(latestProjectSimTask.peakActivePower || 0).toFixed(1) }} kW · {{ formatSimAlgoShort(latestProjectSimTask.algorithmCode) }}
              </span>
            </template>
            <span v-else class="pipe-sub">暂无 8760 负荷模拟任务（支持无曲线冷启动）</span>
          </div>
          <div class="pipe-foot">
            <el-button
              v-if="canEditPvStorage && latestProjectSimTask"
              type="primary"
              link
              size="small"
              @click="applyLatestBaseLoad(true)"
            >
              采用最新并重算
            </el-button>
            <el-button
              v-if="authStore.canNavigate('/loadsim/simulation-8760', 'loadsim:sim:list')"
              link
              type="info"
              size="small"
              @click="$router.push('/loadsim/simulation-8760')"
            >
              前往 8760 模拟 →
            </el-button>
          </div>
        </div>

        <div class="pipe-node">
          <div class="pipe-head">
            <span class="pipe-step">02 · 屋面光伏排布</span>
            <span
              class="es-dot-badge"
              :class="rooftopSummary?.exists && rooftopSummary?.recommendedCapacityKw != null ? (isRooftopCapSynced ? 'is-success' : 'is-warning') : 'is-muted'"
            >
              {{ rooftopSummary?.exists && rooftopSummary?.recommendedCapacityKw != null ? (isRooftopCapSynced ? '已带入' : '待同步') : '未评估' }}
            </span>
          </div>
          <div class="pipe-body">
            <template v-if="rooftopSummary?.exists && rooftopSummary?.recommendedCapacityKw != null">
              <b>{{ Number(rooftopSummary.recommendedCapacityKw).toFixed(2) }} kW</b>
              <span class="pipe-sub">
                {{ rooftopSummary.recommendedModuleCount }} 块 × {{ fmtModKw(rooftopSummary.moduleRatedPowerW) }} kW
                <template v-if="rooftopSummary.buildingCount > 1"> · {{ rooftopSummary.buildingCount }}栋合并</template>
              </span>
            </template>
            <span v-else class="pipe-sub">暂未保存屋面排布推荐方案</span>
          </div>
          <div class="pipe-foot">
            <el-button
              v-if="canEditPvStorage && rooftopSummary?.exists && rooftopSummary?.recommendedCapacityKw != null"
              type="primary"
              link
              size="small"
              @click="applyRooftopCapacity(true)"
            >
              带入并重算
            </el-button>
            <el-button
              v-if="authStore.canNavigate('/loadsim/rooftop-pv', 'loadsim:rooftop:view')"
              link
              type="info"
              size="small"
              @click="$router.push('/loadsim/rooftop-pv')"
            >
              前往评估 →
            </el-button>
          </div>
        </div>

        <div class="pipe-node">
          <div class="pipe-head">
            <span class="pipe-step">03 · 光伏 8760 测算</span>
            <span
              class="es-dot-badge"
              :class="pvEstimateSummary?.syncedDatasetId ? (isPvBaselineSynced ? 'is-success' : 'is-warning') : (activePvBaselineDataset ? 'is-primary' : (pvEstimateSummary?.exists ? 'is-warning' : 'is-muted'))"
            >
              {{ pvEstimateSummary?.syncedDatasetId ? (isPvBaselineSynced ? '已同步联动' : '待采用曲线') : (activePvBaselineDataset ? '出力库就绪' : (pvEstimateSummary?.exists ? '待同步' : '未测算')) }}
            </span>
          </div>
          <div class="pipe-body">
            <template v-if="pvEstimateSummary?.exists">
              <b>{{ Number(pvEstimateSummary.capacityKw || 0).toFixed(2) }} kWp</b>
              <span v-if="pvEstimateSummary.annualAcKwh != null" class="pipe-sub">
                年发 {{ (Number(pvEstimateSummary.annualAcKwh) / 10000).toFixed(2) }} 万kWh · {{ Number(pvEstimateSummary.specificYieldKwhPerKwp || 0).toFixed(1) }}h
              </span>
            </template>
            <template v-else-if="activePvBaselineDataset">
              <b class="pipe-ellipsis" :title="activePvBaselineDataset.datasetName">{{ activePvBaselineDataset.datasetName }}</b>
              <span class="pipe-sub">
                {{ Number(activePvBaselineDataset.referenceCapKw || 187).toFixed(1) }} kWp · {{ activePvBaselineDataset.pointCount }}h
              </span>
            </template>
            <span v-else class="pipe-sub">暂未保存 pvlib 8760 发电曲线</span>
          </div>
          <div class="pipe-foot">
            <el-button
              v-if="canEditPvStorage && pvEstimateSummary?.exists && pvEstimateSummary?.syncedDatasetId"
              type="primary"
              link
              size="small"
              @click="applyPvEstimateBaseline(true)"
            >
              采用该曲线并重算
            </el-button>
            <el-button
              v-else-if="canEditPvStorage && activePvBaselineDataset"
              type="primary"
              link
              size="small"
              @click="applyActivePvDataset(true)"
            >
              采用出力库并重算
            </el-button>
            <el-button
              v-if="authStore.canNavigate('/pv/generation-estimate', 'loadsim:pvestimate:view')"
              link
              type="info"
              size="small"
              @click="$router.push('/pv/generation-estimate')"
            >
              前往测算同步 →
            </el-button>
          </div>
        </div>

        <div class="pipe-node">
          <div class="pipe-head">
            <span class="pipe-step">04 · 热泵负荷与策略</span>
            <span
              class="es-dot-badge"
              :class="activeHeatPumpDataset ? (isHeatPumpSynced ? 'is-success' : 'is-warning') : (heatPumpSummary?.strategyExists ? (isHeatPumpSynced ? 'is-primary' : 'is-warning') : 'is-muted')"
            >
              {{ activeHeatPumpDataset ? (isHeatPumpSynced ? `${activeHeatPumpDataset.pointCount}h已联动` : '热泵数据待采用') : (heatPumpSummary?.strategyExists ? (isHeatPumpSynced ? '策略已联动' : '策略待采用') : '预留热泵8760') }}
            </span>
          </div>
          <div class="pipe-body">
            <template v-if="activeHeatPumpDataset">
              <b class="pipe-ellipsis" :title="activeHeatPumpDataset.datasetName">{{ activeHeatPumpDataset.datasetName }}</b>
              <span class="pipe-sub">
                {{ activeHeatPumpDataset.pointCount }}点 · 年耗 {{ (Number(activeHeatPumpDataset.totalEnergyKwh || 0) / 10000).toFixed(2) }} 万kWh
              </span>
            </template>
            <template v-else-if="heatPumpSummary?.strategyExists">
              <b>年耗 {{ (Number(heatPumpSummary.annualTotalKwh || 0) / 10000).toFixed(2) }} 万kWh</b>
              <span class="pipe-sub">
                水泵 {{ heatPumpSummary.pumpBasePower ?? 54 }}kW + 单机 {{ heatPumpSummary.unitPower ?? 50 }}kW
              </span>
            </template>
            <span v-else class="pipe-sub">未配置热泵数据（支持策略测算或后续接入8760模拟）</span>
          </div>
          <div class="pipe-foot">
            <el-button
              v-if="canEditPvStorage && (activeHeatPumpDataset || heatPumpSummary?.strategyExists)"
              type="primary"
              link
              size="small"
              @click="applyHeatPumpUpstream(true)"
            >
              采用并重算
            </el-button>
            <el-button
              v-if="authStore.canNavigate('/heatpump/strategy-calc', 'loadsim:heatpump:view')"
              link
              type="info"
              size="small"
              @click="$router.push('/heatpump/strategy-calc')"
            >
              热泵策略 →
            </el-button>
            <el-button
              v-if="authStore.canNavigate('/heatpump/data-manage', 'loadsim:heatpump:view')"
              link
              type="info"
              size="small"
              @click="$router.push('/heatpump/data-manage')"
            >
              热泵库 →
            </el-button>
          </div>
        </div>
      </div>

      <!-- 硬件与容量参数区 -->
      <div class="section-subhead">硬件与容量参数配置</div>
      <el-form :model="form" :disabled="!canEditPvStorage" label-position="top" size="default" class="es-form-grid param-form">
        <el-form-item label="测算年份">
          <el-input-number v-model="form.simYear" :min="2020" :max="2035" controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-form-item label="光伏装机容量(kWp)">
          <div class="input-with-action">
            <el-input-number v-model="form.pvInstalledCap" :min="0" :precision="2" controls-position="right" style="flex: 1; min-width: 0" />
            <el-popover v-if="canEditPvStorage" placement="bottom" :width="isPhone ? '92vw' : 450" trigger="click">
              <template #reference>
                <el-button link type="primary" style="flex-shrink: 0">组件联动</el-button>
              </template>
              <div style="font-size: 13px">
                <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px">
                  <span style="font-weight: 600">多区域光伏组件块数联动计算 ({{ pvModules.areas.length }} 个区域)</span>
                  <el-button type="primary" link size="small" @click="addPvModuleArea">
                    <el-icon><Plus /></el-icon> 新增区域
                  </el-button>
                </div>
                <div style="max-height: 220px; overflow-y: auto; display: flex; flex-direction: column; gap: 6px; margin-bottom: 10px">
                  <div
                    v-for="(area, idx) in pvModules.areas"
                    :key="area.id || idx"
                    style="display: flex; align-items: center; gap: 6px"
                  >
                    <el-input
                      v-model="area.name"
                      size="small"
                      placeholder="区域/楼栋名称"
                      style="flex: 1; min-width: 110px"
                    />
                    <el-input-number
                      v-model="area.count"
                      :min="0"
                      size="small"
                      controls-position="right"
                      style="width: 115px"
                    />
                    <span style="font-size: 12px; color: #64748b; flex-shrink: 0">块</span>
                    <el-button
                      link
                      type="danger"
                      size="small"
                      :disabled="pvModules.areas.length <= 1"
                      @click="removePvModuleArea(idx)"
                    >
                      <el-icon><Delete /></el-icon>
                    </el-button>
                  </div>
                </div>
                <el-form label-width="96px" size="small" style="margin-bottom: 8px">
                  <el-form-item label="单块功率(kW)" style="margin-bottom: 0">
                    <el-input-number v-model="pvModules.kwPerModule" :min="0.05" :max="5" :step="0.01" :precision="3" style="width: 100%" />
                  </el-form-item>
                </el-form>
                <div style="display: flex; justify-content: space-between; align-items: center; gap: 8px">
                  <span style="font-size: 12px; color: #475569">
                    合计 <b>{{ totalPvModuleCount }}</b> 块
                  </span>
                  <el-button type="primary" size="small" @click="applyPvModulesCalc">
                    应用 ({{ (totalPvModuleCount * normalizeModKw(pvModules.kwPerModule)).toFixed(2) }} kWp)
                  </el-button>
                </div>
              </div>
            </el-popover>
          </div>
        </el-form-item>
        <el-form-item label="基准曲线装机(kWp)">
          <el-input-number v-model="form.pvBaseCapRef" :min="1" :precision="2" controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-form-item label="变压器容量(kW)">
          <el-input-number v-model="form.transformerPower" :min="1" :precision="1" controls-position="right" style="width: 100%" />
        </el-form-item>

        <el-form-item label="储能额定容量(kWh)">
          <el-input-number v-model="form.essMaxCapacity" :min="0" :precision="1" controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-form-item label="储能最小预留(kWh)">
          <el-input-number v-model="form.essMinReserve" :min="0" :precision="1" controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-form-item label="储能初始SOC(kWh)">
          <el-input-number v-model="form.essInitSocKwh" :min="0" :precision="1" controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-form-item label="最大充/放功率(kW)">
          <div class="pair-inputs">
            <el-input-number v-model="form.essMaxChargePower" :min="0" :precision="1" :controls="false" style="flex: 1; min-width: 0" />
            <span class="pair-sep">/</span>
            <el-input-number v-model="form.essMaxDischargePower" :min="0" :precision="1" :controls="false" style="flex: 1; min-width: 0" />
          </div>
        </el-form-item>

        <el-form-item label="充/放效率">
          <div class="pair-inputs">
            <el-input-number v-model="form.essChargeEff" :min="0.1" :max="1" :step="0.01" :precision="2" :controls="false" style="flex: 1; min-width: 0" />
            <span class="pair-sep">/</span>
            <el-input-number v-model="form.essDischargeEff" :min="0.1" :max="1" :step="0.01" :precision="2" :controls="false" style="flex: 1; min-width: 0" />
          </div>
        </el-form-item>
        <el-form-item label="分账计费口径">
          <el-select v-model="form.accountingMode" style="width: 100%" @change="onAccountingModeChange">
            <el-option label="标准边际归因（推荐·无重复计费）" value="MARGINAL" />
            <el-option label="内部转结模式（扣光伏充电）" value="EXCEL_TRANSFER" />
            <el-option label="原8760对照（含余电重复项）" value="EXCEL_8760_GROSS" />
          </el-select>
        </el-form-item>
        <el-form-item label="电价计费模式">
          <el-select v-model="tariffConfig.pricingMode" style="width: 100%">
            <el-option label="分时电价 (10kV)" value="TOU" />
            <el-option label="固定电价 (学校等)" value="FIXED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="tariffConfig.pricingMode === 'FIXED'" label="固定电价(元/kWh)">
          <el-input-number v-model="tariffConfig.fixedPrice" :min="0" :step="0.01" :precision="4" controls-position="right" style="width: 100%" />
        </el-form-item>
      </el-form>

          <!-- 多源负荷输入切换区 -->
          <div class="section-subhead" style="margin-top: 18px">多源负荷与光伏基准输入配置（上传数据自动按类别归档）</div>
          <el-row :gutter="14">
            <!-- D列 日常基础负荷 -->
            <el-col :xs="24" :md="12" :lg="6">
              <div class="source-box">
                <div class="source-title">
                  <span>D列 · 日常基础负荷</span>
                  <div style="display: flex; gap: 6px">
                    <el-button v-if="authStore.canNavigate('/loadsim/simulation-8760', 'loadsim:sim:list')" link type="primary" size="small" @click="$router.push('/loadsim/simulation-8760')">
                      8760模拟 →
                    </el-button>
                    <el-button v-if="authStore.canNavigate('/loadsim/raw-import', 'loadsim:raw:list')" link type="info" size="small" @click="$router.push('/loadsim/raw-import')">
                      负荷库 →
                    </el-button>
                  </div>
                </div>
                <el-select v-model="form.baseLoadSource.sourceMode" :disabled="!canEditPvStorage" style="width: 100%; margin-bottom: 8px">
                  <el-option label="系统 8760 模拟 / 电力负荷库 (EXISTING_SERVICE)" value="EXISTING_SERVICE" />
                  <el-option label="手动上传并归档至电力库 (FILE_UPLOAD)" value="FILE_UPLOAD" />
                  <el-option label="内置典型办公负荷兜底 (BUILTIN_STRATEGY)" value="BUILTIN_STRATEGY" />
                  <el-option label="置零占位 (PENDING_ZERO)" value="PENDING_ZERO" />
                </el-select>
                <div v-if="form.baseLoadSource.sourceMode === 'EXISTING_SERVICE'" style="margin-bottom: 8px">
                  <el-select
                    v-if="projectSimTasks.length > 0"
                    v-model="form.baseLoadSource.simTaskId"
                    :disabled="!canEditPvStorage"
                    clearable
                    size="small"
                    placeholder="自动匹配最新 8760 任务"
                    style="width: 100%"
                  >
                    <el-option
                      v-for="t in projectSimTasks"
                      :key="t.taskId"
                      :label="`#${t.taskId} | ${t.simYear}年 · ${(Number(t.totalActiveEnergy || 0) / 10000).toFixed(1)}万kWh (${formatSimAlgoShort(t.algorithmCode)})`"
                      :value="t.taskId"
                    />
                  </el-select>
                  <div v-else style="font-size: 11px; color: #909399">
                    暂无 8760 模拟任务，可前往「8760小时时序模拟」生成（无24h曲线也支持分月账单冷启动）
                  </div>
                </div>
                <div class="source-sub">
                  <span>缩放系数：</span>
                  <el-input-number
                    v-model="form.baseLoadSource.scaleFactor"
                    :disabled="!canEditPvStorage"
                    :min="0"
                    :step="0.1"
                    :precision="4"
                    size="small"
                    style="width: 105px"
                  />
                  <el-button
                    v-if="canEditPvStorage && form.baseLoadSource.sourceMode === 'FILE_UPLOAD'"
                    type="primary"
                    link
                    size="small"
                    @click="openImportDialog('BASE_LOAD')"
                  >
                    上传归档 ({{ form.baseLoadSource.customSeries?.length || 0 }}点)
                  </el-button>
                </div>
              </div>
            </el-col>

            <!-- E列 热泵运行负荷 -->
            <el-col :xs="24" :md="12" :lg="6">
              <div class="source-box">
                <div class="source-title">
                  <span>E列 · 热泵运行负荷</span>
                  <div style="display: flex; gap: 6px">
                    <el-button v-if="authStore.canNavigate('/heatpump/data-manage', 'loadsim:heatpump:view')" link type="danger" size="small" @click="$router.push('/heatpump/data-manage')">
                      热泵库 →
                    </el-button>
                    <el-button v-if="authStore.canNavigate('/heatpump/strategy-calc', 'loadsim:heatpump:view')" link type="warning" size="small" @click="$router.push('/heatpump/strategy-calc')">
                      热泵策略 →
                    </el-button>
                  </div>
                </div>
                <el-select
                  v-model="form.heatPumpSource.sourceMode"
                  :disabled="!canEditPvStorage"
                  style="width: 100%; margin-bottom: 8px"
                  @change="onHeatPumpModeChange"
                >
                  <el-option label="对接热泵负荷库(8760) / 热泵策略 (EXISTING_SERVICE)" value="EXISTING_SERVICE" />
                  <el-option label="内置 12 时段供暖制冷策略 (BUILTIN_STRATEGY)" value="BUILTIN_STRATEGY" />
                  <el-option label="手动上传并归档至热泵库 (FILE_UPLOAD)" value="FILE_UPLOAD" />
                  <el-option label="无热泵/待开发置零 (PENDING_ZERO)" value="PENDING_ZERO" />
                </el-select>
                <div v-if="form.heatPumpSource.sourceMode === 'EXISTING_SERVICE'" style="margin-bottom: 8px">
                  <el-select
                    v-if="heatPumpDatasets.length > 0"
                    v-model="form.heatPumpSource.datasetId"
                    :disabled="!canEditPvStorage"
                    size="small"
                    placeholder="自动使用项目默认热泵曲线"
                    clearable
                    style="width: 100%"
                  >
                    <el-option
                      v-for="ds in heatPumpDatasets"
                      :key="ds.datasetId"
                      :label="`${ds.isDefault === 1 ? '[默认] ' : ''}${ds.datasetName} (${ds.pointCount}h · ${(Number(ds.totalEnergyKwh || 0) / 10000).toFixed(1)}万kWh)`"
                      :value="ds.datasetId"
                    />
                  </el-select>
                  <div v-else style="font-size: 11px; color: #909399">
                    {{ heatPumpSummary?.strategyExists ? '热泵库无独立曲线，自动复用项目已保存的 12 时段热泵策略（未来可直接接入热泵 8760 模拟）' : '暂无热泵 8760 数据集或策略，可前往热泵改造模块配置或上传' }}
                  </div>
                </div>
                <div class="source-sub">
                  <span>缩放系数：</span>
                  <el-input-number
                    v-model="form.heatPumpSource.scaleFactor"
                    :disabled="!canEditPvStorage"
                    :min="0"
                    :step="0.1"
                    :precision="4"
                    size="small"
                    style="width: 105px"
                  />
                  <el-button
                    v-if="canEditPvStorage && form.heatPumpSource.sourceMode === 'FILE_UPLOAD'"
                    type="primary"
                    link
                    size="small"
                    @click="openImportDialog('HEAT_PUMP_LOAD')"
                  >
                    上传归档 ({{ form.heatPumpSource.customSeries?.length || 0 }}点)
                  </el-button>
                </div>
              </div>
            </el-col>

            <!-- AE列 光伏基准出力 -->
            <el-col :xs="24" :md="12" :lg="6">
              <div class="source-box">
                <div class="source-title">
                  <span>AE列 · 光伏基准出力 ({{ form.pvBaseCapRef }}kWp)</span>
                  <div style="display: flex; gap: 6px">
                    <el-button v-if="authStore.canNavigate('/pv/generation-estimate', 'loadsim:pvestimate:view')" link type="primary" size="small" @click="$router.push('/pv/generation-estimate')">
                      发电测算 →
                    </el-button>
                    <el-button v-if="authStore.canNavigate('/pv/baseline-data', 'loadsim:pvdata:view')" link type="warning" size="small" @click="$router.push('/pv/baseline-data')">
                      出力库 →
                    </el-button>
                  </div>
                </div>
                <el-select
                  v-model="form.pvBaselineSource.sourceMode"
                  :disabled="!canEditPvStorage"
                  style="width: 100%; margin-bottom: 8px"
                  @change="onPvBaselineModeChange"
                >
                  <el-option label="对接光伏 8760 出力库 / pvlib 测算 (EXISTING_SERVICE)" value="EXISTING_SERVICE" />
                  <el-option label="手动上传并归档至光伏库 (FILE_UPLOAD)" value="FILE_UPLOAD" />
                  <el-option label="内置典型全年辐照兜底 (BUILTIN_STRATEGY)" value="BUILTIN_STRATEGY" />
                  <el-option label="无光伏置零 (PENDING_ZERO)" value="PENDING_ZERO" />
                </el-select>
                <div v-if="form.pvBaselineSource.sourceMode === 'EXISTING_SERVICE'" style="margin-bottom: 8px">
                  <el-select
                    v-if="pvBaselineDatasets.length > 0"
                    v-model="form.pvBaselineSource.datasetId"
                    :disabled="!canEditPvStorage"
                    size="small"
                    placeholder="自动使用项目默认光伏基准曲线"
                    clearable
                    style="width: 100%"
                    @change="onPvBaselineDatasetChange"
                  >
                    <el-option
                      v-for="ds in pvBaselineDatasets"
                      :key="ds.datasetId"
                      :label="`${ds.isDefault === 1 ? '[默认] ' : ''}${ds.datasetName} (${Number(ds.referenceCapKw || 187).toFixed(1)}kWp · ${ds.pointCount}h)`"
                      :value="ds.datasetId"
                    />
                  </el-select>
                  <div v-else style="font-size: 11px; color: #909399">
                    暂无已保存光伏 8760 基准曲线，可在「光伏发电量计算」一键同步或前往「光伏出力库」上传
                  </div>
                </div>
                <div class="source-sub">
                  <span>缩放系数：</span>
                  <el-input-number
                    v-model="form.pvBaselineSource.scaleFactor"
                    :disabled="!canEditPvStorage"
                    :min="0"
                    :step="0.1"
                    :precision="4"
                    size="small"
                    style="width: 105px"
                  />
                  <el-button
                    v-if="canEditPvStorage && form.pvBaselineSource.sourceMode === 'FILE_UPLOAD'"
                    type="primary"
                    link
                    size="small"
                    @click="openImportDialog('PV_BASELINE')"
                  >
                    上传归档 ({{ form.pvBaselineSource.customSeries?.length || 0 }}点)
                  </el-button>
                </div>
                <!-- 光伏基准等效时长核验条 -->
                <div class="pv-equiv-bar">
                  <div class="equiv-main">
                    <span class="equiv-title">
                      <el-icon style="vertical-align: -1px; margin-right: 2px"><Sunny /></el-icon>
                      基准等效时长：
                    </span>
                    <b class="equiv-hours">{{ pvBaselineEquivInfo.text }}</b>
                  </div>
                  <el-tooltip :content="pvBaselineEquivInfo.desc" placement="top">
                    <el-tag :type="pvBaselineEquivInfo.tagType" size="small" effect="plain" class="equiv-tag">
                      {{ pvBaselineEquivInfo.tagText }}
                    </el-tag>
                  </el-tooltip>
                </div>
              </div>
            </el-col>

            <!-- F列 其他扩展负荷 -->
            <el-col :xs="24" :md="12" :lg="6">
              <div class="source-box">
                <div class="source-title">
                  <span>F列 · 其他扩展负荷 ({{ form.otherLoadSources.length }} 项)</span>
                  <el-button v-if="canEditPvStorage" type="primary" link size="small" @click="addOtherLoadSource">
                    <el-icon><Plus /></el-icon> 挂载扩展负荷
                  </el-button>
                </div>
                <div v-if="form.otherLoadSources.length === 0" class="empty-ext-hint">
                  当前未挂载充电桩/冷站/二期设备，F列默认置零 (0 kW)。上传数据自动归入电力负荷库。
                </div>
                <div v-else class="ext-list">
                  <div v-for="(ext, idx) in form.otherLoadSources" :key="idx" class="ext-item">
                    <el-switch v-model="ext.enabled" :disabled="!canEditPvStorage" size="small" />
                    <el-input v-model="ext.name" :disabled="!canEditPvStorage" size="small" style="width: 90px" placeholder="负荷名称" />
                    <el-input-number
                      v-model="ext.scaleFactor"
                      :disabled="!canEditPvStorage"
                      :min="0"
                      :step="0.1"
                      :precision="4"
                      :controls="false"
                      size="small"
                      style="width: 64px"
                      title="缩放系数"
                    />
                    <el-button v-if="canEditPvStorage" link type="warning" size="small" @click="openOtherCurveDialog(idx)">
                      24h曲线
                    </el-button>
                    <el-button v-if="canEditPvStorage" link type="primary" size="small" @click="openImportDialog('OTHER_LOAD', idx)">
                      {{ ext.customSeries?.length ? `${ext.customSeries.length}点` : '上传' }}
                    </el-button>
                    <el-button v-if="canEditPvStorage" link type="danger" size="small" @click="form.otherLoadSources.splice(idx, 1)">删除</el-button>
                  </div>
                </div>
              </div>
            </el-col>
          </el-row>
    </el-card>

    <!-- 2. 统一工业遥测 KPI 看板（6 指标） -->
    <KpiMetricStrip :items="pvKpiItems" :columns="6" style="margin-top: 16px">
      <template #label-pvRev>
        <el-button link type="primary" size="small" style="padding: 0; height: auto" @click="showExtrapolatedPvRev = !showExtrapolatedPvRev">
          {{ showExtrapolatedPvRev ? '切回8760' : '切至365外推' }}
        </el-button>
      </template>
      <template #sub-pvRev>
        <el-tooltip placement="bottom">
          <template #content>
            <div style="line-height: 1.65">
              <div>按总发电单价 = ¥{{ fmtNum(activePvRev) }} ÷ {{ fmtNum(kpi.totalPvGenKwh) }} kWh = {{ activePvPriceByGen.toFixed(4) }} 元/kWh</div>
              <div>按实际消纳单价 = ¥{{ fmtNum(activePvRev) }} ÷ {{ fmtNum(pvConsumedKwh) }} kWh = {{ activePvPriceByConsumed.toFixed(4) }} 元/kWh</div>
              <div>无弃电理论单价（100%自用）= {{ pvFullUsePrice.toFixed(4) }} 元/kWh</div>
              <div v-if="showExtrapolatedPvRev">当前分子采用样本日×节假日 365 天外推光伏收益</div>
            </div>
          </template>
          <span class="kpi-price-tip">
            发电 <b class="text-danger">{{ activePvPriceByGen.toFixed(4) }}</b> / 消纳 <b>{{ activePvPriceByConsumed.toFixed(4) }}</b> 元/kWh<template v-if="showExtrapolatedPvRev">（外推）</template>
          </span>
        </el-tooltip>
      </template>
      <template #sub-ess>
        <span>
          谷网充 {{ fmtNum(kpi.totalGridToEssKwh || 0) }} kWh ·
          超载 <b :style="{ color: kpi.overloadHours > 0 ? 'var(--es-danger-deep)' : 'var(--es-success-deep)' }">{{ kpi.overloadHours || 0 }}h</b>
        </span>
      </template>
    </KpiMetricStrip>

    <!-- 实省电费总账与光储分账对账条 -->
    <div v-if="simResult" class="bill-ledger-strip">
      <div class="ledger-main">
        <span class="es-dot-badge is-success">实省电费总账</span>
        <span>
          无光储基准 <b>¥{{ fmtNum(kpi.baselineGridCostYuan) }}</b>
          − 实付电网 <b>¥{{ fmtNum(kpi.actualGridCostYuan) }}</b>
          = <b class="ledger-highlight">¥{{ fmtNum(showExtrapolatedPvRev ? (simResult?.extrapolation365?.annualExtrapolatedActualSaved || 0) : kpi.actualTotalSavingsYuan) }}</b>
          <small style="color: #64748b">（8760 节省率 {{ (kpi.billSavingsRate || 0).toFixed(2) }}%）</small>
        </span>
        <span class="linkage-divider">|</span>
        <span>
          光储分账合计 <b>¥{{ fmtNum(kpi.combinedAccountedRevenueYuan) }}</b>
          <span
            class="es-dot-badge"
            :class="Math.abs(kpi.accountingOverlapDeltaYuan || 0) < 0.01 ? 'is-success' : 'is-warning'"
            style="margin-left: 6px"
          >
            {{ Math.abs(kpi.accountingOverlapDeltaYuan || 0) < 0.01
              ? '账目齐平（差额 0.00）'
              : `含余电重复项 +¥${fmtNum(kpi.accountingOverlapDeltaYuan)}` }}
          </span>
        </span>
        <span class="linkage-divider">|</span>
        <span>
          单价：发电 <b class="text-danger">{{ activePvPriceByGen.toFixed(4) }}</b> ·
          消纳 <b>{{ activePvPriceByConsumed.toFixed(4) }}</b> 元/kWh
        </span>
      </div>
      <el-button link type="primary" size="small" @click="jumpToFormulaTab">
        查看计算过程与口径说明 →
      </el-button>
    </div>

    <!-- 3. 可视化图表区 (ECharts 5) -->
    <el-row :gutter="16" style="margin-top: 16px">
      <el-col :xs="24" :lg="14">
        <el-card shadow="never">
          <template #header>
            <div class="card-header">
              <span>源-网-荷-储功率平衡曲线</span>
              <el-radio-group v-model="balanceChartMode" size="small" @change="renderBalanceChart">
                <el-radio-button label="TYPICAL_24H">典型日 24h 功率平衡 (kW)</el-radio-button>
                <el-radio-button label="MONTHLY">1~12 月电量对比 (kWh)</el-radio-button>
              </el-radio-group>
            </div>
          </template>
          <div ref="balanceChartRef" style="height: 360px; width: 100%"></div>
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="10">
        <el-card shadow="never">
          <template #header>
            <div class="card-header">
              <span>储能 SOC (U列) 与分时电价 (C列) 联动曲线</span>
              <el-tag size="small" type="info">典型日 24 小时均值</el-tag>
            </div>
          </template>
          <div ref="socTariffChartRef" style="height: 360px; width: 100%"></div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" style="margin-top: 16px">
      <el-col :xs="24" :lg="12">
        <el-card shadow="never">
          <template #header>
            <span>1~12 月「工作日 vs 非工作日」日均光伏收益对比 (元/天)</span>
          </template>
          <div ref="workdayBarChartRef" style="height: 300px; width: 100%"></div>
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="12">
        <el-card shadow="never">
          <template #header>
            <span>{{ form.simYear }} 全年 365 天光伏收益日历热力图 (元/天)</span>
          </template>
          <div ref="heatmapChartRef" style="height: 300px; width: 100%"></div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 4. 底部多 Tab 数据明细与可配置规则表 -->
    <div ref="tabsSectionRef">
    <el-card shadow="never" style="margin-top: 16px">
      <el-tabs v-model="activeTab">
        <!-- Tab 1: 8760 逐时仿真明细表 (25列 A~Y) -->
        <el-tab-pane label="8760 逐时仿真明细表 (A~Y 25列)" name="hourly">
          <el-table :data="simResult?.hourlyRows || []" stripe size="small" max-height="460" v-loading="simulating">
            <el-table-column prop="timestamp" label="A_时间戳" width="155" fixed />
            <el-table-column prop="periodType" label="B_时段" width="65" />
            <el-table-column prop="tariff" label="C_电价" width="85" :formatter="(_, __, v) => v?.toFixed(4)" />
            <el-table-column prop="baseLoad" label="D_基础负荷" width="95" :formatter="fmtCol2" />
            <el-table-column prop="heatPumpLoad" label="E_热泵负荷" width="95" :formatter="fmtCol2" />
            <el-table-column prop="otherLoad" label="F_其他负荷" width="95" :formatter="fmtCol2" />
            <el-table-column prop="totalLoad" label="G_总负荷" width="95" :formatter="fmtCol2" />
            <el-table-column prop="overload" label="H_超载" width="65">
              <template #default="{ row }">
                <el-tag size="small" :type="row.overload ? 'danger' : 'info'">{{ row.overload ? '是' : '否' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="pvPower" label="I_光伏发电" width="95" :formatter="fmtCol2" />
            <el-table-column prop="overloadPower" label="J_超载功率" width="95" :formatter="fmtCol2" />
            <el-table-column prop="pvDirectToLoad" label="K_光伏直供" width="95" :formatter="fmtCol2" />
            <el-table-column prop="pvSurplus" label="L_光伏余电" width="95" :formatter="fmtCol2" />
            <el-table-column prop="pvToEssCharge" label="M_余电充储" width="95" :formatter="fmtCol2" />
            <el-table-column prop="pvCurtailment" label="N_光伏弃电" width="95" :formatter="fmtCol2" />
            <el-table-column prop="netLoadAfterPv" label="O_净负荷" width="95" :formatter="fmtCol2" />
            <el-table-column prop="overloadEssDischarge" label="P_削峰放电" width="95" :formatter="fmtCol2" />
            <el-table-column prop="peakArbitrageEssDischarge" label="Q_套利放电" width="95" :formatter="fmtCol2" />
            <el-table-column prop="transformerMargin" label="R_变压富余" width="95" :formatter="fmtCol2" />
            <el-table-column prop="gridToEssCharge" label="S_谷网充储" width="95" :formatter="fmtCol2" />
            <el-table-column prop="totalEssCharge" label="T_储能总充" width="95" :formatter="fmtCol2" />
            <el-table-column prop="currentSocKwh" label="U_初电量SOC" width="100" :formatter="fmtCol2" />
            <el-table-column prop="gridActualSupply" label="V_电网供电" width="95" :formatter="fmtCol2" />
            <el-table-column prop="powerShortage" label="W_缺电功率" width="95" :formatter="fmtCol2" />
            <el-table-column prop="essHourlyRevenue" label="X_储能收益" width="95" :formatter="fmtCol2" />
            <el-table-column prop="evChargerAvailablePower" label="Y_充电桩余量" width="105" :formatter="fmtCol2" />
            <el-table-column prop="pvHourlyRevenue" label="光伏收益(元)" width="100" :formatter="fmtCol2" />
            <el-table-column label="光伏计算单价(元/kWh)" width="135">
              <template #default="{ row }">
                {{ Number(row.pvPower) > 1e-9 ? (Number(row.pvHourlyRevenue || 0) / Number(row.pvPower)).toFixed(4) : '0.0000' }}
              </template>
            </el-table-column>
            <el-table-column prop="baselineGridCostYuan" label="基准电费(元)" width="105" :formatter="fmtCol2" />
            <el-table-column prop="actualGridCostYuan" label="实付电费(元)" width="105" :formatter="fmtCol2" />
            <el-table-column prop="actualBillSavedYuan" label="实省总账(元)" width="105" :formatter="fmtCol2" />
          </el-table>
          <div style="margin-top: 12px; display: flex; justify-content: flex-end">
            <el-pagination
              v-model:current-page="form.pageNum"
              v-model:page-size="form.pageSize"
              :page-sizes="[24, 50, 100, 200]"
              layout="total, sizes, prev, pager, next"
              :total="simResult?.totalHourlyCount || 0"
              @current-change="runSimulation(false)"
              @size-change="runSimulation(false)"
            />
          </div>
        </el-tab-pane>

        <!-- Tab 2: 全年 365 天光伏/储能收益外推表 -->
        <el-tab-pane label="全年 365 天光伏/储能收益外推表" name="extrapolation" lazy>
          <el-alert
            type="info"
            :closable="false"
            style="margin-bottom: 12px"
            :title="`引擎二外推汇总：样本天数 ${simResult?.extrapolation365?.sampleDayCount || 0} 天 → 映射全年 365 天光伏外推总收益 ¥${fmtNum(simResult?.extrapolation365?.annualExtrapolatedPvRev || 0)}，储能外推总收益 ¥${fmtNum(simResult?.extrapolation365?.annualExtrapolatedEssRev || 0)}（光伏计算单价：按总发电 ${((Number(kpi.totalPvGenKwh) || 0) > 1e-9 ? (Number(simResult?.extrapolation365?.annualExtrapolatedPvRev || 0) / Number(kpi.totalPvGenKwh)) : 0).toFixed(4)} / 按消纳 ${(pvConsumedKwh > 1e-9 ? (Number(simResult?.extrapolation365?.annualExtrapolatedPvRev || 0) / pvConsumedKwh) : 0).toFixed(4)} 元/kWh）`"
          />
          <el-table :data="simResult?.extrapolation365?.monthlyMatrix || []" stripe size="small">
            <el-table-column prop="month" label="月份" width="75" :formatter="(_, __, v) => v + '月'" />
            <el-table-column prop="workdaySampleCount" label="样本工作日" width="95" />
            <el-table-column prop="nonWorkdaySampleCount" label="样本非工作日" width="110" />
            <el-table-column prop="calendarWorkdayCount" label="全年工作日" width="95" />
            <el-table-column prop="calendarNonWorkdayCount" label="全年非工作日" width="110" />
            <el-table-column prop="workdayAvgPvRev" label="工作日日均光伏收益(元)" :formatter="fmtCol2" />
            <el-table-column prop="nonWorkdayAvgPvRev" label="非工作日日均光伏收益(元)" :formatter="fmtCol2" />
            <el-table-column prop="monthTotalPvRev" label="月外推光伏总收益(元)" :formatter="fmtCol2" />
            <el-table-column prop="monthTotalEssRev" label="月外推储能总收益(元)" :formatter="fmtCol2" />
          </el-table>
        </el-tab-pane>

        <!-- Tab 3: 热泵 12 时段运行策略与全年电费表 (可配置) -->
        <el-tab-pane label="热泵 12 时段策略与全年电费 (可配置)" name="heatpump" lazy>
          <el-alert
            v-if="form.heatPumpSource.sourceMode !== 'BUILTIN_STRATEGY'"
            type="warning"
            :closable="false"
            style="margin-bottom: 10px"
            :title="`提示：当前 E列热泵数据源为【${form.heatPumpSource.sourceMode}】，下表仅预览内置 12 时段策略能耗，主仿真按所选数据源计算。`"
          />
          <div style="display: flex; align-items: center; gap: 16px; margin-bottom: 12px; flex-wrap: wrap">
            <span>水泵基础功率 (kW)：<el-input-number v-model="hpConfig.pumpBasePower" :disabled="!canEditPvStorage" :min="0" :precision="1" size="small" /></span>
            <span>单台热泵功率 (kW)：<el-input-number v-model="hpConfig.unitPower" :disabled="!canEditPvStorage" :min="0" :precision="1" size="small" /></span>
            <el-button v-if="canEditPvStorage" type="primary" size="small" @click="runSimulation(true)">应用热泵参数并重算</el-button>
            <el-tag type="success">
              365天总耗电：{{ fmtNum(simResult?.heatPump365?.annualTotalKwh || 0) }} kWh ｜
              总电费：¥{{ fmtNum(simResult?.heatPump365?.annualTotalCostYuan || 0) }} ｜
              均价：{{ (simResult?.heatPump365?.avgPriceYuanPerKwh || 0).toFixed(6) }} 元/kWh
            </el-tag>
          </div>
          <el-table :data="simResult?.heatPump365?.periodSummaries || []" stripe size="small">
            <el-table-column prop="seq" label="序号" width="60" />
            <el-table-column prop="dateRange" label="日期区间" width="130" />
            <el-table-column prop="conditionName" label="工况说明" width="130" />
            <el-table-column prop="workdayDailyKwh" label="工作日日耗电(kWh)" :formatter="fmtCol2" />
            <el-table-column prop="nonWorkdayDailyKwh" label="非工作日日耗电(kWh)" :formatter="fmtCol2" />
            <el-table-column prop="daysCount" label="全年天数" width="90" />
            <el-table-column prop="totalKwh" label="区间总耗电(kWh)" :formatter="fmtCol2" />
            <el-table-column prop="totalCostYuan" label="区间总电费(元)" :formatter="fmtCol2" />
          </el-table>
        </el-tab-pane>

        <!-- Tab 4: 电价与节假日配置表 (支持分时电价 / 学校固定电价) -->
        <el-tab-pane label="电价与节假日配置 (可配置)" name="tariff" lazy>
          <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; flex-wrap: wrap; gap: 10px">
            <div style="display: flex; align-items: center; gap: 12px; flex-wrap: wrap">
              <el-radio-group v-model="tariffConfig.pricingMode" :disabled="!canEditPvStorage" size="small">
                <el-radio-button label="TOU">分时电价 (10kV)</el-radio-button>
                <el-radio-button label="FIXED">固定电价 (学校等适用)</el-radio-button>
              </el-radio-group>
              <span v-if="tariffConfig.pricingMode === 'FIXED'" style="font-size: 13px; color: var(--es-primary)">
                固定电价 (元/kWh)：
                <el-input-number v-model="tariffConfig.fixedPrice" :disabled="!canEditPvStorage" :min="0" :step="0.01" :precision="4" size="small" style="width: 130px" />
              </span>
              <span v-else style="font-size: 13px; color: #606266">
                直接修改下表电价后点击「应用电价重算」，节假日日历复用系统【工作日历与节假日】模块（国办发明电〔2025〕7号）。
              </span>
            </div>
            <div v-if="canEditPvStorage">
              <el-button size="small" @click="resetDefaultConfigs">恢复默认电价</el-button>
              <el-button type="primary" size="small" @click="runSimulation(true)">应用电价重算</el-button>
            </div>
          </div>
          <el-alert
            v-if="tariffConfig.pricingMode === 'FIXED'"
            type="info"
            :closable="false"
            style="margin-bottom: 12px"
            :title="`当前为「固定电价」模式（${Number(tariffConfig.fixedPrice || 0).toFixed(4)} 元/kWh，适用于学校等不执行分时电价的单位）：全天 8760 小时按统一固定电价计费，储能仅执行光伏余电消纳与超载削峰，不触发峰谷套利充放电。`"
          />
          <div v-else>
            <div class="tou-schedule-strip">
              <div class="tou-season-row">
                <span class="tou-season-label">大风季 (1~5, 9~12月)：</span>
                <div class="tou-hours-wrap">
                  <el-tag
                    v-for="(fl, h) in effectiveHighWindFlags"
                    :key="'hw-' + h"
                    size="small"
                    :type="flagMeta(fl).type"
                    effect="light"
                    class="tou-hour-tag"
                  >
                    {{ String(h).padStart(2, '0') }}:{{ flagMeta(fl).label }}
                  </el-tag>
                </div>
              </div>
              <div class="tou-season-row">
                <span class="tou-season-label">小风季 (6~8月)：</span>
                <div class="tou-hours-wrap">
                  <el-tag
                    v-for="(fl, h) in effectiveLowWindFlags"
                    :key="'lw-' + h"
                    size="small"
                    :type="flagMeta(fl).type"
                    effect="light"
                    class="tou-hour-tag"
                  >
                    {{ String(h).padStart(2, '0') }}:{{ flagMeta(fl).label }}
                  </el-tag>
                </div>
              </div>
            </div>
            <el-table :data="tariffConfig.monthlyPrices" stripe size="small">
              <el-table-column prop="month" label="月份" width="75" :formatter="(_, __, v) => v + '月'" />
              <el-table-column prop="seasonName" label="所属风季" width="95" />
              <el-table-column label="尖峰 (2)">
                <template #default="{ row }">
                  <el-input-number v-if="row.sharpPrice !== null" v-model="row.sharpPrice" :disabled="!canEditPvStorage" :step="0.01" :precision="6" size="small" style="width: 130px" />
                  <span v-else style="color: #909399">-</span>
                </template>
              </el-table-column>
              <el-table-column label="峰 (1)">
                <template #default="{ row }">
                  <el-input-number v-model="row.peakPrice" :disabled="!canEditPvStorage" :step="0.01" :precision="6" size="small" style="width: 130px" />
                </template>
              </el-table-column>
              <el-table-column label="平 (0)">
                <template #default="{ row }">
                  <el-input-number v-model="row.flatPrice" :disabled="!canEditPvStorage" :step="0.01" :precision="6" size="small" style="width: 130px" />
                </template>
              </el-table-column>
              <el-table-column label="谷 (-1)">
                <template #default="{ row }">
                  <el-input-number v-model="row.valleyPrice" :disabled="!canEditPvStorage" :step="0.01" :precision="6" size="small" style="width: 130px" />
                </template>
              </el-table-column>
              <el-table-column label="深谷 (-2)">
                <template #default="{ row }">
                  <el-input-number v-if="row.deepValleyPrice !== null" v-model="row.deepValleyPrice" :disabled="!canEditPvStorage" :step="0.01" :precision="6" size="small" style="width: 130px" />
                  <span v-else style="color: #909399">-</span>
                </template>
              </el-table-column>
            </el-table>
          </div>
        </el-tab-pane>

        <!-- Tab 5: 计算过程与计费口径说明 -->
        <el-tab-pane label="计算过程与计费口径说明" name="formulaGuide" lazy>
          <el-empty v-if="!simResult" description="请先执行 8760 光储荷仿真，系统将结合本次测算实时数据展示完整计算过程。" />
          <div v-else class="formula-guide-wrap">
            <!-- 1. 当前采用的口径与三种口径对比 -->
            <el-alert
              type="success"
              :closable="false"
              style="margin-bottom: 14px"
              :title="`当前采用：【${billingBreakdown.accountingModeLabel || '标准边际归因口径'}】 ｜ 电价模式：【${billingBreakdown.pricingModeLabel || '分时电价'}】`"
            />

            <div class="guide-section-title">一、光伏与储能分账口径对比说明</div>
            <el-table :data="accountingModeCompareRows" size="small" style="margin-bottom: 16px">
              <el-table-column prop="label" label="计费口径" width="210">
                <template #default="{ row }">
                  <span style="font-weight: 600">{{ row.label }}</span>
                  <el-tag v-if="row.code === (kpi.accountingMode || 'MARGINAL')" size="small" type="success" effect="dark" style="margin-left: 6px">当前</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="pvFormula" label="光伏收益公式" min-width="180" />
              <el-table-column prop="essFormula" label="储能净收益公式" min-width="210" />
              <el-table-column prop="sumFormula" label="光储合计 vs 实省总账" min-width="190" />
              <el-table-column prop="desc" label="适用场景与说明" min-width="250" />
            </el-table>

            <!-- 2. 本次测算能量流动与实省电费总账四步推导 -->
            <div class="guide-section-title">二、本次测算能量守恒与「实省电费总账」计算过程（代入本次真实数值）</div>
            <el-row :gutter="14" style="margin-bottom: 16px">
              <el-col :xs="24" :lg="12">
                <div class="formula-step-card">
                  <div class="step-badge">步骤 1 · 光伏产出、负荷消纳与储能能量平衡</div>
                  <ul class="calc-list">
                    <li>
                      <b>全年总负荷 G</b> = 基础负荷 D (<code>{{ fmtNum(kpi.totalBaseLoadKwh) }}</code>)
                      + 热泵 E (<code>{{ fmtNum(kpi.totalHeatPumpKwh) }}</code>)
                      + 其他 F (<code>{{ fmtNum(kpi.totalOtherLoadKwh) }}</code>)
                      = <b>{{ fmtNum(kpi.totalLoadKwh) }} kWh</b>
                    </li>
                    <li>
                      <b>光伏总发电 I</b> = <code>{{ fmtNum(kpi.totalPvGenKwh) }} kWh</code>
                      <span style="font-size: 12px; color: #64748b; margin-left: 4px">
                        (实际装机等效时长: <b>{{ ((kpi.pvEquivalentHours ?? (kpi.totalPvGenKwh && form.pvInstalledCap ? kpi.totalPvGenKwh / form.pvInstalledCap : 0)) || 0).toFixed(1) }} h</b> ·
                        AE基准等效时长: <b>{{ pvBaselineEquivInfo.text }}</b>)
                      </span>
                      = 直供负荷 K (<code>{{ fmtNum(kpi.totalPvDirectKwh) }}</code>)
                      + 余电充储 M (<code>{{ fmtNum(kpi.totalPvToEssKwh ?? 0) }}</code>)
                      + 弃电量 N (<code>{{ fmtNum(kpi.totalPvCurtailmentKwh) }}</code>)；
                      实际消纳电量 Σ(I-O) = <b>{{ fmtNum(pvConsumedKwh) }} kWh</b>
                    </li>
                    <li>
                      <b>储能总充电 T</b> = 光伏余电充 M (<code>{{ fmtNum(kpi.totalPvToEssKwh ?? 0) }}</code>)
                      + 低谷网充 S (<code>{{ fmtNum(kpi.totalGridToEssKwh ?? 0) }}</code>)
                      = <b>{{ fmtNum(kpi.totalEssChargeKwh) }} kWh</b>
                    </li>
                    <li>
                      <b>储能总放电 (P+Q)</b> = 超载削峰放 P (<code>{{ fmtNum(billingBreakdown.overloadDischargeKwh || 0) }}</code>)
                      + 高价套利放 Q (<code>{{ fmtNum(billingBreakdown.arbitrageDischargeKwh || 0) }}</code>)
                      = <b>{{ fmtNum(kpi.totalEssDischargeKwh) }} kWh</b>
                    </li>
                    <li>
                      <b>充放效率与SOC边界</b>：η_ch × η_dis = <code>{{ ((billingBreakdown.chargeEff || 0.95) * 100).toFixed(0) }}%</code> ×
                      <code>{{ ((billingBreakdown.dischargeEff || 0.92) * 100).toFixed(0) }}%</code> =
                      <code>{{ ((billingBreakdown.roundTripEfficiency || 0.874) * 100).toFixed(2) }}%</code>；
                      期初 <code>{{ fmtNum(billingBreakdown.initSocKwh || 0) }} kWh</code> → 期末
                      <code>{{ fmtNum(billingBreakdown.finalSocKwh || 0) }} kWh</code>
                      （净变化 {{ (billingBreakdown.socDeltaKwh || 0) >= 0 ? '+' : '' }}{{ fmtNum(billingBreakdown.socDeltaKwh || 0) }} kWh）
                    </li>
                  </ul>
                </div>
              </el-col>
              <el-col :xs="24" :lg="12">
                <div class="formula-step-card">
                  <div class="step-badge">步骤 2 · 电价、实省电费总账与光储分账对账</div>
                  <el-descriptions :column="1" border size="small">
                    <el-descriptions-item label="① 无光储基准应付电费 Σ(G × C)">
                      <b>¥{{ fmtNum(kpi.baselineGridCostYuan) }}</b> 元
                    </el-descriptions-item>
                    <el-descriptions-item label="② 有光储实付电网总电费 Σ(V × C)">
                      <b>¥{{ fmtNum(kpi.actualGridCostYuan) }}</b> 元
                      <span style="color: #64748b; font-size: 12px">
                        （含常规网购 ¥{{ fmtNum(kpi.totalNormalGridCostYuan) }} + 谷段充储能电费 ¥{{ fmtNum(kpi.gridEssChargeCostYuan) }}）
                      </span>
                    </el-descriptions-item>
                    <el-descriptions-item label="③ 项目实省电费总账 (① − ②)">
                      <b style="color: #16a34a; font-size: 15px">¥{{ fmtNum(kpi.actualTotalSavingsYuan) }}</b> 元
                      <span style="color: #64748b; font-size: 12px">（节省比例 {{ (kpi.billSavingsRate || 0).toFixed(2) }}%）</span>
                    </el-descriptions-item>
                    <el-descriptions-item label="④ 光伏全年分账收益">
                      <b style="color: #d97706">¥{{ fmtNum(kpi.totalPvRevenueYuan) }}</b> 元
                      <span style="color: #64748b; font-size: 12px">
                        （直供基准 K×C = ¥{{ fmtNum(kpi.pvDirectRevenueYuan) }}，余电充储折算 M×C = ¥{{ fmtNum(kpi.pvTransferToEssValueYuan) }}）
                      </span>
                    </el-descriptions-item>
                    <el-descriptions-item label="④-1 光伏收益单价核对（元/kWh）">
                      按总发电量 ΣY/ΣI：
                      <el-tooltip :content="`精确值：${pvPriceByGen.toFixed(6)} 元/kWh`" placement="top">
                        <b>{{ pvPriceByGen.toFixed(4) }}</b>
                      </el-tooltip>
                      ｜ 按实际消纳量 ΣY/Σ(I-O)：
                      <el-tooltip :content="`精确值：${pvPriceByConsumed.toFixed(6)} 元/kWh`" placement="top">
                        <b>{{ pvPriceByConsumed.toFixed(4) }}</b>
                      </el-tooltip>
                      ｜ 无弃电100%理论单价 Σ(I×C)/ΣI：
                      <el-tooltip :content="`精确值：${pvFullUsePrice.toFixed(6)} 元/kWh`" placement="top">
                        <b>{{ pvFullUsePrice.toFixed(4) }}</b>
                      </el-tooltip>
                      <span style="color: #64748b; font-size: 12px">（理论收益 ¥{{ fmtNum(kpi.pvTheoreticalFullUseRevenueYuan || 0) }}）</span>
                    </el-descriptions-item>
                    <el-descriptions-item label="⑤ 储能全年分账净收益">
                      <b style="color: #0284c7">¥{{ fmtNum(kpi.totalEssRevenueYuan) }}</b> 元
                      <span style="color: #64748b; font-size: 12px">
                        （放电毛收益 ¥{{ fmtNum(kpi.essDischargeValueYuan) }} − 低谷购电 ¥{{ fmtNum(kpi.gridEssChargeCostYuan) }}）
                      </span>
                    </el-descriptions-item>
                    <el-descriptions-item label="⑥ 分账合计 (④ + ⑤) 与总账差额">
                      <b>¥{{ fmtNum(kpi.combinedAccountedRevenueYuan) }}</b> 元 ｜ 差额：
                      <el-tag size="small" :type="Math.abs(kpi.accountingOverlapDeltaYuan || 0) < 0.01 ? 'success' : 'warning'">
                        {{ (kpi.accountingOverlapDeltaYuan || 0) >= 0 ? '+' : '' }}{{ fmtNum(kpi.accountingOverlapDeltaYuan) }} 元
                      </el-tag>
                    </el-descriptions-item>
                    <el-descriptions-item label="⑦ 样本日映射 365 天外推实省总账">
                      <b>¥{{ fmtNum(simResult?.extrapolation365?.annualExtrapolatedActualSaved || 0) }}</b> 元
                      <span style="color: #64748b; font-size: 12px">
                        （光伏外推 ¥{{ fmtNum(simResult?.extrapolation365?.annualExtrapolatedPvRev || 0) }} + 储能外推 ¥{{ fmtNum(simResult?.extrapolation365?.annualExtrapolatedEssRev || 0) }}）
                      </span>
                    </el-descriptions-item>
                  </el-descriptions>
                </div>
              </el-col>
            </el-row>

            <!-- 3. 典型小时实数代入验算 -->
            <div class="guide-section-title">三、典型小时实数代入计算过程（从本次仿真结果自动抽取代表时刻）</div>
            <el-table
              v-if="billingBreakdown.sampleSteps?.length"
              :data="billingBreakdown.sampleSteps"
              border
              size="small"
              style="margin-bottom: 16px"
            >
              <el-table-column prop="scenario" label="代表工况" width="205" />
              <el-table-column prop="timestamp" label="时刻" width="150" />
              <el-table-column prop="periodType" label="时段" width="60" align="center" />
              <el-table-column prop="tariff" label="电价C" width="75" :formatter="(_, __, v) => Number(v).toFixed(4)" />
              <el-table-column prop="totalLoad" label="总荷G" width="72" :formatter="fmtCol2" />
              <el-table-column prop="pvPower" label="光伏I" width="72" :formatter="fmtCol2" />
              <el-table-column prop="pvDirect" label="直供K" width="72" :formatter="fmtCol2" />
              <el-table-column prop="pvToEss" label="余充M" width="72" :formatter="fmtCol2" />
              <el-table-column prop="gridToEss" label="网充S" width="72" :formatter="fmtCol2" />
              <el-table-column label="放电P+Q" width="78">
                <template #default="{ row }">{{ fmtCol2(null, null, (row.overloadDis || 0) + (row.arbitrageDis || 0)) }}</template>
              </el-table-column>
              <el-table-column prop="gridSupply" label="网供V" width="72" :formatter="fmtCol2" />
              <el-table-column prop="formulaTrace" label="实数代入计算过程（元）" min-width="430" />
            </el-table>
            <el-alert
              v-else
              type="info"
              :closable="false"
              style="margin-bottom: 16px"
              title="本次仿真全时段光伏与储能充放功率均为 0，暂无充放典型小时样本。"
            />

            <!-- 4. 关键计算规则与字段口径说明 -->
            <div class="guide-section-title">四、核心计算规则与字段口径说明</div>
            <div class="accounting-notes-box">
              <div v-for="(note, idx) in (billingBreakdown.accountingNotes || [])" :key="idx" class="note-line">
                {{ note }}
              </div>
              <div v-if="!billingBreakdown.accountingNotes?.length" class="note-line">
                请重新执行 8760 光储荷仿真以生成详细规则校验说明。
              </div>
            </div>

            <el-table :data="columnFormulaRefRows" border size="small" style="margin-top: 12px">
              <el-table-column prop="col" label="字段 / 列号" width="150" />
              <el-table-column prop="name" label="名称" width="180" />
              <el-table-column prop="formula" label="精确计算公式与物理含义" min-width="420" />
            </el-table>
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>
    </div>

    <!-- 导入 Excel/CSV/粘贴文本弹窗（自动按分类归档至对应模块） -->
    <el-dialog v-model="importDialog.visible" :title="`导入并分类归档时序数据 (${importDialog.targetLabel})`" width="580px">
      <el-alert
        :title="`上传的数据在应用到本次光储测算的同时，将自动分类保存至【${importDialog.targetMenuHint}】二级菜单中并设为项目默认数据集`"
        type="success"
        :closable="false"
        show-icon
        style="margin-bottom: 12px"
      />
      <el-form label-width="115px" size="small" style="margin-bottom: 10px">
        <el-form-item label="归档数据集名称">
          <el-input v-model="importDialog.datasetName" placeholder="选填，默认使用文件名或分类名称" clearable />
        </el-form-item>
        <el-form-item label="功率单位">
          <el-tag type="success" effect="plain">统一为千瓦 (kW)</el-tag>
        </el-form-item>
      </el-form>
      <el-upload
        v-model:file-list="importDialog.fileList"
        :auto-upload="false"
        :limit="1"
        accept=".xlsx,.xls,.csv,.txt"
        :on-change="handleImportFileSelect"
        :on-remove="handleImportFileRemove"
      >
        <el-button type="primary" plain>选择 Excel / CSV 文件</el-button>
      </el-upload>
      <div style="margin: 12px 0 6px; font-size: 13px; color: #606266">或直接粘贴逐行/逗号分隔的功率数值：</div>
      <el-input
        v-model="importDialog.textContent"
        type="textarea"
        :rows="6"
        placeholder="每行一个数值（支持 8760 行或 24 点样本日数据，支持带时间戳列）"
      />
      <template #footer>
        <el-button @click="importDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="importDialog.loading" @click="submitImportSeries">
          解析应用并分类保存
        </el-button>
      </template>
    </el-dialog>

    <!-- F列扩展负荷 24 小时自定义曲线弹窗 -->
    <el-dialog v-model="otherCurveDialog.visible" :title="`24小时扩展负荷曲线设置 - ${otherCurveDialog.title}`" width="680px">
      <div style="margin-bottom: 10px; display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px">
        <span style="font-size: 13px; color: #606266">
          设置 00:00 ~ 23:00 工作日与非工作日典型功率 (kW)，应用后自动参与本次光储 8760 仿真。
        </span>
        <el-button size="small" @click="resetOtherCurveDialog">全部清零</el-button>
      </div>
      <el-table :data="otherCurveDialog.hourlyRows" border stripe size="small" max-height="380">
        <el-table-column prop="timeLabel" label="时段" width="90" align="center" />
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
      <template #footer>
        <el-button @click="otherCurveDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="applyOtherCurveDialog">应用曲线并重算</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onUnmounted, nextTick } from 'vue'
import echarts, { ENERGY_CHART_PALETTE, canInitChart, createChartResizeController } from '@/utils/echarts'
import { ElMessage } from 'element-plus'
import { Sunny, Cpu, Download, Plus, Delete, FolderChecked } from '@element-plus/icons-vue'
import { useRouter } from 'vue-router'
import { pvStorageApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { useViewport } from '@/composables/useViewport'
import { safeGetStorageItem, safeSetStorageItem } from '@/utils/storageUtils'
import PageHeader from '@/components/PageHeader.vue'
import KpiMetricStrip from '@/components/KpiMetricStrip.vue'

const router = useRouter()

const projectStore = useProjectStore()
const authStore = useAuthStore()
const { isPhone } = useViewport()
const canEditPvStorage = computed(() => authStore.hasPermi('loadsim:pvstorage:exec'))
const hasMoreToolbarActions = computed(
  () =>
    authStore.hasPermi('loadsim:pvstorage:export') ||
    authStore.canNavigate('/loadsim/tree-summary', 'loadsim:project:summary') ||
    authStore.canNavigate('/loadsim/rooftop-pv', 'loadsim:rooftop:view')
)

const configCollapsed = ref(false)
const simulating = ref(false)
const saving = ref(false)
const exporting = ref(false)
const hydrating = ref(false)
const hasInitialized = ref(false)
const showExtrapolatedPvRev = ref(false)
const balanceChartMode = ref('TYPICAL_24H')
const activeTab = ref('hourly')
const tabsSectionRef = ref(null)

const createDefaultPvAreas = () => [
  { id: 'canteen', name: '餐厅', count: 99 },
  { id: 'building', name: '大楼', count: 135 },
  { id: 'meeting', name: '会商', count: 48 }
]

const pvModules = reactive({
  areas: createDefaultPvAreas(),
  kwPerModule: 0.663
})

const totalPvModuleCount = computed(() => {
  return (pvModules.areas || []).reduce((sum, a) => sum + (Number(a?.count) || 0), 0)
})

const addPvModuleArea = () => {
  const nextIdx = (pvModules.areas?.length || 0) + 1
  pvModules.areas.push({
    id: `area_${Date.now()}_${nextIdx}`,
    name: `区域${nextIdx}`,
    count: 0
  })
}

const removePvModuleArea = (idx) => {
  if (!Array.isArray(pvModules.areas) || pvModules.areas.length <= 1) return
  pvModules.areas.splice(idx, 1)
}

const normalizeModKw = (val) => {
  const n = Number(val)
  if (!Number.isFinite(n) || n <= 0) return 0.65
  return n > 15 ? Number((n / 1000).toFixed(3)) : Number(n.toFixed(3))
}

const fmtModKw = (val) => normalizeModKw(val).toFixed(3).replace(/\.?0+$/, '')

const form = reactive({
  projectId: 1,
  simYear: 2026,
  essMaxCapacity: 0.0,
  essMinReserve: 0.0,
  essInitSocKwh: 20.0,
  essMaxChargePower: 400.0,
  essMaxDischargePower: 400.0,
  essChargeEff: 0.95,
  essDischargeEff: 0.92,
  transformerPower: 1152.0,
  pvInstalledCap: 187.0,
  pvBaseCapRef: 187.0,
  accountingMode: 'MARGINAL',
  essRevenueIncludePvCharge: false,
  baseLoadSource: { sourceMode: 'EXISTING_SERVICE', simTaskId: null, datasetId: null, scaleFactor: 1.0, customSeries: null, customTimestamps: null, targetAnnualEnergyKwh: null },
  heatPumpSource: { sourceMode: 'BUILTIN_STRATEGY', datasetId: null, scaleFactor: 1.0, customSeries: null, customTimestamps: null, targetAnnualEnergyKwh: null },
  pvBaselineSource: { sourceMode: 'BUILTIN_STRATEGY', datasetId: null, scaleFactor: 1.0, customSeries: null, customTimestamps: null, targetAnnualEnergyKwh: null },
  otherLoadSources: [],
  pageNum: 1,
  pageSize: 50
})

const backendStale = ref(false)
const backendStaleReason = ref('')

const tariffConfig = reactive({
  pricingMode: 'TOU',
  fixedPrice: 0.55,
  lowWindMonths: [6, 7, 8],
  highWindHourFlags: [],
  lowWindHourFlags: [],
  monthlyPrices: []
})

const DEFAULT_HIGH_WIND_FLAGS = [-1, -1, -1, -1, 0, 0, 1, 1, 0, 0, 0, -1, -1, -1, -1, -1, 0, 0, 1, 1, 1, 1, 0, 0]
const DEFAULT_LOW_WIND_FLAGS = [0, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0, -1, -1, -2, -2, -1, 0, 0, 1, 2, 2, 1, 0, 0]

const effectiveHighWindFlags = computed(() =>
  Array.isArray(tariffConfig.highWindHourFlags) && tariffConfig.highWindHourFlags.length === 24
    ? tariffConfig.highWindHourFlags
    : DEFAULT_HIGH_WIND_FLAGS
)

const effectiveLowWindFlags = computed(() =>
  Array.isArray(tariffConfig.lowWindHourFlags) && tariffConfig.lowWindHourFlags.length === 24
    ? tariffConfig.lowWindHourFlags
    : DEFAULT_LOW_WIND_FLAGS
)

const flagMeta = (flag) => {
  if (flag === 2) return { label: '尖峰', type: 'danger' }
  if (flag === 1) return { label: '峰', type: 'warning' }
  if (flag === -1) return { label: '谷', type: 'success' }
  if (flag === -2) return { label: '深谷', type: 'primary' }
  return { label: '平', type: 'info' }
}

const hpConfig = reactive({
  pumpBasePower: 54.0,
  unitPower: 50.0,
  periods: []
})

const dataSourceStatus = reactive({})
const simResult = ref(null)

const kpi = computed(() => simResult.value?.kpi || {})
const billingBreakdown = computed(() => simResult.value?.billingBreakdown || {})

const pvConsumedKwh = computed(() => {
  if (kpi.value.totalPvConsumedKwh != null) return Number(kpi.value.totalPvConsumedKwh) || 0
  return Math.max(0, (Number(kpi.value.totalPvGenKwh) || 0) - (Number(kpi.value.totalPvCurtailmentKwh) || 0))
})

const pvPriceByGen = computed(() => {
  const gen = Number(kpi.value.totalPvGenKwh) || 0
  if (kpi.value.pvAvgPriceByGen != null && gen > 0) return Number(kpi.value.pvAvgPriceByGen) || 0
  return gen > 1e-9 ? (Number(kpi.value.totalPvRevenueYuan) || 0) / gen : 0
})

const pvPriceByConsumed = computed(() => {
  if (kpi.value.pvAvgPriceByConsumed != null && pvConsumedKwh.value > 0) return Number(kpi.value.pvAvgPriceByConsumed) || 0
  return pvConsumedKwh.value > 1e-9 ? (Number(kpi.value.totalPvRevenueYuan) || 0) / pvConsumedKwh.value : 0
})

const pvFullUsePrice = computed(() => {
  if (kpi.value.pvTheoreticalFullUseAvgPrice != null) return Number(kpi.value.pvTheoreticalFullUseAvgPrice) || 0
  return pvPriceByConsumed.value
})

const activePvRev = computed(() => {
  if (showExtrapolatedPvRev.value) {
    return Number(simResult.value?.extrapolation365?.annualExtrapolatedPvRev) || 0
  }
  return Number(kpi.value.totalPvRevenueYuan) || 0
})

const activePvPriceByGen = computed(() => {
  if (!showExtrapolatedPvRev.value) return pvPriceByGen.value
  const gen = Number(kpi.value.totalPvGenKwh) || 0
  return gen > 1e-9 ? activePvRev.value / gen : 0
})

const activePvPriceByConsumed = computed(() => {
  if (!showExtrapolatedPvRev.value) return pvPriceByConsumed.value
  return pvConsumedKwh.value > 1e-9 ? activePvRev.value / pvConsumedKwh.value : 0
})

const handleMoreToolbarAction = (cmd) => {
  if (cmd === 'exportExcel') handleExportExcel()
  else if (cmd === 'summary') router.push('/loadsim/tree-summary')
  else if (cmd === 'rooftop') router.push('/loadsim/rooftop-pv')
}

const pvKpiItems = computed(() => {
  const equivHours =
    (kpi.value.pvEquivalentHours ??
      (kpi.value.totalPvGenKwh && form.pvInstalledCap ? kpi.value.totalPvGenKwh / form.pvInstalledCap : 0)) ||
    0
  const essRev = showExtrapolatedPvRev.value
    ? simResult.value?.extrapolation365?.annualExtrapolatedEssRev || 0
    : kpi.value.totalEssRevenueYuan || 0
  return [
    {
      key: 'load',
      label: '全年总负荷电量 (G)',
      value: fmtNum(kpi.value.totalLoadKwh),
      unit: 'kWh',
      tone: 'primary',
      sub: `日常 ${fmtPct(kpi.value.totalBaseLoadKwh, kpi.value.totalLoadKwh)} · 热泵 ${fmtPct(kpi.value.totalHeatPumpKwh, kpi.value.totalLoadKwh)}`
    },
    {
      key: 'pvGen',
      label: '光伏年总发电 (I)',
      value: fmtNum(kpi.value.totalPvGenKwh),
      unit: 'kWh',
      tone: 'success',
      sub: `等效 ${Number(equivHours).toFixed(1)}h · 自用率 ${(kpi.value.pvSelfUseRate || 0).toFixed(1)}%`
    },
    {
      key: 'pvCurtail',
      label: '光伏年弃电量 (N)',
      value: fmtNum(kpi.value.totalPvCurtailmentKwh),
      unit: 'kWh',
      tone: 'warning',
      sub: `弃光率 ${(kpi.value.pvCurtailmentRate || 0).toFixed(1)}% · 充储 ${fmtNum(kpi.value.totalPvToEssKwh ?? 0)} kWh`
    },
    {
      key: 'pvRev',
      label: '光伏分账收益',
      value: `¥${fmtNum(activePvRev.value)}`,
      tone: 'danger',
      sub: ''
    },
    {
      key: 'hp',
      label: '热泵年耗电与电费',
      value: fmtNum(kpi.value.totalHeatPumpKwh),
      unit: 'kWh',
      tone: 'default',
      sub: `电费 ¥${fmtNum(kpi.value.totalHeatPumpCostYuan)} · 均价 ${(kpi.value.heatPumpAvgPrice || 0).toFixed(4)}`
    },
    {
      key: 'ess',
      label: '储能收益与电网',
      value: `¥${fmtNum(essRev)}`,
      tone: 'success',
      sub: ''
    }
  ]
})

// 光伏基准数据等效利用小时数与合理性指标
const pvBaselineEquivInfo = computed(() => {
  const baseCap = Number(form.pvBaseCapRef || 187)
  // 1. 若参数未改动且已有最新测算结果，直接取后端实际等效时长
  if (
    !isResultStale.value &&
    simResult.value?.kpi?.pvBaselineEquivalentHours &&
    Number(simResult.value.kpi.pvBaselineEquivalentHours) > 0
  ) {
    const h = Number(simResult.value.kpi.pvBaselineEquivalentHours)
    return {
      hours: h,
      text: `${h.toFixed(1)} h`,
      status: h >= 900 && h <= 1800 ? 'normal' : h < 900 ? 'low' : 'high',
      tagType: h >= 900 && h <= 1800 ? 'success' : h < 900 ? 'warning' : 'danger',
      tagText: h >= 900 && h <= 1800 ? '标准合理 (900~1800h)' : h < 900 ? '偏低 (<900h)' : '偏高 (>1800h)',
      desc: `基准年等效利用小时数 = 全年基准电量 / 基准装机容量 (${baseCap}kWp，内蒙古/西北高辐照区 1300~1750h)`
    }
  }
  if (form.pvBaselineSource.sourceMode === 'PENDING_ZERO') {
    return {
      hours: 0,
      text: '0.0 h',
      status: 'zero',
      tagType: 'info',
      tagText: '无光伏 (0h)',
      desc: '当前选择无光伏置零'
    }
  }
  // 2. 若设置了目标年总电量等比例校准，按目标电量精确估算
  if (
    form.pvBaselineSource.sourceMode === 'BUILTIN_STRATEGY' &&
    form.pvBaselineSource.targetAnnualEnergyKwh > 0
  ) {
    const targetKwh = Number(form.pvBaselineSource.targetAnnualEnergyKwh)
    const h = baseCap > 0 ? targetKwh / baseCap : 0
    return {
      hours: h,
      text: `${h.toFixed(1)} h`,
      status: h >= 900 && h <= 1800 ? 'normal' : h < 900 ? 'low' : 'high',
      tagType: h >= 900 && h <= 1800 ? 'success' : h < 900 ? 'warning' : 'danger',
      tagText: h >= 900 && h <= 1800 ? '合理 (900~1800h)' : h < 900 ? '偏低 (<900h)' : '偏高 (>1800h)',
      desc: `目标年发电校准: ${fmtNum(targetKwh)} kWh / 基准容量 ${baseCap} kWp（内蒙古/西北高辐照区 1300~1750h）`
    }
  }
  // 3. 如果自定义导入了时序点
  if (form.pvBaselineSource.customSeries && form.pvBaselineSource.customSeries.length > 0) {
    const sum = form.pvBaselineSource.customSeries.reduce((a, b) => a + Number(b || 0), 0)
    const factor = Number(form.pvBaselineSource.scaleFactor || 1)
    const h = baseCap > 0 ? (sum * factor) / baseCap : 0
    return {
      hours: h,
      text: `${h.toFixed(1)} h`,
      status: h >= 900 && h <= 1800 ? 'normal' : h < 900 ? 'low' : 'high',
      tagType: h >= 900 && h <= 1800 ? 'success' : h < 900 ? 'warning' : 'danger',
      tagText: h >= 900 && h <= 1800 ? '合理 (900~1800h)' : h < 900 ? '偏低 (<900h)' : '偏高 (>1800h)',
      desc: `自定义时序总电量: ${fmtNum(sum * factor)} kWh / 基准容量: ${baseCap} kWp（内蒙古/西北高辐照区 1300~1750h）`
    }
  }
  // 4. 内置基准策略（内置 187kWp 全年 213,055.67 kWh）
  if (form.pvBaselineSource.sourceMode === 'BUILTIN_STRATEGY') {
    const factor = Number(form.pvBaselineSource.scaleFactor || 1)
    const h = (213055.67 * factor) / (baseCap > 0 ? baseCap : 187)
    return {
      hours: h,
      text: `${h.toFixed(1)} h`,
      status: h >= 900 && h <= 1800 ? 'normal' : h < 900 ? 'low' : 'high',
      tagType: h >= 900 && h <= 1800 ? 'success' : h < 900 ? 'warning' : 'danger',
      tagText: h >= 900 && h <= 1800 ? '标准合理 (1139.3h)' : h < 900 ? '偏低' : '偏高',
      desc: `内置基准总电量约 ${(21.31 * factor).toFixed(2)}万 kWh / 基准容量 ${baseCap}kWp（内蒙古/西北高辐照区 1300~1750h）`
    }
  }
  if (form.pvBaselineSource.sourceMode === 'EXISTING_SERVICE' && selectedPvBaselineDataset.value) {
    const ds = selectedPvBaselineDataset.value
    const dsCap = Number(ds.referenceCapKw || baseCap || 187)
    const dsEnergy = Number(ds.totalEnergyKwh || 0)
    const factor = Number(form.pvBaselineSource.scaleFactor || 1)
    const h = dsCap > 0 ? (dsEnergy * factor) / dsCap : 0
    return {
      hours: h,
      text: `${h.toFixed(1)} h`,
      status: h >= 900 && h <= 1800 ? 'normal' : h < 900 ? 'low' : 'high',
      tagType: h >= 900 && h <= 1800 ? 'success' : h < 900 ? 'warning' : 'danger',
      tagText: h >= 900 && h <= 1800 ? '合理 (900~1800h)' : h < 900 ? '偏低 (<900h)' : '偏高 (>1800h)',
      desc: `光伏出力库 [${ds.datasetName}]：年基准发电 ${fmtNum(dsEnergy * factor)} kWh / 参照装机 ${dsCap.toFixed(2)} kWp`
    }
  }
  return {
    hours: 1139.3,
    text: '约 1,139.3 h',
    status: 'normal',
    tagType: 'success',
    tagText: '标准合理',
    desc: '光伏基准等效利用时长正常'
  }
})

const onAccountingModeChange = () => {
  form.essRevenueIncludePvCharge = form.accountingMode === 'EXCEL_TRANSFER'
}

const jumpToFormulaTab = () => {
  activeTab.value = 'formulaGuide'
  nextTick(() => {
    tabsSectionRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  })
}

const accountingModeCompareRows = [
  {
    code: 'MARGINAL',
    label: '标准边际归因口径（推荐）',
    pvFormula: 'Σ (K × C)（仅计光伏直供）',
    essFormula: 'Σ ((P + Q - S) × C)（余电零边际成本）',
    sumFormula: '光伏 + 储能 = 实省总账（零重算，差额 0）',
    desc: '默认推荐：无储能时光伏余电 M 本将被弃光（机会成本为 0），借储能消纳后实现的省电归储能；单价/TOU 下光储之和严格等于实际少交的电费，且单价模式消纳余电呈现正收益。'
  },
  {
    code: 'EXCEL_TRANSFER',
    label: '光伏全计+储能扣转移口径',
    pvFormula: 'Σ ((K + M) × C)',
    essFormula: 'Σ ((P + Q - S - M) × C)',
    sumFormula: '光伏 + 储能 = 实省总账（差额 0）',
    desc: '兼容旧选项「按外购电价扣减光伏充电成本」：先把 M×C 划给光伏，再从储能扣除 M×C 转移成本。两项之和仍等于实省总账，但在单一电价模式(FIXED)下因充放效率损耗(η_ch×η_dis)，储能账面会呈负值。'
  },
  {
    code: 'EXCEL_8760_GROSS',
    label: 'Excel原始独立口径(含M重叠)',
    pvFormula: 'Σ ((K + M) × C)',
    essFormula: 'Σ ((P + Q - S) × C)',
    sumFormula: '光伏 + 储能 = 实省总账 + Σ(M × C)',
    desc: '兼容传统表格独立测算对比：光伏按 K+M 计收入，同时储能放电不再扣除 M 成本，导致余电充储 M×C 被双方各算一次。页面与总账会明确标注重叠差额，仅建议用于历史 Excel 报表核对。'
  }
]

const columnFormulaRefRows = [
  { col: 'D / E / F / G', name: '总用电负荷', formula: 'G = D(基础负荷) + E(热泵用电) + F(其他负荷)' },
  { col: 'H', name: '峰谷平深时段', formula: '1=高峰/尖峰，0=平时，-1=低谷，-2=深谷；单价模式(FIXED)仅作时段记录，不触发网充套利' },
  { col: 'I / J', name: '光伏实际出力', formula: 'I = J(基准光伏) × (装机容量 / 基准参考容量)' },
  { col: 'K / L', name: '光伏直供与余缺', formula: '直供 K = min(G, I)；净剩余负荷 L = G - K' },
  { col: 'M / N', name: '余电充储与弃电', formula: '余充 M = min(max(I - K, 0), 充电可容纳空间)；弃电 N = max(I - K - M, 0)' },
  { col: 'P / Q', name: '储能放电', formula: 'P = 超载削峰放电，Q = TOU 高峰套利放电；均受电池可放容量与最大放电功率限制' },
  { col: 'S / T', name: '低谷网充与总充', formula: '低谷/深谷(H<=-1)且满足 本月最高峰价 × η_ch × η_dis > C 时电网充入 S；总充 T = M + S' },
  { col: 'U / V', name: '实际电网购电', formula: '负荷网购 U = min(max(L - P - Q, 0), 变压器容量)；电网总购电 V = U + S' },
  { col: 'X (SOC)', name: '储能实时电量', formula: 'SOC_t = SOC_{t-1} + T×η_ch - (P+Q)/η_dis；非连续样本日(Δt != 1h)自动重置回初始SOC' },
  { col: 'AB / AC / AD', name: '实省电费总账', formula: '基准电费 AB = G×C；实付电费 AC = V×C；实省总账 AD = AB - AC ≡ (K + P + Q - S)×C' },
  { col: 'Z / AA', name: '光储分账收益', formula: '随所选计费口径计算：默认 MARGINAL 下 Z = K×C，AA = (P+Q-S)×C，且 Z + AA ≡ AD' }
]

const importDialog = reactive({
  visible: false,
  targetCategory: 'BASE_LOAD',
  extIndex: -1,
  targetLabel: '',
  targetMenuHint: '',
  datasetName: '',
  unit: 'kW',
  file: null,
  fileList: [],
  textContent: '',
  loading: false
})

const balanceChartRef = ref(null)
const socTariffChartRef = ref(null)
const workdayBarChartRef = ref(null)
const heatmapChartRef = ref(null)

let balanceChart = null
let socTariffChart = null
let workdayBarChart = null
let heatmapChart = null

const projectSimTasks = computed(() => projectStore.sharedContext?.simTasks || [])
const latestProjectSimTask = computed(() => projectStore.sharedContext?.latestSimTask || null)
const rooftopSummary = computed(() => projectStore.sharedContext?.rooftopPv || null)
const pvEstimateSummary = computed(() => projectStore.sharedContext?.pvEstimate || null)
const heatPumpSummary = computed(() => projectStore.sharedContext?.heatPump || null)
const pvBaselineDatasets = computed(() => projectStore.sharedContext?.categorizedDatasets?.pvBaselineList || [])
const heatPumpDatasets = computed(() => projectStore.sharedContext?.categorizedDatasets?.heatPumpList || [])
const activePvBaselineDataset = computed(
  () => pvBaselineDatasets.value.find((d) => d.isDefault === 1) || pvBaselineDatasets.value[0] || null
)
const selectedPvBaselineDataset = computed(() => {
  const id = form.pvBaselineSource?.datasetId
  return (id ? pvBaselineDatasets.value.find((d) => Number(d.datasetId) === Number(id)) : null) || activePvBaselineDataset.value
})
const activeHeatPumpDataset = computed(
  () => heatPumpDatasets.value.find((d) => d.isDefault === 1) || heatPumpDatasets.value[0] || null
)
const lastSimulatedDigest = ref('')

const formatSimAlgoShort = (code) => {
  const map = {
    TEMPLATE_CALIBRATION: '模板冷启动校准',
    MULTI_METER_CALIBRATION: '多表分表合算',
    STL_FOURIER_AR: 'STL+傅里叶',
    IDW_WEIGHTED: 'IDW加权',
    NEAREST_COPY: '近邻替代'
  }
  return map[code] || code || '8760模拟'
}

const isBaseLoadSyncedToLatest = computed(() => {
  if (!latestProjectSimTask.value) return false
  if (form.baseLoadSource?.sourceMode !== 'EXISTING_SERVICE') return false
  return !form.baseLoadSource?.simTaskId || Number(form.baseLoadSource.simTaskId) === Number(latestProjectSimTask.value.taskId)
})

const isRooftopCapSynced = computed(() => {
  const rec = rooftopSummary.value?.recommendedCapacityKw
  if (!rooftopSummary.value?.exists || rec == null) return false
  return Math.abs(Number(form.pvInstalledCap || 0) - Number(rec)) < 0.05
})

const isPvBaselineSynced = computed(() => {
  if (form.pvBaselineSource?.sourceMode !== 'EXISTING_SERVICE') return false
  const syncedId = pvEstimateSummary.value?.syncedDatasetId
  if (!syncedId) return false
  return !form.pvBaselineSource?.datasetId || Number(form.pvBaselineSource.datasetId) === Number(syncedId)
})

const isHeatPumpSynced = computed(() => {
  if (activeHeatPumpDataset.value) {
    return (
      form.heatPumpSource?.sourceMode === 'EXISTING_SERVICE' &&
      (!form.heatPumpSource?.datasetId ||
        Number(form.heatPumpSource.datasetId) === Number(activeHeatPumpDataset.value.datasetId))
    )
  }
  if (heatPumpSummary.value?.strategyExists) {
    return form.heatPumpSource?.sourceMode === 'EXISTING_SERVICE' || form.heatPumpSource?.sourceMode === 'BUILTIN_STRATEGY'
  }
  return false
})

const syncPvBaseCapRefFromSelectedDataset = () => {
  if (form.pvBaselineSource?.sourceMode !== 'EXISTING_SERVICE') return
  const ds = selectedPvBaselineDataset.value
  if (ds && Number(ds.referenceCapKw) > 0) {
    form.pvBaseCapRef = Number(Number(ds.referenceCapKw).toFixed(2))
  }
}

const onPvBaselineModeChange = (mode) => {
  if (mode === 'EXISTING_SERVICE') {
    if (!form.pvBaselineSource.datasetId && activePvBaselineDataset.value) {
      form.pvBaselineSource.datasetId = activePvBaselineDataset.value.datasetId
    }
    syncPvBaseCapRefFromSelectedDataset()
  }
}

const onPvBaselineDatasetChange = () => {
  syncPvBaseCapRefFromSelectedDataset()
}

const onHeatPumpModeChange = (mode) => {
  if (mode === 'EXISTING_SERVICE' && !form.heatPumpSource.datasetId && activeHeatPumpDataset.value) {
    form.heatPumpSource.datasetId = activeHeatPumpDataset.value.datasetId
  }
}

const applyLatestBaseLoad = async (autoRun = true) => {
  const task = latestProjectSimTask.value
  if (!task?.taskId) {
    ElMessage.info('当前项目尚未生成 8760 基础负荷模拟任务')
    return
  }
  form.baseLoadSource.sourceMode = 'EXISTING_SERVICE'
  form.baseLoadSource.simTaskId = task.taskId
  form.baseLoadSource.scaleFactor = 1.0
  form.baseLoadSource.targetAnnualEnergyKwh = null
  form.baseLoadSource.customSeries = null
  form.baseLoadSource.customTimestamps = null
  if (task.simYear) {
    form.simYear = Number(task.simYear)
  }
  ElMessage.success(`已切换 D 列为最新 8760 负荷模拟任务 #${task.taskId}（${task.simYear}年）`)
  if (autoRun) {
    await runSimulation(true)
  }
}

const applyActivePvDataset = async (autoRun = true) => {
  const ds = activePvBaselineDataset.value
  if (!ds?.datasetId) {
    ElMessage.info('当前项目光伏出力库暂无可用数据集')
    return
  }
  form.pvBaselineSource.sourceMode = 'EXISTING_SERVICE'
  form.pvBaselineSource.datasetId = ds.datasetId
  form.pvBaselineSource.scaleFactor = 1.0
  form.pvBaselineSource.targetAnnualEnergyKwh = null
  form.pvBaselineSource.customSeries = null
  form.pvBaselineSource.customTimestamps = null
  syncPvBaseCapRefFromSelectedDataset()
  ElMessage.success(`已切换 AE 列为光伏出力库曲线【${ds.datasetName}】（参照基准 ${form.pvBaseCapRef} kWp）`)
  if (autoRun) {
    await runSimulation(true)
  }
}

const applyHeatPumpUpstream = async (autoRun = true) => {
  const ds = activeHeatPumpDataset.value
  if (!ds && !heatPumpSummary.value?.strategyExists) {
    ElMessage.info('当前项目尚未配置热泵负荷数据集或 12 时段策略')
    return
  }
  form.heatPumpSource.sourceMode = 'EXISTING_SERVICE'
  form.heatPumpSource.datasetId = ds ? ds.datasetId : null
  form.heatPumpSource.scaleFactor = 1.0
  form.heatPumpSource.targetAnnualEnergyKwh = null
  form.heatPumpSource.customSeries = null
  form.heatPumpSource.customTimestamps = null
  ElMessage.success(
    ds
      ? `已切换 E 列对接热泵负荷曲线【${ds.datasetName}】(${ds.pointCount}h)`
      : '已切换 E 列对接项目热泵 12 时段策略配置'
  )
  if (autoRun) {
    await runSimulation(true)
  }
}

const applyPvEstimateBaseline = async (autoRun = true) => {
  const est = pvEstimateSummary.value
  if (!est?.exists || !est?.syncedDatasetId) {
    ElMessage.info('当前项目尚未同步 pvlib 发电量测算曲线')
    return
  }
  form.pvBaselineSource.sourceMode = 'EXISTING_SERVICE'
  form.pvBaselineSource.datasetId = est.syncedDatasetId
  form.pvBaselineSource.scaleFactor = 1.0
  form.pvBaselineSource.targetAnnualEnergyKwh = null
  form.pvBaselineSource.customSeries = null
  form.pvBaselineSource.customTimestamps = null
  const refCap = Number(est.syncedReferenceCapKw || est.capacityKw || form.pvBaseCapRef || 187)
  if (refCap > 0) {
    form.pvBaseCapRef = Number(refCap.toFixed(2))
  }
  ElMessage.success(`已切换 AE 列为 pvlib 8760h 物理出力曲线（参照基准 ${form.pvBaseCapRef} kWp）`)
  if (autoRun) {
    await runSimulation(true)
  }
}

const applyPvModulesCalc = () => {
  const totalCount = totalPvModuleCount.value
  form.pvInstalledCap = Number((totalCount * normalizeModKw(pvModules.kwPerModule)).toFixed(2))
  ElMessage.success(`已联动更新光伏装机容量为 ${form.pvInstalledCap} kWp（共 ${pvModules.areas.length} 个区域、${totalCount} 块组件）`)
}

const applyRooftopCapacity = async (autoRun = true) => {
  const rec = rooftopSummary.value
  if (!rec?.exists || rec?.recommendedCapacityKw == null) {
    ElMessage.info('当前项目尚未保存屋面光伏评估推荐装机容量')
    return
  }
  form.pvInstalledCap = Number(Number(rec.recommendedCapacityKw).toFixed(2))
  if (rec.recommendedModuleCount != null && rec.moduleRatedPowerW != null) {
    if (Array.isArray(rec.buildingResults) && rec.buildingResults.length > 0) {
      const enabledBuildings = rec.buildingResults.filter((b) => b.enabled !== false)
      const list = enabledBuildings.length > 0 ? enabledBuildings : rec.buildingResults
      pvModules.areas = list.map((b, idx) => ({
        id: b.buildingId || `rooftop_${idx + 1}`,
        name: b.buildingName || `${idx + 1}号楼屋面`,
        count: Number(b.recommendedModuleCount) || 0
      }))
    } else {
      pvModules.areas = [
        {
          id: 'rooftop_1',
          name: rec.activeBuildingName || '屋面光伏',
          count: Number(rec.recommendedModuleCount) || 0
        }
      ]
    }
    pvModules.kwPerModule = normalizeModKw(rec.moduleRatedPowerW)
  }
  ElMessage.success(`已从屋面光伏评估带入推荐装机 ${form.pvInstalledCap} kWp`)
  if (autoRun) {
    await runSimulation(true)
  }
}

const addOtherLoadSource = () => {
  form.otherLoadSources.push({
    providerCode: `EXT_${form.otherLoadSources.length + 1}`,
    name: `扩展负荷${form.otherLoadSources.length + 1}`,
    sourceMode: 'BUILTIN_STRATEGY',
    enabled: true,
    datasetId: null,
    scaleFactor: 1.0,
    customSeries: [],
    customTimestamps: null,
    builtinParams: {
      workdayProfile24h: new Array(24).fill(0),
      nonWorkdayProfile24h: new Array(24).fill(0)
    }
  })
}

const otherCurveDialog = reactive({
  visible: false,
  extIndex: -1,
  title: '',
  hourlyRows: []
})

const openOtherCurveDialog = (extIndex) => {
  if (extIndex < 0 || extIndex >= form.otherLoadSources.length) return
  const ext = form.otherLoadSources[extIndex]
  otherCurveDialog.extIndex = extIndex
  otherCurveDialog.title = `F列 · ${ext.name || '扩展负荷'}`
  const bp = ext.builtinParams || {}
  const wd = bp.workdayProfile24h?.length === 24 ? bp.workdayProfile24h : new Array(24).fill(0)
  const nwd = bp.nonWorkdayProfile24h?.length === 24 ? bp.nonWorkdayProfile24h : new Array(24).fill(0)
  otherCurveDialog.hourlyRows = Array.from({ length: 24 }, (_, h) => ({
    hour: h,
    timeLabel: `${String(h).padStart(2, '0')}:00`,
    workdayKw: Number(wd[h] ?? 0),
    nonWorkdayKw: Number(nwd[h] ?? 0)
  }))
  otherCurveDialog.visible = true
}

const resetOtherCurveDialog = () => {
  otherCurveDialog.hourlyRows = Array.from({ length: 24 }, (_, h) => ({
    hour: h,
    timeLabel: `${String(h).padStart(2, '0')}:00`,
    workdayKw: 0,
    nonWorkdayKw: 0
  }))
}

const applyOtherCurveDialog = async () => {
  if (otherCurveDialog.extIndex >= 0 && otherCurveDialog.extIndex < form.otherLoadSources.length) {
    const ext = form.otherLoadSources[otherCurveDialog.extIndex]
    ext.sourceMode = 'BUILTIN_STRATEGY'
    ext.targetAnnualEnergyKwh = null
    ext.builtinParams = {
      workdayProfile24h: otherCurveDialog.hourlyRows.map((r) => Number(r.workdayKw || 0)),
      nonWorkdayProfile24h: otherCurveDialog.hourlyRows.map((r) => Number(r.nonWorkdayKw || 0))
    }
  }
  otherCurveDialog.visible = false
  await runSimulation(true)
}

const openImportDialog = (category, extIndex = -1) => {
  importDialog.targetCategory = category
  importDialog.extIndex = extIndex
  importDialog.file = null
  importDialog.fileList = []
  importDialog.textContent = ''
  importDialog.unit = 'kW'
  importDialog.targetLabel =
    category === 'BASE_LOAD'
      ? 'D列 日常基础负荷'
      : category === 'HEAT_PUMP_LOAD'
      ? 'E列 热泵负荷'
      : category === 'PV_BASELINE'
      ? 'AE列 光伏基准出力'
      : 'F列 扩展负荷'
  importDialog.targetMenuHint =
    category === 'BASE_LOAD' || category === 'OTHER_LOAD'
      ? '电力负荷分析 -> 电力负荷数据管理'
      : category === 'HEAT_PUMP_LOAD'
      ? '专项改造计算 -> 热泵改造 -> 热泵负荷数据管理'
      : '专项改造计算 -> 光伏改造 -> 光伏出力数据管理'
  importDialog.datasetName =
    category === 'OTHER_LOAD' && extIndex >= 0 && form.otherLoadSources[extIndex]?.name
      ? form.otherLoadSources[extIndex].name
      : `${importDialog.targetLabel}_光储测算导入`
  importDialog.visible = true
}

const handleImportFileSelect = (uploadFile) => {
  importDialog.file = uploadFile.raw
  if (uploadFile.raw?.name) {
    importDialog.datasetName = uploadFile.raw.name.replace(/\.[^.]+$/, '')
  }
}

const handleImportFileRemove = () => {
  importDialog.file = null
}

const submitImportSeries = async () => {
  if (!importDialog.file && (!importDialog.textContent || !importDialog.textContent.trim())) {
    ElMessage.warning('请先选择文件或粘贴逐时功率数值')
    return
  }
  importDialog.loading = true
  try {
    const pid = projectStore.currentProjectId || 1
    let res
    if (importDialog.file) {
      const fd = new FormData()
      fd.append('file', importDialog.file)
      fd.append('projectId', pid)
      fd.append('category', importDialog.targetCategory)
      if (importDialog.datasetName) fd.append('datasetName', importDialog.datasetName)
      fd.append('unit', importDialog.unit || 'kW')
      fd.append('scaleFactor', '1.0')
      if (importDialog.targetCategory === 'PV_BASELINE') {
        fd.append('referenceCapKw', String(form.pvBaseCapRef || 187.0))
      }
      fd.append('autoSave', 'true')
      res = await pvStorageApi.importSeries(fd)
    } else {
      res = await pvStorageApi.importSeriesText({
        textContent: importDialog.textContent,
        projectId: pid,
        category: importDialog.targetCategory,
        datasetName: importDialog.datasetName || `${importDialog.targetLabel}_粘贴导入`,
        unit: importDialog.unit || 'kW',
        scaleFactor: 1.0,
        referenceCapKw: importDialog.targetCategory === 'PV_BASELINE' ? (form.pvBaseCapRef || 187.0) : null,
        autoSave: true
      })
    }
    const rawSeries = res.data?.series || []
    if (!rawSeries.length) {
      ElMessage.warning('未解析到有效数值，请检查文件或文本格式')
      return
    }
    const unitScale = importDialog.unit === 'W' ? 0.001 : 1.0
    const series = unitScale !== 1.0 ? rawSeries.map((v) => Number((Number(v || 0) * unitScale).toFixed(4))) : rawSeries
    const timestamps =
      Array.isArray(res.data?.timestamps) && res.data.timestamps.length === series.length
        ? res.data.timestamps
        : null
    const datasetId = res.data?.datasetId || null

    if (importDialog.targetCategory === 'BASE_LOAD') {
      form.baseLoadSource.sourceMode = 'FILE_UPLOAD'
      form.baseLoadSource.customSeries = series
      form.baseLoadSource.customTimestamps = timestamps
      form.baseLoadSource.datasetId = datasetId
    } else if (importDialog.targetCategory === 'HEAT_PUMP_LOAD') {
      form.heatPumpSource.sourceMode = 'FILE_UPLOAD'
      form.heatPumpSource.customSeries = series
      form.heatPumpSource.customTimestamps = timestamps
      form.heatPumpSource.datasetId = datasetId
    } else if (importDialog.targetCategory === 'PV_BASELINE') {
      form.pvBaselineSource.sourceMode = 'FILE_UPLOAD'
      form.pvBaselineSource.customSeries = series
      form.pvBaselineSource.customTimestamps = timestamps
      form.pvBaselineSource.datasetId = datasetId
    } else if (importDialog.targetCategory === 'OTHER_LOAD' && importDialog.extIndex >= 0) {
      form.otherLoadSources[importDialog.extIndex].sourceMode = 'FILE_UPLOAD'
      form.otherLoadSources[importDialog.extIndex].customSeries = series
      form.otherLoadSources[importDialog.extIndex].customTimestamps = timestamps
      form.otherLoadSources[importDialog.extIndex].datasetId = datasetId
    }
    importDialog.visible = false
    const menuLabel = res.data?.savedToMenu || importDialog.targetMenuHint
    ElMessage.success(`成功解析 ${series.length} 条逐时数据，并已自动分类归档至【${menuLabel}】！`)
    projectStore.fetchSharedContext(pid)
  } finally {
    importDialog.loading = false
  }
}

const buildRequestPayload = (explicitPid) => ({
  ...form,
  projectId: explicitPid || projectStore.currentProjectId || 1,
  tariffConfig: tariffConfig.monthlyPrices.length ? tariffConfig : null,
  heatPumpConfig: hpConfig.periods.length ? hpConfig : null
})

const computeSimDigest = (explicitPid) => {
  const p = buildRequestPayload(explicitPid)
  const { pageNum, pageSize, ...core } = p
  const upstreamTaskId =
    core.baseLoadSource?.sourceMode === 'EXISTING_SERVICE'
      ? core.baseLoadSource?.simTaskId || latestProjectSimTask.value?.taskId || null
      : null
  const resolvedPvDatasetId =
    core.pvBaselineSource?.sourceMode === 'EXISTING_SERVICE'
      ? core.pvBaselineSource?.datasetId || activePvBaselineDataset.value?.datasetId || null
      : null
  const resolvedPvDatasetCap =
    core.pvBaselineSource?.sourceMode === 'EXISTING_SERVICE'
      ? selectedPvBaselineDataset.value?.referenceCapKw || core.pvBaseCapRef || null
      : null
  const resolvedHeatPumpDatasetId =
    core.heatPumpSource?.sourceMode === 'EXISTING_SERVICE'
      ? core.heatPumpSource?.datasetId || activeHeatPumpDataset.value?.datasetId || null
      : null
  const resolvedHeatPumpStrategyTs =
    core.heatPumpSource?.sourceMode === 'EXISTING_SERVICE' && !resolvedHeatPumpDatasetId
      ? heatPumpSummary.value?.updateTime || null
      : null
  return JSON.stringify({
    core,
    upstreamTaskId,
    resolvedPvDatasetId,
    resolvedPvDatasetCap,
    resolvedHeatPumpDatasetId,
    resolvedHeatPumpStrategyTs
  })
}

const isResultStale = computed(() => {
  if (backendStale.value) return true
  if (!simResult.value || !lastSimulatedDigest.value) return false
  return lastSimulatedDigest.value !== computeSimDigest()
})

const getStorageKey = (pid) => `ry_loadsim_pv_storage_${pid || 1}`

const buildSaveSnapshot = () => ({
  pvModules: JSON.parse(JSON.stringify(pvModules)),
  form: JSON.parse(JSON.stringify(form)),
  tariffConfig: JSON.parse(JSON.stringify(tariffConfig)),
  hpConfig: JSON.parse(JSON.stringify(hpConfig)),
  showExtrapolatedPvRev: showExtrapolatedPvRev.value,
  balanceChartMode: balanceChartMode.value,
  savedSimDigest: lastSimulatedDigest.value || ''
})

const applyConfigSnapshot = (cfg) => {
  if (!cfg || typeof cfg !== 'object') return
  if (cfg.pvModules && typeof cfg.pvModules === 'object') {
    const pm = cfg.pvModules
    if (Array.isArray(pm.areas) && pm.areas.length > 0) {
      pvModules.areas = pm.areas.map((a, idx) => ({
        id: a?.id || `area_${idx + 1}`,
        name: a?.name || `区域${idx + 1}`,
        count: Number(a?.count) || 0
      }))
    } else {
      const legacy = [
        { id: 'canteen', name: '餐厅', count: Number(pm.canteen) || 0 },
        { id: 'building', name: '大楼', count: Number(pm.building) || 0 },
        { id: 'meeting', name: '会商', count: Number(pm.meeting) || 0 }
      ]
      const nonZero = legacy.filter((x) => x.count > 0)
      pvModules.areas = nonZero.length > 0 ? nonZero : createDefaultPvAreas()
    }
    if (pm.kwPerModule != null) {
      pvModules.kwPerModule = normalizeModKw(pm.kwPerModule)
    } else if (pm.wpPerModule != null) {
      pvModules.kwPerModule = normalizeModKw(pm.wpPerModule)
    }
  }
  if (cfg.form && typeof cfg.form === 'object') {
    Object.assign(form, cfg.form)
    if (!cfg.form.accountingMode) {
      form.accountingMode = cfg.form.essRevenueIncludePvCharge ? 'EXCEL_TRANSFER' : 'MARGINAL'
    }
    onAccountingModeChange()
    if (!form.baseLoadSource || typeof form.baseLoadSource !== 'object') {
      form.baseLoadSource = {
        sourceMode: 'EXISTING_SERVICE',
        simTaskId: null,
        datasetId: null,
        scaleFactor: 1.0,
        customSeries: null,
        customTimestamps: null,
        targetAnnualEnergyKwh: null
      }
    } else {
      if (form.baseLoadSource.simTaskId === undefined) form.baseLoadSource.simTaskId = null
      if (form.baseLoadSource.datasetId === undefined) form.baseLoadSource.datasetId = null
      if (form.baseLoadSource.customTimestamps === undefined) form.baseLoadSource.customTimestamps = null
      if (form.baseLoadSource.targetAnnualEnergyKwh === undefined) form.baseLoadSource.targetAnnualEnergyKwh = null
    }
    if (!form.heatPumpSource || typeof form.heatPumpSource !== 'object') {
      form.heatPumpSource = {
        sourceMode: 'BUILTIN_STRATEGY',
        datasetId: null,
        scaleFactor: 1.0,
        customSeries: null,
        customTimestamps: null,
        targetAnnualEnergyKwh: null
      }
    } else {
      if (form.heatPumpSource.datasetId === undefined) form.heatPumpSource.datasetId = null
      if (form.heatPumpSource.customTimestamps === undefined) form.heatPumpSource.customTimestamps = null
      if (form.heatPumpSource.targetAnnualEnergyKwh === undefined) form.heatPumpSource.targetAnnualEnergyKwh = null
    }
    if (!form.pvBaselineSource || typeof form.pvBaselineSource !== 'object') {
      form.pvBaselineSource = {
        sourceMode: 'BUILTIN_STRATEGY',
        datasetId: null,
        scaleFactor: 1.0,
        customSeries: null,
        customTimestamps: null,
        targetAnnualEnergyKwh: null
      }
    } else {
      if (form.pvBaselineSource.datasetId === undefined) form.pvBaselineSource.datasetId = null
      if (form.pvBaselineSource.customTimestamps === undefined) form.pvBaselineSource.customTimestamps = null
      if (form.pvBaselineSource.targetAnnualEnergyKwh === undefined) form.pvBaselineSource.targetAnnualEnergyKwh = null
    }
    if (!Array.isArray(form.otherLoadSources)) {
      form.otherLoadSources = []
    } else {
      form.otherLoadSources.forEach((ext) => {
        if (ext && typeof ext === 'object') {
          if (ext.datasetId === undefined) ext.datasetId = null
          if (ext.customTimestamps === undefined) ext.customTimestamps = null
        }
      })
    }
  }
  if (cfg.tariffConfig && typeof cfg.tariffConfig === 'object') Object.assign(tariffConfig, cfg.tariffConfig)
  if (cfg.hpConfig && typeof cfg.hpConfig === 'object') Object.assign(hpConfig, cfg.hpConfig)
  if (typeof cfg.showExtrapolatedPvRev === 'boolean') showExtrapolatedPvRev.value = cfg.showExtrapolatedPvRev
  if (cfg.balanceChartMode) balanceChartMode.value = cfg.balanceChartMode
}

const resetToInitialFormDefaults = (pid) => {
  const targetPid = pid || projectStore.currentProjectId || 1
  const defaultYear = projectStore.defaultProjectYear || 2026
  lastSimulatedDigest.value = ''
  simResult.value = null
  backendStale.value = false
  backendStaleReason.value = ''
  pvModules.areas = createDefaultPvAreas()
  pvModules.kwPerModule = 0.663
  Object.assign(form, {
    projectId: targetPid,
    simYear: defaultYear,
    essMaxCapacity: 0.0,
    essMinReserve: 0.0,
    essInitSocKwh: 20.0,
    essMaxChargePower: 400.0,
    essMaxDischargePower: 400.0,
    essChargeEff: 0.95,
    essDischargeEff: 0.92,
    transformerPower: 1152.0,
    pvInstalledCap: 187.0,
    pvBaseCapRef: 187.0,
    accountingMode: 'MARGINAL',
    essRevenueIncludePvCharge: false,
    baseLoadSource: { sourceMode: 'EXISTING_SERVICE', simTaskId: null, datasetId: null, scaleFactor: 1.0, customSeries: null, customTimestamps: null, targetAnnualEnergyKwh: null },
    heatPumpSource: { sourceMode: 'BUILTIN_STRATEGY', datasetId: null, scaleFactor: 1.0, customSeries: null, customTimestamps: null, targetAnnualEnergyKwh: null },
    pvBaselineSource: { sourceMode: 'BUILTIN_STRATEGY', datasetId: null, scaleFactor: 1.0, customSeries: null, customTimestamps: null, targetAnnualEnergyKwh: null },
    otherLoadSources: [],
    pageNum: 1,
    pageSize: 100
  })
  showExtrapolatedPvRev.value = false
  balanceChartMode.value = 'TYPICAL_24H'
}

const saveToProject = async (silent = false, explicitPid = undefined, includeResult = undefined) => {
  if (!canEditPvStorage.value) {
    return
  }
  const pid = explicitPid || projectStore.currentProjectId || 1
  const shouldIncludeResult =
    includeResult !== undefined ? includeResult : Boolean(simResult.value) && !isResultStale.value
  const snapshot = buildSaveSnapshot()
  const resultToSave = shouldIncludeResult ? simResult.value : null
  safeSetStorageItem(getStorageKey(pid), JSON.stringify(snapshot), { critical: false })
  if (!silent) saving.value = true
  try {
    await pvStorageApi.save(
      {
        projectId: pid,
        config: snapshot,
        result: resultToSave
      },
      silent ? { silentError: true } : {}
    )
    if (Number(pid) === Number(projectStore.currentProjectId)) {
      await projectStore.fetchSharedContext(pid)
    }
    if (!silent) {
      ElMessage.success(shouldIncludeResult ? '源网荷储联合测算方案与仿真结果已保存！' : '测算参数已保存（待重新执行仿真）！')
    }
  } catch (err) {
    if (!silent) {
      ElMessage.error('保存测算方案失败，请检查网络连接')
    }
  } finally {
    if (!silent) saving.value = false
  }
}

const runSimulation = async (resetPage = false, autoSave = true) => {
  if (resetPage) form.pageNum = 1
  const targetPid = form.projectId || projectStore.currentProjectId || 1
  simulating.value = true
  try {
    const res = await pvStorageApi.simulate8760(buildRequestPayload(targetPid))
    simResult.value = res.data
    lastSimulatedDigest.value = computeSimDigest(targetPid)
    backendStale.value = false
    backendStaleReason.value = ''
    await nextTick()
    renderAllCharts()
    if (autoSave && hasInitialized.value && !hydrating.value && Number(targetPid) === Number(projectStore.currentProjectId || 1)) {
      await saveToProject(true, targetPid, true)
    }
  } finally {
    simulating.value = false
  }
}

const handleExportExcel = async () => {
  exporting.value = true
  try {
    await pvStorageApi.exportExcel(buildRequestPayload())
  } finally {
    exporting.value = false
  }
}

const resetDefaultConfigs = async () => {
  const res = await pvStorageApi.getDefaultConfig()
  if (res.data?.tariffConfig) {
    Object.assign(tariffConfig, res.data.tariffConfig)
    if (projectStore.currentProject?.sceneType === 'SCHOOL') {
      tariffConfig.pricingMode = 'FIXED'
    }
  }
  if (res.data?.heatPumpConfig) Object.assign(hpConfig, res.data.heatPumpConfig)
  ElMessage.success(
    projectStore.currentProject?.sceneType === 'SCHOOL'
      ? '已恢复默认电价（高校场景保持单一电价）与热泵策略参数'
      : '已恢复默认 10kV 分时电价与热泵策略参数'
  )
}

const loadInitMetadata = async (explicitPid) => {
  const pid = explicitPid || projectStore.currentProjectId || 1
  const [dsRes, cfgRes] = await Promise.all([
    pvStorageApi.getDataSources(pid),
    pvStorageApi.getDefaultConfig()
  ])
  if (dsRes.data?.categories) {
    dsRes.data.categories.forEach((c) => {
      dataSourceStatus[c.category] = c
    })
  }
  if (cfgRes.data?.tariffConfig) {
    Object.assign(tariffConfig, cfgRes.data.tariffConfig)
    if (projectStore.currentProject?.sceneType === 'SCHOOL') {
      tariffConfig.pricingMode = 'FIXED'
    }
  }
  if (cfgRes.data?.heatPumpConfig) Object.assign(hpConfig, cfgRes.data.heatPumpConfig)
}

const renderAllCharts = () => {
  renderBalanceChart()
  renderSocTariffChart()
  renderWorkdayBarChart()
  renderHeatmapChart()
}

const renderBalanceChart = () => {
  if (!balanceChartRef.value || !simResult.value) return
  chartResizer.observe(balanceChartRef.value)
  if (!canInitChart(balanceChartRef.value)) return
  if (!balanceChart) balanceChart = echarts.init(balanceChartRef.value)

  if (balanceChartMode.value === 'TYPICAL_24H') {
    const pts = simResult.value.typicalDay24h || []
    balanceChart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { top: 0, type: 'scroll' },
      grid: { left: 50, right: 20, top: 40, bottom: 30 },
      xAxis: { type: 'category', data: pts.map((p) => p.timeLabel) },
      yAxis: { type: 'value', name: '功率 (kW)' },
      series: [
        { name: '总负荷(G)', type: 'line', smooth: true, showSymbol: false, data: pts.map((p) => p.totalLoadKw.toFixed(2)), itemStyle: { color: ENERGY_CHART_PALETTE.primary } },
        { name: '光伏出力(I)', type: 'line', smooth: true, showSymbol: false, areaStyle: { opacity: 0.14 }, data: pts.map((p) => p.pvPowerKw.toFixed(2)), itemStyle: { color: ENERGY_CHART_PALETTE.pv } },
        { name: '光伏直供(K)', type: 'line', smooth: true, showSymbol: false, data: pts.map((p) => p.pvDirectKw.toFixed(2)), itemStyle: { color: ENERGY_CHART_PALETTE.storage } },
        { name: '电网供电(V)', type: 'line', smooth: true, showSymbol: false, data: pts.map((p) => p.gridSupplyKw.toFixed(2)), itemStyle: { color: ENERGY_CHART_PALETTE.grid } },
        { name: '充电桩余量(Y)', type: 'line', smooth: true, showSymbol: false, lineStyle: { type: 'dashed' }, data: pts.map((p) => p.evAvailableKw.toFixed(2)), itemStyle: { color: ENERGY_CHART_PALETTE.cyan } },
        {
          name: '变压器上限(AB9)',
          type: 'line',
          symbol: 'none',
          lineStyle: { type: 'dotted', color: ENERGY_CHART_PALETTE.danger, width: 2 },
          data: pts.map(() => form.transformerPower)
        }
      ]
    }, true)
  } else {
    const ms = simResult.value.monthlyStats || []
    balanceChart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { top: 0 },
      grid: { left: 60, right: 20, top: 40, bottom: 30 },
      xAxis: { type: 'category', data: ms.map((m) => m.month + '月') },
      yAxis: { type: 'value', name: '电量 (kWh)' },
      series: [
        { name: '总负荷电量', type: 'bar', data: ms.map((m) => m.totalLoadKwh.toFixed(0)), itemStyle: { color: ENERGY_CHART_PALETTE.primary, borderRadius: [4, 4, 0, 0] } },
        { name: '光伏发电量', type: 'bar', data: ms.map((m) => m.pvGenKwh.toFixed(0)), itemStyle: { color: ENERGY_CHART_PALETTE.pv, borderRadius: [4, 4, 0, 0] } },
        { name: '电网购电量', type: 'bar', data: ms.map((m) => m.gridSupplyKwh.toFixed(0)), itemStyle: { color: ENERGY_CHART_PALETTE.grid, borderRadius: [4, 4, 0, 0] } }
      ]
    }, true)
  }
}

const renderSocTariffChart = () => {
  if (!socTariffChartRef.value || !simResult.value) return
  chartResizer.observe(socTariffChartRef.value)
  if (!canInitChart(socTariffChartRef.value)) return
  if (!socTariffChart) socTariffChart = echarts.init(socTariffChartRef.value)
  const pts = simResult.value.typicalDay24h || []
  socTariffChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { top: 0 },
    grid: { left: 50, right: 55, top: 40, bottom: 30 },
    xAxis: { type: 'category', data: pts.map((p) => p.timeLabel) },
    yAxis: [
      { type: 'value', name: 'SOC (kWh)' },
      { type: 'value', name: '电价 (元/kWh)', min: 0 }
    ],
    series: [
      { name: '储能电量 SOC(U)', type: 'line', smooth: true, showSymbol: false, areaStyle: { opacity: 0.16 }, data: pts.map((p) => p.socKwh.toFixed(2)), itemStyle: { color: ENERGY_CHART_PALETTE.primary } },
      { name: '分时电价(C)', type: 'line', step: 'end', showSymbol: false, yAxisIndex: 1, data: pts.map((p) => p.tariff.toFixed(4)), itemStyle: { color: ENERGY_CHART_PALETTE.danger } }
    ]
  }, true)
}

const renderWorkdayBarChart = () => {
  if (!workdayBarChartRef.value || !simResult.value) return
  chartResizer.observe(workdayBarChartRef.value)
  if (!canInitChart(workdayBarChartRef.value)) return
  if (!workdayBarChart) workdayBarChart = echarts.init(workdayBarChartRef.value)
  const mat = simResult.value.extrapolation365?.monthlyMatrix || []
  workdayBarChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { top: 0 },
    grid: { left: 50, right: 20, top: 36, bottom: 30 },
    xAxis: { type: 'category', data: mat.map((m) => m.month + '月') },
    yAxis: { type: 'value', name: '日均收益 (元)' },
    series: [
      { name: '工作日日均收益', type: 'bar', data: mat.map((m) => m.workdayAvgPvRev.toFixed(2)), itemStyle: { color: ENERGY_CHART_PALETTE.primary, borderRadius: [4, 4, 0, 0] } },
      { name: '非工作日日均收益', type: 'bar', data: mat.map((m) => m.nonWorkdayAvgPvRev.toFixed(2)), itemStyle: { color: ENERGY_CHART_PALETTE.pv, borderRadius: [4, 4, 0, 0] } }
    ]
  }, true)
}

const renderHeatmapChart = () => {
  if (!heatmapChartRef.value || !simResult.value) return
  chartResizer.observe(heatmapChartRef.value)
  if (!canInitChart(heatmapChartRef.value)) return
  if (!heatmapChart) heatmapChart = echarts.init(heatmapChartRef.value)
  const days = simResult.value.dailyHeatmap || []
  const data = days.map((d) => [d.date, Number(d.pvRevenueYuan.toFixed(2))])
  const maxVal = Math.max(10, ...data.map((d) => d[1]))
  heatmapChart.setOption({
    tooltip: {
      formatter: (p) => `${p.value[0]}<br/>光伏收益: ¥${p.value[1]}`
    },
    visualMap: {
      min: 0,
      max: maxVal,
      orient: 'horizontal',
      left: 'center',
      bottom: 5,
      inRange: { color: ['#f1f5f9', '#ccfbf1', '#5eead4', '#14b8a6', '#0f766e'] }
    },
    calendar: {
      top: 30,
      left: 35,
      right: 20,
      bottom: 45,
      cellSize: ['auto', 14],
      range: String(form.simYear),
      yearLabel: { show: false }
    },
    series: [{ type: 'heatmap', coordinateSystem: 'calendar', data }]
  }, true)
}

const fmtNum = (val) => {
  if (val === null || val === undefined || isNaN(val)) return '0.00'
  return Number(val).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

const fmtPct = (part, total) => {
  if (!total || total <= 0) return '0.0%'
  return ((part / total) * 100).toFixed(1) + '%'
}

const fmtCol2 = (_, __, v) => (v !== null && v !== undefined ? Number(v).toFixed(2) : '0.00')

const handleResize = () => {
  if (simResult.value) {
    if (balanceChartRef.value && !balanceChart && canInitChart(balanceChartRef.value)) renderBalanceChart()
    else balanceChart?.resize()

    if (socTariffChartRef.value && !socTariffChart && canInitChart(socTariffChartRef.value)) renderSocTariffChart()
    else socTariffChart?.resize()

    if (workdayBarChartRef.value && !workdayBarChart && canInitChart(workdayBarChartRef.value)) renderWorkdayBarChart()
    else workdayBarChart?.resize()

    if (heatmapChartRef.value && !heatmapChart && canInitChart(heatmapChartRef.value)) renderHeatmapChart()
    else heatmapChart?.resize()
  }
}
const chartResizer = createChartResizeController(handleResize)

const loadSavedForProject = async (pid) => {
  hydrating.value = true
  try {
    resetToInitialFormDefaults(pid)
    await Promise.all([loadInitMetadata(pid), projectStore.fetchSharedContext(pid)])
    form.projectId = pid
    let loaded = false
    let needFreshSim = true
    let autoRefreshReason = ''

    const savedRes = await pvStorageApi.getSaved(pid, { silentError: true }).catch(() => null)
    const isServerStale = Boolean(savedRes?.data?.stale)
    const serverStaleReason = savedRes?.data?.staleReason || ''
    backendStale.value = isServerStale
    backendStaleReason.value = serverStaleReason

    if (savedRes?.data?.exists && savedRes.data?.config) {
      applyConfigSnapshot(savedRes.data.config)
      form.projectId = pid
      syncPvBaseCapRefFromSelectedDataset()
      loaded = true
      const savedDigest = savedRes.data.config.savedSimDigest || ''
      const currentDigest = computeSimDigest(pid)
      if (!isServerStale && savedRes.data.result && (!savedDigest || savedDigest === currentDigest)) {
        simResult.value = savedRes.data.result
        lastSimulatedDigest.value = currentDigest
        needFreshSim = false
        await nextTick()
        renderAllCharts()
      } else if (isServerStale) {
        autoRefreshReason = serverStaleReason || '上游 8760 负荷、光伏或热泵数据已更新'
      }
    }

    if (!loaded) {
      const raw = safeGetStorageItem(getStorageKey(pid), null)
      if (raw) {
        try {
          applyConfigSnapshot(JSON.parse(raw))
          form.projectId = pid
          syncPvBaseCapRefFromSelectedDataset()
          loaded = true
        } catch (_) {}
      }
    }

    if (!loaded) {
      // 首次初始化自动串联四大上游 8760 / 评估数据源
      if (latestProjectSimTask.value?.taskId) {
        form.baseLoadSource.sourceMode = 'EXISTING_SERVICE'
        form.baseLoadSource.simTaskId = latestProjectSimTask.value.taskId
        if (latestProjectSimTask.value.simYear) {
          form.simYear = Number(latestProjectSimTask.value.simYear)
        }
      }
      if (rooftopSummary.value?.exists && rooftopSummary.value?.recommendedCapacityKw != null) {
        await applyRooftopCapacity(false)
      } else if (pvEstimateSummary.value?.exists && Number(pvEstimateSummary.value.capacityKw) > 0) {
        form.pvInstalledCap = Number(Number(pvEstimateSummary.value.capacityKw).toFixed(2))
      }
      if (activePvBaselineDataset.value) {
        form.pvBaselineSource.sourceMode = 'EXISTING_SERVICE'
        form.pvBaselineSource.datasetId = activePvBaselineDataset.value.datasetId
        form.pvBaselineSource.scaleFactor = 1.0
        form.pvBaselineSource.targetAnnualEnergyKwh = null
        syncPvBaseCapRefFromSelectedDataset()
      }
      if (activeHeatPumpDataset.value) {
        form.heatPumpSource.sourceMode = 'EXISTING_SERVICE'
        form.heatPumpSource.datasetId = activeHeatPumpDataset.value.datasetId
        form.heatPumpSource.scaleFactor = 1.0
        form.heatPumpSource.targetAnnualEnergyKwh = null
      } else if (heatPumpSummary.value?.strategyExists) {
        form.heatPumpSource.sourceMode = 'EXISTING_SERVICE'
        form.heatPumpSource.datasetId = null
        form.heatPumpSource.scaleFactor = 1.0
        form.heatPumpSource.targetAnnualEnergyKwh = null
      }
    }

    if (needFreshSim) {
      await runSimulation(true, false)
      if (autoRefreshReason) {
        if (canEditPvStorage.value) {
          await saveToProject(true, pid, true)
        }
        ElMessage.success(`已自动同步上游变更（${autoRefreshReason}）并完成最新 8760 重算`)
      }
    }
  } finally {
    hydrating.value = false
    hasInitialized.value = true
  }
}

watch(
  () => projectStore.currentProjectId,
  async (newPid, oldPid) => {
    if (!hasInitialized.value || !newPid || newPid === oldPid) return
    if (oldPid) {
      const oldClean = Boolean(simResult.value) && lastSimulatedDigest.value === computeSimDigest(oldPid)
      await saveToProject(true, oldPid, oldClean)
    }
    await loadSavedForProject(newPid)
  }
)

onMounted(async () => {
  await loadSavedForProject(projectStore.currentProjectId || 1)
})

onUnmounted(() => {
  chartResizer.dispose()
  if (hasInitialized.value) {
    const pid = form.projectId || projectStore.currentProjectId || 1
    const clean = Boolean(simResult.value) && lastSimulatedDigest.value === computeSimDigest(pid)
    saveToProject(true, pid, clean)
  }
  balanceChart?.dispose()
  socTariffChart?.dispose()
  workdayBarChart?.dispose()
  heatmapChart?.dispose()
})
</script>

<style scoped>
.pipe-node {
  background: rgba(255, 255, 255, 0.56);
  border: 1px solid rgba(255, 255, 255, 0.84);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.92), 0 4px 12px -4px rgba(15, 23, 42, 0.05);
  border-radius: 12px;
  padding: 11px 13px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 6px;
}
.pipe-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}
.pipe-step {
  font-size: 12px;
  font-weight: 600;
  color: #475569;
}
.pipe-body {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 13px;
  color: #0f172a;
  font-variant-numeric: tabular-nums;
}
.pipe-sub {
  font-size: 11.5px;
  color: #64748b;
  line-height: 1.4;
}
.pipe-ellipsis {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pipe-foot {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-top: 4px;
  border-top: 1px dashed #e2e8f0;
}
.section-subhead {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  margin: 16px 0 12px;
  padding-left: 8px;
  border-left: 3px solid var(--es-primary);
}
.linkage-divider {
  color: #cbd5e1;
}
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.param-form :deep(.el-form-item) {
  margin-bottom: 0;
}
.param-form :deep(.el-form-item__label) {
  white-space: nowrap;
}
.param-form :deep(.el-input-number.is-controls-right .el-input__wrapper) {
  padding-left: 10px;
  padding-right: 36px;
}
.input-with-action,
.pair-inputs {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
}
.pair-sep {
  color: #94a3b8;
  flex-shrink: 0;
}
.source-box {
  background: rgba(255, 255, 255, 0.54);
  border: 1px solid rgba(255, 255, 255, 0.82);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.92);
  border-radius: 12px;
  padding: 12px;
  height: 100%;
  box-sizing: border-box;
}
.source-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
  font-size: 13px;
  color: #0f172a;
  margin-bottom: 8px;
}
.source-sub {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #475569;
  flex-wrap: wrap;
}
.empty-ext-hint {
  font-size: 12px;
  color: #64748b;
  line-height: 1.6;
}
.ext-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 80px;
  overflow-y: auto;
}
.ext-item {
  display: flex;
  align-items: center;
  gap: 6px;
}
.tou-schedule-strip {
  background: rgba(255, 255, 255, 0.54);
  border: 1px solid rgba(255, 255, 255, 0.82);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.92);
  border-radius: 12px;
  padding: 10px 12px;
  margin-bottom: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.tou-season-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  flex-wrap: wrap;
}
.tou-season-label {
  font-size: 12px;
  font-weight: 600;
  color: #334155;
  min-width: 155px;
  line-height: 22px;
  flex-shrink: 0;
}
.tou-hours-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  flex: 1;
}
.tou-hour-tag {
  font-size: 11px;
  padding: 0 5px;
}
.kpi-price-tip {
  cursor: help;
  border-bottom: 1px dashed #cbd5e1;
}
.text-primary { color: var(--es-primary); }
.text-success { color: var(--es-success-deep); }
.text-warning { color: var(--es-warning-deep); }
.text-danger { color: var(--es-danger-deep); }
.text-info { color: var(--es-success-deep); }
.bill-ledger-strip {
  margin-top: 12px;
  padding: 11px 16px;
  background: rgba(255, 255, 255, 0.68);
  border: 1px solid rgba(255, 255, 255, 0.86);
  border-left: 3px solid var(--es-success);
  border-radius: 12px;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.94), var(--es-shadow-card);
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 13px;
  color: #1e293b;
  font-variant-numeric: tabular-nums;
}
.ledger-main {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.ledger-highlight {
  font-family: var(--es-font-mono, monospace);
  color: var(--es-success-deep);
  font-size: 15px;
}
.formula-guide-wrap {
  padding: 4px 2px;
}
.guide-section-title {
  font-size: 14px;
  font-weight: 700;
  color: #1e293b;
  margin: 4px 0 10px;
  padding-left: 8px;
  border-left: 3px solid var(--es-primary);
}
.formula-step-card {
  background: rgba(255, 255, 255, 0.56);
  border: 1px solid rgba(255, 255, 255, 0.82);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.9);
  border-radius: 10px;
  padding: 12px 14px;
  height: 100%;
  box-sizing: border-box;
}
.step-badge {
  font-size: 13px;
  font-weight: 700;
  color: #0369a1;
  margin-bottom: 8px;
}
.calc-list {
  margin: 0;
  padding-left: 18px;
  font-size: 13px;
  line-height: 1.85;
  color: #334155;
}
.calc-list code {
  background: #e2e8f0;
  padding: 1px 5px;
  border-radius: 3px;
  font-size: 12px;
  color: #0f172a;
}
.accounting-notes-box {
  background: rgba(255, 255, 255, 0.56);
  border: 1px solid rgba(255, 255, 255, 0.82);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.9);
  border-radius: 10px;
  padding: 10px 14px;
}
.note-line {
  font-size: 13px;
  line-height: 1.8;
  color: #334155;
}
.pv-equiv-bar {
  margin-top: 8px;
  background: #fdf6ec;
  border: 1px solid #faecd8;
  border-radius: 4px;
  padding: 4px 8px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.pv-equiv-bar .equiv-main {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  font-size: 12px;
}
.pv-equiv-bar .equiv-title {
  color: #d97706;
  font-weight: 500;
}
.pv-equiv-bar .equiv-hours {
  color: #1f2937;
  font-size: 13px;
  font-weight: 700;
  margin-left: 2px;
}
.target-calib-tag {
  margin-top: 6px;
  padding: 4px 10px;
  background: var(--es-primary-soft);
  border: 1px solid var(--es-primary-soft-border);
  border-radius: 6px;
  font-size: 12px;
  color: var(--es-primary-active);
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
</style>
