<template>
  <div class="pv-estimate-page">
    <!-- 顶部操作与硬性口径说明条 -->
    <el-card class="box-card toolbar-card" shadow="never">
      <div class="toolbar-inner">
        <div class="toolbar-title-area">
          <h3 class="page-title">
            <el-icon color="#E6A23C" style="margin-right: 6px; vertical-align: -2px"><Sunny /></el-icon>
            【{{ projectStore.currentProject?.projectName || '当前项目' }}】光伏发电量计算（pvlib 物理仿真）
          </h3>
          <div class="badge-row">
            <el-tag size="small" type="primary" effect="plain">后端统一坐标系：WGS-84</el-tag>
            <el-tag size="small" type="info" effect="plain">罗盘方位角：0°正北 / 90°正东 / 180°正南 / 270°正西</el-tag>
            <el-tag size="small" type="success" effect="plain">标准时间轴：UTC+8 · 8760 小时</el-tag>
          </div>
        </div>

        <div class="toolbar-actions">
          <el-button v-if="canSaveEstimate" type="primary" :loading="estimating" @click="runEstimate(false)">
            <el-icon><VideoPlay /></el-icon> 执行光伏测算
          </el-button>
          <el-button v-if="canSaveEstimate" plain :loading="estimating" @click="runEstimate(true)">
            <el-icon><Refresh /></el-icon> 跳过缓存重算
          </el-button>
          <el-button v-if="canSaveEstimate" type="primary" plain :loading="saving" @click="saveToProject(false)">
            <el-icon><FolderChecked /></el-icon> 保存测算方案
          </el-button>
          <el-button
            v-if="canSaveEstimate"
            type="warning"
            plain
            :loading="syncing"
            :disabled="!result?.hourlyAcKw?.length"
            @click="openSyncDialog"
          >
            <el-icon><Connection /></el-icon> 同步至项目光储测算
          </el-button>
          <el-button v-if="canExportEstimate" type="success" plain :disabled="!result" @click="handleExportCsv">
            <el-icon><Download /></el-icon> 导出 8760 小时 CSV
          </el-button>
        </div>
      </div>

      <!-- 项目绑定与上下游联动状态条 -->
      <div class="linkage-banner">
        <div class="linkage-items">
          <span class="linkage-chip">
            <strong>项目方案绑定：</strong>
            <template v-if="savedMeta.exists">
              <el-tag size="small" type="success" effect="plain">已绑定当前项目</el-tag>
              <span v-if="savedMeta.updateTime" class="linkage-muted" style="margin-left: 6px">
                保存于 {{ formatShortTime(savedMeta.updateTime) }}
              </span>
            </template>
            <span v-else class="linkage-muted">当前项目暂未保存测算方案（执行测算后将自动绑定）</span>
          </span>
          <span class="linkage-divider">|</span>
          <span v-if="rooftopSummary?.exists && rooftopSummary?.recommendedCapacityKw != null" class="linkage-chip">
            <strong>屋面光伏推荐：</strong>
            {{ Number(rooftopSummary.recommendedCapacityKw).toFixed(2) }} kWp
            <el-button v-if="canSaveEstimate" type="primary" link size="small" style="margin-left: 4px" @click="applyRooftopCapacity">
              一键带入容量
            </el-button>
          </span>
          <span v-else class="linkage-chip linkage-muted">
            屋面光伏评估：暂未保存推荐容量
          </span>
          <span class="linkage-divider">|</span>
          <span class="linkage-chip">
            <strong>下游光储基准联动：</strong>
            <template v-if="syncMeta.syncedDatasetId">
              <el-tag size="small" type="warning" effect="plain">
                已同步：{{ syncMeta.syncedDatasetName || `数据集 #${syncMeta.syncedDatasetId}` }}
                ({{ Number(syncMeta.syncedReferenceCapKw || form.capacityKw).toFixed(2) }} kWp)
              </el-tag>
            </template>
            <span v-else class="linkage-muted">尚未同步 8760h 曲线至光伏基准库</span>
          </span>
        </div>
        <div class="linkage-nav">
          <el-button
            v-if="authStore.canNavigate('/loadsim/rooftop-pv', 'loadsim:rooftop:view')"
            link
            type="primary"
            size="small"
            @click="router.push('/loadsim/rooftop-pv')"
          >
            屋面评估 →
          </el-button>
          <el-button
            v-if="authStore.canNavigate('/pv/baseline-data', 'loadsim:pvdata:view')"
            link
            type="warning"
            size="small"
            @click="router.push('/pv/baseline-data')"
          >
            光伏出力库 →
          </el-button>
          <el-button
            v-if="authStore.canNavigate('/loadsim/pv-storage', 'loadsim:pvstorage:view')"
            link
            type="success"
            size="small"
            @click="router.push('/loadsim/pv-storage')"
          >
            光储荷测算 →
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 主体两栏布局：左侧参数配置区，右侧指标与图表展示区 -->
    <el-row :gutter="16">
      <!-- 左侧：参数配置区 -->
      <el-col :xs="24" :lg="10">
        <!-- 卡片 1：地理选点与坐标系转换 -->
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>1. 地理选点与坐标系自动转换</span>
              <el-tag size="small" :type="convertedWgs.offsetMeters > 0 ? 'warning' : 'success'">
                {{ convertedWgs.offsetMeters > 0 ? `已纠偏 ${convertedWgs.offsetMeters} m` : 'WGS-84 直传' }}
              </el-tag>
            </div>
          </template>

          <el-form :disabled="!canSaveEstimate" label-width="104px" size="small">
            <div class="proj-loc-sync-strip">
              <div class="proj-loc-info">
                <strong>项目位置联动：</strong>
                <template v-if="projectHasCoords">
                  <span>
                    {{ projectLocationLabel || '当前项目' }}
                    ({{ Number(projectStore.currentProject.longitude).toFixed(4) }}°E,
                    {{ Number(projectStore.currentProject.latitude).toFixed(4) }}°N)
                  </span>
                </template>
                <span v-else class="linkage-muted">当前项目暂未在【项目管理】设置位置坐标</span>
              </div>
              <div class="proj-loc-actions">
                <el-button v-if="canSaveEstimate && projectHasCoords" size="small" type="primary" link @click="applyProjectLocation">
                  载入项目位置
                </el-button>
                <el-button
                  v-if="canSaveEstimate && canEditProjectLocation"
                  size="small"
                  type="success"
                  link
                  :loading="writingProjectLoc"
                  @click="writeCurrentLocationToProject"
                >
                  将当前坐标回写至项目
                </el-button>
              </div>
            </div>
            <el-form-item label="输入坐标系">
              <el-radio-group v-model="sourceCrs">
                <el-radio-button label="GCJ-02">GCJ-02（高德/腾讯）</el-radio-button>
                <el-radio-button label="BD-09">BD-09（百度）</el-radio-button>
                <el-radio-button label="WGS-84">WGS-84（标准GPS）</el-radio-button>
              </el-radio-group>
            </el-form-item>

            <el-form-item label="城市快捷预设">
              <el-select
                v-model="selectedCityKey"
                clearable
                filterable
                placeholder="选择中国代表城市（自动填入 WGS-84）"
                style="width: 100%"
                @change="handleSelectCityPreset"
              >
                <el-option
                  v-for="city in CITY_PRESETS"
                  :key="city.key"
                  :label="`${city.province} - ${city.city} (${city.lon}°E, ${city.lat}°N)`"
                  :value="city.key"
                />
              </el-select>
            </el-form-item>

            <el-form-item label="快捷粘贴坐标">
              <div style="display: flex; gap: 6px; width: 100%">
                <el-input
                  v-model="pasteCoordText"
                  clearable
                  placeholder="粘贴如 121.4737, 31.2304"
                  @keyup.enter="applyPastedCoord"
                />
                <el-button plain @click="applyPastedCoord">解析填入</el-button>
              </div>
            </el-form-item>

            <el-row :gutter="10">
              <el-col :xs="24" :sm="12">
                <el-form-item label="原始经度 (°E)" label-width="104px">
                  <el-input-number
                    v-model="inputLon"
                    :min="-180"
                    :max="180"
                    :precision="6"
                    :step="0.01"
                    controls-position="right"
                    style="width: 100%"
                  />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :sm="12">
                <el-form-item label="原始纬度 (°N)" label-width="104px">
                  <el-input-number
                    v-model="inputLat"
                    :min="-90"
                    :max="90"
                    :precision="6"
                    :step="0.01"
                    controls-position="right"
                    style="width: 100%"
                  />
                </el-form-item>
              </el-col>
            </el-row>
          </el-form>

          <!-- 实时 WGS-84 转换回显框 -->
          <div class="wgs-preview-box">
            <div class="wgs-preview-row">
              <span class="wgs-label">下发后端标准 WGS-84：</span>
              <span class="wgs-coords">
                {{ convertedWgs.lon.toFixed(6) }}°E, {{ convertedWgs.lat.toFixed(6) }}°N
              </span>
            </div>
            <div class="wgs-preview-sub">
              <span>源坐标系：{{ sourceCrs }}</span>
              <span>纠偏位移：{{ convertedWgs.offsetMeters }} 米</span>
              <span>东西分区：{{ convertedWgs.lon < 80 ? '西部 (<80°E · PVGIS)' : '中东部 (>=80°E · NSRDB优先)' }}</span>
            </div>
          </div>

          <!-- 交互式选点地图 -->
          <ChinaMapPicker
            :wgs-lat="convertedWgs.lat"
            :wgs-lon="convertedWgs.lon"
            :weather-grids="weatherGrids"
            :matched-grid="previewOrResultGrid"
            @pick="(p) => canSaveEstimate && handleMapPick(p)"
            @resolve-address="(addr) => canSaveEstimate && handleMapResolveAddress(addr)"
          />

          <!-- 最近气象网格预览条 -->
          <div class="grid-preview-strip">
            <template v-if="previewGridLoading">
              <span style="color: #909399">正在检索最近本地气象网格...</span>
            </template>
            <template v-else-if="previewGrid">
              <div>
                <strong>预匹配气象网格：</strong>
                <span>{{ previewGrid.province }} {{ previewGrid.city }} ({{ previewGrid.regionCode }})</span>
                <el-tag size="small" :type="previewGrid.dataSource === 'NSRDB' ? 'primary' : 'warning'" style="margin-left: 6px">
                  {{ previewGrid.dataSource }}
                </el-tag>
              </div>
              <div class="grid-preview-meta">
                距离 {{ previewGrid.distanceKm }} km · 海拔 {{ previewGrid.altitude ?? 0 }} m
              </div>
            </template>
            <template v-else>
              <span style="color: #909399">
                {{ previewGridNotice || '等待气象网格索引数据就绪（需先运行第一步气象脚本入库）' }}
              </span>
            </template>
          </div>
        </el-card>

        <!-- 卡片 2：电站物理参数配置 -->
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>2. 光伏电站物理参数</span>
              <el-tag size="small" type="info">{{ formatAzimuthLabel(form.azimuth) }}</el-tag>
            </div>
          </template>

          <el-form :model="form" :disabled="!canSaveEstimate" label-width="116px" size="default">
            <el-form-item label="装机容量 (kWp)">
              <el-input-number
                v-model="form.capacityKw"
                :min="0.1"
                :max="10000000"
                :precision="2"
                :step="10"
                style="width: 100%"
                @change="handleCapacityChange"
              />
            </el-form-item>

            <el-form-item label="组件倾角 (°)">
              <div style="display: flex; gap: 8px; width: 100%; align-items: center">
                <el-input-number
                  v-model="form.tilt"
                  :min="0"
                  :max="90"
                  :precision="1"
                  :step="1"
                  style="flex: 1"
                />
                <el-button size="small" plain @click="applyRecommendedTilt">
                  按纬度推荐 ({{ recommendedTiltByLat(convertedWgs.lat) }}°)
                </el-button>
              </div>
            </el-form-item>

            <el-form-item label="罗盘方位角 (°)">
              <el-input-number
                v-model="form.azimuth"
                :min="0"
                :max="360"
                :precision="1"
                :step="5"
                style="width: 100%"
              />
              <div class="quick-pills">
                <el-button
                  v-for="item in AZIMUTH_PRESETS"
                  :key="item.deg"
                  size="small"
                  :type="Math.abs(form.azimuth - item.deg) < 0.5 ? 'primary' : ''"
                  plain
                  @click="form.azimuth = item.deg"
                >
                  {{ item.label }}
                </el-button>
              </div>
            </el-form-item>

            <el-form-item label="安装方式">
              <el-select v-model="form.mountingType" style="width: 100%">
                <el-option
                  v-for="opt in MOUNTING_TYPE_OPTIONS"
                  :key="opt.value"
                  :label="opt.label"
                  :value="opt.value"
                />
              </el-select>
              <div class="form-tip">{{ currentMountingMeta.hint }}</div>
            </el-form-item>

            <el-form-item label="温度系数 (%/°C)">
              <el-input-number
                v-model="form.gammaPdcPct"
                :min="-1.0"
                :max="-0.05"
                :precision="2"
                :step="0.01"
                style="width: 100%"
              />
              <div class="quick-pills">
                <el-button
                  v-for="item in GAMMA_PDC_PRESETS"
                  :key="item.valuePct"
                  size="small"
                  :type="Math.abs(form.gammaPdcPct - item.valuePct) < 0.005 ? 'primary' : ''"
                  plain
                  @click="form.gammaPdcPct = item.valuePct"
                >
                  {{ item.label }}
                </el-button>
              </div>
            </el-form-item>

            <el-form-item label="系统综合损耗 (%)">
              <el-input-number
                v-model="form.lossesPct"
                :min="0"
                :max="99.9"
                :precision="1"
                :step="0.5"
                :disabled="useSplitLosses"
                style="width: 100%"
              />
              <div class="loss-mode-row">
                <el-switch
                  v-model="useSplitLosses"
                  size="small"
                  active-text="专业模式：细分直流/交流损耗"
                  inactive-text="默认总损耗自动拆分"
                  @change="handleToggleSplitLosses"
                />
              </div>
              <div v-if="!useSplitLosses" class="form-tip">
                默认按总非限发损耗守恒自动拆分：逆变器前直流损耗约 {{ autoSplitPreview.dcLossesPct.toFixed(2) }}% + 逆变器后交流损耗约
                {{ autoSplitPreview.acLossesPct.toFixed(2) }}%（先扣直流前损，再经逆变器限发，最后扣交流后损）。
              </div>
              <div v-else class="split-loss-panel">
                <el-row :gutter="10">
                  <el-col :xs="24" :sm="12">
                    <div class="split-loss-label">逆变器前直流损耗 (%)</div>
                    <el-input-number
                      v-model="form.dcLossesPct"
                      :min="0"
                      :max="50"
                      :precision="2"
                      :step="0.5"
                      size="small"
                      style="width: 100%"
                    />
                    <div class="form-tip">积灰/遮挡/LID/失配/直流线损（限发前扣除）</div>
                  </el-col>
                  <el-col :xs="24" :sm="12">
                    <div class="split-loss-label">逆变器后交流损耗 (%)</div>
                    <el-input-number
                      v-model="form.acLossesPct"
                      :min="0"
                      :max="30"
                      :precision="2"
                      :step="0.5"
                      size="small"
                      style="width: 100%"
                    />
                    <div class="form-tip">交流线损/箱变损耗/可用率（限发后扣除）</div>
                  </el-col>
                </el-row>
                <div class="split-loss-footer">
                  <span>等效总非限发损耗：<strong>{{ splitEquivalentLossPct.toFixed(2) }}%</strong></span>
                  <el-button link type="primary" size="small" @click="resetSplitLossesFromTotal">
                    按总损耗重算拆分
                  </el-button>
                </div>
              </div>
            </el-form-item>

            <el-row :gutter="10">
              <el-col :xs="24" :sm="12">
                <el-form-item label="容配比 (DC/AC)" label-width="116px">
                  <el-input-number
                    v-model="form.dcAcRatio"
                    :min="0.5"
                    :max="3.0"
                    :precision="3"
                    :step="0.05"
                    style="width: 100%"
                    @change="handleDcAcRatioChange"
                  />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :sm="12">
                <el-form-item label="逆变器交流 (kW)" label-width="116px">
                  <el-input-number
                    v-model="form.inverterAcKw"
                    :min="0.05"
                    :max="20000000"
                    :precision="2"
                    :step="10"
                    style="width: 100%"
                    @change="handleInverterAcKwChange"
                  />
                </el-form-item>
              </el-col>
            </el-row>
            <div class="form-tip form-tip-indented">
              容配比与逆变器额定交流功率双向联动，按装机容量自动换算（可直填项目逆变器总容量，如 304 kWp 配 237 kW）
            </div>

            <el-row :gutter="10">
              <el-col :xs="24" :sm="12">
                <el-form-item label="启动阈值 (%)" label-width="116px">
                  <el-input-number
                    v-model="form.inverterStartupPct"
                    :min="0"
                    :max="5"
                    :precision="1"
                    :step="0.1"
                    style="width: 100%"
                  />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :sm="12">
                <el-form-item label="海拔 (m, 可选)" label-width="116px">
                  <el-input-number
                    v-model="form.altitude"
                    :min="-500"
                    :max="9000"
                    :precision="1"
                    :placeholder="'自动取网格'"
                    style="width: 100%"
                  />
                </el-form-item>
              </el-col>
            </el-row>
            <div class="form-tip form-tip-indented" style="margin-bottom: 0">
              低功率启动截止阈值（占逆变器额定直流输入比例，默认 1.0% 消除 &lt;1 kW 虚假微光出力，设 0 关闭）
            </div>
          </el-form>
        </el-card>
      </el-col>

      <!-- 右侧：结果展示区 -->
      <el-col :xs="24" :lg="14">
        <!-- 未测算引导空态 -->
        <el-card v-if="!result" class="box-card empty-result-card" shadow="never">
          <el-empty :description="canSaveEstimate ? '请在左侧选点并配置电站参数后点击「执行光伏测算」' : '当前项目尚未保存光伏发电量测算结果（当前账号为只读查看权限）'">
            <el-button v-if="canSaveEstimate" type="primary" :loading="estimating" @click="runEstimate(false)">
              立即使用当前参数测算
            </el-button>
          </el-empty>
        </el-card>

        <template v-else>
          <!-- 顶部 4 个核心指标卡片 -->
          <el-row :gutter="12" class="kpi-row">
            <el-col :xs="12" :sm="6">
              <el-card shadow="never" class="kpi-card kpi-blue">
                <div class="kpi-label">年总发电量</div>
                <div class="kpi-value">{{ formatNumber(result.annualAcKwh, 1) }} <span class="kpi-unit">kWh</span></div>
                <div class="kpi-sub">约 {{ (result.annualAcKwh / 10000).toFixed(2) }} 万度</div>
              </el-card>
            </el-col>
            <el-col :xs="12" :sm="6">
              <el-card shadow="never" class="kpi-card kpi-green">
                <div class="kpi-label">等效利用小时数</div>
                <div class="kpi-value">{{ formatNumber(result.specificYieldKwhPerKwp, 1) }} <span class="kpi-unit">h</span></div>
                <div class="kpi-sub">{{ formatNumber(result.specificYieldKwhPerKwp, 2) }} kWh/kWp</div>
              </el-card>
            </el-col>
            <el-col :xs="12" :sm="6">
              <el-card shadow="never" class="kpi-card kpi-orange">
                <div class="kpi-label">系统性能比 (PR)</div>
                <div class="kpi-value">{{ (result.performanceRatio * 100).toFixed(2) }} <span class="kpi-unit">%</span></div>
                <div class="kpi-sub">PR = {{ Number(result.performanceRatio).toFixed(4) }}</div>
              </el-card>
            </el-col>
            <el-col :xs="12" :sm="6">
              <el-card shadow="never" class="kpi-card kpi-purple">
                <div class="kpi-label">容量因子 (CF)</div>
                <div class="kpi-value">{{ (result.capacityFactor * 100).toFixed(2) }} <span class="kpi-unit">%</span></div>
                <div class="kpi-sub">CF = {{ Number(result.capacityFactor).toFixed(4) }}</div>
              </el-card>
            </el-col>
          </el-row>

          <!-- 测算溯源状态条 -->
          <el-card class="box-card trace-card" shadow="never">
            <div class="trace-bar">
              <div class="trace-item">
                <span class="trace-key">匹配气象站：</span>
                <strong>
                  {{ result.matchedGrid?.province }} {{ result.matchedGrid?.city }}
                  ({{ result.matchedGrid?.regionCode }})
                </strong>
                <el-tag size="small" :type="result.matchedGrid?.dataSource === 'NSRDB' ? 'primary' : 'warning'" style="margin-left: 6px">
                  {{ result.matchedGrid?.dataSource }}
                </el-tag>
                <span class="trace-muted">距电站 {{ result.matchedGrid?.distanceKm }} km</span>
              </div>
              <div class="trace-item">
                <el-tag v-if="lastAppliedMeta" size="small" effect="plain" type="info">
                  {{ getMountingTypeMeta(lastAppliedMeta.mountingType).shortLabel }}
                </el-tag>
                <span v-if="lastAppliedMeta" class="trace-muted">
                  {{
                    lastAppliedMeta.useSplitLosses
                      ? `直流 ${Number(lastAppliedMeta.dcLossesPct).toFixed(2)}% + 交流 ${Number(lastAppliedMeta.acLossesPct).toFixed(2)}%`
                      : `综合损耗 ${Number(lastAppliedMeta.lossesPct).toFixed(1)}% 自动拆分`
                  }}
                  · γ={{ Number(lastAppliedMeta.gammaPdcPct).toFixed(2) }}%/°C
                  · 逆变 {{ Number(lastAppliedMeta.inverterAcKw).toFixed(1) }}kW / 启动 {{ Number(lastAppliedMeta.inverterStartupPct).toFixed(1) }}%
                </span>
                <el-tag size="small" :type="result.cacheHit ? 'success' : 'info'">
                  {{ result.cacheHit ? 'Redis 24h 缓存命中' : 'pvlib 实时物理仿真' }}
                </el-tag>
                <span class="trace-muted">耗时 {{ result.elapsedMs }} ms</span>
              </div>
            </div>
          </el-card>

          <!-- ECharts 图表 1：月度发电量柱状图 -->
          <el-card class="box-card" shadow="never">
            <template #header>
              <div class="card-header">
                <span>1~12 月发电量分布柱状图（kWh）</span>
                <el-tag size="small" type="info" effect="plain">点击柱子可切换下方典型日到该月 15 日</el-tag>
              </div>
            </template>
            <div ref="monthlyChartRef" class="chart-box"></div>
          </el-card>

          <!-- ECharts 图表 2：典型日 / 可选日期 24 小时功率曲线图 -->
          <el-card class="box-card" shadow="never">
            <template #header>
              <div class="daily-header">
                <div class="daily-title-row">
                  <span>典型日 24 小时交流出力曲线（kW · UTC+8）</span>
                  <div class="daily-kpis">
                    <el-tag size="small" type="primary">当日累计 {{ currentDaySlice.dailyKwh }} kWh</el-tag>
                    <el-tag size="small" type="success">峰值 {{ currentDaySlice.peakKw }} kW ({{ currentDaySlice.peakHourLabel }})</el-tag>
                  </div>
                </div>
                <div class="daily-controls">
                  <el-date-picker
                    v-model="selectedDateStr"
                    type="date"
                    size="small"
                    :clearable="false"
                    value-format="YYYY-MM-DD"
                    format="MM-DD"
                    style="width: 120px"
                  />
                  <el-button-group size="small">
                    <el-button
                      v-for="preset in TYPICAL_DAY_PRESETS"
                      :key="preset.key"
                      :type="isPresetActive(preset.month, preset.day) ? 'primary' : ''"
                      @click="setSelectedMonthDay(preset.month, preset.day)"
                    >
                      {{ preset.label }}
                    </el-button>
                    <el-button
                      :type="isPresetActive(extremeDays.peakDay.month, extremeDays.peakDay.day) ? 'warning' : ''"
                      @click="setSelectedMonthDay(extremeDays.peakDay.month, extremeDays.peakDay.day)"
                    >
                      峰值日 ({{ extremeDays.peakDay.label }})
                    </el-button>
                    <el-button
                      :type="isPresetActive(extremeDays.troughDay.month, extremeDays.troughDay.day) ? 'info' : ''"
                      @click="setSelectedMonthDay(extremeDays.troughDay.month, extremeDays.troughDay.day)"
                    >
                      谷值日 ({{ extremeDays.troughDay.label }})
                    </el-button>
                  </el-button-group>
                  <el-switch
                    v-model="showMonthlyAvgOverlay"
                    size="small"
                    inline-prompt
                    active-text="叠加月均曲线"
                    inactive-text="仅当日曲线"
                  />
                </div>
              </div>
            </template>
            <div ref="dailyChartRef" class="chart-box"></div>
          </el-card>
        </template>
      </el-col>
    </el-row>

    <!-- 同步至项目光伏基准库与光储测算弹窗 -->
    <el-dialog v-model="syncDialog.visible" title="同步 8760h 光伏曲线至当前项目光储测算" width="520px">
      <el-form label-width="155px" size="default">
        <el-form-item label="归属项目">
          <el-tag type="primary" effect="plain">{{ projectStore.currentProject?.projectName || '当前项目' }}</el-tag>
        </el-form-item>
        <el-form-item label="基准曲线名称" required>
          <el-input v-model="syncDialog.datasetName" placeholder="如：pvlib物理仿真_上海市_100kWp" />
        </el-form-item>
        <el-form-item label="参照装机容量">
          <span><b>{{ Number(form.capacityKw).toFixed(2) }} kWp</b>（年发电 {{ formatNumber(result?.annualAcKwh, 1) }} kWh）</span>
        </el-form-item>
        <el-form-item label="设为项目默认基准">
          <el-switch v-model="syncDialog.setAsDefault" />
          <span class="dialog-hint">在【光伏出力数据管理】设为默认生效曲线</span>
        </el-form-item>
        <el-form-item label="联动更新光储测算">
          <el-switch v-model="syncDialog.syncToPvStorage" />
          <span class="dialog-hint">将 AE 列自动切换为 EXISTING_SERVICE 并对齐基准容量</span>
        </el-form-item>
        <el-form-item v-if="syncDialog.syncToPvStorage" label="同步光储装机容量">
          <el-switch v-model="syncDialog.syncInstalledCap" />
          <span class="dialog-hint">同步将光储测算的装机容量更新为 {{ Number(form.capacityKw).toFixed(2) }} kWp</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="syncDialog.visible = false">取消</el-button>
        <el-button type="primary" plain :loading="syncing" @click="submitSync(false)">
          保存并同步曲线
        </el-button>
        <el-button
          v-if="authStore.canNavigate('/loadsim/pv-storage', 'loadsim:pvstorage:view')"
          type="warning"
          :loading="syncing"
          @click="submitSync(true)"
        >
          同步并前往光储测算
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import echarts from '@/utils/echarts'
import { ElMessage } from 'element-plus'
import { projectApi, pvEstimateApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import ChinaMapPicker from '@/views/loadsim/components/ChinaMapPicker.vue'
import { parseCoordPairText, toWgs84 } from '@/utils/coordTransform'
import { formatProjectLocationSummary, hasValidProjectCoords, parseDistrictTextToParts } from '@/utils/projectLocationUtils'
import {
  DEFAULT_AC_LOSSES_PCT,
  DEFAULT_DC_LOSSES_PCT,
  DEFAULT_GAMMA_PDC_PCT,
  DEFAULT_INVERTER_STARTUP_PCT,
  DEFAULT_LOSSES_PCT,
  GAMMA_PDC_PRESETS,
  MOUNTING_TYPE_OPTIONS,
  TYPICAL_DAY_PRESETS,
  buildDefaultSyncedDatasetName,
  buildHourly8760Csv,
  buildPvEstimatePayload,
  buildPvEstimateSaveConfig,
  combineDcAcLossesPct,
  computeDcAcRatioFromInverter,
  computeInverterAcKw,
  computeMonthlyAvgDay24Hours,
  findExtremeDays,
  formatAzimuthLabel,
  getMountingTypeMeta,
  normalizeAzimuth,
  recommendedTiltByLat,
  sliceDay24Hours,
  splitLossesConserving
} from '@/utils/pvEstimateUtils'

const CITY_PRESETS = [
  { key: '310100', province: '上海市', city: '上海市', lon: 121.4737, lat: 31.2304 },
  { key: '110100', province: '北京市', city: '北京市', lon: 116.4074, lat: 39.9042 },
  { key: '440100', province: '广东省', city: '广州市', lon: 113.2644, lat: 23.1291 },
  { key: '440300', province: '广东省', city: '深圳市', lon: 114.0579, lat: 22.5431 },
  { key: '330100', province: '浙江省', city: '杭州市', lon: 120.1551, lat: 30.2741 },
  { key: '320100', province: '江苏省', city: '南京市', lon: 118.7969, lat: 32.0603 },
  { key: '510100', province: '四川省', city: '成都市', lon: 104.0668, lat: 30.5728 },
  { key: '610100', province: '陕西省', city: '西安市', lon: 108.9398, lat: 34.3416 },
  { key: '420100', province: '湖北省', city: '武汉市', lon: 114.3055, lat: 30.5928 },
  { key: '230100', province: '黑龙江省', city: '哈尔滨市', lon: 126.535, lat: 45.8038 },
  { key: '150100', province: '内蒙古自治区', city: '呼和浩特市', lon: 111.7492, lat: 40.8426 },
  { key: '150200', province: '内蒙古自治区', city: '包头市', lon: 109.8404, lat: 40.6574 },
  { key: '150300', province: '内蒙古自治区', city: '乌海市', lon: 106.7942, lat: 39.655 },
  { key: '150600', province: '内蒙古自治区', city: '鄂尔多斯市', lon: 109.7813, lat: 39.6083 },
  { key: '640100', province: '宁夏回族自治区', city: '银川市', lon: 106.2309, lat: 38.4872 },
  { key: '540100', province: '西藏自治区', city: '拉萨市', lon: 91.1, lat: 29.65 },
  { key: '650100', province: '新疆维吾尔自治区', city: '乌鲁木齐市', lon: 87.6168, lat: 43.8256 },
  { key: '653101', province: '新疆维吾尔自治区', city: '喀什市', lon: 75.9897, lat: 39.4677 },
  { key: '653201', province: '新疆维吾尔自治区', city: '和田市', lon: 79.9222, lat: 37.1142 }
]

const AZIMUTH_PRESETS = [
  { deg: 180, label: '正南 180°' },
  { deg: 135, label: '东南 135°' },
  { deg: 225, label: '西南 225°' },
  { deg: 90, label: '正东 90°' },
  { deg: 270, label: '正西 270°' },
  { deg: 0, label: '正北 0°' }
]

const router = useRouter()
const projectStore = useProjectStore()
const authStore = useAuthStore()

const canSaveEstimate = computed(() => authStore.hasPermi('loadsim:pvestimate:edit'))
const canExportEstimate = computed(() => authStore.hasPermi('loadsim:pvestimate:export'))
const canEditProjectLocation = computed(() => authStore.hasPermi('loadsim:project:edit'))
const projectHasCoords = computed(() => hasValidProjectCoords(projectStore.currentProject))
const projectLocationLabel = computed(() => formatProjectLocationSummary(projectStore.currentProject))
const writingProjectLoc = ref(false)
const pickedAddrMeta = reactive({
  provinceName: '',
  cityName: '',
  districtName: '',
  locationAddress: ''
})
const rooftopSummary = computed(() => projectStore.sharedContext?.rooftopPv || null)

const sourceCrs = ref('WGS-84')
const inputLon = ref(111.7492)
const inputLat = ref(40.8426)
const selectedCityKey = ref('150100')
const pasteCoordText = ref('')

const form = reactive({
  capacityKw: 100.0,
  tilt: 35.0,
  azimuth: 180.0,
  lossesPct: DEFAULT_LOSSES_PCT,
  dcLossesPct: DEFAULT_DC_LOSSES_PCT,
  acLossesPct: DEFAULT_AC_LOSSES_PCT,
  dcAcRatio: 1.15,
  inverterAcKw: computeInverterAcKw(100.0, 1.15),
  mountingType: 'semi_integrated_rooftop',
  gammaPdcPct: -0.3,
  inverterStartupPct: DEFAULT_INVERTER_STARTUP_PCT,
  altitude: undefined
})

const useSplitLosses = ref(false)
const lastAppliedMeta = ref(null)
const savedMeta = reactive({
  exists: false,
  updateTime: null
})
const syncMeta = reactive({
  syncedDatasetId: null,
  syncedDatasetName: '',
  syncedReferenceCapKw: null,
  syncedAt: ''
})
const saving = ref(false)
const syncing = ref(false)
const syncDialog = reactive({
  visible: false,
  datasetName: '',
  setAsDefault: true,
  syncToPvStorage: true,
  syncInstalledCap: true
})

const weatherGrids = ref([])
const previewGrid = ref(null)
const previewGridLoading = ref(false)
const previewGridNotice = ref('')

const estimating = ref(false)
const result = ref(null)

const selectedDateStr = ref('2026-06-21')
const showMonthlyAvgOverlay = ref(true)

const monthlyChartRef = ref(null)
const dailyChartRef = ref(null)
let monthlyChart = null
let dailyChart = null
let chartResizeObserver = null
let previewTimer = null
let estimateSeq = 0
let previewGridSeq = 0
let loadSavedSeq = 0

function resetPickedAddrMeta() {
  pickedAddrMeta.provinceName = ''
  pickedAddrMeta.cityName = ''
  pickedAddrMeta.districtName = ''
  pickedAddrMeta.locationAddress = ''
}

const convertedWgs = computed(() => {
  const lon = Number(inputLon.value)
  const lat = Number(inputLat.value)
  if (!Number.isFinite(lon) || !Number.isFinite(lat)) {
    return { lon: 111.7492, lat: 40.8426, sourceCrs: sourceCrs.value, offsetMeters: 0 }
  }
  return toWgs84(lon, lat, sourceCrs.value)
})

const previewOrResultGrid = computed(() => {
  return previewGrid.value || result.value?.matchedGrid || null
})

const selectedMonthDay = computed(() => {
  const parts = String(selectedDateStr.value || '2026-06-21').split('-')
  const month = Number(parts[1]) || 6
  const day = Number(parts[2]) || 21
  return { month, day }
})

const currentDaySlice = computed(() => {
  const hourly = result.value?.hourlyAcKw || []
  return sliceDay24Hours(hourly, selectedMonthDay.value.month, selectedMonthDay.value.day)
})

const extremeDays = computed(() => {
  return findExtremeDays(result.value?.hourlyAcKw || [])
})

const currentMountingMeta = computed(() => {
  return getMountingTypeMeta(form.mountingType)
})

const autoSplitPreview = computed(() => {
  return splitLossesConserving(form.lossesPct)
})

const splitEquivalentLossPct = computed(() => {
  return combineDcAcLossesPct(form.dcLossesPct, form.acLossesPct)
})

function handleToggleSplitLosses(enabled) {
  if (enabled) {
    const split = splitLossesConserving(form.lossesPct, { clampToEditableBounds: true })
    form.dcLossesPct = split.dcLossesPct
    form.acLossesPct = split.acLossesPct
  }
}

function resetSplitLossesFromTotal() {
  const split = splitLossesConserving(form.lossesPct, { clampToEditableBounds: true })
  form.dcLossesPct = split.dcLossesPct
  form.acLossesPct = split.acLossesPct
}

function handleCapacityChange() {
  form.inverterAcKw = computeInverterAcKw(form.capacityKw, form.dcAcRatio)
}

function handleDcAcRatioChange() {
  form.inverterAcKw = computeInverterAcKw(form.capacityKw, form.dcAcRatio)
}

function handleInverterAcKwChange() {
  const rawRatio =
    Number(form.capacityKw) > 0 && Number(form.inverterAcKw) > 0
      ? Number(form.capacityKw) / Number(form.inverterAcKw)
      : 1.15
  const nextRatio = computeDcAcRatioFromInverter(form.capacityKw, form.inverterAcKw)
  form.dcAcRatio = nextRatio
  if (rawRatio < 0.5 || rawRatio > 3.0) {
    form.inverterAcKw = computeInverterAcKw(form.capacityKw, nextRatio)
  }
}

function formatNumber(val, digits = 2) {
  const num = Number(val)
  if (!Number.isFinite(num)) return '-'
  return num.toLocaleString('zh-CN', {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits
  })
}

function setSelectedMonthDay(month, day) {
  const m = String(month).padStart(2, '0')
  const d = String(day).padStart(2, '0')
  selectedDateStr.value = `2026-${m}-${d}`
}

function isPresetActive(month, day) {
  return selectedMonthDay.value.month === month && selectedMonthDay.value.day === day
}

function applyRecommendedTilt() {
  form.tilt = recommendedTiltByLat(convertedWgs.value.lat)
}

function handleSelectCityPreset(cityKey) {
  if (!cityKey) return
  const city = CITY_PRESETS.find((c) => c.key === cityKey)
  if (!city) return
  resetPickedAddrMeta()
  pickedAddrMeta.provinceName = city.province || ''
  pickedAddrMeta.cityName = city.city || ''
  pickedAddrMeta.locationAddress = `${city.province || ''}${city.city || ''}`
  sourceCrs.value = 'WGS-84'
  inputLon.value = city.lon
  inputLat.value = city.lat
}

function applyPastedCoord() {
  const parsed = parseCoordPairText(pasteCoordText.value)
  if (!parsed) {
    ElMessage.warning('未能识别坐标，请输入格式如 121.4737, 31.2304')
    return
  }
  resetPickedAddrMeta()
  inputLon.value = Number(parsed.lon.toFixed(6))
  inputLat.value = Number(parsed.lat.toFixed(6))
  selectedCityKey.value = ''
  ElMessage.success(`已解析坐标 (${inputLon.value}, ${inputLat.value})，当前按 ${sourceCrs.value} 自动转换`)
}

function handleMapPick(payload) {
  selectedCityKey.value = ''
  if (payload.district) {
    Object.assign(pickedAddrMeta, parseDistrictTextToParts(payload.district))
  } else {
    pickedAddrMeta.provinceName = payload.province || ''
    pickedAddrMeta.cityName = payload.city || ''
    pickedAddrMeta.districtName = ''
  }
  pickedAddrMeta.locationAddress = payload.fullAddress || ''

  if (payload.sourceCrs === 'GCJ-02' && payload.rawGcjLon != null && payload.rawGcjLat != null) {
    sourceCrs.value = 'GCJ-02'
    inputLon.value = payload.rawGcjLon
    inputLat.value = payload.rawGcjLat
    if (payload.cityLabel && payload.cityLabel !== '高德地图选点' && payload.cityLabel !== '高德拖拽选点') {
      ElMessage.success(`已定位「${payload.cityLabel}」并转换为 WGS-84 (${payload.lon}, ${payload.lat})`)
    } else {
      ElMessage.success(`高德拾取 GCJ-02 坐标已自动转换为 WGS-84 (${payload.lon}, ${payload.lat})`)
    }
  } else {
    sourceCrs.value = 'WGS-84'
    inputLon.value = payload.lon
    inputLat.value = payload.lat
  }
}

function handleMapResolveAddress(payload) {
  if (!payload) return
  if (payload.provinceName) pickedAddrMeta.provinceName = payload.provinceName
  if (payload.cityName) pickedAddrMeta.cityName = payload.cityName
  if (payload.districtName) pickedAddrMeta.districtName = payload.districtName
  if (payload.locationAddress) pickedAddrMeta.locationAddress = payload.locationAddress
}

function applyProjectLocation() {
  const cur = projectStore.currentProject
  if (!hasValidProjectCoords(cur)) {
    ElMessage.info('当前项目尚未设置地理坐标')
    return
  }
  pickedAddrMeta.provinceName = cur.provinceName || ''
  pickedAddrMeta.cityName = cur.cityName || ''
  pickedAddrMeta.districtName = cur.districtName || ''
  pickedAddrMeta.locationAddress = cur.locationAddress || ''
  sourceCrs.value = 'WGS-84'
  inputLon.value = Number(cur.longitude)
  inputLat.value = Number(cur.latitude)
  selectedCityKey.value = ''
  form.tilt = recommendedTiltByLat(Number(cur.latitude))
  ElMessage.success(`已载入项目位置 (${inputLon.value.toFixed(4)}°E, ${inputLat.value.toFixed(4)}°N) 并同步推荐倾角 ${form.tilt}°`)
}

async function writeCurrentLocationToProject() {
  const pid = projectStore.currentProjectId
  if (!pid) return
  const { lon, lat } = convertedWgs.value
  if (!Number.isFinite(lon) || !Number.isFinite(lat)) return
  writingProjectLoc.value = true
  try {
    const patch = {
      projectId: pid,
      longitude: Number(lon.toFixed(6)),
      latitude: Number(lat.toFixed(6))
    }
    if (pickedAddrMeta.provinceName) patch.provinceName = pickedAddrMeta.provinceName
    if (pickedAddrMeta.cityName) patch.cityName = pickedAddrMeta.cityName
    if (pickedAddrMeta.districtName) patch.districtName = pickedAddrMeta.districtName
    if (pickedAddrMeta.locationAddress) patch.locationAddress = pickedAddrMeta.locationAddress
    await projectApi.update(patch)
    await projectStore.fetchProjects()
    ElMessage.success('已将当前 WGS-84 坐标回写保存至项目基础信息！')
  } finally {
    writingProjectLoc.value = false
  }
}

async function fetchReadyWeatherGrids() {
  try {
    const res = await pvEstimateApi.listWeatherGrids({ silentError: true })
    if (Array.isArray(res?.data)) {
      weatherGrids.value = res.data
    }
  } catch {
    // 忽略未入库时的静默初始化错误
  }
}

async function refreshNearestGridPreview() {
  const { lat, lon } = convertedWgs.value
  if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return
  const seq = ++previewGridSeq
  previewGridLoading.value = true
  previewGridNotice.value = ''
  try {
    const res = await pvEstimateApi.nearestWeatherGrid(lat, lon, { silentError: true })
    if (seq !== previewGridSeq) return
    previewGrid.value = res?.data || null
  } catch (err) {
    if (seq !== previewGridSeq) return
    previewGrid.value = null
    previewGridNotice.value = err?.message || '暂无可用本地气象网格索引'
  } finally {
    if (seq === previewGridSeq) {
      previewGridLoading.value = false
    }
  }
}

function scheduleNearestGridPreview() {
  if (previewTimer) clearTimeout(previewTimer)
  previewTimer = setTimeout(() => {
    refreshNearestGridPreview()
  }, 350)
}

function formatShortTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').substring(0, 19)
}

