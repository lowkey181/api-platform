package com.api.apiservice.freeapi.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * Open-Meteo 实时天气响应（仅映射关心的字段）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class WeatherResponse {

    private double latitude;
    private double longitude;
    private CurrentWeather current_weather;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CurrentWeather {
        private double temperature;
        private double windspeed;
        private int winddirection;
        private int weathercode;
        private String time;
    }
}
