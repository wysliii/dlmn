<template>
  <el-drawer
    :model-value="modelValue"
    title="SCADA 实时阈值告警与确认中心 (Alarm Console)"
    direction="rtl"
    :size="isPhone ? '92vw' : '480px'"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <div class="alarm-drawer-body">
      <!-- 顶部统计与快捷操作 -->
      <div class="alarm-summary-bar">
        <div class="alarm-stat-pill danger">
          <span class="pill-num">{{ unackedCount }}</span>
          <span class="pill-lbl">未确认</span>
        </div>
        <div class="alarm-stat-pill warn">
          <span class="pill-num">{{ criticalCount }}</span>
          <span class="pill-lbl">高危 / HH</span>
        </div>
        <div class="alarm-stat-pill info">
          <span class="pill-num">{{ alarms.length }}</span>
          <span class="pill-lbl">活动总计</span>
        </div>
      </div>

      <div class="alarm-toolbar">
        <el-input
          v-model="keyword"
          size="small"
          clearable
          placeholder="筛选设备名称 / 位号 / 越限指标..."
          style="flex: 1"
        />
        <el-select v-model="filterMode" size="small" style="width: 112px">
          <el-option label="全部告警" value="all" />
          <el-option label="仅未确认" value="unacked" />
          <el-option label="高危 HH" value="critical" />
        </el-select>
      </div>

      <div class="alarm-actions-row">
        <el-button size="small" type="success" :disabled="unackedCount === 0" @click="$emit('ack-all')">
          全部确认 (ACK All)
        </el-button>
        <el-button size="small" plain :disabled="ackedCount === 0" @click="$emit('clear-acked')">
          清除已恢复/已确认
        </el-button>
        <el-button v-if="canEdit" size="small" type="warning" plain @click="$emit('trigger-test-alarm')">
          模拟越限测试
        </el-button>
      </div>

      <!-- 告警列表 -->
      <div v-if="filteredAlarms.length === 0" class="alarm-empty">
        <div class="empty-badge">OK</div>
        <div class="empty-title">当前无活动越限告警</div>
        <div class="empty-sub">系统自动监测所有设备功率、温度、SOC 与阈值上下限</div>
      </div>

      <div v-else class="alarm-list">
        <div
          v-for="item in filteredAlarms"
          :key="item.id"
          class="alarm-card"
          :class="[item.level === 'CRITICAL' ? 'is-critical' : 'is-warning', { 'is-acked': item.acknowledged }]"
        >
          <div class="alarm-card-top">
            <span class="alarm-badge" :class="item.level === 'CRITICAL' ? 'critical' : 'warning'">
              {{ item.rule || (item.level === 'CRITICAL' ? 'HH 越限' : 'H/L 越限') }}
            </span>
            <strong class="alarm-node-name">{{ item.nodeName }}</strong>
            <span v-if="item.code" class="alarm-code">{{ item.code }}</span>
            <span class="alarm-time">{{ item.time }}</span>
          </div>

          <div class="alarm-card-detail">
            <span>
              指标 <strong>{{ item.metricLabel }}</strong> 当前值：
              <strong class="val-highlight">{{ item.valueText }}</strong>
            </span>
            <span class="threshold-txt">阈值: {{ item.thresholdText }}</span>
          </div>

          <div class="alarm-card-footer">
            <span class="ack-status" :class="{ done: item.acknowledged }">
              {{ item.acknowledged ? '已人工确认 (ACK)' : '待确认 · 画布闪烁提示中' }}
            </span>
            <div class="footer-btns">
              <el-button size="small" text type="primary" @click="$emit('locate-node', item.nodeId)">
                定位图元
              </el-button>
              <el-button
                v-if="!item.acknowledged"
                size="small"
                type="danger"
                plain
                @click="$emit('ack-alarm', item.id)"
              >
                确认 ACK
              </el-button>
            </div>
          </div>
        </div>
      </div>
    </div>
  </el-drawer>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useViewport } from '@/composables/useViewport'

