package com.api.apiservice.freeapi.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * Dog CEO 随机狗狗图片响应。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class DogResponse {
    private String message;
    private String status;
}
