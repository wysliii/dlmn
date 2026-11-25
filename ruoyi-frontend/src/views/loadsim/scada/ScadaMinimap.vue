<template>
  <div class="scada-minimap" :class="{ collapsed: isCollapsed, 'is-dark': theme === 'dark' }">
    <div class="minimap-header">
      <span class="minimap-title">导航缩略图</span>
      <div class="minimap-btns">
        <button type="button" class="mini-btn" title="适配整幅画布" @click="$emit('fit-canvas')">适配</button>
        <button type="button" class="mini-btn" @click="isCollapsed = !isCollapsed">
          {{ isCollapsed ? '展开' : '收起' }}
        </button>
      </div>
    </div>

    <svg
      v-show="!isCollapsed"
      ref="miniSvgRef"
      :width="MINI_W"
      :height="MINI_H"
      :viewBox="`0 0 ${canvasWidth} ${canvasHeight}`"
      preserveAspectRatio="xMidYMid meet"
      class="minimap-svg"
      @mousedown.stop="onMouseDown"
    >
      <rect x="0" y="0" :width="canvasWidth" :height="canvasHeight" :fill="minimapBgFill" />
      <image
        v-if="bgImage"
        :href="bgImage"
        x="0"
        y="0"
        :width="canvasWidth"
        :height="canvasHeight"
        :opacity="bgImageOpacity ?? 0.92"
        :preserveAspectRatio="minimapPreserveAspectRatio"
      />
      <g v-for="n in visibleNodes" :key="`mm_${n.id}`">
        <rect
          :x="n.x"
          :y="n.y"
          :width="Math.max(12, n.width || 80)"
          :height="Math.max(10, n.height || 60)"
          :fill="getNodeFill(n)"
          :fill-opacity="n.type === 'zone_platform' ? 0.14 : 0.72"
          :stroke="getNodeStroke(n)"
          :stroke-width="selectedSet.has(n.id) ? 14 : 6"
          rx="6"
        />
      </g>

      <!-- 当前视口取景框 -->
      <rect
        :x="viewportBox.x"
        :y="viewportBox.y"
        :width="viewportBox.w"
        :height="viewportBox.h"
        fill="rgba(56, 189, 248, 0.12)"
        stroke="#38bdf8"
        stroke-width="14"
        rx="6"
      />
    </svg>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'

const props = defineProps({
  nodes: { type: Array, default: () => [] },
  selectedIds: { type: Array, default: () => [] },
  alarmingIds: { type: Array, default: () => [] },
  canvasWidth: { type: Number, default: 1520 },
  canvasHeight: { type: Number, default: 860 },
  panX: { type: Number, default: 0 },
  panY: { type: Number, default: 0 },
  zoom: { type: Number, default: 1 },
  viewportWidth: { type: Number, default: 1200 },
  viewportHeight: { type: Number, default: 720 },
  theme: { type: String, default: 'light' },
  bgColor: { type: String, default: '' },
  bgImage: { type: String, default: '' },
  bgImageOpacity: { type: Number, default: 0.92 },
  bgImageFit: { type: String, default: 'fill' }
})

const emit = defineEmits(['pan-to', 'fit-canvas'])

const minimapBgFill = computed(() => props.bgColor || (props.theme === 'dark' ? '#060d1c' : '#ffffff'))
const minimapPreserveAspectRatio = computed(() => {
  if (props.bgImageFit === 'contain') return 'xMidYMid meet'
  if (props.bgImageFit === 'cover') return 'xMidYMid slice'
  return 'none'
})

const MINI_W = 196
const MINI_H = 112
const isCollapsed = ref(typeof window !== 'undefined' && window.innerWidth <= 768)
const miniSvgRef = ref(null)
let dragging = false

const visibleNodes = computed(() => props.nodes.filter((n) => !n.hidden))
const selectedSet = computed(() => new Set(props.selectedIds))
const alarmingSet = computed(() => new Set(props.alarmingIds))

const getNodeFill = (n) => {
  if (alarmingSet.value.has(n.id) || n.props?.status === 'ALARM') return '#ef4444'
  return n.color || '#38bdf8'
}