const { isPhone } = useViewport()

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  alarms: { type: Array, default: () => [] },
  unackedCount: { type: Number, default: 0 },
  canEdit: { type: Boolean, default: false }
})

defineEmits(['update:modelValue', 'locate-node', 'ack-alarm', 'ack-all', 'clear-acked', 'trigger-test-alarm'])

const keyword = ref('')
const filterMode = ref('all')

const criticalCount = computed(() => props.alarms.filter((a) => a.level === 'CRITICAL').length)
const ackedCount = computed(() => props.alarms.filter((a) => a.acknowledged).length)

const filteredAlarms = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return props.alarms.filter((a) => {
    if (filterMode.value === 'unacked' && a.acknowledged) return false
    if (filterMode.value === 'critical' && a.level !== 'CRITICAL') return false
    if (!kw) return true
    return (
      String(a.nodeName || '').toLowerCase().includes(kw) ||
      String(a.code || '').toLowerCase().includes(kw) ||
      String(a.metricLabel || '').toLowerCase().includes(kw)
    )
  })
})
</script>

<style scoped>
.alarm-drawer-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
  height: 100%;
}

.alarm-summary-bar {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.alarm-stat-pill {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 8px 6px;
  border-radius: 8px;
  border: 1px solid #e2e8f0;
  background: #f8fafc;
}

.alarm-stat-pill.danger {
  background: #fef2f2;
  border-color: #fecaca;
  color: #dc2626;
}

.alarm-stat-pill.warn {
  background: #fffbeb;
  border-color: #fde68a;
  color: #d97706;
}

.alarm-stat-pill.info {
  background: #f0f9ff;
  border-color: #bae6fd;
  color: #0284c7;
}

.pill-num {
  font-size: 18px;
  font-weight: 700;
  line-height: 1.2;
}

.pill-lbl {
  font-size: 11px;
  opacity: 0.85;
}

.alarm-toolbar {
  display: flex;
  gap: 8px;
}

.alarm-actions-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.alarm-empty {
  margin-top: 32px;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  color: #64748b;
  gap: 6px;
}

.empty-badge {
  width: 48px;
  height: 48px;
  border-radius: 50%;
  background: #dcfce7;
  color: #16a34a;
  font-weight: 800;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
}

.empty-title {
  font-size: 14px;
  font-weight: 600;
  color: #1e293b;
}

.empty-sub {
  font-size: 12px;
}

.alarm-list {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-right: 2px;
}

.alarm-card {
  border-radius: 8px;
  padding: 10px 12px;
  border: 1px solid #fecaca;
  background: #fff5f5;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.alarm-card.is-warning {
  border-color: #fde68a;
  background: #fffbeb;
}

.alarm-card.is-acked {
  border-color: #cbd5e1;
  background: #f8fafc;
  opacity: 0.84;
}

.alarm-card-top {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
}

.alarm-badge {
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 11px;
  font-weight: 700;
  color: #fff;
}

.alarm-badge.critical {
  background: #dc2626;
}

.alarm-badge.warning {
  background: #d97706;
}

.alarm-node-name {
  color: #0f172a;
  font-size: 13px;
}

.alarm-code {
  font-size: 11px;
  color: #64748b;
  font-family: monospace;
}

.alarm-time {
  margin-left: auto;
  font-size: 11px;
  color: #64748b;
}

.alarm-card-detail {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: #334155;
}

.val-highlight {
  color: #dc2626;
}

.threshold-txt {
  color: #64748b;
  font-size: 11px;
}

.alarm-card-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-top: 1px dashed rgba(148, 163, 184, 0.35);
  padding-top: 5px;
}

.ack-status {
  font-size: 11px;
  color: #b91c1c;
}

.ack-status.done {
  color: #16a34a;
}

.footer-btns {
  display: flex;
  gap: 4px;
}
</style>
