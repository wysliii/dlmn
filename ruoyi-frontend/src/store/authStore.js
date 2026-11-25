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
  const passwordRuleHint = ref(user.value?.passwordRuleHint || '至少 6 位')
  const mustChangePwd = ref(Boolean(user.value?.mustChangePwd))
  const lastSyncedAt = ref(0)

  const isLoggedIn = computed(() => Boolean(token.value))

  const setAuth = (data) => {
    if (data.token) {
      token.value = data.token
      localStorage.setItem(TOKEN_KEY, data.token)
    }
    const mustFlag = typeof data.mustChangePwd === 'boolean'
      ? data.mustChangePwd
      : Boolean(data.user?.mustChangePwd === 1)
    const ruleHint = data.passwordRuleHint || user.value?.passwordRuleHint || '至少 6 位'
    const userObj = {
      ...data.user,
      roleKey: data.roleKey,
      permissions: data.permissions || [],
      mustChangePwd: mustFlag ? 1 : 0,
      passwordRuleHint: ruleHint
    }
    user.value = userObj
    roleKey.value = data.roleKey || ''
    permissions.value = data.permissions || []
    menus.value = Array.isArray(data.menus) ? data.menus : []
    mustChangePwd.value = mustFlag
    passwordRuleHint.value = ruleHint
    lastSyncedAt.value = Date.now()
    localStorage.setItem(USER_KEY, JSON.stringify(userObj))
    localStorage.setItem(MENUS_KEY, JSON.stringify(menus.value))
  }

  const updateUserProfileLocal = (updatedUser) => {
    if (!updatedUser) return
    const merged = {
      ...user.value,
      ...updatedUser,
      roleKey: roleKey.value || updatedUser.roleKey,
      permissions: permissions.value
    }
    user.value = merged
    localStorage.setItem(USER_KEY, JSON.stringify(merged))
  }

  const clearAuth = () => {
    token.value = ''
    user.value = null
    roleKey.value = ''
    permissions.value = []
    menus.value = []
    mustChangePwd.value = false
    passwordRuleHint.value = '至少 6 位'
    lastSyncedAt.value = 0
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
    localStorage.removeItem(MENUS_KEY)
  }

  const hasPermi = (perm) => {
    if (!perm) return true
    if (permissions.value.includes('*:*:*')) return true
    if (Array.isArray(perm)) {
      if (perm.length === 0) return true
      return perm.some((p) => permissions.value.includes(p))
    }
    return permissions.value.includes(perm)
  }

  const hasRole = (role) => {
    if (!role) return true
    const current = roleKey.value || user.value?.roleKey || ''
    if (!current) return false
    if (Array.isArray(role)) {
      if (role.length === 0) return true
      return role.includes(current)
    }
    return current === role
  }

  return {
    token,
    user,
    roleKey,
    permissions,
    menus,
    passwordRuleHint,
    mustChangePwd,
    lastSyncedAt,
    isLoggedIn,
    setAuth,
    updateUserProfileLocal,
    clearAuth,
    hasPermi,
    hasRole
  }
})
