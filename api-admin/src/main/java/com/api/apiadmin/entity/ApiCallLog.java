package com.api.apiadmin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@TableName("api_call_log")
public class ApiCallLog implements Serializable {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String accessKey;
    private Long interfaceId;
    private String requestIp;
    private String requestParams;
    private String responseResult;
    private Long useTime;
    private Integer status;
    private String errorMsg;
    /**
     * 对应数据库中的 HTTP 状态码字段，由网关写入并用于调用记录展示。
     */
    private Integer httpStatusCode;
    private LocalDateTime createTime;

    // 联表查询字段（非数据库字段）
    @TableField(exist = false)
    private String interfaceName;

    @TableField(exist = false)
    private String requestPath;

    @TableField(exist = false)
    private String method;

}
