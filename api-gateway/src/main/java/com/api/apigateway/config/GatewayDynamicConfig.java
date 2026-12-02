package com.api.apigateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

@Component
@RefreshScope
@ConfigurationProperties(prefix = "api.gateway")
@Data
public class GatewayDynamicConfig {

    /**
     * 限流配置
     */
    private RateLimit rateLimit = new RateLimit();

    /**
     * 出网配置
     */
    private Egress egress = new Egress();

    /**
     * 鉴权配置
     */
    private Auth auth = new Auth();

    /**
     * 缓存配置
     */
    private Cache cache = new Cache();

    /**
     * 签名配置
     */
    private int signExpire = 5;

    /**
     * 后端服务 URI
     */
    private String backendServiceUri = "http://localhost:9003";

    @Data
    public static class RateLimit {
        private int defaultLimitCount = 100;
        private int defaultLimitPeriod = 60;
        private String limitDimension = "accessKey";
        private String limitScope = "interface";
        private boolean failOpen = false;
    }

    @Data
    public static class Egress {
        private String allowedSchemes = "https";
        private String allowedPorts = "443";
        private String domainAllowlist = "";
    }

    @Data
    public static class Auth {
        private String baseUrl = "http://localhost:9002";
        private int timeoutMs = 5000;
        private String internalToken = "";
        private boolean trustProxyHeaders = false;
    }

    @Data
    public static class Cache {
        private int appAuthTtlSeconds = 300;
        private int interfaceTtlSeconds = 300;
    }
}