<template>
  <div class="typical-paste-panel">
    <!-- 顶部参数栏：电量单位 + 默认补全年份 + 重复日期处理策略 -->
    <div class="paste-controls-row">
      <div class="paste-control-group">
        <span class="paste-label">单日电量单位：</span>
        <el-radio-group v-model="localUnit" size="small">
          <el-radio-button label="KWH">kWh (度)</el-radio-button>
          <el-radio-button label="WAN_KWH">万 kWh</el-radio-button>
        </el-radio-group>
      </div>

      <div class="paste-control-group">
        <span class="paste-label">缺年份时默认补全为：</span>
        <el-select v-model="localDefaultYear" size="small" style="width: 96px">
          <el-option v-for="y in yearChoices" :key="y" :label="`${y}年`" :value="y" />
        </el-select>
      </div>

      <div v-if="liveDuplicateGroups.length > 0" class="paste-control-group">
        <span class="paste-label" style="color: #b45309; font-weight: 700">重复日期处理：</span>
        <el-radio-group v-model="duplicateStrategy" size="small">
          <el-radio-button label="SUM">同日累加求和</el-radio-button>
          <el-radio-button label="KEEP_LAST">仅留最后一条</el-radio-button>
        </el-radio-group>
      </div>
    </div>

    <div class="paste-hint">
      支持直接从 Excel / 微信 / 报表复制：缺年份月日（如 <code>7月15日 3850</code>）、缺“号”（如 <code>7月工作日 4200</code>）、带千分位与中文单位（<code>3,850.5度</code> / <code>0.42万kWh</code>）、单行多组、两行拆开、横排两行及同日分项求和。粘贴后下方会<strong>实时逐行预审</strong>，残缺项可直接修改补全。
    </div>

    <el-input
      v-model="rawText"
      type="textarea"
      :rows="4"
      :placeholder="placeholder"
      @input="handleRawInputChange"
    />

    <!-- 实时预审结果区 -->
    <template v-if="rawText.trim().length > 0">
      <!-- 诊断统计条 -->
      <div class="diag-strip">
        <div class="diag-tags">
          <el-tag size="small" type="success" effect="light">
            可正常导入 {{ liveStats.readyOkCount }} 条
          </el-tag>
          <el-tag v-if="liveStats.reviewCount > 0" size="small" type="warning" effect="light">
            自动补全·请核对 {{ liveStats.reviewCount }} 条
          </el-tag>
          <el-tag v-if="liveStats.incompleteCount > 0" size="small" type="danger" effect="light">
            待手工补全 {{ liveStats.incompleteCount }} 条
          </el-tag>
          <el-tag v-if="liveDuplicateGroups.length > 0" size="small" type="warning" effect="dark">
            含 {{ liveDuplicateGroups.length }} 个重复日期
          </el-tag>
          <el-tag v-if="ignoredLines.length > 0" size="small" type="info" effect="plain">
            忽略表头/无关行 {{ ignoredLines.length }} 行
          </el-tag>
        </div>
        <div class="diag-right">
          <el-button
            v-if="ignoredLines.length > 0"
            size="small"
            link
            type="info"
            @click="showIgnoredLines = !showIgnoredLines"
          >
            {{ showIgnoredLines ? '收起忽略行' : '查看忽略行' }}
          </el-button>
          <el-button
            v-if="hasManualEdits"
            size="small"
            link
            type="primary"
            @click="reparseFromRaw"
          >
            按原文重新解析
          </el-button>
        </div>
      </div>

      <!-- 被忽略行明细（可选展开，防止任何内容被莫名吞掉） -->
      <div v-if="showIgnoredLines && ignoredLines.length > 0" class="ignored-box">
        <div class="ignored-title">以下行未识别到日期或有效电量，已作为表头/说明行跳过：</div>
        <div v-for="(ig, idx) in ignoredLines" :key="idx" class="ignored-line">
          <span class="ignored-lineno">第{{ ig.lineNo }}行</span>
          <span class="ignored-text">{{ ig.rawLine }}</span>
          <el-tag v-if="ig.contextYearFound" size="small" type="success" effect="plain">
            已提取上下文年份 {{ ig.contextYearFound }}年
          </el-tag>
        </div>
      </div>

      <!-- 重复日期提醒条 -->
      <el-alert
        v-if="liveDuplicateGroups.length > 0"
        type="warning"
        :closable="false"
        show-icon
        style="margin-top: 8px"
      >
        <template #title>
          <span style="font-size: 12px">
            检测到重复日期（不再静默覆盖）：
            <template v-for="(g, i) in liveDuplicateGroups" :key="g.dataDate">
              <strong>{{ g.dataDate }}</strong>({{ g.count }}行，累加 {{ formatNum(g.sumKwh) }} kWh / 末行 {{ formatNum(g.lastKwh) }} kWh)<span v-if="i < liveDuplicateGroups.length - 1">；</span>
            </template>
            。当前已选【{{ duplicateStrategy === 'SUM' ? '同日累加求和' : '仅留最后一条' }}】，也可直接在下表修改日期。
          </span>
        </template>
      </el-alert>

      <!-- 逐行预审与补全表格 -->
      <el-table
        v-if="previewRows.length > 0"
        :data="previewRows"
        border
        size="small"
        max-height="240"
        class="preview-table"
        :row-class-name="previewRowClassName"
      >
        <el-table-column label="状态" width="102" align="center">
          <template #default="{ row }">
            <el-tag v-if="getRowLiveStatus(row) === 'incomplete'" type="danger" size="small">待补全</el-tag>
            <el-tag v-else-if="isRowDuplicate(row)" type="warning" size="small">
              {{ duplicateStrategy === 'SUM' ? '同日求和' : '同日重复' }}
            </el-tag>
            <el-tag v-else-if="getRowLiveStatus(row) === 'needs_review'" type="warning" size="small" effect="plain">
              已补全·核对
            </el-tag>
            <el-tag v-else type="success" size="small" effect="plain">正常</el-tag>
          </template>
        </el-table-column>

        <el-table-column label="原文本" min-width="155" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="raw-line-no">#{{ row.lineNo }}</span>
            <span class="raw-line-text">{{ row.rawLine }}</span>
          </template>
        </el-table-column>

        <el-table-column label="具体日期 *" width="152" align="center">
          <template #default="{ row }">
            <el-date-picker
              v-model="row.dataDate"
              type="date"
              size="small"
              value-format="YYYY-MM-DD"
              placeholder="请补选日期"
              :class="{ 'field-missing': !normalizeDateString(row.dataDate) }"
              style="width: 132px"
              @change="onManualRowEdit(row, 'date')"
            />
          </template>
        </el-table-column>

        <el-table-column label="日类型" width="138" align="center">
          <template #default="{ row }">
            <div style="display: flex; align-items: center; gap: 4px; justify-content: center">
              <el-select
                v-model="row.dayType"
                size="small"
                style="width: 82px"
                @change="hasManualEdits = true"
              >
                <el-option v-for="opt in DAY_TYPE_OPTIONS" :key="opt.value" :label="opt.label" :value="opt.value" />
              </el-select>
              <el-tag
                v-if="normalizeDateString(row.dataDate)"
                size="small"
                :type="resolvedDayTypeTag(row)"
                effect="plain"
              >
                {{ formatShortDayType(row) }}
              </el-tag>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="单日电量 (kWh) *" width="136" align="right">
          <template #default="{ row }">
            <el-input-number
              v-model="row.dailyEnergyKwh"
              :min="0"
              :precision="2"
              :controls="false"
              size="small"
              placeholder="请补填 kWh"
              :class="{ 'field-missing': !(Number(row.dailyEnergyKwh) > 0) }"
              style="width: 100%"
              @change="onManualRowEdit(row, 'energy')"
            />
          </template>
        </el-table-column>

        <el-table-column label="识别提示 / 备注" min-width="195">
          <template #default="{ row }">
            <div v-if="row.issues && row.issues.length > 0" class="row-issues">
              {{ row.issues.join('；') }}
            </div>
            <el-input
              v-model="row.remark"
              size="small"
              placeholder="备注（选填）"
              @input="hasManualEdits = true"
            />
          </template>
        </el-table-column>

        <el-table-column label="操作" width="54" align="center">
          <template #default="{ $index }">
            <el-button type="danger" link size="small" @click="removePreviewRow($index)">删</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-else class="empty-parse-warn">
        未能从当前文本中识别出任何日期或电量数字，请检查粘贴内容是否完整（示例：<code>2025-07-15  3850</code> 或 <code>7月15日：3850度</code>）。
      </div>
    </template>

    <!-- 底部确认栏 -->
    <div class="paste-footer">
      <div class="paste-footer-left">
        <template v-if="rawText.trim().length > 0 && finalPreviewItems.length > 0">
          确认后将写入 <strong>{{ finalPreviewItems.length }}</strong> 个有效典型日
          <span v-if="liveStats.incompleteCount > 0" style="color: #dc2626">
            （另有 {{ liveStats.incompleteCount }} 条未补全行将自动跳过）
          </span>
        </template>
      </div>
      <div class="paste-footer-right">
        <el-button size="small" @click="$emit('cancel')">收起</el-button>
        <el-button
          size="small"
          :disabled="finalPreviewItems.length === 0"
          @click="confirmApply(false)"
        >
          追加到{{ targetLabel }} ({{ finalPreviewItems.length }})
        </el-button>
        <el-button
          size="small"
          type="primary"
          :disabled="finalPreviewItems.length === 0"
          @click="confirmApply(true)"
        >
          替换{{ targetLabel }}列表 ({{ finalPreviewItems.length }})
        </el-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, watch } from 'vue'
