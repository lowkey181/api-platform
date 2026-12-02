package com.api.apiadmin.mapper;

import com.api.apiadmin.entity.UserInterfaceAuth;
import com.github.yulichang.base.MPJBaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserInterfaceAuthMapper extends MPJBaseMapper<UserInterfaceAuth> {

    @Update("""
            UPDATE user_interface_auth
            SET used_call_count = used_call_count + 1
            WHERE id = #{id}
              AND status = 1
              AND (max_call_count = -1 OR used_call_count < max_call_count)
              AND (expire_time IS NULL OR expire_time >= NOW())
            """)
    int increaseUsedCallCountIfAllowed(@Param("id") Long id);

    @Update("""
            UPDATE user_interface_auth
            SET used_call_count = used_call_count - 1
            WHERE user_id = #{userId}
              AND interface_id = #{interfaceId}
              AND used_call_count > 0
            """)
    int decreaseUsedCallCount(@Param("userId") Long userId, @Param("interfaceId") Long interfaceId);

    /**
     * 退款时回收已发放的额度（减 max_call_count）。
     *
     * <p>三条约束缺一不可：
     * <ul>
     *   <li>{@code max_call_count <> -1}：无限额度（-1）不参与回收，减了就变成有限额度；</li>
     *   <li>{@code max_call_count >= count}：余额不足时整条更新不生效，绝不会把额度减成负数；</li>
     *   <li>返回值为影响行数：调用方据此判断到底有没有收回来，收不回也要照常退款，
     *       只是把 reclaimed_count 记为实际值，由人工跟进。</li>
     * </ul>
     */
    @Update("""
            UPDATE user_interface_auth
            SET max_call_count = max_call_count - #{count}
            WHERE user_id = #{userId}
              AND interface_id = #{interfaceId}
              AND max_call_count <> -1
              AND max_call_count >= #{count}
            """)
    int reclaimCallCount(@Param("userId") Long userId,
                         @Param("interfaceId") Long interfaceId,
                         @Param("count") Long count);
}
