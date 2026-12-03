package com.api.apiadmin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 订单退款流水。
 *
 * <p>只增不改：退款结果一律新增一条流水（失败可以再发起一次，形成新记录），
 * 不提供编辑/删除入口，避免「退款记录被抹掉」。
 */
@Data
@TableName("order_refund")
public class OrderRefund {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private String orderNo;

    private Long userId;

    /** 商户退款单号，同时作为支付宝侧 out_request_no（幂等键） */
    private String refundNo;

    private BigDecimal refundAmount;

    private String reason;

    /** 0 处理中 1 成功 2 失败 */
    private Integer status;

    /** 实际回收的调用次数 */
    private Long reclaimedCount;

    /** 应回收的调用次数（该订单当初发放了多少次） */
    private Long expectedReclaim;

    private String alipayTradeNo;

    private String failReason;

    private Long operatorId;

    private Date createTime;

    private Date finishTime;

    /** 联表：下单用户昵称（非数据库列） */
    @TableField(exist = false)
    private String username;
}
