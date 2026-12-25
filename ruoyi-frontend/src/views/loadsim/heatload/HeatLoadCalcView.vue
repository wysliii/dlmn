<template>
  <div class="heat-load-page" v-loading="loading">
    <!-- 1. 顶部业务横幅与操作工具栏 -->
    <el-card shadow="never" class="hl-card banner-card">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><HotWater /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              【{{ projectStore.currentProject?.projectName || detailMeta.projectName || '当前项目' }}】供暖设计热负荷计算器
              <el-tag size="small" type="primary" effect="plain">GB 50736-2012</el-tag>
              <el-tag v-if="savedExists" size="small" type="success" effect="plain" style="margin-left: 6px">
                已保存 · {{ formatShortTime(savedMeta.updateTime) }}
              </el-tag>
              <el-tag v-else-if="!readOnlyGroup" size="small" type="info" effect="plain" style="margin-left: 6px">
                草稿试算（未落库）
              </el-tag>
              <el-tag v-if="dirty" size="small" type="warning" effect="dark" style="margin-left: 6px">
                有未保存修改
              </el-tag>
            </h3>
            <p class="es-banner-desc">
              计算最冷设计工况所需峰值热功率（kW）与面积热指标（W/㎡），支持「现状基准 vs 围护节能改造后」双工况对比、Excel 计算表导入导出与标准 A4 计算书 PDF 下载。
            </p>
          </div>
        </div>

        <div class="toolbar-actions">
          <el-button size="small" plain @click="helpVisible = true">
            <el-icon><QuestionFilled /></el-icon> 说明与规范参数
          </el-button>

          <template v-if="!readOnlyGroup">
            <el-button v-if="canEdit" size="small" plain :loading="diffLoading" @click="openPrefillDiff">
              <el-icon><Refresh /></el-icon> 从收资同步
            </el-button>
            <el-upload
              v-if="canEdit"
              :show-file-list="false"
              :before-upload="handleExcelUpload"
              accept=".xlsx,.xls"
              style="display: inline-flex"
            >
              <el-button size="small" plain :loading="importing">
                <el-icon><Upload /></el-icon> 导入 Excel
              </el-button>
            </el-upload>
            <el-button v-if="canEdit && savedExists && dirty" size="small" plain @click="reloadSaved">
              还原已保存
            </el-button>
            <el-button
              v-if="canEdit"
              size="small"
              type="primary"
              :loading="saving"
              :disabled="!canSaveCurrent"
              @click="handleSave"
            >
              <el-icon><Check /></el-icon> 保存方案
            </el-button>
            <el-dropdown v-if="canExport" trigger="click" @command="handleExportCommand">
              <el-button size="small" type="success" :loading="exporting" :disabled="!activeScenarioResult?.checks?.canSaveAndExport">
                <el-icon><Download /></el-icon> 导出交付物
                <el-icon class="el-icon--right"><ArrowDown /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="pdf">导出《供暖设计热负荷计算书》(.pdf)</el-dropdown-item>
                  <el-dropdown-item command="excel" :disabled="!savedExists || dirty">导出 6-Sheet 活公式计算器 (.xlsx)</el-dropdown-item>
                  <el-dropdown-item command="csv" :disabled="!savedExists || dirty">导出结果与逐面明细 (.csv)</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </div>
      </div>
    </el-card>

    <!-- 分组节点提示 -->
    <el-alert
      v-if="readOnlyGroup"
      type="info"
      show-icon
      :closable="false"
      class="hl-alert"
      title="当前选中的是区域分组节点（GROUP），请在顶部项目切换器选择具体子项目（PROJECT）进行供暖设计热负荷计算。"
    />

    <template v-else-if="config && currentScenario">
      <!-- 上游变更拉取提示条 -->
      <el-alert
        v-if="upstreamChanged"
        type="warning"
        show-icon
        :closable="false"
        class="hl-alert"
      >
        <template #title>
          <div class="alert-flex">
            <span>{{ upstreamChangeReason }}</span>
            <div class="alert-btns">
              <el-button v-if="canEdit" size="small" type="warning" @click="openPrefillDiff">查看并同步差异</el-button>
              <el-button v-if="canEdit" size="small" plain @click="handleAckUpstream">忽略本次提醒</el-button>
            </div>
          </div>
        </template>
      </el-alert>

      <!-- 首次预填来源提示 -->
      <el-alert
        v-if="!savedExists && (config.prefill?.sourceSummary?.length || 0) > 0"
        type="info"
        show-icon
        class="hl-alert"
        :title="`已自动预填已有数据：${config.prefill.sourceSummary.join('；')}`"
      />

      <!-- 2. 双工况切换与生效主工况控制条 -->
      <div class="scenario-bar">
        <div class="scenario-left">
          <el-radio-group v-model="editingScenarioKey" size="small">
            <el-radio-button label="BASELINE">
              现状基准工况
              <el-tag v-if="config.activeScenario === 'BASELINE'" size="small" type="success" effect="dark" class="main-tag">主</el-tag>
            </el-radio-button>
            <el-radio-button v-if="config.retrofitEnabled" label="RETROFIT">
              节能改造后对比工况
              <el-tag v-if="config.activeScenario === 'RETROFIT'" size="small" type="success" effect="dark" class="main-tag">主</el-tag>
            </el-radio-button>
          </el-radio-group>

          <el-button
            v-if="canEdit && !config.retrofitEnabled"
            size="small"
            type="primary"
            plain
            @click="enableRetrofitScenario"
          >
            <el-icon><CopyDocument /></el-icon> + 开启节能改造后对比工况
          </el-button>

          <template v-if="canEdit && config.retrofitEnabled">
            <el-button
              v-if="config.activeScenario !== editingScenarioKey"
              size="small"
              type="success"
              plain
              @click="setAsActiveScenario"
            >
              设当前工况为主方案
            </el-button>
            <el-popconfirm title="确定关闭并移除节能改造对比工况吗？" @confirm="disableRetrofitScenario">
              <template #reference>
                <el-button size="small" type="danger" plain>关闭对比工况</el-button>
              </template>
            </el-popconfirm>
          </template>
        </div>

        <div class="scenario-right">
          <span class="ver-badge">参数库：{{ paramsLib.version || config.paramVersion }}</span>
        </div>
      </div>

      <!-- 3. 全局参数横排卡片 -->
      <HeatLoadGlobalBar
        :global-params="currentScenario.global"
        :params-lib="paramsLib"
        :local-checks="localChecks"
        :readonly="!canEdit"
        @change="onConfigEdited"
        @global-era-change="onGlobalEraChange"
      />

      <!-- 4. 三张热区对齐表（默认上下平铺，支持 Tab 紧凑切换） -->
      <HeatZoneThreeTables
        :zones="currentScenario.zones"
        :zone-results="editingScenarioResult?.zones || []"
        :params-lib="paramsLib"
        :local-checks="localChecks"
        :include-gains="Boolean(currentScenario.global?.includeGains)"
        :lighting-density-ref-wm2="config.prefill?.lightingDensityRefWm2 ?? null"
        :readonly="!canEdit"
        @change="onConfigEdited"
        @add-zone="onAddZone"
        @copy-zone="onCopyZone"
        @remove-zone="onRemoveZone"
        @zone-era-change="onZoneEraChange"
        @tier-change="onTierChange"
        @u-change="onUChange"
        @restore-part="onRestorePart"
      />

      <!-- 5. 计算结果汇总、图表与围护逐面明细 -->
      <HeatLoadResultSection
        :scenario-result="editingScenarioResult"
        :comparison="config.retrofitEnabled ? calcResult?.comparison : null"
        :scenario-label="currentScenario.label || (editingScenarioKey === 'RETROFIT' ? '节能改造后工况' : '现状基准工况')"
        :outdoor-temp-c="currentScenario.global?.outdoorTempC ?? null"
        :include-gains="Boolean(currentScenario.global?.includeGains)"
        :calculating="calculating"
        :readonly="!canEdit"
        @align-totals="handleAlignTotals"
      />
    </template>

    <!-- 差异同步弹窗 -->
    <HeatLoadPrefillDiffDialog
      v-model:visible="diffVisible"
      :diffs="prefillDiffs"
      @apply="handleApplyPrefillDiffs"
    />

    <!-- PDF 导出配置弹窗 -->
    <HeatLoadExportPdfDialog
      v-model:visible="pdfDialogVisible"
      :retrofit-enabled="Boolean(config?.retrofitEnabled)"
      :active-scenario="editingScenarioKey"
      :report-meta="config?.reportMeta || {}"
      :default-project-name="projectStore.currentProject?.projectName || detailMeta.projectName || ''"
      :exporting="exporting"
      @confirm="handleConfirmExportPdf"
    />

    <!-- 使用说明与参数表弹窗 -->
    <HeatLoadHelpDialog v-model:visible="helpVisible" :params-lib="paramsLib" />
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, onActivated } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { heatLoadApi, triggerBlobDownload } from '@/api/loadsim'
import {
  applyEraToZone,
  applyGlobalEra,
  applySelectedPrefillDiffs,
  cloneBaselineToRetrofit,
  createEmptyZone,
  duplicateZone,
  ensureZoneStructure,
  onZoneTierChange,
  onZoneUChange,
  restorePartLinkage,
  summarizeLocalChecks
} from '@/utils/heatLoadUtils'
import HeatLoadGlobalBar from './HeatLoadGlobalBar.vue'
import HeatZoneThreeTables from './HeatZoneThreeTables.vue'
import HeatLoadResultSection from './HeatLoadResultSection.vue'
import HeatLoadPrefillDiffDialog from './HeatLoadPrefillDiffDialog.vue'
import HeatLoadExportPdfDialog from './HeatLoadExportPdfDialog.vue'
import HeatLoadHelpDialog from './HeatLoadHelpDialog.vue'

