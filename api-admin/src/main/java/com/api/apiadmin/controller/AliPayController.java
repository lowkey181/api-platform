package com.api.apiadmin.controller;


import com.alipay.api.AlipayApiException;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.api.apiadmin.config.AlipayTemplate;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.ApiProduct;
import com.api.apiadmin.entity.OrderInfo;
import com.api.apiadmin.entity.PayRecord;
import com.api.apiadmin.entity.UserRecharge;
import com.api.apiadmin.service.*;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static com.alipay.api.AlipayConstants.SIGN_TYPE_RSA2;

/**
 * 支付宝接口
 */
@Slf4j
@RestController
@RequestMapping("/alipay")
public class AliPayController {

    private static final MediaType TEXT_HTML_UTF8 = new MediaType("text", "html", StandardCharsets.UTF_8);
    private static final MediaType APPLICATION_JSON_UTF8 = new MediaType("application", "json", StandardCharsets.UTF_8);


    @Resource
    AlipayTemplate alipayTemplate;
    @Autowired
    private OrderPayService orderPayService;
    @Autowired
    private OrderInfoService orderInfoService;
    @Autowired
    private PayRecordService payRecordService;
    @Autowired
    private UserInterfaceAuthService userInterfaceAuthService;
    @Autowired
    private ApiProductService apiProductService;
    @Autowired
    private UserRechargeService userRechargeService;

    /**
     * 按订单ID重新拉起支付。
     *
     * <p>只接受订单 ID，金额和订单号均从数据库读取，避免调用方篡改支付金额。</p>
     */
    @GetMapping("/pay")
    public ResponseEntity<Object> pay(@RequestParam("id") Long id) {
        Long userId = currentUserId();
        if (userId == null) {
            return json(HttpStatus.UNAUTHORIZED, 401, "请先登录");
        }
        if (id == null) {
            return json(HttpStatus.BAD_REQUEST, 400, "缺少订单ID");
        }

        OrderInfo order = orderInfoService.getById(id);
        if (order == null) {
            return json(HttpStatus.NOT_FOUND, 404, "订单不存在");
        }
        if (!userId.equals(order.getUserId())) {
            log.warn("用户 {} 试图支付他人订单 {}（归属用户 {}）", userId, id, order.getUserId());
            return json(HttpStatus.FORBIDDEN, 403, "无权操作该订单");
        }
        // 幂等性校验：已支付的订单不再重复生成支付表单
        if (Integer.valueOf(1).equals(order.getPayStatus())) {
            log.info("订单 {} 已支付，无需重复发起", order.getOrderNo());
            return json(HttpStatus.OK, 200, "该订单已支付");
        }

        try {
            return ResponseEntity.ok()
                    .contentType(TEXT_HTML_UTF8)
                    .body(alipayTemplate.pay(order));
        } catch (AlipayApiException e) {
            log.error("生成支付表单失败：订单号={}, 原因={}", order.getOrderNo(), e.getMessage());
            return json(HttpStatus.BAD_GATEWAY, 502, "发起支付失败：" + e.getMessage());
        }
    }

    /**
     * 主动查单：向支付宝询问订单的真实支付状态，已支付但本地未记账的订单在这里补发额度。
     *
     * <p>异步通知可能因网络或验签失败而未送达，因此通过该接口向支付宝查询订单状态，
     * 并为已支付但尚未履约的订单补发额度。重复查询不会重复发放额度。
     *
     */
    @PostMapping("/sync")
    public ResponseEntity<Object> sync(@RequestParam(value = "orderId", required = false) Long orderId,
                                       @RequestParam(value = "orderNo", required = false) String orderNo) {
        Long userId = currentUserId();
        if (userId == null) {
            return json(HttpStatus.UNAUTHORIZED, 401, "请先登录");
        }
        if (orderId == null && (orderNo == null || orderNo.isBlank())) {
            return json(HttpStatus.BAD_REQUEST, 400, "缺少订单ID或订单号");
        }

        OrderInfo order = orderId != null
                ? orderInfoService.getById(orderId)
                : orderInfoService.getByOrderNo(orderNo.trim());
        if (order == null) {
            return json(HttpStatus.NOT_FOUND, 404, "订单不存在");
        }
        // 管理员可以替用户补单：用户反馈「付了钱额度没到账」时，管理员要能直接处理，
        // 而不是让他自己去点。普通用户仍然只能操作自己的订单。
        if (!isAdmin() && !userId.equals(order.getUserId())) {
            log.warn("用户 {} 试图同步他人订单 {}", userId, order.getId());
            return json(HttpStatus.FORBIDDEN, 403, "无权操作该订单");
        }

        try {
            return ResponseEntity.ok().contentType(APPLICATION_JSON_UTF8).body(queryAndFulfill(order));
        } catch (AlipayApiException e) {
            log.error("主动查单失败：订单号={}，原因={}", order.getOrderNo(), e.getMessage());
            return json(HttpStatus.BAD_GATEWAY, 502, "查询支付状态失败：" + e.getMessage());
        }
    }

