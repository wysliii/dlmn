<template>
  <div>
    <el-card class="box-card" shadow="never">
      <div class="proj-toolbar">
        <div>
          <h3 style="margin: 0 0 6px 0">电力负荷项目管理中心</h3>
          <span style="color: #606266; font-size: 13px">
            每个项目的 <strong>24 小时负荷表导入、同一时刻功率相加、8760 小时全年时序模拟与导出</strong> 完全独立隔离，互不干扰。
          </span>
        </div>
        <el-button v-if="authStore.hasPermi('loadsim:project:add')" type="primary" @click="openCreateDialog">
          <el-icon><Plus /></el-icon> 新建负荷项目
        </el-button>
      </div>
    </el-card>

    <!-- 项目列表表格 -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span>全部电力负荷项目列表 ({{ projectStore.projects.length }})</span>
          <el-button size="small" @click="projectStore.fetchProjects()">刷新列表</el-button>
        </div>
      </template>

      <el-table :data="projectStore.projects" border stripe highlight-current-row size="default">
        <el-table-column prop="projectId" label="ID" width="65" align="center" />
        <el-table-column label="当前选中状态" width="120" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.projectId === projectStore.currentProjectId" type="success" effect="dark">
              当前工作项目
            </el-tag>
            <el-button v-else size="small" plain type="primary" @click="selectProject(row)">
              切换至此项目
            </el-button>
          </template>
        </el-table-column>
        <el-table-column prop="projectCode" label="项目编码" width="145" align="center" />
        <el-table-column prop="projectName" label="项目名称" min-width="200">
          <template #default="{ row }">
            <span style="font-weight: 600; color: #303133">{{ row.projectName }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="regionName" label="所属园区/台区" width="140" align="center" />
        <el-table-column prop="voltageLevel" label="电压等级" width="100" align="center">
          <template #default="{ row }">
            <el-tag type="info" size="small">{{ row.voltageLevel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="sceneType" label="场景画像" width="135" align="center">
          <template #default="{ row }">
            <el-tag :type="sceneTagType(row.sceneType)" size="small">
              {{ sceneLabel(row.sceneType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="已导入24h表数" width="125" align="center">
          <template #default="{ row }">
            <el-tag :type="row.batchCount > 0 ? 'primary' : 'info'" size="small">
              {{ row.batchCount || 0 }} 份负荷表
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="已汇总实测天数" width="125" align="center">
          <template #default="{ row }">
            <el-tag :type="row.aggregatedDayCount > 0 ? 'success' : 'info'" size="small">
              {{ row.aggregatedDayCount || 0 }} 天实测
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="8760模拟任务" width="120" align="center">
          <template #default="{ row }">
            <el-tag :type="row.simTaskCount > 0 ? 'warning' : 'info'" size="small">
              {{ row.simTaskCount || 0 }} 个结果表
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注说明" min-width="160" show-overflow-tooltip />
        <el-table-column label="快捷操作" width="280" align="center" fixed="right">
          <template #default="{ row }">
            <el-button v-if="authStore.hasPermi('loadsim:raw:list')" type="primary" link size="small" @click="goToImport(row)">
              1.导入负荷表
            </el-button>
            <el-button v-if="authStore.hasPermi('loadsim:sim:list')" type="success" link size="small" @click="goToSim8760(row)">
              2.模拟8760与导出
            </el-button>
            <el-button v-if="authStore.hasPermi('loadsim:project:edit')" type="info" link size="small" @click="openEditDialog(row)">
              编辑
            </el-button>
            <el-button v-if="authStore.hasPermi('loadsim:project:remove')" type="danger" link size="small" @click="handleDelete(row)">
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新建/编辑项目弹窗 -->
    <el-dialog v-model="dialogVisible" :title="form.projectId ? '编辑负荷项目' : '新建负荷项目'" width="520px">
      <el-form :model="form" label-width="105px">
        <el-form-item label="项目名称" required>
          <el-input v-model="form.projectName" placeholder="请输入项目名称，如：XX工业园10kV负荷项目" />
        </el-form-item>
        <el-form-item label="项目编码">
          <el-input v-model="form.projectCode" placeholder="选填，如 PROJ-2026-003" />
        </el-form-item>
        <el-form-item label="所属园区/台区">
          <el-input v-model="form.regionName" placeholder="如：高新区配网" />
        </el-form-item>
        <el-form-item label="电压等级">
          <el-select v-model="form.voltageLevel" style="width: 100%">
            <el-option label="0.4kV 低压台区" value="0.4kV" />
            <el-option label="10kV 配电线路/专变" value="10kV" />
            <el-option label="35kV 变电站" value="35kV" />
            <el-option label="110kV 变电站" value="110kV" />
            <el-option label="220kV 区域电网" value="220kV" />
          </el-select>
        </el-form-item>
        <el-form-item label="负荷场景画像">
          <el-select v-model="form.sceneType" style="width: 100%">
            <el-option label="通用综合负荷 (GENERAL)" value="GENERAL" />
            <el-option label="办公楼/政务建筑 (OFFICE - 上下班陡变/节假日低谷)" value="OFFICE" />
            <el-option label="学校/高校园区 (SCHOOL - 寒暑假基荷/作息陡变)" value="SCHOOL" />
            <el-option label="医院/24小时连续 (HOSPITAL_24H - 全天候放宽昼夜核查)" value="HOSPITAL_24H" />
            <el-option label="北方电采暖建筑 (NORTH_HEATING - 冬夏双峰/冬季夜间采暖)" value="NORTH_HEATING" />
          </el-select>
        </el-form-item>
        <el-form-item label="默认模拟年份">
          <el-input-number v-model="form.defaultYear" :min="2020" :max="2035" />
        </el-form-item>
        <el-form-item label="项目备注">
          <el-input v-model="form.remark" type="textarea" :rows="3" placeholder="项目备注信息" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { projectApi } from '@/api/loadsim'

const router = useRouter()
const projectStore = useProjectStore()
const authStore = useAuthStore()

const dialogVisible = ref(false)
const saving = ref(false)
const form = ref({
  projectId: null,
  projectName: '',
  projectCode: '',
  regionName: '',
  voltageLevel: '10kV',
  sceneType: 'GENERAL',
  defaultYear: 2026,
  remark: ''
})

const sceneMeta = {
  GENERAL: { label: '通用综合', type: 'info' },
  OFFICE: { label: '办公楼/政务', type: 'primary' },
  SCHOOL: { label: '学校/寒暑假', type: 'warning' },
  HOSPITAL_24H: { label: '医院24小时', type: 'success' },
  NORTH_HEATING: { label: '北方电采暖', type: 'danger' }
}
const sceneLabel = (code) => (sceneMeta[code] || sceneMeta.GENERAL).label
const sceneTagType = (code) => (sceneMeta[code] || sceneMeta.GENERAL).type

const selectProject = (row) => {
  projectStore.setCurrentProjectId(row.projectId)
  ElMessage.success(`已切换当前工作项目为：${row.projectName}`)
}

const goToImport = (row) => {
  projectStore.setCurrentProjectId(row.projectId)
  router.push('/loadsim/raw-import')
}

const goToSim8760 = (row) => {
  projectStore.setCurrentProjectId(row.projectId)
  router.push('/loadsim/simulation-8760')
}

const openCreateDialog = () => {
  form.value = {
    projectId: null,
    projectName: '',
    projectCode: '',
    regionName: '',
    voltageLevel: '10kV',
    sceneType: 'GENERAL',
    defaultYear: 2026,
    remark: ''
  }
  dialogVisible.value = true
}

const openEditDialog = (row) => {
  form.value = { ...row }
  dialogVisible.value = true
}

const submitForm = async () => {
  if (!form.value.projectName || !form.value.projectName.trim()) {
    ElMessage.warning('项目名称不能为空！')
    return
  }
  saving.value = true
  try {
    if (form.value.projectId) {
      const res = await projectApi.update(form.value)
      ElMessage.success(res.msg)
    } else {
      const res = await projectApi.create(form.value)
      ElMessage.success(res.msg)
      if (res.data?.projectId) {
        projectStore.setCurrentProjectId(res.data.projectId)
      }
    }
    dialogVisible.value = false
    await projectStore.fetchProjects()
  } finally {
    saving.value = false
  }
}

const handleDelete = (row) => {
  ElMessageBox.confirm(
    `确定要删除项目 [${row.projectName}] 及其下属的所有负荷表、质量问题与测算方案吗？`,
    '删除确认',
    { type: 'warning' }
  )
    .then(async () => {
      await projectApi.delete(row.projectId)
      try {
        localStorage.removeItem(`ry_loadsim_pv_storage_${row.projectId}`)
        localStorage.removeItem(`ry_loadsim_rooftop_pv_${row.projectId}`)
        localStorage.removeItem(`scada_diagram_project_${row.projectId}`)
      } catch (_) {}
      ElMessage.success('已删除项目')
      await projectStore.fetchProjects()
    })
    .catch(() => {})
}

onMounted(() => {
  projectStore.fetchProjects()
})
</script>

<style scoped>
.proj-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}
</style>
