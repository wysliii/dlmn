<template>
  <div class="sl-mobile-app">
    <!-- 顶部状态栏 -->
    <header class="m-topbar">
      <div class="m-top-left">
        <div class="m-proj-title">{{ projectMeta.projectName || '路灯现场普查' }}</div>
        <div class="m-sub-line">
          <span class="status-dot" :class="isOnline ? 'is-on' : 'is-off'"></span>
          <span>{{ isOnline ? '在线' : '离线模式' }}</span>
          <span v-if="surveyorName"> · {{ surveyorName }}</span>
          <span v-if="shareMeta.defaultDistrict"> · {{ shareMeta.defaultDistrict }}</span>
        </div>
      </div>
      <div class="m-top-right">
        <button type="button" class="m-sync-btn" :class="{ 'has-pending': totalPending > 0 }" @click="handleManualSync">
          <el-icon v-if="syncing" class="is-loading"><Loading /></el-icon>
          <el-icon v-else><UploadFilled /></el-icon>
          <span>{{ totalPending > 0 ? `同步(${totalPending})` : '已同步' }}</span>
        </button>
        <button type="button" class="m-icon-btn" title="切换姓名/设置" @click="surveyorDialogVisible = true">
          <el-icon><User /></el-icon>
        </button>
      </div>
    </header>

    <!-- 链接失效 / 无法加载态 -->
    <div v-if="fatalError" class="m-error-box">
      <el-result icon="warning" :title="isShareMode ? '采集二维码不可用' : '无法加载普查项目'" :sub-title="fatalError">
        <template #extra>
          <el-button type="primary" @click="initApp">重试连接</el-button>
        </template>
      </el-result>
    </div>

    <template v-else>
      <!-- 顶部当前路段快速切换胶囊条 -->
      <div class="m-road-bar">
        <button type="button" class="m-road-pill" @click="openRoadSelector">
          <el-icon><Guide /></el-icon>
          <span class="m-road-text">
            {{ activeRoad ? `当前路段：${activeRoad.roadName}` : '未选路段（点此 30 秒建路段模板）' }}
          </span>
          <el-icon><ArrowDown /></el-icon>
        </button>
        <button type="button" class="m-mini-btn" @click="openListDrawer">
          已采 {{ combinedCabinets.length }}箱/{{ combinedPoles.length }}杆
        </button>
      </div>

      <!-- 地图主区域 / 无网盲采降级区 -->
      <main class="m-map-stage">
        <div ref="mapContainerRef" class="m-map-canvas" v-show="mapReady"></div>

        <!-- 无网/无Key 盲采退化卡片 -->
        <div v-if="!mapReady" class="m-blind-stage">
          <div class="m-blind-card">
            <div class="m-blind-title">
              <el-icon :size="20" color="#f59e0b"><Location /></el-icon>
              <span>{{ mapFallbackReason || '离线盲采坐标模式' }}</span>
            </div>
            <div class="m-blind-coords">
              <div>WGS-84 经度：<strong>{{ fmtCoord(currentCoords.lng) }}</strong></div>
              <div>WGS-84 纬度：<strong>{{ fmtCoord(currentCoords.lat) }}</strong></div>
              <div>定位精度：<strong>{{ currentCoords.accuracy ? `${currentCoords.accuracy.toFixed(1)} m` : '等待 GPS...' }}</strong></div>
            </div>
            <div class="m-blind-hint">
              无网区可直接记录 GPS 坐标并离线存图，点位将自动标为“待纠偏”，回 PC 端可一键拖点复核。
            </div>
            <el-button type="primary" size="large" style="width: 100%; margin-top: 10px" :loading="locating" @click="locateGps">
              <el-icon><Aim /></el-icon> 刷新手机 GPS 定位
            </el-button>
          </div>
        </div>

        <!-- 中心准星（地图模式支持拖动地图微调落点） -->
        <div v-if="mapReady" class="m-crosshair" aria-hidden="true">
          <div class="cross-ring"></div>
          <div class="cross-dot"></div>
        </div>

        <!-- 地图右下角图例 + 定位按钮 -->
        <div v-if="mapReady" class="m-map-float-tools">
          <div class="m-coord-chip">
            <span>{{ fmtCoord(currentCoords.lng) }}, {{ fmtCoord(currentCoords.lat) }}</span>
            <span v-if="currentCoords.accuracy" class="acc-tag">±{{ Math.round(currentCoords.accuracy) }}m</span>
          </div>
          <button type="button" class="m-locate-fab" :disabled="locating" @click="locateGps">
            <el-icon :size="20"><Aim /></el-icon>
          </button>
        </div>

        <!-- 图例与搜路定位条 -->
        <div v-if="mapReady" class="m-map-top-overlay">
          <div class="m-search-pill">
            <input
              v-model="mapSearchText"
              type="text"
              class="m-search-input"
              placeholder="搜道路名/路口快速飞图定位..."
              @keyup.enter="searchMapPlace"
            />
            <button type="button" class="m-search-go" :disabled="searchingPlace" @click="searchMapPlace">
              搜路
            </button>
          </div>
          <div class="m-legend-pill">
            <span><i class="lg-sq blue"></i>配电箱</span>
            <span><i class="lg-dot yellow"></i>正常/未测</span>
            <span><i class="lg-dot red"></i>故障/隐患</span>
            <span><i class="lg-dot orange"></i>待同步</span>
          </div>
          <div v-if="httpGeoHint" class="m-https-warn">
            {{ httpGeoHint }}
          </div>
        </div>
      </main>

      <!-- 底部户外大按钮悬浮操作栏 -->
      <footer class="m-bottom-dock">
        <button type="button" class="dock-btn btn-cabinet" @click="openCabinetDrawer(null)">
          <el-icon :size="20"><Box /></el-icon>
          <span>+ 记配电箱</span>
        </button>
        <button type="button" class="dock-btn btn-pole" @click="openPoleDrawer(null, false)">
          <el-icon :size="22"><Opportunity /></el-icon>
          <span>+ 记灯杆</span>
        </button>
      </footer>
    </template>

    <!-- 1. 首次扫码姓名输入弹窗 -->
    <el-dialog
      v-model="surveyorDialogVisible"
      title="普查员身份登记（仅填一次）"
      width="90%"
      :close-on-click-modal="false"
      :show-close="Boolean(surveyorName)"
    >
      <el-form label-position="top">
        <el-form-item label="您的真实姓名（将自动印在照片底栏水印及台账中）" required>
          <el-input v-model="tempSurveyorName" size="large" maxlength="32" placeholder="例如：张工 / 王小明" />
        </el-form-item>
        <el-alert
          v-if="shareMeta.remark"
          type="info"
          :closable="false"
          show-icon
          :title="`项目方提示：${shareMeta.remark}`"
        />
      </el-form>
      <template #footer>
        <el-button type="primary" size="large" style="width: 100%" @click="confirmSurveyorName">确认并开始普查</el-button>
      </template>
    </el-dialog>

    <!-- 2. 灯杆极速录入抽屉（主界面默认 ≤ 10 秒 + 折叠高级区） -->
    <el-drawer
      v-model="poleDrawerVisible"
      :title="poleForm.editing ? '编辑灯杆点位' : '极速记灯杆（默认逐杆连拍）'"
      direction="btt"
      size="88%"
      destroy-on-close
    >
      <div class="m-form-scroll">
        <!-- 定位摘要条 -->
        <div class="m-loc-banner">
          <div>
            <strong>落点 WGS-84：</strong>{{ fmtCoord(poleForm.longitude) }}, {{ fmtCoord(poleForm.latitude) }}
            <el-tag v-if="poleForm.needMapFix" size="small" type="warning" style="margin-left: 6px">盲采待纠偏</el-tag>
          </div>
          <el-button link type="primary" size="small" @click="refreshFormCoord(poleForm)">重抓定位</el-button>
        </div>

        <!-- 采集粒度切换小条（默认逐杆隐藏抽样字段） -->
        <div class="m-mode-row">
          <span class="m-sec-lbl">采集模式</span>
          <el-radio-group v-model="poleModeSwitch" size="small" @change="onPoleModeSwitchChange">
            <el-radio-button value="SINGLE">逐杆建档(默认)</el-radio-button>
            <el-radio-button value="SAMPLE">路段抽样/补记</el-radio-button>
          </el-radio-group>
        </div>

        <template v-if="poleModeSwitch === 'SAMPLE'">
          <div class="m-sample-box">
            <el-form-item label="抽样点位角色">
              <el-select v-model="poleForm.pointRole" style="width: 100%" @change="onSampleRoleChange">
                <el-option label="路段典型代表杆（计入总数）" value="TYPICAL" />
                <el-option label="首尾边界打卡（不重复计杆数）" value="BOUNDARY" />
                <el-option label="抽样故障/异形补记" value="SPECIAL_FAULT" />
              </el-select>
            </el-form-item>
            <el-form-item v-if="poleForm.pointRole !== 'BOUNDARY'" label="本样本代表同类杆数">
              <el-input-number v-model="poleForm.repPoleCount" :min="0" :max="5000" style="width: 100%" />
            </el-form-item>
          </div>
        </template>

        <el-form label-position="top" class="m-touch-form">
          <div class="m-grid-2">
            <el-form-item label="所属道路" required>
              <el-input v-model="poleForm.roadName" placeholder="如：人民路" />
            </el-form-item>
            <el-form-item label="临时杆号(自动+1)">
              <el-input v-model="poleForm.poleNo" placeholder="如：RM-001" />
            </el-form-item>
          </div>

          <div class="m-grid-2">
            <el-form-item label="关联配电箱">
              <el-select v-model="poleForm.cabinetUuid" clearable filterable placeholder="选填(后期可PC绑)" style="width: 100%">
                <el-option
                  v-for="c in combinedCabinets"
                  :key="c.clientUuid"
                  :label="`${c.tempCode} (${c.roadName})`"
                  :value="c.clientUuid"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="既有杆牌/二维码号">
              <el-input v-model="poleForm.existingCode" placeholder="选填(杆身原有编号)" />
            </el-form-item>
          </div>

          <el-form-item label="光源类型" required>
            <div class="chip-grid">
              <button
                v-for="opt in LAMP_TYPE_OPTIONS"
                :key="opt.value"
                type="button"
                class="touch-chip"
                :class="{ active: poleForm.lampType === opt.value }"
                @click="poleForm.lampType = opt.value"
              >
                {{ opt.label }}
              </button>
            </div>
          </el-form-item>

          <div class="m-grid-2">
            <el-form-item label="主灯头数">
              <el-radio-group v-model="poleForm.mainHeadCount" size="default">
                <el-radio-button :value="1">单臂 1</el-radio-button>
                <el-radio-button :value="2">双臂 2</el-radio-button>
                <el-radio-button :value="4">多头 4</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="单颗主灯功率(W)">
              <el-input-number v-model="poleForm.mainPowerW" :min="0" :max="4000" :step="10" style="width: 100%" />
            </el-form-item>
          </div>
          <div class="power-presets">
            <span class="preset-lbl">常用功率：</span>
            <button
              v-for="w in [60, 100, 120, 150, 200, 250, 400]"
              :key="w"
              type="button"
              class="mini-preset"
              :class="{ active: poleForm.mainPowerW === w }"
              @click="poleForm.mainPowerW = w"
            >
              {{ w }}W
            </button>
          </div>

          <!-- 可展开高低臂副灯 -->
          <div class="m-sub-toggle">
            <el-checkbox v-model="hasSubHead">高低臂/大小臂有副灯（如人行道侧小灯）</el-checkbox>
          </div>
          <div v-if="hasSubHead" class="m-grid-2">
            <el-form-item label="副灯头数">
              <el-input-number v-model="poleForm.subHeadCount" :min="1" :max="12" style="width: 100%" />
            </el-form-item>
            <el-form-item label="单颗副灯功率(W)">
              <el-input-number v-model="poleForm.subPowerW" :min="0" :max="1000" :step="10" style="width: 100%" />
            </el-form-item>
          </div>

          <el-form-item label="灯杆高度">
            <div class="chip-grid">
              <button
                v-for="opt in HEIGHT_BAND_OPTIONS"
                :key="opt.value"
                type="button"
                class="touch-chip"
                :class="{ active: poleForm.poleHeightBand === opt.value }"
                @click="poleForm.poleHeightBand = opt.value"
              >
                {{ opt.label }}
              </button>
            </div>
          </el-form-item>

          <el-form-item label="灯具亮灯状态（白天默认未测）">
            <div class="chip-grid">
              <button
                v-for="opt in LAMP_STATUS_OPTIONS"
                :key="opt.value"
                type="button"
                class="touch-chip"
                :class="{ active: poleForm.lampStatus === opt.value, 'is-danger': opt.type === 'danger' && poleForm.lampStatus === opt.value }"
                @click="poleForm.lampStatus = opt.value"
              >
                {{ opt.label }}
              </button>
            </div>
          </el-form-item>

          <el-form-item label="杆体隐患（多选，无隐患可不点）">
            <div class="chip-grid">
              <button
                v-for="opt in POLE_ISSUE_OPTIONS"
                :key="opt.value"
                type="button"
                class="touch-chip"
                :class="{ active: poleIssuesArr.includes(opt.value) }"
                @click="toggleArrayItem(poleIssuesArr, opt.value)"
              >
                {{ opt.label }}
              </button>
            </div>
          </el-form-item>

          <!-- 拍照区（自动压缩 + 底部无遮挡水印） -->
          <el-form-item label="现场拍照留底（自动压缩至 ~350KB + 底栏水印）">
            <div class="photo-slot-row">
              <label v-for="slot in POLE_PHOTO_TAGS.slice(0, 2)" :key="slot.value" class="photo-upload-card">
                <input
                  type="file"
                  accept="image/*"
                  capture="environment"
                  style="display: none"
                  @change="(ev) => handlePickPhoto(ev, 'POLE', poleForm, slot.value, slot.label)"
                />
                <el-icon :size="22"><Camera /></el-icon>
                <span>{{ slot.label }}</span>
                <span v-if="countFormPhotos(poleForm.clientUuid, slot.value) > 0" class="photo-badge">
                  已拍 {{ countFormPhotos(poleForm.clientUuid, slot.value) }}
                </span>
              </label>
            </div>
            <div v-if="activePhotoThumbs.length > 0" class="thumb-strip">
              <div v-for="th in activePhotoThumbs" :key="th.fileUuid" class="thumb-item">
                <img :src="th.url" alt="预览" />
                <span class="thumb-tag">{{ th.tagLabel }}</span>
              </div>
            </div>
          </el-form-item>

          <!-- 折叠高级改造与智控选填区（默认收起，绝不拖慢普查速度） -->
          <el-collapse v-model="poleAdvancedPanels" class="m-adv-collapse">
            <el-collapse-item title="展开高级改造与单灯选填项（供电常火/接口/杆材/检修门/附挂等）" name="adv">
              <div class="m-grid-2">
                <el-form-item label="灯具款式">
                  <el-select v-model="poleForm.fixtureStyle" style="width: 100%">
                    <el-option v-for="o in FIXTURE_STYLE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="供电模式(单灯核心)">
                  <el-select v-model="poleForm.powerMode" style="width: 100%">
                    <el-option v-for="o in POWER_MODE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="灯具标准接口">
                  <el-select v-model="poleForm.socketType" style="width: 100%">
                    <el-option v-for="o in SOCKET_TYPE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="旧LED调光能力">
                  <el-select v-model="poleForm.ledDimmingCap" style="width: 100%">
                    <el-option v-for="o in LED_DIMMING_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="杆体材质">
                  <el-select v-model="poleForm.poleMaterial" style="width: 100%">
                    <el-option v-for="o in POLE_MATERIAL_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="检修门完好度">
                  <el-select v-model="poleForm.accessDoorStatus" style="width: 100%">
                    <el-option v-for="o in ACCESS_DOOR_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="杆内独立空开">
                  <el-select v-model="poleForm.hasPoleBreaker" clearable placeholder="待确认" style="width: 100%">
                    <el-option label="有独立空开" :value="1" />
                    <el-option label="无独立空开(直缠)" :value="0" />
                  </el-select>
                </el-form-item>
                <el-form-item label="树木遮挡">
                  <el-select v-model="poleForm.treeOcclusion" style="width: 100%">
                    <el-option v-for="o in TREE_OCCLUSION_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
              </div>
              <el-form-item label="杆身附挂物/搭电（多选）">
                <div class="chip-grid">
                  <button
                    v-for="opt in ATTACHMENT_OPTIONS"
                    :key="opt.value"
                    type="button"
                    class="touch-chip"
                    :class="{ active: poleAttachArr.includes(opt.value) }"
                    @click="toggleArrayItem(poleAttachArr, opt.value)"
                  >
                    {{ opt.label }}
                  </button>
                </div>
              </el-form-item>
              <el-form-item label="检修门内部接线照（选拍）">
                <label class="photo-upload-card" style="width: 100%">
                  <input
                    type="file"
                    accept="image/*"
                    capture="environment"
                    style="display: none"
                    @change="(ev) => handlePickPhoto(ev, 'POLE', poleForm, 'door_inside', '检修门接线照')"
                  />
                  <el-icon :size="20"><Camera /></el-icon>
                  <span>拍摄检修门内部接线</span>
                </label>
              </el-form-item>
              <el-form-item label="现场备注">
                <el-input v-model="poleForm.remark" type="textarea" :rows="2" maxlength="500" placeholder="异形说明、线路老化或施工障碍备注" />
              </el-form-item>
            </el-collapse-item>
          </el-collapse>
        </el-form>
      </div>

      <template #footer>
        <div class="drawer-footer-btns">
          <el-button size="large" :loading="submitting" @click="submitPole(false)">仅保存</el-button>
          <el-button type="primary" size="large" style="flex: 1" :loading="submitting" @click="submitPole(true)">
            保存并继续录下一杆 (+1)
          </el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 3. 配电控制柜建档抽屉 -->
    <el-drawer
      v-model="cabinetDrawerVisible"
      :title="cabinetForm.editing ? '编辑配电控制柜' : '新增配电控制柜（开箱拍照建档）'"
      direction="btt"
      size="88%"
      destroy-on-close
    >
      <div class="m-form-scroll">
        <div class="m-loc-banner">
          <div><strong>箱体 WGS-84：</strong>{{ fmtCoord(cabinetForm.longitude) }}, {{ fmtCoord(cabinetForm.latitude) }}</div>
          <el-button link type="primary" size="small" @click="refreshFormCoord(cabinetForm)">重抓定位</el-button>
        </div>

        <el-form label-position="top" class="m-touch-form">
          <div class="m-grid-2">
            <el-form-item label="配电箱临时编号">
              <el-input v-model="cabinetForm.tempCode" placeholder="留空自动生成 CAB-001" />
            </el-form-item>
            <el-form-item label="既有编号/电力铭牌号">
              <el-input v-model="cabinetForm.existingCode" placeholder="选填" />
            </el-form-item>
            <el-form-item label="所属片区">
              <el-input v-model="cabinetForm.district" placeholder="如：城东街道" />
            </el-form-item>
            <el-form-item label="所在道路/路口" required>
              <el-input v-model="cabinetForm.roadName" placeholder="如：人民路与中山路口" />
            </el-form-item>
          </div>

          <div class="m-grid-2">
            <el-form-item label="供电相数">
              <el-select v-model="cabinetForm.phaseType" style="width: 100%">
                <el-option v-for="o in PHASE_TYPE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
            </el-form-item>
            <el-form-item label="出线回路数">
              <el-input-number v-model="cabinetForm.loopCount" :min="0" :max="64" style="width: 100%" />
            </el-form-item>
            <el-form-item label="现有控制方式">
              <el-select v-model="cabinetForm.controlMode" style="width: 100%">
                <el-option v-for="o in CONTROL_MODE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
            </el-form-item>
            <el-form-item label="预估所带灯头数">
              <el-input-number v-model="cabinetForm.estLampCount" :min="0" :max="5000" style="width: 100%" />
            </el-form-item>
          </div>

          <div class="m-grid-2">
            <el-form-item label="柜内剩余安装空间">
              <el-select v-model="cabinetForm.spaceStatus" style="width: 100%">
                <el-option v-for="o in SPACE_STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
            </el-form-item>
            <el-form-item label="箱内4G/NB信号">
              <el-radio-group v-model="cabinetForm.signalLevel">
                <el-radio-button :value="1">差</el-radio-button>
                <el-radio-button :value="2">中</el-radio-button>
                <el-radio-button :value="3">好</el-radio-button>
              </el-radio-group>
            </el-form-item>
          </div>

          <el-form-item label="是否存在混接非路灯负载">
            <el-radio-group v-model="cabinetForm.hasMixedLoad">
              <el-radio-button :value="0">无混接</el-radio-button>
              <el-radio-button :value="1">存在混接</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item v-if="cabinetForm.hasMixedLoad === 1" label="混接类型（多选）">
            <div class="chip-grid">
              <button
                v-for="opt in MIXED_LOAD_OPTIONS"
                :key="opt.value"
                type="button"
                class="touch-chip"
                :class="{ active: cabMixedArr.includes(opt.value) }"
                @click="toggleArrayItem(cabMixedArr, opt.value)"
              >
                {{ opt.label }}
              </button>
            </div>
          </el-form-item>

          <el-form-item label="开箱分类拍照（自动压缩 + 水印）">
            <div class="photo-slot-grid">
              <label v-for="slot in CABINET_PHOTO_TAGS" :key="slot.value" class="photo-upload-card">
                <input
                  type="file"
                  accept="image/*"
                  capture="environment"
                  style="display: none"
                  @change="(ev) => handlePickPhoto(ev, 'CABINET', cabinetForm, slot.value, slot.label)"
                />
                <el-icon :size="20"><Camera /></el-icon>
                <span>{{ slot.label }}</span>
                <span v-if="countFormPhotos(cabinetForm.clientUuid, slot.value) > 0" class="photo-badge">
                  已拍 {{ countFormPhotos(cabinetForm.clientUuid, slot.value) }}
                </span>
              </label>
            </div>
            <div v-if="activePhotoThumbs.length > 0" class="thumb-strip">
              <div v-for="th in activePhotoThumbs" :key="th.fileUuid" class="thumb-item">
                <img :src="th.url" alt="预览" />
                <span class="thumb-tag">{{ th.tagLabel }}</span>
              </div>
            </div>
          </el-form-item>

          <el-collapse v-model="cabAdvancedPanels" class="m-adv-collapse">
            <el-collapse-item title="展开高级电气与电表选填项（电表户号/进线电流/CT/亮灯策略/产权）" name="adv">
              <div class="m-grid-2">
                <el-form-item label="供电局电表户号(调电费)">
                  <el-input v-model="cabinetForm.meterAccountNo" placeholder="选填" />
                </el-form-item>
                <el-form-item label="电表资产编号">
                  <el-input v-model="cabinetForm.meterAssetNo" placeholder="选填" />
                </el-form-item>
                <el-form-item label="现状亮灯策略">
                  <el-select v-model="cabinetForm.currentSchedule" style="width: 100%">
                    <el-option v-for="o in SCHEDULE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="箱体产权形态">
                  <el-select v-model="cabinetForm.cabinetOwnership" style="width: 100%">
                    <el-option v-for="o in CABINET_OWNERSHIP_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="总空开额定电流(A)">
                  <el-input-number v-model="cabinetForm.mainBreakerAmp" :min="0" :max="2500" style="width: 100%" />
                </el-form-item>
                <el-form-item label="互感器变比/直通">
                  <el-input v-model="cabinetForm.ctRatio" placeholder="DIRECT 或 200/5" />
                </el-form-item>
                <el-form-item label="接触器规格/线圈电压">
                  <el-input v-model="cabinetForm.contactorSpec" placeholder="如 3x63A/220V" />
                </el-form-item>
                <el-form-item label="有无漏电保护器">
                  <el-select v-model="cabinetForm.hasRcd" clearable placeholder="未知" style="width: 100%">
                    <el-option label="有漏保" :value="1" />
                    <el-option label="无漏保" :value="0" />
                  </el-select>
                </el-form-item>
              </div>
              <el-form-item label="备注">
                <el-input v-model="cabinetForm.remark" type="textarea" :rows="2" maxlength="500" />
              </el-form-item>
            </el-collapse-item>
          </el-collapse>
        </el-form>
      </div>
      <template #footer>
        <div class="drawer-footer-btns">
          <el-button size="large" @click="cabinetDrawerVisible = false">取消</el-button>
          <el-button type="primary" size="large" style="flex: 1" :loading="submitting" @click="submitCabinet">
            保存配电控制柜
          </el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 4. 路段模板选择/新建抽屉 -->
    <el-drawer v-model="roadDrawerVisible" title="切换或新建路段模板（1条路填1次）" direction="btt" size="82%">
      <div class="m-form-scroll">
        <div style="margin-bottom: 12px">
          <el-button type="primary" style="width: 100%" @click="showNewRoadForm = !showNewRoadForm">
            <el-icon><Plus /></el-icon> {{ showNewRoadForm ? '收起新建路段表单' : '新建一条路段模板（30秒）' }}
          </el-button>
        </div>

        <el-form v-if="showNewRoadForm" label-position="top" class="m-touch-form m-new-road-card">
          <div class="m-grid-2">
            <el-form-item label="道路名称(含起止段)" required>
              <el-input v-model="roadForm.roadName" placeholder="如：人民路(中山-解放段)" />
            </el-form-item>
            <el-form-item label="所属片区">
              <el-input v-model="roadForm.district" placeholder="如：城东街道" />
            </el-form-item>
            <el-form-item label="默认关联配电箱">
              <el-select v-model="roadForm.defaultCabinetUuid" clearable filterable placeholder="选填" style="width: 100%">
                <el-option
                  v-for="c in combinedCabinets"
                  :key="c.clientUuid"
                  :label="`${c.tempCode} (${c.roadName})`"
                  :value="c.clientUuid"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="目测估算总杆数">
              <el-input-number v-model="roadForm.estPoleCount" :min="0" :max="5000" style="width: 100%" />
            </el-form-item>
            <el-form-item label="典型灯具款式">
              <el-select v-model="roadForm.typicalFixtureStyle" style="width: 100%">
                <el-option v-for="o in FIXTURE_STYLE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
            </el-form-item>
            <el-form-item label="高空作业车通行条件">
              <el-select v-model="roadForm.liftTruckAccess" style="width: 100%">
                <el-option v-for="o in LIFT_TRUCK_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
            </el-form-item>
          </div>
          <el-collapse v-model="roadAdvancedPanels" class="m-adv-collapse">
            <el-collapse-item title="展开光学几何与改造选填项（路宽/杆距/支臂口径/调光/策略）" name="adv">
              <div class="m-grid-2">
                <el-form-item label="道路等级">
                  <el-select v-model="roadForm.roadGrade" style="width: 100%">
                    <el-option v-for="o in ROAD_GRADE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="支臂口径(mm)">
                  <el-select v-model="roadForm.armDiameterMm" clearable placeholder="选填" style="width: 100%">
                    <el-option label="Φ48 mm" :value="48" />
                    <el-option label="Φ60 mm" :value="60" />
                    <el-option label="Φ76 mm" :value="76" />
                    <el-option label="顶装/不适用" :value="0" />
                  </el-select>
                </el-form-item>
                <el-form-item label="车行道宽(m)">
                  <el-input-number v-model="roadForm.roadWidth" :min="0" :max="120" :precision="1" style="width: 100%" />
                </el-form-item>
                <el-form-item label="典型杆距(m)">
                  <el-input-number v-model="roadForm.poleSpacing" :min="0" :max="200" :precision="1" style="width: 100%" />
                </el-form-item>
                <el-form-item label="布灯方式">
                  <el-select v-model="roadForm.layoutType" style="width: 100%">
                    <el-option v-for="o in LAYOUT_TYPE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="旧LED调光能力">
                  <el-select v-model="roadForm.ledDimmingCap" style="width: 100%">
                    <el-option v-for="o in LED_DIMMING_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
              </div>
              <el-form-item label="拟改造策略">
                <el-select v-model="roadForm.plannedStrategy" style="width: 100%">
                  <el-option v-for="o in PLANNED_STRATEGY_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
                </el-select>
              </el-form-item>
            </el-collapse-item>
          </el-collapse>
          <el-button type="success" size="large" style="width: 100%; margin-top: 10px" @click="submitRoad">
            保存并设为当前工作路段
          </el-button>
        </el-form>

        <div class="m-list-title">已有路段模板（点选切换）</div>
        <div
          v-for="r in combinedRoads"
          :key="r.clientUuid"
          class="m-road-item"
          :class="{ active: activeRoadUuid === r.clientUuid }"
          @click="selectActiveRoad(r)"
        >
          <div class="m-road-item-main">
            <strong>{{ r.roadName }}</strong>
            <el-tag v-if="r._offline" size="small" type="warning">待同步</el-tag>
          </div>
          <div class="m-road-item-sub">
            {{ r.district || '未分片区' }} · 估算 {{ r.estPoleCount ?? '-' }} 杆 · {{ optionLabel(LIFT_TRUCK_OPTIONS, r.liftTruckAccess) }}
          </div>
        </div>
      </div>
    </el-drawer>

    <!-- 5. 已采点位与离线队列列表抽屉 -->
    <el-drawer v-model="listDrawerVisible" title="已采点位与离线待传队列" direction="btt" size="78%">
      <div class="m-form-scroll">
        <div v-if="totalPending > 0" class="m-pending-banner">
          <span>本地离线缓存：{{ offlineState.recordPendingCount }} 条点位 + {{ offlineState.photoPendingCount }} 张照片</span>
          <el-button type="primary" size="small" :loading="syncing" @click="handleManualSync">一键同步</el-button>
        </div>

        <el-tabs v-model="listTab">
          <el-tab-pane :label="`灯杆 (${combinedPoles.length})`" name="poles">
            <div v-for="p in combinedPoles.slice(0, 200)" :key="p.clientUuid" class="m-rec-card">
              <div class="m-rec-head">
                <strong>{{ p.roadName }} · {{ p.poleNo || '未编杆号' }}</strong>
                <div style="display: flex; gap: 4px">
                  <el-tag v-if="p._offline" size="small" type="warning">待同步</el-tag>
                  <el-tag v-else-if="p.auditStatus === 'APPROVED'" size="small" type="success">已审核</el-tag>
                  <el-tag size="small">{{ optionLabel(LAMP_TYPE_OPTIONS, p.lampType) }}</el-tag>
                </div>
              </div>
              <div class="m-rec-sub">
                主灯 {{ p.mainHeadCount }}×{{ p.mainPowerW }}W · {{ p.poleHeightBand }} · {{ optionLabel(LAMP_STATUS_OPTIONS, p.lampStatus) }}
                <span v-if="p.surveyorName"> · {{ p.surveyorName }}</span>
              </div>
              <div v-if="canModifyRecord(p)" class="m-rec-actions">
                <el-button link type="primary" size="small" @click="openPoleDrawer(p, true)">编辑</el-button>
                <el-button link type="danger" size="small" @click="handleDeleteRecord('POLE', p)">删除</el-button>
              </div>
            </div>
          </el-tab-pane>
          <el-tab-pane :label="`配电箱 (${combinedCabinets.length})`" name="cabinets">
            <div v-for="c in combinedCabinets" :key="c.clientUuid" class="m-rec-card">
              <div class="m-rec-head">
                <strong>{{ c.tempCode }} · {{ c.roadName }}</strong>
                <el-tag v-if="c._offline" size="small" type="warning">待同步</el-tag>
                <el-tag v-else-if="c.auditStatus === 'APPROVED'" size="small" type="success">已审核</el-tag>
              </div>
              <div class="m-rec-sub">
                {{ c.district || '未分片区' }} · 回路 {{ c.loopCount ?? '-' }} · 估带 {{ c.estLampCount ?? '-' }} 灯
              </div>
              <div v-if="canModifyRecord(c)" class="m-rec-actions">
                <el-button link type="primary" size="small" @click="openCabinetDrawer(c)">编辑</el-button>
                <el-button link type="danger" size="small" @click="handleDeleteRecord('CABINET', c)">删除</el-button>
              </div>
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, nextTick, onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import Supercluster from 'supercluster'
import { streetlightApi, publicStreetlightShareApi } from '@/api/streetlight'
import { mapConfigApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { loadAmapSdk } from '@/utils/amapLoader'
import { gcj02ToWgs84Exact, wgs84ToGcj02 } from '@/utils/coordTransform'
import { compressAndWatermarkPhoto } from '@/utils/streetlightPhotoUtils'
import {
  getOrCreateDeviceId,
  getSavedSurveyorName,
  saveSurveyorName,
  saveDraft,
  loadDraft,
  clearDraft,
  queueCabinetOffline,
  queueRoadOffline,
  queuePoleOffline,
  queuePhotoOffline,
  getOfflineState,
  deleteOfflineRecord,
  syncOfflineQueue
} from '@/utils/streetlightDb'
import {
  LAMP_TYPE_OPTIONS,
  FIXTURE_STYLE_OPTIONS,
  HEIGHT_BAND_OPTIONS,
  LAMP_STATUS_OPTIONS,
  POLE_ISSUE_OPTIONS,
  POWER_MODE_OPTIONS,
  SOCKET_TYPE_OPTIONS,
  LED_DIMMING_OPTIONS,
  POLE_MATERIAL_OPTIONS,
  ACCESS_DOOR_OPTIONS,
  TREE_OCCLUSION_OPTIONS,
  ATTACHMENT_OPTIONS,
  PHASE_TYPE_OPTIONS,
  CONTROL_MODE_OPTIONS,
  SPACE_STATUS_OPTIONS,
  CABINET_OWNERSHIP_OPTIONS,
  SCHEDULE_OPTIONS,
  MIXED_LOAD_OPTIONS,
  ROAD_GRADE_OPTIONS,
  LIFT_TRUCK_OPTIONS,
  LAYOUT_TYPE_OPTIONS,
  PLANNED_STRATEGY_OPTIONS,
  CABINET_PHOTO_TAGS,
  POLE_PHOTO_TAGS,
  optionLabel,
  incrementCodeSuffix,
  defaultLampStatusForClock,
  parseJsonListSafe,
  stringifyJsonList,
  generateClientUuid
} from '@/utils/streetlightFieldUtils'

const route = useRoute()
const projectStore = useProjectStore()
const authStore = useAuthStore()

const shareToken = computed(() => String(route.params.token || '').trim())
const isShareMode = computed(() => Boolean(shareToken.value))
const scopeKey = computed(() =>
  isShareMode.value ? `share:${shareToken.value}` : `proj:${projectMeta.projectId || projectStore.currentProjectId || 1}`
)

const isOnline = ref(typeof navigator !== 'undefined' ? navigator.onLine : true)
const fatalError = ref('')
const syncing = ref(false)
const submitting = ref(false)
const locating = ref(false)

const deviceId = ref('')
const surveyorName = ref('')
const tempSurveyorName = ref('')
const surveyorDialogVisible = ref(false)

const projectMeta = reactive({ projectId: null, projectName: '', longitude: 116.397128, latitude: 39.916527 })
const shareMeta = reactive({ shareName: '', defaultDistrict: '', allowUpload: true, remark: '' })

const serverCabinets = ref([])
const serverRoads = ref([])
const serverPoles = ref([])
const offlineState = reactive({
  cabinets: [],
  roads: [],
  poles: [],
  photos: [],
  recordPendingCount: 0,
  photoPendingCount: 0
})

const totalPending = computed(() => offlineState.recordPendingCount + offlineState.photoPendingCount)

// 合并云端与本地待同步点位（本地同 clientUuid 优先覆盖显示）
const mergeRecords = (serverList, offlineList) => {
  const map = new Map()
  for (const item of serverList || []) {
    map.set(item.clientUuid, { ...item, _offline: false })
  }
  for (const item of offlineList || []) {
    map.set(item.clientUuid, { ...item, _offline: true })
  }
  return Array.from(map.values())
}

const combinedCabinets = computed(() => mergeRecords(serverCabinets.value, offlineState.cabinets))
const combinedRoads = computed(() => mergeRecords(serverRoads.value, offlineState.roads))
const combinedPoles = computed(() => mergeRecords(serverPoles.value, offlineState.poles))

const activeRoadUuid = ref('')
const activeRoad = computed(() => combinedRoads.value.find((r) => r.clientUuid === activeRoadUuid.value) || null)

const currentCoords = reactive({ lng: 116.397128, lat: 39.916527, accuracy: null, isAdjusted: 0 })

// 地图相关
const mapContainerRef = ref(null)
const mapReady = ref(false)
const mapFallbackReason = ref('正在初始化地图...')
const httpGeoHint = ref('')
const mapSearchText = ref('')
const searchingPlace = ref(false)
let amapInstance = null
let amapMarkers = []

// 抽屉与表单状态
const poleDrawerVisible = ref(false)
const poleModeSwitch = ref('SINGLE')
const hasSubHead = ref(false)
const poleAdvancedPanels = ref([])
const poleIssuesArr = ref([])
const poleAttachArr = ref([])
const lastSavedPoleTemplate = ref(null)

const poleForm = reactive({
  editing: false,
  clientUuid: '',
  roadUuid: '',
  cabinetUuid: '',
  district: '',
  roadName: '',
  poleNo: '',
  existingCode: '',
  pointRole: 'SINGLE',
  repPoleCount: 1,
  fixtureStyle: 'STANDARD_ARM',
  lampType: 'HPS',
  mainHeadCount: 1,
  mainPowerW: 250,
  subHeadCount: 0,
  subPowerW: 0,
  ledDimmingCap: 'UNKNOWN',
  powerMode: 'UNKNOWN',
  socketType: 'NONE',
  poleMaterial: 'STEEL',
  poleHeightBand: '10M',
  accessDoorStatus: 'GOOD',
  hasPoleBreaker: null,
  treeOcclusion: 'NONE',
  lampStatus: 'UNKNOWN',
  longitude: 116.397128,
  latitude: 39.916527,
  gpsAccuracy: null,
  isCoordAdjusted: 0,
  needMapFix: 0,
  remark: ''
})

const cabinetDrawerVisible = ref(false)
const cabAdvancedPanels = ref([])
const cabMixedArr = ref([])
const cabinetForm = reactive({
  editing: false,
  clientUuid: '',
  tempCode: '',
  existingCode: '',
  district: '',
  roadName: '',
  cabinetOwnership: 'UNKNOWN',
  phaseType: '3P',
  mainBreakerAmp: null,
  ctRatio: 'UNKNOWN',
  loopCount: 4,
  contactorSpec: '',
  controlMode: 'TIMER',
  currentSchedule: 'UNKNOWN',
  meterAccountNo: '',
  meterAssetNo: '',
  hasRcd: null,
  spaceStatus: 'ENOUGH',
  signalLevel: 3,
  hasMixedLoad: 0,
  estLampCount: null,
  longitude: 116.397128,
  latitude: 39.916527,
  gpsAccuracy: null,
  isCoordAdjusted: 0,
  needMapFix: 0,
  remark: ''
})

const roadDrawerVisible = ref(false)
const showNewRoadForm = ref(false)
const roadAdvancedPanels = ref([])
const roadForm = reactive({
  clientUuid: '',
  district: '',
  roadName: '',
  roadGrade: 'SECONDARY',
  defaultCabinetUuid: '',
  surveyGranularity: 'FULL',
  estPoleCount: null,
  roadWidth: null,
  poleSpacing: null,
  layoutType: 'DOUBLE_SYM',
  typicalFixtureStyle: 'STANDARD_ARM',
  armDiameterMm: null,
  mountType: 'SIDE',
  ledDimmingCap: 'UNKNOWN',
  ballastType: 'UNKNOWN',
  liftTruckAccess: 'EASY',
  plannedStrategy: 'TBD'
})

const listDrawerVisible = ref(false)
const listTab = ref('poles')
const activePhotoThumbs = ref([])

const fmtCoord = (v) => (Number.isFinite(Number(v)) ? Number(v).toFixed(6) : '-')

const toggleArrayItem = (arr, val) => {
  const idx = arr.indexOf(val)
  if (idx >= 0) arr.splice(idx, 1)
  else arr.push(val)
}

const canModifyRecord = (rec) => {
  if (!rec) return false
  if (rec._offline) return true
  if (rec.auditStatus === 'APPROVED') return false
  if (!isShareMode.value) return true
  if (rec.createDeviceId && deviceId.value) {
    return rec.createDeviceId === deviceId.value
  }
  return !rec.surveyorName || rec.surveyorName === surveyorName.value
}

const refreshOfflineState = async () => {
  const st = await getOfflineState(scopeKey.value)
  offlineState.cabinets = st.cabinets
  offlineState.roads = st.roads
  offlineState.poles = st.poles
  offlineState.photos = st.photos
  offlineState.recordPendingCount = st.recordPendingCount
  offlineState.photoPendingCount = st.photoPendingCount
  renderMapMarkers()
}

const countFormPhotos = (targetUuid, tag) => {
  return offlineState.photos.filter((p) => p.targetUuid === targetUuid && (!tag || p.photoTag === tag)).length
}

const rebuildThumbsForTarget = (targetUuid) => {
  activePhotoThumbs.value.forEach((t) => URL.revokeObjectURL(t.url))
  activePhotoThumbs.value = offlineState.photos
    .filter((p) => p.targetUuid === targetUuid && p.blob)
    .map((p) => ({
      fileUuid: p.fileUuid,
      tagLabel: optionLabel([...CABINET_PHOTO_TAGS, ...POLE_PHOTO_TAGS], p.photoTag, p.photoTag),
      url: URL.createObjectURL(p.blob)
    }))
}

const handlePickPhoto = async (ev, targetType, formObj, photoTag, tagLabel) => {
  const file = ev.target?.files?.[0]
  ev.target.value = ''
  if (!file) return
  if (isShareMode.value && !shareMeta.allowUpload) {
    ElMessage.warning('管理员未开启当前二维码的照片上传权限')
    return
  }
  try {
    const code = targetType === 'CABINET' ? formObj.tempCode || 'CAB' : formObj.poleNo || 'POLE'
    const compressed = await compressAndWatermarkPhoto(file, {
      roadName: formObj.roadName || activeRoad.value?.roadName || '',
      code,
      photoTag,
      tagLabel,
      longitude: formObj.longitude,
      latitude: formObj.latitude,
      surveyorName: surveyorName.value
    })
    await queuePhotoOffline(scopeKey.value, {
      targetType,
      targetUuid: formObj.clientUuid,
      photoTag,
      fileName: compressed.fileName,
      blob: compressed.blob
    })
    await refreshOfflineState()
    rebuildThumbsForTarget(formObj.clientUuid)
    ElMessage.success(`照片已压缩打水印 (${Math.round(compressed.size / 1024)} KB)`)
  } catch (e) {
    ElMessage.error('照片处理失败：' + (e?.message || '未知错误'))
  }
}

const isBrowserSecureContext = () => {
  if (typeof window === 'undefined') return true
  if (window.isSecureContext) return true
  const h = window.location?.hostname || ''
  return h === 'localhost' || h === '127.0.0.1' || h === '[::1]'
}

const fallbackCityLocate = (silent = true) => {
  if (!amapInstance || !window.AMap) return
  window.AMap.plugin('AMap.CitySearch', () => {
    try {
      const cs = new window.AMap.CitySearch()
      cs.getLocalCity((status, result) => {
        if (status === 'complete' && result?.bounds) {
          amapInstance.setBounds(result.bounds)
          const center = amapInstance.getCenter()
          if (center) {
            const [wLng, wLat] = gcj02ToWgs84Exact(center.getLng(), center.getLat())
            currentCoords.lng = Number(wLng.toFixed(6))
            currentCoords.lat = Number(wLat.toFixed(6))
            currentCoords.isAdjusted = 1
          }
          if (!silent) {
            ElMessage.info(`已通过 IP 定位至 ${result.city || '当前城市'}，请拖动地图红圈精准落点`)
          }
        }
      })
    } catch (_) {}
  })
}

const searchMapPlace = () => {
  const kw = mapSearchText.value.trim()
  if (!kw) return
  if (!amapInstance || !window.AMap) {
    ElMessage.warning('地图尚未加载完成，无法搜索地点')
    return
  }
  searchingPlace.value = true
  window.AMap.plugin('AMap.PlaceSearch', () => {
    try {
      const ps = new window.AMap.PlaceSearch({ pageSize: 1 })
      ps.search(kw, (status, result) => {
        searchingPlace.value = false
        const poi = result?.poiList?.pois?.[0]
        if (status === 'complete' && poi?.location) {
          const gLng = poi.location.getLng ? poi.location.getLng() : poi.location.lng
          const gLat = poi.location.getLat ? poi.location.getLat() : poi.location.lat
          amapInstance.setZoomAndCenter(17, [gLng, gLat])
          const [wLng, wLat] = gcj02ToWgs84Exact(gLng, gLat)
          currentCoords.lng = Number(wLng.toFixed(6))
          currentCoords.lat = Number(wLat.toFixed(6))
          currentCoords.isAdjusted = 1
          ElMessage.success(`已定位至：${poi.name}，可微调地图中心红圈`)
        } else {
          ElMessage.warning(`未找到“${kw}”，请尝试输入城市+道路名`)
        }
      })
    } catch (_) {
      searchingPlace.value = false
    }
  })
}

const locateGps = (opts = null) => {
  const silentIfInsecure = Boolean(opts && opts.silentIfInsecure)
  if (!isBrowserSecureContext()) {
    httpGeoHint.value = '当前为 HTTP 地址，手机浏览器已禁用 GPS（上线配 HTTPS 域名即可自动定位）；可搜路名或拖动地图中心红圈落点。'
    fallbackCityLocate(silentIfInsecure)
    if (!silentIfInsecure) {
      ElMessage.warning('HTTP 地址下浏览器禁止调用 GPS，请改用 HTTPS 域名或 localhost；当前可搜路名或拖动地图选点')
    }
    return Promise.resolve(null)
  }
  httpGeoHint.value = ''
  if (typeof navigator === 'undefined' || !navigator.geolocation) {
    ElMessage.warning('当前浏览器不支持 GPS 定位，请在地图上手动微调落点')
    return Promise.resolve(null)
  }
  locating.value = true
  return new Promise((resolve) => {
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        locating.value = false
        const wgsLng = Number(pos.coords.longitude.toFixed(6))
        const wgsLat = Number(pos.coords.latitude.toFixed(6))
        const acc = pos.coords.accuracy ? Number(pos.coords.accuracy.toFixed(1)) : null
        currentCoords.lng = wgsLng
        currentCoords.lat = wgsLat
        currentCoords.accuracy = acc
        currentCoords.isAdjusted = 0
        if (amapInstance) {
          const [gcjLng, gcjLat] = wgs84ToGcj02(wgsLng, wgsLat)
          amapInstance.setZoomAndCenter(17, [gcjLng, gcjLat])
        }
        ElMessage.success(`定位成功（精度 ±${Math.round(pos.coords.accuracy || 0)}m）`)
        resolve({ lng: wgsLng, lat: wgsLat, accuracy: acc, isAdjusted: 0 })
      },
      (err) => {
        locating.value = false
        const rawMsg = err?.message || ''
        const friendly = /secure origins/i.test(rawMsg)
          ? '当前为 HTTP 非安全地址，浏览器禁止 GPS 定位，请配置 HTTPS 域名'
          : err?.code === 1
            ? '未授予定位权限，请在手机/微信设置中允许位置访问'
            : err?.code === 3
              ? 'GPS 搜星超时，请移步室外开阔处重试'
              : rawMsg || '定位服务暂不可用'
        ElMessage.warning(`${friendly}，当前可搜路名或拖动地图选点`)
        fallbackCityLocate(true)
        resolve(null)
      },
      { enableHighAccuracy: true, timeout: 10000, maximumAge: 5000 }
    )
  })
}