import {
  DAY_TYPE_OPTIONS,
  normalizeDateString,
  resolveAnchorDayType,
  parsePastedTypicalDaysDetailed,
  summarizeDuplicateDates,
  buildTypicalDayItemsFromPreview
} from '@/utils/monthlyCalibrationUtils'

const props = defineProps({
  defaultYear: { type: Number, default: 2025 },
  simYear: { type: Number, default: 2026 },
  calendarDayTypes: { type: Object, default: () => ({}) },
  targetLabel: { type: String, default: '当前' },
  placeholder: {
    type: String,
    default:
      '直接粘贴 Excel / 微信 / 报表里的典型日数据，例如：\n2025-01-15  3850  冬季供暖工作日\n7月24日：4,200度  夏季高温\n7月周末  1150'
  }
})

const emit = defineEmits(['apply', 'cancel'])

const rawText = ref('')
const localUnit = ref('KWH')
const localDefaultYear = ref(Number(props.defaultYear) || Number(props.simYear) - 1 || 2025)
const duplicateStrategy = ref('SUM')
const previewRows = ref([])
const ignoredLines = ref([])
const showIgnoredLines = ref(false)
const hasManualEdits = ref(false)

watch(
  () => props.defaultYear,
  (val) => {
    const num = Number(val)
    if (Number.isInteger(num) && num >= 2000 && num <= 2100 && !rawText.value.trim()) {
      localDefaultYear.value = num
    }
  }
)

