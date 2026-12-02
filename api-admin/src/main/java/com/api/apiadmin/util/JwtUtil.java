package com.api.apiadmin.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.Key;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

@Component
public class JwtUtil {

    @Value("${security.jwt-secret:}")
    private String configuredSecret;

    private Key signingKey() {
        String secret = configuredSecret;
        if (secret == null || secret.length() < 32) {
            throw new IllegalStateException("security.jwt-secret 未配置或长度不足32位");
        }
        return Keys.hmacShaKeyFor(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    // 生成 Token（加入角色）
    public String generateToken(Long userId, String username, String role) {
        return Jwts.builder()
                .setSubject(String.valueOf(userId))
                .claim("username", username)
                .claim("role", role)
                .setExpiration(new Date(System.currentTimeMillis() + 1000 * 60 * 60 * 2))
                .signWith(signingKey())
                .compact();
    }

    // 解析 Token：失败（过期/错误/伪造）返回 null，由调用方按 401 处理。
    public Claims parseToken(String token) {
        try {
            return Jwts.parserBuilder()
                    .setSigningKey(signingKey())
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
        } catch (Exception e) {
            // 解析失败（过期/错误/伪造）返回 null
            return null;
        }
    }
}
