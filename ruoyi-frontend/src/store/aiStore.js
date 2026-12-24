import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { aiApi } from '@/api/ai'
import { useAuthStore } from '@/store/authStore'

/**
 * 全局 AI 运行时状态 Store（零密钥）：
 * 供未来全站所有业务页面 1 行判断是否展示 AI 辅助按钮，并自动在未配置/停用时静默降级。
 */
export const useAiStore = defineStore('ai', () => {
  const authStore = useAuthStore()
  const loaded = ref(false)
  const loading = ref(false)
  const enabled = ref(false)
  const configured = ref(false)
  const scenes = ref({})

  let inflightPromise = null

  const applyRuntimeConfig = (raw) => {
    enabled.value = Boolean(raw?.enabled)
    configured.value = Boolean(raw?.configured)
    scenes.value = raw?.scenes && typeof raw.scenes === 'object' ? raw.scenes : {}
    loaded.value = true
  }

  const ensureLoaded = async (force = false) => {
    if (loaded.value && !force) {
      return { enabled: enabled.value, configured: configured.value, scenes: scenes.value }
    }
    if (inflightPromise && !force) {
      return inflightPromise
    }
    loading.value = true
    inflightPromise = aiApi
      .getRuntimeConfig()
      .then((res) => {
        applyRuntimeConfig(res?.data || {})
        return { enabled: enabled.value, configured: configured.value, scenes: scenes.value }
      })
      .catch(() => {
        // Fail-Open 静默降级，不阻塞任何业务页面
        applyRuntimeConfig({ enabled: false, configured: false, scenes: {} })
        return { enabled: false, configured: false, scenes: {} }
      })
      .finally(() => {
        loading.value = false
        inflightPromise = null
      })
    return inflightPromise
  }

  const isSceneEnabled = (sceneCode) => {
    if (!enabled.value) return false
    if (!sceneCode) return true
    return Boolean(scenes.value?.[sceneCode]?.enabled)
  }

  const isSceneReady = (sceneCode) => {
    if (!enabled.value) return false
    if (!sceneCode) return configured.value
    return Boolean(scenes.value?.[sceneCode]?.ready)
  }

  const submitFeedback = async ({ logId, requestId, score, note = '' }) => {
    if (!logId && !requestId) return null
    return aiApi.submitFeedback({ logId, requestId, score, note })
  }

  const reset = () => {
    loaded.value = false
    loading.value = false
    enabled.value = false
    configured.value = false
    scenes.value = {}
    inflightPromise = null
  }

  watch(
    () => authStore.token,
    (nextToken, prevToken) => {
      if (nextToken !== prevToken) {
        reset()
      }
    }
  )

  return {
    loaded,
    loading,
    enabled,
    configured,
    scenes,
    ensureLoaded,
    applyRuntimeConfig,
    isSceneEnabled,
    isSceneReady,
    submitFeedback,
    reset
  }
})
