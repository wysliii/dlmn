import axios from 'axios'
import { ElMessage } from 'element-plus'
import { getActivePinia } from 'pinia'
import router from '@/router'

const TOKEN_KEY = 'ry_loadsim_token'

let handling401 = false

function clearClientAuthState() {
  try {
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem('ry_loadsim_user')
    localStorage.removeItem('ry_loadsim_menus')
  } catch (_) {}
  try {
    const pinia = getActivePinia()
    const stores = pinia?._s
    if (stores) {
      stores.get('auth')?.clearAuth?.()
      stores.get('project')?.resetStore?.()
      stores.get('mapConfig')?.reset?.()
    }
  } catch (_) {}
}

function handleUnauthorized(msg) {
  clearClientAuthState()
  if (handling401) return
  handling401 = true
  ElMessage.error(msg || '未登录或登录已过期，请重新登录！')
  if (router.currentRoute.value.path !== '/login') {
    router.push('/login')
  }
  setTimeout(() => {
    handling401 = false
  }, 1500)
}

async function tryParseJsonBlob(data, contentType = '', allowAnySmallBlob = false) {
  if (!(data instanceof Blob)) return null
  const ct = String(contentType || data.type || '').toLowerCase()
  const looksJson = ct.includes('application/json') || ct.includes('text/json')
  if (!looksJson && (!allowAnySmallBlob || data.size > 262144)) {
    return null
  }
  try {
    const text = await data.text()
    const trimmed = text.trim()
    if (!trimmed.startsWith('{') && !trimmed.startsWith('[')) return null
    return JSON.parse(trimmed)
  } catch (_) {
    return null
  }
}

export const http = axios.create({
  baseURL: '/api',
  timeout: 60000
})

// 请求拦截器：自动注入 JWT Token
http.interceptors.request.use(
  (config) => {
    const token = localStorage.getItem(TOKEN_KEY)
    if (token) {
      config.headers['Authorization'] = `Bearer ${token}`
    }
    return config
  },
  (error) => Promise.reject(error)
)

// 响应拦截器：统一处理 401 未登录 / 403 无权限 / 业务异常 / Blob JSON 报错
http.interceptors.response.use(
  async (response) => {
    if (response.config.responseType === 'blob') {
      const ct = response.headers?.['content-type'] || response.data?.type || ''
      const parsed = await tryParseJsonBlob(response.data, ct, false)
      if (parsed && typeof parsed.code !== 'undefined' && parsed.code !== 200) {
        if (parsed.code === 401) {
          handleUnauthorized(parsed.msg || '登录已过期，请重新登录！')
        } else if (!response.config?.silentError) {
          ElMessage.error(parsed.msg || '文件下载或导出失败')
        }
        const err = new Error(parsed.msg || 'Error')
        err.code = parsed.code
        return Promise.reject(err)
      }
      return response
    }
    const res = response.data
    if (res && typeof res.code !== 'undefined' && res.code !== 200) {
      if (res.code === 401) {
        handleUnauthorized(res.msg || '登录已过期，请重新登录！')
      } else if (!response.config?.silentError) {
        ElMessage.error(res.msg || '请求处理失败')
      }
      const err = new Error(res.msg || 'Error')
      err.code = res.code
      return Promise.reject(err)
    }
    return res
  },
  async (error) => {
    const status = error.response?.status
    const silent = Boolean(error.config?.silentError)
    let errData = error.response?.data
    if (errData instanceof Blob) {
      const parsed = await tryParseJsonBlob(errData, error.response?.headers?.['content-type'], true)
      if (parsed) {
        errData = parsed
      }
    }
    if (status === 401 || errData?.code === 401) {
      handleUnauthorized(errData?.msg || '未登录或登录已过期，请重新登录！')
    } else if (!silent) {
      if (status === 403 || errData?.code === 403) {
        ElMessage.error(errData?.msg || '权限不足，无法执行该操作！')
      } else {
        ElMessage.error(errData?.msg || error.message || '网络请求异常')
      }
    }
    if (errData?.msg) {
      const err = new Error(errData.msg)
      err.code = errData.code || status
      return Promise.reject(err)
    }
    return Promise.reject(error)
  }
)

