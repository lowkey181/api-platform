package com.api.apiadmin.mapper;

import com.api.apiadmin.entity.User;
import com.github.yulichang.base.MPJBaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserMapper extends MPJBaseMapper<User> {
    @Select("select * from user where username = #{username} LIMIT 1")
    User selectByUsername(String username);

    @Select("select * from user where phone = #{phone} LIMIT 1")
    User selectByPhone(String phone);

    @Select("select * from user where email = #{email} LIMIT 1")
    User selectByEmail(String email);
}
