<template>
  <el-drawer
    v-model="visible"
    :title="isCreate ? '手工新增模型' : `模型参数配置 · ${form.modelId}`"
    size="620px"
    destroy-on-close
  >
    <el-form ref="formRef" :model="form" label-width="128px" size="small">
      <el-divider content-position="left">基础信息与能力标签</el-divider>
      <el-form-item label="模型 ID" required>
        <el-input
          v-model="form.modelId"
          :disabled="!isCreate"
          placeholder="填写 Magpie 中的模型 ID 或路由组名，如 gpt-4o / deepseek-r1"
        />
      </el-form-item>
      <el-form-item label="展示名称">
        <el-input v-model="form.displayName" placeholder="留空则与模型 ID 一致" />
      </el-form-item>
      <el-form-item label="厂商标识 / 主类型">
        <div class="pair-row">
          <el-select v-model="form.providerHint" class="pair-col-sm">
            <el-option label="OpenAI" value="openai" />
            <el-option label="Anthropic" value="anthropic" />
            <el-option label="Google Gemini" value="google" />
            <el-option label="DeepSeek" value="deepseek" />
            <el-option label="Qwen 通义" value="qwen" />
            <el-option label="GLM 智谱" value="glm" />
            <el-option label="Kimi 月之暗面" value="kimi" />
            <el-option label="本地模型 (vLLM/Ollama)" value="local" />
            <el-option label="自定义 / 路由组" value="custom" />
          </el-select>
          <el-select v-model="form.modelType" class="pair-col-lg">
            <el-option
              v-for="opt in AI_MODEL_TYPE_OPTIONS"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
        </div>
      </el-form-item>
      <el-form-item label="能力标签">
        <el-checkbox-group v-model="form.capabilities">
          <el-checkbox
            v-for="cap in AI_CAPABILITY_OPTIONS"
            :key="cap.value"
            :label="cap.value"
          >
            {{ cap.label }}
          </el-checkbox>
        </el-checkbox-group>
      </el-form-item>
      <el-form-item label="锁定能力标签">
        <el-switch v-model="form.capabilityLocked" />
        <span class="field-hint">开启后，专项能力探针实测结果不会自动覆盖你手工勾选的标签</span>
      </el-form-item>
      <el-form-item label="启用状态 / 排序">
        <div class="switch-order-row">
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" :step="10" />
        </div>
      </el-form-item>

      <el-divider content-position="left">思考模式（Thinking / Reasoning）</el-divider>
      <el-form-item label="默认开启思考">
        <el-switch v-model="form.thinkingEnabled" />
      </el-form-item>
      <el-form-item label="思考参数适配">
        <el-select v-model="form.thinkingAdapter" style="width: 100%">
          <el-option
            v-for="opt in AI_THINKING_ADAPTER_OPTIONS"
            :key="opt.value"
            :label="opt.label"
            :value="opt.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="思考强度">
        <el-select v-model="form.reasoningEffort" style="width: 100%">
          <el-option
            v-for="opt in AI_REASONING_EFFORT_OPTIONS"
            :key="opt.value"
            :label="opt.label"
            :value="opt.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="思考预算 Tokens">
        <el-input-number
          v-model="form.thinkingBudgetTokens"
          :min="0"
          :max="128000"
          :step="512"
          placeholder="留空按模型默认"
          style="width: 220px; max-width: 100%"
        />
        <span class="field-hint">仅在 DEEPSEEK_QWEN 等支持预算字段的适配器下发送（0 或留空忽略）</span>
      </el-form-item>

      <el-divider content-position="left">上下文与采样参数</el-divider>
      <el-form-item label="上下文 / 最大输出">
        <div class="pair-row">
          <el-input-number v-model="form.contextWindow" :min="1024" :max="4000000" :step="4096" class="pair-col-half" />
          <el-input-number v-model="form.maxOutputTokens" :min="64" :max="256000" :step="512" class="pair-col-half" />
        </div>
      </el-form-item>
      <el-form-item label="Temperature / Top-P">
        <div class="pair-row">
          <el-input-number v-model="form.temperature" :min="0" :max="2" :step="0.1" :precision="2" class="pair-col-half" />
          <el-input-number v-model="form.topP" :min="0" :max="1" :step="0.05" :precision="2" placeholder="可选" class="pair-col-half" />
        </div>
      </el-form-item>
      <el-form-item label="支持流式输出">
        <el-switch v-model="form.streamEnabled" />
      </el-form-item>
      <el-form-item label="自定义端点路径">
        <el-input v-model="form.customEndpointPath" placeholder="留空默认 /chat/completions" />
      </el-form-item>
      <el-form-item label="extra_body JSON">
        <el-input
          v-model="form.extraBodyJson"
          type="textarea"
          :rows="3"
          placeholder='可选扩展参数 JSON，如 {"seed": 42}，将深度合并进请求体'
        />
        <div v-if="extraBodyError" class="json-err">{{ extraBodyError }}</div>
      </el-form-item>
      <el-form-item label="模型级自定义头">
        <div style="width: 100%">
          <div v-if="existingHeaderCount > 0 && !modifyHeaders" class="field-hint" style="margin-bottom: 6px">
            已加密保存 {{ existingHeaderCount }} 个自定义请求头
            <el-button size="small" link type="primary" @click="modifyHeaders = true">重新设置</el-button>
          </div>
          <template v-if="modifyHeaders || existingHeaderCount === 0">
            <div v-for="(h, idx) in customHeadersList" :key="idx" class="header-row">
              <el-input v-model="h.key" placeholder="Header Key" class="hdr-key-input" />
              <el-input v-model="h.value" type="password" show-password placeholder="Header Value" class="hdr-val-input" />
              <el-button size="small" link type="danger" @click="customHeadersList.splice(idx, 1)">删</el-button>
            </div>
            <el-button size="small" plain @click="customHeadersList.push({ key: '', value: '' })">+ 添加请求头</el-button>
          </template>
        </div>
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" />
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
    </template>
  </el-drawer>
