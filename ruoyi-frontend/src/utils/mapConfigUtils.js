/**
 * 地图配置规范化与展示模式判定工具
 */

export function normalizeRuntimeMapConfig(raw) {
  const amapKey = typeof raw?.amapKey === 'string' ? raw.amapKey.trim() : ''
  const amapSecurityCode = typeof raw?.amapSecurityCode === 'string' ? raw.amapSecurityCode.trim() : ''
  const rawFlag = raw?.configured ?? raw?.enabled
  const configured = Boolean(rawFlag) && amapKey.length > 0

  return {
    provider: 'AMAP',
    configured,
    enabled: configured,
    amapKey: configured ? amapKey : '',
    amapSecurityCode: configured ? amapSecurityCode : ''
  }
}

export function resolveEffectiveMapMode(requestedMode, configured) {
  if (configured === true && requestedMode === 'amap') {
    return 'amap'
  }
  return 'builtin'
}

export function maskAmapKey(raw) {
  const trimmed = typeof raw === 'string' ? raw.trim() : ''
  if (!trimmed) {
    return ''
  }
  if (trimmed.length <= 8) {
    return '****'
  }
  return `${trimmed.slice(0, 4)}****${trimmed.slice(-4)}`
}
