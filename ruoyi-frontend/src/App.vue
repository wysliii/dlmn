<template>
  <!-- 独立全屏页渲染（登录页、业主免登录收资分享页等） -->
  <router-view v-if="isStandalonePage" />

  <!-- 主管理后台布局 -->
  <el-container v-else class="ruoyi-layout">
    <!-- 桌面端：深空碳蓝左侧动态菜单栏（根据当前用户角色菜单权限动态渲染） -->
    <el-aside v-if="!isMobile" :width="isCollapse ? '68px' : '248px'" class="ruoyi-sidebar">
      <div class="sidebar-logo" :class="{ 'is-collapsed': isCollapse }">
        <template v-if="SHOW_ENTERPRISE_BRAND">
          <EnergyLogo :size="34" glow />
          <div v-show="!isCollapse" class="logo-text-group">
            <span class="logo-title">蒙科新能源</span>
            <span class="logo-subtitle">MENGKE NEW ENERGY</span>
          </div>
        </template>
        <template v-else>
          <el-icon :size="20" color="#60a5fa"><Monitor /></el-icon>
          <div v-show="!isCollapse" class="logo-text-group">
            <span class="logo-title">能碳管理平台</span>
          </div>
        </template>
      </div>

      <el-scrollbar class="sidebar-scroll">
        <el-menu
          :default-active="activeMenu"
          class="sidebar-menu"
          background-color="transparent"
          text-color="#94a3b8"
          active-text-color="#93c5fd"
          :collapse="isCollapse"
          router
        >
          <SidebarMenuItem
            v-for="menu in authStore.menus"
            :key="menu.menuId"
            :menu="menu"
          />
        </el-menu>
      </el-scrollbar>

      <div v-show="!isCollapse" class="sidebar-footer">
        <span class="sidebar-status-dot"></span>
        <span>EMC · 8760 · SCADA</span>
      </div>
    </el-aside>

    <!-- 移动端 / 平板端：抽屉式动态菜单栏 -->
    <el-drawer
      v-if="isMobile"
      v-model="mobileMenuVisible"
      direction="ltr"
      :with-header="false"
      size="264px"
      class="mobile-nav-drawer"
    >
      <div class="mobile-drawer-shell">
        <div class="sidebar-logo">
          <template v-if="SHOW_ENTERPRISE_BRAND">
            <EnergyLogo :size="34" glow />
            <div class="logo-text-group">
              <span class="logo-title">蒙科新能源</span>
              <span class="logo-subtitle">MENGKE NEW ENERGY</span>
            </div>
          </template>
          <template v-else>
            <el-icon :size="20" color="#60a5fa"><Monitor /></el-icon>
            <div class="logo-text-group">
              <span class="logo-title">能碳管理平台</span>
            </div>
          </template>
          <el-button class="mobile-drawer-close" text @click="mobileMenuVisible = false">
            <el-icon :size="18"><Close /></el-icon>
          </el-button>
        </div>

        <el-scrollbar class="sidebar-scroll">
          <el-menu
            :default-active="activeMenu"
            class="sidebar-menu"
            background-color="transparent"
            text-color="#94a3b8"
            active-text-color="#93c5fd"
            :collapse="false"
            router
            @select="mobileMenuVisible = false"
          >
            <SidebarMenuItem
              v-for="menu in authStore.menus"
              :key="menu.menuId"
              :menu="menu"
            />
          </el-menu>
        </el-scrollbar>

        <div class="sidebar-footer">
          <span class="sidebar-status-dot"></span>
          <span>EMC · 8760 · SCADA</span>
        </div>
      </div>
    </el-drawer>

    <!-- 右侧主内容区 -->
    <el-container class="ruoyi-main-container">
      <el-header class="ruoyi-header" :height="isPhone ? '52px' : '60px'">
        <div class="header-left">
          <el-button class="collapse-btn" text @click="handleToggleSidebar">
            <el-icon :size="18">
              <template v-if="isMobile">
                <Close v-if="mobileMenuVisible" />
                <Expand v-else />
              </template>
              <template v-else>
                <Expand v-if="isCollapse" />
                <Fold v-else />
              </template>
            </el-icon>
          </el-button>
          <span v-if="isPhone" class="mobile-header-title">{{ currentTitle }}</span>
          <el-breadcrumb v-else separator="/">
            <el-breadcrumb-item>{{ SHOW_ENTERPRISE_BRAND ? '蒙科新能源' : '能碳管理平台' }}</el-breadcrumb-item>
            <el-breadcrumb-item
              v-for="(item, idx) in breadcrumbTrail"
              :key="idx"
              :class="{ 'breadcrumb-current': idx === breadcrumbTrail.length - 1 }"
            >
              {{ item }}
            </el-breadcrumb-item>
          </el-breadcrumb>
        </div>

        <!-- 顶部全局当前项目树形切换器（桌面端内联） + 用户菜单 -->
        <div class="header-right">
          <div v-if="!isMobile && authStore.hasPermi('loadsim:project:list')" class="project-switcher">
            <el-icon color="#93c5fd"><FolderOpened /></el-icon>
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
              style="width: 270px"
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
              class="header-create-btn"
              size="small"
              @click="openQuickCreateDialog"
            >
              <el-icon><Plus /></el-icon> 新建项目
            </el-button>
          </div>

          <el-dropdown @command="handleUserCommand">
            <span class="user-dropdown">
              <span class="user-avatar-badge">{{ userInitial }}</span>
              <span class="user-name-text">{{ authStore.user?.nickName || authStore.user?.username || '用户' }}</span>
              <el-tag class="user-role-tag" size="small" :type="authStore.roleKey === 'admin' ? 'danger' : 'primary'" effect="dark">
                {{ authStore.user?.roleName || authStore.roleKey }}
              </el-tag>
              <el-icon class="user-arrow"><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-if="isMobile" disabled class="mobile-user-meta">
                  {{ authStore.user?.nickName || authStore.user?.username || '用户' }} · {{ authStore.user?.roleName || authStore.roleKey }}
                </el-dropdown-item>
                <el-dropdown-item :divided="isMobile" command="profile">个人资料</el-dropdown-item>
                <el-dropdown-item command="pwd">修改登录密码</el-dropdown-item>
                <el-dropdown-item divided command="logout">安全退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <!-- 移动端专属项目切换子栏（全画幅首页不占用地图空间） -->
      <div v-if="isMobile && !route.meta?.fullBleed && authStore.hasPermi('loadsim:project:list')" class="mobile-project-bar">
        <el-icon color="#93c5fd" style="flex-shrink: 0"><FolderOpened /></el-icon>
        <el-tree-select
          :model-value="projectStore.currentProjectId"
          :data="headerTreeOptions"
          node-key="projectId"
          :props="treeSelectProps"
          default-expand-all
          filterable
          :filter-node-method="filterProjectTreeNode"
          placeholder="选择当前工作项目"
          size="small"
          class="mobile-project-select"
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
          class="header-create-btn mobile-create-btn"
          size="small"
          @click="openQuickCreateDialog"
        >
          <el-icon><Plus /></el-icon>
          <span v-if="!isPhone">新建项目</span>
        </el-button>
      </div>

      <el-alert
        v-if="licenseBanner"
        :title="licenseBanner.title"
        :type="licenseBanner.type"
        show-icon
        :closable="false"
        style="border-radius: 0; flex-shrink: 0"
      />

      <el-main :class="['ruoyi-main', { 'is-full-bleed': Boolean(route.meta?.fullBleed) }]">
        <router-view v-if="projectStore.initialized" v-slot="{ Component }">
          <keep-alive :include="['ScadaCanvasView']">
            <component :is="Component" />
          </keep-alive>
        </router-view>
        <div v-else class="workspace-loading">
          <span class="loading-energy-dot"></span>
          <span>正在加载当前项目工作空间与模块联动上下文...</span>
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

    <!-- 个人资料弹窗 -->
    <el-dialog v-model="profileDialogVisible" title="个人资料维护" width="460px">
      <el-form :model="profileForm" label-width="85px">
        <el-form-item label="登录账号">
          <el-input :model-value="authStore.user?.username || ''" disabled />
        </el-form-item>
        <el-form-item label="用户昵称" required>
          <el-input v-model="profileForm.nickName" placeholder="请输入用户昵称" maxlength="64" />
        </el-form-item>
        <el-form-item label="所属部门">
          <el-input v-model="profileForm.department" placeholder="例如：综合能源部" maxlength="128" />
        </el-form-item>
        <el-form-item label="岗位职务">
          <el-input v-model="profileForm.postName" placeholder="例如：负荷分析工程师" maxlength="64" />
        </el-form-item>
        <el-form-item label="联系电话">
          <el-input v-model="profileForm.phone" placeholder="请输入联系电话" maxlength="24" />
        </el-form-item>
        <el-form-item label="电子邮箱">
          <el-input v-model="profileForm.email" placeholder="请输入电子邮箱" maxlength="128" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="profileDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingProfile" @click="submitUpdateProfile">保存资料</el-button>
      </template>
    </el-dialog>

    <!-- 修改个人密码弹窗（支持首次/重置强制改密锁定引导） -->
    <el-dialog
      v-model="pwdDialogVisible"
      :title="forcePwdMode ? '首次登录 / 密码安全升级（请修改初始密码）' : '修改当前账号登录密码'"
      width="450px"
      :close-on-click-modal="!forcePwdMode"
      :close-on-press-escape="!forcePwdMode"
      :show-close="!forcePwdMode"
    >
      <el-alert
        v-if="forcePwdMode"
        title="管理员要求您在继续使用系统前修改登录密码，修改成功后请使用新密码重新登录。"
        type="warning"
        show-icon
        :closable="false"
        style="margin-bottom: 14px"
      />
      <el-alert
        :title="`密码策略要求：${authStore.passwordRuleHint || '至少 6 位'}`"
        type="info"
        :closable="false"
        style="margin-bottom: 14px"
      />
      <el-form :model="pwdForm" label-width="90px">
        <el-form-item label="原密码" required>
          <el-input v-model="pwdForm.oldPassword" type="password" show-password placeholder="请输入原密码" />
        </el-form-item>
        <el-form-item label="新密码" required>
          <el-input v-model="pwdForm.newPassword" type="password" show-password placeholder="请输入新密码" />
        </el-form-item>
        <el-form-item label="确认新密码" required>
          <el-input v-model="pwdForm.confirmPassword" type="password" show-password placeholder="请再次输入新密码" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button v-if="forcePwdMode" type="danger" plain @click="performForceLogoutForPwd">退出登录</el-button>
        <el-button v-else @click="pwdDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingPwd" @click="submitUpdatePwd">确认修改</el-button>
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
import { projectApi, authApi, licenseApi } from '@/api/loadsim'
import { resolveFirstPermittedPath } from '@/router'
import { SHOW_ENTERPRISE_BRAND } from '@/config/brand'
import EnergyLogo from '@/components/EnergyLogo.vue'
import SidebarMenuItem from '@/components/SidebarMenuItem.vue'
import { useViewport } from '@/composables/useViewport'

