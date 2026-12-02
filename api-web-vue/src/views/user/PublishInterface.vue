<template>
  <div class="publish-container">
    <el-card>
      <template #header>
        <span>{{ isEdit ? '编辑接口' : '发布接口' }}</span>
      </template>

      <el-form :model="form" :rules="rules" ref="formRef" label-width="120px">
        <el-alert
          v-if="isEdit && form.urlType === 2 && form.status === 2"
          type="warning"
          :closable="false"
          show-icon
          title="该接口正在审核中，管理员审核通过后才会对外上架"
          style="margin-bottom: 16px;"
        />
        <el-alert
          v-if="isEdit && form.urlType === 2 && form.status === 0 && form.reviewComment"
          type="error"
          :closable="false"
          show-icon
          :title="'审核被驳回：' + form.reviewComment"
          description="请修改后保存（将自动重新进入审核），或回到「我发布的接口」直接重新提交审核。"
          style="margin-bottom: 16px;"
        />
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="接口名称" prop="name">
              <el-input v-model="form.name" placeholder="如：天气查询API" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="请求方法" prop="method">
              <el-select v-model="form.method" style="width: 100%">
                <el-option label="GET" value="GET" />
                <el-option label="POST" value="POST" />
                <el-option label="PUT" value="PUT" />
                <el-option label="DELETE" value="DELETE" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="接口路径" prop="url">
          <el-input v-model="form.url" :disabled="!canEditRoute" placeholder="/api/weather/query（平台内唯一路径，调用方经网关访问该路径）" />
          <div v-if="form.urlType === 2" class="field-tip">平台访问路径：调用方统一请求该路径，由网关代理转发到下方「外部地址」</div>
          <div v-else-if="lockedInternal" class="field-tip">内部接口的路由路径由平台管理员维护，如需变更请联系管理员。</div>
        </el-form-item>

        <!-- 路径类型只对管理员暴露：内部接口(urlType=1)的 url 会被网关当内部服务路由转发，
             普通用户没有选择权，显示成选项只会造成误导，因此整项隐藏，值由服务端强制为 2。 -->
        <el-form-item v-if="isAdmin" label="路径类型" prop="urlType">
          <el-radio-group v-model="form.urlType">
            <el-radio :value="1">内部路径（网关转发）</el-radio>
            <el-radio :value="2">外部 URL（直接代理）</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item v-if="form.urlType === 2" label="外部地址" prop="externalUrl">
          <el-input v-model="form.externalUrl" placeholder="https://restapi.amap.com/v3/ip（必须 https，可带路径）" />
          <div class="field-tip">
            你发布的接口为「外部接口」：调用方请求上方平台路径，由网关以服务端身份代理请求该地址。
            仅支持 https 域名（不支持 IP、http、内网地址），提交后需管理员审核通过才会对外上架。
          </div>
        </el-form-item>

        <el-form-item label="接口描述" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="3" placeholder="描述接口功能和用途" />
        </el-form-item>

        <el-row :gutter="20">
          <el-col :span="8">
            <el-form-item label="分类" prop="category">
              <el-select v-model="form.category" style="width: 100%" filterable allow-create>
                <el-option label="天气" value="天气" />
                <el-option label="翻译" value="翻译" />
                <el-option label="AI" value="AI" />
                <el-option label="工具" value="工具" />
                <el-option label="金融" value="金融" />
                <el-option label="其他" value="其他" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="标签">
              <el-input v-model="form.tags" placeholder="免费,高可用（逗号分隔）" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="版本">
              <el-input v-model="form.version" placeholder="v1.0" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-row :gutter="20">
          <el-col :span="8">
            <el-form-item label="超时(ms)">
              <el-input-number v-model="form.timeoutMs" :min="100" :max="30000" :step="500" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="重试次数">
              <el-input-number v-model="form.retryCount" :min="0" :max="5" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="计费类型">
              <el-select v-model="form.pricingType" style="width: 100%">
                <el-option label="按次计费" :value="1" />
                <el-option label="包月套餐" :value="2" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="Webhook 地址">
          <el-input v-model="form.webhookUrl" placeholder="调用完成后回调地址（可选）" />
        </el-form-item>

        <el-form-item label="返回类型">
          <el-select v-model="form.responseType" style="width: 100%">
            <el-option label="JSON" value="json" />
            <el-option label="XML" value="xml" />
            <el-option label="Text" value="text" />
          </el-select>
        </el-form-item>

        <el-divider content-position="left">输入参数 (Request)</el-divider>
        <div style="margin-bottom: 12px; display: flex; gap: 8px; align-items: center;">
          <span class="param-hint">快速添加：</span>
          <el-input v-model="requestJsonStr" placeholder='粘贴 JSON，如 {"name":"aa","age":18}' style="flex: 1" />
          <el-button size="small" @click="parseJson(requestParams, requestJsonStr)">解析</el-button>
          <el-button size="small" @click="requestJsonStr = ''; requestParams = []">清空</el-button>
        </div>
        <div v-for="(param, index) in requestParams" :key="'r' + index" class="param-row">
          <el-input v-model="param.paramName" placeholder="参数名" style="width: 180px" />
          <el-select v-model="param.dataType" style="width: 120px">
            <el-option v-for="t in dataTypes" :key="t" :label="t" :value="t" />
          </el-select>
          <el-input v-model="param.description" placeholder="说明" style="width: 200px" />
          <el-input v-model="param.example" placeholder="示例值" style="width: 150px" />
          <el-checkbox v-model="param.required" :true-label="1" :false-label="0">必填</el-checkbox>
          <el-button type="danger" size="small" :icon="DeleteIcon" circle @click="removeParam(requestParams, index)" />
        </div>
        <el-button type="primary" plain size="small" @click="addParam(requestParams)">+ 添加请求参数</el-button>

        <el-divider content-position="left">输出参数 (Response)</el-divider>
        <div style="margin-bottom: 12px; display: flex; gap: 8px; align-items: center;">
          <span class="param-hint">快速添加：</span>
          <el-input v-model="responseJsonStr" placeholder='粘贴 JSON 响应体' style="flex: 1" />
          <el-button size="small" @click="parseJson(responseParams, responseJsonStr)">解析</el-button>
          <el-button size="small" @click="responseJsonStr = ''; responseParams = []">清空</el-button>
        </div>
        <div v-for="(param, index) in responseParams" :key="'s' + index" class="param-row">
          <el-input v-model="param.paramName" placeholder="参数名" style="width: 180px" />
          <el-select v-model="param.dataType" style="width: 120px">
            <el-option v-for="t in dataTypes" :key="t" :label="t" :value="t" />
          </el-select>
          <el-input v-model="param.description" placeholder="说明" style="width: 200px" />
          <el-input v-model="param.example" placeholder="示例值" style="width: 150px" />
          <el-checkbox v-model="param.required" :true-label="1" :false-label="0">必填</el-checkbox>
          <el-button type="danger" size="small" :icon="DeleteIcon" circle @click="removeParam(responseParams, index)" />
        </div>
        <el-button type="primary" plain size="small" @click="addParam(responseParams)">+ 添加响应参数</el-button>

        <el-divider content-position="left">套餐定价</el-divider>
        <div v-for="(pkg, index) in packages" :key="'p' + index" class="param-row">
          <el-input v-model="pkg.productName" placeholder="套餐名" style="width: 200px" />
          <el-input-number v-model="pkg.callCount" :min="1" style="width: 120px" />
          <el-input-number v-model="pkg.price" :min="0" :precision="2" :step="0.01" style="width: 120px" />
          <el-input-number v-model="pkg.days" :min="0" style="width: 130px" />
          <el-input v-model="pkg.remark" placeholder="说明" style="width: 150px" />
          <el-button type="danger" size="small" :icon="DeleteIcon" circle @click="packages.splice(index, 1)" />
        </div>
        <el-button type="primary" plain size="small" @click="addPackage">+ 添加套餐</el-button>

        <el-form-item label="上架状态" style="margin-top: 20px">
          <template v-if="form.urlType === 2">
            <el-alert
              type="warning"
              :closable="false"
              show-icon
              title="外部 URL 接口提交后进入「待审核」状态，管理员审核通过后才会上架"
              description="审核期间接口不会对外可见；修改外部地址或请求方法后需重新审核。"
            />
          </template>
          <el-radio-group v-else-if="isAdmin" v-model="form.status">
            <el-radio :value="1">立即上架</el-radio>
            <el-radio :value="0">存为草稿</el-radio>
          </el-radio-group>
          <el-alert
            v-else
            type="info"
            :closable="false"
            show-icon
            title="内部接口的上下架由管理员决定"
            description="保存后状态保持不变；如需上架/下架请联系平台管理员。"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="router.back()">取消</el-button>
        <el-button type="primary" @click="handleSubmit" :loading="submitLoading">{{ isEdit ? '保存修改' : '发布接口' }}</el-button>
      </template>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Delete as DeleteIcon } from '@element-plus/icons-vue'
