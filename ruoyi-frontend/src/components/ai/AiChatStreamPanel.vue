<template>
  <div class="ai-chat-panel">
    <div ref="scrollBoxRef" class="ai-chat-messages">
      <div v-if="messages.length === 0" class="ai-chat-empty">
        <el-icon :size="34" color="#64748b"><ChatDotRound /></el-icon>
        <div class="empty-title">{{ emptyTitle }}</div>
        <div class="empty-sub">{{ emptySub }}</div>
        <div v-if="quickPrompts.length > 0" class="quick-prompts">
          <el-button
            v-for="(qp, idx) in quickPrompts"
            :key="idx"
            size="small"
            plain
            @click="applyQuickPrompt(qp)"
          >
            {{ qp }}
          </el-button>
        </div>
      </div>

      <div
        v-for="msg in messages"
        :key="msg.uid"
        class="chat-row"
        :class="msg.role === 'user' ? 'is-user' : 'is-assistant'"
      >
        <div class="chat-avatar">
          <el-icon v-if="msg.role === 'user'"><User /></el-icon>
          <el-icon v-else><MagicStick /></el-icon>
        </div>
        <div class="chat-bubble">
          <div class="chat-role-line">
            <span class="role-label">{{ msg.role === 'user' ? '用户' : (msg.modelId || 'AI 助手') }}</span>
            <span v-if="msg.streaming" class="streaming-badge">生成中...</span>
            <span v-if="msg.aborted" class="aborted-badge">已手动中止</span>
          </div>

          <!-- 用户上传的图片预览 -->
          <div v-if="msg.images && msg.images.length > 0" class="msg-images">
            <img
              v-for="(img, iIdx) in msg.images"
              :key="iIdx"
              :src="img.dataUrl"
              :alt="img.name || 'image'"
              class="msg-thumb"
            />
          </div>

          <!-- 可折叠深度思考过程 -->
          <div v-if="msg.thinking" class="thinking-box">
            <div class="thinking-header" @click="msg.thinkingCollapsed = !msg.thinkingCollapsed">
              <span class="thinking-title">
                <el-icon><Cpu /></el-icon>
                深度思考过程（{{ msg.thinking.length }} 字）
              </span>
              <span class="thinking-toggle">{{ msg.thinkingCollapsed ? '展开' : '收起' }}</span>
            </div>
            <pre v-show="!msg.thinkingCollapsed" class="thinking-body">{{ msg.thinking }}</pre>
          </div>

          <!-- 未来业务智能助手工具调用/引用/写操作提案扩展槽位 -->
          <div v-if="msg.toolEvents && msg.toolEvents.length > 0" class="tool-events-box">
            <div v-for="(te, tIdx) in msg.toolEvents" :key="tIdx" class="tool-event-pill">
              <el-tag size="small" type="info">{{ te.name || '工具调用' }}</el-tag>
              <span>{{ te.summary || te.status }}</span>
            </div>
          </div>

          <slot name="message-extra" :message="msg" />

          <!-- 正文 -->
          <pre v-if="msg.content" class="msg-content">{{ msg.content }}</pre>
          <div v-else-if="msg.streaming && !msg.thinking" class="msg-placeholder">正在等待首字返回...</div>

          <!-- 警告与错误 -->
          <el-alert
            v-if="msg.error"
            type="error"
            :title="msg.error"
            :closable="false"
            show-icon
            style="margin-top: 8px"
          />
          <div v-if="msg.warnings && msg.warnings.length > 0" class="msg-warnings">
            <el-tag v-for="(w, wIdx) in msg.warnings" :key="wIdx" size="small" type="warning">
              {{ w }}
            </el-tag>
          </div>

          <!-- 元信息与反馈条 -->
          <div v-if="msg.role === 'assistant' && !msg.streaming" class="msg-meta-bar">
            <div class="meta-metrics">
              <span v-if="msg.ttftMs != null">TTFT: <b>{{ formatMs(msg.ttftMs) }}</b></span>
              <span v-if="msg.latencyMs != null">总耗时: <b>{{ formatMs(msg.latencyMs) }}</b></span>
              <span v-if="msg.usage && !msg.usage.usageUnknown">
                Tokens: <b>{{ formatTokens(msg.usage.totalTokens) }}</b>
                （入 {{ formatTokens(msg.usage.promptTokens) }} / 出 {{ formatTokens(msg.usage.completionTokens) }}<template v-if="msg.usage.reasoningTokens > 0"> / 思 {{ formatTokens(msg.usage.reasoningTokens) }}</template>）
              </span>
              <span v-if="msg.speedTps">速度: <b>{{ msg.speedTps }} tok/s</b></span>
            </div>
            <div class="meta-actions">
              <el-button
                v-if="msg.rawRequestPreview"
                size="small"
                link
                type="primary"
                @click="$emit('inspect-request', msg.rawRequestPreview)"
              >
                查看请求体 JSON
              </el-button>
              <el-button size="small" link @click="copyText(msg.content)">复制</el-button>
              <template v-if="msg.logId">
                <el-button
                  size="small"
                  link
                  :type="msg.feedbackScore === 1 ? 'success' : 'info'"
                  @click="handleFeedback(msg, 1)"
                >
                  赞
                </el-button>
                <el-button
                  size="small"
                  link
                  :type="msg.feedbackScore === -1 ? 'danger' : 'info'"
                  @click="handleFeedback(msg, -1)"
                >
                  踩
                </el-button>
              </template>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- 底部输入区 -->
    <div class="ai-chat-composer">
      <div v-if="pendingImages.length > 0" class="pending-images">
        <div v-for="(img, idx) in pendingImages" :key="img.id" class="pending-img-item">
          <img :src="img.dataUrl" :alt="img.name" />
          <span class="img-remove" role="button" tabindex="0" title="移除图片" @click="removePendingImage(idx)">
            <el-icon :size="11"><Close /></el-icon>
          </span>
        </div>
      </div>
      <div class="composer-input-row">
        <el-input
          v-model="draftText"
          type="textarea"
          :autosize="{ minRows: 2, maxRows: 5 }"
          :placeholder="placeholder"
          :disabled="sending"
          @keydown.ctrl.enter.prevent="handleSend"
          @paste="handlePaste"
        />
      </div>
      <div class="composer-toolbar">
        <div class="composer-left">
          <input
            ref="fileInputRef"
            type="file"
            accept="image/png,image/jpeg,image/webp,image/gif"
            multiple
            style="display: none"
            @change="handleFileSelect"
          />
          <el-button
            v-if="allowImages"
            size="small"
            plain
            :disabled="sending || pendingImages.length >= 4"
            @click="fileInputRef?.click()"
          >
            <el-icon style="margin-right: 4px"><Picture /></el-icon>
            上传图片 ({{ pendingImages.length }}/4)
          </el-button>
          <span class="composer-tip">Ctrl + Enter 发送 · 支持直接粘贴截图</span>
        </div>
        <div class="composer-right">
          <el-button size="small" :disabled="sending || messages.length === 0" @click="clearConversation">
            清空对话
          </el-button>
          <el-button v-if="sending" size="small" type="danger" @click="stopStreaming">
            停止生成
          </el-button>
          <el-button v-else size="small" type="primary" :disabled="!canSend" @click="handleSend">
            发送
          </el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, nextTick, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { ChatDotRound, Cpu, MagicStick, Picture, User } from '@element-plus/icons-vue'
