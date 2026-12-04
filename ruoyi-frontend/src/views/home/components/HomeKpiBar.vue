<template>
  <div v-if="resolvedCards.length > 0" class="home-kpi-bar">
    <div v-for="cardId in resolvedCards" :key="cardId" class="kpi-glass-card">
      <template v-if="cardId === 'PROJECT_TOTAL'">
        <div class="kpi-title">项目总数</div>
        <div class="kpi-value-row tabular-nums">
          <span class="kpi-num">{{ overview.totalCount }}</span>
          <span class="kpi-sub is-green">
            已定位 {{ overview.locatedCount }} · {{ overview.provinceCount }} 省域
          </span>
          <button
            v-if="overview.unlocatedCount > 0"
            type="button"
            class="kpi-sub-btn"
            title="点击筛选未设坐标项目进行快速补录"
            @click="$emit('filter-unlocated')"
          >
            未定位 {{ overview.unlocatedCount }}
          </button>
        </div>
      </template>

      <template v-else-if="cardId === 'PV_CAP'">
        <div class="kpi-title">光伏总装机</div>
        <div class="kpi-value-row tabular-nums">
          <span class="kpi-num is-sky">{{ formatCapacityKw(overview.totalPvCapKw) }}</span>
          <span class="kpi-sub">
            光储 {{ overview.pvStorageCount }} · 屋顶 {{ overview.rooftopPvCount }}
          </span>
        </div>
      </template>

      <template v-else-if="cardId === 'ESS_AND_GEN'">
        <div class="kpi-title">{{ thirdCardTitle }}</div>
        <div class="kpi-value-row tabular-nums">
          <span class="kpi-num is-emerald">{{ thirdCardValue }}</span>
          <span class="kpi-sub">{{ thirdCardSub }}</span>
        </div>
      </template>

      <template v-else-if="cardId === 'ANNUAL_LOAD'">
        <div class="kpi-title">年总用电负荷</div>
        <div class="kpi-value-row tabular-nums">
          <span class="kpi-num is-sky">{{ formatEnergyKwh(overview.totalAnnualLoadKwh || 0) }}</span>
          <span class="kpi-sub">
            {{ overview.totalAnnualLoadKwh > 0 ? '项目负荷汇总' : '待导入负荷数据' }}
          </span>
        </div>
      </template>

      <template v-else-if="cardId === 'ANNUAL_SAVINGS'">
        <div class="kpi-title">年总节费收益</div>
        <div class="kpi-value-row tabular-nums">
          <span class="kpi-num is-amber">{{ formatCurrencyYuan(overview.totalAnnualSavingsYuan || 0) }}</span>
          <span class="kpi-sub">
            {{ overview.totalAnnualSavingsYuan > 0 ? '光储协同收益' : '待测算经济收益' }}
          </span>
        </div>
      </template>

      <template v-else-if="cardId === 'SURVEY_AND_HEALTH'">
        <div class="kpi-title">收资与质量健康</div>
        <div class="kpi-value-row tabular-nums">
          <span class="kpi-num is-amber">{{ overview.avgSurveyPct }}%</span>
          <span v-if="overview.staleCount > 0" class="kpi-sub is-danger">
            {{ overview.staleCount }} 待重算
          </span>
          <span v-if="overview.pendingQualityIssues > 0" class="kpi-sub is-danger">
            {{ overview.pendingQualityIssues }} 质量异常
          </span>
          <span
            v-if="overview.staleCount === 0 && overview.pendingQualityIssues === 0"
            class="kpi-sub is-green"
          >
            全部正常
          </span>
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { formatCapacityKw, formatCurrencyYuan, formatEnergyKwh } from '../homeDataUtils'

const DEFAULT_KPI_CARDS = ['PROJECT_TOTAL', 'PV_CAP', 'ESS_AND_GEN', 'SURVEY_AND_HEALTH']

const props = defineProps({
  overview: {
    type: Object,
    required: true
  },
  cards: {
    type: Array,
    default: () => ['PROJECT_TOTAL', 'PV_CAP', 'ESS_AND_GEN', 'SURVEY_AND_HEALTH']
  }
})

defineEmits(['filter-unlocated'])

