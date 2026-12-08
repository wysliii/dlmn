<template>
  <div class="login-portal">
    <!-- 首屏 LCP 背景实景图（高优先加载） -->
    <img
      class="portal-bg-img"
      :src="loginHeroBg"
      alt=""
      width="1376"
      height="768"
      fetchpriority="high"
      decoding="async"
      aria-hidden="true"
    />
    <!-- 深海蓝实景暗角遮罩 -->
    <div class="portal-scrim" aria-hidden="true"></div>

    <!-- 顶部极简眉栏 -->
    <header v-if="SHOW_ENTERPRISE_BRAND" class="portal-topbar">
      <span class="topbar-en">INNER MONGOLIA MENGKE NEW ENERGY</span>
    </header>
    <div v-else class="portal-topbar-spacer" aria-hidden="true"></div>

    <!-- 正中视觉焦点：高质感深蓝玻璃态登录窗口 -->
    <main class="portal-center">
      <div class="card-wrap">
        <!-- 皇家蓝环境光晕 -->
        <div class="card-ambient-glow" aria-hidden="true"></div>

        <div
          ref="cardRef"
          class="login-card"
          @mousemove="handleCardMouseMove"
        >
          <!-- 鼠标跟随局部微光聚光灯 -->
          <div class="card-spotlight" aria-hidden="true"></div>

          <!-- 左对齐企业头部 + 真实圆形 Logo -->
          <div class="card-header">
            <EnergyLogo v-if="SHOW_ENTERPRISE_BRAND" :size="48" glow />
            <div class="card-header-text">
              <div class="card-kicker">ACCOUNT SIGN IN</div>
              <h1 class="card-title">{{ SHOW_ENTERPRISE_BRAND ? '蒙科能碳智慧管理平台' : '能碳智慧管理平台' }}</h1>
              <p class="card-subtitle">请使用企业授权账号登录工作台</p>
            </div>
          </div>

          <el-form
            ref="formRef"
            :model="loginForm"
            :rules="rules"
            size="large"
            class="login-form"
            @submit.prevent="handleLogin"
          >
            <el-form-item prop="username">
              <label for="login-username" class="field-label">登录账号</label>
              <el-input
                id="login-username"
                v-model="loginForm.username"
                name="username"
                autocomplete="username"
                placeholder="请输入企业登录账号"
                clearable
              >
                <template #prefix>
                  <el-icon><User /></el-icon>
                </template>
              </el-input>
            </el-form-item>

            <el-form-item prop="password">
              <label for="login-password" class="field-label">登录密码</label>
              <el-input
                id="login-password"
                v-model="loginForm.password"
                name="password"
                type="password"
                autocomplete="current-password"
                show-password
                placeholder="请输入登录密码"
              >
                <template #prefix>
                  <el-icon><Lock /></el-icon>
                </template>
              </el-input>
            </el-form-item>

            <!-- 记住账号 & 忘记密码辅助行 -->
            <div class="form-utility-row">
              <label class="remember-label">
                <input v-model="rememberUsername" type="checkbox" class="custom-checkbox" />
                <span>记住登录账号</span>
              </label>
              <button type="button" class="forgot-btn" @click="handleForgotPwd">
                忘记密码？
              </button>
            </div>

            <div v-if="loginErrorNotice" class="login-security-notice" role="alert">
              <span class="notice-dot"></span>
              <span>{{ loginErrorNotice }}</span>
            </div>

            <el-form-item class="submit-row">
              <el-button
                type="primary"
                native-type="submit"
                :loading="loading"
                class="login-submit-btn"
              >
                {{ loading ? '正在安全验证...' : '登 录' }}
              </el-button>
            </el-form-item>
          </el-form>

          <!-- 卡片底部安全合规栏 -->
          <div class="card-footnote">
            <svg class="shield-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z" />
              <path d="M9 12l2 2 4-4" />
            </svg>
            <span>企业级 RBAC 权限管控 · 全链路操作日志审计</span>
          </div>
        </div>
      </div>
    </main>

    <!-- 底部居中版权栏 -->
    <footer v-if="SHOW_ENTERPRISE_BRAND" class="portal-footer">
      © 2026 内蒙古蒙科新能源 · 蒙科能碳数字化平台
    </footer>
    <div v-else class="portal-footer-spacer" aria-hidden="true"></div>
  </div>
</template>

