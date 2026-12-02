<template>
  <el-container class="admin-layout">
    <el-aside :width="asideWidth" class="admin-aside" :class="{ 'is-collapsed': collapsed }">
      <div class="admin-brand"><span class="brand-mark">API</span><span v-if="!collapsed">管理后台</span></div>
      <el-menu :default-active="activeMenu" router class="admin-menu" :collapse="collapsed" collapse-transition>
        <el-menu-item index="/admin/dashboard"><el-icon><Odometer /></el-icon><span>工作台</span></el-menu-item>
        <el-sub-menu index="agent-management">
          <template #title><el-icon><MagicStick /></el-icon><span>Agent</span></template>
          <el-menu-item index="/admin/agent">Agent分析</el-menu-item>
          <el-menu-item index="/admin/agent-tools">工具管理</el-menu-item>
        </el-sub-menu>
        <el-menu-item index="/admin/users"><el-icon><User /></el-icon><span>用户管理</span></el-menu-item>
        <el-menu-item index="/admin/apps"><el-icon><Grid /></el-icon><span>应用管理</span></el-menu-item>
        <el-sub-menu index="trade">
          <template #title><el-icon><Wallet /></el-icon><span>交易财务</span></template>
          <el-menu-item index="/admin/orders">交易管理</el-menu-item>
        </el-sub-menu>
        <el-sub-menu index="api-management">
          <template #title><el-icon><Connection /></el-icon><span>接口业务</span></template>
          <el-menu-item index="/admin/interfaces">接口管理</el-menu-item>
          <el-menu-item index="/admin/products">产品套餐</el-menu-item>
          <el-menu-item index="/admin/params">接口参数</el-menu-item>
          <el-menu-item index="/admin/quota">接口授权</el-menu-item>
        </el-sub-menu>
        <el-sub-menu index="file-management">
          <template #title><el-icon><Folder /></el-icon><span>文件中心</span></template>
          <el-menu-item index="/admin/file-upload">上传文件</el-menu-item>
          <el-menu-item index="/admin/file-manage">文件列表</el-menu-item>
        </el-sub-menu>
        <el-sub-menu index="monitoring">
          <template #title><el-icon><Monitor /></el-icon><span>监控分析</span></template>
          <el-menu-item index="/admin/availability">接口可用性</el-menu-item>
          <el-menu-item index="/admin/call-log">调用日志</el-menu-item>
          <el-menu-item index="/admin/audit-log">操作审计</el-menu-item>
          <el-menu-item index="/admin/mq-replay">日志队列</el-menu-item>
        </el-sub-menu>
        <el-sub-menu index="gateway-config">
          <template #title><el-icon><Setting /></el-icon><span>网关配置</span></template>
          <el-menu-item index="/admin/gateway-config">配置管理</el-menu-item>
        </el-sub-menu>
      </el-menu>
      <button class="collapse-button" type="button" @click="collapsed = !collapsed">
        <el-icon><Fold v-if="!collapsed" /><Expand v-else /></el-icon><span v-if="!collapsed">收起菜单</span>
      </button>
    </el-aside>

    <el-container class="admin-main-container" :style="{ marginLeft: asideWidth }">
      <el-header class="admin-header" :style="{ left: asideWidth }">
        <div class="breadcrumb-area">
          <el-breadcrumb separator="/"><el-breadcrumb-item :to="{ path: '/admin/dashboard' }">工作台</el-breadcrumb-item><el-breadcrumb-item>{{ currentTitle }}</el-breadcrumb-item></el-breadcrumb>
        </div>
        <div class="header-actions">
          <el-button link @click="router.push('/user/home')">返回用户端</el-button>
          <el-dropdown @command="handleCommand">
            <button class="user-trigger" type="button"><el-avatar :size="30">{{ userInitial }}</el-avatar><span>{{ userStore.username || '管理员' }}</span><el-icon><ArrowDown /></el-icon></button>
            <template #dropdown><el-dropdown-menu><el-dropdown-item command="profile">个人信息</el-dropdown-item><el-dropdown-item command="logout" divided>退出登录</el-dropdown-item></el-dropdown-menu></template>
          </el-dropdown>
        </div>
      </el-header>
      <el-main class="admin-main"><div class="admin-content"><router-view /></div></el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, Connection, Expand, Fold, Folder, Grid, Monitor, Odometer, Setting, User, MagicStick, Wallet } from '@element-plus/icons-vue'
