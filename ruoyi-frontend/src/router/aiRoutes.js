/**
 * AI 智能中心独立路由表（在 router/index.js 中仅需 1 行展开引入）
 */
export const aiRoutes = [
  {
    path: '/ai/gateway',
    name: 'AiGatewayModel',
    component: () => import('@/views/ai/AiGatewayModelView.vue'),
    meta: { title: '网关与模型', icon: 'Connection', perm: 'ai:gateway:view' }
  },
  {
    path: '/ai/scenes',
    name: 'AiSceneManage',
    component: () => import('@/views/ai/AiSceneManageView.vue'),
    meta: { title: '场景与提示词', icon: 'Collection', perm: 'ai:scene:view' }
  },
  {
    path: '/ai/playground',
    name: 'AiPlayground',
    component: () => import('@/views/ai/AiPlaygroundView.vue'),
    meta: { title: '在线调测台', icon: 'ChatDotRound', perm: 'ai:playground:use' }
  },
  {
    path: '/ai/logs',
    name: 'AiCallLog',
    component: () => import('@/views/ai/AiCallLogView.vue'),
    meta: { title: '调用日志与统计', icon: 'DataLine', perm: 'ai:log:view' }
  }
]