<script setup>
import { defineAsyncComponent, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api/loadsim'
import { useAuthStore } from '@/store/authStore'
import { useProjectStore } from '@/store/projectStore'
import { resolveFirstPermittedPath } from '@/router'
import { SHOW_ENTERPRISE_BRAND } from '@/config/brand'
import {
  safeGetStorageItem,
  safeRemoveStorageItem,
  safeSetStorageItem
} from '@/utils/storageUtils'
import loginHeroBg from '@/assets/login-hero-bg.jpg'

const EnergyLogo = defineAsyncComponent(() => import('@/components/EnergyLogo.vue'))

const REMEMBER_USER_KEY = 'ry_loadsim_remember_username'

const router = useRouter()
const authStore = useAuthStore()
const projectStore = useProjectStore()

const cardRef = ref(null)
const formRef = ref(null)
const loading = ref(false)
const loginErrorNotice = ref('')
const savedUsername = safeGetStorageItem(REMEMBER_USER_KEY, '') || ''
const rememberUsername = ref(Boolean(savedUsername))

const loginForm = ref({
  username: savedUsername,
  password: ''
})

watch(
  () => [loginForm.value.username, loginForm.value.password],
  () => {
    if (loginErrorNotice.value) {
      loginErrorNotice.value = ''
    }
  }
)

const rules = {
  username: [{ required: true, message: '请输入登录账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入登录密码', trigger: 'blur' }]
}

const handleCardMouseMove = (e) => {
  if (!cardRef.value) return
  const rect = cardRef.value.getBoundingClientRect()
  cardRef.value.style.setProperty('--mx', `${e.clientX - rect.left}px`)
  cardRef.value.style.setProperty('--my', `${e.clientY - rect.top}px`)
}

const handleForgotPwd = () => {
  ElMessage.info('如需重置登录密码，请联系企业系统管理员处理')
}

const handleLogin = async () => {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    loading.value = true
    loginErrorNotice.value = ''
    try {
      const res = await authApi.login(loginForm.value)
      if (rememberUsername.value) {
        safeSetStorageItem(REMEMBER_USER_KEY, loginForm.value.username.trim(), { critical: true })
      } else {
        safeRemoveStorageItem(REMEMBER_USER_KEY)
      }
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
    } catch (err) {
      loginErrorNotice.value = err?.response?.data?.msg || err?.message || '登录验证失败，请核对账号密码'
    } finally {
      loading.value = false
    }
  })
}
</script>

<style scoped>
.login-portal {
  position: relative;
  width: 100vw;
  min-height: 100vh;
  overflow-x: hidden;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  background-color: #040d22;
  color: #f8fafc;
}

.portal-bg-img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: center 45%;
  pointer-events: none;
  user-select: none;
  z-index: 0;
}

.portal-scrim {
  position: absolute;
  inset: 0;
  z-index: 1;
  pointer-events: none;
  background:
    radial-gradient(circle at 50% 48%, rgba(6, 20, 48, 0.34) 0%, rgba(4, 12, 31, 0.72) 100%),
    linear-gradient(180deg, rgba(4, 12, 31, 0.72) 0%, rgba(6, 20, 48, 0.28) 38%, rgba(4, 12, 31, 0.82) 100%);
}

/* 顶部极简眉栏 */
.portal-topbar {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  padding: 26px 44px;
}

.topbar-en {
  font-size: 11px;
  font-weight: 500;
  letter-spacing: 2px;
  color: rgba(191, 219, 254, 0.74);
}

.portal-topbar-spacer {
  height: 44px;
}

/* 居中悬浮玻璃态登录窗口 */
.portal-center {
  position: relative;
  z-index: 2;
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px 24px;
  transform: translateY(-1.2vh);
}

.card-wrap {
  position: relative;
  width: 440px;
  max-width: 100%;
}

.card-ambient-glow {
  position: absolute;
  inset: -40px;
  z-index: 0;
  pointer-events: none;
  background: radial-gradient(
    circle at 50% 42%,
    rgba(37, 99, 235, 0.26) 0%,
    rgba(56, 189, 248, 0.09) 42%,
    transparent 72%
  );
  filter: blur(28px);
}

.login-card {
  position: relative;
  z-index: 1;
  width: 100%;
  padding: 36px 36px 26px;
  box-sizing: border-box;
  border-radius: 16px;
  background: rgba(11, 22, 44, 0.78);
  backdrop-filter: blur(28px) saturate(135%);
  -webkit-backdrop-filter: blur(28px) saturate(135%);
  border: 1px solid rgba(148, 163, 184, 0.14);
  box-shadow:
    0 28px 64px -16px rgba(2, 6, 18, 0.82),
    0 0 0 1px rgba(255, 255, 255, 0.03) inset,
    0 1px 0 0 rgba(147, 197, 253, 0.14) inset;
  overflow: hidden;
}

