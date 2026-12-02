package com.api.apiservice.freeapi;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 统一的错误响应结构。
 */
@Data
public class ErrorResponse {

    private boolean success = false;
    private LocalDateTime timestamp = LocalDateTime.now();
    private String api;
    private String message;

    public ErrorResponse(String api, String message) {
        this.api = api;
        this.message = message;
    }
}
