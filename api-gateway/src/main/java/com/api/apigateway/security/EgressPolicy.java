package com.api.apigateway.security;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 出网目标安全策略（SSRF 防护核心）。
 *
 * <p>纯 JDK 实现、无 Spring 依赖，域名解析通过 {@link Resolver} 注入，
 * 因此全部判定逻辑可以离线单测。</p>
 *
 * <p>判定顺序（任一不满足即拒绝）：</p>
 * <ol>
 *   <li>URL 可解析、无 userinfo、无 fragment；</li>
 *   <li>协议在允许集合内（默认仅 https）；</li>
 *   <li>端口在允许集合内（默认仅 443）；</li>
 *   <li>主机必须是域名：拒绝一切 IP 字面量（IPv6、IPv4 点分、
 *       以及 inet_aton 风格的十进制/八进制/十六进制变体）；</li>
 *   <li>主机名黑名单（localhost / *.local / *.internal / 云元数据名）；</li>
 *   <li>可选的域名白名单（非空时只允许白名单域名及其子域）；</li>
 *   <li>DNS 解析后<b>全部</b> A/AAAA 记录都必须为公网地址
 *       （含 ::ffff:0:0/96 IPv4-mapped 解包判定）。</li>
 * </ol>
 *
 * <p>已知边界：校验与真正建连之间存在 DNS 重绑定（rebinding）竞态窗口，
 * 彻底消除需把连接钉到已校验 IP（当前 WebClient 不便按请求控制 SNI），
 * 因此网络层出网隔离仍是必需的兜底，二者互为补充。</p>
 */
public final class EgressPolicy {

    private EgressPolicy() {
    }

    /** 判定结果。reason 仅在 allowed=false 时有值；resolvedIps 用于出站审计日志。 */
    public record Decision(boolean allowed, String reason, List<String> resolvedIps) {
        public static Decision deny(String reason) {
            return new Decision(false, reason, List.of());
        }

        public static Decision allow(List<String> resolvedIps) {
            return new Decision(true, null, List.copyOf(resolvedIps));
        }
    }

    /** 域名解析器，可注入 fake 以便离线单测。 */
    @FunctionalInterface
    public interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    public static Decision check(String url,
                                 Set<String> allowedSchemes,
                                 Set<Integer> allowedPorts,
                                 List<String> domainAllowlist) {
        return check(url, allowedSchemes, allowedPorts, domainAllowlist, InetAddress::getAllByName);
    }

    public static Decision check(String url,
                                 Set<String> allowedSchemes,
                                 Set<Integer> allowedPorts,
                                 List<String> domainAllowlist,
                                 Resolver resolver) {
        if (url == null || url.isBlank()) {
            return Decision.deny("目标地址为空");
        }

        URI uri;
        try {
            uri = new URI(url.trim());
        } catch (URISyntaxException e) {
            return Decision.deny("目标地址格式非法");
        }
        if (uri.getUserInfo() != null) {
            return Decision.deny("不允许包含用户信息(user@host)");
        }
        if (uri.getRawFragment() != null) {
            return Decision.deny("不允许包含 fragment(#)");
        }

        String scheme = uri.getScheme();
        if (scheme == null || !allowedSchemes.contains(scheme.toLowerCase(Locale.ROOT))) {
            return Decision.deny("协议不允许: " + scheme);
        }
        int port = uri.getPort() == -1 ? defaultPort(scheme) : uri.getPort();
        if (!allowedPorts.contains(port)) {
            return Decision.deny("端口不允许: " + port);
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return Decision.deny("缺少主机名或主机名非法");
        }
        host = host.toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.indexOf('%') >= 0) {
            return Decision.deny("主机名不允许百分号编码");
        }

        // 拒绝一切 IP 字面量：IPv6（含括号形式）与 inet_aton 风格 IPv4 变体
        if (host.indexOf(':') >= 0 || parseIpv4Literal(host) != null) {
            return Decision.deny("必须使用域名，不允许 IP 字面量");
        }
        if (isSpecialHost(host)) {
            return Decision.deny("主机名在黑名单: " + host);
        }

