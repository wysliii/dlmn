export const DEFAULT_AMAP_PLUGINS = [
  'AMap.PlaceSearch',
  'AMap.AutoComplete',
  'AMap.Geocoder',
  'AMap.ToolBar',
  'AMap.Scale'
]

let loadedSignature = ''
let inFlightSignature = ''
let inFlightPromise = null

function removeExistingAmapScripts() {
  const scripts = document.querySelectorAll('script[data-amap-sdk="true"]')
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
    const script = document.createElement('script')
    const pluginQuery = pluginList.length > 0 ? `&plugin=${pluginList.map((p) => encodeURIComponent(p)).join(',')}` : ''
    script.src = `https://webapi.amap.com/maps?v=2.0&key=${encodeURIComponent(key)}${pluginQuery}`
    script.async = true
    script.setAttribute('data-amap-sdk', 'true')
    script.onload = () => {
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