function applyRooftopCapacity() {
  const rec = rooftopSummary.value
  if (!rec?.exists || rec?.recommendedCapacityKw == null) {
    ElMessage.info('当前项目尚未保存屋面光伏评估推荐装机容量')
    return
  }
  form.capacityKw = Number(Number(rec.recommendedCapacityKw).toFixed(2))
  form.inverterAcKw = computeInverterAcKw(form.capacityKw, form.dcAcRatio)
  ElMessage.success(`已带入屋面光伏评估推荐装机容量 ${form.capacityKw} kWp`)
}

function buildCurrentSaveConfig() {
  return buildPvEstimateSaveConfig({
    sourceCrs: sourceCrs.value,
    inputLon: inputLon.value,
    inputLat: inputLat.value,
    wgsLon: convertedWgs.value.lon,
    wgsLat: convertedWgs.value.lat,
    selectedCityKey: selectedCityKey.value,
    useSplitLosses: useSplitLosses.value,
    form,
    syncMeta: syncMeta.syncedDatasetId ? { ...syncMeta } : null
  })
}

function applySavedSnapshot(savedPayload) {
  if (!savedPayload?.exists || !savedPayload?.config) return
  const cfg = savedPayload.config
  if (cfg.sourceCrs) sourceCrs.value = cfg.sourceCrs
  if (cfg.inputLon != null) inputLon.value = Number(cfg.inputLon)
  if (cfg.inputLat != null) inputLat.value = Number(cfg.inputLat)
  selectedCityKey.value = cfg.selectedCityKey || ''
  useSplitLosses.value = Boolean(cfg.useSplitLosses)

  const f = cfg.form || {}
  if (f.capacityKw != null) form.capacityKw = Number(f.capacityKw)
  if (f.tilt != null) form.tilt = Number(f.tilt)
  if (f.azimuth != null) form.azimuth = Number(f.azimuth)
  if (f.lossesPct != null) form.lossesPct = Number(f.lossesPct)
  if (f.dcLossesPct != null) form.dcLossesPct = Number(f.dcLossesPct)
  if (f.acLossesPct != null) form.acLossesPct = Number(f.acLossesPct)
  if (f.dcAcRatio != null) form.dcAcRatio = Number(f.dcAcRatio)
  form.inverterAcKw =
    f.inverterAcKw != null
      ? Number(f.inverterAcKw)
      : computeInverterAcKw(form.capacityKw, form.dcAcRatio)
  if (f.mountingType) form.mountingType = f.mountingType
  if (f.gammaPdcPct != null) form.gammaPdcPct = Number(f.gammaPdcPct)
  if (f.inverterStartupPct != null) form.inverterStartupPct = Number(f.inverterStartupPct)
  form.altitude = f.altitude != null && f.altitude !== '' ? Number(f.altitude) : undefined

  syncMeta.syncedDatasetId = cfg.syncedDatasetId ?? null
  syncMeta.syncedDatasetName = cfg.syncedDatasetName || ''
  syncMeta.syncedReferenceCapKw = cfg.syncedReferenceCapKw ?? null
  syncMeta.syncedAt = cfg.syncedAt || ''

  savedMeta.exists = true
  savedMeta.updateTime = savedPayload.updateTime || null

  if (savedPayload.result && Array.isArray(savedPayload.result.hourlyAcKw) && savedPayload.result.hourlyAcKw.length > 0) {
    result.value = savedPayload.result
    lastAppliedMeta.value = {
      mountingType: form.mountingType,
      useSplitLosses: useSplitLosses.value,
      lossesPct: form.lossesPct,
      dcLossesPct: form.dcLossesPct,
      acLossesPct: form.acLossesPct,
      gammaPdcPct: form.gammaPdcPct,
      inverterAcKw: form.inverterAcKw,
      inverterStartupPct: form.inverterStartupPct
    }
    if (savedPayload.result.matchedGrid) {
      previewGrid.value = savedPayload.result.matchedGrid
    }
  }
}

