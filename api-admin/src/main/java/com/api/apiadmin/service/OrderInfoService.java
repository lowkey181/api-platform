package com.api.apiadmin.service;

import cn.hutool.core.util.StrUtil;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.entity.ApiProduct;
import com.api.apiadmin.entity.OrderInfo;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.entity.UserInterfaceAuth;
import com.api.apiadmin.entity.UserRecharge;
import com.api.apiadmin.mapper.OrderInfoMapper;
import com.api.apiadmin.mapper.ApiInterfaceMapper;
import com.api.apiadmin.util.DateRangeUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Random;

@Service
public class OrderInfoService extends ServiceImpl<OrderInfoMapper, OrderInfo> {
    @Autowired
    private OrderInfoMapper orderInfoMapper;

    @Autowired
    private ApiInterfaceMapper apiInterfaceMapper;

    @Autowired
    private UserInterfaceAuthService userInterfaceAuthService;
    @Autowired
    private ApiProductService apiProductService;
    /*
    创建订单
     */
    public SaResult insert(OrderInfo orderInfo){
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        orderInfo.setUserId(currentUserId);
        if (orderInfo.getProductId() == null || orderInfo.getInterfaceId() == null) {
            return SaResult.error("商品和接口不能为空");
        }
        com.api.apiadmin.entity.ApiProduct product = apiProductService.getById(orderInfo.getProductId());
        if (product == null || !Integer.valueOf(1).equals(product.getStatus())
                || !orderInfo.getInterfaceId().equals(product.getInterfaceId())
                || product.getPrice() == null || product.getPrice().signum() < 0
                || product.getCallCount() == null || product.getCallCount() <= 0) {
            return SaResult.error("套餐不存在、已下架或接口不匹配");
        }
        ApiInterface apiInterface = apiInterfaceMapper.selectById(product.getInterfaceId());
        if (apiInterface == null || !Integer.valueOf(1).equals(apiInterface.getStatus())) {
            return SaResult.error("接口当前不可购买，请返回市场刷新状态");
        }
        orderInfo.setTotalAmount(product.getPrice());
        Long timestamp=System.currentTimeMillis()*1000000+new Random().nextInt(1000000);
        UserInterfaceAuth userInterfaceAuth =userInterfaceAuthService.getUserInterfaceAuth(currentUserId, orderInfo.getInterfaceId());
        if (userInterfaceAuth!=null){
            if (userInterfaceAuth.getStatus()==0){
                return SaResult.error("您被禁止使用此接口,不能购买相关产品");
            }
        }

        orderInfo.setPayStatus(0);//0未支付 1已支付 2已取消
        orderInfo.setOrderNo(String.valueOf(timestamp));
        orderInfoMapper.insert(orderInfo);
        return SaResult.ok().setData(orderInfo);
    }
    public SaResult update(OrderInfo orderInfo){
        return SaResult.error("订单不允许直接修改");
    }

    public OrderInfo getByOrderNo(String orderNo){
        MPJLambdaWrapper<OrderInfo> wrapper = new MPJLambdaWrapper<OrderInfo>()
                .select(OrderInfo::getId, OrderInfo::getOrderNo, OrderInfo::getUserId, OrderInfo::getInterfaceId, OrderInfo::getProductId)
                .select(OrderInfo::getTotalAmount, OrderInfo::getPayStatus, OrderInfo::getPayTime, OrderInfo::getPaymentMethod, OrderInfo::getCreateTime)
                .select(OrderInfo::getTradeNo)
                .eq(OrderInfo::getOrderNo, orderNo);
        return orderInfoMapper.selectOne(wrapper);
    }
    public SaResult delete(Integer id){
        orderInfoMapper.deleteById(id);
        return SaResult.ok();
    }
    public SaResult selectPage(Integer pageNum, Integer pageSize){
        Page<OrderInfo> page = new Page<>(pageNum, pageSize);
        Page<OrderInfo> orderInfo =orderInfoMapper.selectPage(page, null);
        return SaResult.ok().setData(orderInfo);
    }