const projectStore = useProjectStore()
const authStore = useAuthStore()

const canEdit = computed(() => authStore.hasPermi('loadsim:heatload:edit'))
const canExport = computed(() => authStore.hasPermi('loadsim:heatload:export'))
const effectiveProjectId = computed(() => projectStore.currentProjectId || projectStore.leafProjects?.[0]?.projectId || null)

const loading = ref(false)
const calculating = ref(false)
const saving = ref(false)
const importing = ref(false)
const exporting = ref(false)
const diffLoading = ref(false)

const paramsLib = ref({})
const config = ref(null)
const calcResult = ref(null)
const savedExists = ref(false)
const savedMeta = ref({ updateBy: '', updateTime: '' })
const detailMeta = ref({ projectName: '' })
const readOnlyGroup = ref(false)
const upstreamChanged = ref(false)
const upstreamChangeReason = ref('')
const dirty = ref(false)

const editingScenarioKey = ref('BASELINE')
const helpVisible = ref(false)
const diffVisible = ref(false)
const pdfDialogVisible = ref(false)
const prefillDiffs = ref([])
const prefillFreshScenario = ref(null)
const prefillLatestHash = ref('')

let calcTimer = null
let calcSeq = 0
let loadSeq = 0

const currentScenario = computed(() => {
  if (!config.value?.scenarios) return null
  return config.value.scenarios[editingScenarioKey.value] || config.value.scenarios.BASELINE || null
})

