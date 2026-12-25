<template>
  <div class="survey-section">
    <!-- 1. 近三年水电气暖费用趋势与结构分析 -->
    <el-row :gutter="16">
      <el-col v-if="showChart" :xs="24" :lg="15">
        <el-card shadow="never" class="sub-card">
          <template #header><span class="es-sec-title"><el-icon><TrendCharts /></el-icon>近三年水电气暖费用趋势对比 (万元)</span></template>
          <div v-show="hasTrendData" ref="trendChartRef" style="width: 100%; height: 270px"></div>
          <el-empty v-if="!hasTrendData" :image-size="64" description="暂未填写年度水电气暖费用，填写后自动生成年度对比图" />
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="showChart ? 9 : 24">
        <el-card shadow="never" class="sub-card">
          <template #header><span class="es-sec-title"><el-icon><DataAnalysis /></el-icon>分项调研完备率核查</span></template>
          <div style="max-height: 270px; overflow-y: auto; padding-right: 4px">
            <div
              v-for="sec in sections"
              :key="sec.key"
              class="sec-progress-row"
              @click="$emit('jump-section', sec.key)"
            >
              <span class="sec-name">{{ sec.label }}</span>
              <el-progress
                :percentage="sectionPct(sec.key)"
                :stroke-width="10"
                :status="sectionPct(sec.key) >= 100 ? 'success' : ''"
                style="flex: 1"
              />
              <span class="sec-cnt">{{ sectionCountText(sec.key) }}</span>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 2. 现场踏勘照片、铭牌与账单附件库 -->
    <el-card shadow="never" class="sub-card">
      <template #header>
        <div class="sub-header">
          <span class="es-sec-title"><el-icon><Picture /></el-icon>现场踏勘照片、设备铭牌、账单与产权资料附件库 ({{ attachments.length }} 份)</span>
          <div style="display: flex; gap: 8px; align-items: center; flex-wrap: wrap">
            <template v-if="canEdit">
              <el-select v-model="uploadForm.sectionCode" size="small" style="width: 155px">
                <el-option v-for="c in sectionOptions" :key="c.value" :label="c.label" :value="c.value" />
              </el-select>
              <el-input v-model="uploadForm.itemLabel" size="small" placeholder="对应条目(如屋顶防水/铭牌)" style="width: 185px" />
            </template>
            <AiAssistButton
              v-if="canAi && !shareToken && attachments.length > 0"
              scene-code="SURVEY_EXTRACT"
              label="AI 抽取已有附件"
              @click="$emit('ai-extract-attachments')"
            />
            <el-upload
              v-if="canEdit"
              :show-file-list="false"
              :http-request="handleCustomUpload"
              multiple
              accept=".jpg,.jpeg,.png,.webp,.gif,.bmp,.pdf,.doc,.docx,.xls,.xlsx,.csv,.txt,.dwg,.dxf,.zip"
            >
              <el-button type="primary" size="small" :loading="uploading">
                <el-icon><Upload /></el-icon> 上传照片 / 资料
              </el-button>
            </el-upload>
          </div>
        </div>
      </template>

      <el-empty v-if="attachments.length === 0" description="暂无现场照片或资料附件，可按分类直接上传（支持图片即时预览及 PDF/Excel/CAD）" />

      <div v-else class="attachment-grid">
        <div v-for="item in attachments" :key="item.fileId" class="att-card">
          <div class="att-thumb">
            <el-image
              v-if="item.isImage === 1 && imageUrls[item.fileId]"
              :src="imageUrls[item.fileId]"
              :preview-src-list="allPreviewUrls"
              fit="cover"
              style="width: 100%; height: 100%"
            />
            <div v-else class="att-file-icon">
              <el-icon :size="32" color="#3b82f6"><Paperclip /></el-icon>
              <span>{{ getExt(item.originalName) }}</span>
            </div>
          </div>
          <div class="att-meta">
            <div class="att-name" :title="item.originalName">{{ item.originalName }}</div>
            <div class="att-tags">
              <el-tag size="small" effect="plain">{{ sectionLabel(item.sectionCode) }}</el-tag>
              <el-tag v-if="item.uploaderLabel" size="small" type="info" effect="plain">{{ item.uploaderLabel }}</el-tag>
              <span v-if="item.itemLabel" class="att-item-lbl">{{ item.itemLabel }}</span>
            </div>
            <div class="att-actions">
              <span class="att-size">{{ formatSize(item.fileSize) }}</span>
              <div>
                <el-button link type="primary" size="small" @click="downloadAttachment(item)">下载</el-button>
                <el-button v-if="canDeleteItem(item)" link type="danger" size="small" @click="deleteAttachment(item)">删除</el-button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import echarts from '@/utils/echarts'
import { ElMessage, ElMessageBox } from 'element-plus'
import { surveyApi, publicSurveyShareApi } from '@/api/loadsim'
import AiAssistButton from '@/components/ai/AiAssistButton.vue'

