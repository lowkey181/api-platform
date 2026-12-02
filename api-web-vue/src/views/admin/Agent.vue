<template>
  <div class="agent-page">
    <div class="page-heading">
      <div class="heading-copy"><p class="eyebrow">AI OPERATIONS</p><h1>{{ isAdmin ? 'Agent 分析中心' : 'Agent 助手' }}</h1><p class="subtitle">{{ isAdmin ? '让 Agent 调用平台工具，分析接口调用和运行状态。' : '描述你的目标，Agent 会根据已授权接口协助完成任务。' }}</p></div>
      <el-button class="refresh-button" :loading="loadingHistory" @click="refresh">刷新数据</el-button>
    </div>
    <el-alert v-if="loadError" class="load-alert" type="error" :title="loadError" show-icon closable @close="loadError = ''">
      <template #default><el-button link type="danger" @click="refresh">重新加载</el-button></template>
    </el-alert>
    <div class="metric-grid">
      <el-card v-for="metric in [{ label: '任务总数', value: totalTasks }, { label: 'Tool 调用次数', value: store.metrics.toolCalls }, { label: '平均 Tool 耗时', value: `${store.metrics.averageToolDurationMs}ms` }, { label: '模型 Token 消耗', value: store.metrics.tokenUsage?.totalTokens || 0 }]" :key="metric.label" shadow="never" class="metric-card"><div class="metric-label">{{ metric.label }}</div><div class="metric-value">{{ metric.value }}</div></el-card>
    </div>
    <el-card shadow="never" class="conversation-bar">
      <div class="conversation-primary"><el-button type="primary" @click="newChat">新建会话</el-button><span class="conversation-tip">在同一会话中继续提问，Agent 会记住前面的上下文</span></div>
      <div class="conversation-controls"><el-input v-model="conversationSearch" class="conversation-search" clearable placeholder="搜索会话或消息" @keyup.enter="searchConversations" /><el-button @click="searchConversations">搜索</el-button><el-checkbox v-model="showArchived" @change="searchConversations">显示归档</el-checkbox><el-select v-model="store.conversationId" class="conversation-select" placeholder="选择会话" @change="selectChat"><el-option v-for="item in store.conversations" :key="item.id" :label="item.archived_at ? `已归档 · ${item.title}` : item.title" :value="item.id" /></el-select><el-button :disabled="!store.conversationId" @click="renameChat">重命名</el-button><el-button :disabled="!store.conversationId" @click="toggleArchive">{{ currentConversation?.archived_at ? '取消归档' : '归档' }}</el-button><el-button type="danger" plain :disabled="!store.conversationId" @click="deleteChat">删除</el-button></div>
    </el-card>
    <div class="workspace-grid">
      <main class="workspace-main">
    <el-card v-if="store.conversationMessages.length || store.streaming || store.streamingMessage" ref="resultCard" class="chat-card" shadow="never">
      <template #header><div class="card-heading"><span>会话内容</span><el-tag v-if="store.streaming" type="warning" effect="plain">Agent 正在处理</el-tag></div></template>
      <div ref="chatListRef" class="chat-list">
        <div v-for="(message, index) in store.conversationMessages" :key="`${message.role}-${index}`" class="chat-row" :class="[message.role === 'user' ? 'chat-row-user' : 'chat-row-assistant', { 'chat-row-focused': message.role === 'user' && message.content.trim() === focusedTaskGoal }]">
          <div class="chat-role">{{ message.role === 'user' ? '你' : 'Agent' }}</div>
          <div class="chat-bubble markdown-body" v-html="renderChatMessage(message.content)"></div>
        </div>
        <div v-if="store.streaming || store.streamingMessage" class="chat-row chat-row-assistant live-chat-row">
          <div class="chat-role">Agent</div>
          <div class="chat-bubble markdown-body live-chat-bubble" v-html="renderChatMessage(store.streamingMessage)"></div>
        </div>
      </div>
      <section v-if="store.pendingApproval" class="approval-panel" aria-labelledby="approval-title">
        <div class="approval-heading">
          <div>
            <p class="approval-eyebrow">执行前确认</p>
            <h2 id="approval-title">Agent 请求调用「{{ store.pendingApproval.pending_tool || '未知工具' }}」</h2>
            <p v-if="approvalDetails.interfaceName || approvalDetails.url" class="approval-endpoint">
              {{ approvalDetails.interfaceName || '平台接口' }} · {{ approvalDetails.method || '接口' }} {{ approvalDetails.url || '' }}
            </p>
            <p>接口尚未执行。请检查下方参数，再选择确认或拒绝。</p>
          </div>
          <el-tag type="warning" effect="plain">待你确认</el-tag>
        </div>
        <div class="approval-arguments">
          <span>调用参数</span>
          <pre>{{ pendingArgumentsText }}</pre>
          <small>密码、令牌等敏感字段会隐藏。</small>
        </div>
        <div class="approval-actions">
          <el-button :disabled="!!approvalAction" @click="rejectPending">拒绝并结束任务</el-button>
          <el-button type="primary" :loading="approvalAction === 'approve'" :disabled="!!approvalAction" @click="approvePending">确认执行</el-button>
        </div>
      </section>
    </el-card>
    <el-card v-else class="chat-card chat-empty" shadow="never"><el-empty description="还没有消息，先告诉 Agent 你想完成什么" /></el-card>
    <el-card shadow="never" class="composer-card">
      <div class="composer-form">
        <el-input
          v-model="store.goal"
          type="textarea"
          :autosize="{ minRows: 1, maxRows: 6 }"
          maxlength="4000"
          show-word-limit
          :disabled="!!store.pendingApproval"
          placeholder="继续输入你的问题，回车发送，Shift+回车换行"
          @keydown="handleInputKeydown"
        />
        <el-button type="primary" :loading="running" :disabled="!store.goal.trim() || !!store.pendingApproval" @click="run">发送</el-button>
      </div>
      <p v-if="store.pendingApproval" class="pending-hint">请先处理上方待确认操作，再继续对话</p>
    </el-card>
      </main>
      <aside class="workspace-sidebar">
    <el-card v-if="isAdmin" v-loading="loadingTools" shadow="never" class="tool-card">
      <template #header><div class="card-heading"><span>Tool 管理</span><el-tag size="small" effect="plain">{{ tools.length }} 个接口</el-tag></div></template>
      <div class="tool-toolbar">
        <el-input v-model="toolSearch" size="small" clearable placeholder="搜索 ID / 接口名称 / 路径 / Tool 名" />
        <div v-if="unnamedToolCount || duplicateToolNames.length" class="tool-toolbar-row">
          <el-tag v-if="unnamedToolCount" size="small" type="warning" effect="plain">{{ unnamedToolCount }} 个未命名</el-tag>
          <el-tag v-if="duplicateToolNames.length" size="small" type="danger" effect="plain">{{ duplicateToolNames.length }} 个重名</el-tag>
          <el-button v-if="unnamedToolCount" size="small" type="warning" plain :loading="autoNaming" @click="autoNameTools">一键命名</el-button>
        </div>
      </div>
      <div v-if="filteredTools.length" class="tool-list">
        <div v-for="tool in filteredTools" :key="tool.interfaceId" class="tool-item">
          <div class="tool-item-head">
            <span class="tool-item-id">#{{ tool.interfaceId }}</span>
            <span class="tool-item-name" :title="tool.interfaceName || ''">{{ tool.interfaceName || '（接口未命名）' }}</span>
            <el-tag v-if="tool.urlType === 2" size="small" type="warning" effect="plain">外部</el-tag>
          </div>
          <div class="tool-item-url" :title="`${tool.method || 'GET'} ${tool.url || ''}`">{{ tool.method || 'GET' }} {{ tool.url }}</div>
          <div class="tool-item-controls">
            <el-input
              v-model="tool.name"
              size="small"
              class="tool-name-input"
              :placeholder="tool.suggestedName ? `建议 ${tool.suggestedName}` : 'Tool 名称'"
              @change="saveTool(tool)"
            />
            <el-tooltip content="关闭后 Agent 无法发现该接口" placement="top">
              <span class="tool-switch-label">开放<el-switch v-model="tool.agentEnabled" size="small" @change="saveTool(tool)" /></span>
            </el-tooltip>
            <el-tooltip content="开启后 Agent 调用前需要人工确认" placement="top">
              <span class="tool-switch-label">确认<el-switch v-model="tool.needApproval" size="small" @change="saveTool(tool)" /></span>
            </el-tooltip>
          </div>
          <div v-if="toolIssue(tool)" class="tool-item-issue">{{ toolIssue(tool) }}</div>
        </div>
      </div>
      <el-empty v-else-if="!loadingTools" :description="toolSearch ? '没有匹配的接口' : '暂无已上架接口'" />
    </el-card>
    <el-card shadow="never" class="history-card">
      <template #header>历史任务</template>
      <el-empty v-if="!store.history.length" description="暂无 Agent 任务" />
      <el-table v-else :data="store.history" stripe>
        <el-table-column label="时间" min-width="142"><template #default="scope">{{ formatDate(scope.row.created_at) }}</template></el-table-column>
        <el-table-column prop="goal" label="目标" min-width="180" show-overflow-tooltip />
        <el-table-column prop="status" label="状态" width="92"><template #default="scope"><el-tag size="small">{{ statusLabel(scope.row.status) }}</el-tag></template></el-table-column>
        <el-table-column label="操作" width="100"><template #default="scope"><el-button link :loading="loadingTaskId === scope.row.id" @click="view(scope.row.id)">{{ scope.row.status === 'approval_required' ? '处理确认' : '查看' }}</el-button></template></el-table-column>
      </el-table>
    </el-card>
      </aside>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onActivated, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import { agentApi } from '@/api/agent'
