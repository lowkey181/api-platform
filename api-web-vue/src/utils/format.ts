/** 格式化 / 展示相关的小工具。 */

const DATE_PADDING = (n: number) => String(n).padStart(2, '0')

/**
 * 统一格式化后端返回的 ISO 时间和无时区时间字符串。
 */
export function formatDate(value?: string | number | null): string {
  if (value === null || value === undefined || value === '') return '-'
  const date = typeof value === 'number' ? new Date(value) : parseDateText(String(value))
  if (Number.isNaN(date.getTime())) return String(value)
  return formatDateObject(date)
}

/** 将后端时间字符串转换为浏览器可解析的本地时间格式。 */
function parseDateText(raw: string): Date {
  const text = raw.trim()
  if (!text) return new Date(NaN)
  return new Date(text.includes('T') ? text : text.replace(' ', 'T'))
}

function formatDateObject(date: Date): string {
  return `${date.getFullYear()}-${DATE_PADDING(date.getMonth() + 1)}-${DATE_PADDING(date.getDate())} ` +
    `${DATE_PADDING(date.getHours())}:${DATE_PADDING(date.getMinutes())}:${DATE_PADDING(date.getSeconds())}`
}

/** 今天的范围（本地时间），用于「今日调用」这类统计。 */
export function todayRange(): { startDate: string; endDate: string } {
  const now = new Date()
  const start = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  const end = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 23, 59, 59)
  const fmt = (d: Date) =>
    `${d.getFullYear()}-${DATE_PADDING(d.getMonth() + 1)}-${DATE_PADDING(d.getDate())} ` +
    `${DATE_PADDING(d.getHours())}:${DATE_PADDING(d.getMinutes())}:${DATE_PADDING(d.getSeconds())}`
  return { startDate: fmt(start), endDate: fmt(end) }
}

export function formatFileSize(bytes?: number | null): string {
  if (!bytes || bytes <= 0) return '-'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let size = bytes
  let unitIndex = 0
  while (size >= 1024 && unitIndex < units.length - 1) {
    size /= 1024
    unitIndex++
  }
  return `${unitIndex === 0 ? size : size.toFixed(2)} ${units[unitIndex]}`
}

/**
 * 仅接受 HTTP(S) 地址或站内路径，阻止危险协议进入资源标签的 src。
 */
export function safeHttpUrl(value?: string | null): string {
  if (!value) return ''
  const raw = String(value).trim()
  if (!raw) return ''

  // 站内相对路径（/files/xxx）或协议相对路径（//host/xxx）
  if (raw.startsWith('/')) return raw

  try {
    const url = new URL(raw, window.location.origin)
    if (url.protocol === 'http:' || url.protocol === 'https:') return url.toString()
  } catch {
    return ''
  }
  return ''
}

/** 数字千分位，统计卡片用。 */
export function formatNumber(value?: number | null): string {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '-'
  return Number(value).toLocaleString('zh-CN')
}

/**
 * 支付方式编码 → 文案。
 *
 * <p>⚠️ 只适用于 user_recharge.pay_type —— 那列在库里是 **tinyint**（历史数据都是 1）。
 * 别和 pay_record.pay_type 混用：后者是 varchar，存的直接就是"支付宝"字样。
 */
const PAY_TYPE_LABELS: Record<string, string> = { '1': '支付宝' }

export function formatPayType(value?: number | string | null): string {
  if (value === null || value === undefined || value === '') return '-'
  return PAY_TYPE_LABELS[String(value).trim()] ?? String(value)
}
