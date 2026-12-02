<template>
  <div class="interfaces-container">
    <el-card>
      <template #header>
        <div class="card-header">
          <span>接口管理</span>
          <div style="display: flex; gap: 10px; align-items: center;">
            <el-select v-model="statusFilter" clearable placeholder="全部状态" style="width: 130px" @change="loadData">
              <el-option label="待审核" :value="2" />
              <el-option label="已上架" :value="1" />
              <el-option label="已下架" :value="0" />
            </el-select>
            <!-- 内部接口走网关直连后端、外部接口走出网代理，两条链路排障方式完全不同，所以要能分开看 -->
            <el-select v-model="urlTypeFilter" clearable placeholder="全部类型" style="width: 130px" @change="loadData">
              <el-option label="内部路径" :value="1" />
              <el-option label="外部 URL" :value="2" />
            </el-select>
            <el-input
              v-model="keyword"
              clearable
              placeholder="名称 / 描述 / 路径"
              style="width: 200px"
              @clear="loadData"
              @keyup.enter="loadData"
            />
            <el-button type="primary" @click="handleAdd">新增接口</el-button>
          </div>
        </div>
      </template>

      <el-table :data="tableData" v-loading="loading" style="width: 100%">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="name" label="接口名称" min-width="140" />
        <el-table-column prop="url" label="平台路径" show-overflow-tooltip min-width="160" />
        <el-table-column label="类型" width="80">
          <template #default="scope">
            <el-tag :type="scope.row.urlType === 2 ? 'warning' : 'info'" size="small" effect="plain">
              {{ scope.row.urlType === 2 ? '外部' : '内部' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="外部地址" show-overflow-tooltip min-width="180">
          <template #default="scope">
            {{ scope.row.urlType === 2 ? (scope.row.externalUrl || '（未填写，当前使用平台路径转发）') : '-' }}
          </template>
        </el-table-column>
        <el-table-column prop="method" label="请求方法" width="90" />
        <el-table-column prop="description" label="描述" show-overflow-tooltip />
        <el-table-column prop="status" label="状态" width="100">
          <template #default="scope">
            <el-tag :type="statusTagType(scope.row.status)" size="small">
              {{ statusText(scope.row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="审核意见" show-overflow-tooltip min-width="140">
          <template #default="scope">
            <span v-if="scope.row.reviewComment" class="text-danger">{{ scope.row.reviewComment }}</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="170">
          <template #default="scope">
            {{ formatDate(scope.row.createTime) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="250" fixed="right">
          <template #default="scope">
            <template v-if="scope.row.status === 2">
              <el-button size="small" type="success" :loading="reviewingId === scope.row.id" :disabled="reviewingId !== null && reviewingId !== scope.row.id" @click="handleReview(scope.row, true)">通过</el-button>
              <el-button size="small" type="warning" :loading="reviewingId === scope.row.id" :disabled="reviewingId !== null && reviewingId !== scope.row.id" @click="handleReview(scope.row, false)">驳回</el-button>
            </template>
            <el-button size="small" @click="handleEdit(scope.row)">编辑</el-button>
            <el-button size="small" @click="openParams(scope.row)">参数</el-button>
            <el-button size="small" type="danger" @click="handleDelete(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty
        v-if="!loading && tableData.length === 0"
        description="没有符合条件的接口"
        :image-size="90"
      />

      <el-pagination
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="loadData"
        style="margin-top: 20px; justify-content: center"
      />
    </el-card>

    <!-- 新增/编辑对话框：基本信息 + 接口参数（参数在新增时会随接口落库后自动保存） -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="820px">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="100px" v-loading="paramLoading">
        <el-tabs v-model="dialogTab">
          <el-tab-pane label="基本信息" name="basic">
            <el-form-item label="接口名称" prop="name">
              <el-input v-model="form.name" placeholder="请输入接口名称" />
            </el-form-item>
            <el-form-item label="URL" prop="url">
              <el-input v-model="form.url" placeholder="请输入接口URL" />
            </el-form-item>
            <el-form-item label="请求方法" prop="method">
              <el-select v-model="form.method" placeholder="请选择请求方法">
                <el-option label="GET" value="GET" />
                <el-option label="POST" value="POST" />
                <el-option label="PUT" value="PUT" />
                <el-option label="DELETE" value="DELETE" />
              </el-select>
            </el-form-item>
            <el-form-item label="描述" prop="description">
              <el-input v-model="form.description" type="textarea" :rows="3" placeholder="请输入接口描述" />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-radio-group v-model="form.status">
                <el-radio :value="1">启用</el-radio>
                <el-radio :value="0">禁用</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-tab-pane>

          <el-tab-pane label="接口参数" name="params">
            <InterfaceParamEditor
              v-model:request="requestParams"
              v-model:response="responseParams"
              :persisted="!!form.id"
            />
          </el-tab-pane>
        </el-tabs>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit" :loading="submitLoading">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import InterfaceParamEditor from '@/components/InterfaceParamEditor.vue'
import { interfaceApi } from '@/api/interface'
import { validateForm } from '@/utils/form'
import { formatDate } from '@/utils/format'
import { reindex, toEditable, validateParamRows, type EditableParamRow } from '@/utils/param'

const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const tableData = ref<any[]>([])
const loading = ref(false)
const statusFilter = ref<number | undefined>(undefined)
const urlTypeFilter = ref<number | undefined>(undefined)
const keyword = ref('')
const reviewingId = ref<number | null>(null)

const dialogVisible = ref(false)
const dialogTitle = ref('新增接口')
/** 弹窗内当前 tab：basic=基本信息 params=接口参数 */
const dialogTab = ref<'basic' | 'params'>('basic')
const submitLoading = ref(false)
const paramLoading = ref(false)
const formRef = ref<FormInstance>()

/** 编辑弹窗中的请求参数和响应参数。 */
const requestParams = ref<EditableParamRow[]>([])
const responseParams = ref<EditableParamRow[]>([])
/** 参数加载成功后才允许保存；新增接口不需要预先加载。 */
const paramsLoaded = ref(false)

const form = reactive({
  id: undefined,
  name: '',
  url: '',
  method: 'GET',
  description: '',
  status: 1,
})

const rules = reactive<FormRules>({
  name: [{ required: true, message: '请输入接口名称', trigger: 'blur' }],
  url: [{ required: true, message: '请输入接口URL', trigger: 'blur' }],
  method: [{ required: true, message: '请选择请求方法', trigger: 'change' }],
})

const loadData = async () => {
  loading.value = true
  try {
    const res = await interfaceApi.selectPage(
      pageNum.value,
      pageSize.value,
      statusFilter.value ?? undefined,
      undefined,
      keyword.value.trim() || undefined,
      urlTypeFilter.value ?? undefined,
    )
    tableData.value = res.data.records || []
    total.value = res.data.total || 0
  } catch (error) {
    // 请求错误由响应拦截器提示。
  } finally {
    loading.value = false
  }
}

const statusText = (status: number) => {
  if (status === 1) return '已上架'
  if (status === 2) return '待审核'
  return '已下架'
}

const statusTagType = (status: number) => {
  if (status === 1) return 'success'
  if (status === 2) return 'warning'
  return 'danger'
}

const handleReview = async (row: any, approve: boolean) => {
  if (reviewingId.value !== null) return // 防止连点重复审核
  reviewingId.value = row.id
  try {
    let reason = ''
    if (approve) {
      await ElMessageBox.confirm(
        `确认通过接口「${row.name}」的审核？\n外部地址：${row.externalUrl || row.url}\n通过后该接口将对外上架。`,
        '审核确认',
        { confirmButtonText: '通过', cancelButtonText: '取消', type: 'info' }
      )
    } else {
      const { value } = await ElMessageBox.prompt('请输入驳回原因（发布者可见）', '驳回接口', {
        confirmButtonText: '驳回',
        cancelButtonText: '取消',
        inputPlaceholder: '如：目标地址不合规',
        inputValidator: (v: string) => (v && v.trim().length > 0 ? true : '驳回原因不能为空'),
      })
      reason = (value || '').trim()
    }
    await interfaceApi.review(row.id, approve, reason)
    ElMessage.success(approve ? '已通过审核，接口上架' : '已驳回')
    loadData()
  } catch {
    // 用户取消；请求错误由拦截器提示。
  } finally {
    reviewingId.value = null
  }
}

// 加载接口的请求参数和响应参数。
const loadParams = async (interfaceId: number) => {
  if (!interfaceId) return
  paramLoading.value = true
  try {
    const res = await interfaceApi.getParams(interfaceId)
    requestParams.value = toEditable(res.data?.requestParams)
    responseParams.value = toEditable(res.data?.responseParams)
    paramsLoaded.value = true
  } catch (error) {
    requestParams.value = []
    responseParams.value = []
    paramsLoaded.value = false
    ElMessage.warning('接口参数加载失败，为避免覆盖线上数据，本次不回写参数')
  } finally {
    paramLoading.value = false
  }
}

/** 分别保存请求参数和响应参数；空数组表示清空对应类别。 */
const saveParams = async (interfaceId: number) => {
  const invalid =
    validateParamRows(requestParams.value, '请求参数') ||
    validateParamRows(responseParams.value, '响应参数')
  if (invalid) {
    ElMessage.error(invalid)
    return false
  }
  reindex(requestParams.value)
  reindex(responseParams.value)
  await interfaceApi.saveParams(interfaceId, requestParams.value, 'request')
  await interfaceApi.saveParams(interfaceId, responseParams.value, 'response')
  return true
}

const handleAdd = () => {
  dialogTitle.value = '新增接口'
  resetForm()
  requestParams.value = []
  responseParams.value = []
  paramsLoaded.value = true // 新增场景：用户在这里填什么就存什么
  dialogTab.value = 'basic'
  dialogVisible.value = true
}

// 仅复制接口编辑字段，避免将列表附加字段提交给服务端。
const handleEdit = async (row: any) => {
  dialogTitle.value = '编辑接口'
  Object.assign(form, {
    id: row.id,
    name: row.name || '',
    url: row.url || '',
    method: row.method || 'GET',
    description: row.description || '',
    status: row.status ?? 1,
  })
  dialogTab.value = 'basic'
  dialogVisible.value = true
  await loadParams(row.id)
}

// 从列表进入参数页签。
const openParams = async (row: any) => {
  await handleEdit(row)
  dialogTab.value = 'params'
}

const handleDelete = async (row: any) => {
  try {
    await ElMessageBox.confirm('确定要删除该接口吗？', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning',
    })
    await interfaceApi.delete(row.id)
    ElMessage.success('删除成功')
    loadData()
  } catch (error) {
    // 用户取消；请求错误由拦截器提示。
  }
}

const handleSubmit = async () => {
  if (submitLoading.value) return
  if (!(await validateForm(formRef.value))) {
    dialogTab.value = 'basic' // 校验不通过多半在基本信息页，切回去让用户看见红字
    return
  }
  submitLoading.value = true
  try {
    let savedId: number | null = null
    if (form.id) {
      await interfaceApi.update(form)
      savedId = Number(form.id)
    } else {
      const res = await interfaceApi.insert(form)
      // 保存参数前需要先取得新接口 ID。
      savedId = res.data != null ? Number(res.data) : null
    }

    // 先保存接口，再保存其参数。
    const hasParams = requestParams.value.length > 0 || responseParams.value.length > 0
    if (savedId && paramsLoaded.value && (hasParams || dialogTab.value === 'params')) {
      const ok = await saveParams(savedId)
      if (!ok) {
        submitLoading.value = false
        return
      }
    }

    ElMessage.success(form.id ? '更新成功' : '新增成功')
    dialogVisible.value = false
    loadData()
  } catch (error) {
    // 请求错误由响应拦截器提示。
  } finally {
    submitLoading.value = false
  }
}

const resetForm = () => {
  form.id = undefined
  form.name = ''
  form.url = ''
  form.method = 'GET'
  form.description = ''
  form.status = 1
  // 移除表格行中的非表单字段。
  ;(form as any).urlType = 1
  ;(form as any).externalUrl = ''
}

onMounted(() => {
  loadData()
})
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.text-danger {
  color: var(--rust);
}
</style>
