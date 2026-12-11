<template>
  <div class="province-glass-panel">
    <div class="panel-head">
      <span class="panel-title">
        {{ activeProvince ? `${activeProvince} · 地市分布` : `省域项目分布 Top ${topN}` }}
      </span>
      <button
        v-if="activeProvince"
        type="button"
        class="back-nation-btn"
        @click="$emit('exit-province')"
      >
        ← 返回全国
      </button>
      <span v-else class="panel-hint">点击下钻</span>
    </div>

    <div v-if="displayItems.length > 0" class="province-list">
      <div
        v-for="item in displayItems"
        :key="item.name"
        :class="['province-row', { 'is-clickable': isItemClickable(item) }]"
        @click="handleFocus(item)"
      >
        <div class="province-meta">
          <span class="province-name">{{ item.name }}</span>
          <span class="province-count tabular-nums">{{ item.count }} 个</span>
        </div>
        <div class="province-track">
          <div class="province-fill" :style="{ width: barWidth(item.count) }"></div>
        </div>
      </div>
    </div>
    <div v-else class="empty-tip">
      {{ activeProvince ? '该省暂无地市分布数据' : '暂无省域分布数据' }}
    </div>

    <div class="legend-bar">
      <span class="legend-item">
        <i class="legend-dot" style="background: #3b82f6"></i>综合/工商业
      </span>
      <span class="legend-item">
        <i class="legend-dot" style="background: #f59e0b"></i>学校园区
      </span>
      <span class="legend-item">
        <i class="legend-dot" style="background: #10b981"></i>医院24h
      </span>
      <span class="legend-item">
        <i class="legend-dot" style="background: #a855f7"></i>市政路灯
      </span>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  provinces: {
    type: Array,
    default: () => []
  },
  cities: {
    type: Array,
    default: () => []
  },
  activeProvince: {
    type: String,
    default: ''
  },
  topN: {
    type: Number,
    default: 5
  }
})

const emit = defineEmits(['focus-province', 'focus-city', 'exit-province'])

const displayItems = computed(() => (props.activeProvince ? props.cities : props.provinces))

const maxCount = computed(() => {
  return Math.max(1, ...displayItems.value.map((p) => p.count || 0))
})

function barWidth(count) {
  return `${Math.max(12, Math.round((count / maxCount.value) * 100))}%`
}

function isItemClickable(item) {
  if (props.activeProvince) {
    return item.lng != null && item.lat != null
  }
  return item.name !== '未分省' || (item.lng != null && item.lat != null)
}

function handleFocus(item) {
  if (!isItemClickable(item)) return
  if (props.activeProvince) {
    emit('focus-city', item)
  } else {
    emit('focus-province', item)
  }
}
</script>

<style scoped>
.province-glass-panel {
  position: absolute;
  left: 12px;
  bottom: 16px;
  z-index: 12;
  width: 244px;
  padding: 12px;
  border-radius: 12px;
  background: rgba(6, 20, 46, 0.8);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  border: 1px solid rgba(96, 165, 250, 0.25);
  box-shadow: 0 8px 24px rgba(2, 8, 22, 0.44);
  color: #f1f5f9;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  margin-bottom: 8px;
}

.panel-title {
  font-size: 12px;
  font-weight: 600;
  color: #dbeafe;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.panel-hint {
  font-size: 12px;
  color: rgba(147, 197, 253, 0.78);
  flex-shrink: 0;
}

.back-nation-btn {
  border: 1px solid rgba(96, 165, 250, 0.42);
  background: rgba(37, 99, 235, 0.28);
  color: #bfdbfe;
  border-radius: 6px;
  padding: 1px 7px;
  font-size: 12px;
  cursor: pointer;
  flex-shrink: 0;
}

.back-nation-btn:hover {
  background: rgba(37, 99, 235, 0.6);
  color: #ffffff;
}

.province-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.province-row.is-clickable {
  cursor: pointer;
}

.province-row.is-clickable:hover .province-name {
  color: #93c5fd;
}

.province-meta {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  margin-bottom: 3px;
}

.province-name {
  color: #e2e8f0;
  transition: color 0.15s ease;
}

.province-count {
  color: #93c5fd;
  font-weight: 600;
}

.province-track {
  height: 6px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.85);
  overflow: hidden;
}

.province-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #2563eb 0%, #38bdf8 100%);
}

.empty-tip {
  padding: 12px 0;
  text-align: center;
  font-size: 12px;
  color: #94a3b8;
}

.legend-bar {
  margin-top: 10px;
  padding-top: 9px;
  border-top: 1px solid rgba(96, 165, 250, 0.2);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 4px 8px;
  font-size: 12px;
  color: #cbd5e1;
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}

.legend-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
}

@media (max-width: 1024px) {
  .province-glass-panel {
    display: none;
  }
}
</style>
