<template>
  <div class="public-survey-shell">
    <!-- 顶部吸顶栏 -->
    <header class="public-topbar">
      <div class="topbar-inner">
        <div class="brand-group">
          <EnergyLogo v-if="SHOW_ENTERPRISE_BRAND" :size="32" glow />
          <div v-else class="brand-icon-box">
            <el-icon :size="19" color="#ffffff"><DocumentChecked /></el-icon>
          </div>
          <div class="brand-titles">
            <div class="brand-main">
              {{ survey.projectName || '能源费用托管项目调研收资表' }}
              <el-tag v-if="survey.templateShortLabel" size="small" effect="dark" style="margin-left: 6px">
                {{ survey.templateShortLabel }}
              </el-tag>
              <el-tag v-if="!loadError" size="small" :type="statusTagType" effect="light" style="margin-left: 6px">
                {{ statusLabel }}
              </el-tag>
            </div>
            <div class="brand-sub">
              {{ survey.templateTitle || '免登录在线收资填报' }}
              <span v-if="survey.regionName"> · {{ survey.regionName }}</span>
            </div>
          </div>
        </div>

        <div v-if="!loadError" class="topbar-actions">
          <!-- 自动保存状态胶囊 -->
          <div class="autosave-pill" :class="`is-${autoSaveStatus}`">
            <span v-if="autoSaveStatus === 'saved'" class="pill-dot dot-green"></span>
            <span v-else-if="autoSaveStatus === 'dirty'" class="pill-dot dot-amber"></span>
            <el-icon v-else-if="autoSaveStatus === 'saving'" class="is-loading"><Loading /></el-icon>
            <span v-else-if="autoSaveStatus === 'error'" class="pill-dot dot-red"></span>
            <el-icon v-else-if="autoSaveStatus === 'readonly'"><Lock /></el-icon>
            <span>{{ autoSaveText }}</span>
            <el-button
              v-if="autoSaveStatus === 'error'"
              link
              type="danger"
              size="small"
              style="margin-left: 4px; font-weight: 700"
              @click="flushAutoSave({ manual: true })"
            >
              立即重试
            </el-button>
          </div>

          <el-segmented v-model="viewMode" :options="viewModeOptions" size="small" />

          <el-button
            v-if="!shareMeta.readOnly"
            size="small"
            type="primary"
            :loading="manualSaving"
            @click="flushAutoSave({ manual: true })"
          >
            <el-icon><FolderChecked /></el-icon> 立即保存
          </el-button>
          <el-button
            v-if="!shareMeta.readOnly && survey.surveyStatus !== 'COMPLETED'"
            size="small"
            type="success"
            :loading="manualSaving"
            @click="handleMarkCompleted"
          >
            <el-icon><CircleCheck /></el-icon> 提交完成
          </el-button>
        </div>
      </div>
    </header>

    <!-- 链接失效 / 不存在状态 -->
    <main class="public-main">
      <el-card v-if="loadError" shadow="never" class="error-card">
        <el-result icon="warning" title="当前分享链接暂不可用" :sub-title="loadError">
          <template #extra>
            <el-button type="primary" @click="loadPublicSurvey">重新检查</el-button>
          </template>
        </el-result>
      </el-card>

      <!-- 正常填报内容 -->
      <template v-else>
        <!-- 填报引导与只读提示 -->
        <el-alert
          v-if="shareMeta.readOnly"
          type="warning"
          show-icon
          :closable="false"
          style="margin-bottom: 12px"
          :title="shareMeta.readOnlyReason || '该收资表已完成审核归档，当前仅支持查看。'"
        />
        <el-alert
          v-else
          type="success"
          show-icon
          :closable="false"
          style="margin-bottom: 12px"
        >
          <template #title>
            <span>
              免登录在线填报已启用：停止输入约 1 秒后将<strong>自动保存</strong>，关闭或刷新页面后再次打开同一链接可继续补充。
            </span>
          </template>
          <template v-if="shareMeta.shareRemark" #default>
            <div style="margin-top: 4px; color: #1e293b">
              <strong>项目方填写提示：</strong>{{ shareMeta.shareRemark }}
            </div>
          </template>
        </el-alert>

        <!-- 填写人身份与进度条 -->
        <el-card shadow="never" class="identity-card">
          <div class="identity-bar">
            <div class="id-item">
              <span class="id-lbl">填报人姓名：</span>
              <el-input
                v-model="fillerName"
                :disabled="shareMeta.readOnly"
                size="small"
                placeholder="请输入您的姓名（便于沟通核对）"
                maxlength="32"
                style="width: 210px"
              />
            </div>
            <div class="id-item">
              <span class="id-lbl">踏勘/填报日期：</span>
              <el-date-picker
                v-model="survey.surveyDate"
                :disabled="shareMeta.readOnly"
                type="date"
                value-format="YYYY-MM-DD"
                placeholder="选择日期"
                size="small"
                style="width: 145px"
              />
            </div>
            <div class="id-item" style="margin-left: auto">
              <el-tag v-if="shareMeta.expireTime" size="small" type="info" effect="plain">
                链接有效期至 {{ shareMeta.expireTime }}
              </el-tag>
              <el-tag v-else size="small" type="info" effect="plain">长期有效</el-tag>
              <el-button link type="primary" size="small" @click="missingDrawerVisible = true">
                查看待补齐条目 ({{ liveMissingCount }} 项)
              </el-button>
            </div>
          </div>
        </el-card>

        <!-- 6 张核心工程 KPI 卡片 -->
        <div class="survey-kpi-grid">
          <div class="kpi-card clickable" @click="missingDrawerVisible = true">
            <div class="kpi-title">收资完备率 (点击查缺)</div>
            <div class="kpi-num text-blue">{{ liveCompleteness.pct }}%</div>
            <div class="kpi-foot">已填 {{ liveCompleteness.filled }} / {{ liveCompleteness.total }} 项 · 缺 {{ liveMissingCount }} 项</div>
          </div>
          <div class="kpi-card">
            <div class="kpi-title">建筑 / 屋顶 / 供暖面积</div>
            <div class="kpi-num">{{ fmtNum(survey.surveyData.general.buildingAreaM2) }} <small>㎡</small></div>
            <div class="kpi-foot">
              屋顶 {{ fmtNum(survey.surveyData.general.roofAreaM2) }} · 供暖 {{ fmtNum(survey.surveyData.heating.heatingAreaM2) }} ㎡
            </div>
          </div>
          <div class="kpi-card">
            <div class="kpi-title">变压器总容量 / 电压</div>
            <div class="kpi-num text-indigo">{{ fmtNum(liveTransformerKva) }} <small>kVA</small></div>
            <div class="kpi-foot">{{ liveTransformerCount }} 台 · 电压 {{ survey.surveyData.electricity.voltageLevel || '-' }}</div>
          </div>
          <div class="kpi-card">
            <div class="kpi-title">年度水电气暖总费用</div>
            <el-tooltip
              v-if="livePastThreeYearFees.length === 1"
              placement="top"
              :content="formatYearFeeBreakdown(livePastThreeYearFees[0]) || `${livePastThreeYearFees[0].year}年合计 ${fmtNum(livePastThreeYearFees[0].totalWan)} 万元`"
            >
              <div class="kpi-num text-amber">
                {{ fmtNum(livePastThreeYearFees[0].totalWan) }} <small>万元 ({{ livePastThreeYearFees[0].year }})</small>
              </div>
            </el-tooltip>
            <div v-else-if="livePastThreeYearFees.length > 1" class="kpi-year-list">
              <el-tooltip
                v-for="yf in livePastThreeYearFees"
                :key="yf.year"
                placement="top"
                :content="formatYearFeeBreakdown(yf) || `${yf.year}年合计 ${fmtNum(yf.totalWan)} 万元`"
              >
                <div class="kpi-year-row">
                  <span class="ky-yr">{{ yf.year }}年</span>
                  <span class="ky-val text-amber">{{ fmtNum(yf.totalWan) }} <small>万</small></span>
                </div>
              </el-tooltip>
            </div>
            <div v-else-if="liveCurrentYearTotalFee" class="kpi-num text-amber">
              {{ fmtNum(liveCurrentYearTotalFee) }} <small>万元 ({{ currentYearLabel }})</small>
            </div>
            <div v-else class="kpi-num text-amber">- <small>万元</small></div>
            <div class="kpi-foot">{{ liveEnergyFootText }}</div>
          </div>
          <div class="kpi-card">
            <div class="kpi-title">热泵匹数初判建议</div>
            <div class="kpi-num text-emerald">{{ liveHpAdvice || '待判定' }}</div>
            <div class="kpi-foot">&lt;6000㎡ 建议30匹，≥6000㎡ 建议60匹</div>
          </div>
          <div class="kpi-card clickable" @click="jumpToSection('attachments')">
            <div class="kpi-title">现场照片与附件资料</div>
            <div class="kpi-num">{{ survey.attachments?.length || 0 }} <small>份</small></div>
            <div class="kpi-foot">{{ shareMeta.allowUpload ? '点击直达照片铭牌上传区' : '点击查看已归档资料' }}</div>
          </div>
        </div>

        <!-- 主体表单 / 标准4列对照 -->
        <SurveyFormWorkspace
          v-if="viewMode === 'FORM'"
          v-model:active-section="activeSection"
          :survey="survey"
          :can-edit="!shareMeta.readOnly"
          :can-upload="Boolean(shareMeta.allowUpload) && !shareMeta.readOnly"
          :is-public="true"
          :share-token="shareToken"
          :filler-name="fillerName"
          :loading="loading"
          @attachment-uploaded="handleAttachmentUploaded"
          @attachment-deleted="handleAttachmentDeleted"
        />

        <SurveyStandardTablePreview
          v-else
          :template-title="survey.templateTitle"
          :rows="survey.standardRows || []"
          :show-export="false"
          :can-edit="!shareMeta.readOnly"
          @edit-section="jumpToSection"
        />
      </template>
    </main>

    <!-- 缺失项定位抽屉 -->
    <el-drawer v-model="missingDrawerVisible" title="待补齐调研条目清单" :size="isPhone ? '94vw' : '430px'">
      <el-alert
        type="info"
        :closable="false"
        style="margin-bottom: 12px"
        :title="`当前完备率 ${liveCompleteness.pct}%（${liveCompleteness.filled}/${liveCompleteness.total} 项），点击任意条目可直达对应表单填写。`"
      />
      <el-table :data="survey.completeness?.missingItems || []" border size="small" max-height="620">
        <el-table-column prop="section" label="类别" width="85" />
        <el-table-column prop="itemLabel" label="缺失条目" min-width="150" />
        <el-table-column label="定位" width="70" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="jumpFromDrawer(row.sectionKey)">去填</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup>
