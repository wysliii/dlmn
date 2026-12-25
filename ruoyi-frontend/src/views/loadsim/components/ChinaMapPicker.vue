<template>
  <div class="china-map-picker-root">
    <div v-if="isExpanded" class="map-expand-backdrop" @click="setExpanded(false)"></div>

    <div :class="['china-map-picker', { 'is-expanded': isExpanded }]">
      <!-- 单行紧凑顶栏 -->
      <div class="picker-header">
        <div class="header-left">
          <el-radio-group v-if="amapConfigured" v-model="mapMode" size="small" @change="handleModeChange">
            <el-radio-button label="builtin">离线经纬图</el-radio-button>
            <el-radio-button label="amap">高德地图</el-radio-button>
          </el-radio-group>
          <span v-else class="header-title">离线经纬选点图（免 Key）</span>
        </div>

        <div class="header-right">
          <el-button
            v-if="!isExpanded"
            size="small"
            type="primary"
            plain
            @click="toggleExpand"
          >
            <el-icon style="margin-right: 4px"><FullScreen /></el-icon>
            放大选点
          </el-button>
          <el-button
            v-else
            size="small"
            @click="setExpanded(false)"
          >
            <el-icon style="margin-right: 4px"><Close /></el-icon>
            退出放大
          </el-button>
        </div>
      </div>

      <!-- 模式 1：内置 ECharts 中国经纬度网格交互选点画布 -->
      <div
        v-show="!amapConfigured || mapMode === 'builtin'"
        :class="['map-canvas-wrap', 'is-builtin', { 'is-expanded-canvas': isExpanded }]"
      >
        <div ref="echartsMapRef" class="map-canvas"></div>
        <AmapLocateButton
          class="builtin-locate-btn"
          theme="light"
          size="md"
          :loading="locatingUser"
          :located="Boolean(userLocation)"
          title="查看当前位置"
          @click="handleLocateCurrentPosition"
        />
      </div>

      <!-- 模式 2：高德在线地图选点（仅在运维管理 -> 地图管理中配置并启用后显示） -->
      <div
        v-if="amapConfigured"
        v-show="mapMode === 'amap'"
        :class="['map-canvas-wrap', 'is-amap', { 'is-expanded-canvas': isExpanded }]"
      >
        <!-- 左上角悬浮搜索胶囊 + 贴合式下拉面板 -->
        <div
          v-if="amapReady"
          :class="['amap-floating-search', { 'is-expanded-search': isExpanded }]"
        >
          <div class="search-input-row">
            <el-input
              v-model="searchKeyword"
              size="small"
              clearable
              placeholder="搜索地名、园区、学校或地址"
              @focus="handleSearchFocus"
              @input="handleSearchInput"
              @keyup.enter="handleSearchSubmit()"
              @clear="clearSearchResults"
            >
              <template #prefix>
                <el-icon><Search /></el-icon>
              </template>
            </el-input>
            <el-button
              size="small"
              type="primary"
              :loading="searching"
              @click="handleSearchSubmit()"
            >
              搜索
            </el-button>
          </div>

          <div
            v-if="searchDropdownVisible && (searchResults.length > 0 || searchCities.length > 0 || searchError)"
            :class="['search-dropdown-body', { 'is-expanded-dropdown': isExpanded }]"
          >
            <div class="search-dropdown-header">
              <span v-if="searchError">搜索提示</span>
              <span v-else-if="searchCities.length > 0">多个城市包含匹配结果，点击城市进一步筛选</span>
              <span v-else>匹配地点（{{ searchResults.length }}）</span>
              <el-button link size="small" @click="searchDropdownVisible = false">收起</el-button>
            </div>

            <div v-if="searchError" class="search-error-tip">
              {{ searchError }}
            </div>

            <ul v-else-if="searchCities.length > 0" class="search-result-list">
              <li
                v-for="city in searchCities"
                :key="city.id"
                class="search-result-item"
                @click="handleSearchSubmit(city.adcode || city.name, city.name)"
              >
                <div class="poi-main">
                  <div class="poi-name">{{ city.name }}</div>
                  <div class="poi-addr">
                    {{ city.count > 0 ? `约 ${city.count} 个匹配地点` : '点击限定该城市搜索' }}
                  </div>
                </div>
                <span class="poi-action">筛选</span>
              </li>
            </ul>

            <ul v-else class="search-result-list">
              <li
                v-for="item in searchResults"
                :key="item.id"
                class="search-result-item"
                @click="handleSelectSearchResult(item)"
              >
                <div class="poi-main">
                  <div class="poi-name">{{ item.name }}</div>
                  <div v-if="item.fullAddress" class="poi-addr">{{ item.fullAddress }}</div>
                </div>
                <span class="poi-action">{{ item.hasLocation ? '定位' : '解析定位' }}</span>
              </li>
            </ul>
          </div>
        </div>

        <!-- 右上角悬浮 标准 / 卫星 分段切换 -->
        <div v-if="amapReady" class="amap-layer-switch" role="group" aria-label="地图图层切换">
          <button
            type="button"
            :class="['layer-btn', { active: mapLayerType === 'standard' }]"
            @click="setMapLayer('standard')"
          >
            标准
          </button>
          <button
            type="button"
            :class="['layer-btn', { active: mapLayerType === 'satellite' }]"
            @click="setMapLayer('satellite')"
          >
            卫星
          </button>
        </div>

        <AmapLocateButton
          v-if="amapReady"
          class="amap-locate-btn"
          theme="light"
          size="md"
          :loading="locatingUser"
          :located="Boolean(userLocation)"
          title="查看当前位置"
          @click="handleLocateCurrentPosition"
        />

        <div v-if="!amapReady" class="amap-placeholder">
          <p style="margin: 0 0 8px 0; font-weight: 600; color: #303133">
            {{ amapLoading ? '正在加载高德在线地图...' : '高德地图交互选点模式' }}
          </p>
          <p style="margin: 0 0 10px 0; font-size: 12px; color: #606266">
            {{ amapError || '正在使用「运维管理 → 地图管理」中配置的高德 Key 初始化地图。' }}
          </p>
          <el-button size="small" type="primary" plain :loading="amapLoading" @click="initAmapInstance">
            重新加载
          </el-button>
        </div>
        <div v-show="amapReady" ref="amapContainerRef" class="map-canvas"></div>
      </div>

      <!-- 放大选点底部坐标确认栏 -->
      <div v-if="isExpanded" class="expanded-footer">
        <div class="expanded-coords">
          <span><strong>WGS-84：</strong>{{ Number(wgsLon).toFixed(6) }}°E, {{ Number(wgsLat).toFixed(6) }}°N</span>
          <span><strong>GCJ-02：</strong>{{ currentGcjPair[0].toFixed(6) }}°E, {{ currentGcjPair[1].toFixed(6) }}°N</span>
          <span v-if="matchedGrid">
            <strong>最近网格：</strong>{{ matchedGrid.province }} {{ matchedGrid.city }} ({{ matchedGrid.distanceKm }} km)
          </span>
        </div>
        <el-button size="small" type="primary" @click="setExpanded(false)">
          确认选点并收起
        </el-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import echarts from '@/utils/echarts'
