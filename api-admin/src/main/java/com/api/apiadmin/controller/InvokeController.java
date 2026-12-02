package com.api.apiadmin.controller;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.entity.App;
import com.api.apiadmin.mapper.ApiInterfaceMapper;
import com.api.apiadmin.service.AppService;
import com.api.apiadmin.service.UserInterfaceAuthService;
import com.api.apiadmin.service.ApiCallLogService;
import com.api.apiadmin.util.AuditMeta;
import com.api.apiadmin.util.ExternalUrlValidator;
import com.api.apiadmin.util.HmacSHA256Utils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.function.client.WebClient;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;

@Slf4j
@RestController
@RequestMapping("/invoke")
public class InvokeController {

    @Autowired
    private ApiInterfaceMapper apiInterfaceMapper;
    @Autowired
    private AppService appService;
    @Autowired
    private com.api.apiadmin.service.ApiCallRateLimiter apiCallRateLimiter;
    @Autowired
    private UserInterfaceAuthService userInterfaceAuthService;
    @Autowired
    private ApiCallLogService apiCallLogService;

    /** 直调上游的共享 WebClient（单例复用连接池；逐请求 create 会耗尽连接） */
    private volatile WebClient sharedWebClient;

    private WebClient sharedWebClient() {
        WebClient client = sharedWebClient;
        if (client == null) {
            synchronized (this) {
                client = sharedWebClient;
                if (client == null) {
                    client = WebClient.create();
                    sharedWebClient = client;
                }
            }
        }
        return client;
    }

    @PreAuthorize("isAuthenticated()")
    @RequestMapping("/call")
    public Result getInterfaceUrl(@RequestParam Integer interfaceId) {
        ApiInterface apiInterface = apiInterfaceMapper.selectById(interfaceId);
        if (apiInterface == null) return Result.error("接口不存在");
        if (!Integer.valueOf(1).equals(apiInterface.getStatus())) return Result.error("接口已禁用");
        return Result.ok(apiInterface.getUrl());
    }

