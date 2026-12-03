package com.api.apiadmin.controller;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.Blacklist;
import com.api.apiadmin.service.BlacklistService;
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
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
/**
 * BlacklistController 接口测试（@WebMvcTest 切片）。
 * 覆盖 add / delete / update / getPage，全部委派给 BlacklistService。
 * BlacklistService 的业务逻辑由 ApiAdminIntegrationTest 集成测试覆盖，
 * 这里只验证控制器层的请求路由与委派是否正确。
 */
@WebMvcTest(controllers = BlacklistController.class,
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
class BlacklistControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BlacklistService blacklistService;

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
    @DisplayName("/api/blacklist/add")
    void add() throws Exception {
        when(blacklistService.addBlacklist(any(Blacklist.class))).thenReturn(SaResult.ok());
        mockMvc.perform(post("/api/blacklist/add")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ip\":\"1.2.3.4\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/blacklist/delete")
    void delete() throws Exception {
        when(blacklistService.deleteBlacklist(any())).thenReturn(SaResult.ok());
        mockMvc.perform(get("/api/blacklist/delete").param("id", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/blacklist/update")
    void update() throws Exception {
        when(blacklistService.updateBlacklist(any(Blacklist.class))).thenReturn(SaResult.ok());
        mockMvc.perform(post("/api/blacklist/update")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"id\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/blacklist/getPage")
    void getPage() throws Exception {
        when(blacklistService.getPage(any(), any(), any())).thenReturn(SaResult.ok());
        mockMvc.perform(get("/api/blacklist/getPage"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }
}
