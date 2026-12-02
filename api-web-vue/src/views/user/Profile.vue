<template>
  <div class="profile-container">
    <el-card>
      <template #header>
        <div class="card-header">
          <span>个人中心</span>
          <el-button link :loading="refreshing" @click="refreshInfo">刷新</el-button>
        </div>
      </template>

      <el-descriptions :column="1" border v-loading="refreshing && !userStore.userInfo.username">
        <el-descriptions-item label="用户名">{{ userStore.userInfo.username || '-' }}</el-descriptions-item>
        <el-descriptions-item label="角色">
          <el-tag :type="userStore.isAdmin ? 'danger' : 'info'" size="small" effect="plain">
            {{ roleText }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="手机号">
          <template v-if="userStore.userInfo.phone">
            {{ userStore.userInfo.phone }}
            <el-tag v-if="userStore.userInfo.phoneVerifiedAt" type="success" size="small">已验证</el-tag>
            <el-tag v-else type="warning" size="small">未验证</el-tag>
          </template>
          <el-text v-else type="info">未绑定</el-text>
        </el-descriptions-item>
        <el-descriptions-item label="邮箱">
          <template v-if="userStore.userInfo.email">
            {{ userStore.userInfo.email }}
            <el-tag v-if="userStore.userInfo.emailVerifiedAt" type="success" size="small">已验证</el-tag>
            <el-tag v-else type="warning" size="small">未验证</el-tag>
          </template>
          <el-text v-else type="info">未绑定</el-text>
        </el-descriptions-item>
        <el-descriptions-item label="最近登录">
          {{ formatDate(userStore.userInfo.lastLoginAt) }}
          <el-text v-if="userStore.userInfo.lastLoginIp" type="info" size="small">
            （{{ userStore.userInfo.lastLoginIp }}）
          </el-text>
        </el-descriptions-item>
        <el-descriptions-item label="注册时间">{{ formatDate(userStore.userInfo.createTime) }}</el-descriptions-item>
      </el-descriptions>

      <el-divider content-position="left">绑定 / 换绑手机号</el-divider>
      <div class="bind-row">
        <el-input v-model="phoneForm.target" placeholder="输入手机号" inputmode="numeric" autocomplete="off" style="flex: 1"></el-input>
        <el-input v-model="phoneForm.code" placeholder="验证码" inputmode="numeric" maxlength="6" autocomplete="one-time-code" style="width: 130px"></el-input>
        <el-button :disabled="phoneCountdown > 0" @click="sendPhoneCode">
          {{ phoneCountdown > 0 ? `${phoneCountdown}s` : '发送验证码' }}
        </el-button>
        <el-button type="primary" :loading="bindingPhone" @click="bindPhone">绑定</el-button>
      </div>

      <el-divider content-position="left">绑定 / 换绑邮箱</el-divider>
      <div class="bind-row">
        <el-input v-model="emailForm.target" placeholder="输入邮箱" inputmode="email" autocomplete="off" style="flex: 1"></el-input>
        <el-input v-model="emailForm.code" placeholder="验证码" maxlength="6" autocomplete="one-time-code" style="width: 130px"></el-input>
        <el-button :disabled="emailCountdown > 0" @click="sendEmailCode">
          {{ emailCountdown > 0 ? `${emailCountdown}s` : '发送验证码' }}
        </el-button>
        <el-button type="primary" :loading="bindingEmail" @click="bindEmail">绑定</el-button>
      </div>

      <div class="profile-actions">
        <el-link type="primary" @click="router.push('/forgot-password')">忘记密码？</el-link>
        <el-button type="danger" :loading="loggingOut" @click="handleLogout">退出登录</el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import { userApi } from '@/api/user'
import { useCountdown } from '@/utils/countdown'
import { formatDate } from '@/utils/format'
import { isValidEmail, isValidPhone, normalizeTarget } from '@/utils/validate'

const router = useRouter()
const userStore = useUserStore()

const phoneForm = reactive({ target: '', code: '' })
const emailForm = reactive({ target: '', code: '' })
const { remaining: phoneCountdown, start: startPhoneCountdown } = useCountdown(60)
const { remaining: emailCountdown, start: startEmailCountdown } = useCountdown(60)

const refreshing = ref(false)
const bindingPhone = ref(false)
const bindingEmail = ref(false)
const loggingOut = ref(false)

const roleText = computed(() => (userStore.isAdmin ? '管理员' : '开发者'))

// 进入页面时拉一次最新信息：localStorage 里的是登录时刻的快照，可能已过期
const refreshInfo = async () => {
  refreshing.value = true
  try {
    const res = await userApi.getInfo()
    userStore.setUserInfo(res.data)
  } catch (error) {
    // 拦截器已提示
  } finally {
    refreshing.value = false
  }
}

const sendPhoneCode = async () => {
  if (!isValidPhone(phoneForm.target)) {
    ElMessage.warning('请输入正确的手机号')
    return
  }
  try {
    await userApi.sendCode({
      channel: 'PHONE',
      target: normalizeTarget('PHONE', phoneForm.target),
      purpose: 'BIND_PHONE',
    })
    ElMessage.success('验证码已发送')
    startPhoneCountdown()
  } catch (error) {
    /* 拦截器已提示 */
  }
}

const sendEmailCode = async () => {
  if (!isValidEmail(emailForm.target)) {
    ElMessage.warning('请输入正确的邮箱')
    return
  }
  try {
    await userApi.sendCode({ channel: 'EMAIL', target: emailForm.target.trim(), purpose: 'BIND_EMAIL' })
    ElMessage.success('验证码已发送')
    startEmailCountdown()
  } catch (error) {
    /* 拦截器已提示 */
  }
}

const bindPhone = async () => {
  if (!isValidPhone(phoneForm.target) || !phoneForm.code.trim()) {
    ElMessage.warning('请输入手机号和验证码')
    return
  }
  bindingPhone.value = true
  try {
    await userApi.bindPhone({ target: normalizeTarget('PHONE', phoneForm.target), code: phoneForm.code.trim() })
    ElMessage.success('手机号绑定成功')
    phoneForm.code = ''
    await refreshInfo()
  } catch (error) {
    /* 拦截器已提示 */
  } finally {
    bindingPhone.value = false
  }
}

const bindEmail = async () => {
  if (!isValidEmail(emailForm.target) || !emailForm.code.trim()) {
    ElMessage.warning('请输入邮箱和验证码')
    return
  }
  bindingEmail.value = true
  try {
    await userApi.bindEmail({ target: emailForm.target.trim(), code: emailForm.code.trim() })
    ElMessage.success('邮箱绑定成功')
    emailForm.code = ''
    await refreshInfo()
  } catch (error) {
    /* 拦截器已提示 */
  } finally {
    bindingEmail.value = false
  }
}

// 退出时通知服务端失效 token，再清本地状态
const handleLogout = async () => {
  loggingOut.value = true
  try {
    await userApi.logout()
  } catch {
    /* 忽略：本地清理优先 */
  } finally {
    loggingOut.value = false
  }
  userStore.logout()
  router.push('/login')
}

onMounted(() => {
  refreshInfo()
})
</script>

<style scoped>
.profile-container {
  max-width: 800px;
  margin: 0 auto;
}
.bind-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.profile-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 16px;
  margin-top: 24px;
}
</style>
