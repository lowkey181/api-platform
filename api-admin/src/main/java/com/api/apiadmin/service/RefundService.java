package com.api.apiadmin.service;

import com.alipay.api.response.AlipayTradeRefundResponse;
import com.api.apiadmin.config.AlipayTemplate;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.OrderInfo;
import com.api.apiadmin.entity.OrderRefund;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.entity.UserInterfaceAuth;
import com.api.apiadmin.entity.UserRecharge;
import com.api.apiadmin.mapper.OrderInfoMapper;
import com.api.apiadmin.mapper.OrderRefundMapper;
import com.api.apiadmin.mapper.UserInterfaceAuthMapper;
import com.api.apiadmin.util.DateRangeUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.toolkit.JoinWrappers;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;

/**
 * 订单退款。
 *
 * <p>退款记录保存预期和实际回收的调用额度。额度回收失败时仍完成退款，并返回结果供人工跟进。
 * 已支付但没有充值记录的订单无需回收额度。
 */
@Slf4j
@Service
public class RefundService extends ServiceImpl<OrderRefundMapper, OrderRefund> {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    /** 无限额度标记：max_call_count = -1，不参与回收 */
    private static final Long UNLIMITED = -1L;

    @Autowired
    private OrderRefundMapper orderRefundMapper;
    @Autowired
    private OrderInfoMapper orderInfoMapper;
    @Autowired
    private UserInterfaceAuthMapper userInterfaceAuthMapper;
    @Autowired
    private UserRechargeService userRechargeService;
    @Autowired
    private AlipayTemplate alipayTemplate;

