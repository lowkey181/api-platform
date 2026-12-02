import { formatFileSize as formatSize, safeHttpUrl } from '@/utils/format'

export type FileKind = 'image' | 'video' | 'pdf' | 'other'

const IMAGE_EXT = ['.jpg', '.jpeg', '.png', '.gif', '.webp', '.bmp', '.svg']
const VIDEO_EXT = ['.mp4', '.avi', '.mov', '.wmv', '.flv', '.webm']
const PDF_EXT = ['.pdf', '.docx', '.doc', '.xls', '.xlsx', '.ppt', '.pptx', '.txt']

/** 取 URL 中去掉查询串后的小写路径，避免 ?x=1.png 被误判成图片。 */
const pathOf = (url?: string | null): string => {
  if (!url) return ''
  const [path = ''] = String(url).split(/[?#]/)
  return path.toLowerCase()
}

const hasExt = (url: string | undefined | null, exts: string[]) => {
  const path = pathOf(url)
  return !!path && exts.some((ext) => path.endsWith(ext))
}

export const isImage = (url?: string | null) => hasExt(url, IMAGE_EXT)
export const isVideo = (url?: string | null) => hasExt(url, VIDEO_EXT)
export const isPdf = (url?: string | null) => hasExt(url, ['.pdf'])
/** 可用 iframe 内联预览的文档（PDF 为主，受浏览器支持限制）。 */
export const isInlineDocument = (url?: string | null) => hasExt(url, ['.pdf', '.txt'])

export function fileKind(url?: string | null): FileKind {
  if (isImage(url)) return 'image'
  if (isVideo(url)) return 'video'
  if (isPdf(url)) return 'pdf'
  return 'other'
}

/** 是否提供「预览」入口：图片 / 视频 / 可内联文档。 */
export const canPreview = (url?: string | null) => {
  const kind = fileKind(url)
  return kind === 'image' || kind === 'video' || isInlineDocument(url)
}

/** 校验媒体地址，仅允许 HTTP(S) 或站内路径。 */
export const safeMediaUrl = (url?: string | null) => safeHttpUrl(url)

export { formatSize as formatFileSize }
export { PDF_EXT }

/** 展示用的类型名：优先看 MIME，其次回退到扩展名。 */
export function getFileTypeName(fileType?: string | null, url?: string | null): string {
  if (fileType) {
    const mime = String(fileType).toLowerCase()
    if (mime.includes('image')) return '图片'
    if (mime.includes('video')) return '视频'
    if (mime.includes('audio')) return '音频'
    if (mime.includes('zip') || mime.includes('compressed') || mime.includes('rar')) return '压缩包'
    if (mime.includes('pdf')) return 'PDF'
    if (mime.includes('word') || mime.includes('docx') || mime.includes('doc')) return 'Word'
    if (mime.includes('sheet') || mime.includes('excel') || mime.includes('xls')) return 'Excel'
    if (mime.includes('presentation') || mime.includes('ppt')) return 'PPT'
    if (mime.includes('text')) return '文本'
    const [main = '其他'] = mime.split('/')
    return main
  }

  const path = pathOf(url)
  const ext = path.includes('.') ? path.slice(path.lastIndexOf('.') + 1) : ''
  if (!ext) return '其他'
  return ext.toUpperCase()
}

/** 以新标签页打开下载链接，并断开 window.opener（防反向标签页钓鱼）。 */
export function openFile(url?: string | null) {
  const safe = safeHttpUrl(url)
  if (!safe) return false
  const win = window.open(safe, '_blank', 'noopener,noreferrer')
  return !!win
}
