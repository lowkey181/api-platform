package com.api.apiadmin.controller;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.UserInterfaceAuth;
import com.api.apiadmin.service.UserInterfaceAuthService;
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
import org.springframework.test.context.TestPropertySource;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.quality.Strictness.LENIENT;

/**
 * UserInterfaceAuthController 接口测试（@WebMvcTest 切片）。
 * 覆盖 insert / update / delete / selectPage（@PreAuthorize isAuthenticated）/ callApi（内部令牌校验）。
 * callApi 用 @Value("${security.internal.api-token:}") 读取令牌，测试里通过 TestPropertySource 注入固定令牌，
 * 并用 X-Internal-Token 请求头模拟网关注入，验证“来源校验”与“参数校验”两条决策分支。
 */
@WebMvcTest(controllers = UserInterfaceAuthController.class,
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
@TestPropertySource(properties = {"security.internal.api-token=test-token"})
@MockitoSettings(strictness = Strictness.LENIENT)
class UserInterfaceAuthControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserInterfaceAuthService userInterfaceAuthService;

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
    @DisplayName("/userInterfaceAuth/insert")
    void insert() throws Exception {
        when(userInterfaceAuthService.insert(any(UserInterfaceAuth.class))).thenReturn(Result.ok());
        mockMvc.perform(post("/userInterfaceAuth/insert")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/userInterfaceAuth/update")
    void update() throws Exception {
        when(userInterfaceAuthService.update(any(UserInterfaceAuth.class))).thenReturn(Result.ok());
        mockMvc.perform(post("/userInterfaceAuth/update")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"id\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/userInterfaceAuth/delete")
    void delete() throws Exception {
        when(userInterfaceAuthService.delete(any())).thenReturn(Result.ok());
        mockMvc.perform(get("/userInterfaceAuth/delete").param("id", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/userInterfaceAuth/selectPage：isAuthenticated 通过")
    void selectPage() throws Exception {
        when(userInterfaceAuthService.selectPage(any(), any())).thenReturn(Result.ok());
        mockMvc.perform(get("/userInterfaceAuth/selectPage"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/userInterfaceAuth/callApi：缺少内部令牌 → 非法调用来源")
    void callApi_illegalSource() throws Exception {
        // 不传 X-Internal-Token 头，令牌不匹配 → 直接拒绝
        mockMvc.perform(post("/userInterfaceAuth/callApi")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":1,\"interfaceId\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.msg").value("非法调用来源"));
    }

    @Test
    @DisplayName("/userInterfaceAuth/callApi：令牌正确但缺参数 → 缺少必要参数")
    void callApi_missingParams() throws Exception {
        mockMvc.perform(post("/userInterfaceAuth/callApi")
                        .header("X-Internal-Token", "test-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.msg").value("缺少必要参数 userId / interfaceId"));
    }

    @Test
    @DisplayName("/userInterfaceAuth/callApi：令牌正确 + 参数齐全 → 委派 service")
    void callApi_ok() throws Exception {
        when(userInterfaceAuthService.callApi(any(), any())).thenReturn(Result.ok());
        mockMvc.perform(post("/userInterfaceAuth/callApi")
                        .header("X-Internal-Token", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":1,\"interfaceId\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }
}