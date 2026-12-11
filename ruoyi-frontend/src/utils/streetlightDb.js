import Dexie from 'dexie'
import { generateClientUuid } from './streetlightFieldUtils'

/**
 * 路灯现场普查 IndexedDB 离线库（基于 Dexie.js）
 * - 支持弱网/断网下缓存配电箱、路段、灯杆、压缩照片 Blob 与实时草稿
 * - 支持按 配电箱 -> 路段 -> 灯杆 -> 照片 拓扑顺序幂等同步
 */
export const streetlightDb = new Dexie('ruoyi_streetlight_offline_v1')

streetlightDb.version(1).stores({
  cabinets: 'clientUuid, scopeKey, syncStatus, updatedAt',
  roads: 'clientUuid, scopeKey, syncStatus, updatedAt',
  poles: 'clientUuid, scopeKey, syncStatus, updatedAt',
  photos: 'fileUuid, scopeKey, targetType, targetUuid, syncStatus, createdAt',
  drafts: 'draftKey, scopeKey, updatedAt',
  meta: 'key'
})

const DEVICE_ID_LS_KEY = 'ry_sl_device_id'
const SURVEYOR_LS_KEY = 'ry_sl_surveyor_name'

export async function getOrCreateDeviceId() {
  let id = ''
  try {
    id = localStorage.getItem(DEVICE_ID_LS_KEY) || ''
  } catch (_) {}
  if (!id) {
    try {
      const rec = await streetlightDb.meta.get('deviceId')
      id = rec?.value || ''
    } catch (_) {}
  }
  if (!id) {
    id = 'sl-dev-' + generateClientUuid().slice(0, 18)
  }
  try {
    localStorage.setItem(DEVICE_ID_LS_KEY, id)
  } catch (_) {}
  try {
    await streetlightDb.meta.put({ key: 'deviceId', value: id })
  } catch (_) {}
  return id
}

export async function getSavedSurveyorName() {
  let name = ''
  try {
    name = localStorage.getItem(SURVEYOR_LS_KEY) || ''
  } catch (_) {}
  if (!name) {
    try {
      const rec = await streetlightDb.meta.get('surveyorName')
      name = rec?.value || ''
    } catch (_) {}
  }
  return name
}

export async function saveSurveyorName(name) {
  const clean = String(name || '').trim().slice(0, 64)
  try {
    localStorage.setItem(SURVEYOR_LS_KEY, clean)
  } catch (_) {}
  try {
    await streetlightDb.meta.put({ key: 'surveyorName', value: clean })
  } catch (_) {}
  return clean
}

export async function saveDraft(scopeKey, kind, payload) {
  await streetlightDb.drafts.put({
    draftKey: `${scopeKey}:${kind}`,
    scopeKey,
    payload,
    updatedAt: Date.now()
  })
}

export async function loadDraft(scopeKey, kind) {
  const rec = await streetlightDb.drafts.get(`${scopeKey}:${kind}`)
  return rec?.payload || null
}

export async function clearDraft(scopeKey, kind) {
  await streetlightDb.drafts.delete(`${scopeKey}:${kind}`)
}

export async function queueCabinetOffline(scopeKey, cabinet) {
  const rec = {
    ...cabinet,
    clientUuid: cabinet.clientUuid || generateClientUuid(),
    scopeKey,
    syncStatus: 'PENDING',
    syncError: '',
    updatedAt: Date.now()
  }
  await streetlightDb.cabinets.put(rec)
  return rec
}

export async function queueRoadOffline(scopeKey, road) {
  const rec = {
    ...road,
    clientUuid: road.clientUuid || generateClientUuid(),
    scopeKey,
    syncStatus: 'PENDING',
    syncError: '',
    updatedAt: Date.now()
  }
  await streetlightDb.roads.put(rec)
  return rec
}

export async function queuePoleOffline(scopeKey, pole) {
  const rec = {
    ...pole,
    clientUuid: pole.clientUuid || generateClientUuid(),
    scopeKey,
    syncStatus: 'PENDING',
    syncError: '',
    updatedAt: Date.now()
  }
  await streetlightDb.poles.put(rec)
  return rec
}

export async function queuePhotoOffline(scopeKey, { fileUuid, targetType, targetUuid, photoTag, fileName, blob }) {
  const rec = {
    fileUuid: fileUuid || generateClientUuid(),
    scopeKey,
    targetType,
    targetUuid,
    photoTag: photoTag || 'general',
    fileName: fileName || 'photo.jpg',
    blob,
    size: blob?.size || 0,
    syncStatus: 'PENDING',
    syncError: '',
    createdAt: Date.now()
  }
  await streetlightDb.photos.put(rec)
  return rec
}

