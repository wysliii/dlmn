<template>
  <el-drawer
    :model-value="modelValue"
    title="AI 收资资料智能抽取 · 逻辑矛盾校验 · 补数清单"
    :size="drawerSize"
    destroy-on-close
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <div class="survey-ai-drawer">
      <el-tabs v-model="activeTab" class="ai-tabs">
        <!-- Tab 1: 导入资料抽取 -->
        <el-tab-pane v-if="canAi" name="extract">
          <template #label>
            <span class="tab-lbl">1. 导入资料抽取</span>
          </template>

          <el-alert
            v-if="!aiReady"
            type="warning"
            :closable="false"
            show-icon
            style="margin-bottom: 12px"
            :title="aiUnavailableTip"
          />

          <el-alert
            v-else
            type="info"
            :closable="false"
            show-icon
            style="margin-bottom: 12px"
            title="AI 仅做非结构化资料抽取与逻辑核验，所有预填项须经您逐项勾选确认后才会写入收资表。上传文本将自动按系统策略脱敏，图片原像素直接发送至已配置的网关模型。"
          />

          <!-- 1.1 上传新文件 -->
          <div class="panel-block">
            <div class="panel-title-row">
              <span class="panel-title">方式 A：上传新资料（可多选，最多 10 个，单个 ≤ 20 MB）</span>
              <el-checkbox v-model="saveUploadedFiles" size="small">同时归档至本项目附件库</el-checkbox>
            </div>
            <el-upload
              ref="uploadRef"
              drag
              multiple
              :auto-upload="false"
              :file-list="uploadFileList"
              :limit="10"
              accept=".jpg,.jpeg,.png,.webp,.gif,.bmp,.pdf,.docx,.xlsx,.xls,.csv,.txt"
              :on-change="handleFileListChange"
              :on-remove="handleFileListChange"
              :on-exceed="() => ElMessage.warning('单次最多上传 10 个文件')"
            >
              <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
              <div class="el-upload__text">
                将电费单、收资 Word/Excel、PDF 报告或铭牌照片拖到此处，或 <em>点击选择</em>
              </div>
              <template #tip>
                <div class="el-upload__tip">
                  支持 JPG/PNG/WEBP/BMP/GIF、PDF（含扫描件转图）、DOCX、XLSX/XLS、CSV、TXT；旧版 .doc 或 CAD 图纸请转换后上传。
                </div>
              </template>
            </el-upload>
          </div>

          <!-- 1.2 勾选本项目已有附件 -->
          <div v-if="supportedAttachments.length > 0" class="panel-block">
            <div class="panel-title-row">
              <span class="panel-title">方式 B：勾选本项目已有附件库文件（{{ supportedAttachments.length }} 份可解析）</span>
              <div>
                <el-button link type="primary" size="small" @click="selectAllSupportedAttachments">全选</el-button>
                <el-button link type="info" size="small" @click="selectedAttachmentIds = []">清空</el-button>
              </div>
            </div>
            <el-checkbox-group v-model="selectedAttachmentIds" class="att-check-grid">
              <el-checkbox
                v-for="att in supportedAttachments"
                :key="att.fileId"
                :label="att.fileId"
                border
                size="small"
                class="att-check-item"
              >
                <span class="att-ck-name" :title="att.originalName">{{ att.originalName }}</span>
                <span class="att-ck-size">{{ formatSize(att.fileSize) }}</span>
              </el-checkbox>
            </el-checkbox-group>
          </div>

          <!-- 1.3 直接粘贴文字资料 -->
          <div class="panel-block">
            <div class="panel-title-row">
              <span class="panel-title">方式 C：直接粘贴微信聊天记录 / 邮件 / 踏勘纪要</span>
            </div>
            <el-input
              v-model="rawText"
              type="textarea"
              :rows="4"
              maxlength="30000"
              show-word-limit
              placeholder="例如：XX中学建筑面积23500平方米，2024年电费合计48.6万元，用电量82万kWh；有两台800kVA干式变压器；教学楼12000平5层1998年建..."
            />
          </div>

          <!-- 1.4 聚焦板块 -->
          <div class="panel-block">
            <div class="panel-title-row">
              <span class="panel-title">可选聚焦板块（留空则全量识别 9 大板块）</span>
            </div>
            <el-select
              v-model="focusSections"
              multiple
              clearable
              collapse-tags
              collapse-tags-tooltip
              placeholder="全部板块"
              style="width: 100%"
            >
              <el-option v-for="sec in focusSectionOptions" :key="sec.value" :label="sec.label" :value="sec.value" />
            </el-select>
          </div>

          <div class="extract-action-bar">
            <span class="action-hint">
              已选：新文件 {{ uploadFileList.length }} 份 · 已有附件 {{ selectedAttachmentIds.length }} 份 · 文本 {{ rawText.trim().length }} 字
            </span>
            <el-button
              type="primary"
              size="default"
              :loading="extracting"
              :disabled="!aiReady || !canStartExtract"
              @click="handleRunExtract"
            >
              <el-icon style="margin-right: 4px"><MagicStick /></el-icon>
              开始 AI 智能抽取与核验
            </el-button>
          </div>
        </el-tab-pane>

        <!-- Tab 2: 预填核对 Diff -->
        <el-tab-pane v-if="canAi" name="diff">
          <template #label>
            <span class="tab-lbl">
              2. 预填核对 Diff
              <el-badge v-if="actionableProposalCount > 0" :value="actionableProposalCount" type="primary" class="tab-badge" />
            </span>
          </template>

          <el-empty
            v-if="!extractMeta"
            description="请先在「导入资料抽取」中上传资料或粘贴文字并执行抽取"
          >
            <el-button type="primary" plain @click="activeTab = 'extract'">去导入资料</el-button>
          </el-empty>

          <template v-else>
            <!-- 结果摘要条 -->
            <div class="meta-summary-bar">
              <div class="meta-tags">
                <el-tag size="small" type="info" effect="plain">模型：{{ extractMeta.modelId || '-' }}</el-tag>
                <el-tag size="small" type="info" effect="plain">耗时：{{ ((extractMeta.latencyMs || 0) / 1000).toFixed(1) }}s</el-tag>
                <el-tag v-if="extractMeta.fallbackUsed" size="small" type="warning">已切换备用模型</el-tag>
                <el-tag v-if="extractMeta.repaired" size="small" type="warning">JSON已自动修复</el-tag>
                <el-tag v-if="extractMeta.completenessPreview" size="small" type="success" effect="light">
                  预计完备率：{{ extractMeta.completenessPreview.beforePct }}% → {{ extractMeta.completenessPreview.projectedPct }}%
                </el-tag>
                <el-tag v-if="extractMeta.ignoredFields?.length" size="small" type="info">
                  忽略未映射键 {{ extractMeta.ignoredFields.length }} 项
                </el-tag>
              </div>
              <el-button size="small" link type="primary" @click="showSourceDetails = !showSourceDetails">
                <span>{{ showSourceDetails ? '收起解析详情' : `查看解析详情 (${extractMeta.sourceSummaries?.length || 0})` }}</span>
                <el-icon style="margin-left: 3px"><ArrowUp v-if="showSourceDetails" /><ArrowDown v-else /></el-icon>
              </el-button>
            </div>

            <el-alert
              v-if="extractMeta.preprocessWarnings?.length"
              type="warning"
              :closable="false"
              style="margin-bottom: 10px"
            >
              <template #title>
                预处理提示：{{ extractMeta.preprocessWarnings.join('；') }}
              </template>
            </el-alert>

            <div v-if="showSourceDetails" class="source-detail-box">
              <el-table :data="extractMeta.sourceSummaries || []" size="small" border>
                <el-table-column prop="name" label="资料来源" min-width="180" />
                <el-table-column prop="kind" label="类型" width="80" />
                <el-table-column prop="chars" label="抽取字数" width="85" align="right" />
                <el-table-column prop="images" label="图像数" width="75" align="right" />
                <el-table-column prop="status" label="状态" width="95" />
                <el-table-column prop="warning" label="说明" min-width="150" />
              </el-table>
            </div>

            <AiDiffPreviewTable
              ref="diffTableRef"
              v-model="selectedProposalIds"
              :proposals="proposals"
              :editable="canEdit"
            />

            <div class="apply-footer-bar">
              <div class="apply-summary">
                已选 <b>{{ selectionStats.total }}</b> 项
                <span v-if="selectionStats.fillCount">（新增 {{ selectionStats.fillCount }}</span>
                <span v-if="selectionStats.overwriteCount">{{ selectionStats.fillCount ? ' · ' : '（' }}覆盖 {{ selectionStats.overwriteCount }}</span>
                <span v-if="selectionStats.mergeListCount">{{ selectionStats.fillCount || selectionStats.overwriteCount ? ' · ' : '（' }}合并 {{ selectionStats.mergeListCount }}</span>
                <span v-if="selectionStats.fillCount || selectionStats.overwriteCount || selectionStats.mergeListCount">）</span>
              </div>
              <div class="apply-actions">
                <template v-if="extractMeta.logId">
                  <el-button size="small" plain :disabled="feedbackSent" @click="sendFeedback(1)">有帮助</el-button>
                  <el-button size="small" plain :disabled="feedbackSent" @click="sendFeedback(-1)">需改进</el-button>
                </template>
                <el-button
                  v-if="canEdit"
                  type="primary"
                  :loading="applying"
                  :disabled="selectionStats.total === 0"
                  @click="handleApply"
                >
                  确认采纳并保存收资表 ({{ selectionStats.total }})
                </el-button>
              </div>
            </div>
          </template>
        </el-tab-pane>

        <!-- Tab 3: 逻辑矛盾校验 & 补数清单 -->
        <el-tab-pane name="validate">
          <template #label>
            <span class="tab-lbl">
              3. 矛盾校验 &amp; 补数清单
              <el-badge v-if="highConflictCount > 0" :value="highConflictCount" type="danger" class="tab-badge" />
              <el-badge v-else-if="conflicts.length > 0" :value="conflicts.length" type="warning" class="tab-badge" />
            </span>
          </template>

          <div class="val-toolbar">
            <div class="val-toolbar-left">
              <el-button size="small" type="primary" plain :loading="validating" @click="runValidation(false)">
                <el-icon><Refresh /></el-icon> 重新运行规则体检（0 Token）
              </el-button>
              <el-button
                v-if="aiReady && canAi"
                size="small"
                type="success"
                plain
                :loading="validating"
                @click="runValidation(true)"
              >
                <el-icon><MagicStick /></el-icon> 深度 AI 复核
              </el-button>
            </div>
            <div class="val-toolbar-right">
              <el-checkbox v-model="copyIncludeConflicts" size="small">复制时附带矛盾疑问</el-checkbox>
              <el-button size="small" type="primary" @click="copyChecklistText">
                <el-icon><CopyDocument /></el-icon> 一键复制发给业主
              </el-button>
            </div>
          </div>

          <!-- 逻辑矛盾列表 -->
          <div class="val-section">
            <div class="val-sec-title">
              逻辑矛盾与合理性校验（共 {{ conflicts.length }} 条）
            </div>
            <el-empty v-if="conflicts.length === 0" :image-size="52" description="未检出明显逻辑矛盾，数据合理性良好" />
            <div v-else class="conflict-list">
              <div
                v-for="c in conflicts"
                :key="c.id"
                class="conflict-card"
                :class="`sev-${String(c.severity || 'MEDIUM').toLowerCase()}`"
              >
                <div class="conflict-head">
                  <div class="conflict-tags">
                    <el-tag size="small" :type="severityTagType(c.severity)" effect="dark">
                      {{ severityLabel(c.severity) }}
                    </el-tag>
                    <el-tag size="small" :type="c.source === 'RULE' ? 'primary' : 'success'" effect="plain">
                      {{ c.source === 'RULE' ? '规则引擎' : 'AI 核验' }}
                    </el-tag>
                    <strong class="conflict-title">{{ c.title }}</strong>
                  </div>
                  <el-button
                    v-if="c.sectionKey"
                    link
                    type="primary"
                    size="small"
                    @click="emitJump(c.sectionKey)"
                  >
                    {{ canEdit ? '定位去改 →' : '定位查看 →' }}
                  </el-button>
                </div>
                <div class="conflict-msg">{{ c.message }}</div>
                <div v-if="c.suggestion" class="conflict-sug">建议：{{ c.suggestion }}</div>
              </div>
            </div>
          </div>

          <!-- 补数清单 -->
          <div class="val-section">
            <div class="val-sec-title">
              待补充资料清单（共 {{ missingItems.length }} 项）
            </div>
            <el-table v-if="missingItems.length > 0" :data="missingItems" border size="small" max-height="280">
              <el-table-column prop="section" label="板块" width="105" />
              <el-table-column prop="itemLabel" label="缺失条目" min-width="170" />
              <el-table-column prop="guideText" label="说明 / 建议" min-width="170" />
              <el-table-column label="来源" width="76" align="center">
                <template #default="{ row }">
                  <el-tag size="small" :type="row.source === 'AI' ? 'success' : 'info'" effect="plain">
                    {{ row.source === 'AI' ? 'AI建议' : '系统' }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="定位" width="68" align="center">
                <template #default="{ row }">
                  <el-button
                    v-if="row.sectionKey"
                    link
                    type="primary"
                    size="small"
                    @click="emitJump(row.sectionKey)"
                  >{{ canEdit ? '去填' : '查看' }}</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-empty v-else :image-size="48" description="当前结构化收资条目已全部齐备！" />
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>
  </el-drawer>
</template>

<script setup>
import { ref, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { surveyApi } from '@/api/loadsim'
import { useAiStore } from '@/store/aiStore'
import { useViewport } from '@/composables/useViewport'
import AiDiffPreviewTable from '@/components/ai/AiDiffPreviewTable.vue'
import {
  isSurveyAiSupportedFile,
  summarizeProposalSelection,
  formatOwnerMissingChecklistText
} from '@/utils/surveyAiUtils'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  projectId: { type: Number, default: 0 },
  projectName: { type: String, default: '' },
  survey: { type: Object, required: true },
  canEdit: { type: Boolean, default: false },
  canAi: { type: Boolean, default: false },
  initialTab: { type: String, default: 'extract' },
  preselectAttachments: { type: Boolean, default: false }
})

