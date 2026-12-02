<template>
  <div class="detail-container" v-loading="loading">
    <!-- 顶部返回 / 面包屑 -->
    <div class="detail-bar">
      <el-button text :icon="ArrowLeft" @click="goBack">返回</el-button>
      <el-divider direction="vertical" />
        <el-breadcrumb separator="/">
          <el-breadcrumb-item :to="{ name: cameFromMarket ? 'ApiMarket' : 'MyInterfaces' }">
            {{ cameFromMarket ? 'API 市场' : '我的接口' }}
          </el-breadcrumb-item>
          <el-breadcrumb-item>接口详情</el-breadcrumb-item>
        </el-breadcrumb>
    </div>

    <el-empty v-if="!loading && !detail" description="未找到该接口">
      <el-button type="primary" @click="goBack">返回我的接口</el-button>
    </el-empty>

    <template v-if="detail">
      <!-- 头部信息卡片 -->
      <el-card class="hero-card" :body-style="{ padding: '24px 24px 20px' }">
        <div class="hero-top">
          <span class="method-pill" :class="(detail.method || '').toUpperCase() === 'GET' ? 'is-get' : (detail.method || '').toUpperCase() === 'POST' ? 'is-post' : 'is-other'">{{ detail.method }}</span>
          <h1 class="hero-title">{{ detail.name }}</h1>
          <el-tag v-if="detail.isOfficial === 1" type="info" size="small" effect="plain">官方</el-tag>
          <el-tag :type="interfaceStatusType" size="small" effect="plain">
            {{ interfaceStatusLabel }}
          </el-tag>
        </div>
        <p class="hero-desc prose">{{ detail.description || '暂无接口描述' }}</p>
        <div class="request-strip hero-strip" @click="copy(fullUrl)">
          <div class="request-strip__row">
            <span class="request-strip__url">{{ fullUrl }}</span>
            <el-button text size="small" :icon="CopyDocument" class="strip-copy">复制</el-button>
          </div>
        </div>
      </el-card>

      <el-alert
        v-if="detail.status !== 1"
        :type="detail.status === 2 ? 'warning' : 'error'"
        :title="`当前接口状态：${interfaceStatusLabel}`"
        description="该接口暂不可调用。已购额度和授权信息仍可在“我的接口授权”中查看。"
        :closable="false"
        show-icon
        class="status-notice"
      />

      <el-row :gutter="20" class="detail-body">
        <!-- 左列：基本信息 + 参数 -->
        <el-col :xs="24" :lg="14">
          <el-card class="block-card">
            <template #header><span class="card-title">基本信息</span></template>
            <el-descriptions :column="2" border>
              <el-descriptions-item label="接口分类">{{ detail.category || '-' }}</el-descriptions-item>
              <el-descriptions-item label="版本">{{ detail.version || '-' }}</el-descriptions-item>
              <el-descriptions-item label="请求方法">
                <el-tag :type="methodTagType" size="small" effect="plain">{{ detail.method }}</el-tag>
              </el-descriptions-item>
              <el-descriptions-item label="返回类型">{{ detail.responseType || 'json' }}</el-descriptions-item>
              <el-descriptions-item label="作者">{{ detail.authorName || '平台' }}</el-descriptions-item>
              <el-descriptions-item label="路径类型">
                {{ detail.urlType === 2 ? '外部地址' : '内部接口' }}
              </el-descriptions-item>
              <el-descriptions-item label="超时时间">{{ detail.timeoutMs ?? '-' }} ms</el-descriptions-item>
              <el-descriptions-item label="重试次数">{{ detail.retryCount ?? 0 }}</el-descriptions-item>
              <el-descriptions-item label="计费类型">
                {{ detail.pricingType === 2 ? '包月' : '按次' }}
              </el-descriptions-item>
              <el-descriptions-item label="每日上限">{{ detail.dailyLimit ?? '不限' }}</el-descriptions-item>
              <el-descriptions-item label="创建时间" :span="2">{{ formatDate(detail.createTime) }}</el-descriptions-item>
              <el-descriptions-item label="标签" :span="2">
                <template v-if="tagList.length">
                  <el-tag v-for="t in tagList" :key="t" size="small" class="tag-item">{{ t }}</el-tag>
                </template>
                <span v-else>-</span>
              </el-descriptions-item>
            </el-descriptions>
          </el-card>

          <el-card class="block-card">
            <template #header><span class="card-title">参数定义</span></template>
            <el-tabs v-model="paramTab">
              <el-tab-pane label="请求参数" name="request">
                <ParamTable :data="requestParams" />
              </el-tab-pane>
              <el-tab-pane label="响应参数" name="response">
                <ParamTable :data="responseParams" />
              </el-tab-pane>
            </el-tabs>
          </el-card>
        </el-col>

        <!-- 右列：在线测试 + 调用示例 -->
        <el-col :xs="24" :lg="10">
          <el-card class="block-card">
            <template #header>
              <span class="card-title">在线测试</span>
              <span class="card-sub">后端代签代发，无需手动生成签名</span>
            </template>

            <el-alert
              v-if="!hasApp"
              type="warning"
              :closable="false"
              show-icon
              title="尚未创建应用"
              description='需要先到「我的应用」创建一个应用，才能在线测试。'
              style="margin-bottom: 16px"
            />

            <el-form label-position="top">
              <el-form-item label="请求地址">
                <el-input :model-value="detail.method + '  ' + fullUrl" readonly>
                  <template #append>
                    <el-button @click="copy(fullUrl)">复制</el-button>
                  </template>
                </el-input>
              </el-form-item>
              <el-form-item label="请求参数 (JSON)">
                <el-input
                  v-model="testBody"
                  type="textarea"
                  :rows="6"
                  :placeholder="testPlaceholder"
                />
              </el-form-item>
              <el-button type="primary" :loading="testing" :disabled="detail.status !== 1" :icon="VideoPlay" @click="runTest" style="width: 100%">
                发送请求
              </el-button>
            </el-form>

            <!-- 结果区（内联展示，非弹窗） -->
            <div v-if="testResult || testError" class="test-result">
              <div class="result-bar">
                <el-tag :type="resultStatusType">
                  {{ testResult ? testResult.httpStatus : '调用失败' }}
                </el-tag>
                <span v-if="testResult" class="result-time">耗时 {{ testResult.useTime }} ms</span>
                <el-button text size="small" :icon="CopyDocument" @click="copy(resultText)">复制结果</el-button>
              </div>
              <pre class="result-pre" :class="{ 'is-error': !!testError }">{{ resultText }}</pre>
            </div>
          </el-card>

          <el-card class="block-card">
            <template #header>
              <span class="card-title">调用示例 / SDK</span>
            </template>
            <el-alert
              type="info"
              :closable="false"
              show-icon
              title="签名说明"
              description="SDK 会自动使用应用的 secretKey 对排序后的 accessKey、nonce、timestamp 参数做 HMAC-SHA256 签名，请妥善保管 secretKey。"
              style="margin-bottom: 14px"
            />
            <el-alert
              type="warning"
              :closable="false"
              show-icon
              title="示例代码中的凭证需自行替换"
              description="出于安全考虑，示例不会填入你当前的登录 token，请把 <YOUR_TOKEN> 替换成自己签发的凭证，不要直接提交真实 token 到代码仓库。"
              style="margin-bottom: 14px"
            />
            <el-tabs v-model="sdkLang">
              <el-tab-pane label="cURL" name="curl" />
              <el-tab-pane label="Java" name="java" />
              <el-tab-pane label="Python" name="python" />
              <el-tab-pane label="JavaScript" name="js" />
            </el-tabs>
            <div class="code-block">
              <el-button text size="small" class="copy-btn" :icon="CopyDocument" @click="copy(sdkCode)">复制</el-button>
              <pre class="code-pre"><code>{{ sdkCode }}</code></pre>
            </div>
          </el-card>
        </el-col>
      </el-row>
    </template>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, CopyDocument, VideoPlay } from '@element-plus/icons-vue'
