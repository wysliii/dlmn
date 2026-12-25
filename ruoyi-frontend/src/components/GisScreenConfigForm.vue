<template>
  <div :class="['gis-screen-config-form', { 'is-compact': compact }]">
    <el-form
      :model="draft"
      :label-width="compact ? 'auto' : '140px'"
      :label-position="compact ? 'top' : 'right'"
      size="small"
      :disabled="disabled"
    >
      <el-collapse v-model="openSections">
        <!-- 1. 顶栏与汇报品牌 -->
        <el-collapse-item title="一、顶栏与汇报品牌" name="header">
          <el-form-item label="大屏顶栏显示">
            <el-radio-group
              :model-value="draft.headerDisplayMode"
              @update:model-value="(v) => patch('headerDisplayMode', v)"
            >
              <el-radio-button
                v-for="opt in GIS_HEADER_DISPLAY_OPTIONS"
                :key="opt.value"
                :value="opt.value"
                :label="opt.value"
              >
                {{ opt.label }}
              </el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item label="大屏主标题">
            <el-input
              :model-value="draft.screenTitle"
              maxlength="64"
              show-word-limit
              placeholder="全域综合能源数字孪生驾驶舱"
              @update:model-value="(v) => patch('screenTitle', v)"
            />
          </el-form-item>

          <el-form-item label="大屏副标题">
            <el-input
              :model-value="draft.screenSubtitle"
              maxlength="96"
              clearable
              placeholder="留空则不显示副标题"
              @update:model-value="(v) => patch('screenSubtitle', v)"
            />
          </el-form-item>

          <el-form-item label="显示实时时钟">
            <el-switch
              :model-value="draft.showLiveClock"
              active-text="显示"
              inactive-text="隐藏"
              @update:model-value="(v) => patch('showLiveClock', v)"
            />
          </el-form-item>
        </el-collapse-item>

        <!-- 2. 地图底图、视角与图层 -->
        <el-collapse-item title="二、地图底图、视角与图层" name="viewport">
          <el-form-item label="底图样式">
            <el-select
              :model-value="draft.defaultBasemap"
              style="width: 100%"
              @update:model-value="(v) => patch('defaultBasemap', v)"
            >
              <el-option-group label="高德 3D 城市引擎（推荐 · 建筑楼块与科技主题）">
                <el-option label="高德 3D 极夜蓝 (amap_darkblue)" value="amap_darkblue" />
                <el-option label="高德 3D 幻影黑 (amap_dark)" value="amap_dark" />
                <el-option label="高德 3D 标准城市 (amap_normal)" value="amap_normal" />
                <el-option label="高德 3D 卫星影像 (amap_satellite)" value="amap_satellite" />
              </el-option-group>
              <el-option-group label="天地图 / 离线底图引擎">
                <el-option label="天地图影像 (satellite)" value="satellite" />
                <el-option label="天地图矢量 (vector)" value="vector" />
                <el-option label="深蓝矢量 (darkvec)" value="darkvec" />
                <el-option label="离线政区底图 (offline)" value="offline" />
              </el-option-group>
            </el-select>
            <div v-if="isAmapMode && !amapConfigured" class="field-tip is-warn">
              当前未启用高德地图 Key，首页将自动降级为天地图或离线政区底图（请在「高德地图选点配置」页签开启）。
            </div>
          </el-form-item>

          <el-form-item label="默认指标视图">
            <el-select
              :model-value="draft.defaultMetricMode"
              style="width: 100%"
              @update:model-value="(v) => patch('defaultMetricMode', v)"
            >
              <el-option
                v-for="m in GIS_METRIC_MODE_OPTIONS"
                :key="m.id"
                :label="m.label"
                :value="m.id"
                :disabled="!(draft.enabledMetricModes || []).includes(m.id)"
              />
            </el-select>
          </el-form-item>

          <el-form-item label="地图 3D 俯仰角">
            <div class="slider-line">
              <el-slider
                :model-value="draft.defaultPitchDeg"
                :min="0"
                :max="75"
                style="flex: 1"
                @update:model-value="(v) => patch('defaultPitchDeg', Number(v))"
              />
              <span class="slider-num">{{ draft.defaultPitchDeg }}°</span>
            </div>
          </el-form-item>

          <el-form-item label="初始自动适配项目">
            <div class="inline-row">
              <el-switch
                :model-value="draft.autoFitProjects"
                active-text="自动框选全部已定位项目"
                inactive-text="固定中心视角"
                @update:model-value="(v) => patch('autoFitProjects', v)"
              />
              <el-button
                v-if="!disabled"
                type="primary"
                plain
                size="small"
                @click="viewportPickerVisible = true"
              >
                <el-icon style="margin-right: 4px"><Location /></el-icon>地图可视化选定视角
              </el-button>
            </div>
          </el-form-item>

          <template v-if="!draft.autoFitProjects">
            <div v-if="allowCaptureView" class="capture-bar">
              <el-button type="primary" plain size="small" @click="$emit('capture-view')">
                <el-icon style="margin-right: 4px"><Location /></el-icon>拾取当前地图视角作为默认视角
              </el-button>
            </div>
            <el-row :gutter="8">
              <el-col :xs="24" :sm="8">
                <el-form-item label="中心经度 (°E)">
                  <el-input-number
                    :model-value="draft.defaultCenterLng"
                    :min="-180"
                    :max="180"
                    :precision="4"
                    :step="0.5"
                    controls-position="right"
                    style="width: 100%"
                    @update:model-value="(v) => patch('defaultCenterLng', v)"
                  />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :sm="8">
                <el-form-item label="中心纬度 (°N)">
                  <el-input-number
                    :model-value="draft.defaultCenterLat"
                    :min="-85"
                    :max="85"
                    :precision="4"
                    :step="0.5"
                    controls-position="right"
                    style="width: 100%"
                    @update:model-value="(v) => patch('defaultCenterLat', v)"
                  />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :sm="8">
                <el-form-item label="视距 (km)">
                  <el-input-number
                    :model-value="draft.defaultDistanceKm"
                    :min="1"
                    :max="10000"
                    :precision="1"
                    :step="50"
                    controls-position="right"
                    style="width: 100%"
                    @update:model-value="(v) => patch('defaultDistanceKm', v)"
                  />
                </el-form-item>
              </el-col>
            </el-row>
          </template>

          <el-form-item label="默认聚焦省份">
            <el-select
              :model-value="draft.defaultActiveProvince"
              clearable
              filterable
              placeholder="全国视野（不限省份）"
              style="width: 100%"
              @update:model-value="(v) => patch('defaultActiveProvince', v || '')"
            >
              <el-option label="全国视野（不限定省份）" value="" />
              <el-option
                v-for="p in provinceOptions"
                :key="p.shortName"
                :label="`${p.shortName} (${p.name})`"
                :value="p.shortName"
              />
            </el-select>
          </el-form-item>

          <el-form-item label="地图图层开关">
            <div class="switch-grid">
              <label class="switch-cell">
                <span>点位空间聚合</span>
                <el-switch
                  :model-value="draft.defaultClusterEnabled"
                  @update:model-value="(v) => patch('defaultClusterEnabled', v)"
                />
              </label>
              <label class="switch-cell">
                <span>项目名称标注</span>
                <el-switch
                  :model-value="draft.defaultLabelsVisible"
                  @update:model-value="(v) => patch('defaultLabelsVisible', v)"
                />
              </label>
              <label class="switch-cell">
                <span>项目树流光飞线</span>
                <el-switch
                  :model-value="draft.defaultFlylinesVisible"
                  @update:model-value="(v) => patch('defaultFlylinesVisible', v)"
                />
              </label>
              <label class="switch-cell">
                <span>中国省界轮廓层</span>
                <el-switch
                  :model-value="draft.showProvinceBoundaries"
                  @update:model-value="(v) => patch('showProvinceBoundaries', v)"
                />
              </label>
              <label class="switch-cell">
                <span>3D 城市建筑楼块</span>
                <el-switch
                  :model-value="draft.showBuildings3D"
                  @update:model-value="(v) => patch('showBuildings3D', v)"
                />
              </label>
              <label class="switch-cell">
                <span>3D 山地地形起伏</span>
                <el-switch
                  :model-value="draft.showTerrain3D"
                  @update:model-value="(v) => patch('showTerrain3D', v)"
                />
              </label>
            </div>
            <div class="field-tip">
              默认关闭地形时启用 Loca 2.0 真 3D 省界墙、六棱柱与弧线脉冲飞线；开启 3D 地形后将展示真实高程起伏（自动回退为标准柱标与折线飞线）。
            </div>
          </el-form-item>
        </el-collapse-item>

        <!-- 3. 悬浮面板与控件显隐 -->
        <el-collapse-item title="三、悬浮面板与控件显隐" name="panels">
          <el-form-item label="显示左上 KPI 栏">
            <el-switch
              :model-value="draft.showKpiBar"
              @update:model-value="(v) => patch('showKpiBar', v)"
            />
          </el-form-item>

          <el-form-item v-if="draft.showKpiBar" label="KPI 卡片组合">
            <el-checkbox-group
              :model-value="draft.enabledKpiCards"
              @update:model-value="handleKpiCardsChange"
            >
              <el-checkbox
                v-for="c in GIS_KPI_CARD_OPTIONS"
                :key="c.id"
                :value="c.id"
                :label="c.id"
              >
                {{ c.label }}
              </el-checkbox>
            </el-checkbox-group>
          </el-form-item>

          <el-form-item label="显示维度切换条">
            <el-switch
              :model-value="draft.showDimensionBar"
              @update:model-value="(v) => patch('showDimensionBar', v)"
            />
          </el-form-item>

          <el-form-item label="允许切换维度">
            <el-checkbox-group
              :model-value="draft.enabledMetricModes"
              @update:model-value="handleMetricModesChange"
            >
              <el-checkbox
                v-for="m in GIS_METRIC_MODE_OPTIONS"
                :key="m.id"
                :value="m.id"
                :label="m.id"
              >
                {{ m.label }}
              </el-checkbox>
            </el-checkbox-group>
          </el-form-item>

          <el-form-item label="省域 / 地市面板">
            <div class="inline-row">
              <el-switch
                :model-value="draft.showProvincePanel"
                @update:model-value="(v) => patch('showProvincePanel', v)"
              />
              <template v-if="draft.showProvincePanel">
                <span class="inline-hint">显示 Top</span>
                <el-input-number
                  :model-value="draft.provinceTopN"
                  :min="3"
                  :max="10"
                  :step="1"
                  controls-position="right"
                  style="width: 92px"
                  @update:model-value="(v) => patch('provinceTopN', Number(v))"
                />
              </template>
            </div>
          </el-form-item>

          <el-form-item label="右侧项目抽屉">
            <div class="inline-row">
              <el-switch
                :model-value="draft.showProjectDrawer"
                active-text="显示"
                inactive-text="隐藏"
                @update:model-value="(v) => patch('showProjectDrawer', v)"
              />
              <el-checkbox
                v-if="draft.showProjectDrawer"
                :model-value="draft.defaultDrawerCollapsed"
                @update:model-value="(v) => patch('defaultDrawerCollapsed', v)"
              >
                进入首页默认收起
              </el-checkbox>
            </div>
          </el-form-item>

          <el-form-item label="底图工具与读数">
            <div class="switch-grid">
              <label class="switch-cell">
                <span>右侧导航工具条</span>
                <el-switch
                  :model-value="draft.showNavToolbar"
                  @update:model-value="(v) => patch('showNavToolbar', v)"
                />
              </label>
              <label class="switch-cell">
                <span>右下经纬度读数</span>
                <el-switch
                  :model-value="draft.showCoordReadout"
                  @update:model-value="(v) => patch('showCoordReadout', v)"
                />
              </label>
            </div>
          </el-form-item>
        </el-collapse-item>

        <!-- 4. 项目详情弹窗定制 -->
        <el-collapse-item title="四、项目详情弹窗定制" name="popup">
          <el-form-item label="弹窗内容开关">
            <div class="switch-grid">
              <label class="switch-cell">
                <span>基础负荷批次统计</span>
                <el-switch
                  :model-value="draft.popupShowStats"
                  @update:model-value="(v) => patch('popupShowStats', v)"
                />
              </label>
              <label class="switch-cell">
                <span>光储装机与节费条</span>
                <el-switch
                  :model-value="draft.popupShowEnergy"
                  @update:model-value="(v) => patch('popupShowEnergy', v)"
                />
              </label>
            </div>
          </el-form-item>

          <el-form-item label="模块快捷直达按钮">
            <el-checkbox-group
              :model-value="draft.enabledQuickLinks"
              @update:model-value="(v) => patch('enabledQuickLinks', Array.isArray(v) ? v : [])"
            >
              <el-checkbox
                v-for="q in GIS_QUICK_LINK_OPTIONS"
                :key="q.id"
                :value="q.id"
                :label="q.id"
              >
                {{ q.label }}
              </el-checkbox>
            </el-checkbox-group>
            <div class="field-tip">取消全部勾选后，项目弹窗内将隐藏快捷跳转胶囊（仅保留「进入工作台」等主按钮）。</div>
          </el-form-item>
        </el-collapse-item>

        <!-- 5. 数据自动刷新 -->
        <el-collapse-item title="五、大屏数据自动刷新" name="refresh">
          <el-form-item label="自动轮询频率">
            <el-select
              :model-value="draft.autoRefreshSeconds"
              style="width: 100%"
              @update:model-value="(v) => patch('autoRefreshSeconds', Number(v))"
            >
              <el-option
                v-for="opt in GIS_REFRESH_OPTIONS"
                :key="opt.value"
                :label="opt.label"
                :value="opt.value"
              />
            </el-select>
          </el-form-item>
        </el-collapse-item>
      </el-collapse>
    </el-form>

    <GisViewportPickerDialog
      v-model="viewportPickerVisible"
      :initial-view="viewportPickerInitial"
      @confirm="handleViewportPickerConfirm"
    />
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useMapConfigStore } from '@/store/mapConfigStore'
import { isAmapBasemap } from '@/gis/sources/tileSources'
import chinaProvincesGeo from '@/gis/data/chinaProvincesGeo.json'
import GisViewportPickerDialog from './GisViewportPickerDialog.vue'
import {
  GIS_HEADER_DISPLAY_OPTIONS,
  GIS_KPI_CARD_OPTIONS,
  GIS_METRIC_MODE_OPTIONS,
  GIS_QUICK_LINK_OPTIONS,
  GIS_REFRESH_OPTIONS,
  normalizeGisHomeConfig
} from '@/utils/mapConfigUtils'