const yearChoices = computed(() => {
  const base = Number(props.simYear) || 2026
  const list = []
  for (let y = base; y >= Math.max(2020, base - 6); y--) {
    list.push(y)
  }
  if (!list.includes(localDefaultYear.value)) {
    list.unshift(localDefaultYear.value)
  }
  return list
})

const reparseFromRaw = () => {
  const detail = parsePastedTypicalDaysDetailed(rawText.value, {
    unit: localUnit.value,
    defaultYear: localDefaultYear.value,
    calendarDayTypes: props.calendarDayTypes,
    duplicateStrategy: duplicateStrategy.value
  })
  previewRows.value = detail.rows.map((r) => ({
    ...r,
    dailyEnergyKwh: r.dailyEnergyKwh != null ? Number(r.dailyEnergyKwh) : undefined,
    issues: Array.isArray(r.issues) ? [...r.issues] : []
  }))
  ignoredLines.value = detail.ignoredLines || []
  hasManualEdits.value = false
}

const handleRawInputChange = () => {
  reparseFromRaw()
}

watch([localUnit, localDefaultYear], () => {
  if (rawText.value.trim()) {
    reparseFromRaw()
  }
})

const liveDuplicateGroups = computed(() => summarizeDuplicateDates(previewRows.value))
const liveDuplicateSet = computed(() => new Set(liveDuplicateGroups.value.map((g) => g.dataDate)))

const isRowDuplicate = (row) => {
  const d = normalizeDateString(row?.dataDate || '')
  return Boolean(d && liveDuplicateSet.value.has(d) && Number(row?.dailyEnergyKwh) > 0)
}

const getRowLiveStatus = (row) => {
  const hasDate = Boolean(normalizeDateString(row?.dataDate || ''))
  const hasEnergy = Number(row?.dailyEnergyKwh) > 0
  if (!hasDate || !hasEnergy) return 'incomplete'
  if (row?.status === 'needs_review') return 'needs_review'
  return 'ok'
}

const liveStats = computed(() => {
  let readyOkCount = 0
  let reviewCount = 0
  let incompleteCount = 0
  for (const r of previewRows.value) {
    const st = getRowLiveStatus(r)
    if (st === 'incomplete') incompleteCount++
    else if (st === 'needs_review') reviewCount++
    else readyOkCount++
  }
  return { readyOkCount, reviewCount, incompleteCount }
})

const finalPreviewItems = computed(() =>
  buildTypicalDayItemsFromPreview(previewRows.value, duplicateStrategy.value)
)

