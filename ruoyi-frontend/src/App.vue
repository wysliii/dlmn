<template>
  <!-- 登录页全屏渲染 -->
  <router-view v-if="route.path === '/login'" />

  <!-- 主管理后台布局 -->
  <el-container v-else class="ruoyi-layout">
    <!-- 深色左侧动态菜单栏（根据当前用户角色菜单权限动态渲染） -->
    <el-aside :width="isCollapse ? '64px' : '235px'" class="ruoyi-sidebar">
      <div class="sidebar-logo">
        <el-icon :size="24" color="#409EFF"><Lightning /></el-icon>
        <span v-show="!isCollapse" class="logo-title">蒙科能碳项目管理</span>
      </div>
      <el-menu
        :default-active="activeMenu"
        class="sidebar-menu"
        background-color="#304156"
        text-color="#bfcbd9"
        active-text-color="#409EFF"
        :collapse="isCollapse"
        router
      >
        <template v-for="menu in authStore.menus" :key="menu.menuId">
          <!-- 目录 M（含子菜单） -->
          <el-sub-menu v-if="menu.children && menu.children.length > 0" :index="menu.path || String(menu.menuId)">
            <template #title>
              <el-icon><component :is="menu.icon || 'Menu'" /></el-icon>
              <span>{{ menu.menuName }}</span>
            </template>
            <el-menu-item
              v-for="sub in menu.children"
              :key="sub.menuId"
              :index="sub.path"
            >
              <el-icon><component :is="sub.icon || 'Document'" /></el-icon>
              <template #title>{{ sub.menuName }}</template>
            </el-menu-item>
          </el-sub-menu>

          <!-- 一级菜单 C -->
          <el-menu-item v-else :index="menu.path">
            <el-icon><component :is="menu.icon || 'Menu'" /></el-icon>
            <template #title>{{ menu.menuName }}</template>
          </el-menu-item>
        </template>
      </el-menu>
    </el-aside>

    <!-- 右侧主内容区 -->
    <el-container>
      <el-header class="ruoyi-header" height="56px">
        <div class="header-left">
          <el-button link @click="isCollapse = !isCollapse">
            <el-icon :size="20">
              <Expand v-if="isCollapse" />
              <Fold v-else />
            </el-icon>
          </el-button>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item>蒙科能碳项目管理</el-breadcrumb-item>
            <el-breadcrumb-item>{{ currentTitle }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>

        <!-- 顶部全局当前项目树形切换器 + 用户菜单 -->
        <div class="header-right">
          <div v-if="authStore.hasPermi('loadsim:project:list')" class="project-switcher">
            <el-icon color="#409EFF"><FolderOpened /></el-icon>
            <span class="switcher-label">当前项目：</span>
            <el-tree-select
              :model-value="projectStore.currentProjectId"
              :data="headerTreeOptions"
              node-key="projectId"
              :props="treeSelectProps"
              default-expand-all
              filterable
              :filter-node-method="filterProjectTreeNode"
              placeholder="搜索或选择当前工作项目"
              size="default"
              style="width: 280px"
              @change="handleProjectChange"
            >
              <template #default="{ data }">
                <span class="tree-opt-node">
                  <el-tag
                    size="small"
                    :type="data.nodeType === 'GROUP' ? 'warning' : 'primary'"
                    effect="plain"
                    style="margin-right: 6px"
                  >
                    {{ data.nodeType === 'GROUP' ? '目录' : (data.voltageLevel || '10kV') }}
                  </el-tag>
                  <span>{{ data.projectName }}</span>
                  <el-tag
                    v-if="data.readOnlyNavGroup"
                    size="small"
                    type="info"
                    effect="plain"
                    style="margin-left: 6px"
                  >
                    只读目录
                  </el-tag>
                  <el-tag
                    v-else-if="data.hasStaleModules"
                    size="small"
                    type="danger"
                    effect="plain"
                    style="margin-left: 6px"
                  >
                    待重算
                  </el-tag>
                </span>
              </template>
            </el-tree-select>
            <el-button
              v-if="authStore.hasPermi('loadsim:project:add')"
              type="primary"
              plain
              size="small"
              @click="openQuickCreateDialog"
            >
              <el-icon><Plus /></el-icon> 新建项目
            </el-button>
          </div>

          <el-dropdown @command="handleUserCommand">
            <span class="user-dropdown">
              <el-icon><UserFilled /></el-icon>
              <span>{{ authStore.user?.nickName || authStore.user?.username || '用户' }}</span>
              <el-tag size="small" :type="authStore.roleKey === 'admin' ? 'danger' : 'info'">
                {{ authStore.user?.roleName || authStore.roleKey }}
              </el-tag>
              <el-icon><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="pwd">修改登录密码</el-dropdown-item>
                <el-dropdown-item divided command="logout">安全退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="ruoyi-main">
        <router-view v-if="projectStore.initialized" v-slot="{ Component }">
          <keep-alive :include="['ScadaCanvasView']">
            <component :is="Component" />
          </keep-alive>
        </router-view>
        <div v-else style="padding: 60px 20px; text-align: center; color: #909399;">
          正在加载当前项目工作空间与模块联动上下文...
        </div>
      </el-main>
    </el-container>

    <!-- 顶部快捷新建项目/分组弹窗 -->
    <el-dialog v-model="quickCreateDialogVisible" title="新建树形项目 / 分组节点" width="540px">
      <el-form :model="newProjForm" label-width="105px">
        <el-form-item label="节点类型">
          <el-radio-group v-model="newProjForm.nodeType">
            <el-radio-button label="PROJECT">具体测算项目</el-radio-button>
            <el-radio-button label="GROUP">区域/分组目录</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="上级分组">
          <el-tree-select
            v-model="newProjForm.parentId"
            :data="parentSelectOptions"
            node-key="projectId"
            :props="quickParentTreeProps"
            check-strictly
            default-expand-all
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item :label="newProjForm.nodeType === 'GROUP' ? '分组名称' : '项目名称'" required>
          <el-input v-model="newProjForm.projectName" placeholder="如：乌拉特后旗教育系统 / 第一中学" />
        </el-form-item>
        <el-form-item label="项目编码">
          <el-input v-model="newProjForm.projectCode" placeholder="选填，不填自动生成" />
        </el-form-item>
        <el-form-item label="所属区域/台区">
          <el-input v-model="newProjForm.regionName" placeholder="如：乌拉特后旗" />
        </el-form-item>
        <template v-if="newProjForm.nodeType !== 'GROUP'">
          <el-form-item label="电压等级">
            <el-select v-model="newProjForm.voltageLevel" style="width: 100%">
              <el-option label="0.4kV 低压台区" value="0.4kV" />
              <el-option label="10kV 配电线路/专变" value="10kV" />
              <el-option label="35kV 变电站" value="35kV" />
              <el-option label="110kV 变电站" value="110kV" />
              <el-option label="220kV 区域电网" value="220kV" />
            </el-select>
          </el-form-item>
          <el-form-item label="负荷场景画像">
            <el-select v-model="newProjForm.sceneType" style="width: 100%">
              <el-option label="通用综合负荷 (GENERAL)" value="GENERAL" />
              <el-option label="办公楼/政务建筑 (OFFICE)" value="OFFICE" />
              <el-option label="学校/高校园区 (SCHOOL)" value="SCHOOL" />
              <el-option label="医院/24小时连续 (HOSPITAL_24H)" value="HOSPITAL_24H" />
              <el-option label="北方电采暖建筑 (NORTH_HEATING)" value="NORTH_HEATING" />
            </el-select>
          </el-form-item>
          <el-form-item label="默认模拟年份">
            <el-input-number v-model="newProjForm.defaultYear" :min="2020" :max="2035" />
          </el-form-item>
        </template>
        <el-form-item label="同级排序">
          <el-input-number v-model="newProjForm.orderNum" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="备注说明">
          <el-input v-model="newProjForm.remark" type="textarea" :rows="2" placeholder="备注说明" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="quickCreateDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submitQuickCreate">创建</el-button>
      </template>
    </el-dialog>

    <!-- 修改个人密码弹窗 -->
    <el-dialog v-model="pwdDialogVisible" title="修改当前账号登录密码" width="420px">
      <el-form :model="pwdForm" label-width="85px">
        <el-form-item label="原密码" required>
          <el-input v-model="pwdForm.oldPassword" type="password" show-password placeholder="请输入原密码" />
        </el-form-item>
        <el-form-item label="新密码" required>
          <el-input v-model="pwdForm.newPassword" type="password" show-password placeholder="至少6位新密码" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitUpdatePwd">确认修改</el-button>
      </template>
    </el-dialog>
  </el-container>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { useMapConfigStore } from '@/store/mapConfigStore'
import { projectApi, authApi } from '@/api/loadsim'
import { resolveFirstPermittedPath } from '@/router'

const route = useRoute()
const router = useRouter()
const projectStore = useProjectStore()
const authStore = useAuthStore()
const mapConfigStore = useMapConfigStore()

const isCollapse = ref(false)
const activeMenu = computed(() => route.path)
const currentTitle = computed(() => route.meta?.title || '负荷项目管理')

const treeSelectProps = {
  label: 'projectName',
  children: 'children',
  value: 'projectId',
  disabled: (data) => data.nodeType === 'GROUP'
}

const headerTreeOptions = computed(() => {
  if (projectStore.projectTree && projectStore.projectTree.length > 0) {
    return projectStore.projectTree
  }
  return projectStore.projects || []
})

const parentSelectOptions = computed(() => [
  {
    projectId: 0,
    projectName: '顶级根节点 (0)',
    children: projectStore.projectTree || []
  }
])

const quickParentTreeProps = {
  label: 'projectName',
  children: 'children',
  value: 'projectId',
  disabled: (data) => data.projectId !== 0 && (data.nodeType !== 'GROUP' || Boolean(data.readOnlyNavGroup))
}

const filterProjectTreeNode = (value, data) => {
  if (!value) return true
  const kw = String(value).toLowerCase()
  return (
    String(data.projectName || '').toLowerCase().includes(kw) ||
    String(data.projectCode || '').toLowerCase().includes(kw) ||
    String(data.regionName || '').toLowerCase().includes(kw)
  )
}

const quickCreateDialogVisible = ref(false)
const creating = ref(false)
const createEmptyProjForm = () => {
  const writableGroup = projectStore.projects.find((p) => p.nodeType === 'GROUP' && !p.readOnlyNavGroup)
  return {
    parentId: writableGroup?.projectId || 0,
    nodeType: 'PROJECT',
    orderNum: 0,
    projectName: '',
    projectCode: '',
    regionName: projectStore.rootGroupNode?.regionName || '乌拉特后旗',
    voltageLevel: '10kV',
    sceneType: 'GENERAL',
    defaultYear: 2026,
    remark: ''
  }
}
const newProjForm = ref(createEmptyProjForm())

const openQuickCreateDialog = () => {
  newProjForm.value = createEmptyProjForm()
  quickCreateDialogVisible.value = true
}

const pwdDialogVisible = ref(false)
const pwdForm = ref({ oldPassword: '', newPassword: '' })

const handleProjectChange = (pid) => {
  if (!pid) return
  const target = projectStore.projects.find((p) => p.projectId === Number(pid))
  if (target && target.nodeType === 'GROUP') return
  projectStore.setCurrentProjectId(pid)
  const proj = projectStore.currentProject
  if (proj) {
    ElMessage.success(`已切换到项目：${proj.projectName}`)
  }
}

const submitQuickCreate = async () => {
  if (!newProjForm.value.projectName.trim()) {
    ElMessage.warning('请输入名称！')
    return
  }
  creating.value = true
  try {
    const res = await projectApi.create(newProjForm.value)
    ElMessage.success(res.msg)
    quickCreateDialogVisible.value = false
    const created = res.data
    newProjForm.value = createEmptyProjForm()
    await projectStore.fetchProjects()
    if (created?.projectId && created.nodeType !== 'GROUP') {
      projectStore.setCurrentProjectId(created.projectId)
    }
  } finally {
    creating.value = false
  }
}

const handleUserCommand = (cmd) => {
  if (cmd === 'pwd') {
    pwdForm.value = { oldPassword: '', newPassword: '' }
    pwdDialogVisible.value = true
  } else if (cmd === 'logout') {
    ElMessageBox.confirm('确认退出当前登录账号吗？', '安全提示', { type: 'warning' })
      .then(async () => {
        try {
          await authApi.logout()
        } catch (e) {
          // ignore
        }
        authStore.clearAuth()
        projectStore.resetStore()
        mapConfigStore.reset()
        ElMessage.success('已安全退出登录')
        router.push('/login')
      })
      .catch(() => {})
  }
}

const submitUpdatePwd = async () => {
  await authApi.updatePwd(pwdForm.value)
  ElMessage.success('密码修改成功！')
  pwdDialogVisible.value = false
}

let syncInFlight = null

const ensureSessionAndProjects = async () => {
  if (authStore.isLoggedIn && route.path !== '/login') {
    const needSync = !authStore.user || Date.now() - (authStore.lastSyncedAt || 0) > 15000
    if (needSync) {
      if (!syncInFlight) {
        syncInFlight = authApi
          .getInfo()
          .then((infoRes) => {
            authStore.setAuth(infoRes.data)
          })
          .catch(() => {
            // 401 handled by interceptor
          })
          .finally(() => {
            syncInFlight = null
          })
      }
      await syncInFlight
    }
    if (route.meta?.perm && !authStore.hasPermi(route.meta.perm)) {
      const fallback = resolveFirstPermittedPath(authStore)
      if (fallback) {
        router.replace(fallback)
      } else {
        authStore.clearAuth()
        router.replace('/login')
      }
      return
    }
    if (!projectStore.initialized) {
      if (authStore.hasPermi('loadsim:project:list')) {
        await projectStore.fetchProjects()
      } else {
        projectStore.markInitializedWithoutProjects()
      }
    }
  }
}

watch(
  () => route.path,
  () => {
    ensureSessionAndProjects()
  }
)

onMounted(async () => {
  await ensureSessionAndProjects()
})
</script>

<style>
html, body, #app {
  margin: 0;
  padding: 0;
  height: 100%;
  font-family: "Helvetica Neue", Helvetica, "PingFang SC", "Hiragino Sans GB", "Microsoft YaHei", Arial, sans-serif;
  background-color: #f0f2f5;
}
.ruoyi-layout {
  height: 100vh;
}
.ruoyi-sidebar {
  background-color: #304156;
  transition: width 0.25s;
  overflow-x: hidden;
  box-shadow: 2px 0 6px rgba(0, 21, 41, 0.35);
}
.sidebar-logo {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  background-color: #2b2f3a;
  color: #fff;
  font-weight: 600;
  font-size: 15px;
  white-space: nowrap;
}
.sidebar-menu {
  border-right: none !important;
}
.ruoyi-header {
  background: #fff;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
  box-shadow: 0 1px 4px rgba(0, 21, 41, 0.08);
}
.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}
.header-right {
  display: flex;
  align-items: center;
  gap: 16px;
  font-size: 13px;
  color: #606266;
}
.project-switcher {
  display: flex;
  align-items: center;
  gap: 8px;
  background: #f5f7fa;
  padding: 4px 12px;
  border-radius: 6px;
  border: 1px solid #e4e7ed;
}
.switcher-label {
  font-weight: 600;
  color: #303133;
}
.tree-opt-node {
  display: inline-flex;
  align-items: center;
}
.user-dropdown {
  display: flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  font-weight: 500;
  color: #303133;
}
.ruoyi-main {
  padding: 16px;
  overflow-y: auto;
}
.box-card {
  margin-bottom: 16px;
  border-radius: 6px;
}
</style>
