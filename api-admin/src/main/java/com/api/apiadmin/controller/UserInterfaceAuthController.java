package com.api.apiadmin.controller;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.UserInterfaceAuth;
import com.api.apiadmin.service.UserInterfaceAuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/userInterfaceAuth")
public class UserInterfaceAuthController {

    @Autowired
    private UserInterfaceAuthService userInterfaceAuthService;

    /**
     * 内部调用令牌：仅允许携带该令牌的网关注问，防止 admin 端口对外暴露后被伪造鉴权
     */
    @Value("${security.internal.api-token:}")
    private String internalApiToken;

    @RequestMapping("/insert")
    @PreAuthorize("hasRole('ADMIN')")
    public Result insert(@RequestBody UserInterfaceAuth userInterfaceAuth)    {
        return userInterfaceAuthService.insert(userInterfaceAuth);
    }

    @RequestMapping("/update")
    @PreAuthorize("hasRole('ADMIN')")
    public Result update(@RequestBody UserInterfaceAuth userInterfaceAuth){
        return userInterfaceAuthService.update(userInterfaceAuth);
    }
    
    @RequestMapping("/delete")
    @PreAuthorize("hasRole('ADMIN')")
    public Result delete(@RequestParam("id") Integer id){
        return userInterfaceAuthService.delete(id);
    }

    @PreAuthorize("isAuthenticated()")
    @RequestMapping("/selectPage")
    public Result selectPage(@RequestParam(defaultValue = "1") Integer pageNum,
                            @RequestParam(defaultValue = "10") Integer pageSize){
        return userInterfaceAuthService.selectPage(pageNum, pageSize);
    }

    /**
     * 管理端授权列表（跨用户）。
     *
     * <p>管理员可跨用户查询授权；普通用户仅能查询自己的授权。
     */
    @PreAuthorize("hasRole('ADMIN')")
    @RequestMapping("/admin/selectPage")
    public Result adminSelectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                                  @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                                  @RequestParam(value = "userId", required = false) Long userId,
                                  @RequestParam(value = "interfaceId", required = false) Long interfaceId,
                                  @RequestParam(value = "status", required = false) Integer status){
        return userInterfaceAuthService.adminSelectPage(pageNum, pageSize, userId, interfaceId, status);
    }
    
    @RequestMapping("/callApi")
    public Result callApi(@RequestBody Map<String, Object> params, HttpServletRequest request){
        // 1. 来源校验：仅允许网关注入的内部令牌调用
        String internalToken = request.getHeader("X-Internal-Token");
        if (internalApiToken == null || internalApiToken.isBlank()
                || !internalApiToken.equals(internalToken)) {
            return Result.error("非法调用来源");
        }
        // 2. 参数判空与格式校验，避免 NPE / 500
        if (params == null
                || !params.containsKey("userId") || params.get("userId") == null
                || !params.containsKey("interfaceId") || params.get("interfaceId") == null) {
            return Result.error("缺少必要参数 userId / interfaceId");
        }
        Long userId;
        Long interfaceId;
        try {
            userId = Long.valueOf(params.get("userId").toString());
            interfaceId = Long.valueOf(params.get("interfaceId").toString());
        } catch (NumberFormatException e) {
            return Result.error("参数格式错误：userId / interfaceId 必须为数字");
        }
        return userInterfaceAuthService.callApi(userId, interfaceId);
    }

    /**
     * 上游失败返还配额（网关内部调用）：配额已在 callApi 扣除，后端 5xx/超时才调一次。
     * 同 callApi 一样仅认内部令牌。
     */
    @RequestMapping("/refundCall")
    public Result refundCall(@RequestBody Map<String, Object> params, HttpServletRequest request) {
        String internalToken = request.getHeader("X-Internal-Token");
        if (internalApiToken == null || internalApiToken.isBlank()
                || !internalApiToken.equals(internalToken)) {
            return Result.error("非法调用来源");
        }
        if (params == null
                || !(params.get("userId") instanceof Number)
                || !(params.get("interfaceId") instanceof Number)) {
            return Result.error("缺少必要参数 userId / interfaceId");
        }
        userInterfaceAuthService.refundCall(
                ((Number) params.get("userId")).longValue(),
                ((Number) params.get("interfaceId")).longValue());
        return Result.ok();
    }
}
