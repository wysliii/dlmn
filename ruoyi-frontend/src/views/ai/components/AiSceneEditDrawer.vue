<template>
  <el-drawer
    v-model="visible"
    :title="`场景配置 · ${scene?.sceneName || ''}`"
    size="720px"
    destroy-on-close
  >
    <template v-if="scene">
      <el-alert
        v-if="scene.modelHealth && scene.modelHealth !== 'OK'"
        type="warning"
        :title="scene.modelHealthMessage"
        :closable="false"
        show-icon
        style="margin-bottom: 14px"
      />

      <el-form :model="form" label-width="124px" size="small">
        <el-divider content-position="left">路由与降级模型</el-divider>
        <el-form-item label="场景启停">
          <el-switch v-model="form.enabled" :disabled="!canEdit" active-text="启用" inactive-text="停用" />
          <span class="hint">仅当全局开关与本场景均启用时，对应业务页面才会显示 AI 按钮</span>
        </el-form-item>
        <el-form-item label="指定主模型">
          <el-select
            v-model="form.modelId"
            clearable
            filterable
            :disabled="!canEdit"
            placeholder="留空则继承全局默认模型槽位"
            style="width: 100%"
          >
            <el-option
              v-for="m in models"
              :key="m.modelId"
              :label="`${m.modelId}${m.syncStatus === 'MISSING' ? ' [已下线]' : ''}${!m.enabled ? ' [停用]' : ''}`"
              :value="m.modelId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="备用降级模型">
          <el-select
            v-model="form.fallbackModelId"
            clearable
            filterable
            :disabled="!canEdit"
            placeholder="可选：主模型失败/超时时自动切换的备用模型"
            style="width: 100%"
          >
            <el-option
              v-for="m in models"
              :key="m.modelId"
              :label="m.modelId"
              :value="m.modelId"
              :disabled="!m.enabled"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="出站文本脱敏">
          <el-radio-group v-model="form.desensitizeMode" :disabled="!canEdit">
            <el-radio-button label="INHERIT">继承全局</el-radio-button>
            <el-radio-button label="ON">强制开启</el-radio-button>
            <el-radio-button label="OFF">本场景关闭</el-radio-button>
          </el-radio-group>
        </el-form-item>

        <el-divider content-position="left">场景级参数覆盖（留空继承模型默认）</el-divider>
        <el-form-item label="思考模式覆盖">
          <el-radio-group v-model="form.thinkingMode" :disabled="!canEdit">
            <el-radio-button label="INHERIT">继承模型</el-radio-button>
            <el-radio-button label="ON">强制开启</el-radio-button>
            <el-radio-button label="OFF">强制关闭</el-radio-button>
          </el-radio-group>
          <el-select
            v-if="form.thinkingMode === 'ON'"
            v-model="form.reasoningEffort"
            clearable
            :disabled="!canEdit"
            placeholder="思考强度"
            style="width: 140px; margin-left: 10px"
          >
            <el-option v-for="o in AI_REASONING_EFFORT_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="温度 / 最大输出">
          <div style="display: flex; gap: 10px; width: 100%">
            <el-input-number
              v-model="form.temperature"
              :min="0"
              :max="2"
              :step="0.05"
              :precision="2"
              :disabled="!canEdit"
              placeholder="继承模型"
              style="width: 50%"
            />
            <el-input-number
              v-model="form.maxOutputTokens"
              :min="128"
              :max="256000"
              :step="512"
              :disabled="!canEdit"
              placeholder="继承模型"
              style="width: 50%"
            />
          </div>
        </el-form-item>

        <!-- 三层合并最终生效配置预览 -->
        <el-divider content-position="left">当前最终生效配置预览（全局 → 模型 → 场景）</el-divider>
        <div class="effective-grid">
          <div class="eff-item">
            <span class="eff-k">生效模型</span>
            <span class="eff-v">{{ scene.effectiveModelId || '未指定' }}</span>
            <el-tag size="small" type="info">{{ formatParamSourceLabel(scene.modelSource) }}</el-tag>
          </div>
          <div class="eff-item">
            <span class="eff-k">Temperature</span>
            <span class="eff-v">{{ scene.effectivePreview?.temperature ?? '-' }}</span>
            <el-tag size="small" type="info">{{ formatParamSourceLabel(scene.effectivePreview?.sources?.temperature) }}</el-tag>
          </div>
          <div class="eff-item">
            <span class="eff-k">深度思考</span>
            <span class="eff-v">{{ scene.effectivePreview?.thinkingEnabled ? `开启 (${scene.effectivePreview?.reasoningEffort})` : '关闭' }}</span>
            <el-tag size="small" type="info">{{ formatParamSourceLabel(scene.effectivePreview?.sources?.thinkingEnabled) }}</el-tag>
          </div>
          <div class="eff-item">
            <span class="eff-k">最大输出 / JSON</span>
            <span class="eff-v">{{ scene.effectivePreview?.maxOutputTokens }} / {{ scene.effectivePreview?.jsonMode ? '强制 JSON' : '自由文本' }}</span>
            <el-tag size="small" type="info">{{ formatParamSourceLabel(scene.effectivePreview?.sources?.jsonMode) }}</el-tag>
          </div>
        </div>

        <!-- 两段式 Prompt 编辑器 -->
        <el-divider content-position="left">
          两段式 Prompt 管理（当前 v{{ scene.promptVersion }}）
        </el-divider>
        <el-form-item label="① 业务指令（可编辑）">
          <el-input
            v-model="form.promptInstruction"
            type="textarea"
            :rows="7"
            :disabled="!canEdit"
            placeholder="填写面向本业务场景的专业角色说明与抽取/撰写要求"
          />
          <div class="prompt-actions" v-if="canEdit">
            <el-button size="small" link type="warning" @click="handleResetDefault">恢复系统默认指令</el-button>
          </div>
        </el-form-item>

        <el-form-item v-if="scene.hasLockedSchema" label="② 输出格式（系统锁定）">
          <div class="locked-schema-box">
            <div class="locked-badge">
              <el-tag size="small" type="info" effect="plain">代码解析器锁定 · 只读</el-tag>
              <span>后端拼装系统提示词时强制附加在末尾，防止误改 JSON 字段名导致业务解析失败</span>
            </div>
            <pre class="locked-pre">{{ scene.outputSchemaPrompt }}</pre>
          </div>
        </el-form-item>

        <!-- 最近 10 版历史与一键回滚 -->
        <el-form-item v-if="scene.promptHistory && scene.promptHistory.length > 0" label="历史版本回滚">
          <div class="history-list">
            <div v-for="h in scene.promptHistory" :key="h.version" class="history-row">
              <div class="history-meta">
                <el-tag size="small">v{{ h.version }}</el-tag>
                <span>{{ h.savedAt }} · {{ h.updateBy || 'admin' }}</span>
              </div>
              <div class="history-snippet">{{ (h.promptInstruction || '').slice(0, 80) }}...</div>
              <el-button
                v-if="canEdit"
                size="small"
                link
                type="primary"
                @click="handleRollback(h.version)"
              >
                回滚至此版
              </el-button>
            </div>
          </div>
        </el-form-item>
      </el-form>
    </template>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
      <el-button v-if="canEdit" type="primary" :loading="saving" @click="handleSave">保存场景配置</el-button>
    </template>
  </el-drawer>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { aiApi } from '@/api/ai'