export async function getOfflineState(scopeKey) {
  const [cabinets, roads, poles, photos] = await Promise.all([
    streetlightDb.cabinets.where('scopeKey').equals(scopeKey).toArray(),
    streetlightDb.roads.where('scopeKey').equals(scopeKey).toArray(),
    streetlightDb.poles.where('scopeKey').equals(scopeKey).toArray(),
    streetlightDb.photos.where('scopeKey').equals(scopeKey).toArray()
  ])
  const pendingCabs = cabinets.filter((x) => x.syncStatus !== 'SYNCED')
  const pendingRoads = roads.filter((x) => x.syncStatus !== 'SYNCED')
  const pendingPoles = poles.filter((x) => x.syncStatus !== 'SYNCED')
  const pendingPhotos = photos.filter((x) => x.syncStatus !== 'SYNCED')
  return {
    cabinets: pendingCabs,
    roads: pendingRoads,
    poles: pendingPoles,
    photos: pendingPhotos,
    recordPendingCount: pendingCabs.length + pendingRoads.length + pendingPoles.length,
    photoPendingCount: pendingPhotos.length
  }
}

export async function deleteOfflineRecord(targetType, clientUuid) {
  const t = String(targetType || '').toUpperCase()
  if (t === 'CABINET') await streetlightDb.cabinets.delete(clientUuid)
  else if (t === 'ROAD') await streetlightDb.roads.delete(clientUuid)
  else if (t === 'POLE') await streetlightDb.poles.delete(clientUuid)
  const linked = await streetlightDb.photos.where('targetUuid').equals(clientUuid).toArray()
  for (const f of linked) {
    await streetlightDb.photos.delete(f.fileUuid)
  }
}

function stripOfflineMeta(item) {
  const copy = { ...item }
  delete copy.scopeKey
  delete copy.syncStatus
  delete copy.syncError
  delete copy.updatedAt
  return copy
}

/**
 * 拓扑顺序批量同步：配电箱 -> 路段 -> 灯杆 -> 逐张照片上传
 */
export async function syncOfflineQueue(scopeKey, { syncBatchFn, uploadPhotoFn, onProgress }) {
  const state = await getOfflineState(scopeKey)
  const totalSteps = (state.recordPendingCount > 0 ? 1 : 0) + state.photoPendingCount
  let doneSteps = 0
  const report = (text) => {
    if (typeof onProgress === 'function') {
      const pct = totalSteps > 0 ? Math.min(100, Math.round((doneSteps * 100) / totalSteps)) : 100
      onProgress({ pct, text, doneSteps, totalSteps })
    }
  }

  let syncedRecords = 0
  let syncedPhotos = 0
  const failures = []

  if (state.recordPendingCount > 0) {
    report(`正在同步 ${state.recordPendingCount} 条点位记录...`)
    const payload = {
      cabinets: state.cabinets.map(stripOfflineMeta),
      roads: state.roads.map(stripOfflineMeta),
      poles: state.poles.map(stripOfflineMeta)
    }
    try {
      const res = await syncBatchFn(payload)
      const data = res?.data || {}
      const errMap = new Map()
      for (const e of data.errors || []) {
        errMap.set(`${e.targetType}:${e.clientUuid}`, e.message || '同步失败')
      }
      for (const c of state.cabinets) {
        const err = errMap.get(`CABINET:${c.clientUuid}`)
        if (err) {
          await streetlightDb.cabinets.update(c.clientUuid, { syncStatus: 'FAILED', syncError: err })
          failures.push(`配电箱 ${c.tempCode || c.roadName}: ${err}`)
        } else {
          await streetlightDb.cabinets.delete(c.clientUuid)
          syncedRecords++
        }
      }
      for (const r of state.roads) {
        const err = errMap.get(`ROAD:${r.clientUuid}`)
        if (err) {
          await streetlightDb.roads.update(r.clientUuid, { syncStatus: 'FAILED', syncError: err })
          failures.push(`路段 ${r.roadName}: ${err}`)
        } else {
          await streetlightDb.roads.delete(r.clientUuid)
          syncedRecords++
        }
      }
      for (const p of state.poles) {
        const err = errMap.get(`POLE:${p.clientUuid}`)
        if (err) {
          await streetlightDb.poles.update(p.clientUuid, { syncStatus: 'FAILED', syncError: err })
          failures.push(`灯杆 ${p.poleNo || p.roadName}: ${err}`)
        } else {
          await streetlightDb.poles.delete(p.clientUuid)
          syncedRecords++
        }
      }
    } catch (ex) {
      failures.push(`结构化记录同步失败: ${ex?.message || '网络异常'}`)
    }
    doneSteps++
  }

  for (let i = 0; i < state.photos.length; i++) {
    const ph = state.photos[i]
    report(`正在上传照片 (${i + 1}/${state.photos.length})...`)
    try {
      const fileObj =
        ph.blob instanceof File
          ? ph.blob
          : new File([ph.blob], ph.fileName || `${ph.fileUuid}.jpg`, { type: ph.blob?.type || 'image/jpeg' })
      await uploadPhotoFn({
        fileUuid: ph.fileUuid,
        targetType: ph.targetType,
        targetUuid: ph.targetUuid,
        photoTag: ph.photoTag,
        file: fileObj
      })
      await streetlightDb.photos.delete(ph.fileUuid)
      syncedPhotos++
    } catch (ex) {
      const msg = ex?.message || '上传失败'
      await streetlightDb.photos.update(ph.fileUuid, { syncStatus: 'FAILED', syncError: msg })
      failures.push(`照片 ${ph.photoTag}: ${msg}`)
    }
    doneSteps++
  }

  report('同步完成')
  return { syncedRecords, syncedPhotos, failures }
}
