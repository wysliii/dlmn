<template>
  <div>
    <!-- 顶部工具栏 -->
    <el-card class="box-card" shadow="never">
      <div class="proj-toolbar">
        <div>
          <h3 style="margin: 0 0 6px 0">电力负荷与光伏项目树级管理中心</h3>
          <span style="color: #606266; font-size: 13px">
            支持多级树形组织架构（如 <strong>乌拉特后旗 → 分类分组 → 具体项目</strong>）。每个具体项目的负荷与光伏测算独立隔离，分组目录可向下归集统计并导出总表。
          </span>
        </div>
        <div class="toolbar-actions">
          <el-button
            v-if="authStore.hasPermi('loadsim:project:summary')"
            type="success"
            @click="goToSummary(projectStore.rootGroupNode?.projectId)"
          >
            <el-icon><DataAnalysis /></el-icon> 树级统计与总表导出
          </el-button>
          <el-button
            v-if="authStore.hasPermi('loadsim:project:add')"
            type="warning"
            plain
            @click="openCreateDialog(0, 'GROUP')"
          >
            <el-icon><FolderAdd /></el-icon> 新建分组目录
          </el-button>
          <el-button
            v-if="authStore.hasPermi('loadsim:project:add')"
            type="primary"
            @click="openCreateDialog(defaultParentId, 'PROJECT')"
          >
            <el-icon><Plus /></el-icon> 新建负荷项目
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 树形项目列表 -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <div style="display: flex; align-items: center; gap: 10px; flex-wrap: wrap">
            <span>项目层级结构树（共 {{ totalNodeCount }} 个节点 · {{ projectStore.leafProjects.length }} 个具体项目）</span>
            <el-input
              v-model="searchKeyword"
              placeholder="按名称 / 编码 / 区域过滤..."
              clearable
              size="small"
              style="width: 220px"
            >
              <template #prefix><el-icon><Search /></el-icon></template>
            </el-input>
            <el-button size="small" @click="toggleExpandAll">
              {{ isExpandedAll ? '全部折叠' : '全部展开' }}
            </el-button>
          </div>
          <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">
            <el-button
              v-if="authStore.hasPermi('loadsim:project:edit')"
              type="primary"
              plain
              size="small"
              :disabled="selectedRowIds.length === 0"
              @click="openBatchMoveDialog"
            >
              <el-icon><Rank /></el-icon> 批量调整归属分组 ({{ selectedRowIds.length }})
            </el-button>
            <el-button size="small" @click="projectStore.fetchProjects()">
              <el-icon><Refresh /></el-icon> 刷新树
            </el-button>
          </div>
        </div>
      </template>

      <el-table
        ref="treeTableRef"
        :key="tableKey"
        :data="filteredTree"
        row-key="projectId"
        :tree-props="{ children: 'children' }"
        :default-expand-all="isExpandedAll"
        :row-class-name="tableRowClassName"
        border
        size="default"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="46" align="center" />
        <el-table-column prop="projectName" label="项目 / 分组层级名称" min-width="260">
          <template #default="{ row }">
            <span class="node-name-cell">
              <el-icon v-if="row.nodeType === 'GROUP'" color="#E6A23C" style="margin-right: 6px"><Folder /></el-icon>
              <el-icon v-else color="#409EFF" style="margin-right: 6px"><Document /></el-icon>
              <span :style="{ fontWeight: row.nodeType === 'GROUP' ? 700 : 600, color: '#303133' }">
                {{ row.projectName }}
              </span>
              <el-tag
                v-if="row.nodeType === 'GROUP'"
                size="small"
                type="warning"
                effect="plain"
                style="margin-left: 8px"
              >
                分组 · {{ row.descendantProjectCount || 0 }} 项
              </el-tag>
            </span>
          </template>
        </el-table-column>
        <el-table-column label="工作状态" width="135" align="center">
          <template #default="{ row }">
            <template v-if="row.nodeType === 'GROUP'">
              <el-button
                v-if="authStore.hasPermi('loadsim:project:summary')"
                size="small"
                type="success"
                plain
                @click="goToSummary(row.projectId)"
              >
                查看汇总
              </el-button>
              <el-tag v-else type="warning" size="small">目录节点</el-tag>
            </template>
            <template v-else>
              <el-tag v-if="row.projectId === projectStore.currentProjectId" type="success" effect="dark">
                当前工作项目
              </el-tag>
              <el-button v-else size="small" plain type="primary" @click="selectProject(row)">
                切换至此项目
              </el-button>
            </template>
          </template>
        </el-table-column>
        <el-table-column prop="projectCode" label="编码" width="135" align="center" />
        <el-table-column prop="regionName" label="所属区域/台区" width="125" align="center" show-overflow-tooltip />
        <el-table-column label="电压 / 场景" width="150" align="center">
          <template #default="{ row }">
            <el-tag type="info" size="small" style="margin-right: 4px">{{ row.voltageLevel }}</el-tag>
            <el-tag v-if="row.nodeType !== 'GROUP'" :type="sceneTagType(row.sceneType)" size="small">
              {{ sceneLabel(row.sceneType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="光伏测算 / 屋面评估" width="165" align="center">
          <template #default="{ row }">
            <template v-if="row.nodeType === 'GROUP'">
              <el-tag size="small" :type="row.rollupPvStorageCount > 0 ? 'success' : 'info'">
                光储 {{ row.rollupPvStorageCount || 0 }}/{{ row.descendantProjectCount || 0 }}
              </el-tag>
              <el-tag size="small" :type="row.rollupRooftopPvCount > 0 ? 'primary' : 'info'" style="margin-left: 4px">
                屋面 {{ row.rollupRooftopPvCount || 0 }}
              </el-tag>
            </template>
            <template v-else>
              <el-tag size="small" :type="row.hasPvStorage ? 'success' : 'info'">
                {{ row.hasPvStorage ? '光储已配置' : '光储未配' }}
              </el-tag>
              <el-tag size="small" :type="row.hasRooftopPv ? 'primary' : 'info'" style="margin-left: 4px">
                {{ row.hasRooftopPv ? '屋面已评' : '屋面未评' }}
              </el-tag>
            </template>
          </template>
        </el-table-column>
        <el-table-column label="负荷表 / 实测 / 8760" width="165" align="center">
          <template #default="{ row }">
            <span v-if="row.nodeType === 'GROUP'" style="font-size: 12px; color: #606266">
              汇总 {{ row.rollupBatchCount || 0 }} 表 · {{ row.rollupAggregatedDayCount || 0 }} 天 · {{ row.rollupSimTaskCount || 0 }} 任务
            </span>
            <span v-else style="font-size: 12px; color: #606266">
              {{ row.batchCount || 0 }} 表 · {{ row.aggregatedDayCount || 0 }} 天 · {{ row.simTaskCount || 0 }} 任务
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="orderNum" label="排序" width="65" align="center" />
        <el-table-column label="操作" width="310" align="center" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.nodeType !== 'GROUP' && authStore.hasPermi('loadsim:raw:list')"
              type="primary"
              link
              size="small"
              @click="goToImport(row)"
            >
              导入
            </el-button>
            <el-button
              v-if="row.nodeType !== 'GROUP' && authStore.hasPermi('loadsim:pvstorage:view')"
              type="warning"
              link
              size="small"
              @click="goToPvStorage(row)"
            >
              光储测算
            </el-button>
            <el-button
              v-if="row.nodeType !== 'GROUP' && authStore.hasPermi('loadsim:sim:list')"
              type="success"
              link
              size="small"
              @click="goToSim8760(row)"
            >
              8760
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:project:summary')"
              type="success"
              link
              size="small"
              @click="goToSummary(row.projectId)"
            >
              统计
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:project:add')"
              type="primary"
              link
              size="small"
              @click="openCreateDialog(row.projectId, 'PROJECT')"
            >
              加子项
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:project:edit')"
              type="info"
              link
              size="small"
              @click="openEditDialog(row)"
            >
              编辑
            </el-button>
            <el-button
              v-if="authStore.hasPermi('loadsim:project:remove')"
              type="danger"
              link
              size="small"
              @click="handleDelete(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新建/编辑项目或分组弹窗 -->
    <el-dialog v-model="dialogVisible" :title="form.projectId ? '编辑项目/分组节点' : '新建项目/分组节点'" width="540px">
      <el-form :model="form" label-width="110px">
        <el-form-item label="节点类型">
          <el-radio-group v-model="form.nodeType">
            <el-radio-button label="PROJECT">具体测算项目</el-radio-button>
            <el-radio-button label="GROUP">区域/分组目录</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="上级分组/父节点">
          <el-tree-select
            v-model="form.parentId"
            :data="parentSelectOptions"
            node-key="projectId"
            :props="parentTreeProps"
            check-strictly
            default-expand-all
            filterable
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item :label="form.nodeType === 'GROUP' ? '分组名称' : '项目名称'" required>
          <el-input v-model="form.projectName" placeholder="请输入名称，如：乌拉特后旗教育系统 / 第一中学" />
        </el-form-item>
        <el-form-item label="项目编码">
          <el-input v-model="form.projectCode" placeholder="选填，不填自动生成" />
        </el-form-item>
        <el-form-item label="所属园区/台区">
          <el-input v-model="form.regionName" placeholder="如：乌拉特后旗" />
        </el-form-item>
        <template v-if="form.nodeType !== 'GROUP'">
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
        </template>
        <el-form-item label="同级显示排序">
          <el-input-number v-model="form.orderNum" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="备注说明">
          <el-input v-model="form.remark" type="textarea" :rows="3" placeholder="备注信息" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <!-- 批量调整归属分组弹窗 -->
    <el-dialog v-model="batchMoveVisible" title="批量调整项目/分组归属层级" width="480px">
      <el-alert
        :title="`已勾选 ${selectedRowIds.length} 个节点，将统一移动到所选目标父节点之下（不改变原有负荷与测算数据）。`"
        type="info"
        :closable="false"
        style="margin-bottom: 14px"
      />
      <el-form label-width="115px">
        <el-form-item label="目标上级节点">
          <el-tree-select
            v-model="batchTargetParentId"
            :data="batchParentOptions"
            node-key="projectId"
            :props="batchParentProps"
            check-strictly
            default-expand-all
            filterable
            style="width: 100%"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="batchMoveVisible = false">取消</el-button>
        <el-button type="primary" :loading="batchMoving" @click="submitBatchMove">确认移动</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { projectApi } from '@/api/loadsim'

const router = useRouter()
const projectStore = useProjectStore()
const authStore = useAuthStore()

const searchKeyword = ref('')
const isExpandedAll = ref(true)
const tableKey = ref(0)
const selectedRowIds = ref([])

const dialogVisible = ref(false)
const saving = ref(false)
const batchMoveVisible = ref(false)
const batchMoving = ref(false)
const batchTargetParentId = ref(0)

const form = ref({
  projectId: null,
  parentId: 0,
  nodeType: 'PROJECT',
  orderNum: 0,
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

const totalNodeCount = computed(() => projectStore.projects.length)
const defaultParentId = computed(() => projectStore.rootGroupNode?.projectId || 0)

const filterTreeNodes = (nodes, kw) => {
  if (!kw) return nodes || []
  const lower = kw.toLowerCase()
  const out = []
  for (const node of nodes || []) {
    const matchedSelf =
      String(node.projectName || '').toLowerCase().includes(lower) ||
      String(node.projectCode || '').toLowerCase().includes(lower) ||
      String(node.regionName || '').toLowerCase().includes(lower)
    const filteredChildren = filterTreeNodes(node.children || [], kw)
    if (matchedSelf || filteredChildren.length > 0) {
      out.push({
        ...node,
        children: matchedSelf && filteredChildren.length === 0 ? node.children : filteredChildren
      })
    }
  }
  return out
}

const filteredTree = computed(() => {
  const tree = projectStore.projectTree?.length ? projectStore.projectTree : projectStore.projects
  return filterTreeNodes(tree, searchKeyword.value.trim())
})

const collectSubtreeIds = (nodes, targetId, outSet) => {
  for (const n of nodes || []) {
    if (n.projectId === targetId) {
      const addAll = (cur) => {
        outSet.add(cur.projectId)
        for (const c of cur.children || []) addAll(c)
      }
      addAll(n)
      return true
    }
    if (collectSubtreeIds(n.children || [], targetId, outSet)) return true
  }
  return false
}

const excludedParentIdsForEdit = computed(() => {
  const set = new Set()
  if (form.value.projectId) {
    collectSubtreeIds(projectStore.projectTree || [], form.value.projectId, set)
  }
  return set
})

const excludedParentIdsForBatch = computed(() => {
  const set = new Set()
  for (const id of selectedRowIds.value) {
    collectSubtreeIds(projectStore.projectTree || [], id, set)
  }
  return set
})

const parentSelectOptions = computed(() => [
  {
    projectId: 0,
    projectName: '顶级根节点 (无上级)',
    children: projectStore.projectTree || []
  }
])

const batchParentOptions = parentSelectOptions

const parentTreeProps = {
  label: 'projectName',
  children: 'children',
  value: 'projectId',
  disabled: (data) => data.projectId !== 0 && excludedParentIdsForEdit.value.has(data.projectId)
}

const batchParentProps = {
  label: 'projectName',
  children: 'children',
  value: 'projectId',
  disabled: (data) => data.projectId !== 0 && excludedParentIdsForBatch.value.has(data.projectId)
}

const tableRowClassName = ({ row }) => (row.nodeType === 'GROUP' ? 'group-tree-row' : '')

const toggleExpandAll = () => {
  isExpandedAll.value = !isExpandedAll.value
  tableKey.value++
}

const handleSelectionChange = (rows) => {
  selectedRowIds.value = (rows || []).map((r) => r.projectId)
}

const selectProject = (row) => {
  if (row.nodeType === 'GROUP') return
  projectStore.setCurrentProjectId(row.projectId)
  ElMessage.success(`已切换当前工作项目为：${row.projectName}`)
}

const goToImport = (row) => {
  projectStore.setCurrentProjectId(row.projectId)
  router.push('/loadsim/raw-import')
}

const goToPvStorage = (row) => {
  projectStore.setCurrentProjectId(row.projectId)
  router.push('/loadsim/pv-storage')
}

const goToSim8760 = (row) => {
  projectStore.setCurrentProjectId(row.projectId)
  router.push('/loadsim/simulation-8760')
}

const goToSummary = (projectId) => {
  router.push({
    path: '/loadsim/tree-summary',
    query: projectId ? { projectId: String(projectId) } : {}
  })
}

const openCreateDialog = (parentId = 0, nodeType = 'PROJECT') => {
  form.value = {
    projectId: null,
    parentId: parentId || 0,
    nodeType,
    orderNum: 0,
    projectName: '',
    projectCode: '',
    regionName: projectStore.rootGroupNode?.regionName || '乌拉特后旗',
    voltageLevel: nodeType === 'GROUP' ? '汇总目录' : '10kV',
    sceneType: 'GENERAL',
    defaultYear: 2026,
    remark: ''
  }
  dialogVisible.value = true
}

const openEditDialog = (row) => {
  form.value = {
    projectId: row.projectId,
    parentId: row.parentId ?? 0,
    nodeType: row.nodeType || 'PROJECT',
    orderNum: row.orderNum ?? 0,
    projectName: row.projectName,
    projectCode: row.projectCode,
    regionName: row.regionName,
    voltageLevel: row.voltageLevel,
    sceneType: row.sceneType || 'GENERAL',
    defaultYear: row.defaultYear || 2026,
    remark: row.remark || ''
  }
  dialogVisible.value = true
}

const submitForm = async () => {
  if (!form.value.projectName || !form.value.projectName.trim()) {
    ElMessage.warning('名称不能为空！')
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
      if (res.data?.projectId && res.data.nodeType !== 'GROUP') {
        projectStore.setCurrentProjectId(res.data.projectId)
      }
    }
    dialogVisible.value = false
    await projectStore.fetchProjects()
  } finally {
    saving.value = false
  }
}

const openBatchMoveDialog = () => {
  if (selectedRowIds.value.length === 0) return
  batchTargetParentId.value = defaultParentId.value || 0
  batchMoveVisible.value = true
}

const submitBatchMove = async () => {
  batchMoving.value = true
  try {
    const res = await projectApi.batchMove({
      projectIds: selectedRowIds.value,
      targetParentId: batchTargetParentId.value
    })
    ElMessage.success(res.msg || '批量调整分组成功！')
    batchMoveVisible.value = false
    selectedRowIds.value = []
    await projectStore.fetchProjects()
  } finally {
    batchMoving.value = false
  }
}

const handleDelete = (row) => {
  ElMessageBox.confirm(
    `确定要删除节点 [${row.projectName}] 及其关联负荷与测算数据吗？`,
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
      ElMessage.success('已删除节点')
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
.toolbar-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  font-weight: 600;
}
.node-name-cell {
  display: inline-flex;
  align-items: center;
}
:deep(.group-tree-row) {
  background-color: #f0f9ff !important;
}
</style>