function resetToDefaults() {
  resetPickedAddrMeta()
  sourceCrs.value = 'WGS-84'
  inputLon.value = 111.7492
  inputLat.value = 40.8426
  selectedCityKey.value = '150100'
  pasteCoordText.value = ''
  Object.assign(form, {
    capacityKw: 100.0,
    tilt: 35.0,
    azimuth: 180.0,
    lossesPct: DEFAULT_LOSSES_PCT,
    dcLossesPct: DEFAULT_DC_LOSSES_PCT,
    acLossesPct: DEFAULT_AC_LOSSES_PCT,
    dcAcRatio: 1.15,
    inverterAcKw: computeInverterAcKw(100.0, 1.15),
    mountingType: 'semi_integrated_rooftop',
    gammaPdcPct: -0.3,
    inverterStartupPct: DEFAULT_INVERTER_STARTUP_PCT,
    altitude: undefined
  })
  useSplitLosses.value = false
  lastAppliedMeta.value = null
  result.value = null
  savedMeta.exists = false
  savedMeta.updateTime = null
  syncMeta.syncedDatasetId = null
  syncMeta.syncedDatasetName = ''
  syncMeta.syncedReferenceCapKw = null
  syncMeta.syncedAt = ''
  if (monthlyChart) {
    monthlyChart.dispose()
    monthlyChart = null
  }
  if (dailyChart) {
    dailyChart.dispose()
    dailyChart = null
  }
}

