package com.api.apiadmin.service;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.entity.UserInterfaceAuth;
import com.api.apiadmin.mapper.ApiInterfaceMapper;
import com.api.apiadmin.mapper.UserInterfaceAuthMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ApiInterfaceService 单元测试：内部接口（urlType=1）必须由管理员发布。
 *
 * <p>为什么单独测 Service 而不是复用 {@code ApiInterfaceControllerTest}：
 * 那个 @WebMvcTest 把 ApiInterfaceService 整个 mock 掉了，权限逻辑一行都不会执行。
 * 而"谁能发布内部接口"是本项目的关键安全边界（内部接口的 url 会被网关当作
 * 内部服务路由路径直接转发），必须有真实执行的用例覆盖。</p>
 */
@ExtendWith(MockitoExtension.class)
class ApiInterfaceServiceTest {

    private static final Long USER_ID = 100L;
    private static final Long ADMIN_ID = 1L;
    private static final String EXTERNAL_URL = "https://api.example.com/v1/query";

    @Mock
    private ApiInterfaceMapper apiInterfaceMapper;
    @Mock
    private UserInterfaceAuthMapper userInterfaceAuthMapper;

    @InjectMocks
    private ApiInterfaceService service;

    /**
     * MyBatis-Plus 的「实体 → 列名」lambda 缓存平时由 mapper 扫描写满。
     * 纯单元测试里没有扫描过程，会抛
     * {@code MybatisPlusException: can not find lambda cache for this entity}，
     * 这里手工预热。仅测试环境问题，生产无影响。
     */
    @BeforeAll
    static void warmUpLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ApiInterface.class);
        TableInfoHelper.initTableInfo(assistant, UserInterfaceAuth.class);
    }

    @BeforeEach
    void setUp() throws Exception {
        // ServiceImpl 的 baseMapper 是 protected 字段，Mockito 未必注入，这里用反射兜底
        Field f = findBaseMapperField();
        f.setAccessible(true);
        f.set(service, apiInterfaceMapper);
    }

    /**
     * ServiceImpl 的 baseMapper 是 protected 字段，Mockito 未必注入，这里用反射兜底。
     *
     * 按字段名查找，避免误选同为 {@code BaseMapper} 子接口的 {@code apiInterfaceMapper}。
     */
    private static Field findBaseMapperField() throws Exception {
        Class<?> c = ApiInterfaceService.class;
        while (c != null) {
            for (Field f : c.getDeclaredFields()) {
                if ("baseMapper".equals(f.getName())) {
                    return f;
                }
            }
            c = c.getSuperclass();
        }
        throw new IllegalStateException("未找到 baseMapper 字段");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void loginAsUser() {
        login(USER_ID, "ROLE_USER");
    }

    private void loginAsAdmin() {
        login(ADMIN_ID, "ROLE_ADMIN");
    }

    private void login(Long principal, String... roles) {
        Authentication auth = new UsernamePasswordAuthenticationToken(principal, null,
                AuthorityUtils.createAuthorityList(roles));
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);
    }

    /**
     * 真实 MyBatis 的 insert 会把自增主键回填到实体上；mock 下不会，
     * 而不回填会导致 insert() 末尾的 {@code Long.valueOf(apiInterface.getId())} 抛 NPE。
     * 需要在"预期会真正落库"的用例里调用。
     */
    private void stubInsertWithGeneratedId() {
        when(apiInterfaceMapper.insert(any(ApiInterface.class))).thenAnswer(invocation -> {
            ApiInterface a = invocation.getArgument(0);
            a.setId(101);
            return 1;
        });
    }

    private static ApiInterface draft(Integer urlType, String url, String externalUrl) {
        ApiInterface a = new ApiInterface();
        a.setName("测试接口");
        a.setUrl(url);
        a.setMethod("GET");
        a.setUrlType(urlType);
        a.setExternalUrl(externalUrl);
        return a;
    }

    // insert

    @Test
    @DisplayName("普通用户发布内部接口(urlType=1) → 403 拒绝，且不落库")
    void insert_internalAsUser_rejected() {
        loginAsUser();
        Result result = service.insert(draft(1, "/api/internal/secret", null));

        assertEquals(403, result.getCode());
        verify(apiInterfaceMapper, never()).insert(any(ApiInterface.class));
    }

    @Test
    @DisplayName("普通用户不传 urlType（默认内部）→ 同样 403，不能靠缺省值蒙混过关")
    void insert_missingUrlTypeAsUser_rejected() {
        loginAsUser();
        ApiInterface a = draft(null, "/api/internal/secret", null);

        Result result = service.insert(a);

        assertEquals(403, result.getCode());
        verify(apiInterfaceMapper, never()).insert(any(ApiInterface.class));
    }

    @Test
    @DisplayName("管理员发布内部接口 → 放行，且按管理员指定状态生效")
    void insert_internalAsAdmin_allowed() {
        loginAsAdmin();
        stubInsertWithGeneratedId();
        ApiInterface a = draft(1, "/api/demo/hello", null);
        a.setStatus(1);

        Result result = service.insert(a);

        assertEquals(200, result.getCode());
        ArgumentCaptor<ApiInterface> captor = ArgumentCaptor.forClass(ApiInterface.class);
        verify(apiInterfaceMapper).insert(captor.capture());
        ApiInterface saved = captor.getValue();
        assertEquals(1, saved.getUrlType());
        assertEquals(Integer.valueOf(1), saved.getStatus());
        // 内部接口不允许残留外链地址
        assertEquals(null, saved.getExternalUrl());
    }

    @Test
    @DisplayName("普通用户发布外部接口 → 正常放行，但强制进入待审核(status=2)")
    void insert_externalAsUser_pendingReview() {
        loginAsUser();
        stubInsertWithGeneratedId();
        ApiInterface a = draft(2, "/api/user/weather", EXTERNAL_URL);
        a.setStatus(1); // 试图直接上架

        Result result = service.insert(a);

        assertEquals(200, result.getCode());
        ArgumentCaptor<ApiInterface> captor = ArgumentCaptor.forClass(ApiInterface.class);
        verify(apiInterfaceMapper).insert(captor.capture());
        ApiInterface saved = captor.getValue();
        assertEquals(2, saved.getUrlType());
        assertEquals(Integer.valueOf(2), saved.getStatus(), "外部接口必须强制待审核，不能由发布者自行上架");
        assertEquals(USER_ID, saved.getAuthorId());
    }

    // update

    @Test
    @DisplayName("普通用户把外部接口改成内部类型(2→1) → 403（这是绕过审核+EgressGuard 的口子）")
    void update_userSwitchesExternalToInternal_rejected() {
        loginAsUser();
        ApiInterface existing = draft(2, "/api/user/weather", EXTERNAL_URL);
        existing.setId(7);
        existing.setAuthorId(USER_ID);
        existing.setStatus(1);
        when(apiInterfaceMapper.selectById(7)).thenReturn(existing);

        ApiInterface payload = new ApiInterface();
        payload.setId(7);
        payload.setUrlType(1);
        payload.setExternalUrl("");

        Result result = service.update(payload);

        assertEquals(403, result.getCode());
        verify(apiInterfaceMapper, never()).updateById(any(ApiInterface.class));
    }

    @Test
    @DisplayName("普通用户修改内部接口路由路径 → 403")
    void update_userChangesInternalUrl_rejected() {
        loginAsUser();
        ApiInterface existing = draft(1, "/api/demo/hello", null);
        existing.setId(8);
        existing.setAuthorId(USER_ID);
        existing.setStatus(1);
        when(apiInterfaceMapper.selectById(8)).thenReturn(existing);

        ApiInterface payload = new ApiInterface();
        payload.setId(8);
        payload.setUrlType(1);
        payload.setUrl("/userInterfaceAuth/callApi"); // 直指 api-admin 内部鉴权接口

        Result result = service.update(payload);

        assertEquals(403, result.getCode());
        verify(apiInterfaceMapper, never()).updateById(any(ApiInterface.class));
    }

    @Test
    @DisplayName("管理员改路径类型(2→1) → 放行")
    void update_adminSwitchesUrlType_allowed() {
        loginAsAdmin();
        ApiInterface existing = draft(2, "/api/demo/hello", EXTERNAL_URL);
        existing.setId(9);
        existing.setAuthorId(USER_ID);
        existing.setStatus(1);
        when(apiInterfaceMapper.selectById(9)).thenReturn(existing);

        ApiInterface payload = new ApiInterface();
        payload.setId(9);
        payload.setUrlType(1);
        payload.setExternalUrl("");

        Result result = service.update(payload);

        assertEquals(200, result.getCode());
        verify(apiInterfaceMapper).updateById(any(ApiInterface.class));
    }

    @Test
    @DisplayName("普通用户改外部地址 → 放行但回退待审核(status=2)，不能借编辑自行上架")
    void update_userChangesExternalUrl_backToReview() {
        loginAsUser();
        ApiInterface existing = draft(2, "/api/user/weather", EXTERNAL_URL);
        existing.setId(10);
        existing.setAuthorId(USER_ID);
        existing.setStatus(1); // 已上架
        when(apiInterfaceMapper.selectById(10)).thenReturn(existing);

        ApiInterface payload = new ApiInterface();
        payload.setId(10);
        payload.setUrlType(2);
        payload.setExternalUrl("https://api.another.com/v2");

        Result result = service.update(payload);

        assertEquals(200, result.getCode());
        ArgumentCaptor<ApiInterface> captor = ArgumentCaptor.forClass(ApiInterface.class);
        verify(apiInterfaceMapper).updateById(captor.capture());
        assertEquals(Integer.valueOf(2), captor.getValue().getStatus());
    }

    @Test
    @DisplayName("普通用户不能自行上架内部接口（历史脏数据兜底：status 0 请求改成 1 无效）")
    void update_userCannotSelfPublishInternal() {
        loginAsUser();
        ApiInterface existing = draft(1, "/api/demo/hello", null);
        existing.setId(11);
        existing.setAuthorId(USER_ID);
        existing.setStatus(0);
        when(apiInterfaceMapper.selectById(11)).thenReturn(existing);

        ApiInterface payload = new ApiInterface();
        payload.setId(11);
        payload.setUrlType(1);
        payload.setStatus(1); // 试图自行上架

        Result result = service.update(payload);

        assertEquals(200, result.getCode());
        ArgumentCaptor<ApiInterface> captor = ArgumentCaptor.forClass(ApiInterface.class);
        verify(apiInterfaceMapper).updateById(captor.capture());
        assertEquals(Integer.valueOf(0), captor.getValue().getStatus(),
                "内部接口的上下架只能由管理员决定，作者请求上架应保持原状");
    }

    @Test
    @DisplayName("普通用户仍可编辑自己外部接口的非路由字段（如描述），不被误伤")
    void update_userCanEditNonRoutingFields() {
        loginAsUser();
        ApiInterface existing = draft(2, "/api/user/weather", EXTERNAL_URL);
        existing.setId(12);
        existing.setAuthorId(USER_ID);
        existing.setStatus(1);
        when(apiInterfaceMapper.selectById(12)).thenReturn(existing);

        ApiInterface payload = new ApiInterface();
        payload.setId(12);
        payload.setUrlType(2);
        payload.setDescription("更新后的描述");

        Result result = service.update(payload);

        assertEquals(200, result.getCode());
        ArgumentCaptor<ApiInterface> captor = ArgumentCaptor.forClass(ApiInterface.class);
        verify(apiInterfaceMapper).updateById(captor.capture());
        assertEquals("更新后的描述", captor.getValue().getDescription());
        assertEquals(Integer.valueOf(1), captor.getValue().getStatus(), "未触碰安全字段，不应改变上架状态");
        assertNotNull(captor.getValue());
    }
}
