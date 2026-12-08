<template>
  <div>
    <div v-if="!collapsed" class="drawer-mobile-backdrop" @click="$emit('update:collapsed', true)" />
    <div v-if="!collapsed" class="project-drawer">
      <div class="drawer-head">
        <div class="drawer-title-wrap">
          <span class="drawer-title">项目总览与预警</span>
          <span v-if="staleCount > 0" class="stale-pill">{{ staleCount }} 待重算</span>
        </div>
        <button type="button" class="collapse-link" @click="$emit('update:collapsed', true)">
          收起
        </button>
      </div>

      <div class="drawer-filters">
        <el-input
          :model-value="keyword"
          size="small"
          clearable
          placeholder="搜索项目名称 / 省市..."
          @update:model-value="$emit('update:keyword', $event)"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>

        <div class="filter-chips">
          <button
            v-for="tab in filterTabs"
            :key="tab.id"
            type="button"
            :class="[
              'chip-btn',
              {
                active: filter === tab.id,
                'is-danger': tab.id === 'STALE',
                'is-amber': tab.id === 'UNLOCATED'
              }
            ]"
            @click="$emit('update:filter', tab.id)"
          >
            {{ tab.label }}<span v-if="tab.badge > 0" class="chip-badge">{{ tab.badge }}</span>
          </button>
        </div>
      </div>

      <div class="drawer-list">
        <div
          v-for="proj in projects"
          :key="proj.projectId"
          :class="['proj-item', { active: proj.projectId === selectedId }]"
          @click="handleItemClick(proj)"
        >
          <div class="proj-row-top">
            <div class="proj-name-wrap">
              <span
                class="proj-dot"
                :style="{ background: proj.hasStaleModules ? '#ef4444' : getSceneMeta(proj.sceneType).color }"
              ></span>
              <span class="proj-name">{{ proj.projectName }}</span>
            </div>
            <span class="voltage-tag">{{ proj.voltageLevel || '10kV' }}</span>
          </div>

          <div class="proj-row-bottom">
            <span class="proj-loc">
              {{ formatLocation(proj) }}
            </span>
            <template v-if="!hasValidProjectCoords(proj)">
              <button
                v-if="canEdit"
                type="button"
                class="loc-fix-btn"
                title="点击补录项目地理坐标"
                @click.stop="$emit('edit-location', proj)"
              >
                补录坐标
              </button>
              <span v-else class="status-unlocated">未设坐标</span>
            </template>
            <span v-else-if="proj.hasStaleModules" class="status-stale">
              待重算
            </span>
            <span v-else class="status-ok tabular-nums">
              收资 {{ proj.surveyCompletenessPct ?? 0 }}%
            </span>
          </div>
        </div>

        <div v-if="projects.length === 0" class="drawer-empty">
          无匹配项目
        </div>
      </div>
    </div>

    <button
      v-else
      type="button"
      class="expand-btn"
      @click="$emit('update:collapsed', false)"
    >
      <span>项目列表 ({{ projects.length }})</span>
      <span v-if="staleCount > 0" class="expand-dot"></span>
    </button>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { formatProjectLocationSummary, hasValidProjectCoords } from '@/utils/projectLocationUtils'
import { getSceneMeta } from '../homeDataUtils'

