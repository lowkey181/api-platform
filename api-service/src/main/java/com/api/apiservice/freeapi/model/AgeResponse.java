package com.api.apiservice.freeapi.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * Agify 根据姓名猜测年龄的响应。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class AgeResponse {
    private int count;
    private String name;
    private Integer age;
}
