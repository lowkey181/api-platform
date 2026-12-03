package com.api.apiadmin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 管理端操作审计日志。
 *
 * <p>只增不改：不提供任何更新/删除入口，落库由 {@code AuditLogFilter} 在请求结束后写入。
 * 所有持久化字段均对应数据库列；非持久化字段不应加入此实体。
 */
@Data
@TableName("admin_audit_log")
public class AdminAuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 操作人用户 ID；匿名请求为 NULL */
    private Long operatorId;

    /** 操作人角色：ADMIN / USER / ANON */
    private String role;

    /** 业务模块，由请求路径推导（gateway / interface / user / app / order ...） */
    private String module;

    /** 动作：CREATE / UPDATE / DELETE / EXECUTE */
    private String action;

    /** 请求路径（不含 query） */
    private String uri;

    private String httpMethod;

    /** 请求参数快照，已脱敏并截断到 2000 字符 */
    private String requestParams;

    private Integer responseStatus;

    /** 1 成功 0 失败（判定依据：HTTP 2xx 且过滤器链未抛异常） */
    private Integer result;

    private String errorMsg;

    private String clientIp;

    private String userAgent;

    private Integer durationMs;

    private Date createTime;

    /** 联表：操作人昵称（非数据库列） */
    @TableField(exist = false)
    private String username;
}
