package com.api.apiadmin.auth;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.mapper.UserMapper;
import com.api.apiadmin.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private JwtUtil jwtUtil;
    @Mock
    private VerificationSender verificationSender;
    @Mock
    private ValueOperations<String, String> valueOps;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        authService = new AuthService(userMapper, redisTemplate, jwtUtil, verificationSender, new AuthProperties());
    }

    @Test
    @DisplayName("密码登录：账号不存在时返回统一错误，不泄露账号是否存在")
    void passwordLogin_unknownAccount_returnsUnifiedError() {
        when(userMapper.selectByUsername("nobody")).thenReturn(null);

        Result<String> result = authService.passwordLogin("nobody", "whatever123", "1.2.3.4");

        assertNotNull(result);
        assertEquals(500, result.getCode());
        assertEquals("账号或密码错误", result.getMsg());
    }

    @Test
    @DisplayName("验证码登录：账号不存在时不泄露注册状态")
    void codeLogin_unknownAccount_doesNotLeakExistence() {
        when(valueOps.get(anyString())).thenReturn(null); // 无验证码
        Result<String> result = authService.codeLogin("PHONE", "+8613800138000", "123456", "1.2.3.4");

        assertEquals(500, result.getCode());
        assertEquals("验证码错误或已过期", result.getMsg());
    }

    @Test
    @DisplayName("注册：密码过短被拒绝")
    void register_shortPassword_rejected() {
        Result<String> result = authService.register("EMAIL", "a@b.com", "123456", null, "123");

        assertEquals(500, result.getCode());
        assertEquals("请提供合法联系方式和至少 8 位密码", result.getMsg());
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    @DisplayName("发送验证码：非法手机号被拒绝")
    void sendCode_invalidPhone_rejected() {
        Result<Void> result = authService.sendCode("PHONE", "not-a-phone", "REGISTER", "1.2.3.4", null);

        assertEquals(500, result.getCode());
        assertEquals("请求参数不合法", result.getMsg());
        verify(verificationSender, never()).send(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("发送验证码：合法手机号触发发送")
    void sendCode_validPhone_sends() {
        Result<Void> result = authService.sendCode("PHONE", "+8613800138000", "REGISTER", "1.2.3.4", null);

        assertEquals(200, result.getCode());
        verify(verificationSender).send(eq("PHONE"), eq("+8613800138000"), anyString(), eq("REGISTER"));
    }
}
