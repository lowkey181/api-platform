import request from '@/utils/request'
import type { Result } from '@/utils/request'

/**
 * 应用密钥信息。
 *
 * secretKey 只在两个接口里出现明文：创建应用、重置密钥 —— 都只返回一次。
 * 列表接口（listApps / allApps）里 secretKey 恒为 null，服务端不会再回显。
 */
export interface AppKeyInfo {
  id?: number
  userId?: number
  appName?: string
  accessKey?: string
  secretKey?: string | null
  status?: number
  createTime?: string
}

/** 后端用 @RequestParam 接收，统一以表单形式提交 */
const toForm = (data: Record<string, string | number>) => {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(data)) {
    params.append(key, String(value))
  }
  return params
}

export const appApi = {
  /** 创建应用：返回体携带 accessKey + secretKey 明文（仅此一次） */
  createApp: (appName: string) => {
    return request.post<Result<AppKeyInfo>>('/user/app/key/create', toForm({ appName }))
  },

  /**
   * 重置 secretKey：返回一次性的新 SK 明文，旧 SK 立即失效。
   * 列表不再回显 SK，用户丢失后只能靠这里轮换。
   */
  resetSecretKey: (appId: number) => {
    return request.post<Result<AppKeyInfo>>('/user/app/key/reset', toForm({ appId }))
  },

  /** 我的应用列表（secretKey 已脱敏，恒为 null） */
  listApps: () => {
    return request.get<Result<AppKeyInfo[]>>('/user/app/list')
  },

  /** 管理端应用列表（secretKey 同样已脱敏） */
  allApps: () => {
    return request.get<Result<AppKeyInfo[]>>('/user/app/admin/list')
  },

  /** 管理端应用分页（服务端分页，替代前端 slice 假分页） */
  adminSelectPage: (pageNum: number, pageSize: number, keyword?: string, userId?: number | string) => {
    return request.get<Result>('/user/app/admin/selectPage', {
      params: { pageNum, pageSize, keyword, userId },
    })
  },

  /** 启/停用应用：置 0 后网关立即拒绝该 AK/SK */
  updateAppStatus: (id: number, status: number) => {
    const params = new URLSearchParams()
    params.append('id', id.toString())
    params.append('status', status.toString())
    return request.post<Result>('/user/app/admin/updateStatus', params)
  },
}
