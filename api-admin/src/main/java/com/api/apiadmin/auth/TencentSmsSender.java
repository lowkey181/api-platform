package com.api.apiadmin.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 腾讯云短信 SendSms，使用官方 TC3-HMAC-SHA256 签名协议。 */
@Slf4j
@Component
@ConditionalOnProperty(name = "auth.verification.sms.provider", havingValue = "tencent")
public class TencentSmsSender implements SmsSender {
    private static final String SERVICE = "sms";
    private static final String VERSION = "2021-01-11";
    private static final String ACTION = "SendSms";
    private final AuthProperties.Tencent config;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    public TencentSmsSender(AuthProperties properties, ObjectMapper objectMapper) {
        this.config = properties.getSms().getTencent();
        this.objectMapper = objectMapper;
    }

    @Override
    public void send(String phoneE164, String code, String purpose) {
        try {
            long timestamp = Instant.now().getEpochSecond();
            String payload = payload(phoneE164, code);
            String host = config.getEndpoint();
            String contentType = "application/json; charset=utf-8";
            String canonicalHeaders = "content-type:" + contentType + "\n" + "host:" + host + "\n";
            String signedHeaders = "content-type;host";
            String canonicalRequest = "POST\n/\n\n" + canonicalHeaders + "\n" + signedHeaders + "\n" + sha256(payload);
            String date = ZonedDateTime.ofInstant(Instant.ofEpochSecond(timestamp), ZoneOffset.UTC)
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
            String credentialScope = date + "/" + SERVICE + "/tc3_request";
            String stringToSign = "TC3-HMAC-SHA256\n" + timestamp + "\n" + credentialScope + "\n" + sha256(canonicalRequest);
            byte[] secretDate = hmac(("TC3" + config.getSecretKey()).getBytes(StandardCharsets.UTF_8), date);
            byte[] secretService = hmac(secretDate, SERVICE);
            byte[] secretSigning = hmac(secretService, "tc3_request");
            String signature = hex(hmac(secretSigning, stringToSign));
            String authorization = "TC3-HMAC-SHA256 Credential=" + config.getSecretId() + "/" + credentialScope
                    + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature;

            HttpRequest request = HttpRequest.newBuilder(URI.create("https://" + host))
                    .timeout(Duration.ofSeconds(8))
                    .header("Authorization", authorization)
                    .header("Content-Type", contentType)
                    .header("Host", host)
                    .header("X-TC-Action", ACTION)
                    .header("X-TC-Version", VERSION)
                    .header("X-TC-Timestamp", String.valueOf(timestamp))
                    .header("X-TC-Region", config.getRegion())
                    .header("X-TC-RequestClient", "api-platform")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200 || response.body().contains("\"Error\"")) {
                log.error("tencent sms send failed: status={}, body={}", response.statusCode(), response.body());
                throw new IllegalStateException("短信发送失败");
            }
            log.info("tencent sms sent: phone={}, purpose={}", mask(phoneE164), purpose);
        } catch (Exception e) {
            log.error("tencent sms send exception: phone={}, purpose={}", mask(phoneE164), purpose, e);
            if (e instanceof IllegalStateException) throw (IllegalStateException) e;
            throw new IllegalStateException("短信发送失败", e);
        }
    }

    private String payload(String phone, String code) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("SmsSdkAppId", config.getSmsSdkAppId());
        body.put("SignName", config.getSignName());
        body.put("TemplateId", config.getTemplateId());
        // 腾讯云模板通常将有效期写死在模板正文中，仅传入验证码参数 {1}。
        body.put("TemplateParamSet", new String[]{code});
        body.put("PhoneNumberSet", new String[]{phone});
        body.put("SessionContext", UUID.randomUUID().toString());
        return objectMapper.writeValueAsString(body);
    }

    private byte[] hmac(byte[] key, String value) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
    }

    private String sha256(String value) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) result.append(String.format("%02x", b));
        return result.toString();
    }

    private String mask(String value) {
        if (value == null || value.length() < 7) return "****";
        return value.substring(0, 3) + "****" + value.substring(value.length() - 4);
    }
}