const emit = defineEmits(['update:modelValue', 'applied', 'attachments-saved', 'jump-section'])

const aiStore = useAiStore()
const { isPhone } = useViewport()

const drawerSize = computed(() => (isPhone.value ? '98vw' : 'min(1080px, 95vw)'))
const aiReady = computed(() => aiStore.isSceneReady('SURVEY_EXTRACT'))

const aiUnavailableTip = computed(() => {
  if (!aiStore.enabled) {
    return '全局 AI 总开关未开启，请先前往「AI 智能中心 → 网关与模型」开启总开关并保存。您仍可切换到「矛盾校验 & 补数清单」执行零 Token 规则体检。'
  }
  if (!aiStore.isSceneEnabled('SURVEY_EXTRACT')) {
    return '业务场景「收资资料抽取预填与矛盾校验 (SURVEY_EXTRACT)」当前未启用，请前往「AI 智能中心 → 场景与提示词」开启。您仍可执行零 Token 规则体检。'
  }
  return '业务场景「SURVEY_EXTRACT」尚未绑定有效可用模型（或模型已下线/停用），请前往「AI 智能中心 → 场景与提示词」重新选择模型。您仍可执行零 Token 规则体检。'
})

const activeTab = ref('extract')
const saveUploadedFiles = ref(true)
const uploadRef = ref(null)
const uploadFileList = ref([])
const selectedAttachmentIds = ref([])
const rawText = ref('')
const focusSections = ref([])

