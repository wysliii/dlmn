/**
 * AI 智能中心前端纯函数工具库（便于单元测试与跨组件复用）
 */

export const AI_MODEL_TYPE_OPTIONS = [
  { value: 'CHAT', label: '文本对话', tagType: '' },
  { value: 'VISION', label: '视觉多模态', tagType: 'success' },
  { value: 'REASONING', label: '深度思考', tagType: 'warning' },
  { value: 'EMBEDDING', label: '向量 Embedding', tagType: 'info' },
  { value: 'RERANK', label: '重排 Rerank', tagType: 'info' }
]

export const AI_CAPABILITY_OPTIONS = [
  { value: 'TEXT', label: '文本', tagType: '' },
  { value: 'VISION', label: '视觉识图', tagType: 'success' },
  { value: 'REASONING', label: '深度思考', tagType: 'warning' },
  { value: 'TOOL_CALL', label: '工具调用', tagType: 'primary' },
  { value: 'JSON_MODE', label: 'JSON结构化', tagType: 'info' },
  { value: 'EMBEDDING', label: '向量', tagType: 'info' },
  { value: 'RERANK', label: '重排', tagType: 'info' }
]

export const AI_THINKING_ADAPTER_OPTIONS = [
  { value: 'AUTO', label: '自动适配（按厂商推荐）' },
  { value: 'OPENAI_REASONING_EFFORT', label: 'OpenAI 标准（reasoning_effort）' },
  { value: 'DEEPSEEK_QWEN', label: 'DeepSeek / Qwen（enable_thinking）' },
  { value: 'EXTRA_BODY', label: '仅通过 extra_body 透传' },
  { value: 'NONE', label: '不发送思考参数' }
]

export const AI_REASONING_EFFORT_OPTIONS = [
  { value: 'none', label: '关闭 (none)' },
  { value: 'minimal', label: '极低 (minimal)' },
  { value: 'low', label: '低 (low)' },
  { value: 'medium', label: '中 (medium)' },
  { value: 'high', label: '高 (high)' }
]

export const AI_PROBE_OPTIONS = [
  { value: 'TEXT', label: '文本流式测活（含 TTFT）', desc: '验证网关可达、响应速度与首字延迟' },
  { value: 'REASONING', label: '深度思考探测', desc: '验证是否输出思考过程或思考 Token' },
  { value: 'VISION', label: '视觉识图探测', desc: '发送内置测试图或自定义图片验证多模态识图' },
  { value: 'JSON_MODE', label: 'JSON 结构化探测', desc: '验证能否按要求严格返回合法 JSON 对象' },
  { value: 'TOOL_CALL', label: '工具调用探测', desc: '验证 Function Calling 能力（智能助手必备）' },
  { value: 'EMBEDDING', label: '向量接口探测', desc: '调用 /embeddings 验证向量维度返回' }
]

const CAP_MAP = Object.fromEntries(AI_CAPABILITY_OPTIONS.map((i) => [i.value, i]))
const TYPE_MAP = Object.fromEntries(AI_MODEL_TYPE_OPTIONS.map((i) => [i.value, i]))

export function getCapabilityMeta(cap) {
  const key = String(cap || '').toUpperCase()
  return CAP_MAP[key] || { value: key, label: key || '未知', tagType: 'info' }
}

export function getModelTypeMeta(type) {
  const key = String(type || 'CHAT').toUpperCase()
  return TYPE_MAP[key] || { value: key, label: key, tagType: 'info' }
}

export function formatParamSourceLabel(source) {
  switch (String(source || '').toUpperCase()) {
    case 'SCENE':
      return '场景覆盖'
    case 'MODEL':
      return '模型默认'
    case 'REQUEST':
      return '单次覆盖'
    case 'DEFAULT_TEXT':
      return '全局默认文本'
    case 'DEFAULT_VISION':
      return '全局默认视觉'
    case 'DEFAULT_REASONING':
      return '全局默认思考'
    case 'DEFAULT_EMBEDDING':
      return '全局默认向量'
    case 'UNASSIGNED':
      return '未指定'
    default:
      return '系统默认'
  }
}

export function formatMs(ms) {
  if (ms === null || ms === undefined || Number.isNaN(Number(ms))) return '-'
  const n = Number(ms)
  if (n < 1000) return `${Math.round(n)} ms`
  return `${(n / 1000).toFixed(2)} s`
}

export function formatTokens(n) {
  if (n === null || n === undefined || Number.isNaN(Number(n))) return '0'
  const v = Number(n)
  if (v >= 1_000_000) return `${(v / 1_000_000).toFixed(2)}M`
  if (v >= 10_000) return `${(v / 1_000).toFixed(1)}k`
  return v.toLocaleString('zh-CN')
}

export function validateJsonObjectString(raw) {
  const s = String(raw || '').trim()
  if (!s) return { valid: true, value: null, error: '' }
  try {
    const parsed = JSON.parse(s)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return { valid: false, value: null, error: '必须是合法的 JSON 对象（如 {"key": "value"}）' }
    }
    return { valid: true, value: parsed, error: '' }
  } catch (err) {
    return { valid: false, value: null, error: `JSON 语法错误: ${err.message}` }
  }
}

/**
 * 纯函数 SSE 文本块解析器（支持任意分片截断，解析 versioned AiStreamEvent）。
 * @param {string} buffer 残留缓冲 + 新到达的文本块
 * @returns {{ events: Array<{event: string, data: any}>, remaining: string }}
 */
export function parseSseBuffer(buffer) {
  const text = String(buffer || '').replace(/\r\n/g, '\n')
  const events = []
  let idx = text.indexOf('\n\n')
  let cursor = 0

  while (idx !== -1) {
    const rawBlock = text.slice(cursor, idx)
    cursor = idx + 2
    const parsed = parseSingleSseBlock(rawBlock)
    if (parsed) {
      events.push(parsed)
    }
    idx = text.indexOf('\n\n', cursor)
  }

  return {
    events,
    remaining: text.slice(cursor)
  }
}

function parseSingleSseBlock(block) {
  const lines = String(block || '').split('\n')
  let eventName = 'message'
  const dataLines = []
  for (const rawLine of lines) {
    const line = rawLine.trimEnd()
    if (!line || line.startsWith(':')) continue
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trimStart())
    }
  }
  if (dataLines.length === 0) return null
  const dataStr = dataLines.join('\n')
  let parsedData = dataStr
  try {
    parsedData = JSON.parse(dataStr)
  } catch (_) {
    // 保留原始文本
  }
  return {
    event: eventName,
    data: parsedData
  }
}

/**
 * 按所需能力从模型列表中筛选可选候选（优先已启用且 syncStatus=ACTIVE）。
 */
export function filterModelsByCapability(models = [], requiredCapability = '') {
  const cap = String(requiredCapability || '').trim().toUpperCase()
  return (models || []).filter((m) => {
    if (!m || !m.enabled) return false
    if (!cap) return true
    const caps = Array.isArray(m.capabilities) ? m.capabilities : []
    return caps.includes(cap)
  })
}

export function getSceneHealthTag(health) {
  switch (String(health || '').toUpperCase()) {
    case 'OK':
      return { type: 'success', text: '模型正常' }
    case 'MODEL_MISSING':
      return { type: 'danger', text: '模型已下线' }
    case 'MODEL_DISABLED':
      return { type: 'warning', text: '模型已停用' }
    case 'MODEL_NOT_FOUND':
      return { type: 'warning', text: '模型未入库' }
    default:
      return { type: 'info', text: '未绑定模型' }
  }
}
