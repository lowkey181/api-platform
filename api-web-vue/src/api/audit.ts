import request from '@/utils/request'
import type { Result } from '@/utils/request'

/**
 * 操作审计查询参数。日期传 yyyy-MM-dd，后端 DateRangeUtil 会把结束日补到 23:59:59。
 */
export interface AuditQuery {
  role?: string
  module?: string
  result?: number
  operatorId?: number | string
  keyword?: string
  startDate?: string
  endDate?: string
}

export interface AuditLogItem {
  id: number
  operatorId: number | null
  /** ADMIN / USER / ANON */
  role: string | null
  module: string | null
  /** CREATE / UPDATE / DELETE / EXECUTE */
  action: string | null
  uri: string | null
  httpMethod: string | null
  /** 已脱敏、已截断的请求参数快照 */
  requestParams: string | null
  responseStatus: number | null
  /** 1 成功 0 失败 */
  result: number | null
  errorMsg: string | null
  clientIp: string | null
  userAgent: string | null
  durationMs: number | null
  createTime: string
  /** 联表补齐的操作人昵称 */
  username?: string
}

/** 与后端 AuditMeta.knownModules() 同源，改后端映射表时这里要同步 */
export const AUDIT_MODULES = [
  'gateway',
  'blacklist',
  'interface',
  'product',
  'app',
  'quota',
  'order',
  'pay',
  'recharge',
  'callLog',
  'file',
  'agent',
  'mq',
  'invoke',
  'sign',
  'alipay',
  'auth',
  'user',
  'other',
] as const

export const auditApi = {
  selectPage: (pageNum: number, pageSize: number, query: AuditQuery = {}) => {
    return request.get<Result>('/adminAuditLog/admin/selectPage', {
      params: { pageNum, pageSize, ...query },
    })
  },
}
