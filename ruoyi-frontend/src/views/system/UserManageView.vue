<template>
  <div>
    <el-card class="box-card" shadow="never">
      <div class="toolbar">
        <div>
          <h3 style="margin: 0 0 6px 0">系统用户与 RBAC 权限管理</h3>
          <span style="color: #606266; font-size: 13px">
            支持为不同人员分配 <strong>超级管理员 (admin)</strong>、<strong>负荷分析员 (operator)</strong>、<strong>只读访客 (viewer)</strong> 角色，防止越权修改或删除。
          </span>
        </div>
        <el-button v-if="authStore.hasPermi('system:user:add')" type="primary" @click="openCreateDialog">
          <el-icon><Plus /></el-icon> 新增用户
        </el-button>
      </div>
    </el-card>

    <el-card class="box-card" shadow="never">
      <el-table :data="users" border stripe size="default">
        <el-table-column prop="userId" label="ID" width="70" align="center" />
        <el-table-column prop="username" label="登录账号" width="140" align="center">
          <template #default="{ row }">
            <span style="font-weight: 600">{{ row.username }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="nickName" label="用户昵称" width="150" align="center" />
        <el-table-column prop="roleName" label="所属角色" width="150" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.roleKey === 'admin'" type="danger" effect="dark" size="small">{{ row.roleName }}</el-tag>
            <el-tag v-else-if="row.roleKey === 'operator'" type="primary" size="small">{{ row.roleName }}</el-tag>
            <el-tag v-else type="info" size="small">{{ row.roleName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === '0' ? 'success' : 'danger'" size="small">
              {{ row.status === '0' ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注说明" min-width="200" show-overflow-tooltip />
        <el-table-column prop="createTime" label="创建时间" width="175" align="center" />
        <el-table-column
          v-if="authStore.hasPermi(['system:user:edit', 'system:user:remove'])"
          label="操作"
          width="230"
          align="center"
          fixed="right"
        >
          <template #default="{ row }">
            <el-button
              v-if="authStore.hasPermi('system:user:edit')"
              type="primary"
              link
              size="small"
              @click="openEditDialog(row)"
            >
              编辑/角色
            </el-button>
            <el-button
              v-if="authStore.hasPermi('system:user:edit')"
              type="warning"
              link
              size="small"
              @click="handleResetPwd(row)"
            >
              重置密码
            </el-button>
            <el-button
              v-if="row.username !== 'admin' && authStore.hasPermi('system:user:remove')"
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

    <!-- 新增/编辑用户弹窗 -->
    <el-dialog v-model="dialogVisible" :title="form.userId ? '编辑用户与角色' : '新增系统用户'" width="480px">
      <el-form :model="form" label-width="95px">
        <el-form-item label="登录账号" required>
          <el-input v-model="form.username" :disabled="Boolean(form.userId)" placeholder="请输入登录账号" />
        </el-form-item>
        <el-form-item label="用户昵称" required>
          <el-input v-model="form.nickName" placeholder="请输入用户昵称" />
        </el-form-item>
        <el-form-item v-if="!form.userId" label="初始密码" required>
          <el-input v-model="form.password" type="password" show-password placeholder="至少6位密码" />
        </el-form-item>
        <el-form-item label="分配角色" required>
          <el-select v-model="form.roleKey" :disabled="form.username === 'admin'" style="width: 100%">
            <el-option v-for="r in roles" :key="r.roleKey" :label="`${r.roleName} (${r.roleKey})`" :value="r.roleKey" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="form.userId" label="账号状态">
          <el-radio-group v-model="form.status" :disabled="form.username === 'admin'">
            <el-radio label="0">正常</el-radio>
            <el-radio label="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" />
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
import { userApi } from '@/api/loadsim'
import { useAuthStore } from '@/store/authStore'

const authStore = useAuthStore()

const users = ref([])
const roles = ref([])
const dialogVisible = ref(false)
const saving = ref(false)

const form = ref({
  userId: null,
  username: '',
  nickName: '',
  password: '',
  roleKey: 'operator',
  status: '0',
  remark: ''
})

const fetchData = async () => {
  const [uRes, rRes] = await Promise.all([userApi.listUsers(), userApi.listRoles()])
  users.value = uRes.data || []
  roles.value = rRes.data || []
}

const openCreateDialog = () => {
  form.value = {
    userId: null,
    username: '',
    nickName: '',
    password: '',
    roleKey: 'operator',
    status: '0',
    remark: ''
  }
  dialogVisible.value = true
}

const openEditDialog = (row) => {
  form.value = { ...row }
  dialogVisible.value = true
}

const submitForm = async () => {
  saving.value = true
  try {
    if (form.value.userId) {
      await userApi.updateUser(form.value)
      ElMessage.success('用户信息更新成功！')
    } else {
      await userApi.createUser(form.value)
      ElMessage.success('新增用户成功！')
    }
    dialogVisible.value = false
    await fetchData()
  } finally {
    saving.value = false
  }
}

const handleResetPwd = (row) => {
  ElMessageBox.prompt(`请输入 [${row.username}] 的新密码（至少6位）`, '重置密码', {
    inputType: 'password',
    inputPattern: /^.{6,}$/,
    inputErrorMessage: '密码长度不能少于 6 位'
  })
    .then(async ({ value }) => {
      await userApi.resetPwd({ userId: row.userId, password: value })
      ElMessage.success('密码重置成功！')
    })
    .catch(() => {})
}

const handleDelete = (row) => {
  ElMessageBox.confirm(`确认删除用户 [${row.username}] 吗？`, '提示', { type: 'warning' })
    .then(async () => {
      await userApi.deleteUser(row.userId)
      ElMessage.success('已删除用户')
      await fetchData()
    })
    .catch(() => {})
}

onMounted(() => {
  fetchData()
})
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
</style>
