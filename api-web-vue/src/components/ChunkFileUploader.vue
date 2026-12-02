<template>
  <div class="chunk-file-uploader">
    <el-upload
      v-model:file-list="fileList"
      :auto-upload="false"
      :on-change="handleFileChange"
      :multiple="multiple"
      :limit="limit"
      :accept="accept"
      list-type="picture-card"
    >
      <el-icon><Plus /></el-icon>
    </el-upload>

    <el-dialog v-model="uploadDialogVisible" title="文件上传中" width="600px" :close-on-click-modal="false">
      <div v-for="(item, index) in uploadProgressList" :key="index" class="upload-item">
        <div class="upload-info">
          <span>{{ item.fileName }}</span>
          <span>{{ item.percent }}%</span>
        </div>
        <el-progress :percentage="item.percent" :status="item.status" />
        <div v-if="item.status === 'success'" class="upload-result">
          <el-button link type="primary" @click="copyUrl(item.url)">复制链接</el-button>
        </div>
      </div>
      <template #footer>
        <el-button @click="uploadDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import SparkMD5 from 'spark-md5'
import { chunkUploadApi } from '@/api/chunkUpload'
import { copyText } from '@/utils/clipboard'
import type { UploadUserFile, UploadProps } from 'element-plus'

const props = defineProps({
  multiple: { type: Boolean, default: false },
  limit: { type: Number, default: 9 },
  accept: { type: String, default: '' },
  chunkSize: { type: Number, default: 2 * 1024 * 1024 }
})

const emit = defineEmits<{ (e: 'update:modelValue', value: string | string[]): void }>()
const fileList = ref<UploadUserFile[]>([])
const uploadDialogVisible = ref(false)
const uploadProgressList = ref<Array<{
  fileName: string
  percent: number
  status: '' | 'success' | 'exception'
  url?: string
}>>([])

const handleFileChange: UploadProps['onChange'] = (file) => {
  if (file.raw) void startChunkUpload(file.raw)
}

const calculateFileMD5 = (file: File): Promise<string> => new Promise((resolve, reject) => {
  const spark = new SparkMD5.ArrayBuffer()
  const totalChunks = Math.ceil(file.size / props.chunkSize)
  let currentChunk = 0

  const loadNext = () => {
    const start = currentChunk * props.chunkSize
    const end = Math.min(start + props.chunkSize, file.size)
    const reader = new FileReader()
    reader.onload = (event) => {
      spark.append(event.target?.result as ArrayBuffer)
      currentChunk++
      currentChunk < totalChunks ? loadNext() : resolve(spark.end())
    }
    reader.onerror = () => reject(new Error('读取文件失败'))
    reader.readAsArrayBuffer(file.slice(start, end))
  }
  loadNext()
})

const updateProgress = (index: number, percent: number, status: '' | 'success' | 'exception', url?: string) => {
  const item = uploadProgressList.value[index]
  if (!item) return
  item.percent = percent
  item.status = status
  if (url) item.url = url
}

const startChunkUpload = async (file: File) => {
  const progressIndex = uploadProgressList.value.length
  uploadProgressList.value.push({ fileName: file.name, percent: 0, status: '' })
  uploadDialogVisible.value = true

  try {
    const fileMd5 = await calculateFileMD5(file)
    const totalChunks = Math.max(1, Math.ceil(file.size / props.chunkSize))
    const initRes: any = await chunkUploadApi.initChunkUpload(file.name, file.size, fileMd5, totalChunks)
    const initResponse = initRes as any
    const initData = initResponse.data as any

    if (initRes.code !== 200) throw new Error(initRes.msg || '初始化失败')
    if (initResponse.isQuickUpload) {
      updateProgress(progressIndex, 100, 'success', initData)
      emit('update:modelValue', initData)
      return
    }

    const uploadId = initData.uploadId
    const uploadedRes: any = await chunkUploadApi.getUploadedChunks(uploadId)
    const uploaded = new Set<number>((uploadedRes.data as any)?.data ?? uploadedRes.data ?? [])
    let uploadedCount = uploaded.size
    const pending = Array.from({ length: totalChunks }, (_, i) => i).filter(i => !uploaded.has(i))

    for (let i = 0; i < pending.length; i += 3) {
      await Promise.all(pending.slice(i, i + 3).map(async (chunkIndex) => {
        const chunk = file.slice(chunkIndex * props.chunkSize, Math.min((chunkIndex + 1) * props.chunkSize, file.size))
        let lastError: unknown
        for (let retry = 0; retry < 3; retry++) {
          try {
            const response: any = await chunkUploadApi.uploadChunk(uploadId, chunkIndex, fileMd5, chunk)
            if (response.code === 200) {
              uploadedCount++
              updateProgress(progressIndex, Math.round(uploadedCount / totalChunks * 100), '')
              return
            }
            throw new Error(response.msg || '分片上传失败')
          } catch (error) {
            lastError = error
          }
        }
        throw lastError instanceof Error ? lastError : new Error('分片上传失败')
      }))
    }

    const mergeRes: any = await chunkUploadApi.mergeChunks(uploadId, file.name, fileMd5, file.size, totalChunks, file.type)
    if (mergeRes.code !== 200) throw new Error(mergeRes.msg || '合并失败')
    updateProgress(progressIndex, 100, 'success', mergeRes.data)
    emit('update:modelValue', mergeRes.data)
    ElMessage.success('上传成功')
  } catch (error: any) {
    updateProgress(progressIndex, 0, 'exception')
    ElMessage.error(error?.message || '上传失败')
  }
}

const copyUrl = async (url?: string) => {
  if (!url) return
  const ok = await copyText(url)
  if (ok) ElMessage.success('复制成功')
  else ElMessage.error('复制失败，请手动复制')
}
</script>

<style scoped>
.chunk-file-uploader { width: 100%; }
.upload-item { margin-bottom: 20px; }
.upload-info { display: flex; justify-content: space-between; margin-bottom: 8px; }
.upload-result { margin-top: 8px; text-align: right; }
</style>
