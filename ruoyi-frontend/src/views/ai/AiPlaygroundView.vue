<template>
  <div class="playground-layout">
    <!-- 左侧参数面板 -->
    <el-card shadow="never" class="pg-sidebar">
      <template #header>
        <div class="pg-side-header">
          <span>调测参数</span>
          <el-button size="small" link type="primary" @click="toolsDrawerVisible = true">
            SPI 工具 ({{ registeredTools.length }})
          </el-button>
        </div>
      </template>

      <el-form label-position="top" size="small">
        <el-form-item label="调测模式">
          <el-radio-group v-model="mode" style="width: 100%">
            <el-radio-button label="MODEL" style="width: 50%">按单个模型</el-radio-button>
            <el-radio-button label="SCENE" style="width: 50%">按业务场景</el-radio-button>
          </el-radio-group>
        </el-form-item>

        <el-form-item v-if="mode === 'SCENE'" label="选择业务场景">
          <el-select v-model="selectedSceneCode" filterable placeholder="选择场景自动加载 Prompt" style="width: 100%" @change="onSceneChange">
            <el-option
              v-for="s in scenes"
              :key="s.sceneCode"
              :label="`${s.sceneName} (${s.sceneCode})`"
              :value="s.sceneCode"
            />
          </el-select>
          <div v-if="currentScene" class="side-hint">
            绑定模型：<b>{{ currentScene.effectiveModelId || '未配置' }}</b>
            <span v-if="currentScene.hasLockedSchema"> · 已自动附加系统锁定输出格式</span>
          </div>
        </el-form-item>

        <el-form-item :label="mode === 'SCENE' ? '覆盖模型（留空走场景配置）' : '选择模型'">
          <el-select v-model="selectedModelId" clearable filterable placeholder="选择要测试的模型" style="width: 100%" @change="onModelChange">
            <el-option
              v-for="m in models"
              :key="m.modelId"
              :label="`${m.modelId}${!m.enabled ? ' [停用]' : ''}`"
              :value="m.modelId"
            />
          </el-select>
        </el-form-item>

        <el-divider content-position="left">思考与采样临时覆盖</el-divider>
        <el-form-item label="传输模式">
          <el-switch v-model="streamMode" active-text="SSE 流式" inactive-text="同步 JSON" />
        </el-form-item>
        <el-form-item label="深度思考 (Thinking)">
          <div style="display: flex; align-items: center; gap: 8px; width: 100%">
            <el-switch v-model="thinkingEnabled" />
            <el-select v-if="thinkingEnabled" v-model="reasoningEffort" style="flex: 1">
              <el-option v-for="o in AI_REASONING_EFFORT_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </div>
        </el-form-item>
        <el-form-item label="JSON 结构化输出">
          <el-switch v-model="jsonMode" active-text="开启" inactive-text="关闭" />
        </el-form-item>
        <el-form-item label="Temperature / Max Tokens">
          <div style="display: flex; gap: 8px; width: 100%">
            <el-input-number v-model="temperature" :min="0" :max="2" :step="0.1" :precision="2" style="width: 48%" />
            <el-input-number v-model="maxOutputTokens" :min="128" :max="128000" :step="512" style="width: 52%" />
          </div>
        </el-form-item>
        <el-form-item label="System Prompt（临时试调）">
          <el-input
            v-model="systemPromptOverride"
            type="textarea"
            :rows="5"
            placeholder="留空则使用所选场景默认 Prompt 或无系统提示词"
          />
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 右侧流式对话台（复用公共 AiChatStreamPanel 积木） -->
    <div class="pg-main">
      <AiChatStreamPanel
        ref="chatPanelRef"
        :build-request="buildRequestPayload"
        :stream-mode="streamMode"
        :allow-images="true"
        @inspect-request="openInspectRequest"
      />
    </div>

    <!-- 请求体 JSON 排障抽屉 -->
    <el-drawer v-model="inspectVisible" title="实际发往网关的请求体 JSON（已脱敏）" size="540px">
      <div class="inspect-note">说明：已自动省略长图片 Base64 数据且不含明文网关 Key，可用于核对 Magpie 收到的思考字段与消息格式。</div>
      <pre class="inspect-pre">{{ inspectJsonText }}</pre>
    </el-drawer>

    <!-- 已注册业务 SPI 工具抽屉 -->
    <el-drawer v-model="toolsDrawerVisible" title="已注册业务工具 SPI（未来业务智能助手扩展口）" size="520px">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="业务模块只需实现 com.ruoyi.ai.spi.AiTool 并标注 @Component，即可在此自动发现并供未来智能助手调用，AI 模块保持零反向依赖。"
        style="margin-bottom: 12px"
      />
      <el-empty v-if="registeredTools.length === 0" description="阶段一尚未挂载业务工具，后续阶段由负荷/光储/收资/路灯模块自主注册" />
      <el-table v-else :data="registeredTools" size="small" border>
        <el-table-column prop="name" label="工具名" width="160" />
        <el-table-column prop="domain" label="业务域" width="90" />
        <el-table-column prop="accessMode" label="模式" width="110" />
        <el-table-column prop="description" label="描述" show-overflow-tooltip />
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { aiApi } from '@/api/ai'
import { AI_REASONING_EFFORT_OPTIONS } from '@/utils/aiConfigUtils'
import AiChatStreamPanel from '@/components/ai/AiChatStreamPanel.vue'