    /**
     * 查单 + 必要时履约。
     *
     * @return {@code data} 里带 {@code payStatus}（本地状态）与 {@code tradeStatus}（支付宝状态），
     *         前端据此决定显示什么、还能不能继续支付
     */
    private SaResult queryAndFulfill(OrderInfo order) throws AlipayApiException {
        // 订单状态不代表额度已发放；由履约流水判断是否需要补发。
        if (Integer.valueOf(1).equals(order.getPayStatus())) {
            OrderPayService.FulfillResult result =
                    orderPayService.fulfill(order, order.getTradeNo(), null);
            OrderInfo latest = orderInfoService.getById(order.getId());
            OrderInfo state = latest == null ? order : latest;
            SaResult body = result.getOutcome() == OrderPayService.Outcome.MANUAL_REQUIRED
                    ? SaResult.error(result.getMessage())
                    : SaResult.ok(result.getMessage());
            return body.setData(payState(state, "TRADE_SUCCESS"));
        }

        AlipayTradeQueryResponse response = alipayTemplate.query(order);
        if (response == null) {
            return SaResult.error("支付宝无响应，请稍后重试").setData(payState(order, null));
        }

        String tradeStatus = response.getTradeStatus();
        if (!response.isSuccess()) {
            // 表单已生成但用户从未扫码提交时，支付宝侧就没有这笔交易，属于正常情形
            if ("ACQ.TRADE_NOT_EXIST".equals(response.getCode())) {
                return SaResult.ok("支付宝暂无该交易记录，订单尚未提交到收银台")
                        .setData(payState(order, "NOT_EXIST"));
            }
            String detail = response.getSubMsg() != null && !response.getSubMsg().isBlank()
                    ? response.getSubMsg() : response.getMsg();
            return SaResult.error("查询支付状态失败：" + detail).setData(payState(order, tradeStatus));
        }

        if ("TRADE_SUCCESS".equals(tradeStatus) || "TRADE_FINISHED".equals(tradeStatus)) {
            // 回调里做过的金额校验，这里同样要做：查单结果同样不可信
            if (response.getTotalAmount() != null && order.getTotalAmount() != null
                    && new BigDecimal(response.getTotalAmount()).compareTo(order.getTotalAmount()) != 0) {
                log.error("订单 {} 查单金额不一致：支付宝={}，库={}",
                        order.getOrderNo(), response.getTotalAmount(), order.getTotalAmount());
                return SaResult.error("支付金额与订单金额不一致，请人工核对")
                        .setData(payState(order, tradeStatus));
            }
            OrderPayService.FulfillResult fulfilled =
                    orderPayService.fulfill(order, response.getTradeNo(), response.getTotalAmount());
            OrderInfo latest = orderInfoService.getById(order.getId());
            if (fulfilled.getOutcome() == OrderPayService.Outcome.MANUAL_REQUIRED) {
                return SaResult.error(fulfilled.getMessage())
                        .setData(payState(latest == null ? order : latest, tradeStatus));
            }
            return SaResult.ok(fulfilled.getMessage())
                    .setData(payState(latest == null ? order : latest, tradeStatus));
        }

        if ("TRADE_CLOSED".equals(tradeStatus)) {
            // 同步本地订单状态，避免继续使用已关闭的支付宝订单号。
            orderInfoService.update(new LambdaUpdateWrapper<OrderInfo>()
                    .eq(OrderInfo::getId, order.getId())
                    .eq(OrderInfo::getPayStatus, 0)
                    .set(OrderInfo::getPayStatus, 2));
            OrderInfo latest = orderInfoService.getById(order.getId());
            return SaResult.ok("该订单在支付宝侧已关闭，请重新下单")
                    .setData(payState(latest == null ? order : latest, tradeStatus));
        }

        // WAIT_BUYER_PAY：买家还没付款，订单仍然有效，可以继续支付
        return SaResult.ok("买家尚未完成支付").setData(payState(order, tradeStatus));
    }

