import request from '@/utils/request'
import type { Result } from '@/utils/request'

/**
 * 交易域查询参数。日期一律传 yyyy-MM-dd，
 * 后端 DateRangeUtil 会把结束日补到 23:59:59（否则选「今天」会漏掉当天数据）。
 */
export interface OrderAdminQuery {
  orderNo?: string
  userId?: number | string
  payStatus?: number
  startDate?: string
  endDate?: string
  /** true = 只看「已支付但额度未发放」的订单（payNotify 转人工的那批） */
  quotaMissing?: boolean
}

/** 订单行。username/interfaceName/productName/quotaRecordId 为后端联表补齐的字段 */
export interface AdminOrderItem {
  id: number
  orderNo: string
  userId: number
  username?: string
  interfaceId: number
  interfaceName?: string
  productId: number
  productName?: string
  totalAmount: number | string
  payStatus: number
  /** 退款状态：0 未退款 1 已退款 */
  refundStatus?: number
  refundTime?: string
  payTime?: string
  paymentMethod?: string
  createTime: string
  tradeNo?: string
  /** 额度发放流水主键；已支付但该字段为空 = 钱到了额度没到 */
  quotaRecordId?: number | null
}

export interface PayRecordQuery {
  userId?: number | string
  orderNo?: string
  tradeNo?: string
  startDate?: string
  endDate?: string
}

export interface PayRecordItem {
  id: number
  userId: number
  username?: string
  orderId: number
  orderNo: string
  transactionId?: string
  payAmount: number | string
  payType?: string
  payStatus: number
  createTime: string
  tradeNo?: string
}

export interface RechargeQuery {
  userId?: number | string
  orderId?: number | string
  startDate?: string
  endDate?: string
}

export interface RechargeItem {
  id: number
  userId: number
  username?: string
  orderId: number
  interfaceId: number
  interfaceName?: string
  rechargeAmount: number | string
  balanceBefore?: number | string
  balanceAfter?: number | string
  /** ⚠️ user_recharge.pay_type 是 tinyint（1=支付宝），不是字符串 */
  payType?: number | string
  createTime: string
  /** 联表补出的订单号，方便用户在两个 tab 之间对账 */
  orderNo?: string
}

/** 用户端「我的订单 / 我的额度」查询参数（不含 userId，后端强制取登录态） */
export interface MyTradeQuery {
  payStatus?: number
  startDate?: string
  endDate?: string
}

export interface RefundQuery {
  orderId?: number | string
  orderNo?: string
  userId?: number | string
  status?: number
  startDate?: string
  endDate?: string
}

export interface RefundItem {
  id: number
  orderId: number
  orderNo: string
  userId: number
  username?: string
  refundNo: string
  refundAmount: number | string
  reason?: string
  /** 0 处理中 1 成功 2 失败 */
  status: number
  /** 实际回收的调用次数 */
  reclaimedCount: number
  /** 应回收的调用次数 */
  expectedReclaim: number
  alipayTradeNo?: string
  failReason?: string
  operatorId?: number | null
  createTime: string
  finishTime?: string
}

export const tradeApi = {
  selectOrders: (pageNum: number, pageSize: number, query: OrderAdminQuery = {}) => {
    return request.get<Result>('/orderInfo/admin/selectPage', {
      params: { pageNum, pageSize, ...query },
    })
  },

  selectPayRecords: (pageNum: number, pageSize: number, query: PayRecordQuery = {}) => {
    return request.get<Result>('/payRecord/admin/selectPage', {
      params: { pageNum, pageSize, ...query },
    })
  },

  selectRecharges: (pageNum: number, pageSize: number, query: RechargeQuery = {}) => {
    return request.get<Result>('/userRecharge/admin/selectPage', {
      params: { pageNum, pageSize, ...query },
    })
  },

  selectRefunds: (pageNum: number, pageSize: number, query: RefundQuery = {}) => {
    return request.get<Result>('/orderRefund/admin/selectPage', {
      params: { pageNum, pageSize, ...query },
    })
  },

  /**
   * 发起退款。amount 不传表示全额退。
   * 后端会连带回收已发放的额度，回收数量在返回 msg 里说明。
   */
  refundOrder: (orderId: number, reason?: string, amount?: number | string) => {
    const params = new URLSearchParams()
    params.append('orderId', orderId.toString())
    if (reason) params.append('reason', reason)
    if (amount !== undefined && amount !== '') params.append('amount', String(amount))
    return request.post<Result>('/orderRefund/admin/refund', params)
  },

  myOrders: (pageNum: number, pageSize: number, query: MyTradeQuery = {}) => {
    return request.get<Result>('/orderInfo/my/selectPage', {
      params: { pageNum, pageSize, ...query },
    })
  },

  myRecharges: (pageNum: number, pageSize: number, query: MyTradeQuery = {}) => {
    return request.get<Result>('/userRecharge/my/selectPage', {
      params: { pageNum, pageSize, startDate: query.startDate, endDate: query.endDate },
    })
  },

  /**
   * 取消未支付订单。后端是条件更新（pay_status 0→2），
   * 若此刻支付宝回调刚好把订单置为已支付，这里会返回失败而不是把已支付单改坏。
   */
  cancelMyOrder: (orderId: number) => {
    const params = new URLSearchParams()
    params.append('orderId', orderId.toString())
    return request.post<Result>('/orderInfo/my/cancel', params)
  },
}
