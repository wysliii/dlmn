<template>
  <el-dialog
    :model-value="visible"
    title="使用说明、核心公式与内置规范参数表（GB 50736-2012）"
    width="860px"
    destroy-on-close
    @update:model-value="$emit('update:visible', $event)"
  >
    <el-tabs v-model="tab">
      <el-tab-pane label="怎么用与公式出处" name="guide">
        <div class="guide-grid">
          <div class="guide-card">
            <h4>操作步骤（跟着点一遍）</h4>
            <ol>
              <li>选城市：从内蒙古 14 城下拉选择自动带出 GB 50736 室外计算温度，或选「自定义城市」手填温度与出处。</li>
              <li>填热区（一行一栋/一类房间）：首次打开自动带入收资表已有面积、层数、层高、年代与室温，缺失的外墙周长、净高、窗墙比直接手填；也可点击顶部「导入 Excel」一键回填。</li>
              <li>选建成年代与供暖末端：改全局年代自动联动下方围护 4 部位构造档与 U 值；净高 &gt; 4 m 自动按末端加高度附加。</li>
              <li>填冷风渗透 n1 / N / t / n2；开关「计入得热」决定是否另外输出白天净负荷。</li>
              <li>可按需开启「节能改造对比工况」量化换窗/保温削峰效果，保存后一键下载 A4 计算书 PDF、6-Sheet 活公式 Excel 或 CSV。</li>
            </ol>
          </div>
          <div class="guide-card">
            <h4>核心计算公式与规范出处</h4>
            <ul>
              <li>围护失热 Q₁ = Σ U·F·ΔT·k·(1 + hr) ÷ 1000 [kW]；外墙毛面积 = 周长 × 结构层高 × 层数；屋面/地面 = 面积 ÷ 层数。</li>
              <li>高度附加 hr（GB 50736-2012 第 5.2.7 条，仅加围护、不加冷风）：净高 ≤ 4 m 为 0；散热器/风盘每米 +2%（上限 15%），地暖每米 +1%（上限 8%）。</li>
              <li>冷风负荷 Q₂ = 0.335 × (n1 + α×N×t/60×n2) × (面积×净高) × ΔT ÷ 1000 [kW]，0.335 = 1.2 × 1.005 ÷ 3.6。</li>
              <li>设计热负荷 Q = Q₁ + Q₂ [kW]；热指标 = Q × 1000 ÷ 面积 [W/㎡]。</li>
              <li>白天净负荷（仅计入得热=是）：Q − (人数×人均显热 + 面积×照明密度 + 窗面积×太阳辐射强度) ÷ 1000 [kW]，各朝向峰值时刻不同，不跨热区合计。</li>
            </ul>
          </div>
        </div>
        <div class="ref-box">
          <h4>表 E · 换气次数与经验参考区间</h4>
          <div v-for="(line, i) in paramsLib?.referenceNotes || []" :key="i" class="ref-line">· {{ line }}</div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="表A · 城市气象参数（GB 50736）" name="cities">
        <el-table :data="paramsLib?.cities || []" border size="small" max-height="400">
          <el-table-column prop="name" label="城市" width="145" fixed="left" />
          <el-table-column prop="stationId" label="台站号" width="78" align="center">
            <template #default="{ row }">{{ row.stationId || '概算' }}</template>
          </el-table-column>
          <el-table-column prop="outdoorTempC" label="供暖室外(℃)" width="96" align="right">
            <template #default="{ row }"><b>{{ Number(row.outdoorTempC).toFixed(1) }}</b></template>
          </el-table-column>
          <el-table-column label="冬通/冬空(℃)" width="108" align="right">
            <template #default="{ row }">
              {{ row.winterVentilationTempC != null ? `${Number(row.winterVentilationTempC).toFixed(1)} / ${Number(row.winterAcTempC).toFixed(1)}` : '-' }}
            </template>
          </el-table-column>
          <el-table-column label="冬风(m/s)" width="82" align="right">
            <template #default="{ row }">{{ row.winterAvgWindSpeed != null ? Number(row.winterAvgWindSpeed).toFixed(1) : '-' }}</template>
          </el-table-column>
          <el-table-column label="≤5℃采暖期" width="140">
            <template #default="{ row }">
              {{ row.daysLe5C != null ? `${row.daysLe5C}天 (均${Number(row.avgTempLe5C).toFixed(1)}℃)` : '-' }}
            </template>
          </el-table-column>
          <el-table-column label="海拔(m)" width="74" align="right">
            <template #default="{ row }">{{ row.elevationM != null ? Math.round(row.elevationM) : '-' }}</template>
          </el-table-column>
          <el-table-column prop="source" label="规范出处" min-width="180" show-overflow-tooltip />
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="表B/C · 围护构造U值与年代档" name="envelope">
        <el-table :data="eraRows" border size="small" style="margin-bottom: 12px">
          <el-table-column prop="label" label="年代/节能档" width="175" />
          <el-table-column prop="wall" label="默认外墙" />
          <el-table-column prop="win" label="默认外窗" />
          <el-table-column prop="roof" label="默认屋面" />
          <el-table-column prop="floor" label="默认地面" />
        </el-table>
        <el-table :data="tierRows" border size="small" max-height="240">
          <el-table-column prop="partLabel" label="部位" width="90" align="center" />
          <el-table-column prop="tier" label="构造档" min-width="200" />
          <el-table-column prop="u" label="U 值 W/(㎡·K)" width="140" align="right">
            <template #default="{ row }">{{ Number(row.u).toFixed(2) }}</template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="表D · 太阳辐射得热强度" name="solar">
        <el-table :data="solarRows" border size="small">
          <el-table-column prop="label" label="主导朝向" width="130" align="center" />
          <el-table-column prop="SUNNY" label="晴天 (W/㎡)" align="right" />
          <el-table-column prop="CLOUDY" label="多云 (W/㎡)" align="right" />
          <el-table-column prop="OVERCAST" label="阴天 (W/㎡)" align="right" />
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </el-dialog>
</template>

