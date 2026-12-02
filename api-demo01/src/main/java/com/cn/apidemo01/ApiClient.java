package com.cn.apidemo01;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

public class ApiClient {
    public static void main(String[] args) throws Exception {
        String url = "http://localhost:8090/api/free-api/dog";
        String body = "{}";

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("accessKey", "qweqe")
                .header("sign", "<由 secretKey 经 HMAC-SHA256(accessKey+timestamp+nonce) 生成>")
                .header("timestamp", "<13位毫秒时间戳>")
                .header("nonce", "<8位随机串>")
                .header("Authorization", "Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIyIiwidXNlcm5hbWUiOiJ1c2VyIiwicm9sZSI6IlVTRVIiLCJleHAiOjE3ODk2MjExMTR9.KGMuohjAiVpGsRH6exoj8erZMKiOOZScpQ4WKQNB1Dc")
                .header("Content-Type", "application/json")
                .method("GET", HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> resp = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());
        System.out.println(resp.statusCode());
        System.out.println(resp.body());
    }
}