import { AI_REASONING_EFFORT_OPTIONS, formatParamSourceLabel } from '@/utils/aiConfigUtils'

const props = defineProps({
  models: { type: Array, default: () => [] },
  canEdit: { type: Boolean, default: false }
})

const emit = defineEmits(['saved'])

const visible = ref(false)
const saving = ref(false)
const scene = ref(null)
const form = ref({
  enabled: false,
  modelId: '',
  fallbackModelId: '',
  desensitizeMode: 'INHERIT',
  thinkingMode: 'INHERIT',
  reasoningEffort: '',
  temperature: undefined,
  maxOutputTokens: undefined,
  promptInstruction: ''
})

const hydrateForm = (s) => {
  scene.value = s
  const ov = s.overrideParams || {}
  form.value = {
    enabled: Boolean(s.enabled),
    modelId: s.modelId || '',
    fallbackModelId: s.fallbackModelId || '',
    desensitizeMode: s.desensitizeEnabled === null || s.desensitizeEnabled === undefined ? 'INHERIT' : (s.desensitizeEnabled ? 'ON' : 'OFF'),
    thinkingMode: ov.thinkingEnabled === undefined || ov.thinkingEnabled === null ? 'INHERIT' : (ov.thinkingEnabled ? 'ON' : 'OFF'),
    reasoningEffort: ov.reasoningEffort || '',
    temperature: ov.temperature !== undefined && ov.temperature !== null ? Number(ov.temperature) : undefined,
    maxOutputTokens: ov.maxOutputTokens !== undefined && ov.maxOutputTokens !== null ? Number(ov.maxOutputTokens) : undefined,
    promptInstruction: s.promptInstruction || ''
  }
}