const refreshFormCoord = async (targetForm) => {
  const fresh = await locateGps()
  const src = fresh || currentCoords
  targetForm.longitude = src.lng
  targetForm.latitude = src.lat
  targetForm.gpsAccuracy = src.accuracy
  targetForm.isCoordAdjusted = src.isAdjusted
  targetForm.needMapFix = mapReady.value ? 0 : 1
}

const initAmap = async (mapConfig) => {
  if (!isOnline.value) {
    mapReady.value = false
    mapFallbackReason.value = '当前处于无网环境，已切换至离线盲采模式'
    return
  }
  const key = mapConfig?.amapKey || ''
  const sec = mapConfig?.amapSecurityCode || ''
  if (!key || mapConfig?.configured === false) {
    mapReady.value = false
    mapFallbackReason.value = '系统尚未配置高德地图 Key，已自动切至坐标盲采模式（可在运维管理-地图管理配置）'
    return
  }
  try {
    const AMap = await loadAmapSdk(key, sec)
    mapReady.value = true
    await nextTick()
    if (!mapContainerRef.value) {
      mapReady.value = false
      return
    }
    const [initGcjLng, initGcjLat] = wgs84ToGcj02(currentCoords.lng, currentCoords.lat)
    amapInstance = new AMap.Map(mapContainerRef.value, {
      zoom: 16,
      center: [initGcjLng, initGcjLat],
      viewMode: '2D',
      resizeEnable: true
    })
    amapInstance.on('moveend', () => {
      const center = amapInstance.getCenter()
      if (center) {
        const [wLng, wLat] = gcj02ToWgs84Exact(center.getLng(), center.getLat())
        currentCoords.lng = Number(wLng.toFixed(6))
        currentCoords.lat = Number(wLat.toFixed(6))
        currentCoords.isAdjusted = 1
      }
      renderMapMarkers()
    })
    amapInstance.on('zoomend', () => renderMapMarkers())
    renderMapMarkers()
  } catch (e) {
    mapReady.value = false
    mapFallbackReason.value = e?.message || '高德底图加载失败，已切换至离线盲采模式'
  }
}

