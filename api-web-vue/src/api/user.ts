import request from '@/utils/request'
import type { Result } from '@/utils/request'

// 后端 /auth 接口以 @RequestParam 接收表单参数，统一转成 URLSearchParams。
const form = (data: Record<string, any>) => {
  const params = new URLSearchParams()
  Object.entries(data).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') params.append(k, String(v))
  })
  return params
}

export const userApi = {
  // 发送验证码（channel: PHONE/EMAIL; purpose: REGISTER/LOGIN/RESET_PASSWORD/BIND_PHONE/BIND_EMAIL）
  sendCode: (data: { channel: string; target: string; purpose: string }) => {
    return request.post<Result>('/auth/codes/send', form(data))
  },

  // 注册：channel + target + code + password；用户名由后端自动生成
  register: (data: {
    channel: string
    target: string
    code: string
    password: string
  }) => {
    return request.post<Result>('/auth/register', form(data))
  },

  // 密码登录：account 支持用户名 / 手机号 / 邮箱
  login: (data: { account?: string; username?: string; password: string }) => {
    return request.post<Result<string>>(
      '/auth/login/password',
      form({ account: data.account ?? data.username, password: data.password }),
    )
  },

  // 验证码登录
  loginByCode: (data: { channel: string; target: string; code: string }) => {
    return request.post<Result<string>>('/auth/login/code', form(data))
  },

  // 找回密码
  resetPassword: (data: {
    channel: string
    target: string
    code: string
    password: string
  }) => {
    return request.post<Result>('/auth/password/reset', form(data))
  },

  // 绑定 / 换绑手机、邮箱
  bindPhone: (data: { target: string; code: string }) => {
    return request.post<Result>('/auth/bind/phone', form(data))
  },
  bindEmail: (data: { target: string; code: string }) => {
    return request.post<Result>('/auth/bind/email', form(data))
  },

  logout: () => {
    return request.post<Result>('/user/logout')
  },
  getInfo: () => {
    return request.get<Result<any>>('/user/info')
  },
}
