import { http } from '@/api/loadsim'
import { ElMessage } from 'element-plus'
import router from '@/router'
import { parseSseBuffer } from '@/utils/aiConfigUtils'

const TOKEN_KEY = 'ry_loadsim_token'

export const aiApi = {
  // ===== 网关与全局策略 =====
  getGatewayConfig: () => http.get('/ai/manage/gateway/config'),
  saveGatewayConfig: (data) => http.put('/ai/manage/gateway/config', data),
  clearGatewayConfig: () => http.delete('/ai/manage/gateway/config'),
  testGateway: (data = {}) => http.post('/ai/manage/gateway/test', data, { timeout: 60000 }),
  previewDesensitize: (data) => http.post('/ai/manage/gateway/desensitize-preview', data),

  // ===== 模型目录与能力探针 =====
  listModels: (params = {}) => http.get('/ai/manage/models', { params }),
  syncModels: (data = {}) => http.post('/ai/manage/models/sync', data, { timeout: 60000 }),
  createModel: (data) => http.post('/ai/manage/models', data),
  updateModel: (id, data) => http.put(`/ai/manage/models/${id}`, data),
  deleteModel: (id) => http.delete(`/ai/manage/models/${id}`),
  batchDeleteModels: (ids) => http.post('/ai/manage/models/batch-delete', { ids }),
  cleanupModels: (scope = 'MISSING') => http.delete('/ai/manage/models/cleanup', { params: { scope } }),
  batchEnableModels: (ids, enabled) => http.put('/ai/manage/models/batch-enable', { ids, enabled }),
  probeModel: (id, data = {}) => http.post(`/ai/manage/models/${id}/probe`, data, { timeout: 180000 }),

  // ===== 场景与两段式 Prompt =====
  listScenes: () => http.get('/ai/manage/scenes'),
  getScene: (sceneCode) => http.get(`/ai/manage/scenes/${encodeURIComponent(sceneCode)}`),
  updateScene: (sceneCode, data) => http.put(`/ai/manage/scenes/${encodeURIComponent(sceneCode)}`, data),
  resetScenePrompt: (sceneCode) => http.post(`/ai/manage/scenes/${encodeURIComponent(sceneCode)}/reset-prompt`),
  rollbackScenePrompt: (sceneCode, version) =>
    http.post(`/ai/manage/scenes/${encodeURIComponent(sceneCode)}/rollback`, { version }),

  // ===== 在线调测台 =====
  chatSync: (data) => http.post('/ai/playground/chat', data, { timeout: 300000 }),
  listRegisteredTools: () => http.get('/ai/playground/tools'),

  // ===== 调用日志与统计 =====
  listLogs: (params = {}) => http.get('/ai/logs', { params }),
  getLogStats: (days = 7) => http.get('/ai/logs/stats', { params: { days } }),
  cleanLogs: (retentionDays = 30) => http.delete('/ai/logs', { params: { retentionDays } }),

  // ===== 全局业务运行时 =====
  getRuntimeConfig: (config = {}) => http.get('/ai/runtime-config', { silentError: true, ...config }),
  submitFeedback: (data) => http.post('/ai/feedback', data)
}

/**
 * 基于原生 fetch + ReadableStream 的 SSE 流式客户端：
 * - 手动注入 JWT Authorization 头（规避 EventSource 不支持自定义头与 axios 浏览器端不支持真流式的问题）
 * - 支持 AbortController 随时中止并联动后端取消上游网关生成
 * - 统一解析版本化 AiStreamEvent 信封（meta/thinking/content/tool_start/tool_end/citation/proposal/warning/usage/done/error）
 */
export async function streamAiChat(payload, { signal, onEvent, onError, onClose } = {}) {
  const token = localStorage.getItem(TOKEN_KEY) || ''
  const headers = {
    'Content-Type': 'application/json',
    Accept: 'text/event-stream'
  }
  if (token) {
    headers['Authorization'] = `Bearer ${token}`
  }

  let response
  try {
    response = await fetch('/api/ai/playground/chat/stream', {
      method: 'POST',
      headers,
      body: JSON.stringify(payload),
      signal
    })
  } catch (err) {
    if (err?.name === 'AbortError') {
      onClose?.({ aborted: true })
      return
    }
    onError?.(err?.message || '网络连接失败，无法建立流式连接')
    return
  }

  if (response.status === 401) {
    ElMessage.error('登录已过期，请重新登录！')
    if (router.currentRoute.value.path !== '/login') {
      router.push('/login')
    }
    onError?.('未登录或登录已过期')
    return
  }

  const contentType = String(response.headers.get('content-type') || '').toLowerCase()
  if (!response.ok || contentType.includes('application/json')) {
    let msg = `流式请求失败 (HTTP ${response.status})`
    try {
      const json = await response.json()
      if (json?.code === 401) {
        ElMessage.error(json.msg || '登录已过期，请重新登录！')
        if (router.currentRoute.value.path !== '/login') {
          router.push('/login')
        }
      }
      if (json?.msg) msg = json.msg
    } catch (_) {
      // 忽略解析失败
    }
    onError?.(msg)
    return
  }

  if (!response.body) {
    onError?.('当前浏览器不支持 ReadableStream 流式读取')
    return
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  try {
    while (true) {
      const { value, done } = await reader.read()
      if (done) {
        if (buffer.trim()) {
          const { events } = parseSseBuffer(buffer + '\n\n')
          for (const ev of events) {
            dispatchParsedEvent(ev, onEvent)
          }
        }
        break
      }
      buffer += decoder.decode(value, { stream: true })
      const { events, remaining } = parseSseBuffer(buffer)
      buffer = remaining
      for (const ev of events) {
        dispatchParsedEvent(ev, onEvent)
      }
    }
    onClose?.({ aborted: false })
  } catch (err) {
    if (err?.name === 'AbortError') {
      onClose?.({ aborted: true })
      return
    }
    onError?.(err?.message || '流式读取异常中断')
  } finally {
    try {
      reader.releaseLock()
    } catch (_) {}
  }
}

function dispatchParsedEvent(ev, onEvent) {
  if (!ev || !onEvent) return
  const data = ev.data
  if (data && typeof data === 'object' && data.type) {
    onEvent(data)
  } else {
    onEvent({ version: '1', type: ev.event || 'message', payload: data })
  }
}
