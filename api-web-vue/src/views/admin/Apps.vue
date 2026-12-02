<template>
  <div class="apps-container">
    <div class="apps-head">
      <div>
        <h1 class="page-title">应用管理</h1>
        <p class="page-description">停用应用后，网关会在下一次调用时立即拒绝它的 AK/SK。</p>
      </div>
      <el-button type="primary" :loading="loading" @click="loadData">刷新</el-button>
    </div>

    <el-card shadow="never">
      <el-form :inline="true" :model="filter" size="small" class="apps-filter">
        <el-form-item label="关键字">
          <el-input v-model="filter.keyword" placeholder="应用名或 Access Key" clearable style="width: 220px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="用户ID">
          <el-input v-model="filter.userId" placeholder="按用户过滤" clearable style="width: 130px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="filter.status" placeholder="全部" clearable style="width: 120px" @change="handleSearch">
            <el-option label="启用" :value="1" />
            <el-option label="停用" :value="0" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="resetFilter">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="tableData" border style="width: 100%">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="appName" label="应用名" min-width="160" show-overflow-tooltip />
        <el-table-column label="所属用户" width="150">
          <template #default="scope">
            <span>{{ scope.row.username || scope.row.userId }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="accessKey" label="Access Key" min-width="200" show-overflow-tooltip>
          <template #default="scope">
            <span class="mono">{{ maskKey(scope.row.accessKey) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="Secret Key" width="120">
          <template #default>
            <el-tooltip content="明文仅向应用所有者一次性展示，管理端同样无法查看" placement="top">
              <span class="key-hidden">已隐藏</span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="scope">
            <el-tag :type="scope.row.status === 1 ? 'success' : 'danger'" size="small">
              {{ scope.row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180" />
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="scope">
            <el-button link size="small" @click="copyKey(scope.row)">复制AK</el-button>
            <el-button
              link
              size="small"
              :type="scope.row.status === 1 ? 'danger' : 'success'"
              :loading="togglingId === scope.row.id"
              @click="toggleStatus(scope.row)"
            >
              {{ scope.row.status === 1 ? '停用' : '启用' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && tableData.length === 0" description="没有符合条件的应用" :image-size="90" />

      <div class="apps-pagination">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :page-sizes="[10, 20, 50]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="loadData"
        />
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { appApi } from '@/api/app'
import { copyText } from '@/utils/clipboard'

const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const tableData = ref<any[]>([])
const loading = ref(false)
const togglingId = ref<number | null>(null)

const filter = reactive<Record<string, any>>({ keyword: '', userId: '', status: undefined })

const loadData = async () => {
  loading.value = true
  try {
    const res = await appApi.adminSelectPage(pageNum.value, pageSize.value, filter.keyword, filter.userId)
    let records: any[] = res.data?.records || []
    // 后端未加状态过滤，这里前端处理（应用总量可控，不影响分页正确性之外的场景）
    if (filter.status !== undefined && filter.status !== null) {
      records = records.filter((item: any) => item.status === filter.status)
    }
    tableData.value = records
    total.value = res.data?.total || 0
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  pageNum.value = 1
  loadData()
}

const resetFilter = () => {
  filter.keyword = ''
  filter.userId = ''
  filter.status = undefined
  handleSearch()
}

const handleSizeChange = () => {
  pageNum.value = 1
  loadData()
}

const toggleStatus = async (row: any) => {
  togglingId.value = row.id
  const next = row.status === 1 ? 0 : 1
  try {
    await appApi.updateAppStatus(row.id, next)
    row.status = next
    ElMessage.success(next === 1 ? '应用已启用' : '应用已停用，其 AK/SK 立即失效')
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.msg || '操作失败')
  } finally {
    togglingId.value = null
  }
}

const copyKey = async (row: any) => {
  const ok = await copyText(row.accessKey || '')
  if (ok) ElMessage.success('已复制 Access Key')
}

/** 列表不回显完整 AK，避免整页敏感串；完整值通过「复制AK」获取 */
const maskKey = (key?: string) => {
  if (!key) return '-'
  if (key.length <= 10) return key
  return `${key.slice(0, 6)}****${key.slice(-4)}`
}

onMounted(() => {
  loadData()
})
</script>

<style scoped>
.apps-container {
  max-width: 1280px;
  margin: 0 auto;
}
.apps-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}
.apps-filter {
  margin-bottom: 4px;
}
.apps-pagination {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
.key-hidden {
  color: var(--faint);
  letter-spacing: 1px;
}
.mono {
  font-family: var(--font-mono, ui-monospace, monospace);
}
@media (max-width: 680px) {
  .apps-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
