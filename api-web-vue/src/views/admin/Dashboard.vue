<template>
  <main class="dashboard">
    <header class="page-head">
      <div>
        <p class="eyebrow">ADMINISTRATION</p>
        <h1>运营概览</h1>
        <p class="page-subtitle">平台运行与待处理事项 · {{ todayLabel }}</p>
      </div>
      <div class="head-actions">
        <span v-if="updatedAt" class="updated-at">更新于 {{ updatedAt }}</span>
        <el-button :loading="loading" @click="loadDashboard">
          <el-icon><Refresh /></el-icon><span>刷新</span>
        </el-button>
      </div>
    </header>

    <section class="metrics" aria-label="平台关键指标">
      <article v-for="metric in metrics" :key="metric.key" class="metric" :class="{ 'metric-alert': metric.alert }">
        <span class="metric-label">{{ metric.label }}</span>
        <strong class="metric-value" :aria-busy="loading">{{ metric.value }}</strong>
        <span class="metric-hint">{{ metric.hint }}</span>
      </article>
    </section>

    <el-alert
      v-if="failedSources.length"
      class="data-warning"
      type="warning"
      show-icon
      :closable="false"
      :title="`${failedSources.join('、')}加载失败，其他数据仍可使用`"
    >
      <template #default><el-button link type="primary" @click="loadDashboard">重试</el-button></template>
    </el-alert>

    <section class="charts-grid" aria-label="调用趋势与状态分布">
      <article class="panel chart-panel">
        <div class="panel-heading">
          <div><p class="section-kicker">每日调用量</p><h2>近 7 天调用趋势</h2></div>
          <span class="chart-unit">次 / 天</span>
        </div>
        <div v-if="trendLoading && !trendLoaded" class="chart-state"><el-skeleton animated :rows="3" /></div>
        <div v-else-if="trendError" class="chart-state chart-error">
          <span>趋势数据加载失败</span><el-button link type="primary" @click="loadTrend">重试</el-button>
        </div>
        <div v-else-if="!trendHasCalls" class="chart-state chart-empty">近 7 天暂无调用记录</div>
        <div v-else class="trend-chart">
          <div class="trend-summary">
            <div class="trend-total"><strong>{{ formatNumber(trendTotal) }}</strong><span>近 7 天合计</span></div>
            <div v-if="latestTrendPoint" class="trend-latest"><span>今日</span><strong>{{ formatNumber(latestTrendPoint.value) }}</strong></div>
          </div>
          <svg class="trend-svg" viewBox="0 0 600 190" role="img" aria-label="最近七天每日调用量折线图" preserveAspectRatio="none">
            <line v-for="y in [30, 70, 110, 150]" :key="y" x1="38" :y1="y" x2="590" :y2="y" class="grid-line" />
            <text v-for="guide in trendGuides" :key="guide.y" x="30" :y="guide.y + 4" text-anchor="end" class="axis-label">{{ guide.label }}</text>
            <defs>
              <linearGradient id="trend-fill" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stop-color="var(--signal)" stop-opacity=".16" />
                <stop offset="100%" stop-color="var(--signal)" stop-opacity=".01" />
              </linearGradient>
            </defs>
            <path :d="trendAreaPath" class="trend-area" />
            <polyline :points="trendLinePoints" class="trend-line" />
            <circle v-for="point in trendPoints" :key="point.date" :cx="point.x" :cy="point.y" :r="point.date === latestTrendPoint?.date ? 5 : 3.5" class="trend-point" :class="{ 'is-latest': point.date === latestTrendPoint?.date }"><title>{{ point.date }}：{{ formatNumber(point.value) }} 次</title></circle>
          </svg>
          <div class="trend-labels"><span v-for="point in trendPoints" :key="point.date">{{ point.shortDate }}</span></div>
          <p v-if="trendPartial" class="chart-note trend-note">部分日期数据暂不可用，当前趋势仅供参考。</p>
        </div>
      </article>

      <article class="panel chart-panel">
        <div class="panel-heading">
          <div><p class="section-kicker">已上架接口</p><h2>近 24 小时状态分布</h2></div>
          <span class="chart-unit">{{ formatNumber(totalRecentCalls) }} 次</span>
        </div>
        <div v-if="availabilityLoading && !availabilityLoaded" class="chart-state"><el-skeleton animated :rows="3" /></div>
        <div v-else-if="availabilityError" class="chart-state chart-error">
          <span>状态分布加载失败</span><el-button link type="primary" @click="loadAvailability">重试</el-button>
        </div>
        <div v-else-if="totalRecentCalls === 0" class="chart-state chart-empty">近 24 小时暂无调用记录</div>
        <div v-else class="distribution-chart">
          <div class="donut" role="img" :aria-label="`近 24 小时成功 ${formatNumber(statusDistribution.success)} 次，5xx 错误 ${formatNumber(statusDistribution.serverError)} 次，其他 ${formatNumber(statusDistribution.other)} 次`">
            <svg viewBox="0 0 160 160" aria-hidden="true" class="donut-svg">
              <circle cx="80" cy="80" r="59" class="donut-track" />
              <path v-for="segment in donutSegments" :key="segment.key" :d="segment.path" class="donut-segment" :class="`segment-${segment.key}`" />
            </svg>
            <div class="donut-center"><strong>{{ formatNumber(totalRecentCalls) }}</strong><span>次调用</span></div>
          </div>
          <div class="distribution-legend">
            <div v-for="item in statusLegend" :key="item.key" class="legend-row">
              <span class="legend-label"><i :class="`legend-dot ${item.key}`"></i>{{ item.label }}</span>
              <strong>{{ formatNumber(item.value) }} <small>{{ item.percent }}%</small></strong>
            </div>
            <p class="chart-note">仅统计当前已上架接口的调用记录。</p>
          </div>
        </div>
      </article>
    </section>

    <div class="dashboard-grid">
      <section class="panel action-panel" aria-labelledby="actions-heading">
        <div class="panel-heading">
          <div>
            <p class="section-kicker">优先处理</p>
            <h2 id="actions-heading">需要你关注</h2>
          </div>
          <span class="panel-meta">{{ actionCountLabel }}</span>
        </div>

        <div v-if="loading && !hasAnyData" class="loading-rows" aria-label="正在加载待处理事项">
          <el-skeleton v-for="n in 3" :key="n" animated :rows="1" />
        </div>
        <div v-else-if="!failedSources.length && actions.length === 0" class="all-clear">
          <span class="clear-mark" aria-hidden="true"><el-icon><Check /></el-icon></span>
          <div><strong>目前没有待处理事项</strong><p>审核队列和最近 24 小时的调用表现均正常。</p></div>
        </div>
        <div v-else-if="actions.length" class="action-list">
          <button v-for="action in actions" :key="action.id" class="action-row" type="button" @click="action.run()">
            <span class="action-indicator" :class="`tone-${action.tone}`" aria-hidden="true"></span>
            <span class="action-copy">
              <strong>{{ action.title }}</strong>
              <span>{{ action.description }}</span>
            </span>
            <span class="action-count" :class="`tone-text-${action.tone}`">{{ action.count }}</span>
            <el-icon class="action-arrow"><ArrowRight /></el-icon>
          </button>
          <div v-if="failedSources.length" class="partial-note">部分数据不可用，因此当前待处理列表可能不完整。</div>
        </div>
        <div v-else class="panel-error">
          <strong>待处理事项暂不可用</strong>
          <span>请重试，或从侧栏直接打开接口审核和调用日志。</span>
        </div>
      </section>

      <aside class="side-column">
        <section class="panel runtime-panel" aria-labelledby="runtime-heading">
          <div class="panel-heading">
            <div>
              <p class="section-kicker">最近 24 小时</p>
              <h2 id="runtime-heading">接口运行</h2>
            </div>
            <el-button link type="primary" @click="router.push('/admin/availability')">查看全部</el-button>
          </div>

          <div v-if="availabilityLoading && !availabilityLoaded" class="runtime-loading">
            <el-skeleton animated :rows="3" />
          </div>
          <div v-else-if="availabilityError" class="runtime-empty">
            <strong>运行数据加载失败</strong>
            <el-button link type="primary" @click="loadAvailability">重试</el-button>
          </div>
          <div v-else-if="availability.length === 0" class="runtime-empty">
            <strong>暂无已上架接口</strong>
            <span>上架接口后，这里会显示最近调用情况。</span>
            <el-button link type="primary" @click="router.push('/admin/interfaces')">管理接口</el-button>
          </div>
          <template v-else>
            <div class="runtime-summary">
              <span class="health-dot" :class="{ 'is-warning': errorInterfaceCount > 0 }" aria-hidden="true"></span>
              <strong>{{ errorInterfaceCount ? `${errorInterfaceCount} 个接口有 5xx 错误` : '近 24 小时未发现 5xx 错误' }}</strong>
            </div>
            <div class="runtime-stats">
              <div><span>调用总量</span><strong>{{ formatNumber(totalRecentCalls) }}</strong></div>
              <div><span>有调用接口</span><strong>{{ calledInterfaceCount }}<small> / {{ availability.length }}</small></strong></div>
            </div>
            <div v-if="problemInterfaces.length" class="problem-list">
              <button
                v-for="item in problemInterfaces"
                :key="item.interfaceId"
                class="problem-row"
                type="button"
                @click="openLogs(item.interfaceId)"
              >
                <span class="problem-copy"><strong>{{ item.interfaceName || `接口 #${item.interfaceId}` }}</strong><small>{{ item.method }} · {{ item.requestPath }}</small></span>
                <span class="problem-count">{{ formatNumber(item.serverErrorCalls) }} 次</span>
              </button>
              <button v-if="errorInterfaceCount > problemInterfaces.length" class="more-errors" type="button" @click="router.push('/admin/availability')">
                还有 {{ errorInterfaceCount - problemInterfaces.length }} 个异常接口 <el-icon><ArrowRight /></el-icon>
              </button>
            </div>
            <p v-else class="runtime-footnote">无调用接口不会被判定为正常，详见可用性列表。</p>
          </template>
        </section>

        <nav class="panel shortcuts-panel" aria-labelledby="shortcuts-heading">
          <div class="panel-heading compact-heading">
            <div><p class="section-kicker">快捷入口</p><h2 id="shortcuts-heading">常用管理</h2></div>
          </div>
          <div class="shortcut-list">
            <button v-for="shortcut in shortcuts" :key="shortcut.label" type="button" class="shortcut" @click="router.push(shortcut.path)">
              <span>{{ shortcut.label }}</span><el-icon><ArrowRight /></el-icon>
            </button>
          </div>
        </nav>
      </aside>
    </div>
  </main>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowRight, Check, Refresh } from '@element-plus/icons-vue'
