<template>
  <div class="availability-page">
    <header class="page-header">
      <div>
        <h1>接口可用性</h1>
        <p>按最近 24 小时的真实调用记录统计。未发生调用的接口会显示为“暂无数据”。</p>
      </div>
      <el-button :loading="loading" @click="loadData">刷新数据</el-button>
    </header>

    <section class="summary" aria-label="接口状态汇总">
      <div class="summary-item"><span>正常</span><strong>{{ healthyCount }}</strong></div>
      <div class="summary-item"><span>需关注</span><strong class="warning-value">{{ attentionCount }}</strong></div>
      <div class="summary-item"><span>暂无数据</span><strong>{{ unknownCount }}</strong></div>
      <div class="summary-item"><span>已上架接口</span><strong>{{ items.length }}</strong></div>
    </section>

    <el-alert
      v-if="error"
      title="可用性数据加载失败"
      description="请检查管理服务和数据库连接后重试。"
      type="error"
      show-icon
      :closable="false"
      class="load-error"
    >
      <template #default><el-button size="small" type="danger" plain @click="loadData">重试</el-button></template>
    </el-alert>

    <el-table v-loading="loading" :data="items" row-key="interfaceId" class="availability-table">
      <el-table-column label="接口" min-width="220">
        <template #default="scope">
          <div class="interface-cell">
            <strong>{{ scope.row.interfaceName || `接口 #${scope.row.interfaceId}` }}</strong>
            <span>{{ scope.row.method }} · {{ scope.row.requestPath }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="125">
        <template #default="scope">
          <el-tag :type="healthType(scope.row)" effect="plain">{{ healthLabel(scope.row) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="totalCalls" label="调用量" width="105" />
      <el-table-column label="成功率" width="120">
        <template #default="scope">{{ successRate(scope.row) }}</template>
      </el-table-column>
      <el-table-column label="5xx 错误" width="110">
        <template #default="scope">
          <span :class="{ 'error-count': scope.row.serverErrorCalls > 0 }">{{ scope.row.serverErrorCalls }}</span>
        </template>
      </el-table-column>
      <el-table-column label="平均耗时" width="125">
        <template #default="scope">
          {{ scope.row.averageLatencyMs == null ? '—' : `${scope.row.averageLatencyMs} ms` }}
        </template>
      </el-table-column>
      <el-table-column label="最近调用" min-width="175">
        <template #default="scope">{{ scope.row.lastCallTime || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="115" fixed="right">
        <template #default="scope">
          <el-button link type="primary" @click="openLogs(scope.row.interfaceId)">查看调用日志</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-empty v-if="!loading && !error && items.length === 0" description="当前没有已上架接口" :image-size="90" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { callLogApi, type ApiAvailabilityItem } from '@/api/callLog'

const router = useRouter()
const items = ref<ApiAvailabilityItem[]>([])
const loading = ref(false)
const error = ref(false)

const noDataCount = (item: ApiAvailabilityItem) => item.totalCalls === 0
const hasErrors = (item: ApiAvailabilityItem) => item.serverErrorCalls > 0
const healthyCount = computed(() => items.value.filter(item => !noDataCount(item) && !hasErrors(item)).length)
const attentionCount = computed(() => items.value.filter(item => !noDataCount(item) && hasErrors(item)).length)
const unknownCount = computed(() => items.value.filter(noDataCount).length)

const healthLabel = (item: ApiAvailabilityItem) => noDataCount(item) ? '暂无数据' : hasErrors(item) ? '需关注' : '正常'
const healthType = (item: ApiAvailabilityItem) => noDataCount(item) ? 'info' : hasErrors(item) ? 'warning' : 'success'
const successRate = (item: ApiAvailabilityItem) => item.totalCalls === 0
  ? '—'
  : `${((item.successfulCalls / item.totalCalls) * 100).toFixed(1)}%`

const loadData = async () => {
  loading.value = true
  error.value = false
  try {
    const response = await callLogApi.availability()
    items.value = response.data || []
  } catch {
    error.value = true
  } finally {
    loading.value = false
  }
}

const openLogs = (interfaceId: number) => router.push({ path: '/admin/call-log', query: { interfaceId } })

onMounted(loadData)
</script>

<style scoped>
.availability-page { max-width: 1500px; margin: 0 auto; }
.page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 20px; }
.page-header h1 { margin: 0; color: var(--ink); font-size: 21px; font-weight: 650; }
.page-header p { margin: 6px 0 0; color: var(--muted); font-size: 13px; line-height: 1.5; }
.summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); border: 1px solid var(--line); background: var(--paper); margin-bottom: 16px; }
.summary-item { min-height: 76px; padding: 14px 18px; display: flex; align-items: center; justify-content: space-between; border-right: 1px solid var(--line); }
.summary-item:last-child { border-right: 0; }
.summary-item span { color: var(--muted); font-size: 13px; }
.summary-item strong { color: var(--ink); font-size: 22px; font-variant-numeric: tabular-nums; }
.summary-item .warning-value { color: var(--amber); }
.load-error { margin-bottom: 14px; }
.availability-table { width: 100%; }
.interface-cell { display: flex; min-width: 0; flex-direction: column; gap: 3px; }
.interface-cell strong { overflow: hidden; color: var(--ink); text-overflow: ellipsis; white-space: nowrap; }
.interface-cell span { overflow: hidden; color: var(--muted); font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.error-count { color: var(--rust); font-weight: 650; }
@media (max-width: 720px) {
  .page-header { align-items: flex-start; }
  .page-header h1 { font-size: 19px; }
  .summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .summary-item:nth-child(2) { border-right: 0; }
  .summary-item:nth-child(-n+2) { border-bottom: 1px solid var(--line); }
}
</style>
