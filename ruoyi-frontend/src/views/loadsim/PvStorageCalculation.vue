<template>
  <div class="pv-storage-page">
    <!-- 1. 顶部参数与多源数据配置面板（可折叠卡片） -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <div style="display: flex; align-items: center; gap: 10px; flex-wrap: wrap">
            <el-icon color="#E6A23C" :size="20"><Sunny /></el-icon>
            <span class="header-title">
              【{{ projectStore.currentProject?.projectName || '当前项目' }}】光伏情况测算（光储荷 8760 仿真与全年节假日收益外推）
            </span>
            <el-button link type="primary" @click="configCollapsed = !configCollapsed">
              {{ configCollapsed ? '展开参数配置' : '收起参数配置' }}
            </el-button>
          </div>
          <div style="display: flex; gap: 10px; flex-wrap: wrap">
            <el-button type="primary" :loading="simulating" @click="runSimulation(true)">
              <el-icon><Cpu /></el-icon> 执行 8760 光储荷仿真
            </el-button>
            <el-button v-if="canEditPvStorage" type="primary" plain :loading="saving" @click="saveToProject(false)">
              <el-icon><FolderChecked /></el-icon> 保存测算方案
            </el-button>
            <el-button v-if="authStore.hasPermi('loadsim:pvstorage:export')" type="success" plain :loading="exporting" @click="handleExportExcel">
              <el-icon><Download /></el-icon> 导出 25 列 8760 &amp; 365天报表 (.xlsx)
            </el-button>
          </div>
        </div>
      </template>

      <el-collapse-transition>
        <div v-show="!configCollapsed">
          <!-- 项目共享联动与滞后提示条 -->
          <div class="linkage-banner">
            <div class="linkage-items">
              <span v-if="rooftopSummary?.exists && rooftopSummary?.recommendedCapacityKw != null" class="linkage-chip">
                <strong>屋面光伏推荐：</strong>
                {{ Number(rooftopSummary.recommendedCapacityKw).toFixed(2) }} kW
                ({{ rooftopSummary.recommendedModuleCount }} 块 × {{ rooftopSummary.moduleRatedPowerW }} W)
                <el-button type="primary" link size="small" @click="applyRooftopCapacity(true)">
                  一键带入并重算
                </el-button>
              </span>
              <span v-else class="linkage-chip muted">
                屋面光伏评估：暂未保存推荐方案
              </span>
              <span class="linkage-divider">|</span>
              <span v-if="latestProjectSimTask" class="linkage-chip">
                <strong>项目 8760 基础负荷：</strong>
                任务 #{{ latestProjectSimTask.taskId }} ({{ latestProjectSimTask.simYear }}年 · {{ latestProjectSimTask.algorithmCode }})
              </span>
              <span v-else class="linkage-chip muted">
                项目 8760 基础负荷：暂无实测模拟任务
              </span>
              <el-tag v-if="isResultStale" type="warning" size="small" effect="dark" style="margin-left: 8px">
                参数或上游负荷已变动，待重算生效
              </el-tag>
            </div>
            <el-button link type="primary" size="small" @click="$router.push('/loadsim/rooftop-pv')">
              前往混凝土屋面光伏评估 →
            </el-button>
          </div>

          <!-- 硬件与容量参数区 -->
          <el-divider content-position="left">硬件与容量参数 (AB2 ~ AB10)</el-divider>
          <el-form :inline="true" :model="form" label-width="130px" size="default" class="param-form">
            <el-form-item label="测算年份">
              <el-input-number v-model="form.simYear" :min="2020" :max="2035" style="width: 120px" />
            </el-form-item>
            <el-form-item label="光伏装机容量(kWp)">
              <el-input-number v-model="form.pvInstalledCap" :min="0" :precision="2" style="width: 135px" />
              <el-popover placement="bottom" :width="420" trigger="click">
                <template #reference>
                  <el-button link type="primary" style="margin-left: 6px">组件块数联动</el-button>
                </template>
                <div style="font-size: 13px">
                  <div style="font-weight: 600; margin-bottom: 8px">三区域光伏组件块数联动计算 (基准: 282 块 = 187 kWp)</div>
                  <el-form label-width="110px" size="small">
                    <el-form-item label="餐厅组件(块)">
                      <el-input-number v-model="pvModules.canteen" :min="0" /> <span style="margin-left: 6px">(默认 9×11=99)</span>
                    </el-form-item>
                    <el-form-item label="大楼组件(块)">
                      <el-input-number v-model="pvModules.building" :min="0" /> <span style="margin-left: 6px">(默认 45×3=135)</span>
                    </el-form-item>
                    <el-form-item label="会商组件(块)">
                      <el-input-number v-model="pvModules.meeting" :min="0" /> <span style="margin-left: 6px">(默认 16×3=48)</span>
                    </el-form-item>
                    <el-form-item label="单块功率(Wp)">
                      <el-input-number v-model="pvModules.wpPerModule" :min="100" :max="1000" :precision="2" />
                    </el-form-item>
                  </el-form>
                  <el-button type="primary" size="small" @click="applyPvModulesCalc">
                    应用计算装机容量 ({{ ((pvModules.canteen + pvModules.building + pvModules.meeting) * pvModules.wpPerModule / 1000).toFixed(2) }} kWp)
                  </el-button>
                </div>
              </el-popover>
            </el-form-item>
            <el-form-item label="基准曲线装机(kWp)">
              <el-input-number v-model="form.pvBaseCapRef" :min="1" :precision="2" style="width: 125px" />
            </el-form-item>
            <el-form-item label="变压器容量(kW)">
              <el-input-number v-model="form.transformerPower" :min="1" :precision="1" style="width: 130px" />
              <el-button-group style="margin-left: 6px">
                <el-button size="small" @click="form.transformerPower = 1152">1152</el-button>
                <el-button size="small" @click="form.transformerPower = 576">576</el-button>
              </el-button-group>
            </el-form-item>
            <el-form-item label="储能额定容量(kWh)">
              <el-input-number v-model="form.essMaxCapacity" :min="0" :precision="1" style="width: 130px" />
              <el-button-group style="margin-left: 6px">
                <el-button size="small" @click="form.essMaxCapacity = 0">无储(0)</el-button>
                <el-button size="small" @click="form.essMaxCapacity = 800">800</el-button>
              </el-button-group>
            </el-form-item>
            <el-form-item label="储能最小预留(kWh)">
              <el-input-number v-model="form.essMinReserve" :min="0" :precision="1" style="width: 120px" />
            </el-form-item>
            <el-form-item label="储能初始SOC(kWh)">
              <el-input-number v-model="form.essInitSocKwh" :min="0" :precision="1" style="width: 120px" />
            </el-form-item>
            <el-form-item label="最大充/放功率(kW)">
              <el-input-number v-model="form.essMaxChargePower" :min="0" :precision="1" style="width: 110px" />
              <span style="margin: 0 4px">/</span>
              <el-input-number v-model="form.essMaxDischargePower" :min="0" :precision="1" style="width: 110px" />
            </el-form-item>
            <el-form-item label="充/放效率">
              <el-input-number v-model="form.essChargeEff" :min="0.1" :max="1" :step="0.01" :precision="2" style="width: 100px" />
              <span style="margin: 0 4px">/</span>
              <el-input-number v-model="form.essDischargeEff" :min="0.1" :max="1" :step="0.01" :precision="2" style="width: 100px" />
            </el-form-item>
            <el-form-item label="储能收益计费模式">
              <el-switch
                v-model="form.essRevenueIncludePvCharge"
                active-text="计算表模式(扣光伏充电)"
                inactive-text="8760模式(仅扣电网充电)"
              />
            </el-form-item>
          </el-form>

          <!-- 多源负荷输入切换区 -->
          <el-divider content-position="left">多源负荷与光伏基准输入配置（可插拔策略切换）</el-divider>
          <el-row :gutter="16">
            <!-- D列 日常基础负荷 -->
            <el-col :xs="24" :md="12" :lg="6">
              <div class="source-box">
                <div class="source-title">
                  <span>D列 · 日常基础负荷</span>
                  <el-tag size="small" :type="dataSourceStatus.BASE_LOAD?.ready ? 'success' : 'warning'">
                    {{ dataSourceStatus.BASE_LOAD?.ready ? '已有模块就绪' : '无实测将兜底' }}
                  </el-tag>
                </div>
                <el-select v-model="form.baseLoadSource.sourceMode" style="width: 100%; margin-bottom: 8px">
                  <el-option label="系统已有建筑8760模块 (EXISTING_SERVICE)" value="EXISTING_SERVICE" />
                  <el-option label="内置典型办公负荷曲线 (BUILTIN_STRATEGY)" value="BUILTIN_STRATEGY" />
                  <el-option label="上传/粘贴 Excel/CSV (FILE_UPLOAD)" value="FILE_UPLOAD" />
                  <el-option label="置零占位 (PENDING_ZERO)" value="PENDING_ZERO" />
                </el-select>
                <el-select
                  v-if="form.baseLoadSource.sourceMode === 'EXISTING_SERVICE'"
                  v-model="form.baseLoadSource.simTaskId"
                  clearable
                  size="small"
                  placeholder="自动匹配当前年份最新 8760 任务"
                  style="width: 100%; margin-bottom: 8px"
                >
                  <el-option
                    v-for="t in projectSimTasks"
                    :key="t.taskId"
                    :label="`#${t.taskId} | ${t.simYear}年 (${t.algorithmCode})`"
                    :value="t.taskId"
                  />
                </el-select>
                <div class="source-sub">
                  <span>缩放系数：</span>
                  <el-input-number v-model="form.baseLoadSource.scaleFactor" :min="0" :step="0.1" :precision="4" size="small" style="width: 110px" />
                  <el-button
                    v-if="form.baseLoadSource.sourceMode === 'FILE_UPLOAD'"
                    type="primary"
                    link
                    size="small"
                    @click="openImportDialog('BASE_LOAD')"
                  >
                    导入数据 ({{ form.baseLoadSource.customSeries?.length || 0 }} 点)
                  </el-button>
                </div>
              </div>
            </el-col>

            <!-- E列 热泵运行负荷 -->
            <el-col :xs="24" :md="12" :lg="6">
              <div class="source-box">
                <div class="source-title">
                  <span>E列 · 热泵运行负荷</span>
                  <el-tag size="small" type="primary">可配置12时段</el-tag>
                </div>
                <el-select v-model="form.heatPumpSource.sourceMode" style="width: 100%; margin-bottom: 8px">
                  <el-option label="内置12时段供暖制冷策略 (BUILTIN_STRATEGY)" value="BUILTIN_STRATEGY" />
                  <el-option label="对接系统热泵模块 (EXISTING_SERVICE)" value="EXISTING_SERVICE" />
                  <el-option label="上传自定义曲线 (FILE_UPLOAD)" value="FILE_UPLOAD" />
                  <el-option label="无热泵/待开发置零 (PENDING_ZERO)" value="PENDING_ZERO" />
                </el-select>
                <div class="source-sub">
                  <span>缩放系数：</span>
                  <el-input-number v-model="form.heatPumpSource.scaleFactor" :min="0" :step="0.1" :precision="4" size="small" style="width: 110px" />
                  <el-button
                    v-if="canEditPvStorage && form.heatPumpSource.sourceMode === 'FILE_UPLOAD'"
                    type="primary"
                    link
                    size="small"
                    @click="openImportDialog('HEAT_PUMP_LOAD')"
                  >
                    导入数据 ({{ form.heatPumpSource.customSeries?.length || 0 }} 点)
                  </el-button>
                </div>
              </div>
            </el-col>

            <!-- AE列 光伏基准出力 -->
            <el-col :xs="24" :md="12" :lg="6">
              <div class="source-box">
                <div class="source-title">
                  <span>AE列 · 光伏基准出力 (187kWp)</span>
                  <el-tag size="small" type="warning">按装机比例缩放</el-tag>
                </div>
                <el-select v-model="form.pvBaselineSource.sourceMode" style="width: 100%; margin-bottom: 8px">
                  <el-option label="内置典型全年辐照曲线 (BUILTIN_STRATEGY)" value="BUILTIN_STRATEGY" />
                  <el-option label="上传实测基准曲线 (FILE_UPLOAD)" value="FILE_UPLOAD" />
                  <el-option label="无光伏置零 (PENDING_ZERO)" value="PENDING_ZERO" />
                </el-select>
                <div class="source-sub">
                  <span>缩放系数：</span>
                  <el-input-number v-model="form.pvBaselineSource.scaleFactor" :min="0" :step="0.1" :precision="4" size="small" style="width: 110px" />
                  <el-button
                    v-if="canEditPvStorage && form.pvBaselineSource.sourceMode === 'FILE_UPLOAD'"
                    type="primary"
                    link
                    size="small"
                    @click="openImportDialog('PV_BASELINE')"
                  >
                    导入数据 ({{ form.pvBaselineSource.customSeries?.length || 0 }} 点)
                  </el-button>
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
                  当前未挂载充电桩/冷站/二期设备，F列默认置零 (0 kW)。
                </div>
                <div v-else class="ext-list">
                  <div v-for="(ext, idx) in form.otherLoadSources" :key="idx" class="ext-item">
                    <el-switch v-model="ext.enabled" size="small" />
                    <el-input v-model="ext.name" size="small" style="width: 90px" placeholder="负荷名称" />
                    <el-input-number
                      v-model="ext.scaleFactor"
                      :min="0"
                      :step="0.1"
                      :precision="4"
                      :controls="false"
                      size="small"
                      style="width: 64px"
                      title="缩放系数"
                    />
                    <el-button v-if="canEditPvStorage" link type="primary" size="small" @click="openImportDialog('OTHER_LOAD', idx)">
                      {{ ext.customSeries?.length ? `${ext.customSeries.length}点` : '导入' }}
                    </el-button>
                    <el-button v-if="canEditPvStorage" link type="danger" size="small" @click="form.otherLoadSources.splice(idx, 1)">删除</el-button>
                  </div>
                </div>
              </div>
            </el-col>
          </el-row>
        </div>
      </el-collapse-transition>
    </el-card>

    <!-- 2. 核心指标 KPI 看板（6 张卡片） -->
    <el-row :gutter="14" style="margin-top: 16px">
      <el-col :xs="24" :sm="12" :lg="4">
        <el-card shadow="hover" class="kpi-card">
          <div class="kpi-label">全年总负荷电量 (G列)</div>
          <div class="kpi-value text-primary">{{ fmtNum(kpi.totalLoadKwh) }} <small>kWh</small></div>
          <div class="kpi-sub">
            日常 {{ fmtPct(kpi.totalBaseLoadKwh, kpi.totalLoadKwh) }} · 热泵 {{ fmtPct(kpi.totalHeatPumpKwh, kpi.totalLoadKwh) }}
          </div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="4">
        <el-card shadow="hover" class="kpi-card">
          <div class="kpi-label">光伏全年总发电量 (I列)</div>
          <div class="kpi-value text-success">{{ fmtNum(kpi.totalPvGenKwh) }} <small>kWh</small></div>
          <div class="kpi-sub">
            直供负荷 {{ fmtNum(kpi.totalPvDirectKwh) }} kWh · 自用率 <b>{{ (kpi.pvSelfUseRate || 0).toFixed(2) }}%</b>
          </div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="4">
        <el-card shadow="hover" class="kpi-card">
          <div class="kpi-label">光伏全年弃电量 (N列)</div>
          <div class="kpi-value text-warning">{{ fmtNum(kpi.totalPvCurtailmentKwh) }} <small>kWh</small></div>
          <div class="kpi-sub">
            弃光率 <b>{{ (kpi.pvCurtailmentRate || 0).toFixed(2) }}%</b> · 余电充储 {{ fmtNum(kpi.totalEssChargeKwh) }} kWh
          </div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="4">
        <el-card shadow="hover" class="kpi-card">
          <div class="kpi-label" style="display: flex; justify-content: space-between; align-items: center">
            <span>光伏全年综合收益</span>
            <el-button link type="primary" size="small" @click="showExtrapolatedPvRev = !showExtrapolatedPvRev">
              {{ showExtrapolatedPvRev ? '切回8760' : '切至365外推' }}
            </el-button>
          </div>
          <div class="kpi-value text-danger">
            ¥{{ fmtNum(showExtrapolatedPvRev ? (simResult?.extrapolation365?.annualExtrapolatedPvRev || 0) : kpi.totalPvRevenueYuan) }}
          </div>
          <div class="kpi-sub">
            {{ showExtrapolatedPvRev ? '样本日×节假日外推 365 天' : '8760 逐时消纳电价累加' }}
          </div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="4">
        <el-card shadow="hover" class="kpi-card">
          <div class="kpi-label">热泵全年耗电与电费</div>
          <div class="kpi-value" style="color: #722ed1">{{ fmtNum(kpi.totalHeatPumpKwh) }} <small>kWh</small></div>
          <div class="kpi-sub">
            电费 ¥{{ fmtNum(kpi.totalHeatPumpCostYuan) }} · 均价 {{ (kpi.heatPumpAvgPrice || 0).toFixed(4) }} 元/kWh
          </div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="4">
        <el-card shadow="hover" class="kpi-card">
          <div class="kpi-label">储能净收益与告警小时</div>
          <div class="kpi-value text-info">¥{{ fmtNum(kpi.totalEssRevenueYuan) }}</div>
          <div class="kpi-sub">
            超载 <b :style="{ color: kpi.overloadHours > 0 ? '#F56C6C' : '#67C23A' }">{{ kpi.overloadHours || 0 }}h</b> ·
            缺电 <b :style="{ color: kpi.shortageHours > 0 ? '#F56C6C' : '#67C23A' }">{{ kpi.shortageHours || 0 }}h</b>
          </div>
        </el-card>
      </el-col>
    </el-row>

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
    <el-card shadow="never" style="margin-top: 16px">
      <el-tabs v-model="activeTab">
        <!-- Tab 1: 8760 逐时仿真明细表 (25列 A~Y) -->
        <el-tab-pane label="8760 逐时仿真明细表 (A~Y 25列)" name="hourly">
          <el-table :data="simResult?.hourlyRows || []" border stripe size="small" max-height="460" v-loading="simulating">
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
          </el-table>
          <div style="margin-top: 12px; display: flex; justify-content: flex-end">
            <el-pagination
              v-model:current-page="form.pageNum"
              v-model:page-size="form.pageSize"
              :page-sizes="[50, 100, 200, 500]"
              layout="total, sizes, prev, pager, next"
              :total="simResult?.totalHourlyCount || 0"
              @current-change="runSimulation(false)"
              @size-change="runSimulation(false)"
            />
          </div>
        </el-tab-pane>

        <!-- Tab 2: 全年 365 天光伏/储能收益外推表 -->
        <el-tab-pane label="全年 365 天光伏/储能收益外推表" name="extrapolation">
          <el-alert
            type="info"
            :closable="false"
            style="margin-bottom: 12px"
            :title="`引擎二外推汇总：样本天数 ${simResult?.extrapolation365?.sampleDayCount || 0} 天 → 映射全年 365 天光伏外推总收益 ¥${fmtNum(simResult?.extrapolation365?.annualExtrapolatedPvRev || 0)}，储能外推总收益 ¥${fmtNum(simResult?.extrapolation365?.annualExtrapolatedEssRev || 0)}`"
          />
          <el-table :data="simResult?.extrapolation365?.monthlyMatrix || []" border stripe size="small">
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
        <el-tab-pane label="热泵 12 时段策略与全年电费 (可配置)" name="heatpump">
          <el-alert
            v-if="form.heatPumpSource.sourceMode !== 'BUILTIN_STRATEGY'"
            type="warning"
            :closable="false"
            style="margin-bottom: 10px"
            :title="`提示：当前 E列热泵数据源为【${form.heatPumpSource.sourceMode}】，下表仅预览内置 12 时段策略能耗，主仿真按所选数据源计算。`"
          />
          <div style="display: flex; align-items: center; gap: 16px; margin-bottom: 12px; flex-wrap: wrap">
            <span>水泵基础功率 (kW)：<el-input-number v-model="hpConfig.pumpBasePower" :min="0" :precision="1" size="small" /></span>
            <span>单台热泵功率 (kW)：<el-input-number v-model="hpConfig.unitPower" :min="0" :precision="1" size="small" /></span>
            <el-button type="primary" size="small" @click="runSimulation(true)">应用热泵参数并重算</el-button>
            <el-tag type="success">
              365天总耗电：{{ fmtNum(simResult?.heatPump365?.annualTotalKwh || 0) }} kWh ｜
              总电费：¥{{ fmtNum(simResult?.heatPump365?.annualTotalCostYuan || 0) }} ｜
              均价：{{ (simResult?.heatPump365?.avgPriceYuanPerKwh || 0).toFixed(6) }} 元/kWh
            </el-tag>
          </div>
          <el-table :data="simResult?.heatPump365?.periodSummaries || []" border stripe size="small">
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

        <!-- Tab 4: 单一 10kV 分时电价与节假日配置表 (可配置) -->
        <el-tab-pane label="10kV 分时电价与节假日配置 (可配置)" name="tariff">
          <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; flex-wrap: wrap; gap: 10px">
            <span style="font-size: 13px; color: #606266">
              直接修改下表电价后点击「应用电价重算」，节假日日历复用系统【工作日历与节假日】模块（国办发明电〔2025〕7号）。
            </span>
            <div>
              <el-button size="small" @click="resetDefaultConfigs">恢复默认 10kV 电价</el-button>
              <el-button type="primary" size="small" @click="runSimulation(true)">应用电价重算</el-button>
            </div>
          </div>
          <el-table :data="tariffConfig.monthlyPrices" border stripe size="small">
            <el-table-column prop="month" label="月份" width="75" :formatter="(_, __, v) => v + '月'" />
            <el-table-column prop="seasonName" label="所属风季" width="95" />
            <el-table-column label="尖峰 (2)">
              <template #default="{ row }">
                <el-input-number v-if="row.sharpPrice !== null" v-model="row.sharpPrice" :step="0.01" :precision="6" size="small" style="width: 130px" />
                <span v-else style="color: #909399">-</span>
              </template>
            </el-table-column>
            <el-table-column label="峰 (1)">
              <template #default="{ row }">
                <el-input-number v-model="row.peakPrice" :step="0.01" :precision="6" size="small" style="width: 130px" />
              </template>
            </el-table-column>
            <el-table-column label="平 (0)">
              <template #default="{ row }">
                <el-input-number v-model="row.flatPrice" :step="0.01" :precision="6" size="small" style="width: 130px" />
              </template>
            </el-table-column>
            <el-table-column label="谷 (-1)">
              <template #default="{ row }">
                <el-input-number v-model="row.valleyPrice" :step="0.01" :precision="6" size="small" style="width: 130px" />
              </template>
            </el-table-column>
            <el-table-column label="深谷 (-2)">
              <template #default="{ row }">
                <el-input-number v-if="row.deepValleyPrice !== null" v-model="row.deepValleyPrice" :step="0.01" :precision="6" size="small" style="width: 130px" />
                <span v-else style="color: #909399">-</span>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 导入 Excel/CSV/粘贴文本弹窗 -->
    <el-dialog v-model="importDialog.visible" :title="`导入时序数据 (${importDialog.targetLabel})`" width="560px">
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
      <div style="margin: 12px 0 6px; font-size: 13px; color: #606266">或直接粘贴逐行/逗号分隔的功率数值 (kW)：</div>
      <el-input
        v-model="importDialog.textContent"
        type="textarea"
        :rows="6"
        placeholder="每行一个数值（支持 8760 行或样本日数据，支持带时间戳列）"
      />
      <template #footer>
        <el-button @click="importDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="importDialog.loading" @click="submitImportSeries">解析并应用</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onUnmounted, nextTick } from 'vue'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import { Sunny, Cpu, Download, Plus, FolderChecked } from '@element-plus/icons-vue'
import { pvStorageApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'

const projectStore = useProjectStore()
const authStore = useAuthStore()
const canEditPvStorage = computed(() => authStore.hasPermi('loadsim:pvstorage:exec'))

const configCollapsed = ref(false)
const simulating = ref(false)
const saving = ref(false)
const exporting = ref(false)
const hydrating = ref(false)
const hasInitialized = ref(false)
const showExtrapolatedPvRev = ref(false)
const balanceChartMode = ref('TYPICAL_24H')
const activeTab = ref('hourly')

const pvModules = reactive({
  canteen: 99,
  building: 135,
  meeting: 48,
  wpPerModule: 663.12
})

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
  essRevenueIncludePvCharge: false,
  baseLoadSource: { sourceMode: 'EXISTING_SERVICE', scaleFactor: 1.0, customSeries: null },
  heatPumpSource: { sourceMode: 'BUILTIN_STRATEGY', scaleFactor: 1.0, customSeries: null },
  pvBaselineSource: { sourceMode: 'BUILTIN_STRATEGY', scaleFactor: 1.0, customSeries: null },
  otherLoadSources: [],
  pageNum: 1,
  pageSize: 100
})

const tariffConfig = reactive({
  lowWindMonths: [6, 7, 8],
  highWindHourFlags: [],
  lowWindHourFlags: [],
  monthlyPrices: []
})