const props = defineProps({
  modelValue: {
    type: Object,
    required: true
  },
  compact: {
    type: Boolean,
    default: false
  },
  disabled: {
    type: Boolean,
    default: false
  },
  allowCaptureView: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits(['update:modelValue', 'capture-view'])

const openSections = ref(['header', 'viewport', 'panels', 'popup', 'refresh'])
const viewportPickerVisible = ref(false)
const mapConfigStore = useMapConfigStore()

const draft = computed(() => normalizeGisHomeConfig(props.modelValue))
const isAmapMode = computed(() => isAmapBasemap(draft.value.defaultBasemap))
const amapConfigured = computed(() => Boolean(mapConfigStore.configured && mapConfigStore.amapKey))

const viewportPickerInitial = computed(() => ({
  lng: draft.value.defaultCenterLng,
  lat: draft.value.defaultCenterLat,
  distanceKm: draft.value.defaultDistanceKm,
  pitchDeg: draft.value.defaultPitchDeg,
  basemap: draft.value.defaultBasemap,
  activeProvince: draft.value.defaultActiveProvince
}))

function handleViewportPickerConfirm(picked) {
  emitNext({
    ...draft.value,
    autoFitProjects: false,
    defaultCenterLng: picked.defaultCenterLng,
    defaultCenterLat: picked.defaultCenterLat,
    defaultDistanceKm: picked.defaultDistanceKm,
    defaultPitchDeg: picked.defaultPitchDeg
  })
}

const provinceOptions = computed(() =>
  (chinaProvincesGeo.features || [])
    .map((f) => f.properties)
    .filter((p) => p && !p.isNineDash && p.shortName)
)

function emitNext(nextObj) {
  emit('update:modelValue', normalizeGisHomeConfig(nextObj))
}

function patch(key, val) {
  emitNext({
    ...draft.value,
    [key]: val
  })
}

function handleKpiCardsChange(nextList) {
  if (!Array.isArray(nextList) || nextList.length === 0) {
    ElMessage.warning('请至少保留 1 项 KPI 卡片')
    return
  }
  patch('enabledKpiCards', nextList)
}

function handleMetricModesChange(nextList) {
  if (!Array.isArray(nextList) || nextList.length === 0) {
    ElMessage.warning('请至少保留 1 种三维指标模式')
    return
  }
  const nextDefault = nextList.includes(draft.value.defaultMetricMode)
    ? draft.value.defaultMetricMode
    : nextList[0]
  emitNext({
    ...draft.value,
    enabledMetricModes: nextList,
    defaultMetricMode: nextDefault
  })
}
</script>

<style scoped>
.gis-screen-config-form :deep(.el-collapse) {
  border-top: none;
  border-bottom: none;
}

.gis-screen-config-form :deep(.el-collapse-item__header) {
  font-weight: 600;
  font-size: 13px;
  color: var(--es-text-primary);
  height: 40px;
}

.gis-screen-config-form :deep(.el-collapse-item__content) {
  padding-bottom: 10px;
}

.slider-line {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 12px;
}

.slider-num {
  width: 36px;
  text-align: right;
  font-weight: 600;
  color: var(--es-text-regular);
  font-size: 12px;
}

.capture-bar {
  margin-bottom: 10px;
}

.switch-grid {
  width: 100%;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px 14px;
}

.is-compact .switch-grid {
  grid-template-columns: minmax(0, 1fr);
}

.switch-cell {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 5px 10px;
  border-radius: 6px;
  background: var(--es-surface-sub);
  border: 1px solid var(--es-border-soft);
  font-size: 12px;
  color: var(--es-text-regular);
}

.inline-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.inline-hint {
  font-size: 12px;
  color: var(--es-text-secondary);
}

.field-tip {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.45;
  color: var(--es-text-secondary);
}

.field-tip.is-warn {
  color: #d97706;
}

@media (max-width: 768px) {
  .switch-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
