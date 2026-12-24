import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/store/authStore'
import { aiRoutes } from '@/router/aiRoutes'

const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/LoginView.vue'),
    meta: { title: '系统登录', public: true, standalone: true }
  },
  {
    path: '/survey-share/:token',
    name: 'PublicSurveyShare',
    component: () => import('@/views/loadsim/PublicSurveyFillView.vue'),
    meta: { title: '项目调研收资表（免登录填报）', public: true, standalone: true }
  },
  {
    path: '/streetlight-share/:token',
    name: 'PublicStreetlightField',
    component: () => import('@/views/loadsim/streetlight/StreetlightFieldMobileView.vue'),
    meta: { title: '路灯现场普查（微信扫码免登录）', public: true, standalone: true }
  },
  {
    path: '/',
    redirect: '/home'
  },
  {
    path: '/home',
    name: 'GisHome',
    component: () => import('@/views/home/HomeView.vue'),
    meta: {
      title: '全域地图首页',
      icon: 'Compass',
      perm: ['loadsim:home:view', 'loadsim:project:list'],
      fullBleed: true
    }
  },
  {
    path: '/loadsim/project-manage',
    name: 'ProjectManage',
    component: () => import('@/views/loadsim/ProjectManageView.vue'),
    meta: { title: '项目树形管理', icon: 'FolderOpened', perm: 'loadsim:project:list' }
  },
  {
    path: '/project/survey',
    name: 'ProjectSurvey',
    component: () => import('@/views/loadsim/ProjectSurveyView.vue'),
    meta: { title: '项目收资情况表', icon: 'DocumentChecked', perm: ['loadsim:survey:view', 'loadsim:project:list'] }
  },
  {
    path: '/loadsim/tree-summary',
    name: 'ProjectTreeSummary',
    component: () => import('@/views/loadsim/ProjectTreeSummaryView.vue'),
    meta: { title: '项目综合汇总与总表', icon: 'DataAnalysis', perm: 'loadsim:project:summary' }
  },
  {
    path: '/loadsim/calendar-config',
    name: 'CalendarConfig',
    component: () => import('@/views/loadsim/CalendarConfigView.vue'),
    meta: { title: '工作日历与节假日', icon: 'Calendar', perm: 'loadsim:calendar:list' }
  },
  {
    path: '/loadsim/raw-import',
    name: 'RawImport',
    component: () => import('@/views/loadsim/RawImportView.vue'),
    meta: { title: '电力负荷数据管理', icon: 'Upload', perm: 'loadsim:raw:list' }
  },
  {
    path: '/loadsim/aggregation',
    name: 'Aggregation',
    component: () => import('@/views/loadsim/AggregationView.vue'),
    meta: { title: '同一时刻负荷累加', icon: 'Histogram', perm: 'loadsim:agg:list' }
  },
  {
    path: '/loadsim/data-quality',
    name: 'DataQuality',
    component: () => import('@/views/loadsim/DataQualityView.vue'),
    meta: { title: '数据质量检查', icon: 'WarnTriangleFilled', perm: 'loadsim:quality:list' }
  },
  {
    path: '/loadsim/simulation-8760',
    name: 'Simulation8760',
    component: () => import('@/views/loadsim/Simulation8760View.vue'),
    meta: { title: '8760小时时序模拟', icon: 'TrendCharts', perm: 'loadsim:sim:list' }
  },
  {
    path: '/heatpump/heat-load',
    name: 'HeatLoadCalc',
    component: () => import('@/views/loadsim/heatload/HeatLoadCalcView.vue'),
    meta: { title: '供暖设计热负荷计算', icon: 'HotWater', perm: ['loadsim:heatload:view', 'loadsim:heatpump:view'] }
  },
  {
    path: '/heatpump/data-manage',
    name: 'HeatPumpDataManage',
    component: () => import('@/views/loadsim/HeatPumpDataManageView.vue'),
    meta: { title: '热泵负荷数据管理', icon: 'Upload', perm: ['loadsim:heatpump:view', 'loadsim:pvstorage:view'] }
  },
  {
    path: '/heatpump/strategy-calc',
    name: 'HeatPumpStrategy',
    component: () => import('@/views/loadsim/HeatPumpStrategyView.vue'),
    meta: { title: '热泵策略与电费测算', icon: 'SetUp', perm: ['loadsim:heatpump:view', 'loadsim:pvstorage:view'] }
  },
  {
    path: '/pv/baseline-data',
    name: 'PvBaselineDataManage',
    component: () => import('@/views/loadsim/PvBaselineDataManageView.vue'),
    meta: { title: '光伏出力数据管理', icon: 'Upload', perm: ['loadsim:pvdata:view', 'loadsim:pvstorage:view'] }
  },
  {
    path: '/pv/generation-estimate',
    name: 'PvGenerationEstimate',
    component: () => import('@/views/loadsim/PvGenerationEstimateView.vue'),
    meta: {
      title: '光伏发电量计算',
      icon: 'Sunny',
      perm: ['loadsim:pvestimate:view', 'loadsim:pvstorage:view', 'loadsim:rooftop:view']
    }
  },
  {
    path: '/loadsim/rooftop-pv',
    name: 'RooftopPvEvaluation',
    component: () => import('@/views/loadsim/RooftopPvEvaluationView.vue'),
    meta: { title: '屋面光伏排布评估', icon: 'Grid', perm: ['loadsim:rooftop:view', 'loadsim:pvstorage:view'] }
  },
  {
    path: '/loadsim/pv-storage',
    name: 'PvStorageCalculation',
    component: () => import('@/views/loadsim/PvStorageCalculation.vue'),
    meta: { title: '源网荷储联合测算', icon: 'Odometer', perm: 'loadsim:pvstorage:view' }
  },
  {
    path: '/retrofit/heatpump-calc',
    name: 'RetrofitHeatPumpCalc',
    component: () => import('@/views/loadsim/RetrofitWorkspaceView.vue'),
    meta: {
      title: '热泵选型与改造计算',
      icon: 'Cpu',
      retrofitType: 'HEATPUMP',
      perm: ['loadsim:retrofit:view', 'loadsim:heatpump:view', 'loadsim:pvstorage:view']
    }
  },
  {
    path: '/retrofit/water',
    name: 'RetrofitWaterCalc',
    component: () => import('@/views/loadsim/RetrofitWorkspaceView.vue'),
    meta: {
      title: '节水改造计算',
      icon: 'Pouring',
      retrofitType: 'WATER',
      perm: ['loadsim:retrofit:view', 'loadsim:survey:view']
    }
  },
  {
    path: '/retrofit/lighting',
    name: 'RetrofitLightingCalc',
    component: () => import('@/views/loadsim/RetrofitWorkspaceView.vue'),
    meta: {
      title: '照明改造计算',
      icon: 'Opportunity',
      retrofitType: 'LIGHTING',
      perm: ['loadsim:retrofit:view', 'loadsim:survey:view']
    }
  },
  {
    path: '/retrofit/other',
    name: 'RetrofitOtherCalc',
    component: () => import('@/views/loadsim/RetrofitWorkspaceView.vue'),
    meta: {
      title: '其他改造计算',
      icon: 'MagicStick',
      retrofitType: 'OTHER',
      perm: ['loadsim:retrofit:view', 'loadsim:survey:view']
    }
  },
  {
    path: '/streetlight/survey-manage',
    name: 'StreetlightSurveyManage',
    component: () => import('@/views/loadsim/streetlight/StreetlightSurveyManageView.vue'),
    meta: {
      title: '路灯普查与地图台账',
      icon: 'MapLocation',
      perm: 'loadsim:streetlight:view'
    }
  },
  {
    path: '/streetlight/dashboard',
    name: 'StreetlightDashboard',
    component: () => import('@/views/loadsim/streetlight/StreetlightDashboardView.vue'),
    meta: {
      title: '路灯普查统计与功率看板',
      icon: 'DataBoard',
      perm: 'loadsim:streetlight:view'
    }
  },
  {
    path: '/m/streetlight-field',
    name: 'MobileStreetlightField',
    component: () => import('@/views/loadsim/streetlight/StreetlightFieldMobileView.vue'),
    meta: {
      title: '路灯现场普查（手机端）',
      standalone: true,
      fullBleed: true,
      perm: ['loadsim:streetlight:view', 'loadsim:streetlight:edit']
    }
  },
  {
    path: '/scada-canvas',
    name: 'ScadaCanvas',
    component: () => import('@/views/loadsim/ScadaCanvasView.vue'),
    meta: { title: '组态画布编辑与展示', icon: 'Cpu', perm: 'loadsim:scada:view' }
  },
  ...aiRoutes,
  {
    path: '/ops/map-manage',
    name: 'MapManage',
    component: () => import('@/views/ops/MapManageView.vue'),
    meta: { title: '地图管理', icon: 'MapLocation', perm: 'ops:map:view' }
  },
  {
    path: '/ops/weather-param',
    name: 'WeatherParamManage',
    component: () => import('@/views/ops/WeatherParamManageView.vue'),
    meta: { title: '气象参数管理', icon: 'PartlyCloudy', perm: 'ops:weather:view' }
  },
  {
    path: '/system/user',
    name: 'UserManage',
    component: () => import('@/views/system/UserManageView.vue'),
    meta: { title: '用户管理', icon: 'User', perm: 'system:user:list' }
  },
  {
    path: '/system/role',
    name: 'RoleManage',
    component: () => import('@/views/system/RoleManageView.vue'),
    meta: { title: '角色管理', icon: 'UserFilled', perm: 'system:role:list' }
  },
  {
    path: '/system/menu',
    name: 'MenuManage',
    component: () => import('@/views/system/MenuManageView.vue'),
    meta: { title: '菜单管理', icon: 'Menu', perm: 'system:menu:list' }
  },
  {
    path: '/system/loginlog',
    name: 'LoginLog',
    component: () => import('@/views/system/LoginLogView.vue'),
    meta: { title: '登录日志', icon: 'Key', perm: 'system:loginlog:list' }
  },
  {
    path: '/system/operlog',
    name: 'OperLog',
    component: () => import('@/views/system/OperLogView.vue'),
    meta: { title: '操作日志', icon: 'Tickets', perm: 'system:operlog:list' }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

export function resolveFirstPermittedPath(authStore) {
  for (const r of routes) {
    if (
      !r.meta?.public &&
      !r.meta?.standalone &&
      r.path !== '/' &&
      (!r.meta?.perm || authStore.hasPermi(r.meta.perm))
    ) {
      return r.path
    }
  }
  return null
}

export function resolveFirstWorkbenchPath(authStore) {
  for (const r of routes) {
    if (
      !r.meta?.public &&
      !r.meta?.standalone &&
      !r.meta?.fullBleed &&
      r.path !== '/' &&
      (!r.meta?.perm || authStore.hasPermi(r.meta.perm))
    ) {
      return r.path
    }
  }
  return null
}

// 全局路由鉴权守卫：校验登录态与页面菜单权限
router.beforeEach((to, from, next) => {
  const token = localStorage.getItem('ry_loadsim_token')
  if (to.meta?.public) {
    if (to.path === '/login' && token) {
      const authStore = useAuthStore()
      const fallback = resolveFirstPermittedPath(authStore)
      if (fallback) {
        next(fallback)
      } else {
        authStore.clearAuth()
        next()
      }
      return
    }
    next()
    return
  }
  if (!token) {
    next('/login')
    return
  }
  const authStore = useAuthStore()
  if (to.meta?.perm && !authStore.hasPermi(to.meta.perm)) {
    const fallback = resolveFirstPermittedPath(authStore)
    if (fallback && fallback !== to.path) {
      if (from.path && from.path !== '/login' && from.path !== '/') {
        ElMessage.error('当前账号权限不足，无法访问该菜单页面！')
      }
      next(fallback)
    } else {
      ElMessage.error('当前账号未分配任何可用菜单权限，请联系管理员授权！')
      authStore.clearAuth()
      next('/login')
    }
    return
  }
  next()
})

export default router
