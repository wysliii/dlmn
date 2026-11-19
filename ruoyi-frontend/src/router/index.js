import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/LoginView.vue'),
    meta: { title: '系统登录', public: true }
  },
  {
    path: '/',
    redirect: '/loadsim/project-manage'
  },
  {
    path: '/loadsim/project-manage',
    name: 'ProjectManage',
    component: () => import('@/views/loadsim/ProjectManageView.vue'),
    meta: { title: '负荷项目管理', icon: 'FolderOpened' }
  },
  {
    path: '/loadsim/raw-import',
    name: 'RawImport',
    component: () => import('@/views/loadsim/RawImportView.vue'),
    meta: { title: '原始负荷导入管理', icon: 'Upload' }
  },
  {
    path: '/loadsim/aggregation',
    name: 'Aggregation',
    component: () => import('@/views/loadsim/AggregationView.vue'),
    meta: { title: '同一时刻负荷累加', icon: 'Histogram' }
  },
  {
    path: '/loadsim/data-quality',
    name: 'DataQuality',
    component: () => import('@/views/loadsim/DataQualityView.vue'),
    meta: { title: '数据质量检查', icon: 'WarnTriangleFilled' }
  },
  {
    path: '/loadsim/simulation-8760',
    name: 'Simulation8760',
    component: () => import('@/views/loadsim/Simulation8760View.vue'),
    meta: { title: '8760小时时序模拟', icon: 'TrendCharts' }
  },
  {
    path: '/loadsim/calendar-config',
    name: 'CalendarConfig',
    component: () => import('@/views/loadsim/CalendarConfigView.vue'),
    meta: { title: '工作日历与节假日', icon: 'Calendar' }
  },
  {
    path: '/loadsim/rooftop-pv',
    name: 'RooftopPvEvaluation',
    component: () => import('@/views/loadsim/RooftopPvEvaluationView.vue'),
    meta: { title: '混凝土屋面光伏评估', icon: 'Grid' }
  },
  {
    path: '/loadsim/pv-storage',
    name: 'PvStorageCalculation',
    component: () => import('@/views/loadsim/PvStorageCalculation.vue'),
    meta: { title: '光伏情况测算', icon: 'Sunny' }
  },
  {
    path: '/scada-canvas',
    name: 'ScadaCanvas',
    component: () => import('@/views/loadsim/ScadaCanvasView.vue'),
    meta: { title: '组态画布编辑与展示', icon: 'Cpu' }
  },
  {
    path: '/system/user',
    name: 'UserManage',
    component: () => import('@/views/system/UserManageView.vue'),
    meta: { title: '用户管理', icon: 'User' }
  },
  {
    path: '/system/role',
    name: 'RoleManage',
    component: () => import('@/views/system/RoleManageView.vue'),
    meta: { title: '角色管理', icon: 'UserFilled' }
  },
  {
    path: '/system/menu',
    name: 'MenuManage',
    component: () => import('@/views/system/MenuManageView.vue'),
    meta: { title: '菜单管理', icon: 'Menu' }
  },
  {
    path: '/system/loginlog',
    name: 'LoginLog',
    component: () => import('@/views/system/LoginLogView.vue'),
    meta: { title: '登录日志', icon: 'Key' }
  },
  {
    path: '/system/operlog',
    name: 'OperLog',
    component: () => import('@/views/system/OperLogView.vue'),
    meta: { title: '操作日志', icon: 'Tickets' }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

// 全局路由鉴权守卫：未登录自动拦截跳转至 /login
router.beforeEach((to, from, next) => {
  const token = localStorage.getItem('ry_loadsim_token')
  if (!to.meta?.public && !token) {
    next('/login')
  } else if (to.path === '/login' && token) {
    next('/loadsim/project-manage')
  } else {
    next()
  }
})

export default router
