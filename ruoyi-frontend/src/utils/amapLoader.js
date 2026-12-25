export const DEFAULT_AMAP_PLUGINS = [
  'AMap.PlaceSearch',
  'AMap.AutoComplete',
  'AMap.Geocoder',
  'AMap.ToolBar',
  'AMap.Scale',
  'AMap.CitySearch'
]

let loadedSignature = ''
let inFlightSignature = ''
let inFlightPromise = null
let loadedLocaKey = ''
let inFlightLocaKey = ''
let inFlightLocaPromise = null

function removeExistingAmapScripts() {
  const scripts = document.querySelectorAll('script[data-amap-sdk="true"]')
  scripts.forEach((node) => {
    node.parentNode?.removeChild(node)
  })
}

function removeExistingLocaScripts() {
  const scripts = document.querySelectorAll('script[data-amap-loca="true"]')
  scripts.forEach((node) => {
    node.parentNode?.removeChild(node)
  })
}

export function loadAmapSdk(amapKey, securityJsCode = '', plugins = DEFAULT_AMAP_PLUGINS) {
  const key = typeof amapKey === 'string' ? amapKey.trim() : ''
  const sec = typeof securityJsCode === 'string' ? securityJsCode.trim() : ''
  if (!key) {
    return Promise.reject(new Error('未配置有效的高德地图 Web JS API Key'))
  }

  const pluginList = Array.isArray(plugins) && plugins.length > 0 ? plugins : DEFAULT_AMAP_PLUGINS
  const signature = `${key}::${sec}`
  if (
    window.AMap &&
    typeof window.AMap.Map === 'function' &&
    loadedSignature === signature
  ) {
    return ensureAmapPlugins(window.AMap, pluginList)
  }

  if (inFlightPromise && inFlightSignature === signature) {
    return inFlightPromise
  }

  removeExistingAmapScripts()
  if (loadedSignature !== signature) {
    loadedSignature = ''
    try {
      delete window.AMap
    } catch {
      window.AMap = undefined
    }
  }

  if (sec) {
    window._AMapSecurityConfig = { securityJsCode: sec }
  } else {
    try {
      delete window._AMapSecurityConfig
    } catch {
      window._AMapSecurityConfig = undefined
    }
  }

  inFlightSignature = signature
  inFlightPromise = new Promise((resolve, reject) => {
    let settled = false
    const script = document.createElement('script')
    const pluginQuery = pluginList.length > 0 ? `&plugin=${pluginList.map((p) => encodeURIComponent(p)).join(',')}` : ''
    script.src = `https://webapi.amap.com/maps?v=2.0&key=${encodeURIComponent(key)}${pluginQuery}`
    script.async = true
    script.setAttribute('data-amap-sdk', 'true')

    const timeoutTimer = setTimeout(() => {
      if (settled) return
      settled = true
      inFlightPromise = null
      inFlightSignature = ''
      loadedSignature = ''
      removeExistingAmapScripts()
      reject(new Error('高德地图 JS SDK 加载超时（8秒），已自动降级备用地图引擎'))
    }, 8000)

    script.onload = () => {
      if (settled) return
      settled = true
      clearTimeout(timeoutTimer)
      inFlightPromise = null
      inFlightSignature = ''
      if (window.AMap && typeof window.AMap.Map === 'function') {
        loadedSignature = signature
        ensureAmapPlugins(window.AMap, pluginList).then(resolve).catch(() => resolve(window.AMap))
      } else {
        removeExistingAmapScripts()
        loadedSignature = ''
        reject(new Error('高德地图 JS SDK 加载异常，请检查 Key 与安全密钥配置'))
      }
    }
    script.onerror = () => {
      if (settled) return
      settled = true
      clearTimeout(timeoutTimer)
      inFlightPromise = null
      inFlightSignature = ''
      loadedSignature = ''
      removeExistingAmapScripts()
      reject(new Error('高德地图 JS SDK 加载失败，请检查网络、Key 或域名白名单配置'))
    }
    document.head.appendChild(script)
  })

  return inFlightPromise
}

export function ensureAmapPlugins(AMap, plugins = DEFAULT_AMAP_PLUGINS) {
  if (!AMap) {
    return Promise.resolve(AMap)
  }
  const missing = (Array.isArray(plugins) ? plugins : []).filter((name) => {
    const shortName = String(name || '').replace(/^AMap\./, '')
    return shortName && typeof AMap[shortName] !== 'function'
  })
  if (missing.length === 0 || typeof AMap.plugin !== 'function') {
    return Promise.resolve(AMap)
  }
  return new Promise((resolve) => {
    let settled = false
    const timer = setTimeout(() => {
      if (!settled) {
        settled = true
        resolve(AMap)
      }
    }, 5000)

    try {
      AMap.plugin(missing, () => {
        if (!settled) {
          settled = true
          clearTimeout(timer)
          resolve(AMap)
        }
      })
    } catch {
      if (!settled) {
        settled = true
        clearTimeout(timer)
        resolve(AMap)
      }
    }
  })
}

/**
 * 加载高德 Loca 2.0 真 3D 数据可视化 SDK（加载失败时平稳返回 null，不阻断高德主底图渲染）
 */
export async function loadAmapLocaSdk(amapKey, securityJsCode = '') {
  const key = typeof amapKey === 'string' ? amapKey.trim() : ''
  if (!key) {
    return null
  }

  try {
    if (!window.AMap || typeof window.AMap.Map !== 'function') {
      await loadAmapSdk(key, securityJsCode, DEFAULT_AMAP_PLUGINS)
    }
  } catch {
    return null
  }

  if (
    window.Loca &&
    typeof window.Loca.Container === 'function' &&
    loadedLocaKey === key
  ) {
    return window.Loca
  }

  if (inFlightLocaPromise && inFlightLocaKey === key) {
    return inFlightLocaPromise
  }

  removeExistingLocaScripts()
  if (loadedLocaKey !== key) {
    loadedLocaKey = ''
    try {
      delete window.Loca
    } catch {
      window.Loca = undefined
    }
  }

  inFlightLocaKey = key
  inFlightLocaPromise = new Promise((resolve) => {
    let settled = false
    const finish = (locaObj) => {
      if (settled) return
      settled = true
      clearTimeout(timer)
      inFlightLocaPromise = null
      inFlightLocaKey = ''
      resolve(locaObj)
    }

    const timer = setTimeout(() => {
      removeExistingLocaScripts()
      loadedLocaKey = ''
      finish(null)
    }, 6000)

    const script = document.createElement('script')
    script.src = `https://webapi.amap.com/loca?v=2.0.0&key=${encodeURIComponent(key)}`
    script.async = true
    script.setAttribute('data-amap-loca', 'true')
    script.onload = () => {
      if (window.Loca && typeof window.Loca.Container === 'function') {
        loadedLocaKey = key
        finish(window.Loca)
      } else {
        removeExistingLocaScripts()
        loadedLocaKey = ''
        finish(null)
      }
    }
    script.onerror = () => {
      removeExistingLocaScripts()
      loadedLocaKey = ''
      finish(null)
    }
    document.head.appendChild(script)
  })

  return inFlightLocaPromise
}
