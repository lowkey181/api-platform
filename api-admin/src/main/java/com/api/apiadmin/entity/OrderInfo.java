package com.api.apiadmin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Date;

@Data
@TableName("order_info")
public class OrderInfo {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String orderNo;
    private Long userId;
    private Long interfaceId;
    private Long productId;
    private BigDecimal totalAmount;
    private Integer payStatus;
    /** 退款状态：0 未退款 1 已退款（由 V20261013 迁移补列） */
    private Integer refundStatus;
    private Date refundTime;
    private Date payTime;
    private String paymentMethod;
    private Date createTime;
    private String tradeNo;

    // 管理端联表查询字段（非数据库列，由 selectAs 填充）
    /** 下单用户昵称 */
    @TableField(exist = false)
    private String username;
    /** 购买的接口名 */
    @TableField(exist = false)
    private String interfaceName;
    /** 购买的套餐名 */
    @TableField(exist = false)
    private String productName;
    /**
     * 额度发放记录主键（user_recharge.id）。
     * 支付成功但该值为 null = 钱收到了、额度没发出去，正是 payNotify 里「转人工处理」的那批单。
     */
    @TableField(exist = false)
    private Long quotaRecordId;

    @TableField(exist = false)
    private static final long serialVersionUID = 1L;
}
