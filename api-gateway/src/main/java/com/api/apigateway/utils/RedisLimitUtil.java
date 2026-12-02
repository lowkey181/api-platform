package com.api.apigateway.utils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;

@Component
public class RedisLimitUtil {

    private static final Logger logger = LoggerFactory.getLogger(RedisLimitUtil.class);

    @Autowired
    private StringRedisTemplate redisTemplate;

    /**
     * Redis 异常时的降级策略：
     * true  = fail-open（放行，保证可用性，但限流失效，可能被刷）
     * false = fail-closed（拒绝，保证安全性，但 Redis 故障时接口不可用）
     * 默认 true，可在 application.yaml 通过 api.gateway.rate-limit.fail-open 调整
     */
    @Value("${api.gateway.rate-limit.fail-open:false}")
    private boolean failOpen;

    private static final DefaultRedisScript<Long> SLIDING_LIMIT_SCRIPT;

    static {
        SLIDING_LIMIT_SCRIPT = new DefaultRedisScript<>();
        SLIDING_LIMIT_SCRIPT.setLocation(new ClassPathResource("limit-sliding.lua"));
        SLIDING_LIMIT_SCRIPT.setResultType(Long.class);
    }

    /**
     * 滑动窗口限流判断
     * @param key 限流 key
     * @param maxCount 窗口内最大请求数
     * @param windowMs 窗口大小（毫秒）
     * @return true=允许，false=限流
     */
    public boolean tryAcquire(String key, int maxCount, long windowMs) {
        if (key == null || key.isBlank() || maxCount <= 0 || windowMs <= 0) {
            logger.warn("Invalid rate-limit arguments: maxCount={}, windowMs={}", maxCount, windowMs);
            return false;
        }
        try {
            double ratePerSecond = maxCount * 1000D / windowMs;
            Long result = redisTemplate.execute(
                    SLIDING_LIMIT_SCRIPT,
                    Collections.singletonList(key),
                    String.valueOf(ratePerSecond),
                    String.valueOf(maxCount)
            );
            return result != null && result > 0;
        } catch (Exception e) {
            // key 含 accessKey 等 PII，只记哈希避免进日志。
            logger.error("Redis 限流失效，按 fail-open={} 降级处理（限流可能失效）, keyHash={}", failOpen, key.hashCode(), e);
            return failOpen;
        }
    }
}
