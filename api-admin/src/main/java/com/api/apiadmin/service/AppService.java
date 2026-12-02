package com.api.apiadmin.service;

import cn.hutool.core.util.StrUtil;
import com.api.apiadmin.config.Result;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.App;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.mapper.AppMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.toolkit.JoinWrappers;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.List;

@Service
public class AppService extends ServiceImpl<AppMapper, App> {
    /** 计费凭证必须用密码学安全随机数（RandomUtil 系 ThreadLocalRandom，可预测）。 */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String KEY_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    /** 与前端输入框限制保持一致（前端可绕过，服务端才是真边界）。 */
    private static final int APP_NAME_MAX_LENGTH = 50;
    @Autowired
    private AppMapper appMapper;

    public List<String> getAllAccessKey(Long userId){
        MPJLambdaWrapper<App> wrapper = new MPJLambdaWrapper<App>()
                .select(App::getAccessKey)
                .eq(App::getUserId, userId);
        List<App> appList = appMapper.selectJoinList(wrapper);
        return appList.stream()
                .map(App::getAccessKey)
                .collect(java.util.stream.Collectors.toList());
    }

    /**
     * 查询用户的应用列表（**对外契约，默认脱敏**）。
     *
     * secretKey 是"服务端只认签、不认人"的计费凭证，泄漏即等于交出该应用的全部调用额度。
     * 因此本方法一律把 secretKey 置空，明文只在两个时机各返回一次：
     * ① 创建应用（{@link #insert}）② 自助重置（{@link #resetSecretKey}）。
     *
     * 采用"默认安全"而不是"默认明文 + 调用方自己脱敏"：后续任何人新增一个
     * 返回 App 列表的接口，拿到的都是已脱敏的数据，不会因为漏写一行而重新泄漏。
     * 内部代签链路需要明文时，必须显式调用 {@link #getByUserIdWithSecret}。
     */
    public List<App> getByUserId(Long userId) {
        return getByUserIdWithSecret(userId).stream()
                .peek(app -> app.setSecretKey(null))
                .toList();
    }

    /**
     * 查询用户的应用列表（**含 secretKey 明文**）。
     * 仅供服务端代签链路内部使用（签名生成 / 在线测试 / Agent 直调），
     * 绝不可把返回值直接透出给前端 —— 需要对外返回时用 {@link #getByUserId}。
     */
    public List<App> getByUserIdWithSecret(Long userId) {
        return list(new LambdaQueryWrapper<App>()
                .eq(App::getUserId, userId)
                .orderByDesc(App::getCreateTime));
    }

    public List<App> getAllApps() {
        // 管理列表只用于运维，不返回可直接调用 API 的 Secret Key。
        return appMapper.selectList(null).stream()
                .peek(app -> app.setSecretKey(null))
                .toList();
    }

    /**
     * 分页查询管理端应用。
     */
    public SaResult adminSelectPage(Integer pageNum, Integer pageSize, String keyword, Long userId) {
        MPJLambdaWrapper<App> wrapper = JoinWrappers.lambda(App.class)
                .selectAll(App.class)
                .selectAs(User::getUsername, App::getUsername)
                .leftJoin(User.class, User::getId, App::getUserId)
                // 用 nested 包住 OR：直接链式 .or() 会因为在 AND 之上叠加优先级而把
                // WHERE 变成 "appName LIKE ? OR accessKey LIKE ? AND userId = ?"，筛选结果全错。
                .and(StrUtil.isNotBlank(keyword), w -> ((MPJLambdaWrapper<App>) w)
                        .like(App::getAppName, keyword)
                        .or().like(App::getAccessKey, keyword))
                .eq(userId != null, App::getUserId, userId)
                .orderByDesc(App::getCreateTime);

        Page<App> page = new Page<>(pageNum, pageSize);
        Page<App> result = appMapper.selectJoinPage(page, App.class, wrapper);
        // 无论怎么查，管理端列表都不回显 Secret Key
        result.getRecords().forEach(app -> app.setSecretKey(null));
        return SaResult.ok().setData(result);
    }

