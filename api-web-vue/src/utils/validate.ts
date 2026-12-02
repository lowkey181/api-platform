/** 表单校验：手机号 / 邮箱 / 密码强度。前端只做即时提示，服务端仍须独立校验。 */

const PHONE_PATTERN = /^1[3-9]\d{9}$/
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/

/** 中国大陆手机号（11 位）。 */
export function isValidPhone(value: string): boolean {
  return PHONE_PATTERN.test(String(value || '').trim())
}

export function isValidEmail(value: string): boolean {
  return EMAIL_PATTERN.test(String(value || '').trim())
}

/** 按渠道校验联系方式，用于发送验证码前的拦截。 */
export function isValidTarget(channel: string, value: string): boolean {
  const v = String(value || '').trim()
  if (!v) return false
  return channel === 'PHONE' ? isValidPhone(v) : isValidEmail(v)
}

/** 手机号统一补 +86，邮箱原样返回。 */
export function normalizeTarget(channel: string, value: string): string {
  const v = String(value || '').trim()
  if (channel === 'PHONE' && /^1\d{10}$/.test(v)) return `+86${v}`
  return v
}

/**
 * 密码强度：至少 8 位，且不能是纯数字 / 纯字母。
 * 返回 null 表示通过，否则返回可直接展示的中文原因。
 */
export function passwordStrengthError(value: string): string | null {
  const v = String(value || '')
  if (v.length < 8) return '密码至少 8 位'
  if (v.length > 64) return '密码不能超过 64 位'
  if (/^\d+$/.test(v)) return '密码不能全是数字'
  if (/^[A-Za-z]+$/.test(v)) return '密码需包含数字或符号'
  if (/\s/.test(v)) return '密码不能包含空格'
  return null
}
