package com.api.apiservice.freeapi;

import org.springframework.http.HttpStatus;

/**
 * 免费接口调用异常：统一在 FreeApiExceptionHandler 中转换为 502 错误响应。
 */
public class FreeApiException extends RuntimeException {

    private final HttpStatus status;

    public FreeApiException(String message) {
        super(message);
        this.status = HttpStatus.BAD_GATEWAY;
    }

    public FreeApiException(String message, HttpStatus status) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
