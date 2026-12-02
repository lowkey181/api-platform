package com.api.apigateway.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.factory.rewrite.RewriteFunction;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Configuration
public class GatewayConfig {
    public static final String MODIFIED_REQUEST_BODY_ATTR = "modifiedRequestBody";
    public static final String MODIFIED_RESPONSE_BODY_ATTR = "modifiedResponseBody";
    /** 鉴权成功（配额已扣）标记：doFinally 仅在该标记下对 5xx 做返还 */
    public static final String QUOTA_DEDUCTED_ATTR = "quotaDeducted";
    /** 调用日志发送标记，供 doFinally 判断是否需要补记。 */
    public static final String CALL_LOG_SENT_ATTR = "callLogSent";

    @Value("${api.gateway.backend-service-uri:lb://api-service}")
    private String backendServiceUri;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Bean
    public RouteLocator customRouteLocator(RouteLocatorBuilder builder) {
        return builder.routes()
                // Agent 内部工具由 api-admin 提供，不能落到默认 api-service 路由。
                .route("agent_tools_route", r -> r
                        .path("/api/agent/**")
                        .filters(f -> f.stripPrefix(1))
                        .uri("http://localhost:9002")
                )
                .route("modify_body_route", r -> r
                        .path("/api/**")
                        .filters(f -> f
                                .stripPrefix(1)
                                .modifyRequestBody(String.class, String.class,
                                        MediaType.APPLICATION_JSON_VALUE,
                                        rewriteRequestBody())
                                .modifyResponseBody(String.class, String.class,
                                        MediaType.APPLICATION_JSON_VALUE,
                                        rewriteResponseBody())
                        )
                        .uri(backendServiceUri)
                )
                .build();
    }

    /**
     * 请求体改写 Bean
     * Bean 名称必须与 YAML 中配置的 rewriteRequestBody 一致
     */
    @Bean
    public RewriteFunction<String, String> rewriteRequestBody() {
        return new RewriteFunction<String, String>() {
            @Override
            public Mono<String> apply(ServerWebExchange exchange, String body) {
                // 获取请求信息
                String path = exchange.getRequest().getPath().value();
                String method = String.valueOf(exchange.getRequest().getMethod());

                log.debug("[请求] {} {}，收到请求体，length={}", method, path, body == null ? 0 : body.length());

                // 处理请求体


                if (body == null || body.trim().isEmpty()) {
                    log.debug("请求体为空，返回默认空 JSON");
                    exchange.getAttributes().put(MODIFIED_REQUEST_BODY_ATTR, "{}");
                    return Mono.just("{}");
                }
                String modified;
                try {
                    Object parsed = objectMapper.readValue(body, Object.class);
                    if (parsed instanceof Map) {
                        // 解析为 JSON 对象后注入字段，避免直接字符串替换破坏嵌套/数组/含 } 的 JSON
                        ((Map<String, Object>) parsed).put("gatewayTime", System.currentTimeMillis());
                        modified = objectMapper.writeValueAsString(parsed);
                    } else {
                        // 数组 / 标量等无法注入字段，原样透传
                        modified = body;
                    }
                } catch (Exception e) {
                    // 非 JSON 请求体：原样透传，避免破坏请求
                    log.warn("[请求] 请求体非 JSON，原样透传: {}", e.getMessage());
                    modified = body;
                }

                // Base64 解码
                // String decoded = new String(Base64.getDecoder().decode(body), StandardCharsets.UTF_8);

                log.debug("[请求] {} 请求体改写完成，length={}", path, modified == null ? 0 : modified.length());
                // 将修改后的请求体存入 Attribute，供 SignFilter 使用
                exchange.getAttributes().put(MODIFIED_REQUEST_BODY_ATTR, modified);

                return Mono.just(modified);
            }
        };
    }

    /**
     * 响应体改写 Bean
     * Bean 名称必须与 YAML 中配置的 rewriteResponseBody 一致
     */
    @Bean
    public RewriteFunction<String, String> rewriteResponseBody() {
        return new RewriteFunction<String, String>() {
            @Override
            public Mono<String> apply(ServerWebExchange exchange, String body) {
                String path = exchange.getRequest().getPath().value();

                log.debug("[响应] {} 收到上游响应体，length={}", path, body == null ? 0 : body.length());

                // 处理响应体：将业务返回的 JSON 作为 data 对象（而非字符串）正确包装，
                // 并对特殊字符做 JSON 转义，避免 String.format 拼接破坏 JSON 结构
                Object data;
                if (body == null || body.trim().isEmpty()) {
                    data = "";
                } else {
                    try {
                        data = objectMapper.readValue(body, Object.class);
                    } catch (Exception e) {
                        // 业务返回非 JSON（纯文本/HTML 等），作为字符串放入 data
                        data = body;
                    }
                }
                Map<String, Object> wrapped = new LinkedHashMap<>();
                wrapped.put("code", 200);
                wrapped.put("success", true);
                wrapped.put("data", data);
                wrapped.put("timestamp", System.currentTimeMillis());
                wrapped.put("path", path);

                String result;
                try {
                    result = objectMapper.writeValueAsString(wrapped);
                } catch (Exception e) {
                    // 兜底：序列化失败时原样返回，避免破坏响应
                    log.error("[响应] 响应体包装失败，原样返回: {}", e.getMessage());
                    result = body;
                }

                log.info("[响应] 修改后响应体：{}", result);
                // 将修改后的响应体存入 Attribute，供 SignFilter 使用
                exchange.getAttributes().put(MODIFIED_RESPONSE_BODY_ATTR, result);

                return Mono.just(result);
            }
        };
    }
}
