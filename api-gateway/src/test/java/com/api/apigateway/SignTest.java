package com.api.apigateway;

public class SignTest {
    public static void main(String[] args) {
        // 历史遗留的「数据库真实 accessKey / secretKey」已移除以免密钥泄露（gitleaks 门禁会拦截）。
        // 如需本地验证签名，请从 Nacos 配置中心读取密钥，切勿硬编码到代码里。
        System.out.println("SignTest 已停用：禁止在代码中硬编码密钥，请从配置中心读取。");
    }
}