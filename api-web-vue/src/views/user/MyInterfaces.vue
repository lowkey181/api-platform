<template>
  <div class="my-interfaces-container">
    <el-card>
      <template #header>
        <span>我的接口授权</span>
      </template>

      <el-table :data="tableData" v-loading="loading" style="width: 100%">
        <el-table-column prop="interfaceId" label="接口ID" width="100" />
        <el-table-column prop="name" label="接口名称" min-width="140" />
        <el-table-column prop="description" label="接口描述" min-width="160" show-overflow-tooltip />
        <el-table-column prop="url" label="接口路径" min-width="160" show-overflow-tooltip>
          <template #default="scope">
            <div style="display: flex; align-items: center; gap: 8px;">
              <span style="flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;">{{ scope.row.url }}</span>
              <el-button
                type="primary"
                size="small"
                @click="handleCopy(scope.row.url)"
                :icon="CopyDocument"
                circle
              />
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="method" label="请求方法" width="100" />
        <el-table-column prop="maxCallCount" label="总调用次数" width="110" />
        <el-table-column prop="usedCallCount" label="已使用次数" width="110" />
        <el-table-column label="剩余次数" width="100">
          <template #default="scope">
            <el-text v-if="scope.row.maxCallCount === -1" type="success">不限</el-text>
            <el-text v-else :type="scope.row.maxCallCount - scope.row.usedCallCount > 100 ? 'success' : 'warning'">
              {{ scope.row.maxCallCount - scope.row.usedCallCount }}
            </el-text>
          </template>
        </el-table-column>
        <el-table-column prop="expireTime" label="过期时间" width="180">
          <template #default="scope">
            {{ formatDate(scope.row.expireTime) }}
          </template>
        </el-table-column>
        <el-table-column prop="status" label="授权状态" width="100">
          <template #default="scope">
            <el-tag :type="scope.row.status === 1 ? 'success' : 'danger'" size="small">
              {{ scope.row.status === 1 ? '正常' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="接口状态" width="120">
          <template #default="scope">
            <el-tag :type="interfaceStatusTag(scope.row.interfaceStatus)" size="small" effect="plain">
              {{ interfaceStatusText(scope.row.interfaceStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="scope">
            <el-button
              type="primary"
              link
              @click="goDetail(scope.row)"
            >
              详情
            </el-button>
            <el-tooltip
              :disabled="canCall(scope.row)"
              :content="callDisabledReason(scope.row)"
              placement="top"
            >
              <span>
                <el-button
                  type="success"
                  link
                  @click="goDetail(scope.row)"
                  :disabled="!canCall(scope.row)"
                >
                  调用测试
                </el-button>
              </span>
            </el-tooltip>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="loadData"
        style="margin-top: 20px; justify-content: center"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { CopyDocument } from '@element-plus/icons-vue'
import { authApi } from '@/api/auth'
import { copyText } from '@/utils/clipboard'
import { formatDate } from '@/utils/format'

const router = useRouter()
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const tableData = ref<any[]>([])
const loading = ref(false)

const handleCopy = async (text: string) => {
  const ok = await copyText(text)
  if (ok) ElMessage.success('复制成功')
  else ElMessage.error('复制失败，请手动选择复制')
}

// 接口自身状态（来自 api_interface.status，后端以 interfaceStatus 别名返回）
const interfaceStatusText = (s?: number | null) => {
  if (s === 1) return '已上架'
  if (s === 2) return '待审核'
  if (s === 0) return '已下架'
  return '已删除'
}

const interfaceStatusTag = (s?: number | null) => {
  if (s === 1) return 'success'
  if (s === 2) return 'warning'
  return 'danger'
}

const quotaExhausted = (row: any) => {
  if (row.maxCallCount === -1) return false // -1 = 不限次
  return (row.maxCallCount ?? 0) <= (row.usedCallCount ?? 0)
}

const isExpired = (row: any) => !!row.expireTime && new Date(row.expireTime).getTime() <= Date.now()

const canCall = (row: any) =>
  row.status === 1 && row.interfaceStatus === 1 && !quotaExhausted(row) && !isExpired(row)

const callDisabledReason = (row: any) => {
  if (row.status !== 1) return '授权已被禁用'
  if (row.interfaceStatus === 2) return '接口正在审核中，暂不可用'
  if (row.interfaceStatus === 0) return '接口已下架，暂不可用'
  if (row.interfaceStatus == null) return '接口已被删除'
  if (isExpired(row)) return '接口权限已过期'
  if (quotaExhausted(row)) return '调用次数已用完'
  return ''
}

const goDetail = (row: any) => {
  router.push({ name: 'InterfaceDetail', params: { id: row.interfaceId } })
}

const loadData = async () => {
  loading.value = true
  try {
    const res = await authApi.selectPage(pageNum.value, pageSize.value)
    tableData.value = res.data.records || []
    total.value = res.data.total || 0
  } catch (error) {
    // 拦截器处理的错误
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  loadData()
})
</script>

<style scoped>
.my-interfaces-container {
  max-width: 1200px;
  margin: 0 auto;
}
</style>