<script setup>
import { ref, computed } from 'vue'
import { ORIENTATION_OPTIONS, PART_LABELS } from '@/utils/heatLoadUtils'

const props = defineProps({
  visible: { type: Boolean, default: false },
  paramsLib: { type: Object, default: () => ({}) }
})

defineEmits(['update:visible'])

const tab = ref('guide')

const eraRows = computed(() => Object.values(props.paramsLib?.eraDefaults || {}))

const tierRows = computed(() => {
  const out = []
  const map = props.paramsLib?.envelopeTiers || {}
  for (const part of ['wall', 'win', 'roof', 'floor']) {
    for (const item of map[part] || []) {
      out.push({ partLabel: PART_LABELS[part], ...item })
    }
  }
  return out
})

const solarRows = computed(() => {
  const map = props.paramsLib?.solarGainWm2 || {}
  return ORIENTATION_OPTIONS.map((o) => ({
    label: o.label,
    ...(map[o.code] || {})
  }))
})
</script>

<style scoped>
.guide-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 300px), 1fr));
  gap: 14px;
  margin-bottom: 12px;
}
.guide-card {
  background: #f8fafc;
  border: 1px solid rgba(148, 163, 184, 0.25);
  border-radius: 8px;
  padding: 12px 14px;
  font-size: 12.5px;
  color: #334155;
  line-height: 1.7;
}
.guide-card h4,
.ref-box h4 {
  margin: 0 0 6px;
  font-size: 13.5px;
  color: #0b1730;
}
.guide-card ol,
.guide-card ul {
  margin: 0;
  padding-left: 18px;
}
.ref-box {
  background: rgba(29, 78, 216, 0.05);
  border: 1px solid rgba(29, 78, 216, 0.2);
  border-radius: 8px;
  padding: 10px 14px;
  font-size: 12.5px;
  color: #334155;
}
.ref-line {
  line-height: 1.65;
}
</style>