const route = useRoute()

const mode = ref('MODEL')
const models = ref([])
const scenes = ref([])
const registeredTools = ref([])

const selectedModelId = ref('')
const selectedSceneCode = ref('')
const streamMode = ref(true)
const thinkingEnabled = ref(false)
const reasoningEffort = ref('medium')
const jsonMode = ref(false)
const temperature = ref(0.3)
const maxOutputTokens = ref(4096)
const systemPromptOverride = ref('')

const inspectVisible = ref(false)
const inspectJsonText = ref('')
const toolsDrawerVisible = ref(false)
const chatPanelRef = ref(null)

const currentScene = computed(() => scenes.value.find((s) => s.sceneCode === selectedSceneCode.value) || null)

const onModelChange = (mid) => {
  const m = models.value.find((i) => i.modelId === mid)
  if (!m) return
  thinkingEnabled.value = Boolean(m.thinkingEnabled)
  reasoningEffort.value = m.reasoningEffort || 'medium'
  temperature.value = m.temperature ?? 0.3
  maxOutputTokens.value = m.maxOutputTokens ?? 4096
  streamMode.value = m.streamEnabled !== false
}

const onSceneChange = (code) => {
  const s = scenes.value.find((i) => i.sceneCode === code)
  if (!s) return
  const eff = s.effectivePreview || {}
  thinkingEnabled.value = Boolean(eff.thinkingEnabled)
  reasoningEffort.value = eff.reasoningEffort || 'medium'
  jsonMode.value = Boolean(eff.jsonMode)
  temperature.value = eff.temperature ?? 0.3
  maxOutputTokens.value = eff.maxOutputTokens ?? 4096
  streamMode.value = eff.streamEnabled !== false
  systemPromptOverride.value = s.promptInstruction || ''
}

const buildRequestPayload = (apiMessages) => {
  const sceneCode = mode.value === 'SCENE' ? selectedSceneCode.value : 'PLAYGROUND'
  const modelId = selectedModelId.value || (mode.value === 'SCENE' ? currentScene.value?.effectiveModelId : '')
  if (!modelId && mode.value === 'MODEL') {
    throw new Error('请先在左侧选择一个模型')
  }
  return {
    sceneCode,
    modelId: selectedModelId.value || undefined,
    systemPromptOverride: systemPromptOverride.value.trim() || undefined,
    messages: apiMessages,
    thinkingEnabled: thinkingEnabled.value,
    reasoningEffort: thinkingEnabled.value ? reasoningEffort.value : 'none',
    temperature: temperature.value,
    maxOutputTokens: maxOutputTokens.value,
    jsonMode: jsonMode.value,
    stream: streamMode.value
  }
}

const openInspectRequest = (previewObj) => {
  inspectJsonText.value = JSON.stringify(previewObj, null, 2)
  inspectVisible.value = true
}

onMounted(async () => {
  const [mRes, sRes, tRes] = await Promise.all([
    aiApi.listModels(),
    aiApi.listScenes(),
    aiApi.listRegisteredTools().catch(() => ({ data: { tools: [] } }))
  ])
  models.value = Array.isArray(mRes?.data) ? mRes.data : []
  scenes.value = Array.isArray(sRes?.data) ? sRes.data : []
  registeredTools.value = Array.isArray(tRes?.data?.tools) ? tRes.data.tools : []

  const qScene = String(route.query.scene || '').trim()
  const qModel = String(route.query.model || '').trim()
  if (qScene && scenes.value.some((s) => s.sceneCode === qScene)) {
    mode.value = 'SCENE'
    selectedSceneCode.value = qScene
    onSceneChange(qScene)
  } else if (qModel) {
    mode.value = 'MODEL'
    selectedModelId.value = qModel
    onModelChange(qModel)
  } else if (models.value.length > 0) {
    const firstActive = models.value.find((m) => m.enabled) || models.value[0]
    selectedModelId.value = firstActive.modelId
    onModelChange(firstActive.modelId)
  }
})
</script>

<style scoped>
.playground-layout {
  display: grid;
  grid-template-columns: 320px 1fr;
  gap: 14px;
  height: calc(100vh - 116px);
  min-height: 580px;
}
.pg-sidebar {
  overflow-y: auto;
}
.pg-side-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
}
.pg-main {
  min-width: 0;
  height: 100%;
}
.side-hint {
  font-size: 11.5px;
  color: #64748b;
  margin-top: 4px;
  line-height: 1.45;
}
.inspect-note {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 10px;
}
.inspect-pre {
  margin: 0;
  padding: 12px;
  border-radius: 8px;
  background: #f1f5f9;
  border: 1px solid #cbd5e1;
  color: #1e293b;
  font-size: 12px;
  line-height: 1.5;
  overflow-x: auto;
  white-space: pre-wrap;
  word-break: break-word;
}
@media (max-width: 960px) {
  .playground-layout {
    grid-template-columns: 1fr;
    height: auto;
  }
}
</style>