// 公开免登录页面专用 HTTP 实例（不附带系统 Authorization 头，不在 401 时跳 /login）
export const publicHttp = axios.create({
  baseURL: '/api',
  timeout: 60000
})

publicHttp.interceptors.response.use(
  async (response) => {
    if (response.config.responseType === 'blob') {
      const ct = response.headers?.['content-type'] || response.data?.type || ''
      const parsed = await tryParseJsonBlob(response.data, ct, false)
      if (parsed && typeof parsed.code !== 'undefined' && parsed.code !== 200) {
        const err = new Error(parsed.msg || '文件下载失败')
        err.code = parsed.code
        return Promise.reject(err)
      }
      return response
    }
    const res = response.data
    if (res && typeof res.code !== 'undefined' && res.code !== 200) {
      const err = new Error(res.msg || '请求处理失败')
      err.code = res.code
      return Promise.reject(err)
    }
    return res
  },
  async (error) => {
    let data = error.response?.data
    if (data instanceof Blob) {
      const parsed = await tryParseJsonBlob(data, error.response?.headers?.['content-type'], true)
      if (parsed) {
        data = parsed
      }
    }
    const err = new Error(data?.msg || error.message || '网络请求异常')
    err.code = data?.code || error.response?.status || 500
    return Promise.reject(err)
  }
)

export const authApi = {
  login: (data) => http.post('/auth/login', data),
  getInfo: () => http.get('/auth/getInfo'),
  updatePwd: (data) => http.put('/auth/updatePwd', data),
  updateProfile: (data) => http.put('/auth/profile', data),
  logout: () => http.post('/auth/logout')
}

export const userApi = {
  listRoles: () => http.get('/system/role/list'),
  saveRole: (data) => http.post('/system/role/save', data),
  deleteRole: (roleId) => http.delete(`/system/role/${roleId}`),
  getMenuTree: () => http.get('/system/menu/tree'),
  listMenus: () => http.get('/system/menu/list'),
  saveMenu: (data) => http.post('/system/menu/save', data),
  deleteMenu: (menuId) => http.delete(`/system/menu/${menuId}`),
  listUsers: () => http.get('/system/user/list'),
  queryUsersPage: (params) => http.get('/system/user/page', { params }),
  getUserDetail: (userId) => http.get(`/system/user/${userId}`),
  createUser: (data) => http.post('/system/user/create', data),
  updateUser: (data) => http.put('/system/user/update', data),
  updateStatus: (userId, status) => http.put(`/system/user/${userId}/status`, { status }),
  resetPwd: (data) => http.put('/system/user/resetPwd', data),
  lockUser: (userId, data) => http.post(`/system/user/${userId}/lock`, data),
  unlockUser: (userId) => http.post(`/system/user/${userId}/unlock`),
  forceLogout: (userId) => http.post(`/system/user/${userId}/force-logout`),
  batchAction: (data) => http.post('/system/user/batch', data),
  deleteUser: (userId) => http.delete(`/system/user/${userId}`),
  getSecurityPolicy: () => http.get('/system/security-policy'),
  saveSecurityPolicy: (data) => http.put('/system/security-policy', data)
}

