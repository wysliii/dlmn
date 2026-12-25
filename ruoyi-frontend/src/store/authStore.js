import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import {
  safeGetStorageItem,
  safeReadJsonStorage,
  safeRemoveStorageItem,
  safeSetStorageItem
} from '@/utils/storageUtils'

const TOKEN_KEY = 'ry_loadsim_token'
const USER_KEY = 'ry_loadsim_user'
const MENUS_KEY = 'ry_loadsim_menus'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(safeGetStorageItem(TOKEN_KEY, '') || '')
  const user = ref(safeReadJsonStorage(USER_KEY, null))
  const roleKey = ref(user.value?.roleKey || '')
  const permissions = ref(user.value?.permissions || [])
  const menus = ref(safeReadJsonStorage(MENUS_KEY, []))
  const passwordRuleHint = ref(user.value?.passwordRuleHint || '至少 6 位')
  const mustChangePwd = ref(Boolean(user.value?.mustChangePwd))
  const lastSyncedAt = ref(0)

  const isLoggedIn = computed(() => Boolean(token.value))

  const setAuth = (data) => {
    if (data.token) {
      token.value = data.token
      safeSetStorageItem(TOKEN_KEY, data.token, { critical: true })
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
    safeSetStorageItem(USER_KEY, JSON.stringify(userObj), { critical: true })
    safeSetStorageItem(MENUS_KEY, JSON.stringify(menus.value), { critical: true })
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
    safeSetStorageItem(USER_KEY, JSON.stringify(merged), { critical: true })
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
    safeRemoveStorageItem(TOKEN_KEY)
    safeRemoveStorageItem(USER_KEY)
    safeRemoveStorageItem(MENUS_KEY)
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

  const collectMenuPaths = (tree, out = new Set()) => {
    if (!Array.isArray(tree)) return out
    for (const item of tree) {
      if (item?.path) out.add(item.path)
      if (Array.isArray(item?.children) && item.children.length > 0) {
        collectMenuPaths(item.children, out)
      }
    }
    return out
  }

  const hasMenuPath = (targetPath) => {
    if (!targetPath) return true
    if (permissions.value.includes('*:*:*') || hasRole('admin')) return true
    if (!Array.isArray(menus.value) || menus.value.length === 0) return true
    const allowedPaths = collectMenuPaths(menus.value)
    return allowedPaths.size === 0 || allowedPaths.has(targetPath)
  }

  const canNavigate = (targetPath, perm) => {
    if (perm && !hasPermi(perm)) return false
    if (targetPath && !hasMenuPath(targetPath)) return false
    return true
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
    hasRole,
    hasMenuPath,
    canNavigate
  }
})
