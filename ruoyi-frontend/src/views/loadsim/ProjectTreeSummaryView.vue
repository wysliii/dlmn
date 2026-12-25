<template>
  <div class="tree-summary-page">
    <!-- 顶部统计范围控制栏 -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="page-header">
          <div class="header-left-group">
            <div class="es-banner-icon" style="width: 34px; height: 34px; border-radius: 8px">
              <el-icon :size="18"><DataAnalysis /></el-icon>
            </div>
            <span class="header-title">项目综合汇总与总表导出</span>
            <el-tag v-if="summaryData.rootProjectName" type="success" effect="dark">
              当前统计范围：{{ summaryData.rootProjectName }}
            </el-tag>
          </div>
          <div class="header-actions">
            <el-button type="primary" :loading="executing" @click="handleExecuteSummary(false)">
              <el-icon><Cpu /></el-icon> 执行合并统计
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:pvstorage:exec')"
              type="warning"
              plain
              :loading="executing"
              @click="handleExecuteSummary(true)"
            >
              <el-icon><RefreshRight /></el-icon> 补算缺失/过期光储并统计
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:project:export')"
              type="success"
              :loading="exporting"
              @click="handleExportMaster"
            >
              <el-icon><Download /></el-icon> 导出树级汇总总表 (.xlsx)
            </el-button>
          </div>
        </div>
      </template>

      <div class="filter-bar">
        <div class="filter-item">
          <span class="filter-label">统计根节点：</span>
          <el-tree-select
            v-model="query.projectId"
            :data="treeSelectData"
            node-key="projectId"
            :props="{ label: 'projectName', children: 'children', value: 'projectId' }"
            check-strictly
            default-expand-all
            filterable
            style="width: 260px"
            @change="fetchSummary"
          >
            <template #default="{ data }">
              <span>
                <el-tag
                  size="small"
                  :type="data.nodeType === 'GROUP' ? 'warning' : 'primary'"
                  effect="plain"
                  style="margin-right: 6px"
                >
                  {{ data.nodeType === 'GROUP' ? '分组' : '项目' }}
                </el-tag>
                {{ data.projectName }}
              </span>
            </template>
          </el-tree-select>
        </div>

        <div class="filter-item">
          <span class="filter-label">年份口径：</span>
          <el-select v-model="query.simYear" clearable placeholder="全部年份" style="width: 125px" @change="fetchSummary">
            <el-option label="全部年份" :value="null" />
            <el-option v-for="y in yearOptions" :key="y" :label="`${y} 年`" :value="y" />
          </el-select>
        </div>

        <div class="filter-item">
          <span class="filter-label">计费聚合口径：</span>
          <el-radio-group v-model="query.aggregationMode" size="small" @change="fetchSummary">
            <el-radio-button label="INDEPENDENT_SUM">分户独立累加</el-radio-button>
            <el-radio-button label="UNIFIED_PARK_BUS">园区共母线互济</el-radio-button>
          </el-radio-group>
        </div>

        <div class="filter-item">
          <el-checkbox v-model="query.onlyCalculated" @change="fetchSummary">
            仅统计已测算项目
          </el-checkbox>
        </div>

        <div class="filter-item">
          <el-checkbox v-model="includeHourly8760">
            导出总表附带 8760 逐时合并 Sheet
          </el-checkbox>
        </div>

        <div v-if="checkedLeafIds.length > 0" class="filter-item">
          <el-tag type="primary" closable @close="clearCheckedFilter">
            已锁定勾选子项目：{{ checkedLeafIds.length }} 个
          </el-tag>
          <el-button size="small" type="primary" link @click="fetchSummary">按勾选重算</el-button>
        </div>
      </div>
    </el-card>

    <!-- 上游配置变更待重算警告横幅 -->
    <el-alert
      v-if="Number(summaryData.staleNodeCount || 0) > 0"
      type="warning"
      show-icon
      :closable="false"
      style="margin-bottom: 12px"
    >
      <template #title>
        <div style="display: flex; align-items: center; justify-content: space-between; width: 100%; gap: 12px; flex-wrap: wrap">
          <span>
            检测到 <strong>{{ summaryData.staleNodeCount }}</strong> 个子项目因日历、负荷基线或分组共享配置变更而处于“待重算”状态，当前统计可能使用旧版测算结果。
          </span>
          <el-button
            v-if="authStore.hasPermi('loadsim:pvstorage:exec')"
            type="warning"
            size="small"
            :loading="executing"
            @click="handleExecuteSummary(true)"
          >
            立即补算并刷新
          </el-button>
        </div>
      </template>
    </el-alert>

    <!-- 园区共母线协同互济指标卡片 -->
    <el-card
      v-if="query.aggregationMode === 'UNIFIED_PARK_BUS' && summaryData.parkBusMetrics"
      class="box-card summary-strip-card"
      shadow="never"
      style="margin-bottom: 12px; border-color: #93c5fd; background: #eff6ff"
    >
      <div class="summary-strip" style="align-items: center">
        <el-tag type="primary" effect="dark" size="small">园区共母线协同互济指标</el-tag>
        <span>
          <strong>园区同时峰值负荷：</strong>{{ fmtNum(summaryData.parkBusMetrics.coincidentPeakLoadKw) }} kW
          （分户峰值累加 {{ fmtNum(summaryData.parkBusMetrics.sumIndividualPeakLoadKw) }} kW · 同时率
          <b>{{ (Number(summaryData.parkBusMetrics.coincidenceFactor || 0) * 100).toFixed(2) }}%</b>）
        </span>
        <span class="sep">|</span>
        <span><strong>跨项目光伏互济电量：</strong>{{ fmtKwh(summaryData.parkBusMetrics.interProjectMutualPvKwh) }}</span>
        <span class="sep">|</span>
        <span>
          <strong>共母线自用率：</strong><b>{{ fmtPct(summaryData.parkBusMetrics.unifiedBusSelfUseRate) }}</b>
          （分户独立 {{ fmtPct(summaryData.parkBusMetrics.independentPvSelfUseRate) }}） · 共母线弃光 {{ fmtKwh(summaryData.parkBusMetrics.unifiedBusCurtailmentKwh) }}
        </span>
        <span class="sep">|</span>
        <span>
          <strong>共母线网供电量：</strong>{{ fmtKwh(summaryData.parkBusMetrics.unifiedBusGridBuyKwh) }} · 同时过载 {{ summaryData.parkBusMetrics.coincidentOverloadHours || 0 }} h
        </span>
      </div>
    </el-card>

    <!-- 核心汇总 KPI 卡片（CSS Grid 5/3/2 列响应式） -->
    <div class="summary-kpi-grid" v-loading="loading">
      <div class="kpi-tile">
        <div class="kpi-label">统计覆盖项目数</div>
        <div class="kpi-val text-blue">
          {{ rootRollup.pvCalculatedCount || 0 }} <small>/ {{ rootRollup.projectCount || 0 }} 项</small>
        </div>
        <div class="kpi-sub">
          屋面评估 {{ rootRollup.rooftopCalculatedCount || 0 }} · 8760负荷 {{ rootRollup.simTaskProjectCount || 0 }}
        </div>
      </div>
      <div class="kpi-tile">
        <div class="kpi-label">合并装机与设备容量</div>
        <div class="kpi-val text-indigo">
          {{ fmtNum(rootRollup.pvInstalledCapKw) }} <small>kWp</small>
        </div>
        <div class="kpi-sub">
          储能 {{ fmtNum(rootRollup.essMaxCapacityKwh) }} kWh · 变压器 {{ fmtNum(rootRollup.transformerPowerKw) }} kW
        </div>
      </div>
      <div class="kpi-tile">
        <div class="kpi-label">合并全年总负荷 / 网供</div>
        <div class="kpi-val text-teal">
          {{ fmtKwh(rootRollup.totalLoadKwh) }}
        </div>
        <div class="kpi-sub">
          电网供电 {{ fmtKwh(rootRollup.totalGridSupplyKwh) }} · 热泵 {{ fmtKwh(rootRollup.totalHeatPumpKwh) }}
        </div>
      </div>
      <div class="kpi-tile">
        <div class="kpi-label">合并光伏发电与消纳</div>
        <div class="kpi-val text-green">
          {{ fmtKwh(rootRollup.totalPvGenKwh) }}
        </div>
        <div class="kpi-sub">
          直供 {{ fmtKwh(rootRollup.totalPvDirectKwh) }} · 自用率 <b>{{ fmtPct(rootRollup.pvSelfUseRate) }}</b> · 弃光率 {{ fmtPct(rootRollup.pvCurtailmentRate) }}
        </div>
      </div>
      <div class="kpi-tile kpi-highlight">
        <div class="kpi-label">合并光储全年总收益</div>
        <div class="kpi-val text-amber">
          ¥{{ fmtNum(rootRollup.totalCombinedRevenueYuan) }}
        </div>
        <div class="kpi-sub">
          光伏 ¥{{ fmtNum(rootRollup.totalPvRevenueYuan) }} + 储能 ¥{{ fmtNum(rootRollup.totalEssRevenueYuan) }}
        </div>
        <div class="kpi-sub">
          <el-tooltip placement="bottom">
            <template #content>
              <div style="line-height: 1.65">
                <div>按总发电单价 = ¥{{ fmtNum(rootRollup.totalPvRevenueYuan) }} ÷ {{ fmtNum(rootRollup.totalPvGenKwh) }} kWh = {{ fmtPrice4(rootRollup.pvAvgPriceByGen, rootRollup.totalPvRevenueYuan, rootRollup.totalPvGenKwh) }} 元/kWh</div>
                <div>按实际消纳单价 = ¥{{ fmtNum(rootRollup.totalPvRevenueYuan) }} ÷ {{ fmtNum(pvConsumedOf(rootRollup)) }} kWh = {{ fmtPrice4(rootRollup.pvAvgPriceByConsumed, rootRollup.totalPvRevenueYuan, pvConsumedOf(rootRollup)) }} 元/kWh</div>
              </div>
            </template>
            <span class="kpi-price-tip">
              光伏计算单价：发电 <b>{{ fmtPrice4(rootRollup.pvAvgPriceByGen, rootRollup.totalPvRevenueYuan, rootRollup.totalPvGenKwh) }}</b> / 消纳 <b>{{ fmtPrice4(rootRollup.pvAvgPriceByConsumed, rootRollup.totalPvRevenueYuan, pvConsumedOf(rootRollup)) }}</b> 元/kWh
            </span>
          </el-tooltip>
        </div>
      </div>
    </div>

    <!-- 第二排摘要条（屋面评估 + 365外推 + 8760基础负荷） -->
    <el-card class="box-card summary-strip-card" shadow="never">
      <div class="summary-strip">
        <span><strong>365天外推年收益合计：</strong>¥{{ fmtNum(rootRollup.annualExtrapolatedTotalRev) }} 元（光伏 ¥{{ fmtNum(rootRollup.annualExtrapolatedPvRev) }}（按发电单价 {{ fmtPrice4(null, rootRollup.annualExtrapolatedPvRev, rootRollup.totalPvGenKwh) }} 元/kWh） / 储能 ¥{{ fmtNum(rootRollup.annualExtrapolatedEssRev) }}）</span>
        <span class="sep">|</span>
        <span><strong>屋面光伏汇总：</strong>物理装机 {{ fmtNum(rootRollup.roofPhysicalCapacityKw) }} kW ({{ rootRollup.roofPhysicalModuleCount || 0 }} 块) · 推荐装机 {{ fmtNum(rootRollup.roofRecommendedCapacityKw) }} kW ({{ rootRollup.roofRecommendedModuleCount || 0 }} 块)</span>
        <span class="sep">|</span>
        <span><strong>基础负荷 8760 汇总：</strong>{{ rootRollup.batchCount || 0 }} 份负荷表 · {{ rootRollup.aggregatedDayCount || 0 }} 实测天 · 年电量 {{ fmtNum(rootRollup.simTotalActiveEnergyWh) }} kWh</span>
      </div>
    </el-card>

    <!-- 可视化对比图表 -->
    <el-row :gutter="16" style="margin-bottom: 16px">
      <el-col :xs="24" :lg="8">
        <el-card shadow="never">
          <template #header>
            <div class="card-title">子项目光储收益与发电量排行</div>
          </template>
          <div ref="compareChartRef" style="width: 100%; height: 290px"></div>
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="8">
        <el-card shadow="never">
          <template #header>
            <div class="card-title">12个月合并发电量 / 总负荷 / 自用率</div>
          </template>
          <div ref="monthlyChartRef" style="width: 100%; height: 290px"></div>
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="8">
        <el-card shadow="never">
          <template #header>
            <div class="card-title">24小时典型日合并功率平衡曲线</div>
          </template>
          <div ref="typicalChartRef" style="width: 100%; height: 290px"></div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 多标签页汇总明细表 -->
    <el-card class="box-card" shadow="never">
      <el-tabs v-model="activeTab">
        <!-- Tab 1: 树级汇总与项目明细 -->
        <el-tab-pane label="树级汇总与项目明细" name="tree">
          <div class="tab-toolbar">
            <span style="font-size: 13px; color: #606266">
              勾选左侧复选框后可点击上方“按勾选重算”或在导出总表中仅导出指定子项目；分组行显示下属全部分支小计。
            </span>
            <el-button v-if="checkedLeafIds.length > 0" size="small" @click="clearCheckedFilter">
              清除勾选 ({{ checkedLeafIds.length }})
            </el-button>
          </div>
          <el-table
            ref="summaryTableRef"
            :data="summaryData.treeNodes || []"
            row-key="projectId"
            default-expand-all
            :tree-props="{ children: 'children' }"
            :row-class-name="summaryRowClass"
            border
            size="small"
            max-height="560"
            @selection-change="handleRowSelection"
          >
            <el-table-column type="selection" width="44" align="center" :selectable="(row) => row.nodeType !== 'GROUP'" />
            <el-table-column prop="projectName" label="项目 / 分组层级" min-width="220" fixed="left">
              <template #default="{ row }">
                <span style="display: inline-flex; align-items: center; gap: 5px">
                  <el-icon v-if="row.nodeType === 'GROUP'" color="#f59e0b"><Folder /></el-icon>
                  <el-icon v-else color="var(--es-primary)"><Document /></el-icon>
                  <span :style="{ fontWeight: row.nodeType === 'GROUP' ? 700 : 500 }">{{ row.projectName }}</span>
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="pvStatusLabel" label="测算状态" width="175" align="center">
              <template #default="{ row }">
                <el-tag
                  size="small"
                  :type="row.nodeType === 'GROUP' ? 'warning' : (row.metrics?.pvCalculatedCount > 0 ? 'success' : 'info')"
                >
                  {{ row.pvStatusLabel }}
                </el-tag>
                <el-tooltip
                  v-if="row.pvStale || row.rooftopStale || (row.nodeType === 'GROUP' && row.hasStaleModules)"
                  :content="row.pvStaleReason || row.rooftopStaleReason || `含 ${row.staleNodeCount || 1} 个待重算子项`"
                  placement="top"
                >
                  <el-tag type="danger" size="small" effect="plain" style="margin-left: 4px">待重算</el-tag>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column label="光伏装机(kWp)" width="115" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.pvInstalledCapKw) }}</template>
            </el-table-column>
            <el-table-column label="储能(kWh)" width="100" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.essMaxCapacityKwh) }}</template>
            </el-table-column>
            <el-table-column label="全年总负荷(kWh)" width="135" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalLoadKwh) }}</template>
            </el-table-column>
            <el-table-column label="光伏发电量(kWh)" width="135" align="right">
              <template #default="{ row }">
                <span style="color: #67C23A; font-weight: 600">{{ fmtNum(row.metrics?.totalPvGenKwh) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="光伏直供(kWh)" width="125" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalPvDirectKwh) }}</template>
            </el-table-column>
            <el-table-column label="自用率(%)" width="95" align="right">
              <template #default="{ row }">{{ fmtPct(row.metrics?.pvSelfUseRate) }}</template>
            </el-table-column>
            <el-table-column label="光伏弃电(kWh)" width="120" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalPvCurtailmentKwh) }}</template>
            </el-table-column>
            <el-table-column label="电网供电(kWh)" width="125" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalGridSupplyKwh) }}</template>
            </el-table-column>
            <el-table-column label="8760光伏收益(元)" width="130" align="right">
              <template #default="{ row }">
                <span style="color: #E6A23C; font-weight: 700">{{ fmtNum(row.metrics?.totalPvRevenueYuan) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="光伏发电单价(元/kWh)" width="135" align="right">
              <template #default="{ row }">
                {{ fmtPrice4(row.metrics?.pvAvgPriceByGen, row.metrics?.totalPvRevenueYuan, row.metrics?.totalPvGenKwh) }}
              </template>
            </el-table-column>
            <el-table-column label="光伏消纳单价(元/kWh)" width="135" align="right">
              <template #default="{ row }">
                {{ fmtPrice4(row.metrics?.pvAvgPriceByConsumed, row.metrics?.totalPvRevenueYuan, pvConsumedOf(row.metrics)) }}
              </template>
            </el-table-column>
            <el-table-column label="储能收益(元)" width="115" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalEssRevenueYuan) }}</template>
            </el-table-column>
            <el-table-column label="365外推总收益(元)" width="135" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.annualExtrapolatedTotalRev) }}</template>
            </el-table-column>
            <el-table-column label="屋面推荐(kW)" width="110" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.roofRecommendedCapacityKw) }}</template>
            </el-table-column>
            <el-table-column label="8760负荷(kWh)" width="125" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.simTotalActiveEnergyWh) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="110" align="center" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-if="row.nodeType !== 'GROUP' && authStore.canNavigate('/loadsim/pv-storage', 'loadsim:pvstorage:view')"
                  type="primary"
                  link
                  size="small"
                  @click="jumpToPvProject(row.projectId)"
                >
                  进入测算
                </el-button>
                <el-button
                  v-else-if="row.nodeType === 'GROUP' && row.projectId !== query.projectId"
                  type="success"
                  link
                  size="small"
                  @click="focusSubtree(row.projectId)"
                >
                  下钻统计
                </el-button>
                <span v-else style="color: #909399; font-size: 12px">当前根</span>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- Tab 2: 源网荷储测算平铺合并表 -->
        <el-tab-pane label="源网荷储测算合并表（含总计）" name="pvFlat">
          <el-table
            :data="summaryData.leafProjects || []"
            border
            stripe
            size="small"
            show-summary
            :summary-method="getPvFlatSummary"
            max-height="540"
          >
            <el-table-column type="index" label="#" width="50" align="center" />
            <el-table-column prop="treePath" label="层级路径" min-width="200" show-overflow-tooltip />
            <el-table-column prop="projectName" label="项目名称" min-width="170" />
            <el-table-column prop="pvStatusLabel" label="测算状态" width="145" align="center">
              <template #default="{ row }">
                <span>{{ row.pvStatusLabel }}</span>
                <el-tooltip
                  v-if="row.pvStale || row.rooftopStale"
                  :content="row.pvStaleReason || row.rooftopStaleReason || '上游参数已更新'"
                  placement="top"
                >
                  <el-tag type="danger" size="small" effect="plain" style="margin-left: 4px">待重算</el-tag>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column prop="metrics.pvInstalledCapKw" label="光伏装机(kWp)" width="115" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.pvInstalledCapKw) }}</template>
            </el-table-column>
            <el-table-column prop="metrics.essMaxCapacityKwh" label="储能(kWh)" width="100" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.essMaxCapacityKwh) }}</template>
            </el-table-column>
            <el-table-column prop="metrics.totalLoadKwh" label="总负荷(kWh)" width="125" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalLoadKwh) }}</template>
            </el-table-column>
            <el-table-column prop="metrics.totalPvGenKwh" label="光伏发电(kWh)" width="125" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalPvGenKwh) }}</template>
            </el-table-column>
            <el-table-column prop="metrics.totalPvDirectKwh" label="光伏直供(kWh)" width="125" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalPvDirectKwh) }}</template>
            </el-table-column>
            <el-table-column prop="metrics.pvSelfUseRate" label="自用率(%)" width="95" align="right">
              <template #default="{ row }">{{ fmtPct(row.metrics?.pvSelfUseRate) }}</template>
            </el-table-column>
            <el-table-column prop="metrics.totalPvCurtailmentKwh" label="弃电量(kWh)" width="115" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalPvCurtailmentKwh) }}</template>
            </el-table-column>
            <el-table-column prop="metrics.totalPvRevenueYuan" label="光伏收益(元)" width="125" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalPvRevenueYuan) }}</template>
            </el-table-column>
            <el-table-column prop="metrics.pvAvgPriceByGen" label="光伏发电单价(元/kWh)" width="135" align="right">
              <template #default="{ row }">
                {{ fmtPrice4(row.metrics?.pvAvgPriceByGen, row.metrics?.totalPvRevenueYuan, row.metrics?.totalPvGenKwh) }}
              </template>
            </el-table-column>
            <el-table-column prop="metrics.pvAvgPriceByConsumed" label="光伏消纳单价(元/kWh)" width="135" align="right">
              <template #default="{ row }">
                {{ fmtPrice4(row.metrics?.pvAvgPriceByConsumed, row.metrics?.totalPvRevenueYuan, pvConsumedOf(row.metrics)) }}
              </template>
            </el-table-column>
            <el-table-column prop="metrics.totalEssRevenueYuan" label="储能收益(元)" width="115" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalEssRevenueYuan) }}</template>
            </el-table-column>
            <el-table-column prop="metrics.totalCombinedRevenueYuan" label="光储合计收益(元)" width="130" align="right">
              <template #default="{ row }">{{ fmtNum(row.metrics?.totalCombinedRevenueYuan) }}</template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- Tab 3: 12个月合并统计 -->
        <el-tab-pane label="12个月合并统计" name="monthly">
          <el-table :data="summaryData.monthlyMerged || []" border stripe size="small">
            <el-table-column prop="monthLabel" label="月份" width="85" align="center" />
            <el-table-column label="基础负荷(kWh)" align="right">
              <template #default="{ row }">{{ fmtNum(row.baseLoadKwh) }}</template>
            </el-table-column>
            <el-table-column label="热泵负荷(kWh)" align="right">
              <template #default="{ row }">{{ fmtNum(row.heatPumpKwh) }}</template>
            </el-table-column>
            <el-table-column label="总负荷(kWh)" align="right">
              <template #default="{ row }">{{ fmtNum(row.totalLoadKwh) }}</template>
            </el-table-column>
            <el-table-column label="光伏发电(kWh)" align="right">
              <template #default="{ row }">{{ fmtNum(row.pvGenKwh) }}</template>
            </el-table-column>
            <el-table-column label="光伏直供(kWh)" align="right">
              <template #default="{ row }">{{ fmtNum(row.pvDirectKwh) }}</template>
            </el-table-column>
            <el-table-column label="自用率(%)" width="95" align="right">
              <template #default="{ row }">{{ fmtPct(row.pvSelfUseRate) }}</template>
            </el-table-column>
            <el-table-column label="弃电量(kWh)" align="right">
              <template #default="{ row }">{{ fmtNum(row.pvCurtailmentKwh) }}</template>
            </el-table-column>
            <el-table-column label="电网供电(kWh)" align="right">
              <template #default="{ row }">{{ fmtNum(row.gridSupplyKwh) }}</template>
            </el-table-column>
            <el-table-column label="光伏收益(元)" align="right">
              <template #default="{ row }">{{ fmtNum(row.pvRevenueYuan) }}</template>
            </el-table-column>
            <el-table-column label="光伏发电单价(元/kWh)" width="135" align="right">
              <template #default="{ row }">
                {{ fmtPrice4(row.pvAvgPriceByGen, row.pvRevenueYuan, row.pvGenKwh) }}
              </template>
            </el-table-column>
            <el-table-column label="光伏消纳单价(元/kWh)" width="135" align="right">
              <template #default="{ row }">
                {{ fmtPrice4(row.pvAvgPriceByConsumed, row.pvRevenueYuan, pvConsumedOf(row)) }}
              </template>
            </el-table-column>
            <el-table-column label="储能收益(元)" align="right">
              <template #default="{ row }">{{ fmtNum(row.essRevenueYuan) }}</template>
            </el-table-column>
            <el-table-column label="光储合计收益(元)" align="right">
              <template #default="{ row }">
                <strong style="color: #E6A23C">{{ fmtNum(row.combinedRevenueYuan) }}</strong>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- Tab 4: 365天逐日合并明细 -->
        <el-tab-pane label="365天逐日合并明细" name="daily365">
          <el-table :data="summaryData.daily365Merged || []" border stripe size="small" max-height="500">
            <el-table-column prop="date" label="日期" width="120" align="center" />
            <el-table-column prop="month" label="月份" width="80" align="center" />
            <el-table-column prop="workdayType" label="日类型" width="120" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.workdayType === 'WORKDAY' ? 'primary' : 'warning'">
                  {{ row.workdayType === 'WORKDAY' ? '工作日' : '非工作日' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="合并日总负荷(kWh)" align="right">
              <template #default="{ row }">{{ fmtNum(row.totalLoadKwh) }}</template>
            </el-table-column>
            <el-table-column label="合并日光伏发电(kWh)" align="right">
              <template #default="{ row }">{{ fmtNum(row.pvGenKwh) }}</template>
            </el-table-column>
            <el-table-column label="合并日光伏收益(元)" align="right">
              <template #default="{ row }">{{ fmtNum(row.pvRevenueYuan) }}</template>
            </el-table-column>
            <el-table-column label="日光伏发电单价(元/kWh)" width="140" align="right">
              <template #default="{ row }">{{ fmtPrice4(null, row.pvRevenueYuan, row.pvGenKwh) }}</template>
            </el-table-column>
            <el-table-column label="合并日储能收益(元)" align="right">
              <template #default="{ row }">{{ fmtNum(row.essRevenueYuan) }}</template>
            </el-table-column>
            <el-table-column label="合并日总收益(元)" align="right">
              <template #default="{ row }">{{ fmtNum(row.combinedRevenueYuan) }}</template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import echarts, { canInitChart, createChartResizeController } from '@/utils/echarts'
import { ElMessage } from 'element-plus'
import { projectApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'

const route = useRoute()
const router = useRouter()
const projectStore = useProjectStore()
const authStore = useAuthStore()

const loading = ref(false)
const executing = ref(false)
const exporting = ref(false)
const includeHourly8760 = ref(false)
const activeTab = ref('tree')
const checkedLeafIds = ref([])

const summaryData = ref({
  rootProjectId: null,
  rootProjectName: '',
  aggregationMode: 'INDEPENDENT_SUM',
  staleNodeCount: 0,
  parkBusMetrics: null,
  rootSummary: {},
  treeNodes: [],
  leafProjects: [],
  monthlyMerged: [],
  typicalDay24hMerged: [],
  daily365Merged: []
})

const yearOptions = [2024, 2025, 2026, 2027, 2028]
const query = reactive({
  projectId: null,
  simYear: null,
  onlyCalculated: false,
  aggregationMode: 'INDEPENDENT_SUM'
})

const treeSelectData = computed(() => {
  if (projectStore.projectTree?.length) return projectStore.projectTree
  return projectStore.projects || []
})

const rootRollup = computed(() => summaryData.value?.rootSummary?.rollup || {})

const compareChartRef = ref(null)
const monthlyChartRef = ref(null)
const typicalChartRef = ref(null)
let compareChart = null
let monthlyChart = null
let typicalChart = null

const fmtNum = (v) => {
  const n = Number(v)
  if (!Number.isFinite(n)) return '0.00'
  return n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}
const fmtKwh = (v) => `${fmtNum(v)} kWh`
const fmtPct = (v) => `${Number(v || 0).toFixed(2)}%`

const pvConsumedOf = (m) => {
  if (!m) return 0
  if (m.totalPvConsumedKwh != null) return Math.max(0, Number(m.totalPvConsumedKwh) || 0)
  if (m.pvConsumedKwh != null) return Math.max(0, Number(m.pvConsumedKwh) || 0)
  const gen = Number(m.totalPvGenKwh ?? m.pvGenKwh ?? 0) || 0
  const cur = Number(m.totalPvCurtailmentKwh ?? m.pvCurtailmentKwh ?? 0) || 0
  return Math.max(0, gen - cur)
}

const fmtPrice4 = (val, rev = 0, denom = 0) => {
  if (val != null && val !== '' && Number.isFinite(Number(val))) {
    const n = Number(val)
    if (n > 0 || Math.abs(Number(rev || 0)) <= 1e-9) {
      return n.toFixed(4)
    }
  }
  const r = Number(rev || 0)
  const d = Number(denom || 0)
  return d > 1e-9 ? (r / d).toFixed(4) : '0.0000'
}

const summaryRowClass = ({ row }) => (row.nodeType === 'GROUP' ? 'summary-group-row' : '')

const handleRowSelection = (selection) => {
  checkedLeafIds.value = (selection || []).filter((r) => r.nodeType !== 'GROUP').map((r) => r.projectId)
}

const clearCheckedFilter = () => {
  checkedLeafIds.value = []
  fetchSummary()
}

const focusSubtree = (pid) => {
  query.projectId = pid
  checkedLeafIds.value = []
  fetchSummary()
}

const jumpToPvProject = (pid) => {
  projectStore.setCurrentProjectId(pid)
  router.push('/loadsim/pv-storage')
}

const getPvFlatSummary = ({ columns, data }) => {
  const sums = []
  const r = rootRollup.value || {}
  columns.forEach((col, index) => {
    if (index === 0) {
      sums[index] = '总计'
      return
    }
    if (index === 2) {
      sums[index] = `共 ${data.length} 项`
      return
    }
    const prop = col.property
    if (prop === 'metrics.pvInstalledCapKw') sums[index] = fmtNum(r.pvInstalledCapKw)
    else if (prop === 'metrics.essMaxCapacityKwh') sums[index] = fmtNum(r.essMaxCapacityKwh)
    else if (prop === 'metrics.totalLoadKwh') sums[index] = fmtNum(r.totalLoadKwh)
    else if (prop === 'metrics.totalPvGenKwh') sums[index] = fmtNum(r.totalPvGenKwh)
    else if (prop === 'metrics.totalPvDirectKwh') sums[index] = fmtNum(r.totalPvDirectKwh)
    else if (prop === 'metrics.pvSelfUseRate') sums[index] = fmtPct(r.pvSelfUseRate)
    else if (prop === 'metrics.totalPvCurtailmentKwh') sums[index] = fmtNum(r.totalPvCurtailmentKwh)
    else if (prop === 'metrics.totalPvRevenueYuan') sums[index] = fmtNum(r.totalPvRevenueYuan)
    else if (prop === 'metrics.pvAvgPriceByGen') sums[index] = fmtPrice4(r.pvAvgPriceByGen, r.totalPvRevenueYuan, r.totalPvGenKwh)
    else if (prop === 'metrics.pvAvgPriceByConsumed') sums[index] = fmtPrice4(r.pvAvgPriceByConsumed, r.totalPvRevenueYuan, pvConsumedOf(r))
    else if (prop === 'metrics.totalEssRevenueYuan') sums[index] = fmtNum(r.totalEssRevenueYuan)
    else if (prop === 'metrics.totalCombinedRevenueYuan') sums[index] = fmtNum(r.totalCombinedRevenueYuan)
    else sums[index] = ''
  })
  return sums
}

const fetchSummary = async () => {
  loading.value = true
  try {
    const params = {
      ...(query.projectId ? { projectId: query.projectId } : {}),
      ...(query.simYear ? { simYear: query.simYear } : {}),
      onlyCalculated: query.onlyCalculated,
      aggregationMode: query.aggregationMode,
      ...(checkedLeafIds.value.length > 0 ? { selectedProjectIds: checkedLeafIds.value.join(',') } : {})
    }
    const res = await projectApi.treeSummary(params)
    summaryData.value = res.data || {}
    if (!query.projectId && res.data?.rootProjectId) {
      query.projectId = res.data.rootProjectId
    }
    await nextTick()
    renderCharts()
  } finally {
    loading.value = false
  }
}

const handleExecuteSummary = async (recalcMissing = false) => {
  executing.value = true
  try {
    const res = await projectApi.executeTreeSummary({
      projectId: query.projectId,
      simYear: query.simYear,
      onlyCalculated: query.onlyCalculated,
      recalcMissing,
      aggregationMode: query.aggregationMode,
      selectedProjectIds: checkedLeafIds.value
    })
    summaryData.value = res.data || {}
    ElMessage.success(recalcMissing ? '已完成缺失/过期项目补算与树级合并统计！' : '树级合并统计执行完成！')
    await nextTick()
    renderCharts()
  } finally {
    executing.value = false
  }
}

const handleExportMaster = async () => {
  exporting.value = true
  try {
    const rootName = summaryData.value?.rootProjectName || '项目树'
    const yearTag = query.simYear ? `_${query.simYear}年` : ''
    await projectApi.exportTreeSummary(
      {
        projectId: query.projectId,
        simYear: query.simYear,
        onlyCalculated: query.onlyCalculated,
        includeHourly8760: includeHourly8760.value,
        aggregationMode: query.aggregationMode,
        selectedProjectIds: checkedLeafIds.value
      },
      `${rootName}_光伏与负荷树级汇总总表${yearTag}.xlsx`
    )
    ElMessage.success('树级汇总总表导出成功！')
  } finally {
    exporting.value = false
  }
}

const renderCharts = () => {
  renderCompareChart()
  renderMonthlyChart()
  renderTypicalChart()
}

const renderCompareChart = () => {
  if (!compareChartRef.value) return
  chartResizer.observe(compareChartRef.value)
  if (!canInitChart(compareChartRef.value)) return
  if (!compareChart) compareChart = echarts.init(compareChartRef.value)
  const leaves = [...(summaryData.value.leafProjects || [])]
    .sort((a, b) => Number(b.metrics?.totalPvRevenueYuan || 0) - Number(a.metrics?.totalPvRevenueYuan || 0))
    .slice(0, 12)
  compareChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { top: 0, data: ['光伏收益(元)', '光伏装机(kWp)'] },
    grid: { left: 55, right: 45, top: 36, bottom: 55 },
    xAxis: {
      type: 'category',
      data: leaves.map((l) => l.projectName),
      axisLabel: { rotate: 28, fontSize: 11 }
    },
    yAxis: [
      { type: 'value', name: '收益(元)' },
      { type: 'value', name: '装机(kWp)' }
    ],
    series: [
      {
        name: '光伏收益(元)',
        type: 'bar',
        data: leaves.map((l) => Number((l.metrics?.totalPvRevenueYuan || 0).toFixed(2))),
        itemStyle: { color: '#E6A23C' }
      },
      {
        name: '光伏装机(kWp)',
        type: 'line',
        yAxisIndex: 1,
        data: leaves.map((l) => Number((l.metrics?.pvInstalledCapKw || 0).toFixed(2))),
        itemStyle: { color: '#409EFF' }
      }
    ]
  }, true)
}

const renderMonthlyChart = () => {
  if (!monthlyChartRef.value) return
  chartResizer.observe(monthlyChartRef.value)
  if (!canInitChart(monthlyChartRef.value)) return
  if (!monthlyChart) monthlyChart = echarts.init(monthlyChartRef.value)
  const ms = summaryData.value.monthlyMerged || []
  monthlyChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { top: 0 },
    grid: { left: 58, right: 45, top: 36, bottom: 28 },
    xAxis: { type: 'category', data: ms.map((m) => m.monthLabel) },
    yAxis: [
      { type: 'value', name: '电量(kWh)' },
      { type: 'value', name: '自用率(%)', min: 0, max: 100 }
    ],
    series: [
      {
        name: '总负荷',
        type: 'bar',
        data: ms.map((m) => m.totalLoadKwh),
        itemStyle: { color: '#409EFF' }
      },
      {
        name: '光伏发电',
        type: 'bar',
        data: ms.map((m) => m.pvGenKwh),
        itemStyle: { color: '#67C23A' }
      },
      {
        name: '自用率(%)',
        type: 'line',
        yAxisIndex: 1,
        smooth: true,
        data: ms.map((m) => m.pvSelfUseRate),
        itemStyle: { color: '#E6A23C' }
      }
    ]
  }, true)
}