export const auditLogApi = {
  listLoginLogs: (params) => http.get('/system/loginlog/list', { params }),
  exportLoginLogs: async (params) => {
    const res = await http.get('/system/loginlog/export', {
      params,
      responseType: 'blob'
    })
    triggerBlobDownload(res, '系统登录审计日志.xlsx')
  },
  deleteLoginLogs: (infoIds) => http.delete(`/system/loginlog/${infoIds}`),
  cleanLoginLogs: () => http.delete('/system/loginlog/clean'),
  unlockUser: (userName) => http.post('/system/loginlog/unlock', { userName }),

  listOperLogs: (params) => http.get('/system/operlog/list', { params }),
  getOperLogDetail: (operId, params = {}) => http.get(`/system/operlog/${operId}`, { params }),
  exportOperLogs: async (params) => {
    const res = await http.get('/system/operlog/export', {
      params,
      responseType: 'blob'
    })
    triggerBlobDownload(res, '系统操作审计日志.xlsx')
  },
  deleteOperLogs: (operIds) => http.delete(`/system/operlog/${operIds}`),
  cleanOperLogs: () => http.delete('/system/operlog/clean')
}

export const projectApi = {
  list: () => http.get('/loadsim/project/list'),
  tree: () => http.get('/loadsim/project/tree'),
  get: (projectId) => http.get(`/loadsim/project/${projectId}`),
  getSharedContext: (projectId, config = {}) =>
    http.get('/loadsim/project/shared-context', { params: { projectId }, ...config }),
  create: (data) => http.post('/loadsim/project/create', data),
  update: (data) => http.put('/loadsim/project/update', data),
  move: (data) => http.put('/loadsim/project/move', data),
  batchMove: (data) => http.put('/loadsim/project/batch-move', data),
  delete: (projectId) => http.delete(`/loadsim/project/${projectId}`),
  getGroupConfig: (groupId) => http.get(`/loadsim/project/${groupId}/group-config`),
  saveGroupConfig: (groupId, data) => http.post(`/loadsim/project/${groupId}/group-config`, data),
  treeSummary: (params) => http.get('/loadsim/project/tree-summary', { params }),
  executeTreeSummary: (data) => http.post('/loadsim/project/tree-summary/execute', data),
  exportTreeSummary: async (data = {}, fallbackName = '项目树级汇总总表.xlsx') => {
    const res = await http.post('/loadsim/project/tree-summary/export', data, {
      responseType: 'blob'
    })
    triggerBlobDownload(res, fallbackName)
  }
}

export const rawApi = {
  listBatches: (projectId) => http.get('/loadsim/raw/batches', { params: { projectId } }),
  listRawData: (params) => http.get('/loadsim/raw/list', { params }),
  importFiles: (formData) =>
    http.post('/loadsim/raw/import', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    }),
  importText: (data) => http.post('/loadsim/raw/import-text', data),
  deleteBatch: (batchId) => http.delete(`/loadsim/raw/batch/${batchId}`)
}

export const manualDayApi = {
  save: (data) => http.post('/loadsim/manualDay', data),
  list: (projectId) => http.get('/loadsim/manualDay/list', { params: { projectId } }),
  delete: (id, projectId) => http.delete(`/loadsim/manualDay/${id}`, { params: { projectId } })
}

export const aggApi = {
  execute: (projectId) => http.post(`/loadsim/aggregation/execute?projectId=${projectId}`),
  getOverview: (projectId, dataDate) =>
    http.get('/loadsim/aggregation/overview', { params: { projectId, dataDate } })
}

export const triggerBlobDownload = (response, fallbackName) => {
  const disposition = response.headers['content-disposition'] || ''
  let filename = fallbackName
  const match = disposition.match(/filename\*=UTF-8''(.+)/i)
  if (match && match[1]) {
    filename = decodeURIComponent(match[1])
  }
  const url = window.URL.createObjectURL(new Blob([response.data]))
  const link = document.createElement('a')
  link.href = url
  link.setAttribute('download', filename)
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  window.URL.revokeObjectURL(url)
}

