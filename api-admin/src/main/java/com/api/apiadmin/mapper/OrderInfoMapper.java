package com.api.apiadmin.mapper;

import com.api.apiadmin.entity.OrderInfo;
import com.github.yulichang.base.MPJBaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderInfoMapper extends MPJBaseMapper<OrderInfo> {

    /**
     * 取消未支付订单：条件更新，与 payNotify 的「pay_status 0→1」抢占同一行。
     *
     * <p>带上 pay_status = 0 与 user_id 两个条件是关键：
     * 用户在扫码页犹豫时支付宝回调可能同时到达，谁抢到行谁生效，
     * 影响行数为 0 就说明订单已经支付（或不存在），此时必须拒绝取消而不是硬改状态。
     */
    @Update("""
            UPDATE order_info
            SET pay_status = 2
            WHERE id = #{orderId}
              AND user_id = #{userId}
              AND pay_status = 0
            """)
    int cancelUnpaid(@Param("orderId") Long orderId, @Param("userId") Long userId);
}