import { useAgentStore } from '@/store/agent'
import { useUserStore } from '@/store/user'

const store = useAgentStore()
const userStore = useUserStore()
const isAdmin = computed(() => userStore.isAdmin)
const running = ref(false)

// Agent 输出会渲染成 HTML：链接默认加 rel=noopener（防反向标签页钓鱼），
// 图片禁用 referrer 并懒加载（避免外链资源把站点地址和会话信息带出去）。
DOMPurify.addHook('afterSanitizeAttributes', (node) => {
  if (node.tagName === 'A') {
    node.setAttribute('target', '_blank')
    node.setAttribute('rel', 'noopener noreferrer')
  }
  if (node.tagName === 'IMG') {
    node.setAttribute('referrerpolicy', 'no-referrer')
    node.setAttribute('loading', 'lazy')
  }
})

const loadingTaskId = ref('')
const resultCard = ref<HTMLElement | null>(null)
const loadingHistory = ref(false)
const loadingTools = ref(false)
const loadError = ref('')
const tools = ref<any[]>([])
const toolSearch = ref('')
const autoNaming = ref(false)
const TOOL_NAME_PATTERN = /^[A-Za-z][A-Za-z0-9_]{0,63}$/
const chatListRef = ref<HTMLElement | null>(null)
const conversationSearch = ref('')
const showArchived = ref(false)
const focusedTaskGoal = ref('')
const approvalAction = ref('')
const totalTasks = computed(() => Object.values(store.metrics.tasks || {}).reduce((sum: number, value: any) => sum + Number(value), 0))
const currentConversation = computed(() => store.conversations.find(item => item.id === store.conversationId))
const approvalDetails = computed(() => {
  const step = [...(store.pendingApproval?.steps || [])].reverse()
    .find(item => item.status === 'approval_required')
  return (step?.result && typeof step.result === 'object' ? step.result : {}) as Record<string, any>
})
const pendingArgumentsText = computed(() => {
  const mask = (value: any): any => {
    if (Array.isArray(value)) return value.map(mask)
    if (!value || typeof value !== 'object') return value
    return Object.fromEntries(Object.entries(value).map(([key, item]) =>
      [key, /password|passwd|secret|token|authorization|accesskey|privatekey/i.test(key) ? '[已隐藏]' : mask(item)],
    ))
  }
  return JSON.stringify(mask(store.pendingApproval?.pending_arguments || {}), null, 2)
})