const props = defineProps({
  projects: {
    type: Array,
    default: () => []
  },
  selectedId: {
    type: Number,
    default: null
  },
  staleCount: {
    type: Number,
    default: 0
  },
  unlocatedCount: {
    type: Number,
    default: 0
  },
  canEdit: {
    type: Boolean,
    default: false
  },
  keyword: {
    type: String,
    default: ''
  },
  filter: {
    type: String,
    default: 'ALL'
  },
  collapsed: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits([
  'update:keyword',
  'update:filter',
  'update:collapsed',
  'select-project',
  'edit-location'
])

const filterTabs = computed(() => [
  { id: 'ALL', label: '全部', badge: 0 },
  { id: 'PV_STORAGE', label: '光储', badge: 0 },
  { id: 'ROOFTOP_PV', label: '光伏', badge: 0 },
  { id: 'STALE', label: '待重算', badge: 0 },
  { id: 'UNLOCATED', label: '未定位', badge: props.unlocatedCount }
])

function formatLocation(proj) {
  return formatProjectLocationSummary(proj) || '未填写省市区'
}

function handleItemClick(proj) {
  if (!hasValidProjectCoords(proj) && props.canEdit) {
    emit('edit-location', proj)
    return
  }
  emit('select-project', proj)
}
</script>

<style scoped>
.project-drawer {
  position: absolute;
  top: var(--gis-top-offset, 12px);
  right: 12px;
  bottom: 46px;
  z-index: 15;
  width: 274px;
  display: flex;
  flex-direction: column;
  border-radius: 12px;
  background: rgba(6, 20, 46, 0.82);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  border: 1px solid rgba(96, 165, 250, 0.25);
  box-shadow: 0 8px 28px rgba(2, 8, 22, 0.48);
  color: #f1f5f9;
  overflow: hidden;
}

.drawer-head {
  padding: 10px 12px;
  border-bottom: 1px solid rgba(96, 165, 250, 0.2);
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-shrink: 0;
}

.drawer-title-wrap {
  display: flex;
  align-items: center;
  gap: 6px;
}

.drawer-title {
  font-size: 13px;
  font-weight: 600;
  color: #ffffff;
}

.stale-pill {
  padding: 2px 7px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  background: rgba(239, 68, 68, 0.22);
  color: #fca5a5;
  border: 1px solid rgba(248, 113, 113, 0.35);
  line-height: 1.1;
}

.collapse-link {
  border: none;
  background: transparent;
  color: #93c5fd;
  font-size: 12px;
  cursor: pointer;
  padding: 3px 6px;
  border-radius: 6px;
}

.collapse-link:hover {
  background: rgba(59, 130, 246, 0.2);
  color: #ffffff;
}

.drawer-filters {
  padding: 10px;
  border-bottom: 1px solid rgba(96, 165, 250, 0.16);
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex-shrink: 0;
}

.drawer-filters :deep(.el-input__wrapper) {
  background: rgba(4, 12, 31, 0.65);
  box-shadow: 0 0 0 1px rgba(96, 165, 250, 0.25) inset;
}

.drawer-filters :deep(.el-input__wrapper:hover) {
  background: rgba(8, 22, 52, 0.82);
  box-shadow: 0 0 0 1px rgba(96, 165, 250, 0.45) inset;
}

.drawer-filters :deep(.el-input__wrapper.is-focus) {
  background: rgba(8, 22, 52, 0.94);
  box-shadow: 0 0 0 1px #38bdf8 inset, 0 0 0 2px rgba(56, 189, 248, 0.2);
}

.drawer-filters :deep(.el-input__inner) {
  color: #f8fafc;
  caret-color: #38bdf8;
}

.drawer-filters :deep(.el-input__inner::placeholder),
.drawer-filters :deep(.el-input__prefix) {
  color: #94a3b8;
}

.filter-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.chip-btn {
  flex: 1 1 auto;
  min-width: 44px;
  border: none;
  border-radius: 6px;
  padding: 4px 5px;
  font-size: 12px;
  color: #cbd5e1;
  background: rgba(15, 23, 42, 0.55);
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 3px;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.chip-btn:hover {
  background: rgba(59, 130, 246, 0.22);
  color: #ffffff;
}

.chip-btn.is-danger {
  color: #fca5a5;
}

.chip-btn.is-amber {
  color: #fde68a;
}

.chip-btn.active {
  background: #2563eb;
  color: #ffffff;
  font-weight: 600;
}

.chip-badge {
  padding: 0 4px;
  border-radius: 999px;
  font-size: 11px;
  background: rgba(245, 158, 11, 0.28);
  color: #fef3c7;
  line-height: 1.25;
}

.drawer-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.proj-item {
  padding: 8px 10px;
  border-radius: 8px;
  background: rgba(4, 12, 31, 0.42);
  border: 1px solid rgba(96, 165, 250, 0.15);
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}

.proj-item:hover {
  background: rgba(59, 130, 246, 0.16);
  border-color: rgba(96, 165, 250, 0.38);
}

.proj-item.active {
  background: rgba(37, 99, 235, 0.28);
  border-color: rgba(96, 165, 250, 0.72);
}

.proj-row-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.proj-name-wrap {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.proj-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex-shrink: 0;
}

.proj-name {
  font-size: 12px;
  font-weight: 600;
  color: #f8fafc;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.voltage-tag {
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 12px;
  background: rgba(59, 130, 246, 0.22);
  color: #bfdbfe;
  line-height: 1.2;
}

.proj-row-bottom {
  margin-top: 5px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  font-size: 12px;
}

.proj-loc {
  color: #94a3b8;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.status-unlocated {
  color: #fbbf24;
  flex-shrink: 0;
}

.loc-fix-btn {
  flex-shrink: 0;
  border: 1px solid rgba(251, 191, 36, 0.55);
  background: rgba(245, 158, 11, 0.22);
  color: #fef3c7;
  border-radius: 6px;
  padding: 1px 7px;
  font-size: 12px;
  line-height: 1.3;
  cursor: pointer;
}

.loc-fix-btn:hover {
  background: rgba(245, 158, 11, 0.42);
  color: #ffffff;
}

.status-stale {
  color: #f87171;
  font-weight: 600;
  flex-shrink: 0;
}

.status-ok {
  color: #6ee7b7;
  flex-shrink: 0;
}

.drawer-empty {
  padding: 32px 0;
  text-align: center;
  font-size: 12px;
  color: #94a3b8;
}

.expand-btn {
  position: absolute;
  top: var(--gis-top-offset, 12px);
  right: 12px;
  z-index: 15;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 7px 12px;
  border-radius: 10px;
  background: rgba(6, 20, 46, 0.85);
  backdrop-filter: blur(10px);
  border: 1px solid rgba(96, 165, 250, 0.3);
  color: #e2e8f0;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.expand-btn:hover {
  color: #ffffff;
  border-color: rgba(147, 197, 253, 0.6);
}

.expand-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #f87171;
}

.drawer-mobile-backdrop {
  display: none;
}

@media (max-width: 992px) {
  .drawer-mobile-backdrop {
    display: block;
    position: absolute;
    inset: 0;
    z-index: 28;
    background: rgba(2, 8, 22, 0.52);
    backdrop-filter: blur(2px);
  }
  .expand-btn {
    top: auto;
    right: auto;
    left: 10px;
    bottom: calc(14px + env(safe-area-inset-bottom));
    padding: 8px 14px;
    border-radius: 999px;
    box-shadow: 0 6px 20px rgba(2, 8, 22, 0.55);
  }
  .project-drawer {
    left: 8px;
    right: 8px;
    top: auto;
    bottom: calc(8px + env(safe-area-inset-bottom));
    width: auto;
    height: min(68dvh, 520px);
    z-index: 30;
    border-radius: 16px;
  }
  .proj-item {
    padding: 10px 12px;
  }
}
</style>
