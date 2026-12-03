package com.api.apiadmin.controller;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.entity.ApiInterfaceParam;
import com.api.apiadmin.service.ApiInterfaceParamService;
import com.api.apiadmin.service.ApiInterfaceService;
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

import java.util.ArrayList;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
/**
 * ApiInterfaceController 接口测试（@WebMvcTest 切片）。
 * 覆盖 insert / update / delete / selectPage / getById / getParams / saveParams。
 * 无 @PreAuthorize，只需把两个 service 替成 mock。
 */
@WebMvcTest(controllers = ApiInterfaceController.class,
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
class ApiInterfaceControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApiInterfaceService apiInterfaceService;
    @MockitoBean
    private ApiInterfaceParamService apiInterfaceParamService;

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
    @DisplayName("/apiInterface/insert")
    void insert() throws Exception {
        when(apiInterfaceService.insert(any(ApiInterface.class))).thenReturn(Result.ok());
        mockMvc.perform(post("/apiInterface/insert")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"if\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/apiInterface/update")
    void update() throws Exception {
        when(apiInterfaceService.update(any(ApiInterface.class))).thenReturn(Result.ok());
        mockMvc.perform(post("/apiInterface/update")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"id\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/apiInterface/delete")
    void delete() throws Exception {
        when(apiInterfaceService.delete(any())).thenReturn(Result.ok());
        mockMvc.perform(get("/apiInterface/delete").param("id", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/apiInterface/selectPage")
    void selectPage() throws Exception {
        // 注意必须桩 5 参数重载：Controller 调用的是 selectPage(pageNum, pageSize, status, authorId, keyword)。
        // 桩成 4 参数版的话 mock 返回 null，响应体为空，断言会报 "No value at JSON path $.code"。
        when(apiInterfaceService.selectPage(any(), any(), any(), any(), any())).thenReturn(Result.ok());
        mockMvc.perform(get("/apiInterface/selectPage"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/apiInterface/{id}")
    void getById() throws Exception {
        when(apiInterfaceService.getById(any())).thenReturn(Result.ok());
        mockMvc.perform(get("/apiInterface/1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/apiInterface/params/{interfaceId}：分别查请求/响应参数")
    void getParams() throws Exception {
        when(apiInterfaceParamService.getByInterfaceId(any(), any()))
                .thenReturn(new ArrayList<ApiInterfaceParam>());
        mockMvc.perform(get("/apiInterface/params/1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("/apiInterface/params/{interfaceId} POST：保存参数")
    void saveParams() throws Exception {
        // saveParams 返回类型未知且返回值被控制器忽略，无需桩；mock 默认 no-op
        mockMvc.perform(post("/apiInterface/params/1")
                        .contentType(MediaType.APPLICATION_JSON).content("[]"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }
}
