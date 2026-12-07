import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import {
  DEFAULT_ORIGIN,
  amapZoomToDistanceKm,
  computeBoundsView,
  distanceKmToAmapZoom,
  getEnuTransform,
  lngLatToEcef,
  lngLatToMercator,
  lngLatToWorld,
  mercatorScaleAtLat,
  mercatorToLngLat,
  metersToWorldUnits,
  worldToLngLat
} from '../core/coords.js'
import {
  buildProxyTileUrl,
  buildTiandituWmtsUrl,
  isAmapBasemap,
  resolveEffectiveBasemap,
  resolveTiandituLayerPair
} from '../sources/tileSources.js'
import {
  classifyTileResponse,
  clearClientTileCache,
  createTiandituTileFetcher,
  getClientTileCacheSize,
  isSameOriginProxyUrl,
  rotateTiandituSubdomain
} from '../sources/tileFetcher.js'
import {
  buildHomeOverview,
  buildProjectTreeFlylines,
  buildStatBarItems,
  filterHomeProjects,
  formatCapacityKw,
  formatCurrencyYuan,
  formatEnergyKwh,
  normalizeProvinceShortName
} from '../../views/home/homeDataUtils.js'

test('coords: 经纬度 <-> Web Mercator <-> Three.js 世界坐标往返精度 < 1e-6°', () => {
  const samples = [
    { lng: 107.0714, lat: 41.0846, alt: 1250 },
    { lng: 116.4074, lat: 39.9042, alt: 50 },
    { lng: 121.4737, lat: 31.2304, alt: 0 },
    { lng: 113.2644, lat: 23.1291, alt: 12.5 }
  ]

  for (const s of samples) {
    const m = lngLatToMercator(s.lng, s.lat)
    const backM = mercatorToLngLat(m.x, m.y)
    assert.ok(Math.abs(backM.lng - s.lng) < 1e-6)
    assert.ok(Math.abs(backM.lat - s.lat) < 1e-6)

    const w = lngLatToWorld(s.lng, s.lat, s.alt, DEFAULT_ORIGIN)
    const backW = worldToLngLat(w.x, w.y, w.z, DEFAULT_ORIGIN)
    assert.ok(Math.abs(backW.lng - s.lng) < 1e-6)
    assert.ok(Math.abs(backW.lat - s.lat) < 1e-6)
    assert.ok(Math.abs(backW.altMeters - s.alt) < 1e-6)
  }

  // 验证北向为 -Z，东向为 +X
  const north = lngLatToWorld(DEFAULT_ORIGIN.lng, DEFAULT_ORIGIN.lat + 1)
  const east = lngLatToWorld(DEFAULT_ORIGIN.lng + 1, DEFAULT_ORIGIN.lat)
  assert.ok(north.z < 0)
  assert.ok(east.x > 0)
})

test('coords: metersToWorldUnits 纬度拉伸校正与 getEnuTransform / ECEF', () => {
  assert.ok(Math.abs(mercatorScaleAtLat(0) - 1) < 1e-9)
  assert.ok(mercatorScaleAtLat(41) > 1.3)
  assert.ok(metersToWorldUnits(1000, 41) > 1.3)

  const enu = getEnuTransform(107.0714, 41.0846, 0)
  assert.ok(Number.isFinite(enu.position.x) && Number.isFinite(enu.position.z))
  assert.ok(enu.unitScale > 0.001)

  const ecef = lngLatToEcef(0, 0, 0)
  assert.ok(Math.abs(ecef.x - 6378137) < 1)
  assert.ok(Math.abs(ecef.y) < 1e-6)
  assert.ok(Math.abs(ecef.z) < 1e-6)
})

test('coords: computeBoundsView 处理空集、单点与多点包围盒', () => {
  const emptyView = computeBoundsView([], { lng: 105, lat: 36, distance: 4500 })
  assert.deepEqual(emptyView, { lng: 105, lat: 36, distance: 4500 })

  const single = computeBoundsView([{ longitude: 107.07, latitude: 41.08 }])
  assert.equal(single.lng, 107.07)
  assert.equal(single.lat, 41.08)
  assert.equal(single.distance, 520)

  const multi = computeBoundsView([
    { longitude: 107.07, latitude: 41.08 },
    { longitude: 121.47, latitude: 31.23 }
  ])
  assert.ok(multi.lng > 110 && multi.lng < 116)
  assert.ok(multi.distance >= 420 && multi.distance <= 5400)
})

