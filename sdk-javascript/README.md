# @api-platform/client

Node.js 18+ SDK。Secret Key 只能放在自己的后端环境变量中，不能打包到浏览器前端。

```bash
npm install @api-platform/client
```

```js
import ApiClient from '@api-platform/client'

const client = new ApiClient({
  accessKey: process.env.API_ACCESS_KEY,
  secretKey: process.env.API_SECRET_KEY,
  baseUrl: process.env.API_BASE_URL, // 例如 https://api.example.com
})

const result = await client.get('/api/dog/random')
console.log(result)
```

`get/post/put/delete` 会自动按网关规则生成 `timestamp`、`nonce` 和 HMAC-SHA256 `sign` 请求头。

`baseUrl` 应传网关的 HTTP(S) 根地址。请求路径可以是 `/api/...`，但不能传入其他域名；SDK 会拒绝跨域目标，避免误把认证请求头发送到第三方。超时以毫秒为单位，默认 30 秒。SDK 不自动重试，避免对有副作用的 POST 请求重复扣费或重复执行。

错误处理：非 2xx 响应会抛出 `ApiPlatformError`，可读取 `statusCode`（HTTP 状态码）、`body`（服务端响应）；网络错误和超时也会抛出同一类型，`statusCode` 为 `undefined`。
