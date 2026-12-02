import axios from 'axios'

const agentService = axios.create({ baseURL: '/agent', timeout: 120000 })
const adminAgentService = axios.create({ baseURL: '/api', timeout: 10000 })

agentService.interceptors.request.use((config) => {
  const token = localStorage.getItem('token')
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})
adminAgentService.interceptors.request.use((config) => {
  const token = localStorage.getItem('token')
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

export interface AgentTask {
  id: string
  conversation_id?: string | null
  goal: string
  status: string
  answer?: string
  created_at: string
  updated_at: string
  steps: Array<{ step_no: number; tool_name: string; status: string; duration_ms: number; arguments?: Record<string, any>; result?: any }>
  pending_tool?: string
  pending_arguments?: Record<string, any>
}

export interface AgentConversation {
  id: string
  title: string
  archived_at?: string | null
  created_at?: string
  updated_at?: string
}

export const agentApi = {
  run: (goal: string, conversationId?: string) => agentService.post('/run', { goal, conversation_id: conversationId }),
  runStream: async (goal: string, conversationId: string | undefined, onEvent: (event: any) => void) => {
    const token = localStorage.getItem('token')
    const response = await fetch('/agent/run/stream', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
      body: JSON.stringify({ goal, conversation_id: conversationId }),
    })
    if (!response.ok) throw new Error(await response.text() || `Agent 请求失败：${response.status}`)
    if (!response.body) throw new Error('浏览器不支持流式响应')

    const reader = response.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''
    let completed: any = null
    const consume = (block: string) => {
      const data = block.split(/\r?\n/).filter(line => line.startsWith('data:')).map(line => line.slice(5).trim()).join('\n')
      if (!data) return
      const event = JSON.parse(data)
      onEvent(event)
      if (event.type === 'completed') completed = event.result
      if (event.type === 'error') throw new Error(event.message || 'Agent 执行失败')
    }
    while (true) {
      const { value, done } = await reader.read()
      buffer += decoder.decode(value || new Uint8Array(), { stream: !done })
      const blocks = buffer.split(/\r?\n\r?\n/)
      buffer = blocks.pop() || ''
      blocks.forEach(consume)
      if (done) break
    }
    if (buffer.trim()) consume(buffer)
    if (!completed) throw new Error('Agent 流式响应未正常结束')
    return completed
  },
  listConversations: (query = '', includeArchived = false) => agentService.get<{ data: AgentConversation[] }>('/conversations', { params: { query, include_archived: includeArchived } }),
  createConversation: (title = '新会话') => agentService.post<{ data: AgentConversation }>('/conversations', { title }),
  renameConversation: (id: string, title: string) => agentService.put<{ data: AgentConversation }>(`/conversations/${id}`, { title }),
  archiveConversation: (id: string, archived: boolean) => agentService.patch<{ data: AgentConversation }>(`/conversations/${id}/archive`, { archived }),
  deleteConversation: (id: string) => agentService.delete<{ data: { id: string; deleted: boolean } }>(`/conversations/${id}`),
  messages: (conversationId: string) => agentService.get<{ data: Array<{ role: string; content: any }> }>(`/conversations/${conversationId}/messages`),
  listTasks: (limit = 20) => agentService.get<{ data: AgentTask[] }>('/tasks', { params: { limit } }),
  getTask: (id: string) => agentService.get<{ data: AgentTask }>(`/tasks/${id}`),
  approve: (id: string) => agentService.post(`/tasks/${id}/approve`),
  reject: (id: string) => agentService.post(`/tasks/${id}/reject`),
  metrics: () => agentService.get<{ data: any }>('/metrics'),
  listTools: () => adminAgentService.get('/agent/tools/admin'),
  toolCallLogs: (interfaceId: number, startDate?: string, endDate?: string) =>
    adminAgentService.get('/agent/tools/admin/call-logs', { params: { interfaceId, startDate, endDate } }),
  updateTool: (id: number, data: any) => adminAgentService.put(`/agent/tools/admin/${id}`, data),
  autoNameTools: () => adminAgentService.post('/agent/tools/admin/auto-name'),
}