async function loadSavedForProject(pid) {
  const targetPid = pid || projectStore.currentProjectId || 1
  const seq = ++loadSavedSeq
  estimateSeq++
  previewGridSeq++
  estimating.value = false
  resetToDefaults()
  try {
    const [savedRes] = await Promise.all([
      pvEstimateApi.getSaved(targetPid, { silentError: true }).catch(() => null),
      projectStore.fetchSharedContext(targetPid)
    ])
    if (seq !== loadSavedSeq || Number(targetPid) !== Number(projectStore.currentProjectId || 1)) return

    if (savedRes?.data?.exists && savedRes.data?.config) {
      applySavedSnapshot(savedRes.data)
      if (result.value) {
        await nextTick()
        if (seq !== loadSavedSeq || Number(targetPid) !== Number(projectStore.currentProjectId || 1)) return
        renderAllCharts()
      }
    } else {
      const curProj = projectStore.currentProject
      if (hasValidProjectCoords(curProj)) {
        sourceCrs.value = 'WGS-84'
        inputLon.value = Number(curProj.longitude)
        inputLat.value = Number(curProj.latitude)
        selectedCityKey.value = ''
        form.tilt = recommendedTiltByLat(Number(curProj.latitude))
      }
      if (rooftopSummary.value?.exists && Number(rooftopSummary.value.recommendedCapacityKw) > 0) {
        form.capacityKw = Number(Number(rooftopSummary.value.recommendedCapacityKw).toFixed(2))
        form.inverterAcKw = computeInverterAcKw(form.capacityKw, form.dcAcRatio)
      }
    }
  } finally {
    if (seq === loadSavedSeq && Number(targetPid) === Number(projectStore.currentProjectId || 1)) {
      refreshNearestGridPreview()
    }
  }
}

