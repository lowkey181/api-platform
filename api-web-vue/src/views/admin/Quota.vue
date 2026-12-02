<template>
  <div class="quota-page">
    <div class="quota-head">
      <div>
        <h1 class="page-title">接口授权</h1>
        <p class="page-description">谁对哪个接口有多少次调用权限。额度用完或过期后，网关会直接拒绝。</p>
      </div>
      <div>
        <el-button type="primary" @click="openCreate">新增授权</el-button>
      </div>
    </div>

    <el-card shadow="never">
      <el-form :inline="true" :model="filter" size="small" class="quota-filter">
        <el-form-item label="用户ID">
          <el-input v-model="filter.userId" placeholder="用户ID" clearable style="width: 120px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="接口ID">
          <el-input v-model="filter.interfaceId" placeholder="接口ID" clearable style="width: 120px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="filter.status" placeholder="全部" clearable style="width: 120px" @change="handleSearch">
            <el-option label="启用" :value="1" />
            <el-option label="禁用" :value="0" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="resetFilter">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="records" border style="width: 100%">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column label="用户" width="150">
          <template #default="scope">
            <span>{{ scope.row.username || scope.row.userId }}</span>
          </template>
        </el-table-column>
        <el-table-column label="接口" min-width="180" show-overflow-tooltip>
          <template #default="scope">
            {{ scope.row.name || `接口 #${scope.row.interfaceId}` }}
          </template>
        </el-table-column>
        <el-table-column label="已用 / 总量" width="220">
          <template #default="scope">
            <div class="usage-cell">
              <el-progress
                :percentage="usagePercent(scope.row)"
                :status="usagePercent(scope.row) >= 100 ? 'exception' : undefined"
                :stroke-width="10"
              />
              <span class="mono usage-text">
                {{ scope.row.usedCallCount ?? 0 }} / {{ scope.row.maxCallCount ?? 0 }}
              </span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="过期时间" width="170">
          <template #default="scope">
            <span v-if="scope.row.expireTime">{{ scope.row.expireTime }}</span>
            <el-tag v-else type="success" size="small" effect="plain">永久</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="接口状态" width="110">
          <template #default="scope">
            <el-tag :type="interfaceStatusType(scope.row.interfaceStatus)" size="small">
              {{ interfaceStatusText(scope.row.interfaceStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="授权状态" width="100">
          <template #default="scope">
            <el-tag :type="scope.row.status === 1 ? 'success' : 'danger'" size="small">
              {{ scope.row.status === 1 ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="scope">
            <el-button link size="small" type="primary" @click="openEdit(scope.row)">编辑</el-button>
            <el-button
              link
              size="small"
              :type="scope.row.status === 1 ? 'warning' : 'success'"
              @click="toggleStatus(scope.row)"
            >
              {{ scope.row.status === 1 ? '禁用' : '启用' }}
            </el-button>
            <el-button link size="small" type="danger" @click="handleDelete(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && records.length === 0" description="没有符合条件的授权记录" :image-size="90" />

      <div class="quota-pagination">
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

    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑授权' : '新增授权'" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
        <el-form-item label="用户" prop="userId">
          <el-select
            v-model="form.userId"
            filterable
            remote
            reserve-keyword
            :remote-method="searchUsers"
            :loading="userLoading"
            placeholder="输入用户名搜索"
            style="width: 100%"
            :disabled="isEdit"
          >
            <el-option v-for="u in userOptions" :key="u.id" :label="`${u.username}（ID ${u.id}）`" :value="u.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="接口" prop="interfaceId">
          <el-select
            v-model="form.interfaceId"
            filterable
            remote
            reserve-keyword
            :remote-method="searchInterfaces"
            :loading="interfaceLoading"
            placeholder="输入接口名搜索"
            style="width: 100%"
            :disabled="isEdit"
          >
            <el-option v-for="i in interfaceOptions" :key="i.id" :label="`${i.name || i.url}（ID ${i.id}）`" :value="i.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="调用总量" prop="maxCallCount">
          <el-input-number v-model="form.maxCallCount" :min="0" :step="10" style="width: 100%" />
        </el-form-item>
        <el-form-item v-if="isEdit" label="已用次数">
          <el-input-number v-model="form.usedCallCount" :min="0" style="width: 100%" />
        </el-form-item>
        <el-form-item label="过期时间">
          <el-date-picker
            v-model="form.expireTime"
            type="datetime"
            placeholder="留空表示永久有效"
            value-format="YYYY-MM-DD HH:mm:ss"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item v-if="isEdit" label="">
          <el-checkbox v-model="form.clearExpireTime">设为永久有效（清空过期时间）</el-checkbox>
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.statusOn" active-text="启用" inactive-text="禁用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { adminApi } from '@/api/admin'
import { authApi } from '@/api/auth'
import type { InterfaceAuth } from '@/api/auth'
import { interfaceApi } from '@/api/interface'
import { validateForm } from '@/utils/form'

const loading = ref(false)
const records = ref<InterfaceAuth[]>([])
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const filter = reactive<Record<string, any>>({ userId: '', interfaceId: '', status: undefined })

const dialogVisible = ref(false)
const isEdit = ref(false)
const submitting = ref(false)
const formRef = ref<FormInstance | null>(null)

const userOptions = ref<any[]>([])
const interfaceOptions = ref<any[]>([])
const userLoading = ref(false)
const interfaceLoading = ref(false)

const form = reactive<Record<string, any>>({
  id: undefined,
  userId: undefined,
  interfaceId: undefined,
  maxCallCount: 100,
  usedCallCount: 0,
  expireTime: '',
  clearExpireTime: false,
  statusOn: true,
})

const rules: FormRules = {
  userId: [{ required: true, message: '请选择用户', trigger: 'change' }],
  interfaceId: [{ required: true, message: '请选择接口', trigger: 'change' }],
  maxCallCount: [{ required: true, message: '请填写调用总量', trigger: 'blur' }],
}

const cleanQuery = () => {
  const query: Record<string, any> = {}
  if (filter.userId !== '' && filter.userId !== undefined) query.userId = filter.userId
  if (filter.interfaceId !== '' && filter.interfaceId !== undefined) query.interfaceId = filter.interfaceId
  if (filter.status !== undefined && filter.status !== null) query.status = filter.status
  return query
}

const loadData = async () => {
  loading.value = true
  try {
    const res = await authApi.adminSelectPage(pageNum.value, pageSize.value, cleanQuery())
    records.value = res.data?.records || []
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
  filter.userId = ''
  filter.interfaceId = ''
  filter.status = undefined
  handleSearch()
}
const handleSizeChange = () => {
  pageNum.value = 1
  loadData()
}

const searchUsers = async (keyword: string) => {
  userLoading.value = true
  try {
    const res = await adminApi.getUserList(1, 20, keyword)
    userOptions.value = res.data?.records || []
  } finally {
    userLoading.value = false
  }
}

const searchInterfaces = async (keyword: string) => {
  interfaceLoading.value = true
  try {
    const res = await interfaceApi.selectPage(1, 20, 1, undefined, keyword)
    interfaceOptions.value = res.data?.records || []
  } finally {
    interfaceLoading.value = false
  }
}

const openCreate = () => {
  isEdit.value = false
  Object.assign(form, {
    id: undefined,
    userId: undefined,
    interfaceId: undefined,
    maxCallCount: 100,
    usedCallCount: 0,
    expireTime: '',
    clearExpireTime: false,
    statusOn: true,
  })
  userOptions.value = []
  interfaceOptions.value = []
  dialogVisible.value = true
}

const openEdit = (row: InterfaceAuth) => {
  isEdit.value = true
  Object.assign(form, {
    id: row.id,
    userId: row.userId,
    interfaceId: row.interfaceId,
    maxCallCount: row.maxCallCount ?? 0,
    usedCallCount: row.usedCallCount ?? 0,
    expireTime: row.expireTime || '',
    clearExpireTime: false,
    statusOn: row.status === 1,
  })
  userOptions.value = [{ id: row.userId, username: row.username || row.userId }]
  interfaceOptions.value = [{ id: row.interfaceId, name: row.name }]
  dialogVisible.value = true
}

const submit = async () => {
  if (!(await validateForm(formRef.value))) return
  submitting.value = true
  try {
    const payload: Record<string, any> = {
      maxCallCount: form.maxCallCount,
      status: form.statusOn ? 1 : 0,
    }
    if (isEdit.value) {
      payload.id = form.id
      payload.usedCallCount = form.usedCallCount
      payload.clearExpireTime = form.clearExpireTime
      if (!form.clearExpireTime && form.expireTime) payload.expireTime = form.expireTime
      await authApi.update(payload)
    } else {
      payload.userId = form.userId
      payload.interfaceId = form.interfaceId
      payload.expireTime = form.expireTime || null
      await authApi.insert(payload)
    }
    ElMessage.success(isEdit.value ? '授权已更新' : '授权已创建')
    dialogVisible.value = false
    await loadData()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.msg || error?.message || '保存失败')
  } finally {
    submitting.value = false
  }
}

const toggleStatus = async (row: InterfaceAuth) => {
  try {
    await authApi.update({ id: row.id, status: row.status === 1 ? 0 : 1 })
    ElMessage.success(row.status === 1 ? '已禁用该授权' : '已启用该授权')
    await loadData()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.msg || '操作失败')
  }
}

const handleDelete = async (row: InterfaceAuth) => {
  try {
    await ElMessageBox.confirm('删除后该用户将失去此接口的调用权限，确定删除吗？', '删除授权', {
      type: 'warning',
      confirmButtonText: '确定删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await authApi.remove(row.id)
    ElMessage.success('已删除')
    await loadData()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.msg || '删除失败')
  }
}

const usagePercent = (row: InterfaceAuth) => {
  const max = row.maxCallCount ?? 0
  const used = row.usedCallCount ?? 0
  if (max <= 0) return 100
  return Math.min(100, Math.round((used / max) * 100))
}

const interfaceStatusText = (status?: number) => {
  if (status === 1) return '已上架'
  if (status === 2) return '待审核'
  if (status === 0) return '已下架'
  return '接口已删除'
}
const interfaceStatusType = (status?: number) => {
  if (status === 1) return 'success'
  if (status === 2) return 'warning'
  if (status === 0) return 'info'
  return 'danger'
}

onMounted(() => {
  loadData()
})
</script>

<style scoped>
.quota-page {
  max-width: 1280px;
  margin: 0 auto;
}
.quota-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}
.quota-filter {
  margin-bottom: 4px;
}
.quota-pagination {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
.usage-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.usage-text {
  font-size: 12px;
  color: var(--muted);
}
.mono {
  font-family: var(--font-mono, ui-monospace, monospace);
}
@media (max-width: 680px) {
  .quota-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
