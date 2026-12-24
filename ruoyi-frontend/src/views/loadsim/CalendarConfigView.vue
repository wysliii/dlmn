<template>
  <div class="es-page-shell calendar-config-page">
    <PageHeader
      title="工作日历与节假日"
      subtitle="寒假、暑假直接按起止时间段设置并支持上级分组继承；中国法定节假日与调休补班支持联网一键同步。"
    >
      <template #badge>
        <span class="es-meta-pill">
          {{ effectiveProjectId > 0 ? `当前作用域：${currentScopeName}` : '全局法定节假日基准 (ID:0)' }}
        </span>
        <span class="es-meta-pill">{{ year }} 年</span>
      </template>
      <template #actions>
        <el-select v-model="scopeMode" size="default" style="width: 220px" @change="handleScopeChange">
          <el-option
            v-if="projectStore.currentProjectId"
            :label="`当前选择：${projectStore.currentProject?.projectName || '项目'}`"
            value="CURRENT"
          />
          <el-option
            v-if="authStore.hasRole('admin')"
            label="全局国家法定节假日基准 (ID:0)"
            value="GLOBAL"
          />
        </el-select>
        <el-input-number
          v-model="year"
          :min="2020"
          :max="2035"
          size="default"
          style="width: 120px"
          @change="refreshAll"
        />
        <el-button
          v-if="canSyncOnlineHolidays"
          type="primary"
          :loading="syncingHolidays"
          @click="handleSyncOnlineHolidays"
        >
          <el-icon><Refresh /></el-icon> 联网同步 {{ year }} 年法定节假日
        </el-button>
        <el-button
          v-if="canEditCurrentScope"
          type="warning"
          plain
          :loading="resetting"
          @click="handleResetYear"
        >
          {{ effectiveProjectId > 0 ? `清除 ${year} 年全部覆盖` : `重置 ${year} 年内置基线` }}
        </el-button>
      </template>
    </PageHeader>

    <!-- 1. 寒暑假时间段直接设置卡片 -->
    <el-card class="box-card" shadow="never" v-loading="summaryLoading">
      <template #header>
        <div class="card-header">
          <span class="es-card-title">
            <el-icon><Calendar /></el-icon>
            寒暑假时间段直接设置（按区间一键生效）
          </span>
          <div class="header-right-tools">
            <span class="es-dot-badge" :class="summaryStats.vacationCount > 0 ? 'is-danger' : 'is-muted'">
              {{ year }} 年已生效寒暑假：{{ summaryStats.vacationCount || 0 }} 天
            </span>
            <el-button
              v-if="canImportFromSurvey"
              size="small"
              plain
              :loading="importingSurvey"
              @click="handleImportFromSurvey"
            >
              <el-icon><DocumentChecked /></el-icon> 从收资表带入寒暑假
            </el-button>
          </div>
        </div>
      </template>

      <el-alert
        v-if="effectiveProjectId === 0"
        type="warning"
        show-icon
        :closable="false"
        style="margin-bottom: 10px"
      >
        <template #title>
          <div class="global-tip-row">
            <span>
              当前处于【全局国家法定节假日基准 (ID:0)】，该层用于统一维护全国法定放假与调休补班。学校寒暑假建议在具体学校项目或上级教育分组中设置（分组设置后自动向下继承）。
            </span>
            <el-button
              v-if="projectStore.currentProjectId"
              type="primary"
              size="small"
              plain
              @click="switchToCurrentProject"
            >
              切换至【{{ projectStore.currentProject?.projectName || '当前项目' }}】设置寒暑假
            </el-button>
          </div>
        </template>
      </el-alert>

      <template v-else>
        <!-- 已继承上级分组的寒暑假区间 -->
        <div v-if="inheritedVacationRanges.length > 0" class="inherited-banner">
          <span class="inherited-banner-title">
            <el-icon><FolderOpened /></el-icon>
            已继承上级分组寒暑假：
          </span>
          <div class="range-chip-list">
            <el-tag
              v-for="(item, idx) in inheritedVacationRanges"
              :key="`inh-${idx}`"
              type="warning"
              effect="light"
              class="clickable-chip"
              @click="jumpToDateMonth(item.startDate)"
            >
              {{ item.sourceProjectName }} · {{ item.holidayName }}：{{ item.startDate }} ~ {{ item.endDate }}（{{ item.days }}天）
            </el-tag>
          </div>
        </div>

        <!-- 寒假 + 暑假核心双区间输入 -->
        <el-row :gutter="16" class="vacation-range-grid">
          <el-col :xs="24" :lg="12">
            <div class="vacation-slot-box is-winter">
              <div class="slot-head">
                <div class="slot-title-wrap">
                  <span class="slot-badge winter">寒假</span>
                  <span class="slot-title">寒假时间段</span>
                  <span v-if="winterRangeDays > 0" class="slot-days-pill">
                    共 {{ winterRangeDays }} 天{{ isCrossYear(winterRange) ? ' · 跨年' : '' }}
                  </span>
                </div>
                <el-input
                  v-model="winterLabel"
                  size="small"
                  :disabled="!canEditCurrentScope"
                  :placeholder="`${year}年寒假`"
                  style="width: 140px"
                />
              </div>
              <el-date-picker
                v-model="winterRange"
                type="daterange"
                unlink-panels
                clearable
                :disabled="!canEditCurrentScope"
                range-separator="至"
                start-placeholder="寒假开始日期"
                end-placeholder="寒假结束日期"
                value-format="YYYY-MM-DD"
                :default-value="winterDefaultMonthPair"
                style="width: 100%"
              />
              <div class="slot-hint">支持跨年选择（如 {{ year - 1 }}-12-25 至 {{ year }}-02-20 或 {{ year }}-01-15 至 {{ year }}-02-25）</div>
            </div>
          </el-col>

          <el-col :xs="24" :lg="12">
            <div class="vacation-slot-box is-summer">
              <div class="slot-head">
                <div class="slot-title-wrap">
                  <span class="slot-badge summer">暑假</span>
                  <span class="slot-title">暑假时间段</span>
                  <span v-if="summerRangeDays > 0" class="slot-days-pill">
                    共 {{ summerRangeDays }} 天
                  </span>
                </div>
                <el-input
                  v-model="summerLabel"
                  size="small"
                  :disabled="!canEditCurrentScope"
                  :placeholder="`${year}年暑假`"
                  style="width: 140px"
                />
              </div>
              <el-date-picker
                v-model="summerRange"
                type="daterange"
                unlink-panels
                clearable
                :disabled="!canEditCurrentScope"
                range-separator="至"
                start-placeholder="暑假开始日期"
                end-placeholder="暑假结束日期"
                value-format="YYYY-MM-DD"
                :default-value="summerDefaultMonthPair"
                style="width: 100%"
              />
              <div class="slot-hint">选择暑假起止日期后点击保存，系统自动按该区间写入 VACATION 标记</div>
            </div>
          </el-col>
        </el-row>

        <!-- 其他集中放假区间（如春假/秋假/停产检修） -->
        <div v-if="extraRanges.length > 0" class="extra-ranges-box">
          <div class="extra-ranges-title">其他集中放假 / 停运区间</div>
          <div v-for="(item, idx) in extraRanges" :key="`ext-${idx}`" class="extra-range-row">
            <el-date-picker
              v-model="item.range"
              type="daterange"
              unlink-panels
              clearable
              :disabled="!canEditCurrentScope"
              range-separator="至"
              start-placeholder="开始日期"
              end-placeholder="结束日期"
              value-format="YYYY-MM-DD"
              :default-value="yearStartDefaultPair"
              style="flex: 1; min-width: 240px"
            />
            <el-input
              v-model="item.holidayName"
              :disabled="!canEditCurrentScope"
              placeholder="区间说明（如：春假 / 检修停产）"
              style="width: 200px"
            />
            <span v-if="calcRangeDays(item.range) > 0" class="slot-days-pill">
              {{ calcRangeDays(item.range) }} 天
            </span>
            <el-button
              v-if="canEditCurrentScope"
              type="danger"
              link
              @click="removeExtraRange(idx)"
            >
              移除
            </el-button>
          </div>
        </div>

        <!-- 快捷粘贴文本识别 + 保存按钮区 -->
        <div v-if="canEditCurrentScope" class="vacation-action-bar">
          <div class="quick-parse-wrap">
            <el-input
              v-model="pasteText"
              size="small"
              clearable
              placeholder="可直接粘贴收资文本，如：寒假 1月15日-2月25日，暑假 7月5日-8月31日"
              style="flex: 1; min-width: 260px"
              @keyup.enter="handleParsePasteText"
            />
            <el-button size="small" plain @click="handleParsePasteText">识别填入</el-button>
            <el-button size="small" plain @click="addExtraRange">+ 添加其他区间</el-button>
          </div>
          <div class="save-actions-wrap">
            <el-button
              v-if="ownVacationRanges.length > 0"
              size="default"
              type="danger"
              plain
              :loading="savingVacations"
              @click="handleClearOwnVacations"
            >
              清空本年寒暑假
            </el-button>
            <el-button
              size="default"
              type="primary"
              :loading="savingVacations"
              @click="handleSaveVacationRanges"
            >
              <el-icon><Check /></el-icon> 保存寒暑假时间段
            </el-button>
          </div>
        </div>

        <div class="vacation-foot-note">
          <span>说明：保存寒暑假区间时会自动替换本年旧的寒暑假覆写，被移出的日期将安全恢复为国家法定节假日与周末（不会误改为工作日）。</span>
          <div v-if="effectiveVacationRanges.length > 0" class="range-chip-list">
            <span class="chip-caption">点击定位明细：</span>
            <el-tag
              v-for="(item, idx) in effectiveVacationRanges"
              :key="`eff-${idx}`"
              :type="item.category === 'WINTER' ? 'primary' : (item.category === 'SUMMER' ? 'danger' : 'warning')"
              size="small"
              effect="plain"
              class="clickable-chip"
              @click="jumpToDateMonth(item.startDate)"
            >
              {{ item.holidayName }} ({{ item.startDate }} ~ {{ item.endDate }}, {{ item.days }}天)
            </el-tag>
          </div>
        </div>
      </template>
    </el-card>

    <!-- 2. 国家法定节假日与调休补班一览（联网同步） -->
    <el-card class="box-card" shadow="never" v-loading="summaryLoading">
      <template #header>
        <div class="card-header">
          <span class="es-card-title">
            <el-icon><Promotion /></el-icon>
            {{ year }} 年国家法定节假日与调休补班一览
          </span>
          <div class="header-right-tools">
            <el-tag :type="holidaySyncMeta.online ? 'success' : 'info'" size="small" effect="light">
              {{ holidaySyncMeta.online ? '已联网同步' : '本地内置规则' }} · {{ holidaySyncMeta.sourceLabel || '内置法定基准' }}
            </el-tag>
            <span v-if="holidaySyncMeta.fetchedAt" class="meta-time-text">
              同步于 {{ holidaySyncMeta.fetchedAt }}
            </span>
            <a
              v-if="officialPaperUrl"
              :href="officialPaperUrl"
              target="_blank"
              rel="noopener noreferrer"
              class="official-link"
            >
              国务院放假公告原文
            </a>
          </div>
        </div>
      </template>

      <div class="kpi-strip-row">
        <div class="kpi-pill-box">
          <span class="kpi-pill-label">工作日</span>
          <span class="kpi-pill-val num-primary">{{ summaryStats.workdayCount || 0 }} 天</span>
        </div>
        <div class="kpi-pill-box">
          <span class="kpi-pill-label">非工作日（周末+法定）</span>
          <span class="kpi-pill-val num-warning">{{ summaryStats.nonWorkdayCount || 0 }} 天</span>
        </div>
        <div class="kpi-pill-box">
          <span class="kpi-pill-label">寒暑假 / 集中放假</span>
          <span class="kpi-pill-val num-danger">{{ summaryStats.vacationCount || 0 }} 天</span>
        </div>
        <div class="kpi-pill-box">
          <span class="kpi-pill-label">法定放假 / 调休补班</span>
          <span class="kpi-pill-val num-success">
            {{ summaryStats.statutoryHolidayDays || 0 }} 天 / {{ summaryStats.makeupWorkdayDays || 0 }} 天
          </span>
        </div>
      </div>

      <div class="holiday-overview-rows">
        <div class="holiday-row">
          <span class="holiday-row-label">法定放假：</span>
          <div class="range-chip-list">
            <el-tag
              v-for="(h, idx) in statutoryHolidays"
              :key="`hol-${idx}`"
              type="warning"
              effect="light"
              class="clickable-chip"
              @click="jumpToDateMonth(h.startDate)"
            >
              {{ h.name }}：{{ formatShortSpan(h.startDate, h.endDate) }}（{{ h.days }}天）
            </el-tag>
            <span v-if="statutoryHolidays.length === 0" class="empty-inline-hint">暂无记录，可点击上方“联网同步法定节假日”获取</span>
          </div>
        </div>
        <div class="holiday-row">
          <span class="holiday-row-label">调休补班：</span>
          <div class="range-chip-list">
            <el-tag
              v-for="(m, idx) in makeupWorkdays"
              :key="`mk-${idx}`"
              type="primary"
              effect="plain"
              class="clickable-chip"
              @click="jumpToDateMonth(m.date)"
            >
              {{ m.date.slice(5) }} ({{ formatWeekShort(m.dayOfWeek) }}) · {{ m.holidayName }}
            </el-tag>
            <span v-if="makeupWorkdays.length === 0" class="empty-inline-hint">本年度无调休补班或尚未联网拉取</span>
          </div>
        </div>
      </div>
    </el-card>

    <!-- 3. 逐日明细与自定义微调 -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span class="es-card-title">
            <el-icon><List /></el-icon>
            逐日明细与微调（{{ month === 0 ? `${year} 年全年` : `${year} 年 ${month} 月` }} · 共 {{ filteredCalendarList.length }} 天）
          </span>
          <div class="table-filter-bar">
            <el-select v-model="month" size="small" style="width: 115px" @change="fetchCalendar">
              <el-option label="全年 1~12月" :value="0" />
              <el-option v-for="m in 12" :key="m" :label="`${m}月`" :value="m" />
            </el-select>
            <el-select v-model="dayTypeFilter" size="small" style="width: 130px" clearable placeholder="全部日类型">
              <el-option label="工作日" value="WORKDAY" />
              <el-option label="非工作日" value="NON_WORKDAY" />
              <el-option label="寒暑假" value="VACATION" />
            </el-select>
            <el-select v-model="scopeFilter" size="small" style="width: 135px" clearable placeholder="全部来源">
              <el-option label="仅当前覆写" value="PROJECT" />
              <el-option label="仅分组继承" value="GROUP" />
              <el-option label="仅全局法定" value="GLOBAL" />
            </el-select>
            <el-button
              v-if="canEditCurrentScope"
              size="small"
              plain
              @click="showCustomRangeTool = !showCustomRangeTool"
            >
              {{ showCustomRangeTool ? '收起区间微调' : '区间批量微调' }}
            </el-button>
          </div>
        </div>
      </template>

      <!-- 可折叠的任意区间微调栏（用于非寒暑假的检修/调休，或安全恢复法定基线） -->
      <div v-if="canEditCurrentScope && showCustomRangeTool" class="custom-range-bar">
        <el-date-picker
          v-model="customRange"
          type="daterange"
          size="small"
          unlink-panels
          range-separator="至"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
          value-format="YYYY-MM-DD"
          :default-value="yearStartDefaultPair"
          style="max-width: 260px"
        />
        <el-input
          v-model="customRangeLabel"
          size="small"
          placeholder="说明（如：全校调休 / 检修停运）"
          style="width: 190px"
        />
        <el-button size="small" type="danger" plain @click="handleMarkCustomRange('VACATION')">标为寒暑假</el-button>
        <el-button size="small" type="warning" plain @click="handleMarkCustomRange('NON_WORKDAY')">标为非工作日</el-button>
        <el-button size="small" type="primary" plain @click="handleMarkCustomRange('WORKDAY')">标为工作日</el-button>
        <el-button size="small" type="success" plain @click="handleClearCustomRange">恢复法定基线（清除覆写）</el-button>
      </div>

      <el-table :data="filteredCalendarList" border stripe size="small" max-height="520" v-loading="tableLoading">
        <el-table-column prop="calDate" label="日期" width="125" align="center" />
        <el-table-column prop="dayOfWeek" label="星期" width="90" align="center">
          <template #default="{ row }">{{ formatWeekDay(row.dayOfWeek) }}</template>
        </el-table-column>
        <el-table-column prop="dayType" label="负荷日类型" width="165" align="center">
          <template #default="{ row }">
            <el-tag
              :type="row.dayType === 'WORKDAY' ? 'primary' : (row.dayType === 'VACATION' ? 'danger' : 'warning')"
              effect="dark"
              size="small"
            >
              {{ row.dayType === 'WORKDAY' ? '工作日 (WORKDAY)' : (row.dayType === 'VACATION' ? '寒暑假 (VACATION)' : '非工作日 (NON_WORKDAY)') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="继承来源" width="165" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.sourceScope === 'PROJECT'" type="success" size="small">当前项目覆写</el-tag>
            <el-tag v-else-if="row.sourceScope === 'GROUP'" type="warning" size="small">
              继承分组: {{ row.sourceProjectName }}
            </el-tag>
            <el-tag v-else type="info" size="small" effect="plain">全局法定</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="holidayName" label="节假日 / 调休说明" min-width="180" />
        <el-table-column v-if="canEditCurrentScope" label="单日微调" width="295" align="center" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.dayType !== 'WORKDAY'"
              type="primary"
              size="small"
              plain
              @click="toggleDay(row, 'WORKDAY')"
            >
              工作日
            </el-button>
            <el-button
              v-if="row.dayType !== 'NON_WORKDAY'"
              type="warning"
              size="small"
              plain
              @click="toggleDay(row, 'NON_WORKDAY')"
            >
              非工作日
            </el-button>
            <el-button
              v-if="row.dayType !== 'VACATION'"
              type="danger"
              size="small"
              plain
              @click="toggleDay(row, 'VACATION')"
            >
              寒暑假
            </el-button>
            <el-button
              v-if="effectiveProjectId > 0 && row.sourceScope === 'PROJECT'"
              type="success"
              size="small"
              link
              @click="clearSingleDayOverride(row)"
            >
              恢复继承
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { calendarApi, surveyApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import PageHeader from '@/components/PageHeader.vue'

const projectStore = useProjectStore()
const authStore = useAuthStore()

const year = ref(projectStore.defaultProjectYear || new Date().getFullYear())
const month = ref(new Date().getMonth() + 1)
const scopeMode = ref(projectStore.currentProjectId ? 'CURRENT' : 'GLOBAL')
const userForcedGlobal = ref(false)

const calendarList = ref([])
const tableLoading = ref(false)
const summaryLoading = ref(false)
const savingVacations = ref(false)
const syncingHolidays = ref(false)
const resetting = ref(false)
const importingSurvey = ref(false)

const summaryData = ref({
  stats: {},
  vacationRanges: [],
  ownVacationRanges: [],
  inheritedVacationRanges: [],
  statutoryHolidays: [],
  makeupWorkdays: [],
  holidaySyncMeta: {}
})

// 寒暑假区间表单状态
const winterRange = ref(null)
const winterLabel = ref('')
const summerRange = ref(null)
const summerLabel = ref('')
const extraRanges = ref([])
const pasteText = ref('')

// 明细表筛选 & 区间微调
const dayTypeFilter = ref('')
const scopeFilter = ref('')
const showCustomRangeTool = ref(false)
const customRange = ref(null)
const customRangeLabel = ref('')

const effectiveProjectId = computed(() => {
  if (scopeMode.value === 'GLOBAL' && authStore.hasRole('admin')) {
    return 0
  }
  return projectStore.currentProjectId || 0
})

const currentScopeName = computed(() => {
  if (effectiveProjectId.value <= 0) return '全局法定节假日基准 (ID:0)'
  return projectStore.currentProject?.projectName || `项目 #${effectiveProjectId.value}`
})

const canEditCurrentScope = computed(() => {
  if (!authStore.hasPermi('loadsim:calendar:edit')) {
    return false
  }
  if (effectiveProjectId.value === 0) {
    return authStore.hasRole('admin')
  }
  return true
})

const canSyncOnlineHolidays = computed(() => {
  return authStore.hasRole('admin') && authStore.hasPermi('loadsim:calendar:edit')
})

const canImportFromSurvey = computed(() => {
  return (
    canEditCurrentScope.value &&
    effectiveProjectId.value > 0 &&
    projectStore.currentProject?.nodeType !== 'GROUP' &&
    authStore.hasPermi('loadsim:survey:view')
  )
})

const summaryStats = computed(() => summaryData.value?.stats || {})
const effectiveVacationRanges = computed(() => summaryData.value?.vacationRanges || [])
const ownVacationRanges = computed(() => summaryData.value?.ownVacationRanges || [])
const inheritedVacationRanges = computed(() => summaryData.value?.inheritedVacationRanges || [])
const statutoryHolidays = computed(() => summaryData.value?.statutoryHolidays || [])
const makeupWorkdays = computed(() => summaryData.value?.makeupWorkdays || [])
const holidaySyncMeta = computed(() => summaryData.value?.holidaySyncMeta || {})
const officialPaperUrl = computed(() => {
  const papers = holidaySyncMeta.value?.officialPapers
  return Array.isArray(papers) && papers.length > 0 ? papers[0] : ''
})

const winterDefaultMonthPair = computed(() => [new Date(year.value, 0, 15), new Date(year.value, 1, 20)])
const summerDefaultMonthPair = computed(() => [new Date(year.value, 6, 1), new Date(year.value, 7, 31)])
const yearStartDefaultPair = computed(() => [new Date(year.value, 0, 1), new Date(year.value, 1, 1)])

const calcRangeDays = (range) => {
  if (!Array.isArray(range) || range.length !== 2 || !range[0] || !range[1]) return 0
  const s = new Date(`${range[0]}T00:00:00`)
  const e = new Date(`${range[1]}T00:00:00`)
  if (Number.isNaN(s.getTime()) || Number.isNaN(e.getTime()) || e < s) return 0
  return Math.round((e.getTime() - s.getTime()) / 86400000) + 1
}

const isCrossYear = (range) => {
  if (!Array.isArray(range) || range.length !== 2 || !range[0] || !range[1]) return false
  return String(range[0]).slice(0, 4) !== String(range[1]).slice(0, 4)
}

const winterRangeDays = computed(() => calcRangeDays(winterRange.value))
const summerRangeDays = computed(() => calcRangeDays(summerRange.value))

const filteredCalendarList = computed(() => {
  return (calendarList.value || []).filter((row) => {
    if (dayTypeFilter.value && row.dayType !== dayTypeFilter.value) return false
    if (scopeFilter.value && row.sourceScope !== scopeFilter.value) return false
    return true
  })
})

const weekNames = ['', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六', '星期日']
const weekShortNames = ['', '周一', '周二', '周三', '周四', '周五', '周六', '周日']
const formatWeekDay = (dow) => weekNames[dow] || `周${dow}`
const formatWeekShort = (dow) => weekShortNames[dow] || `周${dow}`

const formatShortSpan = (startDate, endDate) => {
  const s = String(startDate || '').slice(5)
  const e = String(endDate || '').slice(5)
  return s === e ? s : `${s}~${e}`
}

const populateVacationFormFromSummary = (ownRanges = []) => {
  let wItem = null
  let sItem = null
  const others = []

  for (const item of ownRanges) {
    if (item.category === 'WINTER' && !wItem) {
      wItem = item
    } else if (item.category === 'SUMMER' && !sItem) {
      sItem = item
    } else {
      others.push({
        range: [item.startDate, item.endDate],
        holidayName: item.holidayName || `${year.value}年集中放假`,
        category: item.category || 'OTHER'
      })
    }
  }

  winterRange.value = wItem ? [wItem.startDate, wItem.endDate] : null
  winterLabel.value = wItem ? wItem.holidayName : `${year.value}年寒假`
  summerRange.value = sItem ? [sItem.startDate, sItem.endDate] : null
  summerLabel.value = sItem ? sItem.holidayName : `${year.value}年暑假`
  extraRanges.value = others
}

const fetchSummary = async () => {
  summaryLoading.value = true
  try {
    const res = await calendarApi.summary(year.value, effectiveProjectId.value)
    summaryData.value = res.data || {}
    populateVacationFormFromSummary(summaryData.value.ownVacationRanges || [])
  } finally {
    summaryLoading.value = false
  }
}

const fetchCalendar = async () => {
  tableLoading.value = true
  try {
    const queryMonth = month.value === 0 ? null : month.value
    const res = await calendarApi.list(year.value, queryMonth, effectiveProjectId.value)
    calendarList.value = res.data || []
  } finally {
    tableLoading.value = false
  }
}

const refreshAll = async () => {
  await Promise.all([fetchSummary(), fetchCalendar()])
}

const handleScopeChange = () => {
  userForcedGlobal.value = scopeMode.value === 'GLOBAL'
  refreshAll()
}

const switchToCurrentProject = () => {
  if (!projectStore.currentProjectId) return
  scopeMode.value = 'CURRENT'
  userForcedGlobal.value = false
  refreshAll()
}

const jumpToDateMonth = (dateStr) => {
  if (!dateStr || String(dateStr).length < 7) return
  const y = Number(String(dateStr).slice(0, 4))
  const m = Number(String(dateStr).slice(5, 7))
  if (Number.isFinite(m) && m >= 1 && m <= 12) {
    if (Number.isFinite(y) && y !== year.value) {
      year.value = y
      month.value = m
      refreshAll()
    } else {
      month.value = m
      fetchCalendar()
    }
  }
}

const addExtraRange = () => {
  extraRanges.value.push({
    range: null,
    holidayName: `${year.value}年集中放假`,
    category: 'OTHER'
  })
}

const removeExtraRange = (idx) => {
  extraRanges.value.splice(idx, 1)
}

const pad2 = (n) => String(Number(n)).padStart(2, '0')

const parseFlexibleDateToken = (token, fallbackYear) => {
  if (!token) return null
  const s = String(token).trim()
  let m = s.match(/^(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})日?$/)
  if (m) {
    return { date: `${m[1]}-${pad2(m[2])}-${pad2(m[3])}`, hasYear: true }
  }
  m = s.match(/^(\d{1,2})[-/.月](\d{1,2})日?$/)
  if (m) {
    return { date: `${fallbackYear}-${pad2(m[1])}-${pad2(m[2])}`, hasYear: false }
  }
  return null
}

const resolveCrossYearPair = (startToken, endToken, baseYear, preferPrevYearStart = false) => {
  const s = parseFlexibleDateToken(startToken, baseYear)
  const e = parseFlexibleDateToken(endToken, baseYear)
  if (!s || !e) return null
  let startDate = s.date
  let endDate = e.date
  if (endDate < startDate) {
    if (preferPrevYearStart && !s.hasYear) {
      startDate = `${baseYear - 1}${startDate.slice(4)}`
    } else if (!e.hasYear) {
      endDate = `${Number(startDate.slice(0, 4)) + 1}${endDate.slice(4)}`
    } else if (!s.hasYear) {
      startDate = `${Number(endDate.slice(0, 4)) - 1}${startDate.slice(4)}`
    }
  }
  if (endDate < startDate) return null
  return [startDate, endDate]
}

const handleParsePasteText = () => {
  const raw = String(pasteText.value || '').trim()
  if (!raw) {
    ElMessage.warning('请先粘贴包含起止日期的寒暑假文本！')
    return
  }
  const dateToken = '(?:\\d{4}[-/.年])?\\d{1,2}[-/.月]\\d{1,2}日?'
  const rangeRegex = new RegExp(`(${dateToken})\\s*(?:~|～|—|–|-|至|到)\\s*(${dateToken})`, 'g')

  let matchedWinter = null
  let matchedSummer = null
  const unlabeled = []

  const segments = raw.split(/[\n\r;；,，]+/).map((s) => s.trim()).filter(Boolean)
  for (const seg of segments) {
    rangeRegex.lastIndex = 0
    let match
    while ((match = rangeRegex.exec(seg)) !== null) {
      const isWinter = seg.includes('寒假')
      const isSummer = seg.includes('暑假')
      const pair = resolveCrossYearPair(match[1], match[2], year.value, isWinter)
      if (!pair) continue
      if (isWinter && !matchedWinter) {
        matchedWinter = pair
      } else if (isSummer && !matchedSummer) {
        matchedSummer = pair
      } else {
        unlabeled.push(pair)
      }
    }
  }

  // 若文本未写“寒假/暑假”关键字，按月份自动归类
  for (const pair of unlabeled) {
    const startMonth = Number(pair[0].slice(5, 7))
    if ((startMonth === 12 || startMonth === 1 || startMonth === 2) && !matchedWinter) {
      matchedWinter = pair
    } else if ((startMonth >= 6 && startMonth <= 8) && !matchedSummer) {
      matchedSummer = pair
    } else {
      extraRanges.value.push({
        range: pair,
        holidayName: `${year.value}年集中放假`,
        category: 'OTHER'
      })
    }
  }

  const hits = []
  if (matchedWinter) {
    winterRange.value = matchedWinter
    if (!winterLabel.value) winterLabel.value = `${year.value}年寒假`
    hits.push(`寒假 ${matchedWinter[0]} ~ ${matchedWinter[1]}`)
  }
  if (matchedSummer) {
    summerRange.value = matchedSummer
    if (!summerLabel.value) summerLabel.value = `${year.value}年暑假`
    hits.push(`暑假 ${matchedSummer[0]} ~ ${matchedSummer[1]}`)
  }

  if (hits.length === 0 && unlabeled.length === 0) {
    ElMessage.warning('未识别到有效起止日期，请检查格式（示例：寒假 2026-01-15~2026-02-25，暑假 7月5日-8月31日）')
    return
  }
  ElMessage.success(`已自动识别并填入：${hits.join('；') || '其他区间'}，请核对后点击“保存寒暑假时间段”`)
}

const handleImportFromSurvey = async () => {
  const pid = effectiveProjectId.value
  if (!pid) return
  importingSurvey.value = true
  try {
    const res = await surveyApi.detail(pid)
    const general = res.data?.surveyData?.general || {}
    const ws = general.winterVacationStart
    const we = general.winterVacationEnd
    const ss = general.summerVacationStart
    const se = general.summerVacationEnd

    const imported = []
    if (ws && we) {
      const pair = resolveCrossYearPair(ws, we, year.value, true)
      if (pair) {
        winterRange.value = pair
        winterLabel.value = `${year.value}年寒假`
        imported.push(`寒假 ${pair[0]} ~ ${pair[1]}`)
      }
    }
    if (ss && se) {
      const pair = resolveCrossYearPair(ss, se, year.value, false)
      if (pair) {
        summerRange.value = pair
        summerLabel.value = `${year.value}年暑假`
        imported.push(`暑假 ${pair[0]} ~ ${pair[1]}`)
      }
    }
    if (imported.length === 0) {
      ElMessage.info('当前项目收资表中尚未填写寒暑假起止日期')
      return
    }
    ElMessage.success(`已从收资表带入：${imported.join('；')}，点击“保存寒暑假时间段”即可生效`)
  } finally {
    importingSurvey.value = false
  }
}

const handleSaveVacationRanges = async () => {
  const pid = effectiveProjectId.value
  const ranges = []
  if (Array.isArray(winterRange.value) && winterRange.value.length === 2) {
    ranges.push({
      startDate: winterRange.value[0],
      endDate: winterRange.value[1],
      holidayName: (winterLabel.value || `${year.value}年寒假`).trim(),
      category: 'WINTER'
    })
  }
  if (Array.isArray(summerRange.value) && summerRange.value.length === 2) {
    ranges.push({
      startDate: summerRange.value[0],
      endDate: summerRange.value[1],
      holidayName: (summerLabel.value || `${year.value}年暑假`).trim(),
      category: 'SUMMER'
    })
  }
  for (const item of extraRanges.value) {
    if (Array.isArray(item.range) && item.range.length === 2) {
      ranges.push({
        startDate: item.range[0],
        endDate: item.range[1],
        holidayName: (item.holidayName || `${year.value}年集中放假`).trim(),
        category: item.category || 'OTHER'
      })
    }
  }

  savingVacations.value = true
  try {
    const res = await calendarApi.saveVacationRanges({
      projectId: pid,
      year: year.value,
      replaceExistingYearVacations: true,
      ranges
    })
    ElMessage.success(res.msg || '寒暑假时间段保存成功')
    await Promise.all([refreshAll(), projectStore.fetchSharedContext()])
  } finally {
    savingVacations.value = false
  }
}

const handleClearOwnVacations = async () => {
  try {
    await ElMessageBox.confirm(
      `确认清空【${currentScopeName.value}】在 ${year.value} 年的所有寒暑假时间段吗？清空后这些日期将自动恢复为国家法定节假日与周末。`,
      '清空寒暑假确认',
      { type: 'warning', confirmButtonText: '确认清空', cancelButtonText: '取消' }
    )
  } catch (_) {
    return
  }
  winterRange.value = null
  summerRange.value = null
  extraRanges.value = []
  await handleSaveVacationRanges()
}

const handleSyncOnlineHolidays = async () => {
  syncingHolidays.value = true
  try {
    const res = await calendarApi.syncOnlineHolidays(year.value, false)
    ElMessage.success(res.msg || `已联网同步 ${year.value} 年中国法定节假日`)
    await Promise.all([refreshAll(), projectStore.fetchSharedContext()])
  } finally {
    syncingHolidays.value = false
  }
}

const toggleDay = async (row, targetType) => {
  const pid = effectiveProjectId.value
  const label = targetType === 'WORKDAY' ? '手动设为工作日' : (targetType === 'VACATION' ? '寒暑假/放假' : '手动设为非工作日')
  const res = await calendarApi.update({
    projectId: pid,
    calDate: row.calDate,
    dayType: targetType,
    holidayName: label
  })
  ElMessage.success(res.msg)
  await Promise.all([refreshAll(), projectStore.fetchSharedContext()])
}

const clearSingleDayOverride = async (row) => {
  const res = await calendarApi.clearDateRange({
    projectId: effectiveProjectId.value,
    startDate: row.calDate,
    endDate: row.calDate
  })
  ElMessage.success(res.msg)
  await Promise.all([refreshAll(), projectStore.fetchSharedContext()])
}

const handleMarkCustomRange = async (dayType) => {
  if (!Array.isArray(customRange.value) || customRange.value.length !== 2) {
    ElMessage.warning('请先选择需要批量微调的起止日期区间！')
    return
  }
  const defaultLabel = dayType === 'VACATION' ? '寒暑假/放假' : (dayType === 'WORKDAY' ? '手动设为工作日' : '手动设为非工作日')
  const res = await calendarApi.markVacationRange({
    projectId: effectiveProjectId.value,
    startDate: customRange.value[0],
    endDate: customRange.value[1],
    dayType,
    holidayName: (customRangeLabel.value || defaultLabel).trim()
  })
  ElMessage.success(res.msg)
  await Promise.all([refreshAll(), projectStore.fetchSharedContext()])
}

const handleClearCustomRange = async () => {
  if (!Array.isArray(customRange.value) || customRange.value.length !== 2) {
    ElMessage.warning('请先选择需要恢复基线的起止日期区间！')
    return
  }
  const res = await calendarApi.clearDateRange({
    projectId: effectiveProjectId.value,
    startDate: customRange.value[0],
    endDate: customRange.value[1]
  })
  ElMessage.success(res.msg)
  await Promise.all([refreshAll(), projectStore.fetchSharedContext()])
}

const handleResetYear = async () => {
  const pid = effectiveProjectId.value
  const tip = pid > 0
    ? `确认清除【${currentScopeName.value}】在 ${year.value} 年的全部自定义覆盖（含寒暑假与单日微调），恢复上级分组及全局法定节假日基线吗？`
    : `确认重置 ${year.value} 年全局国家法定节假日基线吗？`
  try {
    await ElMessageBox.confirm(tip, '重置日历确认', {
      type: 'warning',
      confirmButtonText: '确认重置',
      cancelButtonText: '取消'
    })
  } catch (_) {
    return
  }
  resetting.value = true
  try {
    const res = await calendarApi.reset(year.value, pid)
    ElMessage.success(res.msg)
    await Promise.all([refreshAll(), projectStore.fetchSharedContext()])
  } finally {
    resetting.value = false
  }
}

watch(
  () => projectStore.currentProjectId,
  (newId) => {
    if (newId && !userForcedGlobal.value) {
      scopeMode.value = 'CURRENT'
    } else if (!newId) {
      scopeMode.value = 'GLOBAL'
    }
    year.value = projectStore.defaultProjectYear || new Date().getFullYear()
    refreshAll()
  }
)

onMounted(() => {
  if (projectStore.currentProjectId) {
    scopeMode.value = 'CURRENT'
  }
  year.value = projectStore.defaultProjectYear || new Date().getFullYear()
  refreshAll()
})
</script>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
  flex-wrap: wrap;
  gap: 10px;
}

.header-right-tools {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.global-tip-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.inherited-banner {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 14px;
  margin-bottom: 14px;
  border-radius: 10px;
  background: var(--es-warning-soft, rgba(217, 119, 6, 0.08));
  border: 1px solid rgba(217, 119, 6, 0.24);
}

.inherited-banner-title {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 13px;
  font-weight: 600;
  color: var(--es-warning-deep, #b45309);
}

.vacation-range-grid {
  margin-bottom: 12px;
}

.vacation-slot-box {
  padding: 14px 16px;
  border-radius: 12px;
  background: var(--es-surface-sub, rgba(248, 250, 252, 0.72));
  border: 1px solid var(--es-border, rgba(148, 163, 184, 0.28));
  margin-bottom: 10px;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
}

.vacation-slot-box.is-winter {
  border-left: 3px solid var(--es-primary, #1d4ed8);
}

.vacation-slot-box.is-summer {
  border-left: 3px solid var(--es-danger, #dc2626);
}

.slot-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.slot-title-wrap {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.slot-badge {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
}

.slot-badge.winter {
  background: var(--es-primary-soft, rgba(29, 78, 216, 0.12));
  color: var(--es-primary, #1d4ed8);
}

.slot-badge.summer {
  background: var(--es-danger-soft, rgba(220, 38, 38, 0.12));
  color: var(--es-danger, #dc2626);
}

.slot-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--es-text-primary, #0b1730);
}

.slot-days-pill {
  font-size: 12px;
  font-weight: 600;
  color: var(--es-text-secondary, #475569);
  background: rgba(148, 163, 184, 0.14);
  padding: 2px 8px;
  border-radius: 999px;
  font-variant-numeric: tabular-nums;
}

.slot-hint {
  margin-top: 8px;
  font-size: 12px;
  color: var(--es-text-muted, #64748b);
}

.extra-ranges-box {
  padding: 12px 14px;
  margin-bottom: 12px;
  border-radius: 10px;
  background: var(--es-surface-sub, rgba(248, 250, 252, 0.72));
  border: 1px dashed var(--es-border, rgba(148, 163, 184, 0.35));
}

.extra-ranges-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--es-text-regular, #334155);
  margin-bottom: 8px;
}

.extra-range-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 8px;
}

.extra-range-row:last-child {
  margin-bottom: 0;
}

.vacation-action-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  padding-top: 6px;
}

.quick-parse-wrap {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  flex: 1 1 360px;
}

.save-actions-wrap {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.vacation-foot-note {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px solid var(--es-border-subtle, rgba(148, 163, 184, 0.18));
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 12px;
  color: var(--es-text-muted, #64748b);
}

.kpi-strip-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(175px, 1fr));
  gap: 10px;
  margin-bottom: 14px;
}

.kpi-pill-box {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 14px;
  border-radius: 10px;
  background: var(--es-surface-sub, rgba(248, 250, 252, 0.72));
  border: 1px solid var(--es-border-soft, rgba(148, 163, 184, 0.2));
}

.kpi-pill-label {
  font-size: 12px;
  color: var(--es-text-muted, #64748b);
}

.kpi-pill-val {
  font-size: 18px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.num-primary { color: var(--es-primary, #1d4ed8); }
.num-warning { color: var(--es-warning, #d97706); }
.num-danger { color: var(--es-danger, #dc2626); }
.num-success { color: var(--es-success, #059669); }

.holiday-overview-rows {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.holiday-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  flex-wrap: wrap;
}

.holiday-row-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--es-text-regular, #334155);
  min-width: 72px;
  padding-top: 3px;
}

.range-chip-list {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  flex: 1;
}

.chip-caption {
  font-size: 12px;
  color: var(--es-text-muted, #64748b);
}

.clickable-chip {
  cursor: pointer;
  transition: transform 0.14s ease, box-shadow 0.14s ease;
}

.clickable-chip:hover {
  transform: translateY(-1px);
  box-shadow: 0 2px 6px rgba(15, 23, 42, 0.08);
}

.meta-time-text {
  font-size: 12px;
  color: var(--es-text-muted, #64748b);
}

.official-link {
  font-size: 12px;
  color: var(--es-primary, #1d4ed8);
  text-decoration: none;
  font-weight: 500;
}

.official-link:hover {
  text-decoration: underline;
}

.empty-inline-hint {
  font-size: 12px;
  color: var(--es-text-muted, #64748b);
  padding-top: 3px;
}

.table-filter-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.custom-range-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--es-surface-sub, rgba(248, 250, 252, 0.72));
  border: 1px solid var(--es-border-soft, rgba(148, 163, 184, 0.22));
}

@media (max-width: 768px) {
  .vacation-action-bar {
    flex-direction: column;
    align-items: stretch;
  }

  .save-actions-wrap {
    justify-content: flex-end;
  }
}
</style>