const renderMapMarkers = () => {
  if (!amapInstance || !window.AMap) return
  if (amapMarkers.length > 0) {
    amapInstance.remove(amapMarkers)
    amapMarkers = []
  }
  const AMap = window.AMap
  const bounds = amapInstance.getBounds()
  const zoom = Math.round(amapInstance.getZoom() || 16)

  // 配电箱直接蓝色方块绘制
  for (const c of combinedCabinets.value) {
    if (!Number.isFinite(Number(c.longitude)) || !Number.isFinite(Number(c.latitude))) continue
    const [gLng, gLat] = wgs84ToGcj02(c.longitude, c.latitude)
    const content = `<div style="width:16px;height:16px;background:${c._offline ? '#f97316' : '#2563eb'};border:2px solid #fff;border-radius:3px;box-shadow:0 1px 4px rgba(0,0,0,.45);"></div>`
    const m = new AMap.Marker({ position: [gLng, gLat], content, offset: new AMap.Pixel(-8, -8), title: c.tempCode })
    m.on('click', () => openCabinetDrawer(c))
    amapMarkers.push(m)
  }

  // 灯杆使用 Supercluster 聚合（4,000+ 点流畅渲染）
  const features = combinedPoles.value
    .filter((p) => Number.isFinite(Number(p.longitude)) && Number.isFinite(Number(p.latitude)))
    .map((p) => ({
      type: 'Feature',
      geometry: { type: 'Point', coordinates: [Number(p.longitude), Number(p.latitude)] },
      properties: { pole: p }
    }))

  if (features.length > 0) {
    const cluster = new Supercluster({ radius: 48, maxZoom: 17 })
    cluster.load(features)
    let bbox = [-180, -85, 180, 85]
    if (bounds) {
      const sw = bounds.getSouthWest()
      const ne = bounds.getNorthEast()
      const [wMinLng, wMinLat] = gcj02ToWgs84Exact(sw.getLng(), sw.getLat())
      const [wMaxLng, wMaxLat] = gcj02ToWgs84Exact(ne.getLng(), ne.getLat())
      bbox = [wMinLng - 0.01, wMinLat - 0.01, wMaxLng + 0.01, wMaxLat + 0.01]
    }
    const items = cluster.getClusters(bbox, zoom)
    for (const item of items) {
      const [wLng, wLat] = item.geometry.coordinates
      const [gLng, gLat] = wgs84ToGcj02(wLng, wLat)
      if (item.properties.cluster) {
        const cnt = item.properties.point_count
        const content = `<div style="min-width:28px;height:28px;padding:0 6px;border-radius:14px;background:#f59e0b;color:#fff;font-weight:700;font-size:12px;display:flex;align-items:center;justify-content:center;border:2px solid #fff;box-shadow:0 2px 6px rgba(0,0,0,.35);">${cnt}</div>`
        const m = new AMap.Marker({ position: [gLng, gLat], content, offset: new AMap.Pixel(-14, -14) })
        m.on('click', () => amapInstance.setZoomAndCenter(Math.min(18, zoom + 2), [gLng, gLat]))
        amapMarkers.push(m)
      } else {
        const p = item.properties.pole
        const isFault = ['OFF', 'FLICKER', 'MISSING_HEAD'].includes(p.lampStatus) || parseJsonListSafe(p.poleIssuesJson).length > 0
        const bg = p._offline ? '#fb923c' : isFault ? '#ef4444' : '#facc15'
        const border = p.needMapFix ? '2px dashed #ea580c' : '2px solid #0f172a'
        const content = `<div style="width:13px;height:13px;border-radius:50%;background:${bg};border:${border};box-shadow:0 1px 3px rgba(0,0,0,.4);"></div>`
        const m = new AMap.Marker({ position: [gLng, gLat], content, offset: new AMap.Pixel(-6, -6), title: p.poleNo })
        m.on('click', () => openPoleDrawer(p, true))
        amapMarkers.push(m)
      }
    }
  }

  if (amapMarkers.length > 0) {
    amapInstance.add(amapMarkers)
  }
}