import { aiApi, streamAiChat } from '@/api/ai'
import { formatMs, formatTokens } from '@/utils/aiConfigUtils'

/**
 * 通用流式 AI 对话面板（阶段一给在线调测台使用，未来全局业务智能助手侧边栏直接复用）。
 */
const props = defineProps({
  buildRequest: { type: Function, required: true },
  streamMode: { type: Boolean, default: true },
  allowImages: { type: Boolean, default: true },
  emptyTitle: { type: String, default: '开始 AI 在线调测' },
  emptySub: { type: String, default: '支持多轮对话、图片上传、深度思考折叠展示、TTFT 测量与实际请求体排查' },
  placeholder: { type: String, default: '输入测试问题或粘贴电费单截图，按 Ctrl + Enter 发送...' },
  quickPrompts: {
    type: Array,
    default: () => [
      '简要说明 8760 小时负荷模拟中 R²、NMBE 与 CV(RMSE) 的工程含义。',
      '请以 JSON 格式输出 3 个节能改造方向：{"directions":[{"name":"","impact":""}]}'
    ]
  }
})

const emit = defineEmits(['inspect-request', 'completed'])

const scrollBoxRef = ref(null)
const fileInputRef = ref(null)
const messages = ref([])
const draftText = ref('')
const pendingImages = ref([])
const sending = ref(false)
let activeAbortController = null
let uidSeed = 1