const renderTypicalChart = () => {
  if (!typicalChartRef.value) return
  chartResizer.observe(typicalChartRef.value)
  if (!canInitChart(typicalChartRef.value)) return
  if (!typicalChart) typicalChart = echarts.init(typicalChartRef.value)
  const pts = summaryData.value.typicalDay24hMerged || []
  typicalChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { top: 0, type: 'scroll' },
    grid: { left: 52, right: 20, top: 36, bottom: 28 },
    xAxis: { type: 'category', data: pts.map((p) => p.timeLabel) },
    yAxis: { type: 'value', name: '功率(kW)' },
    series: [
      { name: '合并总负荷', type: 'line', smooth: true, data: pts.map((p) => p.totalLoadKw), itemStyle: { color: '#409EFF' } },
      { name: '合并光伏出力', type: 'line', smooth: true, areaStyle: { opacity: 0.15 }, data: pts.map((p) => p.pvPowerKw), itemStyle: { color: '#67C23A' } },
      { name: '合并光伏直供', type: 'line', smooth: true, data: pts.map((p) => p.pvDirectKw), itemStyle: { color: '#E6A23C' } },
      { name: '合并电网供电', type: 'line', smooth: true, data: pts.map((p) => p.gridSupplyKw), itemStyle: { color: '#909399' } }
    ]
  }, true)
}