const getNodeStroke = (n) => {
  if (selectedSet.value.has(n.id)) return '#fbbf24'
  if (alarmingSet.value.has(n.id) || n.props?.status === 'ALARM') return '#ef4444'
  return n.color || '#64748b'
}

const viewportBox = computed(() => {
  const z = Math.max(0.15, props.zoom)
  const w = props.viewportWidth / z
  const h = props.viewportHeight / z
  const x = -props.panX / z
  const y = -props.panY / z
  return {
    x: Math.max(-props.canvasWidth * 0.25, Math.min(props.canvasWidth * 0.95, x)),
    y: Math.max(-props.canvasHeight * 0.25, Math.min(props.canvasHeight * 0.95, y)),
    w: Math.max(80, Math.min(props.canvasWidth * 1.4, w)),
    h: Math.max(60, Math.min(props.canvasHeight * 1.4, h))
  }
})

const panToClient = (clientX, clientY) => {
  const svg = miniSvgRef.value
  if (!svg) return
  const rect = svg.getBoundingClientRect()
  if (rect.width <= 0 || rect.height <= 0) return
  const scale = Math.min(rect.width / props.canvasWidth, rect.height / props.canvasHeight)
  const drawW = props.canvasWidth * scale
  const drawH = props.canvasHeight * scale
  const offX = (rect.width - drawW) / 2
  const offY = (rect.height - drawH) / 2
  const worldX = (clientX - rect.left - offX) / scale
  const worldY = (clientY - rect.top - offY) / scale
  const targetPanX = props.viewportWidth / 2 - worldX * props.zoom
  const targetPanY = props.viewportHeight / 2 - worldY * props.zoom
  emit('pan-to', { panX: targetPanX, panY: targetPanY })
}

const onWindowMove = (e) => {
  if (!dragging) return
  panToClient(e.clientX, e.clientY)
}

const onWindowUp = () => {
  dragging = false
  window.removeEventListener('mousemove', onWindowMove)
  window.removeEventListener('mouseup', onWindowUp)
}

const onMouseDown = (e) => {
  dragging = true
  panToClient(e.clientX, e.clientY)
  window.addEventListener('mousemove', onWindowMove)
  window.addEventListener('mouseup', onWindowUp)
}

onBeforeUnmount(onWindowUp)
</script>

<style scoped>
.scada-minimap {
  position: absolute;
  right: 12px;
  bottom: 12px;
  z-index: 28;
  background: rgba(255, 255, 255, 0.96);
  border: 1px solid #cbd5e1;
  border-radius: 8px;
  box-shadow: 0 6px 18px rgba(15, 23, 42, 0.12);
  overflow: hidden;
  user-select: none;
}

.scada-minimap.is-dark {
  background: rgba(15, 23, 42, 0.9);
  border-color: #334155;
  box-shadow: 0 8px 20px rgba(0, 0, 0, 0.45);
}

.minimap-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 8px;
  background: #f8fafc;
  border-bottom: 1px solid #e2e8f0;
  gap: 8px;
}

.is-dark .minimap-header {
  background: rgba(30, 41, 59, 0.92);
  border-bottom-color: #334155;
}

.scada-minimap.collapsed .minimap-header {
  border-bottom: none;
}

.minimap-title {
  font-size: 11px;
  font-weight: 600;
  color: #334155;
}

.is-dark .minimap-title {
  color: #cbd5e1;
}

.minimap-btns {
  display: flex;
  gap: 4px;
}

.mini-btn {
  border: 1px solid #cbd5e1;
  background: #ffffff;
  color: #0284c7;
  font-size: 10px;
  padding: 1px 6px;
  border-radius: 4px;
  cursor: pointer;
}

.mini-btn:hover {
  background: #e0f2fe;
  border-color: #0284c7;
  color: #0369a1;
}

.is-dark .mini-btn {
  border-color: #475569;
  background: #1e293b;
  color: #93c5fd;
}

.is-dark .mini-btn:hover {
  background: #334155;
  color: #ffffff;
}

.minimap-svg {
  display: block;
  cursor: crosshair;
}
</style>
