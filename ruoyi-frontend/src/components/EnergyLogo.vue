<template>
  <img
    :src="mengkeLogo"
    alt="蒙科新能源 Logo"
    :width="size"
    :height="size"
    :style="{ width: `${size}px`, height: `${size}px` }"
    :class="['energy-logo-img', { 'is-glow': glow }]"
  />
</template>

<script setup>
import mengkeLogo from '@/assets/mengke-logo.png'

defineProps({
  size: {
    type: [Number, String],
    default: 32
  },
  glow: {
    type: Boolean,
    default: false
  }
})
</script>

<style scoped>
.energy-logo-img {
  display: inline-block;
  flex-shrink: 0;
  border-radius: 50%;
  object-fit: contain;
  user-select: none;
}

.energy-logo-img.is-glow {
  border: 1px solid rgba(147, 197, 253, 0.35);
  box-shadow: 0 0 14px rgba(37, 99, 235, 0.45);
}
</style>