const openPoleDrawer = async (existing = null, isEdit = false) => {
  poleAdvancedPanels.value = []
  if (isEdit && existing) {
    poleForm.editing = true
    Object.assign(poleForm, {
      clientUuid: existing.clientUuid,
      roadUuid: existing.roadUuid || '',
      cabinetUuid: existing.cabinetUuid || '',
      district: existing.district || shareMeta.defaultDistrict || '',
      roadName: existing.roadName || '',
      poleNo: existing.poleNo || '',
      existingCode: existing.existingCode || '',
      pointRole: existing.pointRole || 'SINGLE',
      repPoleCount: existing.repPoleCount ?? 1,
      fixtureStyle: existing.fixtureStyle || 'STANDARD_ARM',
      lampType: existing.lampType || 'HPS',
      mainHeadCount: existing.mainHeadCount ?? 1,
      mainPowerW: existing.mainPowerW ?? 250,
      subHeadCount: existing.subHeadCount ?? 0,
      subPowerW: existing.subPowerW ?? 0,
      ledDimmingCap: existing.ledDimmingCap || 'UNKNOWN',
      powerMode: existing.powerMode || 'UNKNOWN',
      socketType: existing.socketType || 'NONE',
      poleMaterial: existing.poleMaterial || 'STEEL',
      poleHeightBand: existing.poleHeightBand || '10M',
      accessDoorStatus: existing.accessDoorStatus || 'GOOD',
      hasPoleBreaker: existing.hasPoleBreaker ?? null,
      treeOcclusion: existing.treeOcclusion || 'NONE',
      lampStatus: existing.lampStatus || defaultLampStatusForClock(),
      longitude: existing.longitude != null && existing.longitude !== '' ? Number(existing.longitude) : currentCoords.lng,
      latitude: existing.latitude != null && existing.latitude !== '' ? Number(existing.latitude) : currentCoords.lat,
      gpsAccuracy: existing.gpsAccuracy,
      isCoordAdjusted: existing.isCoordAdjusted || 0,
      needMapFix: existing.needMapFix || 0,
      remark: existing.remark || ''
    })
    poleModeSwitch.value = poleForm.pointRole === 'SINGLE' ? 'SINGLE' : 'SAMPLE'
    hasSubHead.value = poleForm.subHeadCount > 0
    poleIssuesArr.value = parseJsonListSafe(existing.poleIssuesJson)
    poleAttachArr.value = parseJsonListSafe(existing.attachmentsJson)
  } else {
    const draft = await loadDraft(scopeKey.value, 'pole')
    const base = draft || lastSavedPoleTemplate.value
    const road = activeRoad.value
    poleForm.editing = false
    poleForm.clientUuid = draft?.clientUuid || generateClientUuid()
    poleForm.roadUuid = road?.clientUuid || base?.roadUuid || ''
    poleForm.cabinetUuid = road?.defaultCabinetUuid || base?.cabinetUuid || ''
    poleForm.district = road?.district || base?.district || shareMeta.defaultDistrict || ''
    poleForm.roadName = road?.roadName || base?.roadName || ''
    poleForm.poleNo = draft?.poleNo || (base?.poleNo ? incrementCodeSuffix(base.poleNo) : 'P-001')
    poleForm.existingCode = draft?.existingCode || ''
    poleForm.pointRole = base?.pointRole || (road?.surveyGranularity === 'SAMPLE' ? 'TYPICAL' : 'SINGLE')
    poleForm.repPoleCount = poleForm.pointRole === 'SINGLE' ? 1 : (base?.repPoleCount ?? 1)
    poleForm.fixtureStyle = road?.typicalFixtureStyle || base?.fixtureStyle || 'STANDARD_ARM'
    poleForm.lampType = base?.lampType || 'HPS'
    poleForm.mainHeadCount = base?.mainHeadCount ?? 1
    poleForm.mainPowerW = base?.mainPowerW ?? 250
    poleForm.subHeadCount = base?.subHeadCount ?? 0
    poleForm.subPowerW = base?.subPowerW ?? 0
    poleForm.ledDimmingCap = road?.ledDimmingCap || base?.ledDimmingCap || 'UNKNOWN'
    poleForm.powerMode = base?.powerMode || 'UNKNOWN'
    poleForm.socketType = base?.socketType || 'NONE'
    poleForm.poleMaterial = base?.poleMaterial || 'STEEL'
    poleForm.poleHeightBand = base?.poleHeightBand || '10M'
    poleForm.accessDoorStatus = base?.accessDoorStatus || 'GOOD'
    poleForm.hasPoleBreaker = base?.hasPoleBreaker ?? null
    poleForm.treeOcclusion = 'NONE'
    poleForm.lampStatus = defaultLampStatusForClock()
    poleForm.longitude = currentCoords.lng
    poleForm.latitude = currentCoords.lat
    poleForm.gpsAccuracy = currentCoords.accuracy
    poleForm.isCoordAdjusted = currentCoords.isAdjusted
    poleForm.needMapFix = mapReady.value ? 0 : 1
    poleForm.remark = draft?.remark || ''

    poleModeSwitch.value = poleForm.pointRole === 'SINGLE' ? 'SINGLE' : 'SAMPLE'
    hasSubHead.value = poleForm.subHeadCount > 0
    poleIssuesArr.value = []
    poleAttachArr.value = []
  }
  rebuildThumbsForTarget(poleForm.clientUuid)
  poleDrawerVisible.value = true
}