const route = useRoute()
const router = useRouter()
const projectStore = useProjectStore()
const authStore = useAuthStore()
const mapConfigStore = useMapConfigStore()
const { isMobile, isPhone } = useViewport()

const isStandalonePage = computed(
  () => Boolean(route.meta?.standalone) || route.path === '/login' || route.path.startsWith('/survey-share/')
)

const licenseStatus = ref(null)
const licenseBanner = computed(() => {
  const st = licenseStatus.value
  if (!st || isStandalonePage.value || !authStore.isLoggedIn) return null
  if (st.inGrace) {
    return {
      type: 'error',
      title: `当前授权（${st.customer || '企业客户'}）已于 ${st.expireAt} 到期，正处于最后 ${st.graceRemainingDays ?? 0} 天宽限期，过期后核心测算功能将停止服务，请尽快联系厂商续期！`
    }
  }
  if (typeof st.remainingDays === 'number' && st.remainingDays <= 30) {
    return {
      type: 'warning',
      title: `授权到期提醒：当前企业授权（${st.customer || '企业客户'}）将于 ${st.expireAt} 到期（剩余 ${Math.max(0, st.remainingDays)} 天），请及时联系厂商续期。`
    }
  }
  return null
})

const fetchLicenseStatus = async () => {
  if (!authStore.isLoggedIn || isStandalonePage.value) {
    licenseStatus.value = null
    return
  }
  try {
    const res = await licenseApi.getStatus()
    licenseStatus.value = res?.data || null
  } catch (e) {
    // 忽略状态拉取瞬时异常
  }
}

