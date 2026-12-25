<template>
  <el-card shadow="never" class="hl-card tables-card">
    <template #header>
      <div class="tables-head">
        <div class="es-sec-title">
          <el-icon><Grid /></el-icon>
          <span>热区明细输入（三张行行对齐表 · 共 {{ zones.length }} / {{ MAX_ZONES }} 个热区）</span>
          <el-tag v-if="localChecks.incompleteZoneCount > 0" size="small" type="warning" effect="light">
            {{ localChecks.incompleteZoneCount }} 个热区待补填几何参数
          </el-tag>
          <el-tag v-else-if="localChecks.areaAligned" size="small" type="success" effect="light">
            面积已对齐 ({{ localChecks.areaSumM2 }} ㎡)
          </el-tag>
          <el-tag v-else size="small" type="danger" effect="light">
            面积差 {{ localChecks.areaDiffM2 > 0 ? '+' : '' }}{{ localChecks.areaDiffM2 }} ㎡
          </el-tag>
        </div>

        <div class="tables-actions">
          <el-radio-group v-model="layoutMode" size="small">
            <el-radio-button label="STACKED">三表平铺</el-radio-button>
            <el-radio-button label="TABS">Tab 紧凑</el-radio-button>
          </el-radio-group>
          <el-button
            v-if="!readonly"
            size="small"
            type="primary"
            :disabled="zones.length >= MAX_ZONES"
            @click="$emit('add-zone')"
          >
            <el-icon><Plus /></el-icon> 新增热区
          </el-button>
        </div>
      </div>
    </template>

    <!-- Tab 模式切换栏 -->
    <el-tabs v-if="layoutMode === 'TABS'" v-model="activeTab" class="compact-tabs">
      <el-tab-pane label="表1 · 基本与几何参数" name="t1" />
      <el-tab-pane label="表2 · 围护构造与 U 值" name="t2" />
      <el-tab-pane label="表3 · 冷风渗透与室内得热" name="t3" />
    </el-tabs>

    <!-- ==================== 表 1 · 热区基本参数 ==================== -->
    <div v-show="layoutMode === 'STACKED' || activeTab === 't1'" class="sub-table-block">
      <div class="sub-table-title">
        <span>表 1 · 热区基本参数（收资未采集的周长/净高/窗墙比留空手填，琥珀框标示待填）</span>
        <span class="sub-table-hint">明细面积合计：<b>{{ localChecks.areaSumM2 }}</b> ㎡ · 人数合计：<b>{{ localChecks.personsSum }}</b> 人</span>
      </div>

      <el-table
        :data="zones"
        border
        size="small"
        class="hl-table"
        :row-class-name="rowHighlightClass"
        @cell-mouse-enter="onRowEnter"
        @cell-mouse-leave="hoveredIdx = -1"
      >
        <el-table-column type="index" label="#" width="42" align="center" fixed="left" />
        <el-table-column label="热区名称" min-width="125" fixed="left">
          <template #default="{ row }">
            <el-input
              v-model="row.name"
              :disabled="readonly"
              size="small"
              placeholder="如：教学楼"
              @input="markManual(row, 'name')"
            />
          </template>
        </el-table-column>
        <el-table-column label="年代(覆盖)" width="152">
          <template #default="{ row }">
            <el-select
              v-model="row.eraOverride"
              :disabled="readonly"
              size="small"
              clearable
              placeholder="跟随全局"
              style="width: 100%"
              @change="$emit('zone-era-change', row)"
            >
              <el-option v-for="e in ERA_OPTIONS" :key="e.code" :label="e.label" :value="e.code" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="面积 (㎡)" width="108">
          <template #default="{ row }">
            <el-input-number
              v-model="row.areaM2"
              :disabled="readonly"
              :min="0"
              :precision="1"
              :controls="false"
              size="small"
              placeholder="待手填"
              style="width: 100%"
              :class="cellClass(row, 'areaM2', !(Number(row.areaM2) > 0))"
              @change="markManual(row, 'areaM2')"
            />
          </template>
        </el-table-column>
        <el-table-column label="人数" width="84">
          <template #default="{ row }">
            <el-input-number
              v-model="row.persons"
              :disabled="readonly"
              :min="0"
              :precision="0"
              :controls="false"
              size="small"
              style="width: 100%"
              @change="markManual(row, 'persons')"
            />
          </template>
        </el-table-column>
        <el-table-column label="层数" width="70">
          <template #default="{ row }">
            <el-input-number
              v-model="row.floors"
              :disabled="readonly"
              :min="1"
              :max="100"
              :precision="0"
              :controls="false"
              size="small"
              placeholder="层"
              style="width: 100%"
              :class="cellClass(row, 'floors', !(Number(row.floors) >= 1))"
              @change="markManual(row, 'floors')"
            />
          </template>
        </el-table-column>
        <el-table-column label="结构层高 (m)" width="96">
          <template #default="{ row }">
            <el-input-number
              v-model="row.structHeightM"
              :disabled="readonly"
              :min="1"
              :max="40"
              :precision="1"
              :controls="false"
              size="small"
              placeholder="如 3.9"
              style="width: 100%"
              :class="cellClass(row, 'structHeightM', !(Number(row.structHeightM) > 0))"
              @change="markManual(row, 'structHeightM')"
            />
          </template>
        </el-table-column>
        <el-table-column label="净高 (m)" width="92">
          <template #default="{ row }">
            <el-input-number
              v-model="row.netHeightM"
              :disabled="readonly"
              :min="1"
              :max="40"
              :precision="1"
              :controls="false"
              size="small"
              placeholder="待手填"
              style="width: 100%"
              :class="cellClass(row, 'netHeightM', !(Number(row.netHeightM) > 0))"
              @change="markManual(row, 'netHeightM')"
            />
          </template>
        </el-table-column>
        <el-table-column label="外墙周长 (m)" width="112">
          <template #default="{ row }">
            <div class="input-with-tag">
              <el-input-number
                v-model="row.perimeterM"
                :disabled="readonly"
                :min="0"
                :precision="1"
                :controls="false"
                size="small"
                placeholder="待手填"
                style="width: 100%"
                :class="cellClass(row, 'perimeterM', !(Number(row.perimeterM) > 0))"
                @change="markManual(row, 'perimeterM')"
              />
              <el-tooltip v-if="row.fieldSources?.perimeterM === 'ROOFTOP'" content="来自同项目屋面光伏排布" placement="top">
                <span class="src-dot src-rooftop">屋</span>
              </el-tooltip>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="窗墙比" width="90">
          <template #default="{ row }">
            <el-input-number
              v-model="row.wwr"
              :disabled="readonly"
              :min="0"
              :max="0.9"
              :step="0.01"
              :precision="3"
              :controls="false"
              size="small"
              placeholder="0.2~0.4"
              style="width: 100%"
              :class="cellClass(row, 'wwr', row.wwr === null || row.wwr === undefined || row.wwr === '')"
              @change="markManual(row, 'wwr')"
            />
          </template>
        </el-table-column>
        <el-table-column label="室内温度 (℃)" width="96">
          <template #default="{ row }">
            <el-input-number
              v-model="row.indoorTempC"
              :disabled="readonly"
              :min="5"
              :max="32"
              :precision="1"
              :controls="false"
              size="small"
              style="width: 100%"
              @change="markManual(row, 'indoorTempC')"
            />
          </template>
        </el-table-column>
        <el-table-column label="主导朝向" width="88">
          <template #default="{ row }">
            <el-select
              v-model="row.orientation"
              :disabled="readonly"
              size="small"
              style="width: 100%"
              @change="markManual(row, 'orientation')"
            >
              <el-option v-for="o in ORIENTATION_OPTIONS" :key="o.code" :label="o.label" :value="o.code" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column v-if="!readonly" label="操作" width="96" align="center" fixed="right">
          <template #default="{ $index }">
            <el-button link type="primary" size="small" :disabled="zones.length >= MAX_ZONES" @click="$emit('copy-zone', $index)">复制</el-button>
            <el-button link type="danger" size="small" :disabled="zones.length <= 1" @click="$emit('remove-zone', $index)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- ==================== 表 2 · 围护构造与 U 值 ==================== -->
    <div v-show="layoutMode === 'STACKED' || activeTab === 't2'" class="sub-table-block">
      <div class="sub-table-title">
        <span>表 2 · 围护构造与传热系数 U 值（默认跟随全局/热区年代自动联动；单格改写后带「覆」微标，点击可恢复联动）</span>
      </div>

      <el-table
        :data="zones"
        border
        size="small"
        class="hl-table"
        :row-class-name="rowHighlightClass"
        @cell-mouse-enter="onRowEnter"
        @cell-mouse-leave="hoveredIdx = -1"
      >
        <el-table-column type="index" label="#" width="42" align="center" fixed="left" />
        <el-table-column label="热区名称" width="120" fixed="left">
          <template #default="{ row }">
            <span class="zone-name-ro">{{ row.name || '未命名' }}</span>
          </template>
        </el-table-column>

        <!-- 4 个部位的构造档 -->
        <el-table-column v-for="part in ENVELOPE_PARTS" :key="`tier_${part}`" :label="`${PART_LABELS[part]}构造`" width="142">
          <template #default="{ row }">
            <div class="override-cell">
              <el-select
                :model-value="row.envelope?.[part]?.tier"
                :disabled="readonly"
                size="small"
                style="width: 100%"
                @change="(val) => $emit('tier-change', row, part, val)"
              >
                <el-option
                  v-for="item in tiersFor(part)"
                  :key="item.tier"
                  :label="`${item.tier} (${item.u})`"
                  :value="item.tier"
                />
                <el-option :value="CUSTOM_TIER" label="自定义" />
              </el-select>
              <el-tooltip
                v-if="row.envelope?.[part]?.tierOverridden && !readonly"
                content="已手动覆盖年代默认构造，点击恢复跟随年代"
                placement="top"
              >
                <button type="button" class="ov-badge" @click="$emit('restore-part', row, part)">覆</button>
              </el-tooltip>
            </div>
          </template>
        </el-table-column>

        <!-- 4 个部位的 U 值 -->
        <el-table-column v-for="part in ENVELOPE_PARTS" :key="`u_${part}`" :label="`${PART_LABELS[part]} U`" width="88">
          <template #default="{ row }">
            <div class="override-cell">
              <el-input-number
                :model-value="row.envelope?.[part]?.u"
                :disabled="readonly"
                :min="0.01"
                :max="10"
                :step="0.05"
                :precision="2"
                :controls="false"
                size="small"
                style="width: 100%"
                :class="{
                  'is-auto-u': !row.envelope?.[part]?.uOverridden,
                  'is-pending-manual': !(Number(row.envelope?.[part]?.u) > 0)
                }"
                @change="(val) => $emit('u-change', row, part, val)"
              />
              <el-tooltip
                v-if="row.envelope?.[part]?.uOverridden && !readonly"
                content="已手动覆盖 U 值，点击恢复跟随年代"
                placement="top"
              >
                <button type="button" class="ov-badge" @click="$emit('restore-part', row, part)">覆</button>
              </el-tooltip>
            </div>
          </template>
        </el-table-column>

        <!-- 4 个部位的修正系数 k -->
        <el-table-column v-for="part in ENVELOPE_PARTS" :key="`k_${part}`" :label="`${PART_LABELS[part]} k`" width="74">
          <template #default="{ row }">
            <el-input-number
              v-model="row.envelope[part].k"
              :disabled="readonly"
              :min="0.1"
              :max="3"
              :step="0.05"
              :precision="2"
              :controls="false"
              size="small"
              style="width: 100%"
              @change="$emit('change')"
            />
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- ==================== 表 3 · 冷风渗透与室内得热 ==================== -->
    <div v-show="layoutMode === 'STACKED' || activeTab === 't3'" class="sub-table-block">
      <div class="sub-table-title">
        <span>表 3 · 冷风渗透与室内得热（灰底列为实时自动计算结果；仅「计入得热=是」时计算白天净负荷）</span>
        <span v-if="lightingDensityRefWm2" class="sub-table-hint">
          收资灯具折算照明密度参考：<b>{{ lightingDensityRefWm2 }} W/㎡</b>
        </span>
      </div>

      <el-table
        :data="zones"
        border
        size="small"
        class="hl-table"
        :row-class-name="rowHighlightClass"
        @cell-mouse-enter="onRowEnter"
        @cell-mouse-leave="hoveredIdx = -1"
      >
        <el-table-column type="index" label="#" width="42" align="center" fixed="left" />
        <el-table-column label="热区名称" width="120" fixed="left">
          <template #default="{ row }">
            <span class="zone-name-ro">{{ row.name || '未命名' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="缝隙 n1" width="80">
          <template #default="{ row }">
            <el-input-number v-model="row.infil.n1" :disabled="readonly" :min="0" :max="3" :step="0.05" :precision="2" :controls="false" size="small" style="width: 100%" @change="$emit('change')" />
          </template>
        </el-table-column>
        <el-table-column label="开窗 N(次/h)" width="88">
          <template #default="{ row }">
            <el-input-number v-model="row.infil.openPerHour" :disabled="readonly" :min="0" :max="20" :precision="1" :controls="false" size="small" style="width: 100%" @change="$emit('change')" />
          </template>
        </el-table-column>
        <el-table-column label="时长 t(分)" width="80">
          <template #default="{ row }">
            <el-input-number v-model="row.infil.openMinutes" :disabled="readonly" :min="0" :max="60" :precision="1" :controls="false" size="small" style="width: 100%" @change="$emit('change')" />
          </template>
        </el-table-column>
        <el-table-column label="换气 n2" width="76">
          <template #default="{ row }">
            <el-input-number v-model="row.infil.n2" :disabled="readonly" :min="0" :max="20" :precision="1" :controls="false" size="small" style="width: 100%" @change="$emit('change')" />
          </template>
        </el-table-column>

        <el-table-column label="折算 n3" width="76" align="right" class-name="auto-col">
          <template #default="{ $index }">{{ fmtAuto(zoneRes($index)?.n3, 3) }}</template>
        </el-table-column>
        <el-table-column label="综合换气 n" width="84" align="right" class-name="auto-col">
          <template #default="{ $index }">{{ fmtAuto(zoneRes($index)?.nTotal, 3) }}</template>
        </el-table-column>
        <el-table-column label="体积 (m³)" width="90" align="right" class-name="auto-col">
          <template #default="{ $index }">{{ fmtAuto(zoneRes($index)?.volumeM3, 0) }}</template>
        </el-table-column>
        <el-table-column label="冷风 (kW)" width="88" align="right" class-name="auto-col auto-strong">
          <template #default="{ $index }">{{ fmtAuto(zoneRes($index)?.infiltrationKw, 1) }}</template>
        </el-table-column>

        <el-table-column label="人数" width="70" align="right" class-name="auto-col">
          <template #default="{ row }">{{ row.persons ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="人均显热(W/人)" width="102">
          <template #default="{ row }">
            <el-input-number v-model="row.gains.sensibleWPerPerson" :disabled="readonly" :min="0" :max="300" :precision="0" :controls="false" size="small" style="width: 100%" @change="$emit('change')" />
          </template>
        </el-table-column>
        <el-table-column label="照明密度(W/㎡)" width="102">
          <template #default="{ row }">
            <el-input-number v-model="row.gains.lightingWPerM2" :disabled="readonly" :min="0" :max="60" :precision="1" :controls="false" size="small" style="width: 100%" @change="$emit('change')" />
          </template>
        </el-table-column>
        <el-table-column label="人员(kW)" width="76" align="right" class-name="auto-col">
          <template #default="{ $index }">{{ includeGains ? fmtAuto(zoneRes($index)?.peopleKw, 1) : '—' }}</template>
        </el-table-column>
        <el-table-column label="照明(kW)" width="76" align="right" class-name="auto-col">
          <template #default="{ $index }">{{ includeGains ? fmtAuto(zoneRes($index)?.lightingKw, 1) : '—' }}</template>
        </el-table-column>
        <el-table-column label="太阳(kW)" width="76" align="right" class-name="auto-col">
          <template #default="{ $index }">{{ includeGains ? fmtAuto(zoneRes($index)?.solarKw, 1) : '—' }}</template>
        </el-table-column>
        <el-table-column label="白天净负荷(kW)" width="108" align="right" class-name="auto-col auto-strong">
          <template #default="{ $index }">{{ includeGains ? fmtAuto(zoneRes($index)?.dayNetLoadKw, 1) : '—' }}</template>
        </el-table-column>
      </el-table>
    </div>
  </el-card>
</template>

<script setup>
import { ref, watch } from 'vue'
import {
  CUSTOM_TIER,
  ENVELOPE_PARTS,
  ERA_OPTIONS,
  MAX_ZONES,
  ORIENTATION_OPTIONS,
  PART_LABELS
} from '@/utils/heatLoadUtils'

const props = defineProps({
  zones: { type: Array, required: true },
  zoneResults: { type: Array, default: () => [] },
  paramsLib: { type: Object, default: () => ({ envelopeTiers: {} }) },
  localChecks: { type: Object, default: () => ({}) },
  includeGains: { type: Boolean, default: false },
  lightingDensityRefWm2: { type: Number, default: null },
  readonly: { type: Boolean, default: false }
})

const emit = defineEmits([
  'change',
  'add-zone',
  'copy-zone',
  'remove-zone',
  'zone-era-change',
  'tier-change',
  'u-change',
  'restore-part'
])

const savedMode = localStorage.getItem('heatload_table_layout_mode')
const layoutMode = ref(savedMode === 'TABS' ? 'TABS' : 'STACKED')
const activeTab = ref('t1')
const hoveredIdx = ref(-1)

watch(layoutMode, (v) => {
  try {
    localStorage.setItem('heatload_table_layout_mode', v)
  } catch (_) {
    // ignore storage quota
  }
})

function tiersFor(part) {
  return props.paramsLib?.envelopeTiers?.[part] || []
}

function zoneRes(index) {
  return props.zoneResults?.[index] || null
}

function markManual(row, field) {
  if (!row.fieldSources) row.fieldSources = {}
  row.fieldSources[field] = 'MANUAL'
  emit('change')
}

function cellClass(row, field, isMissing) {
  if (isMissing) return 'is-pending-manual'
  if (row.fieldSources?.[field] === 'SURVEY' || row.fieldSources?.[field] === 'ROOFTOP') {
    return 'is-prefilled'
  }
  return ''
}

function onRowEnter(row) {
  hoveredIdx.value = props.zones.indexOf(row)
}

function rowHighlightClass({ rowIndex }) {
  return rowIndex === hoveredIdx.value ? 'hl-sync-hover-row' : ''
}

function fmtAuto(val, digits = 1) {
  if (val === null || val === undefined || Number.isNaN(Number(val))) return '—'
  return Number(val).toFixed(digits)
}
</script>

<style scoped>
.tables-card {
  margin-bottom: 14px;
}
.tables-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.tables-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.compact-tabs {
  margin-bottom: 8px;
}
.sub-table-block {
  margin-bottom: 16px;
}
.sub-table-block:last-child {
  margin-bottom: 0;
}
.sub-table-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  background: rgba(29, 78, 216, 0.06);
  border-left: 3px solid var(--es-primary, #1d4ed8);
  padding: 6px 10px;
  margin-bottom: 8px;
  border-radius: 4px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--es-text-primary, #0b1730);
}
.sub-table-hint {
  font-weight: 400;
  color: var(--es-text-secondary, #475569);
  font-variant-numeric: tabular-nums;
}
.zone-name-ro {
  font-weight: 600;
  color: var(--es-text-primary, #0b1730);
}
.input-with-tag,
.override-cell {
  position: relative;
  display: flex;
  align-items: center;
  gap: 3px;
}
.ov-badge {
  position: absolute;
  top: -4px;
  right: -3px;
  z-index: 2;
  border: 1px solid rgba(217, 119, 6, 0.45);
  background: #fffbeb;
  color: #b45309;
  font-size: 10px;
  font-weight: 700;
  line-height: 14px;
  padding: 0 4px;
  border-radius: 4px;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}
.ov-badge:hover {
  background: #d97706;
  color: #ffffff;
}
.src-dot {
  flex-shrink: 0;
  font-size: 10px;
  padding: 1px 4px;
  border-radius: 3px;
  font-weight: 600;
}
.src-rooftop {
  background: rgba(8, 145, 178, 0.14);
  color: #0891b2;
}
.is-pending-manual :deep(.el-input__wrapper:not(.is-focus)) {
  box-shadow: 0 0 0 1px rgba(217, 119, 6, 0.48) inset;
  background: rgba(255, 251, 235, 0.62);
}
.is-prefilled :deep(.el-input__wrapper:not(.is-focus)) {
  background: rgba(239, 246, 255, 0.65);
}
.is-auto-u :deep(.el-input__wrapper:not(.is-focus)) {
  background: rgba(248, 250, 252, 0.88);
}
.hl-table :deep(.auto-col) {
  background: rgba(241, 245, 249, 0.58);
  color: #334155;
  font-variant-numeric: tabular-nums;
}
.hl-table :deep(.auto-strong) {
  font-weight: 700;
  color: #0b1730;
}
.hl-table :deep(.hl-sync-hover-row td) {
  background-color: rgba(29, 78, 216, 0.055) !important;
}
@media (max-width: 768px) {
  .tables-head,
  .sub-table-title {
    flex-direction: column;
    align-items: flex-start;
  }
  .tables-actions {
    width: 100%;
    justify-content: space-between;
  }
}
</style>
