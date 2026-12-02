<template>
  <div class="pay-success">
    <el-card v-loading="loading" class="result-card" shadow="never">
      <!-- 已支付：额度已到账 -->
      <el-result
        v-if="phase === 'paid'"
        icon="success"
        title="支付成功"
        :sub-title="message || '额度已发放，可以到「我的接口」查看调用次数'"
      >
        <template #extra>
          <div class="order-no">
            <span class="label">订单号</span>
            <span class="mono">{{ orderNo }}</span>
            <el-button link size="small" type="primary" @click="doCopy">复制</el-button>
          </div>
          <div class="actions">
            <el-button type="primary" @click="goMyOrders">查看我的订单</el-button>
            <el-button @click="goMarket">继续逛 API 市场</el-button>
          </div>
        </template>
      </el-result>

      <!-- 还没付完：买家未完成支付，或支付宝侧尚无交易记录 -->
      <el-result
        v-else-if="phase === 'waiting'"
        icon="info"
        title="支付尚未完成"
        :sub-title="message || '支付宝暂未确认这笔订单的付款结果。若你已完成付款，稍等几秒点「重新确认」即可到账。'"
      >
        <template #extra>
          <div class="order-no">
            <span class="label">订单号</span>
            <span class="mono">{{ orderNo }}</span>
          </div>
          <div class="actions">
            <el-button type="primary" :loading="loading" @click="confirm">重新确认</el-button>
            <el-button @click="goMyOrders">查看我的订单</el-button>
          </div>
        </template>
      </el-result>

      <!-- 交易已关闭：不能再拉起支付，否则会撞 CONTEXT_INCONSISTENT -->
      <el-result
        v-else-if="phase === 'closed'"
        icon="warning"
        title="该订单已关闭"
        :sub-title="message || '这笔交易在支付宝侧已关闭，无法继续支付，请重新下单。'"
      >
        <template #extra>
          <div class="actions">
            <el-button type="primary" @click="goMarket">重新下单</el-button>
            <el-button @click="goMyOrders">查看我的订单</el-button>
          </div>
        </template>
      </el-result>

      <!-- 查询失败 -->
      <el-result v-else icon="error" title="无法确认支付结果" :sub-title="message || '请稍后重试'">
        <template #extra>
          <div class="actions">
            <el-button type="primary" :loading="loading" @click="confirm">重试</el-button>
            <el-button @click="goMyOrders">查看我的订单</el-button>
          </div>
        </template>
      </el-result>
    </el-card>

    <p class="tip">
      页面展示的状态由服务端向支付宝主动查询得出。支付宝的异步通知在开发环境经常收不到
      （内网穿透域名变更、localhost 不可达等），所以这里不依赖回调，而是直接问支付宝。
    </p>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { orderApi } from '@/api/order'
import type { PaySyncResult } from '@/api/order'
import { copyText } from '@/utils/clipboard'
import { readErrorMessage } from '@/utils/pay'

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const state = ref<PaySyncResult | null>(null)
const message = ref('')
/** 查询本身失败（网络/网关），区别于「查到了但没付钱」 */
const failed = ref(false)

type Phase = 'paid' | 'waiting' | 'closed' | 'error'

const phase = computed<Phase>(() => {
  if (failed.value || !state.value) return 'error'
  if (state.value.paid) return 'paid'
  if (state.value.tradeStatus === 'TRADE_CLOSED') return 'closed'
  return 'waiting'
})

/**
 * 订单号优先取支付宝同步跳转带回来的 out_trade_no。
 * 注意：这个参数来自浏览器地址栏、不可信，所以只用于「定位哪笔订单」，
 * 真正的支付结论一律以服务端查单结果为准。
 */
const orderNo = computed(() => {
  const fromQuery = route.query.out_trade_no
  const raw = typeof fromQuery === 'string' ? fromQuery : ''
  return raw || state.value?.orderNo || ''
})

const confirm = async () => {
  const no = String(route.query.out_trade_no || state.value?.orderNo || '')
  if (!no) {
    failed.value = true
    message.value = '缺少订单号，无法确认支付结果'
    return
  }
  loading.value = true
  failed.value = false
  try {
    const res = await orderApi.syncOrder({ orderNo: no })
    // 注意：request.ts 的响应拦截器已经把 {code,msg,data} 解包并直接返回，
    // 所以这里 res 就是信封本身，res.data 才是 payState 快照。多剥一层会永远是 undefined。
    state.value = (res.data as PaySyncResult) || null
    message.value = res.msg || ''
    if (!state.value) {
      failed.value = true
      message.value = message.value || '未能获取支付结果'
    }
  } catch (error: any) {
    failed.value = true
    message.value = readErrorMessage(error)
  } finally {
    loading.value = false
  }
}

const doCopy = async () => {
  const ok = await copyText(orderNo.value)
  ElMessage[ok ? 'success' : 'error'](ok ? '订单号已复制' : '复制失败，请手动选择')
}

const goMyOrders = () => router.push('/user/my-orders')
const goMarket = () => router.push('/user/api-market')

onMounted(confirm)
</script>

<style scoped>
.pay-success {
  max-width: 720px;
  margin: 0 auto;
}

.result-card {
  margin-top: 24px;
}

.order-no {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  margin-bottom: 16px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.order-no .label {
  color: var(--el-text-color-secondary);
}

.actions {
  display: flex;
  justify-content: center;
  gap: 12px;
}

.tip {
  margin: 16px 4px 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--el-text-color-secondary);
}
</style>
