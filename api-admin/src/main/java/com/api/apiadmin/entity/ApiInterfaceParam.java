package com.api.apiadmin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("api_interface_param")
public class ApiInterfaceParam {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long interfaceId;

    private String paramType;      // request / response

    private String paramName;

    private String dataType;       // string / integer / number / boolean / object / array

    private String description;

    private Integer required;      // 1=必填

    private String example;

    private String defaultVal;

    private Integer sortOrder;

    private Long parentId;         // 0=顶层，>0=嵌套子参数

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    /** 联表：所属接口名称（非数据库列，由 selectAs 填充，管理端列表用） */
    @TableField(exist = false)
    private String interfaceName;
}
