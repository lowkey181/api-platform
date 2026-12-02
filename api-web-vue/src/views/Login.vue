<template>
  <div class="login">
    <div class="login-grid">
      <aside class="login-side">
        <p class="side-kicker">API 开放平台</p>
        <h1 class="side-title">登录后，直接调通第一个接口</h1>
        <p class="side-desc">账号即开发者身份。登录后创建应用拿到 accessKey 和 secretKey，所有经过网关的请求都会用它们签名。</p>
        <div class="request-strip side-strip">
          <div class="request-strip__row">
            <span class="method-pill is-get">GET</span>
            <span class="request-strip__url">/api/ping</span>
            <span class="request-strip__meta">200 · 18ms</span>
          </div>
          <pre class="side-code mono">sign = HMAC-SHA256(
  accessKey=...&amp;nonce=...&amp;timestamp=...,
  secretKey
)</pre>
        </div>
      </aside>

      <main class="login-main">
        <el-card class="login-card" :body-style="{ padding: '28px' }">
          <h2 class="login-title">登录</h2>
          <p class="login-sub">用密码或验证码继续</p>

      <el-tabs v-model="loginMode" stretch>
        <el-tab-pane label="密码登录" name="password">
          <el-form :model="passwordForm" :rules="passwordRules" ref="passwordFormRef" label-width="80px">
            <el-form-item label="账号" prop="account">
              <el-input v-model="passwordForm.account" placeholder="用户名 / 手机号 / 邮箱" autocomplete="username"></el-input>
            </el-form-item>
            <el-form-item label="密码" prop="password">
              <el-input v-model="passwordForm.password" type="password" placeholder="请输入密码" show-password autocomplete="current-password" @keyup.enter="handlePasswordLogin"></el-input>
            </el-form-item>
            <div class="login-options">
              <el-link type="primary" @click="router.push('/forgot-password')">忘记密码？</el-link>
            </div>
            <el-form-item label-width="0">
              <el-button type="primary" :loading="loading" @click="handlePasswordLogin" style="width: 100%">登录</el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <el-tab-pane label="验证码登录" name="code">
          <el-form :model="codeForm" :rules="codeRules" ref="codeFormRef" label-width="80px">
            <el-form-item label="方式">
              <el-radio-group v-model="codeForm.channel">
                <el-radio-button label="PHONE">手机号</el-radio-button>
                <el-radio-button label="EMAIL">邮箱</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item :label="codeForm.channel === 'PHONE' ? '手机号' : '邮箱'" prop="target">
              <el-input v-model="codeForm.target" :placeholder="codeForm.channel === 'PHONE' ? '请输入手机号' : '请输入邮箱'" autocomplete="off" :inputmode="codeForm.channel === 'PHONE' ? 'numeric' : 'email'"></el-input>
            </el-form-item>
            <el-form-item label="验证码" prop="code">
              <div class="code-row">
                <el-input v-model="codeForm.code" placeholder="6 位验证码" autocomplete="one-time-code" inputmode="numeric" maxlength="6" @keyup.enter="handleCodeLogin"></el-input>
                <el-button :disabled="countdown > 0" @click="handleSendCode" style="margin-left: 8px">
                  {{ countdown > 0 ? `${countdown}s` : '获取验证码' }}
                </el-button>
              </div>
            </el-form-item>
            <el-form-item label-width="0">
              <el-button type="primary" :loading="loading" @click="handleCodeLogin" style="width: 100%">登录</el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>
      </el-tabs>

      <div class="register-link">
        <el-link type="primary" @click="router.push('/register')">没有账号？去注册</el-link>
      </div>
        </el-card>
      </main>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/store/user'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { userApi } from '@/api/user'
import { signApi } from '@/api/sign'
import { validateForm } from '@/utils/form'
import { useCountdown } from '@/utils/countdown'
import { isValidTarget, normalizeTarget } from '@/utils/validate'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const loading = ref(false)
const loginMode = ref('password')
const passwordFormRef = ref<FormInstance>()
const codeFormRef = ref<FormInstance>()
const { remaining: countdown, start: startCountdown } = useCountdown(60)

const passwordForm = reactive({ account: '', password: '' })
const codeForm = reactive({ channel: 'PHONE', target: '', code: '' })

