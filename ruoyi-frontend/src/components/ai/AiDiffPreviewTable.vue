<template>
  <div class="ai-diff-wrap">
    <!-- 工具栏 -->
    <div class="diff-toolbar">
      <div class="diff-filters">
        <el-select
          v-model="sectionFilter"
          size="small"
          clearable
          placeholder="全部板块"
          style="width: 130px"
        >
          <el-option v-for="sec in sectionOptions" :key="sec.key" :label="sec.label" :value="sec.key" />
        </el-select>

        <el-select v-model="actionFilter" size="small" style="width: 135px">
          <el-option label="全部变动项" value="ALL" />
          <el-option label="仅空值新增" value="FILL" />
          <el-option label="仅覆盖已有" value="OVERWRITE" />
          <el-option label="仅列表合并" value="MERGE_LIST" />
          <el-option label="仅高置信(≥80%)" value="HIGH_CONF" />
        </el-select>

        <el-input
          v-model="keyword"
          size="small"
          clearable
          placeholder="搜索字段/值/原文依据..."
          style="width: 210px"
        />

        <el-checkbox v-model="showSame" size="small">
          显示一致项 ({{ sameCount }})
        </el-checkbox>
      </div>

      <div class="diff-quick-actions">
        <el-button size="small" plain @click="selectAllFill">全选新增</el-button>
        <el-button size="small" plain @click="selectHighConfidence">全选高置信</el-button>
        <el-button size="small" plain @click="clearSelection">清空</el-button>
      </div>
    </div>

    <el-empty v-if="filteredRows.length === 0" :image-size="64" description="当前筛选条件下没有可核对的字段提案" />

    <el-table
      v-else
      :data="filteredRows"
      row-key="id"
      border
      stripe
      size="small"
      max-height="460"
      class="diff-table"
    >
      <el-table-column width="46" align="center">
        <template #header>
          <el-checkbox
            :model-value="allVisibleChecked"
            :indeterminate="someVisibleChecked"
            @change="toggleAllVisible"
          />
        </template>
        <template #default="{ row }">
          <el-checkbox
            :model-value="selectedSet.has(row.id)"
            :disabled="row.action === 'SAME'"
            @change="(val) => toggleRow(row.id, val)"
          />
        </template>
      </el-table-column>

      <el-table-column type="expand" width="38">
        <template #default="{ row }">
          <div class="diff-expand-box">
            <div class="expand-meta">
              <span><b>字段键名：</b><code>{{ row.fieldKey }}</code></span>
              <span v-if="row.unit"><b>规范单位：</b>{{ row.unit }}</span>
              <span v-if="row.unitConversionNote" class="conv-note"><b>单位换算：</b>{{ row.unitConversionNote }}</span>
            </div>
            <div v-if="row.evidence" class="expand-evidence">
              <b>原文依据：</b>{{ row.evidence }}
            </div>
            <div v-if="row.valueType === 'TABLE_LIST' && Array.isArray(row.proposedValue)" class="expand-list">
              <b>拟写入明细（共 {{ row.proposedValue.length }} 条）：</b>
              <pre class="json-pre">{{ formatPrettyJson(row.proposedValue) }}</pre>
            </div>
            <div v-else-if="row.valueType === 'MONTHLY_ARRAY' && Array.isArray(row.proposedValue)" class="expand-months">
              <div v-for="m in 12" :key="m" class="m-chip" :class="{ filled: row.proposedValue[m - 1] !== null && row.proposedValue[m - 1] !== undefined }">
                <span class="mc-lbl">{{ m }}月</span>
                <span class="mc-val">{{ row.proposedValue[m - 1] ?? '-' }}</span>
              </div>
            </div>
            <div v-else-if="row.valueType === 'STRING_LIST' && Array.isArray(row.proposedValue)" class="expand-tags">
              <el-tag v-for="(s, idx) in row.proposedValue" :key="idx" size="small" effect="plain">{{ s }}</el-tag>
            </div>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="板块 / 字段" min-width="170">
        <template #default="{ row }">
          <div class="field-cell-head">
            <el-tag size="small" type="info" effect="plain">{{ row.sectionLabel }}</el-tag>
            <el-tag
              v-if="row.action === 'OVERWRITE'"
              size="small"
              type="warning"
              effect="dark"
            >覆盖已有</el-tag>
            <el-tag
              v-else-if="row.action === 'FILL'"
              size="small"
              type="success"
              effect="light"
            >新增</el-tag>
            <el-tag
              v-else-if="row.action === 'MERGE_LIST'"
              size="small"
              type="primary"
              effect="light"
            >合并列表</el-tag>
            <el-tag v-else size="small" type="info" effect="plain">一致</el-tag>
          </div>
          <div class="field-name-line">{{ row.fieldLabel }}</div>
        </template>
      </el-table-column>

      <el-table-column label="当前值" min-width="140">
        <template #default="{ row }">
          <span :class="{ 'muted-empty': row.currentDisplay === '（空）' }">{{ row.currentDisplay }}</span>
        </template>
      </el-table-column>

      <el-table-column label="AI 预填值（可微调）" min-width="235">
        <template #default="{ row }">
          <template v-if="editable && (row.valueType === 'SCALAR' || row.valueType === 'YEAR_MAP_VALUE') && row.action !== 'SAME'">
            <div class="inline-edit-row">
              <el-select
                v-if="typeof row.proposedValue === 'boolean'"
                v-model="editedValues[row.id]"
                size="small"
                style="width: 110px"
                @change="ensureChecked(row.id)"
              >
                <el-option label="是" :value="true" />
                <el-option label="否" :value="false" />
              </el-select>
              <el-input-number
                v-else-if="typeof row.proposedValue === 'number'"
                v-model="editedValues[row.id]"
                size="small"
                :controls="false"
                style="width: 135px"
                @change="ensureChecked(row.id)"
              />
              <el-input
                v-else
                v-model="editedValues[row.id]"
                size="small"
                style="flex: 1"
                @input="ensureChecked(row.id)"
              />
              <span v-if="row.unit" class="unit-suffix">{{ row.unit }}</span>
            </div>
          </template>
          <template v-else>
            <div class="proposed-display">
              <b class="proposed-val">{{ row.proposedDisplay }}</b>
              <div v-if="(row.valueType === 'TABLE_LIST' || row.valueType === 'STRING_LIST') && row.action !== 'SAME'" class="merge-mode-row">
                <el-radio-group v-model="mergeModes[row.id]" size="small">
                  <el-radio-button label="MERGE">追加合并</el-radio-button>
                  <el-radio-button label="REPLACE">替换原有</el-radio-button>
                </el-radio-group>
              </div>
            </div>
          </template>
          <div v-if="row.unitConversionNote" class="unit-conv-tag">
            <el-icon><InfoFilled /></el-icon> {{ row.unitConversionNote }}
          </div>
        </template>
      </el-table-column>

      <el-table-column label="置信度" width="84" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="confTagType(row.confidence)" effect="light">
            {{ Math.round(Number(row.confidence || 0) * 100) }}%
          </el-tag>
        </template>
      </el-table-column>

      <el-table-column label="原文依据" min-width="180">
        <template #default="{ row }">
          <el-tooltip v-if="row.evidence" :content="row.evidence" placement="top" :show-after="250">
            <div class="evidence-ellipsis">{{ row.evidence }}</div>
          </el-tooltip>
          <span v-else class="muted-empty">—</span>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch } from 'vue'