async function saveToProject(silent = false, explicitPid = null) {
  if (!canSaveEstimate.value) return false
  const pid = explicitPid || projectStore.currentProjectId || 1
  if (!silent) saving.value = true
  try {
    const res = await pvEstimateApi.save(
      {
        projectId: pid,
        config: buildCurrentSaveConfig(),
        result: result.value || null
      },
      silent ? { silentError: true } : {}
    )
    if (Number(pid) !== Number(projectStore.currentProjectId || 1)) {
      return true
    }
    const saved = res?.data?.saved
    if (saved) {
      savedMeta.exists = Boolean(saved.exists)
      savedMeta.updateTime = saved.updateTime || null
    } else {
      savedMeta.exists = true
    }
    await projectStore.fetchSharedContext(pid)
    if (!silent) {
      ElMessage.success('光伏发电量计算方案已保存并绑定至当前项目！')
    }
    return true
  } catch {
    return false
  } finally {
    if (!silent) saving.value = false
  }
}

function openSyncDialog() {
  if (!result.value?.hourlyAcKw?.length) {
    ElMessage.warning('请先执行光伏测算获得 8760 小时出力曲线')
    return
  }
  syncDialog.datasetName = buildDefaultSyncedDatasetName({
    matchedGrid: result.value?.matchedGrid || previewGrid.value,
    wgsLat: convertedWgs.value.lat,
    wgsLon: convertedWgs.value.lon,
    capacityKw: form.capacityKw
  })
  syncDialog.setAsDefault = true
  syncDialog.syncToPvStorage = true
  syncDialog.syncInstalledCap = true
  syncDialog.visible = true
}

