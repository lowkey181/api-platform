import { createHmac, randomUUID } from 'node:crypto'

export class ApiPlatformError extends Error {
  constructor(message, status, body) {
    super(message)
    this.name = 'ApiPlatformError'
    this.status = status
    this.statusCode = status
    this.body = body
  }
}

export class ApiClient {
  constructor({ accessKey, secretKey, baseUrl, timeout = 30000, fetchImpl = globalThis.fetch }) {
    if (!accessKey || !secretKey || !baseUrl) throw new TypeError('accessKey、secretKey 和 baseUrl 不能为空')
    if (!Number.isFinite(timeout) || timeout <= 0) throw new TypeError('timeout 必须是大于 0 的毫秒数')
    if (typeof fetchImpl !== 'function') throw new TypeError('当前 Node.js 不支持 fetch，请使用 Node.js 18+ 或传入 fetchImpl')
    const parsedBase = new URL(baseUrl)
    if (!['http:', 'https:'].includes(parsedBase.protocol) || parsedBase.username || parsedBase.password) {
      throw new TypeError('baseUrl 必须是无用户信息的 HTTP(S) 地址')
    }
    this.accessKey = accessKey
    this.secretKey = secretKey
    this.baseUrl = baseUrl.replace(/\/$/, '')
    this.timeout = timeout
    this.fetchImpl = fetchImpl
  }

  createHeaders() {
    const timestamp = String(Date.now())
    const nonce = randomUUID().replaceAll('-', '').slice(0, 16)
    const canonical = `accessKey=${this.accessKey}&nonce=${nonce}&timestamp=${timestamp}`
    const sign = createHmac('sha256', this.secretKey)
      .update(canonical)
      .digest('hex')
    return { accessKey: this.accessKey, timestamp, nonce, sign }
  }

  async request(path, { method = 'GET', query, body, headers = {} } = {}) {
    const url = new URL(path, `${this.baseUrl}/`)
    if (url.origin !== new URL(this.baseUrl).origin) {
      throw new TypeError('请求路径必须与 baseUrl 属于同一来源')
    }
    for (const [key, value] of Object.entries(query || {})) {
      if (value !== undefined && value !== null) url.searchParams.set(key, String(value))
    }
    const controller = new AbortController()
    const timer = setTimeout(() => controller.abort(), this.timeout)
    try {
      const requestHeaders = { ...this.createHeaders(), ...headers }
      const request = { method, headers: requestHeaders, signal: controller.signal }
      if (body !== undefined && body !== null) {
        requestHeaders['Content-Type'] = requestHeaders['Content-Type'] || 'application/json'
        request.body = typeof body === 'string' ? body : JSON.stringify(body)
      }
      const response = await this.fetchImpl(url, request)
      const text = await response.text()
      let data
      try { data = text ? JSON.parse(text) : null } catch { data = text }
      if (!response.ok) throw new ApiPlatformError(data?.msg || data?.message || `API 请求失败 (${response.status})`, response.status, data)
      return data
    } catch (error) {
      if (error.name === 'AbortError') throw new ApiPlatformError(`API 请求超时（${this.timeout}ms）`)
      if (error instanceof ApiPlatformError || error instanceof TypeError && error.message.includes('请求路径')) throw error
      throw new ApiPlatformError(`API 网络请求失败：${error.message || '网络不可用'}`)
    } finally { clearTimeout(timer) }
  }

  get(path, query) { return this.request(path, { method: 'GET', query }) }
  post(path, body) { return this.request(path, { method: 'POST', body }) }
  put(path, body) { return this.request(path, { method: 'PUT', body }) }
  delete(path, query) { return this.request(path, { method: 'DELETE', query }) }
}

export default ApiClient
