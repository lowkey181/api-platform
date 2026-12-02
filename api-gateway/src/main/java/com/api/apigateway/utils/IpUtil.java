package com.api.apigateway.utils;

import org.springframework.http.server.reactive.ServerHttpRequest;
import java.net.InetSocketAddress;

public class IpUtil {

    /**
     * 获取客户端真实IP（网关专用）
     *
     * <p>默认不信任 X-Real-IP / X-Forwarded-For，直接使用连接对端地址，
     * 避免客户端伪造这些请求头绕过黑名单与限流。
     * 仅当网前存在可信反代（如 Nginx）并已重写这些头时，才传入 trustProxyHeaders=true。
     */
    public static String getClientIp(ServerHttpRequest request) {
        return getClientIp(request, false);
    }

    public static String getClientIp(ServerHttpRequest request, boolean trustProxyHeaders) {
        try {
            if (trustProxyHeaders) {
                // 仅在确认存在可信代理时才信任这些头
                String realIp = request.getHeaders().getFirst("X-Real-IP");
                if (realIp != null && !realIp.isBlank() && !"unknown".equalsIgnoreCase(realIp)) {
                    return realIp;
                }

                String forwarded = request.getHeaders().getFirst("X-Forwarded-For");
                if (forwarded != null && !forwarded.isBlank() && !"unknown".equalsIgnoreCase(forwarded)) {
                    return forwarded.split(",")[0].trim();
                }
            }

            // 兜底：使用 TCP 连接对端地址（最不可伪造）
            InetSocketAddress address = request.getRemoteAddress();
            if (address != null) {
                return address.getAddress().getHostAddress();
            }
        } catch (Exception e) {
            // 忽略异常
        }

        return "unknown";
    }
}