import { useRoute, useRouter } from 'vue-router'
import { interfaceApi } from '@/api/interface'
import { productApi } from '@/api/product'
import { useUserStore } from '@/store/user'
import { validateForm } from '@/utils/form'

const userStore = useUserStore()
const route = useRoute()
const router = useRouter()
const isEdit = ref(false)
const submitLoading = ref(false)
const formRef = ref<FormInstance>()

// 内部接口(urlType=1)的 url 会被网关当作内部服务路由路径直接转发，
// 等于让发布者能触达平台内部任意端点，因此只有管理员可以发布/修改。
const isAdmin = computed(() => userStore.isAdmin)
// 路由相关字段（url / urlType）的编辑权：管理员全放开；普通用户仅在外部接口下可编辑
const canEditRoute = computed(() => isAdmin.value || form.urlType === 2)
// 编辑到一条历史内部接口、且当前用户不是管理员时给出说明（此时字段锁定）
const lockedInternal = computed(() => !isAdmin.value && form.urlType === 1)

const dataTypes = ['string', 'integer', 'number', 'boolean', 'object', 'array']

const form = reactive({
  id: undefined,
  name: '',
  url: '',
  method: 'GET',
  // 普通用户默认走外部 URL（内部接口服务端会拒）；管理员默认内部路径
  urlType: userStore.isAdmin ? 1 : 2,
  externalUrl: '',
  reviewComment: '',
  description: '',
  category: '其他',
  tags: '',
  version: 'v1.0',
  authorId: 0,
  authorName: '',
  webhookUrl: '',
  timeoutMs: 5000,
  retryCount: 0,
  pricingType: 1,
  dailyLimit: null,
  responseType: 'json',
  status: 0,
})

