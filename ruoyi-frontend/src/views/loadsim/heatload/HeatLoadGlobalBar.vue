<template>
  <el-card shadow="never" class="hl-card global-bar-card">
    <template #header>
      <div class="card-head-row">
        <div class="es-sec-title">
          <el-icon><Setting /></el-icon>
          <span>全局计算参数（改动实时重算，建成年代联动下方围护构造与 U 值）</span>
        </div>
        <div class="head-meta-tags">
          <el-tag v-if="globalParams.outdoorTempSource" size="small" type="info" effect="plain">
            {{ globalParams.outdoorTempSource }}
          </el-tag>
          <el-tag v-if="currentTerminalHint" size="small" type="primary" effect="plain">
            高度附加：{{ currentTerminalHint }}
          </el-tag>
          <el-button
            v-if="canManageWeather"
            size="small"
            type="primary"
            link
            @click="goWeatherManage"
          >
            管理气象参数库 →
          </el-button>
        </div>
      </div>
    </template>

    <div class="global-grid">
      <!-- 1. 城市 -->
      <div class="g-item g-item-wide">
        <label class="g-label">城市（后台 50736 气象库 {{ cityOptions.length }} 城 / 自定义）</label>
        <el-select
          :model-value="globalParams.customCity ? CUSTOM_CITY_KEY : globalParams.cityKey"
          :disabled="readonly"
          filterable
          :filter-method="filterCityOptions"
          size="small"
          style="width: 100%"
          @visible-change="onCityDropdownVisible"
          @change="handleCitySelect"
        >
          <el-option
            v-for="c in filteredCityOptions"
            :key="c.key"
            :label="`${c.name} (${c.outdoorTempC}℃)`"
            :value="c.key"
          >
            <div class="city-opt-row">
              <span>{{ c.name }}</span>
              <span class="city-opt-sub">{{ c.outdoorTempC }}℃ · {{ c.estimated ? '概算' : (c.stationId || '规范') }}</span>
            </div>
          </el-option>
          <el-option :value="CUSTOM_CITY_KEY" label="自定义城市与室外温度..." />
        </el-select>
      </div>

      <!-- 2. 室外计算温度 -->
      <div class="g-item">
        <label class="g-label">
          <span>室外计算温度 (℃)</span>
          <el-button
            v-if="!readonly && tempOutOfSyncWithDb"
            type="warning"
            link
            size="small"
            @click="syncOutdoorTempFromDb"
          >
            同步最新({{ selectedCity.outdoorTempC }}℃)
          </el-button>
        </label>
        <el-input-number
          v-model="globalParams.outdoorTempC"
          :disabled="readonly || !globalParams.customCity"
          :min="-50"
          :max="10"
          :step="0.1"
          :precision="1"
          controls-position="right"
          size="small"
          style="width: 100%"
          :class="{ 'is-pending-manual': globalParams.customCity && (globalParams.outdoorTempC === null || globalParams.outdoorTempC === undefined) }"
          @change="$emit('change')"
        />
      </div>

      <!-- 自定义城市名称与出处（仅自定义时出现） -->
      <template v-if="globalParams.customCity">
        <div class="g-item">
          <label class="g-label">自定义城市名称</label>
          <el-input
            v-model="globalParams.cityName"
            :disabled="readonly"
            size="small"
            placeholder="例如：张家口"
            @input="$emit('change')"
          />
        </div>
        <div class="g-item g-item-wide">
          <label class="g-label">温度出处说明（地方标准/规范台站）</label>
          <el-input
            v-model="globalParams.outdoorTempSource"
            :disabled="readonly"
            size="small"
            placeholder="例如：GB 50736-2012 附录A 台站54401"
            @input="$emit('change')"
          />
        </div>
      </template>

      <!-- 3. 建筑类型 -->
      <div class="g-item">
        <label class="g-label">建筑类型（标识）</label>
        <el-select
          v-model="globalParams.buildingType"
          :disabled="readonly"
          size="small"
          style="width: 100%"
          @change="$emit('change')"
        >
          <el-option v-for="t in BUILDING_TYPE_OPTIONS" :key="t" :label="t" :value="t" />
        </el-select>
      </div>

      <!-- 4. 总供暖面积 -->
      <div class="g-item">
        <label class="g-label">
          <span>总供暖面积 (㎡)</span>
          <el-button
            v-if="!readonly && !localChecks.areaAligned && localChecks.areaSumM2 > 0"
            type="primary"
            link
            size="small"
            @click="syncAreaFromZones"
          >
            取明细合计({{ localChecks.areaSumM2 }})
          </el-button>
        </label>
        <el-input-number
          v-model="globalParams.totalAreaM2"
          :disabled="readonly"
          :min="0"
          :precision="1"
          controls-position="right"
          size="small"
          style="width: 100%"
          :class="{ 'is-unaligned': !localChecks.areaAligned }"
          @change="$emit('change')"
        />
      </div>

      <!-- 5. 总人数 / 在校人数 -->
      <div class="g-item">
        <label class="g-label">
          <span>{{ globalParams.buildingType === '学校' ? '在校人数' : '总人数' }}</span>
          <el-button
            v-if="!readonly && globalParams.includeGains && !localChecks.personsAligned"
            type="primary"
            link
            size="small"
            @click="syncPersonsFromZones"
          >
            取明细({{ localChecks.personsSum }})
          </el-button>
        </label>
        <el-input-number
          v-model="globalParams.totalPersons"
          :disabled="readonly"
          :min="0"
          :precision="0"
          controls-position="right"
          size="small"
          style="width: 100%"
          :class="{ 'is-unaligned': globalParams.includeGains && !localChecks.personsAligned }"
          @change="$emit('change')"
        />
      </div>

      <!-- 6. 开窗系数 α -->
      <div class="g-item">
        <label class="g-label">
          <span>开窗系数 α</span>
          <span v-if="!readonly" class="alpha-presets">
            <button type="button" :class="{ active: globalParams.alpha === 0 }" @click="setAlpha(0)">0</button>
            <button type="button" :class="{ active: globalParams.alpha === 0.3 }" @click="setAlpha(0.3)">0.3</button>
            <button type="button" :class="{ active: globalParams.alpha === 1 }" @click="setAlpha(1)">1</button>
          </span>
        </label>
        <el-input-number
          v-model="globalParams.alpha"
          :disabled="readonly"
          :min="0"
          :max="1"
          :step="0.05"
          :precision="2"
          controls-position="right"
          size="small"
          style="width: 100%"
          @change="$emit('change')"
        />
      </div>

      <!-- 7. 全局建成年代 -->
      <div class="g-item g-item-wide">
        <label class="g-label">建成年代（全局一键联动）</label>
        <el-select
          v-model="globalParams.era"
          :disabled="readonly"
          size="small"
          style="width: 100%"
          @change="$emit('global-era-change')"
        >
          <el-option v-for="e in ERA_OPTIONS" :key="e.code" :label="e.label" :value="e.code" />
        </el-select>
      </div>

      <!-- 8. 供暖末端 -->
      <div class="g-item">
        <label class="g-label">供暖末端</label>
        <el-select
          v-model="globalParams.terminal"
          :disabled="readonly"
          size="small"
          style="width: 100%"
          @change="$emit('change')"
        >
          <el-option v-for="t in TERMINAL_OPTIONS" :key="t.code" :label="t.label" :value="t.code" />
        </el-select>
      </div>

      <!-- 9. 计入得热 -->
      <div class="g-item">
        <label class="g-label">计入得热（算白天净负荷）</label>
        <div class="gain-switch-row">
          <el-switch
            v-model="globalParams.includeGains"
            :disabled="readonly"
            active-text="是"
            inactive-text="否"
            inline-prompt
            @change="$emit('change')"
          />
          <el-select
            v-model="globalParams.solarLevel"
            :disabled="readonly || !globalParams.includeGains"
            size="small"
            style="width: 92px"
            @change="$emit('change')"
          >
            <el-option v-for="s in SOLAR_LEVEL_OPTIONS" :key="s.code" :label="s.label" :value="s.code" />
          </el-select>
        </div>
      </div>
    </div>

    <!-- 当前所选城市 GB 50736-2012 完整气象参数摘要条 -->
    <div v-if="selectedCity && !globalParams.customCity" class="meteo-strip">
      <span class="meteo-badge">GB 50736 气象参数</span>
      <span class="meteo-item"><b>{{ selectedCity.name }}</b><template v-if="selectedCity.stationId"> (站号 {{ selectedCity.stationId }})</template></span>
      <span class="meteo-item">供暖室外：<b>{{ fmt1(selectedCity.outdoorTempC) }} ℃</b></span>
      <span v-if="selectedCity.winterVentilationTempC != null" class="meteo-item">冬通/冬空：<b>{{ fmt1(selectedCity.winterVentilationTempC) }} / {{ fmt1(selectedCity.winterAcTempC) }} ℃</b></span>
      <span v-if="selectedCity.winterAvgWindSpeed != null" class="meteo-item">冬季风速：<b>{{ fmt1(selectedCity.winterAvgWindSpeed) }} m/s</b></span>
      <span v-if="selectedCity.winterPressureHpa != null" class="meteo-item">冬气压：<b>{{ fmt1(selectedCity.winterPressureHpa) }} hPa</b></span>
      <span v-if="selectedCity.daysLe5C != null" class="meteo-item">≤5℃采暖期：<b>{{ selectedCity.daysLe5C }} 天</b> ({{ selectedCity.periodLe5C }}，均 {{ fmt1(selectedCity.avgTempLe5C) }}℃)</span>
      <span v-if="selectedCity.summerAcDryBulbC != null" class="meteo-item">夏空干/湿球：<b>{{ fmt1(selectedCity.summerAcDryBulbC) }} / {{ fmt1(selectedCity.summerAcWetBulbC) }} ℃</b></span>
      <span v-if="selectedCity.elevationM != null" class="meteo-item">海拔：<b>{{ Math.round(selectedCity.elevationM) }} m</b></span>
    </div>
  </el-card>
