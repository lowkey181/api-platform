package com.api.apiadmin.service;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.App;
import com.api.apiadmin.mapper.AppMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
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
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AppService 的密钥返回策略测试。
 *
 * <p>为什么单独测 Service 而不是 {@code AppControllerTest}：那个 @WebMvcTest 把
 * AppService 整个 mock 掉了，「列表到底有没有泄漏 secretKey」这条断言不会真正执行。
 * 而 SK 是计费凭证，泄漏即等于交出该应用的全部调用额度，必须有用例守住。</p>
 *
 * <p>同时守住反向风险：{@link AppService#getByUserIdWithSecret} 若被误删或被改成脱敏版本，
 * 签名生成 / 在线测试 / Agent 直调会拿到 null 的 SK，签出必然验不过的签名 —— 这类故障
 * 比泄漏更隐蔽（报错点离改动点很远），所以正反两个方向都要有断言。</p>
 */
@ExtendWith(MockitoExtension.class)
class AppServiceTest {

    private static final Long USER_ID = 100L;
    private static final Long OTHER_USER_ID = 200L;
    private static final String PLAIN_SK = "skPlainText32CharsForTestOnlyXXXX";

    @Mock
    private AppMapper appMapper;

    @InjectMocks
    private AppService service;

    /**
     * MyBatis-Plus 的「实体 → 列名」lambda 缓存平时由 mapper 扫描写满。
     * 纯单元测试里没有扫描过程，会抛
     * {@code MybatisPlusException: can not find lambda cache for this entity}，
     * 这里手工预热。仅测试环境问题，生产无影响。
     */
    @BeforeAll
    static void warmUpLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, App.class);
    }

    @BeforeEach
    void setUp() throws Exception {
        // ServiceImpl 的 baseMapper 是 protected 字段，Mockito 未必注入，这里用反射兜底
        Field f = findBaseMapperField();
        f.setAccessible(true);
        f.set(service, appMapper);

        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(
                USER_ID, null, AuthorityUtils.createAuthorityList("ROLE_USER")));
        SecurityContextHolder.setContext(ctx);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    /**
     * ServiceImpl 的 baseMapper 是 protected 字段，Mockito 未必注入，这里用反射兜底。
     *
     * 注意：不能只按类型找 {@code BaseMapper}。Service 自己还有
     * {@code @Autowired private AppMapper appMapper}，而 AppMapper 也是 BaseMapper 的子接口，
     * 按类型遍历会先命中它 —— 结果是"把 appMapper 字段设置成了同一个 mock"，
     * baseMapper 仍是 null，直到有测试调到 list()/page() 才抛
     * {@code baseMapper can not be null}。按字段名精确查找才稳。
     */
    private static Field findBaseMapperField() throws Exception {
        Class<?> c = AppService.class;
        while (c != null) {
            for (Field f : c.getDeclaredFields()) {
                if ("baseMapper".equals(f.getName())) {
                    return f;
                }
            }
            c = c.getSuperclass();
        }
        throw new IllegalStateException("未找到 ServiceImpl.baseMapper 字段");
    }

    private static App appWithSecret() {
        App app = new App();
        app.setId(1L);
        app.setUserId(USER_ID);
        app.setAppName("my-app");
        app.setAccessKey("akPlain");
        app.setSecretKey(PLAIN_SK);
        app.setStatus(1);
        return app;
    }

    @Test
    @DisplayName("getByUserId：列表必须脱敏，secretKey 恒为 null")
    void getByUserId_masksSecretKey() {
        when(appMapper.selectList(any())).thenReturn(List.of(appWithSecret()));

        List<App> apps = service.getByUserId(USER_ID);

        assertEquals(1, apps.size());
        // accessKey 可以展示（它只是身份标识，单独泄漏签不出有效请求）
        assertEquals("akPlain", apps.get(0).getAccessKey());
        assertNull(apps.get(0).getSecretKey(), "列表接口不得回显 secretKey");
    }

    @Test
    @DisplayName("getByUserIdWithSecret：内部代签链路必须拿得到明文，否则签不出有效签名")
    void getByUserIdWithSecret_keepsSecretKey() {
        when(appMapper.selectList(any())).thenReturn(List.of(appWithSecret()));

        List<App> apps = service.getByUserIdWithSecret(USER_ID);

        assertEquals(1, apps.size());
        assertEquals(PLAIN_SK, apps.get(0).getSecretKey());
    }

    @Test
    @DisplayName("创建应用：明文 SK 随返回值一次性给出，且长度为 32")
    void insert_returnsPlainKeysOnce() {
        Result result = service.insert("my-app");

        assertEquals(200, result.getCode());
        App created = (App) result.getData();
        assertNotNull(created);
        assertEquals(32, created.getSecretKey().length());
        assertEquals(24, created.getAccessKey().length());
        assertEquals(USER_ID, created.getUserId());
        assertEquals(1, created.getStatus());
    }

    @Test
    @DisplayName("创建应用：应用名前后空格会被裁掉，超长名被拒绝")
    void insert_validatesAppName() {
        assertEquals(200, service.insert("  spaced  ").getCode());

        ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
        verify(appMapper).insert(captor.capture());
        assertEquals("spaced", captor.getValue().getAppName());

        // 前端已限制，但服务端才是真边界：空白名与超长名都必须被拒
        assertEquals(500, service.insert("   ").getCode());
        assertEquals(500, service.insert("x".repeat(51)).getCode());
        verify(appMapper, times(1)).insert(any(App.class));
    }

    @Test
    @DisplayName("重置密钥：只能重置自己的应用，越权返回 403 且不落库")
    void resetSecretKey_rejectsOtherUsersApp() {
        App other = appWithSecret();
        other.setUserId(OTHER_USER_ID);
        when(appMapper.selectById(1L)).thenReturn(other);

        Result result = service.resetSecretKey(1L);

        assertEquals(403, result.getCode());
        verify(appMapper, never()).updateById(any(App.class));
        // 对外文案不区分"不存在"和"无权"，避免用 id 探测他人应用
        assertTrue(result.getMsg().contains("无权") || result.getMsg().contains("不存在"));
    }

    @Test
    @DisplayName("重置密钥：生成新的 32 位 SK、旧 SK 被覆盖，且只回传这一次")
    void resetSecretKey_rotatesSecretKey() {
        when(appMapper.selectById(1L)).thenReturn(appWithSecret());

        Result result = service.resetSecretKey(1L);

        assertEquals(200, result.getCode());
        App returned = (App) result.getData();
        assertNotNull(returned);
        assertEquals(32, returned.getSecretKey().length());
        assertEquals("akPlain", returned.getAccessKey(), "AK 不变，调用方无需改配置");
        assertEquals("my-app", returned.getAppName());

        ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
        verify(appMapper).updateById(captor.capture());
        // 只带 id + secretKey，updateById 会跳过 null，不会误改其他列
        assertEquals(1L, captor.getValue().getId());
        assertEquals(returned.getSecretKey(), captor.getValue().getSecretKey());
        assertNull(captor.getValue().getUserId());
    }

    @Test
    @DisplayName("重置密钥：缺少 appId 直接报错")
    void resetSecretKey_requiresAppId() {
        assertEquals(500, service.resetSecretKey(null).getCode());
        verify(appMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("管理端列表同样不返回 secretKey")
    void getAllApps_masksSecretKey() {
        when(appMapper.selectList(null)).thenReturn(List.of(appWithSecret()));

        List<App> apps = service.getAllApps();

        assertEquals(1, apps.size());
        assertNull(apps.get(0).getSecretKey(), "管理端列表不得回显 secretKey");
    }
}
