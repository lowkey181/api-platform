package com.api.apiadmin.controller;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.service.PayRecordService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/payRecord")
public class PayRecordController {

    @Autowired
    private PayRecordService payRecordService;

    /**
     * 分页查询支付流水。
     */
    @GetMapping("/admin/selectPage")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult adminSelectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                                    @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                                    @RequestParam(value = "userId", required = false) Long userId,
                                    @RequestParam(value = "orderNo", required = false) String orderNo,
                                    @RequestParam(value = "tradeNo", required = false) String tradeNo,
                                    @RequestParam(value = "startDate", required = false) String startDate,
                                    @RequestParam(value = "endDate", required = false) String endDate) {
        return payRecordService.adminSelectPage(pageNum, pageSize, userId, orderNo, tradeNo, startDate, endDate);
    }
}
