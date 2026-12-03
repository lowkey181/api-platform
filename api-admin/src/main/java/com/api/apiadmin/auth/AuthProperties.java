package com.api.apiadmin.auth;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.annotation.PostConstruct;

@Slf4j
@Data
@ConfigurationProperties(prefix = "auth.verification")
public class AuthProperties {
    /** 验证码投递方式：log 或 smtp。 */
    private String deliveryMode = "log";
    private long codeExpireSeconds = 300;
    private long sendCooldownSeconds = 60;
    /** 同一验证码最多允许的错误校验次数，超过即作废。 */
    private int maxCodeAttempts = 5;
    /** 单个目标（手机/邮箱）每日发送上限。 */
    private int dailySendLimit = 10;
    /** 单个 IP 每日发送上限。 */
    private int ipDailySendLimit = 50;
    /** 登录失败按「账号+IP」维度触发的锁定阈值与窗口。 */
    private int loginFailLimit = 5;
    private long loginFailWindowSeconds = 900;

    private Sms sms = new Sms();

    /** 使用日志投递时发出提示；不阻止开发环境启动。 */
    @PostConstruct
    public void warnIfLogMode() {
        if ("log".equalsIgnoreCase(deliveryMode)) {
            log.warn("auth.verification.delivery-mode=log：邮件验证码仅写日志，生产请切 smtp");
        }
        if (sms != null && "log".equalsIgnoreCase(sms.getProvider())) {
            log.warn("auth.verification.sms.provider=log：短信验证码仅写日志，生产请切 ihuyi/aliyun/tencent");
        }
    }

    @Data
    public static class Sms {
        /** log（开发） | ihuyi（生产）。 */
        private String provider = "log";
        private String accessKeyId;
        private String accessKeySecret;
        private String signName;
        private String templateCode;
        private String endpoint = "dysmsapi.aliyuncs.com";
        private String regionId = "cn-hangzhou";
        private Tencent tencent = new Tencent();
        private Ihuyi ihuyi = new Ihuyi();
    }

    @Data
    public static class Tencent {
        private String secretId;
        private String secretKey;
        private String smsSdkAppId;
        private String signName;
        private String templateId;
        private String region = "ap-guangzhou";
        private String endpoint = "sms.tencentcloudapi.com";
    }

    @Data
    public static class Ihuyi {
        private String account;
        private String apiKey;
        private String templateId = "1";
        private String endpoint = "https://106.ihuyi.com/webservice/sms.php?method=Submit";
    }
}