async function submitSync(goAfterSync = false) {
  if (!syncDialog.datasetName || !syncDialog.datasetName.trim()) {
    ElMessage.warning('请输入同步后的光伏基准曲线名称')
    return
  }
  const pid = projectStore.currentProjectId || 1
  syncing.value = true
  try {
    const res = await pvEstimateApi.syncBaseline({
      projectId: pid,
      config: buildCurrentSaveConfig(),
      result: result.value,
      datasetName: syncDialog.datasetName.trim(),
      setAsDefault: syncDialog.setAsDefault,
      syncToPvStorage: syncDialog.syncToPvStorage,
      syncInstalledCap: syncDialog.syncToPvStorage ? syncDialog.syncInstalledCap : false
    })
    const syncedDs = res?.data?.syncedDataset
    if (syncedDs) {
      syncMeta.syncedDatasetId = syncedDs.datasetId
      syncMeta.syncedDatasetName = syncedDs.datasetName
      syncMeta.syncedReferenceCapKw = Number(syncedDs.referenceCapKw || form.capacityKw)
      syncMeta.syncedAt = res?.data?.saved?.config?.syncedAt || ''
    }
    if (res?.data?.saved) {
      savedMeta.exists = true
      savedMeta.updateTime = res.data.saved.updateTime || savedMeta.updateTime
    }
    syncDialog.visible = false
    await projectStore.fetchSharedContext(pid)
    ElMessage.success(
      res?.data?.pvStorageUpdated
        ? '已同步至项目光伏基准库并联动更新光储荷测算配置！'
        : '已保存并同步 8760h 光伏曲线至项目光伏基准库！'
    )
    if (goAfterSync) {
      router.push('/loadsim/pv-storage')
    }
  } finally {
    syncing.value = false
  }
}

