<template>
  <div class="home">
    <el-row :gutter="20" class="hero">
      <el-col :xs="24" :lg="14">
        <p class="hero-kicker">API 开放平台</p>
        <h1 class="hero-title">从发现接口，到第一次 200 响应</h1>
        <p class="hero-desc prose">
          在市场里找到需要的接口，用你的 accessKey 在线测试一次，
          复制 SDK 代码上线。网关会校验签名、限流和计费，你只管调通业务。
        </p>
        <div class="hero-actions">
          <el-button type="primary" size="large" @click="router.push('/user/api-market')">
            浏览 API 市场
          </el-button>
          <el-button size="large" @click="router.push('/user/my-apps')">
            管理我的应用
          </el-button>
        </div>
        <dl class="hero-facts">
          <div>
            <dt>验签</dt>
            <dd class="mono">HMAC-SHA256</dd>
          </div>
          <div>
            <dt>防重放</dt>
            <dd class="mono">nonce + 5min</dd>
          </div>
          <div>
            <dt>网关</dt>
            <dd class="mono">{{ gatewayHost }} /api</dd>
          </div>
        </dl>
      </el-col>

      <el-col :xs="24" :lg="10">
        <div class="request-strip hero-strip" aria-label="一次真实的网关调用示例">
          <div class="request-strip__row strip-top">
            <span class="method-pill is-post">POST</span>
            <span class="request-strip__url">/api/weather/query</span>
            <span class="request-strip__meta">200 · 42ms</span>
          </div>
          <div class="strip-headers">
            <div><span>accessKey</span><code>ak_7f3…9d</code></div>
            <div><span>timestamp</span><code>13位毫秒时间戳</code></div>
            <div><span>nonce</span><code>8位随机串</code></div>
            <div><span>sign</span><code>HMAC-SHA256</code></div>
          </div>
          <div class="strip-foot">
            <span>后端代签代发，在接口详情页可以直接发送请求</span>
            <el-button text type="primary" class="strip-link" @click="router.push('/user/api-market')">
              去测试
            </el-button>
          </div>
        </div>
      </el-col>
    </el-row>

    <section class="steps" aria-label="接入步骤">
      <article class="step">
        <h2>发现</h2>
        <p>按分类和关键词找接口，看方法、路径和套餐价格。</p>
        <el-button text type="primary" @click="router.push('/user/api-market')">打开市场</el-button>
      </article>
      <article class="step">
        <h2>验证</h2>
        <p>创建应用拿到密钥，在详情页发送一次真实请求。</p>
        <el-button text type="primary" @click="router.push('/user/my-apps')">创建应用</el-button>
      </article>
      <article class="step">
        <h2>上线</h2>
        <p>复制 cURL / Java / Python / JS 示例，把调用接到业务里。</p>
        <el-button text type="primary" @click="router.push('/user/my-interfaces')">查看已购接口</el-button>
      </article>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'

const router = useRouter()

// 不再硬编码 8090：默认跟随站点 origin，本地联调可用 VITE_GATEWAY_BASE 覆盖
const gatewayHost = computed(() => {
  const base = (import.meta.env.VITE_GATEWAY_BASE as string | undefined) || window.location.origin
  try {
    return new URL(base).host
  } catch {
    return window.location.host
  }
})
</script>

<style scoped>
.home {
  max-width: 1200px;
  margin: 0 auto;
}

.hero {
  align-items: stretch;
}

.hero-kicker {
  margin: 6px 0 10px;
  font-size: 13px;
  font-weight: 600;
  color: var(--signal-ink);
}

.hero-title {
  margin: 0;
  font-family: var(--font-display);
  font-weight: 640;
  font-size: 36px;
  line-height: 1.15;
  letter-spacing: -0.015em;
  text-wrap: balance;
  color: var(--ink);
}

.hero-desc {
  margin: 14px 0 0;
  color: var(--muted);
  font-size: 15px;
  line-height: 1.7;
}

.hero-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 22px;
}

.hero-facts {
  display: flex;
  flex-wrap: wrap;
  gap: 20px;
  margin: 26px 0 0;
  padding: 14px 0 0;
  border-top: 1px solid var(--line);
}
.hero-facts > div {
  display: grid;
  gap: 2px;
}
.hero-facts dt {
  font-size: 12px;
  color: var(--faint);
}
.hero-facts dd {
  margin: 0;
  font-size: 13px;
  color: var(--ink);
}

.hero-strip {
  height: 100%;
  padding: 18px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  animation: strip-in 480ms ease-out both;
}
.strip-top {
  padding-bottom: 14px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
}
.strip-headers {
  display: grid;
  gap: 10px;
}
.strip-headers > div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 12px;
}
.strip-headers span {
  color: var(--instrument-muted);
}
.strip-headers code {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--instrument-ink);
  background: rgba(255, 255, 255, 0.08);
  padding: 3px 8px;
  border-radius: 6px;
  max-width: 60%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.strip-foot {
  margin-top: auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-top: 14px;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
  font-family: var(--font-body);
  font-size: 12px;
  color: var(--instrument-muted);
}
.strip-link {
  color: #7dd3d8;
  padding: 0;
}

.steps {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 0;
  margin-top: 28px;
  background: var(--paper);
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  overflow: hidden;
}
.step {
  padding: 22px 22px 18px;
  text-align: left;
}
.step + .step {
  border-left: 1px solid var(--line);
}
.step h2 {
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 700;
}
.step p {
  margin: 0 0 10px;
  font-size: 13px;
  line-height: 1.65;
  color: var(--muted);
  max-width: 38ch;
}
.step :deep(.el-button) {
  padding-left: 0;
}

@keyframes strip-in {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@media (max-width: 1024px) {
  .hero-title {
    font-size: 30px;
  }
  .hero-strip {
    margin-top: 20px;
  }
  .steps {
    grid-template-columns: 1fr;
  }
  .step + .step {
    border-left: 0;
    border-top: 1px solid var(--line);
  }
}
</style>
