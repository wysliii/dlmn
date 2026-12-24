<template>
  <el-dialog
    :model-value="visible"
    title="从项目收资表 / 屋面评估同步更新（逐字段差异勾选）"
    width="760px"
    destroy-on-close
    @update:model-value="$emit('update:visible', $event)"
  >
    <el-alert
      type="info"
      :closable="false"
      show-icon
      style="margin-bottom: 12px"
      title="已手工修改或从 Excel 导入的字段默认不勾选，避免静默覆盖您的实测数据；请按需勾选需要同步的项。"
    />

    <el-empty v-if="diffs.length === 0" description="当前方案与收资表、项目位置及屋面已有数据完全一致，无需更新" />

    <el-table
      v-else
      ref="tableRef"
      :data="diffs"
      border
      size="small"
      max-height="380"
      @selection-change="onSelectionChange"
    >
      <el-table-column type="selection" width="46" align="center" />
      <el-table-column prop="zoneName" label="归属" width="120" />
      <el-table-column prop="fieldLabel" label="字段" width="125" />
      <el-table-column label="当前值" min-width="130">
        <template #default="{ row }">
          <span>{{ row.currentValue ?? '（空）' }}</span>
          <el-tag v-if="row.currentSource === 'MANUAL'" size="small" type="warning" effect="plain" style="margin-left: 6px">手填</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="收资/上游最新值" min-width="145">
        <template #default="{ row }">
          <b style="color: #1d4ed8">{{ row.incomingValue ?? '—' }}</b>
          <el-tag size="small" type="info" effect="plain" style="margin-left: 6px">{{ sourceLabel(row.incomingSource) }}</el-tag>
        </template>
      </el-table-column>
    </el-table>

    <template #footer>
      <el-button @click="$emit('update:visible', false)">取消</el-button>
      <el-button type="primary" :disabled="selectedIds.length === 0" @click="confirmApply">
        应用已勾选的 {{ selectedIds.length }} 项更新
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, watch, nextTick } from 'vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  diffs: { type: Array, default: () => [] }
})

const emit = defineEmits(['update:visible', 'apply'])

const tableRef = ref(null)
const selectedIds = ref([])

watch(() => [props.visible, props.diffs], () => {
  if (!props.visible) return
  nextTick(() => {
    if (!tableRef.value) return
    tableRef.value.clearSelection()
    for (const row of props.diffs || []) {
      if (row.defaultChecked) {
        tableRef.value.toggleRowSelection(row, true)
      }
    }
  })
}, { deep: true })

function onSelectionChange(rows) {
  selectedIds.value = rows.map((r) => r.id)
}

function sourceLabel(src) {
  if (src === 'ROOFTOP') return '屋面排布'
  if (src === 'SURVEY') return '收资表'
  return '项目位置'
}

function confirmApply() {
  emit('apply', [...selectedIds.value])
  emit('update:visible', false)
}
</script>
