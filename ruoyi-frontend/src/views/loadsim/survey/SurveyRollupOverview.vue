<template>
  <div>
    <el-card shadow="never" style="margin-bottom: 14px">
      <div class="rollup-toolbar">
        <div style="display: flex; align-items: center; gap: 10px; flex-wrap: wrap">
          <span style="font-weight: 600">统计范围：</span>
          <el-tree-select
            v-model="rootProjectId"
            :data="treeOptions"
            node-key="projectId"
            :props="{ label: 'projectName', children: 'children', value: 'projectId' }"
            check-strictly
            clearable
            default-expand-all
            placeholder="全部可见项目"
            style="width: 260px"
            @change="fetchOverview"
          />
          <el-button size="small" @click="fetchOverview">刷新总览</el-button>
        </div>
        <el-button v-if="canExport" type="success" size="small" :loading="exporting" @click="handleExportRollup">
          <el-icon><Download /></el-icon> 导出区域收资进度汇总总表 (.xlsx)
        </el-button>
      </div>

      <div class="rollup-stat-grid" :class="{ 'has-fallback': hasFallbackEnergyFee }">
        <div class="stat-pill"><div class="lbl">覆盖项目数</div><div class="val">{{ overview.summary?.projectCount ?? 0 }}</div></div>
        <div class="stat-pill"><div class="lbl">已建档 / 已完备</div><div class="val">{{ overview.summary?.startedCount ?? 0 }} / {{ overview.summary?.completedCount ?? 0 }}</div></div>
        <div class="stat-pill"><div class="lbl">平均完备率</div><div class="val">{{ overview.summary?.avgCompletenessPct ?? 0 }}%</div></div>
        <div class="stat-pill"><div class="lbl">合计建筑面积</div><div class="val">{{ fmtNum(overview.summary?.totalBuildingAreaM2) }} ㎡</div></div>
        <div class="stat-pill"><div class="lbl">合计变压器</div><div class="val">{{ fmtNum(overview.summary?.totalTransformerKva) }} kVA</div></div>
        <div v-if="hasFallbackEnergyFee" class="stat-pill"><div class="lbl">年能源总费用</div><div class="val">{{ fmtNum(overview.summary?.totalEnergyFeeWan) }} 万元</div></div>
      </div>

      <div
        v-if="summaryPastThreeYearFees.length > 0"
        class="rollup-year-fee-grid"
        :class="`cols-${summaryPastThreeYearFees.length}`"
      >
        <div v-for="yf in summaryPastThreeYearFees" :key="yf.year" class="year-fee-pill">
          <div class="yf-head">
            <span class="lbl">{{ yf.year }}年水电气暖总费用</span>
            <el-tag size="small" type="warning" effect="plain">{{ yf.projectCount }} 个项目</el-tag>
          </div>
          <div class="val text-amber">{{ fmtNum(yf.totalWan) }} <small>万元</small></div>
          <div v-if="formatYearFeeBreakdown(yf)" class="yf-sub">{{ formatYearFeeBreakdown(yf) }}</div>
        </div>
      </div>
    </el-card>

    <el-card shadow="never">
      <el-table :data="overview.items || []" v-loading="loading" border stripe size="small">
        <el-table-column prop="projectName" label="项目名称" min-width="180" fixed="left">
          <template #default="{ row }">
            <el-button link type="primary" @click="$emit('select-project', row.projectId)">
              {{ row.projectName }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column prop="parentName" label="所属分组" min-width="130" show-overflow-tooltip />
        <el-table-column prop="templateShortLabel" label="模板类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.templateShortLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="收资状态" width="95" align="center">
          <template #default="{ row }">
            <el-tag
              size="small"
              :type="row.surveyStatus === 'REVIEWED' ? 'success' : (row.surveyStatus === 'COMPLETED' ? 'primary' : (row.surveyStatus === 'DRAFT' ? 'warning' : 'info'))"
            >
              {{ statusText(row.surveyStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="完备率" width="145" align="center">
          <template #default="{ row }">
            <el-progress :percentage="row.completenessPct || 0" :stroke-width="10" />
          </template>
        </el-table-column>
        <el-table-column label="建筑面积(㎡)" width="110" align="right">
          <template #default="{ row }">{{ fmtNum(row.buildingAreaM2) }}</template>
        </el-table-column>
        <el-table-column label="屋顶面积(㎡)" width="110" align="right">
          <template #default="{ row }">{{ fmtNum(row.roofAreaM2) }}</template>
        </el-table-column>
        <el-table-column label="供暖面积(㎡)" width="110" align="right">
          <template #default="{ row }">{{ fmtNum(row.heatingAreaM2) }}</template>
        </el-table-column>
        <el-table-column label="变压器(kVA)" width="105" align="right">
          <template #default="{ row }">{{ fmtNum(row.transformerTotalKva) }}</template>
        </el-table-column>
        <el-table-column
          v-for="yf in summaryPastThreeYearFees"
          :key="'col-' + yf.year"
          :label="`${yf.year}年水电气暖(万元)`"
          width="150"
          align="right"
        >
          <template #default="{ row }">
            <el-tooltip
              v-if="getRowYearFee(row, yf.year)"
              placement="top"
              :content="formatYearFeeBreakdown(getRowYearFee(row, yf.year)) || `合计 ${fmtNum(getRowYearFee(row, yf.year).totalWan)} 万元`"
            >
              <span class="fee-cell-val">{{ fmtNum(getRowYearFee(row, yf.year).totalWan) }}</span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column v-if="hasFallbackEnergyFee" label="年能源费(万元)" width="115" align="right">
          <template #default="{ row }">{{ fmtNum(row.totalEnergyFeeWan) }}</template>
        </el-table-column>
        <el-table-column prop="attachmentCount" label="附件" width="65" align="center" />
        <el-table-column label="操作" width="135" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="$emit('select-project', row.projectId)">
              {{ canEdit ? '填报' : '查看' }}
            </el-button>
            <el-button
              v-if="canShare"
              link
              type="success"
              size="small"
              @click="$emit('share-project', { projectId: row.projectId, projectName: row.projectName })"
            >
              分享
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { surveyApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { formatYearFeeBreakdown } from './surveyFieldOptions'

defineProps({
  canEdit: { type: Boolean, default: false },
  canExport: { type: Boolean, default: false },
  canShare: { type: Boolean, default: false }
})

defineEmits(['select-project', 'share-project'])

const projectStore = useProjectStore()
const rootProjectId = ref(null)
const loading = ref(false)
const exporting = ref(false)
const overview = ref({ summary: {}, items: [] })

const treeOptions = computed(() => projectStore.projectTree || [])

const summaryPastThreeYearFees = computed(() => {
  const list = overview.value.summary?.pastThreeYearFees
  if (!Array.isArray(list)) return []
  return list.filter((item) => Number(item?.totalWan || 0) > 0)
})

const hasFallbackEnergyFee = computed(() => {
  if (summaryPastThreeYearFees.value.length > 0) return false
  if (Number(overview.value.summary?.totalEnergyFeeWan || 0) > 0) return true
  const items = Array.isArray(overview.value.items) ? overview.value.items : []
  return items.some((r) => Number(r?.totalEnergyFeeWan || 0) > 0)
})

const getRowYearFee = (row, year) => {
  const entry = row?.pastThreeYearFees?.[String(year)]
  return Number(entry?.totalWan || 0) > 0 ? entry : null
}

const fetchOverview = async () => {
  loading.value = true
  try {
    const res = await surveyApi.getOverview(rootProjectId.value)
    overview.value = res.data || { summary: {}, items: [] }
  } finally {
    loading.value = false
  }
}

const handleExportRollup = async () => {
  exporting.value = true
  try {
    await surveyApi.exportRollup(rootProjectId.value)
  } finally {
    exporting.value = false
  }
}

const statusText = (s) => {
  if (s === 'REVIEWED') return '已审核'
  if (s === 'COMPLETED') return '已完备'
  if (s === 'DRAFT') return '草稿'
  return '未填报'
}

const fmtNum = (v) => {
  if (v === null || v === undefined || v === '') return '-'
  const n = Number(v)
  return Number.isFinite(n) ? n.toLocaleString('zh-CN', { maximumFractionDigits: 2 }) : '-'
}

onMounted(() => {
  fetchOverview()
})
</script>

<style scoped>
.rollup-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.rollup-stat-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 10px;
  margin-top: 14px;
}
.rollup-stat-grid.has-fallback {
  grid-template-columns: repeat(6, minmax(0, 1fr));
}
.stat-pill {
  background: rgba(255, 255, 255, 0.56);
  border: 1px solid rgba(255, 255, 255, 0.84);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.92), 0 4px 12px -4px rgba(15, 23, 42, 0.05);
  border-radius: 12px;
  padding: 10px 12px;
  min-width: 0;
}
.rollup-year-fee-grid {
  display: grid;
  gap: 10px;
  margin-top: 10px;
}
.rollup-year-fee-grid.cols-1 {
  grid-template-columns: minmax(0, 1fr);
}
.rollup-year-fee-grid.cols-2 {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}
.rollup-year-fee-grid.cols-3 {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}
.year-fee-pill {
  background: rgba(255, 251, 235, 0.72);
  border: 1px solid rgba(245, 158, 11, 0.25);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.92), 0 4px 12px -4px rgba(15, 23, 42, 0.05);
  border-radius: 12px;
  padding: 10px 14px;
  min-width: 0;
}
.yf-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.yf-head .lbl {
  font-size: 12px;
  font-weight: 600;
  color: #475569;
}
.year-fee-pill .val {
  font-family: var(--es-font-mono, monospace);
  font-variant-numeric: tabular-nums;
  font-size: 17px;
  font-weight: 700;
  margin-top: 4px;
}
.year-fee-pill .val small {
  font-size: 12px;
  font-weight: 500;
  color: #64748b;
}
.text-amber {
  color: #d97706;
}
.yf-sub {
  font-size: 11.5px;
  color: #64748b;
  margin-top: 3px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.fee-cell-val {
  font-family: var(--es-font-mono, monospace);
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  color: #0f172a;
  cursor: default;
}
@media (max-width: 1439px) {
  .rollup-stat-grid,
  .rollup-stat-grid.has-fallback {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}
@media (max-width: 768px) {
  .rollup-stat-grid,
  .rollup-stat-grid.has-fallback {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .rollup-year-fee-grid.cols-2,
  .rollup-year-fee-grid.cols-3 {
    grid-template-columns: minmax(0, 1fr);
  }
}
.stat-pill .lbl {
  font-size: 12px;
  color: #64748b;
}
.stat-pill .val {
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
  margin-top: 2px;
}
@media (max-width: 768px) {
  .rollup-toolbar > div {
    width: 100%;
  }
  .rollup-toolbar .el-tree-select {
    width: 100% !important;
  }
}
</style>