const hpConfig = reactive({
  pumpBasePower: 54.0,
  unitPower: 50.0,
  periods: []
})

const dataSourceStatus = reactive({})
const simResult = ref(null)

const kpi = computed(() => simResult.value?.kpi || {})

const importDialog = reactive({
  visible: false,
  targetCategory: 'BASE_LOAD',
  extIndex: -1,
  targetLabel: '',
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
const lastSimulatedDigest = ref('')

const applyPvModulesCalc = () => {
  const totalCount = (pvModules.canteen || 0) + (pvModules.building || 0) + (pvModules.meeting || 0)
  form.pvInstalledCap = Number(((totalCount * (pvModules.wpPerModule || 0)) / 1000).toFixed(2))
  ElMessage.success(`已联动更新光伏装机容量为 ${form.pvInstalledCap} kWp`)
}

const applyRooftopCapacity = async (autoRun = true) => {
  const rec = rooftopSummary.value
  if (!rec?.exists || rec?.recommendedCapacityKw == null) {
    ElMessage.info('当前项目尚未保存屋面光伏评估推荐装机容量')
    return
  }
  form.pvInstalledCap = Number(Number(rec.recommendedCapacityKw).toFixed(2))
  if (rec.recommendedModuleCount != null && rec.moduleRatedPowerW != null) {
    pvModules.canteen = Number(rec.recommendedModuleCount)
    pvModules.building = 0
    pvModules.meeting = 0
    pvModules.wpPerModule = Number(rec.moduleRatedPowerW)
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
    sourceMode: 'FILE_UPLOAD',
    enabled: true,
    scaleFactor: 1.0,
    customSeries: []
  })
}

const openImportDialog = (category, extIndex = -1) => {
  importDialog.targetCategory = category
  importDialog.extIndex = extIndex
  importDialog.file = null
  importDialog.fileList = []
  importDialog.textContent = ''
  importDialog.targetLabel =
    category === 'BASE_LOAD'
      ? 'D列 日常基础负荷'
      : category === 'HEAT_PUMP_LOAD'
      ? 'E列 热泵负荷'
      : category === 'PV_BASELINE'
      ? 'AE列 光伏基准出力'
      : 'F列 扩展负荷'
  importDialog.visible = true
}

const handleImportFileSelect = (uploadFile) => {
  importDialog.file = uploadFile.raw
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
    let res
    if (importDialog.file) {
      const fd = new FormData()
      fd.append('file', importDialog.file)
      res = await pvStorageApi.importSeries(fd)
    } else {
      res = await pvStorageApi.importSeriesText(importDialog.textContent)
    }
    const series = res.data?.series || []
    if (!series.length) {
      ElMessage.warning('未解析到有效数值，请检查文件或文本格式')
      return
    }
    if (importDialog.targetCategory === 'BASE_LOAD') {
      form.baseLoadSource.sourceMode = 'FILE_UPLOAD'
      form.baseLoadSource.customSeries = series
    } else if (importDialog.targetCategory === 'HEAT_PUMP_LOAD') {
      form.heatPumpSource.sourceMode = 'FILE_UPLOAD'
      form.heatPumpSource.customSeries = series
    } else if (importDialog.targetCategory === 'PV_BASELINE') {
      form.pvBaselineSource.sourceMode = 'FILE_UPLOAD'
      form.pvBaselineSource.customSeries = series
    } else if (importDialog.targetCategory === 'OTHER_LOAD' && importDialog.extIndex >= 0) {
      form.otherLoadSources[importDialog.extIndex].sourceMode = 'FILE_UPLOAD'
      form.otherLoadSources[importDialog.extIndex].customSeries = series
    }
    importDialog.visible = false
    ElMessage.success(`成功解析 ${series.length} 条逐时数据`)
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
  return JSON.stringify({ core, upstreamTaskId })
}

const isResultStale = computed(() => {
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
  if (cfg.pvModules && typeof cfg.pvModules === 'object') Object.assign(pvModules, cfg.pvModules)
  if (cfg.form && typeof cfg.form === 'object') {
    Object.assign(form, cfg.form)
    if (!form.baseLoadSource || typeof form.baseLoadSource !== 'object') {
      form.baseLoadSource = { sourceMode: 'EXISTING_SERVICE', simTaskId: null, scaleFactor: 1.0, customSeries: null }
    } else if (form.baseLoadSource.simTaskId === undefined) {
      form.baseLoadSource.simTaskId = null
    }
    if (!Array.isArray(form.otherLoadSources)) {
      form.otherLoadSources = []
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
  Object.assign(pvModules, { canteen: 99, building: 135, meeting: 48, wpPerModule: 663.12 })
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
    essRevenueIncludePvCharge: false,
    baseLoadSource: { sourceMode: 'EXISTING_SERVICE', simTaskId: null, scaleFactor: 1.0, customSeries: null },
    heatPumpSource: { sourceMode: 'BUILTIN_STRATEGY', scaleFactor: 1.0, customSeries: null },
    pvBaselineSource: { sourceMode: 'BUILTIN_STRATEGY', scaleFactor: 1.0, customSeries: null },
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
  try {
    localStorage.setItem(getStorageKey(pid), JSON.stringify(snapshot))
  } catch (_) {}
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
      ElMessage.success(shouldIncludeResult ? '光伏情况测算方案与仿真结果已保存！' : '测算参数已保存（待重新执行仿真）！')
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
  if (res.data?.tariffConfig) Object.assign(tariffConfig, res.data.tariffConfig)
  if (res.data?.heatPumpConfig) Object.assign(hpConfig, res.data.heatPumpConfig)
  ElMessage.success('已恢复默认 10kV 分时电价与热泵策略参数')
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
  if (cfgRes.data?.tariffConfig) Object.assign(tariffConfig, cfgRes.data.tariffConfig)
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
        { name: '总负荷(G)', type: 'line', smooth: true, data: pts.map((p) => p.totalLoadKw.toFixed(2)), itemStyle: { color: '#409EFF' } },
        { name: '光伏出力(I)', type: 'line', smooth: true, areaStyle: { opacity: 0.15 }, data: pts.map((p) => p.pvPowerKw.toFixed(2)), itemStyle: { color: '#67C23A' } },
        { name: '光伏直供(K)', type: 'line', smooth: true, data: pts.map((p) => p.pvDirectKw.toFixed(2)), itemStyle: { color: '#E6A23C' } },
        { name: '电网供电(V)', type: 'line', smooth: true, data: pts.map((p) => p.gridSupplyKw.toFixed(2)), itemStyle: { color: '#909399' } },
        { name: '充电桩余量(Y)', type: 'line', smooth: true, lineStyle: { type: 'dashed' }, data: pts.map((p) => p.evAvailableKw.toFixed(2)), itemStyle: { color: '#9C27B0' } },
        {
          name: '变压器上限(AB9)',
          type: 'line',
          symbol: 'none',
          lineStyle: { type: 'dotted', color: '#F56C6C', width: 2 },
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
        { name: '总负荷电量', type: 'bar', data: ms.map((m) => m.totalLoadKwh.toFixed(0)), itemStyle: { color: '#409EFF' } },
        { name: '光伏发电量', type: 'bar', data: ms.map((m) => m.pvGenKwh.toFixed(0)), itemStyle: { color: '#67C23A' } },
        { name: '电网购电量', type: 'bar', data: ms.map((m) => m.gridSupplyKwh.toFixed(0)), itemStyle: { color: '#909399' } }
      ]
    }, true)
  }
}

const renderSocTariffChart = () => {
  if (!socTariffChartRef.value || !simResult.value) return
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
      { name: '储能电量 SOC(U)', type: 'line', smooth: true, areaStyle: { opacity: 0.2 }, data: pts.map((p) => p.socKwh.toFixed(2)), itemStyle: { color: '#409EFF' } },
      { name: '分时电价(C)', type: 'line', step: 'end', yAxisIndex: 1, data: pts.map((p) => p.tariff.toFixed(4)), itemStyle: { color: '#F56C6C' } }
    ]
  }, true)
}

