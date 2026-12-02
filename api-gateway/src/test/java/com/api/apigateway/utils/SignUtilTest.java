package com.api.apigateway.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SignUtil 单元测试（确定性断言，不打印）。
 */
class SignUtilTest {

    private static final String SECRET = "test-secret-key-not-real";

    @Test
    @DisplayName("相同参数集合(乱序)生成相同签名 —— 验证 TreeMap 排序稳定性")
    void sign_isOrderIndependent() {
        Map<String, String> a = new TreeMap<>();
        a.put("accessKey", "ak1"); a.put("timestamp", "100"); a.put("nonce", "n1");
        Map<String, String> b = new TreeMap<>();
        b.put("nonce", "n1"); b.put("accessKey", "ak1"); b.put("timestamp", "100");

        assertThat(SignUtil.sign(a, SECRET)).isEqualTo(SignUtil.sign(b, SECRET));
    }

    @Test
    @DisplayName("不同 secretKey 得到不同签名")
    void sign_dependsOnSecret() {
        Map<String, String> p = Map.of("accessKey", "ak", "timestamp", "1", "nonce", "n");
        assertThat(SignUtil.sign(p, "secretA")).isNotEqualTo(SignUtil.sign(p, "secretB"));
    }

    @Test
    @DisplayName("空值参数被跳过，不影响签名")
    void sign_skipsBlankValues() {
        Map<String, String> p = new TreeMap<>();
        p.put("accessKey", "ak"); p.put("timestamp", "1"); p.put("nonce", "n");
        p.put("junk", ""); // 空值应被忽略
        String withJunk = SignUtil.sign(p, SECRET);
        p.remove("junk");
        assertThat(withJunk).isEqualTo(SignUtil.sign(p, SECRET));
    }

    @ParameterizedTest
    @CsvSource({"ak1,ts1,n1", "ak2,ts2,n2", "ak3,ts3,n3"})
    @DisplayName("签名输出为 64 位小写十六进制 (HMAC-SHA256)")
    void sign_outputFormat(String ak, String ts, String nonce) {
        String s = SignUtil.sign(Map.of("accessKey", ak, "timestamp", ts, "nonce", nonce), SECRET);
        assertThat(s).matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("null secretKey 抛 RuntimeException")
    void sign_nullSecretThrows() {
        Map<String, String> p = Map.of("accessKey", "ak", "timestamp", "1", "nonce", "n");
        assertThatThrownBy(() -> SignUtil.sign(p, null)).isInstanceOf(RuntimeException.class);
    }
}
