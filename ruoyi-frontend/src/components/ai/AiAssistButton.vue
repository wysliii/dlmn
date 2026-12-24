<template>
  <el-tooltip
    v-if="shouldRender"
    :content="tooltipText"
    :disabled="!tooltipText"
    placement="top"
  >
    <el-button
      :type="type"
      :size="size"
      :plain="plain"
      :loading="loading"
      :disabled="disabled || !isReady"
      @click="$emit('click')"
    >
      <el-icon style="margin-right: 4px"><MagicStick /></el-icon>
      <slot>{{ label }}</slot>
    </el-button>
  </el-tooltip>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import { MagicStick } from '@element-plus/icons-vue'
import { useAiStore } from '@/store/aiStore'

/**
 * 业务页面通用 AI 辅助按钮积木：
 * 自动同步 aiStore，在全局或目标场景未启用时静默隐藏，不干扰手工主流程。
 */
const props = defineProps({
  sceneCode: { type: String, default: '' },
  label: { type: String, default: 'AI 辅助' },
  type: { type: String, default: 'primary' },
  size: { type: String, default: 'small' },
  plain: { type: Boolean, default: true },
  loading: { type: Boolean, default: false },
  disabled: { type: Boolean, default: false },
  hideWhenDisabled: { type: Boolean, default: true }
})

defineEmits(['click'])

const aiStore = useAiStore()

onMounted(() => {
  aiStore.ensureLoaded()
})

const isEnabled = computed(() => aiStore.isSceneEnabled(props.sceneCode))
const isReady = computed(() => aiStore.isSceneReady(props.sceneCode))
const shouldRender = computed(() => (props.hideWhenDisabled ? isEnabled.value : true))

const tooltipText = computed(() => {
  if (!aiStore.enabled) return 'AI 服务未启用，请联系管理员在「AI 智能中心」开启'
  if (props.sceneCode && !isEnabled.value) return '当前业务 AI 场景未启用'
  if (props.sceneCode && !isReady.value) return '当前场景尚未绑定有效可用模型'
  return ''
})
</script>
