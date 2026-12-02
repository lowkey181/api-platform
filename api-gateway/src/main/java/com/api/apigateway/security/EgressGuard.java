package com.api.apigateway.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 出网关卡（SSRF 防护）：外部接口代理转发前的统一校验入口。
 * 判定逻辑见 {@link EgressPolicy}。
 *
 * <p>配置项（application.yaml，均可选）：</p>
 * <pre>
 * api:
 *   gateway:
 *     egress:
 *       allowed-schemes: https        # 逗号分隔；确有历史 http 上游时可改为 "https,http"
 *       allowed-ports: 443            # 逗号分隔；配合协议，如 "443,80"
 *       domain-allowlist: ""          # 逗号分隔域名（含子域）。非空时仅放行白名单内域名
 * </pre>
 *
 * <p>上面三项支持热更新：管理员端发布到 Nacos 后会触发 RefreshEvent，
 * 本 bean 被销毁重建，构造参数重新绑定。出网白名单是安全边界，改错会立刻影响外部接口代理。</p>
 */
@Component
@RefreshScope
public class EgressGuard {

    private final Set<String> allowedSchemes;
    private final Set<Integer> allowedPorts;
    private final List<String> domainAllowlist;

    public EgressGuard(
            @Value("${api.gateway.egress.allowed-schemes:https}") String schemes,
            @Value("${api.gateway.egress.allowed-ports:443}") String ports,
            @Value("${api.gateway.egress.domain-allowlist:}") String allowlist) {
        this.allowedSchemes = Arrays.stream(schemes.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        if (this.allowedSchemes.isEmpty()) {
            throw new IllegalArgumentException("api.gateway.egress.allowed-schemes 不能为空，至少配置一种协议（如 https）");
        }
        try {
            this.allowedPorts = Arrays.stream(ports.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(Integer::parseInt)
                    .peek(port -> {
                        if (port <= 0 || port > 65535) {
                            throw new IllegalArgumentException("出网允许端口非法: " + port);
                        }
                    })
                    .collect(Collectors.toUnmodifiableSet());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("api.gateway.egress.allowed-ports 配置非法，应为逗号分隔的数字（如 443 或 443,80）: " + ports, e);
        }
        if (this.allowedPorts.isEmpty()) {
            throw new IllegalArgumentException("api.gateway.egress.allowed-ports 不能为空，至少配置一个端口（如 443）");
        }
        this.domainAllowlist = Arrays.stream(allowlist.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableList());
    }

    public EgressPolicy.Decision check(String url) {
        return EgressPolicy.check(url, allowedSchemes, allowedPorts, domainAllowlist);
    }
}
