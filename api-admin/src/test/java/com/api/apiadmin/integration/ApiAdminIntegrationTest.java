package com.api.apiadmin.integration;

import com.api.apiadmin.config.AlipayTemplate;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.Blacklist;
import com.api.apiadmin.entity.OrderInfo;
import com.api.apiadmin.service.BlacklistService;
import com.api.apiadmin.service.file.MinioFileStorageService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.configureFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 使用 Testcontainers 验证 api-admin 与 MySQL、Redis、RabbitMQ 的集成行为。
 * MinIO 由 mock 替代；支付宝支付表单和出站 HTTP 请求由本地 WireMock 验证。
 * 运行需要 Docker，命令：{@code mvn test -Dtest=ApiAdminIntegrationTest}。
 */
@SpringBootTest
@Testcontainers
@TestPropertySource(properties = {
        // 关掉 Nacos 服务发现，集成测试不连注册中心
        "spring.cloud.nacos.discovery.enabled=false",
        // 在 Testcontainers MySQL 启动后，自动执行建表脚本
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:integration-schema.sql",
        // 把支付宝网关地址指到本地 WireMock（端口固定，避免和 @DynamicPropertySource 的启动顺序打架）
        "alipay.gatewayUrl=http://localhost:18099/gateway.do",
        // 关掉 RabbitMQ 监听器自动启动：LogConsumer / LogDlqConsumer 在上下文关闭时会反复重连
        // 已被拆除的 RabbitMQ 容器，刷一堆 ConnectException。本测试不消费消息，关掉它避免噪音。
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
        // 关掉 Redis 关闭清理：RedisCleanupConfig 在 ContextClosedEvent 里同步调 keys()，
        // 此时 Redis 连接处于关闭流程中，会阻塞到 Lettuce 1 分钟超时。测试用不上的后台行为，关掉。
        "app.redis.cleanup-on-shutdown=false"
})
class ApiAdminIntegrationTest {

    /**
     * 支付宝凭据在测试里即时生成。
     *
     * <p>AlipayTemplate.pay() 会先校验 appId/私钥/notifyUrl/returnUrl 是否齐全，
     * 签名又必须用真实可用的 RSA 私钥，缺任何一个都会抛异常。
     * 这里用一次性生成的 2048 位密钥对，既不往仓库里塞真实密钥，也让这条用例真正跑通。</p>
     */
    @org.springframework.test.context.DynamicPropertySource
    static void alipayProperties(org.springframework.test.context.DynamicPropertyRegistry registry)
            throws Exception {
        java.security.KeyPairGenerator generator = java.security.KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String testPrivateKey = java.util.Base64.getEncoder()
                .encodeToString(generator.generateKeyPair().getPrivate().getEncoded());

        // 用沙箱形态的 APPID（9021000 开头），与项目默认的沙箱配置保持一致
        registry.add("alipay.appId", () -> "9021000000000000");
        registry.add("alipay.merchantPrivateKey", () -> testPrivateKey);
        registry.add("alipay.alipayPublicKey", () -> "test-alipay-public-key");
        registry.add("alipay.notifyUrl", () -> "https://api.example.com/alipay/notify");
        registry.add("alipay.returnUrl", () -> "https://www.example.com/user/api-market");
    }

    // 真实基础设施：Testcontainers 容器
    // @Container 让 JUnit 自动 start/stop；@ServiceConnection 让 Spring Boot 自动把
    // 容器的 JDBC / Redis / RabbitMQ 连接信息注入到 spring.datasource.* / spring.data.redis.* / spring.rabbitmq.*
    @Container
    @SuppressWarnings("resource")
    @ServiceConnection
    static final MySQLContainer<?> mysql = new MySQLContainer<>(DockerImageName.parse("mysql:8.0"));

    // 显式暴露 Redis 端口，并通过 name 指定服务类型以启用连接注入。
    @Container
    @SuppressWarnings("resource")
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7.0"))
            .withExposedPorts(6379);

    @Container
    @SuppressWarnings("resource")
    @ServiceConnection
    static final RabbitMQContainer rabbit = new RabbitMQContainer(DockerImageName.parse("rabbitmq:3.12-management"));

    // 外部依赖 Mock：WireMock 伪装支付宝网关
    // 用固定端口，在类加载时就起好，保证 Spring 上下文加载时 alipay.gatewayUrl 已经可达。
    private static final WireMockServer alipay = new WireMockServer(WireMockConfiguration.options().port(18099));

    static {
        alipay.start();
        // 静态 WireMock 客户端默认使用 8080，需指向本测试服务器端口。
        configureFor("localhost", alipay.port());
    }

    @AfterAll
    static void stopWireMock() {
        alipay.stop();
    }

    @org.springframework.beans.factory.annotation.Autowired
    private BlacklistService blacklistService;

    @org.springframework.beans.factory.annotation.Autowired
    private AlipayTemplate alipayTemplate;

    // 本测试不覆盖 MinIO，mock 该服务以避免启动时连接对象存储。
    @MockitoBean
    private MinioFileStorageService minioFileStorageService;

    // 半边一：真实 DB + 真实 Redis（Testcontainers）

