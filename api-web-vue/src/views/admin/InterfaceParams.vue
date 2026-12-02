<template>
  <div class="param-page">
    <div class="param-head">
      <div>
        <h1 class="page-title">接口参数</h1>
        <p class="page-description">
          参数定义决定在线测试的表单和 Agent 工具的 JSON Schema。缺定义的接口，Agent 永远看不到它的入参。
        </p>
      </div>
      <div class="head-actions">
        <el-button @click="loadData">刷新</el-button>
        <el-button type="primary" @click="openEditor()">配置接口参数</el-button>
      </div>
    </div>

    <el-alert
      class="param-alert"
      type="info"
      show-icon
      :closable="false"
      title="改动走整类替换"
      description="本页的新增/编辑/删除都会按「请求/响应」整类提交：服务端先删掉该类型原有参数再写入新的。编辑某个接口的参数时看到的就是它现有的全部参数。"
    />

    <el-card shadow="never">
      <el-form :inline="true" :model="filter" size="small" class="param-filter">
        <el-form-item label="接口ID">
          <el-input
            v-model="filter.interfaceId"
            placeholder="精确匹配"
            clearable
            style="width: 130px"
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="filter.paramType" placeholder="全部" clearable style="width: 130px" @change="search">
            <el-option label="请求参数" value="request" />
            <el-option label="响应参数" value="response" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词">
          <el-input
            v-model="filter.keyword"
            placeholder="参数名 / 说明 / 接口名"
            clearable
            style="width: 220px"
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetFilter">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="rows" border style="width: 100%">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="interfaceId" label="接口ID" width="90" />
        <el-table-column label="接口名称" min-width="160" show-overflow-tooltip>
          <template #default="scope">{{ scope.row.interfaceName || '-' }}</template>
        </el-table-column>
        <el-table-column label="类型" width="100">
          <template #default="scope">
            <el-tag :type="scope.row.paramType === 'request' ? 'primary' : 'success'" size="small" effect="plain">
              {{ scope.row.paramType === 'request' ? '请求' : '响应' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="paramName" label="参数名" min-width="140" show-overflow-tooltip />
        <el-table-column label="数据类型" width="100">
          <template #default="scope">
            <span class="mono">{{ scope.row.dataType || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="必填" width="80" align="center">
          <template #default="scope">
            <el-tag v-if="scope.row.required === 1" type="danger" size="small" effect="plain">必填</el-tag>
            <span v-else class="muted">否</span>
          </template>
        </el-table-column>
        <el-table-column label="说明" min-width="180" show-overflow-tooltip>
          <template #default="scope">{{ scope.row.description || '-' }}</template>
        </el-table-column>
        <el-table-column label="示例" min-width="140" show-overflow-tooltip>
          <template #default="scope">
            <span class="mono">{{ scope.row.example || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="默认值" min-width="120" show-overflow-tooltip>
          <template #default="scope">
            <span class="mono">{{ scope.row.defaultVal || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="sortOrder" label="排序" width="80" />
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="scope">
            <el-button link size="small" type="primary" @click="openEditor(scope.row.interfaceId)">编辑</el-button>
            <el-button link size="small" type="danger" @click="handleDelete(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && rows.length === 0" description="没有符合条件的参数定义" :image-size="90" />

      <div class="param-pagination">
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

    <!-- 参数编辑：以「接口」为单位整类替换 -->
    <el-dialog v-model="editVisible" :title="editTitle" width="860px">
      <el-form :inline="true" size="small" class="param-editor-pick">
        <el-form-item label="接口">
          <el-select
            v-model="editInterfaceId"
            filterable
            placeholder="选择要配置参数的接口"
            style="width: 320px"
            :loading="interfaceLoading"
            @change="loadInterfaceParams"
          >
            <el-option
              v-for="apiInterface in interfaceOptions"
              :key="apiInterface.id"
              :label="`${apiInterface.name}（ID: ${apiInterface.id}）`"
              :value="apiInterface.id"
            />
          </el-select>
        </el-form-item>
      </el-form>

      <el-alert
        v-if="!editInterfaceId"
        type="warning"
        show-icon
        :closable="false"
        title="先选一个接口再改参数"
        description="参数是挂在接口上的，没有接口就无从归属。"
      />

      <InterfaceParamEditor
        v-else
        v-model:request="requestRows"
        v-model:response="responseRows"
        v-loading="editLoading"
        :persisted="true"
      />

      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="editSaving"
          :disabled="!editInterfaceId || !paramsLoaded"
          @click="handleSaveParams"
        >保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import InterfaceParamEditor from '@/components/InterfaceParamEditor.vue'
import { interfaceApi } from '@/api/interface'
import type { InterfaceParamItem } from '@/api/interface'
import { reindex, toEditable, validateParamRows, type EditableParamRow } from '@/utils/param'

const rows = ref<InterfaceParamItem[]>([])
const loading = ref(false)
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)

const filter = reactive<Record<string, any>>({ interfaceId: '', paramType: undefined, keyword: '' })

// 参数编辑状态。
const editVisible = ref(false)
const editInterfaceId = ref<number | undefined>(undefined)
const editLoading = ref(false)
const editSaving = ref(false)
const requestRows = ref<EditableParamRow[]>([])
const responseRows = ref<EditableParamRow[]>([])
/** 参数加载成功后才允许保存，避免加载失败时误清空数据。 */
const paramsLoaded = ref(false)

const interfaceOptions = ref<any[]>([])
const interfaceLoading = ref(false)

const editTitle = computed(() => {
  if (!editInterfaceId.value) return '配置接口参数'
  const hit = interfaceOptions.value.find((item) => item.id === editInterfaceId.value)
  return `配置参数 · ${hit ? hit.name : `接口 ${editInterfaceId.value}`}`
})

// 仅应用最近一次查询的结果。
let requestSeq = 0

const cleanParams = (obj: Record<string, any>) => {
  const params: Record<string, any> = {}
  for (const [key, value] of Object.entries(obj)) {
    if (value !== '' && value !== undefined && value !== null) params[key] = value
  }
  return params
}

const loadData = async () => {
  loading.value = true
  const seq = ++requestSeq
  try {
    const res = await interfaceApi.adminSelectParams(pageNum.value, pageSize.value, cleanParams(filter))
    if (seq !== requestSeq) return
    rows.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const search = () => {
  pageNum.value = 1
  loadData()
}

const resetFilter = () => {
  filter.interfaceId = ''
  filter.paramType = undefined
  filter.keyword = ''
  search()
}

const handleSizeChange = () => {
  pageNum.value = 1
  loadData()
}

const loadInterfaceOptions = async () => {
  if (interfaceOptions.value.length) return
  interfaceLoading.value = true
  try {
    const res = await interfaceApi.selectPage(1, 1000)
    interfaceOptions.value = res.data?.records || []
  } catch (error) {
    interfaceOptions.value = []
  } finally {
    interfaceLoading.value = false
  }
}

/** 打开参数编辑；未传接口 ID 时由用户选择接口。 */
const openEditor = async (interfaceId?: number) => {
  editVisible.value = true
  await loadInterfaceOptions()
  if (interfaceId) {
    editInterfaceId.value = interfaceId
    await loadInterfaceParams()
  } else if (!editInterfaceId.value) {
    requestRows.value = []
    responseRows.value = []
    paramsLoaded.value = false
  }
}

const loadInterfaceParams = async () => {
  if (!editInterfaceId.value) return
  editLoading.value = true
  try {
    const res = await interfaceApi.getParams(editInterfaceId.value)
    requestRows.value = toEditable(res.data?.requestParams)
    responseRows.value = toEditable(res.data?.responseParams)
    paramsLoaded.value = true
  } catch (error) {
    requestRows.value = []
    responseRows.value = []
    paramsLoaded.value = false
    ElMessage.warning('参数加载失败，为避免覆盖线上数据，已禁用保存')
  } finally {
    editLoading.value = false
  }
}

const handleSaveParams = async () => {
  if (!editInterfaceId.value || editSaving.value) return
  const invalid =
    validateParamRows(requestRows.value, '请求参数') ||
    validateParamRows(responseRows.value, '响应参数')
  if (invalid) {
    ElMessage.error(invalid)
    return
  }
  editSaving.value = true
  try {
    reindex(requestRows.value)
    reindex(responseRows.value)
    // 分别保存请求参数和响应参数；空数组会清空对应类别。
    await interfaceApi.saveParams(editInterfaceId.value, requestRows.value, 'request')
    await interfaceApi.saveParams(editInterfaceId.value, responseRows.value, 'response')
    ElMessage.success('参数已保存')
    editVisible.value = false
    loadData()
  } catch (error) {
    // 请求错误由响应拦截器提示。
  } finally {
    editSaving.value = false
  }
}

/** 删除单条参数，并将该接口对应类别的剩余参数整体保存。 */
const handleDelete = async (row: InterfaceParamItem) => {
  try {
    await ElMessageBox.confirm(
      `确认删除参数「${row.paramName}」？\n该操作会按「${row.paramType === 'request' ? '请求' : '响应'}参数」整类重新写入，同接口的其它参数保持不变。`,
      '删除参数',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' }
    )
  } catch {
    return
  }
  try {
    const res = await interfaceApi.getParams(row.interfaceId)
    const key = row.paramType === 'request' ? 'requestParams' : 'responseParams'
    const rest = toEditable(res.data?.[key]).filter((item) => item.id !== row.id)
    reindex(rest)
    await interfaceApi.saveParams(row.interfaceId, rest, row.paramType === 'request' ? 'request' : 'response')
    ElMessage.success('参数已删除')
    loadData()
  } catch (error) {
    // 请求错误由响应拦截器提示。
  }
}

onMounted(() => {
  loadData()
})
</script>

<style scoped>
.param-page {
  max-width: 1280px;
  margin: 0 auto;
}
.param-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}
.param-alert {
  margin-bottom: 16px;
}
.head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.param-editor-pick {
  margin-bottom: 8px;
}
.param-filter {
  margin-bottom: 4px;
}
.param-pagination {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
.mono {
  font-family: var(--font-mono, ui-monospace, monospace);
}
.muted {
  color: var(--muted);
}
@media (max-width: 680px) {
  .param-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
