<template>
  <el-container class="user-layout">
    <el-header class="user-header">
      <div class="header-inner">
        <button class="brand" type="button" @click="router.push('/user/home')">
          <span class="brand-mark">API</span>
          <span class="brand-name">开放平台</span>
        </button>

        <el-menu :default-active="activeMenu" mode="horizontal" router class="user-menu">
          <el-menu-item index="/user/home">首页</el-menu-item>
          <el-menu-item index="/user/agent">Agent 助手</el-menu-item>
          <el-menu-item index="/user/api-market">API 市场</el-menu-item>
          <el-menu-item index="/user/my-apps">我的应用</el-menu-item>
          <el-menu-item index="/user/my-interfaces">我的接口</el-menu-item>
          <el-menu-item index="/user/usage">我的调用</el-menu-item>
          <el-menu-item index="/user/my-orders">我的订单</el-menu-item>
          <el-menu-item index="/user/my-publish">我的发布</el-menu-item>
          <el-menu-item index="/user/files">文件中心</el-menu-item>
        </el-menu>

        <div class="header-actions">
          <el-button v-if="userStore.isAdmin" link type="primary" @click="router.push('/admin/dashboard')">
            管理后台
          </el-button>
          <el-dropdown @command="handleCommand">
            <button class="user-trigger" type="button">
              <el-avatar :size="30">{{ userInitial }}</el-avatar>
              <span class="user-name">{{ userStore.username || '用户' }}</span>
              <el-icon><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">个人信息</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </div>
    </el-header>

    <el-main class="user-main">
      <div class="content-wrapper"><router-view /></div>
    </el-main>
    <el-footer class="user-footer">API 开放平台 · 让接口连接更简单</el-footer>
  </el-container>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown } from '@element-plus/icons-vue'
import { useUserStore } from '@/store/user'
import { userApi } from '@/api/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const activeMenu = computed(() => route.path.startsWith('/user/interface-detail') ? '/user/api-market' : route.path)
const userInitial = computed(() => (userStore.username || '用').slice(0, 1).toUpperCase())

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
  if (command === 'logout') {
    handleLogout()
  } else if (command === 'profile') {
    router.push('/user/profile')
  }
}
</script>

<style scoped>
.user-layout { min-height: 100vh; background: var(--workspace); }
.user-header { height: 64px; padding: 0; background: var(--paper); border-bottom: 1px solid var(--line); }
.header-inner { max-width: 1360px; height: 100%; margin: 0 auto; padding: 0 24px; display: flex; align-items: center; gap: 28px; }
.brand { display: flex; align-items: center; gap: 9px; flex: none; border: 0; background: transparent; cursor: pointer; padding: 0; color: var(--ink); }
.brand-mark { display: grid; place-items: center; width: 34px; height: 34px; border-radius: 10px; color: #fff; background: var(--signal); font-size: 12px; font-weight: 800; letter-spacing: .5px; }
.brand-name { font-size: 18px; font-weight: 700; white-space: nowrap; }
.user-menu { flex: 1; min-width: 0; border-bottom: 0; background: transparent; }
.user-menu :deep(.el-menu-item) { height: 64px; padding: 0 15px; color: var(--muted); }
.user-menu :deep(.el-menu-item.is-active) { color: var(--signal-ink); font-weight: 600; border-bottom: 2px solid var(--signal); }
.header-actions { display: flex; align-items: center; gap: 12px; flex: none; }
.user-trigger { display: flex; align-items: center; gap: 8px; border: 0; background: transparent; color: var(--ink); cursor: pointer; }
.user-name { max-width: 96px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.user-main { flex: 1; padding: 28px 0 40px; }
.content-wrapper { max-width: 1360px; margin: 0 auto; padding: 0 24px; }
.user-footer { height: 56px; padding: 18px 0; text-align: center; color: var(--faint); background: var(--paper); border-top: 1px solid var(--line); font-size: 13px; }
@media (max-width: 960px) { .header-inner { gap: 12px; padding: 0 16px; } .brand-name, .user-name { display: none; } .user-menu :deep(.el-menu-item) { padding: 0 9px; font-size: 13px; } .content-wrapper { padding: 0 16px; } }
@media (max-width: 680px) { .user-menu :deep(.el-menu-item:nth-child(n+4)) { display: none; } .header-actions :deep(.el-button) { display: none; } }
</style>
