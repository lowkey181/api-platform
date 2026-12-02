<template>
  <div class="my-trade-page">
    <div class="my-trade-head">
      <div>
        <h1 class="page-title">我的订单</h1>
        <p class="page-description">下单、支付、额度到账三段对照。付了钱额度没到，这里会标红。</p>
      </div>
      <el-button @click="loadActive">刷新</el-button>
    </div>

    <el-card shadow="never">
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <!-- 我的订单 -->
        <el-tab-pane label="我的订单" name="orders">
          <el-form :inline="true" :model="orderFilter" size="small" class="trade-filter">
            <el-form-item label="支付状态">
              <el-select v-model="orderFilter.payStatus" placeholder="全部" clearable style="width: 130px" @change="searchOrders">
                <el-option label="未支付" :value="0" />
                <el-option label="已支付" :value="1" />
                <el-option label="已取消" :value="2" />
              </el-select>
            </el-form-item>
            <el-form-item label="下单日期">
              <el-date-picker
                v-model="orderDateRange"
                type="daterange"
                start-placeholder="开始"
                end-placeholder="结束"
                value-format="YYYY-MM-DD"
                style="width: 240px"
                @change="searchOrders"
              />
            </el-form-item>
            <el-form-item>
              <el-button @click="resetOrders">重置</el-button>
            </el-form-item>
          </el-form>

          <el-table v-loading="loading" :data="orders" border style="width: 100%">
            <el-table-column prop="orderNo" label="订单号" min-width="180" show-overflow-tooltip>
              <template #default="scope">
                <div class="cell-copy">
                  <span>{{ scope.row.orderNo }}</span>
                  <el-button link size="small" @click="handleCopy(scope.row.orderNo)">复制</el-button>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="接口" min-width="140" show-overflow-tooltip>
              <template #default="scope">{{ scope.row.interfaceName || scope.row.interfaceId }}</template>
            </el-table-column>
            <el-table-column label="套餐" min-width="140" show-overflow-tooltip>
              <template #default="scope">{{ scope.row.productName || scope.row.productId }}</template>
            </el-table-column>
            <el-table-column label="金额" width="110" align="right">
              <template #default="scope">
                <span class="mono">{{ formatAmount(scope.row.totalAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="支付状态" width="110">
              <template #default="scope">
                <el-tag :type="payStatusTagType(scope.row.payStatus)" size="small">
                  {{ payStatusText(scope.row.payStatus) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="额度" width="120">
              <template #default="scope">
                <el-tag v-if="isQuotaMissing(scope.row)" type="danger" size="small">未到账</el-tag>
                <el-tag v-else-if="scope.row.quotaRecordId" type="success" size="small">已到账</el-tag>
                <span v-else class="muted">-</span>
              </template>
            </el-table-column>
            <el-table-column label="退款" width="100">
              <template #default="scope">
                <el-tag v-if="scope.row.refundStatus === 1" type="info" size="small">已退款</el-tag>
                <span v-else class="muted">-</span>
              </template>
            </el-table-column>
            <el-table-column prop="createTime" label="下单时间" width="170" />
            <el-table-column prop="payTime" label="支付时间" width="170" />
            <el-table-column label="操作" width="220" fixed="right">
              <template #default="scope">
                <el-button
                  v-if="isQuotaMissing(scope.row)"
                  link
                  size="small"
                  type="warning"
                  :loading="syncingId === scope.row.id"
                  @click="syncPaidOrder(scope.row)"
                >重新确认到账</el-button>
                <el-button
                  v-if="scope.row.payStatus === 0"
                  link
                  size="small"
                  type="primary"
                  :loading="payingId === scope.row.id"
                  @click="handlePay(scope.row)"
                >去支付</el-button>
                <el-button
                  v-if="scope.row.payStatus === 0"
                  link
                  size="small"
                  type="info"
                  :loading="cancellingId === scope.row.id"
                  @click="handleCancel(scope.row)"
                >取消</el-button>
                <el-button link size="small" @click="viewOrder(scope.row)">详情</el-button>
              </template>
            </el-table-column>
          </el-table>

          <el-empty v-if="!loading && orders.length === 0" description="还没有订单，去 API 市场看看" :image-size="90">
            <el-button type="primary" @click="goMarket">去 API 市场</el-button>
          </el-empty>
        </el-tab-pane>

        <!-- 我的额度 -->
        <el-tab-pane label="我的额度" name="recharges">
          <el-form :inline="true" size="small" class="trade-filter">
            <el-form-item label="到账日期">
              <el-date-picker
                v-model="rechargeDateRange"
                type="daterange"
                start-placeholder="开始"
                end-placeholder="结束"
                value-format="YYYY-MM-DD"
                style="width: 240px"
                @change="searchRecharges"
              />
            </el-form-item>
          </el-form>

          <el-table v-loading="loading" :data="recharges" border style="width: 100%">
            <el-table-column prop="orderNo" label="关联订单号" min-width="180" show-overflow-tooltip>
              <template #default="scope">
                <span>{{ scope.row.orderNo || scope.row.orderId }}</span>
              </template>
            </el-table-column>
            <el-table-column label="接口" min-width="160" show-overflow-tooltip>
              <template #default="scope">{{ scope.row.interfaceName || scope.row.interfaceId }}</template>
            </el-table-column>
            <el-table-column label="发放次数" width="110" align="right">
              <template #default="scope">
                <span class="mono">{{ fmtNum(scope.row.rechargeAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="发放前后额度" width="180">
              <template #default="scope">
                <span class="mono">{{ fmtNum(scope.row.balanceBefore) }}</span>
                <span class="muted"> → </span>
                <span class="mono">{{ fmtNum(scope.row.balanceAfter) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="来源" width="120">
              <template #default="scope">
                <span>{{ formatPayType(scope.row.payType) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="createTime" label="到账时间" width="170" />
          </el-table>

          <el-empty v-if="!loading && recharges.length === 0" description="暂无额度到账记录" :image-size="90">
            <el-button type="primary" @click="goMarket">去购买套餐</el-button>
          </el-empty>
        </el-tab-pane>
      </el-tabs>

      <div class="trade-pagination">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :page-sizes="[10, 20, 50]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
        />
      </div>
    </el-card>

    <el-dialog v-model="detailVisible" title="订单详情" width="640px">
      <el-descriptions v-if="detail" :column="2" border size="small">
        <el-descriptions-item label="订单号" :span="2">{{ detail.orderNo }}</el-descriptions-item>
        <el-descriptions-item label="接口">{{ detail.interfaceName || detail.interfaceId }}</el-descriptions-item>
        <el-descriptions-item label="套餐">{{ detail.productName || detail.productId }}</el-descriptions-item>
        <el-descriptions-item label="金额">{{ formatAmount(detail.totalAmount) }}</el-descriptions-item>
        <el-descriptions-item label="支付方式">{{ detail.paymentMethod || '-' }}</el-descriptions-item>
        <el-descriptions-item label="支付状态">
          <el-tag :type="payStatusTagType(detail.payStatus)" size="small">{{ payStatusText(detail.payStatus) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="额度到账">
          <template v-if="isQuotaMissing(detail)">
            <el-tag type="danger" size="small">已支付，额度待确认</el-tag>
            <el-button link type="warning" size="small" :loading="syncingId === detail.id" @click="syncPaidOrder(detail)">重新确认到账</el-button>
          </template>
          <el-tag v-else-if="detail.quotaRecordId" type="success" size="small">已到账</el-tag>
          <span v-else class="muted">-</span>
        </el-descriptions-item>
        <el-descriptions-item label="退款状态">
          <el-tag :type="detail.refundStatus === 1 ? 'info' : 'success'" size="small">
            {{ detail.refundStatus === 1 ? '已退款' : '未退款' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="退款时间">{{ detail.refundTime || '-' }}</el-descriptions-item>
        <el-descriptions-item label="下单时间">{{ detail.createTime || '-' }}</el-descriptions-item>
        <el-descriptions-item label="支付时间">{{ detail.payTime || '-' }}</el-descriptions-item>
        <el-descriptions-item label="支付宝交易号" :span="2">{{ detail.tradeNo || '-' }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { tradeApi } from '@/api/trade'
import type { AdminOrderItem, RechargeItem } from '@/api/trade'
import { orderApi } from '@/api/order'
import { copyText } from '@/utils/clipboard'
import { formatNumber, formatPayType } from '@/utils/format'
import { readErrorMessage, readServerMessage, submitPayForm } from '@/utils/pay'
import type { PaySyncResult } from '@/api/order'

type TabName = 'orders' | 'recharges'

const router = useRouter()
const activeTab = ref<TabName>('orders')
const loading = ref(false)
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const orders = ref<AdminOrderItem[]>([])
const recharges = ref<RechargeItem[]>([])

const detailVisible = ref(false)
const detail = ref<AdminOrderItem | null>(null)
const payingId = ref<number | null>(null)
const cancellingId = ref<number | null>(null)
const syncingId = ref<number | null>(null)

const orderFilter = reactive<Record<string, any>>({ payStatus: undefined })
const orderDateRange = ref<string[]>([])
const rechargeDateRange = ref<string[]>([])

// 请求序号：连点查询或切 tab 时丢弃过期响应，避免旧结果覆盖新结果
let requestSeq = 0

const loadOrders = async () => {
  loading.value = true
  const seq = ++requestSeq
  try {
    const params: Record<string, any> = {}
    if (orderFilter.payStatus !== undefined && orderFilter.payStatus !== null) {
      params.payStatus = orderFilter.payStatus
    }
    if (orderDateRange.value?.length === 2) {
      params.startDate = orderDateRange.value[0]
      params.endDate = orderDateRange.value[1]
    }
    const res = await tradeApi.myOrders(pageNum.value, pageSize.value, params)
    if (seq !== requestSeq) return
    orders.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const loadRecharges = async () => {
  loading.value = true
  const seq = ++requestSeq
  try {
    const params: Record<string, any> = {}
    if (rechargeDateRange.value?.length === 2) {
      params.startDate = rechargeDateRange.value[0]
      params.endDate = rechargeDateRange.value[1]
    }
    const res = await tradeApi.myRecharges(pageNum.value, pageSize.value, params)
    if (seq !== requestSeq) return
    recharges.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const loadActive = () => (activeTab.value === 'orders' ? loadOrders() : loadRecharges())

const searchOrders = () => {
  pageNum.value = 1
  loadOrders()
}
const searchRecharges = () => {
  pageNum.value = 1
  loadRecharges()
}
const resetOrders = () => {
  orderFilter.payStatus = undefined
  orderDateRange.value = []
  searchOrders()
}

const handleTabChange = () => loadActive()
const handleSizeChange = () => {
  pageNum.value = 1
  loadActive()
}
const handleCurrentChange = () => loadActive()

const handleCopy = async (text: string) => {
  const ok = await copyText(text || '')
  if (ok) ElMessage.success('已复制')
  else ElMessage.error('复制失败，请手动选择')
}

/** 未支付订单重新拉起支付：服务端按订单ID取金额，前端改不了价 */
const handlePay = async (row: AdminOrderItem) => {
  if (payingId.value !== null) return // 防重复点击，避免连开两个支付宝页面
  payingId.value = row.id
  try {
    // 先问一次支付宝：这笔订单是不是其实已经付了。
    // 异步通知收不到时本地还是「未支付」，直接拉起支付会撞 CONTEXT_INCONSISTENT。
    try {
      const sync = await orderApi.syncOrder({ orderId: row.id })
      // 拦截器已解包：sync 就是 {code,msg,data}，sync.data 是 payState 快照
      const state = sync.data as PaySyncResult | undefined
      if (state?.paid) {
        ElMessage.success(sync.msg || '该订单已支付，额度已到账')
        await loadOrders()
        return
      }
      if (state?.tradeStatus === 'TRADE_CLOSED') {
        ElMessage.warning('该订单在支付宝侧已关闭，请重新下单')
        await loadOrders()
        return
      }
    } catch {
      // 查单失败不阻断支付：支付宝网关抖动时仍应让用户能正常付款
    }

    const res = await orderApi.payOrder(row.id)
    const payload = typeof res.data === 'string' ? res.data : ''
    const contentType = String(res.headers?.['content-type'] || '')
    if (contentType.includes('application/json')) {
      ElMessage.error(readServerMessage(payload) || '服务端未返回支付表单')
      return
    }
    submitPayForm(payload)
  } catch (error: any) {
    ElMessage.error(`发起支付失败：${readErrorMessage(error)}`)
  } finally {
    payingId.value = null
  }
}

/** 已支付但没有到账流水时，使用服务端查单/幂等履约路径尝试补发。 */
const syncPaidOrder = async (row: AdminOrderItem) => {
  if (syncingId.value !== null) return
  syncingId.value = row.id
  try {
    const response = await orderApi.syncOrder({ orderId: row.id })
    ElMessage.success(response.msg || '已重新确认订单状态')
    await loadOrders()
    if (activeTab.value === 'recharges') await loadRecharges()
    const refreshed = orders.value.find(item => item.id === row.id)
    if (detail.value?.id === row.id && refreshed) detail.value = refreshed
    if (refreshed && !isQuotaMissing(refreshed)) {
      ElMessage.success('额度已到账，可在“我的接口授权”中查看')
    }
  } catch (error: any) {
    ElMessage.error(readErrorMessage(error) || '暂时无法确认到账，请稍后重试')
  } finally {
    syncingId.value = null
  }
}

const handleCancel = async (row: AdminOrderItem) => {
  try {
    await ElMessageBox.confirm(`取消订单 ${row.orderNo}？取消后需要重新下单。`, '取消订单', {
      type: 'warning',
      confirmButtonText: '确认取消',
      cancelButtonText: '再想想',
    })
  } catch {
    return
  }
  cancellingId.value = row.id
  try {
    const res = await tradeApi.cancelMyOrder(row.id)
    if (res.code === 200) {
      ElMessage.success(res.msg || '订单已取消')
    } else {
      // 取消失败多为「回调刚把订单置为已支付」，必须原样转达，不能笼统说"操作失败"
      ElMessage.error(res.msg || '取消失败')
    }
    await loadOrders()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.msg || '取消请求失败')
  } finally {
    cancellingId.value = null
  }
}

const viewOrder = (row: AdminOrderItem) => {
  detail.value = row
  detailVisible.value = true
}

const goMarket = () => router.push('/user/api-market')

/** 后端 BigDecimal 可能序列化成字符串，这里统一转 number 再走千分位；-1 是「无限额度」 */
const fmtNum = (value?: number | string | null) => {
  if (value === null || value === undefined || value === '') return '-'
  const num = typeof value === 'number' ? value : Number(value)
  if (Number.isNaN(num)) return '-'
  return num < 0 ? '无限' : formatNumber(num)
}


/** 判断订单是否已支付但尚无额度发放记录。 */
const isQuotaMissing = (row?: AdminOrderItem | null) => !!row && row.payStatus === 1 && !row.quotaRecordId

const payStatusText = (status?: number) => {
  if (status === 1) return '已支付'
  if (status === 2) return '已取消'
  return '未支付'
}
const payStatusTagType = (status?: number) => {
  if (status === 1) return 'success'
  if (status === 2) return 'info'
  return 'warning'
}

const formatAmount = (value?: number | string | null) => {
  if (value === null || value === undefined || value === '') return '-'
  const num = typeof value === 'number' ? value : Number(value)
  if (Number.isNaN(num)) return String(value)
  return `¥ ${num.toFixed(2)}`
}

onMounted(() => {
  loadOrders()
})
</script>

<style scoped>
.my-trade-page {
  max-width: 1180px;
  margin: 0 auto;
}
.my-trade-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}
.trade-filter {
  margin-bottom: 4px;
}
.trade-pagination {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
.cell-copy {
  display: flex;
  align-items: center;
  gap: 6px;
}
.mono {
  font-family: var(--font-mono, ui-monospace, monospace);
}
.muted {
  color: var(--muted);
}
@media (max-width: 680px) {
  .my-trade-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