    @PreAuthorize("isAuthenticated()")
    @RequestMapping("/invoke")
    public Result invokeInterface(
            @RequestParam Integer interfaceId,
            @RequestParam String accessKey,
            @RequestParam String sign,
            @RequestParam String timestamp,
            @RequestParam String nonce,
            @RequestParam String Authorization,
            @RequestParam(required = false) String body,
            HttpServletRequest request) {
        boolean quotaDeducted = false;
        long callStartTime = System.currentTimeMillis();
        ApiInterface callInterface = null;
        Long callUserId = null;
        boolean callLogWritten = false;
        try {
            ApiInterface apiInterface = apiInterfaceMapper.selectById(interfaceId);
            callInterface = apiInterface;
            if (apiInterface == null) return Result.error("接口不存在");
            if (!Integer.valueOf(1).equals(apiInterface.getStatus())) return Result.error("接口已禁用");

            Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            callUserId = userId;
            if (!apiCallRateLimiter.tryAcquire("proxy", userId, interfaceId)) {
                return Result.error(429, "接口调用过于频繁，请稍后再试");
            }

            // 外部接口不会经过网关，必须在直接发起 WebClient 请求前完成权限校验。
            // 内部接口交给网关校验，避免一次调用被重复扣减调用次数。
            if (isExternal(apiInterface)) {
                Result permissionResult = userInterfaceAuthService.callApi(userId, interfaceId.longValue());
                if (permissionResult.getCode() != 200) {
                    return permissionResult.setCode(403);
                }
                quotaDeducted = true;
            }

            String interfaceUrl = apiInterface.getUrl();
            String targetUrl;
            if (isExternal(apiInterface)) {
                // 外部接口必须用 externalUrl（真实目标）；url 只是路由路径，用它请求必错。
                targetUrl = apiInterface.getExternalUrl();
                if (targetUrl == null || targetUrl.isBlank()) {
                    return Result.error("外部接口地址缺失，请联系管理员");
                }
            } else {
                targetUrl = "http://localhost:8090/api" + interfaceUrl;
            }
            log.info("通过网关调用接口: {}", targetUrl);

            // 直调外部不受网关 EgressGuard 约束，运行时复检一次（防 DNS 重绑定到内网）。
            if (isExternal(apiInterface)) {
                String egressError = ExternalUrlValidator.validateRuntime(targetUrl);
                if (egressError != null) {
                    log.warn("出网目标被拒绝: interfaceId={}, 原因={}", interfaceId, egressError);
                    return Result.error(403, "出网目标不被允许");
                }
            }

            HttpHeaders headers = new HttpHeaders();
            if (apiInterface.getUrlType() == null || apiInterface.getUrlType() != 2) {
                headers.set("accessKey", accessKey);
                headers.set("sign", sign);
                headers.set("timestamp", timestamp);
                headers.set("nonce", nonce);
                headers.set("Authorization", Authorization);
            }
            headers.set("Accept-Encoding", "identity");

            org.springframework.web.reactive.function.client.WebClient.RequestBodySpec requestBodySpec;
            org.springframework.http.HttpMethod httpMethod = "GET".equalsIgnoreCase(apiInterface.getMethod())
                    ? HttpMethod.GET : HttpMethod.POST;
            requestBodySpec = sharedWebClient()
                    .method(httpMethod)
                    .uri(targetUrl)
                    .headers(h -> h.addAll(headers));
            if (!"GET".equalsIgnoreCase(apiInterface.getMethod()) && body != null) {
                requestBodySpec.bodyValue(body);
            }
            long directCallStartTime = System.currentTimeMillis();
            java.util.concurrent.atomic.AtomicInteger statusCode = new java.util.concurrent.atomic.AtomicInteger(0);
            String responseBody = requestBodySpec.exchangeToMono(response -> {
                statusCode.set(response.statusCode().value());
                return response.bodyToMono(String.class);
            }).defaultIfEmpty("").timeout(java.time.Duration.ofSeconds(30)).block();
            long useTime = System.currentTimeMillis() - directCallStartTime;

            if (isExternal(apiInterface)) {
                saveDirectCallLog(userId, interfaceId, accessKey, body, responseBody,
                        statusCode.get(), useTime,
                        AuditMeta.clientIp(request), null);
                callLogWritten = true;
            }

            log.info("网关返回状态码: {}, 响应长度: {}", statusCode.get(),
                    responseBody != null ? responseBody.length() : 0);
            // 外部直调上游 5xx：本地扣的配额返还（内部接口由网关统一返还，这里不管）。
            if (isExternal(apiInterface) && statusCode.get() >= 500) {
                userInterfaceAuthService.refundCall(userId, interfaceId.longValue());
            }
            return Result.ok(java.util.Map.of(
                    "httpStatus", statusCode.get(),
                    "useTime", useTime,
                    "response", responseBody
            ));
        } catch (Exception e) {
            log.error("调用网关失败: {}", e.getMessage(), e);
            if (!callLogWritten && isExternal(callInterface) && callUserId != null) {
                saveDirectCallLog(callUserId, interfaceId, accessKey, body, null, 0,
                        System.currentTimeMillis() - callStartTime, AuditMeta.clientIp(request), e.getMessage());
            }
            refundDirectQuota(quotaDeducted, interfaceId);
            return Result.error("调用接口失败: " + e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/test")
    public Result testInterface(@RequestParam Integer interfaceId,
                                @RequestParam(required = false) String body,
                                HttpServletRequest request) {
        long startTime = System.currentTimeMillis();
        boolean quotaDeducted = false;
        ApiInterface callInterface = null;
        Long callUserId = null;
        String callAccessKey = null;
        boolean callLogWritten = false;
        try {
            ApiInterface apiInterface = apiInterfaceMapper.selectById(interfaceId);
            callInterface = apiInterface;
            if (apiInterface == null) return Result.error("接口不存在");
            if (!Integer.valueOf(1).equals(apiInterface.getStatus())) return Result.error("接口已禁用");

            String interfaceUrl = apiInterface.getUrl();
            String targetUrl;
            if (isExternal(apiInterface)) {
                // 外部全URL从 externalUrl 取（真实目标）；url 只是路由路径。
                targetUrl = apiInterface.getExternalUrl();
                if (targetUrl == null || targetUrl.isBlank()) {
                    return Result.error("外部接口地址缺失，请联系管理员");
                }
            } else {
                targetUrl = "http://localhost:8090/api" + interfaceUrl; // 内部路径，走网关
            }
            log.info("测试接口: {}", targetUrl);

            // 直调外部不受网关 EgressGuard 约束，运行时复检一次（防 DNS 重绑定到内网）。
            if (isExternal(apiInterface)) {
                String egressError = ExternalUrlValidator.validateRuntime(targetUrl);
                if (egressError != null) {
                    log.warn("出网目标被拒绝: interfaceId={}, 原因={}", interfaceId, egressError);
                    return Result.error(403, "出网目标不被允许");
                }
            }

            Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            callUserId = userId;
            if (!apiCallRateLimiter.tryAcquire("test", userId, interfaceId)) {
                return Result.error(429, "接口测试过于频繁，请稍后再试");
            }
            if (isExternal(apiInterface)) {
                Result permissionResult = userInterfaceAuthService.callApi(userId, interfaceId.longValue());
                if (permissionResult.getCode() != 200) {
                    return permissionResult.setCode(403);
                }
                quotaDeducted = true;
            }
            // 服务端代签需要 secretKey 明文，走 WithSecret 版本（getByUserId 已脱敏）
            Optional<App> appOpt = appService.getByUserIdWithSecret(userId).stream()
                    .filter(a -> a.getStatus() == 1)
                    .findFirst();
            if (appOpt.isEmpty()) {
                return Result.error("请先在\"我的应用\"中创建应用");
            }
            App app = appOpt.get();
            callAccessKey = app.getAccessKey();

            String timestamp = String.valueOf(System.currentTimeMillis());
            // nonce 用完整 32 位随机串：8 字符仅 32bit 熵，并发稍高即生日碰撞致合法请求被判重放。
            String nonce = java.util.UUID.randomUUID().toString().replace("-", "");
             java.util.Map<String, String> signParams = new java.util.TreeMap<>();
             signParams.put("accessKey", app.getAccessKey());
             signParams.put("timestamp", timestamp);
             signParams.put("nonce", nonce);
             String sign = com.api.apiadmin.controller.SignController.sign(signParams, app.getSecretKey());

            String authHeader = request.getHeader("Authorization");
            HttpHeaders headers = new HttpHeaders();
            if (apiInterface.getUrlType() == null || apiInterface.getUrlType() != 2) {
                headers.set("accessKey", app.getAccessKey());
                headers.set("sign", sign);
                headers.set("timestamp", timestamp);
                headers.set("nonce", nonce);
                headers.set("Authorization", authHeader);
            }
            headers.set("Accept-Encoding", "identity");

            if ("GET".equalsIgnoreCase(apiInterface.getMethod()) && body != null && !body.isBlank()) {
                try {
                    com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                    java.util.Map<String, String> queryMap = mapper.readValue(body, new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, String>>() {});
                    StringBuilder qs = new StringBuilder();
                    for (var e : queryMap.entrySet()) {
                        if (qs.length() > 0) qs.append("&");
                        qs.append(java.net.URLEncoder.encode(e.getKey(), "UTF-8"))
                          .append("=")
                          .append(java.net.URLEncoder.encode(e.getValue(), "UTF-8"));
                    }
                    if (qs.length() > 0) {
                        targetUrl += (targetUrl.contains("?") ? "&" : "?") + qs;
                    }
                } catch (Exception e) {
                    log.warn("解析 query 参数失败: {}", e.getMessage());
                }
            }

            org.springframework.web.reactive.function.client.WebClient.RequestBodySpec requestBodySpec;
            org.springframework.http.HttpMethod httpMethod = "GET".equalsIgnoreCase(apiInterface.getMethod())
                    ? HttpMethod.GET : HttpMethod.POST;
            requestBodySpec = sharedWebClient()
                    .method(httpMethod)
                    .uri(targetUrl)
                    .headers(h -> h.addAll(headers));
            if (!"GET".equalsIgnoreCase(apiInterface.getMethod()) && body != null) {
                requestBodySpec.bodyValue(body);
            }
            java.util.concurrent.atomic.AtomicInteger statusCode2 = new java.util.concurrent.atomic.AtomicInteger(0);
            String responseBody = requestBodySpec.exchangeToMono(response -> {
                statusCode2.set(response.statusCode().value());
                return response.bodyToMono(String.class);
            }).defaultIfEmpty("").timeout(java.time.Duration.ofSeconds(30)).block();

            long useTime = System.currentTimeMillis() - startTime;
            if (isExternal(apiInterface)) {
                saveDirectCallLog(userId, interfaceId, app.getAccessKey(), body, responseBody,
                        statusCode2.get(), useTime, AuditMeta.clientIp(request), null);
                callLogWritten = true;
            }
            log.info("测试完成 - 状态: {}, 耗时: {}ms, 响应长度: {}", statusCode2.get(), useTime,
                    responseBody != null ? responseBody.length() : 0);

            // 外部直调上游 5xx：本地扣的配额返还。
            if (quotaDeducted && statusCode2.get() >= 500) {
                userInterfaceAuthService.refundCall(userId, interfaceId.longValue());
            }

            return Result.ok(java.util.Map.of(
                    "httpStatus", statusCode2.get(),
                    "useTime", useTime,
                    "response", responseBody
            ));
        } catch (Exception e) {
            long useTime = System.currentTimeMillis() - startTime;
            log.error("测试接口失败: {}", e.getMessage(), e);
            if (!callLogWritten && isExternal(callInterface) && callUserId != null) {
                saveDirectCallLog(callUserId, interfaceId, callAccessKey, body, null, 0,
                        useTime, AuditMeta.clientIp(request), e.getMessage());
            }
            refundDirectQuota(quotaDeducted, interfaceId);
            String errorMsg = e.getMessage();
            if (errorMsg != null && errorMsg.contains("Connection refused")) {
                errorMsg = "网关服务不可用，请确认网关是否启动";
            }
            return Result.ok(java.util.Map.of(
                    "httpStatus", 0,
                    "useTime", useTime,
                    "error", errorMsg
            ));
        }
    }

    private boolean isExternal(ApiInterface apiInterface) {
        return apiInterface != null && apiInterface.getUrlType() != null && apiInterface.getUrlType() == 2;
    }

    /** 外部接口由 api-admin 直连，不经过网关 SignFilter，因此在这里补齐调用日志。 */
    private void saveDirectCallLog(Long userId, Integer interfaceId, String accessKey,
                                   String requestBody, String responseBody, Integer httpStatus,
                                   long useTime, String requestIp, String error) {
        try {
            com.api.apiadmin.entity.ApiCallLog callLog = new com.api.apiadmin.entity.ApiCallLog();
            callLog.setUserId(userId);
            callLog.setInterfaceId(interfaceId == null ? null : interfaceId.longValue());
            callLog.setAccessKey(AuditMeta.truncate(accessKey, 64));
            callLog.setRequestIp(AuditMeta.truncate(requestIp, 64));
            callLog.setRequestParams(AuditMeta.maskParams(requestBody));
            callLog.setResponseResult(AuditMeta.maskParams(responseBody));
            callLog.setHttpStatusCode(httpStatus);
            callLog.setStatus(error == null && httpStatus != null && httpStatus >= 200 && httpStatus < 300 ? 1 : 0);
            callLog.setErrorMsg(AuditMeta.truncate(error, 1000));
            callLog.setUseTime(Math.max(0, useTime));
            callLog.setCreateTime(java.time.LocalDateTime.now());
            apiCallLogService.save(callLog);
        } catch (Exception e) {
            // 日志失败不能改变已完成的上游调用结果，但必须留下服务端告警便于排查。
            log.error("后台直连调用日志入库失败，interfaceId={}", interfaceId, e);
        }
    }

    /**
     * 直调外部异常兜底返还：仅配额已扣时返还（内部接口由网关统一返还）。
     * 自身异常只记日志。
     */
    private void refundDirectQuota(boolean quotaDeducted, Integer interfaceId) {
        if (!quotaDeducted || interfaceId == null) {
            return;
        }
        try {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            Long userId = authentication != null && authentication.getPrincipal() instanceof Long
                    ? (Long) authentication.getPrincipal() : null;
            if (userId != null) {
                userInterfaceAuthService.refundCall(userId, interfaceId.longValue());
            }
        } catch (Exception e) {
            log.warn("配额返还失败: {}", e.getMessage());
        }
    }
}
