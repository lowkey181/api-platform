package com.api.apiadmin.controller;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.Blacklist;
import com.api.apiadmin.service.GatewayConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "网关配置管理")
@RestController
@RequestMapping("/admin/gateway/config")
@PreAuthorize("hasRole('ADMIN')")
public class GatewayConfigController {

    @Autowired
    private GatewayConfigService gatewayConfigService;

    @Operation(summary = "获取所有网关配置")
    @GetMapping
    public SaResult getAllConfigs() {
        return SaResult.ok().setData(gatewayConfigService.getAllConfigs());
    }

    @Operation(summary = "获取限流配置")
    @GetMapping("/rate-limit")
    public SaResult getRateLimitConfig() {
        return SaResult.ok().setData(gatewayConfigService.getRateLimitConfig());
    }

    @Operation(summary = "更新限流配置")
    @PostMapping("/rate-limit")
    public SaResult updateRateLimit(@RequestBody Map<String, Object> config) {
        return gatewayConfigService.updateRateLimit(config);
    }

    @Operation(summary = "获取出网配置")
    @GetMapping("/egress")
    public SaResult getEgressConfig() {
        return SaResult.ok().setData(gatewayConfigService.getEgressConfig());
    }

    @Operation(summary = "更新出网配置")
    @PostMapping("/egress")
    public SaResult updateEgress(@RequestBody Map<String, Object> config) {
        return gatewayConfigService.updateEgress(config);
    }

    @Operation(summary = "获取鉴权配置")
    @GetMapping("/auth")
    public SaResult getAuthConfig() {
        return SaResult.ok().setData(gatewayConfigService.getAuthConfig());
    }

    @Operation(summary = "更新鉴权配置")
    @PostMapping("/auth")
    public SaResult updateAuth(@RequestBody Map<String, Object> config) {
        return gatewayConfigService.updateAuth(config);
    }

    @Operation(summary = "获取缓存配置")
    @GetMapping("/cache")
    public SaResult getCacheConfig() {
        return SaResult.ok().setData(gatewayConfigService.getCacheConfig());
    }

    @Operation(summary = "更新缓存配置")
    @PostMapping("/cache")
    public SaResult updateCache(@RequestBody Map<String, Object> config) {
        return gatewayConfigService.updateCache(config);
    }

    @Operation(summary = "获取签名配置")
    @GetMapping("/sign")
    public SaResult getSignConfig() {
        return SaResult.ok().setData(gatewayConfigService.getSignConfig());
    }

    @Operation(summary = "更新签名配置")
    @PostMapping("/sign")
    public SaResult updateSign(@RequestBody Map<String, Object> config) {
        return gatewayConfigService.updateSign(config);
    }

    @Operation(summary = "获取熔断配置")
    @GetMapping("/circuit-breaker")
    public SaResult getCircuitBreakerConfig() {
        return SaResult.ok().setData(gatewayConfigService.getCircuitBreakerConfig());
    }

    @Operation(summary = "更新熔断配置")
    @PostMapping("/circuit-breaker")
    public SaResult updateCircuitBreaker(@RequestBody Map<String, Object> config) {
        return gatewayConfigService.updateCircuitBreaker(config);
    }

    // 黑名单管理
    @Operation(summary = "黑名单分页")
    @GetMapping("/blacklist/page")
    public SaResult getBlacklistPage(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize,
            @RequestParam(required = false) Integer status) {
        return gatewayConfigService.getBlacklistPage(pageNum, pageSize, status);
    }

    @Operation(summary = "添加黑名单")
    @PostMapping("/blacklist")
    public SaResult addBlacklist(@RequestBody Blacklist blacklist) {
        return gatewayConfigService.addBlacklist(blacklist);
    }

    @Operation(summary = "删除黑名单")
    @DeleteMapping("/blacklist/{id}")
    public SaResult deleteBlacklist(@PathVariable Long id) {
        return gatewayConfigService.deleteBlacklist(id);
    }

    @Operation(summary = "更新黑名单")
    @PutMapping("/blacklist")
    public SaResult updateBlacklist(@RequestBody Blacklist blacklist) {
        return gatewayConfigService.updateBlacklist(blacklist);
    }
}