package com.api.apiservice.freeapi.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * Cat Fact 随机猫咪冷知识响应。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CatFactResponse {
    private String fact;
    private int length;
}