import { adminApi } from '@/api/admin'
import { interfaceApi } from '@/api/interface'
import { callLogApi, type ApiAvailabilityItem } from '@/api/callLog'
import { formatNumber, todayRange } from '@/utils/format'

type StatKey = 'users' | 'todayCalls' | 'onlineInterfaces' | 'pendingReview'
type SourceKey = StatKey | 'availability' | 'trend'
type ActionItem = { id: string; title: string; description: string; count: string; tone: 'warning' | 'danger'; run: () => void }

const router = useRouter()
const loading = ref(false)
const counts = ref<Record<StatKey, number | null>>({ users: null, todayCalls: null, onlineInterfaces: null, pendingReview: null })
const failedSources = ref<SourceKey[]>([])
const availability = ref<ApiAvailabilityItem[]>([])
const availabilityLoading = ref(false)
const availabilityLoaded = ref(false)
const availabilityError = ref(false)
const updatedAt = ref('')
const trend = ref<{ date: string; shortDate: string; value: number }[]>([])
const trendLoading = ref(false)
const trendLoaded = ref(false)
const trendError = ref(false)
const trendPartial = ref(false)

const todayLabel = new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' }).format(new Date())
const hasAnyData = computed(() => Object.values(counts.value).some(value => value !== null) || availabilityLoaded.value)
const errorInterfaceCount = computed(() => availability.value.filter(item => item.serverErrorCalls > 0).length)
const totalRecentCalls = computed(() => availability.value.reduce((total, item) => total + (item.totalCalls || 0), 0))
const calledInterfaceCount = computed(() => availability.value.filter(item => item.totalCalls > 0).length)
const problemInterfaces = computed(() => availability.value.filter(item => item.serverErrorCalls > 0).sort((a, b) => b.serverErrorCalls - a.serverErrorCalls).slice(0, 4))
const statusDistribution = computed(() => {
  const success = availability.value.reduce((total, item) => total + (item.successfulCalls || 0), 0)
  const serverError = availability.value.reduce((total, item) => total + (item.serverErrorCalls || 0), 0)
  return { success, serverError, other: Math.max(totalRecentCalls.value - success - serverError, 0) }
})
const statusLegend = computed(() => {
  const total = totalRecentCalls.value
  return [
    { key: 'success', label: '成功', value: statusDistribution.value.success },
    { key: 'server-error', label: '5xx 错误', value: statusDistribution.value.serverError },
    { key: 'other', label: '其他', value: statusDistribution.value.other },
  ].map(item => ({ ...item, percent: total ? ((item.value / total) * 100).toFixed(1) : '0.0' }))
})
const donutSegments = computed(() => {
  const total = totalRecentCalls.value
  if (!total) return []
  let cursor = 0
  return statusLegend.value.flatMap(item => {
    if (item.value <= 0) return []
    const start = cursor / total
    cursor += item.value
    const end = cursor / total
    const pointAt = (ratio: number) => {
      const angle = ratio * 2 * Math.PI - Math.PI / 2
      return { x: 80 + 59 * Math.cos(angle), y: 80 + 59 * Math.sin(angle) }
    }
    const startPoint = pointAt(start)
    const endPoint = pointAt(end)
    const span = end - start
    const middlePoint = pointAt(start + 0.5)
    const path = span >= 0.999999
      ? `M ${startPoint.x} ${startPoint.y} A 59 59 0 1 1 ${middlePoint.x} ${middlePoint.y} A 59 59 0 1 1 ${startPoint.x} ${startPoint.y}`
      : `M ${startPoint.x} ${startPoint.y} A 59 59 0 ${span > 0.5 ? 1 : 0} 1 ${endPoint.x} ${endPoint.y}`
    return [{ key: item.key, path }]
  })
})
const trendMax = computed(() => Math.max(...trend.value.map(point => point.value), 1))
const trendPoints = computed(() => trend.value.map((point, index) => ({
  ...point,
  x: 42 + index * (536 / Math.max(trend.value.length - 1, 1)),
  y: 150 - (point.value / trendMax.value) * 120,
})))
const trendLinePoints = computed(() => trendPoints.value.map(point => `${point.x},${point.y}`).join(' '))
const trendAreaPath = computed(() => {
  if (!trendPoints.value.length) return ''
  const first = trendPoints.value[0]
  const last = trendPoints.value[trendPoints.value.length - 1]
  if (!first || !last) return ''
  return `M ${first.x} 150 L ${trendPoints.value.map(point => `${point.x} ${point.y}`).join(' L ')} L ${last.x} 150 Z`
})
const trendGuides = computed(() => [0, .33, .66, 1].map((ratio, index) => ({ y: 150 - ratio * 120, label: formatNumber(Math.round(trendMax.value * ratio)) , index })))
const trendTotal = computed(() => trend.value.reduce((total, point) => total + point.value, 0))
const trendHasCalls = computed(() => trendTotal.value > 0)
const latestTrendPoint = computed(() => trendPoints.value[trendPoints.value.length - 1] || null)

