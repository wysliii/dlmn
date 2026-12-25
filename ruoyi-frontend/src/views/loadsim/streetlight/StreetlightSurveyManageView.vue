<template>
  <div class="sl-manage-page">
    <!-- 顶部横幅与操作区 -->
    <el-card shadow="never" class="box-card">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon"><el-icon :size="20"><MapLocation /></el-icon></div>
          <div>
            <h3 class="es-banner-title">
              路灯普查与地图纠偏台账
              <el-tag v-if="overview.isGroupNode" type="warning" size="small" effect="plain" style="margin-left: 6px">
                区域分组汇总（只读）
              </el-tag>
              <el-tag v-else type="primary" size="small" effect="plain" style="margin-left: 6px">
                单项目工作台
              </el-tag>
            </h3>
            <p class="es-banner-desc">
              全量配电箱 + 路段模板 + 逐杆/抽样普查建档；支持微信扫码多片区外包采集、地图拖点纠偏、批量归属修正、审核转正及多格式导出。
            </p>
          </div>
        </div>
        <div class="toolbar-wrap">
          <el-tree-select
            v-model="selectedNodeId"
            :data="projectStore.projectTree"
            node-key="projectId"
            :props="{ label: 'projectName', children: 'children', value: 'projectId' }"
            check-strictly
            default-expand-all
            filterable
            placeholder="选择项目或父级分组"
            size="small"
            style="width: 230px"
            @change="handleNodeSelectChange"
          />
          <el-button
            v-if="!overview.isGroupNode && authStore.hasPermi('loadsim:streetlight:share')"
            type="primary"
            size="small"
            @click="shareDialogVisible = true"
          >
            <el-icon><Share /></el-icon> 微信扫码发码(二维码)
          </el-button>
          <el-button
            v-if="!overview.isGroupNode && authStore.hasPermi('loadsim:streetlight:edit')"
            type="success"
            plain
            size="small"
            @click="openMobileCollector"
          >
            <el-icon><Iphone /></el-icon> 手机现场模式
          </el-button>
          <el-dropdown v-if="authStore.hasPermi('loadsim:streetlight:export')" trigger="click" @command="handleExportCommand">
            <el-button size="small" type="warning" plain>
              <el-icon><Download /></el-icon> 标准化导出 <el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="excel">导出 5-Sheet 普查 Excel 台账</el-dropdown-item>
                <el-dropdown-item command="geojson">导出 WGS-84 GeoJSON 地理文件</el-dropdown-item>
                <el-dropdown-item command="kml">导出 WGS-84 KML（奥维互动地图）</el-dropdown-item>
                <el-dropdown-item divided command="zip_instant">即时打包当前筛选照片 ZIP（≤300张）</el-dropdown-item>
                <el-dropdown-item command="zip_async">发起后台全量照片 ZIP 异步打包</el-dropdown-item>
                <el-dropdown-item command="zip_tasks">查看历史异步打包任务</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-button
            v-if="authStore.canNavigate('/streetlight/dashboard', 'loadsim:streetlight:view')"
            size="small"
            plain
            @click="$router.push('/streetlight/dashboard')"
          >
            <el-icon><DataBoard /></el-icon> 功率与故障看板
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 高德交互纠偏大屏（可收起，支持 Supercluster 4000+ 点流畅聚合与拖点纠偏） -->
    <el-card shadow="never" :class="['box-card', { 'is-map-collapsed': !mapExpanded }]">
      <template #header>
        <div class="card-hd">
          <div style="display: flex; align-items: center; gap: 10px">
            <span class="es-sec-title"><el-icon><Compass /></el-icon>路灯普查 GIS 复核与拖点纠偏大屏</span>
            <el-tag size="small" type="info">配电箱 {{ overview.cabinets.length }} 台</el-tag>
            <el-tag size="small" type="warning">灯杆记录 {{ overview.poles.length }} 条</el-tag>
          </div>
          <div style="display: flex; align-items: center; gap: 10px">
            <el-switch
              v-if="!overview.isGroupNode && authStore.hasPermi('loadsim:streetlight:edit')"
              v-model="dragFixMode"
              active-text="拖点纠偏"
              inactive-text="查看"
              @change="() => renderPcMapMarkers(false)"
            />
            <el-button size="small" class="map-collapse-btn" @click="toggleMapExpanded">
              <span>{{ mapExpanded ? '收起地图' : '展开地图' }}</span>
              <el-icon style="margin-left: 4px"><ArrowUp v-if="mapExpanded" /><ArrowDown v-else /></el-icon>
            </el-button>
          </div>
        </div>
      </template>

      <div v-show="mapExpanded" class="pc-map-wrap">
        <div ref="pcMapRef" class="pc-map-canvas" v-show="pcMapReady"></div>
        <AmapLocateButton
          v-if="pcMapReady"
          class="pc-map-locate-btn"
          theme="light"
          size="md"
          :loading="pcLocating"
          :located="pcLocated"
          title="查看当前位置"
          @click="handleLocatePcMap"
        />
        <div v-if="!pcMapReady" class="pc-map-empty">
          <el-empty :description="pcMapMessage || '请先在「运维管理 - 地图管理」中配置高德地图 Key，即可启用大屏交互纠偏（不影响下方表格与导出）'" />
        </div>
        <div v-if="pcMapReady" class="pc-map-legend">
          <span><i class="lg-sq blue"></i>配电箱</span>
          <span><i class="lg-dot yellow"></i>正常/未测杆</span>
          <span><i class="lg-dot red"></i>故障/隐患杆</span>
          <span><i class="lg-dot orange"></i>待纠偏盲采点</span>
          <span v-if="dragFixMode" style="color: #dc2626; font-weight: 700">提示：放大至单点后可直接拖拽图标保存新 WGS-84 坐标</span>
        </div>
      </div>
    </el-card>

    <!-- 多维筛选栏 + 三表 Tabs -->
    <el-card v-loading="loading" shadow="never" class="box-card">
      <div class="filter-bar">
        <el-select v-model="filters.district" clearable placeholder="按片区筛选" size="small" style="width: 140px" @change="loadOverview">
          <el-option v-for="d in overview.districts" :key="d" :label="d" :value="d" />
        </el-select>
        <el-input v-model="filters.roadName" clearable placeholder="道路名包含" size="small" style="width: 160px" @keyup.enter="loadOverview" @clear="loadOverview" />
        <el-select v-model="filters.auditStatus" clearable placeholder="审核状态" size="small" style="width: 120px" @change="loadOverview">
          <el-option v-for="o in AUDIT_STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-input v-model="filters.keyword" clearable placeholder="编号/杆号/电表户号/调研员" size="small" style="width: 200px" @keyup.enter="loadOverview" @clear="loadOverview" />
        <el-checkbox v-model="filters.onlyNeedFix" @change="loadOverview">仅看待纠偏</el-checkbox>
        <el-checkbox v-model="filters.onlyFault" @change="loadOverview">仅看故障/隐患</el-checkbox>
        <el-button type="primary" size="small" @click="loadOverview"><el-icon><Search /></el-icon> 查询</el-button>
        <el-button size="small" @click="resetFilters">重置</el-button>
      </div>

      <el-tabs v-model="activeTab" style="margin-top: 10px">
        <!-- Tab 1: 灯杆点位明细 -->
        <el-tab-pane :label="`灯杆与灯具 (${overview.poles.length})`" name="poles">
          <div v-if="!overview.isGroupNode" class="batch-bar">
            <el-button v-if="authStore.hasPermi('loadsim:streetlight:edit')" type="primary" size="small" @click="openPoleEditor(null)">
              <el-icon><Plus /></el-icon> 新增灯杆
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:streetlight:edit')"
              size="small"
              :disabled="selectedPoleIds.length === 0"
              @click="batchFixVisible = true"
            >
              批量修改归属 ({{ selectedPoleIds.length }})
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:streetlight:audit')"
              type="success"
              size="small"
              :disabled="selectedPoleIds.length === 0"
              @click="handleBatchAudit('POLE', selectedPoleIds, 'APPROVED', false)"
            >
              批量审核通过
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:streetlight:audit')"
              type="warning"
              size="small"
              :disabled="selectedPoleIds.length === 0"
              @click="handleBatchAudit('POLE', selectedPoleIds, 'APPROVED', true)"
            >
              审核并转正资产(ACTIVE)
            </el-button>
          </div>

          <el-table
            :data="overview.poles"
            border
            stripe
            size="small"
            max-height="460"
            @selection-change="(rows) => (selectedPoleIds = rows.map((r) => r.poleId))"
          >
            <el-table-column
              v-if="!overview.isGroupNode && authStore.hasPermi(['loadsim:streetlight:edit', 'loadsim:streetlight:audit'])"
              type="selection"
              width="42"
            />
            <el-table-column prop="district" label="片区" width="95" />
            <el-table-column prop="roadName" label="道路名称" min-width="140" />
            <el-table-column prop="poleNo" label="杆号" width="95" />
            <el-table-column prop="cabinetTempCode" label="所属配电箱" width="105">
              <template #default="{ row }">
                <el-tag v-if="row.cabinetTempCode" size="small" effect="plain">{{ row.cabinetTempCode }}</el-tag>
                <span v-else style="color: #94a3b8">未绑定</span>
              </template>
            </el-table-column>
            <el-table-column label="口径/杆数" width="105" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.pointRole === 'SINGLE' ? 'primary' : 'warning'">
                  {{ formatPointRole(row) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="光源与主副功率" min-width="155">
              <template #default="{ row }">
                <strong>{{ optionLabel(LAMP_TYPE_OPTIONS, row.lampType) }}</strong>
                <span> · {{ row.mainHeadCount }}×{{ row.mainPowerW }}W</span>
                <span v-if="row.subHeadCount > 0"> + 副{{ row.subHeadCount }}×{{ row.subPowerW }}W</span>
              </template>
            </el-table-column>
            <el-table-column prop="poleHeightBand" label="杆高" width="70" align="center" />
            <el-table-column label="亮灯状态" width="95" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="statusTagType(LAMP_STATUS_OPTIONS, row.lampStatus)">
                  {{ optionLabel(LAMP_STATUS_OPTIONS, row.lampStatus) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="供电/接口" width="135">
              <template #default="{ row }">
                {{ optionLabel(POWER_MODE_OPTIONS, row.powerMode) }} / {{ optionLabel(SOCKET_TYPE_OPTIONS, row.socketType) }}
              </template>
            </el-table-column>
            <el-table-column label="审核/阶段" width="115" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="statusTagType(AUDIT_STATUS_OPTIONS, row.auditStatus)">
                  {{ optionLabel(AUDIT_STATUS_OPTIONS, row.auditStatus) }}
                </el-tag>
                <el-tag v-if="row.lifecycleStage === 'ACTIVE'" size="small" type="success" effect="dark" style="margin-left: 3px">在运</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="照片" width="75" align="center">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="openPhotoDrawer('POLE', row.clientUuid, `${row.roadName} ${row.poleNo}`, row.projectId)">
                  {{ row.photoCount || 0 }} 张
                </el-button>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="150" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="locateOnMap(row.longitude, row.latitude)">定位</el-button>
                <el-button
                  v-if="!overview.isGroupNode && authStore.hasPermi('loadsim:streetlight:edit')"
                  link
                  type="primary"
                  size="small"
                  @click="openPoleEditor(row)"
                >
                  编辑
                </el-button>
                <el-button
                  v-if="!overview.isGroupNode && authStore.hasPermi('loadsim:streetlight:remove')"
                  link
                  type="danger"
                  size="small"
                  @click="handleDelete('POLE', row.poleId)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- Tab 2: 配电控制柜明细 -->
        <el-tab-pane :label="`配电控制柜 (${overview.cabinets.length})`" name="cabinets">
          <div v-if="!overview.isGroupNode" class="batch-bar">
            <el-button v-if="authStore.hasPermi('loadsim:streetlight:edit')" type="primary" size="small" @click="openCabinetEditor(null)">
              <el-icon><Plus /></el-icon> 新增配电箱
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:streetlight:audit')"
              type="success"
              size="small"
              :disabled="selectedCabinetIds.length === 0"
              @click="handleBatchAudit('CABINET', selectedCabinetIds, 'APPROVED', true)"
            >
              批量审核并转正 ({{ selectedCabinetIds.length }})
            </el-button>
          </div>

          <el-table
            :data="overview.cabinets"
            border
            stripe
            size="small"
            max-height="460"
            @selection-change="(rows) => (selectedCabinetIds = rows.map((r) => r.cabinetId))"
          >
            <el-table-column
              v-if="!overview.isGroupNode && authStore.hasPermi(['loadsim:streetlight:edit', 'loadsim:streetlight:audit'])"
              type="selection"
              width="42"
            />
            <el-table-column prop="tempCode" label="箱号" width="100" />
            <el-table-column prop="district" label="片区" width="95" />
            <el-table-column prop="roadName" label="所在道路/路口" min-width="150" />
            <el-table-column prop="meterAccountNo" label="电表户号" width="120" />
            <el-table-column label="电气基础" width="150">
              <template #default="{ row }">
                {{ optionLabel(PHASE_TYPE_OPTIONS, row.phaseType) }} · {{ row.loopCount ?? '-' }}路 · {{ row.mainBreakerAmp ? `${row.mainBreakerAmp}A` : '-' }}
              </template>
            </el-table-column>
            <el-table-column label="空间/信号/混接" width="170">
              <template #default="{ row }">
                {{ optionLabel(SPACE_STATUS_OPTIONS, row.spaceStatus) }} · {{ formatSignalLevel(row.signalLevel) }}
                <el-tag v-if="row.hasMixedLoad === 1" size="small" type="danger" style="margin-left: 3px">混接</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="估带/实绑灯头" width="115" align="center">
              <template #default="{ row }">{{ row.estLampCount ?? '-' }} / {{ row.linkedHeadCount || 0 }}</template>
            </el-table-column>
            <el-table-column label="审核" width="95" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="statusTagType(AUDIT_STATUS_OPTIONS, row.auditStatus)">
                  {{ optionLabel(AUDIT_STATUS_OPTIONS, row.auditStatus) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="照片" width="75" align="center">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="openPhotoDrawer('CABINET', row.clientUuid, `${row.tempCode} ${row.roadName}`, row.projectId)">
                  {{ row.photoCount || 0 }} 张
                </el-button>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="150" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="locateOnMap(row.longitude, row.latitude)">定位</el-button>
                <el-button
                  v-if="!overview.isGroupNode && authStore.hasPermi('loadsim:streetlight:edit')"
                  link
                  type="primary"
                  size="small"
                  @click="openCabinetEditor(row)"
                >
                  编辑
                </el-button>
                <el-button
                  v-if="!overview.isGroupNode && authStore.hasPermi('loadsim:streetlight:remove')"
                  link
                  type="danger"
                  size="small"
                  @click="handleDelete('CABINET', row.cabinetId)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- Tab 3: 路段模板明细 -->
        <el-tab-pane :label="`路段模板 (${overview.roads.length})`" name="roads">
          <el-table :data="overview.roads" border stripe size="small" max-height="460">
            <el-table-column prop="roadCode" label="路段编码" width="100" />
            <el-table-column prop="district" label="片区" width="100" />
            <el-table-column prop="roadName" label="道路名称" min-width="160" />
            <el-table-column prop="defaultCabinetCode" label="默认配电箱" width="105" />
            <el-table-column label="预估/实采杆数" width="115" align="center">
              <template #default="{ row }">{{ row.estPoleCount ?? '-' }} / {{ row.surveyedPoleCount || 0 }}</template>
            </el-table-column>
            <el-table-column label="典型灯具与口径" width="160">
              <template #default="{ row }">
                {{ optionLabel(FIXTURE_STYLE_OPTIONS, row.typicalFixtureStyle) }}
                <span v-if="row.armDiameterMm"> (Φ{{ row.armDiameterMm }})</span>
              </template>
            </el-table-column>
            <el-table-column label="高空车通行条件" min-width="150">
              <template #default="{ row }">{{ optionLabel(LIFT_TRUCK_OPTIONS, row.liftTruckAccess) }}</template>
            </el-table-column>
            <el-table-column label="拟改造策略" width="140">
              <template #default="{ row }">{{ optionLabel(PLANNED_STRATEGY_OPTIONS, row.plannedStrategy) }}</template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 微信扫码多片区二维码弹窗 -->
    <StreetlightShareDialog
      v-model="shareDialogVisible"
      :project-id="overview.projectId"
      :project-name="overview.projectName"
    />

    <!-- 批量纠偏灯杆归属弹窗 -->
    <el-dialog v-model="batchFixVisible" title="批量修改选中灯杆的道路与配电箱归属" width="480px" append-to-body>
      <el-form label-width="105px" size="default">
        <el-form-item label="统一片区">
          <el-input v-model="batchFixForm.district" placeholder="留空表示不修改" />
        </el-form-item>
        <el-form-item label="统一道路名">
          <el-input v-model="batchFixForm.roadName" placeholder="留空表示不修改" />
        </el-form-item>
        <el-form-item label="关联配电箱">
          <el-select v-model="batchFixForm.cabinetUuid" clearable filterable placeholder="选择要绑定的配电箱" style="width: 100%">
            <el-option v-for="c in overview.cabinets" :key="c.clientUuid" :label="`${c.tempCode} (${c.roadName})`" :value="c.clientUuid" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="batchFixVisible = false">取消</el-button>
        <el-button type="primary" @click="submitBatchFix">确认批量修正</el-button>
      </template>
    </el-dialog>

    <!-- 灯杆快捷新增/编辑弹窗 -->
    <el-dialog v-model="poleEditVisible" :title="poleEditForm.poleId ? '编辑灯杆点位' : '新增灯杆点位'" width="680px" append-to-body>
      <el-form label-width="105px" size="small">
        <el-row :gutter="10">
          <el-col :xs="24" :sm="12"><el-form-item label="片区"><el-input v-model="poleEditForm.district" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="道路名称" required><el-input v-model="poleEditForm.roadName" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="杆号"><el-input v-model="poleEditForm.poleNo" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="所属配电箱">
              <el-select v-model="poleEditForm.cabinetUuid" clearable filterable style="width: 100%">
                <el-option v-for="c in overview.cabinets" :key="c.clientUuid" :label="`${c.tempCode} (${c.roadName})`" :value="c.clientUuid" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="光源类型">
              <el-select v-model="poleEditForm.lampType" style="width: 100%">
                <el-option v-for="o in LAMP_TYPE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="杆高分段">
              <el-select v-model="poleEditForm.poleHeightBand" style="width: 100%">
                <el-option v-for="o in HEIGHT_BAND_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="主灯头数"><el-input-number v-model="poleEditForm.mainHeadCount" :min="0" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="主灯功率(W)"><el-input-number v-model="poleEditForm.mainPowerW" :min="0" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="副灯头数"><el-input-number v-model="poleEditForm.subHeadCount" :min="0" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="副灯功率(W)"><el-input-number v-model="poleEditForm.subPowerW" :min="0" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="亮灯状态">
              <el-select v-model="poleEditForm.lampStatus" style="width: 100%">
                <el-option v-for="o in LAMP_STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="供电模式">
              <el-select v-model="poleEditForm.powerMode" style="width: 100%">
                <el-option v-for="o in POWER_MODE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="WGS-84 经度"><el-input-number v-model="poleEditForm.longitude" :precision="6" :step="0.0001" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="WGS-84 纬度"><el-input-number v-model="poleEditForm.latitude" :precision="6" :step="0.0001" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="二期单灯UID"><el-input v-model="poleEditForm.iotDeviceUid" placeholder="预留二期绑定单灯控制器IMEI" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="备注"><el-input v-model="poleEditForm.remark" /></el-form-item></el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="poleEditVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingPole" @click="submitPoleEditor">保存</el-button>
      </template>
    </el-dialog>

    <!-- 配电箱快捷新增/编辑弹窗 -->
    <el-dialog v-model="cabEditVisible" :title="cabEditForm.cabinetId ? '编辑配电控制柜' : '新增配电控制柜'" width="680px" append-to-body>
      <el-form label-width="105px" size="small">
        <el-row :gutter="10">
          <el-col :xs="24" :sm="12"><el-form-item label="箱号"><el-input v-model="cabEditForm.tempCode" placeholder="留空自动 CAB-001" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="片区"><el-input v-model="cabEditForm.district" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="道路/路口" required><el-input v-model="cabEditForm.roadName" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="电表户号"><el-input v-model="cabEditForm.meterAccountNo" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="总空开(A)"><el-input-number v-model="cabEditForm.mainBreakerAmp" :min="0" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="回路数"><el-input-number v-model="cabEditForm.loopCount" :min="0" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="预估灯头"><el-input-number v-model="cabEditForm.estLampCount" :min="0" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="WGS-84 经度"><el-input-number v-model="cabEditForm.longitude" :precision="6" :step="0.0001" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="WGS-84 纬度"><el-input-number v-model="cabEditForm.latitude" :precision="6" :step="0.0001" controls-position="right" style="width: 100%" /></el-form-item></el-col>
          <el-col :xs="24" :sm="12"><el-form-item label="二期集中器UID"><el-input v-model="cabEditForm.iotDeviceUid" placeholder="预留二期绑定网关ID" /></el-form-item></el-col>
          <el-col :span="24"><el-form-item label="备注"><el-input v-model="cabEditForm.remark" /></el-form-item></el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="cabEditVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingCab" @click="submitCabEditor">保存</el-button>
      </template>
    </el-dialog>

    <!-- 现场照片安全查看抽屉 -->
    <el-drawer v-model="photoDrawerVisible" :title="`现场照片留底 · ${photoDrawerTitle}`" size="460px" append-to-body>
      <div v-loading="photoLoading" class="photo-drawer-body">
        <el-empty v-if="!photoLoading && photoList.length === 0" description="暂无现场照片" />
        <div v-for="ph in photoList" :key="ph.fileId" class="photo-preview-card">
          <img v-if="ph.blobUrl" :src="ph.blobUrl" class="photo-preview-img" alt="现场照片" />
          <div class="photo-meta-row">
            <div>
              <el-tag size="small">{{ optionLabel(ALL_PHOTO_TAGS, ph.photoTag) }}</el-tag>
              <span style="margin-left: 6px; font-size: 12px; color: #64748b">{{ ph.createTime }} · {{ ph.surveyorName || ph.uploadBy }}</span>
            </div>
            <el-button v-if="authStore.hasPermi('loadsim:streetlight:remove')" link type="danger" size="small" @click="deleteSinglePhoto(ph)">
              删除
            </el-button>
          </div>
        </div>
      </div>
    </el-drawer>

    <!-- 后台异步照片包任务抽屉 -->
    <el-drawer v-model="exportTaskDrawerVisible" title="全量照片包异步打包任务（自动保留 24 小时）" size="520px" append-to-body>
      <div style="display: flex; justify-content: space-between; margin-bottom: 12px">
        <el-button type="primary" size="small" @click="triggerAsyncPhotoZip">发起新的全量照片打包任务</el-button>
        <el-button size="small" @click="loadExportTasks"><el-icon><Refresh /></el-icon> 刷新进度</el-button>
      </div>
      <el-table :data="exportTasks" border size="small">
        <el-table-column prop="taskId" label="任务#" width="70" />
        <el-table-column label="状态" width="95">
          <template #default="{ row }">
            <el-tooltip :disabled="row.taskStatus !== 'FAILED' || !row.errorMsg" :content="row.errorMsg || ''" placement="top">
              <el-tag size="small" :type="row.taskStatus === 'DONE' ? 'success' : row.taskStatus === 'FAILED' ? 'danger' : 'warning'">
                {{ formatTaskStatus(row.taskStatus) }}
              </el-tag>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="进度" width="110">
          <template #default="{ row }"><el-progress :percentage="row.progressPct || 0" :stroke-width="10" /></template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" min-width="135" />
        <el-table-column label="操作" width="75">
          <template #default="{ row }">
            <el-button v-if="row.taskStatus === 'DONE'" link type="primary" size="small" @click="streetlightApi.downloadExportTask(row.taskId)">
              下载
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, nextTick, onMounted, onUnmounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import Supercluster from 'supercluster'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { mapConfigApi } from '@/api/loadsim'
import { streetlightApi } from '@/api/streetlight'
import AmapLocateButton from '@/components/map/AmapLocateButton.vue'
import { DEFAULT_AMAP_PLUGINS, ensureAmapPlugins, loadAmapSdk } from '@/utils/amapLoader'
import { gcj02ToWgs84Exact, wgs84ToGcj02 } from '@/utils/coordTransform'
import { locateCurrentPosition } from '@/utils/mapGeolocation'
import { createAmapUserLocationOverlay } from '@/utils/amapLocationOverlay'
import StreetlightShareDialog from './StreetlightShareDialog.vue'
import {
  LAMP_TYPE_OPTIONS,
  FIXTURE_STYLE_OPTIONS,
  HEIGHT_BAND_OPTIONS,
  LAMP_STATUS_OPTIONS,
  POWER_MODE_OPTIONS,
  SOCKET_TYPE_OPTIONS,
  PHASE_TYPE_OPTIONS,
  SPACE_STATUS_OPTIONS,
  LIFT_TRUCK_OPTIONS,
  PLANNED_STRATEGY_OPTIONS,
  AUDIT_STATUS_OPTIONS,
  CABINET_PHOTO_TAGS,
  POLE_PHOTO_TAGS,
  optionLabel,
  parseJsonListSafe
} from '@/utils/streetlightFieldUtils'

const ALL_PHOTO_TAGS = [...CABINET_PHOTO_TAGS, ...POLE_PHOTO_TAGS]

const projectStore = useProjectStore()
const authStore = useAuthStore()

const selectedNodeId = ref(projectStore.currentProjectId || null)
const loading = ref(false)
const activeTab = ref('poles')
const mapExpanded = ref(true)
const dragFixMode = ref(false)

const overview = reactive({
  projectId: null,
  projectName: '',
  longitude: 116.397128,
  latitude: 39.916527,
  isGroupNode: false,
  districts: [],
  cabinets: [],
  roads: [],
  poles: []
})

const filters = reactive({
  district: '',
  roadName: '',
  auditStatus: '',
  keyword: '',
  onlyNeedFix: false,
  onlyFault: false
})

const selectedPoleIds = ref([])
const selectedCabinetIds = ref([])

const shareDialogVisible = ref(false)
const batchFixVisible = ref(false)
const batchFixForm = reactive({ district: '', roadName: '', cabinetUuid: '' })

const poleEditVisible = ref(false)
const savingPole = ref(false)
const poleEditForm = reactive({})
const cabEditVisible = ref(false)
const savingCab = ref(false)
const cabEditForm = reactive({})

const photoDrawerVisible = ref(false)
const photoDrawerTitle = ref('')
const photoLoading = ref(false)
const photoList = ref([])
let activePhotoTarget = { projectId: null, targetType: '', targetUuid: '' }

const exportTaskDrawerVisible = ref(false)
const exportTasks = ref([])

// 高德 PC 地图实例
const pcMapRef = ref(null)
const pcMapReady = ref(false)
const pcMapMessage = ref('')
const pcLocating = ref(false)
const pcLocated = ref(false)
let pcMap = null
let pcMarkers = []
let pcUserLocOverlay = null
let pcAmapKey = ''
let pcAmapSecurityCode = ''

const statusTagType = (opts, val) => opts.find((o) => o.value === val)?.type || 'info'

const formatPointRole = (row) => {
  if (!row) return '-'
  if (row.pointRole === 'SINGLE') return '逐杆 1'
  if (row.pointRole === 'TYPICAL') return `典型×${row.repPoleCount ?? 1}`
  if (row.pointRole === 'BOUNDARY') return '边界打卡'
  if (row.pointRole === 'SPECIAL_FAULT') return '故障补记'
  return row.pointRole || '-'
}

const formatSignalLevel = (lvl) => {
  if (lvl === 1) return '信号差'
  if (lvl === 2) return '信号中'
  if (lvl === 3) return '信号好'
  return '信号-'
}

const formatTaskStatus = (status) => {
  if (status === 'DONE') return '已完成'
  if (status === 'RUNNING') return '打包中'
  if (status === 'FAILED') return '失败'
  if (status === 'PENDING') return '排队中'
  return status || '-'
}

const handleNodeSelectChange = (nodeId) => {
  if (nodeId) {
    const node = projectStore.projects.find((p) => p.projectId === Number(nodeId))
    if (node && node.nodeType !== 'GROUP') {
      projectStore.setCurrentProjectId(node.projectId)
    }
  }
  loadOverview()
}

const toggleMapExpanded = () => {
  mapExpanded.value = !mapExpanded.value
  if (mapExpanded.value && pcMap) {
    nextTick(() => pcMap?.resize())
  }
}

const loadOverview = async () => {
  loading.value = true
  try {
    const res = await streetlightApi.getOverview({
      projectId: selectedNodeId.value || undefined,
      district: filters.district || undefined,
      roadName: filters.roadName || undefined,
      auditStatus: filters.auditStatus || undefined,
      keyword: filters.keyword || undefined,
      onlyNeedFix: filters.onlyNeedFix || undefined,
      onlyFault: filters.onlyFault || undefined
    })
    const d = res?.data || {}
    overview.projectId = d.projectId
    overview.projectName = d.projectName || ''
    if (d.longitude) overview.longitude = Number(d.longitude)
    if (d.latitude) overview.latitude = Number(d.latitude)
    overview.isGroupNode = Boolean(d.isGroupNode)
    overview.districts = d.districts || []
    overview.cabinets = d.cabinets || []
    overview.roads = d.roads || []
    overview.poles = d.poles || []
    if (!selectedNodeId.value && d.projectId) {
      selectedNodeId.value = d.projectId
    }
    renderPcMapMarkers(true)
  } finally {
    loading.value = false
  }
}

const resetFilters = () => {
  filters.district = ''
  filters.roadName = ''
  filters.auditStatus = ''
  filters.keyword = ''
  filters.onlyNeedFix = false
  filters.onlyFault = false
  loadOverview()
}

const initPcMap = async () => {
  try {
    const res = await mapConfigApi.getRuntimeConfig()
    const cfg = res?.data || {}
    if (!cfg.configured || !cfg.amapKey) {
      pcMapReady.value = false
      pcMapMessage.value = '尚未配置高德地图 Key，请前往「运维管理 - 地图管理」开启后即可在地图大屏复核与拖点纠偏。'
      return
    }
    pcAmapKey = cfg.amapKey
    pcAmapSecurityCode = cfg.amapSecurityCode || ''
    const AMap = await loadAmapSdk(pcAmapKey, pcAmapSecurityCode)
    await ensureAmapPlugins(AMap, DEFAULT_AMAP_PLUGINS)
    pcMapReady.value = true
    await nextTick()
    if (!pcMapRef.value) {
      pcMapReady.value = false
      return
    }
    const [gLng, gLat] = wgs84ToGcj02(overview.longitude || 116.397128, overview.latitude || 39.916527)
    pcMap = new AMap.Map(pcMapRef.value, { zoom: 14, center: [gLng, gLat], viewMode: '2D', resizeEnable: true })
    try {
      if (AMap.ToolBar) {
        pcMap.addControl(new AMap.ToolBar({ position: { right: '12px', bottom: '36px' } }))
      }
      if (AMap.Scale) {
        pcMap.addControl(new AMap.Scale({ position: { left: '12px', bottom: '12px' } }))
      }
    } catch {
      // 忽略控件加载异常
    }
    pcUserLocOverlay = createAmapUserLocationOverlay(AMap, pcMap)
    pcMap.on('moveend', () => renderPcMapMarkers(false))
    pcMap.on('zoomend', () => renderPcMapMarkers(false))
    renderPcMapMarkers(true)
  } catch (e) {
    pcMapReady.value = false
    pcMapMessage.value = e?.message || '地图引擎加载失败'
  }
}

const renderPcMapMarkers = (fitCenter = false) => {
  if (!pcMap || !window.AMap) return
  if (pcMarkers.length > 0) {
    pcMap.remove(pcMarkers)
    pcMarkers = []
  }
  const AMap = window.AMap
  const zoom = Math.round(pcMap.getZoom() || 14)

  if (fitCenter) {
    const first = overview.cabinets[0] || overview.poles[0]
    if (first && first.longitude && first.latitude) {
      const [gLng, gLat] = wgs84ToGcj02(first.longitude, first.latitude)
      pcMap.setCenter([gLng, gLat])
    }
  }

  for (const c of overview.cabinets) {
    if (!c.longitude || !c.latitude) continue
    const [gLng, gLat] = wgs84ToGcj02(c.longitude, c.latitude)
    const content = `<div style="width:16px;height:16px;background:#2563eb;border:${c.needMapFix ? '2px dashed #ea580c' : '2px solid #fff'};border-radius:3px;box-shadow:0 1px 4px rgba(0,0,0,.45);"></div>`
    const m = new AMap.Marker({
      position: [gLng, gLat],
      content,
      offset: new AMap.Pixel(-8, -8),
      draggable: dragFixMode.value && !overview.isGroupNode,
      title: `${c.tempCode} ${c.roadName}`
    })
    m.on('dragend', async (ev) => {
      const [wLng, wLat] = gcj02ToWgs84Exact(ev.lnglat.getLng(), ev.lnglat.getLat())
      await streetlightApi.updateCoords({
        projectId: overview.projectId,
        targetType: 'CABINET',
        targetId: c.cabinetId,
        longitude: Number(wLng.toFixed(6)),
        latitude: Number(wLat.toFixed(6))
      })
      ElMessage.success(`配电箱 ${c.tempCode} 坐标纠偏已保存`)
      loadOverview()
    })
    m.on('click', () => openPhotoDrawer('CABINET', c.clientUuid, `${c.tempCode} ${c.roadName}`, c.projectId))
    pcMarkers.push(m)
  }

  const features = overview.poles
    .filter((p) => p.longitude && p.latitude)
    .map((p) => ({
      type: 'Feature',
      geometry: { type: 'Point', coordinates: [Number(p.longitude), Number(p.latitude)] },
      properties: { pole: p }
    }))

  if (features.length > 0) {
    const cluster = new Supercluster({ radius: 46, maxZoom: 16 })
    cluster.load(features)
    const items = cluster.getClusters([-180, -85, 180, 85], zoom)
    for (const item of items) {
      const [wLng, wLat] = item.geometry.coordinates
      const [gLng, gLat] = wgs84ToGcj02(wLng, wLat)
      if (item.properties.cluster) {
        const cnt = item.properties.point_count
        const content = `<div style="min-width:28px;height:28px;padding:0 6px;border-radius:14px;background:#f59e0b;color:#fff;font-weight:700;font-size:12px;display:flex;align-items:center;justify-content:center;border:2px solid #fff;box-shadow:0 2px 6px rgba(0,0,0,.35);">${cnt}</div>`
        const m = new AMap.Marker({ position: [gLng, gLat], content, offset: new AMap.Pixel(-14, -14) })
        m.on('click', () => pcMap.setZoomAndCenter(Math.min(18, zoom + 2), [gLng, gLat]))
        pcMarkers.push(m)
      } else {
        const p = item.properties.pole
        const isFault = ['OFF', 'FLICKER', 'MISSING_HEAD'].includes(p.lampStatus) || parseJsonListSafe(p.poleIssuesJson).length > 0
        const bg = p.needMapFix ? '#fb923c' : isFault ? '#ef4444' : '#facc15'
        const content = `<div style="width:12px;height:12px;border-radius:50%;background:${bg};border:2px solid #0f172a;"></div>`
        const m = new AMap.Marker({
          position: [gLng, gLat],
          content,
          offset: new AMap.Pixel(-6, -6),
          draggable: dragFixMode.value && !overview.isGroupNode,
          title: `${p.roadName} ${p.poleNo}`
        })
        m.on('dragend', async (ev) => {
          const [wLng, wLat] = gcj02ToWgs84Exact(ev.lnglat.getLng(), ev.lnglat.getLat())
          await streetlightApi.updateCoords({
            projectId: overview.projectId,
            targetType: 'POLE',
            targetId: p.poleId,
            longitude: Number(wLng.toFixed(6)),
            latitude: Number(wLat.toFixed(6))
          })
          ElMessage.success(`灯杆 ${p.poleNo || p.poleId} 坐标纠偏已保存`)
          loadOverview()
        })
        m.on('click', () => openPhotoDrawer('POLE', p.clientUuid, `${p.roadName} ${p.poleNo}`, p.projectId))
        pcMarkers.push(m)
      }
    }
  }
  if (pcMarkers.length > 0) pcMap.add(pcMarkers)
}

const handleLocatePcMap = async () => {
  if (!pcMap || pcLocating.value) return
  pcLocating.value = true
  try {
    const res = await locateCurrentPosition({
      allowAmapIpFallback: true,
      amapKey: pcAmapKey,
      securityJsCode: pcAmapSecurityCode
    })
    if (!res.ok) {
      ElMessage.warning(res.message)
      return
    }
    if (!pcUserLocOverlay && window.AMap) {
      pcUserLocOverlay = createAmapUserLocationOverlay(window.AMap, pcMap)
    }
    pcUserLocOverlay?.update({
      gcjLng: res.gcjLng,
      gcjLat: res.gcjLat,
      accuracy: res.accuracy,
      isApproximate: res.isApproximate
    })
    pcMap.setZoomAndCenter(res.zoomHint, [res.gcjLng, res.gcjLat])
    pcLocated.value = true
    if (res.isApproximate) {
      ElMessage.info(res.message)
    } else {
      ElMessage.success(res.message)
    }
  } finally {
    pcLocating.value = false
  }
}

const locateOnMap = (lng, lat) => {
  if (!pcMap || !lng || !lat) {
    ElMessage.info(`WGS-84 坐标：${lng}, ${lat}`)
    return
  }
  mapExpanded.value = true
  const [gLng, gLat] = wgs84ToGcj02(lng, lat)
  nextTick(() => {
    pcMap?.resize()
    pcMap?.setZoomAndCenter(18, [gLng, gLat])
  })
}

const openMobileCollector = () => {
  const qs = overview.projectId ? `?projectId=${overview.projectId}` : ''
  window.open(`/m/streetlight-field${qs}`, '_blank', 'noopener,noreferrer')
}

const submitBatchFix = async () => {
  await streetlightApi.batchUpdatePoles({
    projectId: overview.projectId,
    poleIds: selectedPoleIds.value,
    district: batchFixForm.district || undefined,
    roadName: batchFixForm.roadName || undefined,
    cabinetUuid: batchFixForm.cabinetUuid || undefined
  })
  ElMessage.success('批量归属纠偏成功')
  batchFixVisible.value = false
  loadOverview()
}

const handleBatchAudit = async (targetType, ids, auditStatus, promoteToActive) => {
  await streetlightApi.batchAudit({
    projectId: overview.projectId,
    targetType,
    ids,
    auditStatus,
    promoteToActive
  })
  ElMessage.success(promoteToActive ? '已审核通过并转正为二期在运资产' : '已批量审核通过')
  loadOverview()
}

const handleDelete = async (targetType, id) => {
  try {
    await ElMessageBox.confirm('确认逻辑删除该条路灯记录及其挂载照片？', '删除确认', { type: 'warning' })
  } catch {
    return
  }
  await streetlightApi.deleteRecord(targetType, id, overview.projectId)
  ElMessage.success('已删除')
  loadOverview()
}

const resetReactive = (target, nextObj) => {
  Object.keys(target).forEach((k) => {
    delete target[k]
  })
  Object.assign(target, nextObj)
}

const openPoleEditor = (row) => {
  if (row) {
    resetReactive(poleEditForm, {
      ...row,
      longitude: row.longitude != null && row.longitude !== '' ? Number(row.longitude) : (overview.longitude || 116.397128),
      latitude: row.latitude != null && row.latitude !== '' ? Number(row.latitude) : (overview.latitude || 39.916527)
    })
  } else {
    resetReactive(poleEditForm, {
      poleId: null,
      clientUuid: '',
      projectId: overview.projectId,
      district: '',
      roadName: '',
      poleNo: '',
      cabinetUuid: '',
      lampType: 'HPS',
      poleHeightBand: '10M',
      mainHeadCount: 1,
      mainPowerW: 250,
      subHeadCount: 0,
      subPowerW: 0,
      lampStatus: 'UNKNOWN',
      powerMode: 'UNKNOWN',
      longitude: overview.longitude || 116.397128,
      latitude: overview.latitude || 39.916527,
      iotDeviceUid: '',
      remark: ''
    })
  }
  poleEditVisible.value = true
}

const submitPoleEditor = async () => {
  if (!String(poleEditForm.roadName || '').trim()) {
    ElMessage.warning('请填写所属道路名称')
    return
  }
  if (!Number.isFinite(Number(poleEditForm.longitude)) || !Number.isFinite(Number(poleEditForm.latitude))) {
    ElMessage.warning('请填写有效的 WGS-84 经纬度坐标')
    return
  }
  savingPole.value = true
  try {
    await streetlightApi.savePole({ ...poleEditForm, projectId: overview.projectId })
    ElMessage.success('灯杆已保存')
    poleEditVisible.value = false
    loadOverview()
  } finally {
    savingPole.value = false
  }
}

const openCabinetEditor = (row) => {
  if (row) {
    resetReactive(cabEditForm, {
      ...row,
      longitude: row.longitude != null && row.longitude !== '' ? Number(row.longitude) : (overview.longitude || 116.397128),
      latitude: row.latitude != null && row.latitude !== '' ? Number(row.latitude) : (overview.latitude || 39.916527)
    })
  } else {
    resetReactive(cabEditForm, {
      cabinetId: null,
      clientUuid: '',
      projectId: overview.projectId,
      tempCode: '',
      district: '',
      roadName: '',
      meterAccountNo: '',
      mainBreakerAmp: 100,
      loopCount: 4,
      estLampCount: 60,
      longitude: overview.longitude || 116.397128,
      latitude: overview.latitude || 39.916527,
      iotDeviceUid: '',
      remark: ''
    })
  }
  cabEditVisible.value = true
}

const submitCabEditor = async () => {
  if (!String(cabEditForm.roadName || '').trim()) {
    ElMessage.warning('请填写配电箱所在道路/路口')
    return
  }
  if (!Number.isFinite(Number(cabEditForm.longitude)) || !Number.isFinite(Number(cabEditForm.latitude))) {
    ElMessage.warning('请填写有效的 WGS-84 经纬度坐标')
    return
  }
  savingCab.value = true
  try {
    await streetlightApi.saveCabinet({ ...cabEditForm, projectId: overview.projectId })
    ElMessage.success('配电箱已保存')
    cabEditVisible.value = false
    loadOverview()
  } finally {
    savingCab.value = false
  }
}

const openPhotoDrawer = async (targetType, targetUuid, title, targetProjectId) => {
  const pid = targetProjectId || overview.projectId
  activePhotoTarget = { projectId: pid, targetType, targetUuid }
  photoDrawerTitle.value = title
  photoDrawerVisible.value = true
  photoLoading.value = true
  photoList.value.forEach((p) => p.blobUrl && URL.revokeObjectURL(p.blobUrl))
  photoList.value = []
  try {
    const res = await streetlightApi.listFiles(pid, targetType, targetUuid)
    const items = res?.data || []
    for (const item of items) {
      let blobUrl = ''
      try {
        const bRes = await streetlightApi.fetchPhotoBlob(item.fileId, false)
        blobUrl = URL.createObjectURL(bRes.data)
      } catch (_) {}
      photoList.value.push({ ...item, blobUrl })
    }
  } finally {
    photoLoading.value = false
  }
}

const deleteSinglePhoto = async (ph) => {
  try {
    await ElMessageBox.confirm('确认删除该照片？', '提示', { type: 'warning' })
  } catch {
    return
  }
  await streetlightApi.deletePhoto(ph.fileId)
  ElMessage.success('照片已删除')
  openPhotoDrawer(
    activePhotoTarget.targetType,
    activePhotoTarget.targetUuid,
    photoDrawerTitle.value,
    activePhotoTarget.projectId
  )
  loadOverview()
}

const loadExportTasks = async () => {
  if (!overview.projectId) return
  const res = await streetlightApi.listExportTasks(overview.projectId)
  exportTasks.value = res?.data || []
}

const triggerAsyncPhotoZip = async () => {
  await streetlightApi.createAsyncPhotoZip({
    projectId: overview.projectId,
    district: filters.district || '',
    roadName: filters.roadName || ''
  })
  ElMessage.success('后台全量照片打包任务已启动，请稍候点击刷新下载')
  await loadExportTasks()
}

const handleExportCommand = async (cmd) => {
  if (!overview.projectId) return
  if (cmd === 'excel') {
    await streetlightApi.exportExcel(overview.projectId)
  } else if (cmd === 'geojson') {
    await streetlightApi.exportGeoJson(overview.projectId)
  } else if (cmd === 'kml') {
    await streetlightApi.exportKml(overview.projectId)
  } else if (cmd === 'zip_instant') {
    await streetlightApi.exportInstantPhotos(overview.projectId, filters.district, filters.roadName)
  } else if (cmd === 'zip_async') {
    exportTaskDrawerVisible.value = true
    await triggerAsyncPhotoZip()
  } else if (cmd === 'zip_tasks') {
    exportTaskDrawerVisible.value = true
    await loadExportTasks()
  }
}

watch(
  () => projectStore.currentProjectId,
  (pid) => {
    if (pid && !overview.isGroupNode) {
      selectedNodeId.value = pid
      loadOverview()
    }
  }
)

onMounted(async () => {
  await loadOverview()
  await initPcMap()
})

onUnmounted(() => {
  photoList.value.forEach((p) => p.blobUrl && URL.revokeObjectURL(p.blobUrl))
  if (pcUserLocOverlay) {
    pcUserLocOverlay.destroy()
    pcUserLocOverlay = null
  }
  if (pcMap) {
    pcMap.destroy()
    pcMap = null
  }
})
</script>

<style scoped>
.sl-manage-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.toolbar-wrap {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.card-hd {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.is-map-collapsed :deep(.el-card__header) {
  border-bottom: none !important;
}
.is-map-collapsed :deep(.el-card__body) {
  display: none;
}
.pc-map-wrap {
  position: relative;
  height: 360px;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid #e2e8f0;
  background: #f8fafc;
}
.pc-map-canvas {
  width: 100%;
  height: 100%;
}
.pc-map-locate-btn {
  position: absolute;
  right: 12px;
  bottom: 116px;
  z-index: 15;
}
.pc-map-empty {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
}
.pc-map-legend {
  position: absolute;
  left: 10px;
  top: 10px;
  bottom: auto;
  z-index: 5;
  background: rgba(255, 255, 255, 0.94);
  padding: 6px 12px;
  border-radius: 999px;
  font-size: 12px;
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.15);
}
.lg-sq, .lg-dot {
  display: inline-block;
  width: 10px;
  height: 10px;
  margin-right: 4px;
  vertical-align: -1px;
}
.lg-sq.blue { background: #2563eb; border-radius: 2px; }
.lg-dot { border-radius: 50%; }
.lg-dot.yellow { background: #eab308; }
.lg-dot.red { background: #ef4444; }
.lg-dot.orange { background: #f97316; }
.filter-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.batch-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}
.photo-preview-card {
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  overflow: hidden;
  margin-bottom: 12px;
  background: #f8fafc;
}
.photo-preview-img {
  width: 100%;
  max-height: 280px;
  object-fit: contain;
  background: #f1f5f9;
  display: block;
}
.photo-meta-row {
  padding: 8px 10px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
@media (max-width: 768px) {
  .toolbar-wrap {
    width: 100%;
  }
  .toolbar-wrap > .el-tree-select {
    width: 100% !important;
  }
  .pc-map-wrap {
    height: 250px;
  }
  .pc-map-legend {
    right: 10px;
    border-radius: 10px;
    padding: 6px 10px;
    gap: 6px 10px;
    font-size: 11px;
  }
}
</style>