export const simApi = {
  generate8760: (data) => http.post('/loadsim/simulate/generate8760', data),
  validateSimulation: (data, config = {}) => http.post('/loadsim/simulate/validate', data, config),
  getCalibrationConfig: (projectId, config = {}) => {
    const { simYear, ...axiosConfig } = config || {}
    return http.get('/loadsim/simulate/calibration-config', {
      ...axiosConfig,
      params: {
        projectId,
        ...(simYear ? { simYear } : {}),
        ...(axiosConfig.params || {})
      }
    })
  },
  saveCalibrationConfig: (data) => http.post('/loadsim/simulate/calibration-config', data),
  simulateDay: (projectIdOrPayload, date, extra = {}) => {
    const payload =
      typeof projectIdOrPayload === 'object' && projectIdOrPayload !== null
        ? projectIdOrPayload
        : { projectId: projectIdOrPayload, date, ...extra }
    return http.post('/loadsim/simulate/day', payload, {
      params: { projectId: payload.projectId, date: payload.date }
    })
  },
  simulateMonth: (projectIdOrPayload, month, extra = {}) => {
    const payload =
      typeof projectIdOrPayload === 'object' && projectIdOrPayload !== null
        ? projectIdOrPayload
        : { projectId: projectIdOrPayload, month, ...extra }
    return http.post('/loadsim/simulate/month', payload, {
      params: { projectId: payload.projectId, month: payload.month }
    })
  },
  listTasks: (projectId) => http.get('/loadsim/simulate/tasks', { params: { projectId } }),
  queryPage: (params) => http.get('/loadsim/simulate/page', { params }),
  getAnalytics: (params) => http.get('/loadsim/simulate/analytics', { params }),
  downloadExportCsv: async (projectId, taskId, includeMeta = false) => {
    const res = await http.get('/loadsim/simulate/export/csv', {
      params: { projectId, taskId, includeMeta },
      responseType: 'blob'
    })
    triggerBlobDownload(res, '8760小时负荷表.csv')
  },
  downloadExportExcel: async (projectId, taskId, includeMeta = false) => {
    const res = await http.get('/loadsim/simulate/export/excel', {
      params: { projectId, taskId, includeMeta },
      responseType: 'blob'
    })
    triggerBlobDownload(res, '8760小时负荷表.xlsx')
  }
}

export const calendarApi = {
  list: (year, month, projectId = null) =>
    http.get('/loadsim/calendar/list', {
      params: {
        year,
        ...(month ? { month } : {}),
        ...(projectId ? { projectId } : {})
      }
    }),
  summary: (year, projectId = null) =>
    http.get('/loadsim/calendar/summary', {
      params: { year, ...(projectId ? { projectId } : {}) }
    }),
  update: (data) => http.post('/loadsim/calendar/update', data),
  markVacationRange: (data) => http.post('/loadsim/calendar/vacation-range', data),
  saveVacationRanges: (data) => http.post('/loadsim/calendar/vacation-ranges', data),
  clearDateRange: (data) => http.post('/loadsim/calendar/clear-range', data),
  syncOnlineHolidays: (year, fallbackToBuiltin = false) =>
    http.post('/loadsim/calendar/sync-holidays', null, {
      params: { year, fallbackToBuiltin }
    }),
  reset: (year, projectId = null) =>
    http.post('/loadsim/calendar/reset', null, {
      params: { year, ...(projectId ? { projectId } : {}) }
    })
}

export const qualityApi = {
  overview: (projectId) => http.get('/loadsim/quality/overview', { params: { projectId } }),
  scan: (projectId, autoExcludeHighSeverity = true) =>
    http.post(`/loadsim/quality/scan?projectId=${projectId}&autoExcludeHighSeverity=${autoExcludeHighSeverity}`),
  handle: (data) => http.post('/loadsim/quality/handle', data),
  handleDate: (data) => http.post('/loadsim/quality/handle-date', data),
  dayCurve: (projectId, dataDate) =>
    http.get('/loadsim/quality/day-curve', { params: { projectId, dataDate } })
}

