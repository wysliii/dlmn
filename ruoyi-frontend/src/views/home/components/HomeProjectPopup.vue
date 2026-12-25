<template>
  <div
    v-if="project && position"
    class="gis-project-popup"
    :style="{ left: `${position.x}px`, top: `${position.y}px` }"
  >
    <div class="popup-head">
      <div class="popup-title-col">
        <div class="popup-title">{{ project.projectName }}</div>
        <div class="popup-sub">{{ locationLine }}</div>
      </div>
      <button type="button" class="popup-close" aria-label="关闭弹窗" @click="$emit('close')">
        <el-icon :size="15"><Close /></el-icon>
      </button>
    </div>

    <div class="popup-tags">
      <span class="pill pill-blue">{{ project.voltageLevel || '10kV' }}</span>
      <span class="pill pill-slate">{{ sceneLabel }}</span>
      <span v-if="project.hasPvStorage" class="pill pill-sky">光储联动</span>
      <span v-if="project.hasRooftopPv" class="pill pill-emerald">屋顶光伏</span>
      <span v-if="project.hasStaleModules" class="pill pill-danger">待重算</span>
      <button
        v-if="Number(metrics?.pendingQualityIssues) > 0"
        type="button"
        class="pill pill-danger pill-btn"
        title="点击直达数据质量检查"
        @click="$emit('navigate-module', '/loadsim/data-quality', project)"
      >
        质量异常 {{ metrics.pendingQualityIssues }}
      </button>
    </div>

    <div class="popup-survey">
      <div class="survey-row">
        <span>收资完成度</span>
        <span class="survey-pct tabular-nums">{{ surveyPct }}%</span>
      </div>
      <div class="survey-track">
        <div class="survey-fill" :style="{ width: `${surveyPct}%` }"></div>
      </div>
    </div>

    <div v-if="showStats" class="popup-stats tabular-nums">
      <div class="stat-cell">
        <div class="stat-label">负荷批次</div>
        <div class="stat-val">{{ project.rollupBatchCount ?? project.batchCount ?? 0 }}</div>
      </div>
      <div class="stat-cell">
        <div class="stat-label">聚合天数</div>
        <div class="stat-val">{{ project.rollupAggregatedDayCount ?? project.aggregatedDayCount ?? 0 }}</div>
      </div>
      <div class="stat-cell">
        <div class="stat-label">8760模拟</div>
        <div class="stat-val">{{ project.rollupSimTaskCount ?? project.simTaskCount ?? 0 }}</div>
      </div>
    </div>

    <div v-if="showEnergy && hasEnergyMetrics" class="popup-energy-row tabular-nums">
      <div class="energy-cell">
        <span class="energy-label">光伏装机</span>
        <span class="energy-val is-sky">{{ formatCapacityKw(metrics.pvInstalledCapKw) }}</span>
      </div>
      <div class="energy-cell">
        <span class="energy-label">储能容量</span>
        <span class="energy-val is-emerald">{{ formatEnergyKwh(metrics.essMaxCapacityKwh) }}</span>
      </div>
      <div class="energy-cell">
        <span class="energy-label">年节约</span>
        <span class="energy-val is-amber">{{ formatCurrencyYuan(metrics.annualSavingsYuan) }}</span>
      </div>
    </div>

    <div v-if="quickLinks.length > 0" class="popup-quick-links">
      <button
        v-for="link in quickLinks"
        :key="link.path"
        type="button"
        class="quick-link-pill"
        @click="$emit('navigate-module', link.path, project)"
      >
        {{ link.label }}
      </button>
    </div>

    <div class="popup-actions">
      <button type="button" class="btn-primary" @click="$emit('enter-project', project)">
        进入工作台
      </button>
      <button
        v-if="buildingBinding"
        type="button"
        class="btn-building"
        @click="$emit('open-building', project, buildingBinding)"
      >
        {{ buildingBinding.entry?.popupButtonLabel || '3D 建筑分层' }}
      </button>
      <button type="button" class="btn-ghost" @click="$emit('zoom-to', project)">
        拉近
      </button>
      <button
        v-if="canEdit"
        type="button"
        class="btn-ghost"
        @click="$emit('edit-location', project)"
      >
        改位置
      </button>
    </div>

    <div class="popup-arrow"></div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { formatProjectLocationSummary, hasValidProjectCoords } from '@/utils/projectLocationUtils'
