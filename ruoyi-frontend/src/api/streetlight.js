import { http, publicHttp, triggerBlobDownload } from './loadsim'

export const streetlightApi = {
  getOverview: (params) => http.get('/loadsim/streetlight/overview', { params }),
  getDashboard: (projectId) => http.get('/loadsim/streetlight/dashboard', { params: { projectId } }),
  syncBatch: (data) => http.post('/loadsim/streetlight/sync-batch', data),
  saveCabinet: (data) => http.post('/loadsim/streetlight/cabinet/save', data),
  saveRoad: (data) => http.post('/loadsim/streetlight/road/save', data),
  savePole: (data) => http.post('/loadsim/streetlight/pole/save', data),
  batchUpdatePoles: (data) => http.post('/loadsim/streetlight/pole/batch-update', data),
  updateCoords: (data) => http.put('/loadsim/streetlight/coords', data),
  batchAudit: (data) => http.post('/loadsim/streetlight/audit', data),
  deleteRecord: (targetType, id, projectId) =>
    http.delete(`/loadsim/streetlight/${encodeURIComponent(targetType)}/${id}`, { params: { projectId } }),

  listFiles: (projectId, targetType, targetUuid) =>
    http.get('/loadsim/streetlight/files', { params: { projectId, targetType, targetUuid } }),
  uploadPhoto: (projectId, { fileUuid, targetType, targetUuid, photoTag, file }) => {
    const fd = new FormData()
    fd.append('projectId', String(projectId))
    if (fileUuid) fd.append('fileUuid', fileUuid)
    fd.append('targetType', targetType)
    fd.append('targetUuid', targetUuid)
    fd.append('photoTag', photoTag || 'general')
    fd.append('file', file, file.name || `${fileUuid || 'photo'}.jpg`)
    return http.post('/loadsim/streetlight/files/upload', fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
  },
  fetchPhotoBlob: (fileId, download = false) =>
    http.get(`/loadsim/streetlight/files/${fileId}/content`, {
      params: { download },
      responseType: 'blob'
    }),
  deletePhoto: (fileId) => http.delete(`/loadsim/streetlight/files/${fileId}`),

  listShares: (projectId) => http.get('/loadsim/streetlight/shares', { params: { projectId } }),
  saveShare: (data) => http.post('/loadsim/streetlight/shares/save', data),
  resetShareToken: (projectId, shareId) =>
    http.post('/loadsim/streetlight/shares/reset-token', { projectId, shareId }),
  deleteShare: (projectId, shareId) =>
    http.delete(`/loadsim/streetlight/shares/${shareId}`, { params: { projectId } }),

  exportExcel: async (projectId) => {
    const res = await http.get('/loadsim/streetlight/export/excel', {
      params: { projectId },
      responseType: 'blob',
      timeout: 120000
    })
    triggerBlobDownload(res, '路灯普查摸底台账与功率测算.xlsx')
  },
  exportGeoJson: async (projectId) => {
    const res = await http.get('/loadsim/streetlight/export/geojson', {
      params: { projectId },
      responseType: 'blob'
    })
    triggerBlobDownload(res, '路灯普查GIS点位_WGS84.geojson')
  },
  exportKml: async (projectId) => {
    const res = await http.get('/loadsim/streetlight/export/kml', {
      params: { projectId },
      responseType: 'blob'
    })
    triggerBlobDownload(res, '路灯普查GIS点位_WGS84.kml')
  },
  exportInstantPhotos: async (projectId, district = '', roadName = '') => {
    const res = await http.get('/loadsim/streetlight/export/photos-instant', {
      params: { projectId, district, roadName },
      responseType: 'blob',
      timeout: 180000
    })
    triggerBlobDownload(res, '路灯普查现场照片包.zip')
  },
  createAsyncPhotoZip: (data) => http.post('/loadsim/streetlight/export/photos-async', data),
  listExportTasks: (projectId) => http.get('/loadsim/streetlight/export/tasks', { params: { projectId } }),
  getExportTask: (taskId) => http.get(`/loadsim/streetlight/export/tasks/${taskId}`),
  downloadExportTask: async (taskId) => {
    const res = await http.get(`/loadsim/streetlight/export/tasks/${taskId}/download`, {
      responseType: 'blob',
      timeout: 300000
    })
    triggerBlobDownload(res, `路灯普查全量现场照片包_#${taskId}.zip`)
  }
}

export const publicStreetlightShareApi = {
  getBootstrap: (shareToken) =>
    publicHttp.get(`/public/streetlight-share/${encodeURIComponent(shareToken)}/bootstrap`),
  syncBatch: (shareToken, data) =>
    publicHttp.post(`/public/streetlight-share/${encodeURIComponent(shareToken)}/sync`, data, {
      timeout: 120000
    }),
  deleteRecord: (shareToken, targetType, clientUuid, surveyorName, deviceId) =>
    publicHttp.delete(
      `/public/streetlight-share/${encodeURIComponent(shareToken)}/records/${encodeURIComponent(targetType)}/${encodeURIComponent(clientUuid)}`,
      { params: { surveyorName, deviceId } }
    ),
  listFiles: (shareToken, targetType, targetUuid) =>
    publicHttp.get(`/public/streetlight-share/${encodeURIComponent(shareToken)}/files`, {
      params: { targetType, targetUuid }
    }),
  uploadPhoto: (shareToken, { fileUuid, targetType, targetUuid, photoTag, surveyorName, deviceId, file }) => {
    const fd = new FormData()
    if (fileUuid) fd.append('fileUuid', fileUuid)
    fd.append('targetType', targetType)
    fd.append('targetUuid', targetUuid)
    fd.append('photoTag', photoTag || 'general')
    if (surveyorName) fd.append('surveyorName', surveyorName)
    if (deviceId) fd.append('deviceId', deviceId)
    fd.append('file', file, file.name || `${fileUuid || 'photo'}.jpg`)
    return publicHttp.post(
      `/public/streetlight-share/${encodeURIComponent(shareToken)}/files/upload`,
      fd,
      {
        headers: { 'Content-Type': 'multipart/form-data' },
        timeout: 120000
      }
    )
  },
  fetchPhotoBlob: (shareToken, fileId) =>
    publicHttp.get(`/public/streetlight-share/${encodeURIComponent(shareToken)}/files/${fileId}/content`, {
      responseType: 'blob'
    }),
  deletePhoto: (shareToken, fileId, deviceId) =>
    publicHttp.delete(`/public/streetlight-share/${encodeURIComponent(shareToken)}/files/${fileId}`, {
      params: { deviceId }
    })
}