const isCollapse = ref(false)
const mobileMenuVisible = ref(false)
const handleToggleSidebar = () => {
  if (isMobile.value) {
    mobileMenuVisible.value = !mobileMenuVisible.value
  } else {
    isCollapse.value = !isCollapse.value
  }
}
const activeMenu = computed(() => route.path)
const currentTitle = computed(() => route.meta?.title || '项目树形管理')

const findMenuPathTrail = (menus, targetPath, trail = []) => {
  if (!Array.isArray(menus)) return null
  for (const m of menus) {
    const nextTrail = [...trail, m.menuName]
    if (m.path && m.path === targetPath && (!m.children || m.children.length === 0)) {
      return nextTrail
    }
    if (Array.isArray(m.children) && m.children.length > 0) {
      const found = findMenuPathTrail(m.children, targetPath, nextTrail)
      if (found) return found
    }
  }
  return null
}

const breadcrumbTrail = computed(() => {
  const found = findMenuPathTrail(authStore.menus, route.path)
  if (found && found.length > 0) return found
  return [currentTitle.value]
})
const userInitial = computed(() => {
  const name = authStore.user?.nickName || authStore.user?.username || 'U'
  return String(name).trim().charAt(0).toUpperCase()
})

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
const forcePwdMode = ref(false)
const savingPwd = ref(false)
const pwdForm = ref({ oldPassword: '', newPassword: '', confirmPassword: '' })