const onPoleModeSwitchChange = (val) => {
  if (val === 'SINGLE') {
    poleForm.pointRole = 'SINGLE'
    poleForm.repPoleCount = 1
  } else {
    poleForm.pointRole = 'TYPICAL'
    poleForm.repPoleCount = Math.max(1, poleForm.repPoleCount || 10)
  }
}

const onSampleRoleChange = (role) => {
  if (role === 'BOUNDARY') poleForm.repPoleCount = 0
  else if (role === 'SPECIAL_FAULT') poleForm.repPoleCount = 0
  else if (!poleForm.repPoleCount) poleForm.repPoleCount = 10
}

const submitPole = async (continueNext) => {
  if (!poleForm.roadName.trim()) {
    ElMessage.warning('请填写所属道路名称')
    return
  }
  submitting.value = true
  try {
    const payload = {
      ...poleForm,
      subHeadCount: hasSubHead.value ? Math.max(1, poleForm.subHeadCount || 1) : 0,
      subPowerW: hasSubHead.value ? Math.max(0, poleForm.subPowerW || 0) : 0,
      poleIssuesJson: stringifyJsonList(poleIssuesArr.value),
      attachmentsJson: stringifyJsonList(poleAttachArr.value),
      surveyorName: surveyorName.value,
      createDeviceId: deviceId.value
    }
    delete payload.editing
    await queuePoleOffline(scopeKey.value, payload)
    await clearDraft(scopeKey.value, 'pole')
    lastSavedPoleTemplate.value = { ...payload }
    await refreshOfflineState()

    if (isOnline.value) {
      syncNowSilent()
    }
    if (continueNext) {
      ElMessage.success(`已保存 ${payload.poleNo || '灯杆'}，自动切至下一杆`)
      await openPoleDrawer(null, false)
    } else {
      ElMessage.success('灯杆已保存')
      poleDrawerVisible.value = false
    }
  } finally {
    submitting.value = false
  }
}

