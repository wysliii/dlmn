<template>
  <div class="retrofit-workspace">
    <!-- 顶部横幅 -->
    <el-card shadow="never" class="box-card">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><component :is="metaConfig.icon" /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              【{{ projectStore.currentProject?.projectName || '当前项目' }}】{{ metaConfig.title }}
              <el-tag size="small" type="primary" effect="plain">{{ metaConfig.badge }}</el-tag>
              <el-tag v-if="projectLocationBadge" size="small" type="success" effect="plain" style="margin-left: 6px">
                <el-icon style="margin-right: 3px; vertical-align: -1px"><Location /></el-icon>{{ projectLocationBadge }}
              </el-tag>
            </h3>
            <p class="es-banner-desc">{{ metaConfig.desc }}</p>
          </div>
        </div>
        <div class="toolbar-actions" style="display: flex; gap: 8px; flex-wrap: wrap">
          <el-button
            v-if="authStore.canNavigate('/project/survey', 'loadsim:survey:view')"
            type="primary"
            plain
            @click="$router.push('/project/survey')"
          >
            <el-icon><DocumentChecked /></el-icon> 补录/查看调研收资表
          </el-button>
          <el-button
            v-if="retrofitType === 'HEATPUMP' && authStore.canNavigate('/heatpump/strategy-calc', 'loadsim:heatpump:view')"
            type="warning"
            @click="$router.push('/heatpump/strategy-calc')"
          >
            <el-icon><SetUp /></el-icon> 进入热泵12时段策略与电费测算
          </el-button>
          <el-button
            v-if="authStore.canNavigate('/loadsim/pv-storage', 'loadsim:pvstorage:view')"
            type="success"
            plain
            @click="$router.push('/loadsim/pv-storage')"
          >
            <el-icon><Odometer /></el-icon> 前往源网荷储联合测算
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 联动的项目收资基线数据 -->
    <el-card v-loading="loading" shadow="never" class="box-card">
      <template #header>
        <div class="card-header">
          <span class="es-sec-title"><el-icon><Document /></el-icon>已从【项目收资情况表】自动同步的专业摸底基线</span>
          <el-tag v-if="surveyDetail.exists" type="success" size="small">
            收资模板：{{ surveyDetail.templateShortLabel }} · 完备率 {{ surveyDetail.completeness?.pct ?? 0 }}%
          </el-tag>
          <el-tag v-else type="warning" size="small">当前项目尚未保存收资表（以下显示默认结构）</el-tag>
        </div>
      </template>

      <!-- 1. 热泵选型与改造计算前置工作台 -->
      <template v-if="retrofitType === 'HEATPUMP'">
        <el-row :gutter="14" style="margin-bottom: 14px">
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">供暖面积 / 超高折算</div><div class="k-val">{{ fmtNum(surveyData.heating?.heatingAreaM2) }} / {{ fmtNum(surveyData.heating?.adjustedHeatingAreaM2) }} ㎡</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">现有供暖方式与单价</div><div class="k-val">{{ surveyData.heating?.heatingMode || '未填' }} ({{ fmtNum(surveyData.heating?.unitPrice) }} 元/㎡)</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">拟选主机匹数初判</div><div class="k-val text-emerald">{{ surveyDetail.metrics?.recommendedHpUnit || '待定' }}</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">站址可用面积 / 主管总长</div><div class="k-val">{{ fmtNum(surveyData.heating?.heatPumpSite?.availableAreaM2) }} ㎡ / {{ fmtNum(surveyDetail.metrics?.totalPipeLengthM) }} m</div></div>
          </el-col>
        </el-row>

        <el-table :data="surveyData.heating?.buildings || []" border stripe size="small">
          <el-table-column prop="name" label="楼栋名称" min-width="110" />
          <el-table-column prop="funcType" label="功能" width="100" />
          <el-table-column prop="areaM2" label="建筑面积(㎡)" width="110" align="right" />
          <el-table-column prop="buildYear" label="建成年份" width="90" align="center" />
          <el-table-column prop="energyStandardPct" label="节能标准(%)" width="100" align="center" />
          <el-table-column prop="radiatorReplaced" label="暖气片更换" width="100" align="center" />
          <el-table-column prop="targetTempC" label="验收温度(℃)" width="100" align="center" />
          <el-table-column prop="pipeLengthM" label="主管长度(m)" width="100" align="right" />
        </el-table>
      </template>

      <!-- 2. 节水改造计算前置工作台 -->
      <template v-else-if="retrofitType === 'WATER'">
        <el-row :gutter="14" style="margin-bottom: 14px">
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">供水单位 / 单价</div><div class="k-val">{{ surveyData.water?.supplier || '未填' }} · {{ fmtNum(surveyData.water?.unitPrice) }} 元/t</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">最近完整年度水费</div><div class="k-val text-blue">{{ fmtNum(surveyDetail.metrics?.latestWaterFeeWan) }} 万元</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">绿化用水与计量</div><div class="k-val">{{ surveyData.water?.greeningUseDomestic || '-' }} / 独立计量:{{ surveyData.water?.greeningSeparateMeter || '-' }}</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">中水利用情况</div><div class="k-val">{{ surveyData.water?.reclaimedWaterDesc || '暂无中水回用记录' }}</div></div>
          </el-col>
        </el-row>

        <el-table :data="surveyData.water?.faucets || []" border stripe size="small">
          <el-table-column prop="area" label="用水区域" min-width="140" />
          <el-table-column prop="type" label="水龙头形式" width="160" />
          <el-table-column prop="count" label="数量(个)" width="100" align="right" />
          <el-table-column prop="remark" label="现场备注" min-width="180" />
        </el-table>
      </template>

      <!-- 3. 照明改造计算前置工作台 -->
      <template v-else-if="retrofitType === 'LIGHTING'">
        <el-row :gutter="14" style="margin-bottom: 14px">
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">老旧灯具清查总数</div><div class="k-val text-amber">{{ surveyDetail.metrics?.oldLampCount ?? 0 }} 盏</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">老旧照明总装机功率</div><div class="k-val text-blue">{{ fmtNum(surveyDetail.metrics?.oldLampPowerKw) }} kW</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">每日开灯时长</div><div class="k-val">{{ fmtNum(surveyData.lighting?.dailyHours) }} h/天</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">地下停车场照明</div><div class="k-val">{{ surveyData.lighting?.hasUndergroundParking ? `${surveyData.lighting?.parkingSensorControl || '有停车场'}` : '无地下停车场' }}</div></div>
          </el-col>
        </el-row>

        <el-table :data="surveyData.lighting?.oldLamps || []" border stripe size="small">
          <el-table-column prop="area" label="区域" min-width="130" />
          <el-table-column prop="lampType" label="老旧灯具形式" width="150" />
          <el-table-column prop="powerKw" label="单灯功率(kW)" width="120" align="right" />
          <el-table-column prop="count" label="数量(盏)" width="100" align="right" />
          <el-table-column prop="remark" label="备注" min-width="160" />
        </el-table>
      </template>

      <!-- 4. 其他改造计算前置工作台 -->
      <template v-else>
        <el-row :gutter="14" style="margin-bottom: 14px">
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">分体空调清查</div><div class="k-val">{{ surveyDetail.metrics?.splitAcCount ?? 0 }} 台 ({{ fmtNum(surveyDetail.metrics?.splitAcPowerKw) }} kW)</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">中央空调冷热源</div><div class="k-val">{{ fmtNum(surveyDetail.metrics?.chillerCoolingKw) }} kW冷量 / {{ fmtNum(surveyDetail.metrics?.chillerPowerKw) }} kW电</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">外墙保温与门窗</div><div class="k-val">{{ surveyData.heating?.wallInsulationHas || '待填' }}外保温 · 密封{{ surveyData.heating?.windowDoorSeal || '待填' }}</div></div>
          </el-col>
          <el-col :xs="12" :md="6">
            <div class="kpi-tile"><div class="k-lbl">生活热水年供应量</div><div class="k-val">{{ surveyData.hotWater?.enabled ? `${fmtNum(surveyData.hotWater?.annualTons)} t/年` : '未启用' }}</div></div>
          </el-col>
        </el-row>
      </template>

      <el-alert
        type="info"
        show-icon
        :closable="false"
        style="margin-top: 14px"
        :title="metaConfig.roadmapNote"
      />
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { surveyApi } from '@/api/loadsim'
import { formatProjectLocationSummary, hasValidProjectCoords } from '@/utils/projectLocationUtils'