        // 域名白名单（可选）：非空时仅放行白名单域名及其子域
        if (domainAllowlist != null && !domainAllowlist.isEmpty() && !matchesAllowlist(host, domainAllowlist)) {
            return Decision.deny("域名不在出网白名单: " + host);
        }

        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (UnknownHostException e) {
            return Decision.deny("域名无法解析: " + host);
        }
        if (addresses == null || addresses.length == 0) {
            return Decision.deny("域名无解析结果: " + host);
        }

        // 全部解析记录都必须为公网地址；任一落入内网/保留段即拒绝
        List<String> ips = new ArrayList<>(addresses.length);
        for (InetAddress addr : addresses) {
            if (!isPublic(addr)) {
                return Decision.deny("目标解析到内网/保留地址: " + addr.getHostAddress());
            }
            ips.add(addr.getHostAddress());
        }
        return Decision.allow(ips);
    }

    private static int defaultPort(String scheme) {
        return "http".equalsIgnoreCase(scheme) ? 80 : 443;
    }

    private static boolean isSpecialHost(String host) {
        return host.equals("localhost")
                || host.endsWith(".localhost")
                || host.endsWith(".local")
                || host.endsWith(".internal")
                || host.equals("metadata")
                || host.equals("metadata.google.internal");
    }

    private static boolean matchesAllowlist(String host, List<String> allowlist) {
        for (String entry : allowlist) {
            if (host.equals(entry) || host.endsWith("." + entry)) {
                return true;
            }
        }
        return false;
    }

    /* IP 字面量识别 */

    /**
     * 按 inet_aton / WHATWG URL 语义解析 IPv4 字面量。
     * 命中以下形式均返回其 32 位值，否则返回 null：
     * {@code a.b.c.d} / {@code a.b.c} / {@code a.b} / {@code a}，各段支持十进制、0 前缀八进制、0x 前缀十六进制。
     * 例：{@code 2852039166}、{@code 0xA9FEA9FE}、{@code 0251.0376.0251.0376}、{@code 169.254.43322}。
     */
    static Long parseIpv4Literal(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length == 0 || parts.length > 4) {
            return null;
        }
        long[] nums = new long[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            if (p.isEmpty()) {
                return null;
            }
            int radix = 10;
            if (p.startsWith("0x") || p.startsWith("0X")) {
                radix = 16;
                p = p.substring(2);
                if (p.isEmpty()) {
                    return null;
                }
            } else if (p.length() > 1 && p.startsWith("0")) {
                radix = 8;
            }
            long n;
            try {
                n = Long.parseLong(p, radix);
            } catch (NumberFormatException e) {
                return null;
            }
            if (n < 0 || n > 0xFFFFFFFFL) {
                return null;
            }
            nums[i] = n;
        }
        switch (parts.length) {
            case 1:
                return nums[0];
            case 2:
                return (nums[0] <= 0xFF && nums[1] <= 0xFFFFFF) ? (nums[0] << 24) | nums[1] : null;
            case 3:
                return (nums[0] <= 0xFF && nums[1] <= 0xFF && nums[2] <= 0xFFFF)
                        ? (nums[0] << 24) | (nums[1] << 16) | nums[2] : null;
            case 4:
                for (long n : nums) {
                    if (n > 0xFF) {
                        return null;
                    }
                }
                return (nums[0] << 24) | (nums[1] << 16) | (nums[2] << 8) | nums[3];
            default:
                return null;
        }
    }

    /* 公网地址判定 */

    public static boolean isPublic(InetAddress addr) {
        return isPublic(addr.getAddress());
    }

    static boolean isPublic(byte[] b) {
        if (b.length == 4) {
            return isPublicV4(b);
        }
        if (b.length != 16) {
            return false;
        }
        // ::ffff:a.b.c.d（IPv4-mapped）与 ::a.b.c.d（IPv4-compatible，已废弃）：
        // 解包出内嵌 IPv4 后按 IPv4 规则判定，堵住 ::ffff:169.254.169.254 这类绕过
        if (isV4Mapped(b) || isV4Compatible(b)) {
            return isPublicV4(new byte[]{b[12], b[13], b[14], b[15]});
        }
        return isPublicV6(b);
    }

    private static boolean isV4Mapped(byte[] b) {
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return b[10] == (byte) 0xFF && b[11] == (byte) 0xFF;
    }

    private static boolean isV4Compatible(byte[] b) {
        for (int i = 0; i < 12; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        // 排除 ::（未指定）与 ::1（回环），它们由 isPublicV6 处理
        return !(b[12] == 0 && b[13] == 0 && b[14] == 0 && (b[15] == 0 || b[15] == 1));
    }

    static boolean isPublicV4(byte[] b) {
        long ip = ((b[0] & 0xffL) << 24) | ((b[1] & 0xffL) << 16) | ((b[2] & 0xffL) << 8) | (b[3] & 0xffL);
        return !inRange(ip, 0x00000000L, 8)      // 0.0.0.0/8
                && !inRange(ip, 0x0A000000L, 8)  // 10.0.0.0/8
                && !inRange(ip, 0x64400000L, 10) // 100.64.0.0/10 CGNAT
                && !inRange(ip, 0x7F000000L, 8)  // 127.0.0.0/8
                && !inRange(ip, 0xA9FE0000L, 16) // 169.254.0.0/16 链路本地/云元数据
                && !inRange(ip, 0xAC100000L, 12) // 172.16.0.0/12
                && !inRange(ip, 0xC0000000L, 24) // 192.0.0.0/24
                && !inRange(ip, 0xC0000200L, 24) // 192.0.2.0/24 TEST-NET-1
                && !inRange(ip, 0xC0586300L, 24) // 192.88.99.0/24
                && !inRange(ip, 0xC0A80000L, 16) // 192.168.0.0/16
                && !inRange(ip, 0xC6120000L, 15) // 198.18.0.0/15
                && !inRange(ip, 0xC6336400L, 24) // 198.51.100.0/24 TEST-NET-2
                && !inRange(ip, 0xCB007100L, 24) // 203.0.113.0/24 TEST-NET-3
                && !inRange(ip, 0xE0000000L, 4)  // 224.0.0.0/4 组播
                && !inRange(ip, 0xF0000000L, 4); // 240.0.0.0/4 保留（含 255.255.255.255）
    }

    static boolean isPublicV6(byte[] b) {
        if (allZero(b)) {
            return false; // :: 未指定
        }
        if (isLoopbackV6(b)) {
            return false; // ::1
        }
        int b0 = b[0] & 0xff;
        int b1 = b[1] & 0xff;
        int b2 = b[2] & 0xff;
        int b3 = b[3] & 0xff;
        if ((b0 & 0xFE) == 0xFC) {
            return false; // fc00::/7 ULA
        }
        if (b0 == 0xFE && (b1 & 0xC0) == 0x80) {
            return false; // fe80::/10 链路本地
        }
        if (b0 == 0xFF) {
            return false; // ff00::/8 组播
        }
        if (b0 == 0x20 && b1 == 0x02) {
            return false; // 2002::/16 6to4
        }
        if (b0 == 0x20 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) {
            return false; // 2001::/32 Teredo
        }
        if (b0 == 0x20 && b1 == 0x01 && b2 == 0x0D && b3 == 0xB8) {
            return false; // 2001:db8::/32 文档保留
        }
        if (b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B) {
            return false; // 64:ff9b::/96 NAT64 知名前缀
        }
        return true;
    }

    private static boolean allZero(byte[] b) {
        for (byte value : b) {
            if (value != 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean isLoopbackV6(byte[] b) {
        for (int i = 0; i < 15; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return b[15] == 1;
    }

    private static boolean inRange(long ip, long network, int prefix) {
        long mask = (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
        return (ip & mask) == (network & mask);
    }
}