const open = (sceneRow) => {
  hydrateForm(sceneRow)
  visible.value = true
}

const handleSave = async () => {
  if (!scene.value) return
  const overrideParams = { ...(scene.value.overrideParams || {}) }
  if (form.value.thinkingMode === 'INHERIT') {
    delete overrideParams.thinkingEnabled
    delete overrideParams.reasoningEffort
  } else {
    overrideParams.thinkingEnabled = form.value.thinkingMode === 'ON'
    if (form.value.thinkingMode === 'ON' && form.value.reasoningEffort) {
      overrideParams.reasoningEffort = form.value.reasoningEffort
    } else {
      delete overrideParams.reasoningEffort
    }
  }
  if (form.value.temperature !== undefined && form.value.temperature !== null) {
    overrideParams.temperature = form.value.temperature
  } else {
    delete overrideParams.temperature
  }
  if (form.value.maxOutputTokens !== undefined && form.value.maxOutputTokens !== null) {
    overrideParams.maxOutputTokens = form.value.maxOutputTokens
  } else {
    delete overrideParams.maxOutputTokens
  }

  saving.value = true
  try {
    const res = await aiApi.updateScene(scene.value.sceneCode, {
      enabled: form.value.enabled,
      modelId: form.value.modelId || '',
      fallbackModelId: form.value.fallbackModelId || '',
      desensitizeEnabled: form.value.desensitizeMode === 'INHERIT' ? null : (form.value.desensitizeMode === 'ON'),
      overrideParams,
      promptInstruction: form.value.promptInstruction
    })
    hydrateForm(res?.data || scene.value)
    ElMessage.success('场景配置已保存')
    emit('saved')
  } finally {
    saving.value = false
  }
}

const handleResetDefault = async () => {
  if (!scene.value) return
  await ElMessageBox.confirm('确认将业务指令恢复为系统默认版本？（当前版本会自动存入历史可回滚）', '恢复默认确认', {
    type: 'warning'
  })
  const res = await aiApi.resetScenePrompt(scene.value.sceneCode)
  hydrateForm(res?.data || scene.value)
  ElMessage.success('已恢复系统默认指令')
  emit('saved')
}

const handleRollback = async (ver) => {
  if (!scene.value) return
  await ElMessageBox.confirm(`确认回滚业务指令至历史版本 v${ver}？`, '版本回滚', { type: 'info' })
  const res = await aiApi.rollbackScenePrompt(scene.value.sceneCode, ver)
  hydrateForm(res?.data || scene.value)
  ElMessage.success(`已回滚至 v${ver}`)
  emit('saved')
}

defineExpose({ open })
</script>

<style scoped>
.hint {
  font-size: 12px;
  color: #94a3b8;
  margin-left: 8px;
}
.effective-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 8px;
  margin-bottom: 12px;
}
.eff-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px;
  border-radius: 6px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  font-size: 12px;
}
.eff-k {
  color: #64748b;
}
.eff-v {
  font-weight: 600;
  color: #0f172a;
}
.prompt-actions {
  margin-top: 4px;
}
.locked-schema-box {
  width: 100%;
  border: 1px solid #cbd5e1;
  background: #f8fafc;
  border-radius: 8px;
  padding: 8px 10px;
}
.locked-badge {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 11.5px;
  color: #475569;
  margin-bottom: 6px;
}
.locked-pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 12px;
  line-height: 1.5;
  color: #1e293b;
}
.history-list {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 200px;
  overflow-y: auto;
}
.history-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 8px;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  background: #f8fafc;
  font-size: 12px;
}
.history-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
  color: #475569;
}
.history-snippet {
  flex: 1;
  color: #64748b;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
@media (max-width: 640px) {
  .effective-grid {
    grid-template-columns: 1fr;
  }
  .history-row {
    flex-wrap: wrap;
  }
}
</style>
