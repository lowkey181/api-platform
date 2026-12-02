package com.api.apiservice.freeapi;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 免费第三方接口的基础地址配置（无需密钥）。
 * 在 application.yaml 的 free-api 节点下维护，便于随时替换或扩展。
 */
@Data
@Component
@ConfigurationProperties(prefix = "free-api")
public class FreeApiProperties {

    /** Open-Meteo 实时天气 */
    private String openMeteo;

    /** Dog CEO 随机狗狗图片 */
    private String dog;

    /** Cat Fact 随机猫咪冷知识 */
    private String catFact;

    /** Agify 根据姓名猜测年龄 */
    private String agify;

    /** JSONPlaceholder 示例用户列表 */
    private String users;

    /** Official Joke API 随机笑话 */
    private String joke;

    /** YesNo 随机 yes/no 回答（带 GIF） */
    private String yesNo;
}
