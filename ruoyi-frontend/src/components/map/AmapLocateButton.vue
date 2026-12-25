<template>
  <button
    type="button"
    :class="[
      'amap-locate-btn',
      `is-${theme}`,
      `is-${size}`,
      { 'is-located': located, 'is-loading': loading, 'has-label': Boolean(label) }
    ]"
    :title="title"
    :aria-label="title"
    :disabled="disabled || loading"
    @click.stop="$emit('click', $event)"
  >
    <!-- 加载中旋转指示 -->
    <svg
      v-if="loading"
      class="locate-spinner"
      viewBox="0 0 24 24"
      fill="none"
      aria-hidden="true"
    >
      <circle
        cx="12"
        cy="12"
        r="8.5"
        stroke="currentColor"
        stroke-width="2.4"
        stroke-opacity="0.25"
      />
      <path
        d="M20.5 12a8.5 8.5 0 0 0-8.5-8.5"
        stroke="currentColor"
        stroke-width="2.4"
        stroke-linecap="round"
      />
    </svg>

    <!-- 高德 / 现代地图斜向 GPS 导航箭头 -->
    <svg
      v-else
      class="locate-arrow"
      viewBox="0 0 24 24"
      aria-hidden="true"
    >
      <path
        d="M20.2 3.8L3.6 10.6c-.7.3-.6 1.3.1 1.5l6.6 1.9 1.9 6.6c.2.7 1.2.8 1.5.1L20.2 3.8z"
        :fill="located ? 'currentColor' : 'none'"
        stroke="currentColor"
        stroke-width="1.9"
        stroke-linejoin="round"
      />
    </svg>

    <span v-if="label" class="locate-label">{{ label }}</span>
  </button>
</template>

<script setup>
defineProps({
  loading: { type: Boolean, default: false },
  located: { type: Boolean, default: false },
  theme: {
    type: String,
    default: 'light',
    validator: (v) => v === 'light' || v === 'dark'
  },
  size: {
    type: String,
    default: 'md',
    validator: (v) => v === 'sm' || v === 'md' || v === 'lg'
  },
  title: { type: String, default: '查看当前位置' },
  label: { type: String, default: '' },
  disabled: { type: Boolean, default: false }
})

defineEmits(['click'])
</script>

<style scoped>
.amap-locate-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  padding: 0;
  cursor: pointer;
  flex-shrink: 0;
  transition: background-color 0.16s ease, border-color 0.16s ease, color 0.16s ease,
    box-shadow 0.16s ease, transform 0.12s ease;
}

.amap-locate-btn:active:not(:disabled) {
  transform: scale(0.95);
}

.amap-locate-btn:disabled {
  cursor: not-allowed;
  opacity: 0.72;
}

/* 尺寸规格 */
.amap-locate-btn.is-sm {
  width: 32px;
  height: 32px;
  border-radius: 7px;
}

.amap-locate-btn.is-md {
  width: 34px;
  height: 34px;
  border-radius: 8px;
}

.amap-locate-btn.is-lg {
  width: 44px;
  height: 44px;
  border-radius: 50%;
}

.amap-locate-btn.has-label {
  width: auto;
  padding: 0 11px;
}

.locate-arrow,
.locate-spinner {
  width: 17px;
  height: 17px;
  display: block;
}

.is-sm .locate-arrow,
.is-sm .locate-spinner {
  width: 15px;
  height: 15px;
}

.is-lg .locate-arrow,
.is-lg .locate-spinner {
  width: 21px;
  height: 21px;
}

.locate-label {
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

/* 亮色主题（高德 Web 风格白底卡片按钮） */
.amap-locate-btn.is-light {
  background: #ffffff;
  border: 1px solid #e4e7ed;
  color: #334155;
  box-shadow: 0 2px 10px rgba(15, 23, 42, 0.16);
}

.amap-locate-btn.is-light:hover:not(:disabled) {
  color: #1677ff;
  border-color: #bfdbfe;
  box-shadow: 0 4px 12px rgba(22, 119, 255, 0.22);
}

.amap-locate-btn.is-light.is-located {
  color: #1677ff;
}

/* 暗色主题（GIS 驾驶舱 / 夜间深蓝玻璃按钮） */
.amap-locate-btn.is-dark {
  background: rgba(6, 20, 46, 0.85);
  border: 1px solid rgba(96, 165, 250, 0.3);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  color: #dbeafe;
  box-shadow: 0 6px 18px rgba(2, 8, 22, 0.45);
}

.amap-locate-btn.is-dark:hover:not(:disabled) {
  background: rgba(37, 99, 235, 0.75);
  border-color: rgba(147, 197, 253, 0.75);
  color: #ffffff;
}

.amap-locate-btn.is-dark.is-located {
  color: #38bdf8;
  border-color: rgba(56, 189, 248, 0.65);
}

.locate-spinner {
  animation: amapLocateSpin 0.85s linear infinite;
}

@keyframes amapLocateSpin {
  from {
    transform: rotate(0deg);
  }
  to {
    transform: rotate(360deg);
  }
}
</style>
