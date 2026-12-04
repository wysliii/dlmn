<template>
  <div :class="['project-location-picker', { 'is-compact': compact }]">
    <!-- 顶部城市预设与地图切换 -->
    <div class="loc-top-bar">
      <el-select
        v-model="selectedPresetKey"
        clearable
        filterable
        size="small"
        placeholder="快捷选择城市/区域位置（自动填充经纬度与省市区）"
        style="flex: 1; min-width: 220px"
        @change="handleSelectPreset"
      >
        <el-option
          v-for="city in PROJECT_CITY_PRESETS"
          :key="city.key"
          :label="`${city.provinceName} - ${city.districtName || city.cityName} (${city.lon}°E, ${city.lat}°N)`"
          :value="city.key"
        />
      </el-select>

      <el-button size="small" type="primary" plain @click="mapExpanded = !mapExpanded">
        <el-icon style="margin-right: 4px"><Location /></el-icon>
        {{ mapExpanded ? '收起地图选点' : '地图交互选点' }}
      </el-button>

      <el-button v-if="hasCoords || hasAddressText" size="small" plain @click="clearLocation">
        清空位置
      </el-button>
    </div>

    <div v-if="inheritedHint && !userInteracted" class="loc-inherited-tip">
      <el-icon><InfoFilled /></el-icon>
      <span>{{ inheritedHint }}</span>
    </div>

    <!-- 坐标系与粘贴/手动输入经纬度行 -->
    <div class="loc-coord-row">
      <div class="crs-paste-line">
        <el-radio-group v-model="inputCrs" size="small" @change="handleInputCrsChange">
          <el-radio-button label="WGS-84">WGS-84</el-radio-button>
          <el-radio-button label="GCJ-02">GCJ-02(高德)</el-radio-button>
          <el-radio-button label="BD-09">BD-09(百度)</el-radio-button>
        </el-radio-group>
        <div class="paste-box">
          <el-input
            v-model="pasteText"
            size="small"
            clearable
            placeholder="粘贴坐标 如 107.0714, 41.0846"
            @keyup.enter="applyPastedCoords"
          />
          <el-button size="small" plain @click="applyPastedCoords">解析</el-button>
        </div>
      </div>

      <el-row :gutter="8" style="margin-top: 8px">
        <el-col :xs="12" :sm="8">
          <div class="mini-field">
            <span class="mini-label">经度 (°E · {{ inputCrs }})</span>
            <el-input-number
              v-model="rawLon"
              size="small"
              :min="-180"
              :max="180"
              :precision="6"
              :step="0.01"
              controls-position="right"
              style="width: 100%"
              @change="commitRawCoords"
            />
          </div>
        </el-col>
        <el-col :xs="12" :sm="8">
          <div class="mini-field">
            <span class="mini-label">纬度 (°N · {{ inputCrs }})</span>
            <el-input-number
              v-model="rawLat"
              size="small"
              :min="-90"
              :max="90"
              :precision="6"
              :step="0.01"
              controls-position="right"
              style="width: 100%"
              @change="commitRawCoords"
            />
          </div>
        </el-col>
        <el-col :xs="24" :sm="8">
          <div class="wgs-status-chip">
            <template v-if="hasCoords">
              <span class="ok-dot"></span>
              <span>
                WGS-84：{{ Number(modelValue.longitude).toFixed(4) }}°E, {{ Number(modelValue.latitude).toFixed(4) }}°N
                <template v-if="!compact && recommendedTilt != null">
                  · 推荐倾角 {{ recommendedTilt }}°
                </template>
              </span>
            </template>
            <template v-else>
              <span class="muted-dot"></span>
              <span>尚未选定坐标（可在地图点击或选城市）</span>
            </template>
          </div>
        </el-col>
      </el-row>
    </div>

    <!-- 省市区与详细地址输入 -->
    <el-row :gutter="8" style="margin-top: 8px">
      <el-col :xs="24" :sm="8">
        <el-input
          :model-value="modelValue?.provinceName || ''"
          size="small"
          clearable
          placeholder="省 / 自治区 / 直辖市"
          @update:model-value="(v) => patchField('provinceName', v)"
        />
      </el-col>
      <el-col :xs="12" :sm="8">
        <el-input
          :model-value="modelValue?.cityName || ''"
          size="small"
          clearable
          placeholder="城市 / 盟市"
          @update:model-value="(v) => patchField('cityName', v)"
        />
      </el-col>
      <el-col :xs="12" :sm="8">
        <el-input
          :model-value="modelValue?.districtName || ''"
          size="small"
          clearable
          placeholder="区 / 县 / 旗"
          @update:model-value="(v) => patchField('districtName', v)"
        />
      </el-col>
    </el-row>

    <el-input
      :model-value="modelValue?.locationAddress || ''"
      size="small"
      clearable
      placeholder="详细地址 / 园区 / 地标（选填，高德地图点击/搜索将自动回填）"
      style="margin-top: 8px"
      @update:model-value="(v) => patchField('locationAddress', v)"
    />

    <!-- 内联交互式地图选点 -->
    <div v-if="mapExpanded" class="loc-map-container">
      <ChinaMapPicker
        :wgs-lat="previewLat"
        :wgs-lon="previewLon"
        default-map-mode="auto"
        @pick="handleMapPick"
        @resolve-address="handleResolveAddress"
      />
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import ChinaMapPicker from '@/views/loadsim/components/ChinaMapPicker.vue'
import { parseCoordPairText, toWgs84, wgs84ToGcj02 } from '@/utils/coordTransform'
import { recommendedTiltByLat } from '@/utils/pvEstimateUtils'
import {
  PROJECT_CITY_PRESETS,
  hasValidProjectCoords,
  parseDistrictTextToParts
} from '@/utils/projectLocationUtils'