const extracting = ref(false)
const applying = ref(false)
const validating = ref(false)
const showSourceDetails = ref(false)
const feedbackSent = ref(false)
const copyIncludeConflicts = ref(true)

const diffTableRef = ref(null)
const extractMeta = ref(null)
const proposals = ref([])
const selectedProposalIds = ref([])
const conflicts = ref([])
const missingItems = ref([])

const focusSectionOptions = [
  { label: '总体情况', value: 'general' },
  { label: '电力供应', value: 'electricity' },
  { label: '燃气情况', value: 'gas' },
  { label: '用水情况', value: 'water' },
  { label: '供暖与建筑', value: 'heating' },
  { label: '生活热水', value: 'hotWater' },
  { label: '照明系统', value: 'lighting' },
  { label: '空调系统', value: 'hvac' },
  { label: '运维管理', value: 'operation' }
]

const supportedAttachments = computed(() =>
  (props.survey?.attachments || []).filter((a) => a && isSurveyAiSupportedFile(a.originalName))
)

const canStartExtract = computed(
  () => uploadFileList.value.length > 0 || selectedAttachmentIds.value.length > 0 || rawText.value.trim().length > 0
)

const actionableProposalCount = computed(() => (proposals.value || []).filter((p) => p.action !== 'SAME').length)
const highConflictCount = computed(() => (conflicts.value || []).filter((c) => c.severity === 'HIGH').length)
const selectionStats = computed(() => summarizeProposalSelection(proposals.value, selectedProposalIds.value))