const handleResize = () => {
  if (compareChartRef.value && !compareChart && canInitChart(compareChartRef.value)) {
    renderCompareChart()
  } else {
    compareChart?.resize()
  }
  if (monthlyChartRef.value && !monthlyChart && canInitChart(monthlyChartRef.value)) {
    renderMonthlyChart()
  } else {
    monthlyChart?.resize()
  }
  if (typicalChartRef.value && !typicalChart && canInitChart(typicalChartRef.value)) {
    renderTypicalChart()
  } else {
    typicalChart?.resize()
  }
}
const chartResizer = createChartResizeController(handleResize)

onMounted(async () => {
  if (!projectStore.projectTree.length) {
    await projectStore.fetchProjects()
  }
  const qPid = Number(route.query.projectId)
  query.projectId = qPid > 0 ? qPid : projectStore.rootGroupNode?.projectId || null
  await fetchSummary()
})

onBeforeUnmount(() => {
  chartResizer.dispose()
  compareChart?.dispose()
  monthlyChart?.dispose()
  typicalChart?.dispose()
})
</script>

<style scoped>
.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.header-left-group {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.header-title {
  font-size: 16px;
  font-weight: 700;
  color: #1f2937;
}
.header-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.filter-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px;
}
.filter-item {
  display: flex;
  align-items: center;
  gap: 6px;
}
.filter-label {
  font-size: 13px;
  font-weight: 600;
  color: #303133;
}
.summary-kpi-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 12px;
}
.kpi-tile {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(255, 255, 255, 0.86);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.92), 0 6px 18px -8px rgba(15, 23, 42, 0.08);
  border-radius: 14px;
  padding: 12px 14px;
  min-width: 0;
  height: 100%;
  box-sizing: border-box;
}
.kpi-tile.kpi-highlight {
  background: rgba(255, 251, 235, 0.84);
  border-color: rgba(252, 211, 77, 0.8);
}
.kpi-label {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 4px;
}
.kpi-val {
  font-size: clamp(16px, 1.3vw, 19px);
  font-weight: 700;
  line-height: 1.25;
  word-break: break-all;
}
@media (max-width: 1439px) {
  .summary-kpi-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}
@media (max-width: 991px) {
  .summary-kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
.kpi-val small {
  font-size: 12px;
  font-weight: 500;
}
.kpi-sub {
  margin-top: 5px;
  font-size: 12px;
  color: #475569;
  line-height: 1.4;
}
.kpi-price-tip {
  cursor: help;
  border-bottom: 1px dashed #cbd5e1;
}
.text-blue { color: var(--es-primary); }
.text-indigo { color: #4338ca; }
.text-teal { color: #0f766e; }
.text-green { color: #059669; }
.text-amber { color: #d97706; }

.summary-strip-card :deep(.el-card__body) {
  padding: 10px 16px;
}
.summary-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 12px;
  color: #334155;
  line-height: 1.6;
}
.summary-strip .sep {
  color: #cbd5e1;
}
.card-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--es-text-primary);
}
.tab-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}
:deep(.summary-group-row) {
  background-color: #eff6ff !important;
}

@media (max-width: 768px) {
  .summary-strip .sep {
    display: none;
  }
}
</style>