test('tileSources: 天地图 WMTS 模板拼接与无 tk 自动降级 offline', () => {
  assert.equal(buildTiandituWmtsUrl('img', ''), '')
  const url = buildTiandituWmtsUrl('img', 'abc123', '2')
  assert.ok(url.startsWith('https://t2.tianditu.gov.cn/img_w/wmts?'))
  assert.ok(url.includes('TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&tk=abc123'))

  assert.equal(resolveEffectiveBasemap('satellite', ''), 'offline')
  assert.equal(resolveEffectiveBasemap('darkvec', '   '), 'offline')
  assert.equal(resolveEffectiveBasemap('satellite', 'tk_ok'), 'satellite')
  assert.equal(resolveEffectiveBasemap('unknown_mode', 'tk_ok'), 'satellite')

  assert.equal(resolveTiandituLayerPair('satellite', ''), null)
  const darkPair = resolveTiandituLayerPair('darkvec', 'tk_ok')
  assert.equal(darkPair.mode, 'darkvec')
  assert.equal(darkPair.darkTint, true)
  assert.equal(darkPair.isProxy, false)
  assert.ok(darkPair.baseUrl.includes('vec_w/wmts'))
  assert.ok(darkPair.labelUrl.includes('cva_w/wmts'))

  assert.equal(buildProxyTileUrl('img'), '/api/ops/map/tiles/tdt/img/{z}/{x}/{y}')
  const proxyPair = resolveTiandituLayerPair('satellite', {
    configured: true,
    proxyEnabled: true,
    tileProxyBase: '/api/ops/map/tiles/tdt',
    tk: ''
  })
  assert.equal(proxyPair.mode, 'satellite')
  assert.equal(proxyPair.isProxy, true)
  assert.equal(proxyPair.baseUrl, '/api/ops/map/tiles/tdt/img/{z}/{x}/{y}')
  assert.equal(proxyPair.labelUrl, '/api/ops/map/tiles/tdt/cia/{z}/{x}/{y}')

  // 高德 3D 双引擎自适应判定与视距-缩放互转
  assert.equal(isAmapBasemap('amap_darkblue'), true)
  assert.equal(isAmapBasemap('satellite'), false)
  const amapReady = { configured: true, amapKey: 'fake_amap_key' }
  assert.equal(resolveEffectiveBasemap('amap_darkblue', 'tk_ok', amapReady), 'amap_darkblue')
  assert.equal(resolveEffectiveBasemap('amap_darkblue', 'tk_ok', null), 'darkvec')
  assert.equal(resolveEffectiveBasemap('amap_satellite', 'tk_ok', null), 'satellite')
  assert.equal(resolveEffectiveBasemap('amap_normal', 'tk_ok', null), 'vector')
  assert.equal(resolveEffectiveBasemap('amap_darkblue', '', null), 'offline')

  const zCity = distanceKmToAmapZoom(4)
  assert.ok(zCity > 13 && zCity < 16)
  assert.ok(Math.abs(amapZoomToDistanceKm(zCity) - 4) < 0.2)
})