    /**
     * 发起退款（管理员操作）。
     *
     * @param orderId  订单 ID
     * @param amount   退款金额；为空或 <= 0 表示全额退
     * @param reason   退款原因
     * @param operatorId 操作管理员 ID
     */
    public SaResult refund(Long orderId, BigDecimal amount, String reason, Long operatorId) {
        if (orderId == null) {
            return SaResult.error("缺少订单ID");
        }
        OrderInfo order = orderInfoMapper.selectById(orderId);
        if (order == null) {
            return SaResult.error("订单不存在");
        }
        if (!Integer.valueOf(1).equals(order.getPayStatus())) {
            return SaResult.error("订单未支付，不能退款");
        }
        if (Integer.valueOf(1).equals(order.getRefundStatus())) {
            return SaResult.error("该订单已全额退款，不能重复退款");
        }
        if (order.getTotalAmount() == null || order.getTotalAmount().compareTo(ZERO) <= 0) {
            return SaResult.error("订单金额无效，无法退款");
        }
        BigDecimal payable = order.getTotalAmount();

        // 累计口径：已成功退款之和 + 本次 不能超过实付。
        // 不做这个校验的话，同一订单分多次小额退，总额能超过实付金额。
        BigDecimal refunded = sumSucceededAmount(orderId);
        BigDecimal remainingRefundable = payable.subtract(refunded);
        if (remainingRefundable.compareTo(ZERO) <= 0) {
            return SaResult.error("该订单已全额退款（实付 " + payable + "，已退 " + refunded + "）");
        }

        // 为空或 <=0 视为「把剩余可退金额全退」
        BigDecimal refundAmount = (amount == null || amount.compareTo(ZERO) <= 0)
                ? remainingRefundable : amount;
        if (refundAmount.compareTo(remainingRefundable) > 0) {
            return SaResult.error("退款金额超出可退余额（实付 " + payable
                    + "，已退 " + refunded + "，最多还能退 " + remainingRefundable + "）");
        }

        // 为同一订单和金额生成相同退款单号，避免重试时重复退款。
        String refundNo = buildRefundNo(orderId, refundAmount);

        List<OrderRefund> succeeded = succeededRefunds(orderId);
        OrderRefund record = pickByRefundNo(orderId, refundNo);
        boolean brandNew = record == null;

        if (record != null) {
            if (Integer.valueOf(1).equals(record.getStatus())) {
                return SaResult.error("该笔退款已成功（退款单号 " + refundNo + "），不能重复发起");
            }
            if (Integer.valueOf(0).equals(record.getStatus())) {
                // 处理中的流水绝不允许再发一次 —— 这是「重复点击」的兜底闸门
                return SaResult.error("该笔退款正在处理中（退款单号 " + refundNo
                        + "），请先到「退款记录」确认结果，不要重复点击以免重复退款");
            }
            // status=2 失败：复用同一条流水、同一个退款单号重试（支付宝侧仍是同一笔）
            record.setStatus(0);
            record.setFailReason(null);
            record.setFinishTime(null);
            record.setRefundAmount(refundAmount);
            record.setReason(reason);
            record.setOperatorId(operatorId);
            orderRefundMapper.updateById(record);
        } else {
            record = new OrderRefund();
            record.setOrderId(orderId);
            record.setOrderNo(order.getOrderNo());
            record.setUserId(order.getUserId());
            record.setRefundNo(refundNo);
            record.setRefundAmount(refundAmount);
            record.setReason(reason);
            record.setStatus(0);
            record.setOperatorId(operatorId);
            record.setCreateTime(new Date());
        }

        // 额度只回收一次：第二笔及以后的退款，额度已在首笔成功时收回。
        // 不判的话，同一订单分两次退就会把用户的可用次数扣减两遍。
        long expectedReclaim = succeeded.isEmpty() ? resolveExpectedReclaim(orderId) : 0L;
        record.setExpectedReclaim(expectedReclaim);
        record.setReclaimedCount(0L);
        if (brandNew) {
            orderRefundMapper.insert(record);
        } else {
            orderRefundMapper.updateById(record);
        }

        try {
            AlipayTradeRefundResponse response =
                    alipayTemplate.refund(order, refundAmount, record.getRefundNo(), reason);

            if (response == null || !response.isSuccess()) {
                String failMsg = response == null ? "支付宝无响应"
                        : (notBlank(response.getSubMsg()) ? response.getSubMsg() : response.getMsg());
                markFailed(record, failMsg);
                return SaResult.error("退款失败：" + failMsg);
            }

            record.setAlipayTradeNo(response.getTradeNo());
            // fundChange=N 表示支付宝本次没有真的划拨资金（同一退款单号重复提交的典型表现），
            // 此时必须跳过回收 —— 上一次成功的返回已经回收过，再扣一次就成了负向差额。
            boolean fundChanged = !"N".equalsIgnoreCase(response.getFundChange());
            long reclaimed = fundChanged ? reclaimQuota(order, expectedReclaim) : 0L;
            record.setReclaimedCount(reclaimed);
            record.setStatus(1);
            record.setFinishTime(new Date());
            orderRefundMapper.updateById(record);

            // 退满才给订单打「已退款」标记；部分退款时保持 0，否则第二次退款会被入口直接拒掉。
            // 带 refund_status=0 条件，保证并发下只更新一次。
            if (refunded.add(refundAmount).compareTo(payable) >= 0) {
                orderInfoMapper.update(null, new LambdaUpdateWrapper<OrderInfo>()
                        .eq(OrderInfo::getId, orderId)
                        .eq(OrderInfo::getRefundStatus, 0)
                        .set(OrderInfo::getRefundStatus, 1)
                        .set(OrderInfo::getRefundTime, new Date()));
            }

            log.info("退款成功：订单号={}，退款单号={}，金额={}，回收额度={}/{}，fundChange={}",
                    order.getOrderNo(), record.getRefundNo(), refundAmount, reclaimed, expectedReclaim,
                    response.getFundChange());

            String msg = fundChanged ? "退款成功" : "退款成功（支付宝本次未再划拨资金，未重复回收额度）";
            if (expectedReclaim > 0) {
                msg += reclaimed >= expectedReclaim
                        ? "，已回收额度 " + reclaimed + " 次"
                        : "，但额度只回收了 " + reclaimed + "/" + expectedReclaim + " 次（用户已消耗部分额度，需人工核对）";
            }
            return SaResult.ok(msg).setData(record);
        } catch (Exception e) {
            log.error("退款失败：订单号={}，原因={}", order.getOrderNo(), e.toString());
            markFailed(record, e.getMessage());
            return SaResult.error("退款失败：" + e.getMessage());
        }
    }

    /**
     * 确定性退款单号：R + 订单ID + 退款金额（分）。
     *
     * <p>「同一订单 + 同一金额」一定推出同一个号，于是「管理员重复点击」和「上一笔本地写状态失败后重试」
     * 这两种情况都会命中同一条流水记录、同一个支付宝 out_request_no，从本地到下游两道都堵死。
     */
    private String buildRefundNo(Long orderId, BigDecimal amount) {
        long fen = amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue();
        return "R" + orderId + "-" + fen;
    }

    private OrderRefund pickByRefundNo(Long orderId, String refundNo) {
        return orderRefundMapper.selectOne(new LambdaQueryWrapper<OrderRefund>()
                .eq(OrderRefund::getOrderId, orderId)
                .eq(OrderRefund::getRefundNo, refundNo)
                .last("LIMIT 1"));
    }

    /** 该订单已成功的退款流水 */
    private List<OrderRefund> succeededRefunds(Long orderId) {
        List<OrderRefund> list = orderRefundMapper.selectList(new LambdaQueryWrapper<OrderRefund>()
                .eq(OrderRefund::getOrderId, orderId)
                .eq(OrderRefund::getStatus, 1));
        return list == null ? List.of() : list;
    }

