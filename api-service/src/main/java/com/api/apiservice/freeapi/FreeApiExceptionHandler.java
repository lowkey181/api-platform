package com.api.apiservice.freeapi;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 全局异常处理：将 FreeApiException 转换为结构化的 502 错误响应，
 * 方便网关/前端统一识别上游接口失败。
 */
@Slf4j
@RestControllerAdvice
public class FreeApiExceptionHandler {

    @ExceptionHandler(FreeApiException.class)
    public ResponseEntity<ErrorResponse> handleFreeApiException(FreeApiException ex) {
        log.error("免费接口调用失败: {}", ex.getMessage());
        ErrorResponse body = new ErrorResponse("free-api", ex.getMessage());
        return ResponseEntity.status(ex.getStatus()).body(body);
    }
}