import { useUserStore } from '@/store/user'
import { userApi } from '@/api/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const collapsed = ref(false)
const asideWidth = computed(() => collapsed.value ? '64px' : '232px')
const activeMenu = computed(() => route.path)
const currentTitle = computed(() => (route.meta.title as string) || '工作台')
const userInitial = computed(() => (userStore.username || '管').slice(0, 1).toUpperCase())

// 退出时同时通知服务端失效 token；服务端失败也要清本地，避免“退不掉”
const handleLogout = async () => {
  try {
    await userApi.logout()
  } catch {
    /* 忽略：本地清理优先 */
  }
  userStore.logout()
  router.push('/login')
}

const handleCommand = (command: string) => {
  if (command === 'logout') handleLogout()
  // 后台有自己的 profile 路由，不能跳到 /user/profile（会整页换成用户端布局）
  if (command === 'profile') router.push('/admin/profile')
}
</script>

<style scoped>
.admin-layout { height: 100vh; overflow: hidden; background: var(--workspace); }
.admin-aside { position: fixed; inset: 0 auto 0 0; z-index: 20; display: flex; flex-direction: column; height: 100vh; background: var(--instrument); transition: width .2s; overflow: hidden; }
.admin-brand { height: 64px; padding: 0 20px; display: flex; align-items: center; gap: 10px; color: #fff; font-size: 17px; font-weight: 700; white-space: nowrap; }
.brand-mark { display: grid; place-items: center; width: 32px; height: 32px; border-radius: 9px; color: #fff; background: var(--signal); font-size: 11px; font-weight: 800; }
.admin-menu { flex: 1; border-right: 0; background: transparent; padding: 12px 10px; }
.admin-menu :deep(.el-menu-item), .admin-menu :deep(.el-sub-menu__title) { height: 46px; margin: 3px 0; border-radius: 8px; color: #b9c5d8; }
.admin-menu :deep(.el-menu-item:hover), .admin-menu :deep(.el-sub-menu__title:hover) { background: #243452; color: #fff; }
.admin-menu :deep(.el-menu-item.is-active) { color: #fff; background: var(--signal); }
.admin-menu :deep(.el-menu--inline) { background: var(--instrument); }
.admin-menu :deep(.el-sub-menu .el-menu-item) { min-width: 0; padding-left: 52px; color: #b9c5d8; background: var(--instrument); }
.admin-menu :deep(.el-sub-menu .el-menu-item:hover) { color: #fff; background: #243452; }
.admin-menu :deep(.el-sub-menu .el-menu-item.is-active) { color: #fff; background: var(--signal); }
.collapse-button { height: 52px; display: flex; align-items: center; gap: 10px; padding: 0 22px; border: 0; border-top: 1px solid rgba(255,255,255,.08); color: #b9c5d8; background: transparent; cursor: pointer; white-space: nowrap; }
.collapse-button:hover { color: #fff; }
.admin-main-container { min-width: 0; height: 100vh; transition: margin-left .2s; }
.admin-header { position: fixed; top: 0; right: 0; z-index: 10; height: 64px; padding: 0 28px; display: flex; align-items: center; justify-content: space-between; background: var(--paper); border-bottom: 1px solid var(--line); transition: left .2s; }
.header-actions { display: flex; align-items: center; gap: 18px; }
.user-trigger { display: flex; align-items: center; gap: 8px; border: 0; background: transparent; color: var(--ink); cursor: pointer; }
.admin-main { height: calc(100vh - 64px); margin-top: 64px; padding: 28px; overflow-y: auto; }
.admin-content { max-width: 1440px; margin: 0 auto; }

/* 收起态：图标/按钮居中，文字隐藏 */
.admin-aside.is-collapsed .admin-brand { justify-content: center; padding: 0; gap: 0; }
.admin-aside.is-collapsed .collapse-button { justify-content: center; padding: 0; }
.admin-aside.is-collapsed .admin-menu { padding: 12px 10px; }
.admin-aside.is-collapsed .admin-menu :deep(.el-menu-item),
.admin-aside.is-collapsed .admin-menu :deep(.el-sub-menu__title) { justify-content: center; }

@media (max-width: 680px) { .admin-aside { width: 64px !important; } .admin-main-container { margin-left: 64px !important; } .admin-header { left: 64px !important; padding: 0 16px; } .admin-brand { padding: 0 16px; } .admin-brand > span:last-child, .collapse-button span { display: none; } .admin-menu { padding: 12px 8px; } .header-actions :deep(.el-button), .user-trigger > span { display: none; } .admin-main { padding: 16px; } }
</style>