const editingScenarioResult = computed(() => {
  return calcResult.value?.scenarios?.[editingScenarioKey.value] || calcResult.value?.scenarios?.BASELINE || {}
})

const activeScenarioResult = computed(() => {
  const key = config.value?.activeScenario || 'BASELINE'
  return calcResult.value?.scenarios?.[key] || editingScenarioResult.value
})

const localChecks = computed(() => summarizeLocalChecks(currentScenario.value))

const canSaveCurrent = computed(() => {
  const baseOk = calcResult.value?.scenarios?.BASELINE?.checks?.canSaveAndExport
  if (!baseOk) return false
  if (config.value?.retrofitEnabled) {
    return Boolean(calcResult.value?.scenarios?.RETROFIT?.checks?.canSaveAndExport)
  }
  return true
})

function formatShortTime(val) {
  if (!val) return ''
  return String(val).replace('T', ' ').slice(0, 16)
}

function normalizeLoadedConfig(raw) {
  if (!raw) return null
  if (!raw.scenarios) raw.scenarios = {}
  for (const key of Object.keys(raw.scenarios)) {
    const sc = raw.scenarios[key]
    if (sc && Array.isArray(sc.zones)) {
      sc.zones.forEach((z) => ensureZoneStructure(z))
    }
  }
  return raw
}

