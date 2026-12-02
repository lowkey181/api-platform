package com.api.apiadmin.controller.gateway;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.App;
import com.api.apiadmin.entity.dto.SignRequest;
import com.api.apiadmin.service.AppService;
import com.api.apiadmin.util.HmacSHA256Utils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class GatewayController {
    @Autowired
    private AppService appService;

    @PostMapping("/sign/generate")
    public SaResult generateSign(@RequestBody SignRequest request) {
        String accessKey = request.getAccessKey();
        String timestamp = request.getTimestamp();
        String nonce = request.getNonce();

        // 根据 accessKey 查 secretKey
        App app = appService.getByAccessKey(accessKey);
        if (app == null) {
            return SaResult.get(404, "应用不存在", null);
        }
        // 签名即身份：只能为自己的应用生成签名，防止拿他人 accessKey 冒充调用。
        var authentication = org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication();
        Long userId = authentication != null && authentication.getPrincipal() instanceof Long
                ? (Long) authentication.getPrincipal() : null;
        boolean admin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        if (!admin && (userId == null || !userId.equals(app.getUserId()))) {
            return SaResult.get(403, "无权操作该应用", null);
        }
        String secretKey = app.getSecretKey();

        // 与网关 SignFilter 保持一致：按参数名排序后拼接再进行 HMAC-SHA256。
        String canonical = "accessKey=" + accessKey + "&nonce=" + nonce + "&timestamp=" + timestamp;
        String sign = HmacSHA256Utils.encrypt(canonical, secretKey);

        // 把 sign 返回给前端
        return SaResult.ok(sign);
    }
}
