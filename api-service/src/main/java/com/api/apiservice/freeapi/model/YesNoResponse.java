package com.api.apiservice.freeapi.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * YesNo 随机 yes/no 回答响应。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class YesNoResponse {
    private String answer;
    private boolean forced;
    private String image;
}