</template>

<script setup>
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { aiApi } from '@/api/ai'
import {
  AI_MODEL_TYPE_OPTIONS,
  AI_CAPABILITY_OPTIONS,
  AI_THINKING_ADAPTER_OPTIONS,
  AI_REASONING_EFFORT_OPTIONS,
  validateJsonObjectString
} from '@/utils/aiConfigUtils'

const emit = defineEmits(['saved'])

const visible = ref(false)
const isCreate = ref(false)
const saving = ref(false)
const editingId = ref(null)
const existingHeaderCount = ref(0)
const modifyHeaders = ref(false)
const customHeadersList = ref([])

const defaultForm = () => ({
  modelId: '',
  displayName: '',
  providerHint: 'custom',
  modelType: 'CHAT',
  capabilities: ['TEXT', 'JSON_MODE'],
  capabilityLocked: false,
  enabled: true,
  sortOrder: 100,
  customEndpointPath: '',
  contextWindow: 128000,
  maxOutputTokens: 4096,
  thinkingEnabled: false,
  thinkingAdapter: 'AUTO',
  reasoningEffort: 'medium',
  thinkingBudgetTokens: undefined,
  temperature: 0.3,
  topP: undefined,
  streamEnabled: true,
  extraBodyJson: '',
  remark: ''
})

const form = ref(defaultForm())

const extraBodyError = computed(() => validateJsonObjectString(form.value.extraBodyJson).error)

const openCreate = () => {
  isCreate.value = true
  editingId.value = null
  form.value = defaultForm()
  existingHeaderCount.value = 0
  modifyHeaders.value = true
  customHeadersList.value = []
  visible.value = true
}

const openEdit = (row) => {
  isCreate.value = false
  editingId.value = row.id
  form.value = {
    modelId: row.modelId || '',
    displayName: row.displayName || '',
    providerHint: row.providerHint || 'custom',
    modelType: row.modelType || 'CHAT',
    capabilities: Array.isArray(row.capabilities) ? row.capabilities.slice() : ['TEXT'],
    capabilityLocked: Boolean(row.capabilityLocked),
    enabled: Boolean(row.enabled),
    sortOrder: row.sortOrder ?? 100,
    customEndpointPath: row.customEndpointPath || '',
    contextWindow: row.contextWindow ?? 128000,
    maxOutputTokens: row.maxOutputTokens ?? 4096,
    thinkingEnabled: Boolean(row.thinkingEnabled),
    thinkingAdapter: row.thinkingAdapter || 'AUTO',
    reasoningEffort: row.reasoningEffort || 'medium',
    thinkingBudgetTokens: row.thinkingBudgetTokens ?? undefined,
    temperature: row.temperature ?? 0.3,
    topP: row.topP ?? undefined,
    streamEnabled: row.streamEnabled !== false,
    extraBodyJson: row.extraBodyJson || '',
    remark: row.remark || ''
  }
  existingHeaderCount.value = Array.isArray(row.customHeadersMasked) ? row.customHeadersMasked.length : 0
  modifyHeaders.value = false
  customHeadersList.value = []
  visible.value = true
}

const handleSave = async () => {
  if (!form.value.modelId.trim()) {
    ElMessage.warning('请填写模型 ID')
    return
  }
  if (extraBodyError.value) {
    ElMessage.warning(extraBodyError.value)
    return
  }
  const payload = {
    ...form.value,
    thinkingBudgetTokens: form.value.thinkingBudgetTokens > 0 ? form.value.thinkingBudgetTokens : null,
    topP: form.value.topP ?? null
  }
  if (modifyHeaders.value) {
    payload.customHeaders = customHeadersList.value.filter((h) => h.key && h.key.trim())
  }

  saving.value = true
  try {
    if (isCreate.value) {
      await aiApi.createModel(payload)
      ElMessage.success('模型已新增')
    } else {
      await aiApi.updateModel(editingId.value, payload)
      ElMessage.success('模型配置已更新')
    }
    visible.value = false
    emit('saved')
  } finally {
    saving.value = false
  }
}

defineExpose({ openCreate, openEdit })
</script>

<style scoped>
.field-hint {
  font-size: 12px;
  color: #64748b;
  margin-left: 8px;
}
.json-err {
  color: #ef4444;
  font-size: 12px;
  margin-top: 4px;
}
.pair-row {
  display: flex;
  gap: 8px;
  width: 100%;
}
.pair-col-sm {
  width: 45%;
}
.pair-col-lg {
  width: 55%;
}
.pair-col-half {
  width: 50%;
}
.switch-order-row {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.header-row {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 6px;
}
.hdr-key-input {
  width: 44%;
}
.hdr-val-input {
  width: 46%;
}

@media (max-width: 640px) {
  .field-hint {
    display: block;
    margin-left: 0;
    margin-top: 4px;
    line-height: 1.45;
  }
  .pair-row,
  .header-row {
    flex-wrap: wrap;
  }
  .pair-col-sm,
  .pair-col-lg,
  .pair-col-half {
    width: 100%;
    flex: 1 1 100%;
  }
  .hdr-key-input,
  .hdr-val-input {
    width: auto;
    flex: 1 1 130px;
  }
}
</style>