import AmapLocateButton from '@/components/map/AmapLocateButton.vue'
import { gcj02ToWgs84Exact, parseCoordPairText, wgs84ToGcj02 } from '@/utils/coordTransform'
import { useMapConfigStore } from '@/store/mapConfigStore'
import { DEFAULT_AMAP_PLUGINS, ensureAmapPlugins, loadAmapSdk } from '@/utils/amapLoader'
import { resolveEffectiveMapMode } from '@/utils/mapConfigUtils'
import { locateCurrentPosition } from '@/utils/mapGeolocation'
import { createAmapTeardropMarkerContent, createAmapUserLocationOverlay } from '@/utils/amapLocationOverlay'
import {
  formatAmapSearchError,
  normalizeAmapCityList,
  normalizeAmapPoiList,
  parseAmapLocation
} from '@/utils/amapSearchUtils'
import { extractAddressFromAmapRegeocode } from '@/utils/projectLocationUtils'

const props = defineProps({
  wgsLat: { type: Number, required: true },
  wgsLon: { type: Number, required: true },
  weatherGrids: { type: Array, default: () => [] },
  matchedGrid: { type: Object, default: null },
  defaultMapMode: { type: String, default: 'builtin' }
})

const emit = defineEmits(['pick', 'resolve-address'])

const mapConfigStore = useMapConfigStore()
const amapConfigured = computed(() => mapConfigStore.configured)

const mapMode = ref('builtin')
const isExpanded = ref(false)
const mapLayerType = ref('standard')
const echartsMapRef = ref(null)
const amapContainerRef = ref(null)

const amapLoading = ref(false)
const amapReady = ref(false)
const amapError = ref('')
const locatingUser = ref(false)
const userLocation = ref(null)

const searchKeyword = ref('')
const searching = ref(false)
const searchResults = ref([])
const searchCities = ref([])
const searchError = ref('')
const searchDropdownVisible = ref(false)

let echartsInstance = null
let resizeObserver = null
let amapResizeObserver = null
let amapMap = null
let amapMarker = null
let amapUserLocOverlay = null
let defaultLayer = null
let satelliteLayer = null
let roadNetLayer = null
let amapAutoComplete = null
let amapPlaceSearch = null
let amapGeocoder = null
let searchDebounceTimer = null
let searchTimeoutTimer = null
let searchSeq = 0
let reverseGeoSeq = 0
let prevBodyOverflow = null

// 中国大陆简化参考轮廓（WGS-84，仅用于视觉地理参考与免 Key 选点背景）
const CHINA_OUTLINE_COORDS = [
  [121.6, 53.3], [126.9, 51.6], [134.8, 48.4], [130.9, 42.7], [124.4, 39.9],
  [121.6, 38.9], [117.7, 39.0], [122.4, 37.4], [119.5, 34.8], [121.9, 31.1],
  [121.4, 28.4], [119.5, 25.5], [116.7, 23.3], [114.1, 22.3], [110.4, 20.0],
  [108.0, 21.5], [104.0, 22.6], [101.2, 21.4], [97.8, 24.0], [97.5, 28.1],
  [92.0, 27.8], [88.9, 27.4], [85.2, 28.3], [79.0, 32.5], [75.0, 37.3],
  [73.5, 39.5], [76.2, 41.2], [80.3, 44.8], [86.0, 48.8], [91.0, 46.8],
  [97.0, 42.8], [104.5, 41.8], [111.8, 43.8], [117.5, 49.5], [121.6, 53.3]
]

const FALLBACK_REF_CITIES = [
  { city: '北京市', province: '北京市', lat: 39.9042, lon: 116.4074, dataSource: 'NSRDB' },
  { city: '上海市', province: '上海市', lat: 31.2304, lon: 121.4737, dataSource: 'NSRDB' },
  { city: '广州市', province: '广东省', lat: 23.1291, lon: 113.2644, dataSource: 'NSRDB' },
  { city: '成都市', province: '四川省', lat: 30.5728, lon: 104.0668, dataSource: 'NSRDB' },
  { city: '西安市', province: '陕西省', lat: 34.3416, lon: 108.9398, dataSource: 'NSRDB' },
  { city: '武汉市', province: '湖北省', lat: 30.5928, lon: 114.3055, dataSource: 'NSRDB' },
  { city: '哈尔滨市', province: '黑龙江省', lat: 45.8038, lon: 126.535, dataSource: 'NSRDB' },
  { city: '拉萨市', province: '西藏自治区', lat: 29.65, lon: 91.1, dataSource: 'NSRDB' },
  { city: '兰州市', province: '甘肃省', lat: 36.0611, lon: 103.8343, dataSource: 'NSRDB' },
  { city: '乌鲁木齐市', province: '新疆', lat: 43.8256, lon: 87.6168, dataSource: 'NSRDB' },
  { city: '喀什市', province: '新疆', lat: 39.4677, lon: 75.9897, dataSource: 'PVGIS' },
  { city: '和田市', province: '新疆', lat: 37.1142, lon: 79.9222, dataSource: 'PVGIS' }
]

const displayGridPoints = computed(() => {
  if (Array.isArray(props.weatherGrids) && props.weatherGrids.length > 0) {
    return props.weatherGrids
  }
  return FALLBACK_REF_CITIES
})

const currentGcjPair = computed(() => wgs84ToGcj02(props.wgsLon, props.wgsLat))

function clearSearchTimeout() {
  if (searchTimeoutTimer) {
    clearTimeout(searchTimeoutTimer)
    searchTimeoutTimer = null
  }
}

