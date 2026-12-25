<template>
  <div class="survey-page">
    <!-- 顶部横幅与核心工具栏 -->
    <el-card shadow="never" class="box-card">
      <div class="survey-top-bar">
        <div class="title-block">
          <div class="es-banner-icon" style="width: 38px; height: 38px; border-radius: 10px">
            <el-icon :size="20"><DocumentChecked /></el-icon>
          </div>
          <div>
            <h3 class="page-title">
              <span>【{{ projectStore.currentProject?.projectName || '当前项目' }}】能源费用托管项目调研收资表</span>
              <el-tag size="small" :type="statusTagType" effect="dark">
                {{ statusLabel }}
              </el-tag>
              <el-tag
                v-if="projectLocationBadge"
                size="small"
                type="success"
                effect="plain"
              >
                <el-icon style="margin-right: 3px; vertical-align: -1px"><Location /></el-icon>{{ projectLocationBadge }}
              </el-tag>
            </h3>
            <p class="page-sub">
              完整覆盖 <strong>学校 / 医院 / 机关单位</strong> 三类收资表；支持 1:1 官方 4 列 Excel/CSV 模板导入导出、现场照片铭牌归档与项目日历自动联动。
            </p>
          </div>
        </div>

        <div class="action-block">
          <el-segmented v-model="viewMode" :options="viewModeOptions" size="small" />
          <el-button v-if="canEdit" type="primary" :loading="saving" @click="handleSave">
            <el-icon><FolderChecked /></el-icon> 保存收资表
          </el-button>
          <AiAssistButton
            v-if="canAi"
            scene-code="SURVEY_EXTRACT"
            label="AI 资料抽取预填"
            :plain="false"
            size="default"
            @click="openAiDrawer('extract', false)"
          />
          <el-button plain @click="openAiDrawer('validate', false)">
            <el-icon><CircleCheck /></el-icon> 逻辑体检
          </el-button>
          <el-button
            v-if="canShare"
            type="primary"
            plain
            @click="openShareDialog(effectiveProjectId, projectStore.currentProject?.projectName)"
          >
            <el-icon><Share /></el-icon> 分享给业主填报
          </el-button>
          <el-upload
            v-if="canEdit && canExport"
            :show-file-list="false"
            :http-request="handleImportFile"
            accept=".xlsx,.xls,.csv"
          >
            <el-button type="warning" plain :loading="importing">
              <el-icon><Upload /></el-icon> 导入填报表
            </el-button>
          </el-upload>
          <el-dropdown v-if="canExport" @command="handleExportCommand">
            <el-button type="success" plain>
              <el-icon><Download /></el-icon> 导出 / 模板 <el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="excel">导出本项目收资表 (.xlsx 5表台账)</el-dropdown-item>
                <el-dropdown-item command="csv">导出本项目标准 4 列 CSV</el-dropdown-item>
                <el-dropdown-item divided command="blank-excel">下载【{{ currentTemplateShort }}】空白模板 (.xlsx)</el-dropdown-item>
                <el-dropdown-item command="blank-csv">下载【{{ currentTemplateShort }}】空白模板 (.csv)</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-button v-if="canEdit" plain @click="openSyncDialog">
            <el-icon><Connection /></el-icon> 同步至项目/日历
          </el-button>
        </div>
      </div>

      <!-- 模板切换与踏勘信息条 -->
      <div class="meta-strip">
        <div class="meta-group">
          <span class="meta-lbl">调研模板类型：</span>
          <el-radio-group :model-value="survey.templateType" :disabled="!canEdit" size="small" @change="handleSwitchTemplate">
            <el-radio-button label="SCHOOL">学校</el-radio-button>
            <el-radio-button label="HOSPITAL">医院</el-radio-button>
            <el-radio-button label="GOV_AGENCY">机关单位</el-radio-button>
          </el-radio-group>
        </div>
        <div class="meta-group">
          <span class="meta-lbl">填报状态：</span>
          <el-select v-model="survey.surveyStatus" :disabled="!canEdit" size="small" style="width: 110px">
            <el-option label="草稿" value="DRAFT" />
            <el-option label="已完备" value="COMPLETED" />
            <el-option label="已审核" value="REVIEWED" />
          </el-select>
        </div>
        <div class="meta-group">
          <span class="meta-lbl">踏勘日期：</span>
          <el-date-picker
            v-model="survey.surveyDate"
            :disabled="!canEdit"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择日期"
            size="small"
            style="width: 135px"
          />
        </div>
        <div class="meta-group">
          <span class="meta-lbl">踏勘人：</span>
          <el-input v-model="survey.surveyorName" :disabled="!canEdit" size="small" placeholder="姓名" style="width: 110px" />
        </div>
        <div v-if="survey.updateTime" class="meta-group" style="margin-left: auto; font-size: 12px; color: #64748b">
          最近保存：{{ survey.updateTime }} ({{ survey.updateBy || 'admin' }})
        </div>
      </div>
    </el-card>

    <!-- 6 张核心工程 KPI 卡片（CSS Grid 响应式 6/3/2 列，避免中间屏宽换行挤压） -->
    <div v-if="viewMode !== 'OVERVIEW'" class="survey-kpi-grid">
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
        <div class="kpi-foot">点击直达照片铭牌上传区</div>
      </div>
    </div>

    <!-- 视图 1：分模块结构化填写 -->
    <SurveyFormWorkspace
      v-if="viewMode === 'FORM'"
      v-model:active-section="activeSection"
      :survey="survey"
      :project-id="effectiveProjectId"
      :can-edit="canEdit"
      :can-upload="canEdit"
      :can-ai="canAi"
      :can-remove="canRemove"
      :loading="loading"
      @attachment-uploaded="handleAttachmentUploaded"
      @attachment-deleted="handleAttachmentDeleted"
      @ai-extract-attachments="openAiDrawer('extract', true)"
    />

    <!-- 视图 2：标准 4 列对照预览 -->
    <SurveyStandardTablePreview
      v-else-if="viewMode === 'PREVIEW'"
      :template-title="survey.templateTitle"
      :rows="survey.standardRows || []"
      :show-export="canExport"
      :can-edit="canEdit"
      @export-excel="handleExportCommand('excel')"
      @export-csv="handleExportCommand('csv')"
      @edit-section="jumpToSection"
    />

    <!-- 视图 3：区域收资进度总览 -->
    <SurveyRollupOverview
      v-else
      :can-edit="canEdit"
      :can-export="canExport"
      :can-share="canShare"
      @select-project="handleSelectProjectFromOverview"
      @share-project="openShareDialog($event.projectId, $event.projectName)"
    />

    <!-- 缺失项定位抽屉 -->
    <el-drawer v-model="missingDrawerVisible" title="待补齐调研条目清单" :size="isPhone ? '94vw' : '480px'">
      <el-alert
        type="info"
        :closable="false"
        style="margin-bottom: 10px"
        :title="`当前完备率 ${liveCompleteness.pct}%（${liveCompleteness.filled}/${liveCompleteness.total} 项），点击任意条目可直达对应表单填写。`"
      />
      <div style="display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 12px">
        <el-button size="small" type="primary" plain @click="copyMissingChecklistQuick">
          <el-icon><CopyDocument /></el-icon> 一键复制发给业主
        </el-button>
        <AiAssistButton
          v-if="canAi"
          scene-code="SURVEY_EXTRACT"
          label="用 AI 从资料补齐"
          @click="openAiDrawerFromMissing"
        />
      </div>
      <el-table :data="survey.completeness?.missingItems || []" border size="small" max-height="600">
        <el-table-column prop="section" label="类别" width="85" />
        <el-table-column prop="itemLabel" label="缺失条目" min-width="150" />
        <el-table-column label="定位" width="70" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="jumpFromDrawer(row.sectionKey)">
              {{ canEdit ? '去填' : '查看' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <!-- AI 资料抽取、矛盾体检与补数清单抽屉（仅内部收资页挂载） -->
    <SurveyAiExtractDrawer
      v-model="aiDrawerVisible"
      :project-id="effectiveProjectId"
      :project-name="projectStore.currentProject?.projectName || ''"
      :survey="survey"
      :can-edit="canEdit"
      :can-ai="canAi"
      :initial-tab="aiDrawerInitialTab"
      :preselect-attachments="aiDrawerPreselectAttachments"
      @applied="handleAiApplied"
      @attachments-saved="handleAiAttachmentsSaved"
      @jump-section="jumpToSection"
    />

    <!-- 同步至项目与工作日历弹窗 -->
    <el-dialog v-model="syncDialogVisible" title="将收资表基础信息同步至项目及日历" width="480px">
      <el-form :model="syncForm" label-width="135px" size="default">
        <el-form-item label="目标年份(寒暑假)">
          <el-input-number v-model="syncForm.year" :min="2020" :max="2035" />
        </el-form-item>
        <el-form-item label="同步项目场景画像">
          <el-switch v-model="syncForm.syncSceneType" active-text="学校/医院/办公自动匹配" />
        </el-form-item>
        <el-form-item label="同步电压等级">
          <el-switch v-model="syncForm.syncVoltageLevel" active-text="带入电力电压等级" />
        </el-form-item>
        <el-form-item v-if="survey.templateType === 'SCHOOL'" label="同步学校寒暑假">
          <el-switch v-model="syncForm.syncVacations" active-text="写入项目工作日历(VACATION)" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="syncDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="syncing" @click="submitSyncProject">确认同步</el-button>
      </template>
    </el-dialog>

    <!-- 分享给业主免登录填报弹窗 -->
    <SurveyShareDialog
      v-model="shareDialogVisible"
      :project-id="shareTarget.projectId"
      :project-name="shareTarget.projectName"
    />
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { surveyApi } from '@/api/loadsim'
import { formatProjectLocationSummary, hasValidProjectCoords } from '@/utils/projectLocationUtils'
import { useViewport } from '@/composables/useViewport'
import SurveyFormWorkspace from './survey/SurveyFormWorkspace.vue'
import SurveyShareDialog from './survey/SurveyShareDialog.vue'
import SurveyStandardTablePreview from './survey/SurveyStandardTablePreview.vue'
import SurveyRollupOverview from './survey/SurveyRollupOverview.vue'
import SurveyAiExtractDrawer from './survey/SurveyAiExtractDrawer.vue'
import AiAssistButton from '@/components/ai/AiAssistButton.vue'
import { formatOwnerMissingChecklistText } from '@/utils/surveyAiUtils'
import {
  getDefaultBillYears,
  getCurrentYear,
  computePastThreeYearFeesFromSurveyData,
  computeCurrentYearTotalFeeFromSurveyData,
  formatYearFeeBreakdown
} from './survey/surveyFieldOptions'

const projectStore = useProjectStore()
const authStore = useAuthStore()
const { isPhone } = useViewport()

const canEdit = computed(() => authStore.hasPermi('loadsim:survey:edit'))
const projectLocationBadge = computed(() => {
  const cur = projectStore.currentProject
  if (!cur) return ''
  const label = formatProjectLocationSummary(cur)
  if (hasValidProjectCoords(cur)) {
    return `${label ? label + ' ' : ''}(${Number(cur.longitude).toFixed(4)}°E, ${Number(cur.latitude).toFixed(4)}°N)`
  }
  return label
})
const canExport = computed(() => authStore.hasPermi('loadsim:survey:export'))
const canShare = computed(() => authStore.hasPermi('loadsim:survey:share'))
const canAi = computed(() => authStore.hasPermi('loadsim:survey:ai'))
const canRemove = computed(() => authStore.hasPermi('loadsim:survey:remove'))

const effectiveProjectId = computed(() => projectStore.currentProjectId || projectStore.leafProjects?.[0]?.projectId || 1)

const viewMode = ref('FORM')
const viewModeOptions = [
  { label: '分模块填报', value: 'FORM' },
  { label: '标准4列对照', value: 'PREVIEW' },
  { label: '区域进度总览', value: 'OVERVIEW' }
]
const activeSection = ref('general')
const loading = ref(false)
const saving = ref(false)
const importing = ref(false)
const syncing = ref(false)
const missingDrawerVisible = ref(false)
const syncDialogVisible = ref(false)
const syncForm = ref({ year: 2026, syncSceneType: true, syncVoltageLevel: true, syncVacations: true })
const shareDialogVisible = ref(false)
const shareTarget = ref({ projectId: 0, projectName: '' })
const aiDrawerVisible = ref(false)
const aiDrawerInitialTab = ref('extract')
const aiDrawerPreselectAttachments = ref(false)

const openAiDrawer = (tab = 'extract', preselect = false) => {
  aiDrawerInitialTab.value = tab
  aiDrawerPreselectAttachments.value = preselect
  aiDrawerVisible.value = true
}

const openAiDrawerFromMissing = () => {
  missingDrawerVisible.value = false
  openAiDrawer('extract', false)
}

const handleAiApplied = async (updatedSurvey) => {
  if (updatedSurvey) {
    survey.value = updatedSurvey
  } else {
    await loadDetail()
  }
  await Promise.all([projectStore.fetchProjects(), projectStore.fetchSharedContext(effectiveProjectId.value)])
}

const handleAiAttachmentsSaved = (newFiles) => {
  if (!Array.isArray(newFiles) || newFiles.length === 0) return
  const current = Array.isArray(survey.value.attachments) ? survey.value.attachments : []
  const existingIds = new Set(current.map((f) => Number(f.fileId)))
  const toAdd = newFiles.filter((f) => f && f.fileId && !existingIds.has(Number(f.fileId)))
  if (toAdd.length > 0) {
    survey.value.attachments = [...toAdd, ...current]
  }
}

const copyMissingChecklistQuick = async () => {
  const text = formatOwnerMissingChecklistText({
    projectName: projectStore.currentProject?.projectName || survey.value.surveyData?.general?.unitName || '贵单位',
    templateShortLabel: currentTemplateShort.value,
    missingItems: survey.value.completeness?.missingItems || [],
    conflicts: [],
    includeConflicts: false
  })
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
    ElMessage.error('复制失败，请手动在「逻辑体检」面板中复制')
  }
}

const openShareDialog = (projectId, projectName) => {
  shareTarget.value = {
    projectId: Number(projectId || effectiveProjectId.value || 0),
    projectName: projectName || projectStore.currentProject?.projectName || ''
  }
  shareDialogVisible.value = true
}

const createBlankSurveyShell = () => ({
  templateType: 'GOV_AGENCY',
  templateTitle: '机关单位能源费用托管项目调研收资表',
  templateShortLabel: '机关单位',
  surveyStatus: 'DRAFT',
  surveyDate: '',
  surveyorName: '',
  remark: '',
  sections: [],
  completeness: { pct: 0, filledCount: 0, totalCount: 0, sectionStats: {}, missingItems: [] },
  metrics: {},
  standardRows: [],
  attachments: [],
  projectLinkage: {},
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

const survey = ref(createBlankSurveyShell())

const currentTemplateShort = computed(() => {
  if (survey.value.templateType === 'SCHOOL') return '学校'
  if (survey.value.templateType === 'HOSPITAL') return '医院'
  return '机关单位'
})

const statusLabel = computed(() => {
  if (survey.value.surveyStatus === 'REVIEWED') return '已审核'
  if (survey.value.surveyStatus === 'COMPLETED') return '已完备'
  return '草稿'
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
  return '填写近三年账单后自动核算'
})

let detailLoadSeq = 0

const loadDetail = async () => {
  const reqPid = effectiveProjectId.value
  if (!reqPid) return
  const seq = ++detailLoadSeq
  loading.value = true
  try {
    const res = await surveyApi.getDetail(reqPid)
    if (seq !== detailLoadSeq || Number(reqPid) !== Number(effectiveProjectId.value)) {
      return
    }
    if (res?.data) {
      survey.value = res.data
    }
  } finally {
    if (seq === detailLoadSeq) {
      loading.value = false
    }
  }
}

const handleAttachmentUploaded = (uploaded) => {
  const fileObj = uploaded?.file || uploaded
  if (!fileObj || !fileObj.fileId) return
  const current = Array.isArray(survey.value.attachments) ? survey.value.attachments : []
  if (!current.some((f) => Number(f.fileId) === Number(fileObj.fileId))) {
    survey.value.attachments = [fileObj, ...current]
  }
}

const handleAttachmentDeleted = (ev) => {
  const fileId = ev?.fileId
  if (!fileId) return
  const current = Array.isArray(survey.value.attachments) ? survey.value.attachments : []
  survey.value.attachments = current.filter((f) => Number(f.fileId) !== Number(fileId))
}

const handleSave = async () => {
  saving.value = true
  try {
    const res = await surveyApi.save({
      projectId: effectiveProjectId.value,
      templateType: survey.value.templateType,
      surveyStatus: survey.value.surveyStatus,
      surveyDate: survey.value.surveyDate,
      surveyorName: survey.value.surveyorName,
      remark: survey.value.remark,
      surveyData: survey.value.surveyData
    })
    if (res?.data) survey.value = res.data
    await Promise.all([projectStore.fetchProjects(), projectStore.fetchSharedContext(effectiveProjectId.value)])
    ElMessage.success('项目调研收资表已保存！')
  } finally {
    saving.value = false
  }
}

const handleSwitchTemplate = async (nextType) => {
  if (nextType === survey.value.templateType) return
  try {
    await ElMessageBox.confirm(
      `确认切换为「${nextType === 'SCHOOL' ? '学校' : nextType === 'HOSPITAL' ? '医院' : '机关单位'}」收资模板吗？系统将保留您已填写的通用数据。`,
      '切换模板确认',
      { type: 'info' }
    )
    const res = await surveyApi.switchTemplate(effectiveProjectId.value, nextType)
    if (res?.data) survey.value = res.data
    ElMessage.success('模板已切换')
  } catch (_) {}
}

const handleImportFile = async ({ file }) => {
  importing.value = true
  try {
    const res = await surveyApi.importFile(effectiveProjectId.value, file, '')
    if (res?.data?.survey) {
      survey.value = res.data.survey
    } else {
      await loadDetail()
    }
    await projectStore.fetchSharedContext(effectiveProjectId.value)
    ElMessage.success(`导入成功！自动识别并填充 ${res?.data?.recognizedCount ?? 0} 项数据。`)
  } finally {
    importing.value = false
  }
}

const handleExportCommand = async (cmd) => {
  const pid = effectiveProjectId.value
  const tpl = survey.value.templateType
  const projName = projectStore.currentProject?.projectName || '项目'
  if (cmd === 'excel') {
    await surveyApi.exportExcel(pid, { blank: false, templateType: tpl, fileName: `${projName}_调研收资表.xlsx` })
  } else if (cmd === 'csv') {
    await surveyApi.exportCsv(pid, { blank: false, templateType: tpl, fileName: `${projName}_调研收资表.csv` })
  } else if (cmd === 'blank-excel') {
    await surveyApi.exportExcel(pid, { blank: true, templateType: tpl, fileName: `空白模板_${currentTemplateShort.value}收资表.xlsx` })
  } else if (cmd === 'blank-csv') {
    await surveyApi.exportCsv(pid, { blank: true, templateType: tpl, fileName: `空白模板_${currentTemplateShort.value}收资表.csv` })
  }
}

const openSyncDialog = () => {
  syncForm.value.year = projectStore.currentProject?.defaultYear || 2026
  syncDialogVisible.value = true
}

const submitSyncProject = async () => {
  syncing.value = true
  try {
    await handleSave()
    const res = await surveyApi.syncProject({
      projectId: effectiveProjectId.value,
      ...syncForm.value
    })
    const items = res?.data?.syncedItems || []
    ElMessage.success(items.length > 0 ? `同步成功：${items.join('、')}` : '已完成项目同步')
    syncDialogVisible.value = false
    await projectStore.fetchProjects()
  } finally {
    syncing.value = false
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

const handleSelectProjectFromOverview = (pid) => {
  projectStore.setCurrentProjectId(pid)
  viewMode.value = 'FORM'
}

const fmtNum = (v) => {
  if (v === null || v === undefined || v === '') return '-'
  const n = Number(v)
  return Number.isFinite(n) ? n.toLocaleString('zh-CN', { maximumFractionDigits: 2 }) : '-'
}

watch(effectiveProjectId, () => {
  loadDetail()
})

onMounted(() => {
  loadDetail()
})
</script>

<style scoped>
.survey-top-bar {
  position: relative;
  padding-left: 14px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.survey-top-bar::before {
  content: "";
  position: absolute;
  left: 0;
  top: 4px;
  bottom: 4px;
  width: 3px;
  border-radius: 3px;
  background: var(--es-primary, #1e40af);
}
.title-block {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: 1 1 420px;
  min-width: 0;
}
.page-title {
  margin: 0;
  font-size: 16.5px;
  font-weight: 700;
  color: #0b1730;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  line-height: 1.4;
}
.page-sub {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: #64748b;
}
.action-block {
  display: flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
}
.meta-strip {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid #e2e8f0;
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.meta-group {
  display: flex;
  align-items: center;
  gap: 6px;
}
.meta-lbl {
  font-size: 12.5px;
  color: #475569;
  font-weight: 600;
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
  background: rgba(255, 255, 255, 0.88);
  border: 1px solid rgba(255, 255, 255, 0.86);
  border-radius: 14px;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.94), 0 8px 22px -10px rgba(15, 23, 42, 0.08);
  padding: 13px 15px;
  min-width: 0;
  height: 100%;
  box-sizing: border-box;
}
@supports (backdrop-filter: blur(1px)) or (-webkit-backdrop-filter: blur(1px)) {
  .kpi-card {
    background: rgba(255, 255, 255, 0.68);
    backdrop-filter: blur(20px) saturate(165%);
    -webkit-backdrop-filter: blur(20px) saturate(165%);
  }
}
.kpi-card.clickable {
  cursor: pointer;
  transition: border-color 0.16s ease, transform 0.16s ease, box-shadow 0.16s ease;
}
.kpi-card.clickable:hover {
  border-color: rgba(59, 130, 246, 0.4);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.96), 0 14px 28px -10px rgba(29, 78, 216, 0.15);
  transform: translateY(-2px);
}
.kpi-title {
  font-size: 12px;
  color: #475569;
}
.kpi-num {
  font-family: var(--es-font-mono, monospace);
  font-variant-numeric: tabular-nums;
  font-size: 20px;
  font-weight: 700;
  color: #0b1730;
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
.text-blue { color: var(--es-primary, #1e40af); }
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
  .survey-top-bar {
    flex-direction: column;
    align-items: stretch;
  }
  .page-title {
    font-size: 14.5px;
    line-height: 1.4;
  }
  .action-block {
    width: 100%;
  }
  .meta-strip {
    gap: 8px;
  }
  .meta-group {
    width: 100%;
    margin-left: 0 !important;
    flex-wrap: wrap;
  }
  .meta-group .el-select,
  .meta-group .el-date-picker,
  .meta-group .el-date-editor,
  .meta-group .el-input {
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
