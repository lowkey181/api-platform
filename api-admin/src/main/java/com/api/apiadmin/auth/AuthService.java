package com.api.apiadmin.auth;

import cn.hutool.crypto.SecureUtil;
import cn.hutool.crypto.digest.BCrypt;
import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.mapper.UserMapper;
import com.api.apiadmin.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {
    private static final Pattern PHONE = Pattern.compile("^\\+[1-9]\\d{7,14}$");
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String CHANNEL_PHONE = "PHONE";
    private static final String CHANNEL_EMAIL = "EMAIL";

    private static final String P_REGISTER = "REGISTER";
    private static final String P_LOGIN = "LOGIN";
    private static final String P_RESET = "RESET_PASSWORD";
    private static final String P_BIND_PHONE = "BIND_PHONE";
    private static final String P_BIND_EMAIL = "BIND_EMAIL";

    private final UserMapper userMapper;
    private final StringRedisTemplate redisTemplate;
    private final JwtUtil jwtUtil;
    private final VerificationSender verificationSender;
    private final AuthProperties properties;

    // 验证码发送

    public Result<Void> sendCode(String channel, String target, String purpose, String clientIp, String deviceId) {
        String normalized = normalize(channel, target);
        if (normalized == null || !validPurpose(channel, purpose)) {
            return Result.error("请求参数不合法");
        }

        // 检查发送冷却时间。
        String cooldownKey = key("cooldown", purpose, channel, normalized);
        if (Boolean.TRUE.equals(redisTemplate.hasKey(cooldownKey))) {
            return Result.error("发送过于频繁，请稍后再试");
        }

        // 检查目标每日发送上限。
        if (overLimit(key("daily", purpose, channel, normalized), properties.getDailySendLimit(), 86400)) {
            return Result.error("今日发送次数已达上限");
        }
        // 检查 IP 每日发送上限。
        if (clientIp != null && overLimit(key("ipdaily", purpose, null, clientIp), properties.getIpDailySendLimit(), 86400)) {
            return Result.error("发送请求过于频繁，请稍后再试");
        }
        // 有设备标识时检查设备每日发送上限。
        if (deviceId != null && !deviceId.isBlank()
                && overLimit(key("devdaily", purpose, null, deviceId), properties.getIpDailySendLimit(), 86400)) {
            return Result.error("发送请求过于频繁，请稍后再试");
        }

        // 先保存验证码和冷却状态；发送失败时在下方回滚。
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        String codeKey = key("code", purpose, channel, normalized);
        redisTemplate.opsForValue().set(codeKey, BCrypt.hashpw(code),
                properties.getCodeExpireSeconds(), TimeUnit.SECONDS);
        redisTemplate.opsForValue().set(cooldownKey, "1", properties.getSendCooldownSeconds(), TimeUnit.SECONDS);
        try {
            verificationSender.send(channel, normalized, code, purpose);
        } catch (Exception e) {
            redisTemplate.delete(codeKey);
            redisTemplate.delete(cooldownKey);
            log.warn("验证码下发失败已回滚: channel={}, purpose={}, 原因={}", channel, purpose, e.getMessage());
            return Result.error("验证码发送失败，请稍后重试");
        }
        return Result.ok();
    }

    // 注册

    public Result<String> register(String channel, String target, String code, String password) {
        String normalized = normalize(channel, target);
        if (normalized == null || password == null || password.length() < 8) {
            return Result.error("请提供合法联系方式和至少 8 位密码");
        }
        if (!verify(P_REGISTER, channel, normalized, code)) {
            return Result.error("验证码错误或已过期");
        }
        if (findByChannel(channel, normalized) != null) {
            return Result.error("该联系方式已注册，请直接登录");
        }

        User user = new User();
        user.setUsername(nextUsername());
        user.setPassword(BCrypt.hashpw(password));
        user.setPasswordUpdatedAt(LocalDateTime.now());
        user.setStatus(1);
        user.setRole("USER");
        if (CHANNEL_PHONE.equals(channel)) {
            user.setPhone(normalized);
            user.setPhoneVerifiedAt(LocalDateTime.now());
        } else {
            user.setEmail(normalized);
            user.setEmailVerifiedAt(LocalDateTime.now());
        }
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            return Result.error("该联系方式已注册，请直接登录");
        }
        return Result.ok("注册成功，请登录");
    }

    /** 兼容旧版调用方：旧接口曾额外传入 username，目前用户名仍由系统生成。 */
    public Result<String> register(String channel, String target, String code, String username, String password) {
        return register(channel, target, code, password);
    }

    // 登录

    public Result<String> passwordLogin(String account, String password, String clientIp) {
        String accountKey = account == null ? "" : account.trim();
        if (loginThrottled(accountKey, clientIp)) {
            return Result.error("尝试次数过多，请稍后再试");
        }
        User user = findAccount(account);
        if (user == null || password == null || user.getPassword() == null
                || !BCrypt.checkpw(password, user.getPassword())) {
            recordLoginFailure(accountKey, clientIp);
            return Result.error("账号或密码错误");
        }
        clearLoginFailure(accountKey, clientIp);
        return login(user, clientIp);
    }

    public Result<String> codeLogin(String channel, String target, String code, String clientIp) {
        String normalized = normalize(channel, target);
        if (normalized == null) {
            return Result.error("验证码错误或账号不存在");
        }
        if (loginThrottled(normalized, clientIp)) {
            return Result.error("尝试次数过多，请稍后再试");
        }
        if (!verify(P_LOGIN, channel, normalized, code)) {
            recordLoginFailure(normalized, clientIp);
            return Result.error("验证码错误或已过期");
        }
        User user = findByChannel(channel, normalized);
        if (user == null) {
            recordLoginFailure(normalized, clientIp);
            return Result.error("验证码错误或账号不存在");
        }
        clearLoginFailure(normalized, clientIp);
        return login(user, clientIp);
    }

    private Result<String> login(User user, String clientIp) {
        if (user.getStatus() == null || user.getStatus() != 1) {
            return Result.error("账号已被禁用");
        }
        user.setLastLoginAt(LocalDateTime.now());
        user.setLastLoginIp(clientIp);
        userMapper.updateById(user);
        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), user.getRole());
        redisTemplate.opsForValue().set("login:user:" + user.getId(), token, 2, TimeUnit.HOURS);
        return Result.ok(token);
    }

    // 找回密码

    public Result<String> resetPassword(String channel, String target, String code, String password) {
        String normalized = normalize(channel, target);
        if (normalized == null || password == null || password.length() < 8) {
            return Result.error("请提供合法联系方式和至少 8 位密码");
        }
        if (!verify(P_RESET, channel, normalized, code)) {
            return Result.error("验证码错误或已过期");
        }
        User user = findByChannel(channel, normalized);
        if (user == null) {
            return Result.error("该联系方式尚未注册");
        }
        user.setPassword(BCrypt.hashpw(password));
        user.setPasswordUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);
        // 修改密码后使既有登录态失效：把名下有效 token 转入 jwt 黑名单（JwtFilter 只认该黑名单），强制重新登录。
        // 仅删 login:user: 标记赶不走已签发的无状态 JWT。
        String loginKey = "login:user:" + user.getId();
        String oldToken = redisTemplate.opsForValue().get(loginKey);
        if (oldToken != null && !oldToken.isBlank()) {
            long ttlSeconds = 2 * 3600L;
            try {
                var claims = jwtUtil.parseToken(oldToken);
                if (claims != null && claims.getExpiration() != null) {
                    long remains = (claims.getExpiration().getTime() - System.currentTimeMillis()) / 1000;
                    ttlSeconds = remains > 0 ? Math.min(ttlSeconds, remains + 60) : 0;
                }
            } catch (Exception ignored) {
            }
            if (ttlSeconds > 0) {
                redisTemplate.opsForValue().set("jwt:blacklist:" + oldToken, "1", ttlSeconds, TimeUnit.SECONDS);
            }
        }
        redisTemplate.delete(loginKey);
        return Result.ok("密码已重置，请重新登录");
    }

    // 绑定 / 换绑

    public Result<String> bindPhone(Long userId, String target, String code) {
        String normalized = normalize(CHANNEL_PHONE, target);
        if (normalized == null) {
            return Result.error("手机号格式不正确");
        }
        if (!verify(P_BIND_PHONE, CHANNEL_PHONE, normalized, code)) {
            return Result.error("验证码错误或已过期");
        }
        return bindContact(userId, CHANNEL_PHONE, normalized);
    }

    public Result<String> bindEmail(Long userId, String target, String code) {
        String normalized = normalize(CHANNEL_EMAIL, target);
        if (normalized == null) {
            return Result.error("邮箱格式不正确");
        }
        if (!verify(P_BIND_EMAIL, CHANNEL_EMAIL, normalized, code)) {
            return Result.error("验证码错误或已过期");
        }
        return bindContact(userId, CHANNEL_EMAIL, normalized);
    }

    private Result<String> bindContact(Long userId, String channel, String normalized) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return Result.error("用户不存在");
        }
        User conflict = findByChannel(channel, normalized);
        if (conflict != null && !conflict.getId().equals(userId)) {
            return Result.error("该联系方式已被其他账号绑定");
        }
        if (CHANNEL_PHONE.equals(channel)) {
            user.setPhone(normalized);
            user.setPhoneVerifiedAt(LocalDateTime.now());
        } else {
            user.setEmail(normalized);
            user.setEmailVerifiedAt(LocalDateTime.now());
        }
        userMapper.updateById(user);
        return Result.ok("绑定成功");
    }

    // 验证码校验

    private boolean verify(String purpose, String channel, String target, String code) {
        if (code == null || !code.matches("\\d{6}")) {
            return false;
        }
        String redisKey = key("code", purpose, channel, target);
        String failKey = key("fail", purpose, channel, target);
        String hash = redisTemplate.opsForValue().get(redisKey);
        if (hash == null) {
            return false;
        }
        String fails = redisTemplate.opsForValue().get(failKey);
        int attempts = fails == null ? 0 : Integer.parseInt(fails);
        if (attempts >= properties.getMaxCodeAttempts()) {
            redisTemplate.delete(redisKey);
            redisTemplate.delete(failKey);
            return false;
        }
        if (!BCrypt.checkpw(code, hash)) {
            Long n = redisTemplate.opsForValue().increment(failKey);
            if (n != null && n == 1L) {
                redisTemplate.expire(failKey, properties.getCodeExpireSeconds(), TimeUnit.SECONDS);
            }
            return false;
        }
        redisTemplate.delete(redisKey);
        redisTemplate.delete(failKey);
        return true;
    }

    // 登录限流

    private boolean loginThrottled(String accountKey, String ip) {
        return failedCount("auth:limit:login:acct:" + SecureUtil.md5(accountKey) + ":" + ip) >= properties.getLoginFailLimit()
                || failedCount("auth:limit:login:ip:" + ip) >= properties.getLoginFailLimit() * 4L;
    }

    private void recordLoginFailure(String accountKey, String ip) {
        increment("auth:limit:login:acct:" + SecureUtil.md5(accountKey) + ":" + ip);
        increment("auth:limit:login:ip:" + ip);
    }

    private void clearLoginFailure(String accountKey, String ip) {
        redisTemplate.delete("auth:limit:login:acct:" + SecureUtil.md5(accountKey) + ":" + ip);
    }

    private long failedCount(String key) {
        String v = redisTemplate.opsForValue().get(key);
        return v == null ? 0 : Long.parseLong(v);
    }

    private void increment(String key) {
        Long n = redisTemplate.opsForValue().increment(key);
        if (n != null && n == 1L) {
            redisTemplate.expire(key, properties.getLoginFailWindowSeconds(), TimeUnit.SECONDS);
        }
    }

    // 通用限流（发送）

    private boolean overLimit(String key, long limit, long windowSeconds) {
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, windowSeconds, TimeUnit.SECONDS);
        }
        return count != null && count > limit;
    }

    // 查询与归一化

    private User findAccount(String account) {
        if (account == null) {
            return null;
        }
        String value = account.trim();
        if (value.contains("@")) {
            return userMapper.selectByEmail(value.toLowerCase(Locale.ROOT));
        }
        if (value.startsWith("+")) {
            return userMapper.selectByPhone(value);
        }
        return userMapper.selectByUsername(value);
    }

    private User findByChannel(String channel, String target) {
        return CHANNEL_PHONE.equals(channel) ? userMapper.selectByPhone(target) : userMapper.selectByEmail(target);
    }

    private String normalize(String channel, String target) {
        if (channel == null || target == null) {
            return null;
        }
        String value = target.trim();
        if (CHANNEL_PHONE.equals(channel) && PHONE.matcher(value).matches()) {
            return value;
        }
        if (CHANNEL_EMAIL.equals(channel) && EMAIL.matcher(value).matches()) {
            return value.toLowerCase(Locale.ROOT);
        }
        return null;
    }

    private boolean validPurpose(String channel, String purpose) {
        switch (purpose) {
            case P_REGISTER:
            case P_LOGIN:
            case P_RESET:
                return true;
            case P_BIND_PHONE:
                return CHANNEL_PHONE.equals(channel);
            case P_BIND_EMAIL:
                return CHANNEL_EMAIL.equals(channel);
            default:
                return false;
        }
    }

    private String key(String type, String purpose, String channel, String target) {
        return "auth:" + type + ":" + purpose + ":" + (channel == null ? "" : channel) + ":" + target;
    }

    private String nextUsername() {
        for (int attempt = 0; attempt < 10; attempt++) {
            String username = "user_" + String.format("%08d", RANDOM.nextInt(100_000_000));
            if (userMapper.selectByUsername(username) == null) {
                return username;
            }
        }
        throw new IllegalStateException("无法生成唯一用户名");
    }
}