const props = defineProps({
  modelValue: {
    type: Object,
    default: () => ({
      provinceName: '',
      cityName: '',
      districtName: '',
      locationAddress: '',
      longitude: null,
      latitude: null
    })
  },
  inheritedHint: { type: String, default: '' },
  compact: { type: Boolean, default: false },
  defaultOpenMap: { type: Boolean, default: false }
})

const emit = defineEmits(['update:modelValue', 'location-picked'])

const selectedPresetKey = ref('')
const inputCrs = ref('WGS-84')
const pasteText = ref('')
const mapExpanded = ref(Boolean(props.defaultOpenMap && !props.compact))
const userInteracted = ref(false)

const rawLon = ref(null)
const rawLat = ref(null)

const hasCoords = computed(() => hasValidProjectCoords(props.modelValue))
const hasAddressText = computed(() => {
  const m = props.modelValue || {}
  return Boolean(m.provinceName || m.cityName || m.districtName || m.locationAddress)
})

const previewLon = computed(() =>
  hasCoords.value ? Number(props.modelValue.longitude) : 107.0714
)
const previewLat = computed(() =>
  hasCoords.value ? Number(props.modelValue.latitude) : 41.0846
)
const recommendedTilt = computed(() =>
  hasCoords.value ? recommendedTiltByLat(Number(props.modelValue.latitude)) : null
)

watch(
  () => [props.modelValue?.longitude, props.modelValue?.latitude],
  ([lng, lat]) => {
    if (hasValidProjectCoords({ longitude: lng, latitude: lat })) {
      const nLng = Number(lng)
      const nLat = Number(lat)
      if (inputCrs.value === 'GCJ-02') {
        const [gLon, gLat] = wgs84ToGcj02(nLng, nLat)
        rawLon.value = Number(gLon.toFixed(6))
        rawLat.value = Number(gLat.toFixed(6))
      } else {
        rawLon.value = Number(nLng.toFixed(6))
        rawLat.value = Number(nLat.toFixed(6))
      }
    } else {
      rawLon.value = null
      rawLat.value = null
    }
  },
  { immediate: true }
)

function emitUpdated(patch, notifyPicked = false) {
  userInteracted.value = true
  const next = {
    provinceName: props.modelValue?.provinceName || '',
    cityName: props.modelValue?.cityName || '',
    districtName: props.modelValue?.districtName || '',
    locationAddress: props.modelValue?.locationAddress || '',
    longitude: props.modelValue?.longitude ?? null,
    latitude: props.modelValue?.latitude ?? null,
    ...patch
  }
  emit('update:modelValue', next)
  if (notifyPicked) {
    emit('location-picked', next)
  }
}

function patchField(key, val) {
  emitUpdated({ [key]: val }, key !== 'locationAddress')
}

function handleSelectPreset(key) {
  if (!key) return
  const preset = PROJECT_CITY_PRESETS.find((c) => c.key === key)
  if (!preset) return
  inputCrs.value = 'WGS-84'
  rawLon.value = preset.lon
  rawLat.value = preset.lat
  emitUpdated(
    {
      provinceName: preset.provinceName,
      cityName: preset.cityName,
      districtName: preset.districtName,
      locationAddress: preset.locationAddress,
      longitude: preset.lon,
      latitude: preset.lat
    },
    true
  )
}

