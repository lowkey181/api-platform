package com.api.apiadmin.auth;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 开发环境短信发送：仅把验证码写入日志，不真正下发。
 * 通过 {@code auth.verification.sms.provider=log}（默认）启用，
 * 生产环境严禁使用该实现。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "auth.verification.sms.provider", havingValue = "log", matchIfMissing = true)
public class LogSmsSender implements SmsSender {

    @Override
    public void send(String phoneE164, String code, String purpose) {
        log.warn("[DEV ONLY] sms verification code: phone={}, purpose={}, code={}",
                mask(phoneE164), purpose, code);
    }

    private String mask(String target) {
        if (target == null || target.length() <= 4) return "****";
        return target.substring(0, 2) + "****" + target.substring(target.length() - 2);
    }
}