function clearSearchResults() {
  if (searchDebounceTimer) {
    clearTimeout(searchDebounceTimer)
    searchDebounceTimer = null
  }
  clearSearchTimeout()
  searchSeq++
  searching.value = false
  searchResults.value = []
  searchCities.value = []
  searchError.value = ''
  searchDropdownVisible.value = false
}

let isUnmounted = false
let amapInitSeq = 0

function destroyAmapInstance() {
  amapInitSeq++
  reverseGeoSeq++
  clearSearchResults()
  amapLoading.value = false
  if (amapResizeObserver) {
    amapResizeObserver.disconnect()
    amapResizeObserver = null
  }
  if (amapUserLocOverlay) {
    amapUserLocOverlay.destroy()
    amapUserLocOverlay = null
  }
  if (amapMap) {
    amapMap.destroy()
    amapMap = null
  }
  amapMarker = null
  defaultLayer = null
  satelliteLayer = null
  roadNetLayer = null
  amapAutoComplete = null
  amapPlaceSearch = null
  amapGeocoder = null
  mapLayerType.value = 'standard'
  amapReady.value = false
  amapError.value = ''
}

function setExpanded(nextExpanded) {
  const target = Boolean(nextExpanded)
  if (isExpanded.value === target) return
  isExpanded.value = target

  if (target) {
    prevBodyOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
  } else if (prevBodyOverflow !== null) {
    document.body.style.overflow = prevBodyOverflow
    prevBodyOverflow = null
  }

  nextTick(() => {
    echartsInstance?.resize()
    amapMap?.resize()
    setTimeout(() => {
      echartsInstance?.resize()
      amapMap?.resize()
    }, 80)
  })
}

function toggleExpand() {
  setExpanded(!isExpanded.value)
}

function handleEscKeydown(e) {
  if (e.key !== 'Escape') return
  if (searchDropdownVisible.value) {
    searchDropdownVisible.value = false
    return
  }
  if (isExpanded.value) {
    setExpanded(false)
  }
}

function reverseGeocodeAmapPoint(gcjLon, gcjLat, wgsLon, wgsLat, label = '高德地图选点') {
  const seq = ++reverseGeoSeq
  ensureSearchPlugins()
    .then((ready) => {
      if (!ready || !amapGeocoder || typeof amapGeocoder.getAddress !== 'function' || seq !== reverseGeoSeq) {
        return
      }
      amapGeocoder.getAddress([gcjLon, gcjLat], (status, result) => {
        if (seq !== reverseGeoSeq) return
        if (status === 'complete' && result?.regeocode) {
          emit('resolve-address', {
            lon: Number(wgsLon.toFixed(6)),
            lat: Number(wgsLat.toFixed(6)),
            ...extractAddressFromAmapRegeocode(result.regeocode),
            cityLabel: label
          })
        }
      })
    })
    .catch(() => {})
}

function applyPickedAmapPoint(gcjLon, gcjLat, label = '高德地图选点', targetZoom = null, extraMeta = null) {
  const [wgsLon, wgsLat] = gcj02ToWgs84Exact(gcjLon, gcjLat)
  if (amapMarker) {
    amapMarker.setPosition([gcjLon, gcjLat])
  }
  if (amapMap && targetZoom != null) {
    amapMap.setZoomAndCenter(targetZoom, [gcjLon, gcjLat])
  }
  emit('pick', {
    lon: Number(wgsLon.toFixed(6)),
    lat: Number(wgsLat.toFixed(6)),
    sourceCrs: 'GCJ-02',
    rawGcjLon: Number(gcjLon.toFixed(6)),
    rawGcjLat: Number(gcjLat.toFixed(6)),
    cityLabel: label,
    fullAddress: extraMeta?.fullAddress || '',
    district: extraMeta?.district || ''
  })
  reverseGeocodeAmapPoint(gcjLon, gcjLat, wgsLon, wgsLat, label)
}

function setMapLayer(type) {
  if (!amapMap) return
  if (type === 'satellite') {
    if (!satelliteLayer) return
    defaultLayer?.hide?.()
    satelliteLayer.show?.()
    roadNetLayer?.show?.()
    mapLayerType.value = 'satellite'
    return
  }
  satelliteLayer?.hide?.()
  roadNetLayer?.hide?.()
  defaultLayer?.show?.()
  mapLayerType.value = 'standard'
}

async function ensureSearchPlugins() {
  const AMap = window.AMap
  if (!AMap) return false
  if (!amapPlaceSearch || !amapAutoComplete || !amapGeocoder) {
    await ensureAmapPlugins(AMap, DEFAULT_AMAP_PLUGINS)
    if (!amapAutoComplete && AMap.AutoComplete) {
      amapAutoComplete = new AMap.AutoComplete({ city: '全国' })
    }
    if (!amapPlaceSearch && AMap.PlaceSearch) {
      amapPlaceSearch = new AMap.PlaceSearch({
        pageSize: 10,
        pageIndex: 1,
        city: '全国',
        extensions: 'base'
      })
    }
    if (!amapGeocoder && AMap.Geocoder) {
      amapGeocoder = new AMap.Geocoder({ city: '全国' })
    }
  }
  return Boolean(amapPlaceSearch || amapGeocoder || amapAutoComplete)
}

function handleSearchFocus() {
  if (
    searchResults.value.length > 0 ||
    searchCities.value.length > 0 ||
    searchError.value
  ) {
    searchDropdownVisible.value = true
  }
}

function handleSearchInput(val) {
  const kw = String(val || '').trim()
  if (searchDebounceTimer) {
    clearTimeout(searchDebounceTimer)
    searchDebounceTimer = null
  }
  searchError.value = ''
  searchCities.value = []
  if (kw.length < 2 || parseCoordPairText(kw)) {
    searchResults.value = []
    searchDropdownVisible.value = false
    return
  }
  searchDebounceTimer = setTimeout(() => {
    runAutoCompleteSearch(kw)
  }, 300)
}

function formatSearchDiagnostic(status, result) {
  const baseMsg = formatAmapSearchError(status, result)
  const hasSec = Boolean(mapConfigStore.amapSecurityCode && mapConfigStore.amapSecurityCode.trim())
  if (!hasSec && (status === 'error' || status === 'timeout') && !baseMsg.includes('securityJsCode')) {
    return `${baseMsg}（检测到当前未填写安全密钥 securityJsCode，请前往「运维管理 → 地图管理」补充后保存）`
  }
  return baseMsg
}