const renderWorkdayBarChart = () => {
  if (!workdayBarChartRef.value || !simResult.value) return
  if (!workdayBarChart) workdayBarChart = echarts.init(workdayBarChartRef.value)
  const mat = simResult.value.extrapolation365?.monthlyMatrix || []
  workdayBarChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { top: 0 },
    grid: { left: 50, right: 20, top: 36, bottom: 30 },
    xAxis: { type: 'category', data: mat.map((m) => m.month + '月') },
    yAxis: { type: 'value', name: '日均收益 (元)' },
    series: [
      { name: '工作日日均收益', type: 'bar', data: mat.map((m) => m.workdayAvgPvRev.toFixed(2)), itemStyle: { color: '#409EFF' } },
      { name: '非工作日日均收益', type: 'bar', data: mat.map((m) => m.nonWorkdayAvgPvRev.toFixed(2)), itemStyle: { color: '#67C23A' } }
    ]
  }, true)
}

const renderHeatmapChart = () => {
  if (!heatmapChartRef.value || !simResult.value) return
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
      inRange: { color: ['#ebedf0', '#9be9a8', '#40c463', '#30a14e', '#216e39'] }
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
  balanceChart?.resize()
  socTariffChart?.resize()
  workdayBarChart?.resize()
  heatmapChart?.resize()
}

