<template>
  <div class="login-container">
    <el-card class="login-card" shadow="always">
      <div class="login-header">
        <el-icon :size="38" color="#409EFF"><Lightning /></el-icon>
        <h2>蒙科能碳项目管理</h2>
        <p class="sub-title">电力负荷汇聚 · 8760小时高级时序模拟系统</p>
      </div>

      <el-form ref="formRef" :model="loginForm" :rules="rules" size="large" @keyup.enter="handleLogin">
        <el-form-item prop="username">
          <el-input v-model="loginForm.username" placeholder="请输入登录账号" clearable>
            <template #prefix>
              <el-icon><User /></el-icon>
            </template>
          </el-input>
        </el-form-item>

        <el-form-item prop="password">
          <el-input
            v-model="loginForm.password"
            type="password"
            show-password
            placeholder="请输入登录密码"
          >
            <template #prefix>
              <el-icon><Lock /></el-icon>
            </template>
          </el-input>
        </el-form-item>

        <el-form-item style="margin-top: 22px; margin-bottom: 6px">
          <el-button type="primary" :loading="loading" style="width: 100%" @click="handleLogin">
            {{ loading ? '安全认证中...' : '登 录' }}
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api/loadsim'
import { useAuthStore } from '@/store/authStore'
import { useProjectStore } from '@/store/projectStore'
import { resolveFirstPermittedPath } from '@/router'

const router = useRouter()
const authStore = useAuthStore()
const projectStore = useProjectStore()

const formRef = ref(null)
const loading = ref(false)
const loginForm = ref({
  username: '',
  password: ''
})

const rules = {
  username: [{ required: true, message: '请输入登录账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入登录密码', trigger: 'blur' }]
}

const handleLogin = async () => {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    loading.value = true
    try {
      const res = await authApi.login(loginForm.value)
      authStore.setAuth(res.data)
      const targetPath = resolveFirstPermittedPath(authStore)
      if (!targetPath) {
        authStore.clearAuth()
        ElMessage.error('当前账号未分配任何可用菜单权限或所属角色已停用，请联系管理员授权！')
        return
      }
      ElMessage.success(`欢迎回来，${res.data.user?.nickName || loginForm.value.username}！`)
      if (authStore.hasPermi('loadsim:project:list')) {
        await projectStore.fetchProjects()
      } else {
        projectStore.markInitializedWithoutProjects()
      }
      router.push(targetPath)
    } finally {
      loading.value = false
    }
  })
}
</script>

<style scoped>
.login-container {
  height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #1d2b44 0%, #2b446e 50%, #1c2c47 100%);
}
.login-card {
  width: 410px;
  border-radius: 10px;
  padding: 16px 18px;
}
.login-header {
  text-align: center;
  margin-bottom: 26px;
}
.login-header h2 {
  margin: 12px 0 6px 0;
  font-size: 22px;
  color: #303133;
  letter-spacing: 1px;
}
.sub-title {
  margin: 0;
  font-size: 13px;
  color: #909399;
}
</style>