export const pvStorageApi = {
  simulate8760: (data) => http.post('/pv-storage/simulate-8760', data),
  extrapolate365: (data) => http.post('/pv-storage/extrapolate-365', data),
  importSeries: (formData) =>
    http.post('/pv-storage/import-series', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    }),
  importSeriesText: (payloadOrText) => {
    const body =
      typeof payloadOrText === 'object' && payloadOrText !== null
        ? payloadOrText
        : { textContent: payloadOrText }
    return http.post('/pv-storage/import-series-text', body)
  },
  exportExcel: async (data) => {
    const res = await http.post('/pv-storage/export-excel', data, {
      responseType: 'blob'
    })
    triggerBlobDownload(res, `光储荷8760仿真与收益外推_${data?.simYear || 2026}.xlsx`)
  },
  getDataSources: (projectId) => http.get('/pv-storage/data-sources', { params: { projectId } }),
  getDefaultConfig: () => http.get('/pv-storage/default-config'),
  getSaved: (projectId, config = {}) =>
    http.get('/pv-storage/saved', { params: { projectId }, ...config }),
  save: (data, config = {}) => http.post('/pv-storage/save', data, config)
}

export const rooftopPvApi = {
  evaluate: (data, config = {}) => http.post('/pv/rooftop-capacity/evaluate', data, config),
  getDefaults: () => http.get('/pv/rooftop-capacity/defaults'),
  loadPreview: (params, config = {}) =>
    http.get('/pv/rooftop-capacity/load-preview', { params, ...config }),
  getSaved: (projectId, config = {}) =>
    http.get('/pv/rooftop-capacity/saved', { params: { projectId }, ...config }),
  save: (data, config = {}) => http.post('/pv/rooftop-capacity/save', data, config)
}

export const scadaApi = {
  getSaved: (projectId, config = {}) =>
    http.get('/loadsim/scada/saved', { params: { projectId }, ...config }),
  save: (data, config = {}) => http.post('/loadsim/scada/save', data, config)
}

export const datasetApi = {
  list: (params) => http.get('/loadsim/dataset/list', { params }),
  getDetail: (datasetId) => http.get(`/loadsim/dataset/${datasetId}`),
  getActive: (projectId, category) =>
    http.get('/loadsim/dataset/active', { params: { projectId, category } }),
  upload: (formData) =>
    http.post('/loadsim/dataset/upload', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    }),
  saveText: (data) => http.post('/loadsim/dataset/save-text', data),
  setDefault: (datasetId, projectId) =>
    http.put(`/loadsim/dataset/set-default/${datasetId}`, null, { params: { projectId } }),
  syncToRawBatch: (datasetId, targetDate) =>
    http.post(`/loadsim/dataset/sync-to-raw-batch/${datasetId}`, null, {
      params: targetDate ? { targetDate } : {}
    }),
  delete: (datasetId) => http.delete(`/loadsim/dataset/${datasetId}`),
  getSavedHeatPumpStrategy: (projectId) =>
    http.get('/loadsim/dataset/heatpump-strategy/saved', { params: { projectId } }),
  calculateHeatPumpStrategy: (data) =>
    http.post('/loadsim/dataset/heatpump-strategy/calculate', data),
  saveHeatPumpStrategy: (data) =>
    http.post('/loadsim/dataset/heatpump-strategy/save', data)
}

export const pvEstimateApi = {
  estimate: (data, config = {}) => http.post('/pv/estimate', data, config),
  getSaved: (projectId, config = {}) =>
    http.get('/pv/estimate/saved', { params: { projectId }, ...config }),
  save: (data, config = {}) => http.post('/pv/estimate/save', data, config),
  syncBaseline: (data, config = {}) => http.post('/pv/estimate/sync-baseline', data, config),
  nearestWeatherGrid: (lat, lon, config = {}) =>
    http.get('/pv/weather-grids/nearest', { params: { lat, lon }, ...config }),
  listWeatherGrids: (config = {}) => http.get('/pv/weather-grids', config)
}

export const homeApi = {
  getOverview: (config = {}) => http.get('/loadsim/home/overview', { silentError: true, ...config })
}

