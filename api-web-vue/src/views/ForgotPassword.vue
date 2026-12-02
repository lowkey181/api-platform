<template>
  <div class="forgot-container">
    <div class="forgot-shell">
      <div class="forgot-head">
        <p class="head-kicker">找回密码</p>
        <h1 class="head-title">用验证码重置密码</h1>
        <p class="head-desc">验证码会发送到账号已绑定的手机号或邮箱，重置后需要重新登录。</p>
      </div>

      <el-card class="forgot-card" :body-style="{ padding: '26px' }">
        <el-form :model="form" :rules="rules" ref="formRef" label-width="90px">
          <el-form-item label="方式">
            <el-radio-group v-model="form.channel">
              <el-radio-button value="PHONE">手机号</el-radio-button>
              <el-radio-button value="EMAIL">邮箱</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item :label="form.channel === 'PHONE' ? '手机号' : '邮箱'" prop="target">
            <el-input
              v-model="form.target"
              :placeholder="form.channel === 'PHONE' ? '请输入已绑定的手机号' : '请输入已绑定的邮箱'"
              autocomplete="off"
              :inputmode="form.channel === 'PHONE' ? 'numeric' : 'email'"
            ></el-input>
          </el-form-item>
          <el-form-item label="验证码" prop="code">
            <div class="code-row">
              <el-input v-model="form.code" placeholder="6 位验证码" autocomplete="one-time-code" inputmode="numeric" maxlength="6"></el-input>
              <el-button :disabled="countdown > 0" @click="handleSendCode" style="margin-left: 8px">
                {{ countdown > 0 ? `${countdown}s` : '获取验证码' }}
              </el-button>
            </div>
          </el-form-item>
          <el-form-item label="新密码" prop="password">
            <el-input v-model="form.password" type="password" placeholder="至少 8 位，含数字或符号" show-password autocomplete="new-password"></el-input>
          </el-form-item>
          <el-form-item label="确认密码" prop="confirmPassword">
            <el-input v-model="form.confirmPassword" type="password" placeholder="请再次输入密码" show-password autocomplete="new-password" @keyup.enter="handleSubmit"></el-input>
          </el-form-item>
          <div class="forgot-options">
            <el-link type="primary" @click="router.push('/login')">返回登录</el-link>
          </div>
          <el-form-item label-width="0">
            <el-button type="primary" :loading="loading" @click="handleSubmit" style="width: 100%">重置密码</el-button>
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
const formRef = ref<FormInstance>()
const { remaining: countdown, start: startCountdown } = useCountdown(60)

const form = reactive({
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
  } else if (value !== form.password) {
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
        if (!isValidTarget(form.channel, value)) {
          return callback(new Error(form.channel === 'PHONE' ? '手机号格式不正确' : '邮箱格式不正确'))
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
  if (!isValidTarget(form.channel, form.target)) {
    ElMessage.warning(form.channel === 'PHONE' ? '请输入正确的手机号' : '请输入正确的邮箱')
    return
  }
  try {
    await userApi.sendCode({
      channel: form.channel,
      target: normalizeTarget(form.channel, form.target),
      purpose: 'RESET_PASSWORD',
    })
    ElMessage.success('验证码已发送')
    startCountdown()
  } catch (error) {
    // 拦截器已提示错误
  }
}

const handleSubmit = async () => {
  if (loading.value) return
  if (!(await validateForm(formRef.value))) return
  loading.value = true
  try {
    await userApi.resetPassword({
      channel: form.channel,
      target: normalizeTarget(form.channel, form.target),
      code: form.code,
      password: form.password,
    })
    ElMessage.success('密码已重置，请重新登录')
    router.push('/login')
  } catch (error) {
    // 拦截器已提示错误
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.forgot-container {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px 20px;
  background: var(--workspace);
}
.forgot-shell {
  width: 100%;
  max-width: 440px;
}
.forgot-head {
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
.forgot-card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
}
.forgot-options {
  text-align: right;
  margin-bottom: 20px;
}
.code-row {
  display: flex;
  width: 100%;
}
</style>