const metrics = computed(() => [
  { key: 'todayCalls', label: '今日调用', value: display(counts.value.todayCalls), hint: '从今日 00:00 起', alert: false },
  { key: 'onlineInterfaces', label: '已上架接口', value: display(counts.value.onlineInterfaces), hint: '当前可供调用', alert: false },
  { key: 'pendingReview', label: '待审核接口', value: display(counts.value.pendingReview), hint: '需要管理员处理', alert: (counts.value.pendingReview ?? 0) > 0 },
  { key: 'users', label: '注册用户', value: display(counts.value.users), hint: '平台用户总数', alert: false },
])

const actions = computed<ActionItem[]>(() => {
  const result: ActionItem[] = []
  if ((counts.value.pendingReview ?? 0) > 0) {
    result.push({ id: 'review', title: '审核待发布接口', description: '进入接口管理，检查并处理待审核申请', count: `${formatNumber(counts.value.pendingReview)} 项`, tone: 'warning', run: () => router.push('/admin/interfaces') })
  }
  if (errorInterfaceCount.value > 0) {
    result.push({ id: 'errors', title: '排查服务端错误', description: `${formatNumber(errorInterfaceCount.value)} 个接口在最近 24 小时出现 5xx`, count: `${formatNumber(availability.value.reduce((total, item) => total + item.serverErrorCalls, 0))} 次`, tone: 'danger', run: () => router.push('/admin/availability') })
  }
  return result
})

