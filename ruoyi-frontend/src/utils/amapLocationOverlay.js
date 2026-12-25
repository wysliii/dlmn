/**
 * 高德风格定位蓝点（带呼吸波纹 + 精度圈）与水滴位置图钉 Overlay 助手
 * 兼容 AMap JS API 2.0 与 Three.js CSS2DObject
 */

const AMAP_LOCATION_STYLE_ID = 'amap-location-overlay-styles'

function escapeHtml(raw) {
  return String(raw ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

/**
 * 在 document.head 单次注入高德定位蓝点与水滴图钉样式
 */
export function ensureAmapLocationOverlayStyles() {
  if (typeof document === 'undefined' || document.getElementById(AMAP_LOCATION_STYLE_ID)) return
  const style = document.createElement('style')
  style.id = AMAP_LOCATION_STYLE_ID
  style.textContent = `
    .amap-user-loc-wrap {
      position: relative;
      width: 36px;
      height: 36px;
      pointer-events: none;
      user-select: none;
      display: flex;
      align-items: center;
      justify-content: center;
    }
    .amap-user-loc-pulse {
      position: absolute;
      left: 50%;
      top: 50%;
      width: 32px;
      height: 32px;
      border-radius: 50%;
      background: rgba(22, 119, 255, 0.28);
      transform: translate(-50%, -50%) scale(0.55);
      animation: amapUserLocPulse 2.1s ease-out infinite;
      pointer-events: none;
    }
    .amap-user-loc-core {
      position: relative;
      width: 16px;
      height: 16px;
      border-radius: 50%;
      background: #1677ff;
      border: 3px solid #ffffff;
      box-shadow: 0 2px 8px rgba(22, 119, 255, 0.55);
      box-sizing: border-box;
      pointer-events: none;
    }
    @keyframes amapUserLocPulse {
      0% {
        transform: translate(-50%, -50%) scale(0.55);
        opacity: 0.85;
      }
      70% {
        transform: translate(-50%, -50%) scale(1.22);
        opacity: 0;
      }
      100% {
        transform: translate(-50%, -50%) scale(1.22);
        opacity: 0;
      }
    }
    .amap-teardrop-marker {
      position: relative;
      width: 32px;
      height: 42px;
      pointer-events: auto;
      user-select: none;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: flex-end;
    }
    .amap-teardrop-svg {
      display: block;
      width: 32px;
      height: 42px;
      filter: drop-shadow(0 3px 5px rgba(15, 23, 42, 0.28));
    }
    .amap-teardrop-label {
      position: absolute;
      bottom: 44px;
      left: 50%;
      transform: translateX(-50%);
      padding: 2px 8px;
      border-radius: 6px;
      background: rgba(15, 23, 42, 0.86);
      color: #f8fafc;
      font-size: 11px;
      font-weight: 600;
      white-space: nowrap;
      box-shadow: 0 2px 8px rgba(15, 23, 42, 0.3);
      pointer-events: none;
    }
  `
  document.head.appendChild(style)
}

/**
 * 生成高德风格当前位置呼吸蓝点 HTML
 */
export function createAmapUserLocationDotHtml(title = '当前位置') {
  const safeTitle = escapeHtml(title || '当前位置')
  return `<div class="amap-user-loc-wrap" title="${safeTitle}" aria-label="${safeTitle}"><span class="amap-user-loc-pulse"></span><span class="amap-user-loc-core"></span></div>`
}

/**
 * 生成高德风格水滴选点 Marker HTML（配合 anchor: 'bottom-center'，针尖精确落点）
 */
export function createAmapTeardropMarkerContent({ variant = 'red', label = '' } = {}) {
  const isBlue = variant === 'blue'
  const gradId = isBlue ? 'amapTdGradBlue' : 'amapTdGradRed'
  const cTop = isBlue ? '#3b82f6' : '#ff5a5f'
  const cBottom = isBlue ? '#1677ff' : '#e11d48'
  const labelHtml = label
    ? `<span class="amap-teardrop-label">${escapeHtml(label)}</span>`
    : ''

  return `<div class="amap-teardrop-marker">${labelHtml}<svg class="amap-teardrop-svg" viewBox="0 0 32 42" width="32" height="42" xmlns="http://www.w3.org/2000/svg" aria-hidden="true"><defs><linearGradient id="${gradId}" x1="0%" y1="0%" x2="0%" y2="100%"><stop offset="0%" stop-color="${cTop}"/><stop offset="100%" stop-color="${cBottom}"/></linearGradient></defs><ellipse cx="16" cy="39" rx="5.5" ry="2.2" fill="rgba(15,23,42,0.26)"/><path d="M16 2C8.82 2 3 7.82 3 15c0 9.4 13 24 13 24s13-14.6 13-24C29 7.82 23.18 2 16 2z" fill="url(#${gradId})" stroke="#ffffff" stroke-width="2.2" stroke-linejoin="round"/><circle cx="16" cy="14.6" r="5" fill="#ffffff"/></svg></div>`
}

/**
 * 在 AMap 地图实例上管理当前位置呼吸蓝点 + 精度光环
 */
export function createAmapUserLocationOverlay(AMap, map) {
  let marker = null
  let circle = null
  let destroyed = false

  ensureAmapLocationOverlayStyles()

  const safeRemove = (overlay) => {
    if (!overlay) return
    try {
      map?.remove?.(overlay)
    } catch {
      // ignore
    }
    try {
      overlay.setMap?.(null)
    } catch {
      // ignore
    }
  }

  function update(payload) {
    if (destroyed || !AMap || !map || !payload) return
    const gcjLng = Number(payload.gcjLng)
    const gcjLat = Number(payload.gcjLat)
    if (!Number.isFinite(gcjLng) || !Number.isFinite(gcjLat)) {
      clear()
      return
    }
    const accuracy = Number(payload.accuracy)
    const showCircle =
      !payload.isApproximate &&
      Number.isFinite(accuracy) &&
      accuracy > 0 &&
      accuracy <= 2000

    if (!marker) {
      marker = new AMap.Marker({
        position: [gcjLng, gcjLat],
        content: createAmapUserLocationDotHtml(
          payload.isApproximate ? '当前城市（IP 近似位置）' : '当前位置'
        ),
        anchor: 'center',
        zIndex: 180,
        clickable: false,
        bubble: true,
        map
      })
    } else {
      marker.setPosition([gcjLng, gcjLat])
      if (typeof marker.setMap === 'function') marker.setMap(map)
      marker.show?.()
    }

    if (showCircle && typeof AMap.Circle === 'function') {
      if (!circle) {
        circle = new AMap.Circle({
          center: [gcjLng, gcjLat],
          radius: accuracy,
          fillColor: '#1677ff',
          fillOpacity: 0.14,
          strokeColor: '#1677ff',
          strokeOpacity: 0.45,
          strokeWeight: 1.5,
          zIndex: 175,
          bubble: true,
          clickable: false,
          map
        })
      } else {
        circle.setCenter([gcjLng, gcjLat])
        circle.setRadius(accuracy)
        if (typeof circle.setMap === 'function') circle.setMap(map)
        circle.show?.()
      }
    } else if (circle) {
      circle.hide?.()
    }
  }

  function clear() {
    if (marker) {
      safeRemove(marker)
      marker = null
    }
    if (circle) {
      safeRemove(circle)
      circle = null
    }
  }

  function destroy() {
    destroyed = true
    clear()
  }

  return {
    update,
    clear,
    destroy
  }
}
