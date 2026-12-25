<template>
  <!-- 独立全屏页渲染（登录页、业主免登录收资分享页等） -->
  <router-view v-if="isStandalonePage" />

  <!-- 主管理后台布局 -->
  <el-container v-else :class="['ruoyi-layout', { 'is-full-bleed-route': Boolean(route.meta?.fullBleed) }]">
    <!-- Layer 0 · 固定极光氛围基底与微点阵（仅非全屏路由显示，为前景毛玻璃提供真实光影折射） -->
    <div v-if="!route.meta?.fullBleed" class="es-aurora-backdrop" aria-hidden="true"></div>
    <!-- 桌面端：深海墨蓝水晶玻璃左侧动态菜单栏（根据当前用户角色菜单权限动态渲染） -->
    <el-aside v-if="!isMobile && !isImmersiveRoute" :width="isCollapse ? '64px' : '260px'" class="ruoyi-sidebar">
      <div class="sidebar-logo" :class="{ 'is-collapsed': isCollapse }">
        <template v-if="SHOW_ENTERPRISE_BRAND">
          <EnergyLogo :size="32" glow />
          <div v-show="!isCollapse" class="logo-text-group">
            <span class="logo-title">蒙科新能源</span>
            <span class="logo-subtitle">MENGKE NEW ENERGY</span>
          </div>
        </template>
        <template v-else>
          <span class="sidebar-brand-mark" aria-hidden="true">
            <el-icon :size="17" color="#93c5fd"><Monitor /></el-icon>
          </span>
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
          text-color="#dbe7f6"
          active-text-color="#ffffff"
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

    <!-- 移动端 / 平板端及全画幅首页：抽屉式动态菜单栏 -->
    <el-drawer
      v-if="isMobile || isImmersiveRoute"
      v-model="mobileMenuVisible"
      direction="ltr"
      :with-header="false"
      size="264px"
      append-to-body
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
            <span class="sidebar-brand-mark" aria-hidden="true">
              <el-icon :size="17" color="#93c5fd"><Monitor /></el-icon>
            </span>
            <div class="logo-text-group">
              <span class="logo-title">能碳管理平台</span>
            </div>
          </template>
          <el-button class="mobile-drawer-close" text aria-label="关闭导航菜单" @click="mobileMenuVisible = false">
            <el-icon :size="18"><Close /></el-icon>
          </el-button>
        </div>

        <el-scrollbar class="sidebar-scroll">
          <el-menu
            :default-active="activeMenu"
            class="sidebar-menu"
            background-color="transparent"
            text-color="#dbe7f6"
            active-text-color="#ffffff"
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

        <div v-if="isImmersiveRoute" class="drawer-user-bar">
          <div class="drawer-user-meta">
            <span class="drawer-user-avatar">{{ userInitial }}</span>
            <div class="drawer-user-info">
              <span class="drawer-user-name">{{ authStore.user?.nickName || authStore.user?.username || '用户' }}</span>
              <span class="drawer-user-role">{{ authStore.user?.roleName || authStore.roleKey }}</span>
            </div>
          </div>
          <div class="drawer-user-actions">
            <button type="button" class="drawer-user-btn" @click="handleDrawerUserCommand('profile')">资料</button>
            <button type="button" class="drawer-user-btn" @click="handleDrawerUserCommand('license')">授权</button>
            <button type="button" class="drawer-user-btn" @click="handleDrawerUserCommand('pwd')">改密</button>
            <button type="button" class="drawer-user-btn is-danger" @click="handleDrawerUserCommand('logout')">退出</button>
          </div>
        </div>

        <div class="sidebar-footer">
          <span class="sidebar-status-dot"></span>
          <span>EMC · 8760 · SCADA</span>
        </div>
      </div>
    </el-drawer>

    <!-- 右侧主内容区 -->
    <el-container class="ruoyi-main-container">
      <el-header v-if="!isImmersiveRoute" class="ruoyi-header" :height="isPhone ? '52px' : '56px'">
        <div class="header-left">
          <el-button
            class="collapse-btn"
            text
            :aria-label="isMobile ? (mobileMenuVisible ? '关闭导航菜单' : '打开导航菜单') : (isCollapse ? '展开侧边栏' : '收起侧边栏')"
            @click="handleToggleSidebar"
          >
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
            <el-icon class="switcher-icon"><FolderOpened /></el-icon>
            <span class="switcher-label">当前项目</span>
            <el-tree-select
              :model-value="projectStore.currentProjectId"
              :data="headerTreeOptions"
              node-key="projectId"
              :props="treeSelectProps"
              default-expand-all
              filterable
              :filter-node-method="filterProjectTreeNode"
              placeholder="搜索或选择工作项目"
              size="small"
              class="header-project-select"
              style="width: 245px"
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
            <span class="user-dropdown" role="button" tabindex="0" aria-label="用户菜单">
              <span class="user-avatar-badge">{{ userInitial }}</span>
              <span class="user-name-text">{{ authStore.user?.nickName || authStore.user?.username || '用户' }}</span>
              <el-tag
                class="user-role-tag"
                size="small"
                :type="authStore.roleKey === 'admin' ? 'danger' : 'primary'"
                effect="light"
              >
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
                <el-dropdown-item command="license">系统授权信息</el-dropdown-item>
                <el-dropdown-item command="pwd">修改登录密码</el-dropdown-item>
                <el-dropdown-item divided command="logout">安全退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <!-- 移动端专属项目切换子栏（全画幅首页不占用地图空间） -->
      <div v-if="isMobile && !route.meta?.fullBleed && authStore.hasPermi('loadsim:project:list')" class="mobile-project-bar">
        <el-icon color="#1e40af" style="flex-shrink: 0"><FolderOpened /></el-icon>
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
          aria-label="新建项目"
          @click="openQuickCreateDialog"
        >
          <el-icon><Plus /></el-icon>
          <span v-if="!isPhone">新建项目</span>
        </el-button>
      </div>

      <el-alert
        v-if="licenseBanner"
        :type="licenseBanner.type"
        show-icon
        :closable="false"
        class="license-top-banner"
        style="border-radius: 0; flex-shrink: 0"
      >
        <template #title>
          <div class="license-banner-content">
            <span class="license-banner-text">{{ licenseBanner.title }}</span>
            <el-button
              size="small"
              :type="licenseBanner.type === 'error' ? 'danger' : 'warning'"
              plain
              class="license-banner-btn"
              @click="openLicenseDialog"
            >
              {{ authStore.hasRole('admin') ? '查看 / 续期' : '查看授权' }}
            </el-button>
          </div>
        </template>
      </el-alert>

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
              <el-option label="市政路灯照明 (MUNICIPAL_STREETLIGHT)" value="MUNICIPAL_STREETLIGHT" />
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

    <!-- 系统授权信息查看与在线续期弹窗 -->
    <LicenseInfoDialog v-model="licenseDialogVisible" @renewed="handleLicenseRenewed" />
  </el-container>
