<template>
  <section class="usage-page">
    <header class="page-head">
      <div><p class="eyebrow">调用数据中心</p><h1>我的调用</h1><p>查看近期用量、失败请求与接口响应耗时。</p></div>
      <el-button :loading="loading" @click="reload">刷新数据</el-button>
    </header>

    <el-alert v-if="error" type="error" show-icon :title="error" :closable="false" class="page-alert"><template #default><el-button link type="primary" @click="reload">重试</el-button></template></el-alert>

    <div class="metrics" v-loading="summaryLoading">
      <article><span>近 {{ days }} 天调用</span><strong>{{ summary.totalCalls ?? 0 }}</strong></article>
      <article><span>成功率</span><strong>{{ summary.successRate ?? 0 }}<small>%</small></strong></article>
      <article><span>失败调用</span><strong>{{ summary.failureCalls ?? 0 }}</strong></article>
      <article><span>平均耗时</span><strong>{{ summary.averageLatencyMs ?? 0 }}<small> ms</small></strong></article>
    </div>

    <el-card shadow="never" class="trend-card">
      <template #header><div class="card-title"><span>调用趋势</span><el-radio-group v-model="days" size="small" @change="loadSummary"><el-radio-button :value="7">7 天</el-radio-button><el-radio-button :value="14">14 天</el-radio-button><el-radio-button :value="30">30 天</el-radio-button></el-radio-group></div></template>
      <div v-if="trend.length" class="trend" aria-label="调用趋势柱状图">
        <div v-for="item in trend" :key="item.date" class="trend-item"><span class="bar" :style="{ height: `${Math.max(4, item.total / maxCalls * 100)}%` }" :title="`${item.date}：${item.total} 次，成功 ${item.success} 次`"></span><small>{{ item.date.slice(5) }}</small></div>
      </div>
      <el-empty v-else description="这段时间还没有调用记录" :image-size="64" />
    </el-card>

    <el-card shadow="never" class="log-card">
      <template #header><div class="card-title"><span>调用明细</span><el-button link type="primary" :loading="exporting" @click="exportCsv">导出 CSV</el-button></div></template>
      <el-form :inline="true" size="small" class="filters">
        <el-form-item label="接口 ID"><el-input v-model="filter.interfaceId" clearable placeholder="全部" @keyup.enter="search" /></el-form-item>
        <el-form-item label="状态"><el-select v-model="filter.status" clearable placeholder="全部" style="width: 108px"><el-option label="成功" :value="1" /><el-option label="失败" :value="0" /><el-option label="异常" :value="2" /></el-select></el-form-item>
        <el-form-item label="时间"><el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD HH:mm:ss" start-placeholder="开始日期" end-placeholder="结束日期" style="width: 260px" /></el-form-item>
        <el-form-item><el-button type="primary" @click="search">查询</el-button><el-button @click="reset">重置</el-button></el-form-item>
      </el-form>
      <div class="table-wrap"><el-table v-loading="loading" :data="rows" size="small"><el-table-column prop="interfaceName" label="接口" min-width="150" show-overflow-tooltip /><el-table-column label="方法" width="90"><template #default="{ row }"><el-tag size="small" effect="plain">{{ row.method || '-' }}</el-tag></template></el-table-column><el-table-column label="状态" width="90"><template #default="{ row }"><el-tag size="small" :type="row.status === 1 ? 'success' : 'danger'">{{ row.status === 1 ? '成功' : '失败' }}</el-tag></template></el-table-column><el-table-column label="响应码" width="90"><template #default="{ row }">{{ row.httpStatusCode ?? '-' }}</template></el-table-column><el-table-column label="耗时" width="100"><template #default="{ row }">{{ row.useTime ?? '-' }} ms</template></el-table-column><el-table-column prop="errorMsg" label="错误摘要" min-width="180" show-overflow-tooltip><template #default="{ row }">{{ row.errorMsg || '-' }}</template></el-table-column><el-table-column prop="createTime" label="时间" width="170" /></el-table></div>
      <el-empty v-if="!loading && !rows.length" description="暂无匹配的调用记录" :image-size="72" />
      <div class="pager"><el-pagination v-model:current-page="page" v-model:page-size="pageSize" :page-sizes="[20, 50, 100]" :total="total" layout="total, sizes, prev, pager, next" @current-change="loadLogs" @size-change="onSize" /></div>
    </el-card>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { callLogApi } from '@/api/callLog'