const ownerChecklistText = computed(() =>
  formatOwnerMissingChecklistText({
    projectName: props.projectName || props.survey?.surveyData?.general?.unitName || '贵单位',
    templateShortLabel: props.survey?.templateShortLabel || '',
    missingItems: missingItems.value,
    conflicts: conflicts.value,
    includeConflicts: copyIncludeConflicts.value
  })
)

const resetDrawerState = () => {
  uploadFileList.value = []
  if (uploadRef.value?.clearFiles) uploadRef.value.clearFiles()
  selectedAttachmentIds.value = []
  rawText.value = ''
  focusSections.value = []
  extractMeta.value = null
  proposals.value = []
  selectedProposalIds.value = []
  conflicts.value = []
  missingItems.value = []
  showSourceDetails.value = false
  feedbackSent.value = false
  activeTab.value = props.canAi ? 'extract' : 'validate'
}

watch(
  () => props.projectId,
  (nextId, prevId) => {
    if (nextId !== prevId) {
      resetDrawerState()
    }
  }
)

watch(
  () => props.modelValue,
  async (open) => {
    if (!open) return
    await aiStore.ensureLoaded()
    activeTab.value = props.canAi ? (props.initialTab || 'extract') : 'validate'
    if (props.canAi && props.preselectAttachments) {
      selectAllSupportedAttachments()
    }
    if (activeTab.value === 'validate') {
      await runValidation(false)
    }
  }
)

