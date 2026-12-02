package com.api.apigateway.utils;

import cn.hutool.core.util.StrUtil;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/** API 请求签名工具。 */
public class SignUtil {

    /** 根据参数和密钥生成 HMAC-SHA256 签名。 */
    public static String sign(Map<String, String> paramMap, String secretKey) {
        try {
            // 按参数名排序，保证签名串稳定。
            Map<String, String> sortedMap = new TreeMap<>(paramMap);
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> entry : sortedMap.entrySet()) {
                String key = entry.getKey();
                String value = entry.getValue();
                if (StrUtil.isNotBlank(key) && StrUtil.isNotBlank(value)) {
                    sb.append(key).append("=").append(value).append("&");
                }
            }
            if (sb.length() > 0) {
                sb.deleteCharAt(sb.length() - 1);
            }
            String content = sb.toString();
            // 使用 UTF-8，与管理端保持一致。
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKeySpec = new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKeySpec);
            byte[] bytes = mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
            return byte2Hex(bytes);
        } catch (Exception e) {
            throw new RuntimeException("签名生成失败", e);
        }
    }


    /** 将字节数组编码为小写十六进制字符串。 */
    private static String byte2Hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            String hex = Integer.toHexString(b & 0xFF);
            if (hex.length() == 1) {
                sb.append("0");
            }
            sb.append(hex);
        }
        return sb.toString().toLowerCase();
    }
}