const onManualRowEdit = (row, field) => {
  hasManualEdits.value = true
  const hasDate = Boolean(normalizeDateString(row.dataDate || ''))
  const hasEnergy = Number(row.dailyEnergyKwh) > 0
  if (field === 'date' && hasDate) {
    row.inferredYear = false
    row.inferredDay = false
    row.issues = (row.issues || []).filter((msg) => !msg.includes('日期') && !msg.includes('年份') && !msg.includes('几号'))
  }
  if (field === 'energy' && hasEnergy) {
    row.issues = (row.issues || []).filter((msg) => !msg.includes('电量'))
  }
  if (hasDate && hasEnergy && (!row.issues || row.issues.length === 0)) {
    row.status = 'ok'
  }
}

const removePreviewRow = (idx) => {
  previewRows.value.splice(idx, 1)
  hasManualEdits.value = true
}

const previewRowClassName = ({ row }) => {
  const st = getRowLiveStatus(row)
  if (st === 'incomplete') return 'row-incomplete'
  if (st === 'needs_review' || isRowDuplicate(row)) return 'row-review'
  return ''
}

const resolvedDayTypeTag = (row) => {
  const dt = resolveAnchorDayType(row, props.calendarDayTypes)
  if (dt === 'WORKDAY') return 'primary'
  if (dt === 'VACATION') return 'danger'
  return 'warning'
}

const formatShortDayType = (row) => {
  const dt = resolveAnchorDayType(row, props.calendarDayTypes)
  if (dt === 'WORKDAY') return '工'
  if (dt === 'VACATION') return '假'
  return '休'
}

const formatNum = (val) => {
  if (val === null || val === undefined || !Number.isFinite(Number(val))) return '--'
  return Number(val).toLocaleString('zh-CN', { maximumFractionDigits: 2 })
}

const confirmApply = (replaceAll) => {
  const items = finalPreviewItems.value
  if (items.length === 0) return
  emit('apply', {
    items,
    replaceAll,
    skippedIncompleteCount: liveStats.value.incompleteCount,
    mergedDuplicateGroupsCount: duplicateStrategy.value === 'SUM' ? liveDuplicateGroups.value.length : 0
  })
  rawText.value = ''
  previewRows.value = []
  ignoredLines.value = []
  showIgnoredLines.value = false
  hasManualEdits.value = false
}
</script>

<style scoped>
.typical-paste-panel {
  border: 1px dashed #60a5fa;
  border-radius: 6px;
  background: #f8fbff;
  padding: 10px 12px;
  margin-bottom: 10px;
}
.paste-controls-row {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}
.paste-control-group {
  display: flex;
  align-items: center;
  gap: 6px;
}
.paste-label {
  font-size: 12px;
  color: #475569;
}
.paste-hint {
  font-size: 11.5px;
  color: #64748b;
  margin-bottom: 6px;
  line-height: 1.5;
}
.paste-hint code {
  background: #eff6ff;
  color: #1d4ed8;
  padding: 0 4px;
  border-radius: 3px;
  font-family: Consolas, monospace;
}
.diag-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 8px;
}
.diag-tags,
.diag-right {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.ignored-box {
  margin-top: 6px;
  padding: 6px 10px;
  background: #f1f5f9;
  border-radius: 4px;
  font-size: 11.5px;
  color: #475569;
}
.ignored-title {
  font-weight: 600;
  margin-bottom: 4px;
}
.ignored-line {
  display: flex;
  align-items: center;
  gap: 8px;
  line-height: 1.6;
}
.ignored-lineno {
  color: #94a3b8;
  font-family: Consolas, monospace;
  flex-shrink: 0;
}
.ignored-text {
  color: #334155;
  word-break: break-all;
}
.preview-table {
  margin-top: 8px;
}
.raw-line-no {
  font-size: 11px;
  color: #94a3b8;
  margin-right: 4px;
  font-family: Consolas, monospace;
}
.raw-line-text {
  font-size: 12px;
  color: #334155;
}
.row-issues {
  font-size: 11px;
  color: #b45309;
  line-height: 1.35;
  margin-bottom: 3px;
}
:deep(.row-incomplete) {
  background-color: #fef2f2 !important;
}
:deep(.row-review) {
  background-color: #fffbeb !important;
}
:deep(.field-missing .el-input__wrapper) {
  box-shadow: 0 0 0 1px #ef4444 inset !important;
}
.empty-parse-warn {
  margin-top: 8px;
  padding: 8px 10px;
  background: #fef2f2;
  border: 1px solid #fecaca;
  border-radius: 4px;
  font-size: 12px;
  color: #b91c1c;
}
.paste-footer {
  margin-top: 8px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}
.paste-footer-left {
  font-size: 12px;
  color: #334155;
}
.paste-footer-right {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
@media (max-width: 640px) {
  .paste-footer {
    flex-direction: column;
    align-items: stretch;
  }
  .paste-footer-right {
    justify-content: flex-end;
  }
}
</style>
