package com.api.apiadmin.service;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.entity.OrderInfo;
import com.api.apiadmin.entity.UserInterfaceAuth;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.mapper.ApiCallLogMapper;
import com.api.apiadmin.mapper.ApiInterfaceMapper;
import com.api.apiadmin.mapper.UserInterfaceAuthMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.query.MPJLambdaQueryWrapper;
import com.github.yulichang.toolkit.JoinWrappers;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.Objects;

@Service
@Slf4j
public class UserInterfaceAuthService extends ServiceImpl<UserInterfaceAuthMapper, UserInterfaceAuth> {
    @Autowired
    private UserInterfaceAuthMapper userInterfaceAuthMapper;
    @Autowired
    private ApiInterfaceMapper apiInterfaceMapper;
    @Autowired
    private ApiCallLogMapper apiCallLogMapper;
    @Autowired
    private ApiProductService apiProductService;

    public Result insert(UserInterfaceAuth userInterfaceAuth){
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        Long targetUserId = userInterfaceAuth.getUserId();
        // 仅管理员可指定授权用户；普通用户始终使用当前登录用户。
        if (targetUserId == null || !isAdmin()) {
            userInterfaceAuth.setUserId(currentUserId);
        }
        // 每个用户与接口只保留一条授权记录。
        Long exists = userInterfaceAuthMapper.selectCount(new LambdaQueryWrapper<UserInterfaceAuth>()
                .eq(UserInterfaceAuth::getUserId, userInterfaceAuth.getUserId())
                .eq(UserInterfaceAuth::getInterfaceId, userInterfaceAuth.getInterfaceId()));
        if (exists != null && exists > 0) {
            return Result.error("该用户已拥有此接口的授权，请直接修改额度");
        }
        userInterfaceAuthMapper.insert(userInterfaceAuth);
        return Result.ok("新增成功");
    }

    public Result update(UserInterfaceAuth userInterfaceAuth){
        UserInterfaceAuth existing = userInterfaceAuthMapper.selectById(userInterfaceAuth.getId());
        if (existing == null || !canManage(existing.getUserId())) {
            return Result.error("unauthorized");
        }
        // 禁止把授权挪到别的用户名下 —— 少了这步就能把额度转给自己
        if (userInterfaceAuth.getUserId() != null
                && !Objects.equals(userInterfaceAuth.getUserId(), existing.getUserId())) {
            return Result.error("不允许变更授权归属用户");
        }

        boolean clearExpire = Boolean.TRUE.equals(userInterfaceAuth.getClearExpireTime());
        if (clearExpire) {
            userInterfaceAuth.setExpireTime(null);
        }
        LambdaUpdateWrapper<UserInterfaceAuth> wrapper = new LambdaUpdateWrapper<UserInterfaceAuth>()
                .eq(UserInterfaceAuth::getId, existing.getId())
                .set(userInterfaceAuth.getMaxCallCount() != null,
                        UserInterfaceAuth::getMaxCallCount, userInterfaceAuth.getMaxCallCount())
                .set(userInterfaceAuth.getUsedCallCount() != null,
                        UserInterfaceAuth::getUsedCallCount, userInterfaceAuth.getUsedCallCount())
                .set(userInterfaceAuth.getStatus() != null,
                        UserInterfaceAuth::getStatus, userInterfaceAuth.getStatus())
                .set(userInterfaceAuth.getExpireTime() != null,
                        UserInterfaceAuth::getExpireTime, userInterfaceAuth.getExpireTime())
                // NOT_NULL 策略会跳过 null；清空过期时间时需显式更新。
                .set(clearExpire, UserInterfaceAuth::getExpireTime, null);

        boolean hasUpdate = userInterfaceAuth.getMaxCallCount() != null
                || userInterfaceAuth.getUsedCallCount() != null
                || userInterfaceAuth.getStatus() != null
                || userInterfaceAuth.getExpireTime() != null
                || clearExpire;
        if (!hasUpdate) {
            return Result.error("没有需要更新的字段");
        }
        userInterfaceAuthMapper.update(null, wrapper);
        return Result.ok("更新成功");
    }
    
