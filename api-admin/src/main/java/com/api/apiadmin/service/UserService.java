package com.api.apiadmin.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.BCrypt;
import com.api.apiadmin.config.Result;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.mapper.UserMapper;
import com.api.apiadmin.util.JwtUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

@Service
public class UserService extends ServiceImpl<UserMapper, User> {
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private JwtUtil jwtUtil;
    @Autowired
    private StringRedisTemplate redisTemplate;

    public Result login(String username, String password) {
        // 1. 查询用户
        User user = userMapper.selectByUsername(username);
        if (user == null) {
            return Result.error("用户不存在");
        }

        // 2. 校验密码
        if (user.getStatus() == null || user.getStatus() != 1) {
            return Result.error("user disabled");
        }
        if (password == null || user.getPassword() == null || !BCrypt.checkpw(password, user.getPassword())) {
            return Result.error("密码错误");
        }

        String redisKey = "login:user:" + user.getId();
        Boolean hasLoginObj = redisTemplate.hasKey(redisKey);
        boolean hasLogin = Boolean.TRUE.equals(hasLoginObj);

        // 已登录 → 直接返回，不让重复登录
        if (hasLogin) {
            redisTemplate.delete(redisKey);
//            return Result.fail("您已登录，请勿重复登录！");
        }

        // 3. 生成 JWT
        String token = jwtUtil.generateToken(user.getId(), username, user.getRole());
        // 4. 存入 Redis（2小时过期）
        redisTemplate.opsForValue().set(redisKey, token, 2, TimeUnit.HOURS);
        // 5. 返回成功 + token
        return Result.ok(token);
    }
    
    public Result logout(HttpServletRequest request) {
        // userId 从安全上下文取：没有任何过滤器设置 request 的 userId 属性，旧写法恒为 null。
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        Long userId = authentication != null && authentication.getPrincipal() instanceof Long
                ? (Long) authentication.getPrincipal() : null;

        // 将 token 加入黑名单（主动失效）
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            String blacklistKey = "jwt:blacklist:" + token;
            // 以 token 剩余过期时间为 TTL，避免无效 key 残留
            redisTemplate.opsForValue().set(blacklistKey, "1", 2, TimeUnit.HOURS);
        }

        String redisKey = "login:user:" + userId;
        if (userId != null) {
            redisTemplate.delete(redisKey);
        }
        return Result.ok("退出成功");
    }

    public Result register(User user) {
        return Result.error("请使用手机号或邮箱验证码注册");
    }

    public Result selectPage(Integer pageNum, Integer pageSize) {
        return selectPage(pageNum, pageSize, null, null);
    }

    /**
     * 带筛选的用户分页。
     *
     * @param keyword 用户名/邮箱/手机号模糊匹配，管理端搜索框用
     * @param role    ADMIN / USER
     */
    public Result selectPage(Integer pageNum, Integer pageSize, String keyword, String role) {
        Page<User> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<User>()
                .and(StrUtil.isNotBlank(keyword), w -> w
                        .like(User::getUsername, keyword)
                        .or().like(User::getEmail, keyword)
                        .or().like(User::getPhone, keyword))
                .eq(StrUtil.isNotBlank(role), User::getRole, role)
                .orderByDesc(User::getCreateTime);
        Page<User> result = page(page, wrapper);
        // 移除密码字段
        result.getRecords().forEach(user -> user.setPassword(null));
        return Result.ok(result);
    }

    public Result updateStatus(Long id, Integer status) {
        User user = getById(id);
        if (user == null) {
            return Result.error("用户不存在");
        }
        user.setStatus(status);
        updateById(user);
        if (status == null || status != 1) {
            redisTemplate.delete("login:user:" + id);
        }
        return Result.ok("更新成功");
    }

    public Result deleteUser(Long id) {
        if (id == null) {
            return Result.error("用户ID不能为空");
        }
        removeById(id);
        redisTemplate.delete("login:user:" + id);
        return Result.ok("删除成功");
    }
    // 获取用户数量,不包括禁用的
    public SaResult getUserCount() {
        Long count = count(new LambdaQueryWrapper<User>()
                .eq(User::getRole, "USER")
                .eq(User::getStatus, 1));//1表示正常，0表示禁用
        return SaResult.ok().setData(count);
    }

}
