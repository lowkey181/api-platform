import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import { useUserStore } from '@/store/user'

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/Login.vue'),
    meta: { title: '登录' },
  },
  {
    path: '/register',
    name: 'Register',
    component: () => import('@/views/Register.vue'),
    meta: { title: '注册' },
  },
  {
    path: '/forgot-password',
    name: 'ForgotPassword',
    component: () => import('@/views/ForgotPassword.vue'),
    meta: { title: '找回密码' },
  },
  {
    path: '/',
    redirect: '/user/home',
  },
  {
    path: '/admin',
    component: () => import('@/layout/AdminLayout.vue'),
    meta: { requiresAuth: true, role: 'ADMIN' },
    children: [
      {
        path: 'dashboard',
        name: 'AdminDashboard',
        component: () => import('@/views/admin/Dashboard.vue'),
        meta: { title: '仪表盘' },
      },
      {
        path: 'agent',
        name: 'AdminAgent',
        component: () => import('@/views/admin/Agent.vue'),
        meta: { title: 'Agent分析' },
      },
      {
        path: 'agent-tools',
        name: 'AdminAgentTools',
        component: () => import('@/views/admin/AgentTools.vue'),
        meta: { title: '工具管理' },
      },
      {
        // 后台的「个人信息」：复用用户端组件，但挂在 AdminLayout 下，
        // 否则从后台点进去会整页换成用户端布局（侧边栏消失）。
        path: 'profile',
        name: 'AdminProfile',
        component: () => import('@/views/user/Profile.vue'),
        meta: { title: '个人信息' },
      },
      {
        path: 'users',
        name: 'AdminUsers',
        component: () => import('@/views/admin/Users.vue'),
        meta: { title: '用户管理' },
      },
      {
        path: 'orders',
        name: 'AdminOrders',
        component: () => import('@/views/admin/Orders.vue'),
        meta: { title: '交易管理' },
      },
      {
        path: 'apps',
        name: 'AdminApps',
        component: () => import('@/views/admin/Apps.vue'),
        meta: { title: '应用管理' },
      },
      {
        path: 'quota',
        name: 'AdminQuota',
        component: () => import('@/views/admin/Quota.vue'),
        meta: { title: '接口授权' },
      },
      {
        path: 'interfaces',
        name: 'AdminInterfaces',
        component: () => import('@/views/admin/Interfaces.vue'),
        meta: { title: '接口管理' },
      },
      {
        path: 'products',
        name: 'AdminProducts',
        component: () => import('@/views/admin/Products.vue'),
        meta: { title: '产品套餐' },
      },
      {
        path: 'params',
        name: 'AdminInterfaceParams',
        component: () => import('@/views/admin/InterfaceParams.vue'),
        meta: { title: '接口参数' },
      },
      {
        path: 'file-upload',
        name: 'AdminFileUpload',
        component: () => import('@/views/admin/FileUpload.vue'),
        meta: { title: '文件上传' },
      },
      {
        path: 'file-manage',
        name: 'AdminFileManage',
        component: () => import('@/views/admin/FileManage.vue'),
        meta: { title: '文件管理' },
      },
      {
        path: 'call-log',
        name: 'AdminCallLog',
        component: () => import('@/views/admin/CallLog.vue'),
        meta: { title: '调用日志' },
      },
      {
        path: 'availability',
        name: 'AdminAvailability',
        component: () => import('@/views/admin/Availability.vue'),
        meta: { title: '接口可用性' },
      },
      {
        path: 'gateway-config',
        name: 'AdminGatewayConfig',
        component: () => import('@/views/admin/GatewayConfig.vue'),
        meta: { title: '网关配置' },
      },
      {
        path: 'audit-log',
        name: 'AdminAuditLog',
        component: () => import('@/views/admin/AuditLog.vue'),
        meta: { title: '操作审计' },
      },
      {
        path: 'mq-replay',
        name: 'AdminMqReplay',
        component: () => import('@/views/admin/MqReplay.vue'),
        meta: { title: '日志队列' },
      },
    ],
  },
  {
    path: '/user',
    component: () => import('@/layout/UserLayout.vue'),
    meta: { requiresAuth: true },
    children: [
      {
        path: 'home',
        name: 'UserHome',
        component: () => import('@/views/user/Home.vue'),
        meta: { title: '主页' },
      },
      {
        path: 'agent',
        name: 'UserAgent',
        component: () => import('@/views/admin/Agent.vue'),
        meta: { title: 'Agent助手' },
      },
      {
        path: 'profile',
        name: 'UserProfile',
        component: () => import('@/views/user/Profile.vue'),
        meta: { title: '个人信息' },
      },
      {
        path: 'my-apps',
        name: 'UserApps',
        component: () => import('@/views/user/MyApps.vue'),
        meta: { title: '我的应用' },
      },
      {
        path: 'api-market',
        name: 'ApiMarket',
        component: () => import('@/views/user/ApiMarket.vue'),
        meta: { title: 'API市场' },
      },
      {
        path: 'my-orders',
        name: 'MyOrders',
        component: () => import('@/views/user/MyOrders.vue'),
        meta: { title: '我的订单' },
      },
      {
        // 支付宝支付完成后的同步跳转页。地址栏会带 out_trade_no 等参数，
        // 页面不信任这些参数，只拿订单号去服务端查单，结论以服务端为准。
        path: 'pay-success',
        name: 'PaySuccess',
        component: () => import('@/views/user/PaySuccess.vue'),
        meta: { title: '支付结果' },
      },
      {
        path: 'my-publish',
        name: 'MyPublish',
        component: () => import('@/views/user/MyPublish.vue'),
        meta: { title: '我的发布' },
      },
      {
        path: 'my-interfaces',
        name: 'MyInterfaces',
        component: () => import('@/views/user/MyInterfaces.vue'),
        meta: { title: '我的授权' },
      },
      {
        path: 'usage',
        name: 'UserUsage',
        component: () => import('@/views/user/UsageCenter.vue'),
        meta: { title: '我的调用' },
      },
      {
        path: 'interface-detail/:id',
        name: 'InterfaceDetail',
        component: () => import('@/views/user/InterfaceDetail.vue'),
        meta: { title: '接口详情' },
      },
      {
        path: 'publish-interface',
        name: 'PublishInterface',
        component: () => import('@/views/user/PublishInterface.vue'),
        meta: { title: '发布接口' },
      },
      {
        path: 'files',
        name: 'UserFileManage',
        component: () => import('@/views/user/FileManage.vue'),
        meta: { title: '文件中心' },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'NotFound',
    component: () => import('@/views/NotFound.vue'),
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

// 路由守卫
router.beforeEach((to, _from) => {
  const userStore = useUserStore()
  
  // 设置标题
  if (to.meta.title) {
    document.title = `${to.meta.title} - API 平台`
  }

  // 需要登录：带上原地址，登录后回到用户真正想去的那页
  if (to.meta.requiresAuth && !userStore.isLoggedIn) {
    return { name: 'Login', query: { redirect: to.fullPath } }
  }

  // 管理员权限检查：非管理员不能进后台，也不要把后台地址留在 redirect 里
  if (to.meta.role === 'ADMIN' && !userStore.isAdmin) {
    return { name: 'UserHome' }
  }

  // 已登录跳转到主页
  if ((to.name === 'Login' || to.name === 'Register') && userStore.isLoggedIn) {
    return { path: resolveRedirect(to.query.redirect, userStore.isAdmin) }
  }
})

/**
 * 只接受站内绝对路径，挡掉 //evil.com 这类开放重定向。
 * 后台地址对非管理员无效，统一回用户首页。
 */
const resolveRedirect = (redirect: unknown, isAdmin: boolean): string => {
  const value = typeof redirect === 'string' ? redirect : ''
  const isInternal = value.startsWith('/') && !value.startsWith('//')
  if (isInternal && !value.startsWith('/admin')) return value
  if (isInternal && value.startsWith('/admin')) return isAdmin ? value : '/user/home'
  return isAdmin ? '/admin/dashboard' : '/user/home'
}

export default router
