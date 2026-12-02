package com.api.apigateway.filter;

import com.api.apigateway.config.GatewayDynamicConfig;
import com.api.apigateway.utils.RedisLimitUtil;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import jakarta.annotation.Resource;

@Component
public class RateLimitFilter implements GlobalFilter, Ordered {

    @Resource
    private RedisLimitUtil redisLimitUtil;

    @Resource
    private GatewayDynamicConfig dynamicConfig;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String accessKey = exchange.getRequest().getHeaders().getFirst("accessKey");
        String key = buildLimitKey(exchange, accessKey);

        GatewayDynamicConfig.RateLimit rl = dynamicConfig.getRateLimit();
        int maxCount = Math.max(1, rl.getDefaultLimitCount());
        long windowMs = Math.max(1000L, rl.getDefaultLimitPeriod() * 1000L);
        exchange.getResponse().getHeaders().set("X-RateLimit-Enabled", "true");
        boolean allow = redisLimitUtil.tryAcquire(key, maxCount, windowMs);
        if (!allow) {
            exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
            exchange.getResponse().getHeaders().set("Retry-After", String.valueOf(Math.max(1, rl.getDefaultLimitPeriod())));
            exchange.getResponse().getHeaders().set("X-RateLimit-Limit", String.valueOf(maxCount));
            return exchange.getResponse().setComplete();
        }
        exchange.getResponse().getHeaders().set("X-RateLimit-Limit", String.valueOf(maxCount));
        return chain.filter(exchange);
    }

    private String buildLimitKey(ServerWebExchange exchange, String accessKey) {
        GatewayDynamicConfig.RateLimit rl = dynamicConfig.getRateLimit();
        String path = sanitize(exchange.getRequest().getPath().value(), 128);
        String scope = "interface".equalsIgnoreCase(rl.getLimitScope()) ? ":route:" + path : "";
        String ip = "unknown";
        if (exchange.getRequest().getRemoteAddress() != null
                && exchange.getRequest().getRemoteAddress().getAddress() != null) {
            ip = exchange.getRequest().getRemoteAddress().getAddress().getHostAddress();
        }
        if ("ip".equalsIgnoreCase(rl.getLimitDimension())) {
            return "limit:ip:" + sanitize(ip, 64) + scope;
        }
        if ("route".equalsIgnoreCase(rl.getLimitDimension())) {
            return "limit:route:" + path;
        }
        String identity = StringUtils.hasText(accessKey) ? accessKey : ip;
        return "limit:accessKey:" + sanitize(identity, 64) + scope;
    }

    /** Redis key 片段清洗：仅保留安全字符并截断，其余折叠为下划线。 */
    private static String sanitize(String value, int maxLen) {
        if (value == null) {
            return "unknown";
        }
        String cleaned = value.replaceAll("[^a-zA-Z0-9_\\-.]", "_");
        return cleaned.length() <= maxLen ? cleaned : cleaned.substring(0, maxLen);
    }

    @Override
    public int getOrder() {
        return -110;
    }
}