const passwordRules = reactive<FormRules>({
  account: [{ required: true, message: '请输入用户名 / 手机号 / 邮箱', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
})

const codeRules = reactive<FormRules>({
  target: [{ required: true, message: '请输入联系方式', trigger: 'blur' }],
  code: [{ required: true, message: '请输入验证码', trigger: 'blur' }],
})

const handleSendCode = async () => {
  const target = normalizeTarget(codeForm.channel, codeForm.target)
  if (!isValidTarget(codeForm.channel, codeForm.target)) {
    ElMessage.warning(codeForm.channel === 'PHONE' ? '请输入正确的手机号' : '请输入正确的邮箱')
    return
  }
  try {
    await userApi.sendCode({ channel: codeForm.channel, target, purpose: 'LOGIN' })
    ElMessage.success('验证码已发送')
    startCountdown()
  } catch (error) {
    // 拦截器已提示错误
  }
}

// 登录成功后回到用户原本要去的页面（受守卫里的站内路径白名单约束）
const resolveHome = () => {
  const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  if (redirect.startsWith('/') && !redirect.startsWith('//')) {
    return redirect.startsWith('/admin') && !userStore.isAdmin ? '/user/home' : redirect
  }
  return userStore.isAdmin ? '/admin/dashboard' : '/user/home'
}

const afterLogin = async (token: string) => {
  userStore.setToken(token)
  const resInfo = await userApi.getInfo()
  let userInfoData = resInfo.data
  try {
    const signRes = await signApi.generate()
    if (signRes.data) {
      userInfoData = { ...userInfoData, accessKey: signRes.data.accessKey }
    }
  } catch (signError) {
    console.warn('获取 accessKey 失败，继续使用基本用户信息', signError)
  }
  userStore.setUserInfo(userInfoData)
  ElMessage.success('登录成功')
  await router.replace(resolveHome())
}

const handlePasswordLogin = async () => {
  if (loading.value) return
  if (!(await validateForm(passwordFormRef.value))) return
  loading.value = true
  try {
    const res = await userApi.login({ account: passwordForm.account, password: passwordForm.password })
    await afterLogin(res.data)
  } catch (error) {
    // 拦截器已提示错误
  } finally {
    loading.value = false
  }
}

const handleCodeLogin = async () => {
  if (loading.value) return
  if (!(await validateForm(codeFormRef.value))) return
  loading.value = true
  try {
    const target = normalizeTarget(codeForm.channel, codeForm.target)
    const res = await userApi.loginByCode({ channel: codeForm.channel, target, code: codeForm.code })
    await afterLogin(res.data)
  } catch (error) {
    // 拦截器已提示错误
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px 20px;
  background: var(--workspace);
}
.login-grid {
  width: 100%;
  max-width: 960px;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0;
  background: var(--paper);
  border: 1px solid var(--line);
  border-radius: 16px;
  overflow: hidden;
}
.login-side {
  padding: 36px 32px;
  background: var(--instrument);
  color: var(--instrument-ink);
}
.side-kicker {
  margin: 0 0 12px;
  font-size: 13px;
  font-weight: 600;
  color: #7dd3d8;
}
.side-title {
  margin: 0;
  font-family: var(--font-display);
  font-size: 28px;
  line-height: 1.25;
  font-weight: 640;
  text-wrap: balance;
}
.side-desc {
  margin: 14px 0 22px;
  font-size: 14px;
  line-height: 1.7;
  color: var(--instrument-muted);
  max-width: 38ch;
}
.side-strip {
  padding: 16px;
}
.side-code {
  margin: 14px 0 0;
  padding-top: 14px;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
  font-size: 12px;
  line-height: 1.7;
  color: var(--instrument-muted);
  white-space: pre-wrap;
}
.login-main {
  padding: 12px;
  display: flex;
}
.login-card {
  flex: 1;
  border: 0;
  box-shadow: none;
}
.login-title {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
}
.login-sub {
  margin: 6px 0 18px;
  font-size: 13px;
  color: var(--muted);
}
.login-options {
  text-align: right;
  margin-bottom: 20px;
}
.register-link {
  text-align: center;
  margin-top: 4px;
}
.code-row {
  display: flex;
  width: 100%;
}

@media (max-width: 860px) {
  .login-grid {
    grid-template-columns: 1fr;
  }
  .login-side {
    padding: 28px 24px;
  }
}
</style>