async function runEstimate(bypassCache = false) {
  const { lat, lon } = convertedWgs.value
  if (!Number.isFinite(lat) || lat < -90 || lat > 90 || !Number.isFinite(lon) || lon < -180 || lon > 180) {
    ElMessage.warning('请输入合法的经纬度坐标')
    return
  }
  if (!form.capacityKw || form.capacityKw <= 0) {
    ElMessage.warning('装机容量必须大于 0 kWp')
    return
  }
  if (useSplitLosses.value) {
    if (!Number.isFinite(form.dcLossesPct) || form.dcLossesPct < 0 || form.dcLossesPct > 50) {
      ElMessage.warning('逆变器前直流损耗必须在 0% ~ 50% 之间')
      return
    }
    if (!Number.isFinite(form.acLossesPct) || form.acLossesPct < 0 || form.acLossesPct > 30) {
      ElMessage.warning('逆变器后交流损耗必须在 0% ~ 30% 之间')
      return
    }
  } else if (!Number.isFinite(form.lossesPct) || form.lossesPct < 0 || form.lossesPct >= 100) {
    ElMessage.warning('系统综合损耗必须在 0% ~ 99.9% 之间')
    return
  }
  if (!Number.isFinite(form.gammaPdcPct) || form.gammaPdcPct < -1.0 || form.gammaPdcPct > -0.05) {
    ElMessage.warning('组件功率温度系数必须在 -1.00% ~ -0.05%/°C 之间')
    return
  }
  if (!Number.isFinite(form.inverterStartupPct) || form.inverterStartupPct < 0 || form.inverterStartupPct > 5) {
    ElMessage.warning('逆变器启动阈值必须在 0% ~ 5% 之间')
    return
  }

  const reqPid = projectStore.currentProjectId || 1
  const seq = ++estimateSeq
  estimating.value = true
  try {
    const payload = buildPvEstimatePayload({
      lat,
      lon,
      form,
      useSplitLosses: useSplitLosses.value,
      bypassCache
    })
    if (reqPid) {
      payload.projectId = reqPid
    }

    const res = await pvEstimateApi.estimate(payload)
    if (seq !== estimateSeq || Number(reqPid) !== Number(projectStore.currentProjectId || 1)) {
      return
    }
    result.value = res.data
    lastAppliedMeta.value = {
      mountingType: payload.mountingType,
      useSplitLosses: useSplitLosses.value,
      lossesPct: payload.lossesPct,
      dcLossesPct: payload.dcLossesPct,
      acLossesPct: payload.acLossesPct,
      gammaPdcPct: form.gammaPdcPct,
      inverterAcKw: form.inverterAcKw,
      inverterStartupPct: form.inverterStartupPct
    }
    if (res.data?.matchedGrid) {
      previewGrid.value = res.data.matchedGrid
    }
    ElMessage.success(res.data?.cacheHit ? '测算完成（命中 Redis 24h 缓存）' : 'pvlib 物理仿真测算完成')
    await nextTick()
    if (seq !== estimateSeq || Number(reqPid) !== Number(projectStore.currentProjectId || 1)) {
      return
    }
    renderAllCharts()
    if (canSaveEstimate.value) {
      await saveToProject(true, reqPid)
    }
  } catch (err) {
    // 全局拦截器已提示错误
  } finally {
    if (seq === estimateSeq) {
      estimating.value = false
    }
  }
}

function renderMonthlyChart() {
  if (!monthlyChartRef.value || !result.value) return
  if (!monthlyChart) {
    monthlyChart = echarts.init(monthlyChartRef.value)
    monthlyChart.on('click', (params) => {
      const monthIdx = Number(params.dataIndex) + 1
      if (monthIdx >= 1 && monthIdx <= 12) {
        setSelectedMonthDay(monthIdx, 15)
        ElMessage.info(`已切换下方典型日曲线至 ${String(monthIdx).padStart(2, '0')}-15`)
      }
    })
  }

  const monthly = Array.isArray(result.value.monthlyAcKwh) ? result.value.monthlyAcKwh : []
  const annual = Number(result.value.annualAcKwh || 0)
  const monthLabels = Array.from({ length: 12 }, (_, i) => `${i + 1}月`)
  const daysPerMonth = [31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]

  monthlyChart.setOption({
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      formatter: (items) => {
        const item = items?.[0]
        if (!item) return ''
        const idx = item.dataIndex
        const val = Number(item.value || 0)
        const share = annual > 0 ? ((val / annual) * 100).toFixed(2) : '0.00'
        const dailyAvg = (val / daysPerMonth[idx]).toFixed(1)
        return `<strong>${item.name}</strong><br/>发电量：<b>${val.toLocaleString('zh-CN', { maximumFractionDigits: 1 })} kWh</b><br/>占全年比重：${share}%<br/>月均日发电：${dailyAvg} kWh/日`
      }
    },
    grid: { left: 62, right: 24, top: 34, bottom: 32 },
    xAxis: {
      type: 'category',
      data: monthLabels,
      axisLine: { lineStyle: { color: '#dcdfe6' } },
      axisLabel: { color: '#606266' }
    },
    yAxis: {
      type: 'value',
      name: '发电量 (kWh)',
      splitLine: { lineStyle: { type: 'dashed', color: '#ebeef5' } },
      axisLabel: { color: '#606266' }
    },
    series: [
      {
        name: '月度发电量',
        type: 'bar',
        barMaxWidth: 34,
        data: monthly,
        itemStyle: {
          borderRadius: [4, 4, 0, 0],
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: '#409EFF' },
            { offset: 1, color: '#a0cfff' }
          ])
        },
        label: {
          show: true,
          position: 'top',
          fontSize: 10,
          color: '#606266',
          formatter: (p) => Math.round(Number(p.value || 0)).toString()
        },
        markLine: {
          silent: true,
          symbol: ['none', 'none'],
          lineStyle: { type: 'dashed', color: '#E6A23C' },
          label: { formatter: '月均 {c} kWh', position: 'insideEndTop', color: '#b88230', fontSize: 11 },
          data: [{ type: 'average', name: '月均' }]
        }
      }
    ]
  }, true)
}