    @Test
    @DisplayName("黑名单：新增既落 MySQL，又写 Redis 去重 key，分页能从库里查回")
    void blacklist_add_persists_to_mysql_and_redis() {
        // 1) 新增一条黑名单（status 由 addBlacklist 内部置 1）
        Blacklist bl = new Blacklist();
        bl.setIp("10.20.30.40");
        bl.setReason("集成测试-恶意IP");
        SaResult add = blacklistService.addBlacklist(bl);
        assertThat(add.getCode()).isEqualTo(SaResult.CODE_SUCCESS);
        assertThat(add.getMsg()).contains("成功");

        // 2) 再插同一个 IP —— 应被 Redis 里的去重 key 拦下（证明 Redis 真的被写了）
        Blacklist dup = new Blacklist();
        dup.setIp("10.20.30.40");
        SaResult dupRes = blacklistService.addBlacklist(dup);
        assertThat(dupRes.getCode()).isEqualTo(SaResult.CODE_ERROR);
        assertThat(dupRes.getMsg()).contains("已存在");

        // 3) 分页查询从真实 MySQL 查回这条记录（证明落库成功、MPJ 联表查询可用）
        SaResult pageResult = blacklistService.getPage(1, 10, 1);
        assertThat(pageResult.getCode()).isEqualTo(SaResult.CODE_SUCCESS);
        Page<Blacklist> page = (Page<Blacklist>) pageResult.getData();
        assertThat(page.getRecords())
                .extracting(Blacklist::getIp)
                .contains("10.20.30.40");
    }

    @Test
    @DisplayName("黑名单：IP 和 accessKey 同时为空时校验拦截（无需基础设施，纯逻辑分支）")
    void blacklist_add_rejects_both_empty() {
        Blacklist bl = new Blacklist();
        SaResult res = blacklistService.addBlacklist(bl);
        assertThat(res.getCode()).isEqualTo(SaResult.CODE_ERROR);
        assertThat(res.getMsg()).contains("不能同时为空");
    }

    // 回归测试：锁死刚才在集成测试里抓到并修好的 NPE bug
    @Test
    @DisplayName("回归：表里存在 IP 型黑名单(access_key=NULL)时，getPage 不再抛 NPE")
    void regression_blacklist_getPage_not_npe_when_access_key_is_null() {
        // 复现原 bug 的前置：插一条【纯 IP 型】黑名单，access_key 保持 NULL（不设置）。
        // 这是生产里最常见的黑名单形态。原代码在 redisAddIpAccess() 重建
        // blacklist:accessKey:* 时，对 listAccess 里 access_key 为 NULL 的元素直接
        // blacklist.getAccessKey() → NPE（MPJ 只查 access_key 且该列为 NULL 时会返回 null 实体）。
        Blacklist ipOnly = new Blacklist();
        ipOnly.setIp("203.0.113.9");
        ipOnly.setReason("回归测试-纯IP型");
        SaResult add = blacklistService.addBlacklist(ipOnly);
        assertThat(add.getCode()).isEqualTo(SaResult.CODE_SUCCESS);

        // 触发 getPage → 内部必定走 redisAddIpAccess()（哨兵 key 恒为 null，每次都重建）。
        // 修复前：这一行抛 NullPointerException，整页查询失败。
        // 修复后：正常返回，且这条 IP 型黑名单能被分页查回。
        SaResult pageResult = blacklistService.getPage(1, 10, 1);

        assertThat(pageResult.getCode()).isEqualTo(SaResult.CODE_SUCCESS);
        Page<Blacklist> page = (Page<Blacklist>) pageResult.getData();
        assertThat(page.getRecords())
                .extracting(Blacklist::getIp)
                .contains("203.0.113.9");
    }
    // 验证本回归测试确实锁死了 bug：临时把 BlacklistService.redisAddIpAccess() 第 41 行的
    // `if (blacklist != null && blacklist.getAccessKey() != null)` 改回无防护的
    // `redisTemplate.opsForValue().set(BLACKLIST_ACCESS_KEY + blacklist.getAccessKey(), "1");`
    // 再跑本方法，应当立刻 NPE 失败——这就证明它是一道有效的回归护栏。

    // 半边二：外部 HTTP 依赖用 WireMock 隔离

    @Test
    @DisplayName("支付宝 pay()：pageExecute 本地拼出支付表单，表单 action 指向我们隔离出来的本地网关地址，且携带订单参数")
    void alipay_pay_builds_form_pointing_to_configured_gateway() throws Exception {
        OrderInfo order = new OrderInfo();
        order.setOrderNo("IT-INTEG-001");
        order.setInterfaceId(1L);
        order.setTotalAmount(BigDecimal.TEN);
        order.setPaymentMethod("支付宝");

        String form = alipayTemplate.pay(order);

        // pageExecute() 本地生成表单，不会发送 HTTP 请求；检查表单地址和订单参数。
        assertThat(form)
                .contains("http://localhost:18099/gateway.do")  // gatewayUrl 配置已注入、外部依赖已隔离
                .contains("out_trade_no")
                .contains("IT-INTEG-001")
                .contains("立即支付");                            // page.pay 表单的提交按钮，证明是支付表单
    }

    @Test
    @DisplayName("WireMock 通用范式：拦截应用对外部 HTTP 依赖的【真实出站请求】（以 JDK HttpClient 演示，换任意客户端同理）")
    void wiremock_intercepts_outbound_http() throws Exception {
        // 使用本地 WireMock 模拟外部 HTTP 服务。
        alipay.stubFor(get(urlEqualTo("/external-api"))
                .willReturn(aResponse().withStatus(200).withBody("MOCKED_EXTERNAL_BODY")));

        String body = java.net.http.HttpClient.newHttpClient()
                .send(java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create("http://localhost:18099/external-api"))
                        .build(), java.net.http.HttpResponse.BodyHandlers.ofString())
                .body();

        // 确认响应来自 WireMock。
        assertThat(body).isEqualTo("MOCKED_EXTERNAL_BODY");
        // 确认请求已到达 WireMock。
        verify(1, getRequestedFor(urlEqualTo("/external-api")));
    }
}
