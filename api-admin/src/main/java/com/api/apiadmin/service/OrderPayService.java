package com.api.apiadmin.service;

import com.api.apiadmin.entity.OrderInfo;
import com.api.apiadmin.entity.PayRecord;
import com.api.apiadmin.entity.UserRecharge;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 订单「支付成功后要做什么」的唯一实现。
 *
 * <p>之所以要单独抽出来：以前这段逻辑内联在 {@code AliPayController.payNotify} 里，
 * 等于「只有支付宝异步通知能触发履约」。但异步通知天生不可靠 ——
 * 内网穿透域名会变（natapp 免费隧道每次重启都换）、验签失败、网络抖动都会让通知石沉大海，
 * 表现为「钱付了，订单还是未支付」，再点支付还会撞上 CONTEXT_INCONSISTENT。
 *
 * <p>抽出来之后，{@code payNotify} 与「主动查单补单」走的是同一段代码，
 * 不会出现「回调发的额度和补单发的额度口径不一致」。
 */
@Slf4j
@Service
public class OrderPayService {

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
     * 支付渠道编码：必须与 {@code user_recharge.pay_type}(tinyint) 对齐。
     *
     * <p>这里曾经写成字符串 "支付宝" 插进 tinyint 列，MySQL 直接抛
     * {@code Incorrect integer value}；而履约流程当时没有事务 —— 订单已被抢占成"已支付"，
     * 额度却没进账，此后每次同步都被幂等分支挡掉，永远补不回来。
     */
    private static final int PAY_TYPE_ALIPAY = 1;

    /** 履约结果：调用方据此决定给前端/支付宝回什么话 */
    public enum Outcome {
        /** 本次真正完成了发放 */
        FULFILLED,
        /** 订单已支付且额度已发放。 */
        ALREADY_PAID,
        /** 数据缺失（套餐没了 / 额度发放失败），已停止重试，需人工介入 */
        MANUAL_REQUIRED,
        /** 抢占失败（并发下被别的请求抢先），按已处理对待 */
        NOT_CLAIMED
    }

    @Data
    public static class FulfillResult {
        private final Outcome outcome;
        private final String message;

        public FulfillResult(Outcome outcome, String message) {
            this.outcome = outcome;
            this.message = message;
        }

        public boolean isPaid() {
            return outcome == Outcome.FULFILLED || outcome == Outcome.ALREADY_PAID
                    || outcome == Outcome.NOT_CLAIMED;
        }
    }

    /**
     * 履行已支付订单并发放额度。
     * 条件更新确保重复回调只处理一次；{@code user_recharge} 记录用于判断额度是否已发放。
     *
     * @param order        订单（必须是库中最新状态）
     * @param alipayTradeNo 支付宝交易号，用于落库对账
     * @param paidAmount   支付宝侧确认的实付金额；为空时以订单金额为准（调用方应先做金额校验）
     */
    @Transactional(rollbackFor = Exception.class)
    public FulfillResult fulfill(OrderInfo order, String alipayTradeNo, String paidAmount) {
        if (order == null || order.getId() == null) {
            return new FulfillResult(Outcome.MANUAL_REQUIRED, "订单不存在");
        }

        // 已支付过：额度未必真的发过，先确认再决定是"幂等命中"还是"需要人工补单"
        boolean alreadyPaid = Integer.valueOf(1).equals(order.getPayStatus());
        if (alreadyPaid && userRechargeService.existsByOrderId(order.getId())) {
            return new FulfillResult(Outcome.ALREADY_PAID, "该订单此前已支付，额度已发放");
        }
        if (alreadyPaid) {
            // 走到这里说明上次发放中途失败了。不能自动重发：额度可能已经加过（加次数是
            // 不可幂等的累加操作），盲目重发会多发。转人工核对后按实际情况补单。
            log.error("订单 {} 已支付但缺少额度发放流水，疑似上次履约中断，转人工核对",
                    order.getOrderNo());
            return new FulfillResult(Outcome.MANUAL_REQUIRED,
                    "订单已支付但缺少额度到账记录，请联系管理员核对后补单");
        }

        boolean claimed = orderInfoService.update(new LambdaUpdateWrapper<OrderInfo>()
                .eq(OrderInfo::getId, order.getId())
                .and(wrapper -> wrapper.eq(OrderInfo::getPayStatus, 0)
                        .or().isNull(OrderInfo::getPayStatus))
                .set(OrderInfo::getPayStatus, 1)
                .set(OrderInfo::getPayTime, new Date())
                .set(OrderInfo::getTradeNo, alipayTradeNo));
        if (!claimed) {
            log.info("订单 {} 已被其它流程处理，本次不重复发放", order.getOrderNo());
            return new FulfillResult(Outcome.NOT_CLAIMED, "该订单已被其它流程处理");
        }
        return grantQuota(order, alipayTradeNo, paidAmount);
    }

