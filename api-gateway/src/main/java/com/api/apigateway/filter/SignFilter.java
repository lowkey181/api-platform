package com.api.apigateway.filter;

import cn.hutool.core.util.StrUtil;
import com.api.apigateway.config.GatewayConfig;
import com.api.apigateway.config.SaResult;
import com.api.apigateway.enity.ApiCallLogDTO;
import com.api.apigateway.security.EgressGuard;
import com.api.apigateway.security.EgressPolicy;
import com.api.apigateway.utils.IpUtil;
import com.api.apigateway.utils.CallLogSanitizer;
import com.api.apigateway.utils.SignUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreakerFactory;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.stereotype.Component;
import jakarta.annotation.Resource;
import jakarta.annotation.PostConstruct;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
// 配置刷新时重建 Bean 并重新绑定 @Value 属性。
@RefreshScope
public class SignFilter implements GlobalFilter, Ordered {

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Resource
    private RedisTemplate<String, String> redisTemplate;
    @Resource
    private RabbitTemplate rabbitTemplate;
    @Value("${spring.rabbitmq.exchange.log}")
    private String logExchange;
    @Value("${spring.rabbitmq.routing.log}")
    private String logRoutingKey;
    @Autowired
    private ReactiveCircuitBreakerFactory<?, ?> circuitBreakerFactory;
    @Autowired
    private EgressGuard egressGuard;
    /** 出网专用 WebClient（禁重定向、限响应体积、独立连接池），见 EgressWebClientConfig */
    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("egressWebClient")
    private WebClient egressWebClient;
    @Value("${api.gateway.auth.base-url:http://localhost:9002}")
    private String authBaseUrl;
    @Value("${api.gateway.auth.timeout-ms:1500}")
    private long authTimeoutMs;
    @Value("${api.gateway.egress.response-timeout-ms:10000}")
    private long egressResponseTimeoutMs;
    @Value("${api.gateway.auth.internal-token:}")
    private String internalApiToken;
    // 配置键需与管理端发布的 api.gateway.auth.trust-proxy-headers 一致。
    @Value("${api.gateway.auth.trust-proxy-headers:false}")
    private boolean trustProxyHeaders;
    @Value("${api.gateway.cache.app-auth-ttl-seconds:300}")
    private long appAuthCacheTtlSeconds;
    /** 签名有效期，单位为分钟。 */
    @Value("${api.gateway.sign-expire:5}")
    private long signExpireMinutes;

    /** 鉴权专用 WebClient（单例复用连接池；每请求新建会导致连接耗尽） */
    private volatile WebClient authWebClient;

    @PostConstruct
    public void initAuthWebClient() {
        this.authWebClient = WebClient.builder().baseUrl(authBaseUrl).build();
    }

