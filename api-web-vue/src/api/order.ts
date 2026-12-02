import axios from 'axios'
import request from '@/utils/request'
import type { Result } from '@/utils/request'

/** 支付状态同步结果（服务端主动问过支付宝之后给的结论） */
export interface PaySyncResult {
  orderId: number
  orderNo: string
  /** 本地订单状态：0 未支付 1 已支付 2 已取消 */
  payStatus: number
  /** 支付宝侧交易状态：TRADE_SUCCESS / WAIT_BUYER_PAY / TRADE_CLOSED / NOT_EXIST ... */
  tradeStatus?: string | null
  paid: boolean
}

// 创建独立的 axios 实例用于支付宝支付
// 注意：成功时返回的是支付表单 HTML，失败时返回 JSON；
// 统一用 responseType 'text' 拿到原始字符串，由调用方按 content-type 判断，避免"表单/JSON"两种响应被混着解析。
const alipayService = axios.create({
  baseURL: '/api',
  timeout: 20000,
  responseType: 'text',
  headers: { Accept: 'text/html,application/json' },
})

// 为支付宝请求添加 token
alipayService.interceptors.request.use(
  (config) => {
    const token = localStorage.getItem('token')
    if (token) {
      config.headers['Authorization'] = `Bearer ${token}`
    }
    return config
  },
  (error) => {
    return Promise.reject(error)
  }
)

export const orderApi = {
  // 创建订单并发起支付（成功返回 HTML 表单，失败返回非 2xx + JSON）
  createOrder: (productId: number) => {
    return alipayService.get('/alipay/createOrder', {
      params: {
        productId,
      },
    })
  },

  /**
   * 按订单ID重新拉起支付（「我的订单 → 去支付」用）。
   * 服务端只认订单ID，金额以库里为准，前端改不了价。
   */
  payOrder: (orderId: number) => {
    return alipayService.get('/alipay/pay', {
      params: {
        id: orderId,
      },
    })
  },

  /**
   * 主动查单：向支付宝询问订单真实状态，已支付但本地没记账的会在这里补发额度。
   *
   * 异步通知经常收不到（内网穿透域名会变、localhost 不可达、验签失败），
   * 光等回调就会出现"钱付了订单还是未支付"，再点支付还撞 CONTEXT_INCONSISTENT。
   * 发起支付前和支付完成后均查询支付宝的订单状态。
   */
  syncOrder: (params: { orderId?: number; orderNo?: string }) => {
    return request.post<Result>('/alipay/sync', null, { params })
  },
}
