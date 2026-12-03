package com.api.apiadmin.controller;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.config.Result;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.App;
import com.api.apiadmin.mapper.AppMapper;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * AppController 接口测试（@WebMvcTest 切片）。
 * 该控制器直接注入了 JdbcTemplate、AppMapper、AppService，且所有端点都有 @PreAuthorize("isAuthenticated()")，
 * 且 listApps 从 SecurityContext 取 Long 型 principal。因此：JdbcTemplate / AppMapper / AppService 全部 @MockitoBean，
 * 并注入带 ROLE_ADMIN 的 Long principal。
 */
@WebMvcTest(controllers = AppController.class,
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
class AppControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbcTemplate;
    @MockitoBean
    private AppService appService;
    @MockitoBean
    private AppMapper appMapper;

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
    @DisplayName("/user/app/key/create")
    void createKey() throws Exception {
        when(appService.insert(anyString())).thenReturn(Result.ok());
        mockMvc.perform(post("/user/app/key/create").param("appName", "my-app"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/app/key/reset：重置后一次性返回新 SK")
    void resetKey() throws Exception {
        when(appService.resetSecretKey(1L)).thenReturn(Result.ok());
        mockMvc.perform(post("/user/app/key/reset").param("appId", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/app/list：从 principal 取 userId 查应用")
    void listApps() throws Exception {
        when(appService.getByUserId(anyLong())).thenReturn(List.of(new App()));
        mockMvc.perform(get("/user/app/list"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/app/admin/list")
    void adminList() throws Exception {
        when(appService.getAllApps()).thenReturn(List.of(new App()));
        mockMvc.perform(get("/user/app/admin/list"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/user/app/admin/count")
    void adminCount() throws Exception {
        when(appService.getAppCount()).thenReturn(SaResult.ok());
        mockMvc.perform(get("/user/app/admin/count"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }
}