const actionCountLabel = computed(() => {
  const value = actions.value.length
  return value ? `${value} 项待处理` : failedSources.value.length ? '数据不完整' : '全部正常'
})
const shortcuts = [
  { label: '接口管理', path: '/admin/interfaces' },
  { label: '调用日志', path: '/admin/call-log' },
  { label: '用户管理', path: '/admin/users' },
  { label: 'Agent 分析', path: '/admin/agent' },
]

const display = (value: number | null) => value === null ? '—' : formatNumber(value)
const totalOf = (res: any): number | null => typeof res?.data?.total === 'number' ? res.data.total : null

const loadAvailability = async () => {
  availabilityLoading.value = true
  availabilityError.value = false
  try {
    const response = await callLogApi.availability()
    availability.value = Array.isArray(response.data) ? response.data : []
    availabilityLoaded.value = true
    failedSources.value = failedSources.value.filter(source => source !== 'availability')
  } catch {
    availabilityError.value = true
    availabilityLoaded.value = false
    if (!failedSources.value.includes('availability')) failedSources.value.push('availability')
  } finally {
    availabilityLoading.value = false
  }
}

const loadTrend = async () => {
  trendLoading.value = true
  trendError.value = false
  const days = Array.from({ length: 7 }, (_, index) => {
    const date = new Date()
    date.setHours(0, 0, 0, 0)
    date.setDate(date.getDate() - (6 - index))
    const end = new Date(date)
    end.setHours(23, 59, 59, 0)
    const format = (value: Date) => `${value.getFullYear()}-${String(value.getMonth() + 1).padStart(2, '0')}-${String(value.getDate()).padStart(2, '0')}`
    const dateText = format(date)
    return { date: dateText, shortDate: `${date.getMonth() + 1}/${date.getDate()}`, startDate: `${dateText} 00:00:00`, endDate: `${format(end)} 23:59:59` }
  })
  const results = await Promise.allSettled(days.map(day => callLogApi.selectPage(1, 1, { startDate: day.startDate, endDate: day.endDate })))
  const points = results.flatMap((result, index) => {
    const day = days[index]
    if (!day || result.status !== 'fulfilled') return []
    const value = totalOf(result.value)
    return value === null ? [] : [{ date: day.date, shortDate: day.shortDate, value }]
  })
  trend.value = points
  trendLoaded.value = points.length > 0
  trendError.value = points.length === 0
  trendPartial.value = points.length > 0 && points.length < days.length
  failedSources.value = failedSources.value.filter(source => source !== 'trend')
  if ((trendError.value || trendPartial.value) && !failedSources.value.includes('trend')) failedSources.value.push('trend')
  trendLoading.value = false
}