import { formatCapacityKw, formatCurrencyYuan, formatEnergyKwh, getSceneMeta } from '../homeDataUtils'

const props = defineProps({
  project: {
    type: Object,
    default: null
  },
  position: {
    type: Object,
    default: null
  },
  metrics: {
    type: Object,
    default: null
  },
  canEdit: {
    type: Boolean,
    default: false
  },
  quickLinks: {
    type: Array,
    default: () => []
  },
  showStats: {
    type: Boolean,
    default: true
  },
  showEnergy: {
    type: Boolean,
    default: true
  },
  buildingBinding: {
    type: Object,
    default: null
  }
})

defineEmits(['close', 'enter-project', 'zoom-to', 'navigate-module', 'edit-location', 'open-building'])

const sceneLabel = computed(() => getSceneMeta(props.project?.sceneType).label)

const surveyPct = computed(() => {
  const val = Number(props.project?.surveyCompletenessPct ?? 0)
  return Number.isFinite(val) ? Math.max(0, Math.min(100, Math.round(val))) : 0
})

const hasEnergyMetrics = computed(() => {
  const m = props.metrics
  if (!m) return false
  return (
    Number(m.pvInstalledCapKw) > 0 ||
    Number(m.essMaxCapacityKwh) > 0 ||
    Number(m.annualPvGenKwh) > 0 ||
    Number(m.annualSavingsYuan) > 0
  )
})

const locationLine = computed(() => {
  if (!props.project) return ''
  const summary = formatProjectLocationSummary(props.project) || '未填写区域'
  if (hasValidProjectCoords(props.project)) {
    const lng = Number(props.project.longitude).toFixed(2)
    const lat = Number(props.project.latitude).toFixed(2)
    return `${summary} · ${lng}°E, ${lat}°N`
  }
  return summary
})
</script>

<style scoped>
.gis-project-popup {
  position: absolute;
  z-index: 20;
  width: 304px;
  padding: 12px;
  border-radius: 12px;
  transform: translate(-50%, calc(-100% - 16px));
  background: rgba(6, 20, 46, 0.9);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  border: 1px solid rgba(96, 165, 250, 0.36);
  box-shadow: 0 12px 32px rgba(2, 8, 22, 0.56);
  color: #f8fafc;
}

.popup-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.popup-title-col {
  min-width: 0;
}

.popup-title {
  font-size: 14px;
  font-weight: 700;
  color: #ffffff;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.popup-sub {
  margin-top: 2px;
  font-size: 12px;
  color: rgba(191, 219, 254, 0.8);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.popup-close {
  width: 26px;
  height: 26px;
  border-radius: 7px;
  border: 1px solid rgba(148, 163, 184, 0.25);
  background: rgba(255, 255, 255, 0.08);
  color: #cbd5e1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  cursor: pointer;
  padding: 0;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.popup-close:hover {
  background: rgba(239, 68, 68, 0.28);
  border-color: rgba(248, 113, 113, 0.55);
  color: #ffffff;
}

.popup-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 8px;
}

.pill {
  padding: 2px 7px;
  border-radius: 5px;
  font-size: 12px;
  line-height: 1.2;
}

.pill-btn {
  cursor: pointer;
}

.pill-blue {
  background: rgba(59, 130, 246, 0.25);
  color: #bfdbfe;
  border: 1px solid rgba(96, 165, 250, 0.35);
}

.pill-slate {
  background: rgba(30, 41, 59, 0.85);
  color: #e2e8f0;
  border: 1px solid rgba(100, 116, 139, 0.45);
}

.pill-sky {
  background: rgba(14, 165, 233, 0.24);
  color: #bae6fd;
  border: 1px solid rgba(56, 189, 248, 0.38);
}

.pill-emerald {
  background: rgba(16, 185, 129, 0.24);
  color: #a7f3d0;
  border: 1px solid rgba(52, 211, 153, 0.38);
}

.pill-danger {
  background: rgba(239, 68, 68, 0.24);
  color: #fecaca;
  border: 1px solid rgba(248, 113, 113, 0.4);
}

.popup-survey {
  margin-top: 10px;
}

.survey-row {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: #cbd5e1;
  margin-bottom: 4px;
}

.survey-pct {
  font-weight: 600;
  color: #6ee7b7;
}

.survey-track {
  height: 6px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.9);
  overflow: hidden;
}

