import axios from 'axios'
import type { AxiosInstance, AxiosRequestConfig, AxiosResponse } from 'axios'
import { ElMessage } from 'element-plus'
import router from '@/router'
import { useUserStore } from '@/store/user'

// 定义接口返回数据类型
export interface Result<T = any> {
  code: number
  msg: string
  data: T
}

const service: AxiosInstance = axios.create({
  baseURL: '/api', // 已经在 vite.config.ts 配置了 proxy
  timeout: 10000,
})

// 响应拦截器返回 API 响应体，因此在此声明实际的请求客户端类型。
type RequestClient = {
  <T = any>(config: AxiosRequestConfig): Promise<T>
  get<T = any>(url: string, config?: AxiosRequestConfig): Promise<T>
  post<T = any>(url: string, data?: any, config?: AxiosRequestConfig): Promise<T>
  put<T = any>(url: string, data?: any, config?: AxiosRequestConfig): Promise<T>
  delete<T = any>(url: string, data?: any, config?: AxiosRequestConfig): Promise<T>
  patch<T = any>(url: string, data?: any, config?: AxiosRequestConfig): Promise<T>
}

/** 合并短时间内重复出现的错误提示。 */
const recentErrors = new Map<string, number>()
const shouldNotify = (message: string) => {
  const now = Date.now()
  const last = recentErrors.get(message) || 0
  if (now - last < 1500) return false
  recentErrors.set(message, now)
  return true
}

const notifyError = (message: string) => {
  if (!message) return
  if (shouldNotify(message)) ElMessage.error(message)
}

// 请求拦截器。
service.interceptors.request.use(
  (config) => {
    const token = localStorage.getItem('token')
    if (token) {
      config.headers['Authorization'] = `Bearer ${token}`
    }

    // 网关验签头由服务端生成，不在通用请求拦截器中添加。

    return config
  },
  (error) => {
    return Promise.reject(error)
  }
)

/** 清除登录状态并跳转到登录页。 */
const handleUnauthorized = () => {
  const userStore = useUserStore()
  const currentPath = router.currentRoute.value.fullPath
  userStore.logout()
  if (router.currentRoute.value.name !== 'Login') {
    router.replace({ name: 'Login', query: currentPath && currentPath !== '/login' ? { redirect: currentPath } : {} })
  }
}

// 响应拦截器。
service.interceptors.response.use(
  (response: AxiosResponse<Result>): any => {
    if (response.config.responseType === 'blob' || response.config.responseType === 'arraybuffer') {
      return response.data
    }
    const res = response.data
    // 业务状态码非 200 时按错误处理。
    if (res.code !== 200) {
      notifyError(res.msg || 'Error')

      // 401: 未登录或 Token 过期
      if (res.code === 401) {
        handleUnauthorized()
      }
      return Promise.reject(new Error(res.msg || 'Error'))
    } else {
      return res
    }
  },
  (error) => {
    // 主动取消的请求不需要提示
    if (axios.isCancel(error)) return Promise.reject(error)

    if (error?.response?.status === 401) {
      notifyError('登录已过期，请重新登录')
      handleUnauthorized()
      return Promise.reject(error)
    }

    let message = '网络错误'
    if (error?.code === 'ECONNABORTED' || String(error?.message || '').includes('timeout')) {
      message = '请求超时，请稍后重试'
    } else if (error?.response?.status) {
      const status = error.response.status
      if (status === 403) message = '没有权限执行该操作'
      else if (status === 404) message = '请求的资源不存在'
      else if (status >= 500) message = `服务端异常（${status}）`
      else message = `请求失败（${status}）`

      // 优先显示服务端返回的业务错误信息。
      const body = error?.response?.data
      const serverMsg = typeof body === 'object' && body !== null ? String(body.msg || '').trim() : ''
      if (serverMsg) message = serverMsg
    } else if (error?.message) {
      message = error.message
    }
    notifyError(message)
    return Promise.reject(error)
  }
)

export default service as unknown as RequestClient
