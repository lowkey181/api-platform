package com.api.apiadmin.auth;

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
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 阿里云短信（dysmsapi SendSms，签名算法 HMAC-SHA1 / SignatureVersion 1.0）。
 * 通过 {@code auth.verification.sms.provider=aliyun} 启用，
 * 密钥仅从环境变量注入（见 application.yaml 的占位符），不得明文写进配置文件。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "auth.verification.sms.provider", havingValue = "aliyun")
public class AliyunSmsSender implements SmsSender {

    private static final String VERSION = "2017-05-25";
    private static final String ACTION = "SendSms";

    private final AuthProperties.Sms config;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public AliyunSmsSender(AuthProperties properties) {
        this.config = properties.getSms();
    }

    @Override
    public void send(String phoneE164, String code, String purpose) {
        String phone = toChinaMobile(phoneE164);
        Map<String, String> params = new TreeMap<>();
        params.put("AccessKeyId", config.getAccessKeyId());
        params.put("Action", ACTION);
        params.put("Format", "JSON");
        params.put("PhoneNumbers", phone);
        params.put("RegionId", config.getRegionId());
        params.put("SignName", config.getSignName());
        params.put("SignatureMethod", "HMAC-SHA1");
        params.put("SignatureNonce", UUID.randomUUID().toString());
        params.put("SignatureVersion", "1.0");
        params.put("TemplateCode", config.getTemplateCode());
        params.put("TemplateParam", "{\"code\":\"" + code + "\"}");
        params.put("Timestamp", ZonedDateTime.now(ZoneOffset.UTC)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")));
        params.put("Version", VERSION);

        String signature = sign(params);
        params.put("Signature", signature);

        try {
            URI uri = URI.create("https://" + config.getEndpoint() + "/?" + toQueryString(params));
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).GET().build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            String body = response.body();
            if (body.contains("\"Code\":\"OK\"") || body.contains("\"Code\": \"OK\"")) {
                log.info("aliyun sms sent: phone={}, purpose={}", mask(phone), purpose);
            } else {
                log.error("aliyun sms send failed: status={}, body={}", response.statusCode(), body);
                throw new IllegalStateException("短信发送失败");
            }
        } catch (Exception e) {
            log.error("aliyun sms send exception: phone={}, purpose={}", mask(phone), purpose, e);
            if (e instanceof IllegalStateException) throw (IllegalStateException) e;
            throw new IllegalStateException("短信发送失败", e);
        }
    }

    private String sign(Map<String, String> params) {
        String canonicalized = toQueryString(new TreeMap<>(params)); // already sorted
        String stringToSign = "GET&" + percentEncode("/") + "&" + percentEncode(canonicalized);
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec((config.getAccessKeySecret() + "&").getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return Base64.getEncoder().encodeToString(mac.doFinal(stringToSign.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("aliyun sms sign failed", e);
        }
    }

    private String toQueryString(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(percentEncode(e.getKey())).append('=').append(percentEncode(e.getValue()));
        }
        return sb.toString();
    }

    private String percentEncode(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder();
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append('%').append(String.format("%02X", c));
            }
        }
        return sb.toString();
    }

    /** E.164（如 +8613800138000）转国内 11 位号码；其他国际号原样返回。 */
    private String toChinaMobile(String e164) {
        String v = e164 == null ? "" : e164;
        while (v.startsWith("+")) v = v.substring(1);
        if (v.startsWith("86") && v.length() > 10) v = v.substring(2);
        return v;
    }

    private String mask(String target) {
        if (target == null || target.length() <= 4) return "****";
        return target.substring(0, 3) + "****" + target.substring(target.length() - 4);
    }
}
