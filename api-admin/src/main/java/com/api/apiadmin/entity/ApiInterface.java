package com.api.apiadmin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("api_interface")
public class ApiInterface {

    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;

    private String name;            // 接口名称
    private String url;             // 接口路径
    private String method;          // HTTP 方法 GET/POST
    private String description;     // 接口描述

    private String category;        // 分类：天气/翻译/AI/工具/金融
    private String tags;            // 标签：json,免费,高可用
    private String version;         // 版本
    private Long authorId;          // 发布者用户ID（0=平台官方）
    private String authorName;      // 发布者名称
    private String webhookUrl;      // 调用后回调地址
    private Integer timeoutMs;      // 超时时间(ms)
    private Integer retryCount;     // 失败重试次数
    private Integer pricingType;    // 计费类型 1=按次 2=包月
    private Integer urlType;        // 1=内部路径(/api/xxx) 2=外部全URL(http://...)
    private String externalUrl;     // 外部接口真实地址(url_type=2 时由网关代理转发到这里)，url_type=1 时为 null
    private Integer dailyLimit;     // 每日调用上限，null=不限
    private String responseType;    // 返回类型
    private Integer isOfficial;     // 1=官方 0=用户发布

    private Integer agentEnabled;   // 是否允许 Agent 发现并调用
    private String toolName;        // Agent Tool 名称
    private String toolDescription; // Agent Tool 描述
    private String inputSchema;     // JSON Schema
    private Integer riskLevel;      // 0=只读 1=低风险 2=高风险
    private Integer needApproval;   // 高风险操作是否需要人工审批

    private Integer status;         // 0下架/已拒绝 1上架 2待审核（urlType=2 上架前必经） 3草稿
    private String reviewComment;   // 审核意见（驳回原因；通过/重新提交时清空）
    private LocalDateTime createTime;

    @TableField(exist = false)
    private BigDecimal minPrice;    // 最低套餐价格（查询时联表计算）

//    @TableField(exist = false)
    private String requestParams;   // 兼容旧字段

//    @TableField(exist = false)
    private String responseResult;  // 兼容旧字段
}
