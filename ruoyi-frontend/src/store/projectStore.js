import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { projectApi } from '@/api/loadsim'

export const useProjectStore = defineStore('project', () => {
  const projects = ref([])
  const currentProjectId = ref(Number(localStorage.getItem('ry_loadsim_project_id')) || null)
  const initialized = ref(false)
  const sharedContext = ref(null)
  const loadingContext = ref(false)

  const currentProject = computed(() => {
    return projects.value.find((p) => p.projectId === currentProjectId.value) || projects.value[0] || null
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
      localStorage.setItem('ry_loadsim_project_id', String(nextId))
      fetchSharedContext(nextId)
    } else {
      localStorage.removeItem('ry_loadsim_project_id')
    }
  }

  const fetchProjects = async () => {
    try {
      const res = await projectApi.list()
      projects.value = res.data || []
      if (projects.value.length > 0) {
        const exists = projects.value.some((p) => p.projectId === currentProjectId.value)
        if (!exists) {
          currentProjectId.value = projects.value[0].projectId
          localStorage.setItem('ry_loadsim_project_id', String(currentProjectId.value))
        }
        await fetchSharedContext(currentProjectId.value)
      } else {
        currentProjectId.value = null
        sharedContext.value = null
        localStorage.removeItem('ry_loadsim_project_id')
      }
      return projects.value
    } finally {
      initialized.value = true
    }
  }

  const markInitializedWithoutProjects = () => {
    projects.value = []
    currentProjectId.value = null
    sharedContext.value = null
    initialized.value = true
  }

  const resetStore = () => {
    projects.value = []
    currentProjectId.value = null
    sharedContext.value = null
    initialized.value = false
    loadingContext.value = false
    localStorage.removeItem('ry_loadsim_project_id')
  }

  return {
    projects,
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
