import { ElMessage } from 'element-plus'

/** 解析并提交支付宝返回的支付表单，供下单和重新支付流程共用。 */

/** 从服务端的 JSON 或纯文本错误响应中提取错误信息。 */
export const readServerMessage = (text?: string): string => {
  if (!text) return ''
  try {
    const parsed = JSON.parse(text)
    return String(parsed?.msg || parsed?.message || '')
  } catch {
    return text.replace(/^error:\s*/i, '').slice(0, 200)
  }
}

/** 按服务端消息、HTTP 状态码和 Axios 消息的顺序提取错误原因。 */
export const readErrorMessage = (error: any): string => {
  const data = error?.response?.data
  const fromServer = typeof data === 'string' ? readServerMessage(data) : data?.msg || data?.message
  if (fromServer) return fromServer
  if (error?.response?.status) return `服务端返回 ${error.response.status}`
  return error?.message || '未知错误'
}

/**
 * 把支付宝返回的表单 HTML 重建到当前文档并提交。
 *
 * 使用 DOMParser 在独立文档中解析表单，避免将响应 HTML 注入当前页面。
 */
export const submitPayForm = (html: string) => {
  if (!html || !html.trim()) {
    ElMessage.error('服务端未返回支付表单')
    return
  }
  const parsed = new DOMParser().parseFromString(html, 'text/html')
  const source = parsed.querySelector('form')
  const action = source?.getAttribute('action') || ''
  if (!source || !action) {
    ElMessage.error(`支付表单解析失败：${html.slice(0, 120)}`)
    return
  }

  const form = document.createElement('form')
  form.method = (source.getAttribute('method') || 'post').toLowerCase()
  form.action = action
  form.style.display = 'none'
  source.querySelectorAll('input[name]').forEach((input) => {
    const hidden = document.createElement('input')
    hidden.type = 'hidden'
    hidden.name = input.getAttribute('name') || ''
    hidden.value = (input as HTMLInputElement).value
    form.appendChild(hidden)
  })

  document.body.appendChild(form)
  form.submit()
  // 提交后页面会跳转到支付宝，这里只是兜底清理
  setTimeout(() => form.remove(), 0)
  ElMessage.success('正在跳转到支付宝...')
}
