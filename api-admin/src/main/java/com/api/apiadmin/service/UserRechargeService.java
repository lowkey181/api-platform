package com.api.apiadmin.service;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.entity.OrderInfo;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.entity.UserRecharge;
import com.api.apiadmin.mapper.UserRechargeMapper;
import com.api.apiadmin.util.DateRangeUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.toolkit.JoinWrappers;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class UserRechargeService extends ServiceImpl<UserRechargeMapper, UserRecharge> {

    @Autowired
    private UserRechargeMapper userRechargeMapper;

    /**
     * 管理端额度发放流水分页查询。
     *
     * <p>这张表是「钱有没有真正转成调用次数」的唯一凭据，
     * 订单页用它判断是否需要人工介入，所以必须有独立查询入口。
     */
    public SaResult adminSelectPage(Integer pageNum, Integer pageSize, Long userId,
                                    Long orderId, String startDate, String endDate) {
        LocalDateTime start = DateRangeUtil.dayStart(startDate);
        LocalDateTime end = DateRangeUtil.dayEnd(endDate);

        MPJLambdaWrapper<UserRecharge> wrapper = JoinWrappers.lambda(UserRecharge.class)
                .selectAll(UserRecharge.class)
                .selectAs(User::getUsername, UserRecharge::getUsername)
                .selectAs(ApiInterface::getName, UserRecharge::getInterfaceName)
                .selectAs(OrderInfo::getOrderNo, UserRecharge::getOrderNo)
                .leftJoin(User.class, User::getId, UserRecharge::getUserId)
                .leftJoin(ApiInterface.class, ApiInterface::getId, UserRecharge::getInterfaceId)
                .leftJoin(OrderInfo.class, OrderInfo::getId, UserRecharge::getOrderId)
                .eq(userId != null, UserRecharge::getUserId, userId)
                .eq(orderId != null, UserRecharge::getOrderId, orderId)
                .ge(start != null, UserRecharge::getCreateTime, start)
                .le(end != null, UserRecharge::getCreateTime, end)
                .orderByDesc(UserRecharge::getCreateTime);

        Page<UserRecharge> page = new Page<>(pageNum, pageSize);
        Page<UserRecharge> result = userRechargeMapper.selectJoinPage(page, UserRecharge.class, wrapper);
        return SaResult.ok().setData(result);
    }

    /**
     * 用户端「我的额度流水」：复用管理端查询，但 userId 强制取自登录态。
     *
     * <p>绝不接受前端传 userId —— 那就是一个越权读他人流水的口子。
     */
    public SaResult mySelectPage(Integer pageNum, Integer pageSize, String startDate, String endDate) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return adminSelectPage(pageNum, pageSize, userId, null, startDate, endDate);
    }

    /**
     * 该订单是否已经有过额度发放流水。
     *
     * <p>订单状态改成"已支付"之后，发放这一步仍可能失败（写库报错、套餐被删等）。
     * 判断履约是否真正完成，只能看这张流水表，不能看订单状态。
     */
    public boolean existsByOrderId(Long orderId) {
        if (orderId == null) {
            return false;
        }
        return count(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<UserRecharge>()
                .eq(UserRecharge::getOrderId, orderId)) > 0;
    }
}
