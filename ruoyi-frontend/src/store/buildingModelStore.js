import { defineStore } from 'pinia'
import { ref } from 'vue'
import {
  DEFAULT_BUILDING_REGISTRY,
  DEFAULT_VIEWER_CONFIG,
  buildMapModelSpecs as buildMapModelSpecsPure,
  mergeZoneRetrofitPlans,
  mergeZoneStatuses,
  normalizeBuildingRegistry,
  normalizeViewerConfig,
  normalizeZoneRetrofitPlan,
  resolveProjectBinding
} from '@/gis/building/buildingModelConfig'
import { safeReadJsonStorage, safeSetStorageItem } from '@/utils/storageUtils'

export const useBuildingModelStore = defineStore('buildingModel', () => {
  const loaded = ref(false)
  const loading = ref(false)
  const registry = ref(normalizeBuildingRegistry(DEFAULT_BUILDING_REGISTRY))
  const viewerConfigs = ref({
    gropius_house: normalizeViewerConfig(DEFAULT_VIEWER_CONFIG)
  })
  const zoneStatusByBinding = ref({})
  const zonePlansByBinding = ref({})

  let loadPromise = null
  const viewerLoadPromises = new Map()

  const getPlansStorageKey = (reg) => {
    const baseKey = reg?.defaults?.localStorageKey || 'ry_loadsim_building_zone_status_v1'
    return `${baseKey}_plans`
  }

  const persistZoneStatuses = () => {
    const reg = registry.value
    if (reg?.defaults?.zoneStatusPersistence !== 'local') return
    const key = reg.defaults.localStorageKey || 'ry_loadsim_building_zone_status_v1'
    safeSetStorageItem(key, JSON.stringify(zoneStatusByBinding.value || {}), { critical: false })
  }

  const persistZonePlans = () => {
    const reg = registry.value
    if (reg?.defaults?.zoneStatusPersistence !== 'local') return
    safeSetStorageItem(getPlansStorageKey(reg), JSON.stringify(zonePlansByBinding.value || {}), { critical: false })
  }

  const restorePersistedZoneStatuses = (reg) => {
    if (reg?.defaults?.zoneStatusPersistence !== 'local') {
      zoneStatusByBinding.value = {}
      zonePlansByBinding.value = {}
      return
    }
    const key = reg.defaults.localStorageKey || 'ry_loadsim_building_zone_status_v1'
    const stored = safeReadJsonStorage(key, {})
    if (stored && typeof stored === 'object' && !Array.isArray(stored)) {
      zoneStatusByBinding.value = stored
    }
    const storedPlans = safeReadJsonStorage(getPlansStorageKey(reg), {})
    if (storedPlans && typeof storedPlans === 'object' && !Array.isArray(storedPlans)) {
      zonePlansByBinding.value = storedPlans
    }
  }

  const ensureViewerConfig = async (modelId, force = false) => {
    const id = String(modelId || '').trim()
    if (!id) return normalizeViewerConfig(DEFAULT_VIEWER_CONFIG)

    const modelEntry = registry.value?.models?.[id]
    if (!force && viewerConfigs.value[id] && !modelEntry?.viewerConfigUrl) {
      return viewerConfigs.value[id]
    }
    if (!force && viewerLoadPromises.has(id)) {
      return viewerLoadPromises.get(id)
    }
    if (!force && loaded.value && viewerConfigs.value[id] && viewerLoadPromises.get(`${id}:fetched`)) {
      return viewerConfigs.value[id]
    }

    const url = modelEntry?.viewerConfigUrl
    if (!url) {
      const fallback = viewerConfigs.value[id] || normalizeViewerConfig(DEFAULT_VIEWER_CONFIG)
      viewerConfigs.value = { ...viewerConfigs.value, [id]: fallback }
      return fallback
    }

    const p = fetch(url, { cache: 'no-cache' })
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`)
        return res.json()
      })
      .then((json) => {
        const normalized = normalizeViewerConfig(json)
        viewerConfigs.value = { ...viewerConfigs.value, [id]: normalized }
        viewerLoadPromises.set(`${id}:fetched`, true)
        return normalized
      })
      .catch((err) => {
        console.warn(`[buildingModelStore] 读取建筑配置失败 (${url})，已回退默认配置:`, err)
        const fallback = viewerConfigs.value[id] || normalizeViewerConfig(DEFAULT_VIEWER_CONFIG)
        viewerConfigs.value = { ...viewerConfigs.value, [id]: fallback }
        return fallback
      })
      .finally(() => {
        viewerLoadPromises.delete(id)
      })

    viewerLoadPromises.set(id, p)
    return p
  }

  const ensureLoaded = async (force = false) => {
    if (!force && loaded.value) return registry.value
    if (!force && loadPromise) return loadPromise

    loading.value = true
    loadPromise = fetch('/building-models/registry.json', { cache: 'no-cache' })
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`)
        return res.json()
      })
      .then(async (json) => {
        const normalized = normalizeBuildingRegistry(json)
        registry.value = normalized
        restorePersistedZoneStatuses(normalized)

        const enabledModelIds = Array.from(
          new Set(
            normalized.bindings
              .filter((b) => b.enabled !== false)
              .map((b) => b.modelId)
              .filter(Boolean)
          )
        )
        await Promise.all(enabledModelIds.map((mid) => ensureViewerConfig(mid, force)))
        loaded.value = true
        return normalized
      })
      .catch((err) => {
        console.warn('[buildingModelStore] 读取 /building-models/registry.json 失败，已使用内置默认配置:', err)
        const fallback = normalizeBuildingRegistry(DEFAULT_BUILDING_REGISTRY)
        registry.value = fallback
        restorePersistedZoneStatuses(fallback)
        loaded.value = true
        return fallback
      })
      .finally(() => {
        loading.value = false
        loadPromise = null
      })

    return loadPromise
  }

  const resolveBindingForProject = (project) => {
    return resolveProjectBinding(project, registry.value)
  }

  const getViewerConfig = (modelId) => {
    return viewerConfigs.value?.[modelId] || normalizeViewerConfig(DEFAULT_VIEWER_CONFIG)
  }

  const getZoneStatuses = (bindingId, modelId) => {
    const cfg = getViewerConfig(modelId)
    const overrides = zoneStatusByBinding.value?.[bindingId]
    return mergeZoneStatuses(cfg, overrides)
  }

  const setZoneStatus = (bindingId, zoneId, statusKey) => {
    if (!bindingId || !zoneId || !statusKey) return
    const prevBinding = zoneStatusByBinding.value?.[bindingId] || {}
    zoneStatusByBinding.value = {
      ...zoneStatusByBinding.value,
      [bindingId]: {
        ...prevBinding,
        [zoneId]: statusKey
      }
    }
    persistZoneStatuses()
  }

  const resetZoneStatuses = (bindingId) => {
    if (!bindingId) return
    const next = { ...(zoneStatusByBinding.value || {}) }
    delete next[bindingId]
    zoneStatusByBinding.value = next
    persistZoneStatuses()
  }

  const getZonePlans = (bindingId, modelId) => {
    const cfg = getViewerConfig(modelId)
    const overrides = zonePlansByBinding.value?.[bindingId]
    return mergeZoneRetrofitPlans(cfg, overrides)
  }

  const setZonePlan = (bindingId, zoneId, plan) => {
    if (!bindingId || !zoneId) return
    const normalized = normalizeZoneRetrofitPlan(plan)
    if (!normalized.updatedAt) {
      normalized.updatedAt = new Date().toISOString().slice(0, 10)
    }
    const prevBinding = zonePlansByBinding.value?.[bindingId] || {}
    zonePlansByBinding.value = {
      ...zonePlansByBinding.value,
      [bindingId]: {
        ...prevBinding,
        [zoneId]: normalized
      }
    }
    persistZonePlans()
  }

  const clearZonePlan = (bindingId, zoneId) => {
    if (!bindingId || !zoneId) return
    const prevBinding = zonePlansByBinding.value?.[bindingId] || {}
    zonePlansByBinding.value = {
      ...zonePlansByBinding.value,
      [bindingId]: {
        ...prevBinding,
        [zoneId]: normalizeZoneRetrofitPlan({})
      }
    }
    persistZonePlans()
  }

  const resetZonePlans = (bindingId) => {
    if (!bindingId) return
    const next = { ...(zonePlansByBinding.value || {}) }
    delete next[bindingId]
    zonePlansByBinding.value = next
    persistZonePlans()
  }

  const buildMapModelSpecs = (projects) => {
    return buildMapModelSpecsPure(
      projects,
      registry.value,
      viewerConfigs.value,
      zoneStatusByBinding.value
    )
  }

  return {
    loaded,
    loading,
    registry,
    viewerConfigs,
    zoneStatusByBinding,
    zonePlansByBinding,
    ensureLoaded,
    ensureViewerConfig,
    resolveBindingForProject,
    getViewerConfig,
    getZoneStatuses,
    setZoneStatus,
    resetZoneStatuses,
    getZonePlans,
    setZonePlan,
    clearZonePlan,
    resetZonePlans,
    buildMapModelSpecs
  }
})
