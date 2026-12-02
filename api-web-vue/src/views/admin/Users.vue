<template>
  <div class="users-container">
    <div class="users-head">
      <div>
        <h1 class="page-title">用户管理</h1>
        <p class="page-description">禁用用户后其 Token 立即失效，已有数据和已购套餐不受影响。</p>
      </div>
      <el-button type="primary" :loading="loading" @click="loadData">刷新</el-button>
    </div>

    <el-card shadow="never">
      <el-form :inline="true" :model="filter" size="small" class="users-filter">
        <el-form-item label="关键字">
          <el-input v-model="filter.keyword" placeholder="用户名 / 邮箱 / 手机号" clearable style="width: 220px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="filter.role" placeholder="全部角色" clearable style="width: 130px" @change="handleSearch">
            <el-option label="管理员" value="ADMIN" />
            <el-option label="普通用户" value="USER" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="resetFilter">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table :data="tableData" v-loading="loading" border style="width: 100%">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="username" label="用户名" />
        <el-table-column prop="role" label="角色" width="100">
          <template #default="scope">
            <el-tag :type="scope.row.role === 'ADMIN' ? 'danger' : 'primary'" size="small">
              {{ scope.row.role === 'ADMIN' ? '管理员' : '普通用户' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="email" label="邮箱" />
        <el-table-column prop="phone" label="手机号" />
        <el-table-column prop="status" label="状态" width="100">
          <template #default="scope">
            <el-switch
              v-model="scope.row.status"
              :active-value="1"
              :inactive-value="0"
              :disabled="scope.row.role === 'ADMIN'"
              @change="handleStatusChange(scope.row)"
            />
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180">
          <template #default="scope">
            {{ formatDate(scope.row.createTime) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="scope">
            <el-button 
              size="small" 
              type="danger" 
              @click="handleDelete(scope.row)"
              :loading="deletingId === scope.row.id"
              :disabled="scope.row.role === 'ADMIN' || deletingId !== null"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty
        v-if="!loading && tableData.length === 0"
        description="没有符合条件的用户"
        :image-size="90"
      />

      <div class="users-pagination">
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
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminApi } from '@/api/admin'

const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const tableData = ref<any[]>([])
const loading = ref(false)
const deletingId = ref<number | null>(null)

const filter = reactive<Record<string, any>>({ keyword: '', role: undefined })

// 请求序号：搜索框连续触发时丢弃过期响应，避免结果被旧请求覆盖
let requestSeq = 0
// 输入防抖：每敲一个字符就打一次接口会把列表刷成空
let searchTimer: ReturnType<typeof setTimeout> | null = null

const loadData = async () => {
  loading.value = true
  const seq = ++requestSeq
  try {
    const res = await adminApi.getUserList(pageNum.value, pageSize.value, filter.keyword || undefined, filter.role)
    if (seq !== requestSeq) return
    tableData.value = res.data.records || []
    total.value = res.data.total || 0
  } catch (error) {
    // Error handled by interceptor
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const handleSearch = () => {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    pageNum.value = 1
    loadData()
  }, 300)
}

const resetFilter = () => {
  filter.keyword = ''
  filter.role = undefined
  handleSearch()
}

const handleSizeChange = () => {
  pageNum.value = 1
  loadData()
}

const handleStatusChange = async (row: any) => {
  if (row.role === 'ADMIN') return
  try {
    await adminApi.updateUserStatus(row.id, row.status)
    ElMessage.success('状态更新成功')
  } catch (error) {
    // 失败时回滚开关并明确提示，否则界面显示与服务端不一致
    row.status = row.status === 1 ? 0 : 1
    ElMessage.error('状态更新失败')
  }
}

const handleDelete = async (row: any) => {
  try {
    await ElMessageBox.confirm('确定要删除该用户吗？', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return // 用户取消
  }

  deletingId.value = row.id
  try {
    await adminApi.deleteUser(row.id)
    ElMessage.success('删除成功')
    loadData()
  } catch (error) {
    // 拦截器已提示
  } finally {
    deletingId.value = null
  }
}

const formatDate = (dateStr: string) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

onMounted(() => {
  loadData()
})
</script>

<style scoped>
.users-container {
  max-width: 1280px;
  margin: 0 auto;
}
.users-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}
.users-filter {
  margin-bottom: 4px;
}
.users-pagination {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
@media (max-width: 680px) {
  .users-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
