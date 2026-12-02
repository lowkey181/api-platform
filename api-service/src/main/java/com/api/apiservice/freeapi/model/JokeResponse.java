package com.api.apiservice.freeapi.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * Official Joke API 随机笑话响应。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class JokeResponse {
    private String type;
    private String setup;
    private String punchline;
    private int id;
}
