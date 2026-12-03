package com.api.apiadmin.auth;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 验证码发送统一入口：按渠道路由。
 * <ul>
 *   <li>PHONE → {@link SmsSender}（按 provider 切换阿里云/腾讯云/日志）</li>
 *   <li>EMAIL → SMTP（{@code deliveryMode=smtp}）或本地日志（开发）</li>
 * </ul>
 * 业务代码只依赖 {@link VerificationSender}，不感知具体供应商。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConfigurableVerificationSender implements VerificationSender {

    private static final Map<String, String> PURPOSE_LABEL = Map.of(
            "REGISTER", "注册",
            "LOGIN", "登录",
            "RESET_PASSWORD", "找回密码",
            "BIND_PHONE", "绑定手机",
            "BIND_EMAIL", "绑定邮箱");

    private final AuthProperties properties;
    private final SmsSender smsSender;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    @Override
    public void send(String channel, String target, String code, String purpose) {
        if ("PHONE".equals(channel)) {
            smsSender.send(target, code, purpose);
            return;
        }
        if ("EMAIL".equals(channel) && "smtp".equalsIgnoreCase(properties.getDeliveryMode())) {
            JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
            if (mailSender != null) {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setTo(target);
                message.setSubject("API 平台验证码");
                message.setText("您的【" + PURPOSE_LABEL.getOrDefault(purpose, purpose)
                        + "】验证码为 " + code + "，有效期 5 分钟。请勿向任何人透露。");
                if (mailSender instanceof JavaMailSenderImpl impl
                        && impl.getUsername() != null && !impl.getUsername().isBlank()) {
                    message.setFrom(impl.getUsername());
                }
                mailSender.send(message);
                return;
            }
            log.warn("deliveryMode=smtp 但未配置 spring.mail.host，验证码退化为日志输出");
        }
        // 开发环境：仅写入日志，生产环境务必使用 smtp 通道。
        log.warn("[DEV ONLY] verification code: channel={}, target={}, purpose={}, code={}",
                channel, mask(target), purpose, code);
    }

    private String mask(String target) {
        if (target == null || target.length() <= 4) return "****";
        return target.substring(0, 2) + "****" + target.substring(target.length() - 2);
    }
}
