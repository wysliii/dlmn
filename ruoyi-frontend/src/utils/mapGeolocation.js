/**
 * 统一地理定位工具（浏览器 GPS + 高德 IP 城市定位兜底 + 高德风格选点指针）
 * 纯 ES Module（使用相对 .js 路径），兼容 Node unit tests 与 Vite 前端打包
 */

import { gcj02ToWgs84Exact, wgs84ToGcj02 } from './coordTransform.js'
import { ensureAmapPlugins, loadAmapSdk } from './amapLoader.js'

const AMAP_PIN_CURSOR_SVG = [
  '<svg xmlns="http://www.w3.org/2000/svg" width="24" height="32" viewBox="0 0 24 32">',
  '<ellipse cx="12" cy="29.5" rx="4.5" ry="1.8" fill="rgba(15,23,42,0.28)"/>',
  '<path d="M12 1.5C6.2 1.5 1.5 6.2 1.5 12c0 7.1 10.5 17 10.5 17s10.5-9.9 10.5-17C22.5 6.2 17.8 1.5 12 1.5z" fill="#ef4444" stroke="#ffffff" stroke-width="2"/>',
  '<circle cx="12" cy="11.8" r="4" fill="#ffffff"/>',
  '</svg>'
].join('')

/**
 * 高德风格珊瑚红水滴选点光标（热点位于针尖 12, 29）
 */
export const AMAP_PIN_CURSOR_CSS = `url("data:image/svg+xml,${encodeURIComponent(AMAP_PIN_CURSOR_SVG)}") 12 29, pointer`

/**
 * 判断当前运行环境是否允许浏览器高精度 GPS 定位
 */
export function isBrowserSecureContext(win = globalThis.window) {
  if (!win) return false
  if (win.isSecureContext) return true
  const hostname = String(win.location?.hostname || '').toLowerCase()
  return hostname === 'localhost' || hostname === '127.0.0.1' || hostname === '[::1]'
}

/**
 * 解析高德 CitySearch 返回的矩形边界字符串（"lng1,lat1;lng2,lat2"）并计算中心点
 */
export function parseAmapRectangleCenter(rectangleStr) {
  if (typeof rectangleStr !== 'string') return null
  const parts = rectangleStr.trim().split(';')
  if (parts.length !== 2) return null

  const p1 = parts[0].split(',').map((s) => Number(s.trim()))
  const p2 = parts[1].split(',').map((s) => Number(s.trim()))
  if (p1.length < 2 || p2.length < 2) return null
  if (![p1[0], p1[1], p2[0], p2[1]].every((n) => Number.isFinite(n))) return null

  return {
    lng: (p1[0] + p2[0]) / 2,
    lat: (p1[1] + p2[1]) / 2
  }
}

/**
 * 格式化浏览器 GPS 定位失败原因（面向用户的中文友好文案）
 */
export function formatGeolocationErrorMessage(err, isSecure = true) {
  const rawMsg = typeof err?.message === 'string' ? err.message.trim() : ''
  if (!isSecure || /secure origins/i.test(rawMsg)) {
    return '当前为 HTTP 非安全地址，浏览器已禁用 GPS 定位（请改用 HTTPS 域名或 localhost 访问）'
  }
  if (err?.code === 1) {
    return '未授予定位权限，请在浏览器或手机设置中允许访问位置信息'
  }
  if (err?.code === 2) {
    return '暂时无法获取位置信息，请检查网络或移步室外开阔处重试'
  }
  if (err?.code === 3) {
    return 'GPS 定位超时，请检查信号或移步室外开阔处重试'
  }
  if (rawMsg) {
    return rawMsg
  }
  return '定位服务暂不可用，请稍后重试'
}

/**
 * 生成定位成功中文提示
 */
