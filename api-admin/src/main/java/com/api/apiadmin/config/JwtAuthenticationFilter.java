package com.api.apiadmin.config;

import cn.hutool.core.util.StrUtil;
import com.api.apiadmin.util.JwtUtil;
import io.jsonwebtoken.Claims;
import jakarta.annotation.Resource;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    @Resource
    private JwtUtil jwtUtil;
    @Resource(name = "stringRedisTemplate")
    // 登录服务使用 StringRedisTemplate 写入会话和黑名单；读取必须保持相同序列化格式。
    private StringRedisTemplate redisTemplate;

    /** 公开的认证和找回密码接口不校验已有登录令牌。 */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return "/auth/login/password".equals(path)
                || "/auth/login/code".equals(path)
                || "/auth/register".equals(path)
                || "/auth/codes/send".equals(path)
                || "/auth/password/reset".equals(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        // 获取请求头 token
        String token_Bearer  = request.getHeader("Authorization");
        // 没有 token 直接放行，走游客模式
        if (StrUtil.isBlank(token_Bearer)) {
            filterChain.doFilter(request, response);
            return;
        }
        String token = token_Bearer;
        if (token_Bearer.startsWith("Bearer ")){
            token = token_Bearer.substring(7);
        }

        // 解析 token
        Claims claims = jwtUtil.parseToken(token);
        if (claims == null) {
            response.setStatus(401);
            return;
        }
        Long userId;
        try {
            userId = Long.parseLong(claims.getSubject());
        } catch (NumberFormatException e) {
            // subject 非数字（脏数据/异常签发）按未授权处理，避免 500。
            response.setStatus(401);
            return;
        }
        String role = claims.get("role", String.class);

        // 检查 token 是否已被主动失效（Redis 黑名单）。Redis 故障时 fail-closed，避免登出令牌被继续使用。
        String blacklistKey = "jwt:blacklist:" + token;
        try {
            if (Boolean.TRUE.equals(redisTemplate.hasKey(blacklistKey))) {
                response.setStatus(401);
                return;
            }
        } catch (Exception e) {
            response.setStatus(401);
            return;
        }

        // Redis 中保存的是该用户当前有效会话。每次新登录、禁用账号或密码重置都会覆盖/删除它，
        // 从而让旧 JWT 立即失效，不再只能等两小时自然过期。
        try {
            String activeToken = redisTemplate.opsForValue().get("login:user:" + userId);
            if (activeToken == null || !java.security.MessageDigest.isEqual(
                    activeToken.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    token.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
                response.setStatus(401);
                return;
            }
        } catch (Exception e) {
            response.setStatus(401);
            return;
        }

        Collection<GrantedAuthority> authorities = new ArrayList<>();
        if ("ADMIN".equals(role)) {
            authorities.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
        } else {
            authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
        }
        // 把角色交给 Spring Security
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(userId, null, authorities); // 👈 加权限

        SecurityContextHolder.getContext().setAuthentication(authentication);

        // 放行
        filterChain.doFilter(request, response);
    }
}