const resolvedCards = computed(() => {
  if (!Array.isArray(props.cards)) return DEFAULT_KPI_CARDS
  return props.cards
})

const thirdCardTitle = computed(() =>
  props.overview.totalEssCapKwh > 0 || props.overview.totalAnnualPvGenKwh <= 0
    ? '储能配置与年发电'
    : '年光伏发电量'
)

const thirdCardValue = computed(() => {
  if (props.overview.totalEssCapKwh > 0 || props.overview.totalAnnualPvGenKwh <= 0) {
    return formatEnergyKwh(props.overview.totalEssCapKwh)
  }
  return formatEnergyKwh(props.overview.totalAnnualPvGenKwh)
})

const thirdCardSub = computed(() => {
  const pvGen = Number(props.overview.totalAnnualPvGenKwh) || 0
  const savings = Number(props.overview.totalAnnualSavingsYuan) || 0
  if (props.overview.totalEssCapKwh > 0) {
    return pvGen > 0
      ? `年发 ${formatEnergyKwh(pvGen)}`
      : (savings > 0 ? `年节费 ${formatCurrencyYuan(savings)}` : '光储协同待测算')
  }
  if (pvGen > 0) {
    return savings > 0 ? `年节费 ${formatCurrencyYuan(savings)}` : '光储协同待测算'
  }
  return '待配置光储测算'
})
</script>

<style scoped>
.home-kpi-bar {
  position: absolute;
  top: var(--gis-top-offset, 12px);
  left: 12px;
  z-index: 12;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  pointer-events: none;
  max-width: calc(100% - 300px);
}

.kpi-glass-card {
  pointer-events: auto;
  min-width: 142px;
  padding: 9px 13px;
  border-radius: 12px;
  background: rgba(6, 20, 46, 0.8);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  border: 1px solid rgba(96, 165, 250, 0.25);
  box-shadow: 0 8px 24px rgba(2, 8, 22, 0.42);
}

.kpi-title {
  font-size: 12px;
  color: rgba(191, 219, 254, 0.82);
  line-height: 1.2;
}

.kpi-value-row {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 4px;
}

.kpi-num {
  font-size: 19px;
  font-weight: 700;
  color: #ffffff;
  line-height: 1.1;
}

.kpi-num.is-sky {
  color: #7dd3fc;
}

.kpi-num.is-emerald {
  color: #6ee7b7;
}

.kpi-num.is-amber {
  color: #fcd34d;
}

.kpi-sub {
  font-size: 12px;
  color: rgba(191, 219, 254, 0.72);
}

.kpi-sub.is-green {
  color: #34d399;
}

.kpi-sub.is-danger {
  color: #f87171;
  font-weight: 600;
}

.kpi-sub-btn {
  border: 1px solid rgba(251, 191, 36, 0.48);
  background: rgba(245, 158, 11, 0.18);
  color: #fde68a;
  border-radius: 999px;
  padding: 1px 7px;
  font-size: 12px;
  line-height: 1.2;
  cursor: pointer;
}

.kpi-sub-btn:hover {
  background: rgba(245, 158, 11, 0.34);
  color: #ffffff;
}

@media (max-width: 768px) {
  .home-kpi-bar {
    left: 10px;
    right: 10px;
    max-width: none;
    display: flex;
    flex-wrap: nowrap;
    overflow-x: auto;
    gap: 8px;
    scroll-snap-type: x mandatory;
    scrollbar-width: none;
    pointer-events: auto;
    -webkit-overflow-scrolling: touch;
  }
  .home-kpi-bar::-webkit-scrollbar {
    display: none;
  }
  .kpi-glass-card {
    flex: 0 0 auto;
    min-width: 138px;
    max-width: 210px;
    padding: 6px 10px;
    border-radius: 10px;
    scroll-snap-align: start;
  }
  .kpi-title {
    font-size: 11px;
  }
  .kpi-value-row {
    gap: 6px;
    margin-top: 2px;
    flex-wrap: nowrap;
  }
  .kpi-num {
    font-size: 15px;
    white-space: nowrap;
  }
  .kpi-sub {
    font-size: 11px;
    white-space: nowrap;
  }
}
</style>