const openCabinetDrawer = (existing = null) => {
  cabAdvancedPanels.value = []
  if (existing) {
    cabinetForm.editing = true
    Object.assign(cabinetForm, {
      clientUuid: existing.clientUuid || generateClientUuid(),
      tempCode: existing.tempCode || '',
      existingCode: existing.existingCode || '',
      district: existing.district || shareMeta.defaultDistrict || '',
      roadName: existing.roadName || '',
      cabinetOwnership: existing.cabinetOwnership || 'UNKNOWN',
      phaseType: existing.phaseType || '3P',
      mainBreakerAmp: existing.mainBreakerAmp ?? null,
      ctRatio: existing.ctRatio || 'UNKNOWN',
      loopCount: existing.loopCount ?? 4,
      contactorSpec: existing.contactorSpec || '',
      controlMode: existing.controlMode || 'TIMER',
      currentSchedule: existing.currentSchedule || 'UNKNOWN',
      meterAccountNo: existing.meterAccountNo || '',
      meterAssetNo: existing.meterAssetNo || '',
      hasRcd: existing.hasRcd ?? null,
      spaceStatus: existing.spaceStatus || 'ENOUGH',
      signalLevel: existing.signalLevel ?? 3,
      hasMixedLoad: existing.hasMixedLoad ?? 0,
      estLampCount: existing.estLampCount ?? null,
      longitude: existing.longitude != null && existing.longitude !== '' ? Number(existing.longitude) : currentCoords.lng,
      latitude: existing.latitude != null && existing.latitude !== '' ? Number(existing.latitude) : currentCoords.lat,
      gpsAccuracy: existing.gpsAccuracy ?? null,
      isCoordAdjusted: existing.isCoordAdjusted || 0,
      needMapFix: existing.needMapFix || 0,
      remark: existing.remark || ''
    })
    cabMixedArr.value = parseJsonListSafe(existing.mixedLoadTypesJson)
  } else {
    cabinetForm.editing = false
    cabinetForm.clientUuid = generateClientUuid()
    cabinetForm.tempCode = ''
    cabinetForm.existingCode = ''
    cabinetForm.district = activeRoad.value?.district || shareMeta.defaultDistrict || ''
    cabinetForm.roadName = activeRoad.value?.roadName || ''
    cabinetForm.cabinetOwnership = 'UNKNOWN'
    cabinetForm.phaseType = '3P'
    cabinetForm.mainBreakerAmp = null
    cabinetForm.ctRatio = 'UNKNOWN'
    cabinetForm.loopCount = 4
    cabinetForm.contactorSpec = ''
    cabinetForm.controlMode = 'TIMER'
    cabinetForm.currentSchedule = 'UNKNOWN'
    cabinetForm.meterAccountNo = ''
    cabinetForm.meterAssetNo = ''
    cabinetForm.hasRcd = null
    cabinetForm.spaceStatus = 'ENOUGH'
    cabinetForm.signalLevel = 3
    cabinetForm.hasMixedLoad = 0
    cabinetForm.estLampCount = null
    cabinetForm.longitude = currentCoords.lng
    cabinetForm.latitude = currentCoords.lat
    cabinetForm.gpsAccuracy = currentCoords.accuracy
    cabinetForm.isCoordAdjusted = currentCoords.isAdjusted
    cabinetForm.needMapFix = mapReady.value ? 0 : 1
    cabinetForm.remark = ''
    cabMixedArr.value = []
  }
  rebuildThumbsForTarget(cabinetForm.clientUuid)
  cabinetDrawerVisible.value = true
}

