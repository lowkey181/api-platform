package com.api.apiadmin.controller;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.mapper.AppMapper;
import com.api.apiadmin.service.AppService;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/user/app")
public class AppController {

    @Resource
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private AppService appService;
    @Autowired
    private AppMapper appMapper;

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/key/create")
    public Result createKey(@RequestParam("appName") String appName) {
        // 返回体里带 accessKey + secretKey 明文：这是 SK 唯一可见的时机之一
        return appService.insert(appName);
    }

    /** 重置应用密钥并返回一次性明文；原密钥随即失效。 */
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/key/reset")
    public Result resetKey(@RequestParam("appId") Long appId) {
        return appService.resetSecretKey(appId);
    }

    /**
     * 应用列表：只返回脱敏结果（secretKey 恒为 null），详见 AppService#getByUserId。
     */
    @PreAuthorize("isAuthenticated()")
    @RequestMapping("/list")
    public Result listApps() {
        Long userId = (Long) org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication().getPrincipal();
        return Result.ok(appService.getByUserId(userId));
    }
    @RequestMapping("/admin/list")
    @PreAuthorize("hasRole('ADMIN')")
    public Result AllApps() {
        return Result.ok(appService.getAllApps());
    }

    /** 分页查询管理端应用；全量列表接口保留兼容现有调用方。 */
    @RequestMapping("/admin/selectPage")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult adminSelectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                                    @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                                    @RequestParam(value = "keyword", required = false) String keyword,
                                    @RequestParam(value = "userId", required = false) Long userId) {
        return appService.adminSelectPage(pageNum, pageSize, keyword, userId);
    }

    /**
     * 启/停用应用：置 0 后网关立即拒绝该 AK/SK（SignFilter 每次现查库且要求 status=1）。
     */
    @PostMapping("/admin/updateStatus")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult updateAppStatus(@RequestParam("id") Long id,
                                    @RequestParam("status") Integer status) {
        return appService.updateAppStatus(id, status);
    }

    /**
     * 获取应用数量,不包括禁用的
     */
    @RequestMapping("/admin/count")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult getAppCount() {
        return appService.getAppCount();
    }
}
