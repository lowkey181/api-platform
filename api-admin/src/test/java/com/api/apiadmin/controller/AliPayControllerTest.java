package com.api.apiadmin.controller;

import com.alipay.api.AlipayApiException;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.alipay.api.internal.util.AlipaySignature;
import com.api.apiadmin.config.AlipayTemplate;
import com.api.apiadmin.config.JwtAuthenticationFilter;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.ApiProduct;
import com.api.apiadmin.entity.OrderInfo;
import com.api.apiadmin.entity.PayRecord;
import com.api.apiadmin.service.ApiProductService;
import com.api.apiadmin.service.OrderInfoService;
import com.api.apiadmin.service.PayRecordService;
import com.api.apiadmin.service.UserInterfaceAuthService;
import com.api.apiadmin.service.UserRechargeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AliPayController 接口测试（@WebMvcTest 切片：只加载 Web 层，协作者全部 @MockitoBean 替掉）。
 * 重点覆盖 /alipay/notify 支付宝异步回调的“验签决策树”：
 *   - trade_status 非 TRADE_SUCCESS → 直接 success（无需验签）
 *   - 验签失败 → failure
 *   - 验签通过但 appId 不匹配 → failure
 *   - 验签通过但金额被篡改 → failure
 *   - 验签通过 + appId/金额一致 + 未支付 → success 并落库（订单/支付记录/额度/充值）
 *   - 并发/重复回调没抢到订单 → success 但不再重复发额度
 * 以及 /alipay/createOrder 的失败语义：
 *   - 未登录 → 401 JSON（而不是强转 anonymousUser 抛 500）
 *   - 支付宝未配置 → 502 + 真实原因（而不是 200 的「支付表单格式错误」）
 * 注意：AlipaySignature.rsaCheckV1 是静态方法，用 Mockito 5 内置的 mockStatic 打桩。
 * 若运行时报 “static mocking not supported”，在 pom 的 test 依赖里加 mockito-inline 即可。
 */
@WebMvcTest(controllers = AliPayController.class,
        // 关掉 Spring Security 默认过滤器链（否则会要求登录，挡住请求）
        excludeAutoConfiguration = {
                SecurityAutoConfiguration.class,
                SecurityFilterAutoConfiguration.class,
                UserDetailsServiceAutoConfiguration.class
        },
        // 排除项目自己的 JWT 过滤器 / 拦截器 / WebMvc 配置，避免它们拦截测试请求
        excludeFilters = {
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = {
                        JwtAuthenticationFilter.class
                })
        })
class AliPayControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AlipayTemplate alipayTemplate;
    @MockitoBean
    private OrderInfoService orderInfoService;
    @MockitoBean
    private PayRecordService payRecordService;
    @MockitoBean
    private UserInterfaceAuthService userInterfaceAuthService;
    @MockitoBean
    private ApiProductService apiProductService;
    @MockitoBean
    private UserRechargeService userRechargeService;

    private MockedStatic<AlipaySignature> alipaySignatureMock;

    /**
     * 预热 MyBatis-Plus 的「实体 → 列名」lambda 缓存。
     *
     * <p>{@code new LambdaUpdateWrapper<OrderInfo>().eq(OrderInfo::getId, ...)} 解析列名时依赖
     * {@code TableInfoHelper} 的缓存，该缓存平时由 mapper 扫描（MyBatis 启动）写满。
     * {@code @WebMvcTest} 是 Web 层切片，不加载 MyBatis，缓存为空，会抛
     * <pre>MybatisPlusException: can not find lambda cache for this entity [com.api.apiadmin.entity.OrderInfo]</pre>
     * 把回调处理打成 failure（正是这次跑测试暴露出来的）。这里手工注册 OrderInfo 的表信息，
     * 让切片测试能真实走到 wrapper 构建之后的分支。</p>
     */
    @BeforeAll
    static void warmUpLambdaCache() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace("com.api.apiadmin.mapper.OrderInfoMapper");
        TableInfoHelper.initTableInfo(assistant, OrderInfo.class);
    }

    @BeforeEach
    void setUp() {
        alipaySignatureMock = mockStatic(AlipaySignature.class);
        when(alipayTemplate.getAlipayPublicKey()).thenReturn("test-public-key");
        when(alipayTemplate.getAppId()).thenReturn("app-123");
    }

    @AfterEach
    void tearDown() {
        alipaySignatureMock.close();
        SecurityContextHolder.clearContext();
    }

    /** 把 rsaCheckV1 桩成返回指定验签结果（用 lambda 形式才能在 mockStatic 上打桩） */
    private void stubSign(boolean verified) {
        alipaySignatureMock.when(() ->
                AlipaySignature.rsaCheckV1(anyMap(), anyString(), anyString(), anyString())
        ).thenReturn(verified);
    }

    @Test
    @DisplayName("回调 trade_status 非 TRADE_SUCCESS → 直接 success（不验签）")
    void notify_nonTradeSuccess_returnsSuccess() throws Exception {
        mockMvc.perform(post("/alipay/notify")
                        .param("trade_status", "TRADE_FINISHED"))
                .andExpect(status().isOk())
                .andExpect(content().string("success"));
    }

    @Test
    @DisplayName("验签失败 → failure")
    void notify_signFail_returnsFailure() throws Exception {
        stubSign(false);
        mockMvc.perform(post("/alipay/notify")
                        .param("trade_status", "TRADE_SUCCESS")
                        .param("app_id", "app-123")
                        .param("out_trade_no", "ORDER1")
                        .param("total_amount", "100.00"))
                .andExpect(status().isOk())
                .andExpect(content().string("failure"));
    }

    @Test
    @DisplayName("验签通过但 appId 不匹配 → failure")
    void notify_appIdMismatch_returnsFailure() throws Exception {
        stubSign(true);
        // 回调里的 app_id 与配置的 getAppId() 不一致
        mockMvc.perform(post("/alipay/notify")
                        .param("trade_status", "TRADE_SUCCESS")
                        .param("app_id", "DIFFERENT-APP")
                        .param("out_trade_no", "ORDER1")
                        .param("total_amount", "100.00"))
                .andExpect(status().isOk())
                .andExpect(content().string("failure"));
    }

    @Test
    @DisplayName("验签通过但金额与订单不一致（防篡改）→ failure")
    void notify_amountMismatch_returnsFailure() throws Exception {
        stubSign(true);
        OrderInfo order = new OrderInfo();
        order.setId(1L);
        order.setUserId(1L);
        order.setTotalAmount(new BigDecimal("99.00")); // 库里是 99，回调说 100
        order.setPayStatus(0);
        when(orderInfoService.getByOrderNo("ORDER1")).thenReturn(order);

        mockMvc.perform(post("/alipay/notify")
                        .param("trade_status", "TRADE_SUCCESS")
                        .param("app_id", "app-123")
                        .param("out_trade_no", "ORDER1")
                        .param("total_amount", "100.00"))
                .andExpect(status().isOk())
                .andExpect(content().string("failure"));
    }

    @Test
    @DisplayName("验签通过 + appId/金额一致 + 未支付 → success 并落库")
    void notify_valid_successAndPersist() throws Exception {
        stubSign(true);
        OrderInfo order = new OrderInfo();
        order.setId(1L);
        order.setUserId(7L);
        order.setInterfaceId(5L);
        order.setProductId(9L);
        order.setTotalAmount(new BigDecimal("100.00"));
        order.setPayStatus(0);
        when(orderInfoService.getByOrderNo("ORDER1")).thenReturn(order);
        when(apiProductService.getCallCountById(9L)).thenReturn(100L);
        // 条件更新确保只有一个回调能处理该订单。
        when(orderInfoService.update(any(Wrapper.class))).thenReturn(true);

        mockMvc.perform(post("/alipay/notify")
                        .param("trade_status", "TRADE_SUCCESS")
                        .param("app_id", "app-123")
                        .param("out_trade_no", "ORDER1")
                        .param("total_amount", "100.00")
                        .param("trade_no", "ALI123"))
                .andExpect(status().isOk())
                .andExpect(content().string("success"));

        // 断言下游落库动作都被正确触发
        verify(orderInfoService).update(any(Wrapper.class));
        verify(payRecordService).save1(any(PayRecord.class));
        verify(userInterfaceAuthService).addUserInterfaceCount(any(OrderInfo.class));
        verify(userRechargeService).save(any());
    }

    @Test
    @DisplayName("并发/重复回调：抢占订单失败 → success 但不再重复发额度（旧实现是先读后写，会发两次）")
    void notify_lostRace_doesNotGrantQuotaAgain() throws Exception {
        stubSign(true);
        OrderInfo order = new OrderInfo();
        order.setId(1L);
        order.setUserId(7L);
        order.setInterfaceId(5L);
        order.setProductId(9L);
        order.setTotalAmount(new BigDecimal("100.00"));
        order.setPayStatus(0); // 读到的还是未支付（另一个线程刚好还没写完）
        when(orderInfoService.getByOrderNo("ORDER1")).thenReturn(order);
        // 条件更新影响 0 行：说明已被其它回调处理
        when(orderInfoService.update(any(Wrapper.class))).thenReturn(false);

        mockMvc.perform(post("/alipay/notify")
                        .param("trade_status", "TRADE_SUCCESS")
                        .param("app_id", "app-123")
                        .param("out_trade_no", "ORDER1")
                        .param("total_amount", "100.00")
                        .param("trade_no", "ALI123"))
                .andExpect(status().isOk())
                .andExpect(content().string("success"));

        verify(payRecordService, never()).save1(any(PayRecord.class));
        verify(userInterfaceAuthService, never()).addUserInterfaceCount(any(OrderInfo.class));
        verify(userRechargeService, never()).save(any());
    }

    // /alipay/createOrder：失败时返回非 2xx 状态码和 JSON。

    @Test
    @DisplayName("createOrder：未登录 → 401 JSON（不再把 anonymousUser 强转 Long 抛 ClassCastException）")
    void createOrder_anonymous_returns401Json() throws Exception {
        mockMvc.perform(get("/alipay/createOrder").param("productId", "1"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    @DisplayName("createOrder：支付宝未配置 → 502 + 真实原因，而不是 200 的「支付表单格式错误」")
    void createOrder_alipayNotConfigured_returns502WithRealReason() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(7L, null, List.of()));

        ApiProduct product = new ApiProduct();
        product.setId(1L);
        product.setInterfaceId(5L);
        product.setProductName("测试套餐");
        product.setPrice(new BigDecimal("9.90"));
        when(apiProductService.getById(1L)).thenReturn(product);

        OrderInfo created = new OrderInfo();
        created.setId(100L);
        created.setOrderNo("ORDER-TEST-1");
        created.setTotalAmount(new BigDecimal("9.90"));
        when(orderInfoService.insert(any(OrderInfo.class))).thenReturn(SaResult.ok().setData(created));
        when(alipayTemplate.pay(any(OrderInfo.class), anyString()))
                .thenThrow(new AlipayApiException("支付宝支付未配置完成，缺少：appId（ALIPAY_APP_ID）"));

        mockMvc.perform(get("/alipay/createOrder").param("productId", "1"))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(502))
                .andExpect(jsonPath("$.msg", containsString("ALIPAY_APP_ID")));
    }
}