const loadDashboard = async () => {
  if (loading.value) return
  loading.value = true
  const { startDate, endDate } = todayRange()
  const sourceKeys: readonly StatKey[] = ['users', 'todayCalls', 'onlineInterfaces', 'pendingReview']
  const results = await Promise.allSettled([
    adminApi.getUserList(1, 1),
    callLogApi.selectPage(1, 1, { startDate, endDate }),
    interfaceApi.selectPage(1, 1, 1),
    interfaceApi.selectPage(1, 1, 2),
  ])
  const nextCounts: Record<StatKey, number | null> = { users: null, todayCalls: null, onlineInterfaces: null, pendingReview: null }
  const nextFailed: SourceKey[] = failedSources.value.filter(source => source === 'availability' && availabilityError.value)
  results.forEach((result, index) => {
    const key = sourceKeys[index]
    if (!key) return
    if (result.status === 'fulfilled') nextCounts[key] = totalOf(result.value)
    if (result.status === 'rejected' || (result.status === 'fulfilled' && totalOf(result.value) === null)) nextFailed.push(key)
  })
  counts.value = nextCounts
  failedSources.value = nextFailed
  await Promise.all([loadAvailability(), loadTrend()])
  updatedAt.value = new Date().toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })
  loading.value = false
}

const openLogs = (interfaceId: number) => router.push({ path: '/admin/call-log', query: { interfaceId } })

onMounted(loadDashboard)
</script>

