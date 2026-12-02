import type { FormInstance } from 'element-plus'

/**
 * 把 Element Plus 的表单校验转成 Promise。
 *
 * 常见写法是 `await formRef.validate(async (valid) => { ...请求... })`，
 * 但 validate 的回调是同步判定的：回调里再 await 请求，外层 Promise 早已 resolve，
 * 于是 finally 会在请求还没回来时就把 loading 置回 false，
 * 按钮重新可点，用户连点就会重复提交。
 *
 * 正确做法：只 await 校验本身，拿到布尔结果后再发请求。
 */
export async function validateForm(form?: FormInstance | null): Promise<boolean> {
  if (!form) return false
  try {
    await form.validate()
    return true
  } catch {
    // 校验失败的提示由 el-form-item 自己展示，这里不重复弹窗
    return false
  }
}
