import request from '@/utils/request'
import type { Result } from '@/utils/request'

export const productApi = {
  /**
   * 分页查询产品列表。
   *
   * @param interfaceStatus 所属接口是否有效：1=接口仍有效(status=1)，0=接口已失效
   *                        （下架/待审核/草稿），不传则不筛选
   */
  selectPage: (
    pageNum: number,
    pageSize: number,
    interfaceId?: number,
    status?: number,
    interfaceStatus?: number,
  ) => {
    return request.get<Result>('/api/product/selectPage', {
      params: {
        pageNum,
        pageSize,
        interfaceId,
        status,
        interfaceStatus,
      },
    })
  },

  // 新增产品
  insert: (data: any) => {
    return request.post<Result>('/api/product/insert', data)
  },

  // 更新产品
  update: (data: any) => {
    return request.post<Result>('/api/product/update', data)
  },

  // 删除产品
  delete: (id: number) => {
    return request.get<Result>('/api/product/delete', {
      params: { id },
    })
  },

  // 更新产品状态
  updateStatus: (id: number, status: number) => {
    return request.get<Result>('/api/product/updateStatus', {
      params: { id, status },
    })
  },

  /**
   * 批量统计多个接口各自的套餐数（一条请求替代逐行 N+1）。
   * 返回 { "接口id": 套餐数 }，入参里的每个 id 都会有值（无套餐为 0）。
   */
  countByInterfaceIds: (interfaceIds: number[]) => {
    return request.post<Result<Record<string, number>>>('/api/product/countByInterfaceIds', interfaceIds)
  },
}