import { interfaceApi } from '@/api/interface'
import { invokeApi } from '@/api/invoke'
import { appApi } from '@/api/app'
import { copyText } from '@/utils/clipboard'
import { formatDate } from '@/utils/format'
import ParamTable from './ParamTable.vue'

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const detail = ref<any>(null)
const requestParams = ref<any[]>([])
const responseParams = ref<any[]>([])
const accessKey = ref<string>('')

const paramTab = ref('request')
const sdkLang = ref('curl')

// 在线测试
const testBody = ref('')
const testing = ref(false)
const testResult = ref<any>(null)
const testError = ref('')

/**
 * 网关地址。
 *
 * 原来硬编码 http://localhost:8090，部署后展示给用户的仍是本地地址。
 * 默认跟随站点 origin（生产通常反代到同一域名），本地联调可用
 * .env 里的 VITE_GATEWAY_BASE=http://localhost:8090 覆盖。
 */
const gatewayBase = ((import.meta.env.VITE_GATEWAY_BASE as string | undefined) || window.location.origin).replace(/\/$/, '')

// 进入来源：市场进入时返回市场，否则回「我的接口」
const cameFromMarket = computed(() => route.query.from === 'market')

const fullUrl = computed(() => {
  if (!detail.value) return ''
  // 统一走网关调用：外部接口的源站地址不对调用方暴露（防绕过计费直调源站），在线测试同样走服务端代理。
  return gatewayBase + '/api' + detail.value.url
})