    /**
     * 发放动作：写支付记录 → 加额度 → 写充值流水。
     *
     * <p>调用方必须保证已经抢占到订单（见 {@link #fulfill}），且在同一个事务里。
     * 抛异常时整个事务回滚，订单退回未支付状态，下一次同步可以干净地重试；
     * <b>绝不能让"订单已支付"和"额度已发放"两个状态各自单独提交</b>。
     */
    private FulfillResult grantQuota(OrderInfo order, String alipayTradeNo, String paidAmount) {
        // 套餐缺失属于永久失败：重试也发不出额度，直接停止并转人工
        Long quotaCallCount = apiProductService.getCallCountById(order.getProductId());
        if (quotaCallCount == null) {
            log.error("订单 {} 套餐缺失，无法发放额度，转人工处理", order.getOrderNo());
            return new FulfillResult(Outcome.MANUAL_REQUIRED, "套餐缺失无法发放额度，转人工处理");
        }

        // 1. 支付记录（补单路径下可能已经写过，避免重复）
        if (!payRecordService.existsByOrderId(order.getId())) {
            PayRecord payRecord = new PayRecord();
            payRecord.setOrderId(order.getId());
            payRecord.setOrderNo(order.getOrderNo());
            payRecord.setUserId(order.getUserId());
            payRecord.setPayAmount(resolveAmount(paidAmount, order.getTotalAmount()));
            payRecord.setPayType("支付宝");
            payRecord.setPayStatus(1);
            payRecord.setCreateTime(new Date());
            payRecord.setTradeNo(alipayTradeNo);
            payRecordService.save1(payRecord);
        }

        // 2. 给用户加接口调用次数（同时拿到发放前后的剩余次数，写进充值流水供对账）
        UserInterfaceAuthService.QuotaDelta delta;
        try {
            delta = userInterfaceAuthService.addUserInterfaceCount(order);
        } catch (IllegalArgumentException e) {
            log.error("订单 {} 额度发放失败（数据缺失，转人工）：{}", order.getOrderNo(), e.getMessage());
            return new FulfillResult(Outcome.MANUAL_REQUIRED, "额度发放失败：" + e.getMessage());
        }

        // 3. 充值流水：退款时靠它算应回收多少次，同时是「履约已完成」的幂等凭据
        UserRecharge userRecharge = new UserRecharge();
        userRecharge.setOrderId(order.getId());
        userRecharge.setUserId(order.getUserId());
        userRecharge.setInterfaceId(order.getInterfaceId());
        userRecharge.setRechargeAmount(BigDecimal.valueOf(quotaCallCount));
        userRecharge.setBalanceBefore(BigDecimal.valueOf(delta.balanceBefore()));
        userRecharge.setBalanceAfter(BigDecimal.valueOf(delta.balanceAfter()));
        userRecharge.setPayType(PAY_TYPE_ALIPAY);
        userRecharge.setCreateTime(new Date());
        userRechargeService.save(userRecharge);

        log.info("订单 {} 履约完成：支付宝交易号={}，发放额度={} 次",
                order.getOrderNo(), alipayTradeNo, quotaCallCount);
        return new FulfillResult(Outcome.FULFILLED, "支付成功，已发放额度 " + quotaCallCount + " 次");
    }

    private BigDecimal resolveAmount(String paidAmount, BigDecimal fallback) {
        if (paidAmount == null || paidAmount.isBlank()) {
            return fallback;
        }
        try {
            return new BigDecimal(paidAmount.trim());
        } catch (NumberFormatException e) {
            log.warn("支付宝返回的金额无法解析（{}），以订单金额为准", paidAmount);
            return fallback;
        }
    }
}
