package com.api.apiadmin.controller;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.service.UserRechargeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/userRecharge")
public class UserRechargeController {

    @Autowired
    private UserRechargeService userRechargeService;

    /**
     * 管理端额度发放流水分页查询。
     *
     * <p>这张表是判断「支付成功但额度没到账」的依据：
     * 订单已支付却查不到对应记录，就说明 payNotify 走到了转人工分支。
     */
    @GetMapping("/admin/selectPage")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult adminSelectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                                    @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                                    @RequestParam(value = "userId", required = false) Long userId,
                                    @RequestParam(value = "orderId", required = false) Long orderId,
                                    @RequestParam(value = "startDate", required = false) String startDate,
                                    @RequestParam(value = "endDate", required = false) String endDate) {
        return userRechargeService.adminSelectPage(pageNum, pageSize, userId, orderId, startDate, endDate);
    }

    /**
     * 用户端额度流水：只能看自己的，userId 不作为参数暴露。
     */
    @GetMapping("/my/selectPage")
    @PreAuthorize("isAuthenticated()")
    public SaResult mySelectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                                 @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                                 @RequestParam(value = "startDate", required = false) String startDate,
                                 @RequestParam(value = "endDate", required = false) String endDate) {
        return userRechargeService.mySelectPage(pageNum, pageSize, startDate, endDate);
    }
}
