<template>
  <div class="gateway-config-container">
    <el-card>
      <template #header>
        <div class="card-header">
          <span>网关配置管理</span>
          <div class="header-actions">
            <el-button type="primary" @click="loadAllConfigs">刷新配置</el-button>
            <el-alert
              v-if="configChanged"
              type="warning"
              title="配置已发布到 Nacos：限流/出网白名单/鉴权/缓存/签名秒级生效，熔断需重启网关"
              show-icon
              :closable="false"
              class="config-changed-alert"
            />
          </div>
        </div>
      </template>

      <el-tabs v-model="activeTab" type="card">
        <!-- 限流配置 -->
        <el-tab-pane label="限流配置" name="rateLimit">
          <el-form :model="rateLimitForm" label-width="180px" label-position="left">
            <el-form-item label="默认限流次数" prop="defaultLimitCount">
              <el-input-number v-model="rateLimitForm.defaultLimitCount" :min="1" :max="100000" style="width: 200px" />
            </el-form-item>
            <el-form-item label="默认限流周期(秒)" prop="defaultLimitPeriod">
              <el-input-number v-model="rateLimitForm.defaultLimitPeriod" :min="1" :max="86400" style="width: 200px" />
            </el-form-item>
            <el-form-item label="限流维度" prop="limitDimension">
              <el-select v-model="rateLimitForm.limitDimension" placeholder="请选择" style="width: 200px">
                <el-option label="按 AccessKey" value="accessKey" />
                <el-option label="按 IP" value="ip" />
                <el-option label="按路由" value="route" />
              </el-select>
            </el-form-item>
            <el-form-item label="限流范围" prop="limitScope">
              <el-select v-model="rateLimitForm.limitScope" placeholder="请选择" style="width: 200px">
                <el-option label="接口级" value="interface" />
                <el-option label="全局" value="global" />
              </el-select>
            </el-form-item>
            <el-form-item label="熔断开启" prop="failOpen">
              <el-switch v-model="rateLimitForm.failOpen" active-value="true" inactive-value="false" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="saveRateLimit" :loading="savingRateLimit">保存配置</el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <!-- 出网配置 -->
        <el-tab-pane label="出网配置" name="egress">
          <el-form :model="egressForm" label-width="180px" label-position="left">
            <el-form-item label="允许协议" prop="allowedSchemes">
              <el-input v-model="egressForm.allowedSchemes" placeholder="如: https 或 https,http" style="width: 300px" />
              <span class="form-hint">逗号分隔，建议仅 https</span>
            </el-form-item>
            <el-form-item label="允许端口" prop="allowedPorts">
              <el-input v-model="egressForm.allowedPorts" placeholder="如: 443 或 443,80" style="width: 300px" />
              <span class="form-hint">逗号分隔，需与协议配合</span>
            </el-form-item>
            <el-form-item label="域名白名单" prop="domainAllowlist">
              <el-input v-model="egressForm.domainAllowlist" placeholder="留空表示不限制域名，如: api.example.com,service.com" style="width: 500px" type="textarea" :rows="2" />
              <span class="form-hint">逗号分隔，支持子域名。非空时仅放行白名单内域名</span>
            </el-form-item>
            <el-form-item label="连接超时(ms)" prop="connectTimeoutMs">
              <el-input-number v-model="egressForm.connectTimeoutMs" :min="100" :max="60000" style="width: 200px" />
              <span class="form-hint">改这个需重启网关（出网 WebClient 启动时构建）</span>
            </el-form-item>
            <el-form-item label="响应体上限(字节)" prop="maxResponseBytes">
              <el-input-number v-model="egressForm.maxResponseBytes" :min="1024" :max="104857600" :step="1048576" style="width: 200px" />
              <span class="form-hint">改这个需重启网关</span>
            </el-form-item>
            <el-form-item label="响应超时(ms)" prop="responseTimeoutMs">
              <el-input-number v-model="egressForm.responseTimeoutMs" :min="100" :max="120000" style="width: 200px" />
              <span class="form-hint">改这个需重启网关</span>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="saveEgress" :loading="savingEgress">保存配置</el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <!-- 鉴权配置 -->
        <el-tab-pane label="鉴权配置" name="auth">
          <el-form :model="authForm" label-width="180px" label-position="left">
            <el-form-item label="鉴权服务地址" prop="baseUrl">
              <el-input v-model="authForm.baseUrl" placeholder="如: http://localhost:9002" style="width: 400px" />
            </el-form-item>
            <el-form-item label="鉴权超时(ms)" prop="timeoutMs">
              <el-input-number v-model="authForm.timeoutMs" :min="100" :max="60000" style="width: 200px" />
            </el-form-item>
            <el-form-item label="内部通信 Token" prop="internalToken">
              <el-input v-model="authForm.internalToken" placeholder="网关与鉴权服务内部通信凭证" style="width: 400px" show-password />
              <span class="form-hint">修改后需同步更新鉴权服务配置</span>
            </el-form-item>
            <el-form-item label="信任代理头" prop="trustProxyHeaders">
              <el-switch v-model="authForm.trustProxyHeaders" active-value="true" inactive-value="false" />
              <span class="form-hint">开启后使用 X-Forwarded-For 等头获取真实 IP</span>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="saveAuth" :loading="savingAuth">保存配置</el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <!-- 缓存配置 -->
        <el-tab-pane label="缓存配置" name="cache">
          <el-form :model="cacheForm" label-width="180px" label-position="left">
            <el-form-item label="应用授权缓存TTL(秒)" prop="appAuthTtlSeconds">
              <el-input-number v-model="cacheForm.appAuthTtlSeconds" :min="60" :max="86400" style="width: 200px" />
            </el-form-item>
            <el-form-item label="接口信息缓存TTL(秒)" prop="interfaceTtlSeconds">
              <el-input-number v-model="cacheForm.interfaceTtlSeconds" :min="60" :max="86400" style="width: 200px" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="saveCache" :loading="savingCache">保存配置</el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <!-- 签名配置 -->
        <el-tab-pane label="签名配置" name="sign">
          <el-form :model="signForm" label-width="180px" label-position="left">
            <el-form-item label="签名有效期(分钟)" prop="signExpire">
              <el-input-number v-model="signForm.signExpire" :min="1" :max="60" style="width: 200px" />
              <span class="form-hint">请求签名时间戳允许偏移范围，防重放攻击</span>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="saveSign" :loading="savingSign">保存配置</el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <!-- 熔断配置 -->
        <el-tab-pane label="熔断配置" name="circuitBreaker">
          <el-form :model="cbForm" label-width="280px" label-position="left">
            <el-form-item label="滑动窗口类型" prop="slidingWindowType">
              <el-select v-model="cbForm.slidingWindowType" placeholder="请选择" style="width: 300px">
                <el-option label="COUNT_BASED" value="COUNT_BASED" />
                <el-option label="TIME_BASED" value="TIME_BASED" />
              </el-select>
            </el-form-item>
            <el-form-item label="滑动窗口大小" prop="slidingWindowSize">
              <el-input-number v-model="cbForm.slidingWindowSize" :min="10" :max="1000" style="width: 200px" />
            </el-form-item>
            <el-form-item label="最小调用次数" prop="minimumNumberOfCalls">
              <el-input-number v-model="cbForm.minimumNumberOfCalls" :min="1" :max="1000" style="width: 200px" />
            </el-form-item>
            <el-form-item label="失败率阈值(%)" prop="failureRateThreshold">
              <el-input-number v-model="cbForm.failureRateThreshold" :min="1" :max="100" style="width: 200px" />
            </el-form-item>
            <el-form-item label="开启状态等待时长" prop="waitDurationInOpenState">
              <el-input v-model="cbForm.waitDurationInOpenState" placeholder="如: 10s, 30s, 1m" style="width: 200px" />
              <span class="form-hint">格式: 数字+单位(s/m/h)，如 10s</span>
            </el-form-item>
            <el-form-item label="半开状态允许调用数" prop="permittedNumberOfCallsInHalfOpenState">
              <el-input-number v-model="cbForm.permittedNumberOfCallsInHalfOpenState" :min="1" :max="100" style="width: 200px" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="saveCircuitBreaker" :loading="savingCb">保存配置</el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <!-- 黑名单管理 -->
        <el-tab-pane label="黑名单管理" name="blacklist">
          <el-form :inline="true" :model="blacklistFilter" size="small" class="filter-form">
            <el-form-item label="类型">
              <el-select v-model="blacklistFilter.type" placeholder="全部" clearable style="width: 140px">
                <el-option label="IP" value="ip" />
                <el-option label="AccessKey" value="accessKey" />
              </el-select>
            </el-form-item>
            <el-form-item label="状态">
              <el-select v-model="blacklistFilter.status" placeholder="全部" clearable style="width: 140px">
                <el-option label="启用" :value="1" />
                <el-option label="禁用" :value="0" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="loadBlacklist">查询</el-button>
              <el-button @click="resetBlacklistFilter">重置</el-button>
            </el-form-item>
          </el-form>

          <el-button type="primary" @click="openBlacklistDialog" style="margin-bottom: 16px">新增黑名单</el-button>

          <el-table
            v-loading="blacklistLoading"
            :data="blacklistData"
            border
            style="width: 100%"
            row-key="id"
          >
            <el-table-column prop="id" label="ID" width="80" />
            <el-table-column label="类型" width="120">
              <template #default="scope">
                <el-tag :type="scope.row.ip ? 'info' : 'warning'" size="small">
                  {{ scope.row.ip ? 'IP' : 'AccessKey' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="ip" label="IP" min-width="180" show-overflow-tooltip />
            <el-table-column prop="accessKey" label="AccessKey" min-width="200" show-overflow-tooltip />
            <el-table-column prop="reason" label="原因" min-width="200" show-overflow-tooltip />
            <el-table-column prop="status" label="状态" width="100">
              <template #default="scope">
                <el-tag :type="scope.row.status === 1 ? 'success' : 'danger'" size="small">
                  {{ scope.row.status === 1 ? '启用' : '禁用' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="createTime" label="创建时间" width="180" />
            <el-table-column label="操作" width="160" fixed="right">
              <template #default="scope">
                <el-button link size="small" @click="editBlacklist(scope.row)">编辑</el-button>
                <el-button link size="small" type="danger" @click="deleteBlacklist(scope.row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>

          <el-pagination
            v-model:current-page="blacklistPageNum"
            v-model:page-size="blacklistPageSize"
            :total="blacklistTotal"
            layout="total, sizes, prev, pager, next, jumper"
            @size-change="loadBlacklist"
            @current-change="loadBlacklist"
            style="margin-top: 16px; justify-content: flex-end"
          />
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 黑名单新增/编辑对话框 -->
    <el-dialog v-model="blacklistDialogVisible" :title="blacklistDialogTitle" width="500px">
      <el-form :model="blacklistForm" :rules="blacklistRules" ref="blacklistFormRef" label-width="100px">
        <el-form-item label="类型" prop="type">
          <el-radio-group v-model="blacklistForm.type">
            <el-radio-button value="ip">IP</el-radio-button>
            <el-radio-button value="accessKey">AccessKey</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="IP地址" prop="ip" v-if="blacklistForm.type === 'ip'">
          <el-input v-model="blacklistForm.ip" placeholder="如: 192.168.1.100" />
        </el-form-item>
        <el-form-item label="AccessKey" prop="accessKey" v-if="blacklistForm.type === 'accessKey'">
          <el-input v-model="blacklistForm.accessKey" placeholder="如: ak_xxxxxxxx" />
        </el-form-item>
        <el-form-item label="原因" prop="reason">
          <el-input v-model="blacklistForm.reason" type="textarea" :rows="3" placeholder="请输入拉黑原因" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="blacklistForm.status">
            <el-radio :value="1">启用</el-radio>
            <el-radio :value="0">禁用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="blacklistDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveBlacklist" :loading="blacklistSaving">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, onMounted, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { gatewayConfigApi, type GatewayConfigAll } from '@/api/gatewayConfig'

// 当前激活的标签页
const activeTab = ref('rateLimit')
const configChanged = ref(false)

// 限流配置
const rateLimitForm = reactive({
  defaultLimitCount: 100,
  defaultLimitPeriod: 60,
  limitDimension: 'accessKey' as 'accessKey' | 'ip' | 'route',
  limitScope: 'interface' as 'interface' | 'global',
  failOpen: false,
})
const savingRateLimit = ref(false)

const saveRateLimit = async () => {
  savingRateLimit.value = true
  try {
    await gatewayConfigApi.updateRateLimit(rateLimitForm)
    ElMessage.success('限流配置已发布，网关秒级生效')
    configChanged.value = true
  } catch (error) {
    // 拦截器已提示
  } finally {
    savingRateLimit.value = false
  }
}

// 出网配置
const egressForm = reactive({
  allowedSchemes: 'https',
  allowedPorts: '443',
  domainAllowlist: '',
  connectTimeoutMs: 3000,
  maxResponseBytes: 1048576,
  responseTimeoutMs: 10000,
})
const savingEgress = ref(false)

const saveEgress = async () => {
  savingEgress.value = true
  try {
    await gatewayConfigApi.updateEgress(egressForm)
    ElMessage.success('出网配置已发布，白名单秒级生效；超时类参数需重启网关')
    configChanged.value = true
  } catch (error) {
  } finally {
    savingEgress.value = false
  }
}

// 鉴权配置
const authForm = reactive({
  baseUrl: 'http://localhost:9002',
  timeoutMs: 5000,
  internalToken: '',
  trustProxyHeaders: false,
})
const savingAuth = ref(false)

const saveAuth = async () => {
  savingAuth.value = true
  try {
    await gatewayConfigApi.updateAuth(authForm)
    ElMessage.success('鉴权配置已发布，网关秒级生效')
    configChanged.value = true
  } catch (error) {
  } finally {
    savingAuth.value = false
  }
}

// 缓存配置
const cacheForm = reactive({
  appAuthTtlSeconds: 300,
  interfaceTtlSeconds: 300,
})
const savingCache = ref(false)

const saveCache = async () => {
  savingCache.value = true
  try {
    await gatewayConfigApi.updateCache(cacheForm)
    ElMessage.success('缓存配置已发布，网关秒级生效')
    configChanged.value = true
  } catch (error) {
  } finally {
    savingCache.value = false
  }
}

// 签名配置
const signForm = reactive({
  signExpire: 5,
})
const savingSign = ref(false)

const saveSign = async () => {
  savingSign.value = true
  try {
    await gatewayConfigApi.updateSign(signForm)
    ElMessage.success('签名配置已发布，网关秒级生效')
    configChanged.value = true
  } catch (error) {
  } finally {
    savingSign.value = false
  }
}

// 熔断配置
const cbForm = reactive({
  slidingWindowType: 'COUNT_BASED' as 'COUNT_BASED' | 'TIME_BASED',
  slidingWindowSize: 20,
  minimumNumberOfCalls: 10,
  failureRateThreshold: 50,
  waitDurationInOpenState: '10s',
  permittedNumberOfCallsInHalfOpenState: 3,
})
const savingCb = ref(false)

const saveCircuitBreaker = async () => {
  savingCb.value = true
  try {
    await gatewayConfigApi.updateCircuitBreaker(cbForm)
    ElMessage.success('熔断配置已发布，网关重启后生效（Resilience4j 实例不支持热更新）')
    configChanged.value = true
  } catch (error) {
  } finally {
    savingCb.value = false
  }
}

// 黑名单管理
const blacklistLoading = ref(false)
const blacklistData = ref<any[]>([])
const blacklistPageNum = ref(1)
const blacklistPageSize = ref(10)
const blacklistTotal = ref(0)

const blacklistFilter = reactive({
  type: undefined as 'ip' | 'accessKey' | undefined,
  status: undefined as number | undefined,
})

const blacklistDialogVisible = ref(false)
const blacklistDialogTitle = ref('新增黑名单')
const blacklistSaving = ref(false)
const blacklistFormRef = ref<FormInstance>()
const blacklistForm = reactive({
  id: undefined as number | undefined,
  type: 'ip' as 'ip' | 'accessKey',
  ip: '',
  accessKey: '',
  reason: '',
  status: 1,
})

const blacklistRules = reactive<FormRules>({
  ip: [{ required: true, message: '请输入IP地址', trigger: 'blur' }],
  accessKey: [{ required: true, message: '请输入AccessKey', trigger: 'blur' }],
  reason: [{ required: true, message: '请输入原因', trigger: 'blur' }],
})

const loadBlacklist = async () => {
  blacklistLoading.value = true
  try {
    // status 为 undefined 表示"全部"，不能默认兜成 1，否则查不到已解除(status=0)的记录
    const res = await gatewayConfigApi.getBlacklistPage(
      blacklistPageNum.value,
      blacklistPageSize.value,
      blacklistFilter.status,
    )
    blacklistData.value = res.data.records || []
    blacklistTotal.value = res.data.total || 0
  } catch (error) {
  } finally {
    blacklistLoading.value = false
  }
}

const resetBlacklistFilter = () => {
  blacklistFilter.type = undefined
  blacklistFilter.status = undefined
  blacklistPageNum.value = 1
  loadBlacklist()
}

const openBlacklistDialog = (row?: any) => {
  if (row) {
    blacklistDialogTitle.value = '编辑黑名单'
    blacklistForm.id = row.id
    blacklistForm.type = row.ip ? 'ip' : 'accessKey'
    blacklistForm.ip = row.ip || ''
    blacklistForm.accessKey = row.accessKey || ''
    blacklistForm.reason = row.reason || ''
    blacklistForm.status = row.status ?? 1
  } else {
    blacklistDialogTitle.value = '新增黑名单'
    blacklistForm.id = undefined
    blacklistForm.type = 'ip'
    blacklistForm.ip = ''
    blacklistForm.accessKey = ''
    blacklistForm.reason = ''
    blacklistForm.status = 1
  }
  blacklistDialogVisible.value = true
  nextTick(() => blacklistFormRef.value?.clearValidate())
}

const saveBlacklist = async () => {
  const valid = await blacklistFormRef.value?.validate()
  if (!valid) return

  blacklistSaving.value = true
  try {
    if (blacklistForm.id) {
      await gatewayConfigApi.updateBlacklist(blacklistForm)
      ElMessage.success('更新成功')
    } else {
      await gatewayConfigApi.addBlacklist(blacklistForm)
      ElMessage.success('添加成功')
    }
    blacklistDialogVisible.value = false
    loadBlacklist()
  } catch (error) {
  } finally {
    blacklistSaving.value = false
  }
}

const editBlacklist = (row: any) => openBlacklistDialog(row)

const deleteBlacklist = async (row: any) => {
  try {
    await ElMessageBox.confirm(`确定删除 ${row.ip ? 'IP' : 'AccessKey'}: ${row.ip || row.accessKey} ?`, '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning',
    })
    await gatewayConfigApi.deleteBlacklist(row.id)
    ElMessage.success('删除成功')
    loadBlacklist()
  } catch (error) {
  }
}

// 初始化加载所有配置
const loadAllConfigs = async () => {
  try {
    const res = await gatewayConfigApi.getAll()
    const cfg = res.data as GatewayConfigAll

    // 限流
    Object.assign(rateLimitForm, cfg.rateLimit)
    // 出网
    Object.assign(egressForm, cfg.egress)
    // 鉴权
    Object.assign(authForm, { ...cfg.auth, internalToken: '' }) // Token 不回显
    // 缓存
    Object.assign(cacheForm, cfg.cache)
    // 签名
    Object.assign(signForm, cfg.sign)
    // 熔断
    Object.assign(cbForm, cfg.circuitBreaker)
  } catch (error) {
    ElMessage.error('加载配置失败')
  }
}

onMounted(() => {
  loadAllConfigs()
  loadBlacklist()
})
</script>

<style scoped>
.gateway-config-container {
  padding: 20px;
  max-width: 1200px;
  margin: 0 auto;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 16px;
}

.config-changed-alert {
  margin: 0 !important;
  padding: 8px 12px !important;
  font-size: 12px !important;
}

.filter-form {
  margin-bottom: 16px;
  width: 100%;
}

.form-hint {
  margin-left: 12px;
  color: var(--muted);
  font-size: 12px;
}

.el-form-item__content {
  display: flex;
  align-items: center;
  gap: 12px;
}
</style>