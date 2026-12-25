<template>
  <div class="ai-page">
    <!-- 顶部状态条 -->
    <el-card shadow="never" class="status-banner-card">
      <div class="status-banner">
        <div class="status-left">
          <div class="page-title">
            <el-icon><Connection /></el-icon>
            AI 网关与模型目录
            <el-tag :type="config.enabled ? 'success' : 'info'" size="small">
              {{ config.enabled ? '全局已启用' : '全局未启用' }}
            </el-tag>
            <el-tag v-if="config.decryptWarning" type="danger" size="small">主密钥变更 · 请重填 Key</el-tag>
          </div>
          <div class="page-sub">
            统一对接你的 Magpie OpenAI 兼容网关（支持聚合公网订阅与本地模型）；一键同步模型并配置能力标签、思考模式与专项探针。
          </div>
        </div>
        <div class="status-kpis">
          <div class="kpi-chip">
            <span class="kpi-label">已入库模型</span>
            <span class="kpi-val">{{ models.length }}</span>
          </div>
          <div class="kpi-chip">
            <span class="kpi-label">已启用模型</span>
            <span class="kpi-val">{{ enabledModelCount }}</span>
          </div>
          <div v-if="missingModelCount > 0" class="kpi-chip kpi-chip-warn">
            <span class="kpi-label">旧连接已下线</span>
            <span class="kpi-val warn">{{ missingModelCount }}</span>
          </div>
          <div class="kpi-chip">
            <span class="kpi-label">默认文本模型</span>
            <span class="kpi-val small">{{ form.defaultTextModel || '未指定' }}</span>
          </div>
        </div>
      </div>
    </el-card>

    <!-- 1. 主网关配置与全局策略 -->
    <el-card shadow="never" class="section-card">
      <template #header>
        <div class="card-header-row">
          <span class="card-title">一、主网关连接与默认模型槽位</span>
          <div class="card-actions">
            <el-button
              v-if="canEdit"
              size="small"
              plain
              :loading="testingGateway"
              @click="handleTestGateway"
            >
              测试连接
            </el-button>
            <el-dropdown
              v-if="canEdit"
              split-button
              size="small"
              type="success"
              :disabled="syncingModels"
              @click="handleSyncModels(false)"
              @command="handleSyncCommand"
            >
              {{ syncingModels ? '同步中...' : '一键拉取模型' }}
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="merge">增量拉取（旧模型标为已下线）</el-dropdown-item>
                  <el-dropdown-item command="replace">覆盖拉取（自动删除旧网关残留模型）</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button
              v-if="canEdit"
              size="small"
              type="primary"
              :loading="savingConfig"
              @click="handleSaveConfig"
            >
              保存网关配置
            </el-button>
          </div>
        </div>
      </template>

      <el-alert
        v-if="gatewayTestResult"
        :type="gatewayTestResult.ok ? 'success' : 'error'"
        :title="gatewayTestResult.message"
        closable
        show-icon
        style="margin-bottom: 14px"
        @close="gatewayTestResult = null"
      />

      <el-form :model="form" label-width="136px" size="small">
        <el-row :gutter="20">
          <el-col :xs="24" :lg="12">
            <el-form-item label="全局 AI 总开关">
              <el-switch v-model="form.enabled" :disabled="!canEdit" active-text="启用" inactive-text="停用" />
              <span class="hint">关闭后全站业务页 AI 按钮自动隐藏</span>
            </el-form-item>
            <el-form-item label="网关名称">
              <el-input v-model="form.gatewayName" :disabled="!canEdit" placeholder="如 Magpie Gateway" />
            </el-form-item>
            <el-form-item label="Base URL" required>
              <el-input
                v-model="form.baseUrl"
                :disabled="!canEdit"
                placeholder="如 https://你的magpie域名/v1 或 http://127.0.0.1:3425/v1"
              />
            </el-form-item>
            <el-form-item label="网关 API Key">
              <el-input
                v-model="form.apiKey"
                type="password"
                show-password
                :disabled="!canEdit"
                :placeholder="config.hasApiKey ? `已加密保存（${config.apiKeyMasked}），留空表示不修改` : '请输入 Magpie 网关 Key'"
              />
              <div class="hint-line">
                采用独立 AES-256-GCM 密钥加密落库，后端绝不向前端回传明文，操作审计日志自动屏蔽。
              </div>
            </el-form-item>
            <el-form-item label="网络与并发控制">
              <div class="inline-nums">
                <span>超时(秒)</span>
                <el-input-number v-model="form.timeoutSeconds" :min="5" :max="600" :disabled="!canEdit" style="width: 96px" />
                <span>交互并发</span>
                <el-input-number v-model="form.maxConcurrency" :min="1" :max="128" :disabled="!canEdit" style="width: 88px" />
                <span>批任务并发</span>
                <el-input-number v-model="form.batchMaxConcurrency" :min="1" :max="64" :disabled="!canEdit" style="width: 88px" />
              </div>
            </el-form-item>
            <el-form-item label="跳过自签名 SSL">
              <el-switch v-model="form.skipSslVerify" :disabled="!canEdit" />
              <span class="hint">仅限自建反代使用自签名证书时开启</span>
            </el-form-item>
          </el-col>

          <el-col :xs="24" :lg="12">
            <el-form-item label="默认文本模型">
              <el-select v-model="form.defaultTextModel" clearable filterable :disabled="!canEdit" placeholder="选择默认文本对话模型" style="width: 100%">
                <el-option v-for="m in enabledModels" :key="m.modelId" :label="m.modelId" :value="m.modelId" />
              </el-select>
            </el-form-item>
            <el-form-item label="默认视觉模型">
              <el-select v-model="form.defaultVisionModel" clearable filterable :disabled="!canEdit" placeholder="选择默认识图模型（账单/铭牌/路灯）" style="width: 100%">
                <el-option v-for="m in visionModels" :key="m.modelId" :label="m.modelId" :value="m.modelId" />
              </el-select>
            </el-form-item>
            <el-form-item label="默认深度思考模型">
              <el-select v-model="form.defaultReasoningModel" clearable filterable :disabled="!canEdit" placeholder="选择默认推理/思考模型" style="width: 100%">
                <el-option v-for="m in enabledModels" :key="m.modelId" :label="m.modelId" :value="m.modelId" />
              </el-select>
            </el-form-item>
            <el-form-item label="默认轻量快速模型">
              <el-select v-model="form.defaultFastModel" clearable filterable :disabled="!canEdit" placeholder="可选：未来用于摘要/标题/意图路由降本" style="width: 100%">
                <el-option v-for="m in enabledModels" :key="m.modelId" :label="m.modelId" :value="m.modelId" />
              </el-select>
            </el-form-item>
            <el-form-item label="默认向量模型(预留)">
              <el-select v-model="form.defaultEmbeddingModel" clearable filterable :disabled="!canEdit" placeholder="预留：未来知识库 RAG 检索使用，当前可留空" style="width: 100%">
                <el-option v-for="m in embeddingModels" :key="m.modelId" :label="m.modelId" :value="m.modelId" />
              </el-select>
            </el-form-item>
            <el-form-item label="限流 / 脱敏 / 日志">
              <div class="policy-stack">
                <div class="inline-nums">
                  <span>单用户每分钟限流</span>
                  <el-input-number v-model="form.rateLimitPerMin" :min="0" :max="6000" :disabled="!canEdit" style="width: 96px" />
                  <span class="hint">(0=不限)</span>
                  <span style="margin-left: 8px">日志保留(天)</span>
                  <el-input-number v-model="form.logRetentionDays" :min="1" :max="365" :disabled="!canEdit" style="width: 88px" />
                </div>
                <div class="inline-nums" style="margin-top: 6px">
                  <el-checkbox v-model="form.desensitizeEnabled" :disabled="!canEdit">开启文本隐私脱敏（屏蔽手机/身份证/邮箱，保留户号表号）</el-checkbox>
                  <el-button size="small" link type="primary" @click="openDesensitizePreview">试测脱敏</el-button>
                </div>
                <div class="inline-nums">
                  <el-checkbox v-model="form.debugLogSnapshot" :disabled="!canEdit">开启调试日志快照（仅存脱敏前 2000 字，排障后建议关闭）</el-checkbox>
                </div>
                <div class="hint-line">注意：隐私脱敏仅作用于出站文本，不对上传图片原始像素进行涂抹。</div>
              </div>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
    </el-card>

    <!-- 2. 模型目录管理 -->
    <el-card shadow="never" class="section-card">
      <template #header>
        <div class="card-header-row">
          <span class="card-title">二、模型目录与能力配置（{{ filteredModels.length }}）</span>
          <div class="card-actions">
            <el-input
              v-model="filterKeyword"
              size="small"
              clearable
              placeholder="搜索模型 ID / 厂商"
              style="width: 200px"
            />
            <el-select v-model="filterType" size="small" clearable placeholder="全部主类型" style="width: 130px">
              <el-option v-for="opt in AI_MODEL_TYPE_OPTIONS" :key="opt.value" :label="opt.label" :value="opt.value" />
            </el-select>
            <el-select v-model="filterCap" size="small" clearable placeholder="全部能力" style="width: 124px">
              <el-option v-for="opt in AI_CAPABILITY_OPTIONS" :key="opt.value" :label="opt.label" :value="opt.value" />
            </el-select>
            <el-button v-if="canEdit" size="small" plain :disabled="selectedIds.length === 0" @click="handleBatchEnable(true)">
              批量启用
            </el-button>
            <el-button v-if="canEdit" size="small" plain :disabled="selectedIds.length === 0" @click="handleBatchEnable(false)">
              批量停用
            </el-button>
            <el-button
              v-if="canEdit"
              size="small"
              type="danger"
              plain
              :disabled="selectedIds.length === 0"
              @click="handleBatchDelete"
            >
              批量删除{{ selectedIds.length > 0 ? ` (${selectedIds.length})` : '' }}
            </el-button>
            <el-button
              v-if="canEdit && missingModelCount > 0"
              size="small"
              type="warning"
              plain
              @click="handleCleanupModels('MISSING')"
            >
              清理已下线 ({{ missingModelCount }})
            </el-button>
            <el-dropdown
              v-if="canEdit && models.length > 0"
              trigger="click"
              @command="handleCleanupModels"
            >
              <el-button size="small" type="danger" plain>
                清空目录 <el-icon style="margin-left: 4px"><ArrowDown /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="MISSING" :disabled="missingModelCount === 0">
                    仅清理已下线模型 ({{ missingModelCount }})
                  </el-dropdown-item>
                  <el-dropdown-item command="SYNCED">
                    清空全部拉取模型（保留手工新增）
                  </el-dropdown-item>
                  <el-dropdown-item command="ALL" divided style="color: #ef4444">
                    清空全部模型目录 ({{ models.length }})
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button v-if="canEdit" size="small" type="primary" plain @click="modelDrawerRef?.openCreate()">
              + 手工新增模型
            </el-button>
          </div>
        </div>
      </template>

      <el-table
        v-loading="loadingModels"
        :data="filteredModels"
        size="small"
        border
        stripe
        @selection-change="onSelectionChange"
      >
        <el-table-column v-if="canEdit" type="selection" width="42" />
        <el-table-column label="模型 ID / 展示名" min-width="210">
          <template #default="{ row }">
            <div class="model-id-cell">
              <strong>{{ row.modelId }}</strong>
              <el-tag v-if="row.syncStatus === 'MISSING'" type="danger" size="small">网关已下线</el-tag>
              <el-tag v-else-if="row.source === 'MANUAL'" type="info" size="small">手工</el-tag>
            </div>
            <div class="model-sub">{{ row.providerHint }} · 上下文 {{ formatTokens(row.contextWindow) }} / 输出 {{ formatTokens(row.maxOutputTokens) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="主类型" width="108" align="center">
          <template #default="{ row }">
            <el-tag :type="getModelTypeMeta(row.modelType).tagType" size="small">
              {{ getModelTypeMeta(row.modelType).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="能力标签" min-width="210">
          <template #default="{ row }">
            <div class="cap-tags">
              <el-tag
                v-for="cap in row.capabilities || []"
                :key="cap"
                :type="getCapabilityMeta(cap).tagType"
                size="small"
                effect="plain"
              >
                {{ getCapabilityMeta(cap).label }}
              </el-tag>
              <el-tag v-if="row.capabilityLocked" size="small" type="warning">已锁</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="思考默认" width="128">
          <template #default="{ row }">
            <span v-if="row.thinkingEnabled" style="color: #d97706; font-weight: 500">
              开启 ({{ row.reasoningEffort }})
            </span>
            <span v-else style="color: #94a3b8">关闭</span>
          </template>
        </el-table-column>
        <el-table-column label="最近探测" width="150">
          <template #default="{ row }">
            <template v-if="row.lastTestStatus">
              <el-tag
                :type="row.lastTestStatus === 'SUCCESS' ? 'success' : (row.lastTestStatus === 'PARTIAL' ? 'warning' : 'danger')"
                size="small"
              >
                {{ row.lastTestStatus }}
              </el-tag>
              <div class="probe-lat" v-if="row.lastTestTtftMs != null || row.lastTestLatencyMs != null">
                <span v-if="row.lastTestTtftMs != null">TTFT {{ formatMs(row.lastTestTtftMs) }}</span>
                <span v-if="row.lastTestLatencyMs != null"> · {{ formatMs(row.lastTestLatencyMs) }}</span>
              </div>
            </template>
            <span v-else style="color: #94a3b8">未探测</span>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="68" align="center">
          <template #default="{ row }">
            <el-switch
              :model-value="row.enabled"
              :disabled="!canEdit"
              size="small"
              @change="(val) => handleToggleModel(row, val)"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="238" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button v-if="canEdit" size="small" link type="success" @click="probeDialogRef?.open(row)">
                能力探针
              </el-button>
              <el-button v-if="canEdit" size="small" link type="primary" @click="modelDrawerRef?.openEdit(row)">
                编辑
              </el-button>
              <el-button
                v-if="authStore.canNavigate('/ai/playground', 'ai:playground:use')"
                size="small"
                link
                @click="goPlayground(row.modelId)"
              >
                调测
              </el-button>
              <el-button v-if="canEdit" size="small" link type="danger" @click="handleDeleteModel(row)">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 脱敏预览弹窗 -->
    <el-dialog v-model="desensitizeDialogVisible" title="文本隐私脱敏规则试测" width="560px">
      <el-input
        v-model="sampleInput"
        type="textarea"
        :rows="3"
        placeholder="输入含手机号、身份证、邮箱和表号的测试文本"
      />
      <div style="margin: 10px 0; text-align: right">
        <el-button size="small" type="primary" @click="runDesensitizePreview">预览脱敏效果</el-button>
      </div>
      <el-input v-model="sampleOutput" type="textarea" :rows="3" readonly placeholder="脱敏输出结果" />
    </el-dialog>

    <AiModelEditDrawer ref="modelDrawerRef" @saved="loadModels" />
    <AiModelProbeDialog ref="probeDialogRef" @probed="loadModels" />
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown, Connection } from '@element-plus/icons-vue'
import { aiApi } from '@/api/ai'
import { useAuthStore } from '@/store/authStore'
import { useAiStore } from '@/store/aiStore'
import {
  AI_MODEL_TYPE_OPTIONS,
  AI_CAPABILITY_OPTIONS,
  getCapabilityMeta,
  getModelTypeMeta,
  formatMs,
  formatTokens
} from '@/utils/aiConfigUtils'
import AiModelEditDrawer from './components/AiModelEditDrawer.vue'
import AiModelProbeDialog from './components/AiModelProbeDialog.vue'

const router = useRouter()
const authStore = useAuthStore()
const aiStore = useAiStore()
const canEdit = computed(() => authStore.hasPermi('ai:gateway:edit'))

const config = ref({})
const models = ref([])
const loadingModels = ref(false)
const savingConfig = ref(false)
const testingGateway = ref(false)
const syncingModels = ref(false)
const gatewayTestResult = ref(null)
const selectedIds = ref([])

const filterKeyword = ref('')
const filterType = ref('')
const filterCap = ref('')

const modelDrawerRef = ref(null)
const probeDialogRef = ref(null)

const desensitizeDialogVisible = ref(false)
const sampleInput = ref('联系人张三，手机 13800138000，邮箱 zhangsan@school.edu.cn，户号 320105889912，本月用电 48520 kWh。')
const sampleOutput = ref('')

const form = ref({
  enabled: false,
  gatewayName: 'Magpie Gateway',
  baseUrl: '',
  apiKey: '',
  timeoutSeconds: 60,
  maxConcurrency: 8,
  batchMaxConcurrency: 3,
  skipSslVerify: false,
  defaultTextModel: '',
  defaultVisionModel: '',
  defaultReasoningModel: '',
  defaultFastModel: '',
  defaultEmbeddingModel: '',
  rateLimitPerMin: 20,
  desensitizeEnabled: true,
  debugLogSnapshot: false,
  logRetentionDays: 30,
  remark: ''
})

const enabledModels = computed(() => models.value.filter((m) => m.enabled && m.syncStatus !== 'MISSING'))
const enabledModelCount = computed(() => enabledModels.value.length)
const missingModelCount = computed(() => models.value.filter((m) => m.syncStatus === 'MISSING').length)
const visionModels = computed(() => {
  const vs = enabledModels.value.filter((m) => (m.capabilities || []).includes('VISION'))
  return vs.length > 0 ? vs : enabledModels.value
})
const embeddingModels = computed(() => {
  const em = enabledModels.value.filter((m) => (m.capabilities || []).includes('EMBEDDING') || m.modelType === 'EMBEDDING')
  return em.length > 0 ? em : enabledModels.value
})

const filteredModels = computed(() => {
  const kw = filterKeyword.value.trim().toLowerCase()
  return models.value.filter((m) => {
    if (filterType.value && m.modelType !== filterType.value) return false
    if (filterCap.value && !(m.capabilities || []).includes(filterCap.value)) return false
    if (kw) {
      const hay = `${m.modelId} ${m.displayName} ${m.providerHint}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

const loadConfig = async () => {
  const res = await aiApi.getGatewayConfig()
  const d = res?.data || {}
  config.value = d
  form.value = {
    enabled: Boolean(d.rawEnabled ?? d.enabled),
    gatewayName: d.gatewayName || 'Magpie Gateway',
    baseUrl: d.baseUrl || '',
    apiKey: '',
    timeoutSeconds: d.timeoutSeconds ?? 60,
    maxConcurrency: d.maxConcurrency ?? 8,
    batchMaxConcurrency: d.batchMaxConcurrency ?? 3,
    skipSslVerify: Boolean(d.skipSslVerify),
    defaultTextModel: d.defaultTextModel || '',
    defaultVisionModel: d.defaultVisionModel || '',
    defaultReasoningModel: d.defaultReasoningModel || '',
    defaultFastModel: d.defaultFastModel || '',
    defaultEmbeddingModel: d.defaultEmbeddingModel || '',
    rateLimitPerMin: d.rateLimitPerMin ?? 20,
    desensitizeEnabled: d.desensitizeEnabled !== false,
    debugLogSnapshot: Boolean(d.debugLogSnapshot),
    logRetentionDays: d.logRetentionDays ?? 30,
    remark: d.remark || ''
  }
}

const loadModels = async () => {
  loadingModels.value = true
  try {
    const res = await aiApi.listModels()
    models.value = Array.isArray(res?.data) ? res.data : []
  } finally {
    loadingModels.value = false
  }
}

const handleSaveConfig = async () => {
  const prevBaseUrl = String(config.value.baseUrl || '').trim().replace(/\/+$/, '')
  const nextBaseUrl = String(form.value.baseUrl || '').trim().replace(/\/+$/, '')
  const urlChanged = Boolean(prevBaseUrl && nextBaseUrl && prevBaseUrl !== nextBaseUrl)
  savingConfig.value = true
  try {
    const payload = { ...form.value }
    if (!payload.apiKey) {
      delete payload.apiKey
    }
    await aiApi.saveGatewayConfig(payload)
    ElMessage.success(
      urlChanged && models.value.length > 0
        ? '网关地址已切换，可点「一键拉取模型」下拉菜单中的「覆盖拉取」自动清理旧模型'
        : 'AI 网关配置已保存'
    )
    await loadConfig()
    aiStore.ensureLoaded(true)
  } finally {
    savingConfig.value = false
  }
}

const handleTestGateway = async () => {
  testingGateway.value = true
  gatewayTestResult.value = null
  try {
    const payload = {
      baseUrl: form.value.baseUrl,
      timeoutSeconds: form.value.timeoutSeconds,
      skipSslVerify: form.value.skipSslVerify
    }
    if (form.value.apiKey) {
      payload.apiKey = form.value.apiKey
    }
    const res = await aiApi.testGateway(payload)
    gatewayTestResult.value = res?.data || null
  } finally {
    testingGateway.value = false
  }
}

const handleSyncCommand = (cmd) => {
  handleSyncModels(cmd === 'replace')
}

const handleSyncModels = async (replaceMissing = false) => {
  if (replaceMissing && models.value.length > 0) {
    try {
      await ElMessageBox.confirm(
        '覆盖拉取将同步当前网关的模型列表，并自动删除不在新网关中的旧自动拉取模型（手工新增模型不受影响），确认继续？',
        '覆盖拉取确认',
        { type: 'warning', confirmButtonText: '确认覆盖拉取', cancelButtonText: '取消' }
      )
    } catch (_) {
      return
    }
  }
  const urlOrKeyDirty =
    Boolean(form.value.apiKey) ||
    String(form.value.baseUrl || '').trim() !== String(config.value.baseUrl || '').trim()
  if ((!config.value.configured || urlOrKeyDirty) && form.value.baseUrl) {
    await handleSaveConfig()
  }
  syncingModels.value = true
  try {
    const res = await aiApi.syncModels({ replaceMissing: Boolean(replaceMissing) })
    ElMessage.success(res?.msg || '模型同步完成')
    models.value = Array.isArray(res?.data?.models) ? res.data.models : []
    selectedIds.value = []
    await loadConfig()
  } finally {
    syncingModels.value = false
  }
}

const onSelectionChange = (rows) => {
  selectedIds.value = rows.map((r) => r.id)
}

const handleToggleModel = async (row, enabled) => {
  await aiApi.updateModel(row.id, { enabled })
  row.enabled = enabled
  ElMessage.success(enabled ? `已启用 ${row.modelId}` : `已停用 ${row.modelId}`)
}

const handleBatchEnable = async (enabled) => {
  await aiApi.batchEnableModels(selectedIds.value, enabled)
  ElMessage.success(enabled ? '批量启用完成' : '批量停用完成')
  await loadModels()
}

const handleBatchDelete = async () => {
  if (selectedIds.value.length === 0) return
  try {
    await ElMessageBox.confirm(
      `确认批量删除已勾选的 ${selectedIds.value.length} 个模型？删除后对应默认模型槽位也会自动清空。`,
      '批量删除确认',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    )
  } catch (_) {
    return
  }
  const res = await aiApi.batchDeleteModels(selectedIds.value)
  ElMessage.success(res?.msg || '批量删除完成')
  selectedIds.value = []
  await Promise.all([loadModels(), loadConfig()])
}

const handleCleanupModels = async (scope) => {
  const scopeMeta = {
    MISSING: {
      title: '清理已下线模型',
      desc: `确认一键删除全部 ${missingModelCount.value} 个「网关已下线」的旧模型？`
    },
    SYNCED: {
      title: '清空自动拉取模型',
      desc: '确认清空所有通过网关拉取同步的模型？（手工新增的模型会保留，方便切换新连接后重新拉取）'
    },
    ALL: {
      title: '清空全部模型目录',
      desc: `确认清空当前全部 ${models.value.length} 个模型（含自动拉取与手工新增）？`
    }
  }[scope]
  if (!scopeMeta) return
  try {
    await ElMessageBox.confirm(scopeMeta.desc, scopeMeta.title, {
      type: 'warning',
      confirmButtonText: '确认清理',
      cancelButtonText: '取消'
    })
  } catch (_) {
    return
  }
  const res = await aiApi.cleanupModels(scope)
  ElMessage.success(res?.msg || '清理完成')
  models.value = Array.isArray(res?.data?.models) ? res.data.models : []
  selectedIds.value = []
  await loadConfig()
}

const handleDeleteModel = async (row) => {
  try {
    await ElMessageBox.confirm(`确认从模型目录删除 [${row.modelId}]？`, '删除确认', { type: 'warning' })
  } catch (_) {
    return
  }
  await aiApi.deleteModel(row.id)
  ElMessage.success('已删除')
  selectedIds.value = selectedIds.value.filter((id) => id !== row.id)
  await Promise.all([loadModels(), loadConfig()])
}

const goPlayground = (modelId) => {
  router.push({ path: '/ai/playground', query: { model: modelId } })
}

const openDesensitizePreview = () => {
  desensitizeDialogVisible.value = true
  runDesensitizePreview()
}

const runDesensitizePreview = async () => {
  const res = await aiApi.previewDesensitize({
    sampleText: sampleInput.value,
    desensitizeEnabled: form.value.desensitizeEnabled
  })
  sampleOutput.value = res?.data?.desensitized || ''
}

onMounted(async () => {
  await Promise.all([loadConfig(), loadModels()])
})
</script>

<style scoped>
.ai-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.status-banner-card :deep(.el-card__body) {
  padding: 14px 18px;
}
.status-banner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.page-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  font-weight: 600;
  color: #0f172a;
}
.page-sub {
  font-size: 12.5px;
  color: #64748b;
  margin-top: 4px;
}
.status-kpis {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}
.kpi-chip {
  padding: 6px 12px;
  border-radius: 8px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  display: flex;
  flex-direction: column;
  min-width: 100px;
}
.kpi-label {
  font-size: 11px;
  color: #64748b;
}
.kpi-val {
  font-size: 16px;
  font-weight: 700;
  color: #1d4ed8;
}
.kpi-chip-warn {
  background: #fffbeb;
  border-color: #fde68a;
}
.kpi-val.warn {
  color: #d97706;
}
.kpi-val.small {
  font-size: 13px;
  font-weight: 600;
}
.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}
.row-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
.card-header-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.card-title {
  font-weight: 600;
  color: #1e293b;
}
.card-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.hint {
  font-size: 12px;
  color: #94a3b8;
  margin-left: 8px;
}
.hint-line {
  font-size: 11.5px;
  color: #94a3b8;
  line-height: 1.5;
  margin-top: 3px;
}
.inline-nums {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
  color: #475569;
}
.policy-stack {
  width: 100%;
}
.model-id-cell {
  display: flex;
  align-items: center;
  gap: 6px;
}
.model-sub {
  font-size: 11.5px;
  color: #64748b;
  margin-top: 2px;
}
.cap-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.probe-lat {
  font-size: 11.5px;
  color: #475569;
  margin-top: 2px;
}

@media (max-width: 768px) {
  .status-kpis {
    width: 100%;
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
  }
  .kpi-chip {
    min-width: 0;
  }
  .card-actions {
    width: 100%;
  }
  .card-actions > :deep(.el-input),
  .card-actions > :deep(.el-select) {
    flex: 1 1 140px;
    width: auto !important;
    min-width: 130px;
  }
  .inline-nums {
    gap: 6px;
  }
  .inline-nums :deep(.el-checkbox__label) {
    white-space: normal;
    line-height: 1.45;
  }
  .hint {
    margin-left: 0;
    display: inline-block;
  }
}
</style>