/* 顶部 1px 冰蓝流光亮边 */
.login-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 8%;
  right: 8%;
  height: 1px;
  background: linear-gradient(
    90deg,
    transparent 0%,
    rgba(56, 189, 248, 0.72) 35%,
    rgba(96, 165, 250, 0.95) 50%,
    rgba(37, 99, 235, 0.65) 65%,
    transparent 100%
  );
  pointer-events: none;
  z-index: 10;
}

/* 鼠标跟随局部微光聚光灯 */
.card-spotlight {
  position: absolute;
  inset: 0;
  pointer-events: none;
  z-index: 1;
  opacity: 0;
  transition: opacity 0.35s ease;
  background: radial-gradient(
    420px circle at var(--mx, 50%) var(--my, 50%),
    rgba(56, 189, 248, 0.085),
    transparent 65%
  );
}

.login-card:hover .card-spotlight {
  opacity: 1;
}

/* 卡片头部：左对齐企业结构 + Logo */
.card-header {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 26px;
}

.card-header-text {
  min-width: 0;
}

.card-kicker {
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.2em;
  color: #60a5fa;
  text-transform: uppercase;
  line-height: 1.2;
}

.card-title {
  margin: 5px 0 3px 0;
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 0.5px;
  color: #f8fafc;
  line-height: 1.3;
}

.card-subtitle {
  margin: 0;
  font-size: 12.5px;
  color: #94a3b8;
  line-height: 1.4;
}

/* 表单与深蓝凹陷输入框 */
.login-form {
  position: relative;
  z-index: 2;
}

.field-label {
  display: block;
  width: 100%;
  font-size: 12.5px;
  font-weight: 500;
  color: #cbd5e1;
  margin-bottom: 6px;
  line-height: 1.2;
}

.login-form :deep(.el-form-item) {
  margin-bottom: 16px;
}

.login-form :deep(.el-input__wrapper) {
  height: 44px;
  padding: 0 14px;
  border-radius: 10px;
  background-color: rgba(7, 15, 32, 0.78);
  box-shadow: 0 0 0 1px rgba(148, 163, 184, 0.24) inset;
  transition: box-shadow 0.2s ease, background-color 0.2s ease;
}

.login-form :deep(.el-input__wrapper:hover) {
  background-color: rgba(10, 22, 46, 0.88);
  box-shadow: 0 0 0 1px rgba(96, 165, 250, 0.42) inset;
}

.login-form :deep(.el-input__wrapper.is-focus) {
  background-color: rgba(10, 21, 43, 0.96);
  box-shadow:
    0 0 0 1px #3b82f6 inset,
    0 0 0 3px rgba(37, 99, 235, 0.24),
    0 0 18px -4px rgba(56, 189, 248, 0.3);
}

.login-form :deep(.el-form-item.is-error .el-input__wrapper) {
  box-shadow:
    0 0 0 1px #f87171 inset,
    0 0 0 3px rgba(248, 113, 113, 0.18);
}

.login-form :deep(.el-input__inner) {
  color: #f8fafc;
  caret-color: #60a5fa;
  font-size: 14px;
}

.login-form :deep(.el-input__inner::placeholder) {
  color: #8ea0b8;
}

.login-form :deep(.el-input__inner:-webkit-autofill),
.login-form :deep(.el-input__inner:-webkit-autofill:hover),
.login-form :deep(.el-input__inner:-webkit-autofill:focus) {
  -webkit-text-fill-color: #f8fafc;
  caret-color: #60a5fa;
  -webkit-box-shadow: 0 0 0px 1000px #0a152b inset;
  transition: background-color 5000s ease-in-out 0s;
}

.login-form :deep(.el-input__prefix),
.login-form :deep(.el-input__suffix),
.login-form :deep(.el-input__clear),
.login-form :deep(.el-input__password) {
  color: #94a3b8;
}

.login-form :deep(.el-input__clear:hover),
.login-form :deep(.el-input__password:hover) {
  color: #e2e8f0;
}

/* 辅助行：记住登录账号 + 忘记密码 */
.form-utility-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 2px;
  margin-bottom: 18px;
}

.remember-label {
  display: inline-flex;
  align-items: center;
  min-height: 36px;
  gap: 8px;
  cursor: pointer;
  user-select: none;
  font-size: 12.5px;
  color: #94a3b8;
  transition: color 0.18s ease;
}

.remember-label:hover {
  color: #cbd5e1;
}

.custom-checkbox {
  appearance: none;
  -webkit-appearance: none;
  width: 16px;
  height: 16px;
  margin: 0;
  border-radius: 5px;
  border: 1px solid rgba(148, 163, 184, 0.34);
  background: rgba(7, 15, 32, 0.8);
  cursor: pointer;
  display: grid;
  place-content: center;
  transition: all 0.18s ease;
  flex-shrink: 0;
}

