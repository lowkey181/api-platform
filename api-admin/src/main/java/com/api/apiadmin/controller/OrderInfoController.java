package com.api.apiadmin.controller;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.OrderInfo;
import com.api.apiadmin.service.OrderInfoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/orderInfo")
public class OrderInfoController {
    @Autowired
    private OrderInfoService orderInfoService;
    /**
     * 创建订单,未支付状态
     * 返回订单信息
     */
    @RequestMapping("/create")
    @PreAuthorize("isAuthenticated()")
    public SaResult create(@RequestBody OrderInfo orderInfo){
        return orderInfoService.insert(orderInfo);
    }

    /**
     * 分页查询管理端订单；{@code quotaMissing=true} 时仅返回已支付但未发放额度的订单。
     */
    @GetMapping("/admin/selectPage")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult adminSelectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                                    @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                                    @RequestParam(value = "orderNo", required = false) String orderNo,
                                    @RequestParam(value = "userId", required = false) Long userId,
                                    @RequestParam(value = "payStatus", required = false) Integer payStatus,
                                    @RequestParam(value = "startDate", required = false) String startDate,
                                    @RequestParam(value = "endDate", required = false) String endDate,
                                    @RequestParam(value = "quotaMissing", required = false) Boolean quotaMissing) {
        return orderInfoService.adminSelectPage(pageNum, pageSize, orderNo, userId,
                payStatus, startDate, endDate, quotaMissing);
    }

    /**
     * 用户端「我的订单」：userId 不作为参数暴露，强制取登录态。
     */
    @GetMapping("/my/selectPage")
    @PreAuthorize("isAuthenticated()")
    public SaResult mySelectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                                 @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                                 @RequestParam(value = "payStatus", required = false) Integer payStatus,
                                 @RequestParam(value = "startDate", required = false) String startDate,
                                 @RequestParam(value = "endDate", required = false) String endDate) {
        return orderInfoService.mySelectPage(pageNum, pageSize, payStatus, startDate, endDate);
    }

    /**
     * 用户取消自己的未支付订单（条件更新，已支付的单子取消不掉）。
     */
    @PostMapping("/my/cancel")
    @PreAuthorize("isAuthenticated()")
    public SaResult cancelMyOrder(@RequestParam("orderId") Long orderId) {
        return orderInfoService.cancelMyOrder(orderId);
    }
}
