package com.api.apiadmin.auth;

/**
 * 短信发送抽象。业务代码只依赖 {@link VerificationSender}，具体短信供应商
 * （互亿无线 / 阿里云 / 腾讯云 / 本地日志）通过 {@code auth.verification.sms.provider} 切换，
 * 彼此解耦，便于接入新供应商。
 */
public interface SmsSender {
    void send(String phoneE164, String code, String purpose);
}