    /**
     * 管理端订单分页查询。
     *
     * 联表补出用户名/接口名/套餐名，并带出 user_recharge 主键用于判断额度是否发放成功。
     *
     * @param quotaMissing true 时只筛「已支付但额度未发放」的订单：
     *                     payNotify 遇到套餐缺失、额度发放异常时会 return success 停止重试并转人工，
     *                     这批订单在页面上毫无线索，历史上只能去翻日志，这里让它们能被筛出来。
     */
    public SaResult adminSelectPage(Integer pageNum, Integer pageSize, String orderNo, Long userId,
                                    Integer payStatus, String startDate, String endDate,
                                    Boolean quotaMissing) {
        LocalDateTime start = DateRangeUtil.dayStart(startDate);
        LocalDateTime end = DateRangeUtil.dayEnd(endDate);
        boolean onlyMissing = Boolean.TRUE.equals(quotaMissing);

        MPJLambdaWrapper<OrderInfo> wrapper = com.github.yulichang.toolkit.JoinWrappers.lambda(OrderInfo.class)
                .selectAll(OrderInfo.class)
                .selectAs(User::getUsername, OrderInfo::getUsername)
                .selectAs(ApiInterface::getName, OrderInfo::getInterfaceName)
                .selectAs(ApiProduct::getProductName, OrderInfo::getProductName)
                .selectAs(UserRecharge::getId, OrderInfo::getQuotaRecordId)
                .leftJoin(User.class, User::getId, OrderInfo::getUserId)
                .leftJoin(ApiInterface.class, ApiInterface::getId, OrderInfo::getInterfaceId)
                .leftJoin(ApiProduct.class, ApiProduct::getId, OrderInfo::getProductId)
                // 左连接而非子查询：payNotify 用条件更新保证同一订单只写一条 user_recharge，
                // 不存在一对多放大分页行数的问题。
                .leftJoin(UserRecharge.class, UserRecharge::getOrderId, OrderInfo::getId)
                .eq(StrUtil.isNotBlank(orderNo), OrderInfo::getOrderNo, orderNo)
                .eq(userId != null, OrderInfo::getUserId, userId)
                .eq(payStatus != null, OrderInfo::getPayStatus, payStatus)
                .ge(start != null, OrderInfo::getCreateTime, start)
                .le(end != null, OrderInfo::getCreateTime, end)
                .eq(onlyMissing, OrderInfo::getPayStatus, 1)
                .isNull(onlyMissing, UserRecharge::getId)
                .orderByDesc(OrderInfo::getCreateTime);

        Page<OrderInfo> page = new Page<>(pageNum, pageSize);
        Page<OrderInfo> result = orderInfoMapper.selectJoinPage(page, OrderInfo.class, wrapper);
        return SaResult.ok().setData(result);
    }

    /**
     * 查询当前用户的订单；用户 ID 从登录态获取。
     */
    public SaResult mySelectPage(Integer pageNum, Integer pageSize, Integer payStatus,
                                 String startDate, String endDate) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return adminSelectPage(pageNum, pageSize, null, userId, payStatus, startDate, endDate, false);
    }

    /**
     * 用户取消自己的未支付订单。
     *
     * <p>只做条件更新（pay_status 0 → 2），影响行数为 0 一律拒绝：
     * 要么是订单不存在/不属于自己，要么是支付宝回调刚把订单置为已支付 ——
     * 后者如果强行改成"已取消"，用户钱付了、额度也发了，界面却显示取消，是最难排查的那类脏数据。
     */
    public SaResult cancelMyOrder(Long orderId) {
        if (orderId == null) {
            return SaResult.error("订单ID不能为空");
        }
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        int rows = orderInfoMapper.cancelUnpaid(orderId, userId);
        if (rows == 0) {
            return SaResult.error("订单不存在、已完成支付或已取消，无法取消");
        }
        return SaResult.ok("订单已取消");
    }

    /** "2026-10-10" → 当天 00:00:00；空或非法格式返回 null（不参与筛选） */
    private LocalDateTime parseDayStart(String date) {
        return DateRangeUtil.dayStart(date);
    }

    /** "2026-10-10" → 当天 23:59:59，保证按天筛选时能包含当天全部数据 */
    private LocalDateTime parseDayEnd(String date) {
        return DateRangeUtil.dayEnd(date);
    }

}