    /** 该订单已成功退款的金额之和 */
    private BigDecimal sumSucceededAmount(Long orderId) {
        BigDecimal sum = ZERO;
        for (OrderRefund refund : succeededRefunds(orderId)) {
            if (refund.getRefundAmount() != null) {
                sum = sum.add(refund.getRefundAmount());
            }
        }
        return sum;
    }

    /**
     * 该订单当初发放了多少次额度。查不到 user_recharge 就是「已支付但额度没到账」的异常单，
     * 此时应回收 0 次 —— 正好是这类单可以直接退款的原因。
     */
    private long resolveExpectedReclaim(Long orderId) {
        try {
            List<UserRecharge> list = userRechargeService.list(new LambdaQueryWrapper<UserRecharge>()
                    .eq(UserRecharge::getOrderId, orderId));
            if (list == null || list.isEmpty()) {
                return 0L;
            }
            BigDecimal amount = list.get(0).getRechargeAmount();
            return amount == null ? 0L : Math.max(0L, amount.longValue());
        } catch (Exception e) {
            log.warn("查询额度发放记录失败，按无需回收处理：orderId={}，原因={}", orderId, e.toString());
            return 0L;
        }
    }

    /**
     * 回收额度。只收回「发放次数」与「剩余可用次数」中的较小值：
     * 用户已经消耗掉的部分不该被强扣，否则剩余额度会变成负数。
     */
    private long reclaimQuota(OrderInfo order, long expected) {
        if (expected <= 0 || order.getUserId() == null || order.getInterfaceId() == null) {
            return 0L;
        }
        try {
            UserInterfaceAuth auth = userInterfaceAuthMapper.selectOne(new LambdaQueryWrapper<UserInterfaceAuth>()
                    .eq(UserInterfaceAuth::getUserId, order.getUserId())
                    .eq(UserInterfaceAuth::getInterfaceId, order.getInterfaceId()));
            if (auth == null || auth.getMaxCallCount() == null || UNLIMITED.equals(auth.getMaxCallCount())) {
                // 无限额度不回收：减了就把它变成有限额度，语义完全变了
                return 0L;
            }
            long used = auth.getUsedCallCount() == null ? 0L : Math.max(0L, auth.getUsedCallCount());
            long remaining = Math.max(0L, auth.getMaxCallCount() - used);
            long reclaim = Math.min(expected, remaining);
            if (reclaim <= 0) {
                return 0L;
            }
            int rows = userInterfaceAuthMapper.reclaimCallCount(order.getUserId(), order.getInterfaceId(), reclaim);
            return rows > 0 ? reclaim : 0L;
        } catch (Exception e) {
            // 回收失败不阻断退款：钱已经退了，额度差异留给人工核对，并在结果里说明
            log.error("退款后回收额度失败：orderId={}, userId={}, interfaceId={}, 原因={}",
                    order.getId(), order.getUserId(), order.getInterfaceId(), e.toString());
            return 0L;
        }
    }

    private void markFailed(OrderRefund record, String message) {
        try {
            record.setStatus(2);
            record.setFailReason(message == null ? "未知原因" : message);
            record.setFinishTime(new Date());
            orderRefundMapper.updateById(record);
        } catch (Exception e) {
            log.error("更新退款失败状态异常，refundNo={}，原因={}", record.getRefundNo(), e.toString());
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    /** 管理端退款流水分页查询 */
    public SaResult adminSelectPage(Integer pageNum, Integer pageSize, Long orderId, String orderNo,
                                    Long userId, Integer status, String startDate, String endDate) {
        LocalDateTime start = DateRangeUtil.dayStart(startDate);
        LocalDateTime end = DateRangeUtil.dayEnd(endDate);

        MPJLambdaWrapper<OrderRefund> wrapper = JoinWrappers.lambda(OrderRefund.class)
                .selectAll(OrderRefund.class)
                .selectAs(User::getUsername, OrderRefund::getUsername)
                .leftJoin(User.class, User::getId, OrderRefund::getUserId)
                .eq(orderId != null, OrderRefund::getOrderId, orderId)
                .eq(notBlank(orderNo), OrderRefund::getOrderNo, orderNo)
                .eq(userId != null, OrderRefund::getUserId, userId)
                .eq(status != null, OrderRefund::getStatus, status)
                .ge(start != null, OrderRefund::getCreateTime, start)
                .le(end != null, OrderRefund::getCreateTime, end)
                .orderByDesc(OrderRefund::getCreateTime);

        Page<OrderRefund> page = new Page<>(pageNum, pageSize);
        Page<OrderRefund> result = orderRefundMapper.selectJoinPage(page, OrderRefund.class, wrapper);
        return SaResult.ok().setData(result);
    }
}
