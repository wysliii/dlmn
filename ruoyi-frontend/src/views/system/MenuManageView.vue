<template>
  <div>
    <el-card class="box-card" shadow="never">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><Menu /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              系统菜单与按钮权限管理
              <el-tag size="small" type="primary" effect="plain">目录 M / 菜单 C / 按钮 F</el-tag>
            </h3>
            <p class="es-banner-desc">
              维护系统左侧动态菜单结构（目录 M / 菜单 C）与细粒度按钮权限标识（F），实时驱动权限树与导航栏展示。
            </p>
          </div>
        </div>
        <div class="es-banner-actions">
          <el-button v-if="authStore.hasPermi('system:menu:edit')" type="primary" @click="openCreateDialog(0)">
            <el-icon><Plus /></el-icon> 新增菜单
          </el-button>
        </div>
      </div>
    </el-card>

    <el-card class="box-card" shadow="never">
      <el-table
        :data="menuTree"
        row-key="menuId"
        default-expand-all
        border
        :tree-props="{ children: 'children' }"
        size="small"
      >
        <el-table-column prop="menuName" label="菜单名称" min-width="200" />
        <el-table-column prop="menuType" label="类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.menuType === 'M'" type="warning" size="small">目录</el-tag>
            <el-tag v-else-if="row.menuType === 'C'" type="primary" size="small">菜单</el-tag>
            <el-tag v-else type="info" size="small">按钮</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="orderNum" label="排序" width="70" align="center" />
        <el-table-column prop="perms" label="权限标识" min-width="180" />
        <el-table-column prop="path" label="路由地址" min-width="180" />
        <el-table-column prop="status" label="状态" width="80" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === '0' ? 'success' : 'danger'" size="small">
              {{ row.status === '0' ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column
          v-if="authStore.hasPermi(['system:menu:edit', 'system:menu:remove'])"
          label="操作"
          width="180"
          align="center"
          fixed="right"
        >
          <template #default="{ row }">
            <el-button
              v-if="authStore.hasPermi('system:menu:edit')"
              type="primary"
              link
              size="small"
              @click="openEditDialog(row)"
            >
              编辑
            </el-button>
            <el-button
              v-if="authStore.hasPermi('system:menu:edit')"
              type="success"
              link
              size="small"
              @click="openCreateDialog(row.menuId)"
            >
              新增子项
            </el-button>
            <el-button
              v-if="authStore.hasPermi('system:menu:remove')"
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

    <!-- 新增/编辑菜单弹窗 -->
    <el-dialog v-model="dialogVisible" :title="form.menuId ? '编辑菜单' : '新增菜单'" width="500px">
      <el-form :model="form" label-width="95px">
        <el-form-item label="上级菜单ID">
          <el-input-number v-model="form.parentId" :min="0" />
        </el-form-item>
        <el-form-item label="菜单类型">
          <el-radio-group v-model="form.menuType">
            <el-radio label="M">目录</el-radio>
            <el-radio label="C">菜单</el-radio>
            <el-radio label="F">按钮</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="菜单名称" required>
          <el-input v-model="form.menuName" />
        </el-form-item>
        <el-form-item label="显示排序">
          <el-input-number v-model="form.orderNum" :min="0" />
        </el-form-item>
        <el-form-item v-if="form.menuType !== 'F'" label="路由地址">
          <el-input v-model="form.path" placeholder="如：/loadsim/project-manage" />
        </el-form-item>
        <el-form-item v-if="form.menuType !== 'F'" label="图标名称">
          <el-input v-model="form.icon" placeholder="Element Plus 图标名，如：FolderOpened" />
        </el-form-item>
        <el-form-item label="权限标识">
          <el-input v-model="form.perms" placeholder="如：loadsim:project:add" />
        </el-form-item>
        <el-form-item label="菜单状态">
          <el-radio-group v-model="form.status">
            <el-radio label="0">正常</el-radio>
            <el-radio label="1">停用</el-radio>
          </el-radio-group>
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
import { ElMessage, ElMessageBox } from 'element-plus'
import { userApi, authApi } from '@/api/loadsim'
import { useAuthStore } from '@/store/authStore'

const authStore = useAuthStore()
const menuTree = ref([])
const dialogVisible = ref(false)
const saving = ref(false)

const form = ref({
  menuId: null,
  parentId: 0,
  menuName: '',
  menuType: 'C',
  orderNum: 1,
  path: '',
  icon: 'Menu',
  perms: '',
  status: '0',
  visible: '0'
})

const fetchMenuTree = async () => {
  const res = await userApi.getMenuTree()
  menuTree.value = res.data || []
}

const openCreateDialog = (parentId) => {
  form.value = {
    menuId: null,
    parentId,
    menuName: '',
    menuType: parentId === 0 ? 'M' : 'C',
    orderNum: 1,
    path: '',
    icon: 'Menu',
    perms: '',
    status: '0',
    visible: '0'
  }
  dialogVisible.value = true
}

const openEditDialog = (row) => {
  form.value = { ...row }
  dialogVisible.value = true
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
    await userApi.saveMenu(form.value)
    ElMessage.success('菜单保存成功！')
    dialogVisible.value = false
    await Promise.all([fetchMenuTree(), refreshCurrentSessionAuth()])
  } finally {
    saving.value = false
  }
}

const handleDelete = (row) => {
  ElMessageBox.confirm(`确认删除菜单 [${row.menuName}] 吗？`, '提示', { type: 'warning' })
    .then(async () => {
      await userApi.deleteMenu(row.menuId)
      ElMessage.success('已删除菜单')
      await Promise.all([fetchMenuTree(), refreshCurrentSessionAuth()])
    })
    .catch(() => {})
}

onMounted(() => {
  fetchMenuTree()
})
</script>

<style scoped>
</style>