const methodTagType = computed(() => {
  const m = (detail.value?.method || '').toUpperCase()
  if (m === 'GET') return 'success'
  if (m === 'POST') return 'warning'
  return 'primary'
})

const interfaceStatusLabel = computed(() => {
  if (detail.value?.status === 1) return '已上架'
  if (detail.value?.status === 2) return '待审核'
  if (detail.value?.status === 3) return '草稿'
  return '已下架'
})

const interfaceStatusType = computed(() => detail.value?.status === 1 ? 'success' : detail.value?.status === 2 ? 'warning' : 'danger')

const tagList = computed(() => {
  const t = detail.value?.tags
  if (!t) return []
  return String(t).split(',').map((x: string) => x.trim()).filter(Boolean)
})

const hasApp = computed(() => !!accessKey.value)

const testPlaceholder = computed(() => {
  const sample = buildSampleBody()
  return '示例：\n' + JSON.stringify(sample, null, 2)
})

const resultText = computed(() => {
  if (testError.value) return testError.value
  if (!testResult.value) return ''
  if (testResult.value.error) return String(testResult.value.error)
  try {
    return JSON.stringify(JSON.parse(testResult.value.response), null, 2)
  } catch {
    return testResult.value.response ?? ''
  }
})

const resultStatusType = computed(() => {
  const code = testResult.value?.httpStatus
  if (!code || code === 0) return 'danger'
  if (code >= 200 && code < 300) return 'success'
  if (code >= 400 && code < 500) return 'warning'
  return 'danger'
})

// 数据加载
const loadDetail = async () => {
  const id = Number(route.params.id)
  if (!id) return
  loading.value = true
  try {
    const [detailRes, paramRes, appRes] = await Promise.all([
      interfaceApi.getById(id),
      interfaceApi.getParams(id),
      appApi.listApps().catch(() => null),
    ])
    detail.value = detailRes.data
    requestParams.value = paramRes.data.requestParams || []
    responseParams.value = paramRes.data.responseParams || []
    const apps = appRes?.data || []
    // 服务端已不再回显 secretKey，这里只取 accessKey 做 SDK 示例的占位展示
    const firstApp = apps[0]
    if (firstApp?.accessKey) accessKey.value = firstApp.accessKey
    // 预填请求体示例
    testBody.value = JSON.stringify(buildSampleBody(), null, 2)
  } catch (e: any) {
    ElMessage.error('加载接口详情失败：' + (e?.message || '未知错误'))
  } finally {
    loading.value = false
  }
}

// 在线测试
const runTest = async () => {
  if (!detail.value) return
  testing.value = true
  testError.value = ''
  testResult.value = null
  try {
    let body: string | undefined
    if (testBody.value && testBody.value.trim()) {
      try {
        JSON.parse(testBody.value)
      } catch {
        ElMessage.error('请求参数不是合法 JSON')
        testing.value = false
        return
      }
      body = testBody.value
    }
    const res = await invokeApi.test(detail.value.id, body)
    const data = res.data
    if (data.error) {
      testError.value = String(data.error)
    } else {
      testResult.value = data
    }
  } catch (e: any) {
    testError.value = e?.message || '调用失败'
  } finally {
    testing.value = false
  }
}