.custom-checkbox:focus-visible,
.forgot-btn:focus-visible {
  outline: 2px solid #60a5fa;
  outline-offset: 2px;
  border-radius: 4px;
}

.custom-checkbox:hover {
  border-color: #60a5fa;
}

.custom-checkbox:checked {
  background: #2563eb;
  border-color: #3b82f6;
  box-shadow: 0 0 10px rgba(37, 99, 235, 0.45);
}

.custom-checkbox:checked::after {
  content: '';
  width: 9px;
  height: 5px;
  border-left: 1.8px solid #ffffff;
  border-bottom: 1.8px solid #ffffff;
  transform: rotate(-45deg) translate(0.5px, -1px);
}

.forgot-btn {
  display: inline-flex;
  align-items: center;
  min-height: 36px;
  border: none;
  background: transparent;
  padding: 0 2px;
  font-size: 12.5px;
  font-weight: 500;
  color: #60a5fa;
  cursor: pointer;
  transition: color 0.18s ease;
}

.forgot-btn:hover {
  color: #7dd3fc;
}

.login-security-notice {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 10px 12px;
  margin-bottom: 14px;
  border-radius: 10px;
  background: rgba(239, 68, 68, 0.14);
  border: 1px solid rgba(248, 113, 113, 0.36);
  color: #fecaca;
  font-size: 12.5px;
  line-height: 1.45;
}

.notice-dot {
  width: 7px;
  height: 7px;
  margin-top: 5px;
  border-radius: 50%;
  background: #f87171;
  flex-shrink: 0;
}

/* 扫光动效皇家蓝主按钮 */
.submit-row {
  margin-bottom: 0 !important;
}

.login-form :deep(.el-button.login-submit-btn) {
  position: relative;
  overflow: hidden;
  width: 100%;
  height: 44px;
  min-height: 44px;
  border: none;
  border-radius: 10px;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.16em;
  color: #ffffff;
  background: linear-gradient(135deg, #2563eb 0%, #1d4ed8 100%);
  box-shadow:
    0 1px 0 0 rgba(255, 255, 255, 0.24) inset,
    0 10px 24px -8px rgba(37, 99, 235, 0.65);
  transition: transform 0.18s ease, box-shadow 0.24s ease;
}

.login-form :deep(.el-button.login-submit-btn)::after {
  content: '';
  position: absolute;
  top: 0;
  left: -100%;
  width: 65%;
  height: 100%;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.24), transparent);
  transform: skewX(-24deg);
  transition: left 0.65s cubic-bezier(0.22, 1, 0.36, 1);
  pointer-events: none;
}

.login-form :deep(.el-button.login-submit-btn):hover:not(.is-disabled),
.login-form :deep(.el-button.login-submit-btn):focus:not(.is-disabled) {
  background: linear-gradient(135deg, #3b82f6 0%, #2563eb 100%);
  box-shadow:
    0 1px 0 0 rgba(255, 255, 255, 0.3) inset,
    0 14px 30px -6px rgba(59, 130, 246, 0.72);
  transform: translateY(-1px);
}

.login-form :deep(.el-button.login-submit-btn):hover:not(.is-disabled)::after {
  left: 145%;
}

.login-form :deep(.el-button.login-submit-btn):active:not(.is-disabled) {
  transform: translateY(0);
}

/* 卡片底部安全合规栏 */
.card-footnote {
  position: relative;
  z-index: 2;
  margin-top: 22px;
  padding-top: 16px;
  border-top: 1px solid rgba(148, 163, 184, 0.12);
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 11.5px;
  color: rgba(148, 163, 184, 0.9);
}

.shield-icon {
  width: 14px;
  height: 14px;
  color: #38bdf8;
  flex-shrink: 0;
}

/* 底部居中版权栏 */
.portal-footer {
  position: relative;
  z-index: 2;
  text-align: center;
  padding: 20px 24px;
  font-size: 12px;
  color: rgba(191, 219, 254, 0.64);
  letter-spacing: 0.4px;
}

.portal-footer-spacer {
  height: 44px;
}

@media (max-width: 640px) {
  .portal-topbar {
    padding: 20px 20px;
  }
  .topbar-en {
    display: none;
  }
  .portal-center {
    transform: none;
    padding: 16px;
  }
  .login-card {
    padding: 28px 22px 22px;
  }
  .login-card .card-header {
    flex-direction: row !important;
    align-items: center !important;
  }
  .remember-label,
  .forgot-btn {
    min-height: 44px;
    padding: 6px 2px;
  }
  .card-title {
    font-size: 18px;
  }
}
</style>
