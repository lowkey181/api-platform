import request from '@/utils/request'
import type { Result } from '@/utils/request'

export interface CallLogQuery {
  interfaceId?: number | string
  status?: number | string
  startDate?: string
  endDate?: string
}

export interface CallLogItem {
  id: number
  interfaceId: number
  interfaceName: string
  appId: string
  userId: number
  method: string
  requestPath: string
  status: number
  responseCode?: number
  duration?: number
  clientIp?: string
  createTime: string
  // 详情字段
  requestHeaders?: any
  requestParams?: any
  requestBody?: any
  responseHeaders?: any
  responseBody?: any
  errorMessage?: string
}

export interface ApiAvailabilityItem {
  interfaceId: number
  interfaceName: string
  requestPath: string
  method: string
  totalCalls: number
  successfulCalls: number
  serverErrorCalls: number
  averageLatencyMs?: number | null
  lastCallTime?: string | null
}

export const callLogApi = {
  // 分页查询调用日志（仅管理员），传起止时间即可统计某个时间段的调用量
  selectPage: (pageNum: number, pageSize: number, query: CallLogQuery = {}) => {
    return request.get<Result>('/api/callLog', {
      params: {
        pageNum,
        pageSize,
        ...query,
      },
    })
  },
  /** 最近 24 小时已上架接口的真实调用表现（仅管理员） */
  availability: () => request.get<Result<ApiAvailabilityItem[]>>('/api/callLog/availability'),
  mySelectPage: (pageNum: number, pageSize: number, query: CallLogQuery = {}) => request.get<Result>('/api/callLog/my', { params: { pageNum, pageSize, ...query } }),
  mySummary: (days = 7) => request.get<Result>('/api/callLog/my/summary', { params: { days } }),
}
