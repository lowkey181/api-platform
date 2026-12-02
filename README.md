# API 开放平台 / 接口网关系统

一个面向开发者学习与二次开发的 API 开放平台，涵盖接口发布、权限管理、签名鉴权、分布式限流、计费充值、调用日志、网关动态配置和 Agent 工具调用。

项目使用 Spring Cloud Gateway 作为统一入口，后端业务由 `api-admin` 与 `api-service` 承担，前端基于 Vue 3，Agent 基于 FastAPI。支付默认接入支付宝沙箱，不产生真实资金流。

## 功能概览

- **接口管理**：接口发布、审核、参数管理、套餐与有效期管理、接口上下架。
- **用户与权限**：JWT 登录、角色权限、开发者应用管理、`accessKey` / `secretKey` 管理。
- **网关安全**：HMAC-SHA256 验签、时间戳校验、Redis nonce 防重放、IP / AK 黑名单。
- **流量治理**：Lua 分布式限流、Resilience4j 熔断、出站地址与端口白名单、响应体大小限制。
- **计费与订单**：支付宝沙箱下单、异步回调验签、订单查询、退款、额度发放与幂等控制。
- **日志与审计**：RabbitMQ 异步调用日志、接口统计、管理员操作审计、Actuator / Prometheus 指标。
- **动态配置**：管理端将网关限流、出网、鉴权配置发布到 Nacos，网关支持热更新。
- **Agent 能力**：工具调用、流式响应、任务审批、执行超时与工具结果截断。
- **多语言 SDK**：提供 Java、JavaScript、Python 三个 SDK，自动生成网关签名请求头。

## 系统架构

```mermaid
flowchart LR
    U[用户 / 开发者] --> W[Vue 前端]
    W -->|管理请求 /api| A[api-admin]
    SDK[Java / JS / Python SDK] --> G[api-gateway]

    G -->|权限与额度校验| A
    G -->|内部接口路由| S[api-service]
    G -->|受控出站| EXT[第三方 API]

    G -->|调用日志| MQ[RabbitMQ]
    MQ -->|异步消费| A

    A --> DB[(MySQL)]
    A --> R[(Redis)]
    A --> F[MinIO ]
    A -->|发布动态配置| N[Nacos]
    N -->|配置热更新| G

    AG[api-agent] -->|内部令牌| G
    AG -->|身份与业务查询| A
```

一次公开接口调用的大致流程：

1. SDK 生成 `accessKey`、`timestamp`、`nonce`、`sign` 请求头。
2. 网关校验黑名单、时间戳、nonce 和签名。
3. 网关调用 `api-admin` 校验应用状态、接口权限与额度。
4. 网关转发到内部服务或通过出网防护访问第三方接口。
5. 调用日志写入 RabbitMQ，由 `api-admin` 异步落库。
6. 管理端修改网关配置后发布到 Nacos，网关刷新生效。

## 模块与端口

| 模块 | 默认端口 | 说明 |
| --- | --- | --- |
| `api-admin` | 9002 | 认证、用户、接口、订单、退款、日志消费、审计、Nacos 配置发布 |
| `api-gateway` | 8090 | 统一入口，负责验签、限流、熔断、路由、出网防护和日志生产 |
| `api-service` | 9003 | 示例业务服务，提供天气、猫咪事实、随机图片等免费 API |
| `api-web-vue` | 3000 | 用户端与管理端前端 |
| `api-agent` | 9100 | FastAPI Agent 服务，提供会话、工具调用、任务审批和流式接口 |
| `sdk-java` | - | Java 17 SDK |
| `sdk-javascript` | - | Node.js 18+ SDK |
| `sdk-python` | - | Python SDK |
| `demo` / `api-demo01` | - | Java 接入示例 |

## 技术栈

| 维度 | 技术选型 |
| --- | --- |
| 语言与运行时 | Java 17、Spring Boot 3.5、Spring Cloud 2025、Node.js 18+、Python 3 |
| 网关 | Spring Cloud Gateway WebFlux、Resilience4j |
| 认证与安全 | Spring Security、JWT、HMAC-SHA256、Redis nonce |
| 数据与缓存 | MySQL 8、MyBatis-Plus、Redis |
| 消息与注册配置 | RabbitMQ、Nacos |
| 文件存储 | MinIO |
| 支付 | Alipay SDK（默认沙箱） |
| 前端 | Vue 3、TypeScript、Vite、Element Plus、Pinia、Vue Router |
| Agent | FastAPI、Uvicorn、httpx、Pydantic |
| 测试与质量 | JUnit 5、Testcontainers、WireMock、JaCoCo、gitleaks |

## 项目结构

```text
api/
├── api-admin/          # 管理后台与业务中台
├── api-gateway/        # 统一网关
├── api-service/        # 示例 API 提供方
├── api-agent/          # Python Agent 服务
├── api-web-vue/        # Vue 前端
├── sdk-java/           # Java SDK
├── sdk-javascript/     # JavaScript SDK
├── sdk-python/         # Python SDK
├── api-demo01/         # Spring Boot 接入示例
├── .env.example        # 环境变量模板
├── .gitleaks.toml      # 密钥扫描规则
└── docker-compose.yml  # 中间件与后端服务编排
```

