<template>
  <div class="products-container">
    <el-card>
      <template #header>
        <div class="card-header">
          <span>产品套餐管理</span>
          <el-button type="primary" @click="handleAdd">新增套餐</el-button>
        </div>
      </template>

      <!-- 按接口筛选：选中接口直接看它名下的套餐；接口有效性用于捞挂在失效接口上的无效售卖 -->
      <el-form :inline="true" size="small" class="product-filter">
        <el-form-item label="所属接口">
          <el-select
            v-model="filterInterfaceId"
            clearable
            filterable
            placeholder="全部接口"
            style="width: 260px"
            :loading="interfaceLoading"
            @change="handleFilterChange"
          >
            <el-option
              v-for="apiInterface in interfaceOptions"
              :key="apiInterface.id"
              :label="`${apiInterface.name}（ID: ${apiInterface.id}）`"
              :value="apiInterface.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="接口有效性">
          <el-select
            v-model="filterInterfaceStatus"
            clearable
            placeholder="全部"
            style="width: 130px"
            @change="handleFilterChange"
          >
            <el-option label="只看有效接口" :value="1" />
            <el-option label="只看失效接口" :value="0" />
          </el-select>
        </el-form-item>
        <el-form-item label="套餐状态">
          <el-select
            v-model="filterStatus"
            clearable
            placeholder="全部"
            style="width: 120px"
            @change="handleFilterChange"
          >
            <el-option label="上架" :value="1" />
            <el-option label="下架" :value="0" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button @click="resetFilter">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table :data="tableData" v-loading="loading" style="width: 100%">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="productName" label="套餐名称" />
        <el-table-column label="所属接口" min-width="160" show-overflow-tooltip>
          <template #default="scope">
            {{ scope.row.interfaceName || `ID: ${scope.row.interfaceId}` }}
          </template>
        </el-table-column>
        <el-table-column prop="interfaceId" label="接口ID" width="90" />
        <el-table-column label="接口状态" width="100">
          <template #default="scope">
            <el-tag :type="interfaceStatusTagType(scope.row.interfaceStatus)" size="small" effect="plain">
              {{ interfaceStatusText(scope.row.interfaceStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="callCount" label="调用次数" />
        <el-table-column label="有效天数" width="100">
          <template #default="scope">
            <span>{{ daysText(scope.row.days) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="price" label="价格（元）">
          <template #default="scope">
            ¥{{ scope.row.price }}
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="说明" show-overflow-tooltip />
        <el-table-column prop="status" label="状态" width="100">
          <template #default="scope">
            <el-switch
              v-model="scope.row.status"
              :active-value="1"
              :inactive-value="0"
              @change="handleStatusChange(scope.row)"
            />
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180">
          <template #default="scope">
            {{ formatDate(scope.row.createTime) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="scope">
            <el-button size="small" @click="handleEdit(scope.row)">编辑</el-button>
            <el-button size="small" type="danger" @click="handleDelete(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty
        v-if="!loading && tableData.length === 0"
        description="没有符合条件的套餐"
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

    <!-- 新增/编辑对话框 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="600px">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="100px">
        <el-form-item label="套餐名称" prop="productName">
          <el-input v-model="form.productName" placeholder="请输入套餐名称" />
        </el-form-item>
        <el-form-item label="所属接口" prop="interfaceId">
          <el-select
            v-model="form.interfaceId"
            placeholder="请选择接口"
            filterable
            style="width: 100%"
            :loading="interfaceLoading"
          >
            <el-option
              v-for="apiInterface in interfaceOptions"
              :key="apiInterface.id"
              :label="`${apiInterface.name}（ID: ${apiInterface.id}）`"
              :value="apiInterface.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="调用次数" prop="callCount">
          <el-input-number v-model="form.callCount" :min="1" placeholder="请输入调用次数" />
        </el-form-item>
        <el-form-item label="有效天数" prop="days">
          <el-input-number v-model="form.days" :min="0" placeholder="0 = 永久有效" />
        </el-form-item>
        <el-form-item>
          <span class="days-hint">
            0 = 永久有效；大于 0 则在购买时把套餐天数累加到授权到期时间上（续购自动顺延）。
          </span>
        </el-form-item>
        <el-form-item label="价格" prop="price">
          <el-input-number v-model="form.price" :min="0" :precision="2" placeholder="请输入价格" />
        </el-form-item>
        <el-form-item label="说明" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="3" placeholder="请输入套餐说明" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="form.status">
            <el-radio :value="1">上架</el-radio>
            <el-radio :value="0">下架</el-radio>
          </el-radio-group>
        </el-form-item>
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
import { productApi } from '@/api/product'
import { interfaceApi } from '@/api/interface'
import { validateForm } from '@/utils/form'
import { formatDate } from '@/utils/format'

const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const tableData = ref<any[]>([])
const loading = ref(false)
const interfaceOptions = ref<any[]>([])
const interfaceLoading = ref(false)

// 筛选条件：接口 / 接口有效性 / 套餐上下架
const filterInterfaceId = ref<number | undefined>(undefined)
const filterInterfaceStatus = ref<number | undefined>(undefined)
const filterStatus = ref<number | undefined>(undefined)

const dialogVisible = ref(false)
const dialogTitle = ref('新增套餐')
const submitLoading = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  id: undefined,
  productName: '',
  interfaceId: undefined,
  callCount: undefined,
  days: 0,
  price: undefined,
  remark: '',
  status: 1,
})

const rules = reactive<FormRules>({
  productName: [{ required: true, message: '请输入套餐名称', trigger: 'blur' }],
  interfaceId: [{ required: true, message: '请选择接口', trigger: 'change' }],
  callCount: [{ required: true, message: '请输入调用次数', trigger: 'blur' }],
  price: [{ required: true, message: '请输入价格', trigger: 'blur' }],
})

const loadData = async () => {
  loading.value = true
  try {
    const res = await productApi.selectPage(
      pageNum.value,
      pageSize.value,
      filterInterfaceId.value,
      filterStatus.value,
      filterInterfaceStatus.value,
    )
    tableData.value = res.data.records || []
    total.value = res.data.total || 0
  } catch (error) {
    // Error handled by interceptor
  } finally {
    loading.value = false
  }
}

const handleFilterChange = () => {
  pageNum.value = 1
  loadData()
}

const resetFilter = () => {
  filterInterfaceId.value = undefined
  filterInterfaceStatus.value = undefined
  filterStatus.value = undefined
  handleFilterChange()
}

/** 有效天数展示：后端 0 表示永久，null 是历史脏数据 */
const daysText = (days?: number | null) => {
  if (days === null || days === undefined) return '-'
  return days === 0 ? '永久' : `${days} 天`
}

/** interfaceStatus 由 selectPage 联表带回来：1 有效，其余（下架/待审核/草稿）对用户都不可用 */
const interfaceStatusText = (status?: number | null) => (status === 1 ? '有效' : '已失效')
const interfaceStatusTagType = (status?: number | null) => (status === 1 ? 'success' : 'danger')

const handleAdd = () => {
  dialogTitle.value = '新增套餐'
  resetForm()
  dialogVisible.value = true
  loadInterfaceOptions()
}

const handleEdit = (row: any) => {
  dialogTitle.value = '编辑套餐'
  // 只回填表单字段：Object.assign(row) 会把 createTime 等也带进请求体
  Object.assign(form, {
    id: row.id,
    productName: row.productName || '',
    interfaceId: row.interfaceId,
    callCount: row.callCount,
    days: row.days ?? 0,
    price: row.price,
    remark: row.remark || '',
    status: row.status ?? 1,
  })
  dialogVisible.value = true
  loadInterfaceOptions()
}

// 接口下拉是低频变动数据，加载过就不再重复请求（新增 / 编辑对话框共用）
const loadInterfaceOptions = async () => {
  if (interfaceOptions.value.length) return
  interfaceLoading.value = true
  try {
    // 不传 authorId，获取所有用户发布的接口。
    const res = await interfaceApi.selectPage(1, 1000)
    interfaceOptions.value = res.data.records || []
  } catch (error) {
    interfaceOptions.value = []
  } finally {
    interfaceLoading.value = false
  }
}

const handleDelete = async (row: any) => {
  try {
    await ElMessageBox.confirm('确定要删除该套餐吗？', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning',
    })
    await productApi.delete(row.id)
    ElMessage.success('删除成功')
    loadData()
  } catch (error) {
    // Cancelled or error
  }
}

const handleStatusChange = async (row: any) => {
  try {
    await productApi.updateStatus(row.id, row.status)
    ElMessage.success('状态更新成功')
  } catch (error) {
    // 失败时回滚开关，并明确告知，否则界面显示与服务端不一致
    row.status = row.status === 1 ? 0 : 1
    ElMessage.error('状态更新失败')
  }
}

const handleSubmit = async () => {
  if (submitLoading.value) return
  if (!(await validateForm(formRef.value))) return
  submitLoading.value = true
  try {
    if (form.id) {
      await productApi.update(form)
      ElMessage.success('更新成功')
    } else {
      await productApi.insert(form)
      ElMessage.success('新增成功')
    }
    dialogVisible.value = false
    loadData()
  } catch (error) {
    // Error handled by interceptor
  } finally {
    submitLoading.value = false
  }
}

const resetForm = () => {
  form.id = undefined
  form.productName = ''
  form.interfaceId = undefined
  form.callCount = undefined
  form.days = 0
  form.price = undefined
  form.remark = ''
  form.status = 1
}

onMounted(() => {
  loadData()
  // 顶部"所属接口"下拉需要先有数据，否则管理员只能对着裸 ID 筛
  loadInterfaceOptions()
})
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.product-filter {
  margin-bottom: 4px;
}
.days-hint {
  font-size: 12px;
  color: var(--muted);
}
</style>
