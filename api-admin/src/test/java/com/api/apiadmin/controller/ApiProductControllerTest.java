package com.api.apiadmin.controller;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.ApiProduct;
import com.api.apiadmin.service.ApiProductService;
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
 * ApiProductController 接口测试（@WebMvcTest 切片）。
 * 覆盖 insert / update / delete / selectPage / updateStatus 五个端点，全部委派给 ApiProductService。
 */
@WebMvcTest(controllers = ApiProductController.class,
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
class ApiProductControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApiProductService apiProductService;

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
    @DisplayName("/api/product/insert")
    void insert() throws Exception {
        when(apiProductService.insert(any(ApiProduct.class))).thenReturn(Result.ok());
        mockMvc.perform(post("/api/product/insert")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"p\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/product/update")
    void update() throws Exception {
        when(apiProductService.update(any(ApiProduct.class))).thenReturn(Result.ok());
        mockMvc.perform(post("/api/product/update")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"id\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/product/delete")
    void delete() throws Exception {
        when(apiProductService.delete(any())).thenReturn(Result.ok());
        mockMvc.perform(get("/api/product/delete").param("id", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/product/selectPage")
    void selectPage() throws Exception {
        when(apiProductService.selectPage(any(), any(), any(), any())).thenReturn(Result.ok());
        mockMvc.perform(get("/api/product/selectPage"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/api/product/updateStatus")
    void updateStatus() throws Exception {
        when(apiProductService.updateStatus(any(), any())).thenReturn(Result.ok());
        mockMvc.perform(get("/api/product/updateStatus").param("id", "1").param("status", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }
}
