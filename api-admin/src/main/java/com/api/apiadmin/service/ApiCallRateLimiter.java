package com.api.apiadmin.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;

@Component
public class ApiCallRateLimiter {
    private static final DefaultRedisScript<Long> TOKEN_BUCKET_SCRIPT = new DefaultRedisScript<>();

    static {
        TOKEN_BUCKET_SCRIPT.setLocation(new ClassPathResource("api-call-token-bucket.lua"));
        TOKEN_BUCKET_SCRIPT.setResultType(Long.class);
    }

    private final StringRedisTemplate redisTemplate;

    @Value("${api.invoke.rate-limit.enabled:true}")
    private boolean enabled;
    @Value("${api.invoke.rate-limit.count:10}")
    private int capacity;
    @Value("${api.invoke.rate-limit.period-seconds:60}")
    private int periodSeconds;

    public ApiCallRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public boolean tryAcquire(String operation, Long userId, Integer interfaceId) {
        if (!enabled) return true;
        if (operation == null || userId == null || interfaceId == null
                || capacity <= 0 || periodSeconds <= 0) return false;

        // operation 来自固定调用方（proxy/test），仍做白名单清洗防 key 结构被破坏。
        String safeOperation = operation.replaceAll("[^a-zA-Z0-9_\\-]", "_");
        if (safeOperation.length() > 32) {
            safeOperation = safeOperation.substring(0, 32);
        }
        String key = "limit:admin-api-call:" + safeOperation + ":user:" + userId + ":interface:" + interfaceId;
        try {
            double ratePerSecond = capacity / (double) periodSeconds;
            Long result = redisTemplate.execute(
                    TOKEN_BUCKET_SCRIPT,
                    Collections.singletonList(key),
                    String.valueOf(ratePerSecond),
                    String.valueOf(capacity)
            );
            return result != null && result > 0;
        } catch (Exception e) {
            return false;
        }
    }
}