    public Result delete(Integer id){
        UserInterfaceAuth existing = userInterfaceAuthMapper.selectById(id);
        if (existing == null || !canManage(existing.getUserId())) {
            return Result.error("unauthorized");
        }
        userInterfaceAuthMapper.deleteById(id);
        return Result.ok("删除成功");
    }
    private boolean isAdmin() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }

    private boolean canManage(Long ownerId) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        return admin || (ownerId != null && ownerId.equals(authentication.getPrincipal()));
    }

    /**
     * 查询授权列表，支持按用户、接口和状态筛选。
     * 管理员可跨用户查询；普通用户只能查询自己的授权。
     */
    public Result adminSelectPage(Integer pageNum, Integer pageSize, Long userId,
                                  Long interfaceId, Integer status) {
        MPJLambdaWrapper<UserInterfaceAuth> wrapper = JoinWrappers.lambda(UserInterfaceAuth.class)
                .selectAll(UserInterfaceAuth.class)
                .selectAs(User::getUsername, UserInterfaceAuth::getUsername)
                .select(ApiInterface::getName, ApiInterface::getUrl, ApiInterface::getMethod)
                .selectAs(ApiInterface::getStatus, UserInterfaceAuth::getInterfaceStatus)
                .leftJoin(User.class, User::getId, UserInterfaceAuth::getUserId)
                .leftJoin(ApiInterface.class, ApiInterface::getId, UserInterfaceAuth::getInterfaceId)
                .eq(userId != null, UserInterfaceAuth::getUserId, userId)
                .eq(interfaceId != null, UserInterfaceAuth::getInterfaceId, interfaceId)
                .eq(status != null, UserInterfaceAuth::getStatus, status)
                .orderByDesc(UserInterfaceAuth::getCreateTime);

        Page<UserInterfaceAuth> page = new Page<>(pageNum, pageSize);
        Page<UserInterfaceAuth> result = userInterfaceAuthMapper.selectJoinPage(page, UserInterfaceAuth.class, wrapper);
        return Result.ok(result);
    }

    public Result selectPage(Integer pageNum, Integer pageSize){
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        MPJLambdaWrapper<UserInterfaceAuth> wrapper1 = JoinWrappers.lambda(UserInterfaceAuth.class);
        wrapper1.selectAll(UserInterfaceAuth.class)
                .select(ApiInterface::getName, ApiInterface::getDescription,ApiInterface::getUrl,ApiInterface::getMethod,ApiInterface::getRequestParams,ApiInterface::getResponseResult)
                // 接口自身的上下架/审核状态，别名到 interfaceStatus（两表都有 status 列，必须起别名）
                .selectAs(ApiInterface::getStatus, UserInterfaceAuth::getInterfaceStatus)
                .leftJoin(ApiInterface.class,ApiInterface::getId,UserInterfaceAuth::getInterfaceId)
                .eq(UserInterfaceAuth::getUserId, userId)
                .orderByDesc(UserInterfaceAuth::getCreateTime);
        Page<UserInterfaceAuth> page = new Page<>(pageNum, pageSize);
        Page<UserInterfaceAuth> result1 = userInterfaceAuthMapper.selectJoinPage(page, UserInterfaceAuth.class,wrapper1);
        return Result.ok(result1);
    }

    // 调用接口
    @Transactional(rollbackFor = Exception.class)
    public Result callApi(Long userId, Long interfaceId){
        LambdaQueryWrapper<UserInterfaceAuth> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserInterfaceAuth::getUserId, userId)
               .eq(UserInterfaceAuth::getInterfaceId, interfaceId)
               // 脏数据出现重复行时取第一条而非抛异常变 500（user_id+interface_id 应有唯一约束兜底）
               .last("LIMIT 1");
        UserInterfaceAuth userInterfaceAuth = userInterfaceAuthMapper.selectOne(wrapper);
        
        ApiInterface apiInterface = apiInterfaceMapper.selectById(interfaceId);
        if (apiInterface == null){
            return Result.error("接口不存在");
        }
        // 只有已上架(1)的接口可调用：待审核(2)/已下架(0)/状态为空一律拒绝
        // （网关按 status=1 路由，这里再挡一次，防止绕过网关直连内部接口）
        Integer apiStatus = apiInterface.getStatus();
        if (apiStatus == null || apiStatus != 1){
            return Result.error(apiStatus != null && apiStatus == 2
                    ? "此接口正在审核中，暂不可用"
                    : "此接口暂时不能使用");
        }
        if (userInterfaceAuth == null){
            return Result.error("未授权");
        }
        // 空值安全：以下字段为 null 时按"最严格"处理，避免 Integer/Long 拆箱 NPE 变成 500
        if (!Integer.valueOf(1).equals(userInterfaceAuth.getStatus())){
            return Result.error("您被禁止使用此接口");
        }
        if (userInterfaceAuth.getExpireTime() != null && userInterfaceAuth.getExpireTime().isBefore(LocalDateTime.now())){
            return Result.error("接口权限已过期");
        }
        Long maxCallCount = userInterfaceAuth.getMaxCallCount();
        Long usedCallCount = userInterfaceAuth.getUsedCallCount();
        if (maxCallCount == null || usedCallCount == null){
            return Result.error("接口配额异常，请联系管理员");
        }
        if (maxCallCount != -1L && usedCallCount >= maxCallCount){
            return Result.error("接口调用次数已用完");
        }
        int updated = userInterfaceAuthMapper.increaseUsedCallCountIfAllowed(userInterfaceAuth.getId());
        if (updated == 0) {
            return Result.error("接口调用次数已用完或权限状态已变化");
        }
        return Result.ok("调用接口成功");
    }

    /**
     * 上游失败返还一次配额（后端 5xx/超时才调；4xx 属于调用方问题不返还）。
     * 自身异常只记日志，绝不影响主流程。
     */
    public void refundCall(Long userId, Long interfaceId) {
        if (userId == null || interfaceId == null) {
            return;
        }
        try {
            userInterfaceAuthMapper.decreaseUsedCallCount(userId, interfaceId);
        } catch (Exception e) {
            log.warn("配额返还失败: userId={}, interfaceId={}, 原因={}", userId, interfaceId, e.getMessage());
        }
    }

    /**
     * 发放额度前后的「剩余可用次数」快照，用于写进 user_recharge 供用户对账。
     *
     * @param balanceBefore 发放前剩余次数；-1 表示无限额度
     * @param balanceAfter  发放后剩余次数；-1 表示无限额度
     */
    public record QuotaDelta(long balanceBefore, long balanceAfter) {}

    /**
     * 给用户发放套餐次数（已购 / 续购两种情况都走这里）。
     *
     * <p>返回发放前后的剩余次数，供充值流水展示。
     */
    public QuotaDelta addUserInterfaceCount(OrderInfo orderInfo){
        if (orderInfo == null){
            return new QuotaDelta(0, 0);
        }
        Long callCount = apiProductService.getCallCountById(orderInfo.getProductId());
        var product = apiProductService.getById(orderInfo.getProductId());
        if (callCount == null || product == null) {
            throw new IllegalArgumentException("套餐不存在");
        }
        UserInterfaceAuth userInterfaceAuth = getUserInterfaceAuth(orderInfo.getUserId(), orderInfo.getInterfaceId());
        if (userInterfaceAuth != null){
            long used = userInterfaceAuth.getUsedCallCount() == null ? 0L : userInterfaceAuth.getUsedCallCount();
            Long max = userInterfaceAuth.getMaxCallCount();
            // -1 是「无限额度」的老约定：次数和有效期都不动
            if (Long.valueOf(-1L).equals(max)) {
                userInterfaceAuthMapper.updateById(userInterfaceAuth);
                return new QuotaDelta(-1, -1);
            }
            long before = max == null ? 0L : max - used;
            long newMax = callCount + (max == null ? 0L : max);
            userInterfaceAuth.setMaxCallCount(newMax);
            if (product.getDays() != null && product.getDays() > 0) {
                LocalDateTime base = userInterfaceAuth.getExpireTime() != null && userInterfaceAuth.getExpireTime().isAfter(LocalDateTime.now())
                        ? userInterfaceAuth.getExpireTime() : LocalDateTime.now();
                userInterfaceAuth.setExpireTime(base.plusDays(product.getDays()));
            } else {
                userInterfaceAuth.setExpireTime(null);
            }
            userInterfaceAuthMapper.updateById(userInterfaceAuth);
            return new QuotaDelta(before, newMax - used);
        }else {
            UserInterfaceAuth dbuserInterfaceAuth = new UserInterfaceAuth();
            dbuserInterfaceAuth.setUserId(orderInfo.getUserId());
            dbuserInterfaceAuth.setInterfaceId(orderInfo.getInterfaceId());
            dbuserInterfaceAuth.setMaxCallCount(callCount);
            dbuserInterfaceAuth.setUsedCallCount(0L);
            dbuserInterfaceAuth.setExpireTime(product.getDays() != null && product.getDays() > 0
                    ? LocalDateTime.now().plusDays(product.getDays()) : null);
            dbuserInterfaceAuth.setStatus(1);
            userInterfaceAuthMapper.insert(dbuserInterfaceAuth);
            return new QuotaDelta(0, callCount);
        }
    }

    public UserInterfaceAuth getUserInterfaceAuth(Long userId, Long interfaceId) {
        LambdaQueryWrapper<UserInterfaceAuth> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserInterfaceAuth::getUserId, userId)
               .eq(UserInterfaceAuth::getInterfaceId, interfaceId)
               .last("LIMIT 1");
        return userInterfaceAuthMapper.selectOne(wrapper);
    }
}