const handleFileListChange = (_file, list) => {
  uploadFileList.value = list
}

const selectAllSupportedAttachments = () => {
  selectedAttachmentIds.value = supportedAttachments.value.map((a) => a.fileId)
}

const handleRunExtract = async () => {
  if (!props.projectId) return
  extracting.value = true
  feedbackSent.value = false
  try {
    const fd = new FormData()
    fd.append('projectId', String(props.projectId))
    fd.append('saveUploadedFiles', saveUploadedFiles.value ? 'true' : 'false')
    if (rawText.value.trim()) {
      fd.append('rawText', rawText.value.trim())
    }
    for (const item of uploadFileList.value) {
      if (item?.raw) fd.append('files', item.raw)
    }
    for (const fid of selectedAttachmentIds.value) {
      fd.append('attachmentIds', String(fid))
    }
    for (const sec of focusSections.value) {
      fd.append('focusSections', sec)
    }

    const res = await surveyApi.aiExtract(fd)
    const data = res?.data || {}
    extractMeta.value = {
      logId: data.logId,
      requestId: data.requestId,
      traceId: data.traceId,
      modelId: data.modelId,
      fallbackUsed: Boolean(data.fallbackUsed),
      repaired: Boolean(data.repaired),
      latencyMs: data.latencyMs,
      sourceSummaries: data.sourceSummaries || [],
      preprocessWarnings: data.preprocessWarnings || [],
      ignoredFields: data.ignoredFields || [],
      completenessPreview: data.completenessPreview || null
    }
    proposals.value = Array.isArray(data.proposals) ? data.proposals : []
    selectedProposalIds.value = proposals.value.filter((p) => p.defaultChecked).map((p) => p.id)
    conflicts.value = Array.isArray(data.conflicts) ? data.conflicts : []
    missingItems.value = Array.isArray(data.missingItems) ? data.missingItems : []

    if (Array.isArray(data.savedAttachments) && data.savedAttachments.length > 0) {
      emit('attachments-saved', data.savedAttachments)
    }
    uploadFileList.value = []
    if (uploadRef.value?.clearFiles) uploadRef.value.clearFiles()

    ElMessage.success(`抽取完成：识别 ${actionableProposalCount.value} 项变动，检出 ${conflicts.value.length} 条疑问`)
    activeTab.value = actionableProposalCount.value > 0 ? 'diff' : 'validate'
  } finally {
    extracting.value = false
  }
}