import { defineAsyncComponent, ref, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { publicSurveyShareApi } from '@/api/loadsim'
import { SHOW_ENTERPRISE_BRAND } from '@/config/brand'
import { useViewport } from '@/composables/useViewport'
import SurveyFormWorkspace from './survey/SurveyFormWorkspace.vue'
import SurveyStandardTablePreview from './survey/SurveyStandardTablePreview.vue'
import {
  getDefaultBillYears,
  getCurrentYear,
  computePastThreeYearFeesFromSurveyData,
  computeCurrentYearTotalFeeFromSurveyData,
  formatYearFeeBreakdown
} from './survey/surveyFieldOptions'

const EnergyLogo = defineAsyncComponent(() => import('@/components/EnergyLogo.vue'))

const route = useRoute()
const { isPhone } = useViewport()
const shareToken = computed(() => String(route.params.token || '').trim())

const viewMode = ref('FORM')
const viewModeOptions = [
  { label: '分模块填写', value: 'FORM' },
  { label: '标准4列总览', value: 'PREVIEW' }
]
const activeSection = ref('general')
const loading = ref(true)
const loadError = ref('')
const missingDrawerVisible = ref(false)
const manualSaving = ref(false)

const createBlankPublicSurvey = () => ({
  projectName: '',
  regionName: '',
  templateType: 'GOV_AGENCY',
  templateTitle: '能源费用托管项目调研收资表',
  templateShortLabel: '',
  surveyStatus: 'DRAFT',
  surveyDate: '',
  remark: '',
  sections: [],
  completeness: { pct: 0, filledCount: 0, totalCount: 0, sectionStats: {}, missingItems: [] },
  metrics: {},
  standardRows: [],
  attachments: [],
  surveyData: {
    general: { roofStructures: [] },
    electricity: { transformers: [], billYears: getDefaultBillYears(), annualFees: {}, annualKwhs: {}, monthlyFees: {}, monthlyKwhs: {}, ytdMonths: {} },
    gas: { hasGas: true, billYears: getDefaultBillYears(), annualFees: {}, annualVolumes: {} },
    water: { billYears: getDefaultBillYears(), annualFees: {}, annualTons: {}, monthlyFees: {}, monthlyTons: {}, mainUsages: [], faucets: [] },
    heating: { terminalTypes: [], billYears: getDefaultBillYears(), annualFees: {}, buildings: [], dailySchedule: {}, highCeilingSpaces: [], heatPumpSite: {}, cableToHeatPump: {} },
    hotWater: { enabled: false, supplyModes: [], equipments: [] },
    lighting: { oldLamps: [], parkingLamps: [] },
    hvac: { hvacTypes: [], splitAcList: [], centralChillers: [], coolingTowers: [], waterPumps: [], terminals: {}, vrf: {}, groupControl: {}, serviceScope: {}, purificationUnits: [] },
    operation: {}
  }
})

const survey = ref(createBlankPublicSurvey())
const shareMeta = ref({
  allowUpload: true,
  expireTime: null,
  shareRemark: '',
  lastSaveTime: null,
  lastFillerName: '',
  saveCount: 0,
  readOnly: false,
  readOnlyReason: ''
})
const fillerName = ref('')

// 自动保存状态机
const autoSaveStatus = ref('saved') // 'saved' | 'dirty' | 'saving' | 'error' | 'readonly'
const lastSavedClock = ref('')
const lastErrorMsg = ref('')

let isHydrating = true
let lastSavedSignature = ''
let debounceTimer = null
let savingInFlight = false
let pendingSaveAfterFlight = false
let pendingStatusOverride = ''

const formatNowClock = () => {
  const d = new Date()
  const pad = (n) => String(n).padStart(2, '0')
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

const autoSaveText = computed(() => {
  if (autoSaveStatus.value === 'readonly') return '已审核归档（只读）'
  if (autoSaveStatus.value === 'saving') return '正在自动保存...'
  if (autoSaveStatus.value === 'dirty') return '检测到修改，即将自动保存...'
  if (autoSaveStatus.value === 'error') return `保存失败${lastErrorMsg.value ? '：' + lastErrorMsg.value : ''}`
  if (lastSavedClock.value) return `已自动保存 ${lastSavedClock.value}`
  if (shareMeta.value.lastSaveTime) return `上次保存 ${String(shareMeta.value.lastSaveTime).slice(5, 16)}`
  return '自动保存已就绪'
})

const statusLabel = computed(() => {
  if (survey.value.surveyStatus === 'REVIEWED') return '已审核'
  if (survey.value.surveyStatus === 'COMPLETED') return '已完备'
  return '填报中'
})

const statusTagType = computed(() => {
  if (survey.value.surveyStatus === 'REVIEWED') return 'success'
  if (survey.value.surveyStatus === 'COMPLETED') return 'primary'
  return 'warning'
})

const liveCompleteness = computed(() => ({
  pct: survey.value.completeness?.pct ?? 0,
  filled: survey.value.completeness?.filledCount ?? 0,
  total: survey.value.completeness?.totalCount ?? 0
}))

const liveMissingCount = computed(() => (survey.value.completeness?.missingItems || []).length)

const liveTransformerKva = computed(() => {
  const trs = survey.value.surveyData?.electricity?.transformers || []
  const sum = trs.reduce((s, t) => s + Number(t?.capacityKva || 0) * Math.max(1, Number(t?.count || 1)), 0)
  return sum > 0 ? sum : survey.value.metrics?.transformerTotalKva
})

const liveTransformerCount = computed(() => {
  const trs = survey.value.surveyData?.electricity?.transformers || []
  const cnt = trs.reduce((s, t) => (Number(t?.capacityKva || 0) > 0 ? s + Math.max(1, Number(t?.count || 1)) : s), 0)
  return cnt > 0 ? cnt : (survey.value.metrics?.transformerCount || 0)
})

const liveHpAdvice = computed(() => {
  const h = survey.value.surveyData?.heating || {}
  if (h.recommendedHpUnit) return h.recommendedHpUnit
  const area = Number(h.hpBasisAreaM2 || h.heatingAreaM2 || survey.value.surveyData?.general?.buildingAreaM2 || 0)
  if (area > 0) return area < 6000 ? '30匹' : '60匹'
  return ''
})

const currentYearLabel = getCurrentYear()

const livePastThreeYearFees = computed(() => {
  const live = computePastThreeYearFeesFromSurveyData(survey.value.surveyData)
  const rawList = live.length > 0
    ? live
    : (Array.isArray(survey.value.metrics?.pastThreeYearFees) ? survey.value.metrics.pastThreeYearFees : [])
  return rawList
    .filter((item) => Number(item?.totalWan || 0) > 0)
    .slice()
    .sort((a, b) => Number(b.year) - Number(a.year))
})

const liveCurrentYearTotalFee = computed(() => {
  const live = computeCurrentYearTotalFeeFromSurveyData(survey.value.surveyData)
  if (live !== null) return live
  const saved = Number(survey.value.metrics?.ytdTotalEnergyFeeWan || 0)
  return saved > 0 ? saved : null
})

const liveEnergyFootText = computed(() => {
  const m = survey.value.metrics || {}
  if (m.ytdElecMonths) {
    return `今年已产生(${m.ytdElecMonths}月)：${fmtNum(m.ytdElecFeeWan)}万 / ${fmtNum(m.ytdElecKwhWan)}万kWh`
  }
  if (liveCurrentYearTotalFee.value) {
    return `${currentYearLabel}年已产生：${fmtNum(liveCurrentYearTotalFee.value)} 万元`
  }
  const latestPast = livePastThreeYearFees.value[0]
  const area = Number(survey.value.surveyData?.general?.buildingAreaM2 || 0)
  if (latestPast && area > 0) {
    const perM2 = Math.round(((Number(latestPast.totalWan) * 10000) / area) * 100) / 100
    return `单方能耗(${latestPast.year})：${perM2} 元/㎡`
  }
  if (m.feePerM2Yuan != null) {
    return `单方能耗费：${m.feePerM2Yuan} 元/㎡·年`
  }
  return '自动保存后核算'
})

const serializeDraftState = (statusOverride) => {
  return JSON.stringify({
    surveyData: survey.value.surveyData,
    remark: survey.value.remark || '',
    surveyDate: survey.value.surveyDate || '',
    fillerName: fillerName.value || '',
    surveyStatus: statusOverride || survey.value.surveyStatus || 'DRAFT'
  })
}

const buildSavePayload = (statusOverride) => ({
  fillerName: fillerName.value || '',
  surveyStatus: statusOverride || survey.value.surveyStatus || 'DRAFT',
  surveyDate: survey.value.surveyDate || '',
  remark: survey.value.remark || '',
  surveyData: survey.value.surveyData
})

const loadPublicSurvey = async () => {
  isHydrating = true
  loading.value = true
  loadError.value = ''
  try {
    const res = await publicSurveyShareApi.getDetail(shareToken.value)
    const data = res?.data
    if (!data) {
      loadError.value = '未获取到收资表内容'
      return
    }
    survey.value = {
      ...createBlankPublicSurvey(),
      ...data
    }
    shareMeta.value = data.shareMeta || shareMeta.value
    fillerName.value = shareMeta.value.lastFillerName || data.surveyData?.general?.contactName || ''
    autoSaveStatus.value = shareMeta.value.readOnly ? 'readonly' : 'saved'
    await nextTick()
    lastSavedSignature = serializeDraftState()
  } catch (e) {
    loadError.value = e?.message || '分享链接不存在或已失效'
  } finally {
    loading.value = false
    isHydrating = false
  }
}

const flushAutoSave = async (opts = {}) => {
  if (debounceTimer) {
    clearTimeout(debounceTimer)
    debounceTimer = null
  }
  if (shareMeta.value.readOnly || loadError.value) return

  if (savingInFlight) {
    pendingSaveAfterFlight = true
    if (opts.statusOverride) {
      pendingStatusOverride = opts.statusOverride
    }
    return
  }

  const targetStatus = opts.statusOverride || survey.value.surveyStatus || 'DRAFT'
  const snapshotSig = serializeDraftState(targetStatus)
  if (!opts.manual && !opts.statusOverride && snapshotSig === lastSavedSignature) {
    autoSaveStatus.value = 'saved'
    return
  }

  savingInFlight = true
  if (opts.manual) manualSaving.value = true
  autoSaveStatus.value = 'saving'
  lastErrorMsg.value = ''

  try {
    const payload = buildSavePayload(targetStatus)
    const res = await publicSurveyShareApi.save(shareToken.value, payload)
    const d = res?.data
    lastSavedSignature = snapshotSig
    if (d) {
      // 仅刷新统计/完备率/预览行与保存时间，严禁覆盖正在输入的 surveyData
      if (d.completeness) survey.value.completeness = d.completeness
      if (d.metrics) survey.value.metrics = d.metrics
      if (d.standardRows) survey.value.standardRows = d.standardRows
      if (d.surveyStatus) survey.value.surveyStatus = d.surveyStatus
      if (d.updateTime) survey.value.updateTime = d.updateTime
      if (d.lastSaveTime) shareMeta.value.lastSaveTime = d.lastSaveTime
      if (typeof d.saveCount === 'number') shareMeta.value.saveCount = d.saveCount
      if (d.lastFillerName !== undefined) shareMeta.value.lastFillerName = d.lastFillerName
    }
    lastSavedClock.value = formatNowClock()
    if (!pendingSaveAfterFlight && serializeDraftState() === lastSavedSignature) {
      autoSaveStatus.value = 'saved'
    } else {
      autoSaveStatus.value = 'dirty'
    }
    if (opts.manual) {
      ElMessage.success(opts.successMessage || '已保存当前填报内容！')
    }
  } catch (e) {
    if (e?.code === 404 || e?.code === 410) {
      loadError.value = e.message || '分享链接已失效'
    } else if (e?.code === 403) {
      shareMeta.value.readOnly = true
      shareMeta.value.readOnlyReason = e.message || '当前收资表不可编辑'
      autoSaveStatus.value = 'readonly'
      ElMessage.warning(shareMeta.value.readOnlyReason)
    } else {
      autoSaveStatus.value = 'error'
      lastErrorMsg.value = e?.message || '网络异常'
      if (opts.manual) {
        ElMessage.error(`保存失败：${lastErrorMsg.value}`)
      }
    }
  } finally {
    savingInFlight = false
    if (opts.manual) manualSaving.value = false
    if (pendingSaveAfterFlight) {
      pendingSaveAfterFlight = false
      const nextStatus = pendingStatusOverride
      pendingStatusOverride = ''
      flushAutoSave({ statusOverride: nextStatus || undefined })
    }
  }
}

const handleMarkCompleted = async () => {
  try {
    await ElMessageBox.confirm(
      '确认标记为「已完备」提交给项目团队吗？标记后仍可随时通过本链接继续修改并自动保存。',
      '提交完成确认',
      { type: 'info', confirmButtonText: '确认提交', cancelButtonText: '继续填写' }
    )
    await flushAutoSave({
      manual: true,
      statusOverride: 'COMPLETED',
      successMessage: '已提交完成！后续仍可随时打开本链接修改补充。'
    })
  } catch (_) {}
}

const handleAttachmentUploaded = (data) => {
  if (data?.file) {
    const list = Array.isArray(survey.value.attachments) ? survey.value.attachments : []
    survey.value.attachments = [data.file, ...list]
  }
  if (data?.completeness) {
    survey.value.completeness = data.completeness
  }
}

const handleAttachmentDeleted = ({ fileId, data }) => {
  if (Array.isArray(survey.value.attachments)) {
    survey.value.attachments = survey.value.attachments.filter((a) => a.fileId !== fileId)
  }
  if (data?.completeness) {
    survey.value.completeness = data.completeness
  }
}

const jumpToSection = (key) => {
  viewMode.value = 'FORM'
  if (key) activeSection.value = key
}

const jumpFromDrawer = (key) => {
  missingDrawerVisible.value = false
  jumpToSection(key)
}

const fmtNum = (v) => {
  if (v === null || v === undefined || v === '') return '-'
  const n = Number(v)
  return Number.isFinite(n) ? n.toLocaleString('zh-CN', { maximumFractionDigits: 2 }) : '-'
}

watch(
  [() => survey.value.surveyData, () => survey.value.remark, () => survey.value.surveyDate, fillerName],
  () => {
    if (isHydrating || shareMeta.value.readOnly || loadError.value) return
    const currentSig = serializeDraftState()
    if (currentSig === lastSavedSignature) {
      if (autoSaveStatus.value === 'dirty') {
        autoSaveStatus.value = 'saved'
      }
      return
    }
    autoSaveStatus.value = 'dirty'
    if (debounceTimer) clearTimeout(debounceTimer)
    debounceTimer = setTimeout(() => {
      flushAutoSave()
    }, 1200)
  },
  { deep: true }
)

const saveWithKeepalive = () => {
  if (isHydrating || shareMeta.value.readOnly || loadError.value) return
  const sig = serializeDraftState()
  if (sig === lastSavedSignature) return
  if (debounceTimer) {
    clearTimeout(debounceTimer)
    debounceTimer = null
  }
  const body = JSON.stringify(buildSavePayload())
  try {
    if (new Blob([body]).size > 60000) {
      flushAutoSave()
      return
    }
    fetch(`/api/public/survey-share/${encodeURIComponent(shareToken.value)}/save`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body,
      keepalive: true
    })
      .then(async (resp) => {
        if (!resp.ok) {
          autoSaveStatus.value = 'error'
          return
        }
        const json = await resp.json().catch(() => null)
        if (json && json.code === 200) {
          lastSavedSignature = sig
          lastSavedClock.value = formatNowClock()
          autoSaveStatus.value = 'saved'
        } else {
          autoSaveStatus.value = 'error'
        }
      })
      .catch(() => {
        autoSaveStatus.value = 'error'
      })
  } catch (_) {}
}

const handleVisibilityChange = () => {
  if (document.visibilityState === 'hidden') {
    saveWithKeepalive()
  }
}

const handlePageHide = () => {
  saveWithKeepalive()
}

const handleBeforeUnload = (e) => {
  if (isHydrating || shareMeta.value.readOnly || loadError.value) return
  if (savingInFlight || serializeDraftState() !== lastSavedSignature) {
    e.preventDefault()
    e.returnValue = ''
  }
}

watch(shareToken, () => {
  loadPublicSurvey()
})

onMounted(() => {
  loadPublicSurvey()
  document.addEventListener('visibilitychange', handleVisibilityChange)
  window.addEventListener('pagehide', handlePageHide)
  window.addEventListener('beforeunload', handleBeforeUnload)
})

onBeforeUnmount(() => {
  if (debounceTimer) {
    clearTimeout(debounceTimer)
    debounceTimer = null
  }
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  window.removeEventListener('pagehide', handlePageHide)
  window.removeEventListener('beforeunload', handleBeforeUnload)
})
</script>

<style scoped>
.public-survey-shell {
  min-height: 100vh;
  background:
    radial-gradient(circle at 12% 10%, rgba(56, 189, 248, 0.16) 0%, rgba(56, 189, 248, 0) 42%),
    radial-gradient(circle at 86% 12%, rgba(37, 99, 235, 0.14) 0%, rgba(37, 99, 235, 0) 44%),
    linear-gradient(145deg, #edf4fc 0%, #e8f1fb 52%, #eef7f5 100%);
  display: flex;
  flex-direction: column;
}
.public-topbar {
  position: sticky;
  top: 0;
  z-index: 40;
  background: rgba(255, 255, 255, 0.88);
  backdrop-filter: blur(20px) saturate(175%);
  -webkit-backdrop-filter: blur(20px) saturate(175%);
  color: #0b1730;
  border-bottom: 1px solid rgba(148, 163, 184, 0.24);
  box-shadow: 0 6px 20px -10px rgba(15, 23, 42, 0.1);
}
.topbar-inner {
  max-width: 1440px;
  margin: 0 auto;
  padding: 10px 18px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.brand-group {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.brand-icon-box {
  width: 34px;
  height: 34px;
  border-radius: 9px;
  background: linear-gradient(135deg, #1e3a8a, #2563eb);
  box-shadow: 0 4px 10px rgba(29, 78, 216, 0.24);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.brand-titles {
  min-width: 0;
}
.brand-main {
  font-size: 15.5px;
  font-weight: 700;
  color: #0b1730;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
}
.brand-sub {
  font-size: 12px;
  color: #64748b;
  margin-top: 2px;
}
.topbar-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.autosave-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 500;
  background: rgba(241, 245, 249, 0.88);
  border: 1px solid rgba(148, 163, 184, 0.3);
  color: #475569;
}
.autosave-pill.is-saved {
  background: rgba(236, 253, 245, 0.9);
  border-color: rgba(110, 231, 183, 0.72);
  color: #047857;
}
.autosave-pill.is-dirty {
  background: rgba(255, 251, 235, 0.92);
  border-color: rgba(252, 211, 77, 0.78);
  color: #b45309;
}
.autosave-pill.is-saving {
  background: rgba(239, 246, 255, 0.92);
  border-color: rgba(147, 197, 253, 0.78);
  color: #1d4ed8;
}
.autosave-pill.is-error {
  background: rgba(254, 242, 242, 0.94);
  border-color: rgba(252, 165, 165, 0.8);
  color: #b91c1c;
}
.pill-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  display: inline-block;
}
.dot-green { background: #10b981; }
.dot-amber { background: #f59e0b; }
.dot-red { background: #ef4444; }
.public-main {
  max-width: 1440px;
  width: 100%;
  margin: 0 auto;
  padding: 16px 18px 28px;
  box-sizing: border-box;
  flex: 1;
}
.error-card {
  max-width: 560px;
  margin: 48px auto;
}
.identity-card {
  margin-bottom: 14px;
}
.identity-bar {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}
.id-item {
  display: flex;
  align-items: center;
  gap: 6px;
}
.id-lbl {
  font-size: 12.5px;
  font-weight: 600;
  color: #475569;
  white-space: nowrap;
}
.survey-kpi-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}
.kpi-card {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  background: rgba(255, 255, 255, 0.86);
  border: 1px solid rgba(255, 255, 255, 0.88);
  border-radius: 14px;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.94), 0 8px 22px -10px rgba(15, 23, 42, 0.08);
  padding: 12px 14px;
  min-width: 0;
  height: 100%;
  box-sizing: border-box;
}
.kpi-card.clickable {
  cursor: pointer;
  transition: border-color 0.15s ease, transform 0.15s ease, box-shadow 0.15s ease;
}
.kpi-card.clickable:hover {
  border-color: rgba(59, 130, 246, 0.4);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.96), 0 14px 28px -10px rgba(29, 78, 216, 0.14);
  transform: translateY(-1px);
}
.kpi-title {
  font-size: 12px;
  color: #64748b;
}
.kpi-num {
  font-size: 20px;
  font-weight: 700;
  color: #0f172a;
  margin: 4px 0;
}
.kpi-num small {
  font-size: 12px;
  font-weight: 500;
  color: #64748b;
}
.kpi-year-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin: 4px 0;
}
.kpi-year-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 6px;
  line-height: 1.25;
  cursor: default;
}
.ky-yr {
  font-size: 11.5px;
  color: #64748b;
  font-weight: 500;
}
.ky-val {
  font-family: var(--es-font-mono, monospace);
  font-variant-numeric: tabular-nums;
  font-size: 14px;
  font-weight: 700;
}
.ky-val small {
  font-size: 11px;
  font-weight: 500;
  color: #64748b;
}
.kpi-foot {
  font-size: 11.5px;
  color: #64748b;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.text-blue { color: #1d4ed8; }
.text-indigo { color: #1e3a8a; }
.text-amber { color: #d97706; }
.text-emerald { color: #059669; }
@media (max-width: 1439px) {
  .survey-kpi-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}
@media (max-width: 991px) {
  .survey-kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 768px) {
  .topbar-inner {
    padding: 8px 10px;
    padding-top: calc(8px + env(safe-area-inset-top));
    gap: 8px;
  }
  .brand-sub {
    display: none;
  }
  .brand-main {
    font-size: 14px;
  }
  .topbar-actions {
    width: 100%;
    gap: 6px;
  }
  .topbar-actions .el-button + .el-button {
    margin-left: 0;
  }
  .public-main {
    padding: 10px 10px calc(24px + env(safe-area-inset-bottom));
  }
  .identity-bar {
    flex-direction: column;
    align-items: stretch;
    gap: 8px;
  }
  .id-item {
    width: 100%;
    margin-left: 0 !important;
    flex-wrap: wrap;
  }
  .id-item .el-input,
  .id-item .el-date-editor {
    flex: 1;
    width: auto !important;
    min-width: 0;
  }
  .kpi-card {
    padding: 10px;
  }
  .kpi-num {
    font-size: 16px;
  }
  .kpi-foot {
    white-space: normal;
    line-height: 1.35;
  }
}
</style>
