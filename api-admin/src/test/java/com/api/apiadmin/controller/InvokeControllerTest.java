package com.api.apiadmin.controller;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.entity.App;
import com.api.apiadmin.mapper.ApiInterfaceMapper;
import com.api.apiadmin.service.ApiCallRateLimiter;
import com.api.apiadmin.service.AppService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * InvokeController 接口测试（@WebMvcTest 切片）。
 * 覆盖：
 *  - /invoke/call：接口不存在 / 已禁用 / 正常返回 url（不触发 WebClient）
 *  - /invoke/invoke、/invoke/test：接口不存在 / 已禁用 / 触发限流（tryAcquire=false → 429）.
 * 说明：本控制器成功路径会用 WebClient 真实打到网关(localhost:8090)，属于需要 WireMock/Testcontainers
 * 的“外部依赖”测试，这里只验证决策分支与限流，成功路径留到集成测试阶段。
 */
@WebMvcTest(controllers = InvokeController.class,
        excludeAutoConfiguration = {
                SecurityAutoConfiguration.class,
                SecurityFilterAutoConfiguration.class,
                UserDetailsServiceAutoConfiguration.class
        },
        excludeFilters = {
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = {
                        JwtAuthenticationFilter.class
                })
        })
class InvokeControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApiInterfaceMapper apiInterfaceMapper;
    @MockitoBean
    private AppService appService;
    @MockitoBean
    private ApiCallRateLimiter apiCallRateLimiter;

    @BeforeEach
    void setUp() {
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(USER_ID, null, List.of()));
        SecurityContextHolder.setContext(ctx);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private ApiInterface interfaceOf(int status, String url, Integer urlType, String method) {
        ApiInterface itf = new ApiInterface();
        itf.setId(1);
        itf.setStatus(status);
        itf.setUrl(url);
        itf.setUrlType(urlType);
        itf.setMethod(method);
        return itf;
    }

    // /invoke/call

    @Test
    @DisplayName("/call：接口不存在 → 500 接口不存在")
    void call_notFound() throws Exception {
        when(apiInterfaceMapper.selectById(anyInt())).thenReturn(null);
        mockMvc.perform(get("/invoke/call").param("interfaceId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.msg").value("接口不存在"));
    }

    @Test
    @DisplayName("/call：接口已禁用 → 500 接口已禁用")
    void call_disabled() throws Exception {
        when(apiInterfaceMapper.selectById(anyInt())).thenReturn(interfaceOf(0, "/demo", 1, "GET"));
        mockMvc.perform(get("/invoke/call").param("interfaceId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.msg").value("接口已禁用"));
    }

    @Test
    @DisplayName("/call：接口正常 → 200 返回 url")
    void call_ok() throws Exception {
        when(apiInterfaceMapper.selectById(anyInt())).thenReturn(interfaceOf(1, "/demo", 1, "GET"));
        mockMvc.perform(get("/invoke/call").param("interfaceId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value("/demo"));
    }

    // /invoke/invoke

    @Test
    @DisplayName("/invoke：接口不存在 → 500 接口不存在")
    void invoke_notFound() throws Exception {
        when(apiInterfaceMapper.selectById(anyInt())).thenReturn(null);
        mockMvc.perform(post("/invoke/invoke")
                        .param("interfaceId", "1").param("accessKey", "ak").param("sign", "s")
                        .param("timestamp", "1").param("nonce", "n").param("Authorization", "a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.msg").value("接口不存在"));
    }

    @Test
    @DisplayName("/invoke：接口已禁用 → 500 接口已禁用")
    void invoke_disabled() throws Exception {
        when(apiInterfaceMapper.selectById(anyInt())).thenReturn(interfaceOf(0, "/demo", 1, "GET"));
        mockMvc.perform(post("/invoke/invoke")
                        .param("interfaceId", "1").param("accessKey", "ak").param("sign", "s")
                        .param("timestamp", "1").param("nonce", "n").param("Authorization", "a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.msg").value("接口已禁用"));
    }

    @Test
    @DisplayName("/invoke：触发限流 → 429 过于频繁")
    void invoke_rateLimited() throws Exception {
        when(apiInterfaceMapper.selectById(anyInt())).thenReturn(interfaceOf(1, "/demo", 1, "GET"));
        when(apiCallRateLimiter.tryAcquire(eq("proxy"), eq(USER_ID), anyInt())).thenReturn(false);

        mockMvc.perform(post("/invoke/invoke")
                        .param("interfaceId", "1").param("accessKey", "ak").param("sign", "s")
                        .param("timestamp", "1").param("nonce", "n").param("Authorization", "a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(429))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("过于频繁")));
    }

    // /invoke/test

    @Test
    @DisplayName("/test：触发限流 → 429 过于频繁")
    void test_rateLimited() throws Exception {
        when(apiInterfaceMapper.selectById(anyInt())).thenReturn(interfaceOf(1, "/demo", 1, "GET"));
        when(apiCallRateLimiter.tryAcquire(eq("test"), eq(USER_ID), anyInt())).thenReturn(false);

        mockMvc.perform(post("/invoke/test").param("interfaceId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(429))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("过于频繁")));
    }
}
