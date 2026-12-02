<template>
  <div class="file-manage-container">
    <el-card class="manage-card">
      <template #header>
        <div class="card-header">
          <span>文件中心</span>
        </div>
      </template>

      <!-- 筛选条件 -->
      <div class="filter-section">
        <el-form :inline="true" :model="filterForm">
          <el-form-item label="文件类型">
            <el-select v-model="filterForm.prefix" placeholder="全部类型" clearable filterable @change="loadFiles">
              <el-option label="全部" value="" />
              <el-option label="图片" value="images/" />
              <el-option label="视频" value="videos/" />
              <el-option label="压缩包" value="archives/" />
              <el-option label="其他" value="other/" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="loadFiles">查询</el-button>
            <el-button @click="resetFilter">重置</el-button>
          </el-form-item>
        </el-form>
      </div>

      <!-- 文件列表 -->
      <el-table
        v-loading="loading"
        :data="fileList"
        border
        style="width: 100%; margin-top: 20px"
      >
        <el-table-column type="index" label="序号" width="60" />
        
        <el-table-column label="预览" width="100" >
          <template #default="{ row }" >
            <div class="file-preview">
              <img
                v-if="isImage(row.fileUrl)"
                :src="safeMediaUrl(row.fileUrl)"
                alt="预览"
                style="width: 50px; height: 50px; object-fit: cover; cursor: pointer"
                @click="previewFile(row.fileUrl)"
              />
              <el-icon
                v-else-if="isVideo(row.fileUrl)"
                size="40"
                color="#409EFF"
                style="cursor: pointer"
                @click="previewFile(row.fileUrl)"
              >
                <VideoCamera />
              </el-icon>
              <el-icon v-else size="40" color="var(--faint)">
                <Document />
              </el-icon>
            </div>
          </template>
        </el-table-column>

        <el-table-column prop="fileName" label="文件名" min-width="200" show-overflow-tooltip />
        
        <el-table-column prop="fileSize" label="大小" width="120">
          <template #default="{ row }">
            {{ formatFileSize(row.fileSize) }}
          </template>
        </el-table-column>

        <el-table-column prop="fileType" label="类型" width="150">
          <template #default="{ row }">
            <el-tag v-if="row.fileType?.includes('image')" type="success">
              {{ getFileTypeName(row.fileType, row.fileUrl) }}
            </el-tag>
            <el-tag v-else-if="row.fileType?.includes('video')" type="warning">
              {{ getFileTypeName(row.fileType, row.fileUrl) }}
            </el-tag>
            <el-tag v-else-if="row.fileType?.includes('zip') || row.fileType?.includes('compressed')" type="info">
              {{ getFileTypeName(row.fileType, row.fileUrl) }}
            </el-tag>
            <el-tag v-else>{{ getFileTypeName(row.fileType, row.fileUrl) }}</el-tag>
          </template>
        </el-table-column>

        <el-table-column prop="createTime" label="创建时间" width="180" />

        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="previewFile(row.fileUrl)" v-if="canPreview(row.fileUrl)">
              预览
            </el-button>
            <el-button link type="primary" @click="downloadFile(row.fileUrl)">
              下载
            </el-button>
            <el-button link type="primary" @click="copyUrl(row.fileUrl)">
              复制链接
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty
        v-if="!loading && fileList.length === 0"
        description="还没有文件，先去上传一个"
        :image-size="90"
      />

      <!-- 分页 -->
      <div class="pagination-section">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="loadFiles"
          @current-change="loadFiles"
        />
      </div>
    </el-card>

    <!-- 预览对话框 -->
    <el-dialog v-model="previewVisible" title="文件预览" width="80%">
      <div v-if="previewKind === 'image'" class="preview-image">
        <img :src="previewSafeUrl" alt="预览" style="max-width: 100%" />
      </div>
      <div v-else-if="previewKind === 'video'" class="preview-video">
        <video :src="previewSafeUrl" controls style="width: 100%"></video>
      </div>
      <div v-else-if="previewKind === 'pdf'" class="preview-pdf">
        <!-- sandbox 只放开同源脚本，避免内联文档拿到页面上下文 -->
        <iframe :src="previewSafeUrl" width="100%" height="600px" style="border: none" sandbox="allow-same-origin"></iframe>
      </div>
      <div v-else class="preview-other">
        <el-result icon="info" title="该文件类型不支持在线预览">
          <template #extra>
            <el-button type="primary" @click="downloadFile(previewUrl)">
              下载文件
            </el-button>
          </template>
        </el-result>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { VideoCamera, Document } from '@element-plus/icons-vue'
import { fileApi, type FileInfo } from '@/api/file'
import { copyText } from '@/utils/clipboard'
import {
  canPreview,
  fileKind,
  formatFileSize,
  getFileTypeName,
  isImage,
  isVideo,
  safeMediaUrl,
} from '@/utils/file'

const loading = ref(false)
const fileList = ref<FileInfo[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const previewVisible = ref(false)
const previewUrl = ref('')

// 预览地址统一走协议白名单，挡掉 javascript: / data: 之类的串
const previewSafeUrl = computed(() => safeMediaUrl(previewUrl.value))
const previewKind = computed(() => fileKind(previewUrl.value))

const filterForm = reactive({
  prefix: ''
})

// 加载文件列表
const loadFiles = async () => {
  loading.value = true
  try {
    const res = await fileApi.listFiles({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      prefix: filterForm.prefix || undefined
    })

    fileList.value = res.data?.list || []
    total.value = res.data?.total || 0
  } catch (error) {
    ElMessage.error('加载文件列表失败')
  } finally {
    loading.value = false
  }
}

// 重置筛选
const resetFilter = () => {
  filterForm.prefix = ''
  pageNum.value = 1
  loadFiles()
}

// 预览文件
const previewFile = (url: string) => {
  // 图片 / 视频 / PDF 走弹窗预览，其余类型直接下载
  if (canPreview(url)) {
    previewUrl.value = url
    previewVisible.value = true
    return
  }
  downloadFile(url)
}

// 下载文件（新标签页打开，且断开 opener）
const downloadFile = async (url: string) => {
  try {
    const blob = await fileApi.downloadSdk(url)
    const objectUrl = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = objectUrl
    link.download = fileList.value.find(file => file.fileUrl === url)?.fileName || 'sdk-download'
    link.click()
    window.setTimeout(() => URL.revokeObjectURL(objectUrl), 1000)
  } catch {
    ElMessage.error('下载失败，请重新登录后重试')
  }
}

// 复制链接
const copyUrl = async (url: string) => {
  const ok = await copyText(url)
  if (ok) ElMessage.success('链接已复制')
  else ElMessage.error('复制失败，请手动复制')
}

onMounted(() => {
  loadFiles()
})
</script>

<style scoped>
.file-manage-container {
  padding: 20px;
}

.manage-card {
  max-width: 1400px;
  margin: 0 auto;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.filter-section {
  margin-bottom: 20px;
}

.file-preview {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 60px;
}

.pagination-section {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}

.preview-image {
  text-align: center;
}

.preview-video {
  text-align: center;
}

.preview-pdf {
  width: 100%;
  height: 600px;
}

.preview-other {
  padding: 40px 0;
}
</style>
