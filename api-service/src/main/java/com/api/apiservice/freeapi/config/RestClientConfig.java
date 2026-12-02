package com.api.apiservice.freeapi.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * 统一的 RestClient 配置：为所有外部免费接口调用设置合理的连接/读取超时，
 * 避免上游接口缓慢导致本服务线程被长时间占用。
 */
@Configuration
public class RestClientConfig {

    /** 超时时间（毫秒） */
    private static final int TIMEOUT_MILLIS = 10_000;

    @Bean
    public RestClient freeApiRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT_MILLIS);
        factory.setReadTimeout(TIMEOUT_MILLIS);
        return RestClient.builder()
                .requestFactory(factory)
                .build();
    }
}