// 示例 body 构造
const sampleByType = (type?: string): any => {
  switch ((type || '').toLowerCase()) {
    case 'integer':
    case 'number':
      return 0
    case 'boolean':
      return false
    case 'array':
      return []
    case 'object':
      return {}
    default:
      return ''
  }
}

const buildSampleBody = (): any => {
  const params = requestParams.value || []
  if (params.length > 0) {
    const obj: any = {}
    for (const p of params) {
      if (p.example !== undefined && p.example !== null && p.example !== '') obj[p.paramName] = p.example
      else if (p.defaultVal !== undefined && p.defaultVal !== null && p.defaultVal !== '') obj[p.paramName] = p.defaultVal
      else obj[p.paramName] = sampleByType(p.dataType)
    }
    return obj
  }
  if (detail.value?.requestParams) {
    try {
      return JSON.parse(detail.value.requestParams)
    } catch {
      /* 兼容字段非 JSON，忽略 */
    }
  }
  return {}
}

// 调用示例代码
const sdkCode = computed(() => {
  if (!detail.value) return ''
  const ak = accessKey.value || '<YOUR_ACCESS_KEY>'
  // 不填真实 token：示例代码会被复制到工单 / IM / 文档里，
  // 带上真实 JWT 等于把登录凭证交出去。accessKey 本身可公开，token 不行。
  const token = '<YOUR_TOKEN>'
  const url = fullUrl.value
  const method = (detail.value.method || 'POST').toUpperCase()
  const bodyStr = JSON.stringify(buildSampleBody())
  const signNote = '<由 SDK 按 accessKey=...&nonce=...&timestamp=... 规则生成 HMAC-SHA256>'

  if (sdkLang.value === 'curl') {
    return `curl -X ${method} "${url}" \\\n` +
      `  -H "accessKey: ${ak}" \\\n` +
      `  -H "sign: ${signNote}" \\\n` +
      `  -H "timestamp: <13位毫秒时间戳>" \\\n` +
      `  -H "nonce: <8位随机串>" \\\n` +
      `  -H "Authorization: Bearer ${token}" \\\n` +
      `  -H "Content-Type: application/json" \\\n` +
      `  -d '${bodyStr}'`
  }

  if (sdkLang.value === 'java') {
    return `import java.net.URI;\n` +
      `import java.net.http.HttpClient;\n` +
      `import java.net.http.HttpRequest;\n` +
      `import java.net.http.HttpResponse;\n\n` +
      `public class ApiClient {\n` +
      `    public static void main(String[] args) throws Exception {\n` +
      `        String url = "${url}";\n` +
      `        String body = "${bodyStr.replace(/"/g, '\\"')}";\n\n` +
      `        HttpRequest request = HttpRequest.newBuilder()\n` +
      `                .uri(URI.create(url))\n` +
      `                .header("accessKey", "${ak}")\n` +
      `                .header("sign", "${signNote}")\n` +
      `                .header("timestamp", "<13位毫秒时间戳>")\n` +
      `                .header("nonce", "<8位随机串>")\n` +
      `                .header("Authorization", "Bearer ${token}")\n` +
      `                .header("Content-Type", "application/json")\n` +
      `                .method("${method}", HttpRequest.BodyPublishers.ofString(body))\n` +
      `                .build();\n\n` +
      `        HttpResponse<String> resp = HttpClient.newHttpClient()\n` +
      `                .send(request, HttpResponse.BodyHandlers.ofString());\n` +
      `        System.out.println(resp.statusCode());\n` +
      `        System.out.println(resp.body());\n` +
      `    }\n` +
      `}`
  }

  if (sdkLang.value === 'python') {
    return `import requests\n\n` +
      `url = "${url}"\n` +
      `headers = {\n` +
      `    "accessKey": "${ak}",\n` +
      `    "sign": "${signNote}",\n` +
      `    "timestamp": "<13位毫秒时间戳>",\n` +
      `    "nonce": "<8位随机串>",\n` +
      `    "Authorization": "Bearer ${token}",\n` +
      `    "Content-Type": "application/json",\n` +
      `}\n` +
      `body = ${bodyStr}\n\n` +
      `resp = requests.${method.toLowerCase()}(url, headers=headers, json=body)\n` +
      `print(resp.status_code)\n` +
      `print(resp.text)`
  }

  // JavaScript
  return `const url = "${url}";\n` +
    `const options = {\n` +
    `  method: "${method}",\n` +
    `  headers: {\n` +
    `    "accessKey": "${ak}",\n` +
    `    "sign": "${signNote}",\n` +
    `    "timestamp": "<13位毫秒时间戳>",\n` +
    `    "nonce": "<8位随机串>",\n` +
    `    "Authorization": "Bearer ${token}",\n` +
    `    "Content-Type": "application/json",\n` +
    `  },\n` +
    `  body: JSON.stringify(${bodyStr}),\n` +
    `};\n\n` +
    `fetch(url, options)\n` +
    `  .then((r) => r.text())\n` +
    `  .then((text) => console.log(text));`
})