async function runAutoCompleteSearch(kw) {
  if (!amapReady.value) return
  await ensureSearchPlugins()
  if (!amapAutoComplete) return
  const seq = ++searchSeq
  amapAutoComplete.search(kw, (status, result) => {
    if (seq !== searchSeq) return
    if (status === 'complete' && result?.tips) {
      const items = normalizeAmapPoiList(result.tips)
      searchCities.value = []
      searchResults.value = items
      searchError.value = ''
      searchDropdownVisible.value = items.length > 0
    } else if (status === 'error') {
      console.warn('[AMap Search]', status, result)
      searchResults.value = []
      searchCities.value = []
      searchError.value = formatSearchDiagnostic(status, result)
      searchDropdownVisible.value = true
    } else {
      searchResults.value = []
      searchCities.value = []
      searchDropdownVisible.value = false
    }
  })
}

function runGeocoderFallback(kw, seq, onNoResult) {
  if (!amapGeocoder) {
    onNoResult()
    return
  }
  amapGeocoder.getLocation(kw, (gStatus, gResult) => {
    if (seq !== searchSeq) return
    clearSearchTimeout()
    searching.value = false
    if (gStatus === 'complete' && Array.isArray(gResult?.geocodes) && gResult.geocodes.length > 0) {
      const mapped = gResult.geocodes.map((g, idx) => ({
        id: `geo_${idx}`,
        name: g.formattedAddress || kw,
        district: g.district || g.city || g.province || '',
        address: '',
        location: g.location
      }))
      const items = normalizeAmapPoiList(mapped)
      if (items.length > 0) {
        searchCities.value = []
        searchResults.value = items
        searchError.value = ''
        searchDropdownVisible.value = true
        return
      }
    }
    if (gStatus === 'error') {
      console.warn('[AMap Search]', gStatus, gResult)
      searchCities.value = []
      searchResults.value = []
      searchError.value = formatSearchDiagnostic(gStatus, gResult)
      searchDropdownVisible.value = true
      return
    }
    onNoResult()
  })
}

async function handleSearchSubmit(cityAdcode = '', cityLabel = '') {
  const kw = searchKeyword.value.trim()
  const adcode = typeof cityAdcode === 'string' ? cityAdcode.trim() : ''
  const filterCityName = typeof cityLabel === 'string' ? cityLabel.trim() : ''

  if (searchDebounceTimer) {
    clearTimeout(searchDebounceTimer)
    searchDebounceTimer = null
  }
  if (!kw) {
    clearSearchResults()
    return
  }

  // 支持直接在搜索框输入经纬度坐标快速定位
  const directCoord = parseCoordPairText(kw)
  if (directCoord) {
    searchDropdownVisible.value = false
    searchError.value = ''
    applyPickedAmapPoint(
      directCoord.lon,
      directCoord.lat,
      `坐标定位 (${directCoord.lon.toFixed(4)}, ${directCoord.lat.toFixed(4)})`,
      16
    )
    return
  }

  if (!amapReady.value) return

  const ready = await ensureSearchPlugins()
  if (!ready) {
    searchResults.value = []
    searchCities.value = []
    searchError.value = '高德搜索插件未就绪，请点击「重新加载」后重试'
    searchDropdownVisible.value = true
    return
  }

  clearSearchTimeout()
  const seq = ++searchSeq
  searching.value = true
  searchError.value = ''
  searchCities.value = []
  searchDropdownVisible.value = true

  searchTimeoutTimer = setTimeout(() => {
    if (seq !== searchSeq) return
    searching.value = false
    searchResults.value = []
    searchCities.value = []
    searchError.value = formatSearchDiagnostic('timeout', null)
    searchDropdownVisible.value = true
  }, 6000)

  const handleEmpty = () => {
    clearSearchTimeout()
    searching.value = false
    searchResults.value = []
    searchCities.value = []
    searchError.value = formatAmapSearchError('no_data', null)
    searchDropdownVisible.value = true
  }

  if (amapPlaceSearch) {
    const scopeCity = adcode || '全国'
    if (typeof amapPlaceSearch.setCity === 'function') {
      amapPlaceSearch.setCity(scopeCity)
    }
    if (typeof amapPlaceSearch.setCityLimit === 'function') {
      amapPlaceSearch.setCityLimit(Boolean(adcode))
    }

    amapPlaceSearch.search(kw, (status, result) => {
      if (seq !== searchSeq) return

      if (status === 'complete' && result?.poiList?.pois?.length > 0) {
        const items = normalizeAmapPoiList(result.poiList.pois)
        if (items.length > 0) {
          clearSearchTimeout()
          searching.value = false
          searchCities.value = []
          searchResults.value = items
          searchError.value = ''
          searchDropdownVisible.value = true
          return
        }
      }

      if (status === 'complete' && result?.cityList?.length > 0 && !adcode) {
        const cities = normalizeAmapCityList(result.cityList)
        if (cities.length > 0) {
          clearSearchTimeout()
          searching.value = false
          searchResults.value = []
          searchCities.value = cities
          searchError.value = ''
          searchDropdownVisible.value = true
          return
        }
      }

      if (status === 'error') {
        console.warn('[AMap Search]', status, result)
        clearSearchTimeout()
        searching.value = false
        searchResults.value = []
        searchCities.value = []
        searchError.value = formatSearchDiagnostic(status, result)
        searchDropdownVisible.value = true
        return
      }

      const geoQuery = filterCityName ? `${filterCityName} ${kw}` : kw
      runGeocoderFallback(geoQuery, seq, handleEmpty)
    })
  } else {
    const geoQuery = filterCityName ? `${filterCityName} ${kw}` : kw
    runGeocoderFallback(geoQuery, seq, handleEmpty)
  }
}