export function buildLocateSuccessMessage(result) {
  if (!result || !result.ok) {
    return result?.message || '定位服务暂不可用，请稍后重试'
  }
  if (result.source === 'gps') {
    const acc = Number(result.accuracy)
    if (Number.isFinite(acc) && acc > 0) {
      return `已定位到当前位置（精度 ±${Math.round(acc)}m）`
    }
    return '已定位到当前位置'
  }
  if (result.source === 'amap_ip') {
    const cityLabel = result.city ? `「${result.city}」` : '当前所在城市'
    return `已通过 IP 定位到${cityLabel}（城市级位置，请缩放或微调地图定位针）`
  }
  return '已定位到当前位置'
}

function extractGcjCenterFromCityResult(result) {
  const bounds = result?.bounds
  if (bounds && typeof bounds.getCenter === 'function') {
    const center = bounds.getCenter()
    if (center) {
      const lng = Number(typeof center.getLng === 'function' ? center.getLng() : center.lng)
      const lat = Number(typeof center.getLat === 'function' ? center.getLat() : center.lat)
      if (Number.isFinite(lng) && Number.isFinite(lat)) {
        return { lng, lat }
      }
    }
  }
  return parseAmapRectangleCenter(result?.rectangle)
}

function runAmapCitySearch(AMap, ensurePluginsFn, timeoutMs = 5000) {
  return new Promise(async (resolve) => {
    if (!AMap) {
      resolve(null)
      return
    }
    try {
      if (typeof AMap.CitySearch !== 'function') {
        if (typeof ensurePluginsFn === 'function') {
          await ensurePluginsFn(AMap, ['AMap.CitySearch'])
        }
        if (typeof AMap.CitySearch !== 'function' && typeof AMap.plugin === 'function') {
          await new Promise((pluginResolve) => {
            const pTimer = setTimeout(pluginResolve, 3000)
            try {
              AMap.plugin('AMap.CitySearch', () => {
                clearTimeout(pTimer)
                pluginResolve()
              })
            } catch {
              clearTimeout(pTimer)
              pluginResolve()
            }
          })
        }
      }
    } catch {
      resolve(null)
      return
    }

    if (typeof AMap.CitySearch !== 'function') {
      resolve(null)
      return
    }

    let settled = false
    const finish = (val) => {
      if (settled) return
      settled = true
      clearTimeout(timer)
      resolve(val)
    }

    const timer = setTimeout(() => finish(null), Math.max(1000, timeoutMs))
    try {
      const cs = new AMap.CitySearch()
      cs.getLocalCity((status, result) => {
        if (status === 'complete' && result) {
          const center = extractGcjCenterFromCityResult(result)
          if (center) {
            finish({
              gcjLng: center.lng,
              gcjLat: center.lat,
              city: typeof result.city === 'string' && result.city.trim() ? result.city.trim() : '当前城市',
              bounds: result.bounds || null
            })
            return
          }
        }
        finish(null)
      })
    } catch {
      finish(null)
    }
  })
}

function requestBrowserGps(geolocation, timeoutMs, maximumAgeMs) {
  return new Promise((resolve) => {
    let settled = false
    const finish = (res) => {
      if (settled) return
      settled = true
      clearTimeout(safetyTimer)
      resolve(res)
    }

    const safetyTimer = setTimeout(() => {
      finish({ ok: false, error: { code: 3, message: '' } })
    }, timeoutMs + 1500)

    try {
      geolocation.getCurrentPosition(
        (pos) => {
          const wgsLng = Number(pos?.coords?.longitude)
          const wgsLat = Number(pos?.coords?.latitude)
          if (!Number.isFinite(wgsLng) || !Number.isFinite(wgsLat)) {
            finish({ ok: false, error: { code: 2, message: '' } })
            return
          }
          const rawAcc = Number(pos?.coords?.accuracy)
          const accuracy = Number.isFinite(rawAcc) && rawAcc > 0 ? Number(rawAcc.toFixed(1)) : null
          finish({ ok: true, wgsLng: Number(wgsLng.toFixed(6)), wgsLat: Number(wgsLat.toFixed(6)), accuracy })
        },
        (err) => {
          finish({ ok: false, error: err })
        },
        {
          enableHighAccuracy: true,
          timeout: timeoutMs,
          maximumAge: maximumAgeMs
        }
      )
    } catch (err) {
      finish({ ok: false, error: err })
    }
  })
}

