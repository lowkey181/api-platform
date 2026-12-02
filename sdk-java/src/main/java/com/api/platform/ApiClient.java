package com.api.platform;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;

public final class ApiClient {
    private final String accessKey, secretKey, baseUrl;
    private final Duration timeout;
    private final HttpClient httpClient;

    public ApiClient(String accessKey, String secretKey, String baseUrl) {
        this(accessKey, secretKey, baseUrl, Duration.ofSeconds(30));
    }

    public ApiClient(String accessKey, String secretKey, String baseUrl, Duration timeout) {
        if (isBlank(accessKey) || isBlank(secretKey) || isBlank(baseUrl)) throw new IllegalArgumentException("accessKey、secretKey 和 baseUrl 不能为空");
        if (timeout == null || timeout.isZero() || timeout.isNegative()) throw new IllegalArgumentException("timeout 必须大于 0");
        URI baseUri = URI.create(baseUrl);
        if (!("http".equalsIgnoreCase(baseUri.getScheme()) || "https".equalsIgnoreCase(baseUri.getScheme()))
                || baseUri.getHost() == null || baseUri.getUserInfo() != null) {
            throw new IllegalArgumentException("baseUrl 必须是无用户信息的 HTTP(S) 地址");
        }
        this.accessKey = accessKey; this.secretKey = secretKey; this.baseUrl = baseUrl.replaceAll("/+$", ""); this.timeout = timeout;
        this.httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    public HttpResponse<String> get(String path) { return request("GET", path, null); }
    public HttpResponse<String> post(String path, String jsonBody) { return request("POST", path, jsonBody); }
    public HttpResponse<String> put(String path, String jsonBody) { return request("PUT", path, jsonBody); }
    public HttpResponse<String> delete(String path) { return request("DELETE", path, null); }

    public HttpResponse<String> request(String method, String path, String body) {
        String timestamp = String.valueOf(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String canonical = "accessKey=" + accessKey + "&nonce=" + nonce + "&timestamp=" + timestamp;
        String sign = sign(canonical);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + (path.startsWith("/") ? path : "/" + path)))
                .timeout(timeout).header("accessKey", accessKey).header("timestamp", timestamp)
                .header("nonce", nonce).header("sign", sign);
        if (body == null) builder.method(method, HttpRequest.BodyPublishers.noBody());
        else builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        try {
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String detail = response.body() == null || response.body().isBlank() ? "" : "：" + response.body();
                throw new ApiPlatformException("API 请求失败：" + response.statusCode() + detail, response.statusCode(), response.body());
            }
            return response;
        } catch (ApiPlatformException e) { throw e; }
        catch (Exception e) { throw new ApiPlatformException("API 请求失败：" + e.getMessage()); }
    }

    private String sign(String value) {
        try { Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256")); return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new ApiPlatformException("生成 API 签名失败：" + e.getMessage()); }
    }
    private static boolean isBlank(String value) { return value == null || value.isBlank(); }
}