    private WebClient authWebClient() {
        WebClient client = authWebClient;
        if (client == null) {
            synchronized (this) {
                client = authWebClient;
                if (client == null) {
                    client = WebClient.builder().baseUrl(authBaseUrl).build();
                    authWebClient = client;
                }
            }
        }
        return client;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 全局记录开始时间（整个请求的起点）
        long startTime = System.currentTimeMillis();
        String requestPath = exchange.getRequest().getPath().value();

        // Agent 工具是平台内部调用：使用内部令牌，避免把内部统计接口注册成公开 API。
        if (requestPath.startsWith("/api/agent/")) {
            String requestToken = exchange.getRequest().getHeaders().getFirst("X-Internal-Token");
            if (StrUtil.isBlank(internalApiToken) || !internalApiToken.equals(requestToken)) {
                return reject(exchange, HttpStatus.FORBIDDEN, "非法 Agent 调用来源",
                        null, null, null, startTime);
            }
            return chain.filter(exchange);
        }

        // 获取 4 个请求头
        String accessKey = exchange.getRequest().getHeaders().getFirst("accessKey");
        String sign = exchange.getRequest().getHeaders().getFirst("sign");
        String timestamp = exchange.getRequest().getHeaders().getFirst("timestamp");
        String nonce = exchange.getRequest().getHeaders().getFirst("nonce");
        String authorizationHeader = exchange.getRequest().getHeaders().getFirst("Authorization");

        // sign 属敏感料，不进日志（防日志泄露导致重放分析），仅记录必要标识。
        log.debug("接收到签名请求: timestamp={}, noncePresent={}", timestamp, StrUtil.isNotBlank(nonce));
        // 黑名单检查
        log.info("开始检查黑名单");
        ServerHttpRequest request = exchange.getRequest();
        String clientIp = IpUtil.getClientIp(request, trustProxyHeaders);

        // 查 IP 是否在黑名单（且状态=1）。hasKey 故障时返回 null，必须按未命中处理，避免拆箱 NPE 导致 500。
        boolean isIpBlack = Boolean.TRUE.equals(redisTemplate.hasKey("blacklist:ip:" + clientIp));

        // 查 accessKey 是否在黑名单（且状态=1）。hasKey 故障返回 null 时按未命中处理。
        boolean isAkBlack = false;
        if (accessKey != null) {
            isAkBlack = Boolean.TRUE.equals(redisTemplate.hasKey("blacklist:accessKey:" + accessKey));
        }


        // 任意命中 → 直接拒绝
        if (isIpBlack || isAkBlack) {
            return reject(exchange, HttpStatus.FORBIDDEN, "IP或accessKey在黑名单中", null, null, accessKey, startTime);
        }
        log.info("黑名单检查结束,不在黑名单之列");
        // 1. 判空
        if (StrUtil.isBlank(accessKey) || StrUtil.isBlank(sign) || StrUtil.isBlank(timestamp) || StrUtil.isBlank(nonce)) {
            return reject(exchange, HttpStatus.BAD_REQUEST, "缺少必要请求头(accessKey/sign/timestamp/nonce)", null, null, accessKey, startTime);
        }

        // 2. 时间戳过期校验
        long currentTime = System.currentTimeMillis();
        long reqTime;
        try {
            reqTime = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return reject(exchange, HttpStatus.BAD_REQUEST, "timestamp格式错误", null, null, accessKey, startTime);
        }
        long expireWindowMs = Math.max(1, signExpireMinutes) * 60_000L;
        if (Math.abs(currentTime - reqTime) > expireWindowMs) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "时间戳过期", null, null, accessKey, startTime);
        }

        // 3. nonce 防重放 (SETNX 原子操作，避免竞态)
        String nonceKey = "sign:nonce:" + nonce;
        Boolean setSuccess = redisTemplate.opsForValue().setIfAbsent(nonceKey, "1", 5, TimeUnit.MINUTES);
        if (Boolean.FALSE.equals(setSuccess)) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "nonce重复(防重放)", null, null, accessKey, startTime);
        }

        // 4. 根据 accessKey 查询 secretKey
        String sql = "select user_id, secret_key from app where access_key = ? and status = 1";
        String secretKey;
        long userId;
        try {
            AppAuthInfo appAuthInfo = queryAppAuthInfo(sql, accessKey);
            secretKey = appAuthInfo.secretKey();
            userId = appAuthInfo.userId();
        } catch (EmptyResultDataAccessException e) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "accessKey无效或应用已禁用", null, null, accessKey, startTime);
        }

        // 5. 验签
        Map<String, String> paramMap = new TreeMap<>();
        paramMap.put("accessKey", accessKey);
        paramMap.put("timestamp", timestamp);
        paramMap.put("nonce", nonce);
        log.debug("待验签参数: {}", paramMap);
        String computedSign = SignUtil.sign(paramMap, secretKey);
        // 恒定时间比较，防时序侧信道；失败日志不回显签名原文。
        if (!java.security.MessageDigest.isEqual(
                computedSign.getBytes(StandardCharsets.UTF_8),
                sign.getBytes(StandardCharsets.UTF_8))) {
            log.warn("验签失败: accessKeyPresent={}", StrUtil.isNotBlank(accessKey));
            return reject(exchange, HttpStatus.UNAUTHORIZED, "签名校验失败", null, null, accessKey, startTime);
        }

        // 发送日志到 MQ
        String path = exchange.getRequest().getPath().value();
        String interfacePath = path.replaceFirst("^/api", "");

        // 查询接口信息（含 url_type 区分内部/外部，timeout_ms 控制出网超时）
        // 用 queryForList 而非 queryForMap：同一 url 存在多条 status=1 记录时，
        // queryForMap 会抛 IncorrectResultSizeDataAccessException（不在 EmptyResultDataAccessException 捕获范围内），
        // 导致该路径对所有用户 500（路由级 DoS）；这里取第一条并告警。
        String sql2 = "select id, url, url_type, external_url, timeout_ms from api_interface where url = ? and status = 1";
        Integer interfaceId;
        String targetUrl;
        int urlType;
        Integer timeoutTmp = null;
        List<Map<String, Object>> interfaceRows = jdbcTemplate.queryForList(sql2, interfacePath);
        if (interfaceRows.isEmpty()) {
            return reject(exchange, HttpStatus.NOT_FOUND, "接口不存在或未发布", userId, null, accessKey, startTime);
        }
        if (interfaceRows.size() > 1) {
            log.warn("接口路径 {} 存在 {} 条重复记录，按第一条处理（请检查数据唯一性）", interfacePath, interfaceRows.size());
        }
        {
            Map<String, Object> interfaceInfo = interfaceRows.get(0);
            interfaceId = ((Number) interfaceInfo.get("id")).intValue();
            urlType = ((Number) interfaceInfo.get("url_type")).intValue();
            // 外部接口(url_type=2)使用独立的 external_url 作为真实目标地址；
            // 内部接口使用 url 作为路由路径。external_url 缺失时回退到 url。
            String externalUrl = interfaceInfo.get("external_url") != null
                    ? (String) interfaceInfo.get("external_url") : null;
            targetUrl = (urlType == 2 && externalUrl != null) ? externalUrl : (String) interfaceInfo.get("url");
            Object timeoutObj = interfaceInfo.get("timeout_ms");
            if (timeoutObj instanceof Number) {
                timeoutTmp = ((Number) timeoutObj).intValue();
            }
        }
        // lambda 中引用需 effectively final
        final Integer interfaceTimeoutMs = timeoutTmp;

        // 调用 api-admin 的权限校验接口
        Map<String, Object> params = new HashMap<>();
        params.put("userId", userId);
        params.put("interfaceId", interfaceId);
        String modifiedRequestBody = (String) exchange.getAttributes().get(GatewayConfig.MODIFIED_REQUEST_BODY_ATTR);
        String[] responseBodyHolder = new String[]{null};
        String[] errorHolder = new String[]{null};
        ReactiveCircuitBreaker circuitBreaker = circuitBreakerFactory.create("adminAuth");

        // Authorization 可能缺失（匿名路径），null 值直接 header() 会抛异常；仅非空时透传。
        WebClient.RequestBodySpec authSpec = authWebClient()
                .post()
                .uri("/userInterfaceAuth/callApi")
                .header("Content-Type", "application/json")
                .header("X-Internal-Token", internalApiToken);
        if (StrUtil.isNotBlank(authorizationHeader)) {
            authSpec.header("Authorization", authorizationHeader);
        }
        Mono<SaResult> authMono = authSpec
                .bodyValue(params)
                .retrieve()
                .bodyToMono(SaResult.class)
                .timeout(Duration.ofMillis(authTimeoutMs));

        return circuitBreaker.run(authMono, throwable -> {
                    log.warn("权限校验降级触发: {}", throwable.getMessage());
                    return Mono.just(SaResult.error("鉴权服务暂不可用"));
                })
                .flatMap(result -> {
                    if (result != null && result.isSuccess()) {
                        log.info("权限校验成功");
                        // 鉴权成功即已扣配额：记标记，后端 5xx 时返还（doFinally 里判定）。
                        exchange.getAttributes().put(GatewayConfig.QUOTA_DEDUCTED_ATTR, Boolean.TRUE);
                        // 外部 URL 直接代理转发，不走内部路由
                        if (urlType == 2 && targetUrl != null) {
                            // SSRF 防护：出网目标必须先通过 EgressGuard（协议/端口/域名/DNS 解析逐地址校验）
                            EgressPolicy.Decision egressDecision = egressGuard.check(targetUrl);
                            if (!egressDecision.allowed()) {
                                log.warn("出网目标被拒绝: interfaceId={}, url={}, 原因={}",
                                        interfaceId, targetUrl, egressDecision.reason());
                                sendCallLogToMQ(exchange, userId, interfaceId, accessKey,
                                        System.currentTimeMillis() - startTime, null, modifiedRequestBody,
                                        "出网目标被拒绝: " + egressDecision.reason(), HttpStatus.FORBIDDEN.value());
                                return writeErrorResponse(exchange, HttpStatus.FORBIDDEN, "出网目标不被允许");
                            }
                            log.info("出网目标校验通过: url={}, resolved={}", targetUrl, egressDecision.resolvedIps());
                            return proxyToExternal(exchange, targetUrl, userId, interfaceId, accessKey,
                                    startTime, modifiedRequestBody, responseBodyHolder, interfaceTimeoutMs);
                        }
                        return chain.filter(exchange).doOnSuccess(v -> {
                            responseBodyHolder[0] = (String) exchange.getAttributes().get(GatewayConfig.MODIFIED_RESPONSE_BODY_ATTR);
                            if (responseBodyHolder[0] != null) {
                                log.debug("SignFilter 获取到改写后的响应体，length={}", responseBodyHolder[0].length());
                            }
                        });
                    }
                    log.error("权限校验失败: {}", result == null ? "null result" : result.getMsg());
                    long authUseTime = System.currentTimeMillis() - startTime;
                    String authFailReason = (result != null && "鉴权服务暂不可用".equals(result.getMsg()))
                            ? "鉴权服务暂不可用" : "权限校验失败";
                    // 权限校验被拒（含降级）同样需要落审计日志
                    int authStatusCode = (result != null && "鉴权服务暂不可用".equals(result.getMsg()))
                            ? HttpStatus.SERVICE_UNAVAILABLE.value() : HttpStatus.FORBIDDEN.value();
                    sendCallLogToMQ(exchange, userId, interfaceId, accessKey, authUseTime,
                            responseBodyHolder[0], modifiedRequestBody, authFailReason, authStatusCode);
                    if (result != null && "鉴权服务暂不可用".equals(result.getMsg())) {
                        return writeErrorResponse(exchange, HttpStatus.SERVICE_UNAVAILABLE, "鉴权服务暂不可用");
                    } else {
                        return writeErrorResponse(exchange, HttpStatus.FORBIDDEN, "权限校验失败");
                    }
                })
                // 3. 【整个请求全部结束后】才统计时间 + 发日志
                .doFinally(signalType -> {
                    // 总耗时
                    long useTime = System.currentTimeMillis() - startTime;
                    if (modifiedRequestBody != null) {
                        log.info("SignFilter 获取到改写后的请求体：{}", modifiedRequestBody);
                    }

                    // 记录所有 2xx 响应，包括 201 等非 200 状态。
                    org.springframework.http.HttpStatusCode responseStatus = exchange.getResponse().getStatusCode();
                    if (responseStatus != null && responseStatus.is2xxSuccessful()) {
                        sendCallLogToMQ(exchange, userId, interfaceId, accessKey, useTime, responseBodyHolder[0], modifiedRequestBody, null, responseStatus.value());
                    } else if (!Boolean.TRUE.equals(exchange.getAttributes().get(GatewayConfig.CALL_LOG_SENT_ATTR))
                            && responseStatus != null) {
                        // 记录上游返回的真实错误状态码和请求耗时。
                        sendCallLogToMQ(exchange, userId, interfaceId, accessKey, useTime, responseBodyHolder[0],
                                modifiedRequestBody, "上游返回 HTTP " + responseStatus.value(), responseStatus.value());
                    }
                    // 后端 5xx 但配额已扣：返还一次（4xx 属于调用方问题不返还；鉴权失败无扣减，走不到这里）。
                    if (Boolean.TRUE.equals(exchange.getAttributes().get(GatewayConfig.QUOTA_DEDUCTED_ATTR))
                            && responseStatus != null && responseStatus.is5xxServerError()) {
                        refundQuota(userId, interfaceId);
                    }
                })
                .onErrorResume(e -> {
                    log.error("服务异常", e);
                    errorHolder[0] = e.getMessage();
                    long useTime = System.currentTimeMillis() - startTime;
                    sendCallLogToMQ(exchange, userId, interfaceId, accessKey, useTime, responseBodyHolder[0], modifiedRequestBody, errorHolder[0], HttpStatus.SERVICE_UNAVAILABLE.value());
                    return writeErrorResponse(exchange, HttpStatus.SERVICE_UNAVAILABLE, "鉴权服务异常");
                });

    }

    private Mono<Void> proxyToExternal(ServerWebExchange exchange, String targetUrl,
                                        long userId, int interfaceId, String accessKey,
                                        long startTime,
                                        String modifiedRequestBody,
                                        String[] responseBodyHolder,
                                        Integer interfaceTimeoutMs) {
        ServerHttpRequest request = exchange.getRequest();
        String method = request.getMethod().name();

        if (!"GET".equalsIgnoreCase(method)) {
            return writeErrorResponse(exchange, HttpStatus.METHOD_NOT_ALLOWED,
                    "外部接口仅支持 GET 请求");
        }

        // 查询串用 UriComponentsBuilder 编码拼接，避免字符串拼接引入的非法字符/走私风险。
        final String requestTarget;
        String rawQuery = request.getURI().getRawQuery();
        try {
            requestTarget = (rawQuery != null && !rawQuery.isBlank())
                    ? org.springframework.web.util.UriComponentsBuilder.fromUriString(targetUrl)
                            .query(rawQuery).build(true).toUriString()
                    : targetUrl;
        } catch (Exception e) {
            log.warn("外部代理目标构建失败: url={}, 原因={}", targetUrl, e.getMessage());
            sendCallLogToMQ(exchange, userId, interfaceId, accessKey,
                    System.currentTimeMillis() - startTime, null, modifiedRequestBody,
                    "代理目标非法: " + e.getClass().getSimpleName(), HttpStatus.BAD_REQUEST.value());
            return writeErrorResponse(exchange, HttpStatus.BAD_REQUEST, "请求参数非法");
        }
        // 接口级 timeout_ms 优先，缺省用全局配置
        long effectiveTimeoutMs = (interfaceTimeoutMs != null && interfaceTimeoutMs > 0)
                ? interfaceTimeoutMs : egressResponseTimeoutMs;

        WebClient.RequestHeadersSpec<?> requestSpec = egressWebClient
                .method(org.springframework.http.HttpMethod.valueOf(method))
                .uri(requestTarget)
                .headers(headers -> {
                    copyHeader(request, headers, HttpHeaders.ACCEPT);
                    copyHeader(request, headers, HttpHeaders.CONTENT_TYPE);
                    copyHeader(request, headers, HttpHeaders.USER_AGENT);
                });

        return requestSpec
                .exchangeToMono(response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .flatMap(body -> {
                            responseBodyHolder[0] = body;
                            exchange.getResponse().setStatusCode(response.statusCode());
                            MediaType contentType = response.headers().contentType().orElse(MediaType.APPLICATION_JSON);
                            exchange.getResponse().getHeaders().setContentType(contentType);
                            return setResponseAndComplete(exchange, body);
                        }))
                .timeout(Duration.ofMillis(effectiveTimeoutMs))
                // 出网请求失败统一返回 502。
                .onErrorResume(e -> {
                    log.error("代理外部接口失败: {} ({})", requestTarget, e.getMessage());
                    String reason;
                    if (e instanceof DataBufferLimitException) {
                        reason = "外部接口响应超过大小限制";
                    } else if (e instanceof java.util.concurrent.TimeoutException) {
                        reason = "外部接口响应超时";
                    } else {
                        reason = "外部接口调用失败";
                    }
                    sendCallLogToMQ(exchange, userId, interfaceId, accessKey,
                            System.currentTimeMillis() - startTime, null, modifiedRequestBody,
                            reason + ": " + e.getClass().getSimpleName(), HttpStatus.BAD_GATEWAY.value());
                    return writeErrorResponse(exchange, HttpStatus.BAD_GATEWAY, reason);
                });
    }

    private void copyHeader(ServerHttpRequest request, HttpHeaders target, String name) {
        String value = request.getHeaders().getFirst(name);
        if (value != null) target.set(name, value);
    }

    private Mono<Void> setResponseAndComplete(ServerWebExchange exchange, String body) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.getStatusCode() == null) response.setStatusCode(HttpStatus.OK);
        if (!response.getHeaders().containsKey(HttpHeaders.CONTENT_TYPE)) {
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        }
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    private Mono<Void> writeErrorResponse(ServerWebExchange exchange, HttpStatus status, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = String.format("{\"code\":%d,\"msg\":\"%s\"}", status.value(), message);
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    private AppAuthInfo queryAppAuthInfo(String sql, String accessKey) {
        String cacheKey = "cache:app:auth:" + accessKey;
        String cached = redisTemplate.opsForValue().get(cacheKey);
        if (StrUtil.isNotBlank(cached)) {
            String[] parts = cached.split(":", 2);
            if (parts.length == 2) {
                try {
                    return new AppAuthInfo(Long.parseLong(parts[0]), parts[1]);
                } catch (NumberFormatException e) {
                    log.warn("应用鉴权缓存损坏，已清理: {}", cacheKey);
                    redisTemplate.delete(cacheKey);
                }
            }
        }
        // 同一 access_key 存在多条 status=1 记录时 queryForMap 会抛 IncorrectResultSizeDataAccessException
        // （不在 EmptyResultDataAccessException 捕获范围内），导致该 accessKey 的所有请求 500；
        // 这里取第一条并告警（与接口查询保持一致）。
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, accessKey);
        if (rows.isEmpty()) {
            throw new EmptyResultDataAccessException(1);
        }
        if (rows.size() > 1) {
            log.warn("发现重复 accessKey 记录，重复数={}，按第一条处理（请检查数据唯一性）", rows.size());
        }
        Map<String, Object> map = rows.get(0);
        long userId = Long.parseLong(map.get("user_id").toString());
        String secretKey = (String) map.get("secret_key");
        redisTemplate.opsForValue().set(cacheKey, userId + ":" + secretKey, appAuthCacheTtlSeconds, TimeUnit.SECONDS);
        return new AppAuthInfo(userId, secretKey);
    }

    private record AppAuthInfo(long userId, String secretKey) {
    }

    /**
     * 上游失败返还配额：fire-and-forget，自身失败只记日志，绝不影响已返回的响应。
     */
    private void refundQuota(long userId, int interfaceId) {
        try {
            Map<String, Object> body = new HashMap<>();
            body.put("userId", userId);
            body.put("interfaceId", interfaceId);
            authWebClient()
                    .post()
                    .uri("/userInterfaceAuth/refundCall")
                    .header("Content-Type", "application/json")
                    .header("X-Internal-Token", internalApiToken)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(SaResult.class)
                    .timeout(Duration.ofMillis(authTimeoutMs))
                    .doOnError(e -> log.warn("配额返还失败: userId={}, interfaceId={}, 原因={}",
                            userId, interfaceId, e.getMessage()))
                    .onErrorComplete()
                    .subscribe();
        } catch (Exception e) {
            log.warn("配额返还发起失败: {}", e.getMessage());
        }
    }

    /**
     * 发送调用日志到 MQ
     */
    private void sendCallLogToMQ(ServerWebExchange exchange, Long userId,
                                 Integer interfaceId, String accessKey,
                                 long useTime, String modifiedResponseBody,
                                 String modifiedRequestBody, String errorMsg,
                                 Integer httpStatusCode) {
        ServerHttpRequest request = exchange.getRequest();
        String requestIp = IpUtil.getClientIp(request, trustProxyHeaders);

        ApiCallLogDTO logDto = new ApiCallLogDTO();
        logDto.setUserId(userId);
        if (interfaceId != null) {
            logDto.setInterfaceId(Long.valueOf(interfaceId));
        }
        // access_key 在数据库中为非空字段；匿名拒绝请求没有 accessKey，使用审计占位值。
        String loggedAccessKey = StrUtil.isBlank(accessKey) ? "UNKNOWN" : accessKey;
        logDto.setAccessKey(loggedAccessKey.length() > 64 ? loggedAccessKey.substring(0, 64) : loggedAccessKey);
        logDto.setRequestIp(requestIp);
        if (errorMsg != null) {
            logDto.setErrorMsg(errorMsg);
            logDto.setStatus(0);
        } else {
            logDto.setStatus(1);
        }
        logDto.setUseTime(useTime);
        logDto.setRequestParams(CallLogSanitizer.sanitize(modifiedRequestBody));
        logDto.setResponseResult(CallLogSanitizer.sanitize(modifiedResponseBody));
        logDto.setHttpStatusCode(httpStatusCode);
        // 生产者侧补 createTime，避免消费端入库时该字段为 null（依赖表默认值不可靠）
        logDto.setCreateTime(java.time.LocalDateTime.now());

        // 异步发送：MQ 故障不得阻断主请求路径
        try {
            rabbitTemplate.convertAndSend(logExchange, logRoutingKey, logDto,
                    new CorrelationData(java.util.UUID.randomUUID().toString()));
        } catch (Exception e) {
            log.warn("接口调用日志发送到 MQ 失败（已降级跳过）: {}", e.getMessage());
            return;
        }
        // 标记已落日志：doFinally 据此判断是否需要补记，避免同一请求重复入两条
        exchange.getAttributes().put(GatewayConfig.CALL_LOG_SENT_ATTR, Boolean.TRUE);
        log.debug("接口调用日志已提交到 MQ: userId={}, interfaceId={}, httpStatus={}",
                userId, interfaceId, httpStatusCode);
    }

    /**
     * 统一拒绝入口：记录拒绝原因到调用日志（status=0），再返回对应状态码完成响应。
     * 用于让黑名单、缺参、过期、验签失败、接口不存在、权限校验失败等所有被拒请求都落审计日志。
     */
    private Mono<Void> reject(ServerWebExchange exchange, HttpStatus status, String reason,
                              Long userId, Integer interfaceId, String accessKey, long startTime) {
        long useTime = System.currentTimeMillis() - startTime;
        sendCallLogToMQ(exchange, userId, interfaceId, accessKey, useTime, null, null, reason, status.value());
        // 与 writeErrorResponse 保持一致的 JSON 体，避免前期拒绝返回空 body 导致客户端无法统一解析。
        return writeErrorResponse(exchange, status, reason);
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
