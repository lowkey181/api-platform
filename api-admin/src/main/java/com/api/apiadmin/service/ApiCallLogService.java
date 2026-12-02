package com.api.apiadmin.service;

import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.ApiCallLog;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.mapper.ApiCallLogMapper;
import com.api.apiadmin.mapper.ApiInterfaceMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.stream.Collectors;
import java.time.LocalDateTime;

@Service
public class ApiCallLogService extends ServiceImpl<ApiCallLogMapper, ApiCallLog> {
    @Autowired
    private ApiCallLogMapper apiCallLogMapper;

    @Autowired
    private ApiInterfaceMapper apiInterfaceMapper;

    /** 最近 24 小时真实调用表现；无调用记录时返回 0 次，由前端显示为“暂无数据”。 */
    public SaResult getAvailability() {
        return SaResult.ok().setData(apiCallLogMapper.selectAvailabilitySince(LocalDateTime.now().minusHours(24)));
    }

    public SaResult getApiCallLogs(Integer pageNum, Integer pageSize, Long interfaceId, Integer  status,String startDate,
                                   String endDate) {
        LambdaQueryWrapper<ApiCallLog> wrapper = new LambdaQueryWrapper<ApiCallLog>()
                .eq(ObjectUtil.isNotNull(interfaceId), ApiCallLog::getInterfaceId, interfaceId)
                .eq(ObjectUtil.isNotNull(status), ApiCallLog::getStatus, status)
                .ge(StrUtil.isNotBlank(startDate), ApiCallLog::getCreateTime, startDate)
                .le(StrUtil.isNotBlank(endDate), ApiCallLog::getCreateTime, endDate)
                .orderByDesc(ApiCallLog::getCreateTime);
        Page<ApiCallLog> page = new Page<>(pageNum, pageSize);
        Page<ApiCallLog> result = apiCallLogMapper.selectPage(page, wrapper);

        // 联表查询接口信息并合并
        List<ApiCallLog> records = result.getRecords();
        if (records != null && !records.isEmpty()) {
            // 收集所有涉及的 interfaceId
            List<Long> interfaceIds = records.stream()
                    .map(ApiCallLog::getInterfaceId)
                    .filter(id -> id != null)
                    .distinct()
                    .collect(Collectors.toList());

            if (!interfaceIds.isEmpty()) {
                // 批量查询接口信息（ApiInterface.id 是 Integer，需转换）
                List<Integer> interfaceIdsInt = interfaceIds.stream()
                        .map(Long::intValue)
                        .collect(Collectors.toList());
                LambdaQueryWrapper<ApiInterface> interfaceWrapper = new LambdaQueryWrapper<ApiInterface>()
                        .in(ApiInterface::getId, interfaceIdsInt)
                        .select(ApiInterface::getId, ApiInterface::getName, ApiInterface::getUrl, ApiInterface::getMethod);
                List<ApiInterface> interfaces = apiInterfaceMapper.selectList(interfaceWrapper);

                // 构建映射
                Map<Integer, ApiInterface> interfaceMap = interfaces.stream()
                        .collect(Collectors.toMap(ApiInterface::getId, i -> i));

                // 合并数据
                for (ApiCallLog log : records) {
                    Long iid = log.getInterfaceId();
                    if (iid != null) {
                        ApiInterface apiInterface = interfaceMap.get(iid.intValue());
                        if (apiInterface != null) {
                            log.setInterfaceName(apiInterface.getName());
                            log.setRequestPath(apiInterface.getUrl());
                            log.setMethod(apiInterface.getMethod());
                        }
                    }
                    parseResponseCode(log);
                }
            } else {
                for (ApiCallLog log : records) {
                    parseResponseCode(log);
                }
            }
        }

        return SaResult.ok().setData(result);
    }

    public SaResult getUserApiCallLogs(Long userId, Integer pageNum, Integer pageSize, Long interfaceId,
                                       Integer status, String startDate, String endDate) {
        LambdaQueryWrapper<ApiCallLog> wrapper = new LambdaQueryWrapper<ApiCallLog>()
                .eq(ApiCallLog::getUserId, userId)
                .eq(ObjectUtil.isNotNull(interfaceId), ApiCallLog::getInterfaceId, interfaceId)
                .eq(ObjectUtil.isNotNull(status), ApiCallLog::getStatus, status)
                .ge(StrUtil.isNotBlank(startDate), ApiCallLog::getCreateTime, startDate)
                .le(StrUtil.isNotBlank(endDate), ApiCallLog::getCreateTime, endDate)
                .orderByDesc(ApiCallLog::getCreateTime);
        Page<ApiCallLog> result = apiCallLogMapper.selectPage(new Page<>(pageNum, Math.min(Math.max(pageSize, 1), 100)), wrapper);
        enrichLogInterfaces(result.getRecords());
        // 用户侧不需要也不应回显来源 IP；请求/响应已经由网关脱敏后才会进入日志。
        result.getRecords().forEach(log -> log.setRequestIp(null));
        return SaResult.ok().setData(result);
    }