test('homeDataUtils: KPI 汇总、省域 Top 5、坐标过滤与关键字筛选', () => {
  const sampleProjects = [
    {
      projectId: 1,
      nodeType: 'GROUP',
      projectName: '全国分组',
      provinceName: '内蒙古自治区'
    },
    {
      projectId: 2,
      nodeType: 'PROJECT',
      projectName: '乌拉特后旗产业园',
      provinceName: '内蒙古自治区',
      cityName: '巴彦淖尔市',
      longitude: 107.0714,
      latitude: 41.0846,
      hasPvStorage: true,
      hasRooftopPv: true,
      hasStaleModules: false,
      surveyCompletenessPct: 90
    },
    {
      projectId: 3,
      nodeType: 'PROJECT',
      projectName: '呼和浩特高校能源',
      provinceName: '内蒙古自治区',
      cityName: '呼和浩特市',
      longitude: 111.7492,
      latitude: 40.8426,
      hasPvStorage: false,
      hasRooftopPv: true,
      hasStaleModules: true,
      surveyCompletenessPct: 70
    },
    {
      projectId: 4,
      nodeType: 'PROJECT',
      projectName: '未定位项目',
      provinceName: '浙江省',
      cityName: '杭州市',
      longitude: null,
      latitude: null,
      hasPvStorage: true,
      hasRooftopPv: false,
      hasStaleModules: false,
      surveyCompletenessPct: 80
    }
  ]

  const ov = buildHomeOverview(sampleProjects)
  assert.equal(ov.totalCount, 3)
  assert.equal(ov.locatedCount, 2)
  assert.equal(ov.unlocatedCount, 1)
  assert.equal(ov.provinceCount, 2)
  assert.equal(ov.pvStorageCount, 2)
  assert.equal(ov.rooftopPvCount, 2)
  assert.equal(ov.staleCount, 1)
  assert.equal(ov.avgSurveyPct, 80)
  assert.equal(ov.provinceTop5[0].name, '内蒙古')
  assert.equal(ov.provinceTop5[0].count, 2)
  assert.equal(ov.provinceTop5[1].name, '浙江')
  assert.ok(ov.provinceTop5[1].lng != null && ov.provinceTop5[1].lat != null)

  assert.equal(filterHomeProjects(sampleProjects, { filter: 'ALL' }).length, 3)
  assert.equal(filterHomeProjects(sampleProjects, { filter: 'PV_STORAGE' }).length, 2)
  assert.equal(filterHomeProjects(sampleProjects, { filter: 'ROOFTOP_PV' }).length, 2)
  assert.equal(filterHomeProjects(sampleProjects, { filter: 'STALE' }).length, 1)
  assert.equal(filterHomeProjects(sampleProjects, { filter: 'UNLOCATED' }).length, 1)
  assert.equal(filterHomeProjects(sampleProjects, { keyword: '乌拉特' }).length, 1)

  const ovWithServer = buildHomeOverview(sampleProjects, {
    summary: {
      totalPvCapKw: 1250.5,
      totalEssCapKwh: 2400,
      totalAnnualPvGenKwh: 1580000,
      totalAnnualSavingsYuan: 623400,
      pendingQualityIssues: 3,
      scadaCount: 2
    },
    projectMetrics: {
      2: { pvInstalledCapKw: 1250.5, annualSavingsYuan: 623400 }
    }
  })
  assert.equal(ovWithServer.totalPvCapKw, 1250.5)
  assert.equal(ovWithServer.totalEssCapKwh, 2400)
  assert.equal(ovWithServer.pendingQualityIssues, 3)
  assert.equal(ovWithServer.projectMetricsById[2].pvInstalledCapKw, 1250.5)
  assert.equal(formatCapacityKw(1250), '1.25 MWp')
  assert.equal(formatCapacityKw(350), '350 kWp')
  assert.equal(formatEnergyKwh(2400), '2.4 MWh')
  assert.equal(formatCurrencyYuan(623400), '62.34 万元')
})

test('homeDataUtils: 仅填 regionName 未填 provinceName 的项目不误算作省份', () => {
  const projects = [
    {
      projectId: 10,
      nodeType: 'PROJECT',
      projectName: '巴音镇政府',
      regionName: '默认园区/台区',
      longitude: null,
      latitude: null
    },
    {
      projectId: 11,
      nodeType: 'PROJECT',
      projectName: '测试',
      provinceName: '内蒙古自治区',
      longitude: 111.75,
      latitude: 40.84
    }
  ]
  const ov = buildHomeOverview(projects)
  assert.equal(ov.provinceCount, 1)
  assert.equal(ov.provinceTop5[0].name, '内蒙古')
  assert.equal(ov.provinceTop5[1].name, '未分省')
})

