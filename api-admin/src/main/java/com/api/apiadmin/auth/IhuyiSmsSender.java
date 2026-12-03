package com.api.apiadmin.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;

/** 互亿无线验证码通知短信（Submit，APIKEY 动态密码模式）。 */
@Slf4j
@Component
@ConditionalOnProperty(name = "auth.verification.sms.provider", havingValue = "ihuyi")
public class IhuyiSmsSender implements SmsSender {
    private final AuthProperties.Ihuyi config;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    public IhuyiSmsSender(AuthProperties properties, ObjectMapper objectMapper) {
        this.config = properties.getSms().getIhuyi();
        this.objectMapper = objectMapper;
    }

    @Override
    public void send(String phoneE164, String code, String purpose) {
        String mobile = normalizeMobile(phoneE164);
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String password = md5(config.getAccount() + config.getApiKey() + mobile + code + timestamp);
        String form = "account=" + enc(config.getAccount())
                + "&password=" + enc(password)
                + "&mobile=" + enc(mobile)
                + "&templateid=" + enc(config.getTemplateId())
                + "&content=" + enc(code)
                + "&time=" + enc(timestamp)
                + "&format=json";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(config.getEndpoint()))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode body = objectMapper.readTree(response.body());
            String resultCode = body.path("code").asText();
            if (response.statusCode() != 200 || !"2".equals(resultCode)) {
                log.error("ihuyi sms send failed: status={}, code={}, msg={}", response.statusCode(), resultCode, body.path("msg").asText());
                throw new IllegalStateException("短信发送失败：" + body.path("msg").asText());
            }
            log.info("ihuyi sms sent: phone={}, purpose={}, smsid={}", mask(mobile), purpose, body.path("smsid").asText());
        } catch (Exception e) {
            log.error("ihuyi sms send exception: phone={}, purpose={}", mask(mobile), purpose, e);
            if (e instanceof IllegalStateException) throw (IllegalStateException) e;
            throw new IllegalStateException("短信发送失败", e);
        }
    }

    private String normalizeMobile(String phoneE164) {
        String value = phoneE164 == null ? "" : phoneE164.trim();
        if (value.startsWith("+86")) value = value.substring(3);
        else if (value.startsWith("86") && value.length() > 11) value = value.substring(2);
        return value;
    }

    private String md5(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(32);
            for (byte b : digest) result.append(String.format("%02x", b));
            return result.toString();
        } catch (Exception e) {
            throw new IllegalStateException("短信签名失败", e);
        }
    }

    private String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private String mask(String value) {
        if (value == null || value.length() < 7) return "****";
        return value.substring(0, 3) + "****" + value.substring(value.length() - 4);
    }
}
