import request from '@/utils/request'
import type { Result } from '@/utils/request'

export const invokeApi = {
  // 获取接口 URL（用于通过网关调用）
  getInterfaceUrl: (interfaceId: number) => {
    return request.get<Result>('/invoke/call', {
      params: { interfaceId },
    })
  },

  // 后端代签代发，测试接口（body 作为 @RequestParam 传递）
  test: (interfaceId: number, body?: string) => {
    const params = new URLSearchParams()
    params.append('interfaceId', String(interfaceId))
    if (body) params.append('body', body)
    return request.post<Result>('/invoke/test', params)
  },

  // 调试请求通过服务端 /invoke/test 代签发送，避免凭据出现在 URL 中。
}