export const mapConfigApi = {
  getRuntimeConfig: (config = {}) => http.get('/ops/map/runtime-config', config),
  getAdminConfig: (config = {}) => http.get('/ops/map/config', config),
  saveConfig: (data, config = {}) => http.put('/ops/map/config', data, config),
  clearConfig: (config = {}) => http.delete('/ops/map/config', config),
  getTiandituConfig: (config = {}) => http.get('/ops/map/tianditu', config),
  saveTiandituConfig: (data, config = {}) => http.put('/ops/map/tianditu', data, config),
  clearTiandituConfig: (config = {}) => http.delete('/ops/map/tianditu', config),
  testTiandituConnectivity: (data = {}, config = {}) => http.post('/ops/map/tianditu/test', data, config),
  getTiandituCacheStats: (config = {}) => http.get('/ops/map/tianditu/cache-stats', { silentError: true, ...config }),
  clearTiandituCache: (config = {}) => http.delete('/ops/map/tianditu/cache', config),
  getGisHomeConfig: (config = {}) => http.get('/ops/map/gis-home', config),
  saveGisHomeConfig: (data, config = {}) => http.put('/ops/map/gis-home', data, config),
  resetGisHomeConfig: (config = {}) => http.delete('/ops/map/gis-home', config)
}

export const licenseApi = {
  getStatus: () => http.get('/license/status', { silentError: true }),
  getDetail: () => http.get('/license/status'),
  uploadLicense: (formData) =>
    http.post('/license/upload', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    }),
  renewByText: (content) => http.post('/license/renew-text', { content })
}

