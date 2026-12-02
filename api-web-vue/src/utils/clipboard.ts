/**
 * 剪贴板工具。
 *
 * navigator.clipboard 只在安全上下文（https / localhost）可用，
 * 直接调用并在 catch 里吞掉错误会让「复制失败」也被提示成成功。
 * 这里统一返回布尔结果，并给出 execCommand 兜底，调用方按结果提示。
 */
export async function copyText(text: string): Promise<boolean> {
  if (!text) return false

  if (navigator.clipboard?.writeText && window.isSecureContext) {
    try {
      await navigator.clipboard.writeText(text)
      return true
    } catch {
      // 继续走兜底方案
    }
  }

  return fallbackCopy(text)
}

function fallbackCopy(text: string): boolean {
  try {
    const textarea = document.createElement('textarea')
    textarea.value = text
    // 放到视口外但保持在文档流内，避免部分浏览器不触发复制
    textarea.style.position = 'fixed'
    textarea.style.top = '-9999px'
    textarea.style.opacity = '0'
    textarea.setAttribute('readonly', '')
    document.body.appendChild(textarea)
    textarea.select()
    textarea.setSelectionRange(0, text.length)
    const ok = document.execCommand('copy')
    document.body.removeChild(textarea)
    return ok
  } catch {
    return false
  }
}