async function handleSelectSearchResult(item) {
  if (!item) return
  if (item.hasLocation && item.lng != null && item.lat != null) {
    searchKeyword.value = item.name
    searchDropdownVisible.value = false
    applyPickedAmapPoint(item.lng, item.lat, item.name, 16, {
      fullAddress: item.fullAddress,
      district: item.district
    })
    return
  }

  await ensureSearchPlugins()
  const queryText = [item.district, item.name].filter(Boolean).join(' ') || item.name
  clearSearchTimeout()
  const seq = ++searchSeq
  searching.value = true

  searchTimeoutTimer = setTimeout(() => {
    if (seq !== searchSeq) return
    searching.value = false
    searchError.value = formatSearchDiagnostic('timeout', null)
    searchDropdownVisible.value = true
  }, 6000)

  const finishLocate = (loc, errMsg = '') => {
    clearSearchTimeout()
    searching.value = false
    if (!loc) {
      searchError.value = errMsg || '未能解析该地点的精确坐标，请换一个关键词或直接在地图上点击'
      searchDropdownVisible.value = true
      return
    }
    searchKeyword.value = item.name
    searchDropdownVisible.value = false
    applyPickedAmapPoint(loc.lng, loc.lat, item.name, 16, {
      fullAddress: item.fullAddress,
      district: item.district
    })
  }

  if (amapPlaceSearch) {
    if (typeof amapPlaceSearch.setCity === 'function') {
      amapPlaceSearch.setCity('全国')
    }
    if (typeof amapPlaceSearch.setCityLimit === 'function') {
      amapPlaceSearch.setCityLimit(false)
    }
    amapPlaceSearch.search(queryText, (status, result) => {
      if (seq !== searchSeq) return
      if (status === 'complete' && result?.poiList?.pois?.length > 0) {
        const items = normalizeAmapPoiList(result.poiList.pois)
        const withCoord = items.find((p) => p.hasLocation)
        if (withCoord) {
          finishLocate({ lng: withCoord.lng, lat: withCoord.lat })
          return
        }
      }
      if (status === 'error') {
        console.warn('[AMap Search]', status, result)
        finishLocate(null, formatSearchDiagnostic(status, result))
        return
      }
      if (amapGeocoder) {
        amapGeocoder.getLocation(queryText, (gStatus, gResult) => {
          if (seq !== searchSeq) return
          const loc =
            gStatus === 'complete' && gResult?.geocodes?.length > 0
              ? parseAmapLocation(gResult.geocodes[0].location)
              : null
          if (gStatus === 'error') {
            console.warn('[AMap Search]', gStatus, gResult)
          }
          const err = gStatus === 'error' ? formatSearchDiagnostic(gStatus, gResult) : ''
          finishLocate(loc, err)
        })
      } else {
        finishLocate(null)
      }
    })
  } else if (amapGeocoder) {
    amapGeocoder.getLocation(queryText, (gStatus, gResult) => {
      if (seq !== searchSeq) return
      const loc =
        gStatus === 'complete' && gResult?.geocodes?.length > 0
          ? parseAmapLocation(gResult.geocodes[0].location)
          : null
      if (gStatus === 'error') {
        console.warn('[AMap Search]', gStatus, gResult)
      }
      const err = gStatus === 'error' ? formatSearchDiagnostic(gStatus, gResult) : ''
      finishLocate(loc, err)
    })
  } else {
    clearSearchTimeout()
    searching.value = false
  }
}

function renderBuiltinMap() {
  if (!echartsInstance) return

  const eastGridData = []
  const westGridData = []
  for (const g of displayGridPoints.value) {
    const lon = Number(g.lon)
    const lat = Number(g.lat)
    if (!Number.isFinite(lon) || !Number.isFinite(lat)) continue
    const item = {
      name: g.city || g.regionCode || '气象网格',
      value: [lon, lat],
      meta: g
    }
    if (lon < 80) {
      westGridData.push(item)
    } else {
      eastGridData.push(item)
    }
  }

  const linkLineData =
    props.matchedGrid && props.matchedGrid.lon != null && props.matchedGrid.lat != null
      ? [
          [props.wgsLon, props.wgsLat],
          [Number(props.matchedGrid.lon), Number(props.matchedGrid.lat)]
        ]
      : []

  const option = {
    backgroundColor: '#f7fbff',
    grid: { left: 48, right: 20, top: 34, bottom: 36 },
    tooltip: {
      trigger: 'item',
      formatter: (params) => {
        if (params.seriesName === '已选电站 (WGS-84)') {
          return `<strong>已选测算点 (WGS-84)</strong><br/>经度: ${Number(params.value[0]).toFixed(6)}°E<br/>纬度: ${Number(params.value[1]).toFixed(6)}°N`
        }
        if (params.seriesName === '当前位置') {
          const loc = userLocation.value
          const accText = loc?.isApproximate
            ? `城市级 IP 近似定位${loc.city ? `（${loc.city}）` : ''}`
            : loc?.accuracy
              ? `精度 ±${Math.round(loc.accuracy)}m`
              : '浏览器 GPS 定位'
          return `<strong>当前位置</strong><br/>WGS-84: ${Number(params.value[0]).toFixed(6)}°E, ${Number(params.value[1]).toFixed(6)}°N<br/>${accText}<br/><span style="color:#1677ff">点击可选中当前位置</span>`
        }
        const meta = params.data?.meta
        if (meta) {
          return `<strong>${meta.province || ''} ${meta.city || params.name}</strong><br/>WGS-84: ${Number(meta.lon).toFixed(4)}°E, ${Number(meta.lat).toFixed(4)}°N<br/>数据源: ${meta.dataSource || '-'}<br/><span style="color:#409EFF">点击直接选中该城市坐标</span>`
        }
        return params.name
      }
    },
    legend: {
      top: 4,
      right: 12,
      itemWidth: 12,
      itemHeight: 10,
      textStyle: { fontSize: 11, color: '#606266' },
      data: userLocation.value
        ? ['中东部网格(>=80°E)', '西部网格(<80°E)', '已选电站 (WGS-84)', '当前位置']
        : ['中东部网格(>=80°E)', '西部网格(<80°E)', '已选电站 (WGS-84)']
    },
    xAxis: {
      type: 'value',
      name: '经度 (°E)',
      nameLocation: 'middle',
      nameGap: 22,
      min: 72,
      max: 136,
      splitLine: { lineStyle: { color: '#e4ecf7', type: 'dashed' } },
      axisLabel: { fontSize: 11, color: '#606266', formatter: '{value}°' }
    },
    yAxis: {
      type: 'value',
      name: '纬度 (°N)',
      min: 17,
      max: 55,
      splitLine: { lineStyle: { color: '#e4ecf7', type: 'dashed' } },
      axisLabel: { fontSize: 11, color: '#606266', formatter: '{value}°' }
    },
    series: [
      {
        name: '中国轮廓参考',
        type: 'line',
        data: CHINA_OUTLINE_COORDS,
        symbol: 'none',
        silent: true,
        lineStyle: { color: '#9ab6d9', width: 1.5 },
        areaStyle: { color: 'rgba(64, 158, 255, 0.08)' },
        markLine: {
          silent: true,
          symbol: ['none', 'none'],
          lineStyle: { color: '#E6A23C', type: 'dashed', width: 1.5 },
          label: {
            show: true,
            position: 'insideEndTop',
            formatter: '80°E (西PVGIS / 东NSRDB优先)',
            color: '#b88230',
            fontSize: 10
          },
          data: [{ xAxis: 80 }]
        }
      },
      {
        name: '匹配连线',
        type: 'line',
        data: linkLineData,
        symbol: 'none',
        silent: true,
        lineStyle: { color: '#67C23A', width: 2, type: 'dotted' }
      },
      {
        name: '中东部网格(>=80°E)',
        type: 'scatter',
        data: eastGridData,
        symbolSize: 8,
        itemStyle: { color: '#409EFF', opacity: 0.85 }
      },
      {
        name: '西部网格(<80°E)',
        type: 'scatter',
        data: westGridData,
        symbolSize: 9,
        itemStyle: { color: '#E6A23C', opacity: 0.9 }
      },
      {
        name: '已选电站 (WGS-84)',
        type: 'scatter',
        symbol: 'pin',
        symbolSize: 30,
        data: [{ name: '当前电站', value: [props.wgsLon, props.wgsLat] }],
        itemStyle: { color: '#ef4444' },
        zlevel: 2
      },
      ...(userLocation.value
        ? [
            {
              name: '当前位置',
              type: 'effectScatter',
              data: [
                {
                  name: '当前位置',
                  value: [userLocation.value.wgsLng, userLocation.value.wgsLat]
                }
              ],
              symbolSize: 12,
              rippleEffect: { scale: 3, brushType: 'stroke' },
              itemStyle: { color: '#1677ff' },
              zlevel: 3
            }
          ]
        : [])
    ]
  }

  echartsInstance.setOption(option, true)
}

