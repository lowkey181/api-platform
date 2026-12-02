import request from '@/utils/request'
import type { Result } from '@/utils/request'

export interface GatewayRateLimitConfig {
  defaultLimitCount: number
  defaultLimitPeriod: number
  limitDimension: 'accessKey' | 'ip' | 'route'
  limitScope: 'interface' | 'global'
  failOpen: boolean
}

export interface GatewayEgressConfig {
  allowedSchemes: string
  allowedPorts: string
  domainAllowlist: string
  /** 改这几项需重启网关：出网 WebClient 在启动时一次性构建 */
  connectTimeoutMs: number
  maxResponseBytes: number
  responseTimeoutMs: number
}

export interface GatewayAuthConfig {
  baseUrl: string
  timeoutMs: number
  internalToken: string
  trustProxyHeaders: boolean
}

export interface GatewayCacheConfig {
  appAuthTtlSeconds: number
  interfaceTtlSeconds: number
}

export interface GatewaySignConfig {
  signExpire: number
}

export interface GatewayCircuitBreakerConfig {
  slidingWindowType: string
  slidingWindowSize: number
  minimumNumberOfCalls: number
  failureRateThreshold: number
  waitDurationInOpenState: string
  permittedNumberOfCallsInHalfOpenState: number
}

export interface BlacklistItem {
  id: number
  ip?: string
  accessKey?: string
  reason: string
  status: number
  createTime: string
}

export interface BlacklistPageQuery {
  pageNum: number
  pageSize: number
  status?: number
}

export interface GatewayConfigAll {
  rateLimit: GatewayRateLimitConfig
  egress: GatewayEgressConfig
  auth: GatewayAuthConfig
  cache: GatewayCacheConfig
  sign: GatewaySignConfig
  circuitBreaker: GatewayCircuitBreakerConfig
}

export const gatewayConfigApi = {
  // 获取所有配置
  getAll: () => {
    return request.get<Result<GatewayConfigAll>>('/admin/gateway/config')
  },

  // 更新限流配置
  updateRateLimit: (config: GatewayRateLimitConfig) => {
    return request.post<Result>('/admin/gateway/config/rate-limit', config)
  },

  // 更新出网配置
  updateEgress: (config: GatewayEgressConfig) => {
    return request.post<Result>('/admin/gateway/config/egress', config)
  },

  // 更新鉴权配置
  updateAuth: (config: GatewayAuthConfig) => {
    return request.post<Result>('/admin/gateway/config/auth', config)
  },

  // 更新缓存配置
  updateCache: (config: GatewayCacheConfig) => {
    return request.post<Result>('/admin/gateway/config/cache', config)
  },

  // 更新签名配置
  updateSign: (config: GatewaySignConfig) => {
    return request.post<Result>('/admin/gateway/config/sign', config)
  },

  // 更新熔断配置
  updateCircuitBreaker: (config: GatewayCircuitBreakerConfig) => {
    return request.post<Result>('/admin/gateway/config/circuit-breaker', config)
  },

  // 黑名单管理
  getBlacklistPage: (pageNum: number, pageSize: number, status?: number) => {
    return request.get<Result>('/admin/gateway/config/blacklist/page', {
      params: { pageNum, pageSize, status },
    })
  },

  addBlacklist: (data: Partial<BlacklistItem>) => {
    return request.post<Result>('/admin/gateway/config/blacklist', data)
  },

  updateBlacklist: (data: Partial<BlacklistItem> & { id?: number }) => {
    return request.put<Result>('/admin/gateway/config/blacklist', data)
  },

  deleteBlacklist: (id: number) => {
    return request.delete<Result>(`/admin/gateway/config/blacklist/${id}`)
  },
}