</template>

<script setup>
import { ref, computed } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/store/authStore'
import {
  BUILDING_TYPE_OPTIONS,
  CUSTOM_CITY_KEY,
  ERA_OPTIONS,
  SOLAR_LEVEL_OPTIONS,
  TERMINAL_OPTIONS
} from '@/utils/heatLoadUtils'

const router = useRouter()
const authStore = useAuthStore()
const canManageWeather = computed(() => authStore.hasPermi('ops:weather:view'))

const props = defineProps({
  globalParams: { type: Object, required: true },
  paramsLib: { type: Object, default: () => ({ cities: [] }) },
  localChecks: { type: Object, default: () => ({ areaAligned: true, personsAligned: true, areaSumM2: 0, personsSum: 0 }) },
  readonly: { type: Boolean, default: false }
})

const emit = defineEmits(['change', 'global-era-change'])

const cityKeyword = ref('')
const cityOptions = computed(() => props.paramsLib?.cities || [])

const filteredCityOptions = computed(() => {
  const kw = cityKeyword.value.trim().toLowerCase()
  if (!kw) return cityOptions.value
  return cityOptions.value.filter((c) => {
    const hay = [c.name, c.leagueCity, c.stationName, c.stationId, c.key, ...(c.aliases || [])]
      .filter(Boolean)
      .join(' ')
      .toLowerCase()
    return hay.includes(kw)
  })
})