/**
 * 多级当前位置定位（优先浏览器高精度 GPS，失败或非 HTTPS 时自动回退高德 IP 城市定位）
 */
export async function locateCurrentPosition(options = {}) {
  const {
    timeoutMs = 8000,
    maximumAgeMs = 10000,
    allowAmapIpFallback = true,
    amapKey = '',
    securityJsCode = '',
    navigatorObj = globalThis.navigator,
    windowObj = globalThis.window,
    loadSdkFn = loadAmapSdk,
    ensurePluginsFn = ensureAmapPlugins
  } = options

  const secure = isBrowserSecureContext(windowObj)
  let gpsReason = ''

  if (!secure) {
    gpsReason = formatGeolocationErrorMessage(null, false)
  } else if (!navigatorObj?.geolocation || typeof navigatorObj.geolocation.getCurrentPosition !== 'function') {
    gpsReason = '当前浏览器不支持 GPS 定位，请手动搜索或拖动地图选点'
  } else {
    const gpsRes = await requestBrowserGps(navigatorObj.geolocation, timeoutMs, maximumAgeMs)
    if (gpsRes.ok) {
      const [gcjLngRaw, gcjLatRaw] = wgs84ToGcj02(gpsRes.wgsLng, gpsRes.wgsLat)
      const result = {
        ok: true,
        source: 'gps',
        isApproximate: false,
        wgsLng: gpsRes.wgsLng,
        wgsLat: gpsRes.wgsLat,
        gcjLng: Number(gcjLngRaw.toFixed(6)),
        gcjLat: Number(gcjLatRaw.toFixed(6)),
        accuracy: gpsRes.accuracy,
        city: '',
        bounds: null,
        zoomHint: 16,
        distanceKmHint: 1.2
      }
      return { ...result, message: buildLocateSuccessMessage(result) }
    }
    gpsReason = formatGeolocationErrorMessage(gpsRes.error, true)
  }

  if (allowAmapIpFallback) {
    let AMap = windowObj?.AMap || null
    if (!AMap && typeof amapKey === 'string' && amapKey.trim() && typeof loadSdkFn === 'function') {
      try {
        AMap = await loadSdkFn(amapKey.trim(), typeof securityJsCode === 'string' ? securityJsCode.trim() : '', ['AMap.CitySearch'])
      } catch {
        AMap = windowObj?.AMap || null
      }
    }

    if (AMap) {
      const ipRes = await runAmapCitySearch(AMap, ensurePluginsFn, 5000)
      if (ipRes) {
        const [wgsLngRaw, wgsLatRaw] = gcj02ToWgs84Exact(ipRes.gcjLng, ipRes.gcjLat)
        const result = {
          ok: true,
          source: 'amap_ip',
          isApproximate: true,
          wgsLng: Number(wgsLngRaw.toFixed(6)),
          wgsLat: Number(wgsLatRaw.toFixed(6)),
          gcjLng: Number(ipRes.gcjLng.toFixed(6)),
          gcjLat: Number(ipRes.gcjLat.toFixed(6)),
          accuracy: null,
          city: ipRes.city,
          bounds: ipRes.bounds,
          zoomHint: 12,
          distanceKmHint: 28
        }
        return {
          ...result,
          message: buildLocateSuccessMessage(result),
          gpsReason
        }
      }
    }
  }

  return {
    ok: false,
    source: 'none',
    isApproximate: false,
    wgsLng: null,
    wgsLat: null,
    gcjLng: null,
    gcjLat: null,
    accuracy: null,
    city: '',
    bounds: null,
    zoomHint: 12,
    distanceKmHint: 28,
    message: gpsReason || '定位服务暂不可用，请稍后重试'
  }
}
