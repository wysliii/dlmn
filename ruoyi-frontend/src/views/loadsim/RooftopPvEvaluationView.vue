<template>
  <div class="rooftop-pv-page">
    <!-- 顶部标题栏与快捷操作 -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="page-header">
          <div class="header-left-group">
            <div class="es-banner-icon" style="width: 34px; height: 34px; border-radius: 8px">
              <el-icon :size="18"><Grid /></el-icon>
            </div>
            <span class="header-title">
              【{{ projectStore.currentProject?.projectName || '当前项目' }}】混凝土屋面光伏容量简要评估
            </span>
            <el-tag size="small" type="info" effect="plain">CAD 1:1 工程排布图</el-tag>
          </div>
          <div class="header-actions">
            <el-button v-if="canEditRooftop" type="primary" size="small" :loading="evaluating" @click="handleEvaluateClick">
              <el-icon><Cpu /></el-icon> 立即评估计算
            </el-button>
            <el-button v-if="canEditRooftop" type="primary" size="small" plain :loading="saving" @click="handleSaveClick">
              <el-icon><FolderChecked /></el-icon> 保存评估方案
            </el-button>
            <el-button v-if="canEditRooftop" size="small" plain :disabled="form.disabledSlots.length === 0" @click="clearObstacles">
              <el-icon><Delete /></el-icon> 清空避障 ({{ form.disabledSlots.length }})
            </el-button>
            <el-button v-if="canExportRooftop" type="success" size="small" plain @click="exportCadSvg">
              <el-icon><Download /></el-icon> 导出 CAD 图纸 (.svg)
            </el-button>
            <el-button v-if="canEditRooftop" type="primary" size="small" plain @click="openEarthMeasureWindow">
              <el-icon><Location /></el-icon> 谷歌地球测量
            </el-button>
            <el-button
              v-if="authStore.canNavigate('/pv/generation-estimate', 'loadsim:pvestimate:view')"
              size="small"
              plain
              @click="$router.push('/pv/generation-estimate')"
            >
              <el-icon><Sunny /></el-icon> 光伏发电量计算
            </el-button>
            <el-button
              v-if="authStore.canNavigate('/loadsim/pv-storage', 'loadsim:pvstorage:view')"
              type="warning"
              size="small"
              plain
              @click="goToPvStorage"
            >
              带入源网荷储 ({{ fmtKw(evalResult?.recommendedCapacityKw) }} kW) <el-icon><ArrowRight /></el-icon>
            </el-button>
          </div>
        </div>
      </template>

      <!-- 项目联动状态条 -->
      <div class="linkage-strip">
        <span>
          <strong>项目共享联动：</strong>
          <template v-if="latestProjectSimTask">
            已关联 8760 任务 #{{ latestProjectSimTask.taskId }} ({{ latestProjectSimTask.simYear }}年 · {{ latestProjectSimTask.algorithmCode }})
          </template>
          <template v-else>
            当前项目暂无 8760 负荷任务（开启 8760 模式时将使用内置典型负荷兜底<template v-if="authStore.canNavigate('/loadsim/simulation-8760', 'loadsim:sim:list')">，
            <el-button link type="primary" size="small" style="padding: 0; height: auto" @click="$router.push('/loadsim/simulation-8760')">
              前往 8760 负荷模拟 →
            </el-button></template>）
          </template>
          <span style="margin: 0 8px; color: #cbd5e1">|</span>
          <template v-if="projectPvStorageSummary?.exists">
            已配置光储测算方案（可复用 E列热泵与 F列扩展负荷 · 当前测算装机 {{ fmtKw(projectPvStorageSummary.pvInstalledCap) }} kWp）
          </template>
          <template v-else>
            尚未保存光储测算方案（推荐装机可直接同步至光储测算）
          </template>
          <template v-if="evalResult?.loadConsumptionStats?.dataSourceUsed">
            <span style="margin: 0 8px; color: #cbd5e1">|</span>
            本次消纳口径：<b>{{ evalResult.loadConsumptionStats.dataSourceUsed }}</b>
          </template>
          <span style="margin: 0 8px; color: #cbd5e1">|</span>
          <template v-if="hasValidProjectCoords(projectStore.currentProject)">
            项目位置：<el-tag size="small" type="success" effect="plain">
              {{ formatProjectLocationSummary(projectStore.currentProject) || '已定位' }}
              ({{ Number(projectStore.currentProject?.longitude).toFixed(4) }}°E, {{ Number(projectStore.currentProject?.latitude).toFixed(4) }}°N)
            </el-tag>
          </template>
          <template v-else>
            项目位置：<el-button v-if="authStore.canNavigate('/loadsim/project-manage', 'loadsim:project:list')" link type="primary" size="small" @click="$router.push('/loadsim/project-manage')">未设置坐标，前往项目管理补充 →</el-button><span v-else style="color: #94a3b8">未设置坐标</span>
          </template>
        </span>
      </div>

      <!-- 核心评估 KPI 摘要条（6 项指标，CSS Grid 6/3/2 列响应式） -->
      <div class="rooftop-kpi-grid">
        <div class="kpi-tile">
          <div class="kpi-label">
            {{
              evalResult?.polygonMode
                ? (form.buildings.length > 1 ? '当前楼栋多边形排布' : '多边形有效排布')
                : (form.buildings.length > 1 ? '当前楼栋排布矩阵' : '阵列排布矩阵')
            }}
          </div>
          <div class="kpi-val text-blue">
            <template v-if="evalResult?.polygonMode">
              {{ activeBuildingEval?.theoreticalModuleCount ?? evalResult?.theoreticalModuleCount ?? 0 }} <small>块</small>
            </template>
            <template v-else>
              {{ evalResult?.rowCount ?? 0 }} 行 × {{ evalResult?.colsPerRow ?? 0 }} 列
            </template>
          </div>
          <div class="kpi-sub">
            <template v-if="evalResult?.polygonMode">
              有效 {{ evalResult?.rowCount ?? 0 }} 行 · 实测 {{ fmtM(evalResult?.roofAreaM2) }} m²
            </template>
            <template v-else-if="form.buildings.length > 1">
              本栋 {{ activeBuildingEval?.theoreticalModuleCount ?? 0 }} 块 · 多栋共 {{ evalResult?.theoreticalModuleCount ?? 0 }} 块
            </template>
            <template v-else>
              理论可排 {{ evalResult?.theoreticalModuleCount ?? 0 }} 块
            </template>
          </div>
        </div>
        <div class="kpi-tile">
          <div class="kpi-label">障碍物避让扣减</div>
          <div class="kpi-val text-gray">
            {{ evalResult?.obstacleDeductionCount ?? 0 }} <small>块</small>
          </div>
          <div class="kpi-sub">
            点选 {{ evalResult?.disabledSlotCount ?? 0 }} · 手填 {{ evalResult?.manualObstacleDeductionCount ?? 0 }}
          </div>
        </div>
        <div class="kpi-tile">
          <div class="kpi-label">屋面物理装机上限</div>
          <div class="kpi-val text-indigo">
            {{ fmtKw(evalResult?.physicalCapacityKw) }} <small>kW</small>
          </div>
          <div class="kpi-sub">物理可装 {{ evalResult?.physicalModuleCount ?? 0 }} 块</div>
        </div>
        <div class="kpi-tile">
          <div class="kpi-label">{{ evalResult?.polygonMode ? '实测屋面面积 / 周长' : '北 / 东侧剩余边距' }}</div>
          <div class="kpi-val text-teal">
            <template v-if="evalResult?.polygonMode">
              {{ fmtM(evalResult?.roofAreaM2) }} <small>m²</small>
            </template>
            <template v-else>
              {{ fmtM(evalResult?.northRemainDistanceM) }} / {{ fmtM(evalResult?.eastWestRemainDistanceM) }} <small>m</small>
            </template>
          </div>
          <div class="kpi-sub">
            <template v-if="evalResult?.polygonMode">
              周长 {{ fmtM(evalResult?.roofPerimeterM) }} m · 女儿墙 ≥ {{ fmtM(evalResult?.parapetDistanceNsM ?? form.parapetDistance) }} m
            </template>
            <template v-else>
              女儿墙规范 ≥ {{ fmtM(evalResult?.parapetDistanceNsM ?? form.parapetDistance) }} m
            </template>
          </div>
        </div>
        <div class="kpi-tile">
          <div class="kpi-label">消纳负荷上限</div>
          <div class="kpi-val" :class="evalResult?.consumptionLimitKw != null ? 'text-amber' : 'text-muted'">
            <template v-if="evalResult?.consumptionLimitKw != null">
              {{ fmtKw(evalResult.consumptionLimitKw) }} <small>kW</small>
            </template>
            <template v-else>未开启限制</template>
          </div>
          <div class="kpi-sub">
            {{
              evalResult?.maxModulesByConsumption != null
                ? `折算上限 ${evalResult.maxModulesByConsumption} 块`
                : form.buildings.length > 1 && form.multiMergeMode === 'INDEPENDENT_LOAD' && evalResult?.consumptionLimitKw != null
                  ? '各栋独立消纳上限之和'
                  : '按物理容量全额装机'
            }}
          </div>
        </div>
        <div class="kpi-tile kpi-highlight" :class="isLoadLimited ? 'is-load-limited' : 'is-area-limited'">
          <div class="kpi-label">
            {{ form.buildings.length > 1 ? `同场所合并推荐总装机 (${enabledBuildingCount}栋)` : '最终推荐装机方案' }}
          </div>
          <div class="kpi-val">
            {{ fmtKw(evalResult?.recommendedCapacityKw) }} <small>kW</small>
          </div>
          <div class="kpi-sub" style="display: flex; align-items: center; justify-content: space-between; gap: 4px; flex-wrap: wrap">
            <span><b>{{ evalResult?.recommendedModuleCount ?? 0 }}</b> 块组件</span>
            <el-tag size="small" :type="isLoadLimited ? 'warning' : 'primary'" effect="dark">
              {{ evalResult?.limitingFactorLabel || '屋面面积受限' }}
            </el-tag>
          </div>
        </div>
      </div>

      <!-- 多栋楼分批计算与合并管理面板 -->
      <div class="multi-building-panel">
        <div class="multi-building-bar">
          <div class="mb-left">
            <span class="mb-title es-sec-title"><el-icon><OfficeBuilding /></el-icon>多栋楼屋面分批计算与合并总表</span>
            <el-tag size="small" type="primary" effect="plain">
              共 {{ form.buildings.length }} 栋楼（已启用 {{ enabledBuildingCount }} 栋）
            </el-tag>
            <el-radio-group
              v-if="form.buildings.length > 1"
              v-model="form.multiMergeMode"
              :disabled="!canEditRooftop"
              size="small"
              style="margin-left: 8px"
              @change="handleMergeModeChange"
            >
              <el-radio-button label="UNIFIED_LOAD">同场所合表统一消纳（共用负荷）</el-radio-button>
              <el-radio-button label="INDEPENDENT_LOAD">分楼独立消纳累加（各算各的）</el-radio-button>
            </el-radio-group>
          </div>
          <div class="mb-actions">
            <el-button v-if="canEditRooftop" size="small" type="primary" plain @click="addNewBuilding">
              + 新增楼栋屋面
            </el-button>
            <el-button v-if="canEditRooftop" size="small" plain @click="duplicateCurrentBuilding">
              复制当前楼栋
            </el-button>
          </div>
        </div>

        <el-table
          :data="buildingTableRows"
          border
          stripe
          size="small"
          style="width: 100%; margin-top: 8px"
          :row-class-name="({ row }) => (row.buildingId === form.activeBuildingId ? 'active-building-row' : '')"
          @row-click="handleSelectBuildingRow"
        >
          <el-table-column label="合并" width="62" align="center">
            <template #default="{ row }">
              <el-switch
                v-model="row.configRef.enabled"
                size="small"
                :disabled="!canEditRooftop || (form.buildings.length === 1 && row.configRef.enabled)"
                @change="onBuildingEnabledChange"
              />
            </template>
          </el-table-column>
          <el-table-column label="楼栋屋面名称" min-width="210">
            <template #default="{ row }">
              <div style="display: flex; align-items: center; gap: 6px" @click.stop>
                <el-tag v-if="row.buildingId === form.activeBuildingId" size="small" type="primary" effect="dark">
                  当前CAD
                </el-tag>
                <el-input
                  v-if="canEditRooftop"
                  v-model="row.configRef.buildingName"
                  size="small"
                  @change="scheduleEval"
                />
                <b v-else>{{ row.buildingName }}</b>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="屋面尺寸 / 面积" width="140" align="center">
            <template #default="{ row }">
              <template v-if="row.polygonMode">
                <el-tag size="small" type="success" effect="plain" style="margin-right: 4px">多边形</el-tag>
                <b>{{ fmtM(row.roofAreaM2) }}</b> m²
              </template>
              <template v-else>
                {{ fmtM(row.roofLengthEwM) }} × {{ fmtM(row.roofWidthNsM) }} m
              </template>
            </template>
          </el-table-column>
          <el-table-column label="排布矩阵" width="115" align="center">
            <template #default="{ row }">
              <template v-if="row.polygonMode">
                {{ row.rowCount }}行 / {{ row.theoreticalModuleCount }}块
              </template>
              <template v-else>
                {{ row.rowCount }}行 × {{ row.colsPerRow }}列
              </template>
            </template>
          </el-table-column>
          <el-table-column label="理论可排(块)" width="100" align="right">
            <template #default="{ row }">{{ row.theoreticalModuleCount }}</template>
          </el-table-column>
          <el-table-column label="避障扣减(块)" width="100" align="right">
            <template #default="{ row }">{{ row.obstacleDeductionCount }}</template>
          </el-table-column>
          <el-table-column label="物理装机上限" width="145" align="right">
            <template #default="{ row }">
              {{ row.physicalModuleCount }} 块 / <b>{{ fmtKw(row.physicalCapacityKw) }} kW</b>
            </template>
          </el-table-column>
          <el-table-column
            v-if="form.buildings.length > 1 && form.multiMergeMode === 'INDEPENDENT_LOAD'"
            label="本栋独立消纳设置"
            width="255"
          >
            <template #default="{ row }">
              <div style="display: flex; align-items: center; gap: 4px" @click.stop>
                <el-select
                  v-model="row.configRef.buildingConsumptionType"
                  :disabled="!canEditRooftop"
                  size="small"
                  style="width: 112px"
                  @change="onBuildingConsumptionChange(row.configRef)"
                >
                  <el-option label="仅物理" value="NONE" />
                  <el-option label="机关/医院" value="GOV_HOSPITAL" />
                  <el-option label="学校含假期" value="SCHOOL_WITH_VACATION" />
                </el-select>
                <el-input-number
                  v-if="row.configRef.buildingConsumptionType && row.configRef.buildingConsumptionType !== 'NONE'"
                  v-model="row.configRef.manualAvgLoadKw"
                  :disabled="!canEditRooftop"
                  :min="0"
                  :max="100000"
                  :step="1"
                  :precision="1"
                  size="small"
                  controls-position="right"
                  style="width: 98px"
                  @change="scheduleEval"
                />
                <span
                  v-if="row.configRef.buildingConsumptionType && row.configRef.buildingConsumptionType !== 'NONE'"
                  style="font-size: 12px; color: #64748b"
                >kW</span>
                <span v-else style="font-size: 12px; color: #94a3b8">不限</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="分栋推荐装机" width="155" align="right">
            <template #default="{ row }">
              <span style="color: var(--es-primary); font-weight: 700">
                {{ row.recommendedModuleCount }} 块 / {{ fmtKw(row.recommendedCapacityKw) }} kW
              </span>
            </template>
          </el-table-column>
          <el-table-column label="受限因素" width="125" align="center">
            <template #default="{ row }">
              <el-tag
                size="small"
                :type="row.limitingFactor === 'LOAD_CONSUMPTION_LIMITED' ? 'warning' : 'success'"
              >
                {{ row.limitingFactorLabel || '屋面面积受限' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="135" align="center" fixed="right">
            <template #default="{ row }">
              <el-button
                size="small"
                link
                type="primary"
                @click.stop="switchActiveBuilding(row.buildingId)"
              >
                {{ canEditRooftop ? '编辑排布图' : '查看排布图' }}
              </el-button>
              <el-button
                v-if="canEditRooftop && form.buildings.length > 1"
                size="small"
                link
                type="danger"
                @click.stop="removeBuilding(row.buildingId)"
              >
                删除
              </el-button>
            </template>
          </el-table-column>
        </el-table>

        <!-- 多栋合并汇总底栏 -->
        <div v-if="form.buildings.length > 1" class="multi-building-summary-footer">
          <span class="es-sec-title" style="font-weight: 400">
            <el-icon><DataAnalysis /></el-icon>
            <b>多栋楼合并汇总 ({{ enabledBuildingCount }} 栋)：</b>
            理论总计 <b>{{ evalResult?.theoreticalModuleCount ?? 0 }}</b> 块 ｜
            避障总核减 <b>{{ evalResult?.obstacleDeductionCount ?? 0 }}</b> 块 ｜
            物理总上限 <b>{{ evalResult?.physicalModuleCount ?? 0 }}</b> 块 (<b>{{ fmtKw(evalResult?.physicalCapacityKw) }} kW</b>) ｜
            最终合并推荐总装机：<b style="color: #16a34a; font-size: 14px">{{ evalResult?.recommendedModuleCount ?? 0 }} 块 / {{ fmtKw(evalResult?.recommendedCapacityKw) }} kW</b>
          </span>
        </div>
      </div>
    </el-card>

    <!-- 主工作区：左侧参数配置 + 右侧 CAD 1:1 SVG 排布图与推导 -->
    <el-row :gutter="16">
      <!-- 左侧参数配置表单 -->
      <el-col :xs="24" :lg="9" :xl="8">
        <el-card shadow="never" class="box-card">
          <template #header>
            <div class="card-title-row">
              <span>
                工程参数配置 — <b style="color: var(--es-primary)">{{ currentActiveBuildingName }}</b>
              </span>
              <el-button v-if="canEditRooftop" link type="primary" size="small" @click="resetBuildingDefaults">恢复默认值</el-button>
            </div>
          </template>

          <el-form :model="form" :disabled="!canEditRooftop" label-width="142px" size="small" class="eval-form">
            <el-divider content-position="left">1. 屋面尺寸与女儿墙边距</el-divider>

            <div v-if="canEditRooftop" class="earth-quick-strip">
              <span class="earth-quick-tip">支持在谷歌地球卫星图中框选多边形面积直接精准排布，或测出长宽一键回填</span>
              <el-button type="primary" size="small" plain @click="openEarthMeasureWindow('area')">
                <el-icon><Location /></el-icon> 谷歌地球放大测量
              </el-button>
            </div>

            <div v-if="hasActivePolygon" class="polygon-mode-banner">
              <div class="poly-banner-text">
                <strong>真实多边形轮廓排布</strong>（实测面积
                <b>{{ fmtM(evalResult?.roofAreaM2 ?? form.roofPolygonAreaM2) }} m²</b> ·
                {{ form.roofPolygon?.length || 0 }} 个顶点）
              </div>
              <div v-if="canEditRooftop" class="poly-banner-actions">
                <el-button size="small" type="primary" plain @click="openEarthMeasureWindow('area')">
                  修改轮廓
                </el-button>
                <el-button size="small" plain @click="clearActivePolygonMode">
                  切回矩形长×宽
                </el-button>
              </div>
            </div>

            <el-form-item :label="hasActivePolygon ? '外包东西跨度 L (m)' : '屋顶东西长度 L (m)'">
              <div class="input-with-unit">
                <el-input-number v-model="form.roofLengthEw" :min="1" :max="500" :step="0.5" :precision="2" :disabled="hasActivePolygon" @change="scheduleEval" />
                <span class="unit-hint">{{ Math.round((form.roofLengthEw || 0) * 1000) }} mm</span>
              </div>
            </el-form-item>

            <el-form-item :label="hasActivePolygon ? '外包南北跨度 W (m)' : '屋顶南北宽度 W (m)'">
              <div class="input-with-unit">
                <el-input-number v-model="form.roofWidthNs" :min="1" :max="500" :step="0.5" :precision="2" :disabled="hasActivePolygon" @change="scheduleEval" />
                <span class="unit-hint">{{ Math.round((form.roofWidthNs || 0) * 1000) }} mm</span>
              </div>
            </el-form-item>

            <el-form-item label="女儿墙边距模式">
              <el-switch
                v-model="independentParapet"
                active-text="东西/南北独立"
                inactive-text="四边统一"
                @change="handleParapetModeChange"
              />
            </el-form-item>

            <el-form-item v-if="!independentParapet" label="女儿墙安全距 (m)">
              <div class="input-with-unit">
                <el-input-number v-model="form.parapetDistance" :min="0.8" :max="20" :step="0.1" :precision="2" @change="scheduleEval" />
                <span class="unit-hint">{{ Math.round((form.parapetDistance || 0) * 1000) }} mm (≥800)</span>
              </div>
            </el-form-item>

            <template v-else>
              <el-form-item label="东西向边距 (m)">
                <div class="input-with-unit">
                  <el-input-number v-model="form.parapetDistanceEw" :min="0.8" :max="20" :step="0.1" :precision="2" @change="scheduleEval" />
                  <span class="unit-hint">≥ 0.8 m</span>
                </div>
              </el-form-item>
              <el-form-item label="南北向边距 (m)">
                <div class="input-with-unit">
                  <el-input-number v-model="form.parapetDistanceNs" :min="0.8" :max="20" :step="0.1" :precision="2" @change="scheduleEval" />
                  <span class="unit-hint">≥ 0.8 m</span>
                </div>
              </el-form-item>
            </template>

            <el-divider content-position="left">2. 光伏组件与行间距参数</el-divider>

            <el-form-item label="组件实际长度 (m)">
              <div class="input-with-unit">
                <el-input-number v-model="form.moduleActualLength" :min="0.5" :max="5" :step="0.01" :precision="3" @change="scheduleEval" />
                <span class="unit-hint">{{ Math.round((form.moduleActualLength || 0) * 1000) }} mm</span>
              </div>
            </el-form-item>

            <el-form-item label="南北投影计算方式">
              <el-radio-group v-model="form.calcProjByTilt" @change="handleProjModeChange">
                <el-radio-button :label="false">直接输入投影长</el-radio-button>
                <el-radio-button :label="true">按倾角 θ 计算</el-radio-button>
              </el-radio-group>
            </el-form-item>

            <el-form-item v-if="!form.calcProjByTilt" label="南北投影长度 (m)">
              <div class="input-with-unit">
                <el-input-number v-model="form.moduleProjLengthNs" :min="0.2" :max="5" :step="0.01" :precision="3" @change="scheduleEval" />
                <span class="unit-hint">{{ Math.round((form.moduleProjLengthNs || 0) * 1000) }} mm</span>
              </div>
            </el-form-item>

            <el-form-item v-else label="组件安装倾角 θ (°)">
              <div class="input-with-unit">
                <el-input-number v-model="form.tiltAngleDeg" :min="0" :max="85" :step="1" :precision="2" @change="scheduleEval" />
                <span class="unit-hint">L_proj = {{ fmtM(evalResult?.moduleProjLengthNsM) }} m</span>
              </div>
            </el-form-item>

            <el-form-item label="组件东西宽度 (m)">
              <div class="input-with-unit">
                <el-input-number v-model="form.moduleWidthEw" :min="0.3" :max="3" :step="0.01" :precision="3" @change="scheduleEval" />
                <span class="unit-hint">{{ Math.round((form.moduleWidthEw || 0) * 1000) }} mm</span>
              </div>
            </el-form-item>

            <el-form-item label="东西组件间距 (m)">
              <div class="input-with-unit">
                <el-input-number v-model="form.moduleGapEw" :min="0" :max="1" :step="0.01" :precision="3" @change="scheduleEval" />
                <span class="unit-hint">{{ Math.round((form.moduleGapEw || 0) * 1000) }} mm</span>
              </div>
            </el-form-item>

            <el-form-item label="南北净行间距 (m)">
              <div class="input-with-unit">
                <el-input-number v-model="form.rowSpacingNs" :min="0" :max="15" :step="0.05" :precision="2" @change="scheduleEval" />
                <span class="unit-hint">{{ Math.round((form.rowSpacingNs || 0) * 1000) }} mm</span>
              </div>
            </el-form-item>

            <el-form-item label="单块额定功率 (kW)">
              <div class="input-with-unit">
                <el-input-number v-model="form.moduleRatedPowerW" :min="0.05" :max="5" :step="0.01" :precision="3" @change="scheduleEval" />
                <span class="unit-hint">kW/块</span>
              </div>
            </el-form-item>

            <el-divider content-position="left">3. 屋面障碍物避让与消纳约束</el-divider>

            <el-form-item label="图纸点击障碍类型">
              <el-select v-model="activeObstacleBrush" style="width: 100%">
                <el-option label="排风扇占用" value="排风扇" />
                <el-option label="空调外机占用" value="空调外机" />
                <el-option label="屋面透气孔" value="透气孔" />
                <el-option label="通用设备障碍" value="障碍物" />
              </el-select>
            </el-form-item>

            <el-form-item label="直接核减块数 (块)">
              <div class="input-with-unit">
                <el-input-number v-model="form.obstacleDeductionCount" :min="0" :max="5000" :step="1" @change="scheduleEval" />
                <span class="unit-hint">另加图纸点选 {{ form.disabledSlots.length }} 块</span>
              </div>
            </el-form-item>

            <div v-if="form.buildings.length > 1" style="margin-bottom: 10px">
              <el-alert
                v-if="form.multiMergeMode === 'UNIFIED_LOAD'"
                type="info"
                :closable="false"
                show-icon
                title="同场所合表模式：以下消纳上限作用于当前启用的多栋楼物理装机之和。"
              />
              <el-alert
                v-else
                type="warning"
                :closable="false"
                show-icon
                title="分楼独立模式：各栋独立消纳类型与均荷上限请直接在上方多栋表格的「本栋独立消纳设置」列调整。"
              />
            </div>

            <template v-if="form.buildings.length <= 1 || form.multiMergeMode === 'UNIFIED_LOAD'">
              <el-form-item label="建筑消纳类型">
                <el-select v-model="form.buildingConsumptionType" style="width: 100%" @change="handleConsumptionTypeChange">
                  <el-option label="仅物理评估（不开启消纳截断）" value="NONE" />
                  <el-option label="机关/医院（工作日 9:00~16:00 均荷）" value="GOV_HOSPITAL" />
                  <el-option label="有寒暑假学校（含寒暑假 9:00~16:00 均荷）" value="SCHOOL_WITH_VACATION" />
                </el-select>
              </el-form-item>

              <template v-if="form.buildingConsumptionType !== 'NONE'">
                <el-form-item label="平均负荷来源">
                  <el-radio-group v-model="form.loadDataMode" @change="runEvaluation">
                    <el-radio-button label="MANUAL">模式A · 直接输入</el-radio-button>
                    <el-radio-button label="SERIES_8760">模式B · 8760曲线</el-radio-button>
                  </el-radio-group>
                </el-form-item>

                <el-form-item v-if="form.loadDataMode === 'MANUAL'" label="9~16点均荷 (kW)">
                  <div class="input-with-unit">
                    <el-input-number v-model="form.manualAvgLoadKw" :min="0" :max="100000" :step="1" :precision="2" @change="scheduleEval" />
                    <span class="unit-hint">kW 上限</span>
                  </div>
                </el-form-item>

                <template v-else>
                  <el-form-item label="模拟年份 (simYear)">
                    <el-input-number v-model="form.simYear" :min="2020" :max="2035" :step="1" @change="runEvaluation()" />
                  </el-form-item>

                  <el-form-item label="关联 8760 任务">
                    <el-select
                      v-model="form.simTaskId"
                      clearable
                      placeholder="自动匹配当前年份最新任务"
                      style="width: 100%"
                      @change="runEvaluation()"
                    >
                      <el-option
                        v-for="t in projectSimTasks"
                        :key="t.taskId"
                        :label="`#${t.taskId} | ${t.simYear}年 (${t.algorithmCode})`"
                        :value="t.taskId"
                      />
                    </el-select>
                  </el-form-item>

                  <el-form-item label="8760 负荷数据源">
                    <el-select v-model="form.hourlySeriesSource" style="width: 100%" @change="runEvaluation()">
                      <el-option label="当前项目 8760 模拟 / 实测负荷曲线 (EXISTING_SERVICE)" value="EXISTING_SERVICE" />
                      <el-option label="内置典型公共建筑负荷兜底 (BUILTIN_STRATEGY)" value="BUILTIN_STRATEGY" />
                    </el-select>
                  </el-form-item>

                  <el-form-item label="计算时段口径">
                    <el-select v-model="form.timeWindowMode" style="width: 100%" @change="runEvaluation()">
                      <el-option label="9:00~16:00 整点小时段 [9, 15] (7小时)" value="HOURLY_SLOTS_9_TO_15" />
                      <el-option label="9:00~16:00 整点采样点 [9, 16] (8点)" value="SAMPLE_POINTS_9_TO_16" />
                    </el-select>
                  </el-form-item>

                  <el-form-item label="负荷缩放系数">
                    <div class="input-with-unit">
                      <el-input-number v-model="form.loadScaleFactor" :min="0.0001" :max="1000" :step="0.1" :precision="4" @change="scheduleEval" />
                      <span class="unit-hint">默认 1.0 (kW)</span>
                    </div>
                  </el-form-item>

                  <el-form-item label="叠加分项负荷">
                    <el-checkbox v-model="form.includeHeatPumpLoad" @change="runEvaluation()">E列热泵(复用光储)</el-checkbox>
                    <el-checkbox v-model="form.includeOtherLoad" @change="runEvaluation()">F列扩展(复用光储)</el-checkbox>
                  </el-form-item>

                  <el-form-item label="项目口径对比">
                    <el-button size="small" type="info" plain :loading="previewLoading" @click="fetchLoadPreview">
                      预览当前项目 8760 消纳均值
                    </el-button>
                  </el-form-item>
                </template>
              </template>
            </template>
          </el-form>

          <!-- 8760 负荷口径对比预览小卡片 -->
          <div v-if="loadPreviewData && (form.buildings.length <= 1 || form.multiMergeMode === 'UNIFIED_LOAD')" class="preview-box">
            <div class="preview-title">当前项目 8760 日间负荷口径预览 ({{ form.simYear }} 年)</div>
            <div class="preview-row">
              <span>机关/医院（仅工作日 {{ loadPreviewData.govHospital?.matchedDayCount }} 天）：</span>
              <b>{{ fmtKw(loadPreviewData.govHospital?.computedAvgLoadKw) }} kW</b>
            </div>
            <div class="preview-row">
              <span>寒暑假学校（全口径 {{ loadPreviewData.schoolWithVacation?.matchedDayCount }} 天，含寒暑假 {{ loadPreviewData.schoolWithVacation?.vacationDays }} 天）：</span>
              <b>{{ fmtKw(loadPreviewData.schoolWithVacation?.computedAvgLoadKw) }} kW</b>
            </div>
          </div>
        </el-card>
      </el-col>

      <!-- 右侧：1:1 CAD 风格 SVG 图纸 + 6 步公式推导 -->
      <el-col :xs="24" :lg="15" :xl="16">
        <el-card shadow="never" class="box-card">
          <template #header>
            <div class="card-title-row" style="flex-wrap: wrap; gap: 8px">
              <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">
                <span>CAD 屋面排布平面图（1:1 真实几何比例 · 单位 mm）</span>
                <el-tag v-if="form.buildings.length > 1" size="small" type="primary" effect="light">
                  {{ evalResult?.activeBuildingName || currentActiveBuildingName }}
                </el-tag>
                <el-tag v-if="canEditRooftop" size="small" type="success" effect="plain">点击蓝色组件可切换「{{ activeObstacleBrush }}」避障占用</el-tag>
              </div>
              <div style="display: flex; align-items: center; gap: 8px">
                <el-checkbox v-model="showDetailCallouts" size="small">显示组件尺寸标注</el-checkbox>
                <el-radio-group v-model="cadZoom" size="small">
                  <el-radio-button :label="1">100%</el-radio-button>
                  <el-radio-button :label="1.35">135%</el-radio-button>
                  <el-radio-button :label="1.75">175%</el-radio-button>
                </el-radio-group>
              </div>
            </div>
          </template>

          <!-- CAD 图例 -->
          <div class="cad-legend">
            <span class="legend-item"><i class="swatch swatch-roof"></i>屋顶外框 / 女儿墙安全边界 ({{ Math.round((evalResult?.parapetDistanceEwM || 0.8) * 1000) }}mm)</span>
            <span class="legend-item"><i class="swatch swatch-pv"></i>推荐安装光伏组件 ({{ cadRecommendedCount }}块)</span>
            <span v-if="cadIsLoadLimited && cadCurtailedCount > 0" class="legend-item">
              <i class="swatch swatch-curtailed"></i>消纳受限削减区 ({{ cadCurtailedCount }}块)
            </span>
            <span class="legend-item"><i class="swatch swatch-obstacle"></i>排风扇/空调外机障碍区 ({{ cadDisabledSlotCount }}块)</span>
            <span class="legend-item"><i class="swatch swatch-dim"></i>CAD 工程尺寸标注 (mm)</span>
          </div>

          <!-- CAD SVG 画布容器 -->
          <div class="cad-viewport">
            <div class="cad-sheet" :style="{ width: `${cadZoom * 100}%` }">
              <svg
                ref="cadSvgRef"
                xmlns="http://www.w3.org/2000/svg"
                :viewBox="svgMetrics.viewBox"
                preserveAspectRatio="xMidYMid meet"
                class="cad-svg"
              >
                <defs>
                  <!-- 灰色斜线障碍物填充纹理 -->
                  <pattern
                    id="cad-obstacle-hatch"
                    :width="220 * u"
                    :height="220 * u"
                    patternUnits="userSpaceOnUse"
                    patternTransform="rotate(45)"
                  >
                    <rect :width="220 * u" :height="220 * u" fill="#E5E7EB" />
                    <line
                      x1="0"
                      y1="0"
                      x2="0"
                      :y2="220 * u"
                      stroke="#6B7280"
                      :stroke-width="48 * u"
                    />
                  </pattern>

                  <!-- 女儿墙禁区浅色细点网纹 -->
                  <pattern
                    id="cad-parapet-zone"
                    :width="300 * u"
                    :height="300 * u"
                    patternUnits="userSpaceOnUse"
                  >
                    <rect :width="300 * u" :height="300 * u" fill="#F8FAFC" />
                    <circle :cx="150 * u" :cy="150 * u" :r="18 * u" fill="#CBD5E1" />
                  </pattern>

                  <!-- CAD 红色箭头（起点/终点） -->
                  <marker
                    id="cad-arrow-end"
                    markerWidth="10"
                    markerHeight="7"
                    refX="9"
                    refY="3.5"
                    orient="auto"
                    markerUnits="strokeWidth"
                  >
                    <polygon points="0 0.6, 10 3.5, 0 6.4" fill="#DC2626" />
                  </marker>
                  <marker
                    id="cad-arrow-start"
                    markerWidth="10"
                    markerHeight="7"
                    refX="1"
                    refY="3.5"
                    orient="auto"
                    markerUnits="strokeWidth"
                  >
                    <polygon points="10 0.6, 0 3.5, 10 6.4" fill="#DC2626" />
                  </marker>

                  <clipPath id="cad-roof-poly-clip">
                    <polygon v-if="isCadPolygon" :points="cadPolygonPointsStr" />
                  </clipPath>
                </defs>

                <!-- 1. 图纸背景与工程边框 -->
                <rect
                  :x="svgMetrics.vbX"
                  :y="svgMetrics.vbY"
                  :width="svgMetrics.vbW"
                  :height="svgMetrics.vbH"
                  fill="#FFFFFF"
                />
                <rect
                  :x="svgMetrics.vbX + 120 * u"
                  :y="svgMetrics.vbY + 120 * u"
                  :width="svgMetrics.vbW - 240 * u"
                  :height="svgMetrics.vbH - 240 * u"
                  fill="none"
                  stroke="#94A3B8"
                  :stroke-width="24 * u"
                />

                <!-- 指北针（右上角） -->
                <g :transform="`translate(${cad.roofLengthMm + svgMetrics.padRight * 0.58}, ${-svgMetrics.padTop * 0.45})`">
                  <circle cx="0" cy="0" :r="430 * u" fill="#F8FAFC" stroke="#334155" :stroke-width="24 * u" />
                  <polygon :points="`0,${-340 * u} ${-130 * u},${210 * u} 0,${90 * u}`" fill="#1E293B" />
                  <polygon :points="`0,${-340 * u} ${130 * u},${210 * u} 0,${90 * u}`" fill="#CBD5E1" stroke="#1E293B" :stroke-width="14 * u" />
                  <text
                    x="0"
                    :y="-480 * u"
                    text-anchor="middle"
                    fill="#1E293B"
                    :font-size="380 * u"
                    font-weight="700"
                  >N</text>
                </g>

                <!-- 2. 屋顶女儿墙安全留空区域底纹与屋面净区 -->
                <template v-if="isCadPolygon">
                  <g clip-path="url(#cad-roof-poly-clip)">
                    <polygon :points="cadPolygonPointsStr" fill="#FFFFFF" />
                    <polygon
                      :points="cadPolygonPointsStr"
                      fill="none"
                      stroke="#64748B"
                      :stroke-width="2 * Math.max(cad.parapetEwMm, cad.parapetNsMm) + 48 * u"
                      :stroke-dasharray="`${180 * u} ${110 * u}`"
                      stroke-linejoin="round"
                    />
                    <polygon
                      :points="cadPolygonPointsStr"
                      fill="none"
                      stroke="url(#cad-parapet-zone)"
                      :stroke-width="2 * Math.max(cad.parapetEwMm, cad.parapetNsMm)"
                      stroke-linejoin="round"
                    />
                  </g>
                  <!-- 真实多边形外轮廓线 -->
                  <polygon
                    :points="cadPolygonPointsStr"
                    fill="none"
                    stroke="#111827"
                    :stroke-width="75 * u"
                    stroke-linejoin="round"
                  />
                  <!-- 多边形各边实际长度标注 -->
                  <g v-for="(edge, idx) in cadPolygonEdgeLabels" :key="`poly-edge-${idx}`" pointer-events="none">
                    <rect
                      :x="edge.x - 560 * u"
                      :y="edge.y - 210 * u"
                      :width="1120 * u"
                      :height="420 * u"
                      :rx="90 * u"
                      fill="rgba(255, 255, 255, 0.9)"
                      stroke="#DC2626"
                      :stroke-width="14 * u"
                    />
                    <text
                      :x="edge.x"
                      :y="edge.y"
                      text-anchor="middle"
                      dominant-baseline="central"
                      fill="#DC2626"
                      :font-size="270 * u"
                      font-weight="700"
                    >{{ edge.text }}</text>
                  </g>
                </template>
                <template v-else>
                  <rect
                    x="0"
                    y="0"
                    :width="cad.roofLengthMm"
                    :height="cad.roofWidthMm"
                    fill="url(#cad-parapet-zone)"
                  />
                  <rect
                    v-if="cad.roofLengthMm > 2 * cad.parapetEwMm && cad.roofWidthMm > 2 * cad.parapetNsMm"
                    :x="cad.parapetEwMm"
                    :y="cad.parapetNsMm"
                    :width="cad.roofLengthMm - 2 * cad.parapetEwMm"
                    :height="cad.roofWidthMm - 2 * cad.parapetNsMm"
                    fill="#FFFFFF"
                    stroke="#64748B"
                    :stroke-width="26 * u"
                    :stroke-dasharray="`${180 * u} ${110 * u}`"
                  />

                  <!-- 屋顶黑色外框（主结构轮廓线） -->
                  <rect
                    x="0"
                    y="0"
                    :width="cad.roofLengthMm"
                    :height="cad.roofWidthMm"
                    fill="none"
                    stroke="#111827"
                    :stroke-width="75 * u"
                  />
                  <!-- 女儿墙外沿双线装饰 -->
                  <rect
                    :x="-140 * u"
                    :y="-140 * u"
                    :width="cad.roofLengthMm + 280 * u"
                    :height="cad.roofWidthMm + 280 * u"
                    fill="none"
                    stroke="#111827"
                    :stroke-width="24 * u"
                  />
                </template>

                <!-- 3. 光伏组件矩阵（可点击交互避障） -->
                <g v-for="mod in cad.modules" :key="`${mod.rowIndex}-${mod.colIndex}`" class="pv-module-cell" @click="toggleModuleObstacle(mod)">
                  <title>{{ buildModuleTooltip(mod) }}</title>

                  <!-- 情况 A：被标记为排风扇/空调外机等障碍物（灰色斜线图标） -->
                  <template v-if="mod.disabled">
                    <rect
                      :x="mod.xMm"
                      :y="mod.yMm"
                      :width="mod.widthMm"
                      :height="mod.heightMm"
                      fill="url(#cad-obstacle-hatch)"
                      stroke="#4B5563"
                      :stroke-width="28 * u"
                      class="module-rect is-obstacle"
                    />
                    <!-- 障碍物中心标志圆与叉线 -->
                    <circle
                      :cx="mod.xMm + mod.widthMm / 2"
                      :cy="mod.yMm + mod.heightMm / 2"
                      :r="Math.min(mod.widthMm, mod.heightMm) * 0.28"
                      fill="#F3F4F6"
                      stroke="#4B5563"
                      :stroke-width="22 * u"
                    />
                    <line
                      :x1="mod.xMm + mod.widthMm * 0.3"
                      :y1="mod.yMm + mod.heightMm * 0.36"
                      :x2="mod.xMm + mod.widthMm * 0.7"
                      :y2="mod.yMm + mod.heightMm * 0.64"
                      stroke="#DC2626"
                      :stroke-width="24 * u"
                    />
                    <line
                      :x1="mod.xMm + mod.widthMm * 0.7"
                      :y1="mod.yMm + mod.heightMm * 0.36"
                      :x2="mod.xMm + mod.widthMm * 0.3"
                      :y2="mod.yMm + mod.heightMm * 0.64"
                      stroke="#DC2626"
                      :stroke-width="24 * u"
                    />
                    <text
                      :x="mod.xMm + mod.widthMm / 2"
                      :y="mod.yMm + mod.heightMm * 0.86"
                      text-anchor="middle"
                      fill="#1F2937"
                      :font-size="Math.min(mod.widthMm * 0.24, 240 * u)"
                      font-weight="700"
                    >{{ shortenObstacleLabel(mod.obstacleType) }}</text>
                  </template>

                  <!-- 情况 B：正常光伏组件（蓝色工程矩阵；消纳受限超出块呈虚线浅蓝提示） -->
                  <template v-else>
                    <rect
                      :x="mod.xMm"
                      :y="mod.yMm"
                      :width="mod.widthMm"
                      :height="mod.heightMm"
                      :fill="mod.selectedForInstall ? '#2563EB' : '#DBEAFE'"
                      :stroke="mod.selectedForInstall ? '#1E3A8A' : '#F59E0B'"
                      :stroke-width="mod.selectedForInstall ? 22 * u : 26 * u"
                      :stroke-dasharray="mod.selectedForInstall ? undefined : `${100 * u} ${60 * u}`"
                      class="module-rect"
                    />
                    <!-- 组件电池片内部网格纹理（还原工程蓝图） -->
                    <line
                      :x1="mod.xMm + mod.widthMm / 2"
                      :y1="mod.yMm"
                      :x2="mod.xMm + mod.widthMm / 2"
                      :y2="mod.yMm + mod.heightMm"
                      :stroke="mod.selectedForInstall ? '#60A5FA' : '#93C5FD'"
                      :stroke-width="12 * u"
                      pointer-events="none"
                    />
                    <line
                      :x1="mod.xMm"
                      :y1="mod.yMm + mod.heightMm * 0.333"
                      :x2="mod.xMm + mod.widthMm"
                      :y2="mod.yMm + mod.heightMm * 0.333"
                      :stroke="mod.selectedForInstall ? '#60A5FA' : '#93C5FD'"
                      :stroke-width="10 * u"
                      pointer-events="none"
                    />
                    <line
                      :x1="mod.xMm"
                      :y1="mod.yMm + mod.heightMm * 0.666"
                      :x2="mod.xMm + mod.widthMm"
                      :y2="mod.yMm + mod.heightMm * 0.666"
                      :stroke="mod.selectedForInstall ? '#60A5FA' : '#93C5FD'"
                      :stroke-width="10 * u"
                      pointer-events="none"
                    />
                    <!-- 组件南向低边阴影条，体现南向倾角 -->
                    <rect
                      :x="mod.xMm"
                      :y="mod.yMm + mod.heightMm - 110 * u"
                      :width="mod.widthMm"
                      :height="110 * u"
                      :fill="mod.selectedForInstall ? '#1D4ED8' : '#BFDBFE'"
                      pointer-events="none"
                    />
                    <text
                      v-if="!mod.selectedForInstall"
                      :x="mod.xMm + mod.widthMm / 2"
                      :y="mod.yMm + mod.heightMm * 0.54"
                      text-anchor="middle"
                      fill="#B45309"
                      :font-size="Math.min(mod.widthMm * 0.22, 220 * u)"
                      font-weight="700"
                      pointer-events="none"
                    >消纳限</text>
                  </template>
                </g>

                <!-- 4. CAD 红色尺寸标注系统（精确对齐毫米坐标） -->
                <g class="cad-dimensions">
                  <!-- (1) 顶部：屋顶东西向总长 L (默认 25000) -->
                  <line x1="0" :y1="-160 * u" x2="0" :y2="-1250 * u" stroke="#DC2626" :stroke-width="20 * u" />
                  <line :x1="cad.roofLengthMm" :y1="-160 * u" :x2="cad.roofLengthMm" :y2="-1250 * u" stroke="#DC2626" :stroke-width="20 * u" />
                  <line
                    x1="0"
                    :y1="-950 * u"
                    :x2="cad.roofLengthMm"
                    :y2="-950 * u"
                    stroke="#DC2626"
                    :stroke-width="26 * u"
                    marker-start="url(#cad-arrow-start)"
                    marker-end="url(#cad-arrow-end)"
                  />
                  <rect
                    :x="cad.roofLengthMm / 2 - 950 * u"
                    :y="-1200 * u"
                    :width="1900 * u"
                    :height="500 * u"
                    fill="#FFFFFF"
                  />
                  <text
                    :x="cad.roofLengthMm / 2"
                    :y="-950 * u"
                    text-anchor="middle"
                    dominant-baseline="central"
                    fill="#DC2626"
                    :font-size="440 * u"
                    font-weight="700"
                  >{{ Math.round(cad.roofLengthMm) }}</text>

                  <!-- (2) 左侧：屋顶南北向总宽 W (默认 10000) -->
                  <line :x1="-160 * u" y1="0" :x2="-1650 * u" y2="0" stroke="#DC2626" :stroke-width="20 * u" />
                  <line :x1="-160 * u" :y1="cad.roofWidthMm" :x2="-1650 * u" :y2="cad.roofWidthMm" stroke="#DC2626" :stroke-width="20 * u" />
                  <line
                    :x1="-1350 * u"
                    y1="0"
                    :x2="-1350 * u"
                    :y2="cad.roofWidthMm"
                    stroke="#DC2626"
                    :stroke-width="26 * u"
                    marker-start="url(#cad-arrow-start)"
                    marker-end="url(#cad-arrow-end)"
                  />
                  <text
                    :x="-1520 * u"
                    :y="cad.roofWidthMm / 2"
                    text-anchor="middle"
                    fill="#DC2626"
                    :font-size="440 * u"
                    font-weight="700"
                    :transform="`rotate(-90 ${-1520 * u} ${cad.roofWidthMm / 2})`"
                  >{{ Math.round(cad.roofWidthMm) }}</text>

                  <template v-if="!isCadPolygon">
                    <!-- (3) 左侧内侧：南侧女儿墙边距 (默认 800) -->
                    <line :x1="-160 * u" :y1="cad.roofWidthMm - cad.parapetNsMm" :x2="-780 * u" :y2="cad.roofWidthMm - cad.parapetNsMm" stroke="#DC2626" :stroke-width="18 * u" />
                    <line
                      :x1="-600 * u"
                      :y1="cad.roofWidthMm - cad.parapetNsMm"
                      :x2="-600 * u"
                      :y2="cad.roofWidthMm"
                      stroke="#DC2626"
                      :stroke-width="22 * u"
                      marker-start="url(#cad-arrow-start)"
                      marker-end="url(#cad-arrow-end)"
                    />
                    <text
                      :x="-690 * u"
                      :y="cad.roofWidthMm - cad.parapetNsMm / 2"
                      text-anchor="end"
                      dominant-baseline="middle"
                      fill="#DC2626"
                      :font-size="350 * u"
                      font-weight="700"
                    >{{ Math.round(cad.parapetNsMm) }}</text>

                    <!-- (4) 底部左侧：西侧女儿墙边距 (默认 800) -->
                    <line x1="0" :y1="cad.roofWidthMm + 160 * u" x2="0" :y2="cad.roofWidthMm + 1150 * u" stroke="#DC2626" :stroke-width="18 * u" />
                    <line :x1="cad.parapetEwMm" :y1="cad.roofWidthMm + 160 * u" :x2="cad.parapetEwMm" :y2="cad.roofWidthMm + 1150 * u" stroke="#DC2626" :stroke-width="18 * u" />
                    <line
                      x1="0"
                      :y1="cad.roofWidthMm + 920 * u"
                      :x2="cad.parapetEwMm"
                      :y2="cad.roofWidthMm + 920 * u"
                      stroke="#DC2626"
                      :stroke-width="22 * u"
                      marker-start="url(#cad-arrow-start)"
                      marker-end="url(#cad-arrow-end)"
                    />
                    <text
                      :x="cad.parapetEwMm / 2"
                      :y="cad.roofWidthMm + 1360 * u"
                      text-anchor="middle"
                      fill="#DC2626"
                      :font-size="350 * u"
                      font-weight="700"
                    >{{ Math.round(cad.parapetEwMm) }}</text>

                    <!-- (5) 底部右侧：东侧剩余边距 (默认 1140) -->
                    <template v-if="evalResult && evalResult.colsPerRow > 0">
                      <line
                        :x1="cad.roofLengthMm - cad.eastRemainMm"
                        :y1="cad.roofWidthMm + 160 * u"
                        :x2="cad.roofLengthMm - cad.eastRemainMm"
                        :y2="cad.roofWidthMm + 1150 * u"
                        stroke="#DC2626"
                        :stroke-width="18 * u"
                      />
                      <line
                        :x1="cad.roofLengthMm"
                        :y1="cad.roofWidthMm + 160 * u"
                        :x2="cad.roofLengthMm"
                        :y2="cad.roofWidthMm + 1150 * u"
                        stroke="#DC2626"
                        :stroke-width="18 * u"
                      />
                      <line
                        :x1="cad.roofLengthMm - cad.eastRemainMm"
                        :y1="cad.roofWidthMm + 920 * u"
                        :x2="cad.roofLengthMm"
                        :y2="cad.roofWidthMm + 920 * u"
                        stroke="#DC2626"
                        :stroke-width="22 * u"
                        marker-start="url(#cad-arrow-start)"
                        marker-end="url(#cad-arrow-end)"
                      />
                      <text
                        :x="cad.roofLengthMm - cad.eastRemainMm / 2"
                        :y="cad.roofWidthMm + 1360 * u"
                        text-anchor="middle"
                        fill="#DC2626"
                        :font-size="350 * u"
                        font-weight="700"
                      >{{ Math.round(cad.eastRemainMm) }}</text>

                      <!-- 可选：单块组件宽度与东西间隔标注 -->
                      <template v-if="showDetailCallouts">
                        <line
                          :x1="cad.parapetEwMm"
                          :y1="cad.roofWidthMm + 480 * u"
                          :x2="cad.parapetEwMm + cad.moduleWidthMm"
                          :y2="cad.roofWidthMm + 480 * u"
                          stroke="#DC2626"
                          :stroke-width="18 * u"
                        />
                        <text
                          :x="cad.parapetEwMm + cad.moduleWidthMm / 2 + 700 * u"
                          :y="cad.roofWidthMm + 520 * u"
                          text-anchor="start"
                          fill="#DC2626"
                          :font-size="300 * u"
                          font-weight="600"
                        >单块宽 {{ Math.round(cad.moduleWidthMm) }} · 块间距 {{ Math.round(cad.moduleGapEwMm) }}</text>
                      </template>
                    </template>

                    <!-- (6) 右侧链式垂直标注：北侧余距(2260) / 组件投影长(2240) / 行间距(2460) / 南侧边距(800) -->
                    <template v-for="(seg, idx) in rightVerticalSegments" :key="idx">
                      <line
                        :x1="cad.roofLengthMm + 160 * u"
                        :y1="seg.y1"
                        :x2="cad.roofLengthMm + 1150 * u"
                        :y2="seg.y1"
                        stroke="#DC2626"
                        :stroke-width="18 * u"
                      />
                      <line
                        :x1="cad.roofLengthMm + 160 * u"
                        :y1="seg.y2"
                        :x2="cad.roofLengthMm + 1150 * u"
                        :y2="seg.y2"
                        stroke="#DC2626"
                        :stroke-width="18 * u"
                      />
                      <line
                        :x1="cad.roofLengthMm + 880 * u"
                        :y1="seg.y1"
                        :x2="cad.roofLengthMm + 880 * u"
                        :y2="seg.y2"
                        stroke="#DC2626"
                        :stroke-width="22 * u"
                        marker-start="url(#cad-arrow-start)"
                        marker-end="url(#cad-arrow-end)"
                      />
                      <text
                        :x="cad.roofLengthMm + 1080 * u"
                        :y="(seg.y1 + seg.y2) / 2"
                        text-anchor="start"
                        dominant-baseline="middle"
                        fill="#DC2626"
                        :font-size="350 * u"
                        font-weight="700"
                      >{{ seg.label }}</text>
                    </template>
                  </template>
                </g>

                <!-- 5. CAD 底部工程角标信息 -->
                <text
                  :x="cad.roofLengthMm / 2"
                  :y="cad.roofWidthMm + svgMetrics.padBottom * 0.78"
                  text-anchor="middle"
                  fill="#334155"
                  :font-size="340 * u"
                  font-weight="600"
                >
                  <template v-if="isCadPolygon">
                    {{ form.buildings.length > 1 ? `${evalResult?.activeBuildingName || currentActiveBuildingName}：` : '多边形排布方案：' }}实测面积 {{ fmtM(activeBuildingEval?.roofAreaM2 ?? evalResult?.roofAreaM2) }} m² · 本栋实装 {{ cadRecommendedCount }}块（{{ fmtKw(cadRecommendedCapacityKw) }} kW）· 单块 {{ form.moduleRatedPowerW }} kW · {{ cadLimitingFactorLabel }}
                  </template>
                  <template v-else>
                    {{ form.buildings.length > 1 ? `${evalResult?.activeBuildingName || currentActiveBuildingName}：` : '排布方案：' }}{{ evalResult?.rowCount ?? 0 }}行×{{ evalResult?.colsPerRow ?? 0 }}列 · 本栋实装 {{ cadRecommendedCount }}块（{{ fmtKw(cadRecommendedCapacityKw) }} kW）· 单块 {{ form.moduleRatedPowerW }} kW · {{ cadLimitingFactorLabel }}
                  </template>
                </text>
              </svg>
            </div>
          </div>
        </el-card>

        <!-- 6 步工程计算推导说明 -->
        <el-card shadow="never" class="box-card">
          <template #header>
            <div class="card-title-row">
              <span>
                {{
                  form.buildings.length > 1
                    ? `分步工程计算公式推导明细（${evalResult?.activeBuildingName || currentActiveBuildingName} S1~S6 + 多栋合并 S7）`
                    : '分步工程计算公式推导明细（Step 1 ~ Step 6）'
                }}
              </span>
              <el-tag v-if="evalResult?.loadConsumptionStats" size="small" type="warning">
                数据源: {{ evalResult.loadConsumptionStats.dataSourceUsed }} · 口径 {{ evalResult.loadConsumptionStats.timeWindowLabel }}
              </el-tag>
            </div>
          </template>

          <el-table :data="evalResult?.calculationSteps || []" border stripe size="small">
            <el-table-column prop="stepNo" label="步骤" width="60" align="center">
              <template #default="{ row }">
                <el-tag size="small" effect="plain">S{{ row.stepNo }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="title" label="评估环节" width="185" />
            <el-table-column prop="formula" label="工程规范公式" min-width="210">
              <template #default="{ row }">
                <code class="formula-code">{{ row.formula }}</code>
              </template>
            </el-table-column>
            <el-table-column prop="substitution" label="参数代入与推导" min-width="260" />
            <el-table-column prop="resultText" label="计算结果" width="190">
              <template #default="{ row }">
                <b style="color: #1D4ED8">{{ row.resultText }}</b>
              </template>
            </el-table-column>
          </el-table>

          <!-- 8760 消纳统计明细栏（模式 B 时展示） -->
          <div v-if="evalResult?.loadConsumptionStats && evalResult.loadDataMode === 'SERIES_8760'" class="stats-bar">
            <span>匹配天数：<b>{{ evalResult.loadConsumptionStats.matchedDayCount }}</b> 天（工作日 {{ evalResult.loadConsumptionStats.workdayDays }} 天 / 非工作日 {{ evalResult.loadConsumptionStats.nonWorkdayDays }} 天 / 寒暑假 {{ evalResult.loadConsumptionStats.vacationDays }} 天）</span>
            <span>采样小时数：<b>{{ evalResult.loadConsumptionStats.matchedSampleHours }}</b> 小时</span>
            <span>工作日 9~16 点均值：<b>{{ fmtKw(evalResult.loadConsumptionStats.workdayWindowAvgLoadKw) }} kW</b></span>
            <span>全口径（含寒暑假）均值：<b>{{ fmtKw(evalResult.loadConsumptionStats.allDaysWindowAvgLoadKw) }} kW</b></span>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 谷歌地球内部放大测量窗口 -->
    <RooftopEarthMeasureWindow
      v-model:visible="earthWindowVisible"
      :initial-lat="resolvedEarthInitial.lat"
      :initial-lon="resolvedEarthInitial.lon"
      :initial-zoom="resolvedEarthInitial.zoom"
      :initial-source-id="resolvedEarthInitial.sourceId"
      :initial-polygon-geo="form.roofPolygonGeo || []"
      :initial-measure-mode="earthInitialMode"
      :project-name="projectStore.currentProject?.projectName || ''"
      :region-name="projectStore.currentProject?.regionName || ''"
      :active-building-name="currentActiveBuildingName"
      :can-edit="canEditRooftop"
      @apply-dimensions="handleApplyEarthDimensions"
      @add-building-dimensions="handleAddBuildingFromEarth"
      @view-change="handleEarthViewChange"
    />
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, watch, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Grid, Cpu, Delete, Download, FolderChecked, ArrowRight, Location } from '@element-plus/icons-vue'
import { rooftopPvApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { safeGetStorageItem, safeSetStorageItem } from '@/utils/storageUtils'
import { matchCityPresetByText } from '@/utils/earthMeasureUtils'
import { formatProjectLocationSummary, hasValidProjectCoords } from '@/utils/projectLocationUtils'
import RooftopEarthMeasureWindow from './components/RooftopEarthMeasureWindow.vue'

const authStore = useAuthStore()
const canEditRooftop = computed(() => authStore.hasPermi(['loadsim:rooftop:edit', 'loadsim:pvstorage:exec']))
const canExportRooftop = computed(() => authStore.hasPermi('loadsim:rooftop:export'))

type BuildingConsumptionType = 'NONE' | 'GOV_HOSPITAL' | 'SCHOOL_WITH_VACATION'
type LoadDataMode = 'MANUAL' | 'SERIES_8760'
type TimeWindowMode = 'HOURLY_SLOTS_9_TO_15' | 'SAMPLE_POINTS_9_TO_16'

interface ModuleSlot {
  rowIndex: number
  colIndex: number
  obstacleType: string
}

interface CadModulePlacement {
  rowIndex: number
  colIndex: number
  xMm: number
  yMm: number
  widthMm: number
  heightMm: number
  disabled: boolean
  obstacleType: string | null
  selectedForInstall: boolean
}

interface CadLayoutData {
  polygonMode?: boolean
  roofPolygonMm?: Array<{ xMm: number; yMm: number }>
  roofLengthMm: number
  roofWidthMm: number
  parapetEwMm: number
  parapetNsMm: number
  moduleWidthMm: number
  moduleProjLengthMm: number
  moduleGapEwMm: number
  rowSpacingNsMm: number
  northRemainMm: number
  eastRemainMm: number
  arrayWidthMm: number
  arrayHeightMm: number
  modules: CadModulePlacement[]
}

interface RooftopPvEvalResponse {
  polygonMode?: boolean
  roofAreaM2?: number
  roofPerimeterM?: number
  roofLengthEwM: number
  roofWidthNsM: number
  parapetDistanceEwM: number
  parapetDistanceNsM: number
  moduleActualLengthM: number
  moduleProjLengthNsM: number
  effectiveTiltAngleDeg: number | null
  moduleWidthEwM: number
  moduleGapEwM: number
  rowSpacingNsM: number
  moduleRatedPowerW: number
  colsPerRow: number
  rowCount: number
  theoreticalModuleCount: number
  manualObstacleDeductionCount: number
  disabledSlotCount: number
  obstacleDeductionCount: number
  physicalModuleCount: number
  physicalCapacityKw: number
  northRemainDistanceM: number
  eastWestRemainDistanceM: number
  buildingConsumptionType: BuildingConsumptionType
  consumptionConstraintLabel: string
  loadDataMode: LoadDataMode
  consumptionLimitKw: number | null
  allowedCapacityKw: number
  maxModulesByConsumption: number | null
  recommendedModuleCount: number
  recommendedCapacityKw: number
  limitingFactor: 'ROOF_AREA_LIMITED' | 'LOAD_CONSUMPTION_LIMITED'
  limitingFactorLabel: string
  loadConsumptionStats: {
    dataSourceUsed: string
    timeWindowLabel: string
    matchedDayCount: number
    matchedSampleHours: number
    workdayDays: number
    nonWorkdayDays: number
    vacationDays: number
    workdayWindowAvgLoadKw: number | null
    allDaysWindowAvgLoadKw: number | null
  } | null
  calculationSteps: Array<{
    stepNo: number
    title: string
    formula: string
    substitution: string
    resultText: string
    summary: string
  }>
  cadLayout: CadLayoutData
  multiBuildingMode?: boolean
  multiMergeMode?: string
  activeBuildingId?: string
  activeBuildingName?: string
  buildingCount?: number
  buildingResults?: BuildingEvalItem[]
}

interface BuildingRoofConfig {
  buildingId: string
  buildingName: string
  enabled: boolean
  roofLengthEw: number
  roofWidthNs: number
  roofPolygon?: Array<{ xM: number; yM: number }> | null
  roofPolygonGeo?: Array<{ lng: number; lat: number }> | null
  roofPolygonAreaM2?: number | null
  parapetDistance: number
  parapetDistanceEw: number | null
  parapetDistanceNs: number | null
  moduleActualLength: number
  moduleProjLengthNs: number | null
  tiltAngleDeg: number | null
  calcProjByTilt: boolean
  moduleWidthEw: number
  moduleGapEw: number
  rowSpacingNs: number
  moduleRatedPowerW: number
  obstacleDeductionCount: number
  disabledSlots: ModuleSlot[]
  buildingConsumptionType?: BuildingConsumptionType
  manualAvgLoadKw?: number | null
}

interface BuildingEvalItem {
  buildingId: string
  buildingName: string
  enabled: boolean
  polygonMode?: boolean
  roofAreaM2?: number
  roofPerimeterM?: number
  roofLengthEwM: number
  roofWidthNsM: number
  colsPerRow: number
  rowCount: number
  theoreticalModuleCount: number
  manualObstacleDeductionCount: number
  disabledSlotCount: number
  obstacleDeductionCount: number
  physicalModuleCount: number
  physicalCapacityKw: number
  moduleRatedPowerW: number
  recommendedModuleCount: number
  recommendedCapacityKw: number
  buildingConsumptionType?: BuildingConsumptionType
  consumptionConstraintLabel?: string
  consumptionLimitKw?: number | null
  limitingFactor: string
  limitingFactorLabel: string
  cadLayout?: CadLayoutData
}

const router = useRouter()
const projectStore = useProjectStore()

const projectSimTasks = computed(() => projectStore.sharedContext?.simTasks || [])
const latestProjectSimTask = computed(() => projectStore.sharedContext?.latestSimTask || null)
const projectPvStorageSummary = computed(() => projectStore.sharedContext?.pvStorage || null)

const evaluating = ref(false)
const saving = ref(false)
const previewLoading = ref(false)
const hydrating = ref(false)
const hasInitialized = ref(false)
const hasPendingEval = ref(false)
const independentParapet = ref(false)
const showDetailCallouts = ref(true)
const cadZoom = ref(1)
const activeObstacleBrush = ref('排风扇')
const cadSvgRef = ref<SVGSVGElement | null>(null)
const evalResult = ref<RooftopPvEvalResponse | null>(null)
const loadPreviewData = ref<{ govHospital?: any; schoolWithVacation?: any } | null>(null)
const earthWindowVisible = ref(false)
const earthInitialMode = ref<'area' | 'rect'>('area')
const earthView = ref<{ lat: number | null; lon: number | null; zoom: number; sourceId: string }>({
  lat: null,
  lon: null,
  zoom: 18,
  sourceId: 'google_sat'
})

const resolvedEarthInitial = computed(() => {
  if (
    earthView.value.lat != null &&
    earthView.value.lon != null &&
    Number.isFinite(Number(earthView.value.lat)) &&
    Number.isFinite(Number(earthView.value.lon))
  ) {
    return {
      lat: Number(earthView.value.lat),
      lon: Number(earthView.value.lon),
      zoom: Number(earthView.value.zoom) || 18,
      sourceId: earthView.value.sourceId || 'google_sat'
    }
  }
  const curProj = projectStore.currentProject
  if (hasValidProjectCoords(curProj)) {
    return {
      lat: Number(curProj.latitude),
      lon: Number(curProj.longitude),
      zoom: 18,
      sourceId: earthView.value.sourceId || 'google_sat'
    }
  }
  const pvEst = projectStore.sharedContext?.pvEstimate
  if (
    pvEst &&
    Number.isFinite(Number(pvEst.wgsLat)) &&
    Number.isFinite(Number(pvEst.wgsLon))
  ) {
    return {
      lat: Number(pvEst.wgsLat),
      lon: Number(pvEst.wgsLon),
      zoom: 18,
      sourceId: earthView.value.sourceId || 'google_sat'
    }
  }
  const matchedCity = matchCityPresetByText(
    `${projectStore.currentProject?.regionName || ''} ${projectStore.currentProject?.projectName || ''}`
  )
  if (matchedCity) {
    return {
      lat: matchedCity.lat,
      lon: matchedCity.lon,
      zoom: matchedCity.zoom,
      sourceId: earthView.value.sourceId || 'google_sat'
    }
  }
  return {
    lat: 39.9042,
    lon: 116.4074,
    zoom: 17,
    sourceId: earthView.value.sourceId || 'google_sat'
  }
})

const normalizeModPowerKw = (val: number | null | undefined) => {
  const n = Number(val)
  if (!Number.isFinite(n) || n <= 0) return 0.65
  return n > 15 ? Number((n / 1000).toFixed(3)) : Number(n.toFixed(3))
}

const createDefaultBuilding = (id = 'B1', name = '1号主楼屋面', len = 25.0, wid = 10.0): BuildingRoofConfig => ({
  buildingId: id,
  buildingName: name,
  enabled: true,
  roofLengthEw: len,
  roofWidthNs: wid,
  roofPolygon: null,
  roofPolygonGeo: null,
  roofPolygonAreaM2: null,
  parapetDistance: 0.8,
  parapetDistanceEw: 0.8,
  parapetDistanceNs: 0.8,
  moduleActualLength: 2.382,
  moduleProjLengthNs: 2.24,
  tiltAngleDeg: 19.88,
  calcProjByTilt: false,
  moduleWidthEw: 1.134,
  moduleGapEw: 0.02,
  rowSpacingNs: 2.46,
  moduleRatedPowerW: 0.65,
  obstacleDeductionCount: 0,
  disabledSlots: []
})

const form = reactive({
  projectId: 1,
  simYear: 2026,
  simTaskId: null as number | null,
  roofLengthEw: 25.0,
  roofWidthNs: 10.0,
  roofPolygon: null as Array<{ xM: number; yM: number }> | null,
  roofPolygonGeo: null as Array<{ lng: number; lat: number }> | null,
  roofPolygonAreaM2: null as number | null,
  parapetDistance: 0.8,
  parapetDistanceEw: 0.8 as number | null,
  parapetDistanceNs: 0.8 as number | null,
  moduleActualLength: 2.382,
  moduleProjLengthNs: 2.24,
  tiltAngleDeg: 19.88 as number | null,
  calcProjByTilt: false,
  moduleWidthEw: 1.134,
  moduleGapEw: 0.02,
  rowSpacingNs: 2.46,
  moduleRatedPowerW: 0.65,
  obstacleDeductionCount: 0,
  disabledSlots: [] as ModuleSlot[],
  buildingConsumptionType: 'NONE' as BuildingConsumptionType,
  loadDataMode: 'MANUAL' as LoadDataMode,
  manualAvgLoadKw: 20.0,
  hourlySeriesSource: 'EXISTING_SERVICE',
  timeWindowMode: 'HOURLY_SLOTS_9_TO_15' as TimeWindowMode,
  loadScaleFactor: 1.0,
  includeHeatPumpLoad: false,
  includeOtherLoad: false,
  buildings: [createDefaultBuilding('B1', '1号主楼屋面', 25.0, 10.0)] as BuildingRoofConfig[],
  activeBuildingId: 'B1',
  multiMergeMode: 'UNIFIED_LOAD' as 'UNIFIED_LOAD' | 'INDEPENDENT_LOAD'
})

const ensureBuildingsList = () => {
  if (!Array.isArray(form.buildings) || form.buildings.length === 0) {
    form.buildings = [
      {
        buildingId: 'B1',
        buildingName: '1号主楼屋面',
        enabled: true,
        roofLengthEw: form.roofLengthEw,
        roofWidthNs: form.roofWidthNs,
        roofPolygon: form.roofPolygon ? JSON.parse(JSON.stringify(form.roofPolygon)) : null,
        roofPolygonGeo: form.roofPolygonGeo ? JSON.parse(JSON.stringify(form.roofPolygonGeo)) : null,
        roofPolygonAreaM2: form.roofPolygonAreaM2 ?? null,
        parapetDistance: form.parapetDistance,
        parapetDistanceEw: independentParapet.value ? form.parapetDistanceEw : form.parapetDistance,
        parapetDistanceNs: independentParapet.value ? form.parapetDistanceNs : form.parapetDistance,
        moduleActualLength: form.moduleActualLength,
        moduleProjLengthNs: form.moduleProjLengthNs,
        tiltAngleDeg: form.tiltAngleDeg,
        calcProjByTilt: form.calcProjByTilt,
        moduleWidthEw: form.moduleWidthEw,
        moduleGapEw: form.moduleGapEw,
        rowSpacingNs: form.rowSpacingNs,
        moduleRatedPowerW: form.moduleRatedPowerW,
        obstacleDeductionCount: form.obstacleDeductionCount,
        disabledSlots: JSON.parse(JSON.stringify(form.disabledSlots || []))
      }
    ]
    form.activeBuildingId = 'B1'
  }
  if (!form.buildings.some((b) => b.buildingId === form.activeBuildingId)) {
    form.activeBuildingId = form.buildings[0].buildingId
  }
}

const syncFormToActiveBuilding = () => {
  ensureBuildingsList()
  const target = form.buildings.find((b) => b.buildingId === form.activeBuildingId)
  if (!target) return
  target.roofLengthEw = form.roofLengthEw
  target.roofWidthNs = form.roofWidthNs
  target.roofPolygon = Array.isArray(form.roofPolygon) && form.roofPolygon.length >= 3
    ? JSON.parse(JSON.stringify(form.roofPolygon))
    : null
  target.roofPolygonGeo = Array.isArray(form.roofPolygonGeo) && form.roofPolygonGeo.length >= 3
    ? JSON.parse(JSON.stringify(form.roofPolygonGeo))
    : null
  target.roofPolygonAreaM2 = form.roofPolygonAreaM2 ?? null
  target.parapetDistance = form.parapetDistance
  target.parapetDistanceEw = independentParapet.value ? form.parapetDistanceEw : null
  target.parapetDistanceNs = independentParapet.value ? form.parapetDistanceNs : null
  target.moduleActualLength = form.moduleActualLength
  target.moduleProjLengthNs = form.calcProjByTilt ? null : form.moduleProjLengthNs
  target.tiltAngleDeg = form.calcProjByTilt ? form.tiltAngleDeg : null
  target.calcProjByTilt = form.calcProjByTilt
  target.moduleWidthEw = form.moduleWidthEw
  target.moduleGapEw = form.moduleGapEw
  target.rowSpacingNs = form.rowSpacingNs
  target.moduleRatedPowerW = form.moduleRatedPowerW
  target.obstacleDeductionCount = form.obstacleDeductionCount
  target.disabledSlots = JSON.parse(JSON.stringify(form.disabledSlots || []))
}

const loadActiveBuildingToForm = () => {
  ensureBuildingsList()
  const active = form.buildings.find((b) => b.buildingId === form.activeBuildingId) || form.buildings[0]
  if (!active) return
  form.roofLengthEw = active.roofLengthEw ?? 25.0
  form.roofWidthNs = active.roofWidthNs ?? 10.0
  form.roofPolygon = Array.isArray(active.roofPolygon) && active.roofPolygon.length >= 3
    ? JSON.parse(JSON.stringify(active.roofPolygon))
    : null
  form.roofPolygonGeo = Array.isArray(active.roofPolygonGeo) && active.roofPolygonGeo.length >= 3
    ? JSON.parse(JSON.stringify(active.roofPolygonGeo))
    : null
  form.roofPolygonAreaM2 = active.roofPolygonAreaM2 ?? null
  form.parapetDistance = active.parapetDistance ?? 0.8
  form.parapetDistanceEw = active.parapetDistanceEw ?? active.parapetDistance ?? 0.8
  form.parapetDistanceNs = active.parapetDistanceNs ?? active.parapetDistance ?? 0.8
  form.moduleActualLength = active.moduleActualLength ?? 2.382
  form.moduleProjLengthNs = active.moduleProjLengthNs ?? 2.24
  form.tiltAngleDeg = active.tiltAngleDeg ?? 19.88
  form.calcProjByTilt = Boolean(active.calcProjByTilt)
  form.moduleWidthEw = active.moduleWidthEw ?? 1.134
  form.moduleGapEw = active.moduleGapEw ?? 0.02
  form.rowSpacingNs = active.rowSpacingNs ?? 2.46
  form.moduleRatedPowerW = normalizeModPowerKw(active.moduleRatedPowerW ?? 0.65)
  active.moduleRatedPowerW = form.moduleRatedPowerW
  form.obstacleDeductionCount = active.obstacleDeductionCount ?? 0
  form.disabledSlots = Array.isArray(active.disabledSlots) ? JSON.parse(JSON.stringify(active.disabledSlots)) : []
}

const hasActivePolygon = computed(
  () => Array.isArray(form.roofPolygon) && form.roofPolygon.length >= 3
)

const currentActiveBuildingName = computed(() => {
  const b = (form.buildings || []).find((x) => x.buildingId === form.activeBuildingId)
  return b?.buildingName || '1号主楼屋面'
})

const enabledBuildingCount = computed(() => {
  return (form.buildings || []).filter((b) => b.enabled !== false).length || 1
})

const buildingTableRows = computed(() => {
  const resMap = new Map<string, BuildingEvalItem>()
  for (const item of evalResult.value?.buildingResults || []) {
    resMap.set(item.buildingId, item)
  }
  return (form.buildings || []).map((b) => {
    const r = resMap.get(b.buildingId)
    return {
      buildingId: b.buildingId,
      buildingName: b.buildingName,
      configRef: b,
      polygonMode: r?.polygonMode ?? (Array.isArray(b.roofPolygon) && b.roofPolygon.length >= 3),
      roofAreaM2: r?.roofAreaM2 ?? b.roofPolygonAreaM2 ?? Number(((r?.roofLengthEwM ?? b.roofLengthEw) * (r?.roofWidthNsM ?? b.roofWidthNs)).toFixed(2)),
      roofLengthEwM: r?.roofLengthEwM ?? b.roofLengthEw,
      roofWidthNsM: r?.roofWidthNsM ?? b.roofWidthNs,
      rowCount: r?.rowCount ?? 0,
      colsPerRow: r?.colsPerRow ?? 0,
      theoreticalModuleCount: r?.theoreticalModuleCount ?? 0,
      obstacleDeductionCount: r?.obstacleDeductionCount ?? 0,
      physicalModuleCount: r?.physicalModuleCount ?? 0,
      physicalCapacityKw: r?.physicalCapacityKw ?? 0,
      recommendedModuleCount: r?.recommendedModuleCount ?? 0,
      recommendedCapacityKw: r?.recommendedCapacityKw ?? 0,
      limitingFactor: r?.limitingFactor ?? 'ROOF_AREA_LIMITED',
      limitingFactorLabel: r?.limitingFactorLabel ?? '屋面面积受限'
    }
  })
})

const switchActiveBuilding = (buildingId: string) => {
  if (!buildingId || buildingId === form.activeBuildingId) return
  syncFormToActiveBuilding()
  form.activeBuildingId = buildingId
  loadActiveBuildingToForm()
  runEvaluation()
}

const handleSelectBuildingRow = (row: any) => {
  if (row?.buildingId && row.buildingId !== form.activeBuildingId) {
    switchActiveBuilding(row.buildingId)
  }
}

const onBuildingEnabledChange = () => {
  if (!form.buildings.some((b) => b.enabled)) {
    form.buildings[0].enabled = true
  }
  runEvaluation()
}

const ensureIndependentBuildingDefaults = () => {
  for (const b of form.buildings || []) {
    if (!b.buildingConsumptionType) {
      b.buildingConsumptionType = form.buildingConsumptionType || 'NONE'
    }
    if (b.manualAvgLoadKw === undefined || b.manualAvgLoadKw === null) {
      b.manualAvgLoadKw = form.manualAvgLoadKw ?? 20.0
    }
  }
}

const handleMergeModeChange = () => {
  if (form.multiMergeMode === 'INDEPENDENT_LOAD') {
    ensureIndependentBuildingDefaults()
  }
  runEvaluation()
}

const onBuildingConsumptionChange = (b: BuildingRoofConfig) => {
  if (b.buildingConsumptionType === 'GOV_HOSPITAL' && (!b.manualAvgLoadKw || b.manualAvgLoadKw === 15)) {
    b.manualAvgLoadKw = 20.0
  } else if (b.buildingConsumptionType === 'SCHOOL_WITH_VACATION' && (!b.manualAvgLoadKw || b.manualAvgLoadKw === 20)) {
    b.manualAvgLoadKw = 15.0
  }
  runEvaluation()
}

const addNewBuilding = () => {
  syncFormToActiveBuilding()
  const nextIdx = form.buildings.length + 1
  const newId = `B${Date.now().toString().slice(-4)}_${nextIdx}`
  const nb = createDefaultBuilding(newId, `${nextIdx}号楼屋面`, 25.0, 10.0)
  nb.moduleRatedPowerW = normalizeModPowerKw(form.moduleRatedPowerW || 0.65)
  if (form.multiMergeMode === 'INDEPENDENT_LOAD') {
    nb.buildingConsumptionType = 'NONE'
    nb.manualAvgLoadKw = 20.0
  }
  form.buildings.push(nb)
  form.activeBuildingId = newId
  loadActiveBuildingToForm()
  ElMessage.success(`已新增【${nb.buildingName}】并切换至该楼栋 CAD 排布图`)
  runEvaluation()
}

const duplicateCurrentBuilding = () => {
  syncFormToActiveBuilding()
  const cur = form.buildings.find((b) => b.buildingId === form.activeBuildingId) || form.buildings[0]
  const nextIdx = form.buildings.length + 1
  const newId = `B${Date.now().toString().slice(-4)}_${nextIdx}`
  const copy: BuildingRoofConfig = JSON.parse(JSON.stringify(cur))
  copy.buildingId = newId
  copy.buildingName = `${cur.buildingName}_副本`
  copy.enabled = true
  form.buildings.push(copy)
  form.activeBuildingId = newId
  loadActiveBuildingToForm()
  ElMessage.success(`已复制【${copy.buildingName}】`)
  runEvaluation()
}

const removeBuilding = (buildingId: string) => {
  if (form.buildings.length <= 1) return
  const idx = form.buildings.findIndex((b) => b.buildingId === buildingId)
  if (idx < 0) return
  const removedName = form.buildings[idx].buildingName
  form.buildings.splice(idx, 1)
  if (!form.buildings.some((b) => b.enabled)) {
    form.buildings[0].enabled = true
  }
  if (form.activeBuildingId === buildingId) {
    form.activeBuildingId = form.buildings[0].buildingId
    loadActiveBuildingToForm()
  }
  if (form.buildings.length === 1 && form.multiMergeMode === 'INDEPENDENT_LOAD') {
    const onlyB = form.buildings[0]
    if (onlyB.buildingConsumptionType) {
      form.buildingConsumptionType = onlyB.buildingConsumptionType
    }
    if (onlyB.manualAvgLoadKw !== undefined && onlyB.manualAvgLoadKw !== null) {
      form.manualAvgLoadKw = onlyB.manualAvgLoadKw
    }
  }
  ElMessage.info(`已移除【${removedName}】并重新合并汇总`)
  runEvaluation()
}

let evalTimer: ReturnType<typeof setTimeout> | null = null

const cancelEvalTimer = () => {
  if (evalTimer) {
    clearTimeout(evalTimer)
    evalTimer = null
  }
}

const scheduleEval = () => {
  hasPendingEval.value = true
  cancelEvalTimer()
  evalTimer = setTimeout(() => {
    evalTimer = null
    runEvaluation()
  }, 180)
}

const sanitizeBuildingForApi = (b: BuildingRoofConfig) => {
  const copy: any = JSON.parse(JSON.stringify(b))
  delete copy.roofPolygonGeo
  delete copy.roofPolygonAreaM2
  copy.roofPolygon = Array.isArray(b.roofPolygon) && b.roofPolygon.length >= 3
    ? b.roofPolygon.map((p) => ({ xM: Number(p.xM), yM: Number(p.yM) }))
    : null
  return copy
}

const buildRequestPayload = (explicitPid?: number) => {
  syncFormToActiveBuilding()
  return {
    projectId: explicitPid || projectStore.currentProjectId || 1,
    simYear: form.simYear,
    simTaskId: form.simTaskId || null,
    roofLengthEw: form.roofLengthEw,
    roofWidthNs: form.roofWidthNs,
    roofPolygon: hasActivePolygon.value
      ? form.roofPolygon!.map((p) => ({ xM: Number(p.xM), yM: Number(p.yM) }))
      : null,
    parapetDistance: form.parapetDistance,
    parapetDistanceEw: independentParapet.value ? form.parapetDistanceEw : null,
    parapetDistanceNs: independentParapet.value ? form.parapetDistanceNs : null,
    moduleActualLength: form.moduleActualLength,
    moduleProjLengthNs: form.calcProjByTilt ? null : form.moduleProjLengthNs,
    tiltAngleDeg: form.calcProjByTilt ? form.tiltAngleDeg : null,
    calcProjByTilt: form.calcProjByTilt,
    moduleWidthEw: form.moduleWidthEw,
    moduleGapEw: form.moduleGapEw,
    rowSpacingNs: form.rowSpacingNs,
    moduleRatedPowerW: form.moduleRatedPowerW,
    obstacleDeductionCount: form.obstacleDeductionCount,
    disabledSlots: form.disabledSlots,
    buildingConsumptionType: form.buildingConsumptionType,
    loadDataMode: form.loadDataMode,
    manualAvgLoadKw: form.manualAvgLoadKw,
    hourlySeriesSource: form.hourlySeriesSource,
    timeWindowMode: form.timeWindowMode,
    loadScaleFactor: form.loadScaleFactor,
    includeHeatPumpLoad: form.includeHeatPumpLoad,
    includeOtherLoad: form.includeOtherLoad,
    buildings: form.buildings.length > 1 ? form.buildings.map(sanitizeBuildingForApi) : undefined,
    activeBuildingId: form.activeBuildingId,
    multiMergeMode: form.multiMergeMode
  }
}

const getStorageKey = (pid: number) => `ry_loadsim_rooftop_pv_${pid || 1}`

const buildSaveSnapshot = () => {
  syncFormToActiveBuilding()
  return {
    independentParapet: independentParapet.value,
    showDetailCallouts: showDetailCallouts.value,
    activeObstacleBrush: activeObstacleBrush.value,
    cadZoom: cadZoom.value,
    earthView: earthView.value.lat != null && earthView.value.lon != null ? { ...earthView.value } : undefined,
    form: JSON.parse(JSON.stringify(form))
  }
}

const applyConfigSnapshot = (cfg: any) => {
  if (!cfg || typeof cfg !== 'object') return
  if (typeof cfg.independentParapet === 'boolean') independentParapet.value = cfg.independentParapet
  if (typeof cfg.showDetailCallouts === 'boolean') showDetailCallouts.value = cfg.showDetailCallouts
  if (cfg.activeObstacleBrush) activeObstacleBrush.value = cfg.activeObstacleBrush
  if (typeof cfg.cadZoom === 'number') cadZoom.value = cfg.cadZoom
  if (cfg.earthView && typeof cfg.earthView === 'object') {
    earthView.value = {
      lat: Number.isFinite(Number(cfg.earthView.lat)) ? Number(cfg.earthView.lat) : null,
      lon: Number.isFinite(Number(cfg.earthView.lon)) ? Number(cfg.earthView.lon) : null,
      zoom: Number.isFinite(Number(cfg.earthView.zoom)) ? Number(cfg.earthView.zoom) : 18,
      sourceId: cfg.earthView.sourceId || 'google_sat'
    }
  }
  const f = cfg.form && typeof cfg.form === 'object' ? cfg.form : cfg
  Object.keys(form).forEach((k) => {
    if (f[k] !== undefined) {
      ;(form as any)[k] =
        (k === 'disabledSlots' || k === 'buildings' || k === 'roofPolygon' || k === 'roofPolygonGeo') && Array.isArray(f[k])
          ? JSON.parse(JSON.stringify(f[k]))
          : f[k]
    }
  })
  ensureBuildingsList()
  if (form.multiMergeMode === 'INDEPENDENT_LOAD') {
    ensureIndependentBuildingDefaults()
  }
  loadActiveBuildingToForm()
}

const saveToProject = async (
  silent = false,
  explicitPid?: number,
  includeResult = true,
  successMsg = '屋面光伏排布评估方案已保存！'
): Promise<boolean> => {
  if (!canEditRooftop.value) {
    return false
  }
  const pid = explicitPid || projectStore.currentProjectId || 1
  const snapshot = buildSaveSnapshot()
  const resultToSave = includeResult ? evalResult.value : null
  safeSetStorageItem(getStorageKey(pid), JSON.stringify({ config: snapshot, result: resultToSave }), { critical: false })
  const manageSaving = !silent && !saving.value
  if (manageSaving) saving.value = true
  try {
    await rooftopPvApi.save(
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
      ElMessage.success(successMsg)
    }
    return true
  } catch (err) {
    if (!silent) {
      ElMessage.error('保存评估方案失败，请检查网络连接')
    }
    return false
  } finally {
    if (manageSaving) saving.value = false
  }
}

let loadProjectSeq = 0
let evalRequestSeq = 0

const runEvaluation = async (autoSave = true, explicitPid?: number): Promise<boolean> => {
  if ((form.parapetDistance ?? 0) < 0.8) {
    ElMessage.warning('组件距女儿墙最小边距不得小于 0.8 m (800 mm)')
    return false
  }
  if (independentParapet.value && ((form.parapetDistanceEw ?? 0) < 0.8 || (form.parapetDistanceNs ?? 0) < 0.8)) {
    ElMessage.warning('东西向与南北向女儿墙边距均不得小于 0.8 m (800 mm)')
    return false
  }
  const targetPid = explicitPid || projectStore.currentProjectId || 1
  const seq = ++evalRequestSeq
  evaluating.value = true
  try {
    const res = await rooftopPvApi.evaluate(buildRequestPayload(targetPid))
    if (seq !== evalRequestSeq || Number(targetPid) !== Number(form.projectId || projectStore.currentProjectId || 1)) {
      return false
    }
    evalResult.value = res.data
    hasPendingEval.value = false
    if (autoSave && hasInitialized.value && !hydrating.value && Number(targetPid) === Number(projectStore.currentProjectId || 1)) {
      await saveToProject(true, targetPid, true)
    }
    return true
  } catch (_) {
    return false
  } finally {
    if (seq === evalRequestSeq) {
      evaluating.value = false
    }
  }
}

const handleEvaluateClick = async () => {
  cancelEvalTimer()
  const targetPid = projectStore.currentProjectId || 1
  const evalOk = await runEvaluation(false, targetPid)
  if (!evalOk) return
  if (canEditRooftop.value && hasInitialized.value && !hydrating.value) {
    const saved = await saveToProject(true, targetPid, true)
    if (saved) {
      ElMessage.success('已完成评估计算并自动保存方案！')
    } else {
      ElMessage.warning('评估计算完成，但自动保存失败，请检查网络后重试')
    }
  } else {
    ElMessage.success('已完成评估计算！')
  }
}

const handleSaveClick = async () => {
  if (!canEditRooftop.value) return
  cancelEvalTimer()
  saving.value = true
  try {
    const evalOk = await runEvaluation(false)
    if (!evalOk) return
    await saveToProject(false, undefined, true, '已完成评估并保存屋面光伏方案！')
  } finally {
    saving.value = false
  }
}

const goToPvStorage = async () => {
  cancelEvalTimer()
  if (hasPendingEval.value || !evalResult.value) {
    const evalOk = await runEvaluation(false)
    if (!evalOk) return
  }
  await saveToProject(true)
  router.push('/loadsim/pv-storage')
}

const handleParapetModeChange = (val: boolean) => {
  if (val) {
    form.parapetDistanceEw = form.parapetDistance
    form.parapetDistanceNs = form.parapetDistance
  }
  runEvaluation()
}

const handleProjModeChange = (byTilt: boolean) => {
  if (byTilt && (form.tiltAngleDeg === null || form.tiltAngleDeg === undefined)) {
    form.tiltAngleDeg = 19.88
  }
  runEvaluation()
}

const handleConsumptionTypeChange = (val: BuildingConsumptionType) => {
  if (val === 'GOV_HOSPITAL' && (form.manualAvgLoadKw === 15 || !form.manualAvgLoadKw)) {
    form.manualAvgLoadKw = 20.0
  } else if (val === 'SCHOOL_WITH_VACATION' && (form.manualAvgLoadKw === 20 || !form.manualAvgLoadKw)) {
    form.manualAvgLoadKw = 15.0
  }
  runEvaluation()
}

const setScaleFactor = (factor: number) => {
  form.loadScaleFactor = factor
  runEvaluation()
}

const resetBuildingDefaults = () => {
  independentParapet.value = false
  form.roofLengthEw = 25.0
  form.roofWidthNs = 10.0
  form.roofPolygon = null
  form.roofPolygonGeo = null
  form.roofPolygonAreaM2 = null
  form.parapetDistance = 0.8
  form.parapetDistanceEw = 0.8
  form.parapetDistanceNs = 0.8
  form.moduleActualLength = 2.382
  form.moduleProjLengthNs = 2.24
  form.calcProjByTilt = false
  form.moduleWidthEw = 1.134
  form.moduleGapEw = 0.02
  form.rowSpacingNs = 2.46
  form.moduleRatedPowerW = 0.65
  form.obstacleDeductionCount = 0
  form.disabledSlots = []
  form.buildingConsumptionType = 'NONE'
  form.loadDataMode = 'MANUAL'
  form.manualAvgLoadKw = 20.0
  if (form.buildings.length > 1 && form.multiMergeMode === 'INDEPENDENT_LOAD') {
    const activeB = form.buildings.find((b) => b.buildingId === form.activeBuildingId)
    if (activeB) {
      activeB.buildingConsumptionType = 'NONE'
      activeB.manualAvgLoadKw = 20.0
    }
  }
  runEvaluation()
}

const toggleModuleObstacle = (mod: CadModulePlacement) => {
  if (!canEditRooftop.value) return
  const idx = form.disabledSlots.findIndex(
    (s) => s.rowIndex === mod.rowIndex && s.colIndex === mod.colIndex
  )
  if (idx >= 0) {
    form.disabledSlots.splice(idx, 1)
  } else {
    form.disabledSlots.push({
      rowIndex: mod.rowIndex,
      colIndex: mod.colIndex,
      obstacleType: activeObstacleBrush.value || '排风扇/空调'
    })
  }
  runEvaluation()
}

const clearObstacles = () => {
  form.disabledSlots = []
  form.obstacleDeductionCount = 0
  runEvaluation()
}

const openEarthMeasureWindow = (mode?: 'area' | 'rect' | Event) => {
  earthInitialMode.value = mode === 'rect' || mode === 'area' ? mode : 'area'
  earthWindowVisible.value = true
}

const clearActivePolygonMode = () => {
  form.roofPolygon = null
  form.roofPolygonGeo = null
  form.roofPolygonAreaM2 = null
  form.disabledSlots = []
  syncFormToActiveBuilding()
  ElMessage.info('已切换回标准矩形（L × W）排布模式')
  runEvaluation()
}

const handleEarthViewChange = (view: { lat: number; lon: number; zoom: number; sourceId: string }) => {
  if (!view) return
  earthView.value = {
    lat: Number.isFinite(Number(view.lat)) ? Number(view.lat) : earthView.value.lat,
    lon: Number.isFinite(Number(view.lon)) ? Number(view.lon) : earthView.value.lon,
    zoom: Number.isFinite(Number(view.zoom)) ? Number(view.zoom) : earthView.value.zoom,
    sourceId: view.sourceId || earthView.value.sourceId
  }
}

const clampRoofDimensionM = (val: number) => {
  const n = Number(val)
  if (!Number.isFinite(n)) return { value: 1, clamped: true }
  const rounded = Number(n.toFixed(2))
  if (rounded < 1) return { value: 1, clamped: true }
  if (rounded > 500) return { value: 500, clamped: true }
  return { value: rounded, clamped: false }
}

const handleApplyEarthDimensions = (payload: {
  roofLengthEw?: number | null
  roofWidthNs?: number | null
  areaM2?: number | null
  roofPolygon?: Array<{ xM: number; yM: number }> | null
  roofPolygonGeo?: Array<{ lng: number; lat: number }> | null
  mode?: string
  centerLat?: number
  centerLon?: number
  zoom?: number
  sourceId?: string
}) => {
  if (!canEditRooftop.value || !payload) return
  if (payload.centerLat != null && payload.centerLon != null) {
    handleEarthViewChange({
      lat: payload.centerLat,
      lon: payload.centerLon,
      zoom: payload.zoom ?? earthView.value.zoom,
      sourceId: payload.sourceId || earthView.value.sourceId
    })
  }

  if (payload.mode === 'polygon' && Array.isArray(payload.roofPolygon) && payload.roofPolygon.length >= 3) {
    const spanEw = Number(payload.roofLengthEw || 0)
    const spanNs = Number(payload.roofWidthNs || 0)
    if (spanEw > 500 || spanNs > 500) {
      ElMessage.warning('框选多边形跨度超过 500 m 上限，请缩小范围至单栋/分区屋顶后重试')
      return
    }
    form.roofPolygon = JSON.parse(JSON.stringify(payload.roofPolygon))
    form.roofPolygonGeo = Array.isArray(payload.roofPolygonGeo)
      ? JSON.parse(JSON.stringify(payload.roofPolygonGeo))
      : null
    form.roofPolygonAreaM2 = payload.areaM2 != null ? Number(Number(payload.areaM2).toFixed(2)) : null
    form.roofLengthEw = clampRoofDimensionM(spanEw).value
    form.roofWidthNs = clampRoofDimensionM(spanNs).value
    form.disabledSlots = []
    syncFormToActiveBuilding()
    ElMessage.success(
      `已按框选多边形（实测面积 ${fmtM(form.roofPolygonAreaM2)} m²）更新【${currentActiveBuildingName.value}】精准排布！`
    )
    runEvaluation()
    return
  }

  if (payload.mode === 'rect') {
    form.roofPolygon = null
    form.roofPolygonGeo = null
    form.roofPolygonAreaM2 = null
    form.disabledSlots = []
  }

  let anyClamped = false
  if (payload.roofLengthEw != null && Number.isFinite(Number(payload.roofLengthEw))) {
    const resL = clampRoofDimensionM(payload.roofLengthEw)
    form.roofLengthEw = resL.value
    if (resL.clamped) anyClamped = true
  }
  if (payload.roofWidthNs != null && Number.isFinite(Number(payload.roofWidthNs))) {
    const resW = clampRoofDimensionM(payload.roofWidthNs)
    form.roofWidthNs = resW.value
    if (resW.clamped) anyClamped = true
  }
  syncFormToActiveBuilding()
  ElMessage.success(
    anyClamped
      ? `已将测量尺寸回填至【${currentActiveBuildingName.value}】（部分超限值已自动钳位至 1~500 m）`
      : `已将测量尺寸（${fmtM(form.roofLengthEw)} × ${fmtM(form.roofWidthNs)} m）回填至【${currentActiveBuildingName.value}】`
  )
  runEvaluation()
}

const handleAddBuildingFromEarth = (payload: {
  roofLengthEw: number
  roofWidthNs: number
  areaM2?: number | null
  roofPolygon?: Array<{ xM: number; yM: number }> | null
  roofPolygonGeo?: Array<{ lng: number; lat: number }> | null
  mode?: string
  centerLat?: number
  centerLon?: number
  zoom?: number
  sourceId?: string
}) => {
  if (!canEditRooftop.value || !payload) return
  if (payload.centerLat != null && payload.centerLon != null) {
    handleEarthViewChange({
      lat: payload.centerLat,
      lon: payload.centerLon,
      zoom: payload.zoom ?? earthView.value.zoom,
      sourceId: payload.sourceId || earthView.value.sourceId
    })
  }
  const isPoly = payload.mode === 'polygon' && Array.isArray(payload.roofPolygon) && payload.roofPolygon.length >= 3
  if (isPoly && (Number(payload.roofLengthEw || 0) > 500 || Number(payload.roofWidthNs || 0) > 500)) {
    ElMessage.warning('框选多边形跨度超过 500 m 上限，请缩小范围至单栋屋顶后重试')
    return
  }

  syncFormToActiveBuilding()
  const resL = clampRoofDimensionM(payload.roofLengthEw)
  const resW = clampRoofDimensionM(payload.roofWidthNs)
  const nextIdx = form.buildings.length + 1
  const newId = `B${Date.now().toString().slice(-4)}_${nextIdx}`
  const nb = createDefaultBuilding(newId, `${nextIdx}号楼屋面`, resL.value, resW.value)
  if (isPoly) {
    nb.roofPolygon = JSON.parse(JSON.stringify(payload.roofPolygon))
    nb.roofPolygonGeo = Array.isArray(payload.roofPolygonGeo)
      ? JSON.parse(JSON.stringify(payload.roofPolygonGeo))
      : null
    nb.roofPolygonAreaM2 = payload.areaM2 != null ? Number(Number(payload.areaM2).toFixed(2)) : null
  }
  nb.moduleRatedPowerW = normalizeModPowerKw(form.moduleRatedPowerW || 0.65)
  if (form.multiMergeMode === 'INDEPENDENT_LOAD') {
    nb.buildingConsumptionType = 'NONE'
    nb.manualAvgLoadKw = 20.0
  }
  form.buildings.push(nb)
  form.activeBuildingId = newId
  loadActiveBuildingToForm()
  ElMessage.success(
    isPoly
      ? `已按框选多边形（${fmtM(nb.roofPolygonAreaM2)} m²）新增【${nb.buildingName}】`
      : `已按测量尺寸（${resL.value.toFixed(2)} × ${resW.value.toFixed(2)} m）新增【${nb.buildingName}】`
  )
  runEvaluation()
}

const fetchLoadPreview = async () => {
  previewLoading.value = true
  try {
    const startH = 9
    const endH = form.timeWindowMode === 'SAMPLE_POINTS_9_TO_16' ? 16 : 15
    const res = await rooftopPvApi.loadPreview({
      projectId: projectStore.currentProjectId || 1,
      simYear: form.simYear,
      simTaskId: form.simTaskId || undefined,
      hourlySeriesSource: form.hourlySeriesSource,
      loadScaleFactor: form.loadScaleFactor,
      includeHeatPumpLoad: form.includeHeatPumpLoad,
      includeOtherLoad: form.includeOtherLoad,
      windowStartHour: startH,
      windowEndHour: endH
    })
    loadPreviewData.value = res.data
  } finally {
    previewLoading.value = false
  }
}

const cad = computed<CadLayoutData>(() => {
  if (evalResult.value?.cadLayout) {
    return evalResult.value.cadLayout
  }
  return {
    roofLengthMm: (form.roofLengthEw || 25) * 1000,
    roofWidthMm: (form.roofWidthNs || 10) * 1000,
    parapetEwMm: (form.parapetDistance || 0.8) * 1000,
    parapetNsMm: (form.parapetDistance || 0.8) * 1000,
    moduleWidthMm: (form.moduleWidthEw || 1.134) * 1000,
    moduleProjLengthMm: (form.moduleProjLengthNs || 2.24) * 1000,
    moduleGapEwMm: (form.moduleGapEw || 0.02) * 1000,
    rowSpacingNsMm: (form.rowSpacingNs || 2.46) * 1000,
    northRemainMm: 2260,
    eastRemainMm: 1140,
    arrayWidthMm: 23060,
    arrayHeightMm: 6940,
    modules: []
  }
})

/** 按屋面尺寸等比例缩放 CAD 标注字号与线宽基准 (25000mm 时 u=1) */
const u = computed(() => {
  const maxSpan = Math.max(cad.value.roofLengthMm, cad.value.roofWidthMm, 8000)
  return maxSpan / 25000
})

const isCadPolygon = computed(() =>
  Boolean(
    cad.value.polygonMode &&
    Array.isArray(cad.value.roofPolygonMm) &&
    cad.value.roofPolygonMm.length >= 3
  )
)

const cadPolygonPointsStr = computed(() => {
  if (!isCadPolygon.value) return ''
  return (cad.value.roofPolygonMm || []).map((p) => `${p.xMm},${p.yMm}`).join(' ')
})

const cadPolygonEdgeLabels = computed(() => {
  if (!isCadPolygon.value) return []
  const pts = cad.value.roofPolygonMm || []
  const unit = u.value
  const labels: Array<{ x: number; y: number; text: string }> = []
  for (let i = 0; i < pts.length; i++) {
    const a = pts[i]
    const b = pts[(i + 1) % pts.length]
    const lenMm = Math.hypot(b.xMm - a.xMm, b.yMm - a.yMm)
    if (lenMm < 2500 * unit) continue
    labels.push({
      x: (a.xMm + b.xMm) / 2,
      y: (a.yMm + b.yMm) / 2,
      text: `${(lenMm / 1000).toFixed(1)}m`
    })
  }
  return labels
})

const svgMetrics = computed(() => {
  const unit = u.value
  const padLeft = 3000 * unit
  const padRight = 3200 * unit
  const padTop = 2200 * unit
  const padBottom = 2500 * unit
  const vbX = -padLeft
  const vbY = -padTop
  const vbW = cad.value.roofLengthMm + padLeft + padRight
  const vbH = cad.value.roofWidthMm + padTop + padBottom
  return {
    padLeft,
    padRight,
    padTop,
    padBottom,
    vbX,
    vbY,
    vbW,
    vbH,
    viewBox: `${vbX} ${vbY} ${vbW} ${vbH}`
  }
})

/** 右侧链式垂直标注段：北侧余距 / 组件投影长 / 行间距 / 南侧女儿墙距 */
const rightVerticalSegments = computed(() => {
  const c = cad.value
  const rows = evalResult.value?.rowCount ?? 0
  if (rows <= 0) return []
  const segs: Array<{ y1: number; y2: number; label: string }> = []

  // 由北到南收集每排的 yTop 与 yBottom
  const rowBands: Array<{ yTop: number; yBottom: number }> = []
  for (let r = rows - 1; r >= 0; r--) {
    const yBottom = c.roofWidthMm - c.parapetNsMm - r * (c.moduleProjLengthMm + c.rowSpacingNsMm)
    const yTop = yBottom - c.moduleProjLengthMm
    rowBands.push({ yTop, yBottom })
  }

  // 北侧余距 (y=0 到最北排顶部)
  if (rowBands[0].yTop > 1) {
    segs.push({ y1: 0, y2: rowBands[0].yTop, label: `${Math.round(rowBands[0].yTop)}` })
  }

  // 各排投影长度与排间净距
  for (let i = 0; i < rowBands.length; i++) {
    const band = rowBands[i]
    segs.push({ y1: band.yTop, y2: band.yBottom, label: `${Math.round(c.moduleProjLengthMm)}` })
    if (i < rowBands.length - 1) {
      const nextBand = rowBands[i + 1]
      if (nextBand.yTop - band.yBottom > 1) {
        segs.push({
          y1: band.yBottom,
          y2: nextBand.yTop,
          label: `${Math.round(nextBand.yTop - band.yBottom)}`
        })
      }
    }
  }

  // 最南排底边到南侧屋顶外沿 (女儿墙安全距)
  const southBottom = rowBands[rowBands.length - 1].yBottom
  if (c.roofWidthMm - southBottom > 1) {
    segs.push({ y1: southBottom, y2: c.roofWidthMm, label: `${Math.round(c.roofWidthMm - southBottom)}` })
  }

  return segs
})

const activeBuildingEval = computed<BuildingEvalItem | null>(() => {
  const list = evalResult.value?.buildingResults
  if (!Array.isArray(list) || list.length === 0) return null
  const aid = evalResult.value?.activeBuildingId || form.activeBuildingId
  return list.find((b) => b.buildingId === aid) || list[0]
})

const isLoadLimited = computed(() => evalResult.value?.limitingFactor === 'LOAD_CONSUMPTION_LIMITED')

const cadRecommendedCount = computed(
  () => activeBuildingEval.value?.recommendedModuleCount ?? evalResult.value?.recommendedModuleCount ?? 0
)
const cadRecommendedCapacityKw = computed(
  () => activeBuildingEval.value?.recommendedCapacityKw ?? evalResult.value?.recommendedCapacityKw ?? 0
)
const cadPhysicalCount = computed(
  () => activeBuildingEval.value?.physicalModuleCount ?? evalResult.value?.physicalModuleCount ?? 0
)
const cadDisabledSlotCount = computed(
  () => activeBuildingEval.value?.disabledSlotCount ?? evalResult.value?.disabledSlotCount ?? 0
)
const cadLimitingFactorLabel = computed(
  () => activeBuildingEval.value?.limitingFactorLabel ?? evalResult.value?.limitingFactorLabel ?? ''
)
const cadIsLoadLimited = computed(
  () => (activeBuildingEval.value?.limitingFactor ?? evalResult.value?.limitingFactor) === 'LOAD_CONSUMPTION_LIMITED'
)
const cadCurtailedCount = computed(() => Math.max(0, cadPhysicalCount.value - cadRecommendedCount.value))

const buildModuleTooltip = (mod: CadModulePlacement) => {
  const pos = `第 ${mod.rowIndex + 1} 排（自南向北）· 第 ${mod.colIndex + 1} 列（自西向东）`
  if (mod.disabled) {
    return `${pos}｜已标记为障碍物【${mod.obstacleType || '障碍物'}】（点击取消避让）`
  }
  const status = mod.selectedForInstall ? '推荐安装' : '受消纳上限限制削减'
  return `${pos}｜${form.moduleRatedPowerW} kW｜状态：${status}（点击标记为「${activeObstacleBrush.value}」占用）`
}

const shortenObstacleLabel = (label: string | null) => {
  if (!label) return '障碍'
  if (label.includes('排风扇')) return '排风扇'
  if (label.includes('空调')) return '空调'
  if (label.includes('透气')) return '透气孔'
  return label.slice(0, 3)
}

const exportCadSvg = () => {
  if (!cadSvgRef.value) return
  const serializer = new XMLSerializer()
  const source = serializer.serializeToString(cadSvgRef.value)
  const blob = new Blob([source], { type: 'image/svg+xml;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  const namePrefix = form.buildings.length > 1 ? `${evalResult.value?.activeBuildingName || currentActiveBuildingName.value}_` : ''
  const sizeTag = isCadPolygon.value
    ? `多边形_${fmtM(activeBuildingEval.value?.roofAreaM2 ?? evalResult.value?.roofAreaM2)}m2`
    : `${form.roofLengthEw}x${form.roofWidthNs}m`
  a.download = `${namePrefix}屋面光伏排布CAD_${sizeTag}.svg`
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  URL.revokeObjectURL(url)
  ElMessage.success('已导出 1:1 CAD 矢量排布图纸 (.svg)')
}

const fmtKw = (val: number | null | undefined) => {
  if (val === null || val === undefined || Number.isNaN(Number(val))) return '0.00'
  return Number(val).toFixed(2)
}

const fmtM = (val: number | null | undefined) => {
  if (val === null || val === undefined || Number.isNaN(Number(val))) return '0.00'
  return Number(val).toFixed(2)
}

const resetToProjectDefaults = (pid: number) => {
  cancelEvalTimer()
  hasPendingEval.value = false
  independentParapet.value = false
  showDetailCallouts.value = true
  activeObstacleBrush.value = '排风扇'
  cadZoom.value = 1
  loadPreviewData.value = null
  earthView.value = { lat: null, lon: null, zoom: 18, sourceId: 'google_sat' }
  Object.assign(form, {
    projectId: pid,
    simYear: projectStore.defaultProjectYear || 2026,
    simTaskId: null,
    roofLengthEw: 25.0,
    roofWidthNs: 10.0,
    roofPolygon: null,
    roofPolygonGeo: null,
    roofPolygonAreaM2: null,
    parapetDistance: 0.8,
    parapetDistanceEw: 0.8,
    parapetDistanceNs: 0.8,
    moduleActualLength: 2.382,
    moduleProjLengthNs: 2.24,
    tiltAngleDeg: 19.88,
    calcProjByTilt: false,
    moduleWidthEw: 1.134,
    moduleGapEw: 0.02,
    rowSpacingNs: 2.46,
    moduleRatedPowerW: 0.65,
    obstacleDeductionCount: 0,
    disabledSlots: [],
    buildingConsumptionType: 'NONE',
    loadDataMode: 'MANUAL',
    manualAvgLoadKw: 20.0,
    hourlySeriesSource: 'EXISTING_SERVICE',
    timeWindowMode: 'HOURLY_SLOTS_9_TO_15',
    loadScaleFactor: 1.0,
    includeHeatPumpLoad: false,
    includeOtherLoad: false,
    buildings: [createDefaultBuilding('B1', '1号主楼屋面', 25.0, 10.0)],
    activeBuildingId: 'B1',
    multiMergeMode: 'UNIFIED_LOAD'
  })
}

const loadSavedForProject = async (pid: number) => {
  const seq = ++loadProjectSeq
  evalRequestSeq++
  hydrating.value = true
  try {
    resetToProjectDefaults(pid)
    await projectStore.fetchSharedContext(pid)
    if (seq !== loadProjectSeq) return
    let loaded = false
    let needFreshEval = true
    let serverStale = false
    let serverStaleReason = ''
    try {
      const res = await rooftopPvApi.getSaved(pid, { silentError: true })
      if (seq !== loadProjectSeq) return
      serverStale = Boolean(res.data?.stale)
      serverStaleReason = res.data?.staleReason || ''
      if (res.data?.exists && res.data?.config) {
        applyConfigSnapshot(res.data.config)
        form.projectId = pid
        loaded = true
        if (!serverStale && res.data.result && form.loadDataMode !== 'SERIES_8760') {
          evalResult.value = res.data.result
          needFreshEval = false
        }
      }
    } catch (_) {}

    if (seq !== loadProjectSeq) return
    if (!loaded) {
      const raw = safeGetStorageItem(getStorageKey(pid), null)
      if (raw) {
        try {
          const parsed = JSON.parse(raw)
          if (parsed?.config) {
            applyConfigSnapshot(parsed.config)
            form.projectId = pid
            loaded = true
            if (parsed.result && form.loadDataMode !== 'SERIES_8760') {
              evalResult.value = parsed.result
              needFreshEval = false
            }
          }
        } catch (_) {}
      }
    }

    if (needFreshEval) {
      const evalOk = await runEvaluation(false, pid)
      if (seq !== loadProjectSeq) return
      if (evalOk && loaded && (form.loadDataMode === 'SERIES_8760' || serverStale) && canEditRooftop.value) {
        await saveToProject(true, pid, true)
      }
      if (evalOk && serverStale && serverStaleReason) {
        ElMessage.success(`已自动同步上游变更（${serverStaleReason}）并刷新屋面光伏评估`)
      }
    }
  } finally {
    if (seq === loadProjectSeq) {
      hydrating.value = false
      hasInitialized.value = true
    }
  }
}

watch(
  () => projectStore.currentProjectId,
  async (newPid, oldPid) => {
    if (!hasInitialized.value || !newPid || newPid === oldPid) return
    cancelEvalTimer()
    if (oldPid && !hydrating.value && Number(form.projectId) === Number(oldPid)) {
      if (hasPendingEval.value) {
        await runEvaluation(false, oldPid)
      }
      await saveToProject(true, oldPid, true)
    }
    await loadSavedForProject(newPid)
  }
)

onMounted(async () => {
  await loadSavedForProject(projectStore.currentProjectId || 1)
})

onUnmounted(() => {
  cancelEvalTimer()
  if (hasInitialized.value && !hydrating.value) {
    saveToProject(true, form.projectId || projectStore.currentProjectId || 1, !hasPendingEval.value)
  }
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
.linkage-strip {
  margin-bottom: 12px;
  padding: 8px 12px;
  background: var(--es-primary-soft);
  border: 1px solid var(--es-primary-soft-border);
  border-radius: 8px;
  font-size: 12px;
  color: var(--es-primary-active);
  line-height: 1.5;
}
.field-sub-hint {
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.3;
  margin-top: 2px;
}
.header-left-group {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.header-title {
  font-size: 16px;
  font-weight: 700;
  color: #1f2937;
}
.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.rooftop-kpi-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 12px;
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
@media (max-width: 1439px) {
  .rooftop-kpi-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}
@media (max-width: 991px) {
  .rooftop-kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
.kpi-tile.kpi-highlight.is-area-limited {
  background: var(--es-primary-soft);
  border-color: var(--es-primary-soft-border);
}
.kpi-tile.kpi-highlight.is-load-limited {
  background: #fffbeb;
  border-color: #fcd34d;
}
.kpi-label {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 4px;
}
.kpi-val {
  font-size: 19px;
  font-weight: 700;
  color: #0f172a;
  line-height: 1.25;
}
.kpi-val small {
  font-size: 12px;
  font-weight: 500;
}
.kpi-sub {
  margin-top: 4px;
  font-size: 12px;
  color: #475569;
}
.text-blue { color: var(--es-primary); }
.text-gray { color: #4b5563; }
.text-indigo { color: #4338ca; }
.text-teal { color: #0f766e; }
.text-amber { color: #d97706; }
.text-muted { color: #94a3b8; }

.card-title-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-weight: 600;
  font-size: 14px;
}
.eval-form :deep(.el-form-item) {
  margin-bottom: 10px;
}
.eval-form :deep(.el-divider--horizontal) {
  margin: 12px 0 10px;
}
.input-with-unit {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}
.unit-hint {
  font-size: 12px;
  color: #64748b;
  white-space: nowrap;
}
.preview-box {
  margin-top: 10px;
  background: #f8fafc;
  border: 1px dashed #cbd5e1;
  border-radius: 6px;
  padding: 10px 12px;
  font-size: 12px;
  color: #334155;
  line-height: 1.7;
}
.preview-title {
  font-weight: 600;
  margin-bottom: 4px;
  color: #0f172a;
}
.preview-row {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}

.cad-legend {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  margin-bottom: 10px;
  font-size: 12px;
  color: #475569;
  padding: 6px 10px;
  background: #f8fafc;
  border-radius: 4px;
  border: 1px solid #e2e8f0;
}
.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.swatch {
  display: inline-block;
  width: 14px;
  height: 14px;
  border-radius: 2px;
}
.swatch-roof {
  border: 2px solid #111827;
  background: #f8fafc;
}
.swatch-pv {
  background: #2563eb;
  border: 1px solid #1e3a8a;
}
.swatch-curtailed {
  background: #dbeafe;
  border: 1px dashed #f59e0b;
}
.swatch-obstacle {
  background: repeating-linear-gradient(45deg, #e5e7eb, #e5e7eb 3px, #6b7280 3px, #6b7280 5px);
  border: 1px solid #4b5563;
}
.swatch-dim {
  height: 2px;
  background: #dc2626;
}

.cad-viewport {
  width: 100%;
  overflow: auto;
  border: 1px solid #cbd5e1;
  border-radius: 6px;
  background: #f1f5f9;
  padding: 10px;
  box-sizing: border-box;
}
.cad-sheet {
  margin: 0 auto;
  background: #ffffff;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.08);
}
.cad-svg {
  display: block;
  width: 100%;
  height: auto;
}
.pv-module-cell {
  cursor: pointer;
}
.pv-module-cell:hover .module-rect {
  stroke: #f59e0b;
  filter: brightness(1.08);
}
.formula-code {
  font-family: Consolas, 'Courier New', monospace;
  font-size: 12px;
  color: #0f172a;
  background: #f1f5f9;
  padding: 2px 6px;
  border-radius: 4px;
}
.stats-bar {
  margin-top: 10px;
  padding: 8px 12px;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 4px;
  display: flex;
  flex-wrap: wrap;
  gap: 18px;
  font-size: 12px;
  color: #78350f;
}
.multi-building-panel {
  margin-top: 14px;
  padding: 12px 14px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
}
.multi-building-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.mb-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.mb-title {
  font-size: 14px;
  font-weight: 700;
  color: #1e293b;
}
.mb-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
:deep(.active-building-row) {
  background-color: #eff6ff !important;
}
.multi-building-summary-footer {
  margin-top: 8px;
  padding: 8px 12px;
  background: #f0fdf4;
  border: 1px solid #bbf7d0;
  border-radius: 6px;
  font-size: 13px;
  color: #166534;
}
.earth-quick-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 10px;
  margin-bottom: 10px;
  background: #eff6ff;
  border: 1px dashed #93c5fd;
  border-radius: 6px;
  flex-wrap: wrap;
}
.earth-quick-tip {
  font-size: 12px;
  color: #1e40af;
}
.polygon-mode-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding: 8px 10px;
  margin-bottom: 10px;
  background: #ecfdf5;
  border: 1px solid #6ee7b7;
  border-radius: 6px;
}
.poly-banner-text {
  font-size: 12px;
  color: #065f46;
}
.poly-banner-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

@media (max-width: 768px) {
  .kpi-tile {
    padding: 10px;
  }
  .kpi-val {
    font-size: 16px;
  }
  .cad-viewport {
    padding: 6px;
    -webkit-overflow-scrolling: touch;
  }
}
</style>