const route = useRoute()
const projectStore = useProjectStore()
const authStore = useAuthStore()

const projectLocationBadge = computed(() => {
  const cur = projectStore.currentProject
  if (!cur) return ''
  const label = formatProjectLocationSummary(cur)
  if (hasValidProjectCoords(cur)) {
    return `${label ? label + ' ' : ''}(${Number(cur.longitude).toFixed(4)}°E, ${Number(cur.latitude).toFixed(4)}°N)`
  }
  return label
})

const retrofitType = computed(() => route.meta?.retrofitType || 'OTHER')
const effectiveProjectId = computed(() => projectStore.currentProjectId || projectStore.leafProjects?.[0]?.projectId || 1)

const loading = ref(false)
const surveyDetail = ref({ exists: false, surveyData: {}, completeness: {}, metrics: {} })
const surveyData = computed(() => surveyDetail.value?.surveyData || {})

const META_MAP = {
  HEATPUMP: {
    title: '热泵选型与改造计算',
    badge: '热泵改造 · 前置收资联动',
    icon: 'Cpu',
    desc: '自动承接【项目收资情况表】中的分栋供暖面积、超高折算、围护节能标准、30/60匹初判及站址管网数据，联动【热泵策略与电费测算】。',
    roadmapNote: '当前工作台已完成与收资表的全量联动；第二阶段将在此集成热负荷按分栋指标估算、主机台数选型与原锅炉/市政供暖经济性对比计算引擎。'
  },
  WATER: {
    title: '节水改造计算',
    badge: '节水改造 · 前置收资联动',
    icon: 'Pouring',
    desc: '自动同步当前项目的供水单价、近三年水费账单、绿化用水计量、水龙头台账与中水利用现状。',
    roadmapNote: '当前工作台已自动拉取收资表用水基线；第二阶段将在此上线节水器具替换、管网漏损/DMA 分区计量及中水回用节水量与静态回收期计算。'
  },
  LIGHTING: {
    title: '照明改造计算',
    badge: '照明改造 · 前置收资联动',
    icon: 'Opportunity',
    desc: '自动汇总老旧灯具清查功率（kW）、每日亮灯时长及地下停车场感应调光现状。',
    roadmapNote: '当前工作台已自动汇聚照明清查基线；第二阶段将在此上线 LED 替换 + 智能调光节电测算，并支持生成负荷削减曲线联动源网荷储仿真。'
  },
  OTHER: {
    title: '其他改造计算',
    badge: '空调 / 热水 / 围护 / 分项计量',
    icon: 'MagicStick',
    desc: '自动同步分体空调、中央空调水泵冷却塔群控、生活热水系统、外墙门窗保温及运维现状。',
    roadmapNote: '当前工作台已自动聚合空调、热水与围护结构收资台账；第二阶段将在此上线空调水泵变频、群控、围护保温及自定义改造台账计算。'
  }
}

