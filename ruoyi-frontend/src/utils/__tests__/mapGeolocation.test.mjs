import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import {
  AMAP_PIN_CURSOR_CSS,
  buildLocateSuccessMessage,
  formatGeolocationErrorMessage,
  isBrowserSecureContext,
  locateCurrentPosition,
  parseAmapRectangleCenter
} from '../mapGeolocation.js'
import { wgs84ToGcj02 } from '../coordTransform.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const srcRoot = path.resolve(__dirname, '../..')

test('isBrowserSecureContext 正确识别 HTTPS 与 localhost/回环地址', () => {
  assert.equal(isBrowserSecureContext({ isSecureContext: true, location: { hostname: 'gis.example.com' } }), true)
  assert.equal(isBrowserSecureContext({ isSecureContext: false, location: { hostname: 'localhost' } }), true)
  assert.equal(isBrowserSecureContext({ isSecureContext: false, location: { hostname: '127.0.0.1' } }), true)
  assert.equal(isBrowserSecureContext({ isSecureContext: false, location: { hostname: '[::1]' } }), true)
  assert.equal(isBrowserSecureContext({ isSecureContext: false, location: { hostname: '192.168.1.55' } }), false)
  assert.equal(isBrowserSecureContext(null), false)
})

test('parseAmapRectangleCenter 正确解析有效矩形边界并过滤非法输入', () => {
  const center = parseAmapRectangleCenter('116.20,39.80;116.60,40.00')
  assert.ok(center)
  assert.ok(Math.abs(center.lng - 116.4) < 1e-9)
  assert.ok(Math.abs(center.lat - 39.9) < 1e-9)

  assert.equal(parseAmapRectangleCenter(''), null)
  assert.equal(parseAmapRectangleCenter('invalid'), null)
  assert.equal(parseAmapRectangleCenter('116.20,39.80'), null)
  assert.equal(parseAmapRectangleCenter('NaN,39.80;116.60,40.00'), null)
})

test('formatGeolocationErrorMessage 与 buildLocateSuccessMessage 输出友好中文提示', () => {
  assert.match(formatGeolocationErrorMessage(null, false), /HTTP|HTTPS/)
  assert.match(formatGeolocationErrorMessage({ code: 1, message: 'denied' }, true), /权限/)
  assert.match(formatGeolocationErrorMessage({ code: 2, message: '' }, true), /暂时无法/)
  assert.match(formatGeolocationErrorMessage({ code: 3, message: '' }, true), /超时/)
  assert.match(formatGeolocationErrorMessage({ message: '自定义错误' }, true), /自定义错误/)

  assert.match(buildLocateSuccessMessage({ ok: true, source: 'gps', accuracy: 18.6 }), /±19m/)
  assert.match(buildLocateSuccessMessage({ ok: true, source: 'gps', accuracy: null }), /已定位到当前位置/)
  assert.match(buildLocateSuccessMessage({ ok: true, source: 'amap_ip', city: '北京市' }), /IP 定位到「北京市」/)
})

