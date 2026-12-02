import { defineStore } from 'pinia'
import { ref } from 'vue'
import { agentApi, type AgentConversation, type AgentTask } from '@/api/agent'
import { useUserStore } from '@/store/user'

export interface AgentChatMessage {
  role: 'user' | 'assistant'
  content: string
}

const STORAGE_KEY_PREFIX = 'api-agent-page-state:'
const LEGACY_STORAGE_KEY = 'api-agent-page-state'

export const useAgentStore = defineStore('agent', () => {
  const goal = ref('')
  const result = ref<any>(null)
  const history = ref<AgentTask[]>([])
  const pendingApproval = ref<AgentTask | null>(null)
  const loaded = ref(false)
  const loadedUserId = ref<string | null>(null)
  const metrics = ref<any>({ tasks: {}, toolCalls: 0, averageToolDurationMs: 0 })
  const conversations = ref<AgentConversation[]>([])
  const conversationSearch = ref('')
  const includeArchived = ref(false)
  const conversationId = ref('')
  const conversationMessages = ref<AgentChatMessage[]>([])
  const streaming = ref(false)
  const streamEvents = ref<any[]>([])
  const streamingAnswer = ref('')
  const streamingMessage = ref('')

  const userStore = useUserStore()
  const storageKey = () => `${STORAGE_KEY_PREFIX}${userStore.userId || 'unknown'}`

  const persist = () => {
    localStorage.setItem(storageKey(), JSON.stringify({
      goal: goal.value,
      result: result.value,
      conversationId: conversationId.value,
    }))
  }

  const hydrate = () => {
    const currentUserId = String(userStore.userId || 'unknown')
    if (loaded.value && loadedUserId.value === currentUserId) return

    // 登录用户发生切换时，先清掉 Pinia 内存中的上一位用户状态。
    goal.value = ''
    result.value = null
    history.value = []
    pendingApproval.value = null
    conversationMessages.value = []
    streamingMessage.value = ''
    metrics.value = { tasks: {}, toolCalls: 0, averageToolDurationMs: 0 }
    loaded.value = true
    loadedUserId.value = currentUserId
    localStorage.removeItem(LEGACY_STORAGE_KEY)
    try {
      const saved = JSON.parse(localStorage.getItem(storageKey()) || '{}')
      goal.value = saved.goal || ''
      result.value = saved.result || null
      conversationId.value = saved.conversationId || ''
    } catch {
      localStorage.removeItem(storageKey())
    }
  }

  const loadHistory = async () => {
    history.value = (await agentApi.listTasks()).data.data
    metrics.value = (await agentApi.metrics()).data.data
  }

  const run = async () => {
    const currentGoal = goal.value.trim()
    if (!currentGoal) return
    streaming.value = true
    streamEvents.value = []
    streamingAnswer.value = ''
    streamingMessage.value = '> 正在连接 Agent…'
    conversationMessages.value = [
      ...conversationMessages.value,
      { role: 'user', content: currentGoal },
    ]
    try {
      const streamedResult = await agentApi.runStream(currentGoal, conversationId.value || undefined, (event) => {
        streamEvents.value.push(event)
        if (event.type === 'answer_delta') {
          streamingAnswer.value += event.text || ''
        }
        const statusLines = streamEvents.value
          .filter(item => item.type !== 'answer_delta' && item.type !== 'connected' && item.type !== 'started')
          .map(item => {
            if (item.type === 'status') return `> ${item.message || '正在分析'}`
            if (item.type === 'tool_start') return `> 正在调用工具：${item.tool}`
            if (item.type === 'tool_result') return `> 工具 ${item.tool} 返回（状态码 ${item.status}）`
            if (item.type === 'error') return `> 执行失败：${item.message}`
            return ''
          })
          .filter(Boolean)
        streamingMessage.value = [statusLines.join('\n'), streamingAnswer.value ? `---\n\n${streamingAnswer.value}` : '']
          .filter(Boolean).join('\n\n') || '> 正在处理…'
      })
      result.value = { status: 'completed', result: streamedResult }
      conversationId.value = result.value?.result?.conversationId || conversationId.value
      const pendingTaskId = streamedResult?.tool_result?.approval_required ? streamedResult.taskId : null
      pendingApproval.value = pendingTaskId ? await loadPendingApproval(pendingTaskId) : null
      goal.value = ''
      persist()
      await loadHistory()
      await loadConversations(conversationSearch.value, includeArchived.value, false)
      conversationMessages.value = [
        ...conversationMessages.value,
        { role: 'assistant', content: streamedResult.answer || streamingAnswer.value || '' },
      ]
      streamEvents.value = []
      streamingAnswer.value = ''
      streamingMessage.value = ''
    } catch (error: any) {
      streamingMessage.value = `> Agent 流式连接失败：${error?.message || '未知错误'}`
      throw error
    } finally {
      streaming.value = false
    }
  }

  const loadPendingApproval = async (taskId: string) => {
    const response = await agentApi.getTask(taskId)
    const task = (response.data as any)?.data || response.data
    if (task?.status === 'approval_required') return task as AgentTask
    return null
  }

  const restorePendingApproval = async (taskId: string) => {
    pendingApproval.value = await loadPendingApproval(taskId)
    return pendingApproval.value
  }

  const approve = async (taskId: string) => {
    const response = await agentApi.approve(taskId)
    result.value = response.data
    const approvedResult = (response.data as any)?.result
    const toolResult = approvedResult?.tool_result
    if (Number(toolResult?.status || 0) >= 400) {
      throw new Error(approvedResult?.answer || toolResult?.message || toolResult?.error || `接口执行失败（${toolResult.status}）`)
    }
    const answer = approvedResult?.answer
    if (answer) conversationMessages.value = [...conversationMessages.value, { role: 'assistant', content: answer }]
    pendingApproval.value = null
    persist()
    await loadHistory()
    await loadConversations()
  }

  const reject = async (taskId: string) => {
    const response = await agentApi.reject(taskId)
    result.value = response.data
    const answer = (response.data as any)?.result?.answer
    if (answer) conversationMessages.value = [...conversationMessages.value, { role: 'assistant', content: answer }]
    pendingApproval.value = null
    persist()
    await loadHistory()
    await loadConversations()
  }

  const viewTask = async (taskId: string) => {
    const payload = (await agentApi.getTask(taskId)).data as any
    const task = payload?.data || payload
    if (!task || typeof task !== 'object' || !task.id) {
      throw new Error('任务详情为空，请刷新历史任务后重试')
    }
    // 任务属于哪个会话必须先恢复，避免从历史任务查看时仍停留在旧会话。
    if (task.conversation_id) {
      conversationId.value = task.conversation_id
      await loadMessages(task.conversation_id)
    } else {
      conversationMessages.value = []
    }
    result.value = {
      status: task.status,
      result: {
        taskId: task.id,
        goal: task.goal,
        answer: task.answer || '',
        steps: task.steps?.length || 0,
        tools: task.steps?.map((step: any) => step.tool_name).filter(Boolean) || [],
        tool_result: task.status === 'approval_required' ? {
          status: 202,
          message: '该操作需要管理员审批，Agent 未执行接口。',
          tool: task.pending_tool,
        } : undefined,
      },
    }
    pendingApproval.value = task.status === 'approval_required' ? task as AgentTask : null
    persist()
    return task
  }

  const loadConversations = async (query = conversationSearch.value, showArchived = includeArchived.value,
                                   loadCurrentMessages = true) => {
    conversationSearch.value = query
    includeArchived.value = showArchived
    conversations.value = (await agentApi.listConversations(query, showArchived)).data.data
    if (conversationId.value && !conversations.value.some(item => item.id === conversationId.value)) {
      conversationId.value = ''
    }
    if (conversationId.value && loadCurrentMessages) await loadMessages(conversationId.value)
  }

  const newConversation = async () => {
    const conversation = (await agentApi.createConversation()).data.data
    conversations.value = [conversation, ...conversations.value]
    conversationId.value = conversation.id
    goal.value = ''
    result.value = null
    pendingApproval.value = null
    conversationMessages.value = []
    streamingMessage.value = ''
    persist()
  }

  const renameConversation = async (title: string) => {
    if (!conversationId.value) return
    const conversation = (await agentApi.renameConversation(conversationId.value, title)).data.data
    const index = conversations.value.findIndex(item => item.id === conversation.id)
    if (index >= 0) conversations.value[index] = conversation
    persist()
  }

  const archiveConversation = async (archived: boolean) => {
    if (!conversationId.value) return
    const conversation = (await agentApi.archiveConversation(conversationId.value, archived)).data.data
    const index = conversations.value.findIndex(item => item.id === conversation.id)
    if (index >= 0) conversations.value[index] = conversation
    await loadConversations()
    persist()
  }

  const deleteConversation = async (id = conversationId.value) => {
    if (!id) return
    await agentApi.deleteConversation(id)
    if (conversationId.value === id) {
      conversationId.value = ''
      conversationMessages.value = []
      result.value = null
      goal.value = ''
      pendingApproval.value = null
    }
    await loadConversations()
    persist()
  }

  const selectConversation = async (id: string) => {
    conversationId.value = id
    goal.value = ''
    result.value = null
    streamingMessage.value = ''
    await loadMessages(id)
    const pendingTask = history.value.find(task => task.conversation_id === id && task.status === 'approval_required')
    pendingApproval.value = pendingTask ? await loadPendingApproval(pendingTask.id) : null
    const lastAnswer = [...conversationMessages.value].reverse().find(message => message.role === 'assistant')
    if (lastAnswer) {
      result.value = { status: 'completed', result: { answer: lastAnswer.content, conversationId: id } }
    }
    persist()
  }

  const loadMessages = async (id: string) => {
    if (!id) {
      conversationMessages.value = []
      return
    }
    const messages = (await agentApi.messages(id)).data.data
    const normalized: AgentChatMessage[] = []
    for (const message of messages) {
      if (typeof message.content === 'string') {
        if (message.content.trim()) normalized.push({ role: message.role === 'user' ? 'user' : 'assistant', content: message.content })
        continue
      }
      if (Array.isArray(message.content)) {
        // 工具调用和工具返回属于 Agent 内部过程，不在对话气泡中重复展示。
        const text = message.content
          .filter((block: any) => block?.type === 'text' && block.text)
          .map((block: any) => block.text)
          .join('\n')
        if (text.trim()) normalized.push({ role: message.role === 'user' ? 'user' : 'assistant', content: text })
      }
    }
    conversationMessages.value = normalized
  }

  return { goal, result, history, metrics, pendingApproval, conversations, conversationId, conversationSearch, includeArchived, streaming, streamEvents, streamingAnswer, streamingMessage, hydrate, loadHistory,
    conversationMessages, loadConversations, loadMessages, newConversation, renameConversation, selectConversation,
    archiveConversation, deleteConversation, run, approve, reject, restorePendingApproval, viewTask }
})