const profileDialogVisible = ref(false)
const savingProfile = ref(false)
const profileForm = ref({
  nickName: '',
  department: '',
  postName: '',
  phone: '',
  email: ''
})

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
  if (cmd === 'profile') {
    const u = authStore.user || {}
    profileForm.value = {
      nickName: u.nickName || '',
      department: u.department || '',
      postName: u.postName || '',
      phone: u.phone || '',
      email: u.email || ''
    }
    profileDialogVisible.value = true
  } else if (cmd === 'pwd') {
    forcePwdMode.value = Boolean(authStore.mustChangePwd || authStore.user?.mustChangePwd === 1)
    pwdForm.value = { oldPassword: '', newPassword: '', confirmPassword: '' }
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

const submitUpdateProfile = async () => {
  if (!profileForm.value.nickName?.trim()) {
    ElMessage.warning('用户昵称不能为空！')
    return
  }
  savingProfile.value = true
  try {
    const res = await authApi.updateProfile(profileForm.value)
    if (res?.data) {
      authStore.updateUserProfileLocal(res.data)
    }
    ElMessage.success('个人资料更新成功！')
    profileDialogVisible.value = false
  } finally {
    savingProfile.value = false
  }
}

const performForceLogoutForPwd = async () => {
  try {
    await authApi.logout()
  } catch (e) {
    // ignore
  }
  pwdDialogVisible.value = false
  forcePwdMode.value = false
  authStore.clearAuth()
  projectStore.resetStore()
  mapConfigStore.reset()
  router.push('/login')
}

const submitUpdatePwd = async () => {
  if (!pwdForm.value.oldPassword || !pwdForm.value.newPassword) {
    ElMessage.warning('请输入原密码和新密码！')
    return
  }
  if (pwdForm.value.newPassword !== pwdForm.value.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致！')
    return
  }
  savingPwd.value = true
  try {
    await authApi.updatePwd({
      oldPassword: pwdForm.value.oldPassword,
      newPassword: pwdForm.value.newPassword
    })
    ElMessage.success('密码修改成功，请使用新密码重新登录！')
    pwdDialogVisible.value = false
    forcePwdMode.value = false
    authStore.clearAuth()
    projectStore.resetStore()
    mapConfigStore.reset()
    router.push('/login')
  } finally {
    savingPwd.value = false
  }
}

let syncInFlight = null

const ensureSessionAndProjects = async () => {
  if (authStore.isLoggedIn && !isStandalonePage.value) {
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
    if (authStore.mustChangePwd || authStore.user?.mustChangePwd === 1) {
      forcePwdMode.value = true
      pwdForm.value = { oldPassword: '', newPassword: '', confirmPassword: '' }
      pwdDialogVisible.value = true
    }
    if (!projectStore.initialized) {
      if (authStore.hasPermi('loadsim:project:list')) {
        await projectStore.fetchProjects()
      } else {
        projectStore.markInitializedWithoutProjects()
      }
    }
    await fetchLicenseStatus()
  } else {
    licenseStatus.value = null
  }
}

watch(
  () => route.path,
  () => {
    mobileMenuVisible.value = false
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
  background-color: var(--es-canvas, #eef3f8);
}
.ruoyi-layout {
  height: 100vh;
}
.ruoyi-sidebar {
  display: flex;
  flex-direction: column;
  background: linear-gradient(180deg, #06142e 0%, #0a1f47 55%, #071736 100%);
  border-right: 1px solid rgba(96, 165, 250, 0.16);
  transition: width 0.24s ease;
  overflow: hidden;
  box-shadow: 4px 0 22px rgba(4, 12, 31, 0.28);
}
.sidebar-logo {
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: flex-start;
  padding: 0 16px;
  gap: 11px;
  flex-shrink: 0;
  background: rgba(4, 12, 31, 0.68);
  border-bottom: 1px solid rgba(96, 165, 250, 0.16);
  white-space: nowrap;
}
.sidebar-logo.is-collapsed {
  justify-content: center;
  padding: 0;
}
.logo-text-group {
  display: flex;
  flex-direction: column;
  line-height: 1.2;
}
.logo-title {
  color: #f8fafc;
  font-weight: 700;
  font-size: 15px;
  letter-spacing: 0.6px;
}
.logo-subtitle {
  color: #60a5fa;
  font-size: 9.5px;
  font-weight: 600;
  letter-spacing: 1px;
  margin-top: 2px;
}
.sidebar-scroll {
  flex: 1;
  min-height: 0;
}
.sidebar-menu {
  border-right: none !important;
  padding: 10px 8px;
}
.sidebar-menu.el-menu--collapse {
  padding: 10px 4px;
}
.sidebar-menu .el-menu-item,
.sidebar-menu .el-sub-menu__title {
  border-radius: 8px;
  margin-bottom: 3px;
  height: 42px;
  line-height: 42px;
  transition: background-color 0.18s ease, color 0.18s ease;
}
.sidebar-menu .el-menu-item:hover,
.sidebar-menu .el-sub-menu__title:hover {
  background-color: rgba(59, 130, 246, 0.16) !important;
  color: #eff6ff !important;
}
.sidebar-menu .el-sub-menu .el-menu {
  background-color: rgba(4, 12, 31, 0.4) !important;
  border-radius: 8px;
  margin: 2px 0 4px;
  padding: 3px 0;
}
.sidebar-menu .el-sub-menu .el-sub-menu .el-menu {
  background-color: rgba(2, 8, 22, 0.55) !important;
  margin: 2px 4px 4px;
}
.sidebar-menu .el-sub-menu .el-sub-menu > .el-sub-menu__title {
  height: 38px;
  line-height: 38px;
  font-size: 13px;
}
.sidebar-menu .el-sub-menu .el-sub-menu .el-menu-item {
  height: 36px;
  line-height: 36px;
  font-size: 13px;
}
.sidebar-popper-menu .el-menu {
  background-color: #081838 !important;
  border: 1px solid rgba(96, 165, 250, 0.22);
}
.sidebar-popper-menu .el-menu-item,
.sidebar-popper-menu .el-sub-menu__title {
  color: #cbd5e1 !important;
}
.sidebar-popper-menu .el-menu-item:hover,
.sidebar-popper-menu .el-sub-menu__title:hover {
  background-color: rgba(59, 130, 246, 0.22) !important;
  color: #ffffff !important;
}
.sidebar-popper-menu .el-menu-item.is-active {
  color: #93c5fd !important;
  background-color: rgba(29, 78, 216, 0.36) !important;
}
.sidebar-menu .el-menu-item.is-active {
  position: relative;
  background: linear-gradient(90deg, rgba(29, 78, 216, 0.36) 0%, rgba(59, 130, 246, 0.18) 100%) !important;
  color: #93c5fd !important;
  font-weight: 600;
}
.sidebar-menu .el-menu-item.is-active::before {
  content: "";
  position: absolute;
  left: 0;
  top: 8px;
  bottom: 8px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: linear-gradient(180deg, #60a5fa 0%, #3b82f6 100%);
  box-shadow: 0 0 8px rgba(96, 165, 250, 0.85);
}
.sidebar-footer {
  height: 36px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 11px;
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  letter-spacing: 0.8px;
  color: #93c5fd;
  background: rgba(4, 12, 31, 0.56);
  border-top: 1px solid rgba(96, 165, 250, 0.14);
}
.sidebar-status-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #60a5fa;
  box-shadow: 0 0 8px rgba(96, 165, 250, 0.9);
}
.ruoyi-main-container {
  min-width: 0;
  background-color: var(--es-canvas, #e6edf7);
}
.ruoyi-header {
  background: linear-gradient(90deg, #081a3a 0%, #0d2a5c 58%, #103574 100%);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
  border-bottom: 1px solid rgba(96, 165, 250, 0.24);
  box-shadow: 0 4px 16px rgba(6, 20, 46, 0.18);
}
.ruoyi-header :deep(.el-breadcrumb__inner) {
  color: #93c5fd;
}
.ruoyi-header :deep(.el-breadcrumb__separator) {
  color: #60a5fa;
}
.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}
.collapse-btn {
  width: 32px;
  height: 32px;
  padding: 0;
  border-radius: 8px;
  color: #eff6ff;
  background: rgba(255, 255, 255, 0.1);
  border: 1px solid rgba(147, 197, 253, 0.24);
}
.collapse-btn:hover {
  color: #ffffff;
  background: rgba(59, 130, 246, 0.3);
  border-color: rgba(147, 197, 253, 0.45);
}
.breadcrumb-current :deep(.el-breadcrumb__inner) {
  font-weight: 600;
  color: #ffffff;
}
.header-right {
  display: flex;
  align-items: center;
  gap: 14px;
  font-size: 13px;
  color: #dbeafe;
}
.project-switcher {
  display: flex;
  align-items: center;
  gap: 8px;
  background: rgba(255, 255, 255, 0.09);
  padding: 4px 10px 4px 12px;
  border-radius: 10px;
  border: 1px solid rgba(147, 197, 253, 0.24);
}
.switcher-label {
  font-weight: 600;
  color: #e2e8f0;
  white-space: nowrap;
}
.header-create-btn {
  background: rgba(37, 99, 235, 0.35);
  border: 1px solid rgba(147, 197, 253, 0.42);
  color: #eff6ff;
}
.header-create-btn:hover {
  background: rgba(59, 130, 246, 0.55);
  border-color: #93c5fd;
  color: #ffffff;
}
.tree-opt-node {
  display: inline-flex;
  align-items: center;
}
.user-dropdown {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  padding: 4px 10px 4px 6px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.1);
  border: 1px solid rgba(147, 197, 253, 0.26);
  font-weight: 500;
  color: #ffffff;
  transition: border-color 0.18s ease, background-color 0.18s ease;
}
.user-dropdown:hover {
  border-color: rgba(147, 197, 253, 0.55);
  background: rgba(59, 130, 246, 0.28);
}
.user-avatar-badge {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  color: #ffffff;
  background: linear-gradient(135deg, #1d4ed8 0%, #3b82f6 100%);
  box-shadow: 0 0 8px rgba(59, 130, 246, 0.45);
}
.user-name-text {
  font-weight: 600;
  color: #ffffff;
}
.user-arrow {
  color: #bfdbfe;
  font-size: 12px;
}
.ruoyi-main {
  padding: 16px;
  overflow-y: auto;
  background-color: var(--es-canvas, #e6edf7);
}
.ruoyi-main.is-full-bleed {
  padding: 0 !important;
  overflow: hidden;
}
body.gis-big-screen-mode .ruoyi-sidebar,
body.gis-big-screen-mode .ruoyi-header,
body.gis-big-screen-mode .mobile-project-bar {
  display: none !important;
}
body.gis-big-screen-mode .ruoyi-main-container,
body.gis-big-screen-mode .ruoyi-main.is-full-bleed {
  width: 100vw !important;
  height: 100vh !important;
}
.workspace-loading {
  padding: 72px 20px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--es-text-secondary, #52678e);
  font-size: 14px;
}
.loading-energy-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: linear-gradient(135deg, #1e3a8a 0%, #3b82f6 100%);
  box-shadow: 0 0 10px rgba(37, 99, 235, 0.65);
}

/* ==================== 移动端 / 平板端 H5 布局适配 ==================== */
.mobile-nav-drawer .el-drawer__body {
  padding: 0 !important;
  background: linear-gradient(180deg, #06142e 0%, #0a1f47 55%, #071736 100%) !important;
  overflow: hidden;
}
.mobile-drawer-shell {
  height: 100%;
  display: flex;
  flex-direction: column;
  padding-bottom: env(safe-area-inset-bottom);
}
.mobile-drawer-shell .sidebar-menu .el-menu-item,
.mobile-drawer-shell .sidebar-menu .el-sub-menu__title {
  height: 44px;
  line-height: 44px;
}
.mobile-drawer-close {
  margin-left: auto;
  color: #bfdbfe !important;
  padding: 4px !important;
}
.mobile-header-title {
  color: #ffffff;
  font-size: 15px;
  font-weight: 700;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  flex: 1;
  min-width: 0;
}
.mobile-project-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 12px;
  background: linear-gradient(90deg, #0b2452 0%, #10326e 100%);
  border-bottom: 1px solid rgba(96, 165, 250, 0.22);
  flex-shrink: 0;
}
.mobile-project-select {
  flex: 1;
  min-width: 0;
}
.mobile-create-btn {
  flex-shrink: 0;
  padding: 5px 10px;
}

@media (max-width: 992px) {
  .ruoyi-header {
    padding: 0 12px;
    padding-top: env(safe-area-inset-top);
  }
  .collapse-btn {
    width: 36px;
    height: 36px;
  }
}

@media (max-width: 640px) {
  .header-left {
    flex: 1;
    min-width: 0;
    gap: 8px;
  }
  .header-right {
    gap: 8px;
    flex-shrink: 0;
  }
  .user-dropdown {
    padding: 3px 8px 3px 4px;
    gap: 4px;
  }
  .user-name-text,
  .user-role-tag {
    display: none;
  }
}
</style>
