package com.api.apiadmin.config;


import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.alipay.api.response.AlipayTradeRefundResponse;
import com.api.apiadmin.entity.OrderInfo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


/**
 * 支付宝（电脑网站支付）客户端封装。
 *
 * <p>注意：{@code pageExecute} 只是在本地拼装并签名，<b>不会向支付宝发起 HTTP 请求</b>，
 * 返回的是一段带 action 的 HTML 表单。因此"参数错误"不会在服务端抛异常，
 * 而是在浏览器提交表单后才由支付宝收银台报错——所以这里的重点是把
 * <b>配置缺失</b>和<b>返回值异常</b>在服务端就拦住并给出明确原因。</p>
 */
@ConfigurationProperties(prefix = "alipay")
@Component
@Data
public class AlipayTemplate {

    private static final Logger log = LoggerFactory.getLogger(AlipayTemplate.class);

    private static final ObjectMapper JSON = new ObjectMapper();
    /** 电脑网站支付产品码 */
    private static final String PRODUCT_CODE = "FAST_INSTANT_TRADE_PAY";
    /** 支付宝 subject 字段长度上限 */
    private static final int SUBJECT_MAX_LENGTH = 200;

    // 应用ID,您的APPID，收款账号既是您的APPID对应支付宝账号
    @Value("${alipay.appId:}")
    public String appId;

    // 支付宝开放平台生成的应用私钥（PKCS8 格式）。
    @Value("${alipay.merchantPrivateKey:}")
    public String merchantPrivateKey;

    // 支付宝公钥,对应APPID下的支付宝公钥。
    @Value("${alipay.alipayPublicKey:}")
    public String alipayPublicKey;

    // 支付宝异步通知地址。
    @Value("${alipay.notifyUrl:}")
    public String notifyUrl;

    //同步通知，支付成功，一般跳转到成功页
    @Value("${alipay.returnUrl:}")
    public String returnUrl;

    // 签名方式
    @Value("${alipay.signType:RSA2}")
    private String signType;

    // 字符编码格式
    @Value("${alipay.charset:utf-8}")
    private String charset;

    //订单超时时间；支付宝要求不小于 1m，生产建议 15m~30m
    @Value("${alipay.timeoutExpress:15m}")
    private String timeoutExpress = "15m";

    // 支付宝网关。
    // 沙箱（本项目默认）：https://openapi-sandbox.dl.alipaydev.com/gateway.do
    // 正式（本项目不商用，仅作为可切换项保留）：https://openapi.alipay.com/gateway.do
    @Value("${alipay.gatewayUrl:https://openapi-sandbox.dl.alipaydev.com/gateway.do}")
    public String gatewayUrl;

    /** AlipayClient 内部会解析 RSA 私钥，按请求创建开销很大，这里只建一次后复用 */
    private volatile AlipayClient alipayClient;

    /** 启动时校验支付配置，避免在创建支付表单时才暴露配置错误。 */
    @PostConstruct
    public void init() {
        List<String> missing = new ArrayList<>();
        if (isBlank(appId)) missing.add("ALIPAY_APP_ID");
        if (isBlank(merchantPrivateKey)) missing.add("ALIPAY_MERCHANT_PRIVATE_KEY");
        if (isBlank(notifyUrl)) missing.add("ALIPAY_NOTIFY_URL");
        if (isBlank(returnUrl)) missing.add("ALIPAY_RETURN_URL");

        if (!missing.isEmpty()) {
            log.error("支付宝支付未配置完成，点击购买会失败。缺失的环境变量：{}；当前 appId={}、私钥={}、notifyUrl={}、returnUrl={}",
                    missing,
                    isBlank(appId) ? "(空)" : appId,
                    isBlank(merchantPrivateKey) ? "(空)" : "已配置(" + merchantPrivateKey.length() + " 字符)",
                    isBlank(notifyUrl) ? "(空)" : notifyUrl,
                    isBlank(returnUrl) ? "(空)" : returnUrl);
        } else {
            log.info("支付宝支付已启用：环境={}，appId={}，网关={}，订单超时={}",
                    isSandbox() ? "沙箱" : "正式", appId, gatewayUrl, timeoutExpress);
        }

        // 本项目不商用，固定走沙箱：所以"沙箱"是正常态，反倒是指向正式时才需要提醒
        if (isSandbox()) {
            log.info("支付宝运行在【沙箱】环境（本项目不商用，不产生真实资金流）：{}", gatewayUrl);
        } else {
            log.warn("当前指向支付宝【正式】网关：{}。本项目不商用，正常应使用沙箱；"
                    + "若要切回，把 ALIPAY_GATEWAY_URL 设为 https://openapi-sandbox.dl.alipaydev.com/gateway.do", gatewayUrl);
        }
        if (!isBlank(appId) && !appId.startsWith("9021000")) {
            log.warn("appId={} 不是沙箱应用 ID（沙箱以 9021000 开头）。沙箱网关不接受正式 APPID，"
                    + "下单会被支付宝拒绝，请到支付宝开放平台沙箱控制台取沙箱 APPID", appId);
        }
        if (isBlank(alipayPublicKey)) {
            log.warn("未配置支付宝公钥（ALIPAY_PUBLIC_KEY），异步通知验签会失败，"
                    + "表现为：支付成功后额度不到账（订单状态不会被更新）");
        }
        if (!isBlank(notifyUrl) && !notifyUrl.startsWith("https://")) {
            log.warn("notifyUrl 不是 https（当前 {}）。支付宝要求异步通知地址为公网可访问的 https，"
                    + "localhost 收不到回调，本地开发需用内网穿透", notifyUrl);
        }
    }

