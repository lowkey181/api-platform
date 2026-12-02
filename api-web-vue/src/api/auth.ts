import request from '@/utils/request'
import type { Result } from '@/utils/request'

export interface InterfaceAuth {
  id: number
  userId: number
  username?: string
  interfaceId: number
  name?: string
  maxCallCount?: number
  usedCallCount?: number
  expireTime?: string | null
  status?: number
  createTime?: string
  interfaceStatus?: number
}

export const authApi = {
  // 分页查询用户接口授权
  selectPage: (pageNum: number, pageSize: number) => {
    return request.get<Result>('/userInterfaceAuth/selectPage', {
      params: {
        pageNum,
        pageSize,
      },
    })
  },

  /** 管理端授权列表：跨用户查询 */
  adminSelectPage: (
    pageNum: number,
    pageSize: number,
    query: { userId?: number | string; interfaceId?: number | string; status?: number } = {}
  ) => {
    return request.get<Result>('/userInterfaceAuth/admin/selectPage', {
      params: { pageNum, pageSize, ...query },
    })
  },

  // 新增授权
  insert: (data: any) => {
    return request.post<Result>('/userInterfaceAuth/insert', data)
  },

  // 修改额度 / 状态 / 过期时间
  update: (data: any) => {
    return request.post<Result>('/userInterfaceAuth/update', data)
  },

  // 删除授权（须携带 @RequestParam 名 id）
  remove: (id: number) => {
    return request.post<Result>('/userInterfaceAuth/delete', null, { params: { id } })
  },

  // 用户身份由服务端从 token 解析，前端不传 userId。
}
