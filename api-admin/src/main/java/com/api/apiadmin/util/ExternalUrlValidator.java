package com.api.apiadmin.util;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * 外部接口地址（externalUrl）的上架期基础校验。
 *
 * <p>只做"语法层"校验：协议、主机名、IP 字面量、特殊主机名。
 * 完整的 SSRF 防护（DNS 解析逐地址校验、白名单、禁重定向、限体积）
 * 在网关运行时的 EgressGuard 执行——上架时的 DNS 结果不代表运行时结果，
 * 因此这里不解析 DNS，两道防线职责分离。</p>
 */
public final class ExternalUrlValidator {

    private ExternalUrlValidator() {
    }

    /**
     * 校验 externalUrl，返回错误信息；合法时返回 null。
     *
     * <p>注意：网关运行时 EgressGuard 默认仅放行 https/443（可在网关配置放宽）。
     * 上架期这里保留 http 语法通过以便 fail-fast 之外的兼容场景，但建议生产只用 https；
     * 端口/长度等明显非法项在这里直接拦截。</p>
     */
    public static String validate(String url) {
        if (url == null || url.isBlank()) {
            return "外部接口必须提供 externalUrl";
        }
        if (url.trim().length() > 2048) {
            return "externalUrl 长度超限";
        }
        URI uri;
        try {
            uri = new URI(url.trim());
        } catch (URISyntaxException e) {
            return "externalUrl 格式非法";
        }
        if (uri.getUserInfo() != null) {
            return "externalUrl 不允许包含用户信息(user@host)";
        }
        if (uri.getRawFragment() != null) {
            return "externalUrl 不允许包含 fragment(#)";
        }
        String scheme = uri.getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
            return "externalUrl 仅支持 http/https";
        }
        // 端口 fail-fast：运行时 EgressGuard 默认仅允许 443（+配置），非法端口上架期直接拦截。
        int port = uri.getPort();
        if (port != -1 && (port <= 0 || port > 65535)) {
            return "externalUrl 端口非法: " + port;
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return "externalUrl 缺少主机名或主机名非法";
        }
        host = host.toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.indexOf('%') >= 0) {
            return "externalUrl 主机名不允许百分号编码";
        }
        // 拒绝一切 IP 字面量（IPv6、点分 IPv4、inet_aton 风格的十进制/八进制/十六进制变体）
        if (host.indexOf(':') >= 0 || parseIpv4Literal(host) != null) {
            return "externalUrl 必须使用域名，不允许直接使用 IP 地址";
        }
        if (host.equals("localhost")
                || host.endsWith(".localhost")
                || host.endsWith(".local")
                || host.endsWith(".internal")
                || host.equals("metadata")
                || host.equals("metadata.google.internal")) {
            return "externalUrl 主机名不被允许: " + host;
        }
        return null;
    }

    /**
     * 运行期出网复检（精简版）：上架校验 + DNS 解析逐地址公网判定。
     * 网关 EgressPolicy 仍是主防线；Invoke/Agent 等直调路径调这里补一道，
     * 防“上架时合法、运行时重绑定到内网”。
     * 返回错误信息；合法时返回 null。
     */
    public static String validateRuntime(String url) {
        String basic = validate(url);
        if (basic != null) {
            return basic;
        }
        URI uri;
        try {
            uri = new URI(url.trim());
        } catch (URISyntaxException e) {
            return "externalUrl 格式非法";
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return "externalUrl 缺少主机名或主机名非法";
        }
        java.net.InetAddress[] addresses;
        try {
            addresses = java.net.InetAddress.getAllByName(host);
        } catch (java.net.UnknownHostException e) {
            return "域名无法解析: " + host;
        }
        if (addresses == null || addresses.length == 0) {
            return "域名无解析结果: " + host;
        }
        for (java.net.InetAddress addr : addresses) {
            if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isLinkLocalAddress()
                    || addr.isSiteLocalAddress() || addr.isMulticastAddress()) {
                return "目标解析到内网/保留地址: " + addr.getHostAddress();
            }
        }
        return null;
    }

    /**
     * 按 inet_aton / WHATWG URL 语义识别 IPv4 字面量（含 2852039166、0xA9FEA9FE、
     * 0251.0376.0251.0376、169.254.43322 等变体）。命中返回 32 位值，否则 null。
     * 与网关 EgressPolicy.parseIpv4Literal 保持一致。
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
}