## 快速开始

### 1. 环境准备

- JDK 17+
- Maven 3.9+
- Docker Desktop / Docker Compose
- Node.js 18+
- Python 3.10+（仅 Agent 需要）
- MySQL 8 

### 2. 准备环境变量

在项目根目录执行：

```bash
cp .env.example .env
```

Windows PowerShell：

```powershell
Copy-Item .env.example .env
```

至少填写以下变量：

```dotenv
JWT_SECRET=请替换为至少32位的随机字符串
API_INTERNAL_TOKEN=请替换为网关与Agent共用的内部令牌
DB_PASSWORD=本地MySQL密码
```

`.env` 已被 `.gitignore` 忽略，不要提交。支付、邮件、MinIO 和 Agent 模型配置按需填写，完整说明见 [.env.example](.env.example)。

### 3. 启动基础中间件

```bash
docker compose up -d mysql redis rabbitmq minio nacos
```

默认端口：

- MySQL：`3306`
- Redis：`6379`
- RabbitMQ：`5672`，管理台 `15672`
- MinIO：API `9000`，控制台 `9001`
- Nacos：控制台 `8848`

本地默认账号：

- RabbitMQ：`guest / guest`
- MinIO：`minioadmin / minioadmin`

### 4. 初始化数据库

Docker Compose 只会创建 `api_platform` 数据库，不会自动建表。新环境按顺序执行：

```bash
mysql -h 127.0.0.1 -P 3306 -uroot -p api_platform < api-admin/src/main/resources/sql/V20261016__baseline_schema.sql
mysql -h 127.0.0.1 -P 3306 -uroot -p api_platform < api-admin/src/main/resources/sql/V20261124__classify_sdk_file_center.sql
```

可选初始化：

```bash
# 免费 API 示例数据
mysql -h 127.0.0.1 -P 3306 -uroot -p api_platform < api-admin/src/main/resources/sql/seed_free_api.sql

# 使用 Agent 时执行
mysql -h 127.0.0.1 -P 3306 -uroot -p api_platform < api-admin/src/main/resources/sql/agent_task_mysql.sql
```

已有环境不要重新执行基线脚本，只应用尚未执行过的增量 SQL。项目使用手动 SQL 迁移，未集成 Flyway / Liquibase 自动执行。

注册第一个用户后，可通过数据库提升为管理员：

```sql
UPDATE `user` SET role = 'ADMIN' WHERE username = 'your_username';
```

### 5. 启动后端服务

每个 Maven 模块都是独立工程，仓库没有父 POM。分别启动：

```bash
mvn -f api-admin/pom.xml spring-boot:run
mvn -f api-service/pom.xml spring-boot:run
mvn -f api-gateway/pom.xml spring-boot:run
```

启动前确认 Nacos、MySQL、Redis、RabbitMQ、MinIO 已就绪。`api-admin` 默认不导入 Nacos 配置，只负责发布；`api-gateway` 会从 Nacos 读取 `api-gateway.yaml`，配置不存在时使用本地默认值。

### 6. 启动前端

```bash
cd api-web-vue
npm install
cp .env.example .env.local
npm run dev
```

访问：

- 前端：`http://localhost:3000`
- 管理端 API 文档：`http://localhost:9002/doc.html`
- 管理端健康检查：`http://localhost:9002/actuator/health`
- 网关健康检查：`http://localhost:8090/actuator/health`

前端开发代理默认将 `/api` 转发到 `api-admin:9002`，将 `/agent` 转发到 `api-agent:9100`。需要在前端展示直连网关地址时，设置 `VITE_GATEWAY_BASE=http://localhost:8090`。

### 7. 启动 Agent

```bash
cd api-agent
python -m venv .venv
```

Windows：

```powershell
.venv\Scripts\activate
pip install -r requirements.txt
Copy-Item .env.example .env
python -m uvicorn app.main:app --reload --port 9100
```

Linux / macOS：

```bash
source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env
python -m uvicorn app.main:app --reload --port 9100
```

Windows 也可创建虚拟环境后直接运行 `start.bat`。Agent 的 `AGENT_INTERNAL_TOKEN` 必须与后端的 `API_INTERNAL_TOKEN` 一致，并配置可用的模型 API Key 与任务数据库。

健康检查：`http://localhost:9100/health`

## Docker Compose 部署

完成 `.env` 配置和数据库初始化后，可一键构建并启动后端服务：

```bash
docker compose up -d --build
```

查看状态与日志：

```bash
docker compose ps
docker compose logs -f api-admin api-gateway api-service
```

注意：

