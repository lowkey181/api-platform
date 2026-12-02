package com.api.apiadmin.mapper;

import com.api.apiadmin.entity.ApiCallLog;
import com.github.yulichang.base.MPJBaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface ApiCallLogMapper extends MPJBaseMapper<ApiCallLog> {

    @Select("""
            SELECT i.id AS interfaceId,
                   i.name AS interfaceName,
                   i.url AS requestPath,
                   i.method AS method,
                   COUNT(l.id) AS totalCalls,
                   COALESCE(SUM(CASE WHEN l.status = 1 THEN 1 ELSE 0 END), 0) AS successfulCalls,
                   COALESCE(SUM(CASE WHEN l.http_status_code >= 500 THEN 1 ELSE 0 END), 0) AS serverErrorCalls,
                   ROUND(AVG(l.use_time), 0) AS averageLatencyMs,
                   MAX(l.create_time) AS lastCallTime
            FROM api_interface i
            LEFT JOIN api_call_log l
              ON l.interface_id = i.id
             AND l.create_time >= #{since}
            WHERE i.status = 1
            GROUP BY i.id, i.name, i.url, i.method
            ORDER BY serverErrorCalls DESC, totalCalls DESC, i.id ASC
            """)
    List<Map<String, Object>> selectAvailabilitySince(@Param("since") LocalDateTime since);
}