import { filterProposals } from '@/utils/surveyAiUtils'

const props = defineProps({
  proposals: { type: Array, default: () => [] },
  modelValue: { type: Array, default: () => [] },
  editable: { type: Boolean, default: true }
})

const emit = defineEmits(['update:modelValue'])

const sectionFilter = ref('')
const actionFilter = ref('ALL')
const keyword = ref('')
const showSame = ref(false)

const editedValues = reactive({})
const mergeModes = reactive({})

watch(
  () => props.proposals,
  (list) => {
    for (const k of Object.keys(editedValues)) delete editedValues[k]
    for (const k of Object.keys(mergeModes)) delete mergeModes[k]
    for (const p of Array.isArray(list) ? list : []) {
      editedValues[p.id] = p.proposedValue
      mergeModes[p.id] = p.listMergeMode || 'MERGE'
    }
  },
  { immediate: true }
)

const sectionOptions = computed(() => {
  const map = new Map()
  for (const p of props.proposals || []) {
    if (p?.sectionKey && !map.has(p.sectionKey)) {
      map.set(p.sectionKey, p.sectionLabel || p.sectionKey)
    }
  }
  return Array.from(map.entries()).map(([key, label]) => ({ key, label }))
})

const sameCount = computed(() => (props.proposals || []).filter((p) => p?.action === 'SAME').length)

const filteredRows = computed(() =>
  filterProposals(props.proposals, {
    sectionKey: sectionFilter.value,
    actionFilter: actionFilter.value,
    keyword: keyword.value,
    showSame: showSame.value
  })
)

const selectedSet = computed(() => new Set(props.modelValue || []))

const selectableVisibleRows = computed(() => filteredRows.value.filter((r) => r.action !== 'SAME'))