    /**
     * 启/停用应用。
     *
     * <p>网关 SignFilter 每次都现查库且带 {@code status = 1} 条件（无缓存），
     * 所以这里置 0 后旧 AK/SK 立即失效，不需要等缓存过期。
     */
    public SaResult updateAppStatus(Long id, Integer status) {
        App existing = appMapper.selectById(id);
        if (existing == null) {
            return SaResult.error("应用不存在");
        }
        appMapper.update(null, new LambdaUpdateWrapper<App>()
                .eq(App::getId, id)
                .set(App::getStatus, status));
        return SaResult.ok().setData(status);
    }


    // 根据accessKey查密钥（网关鉴权用）。重行时取第一条而非抛异常变 500。
    public App getByAccessKey(String accessKey) {
        return getOne(new LambdaQueryWrapper<App>()
                .eq(App::getAccessKey, accessKey)
                .last("LIMIT 1"), false);
    }

    public Result insert(String appName) {
        String name = appName == null ? "" : appName.trim();
        if (name.isEmpty()) {
            return Result.error("请输入应用名称");
        }
        // 服务端校验长度，不能依赖前端校验。
        if (name.length() > APP_NAME_MAX_LENGTH) {
            return Result.error("应用名称不能超过 " + APP_NAME_MAX_LENGTH + " 个字符");
        }
        // 内部令牌直调时 principal 是字符串，直接强转会 500；无身份按未登录处理
        Long userId = currentUserId();
        if (userId == null) {
            return Result.error(401, "未登录");
        }

        // 生成密钥（CSPRNG，62 字符集：24 位 AK / 32 位 SK）
        String accessKey = randomKey(24);
        String secretKey = randomKey(32);

        // 保存数据库
        App app = new App();
        app.setUserId(userId);
        app.setAppName(name);
        app.setAccessKey(accessKey);
        app.setSecretKey(secretKey);
        app.setStatus(1);
        appMapper.insert(app);

        // 明文 SK 的唯一返回时机之一：创建。之后所有查询接口都不再回显，
        // 前端必须把这次返回渲染成"只显示一次，请立即保存"。
        return Result.ok(app);
    }

    /**
     * 自助重置 secretKey —— 明文只在创建时给过一次，用户丢失后无法再查看，
     * 若没有轮换通道就只能删应用重建（已接入的调用方会一起失效），所以必须提供。
     *
     * 重置后旧 SK 立刻失效：网关验签每次都经 getByAccessKey 现查数据库，本服务无缓存。
     */
    public Result resetSecretKey(Long appId) {
        Long userId = currentUserId();
        if (userId == null) {
            return Result.error(401, "未登录");
        }
        if (appId == null) {
            return Result.error("缺少参数 appId");
        }
        App existing = appMapper.selectById(appId);
        // 应用不存在与无权操作返回同一种结果，避免用 id 探测他人应用是否存在
        if (existing == null || !userId.equals(existing.getUserId())) {
            return Result.error(403, "应用不存在或无权操作");
        }

        String newSecretKey = randomKey(32);
        // updateById 默认跳过 null 字段，只带 id + secretKey 不会误改其他列
        App update = new App();
        update.setId(existing.getId());
        update.setSecretKey(newSecretKey);
        appMapper.updateById(update);

        App result = new App();
        result.setId(existing.getId());
        result.setUserId(existing.getUserId());
        result.setAppName(existing.getAppName());
        result.setAccessKey(existing.getAccessKey());
        result.setSecretKey(newSecretKey);
        result.setStatus(existing.getStatus());
        result.setCreateTime(existing.getCreateTime());
        return Result.ok(result);
    }

    public SaResult getAppCount() {
        Long count = count(new LambdaQueryWrapper<App>()
                .eq(App::getStatus, 1));
        return SaResult.ok().setData(count);
    }

    private Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof Long
                ? (Long) authentication.getPrincipal() : null;
    }

    private static String randomKey(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(KEY_CHARS.charAt(SECURE_RANDOM.nextInt(KEY_CHARS.length())));
        }
        return sb.toString();
    }

}
