package com.api.apiadmin.controller;

import com.api.apiadmin.auth.AuthService;
import com.api.apiadmin.config.Result;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;

    /**
     * 是否信任 X-Forwarded-For：直连公网时必须 false（否则伪造请求头即可绕过 IP 限流）；
     * 固定代理后可置 true（APP_TRUST_PROXY_HEADERS=true）。
     */
    @Value("${app.trust-proxy-headers:false}")
    private boolean trustProxyHeaders;

    @PostMapping("/codes/send")
    public Result<Void> sendCode(@RequestParam String channel, @RequestParam String target,
                                 @RequestParam String purpose, HttpServletRequest request) {
        return authService.sendCode(channel, target, purpose, resolveClientIp(request), resolveDeviceId(request));
    }

    @PostMapping("/register")
    public Result<String> register(@RequestParam String channel, @RequestParam String target,
                                   @RequestParam String code,
                                   @RequestParam String password) {
        // 通过兼容重载保留旧调用方契约，用户名仍由服务端生成。
        return authService.register(channel, target, code, null, password);
    }

    @PostMapping("/login/password")
    public Result<String> passwordLogin(@RequestParam String account, @RequestParam String password,
                                        HttpServletRequest request) {
        return authService.passwordLogin(account, password, resolveClientIp(request));
    }

    @PostMapping("/login/code")
    public Result<String> codeLogin(@RequestParam String channel, @RequestParam String target,
                                    @RequestParam String code, HttpServletRequest request) {
        return authService.codeLogin(channel, target, code, resolveClientIp(request));
    }

    @PostMapping("/password/reset")
    public Result<String> resetPassword(@RequestParam String channel, @RequestParam String target,
                                        @RequestParam String code, @RequestParam String password) {
        return authService.resetPassword(channel, target, code, password);
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/bind/phone")
    public Result<String> bindPhone(@RequestParam String target, @RequestParam String code) {
        return authService.bindPhone(currentUserId(), target, code);
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/bind/email")
    public Result<String> bindEmail(@RequestParam String target, @RequestParam String code) {
        return authService.bindEmail(currentUserId(), target, code);
    }

    private Long currentUserId() {
        return (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    private String resolveClientIp(HttpServletRequest request) {
        // 不信任代理时只用连接层地址，避免 XFF 伪造绕过 IP 限流。
        if (!trustProxyHeaders) {
            return request.getRemoteAddr();
        }
        String ip = request.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isBlank() && !"unknown".equalsIgnoreCase(ip)) {
            int idx = ip.indexOf(',');
            return (idx > 0 ? ip.substring(0, idx) : ip).trim();
        }
        ip = request.getHeader("X-Real-IP");
        if (ip != null && !ip.isBlank() && !"unknown".equalsIgnoreCase(ip)) {
            return ip.trim();
        }
        return request.getRemoteAddr();
    }

    private String resolveDeviceId(HttpServletRequest request) {
        String deviceId = request.getHeader("X-Device-Id");
        return (deviceId == null || deviceId.isBlank()) ? null : deviceId;
    }
}