const loadSavedForProject = async (pid) => {
  hydrating.value = true
  try {
    resetToInitialFormDefaults(pid)
    await Promise.all([loadInitMetadata(pid), projectStore.fetchSharedContext(pid)])
    form.projectId = pid
    let loaded = false
    let needFreshSim = true
    try {
      const res = await pvStorageApi.getSaved(pid, { silentError: true })
      if (res.data?.exists && res.data?.config) {
        applyConfigSnapshot(res.data.config)
        form.projectId = pid
        loaded = true
        const savedDigest = res.data.config.savedSimDigest || ''
        const currentDigest = computeSimDigest(pid)
        if (res.data.result && (!savedDigest || savedDigest === currentDigest)) {
          simResult.value = res.data.result
          lastSimulatedDigest.value = currentDigest
          needFreshSim = false
          await nextTick()
          renderAllCharts()
        }
      }
    } catch (_) {}

    if (!loaded) {
      const raw = localStorage.getItem(getStorageKey(pid))
      if (raw) {
        try {
          applyConfigSnapshot(JSON.parse(raw))
          form.projectId = pid
          loaded = true
        } catch (_) {}
      }
    }

    if (!loaded && rooftopSummary.value?.exists && rooftopSummary.value?.recommendedCapacityKw != null) {
      await applyRooftopCapacity(false)
    }

    if (needFreshSim) {
      await runSimulation(true, false)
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
  window.addEventListener('resize', handleResize)
  await loadSavedForProject(projectStore.currentProjectId || 1)
})

onUnmounted(() => {
  if (hasInitialized.value) {
    const pid = form.projectId || projectStore.currentProjectId || 1
    const clean = Boolean(simResult.value) && lastSimulatedDigest.value === computeSimDigest(pid)
    saveToProject(true, pid, clean)
  }
  window.removeEventListener('resize', handleResize)
  balanceChart?.dispose()
  socTariffChart?.dispose()
  workdayBarChart?.dispose()
  heatmapChart?.dispose()
})
</script>

<style scoped>
.linkage-banner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 8px 12px;
  margin-bottom: 10px;
  background: #f0f9ff;
  border: 1px solid #bae6fd;
  border-radius: 6px;
  font-size: 12px;
  color: #0369a1;
}
.linkage-items {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.linkage-chip.muted {
  color: #64748b;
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
.header-title {
  font-size: 16px;
  font-weight: 700;
  color: #303133;
}
.param-form :deep(.el-form-item) {
  margin-bottom: 10px;
}
.source-box {
  background: #f8fafc;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 12px;
  height: 100%;
}
.source-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
  font-size: 13px;
  margin-bottom: 8px;
}
.source-sub {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #606266;
}
.empty-ext-hint {
  font-size: 12px;
  color: #909399;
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
.kpi-card {
  height: 108px;
}
.kpi-label {
  font-size: 13px;
  color: #909399;
  margin-bottom: 6px;
}
.kpi-value {
  font-size: 21px;
  font-weight: 700;
  margin-bottom: 4px;
}
.kpi-value small {
  font-size: 12px;
  font-weight: 400;
}
.kpi-sub {
  font-size: 12px;
  color: #606266;
}
.text-primary { color: #409EFF; }
.text-success { color: #67C23A; }
.text-warning { color: #E6A23C; }
.text-danger { color: #F56C6C; }
.text-info { color: #00897B; }
</style>
