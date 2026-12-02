<template>
  <div class="mq-page">
    <header class="page-header">
      <div>
        <h1>调用日志队列</h1>
        <p>查看无法写入数据库的调用日志积压，并按批次重新投递。</p>
      </div>
      <el-button :loading="loading" @click="refresh">刷新</el-button>
    </header>

    <el-card shadow="never" class="queue-card">
      <div class="queue-state">
        <div><span>Redis 待重放消息</span><strong>{{ queued }}</strong></div>
        <el-tag :type="queued > 0 ? 'warning' : 'success'" effect="plain">{{ queued > 0 ? '需要处理' : '队列正常' }}</el-tag>
      </div>
      <el-alert v-if="message" :title="message" :type="messageType" show-icon :closable="false" class="result-alert" />
      <div class="actions">
        <el-input-number v-model="batchSize" :min="1" :max="1000" :step="50" />
        <el-button :disabled="queued === 0" :loading="working" @click="dryRun">预览批次</el-button>
        <el-button type="primary" :disabled="queued === 0" :loading="working" @click="replay">重放日志</el-button>
      </div>
      <p class="hint">单批最多 1000 条。预览只检查积压数量，不会投递；重放后可刷新查看剩余数量。</p>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import { mqApi } from '@/api/mq'

const queued = ref(0)
const batchSize = ref(100)
const loading = ref(false)
const working = ref(false)
const message = ref('')
const messageType = ref<'success' | 'warning' | 'error' | 'info'>('info')

const refresh = async () => {
  loading.value = true
  try {
    const result = await mqApi.status()
    queued.value = result.data?.queued ?? 0
  } finally {
    loading.value = false
  }
}

const run = async (dryRun: boolean) => {
  working.value = true
  message.value = ''
  try {
    const result = await mqApi.replay(batchSize.value, dryRun)
    const data = result.data || {}
    message.value = dryRun
      ? `当前积压 ${data.queued ?? queued.value} 条，本批次上限 ${data.batchSize ?? batchSize.value} 条。`
      : `已重新投递 ${data.replayed ?? 0} 条，失败 ${data.failed ?? 0} 条，剩余 ${data.remaining ?? 0} 条。`
    messageType.value = dryRun || Number(data.failed || 0) === 0 ? 'success' : 'warning'
    await refresh()
  } catch (error) {
    message.value = error instanceof Error ? error.message : '操作失败，请稍后重试。'
    messageType.value = 'error'
  } finally {
    working.value = false
  }
}

const dryRun = () => run(true)
const replay = async () => {
  try {
    await ElMessageBox.confirm(`确认重新投递最多 ${batchSize.value} 条调用日志？`, '重放日志', { type: 'warning' })
    await run(false)
  } catch {
    // 用户取消确认时不执行重放。
  }
}

onMounted(refresh)
</script>

<style scoped>
.mq-page { display: grid; gap: 20px; }
.page-header { display: flex; justify-content: space-between; align-items: center; gap: 16px; }
h1 { margin: 0; color: #172033; font-size: 24px; font-weight: 650; }
.page-header p { margin: 8px 0 0; color: #7b8496; }
.queue-card { max-width: 760px; border-radius: 12px; }
.queue-state { display: flex; align-items: center; justify-content: space-between; }
.queue-state div { display: grid; gap: 10px; color: #7b8496; }
.queue-state strong { color: #172033; font-size: 36px; line-height: 1; }
.actions { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 24px; }
.result-alert { margin-top: 20px; }
.hint { margin: 14px 0 0; color: #8b93a3; font-size: 13px; }
</style>
