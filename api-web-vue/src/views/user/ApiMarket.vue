<template>
  <div class="api-market-container">
    <div class="market-head">
      <div>
        <h1 class="page-title">API 接口市场</h1>
        <p class="page-description">先看方法和路径，再看套餐。所有调用都经过网关验签和计费。</p>
      </div>
      <el-input
        v-model="searchText"
        placeholder="搜索接口名称"
        style="width: 300px"
        clearable
      >
        <template #prefix>
          <el-icon><Search /></el-icon>
        </template>
      </el-input>
    </div>

      <el-row :gutter="16" v-loading="loading">
        <el-col :xs="24" :sm="12" :lg="8" v-for="item in interfaceList" :key="item.id">
          <el-card shadow="never" class="api-card" :class="String(item.method || '').toUpperCase() === 'GET' ? 'is-get' : 'is-post'">
            <div class="api-top">
              <span class="method-pill" :class="String(item.method || '').toUpperCase() === 'GET' ? 'is-get' : String(item.method || '').toUpperCase() === 'POST' ? 'is-post' : 'is-other'">{{ item.method }}</span>
              <el-tag :type="item.status === 1 ? 'success' : 'danger'" size="small" effect="plain">
                {{ item.status === 1 ? '可用' : '不可用' }}
              </el-tag>
            </div>
            <h2 class="api-name">{{ item.name }}</h2>
            <p class="api-description">{{ item.description || '暂无描述' }}</p>
            <code class="api-url mono">{{ item.url }}</code>
            <div class="api-card-footer">
              <el-button type="primary" text @click="viewDetail(item)">接口详情</el-button>
              <el-button type="primary" text @click="viewProducts(item)" :disabled="item.status !== 1">
                查看套餐
              </el-button>
            </div>
          </el-card>
        </el-col>
      </el-row>

      <el-empty
        v-if="!loading && interfaceList.length === 0"
        :description="emptyDescription"
        :image-size="100"
      />

      <el-pagination
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[9, 12, 24]"
        layout="total, sizes, prev, pager, next"
        @current-change="loadInterfaces"
        @size-change="loadInterfaces"
        style="margin-top: 20px; justify-content: flex-start"
      />

    <!-- 套餐选择对话框 -->
    <el-dialog v-model="productDialogVisible" :title="`${currentInterface?.name} - 套餐列表`" width="60%">
      <el-table :data="productList" v-loading="productLoading">
        <el-table-column prop="productName" label="套餐名称" />
        <el-table-column prop="callCount" label="调用次数" />
        <el-table-column prop="price" label="价格（元）">
          <template #default="scope">
            ¥{{ scope.row.price }}
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="说明" />
        <el-table-column label="操作" width="120">
          <template #default="scope">
            <el-button
              type="primary"
              size="small"
              :loading="buying === scope.row.id"
              :disabled="buying !== null && buying !== scope.row.id"
              @click="handleBuy(scope.row)"
            >
              购买
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, onMounted, onBeforeUnmount, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import { interfaceApi } from '@/api/interface'
import { productApi } from '@/api/product'
import { orderApi } from '@/api/order'
import { readErrorMessage, readServerMessage, submitPayForm } from '@/utils/pay'

const router = useRouter()

const searchText = ref('')
const pageNum = ref(1)
const pageSize = ref(9)
const total = ref(0)
const interfaceList = ref<any[]>([])
const loading = ref(false)

const productDialogVisible = ref(false)
const productList = ref<any[]>([])
const productLoading = ref(false)
const currentInterface = ref<any>(null)

const emptyDescription = computed(() => {
  const keyword = searchText.value.trim()
  return keyword ? '没有匹配「' + keyword + '」的接口' : '暂无已上架接口'
})

// 仅应用最近一次请求的结果，避免较早的搜索响应覆盖新结果。
let requestSeq = 0
let searchTimer: ReturnType<typeof setTimeout> | null = null

const loadInterfaces = async () => {
  const seq = ++requestSeq
  loading.value = true
  try {
    const res = await interfaceApi.selectPage(pageNum.value, pageSize.value, 1, undefined, searchText.value.trim())
    if (seq !== requestSeq) return // 已有更新的请求，丢弃这次结果
    if (res.data && typeof res.data === 'object') {
      interfaceList.value = Array.isArray(res.data.records) ? res.data.records : []
      total.value = res.data.total || 0
    } else {
      interfaceList.value = []
      total.value = 0
    }
  } catch (error) {
    if (seq !== requestSeq) return
    console.error('加载接口列表失败:', error)
    interfaceList.value = []
    total.value = 0
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const viewDetail = (item: any) => {
  // 带上来源，详情页的面包屑和返回按钮才知道该回市场
  router.push({ name: 'InterfaceDetail', params: { id: item.id }, query: { from: 'market' } })
}

const viewProducts = async (item: any) => {
  if (productLoading.value) return // 防止重复加载
  currentInterface.value = item
  productDialogVisible.value = true
  productLoading.value = true
  try {
    const res = await productApi.selectPage(1, 100, item.id, 1)
    if (res.data && typeof res.data === 'object') {
      productList.value = Array.isArray(res.data.records) ? res.data.records : []
    } else {
      productList.value = []
    }
  } catch (error) {
    console.error('加载产品列表失败:', error)
    productList.value = []
  } finally {
    productLoading.value = false
  }
}

const buying = ref<number | null>(null)

const handleBuy = async (product: any) => {
  if (buying.value !== null) return // 防止重复点击生成重复订单
  buying.value = product.id
  try {
    const res = await orderApi.createOrder(product.id)
    const payload = typeof res.data === 'string' ? res.data : ''
    const contentType = String(res.headers?.['content-type'] || '')

    // 2xx 但返回 JSON，说明服务端把失败当成功返回了，不能静默当成表单
    if (contentType.includes('application/json')) {
      ElMessage.error(readServerMessage(payload) || '服务端未返回支付表单')
      return
    }
    submitPayForm(payload)
  } catch (error: any) {
    console.error('创建订单失败:', error)
    ElMessage.error(`发起支付失败：${readErrorMessage(error)}`)
  } finally {
    buying.value = null
  }
}

onMounted(() => {
  loadInterfaces()
})

// 延迟搜索请求，减少连续输入时的重复请求。
watch(searchText, () => {
  pageNum.value = 1
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => loadInterfaces(), 300)
})

onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<style scoped>
.market-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
}

.api-market-container {
  max-width: 1200px;
  margin: 0 auto;
}

.api-card {
  margin-bottom: 16px;
  min-height: 0;
  border-left-width: 3px;
}
.api-card.is-get {
  border-left-color: var(--pine);
}
.api-card.is-post {
  border-left-color: var(--amber);
}

.api-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}

.api-name {
  margin: 0 0 8px;
  font-weight: 700;
  font-size: 16px;
  line-height: 1.4;
  text-wrap: balance;
}

.api-description {
  color: var(--muted);
  margin: 0 0 12px;
  font-size: 13px;
  line-height: 1.65;
  overflow: hidden;
  text-overflow: ellipsis;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  min-height: 42px;
}

.api-url {
  display: block;
  font-size: 12px;
  color: var(--signal-ink);
  background: var(--signal-wash);
  border-radius: 6px;
  padding: 6px 9px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.api-card-footer {
  display: flex;
  justify-content: flex-start;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--line);
}
.api-card-footer :deep(.el-button) {
  padding-left: 0;
}

@media (max-width: 680px) {
  .market-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
