package com.api.apiadmin.service;

import cn.hutool.core.util.StrUtil;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.Blacklist;
import com.api.apiadmin.mapper.BlacklistMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class GatewayConfigService {

    private final BlacklistMapper blacklistMapper;
    private final RedisTemplate<String, String> redisTemplate;
    private final ConfigService nacosConfigService;

    /**
     * 发布到 Nacos 的是 YAML（dataId 就叫 api-gateway.yaml，写 JSON 网关解析不了）。
     * 已初始化，所以不会被 @RequiredArgsConstructor 纳入构造参数。
     */
    private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());

    private static final String NACOS_DATA_ID = "api-gateway.yaml";
    private static final long NACOS_READ_TIMEOUT_MS = 3000;

    @Value("${api.gateway.default-limit-count:100}")
    private int defaultLimitCount;

    @Value("${api.gateway.default-limit-period:60}")
    private int defaultLimitPeriod;

    @Value("${api.gateway.limit-dimension:accessKey}")
    private String limitDimension;

    @Value("${api.gateway.limit-scope:interface}")
    private String limitScope;

    @Value("${api.gateway.rate-limit.fail-open:false}")
    private boolean failOpen;

    @Value("${api.gateway.egress.allowed-schemes:https}")
    private String egressAllowedSchemes;

    @Value("${api.gateway.egress.allowed-ports:443}")
    private String egressAllowedPorts;

    @Value("${api.gateway.egress.domain-allowlist:}")
    private String egressDomainAllowlist;

    @Value("${api.gateway.egress.connect-timeout-ms:3000}")
    private int egressConnectTimeoutMs;

    @Value("${api.gateway.egress.max-response-bytes:1048576}")
    private long egressMaxResponseBytes;

    @Value("${api.gateway.egress.response-timeout-ms:10000}")
    private long egressResponseTimeoutMs;

    @Value("${api.gateway.auth.base-url:http://localhost:9002}")
    private String authBaseUrl;

    @Value("${api.gateway.auth.timeout-ms:5000}")
    private int authTimeoutMs;

    @Value("${api.gateway.auth.internal-token:}")
    private String authInternalToken;

    @Value("${api.gateway.auth.trust-proxy-headers:false}")
    private boolean authTrustProxyHeaders;

    @Value("${api.gateway.cache.app-auth-ttl-seconds:300}")
    private int appAuthTtlSeconds;

    @Value("${api.gateway.cache.interface-ttl-seconds:300}")
    private int interfaceTtlSeconds;

    @Value("${api.gateway.sign-expire:5}")
    private int signExpire;

    @Value("${resilience4j.circuitbreaker.instances.adminAuth.sliding-window-type:COUNT_BASED}")
    private String cbSlidingWindowType;

    @Value("${resilience4j.circuitbreaker.instances.adminAuth.sliding-window-size:20}")
    private int cbSlidingWindowSize;

    @Value("${resilience4j.circuitbreaker.instances.adminAuth.minimum-number-of-calls:10}")
    private int cbMinimumNumberOfCalls;

    @Value("${resilience4j.circuitbreaker.instances.adminAuth.failure-rate-threshold:50}")
    private int cbFailureRateThreshold;

    @Value("${resilience4j.circuitbreaker.instances.adminAuth.wait-duration-in-open-state:10s}")
    private String cbWaitDurationInOpenState;

    @Value("${resilience4j.circuitbreaker.instances.adminAuth.permitted-number-of-calls-in-half-open-state:3}")
    private int cbPermittedNumberOfCallsInHalfOpenState;

    @Value("${spring.cloud.nacos.config.group:DEFAULT_GROUP}")
    private String nacosGroup;

    // 远端（Nacos）配置读写

    /**
     * 读 Nacos 上当前生效的配置。拿不到（没有 / Nacos 不可用 / 不是合法 YAML）就返回 null，
     * 由调用方回退到本地 @Value，保证 Nacos 挂了页面也不会白屏。
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> readRemote() {
        try {
            String content = nacosConfigService.getConfig(NACOS_DATA_ID, nacosGroup, NACOS_READ_TIMEOUT_MS);
            if (StrUtil.isBlank(content)) {
                return null;
            }
            return yamlMapper.readValue(content, Map.class);
        } catch (Exception e) {
            log.warn("读取 Nacos 配置 {} 失败，回退本地配置: {}", NACOS_DATA_ID, e.toString());
            return null;
        }
    }

    /** 取远端配置里的 api.gateway 子树 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> remoteGatewayPart() {
        Map<String, Object> root = readRemote();
        if (root == null || !(root.get("api") instanceof Map)) {
            return null;
        }
        Object gw = ((Map<?, ?>) root.get("api")).get("gateway");
        return gw instanceof Map ? (Map<String, Object>) gw : null;
    }

    /** 取远端配置里的 resilience4j 子树 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> remoteResiliencePart() {
        Map<String, Object> root = readRemote();
        if (root == null || !(root.get("resilience4j") instanceof Map)) {
            return null;
        }
        return (Map<String, Object>) root.get("resilience4j");
    }

    /**
     * 取一个子段：远端为准，缺失字段用本地 @Value 兜底。
     * 这样管理员改完发布后，页面立刻能读到新值（本地 @Value 是不会刷新的）。
     */
    private Map<String, Object> section(String key, Map<String, Object> localDefaults) {
        Map<String, Object> gw = remoteGatewayPart();
        if (gw == null || !(gw.get(key) instanceof Map)) {
            return localDefaults;
        }
        Map<String, Object> merged = new LinkedHashMap<>(localDefaults);
        merged.putAll(castMap(gw.get(key)));
        return merged;
    }

    /** 取一个标量：远端为准，缺失用本地兜底 */
    private Object scalar(String key, Object localDefault) {
        Map<String, Object> gw = remoteGatewayPart();
        if (gw == null) {
            return localDefault;
        }
        Object v = gw.get(key);
        return v == null ? localDefault : v;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }

    // 本地默认值

    private Map<String, Object> localRateLimit() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("defaultLimitCount", defaultLimitCount);
        m.put("defaultLimitPeriod", defaultLimitPeriod);
        m.put("limitDimension", limitDimension);
        m.put("limitScope", limitScope);
        m.put("failOpen", failOpen);
        return m;
    }

    private Map<String, Object> localEgress() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("allowedSchemes", egressAllowedSchemes);
        m.put("allowedPorts", egressAllowedPorts);
        m.put("domainAllowlist", egressDomainAllowlist);
        m.put("connectTimeoutMs", egressConnectTimeoutMs);
        m.put("maxResponseBytes", egressMaxResponseBytes);
        m.put("responseTimeoutMs", egressResponseTimeoutMs);
        return m;
    }

    /** 原始 internalToken，只用于写 Nacos，绝不对外返回 */
    private Map<String, Object> localAuthRaw() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("baseUrl", authBaseUrl);
        m.put("timeoutMs", authTimeoutMs);
        m.put("internalToken", authInternalToken);
        m.put("trustProxyHeaders", authTrustProxyHeaders);
        return m;
    }

    private Map<String, Object> localCache() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("appAuthTtlSeconds", appAuthTtlSeconds);
        m.put("interfaceTtlSeconds", interfaceTtlSeconds);
        return m;
    }

    private Map<String, Object> localResilience() {
        Map<String, Object> adminAuth = new LinkedHashMap<>();
        adminAuth.put("slidingWindowType", cbSlidingWindowType);
        adminAuth.put("slidingWindowSize", cbSlidingWindowSize);
        adminAuth.put("minimumNumberOfCalls", cbMinimumNumberOfCalls);
        adminAuth.put("failureRateThreshold", cbFailureRateThreshold);
        adminAuth.put("waitDurationInOpenState", cbWaitDurationInOpenState);
        adminAuth.put("permittedNumberOfCallsInHalfOpenState", cbPermittedNumberOfCallsInHalfOpenState);

        Map<String, Object> instances = new LinkedHashMap<>();
        instances.put("adminAuth", adminAuth);
        Map<String, Object> circuitBreaker = new LinkedHashMap<>();
        circuitBreaker.put("instances", instances);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("circuitbreaker", circuitBreaker);
        return root;
    }

    /** 当前完整的 api.gateway 子树：远端覆盖本地，用于发布时避免把别的段冲掉 */
    private Map<String, Object> currentGatewayPart() {
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("rateLimit", getRateLimitConfig());
        base.put("egress", getEgressConfig());
        // 发布时使用原始 token，避免将脱敏值写入 Nacos。
        base.put("auth", localAuthRaw());
        base.put("cache", getCacheConfig());
        base.put("signExpire", getSignExpireValue());

        Map<String, Object> remote = remoteGatewayPart();
        if (remote != null) {
            base.putAll(remote);
            // 远端可能是历史上被写坏过的脱敏 token，宁可信本地环境变量
            base.put("auth", localAuthRaw());
        }
        return base;
    }

    private Map<String, Object> currentResiliencePart() {
        Map<String, Object> remote = remoteResiliencePart();
        return remote != null ? remote : localResilience();
    }

    // 获取所有配置
    public Map<String, Object> getAllConfigs() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rateLimit", getRateLimitConfig());
        result.put("egress", getEgressConfig());
        result.put("auth", getAuthConfig());
        result.put("cache", getCacheConfig());
        result.put("sign", getSignConfig());
        result.put("circuitBreaker", getCircuitBreakerConfig());
        return result;
    }

    // 限流配置
    public SaResult updateRateLimit(Map<String, Object> config) {
        Map<String, Object> rl = new LinkedHashMap<>();
        rl.put("defaultLimitCount", intOf(config, "defaultLimitCount", defaultLimitCount));
        rl.put("defaultLimitPeriod", intOf(config, "defaultLimitPeriod", defaultLimitPeriod));
        rl.put("limitDimension", strOf(config, "limitDimension", limitDimension));
        rl.put("limitScope", strOf(config, "limitScope", limitScope));
        rl.put("failOpen", boolOf(config, "failOpen", failOpen));

        Map<String, Object> gw = currentGatewayPart();
        gw.put("rateLimit", rl);
        boolean ok = publish(gw, currentResiliencePart());
        return result(ok, "限流", getRateLimitConfig());
    }

    public Map<String, Object> getRateLimitConfig() {
        return section("rateLimit", localRateLimit());
    }

    // 出网配置
    public SaResult updateEgress(Map<String, Object> config) {
        Map<String, Object> eg = new LinkedHashMap<>();
        eg.put("allowedSchemes", strOf(config, "allowedSchemes", egressAllowedSchemes));
        eg.put("allowedPorts", strOf(config, "allowedPorts", egressAllowedPorts));
        eg.put("domainAllowlist", strOf(config, "domainAllowlist", egressDomainAllowlist));
        eg.put("connectTimeoutMs", intOf(config, "connectTimeoutMs", egressConnectTimeoutMs));
        eg.put("maxResponseBytes", longOf(config, "maxResponseBytes", egressMaxResponseBytes));
        eg.put("responseTimeoutMs", longOf(config, "responseTimeoutMs", egressResponseTimeoutMs));

        Map<String, Object> gw = currentGatewayPart();
        gw.put("egress", eg);
        boolean ok = publish(gw, currentResiliencePart());
        return result(ok, "出网", getEgressConfig());
    }

    public Map<String, Object> getEgressConfig() {
        return section("egress", localEgress());
    }

    // 鉴权配置
    public SaResult updateAuth(Map<String, Object> config) {
        Map<String, Object> auth = new LinkedHashMap<>();
        auth.put("baseUrl", strOf(config, "baseUrl", authBaseUrl));
        auth.put("timeoutMs", intOf(config, "timeoutMs", authTimeoutMs));
        auth.put("internalToken", strOf(config, "internalToken", authInternalToken));
        auth.put("trustProxyHeaders", boolOf(config, "trustProxyHeaders", authTrustProxyHeaders));

        Map<String, Object> gw = currentGatewayPart();
        gw.put("auth", auth);
        boolean ok = publish(gw, currentResiliencePart());
        return result(ok, "鉴权", getAuthConfig());
    }

    public Map<String, Object> getAuthConfig() {
        Map<String, Object> raw = section("auth", localAuthRaw());
        Map<String, Object> masked = new LinkedHashMap<>(raw);
        Object token = raw.get("internalToken");
        masked.put("internalToken", token == null ? "" : maskToken(String.valueOf(token)));
        return masked;
    }

    // 缓存配置
    public SaResult updateCache(Map<String, Object> config) {
        Map<String, Object> cache = new LinkedHashMap<>();
        cache.put("appAuthTtlSeconds", intOf(config, "appAuthTtlSeconds", appAuthTtlSeconds));
        cache.put("interfaceTtlSeconds", intOf(config, "interfaceTtlSeconds", interfaceTtlSeconds));

        Map<String, Object> gw = currentGatewayPart();
        gw.put("cache", cache);
        boolean ok = publish(gw, currentResiliencePart());
        return result(ok, "缓存", getCacheConfig());
    }

    public Map<String, Object> getCacheConfig() {
        return section("cache", localCache());
    }

    // 签名配置
    public SaResult updateSign(Map<String, Object> config) {
        Map<String, Object> gw = currentGatewayPart();
        gw.put("signExpire", intOf(config, "signExpire", signExpire));
        boolean ok = publish(gw, currentResiliencePart());
        return result(ok, "签名", getSignConfig());
    }

    public Map<String, Object> getSignConfig() {
        Map<String, Object> sign = new LinkedHashMap<>();
        sign.put("signExpire", getSignExpireValue());
        return sign;
    }

    private Object getSignExpireValue() {
        return scalar("signExpire", signExpire);
    }

    // 熔断配置
    public SaResult updateCircuitBreaker(Map<String, Object> config) {
        Map<String, Object> adminAuth = new LinkedHashMap<>();
        adminAuth.put("slidingWindowType", strOf(config, "slidingWindowType", cbSlidingWindowType));
        adminAuth.put("slidingWindowSize", intOf(config, "slidingWindowSize", cbSlidingWindowSize));
        adminAuth.put("minimumNumberOfCalls", intOf(config, "minimumNumberOfCalls", cbMinimumNumberOfCalls));
        adminAuth.put("failureRateThreshold", intOf(config, "failureRateThreshold", cbFailureRateThreshold));
        adminAuth.put("waitDurationInOpenState", strOf(config, "waitDurationInOpenState", cbWaitDurationInOpenState));
        adminAuth.put("permittedNumberOfCallsInHalfOpenState",
                intOf(config, "permittedNumberOfCallsInHalfOpenState", cbPermittedNumberOfCallsInHalfOpenState));

        Map<String, Object> instances = new LinkedHashMap<>();
        instances.put("adminAuth", adminAuth);
        Map<String, Object> circuitBreaker = new LinkedHashMap<>();
        circuitBreaker.put("instances", instances);
        Map<String, Object> resilience = new LinkedHashMap<>();
        resilience.put("circuitbreaker", circuitBreaker);

        boolean ok = publish(currentGatewayPart(), resilience);
        if (!ok) {
            return SaResult.error("熔断配置发布到 Nacos 失败");
        }
        // Resilience4j 的 CircuitBreaker 实例是网关启动时构建的，RefreshScope 不会重建它们，
        return SaResult.ok("熔断配置已发布到 Nacos，网关重启后生效（Resilience4j 实例不支持热更新）")
                .setData(getCircuitBreakerConfig());
    }

    public Map<String, Object> getCircuitBreakerConfig() {
        Map<String, Object> resilience = remoteResiliencePart();
        Object instances = null;
        if (resilience != null && resilience.get("circuitbreaker") instanceof Map) {
            instances = castMap(resilience.get("circuitbreaker")).get("instances");
        }
        Object adminAuth = null;
        if (instances instanceof Map) {
            adminAuth = castMap(instances).get("adminAuth");
        }
        Map<String, Object> local = castMap(localResilience().get("circuitbreaker"));
        Map<String, Object> localAdminAuth = castMap(castMap(local.get("instances")).get("adminAuth"));
        if (!(adminAuth instanceof Map)) {
            return localAdminAuth;
        }
        Map<String, Object> merged = new LinkedHashMap<>(localAdminAuth);
        merged.putAll(castMap(adminAuth));
        return merged;
    }

    // 统一发布到 Nacos
    private boolean publish(Map<String, Object> gatewayPart, Map<String, Object> resiliencePart) {
        try {
            Map<String, Object> api = new LinkedHashMap<>();
            api.put("gateway", gatewayPart);
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("api", api);
            if (resiliencePart != null && !resiliencePart.isEmpty()) {
                root.put("resilience4j", resiliencePart);
            }
            String yaml = yamlMapper.writerWithDefaultPrettyPrinter().writeValueAsString(root);
            boolean published = nacosConfigService.publishConfig(NACOS_DATA_ID, nacosGroup, yaml);
            if (published) {
                log.info("网关配置已发布到 Nacos: {} ({} 字节)", NACOS_DATA_ID, yaml.length());
            } else {
                log.warn("Nacos 配置发布失败: {}", NACOS_DATA_ID);
            }
            return published;
        } catch (NacosException e) {
            log.error("发布 Nacos 配置异常", e);
            return false;
        } catch (Exception e) {
            log.error("序列化网关配置异常", e);
            return false;
        }
    }

    private SaResult result(boolean published, String name, Object data) {
        if (!published) {
            return SaResult.error(name + "配置发布到 Nacos 失败，请检查 Nacos 连通性");
        }
        return SaResult.ok(name + "配置已发布到 Nacos，网关秒级生效").setData(data);
    }

    private static String strOf(Map<String, Object> src, String key, String def) {
        Object v = src == null ? null : src.get(key);
        return v == null ? def : String.valueOf(v);
    }

    private static int intOf(Map<String, Object> src, String key, int def) {
        Object v = src == null ? null : src.get(key);
        if (v == null) {
            return def;
        }
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static long longOf(Map<String, Object> src, String key, long def) {
        Object v = src == null ? null : src.get(key);
        if (v == null) {
            return def;
        }
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean boolOf(Map<String, Object> src, String key, boolean def) {
        Object v = src == null ? null : src.get(key);
        if (v == null) {
            return def;
        }
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        return Boolean.parseBoolean(String.valueOf(v).trim());
    }

    // 黑名单管理
    public SaResult getBlacklistPage(Integer pageNum, Integer pageSize, Integer status) {
        Page<Blacklist> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Blacklist> wrapper = new LambdaQueryWrapper<>();
        // 将状态筛选条件传入分页查询。
        wrapper.eq(status != null, Blacklist::getStatus, status);
        wrapper.orderByDesc(Blacklist::getId);
        Page<Blacklist> result = blacklistMapper.selectPage(page, wrapper);
        return SaResult.ok().setData(result);
    }

    public SaResult addBlacklist(Blacklist blacklist) {
        if (blacklist.getIp() == null && blacklist.getAccessKey() == null) {
            return SaResult.error("IP和accessKey不能同时为空");
        }
        if (blacklist.getIp() != null && blacklist.getAccessKey() != null) {
            return SaResult.error("IP和accessKey不能同时存在");
        }
        if (blacklist.getIp() != null) {
            if (redisTemplate.opsForValue().get("blacklist:ip:" + blacklist.getIp()) != null) {
                return SaResult.error("IP已存在");
            }
            redisTemplate.opsForValue().set("blacklist:ip:" + blacklist.getIp(), "1");
        } else {
            if (redisTemplate.opsForValue().get("blacklist:accessKey:" + blacklist.getAccessKey()) != null) {
                return SaResult.error("accessKey已存在");
            }
            redisTemplate.opsForValue().set("blacklist:accessKey:" + blacklist.getAccessKey(), "1");
        }
        blacklist.setStatus(1);
        boolean save = blacklistMapper.insert(blacklist) > 0;
        return save ? SaResult.ok("添加成功") : SaResult.error("添加失败");
    }

    public SaResult deleteBlacklist(Long id) {
        Blacklist existing = blacklistMapper.selectById(id);
        if (existing == null) {
            return SaResult.error("黑名单不存在");
        }
        deleteRedisKey(existing);
        boolean remove = blacklistMapper.deleteById(id) > 0;
        return remove ? SaResult.ok("删除成功") : SaResult.error("删除失败");
    }

    public SaResult updateBlacklist(Blacklist blacklist) {
        Blacklist existing = blacklistMapper.selectById(blacklist.getId());
        if (existing == null) {
            return SaResult.error("黑名单不存在");
        }
        deleteRedisKey(existing);
        if (blacklist.getIp() != null) {
            redisTemplate.opsForValue().set("blacklist:ip:" + blacklist.getIp(), "1");
        } else if (blacklist.getAccessKey() != null) {
            redisTemplate.opsForValue().set("blacklist:accessKey:" + blacklist.getAccessKey(), "1");
        }
        boolean update = blacklistMapper.updateById(blacklist) > 0;
        return update ? SaResult.ok("修改成功") : SaResult.error("修改失败");
    }

    private void deleteRedisKey(Blacklist b) {
        if (b.getIp() != null) {
            redisTemplate.delete("blacklist:ip:" + b.getIp());
        } else if (b.getAccessKey() != null) {
            redisTemplate.delete("blacklist:accessKey:" + b.getAccessKey());
        }
    }

    private static String maskToken(String token) {
        if (StrUtil.isBlank(token)) return "";
        if (token.length() <= 8) return "********";
        return token.substring(0, 4) + "****" + token.substring(token.length() - 4);
    }
}