const canSend = computed(() => !sending.value && (draftText.value.trim().length > 0 || pendingImages.value.length > 0))

const scrollToBottom = async () => {
  await nextTick()
  const el = scrollBoxRef.value
  if (el) {
    el.scrollTop = el.scrollHeight
  }
}

const applyQuickPrompt = (text) => {
  draftText.value = text
}

const removePendingImage = (idx) => {
  pendingImages.value.splice(idx, 1)
}

const handleFileSelect = async (e) => {
  const files = Array.from(e.target?.files || [])
  if (e.target) e.target.value = ''
  for (const f of files) {
    if (pendingImages.value.length >= 4) break
    await appendCompressedImage(f)
  }
}

const handlePaste = async (e) => {
  if (!props.allowImages) return
  const items = Array.from(e.clipboardData?.items || [])
  for (const item of items) {
    if (item.type && item.type.startsWith('image/')) {
      const file = item.getAsFile()
      if (file && pendingImages.value.length < 4) {
        await appendCompressedImage(file)
      }
    }
  }
}

const appendCompressedImage = (file) =>
  new Promise((resolve) => {
    const reader = new FileReader()
    reader.onload = () => {
      const rawUrl = String(reader.result || '')
      const img = new Image()
      img.onload = () => {
        const maxSide = 1600
        let w = img.width
        let h = img.height
        if (Math.max(w, h) > maxSide) {
          const scale = maxSide / Math.max(w, h)
          w = Math.round(w * scale)
          h = Math.round(h * scale)
        }
        const canvas = document.createElement('canvas')
        canvas.width = w
        canvas.height = h
        const ctx = canvas.getContext('2d')
        ctx.drawImage(img, 0, 0, w, h)
        const compressed = canvas.toDataURL('image/jpeg', 0.85)
        pendingImages.value.push({
          id: `${Date.now()}-${Math.random()}`,
          name: file.name || 'pasted.jpg',
          mimeType: 'image/jpeg',
          dataUrl: compressed
        })
        resolve()
      }
      img.onerror = () => {
        pendingImages.value.push({
          id: `${Date.now()}-${Math.random()}`,
          name: file.name || 'image.png',
          mimeType: file.type || 'image/png',
          dataUrl: rawUrl
        })
        resolve()
      }
      img.src = rawUrl
    }
    reader.readAsDataURL(file)
  })

const buildApiMessages = () => {
  return messages.value
    .filter((m) => m.role === 'user' || (m.role === 'assistant' && !m.streaming && m.content))
    .map((m) => {
      if (m.role === 'user' && m.images && m.images.length > 0) {
        const parts = []
        if (m.content) parts.push({ type: 'TEXT', text: m.content })
        for (const img of m.images) {
          parts.push({ type: 'IMAGE_BASE64', mimeType: img.mimeType || 'image/jpeg', data: img.dataUrl })
        }
        return { role: 'user', parts }
      }
      return { role: m.role, content: m.content || '' }
    })
}

