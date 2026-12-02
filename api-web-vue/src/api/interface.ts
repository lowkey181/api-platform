import request from '@/utils/request'
import type { Result } from '@/utils/request'

/** 管理端参数查询条件 */
export interface ParamQuery {
  interfaceId?: number | string
  paramType?: string
  keyword?: string
}

/** 接口参数行。interfaceName 为后端联表补齐的字段 */
export interface InterfaceParamItem {
  id: number
  interfaceId: number
  interfaceName?: string
  /** request / response */
  paramType: string
  paramName: string
  dataType?: string
  description?: string
  required?: number
  example?: string
  defaultVal?: string
  sortOrder?: number
  parentId?: number
}

export const interfaceApi = {
  /**
   * 分页查询接口列表。
   *
   * @param urlType 1=内部路径 2=外部URL，不传则不筛选（管理端「接口类型」下拉用）
   */
  selectPage: (
    pageNum: number,
    pageSize: number,
    status?: number,
    authorId?: number,
    keyword?: string,
    urlType?: number,
  ) => {
    return request.get<Result>('/apiInterface/selectPage', {
      params: {
        pageNum,
        pageSize,
        status,
        authorId,
        keyword,
        urlType,
      },
    })
  },

  // 查询单个接口详情
  getById: (id: number) => {
    return request.get<Result>(`/apiInterface/${id}`)
  },

  // 获取接口的输入/输出参数
  getParams: (interfaceId: number) => {
    return request.get<Result>(`/apiInterface/params/${interfaceId}`)
  },

  // 新增接口
  insert: (data: any) => {
    return request.post<Result>('/apiInterface/insert', data)
  },

  // 更新接口
  update: (data: any) => {
    return request.post<Result>('/apiInterface/update', data)
  },

  // 删除接口
  delete: (id: number) => {
    return request.get<Result>('/apiInterface/delete', {
      params: { id },
    })
  },

  // 审核接口（仅管理员，针对 status=2 待审核记录）
  review: (id: number, approve: boolean, reason?: string) => {
    return request.post<Result>('/apiInterface/review', null, {
      params: { id, approve, reason },
    })
  },

  // 重新提交审核（作者，被驳回/已下架的外部接口 → 待审核）
  resubmit: (id: number) => {
    return request.post<Result>('/apiInterface/resubmit', null, {
      params: { id },
    })
  },

  /** 管理端参数分页查询（只读；改参数必须走 saveParams，那条路径带归属校验） */
  adminSelectParams: (pageNum: number, pageSize: number, query: ParamQuery = {}) => {
    return request.get<Result>('/apiInterfaceParam/admin/selectPage', {
      params: { pageNum, pageSize, ...query },
    })
  },

  /**
   * 保存接口参数（单次只传一类，前端分两次调用）。
   *
   * paramType 必须显式传：后端靠它确定要替换的是请求参数还是响应参数，
   * 也只有这样「传空数组 = 清空该类」才成立（不传时后端只能从数组首元素推断，空数组无从推断）。
   */
  saveParams: (interfaceId: number, params: any[], paramType: 'request' | 'response') => {
    return request.post<Result>(`/apiInterface/params/${interfaceId}`, params, {
      params: { paramType },
    })
  },
}