function renderDailyChart() {
  if (!dailyChartRef.value || !result.value) return
  if (!dailyChart) {
    dailyChart = echarts.init(dailyChartRef.value)
  }

  const slice = currentDaySlice.value
  const monthAvg = computeMonthlyAvgDay24Hours(result.value.hourlyAcKw || [], selectedMonthDay.value.month)
  const dateLabel = `${String(slice.month).padStart(2, '0')}-${String(slice.day).padStart(2, '0')}`

  const series = [
    {
      name: `${dateLabel} 逐时功率`,
      type: 'line',
      smooth: 0.25,
      symbol: 'circle',
      symbolSize: 5,
      data: slice.values,
      lineStyle: { width: 2.5, color: '#67C23A' },
      itemStyle: { color: '#67C23A' },
      areaStyle: {
        color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
          { offset: 0, color: 'rgba(103, 194, 58, 0.35)' },
          { offset: 1, color: 'rgba(103, 194, 58, 0.02)' }
        ])
      }
    }
  ]

  if (showMonthlyAvgOverlay.value) {
    series.push({
      name: `${slice.month}月平均日曲线`,
      type: 'line',
      smooth: 0.25,
      symbol: 'none',
      data: monthAvg,
      lineStyle: { width: 1.8, type: 'dashed', color: '#409EFF' },
      itemStyle: { color: '#409EFF' }
    })
  }

  dailyChart.setOption({
    tooltip: { trigger: 'axis' },
    legend: {
      top: 4,
      right: 12,
      textStyle: { fontSize: 11, color: '#606266' }
    },
    grid: { left: 56, right: 24, top: 34, bottom: 32 },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: slice.hours,
      axisLabel: { color: '#606266' }
    },
    yAxis: {
      type: 'value',
      name: '交流功率 (kW)',
      splitLine: { lineStyle: { type: 'dashed', color: '#ebeef5' } },
      axisLabel: { color: '#606266' }
    },
    series
  }, true)
}

function renderAllCharts() {
  renderMonthlyChart()
  renderDailyChart()
  bindChartResizeObserver()
}

function bindChartResizeObserver() {
  if (typeof ResizeObserver === 'undefined') return
  if (chartResizeObserver) {
    chartResizeObserver.disconnect()
  }
  chartResizeObserver = new ResizeObserver(() => {
    monthlyChart?.resize()
    dailyChart?.resize()
  })
  if (monthlyChartRef.value) chartResizeObserver.observe(monthlyChartRef.value)
  if (dailyChartRef.value) chartResizeObserver.observe(dailyChartRef.value)
}

function handleExportCsv() {
  if (!result.value?.hourlyAcKw) return
  const csvContent = buildHourly8760Csv(result.value.hourlyAcKw, {
    lat: convertedWgs.value.lat,
    lon: convertedWgs.value.lon,
    capacityKw: form.capacityKw
  })
  const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.setAttribute(
    'download',
    `pv_8760_${convertedWgs.value.lat.toFixed(2)}N_${convertedWgs.value.lon.toFixed(2)}E_${form.capacityKw}kWp.csv`
  )
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

function handleWindowResize() {
  monthlyChart?.resize()
  dailyChart?.resize()
}

watch(
  () => [convertedWgs.value.lat, convertedWgs.value.lon],
  () => {
    scheduleNearestGridPreview()
  }
)

watch([selectedDateStr, showMonthlyAvgOverlay], () => {
  if (result.value) {
    renderDailyChart()
  }
})

watch(
  () => projectStore.currentProjectId,
  (newPid, oldPid) => {
    if (newPid && newPid !== oldPid) {
      loadSavedForProject(newPid)
    }
  }
)

onMounted(() => {
  fetchReadyWeatherGrids()
  loadSavedForProject(projectStore.currentProjectId || 1)
  window.addEventListener('resize', handleWindowResize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleWindowResize)
  if (previewTimer) clearTimeout(previewTimer)
  if (chartResizeObserver) {
    chartResizeObserver.disconnect()
    chartResizeObserver = null
  }
  monthlyChart?.dispose()
  dailyChart?.dispose()
  monthlyChart = null
  dailyChart = null
})
</script>

<style scoped>
.pv-estimate-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.box-card {
  margin-bottom: 14px;
}

.toolbar-card :deep(.el-card__body) {
  padding: 14px 18px;
}

.toolbar-inner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.page-title {
  margin: 0 0 6px 0;
  font-size: 16px;
  color: #303133;
}

.badge-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.linkage-banner {
  margin-top: 12px;
  padding: 8px 12px;
  border-radius: 8px;
  background: var(--es-primary-soft);
  border: 1px solid var(--es-primary-soft-border);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: var(--es-primary-active);
}

.linkage-items {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.linkage-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.linkage-muted {
  color: #64748b;
}

.linkage-divider {
  color: #cbd5e1;
}

.linkage-nav {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.dialog-hint {
  margin-left: 10px;
  font-size: 12px;
  color: #64748b;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}

.wgs-preview-box {
  margin-bottom: 12px;
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--es-primary-soft);
  border: 1px solid var(--es-primary-soft-border);
}

.wgs-preview-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  margin-bottom: 4px;
}

.wgs-label {
  font-size: 12px;
  color: var(--es-text-secondary);
}

.wgs-coords {
  font-family: Consolas, monospace;
  font-weight: 700;
  font-size: 13px;
  color: var(--es-primary-active);
}

.wgs-preview-sub {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  font-size: 12px;
  color: #606266;
}

.grid-preview-strip {
  margin-top: 10px;
  padding: 8px 12px;
  border-radius: 6px;
  background: #f5f7fa;
  font-size: 12px;
  color: #303133;
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 6px;
}

.grid-preview-meta {
  color: #606266;
}

.quick-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.form-tip {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.4;
  color: #909399;
}

.loss-mode-row {
  margin-top: 6px;
}

.split-loss-panel {
  width: 100%;
  margin-top: 8px;
  padding: 10px 12px;
  border-radius: 6px;
  background: #f5f7fa;
  border: 1px solid #ebeef5;
}

.split-loss-label {
  font-size: 12px;
  line-height: 1.4;
  color: #606266;
  margin-bottom: 4px;
}

.split-loss-footer {
  margin-top: 8px;
  padding-top: 6px;
  border-top: 1px dashed #dcdfe6;
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: #606266;
}

.empty-result-card {
  min-height: 520px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.kpi-row {
  margin-bottom: 14px;
}

.kpi-card {
  border-top: 3px solid var(--es-primary);
}

.kpi-blue {
  border-top-color: var(--es-primary);
}

.kpi-green {
  border-top-color: var(--es-success);
}

.kpi-orange {
  border-top-color: var(--es-warning);
}

.kpi-purple {
  border-top-color: #0891b2;
}

.kpi-label {
  font-size: 12px;
  color: #606266;
  margin-bottom: 6px;
}

.kpi-value {
  font-size: 20px;
  font-weight: 700;
  color: #303133;
  line-height: 1.25;
}

.kpi-unit {
  font-size: 12px;
  font-weight: 500;
  color: #909399;
}

.kpi-sub {
  margin-top: 6px;
  font-size: 12px;
  color: #909399;
}

.trace-card :deep(.el-card__body) {
  padding: 10px 14px;
}

.trace-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 13px;
}

.trace-item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.trace-key {
  color: #606266;
}

.trace-muted {
  color: #909399;
  font-size: 12px;
}

.chart-box {
  width: 100%;
  height: 300px;
}

.daily-header {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.daily-title-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-weight: 600;
}

.daily-kpis {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.daily-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.form-tip-indented {
  margin: -10px 0 12px 116px;
}

@media (max-width: 640px) {
  .form-tip-indented {
    margin: -4px 0 10px 0;
  }
}

.proj-loc-sync-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding: 6px 10px;
  margin-bottom: 10px;
  border-radius: 6px;
  background: #f0f9ff;
  border: 1px solid #bae6fd;
  font-size: 12px;
  color: #0f172a;
}

.proj-loc-info {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.proj-loc-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
</style>