function setupBuiltinChart() {
  if (!echartsMapRef.value) return
  if (echartsMapRef.value.clientWidth <= 0 || echartsMapRef.value.clientHeight <= 0) {
    return
  }
  if (!echartsInstance) {
    echartsInstance = echarts.init(echartsMapRef.value)
    echartsInstance.on('click', (params) => {
      if (params.seriesName === '中东部网格(>=80°E)' || params.seriesName === '西部网格(<80°E)') {
        const [lon, lat] = params.value
        const meta = params.data?.meta || {}
        const prov = typeof meta.province === 'string' ? meta.province.trim() : ''
        const city = typeof meta.city === 'string' ? meta.city.trim() : (params.name || '')
        const fullAddr = prov && city && !city.includes(prov) ? `${prov}${city}` : (city || prov)
        emit('pick', {
          lon: Number(lon.toFixed(6)),
          lat: Number(lat.toFixed(6)),
          sourceCrs: 'WGS-84',
          cityLabel: params.name,
          province: prov,
          city,
          fullAddress: fullAddr
        })
      } else if (params.seriesName === '当前位置' && userLocation.value) {
        emit('pick', {
          lon: Number(userLocation.value.wgsLng.toFixed(6)),
          lat: Number(userLocation.value.wgsLat.toFixed(6)),
          sourceCrs: 'WGS-84',
          cityLabel: userLocation.value.city || '当前位置'
        })
      }
    })

    // 点击坐标系任意空白区域亦可拾取经纬度
    echartsInstance.getZr().on('click', (event) => {
      if (event.target && event.target.type === 'circle') {
        return
      }
      const pointInPixel = [event.offsetX, event.offsetY]
      if (!echartsInstance.containPixel('grid', pointInPixel)) {
        return
      }
      const coord = echartsInstance.convertFromPixel({ seriesIndex: 0 }, pointInPixel)
      if (!Array.isArray(coord) || coord.length !== 2) return
      const [lon, lat] = coord
      if (lon >= 72 && lon <= 136 && lat >= 17 && lat <= 55) {
        emit('pick', {
          lon: Number(lon.toFixed(6)),
          lat: Number(lat.toFixed(6)),
          sourceCrs: 'WGS-84',
          cityLabel: '地图拾取点'
        })
      }
    })
  }
  renderBuiltinMap()
}

