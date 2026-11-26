import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { projectApi } from '@/api/loadsim'
import {
  safeGetStorageItem,
  safeRemoveStorageItem,
  safeSetStorageItem
} from '@/utils/storageUtils'

export const useProjectStore = defineStore('project', () => {
  const projects = ref([])
  const projectTree = ref([])
  const currentProjectId = ref(Number(safeGetStorageItem('ry_loadsim_project_id', '')) || null)
  const initialized = ref(false)
  const sharedContext = ref(null)
  const loadingContext = ref(false)

  const leafProjects = computed(() => {
    return projects.value.filter((p) => p.nodeType !== 'GROUP')
  })

  const rootGroupNode = computed(() => {
    return (
      projects.value.find((p) => p.nodeType === 'GROUP' && !p.readOnlyNavGroup) ||
      projectTree.value.find((n) => n.nodeType === 'GROUP') ||
      projects.value.find((p) => p.nodeType === 'GROUP') ||
      projectTree.value[0] ||
      projects.value[0] ||
      null
    )
  })

  const currentProject = computed(() => {
    return (
      projects.value.find((p) => p.projectId === currentProjectId.value) ||
      leafProjects.value[0] ||
      projects.value[0] ||
      null
    )
  })

  const defaultProjectYear = computed(() => {
    return currentProject.value?.defaultYear || 2026
  })

  const fetchSharedContext = async (projectId = currentProjectId.value) => {
    if (!projectId) {
      sharedContext.value = null
      return null
    }
    const targetPid = Number(projectId)
    loadingContext.value = true
    try {
      const res = await projectApi.getSharedContext(targetPid, { silentError: true })
      if (Number(targetPid) === Number(currentProjectId.value)) {
        sharedContext.value = res.data || null
      }
      return res.data || null
    } catch (_) {
      return null
    } finally {
      loadingContext.value = false
    }
  }

  const setCurrentProjectId = (id) => {
    const nextId = id ? Number(id) : null
    if (nextId !== currentProjectId.value) {
      sharedContext.value = null
    }
    currentProjectId.value = nextId
    if (nextId) {
      safeSetStorageItem('ry_loadsim_project_id', String(nextId), { critical: true })
      fetchSharedContext(nextId)
    } else {
      safeRemoveStorageItem('ry_loadsim_project_id')
    }
  }

  const fetchProjects = async () => {
    try {
      const [listRes, treeRes] = await Promise.all([
        projectApi.list(),
        projectApi.tree().catch(() => ({ data: [] }))
      ])
      projects.value = listRes.data || []
      projectTree.value = treeRes.data || []
      if (projects.value.length > 0) {
        const current = projects.value.find((p) => p.projectId === currentProjectId.value)
        const selectable = leafProjects.value
        if (!current || (current.nodeType === 'GROUP' && selectable.length > 0)) {
          const fallback = selectable[0] || projects.value[0]
          currentProjectId.value = fallback.projectId
          safeSetStorageItem('ry_loadsim_project_id', String(currentProjectId.value), { critical: true })
        }
        await fetchSharedContext(currentProjectId.value)
      } else {
        currentProjectId.value = null
        sharedContext.value = null
        safeRemoveStorageItem('ry_loadsim_project_id')
      }
      return projects.value
    } finally {
      initialized.value = true
    }
  }

  const markInitializedWithoutProjects = () => {
    projects.value = []
    projectTree.value = []
    currentProjectId.value = null
    sharedContext.value = null
    initialized.value = true
  }

  const resetStore = () => {
    projects.value = []
    projectTree.value = []
    currentProjectId.value = null
    sharedContext.value = null
    initialized.value = false
    loadingContext.value = false
    safeRemoveStorageItem('ry_loadsim_project_id')
  }

  return {
    projects,
    projectTree,
    leafProjects,
    rootGroupNode,
    currentProjectId,
    currentProject,
    defaultProjectYear,
    initialized,
    sharedContext,
    loadingContext,
    fetchProjects,
    fetchSharedContext,
    setCurrentProjectId,
    markInitializedWithoutProjects,
    resetStore
  }
})