const requestParams = ref<Array<{ paramName: string; dataType: string; description: string; example: string; required: number; paramType: string; sortOrder: number }>>([])
const responseParams = ref<Array<{ paramName: string; dataType: string; description: string; example: string; required: number; paramType: string; sortOrder: number }>>([])
const packages = ref<Array<{ productName: string; callCount: number; price: number; days: number; remark: string; status: number }>>([])
const requestJsonStr = ref('')
const responseJsonStr = ref('')
// 加载时的安全字段快照（url/urlType/externalUrl/method），用于保存后判断是否触发了重新审核
const initialSecurity = ref({ url: '', urlType: 1, externalUrl: '', method: 'GET' })

const rules = reactive<FormRules>({
  name: [{ required: true, message: '请输入接口名称', trigger: 'blur' }],
  url: [{ required: true, message: '请输入接口路径', trigger: 'blur' }],
  method: [{ required: true, message: '请选择请求方法', trigger: 'change' }],
  category: [{ required: true, message: '请选择分类', trigger: 'change' }],
  externalUrl: [
    { required: true, message: '请输入外部接口地址', trigger: 'blur' },
    {
      validator: (_rule: any, value: string, callback: (e?: Error) => void) => {
        if (form.urlType !== 2 || !value) return callback()
        if (!/^https:\/\//i.test(value)) return callback(new Error('外部地址必须以 https:// 开头'))
        try {
          const u = new URL(value)
          // 前端做基础拦截；完整校验（内网/保留网段/DNS 解析）由服务端 EgressGuard 执行
          if (/^\d+\.\d+\.\d+\.\d+$/.test(u.hostname) || u.hostname.includes(':') || !u.hostname.includes('.')) {
            return callback(new Error('外部地址必须是域名，不能是 IP 或主机名'))
          }
          callback()
        } catch {
          callback(new Error('外部地址格式不正确'))
        }
      },
      trigger: 'blur',
    },
  ],
})

const addParam = (list: any[]) => {
  list.push({ paramName: '', dataType: 'string', description: '', example: '', required: 0, paramType: list === requestParams.value ? 'request' : 'response', sortOrder: list.length })
}

const removeParam = (list: any[], index: number) => {
  list.splice(index, 1)
}

const addPackage = () => {
  packages.value.push({ productName: '', callCount: 100, price: 0, days: 0, remark: '', status: 1 })
}

function jsType(val: any): string {
  if (val === null) return 'string'
  if (Array.isArray(val)) return 'array'
  const t = typeof val
  if (t === 'boolean') return 'boolean'
  if (t === 'number') return Number.isInteger(val) ? 'integer' : 'number'
  return 'string'
}

// 单次解析的规模上限：防止粘贴超大 JSON 时把页面卡死
const MAX_JSON_LENGTH = 100_000
const MAX_PARAMS = 200
const MAX_DEPTH = 6

function flattenObj(obj: any, prefix: string, list: any[], type: string, depth = 0) {
  for (const key of Object.keys(obj)) {
    if (list.length >= MAX_PARAMS) return
    const val = obj[key]
    const fullName = prefix ? `${prefix}.${key}` : key
    // 深度超限后不再展开，直接记为 object，避免深层嵌套递归拖垮页面
    if (depth >= MAX_DEPTH) {
      list.push({ paramName: fullName, dataType: 'object', description: '', example: '', required: 0, paramType: type, sortOrder: list.length })
      continue
    }
    if (Array.isArray(val)) {
      // 展开数组：取第一个元素的结构，用 lives[0].province 形式
      if (val.length > 0 && val[0] !== null && typeof val[0] === 'object' && !Array.isArray(val[0])) {
        flattenObj(val[0], `${fullName}[0]`, list, type, depth + 1)
      } else {
        list.push({
          paramName: fullName,
          dataType: 'array',
          description: '',
          example: Array.isArray(val) ? JSON.stringify(val).slice(0, 500) : String(val),
          required: 0,
          paramType: type,
          sortOrder: list.length,
        })
      }
    } else if (val !== null && typeof val === 'object') {
      flattenObj(val, fullName, list, type, depth + 1)
    } else {
      list.push({
        paramName: fullName,
        dataType: jsType(val),
        description: '',
        example: String(val),
        required: 0,
        paramType: type,
        sortOrder: list.length,
      })
    }
  }
}

const parseJson = (list: any[], jsonStr: string) => {
  const raw = (jsonStr || '').trim()
  if (!raw) {
    ElMessage.warning('请先粘贴 JSON')
    return
  }
  if (raw.length > MAX_JSON_LENGTH) {
    ElMessage.error(`JSON 过大（${raw.length} 字符），请控制在 ${MAX_JSON_LENGTH} 字符以内`)
    return
  }
  let obj: any
  try {
    obj = JSON.parse(raw)
  } catch {
    ElMessage.error('JSON 格式错误，请检查输入')
    return
  }
  if (typeof obj !== 'object' || obj === null || Array.isArray(obj)) {
    ElMessage.error('请输入 JSON 对象（以 { 开头）')
    return
  }
  const type = list === requestParams.value ? 'request' : 'response'
  const before = list.length
  flattenObj(obj, '', list, type)
  const added = list.length - before
  if (added >= MAX_PARAMS) {
    ElMessage.warning(`已达到单次 ${MAX_PARAMS} 个参数的上限，超出的部分被忽略`)
  } else {
    ElMessage.success(`已生成 ${added} 个参数`)
  }
}

const handleSubmit = async () => {
  if (submitLoading.value) return
  if (!(await validateForm(formRef.value))) return
  submitLoading.value = true
  try {
    // 真正的边界在服务端（前端校验可被绕过），这里只是提前给出明确提示。
    // 普通用户只有外部接口一种类型：新增时强制；编辑历史内部接口时仍允许改描述/套餐等
    // 非路由字段（url/urlType 已禁用，服务端也会拒），只拦“切成内部类型”这一动作。
    if (!isAdmin.value) {
      if (!isEdit.value) {
        form.urlType = 2
      } else if (form.urlType === 1 && initialSecurity.value.urlType !== 1) {
        ElMessage.error('内部接口仅管理员可发布，无法切换为内部路径')
        submitLoading.value = false
        return
      }
    }
    form.authorId = userStore.userId || 0
    form.authorName = userStore.username || ''
    // 切回内部接口时清空外链字段（服务端也会兜底清空，这里保证请求体干净）
    if (form.urlType !== 2) {
      form.externalUrl = ''
    }

    let apiId: number
    if (form.id) {
      await interfaceApi.update(form)
      apiId = form.id
    } else {
      const res = await interfaceApi.insert(form)
      apiId = res.data as number
    }

    await interfaceApi.saveParams(apiId, requestParams.value, 'request')
    await interfaceApi.saveParams(apiId, responseParams.value, 'response')

    // 套餐：先插入新的，再删除旧的。
    // 反过来（先删后插）时，一旦插入环节失败，用户的套餐会被清空且无法恢复。
    const existingProducts = await productApi.selectPage(1, 100, apiId, undefined)
    const existingRecords = existingProducts.data?.records || []
    const newPackages = packages.value.filter((pkg) => pkg.productName && pkg.productName.trim())
    for (const pkg of newPackages) {
      await productApi.insert({ ...pkg, interfaceId: apiId })
    }
    if (existingRecords.length) {
      try {
        for (const p of existingRecords) {
          await productApi.delete(p.id)
        }
      } catch (cleanupError) {
        // 新套餐已写入，旧套餐残留只会造成重复展示，不阻断主流程
        console.warn('清理旧套餐失败，请手动检查套餐列表', cleanupError)
        ElMessage.warning('新套餐已保存，但旧套餐清理失败，请到套餐管理中手动删除')
      }
    }

    // 是否改动安全字段（与后端 securityChanged 判定一致）
    const secChanged = form.url !== initialSecurity.value.url
      || form.urlType !== initialSecurity.value.urlType
      || (form.externalUrl || '') !== initialSecurity.value.externalUrl
      || form.method !== initialSecurity.value.method
    let successMsg: string
    if (!isEdit.value) {
      successMsg = form.urlType === 2 ? '已提交，等待管理员审核' : '发布成功！'
    } else if (form.urlType === 2 && secChanged) {
      successMsg = '已保存，接口重新进入待审核'
    } else {
      successMsg = '更新成功'
    }

    ElMessage.success(successMsg)
    window.history.back()
  } catch (error: any) {
    ElMessage.error(error.message || '操作失败')
  } finally {
    submitLoading.value = false
  }
}

onMounted(async () => {
  form.authorId = userStore.userId || 0
  form.authorName = userStore.username || ''
  // 新增场景：普通用户固定为外部 URL 接口（内部接口服务端会直接 403）
  form.urlType = isAdmin.value ? 1 : 2
  if (requestParams.value.length === 0) addParam(requestParams.value)
  if (packages.value.length === 0) addPackage()

  const editId = route.query.id
  if (editId) {
    isEdit.value = true
    await loadInterfaceData(Number(editId))
  }
})

const loadInterfaceData = async (id: number) => {
  try {
    const res = await interfaceApi.getById(id)
    const data = res.data
    if (!data) return
    Object.assign(form, data)
    form.authorId = userStore.userId
    form.authorName = userStore.username
    // 记录安全字段快照，用于保存时判断是否触发重新审核（与后端 securityChanged 一致）
    initialSecurity.value = {
      url: form.url || '',
      urlType: form.urlType ?? 1,
      externalUrl: form.externalUrl || '',
      method: form.method || 'GET',
    }

    const paramRes = await interfaceApi.getParams(id)
    if (paramRes.data) {
      requestParams.value = (paramRes.data.requestParams || []).map((p: any) => ({ ...p, paramType: 'request' }))
      responseParams.value = (paramRes.data.responseParams || []).map((p: any) => ({ ...p, paramType: 'response' }))
      if (requestParams.value.length === 0) addParam(requestParams.value)
    }

    const pkgRes = await productApi.selectPage(1, 100, id, undefined)
    const records = pkgRes.data?.records || []
    if (records.length > 0) {
      packages.value = records.map((p: any) => ({
        productName: p.productName,
        callCount: p.callCount,
        price: p.price,
        days: p.days || 0,
        remark: p.remark || '',
        status: p.status,
      }))
    }
  } catch {
    ElMessage.error('加载接口数据失败')
  }
}
</script>

<style scoped>
.param-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 8px;
}
.field-tip {
  font-size: 12px;
  color: var(--faint);
  line-height: 1.6;
  margin-top: 4px;
}
.param-hint {
  font-size: 13px;
  color: var(--muted);
}
.publish-container {
  max-width: 900px;
  margin: 0 auto;
}
@media (max-width: 680px) {
  .param-row :deep(.el-input),
  .param-row :deep(.el-select) {
    width: 100% !important;
  }
}
</style>