async function initAmapInstance() {
  if (isUnmounted) return
  if (!amapConfigured.value || !mapConfigStore.amapKey) {
    destroyAmapInstance()
    mapMode.value = 'builtin'
    return
  }
  if (amapLoading.value) {
    return
  }

  const seq = ++amapInitSeq
  amapLoading.value = true
  amapError.value = ''
  try {
    const AMap = await loadAmapSdk(mapConfigStore.amapKey, mapConfigStore.amapSecurityCode)
    if (isUnmounted || seq !== amapInitSeq) return
    await ensureAmapPlugins(AMap, DEFAULT_AMAP_PLUGINS)
    if (isUnmounted || seq !== amapInitSeq || !amapConfigured.value) {
      if (!isUnmounted && !amapConfigured.value) destroyAmapInstance()
      return
    }
    amapReady.value = true
    await nextTick()
    if (isUnmounted || seq !== amapInitSeq || !amapContainerRef.value) {
      return
    }
    const [gcjLon, gcjLat] = wgs84ToGcj02(props.wgsLon, props.wgsLat)
    if (!amapMap) {
      defaultLayer =
        typeof AMap.createDefaultLayer === 'function'
          ? AMap.createDefaultLayer()
          : new AMap.TileLayer()
      satelliteLayer = AMap.TileLayer?.Satellite
        ? new AMap.TileLayer.Satellite({ visible: false })
        : null
      roadNetLayer = AMap.TileLayer?.RoadNet
        ? new AMap.TileLayer.RoadNet({ visible: false })
        : null

      const initLayers = [defaultLayer, satelliteLayer, roadNetLayer].filter(Boolean)
      amapMap = new AMap.Map(amapContainerRef.value, {
        zoom: 12,
        center: [gcjLon, gcjLat],
        layers: initLayers
      })
      mapLayerType.value = 'standard'

      try {
        if (AMap.ToolBar) {
          amapMap.addControl(new AMap.ToolBar({ position: { right: '12px', bottom: '36px' } }))
        }
        if (AMap.Scale) {
          amapMap.addControl(new AMap.Scale({ position: { left: '12px', bottom: '12px' } }))
        }
      } catch {
        // 插件未就绪时不影响地图核心拾取
      }

      if (AMap.AutoComplete) {
        amapAutoComplete = new AMap.AutoComplete({ city: '全国' })
      }
      if (AMap.PlaceSearch) {
        amapPlaceSearch = new AMap.PlaceSearch({ pageSize: 10, pageIndex: 1, city: '全国', extensions: 'base' })
      }
      if (AMap.Geocoder) {
        amapGeocoder = new AMap.Geocoder({ city: '全国' })
      }

      amapUserLocOverlay = createAmapUserLocationOverlay(AMap, amapMap)
      if (userLocation.value) {
        amapUserLocOverlay.update({
          gcjLng: userLocation.value.gcjLng,
          gcjLat: userLocation.value.gcjLat,
          accuracy: userLocation.value.accuracy,
          isApproximate: userLocation.value.isApproximate
        })
      }

      amapMarker = new AMap.Marker({
        position: [gcjLon, gcjLat],
        content: createAmapTeardropMarkerContent({ variant: 'red' }),
        anchor: 'bottom-center',
        draggable: true,
        cursor: 'grab'
      })
      amapMap.add(amapMarker)

      amapMarker.on('dragend', () => {
        const pos = amapMarker?.getPosition?.()
        const parsed = parseAmapLocation(pos)
        if (parsed) {
          applyPickedAmapPoint(parsed.lng, parsed.lat, '高德拖拽选点', null)
        }
      })

      amapMap.on('click', (e) => {
        searchDropdownVisible.value = false
        const parsed = parseAmapLocation(e?.lnglat)
        if (parsed) {
          applyPickedAmapPoint(parsed.lng, parsed.lat, '高德地图选点', null)
        }
      })

      if (typeof ResizeObserver !== 'undefined' && amapContainerRef.value && !amapResizeObserver) {
        amapResizeObserver = new ResizeObserver(() => {
          amapMap?.resize()
        })
        amapResizeObserver.observe(amapContainerRef.value)
      }
    } else {
      amapMap.setCenter([gcjLon, gcjLat])
      if (amapMarker) amapMarker.setPosition([gcjLon, gcjLat])
    }
    nextTick(() => {
      if (!isUnmounted && seq === amapInitSeq) {
        amapMap?.resize()
      }
    })
  } catch (err) {
    if (isUnmounted || seq !== amapInitSeq) return
    amapReady.value = false
    amapError.value = err?.message || '高德地图初始化失败，请检查「运维管理 → 地图管理」中的 Key 配置'
  } finally {
    if (seq === amapInitSeq) {
      amapLoading.value = false
    }
  }
}

async function handleLocateCurrentPosition() {
  if (locatingUser.value) return
  locatingUser.value = true
  try {
    const res = await locateCurrentPosition({
      allowAmapIpFallback: amapConfigured.value,
      amapKey: mapConfigStore.amapKey,
      securityJsCode: mapConfigStore.amapSecurityCode
    })
    if (!res.ok) {
      ElMessage.warning(res.message)
      return
    }
    userLocation.value = {
      wgsLng: res.wgsLng,
      wgsLat: res.wgsLat,
      gcjLng: res.gcjLng,
      gcjLat: res.gcjLat,
      accuracy: res.accuracy,
      city: res.city,
      isApproximate: res.isApproximate
    }
    if (mapMode.value === 'amap' && amapMap) {
      if (!amapUserLocOverlay && window.AMap) {
        amapUserLocOverlay = createAmapUserLocationOverlay(window.AMap, amapMap)
      }
      amapUserLocOverlay?.update({
        gcjLng: res.gcjLng,
        gcjLat: res.gcjLat,
        accuracy: res.accuracy,
        isApproximate: res.isApproximate
      })
      amapMap.setZoomAndCenter(res.zoomHint, [res.gcjLng, res.gcjLat])
    } else {
      renderBuiltinMap()
    }
    if (res.isApproximate) {
      ElMessage.info(`${res.message}，点击地图任意处可选点`)
    } else {
      ElMessage.success(`${res.message}，点击地图任意处可选点`)
    }
  } finally {
    locatingUser.value = false
  }
}

function handleModeChange(val) {
  const effective = resolveEffectiveMapMode(val, amapConfigured.value)
  mapMode.value = effective
  if (effective === 'builtin') {
    searchDropdownVisible.value = false
    nextTick(() => {
      setupBuiltinChart()
      renderBuiltinMap()
      echartsInstance?.resize()
    })
  } else if (effective === 'amap') {
    if (!amapReady.value) {
      initAmapInstance()
    } else {
      nextTick(() => {
        amapMap?.resize()
        if (userLocation.value && amapUserLocOverlay) {
          amapUserLocOverlay.update({
            gcjLng: userLocation.value.gcjLng,
            gcjLat: userLocation.value.gcjLat,
            accuracy: userLocation.value.accuracy,
            isApproximate: userLocation.value.isApproximate
          })
        }
      })
    }
  }
}

watch(amapConfigured, (configured) => {
  if (!configured) {
    mapMode.value = 'builtin'
    destroyAmapInstance()
    nextTick(() => {
      setupBuiltinChart()
      echartsInstance?.resize()
    })
  } else if (props.defaultMapMode === 'auto') {
    handleModeChange('amap')
  }
})

watch(
  () => [mapConfigStore.amapKey, mapConfigStore.amapSecurityCode],
  () => {
    if (amapMap || amapReady.value) {
      destroyAmapInstance()
      if (amapConfigured.value && mapMode.value === 'amap') {
        initAmapInstance()
      }
    }
  }
)

watch(
  () => [props.wgsLat, props.wgsLon, props.weatherGrids, props.matchedGrid],
  () => {
    renderBuiltinMap()
    if (amapMap && amapMarker) {
      const [gcjLon, gcjLat] = wgs84ToGcj02(props.wgsLon, props.wgsLat)
      const currentPos = parseAmapLocation(amapMarker.getPosition?.())
      const changed =
        !currentPos ||
        Math.abs(currentPos.lng - gcjLon) > 1e-5 ||
        Math.abs(currentPos.lat - gcjLat) > 1e-5
      if (changed) {
        amapMarker.setPosition([gcjLon, gcjLat])
        amapMap.setCenter([gcjLon, gcjLat])
      }
    }
  },
  { deep: true }
)

