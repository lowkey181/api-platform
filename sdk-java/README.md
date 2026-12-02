# api-platform-client

Java 17 Maven SDK，自动生成网关所需签名请求头。

```xml
<dependency>
  <groupId>com.api.platform</groupId>
  <artifactId>api-platform-client</artifactId>
  <version>0.1.0</version>
</dependency>
```

```java
ApiClient client = new ApiClient(
    System.getenv("API_ACCESS_KEY"),
    System.getenv("API_SECRET_KEY"),
    System.getenv("API_BASE_URL")
);
var response = client.get("/api/dog/random");
System.out.println(response.body());
```

签名原文会按参数名排序为 `accessKey=...&nonce=...&timestamp=...`，再使用 Secret Key 做 HMAC-SHA256。Secret Key 只能保存在后端环境变量或密钥管理服务中。

`API_BASE_URL` 应传网关的 HTTP(S) 根地址。超时可通过第四个构造参数设置，默认 30 秒。SDK 不自动重试，避免对有副作用的 POST 请求重复扣费或执行。非 2xx 响应会抛出 `ApiPlatformException`，可通过 `getStatusCode()` 和 `getResponseBody()` 读取状态码与响应体；网络错误的状态码为 `0`。