.survey-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #3b82f6 0%, #10b981 100%);
}

.popup-stats {
  margin-top: 8px;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 6px;
  text-align: center;
}

.stat-cell {
  border-radius: 6px;
  padding: 5px 4px;
  background: rgba(15, 23, 42, 0.65);
}

.stat-label {
  font-size: 12px;
  color: #94a3b8;
}

.stat-val {
  margin-top: 2px;
  font-size: 13px;
  font-weight: 700;
  color: #ffffff;
}

.popup-energy-row {
  margin-top: 7px;
  padding: 6px 8px;
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.72);
  border: 1px solid rgba(56, 189, 248, 0.18);
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 6px;
  text-align: center;
}

.energy-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.energy-label {
  font-size: 11px;
  color: #94a3b8;
}

.energy-val {
  font-size: 12px;
  font-weight: 700;
  color: #f8fafc;
}

.energy-val.is-sky {
  color: #7dd3fc;
}

.energy-val.is-emerald {
  color: #6ee7b7;
}

.energy-val.is-amber {
  color: #fcd34d;
}

.popup-quick-links {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.quick-link-pill {
  border: 1px solid rgba(96, 165, 250, 0.3);
  background: rgba(30, 58, 138, 0.35);
  color: #dbeafe;
  border-radius: 6px;
  padding: 3px 8px;
  font-size: 12px;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.quick-link-pill:hover {
  background: rgba(37, 99, 235, 0.75);
  color: #ffffff;
}

.popup-actions {
  margin-top: 10px;
  padding-top: 9px;
  border-top: 1px solid rgba(96, 165, 250, 0.2);
  display: flex;
  gap: 6px;
}

.btn-primary {
  flex: 1;
  border: none;
  border-radius: 8px;
  padding: 7px 10px;
  background: #2563eb;
  color: #ffffff;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.btn-primary:hover {
  background: #3b82f6;
}

.btn-building {
  border: 1px solid rgba(56, 189, 248, 0.55);
  border-radius: 8px;
  padding: 7px 10px;
  background: linear-gradient(135deg, rgba(14, 116, 144, 0.92), rgba(14, 165, 233, 0.85));
  color: #f0f9ff;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}

.btn-building:hover {
  background: linear-gradient(135deg, rgba(8, 145, 178, 0.98), rgba(56, 189, 248, 0.95));
  color: #ffffff;
}

.btn-ghost {
  border: 1px solid rgba(96, 165, 250, 0.3);
  border-radius: 8px;
  padding: 7px 10px;
  background: rgba(15, 23, 42, 0.75);
  color: #bfdbfe;
  font-size: 12px;
  cursor: pointer;
}

.btn-ghost:hover {
  background: rgba(30, 58, 138, 0.65);
  color: #ffffff;
}

.popup-arrow {
  position: absolute;
  left: 50%;
  bottom: -6px;
  width: 12px;
  height: 12px;
  transform: translateX(-50%) rotate(45deg);
  background: #071734;
  border-right: 1px solid rgba(96, 165, 250, 0.36);
  border-bottom: 1px solid rgba(96, 165, 250, 0.36);
}

@media (max-width: 768px) {
  .gis-project-popup {
    left: 10px !important;
    right: 10px !important;
    top: auto !important;
    bottom: calc(12px + env(safe-area-inset-bottom)) !important;
    width: auto !important;
    transform: none !important;
    max-height: 58dvh;
    overflow-y: auto;
    border-radius: 16px;
    z-index: 26;
    padding: 12px 14px 14px;
    -webkit-overflow-scrolling: touch;
  }
  .gis-project-popup::before {
    content: "";
    display: block;
    width: 36px;
    height: 4px;
    border-radius: 999px;
    background: rgba(148, 163, 184, 0.42);
    margin: 0 auto 8px;
  }
  .popup-arrow {
    display: none;
  }
  .popup-quick-links {
    flex-wrap: nowrap;
    overflow-x: auto;
    scrollbar-width: none;
    padding-bottom: 2px;
  }
  .popup-quick-links::-webkit-scrollbar {
    display: none;
  }
  .quick-link-pill {
    flex-shrink: 0;
    white-space: nowrap;
  }
  .btn-primary,
  .btn-building,
  .btn-ghost {
    min-height: 38px;
    font-size: 13px;
  }
}
</style>