const selectedCity = computed(() => {
  if (!props.globalParams || props.globalParams.customCity) return null
  return cityOptions.value.find((c) => c.key === props.globalParams.cityKey) || null
})

const tempOutOfSyncWithDb = computed(() => {
  if (!selectedCity.value || props.globalParams.outdoorTempC === null || props.globalParams.outdoorTempC === undefined) {
    return false
  }
  return Math.abs(Number(selectedCity.value.outdoorTempC) - Number(props.globalParams.outdoorTempC)) > 1e-4
})

const currentTerminalHint = computed(() => {
  const hit = TERMINAL_OPTIONS.find((t) => t.code === props.globalParams.terminal)
  return hit ? hit.hint : ''
})

function filterCityOptions(val) {
  cityKeyword.value = val || ''
}

function onCityDropdownVisible(visible) {
  if (!visible) cityKeyword.value = ''
}

function fmt1(v) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return '-'
  return Number(v).toFixed(1)
}

function goWeatherManage() {
  router.push('/ops/weather-param')
}

function syncOutdoorTempFromDb() {
  if (!selectedCity.value) return
  props.globalParams.outdoorTempC = selectedCity.value.outdoorTempC
  props.globalParams.outdoorTempSource = selectedCity.value.source
  emit('change')
}

function handleCitySelect(key) {
  if (key === CUSTOM_CITY_KEY) {
    props.globalParams.customCity = true
    props.globalParams.cityKey = CUSTOM_CITY_KEY
    props.globalParams.cityMatchBy = 'MANUAL'
    if (!props.globalParams.cityName) props.globalParams.cityName = ''
    props.globalParams.outdoorTempSource = props.globalParams.outdoorTempSource || ''
  } else {
    const city = cityOptions.value.find((c) => c.key === key)
    if (city) {
      props.globalParams.customCity = false
      props.globalParams.cityKey = city.key
      props.globalParams.cityName = city.name
      props.globalParams.outdoorTempC = city.outdoorTempC
      props.globalParams.outdoorTempSource = city.source
      props.globalParams.cityMatchBy = 'MANUAL'
    }
  }
  emit('change')
}