    public SaResult getUserCallSummary(Long userId, Integer days) {
        int window = Math.min(Math.max(days == null ? 7 : days, 1), 31);
        LocalDateTime start = LocalDateTime.now().minusDays(window - 1L).toLocalDate().atStartOfDay();
        List<ApiCallLog> logs = apiCallLogMapper.selectList(new LambdaQueryWrapper<ApiCallLog>()
                .eq(ApiCallLog::getUserId, userId).ge(ApiCallLog::getCreateTime, start)
                .select(ApiCallLog::getStatus, ApiCallLog::getUseTime, ApiCallLog::getCreateTime));
        long success = logs.stream().filter(log -> Integer.valueOf(1).equals(log.getStatus())).count();
        long total = logs.size();
        long latencyCount = logs.stream().filter(log -> log.getUseTime() != null).count();
        long latency = latencyCount == 0 ? 0 : Math.round(logs.stream().filter(log -> log.getUseTime() != null)
                .mapToLong(ApiCallLog::getUseTime).average().orElse(0));
        Map<String, Map<String, Long>> trend = new LinkedHashMap<>();
        for (int index = window - 1; index >= 0; index--) {
            String date = java.time.LocalDate.now().minusDays(index).toString();
            Map<String, Long> bucket = new LinkedHashMap<>(); bucket.put("total", 0L); bucket.put("success", 0L);
            trend.put(date, bucket);
        }
        for (ApiCallLog log : logs) {
            String date = log.getCreateTime().toLocalDate().toString();
            Map<String, Long> bucket = trend.get(date);
            if (bucket != null) { bucket.put("total", bucket.get("total") + 1); if (Integer.valueOf(1).equals(log.getStatus())) bucket.put("success", bucket.get("success") + 1); }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("totalCalls", total); data.put("successCalls", success); data.put("failureCalls", total - success);
        data.put("successRate", total == 0 ? 0D : Math.round(success * 10000D / total) / 100D);
        data.put("averageLatencyMs", latency); data.put("trend", trend);
        return SaResult.ok().setData(data);
    }

    private void enrichLogInterfaces(List<ApiCallLog> records) {
        if (records == null || records.isEmpty()) return;
        List<Integer> ids = records.stream().map(ApiCallLog::getInterfaceId).filter(java.util.Objects::nonNull)
                .map(Long::intValue).distinct().toList();
        if (ids.isEmpty()) return;
        Map<Integer, ApiInterface> interfaces = apiInterfaceMapper.selectList(new LambdaQueryWrapper<ApiInterface>()
                        .in(ApiInterface::getId, ids).select(ApiInterface::getId, ApiInterface::getName, ApiInterface::getUrl, ApiInterface::getMethod))
                .stream().collect(Collectors.toMap(ApiInterface::getId, item -> item));
        for (ApiCallLog log : records) { ApiInterface item = interfaces.get(log.getInterfaceId().intValue()); if (item != null) { log.setInterfaceName(item.getName()); log.setRequestPath(item.getUrl()); log.setMethod(item.getMethod()); } parseResponseCode(log); }
    }

    /**
     * 仅在未记录 HTTP 状态码时从响应体推测。
     * 响应体中的 code/status 是业务码，不能覆盖网关记录的 HTTP 状态码。
     */
    private void parseResponseCode(ApiCallLog log) {
        if (log.getHttpStatusCode() != null) return;
        if (StrUtil.isBlank(log.getResponseResult())) return;
        try {
            Map<String, Object> map = JSONUtil.toBean(log.getResponseResult(), Map.class);
            if (map != null) {
                Object code = map.get("code") != null ? map.get("code") : map.get("status");
                if (code == null) code = map.get("httpStatus");
                if (code instanceof Number) {
                    log.setHttpStatusCode(((Number) code).intValue());
                }
            }
        } catch (Exception ignored) {
        }
    }

}
