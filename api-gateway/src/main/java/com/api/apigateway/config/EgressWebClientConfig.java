package com.api.apigateway.config;

import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

/**
 * 出网（外部接口代理）专用 WebClient，与内部调用的 client 相互隔离：
 * <ul>
 *   <li>显式禁止跟随重定向（防白名单域名 302 跳转内网绕过校验）；</li>
 *   <li>限制响应体最大缓存字节（防超大响应造成内存 DoS，超限抛 DataBufferLimitException）；</li>
 *   <li>连接超时在 client 层设置；读/整体超时由调用方按接口 timeout_ms 通过 Mono.timeout 控制；</li>
 *   <li>共享单例，避免每请求新建连接池。</li>
 * </ul>
 */
@Configuration
public class EgressWebClientConfig {

    @Value("${api.gateway.egress.connect-timeout-ms:3000}")
    private int connectTimeoutMs;

    @Value("${api.gateway.egress.max-response-bytes:1048576}")
    private int maxResponseBytes;

    @Bean("egressWebClient")
    public WebClient egressWebClient() {
        HttpClient httpClient = HttpClient.create()
                .followRedirect(false)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectTimeoutMs);
        return WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .codecs(configurer -> configurer.defaultCodecs().maxInMemorySize(maxResponseBytes))
                .build();
    }
}