function setAlpha(val) {
  props.globalParams.alpha = val
  emit('change')
}

function syncAreaFromZones() {
  props.globalParams.totalAreaM2 = props.localChecks.areaSumM2
  emit('change')
}

function syncPersonsFromZones() {
  props.globalParams.totalPersons = props.localChecks.personsSum
  emit('change')
}
</script>

<style scoped>
.global-bar-card {
  margin-bottom: 14px;
}
.card-head-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.head-meta-tags {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.global-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
  gap: 12px 14px;
  align-items: end;
}
.g-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.g-item-wide {
  grid-column: span 1;
}
.g-label {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  font-size: 12px;
  font-weight: 600;
  color: var(--es-text-secondary, #475569);
  line-height: 1.35;
  gap: 4px;
}
.city-opt-row {
  display: flex;
  justify-content: space-between;
  gap: 10px;
}
.city-opt-sub {
  font-size: 11px;
  color: #64748b;
  font-variant-numeric: tabular-nums;
}
.alpha-presets {
  display: inline-flex;
  gap: 3px;
}
.alpha-presets button {
  border: 1px solid rgba(148, 163, 184, 0.35);
  background: #f8fafc;
  color: #475569;
  border-radius: 4px;
  font-size: 11px;
  padding: 0 5px;
  line-height: 18px;
  cursor: pointer;
}
.alpha-presets button.active {
  border-color: var(--es-primary, #1d4ed8);
  background: rgba(29, 78, 216, 0.1);
  color: var(--es-primary, #1d4ed8);
  font-weight: 700;
}
.gain-switch-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.is-pending-manual :deep(.el-input__wrapper:not(.is-focus)) {
  box-shadow: 0 0 0 1px rgba(217, 119, 6, 0.52) inset;
  background: rgba(255, 251, 235, 0.65);
}
.is-unaligned :deep(.el-input__wrapper:not(.is-focus)) {
  box-shadow: 0 0 0 1px rgba(220, 38, 38, 0.5) inset;
  background: rgba(254, 242, 242, 0.58);
}
.meteo-strip {
  margin-top: 12px;
  padding: 7px 12px;
  border-radius: 8px;
  background: rgba(29, 78, 216, 0.045);
  border: 1px solid rgba(29, 78, 216, 0.16);
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 14px;
  font-size: 12px;
  color: #334155;
  font-variant-numeric: tabular-nums;
}
.meteo-badge {
  background: #1d4ed8;
  color: #ffffff;
  font-size: 11px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 4px;
}
.meteo-item b {
  color: #0b1730;
}
@media (max-width: 768px) {
  .global-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }
  .g-item-wide {
    grid-column: 1 / -1;
  }
}
@media (max-width: 480px) {
  .global-grid {
    grid-template-columns: 1fr;
  }
}
</style>
