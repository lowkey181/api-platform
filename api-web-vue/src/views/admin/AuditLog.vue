<template>
  <div class="audit-page">
    <div class="audit-head">
      <div>
        <h1 class="page-title">操作审计</h1>
        <p class="page-description">
          所有非只读请求都会留痕。网关限流、接口审核、用户/应用状态、配额增删都能追到人和时间。
        </p>
      </div>
      <div class="audit-actions">
        <el-button @click="loadList">刷新</el-button>
        <el-button :type="failOnly ? 'danger' : 'default'" plain @click="toggleFailOnly">
          {{ failOnly ? '取消失败筛选' : '只看失败' }}
        </el-button>
      </div>
    </div>

    <el-alert
      class="audit-tip"
      type="info"
      show-icon
      :closable="false"
      title="高频内部调用不记录"
      description="网关鉴权 callApi、额度归还、日志上报、文件上传、支付宝回调、签名生成、在线测试已被排除，避免把审计表灌满。请求参数中的口令、密钥、令牌一律以 *** 落库。"
    />

    <el-card shadow="never">
      <el-form :inline="true" :model="filter" size="small" class="audit-filter">
        <el-form-item label="角色">
          <el-select v-model="filter.role" placeholder="全部" clearable style="width: 120px" @change="search">
            <el-option label="管理员" value="ADMIN" />
            <el-option label="普通用户" value="USER" />
            <el-option label="匿名" value="ANON" />
          </el-select>
        </el-form-item>
        <el-form-item label="模块">
          <el-select v-model="filter.module" placeholder="全部" clearable filterable style="width: 140px" @change="search">
            <el-option v-for="m in AUDIT_MODULES" :key="m" :label="m" :value="m" />
          </el-select>
        </el-form-item>
        <el-form-item label="结果">
          <el-select v-model="filter.result" placeholder="全部" clearable style="width: 110px" @change="search">
            <el-option label="成功" :value="1" />
            <el-option label="失败" :value="0" />
          </el-select>
        </el-form-item>
        <el-form-item label="操作人ID">
          <el-input v-model="filter.operatorId" placeholder="用户ID" clearable style="width: 110px" @keyup.enter="search" />
        </el-form-item>
        <el-form-item label="关键词">
          <el-input v-model="filter.keyword" placeholder="请求路径或操作人" clearable style="width: 200px" @keyup.enter="search" />
        </el-form-item>
        <el-form-item label="日期">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            start-placeholder="开始"
            end-placeholder="结束"
            value-format="YYYY-MM-DD"
            style="width: 240px"
            @change="search"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetFilter">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="list" border style="width: 100%">
        <el-table-column prop="createTime" label="时间" width="170" />
        <el-table-column label="操作人" width="150">
          <template #default="scope">
            <span>{{ scope.row.username || scope.row.operatorId || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="角色" width="90">
          <template #default="scope">
            <el-tag :type="roleTagType(scope.row.role)" size="small">{{ roleText(scope.row.role) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="模块" width="110">
          <template #default="scope">
            <span class="mono">{{ scope.row.module || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="动作" width="90">
          <template #default="scope">
            <span class="mono">{{ scope.row.action || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="请求" min-width="240" show-overflow-tooltip>
          <template #default="scope">
            <span class="mono">{{ scope.row.httpMethod }} {{ scope.row.uri }}</span>
          </template>
        </el-table-column>
        <el-table-column label="结果" width="120">
          <template #default="scope">
            <el-tag :type="scope.row.result === 1 ? 'success' : 'danger'" size="small">
              {{ scope.row.result === 1 ? '成功' : '失败' }}
            </el-tag>
            <span v-if="scope.row.responseStatus" class="muted status-code">{{ scope.row.responseStatus }}</span>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="90" align="right">
          <template #default="scope">
            <span class="mono">{{ scope.row.durationMs ?? '-' }}ms</span>
          </template>
        </el-table-column>
        <el-table-column prop="clientIp" label="IP" width="140" />
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="scope">
            <el-button link size="small" type="primary" @click="viewDetail(scope.row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && list.length === 0" description="没有符合条件的操作记录" :image-size="90" />

      <div class="audit-pagination">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :page-sizes="[20, 50, 100]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="loadList"
        />
      </div>
    </el-card>

    <el-dialog v-model="detailVisible" title="操作详情" width="720px">
      <el-descriptions v-if="detail" :column="2" border size="small">
        <el-descriptions-item label="记录ID">{{ detail.id }}</el-descriptions-item>
        <el-descriptions-item label="时间">{{ detail.createTime || '-' }}</el-descriptions-item>
        <el-descriptions-item label="操作人">{{ detail.username || detail.operatorId || '-' }}</el-descriptions-item>
        <el-descriptions-item label="操作人ID">{{ detail.operatorId ?? '-' }}</el-descriptions-item>
        <el-descriptions-item label="角色">{{ roleText(detail.role) }}</el-descriptions-item>
        <el-descriptions-item label="模块">{{ detail.module || '-' }}</el-descriptions-item>
        <el-descriptions-item label="动作">{{ detail.action || '-' }}</el-descriptions-item>
        <el-descriptions-item label="HTTP方法">{{ detail.httpMethod || '-' }}</el-descriptions-item>
        <el-descriptions-item label="请求路径" :span="2">
          <span class="mono">{{ detail.uri || '-' }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="结果">
          <el-tag :type="detail.result === 1 ? 'success' : 'danger'" size="small">
            {{ detail.result === 1 ? '成功' : '失败' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="响应状态码">{{ detail.responseStatus ?? '-' }}</el-descriptions-item>
        <el-descriptions-item label="客户端IP">{{ detail.clientIp || '-' }}</el-descriptions-item>
        <el-descriptions-item label="耗时">{{ detail.durationMs ?? '-' }} ms</el-descriptions-item>
        <el-descriptions-item label="失败原因" :span="2">
          <span v-if="detail.errorMsg" class="mono">{{ detail.errorMsg }}</span>
          <span v-else class="muted">-</span>
        </el-descriptions-item>
        <el-descriptions-item label="User-Agent" :span="2">
          <span class="mono">{{ detail.userAgent || '-' }}</span>
        </el-descriptions-item>
      </el-descriptions>

      <div v-if="detail" class="audit-params">
        <p class="audit-params-title">请求参数快照（已脱敏）</p>
        <pre class="audit-params-body mono">{{ detail.requestParams || '(无请求体)' }}</pre>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { auditApi, AUDIT_MODULES } from '@/api/audit'
import type { AuditLogItem } from '@/api/audit'

const loading = ref(false)
const list = ref<AuditLogItem[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(20)

const dateRange = ref<string[]>([])
const failOnly = ref(false)
const detailVisible = ref(false)
const detail = ref<AuditLogItem | null>(null)

const filter = reactive<Record<string, any>>({
  role: undefined,
  module: undefined,
  result: undefined,
  operatorId: '',
  keyword: '',
})

// 请求序号：连点查询时丢弃过期响应，避免结果被旧请求覆盖
let requestSeq = 0

const cleanParams = () => {
  const params: Record<string, any> = {}
  for (const [key, value] of Object.entries(filter)) {
    if (value !== '' && value !== undefined && value !== null) params[key] = value
  }
  if (dateRange.value?.length === 2) {
    params.startDate = dateRange.value[0]
    params.endDate = dateRange.value[1]
  }
  if (failOnly.value) params.result = 0
  return params
}

const loadList = async () => {
  loading.value = true
  const seq = ++requestSeq
  try {
    const res = await auditApi.selectPage(pageNum.value, pageSize.value, cleanParams())
    if (seq !== requestSeq) return
    list.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const search = () => {
  pageNum.value = 1
  loadList()
}

const resetFilter = () => {
  filter.role = undefined
  filter.module = undefined
  filter.result = undefined
  filter.operatorId = ''
  filter.keyword = ''
  dateRange.value = []
  failOnly.value = false
  search()
}

const toggleFailOnly = () => {
  failOnly.value = !failOnly.value
  if (failOnly.value) filter.result = 0
  else filter.result = undefined
  search()
}

const handleSizeChange = () => {
  pageNum.value = 1
  loadList()
}

const viewDetail = (row: AuditLogItem) => {
  detail.value = row
  detailVisible.value = true
}

const roleText = (role?: string | null) => {
  if (role === 'ADMIN') return '管理员'
  if (role === 'USER') return '用户'
  if (role === 'ANON') return '匿名'
  return '-'
}
const roleTagType = (role?: string | null) => {
  if (role === 'ADMIN') return 'danger'
  if (role === 'USER') return 'info'
  return 'warning'
}

onMounted(() => {
  loadList()
})
</script>

<style scoped>
.audit-page {
  max-width: 1280px;
  margin: 0 auto;
}
.audit-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}
.audit-actions {
  display: flex;
  gap: 10px;
  flex: none;
}
.audit-tip {
  margin-bottom: 16px;
}
.audit-filter {
  margin-bottom: 4px;
}
.audit-pagination {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
.status-code {
  margin-left: 6px;
  font-size: 12px;
}
.audit-params {
  margin-top: 16px;
}
.audit-params-title {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--muted);
}
.audit-params-body {
  margin: 0;
  padding: 12px;
  max-height: 240px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
  background: var(--instrument);
  border: 1px solid var(--line);
  border-radius: 8px;
  font-size: 12px;
  line-height: 1.6;
}
.mono {
  font-family: var(--font-mono, ui-monospace, monospace);
}
.muted {
  color: var(--muted);
}
@media (max-width: 680px) {
  .audit-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