// Tool 列表：接口名称/Tool 名都可能是空的，搜索需要覆盖 ID、名称、路径和 Tool 名
const filteredTools = computed(() => {
  const keyword = toolSearch.value.trim().toLowerCase()
  if (!keyword) return tools.value
  return tools.value.filter((tool: any) => [
    tool.interfaceId, tool.interfaceName, tool.url, tool.externalUrl, tool.name, tool.suggestedName,
  ].some((value: any) => String(value ?? '').toLowerCase().includes(keyword)))
})

const unnamedToolCount = computed(() =>
  tools.value.filter((tool: any) => tool.agentEnabled && !String(tool.name || '').trim()).length)

const duplicateToolNames = computed(() => {
  const counter = new Map<string, number>()
  tools.value.forEach((tool: any) => {
    const name = String(tool.name || '').trim().toLowerCase()
    if (name) counter.set(name, (counter.get(name) || 0) + 1)
  })
  return [...counter.entries()].filter(([, count]) => count > 1).map(([name]) => name)
})

// 空名 / 非法名 / 重名三种情况都值得当场提示，因为 Agent 侧只会看到其中一个
const toolIssue = (tool: any) => {
  const name = String(tool.name || '').trim()
  if (!name) {
    return tool.agentEnabled
      ? `未命名：即使「开放」已打开，Agent 也看不到这个接口（建议用 ${tool.suggestedName || '一个英文名'}）`
      : '未命名：填写名称并打开「开放」后 Agent 才能调用'
  }
  if (!TOOL_NAME_PATTERN.test(name)) return '名称不合法：只能字母开头，由字母、数字、下划线组成'
  if (duplicateToolNames.value.includes(name.toLowerCase())) return '名称重复：与其他接口冲突，Agent 只会认领其中一个'
  return ''
}