</template>

<script setup>
import { defineAsyncComponent, provide, ref, computed, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { useMapConfigStore } from '@/store/mapConfigStore'
import { useAiStore } from '@/store/aiStore'
import { projectApi, authApi, licenseApi } from '@/api/loadsim'
import { resolveFirstPermittedPath, resolveFirstWorkbenchPath } from '@/router'
import { SHOW_ENTERPRISE_BRAND } from '@/config/brand'
import SidebarMenuItem from '@/components/SidebarMenuItem.vue'
import LicenseInfoDialog from '@/components/LicenseInfoDialog.vue'
import { useViewport } from '@/composables/useViewport'

const EnergyLogo = defineAsyncComponent(() => import('@/components/EnergyLogo.vue'))

const route = useRoute()
const router = useRouter()
const projectStore = useProjectStore()
const authStore = useAuthStore()
const mapConfigStore = useMapConfigStore()
const aiStore = useAiStore()
const { isMobile, isPhone } = useViewport()

const isStandalonePage = computed(
  () => Boolean(route.meta?.standalone) || route.path === '/login' || route.path.startsWith('/survey-share/')
)
const isImmersiveRoute = computed(() => Boolean(route.meta?.fullBleed))
const lastWorkbenchPath = ref('')

const recordWorkbenchRoute = () => {
  if (!route.meta?.public && !route.meta?.fullBleed && route.path && route.path !== '/') {
    lastWorkbenchPath.value = route.path
  }
}

const resolveWorkbenchTarget = () => {
  if (lastWorkbenchPath.value) {
    const resolved = router.resolve(lastWorkbenchPath.value)
    const matched = resolved?.matched?.[resolved.matched.length - 1]
    if (
      matched &&
      !matched.meta?.public &&
      !matched.meta?.fullBleed &&
      (!matched.meta?.perm || authStore.hasPermi(matched.meta.perm))
    ) {
      return lastWorkbenchPath.value
    }
  }
  return resolveFirstWorkbenchPath(authStore)
}

const hasWorkbenchRoute = computed(() => Boolean(resolveWorkbenchTarget()))
const hasLastWorkbench = computed(() => Boolean(lastWorkbenchPath.value))

const licenseStatus = ref(null)
const licenseDialogVisible = ref(false)
const openLicenseDialog = () => {
  licenseDialogVisible.value = true
}
const handleLicenseRenewed = (nextStatus) => {
  licenseStatus.value = nextStatus || null
  aiStore.reset()
  aiStore.ensureLoaded(true)
}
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
const openNavDrawer = () => {
  mobileMenuVisible.value = true
}
const enterWorkbench = () => {
  const target = resolveWorkbenchTarget()
  if (target) {
    router.push(target)
  } else {
    mobileMenuVisible.value = true
  }
}
provide('appShellNav', {
  openNavDrawer,
  enterWorkbench,
  hasWorkbenchRoute,
  hasLastWorkbench
})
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
  } else if (cmd === 'license') {
    licenseDialogVisible.value = true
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
        lastWorkbenchPath.value = ''
        authStore.clearAuth()
        projectStore.resetStore()
        mapConfigStore.reset()
        ElMessage.success('已安全退出登录')
        router.push('/login')
      })
      .catch(() => {})
  }
}

