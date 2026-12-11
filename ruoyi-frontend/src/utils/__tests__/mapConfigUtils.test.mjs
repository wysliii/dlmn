import test from 'node:test'
import assert from 'node:assert/strict'
import {
  DEFAULT_GIS_HOME_CONFIG,
  normalizeGisHomeConfig,
  normalizeRuntimeMapConfig,
  normalizeTiandituRuntimeConfig,
  resolveEffectiveMapMode,
  maskAmapKey
} from '../mapConfigUtils.js'

test('normalizeRuntimeMapConfig 未配置或停用时不返回高德密钥并标记 configured=false', () => {
  assert.deepEqual(normalizeRuntimeMapConfig(null), {
    provider: 'AMAP',
    configured: false,
    enabled: false,
    amapKey: '',
    amapSecurityCode: ''
  })

  assert.deepEqual(
    normalizeRuntimeMapConfig({
      configured: false,
      enabled: false,
      amapKey: 'should-not-leak',
      amapSecurityCode: 'sec-should-not-leak'
    }),
    {
      provider: 'AMAP',
      configured: false,
      enabled: false,
      amapKey: '',
      amapSecurityCode: ''
    }
  )

  assert.deepEqual(
    normalizeRuntimeMapConfig({
      configured: true,
      amapKey: '   ',
      amapSecurityCode: 'abc'
    }),
    {
      provider: 'AMAP',
      configured: false,
      enabled: false,
      amapKey: '',
      amapSecurityCode: ''
    }
  )
})

test('normalizeRuntimeMapConfig 已启用且有有效 Key 时保留裁剪后的配置', () => {
  assert.deepEqual(
    normalizeRuntimeMapConfig({
      configured: true,
      enabled: true,
      amapKey: '  1234567890abcdef  ',
      amapSecurityCode: '  sec123  '
    }),
    {
      provider: 'AMAP',
      configured: true,
      enabled: true,
      amapKey: '1234567890abcdef',
      amapSecurityCode: 'sec123'
    }
  )
})

test('resolveEffectiveMapMode 未配置高德时强制回退内置离线交互图', () => {
  assert.equal(resolveEffectiveMapMode('amap', false), 'builtin')
  assert.equal(resolveEffectiveMapMode('builtin', false), 'builtin')
  assert.equal(resolveEffectiveMapMode('amap', true), 'amap')
  assert.equal(resolveEffectiveMapMode('builtin', true), 'builtin')
})

test('maskAmapKey 对空串、短串与标准 Key 进行掩码脱敏', () => {
  assert.equal(maskAmapKey(''), '')
  assert.equal(maskAmapKey('   '), '')
  assert.equal(maskAmapKey('12345678'), '****')
  assert.equal(maskAmapKey('1234567890abcdef'), '1234****cdef')
})

test('normalizeTiandituRuntimeConfig 正确提取并归一化天地图配置（支持服务端代理与直连模式）', () => {
  assert.deepEqual(normalizeTiandituRuntimeConfig(null), {
    provider: 'TIANDITU',
    configured: false,
    enabled: false,
    proxyEnabled: false,
    tileProxyBase: '',
    tk: ''
  })

  assert.deepEqual(
    normalizeTiandituRuntimeConfig({
      provider: 'AMAP',
      configured: false,
      tianditu: {
        provider: 'TIANDITU',
        configured: true,
        enabled: true,
        proxyEnabled: true,
        tileProxyBase: '/api/ops/map/tiles/tdt',
        tk: ''
      }
    }),
    {
      provider: 'TIANDITU',
      configured: true,
      enabled: true,
      proxyEnabled: true,
      tileProxyBase: '/api/ops/map/tiles/tdt',
      tk: ''
    }
  )

  assert.deepEqual(
    normalizeTiandituRuntimeConfig({
      tianditu: {
        configured: true,
        enabled: true,
        tk: '  test_tianditu_tk_0000000000000001  '
      }
    }),
    {
      provider: 'TIANDITU',
      configured: true,
      enabled: true,
      proxyEnabled: false,
      tileProxyBase: '',
      tk: 'test_tianditu_tk_0000000000000001'
    }
  )

  assert.deepEqual(
    normalizeTiandituRuntimeConfig({
      tianditu: {
        configured: false,
        proxyEnabled: true,
        tileProxyBase: '/api/ops/map/tiles/tdt',
        tk: 'should-not-leak'
      }
    }),
    {
      provider: 'TIANDITU',
      configured: false,
      enabled: false,
      proxyEnabled: false,
      tileProxyBase: '',
      tk: ''
    }
  )
})

test('normalizeGisHomeConfig applies defaults, clamps values, and filters invalid arrays', () => {
  const defaults = normalizeGisHomeConfig(null)
  assert.deepEqual(defaults, DEFAULT_GIS_HOME_CONFIG)

  const customized = normalizeGisHomeConfig({
    headerDisplayMode: 'ALWAYS',
    screenTitle: '  江苏省源网荷储示范大屏  ',
    showLiveClock: false,
    defaultBasemap: 'INVALID_MAP',
    defaultMetricMode: 'ANNUAL_LOAD',
    defaultPitchDeg: 99,
    autoFitProjects: 'false',
    defaultCenterLng: 220,
    defaultCenterLat: -95,
    defaultDistanceKm: 0.2,
    defaultActiveProvince: '  江苏省  ',
    showBuildings3D: false,
    showTerrain3D: true,
    provinceTopN: 40,
    enabledKpiCards: ['ANNUAL_SAVINGS', 'UNKNOWN_CARD', 'PROJECT_TOTAL'],
    enabledMetricModes: ['MARKER', 'PV_CAP', 'BOGUS'],
    enabledQuickLinks: [],
    autoRefreshSeconds: 99999
  })

  assert.equal(customized.headerDisplayMode, 'ALWAYS')
  assert.equal(customized.screenTitle, '江苏省源网荷储示范大屏')
  assert.equal(customized.showLiveClock, false)
  assert.equal(customized.defaultBasemap, 'amap_darkblue')
  assert.equal(customized.defaultMetricMode, 'MARKER')
  assert.equal(customized.defaultPitchDeg, 75)
  assert.equal(customized.autoFitProjects, false)
  assert.equal(customized.defaultCenterLng, 180)
  assert.equal(customized.defaultCenterLat, -85)
  assert.equal(customized.defaultDistanceKm, 1)
  assert.equal(customized.defaultActiveProvince, '江苏省')
  assert.equal(customized.showBuildings3D, false)
  assert.equal(customized.showTerrain3D, true)
  assert.equal(customized.provinceTopN, 10)
  assert.deepEqual(customized.enabledKpiCards, ['ANNUAL_SAVINGS', 'PROJECT_TOTAL'])
  assert.deepEqual(customized.enabledMetricModes, ['MARKER', 'PV_CAP'])
  assert.deepEqual(customized.enabledQuickLinks, [])
  assert.equal(customized.autoRefreshSeconds, 3600)
})

test('normalizeGisHomeConfig 保留路灯台账与看板快捷直达并过滤非法标识', () => {
  const normalized = normalizeGisHomeConfig({
    enabledQuickLinks: ['SURVEY', 'STREETLIGHT_SURVEY', 'STREETLIGHT_DASHBOARD', 'INVALID_LINK']
  })
  assert.deepEqual(normalized.enabledQuickLinks, [
    'SURVEY',
    'STREETLIGHT_SURVEY',
    'STREETLIGHT_DASHBOARD'
  ])
})
