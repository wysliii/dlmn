<template>
  <header class="es-canvas-header">
    <div class="es-canvas-header-main">
      <div v-if="kicker" class="es-canvas-kicker">{{ kicker }}</div>
      <div class="es-canvas-title-row">
        <h1 class="es-canvas-title">{{ title }}</h1>
        <div v-if="$slots.badge" class="es-canvas-badge-slot">
          <slot name="badge" />
        </div>
      </div>
      <p v-if="subtitle" class="es-canvas-subtitle">{{ subtitle }}</p>
      <div v-if="$slots.meta" class="es-canvas-meta">
        <slot name="meta" />
      </div>
    </div>

    <div v-if="$slots.actions" class="es-canvas-actions">
      <slot name="actions" />
    </div>
  </header>
</template>

<script setup>
defineProps({
  title: {
    type: String,
    required: true
  },
  subtitle: {
    type: String,
    default: ''
  },
  kicker: {
    type: String,
    default: ''
  }
})
</script>

<style scoped>
.es-canvas-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 14px 20px;
  margin-bottom: 18px;
}

.es-canvas-header-main {
  min-width: 0;
  flex: 1 1 360px;
}

.es-canvas-kicker {
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--es-primary, #1e40af);
  margin-bottom: 4px;
}

.es-canvas-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.es-canvas-title {
  margin: 0;
  font-size: 21px;
  font-weight: 700;
  color: var(--es-text-primary, #0b1730);
  letter-spacing: -0.025em;
  line-height: 1.3;
  text-shadow: 0 1px 0 rgba(255, 255, 255, 0.8);
}

.es-canvas-badge-slot {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.es-canvas-subtitle {
  margin: 5px 0 0;
  font-size: 13px;
  color: var(--es-text-secondary, #475569);
  line-height: 1.5;
  max-width: 78ch;
}

.es-canvas-meta {
  margin-top: 8px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.es-canvas-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  flex-shrink: 0;
}

@media (max-width: 768px) {
  .es-canvas-header {
    align-items: stretch;
    margin-bottom: 14px;
  }

  .es-canvas-title {
    font-size: 17px;
  }

  .es-canvas-actions {
    width: 100%;
  }
}
</style>