// 工具
const copy = async (text: string) => {
  if (!text) return
  const ok = await copyText(text)
  if (ok) ElMessage.success('复制成功')
  else ElMessage.error('复制失败，请手动选择内容复制')
}

const goBack = () => {
  if (cameFromMarket.value) {
    router.push({ name: 'ApiMarket' })
    return
  }
  // 有上一条历史就回退，直接收藏/刷新进来时兜底到列表页
  if (window.history.length > 1) router.back()
  else router.push({ name: 'MyInterfaces' })
}

onMounted(() => {
  loadDetail()
})
</script>

<style scoped>
.detail-container {
  max-width: 1200px;
  margin: 0 auto;
}
.status-notice { margin: 14px 0; }
.detail-bar {
  display: flex;
  align-items: center;
  margin-bottom: 16px;
  color: var(--el-text-color-regular);
}
.hero-card {
  border: 1px solid var(--line);
  background: var(--paper);
  margin-bottom: 20px;
}
.hero-top {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.hero-title {
  font-size: 24px;
  margin: 0;
  font-weight: 700;
  letter-spacing: -0.01em;
  text-wrap: balance;
}
.hero-desc {
  margin: 12px 0 16px;
  color: var(--muted);
  line-height: 1.7;
  font-size: 14px;
}
.hero-strip {
  padding: 12px 14px;
  cursor: pointer;
}
.hero-strip .request-strip__row {
  gap: 8px;
}
.hero-strip .request-strip__url {
  flex: 1;
  font-size: 13px;
}
.strip-copy {
  color: #7dd3d8;
  flex: none;
}
.detail-body {
  align-items: flex-start;
}
.block-card {
  margin-bottom: 20px;
}
.card-title {
  font-weight: 600;
  font-size: 15px;
}
.card-sub {
  margin-left: 10px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.tag-item {
  margin-right: 6px;
}
.test-result {
  margin-top: 18px;
  border-top: 1px solid var(--el-border-color-lighter);
  padding-top: 14px;
}
.result-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 10px;
}
.result-time {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.result-pre {
  background: #1e1e2e;
  color: #e4e4e7;
  padding: 14px 16px;
  border-radius: 8px;
  font-family: var(--font-mono);
  font-size: 13px;
  line-height: 1.6;
  max-height: 360px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
  margin: 0;
}
.result-pre.is-error {
  background: #2b1416;
  color: #ffb4b4;
}
.code-block {
  position: relative;
}
.copy-btn {
  position: absolute;
  top: 8px;
  right: 8px;
  z-index: 2;
  background: rgba(255, 255, 255, 0.08);
  color: #e4e4e7;
}
.code-pre {
  background: #1e1e2e;
  color: #e4e4e7;
  padding: 16px;
  border-radius: 8px;
  font-family: var(--font-mono);
  font-size: 13px;
  line-height: 1.6;
  max-height: 420px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
  margin: 0;
}
</style>
