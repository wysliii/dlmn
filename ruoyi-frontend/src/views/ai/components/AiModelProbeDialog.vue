<template>
  <el-dialog
    v-model="visible"
    :title="`专项能力探针 · ${targetModel?.modelId || ''}`"
    width="700px"
    destroy-on-close
  >
    <div class="probe-tip">
      选择需要实测的能力项。未锁定能力标签的模型，测试完成后将自动根据实测结果更新能力标签。
    </div>

    <el-checkbox-group v-model="selectedProbes" class="probe-checks">
      <div v-for="opt in AI_PROBE_OPTIONS" :key="opt.value" class="probe-option-item">
        <el-checkbox :label="opt.value">
          <span class="opt-title">{{ opt.label }}</span>
        </el-checkbox>
        <span class="opt-desc">{{ opt.desc }}</span>
      </div>
    </el-checkbox-group>

    <div v-if="selectedProbes.includes('VISION')" class="vision-upload-row">
      <span class="vision-label">可选自定义测试图（留空使用内置数字测试图）：</span>
      <input ref="fileRef" type="file" accept="image/*" style="display: none" @change="handlePickImg" />
      <el-button size="small" plain @click="fileRef?.click()">选择图片</el-button>
      <el-button v-if="customImageBase64" size="small" link type="danger" @click="customImageBase64 = ''">清除</el-button>
      <img v-if="customImageBase64" :src="customImageBase64" class="probe-img-preview" alt="probe" />
    </div>

    <div v-if="result" class="probe-results">
      <el-alert
        :type="result.overallStatus === 'SUCCESS' ? 'success' : (result.overallStatus === 'PARTIAL' ? 'warning' : 'error')"
        :title="`${result.summary}${result.ttftMs != null ? ` · 首字延迟 TTFT ${formatMs(result.ttftMs)}` : ''}`"
        :closable="false"
        show-icon
        style="margin-bottom: 12px"
      />
      <el-table :data="probeResultRows" size="small" border>
        <el-table-column prop="capability" label="探针项" width="110" />
        <el-table-column label="结果" width="84" align="center">
          <template #default="{ row }">
            <el-tag :type="row.ok ? 'success' : 'danger'" size="small">{{ row.ok ? '通过' : '未通过' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="延迟" width="120">
          <template #default="{ row }">
            <span v-if="row.ttftMs != null">TTFT {{ formatMs(row.ttftMs) }} / </span>
            {{ formatMs(row.latencyMs) }}
          </template>
        </el-table-column>
        <el-table-column prop="message" label="结论与响应摘要" show-overflow-tooltip>
          <template #default="{ row }">
            <div>{{ row.message }}</div>
            <div v-if="row.preview" class="probe-preview">返回：{{ row.preview }}</div>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
      <el-button
        type="primary"
        :loading="running"
        :disabled="selectedProbes.length === 0"
        @click="runProbes"
      >
        开始执行探针
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { aiApi } from '@/api/ai'
import { AI_PROBE_OPTIONS, formatMs } from '@/utils/aiConfigUtils'

const emit = defineEmits(['probed'])

const visible = ref(false)
const running = ref(false)
const targetModel = ref(null)
const selectedProbes = ref(['TEXT'])
const customImageBase64 = ref('')
const result = ref(null)
const fileRef = ref(null)

const probeResultRows = computed(() => {
  if (!result.value || !result.value.probes) return []
  return Object.entries(result.value.probes).map(([cap, detail]) => ({
    capability: cap,
    ...(detail || {})
  }))
})

const open = (modelRow) => {
  targetModel.value = modelRow
  result.value = null
  customImageBase64.value = ''
  if (modelRow?.modelType === 'EMBEDDING') {
    selectedProbes.value = ['EMBEDDING']
  } else {
    const caps = Array.isArray(modelRow?.capabilities) ? modelRow.capabilities : []
    const init = ['TEXT', 'JSON_MODE']
    if (caps.includes('REASONING')) init.push('REASONING')
    if (caps.includes('VISION')) init.push('VISION')
    if (caps.includes('TOOL_CALL')) init.push('TOOL_CALL')
    selectedProbes.value = init
  }
  visible.value = true
}

const handlePickImg = (e) => {
  const file = e.target?.files?.[0]
  if (e.target) e.target.value = ''
  if (!file) return
  const reader = new FileReader()
  reader.onload = () => {
    customImageBase64.value = String(reader.result || '')
  }
  reader.readAsDataURL(file)
}

const runProbes = async () => {
  if (!targetModel.value) return
  running.value = true
  result.value = null
  try {
    const res = await aiApi.probeModel(targetModel.value.id, {
      probes: selectedProbes.value,
      customImageBase64: customImageBase64.value || undefined
    })
    result.value = res?.data || null
    ElMessage.success(result.value?.summary || '探针测试完成')
    emit('probed')
  } finally {
    running.value = false
  }
}

defineExpose({ open })
</script>

<style scoped>
.probe-tip {
  font-size: 12.5px;
  color: #64748b;
  margin-bottom: 12px;
}
.probe-checks {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 14px;
}
.probe-option-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 6px 10px;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  background: #f8fafc;
}
.opt-title {
  font-weight: 500;
  color: #1e293b;
}
.opt-desc {
  font-size: 12px;
  color: #64748b;
}
.vision-upload-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.vision-label {
  font-size: 12px;
  color: #475569;
}
.probe-img-preview {
  width: 48px;
  height: 36px;
  object-fit: cover;
  border-radius: 4px;
  border: 1px solid #cbd5e1;
}
.probe-results {
  margin-top: 12px;
}
.probe-preview {
  font-size: 11.5px;
  color: #64748b;
  margin-top: 2px;
}
@media (max-width: 640px) {
  .probe-option-item {
    flex-direction: column;
    align-items: flex-start;
    gap: 4px;
  }
}
</style>
