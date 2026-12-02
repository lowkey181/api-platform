package com.api.apiadmin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Date;

@Data
@TableName("user_recharge")
public class UserRecharge {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    @TableField("order_id")
    private Long orderId;

    @TableField("interface_id")
    private Long interfaceId;

    @TableField("recharge_amount")
    private BigDecimal rechargeAmount;

    @TableField("balance_before")
    private BigDecimal balanceBefore;

    @TableField("balance_after")
    private BigDecimal balanceAfter;

    /**
     * 支付方式编码。
     *
     * <p>⚠️ 这列在库里是 <b>tinyint</b>（历史数据都是 1），而 pay_record.pay_type 是 varchar。
     * 两张表的同名列类型并不一样，别照抄另一边的写法。
     * 1=支付宝（项目目前只有这一个支付渠道）。
     */
    @TableField("pay_type")
    private Integer payType;

    @TableField("create_time")
    private Date createTime;

    /** 联表：充值的用户昵称（非数据库列） */
    @TableField(exist = false)
    private String username;

    /** 联表：充值对应的接口名（非数据库列） */
    @TableField(exist = false)
    private String interfaceName;

    /** 联表：对应订单号（order_info.order_no，非数据库列） */
    @TableField(exist = false)
    private String orderNo;
}
