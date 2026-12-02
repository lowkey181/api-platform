<template>
  <div class="my-apps-container">
    <el-card>
      <template #header>
        <div class="card-header">
          <span>我的应用</span>
          <el-button type="primary" @click="dialogVisible = true">申请新应用</el-button>
        </div>
      </template>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="key-tip"
        title="Secret Key 只在创建或重置时显示一次"
        description="服务端不再回显明文，请当场复制保存。如果不慎遗失，用「重置密钥」换一把新的——旧密钥会立即失效。"
      />

      <el-table :data="tableData" v-loading="loading" style="width: 100%">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="appName" label="应用名" min-width="140" />
        <el-table-column prop="accessKey" label="Access Key" show-overflow-tooltip min-width="220">
          <template #default="scope">{{ scope.row.accessKey || '-' }}</template>
        </el-table-column>
        <el-table-column label="Secret Key" width="140">
          <template #default>
            <el-tooltip content="明文只在创建/重置时显示一次，服务端不再回显" placement="top">
              <span class="key-hidden">已隐藏</span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="scope">
            <el-tag :type="scope.row.status === 1 ? 'success' : 'danger'" size="small">
              {{ scope.row.status === 1 ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180">
          <template #default="scope">
            {{ formatDate(scope.row.createTime) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="scope">
            <el-button size="small" type="primary" link @click="copyKey(scope.row.accessKey, 'AK')">复制 AK</el-button>
            <el-button
              size="small"
              type="warning"
              link
              :loading="scope.row._resetting"
              @click="resetSecretKey(scope.row)"
            >重置 SK</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty
        v-if="!loading && tableData.length === 0"
        description="还没有应用，创建一个来拿到 accessKey / secretKey"
        :image-size="90"
      />
    </el-card>

    <el-dialog v-model="dialogVisible" title="申请应用" width="420px">
      <el-form :model="appForm" @submit.prevent>
        <el-form-item label="应用名称">
          <el-input
            v-model="appForm.appName"
            placeholder="请输入应用名称"
            maxlength="50"
            show-word-limit
            @keyup.enter="handleCreateApp"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <span class="dialog-footer">
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" @click="handleCreateApp" :loading="submitLoading">确定</el-button>
        </span>
      </template>
    </el-dialog>

    <!-- 一次性密钥展示：创建成功与重置成功后都会打开，关掉就再也看不到 -->
    <el-dialog
      v-model="keyDialogVisible"
      :title="keyInfo.title"
      width="620px"
      :close-on-click-modal="false"
      @closed="clearKeyInfo"
    >
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="请立即复制保存，关闭本窗口后无法再次查看"
        description="Secret Key 是签名凭证，泄漏等于交出该应用的全部调用额度。请勿写入前端代码、日志或提交到仓库。"
      />

      <div class="key-block">
        <div class="key-label">
          <span>Access Key</span>
          <el-button size="small" link type="primary" @click="copyKey(keyInfo.accessKey, 'Access Key')">复制</el-button>
        </div>
        <div class="key-value">{{ keyInfo.accessKey || '-' }}</div>
      </div>

      <div class="key-block">
        <div class="key-label">
          <span>Secret Key</span>
          <el-button size="small" link type="primary" @click="copyKey(keyInfo.secretKey, 'Secret Key')">复制</el-button>
        </div>
        <div class="key-value secret">{{ keyInfo.secretKey || '-' }}</div>
      </div>

      <template #footer>
        <el-button type="primary" @click="keyDialogVisible = false">我已保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { appApi, type AppKeyInfo } from '@/api/app'
import { copyText } from '@/utils/clipboard'
import { formatDate } from '@/utils/format'

/** 行内会挂一个重置中的 loading 标记，避免连点按钮发出多次重置（每次都会换一把新 SK） */
type AppRow = AppKeyInfo & { _resetting?: boolean }

const tableData = ref<AppRow[]>([])
const loading = ref(false)
const dialogVisible = ref(false)
const submitLoading = ref(false)
const appForm = reactive({
  appName: '',
})

const keyDialogVisible = ref(false)
const keyInfo = reactive({
  title: '应用密钥',
  accessKey: '',
  secretKey: '',
})

const loadApps = async () => {
  loading.value = true
  try {
    const res = await appApi.listApps()
    tableData.value = res.data || []
  } catch (error) {
    // Error handled by interceptor
  } finally {
    loading.value = false
  }
}

const copyKey = async (text: string | null | undefined, label = '密钥') => {
  if (!text) {
    ElMessage.warning(`${label} 为空，无法复制`)
    return
  }
  const ok = await copyText(text)
  if (ok) ElMessage.success(`${label} 已复制`)
  else ElMessage.error('复制失败，请手动选择复制')
}

const clearKeyInfo = () => {
  // 明文不留在内存里，关窗即清
  keyInfo.title = '应用密钥'
  keyInfo.accessKey = ''
  keyInfo.secretKey = ''
}

const showKeyOnce = (data: AppKeyInfo | undefined, title: string) => {
  if (!data) {
    // 后端没返回明文就说明契约变了，不能假装成功让用户以为拿到了密钥
    ElMessage.warning('服务端未返回密钥明文，请刷新列表确认')
    return
  }
  keyInfo.title = title
  keyInfo.accessKey = data.accessKey || ''
  keyInfo.secretKey = data.secretKey || ''
  keyDialogVisible.value = true
}

const handleCreateApp = async () => {
  const appName = appForm.appName.trim()
  if (!appName) {
    ElMessage.warning('请输入应用名称')
    return
  }
  if (appName.length > 50) {
    ElMessage.warning('应用名称不能超过 50 个字符')
    return
  }
  submitLoading.value = true
  try {
    const res = await appApi.createApp(appName)
    dialogVisible.value = false
    appForm.appName = ''
    // SK 只在这条响应里出现一次，先把密钥弹窗给出去，再刷新列表
    showKeyOnce(res.data, '应用创建成功')
    await loadApps()
  } catch (error) {
    // Error handled by interceptor
  } finally {
    submitLoading.value = false
  }
}

const resetSecretKey = async (row: AppRow) => {
  try {
    await ElMessageBox.confirm(
      `确定重置「${row.appName}」的 Secret Key 吗？\n\n重置后旧密钥立即失效，所有还在用旧密钥的调用方会收到验签失败，需要同步更新配置。`,
      '重置密钥',
      {
        confirmButtonText: '确认重置',
        cancelButtonText: '取消',
        type: 'warning',
      }
    )
  } catch {
    return // 用户取消
  }

  row._resetting = true
  try {
    const res = await appApi.resetSecretKey(row.id as number)
    showKeyOnce(res.data, '密钥已重置')
  } catch (error) {
    // Error handled by interceptor
  } finally {
    row._resetting = false
  }
}

onMounted(() => {
  loadApps()
})
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.key-tip {
  margin-bottom: 14px;
}
.key-hidden {
  color: var(--faint);
  letter-spacing: 1px;
}
.key-block {
  margin-top: 16px;
}
.key-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  color: var(--muted);
  margin-bottom: 6px;
}
.key-value {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
  line-height: 1.7;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 6px;
  background: var(--workspace);
  color: var(--ink);
  word-break: break-all;
}
.key-value.secret {
  border-color: var(--line-strong);
}
</style>
