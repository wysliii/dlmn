<template>
  <section
    class="es-metric-strip"
    :style="{ '--metric-cols': columns }"
  >
    <article
      v-for="item in items"
      :key="item.key"
      class="es-metric-cell"
      :class="`is-${item.tone || 'default'}`"
    >
      <div class="es-metric-top">
        <span class="es-metric-label">
          <span class="es-metric-dot" aria-hidden="true"></span>
          <span>{{ item.label }}</span>
        </span>
        <slot :name="`label-${item.key}`" :item="item">
          <span v-if="item.badge" class="es-metric-badge">{{ item.badge }}</span>
        </slot>
      </div>

      <div class="es-metric-value">
        <span class="es-metric-num">{{ item.value }}</span>
        <span v-if="item.unit" class="es-metric-unit">{{ item.unit }}</span>
      </div>

      <div v-if="item.sub || $slots[`sub-${item.key}`]" class="es-metric-sub">
        <slot :name="`sub-${item.key}`" :item="item">
          <span>{{ item.sub }}</span>
        </slot>
      </div>
    </article>
  </section>
</template>

<script setup>
defineProps({
  items: {
    type: Array,
    default: () => []
  },
  columns: {
    type: Number,
    default: 4
  }
})
</script>

<style scoped>
.es-metric-strip {
  display: grid;
  grid-template-columns: repeat(var(--metric-cols, 4), minmax(0, 1fr));
  gap: 14px;
  background: transparent;
  margin-bottom: 16px;
}

.es-metric-cell {
  position: relative;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  min-width: 0;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.9);
  border: 1px solid rgba(255, 255, 255, 0.84);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.94), 0 10px 26px -10px rgba(15, 23, 42, 0.09);
  overflow: hidden;
  transition: transform 0.2s cubic-bezier(0.22, 1, 0.36, 1), box-shadow 0.2s ease, background-color 0.2s ease;
}

@supports (backdrop-filter: blur(1px)) or (-webkit-backdrop-filter: blur(1px)) {
  .es-metric-cell {
    background: var(--es-glass-bg, rgba(255, 255, 255, 0.66));
    backdrop-filter: blur(20px) saturate(165%);
    -webkit-backdrop-filter: blur(20px) saturate(165%);
  }
}

.es-metric-cell::after {
  content: '';
  position: absolute;
  top: -26px;
  right: -26px;
  width: 88px;
  height: 88px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(56, 189, 248, 0.14) 0%, rgba(56, 189, 248, 0) 70%);
  pointer-events: none;
}

.es-metric-cell:hover {
  transform: translateY(-2px);
  background: rgba(255, 255, 255, 0.8);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.98), 0 16px 32px -10px rgba(29, 78, 216, 0.16);
}

.es-metric-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
}

.es-metric-label {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
  font-weight: 500;
  color: var(--es-text-secondary, #64748b);
  min-width: 0;
}

.es-metric-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--es-text-muted, #94a3b8);
  flex-shrink: 0;
}

.es-metric-cell.is-primary .es-metric-dot {
  background: #1d4ed8;
}

.es-metric-cell.is-success .es-metric-dot {
  background: #0d9488;
}

.es-metric-cell.is-warning .es-metric-dot {
  background: #d97706;
}

.es-metric-cell.is-danger .es-metric-dot {
  background: #e11d48;
}

.es-metric-badge {
  font-size: 11px;
  font-weight: 500;
  color: var(--es-text-secondary, #64748b);
  background: #f1f5f9;
  padding: 1px 6px;
  border-radius: 999px;
  flex-shrink: 0;
}

.es-metric-value {
  display: flex;
  align-items: baseline;
  gap: 5px;
  flex-wrap: wrap;
  font-family: var(--es-font-mono, monospace);
  font-variant-numeric: tabular-nums;
  line-height: 1.25;
}

.es-metric-num {
  font-size: 22px;
  font-weight: 700;
  color: var(--es-text-primary, #0f172a);
  letter-spacing: -0.02em;
}

.es-metric-cell.is-primary .es-metric-num {
  color: #1e40af;
}

.es-metric-cell.is-success .es-metric-num {
  color: #0f766e;
}

.es-metric-cell.is-warning .es-metric-num {
  color: #b45309;
}

.es-metric-cell.is-danger .es-metric-num {
  color: #be123c;
}

.es-metric-unit {
  font-family: var(--es-font-sans, sans-serif);
  font-size: 12px;
  font-weight: 500;
  color: var(--es-text-secondary, #64748b);
}

.es-metric-sub {
  margin-top: 7px;
  font-size: 12px;
  color: var(--es-text-secondary, #64748b);
  line-height: 1.45;
  overflow-wrap: anywhere;
}

@media (max-width: 1280px) {
  .es-metric-strip {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .es-metric-cell {
    border-bottom: 1px solid var(--es-border-subtle, #eef2f6);
  }
}

@media (max-width: 768px) {
  .es-metric-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .es-metric-cell {
    padding: 12px 13px;
  }

  .es-metric-num {
    font-size: 18px;
  }
}

@media (max-width: 480px) {
  .es-metric-strip {
    grid-template-columns: minmax(0, 1fr);
  }

  .es-metric-cell {
    border-right: none;
  }
}
</style>
