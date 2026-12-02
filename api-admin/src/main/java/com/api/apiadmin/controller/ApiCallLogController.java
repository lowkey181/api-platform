package com.api.apiadmin.controller;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.service.ApiCallLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/callLog")
public class ApiCallLogController {
    @Autowired
    private ApiCallLogService apiCallLogService;

    /** 管理端接口可用性概览，仅基于最近 24 小时真实调用日志。 */
    @GetMapping("/availability")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult getAvailability() {
        return apiCallLogService.getAvailability();
    }

    /**
     * 获取接口调用日志
     * @param pageNum 页码，默认为 1
     * @param pageSize 每页数量，默认为 10
     * @param interfaceId 接口 IDapi/callLog
     * @param status 状态
     * @param startDate 开始日期
     * @param endDate 结束日期
     * @return 接口调用日志列表
     */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult getApiCallLogs(@RequestParam(defaultValue = "1") Integer pageNum,
                                   @RequestParam(defaultValue = "10") Integer pageSize,
                                   Long interfaceId,
                                   Integer status,
                                   String startDate,
                                   String endDate) {
        return apiCallLogService.getApiCallLogs(pageNum, pageSize, interfaceId, status, startDate, endDate);
    }

    /** 当前用户自己的调用明细；用户 ID 只从登录态取得，避免越权查看别人的请求内容。 */
    @GetMapping("/my")
    @PreAuthorize("isAuthenticated()")
    public SaResult getMyApiCallLogs(@RequestParam(defaultValue = "1") Integer pageNum,
                                     @RequestParam(defaultValue = "20") Integer pageSize,
                                     Long interfaceId, Integer status, String startDate, String endDate) {
        Long userId = (Long) org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication().getPrincipal();
        return apiCallLogService.getUserApiCallLogs(userId, pageNum, pageSize, interfaceId, status, startDate, endDate);
    }

    /** 当前用户最近一段时间的用量摘要和按天趋势。 */
    @GetMapping("/my/summary")
    @PreAuthorize("isAuthenticated()")
    public SaResult getMyCallSummary(@RequestParam(defaultValue = "7") Integer days) {
        Long userId = (Long) org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication().getPrincipal();
        return apiCallLogService.getUserCallSummary(userId, days);
    }
}
