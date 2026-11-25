<template>
  <div>
    <el-card class="box-card" shadow="never">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><UserFilled /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              角色与菜单权限管理
              <el-tag size="small" type="primary" effect="plain">共 {{ roles.length }} 个角色</el-tag>
            </h3>
            <p class="es-banner-desc">
              基于企业级 RBAC 权限体系：按角色精细配置 <strong>目录、菜单、按钮及项目数据访问范围</strong>，保存即刻生效。
            </p>
          </div>
        </div>
        <div class="es-banner-actions">
          <el-button v-if="authStore.hasPermi('system:role:edit')" type="primary" @click="openCreateDialog">
            <el-icon><Plus /></el-icon> 新增角色
          </el-button>
        </div>
      </div>
    </el-card>

    <el-card class="box-card" shadow="never">
      <el-table :data="roles" border stripe>
        <el-table-column prop="roleId" label="角色ID" width="80" align="center" />
        <el-table-column prop="roleName" label="角色名称" width="150" align="center">
          <template #default="{ row }">
            <span style="font-weight: 600">{{ row.roleName }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="roleKey" label="权限字符 (roleKey)" width="150" align="center">
          <template #default="{ row }">
            <el-tag :type="row.roleKey === 'admin' ? 'danger' : 'primary'" size="small">{{ row.roleKey }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="项目数据范围" width="145" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.dataScope === '2'" type="warning" size="small">
              指定项目 ({{ Array.isArray(row.projectIds) ? row.projectIds.length : 0 }})
            </el-tag>
            <el-tag v-else-if="row.dataScope === '3'" type="info" size="small">仅本人创建</el-tag>
            <el-tag v-else type="success" size="small">全部项目</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === '0' ? 'success' : 'danger'" size="small">
              {{ row.status === '0' ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="permissions" label="已授权权限标识" min-width="260" show-overflow-tooltip />
        <el-table-column prop="remark" label="备注" min-width="180" show-overflow-tooltip />
        <el-table-column label="操作" width="180" align="center" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.roleKey !== 'admin' && authStore.hasPermi('system:role:edit')"
              type="primary"
              link
              size="small"
              @click="openEditDialog(row)"
            >
              分配菜单权限
            </el-button>
            <el-tag v-else-if="row.roleKey === 'admin'" type="info" size="small">超级管理员默认全部</el-tag>
            <el-button
              v-if="row.roleKey !== 'admin' && authStore.hasPermi('system:role:remove')"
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

    <!-- 新增/编辑角色及菜单权限树弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="form.roleId ? '编辑角色与分配菜单权限' : '新增角色'"
      width="540px"
      @opened="syncTreeCheckedKeys"
    >
      <el-form :model="form" label-width="100px">
        <el-form-item label="角色名称" required>
          <el-input v-model="form.roleName" placeholder="如：项目审核员" />
        </el-form-item>
        <el-form-item label="权限字符" required>
          <el-input v-model="form.roleKey" :disabled="Boolean(form.roleId)" placeholder="如：auditor" />
        </el-form-item>
        <el-form-item label="角色状态">
          <el-radio-group v-model="form.status" :disabled="form.roleKey === 'admin'">
            <el-radio label="0">正常</el-radio>
            <el-radio label="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="项目数据范围">
          <el-radio-group v-model="form.dataScope">
            <el-radio label="1">全部项目</el-radio>
            <el-radio label="2">指定分组或单个子项目</el-radio>
            <el-radio label="3">仅本人创建</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="form.dataScope === '2'" label="项目范围树">
          <div class="tree-box" style="max-height: 220px">
            <el-tree
              ref="projectTreeRef"
              :data="projectStore.projectTree"
              show-checkbox
              node-key="projectId"
              default-expand-all
              check-strictly
              :props="{ label: 'projectName', children: 'children' }"
            >
              <template #default="{ data }">
                <span>
                  {{ data.projectName }}
                  <el-tag v-if="data.nodeType === 'GROUP'" size="small" type="warning" style="margin-left: 6px">目录</el-tag>
                  <el-tag v-else size="small" type="success" style="margin-left: 6px">子项目</el-tag>
                </span>
              </template>
            </el-tree>
          </div>
        </el-form-item>
        <el-form-item label="菜单权限树">
          <div class="tree-box">
            <el-tree
              ref="menuTreeRef"
              :data="menuTree"
              show-checkbox
              node-key="menuId"
              default-expand-all
              check-strictly
              :props="{ label: 'menuName', children: 'children' }"
            >
              <template #default="{ data }">
                <span>
                  {{ data.menuName }}
                  <el-tag v-if="data.menuType === 'M'" size="small" type="warning" style="margin-left: 6px">目录</el-tag>
                  <el-tag v-else-if="data.menuType === 'C'" size="small" type="primary" style="margin-left: 6px">菜单</el-tag>
                  <el-tag v-else size="small" type="info" style="margin-left: 6px">按钮: {{ data.perms }}</el-tag>
                </span>
              </template>
            </el-tree>
          </div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">保存角色权限</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { userApi, authApi } from '@/api/loadsim'
import { useAuthStore } from '@/store/authStore'
import { useProjectStore } from '@/store/projectStore'

const authStore = useAuthStore()
const projectStore = useProjectStore()
const roles = ref([])
const menuTree = ref([])
const dialogVisible = ref(false)
const saving = ref(false)
const menuTreeRef = ref(null)
const projectTreeRef = ref(null)
const pendingCheckedKeys = ref([])
const pendingProjectIds = ref([])

const form = ref({
  roleId: null,
  roleName: '',
  roleKey: '',
  dataScope: '1',
  status: '0',
  remark: ''
})

const fetchData = async () => {
  const [rRes, mRes] = await Promise.all([
    userApi.listRoles(),
    userApi.getMenuTree(),
    projectStore.fetchProjects().catch(() => [])
  ])
  roles.value = rRes.data || []
  menuTree.value = mRes.data || []
}

const syncTreeCheckedKeys = () => {
  nextTick(() => {
    menuTreeRef.value?.setCheckedKeys(pendingCheckedKeys.value || [])
    projectTreeRef.value?.setCheckedKeys(pendingProjectIds.value || [])
  })
}

const openCreateDialog = () => {
  form.value = { roleId: null, roleName: '', roleKey: '', dataScope: '1', status: '0', remark: '' }
  pendingCheckedKeys.value = []
  pendingProjectIds.value = []
  dialogVisible.value = true
  syncTreeCheckedKeys()
}

const openEditDialog = (row) => {
  form.value = { dataScope: '1', ...row }
  pendingCheckedKeys.value = Array.isArray(row.menuIds) ? [...row.menuIds] : []
  pendingProjectIds.value = Array.isArray(row.projectIds) ? [...row.projectIds] : []
  dialogVisible.value = true
  syncTreeCheckedKeys()
}

const refreshCurrentSessionAuth = async () => {
  try {
    const infoRes = await authApi.getInfo()
    authStore.setAuth(infoRes.data)
  } catch (_) {}
}

const submitForm = async () => {
  saving.value = true
  try {
    const checkedKeys = menuTreeRef.value?.getCheckedKeys() || []
    const checkedProjects = form.value.dataScope === '2'
      ? (projectTreeRef.value?.getCheckedKeys() || pendingProjectIds.value || [])
      : []
    await userApi.saveRole({
      ...form.value,
      menuIds: checkedKeys,
      projectIds: checkedProjects
    })
    ElMessage.success('角色、菜单与项目数据权限保存成功！')
    dialogVisible.value = false
    await Promise.all([fetchData(), refreshCurrentSessionAuth()])
  } finally {
    saving.value = false
  }
}

const handleDelete = (row) => {
  ElMessageBox.confirm(`确认删除角色 [${row.roleName}] 吗？`, '提示', { type: 'warning' })
    .then(async () => {
      await userApi.deleteRole(row.roleId)
      ElMessage.success('已删除角色')
      await fetchData()
    })
    .catch(() => {})
}

onMounted(() => {
  fetchData()
})
</script>

<style scoped>
.tree-box {
  width: 100%;
  max-height: 320px;
  overflow-y: auto;
  border: 1px solid var(--es-border);
  border-radius: 8px;
  padding: 8px 10px;
  background: var(--es-surface-sub);
}
</style>
