<template>
  <div
    :class="['amap-center-pin', `is-${variant}`, { 'is-lifting': lifting, 'is-dropping': dropping }]"
    aria-hidden="true"
  >
    <div v-if="hint" class="pin-hint-bubble">{{ hint }}</div>
    <!-- 地面锚点圆点与柔和椭圆投影（精确位于地图中心 50%, 50%） -->
    <span class="pin-ground-shadow"></span>
    <span class="pin-ground-dot"></span>

    <!-- 高德水滴定位针（针尖精确贴合 50%, 50%） -->
    <div class="pin-body">
      <svg class="pin-svg" viewBox="0 0 34 44" width="34" height="44" xmlns="http://www.w3.org/2000/svg">
        <defs>
          <linearGradient :id="gradId" x1="0%" y1="0%" x2="0%" y2="100%">
            <stop offset="0%" :stop-color="topColor" />
            <stop offset="100%" :stop-color="bottomColor" />
          </linearGradient>
        </defs>
        <path
          d="M17 2C9.27 2 3 8.27 3 16c0 9.8 14 25.5 14 25.5S31 25.8 31 16C31 8.27 24.73 2 17 2z"
          :fill="`url(#${gradId})`"
          stroke="#ffffff"
          stroke-width="2.4"
          stroke-linejoin="round"
        />
        <circle cx="17" cy="15.5" r="5.2" fill="#ffffff" />
      </svg>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'

const props = defineProps({
  lifting: { type: Boolean, default: false },
  variant: {
    type: String,
    default: 'blue',
    validator: (v) => v === 'blue' || v === 'red'
  },
  hint: { type: String, default: '' }
})

const gradId = `amapCenterPinGrad_${Math.random().toString(36).slice(2, 8)}`
const topColor = computed(() => (props.variant === 'red' ? '#ff5a5f' : '#3b82f6'))
const bottomColor = computed(() => (props.variant === 'red' ? '#e11d48' : '#1677ff'))

const dropping = ref(false)
let dropTimer = null

watch(
  () => props.lifting,
  (nowLifting, wasLifting) => {
    if (wasLifting && !nowLifting) {
      dropping.value = false
      if (dropTimer) clearTimeout(dropTimer)
      // 触发落针回弹动画
      requestAnimationFrame(() => {
        dropping.value = true
        dropTimer = setTimeout(() => {
          dropping.value = false
          dropTimer = null
        }, 420)
      })
    } else if (nowLifting) {
      dropping.value = false
      if (dropTimer) {
        clearTimeout(dropTimer)
        dropTimer = null
      }
    }
  }
)

onBeforeUnmount(() => {
  if (dropTimer) {
    clearTimeout(dropTimer)
    dropTimer = null
  }
})
</script>

<style scoped>
.amap-center-pin {
  position: absolute;
  left: 50%;
  top: 50%;
  width: 0;
  height: 0;
  pointer-events: none;
  z-index: 10;
  user-select: none;
}

.pin-ground-shadow {
  position: absolute;
  left: 0;
  top: 0;
  width: 14px;
  height: 5px;
  border-radius: 50%;
  background: rgba(15, 23, 42, 0.34);
  transform: translate(-50%, -50%) scale(1);
  transition: transform 0.2s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.2s ease;
}

.pin-ground-dot {
  position: absolute;
  left: 0;
  top: 0;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: #1677ff;
  transform: translate(-50%, -50%);
  opacity: 0.75;
}

.is-red .pin-ground-dot {
  background: #e11d48;
}

.pin-body {
  position: absolute;
  left: 0;
  top: 0;
  transform: translate(-50%, -100%) translateY(0);
  transform-origin: 50% 100%;
  transition: transform 0.2s cubic-bezier(0.22, 1, 0.36, 1);
  filter: drop-shadow(0 4px 8px rgba(15, 23, 42, 0.32));
}

.pin-svg {
  display: block;
  width: 34px;
  height: 44px;
}

.is-lifting .pin-body {
  transform: translate(-50%, -100%) translateY(-12px);
}

.is-lifting .pin-ground-shadow {
  transform: translate(-50%, -50%) scale(0.65);
  opacity: 0.52;
}

.is-dropping .pin-body {
  animation: amapCenterPinBounce 0.38s cubic-bezier(0.22, 1, 0.36, 1);
}

.pin-hint-bubble {
  position: absolute;
  left: 0;
  bottom: 50px;
  transform: translateX(-50%);
  padding: 3px 9px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.85);
  color: #f8fafc;
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
  box-shadow: 0 3px 10px rgba(15, 23, 42, 0.28);
}

@keyframes amapCenterPinBounce {
  0% {
    transform: translate(-50%, -100%) translateY(-10px);
  }
  52% {
    transform: translate(-50%, -100%) translateY(0) scaleY(0.92) scaleX(1.06);
  }
  76% {
    transform: translate(-50%, -100%) translateY(-4px) scaleY(1.03) scaleX(0.98);
  }
  100% {
    transform: translate(-50%, -100%) translateY(0) scaleY(1) scaleX(1);
  }
}
</style>