- Compose 未包含 `api-web-vue` 和 `api-agent`，需单独部署。
- 容器内使用 `docker` profile，对应配置为：
  - `api-admin/src/main/resources/application-docker.yaml`
  - `api-gateway/src/main/resources/application-docker.yaml`
- `JWT_SECRET` 和 `API_INTERNAL_TOKEN` 为必填变量，未设置时 Compose 会直接报错。
- 当前端口仅绑定本机。生产部署时必须通过反向代理开放网关，并限制中间件端口的访问范围。


### 常用环境变量

| 变量 | 说明 |
| --- | --- |
| `JWT_SECRET` | JWT 签名密钥，至少 32 位 |
| `API_INTERNAL_TOKEN` | 网关、管理端、Agent 之间的内部调用令牌 |
| `DB_USERNAME` / `DB_PASSWORD` | MySQL 账号密码 |
| `NACOS_ADDR` / `NACOS_NAMESPACE` | Nacos 地址与命名空间 |
| `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY` | MinIO 访问凭证 |
| `ALIPAY_APP_ID` | 支付宝沙箱应用 ID |
| `ALIPAY_MERCHANT_PRIVATE_KEY` | 支付宝沙箱应用私钥 |
| `ALIPAY_PUBLIC_KEY` | 支付宝沙箱平台公钥，用于回调验签 |
| `ALIPAY_NOTIFY_URL` | 公网可达的异步回调地址 |
| `MAIL_HOST` / `MAIL_USERNAME` / `MAIL_PASSWORD` | 邮箱验证码 SMTP 配置 |
| `AGENT_INTERNAL_TOKEN` | Agent 调用网关时使用，需与 `API_INTERNAL_TOKEN` 一致 |
| `MODEL_API_KEY` | Agent 模型服务密钥 |

所有密钥只能通过环境变量、本地忽略配置或密钥管理服务注入，禁止写回仓库。

## 签名与 SDK

通过网关的公开接口需要携带以下请求头：

| 请求头 | 说明 |
| --- | --- |
| `accessKey` | 开发者应用公钥 |
| `timestamp` | 当前毫秒级时间戳，默认允许前后 5 分钟 |
| `nonce` | 随机字符串，Redis 默认保留 5 分钟防重放 |
| `sign` | HMAC-SHA256 小写十六进制签名 |

签名原文按参数名排序后拼接：

```text
accessKey=...&nonce=...&timestamp=...
```

使用 `secretKey` 作为密钥、UTF-8 编码进行 HMAC-SHA256 计算。SDK 已封装该过程，不建议手工拼接。

- Java：见 [sdk-java](sdk-java/README.md)
- JavaScript：见 [sdk-javascript](sdk-javascript/README.md)
- Python：见 [sdk-python](sdk-python/README.md)

Python 示例：

```python
import os
from api_platform import ApiClient

client = ApiClient(
    access_key=os.environ["API_ACCESS_KEY"],
    secret_key=os.environ["API_SECRET_KEY"],
    base_url=os.environ["API_BASE_URL"],
)

print(client.get("/api/free-api/dog"))
```

`Secret Key` 只能保存在服务端环境变量或密钥管理服务中，不能放入浏览器前端。

## 构建与测试

### 后端

```bash
mvn -f api-admin/pom.xml clean package
mvn -f api-gateway/pom.xml clean package
mvn -f api-service/pom.xml clean package
```

运行单元测试与覆盖率门禁：

```bash
mvn -f api-admin/pom.xml verify -Pcoverage -Dtest='!*IntegrationTest'
mvn -f api-gateway/pom.xml verify -Pcoverage
```

运行需要 Docker 的集成测试：

```bash
mvn -f api-admin/pom.xml test -Dtest=ApiAdminIntegrationTest
```

### 前端

```bash
cd api-web-vue
npm run build
```

### Agent

```bash
cd api-agent
python -m unittest discover -s tests -v
```


## 常见问题

### 网关启动报 `dataId must be specified`

确认 Nacos 地址正确，且网关配置导入为 `optional:nacos:api-gateway.yaml`。`api-admin` 只发布配置，不拉取 Nacos 配置，这是当前设计。

### 管理端可以启动，但网关配置不生效

检查 Nacos 的 Group、命名空间和 dataId 是否为 `api-gateway.yaml`，并确认管理端与网关连接的是同一个 Nacos 环境。

### Agent 调用网关返回 403

确认 `AGENT_INTERNAL_TOKEN` 与 `API_INTERNAL_TOKEN` 完全一致，且请求携带 `X-Internal-Token`。

### 支付成功但额度未到账

检查 `ALIPAY_NOTIFY_URL` 是否公网可达、支付宝公钥是否正确，以及回调是否成功写入订单与额度记录。本地回调地址不能使用 `localhost`。

### 前端接口请求 404

开发环境确认 `api-admin` 已启动在 `9002`，前端代理配置未修改；需要展示网关调用地址时再配置 `VITE_GATEWAY_BASE`。

---

本项目持续更新中，欢迎通过 Issue 或 Pull Request 反馈问题。