test('AMAP_PIN_CURSOR_CSS 为有效 SVG data URI 光标且不含 crosshair', () => {
  assert.match(AMAP_PIN_CURSOR_CSS, /^url\("data:image\/svg\+xml,/)
  assert.match(AMAP_PIN_CURSOR_CSS, /,\s*pointer$/)
  assert.doesNotMatch(AMAP_PIN_CURSOR_CSS, /crosshair/i)
})

test('locateCurrentPosition: 安全上下文下优先使用 GPS 并准确转换 GCJ-02', async () => {
  const wgsLng = 116.397128
  const wgsLat = 39.916527
  const [expectedGcjLng, expectedGcjLat] = wgs84ToGcj02(wgsLng, wgsLat)

  const res = await locateCurrentPosition({
    windowObj: { isSecureContext: true, location: { hostname: 'app.example.com' } },
    navigatorObj: {
      geolocation: {
        getCurrentPosition(success) {
          success({ coords: { longitude: wgsLng, latitude: wgsLat, accuracy: 12.4 } })
        }
      }
    },
    allowAmapIpFallback: true
  })

  assert.equal(res.ok, true)
  assert.equal(res.source, 'gps')
  assert.equal(res.isApproximate, false)
  assert.equal(res.wgsLng, wgsLng)
  assert.equal(res.wgsLat, wgsLat)
  assert.ok(Math.abs(res.gcjLng - expectedGcjLng) < 1e-5)
  assert.ok(Math.abs(res.gcjLat - expectedGcjLat) < 1e-5)
  assert.equal(res.accuracy, 12.4)
  assert.equal(res.zoomHint, 16)
})

test('locateCurrentPosition: 非 HTTPS 或 GPS 拒绝时自动回退高德 IP 定位并转回 WGS-84', async () => {
  const fakeBounds = {
    getCenter() {
      return {
        getLng: () => 116.4034,
        getLat: () => 39.9241
      }
    }
  }
  const fakeAMap = {
    CitySearch: class {
      getLocalCity(cb) {
        cb('complete', { city: '北京市', bounds: fakeBounds })
      }
    }
  }

  // 场景 A: HTTP 非安全地址直接回退 IP
  const httpRes = await locateCurrentPosition({
    windowObj: { isSecureContext: false, location: { hostname: '192.168.10.20' }, AMap: fakeAMap },
    navigatorObj: { geolocation: { getCurrentPosition: () => { throw new Error('should not call') } } },
    allowAmapIpFallback: true
  })
  assert.equal(httpRes.ok, true)
  assert.equal(httpRes.source, 'amap_ip')
  assert.equal(httpRes.isApproximate, true)
  assert.equal(httpRes.city, '北京市')
  assert.ok(Math.abs(httpRes.wgsLng - 116.3971) < 0.01)
  assert.ok(Math.abs(httpRes.wgsLat - 39.918) < 0.01)
  assert.equal(httpRes.zoomHint, 12)

  // 场景 B: GPS 权限拒绝后懒加载 SDK 并回退 IP
  let loaded = false
  const deniedRes = await locateCurrentPosition({
    windowObj: { isSecureContext: true, location: { hostname: 'app.example.com' } },
    navigatorObj: {
      geolocation: {
        getCurrentPosition(_ok, fail) {
          fail({ code: 1, message: 'User denied Geolocation' })
        }
      }
    },
    allowAmapIpFallback: true,
    amapKey: 'test-key',
    securityJsCode: 'test-sec',
    loadSdkFn: async () => {
      loaded = true
      return fakeAMap
    }
  })
  assert.equal(loaded, true)
  assert.equal(deniedRes.ok, true)
  assert.equal(deniedRes.source, 'amap_ip')
  assert.equal(deniedRes.isApproximate, true)
  assert.match(deniedRes.gpsReason, /权限/)
})

test('locateCurrentPosition: GPS 与高德 IP 均不可用时返回友好失败提示', async () => {
  const res = await locateCurrentPosition({
    windowObj: { isSecureContext: false, location: { hostname: '10.0.0.5' } },
    navigatorObj: {},
    allowAmapIpFallback: true,
    amapKey: ''
  })
  assert.equal(res.ok, false)
  assert.equal(res.source, 'none')
  assert.equal(res.wgsLng, null)
  assert.equal(res.wgsLat, null)
  assert.match(res.message, /HTTP|HTTPS/)
})

test('回归守卫: 全部 7 个地图视图移除狙击准星并接入 AmapLocateButton', () => {
  const mapFiles = [
    'components/GisViewportPickerDialog.vue',
    'views/home/HomeView.vue',
    'views/ops/MapManageView.vue',
    'views/loadsim/components/ChinaMapPicker.vue',
    'views/loadsim/streetlight/StreetlightSurveyManageView.vue',
    'views/loadsim/streetlight/StreetlightFieldMobileView.vue',
    'views/loadsim/components/RooftopEarthMeasureWindow.vue'
  ]

  for (const rel of mapFiles) {
    const full = path.join(srcRoot, rel)
    const content = fs.readFileSync(full, 'utf8')
    assert.doesNotMatch(content, /<Aim\b/, `${rel} 不应残留 <Aim /> 准星图标`)
    assert.doesNotMatch(content, /center-crosshair/, `${rel} 不应残留 center-crosshair`)
    assert.doesNotMatch(content, /m-crosshair/, `${rel} 不应残留 m-crosshair`)
    assert.doesNotMatch(content, /cross-ring/, `${rel} 不应残留 cross-ring`)
    assert.match(content, /AmapLocateButton/, `${rel} 必须接入 AmapLocateButton 定位按钮`)
  }
})
