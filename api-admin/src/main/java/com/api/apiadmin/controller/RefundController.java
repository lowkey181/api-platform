package com.api.apiadmin.controller;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.service.RefundService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
@RequestMapping("/orderRefund")
public class RefundController {

    @Autowired
    private RefundService refundService;

    /**
     * 管理员发起退款。
     *
     * <p>金额只接受「不传（全额）」或「不超过订单实付」两种，绝不信任更大金额；
     * 具体校验在 RefundService 里以数据库中的订单为准。
     *
     * <p>退款会连带回收已发放的额度，回收数量在返回的 msg 里说明。
     */
    @PostMapping("/admin/refund")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult refund(@RequestParam("orderId") Long orderId,
                           @RequestParam(value = "amount", required = false) BigDecimal amount,
                           @RequestParam(value = "reason", required = false) String reason) {
        return refundService.refund(orderId, amount, reason, currentUserId());
    }

    /** 退款流水分页查询 */
    @GetMapping("/admin/selectPage")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult adminSelectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                                    @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                                    @RequestParam(value = "orderId", required = false) Long orderId,
                                    @RequestParam(value = "orderNo", required = false) String orderNo,
                                    @RequestParam(value = "userId", required = false) Long userId,
                                    @RequestParam(value = "status", required = false) Integer status,
                                    @RequestParam(value = "startDate", required = false) String startDate,
                                    @RequestParam(value = "endDate", required = false) String endDate) {
        return refundService.adminSelectPage(pageNum, pageSize, orderId, orderNo, userId, status, startDate, endDate);
    }

    /** 当前登录管理员 ID；匿名返回 null（审计按 ANON 记，退款流水里 operator_id 为空） */
    private Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Long userId)) {
            return null;
        }
        return userId;
    }
}
