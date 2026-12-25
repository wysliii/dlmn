<template>
  <el-card shadow="never">
    <template #header>
      <div class="preview-header">
        <div>
          <span style="font-weight: 700; font-size: 15px">{{ templateTitle }}</span>
          <el-tag size="small" type="info" style="margin-left: 10px">1:1 官方 4 列标准对照视图</el-tag>
        </div>
        <div style="display: flex; gap: 10px; align-items: center; flex-wrap: wrap">
          <el-switch v-model="onlyUnfilled" active-text="仅看未填项" inactive-text="显示全部" />
          <el-button v-if="showExport" size="small" type="success" plain @click="$emit('export-excel')">导出 Excel</el-button>
          <el-button v-if="showExport" size="small" type="primary" plain @click="$emit('export-csv')">导出 CSV</el-button>
        </div>
      </div>
    </template>

    <el-table
      :data="filteredRows"
      :span-method="spanMethod"
      border
      size="small"
      style="width: 100%"
    >
      <el-table-column prop="section" label="项目" width="110" align="center" />
      <el-table-column prop="itemLabel" label="调研内容" min-width="220">
        <template #default="{ row }">
          <span style="font-weight: 600">{{ row.itemLabel }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="valueText" label="具体信息" min-width="280">
        <template #default="{ row }">
          <div v-if="row.valueText" class="multiline-cell">{{ row.valueText }}</div>
          <el-tag v-else size="small" type="warning" effect="plain">待补充</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="guideText" label="填写说明" min-width="260">
        <template #default="{ row }">
          <div class="multiline-cell guide-cell">{{ row.guideText }}</div>
        </template>
      </el-table-column>
      <el-table-column label="跳转" width="76" align="center">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="$emit('edit-section', row.sectionKey)">
            {{ canEdit ? '编辑' : '查看' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>

<script setup>
import { ref, computed } from 'vue'

const props = defineProps({
  templateTitle: { type: String, default: '' },
  rows: { type: Array, default: () => [] },
  showExport: { type: Boolean, default: true },
  canEdit: { type: Boolean, default: true }
})

defineEmits(['export-excel', 'export-csv', 'edit-section'])

const onlyUnfilled = ref(false)

const filteredRows = computed(() => {
  if (!onlyUnfilled.value) return props.rows
  return (props.rows || []).filter((r) => !r.filled)
})

const spanMethod = ({ rowIndex, columnIndex }) => {
  if (columnIndex !== 0) return { rowspan: 1, colspan: 1 }
  const list = filteredRows.value
  const currentSec = list[rowIndex]?.section
  if (rowIndex > 0 && list[rowIndex - 1]?.section === currentSec) {
    return { rowspan: 0, colspan: 0 }
  }
  let span = 1
  for (let i = rowIndex + 1; i < list.length; i++) {
    if (list[i]?.section === currentSec) span++
    else break
  }
  return { rowspan: span, colspan: 1 }
}
</script>

<style scoped>
.preview-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.multiline-cell {
  white-space: pre-line;
  line-height: 1.5;
}
.guide-cell {
  color: #64748b;
  font-size: 12px;
}
</style>