async function fetchParams() {
  try {
    const res = await heatLoadApi.getParams()
    paramsLib.value = res?.data || {}
  } catch (_) {
    // 全局拦截器已提示
  }
}

async function loadProjectDetail() {
  const pid = effectiveProjectId.value
  if (!pid) return
  const seq = ++loadSeq
  loading.value = true
  try {
    const res = await heatLoadApi.getDetail(pid)
    if (seq !== loadSeq) return
    const d = res?.data || {}
    detailMeta.value = { projectName: d.projectName || '' }
    readOnlyGroup.value = Boolean(d.readOnlyGroup)
    savedExists.value = Boolean(d.exists)
    savedMeta.value = { updateBy: d.updateBy || '', updateTime: d.updateTime || '' }
    upstreamChanged.value = Boolean(d.upstreamChanged)
    upstreamChangeReason.value = d.upstreamChangeReason || ''
    config.value = normalizeLoadedConfig(d.config)
    calcResult.value = d.result || null
    editingScenarioKey.value = config.value?.activeScenario === 'RETROFIT' && config.value?.retrofitEnabled
      ? 'RETROFIT' : 'BASELINE'
    dirty.value = false
  } catch (_) {
    if (seq === loadSeq) {
      config.value = null
      calcResult.value = null
    }
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

function scheduleCalculate() {
  if (!config.value || readOnlyGroup.value) return
  if (calcTimer) clearTimeout(calcTimer)
  calcTimer = setTimeout(async () => {
    const seq = ++calcSeq
    calculating.value = true
    try {
      const res = await heatLoadApi.calculate(config.value)
      if (seq === calcSeq) {
        calcResult.value = res?.data || null
      }
    } catch (_) {
      // 保留上次结果
    } finally {
      if (seq === calcSeq) calculating.value = false
    }
  }, 300)
}

function onConfigEdited() {
  dirty.value = true
  scheduleCalculate()
}

function onGlobalEraChange() {
  applyGlobalEra(currentScenario.value, paramsLib.value)
  onConfigEdited()
}

function onZoneEraChange(zone) {
  applyEraToZone(zone, currentScenario.value?.global?.era, paramsLib.value)
  onConfigEdited()
}

function onTierChange(zone, part, newTier) {
  onZoneTierChange(zone, part, newTier, currentScenario.value?.global?.era, paramsLib.value)
  onConfigEdited()
}

function onUChange(zone, part, newU) {
  onZoneUChange(zone, part, newU, paramsLib.value)
  onConfigEdited()
}

function onRestorePart(zone, part) {
  restorePartLinkage(zone, part, currentScenario.value?.global?.era, paramsLib.value)
  onConfigEdited()
}

function onAddZone() {
  const sc = currentScenario.value
  if (!sc) return
  const z = createEmptyZone(sc.zones.length, sc.global?.era, paramsLib.value)
  sc.zones.push(z)
  onConfigEdited()
}

function onCopyZone(index) {
  const sc = currentScenario.value
  if (!sc || !sc.zones[index]) return
  const copy = duplicateZone(sc.zones[index], sc.zones.map((z) => z.name))
  sc.zones.splice(index + 1, 0, copy)
  onConfigEdited()
}

function onRemoveZone(index) {
  const sc = currentScenario.value
  if (!sc || sc.zones.length <= 1) return
  sc.zones.splice(index, 1)
  onConfigEdited()
}

function handleAlignTotals(type) {
  const sc = currentScenario.value
  if (!sc) return
  const lc = summarizeLocalChecks(sc)
  if (type === 'area') {
    sc.global.totalAreaM2 = lc.areaSumM2
  } else if (type === 'persons') {
    sc.global.totalPersons = lc.personsSum
  }
  onConfigEdited()
}

function enableRetrofitScenario() {
  if (!config.value?.scenarios?.BASELINE) return
  config.value.scenarios.RETROFIT = cloneBaselineToRetrofit(config.value.scenarios.BASELINE, paramsLib.value)
  config.value.retrofitEnabled = true
  editingScenarioKey.value = 'RETROFIT'
  ElMessage.success('已克隆现状参数创建「节能改造后对比工况」（默认年代切为节能改造后，可按楼栋单独调整换窗/保温）')
  onConfigEdited()
}

function disableRetrofitScenario() {
  if (!config.value) return
  config.value.retrofitEnabled = false
  config.value.scenarios.RETROFIT = null
  config.value.activeScenario = 'BASELINE'
  editingScenarioKey.value = 'BASELINE'
  onConfigEdited()
}

function setAsActiveScenario() {
  if (!config.value) return
  config.value.activeScenario = editingScenarioKey.value
  ElMessage.success(`已将「${editingScenarioKey.value === 'RETROFIT' ? '节能改造后工况' : '现状基准工况'}」设为生效主方案`)
  onConfigEdited()
}

async function handleSave() {
  const pid = effectiveProjectId.value
  if (!pid || !config.value) return
  saving.value = true
  try {
    const res = await heatLoadApi.save(pid, config.value)
    const d = res?.data || {}
    savedExists.value = true
    savedMeta.value = { updateBy: d.updateBy || '', updateTime: d.updateTime || '' }
    config.value = normalizeLoadedConfig(d.config || config.value)
    calcResult.value = d.result || calcResult.value
    upstreamChanged.value = false
    dirty.value = false
    ElMessage.success('供暖设计热负荷计算方案已保存！')
  } finally {
    saving.value = false
  }
}

async function reloadSaved() {
  await loadProjectDetail()
  ElMessage.info('已还原为最近保存的方案')
}

async function openPrefillDiff() {
  const pid = effectiveProjectId.value
  if (!pid) return
  diffLoading.value = true
  try {
    const res = await heatLoadApi.getPrefillDiff(pid, editingScenarioKey.value)
    const d = res?.data || {}
    prefillDiffs.value = d.diffs || []
    prefillFreshScenario.value = d.freshScenario || null
    prefillLatestHash.value = d.prefillHash || ''
    diffVisible.value = true
  } finally {
    diffLoading.value = false
  }
}

function handleApplyPrefillDiffs(selectedIds) {
  if (!currentScenario.value) return
  applySelectedPrefillDiffs(currentScenario.value, prefillDiffs.value, selectedIds, prefillFreshScenario.value, paramsLib.value)
  if (config.value?.prefill && prefillLatestHash.value) {
    config.value.prefill.prefillHash = prefillLatestHash.value
  }
  upstreamChanged.value = false
  ElMessage.success(`已同步 ${selectedIds.length} 项收资/屋面最新数据`)
  onConfigEdited()
}

async function handleAckUpstream() {
  const pid = effectiveProjectId.value
  if (!pid) return
  await heatLoadApi.ackUpstreamChange(pid)
  upstreamChanged.value = false
  ElMessage.success('已忽略本次上游变更提醒')
}

async function handleExcelUpload(rawFile) {
  importing.value = true
  try {
    const res = await heatLoadApi.importExcel(rawFile)
    const importedSc = res?.data?.scenario
    if (importedSc && config.value) {
      importedSc.label = editingScenarioKey.value === 'RETROFIT' ? '节能改造后工况' : '现状基准工况'
      if (Array.isArray(importedSc.zones)) {
        importedSc.zones.forEach((z) => ensureZoneStructure(z))
      }
      config.value.scenarios[editingScenarioKey.value] = importedSc
      ElMessage.success(`已从 Excel 成功导入 ${importedSc.zones?.length || 0} 个热区参数，核对无误后请点击「保存方案」`)
      onConfigEdited()
    }
  } finally {
    importing.value = false
  }
  return false
}

async function handleExportCommand(cmd) {
  if (cmd === 'pdf') {
    pdfDialogVisible.value = true
    return
  }
  const pid = effectiveProjectId.value
  if (!pid) return
  exporting.value = true
  try {
    if (cmd === 'excel') {
      const resp = await heatLoadApi.exportExcel(pid, editingScenarioKey.value)
      triggerBlobDownload(resp, `供暖设计热负荷计算器_${detailMeta.value.projectName || pid}.xlsx`)
      ElMessage.success('已导出 6-Sheet 活公式 Excel 计算器')
    } else if (cmd === 'csv') {
      const resp = await heatLoadApi.exportCsv(pid, editingScenarioKey.value)
      triggerBlobDownload(resp, `热负荷结果明细_${detailMeta.value.projectName || pid}.csv`)
      ElMessage.success('已导出结果明细 CSV')
    }
  } finally {
    exporting.value = false
  }
}

async function handleConfirmExportPdf(opts) {
  exporting.value = true
  try {
    if (config.value) {
      config.value.reportMeta = { ...opts.reportMeta }
    }
    const resp = await heatLoadApi.exportPdf({
      projectId: effectiveProjectId.value,
      scenarioKey: opts.scenarioKey,
      includeParamAppendix: opts.includeParamAppendix,
      includeComparison: opts.includeComparison,
      reportMeta: opts.reportMeta,
      config: config.value
    })
    triggerBlobDownload(resp, `供暖设计热负荷计算书_${opts.reportMeta.projectTitle || detailMeta.value.projectName || '项目'}.pdf`)
    pdfDialogVisible.value = false
    ElMessage.success('标准 A4 计算书 PDF 下载成功')
  } finally {
    exporting.value = false
  }
}

watch(effectiveProjectId, async (newId, oldId) => {
  if (newId && newId !== oldId) {
    await loadProjectDetail()
  }
})

onBeforeRouteLeave(async () => {
  if (!dirty.value) return true
  try {
    await ElMessageBox.confirm('当前热负荷计算尚有未保存修改，确定离开本页吗？', '未保存提醒', {
      confirmButtonText: '确认离开',
      cancelButtonText: '留下继续编辑',
      type: 'warning'
    })
    return true
  } catch (_) {
    return false
  }
})

onMounted(async () => {
  await fetchParams()
  await loadProjectDetail()
})

onActivated(async () => {
  await fetchParams()
})
</script>

<style scoped>
.heat-load-page {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.banner-card {
  margin-bottom: 12px;
}
.toolbar-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.hl-alert {
  margin-bottom: 12px;
}
.alert-flex {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  width: 100%;
}
.alert-btns {
  display: flex;
  gap: 8px;
}
.scenario-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 12px;
  padding: 10px 14px;
  background: rgba(255, 255, 255, 0.85);
  border: 1px solid var(--es-glass-border-outer, rgba(148, 163, 184, 0.25));
  border-radius: 12px;
}
.scenario-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.main-tag {
  margin-left: 5px;
  height: 16px;
  line-height: 14px;
  padding: 0 4px;
}
.ver-badge {
  font-size: 12px;
  color: #64748b;
  font-variant-numeric: tabular-nums;
}
@media (max-width: 768px) {
  .scenario-bar {
    flex-direction: column;
    align-items: stretch;
    padding: 10px 12px;
  }
  .scenario-left {
    width: 100%;
  }
  .alert-flex {
    flex-direction: column;
    align-items: flex-start;
  }
  .alert-btns {
    width: 100%;
    flex-wrap: wrap;
  }
}
</style>