const days = ref(7), summary = ref<any>({}), trend = ref<any[]>([]), rows = ref<any[]>([]), page = ref(1), pageSize = ref(20), total = ref(0), loading = ref(false), summaryLoading = ref(false), exporting = ref(false), error = ref(''), range = ref<string[]>([])
const filter = reactive<any>({ interfaceId: '', status: undefined })
const maxCalls = computed(() => Math.max(1, ...trend.value.map(item => item.total)))
const loadSummary = async () => { summaryLoading.value = true; try { const res:any = await callLogApi.mySummary(days.value); summary.value = res.data || {}; trend.value = Object.entries(summary.value.trend || {}).map(([date, item]:any) => ({ date, ...item })) } catch { error.value = '加载调用摘要失败，请稍后重试。' } finally { summaryLoading.value = false } }
const query = () => ({ interfaceId: filter.interfaceId || undefined, status: filter.status, startDate: range.value?.[0], endDate: range.value?.[1] })
const loadLogs = async () => { loading.value = true; try { const res:any = await callLogApi.mySelectPage(page.value, pageSize.value, query()); rows.value = res.data?.records || []; total.value = res.data?.total || 0 } catch { error.value = '加载调用日志失败，请稍后重试。' } finally { loading.value = false } }
const reload = async () => { error.value = ''; await Promise.all([loadSummary(), loadLogs()]) }
const search = () => { page.value = 1; loadLogs() }; const reset = () => { filter.interfaceId = ''; filter.status = undefined; range.value = []; search() }; const onSize = () => { page.value = 1; loadLogs() }
const exportCsv = async () => { exporting.value = true; try { const res:any = await callLogApi.mySelectPage(1, 500, query()); const records = res.data?.records || []; if (!records.length) return ElMessage.info('当前筛选条件没有可导出的记录'); const safe = (v:any) => `"${String(v ?? '').replace(/"/g, '""')}"`; const csv = [['接口','方法','状态','响应码','耗时(ms)','错误摘要','调用时间'], ...records.map((r:any) => [r.interfaceName, r.method, r.status === 1 ? '成功' : '失败', r.httpStatusCode, r.useTime, r.errorMsg, r.createTime])].map(line => line.map(safe).join(',')).join('\r\n'); const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' })); const link = document.createElement('a'); link.href = url; link.download = `my-api-calls-${new Date().toISOString().slice(0, 10)}.csv`; link.click(); URL.revokeObjectURL(url) } catch { ElMessage.error('导出失败，请重试') } finally { exporting.value = false } }
onMounted(reload)
</script>

<style scoped>
.usage-page{max-width:1280px;margin:0 auto}.page-head{display:flex;justify-content:space-between;align-items:flex-end;gap:16px;margin-bottom:18px}.eyebrow{margin:0;color:var(--signal-ink);font-size:12px;font-weight:700;letter-spacing:.08em}.page-head h1{margin:5px 0;font-size:26px}.page-head p:not(.eyebrow){margin:0;color:var(--muted);font-size:14px}.page-alert{margin-bottom:16px}.metrics{display:grid;grid-template-columns:repeat(4,1fr);gap:12px;margin-bottom:16px}.metrics article{border:1px solid var(--line);background:var(--paper);padding:16px;border-radius:10px}.metrics span{display:block;font-size:13px;color:var(--muted)}.metrics strong{display:block;margin-top:8px;font-size:25px;line-height:1}.metrics small{font-size:12px;font-weight:500;color:var(--muted)}.trend-card,.log-card{border-color:var(--line);margin-bottom:16px}.card-title{display:flex;justify-content:space-between;align-items:center;font-weight:650}.trend{height:164px;display:flex;align-items:end;gap:6px;padding:8px 4px 0;border-bottom:1px solid var(--line)}.trend-item{height:100%;min-width:0;flex:1;display:flex;flex-direction:column;justify-content:end;align-items:center;gap:6px}.bar{display:block;width:min(30px,100%);min-height:4px;background:var(--signal);border-radius:4px 4px 0 0;opacity:.82}.trend-item small{font-size:10px;color:var(--faint);writing-mode:vertical-rl;transform:rotate(180deg)}.filters{margin-bottom:6px}.table-wrap{overflow-x:auto}.pager{display:flex;justify-content:flex-end;margin-top:16px}@media(max-width:720px){.page-head{align-items:flex-start;flex-direction:column}.metrics{grid-template-columns:repeat(2,1fr)}.filters :deep(.el-form-item){margin-bottom:10px}.pager{justify-content:flex-start;overflow-x:auto}}
</style>