const metaConfig = computed(() => META_MAP[retrofitType.value] || META_MAP.OTHER)

let surveyLoadSeq = 0

const loadSurvey = async () => {
  const reqPid = effectiveProjectId.value
  if (!reqPid) {
    surveyDetail.value = null
    return
  }
  const seq = ++surveyLoadSeq
  loading.value = true
  surveyDetail.value = null
  try {
    const res = await surveyApi.getDetail(reqPid, { silentError: true })
    if (seq !== surveyLoadSeq || Number(reqPid) !== Number(effectiveProjectId.value)) {
      return
    }
    surveyDetail.value = res?.data || null
  } catch (_) {
    if (seq === surveyLoadSeq) {
      surveyDetail.value = null
    }
  } finally {
    if (seq === surveyLoadSeq) {
      loading.value = false
    }
  }
}

const fmtNum = (v) => {
  if (v === null || v === undefined || v === '') return '-'
  const n = Number(v)
  return Number.isFinite(n) ? n.toLocaleString('zh-CN', { maximumFractionDigits: 2 }) : '-'
}

watch(effectiveProjectId, () => {
  loadSurvey()
})

onMounted(() => {
  loadSurvey()
})
</script>

<style scoped>
.kpi-tile {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 12px 14px;
}
.k-lbl {
  font-size: 12px;
  color: #64748b;
}
.k-val {
  font-family: var(--es-font-mono, monospace);
  font-variant-numeric: tabular-nums;
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
  margin-top: 4px;
}
.text-blue { color: var(--es-primary, #1e40af); }
.text-amber { color: #d97706; }
.text-emerald { color: #059669; }
@media (max-width: 640px) {
  .kpi-tile {
    padding: 10px;
  }
  .k-val {
    font-size: 14px;
    word-break: break-word;
  }
}
</style>