onMounted(() => {
  isUnmounted = false
  window.addEventListener('keydown', handleEscKeydown)
  mapConfigStore.fetchRuntimeConfig(false).then(() => {
    if (!isUnmounted && props.defaultMapMode === 'auto' && amapConfigured.value && mapMode.value !== 'amap') {
      handleModeChange('amap')
    }
  })
  setupBuiltinChart()
  if (props.defaultMapMode === 'auto' && amapConfigured.value) {
    handleModeChange('amap')
  }
  if (typeof ResizeObserver !== 'undefined' && echartsMapRef.value) {
    resizeObserver = new ResizeObserver(() => {
      if (!echartsInstance) {
        setupBuiltinChart()
      } else {
        echartsInstance.resize()
      }
    })
    resizeObserver.observe(echartsMapRef.value)
  }
})

onBeforeUnmount(() => {
  isUnmounted = true
  window.removeEventListener('keydown', handleEscKeydown)
  if (prevBodyOverflow !== null) {
    document.body.style.overflow = prevBodyOverflow
    prevBodyOverflow = null
  }
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  }
  if (echartsInstance) {
    echartsInstance.dispose()
    echartsInstance = null
  }
  destroyAmapInstance()
})
</script>

<style scoped>
.map-expand-backdrop {
  position: fixed;
  inset: 0;
  z-index: 2090;
  background: rgba(15, 23, 42, 0.58);
}

.china-map-picker {
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  background: #ffffff;
  overflow: hidden;
}

.china-map-picker.is-expanded {
  position: fixed;
  top: 20px;
  left: 20px;
  right: 20px;
  bottom: 20px;
  z-index: 2100;
  display: flex;
  flex-direction: column;
  border-radius: 8px;
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.35);
}

.picker-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 10px;
  background: #f5f7fa;
  border-bottom: 1px solid #ebeef5;
  flex-shrink: 0;
}

.header-left,
.header-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

.header-title {
  font-size: 12px;
  font-weight: 600;
  color: #606266;
}

.map-canvas-wrap {
  position: relative;
  width: 100%;
  height: 300px;
}

.map-canvas-wrap.is-amap {
  height: 380px;
}

.map-canvas-wrap.is-expanded-canvas {
  flex: 1;
  height: auto;
  min-height: 0;
}

.map-canvas {
  position: relative;
  z-index: 1;
  width: 100%;
  height: 100%;
}

.amap-placeholder {
  height: 100%;
  min-height: 300px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 16px;
  text-align: center;
  background: #fafafa;
}

/* 地图画布内左上角悬浮搜索胶囊 */
.amap-floating-search {
  position: absolute;
  top: 10px;
  left: 10px;
  z-index: 500;
  width: min(320px, calc(100% - 136px));
  background: #ffffff;
  border-radius: 6px;
  border: 1px solid #e4e7ed;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.16);
  overflow: hidden;
}

.amap-floating-search.is-expanded-search {
  width: 380px;
}

.search-input-row {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 8px;
}

.search-input-row :deep(.el-input) {
  flex: 1;
}

.search-dropdown-body {
  border-top: 1px solid #ebeef5;
  max-height: 240px;
  display: flex;
  flex-direction: column;
}

.search-dropdown-body.is-expanded-dropdown {
  max-height: 340px;
}

.search-dropdown-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 5px 10px;
  font-size: 12px;
  font-weight: 600;
  color: #606266;
  background: #f5f7fa;
  border-bottom: 1px solid #ebeef5;
  flex-shrink: 0;
}

.search-error-tip {
  padding: 10px 12px;
  font-size: 12px;
  color: #e6a23c;
  line-height: 1.5;
}

.search-result-list {
  list-style: none;
  margin: 0;
  padding: 0;
  overflow-y: auto;
}

.search-result-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 8px 10px;
  cursor: pointer;
  border-bottom: 1px solid #f2f4f7;
  transition: background-color 0.15s;
}

.search-result-item:last-child {
  border-bottom: none;
}

.search-result-item:hover {
  background: #ecf5ff;
}

.poi-main {
  min-width: 0;
  flex: 1;
}

.poi-name {
  font-size: 13px;
  font-weight: 600;
  color: #303133;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.poi-addr {
  margin-top: 2px;
  font-size: 11px;
  color: #909399;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.poi-action {
  flex-shrink: 0;
  font-size: 12px;
  color: #409eff;
  font-weight: 500;
}

/* 地图画布内右上角悬浮 标准 / 卫星 分段开关 */
.amap-layer-switch {
  position: absolute;
  top: 10px;
  right: 10px;
  z-index: 500;
  display: flex;
  align-items: center;
  background: #ffffff;
  border-radius: 6px;
  padding: 2px;
  border: 1px solid #e4e7ed;
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.16);
}

.layer-btn {
  border: none;
  background: transparent;
  padding: 5px 12px;
  font-size: 12px;
  font-weight: 500;
  color: #606266;
  cursor: pointer;
  border-radius: 4px;
  line-height: 1.2;
  transition: all 0.15s;
}

.layer-btn:hover {
  color: #409eff;
}

.layer-btn.active {
  background: #409eff;
  color: #ffffff;
}

.builtin-locate-btn {
  position: absolute;
  right: 14px;
  bottom: 42px;
  z-index: 20;
}

.amap-locate-btn {
  position: absolute;
  right: 12px;
  bottom: 116px;
  z-index: 500;
}

.expanded-footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 14px;
  background: #f5f7fa;
  border-top: 1px solid #ebeef5;
  flex-shrink: 0;
}

.expanded-coords {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 16px;
  font-size: 12px;
  color: #606266;
}

@media (max-width: 768px) {
  .china-map-picker.is-expanded {
    top: 8px;
    left: 8px;
    right: 8px;
    bottom: calc(8px + env(safe-area-inset-bottom));
  }
  .map-canvas-wrap.is-amap {
    height: 320px;
  }
  .amap-floating-search,
  .amap-floating-search.is-expanded-search {
    width: calc(100% - 20px);
    left: 10px;
    right: 10px;
  }
  .amap-layer-switch {
    top: 58px;
    right: 10px;
  }
  .expanded-footer {
    padding: 8px 10px;
    flex-direction: column;
    align-items: stretch;
  }
  .expanded-coords {
    gap: 6px 12px;
    font-size: 11.5px;
  }
}
</style>
