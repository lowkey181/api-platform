<template>
  <div class="trade-page">
    <div class="trade-head">
      <div>
        <h1 class="page-title">交易管理</h1>
        <p class="page-description">订单、支付流水、额度发放三段对照。钱到了额度没到，在这里能被筛出来。</p>
      </div>
      <div class="trade-actions">
        <el-button @click="loadActive">刷新</el-button>
        <el-button type="danger" plain @click="showOnlyMissing">只看异常订单</el-button>
      </div>
    </div>

    <el-alert
      v-if="missingOnly"
      class="trade-alert"
      type="warning"
      show-icon
      :closable="false"
      title="正在筛选「已支付但额度未发放」的订单"
      description="支付回调里遇到套餐缺失或发放异常时会停止重试并转人工，这批订单会落在这里。处理完记得取消筛选看全量。"
    />

    <el-card shadow="never">
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <!-- 订单 -->
        <el-tab-pane label="订单" name="orders">
          <el-form :inline="true" :model="orderFilter" size="small" class="trade-filter">
            <el-form-item label="订单号">
              <el-input v-model="orderFilter.orderNo" placeholder="精确匹配" clearable style="width: 200px" @keyup.enter="searchOrders" />
            </el-form-item>
            <el-form-item label="用户ID">
              <el-input v-model="orderFilter.userId" placeholder="用户ID" clearable style="width: 120px" @keyup.enter="searchOrders" />
            </el-form-item>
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
                @change="onOrderDateChange"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="searchOrders">查询</el-button>
              <el-button @click="resetOrders">重置</el-button>
            </el-form-item>
          </el-form>

          <el-table v-loading="loading" :data="orders" border style="width: 100%">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="orderNo" label="订单号" min-width="180" show-overflow-tooltip />
            <el-table-column label="用户" width="140">
              <template #default="scope">
                <span>{{ scope.row.username || scope.row.userId }}</span>
              </template>
            </el-table-column>
            <el-table-column label="接口" min-width="140" show-overflow-tooltip>
              <template #default="scope">{{ scope.row.interfaceName || scope.row.interfaceId }}</template>
            </el-table-column>
            <el-table-column label="套餐" min-width="140" show-overflow-tooltip>
              <template #default="scope">{{ scope.row.productName || scope.row.productId }}</template>
            </el-table-column>
            <el-table-column label="金额" width="100" align="right">
              <template #default="scope">
                <span class="mono">{{ formatAmount(scope.row.totalAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="支付状态" width="120">
              <template #default="scope">
                <el-tag :type="payStatusTagType(scope.row.payStatus)" size="small">{{ payStatusText(scope.row.payStatus) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="额度" width="120">
              <template #default="scope">
                <el-tag v-if="isQuotaMissing(scope.row)" type="danger" size="small">未发放</el-tag>
                <el-tag v-else-if="scope.row.quotaRecordId" type="success" size="small">已发放</el-tag>
                <span v-else class="muted">-</span>
              </template>
            </el-table-column>
            <el-table-column label="退款" width="100">
              <template #default="scope">
                <el-tag v-if="scope.row.refundStatus === 1" type="info" size="small">已退款</el-tag>
                <span v-else class="muted">-</span>
              </template>
            </el-table-column>
            <el-table-column prop="payTime" label="支付时间" width="170" />
            <el-table-column prop="createTime" label="下单时间" width="170" />
            <el-table-column label="操作" width="230" fixed="right">
              <template #default="scope">
                <el-button link size="small" type="primary" @click="viewOrder(scope.row)">详情</el-button>
                <el-button
                  v-if="scope.row.payStatus === 0"
                  link
                  size="small"
                  type="warning"
                  :loading="syncingId === scope.row.id"
                  @click="handleSyncPay(scope.row)"
                >同步支付状态</el-button>
                <el-button
                  v-if="isRefundable(scope.row)"
                  link
                  size="small"
                  type="danger"
                  :loading="refunding"
                  @click="handleRefund(scope.row)"
                >退款</el-button>
              </template>
            </el-table-column>
          </el-table>

          <el-empty v-if="!loading && orders.length === 0" description="没有符合条件的订单" :image-size="90" />
        </el-tab-pane>

        <!-- 支付流水 -->
        <el-tab-pane label="支付流水" name="payRecords">
          <el-form :inline="true" :model="payFilter" size="small" class="trade-filter">
            <el-form-item label="订单号">
              <el-input v-model="payFilter.orderNo" placeholder="商户订单号" clearable style="width: 200px" @keyup.enter="searchPayRecords" />
            </el-form-item>
            <el-form-item label="支付宝交易号">
              <el-input v-model="payFilter.tradeNo" placeholder="用于对账反查" clearable style="width: 200px" @keyup.enter="searchPayRecords" />
            </el-form-item>
            <el-form-item label="用户ID">
              <el-input v-model="payFilter.userId" placeholder="用户ID" clearable style="width: 120px" @keyup.enter="searchPayRecords" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="searchPayRecords">查询</el-button>
              <el-button @click="resetPayRecords">重置</el-button>
            </el-form-item>
          </el-form>

          <el-table v-loading="loading" :data="payRecords" border style="width: 100%">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="orderNo" label="订单号" min-width="180" show-overflow-tooltip />
            <el-table-column prop="orderId" label="订单ID" width="90" />
            <el-table-column label="用户" width="140">
              <template #default="scope">
                <span>{{ scope.row.username || scope.row.userId }}</span>
              </template>
            </el-table-column>
            <el-table-column label="支付金额" width="110" align="right">
              <template #default="scope">
                <span class="mono">{{ formatAmount(scope.row.payAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="payType" label="支付方式" width="110" />
            <el-table-column label="状态" width="100">
              <template #default="scope">
                <el-tag :type="scope.row.payStatus === 1 ? 'success' : 'danger'" size="small">
                  {{ scope.row.payStatus === 1 ? '成功' : '失败' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="tradeNo" label="支付宝交易号" min-width="180" show-overflow-tooltip />
            <el-table-column prop="createTime" label="到账时间" width="170" />
          </el-table>

          <el-empty v-if="!loading && payRecords.length === 0" description="暂无支付流水" :image-size="90" />
        </el-tab-pane>

        <!-- 额度发放 -->
        <el-tab-pane label="额度发放" name="recharges">
          <el-form :inline="true" :model="rechargeFilter" size="small" class="trade-filter">
            <el-form-item label="用户ID">
              <el-input v-model="rechargeFilter.userId" placeholder="用户ID" clearable style="width: 120px" @keyup.enter="searchRecharges" />
            </el-form-item>
            <el-form-item label="订单ID">
              <el-input v-model="rechargeFilter.orderId" placeholder="关联订单ID" clearable style="width: 140px" @keyup.enter="searchRecharges" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="searchRecharges">查询</el-button>
              <el-button @click="resetRecharges">重置</el-button>
            </el-form-item>
          </el-form>

          <el-table v-loading="loading" :data="recharges" border style="width: 100%">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column label="用户" width="140">
              <template #default="scope">
                <span>{{ scope.row.username || scope.row.userId }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="orderId" label="订单ID" width="90" />
            <el-table-column label="接口" min-width="160" show-overflow-tooltip>
              <template #default="scope">{{ scope.row.interfaceName || scope.row.interfaceId }}</template>
            </el-table-column>
            <el-table-column label="发放次数" width="110" align="right">
              <template #default="scope">
                <span class="mono">{{ formatNumber(scope.row.rechargeAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="发放前后额度" width="180">
              <template #default="scope">
                <span class="mono">{{ formatNumber(scope.row.balanceBefore) }}</span>
                <span class="muted"> → </span>
                <span class="mono">{{ formatNumber(scope.row.balanceAfter) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="来源" width="110">
              <template #default="scope">
                <span>{{ formatPayType(scope.row.payType) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="createTime" label="发放时间" width="170" />
          </el-table>

          <el-empty v-if="!loading && recharges.length === 0" description="暂无额度发放记录" :image-size="90" />
        </el-tab-pane>

        <!-- 退款记录 -->
        <el-tab-pane label="退款记录" name="refunds">
          <el-form :inline="true" :model="refundFilter" size="small" class="trade-filter">
            <el-form-item label="订单ID">
              <el-input v-model="refundFilter.orderId" placeholder="订单ID" clearable style="width: 120px" @keyup.enter="searchRefunds" />
            </el-form-item>
            <el-form-item label="用户ID">
              <el-input v-model="refundFilter.userId" placeholder="用户ID" clearable style="width: 120px" @keyup.enter="searchRefunds" />
            </el-form-item>
            <el-form-item label="状态">
              <el-select v-model="refundFilter.status" placeholder="全部" clearable style="width: 120px" @change="searchRefunds">
                <el-option label="处理中" :value="0" />
                <el-option label="成功" :value="1" />
                <el-option label="失败" :value="2" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="searchRefunds">查询</el-button>
              <el-button @click="resetRefunds">重置</el-button>
            </el-form-item>
          </el-form>

          <el-table v-loading="loading" :data="refunds" border style="width: 100%">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="refundNo" label="退款单号" min-width="170" show-overflow-tooltip />
            <el-table-column prop="orderNo" label="订单号" min-width="170" show-overflow-tooltip />
            <el-table-column label="用户" width="140">
              <template #default="scope">
                <span>{{ scope.row.username || scope.row.userId }}</span>
              </template>
            </el-table-column>
            <el-table-column label="退款金额" width="110" align="right">
              <template #default="scope">
                <span class="mono">{{ formatAmount(scope.row.refundAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="scope">
                <el-tag :type="refundStatusTagType(scope.row.status)" size="small">
                  {{ refundStatusText(scope.row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="额度回收" width="130">
              <template #default="scope">
                <span class="mono">{{ scope.row.reclaimedCount ?? 0 }} / {{ scope.row.expectedReclaim ?? 0 }}</span>
              </template>
            </el-table-column>
            <el-table-column label="原因" min-width="160" show-overflow-tooltip>
              <template #default="scope">
                <span>{{ scope.row.failReason || scope.row.reason || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="operatorId" label="操作员" width="90" />
            <el-table-column prop="createTime" label="发起时间" width="170" />
          </el-table>

          <el-empty v-if="!loading && refunds.length === 0" description="暂无退款记录" :image-size="90" />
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
        <el-descriptions-item label="订单ID">{{ detail.id }}</el-descriptions-item>
        <el-descriptions-item label="订单号">{{ detail.orderNo }}</el-descriptions-item>
        <el-descriptions-item label="用户">{{ detail.username || detail.userId }}</el-descriptions-item>
        <el-descriptions-item label="用户ID">{{ detail.userId }}</el-descriptions-item>
        <el-descriptions-item label="接口">{{ detail.interfaceName || detail.interfaceId }}</el-descriptions-item>
        <el-descriptions-item label="接口ID">{{ detail.interfaceId }}</el-descriptions-item>
        <el-descriptions-item label="套餐">{{ detail.productName || detail.productId }}</el-descriptions-item>
        <el-descriptions-item label="套餐ID">{{ detail.productId }}</el-descriptions-item>
        <el-descriptions-item label="金额">{{ formatAmount(detail.totalAmount) }}</el-descriptions-item>
        <el-descriptions-item label="支付方式">{{ detail.paymentMethod || '-' }}</el-descriptions-item>
        <el-descriptions-item label="支付状态">
          <el-tag :type="payStatusTagType(detail.payStatus)" size="small">{{ payStatusText(detail.payStatus) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="额度发放">
              <el-tag v-if="isQuotaMissing(detail)" type="danger" size="small">未发放，需人工处理</el-tag>
              <el-tag v-else-if="detail.quotaRecordId" type="success" size="small">已发放</el-tag>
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
import { ElMessage, ElMessageBox } from 'element-plus'
import { tradeApi } from '@/api/trade'
import type { AdminOrderItem, PayRecordItem, RechargeItem, RefundItem } from '@/api/trade'
import { orderApi } from '@/api/order'
import type { PaySyncResult } from '@/api/order'
import { readErrorMessage } from '@/utils/pay'
import { formatNumber, formatPayType } from '@/utils/format'

type TabName = 'orders' | 'payRecords' | 'recharges' | 'refunds'

const activeTab = ref<TabName>('orders')
const loading = ref(false)

const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const orders = ref<AdminOrderItem[]>([])
const payRecords = ref<PayRecordItem[]>([])
const recharges = ref<RechargeItem[]>([])
const refunds = ref<RefundItem[]>([])

const missingOnly = ref(false)
const refunding = ref(false)
const detailVisible = ref(false)
const detail = ref<AdminOrderItem | null>(null)

const orderDateRange = ref<string[]>([])
const orderFilter = reactive<Record<string, any>>({ orderNo: '', userId: '', payStatus: undefined })
const payFilter = reactive<Record<string, any>>({ orderNo: '', tradeNo: '', userId: '' })
const rechargeFilter = reactive<Record<string, any>>({ userId: '', orderId: '' })
const refundFilter = reactive<Record<string, any>>({ orderId: '', userId: '', status: undefined })

// 请求序号：连点查询时丢弃过期响应，避免结果被旧请求覆盖
let requestSeq = 0

const cleanParams = (obj: Record<string, any>) => {
  const params: Record<string, any> = {}
  for (const [key, value] of Object.entries(obj)) {
    if (value !== '' && value !== undefined && value !== null) params[key] = value
  }
  return params
}

const loadOrders = async () => {
  loading.value = true
  const seq = ++requestSeq
  try {
    const params: Record<string, any> = { ...cleanParams(orderFilter) }
    if (orderDateRange.value?.length === 2) {
      params.startDate = orderDateRange.value[0]
      params.endDate = orderDateRange.value[1]
    }
    if (missingOnly.value) params.quotaMissing = true

    const res = await tradeApi.selectOrders(pageNum.value, pageSize.value, params)
    if (seq !== requestSeq) return
    orders.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const loadPayRecords = async () => {
  loading.value = true
  const seq = ++requestSeq
  try {
    const res = await tradeApi.selectPayRecords(pageNum.value, pageSize.value, cleanParams(payFilter))
    if (seq !== requestSeq) return
    payRecords.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const loadRecharges = async () => {
  loading.value = true
  const seq = ++requestSeq
  try {
    const res = await tradeApi.selectRecharges(pageNum.value, pageSize.value, cleanParams(rechargeFilter))
    if (seq !== requestSeq) return
    recharges.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const loadRefunds = async () => {
  loading.value = true
  const seq = ++requestSeq
  try {
    const res = await tradeApi.selectRefunds(pageNum.value, pageSize.value, cleanParams(refundFilter))
    if (seq !== requestSeq) return
    refunds.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const loadActive = () => {
  if (activeTab.value === 'orders') return loadOrders()
  if (activeTab.value === 'payRecords') return loadPayRecords()
  if (activeTab.value === 'refunds') return loadRefunds()
  return loadRecharges()
}

const resetPaging = () => {
  pageNum.value = 1
}

const searchOrders = () => {
  resetPaging()
  loadOrders()
}
const searchPayRecords = () => {
  resetPaging()
  loadPayRecords()
}
const searchRecharges = () => {
  resetPaging()
  loadRecharges()
}

const resetOrders = () => {
  orderFilter.orderNo = ''
  orderFilter.userId = ''
  orderFilter.payStatus = undefined
  orderDateRange.value = []
  missingOnly.value = false
  searchOrders()
}
const resetPayRecords = () => {
  payFilter.orderNo = ''
  payFilter.tradeNo = ''
  payFilter.userId = ''
  searchPayRecords()
}
const resetRecharges = () => {
  rechargeFilter.userId = ''
  rechargeFilter.orderId = ''
  searchRecharges()
}
const searchRefunds = () => {
  resetPaging()
  loadRefunds()
}
const resetRefunds = () => {
  refundFilter.orderId = ''
  refundFilter.userId = ''
  refundFilter.status = undefined
  searchRefunds()
}

/** 发起退款并显示服务端返回的退款及额度回收结果。 */
const handleRefund = async (row: AdminOrderItem) => {
  try {
    await ElMessageBox.confirm(
      `将对订单 ${row.orderNo}（实付 ${formatAmount(row.totalAmount)}）发起退款。` +
        `若该订单此前已退过一部分，本次按剩余可退金额退还。同时回收该订单发放的调用额度。`,
      '确认退款',
      { type: 'warning', confirmButtonText: '继续', cancelButtonText: '取消' },
    )
  } catch {
    return // 用户取消
  }

  let reason = ''
  try {
    const prompted = await ElMessageBox.prompt('退款原因（可选，会同步给支付宝）', '退款原因', {
      inputPlaceholder: '例如：套餐发放异常，转人工退款',
      confirmButtonText: '确认退款',
      cancelButtonText: '取消',
    })
    reason = String(prompted.value || '').trim()
  } catch {
    return // 用户取消
  }

  refunding.value = true
  try {
    const res = await tradeApi.refundOrder(row.id, reason || undefined)
    if (res.code === 200) {
      ElMessage.success(res.msg || '退款成功')
    } else {
      ElMessage.error(res.msg || '退款失败')
    }
    // 按顺序刷新订单和退款记录，避免请求序号丢弃较早的响应。
    resetPaging()
    await loadOrders()
    activeTab.value = 'refunds'
    await loadRefunds()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.msg || '退款请求失败')
  } finally {
    refunding.value = false
  }
}

/** 查询支付宝支付状态，并为已支付但未履约的订单补发额度。 */
const syncingId = ref<number | null>(null)
const handleSyncPay = async (row: AdminOrderItem) => {
  if (syncingId.value !== null) return
  syncingId.value = row.id
  try {
    const res = await orderApi.syncOrder({ orderId: row.id })
    // 响应拦截器已解包响应体。
    const state = res.data as PaySyncResult | undefined
    if (state?.paid) {
      ElMessage.success(res.msg || '该订单已支付，额度已补发')
    } else {
      // 未支付状态由接口正常返回；请求错误在 catch 中处理。
      ElMessage.info(res.msg || '支付宝侧尚未确认付款')
    }
    await loadOrders()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.msg || `同步失败：${readErrorMessage(error)}`)
  } finally {
    syncingId.value = null
  }
}

/** 已支付且未退款的订单可以退款。 */
const isRefundable = (row?: AdminOrderItem | null) =>
  !!row && row.payStatus === 1 && row.refundStatus !== 1

const onOrderDateChange = () => searchOrders()

const handleTabChange = () => {
  resetPaging()
  // 异常订单筛选仅适用于订单页。
  missingOnly.value = false
  loadActive()
}

const handleSizeChange = () => {
  resetPaging()
  loadActive()
}
const handleCurrentChange = () => loadActive()

const showOnlyMissing = () => {
  missingOnly.value = !missingOnly.value
  activeTab.value = 'orders'
  resetPaging()
  loadOrders()
}

const viewOrder = (row: AdminOrderItem) => {
  detail.value = row
  detailVisible.value = true
}

/** 判断订单是否已支付但尚无额度发放记录。 */
const isQuotaMissing = (row?: AdminOrderItem | null) =>
  !!row && row.payStatus === 1 && !row.quotaRecordId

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

const refundStatusText = (status?: number) => {
  if (status === 1) return '成功'
  if (status === 2) return '失败'
  return '处理中'
}
const refundStatusTagType = (status?: number) => {
  if (status === 1) return 'success'
  if (status === 2) return 'danger'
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
.trade-page {
  max-width: 1280px;
  margin: 0 auto;
}
.trade-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}
.trade-actions {
  display: flex;
  gap: 10px;
  flex: none;
}
.trade-alert {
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
.mono {
  font-family: var(--font-mono, ui-monospace, monospace);
}
.muted {
  color: var(--muted);
}
@media (max-width: 680px) {
  .trade-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