test('tileFetcher: 子域轮询分流、响应分类、429 自动退避重试与 Abort 中断', async () => {
  clearClientTileCache()
  const u1 = rotateTiandituSubdomain(
    'https://t0.tianditu.gov.cn/img_w/wmts?TILEMATRIX=4&TILEROW=6&TILECOL=13&tk=abc'
  )
  assert.ok(u1.startsWith('https://t3.tianditu.gov.cn/img_w/wmts?'))

  assert.equal(
    classifyTileResponse(429, 'application/json', '{"code":302010,"msg":"该tk已限流"}').kind,
    'rate_limit'
  )
  assert.equal(
    classifyTileResponse(403, 'application/json', '{"code":301012,"msg":"权限类型错误"}').kind,
    'auth_error'
  )
  assert.equal(classifyTileResponse(200, 'image/png', '').kind, 'ok')
  assert.equal(classifyTileResponse(200, 'text/html', '<html>err</html>').kind, 'invalid_payload')

  let calls = 0
  const fetcher = createTiandituTileFetcher({
    maxConcurrency: 2,
    minIntervalMs: 5,
    retryDelaysMs: [10, 20],
    fetchImpl: async () => {
      calls += 1
      if (calls < 3) {
        return new Response('{"code":302010,"msg":"该tk已限流"}', {
          status: 429,
          headers: { 'content-type': 'application/json' }
        })
      }
      return new Response(new Uint8Array([0x89, 0x50, 0x4e, 0x47]), {
        status: 200,
        headers: { 'content-type': 'image/png' }
      })
    }
  })

  const okRes = await fetcher.fetch('https://t0.tianditu.gov.cn/img_w/wmts?TILECOL=1&TILEROW=2')
  assert.equal(okRes.status, 200)
  assert.equal(calls, 3)

  const ac = new AbortController()
  ac.abort()
  await assert.rejects(
    () => fetcher.fetch('https://t0.tianditu.gov.cn/img_w/wmts?TILECOL=1&TILEROW=2', { signal: ac.signal }),
    (err) => err.name === 'AbortError'
  )
  fetcher.dispose()

  // 同源代理注入 Authorization，外域绝不携带 Authorization
  assert.equal(isSameOriginProxyUrl('/api/ops/map/tiles/tdt/img/4/13/6'), true)
  assert.equal(isSameOriginProxyUrl('https://t0.tianditu.gov.cn/img_w/wmts'), false)
  const capturedHeaders = []
  const authFetcher = createTiandituTileFetcher({
    maxConcurrency: 2,
    minIntervalMs: 1,
    getAuthToken: () => 'jwt-secret-token',
    fetchImpl: async (url, init) => {
      capturedHeaders.push({
        url,
        mode: init?.mode,
        auth: init?.headers instanceof Headers ? init.headers.get('Authorization') : null
      })
      return new Response(new Uint8Array([0x89, 0x50, 0x4e, 0x47]), {
        status: 200,
        headers: { 'content-type': 'image/png' }
      })
    }
  })
  await authFetcher.fetch('/api/ops/map/tiles/tdt/img/4/13/6')
  await authFetcher.fetch('https://t0.tianditu.gov.cn/img_w/wmts?TILECOL=1&TILEROW=2&tk=abc')
  assert.equal(capturedHeaders[0].mode, 'same-origin')
  assert.equal(capturedHeaders[0].auth, 'Bearer jwt-secret-token')
  assert.equal(capturedHeaders[1].mode, 'cors')
  assert.equal(capturedHeaders[1].auth, null)
  authFetcher.dispose()
  clearClientTileCache()
})