export const surveyApi = {
  getTemplates: (config = {}) => http.get('/loadsim/survey/templates', config),
  getDetail: (projectId, config = {}) =>
    http.get('/loadsim/survey/detail', { params: { projectId }, ...config }),
  save: (data, config = {}) => http.post('/loadsim/survey/save', data, config),
  switchTemplate: (projectId, templateType) =>
    http.post('/loadsim/survey/switch-template', { projectId, templateType }),
  syncProject: (data) => http.post('/loadsim/survey/sync-project', data),
  getOverview: (rootProjectId) =>
    http.get('/loadsim/survey/overview', { params: rootProjectId ? { rootProjectId } : {} }),
  importFile: (projectId, file, templateType) => {
    const fd = new FormData()
    fd.append('projectId', String(projectId))
    fd.append('file', file)
    if (templateType) fd.append('templateType', templateType)
    return http.post('/loadsim/survey/import', fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
  },
  exportExcel: async (projectId, { blank = false, templateType = '', fileName = '项目调研收资表.xlsx' } = {}) => {
    const res = await http.get('/loadsim/survey/export/excel', {
      params: { projectId, blank, ...(templateType ? { templateType } : {}) },
      responseType: 'blob'
    })
    triggerBlobDownload(res, fileName)
  },
  exportCsv: async (projectId, { blank = false, templateType = '', fileName = '项目调研收资表.csv' } = {}) => {
    const res = await http.get('/loadsim/survey/export/csv', {
      params: { projectId, blank, ...(templateType ? { templateType } : {}) },
      responseType: 'blob'
    })
    triggerBlobDownload(res, fileName)
  },
  exportRollup: async (rootProjectId) => {
    const res = await http.get('/loadsim/survey/export/rollup', {
      params: rootProjectId ? { rootProjectId } : {},
      responseType: 'blob'
    })
    triggerBlobDownload(res, '能源费用托管调研收资进度汇总总表.xlsx')
  },
  uploadFile: (projectId, sectionCode, itemLabel, file) => {
    const fd = new FormData()
    fd.append('projectId', String(projectId))
    fd.append('sectionCode', sectionCode || 'OTHER')
    fd.append('itemLabel', itemLabel || '')
    fd.append('file', file)
    return http.post('/loadsim/survey/files/upload', fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
  },
  fetchFileBlob: (fileId, download = false) =>
    http.get(`/loadsim/survey/files/${fileId}/content`, {
      params: { download },
      responseType: 'blob'
    }),
  deleteFile: (fileId) => http.delete(`/loadsim/survey/files/${fileId}`),
  getShareConfig: (projectId) =>
    http.get('/loadsim/survey/share', { params: { projectId } }),
  saveShareConfig: (data) =>
    http.post('/loadsim/survey/share/save', data),
  resetShareToken: (projectId) =>
    http.post('/loadsim/survey/share/reset-token', { projectId }),
  aiExtract: (formData) =>
    http.post('/loadsim/survey/ai/extract', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 240000
    }),
  aiApply: (data) =>
    http.post('/loadsim/survey/ai/apply', data, { timeout: 60000 }),
  aiValidate: (data) =>
    http.post('/loadsim/survey/ai/validate', data, { timeout: 120000 })
}

export const publicSurveyShareApi = {
  getDetail: (shareToken) =>
    publicHttp.get(`/public/survey-share/${encodeURIComponent(shareToken)}`),
  save: (shareToken, data) =>
    publicHttp.post(`/public/survey-share/${encodeURIComponent(shareToken)}/save`, data),
  uploadFile: (shareToken, sectionCode, itemLabel, file, fillerName = '') => {
    const fd = new FormData()
    fd.append('sectionCode', sectionCode || 'OTHER')
    fd.append('itemLabel', itemLabel || '')
    if (fillerName) fd.append('fillerName', fillerName)
    fd.append('file', file)
    return publicHttp.post(`/public/survey-share/${encodeURIComponent(shareToken)}/files/upload`, fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
  },
  fetchFileBlob: (shareToken, fileId, download = false) =>
    publicHttp.get(`/public/survey-share/${encodeURIComponent(shareToken)}/files/${fileId}/content`, {
      params: { download },
      responseType: 'blob'
    }),
  deleteFile: (shareToken, fileId) =>
    publicHttp.delete(`/public/survey-share/${encodeURIComponent(shareToken)}/files/${fileId}`)
}

export const heatLoadApi = {
  getParams: () => http.get('/loadsim/heat-load/params'),
  getDetail: (projectId) =>
    http.get('/loadsim/heat-load/detail', { params: projectId ? { projectId } : {} }),
  getPrefillDiff: (projectId, scenarioKey = 'BASELINE') =>
    http.get('/loadsim/heat-load/prefill-diff', { params: { projectId, scenarioKey } }),
  calculate: (config) => http.post('/loadsim/heat-load/calculate', config),
  save: (projectId, config) => http.post('/loadsim/heat-load/save', { projectId, config }),
  ackUpstreamChange: (projectId) => http.post('/loadsim/heat-load/prefill-ack', { projectId }),
  importExcel: (file) => {
    const fd = new FormData()
    fd.append('file', file)
    return http.post('/loadsim/heat-load/import/excel', fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
  },
  exportPdf: (payload) =>
    http.post('/loadsim/heat-load/export/pdf', payload, { responseType: 'blob' }),
  exportExcel: (projectId, scenarioKey = '') =>
    http.get('/loadsim/heat-load/export/excel', {
      params: scenarioKey ? { projectId, scenarioKey } : { projectId },
      responseType: 'blob'
    }),
  exportCsv: (projectId, scenarioKey = '') =>
    http.get('/loadsim/heat-load/export/csv', {
      params: scenarioKey ? { projectId, scenarioKey } : { projectId },
      responseType: 'blob'
    })
}

export const weatherParamApi = {
  listActive: () => http.get('/ops/weather-param/active'),
  list: (params = {}) => http.get('/ops/weather-param/list', { params }),
  getDetail: (id) => http.get(`/ops/weather-param/${id}`),
  create: (data) => http.post('/ops/weather-param', data),
  update: (id, data) => http.put(`/ops/weather-param/${id}`, data),
  remove: (id) => http.delete(`/ops/weather-param/${id}`),
  resetDefaults: () => http.post('/ops/weather-param/reset-defaults')
}