const handleSend = async () => {
  if (!canSend.value) return
  const text = draftText.value.trim()
  const imgs = pendingImages.value.slice()
  draftText.value = ''
  pendingImages.value = []

  messages.value.push({
    uid: uidSeed++,
    role: 'user',
    content: text,
    images: imgs
  })

  const apiMessages = buildApiMessages()
  let reqPayload
  try {
    reqPayload = props.buildRequest(apiMessages)
  } catch (err) {
    ElMessage.warning(err?.message || '请先完善模型配置')
    messages.value.pop()
    draftText.value = text
    pendingImages.value = imgs
    return
  }

  const assistantMsg = {
    uid: uidSeed++,
    role: 'assistant',
    modelId: reqPayload.modelId || '',
    content: '',
    thinking: '',
    thinkingCollapsed: false,
    streaming: true,
    aborted: false,
    error: '',
    warnings: [],
    toolEvents: [],
    usage: null,
    ttftMs: null,
    latencyMs: null,
    speedTps: '',
    logId: null,
    requestId: '',
    rawRequestPreview: null,
    feedbackScore: 0
  }
  messages.value.push(assistantMsg)
  const reactiveAssistant = messages.value[messages.value.length - 1]
  sending.value = true
  await scrollToBottom()

  if (!props.streamMode) {
    try {
      const res = await aiApi.chatSync({ ...reqPayload, stream: false })
      const d = res?.data || {}
      reactiveAssistant.modelId = d.modelId || reactiveAssistant.modelId
      reactiveAssistant.content = d.content || ''
      reactiveAssistant.thinking = d.reasoningContent || ''
      reactiveAssistant.usage = d.usage || null
      reactiveAssistant.latencyMs = d.latencyMs ?? null
      reactiveAssistant.logId = d.logId || null
      reactiveAssistant.requestId = d.requestId || ''
      reactiveAssistant.rawRequestPreview = d.rawRequestPreview || null
      computeSpeed(reactiveAssistant)
      emit('completed', reactiveAssistant)
    } catch (err) {
      reactiveAssistant.error = err?.message || '同步调用失败'
    } finally {
      reactiveAssistant.streaming = false
      sending.value = false
      await scrollToBottom()
    }
    return
  }

  activeAbortController = new AbortController()
  await streamAiChat(
    { ...reqPayload, stream: true },
    {
      signal: activeAbortController.signal,
      onEvent: (ev) => {
        const p = ev?.payload || {}
        switch (ev?.type) {
          case 'meta':
            reactiveAssistant.modelId = p.modelId || reactiveAssistant.modelId
            reactiveAssistant.requestId = p.requestId || ''
            if (p.rawRequestPreview) {
              reactiveAssistant.rawRequestPreview = p.rawRequestPreview
            }
            break
          case 'thinking':
            reactiveAssistant.thinking += p.delta || ''
            scrollToBottom()
            break
          case 'content':
            reactiveAssistant.content += p.delta || ''
            scrollToBottom()
            break
          case 'tool_start':
            reactiveAssistant.toolEvents.push({ name: p.name, status: '执行中...', summary: p.summary || '' })
            break
          case 'tool_end':
            reactiveAssistant.toolEvents.push({ name: p.name, status: '已完成', summary: p.summary || '' })
            break
          case 'warning':
            if (p.message) reactiveAssistant.warnings.push(p.message)
            break
          case 'usage':
            reactiveAssistant.usage = p
            break
          case 'done':
            reactiveAssistant.logId = p.logId || null
            reactiveAssistant.ttftMs = p.ttftMs ?? null
            reactiveAssistant.latencyMs = p.latencyMs ?? null
            computeSpeed(reactiveAssistant)
            break
          case 'error':
            reactiveAssistant.error = p.message || '流式调用返回错误'
            break
        }
      },
      onError: (errMsg) => {
        reactiveAssistant.error = errMsg || '流式请求异常'
      },
      onClose: ({ aborted }) => {
        reactiveAssistant.aborted = Boolean(aborted)
        reactiveAssistant.streaming = false
        sending.value = false
        activeAbortController = null
        emit('completed', reactiveAssistant)
        scrollToBottom()
      }
    }
  )
}

const computeSpeed = (msg) => {
  const tokens = msg.usage?.completionTokens || 0
  const lat = msg.latencyMs || 0
  if (tokens > 0 && lat > 0) {
    msg.speedTps = ((tokens * 1000) / lat).toFixed(1)
  }
}

const stopStreaming = () => {
  if (activeAbortController) {
    activeAbortController.abort()
  }
}

const clearConversation = () => {
  messages.value = []
  pendingImages.value = []
}