    /** 给前端的支付状态快照 */
    private Map<String, Object> payState(OrderInfo order, String tradeStatus) {
        Map<String, Object> state = new HashMap<>();
        state.put("orderId", order.getId());
        state.put("orderNo", order.getOrderNo());
        state.put("payStatus", order.getPayStatus());
        state.put("tradeStatus", tradeStatus);
        state.put("paid", Integer.valueOf(1).equals(order.getPayStatus()));
        return state;
    }

    /**
     * 创建订单并发起支付。成功时返回支付表单 HTML，失败时返回 JSON 和非 2xx 状态码。
     * 请求参数显式指定名称，以免依赖编译器的 {@code -parameters} 选项。
     */
    @GetMapping("/createOrder")
    public ResponseEntity<Object> createOrder(@RequestParam("productId") Long productId) {
        Long userId = currentUserId();
        if (userId == null) {
            return json(HttpStatus.UNAUTHORIZED, 401, "请先登录后再购买");
        }

        try {
            // 1. 根据 productId 获取产品信息
            ApiProduct product = apiProductService.getById(productId);
            if (product == null) {
                log.error("产品不存在: {}", productId);
                return json(HttpStatus.NOT_FOUND, 404, "套餐不存在");
            }

            // 2. 创建订单（金额以套餐价格为准，不接受前端传入）
            OrderInfo order = new OrderInfo();
            order.setUserId(userId);
            order.setInterfaceId(product.getInterfaceId());
            order.setProductId(productId);
            order.setTotalAmount(product.getPrice());
            order.setPaymentMethod("支付宝");

            SaResult result = orderInfoService.insert(order);
            if (result.getCode() != 200) {
                log.error("创建订单失败: {}", result.getMsg());
                return json(HttpStatus.BAD_REQUEST, 400, result.getMsg());
            }

            OrderInfo createdOrder = (OrderInfo) result.getData();
            log.info("订单创建成功，订单号: {}, 金额: {}", createdOrder.getOrderNo(), createdOrder.getTotalAmount());

            // 3. 发起支付 —— 调用支付宝生成支付表单
            String subject = "API开放平台-" + product.getProductName();
            String payForm = alipayTemplate.pay(createdOrder, subject);
            return ResponseEntity.ok().contentType(TEXT_HTML_UTF8).body(payForm);

        } catch (AlipayApiException e) {
            log.error("发起支付宝支付失败：{}", e.getMessage());
            return json(HttpStatus.BAD_GATEWAY, 502, "发起支付失败：" + e.getMessage());
        } catch (Exception e) {
            log.error("创建订单或发起支付失败", e);
            return json(HttpStatus.INTERNAL_SERVER_ERROR, 500, "创建订单失败：" + e.getMessage());
        }
    }