const handleApply = async () => {
  const edited = diffTableRef.value?.getEditedSelections ? diffTableRef.value.getEditedSelections() : []
  if (edited.length === 0) {
    ElMessage.warning('请至少勾选 1 项要采纳的预填字段')
    return
  }
  applying.value = true
  try {
    const res = await surveyApi.aiApply({
      projectId: props.projectId,
      templateType: props.survey?.templateType,
      logId: extractMeta.value?.logId,
      requestId: extractMeta.value?.requestId,
      surveyStatus: props.survey?.surveyStatus,
      surveyDate: props.survey?.surveyDate,
      surveyorName: props.survey?.surveyorName,
      remark: props.survey?.remark,
      currentSurveyData: props.survey?.surveyData,
      selectedProposals: edited
    })
    const data = res?.data || {}
    if (extractMeta.value?.logId) {
      aiStore.submitFeedback({
        logId: extractMeta.value.logId,
        requestId: extractMeta.value.requestId,
        score: 2,
        note: `收资预填采纳 ${data.appliedCount ?? edited.length} 项`
      }).catch(() => {})
      feedbackSent.value = true
    }
    if (data.validation) {
      conflicts.value = data.validation.conflicts || []
      missingItems.value = data.validation.missingItems || []
    }
    emit('applied', data.survey)
    ElMessage.success(`已采纳并保存 ${data.appliedCount ?? edited.length} 项预填数据！`)
    activeTab.value = 'validate'
  } finally {
    applying.value = false
  }
}

const runValidation = async (includeAiReview) => {
  if (!props.projectId) return
  validating.value = true
  try {
    const res = await surveyApi.aiValidate({
      projectId: props.projectId,
      templateType: props.survey?.templateType,
      surveyData: props.survey?.surveyData,
      includeAiReview: Boolean(includeAiReview)
    })
    const data = res?.data || {}
    conflicts.value = Array.isArray(data.conflicts) ? data.conflicts : []
    missingItems.value = Array.isArray(data.missingItems) ? data.missingItems : []
    if (includeAiReview) {
      ElMessage.success(`AI 深度复核完成，当前共 ${conflicts.value.length} 条逻辑疑问`)
    } else {
      ElMessage.success(`规则体检完成，共检出 ${conflicts.value.length} 条逻辑疑问`)
    }
  } finally {
    validating.value = false
  }
}

const sendFeedback = async (score) => {
  if (!extractMeta.value?.logId) return
  try {
    await aiStore.submitFeedback({
      logId: extractMeta.value.logId,
      requestId: extractMeta.value.requestId,
      score,
      note: score > 0 ? '收资抽取结果有帮助' : '收资抽取结果需改进'
    })
    feedbackSent.value = true
    ElMessage.success('已记录反馈，感谢！')
  } catch (_) {}
}

