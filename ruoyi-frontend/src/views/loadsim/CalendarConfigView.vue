<template>
  <div>
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span>
            <el-icon><Calendar /></el-icon>
            工作日 / 非工作日（周末与法定节假日）日历配置
          </span>
          <div style="display: flex; gap: 10px; align-items: center">
            <el-input-number v-model="year" :min="2020" :max="2035" size="small" @change="fetchCalendar" />
            <el-select v-model="month" size="small" style="width: 110px" @change="fetchCalendar">
              <el-option v-for="m in 12" :key="m" :label="`${m}月`" :value="m" />
            </el-select>
            <el-button type="warning" plain size="small" @click="handleResetYear">
              恢复 {{ year }} 年默认国家法定节假日
            </el-button>
          </div>
        </div>
      </template>

      <el-alert
        title="说明：8760 小时模拟时严格区分【工作日 (WORKDAY)】与【非工作日 (NON_WORKDAY)】。点击下方表格中的切换按钮可自定义任意日期的日类型（如厂休、调休补班），修改后重新生成 8760 小时负荷即可生效。"
        type="info"
        show-icon
        :closable="false"
        style="margin-bottom: 14px"
      />

      <el-table :data="calendarList" border stripe size="small" max-height="540">
        <el-table-column prop="calDate" label="日期" width="130" align="center" />
        <el-table-column prop="dayOfWeek" label="星期" width="100" align="center">
          <template #default="{ row }">{{ formatWeekDay(row.dayOfWeek) }}</template>
        </el-table-column>
        <el-table-column prop="dayType" label="负荷日类型" width="150" align="center">
          <template #default="{ row }">
            <el-tag :type="row.dayType === 'WORKDAY' ? 'primary' : 'warning'" effect="dark" size="small">
              {{ row.dayType === 'WORKDAY' ? '工作日 (WORKDAY)' : '非工作日 (NON_WORKDAY)' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="holidayName" label="节假日 / 调休说明" min-width="180" />
        <el-table-column label="快捷切换" width="180" align="center">
          <template #default="{ row }">
            <el-button
              v-if="row.dayType === 'WORKDAY'"
              type="warning"
              size="small"
              plain
              @click="toggleDay(row, 'NON_WORKDAY')"
            >
              设为非工作日
            </el-button>
            <el-button
              v-else
              type="primary"
              size="small"
              plain
              @click="toggleDay(row, 'WORKDAY')"
            >
              设为工作日
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { calendarApi } from '@/api/loadsim'

const year = ref(2026)
const month = ref(7)
const calendarList = ref([])

const weekNames = ['', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六', '星期日']
const formatWeekDay = (dow) => weekNames[dow] || `周${dow}`

const fetchCalendar = async () => {
  const res = await calendarApi.list(year.value, month.value)
  calendarList.value = res.data || []
}

const toggleDay = async (row, targetType) => {
  const res = await calendarApi.update({
    calDate: row.calDate,
    dayType: targetType,
    holidayName: targetType === 'WORKDAY' ? '手动设为工作日' : '手动设为非工作日'
  })
  ElMessage.success(res.msg)
  await fetchCalendar()
}

const handleResetYear = async () => {
  const res = await calendarApi.reset(year.value)
  ElMessage.success(res.msg)
  await fetchCalendar()
}

onMounted(() => {
  fetchCalendar()
})
</script>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}
</style>
