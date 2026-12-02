package com.api.apigateway.filter;

import com.api.apigateway.mapper.BlackListMapper;
import com.api.apigateway.utils.SignUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreakerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;

/**
 * SignFilter 组件测试：不启动 Spring 容器，用 MockServerWebExchange 构造请求、
 * 用 Mockito 替掉 JdbcTemplate / RedisTemplate / RabbitTemplate 等外部依赖。
 * 重点覆盖所有“拒绝路径”以及“签名正确后进入下游鉴权”的边界。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SignFilterTest {

    @Mock
    private JdbcTemplate jdbcTemplate;
    @Mock
    private RedisTemplate<String, String> redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private RabbitTemplate rabbitTemplate;
    @Mock
    private BlackListMapper blackListMapper;
    @Mock
    private ReactiveCircuitBreakerFactory<?, ?> circuitBreakerFactory;
    @Mock
    private ReactiveCircuitBreaker circuitBreaker;

    @InjectMocks
    private SignFilter signFilter;

    private GatewayFilterChain chain;

    @BeforeEach
    void setUp() {
        // @Value 字段在 Mockito 注入时不会被赋值，手动设置测试用值
        ReflectionTestUtils.setField(signFilter, "trustProxyHeaders", false);
        ReflectionTestUtils.setField(signFilter, "appAuthCacheTtlSeconds", 300L);
        ReflectionTestUtils.setField(signFilter, "interfaceCacheTtlSeconds", 300L);
        ReflectionTestUtils.setField(signFilter, "authBaseUrl", "http://localhost:9002");
        ReflectionTestUtils.setField(signFilter, "authTimeoutMs", 1500L);
        ReflectionTestUtils.setField(signFilter, "internalApiToken", "");

        chain = exchange -> Mono.empty();

        // 默认桩：不在黑名单、nonce 可用、MQ 发送不抛错
        // 注意：Mockito 默认不做深桩，redisTemplate.opsForValue() 会返回 null，
        // 先配置 opsForValue() 的返回对象，再配置其 setIfAbsent() 行为。
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(valueOperations.setIfAbsent(anyString(), anyString(), anyLong(), any())).thenReturn(true);
        doNothing().when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class));

        // 熔断：直接放行 authMono，便于观察下游鉴权结果
        when(circuitBreakerFactory.create(anyString())).thenReturn(circuitBreaker);
        when(circuitBreaker.run((Mono<Object>) any(), any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private ServerWebExchange exchangeWith(Map<String, String> headers) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.post("/api/demo/echo");
        headers.forEach(builder::header);
        return MockServerWebExchange.from(builder.build());
    }

    private void assertStatus(ServerWebExchange exchange, HttpStatus expected) {
        signFilter.filter(exchange, chain).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(expected);
    }

    @Test
    @DisplayName("缺少必要请求头 → 400")
    void missingHeaders_returns400() {
        Map<String, String> h = new HashMap<>();
        h.put("accessKey", "");
        h.put("sign", "");
        h.put("timestamp", "");
        h.put("nonce", "");
        assertStatus(exchangeWith(h), HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("timestamp 格式错误 → 400")
    void malformedTimestamp_returns400() {
        Map<String, String> h = new HashMap<>();
        h.put("accessKey", "ak");
        h.put("sign", "x");
        h.put("timestamp", "not-a-number");
        h.put("nonce", "n1");
        assertStatus(exchangeWith(h), HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("timestamp 超过 5 分钟 → 401")
    void expiredTimestamp_returns401() {
        long expired = System.currentTimeMillis() - 6L * 60 * 1000;
        Map<String, String> h = new HashMap<>();
        h.put("accessKey", "ak");
        h.put("sign", "x");
        h.put("timestamp", String.valueOf(expired));
        h.put("nonce", "n1");
        assertStatus(exchangeWith(h), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("nonce 重放(SETNX 失败) → 401")
    void nonceReplay_returns401() {
        when(valueOperations.setIfAbsent(anyString(), anyString(), anyLong(), any())).thenReturn(false);
        Map<String, String> h = new HashMap<>();
        h.put("accessKey", "ak");
        h.put("sign", "x");
        h.put("timestamp", String.valueOf(System.currentTimeMillis()));
        h.put("nonce", "n1");
        assertStatus(exchangeWith(h), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("签名错误 → 401")
    void invalidSignature_returns401() {
        when(jdbcTemplate.queryForMap(anyString(), any()))
                .thenReturn(Map.of("user_id", 1L, "secret_key", "realSecret"));
        Map<String, String> h = new HashMap<>();
        h.put("accessKey", "ak");
        h.put("sign", "deadbeef"); // 故意错误
        h.put("timestamp", String.valueOf(System.currentTimeMillis()));
        h.put("nonce", "n1");
        assertStatus(exchangeWith(h), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("IP 在黑名单 → 403")
    void blacklistedIp_returns403() {
        when(redisTemplate.hasKey("blacklist:ip:unknown")).thenReturn(true);
        Map<String, String> h = new HashMap<>();
        h.put("accessKey", "ak");
        h.put("sign", "x");
        h.put("timestamp", String.valueOf(System.currentTimeMillis()));
        h.put("nonce", "n1");
        assertStatus(exchangeWith(h), HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("签名正确 → 通过验签并进入下游鉴权(无 admin 实例 → 503)")
    void validSignature_proceedsToAuth_returns503() {
        String secret = "realSecret";
        // 第 1 次 queryForMap = app 鉴权；第 2 次 = 接口查询
        when(jdbcTemplate.queryForMap(anyString(), any()))
                .thenReturn(Map.of("user_id", 1L, "secret_key", secret))
                .thenReturn(Map.of("id", 10, "url_type", 1, "url", "/demo/echo"));

        Map<String, String> p = new TreeMap<>();
        p.put("accessKey", "ak");
        p.put("timestamp", String.valueOf(System.currentTimeMillis()));
        p.put("nonce", "n1");
        String correctSign = SignUtil.sign(p, secret);

        Map<String, String> h = new HashMap<>(p);
        h.put("sign", correctSign);

        assertStatus(exchangeWith(h), HttpStatus.SERVICE_UNAVAILABLE);
    }
}
