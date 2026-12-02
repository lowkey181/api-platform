<template>
  <div class="agent-tools">
    <div class="tools-head">
      <div>
        <h1 class="page-title">Agent 工具管理</h1>
        <p class="page-description">
          决定哪些接口对 Agent 可见。没填 Tool 名称的接口即使打开开关，Agent 也永远看不到。
        </p>
      </div>
      <div class="tools-actions">
        <el-button :loading="autoNaming" @click="handleAutoName">一键补全缺失名称</el-button>
        <el-button type="primary" :loading="loading" @click="loadTools">刷新</el-button>
      </div>
    </div>

    <el-row :gutter="16" class="tools-stats">
      <el-col v-for="stat in stats" :key="stat.label" :xs="24" :sm="8">
        <el-card shadow="never" class="stat" v-loading="loading">
          <p class="stat-label">{{ stat.label }}</p>
          <p class="stat-value mono">{{ stat.value }}</p>
          <p class="stat-hint">{{ stat.hint }}</p>
        </el-card>
      </el-col>
    </el-row>

    <el-alert
      v-if="missingNameCount > 0"
      class="tools-alert"
      type="warning"
      show-icon
      :closable="false"
      :title="`有 ${missingNameCount} 个接口还没填 Tool 名称`"
      description="Tool 名称是 Agent 识别工具的唯一标识（全局唯一，字母开头、仅含字母数字下划线）。留空的接口会被 api-agent 丢弃。"
    />

    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>工具列表</span>
          <el-input
            v-model="keyword"
            placeholder="搜索接口名 / Tool 名称"
            clearable
            style="width: 260px"
            size="small"
          />
        </div>
      </template>

      <el-table v-loading="loading" :data="filteredTools" border style="width: 100%">
        <el-table-column prop="interfaceId" label="接口ID" width="80" />
        <el-table-column label="接口" min-width="180" show-overflow-tooltip>
          <template #default="scope">
            <div class="interface-cell">
              <span class="interface-name">{{ scope.row.interfaceName || '(未命名)' }}</span>
              <span class="interface-url mono">{{ scope.row.method }} {{ scope.row.externalUrl || scope.row.url }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="Tool 名称" min-width="230">
          <template #default="scope">
            <div class="tool-name-cell">
              <el-input
                v-model="scope.row.editName"
                size="small"
                class="mono"
                :placeholder="scope.row.suggestedName || '未填写'"
                @keyup.enter="saveName(scope.row)"
              />
              <el-button
                v-if="scope.row.editName !== (scope.row.name || '')"
                size="small"
                type="primary"
                :loading="scope.row.saving"
                @click="saveName(scope.row)"
              >
                保存
              </el-button>
              <el-button
                v-if="!scope.row.name && scope.row.suggestedName && scope.row.editName !== scope.row.suggestedName"
                size="small"
                @click="useSuggested(scope.row)"
              >
                用建议名
              </el-button>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="对 Agent 开放" width="130" align="center">
          <template #default="scope">
            <el-switch
              v-model="scope.row.enabled"
              :loading="scope.row.toggling"
              @change="toggleEnabled(scope.row)"
            />
          </template>
        </el-table-column>
        <el-table-column label="描述" min-width="200" show-overflow-tooltip>
          <template #default="scope">{{ scope.row.description || scope.row.interfaceDescription || '-' }}</template>
        </el-table-column>
        <el-table-column label="风险等级" width="100" align="center">
          <template #default="scope">
            <el-tag :type="riskTagType(scope.row.riskLevel)" size="small">{{ riskText(scope.row.riskLevel) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="scope">
            <el-button link type="primary" @click="showCallLogs(scope.row)">调用记录</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && filteredTools.length === 0" :description="emptyText" :image-size="90" />
    </el-card>

    <el-dialog v-model="logsVisible" :title="`${selectedTool?.interfaceName || '接口'} · Agent 调用记录`" width="680px">
      <div v-loading="logsLoading" class="usage-content">
        <p class="usage-period">统计区间：{{ usage?.startDate || '最近 7 天' }} 至 {{ usage?.endDate || '今天' }}</p>
        <el-descriptions v-if="usage" :column="2" border size="small">
          <el-descriptions-item label="总调用">{{ usage.totalCalls }}</el-descriptions-item>
          <el-descriptions-item label="成功">{{ usage.successCalls }}</el-descriptions-item>
          <el-descriptions-item label="失败">{{ usage.failedCalls }}</el-descriptions-item>
          <el-descriptions-item label="失败率">{{ usage.failureRate }}%</el-descriptions-item>
          <el-descriptions-item label="平均耗时" :span="2">{{ usage.averageUseTimeMs }} ms</el-descriptions-item>
        </el-descriptions>
        <el-alert v-if="usage?.limited" title="统计结果达到 5,000 条上限，汇总可能不完整。" type="warning" :closable="false" style="margin-top: 12px" />
        <section v-if="usage" class="sample-errors">
          <h3>近期错误摘要</h3>
          <el-empty v-if="!usage.sampleErrors?.length" description="统计区间内没有失败摘要" :image-size="64" />
          <ul v-else>
            <li v-for="(message, index) in usage.sampleErrors" :key="index">{{ message }}</li>
          </ul>
        </section>
        <el-alert v-if="logsError" :title="logsError" type="error" show-icon :closable="false" />
      </div>
      <template #footer>
        <el-button @click="logsVisible = false">关闭</el-button>
        <el-button type="primary" :loading="logsLoading" @click="reloadCallLogs">重新加载</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { agentApi } from '@/api/agent'

interface ToolRow {
  interfaceId: number
  interfaceName: string
  interfaceDescription?: string
  name?: string | null
  agentEnabled: boolean
  description?: string
  url?: string
  method?: string
  externalUrl?: string
  riskLevel: number
  suggestedName?: string
  // 前端编辑态
  editName: string
  enabled: boolean
  saving?: boolean
  toggling?: boolean
}

interface ToolUsage {
  startDate: string
  endDate: string
  totalCalls: number
  failedCalls: number
  successCalls: number
  failureRate: number
  averageUseTimeMs: number
  sampleErrors: string[]
  limited: boolean
}

const loading = ref(false)
const autoNaming = ref(false)
const keyword = ref('')
const tools = ref<ToolRow[]>([])
const logsVisible = ref(false)
const logsLoading = ref(false)
const logsError = ref('')
const usage = ref<ToolUsage | null>(null)
const selectedTool = ref<ToolRow | null>(null)
const dateValue = (date: Date) => {
  const local = new Date(date.getTime() - date.getTimezoneOffset() * 60000)
  return local.toISOString().slice(0, 10)
}

const reloadCallLogs = async () => {
  if (!selectedTool.value) return
  logsLoading.value = true
  logsError.value = ''
  const end = new Date()
  const start = new Date(end)
  start.setDate(start.getDate() - 6)
  try {
    const response: any = await agentApi.toolCallLogs(selectedTool.value.interfaceId, dateValue(start), dateValue(end))
    usage.value = response.data as ToolUsage
  } catch (error: any) {
    logsError.value = extractError(error)
  } finally {
    logsLoading.value = false
  }
}

const showCallLogs = async (row: ToolRow) => {
  selectedTool.value = row
  usage.value = null
  logsVisible.value = true
  await reloadCallLogs()
}

const loadTools = async () => {
  loading.value = true
  try {
    const res: any = await agentApi.listTools()
    const list: any[] = Array.isArray(res?.data) ? res.data : []
    // 后端直接返回 List（未包 Result），字段是 tool_name / agent_enabled 的驼峰形式
    tools.value = list.map((item: any) => ({
      ...item,
      editName: item.name || '',
      enabled: item.agentEnabled === true,
      saving: false,
      toggling: false,
    }))
  } finally {
    loading.value = false
  }
}

const filteredTools = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return tools.value
  return tools.value.filter(item =>
    (item.interfaceName || '').toLowerCase().includes(kw) ||
    (item.name || '').toLowerCase().includes(kw) ||
    (item.editName || '').toLowerCase().includes(kw)
  )
})

const emptyText = computed(() =>
  keyword.value.trim() ? '没有匹配的工具' : '暂无接口，先到「接口管理」上架接口'
)

const missingNameCount = computed(() => tools.value.filter(item => !item.name).length)
const enabledCount = computed(() => tools.value.filter(item => item.enabled).length)

const stats = computed(() => [
  { label: '接口总数', value: tools.value.length, hint: '状态为已上架的接口' },
  { label: 'Agent 可见工具', value: enabledCount.value, hint: '开关已打开且名称合法' },
  { label: '缺 Tool 名称', value: missingNameCount.value, hint: '必须补全才能开放给 Agent' },
])

/** 校验失败时后端返回 400 + { code, message }，axios 会 reject */
const extractError = (error: any) =>
  error?.response?.data?.message || error?.message || '操作失败'

const saveName = async (row: ToolRow) => {
  const target = row.editName.trim()
  row.saving = true
  try {
    await agentApi.updateTool(row.interfaceId, { toolName: target || null })
    row.name = target || null
    row.editName = target
    ElMessage.success(target ? 'Tool 名称已保存' : '已清空 Tool 名称')
    await loadTools()
  } catch (error: any) {
    row.editName = row.name || ''
    ElMessage.error(extractError(error))
  } finally {
    row.saving = false
  }
}

const useSuggested = (row: ToolRow) => {
  row.editName = row.suggestedName || ''
}

const toggleEnabled = async (row: ToolRow) => {
  row.toggling = true
  const next = row.enabled
  try {
    await agentApi.updateTool(row.interfaceId, { agentEnabled: next ? 1 : 0 })
    ElMessage.success(next ? `已开放「${row.name || row.interfaceName}」给 Agent` : '已关闭该工具')
    await loadTools()
  } catch (error: any) {
    // 服务端拒绝时回滚开关，避免界面显示与实际状态不一致
    row.enabled = !next
    ElMessage.error(extractError(error))
  } finally {
    row.toggling = false
  }
}

const handleAutoName = async () => {
  autoNaming.value = true
  try {
    const res: any = await agentApi.autoNameTools()
    const count = res?.data?.count ?? 0
    ElMessage.success(count > 0 ? `已为 ${count} 个接口生成 Tool 名称` : '没有缺失名称的接口')
    await loadTools()
  } catch (error: any) {
    ElMessage.error(extractError(error))
  } finally {
    autoNaming.value = false
  }
}

const riskText = (level?: number) => {
  if (level === 2) return '高危'
  if (level === 1) return '中危'
  return '低危'
}
const riskTagType = (level?: number) => {
  if (level === 2) return 'danger'
  if (level === 1) return 'warning'
  return 'info'
}

onMounted(() => {
  loadTools()
})
</script>

<style scoped>
.agent-tools {
  max-width: 1280px;
  margin: 0 auto;
}
.tools-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}
.tools-actions {
  display: flex;
  gap: 10px;
  flex: none;
}
.tools-stats {
  margin-bottom: 16px;
}
.stat {
  min-height: 104px;
  margin-bottom: 16px;
}
.stat-label {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--muted);
}
.stat-value {
  margin: 0;
  font-size: 26px;
  font-weight: 600;
  line-height: 1.1;
}
.stat-hint {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--faint);
}
.tools-alert {
  margin-bottom: 16px;
}
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.interface-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.interface-name {
  font-weight: 500;
}
.interface-url {
  font-size: 12px;
  color: var(--faint);
}
.tool-name-cell {
  display: flex;
  gap: 6px;
  align-items: center;
}
.mono {
  font-family: var(--font-mono, ui-monospace, monospace);
}
.usage-period { margin: 0 0 12px; color: var(--muted); font-size: 12px; }
.sample-errors { margin-top: 18px; }
.sample-errors h3 { margin: 0 0 8px; font-size: 14px; }
.sample-errors ul { margin: 0; padding-left: 20px; color: var(--rust); }
.sample-errors li { padding: 4px 0; overflow-wrap: anywhere; }
@media (max-width: 680px) {
  .tools-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
