package com.api.apiadmin.consumer;


import com.api.apiadmin.entity.ApiCallLog;
import com.api.apiadmin.entity.dto.ApiCallLogDTO;
import com.api.apiadmin.mapper.ApiCallLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class LogConsumer {

    private final ApiCallLogMapper apiCallLogMapper;
    private final ObjectMapper objectMapper;

    // 直接接收JSON序列化的DTO
    @RabbitListener(queues = "${spring.rabbitmq.queue.log}")
    public void receiveLog(Message message) {
        try {
            // 按消息体反序列化，不依赖网关发送方的 Java 类全限定名。
            ApiCallLogDTO logDTO = objectMapper.readValue(
                    message.getBody(), ApiCallLogDTO.class);
            // 字段映射入库
            ApiCallLog apiCallLog = new ApiCallLog();
            apiCallLog.setUserId(logDTO.getUserId());
            apiCallLog.setAccessKey(logDTO.getAccessKey());
            apiCallLog.setInterfaceId(logDTO.getInterfaceId());
            apiCallLog.setRequestIp(logDTO.getRequestIp()); // 映射到表的request_ip
            apiCallLog.setStatus(logDTO.getStatus());
            apiCallLog.setHttpStatusCode(logDTO.getHttpStatusCode());
            apiCallLog.setCreateTime(logDTO.getCreateTime());
            // 超长请求/响应直接入库会超列宽→重试→DLQ；按 TEXT 上限截断（与 DDL 对齐后再收紧）。
            apiCallLog.setRequestParams(truncate(logDTO.getRequestParams(), 65535));
            apiCallLog.setResponseResult(truncate(logDTO.getResponseResult(), 65535));
            apiCallLog.setUseTime(logDTO.getUseTime());
            // api_call_log.error_msg 是 VARCHAR(1000)，必须与现有表结构对齐，
            // 否则长错误会在重试后进入死信队列，整条调用记录丢失。
            apiCallLog.setErrorMsg(truncate(logDTO.getErrorMsg(), 1000));
            // 插入数据库
            apiCallLogMapper.insert(apiCallLog);
            log.info("日志入库成功，userId={}, interfaceId={}", apiCallLog.getUserId(), apiCallLog.getInterfaceId());
        } catch (Exception e) {
            log.error("日志入库失败，触发消息重试，error={}", e.getMessage(), e);
            throw new RuntimeException("日志入库失败", e);
        }
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
