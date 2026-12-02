package com.api.apiadmin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("user_interface_auth")
public class UserInterfaceAuth {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long interfaceId;
    private Long maxCallCount;
    private Long usedCallCount;
    private LocalDateTime expireTime;
    private Integer status;
    private LocalDateTime createTime;

    @TableField(exist = false)
    private String name;

    @TableField(exist = false)
    private String description;

    @TableField(exist = false)
    private String url;

    @TableField(exist = false)
    private String method;

    @TableField(exist = false)
    private String requestParams;

    @TableField(exist = false)
    private String responseResult;

    /** 关联接口 api_interface.status（0下架 1上架 2待审核）。
     * 与授权记录自身的 status 语义不同：授权 status 表示"该用户是否被允许调用"，
     * interfaceStatus 表示"接口本身是否可用"。为本表 status 起别名以避免列名冲突。
     * null 表示接口已被删除（左连接未命中）。
     */
    @TableField(exist = false)
    private Integer interfaceStatus;

    /** 联表：授权所属用户的昵称（管理端列表展示用） */
    @TableField(exist = false)
    private String username;

    /**
     * 管理端「设为永久有效」开关。
     * MyBatis-Plus 默认 NOT_NULL 策略会跳过 null 字段，光把 expireTime 传 null 是清不掉的，
     * 需要一个显式信号让服务端 set(col, null)。
     */
    @TableField(exist = false)
    private Boolean clearExpireTime;
}