const submitCabinet = async () => {
  if (!cabinetForm.roadName.trim()) {
    ElMessage.warning('请填写配电箱所在道路/路口')
    return
  }
  submitting.value = true
  try {
    const payload = {
      ...cabinetForm,
      mixedLoadTypesJson: cabinetForm.hasMixedLoad === 1 ? stringifyJsonList(cabMixedArr.value) : '[]',
      surveyorName: surveyorName.value,
      createDeviceId: deviceId.value
    }
    delete payload.editing
    await queueCabinetOffline(scopeKey.value, payload)
    await refreshOfflineState()
    if (isOnline.value) {
      syncNowSilent()
    }
    ElMessage.success('配电控制柜已保存')
    cabinetDrawerVisible.value = false
  } finally {
    submitting.value = false
  }
}

const openRoadSelector = () => {
  roadForm.district = shareMeta.defaultDistrict || ''
  roadDrawerVisible.value = true
}

const submitRoad = async () => {
  if (!roadForm.roadName.trim()) {
    ElMessage.warning('请填写道路名称')
    return
  }
  const payload = {
    ...roadForm,
    clientUuid: generateClientUuid(),
    surveyorName: surveyorName.value,
    createDeviceId: deviceId.value
  }
  await queueRoadOffline(scopeKey.value, payload)
  activeRoadUuid.value = payload.clientUuid
  showNewRoadForm.value = false
  roadForm.roadName = ''
  await refreshOfflineState()
  if (isOnline.value) syncNowSilent()
  ElMessage.success(`已切换当前工作路段：${payload.roadName}`)
  roadDrawerVisible.value = false
}

const selectActiveRoad = (r) => {
  activeRoadUuid.value = r.clientUuid
  roadDrawerVisible.value = false
  ElMessage.success(`已切换当前路段：${r.roadName}`)
}

const openListDrawer = () => {
  listDrawerVisible.value = true
}

const handleDeleteRecord = async (targetType, rec) => {
  try {
    await ElMessageBox.confirm('确认删除该条普查记录？', '删除确认', { type: 'warning' })
  } catch {
    return
  }
  if (rec._offline) {
    await deleteOfflineRecord(targetType, rec.clientUuid)
    await refreshOfflineState()
    ElMessage.success('已从本地离线队列移除')
    return
  }
  if (isShareMode.value) {
    await publicStreetlightShareApi.deleteRecord(shareToken.value, targetType, rec.clientUuid, surveyorName.value, deviceId.value)
  } else {
    const id = targetType === 'CABINET' ? rec.cabinetId : targetType === 'ROAD' ? rec.roadId : rec.poleId
    await streetlightApi.deleteRecord(targetType, id, projectMeta.projectId)
  }
  ElMessage.success('记录已删除')
  await refreshServerSnapshot()
}

const performSync = async (silent = false) => {
  if (syncing.value || !isOnline.value) return
  if (totalPending.value === 0) {
    if (!silent) {
      await refreshServerSnapshot()
      ElMessage.success('云端与本地数据已是最新')
    }
    return
  }
  syncing.value = true
  try {
    const res = await syncOfflineQueue(scopeKey.value, {
      syncBatchFn: (payload) =>
        isShareMode.value
          ? publicStreetlightShareApi.syncBatch(shareToken.value, {
              ...payload,
              surveyorName: surveyorName.value,
              deviceId: deviceId.value
            })
          : streetlightApi.syncBatch({ ...payload, projectId: projectMeta.projectId }),
      uploadPhotoFn: (ph) =>
        isShareMode.value
          ? publicStreetlightShareApi.uploadPhoto(shareToken.value, {
              ...ph,
              surveyorName: surveyorName.value,
              deviceId: deviceId.value
            })
          : streetlightApi.uploadPhoto(projectMeta.projectId, ph)
    })
    await refreshOfflineState()
    await refreshServerSnapshot()
    if (res.failures.length > 0) {
      ElMessage.warning(`部分同步失败：${res.failures[0]}`)
    } else if (!silent) {
      ElMessage.success(`同步成功：${res.syncedRecords} 条点位，${res.syncedPhotos} 张照片`)
    }
  } finally {
    syncing.value = false
  }
}

const handleManualSync = () => performSync(false)
const syncNowSilent = () => performSync(true)

const confirmSurveyorName = async () => {
  if (!tempSurveyorName.value.trim()) {
    ElMessage.warning('请输入您的姓名')
    return
  }
  surveyorName.value = await saveSurveyorName(tempSurveyorName.value)
  surveyorDialogVisible.value = false
}

const refreshServerSnapshot = async () => {
  if (!isOnline.value) return
  if (isShareMode.value) {
    const res = await publicStreetlightShareApi.getBootstrap(shareToken.value)
    const d = res?.data || {}
    Object.assign(projectMeta, d.project || {})
    Object.assign(shareMeta, d.share || {})
    serverCabinets.value = d.snapshot?.cabinets || []
    serverRoads.value = d.snapshot?.roads || []
    serverPoles.value = d.snapshot?.poles || []
    return d.mapConfig
  } else {
    const pid = Number(route.query.projectId) || projectStore.currentProjectId || projectStore.leafProjects?.[0]?.projectId
    const [ovRes, mapRes] = await Promise.all([
      streetlightApi.getOverview({ projectId: pid || undefined }),
      mapConfigApi.getRuntimeConfig().catch(() => ({ data: {} }))
    ])
    const d = ovRes?.data || {}
    projectMeta.projectId = d.projectId
    projectMeta.projectName = d.projectName
    if (d.longitude) projectMeta.longitude = Number(d.longitude)
    if (d.latitude) projectMeta.latitude = Number(d.latitude)
    serverCabinets.value = d.cabinets || []
    serverRoads.value = d.roads || []
    serverPoles.value = d.poles || []
    return mapRes?.data || {}
  }
}

// 实时草稿防微信 WebView 拍照 OOM 丢表单
watch(
  () => ({
    roadName: poleForm.roadName,
    poleNo: poleForm.poleNo,
    lampType: poleForm.lampType,
    mainPowerW: poleForm.mainPowerW,
    remark: poleForm.remark
  }),
  () => {
    if (poleDrawerVisible.value && !poleForm.editing && poleForm.clientUuid) {
      saveDraft(scopeKey.value, 'pole', { ...poleForm }).catch(() => {})
    }
  }
)

const onOnlineChange = () => {
  isOnline.value = navigator.onLine
  if (isOnline.value && totalPending.value > 0) {
    ElMessage.info('网络已恢复，可点击右上角一键同步离线点位')
  }
}

const initApp = async () => {
  fatalError.value = ''
  deviceId.value = await getOrCreateDeviceId()
  surveyorName.value = (await getSavedSurveyorName()) || (!isShareMode.value ? authStore.user?.nickName || authStore.user?.username || '' : '')
  tempSurveyorName.value = surveyorName.value

  try {
    const mapCfg = await refreshServerSnapshot()
    if (Number.isFinite(Number(projectMeta.longitude)) && Number.isFinite(Number(projectMeta.latitude))) {
      currentCoords.lng = Number(projectMeta.longitude)
      currentCoords.lat = Number(projectMeta.latitude)
    }
    await refreshOfflineState()
    if (!surveyorName.value) {
      surveyorDialogVisible.value = true
    }
    await initAmap(mapCfg)
    locateGps({ silentIfInsecure: true })
  } catch (e) {
    const hasServerBizError = Boolean(e?.code && Number(e.code) >= 400)
    if (isShareMode.value && (e?.code === 403 || e?.code === 404)) {
      fatalError.value = e.message || '采集二维码已停用或失效'
    } else if (!isShareMode.value && isOnline.value && hasServerBizError) {
      fatalError.value = e.message || '无法加载指定路灯普查项目'
    } else {
      await refreshOfflineState()
      mapReady.value = false
      mapFallbackReason.value = '暂时无法连接服务器，已进入离线采集模式'
    }
  }
}

onMounted(() => {
  window.addEventListener('online', onOnlineChange)
  window.addEventListener('offline', onOnlineChange)
  initApp()
})

onUnmounted(() => {
  window.removeEventListener('online', onOnlineChange)
  window.removeEventListener('offline', onOnlineChange)
  activePhotoThumbs.value.forEach((t) => URL.revokeObjectURL(t.url))
  if (amapInstance) {
    amapInstance.destroy()
    amapInstance = null
  }
})
</script>