test('tileFetcher: 优先级调度 (底图优先于注记) 与客户端瓦片内存 LRU 缓存', async () => {
  clearClientTileCache()
  const pngBytes = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a])

  // 1. 客户端 LRU 缓存命中跳过网络回源
  let netCalls = 0
  const cacheFetcher = createTiandituTileFetcher({
    maxConcurrency: 4,
    minIntervalMs: 0,
    fetchImpl: async () => {
      netCalls += 1
      return new Response(pngBytes, { status: 200, headers: { 'content-type': 'image/png' } })
    }
  })
  await cacheFetcher.fetch('/api/ops/map/tiles/tdt/img/5/25/12')
  assert.equal(netCalls, 1)
  assert.equal(getClientTileCacheSize(), 1)
  const hitRes = await cacheFetcher.fetch('/api/ops/map/tiles/tdt/img/5/25/12')
  assert.equal(hitRes.status, 200)
  assert.equal(netCalls, 1)
  clearClientTileCache()
  assert.equal(getClientTileCacheSize(), 0)
  cacheFetcher.dispose()

  // 2. 优先级队列：后入队的 priority=0 底图瓦片应插队在排队中的 priority=1 注记瓦片之前
  const executedOrder = []
  let releaseFirst = null
  const firstBarrier = new Promise((resolve) => {
    releaseFirst = resolve
  })
  let fetchSeq = 0
  const prioFetcher = createTiandituTileFetcher({
    maxConcurrency: 1,
    minIntervalMs: 0,
    enableMemoryCache: false,
    fetchImpl: async (url) => {
      fetchSeq += 1
      const seq = fetchSeq
      if (seq === 1) {
        executedOrder.push('blocker')
        await firstBarrier
      } else {
        executedOrder.push(String(url))
      }
      return new Response(pngBytes, { status: 200, headers: { 'content-type': 'image/png' } })
    }
  })

  const pBlocker = prioFetcher.fetch('/api/ops/map/tiles/tdt/img/1/0/0', { priority: 0 })
  const pLabel = prioFetcher.fetch('/api/ops/map/tiles/tdt/cia/2/0/0', { priority: 1, optionalOverlay: true })
  const pBaseHighPrio = prioFetcher.fetch('/api/ops/map/tiles/tdt/img/2/0/1', { priority: 0 })
  assert.equal(prioFetcher.isBusy(), true)
  releaseFirst()
  await Promise.all([pBlocker, pLabel, pBaseHighPrio])
  assert.deepEqual(executedOrder, [
    'blocker',
    '/api/ops/map/tiles/tdt/img/2/0/1',
    '/api/ops/map/tiles/tdt/cia/2/0/0'
  ])
  assert.equal(prioFetcher.isBusy(), false)
  prioFetcher.dispose()
})

test('P2: chinaProvincesGeo.json 与省名短称归一化', () => {
  assert.equal(normalizeProvinceShortName('新疆维吾尔自治区'), '新疆')
  assert.equal(normalizeProvinceShortName('宁夏回族自治区'), '宁夏')
  assert.equal(normalizeProvinceShortName('广西壮族自治区'), '广西')
  assert.equal(normalizeProvinceShortName('内蒙古自治区'), '内蒙古')
  assert.equal(normalizeProvinceShortName('黑龙江省'), '黑龙江')
  assert.equal(normalizeProvinceShortName('香港特别行政区'), '香港')

  const geoPath = new URL('../data/chinaProvincesGeo.json', import.meta.url)
  const geo = JSON.parse(fs.readFileSync(geoPath, 'utf8'))
  const provinces = geo.features.filter((f) => !f.properties?.isNineDash)
  assert.equal(provinces.length, 34)
  for (const p of provinces) {
    assert.ok(p.properties.shortName.length > 0)
    const [minLng, minLat, maxLng, maxLat] = p.properties.bbox
    assert.ok(minLng >= 70 && maxLng <= 136 && minLat >= 3 && maxLat <= 55)
  }
})

