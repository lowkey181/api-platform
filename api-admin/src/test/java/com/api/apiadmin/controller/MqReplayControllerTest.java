package com.api.apiadmin.controller;

import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.config.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

/** 使用 {@code @WebMvcTest} 验证消息重放接口的预览和重放流程。 */
@WebMvcTest(controllers = MqReplayController.class,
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
@TestPropertySource(properties = {
        "spring.rabbitmq.exchange.log=log-exchange",
        "spring.rabbitmq.routing.log=log-routing",
        "app.mq.failed-log-key=mq:failed:api-call-log"
})
@MockitoSettings(strictness = Strictness.LENIENT)
class MqReplayControllerTest {

    private static final Long USER_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private StringRedisTemplate redisTemplate;
    @MockitoBean
    private RabbitTemplate rabbitTemplate;
    @MockitoBean
    private ListOperations<String, String> listOperations;

    @BeforeEach
    void setUp() {
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(USER_ID, null,
                AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
        SecurityContextHolder.setContext(ctx);
        // 配置 opsForList() 返回的 mock 对象。
        when(redisTemplate.opsForList()).thenReturn(listOperations);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("/mq/replay/log：dryRun=true → 不重放，仅返回队列长度")
    void replay_dryRun() throws Exception {
        when(listOperations.size(any())).thenReturn(5L);
        mockMvc.perform(post("/mq/replay/log").param("batchSize", "10").param("dryRun", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.queued").value(5));
    }

    @Test
    @DisplayName("/mq/replay/log：真实重放 → 出队并经由 RabbitMQ 重发")
    void replay_execute() throws Exception {
        when(listOperations.size(any())).thenReturn(1L);
        // 第一次 rightPop 返回一条失败消息，之后返回 null（模拟队列耗尽）→ 重放 1 条
        when(listOperations.rightPop(any())).thenReturn("{\"interfaceId\":1}", (String) null);

        mockMvc.perform(post("/mq/replay/log").param("batchSize", "10").param("dryRun", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.replayed").value(1));

        // 验证确实把消息发到了 RabbitMQ
        verify(rabbitTemplate).convertAndSend(anyString(), anyString(), Optional.ofNullable(any()));
    }
}
