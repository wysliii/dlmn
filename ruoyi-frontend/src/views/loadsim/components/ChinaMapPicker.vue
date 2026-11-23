<template>
  <div class="china-map-picker">
    <div class="picker-header">
      <div class="mode-switch">
        <el-radio-group v-model="mapMode" size="small" @change="handleModeChange">
          <el-radio-button label="builtin">离线中国经纬交互图（免 Key）</el-radio-button>
          <el-radio-button label="amap">高德在线地图选点（GCJ-02）</el-radio-button>
        </el-radio-group>
        <el-tag v-if="mapMode === 'builtin'" size="small" type="success" effect="plain">
          点击画布任意位置拾取 WGS-84 坐标
        </el-tag>
        <el-tag v-else size="small" type="warning" effect="plain">
          高德拾取 GCJ-02 后自动转为 WGS-84
        </el-tag>
      </div>

      <div v-if="mapMode === 'amap'" class="amap-key-bar">
        <el-input
          v-model="amapKey"
          size="small"
          clearable
          placeholder="输入高德 Web JS API Key（或配置 VITE_AMAP_KEY）"
          style="width: 240px"
        />
        <el-input
          v-model="amapSecurityCode"
          size="small"
          clearable
          placeholder="安全密钥（可选）"
          style="width: 140px"
        />
        <el-button size="small" type="primary" plain :loading="amapLoading" @click="initAmapInstance">
          加载地图
        </el-button>
      </div>
    </div>

    <!-- 模式 1：内置 ECharts 中国经纬度网格交互选点画布 -->
    <div v-show="mapMode === 'builtin'" class="map-canvas-wrap">
      <div ref="echartsMapRef" class="map-canvas"></div>
    </div>

    <!-- 模式 2：高德在线地图选点 -->
    <div v-show="mapMode === 'amap'" class="map-canvas-wrap">
      <div v-if="!amapReady" class="amap-placeholder">
        <p style="margin: 0 0 8px 0; font-weight: 600; color: #303133">
          高德地图交互选点模式（可选）
        </p>
        <p style="margin: 0 0 10px 0; font-size: 12px; color: #606266">
          {{ amapError || '请在上方填入高德 Web 端 JS API Key 后点击「加载地图」，或直接切回免 Key 交互图选点。' }}
        </p>
      </div>
      <div v-show="amapReady" ref="amapContainerRef" class="map-canvas"></div>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import { gcj02ToWgs84Exact, wgs84ToGcj02 } from '@/utils/coordTransform'

const props = defineProps({
  wgsLat: { type: Number, required: true },
  wgsLon: { type: Number, required: true },
  weatherGrids: { type: Array, default: () => [] },
  matchedGrid: { type: Object, default: null }
})

const emit = defineEmits(['pick'])

const mapMode = ref('builtin')
const echartsMapRef = ref(null)
const amapContainerRef = ref(null)

const amapKey = ref(import.meta.env?.VITE_AMAP_KEY || '')
const amapSecurityCode = ref(import.meta.env?.VITE_AMAP_SECURITY_CODE || '')
const amapLoading = ref(false)
const amapReady = ref(false)
const amapError = ref('')

let echartsInstance = null
let resizeObserver = null
let amapMap = null
let amapMarker = null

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
      data: ['中东部网格(>=80°E)', '西部网格(<80°E)', '已选电站 (WGS-84)']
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
        type: 'effectScatter',
        data: [{ name: '当前电站', value: [props.wgsLon, props.wgsLat] }],
        symbolSize: 13,
        rippleEffect: { scale: 2.6, brushType: 'stroke' },
        itemStyle: { color: '#F56C6C' },
        zlevel: 2
      }
    ]
  }

  echartsInstance.setOption(option, true)
}