    public String pay(OrderInfo order) throws AlipayApiException {
        return pay(order, null);
    }

    /**
     * 生成支付表单 HTML。
     *
     * @param subject 收银台展示的商品标题；为空时用订单号兜底
     */
    public String pay(OrderInfo order, String subject) throws AlipayApiException {
        assertConfigured();
        if (order == null || isBlank(order.getOrderNo())) {
            throw new AlipayApiException("订单号缺失，无法发起支付");
        }
        if (order.getTotalAmount() == null || order.getTotalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new AlipayApiException("订单金额无效，无法发起支付");
        }

        AlipayTradePagePayRequest alipayRequest = new AlipayTradePagePayRequest();
        alipayRequest.setReturnUrl(returnUrl);
        alipayRequest.setNotifyUrl(notifyUrl);
        alipayRequest.setBizContent(buildBizContent(order, subject));

        String form;
        try {
            form = client().pageExecute(alipayRequest).getBody();
        } catch (AlipayApiException e) {
            throw e;
        } catch (RuntimeException e) {
            // SDK 在私钥/证书异常时会把 AlipayApiException 包进一排 RuntimeException 抛出，
            // 这里解包成受检异常，交给上层按"支付网关错误"处理，而不是掉进兜底的 500。
            throw new AlipayApiException(describeFailure(e), e);
        }
        if (form == null || !form.contains("<form")) {
            // 未返回支付表单时终止请求，避免将无效响应交给浏览器。
            throw new AlipayApiException("支付宝未返回可用的支付表单，响应片段：" + abbreviate(form));
        }
        log.info("支付表单已生成：订单号={}，金额={}，网关={}",
                order.getOrderNo(), order.getTotalAmount(), gatewayHost());
        return form;
    }

    /**
     * 发起退款。
     *
     * <p>与 {@link #pay} 不同：{@code execute()} 是<b>真的向支付宝发 HTTP 请求</b>，
     * 所以网络不通、私钥不对、金额超限都会在这里直接抛 {@code AlipayApiException}。
     *
     * <p>{@code out_request_no} 是支付宝侧的幂等键：同一笔订单多次退款用它区分，
     * 重复传同一个值且金额相同，支付宝会返回上一次的结果而不是重复退钱。
     *
     * @return 支付宝响应；调用方必须判 {@code isSuccess()}，并且只有 {@code fundChange=Y} 才算真退了钱
     */
    public AlipayTradeRefundResponse refund(OrderInfo order, BigDecimal amount,
                                            String outRequestNo, String reason) throws AlipayApiException {
        assertConfigured();
        if (order == null || isBlank(order.getOrderNo())) {
            throw new AlipayApiException("订单号缺失，无法退款");
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new AlipayApiException("退款金额无效");
        }
        if (isBlank(outRequestNo)) {
            throw new AlipayApiException("退款单号缺失，无法保证幂等");
        }

        Map<String, Object> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", order.getOrderNo());
        if (!isBlank(order.getTradeNo())) {
            biz.put("trade_no", order.getTradeNo());
        }
        biz.put("refund_amount", amount.setScale(2, RoundingMode.HALF_UP).toPlainString());
        biz.put("refund_reason", isBlank(reason) ? "管理员退款" : reason);
        biz.put("out_request_no", outRequestNo);

        AlipayTradeRefundRequest request = new AlipayTradeRefundRequest();
        try {
            request.setBizContent(JSON.writeValueAsString(biz));
        } catch (JsonProcessingException e) {
            throw new AlipayApiException("构造退款请求参数失败：" + e.getMessage());
        }

        try {
            AlipayTradeRefundResponse response = client().execute(request);
            log.info("退款请求已提交：订单号={}，退款单号={}，金额={}，响应码={}，fundChange={}",
                    order.getOrderNo(), outRequestNo, amount,
                    response == null ? "(空响应)" : response.getCode(),
                    response == null ? "-" : response.getFundChange());
            return response;
        } catch (AlipayApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AlipayApiException(describeFailure(e), e);
        }
    }

