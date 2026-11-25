<template>
  <div>
    <!-- 页头与审计概览 -->
    <el-card class="box-card" shadow="never">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><Tickets /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              操作日志审计管理
              <el-tag size="small" type="success" effect="plain">防篡改摘要校验</el-tag>
            </h3>
            <p class="es-banner-desc">
              自动捕获系统管理、项目维护、负荷导入/累加、8760模拟、光储/屋面评估、组态保存与越权拦截等关键行为，记录操作人、项目上下文、脱敏参数、响应及耗时。
            </p>
          </div>
        </div>
      </div>

      <div class="es-kpi-grid">
        <div class="es-kpi-card is-info">
          <div class="es-kpi-label"><span>累计操作</span></div>
          <div class="es-kpi-value">{{ stats.totalCount || 0 }}</div>
        </div>
        <div class="es-kpi-card is-success">
          <div class="es-kpi-label"><span>正常执行</span></div>
          <div class="es-kpi-value">{{ stats.successCount || 0 }}</div>
        </div>
        <div class="es-kpi-card is-danger">
          <div class="es-kpi-label"><span>异常 / 拦截</span></div>
          <div class="es-kpi-value">{{ stats.failCount || 0 }}</div>
        </div>
        <div class="es-kpi-card is-primary">
          <div class="es-kpi-label"><span>今日操作</span></div>
          <div class="es-kpi-value">{{ stats.todayCount || 0 }}</div>
        </div>
        <div class="es-kpi-card is-warning">
          <div class="es-kpi-label"><span>平均接口耗时</span></div>
          <div class="es-kpi-value">{{ stats.avgCostTimeMs || 0 }} <span style="font-size: 13px; font-weight: 500">ms</span></div>
        </div>
      </div>
    </el-card>

    <!-- 多维过滤与表操作栏 -->
    <el-card class="box-card" shadow="never">
      <el-form :inline="true" :model="queryForm" class="filter-form">
        <el-form-item label="系统模块">
          <el-select
            v-model="queryForm.title"
            placeholder="全部模块"
            clearable
            filterable
            allow-create
            style="width: 165px"
          >
            <el-option
              v-for="mod in stats.moduleOptions || []"
              :key="mod"
              :label="mod"
              :value="mod"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="操作人员">
          <el-input
            v-model="queryForm.operName"
            placeholder="账号或昵称"
            clearable
            style="width: 150px"
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="业务类型">
          <el-select v-model="queryForm.businessType" placeholder="全部" clearable style="width: 130px">
            <el-option v-for="bt in businessTypes" :key="bt.value" :label="bt.label" :value="bt.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="关联项目/分组">
          <el-tree-select
            v-model="queryForm.projectId"
            :data="projectStore.projectTree"
            :props="{ label: 'projectName', value: 'projectId', children: 'children' }"
            check-strictly
            filterable
            clearable
            default-expand-all
            placeholder="全部项目 (支持选目录含子树)"
            style="width: 225px"
          />
        </el-form-item>
        <el-form-item label="操作状态">
          <el-select v-model="queryForm.status" placeholder="全部" clearable style="width: 110px">
            <el-option label="正常" :value="0" />
            <el-option label="异常" :value="1" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="queryForm.keyword"
            placeholder="URL / 参数 / 错误"
            clearable
            style="width: 165px"
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="操作时间">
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
            v-if="authStore.hasPermi('system:operlog:remove')"
            type="danger"
            plain
            :disabled="selectedIds.length === 0"
            @click="handleBatchDelete"
          >
            <el-icon><Delete /></el-icon> 批量删除 ({{ selectedIds.length }})
          </el-button>
          <el-button
            v-if="authStore.hasPermi('system:operlog:remove')"
            type="danger"
            @click="handleClean"
          >
            <el-icon><DeleteFilled /></el-icon> 清空日志
          </el-button>
          <el-button
            v-if="authStore.hasPermi('system:operlog:export')"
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
        <el-table-column prop="operId" label="日志ID" width="85" align="center" />
        <el-table-column prop="title" label="系统模块" width="135" align="center">
          <template #default="{ row }">
            <span style="font-weight: 600">{{ row.title }}</span>
          </template>
        </el-table-column>
        <el-table-column label="业务类型" width="105" align="center">
          <template #default="{ row }">
            <el-tag :type="businessTagType(row.businessType)" size="small">
              {{ row.businessTypeLabel || '其它' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="请求接口" min-width="210" show-overflow-tooltip>
          <template #default="{ row }">
            <el-tag :type="methodTagType(row.requestMethod)" size="small" effect="plain" style="margin-right: 6px">
              {{ row.requestMethod || '-' }}
            </el-tag>
            <span style="font-family: monospace; font-size: 12px">{{ row.operUrl || row.method }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作人员" min-width="140">
          <template #default="{ row }">
            <div style="font-weight: 600">{{ row.operName || '-' }}</div>
            <div v-if="row.operNickName || row.roleKey" style="font-size: 12px; color: #909399">
              {{ row.operNickName }}
              <el-tag v-if="row.roleKey" size="small" type="info" style="margin-left: 4px">{{ row.roleKey }}</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="projectName" label="关联项目" min-width="165" show-overflow-tooltip />
        <el-table-column label="主机IP / 地点" min-width="155">
          <template #default="{ row }">
            <div style="font-family: monospace; font-size: 13px">{{ row.operIp || '-' }}</div>
            <div style="font-size: 12px; color: #909399">{{ row.operLocation || '-' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 0 ? 'success' : 'danger'" size="small">
              {{ row.status === 0 ? '正常' : '异常' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="完整性校验" width="115" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.hashVerified === true" type="success" size="small" effect="plain">校验通过</el-tag>
            <el-tag v-else-if="row.hashVerified === false" type="danger" size="small">篡改告警</el-tag>
            <el-tag v-else type="info" size="small" effect="plain">历史归档</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="95" align="center">
          <template #default="{ row }">
            <span>{{ row.costTime ?? 0 }} ms</span>
          </template>
        </el-table-column>
        <el-table-column prop="operTime" label="操作时间" width="175" align="center" />
        <el-table-column label="操作" width="130" align="center" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link size="small" @click="openDetail(row)">
              <el-icon><View /></el-icon> 详情
            </el-button>
            <el-button
              v-if="authStore.hasPermi('system:operlog:remove')"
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

    <!-- 操作审计详情弹窗 -->
    <el-dialog v-model="detailVisible" title="操作审计详情" width="760px">
      <el-descriptions v-if="currentDetail" :column="isPhone ? 1 : 2" border size="default">
        <el-descriptions-item label="日志编号">{{ currentDetail.operId }}</el-descriptions-item>
        <el-descriptions-item label="操作时间">{{ currentDetail.operTime }} ({{ currentDetail.costTime }} ms)</el-descriptions-item>
        <el-descriptions-item label="系统模块">{{ currentDetail.title }}</el-descriptions-item>
        <el-descriptions-item label="业务类型">
          <el-tag :type="businessTagType(currentDetail.businessType)" size="small">
            {{ currentDetail.businessTypeLabel || '其它' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="操作人员">
          {{ currentDetail.operName }}
          <span v-if="currentDetail.operNickName"> ({{ currentDetail.operNickName }})</span>
          <el-tag v-if="currentDetail.roleKey" size="small" type="info" style="margin-left: 6px">{{ currentDetail.roleKey }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="关联项目">
          {{ currentDetail.projectName || '-' }}
          <span v-if="currentDetail.projectId"> (ID: {{ currentDetail.projectId }})</span>
        </el-descriptions-item>
        <el-descriptions-item label="请求地址">
          <el-tag :type="methodTagType(currentDetail.requestMethod)" size="small" effect="plain" style="margin-right: 6px">
            {{ currentDetail.requestMethod }}
          </el-tag>
          {{ currentDetail.operUrl || '-' }}
        </el-descriptions-item>
        <el-descriptions-item label="操作状态">
          <el-tag :type="currentDetail.status === 0 ? 'success' : 'danger'" size="small">
            {{ currentDetail.status === 0 ? '正常' : '异常' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="防篡改校验">
          <el-tag
            :type="currentDetail.hashVerified === false ? 'danger' : (currentDetail.recordHash ? 'success' : 'info')"
            size="small"
          >
            {{ currentDetail.hashVerified === false ? '疑似篡改' : (currentDetail.recordHash ? '校验通过' : '历史无摘要') }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="主机 IP">{{ currentDetail.operIp }} ({{ currentDetail.operLocation }})</el-descriptions-item>
        <el-descriptions-item label="终端环境">{{ currentDetail.browser }} / {{ currentDetail.os }}</el-descriptions-item>
        <el-descriptions-item label="后端方法" :span="2">
          <span style="font-family: monospace; font-size: 12px">{{ currentDetail.method || '-' }}</span>
        </el-descriptions-item>
        <el-descriptions-item v-if="currentDetail.errorMsg" label="异常信息" :span="2">
          <el-alert :title="currentDetail.errorMsg" type="error" :closable="false" />
        </el-descriptions-item>
        <el-descriptions-item label="请求参数 (已脱敏)" :span="2">
          <pre class="json-pre">{{ formatJson(currentDetail.operParam) }}</pre>
        </el-descriptions-item>
        <el-descriptions-item label="返回结果摘要" :span="2">
          <pre class="json-pre">{{ formatJson(currentDetail.jsonResult) }}</pre>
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
import { ElMessage, ElMessageBox } from 'element-plus'
import { auditLogApi } from '@/api/loadsim'
import { useAuthStore } from '@/store/authStore'
import { useProjectStore } from '@/store/projectStore'
import { useViewport } from '@/composables/useViewport'

const authStore = useAuthStore()
const { isPhone } = useViewport()
const projectStore = useProjectStore()
const canViewArchived = computed(() =>
  authStore.hasPermi('system:operlog:remove') || authStore.hasRole(['admin', 'auditor'])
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

const businessTypes = [
  { value: 1, label: '新增' },
  { value: 2, label: '修改' },
  { value: 3, label: '删除' },
  { value: 4, label: '授权' },
  { value: 5, label: '导出' },
  { value: 6, label: '导入' },
  { value: 7, label: '执行/计算' },
  { value: 8, label: '清空/重置' },
  { value: 0, label: '其它' }
]

const queryForm = ref({
  title: '',
  operName: '',
  businessType: null,
  projectId: null,
  status: null,
  keyword: '',
  includeArchived: false,
  pageNum: 1,
  pageSize: 20
})

const businessTagType = (bt) => {
  if (bt === 1) return 'success'
  if (bt === 2 || bt === 7) return 'primary'
  if (bt === 3 || bt === 8) return 'danger'
  if (bt === 4) return 'warning'
  return 'info'
}

const methodTagType = (method) => {
  if (method === 'POST') return 'success'
  if (method === 'PUT') return 'warning'
  if (method === 'DELETE') return 'danger'
  return 'info'
}

const formatJson = (raw) => {
  if (!raw) return '-'
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch (e) {
    return raw
  }
}

const buildQueryParams = () => {
  const params = {
    pageNum: queryForm.value.pageNum,
    pageSize: queryForm.value.pageSize
  }
  if (queryForm.value.title?.trim()) params.title = queryForm.value.title.trim()
  if (queryForm.value.operName?.trim()) params.operName = queryForm.value.operName.trim()
  if (queryForm.value.businessType !== null && queryForm.value.businessType !== '') {
    params.businessType = queryForm.value.businessType
  }
  if (queryForm.value.projectId !== null && queryForm.value.projectId !== '') {
    params.projectId = queryForm.value.projectId
  }
  if (queryForm.value.status !== null && queryForm.value.status !== '') {
    params.status = queryForm.value.status
  }
  if (queryForm.value.keyword?.trim()) params.keyword = queryForm.value.keyword.trim()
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
    const res = await auditLogApi.listOperLogs(buildQueryParams())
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
    title: '',
    operName: '',
    businessType: null,
    projectId: null,
    status: null,
    keyword: '',
    includeArchived: false,
    pageNum: 1,
    pageSize: 20
  }
  dateRange.value = []
  fetchList()
}

const handleSelectionChange = (selection) => {
  selectedIds.value = (selection || []).map((r) => r.operId)
}

const handleSingleDelete = (row) => {
  ElMessageBox.confirm(`确认删除操作日志 #${row.operId} 吗？（系统采用逻辑归档，保留审计底账）`, '审计确认', {
    type: 'warning'
  }).then(async () => {
    await auditLogApi.deleteOperLogs(row.operId)
    ElMessage.success('已删除该操作日志')
    await fetchList()
  }).catch(() => {})
}

const handleBatchDelete = () => {
  if (selectedIds.value.length === 0) return
  ElMessageBox.confirm(`确认删除选中的 ${selectedIds.value.length} 条操作日志吗？`, '批量删除确认', {
    type: 'warning'
  }).then(async () => {
    await auditLogApi.deleteOperLogs(selectedIds.value.join(','))
    ElMessage.success('批量删除成功')
    await fetchList()
  }).catch(() => {})
}

const handleClean = () => {
  ElMessageBox.confirm('确认清空当前所有可见操作日志吗？（清空行为本身会被记录到新的审计日志中）', '清空日志确认', {
    type: 'warning'
  }).then(async () => {
    await auditLogApi.cleanOperLogs()
    ElMessage.success('已清空操作日志')
    queryForm.value.pageNum = 1
    await fetchList()
  }).catch(() => {})
}

const handleExport = async () => {
  exporting.value = true
  try {
    await auditLogApi.exportOperLogs(buildQueryParams())
    ElMessage.success('操作审计报表导出成功！')
  } finally {
    exporting.value = false
  }
}

const openDetail = async (row) => {
  try {
    const res = await auditLogApi.getOperLogDetail(
      row.operId,
      queryForm.value.includeArchived ? { includeArchived: true } : {}
    )
    currentDetail.value = res.data || row
  } catch (e) {
    currentDetail.value = row
  }
  detailVisible.value = true
}

onMounted(() => {
  if (!projectStore.projectTree.length) {
    projectStore.fetchProjects().catch(() => [])
  }
  fetchList()
})
</script>

<style scoped>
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
.json-pre {
  margin: 0;
  max-height: 240px;
  overflow: auto;
  background: #0f172a;
  color: #e2e8f0;
  border: 1px solid #1e293b;
  padding: 12px 14px;
  border-radius: 8px;
  font-family: ui-monospace, SFMono-Regular, Consolas, Monaco, monospace;
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