function setupBuiltinChart() {
  if (!echartsMapRef.value) return
  if (!echartsInstance) {
    echartsInstance = echarts.init(echartsMapRef.value)
    echartsInstance.on('click', (params) => {
      if (params.seriesName === '中东部网格(>=80°E)' || params.seriesName === '西部网格(<80°E)') {
        const [lon, lat] = params.value
        emit('pick', {
          lon: Number(lon.toFixed(6)),
          lat: Number(lat.toFixed(6)),
          sourceCrs: 'WGS-84',
          cityLabel: params.name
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

function loadScriptOnce(src) {
  return new Promise((resolve, reject) => {
    if (window.AMap) {
      resolve(window.AMap)
      return
    }
    const existing = document.querySelector(`script[data-amap-sdk="true"]`)
    if (existing) {
      existing.addEventListener('load', () => resolve(window.AMap))
      existing.addEventListener('error', reject)
      return
    }
    const script = document.createElement('script')
    script.src = src
    script.async = true
    script.setAttribute('data-amap-sdk', 'true')
    script.onload = () => resolve(window.AMap)
    script.onerror = () => reject(new Error('高德地图 JS SDK 加载失败，请检查网络或 Key'))
    document.head.appendChild(script)
  })
}

async function initAmapInstance() {
  const key = amapKey.value.trim()
  if (!key) {
    amapError.value = '请先输入有效的高德 Web 端 JS API Key'
    return
  }
  amapLoading.value = true
  amapError.value = ''
  try {
    if (amapSecurityCode.value.trim()) {
      window._AMapSecurityConfig = { securityJsCode: amapSecurityCode.value.trim() }
    }
    const AMap = await loadScriptOnce(`https://webapi.amap.com/maps?v=2.0&key=${encodeURIComponent(key)}`)
    amapReady.value = true
    await nextTick()
    const [gcjLon, gcjLat] = wgs84ToGcj02(props.wgsLon, props.wgsLat)
    if (!amapMap) {
      amapMap = new AMap.Map(amapContainerRef.value, {
        zoom: 10,
        center: [gcjLon, gcjLat]
      })
      amapMarker = new AMap.Marker({ position: [gcjLon, gcjLat] })
      amapMap.add(amapMarker)
      amapMap.on('click', (e) => {
        const pickedGcjLon = e.lnglat.getLng()
        const pickedGcjLat = e.lnglat.getLat()
        const [wgsLon, wgsLat] = gcj02ToWgs84Exact(pickedGcjLon, pickedGcjLat)
        if (amapMarker) {
          amapMarker.setPosition([pickedGcjLon, pickedGcjLat])
        }
        emit('pick', {
          lon: Number(wgsLon.toFixed(6)),
          lat: Number(wgsLat.toFixed(6)),
          sourceCrs: 'GCJ-02',
          rawGcjLon: Number(pickedGcjLon.toFixed(6)),
          rawGcjLat: Number(pickedGcjLat.toFixed(6)),
          cityLabel: '高德地图选点'
        })
      })
    } else {
      amapMap.setCenter([gcjLon, gcjLat])
      if (amapMarker) amapMarker.setPosition([gcjLon, gcjLat])
    }
  } catch (err) {
    amapReady.value = false
    amapError.value = err?.message || '高德地图初始化失败'
  } finally {
    amapLoading.value = false
  }
}

function handleModeChange(val) {
  if (val === 'builtin') {
    nextTick(() => {
      setupBuiltinChart()
      echartsInstance?.resize()
    })
  } else if (val === 'amap' && amapKey.value.trim() && !amapReady.value) {
    initAmapInstance()
  }
}

watch(
  () => [props.wgsLat, props.wgsLon, props.weatherGrids, props.matchedGrid],
  () => {
    renderBuiltinMap()
    if (amapMap && amapMarker) {
      const [gcjLon, gcjLat] = wgs84ToGcj02(props.wgsLon, props.wgsLat)
      amapMarker.setPosition([gcjLon, gcjLat])
      amapMap.setCenter([gcjLon, gcjLat])
    }
  },
  { deep: true }
)

onMounted(() => {
  setupBuiltinChart()
  if (typeof ResizeObserver !== 'undefined' && echartsMapRef.value) {
    resizeObserver = new ResizeObserver(() => {
      echartsInstance?.resize()
    })
    resizeObserver.observe(echartsMapRef.value)
  }
})

onBeforeUnmount(() => {
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  }
  if (echartsInstance) {
    echartsInstance.dispose()
    echartsInstance = null
  }
  if (amapMap) {
    amapMap.destroy()
    amapMap = null
  }
})
</script>

<style scoped>
.china-map-picker {
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  background: #ffffff;
  overflow: hidden;
}

.picker-header {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 8px 10px;
  background: #f5f7fa;
  border-bottom: 1px solid #ebeef5;
}

.mode-switch {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.amap-key-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.map-canvas-wrap {
  position: relative;
  width: 100%;
  height: 270px;
}

.map-canvas {
  width: 100%;
  height: 270px;
}

.amap-placeholder {
  height: 270px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 16px;
  text-align: center;
  background: #fafafa;
}
</style>
