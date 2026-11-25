import { defineStore } from 'pinia'
import { ref } from 'vue'
import { mapConfigApi } from '@/api/loadsim'
import { normalizeRuntimeMapConfig } from '@/utils/mapConfigUtils'

export const useMapConfigStore = defineStore('mapConfig', () => {
  const loaded = ref(false)
  const loading = ref(false)
  const configured = ref(false)
  const enabled = ref(false)
  const amapKey = ref('')
  const amapSecurityCode = ref('')

  let inflightPromise = null

  const applyRuntimeConfig = (raw) => {
    const normalized = normalizeRuntimeMapConfig(raw)
    configured.value = normalized.configured
    enabled.value = normalized.enabled
    amapKey.value = normalized.amapKey
    amapSecurityCode.value = normalized.amapSecurityCode
    loaded.value = true
  }

  const fetchRuntimeConfig = async (force = false) => {
    if (!force && loaded.value) {
      return {
        configured: configured.value,
        enabled: enabled.value,
        amapKey: amapKey.value,
        amapSecurityCode: amapSecurityCode.value
      }
    }
    if (inflightPromise) {
      return inflightPromise
    }
    loading.value = true
    inflightPromise = mapConfigApi
      .getRuntimeConfig({ silentError: true })
      .then((res) => {
        applyRuntimeConfig(res?.data)
        return {
          configured: configured.value,
          enabled: enabled.value,
          amapKey: amapKey.value,
          amapSecurityCode: amapSecurityCode.value
        }
      })
      .catch(() => {
        applyRuntimeConfig(null)
        return {
          configured: false,
          enabled: false,
          amapKey: '',
          amapSecurityCode: ''
        }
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
    inflightPromise = null
  }

  return {
    loaded,
    loading,
    configured,
    enabled,
    amapKey,
    amapSecurityCode,
    applyRuntimeConfig,
    fetchRuntimeConfig,
    reset
  }
})
