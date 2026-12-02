<template>
  <div class="my-publish-container">
    <el-card>
      <template #header>
        <div class="card-header">
          <span>我发布的接口</span>
          <el-button type="primary" @click="$router.push('/user/publish-interface')">+ 发布新接口</el-button>
        </div>
      </template>

      <el-table :data="interfaces" v-loading="loading" style="width: 100%">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="name" label="接口名称" min-width="150" />
        <el-table-column prop="url" label="路径" show-overflow-tooltip min-width="200" />
        <el-table-column prop="method" label="方法" width="80" />
        <el-table-column label="类型" width="80">
          <template #default="scope">
            <el-tag :type="scope.row.urlType === 2 ? 'warning' : 'info'" size="small" effect="plain">
              {{ scope.row.urlType === 2 ? '外部' : '内部' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="170">
          <template #default="scope">
            <el-tag v-if="scope.row.status === 2" type="warning" size="small">待审核</el-tag>
            <template v-else-if="scope.row.urlType === 2 && scope.row.status === 0">
              <el-tag type="danger" size="small">{{ scope.row.reviewComment ? '已驳回' : '已下架' }}</el-tag>
              <div v-if="scope.row.reviewComment" class="reject-reason" :title="scope.row.reviewComment">
                原因：{{ scope.row.reviewComment }}
              </div>
              <el-button
                size="small"
                type="warning"
                plain
                style="margin-top: 4px; margin-left: 0;"
                :loading="scope.row._resubmitting"
                @click="resubmitReview(scope.row)"
              >重新提交审核</el-button>
            </template>
            <el-switch
              v-else
              v-model="scope.row.status"
              :active-value="1"
              :inactive-value="0"
              @change="toggleStatus(scope.row)"
              :loading="scope.row._loading"
            />
          </template>
        </el-table-column>
        <el-table-column label="套餐数" width="90" align="center">
          <template #default="scope">
            <!-- 统计还没回来 / 统计失败时显示 '-'，不编造 0 -->
            <span v-if="productCounts[scope.row.id] === undefined" class="count-pending">-</span>
            <el-tag v-else size="small" effect="plain" :type="(productCounts[scope.row.id] ?? 0) > 0 ? 'success' : 'info'">
              {{ productCounts[scope.row.id] }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="380" fixed="right">
          <template #default="scope">
            <el-button size="small" type="primary" @click="openInterfaceDetail(scope.row)">测试接口</el-button>
            <el-button size="small" @click="openProductDialog(scope.row)">套餐管理</el-button>
            <el-button size="small" type="primary" @click="editInterface(scope.row)">编辑</el-button>
            <el-popconfirm title="确定删除？" @confirm="deleteInterface(scope.row.id)">
              <template #reference>
                <el-button size="small" type="danger">删除</el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>

      <el-alert
        v-if="loadError"
        title="接口列表加载失败"
        description="请检查网络后重试；你的接口和审核状态不会因加载失败而改变。"
        type="error"
        show-icon
        :closable="false"
        style="margin-top: 12px"
      >
        <template #default>
          <el-button size="small" type="danger" plain @click="loadInterfaces">重试</el-button>
        </template>
      </el-alert>
      <el-empty
        v-if="!loading && !loadError && interfaces.length === 0"
        description="还没有发布接口"
        :image-size="90"
      >
        <el-button type="primary" @click="$router.push('/user/publish-interface')">发布第一个接口</el-button>
      </el-empty>

      <el-pagination
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="loadInterfaces"
        style="margin-top: 20px; justify-content: center"
      />
    </el-card>

    <!-- 套餐管理对话框 -->
    <el-dialog v-model="productDialogVisible" :title="'套餐管理 - ' + currentInterface?.name" width="700px">
      <div style="margin-bottom: 12px;">
        <el-button type="primary" size="small" @click="openProductForm()">+ 添加套餐</el-button>
      </div>
      <el-table :data="products" v-loading="productLoading" style="width: 100%">
        <el-table-column prop="productName" label="套餐名" min-width="150" />
        <el-table-column prop="callCount" label="调用次数" width="110" />
        <el-table-column prop="price" label="价格" width="100">
          <template #default="scope">¥{{ scope.row.price }}</template>
        </el-table-column>
        <el-table-column prop="days" label="天数" width="80">
          <template #default="scope">{{ scope.row.days || '永久' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="scope">
            <el-tag :type="scope.row.status === 1 ? 'success' : 'danger'" size="small">
              {{ scope.row.status === 1 ? '上架' : '下架' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="scope">
            <el-button size="small" @click="openProductForm(scope.row)">编辑</el-button>
            <el-button size="small" @click="toggleProduct(scope.row)">
              {{ scope.row.status === 1 ? '下架' : '上架' }}
            </el-button>
            <el-popconfirm title="确定删除？" @confirm="deleteProduct(scope.row.id)">
              <template #reference>
                <el-button size="small" type="danger">删除</el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <!-- 套餐编辑表单 -->
    <el-dialog v-model="productFormVisible" :title="productForm.id ? '编辑套餐' : '添加套餐'" width="500px">
      <el-form :model="productForm" label-width="100px">
        <el-form-item label="套餐名称" required>
          <el-input v-model="productForm.productName" placeholder="如：基础版-100次" />
        </el-form-item>
        <el-form-item label="调用次数" required>
          <el-input-number v-model="productForm.callCount" :min="1" :step="100" style="width: 100%" />
        </el-form-item>
        <el-form-item label="价格" required>
          <el-input-number v-model="productForm.price" :min="0" :precision="2" :step="0.01" style="width: 100%" />
        </el-form-item>
        <el-form-item label="有效天数">
          <el-input-number v-model="productForm.days" :min="0" :step="30" style="width: 100%" />
          <div style="font-size: 12px; color: #999; margin-top: 4px;">0 = 永久有效</div>
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="productForm.status">
            <el-radio :value="1">立即上架</el-radio>
            <el-radio :value="0">下架</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="productFormVisible = false">取消</el-button>
        <el-button type="primary" @click="saveProduct" :loading="productSaveLoading">保存</el-button>
      </template>
    </el-dialog>

  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import { interfaceApi } from '@/api/interface'
import { productApi } from '@/api/product'

const userStore = useUserStore()
const router = useRouter()

const loading = ref(false)
const loadError = ref(false)
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const interfaces = ref<any[]>([])
// 接口 id -> 套餐数。未统计到 / 统计失败时该键不存在，列显示 '-'。
const productCounts = ref<Record<number, number>>({})

const productDialogVisible = ref(false)
const productLoading = ref(false)
const currentInterface = ref<any>(null)
const products = ref<any[]>([])

const productFormVisible = ref(false)
const productSaveLoading = ref(false)
const productForm = reactive({
  id: undefined,
  productName: '',
  callCount: 100,
  price: 0,
  days: 0,
  status: 1,
})


const loadInterfaces = async () => {
  loading.value = true
  loadError.value = false
  try {
    const res = await interfaceApi.selectPage(pageNum.value, pageSize.value, undefined, userStore.userId)
    interfaces.value = res.data.records || []
    total.value = res.data.total || 0
    // 删除末页最后一条记录后返回上一页。
    if (interfaces.value.length === 0 && pageNum.value > 1) {
      pageNum.value -= 1
      await loadInterfaces()
      return
    }
    await loadProductCounts(interfaces.value)
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

/** 批量查询当前页各接口的套餐数量。 */
const loadProductCounts = async (rows: any[]) => {
  const ids = rows.map(row => row.id).filter((id): id is number => typeof id === 'number')
  if (ids.length === 0) {
    productCounts.value = {}
    return
  }
  try {
    const res = await productApi.countByInterfaceIds(ids)
    const counts = res.data || {}
    const next: Record<number, number> = {}
    for (const id of ids) {
      next[id] = counts[String(id)] ?? 0
    }
    productCounts.value = next
  } catch {
    // 统计失败不该把整张表带下水：清空后这些行显示 '-'
    productCounts.value = {}
  }
}

/** 套餐增删改/上下架后刷新对应那一个接口的计数 */
const refreshProductCount = async (interfaceId?: number) => {
  if (typeof interfaceId !== 'number') return
  const row = interfaces.value.find(item => item.id === interfaceId)
  if (!row) return
  await loadProductCounts([row])
}

const toggleStatus = async (row: any) => {
  row._loading = true
  try {
    await interfaceApi.update({ id: row.id, status: row.status })
    ElMessage.success('状态已更新')
  } catch {
    row.status = row.status === 1 ? 0 : 1
    ElMessage.error('操作失败')
  } finally {
    row._loading = false
  }
}

const resubmitReview = async (row: any) => {
  row._resubmitting = true
  try {
    await interfaceApi.resubmit(row.id)
    ElMessage.success('已重新提交审核，请等待管理员处理')
    await loadInterfaces()
  } catch {
    // 错误信息由拦截器提示
  } finally {
    row._resubmitting = false
  }
}

const editInterface = (row: any) => {
  router.push(`/user/publish-interface?id=${row.id}`)
}

const deleteInterface = async (id: number) => {
  try {
    await interfaceApi.delete(id)
    ElMessage.success('删除成功')
    // 删到当前页为空时，loadInterfaces 会自纠退回上一页
    if (interfaces.value.length === 1 && pageNum.value > 1) pageNum.value -= 1
    loadInterfaces()
  } catch {
    ElMessage.error('删除失败')
  }
}

const openProductDialog = async (row: any) => {
  currentInterface.value = row
  productDialogVisible.value = true
  productLoading.value = true
  products.value = []
  try {
    const res = await productApi.selectPage(1, 100, row.id, undefined)
    products.value = res.data.records || []
  } catch {
    ElMessage.error('加载套餐失败')
  } finally {
    productLoading.value = false
  }
}

const openProductForm = (row?: any) => {
  if (row) {
    Object.assign(productForm, {
      id: row.id,
      productName: row.productName,
      callCount: row.callCount,
      price: row.price,
      days: row.days || 0,
      status: row.status,
    })
  } else {
    Object.assign(productForm, {
      id: undefined,
      productName: '',
      callCount: 100,
      price: 0,
      days: 0,
      status: 1,
    })
  }
  productFormVisible.value = true
}

const saveProduct = async () => {
  if (!productForm.productName) {
    ElMessage.warning('请输入套餐名称')
    return
  }
  productSaveLoading.value = true
  try {
    const data = { ...productForm, interfaceId: currentInterface.value.id }
    if (data.id) {
      await productApi.update(data)
    } else {
      await productApi.insert(data)
    }
    ElMessage.success('保存成功')
    productFormVisible.value = false
    await refreshProductCount(currentInterface.value?.id)
    openProductDialog(currentInterface.value)
  } catch {
    ElMessage.error('保存失败')
  } finally {
    productSaveLoading.value = false
  }
}

const toggleProduct = async (row: any) => {
  try {
    await productApi.updateStatus(row.id, row.status === 1 ? 0 : 1)
    row.status = row.status === 1 ? 0 : 1
    ElMessage.success('状态已更新')
  } catch {
    ElMessage.error('操作失败')
  }
}

const deleteProduct = async (id: number) => {
  try {
    await productApi.delete(id)
    ElMessage.success('删除成功')
    await refreshProductCount(currentInterface.value?.id)
    openProductDialog(currentInterface.value)
  } catch {
    ElMessage.error('删除失败')
  }
}

const openInterfaceDetail = (row: any) => {
  router.push(`/user/interface-detail/${row.id}`)
}

onMounted(() => {
  loadInterfaces()
})
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.reject-reason {
  font-size: 12px;
  color: var(--rust);
  line-height: 1.5;
  margin-top: 4px;
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.count-pending {
  color: var(--faint);
}
.my-publish-container {
  /* 多了一列「套餐数」，原 1200px 会把「操作」列挤出容器导致横向滚动 */
  max-width: 1320px;
  margin: 0 auto;
}
</style>