const formatDate = (value: string) => {
  if (!value) return '-'
  const date = new Date(/[zZ]|[+-]\d{2}:?\d{2}$/.test(value) ? value : `${value}Z`)
  if (Number.isNaN(date.getTime())) return value.replace('T', ' ').split('.')[0]
  return date.toLocaleString('zh-CN', { hour12: false })
}

const statusLabel = (value: string) => ({
  running: '执行中', approving: '确认中', completed: '已完成', failed: '失败', approval_required: '待确认', rejected: '已拒绝',
}[value] || value)

// 普通用户的模型有时只返回图片 URL，统一转换为 Markdown 图片，
// 使其与管理员端返回的 ![...](...) 格式保持一致。
const normalizeImageUrls = (content: string) => content.replace(
  /(?<![\](["'(])https?:\/\/[^\s<>]+\.(?:png|jpe?g|gif|webp)(?:\?[^\s<>]*)?/gi,
  (url) => `![](${url.replace(/[),.;]+$/, '')})`,
)

const renderChatMessage = (content: string) =>
  DOMPurify.sanitize(marked.parse(normalizeImageUrls(String(content || '')), { async: false }) as string)

watch(() => `${store.conversationMessages.map(message => `${message.role}:${message.content}`).join('\n')}\n${store.streamingMessage}`, async () => {
  if (!store.streaming) return
  await nextTick()
  const element = chatListRef.value
  if (element) element.scrollTop = element.scrollHeight
})

const refresh = async () => {
  loadingHistory.value = true
  loadError.value = ''
  try {
    await store.loadHistory()
    await store.loadConversations(conversationSearch.value, showArchived.value)
    const pendingTaskId = (store.result?.result?.tool_result?.status === 202
      ? store.result?.result?.taskId : null)
      || store.history.find(task => task.conversation_id === store.conversationId
        && task.status === 'approval_required')?.id
    if (pendingTaskId) await store.restorePendingApproval(pendingTaskId)
    await refreshTools()
  } catch (error: any) {
    loadError.value = errorMessage(error, 'Agent 数据加载失败，请稍后重试')
    ElMessage.error(errorMessage(error, 'Tool 列表加载失败'))
  } finally {
    loadingHistory.value = false
  }
}

const errorMessage = (error: any, fallback: string) =>
  error?.response?.data?.message || error?.message || fallback

const refreshTools = async () => {
  if (!isAdmin.value) {
    tools.value = []
    return
  }
  loadingTools.value = true
  try {
    tools.value = (await agentApi.listTools()).data || []
  } finally {
    loadingTools.value = false
  }
}

const searchConversations = async () => {
  try { await store.loadConversations(conversationSearch.value, showArchived.value) }
  catch (error: any) { ElMessage.error(error?.message || '会话搜索失败') }
}

const newChat = async () => {
  try { await store.newConversation(); ElMessage.success('已新建会话') }
  catch (error: any) { ElMessage.error(error?.message || '新建会话失败') }
}

const selectChat = async (conversationId: string) => {
  try { focusedTaskGoal.value = ''; await store.selectConversation(conversationId) }
  catch (error: any) { ElMessage.error(error?.message || '会话加载失败') }
}

const renameChat = async () => {
  const current = store.conversations.find(item => item.id === store.conversationId)
  try {
    const { value } = await ElMessageBox.prompt('请输入新的会话名称', '重命名会话', {
      confirmButtonText: '保存',
      cancelButtonText: '取消',
      inputValue: current?.title || '',
      inputValidator: (value: string) => value.trim() ? true : '会话名称不能为空',
    })
    await store.renameConversation(value.trim())
    ElMessage.success('会话名称已更新')
  } catch (error: any) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(error?.message || '会话重命名失败')
  }
}

const toggleArchive = async () => {
  const wasArchived = Boolean(currentConversation.value?.archived_at)
  try {
    await store.archiveConversation(!wasArchived)
    ElMessage.success(wasArchived ? '会话已取消归档' : '会话已归档')
  } catch (error: any) { ElMessage.error(error?.message || '会话归档失败') }
}

const deleteChat = async () => {
  try {
    await ElMessageBox.confirm('删除后会话消息也会被删除，且无法恢复，确定继续吗？', '删除会话', {
      confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning',
    })
    await store.deleteConversation()
    ElMessage.success('会话已删除')
  } catch (error: any) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(error?.message || '会话删除失败')
  }
}

const saveTool = async (tool: any) => {
  // 打开「开放」时自动补上建议名，避免出现"已开放但没有名字 → Agent 永远看不到"的空转状态
  if (tool.agentEnabled && !String(tool.name || '').trim() && tool.suggestedName) {
    tool.name = tool.suggestedName
    ElMessage.info(`已自动填写 Tool 名称：${tool.suggestedName}`)
  }
  const name = String(tool.name || '').trim()
  if (name && !TOOL_NAME_PATTERN.test(name)) {
    tools.value = [...tools.value]
    ElMessage.error('Tool 名称只能由字母、数字、下划线组成，且以字母开头')
    return
  }
  if (tool.agentEnabled && !name) {
    ElMessage.warning('开放给 Agent 前请先填写 Tool 名称')
    return
  }
  try {
    await agentApi.updateTool(tool.interfaceId, {
      agentEnabled: tool.agentEnabled ? 1 : 0,
      needApproval: tool.needApproval ? 1 : 0,
      toolName: name || null,
    })
    // 名称可能被服务端规整（清空/改重名后回滚），以服务端结果为准
    tools.value = [...tools.value]
  } catch (error: any) {
    ElMessage.error(errorMessage(error, 'Tool 配置保存失败'))
    await refreshTools()
  }
}

const autoNameTools = async () => {
  autoNaming.value = true
  try {
    const { data } = await agentApi.autoNameTools()
    const count = Number(data?.count || 0)
    if (!count) {
      ElMessage.info('没有需要命名的接口')
    } else {
      const preview = (data?.items || []).slice(0, 3)
        .map((item: any) => `${item.interfaceName || `#${item.interfaceId}`} → ${item.toolName}`)
        .join('；')
      ElMessage.success(`已为 ${count} 个接口生成 Tool 名称${count > 3 ? `（${preview} 等）` : `：${preview}`}`)
    }
    await refreshTools()
  } catch (error: any) {
    ElMessage.error(errorMessage(error, '自动命名失败'))
  } finally {
    autoNaming.value = false
  }
}

const run = async () => {
  if (running.value || store.pendingApproval || !store.goal.trim()) return
  const pageScrollTop = window.scrollY
  running.value = true
  try {
    await store.run()
    await nextTick()
    window.scrollTo({ top: pageScrollTop, behavior: 'auto' })
  }
  catch (error: any) { ElMessage.error(error?.message || 'Agent 执行失败') }
  finally { running.value = false }
}

const handleInputKeydown = (event: KeyboardEvent) => {
  if (event.key !== 'Enter' || event.shiftKey) return
  event.preventDefault()
  run()
}
const approvePending = async () => {
  const taskId = store.pendingApproval?.id
  if (!taskId || approvalAction.value) return
  approvalAction.value = 'approve'
  try { await store.approve(taskId); ElMessage.success('接口已执行') }
  catch (error: any) { ElMessage.error(error?.response?.data?.detail || error?.message || '执行失败，请刷新任务状态') }
  finally { approvalAction.value = '' }
}
const rejectPending = async () => {
  const taskId = store.pendingApproval?.id
  if (!taskId || approvalAction.value) return
  approvalAction.value = 'reject'
  try { await store.reject(taskId); ElMessage.info('已拒绝，接口未执行') }
  catch (error: any) { ElMessage.error(error?.response?.data?.detail || error?.message || '操作失败，请刷新任务状态') }
  finally { approvalAction.value = '' }
}
const view = async (taskId: string) => {
  loadingTaskId.value = taskId
  try {
    const task = await store.viewTask(taskId)
    focusedTaskGoal.value = task?.goal?.trim() || ''
    await nextTick()
    const element = (resultCard.value as any)?.$el || resultCard.value
    element?.scrollIntoView?.({ behavior: 'smooth', block: 'start' })
    await nextTick()
    if (task?.status === 'approval_required') {
      element?.querySelector?.('.approval-panel')?.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
      ElMessage.success('待确认操作已加载，请核对调用参数')
      return
    }
    const focused = chatListRef.value?.querySelector('.chat-row-focused') as HTMLElement | null
    focused?.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
    ElMessage.success('任务详情已加载')
  } catch (error: any) { ElMessage.error(error?.message || '任务读取失败') }
  finally { loadingTaskId.value = '' }
}

onMounted(async () => {
  store.hydrate()
  await refresh()
})
onActivated(refresh)
</script>

<style scoped>
.agent-page { display: grid; gap: 18px; min-width: 0; }
.page-heading { display: flex; justify-content: space-between; align-items: flex-start; gap: 18px; }
.heading-copy { min-width: 0; }
.load-alert { margin-top: -4px; }
.conversation-bar { display: grid; gap: 14px; }
.conversation-primary, .conversation-controls { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; }
.conversation-controls { padding-top: 12px; border-top: 1px solid var(--line); }
.conversation-search { width: 220px; }
.conversation-select { width: 240px; }
.conversation-tip, .composer-hint { color: var(--muted); font-size: 13px; }
.workspace-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(300px, 35%); align-items: start; gap: 18px; }
.workspace-main, .workspace-sidebar { display: grid; gap: 18px; min-width: 0; }
.composer-card { position: sticky; bottom: 12px; z-index: 4; box-shadow: 0 8px 24px rgba(15, 23, 42, .08); }
.composer-card :deep(.el-card__header) { padding: 10px 14px; }
.composer-card :deep(.el-card__body) { padding: 12px 14px; }
.composer-form { display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: end; gap: 8px; }
.composer-form :deep(.el-textarea__inner) { min-height: 40px; resize: none; line-height: 1.45; }
.pending-hint { margin: 8px 0 0; color: var(--muted); font-size: 12px; }
.metric-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 14px; }
.metric-card { min-height: 104px; }
.metric-label { color: var(--muted); font-size: 13px; }
.metric-value { margin-top: 8px; color: var(--ink); font-size: 26px; font-weight: 700; }
.eyebrow { margin: 0 0 6px; color: var(--signal-ink); font-size: 12px; font-weight: 700; letter-spacing: .12em; }
h1 { margin: 0; color: var(--ink); font-size: 28px; }
.subtitle { margin: 8px 0 0; color: var(--muted); }
.card-heading { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.chat-empty { min-height: 330px; display: grid; place-items: center; }
.history-card :deep(.el-card__header) { padding: 14px 16px; border-bottom-color: var(--line); }
.history-card :deep(.el-card__body) { padding: 0 12px 12px; overflow-x: auto; }
.history-card :deep(.el-table) { width: 100%; min-width: 470px; border: 1px solid var(--line); border-radius: 8px; overflow: hidden; }
.history-card :deep(.el-table__inner-wrapper::before) { display: none; }
.history-card :deep(.el-table th.el-table__cell) { height: 38px; color: var(--muted); background: var(--workspace); font-size: 12px; font-weight: 600; }
.history-card :deep(.el-table td.el-table__cell) { height: 48px; color: var(--ink); }
.history-card :deep(.el-table tr:hover > td.el-table__cell) { background: var(--signal-wash); }
.history-card :deep(.el-empty) { margin: 0; padding: 28px 12px; border: 1px dashed var(--line-strong); border-radius: 8px; background: var(--workspace); }
.tool-card :deep(.el-card__body) { padding: 0; }
.tool-card :deep(.el-empty) { padding: 32px 12px; }
.tool-toolbar { display: grid; gap: 8px; padding: 12px 12px 10px; border-bottom: 1px solid var(--line); }
.tool-toolbar-row { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.tool-list { max-height: 560px; overflow-y: auto; }
.tool-item { padding: 10px 12px; border-bottom: 1px solid var(--line); }
.tool-item:last-child { border-bottom: 0; }
.tool-item-head { display: flex; align-items: center; gap: 6px; min-width: 0; }
.tool-item-id { flex: none; color: var(--faint); font-size: 12px; font-variant-numeric: tabular-nums; }
.tool-item-name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--ink); font-size: 13px; font-weight: 600; }
.tool-item-url { margin-top: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--muted); font-size: 12px; }
.tool-item-controls { display: flex; align-items: center; gap: 10px; margin-top: 8px; }
.tool-name-input { flex: 1; min-width: 0; }
.tool-switch-label { display: inline-flex; align-items: center; gap: 4px; flex: none; color: var(--muted); font-size: 12px; }
.tool-item-issue { margin-top: 6px; padding: 5px 8px; border-radius: 6px; color: var(--amber); background: var(--amber-wash); font-size: 12px; line-height: 1.5; }
.result-status { float: right; }
.task-goal { margin-bottom: 14px; padding: 10px 12px; border-radius: 6px; color: var(--muted); background: var(--workspace); }
.chat-list {
  display: grid;
  gap: 18px;
  height: 620px;
  max-height: 620px;
  overflow-y: auto;
  overflow-anchor: none;
  scrollbar-gutter: stable;
  padding: 4px 8px;
}
.chat-row { display: flex; flex-direction: column; max-width: 86%; }
.chat-row-user { justify-self: end; align-items: flex-end; }
.chat-row-assistant { justify-self: start; align-items: flex-start; }
.chat-role { margin-bottom: 5px; color: var(--muted); font-size: 12px; font-weight: 600; }
.chat-bubble { margin: 0; padding: 10px 14px; border-radius: 12px; }
.chat-row-user .chat-bubble { color: #fff; background: var(--signal); }
.chat-row-assistant .chat-bubble { border: 1px solid var(--line); background: var(--workspace); }
.chat-row-focused .chat-bubble { outline: 2px solid color-mix(in srgb, var(--signal) 45%, white); outline-offset: 3px; box-shadow: 0 0 0 4px var(--signal-wash); }
.live-chat-row { max-width: 96%; }
.live-chat-bubble { padding: 4px 0; border: 0 !important; background: transparent !important; line-height: 1.45; }
.live-chat-bubble :deep(p), .live-chat-bubble :deep(blockquote) { margin: 2px 0; }
.chat-row-user .chat-bubble :deep(p), .chat-row-assistant .chat-bubble :deep(p) { margin: 0; }
.approval-panel { margin-top: 18px; padding: 16px; border: 1px solid color-mix(in srgb, var(--amber) 38%, var(--line)); border-radius: 8px; background: color-mix(in srgb, var(--amber-wash) 55%, white); }
.approval-heading { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
.approval-eyebrow { margin: 0 0 5px; color: var(--amber); font-size: 11px; font-weight: 700; letter-spacing: .08em; text-transform: uppercase; }
.approval-heading h2 { margin: 0; color: var(--ink); font-size: 15px; font-weight: 650; overflow-wrap: anywhere; }
.approval-heading p:last-child { margin: 6px 0 0; color: var(--muted); font-size: 13px; }
.approval-heading .approval-endpoint { color: var(--ink); font-size: 12px; font-family: ui-monospace, SFMono-Regular, Consolas, monospace; overflow-wrap: anywhere; }
.approval-arguments { display: grid; gap: 7px; margin-top: 15px; }
.approval-arguments > span { color: var(--ink); font-size: 12px; font-weight: 600; }
.approval-arguments pre { max-height: 220px; margin: 0; padding: 11px 12px; overflow: auto; border: 1px solid var(--line); border-radius: 6px; color: var(--ink); background: var(--workspace); font: 12px/1.55 ui-monospace, SFMono-Regular, Consolas, monospace; white-space: pre-wrap; overflow-wrap: anywhere; }
.approval-arguments small { color: var(--muted); font-size: 11px; }
.approval-actions { display: flex; justify-content: flex-end; flex-wrap: wrap; gap: 8px; margin-top: 14px; }
.markdown-body { margin-bottom: 18px; color: var(--ink); line-height: 1.7; overflow-wrap: anywhere; }
.markdown-body :deep(h1), .markdown-body :deep(h2), .markdown-body :deep(h3) { margin: 16px 0 8px; color: var(--ink); }
.markdown-body :deep(p) { margin: 8px 0; }
.markdown-body :deep(ul), .markdown-body :deep(ol) { padding-left: 24px; }
.markdown-body :deep(img) {
  display: block;
  max-width: 100%;
  max-height: 520px;
  width: auto;
  height: auto;
  object-fit: contain;
  border-radius: 8px;
}
.markdown-body :deep(code) { padding: 2px 5px; border-radius: 4px; color: var(--rust); background: var(--rust-wash); }
.markdown-body :deep(pre) { padding: 14px; overflow: auto; border-radius: 8px; color: var(--line); background: var(--ink); }
.markdown-body :deep(pre code) { padding: 0; color: inherit; background: transparent; }
.markdown-body :deep(blockquote) { margin: 12px 0; padding: 8px 14px; border-left: 4px solid color-mix(in srgb, var(--signal) 45%, white); color: var(--muted); background: var(--signal-wash); }
.raw-result { max-height: 260px; overflow: auto; padding: 14px; border-radius: 8px; color: var(--instrument-muted); background: var(--ink); }
@media (max-width: 680px) {
  .workspace-grid { grid-template-columns: 1fr; }
  .page-heading { gap: 12px; flex-direction: column; }
  .refresh-button { align-self: flex-start; }
  .conversation-bar { align-items: stretch; }
  .conversation-search, .conversation-select { width: 100%; }
  .conversation-tip { width: 100%; }
  .metric-grid { grid-template-columns: repeat(2, 1fr); }
  .chat-list { height: 420px; max-height: 420px; }
}
@media (max-width: 420px) {
  .metric-grid { grid-template-columns: 1fr; }
  .metric-value { font-size: 22px; }
}
</style>
