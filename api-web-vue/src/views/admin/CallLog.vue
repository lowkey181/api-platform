<template>
  <div class="call-log-container">
    <el-card>
      <template #header>
        <div class="card-header">
          <span>调用日志</span>
          <div class="header-actions">
            <el-button @click="exportLogs" :loading="exportLoading">导出 Excel</el-button>
            <el-button type="primary" @click="loadData">刷新</el-button>
          </div>
        </div>
      </template>

      <!-- 筛选条件 -->
      <div class="filter-section">
        <el-form :inline="true" :model="filterForm" size="small">
          <el-form-item label="接口ID">
            <el-input v-model="filterForm.interfaceId" placeholder="请输入接口ID" style="width: 160px" clearable @keyup.enter="handleSearch" />
          </el-form-item>
          <el-form-item label="调用状态">
            <el-select v-model="filterForm.status" placeholder="全部状态" clearable style="width: 140px" @change="handleSearch">
              <el-option label="成功" :value="1" />
              <el-option label="失败" :value="0" />
              <el-option label="异常" :value="2" />
            </el-select>
          </el-form-item>
          <el-form-item label="开始时间">
            <el-date-picker v-model="filterForm.startDate" type="datetime" placeholder="选择开始时间" style="width: 200px" value-format="YYYY-MM-DD HH:mm:ss" />
          </el-form-item>
          <el-form-item label="结束时间">
            <el-date-picker v-model="filterForm.endDate" type="datetime" placeholder="选择结束时间" style="width: 200px" value-format="YYYY-MM-DD HH:mm:ss" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="handleSearch">查询</el-button>
            <el-button @click="resetFilter">重置</el-button>
          </el-form-item>
        </el-form>
      </div>

      <!-- 日志列表 -->
      <el-table
        v-loading="loading"
        :data="tableData"
        border
        style="width: 100%; margin-top: 16px"
        row-key="id"
      >
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="interfaceId" label="接口ID" width="100" />
        <el-table-column prop="interfaceName" label="接口名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="appId" label="应用ID" width="100" />
        <el-table-column prop="userId" label="用户ID" width="100" />
        <el-table-column label="请求方法" width="100">
          <template #default="scope">
            <el-tag :type="methodTagType(scope.row.method)" effect="plain" size="small">
              {{ scope.row.method }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="请求路径" min-width="200" show-overflow-tooltip>
          <template #default="scope">
            {{ scope.row.requestPath || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="scope">
            <el-tag :type="statusTagType(scope.row.status)" size="small">
              {{ statusText(scope.row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="响应码" width="100">
          <template #default="scope">
            <span :class="{ 'text-error': scope.row.responseCode >= 400 }">
              {{ scope.row.responseCode || '-' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="耗时(ms)" width="100">
          <template #default="scope">
            <span :class="{ 'text-warn': scope.row.duration > 1000 }">
              {{ scope.row.duration || '-' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="错误摘要" min-width="190" show-overflow-tooltip>
          <template #default="scope">
            <span v-if="scope.row.errorMessage" class="text-error">{{ scope.row.errorMessage }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="客户端IP" width="140" show-overflow-tooltip>
          <template #default="scope">
            {{ scope.row.clientIp || '-' }}
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="调用时间" width="180" />
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="scope">
            <el-button link size="small" type="primary" @click="viewDetail(scope.row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty
        v-if="!loading && tableData.length === 0"
        description="暂无调用日志"
        :image-size="90"
      />

      <!-- 分页 -->
      <div class="pagination-section">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
        />
      </div>
    </el-card>

    <!-- 详情对话框 -->
    <el-dialog
      v-model="detailVisible"
      title="调用详情"
      width="900px"
      :before-close="handleDetailClose"
      destroy-on-close
    >
      <div v-if="!detailData" class="detail-loading">
        <el-skeleton :rows="8" animated />
      </div>
      <div v-else class="detail-content">
        <div class="detail-section">
          <h4>基础信息</h4>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="调用ID">{{ detailData.id }}</el-descriptions-item>
            <el-descriptions-item label="接口">{{ detailData.interfaceName }} (ID: {{ detailData.interfaceId }})</el-descriptions-item>
            <el-descriptions-item label="应用ID">{{ detailData.appId }}</el-descriptions-item>
            <el-descriptions-item label="用户ID">{{ detailData.userId }}</el-descriptions-item>
            <el-descriptions-item label="请求方法">
              <el-tag :type="methodTagType(detailData.method)" effect="plain">{{ detailData.method }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="请求路径">{{ detailData.requestPath }}</el-descriptions-item>
            <el-descriptions-item label="调用状态">
              <el-tag :type="statusTagType(detailData.status)" size="small">{{ statusText(detailData.status) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="HTTP响应码">{{ detailData.responseCode || '-' }}</el-descriptions-item>
            <el-descriptions-item label="耗时(ms)">
              <span :class="{ 'text-warn': (detailData.duration ?? 0) > 1000 }">{{ detailData.duration ?? '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="客户端IP">{{ detailData.clientIp || '-' }}</el-descriptions-item>
            <el-descriptions-item label="调用时间">{{ formatDate(detailData.createTime) }}</el-descriptions-item>
          </el-descriptions>
        </div>

        <el-divider />

        <div class="detail-section">
          <h4>请求头</h4>
          <pre class="json-block">{{ formatJson(detailData.requestHeaders) }}</pre>
        </div>

        <div class="detail-section">
          <h4>请求参数</h4>
          <pre class="json-block">{{ formatJson(detailData.requestParams) }}</pre>
        </div>

        <div class="detail-section">
          <h4>请求体</h4>
          <pre class="json-block">{{ formatJson(detailData.requestBody) }}</pre>
        </div>

        <div class="detail-section">
          <h4>响应头</h4>
          <pre class="json-block">{{ formatJson(detailData.responseHeaders) }}</pre>
        </div>

        <div class="detail-section">
          <h4>响应体</h4>
          <pre class="json-block">{{ formatJson(detailData.responseBody) }}</pre>
        </div>

        <div class="detail-section" v-if="detailData.errorMessage">
          <h4>错误信息</h4>
          <pre class="json-block error-block">{{ detailData.errorMessage }}</pre>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { callLogApi, type CallLogQuery, type CallLogItem } from '@/api/callLog'
import { formatDate } from '@/utils/format'

const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const tableData = ref<CallLogItem[]>([])
const loading = ref(false)
const route = useRoute()

const filterForm = reactive<CallLogQuery>({
  interfaceId: undefined,
  status: undefined,
  startDate: '',
  endDate: '',
})

const detailVisible = ref(false)
const detailData = ref<CallLogItem | null>(null)

// 将后端字段映射为前端需要的字段
const mapBackendToFrontend = (item: any): CallLogItem => {
  // 后端已联表查询 interfaceName, requestPath, method，并解析了 httpStatusCode
  const responseCode = item.httpStatusCode ?? undefined

  // 从 requestParams 尝试解析请求体
  let requestBody: string | undefined
  let requestParams = item.requestParams
  try {
    const parsed = typeof item.requestParams === 'string' ? JSON.parse(item.requestParams) : item.requestParams
    if (parsed && typeof parsed === 'object') {
      requestParams = parsed.params || parsed.query || parsed.requestParams || JSON.stringify(parsed, null, 2)
      requestBody = parsed.body || parsed.requestBody || JSON.stringify(parsed, null, 2)
    }
  } catch {
    // 保持原样
  }

  // 从 responseResult 尝试解析响应体
  let responseBody: string | undefined
  try {
    const parsed = typeof item.responseResult === 'string' ? JSON.parse(item.responseResult) : item.responseResult
    if (parsed && typeof parsed === 'object') {
      responseBody = JSON.stringify(parsed, null, 2)
    } else {
      responseBody = item.responseResult
    }
  } catch {
    responseBody = item.responseResult
  }

  // 通过 accessKey 推断 appId
  const appId = item.accessKey ? `ak_${item.accessKey.slice(0, 8)}...` : '-'

  return {
    id: item.id,
    interfaceId: item.interfaceId,
    interfaceName: item.interfaceName || `接口 #${item.interfaceId}`,
    appId,
    userId: item.userId,
    method: item.method || '-',
    requestPath: item.requestPath || '-',
    status: item.status,
    responseCode,
    duration: item.useTime,
    clientIp: item.requestIp,
    createTime: item.createTime,
    // 详情字段
    requestHeaders: item.requestHeaders,
    requestParams: requestParams,
    requestBody: requestBody,
    responseHeaders: item.responseHeaders,
    responseBody: responseBody,
    errorMessage: item.errorMsg,
  }
}

const loadData = async () => {
  loading.value = true
  try {
    const res = await callLogApi.selectPage(pageNum.value, pageSize.value, buildQuery())
    const records = res.data.records || []
    tableData.value = records.map(mapBackendToFrontend)
    total.value = res.data.total || 0
  } catch (error) {
    // Error handled by interceptor
  } finally {
    loading.value = false
  }
}

const buildQuery = (): CallLogQuery => {
  const query: CallLogQuery = {}
  if (filterForm.interfaceId !== undefined && filterForm.interfaceId !== null && filterForm.interfaceId !== '') {
    query.interfaceId = Number(filterForm.interfaceId)
  }
  if (filterForm.status !== undefined && filterForm.status !== null && filterForm.status !== '') {
    query.status = Number(filterForm.status)
  }
  if (filterForm.startDate) query.startDate = filterForm.startDate
  if (filterForm.endDate) query.endDate = filterForm.endDate
  return query
}

const handleSearch = () => {
  pageNum.value = 1
  loadData()
}

const handleSizeChange = (size: number) => {
  pageSize.value = size
  loadData()
}

const handleCurrentChange = (page: number) => {
  pageNum.value = page
  loadData()
}

const resetFilter = () => {
  filterForm.interfaceId = undefined
  filterForm.status = undefined
  filterForm.startDate = ''
  filterForm.endDate = ''
  pageNum.value = 1
  loadData()
}

const statusText = (status: number) => {
  if (status === 1) return '成功'
  if (status === 0) return '失败'
  if (status === 2) return '异常'
  return '未知'
}

const statusTagType = (status: number) => {
  if (status === 1) return 'success'
  if (status === 0) return 'danger'
  return 'warning'
}

const methodTagType = (method: string) => {
  const m = (method || '').toUpperCase()
  if (m === 'GET') return 'success'
  if (m === 'POST') return 'warning'
  if (m === 'PUT') return 'info'
  if (m === 'DELETE') return 'danger'
  return 'primary'
}

const viewDetail = (row: CallLogItem) => {
  detailData.value = row
  detailVisible.value = true
}

const handleDetailClose = (done: () => void) => {
  detailData.value = null
  done()
}

const formatJson = (value: any) => {
  if (!value) return '-'
  try {
    const obj = typeof value === 'string' ? JSON.parse(value) : value
    return JSON.stringify(obj, null, 2)
  } catch {
    return String(value)
  }
}

const exportLoading = ref(false)
const exportLogs = async () => {
  exportLoading.value = true
  try {
    const exportPageSize = 500
    const maxRows = 10000
    const first = await callLogApi.selectPage(1, exportPageSize, buildQuery())
    const totalRows = Number(first.data?.total || 0)
    if (!totalRows) {
      ElMessage.info('当前筛选条件没有可导出的日志')
      return
    }
    const pageCount = Math.ceil(Math.min(totalRows, maxRows) / exportPageSize)
    const rows = [...(first.data?.records || []).map(mapBackendToFrontend)]
    for (let page = 2; page <= pageCount; page++) {
      const response = await callLogApi.selectPage(page, exportPageSize, buildQuery())
      rows.push(...(response.data?.records || []).map(mapBackendToFrontend))
    }
    const columns: Array<[string, (row: CallLogItem) => unknown]> = [
      ['调用ID', row => row.id],
      ['接口ID', row => row.interfaceId],
      ['接口名称', row => row.interfaceName],
      ['方法', row => row.method],
      ['路径', row => row.requestPath],
      ['调用状态', row => statusText(row.status)],
      ['HTTP响应码', row => row.responseCode],
      ['耗时(ms)', row => row.duration],
      ['用户ID', row => row.userId],
      ['客户端IP', row => row.clientIp],
      ['错误摘要', row => row.errorMessage],
      ['调用时间', row => row.createTime],
    ]
    const escape = (value: unknown) => {
      let text = value == null ? '' : String(value)
      if (/^[=+\-@\t\r]/.test(text)) text = `'${text}`
      return `"${text.replace(/"/g, '""')}"`
    }
    const csv = [columns.map(([label]) => escape(label)).join(','), ...rows.map(row => columns.map(([, value]) => escape(value(row))).join(','))].join('\r\n')
    const blob = new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = `api-call-logs-${new Date().toISOString().slice(0, 10)}.csv`
    anchor.click()
    URL.revokeObjectURL(url)
    if (totalRows > maxRows) ElMessage.warning(`日志量超过上限，已导出最早匹配的 ${maxRows} 条`)
    else ElMessage.success(`已导出 ${rows.length} 条调用日志`)
  } catch {
    ElMessage.error('导出失败，请重试')
  } finally {
    exportLoading.value = false
  }
}

onMounted(() => {
  const interfaceId = Number(route.query.interfaceId)
  if (Number.isInteger(interfaceId) && interfaceId > 0) filterForm.interfaceId = interfaceId
  loadData()
})
</script>

<style scoped>
.call-log-container {
  padding: 20px;
  max-width: 1600px;
  margin: 0 auto;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.header-actions {
  display: flex;
  gap: 10px;
}

.filter-section {
  margin-bottom: 16px;
  padding: 16px;
  background: var(--workspace);
  border-radius: var(--radius-card);
  border: 1px solid var(--line);
}

.pagination-section {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}

.detail-loading {
  padding: 20px;
}

.detail-content {
  max-height: 60vh;
  overflow-y: auto;
}

.detail-section {
  margin-bottom: 20px;
}

.detail-section h4 {
  margin: 0 0 12px;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
  padding-bottom: 8px;
  border-bottom: 1px solid var(--line);
}

.json-block {
  margin: 0;
  padding: 12px;
  border-radius: 8px;
  background: var(--ink);
  color: var(--instrument-ink);
  font-family: var(--font-mono);
  font-size: 12px;
  line-height: 1.6;
  max-height: 300px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-word;
}

.error-block {
  background: var(--rust-wash);
  color: var(--rust);
  border: 1px solid var(--rust);
}

.text-error {
  color: var(--rust);
}

.text-warn {
  color: var(--amber);
}
</style>
