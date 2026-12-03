package com.api.apiadmin.controller;

import com.api.apiadmin.auth.AuthService;
import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.config.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuthController.class,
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
class AuthControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @BeforeEach
    void setUp() {
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(USER_ID, null,
                AuthorityUtils.createAuthorityList("ROLE_USER")));
        SecurityContextHolder.setContext(ctx);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("POST /auth/codes/send")
    void sendCode() throws Exception {
        when(authService.sendCode(anyString(), anyString(), anyString(), any(), any())).thenReturn(Result.ok());
        mockMvc.perform(post("/auth/codes/send")
                        .param("channel", "EMAIL").param("target", "a@b.com").param("purpose", "REGISTER"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("POST /auth/register")
    void register() throws Exception {
        when(authService.register(anyString(), anyString(), anyString(), any(), anyString()))
                .thenReturn(Result.ok("注册成功，请登录"));
        mockMvc.perform(post("/auth/register")
                        .param("channel", "EMAIL").param("target", "a@b.com")
                        .param("code", "123456").param("password", "password123"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("POST /auth/login/password")
    void passwordLogin() throws Exception {
        when(authService.passwordLogin(anyString(), anyString(), any())).thenReturn(Result.ok("token"));
        mockMvc.perform(post("/auth/login/password")
                        .param("account", "alice").param("password", "password123"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("POST /auth/login/code")
    void codeLogin() throws Exception {
        when(authService.codeLogin(anyString(), anyString(), anyString(), any())).thenReturn(Result.ok("token"));
        mockMvc.perform(post("/auth/login/code")
                        .param("channel", "PHONE").param("target", "+8613800138000").param("code", "123456"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("POST /auth/password/reset")
    void resetPassword() throws Exception {
        when(authService.resetPassword(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(Result.ok("密码已重置，请重新登录"));
        mockMvc.perform(post("/auth/password/reset")
                        .param("channel", "EMAIL").param("target", "a@b.com")
                        .param("code", "123456").param("password", "newpassword1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("POST /auth/bind/phone")
    void bindPhone() throws Exception {
        when(authService.bindPhone(eq(USER_ID), anyString(), anyString())).thenReturn(Result.ok("绑定成功"));
        mockMvc.perform(post("/auth/bind/phone")
                        .param("target", "+8613800138000").param("code", "123456"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("POST /auth/bind/email")
    void bindEmail() throws Exception {
        when(authService.bindEmail(eq(USER_ID), anyString(), anyString())).thenReturn(Result.ok("绑定成功"));
        mockMvc.perform(post("/auth/bind/email")
                        .param("target", "a@b.com").param("code", "123456"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }
}