const props = defineProps({
  projectId: { type: Number, default: 0 },
  shareToken: { type: String, default: '' },
  fillerName: { type: String, default: '' },
  showChart: { type: Boolean, default: true },
  attachments: { type: Array, default: () => [] },
  completeness: { type: Object, default: () => ({}) },
  metrics: { type: Object, default: () => ({}) },
  sections: { type: Array, default: () => [] },
  canEdit: { type: Boolean, default: true },
  canAi: { type: Boolean, default: false },
  canRemove: { type: Boolean, default: false }
})

const emit = defineEmits(['jump-section', 'attachments-changed', 'attachment-uploaded', 'attachment-deleted', 'ai-extract-attachments'])

const canDeleteItem = (item) => {
  if (props.shareToken) {
    return props.canEdit && Boolean(item?.canDelete)
  }
  return props.canRemove
}

const sectionOptions = [
  { label: '总体与产权/屋顶', value: 'GENERAL' },
  { label: '电力与电费账单', value: 'ELECTRICITY' },
  { label: '水费与水龙头', value: 'WATER' },
  { label: '燃气账单', value: 'GAS' },
  { label: '供暖/外立面/站址', value: 'HEATING' },
  { label: '生活热水铭牌', value: 'HOT_WATER' },
  { label: '照明灯具', value: 'LIGHTING' },
  { label: '空调机组铭牌', value: 'HVAC' },
  { label: '物业运维合同', value: 'OPERATION' },
  { label: '其他踏勘资料', value: 'OTHER' }
]

const uploadForm = ref({ sectionCode: 'HEATING', itemLabel: '' })
const uploading = ref(false)
const imageUrls = ref({})
const trendChartRef = ref(null)
let chartInst = null
let resizeObserver = null

const allPreviewUrls = computed(() => Object.values(imageUrls.value))

const sectionLabel = (code) => {
  return sectionOptions.find((o) => o.value === code)?.label || code || '其他'
}

const sectionPct = (key) => {
  return props.completeness?.sectionStats?.[key]?.pct ?? 0
}
const sectionCountText = (key) => {
  const st = props.completeness?.sectionStats?.[key]
  if (!st) return '-'
  return `${st.filled}/${st.total}`
}

const revokeAllUrls = () => {
  for (const url of Object.values(imageUrls.value)) {
    try {
      URL.revokeObjectURL(url)
    } catch (_) {}
  }
  imageUrls.value = {}
}

const loadImageThumbnails = async () => {
  const currentIds = new Set((props.attachments || []).filter((a) => a.isImage === 1).map((a) => a.fileId))
  for (const [id, url] of Object.entries(imageUrls.value)) {
    if (!currentIds.has(Number(id))) {
      URL.revokeObjectURL(url)
      delete imageUrls.value[id]
    }
  }
  for (const att of props.attachments || []) {
    if (att.isImage === 1 && !imageUrls.value[att.fileId]) {
      try {
        const res = props.shareToken
          ? await publicSurveyShareApi.fetchFileBlob(props.shareToken, att.fileId, false)
          : await surveyApi.fetchFileBlob(att.fileId, false)
        const blobUrl = URL.createObjectURL(res.data)
        imageUrls.value = { ...imageUrls.value, [att.fileId]: blobUrl }
      } catch (_) {}
    }
  }
}

const handleCustomUpload = async ({ file }) => {
  uploading.value = true
  try {
    const res = props.shareToken
      ? await publicSurveyShareApi.uploadFile(
          props.shareToken,
          uploadForm.value.sectionCode,
          uploadForm.value.itemLabel,
          file,
          props.fillerName
        )
      : await surveyApi.uploadFile(props.projectId, uploadForm.value.sectionCode, uploadForm.value.itemLabel, file)
    ElMessage.success(`已上传：${file.name}`)
    emit('attachment-uploaded', res?.data)
    emit('attachments-changed')
  } catch (e) {
    if (props.shareToken) {
      ElMessage.error(e?.message || '附件上传失败')
    }
  } finally {
    uploading.value = false
  }
}

const downloadAttachment = async (item) => {
  try {
    const res = props.shareToken
      ? await publicSurveyShareApi.fetchFileBlob(props.shareToken, item.fileId, true)
      : await surveyApi.fetchFileBlob(item.fileId, true)
    const url = URL.createObjectURL(res.data)
    const a = document.createElement('a')
    a.href = url
    a.download = item.originalName || 'attachment'
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    URL.revokeObjectURL(url)
  } catch (e) {
    if (props.shareToken) {
      ElMessage.error(e?.message || '附件下载失败')
    }
  }
}

const deleteAttachment = async (item) => {
  try {
    await ElMessageBox.confirm(`确认删除附件「${item.originalName}」吗？`, '提示', { type: 'warning' })
    const res = props.shareToken
      ? await publicSurveyShareApi.deleteFile(props.shareToken, item.fileId)
      : await surveyApi.deleteFile(item.fileId)
    ElMessage.success('附件已删除')
    emit('attachment-deleted', { fileId: item.fileId, data: res?.data })
    emit('attachments-changed')
  } catch (e) {
    if (e !== 'cancel' && e !== 'close' && props.shareToken) {
      ElMessage.error(e?.message || '删除附件失败')
    }
  }
}

