import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { mapConfigApi } from '@/api/loadsim'
import {
  normalizeGisHomeConfig,
  normalizeRuntimeMapConfig,
  normalizeTiandituRuntimeConfig
} from '@/utils/mapConfigUtils'

export const useMapConfigStore = defineStore('mapConfig', () => {
  const loaded = ref(false)
  const loading = ref(false)
  const configured = ref(false)
  const enabled = ref(false)
  const amapKey = ref('')
  const amapSecurityCode = ref('')
  const tiandituConfigured = ref(false)
  const tiandituEnabled = ref(false)
  const tiandituProxyEnabled = ref(false)
  const tiandituTileProxyBase = ref('')
  const tiandituTk = ref('')
  const gisHomeConfig = ref(normalizeGisHomeConfig(null))

  let inflightPromise = null

  const tiandituTileSource = computed(() => ({
    provider: 'TIANDITU',
    configured: tiandituConfigured.value,
    enabled: tiandituEnabled.value,
    proxyEnabled: tiandituProxyEnabled.value,
    tileProxyBase: tiandituTileProxyBase.value,
    tk: tiandituTk.value
  }))

  const buildSnapshot = () => ({
    configured: configured.value,
    enabled: enabled.value,
    amapKey: amapKey.value,
    amapSecurityCode: amapSecurityCode.value,
    tianditu: {
      provider: 'TIANDITU',
      configured: tiandituConfigured.value,
      enabled: tiandituEnabled.value,
      proxyEnabled: tiandituProxyEnabled.value,
      tileProxyBase: tiandituTileProxyBase.value,
      tk: tiandituTk.value
    },
    gisHome: gisHomeConfig.value
  })

  const applyTiandituRuntimeConfig = (raw) => {
    const normalized = normalizeTiandituRuntimeConfig(raw)
    tiandituConfigured.value = normalized.configured
    tiandituEnabled.value = normalized.enabled
    tiandituProxyEnabled.value = normalized.proxyEnabled
    tiandituTileProxyBase.value = normalized.tileProxyBase
    tiandituTk.value = normalized.tk
  }

  const applyGisHomeConfig = (raw) => {
    gisHomeConfig.value = normalizeGisHomeConfig(raw)
  }

  const applyRuntimeConfig = (raw) => {
    const normalized = normalizeRuntimeMapConfig(raw)
    configured.value = normalized.configured
    enabled.value = normalized.enabled
    amapKey.value = normalized.amapKey
    amapSecurityCode.value = normalized.amapSecurityCode
    if (raw && (raw.tianditu || raw.provider === 'TIANDITU')) {
      applyTiandituRuntimeConfig(raw)
    } else if (!raw) {
      applyTiandituRuntimeConfig(null)
    }
    if (raw && (raw.gisHome || raw.provider === 'GIS_HOME')) {
      applyGisHomeConfig(raw)
    } else if (!raw) {
      applyGisHomeConfig(null)
    }
    loaded.value = true
  }

  const fetchRuntimeConfig = async (force = false) => {
    if (!force && loaded.value) {
      return buildSnapshot()
    }
    if (inflightPromise) {
      return inflightPromise
    }
    loading.value = true
    inflightPromise = mapConfigApi
      .getRuntimeConfig({ silentError: true })
      .then((res) => {
        applyRuntimeConfig(res?.data)
        return buildSnapshot()
      })
      .catch(() => {
        applyRuntimeConfig(null)
        return buildSnapshot()
      })
      .finally(() => {
        loading.value = false
        inflightPromise = null
      })

    return inflightPromise
  }

  const reset = () => {
    loaded.value = false
    loading.value = false
    configured.value = false
    enabled.value = false
    amapKey.value = ''
    amapSecurityCode.value = ''
    tiandituConfigured.value = false
    tiandituEnabled.value = false
    tiandituProxyEnabled.value = false
    tiandituTileProxyBase.value = ''
    tiandituTk.value = ''
    gisHomeConfig.value = normalizeGisHomeConfig(null)
    inflightPromise = null
  }

  return {
    loaded,
    loading,
    configured,
    enabled,
    amapKey,
    amapSecurityCode,
    tiandituConfigured,
    tiandituEnabled,
    tiandituProxyEnabled,
    tiandituTileProxyBase,
    tiandituTk,
    tiandituTileSource,
    gisHomeConfig,
    applyRuntimeConfig,
    applyTiandituRuntimeConfig,
    applyGisHomeConfig,
    fetchRuntimeConfig,
    reset
  }
})
