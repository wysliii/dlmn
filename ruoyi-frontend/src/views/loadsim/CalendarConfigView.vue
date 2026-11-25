<template>
  <div>
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span style="display: inline-flex; align-items: center; gap: 8px">
            <span class="es-banner-icon" style="width: 30px; height: 30px; border-radius: 8px">
              <el-icon :size="16"><Calendar /></el-icon>
            </span>
            <span>工作日 / 非工作日（周末与法定节假日）日历配置</span>
          </span>
          <div style="display: flex; gap: 10px; align-items: center; flex-wrap: wrap">
            <el-select v-model="scopeMode" size="small" style="width: 210px" @change="fetchCalendar">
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
            <el-input-number v-model="year" :min="2020" :max="2035" size="small" @change="fetchCalendar" />
            <el-select v-model="month" size="small" style="width: 110px" @change="fetchCalendar">
              <el-option v-for="m in 12" :key="m" :label="`${m}月`" :value="m" />
            </el-select>
            <el-button v-if="canEditCurrentScope" type="warning" plain size="small" @click="handleResetYear">
              {{ effectiveProjectId > 0 ? `清除 ${year} 年自定义覆盖` : `恢复 ${year} 年全局法定节假日` }}
            </el-button>
          </div>
        </div>
      </template>

      <el-alert
        v-if="effectiveProjectId > 0 && projectStore.currentProject"
        :title="`当前日历作用域：【${projectStore.currentProject.projectName}】(ID: ${effectiveProjectId}) —— 支持按 全局基准 -> 上级分组目录 -> 当前节点 逐级继承与覆盖！`"
        type="success"
        show-icon
        :closable="false"
        style="margin-bottom: 10px"
      />
      <el-alert
        v-else
        title="当前作用域：全局国家法定节假日基准 (ID: 0) —— 仅超级管理员可调整，所有未覆盖该日期的分组与子项目默认自动继承。"
        type="warning"
        show-icon
        :closable="false"
        style="margin-bottom: 10px"
      />
      <el-alert
        title="说明：8760 小时模拟时严格区分【工作日 (WORKDAY)】、【非工作日 (NON_WORKDAY)】与【寒暑假/放假 (VACATION)】。寒暑假期间实测日会作为独立假期参考池保留；若某假期月份无实测假期数据，系统将结合项目场景自动按非工作日与假期基荷折减建模。"
        type="info"
        show-icon
        :closable="false"
        style="margin-bottom: 14px"
      />

      <!-- 寒暑假/集中放假区间批量设置 -->
      <el-form
        v-if="canEditCurrentScope"
        :inline="true"
        size="small"
        style="margin-bottom: 12px; background: #f8fafc; padding: 10px 12px; border-radius: 6px;"
      >
        <el-form-item label="寒暑假/放假区间批量设置">
          <el-date-picker
            v-model="vacationRange"
            type="daterange"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            value-format="YYYY-MM-DD"
          />
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="vacationLabel" placeholder="如：2026年寒假 / 2026年暑假" style="width: 170px" />
        </el-form-item>
        <el-form-item>
          <el-button type="danger" plain @click="handleMarkVacationRange('VACATION')">设为寒暑假</el-button>
          <el-button type="primary" plain @click="handleMarkVacationRange('WORKDAY')">恢复为工作日</el-button>
        </el-form-item>
      </el-form>

      <el-table :data="calendarList" border stripe size="small" max-height="500">
        <el-table-column prop="calDate" label="日期" width="130" align="center" />
        <el-table-column prop="dayOfWeek" label="星期" width="100" align="center">
          <template #default="{ row }">{{ formatWeekDay(row.dayOfWeek) }}</template>
        </el-table-column>
        <el-table-column prop="dayType" label="负荷日类型" width="170" align="center">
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
        <el-table-column label="继承来源" width="160" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.sourceScope === 'PROJECT'" type="success" size="small">当前项目覆写</el-tag>
            <el-tag v-else-if="row.sourceScope === 'GROUP'" type="warning" size="small">
              继承分组: {{ row.sourceProjectName }}
            </el-tag>
            <el-tag v-else type="info" size="small" effect="plain">全局法定</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="holidayName" label="节假日 / 调休说明" min-width="180" />
        <el-table-column v-if="canEditCurrentScope" label="快捷切换" width="260" align="center">
          <template #default="{ row }">
            <el-button
              v-if="row.dayType !== 'WORKDAY'"
              type="primary"
              size="small"
              plain
              @click="toggleDay(row, 'WORKDAY')"
            >
              设为工作日
            </el-button>
            <el-button
              v-if="row.dayType !== 'NON_WORKDAY'"
              type="warning"
              size="small"
              plain
              @click="toggleDay(row, 'NON_WORKDAY')"
            >
              设为非工作日
            </el-button>
            <el-button
              v-if="row.dayType !== 'VACATION'"
              type="danger"
              size="small"
              plain
              @click="toggleDay(row, 'VACATION')"
            >
              设为寒暑假
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { calendarApi } from '@/api/loadsim'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'

const projectStore = useProjectStore()
const authStore = useAuthStore()
const year = ref(projectStore.defaultProjectYear || 2026)
const month = ref(7)
const scopeMode = ref(projectStore.currentProjectId ? 'CURRENT' : 'GLOBAL')
const calendarList = ref([])
const vacationRange = ref([])
const vacationLabel = ref('寒暑假放假')

const effectiveProjectId = computed(() => {
  if (scopeMode.value === 'GLOBAL' && authStore.hasRole('admin')) {
    return 0
  }
  return projectStore.currentProjectId || 0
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

const weekNames = ['', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六', '星期日']
const formatWeekDay = (dow) => weekNames[dow] || `周${dow}`

const fetchCalendar = async () => {
  const res = await calendarApi.list(year.value, month.value, effectiveProjectId.value)
  calendarList.value = res.data || []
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
  await Promise.all([fetchCalendar(), projectStore.fetchSharedContext()])
}

const handleMarkVacationRange = async (dayType) => {
  if (!vacationRange.value || vacationRange.value.length !== 2) {
    ElMessage.warning('请先选择起止日期区间！')
    return
  }
  const pid = effectiveProjectId.value
  const res = await calendarApi.markVacationRange({
    projectId: pid,
    startDate: vacationRange.value[0],
    endDate: vacationRange.value[1],
    dayType,
    holidayName: dayType === 'VACATION' ? (vacationLabel.value || '寒暑假放假') : '恢复为工作日'
  })
  ElMessage.success(res.msg)
  await Promise.all([fetchCalendar(), projectStore.fetchSharedContext()])
}

const handleResetYear = async () => {
  const pid = effectiveProjectId.value
  const res = await calendarApi.reset(year.value, pid)
  ElMessage.success(res.msg)
  await Promise.all([fetchCalendar(), projectStore.fetchSharedContext()])
}

watch(() => projectStore.currentProjectId, () => {
  year.value = projectStore.defaultProjectYear || 2026
  fetchCalendar()
})

onMounted(() => {
  year.value = projectStore.defaultProjectYear || 2026
  fetchCalendar()
})
</script>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
  flex-wrap: wrap;
  gap: 8px;
}

@media (max-width: 768px) {
  .card-header .el-select {
    width: 100% !important;
  }
}
</style>
