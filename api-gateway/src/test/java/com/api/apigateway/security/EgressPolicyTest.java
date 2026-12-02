package com.api.apigateway.security;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EgressPolicy 单元测试（注入 fake DNS 解析器，离线可跑）。
 * 对应 SECURITY_DESIGN_EGRESS_20260918.md 验收用例 1-6 及 DNS 层判定。
 */
class EgressPolicyTest {

    private static final Set<String> SCHEMES = Set.of("https");
    private static final Set<Integer> PORTS = Set.of(443);
    private static final EgressPolicy.Resolver PUBLIC =
            host -> new InetAddress[]{InetAddress.getByName("8.8.8.8")};

    private static EgressPolicy.Decision check(String url) {
        return EgressPolicy.check(url, SCHEMES, PORTS, null, PUBLIC);
    }

    private static EgressPolicy.Decision check(String url, EgressPolicy.Resolver resolver) {
        return EgressPolicy.check(url, SCHEMES, PORTS, null, resolver);
    }

    @Test
    void rejectsMetadataIpLiteral() {
        assertFalse(check("http://169.254.169.254/latest/meta-data/").allowed());
        assertFalse(check("https://169.254.169.254/").allowed());
    }

    @Test
    void rejectsIpLiteralVariants() {
        assertFalse(check("https://0xA9FEA9FE/").allowed());          // 十六进制
        assertFalse(check("https://2852039166/").allowed());          // 十进制
        assertFalse(check("https://0251.0376.0251.0376/").allowed()); // 八进制
        assertFalse(check("https://169.254.43322/").allowed());       // inet_aton 三段式
        assertFalse(check("https://[::1]/").allowed());               // IPv6 字面量
    }

    @Test
    void rejectsUserinfoFragmentAndBadPort() {
        assertFalse(check("https://evil.com@127.0.0.1/").allowed());
        assertFalse(check("https://example.com/#frag").allowed());
        assertFalse(check("https://api-admin:9002/actuator/env").allowed());
        assertFalse(check("https://example.com:8080/").allowed());
        assertFalse(check("http://example.com/").allowed()); // 默认仅 https
    }

    @Test
    void rejectsSpecialHostnames() {
        assertFalse(check("https://localhost/").allowed());
        assertFalse(check("https://svc.internal/").allowed());
        assertFalse(check("https://metadata.google.internal/").allowed());
    }

    @Test
    void rejectsPrivateResolution() throws Exception {
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("169.254.169.254")}).allowed());
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("10.0.0.5")}).allowed());
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("172.16.0.1")}).allowed());
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("192.168.1.1")}).allowed());
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("127.0.0.1")}).allowed());
    }

    @Test
    void rejectsIpv4MappedBypass() throws Exception {
        // ::ffff:169.254.169.254 —— 只查 IPv4 网段的实现会漏掉的一类
        byte[] mapped = new byte[]{
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xff, (byte) 0xff,
                (byte) 169, (byte) 254, (byte) 169, (byte) 254};
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByAddress(mapped)}).allowed());
    }

    @Test
    void rejectsIpv6SpecialRanges() throws Exception {
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("::1")}).allowed());
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("fc00::1")}).allowed());
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("fe80::1")}).allowed());
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("2002:a9fe:a9fe::")}).allowed());
    }

    @Test
    void allResolvedRecordsMustBePublic() throws Exception {
        // 一公网 + 一内网：必须拒绝
        assertFalse(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("8.8.8.8"),
                        InetAddress.getByName("169.254.169.254")}).allowed());
        // 全公网：放行
        assertTrue(check("https://x.example/",
                h -> new InetAddress[]{InetAddress.getByName("8.8.8.8"),
                        InetAddress.getByName("1.1.1.1")}).allowed());
    }

    @Test
    void allowlistSemantics() {
        List<String> allowlist = List.of("example.com");
        assertTrue(EgressPolicy.check("https://api.example.com/", SCHEMES, PORTS, allowlist, PUBLIC).allowed());
        assertTrue(EgressPolicy.check("https://example.com/", SCHEMES, PORTS, allowlist, PUBLIC).allowed());
        assertFalse(EgressPolicy.check("https://other.com/", SCHEMES, PORTS, allowlist, PUBLIC).allowed());
        assertFalse(EgressPolicy.check("https://notexample.com/", SCHEMES, PORTS, allowlist, PUBLIC).allowed());
    }
}
