<template>
  <div>
    <!-- 页头与统计概览 -->
    <el-card class="box-card" shadow="never">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><Key /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              登录日志审计管理
              <el-tag size="small" type="primary" effect="plain">安全溯源</el-tag>
            </h3>
            <p class="es-banner-desc">
              完整记录系统账号登录成功、密码错误、防爆破锁定、停用拦截与安全退出事件，支持 IP / 终端溯源、报表导出及临时锁定解锁。
            </p>
          </div>
        </div>
        <div v-if="stats.securityPolicy" class="es-banner-actions">
          <el-tag :type="stats.securityPolicy.loginLockEnabled ? 'warning' : 'info'" size="small" effect="plain">
            当前策略：{{ stats.securityPolicy.policySummary }}
          </el-tag>
          <el-button
            v-if="authStore.canNavigate('/system/user', 'system:user:list') && authStore.hasPermi('system:user:policy')"
            size="small"
            type="primary"
            plain
            @click="router.push('/system/user')"
          >
            调整安全策略
          </el-button>
        </div>
      </div>

      <div class="es-kpi-grid">
        <div class="es-kpi-card is-info">
          <div class="es-kpi-label"><span>累计审计记录</span></div>
          <div class="es-kpi-value">{{ stats.totalCount || 0 }}</div>
        </div>
        <div class="es-kpi-card is-success">
          <div class="es-kpi-label"><span>认证成功</span></div>
          <div class="es-kpi-value">{{ stats.successCount || 0 }}</div>
        </div>
        <div class="es-kpi-card is-danger">
          <div class="es-kpi-label"><span>失败 / 拦截</span></div>
          <div class="es-kpi-value">{{ stats.failCount || 0 }}</div>
        </div>
        <div class="es-kpi-card is-primary">
          <div class="es-kpi-label"><span>今日访问事件</span></div>
          <div class="es-kpi-value">{{ stats.todayCount || 0 }}</div>
        </div>
      </div>

      <!-- 防爆破锁定告警条 -->
      <el-alert
        v-if="lockedEntries.length > 0"
        type="warning"
        show-icon
        :closable="false"
        style="margin-top: 12px"
      >
        <template #title>
          <span>当前存在 {{ lockedEntries.length }} 个账号处于锁定状态：</span>
          <span v-for="item in lockedEntries" :key="item.userName" class="locked-chip">
            <strong>{{ item.userName }}</strong>
            <span>{{ item.remainSec < 0 ? '（永久锁定，需手动解锁）' : `（剩余 ${item.remainSec}s）` }}</span>
            <el-button
              v-if="authStore.hasPermi('system:loginlog:unlock')"
              type="primary"
              link
              size="small"
              @click="handleUnlock(item.userName)"
            >
              立即解锁
            </el-button>
          </span>
        </template>
      </el-alert>
    </el-card>

    <!-- 检索过滤与操作工具栏 -->
    <el-card class="box-card" shadow="never">
      <el-form :inline="true" :model="queryForm" class="filter-form">
        <el-form-item label="登录账号/昵称">
          <el-input
            v-model="queryForm.userName"
            placeholder="请输入账号或昵称"
            clearable
            style="width: 170px"
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="登录IP">
          <el-input
            v-model="queryForm.ipaddr"
            placeholder="如 192.168"
            clearable
            style="width: 150px"
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="事件类型">
          <el-select v-model="queryForm.loginType" placeholder="全部" clearable style="width: 120px">
            <el-option label="账号登录" value="LOGIN" />
            <el-option label="安全退出" value="LOGOUT" />
          </el-select>
        </el-form-item>
        <el-form-item label="登录状态">
          <el-select v-model="queryForm.status" placeholder="全部" clearable style="width: 110px">
            <el-option label="成功" value="0" />
            <el-option label="失败" value="1" />
          </el-select>
        </el-form-item>
        <el-form-item label="访问时间">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            style="width: 240px"
          />
        </el-form-item>
        <el-form-item v-if="canViewArchived">
          <el-switch v-model="queryForm.includeArchived" active-text="含已归档" @change="handleSearch" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">
            <el-icon><Search /></el-icon> 查询
          </el-button>
          <el-button @click="handleReset">
            <el-icon><Refresh /></el-icon> 重置
          </el-button>
        </el-form-item>
      </el-form>

      <div class="action-bar">
        <div class="action-left">
          <el-button
            v-if="authStore.hasPermi('system:loginlog:remove')"
            type="danger"
            plain
            :disabled="selectedIds.length === 0"
            @click="handleBatchDelete"
          >
            <el-icon><Delete /></el-icon> 批量删除 ({{ selectedIds.length }})
          </el-button>
          <el-button
            v-if="authStore.hasPermi('system:loginlog:remove')"
            type="danger"
            @click="handleClean"
          >
            <el-icon><DeleteFilled /></el-icon> 清空日志
          </el-button>
          <el-button
            v-if="authStore.hasPermi('system:loginlog:export')"
            type="success"
            plain
            :loading="exporting"
            @click="handleExport"
          >
            <el-icon><Download /></el-icon> 导出审计报表
          </el-button>
        </div>
        <el-button size="small" @click="fetchList">
          <el-icon><Refresh /></el-icon> 刷新
        </el-button>
      </div>

      <el-table
        v-loading="loading"
        :data="rows"
        border
        stripe
        size="default"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="48" align="center" />
        <el-table-column prop="infoId" label="访问ID" width="85" align="center" />
        <el-table-column label="用户账号 / 昵称" min-width="155">
          <template #default="{ row }">
            <div style="font-weight: 600; color: #303133">{{ row.userName || '-' }}</div>
            <div v-if="row.nickName" style="font-size: 12px; color: #909399">
              {{ row.nickName }}
              <el-tag v-if="row.roleKey" size="small" type="info" style="margin-left: 4px">{{ row.roleKey }}</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="loginType" label="事件类型" width="105" align="center">
          <template #default="{ row }">
            <el-tag :type="row.loginType === 'LOGOUT' ? 'info' : 'primary'" size="small">
              {{ row.loginType === 'LOGOUT' ? '安全退出' : '账号登录' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="登录状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === '0' ? 'success' : 'danger'" size="small">
              {{ row.status === '0' ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="客户端 IP / 位置" min-width="175">
          <template #default="{ row }">
            <div style="font-family: monospace; font-size: 13px">{{ row.ipaddr || '-' }}</div>
            <div style="font-size: 12px; color: #909399">{{ row.loginLocation || '-' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="终端环境" min-width="175">
          <template #default="{ row }">
            <div>{{ row.browser || '-' }}</div>
            <div style="font-size: 12px; color: #909399">{{ row.os || '-' }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="msg" label="审计提示消息" min-width="210" show-overflow-tooltip />
        <el-table-column prop="loginTime" label="访问时间" width="175" align="center" />
        <el-table-column label="操作" width="175" align="center" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link size="small" @click="openDetail(row)">
              <el-icon><View /></el-icon> 详情
            </el-button>
            <el-button
              v-if="row.userName && stats.lockedUsers && stats.lockedUsers[row.userName] && authStore.hasPermi('system:loginlog:unlock')"
              type="warning"
              link
              size="small"
              @click="handleUnlock(row.userName)"
            >
              <el-icon><Unlock /></el-icon> 解锁
            </el-button>
            <el-button
              v-if="authStore.hasPermi('system:loginlog:remove')"
              type="danger"
              link
              size="small"
              @click="handleSingleDelete(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="queryForm.pageNum"
          v-model:page-size="queryForm.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="fetchList"
          @current-change="fetchList"
        />
      </div>
    </el-card>

    <!-- 登录审计详情弹窗 -->
    <el-dialog v-model="detailVisible" title="登录审计详情" width="640px">
      <el-descriptions v-if="currentDetail" :column="isPhone ? 1 : 2" border size="default">
        <el-descriptions-item label="日志编号">{{ currentDetail.infoId }}</el-descriptions-item>
        <el-descriptions-item label="访问时间">{{ currentDetail.loginTime }}</el-descriptions-item>
        <el-descriptions-item label="登录账号">{{ currentDetail.userName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="用户昵称">{{ currentDetail.nickName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="角色标识">{{ currentDetail.roleKey || '-' }}</el-descriptions-item>
        <el-descriptions-item label="事件类型">
          <el-tag :type="currentDetail.loginType === 'LOGOUT' ? 'info' : 'primary'" size="small">
            {{ currentDetail.loginType === 'LOGOUT' ? '安全退出' : '账号登录' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="登录状态">
          <el-tag :type="currentDetail.status === '0' ? 'success' : 'danger'" size="small">
            {{ currentDetail.status === '0' ? '成功' : '失败' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="客户端 IP">{{ currentDetail.ipaddr }} ({{ currentDetail.loginLocation }})</el-descriptions-item>
        <el-descriptions-item label="浏览器">{{ currentDetail.browser }}</el-descriptions-item>
        <el-descriptions-item label="操作系统">{{ currentDetail.os }}</el-descriptions-item>
        <el-descriptions-item label="提示消息" :span="2">{{ currentDetail.msg || '-' }}</el-descriptions-item>
        <el-descriptions-item label="原始 User-Agent" :span="2">
          <div class="ua-box">{{ currentDetail.userAgent || '-' }}</div>
        </el-descriptions-item>
      </el-descriptions>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { auditLogApi } from '@/api/loadsim'
import { useAuthStore } from '@/store/authStore'
import { useViewport } from '@/composables/useViewport'

const router = useRouter()
const authStore = useAuthStore()
const { isPhone } = useViewport()
const canViewArchived = computed(() =>
  authStore.hasPermi('system:loginlog:remove') || authStore.hasRole(['admin', 'auditor'])
)

const loading = ref(false)
const exporting = ref(false)
const rows = ref([])
const total = ref(0)
const stats = ref({})
const selectedIds = ref([])
const dateRange = ref([])
const detailVisible = ref(false)
const currentDetail = ref(null)

const queryForm = ref({
  userName: '',
  ipaddr: '',
  loginType: '',
  status: '',
  includeArchived: false,
  pageNum: 1,
  pageSize: 20
})

const lockedEntries = computed(() => {
  const locked = stats.value?.lockedUsers || {}
  return Object.entries(locked).map(([userName, remainSec]) => ({ userName, remainSec }))
})

const buildQueryParams = () => {
  const params = {
    pageNum: queryForm.value.pageNum,
    pageSize: queryForm.value.pageSize
  }
  if (queryForm.value.userName?.trim()) params.userName = queryForm.value.userName.trim()
  if (queryForm.value.ipaddr?.trim()) params.ipaddr = queryForm.value.ipaddr.trim()
  if (queryForm.value.loginType) params.loginType = queryForm.value.loginType
  if (queryForm.value.status !== '' && queryForm.value.status !== null) params.status = queryForm.value.status
  if (queryForm.value.includeArchived) params.includeArchived = true
  if (Array.isArray(dateRange.value) && dateRange.value.length === 2) {
    params.beginTime = dateRange.value[0]
    params.endTime = dateRange.value[1]
  }
  return params
}

const fetchList = async () => {
  loading.value = true
  try {
    const res = await auditLogApi.listLoginLogs(buildQueryParams())
    const data = res.data || {}
    rows.value = data.rows || []
    total.value = Number(data.total || 0)
    stats.value = data.stats || {}
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  queryForm.value.pageNum = 1
  fetchList()
}

const handleReset = () => {
  queryForm.value = {
    userName: '',
    ipaddr: '',
    loginType: '',
    status: '',
    includeArchived: false,
    pageNum: 1,
    pageSize: 20
  }
  dateRange.value = []
  fetchList()
}

const handleSelectionChange = (selection) => {
  selectedIds.value = (selection || []).map((r) => r.infoId)
}

const handleSingleDelete = (row) => {
  ElMessageBox.confirm(`确认删除访问日志 #${row.infoId} 吗？（系统采用逻辑归档，保留审计底账）`, '审计确认', {
    type: 'warning'
  }).then(async () => {
    await auditLogApi.deleteLoginLogs(row.infoId)
    ElMessage.success('已删除该登录日志')
    await fetchList()
  }).catch(() => {})
}

const handleBatchDelete = () => {
  if (selectedIds.value.length === 0) return
  ElMessageBox.confirm(`确认删除选中的 ${selectedIds.value.length} 条登录日志吗？`, '批量删除确认', {
    type: 'warning'
  }).then(async () => {
    await auditLogApi.deleteLoginLogs(selectedIds.value.join(','))
    ElMessage.success('批量删除成功')
    await fetchList()
  }).catch(() => {})
}

const handleClean = () => {
  ElMessageBox.confirm('确认清空当前所有可见登录日志吗？（清空后仍会在操作日志中保留本次清空审计记录）', '清空日志确认', {
    type: 'warning'
  }).then(async () => {
    await auditLogApi.cleanLoginLogs()
    ElMessage.success('已清空登录日志')
    queryForm.value.pageNum = 1
    await fetchList()
  }).catch(() => {})
}

const handleUnlock = async (userName) => {
  const res = await auditLogApi.unlockUser(userName)
  ElMessage.success(res.msg || `已解锁账号 ${userName}`)
  await fetchList()
}

const handleExport = async () => {
  exporting.value = true
  try {
    await auditLogApi.exportLoginLogs(buildQueryParams())
    ElMessage.success('登录审计报表导出成功！')
  } finally {
    exporting.value = false
  }
}

const openDetail = (row) => {
  currentDetail.value = row
  detailVisible.value = true
}

onMounted(() => {
  fetchList()
})
</script>

<style scoped>
.locked-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-left: 10px;
  padding: 2px 10px;
  background: #ffffff;
  border-radius: 6px;
  border: 1px solid #fcd34d;
}
.filter-form {
  margin-bottom: 10px;
}
.action-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.action-left {
  display: flex;
  align-items: center;
  gap: 8px;
}
.pagination-wrap {
  margin-top: 14px;
  display: flex;
  justify-content: flex-end;
}
.ua-box {
  word-break: break-all;
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  font-size: 12px;
  color: #1e293b;
  background: #f1f5f9;
  border: 1px solid #cbd5e1;
  padding: 10px 12px;
  border-radius: 8px;
}
</style>
