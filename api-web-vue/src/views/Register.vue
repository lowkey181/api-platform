<template>
  <div class="register-container">
    <div class="register-shell">
      <div class="register-head">
        <p class="head-kicker">API 开放平台</p>
        <h1 class="head-title">注册开发者账号</h1>
        <p class="head-desc">注册后到「我的应用」创建应用，即可拿到 accessKey / secretKey 开始调用。</p>
      </div>

      <el-card class="register-card" :body-style="{ padding: '26px' }">
        <el-form :model="registerForm" :rules="rules" ref="registerFormRef" label-width="90px">
          <el-form-item label="注册方式">
            <el-radio-group v-model="registerForm.channel">
              <el-radio-button value="PHONE">手机号注册</el-radio-button>
              <el-radio-button value="EMAIL">邮箱注册</el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item :label="registerForm.channel === 'PHONE' ? '手机号' : '邮箱'" prop="target">
            <el-input
              v-model="registerForm.target"
              :placeholder="registerForm.channel === 'PHONE' ? '请输入 11 位手机号' : '请输入邮箱'"
              autocomplete="off"
              :inputmode="registerForm.channel === 'PHONE' ? 'numeric' : 'email'"
            ></el-input>
          </el-form-item>

          <el-form-item label="验证码" prop="code">
            <div class="code-row">
              <el-input v-model="registerForm.code" placeholder="6 位验证码" autocomplete="one-time-code" inputmode="numeric" maxlength="6"></el-input>
              <el-button :disabled="countdown > 0" @click="handleSendCode" style="margin-left: 8px">
                {{ countdown > 0 ? `${countdown}s` : '获取验证码' }}
              </el-button>
            </div>
          </el-form-item>

          <el-form-item label="密码" prop="password">
            <el-input v-model="registerForm.password" type="password" placeholder="至少 8 位，含数字或符号" show-password autocomplete="new-password"></el-input>
          </el-form-item>
          <el-form-item label="确认密码" prop="confirmPassword">
            <el-input v-model="registerForm.confirmPassword" type="password" placeholder="请再次输入密码" show-password autocomplete="new-password" @keyup.enter="handleRegister"></el-input>
          </el-form-item>

          <div class="register-options">
            <el-link type="primary" @click="router.push('/login')">已有账号？去登录</el-link>
          </div>
          <el-form-item label-width="0">
            <el-button type="primary" :loading="loading" @click="handleRegister" style="width: 100%">注册</el-button>
          </el-form-item>
        </el-form>
      </el-card>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { userApi } from '@/api/user'
import { validateForm } from '@/utils/form'
import { useCountdown } from '@/utils/countdown'
import { isValidTarget, normalizeTarget, passwordStrengthError } from '@/utils/validate'

const router = useRouter()
const loading = ref(false)
const registerFormRef = ref<FormInstance>()
const { remaining: countdown, start: startCountdown } = useCountdown(60)

const registerForm = reactive({
  channel: 'PHONE',
  target: '',
  code: '',
  password: '',
  confirmPassword: '',
})

const validatePassword = (_rule: any, value: string, callback: (e?: Error) => void) => {
  const error = passwordStrengthError(value || '')
  if (error) return callback(new Error(error))
  callback()
}

const validateConfirmPassword = (_rule: any, value: string, callback: (e?: Error) => void) => {
  if (!value) {
    callback(new Error('请再次输入密码'))
  } else if (value !== registerForm.password) {
    callback(new Error('两次输入密码不一致'))
  } else {
    callback()
  }
}

const rules = reactive<FormRules>({
  target: [
    { required: true, message: '请输入联系方式', trigger: 'blur' },
    {
      validator: (_rule: any, value: string, callback: (e?: Error) => void) => {
        if (!value) return callback()
        if (!isValidTarget(registerForm.channel, value)) {
          return callback(new Error(registerForm.channel === 'PHONE' ? '手机号格式不正确' : '邮箱格式不正确'))
        }
        callback()
      },
      trigger: 'blur',
    },
  ],
  code: [{ required: true, message: '请输入验证码', trigger: 'blur' }],
  password: [{ validator: validatePassword, trigger: 'blur' }],
  confirmPassword: [{ validator: validateConfirmPassword, trigger: 'blur' }],
})

const handleSendCode = async () => {
  if (!isValidTarget(registerForm.channel, registerForm.target)) {
    ElMessage.warning(registerForm.channel === 'PHONE' ? '请输入正确的手机号' : '请输入正确的邮箱')
    return
  }
  try {
    await userApi.sendCode({
      channel: registerForm.channel,
      target: normalizeTarget(registerForm.channel, registerForm.target),
      purpose: 'REGISTER',
    })
    ElMessage.success('验证码已发送')
    startCountdown()
  } catch (error) {
    // 拦截器已提示错误
  }
}

const handleRegister = async () => {
  if (loading.value) return
  if (!(await validateForm(registerFormRef.value))) return
  loading.value = true
  try {
    await userApi.register({
      channel: registerForm.channel,
      target: normalizeTarget(registerForm.channel, registerForm.target),
      code: registerForm.code,
      password: registerForm.password,
    })
    ElMessage.success('注册成功，请登录')
    router.push('/login')
  } catch (error) {
    // 拦截器已提示错误
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.register-container {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px 20px;
  background: var(--workspace);
}
.register-shell {
  width: 100%;
  max-width: 440px;
}
.register-head {
  margin-bottom: 18px;
}
.head-kicker {
  margin: 0 0 6px;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.12em;
  color: var(--signal-ink);
}
.head-title {
  margin: 0;
  font-family: var(--font-display);
  font-size: 24px;
  font-weight: 640;
  color: var(--ink);
}
.head-desc {
  margin: 8px 0 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--muted);
}
.register-card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
}
.register-options {
  text-align: right;
  margin-bottom: 20px;
}
.code-row {
  display: flex;
  width: 100%;
}
</style>