<style scoped>
.sl-mobile-app {
  position: fixed;
  inset: 0;
  display: flex;
  flex-direction: column;
  background: #0f172a;
  color: #0f172a;
  overflow: hidden;
  font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Microsoft YaHei', sans-serif;
}
.m-topbar {
  height: 54px;
  padding: 0 12px;
  background: linear-gradient(135deg, #0f172a 0%, #1e3a5f 100%);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-shrink: 0;
  z-index: 20;
}
.m-top-left {
  min-width: 0;
  flex: 1;
}
.m-proj-title {
  font-size: 15px;
  font-weight: 700;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.m-sub-line {
  font-size: 11px;
  color: #cbd5e1;
  display: flex;
  align-items: center;
  gap: 4px;
}
.status-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  display: inline-block;
}
.status-dot.is-on { background: #22c55e; }
.status-dot.is-off { background: #f97316; }
.m-top-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
.m-sync-btn {
  border: none;
  border-radius: 999px;
  padding: 6px 12px;
  font-size: 12px;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 4px;
  background: rgba(255, 255, 255, 0.16);
  color: #e2e8f0;
  cursor: pointer;
}
.m-sync-btn.has-pending {
  background: #f97316;
  color: #fff;
}
.m-icon-btn {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  border: 1px solid rgba(255, 255, 255, 0.25);
  background: rgba(255, 255, 255, 0.1);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.m-road-bar {
  padding: 8px 10px;
  background: #f8fafc;
  border-bottom: 1px solid #e2e8f0;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  z-index: 15;
}
.m-road-pill {
  flex: 1;
  min-width: 0;
  border: 1px solid #cbd5e1;
  background: #fff;
  border-radius: 8px;
  padding: 7px 10px;
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  cursor: pointer;
}
.m-road-text {
  flex: 1;
  text-align: left;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.m-mini-btn {
  flex-shrink: 0;
  border: 1px solid #bfdbfe;
  background: #eff6ff;
  color: #1d4ed8;
  border-radius: 8px;
  padding: 7px 10px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
.m-map-stage {
  position: relative;
  flex: 1;
  min-height: 0;
  background: #e2e8f0;
}
.m-map-canvas {
  width: 100%;
  height: 100%;
}
.m-blind-stage {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
  background: linear-gradient(180deg, #1e293b 0%, #0f172a 100%);
}
.m-blind-card {
  width: 100%;
  max-width: 420px;
  background: #ffffff;
  border-radius: 14px;
  padding: 18px;
  box-shadow: 0 12px 32px rgba(0, 0, 0, 0.35);
}
.m-blind-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 15px;
  font-weight: 700;
  color: #0f172a;
  margin-bottom: 12px;
}
.m-blind-coords {
  background: #f8fafc;
  border-radius: 8px;
  padding: 10px 12px;
  font-size: 13px;
  line-height: 1.8;
  color: #334155;
}
.m-blind-hint {
  margin-top: 10px;
  font-size: 12px;
  color: #64748b;
  line-height: 1.5;
}
.m-crosshair {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -50%);
  pointer-events: none;
  z-index: 10;
}
.cross-ring {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: 2px solid #ef4444;
  background: rgba(239, 68, 68, 0.12);
}
.cross-dot {
  position: absolute;
  left: 50%;
  top: 50%;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #ef4444;
  transform: translate(-50%, -50%);
}
.m-map-float-tools {
  position: absolute;
  right: 12px;
  bottom: 14px;
  display: flex;
  align-items: center;
  gap: 8px;
  z-index: 12;
}
.m-coord-chip {
  background: rgba(15, 23, 42, 0.82);
  color: #f8fafc;
  padding: 5px 9px;
  border-radius: 999px;
  font-size: 11px;
  font-family: ui-monospace, SFMono-Regular, monospace;
  display: flex;
  gap: 6px;
}
.acc-tag {
  color: #38bdf8;
  font-weight: 700;
}
.m-locate-fab {
  width: 44px;
  height: 44px;
  border-radius: 50%;
  border: none;
  background: #ffffff;
  color: #0f172a;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.25);
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.m-map-top-overlay {
  position: absolute;
  left: 10px;
  right: 10px;
  top: 10px;
  z-index: 12;
  display: flex;
  flex-direction: column;
  gap: 6px;
  pointer-events: none;
}
.m-search-pill {
  pointer-events: auto;
  display: flex;
  background: rgba(255, 255, 255, 0.96);
  border-radius: 10px;
  box-shadow: 0 2px 10px rgba(15, 23, 42, 0.16);
  overflow: hidden;
  border: 1px solid #cbd5e1;
}
.m-search-input {
  flex: 1;
  border: none;
  outline: none;
  padding: 8px 10px;
  font-size: 13px;
  background: transparent;
  color: #0f172a;
}
.m-search-go {
  border: none;
  background: #2563eb;
  color: #fff;
  padding: 0 14px;
  font-size: 13px;
  font-weight: 700;
  cursor: pointer;
}
.m-legend-pill {
  pointer-events: auto;
  align-self: flex-start;
  background: rgba(255, 255, 255, 0.92);
  padding: 5px 10px;
  border-radius: 999px;
  font-size: 11px;
  display: flex;
  gap: 8px;
  box-shadow: 0 2px 6px rgba(0, 0, 0, 0.15);
}
.m-https-warn {
  pointer-events: auto;
  background: rgba(254, 243, 199, 0.95);
  color: #92400e;
  border: 1px solid #f59e0b;
  border-radius: 8px;
  padding: 6px 10px;
  font-size: 11.5px;
  line-height: 1.45;
  box-shadow: 0 2px 6px rgba(0, 0, 0, 0.1);
}
.lg-sq, .lg-dot {
  display: inline-block;
  width: 9px;
  height: 9px;
  margin-right: 3px;
  vertical-align: -1px;
}
.lg-sq.blue { background: #2563eb; border-radius: 2px; }
.lg-dot { border-radius: 50%; }
.lg-dot.yellow { background: #eab308; }
.lg-dot.red { background: #ef4444; }
.lg-dot.orange { background: #f97316; }

.m-bottom-dock {
  padding: 10px 12px calc(10px + env(safe-area-inset-bottom, 0px));
  background: #ffffff;
  border-top: 1px solid #e2e8f0;
  display: flex;
  gap: 10px;
  flex-shrink: 0;
  z-index: 20;
}
.dock-btn {
  border: none;
  border-radius: 12px;
  height: 52px;
  font-size: 16px;
  font-weight: 800;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  cursor: pointer;
  box-shadow: 0 4px 12px rgba(15, 23, 42, 0.15);
}
.btn-cabinet {
  flex: 1;
  background: linear-gradient(135deg, #2563eb 0%, #1d4ed8 100%);
  color: #fff;
}
.btn-pole {
  flex: 1.45;
  background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%);
  color: #fff;
}
.m-error-box {
  flex: 1;
  background: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
}
.m-form-scroll {
  height: 100%;
  overflow-y: auto;
  padding-bottom: 16px;
}
.m-loc-banner {
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  border-radius: 8px;
  padding: 8px 10px;
  font-size: 12px;
  color: #1e3a8a;
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}
.m-mode-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}
.m-sec-lbl {
  font-size: 13px;
  font-weight: 700;
  color: #334155;
}
.m-sample-box {
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 8px;
  padding: 10px;
  margin-bottom: 10px;
}
.m-grid-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}
.chip-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.touch-chip {
  border: 1px solid #cbd5e1;
  background: #f8fafc;
  color: #334155;
  border-radius: 8px;
  padding: 8px 12px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.touch-chip.active {
  background: #2563eb;
  border-color: #2563eb;
  color: #ffffff;
}
.touch-chip.is-danger.active {
  background: #dc2626;
  border-color: #dc2626;
}
.power-presets {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin: -6px 0 10px;
}
.preset-lbl {
  font-size: 12px;
  color: #64748b;
}
.mini-preset {
  border: 1px solid #cbd5e1;
  background: #fff;
  border-radius: 6px;
  padding: 4px 8px;
  font-size: 12px;
  cursor: pointer;
}
.mini-preset.active {
  background: #f59e0b;
  border-color: #f59e0b;
  color: #fff;
  font-weight: 700;
}
.m-sub-toggle {
  margin-bottom: 10px;
}
.photo-slot-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  width: 100%;
}
.photo-slot-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  width: 100%;
}
.photo-upload-card {
  position: relative;
  border: 1.5px dashed #94a3b8;
  border-radius: 10px;
  padding: 12px 8px;
  background: #f8fafc;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  font-weight: 600;
  color: #334155;
  cursor: pointer;
}
.photo-badge {
  position: absolute;
  top: 4px;
  right: 6px;
  background: #10b981;
  color: #fff;
  border-radius: 999px;
  padding: 1px 6px;
  font-size: 10px;
}
.thumb-strip {
  display: flex;
  gap: 8px;
  overflow-x: auto;
  margin-top: 8px;
}
.thumb-item {
  position: relative;
  width: 72px;
  height: 72px;
  border-radius: 6px;
  overflow: hidden;
  flex-shrink: 0;
  border: 1px solid #cbd5e1;
}
.thumb-item img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.thumb-tag {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  background: rgba(15, 23, 42, 0.72);
  color: #fff;
  font-size: 10px;
  text-align: center;
  padding: 1px 2px;
}
.m-adv-collapse {
  margin-top: 8px;
}
.drawer-footer-btns {
  display: flex;
  gap: 10px;
  width: 100%;
}
.m-new-road-card {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 12px;
  margin-bottom: 14px;
}
.m-list-title {
  font-size: 13px;
  font-weight: 700;
  color: #475569;
  margin: 8px 0;
}
.m-road-item {
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 10px 12px;
  margin-bottom: 8px;
  cursor: pointer;
}
.m-road-item.active {
  border-color: #2563eb;
  background: #eff6ff;
}
.m-road-item-main {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 14px;
}
.m-road-item-sub {
  margin-top: 4px;
  font-size: 12px;
  color: #64748b;
}
.m-pending-banner {
  background: #fff7ed;
  border: 1px solid #fdba74;
  border-radius: 8px;
  padding: 8px 10px;
  margin-bottom: 10px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
  color: #9a3412;
}
.m-rec-card {
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 10px 12px;
  margin-bottom: 8px;
  background: #fff;
}
.m-rec-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 13px;
}
.m-rec-sub {
  margin-top: 4px;
  font-size: 12px;
  color: #64748b;
}
.m-rec-actions {
  margin-top: 4px;
  display: flex;
  gap: 12px;
}

@media (max-width: 480px) {
  .m-grid-2 {
    grid-template-columns: 1fr;
  }
}
</style>
