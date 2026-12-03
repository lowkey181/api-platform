package com.api.apiadmin.controller.gateway;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.App;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * GatewayController 接口测试（@WebMvcTest 切片）。
 * /api/sign/generate 无 @PreAuthorize，根据 accessKey 查 secretKey 后用 HMAC-SHA256 生成签名返回。
 * 验证：查到 App → 返回 200 且 data 为签名串；查不到 → 返回错误（控制器对 null 的 NPE 由 service 层兜底）。
 */
@WebMvcTest(controllers = GatewayController.class,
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
class GatewayControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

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
    @DisplayName("/api/sign/generate：查到 App → 返回签名")
    void generateSign_ok() throws Exception {
        App app = new App();
        app.setAccessKey("ak-001");
        app.setSecretKey("sk-001");
        when(appService.getByAccessKey(anyString())).thenReturn(app);

        mockMvc.perform(post("/api/sign/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accessKey\":\"ak-001\",\"timestamp\":\"123\",\"nonce\":\"n\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists());
    }

    @Test
    @DisplayName("/api/sign/generate：查不到 App → 返回错误")
    void generateSign_notFound() throws Exception {
        when(appService.getByAccessKey(anyString())).thenReturn(null);

        mockMvc.perform(post("/api/sign/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accessKey\":\"missing\",\"timestamp\":\"123\",\"nonce\":\"n\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));
    }
}