function handleInputCrsChange(nextCrs) {
  if (!hasCoords.value) return
  const nLng = Number(props.modelValue.longitude)
  const nLat = Number(props.modelValue.latitude)
  if (nextCrs === 'GCJ-02') {
    const [gLon, gLat] = wgs84ToGcj02(nLng, nLat)
    rawLon.value = Number(gLon.toFixed(6))
    rawLat.value = Number(gLat.toFixed(6))
  } else {
    rawLon.value = Number(nLng.toFixed(6))
    rawLat.value = Number(nLat.toFixed(6))
  }
}

function commitRawCoords() {
  if (rawLon.value == null || rawLat.value == null) return
  const converted = toWgs84(Number(rawLon.value), Number(rawLat.value), inputCrs.value)
  if (!Number.isFinite(converted.lon) || !Number.isFinite(converted.lat)) return
  emitUpdated(
    {
      longitude: Number(converted.lon.toFixed(6)),
      latitude: Number(converted.lat.toFixed(6))
    },
    true
  )
}

function applyPastedCoords() {
  const parsed = parseCoordPairText(pasteText.value)
  if (!parsed) {
    ElMessage.warning('未能识别坐标格式，请输入如 107.0714, 41.0846')
    return
  }
  rawLon.value = Number(parsed.lon.toFixed(6))
  rawLat.value = Number(parsed.lat.toFixed(6))
  selectedPresetKey.value = ''
  commitRawCoords()
  ElMessage.success(`已按 ${inputCrs.value} 解析并转换为标准 WGS-84 坐标`)
}

function handleMapPick(payload) {
  if (!payload || payload.lon == null || payload.lat == null) return
  selectedPresetKey.value = ''
  inputCrs.value = 'WGS-84'
  const patch = {
    longitude: Number(Number(payload.lon).toFixed(6)),
    latitude: Number(Number(payload.lat).toFixed(6))
  }
  if (payload.district) {
    const parsedParts = parseDistrictTextToParts(payload.district)
    if (parsedParts.provinceName) patch.provinceName = parsedParts.provinceName
    if (parsedParts.cityName) patch.cityName = parsedParts.cityName
    if (parsedParts.districtName) patch.districtName = parsedParts.districtName
  } else {
    if (payload.province) patch.provinceName = payload.province
    if (payload.city) patch.cityName = payload.city
  }
  if (payload.fullAddress) {
    patch.locationAddress = payload.fullAddress
  } else if (
    payload.cityLabel &&
    payload.cityLabel !== '地图拾取点' &&
    payload.cityLabel !== '高德地图选点' &&
    payload.cityLabel !== '高德拖拽选点'
  ) {
    patch.locationAddress = payload.cityLabel
  }
  emitUpdated(patch, true)
}

function handleResolveAddress(payload) {
  if (!payload) return
  const patch = {}
  if (payload.provinceName) patch.provinceName = payload.provinceName
  if (payload.cityName) patch.cityName = payload.cityName
  if (payload.districtName) patch.districtName = payload.districtName
  if (payload.locationAddress) patch.locationAddress = payload.locationAddress
  if (Object.keys(patch).length > 0) {
    emitUpdated(patch, true)
  }
}

function clearLocation() {
  selectedPresetKey.value = ''
  pasteText.value = ''
  rawLon.value = null
  rawLat.value = null
  emitUpdated(
    {
      provinceName: '',
      cityName: '',
      districtName: '',
      locationAddress: '',
      longitude: null,
      latitude: null
    },
    true
  )
}
</script>

<style scoped>
.project-location-picker {
  width: 100%;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 10px 12px;
}
.loc-top-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.loc-inherited-tip {
  margin-top: 8px;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  border-radius: 6px;
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  color: #1d4ed8;
  font-size: 12px;
}
.loc-coord-row {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed #cbd5e1;
}
.crs-paste-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}
.paste-box {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 1;
  min-width: 210px;
}
.mini-field {
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.mini-label {
  font-size: 11px;
  color: #64748b;
}
.wgs-status-chip {
  height: 100%;
  min-height: 44px;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  border-radius: 6px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  font-size: 12px;
  color: #334155;
}
.ok-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #10b981;
  flex-shrink: 0;
}
.muted-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #94a3b8;
  flex-shrink: 0;
}
.loc-map-container {
  margin-top: 10px;
}

@media (max-width: 640px) {
  .loc-top-bar :deep(.el-select) {
    min-width: 100% !important;
  }
  .paste-box {
    min-width: 100%;
  }
  .loc-coord-row .el-col,
  .project-location-picker > .el-row .el-col {
    margin-bottom: 6px;
  }
}
</style>