const copyText = async (text) => {
  try {
    await navigator.clipboard.writeText(text || '')
    ElMessage.success('已复制到剪贴板')
  } catch (_) {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

const handleFeedback = async (msg, score) => {
  const next = msg.feedbackScore === score ? 0 : score
  try {
    await aiApi.submitFeedback({ logId: msg.logId, score: next })
    msg.feedbackScore = next
    ElMessage.success(next === 0 ? '已取消反馈' : '感谢反馈，已计入日志看板')
  } catch (_) {}
}

onBeforeUnmount(() => {
  stopStreaming()
})

defineExpose({
  clearConversation,
  stopStreaming
})
</script>

<style scoped>
.ai-chat-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 540px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  background: #ffffff;
  overflow: hidden;
}
.ai-chat-messages {
  flex: 1;
  overflow-y: auto;
  padding: 16px;
  background: #f8fafc;
}
.ai-chat-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 320px;
  text-align: center;
  color: #64748b;
  gap: 8px;
}
.empty-title {
  font-size: 16px;
  font-weight: 600;
  color: #1e293b;
}
.empty-sub {
  font-size: 13px;
  max-width: 460px;
}
.quick-prompts {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 8px;
  margin-top: 10px;
}
.chat-row {
  display: flex;
  gap: 10px;
  margin-bottom: 14px;
}
.chat-row.is-user {
  flex-direction: row-reverse;
}
.chat-avatar {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  background: #1d4ed8;
  color: #fff;
}
.chat-row.is-user .chat-avatar {
  background: #0d9488;
}
.chat-bubble {
  max-width: 82%;
  padding: 10px 14px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}
.chat-row.is-user .chat-bubble {
  background: #eff6ff;
  border-color: #bfdbfe;
}
.chat-role-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #64748b;
  margin-bottom: 6px;
}
.role-label {
  font-weight: 600;
  color: #334155;
}
.streaming-badge {
  color: #1d4ed8;
  font-size: 11px;
}
.aborted-badge {
  color: #d97706;
  font-size: 11px;
}
.msg-images {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
}
.msg-thumb {
  width: 88px;
  height: 68px;
  object-fit: cover;
  border-radius: 6px;
  border: 1px solid #cbd5e1;
}
.thinking-box {
  margin-bottom: 8px;
  border: 1px dashed #cbd5e1;
  border-radius: 6px;
  background: #f8fafc;
}
.thinking-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 6px 10px;
  cursor: pointer;
  font-size: 12px;
  color: #475569;
  user-select: none;
}
.thinking-title {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-weight: 500;
}
.thinking-toggle {
  color: #2563eb;
}
.thinking-body {
  margin: 0;
  padding: 6px 10px 10px;
  border-top: 1px dashed #e2e8f0;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 12px;
  line-height: 1.55;
  color: #475569;
  font-family: inherit;
  max-height: 240px;
  overflow-y: auto;
}
.tool-events-box {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 6px;
}
.tool-event-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #475569;
}
.msg-content {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: inherit;
  font-size: 13.5px;
  line-height: 1.65;
  color: #0f172a;
}
.msg-placeholder {
  font-size: 13px;
  color: #94a3b8;
}
.msg-warnings {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}
.msg-meta-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
  padding-top: 6px;
  border-top: 1px solid #f1f5f9;
  font-size: 11.5px;
  color: #64748b;
}
.meta-metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.meta-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}
.ai-chat-composer {
  padding: 10px 14px;
  border-top: 1px solid #e2e8f0;
  background: #ffffff;
}
.pending-images {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}
.pending-img-item {
  position: relative;
  width: 64px;
  height: 64px;
}
.pending-img-item img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: 6px;
  border: 1px solid #cbd5e1;
}
.img-remove {
  position: absolute;
  top: -6px;
  right: -6px;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: #ef4444;
  border: 1.5px solid #ffffff;
  color: #ffffff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 2px 6px rgba(15, 23, 42, 0.25);
  cursor: pointer;
  transition: background-color 0.15s ease, transform 0.15s ease;
}
.img-remove:hover {
  background: #dc2626;
  transform: scale(1.06);
}
.composer-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 8px;
  flex-wrap: wrap;
  gap: 8px;
}
.composer-left {
  display: flex;
  align-items: center;
  gap: 10px;
}
.composer-tip {
  font-size: 12px;
  color: #94a3b8;
}
.composer-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
@media (max-width: 640px) {
  .ai-chat-panel {
    min-height: 440px;
  }
  .ai-chat-messages {
    padding: 10px;
  }
  .chat-bubble {
    max-width: 90%;
    padding: 9px 11px;
  }
  .composer-tip {
    display: none;
  }
  .composer-toolbar {
    gap: 6px;
  }
}
</style>