<style scoped>
.dashboard { max-width: 1420px; margin: 0 auto; }
.page-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 20px; margin-bottom: 20px; }
.eyebrow, .section-kicker { margin: 0 0 5px; color: var(--signal-ink); font-size: 10px; font-weight: 700; letter-spacing: .12em; }
.page-head h1 { margin: 0; color: var(--ink); font-size: 25px; font-weight: 680; letter-spacing: -.025em; }
.page-subtitle { margin: 6px 0 0; color: var(--muted); font-size: 13px; }
.head-actions { display: flex; align-items: center; gap: 12px; }
.updated-at { color: var(--faint); font-size: 12px; font-variant-numeric: tabular-nums; }
.metrics { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); margin-bottom: 18px; border: 1px solid var(--line); background: var(--paper); }
.metric { min-height: 116px; padding: 17px 20px 15px; display: flex; flex-direction: column; align-items: flex-start; border-right: 1px solid var(--line); }
.metric:last-child { border-right: 0; }
.metric-label { color: var(--muted); font-size: 13px; }
.metric-value { margin-top: 9px; color: var(--ink); font-size: 27px; font-weight: 650; line-height: 1; font-variant-numeric: tabular-nums; }
.metric-hint { margin-top: 8px; color: var(--faint); font-size: 11px; }
.metric-alert .metric-value { color: var(--amber); }
.data-warning { margin: -2px 0 16px; }
.charts-grid { display: grid; grid-template-columns: minmax(0, 1.25fr) minmax(340px, .9fr); gap: 16px; margin-bottom: 16px; }
.chart-panel { min-height: 288px; }
.chart-unit { flex: none; color: var(--muted); font-size: 11px; font-variant-numeric: tabular-nums; }
.chart-state { min-height: 215px; padding: 20px; display: flex; flex-direction: column; justify-content: center; gap: 10px; }
.chart-error { align-items: center; color: var(--muted); font-size: 12px; }
.chart-empty { align-items: center; color: var(--muted); font-size: 12px; }
.trend-chart { padding: 10px 17px 14px; }
.trend-summary { display: flex; align-items: flex-end; justify-content: space-between; }
.trend-total { display: flex; align-items: baseline; gap: 7px; }
.trend-total strong { color: var(--ink); font-size: 22px; font-weight: 650; font-variant-numeric: tabular-nums; letter-spacing: -.02em; }
.trend-total span, .trend-latest span { color: var(--muted); font-size: 10px; }
.trend-latest { display: flex; align-items: baseline; gap: 7px; }
.trend-latest strong { color: var(--signal-ink); font-size: 12px; font-weight: 650; font-variant-numeric: tabular-nums; }
.trend-svg { width: 100%; height: 162px; margin-top: 3px; overflow: visible; }
.grid-line { stroke: var(--line); stroke-width: 1; }
.axis-label { fill: var(--faint); font-size: 9px; font-variant-numeric: tabular-nums; }
.trend-area { fill: url(#trend-fill); }
.trend-line { fill: none; stroke: var(--signal); stroke-width: 2.2; stroke-linecap: round; stroke-linejoin: round; vector-effect: non-scaling-stroke; }
.trend-point { fill: var(--paper); stroke: var(--signal); stroke-width: 1.8; vector-effect: non-scaling-stroke; }
.trend-point.is-latest { fill: var(--signal); stroke: var(--paper); stroke-width: 2.5; }
.trend-labels { margin: -1px 0 0 7%; display: flex; justify-content: space-between; color: var(--muted); font-size: 10px; font-variant-numeric: tabular-nums; }
.distribution-chart { min-height: 215px; padding: 16px 20px; display: flex; align-items: center; justify-content: space-evenly; gap: 18px; }
.donut { position: relative; width: 156px; height: 156px; flex: none; }
.donut-svg { width: 100%; height: 100%; overflow: visible; }
.donut-track { fill: none; stroke: var(--workspace); stroke-width: 16; }
.donut-segment { fill: none; stroke-width: 16; stroke-linecap: butt; transition: stroke-width .16s ease; }
.donut-segment.segment-success { stroke: var(--signal); }
.donut-segment.segment-server-error { stroke: var(--rust); }
.donut-segment.segment-other { stroke: var(--line-strong); }
.donut-center { position: absolute; inset: 21px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 3px; border-radius: 50%; background: var(--paper); }
.donut-center strong { max-width: 100%; overflow: hidden; color: var(--ink); font-size: 19px; font-weight: 650; text-overflow: ellipsis; font-variant-numeric: tabular-nums; }
.donut-center span { color: var(--muted); font-size: 10px; }
.distribution-legend { min-width: 130px; flex: 1; }
.legend-row { min-height: 39px; display: grid; grid-template-columns: minmax(78px, 1fr) auto; align-items: center; gap: 9px; border-bottom: 1px solid var(--line); font-size: 11px; }
.legend-label { display: flex; align-items: center; gap: 8px; color: var(--muted); white-space: nowrap; }
.legend-dot { width: 8px; height: 8px; flex: none; border-radius: 2px; background: var(--signal); }
.legend-dot.server-error { background: var(--rust); }.legend-dot.other { background: var(--line-strong); }
.legend-row strong { color: var(--ink); font-size: 11px; font-variant-numeric: tabular-nums; text-align: right; white-space: nowrap; }
.legend-row small { margin-left: 3px; color: var(--faint); font-size: 10px; font-weight: 400; }
.chart-note { margin: 9px 0 0; color: var(--faint); font-size: 10px; line-height: 1.5; }
.trend-note { margin-left: 7%; }
.dashboard-grid { display: grid; grid-template-columns: minmax(0, 1.55fr) minmax(300px, .9fr); align-items: start; gap: 16px; }
.side-column { display: grid; gap: 16px; min-width: 0; }
.panel { min-width: 0; border: 1px solid var(--line); background: var(--paper); }
.panel-heading { min-height: 70px; padding: 13px 17px; display: flex; align-items: center; justify-content: space-between; gap: 12px; border-bottom: 1px solid var(--line); }
.panel-heading h2 { margin: 0; color: var(--ink); font-size: 15px; font-weight: 650; }
.panel-heading .section-kicker { margin-bottom: 3px; font-size: 9px; }
.panel-meta { flex: none; color: var(--muted); font-size: 12px; }
.action-list { padding: 0 17px; }
.action-row { width: 100%; min-height: 78px; padding: 12px 0; display: flex; align-items: center; gap: 13px; border: 0; border-bottom: 1px solid var(--line); color: inherit; background: transparent; text-align: left; cursor: pointer; }
.action-row:last-of-type { border-bottom: 0; }
.action-row:hover .action-copy strong, .action-row:focus-visible .action-copy strong { color: var(--signal-ink); }
.action-row:focus-visible, .problem-row:focus-visible, .shortcut:focus-visible, .more-errors:focus-visible { outline: 2px solid var(--signal); outline-offset: 2px; }
.action-indicator { width: 8px; height: 8px; flex: none; border-radius: 50%; }
.tone-warning { background: var(--amber); }.tone-danger { background: var(--rust); }
.action-copy { flex: 1; min-width: 0; display: grid; gap: 5px; }
.action-copy strong { color: var(--ink); font-size: 13px; font-weight: 600; }
.action-copy > span { overflow: hidden; color: var(--muted); font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.action-count { flex: none; font-size: 12px; font-weight: 650; font-variant-numeric: tabular-nums; }
.tone-text-warning { color: var(--amber); }.tone-text-danger { color: var(--rust); }
.action-arrow { flex: none; color: var(--faint); }
.partial-note { padding: 10px 0; color: var(--amber); font-size: 11px; }
.all-clear, .panel-error { min-height: 174px; padding: 24px; display: flex; align-items: center; justify-content: center; gap: 13px; }
.clear-mark { width: 34px; height: 34px; flex: none; display: grid; place-items: center; border-radius: 50%; color: var(--signal-ink); background: var(--signal-wash); }
.all-clear strong, .panel-error strong { color: var(--ink); font-size: 13px; }
.all-clear p { margin: 5px 0 0; color: var(--muted); font-size: 12px; }
.panel-error { flex-direction: column; gap: 6px; text-align: center; }
.panel-error span { color: var(--muted); font-size: 12px; }
.loading-rows { padding: 18px; display: grid; gap: 12px; }
.loading-rows :deep(.el-skeleton__item) { max-width: 100%; }
.runtime-panel { padding-bottom: 12px; }
.runtime-panel .panel-heading { border-bottom: 0; }
.runtime-summary { margin: 0 16px 14px; padding: 11px 12px; display: flex; align-items: center; gap: 9px; border: 1px solid var(--signal-wash); color: var(--signal-ink); background: var(--signal-wash); font-size: 12px; }
.health-dot { width: 7px; height: 7px; flex: none; border-radius: 50%; background: var(--signal); }
.health-dot.is-warning { background: var(--rust); }
.runtime-stats { margin: 0 16px; padding-bottom: 13px; display: grid; grid-template-columns: 1fr 1fr; border-bottom: 1px solid var(--line); }
.runtime-stats > div { display: grid; gap: 5px; }
.runtime-stats > div + div { padding-left: 14px; border-left: 1px solid var(--line); }
.runtime-stats span { color: var(--muted); font-size: 11px; }
.runtime-stats strong { color: var(--ink); font-size: 17px; font-weight: 650; font-variant-numeric: tabular-nums; }
.runtime-stats small { color: var(--faint); font-size: 11px; font-weight: 400; }
.problem-list { margin: 0 16px; }
.problem-row { width: 100%; min-width: 0; padding: 10px 0; display: flex; align-items: center; justify-content: space-between; gap: 10px; border: 0; border-bottom: 1px solid var(--line); background: transparent; text-align: left; cursor: pointer; }
.problem-copy { min-width: 0; display: grid; gap: 4px; }
.problem-copy strong, .problem-copy small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.problem-copy strong { color: var(--ink); font-size: 12px; font-weight: 600; }
.problem-copy small { color: var(--muted); font-size: 10px; }
.problem-count { flex: none; color: var(--rust); font-size: 11px; font-weight: 650; }
.more-errors { width: 100%; padding: 9px 0 2px; display: flex; align-items: center; gap: 4px; border: 0; color: var(--signal-ink); background: transparent; font-size: 11px; cursor: pointer; }
.runtime-footnote { margin: 10px 16px 2px; color: var(--muted); font-size: 11px; line-height: 1.5; }
.runtime-loading, .runtime-empty { min-height: 150px; padding: 16px; display: flex; flex-direction: column; justify-content: center; gap: 8px; }
.runtime-empty { align-items: flex-start; }
.runtime-empty strong { color: var(--ink); font-size: 12px; }
.runtime-empty span { color: var(--muted); font-size: 11px; }
.shortcuts-panel { padding-bottom: 4px; }
.compact-heading { min-height: 62px; border-bottom: 0; }
.shortcut-list { padding: 0 17px; display: grid; grid-template-columns: 1fr 1fr; column-gap: 18px; }
.shortcut { min-width: 0; padding: 10px 0; display: flex; justify-content: space-between; align-items: center; gap: 6px; border: 0; border-top: 1px solid var(--line); color: var(--muted); background: transparent; font-size: 12px; text-align: left; cursor: pointer; }
.shortcut:hover { color: var(--signal-ink); }
.shortcut .el-icon { flex: none; color: var(--faint); }
@media (max-width: 1024px) {
  .charts-grid { grid-template-columns: minmax(0, 1.1fr) minmax(310px, .9fr); gap: 12px; }
  .distribution-chart { padding-inline: 14px; gap: 12px; }
  .donut { width: 136px; height: 136px; }
  .dashboard-grid { grid-template-columns: minmax(0, 1.2fr) minmax(275px, .9fr); gap: 12px; }
  .metric { padding-inline: 14px; }
}
@media (max-width: 760px) {
  .page-head { align-items: flex-start; }
  .charts-grid { grid-template-columns: minmax(0, 1fr); }
  .distribution-chart { justify-content: flex-start; gap: 24px; }
  .dashboard-grid { grid-template-columns: minmax(0, 1fr); }
  .side-column { grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); align-items: start; }
}
@media (max-width: 560px) {
  .page-head { flex-direction: column; gap: 13px; }
  .head-actions { width: 100%; justify-content: space-between; }
  .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .metric { min-height: 101px; padding: 13px; border-bottom: 1px solid var(--line); }
  .metric:nth-child(2) { border-right: 0; }
  .metric:nth-child(n+3) { border-bottom: 0; }
  .metric-value { font-size: 24px; }
  .side-column { grid-template-columns: minmax(0, 1fr); }
  .distribution-chart { justify-content: space-evenly; gap: 12px; padding-inline: 14px; }
  .donut { width: 126px; height: 126px; }
  .action-row { gap: 9px; }
  .action-copy > span { white-space: normal; line-height: 1.45; }
  .action-count { font-size: 11px; }
  .all-clear { justify-content: flex-start; padding-inline: 18px; }
}
</style>