    @PostMapping("/notify")
    public String payNotify(HttpServletRequest request) throws Exception {
        // 1. 获取所有回调参数
        Map<String, String> params = new HashMap<>();
        Map<String, String[]> requestParams = request.getParameterMap();

        for (String name : requestParams.keySet()) {
            String[] values = requestParams.get(name);
            if (values != null && values.length > 0) {
                params.put(name, values[0]);
            }
        }

        String tradeStatus = params.get("trade_status");
        // 回调包含签名、买家标识等敏感字段；日志只保留排障必需的非凭据字段。
        log.info("收到支付宝异步回调: outTradeNo={}, tradeStatus={}, tradeNo={}",
                params.get("out_trade_no"), tradeStatus, params.get("trade_no"));

        if (!"TRADE_SUCCESS".equals(tradeStatus)) {
            // 非成功状态（WAIT_BUYER_PAY / TRADE_CLOSED 等）直接确认收到即可
            return "success";
        }

        try {
            String publicKey = alipayTemplate.getAlipayPublicKey();
            if (publicKey == null || publicKey.isBlank()) {
                log.error("未配置支付宝公钥（ALIPAY_PUBLIC_KEY），无法验签；本次回调被拒绝。"
                        + "若已收款但额度未到账，请补齐公钥后让支付宝重发通知");
                return "failure";
            }

            // 2. 验签 - rsaCheckV1会自动处理sign和sign_type参数
            boolean signVerified = AlipaySignature.rsaCheckV1(
                    params,
                    publicKey,
                    "utf-8",
                    SIGN_TYPE_RSA2
            );

            if (!signVerified) {
                log.error("支付宝验签失败！请检查公钥是否正确");
                log.error("配置的appId: {}, 回调的appId: {}", alipayTemplate.getAppId(), params.get("app_id"));
                return "failure";
            }
            log.info("支付宝验签成功！");

            // 3. 二次校验
            if (!Objects.equals(alipayTemplate.getAppId(), params.get("app_id"))) {
                log.error("验签失败：appId 不匹配，配置={}，回调={}", alipayTemplate.getAppId(), params.get("app_id"));
                return "failure";
            }

            // 校验 total_amount 是否与订单金额一致，防止金额被篡改
            String outTradeNo = params.get("out_trade_no"); // 订单号
            String alipayTotalAmount = params.get("total_amount"); // 支付宝回调的金额
            // 从数据库查询原订单，对比金额是否一致
            OrderInfo dbOrder = orderInfoService.getByOrderNo(outTradeNo);
            if (dbOrder == null || alipayTotalAmount == null
                    || dbOrder.getTotalAmount() == null
                    || new BigDecimal(alipayTotalAmount).compareTo(dbOrder.getTotalAmount()) != 0) {
                if (dbOrder != null) {
                    log.error("订单金额不匹配，原订单金额：{}，回调金额：{}", dbOrder.getTotalAmount(), alipayTotalAmount);
                } else {
                    log.error("回调的订单不存在：{}", outTradeNo);
                }
                return "failure";
            }

            // 支付宝可能重复通知；已完成的订单必须直接确认，不能重复增加额度。
            if (Integer.valueOf(1).equals(dbOrder.getPayStatus())) {
                return "success";
            }

            log.info("商户订单号: {}, 支付宝交易号: {}, 交易金额: {}",
                    outTradeNo, params.get("trade_no"), params.get("total_amount"));

            // 订单确认支付成功后的所有动作统一走 OrderPayService：
            // 异步通知与「主动查单补单」共用同一段代码，保证两条路径发的额度口径完全一致。
            // 内部用「条件更新抢占」保证支付宝重复通知不会把额度发两遍。
            OrderPayService.FulfillResult fulfilled =
                    orderPayService.fulfill(dbOrder, params.get("trade_no"), alipayTotalAmount);

            // 无论履约结果如何都回 success：订单已被抢占，让支付宝重发也发不出额度。
            // 需要人工处理的（套餐缺失）靠管理端 quotaMissing 筛选兜住，不靠重复通知。
            if (fulfilled.getOutcome() == OrderPayService.Outcome.MANUAL_REQUIRED) {
                log.error("订单 {} 需人工处理：{}", outTradeNo, fulfilled.getMessage());
            }
            return "success";
        } catch (AlipayApiException e) {
            log.error("验签异常: {}", e.getMessage(), e);
            return "failure";
        } catch (Exception e) {
            // 返回 failure 让支付宝重发，避免"已收款但额度未发放"被静默吞掉
            log.error("处理支付宝回调失败，将让支付宝重试", e);
            return "failure";
        }
    }

    // 内部工具

    /** 当前登录用户是否为管理员 */
    private boolean isAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }

    /** 当前登录用户ID；未登录（匿名）时返回 null，避免 (Long) 强转 anonymousUser 抛 ClassCastException */
    private Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Long)) {
            return null;
        }
        return (Long) authentication.getPrincipal();
    }

    private ResponseEntity<Object> json(HttpStatus status, int code, String message) {
        return ResponseEntity.status(status)
                .contentType(APPLICATION_JSON_UTF8)
                .body(SaResult.get(code, message, null));
    }
}