const allVisibleChecked = computed(
  () => selectableVisibleRows.value.length > 0 && selectableVisibleRows.value.every((r) => selectedSet.value.has(r.id))
)

const someVisibleChecked = computed(() => {
  const hit = selectableVisibleRows.value.filter((r) => selectedSet.value.has(r.id)).length
  return hit > 0 && hit < selectableVisibleRows.value.length
})

const toggleRow = (id, checked) => {
  const next = new Set(props.modelValue || [])
  if (checked) next.add(id)
  else next.delete(id)
  emit('update:modelValue', Array.from(next))
}

const ensureChecked = (id) => {
  if (!selectedSet.value.has(id)) {
    toggleRow(id, true)
  }
}

const toggleAllVisible = (checked) => {
  const next = new Set(props.modelValue || [])
  for (const r of selectableVisibleRows.value) {
    if (checked) next.add(r.id)
    else next.delete(r.id)
  }
  emit('update:modelValue', Array.from(next))
}

const selectAllFill = () => {
  const ids = (props.proposals || []).filter((p) => p.action === 'FILL').map((p) => p.id)
  emit('update:modelValue', ids)
}

const selectHighConfidence = () => {
  const ids = (props.proposals || [])
    .filter((p) => p.action !== 'SAME' && Number(p.confidence || 0) >= 0.8)
    .map((p) => p.id)
  emit('update:modelValue', ids)
}

const clearSelection = () => {
  emit('update:modelValue', [])
}

const confTagType = (c) => {
  const n = Number(c || 0)
  if (n >= 0.85) return 'success'
  if (n >= 0.65) return 'primary'
  return 'warning'
}

const formatPrettyJson = (obj) => {
  try {
    return JSON.stringify(obj, null, 2)
  } catch {
    return String(obj)
  }
}

const getEditedSelections = () => {
  const set = selectedSet.value
  return (props.proposals || [])
    .filter((p) => p && set.has(p.id) && p.action !== 'SAME')
    .map((p) => ({
      fieldKey: p.fieldKey,
      value: Object.prototype.hasOwnProperty.call(editedValues, p.id) ? editedValues[p.id] : p.proposedValue,
      listMergeMode: mergeModes[p.id] || p.listMergeMode || 'MERGE'
    }))
}

defineExpose({ getEditedSelections })
</script>

<style scoped>
.ai-diff-wrap {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.diff-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.diff-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.diff-quick-actions {
  display: flex;
  gap: 6px;
}
.field-cell-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  margin-bottom: 3px;
}
.field-name-line {
  font-weight: 600;
  color: #0f172a;
  font-size: 12.5px;
}
.muted-empty {
  color: #94a3b8;
  font-size: 12px;
}
.inline-edit-row {
  display: flex;
  align-items: center;
  gap: 6px;
}
.unit-suffix {
  font-size: 11.5px;
  color: #64748b;
  white-space: nowrap;
}
.proposed-val {
  color: #1d4ed8;
  font-size: 12.5px;
}
.merge-mode-row {
  margin-top: 4px;
}
.unit-conv-tag {
  margin-top: 3px;
  font-size: 11px;
  color: #0284c7;
  display: flex;
  align-items: center;
  gap: 3px;
  line-height: 1.3;
}
.evidence-ellipsis {
  font-size: 11.5px;
  color: #475569;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  line-height: 1.4;
}
.diff-expand-box {
  padding: 10px 14px;
  background: rgba(241, 246, 253, 0.72);
  border-radius: 8px;
  border: 1px solid rgba(191, 219, 254, 0.65);
  font-size: 12px;
  color: #334155;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.expand-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
}
.conv-note {
  color: #0284c7;
}
.expand-evidence {
  line-height: 1.5;
  background: rgba(255, 255, 255, 0.92);
  padding: 6px 10px;
  border-radius: 6px;
  border: 1px solid #dbe4f0;
}
.json-pre {
  margin: 4px 0 0;
  padding: 8px 10px;
  background: #f1f5f9;
  color: #1e293b;
  border: 1px solid #cbd5e1;
  border-radius: 6px;
  font-size: 11.5px;
  max-height: 240px;
  overflow: auto;
}
.expand-months {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 6px;
}
.m-chip {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 4px 6px;
  display: flex;
  justify-content: space-between;
  font-size: 11.5px;
  color: #94a3b8;
}
.m-chip.filled {
  border-color: #93c5fd;
  background: #eff6ff;
  color: #1e3a8a;
  font-weight: 600;
}
.expand-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
@media (max-width: 768px) {
  .diff-quick-actions {
    width: 100%;
    flex-wrap: wrap;
  }
  .expand-months {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}
</style>
