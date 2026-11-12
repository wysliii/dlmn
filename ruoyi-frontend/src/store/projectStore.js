import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { projectApi } from '@/api/loadsim'

export const useProjectStore = defineStore('project', () => {
  const projects = ref([])
  const currentProjectId = ref(Number(localStorage.getItem('ry_loadsim_project_id')) || null)

  const currentProject = computed(() => {
    return projects.value.find((p) => p.projectId === currentProjectId.value) || projects.value[0] || null
  })

  const fetchProjects = async () => {
    const res = await projectApi.list()
    projects.value = res.data || []
    if (projects.value.length > 0) {
      const exists = projects.value.some((p) => p.projectId === currentProjectId.value)
      if (!exists) {
        setCurrentProjectId(projects.value[0].projectId)
      }
    }
    return projects.value
  }

  const setCurrentProjectId = (id) => {
    currentProjectId.value = Number(id)
    localStorage.setItem('ry_loadsim_project_id', String(id))
  }

  return {
    projects,
    currentProjectId,
    currentProject,
    fetchProjects,
    setCurrentProjectId
  }
})