test('P2: 省域下钻重算 KPI / 地市 Top 5 / 3D 柱高度归一化 / 项目树飞线拓扑', () => {
  const treeProjects = [
    {
      projectId: 1,
      parentId: 0,
      nodeType: 'GROUP',
      projectName: '内蒙古示范园区',
      longitude: null,
      latitude: null
    },
    {
      projectId: 2,
      parentId: 1,
      nodeType: 'PROJECT',
      projectName: '巴彦淖尔能源站',
      provinceName: '内蒙古自治区',
      cityName: '巴彦淖尔市',
      longitude: 107.0714,
      latitude: 41.0846,
      hasPvStorage: true,
      hasRooftopPv: true,
      hasStaleModules: false,
      surveyCompletenessPct: 90
    },
    {
      projectId: 3,
      parentId: 1,
      nodeType: 'PROJECT',
      projectName: '呼和浩特园区站',
      provinceName: '内蒙古自治区',
      cityName: '呼和浩特市',
      longitude: 111.7492,
      latitude: 40.8426,
      hasPvStorage: false,
      hasRooftopPv: true,
      hasStaleModules: true,
      surveyCompletenessPct: 70
    },
    {
      projectId: 4,
      parentId: 0,
      nodeType: 'PROJECT',
      projectName: '杭州独立站',
      provinceName: '浙江省',
      cityName: '杭州市',
      longitude: 120.1551,
      latitude: 30.2741,
      hasPvStorage: true,
      hasRooftopPv: false,
      hasStaleModules: false,
      surveyCompletenessPct: 100
    }
  ]

  const serverOv = {
    summary: {
      totalPvCapKw: 1500,
      totalEssCapKwh: 3000,
      totalAnnualLoadKwh: 500000,
      totalAnnualSavingsYuan: 900000,
      pendingQualityIssues: 3
    },
    projectMetrics: {
      2: { pvInstalledCapKw: 1000, essMaxCapacityKwh: 2000, annualLoadKwh: 300000, annualSavingsYuan: 600000, pendingQualityIssues: 1 },
      3: { pvInstalledCapKw: 0, essMaxCapacityKwh: 0, annualLoadKwh: 50000, annualSavingsYuan: 0, pendingQualityIssues: 2 },
      4: { pvInstalledCapKw: 500, essMaxCapacityKwh: 1000, annualLoadKwh: 150000, annualSavingsYuan: 300000, pendingQualityIssues: 0 }
    }
  }

  const nmOv = buildHomeOverview(treeProjects, serverOv, { provinceFilter: '内蒙古' })
  assert.equal(nmOv.activeProvince, '内蒙古')
  assert.equal(nmOv.totalCount, 2)
  assert.equal(nmOv.totalPvCapKw, 1000)
  assert.equal(nmOv.totalEssCapKwh, 2000)
  assert.equal(nmOv.pendingQualityIssues, 3)
  assert.equal(nmOv.provinceMetricMaps.PV_CAP['内蒙古'], 1000)
  assert.equal(nmOv.provinceMetricMaps.ESS_CAP['内蒙古'], 2000)
  assert.equal(nmOv.provinceMetricMaps.ANNUAL_LOAD['内蒙古'], 350000)
  assert.equal(nmOv.provinceMetricMaps.ANNUAL_SAVINGS['内蒙古'], 600000)
  assert.equal(nmOv.provinceMetricMaps.PV_CAP['浙江'], 500)
  assert.equal(nmOv.cityTop5.length, 2)
  assert.equal(filterHomeProjects(treeProjects, { provinceFilter: '内蒙古' }).length, 2)

  const bars = buildStatBarItems(nmOv.locatedProjects, nmOv.projectMetricsById, 'PV_CAP')
  assert.equal(bars.length, 2)
  const b2 = bars.find((b) => b.project.projectId === 2)
  const b3 = bars.find((b) => b.project.projectId === 3)
  assert.ok(Math.abs(b2.ratio - 1.0) < 1e-6)
  assert.equal(b2.formattedValue, '1.00 MWp')
  assert.equal(b3.ratio, 0.08)

  const flyFromGroup = buildProjectTreeFlylines(treeProjects, { provinceFilter: '内蒙古' })
  assert.equal(flyFromGroup.hubs.length, 0)
  assert.equal(flyFromGroup.arcs.length, 0)

  const flyWithChildProject = buildProjectTreeFlylines(
    [
      ...treeProjects,
      {
        projectId: 5,
        parentId: 2,
        nodeType: 'PROJECT',
        projectName: '巴彦淖尔二期分站',
        provinceName: '内蒙古自治区',
        cityName: '巴彦淖尔市',
        longitude: 107.45,
        latitude: 41.25
      }
    ],
    { provinceFilter: '内蒙古' }
  )
  assert.equal(flyWithChildProject.hubs.length, 1)
  assert.equal(flyWithChildProject.hubs[0].projectId, 2)
  assert.equal(flyWithChildProject.arcs.length, 1)
})