    /**
     * 主动查单：向支付宝询问这笔订单的真实状态。
     *
     * <p>异步通知可能因网络或验签失败而未送达，因此还需主动查询订单状态。
     *
     * <p>注意：{@code execute()} 是真的发 HTTP 请求，网络不通会在这里抛 {@link AlipayApiException}。
     *
     * @return 支付宝响应；调用方必须判 {@code isSuccess()}，再读 {@code getTradeStatus()}。
     *         常见状态：WAIT_BUYER_PAY（待支付）、TRADE_SUCCESS / TRADE_FINISHED（已支付）、
     *         TRADE_CLOSED（已关闭，未支付或已全额退款）
     */
    public AlipayTradeQueryResponse query(OrderInfo order) throws AlipayApiException {
        assertConfigured();
        if (order == null || isBlank(order.getOrderNo())) {
            throw new AlipayApiException("订单号缺失，无法查询支付状态");
        }

        Map<String, Object> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", order.getOrderNo());
        // 只查这一个接口，不指定 query_options，响应就是精简报文
        AlipayTradeQueryRequest request = new AlipayTradeQueryRequest();
        try {
            request.setBizContent(JSON.writeValueAsString(biz));
        } catch (JsonProcessingException e) {
            throw new AlipayApiException("构造查单请求参数失败：" + e.getMessage());
        }

        try {
            AlipayTradeQueryResponse response = client().execute(request);
            log.info("主动查单：订单号={}，响应码={}，交易状态={}，支付宝交易号={}",
                    order.getOrderNo(),
                    response == null ? "(空响应)" : response.getCode(),
                    response == null ? "-" : response.getTradeStatus(),
                    response == null ? "-" : response.getTradeNo());
            return response;
        } catch (AlipayApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AlipayApiException(describeFailure(e), e);
        }
    }

    /** 配置是否完整（不含公钥，公钥只影响回调验签，不影响发起支付） */
    public boolean isPayReady() {
        return !isBlank(appId) && !isBlank(merchantPrivateKey) && !isBlank(notifyUrl) && !isBlank(returnUrl);
    }

    /** 当前是否指向沙箱网关 */
    public boolean isSandbox() {
        return gatewayUrl != null && (gatewayUrl.contains("sandbox") || gatewayUrl.contains("alipaydev"));
    }

    private String buildBizContent(OrderInfo order, String subject) throws AlipayApiException {
        Map<String, Object> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", order.getOrderNo());
        // 支付宝要求金额精确到分，用字符串传避免浮点/科学计数法
        biz.put("total_amount", order.getTotalAmount().setScale(2, RoundingMode.HALF_UP).toPlainString());
        biz.put("subject", resolveSubject(order, subject));
        biz.put("product_code", PRODUCT_CODE);
        biz.put("timeout_express", isBlank(timeoutExpress) ? "15m" : timeoutExpress);
        if (!isBlank(order.getPaymentMethod())) {
            biz.put("body", order.getPaymentMethod());
        }
        try {
            return JSON.writeValueAsString(biz);
        } catch (JsonProcessingException e) {
            throw new AlipayApiException("构造支付请求参数失败：" + e.getMessage());
        }
    }

    private String resolveSubject(OrderInfo order, String subject) {
        String value = isBlank(subject) ? "API开放平台接口套餐-订单" + order.getOrderNo() : subject;
        return value.length() > SUBJECT_MAX_LENGTH ? value.substring(0, SUBJECT_MAX_LENGTH) : value;
    }

    private void assertConfigured() throws AlipayApiException {
        List<String> missing = new ArrayList<>();
        if (isBlank(appId)) missing.add("appId（ALIPAY_APP_ID）");
        if (isBlank(merchantPrivateKey)) missing.add("应用私钥（ALIPAY_MERCHANT_PRIVATE_KEY）");
        if (isBlank(notifyUrl)) missing.add("异步通知地址（ALIPAY_NOTIFY_URL）");
        if (isBlank(returnUrl)) missing.add("同步跳转地址（ALIPAY_RETURN_URL）");
        if (!missing.isEmpty()) {
            throw new AlipayApiException("支付宝支付未配置完成，缺少：" + String.join("、", missing)
                    + "。请在环境变量中补齐后重启 api-admin。");
        }
    }

    private AlipayClient client() throws AlipayApiException {
        AlipayClient local = alipayClient;
        if (local == null) {
            synchronized (this) {
                local = alipayClient;
                if (local == null) {
                    local = new DefaultAlipayClient(gatewayUrl, appId, merchantPrivateKey,
                            "json", charset, alipayPublicKey, signType);
                    alipayClient = local;
                }
            }
        }
        return local;
    }

    /** 把 SDK 的底层异常翻译成运维看得懂的说明 */
    private String describeFailure(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) message = String.valueOf(error);
        if (message.contains("私钥") || message.contains("InvalidKey") || message.contains("DerInputStream")) {
            return "应用私钥格式不正确（ALIPAY_MERCHANT_PRIVATE_KEY）。"
                    + "请使用支付宝开放平台「密钥工具」生成的应用私钥（PKCS8 格式，不含头尾注释行之外的空格换行）";
        }
        if (message.contains("公钥")) {
            return "支付宝公钥格式不正确（ALIPAY_PUBLIC_KEY）";
        }
        return "调用支付宝 SDK 失败：" + abbreviate(message);
    }

    private String gatewayHost() {
        if (isBlank(gatewayUrl)) return "-";
        return gatewayUrl.replaceFirst("^https?://", "").split("/")[0];
    }

    private String abbreviate(String value) {
        if (value == null) return "(空)";
        String flat = value.replaceAll("\\s+", " ").trim();
        return flat.length() <= 300 ? flat : flat.substring(0, 300) + "...";
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
