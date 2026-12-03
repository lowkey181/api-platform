package com.api.apiadmin.controller;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.config.Result;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.service.AppService;
import com.api.apiadmin.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import  org.mockito.junit.jupiter.MockitoSettings;
import  org.mockito.quality.Strictness;

/**
 * UserController 接口测试（@WebMvcTest 切片）。
 * 混合端点：login/register/logout/getUserCount 无安全；info(@PreAuthorize isAuthenticated)、
 * selectPage/updateStatus/deleteUser(@PreAuthorize hasRole('ADMIN'))。统一用 ROLE_ADMIN 的 Long principal 覆盖。
 */
@WebMvcTest(controllers = UserController.class,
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
@MockitoSettings(strictness = Strictness.LENIENT)
class UserControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;
    @MockitoBean
    private AppService appService;

    @BeforeEach
    void setUp() {
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(USER_ID, null,
                AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
        SecurityContextHolder.setContext(ctx);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("/user/login")
    void login() throws Exception {
        when(userService.login(any(), any())).thenReturn(Result.ok());
        mockMvc.perform(post("/user/login").param("username", "u").param("password", "p"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/register")
    void register() throws Exception {
        when(userService.register(any())).thenReturn(Result.ok());
        mockMvc.perform(post("/user/register")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"u\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/logout")
    void logout() throws Exception {
        when(userService.logout(any())).thenReturn(Result.ok());
        mockMvc.perform(post("/user/logout"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/getUserCount")
    void getUserCount() throws Exception {
        when(userService.getUserCount()).thenReturn(SaResult.ok());
        mockMvc.perform(get("/user/getUserCount"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/info：isAuthenticated 通过，返回用户信息")
    void info() throws Exception {
        when(userService.getById(anyLong())).thenReturn(new User());
        when(appService.getAllAccessKey(anyLong())).thenReturn(null);
        mockMvc.perform(get("/user/info"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/selectPage：hasRole('ADMIN') 通过")
    void selectPage() throws Exception {
        when(userService.selectPage(any(), any())).thenReturn(Result.ok());
        mockMvc.perform(get("/user/selectPage"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/updateStatus：hasRole('ADMIN') 通过")
    void updateStatus() throws Exception {
        when(userService.updateStatus(any(), any())).thenReturn(Result.ok());
        mockMvc.perform(get("/user/updateStatus").param("id", "1").param("status", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/delete：hasRole('ADMIN') 通过")
    void deleteUser() throws Exception {
        when(userService.deleteUser(any())).thenReturn(Result.ok());
        mockMvc.perform(get("/user/delete").param("id", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }
}
