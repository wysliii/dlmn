<template>
  <div class="weather-param-page" v-loading="loading">
    <!-- 顶部横幅 -->
    <el-card shadow="never" class="wp-card">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><PartlyCloudy /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              GB 50736-2012 室外空气计算气象参数库
              <el-tag size="small" type="primary" effect="plain">内蒙古自治区全盟市</el-tag>
              <el-tag size="small" type="success" effect="light" style="margin-left: 6px">
                已启用 {{ enabledCount }} / {{ rows.length }} 城
              </el-tag>
            </h3>
            <p class="es-banner-desc">
              依据国家标准《民用建筑供暖通风与空气调节设计规范》GB 50736-2012 附录 A 维护各盟市与旗县台站气象参数；修改或新增城市后，供暖设计热负荷计算器选择城市将自动同步室外计算温度。
            </p>
          </div>
        </div>

        <div class="wp-actions">
          <el-button size="small" plain @click="loadList">
            <el-icon><Refresh /></el-icon> 刷新
          </el-button>
          <el-popconfirm
            v-if="canEdit"
            title="将恢复内蒙古 14 城 GB 50736-2012 官方规范默认值（自行新增的其他旗县条目会保留），确认继续吗？"
            width="320"
            @confirm="handleResetDefaults"
          >
            <template #reference>
              <el-button size="small" type="warning" plain :loading="resetting">
                恢复规范默认
              </el-button>
            </template>
          </el-popconfirm>
          <el-button v-if="canEdit" size="small" type="primary" @click="openCreateDialog">
            <el-icon><Plus /></el-icon> 新增城市/台站
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 统计概览与筛选栏 -->
    <el-card shadow="never" class="wp-card">
      <div class="filter-bar">
        <div class="filter-left">
          <el-input
            v-model="query.keyword"
            size="small"
            clearable
            placeholder="搜索城市名、台站名、台站编号或旗县别名..."
            style="width: 280px"
            @keyup.enter="loadList"
            @clear="loadList"
          />
          <el-select
            v-model="query.leagueCity"
            size="small"
            clearable
            filterable
            placeholder="按所属盟市筛选"
            style="width: 170px"
            @change="loadList"
          >
            <el-option v-for="lg in leagueOptions" :key="lg" :label="lg" :value="lg" />
          </el-select>
          <el-select
            v-model="query.status"
            size="small"
            clearable
            placeholder="启用状态"
            style="width: 120px"
            @change="loadList"
          >
            <el-option label="已启用" value="0" />
            <el-option label="已停用" value="1" />
          </el-select>
          <el-button size="small" type="primary" plain @click="loadList">查询</el-button>
        </div>
        <div class="filter-right">
          <el-tag size="small" type="info" effect="plain">附录A国家台站：{{ officialCount }} 个</el-tag>
          <el-tag size="small" type="warning" effect="plain">无独立台站概算：{{ estimatedCount }} 个</el-tag>
        </div>
      </div>

      <!-- 主参数表格 -->
      <el-table :data="rows" border stripe size="small" class="wp-table">
        <el-table-column prop="sortOrder" label="排序" width="58" align="center" />
        <el-table-column prop="leagueCity" label="所属盟市" width="118" />
        <el-table-column label="城市 / 台站" min-width="158" fixed="left">
          <template #default="{ row }">
            <div class="city-cell">
              <span class="city-title">{{ row.cityName }}</span>
              <div class="city-sub">
                <el-tag v-if="row.isEstimated === 1" size="small" type="warning" effect="plain">概算</el-tag>
                <el-tag v-else size="small" type="primary" effect="plain">站号 {{ row.stationId || '-' }}</el-tag>
                <span class="city-key">{{ row.cityKey }}</span>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="供暖室外温度 (℃)" width="132" align="right">
          <template #default="{ row }">
            <span class="temp-highlight">{{ fmt1(row.heatingOutdoorTempC) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="冬通 / 冬空 (℃)" width="128" align="right">
          <template #default="{ row }">
            <span class="num-cell">{{ fmt1(row.winterVentilationTempC) }} / {{ fmt1(row.winterAcTempC) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="冬湿 / 冬风" width="112" align="right">
          <template #default="{ row }">
            <span class="num-cell">{{ fmtInt(row.winterAcRhPct, '%') }} · {{ fmt1(row.winterAvgWindSpeed) }}m/s</span>
          </template>
        </el-table-column>
        <el-table-column label="≤5℃ 采暖期" min-width="172">
          <template #default="{ row }">
            <span v-if="row.daysLe5c != null" class="num-cell">
              <b>{{ row.daysLe5c }}天</b> ({{ row.periodLe5c || '-' }}，均 {{ fmt1(row.avgTempLe5c) }}℃)
            </span>
            <span v-else class="muted-text">—</span>
          </template>
        </el-table-column>
        <el-table-column label="夏空干 / 湿球 (℃)" width="130" align="right">
          <template #default="{ row }">
            <span class="num-cell">{{ fmt1(row.summerAcDryBulbC) }} / {{ fmt1(row.summerAcWetBulbC) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="冬气压 / 海拔" width="136" align="right">
          <template #default="{ row }">
            <span class="num-cell">{{ fmt1(row.winterPressureHpa) }} hPa / {{ fmt0(row.elevationM) }}m</span>
          </template>
        </el-table-column>
        <el-table-column label="极端最低 / 最高 (℃)" width="132" align="right">
          <template #default="{ row }">
            <span class="num-cell">{{ fmt1(row.extremeMinTempC) }} ~ {{ fmt1(row.extremeMaxTempC) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="sourceDesc" label="规范出处" min-width="165" show-overflow-tooltip />
        <el-table-column prop="aliases" label="自动匹配旗县别名" min-width="170" show-overflow-tooltip />
        <el-table-column label="状态" width="84" align="center" fixed="right">
          <template #default="{ row }">
            <el-switch
              :model-value="row.status === '0'"
              :disabled="!canEdit"
              size="small"
              @change="(val) => handleToggleStatus(row, val)"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="118" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEditDialog(row)">
              {{ canEdit ? '编辑' : '查看' }}
            </el-button>
            <el-popconfirm
              v-if="canRemove"
              :title="`确定删除「${row.cityName}」气象参数吗？`"
              @confirm="handleDelete(row)"
            >
              <template #reference>
                <el-button link type="danger" size="small">删除</el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新增城市/台站气象参数（GB 50736）' : (canEdit ? `编辑气象参数：${form.cityName}` : `气象参数详情：${form.cityName}`)"
      width="820px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="138px" size="small" :disabled="!canEdit">
        <div class="sec-heading">一、城市与气象台站基本信息</div>
        <el-row :gutter="14">
          <el-col :xs="24" :sm="12">
            <el-form-item label="展示城市名" prop="cityName">
              <el-input v-model="form.cityName" placeholder="如：巴彦淖尔(临河) 或 阿拉善左旗" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="唯一编码 (Key)" prop="cityKey">
              <el-input
                v-model="form.cityKey"
                placeholder="大写字母与下划线，如 ALXA_LEFT"
                :disabled="dialogMode === 'edit'"
              />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="所属省份">
              <el-input v-model="form.provinceName" placeholder="内蒙古自治区" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="所属盟市">
              <el-input v-model="form.leagueCity" placeholder="如：巴彦淖尔市 / 兴安盟" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="台站名称">
              <el-input v-model="form.stationName" placeholder="如：临河" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="国家台站编号">
              <el-input v-model="form.stationId" placeholder="如：53513" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="数据性质">
              <el-radio-group v-model="form.isEstimated">
                <el-radio :label="0">规范台站</el-radio>
                <el-radio :label="1">概算参考</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="规范出处说明">
              <el-input v-model="form.sourceDesc" placeholder="留空自动生成 GB50736附录A·台站号" />
            </el-form-item>
          </el-col>
          <el-col :xs="12" :sm="6">
            <el-form-item label="统计年份" label-width="84px">
              <el-input v-model="form.statisticsYears" placeholder="1971-2000" />
            </el-form-item>
          </el-col>
          <el-col :xs="12" :sm="6">
            <el-form-item label="排序号" label-width="72px">
              <el-input-number v-model="form.sortOrder" :min="0" :max="9999" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="纬度 (°N)">
              <el-input-number v-model="form.latitude" :precision="4" :step="0.01" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="经度 (°E)">
              <el-input-number v-model="form.longitude" :precision="4" :step="0.01" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="海拔高度 (m)">
              <el-input-number v-model="form.elevationM" :precision="1" :step="10" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="旗县区自动匹配别名">
              <el-input
                v-model="form.aliases"
                placeholder="逗号分隔，用于按项目所在旗县自动匹配城市，如：巴彦淖尔,临河,五原,磴口,乌拉特前旗,乌拉特后旗"
              />
            </el-form-item>
          </el-col>
        </el-row>

        <div class="sec-heading">二、冬季供暖与采暖期参数（GB 50736-2012 附录 A）</div>
        <el-row :gutter="14">
          <el-col :xs="24" :sm="8">
            <el-form-item label="供暖室外温度 (℃)" prop="heatingOutdoorTempC">
              <el-input-number
                v-model="form.heatingOutdoorTempC"
                :min="-55"
                :max="15"
                :step="0.1"
                :precision="1"
                controls-position="right"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="冬季通风温度 (℃)">
              <el-input-number v-model="form.winterVentilationTempC" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="冬季空调温度 (℃)">
              <el-input-number v-model="form.winterAcTempC" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="冬空相对湿度 (%)">
              <el-input-number v-model="form.winterAcRhPct" :min="0" :max="100" :precision="0" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="冬季平均风速(m/s)">
              <el-input-number v-model="form.winterAvgWindSpeed" :min="0" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="冬季最多风向">
              <el-input v-model="form.winterPrevailingDir" placeholder="如：WNW / C/N" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="冬季大气压 (hPa)">
              <el-input-number v-model="form.winterPressureHpa" :precision="1" :step="1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="冬季日照率 (%)">
              <el-input-number v-model="form.winterSunshinePct" :min="0" :max="100" :precision="0" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="最大冻土深度(cm)">
              <el-input-number v-model="form.maxFrostDepthCm" :min="0" :precision="0" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="≤5℃ 天数 (天)">
              <el-input-number v-model="form.daysLe5c" :min="0" :max="366" :precision="0" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="≤5℃ 起止日期">
              <el-input v-model="form.periodLe5c" placeholder="如：10.24-03.29" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="≤5℃ 均温 (℃)">
              <el-input-number v-model="form.avgTempLe5c" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="≤8℃ 天数 (天)">
              <el-input-number v-model="form.daysLe8c" :min="0" :max="366" :precision="0" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="≤8℃ 起止日期">
              <el-input v-model="form.periodLe8c" placeholder="如：10.16-04.08" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="≤8℃ 均温 (℃)">
              <el-input-number v-model="form.avgTempLe8c" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>

        <div class="sec-heading">三、夏季空调与年极值参数（预留冷负荷/热泵复用）</div>
        <el-row :gutter="14">
          <el-col :xs="24" :sm="8">
            <el-form-item label="夏空干球温度 (℃)">
              <el-input-number v-model="form.summerAcDryBulbC" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="夏空湿球温度 (℃)">
              <el-input-number v-model="form.summerAcWetBulbC" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="夏空日均温度 (℃)">
              <el-input-number v-model="form.summerAcDailyMeanC" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="年平均温度 (℃)">
              <el-input-number v-model="form.annualMeanTempC" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="极端最低温 (℃)">
              <el-input-number v-model="form.extremeMinTempC" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="极端最高温 (℃)">
              <el-input-number v-model="form.extremeMaxTempC" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="夏季大气压 (hPa)">
              <el-input-number v-model="form.summerPressureHpa" :precision="1" :step="1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="夏季平均风速(m/s)">
              <el-input-number v-model="form.summerAvgWindSpeed" :min="0" :precision="1" :step="0.1" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="8">
            <el-form-item label="启用状态">
              <el-switch v-model="formEnabled" active-text="启用" inactive-text="停用" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="备注">
              <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>

      <template #footer>
        <el-button size="small" @click="dialogVisible = false">关闭</el-button>
        <el-button v-if="canEdit" size="small" type="primary" :loading="submitting" @click="handleSubmit">
          保存并同步至计算器
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/store/authStore'
import { weatherParamApi } from '@/api/loadsim'

const authStore = useAuthStore()
const canEdit = computed(() => authStore.hasPermi('ops:weather:edit'))
const canRemove = computed(() => authStore.hasPermi('ops:weather:remove'))

const loading = ref(false)
const submitting = ref(false)
const resetting = ref(false)
const rows = ref([])
const allLeagues = ref([])

const query = ref({
  keyword: '',
  leagueCity: '',
  status: ''
})

const dialogVisible = ref(false)
const dialogMode = ref('create')
const formRef = ref(null)
const form = ref(createEmptyForm())

const rules = {
  cityName: [{ required: true, message: '请输入城市或台站展示名称', trigger: 'blur' }],
  cityKey: [
    { required: true, message: '请输入唯一英文编码', trigger: 'blur' },
    { pattern: /^[A-Za-z0-9_-]{2,64}$/, message: '仅支持 2~64 位字母、数字、下划线或短横线', trigger: 'blur' }
  ],
  heatingOutdoorTempC: [{ required: true, message: '请输入供暖室外计算温度', trigger: 'change' }]
}

const formEnabled = computed({
  get: () => form.value.status === '0',
  set: (v) => { form.value.status = v ? '0' : '1' }
})

const enabledCount = computed(() => rows.value.filter((r) => r.status === '0').length)
const officialCount = computed(() => rows.value.filter((r) => r.isEstimated !== 1).length)
const estimatedCount = computed(() => rows.value.filter((r) => r.isEstimated === 1).length)
const leagueOptions = computed(() => allLeagues.value)

function createEmptyForm() {
  return {
    id: null,
    cityKey: '',
    provinceName: '内蒙古自治区',
    leagueCity: '',
    cityName: '',
    stationName: '',
    stationId: '',
    isEstimated: 0,
    sourceDesc: '',
    statisticsYears: '1971-2000',
    latitudeDms: '',
    longitudeDms: '',
    latitude: null,
    longitude: null,
    elevationM: null,
    heatingOutdoorTempC: -17.0,
    winterVentilationTempC: null,
    winterAcTempC: null,
    winterAcRhPct: null,
    winterAvgWindSpeed: null,
    winterPrevailingDir: '',
    winterPressureHpa: null,
    winterSunshinePct: null,
    maxFrostDepthCm: null,
    annualMeanTempC: null,
    summerAcDryBulbC: null,
    summerAcWetBulbC: null,
    summerAcDailyMeanC: null,
    summerVentilationTempC: null,
    summerVentilationRhPct: null,
    summerAvgWindSpeed: null,
    summerPressureHpa: null,
    daysLe5c: null,
    periodLe5c: '',
    avgTempLe5c: null,
    daysLe8c: null,
    periodLe8c: '',
    avgTempLe8c: null,
    extremeMaxTempC: null,
    extremeMinTempC: null,
    aliases: '',
    sortOrder: 20,
    status: '0',
    remark: ''
  }
}

function fmt1(v) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return '-'
  return Number(v).toFixed(1)
}

function fmt0(v) {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return '-'
  return String(Math.round(Number(v)))
}

function fmtInt(v, unit = '') {
  if (v === null || v === undefined || Number.isNaN(Number(v))) return '-'
  return `${Math.round(Number(v))}${unit}`
}

async function loadList() {
  loading.value = true
  try {
    const res = await weatherParamApi.list({
      keyword: query.value.keyword || undefined,
      leagueCity: query.value.leagueCity || undefined,
      status: query.value.status || undefined
    })
    rows.value = res?.data || []
    if (!query.value.keyword && !query.value.leagueCity && !query.value.status) {
      const set = new Set(rows.value.map((r) => r.leagueCity).filter(Boolean))
      allLeagues.value = Array.from(set)
    }
  } finally {
    loading.value = false
  }
}

function openCreateDialog() {
  dialogMode.value = 'create'
  form.value = createEmptyForm()
  form.value.sortOrder = (rows.value.length || 0) + 1
  dialogVisible.value = true
}

function openEditDialog(row) {
  dialogMode.value = 'edit'
  form.value = { ...createEmptyForm(), ...row }
  dialogVisible.value = true
}

async function handleSubmit() {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch (_) {
    return
  }
  submitting.value = true
  try {
    const payload = { ...form.value, cityKey: String(form.value.cityKey || '').trim().toUpperCase() }
    if (dialogMode.value === 'create') {
      await weatherParamApi.create(payload)
      ElMessage.success('新增城市气象参数成功，热负荷计算器下拉列表已实时更新')
    } else {
      await weatherParamApi.update(form.value.id, payload)
      ElMessage.success('气象参数已更新并实时同步至计算器')
    }
    dialogVisible.value = false
    await loadList()
  } finally {
    submitting.value = false
  }
}

async function handleToggleStatus(row, enabled) {
  const nextStatus = enabled ? '0' : '1'
  try {
    await weatherParamApi.update(row.id, { ...row, status: nextStatus })
    row.status = nextStatus
    ElMessage.success(`已${enabled ? '启用' : '停用'}「${row.cityName}」`)
  } catch (_) {
    await loadList()
  }
}

async function handleDelete(row) {
  await weatherParamApi.remove(row.id)
  ElMessage.success(`已删除「${row.cityName}」`)
  await loadList()
}

async function handleResetDefaults() {
  resetting.value = true
  try {
    const res = await weatherParamApi.resetDefaults()
    const d = res?.data || {}
    ElMessage.success(`已恢复 GB 50736-2012 规范标准参数（更新 ${d.updated || 0} 条、补回 ${d.inserted || 0} 条）`)
    await loadList()
  } finally {
    resetting.value = false
  }
}

onMounted(() => {
  loadList()
})
</script>

<style scoped>
.weather-param-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.wp-card {
  border-radius: 12px;
}
.wp-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.filter-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.filter-left,
.filter-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.city-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.city-title {
  font-weight: 600;
  color: var(--es-text-primary, #0b1730);
}
.city-sub {
  display: flex;
  align-items: center;
  gap: 6px;
}
.city-key {
  font-size: 11px;
  color: #64748b;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}
.temp-highlight {
  font-size: 14px;
  font-weight: 700;
  color: #1d4ed8;
  font-variant-numeric: tabular-nums;
}
.num-cell {
  font-variant-numeric: tabular-nums;
  color: #334155;
}
.muted-text {
  color: #94a3b8;
}
.sec-heading {
  font-size: 13px;
  font-weight: 700;
  color: #0b1730;
  background: rgba(29, 78, 216, 0.06);
  border-left: 3px solid #1d4ed8;
  padding: 6px 10px;
  border-radius: 4px;
  margin: 4px 0 12px;
}

@media (max-width: 768px) {
  .wp-actions,
  .filter-right {
    width: 100%;
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }
  .filter-left {
    width: 100%;
  }
  .filter-left :deep(.el-input),
  .filter-left :deep(.el-select) {
    width: 100% !important;
  }
}
</style>
