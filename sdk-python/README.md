# api-platform-client

Python 3.9+ SDK。SDK 自动生成 `timestamp`、`nonce` 和 HMAC-SHA256 `sign` 请求头。

## 安装

```bash
pip install api-platform-client
```

开发或本地复制使用：

```bash
pip install -e ./sdk-python
```

## 使用

```python
import os
from api_platform import ApiClient, ApiPlatformError

client = ApiClient(
    access_key=os.environ["API_ACCESS_KEY"],
    secret_key=os.environ["API_SECRET_KEY"],
    base_url=os.environ["API_BASE_URL"],
)

try:
    result = client.get("/api/free-api/dog")
    print(result)
except ApiPlatformError as error:
    print(error.status_code, error.response, error)
```

POST 示例：

```python
result = client.post("/api/your-interface", json={"name": "demo"})
```

Secret Key 只能放在自己的后端环境变量或密钥管理服务中，不能放进浏览器前端。

`base_url` 应传网关的 HTTP(S) 根地址；`timeout` 单位为秒，默认 30 秒。SDK 不自动重试，避免对有副作用的 POST 请求重复扣费或执行。HTTP 错误会抛出 `ApiPlatformError`，可读取 `status_code`、`response`；网络错误的 `status_code` 为 `None`。