const copyChecklistText = async () => {
  const text = ownerChecklistText.value
  try {
    if (navigator?.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
    } else {
      const ta = document.createElement('textarea')
      ta.value = text
      document.body.appendChild(ta)
      ta.select()
      document.execCommand('copy')
      document.body.removeChild(ta)
    }
    ElMessage.success('补数清单已复制，可直接粘贴发送给业主！')
  } catch (_) {
    ElMessage.error('复制失败，请手动选中文本框复制')
  }
}

const emitJump = (sectionKey) => {
  emit('jump-section', sectionKey)
  emit('update:modelValue', false)
}

const severityLabel = (sev) => {
  if (sev === 'HIGH') return '高危'
  if (sev === 'LOW') return '提示'
  return '中危'
}

const severityTagType = (sev) => {
  if (sev === 'HIGH') return 'danger'
  if (sev === 'LOW') return 'info'
  return 'warning'
}

const formatSize = (sz) => {
  const n = Number(sz || 0)
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(0)} KB`
  return `${(n / (1024 * 1024)).toFixed(1)} MB`
}
</script>

<style scoped>
.survey-ai-drawer {
  display: flex;
  flex-direction: column;
  height: 100%;
}
.tab-lbl {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.tab-badge {
  vertical-align: middle;
}
.panel-block {
  margin-bottom: 14px;
  padding: 12px 14px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
}
.panel-title-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 8px;
}
.panel-title {
  font-size: 13px;
  font-weight: 600;
  color: #1e293b;
}
.att-check-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 8px;
}
.att-check-item {
  margin-right: 0 !important;
  background: #fff;
  display: flex;
  align-items: center;
  overflow: hidden;
}
.att-ck-name {
  display: inline-block;
  max-width: 145px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
}
.att-ck-size {
  margin-left: 6px;
  font-size: 11px;
  color: #94a3b8;
}
.extract-action-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding-top: 8px;
}
.action-hint {
  font-size: 12px;
  color: #64748b;
}
.meta-summary-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}
.meta-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.source-detail-box {
  margin-bottom: 10px;
  padding: 10px;
  border-radius: 10px;
  background: rgba(241, 246, 253, 0.72);
  border: 1px solid rgba(191, 219, 254, 0.68);
}
.apply-footer-bar {
  margin-top: 12px;
  padding: 10px 14px;
  background: rgba(241, 246, 253, 0.82);
  border: 1px solid rgba(191, 219, 254, 0.65);
  border-radius: 10px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.apply-summary {
  font-size: 13px;
  color: #1e293b;
}
.apply-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.val-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
}
.val-toolbar-left,
.val-toolbar-right {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.val-section {
  margin-bottom: 16px;
}
.val-sec-title {
  font-size: 13.5px;
  font-weight: 700;
  color: #0f172a;
  margin-bottom: 8px;
}
.conflict-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.conflict-card {
  padding: 10px 12px;
  border-radius: 8px;
  border: 1px solid #e2e8f0;
  background: #fff;
}
.conflict-card.sev-high {
  border-left: 4px solid #ef4444;
  background: #fef2f2;
}
.conflict-card.sev-medium {
  border-left: 4px solid #f59e0b;
  background: #fffbeb;
}
.conflict-card.sev-low {
  border-left: 4px solid #3b82f6;
  background: #eff6ff;
}
.conflict-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.conflict-tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.conflict-title {
  font-size: 13px;
  color: #0f172a;
}
.conflict-msg {
  margin-top: 6px;
  font-size: 12.5px;
  color: #334155;
  line-height: 1.5;
}
.conflict-sug {
  margin-top: 4px;
  font-size: 12px;
  color: #475569;
}
@media (max-width: 768px) {
  .att-check-grid {
    grid-template-columns: 1fr;
  }
  .extract-action-bar,
  .apply-footer-bar,
  .val-toolbar {
    flex-direction: column;
    align-items: stretch;
  }
  .apply-actions {
    flex-wrap: wrap;
    justify-content: flex-end;
  }
  .conflict-head {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
