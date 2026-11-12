import { defineStore } from 'pinia'
import { ref, computed } from 'vue'

const TOKEN_KEY = 'ry_loadsim_token'
const USER_KEY = 'ry_loadsim_user'
const MENUS_KEY = 'ry_loadsim_menus'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem(TOKEN_KEY) || '')
  const user = ref(JSON.parse(localStorage.getItem(USER_KEY) || 'null'))
  const roleKey = ref(user.value?.roleKey || '')
  const permissions = ref(user.value?.permissions || [])
  const menus = ref(JSON.parse(localStorage.getItem(MENUS_KEY) || '[]'))

  const isLoggedIn = computed(() => Boolean(token.value))

  const setAuth = (data) => {
    if (data.token) {
      token.value = data.token
      localStorage.setItem(TOKEN_KEY, data.token)
    }
    const userObj = {
      ...data.user,
      roleKey: data.roleKey,
      permissions: data.permissions || []
    }
    user.value = userObj
    roleKey.value = data.roleKey || ''
    permissions.value = data.permissions || []
    menus.value = data.menus || []
    localStorage.setItem(USER_KEY, JSON.stringify(userObj))
    localStorage.setItem(MENUS_KEY, JSON.stringify(menus.value))
  }

  const clearAuth = () => {
    token.value = ''
    user.value = null
    roleKey.value = ''
    permissions.value = []
    menus.value = []
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
    localStorage.removeItem(MENUS_KEY)
  }

  const hasPermi = (perm) => {
    if (!perm) return true
    if (permissions.value.includes('*:*:*')) return true
    return permissions.value.includes(perm)
  }

  return {
    token,
    user,
    roleKey,
    permissions,
    menus,
    isLoggedIn,
    setAuth,
    clearAuth,
    hasPermi
  }
})