const getExt = (name) => {
  const i = String(name || '').lastIndexOf('.')
  return i >= 0 ? name.slice(i + 1).toUpperCase() : 'FILE'
}

const formatSize = (sz) => {
  const n = Number(sz || 0)
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / (1024 * 1024)).toFixed(2)} MB`
}

const validTrend = computed(() => {
  const raw = Array.isArray(props.metrics?.annualTrend) ? props.metrics.annualTrend : []
  return raw.filter((t) => Number(t?.totalWan || 0) > 0)
})

const hasTrendData = computed(() => validTrend.value.length > 0)

const handleChartResize = () => {
  if (!hasTrendData.value) return
  const el = trendChartRef.value
  if (!el || el.clientWidth <= 0 || el.clientHeight <= 0) return
  if (!chartInst) {
    renderTrendChart()
  } else {
    chartInst.resize()
  }
}

const renderTrendChart = async () => {
  await nextTick()
  if (!hasTrendData.value) return
  const el = trendChartRef.value
  if (!el || el.clientWidth <= 0 || el.clientHeight <= 0) return
  if (!chartInst) {
    chartInst = echarts.init(el)
  }
  const trend = validTrend.value
  const years = trend.map((t) => `${t.year}年`)
  chartInst.setOption({
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: { type: 'scroll', top: 4, data: ['电费', '水费', '燃气费', '供暖费'] },
    grid: { left: 16, right: 20, top: 48, bottom: 24, containLabel: true },
    xAxis: { type: 'category', data: years },
    yAxis: { type: 'value', name: '万元' },
    series: [
      { name: '电费', type: 'bar', stack: 'total', barMaxWidth: 42, data: trend.map((t) => t.elecWan), itemStyle: { color: '#3b82f6' } },
      { name: '水费', type: 'bar', stack: 'total', barMaxWidth: 42, data: trend.map((t) => t.waterWan), itemStyle: { color: '#06b6d4' } },
      { name: '燃气费', type: 'bar', stack: 'total', barMaxWidth: 42, data: trend.map((t) => t.gasWan), itemStyle: { color: '#f59e0b' } },
      { name: '供暖费', type: 'bar', stack: 'total', barMaxWidth: 42, data: trend.map((t) => t.heatingWan), itemStyle: { color: '#ef4444' } }
    ]
  }, true)
  chartInst.resize()
}

watch(() => props.attachments, loadImageThumbnails, { immediate: true, deep: true })
watch(() => props.metrics, renderTrendChart, { deep: true })

onMounted(() => {
  renderTrendChart()
  if (typeof ResizeObserver !== 'undefined' && trendChartRef.value) {
    resizeObserver = new ResizeObserver(() => {
      handleChartResize()
    })
    resizeObserver.observe(trendChartRef.value)
  }
  window.addEventListener('resize', handleChartResize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleChartResize)
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  }
  revokeAllUrls()
  if (chartInst) {
    chartInst.dispose()
    chartInst = null
  }
})
</script>

<style scoped>
.sub-card {
  margin-bottom: 14px;
}
.sub-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  font-weight: 600;
}
.sec-progress-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 5px 6px;
  border-radius: 6px;
  cursor: pointer;
}
.sec-progress-row:hover {
  background: rgba(255, 255, 255, 0.68);
}
.sec-name {
  width: 96px;
  font-size: 12.5px;
  color: #334155;
  flex-shrink: 0;
}
.sec-cnt {
  width: 44px;
  text-align: right;
  font-size: 12px;
  color: #64748b;
}
.attachment-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 12px;
}
.att-card {
  border: 1px solid rgba(255, 255, 255, 0.84);
  border-radius: 12px;
  overflow: hidden;
  background: rgba(255, 255, 255, 0.62);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.9), 0 4px 12px -4px rgba(15, 23, 42, 0.06);
}
.att-thumb {
  height: 130px;
  background: rgba(241, 245, 249, 0.65);
  display: flex;
  align-items: center;
  justify-content: center;
}
.att-file-icon {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: #475569;
  font-weight: 600;
}
.att-meta {
  padding: 8px 10px;
}
.att-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.att-tags {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 5px 0;
  flex-wrap: wrap;
}
.att-item-lbl {
  font-size: 11.5px;
  color: #64748b;
}
.att-actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.att-size {
  font-size: 11px;
  color: #94a3b8;
}
@media (max-width: 640px) {
  .sec-name {
    width: 82px;
    font-size: 12px;
  }
  .attachment-grid {
    grid-template-columns: repeat(auto-fill, minmax(152px, 1fr));
    gap: 8px;
  }
  .att-thumb {
    height: 108px;
  }
}
</style>