const handleDrawerUserCommand = (cmd) => {
  mobileMenuVisible.value = false
  handleUserCommand(cmd)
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
  lastWorkbenchPath.value = ''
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
    lastWorkbenchPath.value = ''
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
      if (!authStore.isLoggedIn) {
        licenseStatus.value = null
        return
      }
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
    recordWorkbenchRoute()
    ensureSessionAndProjects()
  }
)

onMounted(async () => {
  recordWorkbenchRoute()
  await ensureSessionAndProjects()
})
</script>

<style>
html, body, #app {
  margin: 0;
  padding: 0;
  height: 100%;
  background-color: var(--es-canvas, #eef4fb);
}
.ruoyi-layout {
  position: relative;
  height: 100vh;
  padding: 12px;
  gap: 12px;
  box-sizing: border-box;
  overflow: hidden;
}
.ruoyi-layout.is-full-bleed-route {
  width: 100vw;
  height: 100vh;
  padding: 0;
  gap: 0;
  background: #040c1f;
}
.es-aurora-backdrop {
  position: fixed;
  inset: 0;
  z-index: 0;
  pointer-events: none;
  background:
    radial-gradient(circle at 12% 14%, rgba(56, 189, 248, 0.28) 0%, rgba(56, 189, 248, 0) 42%),
    radial-gradient(circle at 86% 12%, rgba(37, 99, 235, 0.22) 0%, rgba(37, 99, 235, 0) 44%),
    radial-gradient(circle at 78% 82%, rgba(16, 185, 129, 0.18) 0%, rgba(16, 185, 129, 0) 42%),
    radial-gradient(circle at 22% 84%, rgba(14, 165, 233, 0.16) 0%, rgba(14, 165, 233, 0) 40%),
    linear-gradient(145deg, #edf4fc 0%, #e7f0fb 48%, #edf7f5 100%);
}
.es-aurora-backdrop::after {
  content: '';
  position: absolute;
  inset: 0;
  background-image: radial-gradient(rgba(15, 23, 42, 0.06) 1px, transparent 1px);
  background-size: 28px 28px;
  opacity: 0.55;
}
.ruoyi-sidebar {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  background:
    radial-gradient(circle at 0% 0%, rgba(56, 189, 248, 0.14) 0%, rgba(56, 189, 248, 0) 46%),
    linear-gradient(175deg, var(--es-rail-bg, #0b162e) 0%, #0f1f40 55%, var(--es-rail-bg-end, #11264d) 100%);
  border: 1px solid rgba(148, 163, 184, 0.22);
  border-radius: 18px;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.18), inset 1px 0 0 rgba(255, 255, 255, 0.08), 0 16px 36px -12px rgba(9, 17, 32, 0.36);
  transition: width 0.22s cubic-bezier(0.22, 1, 0.36, 1);
  overflow: hidden;
}
.sidebar-logo {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: flex-start;
  padding: 0 16px;
  gap: 10px;
  flex-shrink: 0;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
  white-space: nowrap;
}
.sidebar-logo.is-collapsed {
  justify-content: center;
  padding: 0;
}
.sidebar-brand-mark {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: rgba(30, 64, 175, 0.36);
  border: 1px solid rgba(96, 165, 250, 0.28);
  flex-shrink: 0;
}
.logo-text-group {
  display: flex;
  flex-direction: column;
  line-height: 1.2;
}
.logo-title {
  color: #ffffff;
  font-weight: 700;
  font-size: 14.5px;
  letter-spacing: 0.3px;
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
  --el-menu-level-padding: 12px;
}
.sidebar-menu.el-menu--collapse {
  padding: 10px 4px;
}
.sidebar-menu .el-menu-item,
.sidebar-menu .el-sub-menu__title {
  border-radius: 9px;
  margin-bottom: 2px;
  height: 38px;
  line-height: 38px;
  font-size: 13.5px;
  font-weight: 500;
  letter-spacing: 0.01em;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  transition: background-color 0.16s cubic-bezier(0.22, 1, 0.36, 1),
              color 0.16s cubic-bezier(0.22, 1, 0.36, 1);
}
.sidebar-menu .el-icon {
  color: #93c5fd;
  transition: color 0.16s ease;
}
.sidebar-menu .el-menu-item:hover,
.sidebar-menu .el-sub-menu__title:hover {
  background-color: rgba(255, 255, 255, 0.1) !important;
  color: #ffffff !important;
}
.sidebar-menu .el-menu-item:hover .el-icon,
.sidebar-menu .el-sub-menu__title:hover .el-icon,
.sidebar-menu .el-menu-item.is-active .el-icon {
  color: #ffffff;
}
.sidebar-menu .el-sub-menu .el-menu {
  background-color: transparent !important;
  border-left: 1px solid rgba(148, 163, 184, 0.18);
  margin: 2px 0 4px 10px;
  padding: 2px 0 2px 2px;
}
.sidebar-menu .el-sub-menu .el-sub-menu .el-menu {
  background-color: transparent !important;
  border-left: 1px solid rgba(148, 163, 184, 0.14);
  margin: 2px 0 4px 6px;
  padding-left: 2px;
}
.sidebar-menu .el-sub-menu .el-sub-menu > .el-sub-menu__title {
  height: 35px;
  line-height: 35px;
  font-size: 13px;
}
.sidebar-menu .el-sub-menu .el-sub-menu .el-menu-item {
  height: 34px;
  line-height: 34px;
  font-size: 13px;
  padding-right: 10px;
  color: #cbd5e1;
}
.sidebar-popper-menu .el-menu {
  background-color: #0e1d3b !important;
  border: 1px solid rgba(148, 163, 184, 0.22);
}
.sidebar-popper-menu .el-menu-item,
.sidebar-popper-menu .el-sub-menu__title {
  color: #e2e8f0 !important;
}
.sidebar-popper-menu .el-menu-item:hover,
.sidebar-popper-menu .el-sub-menu__title:hover {
  background-color: rgba(255, 255, 255, 0.1) !important;
  color: #ffffff !important;
}
.sidebar-popper-menu .el-menu-item.is-active {
  color: #ffffff !important;
  background: linear-gradient(90deg, rgba(37, 99, 235, 0.88) 0%, rgba(14, 165, 233, 0.72) 100%) !important;
}
.sidebar-menu .el-menu-item.is-active {
  position: relative;
  background: linear-gradient(90deg, rgba(37, 99, 235, 0.88) 0%, rgba(14, 165, 233, 0.72) 100%) !important;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.28), 0 4px 12px -2px rgba(29, 78, 216, 0.45);
  color: #ffffff !important;
  font-weight: 600;
}
.sidebar-menu .el-menu-item.is-active::before {
  content: "";
  position: absolute;
  left: 0;
  top: 7px;
  bottom: 7px;
  width: 3px;
  border-radius: 3px;
  background-color: #7dd3fc;
}
.sidebar-footer {
  height: 34px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 11px;
  font-family: var(--es-font-mono, monospace);
  letter-spacing: 0.8px;
  color: #94a3b8;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
}
.sidebar-status-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #10b981;
}
.ruoyi-main-container {
  position: relative;
  min-width: 0;
  gap: 12px;
  background: transparent;
}
.ruoyi-layout.is-full-bleed-route .ruoyi-main-container {
  width: 100%;
  height: 100%;
  gap: 0;
}
/* Layer 1 · 浮岛冰晶毛玻璃顶栏 */
.ruoyi-header {
  --el-header-height: 58px;
  height: 58px;
  background: rgba(255, 255, 255, 0.68);
  backdrop-filter: blur(24px) saturate(185%);
  -webkit-backdrop-filter: blur(24px) saturate(185%);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
  border: 1px solid rgba(255, 255, 255, 0.84);
  border-radius: 16px;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.94), 0 10px 28px -10px rgba(15, 23, 42, 0.1);
  z-index: 10;
}
.ruoyi-header .el-breadcrumb {
  display: flex;
  align-items: center;
  flex-wrap: nowrap;
  white-space: nowrap;
  overflow: hidden;
  min-width: 0;
}
.ruoyi-header .el-breadcrumb__item {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
}
.ruoyi-header .el-breadcrumb__inner {
  color: #64748b;
  font-size: 13px;
}
.ruoyi-header .el-breadcrumb__separator {
  color: #cbd5e1;
}
.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: 1;
  min-width: 0;
  overflow: hidden;
}
.collapse-btn {
  width: 32px;
  height: 32px;
  padding: 0 !important;
  border-radius: 8px !important;
  color: #475569 !important;
  background: rgba(255, 255, 255, 0.88) !important;
  border: 1px solid #dbe4f0 !important;
}
.collapse-btn:hover,
.collapse-btn:focus-visible {
  color: #1d4ed8 !important;
  background: #eff6ff !important;
  border-color: #93c5fd !important;
}
.breadcrumb-current .el-breadcrumb__inner {
  font-weight: 600;
  color: #0f172a;
}
.header-right {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  color: #334155;
  flex-shrink: 0;
  white-space: nowrap;
}
/* 命令栏式项目切换器 */
.project-switcher {
  display: flex;
  align-items: center;
  gap: 8px;
  background: rgba(255, 255, 255, 0.56);
  padding: 3px 6px 3px 10px;
  border-radius: 11px;
  border: 1px solid rgba(255, 255, 255, 0.82);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.9);
}
.switcher-icon {
  color: var(--es-primary, #1e40af);
  font-size: 15px;
  flex-shrink: 0;
}
.switcher-label {
  font-size: 12px;
  font-weight: 600;
  color: #64748b;
  white-space: nowrap;
}
.header-project-select .el-select__wrapper {
  background: #ffffff;
  box-shadow: 0 0 0 1px #e2e8f0 inset;
}
.header-create-btn {
  background: #ffffff;
  border: 1px solid #cbd5e1;
  color: #1e293b;
  font-weight: 500;
}
.header-create-btn:hover {
  background: #eff6ff;
  border-color: #93c5fd;
  color: #1e40af;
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
  padding: 3px 10px 3px 5px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(255, 255, 255, 0.88);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.95), 0 2px 6px rgba(15, 23, 42, 0.05);
  font-weight: 500;
  color: #0b1730;
  transition: border-color 0.16s ease, background-color 0.16s ease, box-shadow 0.16s ease;
}
.user-dropdown:hover {
  border-color: rgba(59, 130, 246, 0.35);
  background: rgba(255, 255, 255, 0.92);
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
  background-color: var(--es-primary, #1e40af);
  flex-shrink: 0;
}
.user-name-text {
  font-weight: 600;
  font-size: 13px;
  color: #0f172a;
  white-space: nowrap;
}
.user-role-tag {
  font-weight: 500;
}
.user-arrow {
  color: #64748b;
  font-size: 12px;
}
.ruoyi-main {
  padding: 6px 4px 12px;
  overflow-y: auto;
  background: transparent;
}
.ruoyi-main.is-full-bleed {
  width: 100%;
  height: 100%;
  padding: 0 !important;
  overflow: hidden;
}
.ruoyi-layout.is-full-bleed-route .workspace-loading {
  height: 100%;
  background: #040c1f;
  color: #cbd5e1;
}
.ruoyi-layout.is-full-bleed-route .loading-energy-dot {
  background-color: #38bdf8;
}
body.gis-big-screen-mode .ruoyi-layout {
  padding: 0 !important;
  gap: 0 !important;
}
body.gis-big-screen-mode .ruoyi-main-container {
  gap: 0 !important;
}
body.gis-big-screen-mode .es-aurora-backdrop,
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
  color: var(--es-text-secondary, #64748b);
  font-size: 14px;
}
.loading-energy-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background-color: var(--es-primary, #1e40af);
}

/* ==================== 移动端 / 平板端与全画幅抽屉导航适配 ==================== */
.mobile-nav-drawer .el-drawer__body {
  padding: 0 !important;
  background: linear-gradient(175deg, var(--es-rail-bg, #0b162e) 0%, #0f1f40 55%, var(--es-rail-bg-end, #11264d) 100%) !important;
  overflow: hidden;
}
.drawer-user-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 12px;
  border-top: 1px solid rgba(148, 163, 184, 0.18);
  background: rgba(6, 15, 34, 0.56);
  flex-shrink: 0;
}
.license-top-banner .el-alert__content {
  flex: 1;
  width: 100%;
  min-width: 0;
}
.license-top-banner .el-alert__title {
  display: block;
  width: 100%;
}
.license-banner-content {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
}
.license-banner-text {
  flex: 1;
  min-width: 0;
  line-height: 1.45;
}
.license-banner-btn {
  flex-shrink: 0;
}
.drawer-user-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.drawer-user-avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  color: #ffffff;
  background: #1d4ed8;
  border: 1px solid rgba(96, 165, 250, 0.55);
  flex-shrink: 0;
}
.drawer-user-info {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.25;
}
.drawer-user-name {
  color: #f8fafc;
  font-size: 12.5px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.drawer-user-role {
  color: #93c5fd;
  font-size: 11px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.drawer-user-actions {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}
.drawer-user-btn {
  border: 1px solid rgba(148, 163, 184, 0.25);
  background: rgba(255, 255, 255, 0.06);
  color: #dbe7f6;
  border-radius: 6px;
  padding: 3px 7px;
  font-size: 11.5px;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, border-color 0.15s ease;
}
.drawer-user-btn:hover {
  background: rgba(37, 99, 235, 0.35);
  border-color: rgba(96, 165, 250, 0.6);
  color: #ffffff;
}
.drawer-user-btn.is-danger:hover {
  background: rgba(239, 68, 68, 0.28);
  border-color: rgba(248, 113, 113, 0.65);
  color: #fecaca;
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
  width: 32px;
  height: 32px;
  border-radius: 8px !important;
  color: #cbd5e1 !important;
  background: rgba(255, 255, 255, 0.06) !important;
  border: 1px solid rgba(148, 163, 184, 0.22) !important;
  padding: 0 !important;
}
.mobile-drawer-close:hover,
.mobile-drawer-close:focus-visible,
.mobile-drawer-close:active {
  color: #ffffff !important;
  background: rgba(239, 68, 68, 0.28) !important;
  border-color: rgba(248, 113, 113, 0.55) !important;
}
.mobile-header-title {
  color: #0f172a;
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
  padding: 8px 12px;
  background: #ffffff;
  border-bottom: 1px solid #e2e8f0;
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

@media (max-width: 1360px) {
  .switcher-label {
    display: none;
  }
  .header-project-select {
    width: 185px !important;
  }
}

@media (max-width: 1280px) {
  .ruoyi-header .el-breadcrumb__item:not(:last-child) {
    display: none;
  }
  .ruoyi-header .el-breadcrumb__item:last-child {
    overflow: hidden;
    text-overflow: ellipsis;
  }
}

@media (max-width: 1180px) {
  .user-role-tag {
    display: none;
  }
}

@media (max-width: 992px) {
  .ruoyi-layout {
    padding: 0;
    gap: 0;
  }
  .ruoyi-main-container {
    gap: 0;
  }
  .ruoyi-header {
    border-radius: 0;
    border-left: none;
    border-right: none;
    border-top: none;
    padding: 0 12px;
    padding-top: env(safe-area-inset-top);
  }
  .ruoyi-main {
    padding: 12px;
  }
  .collapse-btn {
    width: 36px;
    height: 36px;
  }
}

@media (max-width: 640px) {
  .license-banner-content {
    flex-direction: column;
    align-items: flex-start;
    gap: 8px;
  }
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
